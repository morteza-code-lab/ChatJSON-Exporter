package dev.chatjson.exporter

import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.CancellationException
import java.util.zip.GZIPInputStream

enum class Fault { LINK, MISSING, RESTRICTED, RATE, HTTP, EMPTY, DAMAGED, NETWORK, STORAGE, MEMORY, CLIPBOARD, BUSY }
class ExportException(val fault: Fault, val status: Int? = null) : Exception(fault.name)

object ShareLink {
    private val pattern = Regex(
        """https://(?:chatgpt\.com|chat\.openai\.com)/share/((?:e/)?[a-f\d]{8}-(?:[a-f\d]{4}-){3}[a-f\d]{12})/?(?:[?#][^\s]*)?""",
        RegexOption.IGNORE_CASE
    )
    fun normalize(input: String): String {
        val id = pattern.matchEntire(input.trim())?.groupValues?.get(1)
            ?: throw ExportException(Fault.LINK)
        // Never transmit pasted tracking parameters, fragments, credentials or other paths.
        return "https://chatgpt.com/share/" + id.lowercase()
    }

    fun fromShare(text: String): String {
        val urls = Regex("""https?://\S+""", RegexOption.IGNORE_CASE).findAll(text).toList()
        val link = urls.singleOrNull()?.value?.trimEnd('.', ',', '،', ')', '>', ']', '»', '!', '؟')
        return link ?: text.trim()
    }
}

/** One operation per instance. No cookies, credentials, subresources or automatic redirects. */
class Transport(private val connect: (URL) -> HttpURLConnection = { it.openConnection() as HttpURLConnection }) {
    @Volatile private var current: HttpURLConnection? = null
    @Volatile private var cancelled = false

    fun cancel() {
        cancelled = true
        current?.disconnect()
    }

    private fun checkCancelled() {
        if (cancelled || Thread.currentThread().isInterrupted) throw CancellationException()
    }

    fun download(link: String, file: File, progress: (Long) -> Unit) {
        val url = ShareLink.normalize(link)
        val c = connect(URL(url))
        current = c
        try {
            checkCancelled()
            c.instanceFollowRedirects = false
            c.useCaches = false
            c.connectTimeout = 20_000
            c.readTimeout = 45_000
            c.setRequestProperty("User-Agent", "ChatJSON-Exporter/1.0 (Android)")
            c.setRequestProperty("Accept", "text/html,application/xhtml+xml")
            c.setRequestProperty("Sec-Fetch-Dest", "document")
            c.setRequestProperty("Sec-Fetch-Mode", "navigate")
            c.setRequestProperty("Accept-Encoding", "gzip")
            val status = c.responseCode
            if (status != 200) throw ExportException(when (status) {
                404, 410 -> Fault.MISSING
                401, 403, in 300..399 -> Fault.RESTRICTED
                429 -> Fault.RATE
                206 -> Fault.DAMAGED
                else -> Fault.HTTP
            }, status)
            val gzip = "gzip".equals(c.contentEncoding, true)
            val length = c.contentLengthLong
            val stream = c.inputStream
            var count = 0L
            (if (gzip) GZIPInputStream(stream) else stream).use { input ->
                local { file.outputStream().buffered() }.use { out ->
                    val buffer = ByteArray(32768)
                    var nextUpdate = 0L
                    while (true) {
                        checkCancelled()
                        val size = input.read(buffer)
                        if (size == -1) break
                        local { out.write(buffer, 0, size) }
                        count += size
                        if (count >= nextUpdate) {
                            progress(count)
                            nextUpdate = count + 131072
                        }
                    }
                    local { out.flush() }
                }
            }
            if (count == 0L || (!gzip && length >= 0 && length != count)) throw ExportException(Fault.DAMAGED)
        } catch (e: IOException) {
            checkCancelled()
            throw ExportException(Fault.NETWORK)
        } finally {
            current = null
            c.disconnect()
        }
    }

    private inline fun <T> local(block: () -> T) = try { block() }
        catch (_: IOException) { throw ExportException(Fault.STORAGE) }
}
