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
    fun `serves sanitized payload at matching nonce rejects wrong paths and methods and closes cleanly`() {
        val samplePayload = "WristTunes Walk Log\nEvents (1, oldest first):\n  12:00:00.000 [NET] Switched LTE -> Wi-Fi"
        val loopback = InetAddress.getByName("127.0.0.1")
        val server = WalkLogExportServer(
            bindAddress = loopback,
            payload = samplePayload,
            nonce = "abc12345",
            timeoutMs = 10_000L
        )
        try {
            assertEquals("http://127.0.0.1:${server.port}/log/abc12345", server.url)

            val okConn = URI.create(server.url).toURL().openConnection() as HttpURLConnection
            okConn.requestMethod = "GET"
            okConn.connectTimeout = 2_000
            okConn.readTimeout = 2_000
            assertEquals(200, okConn.responseCode)
            assertEquals("text/plain; charset=utf-8", okConn.getHeaderField("Content-Type"))
            assertEquals("no-store", okConn.getHeaderField("Cache-Control"))
            val body = okConn.inputStream.use { String(it.readBytes(), StandardCharsets.UTF_8) }
            assertEquals(samplePayload, body)
            okConn.disconnect()

            val wrongPathConn = URI.create("http://127.0.0.1:${server.port}/log/wrong999")
                .toURL().openConnection() as HttpURLConnection
            wrongPathConn.requestMethod = "GET"
            assertEquals(404, wrongPathConn.responseCode)
            wrongPathConn.disconnect()

            val postConn = URI.create(server.url).toURL().openConnection() as HttpURLConnection
            postConn.requestMethod = "POST"
            assertEquals(404, postConn.responseCode)
            postConn.disconnect()
        } finally {
            server.close()
            server.awaitStopForTest(1_000L)
        }
        assertTrue(server.isClosed)
    }

    @Test
    fun `nonce generator produces 8 lowercase alphanumeric characters`() {
        val nonce = WalkLogExportServer.generateNonce()
        assertEquals(8, nonce.length)
        assertTrue(nonce.all { it in 'a'..'z' || it in '0'..'9' })
    }
}
