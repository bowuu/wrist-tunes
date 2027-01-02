package io.github.wristtunes.playback

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.HttpURLConnection
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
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
    fun `serves html viewer at root with copy button and escaped content raw at raw download at download and 404 elsewhere`() {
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
            timeoutMs = 10_000L
        )
        try {
            assertEquals("http://127.0.0.1:${server.port}", server.url)

            // 1. HTML viewer at /
            val htmlConn = URI.create("${server.url}/").toURL().openConnection() as HttpURLConnection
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
            assertTrue(htmlBody.contains("href=\"/download\""))
            assertTrue(htmlBody.contains("Download .txt"))
            assertTrue(htmlBody.contains("download=\"${server.downloadFileName}\""))
            assertTrue(htmlBody.contains("href=\"/raw\""))
            assertTrue(htmlBody.contains("Raw Text"))
            assertTrue(htmlBody.contains("Switched LTE -&gt; Wi-Fi"))
            assertTrue(htmlBody.contains("&lt;script&gt;alert(&quot;x&quot;)&lt;/script&gt; &amp; &#39;quote&#39;"))
            assertFalse(htmlBody.contains("<script>alert("))
            assertFalse(htmlBody.contains("X-Plex-Token="))
            htmlConn.disconnect()

            // 2. Plain text at /raw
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

            // 2b. Attachment download at /download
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

            // 2c. Browser favicon probe returns 204 No Content
            val faviconConn = URI.create("${server.url}/favicon.ico")
                .toURL().openConnection() as HttpURLConnection
            faviconConn.requestMethod = "GET"
            faviconConn.connectTimeout = 2_000
            faviconConn.readTimeout = 2_000
            assertEquals(204, faviconConn.responseCode)
            assertEquals("no-store", faviconConn.getHeaderField("Cache-Control"))
            assertEquals("nosniff", faviconConn.getHeaderField("X-Content-Type-Options"))
            faviconConn.disconnect()

            // 3. Unknown paths (including legacy /log/<nonce>) and non-GET methods return 404
            for (badPath in listOf(
                "/log/abc12345",
                "/log/abc12345/raw",
                "/log/abc12345/download",
                "/other",
                "/raw/extra",
                "/download/extra",
                "/?x=1"
            )) {
                val wrongPathConn = URI.create("http://127.0.0.1:${server.port}$badPath")
                    .toURL().openConnection() as HttpURLConnection
                wrongPathConn.requestMethod = "GET"
                assertEquals("Expected 404 for $badPath", 404, wrongPathConn.responseCode)
                wrongPathConn.disconnect()
            }

            for (postPath in listOf("/", "/raw", "/download")) {
                val postConn = URI.create("${server.url}$postPath").toURL().openConnection() as HttpURLConnection
                postConn.requestMethod = "POST"
                assertEquals("Expected 404 for POST $postPath", 404, postConn.responseCode)
                postConn.disconnect()
            }
        } finally {
            server.close()
            server.awaitStopForTest(1_000L)
        }
        assertTrue(server.isClosed)
    }

    @Test
    fun `binds fixed port 7777 by default and falls back cleanly to ephemeral port when busy`() {
        val loopback = InetAddress.getByName("127.0.0.1")
        assertEquals(7777, WalkLogExportServer.DEFAULT_PORT)

        ServerSocket(0, 1, loopback).use { blocker ->
            val busyPort = blocker.localPort
            val fallback = WalkLogExportServer(
                bindAddress = loopback,
                payload = "fallback check",
                preferredPort = busyPort,
                timeoutMs = 5_000L
            )
            try {
                assertNotEquals(busyPort, fallback.port)
                assertTrue(fallback.port > 0)
                assertEquals("http://127.0.0.1:${fallback.port}", fallback.url)

                val conn = URI.create("${fallback.url}/raw").toURL().openConnection() as HttpURLConnection
                conn.requestMethod = "GET"
                assertEquals(200, conn.responseCode)
                assertEquals("fallback check", conn.inputStream.use { String(it.readBytes(), StandardCharsets.UTF_8) })
                conn.disconnect()
            } finally {
                fallback.close()
                fallback.awaitStopForTest(1_000L)
            }
        }

        // Confirm default fixed port 7777 binds cleanly when unoccupied.
        val fixedPortAvailable = runCatching { ServerSocket(WalkLogExportServer.DEFAULT_PORT, 1, loopback).close() }.isSuccess
        if (fixedPortAvailable) {
            val fixed = WalkLogExportServer(
                bindAddress = loopback,
                payload = "fixed port check",
                timeoutMs = 5_000L
            )
            try {
                assertEquals(7777, fixed.port)
                assertEquals("http://127.0.0.1:7777", fixed.url)
            } finally {
                fixed.close()
                fixed.awaitStopForTest(1_000L)
            }
        }
    }

    @Test
    fun `idle speculative preconnect socket does not block concurrent GET root request`() {
        val loopback = InetAddress.getByName("127.0.0.1")
        val server = WalkLogExportServer(
            bindAddress = loopback,
            payload = "concurrent ok",
            preferredPort = 0,
            timeoutMs = 10_000L
        )
        try {
            // Open an idle speculative TCP socket first and keep it open sending zero bytes.
            Socket(loopback, server.port).use { idlePreconnect ->
                Thread.sleep(50L)
                val startNs = System.nanoTime()
                val conn = URI.create("${server.url}/").toURL().openConnection() as HttpURLConnection
                conn.requestMethod = "GET"
                conn.connectTimeout = 1_500
                conn.readTimeout = 1_500
                assertEquals(200, conn.responseCode)
                val body = conn.inputStream.use { String(it.readBytes(), StandardCharsets.UTF_8) }
                val elapsedMs = (System.nanoTime() - startNs) / 1_000_000L
                assertTrue(body.contains("concurrent ok"))
                assertTrue("Expected concurrent GET / well under client timeout, took ${elapsedMs}ms", elapsedMs < 1_500L)
                assertTrue(idlePreconnect.isConnected)
                conn.disconnect()
            }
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
