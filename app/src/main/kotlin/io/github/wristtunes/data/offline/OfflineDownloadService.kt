package io.github.wristtunes.data.offline

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.IBinder
import android.os.SystemClock
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import io.github.wristtunes.MainActivity
import io.github.wristtunes.R
import io.github.wristtunes.WristTunesApp
import io.github.wristtunes.data.api.MediaServerApiException
import io.github.wristtunes.data.api.MediaUrlBuilder
import io.github.wristtunes.data.api.ProtocolHeaders
import io.github.wristtunes.data.api.StreamUrlPlan
import io.github.wristtunes.data.model.DownloadQuality
import io.github.wristtunes.data.model.MediaTrack
import io.github.wristtunes.data.model.TrackRatingHelper
import io.github.wristtunes.data.network.WifiNetworkBinder
import io.github.wristtunes.data.network.WifiNetworkLease
import io.github.wristtunes.data.repository.ServerAuthRepository
import io.github.wristtunes.playback.StreamCacheKeys
import io.github.wristtunes.tile.WristTunesSurfaceUpdater
import io.github.wristtunes.ui.state.UserErrorSanitizer
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import okhttp3.Call
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.util.UUID
import java.util.concurrent.atomic.AtomicReference

data class DownloadTask(
    val track: MediaTrack,
    val collectionKey: String,
    val collectionType: String,
    val collectionTitle: String,
    val collectionSubtitle: String,
    val collectionTrackCount: Int,
    val position: Int
) {
    val dedupKey: String
        get() = "$collectionKey:${track.ratingKey}"
}

data class DownloadQueueState(
    val isDownloading: Boolean = false,
    val activeTrackTitle: String = "",
    val activeProgress: Float = 0f,
    val completedCount: Int = 0,
    val totalCount: Int = 0,
    val lastError: String? = null
)

/**
 * Coordinates queued offline music downloads and exposes reactive progress to the UI.
 */
class DownloadController internal constructor(
    private val onStartService: () -> Unit,
    private val onStopService: () -> Unit
) {
    constructor(context: Context) : this(
        onStartService = {
            ContextCompat.startForegroundService(context, Intent(context, OfflineDownloadService::class.java))
        },
        onStopService = {
            context.stopService(Intent(context, OfflineDownloadService::class.java))
        }
    )

    private val lock = Any()
    private val pendingQueue = ArrayDeque<DownloadTask>()
    private val queuedKeys = mutableSetOf<String>()

    private val _state = MutableStateFlow(DownloadQueueState())
    val state: StateFlow<DownloadQueueState> = _state.asStateFlow()

    private var cancelRequested = false
    private var generation = 0L
    private var workerActive = false

    fun enqueueTrack(track: MediaTrack) {
        enqueueTasks(
            listOf(
                DownloadTask(
                    track = track,
                    collectionKey = OfflineCollectionEntity.trackKey(track.ratingKey),
                    collectionType = "track",
                    collectionTitle = track.title,
                    collectionSubtitle = track.artist,
                    collectionTrackCount = 1,
                    position = 0
                )
            )
        )
    }

    fun enqueueCollection(
        collectionKey: String,
        collectionType: String,
        collectionTitle: String,
        collectionSubtitle: String,
        tracks: List<MediaTrack>
    ) {
        if (tracks.isEmpty()) return
        val tasks = tracks.mapIndexed { index, track ->
            DownloadTask(
                track = track,
                collectionKey = collectionKey,
                collectionType = collectionType,
                collectionTitle = collectionTitle,
                collectionSubtitle = collectionSubtitle,
                collectionTrackCount = tracks.size,
                position = index
            )
        }
        enqueueTasks(tasks)
    }

    fun enqueueTracksWithPositions(
        collectionKey: String,
        collectionType: String,
        collectionTitle: String,
        collectionSubtitle: String,
        collectionTrackCount: Int,
        tracksWithPositions: List<Pair<MediaTrack, Int>>
    ) {
        if (tracksWithPositions.isEmpty()) return
        val tasks = tracksWithPositions.map { (track, position) ->
            DownloadTask(
                track = track,
                collectionKey = collectionKey,
                collectionType = collectionType,
                collectionTitle = collectionTitle,
                collectionSubtitle = collectionSubtitle,
                collectionTrackCount = collectionTrackCount,
                position = position
            )
        }
        enqueueTasks(tasks)
    }

    private fun enqueueTasks(tasks: List<DownloadTask>) {
        if (tasks.isEmpty()) return
        val addedCount: Int
        synchronized(lock) {
            cancelRequested = false
            val freshTasks = tasks.filter { queuedKeys.add(it.dedupKey) }
            if (freshTasks.isEmpty()) return
            pendingQueue.addAll(freshTasks)
            addedCount = freshTasks.size
            _state.update { current ->
                val newTotal = if (current.isDownloading) current.totalCount + addedCount else addedCount
                val newCompleted = if (current.isDownloading) current.completedCount else 0
                current.copy(
                    isDownloading = true,
                    totalCount = newTotal,
                    completedCount = newCompleted,
                    lastError = null
                )
            }
        }
        startDownloadService()
    }

    internal fun acquireWorkerGeneration(): Long? = synchronized(lock) {
        if (workerActive || pendingQueue.isEmpty() || cancelRequested) {
            null
        } else {
            workerActive = true
            generation
        }
    }

    internal fun pollNextOrFinish(runGeneration: Long): DownloadTask? = synchronized(lock) {
        if (runGeneration != generation) {
            return null
        }
        if (cancelRequested) {
            workerActive = false
            return null
        }
        val next = pendingQueue.removeFirstOrNull()
        if (next != null) {
            return next
        }
        workerActive = false
        _state.update { current -> DownloadQueueState(lastError = current.lastError) }
        return null
    }

    internal fun releaseWorker(runGeneration: Long) = synchronized(lock) {
        if (runGeneration == generation) {
            workerActive = false
            if (pendingQueue.isEmpty()) {
                _state.update { current -> DownloadQueueState(lastError = current.lastError) }
            }
        }
    }

    internal fun markTaskDequeuedKeyDone(task: DownloadTask, runGeneration: Long) {
        synchronized(lock) {
            if (runGeneration == generation) {
                queuedKeys.remove(task.dedupKey)
            }
        }
    }

    internal fun isCancelRequested(runGeneration: Long): Boolean = synchronized(lock) {
        cancelRequested || runGeneration != generation
    }

    internal fun abortBatchWithError(runGeneration: Long, error: String) {
        synchronized(lock) {
            if (runGeneration != generation) return
            pendingQueue.clear()
            queuedKeys.clear()
            workerActive = false
            _state.value = DownloadQueueState(lastError = error)
        }
    }

    internal fun cancelForTimeout(error: String = TIMEOUT_ERROR_MESSAGE) {
        synchronized(lock) {
            generation++
            cancelRequested = true
            workerActive = false
            pendingQueue.clear()
            queuedKeys.clear()
            _state.value = DownloadQueueState(lastError = error)
        }
    }

    fun cancelAll() {
        synchronized(lock) {
            generation++
            cancelRequested = true
            workerActive = false
            pendingQueue.clear()
            queuedKeys.clear()
            _state.value = DownloadQueueState()
        }
        onStopService()
    }

    fun clearLastError() {
        _state.update { it.copy(lastError = null) }
    }

    internal fun updateProgress(runGeneration: Long, trackTitle: String, progress: Float) {
        synchronized(lock) {
            if (runGeneration != generation || cancelRequested) return
            _state.update {
                it.copy(
                    isDownloading = true,
                    activeTrackTitle = trackTitle,
                    activeProgress = progress.coerceIn(0f, 1f)
                )
            }
        }
    }

    internal fun markTaskFinished(runGeneration: Long, error: String? = null) {
        synchronized(lock) {
            if (runGeneration != generation) return
            _state.update { current ->
                current.copy(
                    completedCount = (current.completedCount + 1).coerceAtMost(current.totalCount),
                    activeProgress = 0f,
                    lastError = error ?: current.lastError
                )
            }
        }
    }

    private fun startDownloadService() {
        onStartService()
    }

    companion object {
        const val TIMEOUT_ERROR_MESSAGE = "Paused: background download time limit reached"
    }
}

/**
 * Pure, JVM-testable helpers enforcing offline download integrity (exact byte-length verification,
 * empty-file rejection, orphan temp cleanup) and Binder IPC notification throttling.
 */
internal object OfflineDownloadIntegrity {
    fun isOrphanTempFile(fileName: String): Boolean =
        fileName.endsWith(".part") || fileName.endsWith(".tmp")

    fun isExistingFileUsable(file: File?): Boolean =
        file != null && file.isFile && file.length() > 0L

    fun validateCompletedBytes(copiedBytes: Long, expectedBytes: Long): Result<Long> {
        if (copiedBytes <= 0L) {
            return Result.failure(IOException("Downloaded file is empty (0 bytes)"))
        }
        if (expectedBytes > 0L && copiedBytes != expectedBytes) {
            return Result.failure(
                IOException("Download incomplete: received $copiedBytes of $expectedBytes bytes")
            )
        }
        return Result.success(copiedBytes)
    }

    fun commitTempFile(
        tempFile: File,
        targetFile: File,
        copiedBytes: Long,
        expectedBytes: Long
    ): Result<File> {
        val validation = validateCompletedBytes(copiedBytes, expectedBytes)
        if (validation.isFailure) {
            tempFile.delete()
            return Result.failure(validation.exceptionOrNull()!!)
        }
        if (!tempFile.exists() || tempFile.length() <= 0L) {
            tempFile.delete()
            return Result.failure(IOException("Temporary download file missing or empty"))
        }
        if (expectedBytes > 0L && tempFile.length() != expectedBytes) {
            tempFile.delete()
            return Result.failure(
                IOException("Downloaded file size mismatch: ${tempFile.length()} of $expectedBytes bytes")
            )
        }
        if (targetFile.exists()) {
            targetFile.delete()
        }
        if (!tempFile.renameTo(targetFile)) {
            tempFile.delete()
            return Result.failure(IOException("Unable to finalize downloaded file"))
        }
        return Result.success(targetFile)
    }

    fun cleanupOrphanTempFiles(vararg directories: File): Int {
        var deleted = 0
        for (dir in directories) {
            dir.listFiles()?.forEach { file ->
                if (file.isFile && isOrphanTempFile(file.name) && file.delete()) {
                    deleted++
                }
            }
        }
        return deleted
    }
}

internal object DownloadNotificationThrottle {
    const val MIN_INTERVAL_MS = 350L

    fun shouldNotify(
        percent: Int,
        lastNotifiedPercent: Int,
        nowElapsedMs: Long,
        lastNotifiedElapsedMs: Long,
        force: Boolean = false,
        minIntervalMs: Long = MIN_INTERVAL_MS
    ): Boolean {
        if (force) return true
        if (percent <= 0 || percent >= 100) return percent != lastNotifiedPercent
        if (percent == lastNotifiedPercent) return false
        if (lastNotifiedElapsedMs < 0L) return true
        return (nowElapsedMs - lastNotifiedElapsedMs) >= minIntervalMs
    }
}

private class BatchAbortDownloadException(message: String) : IllegalStateException(message)

private data class DownloadedAudioFile(
    val file: File,
    val extension: String,
    val quality: DownloadQuality,
    val audioCodec: String?,
    val bitrateKbps: Int?
)

class OfflineDownloadService : Service() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var workerJob: Job? = null
    private val activeCall = AtomicReference<Call?>(null)
    private val activeWifiLease = AtomicReference<WifiNetworkLease?>(null)
    private val wifiNetworkBinder by lazy { WifiNetworkBinder(applicationContext) }

    @Volatile
    private var latestStartId: Int = 0

    private val app by lazy { application as WristTunesApp }
    private val authRepository by lazy { app.container.authRepository }
    private val controller by lazy { app.container.downloadController }
    private val offlineRepository by lazy { app.container.offlineRepository }
    private val settingsRepository by lazy { app.container.settingsRepository }
    private val streamCacheManager by lazy { app.container.streamCacheManager }
    private val httpClient: OkHttpClient by lazy { app.container.httpClient }

    private val notificationManager by lazy {
        getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
    }

    private val openDownloadedPendingIntent: PendingIntent by lazy {
        val openDownloadedIntent = Intent(this, MainActivity::class.java).apply {
            action = ACTION_OPEN_DOWNLOADED
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP
            putExtra(EXTRA_OPEN_DOWNLOADED, true)
        }
        PendingIntent.getActivity(
            this,
            NOTIFICATION_ID,
            openDownloadedIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        ensureChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        latestStartId = startId
        val activeState = controller.state.value
        val notification = if (workerJob?.isActive == true && activeState.activeTrackTitle.isNotBlank()) {
            val total = activeState.totalCount.coerceAtLeast(1)
            val index = (activeState.completedCount + 1).coerceAtMost(total)
            val pct = (activeState.activeProgress * 100f).toInt().coerceIn(0, 100)
            buildNotification("$index/$total: ${activeState.activeTrackTitle}", pct, 100, indeterminate = false)
        } else {
            buildNotification("Preparing downloads...", 0, 100, indeterminate = true)
        }
        startForegroundSafe(notification)
        val runGeneration = controller.acquireWorkerGeneration()
        if (runGeneration != null) {
            workerJob?.cancel()
            workerJob = scope.launch { processQueue(runGeneration) }
        } else if (!controller.state.value.isDownloading) {
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelfResult(startId)
        }
        return START_NOT_STICKY
    }

    override fun onTimeout(startId: Int, fgsType: Int) {
        controller.cancelForTimeout()
        activeCall.getAndSet(null)?.cancel()
        releaseWifiLease()
        workerJob?.cancel()
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf(startId)
    }

    override fun onDestroy() {
        activeCall.getAndSet(null)?.cancel()
        releaseWifiLease()
        workerJob?.cancel()
        scope.cancel()
        super.onDestroy()
    }

    private fun releaseWifiLease() {
        activeWifiLease.getAndSet(null)?.release()
    }

    private suspend fun processQueue(runGeneration: Long) {
        var wifiUnavailableThisRun = false
        try {
            app.container.ensureInitialized()
            offlineRepository.cleanupStalePartFiles()
            while (true) {
                val task = controller.pollNextOrFinish(runGeneration) ?: break
                val state = controller.state.value
                val total = state.totalCount.coerceAtLeast(1)
                val index = (state.completedCount + 1).coerceAtMost(total)
                val trackLabel = "$index/$total: ${task.track.title}"
                controller.updateProgress(runGeneration, task.track.title, 0f)
                val initialNotifyMs = SystemClock.elapsedRealtime()
                notificationManager.notify(
                    NOTIFICATION_ID,
                    buildNotification(trackLabel, 0, 100, indeterminate = false)
                )

                try {
                    downloadTask(
                        task = task,
                        runGeneration = runGeneration,
                        trackLabel = trackLabel,
                        initialNotifyElapsedMs = initialNotifyMs,
                        wifiUnavailableThisRun = wifiUnavailableThisRun,
                        onWifiUnavailable = { wifiUnavailableThisRun = true }
                    )
                    controller.markTaskFinished(runGeneration)
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (abort: BatchAbortDownloadException) {
                    controller.abortBatchWithError(
                        runGeneration = runGeneration,
                        error = UserErrorSanitizer.sanitizeThrowable(abort, "Downloads paused")
                            ?: "Downloads paused"
                    )
                    break
                } catch (e: Exception) {
                    controller.markTaskFinished(
                        runGeneration = runGeneration,
                        error = UserErrorSanitizer.sanitizeThrowable(e, "Download failed")
                    )
                } finally {
                    controller.markTaskDequeuedKeyDone(task, runGeneration)
                }
            }
        } finally {
            releaseWifiLease()
            controller.releaseWorker(runGeneration)
            app.container.appScope.launch {
                try {
                    app.container.dataUsageTracker.flush(force = true)
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    // Next boundary flush retries accumulated deltas.
                }
            }
            WristTunesSurfaceUpdater.requestTileUpdate(this@OfflineDownloadService, force = true)
            if (!controller.isCancelRequested(runGeneration)) {
                val idToStop = latestStartId
                if (idToStop > 0 && !controller.state.value.isDownloading && stopSelfResult(idToStop)) {
                    stopForeground(STOP_FOREGROUND_REMOVE)
                }
            }
        }
    }

    private suspend fun downloadTask(
        task: DownloadTask,
        runGeneration: Long,
        trackLabel: String,
        initialNotifyElapsedMs: Long,
        wifiUnavailableThisRun: Boolean,
        onWifiUnavailable: () -> Unit
    ) {
        val settings = settingsRepository.settingsFlow.first()
        require(settings.hasServerCredentials) { "Not signed in to a media server." }

        val quality = settings.downloadQuality
        val existing = offlineRepository.getTrack(task.track.ratingKey)
        val existingFile = existing?.localFilePath?.let(::File)

        if (existing != null && existingFile != null && existingFile.exists() && !OfflineDownloadIntegrity.isExistingFileUsable(existingFile)) {
            existingFile.delete()
        }

        if (existing != null && OfflineDownloadIntegrity.isExistingFileUsable(existingFile)) {
            val remoteRating = task.track.userRating?.takeIf { it.isFinite() && it > 0f }
            val entityToSave = if (existing.userRating == null && remoteRating != null) {
                val hasPending = offlineRepository.getPendingRatings().any { it.ratingKey == existing.ratingKey }
                if (hasPending) existing else existing.copy(userRating = remoteRating)
            } else {
                existing
            }
            offlineRepository.saveDownloadedTrack(
                entity = entityToSave,
                collection = OfflineCollectionEntity(
                    collectionKey = task.collectionKey,
                    type = task.collectionType,
                    title = task.collectionTitle,
                    subtitle = task.collectionSubtitle,
                    localThumbPath = entityToSave.localThumbPath,
                    trackCount = task.collectionTrackCount
                ),
                position = task.position
            )
            return
        }

        // Enforce Offline Storage Limit before waking Wi-Fi or pulling any new bytes over network/cache.
        val usedBytes = offlineRepository.usedBytesFlow.first()
        val estimateBytes = StorageGuard.estimateTrackBytes(task.track, quality)
        if (!StorageGuard.canDownload(usedBytes, estimateBytes, settings.offlineStorageLimit)) {
            throw BatchAbortDownloadException("Storage cap (${settings.offlineStorageLimit.shortLabel}) reached")
        }

        // Explicitly request TRANSPORT_WIFI (without requiring NET_CAPABILITY_VALIDATED so LAN
        // servers stay reachable) before enforcing Wi-Fi-only guard, because Wear OS often leaves
        // Wi-Fi asleep until requested. If unavailable or timed out, fall back to default transport
        // unless Wi-Fi-only blocks cellular downloads.
        val cm = getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
        val preAcquireCaps = cm?.activeNetwork
            ?.let { runCatching { cm.getNetworkCapabilities(it) }.getOrNull() }
        val preAcquireIsWifi = preAcquireCaps?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) == true
        val preAcquireIsCellular = preAcquireCaps?.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) == true

        var wifiLease = activeWifiLease.get()
        if (wifiLease == null && !wifiUnavailableThisRun && !preAcquireIsWifi) {
            val acquired = wifiNetworkBinder.acquire(
                baseClient = httpClient,
                timeoutMs = WifiNetworkBinder.DEFAULT_ACQUIRE_TIMEOUT_MS,
                requireValidated = false,
                eventListenerFactory = app.container.wifiDataUsageEventListenerFactory
            )
            if (acquired != null) {
                if (!currentCoroutineContext().isActive || controller.isCancelRequested(runGeneration)) {
                    acquired.release()
                    throw CancellationException("Download cancelled")
                }
                activeWifiLease.getAndSet(acquired)?.release()
                wifiLease = acquired
            } else {
                onWifiUnavailable()
            }
        }

        val effectiveCaps = if (wifiLease == null && !preAcquireIsWifi) {
            cm?.activeNetwork?.let { runCatching { cm.getNetworkCapabilities(it) }.getOrNull() }
        } else {
            preAcquireCaps
        }
        val isWifi = wifiLease != null ||
            effectiveCaps?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) == true
        val isCellular = effectiveCaps?.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) == true ||
            (effectiveCaps == null && preAcquireIsCellular)
        if (StorageGuard.isBlockedByWifiOnly(isCellular, isWifi, settings.downloadOnWifiOnly)) {
            throw BatchAbortDownloadException("Paused: Wi-Fi only is enabled")
        }

        val triedBaseUrls = mutableSetOf<String>()
        var currentBaseUrl = MediaUrlBuilder.normalizeBaseUrl(settings.activeBaseUrl)
        var retriedWithoutWifiLease = false
        var downloaded: DownloadedAudioFile

        while (true) {
            triedBaseUrls.add(currentBaseUrl)
            val plan = MediaUrlBuilder.resolveDownloadPlan(
                baseUrl = currentBaseUrl,
                track = task.track,
                quality = quality,
                sessionId = UUID.randomUUID().toString(),
                clientIdentifier = settings.clientIdentifier
            )

            try {
                downloaded = downloadFileWithFallback(
                    track = task.track,
                    plan = plan,
                    primaryQuality = quality,
                    token = settings.activeToken,
                    trackLabel = trackLabel,
                    initialNotifyElapsedMs = initialNotifyElapsedMs,
                    runGeneration = runGeneration
                )
                break
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (err: Exception) {
                if (!controller.isCancelRequested(runGeneration) &&
                    err is IOException &&
                    err !is MediaServerApiException &&
                    activeWifiLease.get() != null
                ) {
                    releaseWifiLease()
                    onWifiUnavailable()
                    val postDropCaps = cm?.activeNetwork
                        ?.let { runCatching { cm.getNetworkCapabilities(it) }.getOrNull() }
                    val postDropWifi = postDropCaps?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) == true
                    val postDropCellular = postDropCaps?.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) == true
                    if (StorageGuard.isBlockedByWifiOnly(
                            postDropCellular,
                            postDropWifi,
                            settings.downloadOnWifiOnly
                        )
                    ) {
                        throw BatchAbortDownloadException("Paused: Wi-Fi only is enabled")
                    }
                    if (!retriedWithoutWifiLease) {
                        retriedWithoutWifiLease = true
                        continue
                    }
                }
                if (!controller.isCancelRequested(runGeneration) &&
                    ServerAuthRepository.isFailoverEligible(err)
                ) {
                    val alternate = authRepository.failoverFrom(
                        failedBaseUrl = currentBaseUrl,
                        excludeBaseUrls = triedBaseUrls
                    )
                    if (alternate != null) {
                        currentBaseUrl = alternate
                        continue
                    }
                }
                throw err
            }
        }

        val localThumbPath = downloadThumbnailBestEffort(
            baseUrl = currentBaseUrl,
            token = settings.activeToken,
            track = task.track,
            runGeneration = runGeneration
        )

        val pendingRating = offlineRepository.getPendingRatings()
            .firstOrNull { it.ratingKey == task.track.ratingKey }
        val effectiveUserRating = if (pendingRating != null) {
            TrackRatingHelper.normalize(pendingRating.rating)
        } else {
            TrackRatingHelper.normalize(task.track.userRating)
        }

        val entity = OfflineTrackEntity(
            ratingKey = task.track.ratingKey,
            title = task.track.title,
            artist = task.track.artist,
            album = task.track.album,
            albumRatingKey = task.track.albumRatingKey,
            artistRatingKey = task.track.artistRatingKey,
            durationMs = task.track.durationMs,
            trackNumber = task.track.trackNumber,
            thumbPath = task.track.thumbPath,
            partKey = task.track.partKey,
            container = downloaded.extension,
            audioCodec = downloaded.audioCodec,
            bitrateKbps = downloaded.bitrateKbps,
            gainDb = task.track.gainDb,
            userRating = effectiveUserRating,
            localFilePath = downloaded.file.absolutePath,
            localThumbPath = localThumbPath,
            fileSizeBytes = downloaded.file.length(),
            quality = downloaded.quality.name
        )

        offlineRepository.saveDownloadedTrack(
            entity = entity,
            collection = OfflineCollectionEntity(
                collectionKey = task.collectionKey,
                type = task.collectionType,
                title = task.collectionTitle,
                subtitle = task.collectionSubtitle,
                localThumbPath = localThumbPath,
                trackCount = 1
            ),
            position = task.position
        )
    }

    private suspend fun downloadFileWithFallback(
        track: MediaTrack,
        plan: StreamUrlPlan,
        primaryQuality: DownloadQuality,
        token: String,
        trackLabel: String,
        initialNotifyElapsedMs: Long,
        runGeneration: Long
    ): DownloadedAudioFile {
        val primaryExt = OfflineFilePaths.sanitizeExtension(plan.fileExtension)
        val primaryTarget = OfflineFilePaths.resolveContainedFile(
            offlineRepository.musicDir,
            track.ratingKey,
            primaryExt
        )
        val primaryTemp = File(primaryTarget.parentFile, "${primaryTarget.name}.part")
        val primaryCacheKey = StreamCacheKeys.forTrack(
            ratingKey = track.ratingKey,
            qualityTier = StreamCacheKeys.qualityTierForDownload(primaryQuality)
        )
        val savedCodec = if (plan.isDirectPlay) MediaUrlBuilder.normalizeCodec(track) else "opus"
        val savedBitrate = if (plan.isDirectPlay) track.bitrateKbps else primaryQuality.maxBitrateKbps
        val savedQuality = if (plan.isDirectPlay) DownloadQuality.ORIGINAL else primaryQuality

        // Zero-re-download promotion: copy directly from 64 MB SimpleCache when already fully cached.
        if (streamCacheManager.tryPromoteToFile(primaryCacheKey, primaryTemp, primaryTarget) &&
            OfflineDownloadIntegrity.isExistingFileUsable(primaryTarget)
        ) {
            controller.updateProgress(runGeneration, track.title, 1f)
            notificationManager.notify(
                NOTIFICATION_ID,
                buildNotification(trackLabel, 100, 100, indeterminate = false)
            )
            return DownloadedAudioFile(primaryTarget, primaryExt, savedQuality, savedCodec, savedBitrate)
        }

        return try {
            streamToFile(plan.primaryUrl, token, primaryTemp, primaryTarget, track.title, trackLabel, initialNotifyElapsedMs, runGeneration)
            DownloadedAudioFile(primaryTarget, primaryExt, savedQuality, savedCodec, savedBitrate)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (primaryError: Exception) {
            if (controller.isCancelRequested(runGeneration) ||
                ServerAuthRepository.isFailoverEligible(primaryError)
            ) {
                throw primaryError
            }

            // Stage 1 fallback: safe MP3 transcode without conflicting profile-extra directives.
            val transcodeFbUrl = plan.transcodeFallbackUrl
            val transcodeFbExt = plan.transcodeFallbackExtension?.let { OfflineFilePaths.sanitizeExtension(it) }
            if (!transcodeFbUrl.isNullOrBlank() && !transcodeFbExt.isNullOrBlank()) {
                val fbTarget = OfflineFilePaths.resolveContainedFile(
                    offlineRepository.musicDir,
                    track.ratingKey,
                    transcodeFbExt
                )
                val fbTemp = File(fbTarget.parentFile, "${fbTarget.name}.part")
                try {
                    streamToFile(transcodeFbUrl, token, fbTemp, fbTarget, track.title, trackLabel, SystemClock.elapsedRealtime(), runGeneration)
                    return DownloadedAudioFile(
                        file = fbTarget,
                        extension = transcodeFbExt,
                        quality = primaryQuality,
                        audioCodec = "mp3",
                        bitrateKbps = primaryQuality.maxBitrateKbps
                    )
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (fbError: Exception) {
                    if (controller.isCancelRequested(runGeneration) ||
                        ServerAuthRepository.isFailoverEligible(fbError) ||
                        plan.directFallbackUrl.isNullOrBlank()
                    ) {
                        throw fbError
                    }
                }
            }

            // Stage 2 fallback: direct raw file if transcoding is unavailable.
            val directFbUrl = plan.directFallbackUrl
            if (!directFbUrl.isNullOrBlank()) {
                val directExt = OfflineFilePaths.sanitizeExtension(
                    plan.directFallbackExtension ?: track.container
                )
                val directTarget = OfflineFilePaths.resolveContainedFile(
                    offlineRepository.musicDir,
                    track.ratingKey,
                    directExt
                )
                val directTemp = File(directTarget.parentFile, "${directTarget.name}.part")
                streamToFile(directFbUrl, token, directTemp, directTarget, track.title, trackLabel, SystemClock.elapsedRealtime(), runGeneration)
                DownloadedAudioFile(
                    file = directTarget,
                    extension = directExt,
                    quality = DownloadQuality.ORIGINAL,
                    audioCodec = MediaUrlBuilder.normalizeCodec(track),
                    bitrateKbps = track.bitrateKbps
                )
            } else {
                throw primaryError
            }
        }
    }

    private suspend fun streamToFile(
        url: String,
        token: String,
        tempFile: File,
        targetFile: File,
        trackTitle: String,
        trackLabel: String,
        initialNotifyElapsedMs: Long,
        runGeneration: Long
    ) {
        tempFile.delete()
        var finalized = false
        val request = Request.Builder()
            .url(url)
            .header(ProtocolHeaders.TOKEN, token)
            .header(ProtocolHeaders.ACCEPT, "*/*")
            .get()
            .build()
        val activeClient = activeWifiLease.get()?.client ?: httpClient
        val call = activeClient.newCall(request)
        activeCall.set(call)
        val cancelHandle = currentCoroutineContext()[Job]?.invokeOnCompletion { cause ->
            if (cause != null) {
                call.cancel()
            }
        }
        try {
            if (controller.isCancelRequested(runGeneration)) {
                call.cancel()
                throw CancellationException("Download cancelled")
            }

            var expectedBytes = -1L
            var copied = 0L
            call.execute().use { response ->
                if (!response.isSuccessful) {
                    throw MediaServerApiException(response.code, "Download HTTP ${response.code}")
                }
                val body = response.body
                expectedBytes = body.contentLength()
                var lastReportedPct = -1
                var lastNotifiedPct = 0
                var lastNotifiedElapsedMs = initialNotifyElapsedMs
                val buffer = ByteArray(16 * 1024)

                body.byteStream().use { input ->
                    FileOutputStream(tempFile).use { output ->
                        while (true) {
                            if (controller.isCancelRequested(runGeneration) || !currentCoroutineContext().isActive) {
                                call.cancel()
                                throw CancellationException("Download cancelled")
                            }
                            val read = input.read(buffer)
                            if (read == -1) break
                            output.write(buffer, 0, read)
                            copied += read
                            if (expectedBytes > 0L) {
                                // Emit 100% only after integrity verification and atomic rename succeed.
                                val pct = ((copied * 100L) / expectedBytes).toInt().coerceIn(0, 99)
                                if (pct != lastReportedPct && pct - lastReportedPct >= 4) {
                                    lastReportedPct = pct
                                    controller.updateProgress(runGeneration, trackTitle, pct / 100f)
                                    val nowMs = SystemClock.elapsedRealtime()
                                    if (DownloadNotificationThrottle.shouldNotify(
                                            percent = pct,
                                            lastNotifiedPercent = lastNotifiedPct,
                                            nowElapsedMs = nowMs,
                                            lastNotifiedElapsedMs = lastNotifiedElapsedMs
                                        )
                                    ) {
                                        lastNotifiedPct = pct
                                        lastNotifiedElapsedMs = nowMs
                                        notificationManager.notify(
                                            NOTIFICATION_ID,
                                            buildNotification(trackLabel, pct, 100, indeterminate = false)
                                        )
                                    }
                                }
                            }
                        }
                        output.fd.sync()
                    }
                }
            }

            val commitResult = OfflineDownloadIntegrity.commitTempFile(
                tempFile = tempFile,
                targetFile = targetFile,
                copiedBytes = copied,
                expectedBytes = expectedBytes
            )
            commitResult.exceptionOrNull()?.let { throw it }
            finalized = true
            controller.updateProgress(runGeneration, trackTitle, 1f)
            notificationManager.notify(
                NOTIFICATION_ID,
                buildNotification(trackLabel, 100, 100, indeterminate = false)
            )
        } catch (ioe: IOException) {
            if (call.isCanceled() || controller.isCancelRequested(runGeneration) || !currentCoroutineContext().isActive) {
                throw CancellationException("Download cancelled", ioe)
            }
            throw ioe
        } finally {
            cancelHandle?.dispose()
            activeCall.compareAndSet(call, null)
            if (!finalized) {
                tempFile.delete()
            }
        }
    }

    private suspend fun downloadThumbnailBestEffort(
        baseUrl: String,
        token: String,
        track: MediaTrack,
        runGeneration: Long
    ): String? {
        if (controller.isCancelRequested(runGeneration)) return null
        val artUrl = MediaUrlBuilder.buildArtworkUrl(
            baseUrl = baseUrl,
            thumbPath = track.thumbPath,
            sizePx = MediaUrlBuilder.BACKDROP_ARTWORK_SIZE_PX
        )
            ?: return null
        val key = track.albumRatingKey?.takeIf { it.isNotBlank() } ?: track.ratingKey
        val dest = OfflineFilePaths.resolveContainedFile(offlineRepository.artDir, key, "jpg")
        if (dest.exists() && dest.length() > 0L) return dest.absolutePath
        val temp = File(dest.parentFile, "${dest.name}.part")
        var finalized = false
        val req = Request.Builder()
            .url(artUrl)
            .header(ProtocolHeaders.TOKEN, token)
            .header(ProtocolHeaders.ACCEPT, "image/*")
            .get()
            .build()
        val activeClient = activeWifiLease.get()?.client ?: httpClient
        val call = activeClient.newCall(req)
        activeCall.set(call)
        val cancelHandle = currentCoroutineContext()[Job]?.invokeOnCompletion { cause ->
            if (cause != null) {
                call.cancel()
            }
        }

        return try {
            if (controller.isCancelRequested(runGeneration)) {
                call.cancel()
                throw CancellationException("Download cancelled")
            }
            call.execute().use { resp ->
                if (!resp.isSuccessful) return null
                val body = resp.body
                val declaredLen = body.contentLength()
                if (declaredLen > MAX_THUMB_BYTES) return null
                val buffer = ByteArray(8 * 1024)
                var total = 0
                body.byteStream().use { input ->
                    FileOutputStream(temp).use { output ->
                        while (true) {
                            if (controller.isCancelRequested(runGeneration) || !currentCoroutineContext().isActive) {
                                call.cancel()
                                throw CancellationException("Download cancelled")
                            }
                            val read = input.read(buffer)
                            if (read == -1) break
                            total += read
                            if (total > MAX_THUMB_BYTES) return null
                            output.write(buffer, 0, read)
                        }
                        output.fd.sync()
                    }
                }
                if (total == 0 || (declaredLen > 0L && total.toLong() != declaredLen)) return null
                if (dest.exists()) dest.delete()
                if (!temp.renameTo(dest)) return null
                finalized = true
                dest.absolutePath
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            if (call.isCanceled() || controller.isCancelRequested(runGeneration) || !currentCoroutineContext().isActive) {
                throw CancellationException("Download cancelled")
            }
            null
        } finally {
            cancelHandle?.dispose()
            activeCall.compareAndSet(call, null)
            if (!finalized) {
                temp.delete()
            }
        }
    }

    private fun startForegroundSafe(notification: Notification) {
        startForeground(
            NOTIFICATION_ID,
            notification,
            ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
        )
    }

    private fun ensureChannel() {
        val channel = NotificationChannel(
            CHANNEL_ID,
            getString(R.string.download_channel_name),
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            description = getString(R.string.download_channel_description)
        }
        notificationManager.createNotificationChannel(channel)
    }

    private fun buildNotification(
        contentText: String,
        progress: Int,
        max: Int,
        indeterminate: Boolean
    ): Notification = NotificationCompat.Builder(this, CHANNEL_ID)
        .setSmallIcon(R.drawable.ic_stat_wristtunes)
        .setContentTitle(getString(R.string.app_name))
        .setContentText(contentText)
        .setContentIntent(openDownloadedPendingIntent)
        .setOngoing(true)
        .setOnlyAlertOnce(true)
        .setProgress(max, progress, indeterminate)
        .build()

    companion object {
        const val ACTION_OPEN_DOWNLOADED = "io.github.wristtunes.action.OPEN_DOWNLOADED"
        const val EXTRA_OPEN_DOWNLOADED = "extra_open_downloaded"
        private const val CHANNEL_ID = "offline_downloads"
        private const val NOTIFICATION_ID = 2001
        private const val MAX_THUMB_BYTES = 2 * 1024 * 1024
    }
}
