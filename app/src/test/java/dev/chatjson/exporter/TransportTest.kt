package dev.chatjson.exporter

import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.*
import java.net.*
import java.util.concurrent.CancellationException
import java.util.zip.GZIPOutputStream

class TransportTest {
    @get:Rule val temp = TemporaryFolder()

    class Response(private val code: Int, val body: ByteArray = byteArrayOf()) : HttpURLConnection(URL(LINK)) {
        var length = body.size.toLong()
        var encoding: String? = null
        override fun connect() {}
        override fun disconnect() {}
        override fun usingProxy() = false
        override fun getResponseCode(): Int = if (code < 0) throw SocketTimeoutException() else code
        override fun getContentEncoding() = encoding
        override fun getContentLengthLong() = length
        override fun getInputStream() = body.inputStream()
    }

    @Test fun strictDomainPathAndSingleLink() {
        for (invalid in listOf(LINK.replace("https:", "http:"), "$LINK/more", "https://evil@chatgpt.com/share/"+LINK.substringAfterLast('/'),
            LINK.replace(".com",".com.example.org"), LINK.replace("/share/","/c/"), "bad", "$LINK\n$LINK",
            LINK.replace(".com",".com:8443"), "https://chatgpt.com/share/abc")) {
            assertThrows(ExportException::class.java) { ShareLink.normalize(ShareLink.fromShare(invalid)) }
        }
        assertEquals(LINK, ShareLink.normalize("$LINK/?x=a#b"))
        assertEquals(LINK, ShareLink.normalize(LINK.replace("chatgpt.com", "chat.openai.com")))
    }

    @Test fun statusAndTimeout() {
        for ((status,fault) in mapOf(404 to Fault.MISSING,410 to Fault.MISSING,401 to Fault.RESTRICTED,
            403 to Fault.RESTRICTED, 302 to Fault.RESTRICTED, 429 to Fault.RATE, 206 to Fault.DAMAGED,
            500 to Fault.HTTP, 503 to Fault.HTTP, -1 to Fault.NETWORK)) {
            val error = assertThrows(ExportException::class.java) {
                Transport { Response(status) }.download(LINK, temp.newFile()) {}
            }
            assertEquals(fault,error.fault)
        }
    }

    @Test fun gzipAndDocumentHeaders() {
        val html = fixture("""{"role":"user","content":"سلام"}""")
        val bytes = ByteArrayOutputStream()
        GZIPOutputStream(bytes).use { it.write(html.toByteArray()) }
        val response = Response(200, bytes.toByteArray()).apply { encoding = "gzip" }
        val file = temp.newFile()
        Transport { url -> assertEquals(LINK, url.toString()); response }.download("$LINK?tracking=bad", file) {}
        assertEquals(html, file.readText())
        assertEquals("document", response.getRequestProperty("Sec-Fetch-Dest"))
        assertFalse(response.instanceFollowRedirects)
        assertNull(response.getRequestProperty("Cookie"))
        assertNull(response.getRequestProperty("Authorization"))
    }

    @Test fun shortBodyAndCancel() {
        val response = Response(200, "x".toByteArray()).apply { length = 12 }
        assertEquals(Fault.DAMAGED, assertThrows(ExportException::class.java) {
            Transport { response }.download(LINK, temp.newFile()) {}
        }.fault)
        val client = Transport { Response(200, ByteArray(150000)) }
        assertThrows(CancellationException::class.java) {
            client.download(LINK, temp.newFile()) { client.cancel() }
        }
    }
}
