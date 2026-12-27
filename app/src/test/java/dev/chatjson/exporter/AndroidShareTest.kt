package dev.chatjson.exporter

import android.content.*
import android.content.pm.PackageManager
import android.os.Looper
import androidx.core.content.FileProvider
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.*
import org.robolectric.annotation.Config
import org.robolectric.Shadows.shadowOf
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28, 35])
class AndroidShareTest {
    private fun send() = Intent(Intent.ACTION_SEND).setType("text/plain")
        .putExtra(Intent.EXTRA_TEXT, "عنوان مکالمه\n$LINK")

    @Test fun chooserFindsAppAndIntentDoesNotAutoDownload() {
        val ctx = RuntimeEnvironment.getApplication()
        val resolved = ctx.packageManager.queryIntentActivities(send(), PackageManager.MATCH_DEFAULT_ONLY)
        assertTrue(resolved.any { it.activityInfo.name == MainActivity::class.java.name })
        val controller = Robolectric.buildActivity(MainActivity::class.java, send()).setup()
        val vm = controller.get().model
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals(LINK, vm.link)
        assertNull(vm.stage)
        assertNull(vm.output)
        val invalid = send().putExtra(Intent.EXTRA_TEXT,"https://chatgpt.com/c/private")
        controller.newIntent(invalid)
        assertEquals(Fault.LINK, vm.failure?.fault)
        val clip = send().apply {
            removeExtra(Intent.EXTRA_TEXT)
            clipData = ClipData.newPlainText("share", LINK)
        }
        controller.newIntent(clip)
        assertEquals(LINK, vm.link)
        assertNull(vm.failure)
        controller.pause().stop().destroy()
    }

    @Test fun privateFilesAreNotShareableByProvider() {
        val app = RuntimeEnvironment.getApplication()
        val authority = app.packageName + ".files"
        val file = File(app.cacheDir, "outgoing/test/sample.json")
        file.parentFile!!.mkdirs()
        file.writeText("{}")
        val uri = FileProvider.getUriForFile(app, authority, file)
        assertEquals("content", uri.scheme)
        assertEquals("application/json", app.contentResolver.getType(uri))
        assertThrows(IllegalArgumentException::class.java) {
            FileProvider.getUriForFile(app, authority, File(app.noBackupFilesDir, "history/private.json"))
        }
        assertEquals("application/json", androidx.activity.result.contract.ActivityResultContracts.CreateDocument(
            "application/json").createIntent(app, file.name).type)
    }

    @Test fun liveShareToPreviewHistoryAndJsonFiles() {
        val link = System.getProperty("share.test.link")
        org.junit.Assume.assumeTrue(link != null)
        val activity = Robolectric.buildActivity(MainActivity::class.java,
            send().putExtra(Intent.EXTRA_TEXT, requireNotNull(link))).setup()
        val vm = activity.get().model
        val main = shadowOf(Looper.getMainLooper())
        fun awaitIdle() {
            val until = System.nanoTime() + 90_000_000_000L
            while (vm.busy && System.nanoTime() < until) {
                main.idle()
                Thread.sleep(25)
            }
            main.idle()
            assertFalse("Did not finish operation", vm.busy)
            assertNull(vm.failure?.fault)
        }
        assertEquals(link, vm.link)
        assertFalse(vm.busy)
        vm.extract()
        awaitIdle()
        assertEquals(PageId.PREVIEW, vm.page)
        val result = requireNotNull(vm.output)
        assertTrue(result.messages.size() > 0)
        assertTrue(vm.canOutput)
        val record = vm.records.single()
        vm.navigate(PageId.HISTORY)
        vm.open(record)
        awaitIdle()
        assertEquals(result, vm.output)
        for (original in listOf(false, true)) {
            vm.raw = original
            var saved = false
            vm.prepare(Output.SHARE) { file, _ ->
                assertEquals(if (original) result.raw else result.standard,
                    com.google.gson.JsonParser.parseString(file.readText()))
                saved = true
            }
            awaitIdle()
            assertTrue(saved)
        }
        vm.raw = false
        val resolver = activity.get().contentResolver
        val destination = android.net.Uri.parse("content://test.documents/exports/test.json")
        val bytes = java.io.ByteArrayOutputStream()
        shadowOf(resolver).registerOutputStreamSupplier(destination) { bytes }
        vm.prepare(Output.SAVE) { file, _ -> assertTrue(file.isFile) }
        awaitIdle()
        vm.finishSave(destination)
        awaitIdle()
        assertEquals(result.standard, com.google.gson.JsonParser.parseString(bytes.toString("UTF-8")))
        var copied = false
        vm.prepare(Output.COPY) { _, text ->
            assertEquals(result.standard, com.google.gson.JsonParser.parseString(text))
            copied = true
        }
        awaitIdle()
        assertTrue(copied)
        vm.remove(record)
        awaitIdle()
        assertTrue(vm.records.isEmpty())
        activity.pause().stop().destroy()
    }
}
