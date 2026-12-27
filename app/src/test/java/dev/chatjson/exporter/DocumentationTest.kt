package dev.chatjson.exporter

import org.junit.Assert.*
import org.junit.Test
import java.io.File

class DocumentationTest {
    @Test fun exportExample() {
        val example = javaClass.getResourceAsStream("/example.html")!!.bufferedReader().use {
            Extractor.read(it, LINK)
        }
        assertEquals(2, example.messages.size())
        assertTrue(example.warnings.isEmpty())
        assertEquals(1, example.messages[1].asJsonObject.arr("math")!!.size())
        assertEquals(1, example.messages[1].asJsonObject.arr("code_blocks")!!.size())
        System.getProperty("share.test.example")?.let { dir ->
            File(dir, "sample.json").bufferedWriter().use { example.write(it, false) }
            File(dir, "sample.raw.json").bufferedWriter().use { example.write(it, true) }
        }
    }
}
