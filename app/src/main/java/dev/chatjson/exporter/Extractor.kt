package dev.chatjson.exporter

import com.google.gson.*
import com.google.gson.stream.JsonReader
import com.google.gson.stream.JsonToken
import org.jsoup.nodes.Element
import org.jsoup.parser.Parser
import org.jsoup.parser.StreamParser
import java.io.Reader
import java.io.Writer
import java.time.Instant
import java.util.concurrent.CancellationException

val json: Gson = GsonBuilder().setStrictness(Strictness.STRICT).serializeNulls()
    .disableHtmlEscaping().setPrettyPrinting().create()

fun JsonObject.obj(key: String) = get(key)?.takeIf { it.isJsonObject }?.asJsonObject
fun JsonObject.arr(key: String) = get(key)?.takeIf { it.isJsonArray }?.asJsonArray
fun JsonObject.str(key: String) = get(key)?.takeIf { it.isJsonPrimitive && it.asJsonPrimitive.isString }?.asString
private fun JsonObject.flag(key: String) = get(key)?.takeIf { it.isJsonPrimitive }?.asBoolean == true

data class Export(val standard: JsonObject, val raw: JsonObject?) {
    val title get() = standard.str("title")
    val time get() = standard.str("extracted_at")!!
    val messages get() = standard.arr("messages")!!
    val warnings get() = standard.arr("warnings")!!.map { it.asString }
    fun write(writer: Writer, original: Boolean) {
        json.toJson(if (original) requireNotNull(raw) else standard, writer)
    }
}

private data class Page(
    var title: String? = null,
    var conversation: JsonObject? = null,
    var transcript: JsonObject? = null,
    val visible: JsonArray = JsonArray(),
    val warnings: MutableSet<String> = linkedSetOf()
)

object Extractor {
    private val secretKeys = setOf("cookie", "cookies", "token", "session", "sessionid", "auth",
        "authorization", "password", "accesstoken", "refreshtoken", "idtoken", "apikey", "csrftoken")

    private fun safe(element: JsonElement, depth: Int = 0): Boolean {
        if (depth > 100) return false
        return when {
            element.isJsonArray -> element.asJsonArray.all { safe(it, depth + 1) }
            element.isJsonObject -> element.asJsonObject.entrySet().all { (k, v) ->
                k.lowercase().replace("_", "").replace("-", "") !in secretKeys && safe(v, depth + 1)
            }
            else -> true
        }
    }

    private fun time(value: JsonElement?, millis: Boolean): String? {
        if (value?.isJsonPrimitive != true) return null
        return runCatching {
            if (value.asJsonPrimitive.isNumber) {
                val n = value.asBigDecimal
                Instant.ofEpochMilli((if (millis) n else n.movePointRight(3)).toLong()).toString()
            } else Instant.parse(value.asString).toString()
        }.getOrNull()
    }

    // Only decode the conversation subtree. Skip the page's unrelated auth and session fields.
    private fun mobile(script: String, page: Page) {
        JsonReader(script.reader()).use { reader ->
            reader.strictness = Strictness.STRICT
            reader.beginObject()
            var data: JsonObject? = null
            while (reader.hasNext()) {
                when (reader.nextName()) {
                    "conversation" -> data = json.fromJson(reader, JsonObject::class.java)
                    "isConversationStreaming" -> if (reader.peek() == JsonToken.BOOLEAN) {
                        if (reader.nextBoolean()) page.warnings.add("streaming")
                    } else reader.skipValue()
                    else -> reader.skipValue()
                }
            }
            reader.endObject()
            if (reader.peek() != JsonToken.END_DOCUMENT) throw JsonSyntaxException("Trailing JSON")
            if (data?.arr("messages")?.size()?.let { it > 0 } == true) page.conversation = data
        }
    }

    private fun scan(reader: Reader, link: String, check: () -> Unit): Page {
        val page = Page()
        val roleSelector = "[data-message-role], [data-message-author-role]"
        // Drop completed DOM branches while reading. No JS, network subresources or browser login.
        StreamParser(Parser.htmlParser()).use { parser ->
            val elements = parser.parse(reader, link).iterator()
            while (elements.hasNext()) {
                check()
                val el = elements.next()
                when {
                    el.normalName() == "title" && el.parent()?.normalName() == "head" ->
                        page.title = el.text().removePrefix("ChatGPT - ").takeUnless { it.isBlank() || it == "ChatGPT" }
                    el.normalName() == "script" -> try {
                        when (el.id()) {
                            "__WEB_MOBILE_DATA__" -> mobile(el.data(), page)
                            "octane-conversation-transcript" ->
                                page.transcript = json.fromJson(el.data(), JsonObject::class.java)
                            "__NEXT_DATA__" -> {
                                val props = json.fromJson(el.data(), JsonObject::class.java)
                                    ?.obj("props")?.obj("pageProps")
                                val data = props?.obj("serverResponse")?.obj("data")
                                if (data?.arr("linear_conversation") != null) page.conversation = data
                            }
                        }
                    } catch (_: JsonParseException) {
                        page.warnings.add("malformed")
                    } catch (_: IllegalStateException) {
                        page.warnings.add("malformed")
                    } catch (_: com.google.gson.stream.MalformedJsonException) {
                        page.warnings.add("malformed")
                    }
                    el.`is`(roleSelector) && !el.hasAttr("data-conversation-recovery") && el.closest("template") == null && el.parent()?.closest(roleSelector) == null ->
                        page.visible.add(visibleMessage(el))
                }
                if (el.parent()?.closest(roleSelector) == null && el.normalName() !in setOf("html", "body", "head")) {
                    el.remove()
                }
            }
        }
        return page
    }

    private fun visibleMessage(el: Element): JsonObject {
        val text = el.selectFirst(".markdown, .whitespace-pre-wrap, [data-message-content]") ?: el
        text.select("script,style,svg,button,[hidden],[aria-hidden=true]").remove()
        val images = JsonArray()
        text.select("img").forEach { image ->
            images.add(JsonObject().apply {
                addProperty("url", image.attr("src").takeIf { it.startsWith("https://") })
                addProperty("alt", image.attr("alt").ifBlank { null })
            })
        }
        // Inserting an HTML fragment would restart the active stream parser.
        text.select("a[href]").forEach { a ->
            val href = a.attr("href")
            if (href.startsWith("https://") || href.startsWith("http://")) a.after(org.jsoup.nodes.TextNode(" ($href)"))
        }
        return JsonObject().apply {
            addProperty("id", el.attr("data-message-id").ifEmpty { el.id() }.ifBlank { null })
            addProperty("role", el.attr("data-message-role").ifEmpty { el.attr("data-message-author-role") })
            addProperty("content", text.wholeText().takeUnless { it.isBlank() })
            if (images.size() > 0) add("images", images)
        }
    }

    private fun transcriptRows(rows: JsonArray, warnings: MutableSet<String>): JsonArray {
        val result = JsonArray()
        for (row in rows) {
            val r = row.takeIf { it.isJsonObject }?.asJsonObject
            val frame = r?.obj("frame")
            if (frame == null) { warnings.add("unreadable"); continue }
            if (frame.flag("isStreaming")) warnings.add("streaming")
            val m = frame.deepCopy()
            m.add("source", r.obj("source"))
            m.addProperty("content", frame.str("text") ?: r.obj("source")?.str("markdown"))
            result.add(m)
        }
        return result
    }

    fun read(reader: Reader, url: String, check: () -> Unit = {}): Export {
        val link = ShareLink.normalize(url)
        val page = try { scan(reader, link, check) }
            catch (e: CancellationException) { throw e }
            catch (_: Exception) { throw ExportException(Fault.DAMAGED) }
        val data = page.conversation
        val transcript = page.transcript
        val warnings = page.warnings
        val raw: JsonObject?
        val rows: JsonArray
        val format: String
        val otherRows = transcript?.arr("rows")
        when {
            data != null -> {
                rows = data.arr("messages") ?: data.arr("linear_conversation") ?: throw ExportException(Fault.EMPTY)
                format = if (data.has("messages")) "mobile" else "linear"
                raw = data
                if (otherRows != null && otherRows.size() != rows.size()) warnings.add("count")
                if (otherRows != null && format == "mobile") {
                    for (i in 0 until minOf(otherRows.size(), rows.size())) {
                        val frame = otherRows[i].takeIf { it.isJsonObject }?.asJsonObject?.obj("frame")
                        val message = rows[i].takeIf { it.isJsonObject }?.asJsonObject
                        if (frame?.str("id") != null && frame.str("id") != message?.str("id")) {
                            warnings.add("count")
                            break
                        }
                    }
                }
                if (data.flag("hasMore") || data.flag("isTruncated")) warnings.add("count")
            }
            otherRows != null && otherRows.size() > 0 -> {
                rows = transcriptRows(otherRows, warnings)
                format = "transcript"
                raw = transcript
            }
            page.visible.size() > 0 -> {
                rows = page.visible
                format = "html"
                raw = null
                warnings.add("rendered")
            }
            else -> throw ExportException(if ("malformed" in warnings) Fault.DAMAGED else Fault.EMPTY)
        }
        if (transcript?.flag("streaming") == true) warnings.add("streaming")
        val shared = data?.obj("sharedContent")
        val shareId = link.substringAfterLast('/')
        val publicId = data?.obj("sharedSource")?.str("id") ?: shared?.obj("source")?.str("id")
        if (publicId != null && !publicId.equals(shareId, true)) throw ExportException(Fault.DAMAGED)
        val messages = JsonArray()
        val ids = mutableMapOf<String, JsonObject>()
        for (row in rows) {
            check()
            val entry = row.takeIf { it.isJsonObject }?.asJsonObject
            val m = if (format == "linear") entry?.obj("message") else entry
            if (m == null) {
                if (format != "linear") warnings.add("unreadable")
                continue
            }
            val meta = m.obj("metadata")
            if (meta?.flag("is_visually_hidden_from_conversation") == true) continue
            val role = m.str("role") ?: m.obj("author")?.str("role")
            if (role == "system" || role == "tool" || role == "developer") continue
            if (role != "assistant" && role != "user") { warnings.add("unreadable"); continue }
            val id = m.str("id") ?: m.obj("source")?.str("messageId")
            if (id != null && ids.put(id, m) != null) {
                warnings.add("duplicate")
                continue
            }
            val source = m.obj("source")
            if (source?.str("status")?.let { it !in setOf("complete", "completed", "finished_successfully") } == true ||
                m.flag("isStreaming") || m.str("status")?.let { it != "finished_successfully" && it != "complete" } == true
            ) warnings.add("streaming")
            val structured = m.obj("content")
            val parts = structured?.arr("parts")
            val strings = parts?.filter { it.isJsonPrimitive && it.asJsonPrimitive.isString }?.map { it.asString }
            val markdown = source?.str("markdown") ?: m.str("markdown")
            val body = m.str("content")?.takeUnless { it.isEmpty() && !markdown.isNullOrEmpty() }
                ?: markdown ?: structured?.str("text")
                ?: strings?.takeIf { it.isNotEmpty() }?.joinToString("")
            val attachments = JsonArray()
            val images = JsonArray()
            fun collect(target: JsonArray, list: JsonArray?) {
                list?.forEach { if (safe(it) && !it.isJsonNull) target.add(it) else warnings.add("unreadable") }
            }
            collect(attachments, m.arr("attachments"))
            collect(attachments, m.arr("fileAttachments"))
            collect(attachments, meta?.arr("attachments"))
            collect(images, m.arr("sharedImages"))
            collect(images, m.arr("images"))
            if (attachments.size() == 0 && images.size() == 0) collect(attachments, m.arr("maskedUploads"))
            parts?.filter { it.isJsonObject }?.forEach {
                val obj = it.asJsonObject
                if (safe(obj) && obj.str("content_type") == "image_asset_pointer") images.add(obj)
                else warnings.add("unreadable")
            }
            if (body.isNullOrEmpty() && images.size() + attachments.size() == 0) warnings.add("unreadable")
            messages.add(JsonObject().apply {
                addProperty("order", messages.size() + 1)
                addProperty("id", id)
                addProperty("role", role)
                addProperty("sent_at", time(m.get("create_time"), false) ?: time(m.get("createdAt"), true))
                addProperty("model", m.str("model") ?: m.str("modelSlug") ?: meta?.str("model_slug"))
                addProperty("content", body)
                addProperty("markdown", markdown ?: body.takeIf { format == "linear" && structured?.str("content_type") == "text" })
                Markdown.index(markdown ?: body, this)
                add("images", images.takeIf { it.size() > 0 })
                add("attachments", attachments.takeIf { it.size() > 0 })
                add("references", source?.arr("references")?.takeIf { it.size() > 0 && safe(it) })
            })
        }
        if (messages.size() == 0) throw ExportException(Fault.EMPTY)
        val expected = data?.get("userMessageCount")?.takeIf { it.isJsonPrimitive }?.asString?.toIntOrNull()
        if (expected != null && expected != messages.count { it.asJsonObject.str("role") == "user" }) warnings.add("count")
        if (shared?.str("lastMessageId")?.let { it != messages[messages.size()-1].asJsonObject.str("id") } == true)
            warnings.add("count")
        if (page.visible.size() > messages.size()) warnings.add("count")
        val original = raw?.takeIf { safe(it) }
        val standard = JsonObject().apply {
            addProperty("schema_version", 1)
            addProperty("title", data?.str("title") ?: shared?.str("title") ?: page.title)
            addProperty("conversation_id", data?.str("conversationId") ?: data?.str("conversation_id"))
            addProperty("share_id", shareId)
            addProperty("source_url", link)
            addProperty("created_at", time(shared?.get("originalCreatedAt"), true) ?: time(data?.get("create_time"), false))
            addProperty("extracted_at", Instant.now().toString())
            addProperty("source_format", format)
            addProperty("message_count", messages.size())
            add("warnings", JsonArray().apply { warnings.forEach { add(it) } })
            add("messages", messages)
        }
        return Export(standard, original)
    }
}
