package io.github.wristtunes.data.offline

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import io.github.wristtunes.R
import io.github.wristtunes.WristTunesApp
import io.github.wristtunes.data.api.MediaUrlBuilder
import io.github.wristtunes.data.api.ProtocolHeaders
import io.github.wristtunes.data.model.DownloadQuality
import io.github.wristtunes.data.model.MediaTrack
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.FileOutputStream
import java.util.UUID
import java.util.concurrent.ConcurrentLinkedQueue

data class DownloadTask(
    val track: MediaTrack,
    val collectionKey: String,
    val collectionType: String,
    val collectionTitle: String,
    val collectionSubtitle: String,
    val collectionTrackCount: Int,
    val position: Int
)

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
class DownloadController(
    private val context: Context
) {
    private val pendingQueue = ConcurrentLinkedQueue<DownloadTask>()
    private val _state = MutableStateFlow(DownloadQueueState())
    val state: StateFlow<DownloadQueueState> = _state.asStateFlow()

    @Volatile
    private var cancelRequested = false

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

    private fun enqueueTasks(tasks: List<DownloadTask>) {
        if (tasks.isEmpty()) return
        cancelRequested = false
        pendingQueue.addAll(tasks)
        val current = _state.value
        val newTotal = if (current.isDownloading) current.totalCount + tasks.size else tasks.size
        val newCompleted = if (current.isDownloading) current.completedCount else 0
        _state.value = current.copy(
            isDownloading = true,
            totalCount = newTotal,
            completedCount = newCompleted,
            lastError = null
        )
        startDownloadService()
    }

    fun pollNext(): DownloadTask? = pendingQueue.poll()

    fun isCancelRequested(): Boolean = cancelRequested

    fun cancelAll() {
        cancelRequested = true
        pendingQueue.clear()
        _state.value = DownloadQueueState()
        context.stopService(Intent(context, OfflineDownloadService::class.java))
    }

    internal fun updateProgress(trackTitle: String, progress: Float) {
        _state.value = _state.value.copy(
            isDownloading = true,
            activeTrackTitle = trackTitle,
            activeProgress = progress.coerceIn(0f, 1f)
        )
    }

    internal fun markTaskFinished(error: String? = null) {
        val current = _state.value
        _state.value = current.copy(
            completedCount = current.completedCount + 1,
            activeProgress = 0f,
            lastError = error ?: current.lastError
        )
    }

    internal fun markQueueIdle() {
        val err = _state.value.lastError
        _state.value = DownloadQueueState(lastError = err)
    }

    private fun startDownloadService() {
        val intent = Intent(context, OfflineDownloadService::class.java)
        ContextCompat.startForegroundService(context, intent)
    }
}

class OfflineDownloadService : Service() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var workerJob: Job? = null

    private val app by lazy { application as WristTunesApp }
    private val controller by lazy { app.container.downloadController }
    private val offlineRepository by lazy { app.container.offlineRepository }
    private val settingsRepository by lazy { app.container.settingsRepository }
    private val httpClient: OkHttpClient by lazy { app.container.httpClient }

    private val notificationManager by lazy {
        getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        ensureChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        startForegroundSafe(buildNotification("Preparing downloads...", 0, 100, indeterminate = true))
        if (workerJob?.isActive != true) {
            workerJob = scope.launch { processQueue() }
        }
        return START_NOT_STICKY
    }

    override fun onTimeout(startId: Int, fgsType: Int) {
        controller.cancelAll()
        stopSelf(startId)
    }

    override fun onDestroy() {
        workerJob?.cancel()
        scope.cancel()
        super.onDestroy()
    }

    private suspend fun processQueue() {
        val createdCollections = mutableSetOf<String>()
        while (!controller.isCancelRequested()) {
            val task = controller.pollNext() ?: break
            val state = controller.state.value
            val trackLabel = "${state.completedCount + 1}/${state.totalCount}: ${task.track.title}"
            controller.updateProgress(task.track.title, 0f)
            notificationManager.notify(
                NOTIFICATION_ID,
                buildNotification(trackLabel, 0, 100, indeterminate = false)
            )

            try {
                downloadTask(task, createdCollections)
                controller.markTaskFinished()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (e: Exception) {
                controller.markTaskFinished(error = e.message ?: "Download failed")
            }
        }
        controller.markQueueIdle()
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private suspend fun downloadTask(task: DownloadTask, createdCollections: MutableSet<String>) {
        val settings = settingsRepository.settingsFlow.first()
        require(settings.hasServerCredentials) { "Not signed in to a media server." }

        val quality = settings.downloadQuality
        val existing = offlineRepository.getTrack(task.track.ratingKey)
        val existingFile = existing?.localFilePath?.let(::File)

        // Ensure collection metadata record exists even if tracks are already cached.
        if (createdCollections.add(task.collectionKey)) {
            offlineRepository.upsertCollection(
                OfflineCollectionEntity(
                    collectionKey = task.collectionKey,
                    type = task.collectionType,
                    title = task.collectionTitle,
                    subtitle = task.collectionSubtitle,
                    localThumbPath = existing?.localThumbPath,
                    trackCount = task.collectionTrackCount
                )
            )
        }

        if (existing != null && existingFile != null && existingFile.exists() && existingFile.length() > 0L) {
            offlineRepository.saveDownloadedTrack(existing, task.collectionKey, task.position)
            return
        }

        val url = MediaUrlBuilder.buildDownloadUrl(
            baseUrl = settings.activeBaseUrl,
            track = task.track,
            quality = quality,
            sessionId = UUID.randomUUID().toString()
        )
        val extension = resolveExtension(quality, task.track.container)
        val targetFile = File(offlineRepository.musicDir, "${task.track.ratingKey}.$extension")
        val tempFile = File(offlineRepository.musicDir, "${task.track.ratingKey}.$extension.part")

        downloadFileWithFallback(
            primaryUrl = url,
            fallbackUrl = if (quality == DownloadQuality.DATA_SAVER_128 && task.track.partKey.isNotBlank()) {
                MediaUrlBuilder.buildDirectUrl(settings.activeBaseUrl, task.track.partKey)
            } else {
                null
            },
            token = settings.activeToken,
            tempFile = tempFile,
            targetFile = targetFile,
            trackTitle = task.track.title
        )

        val localThumbPath = downloadThumbnailBestEffort(
            baseUrl = settings.activeBaseUrl,
            token = settings.activeToken,
            track = task.track
        )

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
            container = extension,
            localFilePath = targetFile.absolutePath,
            localThumbPath = localThumbPath,
            fileSizeBytes = targetFile.length(),
            quality = quality.name
        )

        offlineRepository.saveDownloadedTrack(entity, task.collectionKey, task.position)

        // Attach artwork to collection record when the first track's thumbnail completes.
        if (localThumbPath != null) {
            offlineRepository.upsertCollection(
                OfflineCollectionEntity(
                    collectionKey = task.collectionKey,
                    type = task.collectionType,
                    title = task.collectionTitle,
                    subtitle = task.collectionSubtitle,
                    localThumbPath = localThumbPath,
                    trackCount = task.collectionTrackCount
                )
            )
        }
    }

    private fun downloadFileWithFallback(
        primaryUrl: String,
        fallbackUrl: String?,
        token: String,
        tempFile: File,
        targetFile: File,
        trackTitle: String
    ) {
        val result = runCatching {
            streamToFile(primaryUrl, token, tempFile, targetFile, trackTitle)
        }
        if (result.isFailure && !fallbackUrl.isNullOrBlank() && !controller.isCancelRequested()) {
            streamToFile(fallbackUrl, token, tempFile, targetFile, trackTitle)
        } else {
            result.getOrThrow()
        }
    }

    private fun streamToFile(
        url: String,
        token: String,
        tempFile: File,
        targetFile: File,
        trackTitle: String
    ) {
        tempFile.delete()
        val request = Request.Builder()
            .url(url)
            .header(ProtocolHeaders.TOKEN, token)
            .header(ProtocolHeaders.ACCEPT, "*/*")
            .get()
            .build()

        httpClient.newCall(request).execute().use { response ->
            if (!response.isSuccessful) {
                throw IllegalStateException("Download HTTP ${response.code}")
            }
            val body = response.body ?: throw IllegalStateException("Empty response body")
            val expectedBytes = body.contentLength()
            var copied = 0L
            var lastReportedPct = -1
            val buffer = ByteArray(16 * 1024)

            body.byteStream().use { input ->
                FileOutputStream(tempFile).use { output ->
                    while (true) {
                        if (controller.isCancelRequested()) {
                            tempFile.delete()
                            throw CancellationException("Download cancelled")
                        }
                        val read = input.read(buffer)
                        if (read == -1) break
                        output.write(buffer, 0, read)
                        copied += read
                        if (expectedBytes > 0L) {
                            val pct = ((copied * 100L) / expectedBytes).toInt().coerceIn(0, 100)
                            if (pct != lastReportedPct && (pct == 100 || pct - lastReportedPct >= 4)) {
                                lastReportedPct = pct
                                controller.updateProgress(trackTitle, pct / 100f)
                                notificationManager.notify(
                                    NOTIFICATION_ID,
                                    buildNotification(trackTitle, pct, 100, indeterminate = false)
                                )
                            }
                        }
                    }
                    output.fd.sync()
                }
            }
        }

        if (targetFile.exists()) {
            targetFile.delete()
        }
        check(tempFile.renameTo(targetFile)) { "Unable to finalize downloaded file" }
    }

    private fun downloadThumbnailBestEffort(
        baseUrl: String,
        token: String,
        track: MediaTrack
    ): String? {
        val artUrl = MediaUrlBuilder.buildArtworkUrl(baseUrl, track.thumbPath, sizePx = 280)
            ?: return null
        val key = track.albumRatingKey?.takeIf { it.isNotBlank() } ?: track.ratingKey
        val dest = File(offlineRepository.artDir, "$key.jpg")
        if (dest.exists() && dest.length() > 0L) return dest.absolutePath

        return runCatching {
            val req = Request.Builder()
                .url(artUrl)
                .header(ProtocolHeaders.TOKEN, token)
                .header(ProtocolHeaders.ACCEPT, "image/*")
                .get()
                .build()
            httpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@runCatching null
                val bytes = resp.body?.bytes() ?: return@runCatching null
                dest.writeBytes(bytes)
                dest.absolutePath
            }
        }.getOrNull()
    }

    private fun resolveExtension(quality: DownloadQuality, container: String?): String =
        if (quality.extension.isNotBlank()) {
            quality.extension
        } else {
            container?.lowercase()?.replace(Regex("[^a-z0-9]"), "")?.takeIf { it.isNotBlank() }
                ?: "mp3"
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
        .setSmallIcon(R.mipmap.ic_launcher_round)
        .setContentTitle(getString(R.string.app_name))
        .setContentText(contentText)
        .setOngoing(true)
        .setOnlyAlertOnce(true)
        .setProgress(max, progress, indeterminate)
        .build()

    companion object {
        private const val CHANNEL_ID = "offline_downloads"
        private const val NOTIFICATION_ID = 2001
    }
}
