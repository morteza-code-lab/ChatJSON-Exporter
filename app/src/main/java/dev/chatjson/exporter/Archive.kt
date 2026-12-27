package dev.chatjson.exporter

import android.content.ContentResolver
import android.net.Uri
import android.provider.DocumentsContract
import com.google.gson.JsonObject
import java.io.File
import java.io.IOException
import java.io.OutputStream
import java.util.UUID

data class Record(val id: String, val name: String, val title: String?, val date: String, val count: Int)

fun cleanName(text: String): String = text.trim().removeSuffix(".json")
    .replace(Regex("""[\p{Cc}\p{Cf}/\\:*?"<>|]"""), "_").trim('.', ' ')
    .take(64).trimEnd { it.isHighSurrogate() || it == '.' || it == ' ' }

fun Export.defaultName(): String = cleanName(title.orEmpty()).ifBlank { "ChatJSON-" + time.take(10) }

/** Private history. A directory move publishes both exports and the small index together. */
class Archive(private val root: File) {
    private fun directory(id: String): File {
        require(UUID.fromString(id).toString() == id)
        return File(root, id)
    }

    private fun record(folder: File): Record {
        val info = File(folder, "index").bufferedReader().use { json.fromJson(it, JsonObject::class.java) }
        val name = folder.listFiles()!!.single { it.extension == "json" }.nameWithoutExtension
        return Record(folder.name, name, info.str("title"), info.str("date")!!, info["count"].asInt)
    }

    @Synchronized fun list(): List<Record> = root.listFiles().orEmpty().filter {
        it.isDirectory && !it.name.startsWith(".")
    }.mapNotNull { runCatching { record(it) }.getOrNull() }.sortedByDescending { it.date }

    @Synchronized fun add(export: Export, name: String): Record {
        require(export.warnings.isEmpty())
        val id = UUID.randomUUID().toString()
        val tmp = File(root, ".$id")
        if (!tmp.mkdirs()) throw IOException()
        try {
            val file = cleanName(name).ifEmpty { export.defaultName() }
            File(tmp, "$file.json").bufferedWriter().use { export.write(it, false) }
            if (export.raw != null) File(tmp, "original").bufferedWriter().use { export.write(it, true) }
            val info = JsonObject().apply {
                addProperty("title", export.title)
                addProperty("date", export.time)
                addProperty("count", export.messages.size())
            }
            File(tmp, "index").writeText(info.toString())
            val stored = directory(id)
            if (!tmp.renameTo(stored)) throw IOException()
            return record(stored)
        } finally { tmp.deleteRecursively() }
    }

    @Synchronized fun open(item: Record): Export {
        val dir = directory(item.id)
        fun read(file: File) = file.bufferedReader().use { json.fromJson(it, JsonObject::class.java) }
        val result = Export(read(File(dir, item.name + ".json")), File(dir, "original").takeIf { it.isFile }?.let { read(it) })
        if (result.messages.size() != item.count || item.count == 0) throw IOException()
        return result
    }

    @Synchronized fun rename(item: Record, input: String): Record {
        val dir = directory(item.id)
        val name = cleanName(input)
        require(name.isNotEmpty())
        if (!File(dir, item.name + ".json").renameTo(File(dir, "$name.json"))) throw IOException()
        return record(dir)
    }

    @Synchronized fun remove(item: Record) {
        if (!directory(item.id).deleteRecursively()) throw IOException()
    }
}

fun encodedFile(folder: File, name: String, data: Export, raw: Boolean): File {
    folder.mkdirs()
    val destination = File(folder, cleanName(name).ifBlank { data.defaultName() } + if (raw) ".raw.json" else ".json")
    val tmp = File.createTempFile("writing", ".part", folder)
    try {
        tmp.bufferedWriter().use { data.write(it, raw) }
        if (!tmp.renameTo(destination)) throw IOException()
    } finally { tmp.delete() }
    return destination
}

fun copyVerified(source: File, destination: OutputStream) {
    val size = destination.use { out ->
        source.inputStream().use { input -> input.copyTo(out) }.also { out.flush() }
    }
    if (size == 0L || size != source.length()) throw IOException()
}

fun saveDocument(resolver: ContentResolver, uri: Uri, source: File) {
    require(uri.scheme == ContentResolver.SCHEME_CONTENT)
    try {
        copyVerified(source, resolver.openOutputStream(uri, "wt") ?: throw IOException())
        val actual = runCatching {
            resolver.openAssetFileDescriptor(uri, "r")?.use { it.length }
        }.getOrNull()
        if (actual != null && actual >= 0 && actual != source.length()) throw IOException()
    } catch (e: Exception) {
        // Only a new document returned by ACTION_CREATE_DOCUMENT reaches here.
        runCatching { DocumentsContract.deleteDocument(resolver, uri) }
        throw e
    }
}
