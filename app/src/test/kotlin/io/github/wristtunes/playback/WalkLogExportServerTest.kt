package io.github.wristtunes.playback

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.HttpURLConnection
import java.net.InetAddress
import java.net.URI
import java.nio.charset.StandardCharsets

class WalkLogExportServerTest {

    @Test
    fun `rfc1918 filter accepts private ipv4 ranges and rejects loopback cgnat link-local and public`() {
        assertTrue(WalkLogExportServer.isPrivateRfc1918Ipv4(InetAddress.getByName("10.0.0.1")))
        assertTrue(WalkLogExportServer.isPrivateRfc1918Ipv4(InetAddress.getByName("172.16.0.5")))
        assertTrue(WalkLogExportServer.isPrivateRfc1918Ipv4(InetAddress.getByName("172.31.255.254")))
        assertTrue(WalkLogExportServer.isPrivateRfc1918Ipv4(InetAddress.getByName("192.168.1.42")))

        assertFalse(WalkLogExportServer.isPrivateRfc1918Ipv4(InetAddress.getByName("127.0.0.1")))
        assertFalse(WalkLogExportServer.isPrivateRfc1918Ipv4(InetAddress.getByName("100.64.0.1")))
        assertFalse(WalkLogExportServer.isPrivateRfc1918Ipv4(InetAddress.getByName("169.254.1.2")))
        assertFalse(WalkLogExportServer.isPrivateRfc1918Ipv4(InetAddress.getByName("172.15.255.255")))
        assertFalse(WalkLogExportServer.isPrivateRfc1918Ipv4(InetAddress.getByName("172.32.0.1")))
        assertFalse(WalkLogExportServer.isPrivateRfc1918Ipv4(InetAddress.getByName("8.8.8.8")))
    }

    @Test
    fun `serves html viewer at nonce with copy button and escaped content raw text at raw suffix and 404 elsewhere`() {
        val samplePayload = buildString {
            appendLine("WristTunes Walk Log")
            appendLine("Events (2, oldest first):")
            appendLine("  12:00:00.000 [NET] Switched LTE -> Wi-Fi")
            append("  12:00:01.000 [ERR] <script>alert(\"x\")</script> & 'quote'")
        }
        val loopback = InetAddress.getByName("127.0.0.1")
        val server = WalkLogExportServer(
            bindAddress = loopback,
            payload = samplePayload,
            nonce = "abc12345",
            timeoutMs = 10_000L
        )
        try {
            assertEquals("http://127.0.0.1:${server.port}/log/abc12345", server.url)

            // 1. HTML viewer at /log/<nonce>
            val htmlConn = URI.create(server.url).toURL().openConnection() as HttpURLConnection
            htmlConn.requestMethod = "GET"
            htmlConn.connectTimeout = 2_000
            htmlConn.readTimeout = 2_000
            assertEquals(200, htmlConn.responseCode)
            assertEquals("text/html; charset=utf-8", htmlConn.getHeaderField("Content-Type"))
            assertEquals("no-store", htmlConn.getHeaderField("Cache-Control"))
            assertEquals("nosniff", htmlConn.getHeaderField("X-Content-Type-Options"))
            assertEquals("no-referrer", htmlConn.getHeaderField("Referrer-Policy"))
            val csp = htmlConn.getHeaderField("Content-Security-Policy").orEmpty()
            assertTrue(csp.contains("default-src 'none'"))
            assertTrue(csp.contains("script-src 'nonce-"))
            assertTrue(csp.contains("style-src 'nonce-"))
            assertTrue(csp.contains("frame-ancestors 'none'"))
            val htmlBody = htmlConn.inputStream.use { String(it.readBytes(), StandardCharsets.UTF_8) }
            assertTrue(htmlBody.contains("Copy Walk Log"))
            assertTrue(htmlBody.contains("execCommand('copy')"))
            assertTrue(htmlBody.contains("Copied!"))
            assertTrue(htmlBody.contains("href=\"/log/abc12345/download\""))
            assertTrue(htmlBody.contains("Download .txt"))
            assertTrue(htmlBody.contains("download=\"${server.downloadFileName}\""))
            assertTrue(htmlBody.contains("href=\"/log/abc12345/raw\""))
            assertTrue(htmlBody.contains("Raw Text"))
            assertTrue(htmlBody.contains("Switched LTE -&gt; Wi-Fi"))
            assertTrue(htmlBody.contains("&lt;script&gt;alert(&quot;x&quot;)&lt;/script&gt; &amp; &#39;quote&#39;"))
            assertFalse(htmlBody.contains("<script>alert("))
            assertFalse(htmlBody.contains("X-Plex-Token="))
            htmlConn.disconnect()

            // 2. Plain text at /log/<nonce>/raw
            val rawConn = URI.create("${server.url}/raw").toURL().openConnection() as HttpURLConnection
            rawConn.requestMethod = "GET"
            rawConn.connectTimeout = 2_000
            rawConn.readTimeout = 2_000
            assertEquals(200, rawConn.responseCode)
            assertEquals("text/plain; charset=utf-8", rawConn.getHeaderField("Content-Type"))
            assertEquals("no-store", rawConn.getHeaderField("Cache-Control"))
            assertEquals("nosniff", rawConn.getHeaderField("X-Content-Type-Options"))
            val rawBody = rawConn.inputStream.use { String(it.readBytes(), StandardCharsets.UTF_8) }
            assertEquals(samplePayload, rawBody)
            rawConn.disconnect()

            // 2b. Attachment download at /log/<nonce>/download
            val dlConn = URI.create("${server.url}/download").toURL().openConnection() as HttpURLConnection
            dlConn.requestMethod = "GET"
            dlConn.connectTimeout = 2_000
            dlConn.readTimeout = 2_000
            assertEquals(200, dlConn.responseCode)
            assertEquals("text/plain; charset=utf-8", dlConn.getHeaderField("Content-Type"))
            assertEquals(
                "attachment; filename=\"${server.downloadFileName}\"",
                dlConn.getHeaderField("Content-Disposition")
            )
            assertTrue(Regex("""^wristtunes-walk-log-\d{8}-\d{4}\.txt$""").matches(server.downloadFileName))
            assertEquals("no-store", dlConn.getHeaderField("Cache-Control"))
            assertEquals("nosniff", dlConn.getHeaderField("X-Content-Type-Options"))
            val dlBody = dlConn.inputStream.use { String(it.readBytes(), StandardCharsets.UTF_8) }
            assertEquals(samplePayload, dlBody)
            dlConn.disconnect()

            // 3. Invalid paths and methods return 404
            for (badPath in listOf(
                "/log/wrong999",
                "/log/wrong999/raw",
                "/log/wrong999/download",
                "/log/abc12345/other",
                "/log/abc12345/",
                "/log/abc12345?x=1",
                "/"
            )) {
                val wrongPathConn = URI.create("http://127.0.0.1:${server.port}$badPath")
                    .toURL().openConnection() as HttpURLConnection
                wrongPathConn.requestMethod = "GET"
                assertEquals("Expected 404 for $badPath", 404, wrongPathConn.responseCode)
                wrongPathConn.disconnect()
            }

            val postHtmlConn = URI.create(server.url).toURL().openConnection() as HttpURLConnection
            postHtmlConn.requestMethod = "POST"
            assertEquals(404, postHtmlConn.responseCode)
            postHtmlConn.disconnect()

            val postRawConn = URI.create("${server.url}/raw").toURL().openConnection() as HttpURLConnection
            postRawConn.requestMethod = "POST"
            assertEquals(404, postRawConn.responseCode)
            postRawConn.disconnect()

            val postDlConn = URI.create("${server.url}/download").toURL().openConnection() as HttpURLConnection
            postDlConn.requestMethod = "POST"
            assertEquals(404, postDlConn.responseCode)
            postDlConn.disconnect()
        } finally {
            server.close()
            server.awaitStopForTest(1_000L)
        }
        assertTrue(server.isClosed)
    }

    @Test
    fun `escapeHtml escapes all five special HTML characters`() {
        assertEquals(
            "&amp;&lt;&gt;&quot;&#39;",
            WalkLogExportServer.escapeHtml("&<>\"'")
        )
    }

    @Test
    fun `nonce generator produces 8 lowercase alphanumeric characters`() {
        val nonce = WalkLogExportServer.generateNonce()
        assertEquals(8, nonce.length)
        assertTrue(nonce.all { it in 'a'..'z' || it in '0'..'9' })
    }
}
