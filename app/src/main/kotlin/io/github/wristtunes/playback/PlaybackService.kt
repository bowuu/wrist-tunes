package io.github.wristtunes.playback

import android.app.PendingIntent
import android.content.Intent
import android.os.Bundle
import androidx.annotation.OptIn
import androidx.core.net.toUri
import androidx.core.os.bundleOf
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.HttpDataSource
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.session.LibraryResult
import androidx.media3.session.MediaLibraryService
import androidx.media3.session.MediaSession
import androidx.media3.session.SessionError
import androidx.wear.tiles.TileService
import com.google.common.collect.ImmutableList
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import io.github.wristtunes.MainActivity
import io.github.wristtunes.WristTunesApp
import io.github.wristtunes.data.api.MediaUrlBuilder
import io.github.wristtunes.data.offline.OfflineRepository
import io.github.wristtunes.tile.QuickResumeTileService
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import java.io.File
import java.io.IOException

/**
 * Standalone foreground [MediaLibraryService] backed by Media3 [ExoPlayer].
 *
 * - Dynamically uses [C.WAKE_MODE_LOCAL] for offline `file://` tracks and [C.WAKE_MODE_NETWORK]
 *   for remote streams so Wi-Fi is not held awake unnecessarily during offline playback.
 * - Handles audio focus and becoming-noisy pauses automatically.
 * - Uses [DefaultDataSource.Factory] wrapping [OkHttpDataSource.Factory] so local `file://` URIs
 *   read straight from watch flash with zero network usage, while remote HTTP(S) streams receive
 *   auth headers via `AuthHeaderInterceptor`.
 */
class PlaybackService : MediaLibraryService() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var mediaLibrarySession: MediaLibrarySession? = null
    private var failoverJob: Job? = null
    private var failoverMediaId: String? = null
    private lateinit var player: ExoPlayer

    private val app by lazy { application as WristTunesApp }
    private val authRepository by lazy { app.container.authRepository }
    private val offlineRepository: OfflineRepository by lazy { app.container.offlineRepository }
    private val settingsRepository by lazy { app.container.settingsRepository }

    @OptIn(UnstableApi::class)
    override fun onCreate() {
        super.onCreate()

        val httpDataSourceFactory = OkHttpDataSource.Factory(app.container.httpClient)
        val schemeAwareDataSourceFactory = DefaultDataSource.Factory(this, httpDataSourceFactory)
        val mediaSourceFactory = DefaultMediaSourceFactory(schemeAwareDataSourceFactory)

        val audioAttributes = AudioAttributes.Builder()
            .setUsage(C.USAGE_MEDIA)
            .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
            .build()

        player = ExoPlayer.Builder(this)
            .setMediaSourceFactory(mediaSourceFactory)
            .setAudioAttributes(audioAttributes, /* handleAudioFocus = */ true)
            .setHandleAudioBecomingNoisy(true)
            .setWakeMode(C.WAKE_MODE_LOCAL)
            .build()

        player.addListener(object : Player.Listener {
            override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
                if (mediaItem?.mediaId != failoverMediaId) {
                    failoverJob?.cancel()
                    failoverJob = null
                    failoverMediaId = null
                }
                updateWakeModeFor(mediaItem)
                if (mediaItem != null) {
                    val extras = mediaItem.mediaMetadata.extras
                    val offlineOnly = extras?.getBoolean(EXTRA_IS_OFFLINE, false) ?: false
                    serviceScope.launch {
                        settingsRepository.updateLastPlayed(
                            trackKey = mediaItem.mediaId,
                            title = mediaItem.mediaMetadata.title?.toString().orEmpty(),
                            artist = mediaItem.mediaMetadata.artist?.toString().orEmpty(),
                            album = mediaItem.mediaMetadata.albumTitle?.toString().orEmpty(),
                            offlineOnly = offlineOnly
                        )
                        runCatching {
                            TileService.getUpdater(this@PlaybackService)
                                .requestUpdate(QuickResumeTileService::class.java)
                        }
                    }
                }
            }

            override fun onPlayerError(error: PlaybackException) {
                val current = player.currentMediaItem ?: return
                val extras = current.mediaMetadata.extras
                val currentUri = current.localConfiguration?.uri?.toString().orEmpty()
                val isLocal = current.localConfiguration?.uri?.scheme == "file"
                if (isLocal || currentUri.isBlank()) return

                if (isPlaybackFailoverEligible(error)) {
                    val currentBaseUrl = extractOriginUrl(currentUri)
                    if (!currentBaseUrl.isNullOrBlank()) {
                        val failedIndex = player.currentMediaItemIndex
                        val failedMediaId = current.mediaId
                        val failedPositionMs = player.currentPosition.coerceAtLeast(0L)
                        val triedUrls = ArrayList(extras?.getStringArrayList(EXTRA_TRIED_BASE_URLS).orEmpty())
                        if (triedUrls.none { MediaUrlBuilder.sameOrigin(it, currentBaseUrl) }) {
                            triedUrls.add(currentBaseUrl)
                        }
                        failoverJob?.cancel()
                        failoverMediaId = failedMediaId
                        failoverJob = serviceScope.launch {
                            val alternateBaseUrl = authRepository.failoverFrom(
                                failedBaseUrl = currentBaseUrl,
                                excludeBaseUrls = triedUrls.toSet()
                            )
                            withContext(Dispatchers.Main.immediate) {
                                failoverJob = null
                                failoverMediaId = null
                                val active = player.currentMediaItem ?: return@withContext
                                if (player.currentMediaItemIndex != failedIndex || active.mediaId != failedMediaId) {
                                    return@withContext
                                }
                                if (alternateBaseUrl != null) {
                                    val rebasedStream = MediaUrlBuilder.rebaseUrl(currentUri, alternateBaseUrl)
                                    if (rebasedStream != null) {
                                        val nextExtras = (extras?.let { Bundle(it) } ?: Bundle()).apply {
                                            putStringArrayList(EXTRA_TRIED_BASE_URLS, triedUrls)
                                            getString(EXTRA_DIRECT_FALLBACK_URL)?.let { fb ->
                                                MediaUrlBuilder.rebaseUrl(fb, alternateBaseUrl)
                                                    ?.let { putString(EXTRA_DIRECT_FALLBACK_URL, it) }
                                            }
                                            getString(EXTRA_ARTWORK_URL)?.let { art ->
                                                MediaUrlBuilder.rebaseUrl(art, alternateBaseUrl)
                                                    ?.let { putString(EXTRA_ARTWORK_URL, it) }
                                            }
                                        }
                                        val updatedItem = active.buildUpon()
                                            .setUri(rebasedStream.toUri())
                                            .setMediaMetadata(
                                                active.mediaMetadata.buildUpon()
                                                    .setArtworkUri(nextExtras.getString(EXTRA_ARTWORK_URL)?.toUri())
                                                    .setExtras(nextExtras)
                                                    .build()
                                            )
                                            .build()
                                        replaceAndResume(failedIndex, failedPositionMs, updatedItem)
                                        return@withContext
                                    }
                                }
                                tryDirectFallback(active, extras, failedIndex, failedPositionMs)
                            }
                        }
                        return
                    }
                }

                tryDirectFallback(
                    current = current,
                    extras = extras,
                    index = player.currentMediaItemIndex,
                    positionMs = player.currentPosition.coerceAtLeast(0L)
                )
            }
        })

        val openPlayerIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP
            putExtra(EXTRA_OPEN_PLAYER, true)
        }
        val sessionActivity = PendingIntent.getActivity(
            this,
            0,
            openPlayerIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        mediaLibrarySession = MediaLibrarySession.Builder(this, player, libraryCallback)
            .setSessionActivity(sessionActivity)
            .build()
    }

    private fun tryDirectFallback(
        current: MediaItem,
        extras: Bundle?,
        index: Int,
        positionMs: Long
    ) {
        val fallbackUrl = extras?.getString(EXTRA_DIRECT_FALLBACK_URL)
        val alreadyUsedFallback = extras?.getBoolean(EXTRA_USED_DIRECT_FALLBACK, false) ?: false
        if (alreadyUsedFallback || fallbackUrl.isNullOrBlank()) return
        val nextExtras = (extras?.let { Bundle(it) } ?: Bundle()).apply {
            remove(EXTRA_DIRECT_FALLBACK_URL)
            putBoolean(EXTRA_USED_DIRECT_FALLBACK, true)
        }
        val updatedItem = current.buildUpon()
            .setUri(fallbackUrl.toUri())
            .setMediaMetadata(
                current.mediaMetadata.buildUpon()
                    .setExtras(nextExtras)
                    .build()
            )
            .build()
        replaceAndResume(index, positionMs, updatedItem)
    }

    private fun replaceAndResume(index: Int, positionMs: Long, updatedItem: MediaItem) {
        player.replaceMediaItem(index, updatedItem)
        player.seekTo(index, positionMs)
        player.prepare()
        player.play()
    }

    private fun isPlaybackFailoverEligible(error: PlaybackException): Boolean {
        val causes = generateSequence<Throwable>(error.cause) { it.cause }.toList()
        val httpError = causes.filterIsInstance<HttpDataSource.InvalidResponseCodeException>().firstOrNull()
        if (httpError != null) {
            return httpError.responseCode in FAILOVER_HTTP_STATUS_CODES
        }
        return causes.any { it is IOException } ||
            error.errorCode == PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED ||
            error.errorCode == PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT ||
            error.errorCode == PlaybackException.ERROR_CODE_IO_UNSPECIFIED
    }

    private fun extractOriginUrl(rawUrl: String): String? {
        val parsed = rawUrl.toHttpUrlOrNull() ?: return null
        if (parsed.scheme != "http" && parsed.scheme != "https") return null
        return "${parsed.scheme}://${parsed.host}:${parsed.port}"
    }

    private fun updateWakeModeFor(mediaItem: MediaItem?) {
        val isRemote = mediaItem?.localConfiguration?.uri?.scheme
            ?.let { it.equals("http", ignoreCase = true) || it.equals("https", ignoreCase = true) }
            ?: false
        player.setWakeMode(if (isRemote) C.WAKE_MODE_NETWORK else C.WAKE_MODE_LOCAL)
    }

    private val libraryCallback = object : MediaLibrarySession.Callback {
        override fun onGetLibraryRoot(
            session: MediaLibrarySession,
            browser: MediaSession.ControllerInfo,
            params: LibraryParams?
        ): ListenableFuture<LibraryResult<MediaItem>> {
            val root = MediaItem.Builder()
                .setMediaId(ROOT_ID)
                .setMediaMetadata(
                    MediaMetadata.Builder()
                        .setTitle("WristTunes")
                        .setIsBrowsable(true)
                        .setIsPlayable(false)
                        .setMediaType(MediaMetadata.MEDIA_TYPE_FOLDER_MIXED)
                        .build()
                )
                .build()
            return Futures.immediateFuture(LibraryResult.ofItem(root, params))
        }

        override fun onGetChildren(
            session: MediaLibrarySession,
            browser: MediaSession.ControllerInfo,
            parentId: String,
            page: Int,
            pageSize: Int,
            params: LibraryParams?
        ): ListenableFuture<LibraryResult<ImmutableList<MediaItem>>> {
            if (parentId == ROOT_ID) {
                val downloadedFolder = MediaItem.Builder()
                    .setMediaId(DOWNLOADED_NODE_ID)
                    .setMediaMetadata(
                        MediaMetadata.Builder()
                            .setTitle("Downloaded")
                            .setIsBrowsable(true)
                            .setIsPlayable(false)
                            .setMediaType(MediaMetadata.MEDIA_TYPE_FOLDER_ALBUMS)
                            .build()
                    )
                    .build()
                return Futures.immediateFuture(
                    LibraryResult.ofItemList(ImmutableList.of(downloadedFolder), params)
                )
            }
            if (parentId == DOWNLOADED_NODE_ID) {
                val future = com.google.common.util.concurrent.SettableFuture.create<LibraryResult<ImmutableList<MediaItem>>>()
                serviceScope.launch {
                    try {
                        val allItems = offlineRepository.getAllOfflineTracks()
                            .filter { path ->
                                val raw = path.localFilePath
                                !raw.isNullOrBlank() && File(raw).let { it.exists() && it.length() > 0L }
                            }
                        val paged = paginate(allItems, page, pageSize)
                        val mediaItems = paged.map { track ->
                            val localFile = File(requireNotNull(track.localFilePath))
                            val artUri = track.localThumbPath
                                ?.takeIf { File(it).let { f -> f.exists() && f.length() > 0L } }
                                ?.let { android.net.Uri.fromFile(File(it)) }
                            MediaItem.Builder()
                                .setMediaId(track.ratingKey)
                                .setUri(android.net.Uri.fromFile(localFile))
                                .setMediaMetadata(
                                    MediaMetadata.Builder()
                                        .setTitle(track.title)
                                        .setArtist(track.artist)
                                        .setAlbumTitle(track.album)
                                        .setTrackNumber(track.trackNumber)
                                        .setArtworkUri(artUri)
                                        .setIsBrowsable(false)
                                        .setIsPlayable(true)
                                        .setMediaType(MediaMetadata.MEDIA_TYPE_MUSIC)
                                        .setExtras(
                                            bundleOf(
                                                EXTRA_IS_OFFLINE to true,
                                                EXTRA_LOCAL_THUMB_PATH to track.localThumbPath
                                            )
                                        )
                                        .build()
                                )
                                .build()
                        }
                        future.set(LibraryResult.ofItemList(ImmutableList.copyOf(mediaItems), params))
                    } catch (cancelled: CancellationException) {
                        future.set(LibraryResult.ofError(SessionError.ERROR_SESSION_DISCONNECTED))
                        throw cancelled
                    } catch (_: Exception) {
                        future.set(LibraryResult.ofItemList(ImmutableList.of(), params))
                    } finally {
                        if (!future.isDone) {
                            future.set(LibraryResult.ofError(SessionError.ERROR_SESSION_DISCONNECTED))
                        }
                    }
                }
                return future
            }
            return Futures.immediateFuture(
                LibraryResult.ofItemList(ImmutableList.of(), params)
            )
        }
    }

    private fun <T> paginate(items: List<T>, page: Int, pageSize: Int): List<T> {
        if (page < 0 || pageSize <= 0) return emptyList()
        if (pageSize == Int.MAX_VALUE) return if (page == 0) items else emptyList()
        val from = page.toLong() * pageSize.toLong()
        if (from >= items.size.toLong()) return emptyList()
        val to = (from + pageSize.toLong()).coerceAtMost(items.size.toLong())
        return items.subList(from.toInt(), to.toInt())
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaLibrarySession? =
        mediaLibrarySession

    override fun onTaskRemoved(rootIntent: Intent?) {
        val currentPlayer = mediaLibrarySession?.player
        if (currentPlayer == null ||
            !currentPlayer.playWhenReady ||
            currentPlayer.mediaItemCount == 0 ||
            currentPlayer.playbackState == Player.STATE_ENDED
        ) {
            stopSelf()
        }
    }

    override fun onDestroy() {
        failoverJob?.cancel()
        failoverJob = null
        mediaLibrarySession?.run {
            player.release()
            release()
        }
        mediaLibrarySession = null
        serviceScope.cancel()
        super.onDestroy()
    }

    companion object {
        const val ROOT_ID = "root"
        const val DOWNLOADED_NODE_ID = "downloaded"
        const val EXTRA_DIRECT_FALLBACK_URL = "extra_direct_fallback_url"
        const val EXTRA_USED_DIRECT_FALLBACK = "extra_used_direct_fallback"
        const val EXTRA_TRIED_BASE_URLS = "extra_tried_base_urls"
        const val EXTRA_IS_OFFLINE = "extra_is_offline"
        const val EXTRA_LOCAL_THUMB_PATH = "extra_local_thumb_path"
        const val EXTRA_ARTWORK_URL = "extra_artwork_url"
        const val EXTRA_OPEN_PLAYER = "extra_open_player"
        private val FAILOVER_HTTP_STATUS_CODES = setOf(502, 503, 504)
    }
}
