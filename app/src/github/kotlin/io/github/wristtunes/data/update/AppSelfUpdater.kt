package io.github.wristtunes.data.update

import android.annotation.SuppressLint
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.os.Build
import android.provider.Settings
import androidx.core.net.toUri
import io.github.wristtunes.BuildConfig
import io.github.wristtunes.data.network.DataUsageEventListenerFactory
import io.github.wristtunes.data.network.NetworkTransport
import io.github.wristtunes.data.network.WifiNetworkBinder
import io.github.wristtunes.data.network.WifiNetworkLease
import io.github.wristtunes.data.settings.SettingsRepository
import io.github.wristtunes.ui.state.UserErrorSanitizer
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
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import java.security.MessageDigest
import java.util.concurrent.atomic.AtomicBoolean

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
    private val allowInsecureHttp: Boolean = false,
    private val transportProvider: () -> NetworkTransport = { NetworkTransport.current(context.applicationContext) },
    private val onBytesTransferred: (NetworkTransport, Long) -> Unit = { _, _ -> },
    private val onDiagnosticEvent: (String) -> Unit = {},
    private val onTransferComplete: () -> Unit = {}
) : AppUpdater {
    private val appContext = context.applicationContext
    private val wifiNetworkBinder = WifiNetworkBinder(appContext)
    private val wifiEventListenerFactory = DataUsageEventListenerFactory.create(
        fixedTransport = NetworkTransport.WIFI,
        onBytesTransferred = onBytesTransferred
    )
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
        val transportLabel = UpdateDownloadTransportPolicy.labelFor(transportProvider()) ?: "default"
        val startNs = System.nanoTime()
        onDiagnosticEvent("Check ($transportLabel)")
        scope.launch {
            try {
                // Metadata-only check runs directly on whichever active network is already up
                // (BT proxy, Wi-Fi, or LTE) — never acquire a Wi-Fi lease just for release JSON.
                val result = releaseChecker.checkForUpdate(installedVersion)
                val elapsedMs = ((System.nanoTime() - startNs) / 1_000_000L).coerceAtLeast(0L)
                when (result) {
                    is ReleaseCheckResult.UpdateAvailable -> {
                        lastFailedAutoCheckMs = 0L
                        _state.value = UpdateState.UpdateAvailable(result.update)
                        onDiagnosticEvent("Found v${result.update.versionName} (${elapsedMs}ms)")
                        persistUpdateCheckQuietly(System.currentTimeMillis(), result.update)
                    }
                    is ReleaseCheckResult.UpToDate -> {
                        lastFailedAutoCheckMs = 0L
                        _state.value = UpdateState.UpToDate(result.currentVersion)
                        onDiagnosticEvent("Up to date (${elapsedMs}ms)")
                        persistUpdateCheckQuietly(System.currentTimeMillis(), null)
                    }
                    is ReleaseCheckResult.Failed -> {
                        _state.value = UpdateState.Error(result.message)
                        onDiagnosticEvent("Check failed (${elapsedMs}ms): ${result.message}")
                    }
                }
            } finally {
                onTransferComplete()
            }
        }
    }

    private suspend fun persistUpdateCheckQuietly(epochMs: Long, availableUpdate: AvailableUpdate?) {
        try {
            settingsRepository.recordUpdateCheck(epochMs, availableUpdate)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            // UI state already reflects the completed check; retry persistence on next check.
        }
    }

    /**
     * Metadata-only check executed by [UpdateCheckJobService] while charging on an unmetered
     * network. Never downloads or installs APKs in the background.
     */
    internal suspend fun runBackgroundMetadataCheck(
        installedVersion: String = BuildConfig.VERSION_NAME,
        nowMs: () -> Long = { System.currentTimeMillis() }
    ) {
        val current = _state.value
        if (current is UpdateState.Checking ||
            current is UpdateState.Downloading ||
            current is UpdateState.Committing
        ) {
            return
        }
        val settings = settingsRepository.settingsFlow.first()
        val now = nowMs()
        val transport = transportProvider()
        if (!UpdateCheckPolicy.shouldAutoCheck(
                autoCheckEnabled = settings.autoCheckUpdates,
                hasValidatedInternet = transport != NetworkTransport.OFFLINE,
                lastCheckEpochMs = settings.lastUpdateCheckEpochMs,
                nowEpochMs = now
            )
        ) {
            return
        }
        val transportLabel = UpdateDownloadTransportPolicy.labelFor(transport) ?: "Unmetered"
        val startNs = System.nanoTime()
        onDiagnosticEvent("Bg check ($transportLabel)")
        try {
            val result = releaseChecker.checkForUpdate(installedVersion)
            val elapsedMs = ((System.nanoTime() - startNs) / 1_000_000L).coerceAtLeast(0L)
            when (result) {
                is ReleaseCheckResult.UpdateAvailable -> {
                    lastFailedAutoCheckMs = 0L
                    if (_state.value is UpdateState.Idle || _state.value is UpdateState.UpToDate) {
                        _state.value = UpdateState.UpdateAvailable(result.update)
                    }
                    onDiagnosticEvent("Bg found v${result.update.versionName} (${elapsedMs}ms)")
                    persistUpdateCheckQuietly(now, result.update)
                }
                is ReleaseCheckResult.UpToDate -> {
                    lastFailedAutoCheckMs = 0L
                    onDiagnosticEvent("Bg up to date (${elapsedMs}ms)")
                    persistUpdateCheckQuietly(now, null)
                }
                is ReleaseCheckResult.Failed -> {
                    lastFailedAutoCheckMs = now
                    onDiagnosticEvent("Bg check failed (${elapsedMs}ms): ${result.message}")
                }
            }
        } finally {
            onTransferComplete()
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

            try {
                when (val result = releaseChecker.checkForUpdate(installedVersion)) {
                    is ReleaseCheckResult.UpdateAvailable -> {
                        lastFailedAutoCheckMs = 0L
                        if (_state.value is UpdateState.Idle || _state.value is UpdateState.UpToDate) {
                            _state.value = UpdateState.UpdateAvailable(result.update)
                        }
                        persistUpdateCheckQuietly(checkNow, result.update)
                    }
                    is ReleaseCheckResult.UpToDate -> {
                        lastFailedAutoCheckMs = 0L
                        persistUpdateCheckQuietly(checkNow, null)
                    }
                    is ReleaseCheckResult.Failed -> {
                        lastFailedAutoCheckMs = checkNow
                    }
                }
            } finally {
                onTransferComplete()
            }
        }
    }

    override fun cancelPendingAutoCheck() {
        autoCheckJob?.cancel()
        autoCheckJob = null
    }

    override fun syncBackgroundCheckSchedule(enabled: Boolean) {
        UpdateCheckJobScheduler.sync(appContext, enabled)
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

        try {
            requireSha256Url(release.sha256Url)
        } catch (error: SecurityException) {
            isBusy.set(false)
            onDiagnosticEvent("DL missing checksum")
            _state.value = UpdateState.Error(error.message ?: MISSING_CHECKSUM_MESSAGE)
            return
        }

        scope.launch {
            val packageInstaller = appContext.packageManager.packageInstaller
            var session: PackageInstaller.Session? = null
            var sessionId = -1
            var committed = false
            var wifiLease: WifiNetworkLease? = null

            try {
                val preTransport = transportProvider()
                val startedOnActiveWifi = preTransport == NetworkTransport.WIFI
                _state.value = UpdateState.Downloading(
                    release = release,
                    progress = 0f,
                    isAcquiringWifi = !startedOnActiveWifi,
                    transportLabel = if (startedOnActiveWifi) "Wi-Fi" else null
                )
                if (!startedOnActiveWifi) {
                    onDiagnosticEvent("DL v${release.versionName} acquiring Wi-Fi")
                }

                val acquiredWifiLease = wifiNetworkBinder.acquire(
                    baseClient = httpClient,
                    timeoutMs = WifiNetworkBinder.DEFAULT_ACQUIRE_TIMEOUT_MS,
                    requireValidated = true,
                    eventListenerFactory = wifiEventListenerFactory
                )
                wifiLease = acquiredWifiLease
                val activeClient = acquiredWifiLease?.client ?: httpClient
                val activeTransportLabel = if (acquiredWifiLease != null) {
                    "Wi-Fi"
                } else {
                    UpdateDownloadTransportPolicy.labelFor(transportProvider())
                }
                _state.value = UpdateState.Downloading(
                    release = release,
                    progress = 0f,
                    isAcquiringWifi = false,
                    transportLabel = activeTransportLabel
                )
                onDiagnosticEvent("DL v${release.versionName} via ${activeTransportLabel ?: "default"}")

                // Clear stale/orphaned sessions so interrupted updates never leak watch storage.
                abandonStaleSessions(packageInstaller)

                val downloadResult = try {
                    downloadIntoNewSession(
                        client = activeClient,
                        packageInstaller = packageInstaller,
                        release = release,
                        transportLabel = activeTransportLabel
                    )
                } catch (error: IOException) {
                    val activeLease = wifiLease
                    if (UpdateDownloadTransportPolicy.shouldRetryOnDefaultNetwork(
                            isHttpStatusException = error is HttpStatusException,
                            alreadyRetried = false,
                            hadWifiLease = activeLease != null,
                            startedOnActiveWifi = startedOnActiveWifi
                        )
                    ) {
                        // Wi-Fi dropped or blocked mid-transfer (either pinned lease or active Wi-Fi);
                        // evict stale pooled sockets, abandon the partial session, and retry once.
                        activeLease?.release()
                        wifiLease = null
                        httpClient.connectionPool.evictAll()
                        val fallbackLabel = UpdateDownloadTransportPolicy.labelFor(transportProvider())
                        _state.value = UpdateState.Downloading(
                            release = release,
                            progress = 0f,
                            isAcquiringWifi = false,
                            transportLabel = fallbackLabel
                        )
                        onDiagnosticEvent("DL fallback retry via ${fallbackLabel ?: "default"}")
                        abandonStaleSessions(packageInstaller)
                        downloadIntoNewSession(
                            client = httpClient,
                            packageInstaller = packageInstaller,
                            release = release,
                            transportLabel = fallbackLabel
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
                onDiagnosticEvent("DL verify failed")
                val safeMsg = UserErrorSanitizer.sanitizeThrowable(error, "Update verification failed.")
                    ?: "Update verification failed."
                _state.value = UpdateState.Error(safeMsg)
            } catch (error: Exception) {
                isBusy.set(false)
                val safeMsg = UserErrorSanitizer.sanitizeThrowable(error, "Update download failed.")
                if (safeMsg != null) {
                    onDiagnosticEvent("DL failed: $safeMsg")
                    _state.value = UpdateState.Error(safeMsg)
                }
            } finally {
                if (!committed) {
                    closeQuietly { session?.abandon() }
                    closeQuietly { session?.close() }
                    if (sessionId >= 0) {
                        closeQuietly { packageInstaller.abandonSession(sessionId) }
                    }
                }
                wifiLease?.release()
                onTransferComplete()
            }
        }
    }

    private fun downloadIntoNewSession(
        client: OkHttpClient,
        packageInstaller: PackageInstaller,
        release: AvailableUpdate,
        transportLabel: String?
    ): Pair<Int, PackageInstaller.Session> {
        val shaUrl = requireSha256Url(release.sha256Url)
        val expectedSha256 = fetchExpectedSha256(client, shaUrl)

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
                                    _state.value = UpdateState.Downloading(
                                        release = release,
                                        progress = pct / 100f,
                                        isAcquiringWifi = false,
                                        transportLabel = transportLabel
                                    )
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

            verifySha256OrThrow(expectedSha256, computedSha256)

            return sessionId to session
        } catch (error: Throwable) {
            closeQuietly { session?.abandon() }
            closeQuietly { session?.close() }
            closeQuietly { packageInstaller.abandonSession(sessionId) }
            throw error
        }
    }

    private class HttpStatusException(message: String) : IOException(message)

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
        try {
            packageInstaller.mySessions.forEach { info ->
                closeQuietly { packageInstaller.abandonSession(info.sessionId) }
            }
        } catch (_: Exception) {
            // Best-effort cleanup of stale installer sessions.
        }
    }

    private inline fun closeQuietly(action: () -> Unit) {
        try {
            action()
        } catch (_: Exception) {
            // Session may already be closed or abandoned.
        }
    }

    companion object {
        private const val SESSION_APK_NAME = "wristtunes_ota.apk"
        private const val MAX_SHA256_BYTES = 64 * 1024
        private val SHA256_HEX_REGEX = Regex("^[0-9a-f]{64}$")
        internal const val MISSING_CHECKSUM_MESSAGE =
            "Release is missing SHA-256 checksum. Update aborted."
        internal const val CHECKSUM_MISMATCH_MESSAGE =
            "SHA-256 checksum mismatch. Update aborted."

        internal fun requireSha256Url(sha256Url: String?): String =
            sha256Url?.trim()?.takeIf { it.isNotEmpty() }
                ?: throw SecurityException(MISSING_CHECKSUM_MESSAGE)

        internal fun verifySha256OrThrow(expectedSha256: String, actualSha256: String) {
            val expectedNormalized = parseSha256Checksum(expectedSha256)
                ?: throw SecurityException(CHECKSUM_MISMATCH_MESSAGE)
            val actualNormalized = parseSha256Checksum(actualSha256)
                ?: throw SecurityException(CHECKSUM_MISMATCH_MESSAGE)
            if (!MessageDigest.isEqual(hexToBytes(expectedNormalized), hexToBytes(actualNormalized))) {
                throw SecurityException(CHECKSUM_MISMATCH_MESSAGE)
            }
        }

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
