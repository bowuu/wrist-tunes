package io.github.wristtunes.data.update

import android.annotation.SuppressLint
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.os.Build
import android.provider.Settings
import androidx.core.net.toUri
import io.github.wristtunes.BuildConfig
import io.github.wristtunes.data.settings.SettingsRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.ConnectionPool
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import java.security.MessageDigest
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.coroutines.resume

/**
 * Streams signed APKs from GitHub Releases directly into Android's [PackageInstaller]
 * session API using the unauthenticated `githubOkHttpClient`.
 *
 * Temporarily requests a validated Wi-Fi network during APK downloads so updates avoid slow
 * Bluetooth proxy stalls on Wear OS, falling back cleanly to the default connection (LTE or
 * Bluetooth proxy) if Wi-Fi is unavailable or drops mid-transfer.
 */
class AppSelfUpdater(
    context: Context,
    private val httpClient: OkHttpClient,
    private val releaseChecker: GitHubReleaseChecker,
    private val settingsRepository: SettingsRepository,
    private val allowInsecureHttp: Boolean = false
) : AppUpdater {
    private val appContext = context.applicationContext
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val isBusy = AtomicBoolean(false)
    private var autoCheckJob: Job? = null
    @Volatile
    private var lastFailedAutoCheckMs: Long = 0L

    override val isSelfUpdateEnabled: Boolean = true

    private val _state = MutableStateFlow<UpdateState>(UpdateState.Idle)
    override val state: StateFlow<UpdateState> = _state.asStateFlow()

    override fun checkForUpdates(installedVersion: String) {
        if (!tryBeginCheck()) return
        autoCheckJob?.cancel()
        autoCheckJob = null
        scope.launch {
            when (val result = releaseChecker.checkForUpdate(installedVersion)) {
                is ReleaseCheckResult.UpdateAvailable -> {
                    settingsRepository.setCachedAvailableUpdate(result.update)
                    settingsRepository.setLastUpdateCheckEpochMs(System.currentTimeMillis())
                    lastFailedAutoCheckMs = 0L
                    _state.value = UpdateState.UpdateAvailable(result.update)
                }
                is ReleaseCheckResult.UpToDate -> {
                    settingsRepository.clearCachedAvailableUpdate()
                    settingsRepository.setLastUpdateCheckEpochMs(System.currentTimeMillis())
                    lastFailedAutoCheckMs = 0L
                    _state.value = UpdateState.UpToDate(result.currentVersion)
                }
                is ReleaseCheckResult.Failed -> {
                    _state.value = UpdateState.Error(result.message)
                }
            }
        }
    }

    private fun tryBeginCheck(): Boolean {
        while (true) {
            val current = _state.value
            if (current is UpdateState.Checking ||
                current is UpdateState.Downloading ||
                current is UpdateState.Committing
            ) {
                return false
            }
            if (_state.compareAndSet(current, UpdateState.Checking)) {
                return true
            }
        }
    }

    /**
     * Piggybacks a throttled 24-hour GitHub Releases check onto foreground app open when
     * an active validated internet connection is already up (zero background wakeups or jobs).
     */
    override fun maybeAutoCheckOnForeground(
        hasValidatedInternet: () -> Boolean,
        installedVersion: String,
        nowMs: () -> Long
    ) {
        if (autoCheckJob?.isActive == true) return
        val current = _state.value
        if (current is UpdateState.Checking ||
            current is UpdateState.Downloading ||
            current is UpdateState.Committing
        ) {
            return
        }
        if (!hasValidatedInternet()) return

        autoCheckJob = scope.launch {
            val initialSettings = settingsRepository.settingsFlow.first()
            val initialNow = nowMs()
            if (!UpdateCheckPolicy.shouldAutoCheck(
                    autoCheckEnabled = initialSettings.autoCheckUpdates,
                    hasValidatedInternet = hasValidatedInternet(),
                    lastCheckEpochMs = initialSettings.lastUpdateCheckEpochMs,
                    nowEpochMs = initialNow
                )
            ) {
                return@launch
            }
            if (lastFailedAutoCheckMs > 0L &&
                initialNow >= lastFailedAutoCheckMs &&
                initialNow - lastFailedAutoCheckMs < UpdateCheckPolicy.FAILURE_RETRY_BACKOFF_MS
            ) {
                return@launch
            }

            delay(UpdateCheckPolicy.FOREGROUND_SETTLE_DELAY_MS)

            val latestSettings = settingsRepository.settingsFlow.first()
            val checkNow = nowMs()
            val latestState = _state.value
            if (latestState is UpdateState.Checking ||
                latestState is UpdateState.Downloading ||
                latestState is UpdateState.Committing ||
                !UpdateCheckPolicy.shouldAutoCheck(
                    autoCheckEnabled = latestSettings.autoCheckUpdates,
                    hasValidatedInternet = hasValidatedInternet(),
                    lastCheckEpochMs = latestSettings.lastUpdateCheckEpochMs,
                    nowEpochMs = checkNow
                )
            ) {
                return@launch
            }

            when (val result = releaseChecker.checkForUpdate(installedVersion)) {
                is ReleaseCheckResult.UpdateAvailable -> {
                    settingsRepository.setCachedAvailableUpdate(result.update)
                    settingsRepository.setLastUpdateCheckEpochMs(checkNow)
                    lastFailedAutoCheckMs = 0L
                    if (_state.value is UpdateState.Idle || _state.value is UpdateState.UpToDate) {
                        _state.value = UpdateState.UpdateAvailable(result.update)
                    }
                }
                is ReleaseCheckResult.UpToDate -> {
                    settingsRepository.clearCachedAvailableUpdate()
                    settingsRepository.setLastUpdateCheckEpochMs(checkNow)
                    lastFailedAutoCheckMs = 0L
                }
                is ReleaseCheckResult.Failed -> {
                    lastFailedAutoCheckMs = checkNow
                }
            }
        }
    }

    override fun cancelPendingAutoCheck() {
        autoCheckJob?.cancel()
        autoCheckJob = null
    }

    override fun startUpdate(release: AvailableUpdate) {
        if (!isBusy.compareAndSet(false, true)) return

        if (!appContext.packageManager.canRequestPackageInstalls()) {
            isBusy.set(false)
            _state.value = UpdateState.RequiresPermission
            openInstallPermissionSettings()
            return
        }

        if (!GitHubReleaseChecker.isAllowedUrl(release.apkUrl, allowInsecureHttp)) {
            isBusy.set(false)
            _state.value = UpdateState.Error("Blocked non-HTTPS update URL.")
            return
        }

        scope.launch {
            val packageInstaller = appContext.packageManager.packageInstaller
            var session: PackageInstaller.Session? = null
            var sessionId = -1
            var committed = false
            var wifiLease: WifiNetworkLease? = null
            var wifiPool: ConnectionPool? = null

            try {
                _state.value = UpdateState.Downloading(release, 0f)

                val acquiredWifiLease = acquireWifiNetwork()
                wifiLease = acquiredWifiLease
                val activeClient = if (acquiredWifiLease != null) {
                    val pool = ConnectionPool(1, 30, TimeUnit.SECONDS)
                    wifiPool = pool
                    httpClient.newBuilder()
                        .socketFactory(acquiredWifiLease.network.socketFactory)
                        .dns { host -> acquiredWifiLease.network.getAllByName(host).toList() }
                        .connectionPool(pool)
                        .build()
                } else {
                    httpClient
                }

                // Clear stale/orphaned sessions so interrupted updates never leak watch storage.
                abandonStaleSessions(packageInstaller)

                val downloadResult = try {
                    downloadIntoNewSession(
                        client = activeClient,
                        packageInstaller = packageInstaller,
                        release = release
                    )
                } catch (error: IOException) {
                    if (wifiLease != null && error !is HttpStatusException) {
                        // Wi-Fi dropped or blocked mid-transfer; release it and retry once on default transport.
                        wifiPool?.evictAll()
                        wifiPool = null
                        wifiLease.release()
                        wifiLease = null
                        _state.value = UpdateState.Downloading(release, 0f)
                        abandonStaleSessions(packageInstaller)
                        downloadIntoNewSession(
                            client = httpClient,
                            packageInstaller = packageInstaller,
                            release = release
                        )
                    } else {
                        throw error
                    }
                }
                sessionId = downloadResult.first
                session = downloadResult.second

                _state.value = UpdateState.Committing

                val statusIntent = Intent(appContext, UpdateInstallReceiver::class.java).apply {
                    action = UpdateInstallReceiver.ACTION_INSTALL_STATUS
                    setPackage(appContext.packageName)
                }
                val pendingIntentFlags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE
                } else {
                    PendingIntent.FLAG_UPDATE_CURRENT
                }
                val statusReceiver = PendingIntent.getBroadcast(
                    appContext,
                    sessionId,
                    statusIntent,
                    pendingIntentFlags
                )

                session.commit(statusReceiver.intentSender)
                committed = true
                session.close()
                session = null
            } catch (cancelled: CancellationException) {
                isBusy.set(false)
                throw cancelled
            } catch (error: SecurityException) {
                isBusy.set(false)
                _state.value = UpdateState.Error(error.message ?: "Update verification failed.")
            } catch (error: Exception) {
                isBusy.set(false)
                _state.value = UpdateState.Error(error.message ?: "Update download failed.")
            } finally {
                if (!committed) {
                    runCatching { session?.abandon() }
                    runCatching { session?.close() }
                    if (sessionId >= 0) {
                        runCatching { packageInstaller.abandonSession(sessionId) }
                    }
                }
                wifiPool?.evictAll()
                wifiLease?.release()
            }
        }
    }

    private fun downloadIntoNewSession(
        client: OkHttpClient,
        packageInstaller: PackageInstaller,
        release: AvailableUpdate
    ): Pair<Int, PackageInstaller.Session> {
        val expectedSha256 = release.sha256Url?.let { shaUrl ->
            fetchExpectedSha256(client, shaUrl)
        }

        val params = PackageInstaller.SessionParams(
            PackageInstaller.SessionParams.MODE_FULL_INSTALL
        ).apply {
            setAppPackageName(appContext.packageName)
            if (release.apkSizeBytes > 0L) {
                setSize(release.apkSizeBytes)
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED)
            }
        }

        val sessionId = packageInstaller.createSession(params)
        var session: PackageInstaller.Session? = null
        try {
            session = packageInstaller.openSession(sessionId)

            val request = Request.Builder()
                .url(release.apkUrl)
                .header(GitHubReleaseChecker.HEADER_USER_AGENT, GitHubReleaseChecker.VALUE_USER_AGENT)
                .get()
                .build()

            val computedSha256 = client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) {
                    throw HttpStatusException("Download failed (HTTP ${response.code}).")
                }
                val body = response.body
                val contentLength = body.contentLength()
                val totalBytes = when {
                    contentLength > 0L -> contentLength
                    release.apkSizeBytes > 0L -> release.apkSizeBytes
                    else -> -1L
                }
                val digest = MessageDigest.getInstance("SHA-256")
                var copied = 0L
                var lastReportedPct = -1
                val buffer = ByteArray(16 * 1024)

                session.openWrite(SESSION_APK_NAME, 0L, totalBytes).use { output ->
                    body.byteStream().use { input ->
                        while (true) {
                            val read = input.read(buffer)
                            if (read == -1) break
                            output.write(buffer, 0, read)
                            digest.update(buffer, 0, read)
                            copied += read
                            if (totalBytes > 0L) {
                                val pct = ((copied * 100L) / totalBytes).toInt().coerceIn(0, 100)
                                if (pct != lastReportedPct && (pct == 100 || pct - lastReportedPct >= 2)) {
                                    lastReportedPct = pct
                                    _state.value = UpdateState.Downloading(release, pct / 100f)
                                }
                            }
                        }
                    }
                    if (contentLength > 0L && copied != contentLength) {
                        throw IOException("Incomplete download ($copied/$contentLength bytes).")
                    }
                    if (copied <= 0L) {
                        throw IOException("Downloaded APK was empty.")
                    }
                    output.flush()
                    session.fsync(output)
                }

                digest.digest().toHexStringLower()
            }

            if (expectedSha256 != null) {
                val expectedBytes = hexToBytes(expectedSha256)
                val actualBytes = hexToBytes(computedSha256)
                if (!MessageDigest.isEqual(expectedBytes, actualBytes)) {
                    throw SecurityException("SHA-256 checksum mismatch. Update aborted.")
                }
            }

            return sessionId to session
        } catch (error: Throwable) {
            runCatching { session?.abandon() }
            runCatching { session?.close() }
            runCatching { packageInstaller.abandonSession(sessionId) }
            throw error
        }
    }

    private suspend fun acquireWifiNetwork(): WifiNetworkLease? {
        val connectivityManager = appContext.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
            ?: return null
        val activeCaps = connectivityManager.getNetworkCapabilities(connectivityManager.activeNetwork)
        if (activeCaps != null &&
            activeCaps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) &&
            activeCaps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
        ) {
            return null
        }

        val request = NetworkRequest.Builder()
            .addTransportType(NetworkCapabilities.TRANSPORT_WIFI)
            .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
            .build()

        return withTimeoutOrNull(WIFI_ACQUIRE_TIMEOUT_MS) {
            suspendCancellableCoroutine { cont ->
                val resumed = AtomicBoolean(false)
                val released = AtomicBoolean(false)
                val callback = object : ConnectivityManager.NetworkCallback() {
                    private fun maybeResumeIfValidated(network: Network, caps: NetworkCapabilities?) {
                        if (caps == null ||
                            !caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) ||
                            !caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
                        ) {
                            return
                        }
                        if (!resumed.compareAndSet(false, true)) return
                        if (cont.isActive) {
                            cont.resume(
                                WifiNetworkLease(network) {
                                    if (released.compareAndSet(false, true)) {
                                        runCatching { connectivityManager.unregisterNetworkCallback(this) }
                                    }
                                }
                            )
                        } else if (released.compareAndSet(false, true)) {
                            runCatching { connectivityManager.unregisterNetworkCallback(this) }
                        }
                    }

                    override fun onAvailable(network: Network) {
                        maybeResumeIfValidated(network, connectivityManager.getNetworkCapabilities(network))
                    }

                    override fun onCapabilitiesChanged(network: Network, networkCapabilities: NetworkCapabilities) {
                        maybeResumeIfValidated(network, networkCapabilities)
                    }

                    override fun onUnavailable() {
                        if (!resumed.compareAndSet(false, true)) return
                        if (released.compareAndSet(false, true)) {
                            runCatching { connectivityManager.unregisterNetworkCallback(this) }
                        }
                        if (cont.isActive) {
                            cont.resume(null)
                        }
                    }
                }
                cont.invokeOnCancellation {
                    if (!resumed.get() && released.compareAndSet(false, true)) {
                        runCatching { connectivityManager.unregisterNetworkCallback(callback) }
                    }
                }
                try {
                    connectivityManager.requestNetwork(request, callback, WIFI_ACQUIRE_TIMEOUT_MS.toInt())
                } catch (_: SecurityException) {
                    released.set(true)
                    if (resumed.compareAndSet(false, true) && cont.isActive) cont.resume(null)
                } catch (_: RuntimeException) {
                    released.set(true)
                    if (resumed.compareAndSet(false, true) && cont.isActive) cont.resume(null)
                }
            }
        }
    }

    private class HttpStatusException(message: String) : IOException(message)

    private class WifiNetworkLease(
        val network: Network,
        private val onRelease: () -> Unit
    ) {
        fun release() = onRelease()
    }

    // Launched from Application context (non-Activity), where Android requires FLAG_ACTIVITY_NEW_TASK.
    @SuppressLint("WearRecents")
    fun openInstallPermissionSettings(): Boolean {
        return runCatching {
            val intent = Intent(
                Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                "package:${appContext.packageName}".toUri()
            ).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            appContext.startActivity(intent)
        }.isSuccess
    }

    internal fun onInstallStatus(newState: UpdateState) {
        isBusy.set(false)
        _state.value = newState
    }

    internal fun onInstallSucceeded() {
        isBusy.set(false)
        scope.launch {
            settingsRepository.clearCachedAvailableUpdate()
        }
        _state.value = UpdateState.UpToDate(BuildConfig.VERSION_NAME)
    }

    private fun fetchExpectedSha256(client: OkHttpClient, sha256Url: String): String {
        if (!GitHubReleaseChecker.isAllowedUrl(sha256Url, allowInsecureHttp)) {
            throw SecurityException("Blocked non-HTTPS checksum URL.")
        }
        val request = Request.Builder()
            .url(sha256Url)
            .header(GitHubReleaseChecker.HEADER_USER_AGENT, GitHubReleaseChecker.VALUE_USER_AGENT)
            .get()
            .build()
        return client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) {
                throw HttpStatusException("Unable to fetch checksum (HTTP ${response.code}).")
            }
            val body = response.body
            val bytes = body.byteStream().use { input ->
                val out = ByteArray(MAX_SHA256_BYTES + 1)
                var total = 0
                while (total < out.size) {
                    val read = input.read(out, total, out.size - total)
                    if (read == -1) break
                    total += read
                }
                if (total > MAX_SHA256_BYTES) {
                    throw IOException("Checksum file unexpectedly large.")
                }
                out.copyOf(total)
            }
            val text = bytes.toString(Charsets.UTF_8)
            parseSha256Checksum(text) ?: throw IOException("Malformed SHA-256 checksum file.")
        }
    }

    private fun abandonStaleSessions(packageInstaller: PackageInstaller) {
        runCatching {
            packageInstaller.mySessions.forEach { info ->
                runCatching { packageInstaller.abandonSession(info.sessionId) }
            }
        }
    }

    companion object {
        private const val SESSION_APK_NAME = "wristtunes_ota.apk"
        private const val MAX_SHA256_BYTES = 64 * 1024
        private const val WIFI_ACQUIRE_TIMEOUT_MS = 10_000L
        private val SHA256_HEX_REGEX = Regex("^[0-9a-f]{64}$")

        internal fun parseSha256Checksum(raw: String): String? {
            val token = raw.trim()
                .lineSequence()
                .firstOrNull { it.isNotBlank() }
                ?.trim()
                ?.split(Regex("\\s+"))
                ?.firstOrNull()
                ?.lowercase()
                ?: return null
            return token.takeIf { SHA256_HEX_REGEX.matches(it) }
        }

        private fun ByteArray.toHexStringLower(): String =
            joinToString(separator = "") { "%02x".format(it) }

        private fun hexToBytes(hex: String): ByteArray =
            ByteArray(hex.length / 2) { idx ->
                hex.substring(idx * 2, idx * 2 + 2).toInt(16).toByte()
            }
    }
}
