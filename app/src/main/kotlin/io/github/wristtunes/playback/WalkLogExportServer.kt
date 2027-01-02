package io.github.wristtunes.playback

import android.content.Context
import android.net.ConnectivityManager
import android.net.LinkProperties
import android.net.Network
import android.net.NetworkCapabilities
import java.io.BufferedOutputStream
import java.io.Closeable
import java.io.InputStream
import java.net.BindException
import java.net.Inet4Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.NetworkInterface
import java.net.ServerSocket
import java.net.Socket
import java.net.SocketException
import java.net.SocketTimeoutException
import java.nio.charset.StandardCharsets
import java.security.SecureRandom
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CountDownLatch
import java.util.concurrent.RejectedExecutionException
import java.util.concurrent.SynchronousQueue
import java.util.concurrent.ThreadFactory
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

/**
 * Lightweight, LAN-only, single-session HTTP server for exporting the sanitized in-memory
 * walk log via QR code. Uses only standard JVM sockets (zero extra frameworks or permissions).
 *
 * - Binds strictly to the provided private RFC1918 Wi-Fi IPv4 address (or loopback in tests)
 *   on fixed port [DEFAULT_PORT] (`7777`), falling back cleanly to an ephemeral port only if
 *   port `7777` is already in use.
 * - Serves `GET /` as a tiny, self-contained dark-mode HTML page with a 1-tap copy button
 *   (Clipboard API + hidden-textarea `execCommand('copy')` fallback for LAN HTTP), a
 *   **Download `.txt`** button hitting `GET /download` with
 *   `Content-Disposition: attachment; filename="wristtunes-walk-log-YYYYMMDD-HHMM.txt"`,
 *   HTML-escaped `<pre>` viewer, `GET /raw` as `text/plain; charset=utf-8`, and
 *   `GET /favicon.ico` as `204 No Content`.
 * - Handles concurrent browser connections (bounded pool) so speculative preconnect sockets
 *   never block a real `GET /`.
 * - Rejects every other method/path with `404 Not Found`.
 * - Auto-stops after [timeoutMs] (default 3 minutes) via kernel `SO_TIMEOUT` (zero polling wakeups)
 *   and immediately on [close].
 */
class WalkLogExportServer(
    bindAddress: InetAddress,
    payload: String,
    preferredPort: Int = DEFAULT_PORT,
    timeoutMs: Long = AUTO_STOP_MS,
    exportedAtMs: Long = System.currentTimeMillis(),
    private val onExpired: () -> Unit = {}
) : Closeable {

    val downloadFileName: String = formatDownloadFileName(exportedAtMs)
    private val rawPayloadBytes = payload.toByteArray(StandardCharsets.UTF_8)
    private val cspNonce = generateNonce(CSP_NONCE_LENGTH)
    private val htmlPayloadBytes = renderHtmlPage(
        payload = payload,
        rawPath = RAW_PATH,
        downloadPath = DOWNLOAD_PATH,
        downloadFileName = downloadFileName,
        cspNonce = cspNonce
    ).toByteArray(StandardCharsets.UTF_8)
    private val closed = AtomicBoolean(false)
    private val readyLatch = CountDownLatch(1)
    private val workerSeq = AtomicInteger(1)
    private val activeClients = ConcurrentHashMap.newKeySet<Socket>()
    private val serverSocket = bindServerSocket(bindAddress, preferredPort, timeoutMs)
    private val deadlineNanos = System.nanoTime() + timeoutMs.coerceAtLeast(1L) * 1_000_000L

    val port: Int = serverSocket.localPort
    val url: String = "http://${bindAddress.hostAddress}:$port"
    val isClosed: Boolean
        get() = closed.get()

    private val clientExecutor = ThreadPoolExecutor(
        0,
        MAX_CONCURRENT_CLIENTS,
        15L,
        TimeUnit.SECONDS,
        SynchronousQueue(),
        ThreadFactory { runnable ->
            Thread(runnable, "WalkLogExportClient-$port-${workerSeq.getAndIncrement()}").apply {
                isDaemon = true
            }
        }
    )

    private val acceptThread = Thread(
        { runAcceptLoop() },
        "WalkLogExportServer-$port"
    ).apply {
        isDaemon = true
        start()
    }

    init {
        // Ensure the accept thread is actively running before exposing `url` / QR code.
        try {
            readyLatch.await(1L, TimeUnit.SECONDS)
        } catch (_: InterruptedException) {
            Thread.currentThread().interrupt()
        }
    }

    private fun runAcceptLoop() {
        try {
            readyLatch.countDown()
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
                dispatchClient(client)
            }
        } finally {
            readyLatch.countDown()
            clientExecutor.shutdownNow()
            closeSocketQuietly()
        }
    }

    private fun dispatchClient(client: Socket) {
        if (closed.get()) {
            closeQuietly(client)
            return
        }
        activeClients.add(client)
        try {
            clientExecutor.execute { handleClient(client) }
        } catch (_: RejectedExecutionException) {
            activeClients.remove(client)
            closeQuietly(client)
        }
    }

    private fun handleExpiration() {
        if (closed.compareAndSet(false, true)) {
            shutdownActiveResources()
            onExpired()
        }
    }

    private fun handleClient(socket: Socket) {
        try {
            if (closed.get()) return
            socket.soTimeout = CLIENT_SO_TIMEOUT_MS
            val requestLine = readRequestLine(socket.getInputStream())
            if (requestLine.isBlank()) {
                // Speculative browser preconnect socket closed before sending HTTP request.
                return
            }
            val parts = requestLine.split(' ')
            val method = parts.getOrNull(0)
            val path = parts.getOrNull(1)
            val out = BufferedOutputStream(socket.getOutputStream())
            when {
                method == "GET" && path == ROOT_PATH -> {
                    writeResponse(
                        out = out,
                        statusLine = "HTTP/1.1 200 OK",
                        contentType = "text/html; charset=utf-8",
                        contentSecurityPolicy = htmlCspHeader(cspNonce),
                        body = htmlPayloadBytes
                    )
                }
                method == "GET" && path == RAW_PATH -> {
                    writeResponse(
                        out = out,
                        statusLine = "HTTP/1.1 200 OK",
                        contentType = "text/plain; charset=utf-8",
                        contentSecurityPolicy = STRICT_PLAIN_CSP,
                        body = rawPayloadBytes
                    )
                }
                method == "GET" && path == DOWNLOAD_PATH -> {
                    writeResponse(
                        out = out,
                        statusLine = "HTTP/1.1 200 OK",
                        contentType = "text/plain; charset=utf-8",
                        contentSecurityPolicy = STRICT_PLAIN_CSP,
                        body = rawPayloadBytes,
                        contentDisposition = "attachment; filename=\"$downloadFileName\""
                    )
                }
                method == "GET" && path == FAVICON_PATH -> {
                    writeNoContentResponse(
                        out = out,
                        contentSecurityPolicy = STRICT_PLAIN_CSP
                    )
                }
                else -> {
                    writeResponse(
                        out = out,
                        statusLine = "HTTP/1.1 404 Not Found",
                        contentType = "text/plain; charset=utf-8",
                        contentSecurityPolicy = STRICT_PLAIN_CSP,
                        body = NOT_FOUND_BYTES
                    )
                }
            }
            out.flush()
        } catch (_: Exception) {
            // Client dropped or timed out; ignore and keep listening until expiry/close.
        } finally {
            activeClients.remove(socket)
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
        contentType: String,
        contentSecurityPolicy: String,
        body: ByteArray,
        contentDisposition: String? = null
    ) {
        val headers = buildString {
            append(statusLine).append("\r\n")
            append("Content-Type: ").append(contentType).append("\r\n")
            if (!contentDisposition.isNullOrBlank()) {
                append("Content-Disposition: ").append(contentDisposition).append("\r\n")
            }
            append("Content-Length: ").append(body.size).append("\r\n")
            append("Cache-Control: no-store\r\n")
            append("X-Content-Type-Options: nosniff\r\n")
            append("Referrer-Policy: no-referrer\r\n")
            append("Content-Security-Policy: ").append(contentSecurityPolicy).append("\r\n")
            append("Connection: close\r\n")
            append("\r\n")
        }.toByteArray(StandardCharsets.US_ASCII)
        out.write(headers)
        out.write(body)
    }

    private fun writeNoContentResponse(
        out: BufferedOutputStream,
        contentSecurityPolicy: String
    ) {
        val headers = buildString {
            append("HTTP/1.1 204 No Content\r\n")
            append("Cache-Control: no-store\r\n")
            append("X-Content-Type-Options: nosniff\r\n")
            append("Referrer-Policy: no-referrer\r\n")
            append("Content-Security-Policy: ").append(contentSecurityPolicy).append("\r\n")
            append("Connection: close\r\n")
            append("\r\n")
        }.toByteArray(StandardCharsets.US_ASCII)
        out.write(headers)
    }

    private fun closeSocketQuietly() {
        closeQuietly(serverSocket)
    }

    private fun closeQuietly(closeable: Closeable) {
        try {
            closeable.close()
        } catch (_: Exception) {
            // Socket may already be closed.
        }
    }

    private fun shutdownActiveResources() {
        clientExecutor.shutdownNow()
        closeSocketQuietly()
        val iterator = activeClients.iterator()
        while (iterator.hasNext()) {
            val client = iterator.next()
            iterator.remove()
            closeQuietly(client)
        }
    }

    override fun close() {
        if (closed.compareAndSet(false, true)) {
            shutdownActiveResources()
        }
    }

    internal fun awaitStopForTest(timeoutMs: Long = 1_000L) {
        acceptThread.join(timeoutMs)
        clientExecutor.awaitTermination(timeoutMs, TimeUnit.MILLISECONDS)
    }

    companion object {
        const val DEFAULT_PORT = 7777
        const val ROOT_PATH = "/"
        const val RAW_PATH = "/raw"
        const val DOWNLOAD_PATH = "/download"
        const val FAVICON_PATH = "/favicon.ico"
        const val AUTO_STOP_MS = 180_000L
        private const val NONCE_LENGTH = 8
        private const val CSP_NONCE_LENGTH = 24
        private const val BACKLOG = 16
        private const val MAX_CONCURRENT_CLIENTS = 8
        private const val CLIENT_SO_TIMEOUT_MS = 2_500
        private const val MAX_REQUEST_LINE_BYTES = 2_048
        private const val MAX_HEADER_DRAIN_BYTES = 8_192
        private const val NONCE_ALPHABET = "abcdefghijklmnopqrstuvwxyz0123456789"
        private const val STRICT_PLAIN_CSP = "default-src 'none'; frame-ancestors 'none'"
        private val NOT_FOUND_BYTES = "Not Found".toByteArray(StandardCharsets.UTF_8)
        private val secureRandom = SecureRandom()

        internal fun shouldEnableReuseAddress(): Boolean =
            !System.getProperty("os.name").orEmpty().startsWith("Windows", ignoreCase = true)

        internal fun bindServerSocket(
            bindAddress: InetAddress,
            preferredPort: Int,
            timeoutMs: Long,
            allowReuseAddress: Boolean = shouldEnableReuseAddress()
        ): ServerSocket {
            fun createBound(port: Int): ServerSocket {
                val socket = ServerSocket()
                try {
                    // On Linux/Android, SO_REUSEADDR avoids TIME_WAIT BindException when reopening
                    // fixed port 7777 while still rejecting duplicate active listeners.
                    // On Windows JVM, disable it so an already-bound port deterministically triggers
                    // BindException and falls back to an ephemeral port.
                    socket.reuseAddress = allowReuseAddress
                    socket.bind(InetSocketAddress(bindAddress, port), BACKLOG)
                    return socket
                } catch (e: Exception) {
                    try {
                        socket.close()
                    } catch (_: Exception) {
                        // Ignore close failure while propagating original bind error.
                    }
                    throw e
                }
            }
            val socket = if (preferredPort > 0) {
                try {
                    createBound(preferredPort)
                } catch (_: BindException) {
                    createBound(0)
                }
            } else {
                createBound(0)
            }
            socket.soTimeout = timeoutMs.coerceIn(1L, Int.MAX_VALUE.toLong()).toInt()
            return socket
        }

        internal fun htmlCspHeader(cspNonce: String): String =
            "default-src 'none'; style-src 'nonce-$cspNonce'; script-src 'nonce-$cspNonce'; " +
                "base-uri 'none'; form-action 'none'; frame-ancestors 'none'"

        internal fun escapeHtml(raw: String): String = buildString(raw.length + 16) {
            for (ch in raw) {
                when (ch) {
                    '&' -> append("&amp;")
                    '<' -> append("&lt;")
                    '>' -> append("&gt;")
                    '"' -> append("&quot;")
                    '\'' -> append("&#39;")
                    else -> append(ch)
                }
            }
        }

        internal fun formatDownloadFileName(exportedAtMs: Long): String {
            val stamp = SimpleDateFormat("yyyyMMdd-HHmm", Locale.US).format(Date(exportedAtMs))
            return "wristtunes-walk-log-$stamp.txt"
        }

        internal fun renderHtmlPage(
            payload: String,
            rawPath: String,
            downloadPath: String,
            downloadFileName: String,
            cspNonce: String
        ): String {
            val escapedLog = escapeHtml(payload)
            val escapedRawPath = escapeHtml(rawPath)
            val escapedDownloadPath = escapeHtml(downloadPath)
            val escapedFileName = escapeHtml(downloadFileName)
            val escapedNonce = escapeHtml(cspNonce)
            return buildString(escapedLog.length + 2_500) {
                append("<!doctype html>")
                append("<html lang=\"en\"><head><meta charset=\"utf-8\">")
                append("<meta name=\"viewport\" content=\"width=device-width,initial-scale=1\">")
                append("<title>WristTunes Walk Log</title>")
                append("<style nonce=\"").append(escapedNonce).append("\">")
                append(":root{color-scheme:dark;}")
                append("*{box-sizing:border-box;}")
                append("body{margin:0;padding:16px;background:#0b0e12;color:#f3f6fa;")
                append("font-family:-apple-system,BlinkMacSystemFont,'Segoe UI',Roboto,sans-serif;}")
                append(".wrap{max-width:760px;margin:0 auto;}")
                append(".head{display:flex;align-items:baseline;justify-content:space-between;gap:8px;margin-bottom:12px;}")
                append("h1{margin:0;font-size:18px;font-weight:700;letter-spacing:-0.01em;}")
                append(".badge{font-size:12px;color:#9eaab8;}")
                append(".actions{display:flex;gap:10px;align-items:center;margin-bottom:12px;flex-wrap:wrap;}")
                append("button,.download,.raw{border:0;border-radius:12px;padding:12px 18px;font-size:15px;")
                append("font-weight:600;cursor:pointer;text-decoration:none;display:inline-flex;")
                append("align-items:center;justify-content:center;line-height:1.1;}")
                append("button{background:#ff7a00;color:#2e1200;min-width:152px;transition:background .15s;}")
                append("button:active{transform:scale(0.98);}")
                append("button.copied{background:#2ecc71;color:#042914;}")
                append(".download,.raw{background:#1b232c;color:#f3f6fa;border:1px solid #333d49;}")
                append(".note{margin:0 0 10px;font-size:12px;color:#9eaab8;}")
                append("pre{margin:0;padding:14px;background:#10151a;border:1px solid #26303c;")
                append("border-radius:14px;overflow:auto;max-height:70vh;white-space:pre-wrap;")
                append("word-break:break-word;font-family:ui-monospace,SFMono-Regular,Menlo,Consolas,monospace;")
                append("font-size:12.5px;line-height:1.45;color:#e6edf3;}")
                append("</style></head><body><main class=\"wrap\">")
                append("<div class=\"head\"><h1>WristTunes Walk Log</h1>")
                append("<span class=\"badge\">LAN only · Sanitized</span></div>")
                append("<div class=\"actions\">")
                append("<button type=\"button\" id=\"copyBtn\">Copy Walk Log</button>")
                append("<a class=\"download\" href=\"").append(escapedDownloadPath)
                append("\" download=\"").append(escapedFileName).append("\">Download .txt</a>")
                append("<a class=\"raw\" href=\"").append(escapedRawPath).append("\">Raw Text</a>")
                append("</div>")
                append("<p class=\"note\">Auth tokens and query strings are automatically stripped.</p>")
                append("<pre id=\"walkLog\">").append(escapedLog).append("</pre>")
                append("</main><script nonce=\"").append(escapedNonce).append("\">")
                append("(function(){")
                append("var btn=document.getElementById('copyBtn');")
                append("var pre=document.getElementById('walkLog');")
                append("var timer=null;")
                append("function done(label,ok){")
                append("btn.textContent=label;")
                append("btn.classList.toggle('copied',!!ok);")
                append("if(timer){clearTimeout(timer);}")
                append("timer=setTimeout(function(){btn.textContent='Copy Walk Log';btn.classList.remove('copied');},2200);")
                append("}")
                append("function fallback(text){")
                append("var ta=document.createElement('textarea');")
                append("ta.value=text;ta.setAttribute('readonly','');")
                append("ta.style.position='fixed';ta.style.top='-9999px';ta.style.left='-9999px';ta.style.opacity='0';")
                append("document.body.appendChild(ta);ta.focus();ta.select();ta.setSelectionRange(0,text.length);")
                append("var ok=false;try{ok=document.execCommand('copy');}catch(e){ok=false;}")
                append("document.body.removeChild(ta);")
                append("if(ok){done('Copied!',true);}else{")
                append("try{var r=document.createRange();r.selectNodeContents(pre);")
                append("var s=window.getSelection();s.removeAllRanges();s.addRange(r);}catch(e){}")
                append("done('Selected',false);")
                append("}}")
                append("btn.addEventListener('click',function(){")
                append("var text=pre.textContent||'';")
                append("if(window.isSecureContext&&navigator.clipboard&&navigator.clipboard.writeText){")
                append("navigator.clipboard.writeText(text).then(function(){done('Copied!',true);},function(){fallback(text);});")
                append("}else{fallback(text);}")
                append("});")
                append("})();")
                append("</script></body></html>")
            }
        }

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
         * Extracts the first private RFC1918 IPv4 address from [linkProperties], or null if none.
         */
        fun findPrivateWifiIpv4FromLinkProperties(linkProperties: LinkProperties?): Inet4Address? =
            runCatching {
                linkProperties?.linkAddresses
                    ?.mapNotNull { it.address as? Inet4Address }
                    ?.firstOrNull(::isPrivateRfc1918Ipv4)
            }.getOrNull()

        /**
         * Scans active non-loopback `wlan*` interfaces for a private RFC1918 IPv4 address.
         */
        fun findPrivateWifiIpv4OnWlanInterface(): Inet4Address? = runCatching {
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

        /**
         * Resolves the watch's private RFC1918 Wi-Fi IPv4 address from [wifiNetwork] (preferred,
         * so Wear OS BT-proxy remaining the default active network does not hide an acquired Wi-Fi
         * link) or from `ConnectivityManager.activeNetwork` when [wifiNetwork] is null.
         */
        fun findPrivateWifiIpv4(context: Context, wifiNetwork: Network? = null): Inet4Address? {
            val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
                ?: return null
            val target = wifiNetwork ?: cm.activeNetwork ?: return null
            val caps = cm.getNetworkCapabilities(target) ?: return null
            if (!caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)) return null

            val fromLinkProps = runCatching {
                findPrivateWifiIpv4FromLinkProperties(cm.getLinkProperties(target))
            }.getOrNull()
            if (fromLinkProps != null) return fromLinkProps

            return findPrivateWifiIpv4OnWlanInterface()
        }
    }
}
