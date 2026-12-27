package dev.chatjson.exporter

import android.app.Application
import android.net.Uri
import androidx.compose.runtime.*
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.*
import java.io.File
import java.io.InputStreamReader
import java.util.UUID

enum class PageId { HOME, HISTORY, SETTINGS, PREVIEW }
enum class Phase { FETCH, PARSE, WRITE, OPEN }
enum class Output { SAVE, SHARE, COPY }

class ExportModel(app: Application) : AndroidViewModel(app) {
    private val preferences = app.getSharedPreferences("settings", 0)
    private val archive = Archive(File(app.noBackupFilesDir, "history"))
    private val cache = app.cacheDir
    private var operation: Job? = null
    private var transfer: Transport? = null
    private var sourcePage = PageId.HOME
    private var pending: File? = null
    private var selected: Record? = null

    var locale by mutableStateOf(preferences.getString("locale", "")!!)
    var theme by mutableStateOf(preferences.getString("theme", "")!!)
    var rememberHistory by mutableStateOf(preferences.getBoolean("history", true))
    var page by mutableStateOf(PageId.HOME)
    var link by mutableStateOf("")
    var stage by mutableStateOf<Phase?>(null)
    var downloaded by mutableLongStateOf(0)
    var output by mutableStateOf<Export?>(null)
    var fileName by mutableStateOf("")
    var raw by mutableStateOf(false)
    var acknowledged by mutableStateOf(false)
    var records by mutableStateOf(emptyList<Record>())
    var search by mutableStateOf("")
    var failure by mutableStateOf<ExportException?>(null)
    var notice by mutableIntStateOf(0)
    val busy get() = stage != null
    val canOutput get() = !busy && (output?.warnings?.isEmpty() == true || acknowledged)

    init {
        viewModelScope.launch(Dispatchers.IO) {
            val stale = System.currentTimeMillis() - 24 * 60 * 60 * 1000
            File(cache, "outgoing").listFiles()?.filter { it.lastModified() < stale }?.forEach { it.deleteRecursively() }
            cache.listFiles()?.filter { it.name.startsWith("page-") && it.lastModified() < stale }?.forEach { it.delete() }
            val list = archive.list()
            withContext(Dispatchers.Main) { if (records.isEmpty()) records = list }
        }
    }

    fun persist() {
        preferences.edit().putString("locale", locale).putString("theme", theme)
            .putBoolean("history", rememberHistory).apply()
    }

    fun receive(input: String) {
        if (stage == Phase.WRITE) { failure = ExportException(Fault.BUSY); return }
        cancel()
        link = ShareLink.fromShare(input)
        output = null
        page = PageId.HOME
        failure = runCatching { ShareLink.normalize(link) }.exceptionOrNull() as? ExportException
    }

    fun navigate(target: PageId) {
        if (busy) return
        failure = null
        page = target
    }

    fun back() {
        if (busy) { cancel(); return }
        navigate(if (page == PageId.PREVIEW) sourcePage else PageId.HOME)
    }

    fun cancel() {
        if (stage == Phase.WRITE) return
        operation?.cancel()
        transfer?.let { viewModelScope.launch(Dispatchers.IO) { it.cancel() } }
        transfer = null
        stage = null
    }

    private fun task(phase: Phase, block: suspend () -> Unit) {
        if (busy) return
        stage = phase
        failure = null
        operation = viewModelScope.launch {
            try {
                block()
            } catch (e: CancellationException) {
                throw e
            } catch (e: ExportException) {
                if (isActive) failure = e
            } catch (_: OutOfMemoryError) {
                if (isActive) failure = ExportException(Fault.MEMORY)
            } catch (_: Exception) {
                if (isActive) failure = ExportException(Fault.STORAGE)
            } finally {
                if (isActive) { stage = null; transfer = null }
            }
        }
    }

    fun extract() {
        task(Phase.FETCH) {
            val url = ShareLink.normalize(link)
            output = null
            link = url
            downloaded = 0
            val http = Transport()
            transfer = http
            val parsed = withContext(Dispatchers.IO) {
                val temp = File.createTempFile("page-", ".html", cache)
                try {
                    http.download(url, temp) { count ->
                        ensureActive()
                        launch(Dispatchers.Main) { downloaded = count }
                    }
                    withContext(Dispatchers.Main) { stage = Phase.PARSE }
                    InputStreamReader(temp.inputStream(), Charsets.UTF_8.newDecoder()).buffered().use {
                        Extractor.read(it, url) { ensureActive() }
                    }
                } finally { temp.delete() }
            }
            preview(parsed, null)
            if (rememberHistory && parsed.warnings.isEmpty()) {
                stage = Phase.WRITE
                selected = withContext(Dispatchers.IO) { archive.add(parsed, parsed.defaultName()) }
                refresh()
            }
        }
    }

    private fun preview(data: Export, record: Record?) {
        sourcePage = if (record == null) PageId.HOME else PageId.HISTORY
        selected = record
        output = data
        fileName = record?.name ?: data.defaultName()
        raw = false
        acknowledged = false
        page = PageId.PREVIEW
    }

    fun open(item: Record) = task(Phase.OPEN) {
        preview(withContext(Dispatchers.IO) { archive.open(item) }, item)
    }

    fun remove(item: Record) = task(Phase.WRITE) {
        withContext(Dispatchers.IO) { archive.remove(item) }
        if (selected?.id == item.id) { output = null; selected = null }
        refresh()
    }

    fun rename(item: Record, value: String) = task(Phase.WRITE) {
        val updated = withContext(Dispatchers.IO) { archive.rename(item, value) }
        if (selected?.id == item.id) { selected = updated; fileName = updated.name }
        refresh()
    }

    private suspend fun refresh() { records = withContext(Dispatchers.IO) { archive.list() } }

    fun prepare(action: Output, deliver: (File, String?) -> Unit) {
        val data = output ?: return
        if (!canOutput) return
        val original = raw
        val name = fileName
        task(Phase.WRITE) {
            val directory = File(cache, "outgoing/" + UUID.randomUUID())
            val file = withContext(Dispatchers.IO) { encodedFile(directory, name, data, original) }
            try {
                // Very large ClipData can exceed Android's per-process Binder buffer.
                val text = if (action == Output.COPY) withContext(Dispatchers.IO) {
                    if (file.length() > 400_000) throw ExportException(Fault.CLIPBOARD)
                    file.readText()
                } else null
                if (action == Output.SAVE) pending = file
                deliver(file, text)
            } finally {
                if (action == Output.COPY) withContext(Dispatchers.IO) { directory.deleteRecursively() }
            }
        }
    }

    fun finishSave(uri: Uri?) {
        val file = pending
        pending = null
        if (file == null) {
            if (uri != null) failure = ExportException(Fault.STORAGE)
            return
        }
        task(Phase.WRITE) {
            withContext(Dispatchers.IO) {
                try {
                    if (uri != null) saveDocument(getApplication<Application>().contentResolver, uri, file)
                } finally { file.parentFile?.deleteRecursively() }
            }
            if (uri != null) notice = R.string.saved
        }
    }
}
