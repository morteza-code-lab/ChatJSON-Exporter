package dev.chatjson.exporter

import com.google.gson.JsonObject
import org.jsoup.Jsoup
import org.junit.Assert.*
import org.junit.Test
import java.io.File

/** Optional external fixtures kept outside version control. */
class PublicPageTest {
    @Test fun downloadPublicPage() {
        val link = System.getProperty("share.test.link")
        org.junit.Assume.assumeTrue(link != null)
        val file = File.createTempFile("public", ".html")
        try {
            Transport().download(requireNotNull(link), file) {}
            val export = file.bufferedReader().use { Extractor.read(it, link) }
            assertTrue(export.messages.size() > 0)
            assertTrue(export.warnings.isEmpty())
            assertNotNull(export.raw)
        } finally { file.delete() }
    }

    @Test fun comparePublicDocuments() {
        val directory = System.getProperty("share.test.dir")
        org.junit.Assume.assumeTrue(directory != null)
        val documents = File(requireNotNull(directory)).listFiles { f -> f.extension == "html" }!!
        assertTrue(documents.isNotEmpty())
        for (f in documents) {
            val source = Jsoup.parse(f).getElementById("__WEB_MOBILE_DATA__")!!.data()
            val raw = json.fromJson(source, JsonObject::class.java).obj("conversation")!!
            val link = "https://chatgpt.com" + raw.obj("sharedContent")!!.str("canonicalPath")
            val result = f.bufferedReader().use { Extractor.read(it, link) }
            assertEquals(raw, result.raw)
            assertEquals(listOf<String>(), result.warnings)
            assertEquals(raw.arr("messages")!!.size(), result.messages.size())
            result.messages.forEachIndexed { i, el ->
                val m = raw.arr("messages")!![i].asJsonObject
                for (key in listOf("id","role","content")) assertEquals(m.get(key), el.asJsonObject.get(key))
                m.arr("sharedImages")?.let { assertEquals(it, el.asJsonObject.arr("images")) }
            }
            File(f.parentFile, f.nameWithoutExtension + ".json").bufferedWriter().use { result.write(it,false) }
        }
    }
}
