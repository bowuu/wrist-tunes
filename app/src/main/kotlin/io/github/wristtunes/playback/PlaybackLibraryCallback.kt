package io.github.wristtunes.playback

import android.net.Uri
import android.os.Bundle
import androidx.annotation.OptIn
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.session.LibraryResult
import androidx.media3.session.MediaLibraryService.LibraryParams
import androidx.media3.session.MediaLibraryService.MediaLibrarySession
import androidx.media3.session.MediaSession
import androidx.media3.session.SessionCommand
import androidx.media3.session.SessionError
import androidx.media3.session.SessionResult
import com.google.common.collect.ImmutableList
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import com.google.common.util.concurrent.SettableFuture
import io.github.wristtunes.data.api.MediaUrlBuilder
import io.github.wristtunes.data.offline.LocalTrackRecord
import io.github.wristtunes.data.offline.OfflineRepository
import io.github.wristtunes.data.offline.OfflineTrackLookup
import io.github.wristtunes.data.offline.OfflineTrackResolver
import io.github.wristtunes.data.settings.SettingsRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

internal class PlaybackLibraryCallback(
    private val ownPackageName: String,
    private val serviceScope: CoroutineScope,
    private val playerOrNull: () -> ExoPlayer?,
    private val ensureInitialized: suspend () -> Unit,
    private val settingsRepository: SettingsRepository,
    private val offlineRepository: OfflineRepository,
    private val onUpdateUserRating: (ratingKey: String, rating: Float) -> Unit,
    private val withTranscodeOffset: (MediaItem, Long) -> Pair<MediaItem, Long>,
    private val clearTranscodeOffset: (MediaItem) -> MediaItem,
    private val replaceAndResume: (index: Int, positionMs: Long, item: MediaItem) -> Unit
) : MediaLibrarySession.Callback {

    @OptIn(UnstableApi::class)
    override fun onConnect(
        session: MediaSession,
        controller: MediaSession.ControllerInfo
    ): MediaSession.ConnectionResult {
        val builder = MediaSession.ConnectionResult.DEFAULT_SESSION_AND_LIBRARY_COMMANDS.buildUpon()
        if (controller.packageName == ownPackageName) {
            builder
                .add(SessionCommand(PlaybackService.ACTION_UPDATE_USER_RATING, Bundle.EMPTY))
                .add(SessionCommand(PlaybackService.ACTION_RESTART_CURRENT_TRACK, Bundle.EMPTY))
                .add(SessionCommand(PlaybackService.ACTION_PLAY_QUEUE_INDEX, Bundle.EMPTY))
                .add(SessionCommand(PlaybackService.ACTION_SEEK_TO_POSITION, Bundle.EMPTY))
        }
        return MediaSession.ConnectionResult.AcceptedResultBuilder(session, controller)
            .setAvailableSessionCommands(builder.build())
            .build()
    }

    override fun onCustomCommand(
        session: MediaSession,
        controller: MediaSession.ControllerInfo,
        customCommand: SessionCommand,
        args: Bundle
    ): ListenableFuture<SessionResult> {
        if (controller.packageName != ownPackageName) {
            return Futures.immediateFuture(SessionResult(SessionError.ERROR_PERMISSION_DENIED))
        }
        when (customCommand.customAction) {
            PlaybackService.ACTION_UPDATE_USER_RATING -> {
                val ratingKey = args.getString(PlaybackService.EXTRA_RATING_KEY).orEmpty()
                val rating = args.getFloat(PlaybackService.EXTRA_RATING_VALUE, 0f)
                val player = playerOrNull()
                if (ratingKey.isNotBlank() && player != null) {
                    onUpdateUserRating(ratingKey, rating)
                    val currentIndex = player.currentMediaItemIndex
                    val count = player.mediaItemCount
                    // Never call replaceMediaItem() on the active playing item; updatedUserRatings
                    // is persisted by capturePlaybackSnapshot() and UI uses optimistic state.
                    for (i in 0 until count) {
                        if (i == currentIndex) continue
                        val item = player.getMediaItemAt(i)
                        if (item.mediaId == ratingKey) {
                            val nextExtras = (item.mediaMetadata.extras?.let { Bundle(it) } ?: Bundle()).apply {
                                if (rating > 0f) {
                                    putFloat(PlaybackService.EXTRA_USER_RATING, rating)
                                } else {
                                    remove(PlaybackService.EXTRA_USER_RATING)
                                }
                            }
                            val updated = item.buildUpon()
                                .setMediaMetadata(item.mediaMetadata.buildUpon().setExtras(nextExtras).build())
                                .build()
                            player.replaceMediaItem(i, updated)
                        }
                    }
                }
                return Futures.immediateFuture(SessionResult(SessionResult.RESULT_SUCCESS))
            }

            PlaybackService.ACTION_RESTART_CURRENT_TRACK -> {
                val player = playerOrNull()
                if (player != null && player.mediaItemCount > 0) {
                    val idx = player.currentMediaItemIndex
                    val current = player.getMediaItemAt(idx)
                    val wasPlaying = player.playWhenReady
                    val cleared = clearTranscodeOffset(current)
                    if (cleared !== current) {
                        player.replaceMediaItem(idx, cleared)
                        player.seekTo(idx, 0L)
                        player.prepare()
                        if (wasPlaying) player.play() else player.pause()
                    } else {
                        player.seekTo(idx, 0L)
                    }
                }
                return Futures.immediateFuture(SessionResult(SessionResult.RESULT_SUCCESS))
            }

            PlaybackService.ACTION_PLAY_QUEUE_INDEX -> {
                val targetIdx = args.getInt(PlaybackService.EXTRA_QUEUE_INDEX, -1)
                val player = playerOrNull()
                if (player != null && targetIdx in 0 until player.mediaItemCount) {
                    val target = player.getMediaItemAt(targetIdx)
                    val cleared = clearTranscodeOffset(target)
                    if (cleared !== target) {
                        replaceAndResume(targetIdx, 0L, cleared)
                    } else {
                        player.seekToDefaultPosition(targetIdx)
                        player.play()
                    }
                }
                return Futures.immediateFuture(SessionResult(SessionResult.RESULT_SUCCESS))
            }

            PlaybackService.ACTION_SEEK_TO_POSITION -> {
                val requestedPosMs = args.getLong(PlaybackService.EXTRA_SEEK_POSITION_MS, 0L).coerceAtLeast(0L)
                val player = playerOrNull()
                if (player != null && player.mediaItemCount > 0) {
                    val idx = player.currentMediaItemIndex
                    val current = player.getMediaItemAt(idx)
                    val uri = current.localConfiguration?.uri?.toString().orEmpty()
                    val isTranscode = MediaUrlBuilder.isUniversalTranscodeUrl(uri)
                    val streamOffsetMs = current.mediaMetadata.extras
                        ?.getLong(PlaybackService.EXTRA_STREAM_OFFSET_MS, 0L) ?: 0L
                    val hasOffset = streamOffsetMs > 0L
                    if (isTranscode || hasOffset) {
                        val wasPlaying = player.playWhenReady
                        val metaDurationMs = current.mediaMetadata.extras?.getLong(PlaybackService.EXTRA_DURATION_MS, 0L) ?: 0L
                        val durationMs = PlaybackDurationResolver.resolveDurationMs(
                            playerDurationMs = player.duration,
                            metadataDurationMs = metaDurationMs,
                            streamOffsetMs = streamOffsetMs
                        )
                        val maxTranscodePos = if (durationMs > 2_000L) durationMs - 1_000L else requestedPosMs
                        val safeTargetMs = requestedPosMs.coerceAtMost(maxTranscodePos).coerceAtLeast(0L)
                        val (updatedItem, seekMs) = if (safeTargetMs < 1_000L) {
                            clearTranscodeOffset(current) to 0L
                        } else {
                            withTranscodeOffset(current, safeTargetMs)
                        }
                        player.replaceMediaItem(idx, updatedItem)
                        player.seekTo(idx, seekMs)
                        player.prepare()
                        if (wasPlaying) player.play() else player.pause()
                    } else {
                        player.seekTo(idx, requestedPosMs)
                    }
                }
                return Futures.immediateFuture(SessionResult(SessionResult.RESULT_SUCCESS))
            }
        }
        return super.onCustomCommand(session, controller, customCommand, args)
    }

    @OptIn(UnstableApi::class)
    override fun onPlaybackResumption(
        mediaSession: MediaSession,
        controller: MediaSession.ControllerInfo,
        isForPlayback: Boolean
    ): ListenableFuture<MediaSession.MediaItemsWithStartPosition> {
        val future = SettableFuture.create<MediaSession.MediaItemsWithStartPosition>()
        serviceScope.launch {
            try {
                ensureInitialized()
                val settings = settingsRepository.settingsFlow.first()
                val snapshot = offlineRepository.loadPlaybackSnapshot()
                val fallbackOffline = if (snapshot == null || snapshot.items.isEmpty()) {
                    offlineRepository.getAllOfflineTracks()
                } else {
                    emptyList()
                }
                val allKeys = buildList {
                    snapshot?.items?.forEach { if (it.localFilePath.isNullOrBlank()) add(it.ratingKey) }
                    fallbackOffline.forEach { if (it.localFilePath.isNullOrBlank()) add(it.ratingKey) }
                }
                val batchResolver = if (allKeys.isEmpty()) {
                    offlineRepository.resolver
                } else {
                    val localMap: Map<String, LocalTrackRecord> = offlineRepository.getLocalTrackRecords(allKeys)
                    OfflineTrackResolver(lookup = OfflineTrackLookup { key -> localMap[key] })
                }
                val plan = PlaybackResumptionPlanner.buildPlan(
                    snapshot = snapshot,
                    fallbackOfflineTracks = fallbackOffline,
                    resolver = batchResolver,
                    baseUrl = settings.activeBaseUrl,
                    streamQuality = settings.streamQuality,
                    clientIdentifier = settings.clientIdentifier
                )
                if (plan == null || plan.resolvedItems.isEmpty()) {
                    future.setException(IllegalStateException("No saved queue available to resume."))
                    return@launch
                }
                val mediaItems = plan.resolvedItems.mapNotNull { (track, resolved) ->
                    MediaItemFactory.buildMediaItem(
                        track = track,
                        resolved = resolved,
                        baseUrl = settings.activeBaseUrl,
                        offlineOnlyQueue = plan.offlineOnly
                    )
                }
                if (mediaItems.isEmpty()) {
                    future.setException(IllegalStateException("No playable items found for resumption."))
                    return@launch
                }
                val safeStartIdx = plan.startIndex.coerceIn(0, mediaItems.lastIndex)
                val safeResumePosMs = plan.positionMs.coerceAtLeast(0L)
                val finalItems = mediaItems.toMutableList()
                val startItem = finalItems[safeStartIdx]
                val (resumeStartItem, startSeekMs) = if (safeResumePosMs >= 2_000L) {
                    withTranscodeOffset(startItem, safeResumePosMs)
                } else {
                    startItem to safeResumePosMs
                }
                finalItems[safeStartIdx] = resumeStartItem
                withContext(Dispatchers.Main.immediate) {
                    playerOrNull()?.let { player ->
                        player.shuffleModeEnabled = plan.shuffleMode
                        player.repeatMode = plan.repeatMode
                    }
                }
                future.set(
                    MediaSession.MediaItemsWithStartPosition(
                        finalItems,
                        safeStartIdx,
                        startSeekMs
                    )
                )
            } catch (cancelled: CancellationException) {
                future.cancel(false)
                throw cancelled
            } catch (err: Exception) {
                future.setException(err)
            }
        }
        return future
    }

    override fun onGetLibraryRoot(
        session: MediaLibrarySession,
        browser: MediaSession.ControllerInfo,
        params: LibraryParams?
    ): ListenableFuture<LibraryResult<MediaItem>> {
        val root = MediaItem.Builder()
            .setMediaId(PlaybackService.ROOT_ID)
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
        if (parentId == PlaybackService.ROOT_ID) {
            val downloadedFolder = MediaItem.Builder()
                .setMediaId(PlaybackService.DOWNLOADED_NODE_ID)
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
        if (parentId == PlaybackService.DOWNLOADED_NODE_ID) {
            val future = SettableFuture.create<LibraryResult<ImmutableList<MediaItem>>>()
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
                            ?.let { Uri.fromFile(File(it)) }
                        MediaItem.Builder()
                            .setMediaId(track.ratingKey)
                            .setUri(Uri.fromFile(localFile))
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
                                        Bundle().apply {
                                            putBoolean(PlaybackService.EXTRA_IS_OFFLINE, true)
                                            putString(PlaybackService.EXTRA_LOCAL_THUMB_PATH, track.localThumbPath)
                                            putString(PlaybackService.EXTRA_PLAYBACK_FORMAT_LABEL, "OFFLINE")
                                            putLong(PlaybackService.EXTRA_DURATION_MS, track.durationMs)
                                            track.gainDb?.let { putFloat(PlaybackService.EXTRA_GAIN_DB, it) }
                                            track.userRating?.let { putFloat(PlaybackService.EXTRA_USER_RATING, it) }
                                        }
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

    private fun <T> paginate(items: List<T>, page: Int, pageSize: Int): List<T> {
        if (page < 0 || pageSize <= 0) return emptyList()
        if (pageSize == Int.MAX_VALUE) return if (page == 0) items else emptyList()
        val from = page.toLong() * pageSize.toLong()
        if (from >= items.size.toLong()) return emptyList()
        val to = (from + pageSize.toLong()).coerceAtMost(items.size.toLong())
        return items.subList(from.toInt(), to.toInt())
    }
}
