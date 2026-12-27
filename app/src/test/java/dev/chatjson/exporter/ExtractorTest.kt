package dev.chatjson.exporter

import com.google.gson.*
import org.junit.Assert.*
import org.junit.Test
import java.io.StringWriter
import java.util.concurrent.CancellationException

const val LINK = "https://chatgpt.com/share/11111111-2222-3333-4444-555555555555"

fun fixture(vararg messages: String, extra: String = ""): String =
    """<html><head><title>ChatGPT - Sample</title></head><body>
    <script type="application/json" id="__WEB_MOBILE_DATA__">{"sessionId":"do not copy","auth":{"password":"secret"},
    "conversation":{"messages":[${messages.joinToString(",")}]$extra}}</script></body></html>"""

fun parse(page: String) = Extractor.read(page.reader(), LINK)

class ExtractorTest {
    @Test fun exactBilingualRoundTrip() {
        val content = "  سلام 👋\n\n| ستون | B |\n|---|---|\n| یک | 1 |\r\n" +
            "```kotlin\nval نام = \"سارا\"\n```\n\\[x^2\\] and \$a+b\$ [example](https://example.org/a)\n "
        val msg = JsonObject().apply {
            addProperty("role", "assistant")
            addProperty("id", "42")
            addProperty("content", content)
            add("source", JsonObject().apply { addProperty("markdown", content) })
        }
        val e = parse(fixture("""{"role":"user","content":"Hello"}""", msg.toString(),
            extra = ""","sharedContent":{"originalCreatedAt":1700000000000}"""))
        assertTrue(e.warnings.isEmpty())
        val result = StringWriter().also { e.write(it, false) }.toString()
        val standard = json.fromJson(result, JsonObject::class.java)
        assertEquals(2, standard.get("message_count").asInt)
        assertEquals("2023-11-14T22:13:20Z", standard.str("created_at"))
        assertTrue(standard["conversation_id"].isJsonNull)
        val m = standard.arr("messages")!![1].asJsonObject
        assertEquals(content, m.str("content"))
        assertEquals(content, m.str("markdown"))
        assertEquals("val نام = \"سارا\"\n", m.arr("code_blocks")!![0].asJsonObject.str("code"))
        assertEquals("https://example.org/a", m.arr("links")!!.single().asString)
        assertEquals(2, m.arr("math")!!.size())
        assertTrue(m["model"].isJsonNull && m["sent_at"].isJsonNull)
        val raw = StringWriter().also { e.write(it, true) }.toString()
        assertFalse(raw.contains("secret") || raw.contains("sessionId"))
        assertEquals(e.raw, JsonParser.parseString(raw))
    }

    @Test fun longWithIdenticalTextAndDistinctIds() {
        val msgs = Array(10000) { """{"role":"user","id":"$it","content":"تکرار"}""" }
        val e = parse(fixture(*msgs))
        assertEquals(msgs.size, e.messages.size())
        e.messages.forEachIndexed { index, item ->
            val m = item.asJsonObject
            assertEquals(index.toString(), m.str("id"))
            assertEquals("تکرار", m.str("content"))
            assertEquals(index+1, m["order"].asInt)
        }
    }

    @Test fun coveredFallbacksAndNoDuplicatePages() {
        val script = """<script id="octane-conversation-transcript" type="application/json">{"rows":[
            {"frame":{"id":"a","role":"assistant"},"source":{"markdown":"**ok**"}}
        ]}</script>"""
        val html = """<section data-message-role="assistant" id="a"><div class="markdown">ok<button>Copy</button></div></section>"""
        val rendered = parse(html)
        assertNull(rendered.raw)
        assertEquals("ok", rendered.messages[0].asJsonObject.str("content"))
        assertTrue("rendered" in rendered.warnings)
        val e = parse(html + script)
        assertEquals(1, e.messages.size())
        assertEquals("**ok**", e.messages[0].asJsonObject.str("content"))
        val primary = parse(html + script + fixture("""{"id":"a","role":"assistant","content":"primary"}"""))
        assertEquals(1, primary.messages.size())
        assertEquals("primary", primary.messages[0].asJsonObject.str("content"))
    }

    @Test fun partialDuplicateAndHidden() {
        val msg = """{"id":"a","role":"user","content":"Q"}"""
        val e = parse(fixture(msg, msg, """{"role":"system","content":"skip"}""",
            """{"role":"assistant","isStreaming":true}""", extra=""","userMessageCount":9"""))
        assertEquals(2, e.messages.size())
        assertTrue(e.warnings.containsAll(listOf("streaming","duplicate","unreadable","count")))
    }

    @Test fun rejectsEmptyOrBrokenOrWrongShare() {
        for (page in listOf("<title>ChatGPT</title>", fixture(), fixture("{"),
            fixture("""{"role":"user","content":"hi"}""", extra=""","sharedSource":{"id":"wrong"}"""))) {
            assertThrows(ExportException::class.java) { parse(page) }
        }
        assertThrows(CancellationException::class.java) {
            Extractor.read("<body>abc</body>".reader(), LINK) { throw CancellationException() }
        }
    }

    @Test fun imageAndNoSecretInRaw() {
        val e = parse(fixture("""{"role":"user","sharedImages":[{"fileId":"a"}]}""",
            extra=""","access_token":"sensitive""""))
        assertNull(e.raw)
        assertTrue(e.warnings.isEmpty())
        assertEquals("a", e.messages.single().asJsonObject.arr("images")!!.single().asJsonObject.str("fileId"))
    }
    @Test fun anchorDoesNotInterruptStreamOrDuplicateMessages() {
        val markup = """<div data-message-role="assistant"><a href="https://example.org">link</a></div>
            <template><div data-message-role="assistant" data-conversation-recovery>retry</div></template>"""
        val message = """{"role":"assistant","content":"[https://example.org](https://example.org)"}"""
        val e = parse(markup + fixture(message))
        assertEquals("mobile", e.standard.str("source_format"))
        assertTrue(e.warnings.isEmpty())
        assertEquals(1, e.messages.size())
        assertEquals(1, e.messages.single().asJsonObject.arr("links")!!.size())
    }

    @Test fun linearMessagesAreReadOnlyOnce() {
        val old = """<script id="__NEXT_DATA__">{"props":{"pageProps":{"serverResponse":{"data":{
            "title":"Example","linear_conversation":[{"message":null},
            {"message":{"id":"m1","author":{"role":"user"},"create_time":1700000000,
              "content":{"content_type":"text","parts":["A"," B"]}}},
            {"message":{"id":"m2","author":{"role":"assistant"},"content":{"content_type":"text","parts":["C"]},
             "metadata":{"model_slug":"example"}}}]}}}}}</script>"""
        val e = parse(old)
        assertEquals("A B", e.messages[0].asJsonObject.str("content"))
        assertEquals("2023-11-14T22:13:20Z", e.messages[0].asJsonObject.str("sent_at"))
        assertEquals("example", e.messages[1].asJsonObject.str("model"))
        assertTrue(e.warnings.isEmpty())
    }

    @Test fun pageWithConflictingIdentifiersIsFlagged() {
        val other = """<script id="octane-conversation-transcript">{"rows":[{"frame":{"id":"y","role":"user"}}]}</script>"""
        val e = parse(other + fixture("""{"id":"x","role":"user","content":"test"}"""))
        assertTrue("count" in e.warnings)
    }
}
