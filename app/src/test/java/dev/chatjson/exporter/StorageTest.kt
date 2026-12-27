package dev.chatjson.exporter

import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.OutputStream

class StorageTest {
    @get:Rule val folder = TemporaryFolder()
    private val data = parse(fixture("""{"role":"user","content":"فارسی 🌱"}"""))

    @Test fun archiveRenameAndRemove() {
        val archive = Archive(folder.newFolder())
        val original = archive.add(data, "first")
        assertEquals(original, archive.list().single())
        val changed = archive.rename(original, "دوم.json")
        assertEquals("دوم", changed.name)
        assertEquals(data, archive.open(changed))
        archive.remove(changed)
        assertTrue(archive.list().isEmpty())
    }

    @Test fun neverAutomaticallyKeepPartial() {
        val archive = Archive(folder.newFolder())
        assertThrows(IllegalArgumentException::class.java) {
            archive.add(parse(fixture("""{"role":"user"}""")), "test")
        }
        assertTrue(archive.list().isEmpty())
    }

    @Test fun utf8CopyAndFailure() {
        val directory = folder.newFolder()
        val file = encodedFile(directory, "../نام/", data, false)
        assertEquals(directory.canonicalFile, file.canonicalFile.parentFile)
        val stream = ByteArrayOutputStream()
        copyVerified(file, stream)
        assertEquals(file.readText(), stream.toString("UTF-8"))
        assertTrue(file.readText().contains("فارسی 🌱"))
        assertThrows(IOException::class.java) {
            copyVerified(file, object : OutputStream() {
                override fun write(b: Int) { throw IOException() }
            })
        }
        assertTrue(chunks("x".repeat(4999) + "🌱").first().length == 4999)
    }
}
