package io.github.wristtunes.playback

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import java.io.BufferedOutputStream
import java.io.Closeable
import java.io.InputStream
import java.net.Inet4Address
import java.net.InetAddress
import java.net.NetworkInterface
import java.net.ServerSocket
import java.net.Socket
import java.net.SocketException
import java.net.SocketTimeoutException
import java.nio.charset.StandardCharsets
import java.security.SecureRandom
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Lightweight, LAN-only, single-session HTTP server for exporting the sanitized in-memory
 * walk log via QR code. Uses only standard JVM sockets (zero extra frameworks or permissions).
 *
 * - Binds strictly to the provided private RFC1918 Wi-Fi IPv4 address (or loopback in tests).
 * - Serves `GET /log/<nonce>` with `200 OK`, `text/plain; charset=utf-8`, `Cache-Control: no-store`.
 * - Rejects every other method/path with `404 Not Found`.
 * - Auto-stops after [timeoutMs] (default 3 minutes) via kernel `SO_TIMEOUT` (zero polling wakeups)
 *   and immediately on [close].
 */
class WalkLogExportServer(
    bindAddress: InetAddress,
    payload: String,
    private val nonce: String = generateNonce(),
    timeoutMs: Long = AUTO_STOP_MS,
    private val onExpired: () -> Unit = {}
) : Closeable {

    private val payloadBytes = payload.toByteArray(StandardCharsets.UTF_8)
    private val expectedPath = "/log/$nonce"
    private val closed = AtomicBoolean(false)
    private val serverSocket = ServerSocket(0, BACKLOG, bindAddress).apply {
        soTimeout = timeoutMs.coerceIn(1L, Int.MAX_VALUE.toLong()).toInt()
    }
    private val deadlineNanos = System.nanoTime() + timeoutMs.coerceAtLeast(1L) * 1_000_000L

    val port: Int = serverSocket.localPort
    val url: String = "http://${bindAddress.hostAddress}:$port$expectedPath"
    val isClosed: Boolean
        get() = closed.get()

    private val acceptThread = Thread(
        { runAcceptLoop() },
        "WalkLogExportServer-$port"
    ).apply {
        isDaemon = true
        start()
    }

    private fun runAcceptLoop() {
        try {
            while (!closed.get()) {
                val remainingMs = (deadlineNanos - System.nanoTime()) / 1_000_000L
                if (remainingMs <= 0L) {
                    handleExpiration()
                    break
                }
                serverSocket.soTimeout = remainingMs.coerceIn(1L, Int.MAX_VALUE.toLong()).toInt()
                val client = try {
                    serverSocket.accept()
                } catch (_: SocketTimeoutException) {
                    handleExpiration()
                    break
                } catch (_: SocketException) {
                    break
                }
                handleClient(client)
            }
        } finally {
            closeSocketQuietly()
        }
    }

    private fun handleExpiration() {
        if (closed.compareAndSet(false, true)) {
            closeSocketQuietly()
            onExpired()
        }
    }

    private fun handleClient(socket: Socket) {
        try {
            socket.soTimeout = CLIENT_SO_TIMEOUT_MS
            val requestLine = readRequestLine(socket.getInputStream())
            val parts = requestLine.split(' ')
            val matched = parts.size >= 2 &&
                parts[0] == "GET" &&
                parts[1] == expectedPath
            val out = BufferedOutputStream(socket.getOutputStream())
            if (matched) {
                writeResponse(
                    out = out,
                    statusLine = "HTTP/1.1 200 OK",
                    body = payloadBytes
                )
            } else {
                writeResponse(
                    out = out,
                    statusLine = "HTTP/1.1 404 Not Found",
                    body = NOT_FOUND_BYTES
                )
            }
            out.flush()
        } catch (_: Exception) {
            // Client dropped or timed out; ignore and keep listening until expiry/close.
        } finally {
            try {
                socket.close()
            } catch (_: Exception) {
                // Socket may already be closed.
            }
        }
    }

    private fun readRequestLine(input: InputStream): String {
        val lineBytes = ArrayList<Byte>(128)
        while (lineBytes.size < MAX_REQUEST_LINE_BYTES) {
            val b = input.read()
            if (b == -1 || b == '\n'.code) break
            if (b != '\r'.code) {
                lineBytes.add(b.toByte())
            }
        }
        // Drain remaining headers up to blank line with strict byte cap to avoid slowloris hangs.
        var totalHeaderBytes = 0
        var prev = -1
        var lineLen = 0
        while (totalHeaderBytes < MAX_HEADER_DRAIN_BYTES) {
            val b = input.read()
            if (b == -1) break
            totalHeaderBytes++
            if (b == '\n'.code) {
                if (lineLen == 0 || (lineLen == 1 && prev == '\r'.code)) break
                lineLen = 0
            } else {
                lineLen++
            }
            prev = b
        }
        return String(lineBytes.toByteArray(), StandardCharsets.US_ASCII)
    }

    private fun writeResponse(
        out: BufferedOutputStream,
        statusLine: String,
        body: ByteArray
    ) {
        val headers = buildString {
            append(statusLine).append("\r\n")
            append("Content-Type: text/plain; charset=utf-8\r\n")
            append("Content-Length: ").append(body.size).append("\r\n")
            append("Cache-Control: no-store\r\n")
            append("X-Content-Type-Options: nosniff\r\n")
            append("Connection: close\r\n")
            append("\r\n")
        }.toByteArray(StandardCharsets.US_ASCII)
        out.write(headers)
        out.write(body)
    }

    private fun closeSocketQuietly() {
        try {
            serverSocket.close()
        } catch (_: Exception) {
            // Server socket may already be closed.
        }
    }

    override fun close() {
        if (closed.compareAndSet(false, true)) {
            closeSocketQuietly()
        }
    }

    internal fun awaitStopForTest(timeoutMs: Long = 1_000L) {
        acceptThread.join(timeoutMs)
    }

    companion object {
        const val AUTO_STOP_MS = 180_000L
        private const val NONCE_LENGTH = 8
        private const val BACKLOG = 4
        private const val CLIENT_SO_TIMEOUT_MS = 3_000
        private const val MAX_REQUEST_LINE_BYTES = 2_048
        private const val MAX_HEADER_DRAIN_BYTES = 8_192
        private const val NONCE_ALPHABET = "abcdefghijklmnopqrstuvwxyz0123456789"
        private val NOT_FOUND_BYTES = "Not Found".toByteArray(StandardCharsets.UTF_8)
        private val secureRandom = SecureRandom()

        fun generateNonce(length: Int = NONCE_LENGTH): String = buildString(length) {
            repeat(length) {
                append(NONCE_ALPHABET[secureRandom.nextInt(NONCE_ALPHABET.length)])
            }
        }

        /**
         * Returns true strictly for RFC1918 private IPv4 ranges (`10.0.0.0/8`,
         * `172.16.0.0/12`, `192.168.0.0/16`). Excludes loopback, link-local, CGNAT, and public IPs.
         */
        fun isPrivateRfc1918Ipv4(address: InetAddress): Boolean {
            if (address !is Inet4Address || address.isLoopbackAddress) return false
            val bytes = address.address
            if (bytes.size != 4) return false
            val b0 = bytes[0].toInt() and 0xFF
            val b1 = bytes[1].toInt() and 0xFF
            return b0 == 10 ||
                (b0 == 172 && b1 in 16..31) ||
                (b0 == 192 && b1 == 168)
        }

        /**
         * Resolves the watch's active private RFC1918 Wi-Fi IPv4 address.
         * Returns null when Wi-Fi is not active or no private IPv4 address is bound.
         */
        fun findPrivateWifiIpv4(context: Context): Inet4Address? {
            val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
                ?: return null
            val active = cm.activeNetwork ?: return null
            val caps = cm.getNetworkCapabilities(active) ?: return null
            if (!caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)) return null

            val fromLinkProps = runCatching {
                cm.getLinkProperties(active)?.linkAddresses
                    ?.mapNotNull { it.address as? Inet4Address }
                    ?.firstOrNull(::isPrivateRfc1918Ipv4)
            }.getOrNull()
            if (fromLinkProps != null) return fromLinkProps

            return runCatching {
                val interfaces = NetworkInterface.getNetworkInterfaces() ?: return@runCatching null
                while (interfaces.hasMoreElements()) {
                    val nif = interfaces.nextElement()
                    if (!nif.isUp || nif.isLoopback || nif.isVirtual) continue
                    if (!nif.name.startsWith("wlan", ignoreCase = true)) continue
                    val addrs = nif.inetAddresses
                    while (addrs.hasMoreElements()) {
                        val addr = addrs.nextElement()
                        if (addr is Inet4Address && isPrivateRfc1918Ipv4(addr)) {
                            return@runCatching addr
                        }
                    }
                }
                null
            }.getOrNull()
        }
    }
}
