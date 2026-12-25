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
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.session.LibraryResult
import androidx.media3.session.MediaLibraryService
import androidx.media3.session.MediaSession
import com.google.common.collect.ImmutableList
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import io.github.wristtunes.MainActivity
import io.github.wristtunes.WristTunesApp
import io.github.wristtunes.data.offline.OfflineRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import java.io.File

/**
 * Standalone foreground [MediaLibraryService] backed by Media3 [ExoPlayer].
 *
 * - Uses [C.WAKE_MODE_NETWORK] so CPU and Wi-Fi stay alive with the screen off.
 * - Handles audio focus and becoming-noisy pauses automatically.
 * - Uses [DefaultDataSource.Factory] wrapping [OkHttpDataSource.Factory] so local `file://` URIs
 *   read straight from watch flash with zero network usage, while remote HTTP(S) streams receive
 *   auth headers via `AuthHeaderInterceptor`.
 */
class PlaybackService : MediaLibraryService() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var mediaLibrarySession: MediaLibrarySession? = null
    private lateinit var player: ExoPlayer

    private val app by lazy { application as WristTunesApp }
    private val offlineRepository: OfflineRepository by lazy { app.container.offlineRepository }
    private val settingsRepository by lazy { app.container.settingsRepository }

    private val fallbackAttemptedKeys = mutableSetOf<String>()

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
            .setWakeMode(C.WAKE_MODE_NETWORK)
            .build()

        player.addListener(object : Player.Listener {
            override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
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
                    }
                }
            }

            override fun onPlayerError(error: PlaybackException) {
                val current = player.currentMediaItem ?: return
                val fallbackUrl = current.mediaMetadata.extras?.getString(EXTRA_DIRECT_FALLBACK_URL)
                val key = current.mediaId
                val isLocal = current.localConfiguration?.uri?.scheme == "file"

                if (!isLocal && !fallbackUrl.isNullOrBlank() && fallbackAttemptedKeys.add(key)) {
                    val updatedItem = current.buildUpon()
                        .setUri(fallbackUrl.toUri())
                        .setMediaMetadata(
                            current.mediaMetadata.buildUpon()
                                .setExtras(
                                    (current.mediaMetadata.extras ?: Bundle()).apply {
                                        remove(EXTRA_DIRECT_FALLBACK_URL)
                                        putBoolean(EXTRA_USED_DIRECT_FALLBACK, true)
                                    }
                                )
                                .build()
                        )
                        .build()
                    val index = player.currentMediaItemIndex
                    val positionMs = player.currentPosition
                    player.replaceMediaItem(index, updatedItem)
                    player.seekTo(index, positionMs)
                    player.prepare()
                    player.play()
                }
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
                    val result = runCatching {
                        offlineRepository.getAllOfflineTracks()
                            .filter { !it.localFilePath.isNullOrBlank() && File(it.localFilePath).exists() }
                            .map { track ->
                                val localFile = File(requireNotNull(track.localFilePath))
                                val artUri = track.localThumbPath
                                    ?.takeIf { File(it).exists() }
                                    ?.let { android.net.Uri.fromFile(File(it)) }
                                MediaItem.Builder()
                                    .setMediaId(track.ratingKey)
                                    .setUri(android.net.Uri.fromFile(localFile))
                                    .setMediaMetadata(
                                        MediaMetadata.Builder()
                                            .setTitle(track.title)
                                            .setArtist(track.artist)
                                            .setAlbumTitle(track.album)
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
                    }.getOrDefault(emptyList())
                    future.set(LibraryResult.ofItemList(ImmutableList.copyOf(result), params))
                }
                return future
            }
            return Futures.immediateFuture(
                LibraryResult.ofItemList(ImmutableList.of(), params)
            )
        }
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaLibrarySession? =
        mediaLibrarySession

    override fun onTaskRemoved(rootIntent: Intent?) {
        val currentPlayer = mediaLibrarySession?.player
        if (currentPlayer == null || !currentPlayer.playWhenReady || currentPlayer.mediaItemCount == 0) {
            stopSelf()
        }
    }

    override fun onDestroy() {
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
        const val EXTRA_IS_OFFLINE = "extra_is_offline"
        const val EXTRA_LOCAL_THUMB_PATH = "extra_local_thumb_path"
        const val EXTRA_ARTWORK_URL = "extra_artwork_url"
        const val EXTRA_OPEN_PLAYER = "extra_open_player"
    }
}
