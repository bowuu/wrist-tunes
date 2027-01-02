package io.github.wristtunes.playback

import android.content.ComponentName
import android.content.Context
import android.net.Uri
import android.os.Bundle
import android.os.SystemClock
import androidx.core.net.toUri
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionCommand
import androidx.media3.session.SessionResult
import androidx.media3.session.SessionToken
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import io.github.wristtunes.data.api.MediaUrlBuilder
import io.github.wristtunes.data.model.MediaTrack
import io.github.wristtunes.data.model.TrackRatingState
import io.github.wristtunes.data.offline.OfflineRepository
import io.github.wristtunes.data.offline.OfflineTrackLookup
import io.github.wristtunes.data.offline.OfflineTrackResolver
import io.github.wristtunes.data.offline.ResolvedPlaybackSource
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
import kotlinx.coroutines.guava.await
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.abs
import kotlin.random.Random

object PlaybackDurationResolver {
    fun resolveDurationMs(
        playerDurationMs: Long,
        metadataDurationMs: Long,
        streamOffsetMs: Long = 0L
    ): Long {
        val validMeta = metadataDurationMs.coerceAtLeast(0L)
        val validPlayer = playerDurationMs.takeIf { it > 0L && it != C.TIME_UNSET }
        // Offset-restarted live transcodes often report only the remaining stream length as
        // player.duration; prefer authoritative full-track metadata duration when offset > 0.
        if (streamOffsetMs > 0L && validMeta > 0L) {
            return validMeta
        }
        return validPlayer ?: validMeta
    }
}

object PlaybackPositionResolver {
    fun effectivePositionMs(
        playerPositionMs: Long,
        streamOffsetMs: Long,
        durationMs: Long = 0L
    ): Long {
        val raw = streamOffsetMs.coerceAtLeast(0L) + playerPositionMs.coerceAtLeast(0L)
        return if (durationMs > 0L && durationMs != C.TIME_UNSET) {
            raw.coerceAtMost(durationMs)
        } else {
            raw
        }
    }
}

/**
 * Tracks active track ID and live-transcode `offset=` value across `direct_offset_retry`, seeks,
 * pause/resume, and track transitions so a stale pre-seek `player.currentPosition` reported while
 * buffering never double-adds on top of the new `streamOffsetMs`.
 */
class PlaybackOffsetTracker {
    private var lastMediaId: String? = null
    private var lastOffsetMs: Long = 0L
    private var awaitingPostOffsetReady: Boolean = false

    fun reset(mediaId: String?, streamOffsetMs: Long = 0L) {
        lastMediaId = mediaId
        lastOffsetMs = streamOffsetMs.coerceAtLeast(0L)
        awaitingPostOffsetReady = false
    }

    /**
     * Resolves the offset-aware `(positionMs, offsetChanged)` for the current player snapshot.
     */
    fun resolvePositionMs(
        mediaId: String?,
        playerPositionMs: Long,
        streamOffsetMs: Long,
        durationMs: Long,
        isReady: Boolean
    ): Pair<Long, Boolean> {
        val safeOffset = streamOffsetMs.coerceAtLeast(0L)
        val sameTrack = mediaId != null && mediaId == lastMediaId
        val offsetChanged = sameTrack && safeOffset != lastOffsetMs
        if (!sameTrack) {
            lastMediaId = mediaId
            lastOffsetMs = safeOffset
            awaitingPostOffsetReady = false
        } else if (offsetChanged) {
            lastOffsetMs = safeOffset
            awaitingPostOffsetReady = safeOffset > 0L && !isReady
        } else if (isReady) {
            awaitingPostOffsetReady = false
        }
        val effectivePlayerPos = if (awaitingPostOffsetReady) 0L else playerPositionMs
        val clamped = PlaybackPositionResolver.effectivePositionMs(
            playerPositionMs = effectivePlayerPos,
            streamOffsetMs = safeOffset,
            durationMs = durationMs
        )
        return clamped to offsetChanged
    }
}

/**
 * Pure, JVM-testable monotonic playback position smoother for Wear OS hardware audio offload.
 *
 * Offload DSPs can stall `player.currentPosition` for 1–3 s and then leap forward by 2–3 s
 * (or jitter slightly backward). During continuous playback (`isPlaying && !isBuffering`),
 * this smoother advances at 1x on a monotonic clock while gently converging toward raw samples
 * within `< [discontinuityThresholdMs]`, never moving backward or leaping 2–3x in a tick.
 */
class PlaybackPositionSmoother(
    private val clockMs: () -> Long = { SystemClock.elapsedRealtime() },
    private val discontinuityThresholdMs: Long = DISCONTINUITY_THRESHOLD_MS,
    private val blendFactor: Double = BLEND_FACTOR,
    private val maxCatchUpPerTickMs: Long = MAX_CATCH_UP_PER_TICK_MS
) {
    private var lastMediaId: String? = null
    private var lastPositionMs: Long = 0L
    private var lastSampleClockMs: Long? = null
    private var wasAdvancing: Boolean = false

    fun invalidate() {
        lastSampleClockMs = null
        wasAdvancing = false
    }

    fun reset(
        mediaId: String?,
        positionMs: Long,
        durationMs: Long,
        isAdvancing: Boolean
    ): Long {
        val clamped = clampPosition(positionMs, durationMs)
        lastMediaId = mediaId
        lastPositionMs = clamped
        lastSampleClockMs = clockMs()
        wasAdvancing = isAdvancing
        return clamped
    }

    fun update(
        mediaId: String?,
        rawPositionMs: Long,
        durationMs: Long,
        isAdvancing: Boolean
    ): Long {
        val nowMs = clockMs()
        val clampedRaw = clampPosition(rawPositionMs, durationMs)
        val prevClock = lastSampleClockMs

        val shouldSnap = prevClock == null ||
            mediaId != lastMediaId ||
            isAdvancing != wasAdvancing ||
            !isAdvancing

        if (shouldSnap) {
            lastMediaId = mediaId
            lastPositionMs = clampedRaw
            lastSampleClockMs = nowMs
            wasAdvancing = isAdvancing
            return clampedRaw
        }

        val elapsedMs = (nowMs - prevClock).coerceAtLeast(0L)
        val predicted = clampPosition(lastPositionMs + elapsedMs, durationMs)
        val delta = clampedRaw - predicted

        val next = if (abs(delta) >= discontinuityThresholdMs) {
            clampedRaw
        } else if (delta == 0L) {
            predicted
        } else if (delta > 0L) {
            val correction = (delta * blendFactor).toLong().coerceIn(0L, maxCatchUpPerTickMs)
            clampPosition((predicted + correction).coerceAtLeast(lastPositionMs), durationMs)
        } else {
            val maxSlowdownMs = (elapsedMs / 2L).coerceAtLeast(0L)
            val pullback = ((-delta) * blendFactor).toLong().coerceIn(0L, maxSlowdownMs)
            clampPosition((predicted - pullback).coerceAtLeast(lastPositionMs), durationMs)
        }

        lastMediaId = mediaId
        lastPositionMs = next
        lastSampleClockMs = nowMs
        wasAdvancing = true
        return next
    }

    private fun clampPosition(positionMs: Long, durationMs: Long): Long {
        val nonNegative = positionMs.coerceAtLeast(0L)
        return if (durationMs > 0L && durationMs != C.TIME_UNSET) {
            nonNegative.coerceAtMost(durationMs)
        } else {
            nonNegative
        }
    }

    companion object {
        const val DISCONTINUITY_THRESHOLD_MS = 2_500L
        const val BLEND_FACTOR = 0.25
        const val MAX_CATCH_UP_PER_TICK_MS = 200L
    }
}

data class QueueBatchSetPlan<T>(
    val initialChunk: List<T>,
    val initialStartIndex: Int,
    val prefixChunksToPrepend: List<List<T>>,
    val suffixChunksToAppend: List<List<T>>
)

/**
 * Consistent watch-safe queue cap shared across playlists, offline playback, and radio mixes
 * so Up Next, MediaSession Binder IPC, and Room snapshots never blow up on 1,000+ or 20,000+
 * track collections.
 */
object WatchQueuePolicy {
    const val MAX_WATCH_QUEUE_SIZE = 100

    fun <T> capSequentialWindow(
        items: List<T>,
        startIndex: Int,
        maxSize: Int = MAX_WATCH_QUEUE_SIZE
    ): Pair<List<T>, Int> {
        if (items.isEmpty()) return emptyList<T>() to 0
        val safeMax = maxSize.coerceAtLeast(1)
        val safeStart = startIndex.coerceIn(0, items.lastIndex)
        if (items.size <= safeMax) {
            return items to safeStart
        }
        val end = (safeStart + safeMax).coerceAtMost(items.size)
        return items.subList(safeStart, end).toList() to 0
    }

    fun <T> capShuffledSample(
        items: List<T>,
        maxSize: Int = MAX_WATCH_QUEUE_SIZE,
        random: Random = Random.Default
    ): List<T> {
        if (items.isEmpty()) return emptyList()
        val safeMax = maxSize.coerceAtLeast(1)
        if (items.size <= safeMax) return items.shuffled(random)
        return items.shuffled(random).take(safeMax)
    }

    fun remainingAppendCapacity(
        currentQueueSize: Int,
        maxSize: Int = MAX_WATCH_QUEUE_SIZE
    ): Int = (maxSize.coerceAtLeast(0) - currentQueueSize.coerceAtLeast(0)).coerceAtLeast(0)
}

/**
 * Splits queues into Binder-safe batches so `MediaController.setMediaItems` / `addMediaItems`
 * never trigger `TransactionTooLargeException`.
 */
object QueueBatchPlanner {
    const val MEDIA_SESSION_BATCH_SIZE = 80

    fun <T> splitForAppend(
        items: List<T>,
        batchSize: Int = MEDIA_SESSION_BATCH_SIZE
    ): List<List<T>> {
        if (items.isEmpty()) return emptyList()
        val safeBatch = batchSize.coerceAtLeast(1)
        return items.chunked(safeBatch)
    }

    fun <T> splitForSet(
        items: List<T>,
        startIndex: Int,
        batchSize: Int = MEDIA_SESSION_BATCH_SIZE
    ): QueueBatchSetPlan<T> {
        require(items.isNotEmpty()) { "items must not be empty" }
        val safeBatch = batchSize.coerceAtLeast(1)
        val safeStart = startIndex.coerceIn(0, items.lastIndex)
        if (items.size <= safeBatch) {
            return QueueBatchSetPlan(
                initialChunk = items,
                initialStartIndex = safeStart,
                prefixChunksToPrepend = emptyList(),
                suffixChunksToAppend = emptyList()
            )
        }
        val initialEnd = (safeStart + safeBatch).coerceAtMost(items.size)
        val initialChunk = items.subList(safeStart, initialEnd)
        val before = if (safeStart > 0) items.subList(0, safeStart) else emptyList()
        val after = if (initialEnd < items.size) items.subList(initialEnd, items.size) else emptyList()
        // Prepend chunks in reverse order at index 0 so final queue order matches `items`.
        val prefixChunks = if (before.isEmpty()) emptyList() else before.chunked(safeBatch).asReversed()
        val suffixChunks = if (after.isEmpty()) emptyList() else after.chunked(safeBatch)
        return QueueBatchSetPlan(
            initialChunk = initialChunk,
            initialStartIndex = 0,
            prefixChunksToPrepend = prefixChunks,
            suffixChunksToAppend = suffixChunks
        )
    }
}

/**
 * Derives active playback state from user/player intent so transient `STATE_BUFFERING`,
 * track transitions, or brief LTE hiccups never falsely flip UI or Watchface Complications
 * from Play to Pause.
 */
object PlaybackIntentPolicy {
    fun isEffectivelyPlaying(playWhenReady: Boolean, playbackState: Int): Boolean =
        playWhenReady &&
            playbackState != Player.STATE_IDLE &&
            playbackState != Player.STATE_ENDED
}

data class PlaybackPositionState(
    val positionMs: Long = 0L,
    val durationMs: Long = 0L
) {
    val progress: Float
        get() {
            if (durationMs <= 0L || durationMs == C.TIME_UNSET) return 0f
            val ratio = positionMs.coerceAtLeast(0L).toFloat() / durationMs.toFloat()
            return if (ratio.isFinite()) ratio.coerceIn(0f, 1f) else 0f
        }
}

data class QueueItemUi(
    val index: Int,
    val mediaId: String,
    val title: String,
    val artist: String,
    val durationMs: Long,
    val isOffline: Boolean,
    val artworkModel: Any?
)

data class PlaybackUiState(
    val hasActiveItem: Boolean = false,
    val ratingKey: String = "",
    val title: String = "Nothing playing",
    val artist: String = "",
    val album: String = "",
    val artworkModel: Any? = null,
    val isOfflineTrack: Boolean = false,
    val formatBadge: String = "",
    val albumRatingKey: String? = null,
    val artistRatingKey: String? = null,
    val userRating: Float? = null,
    val ratingState: TrackRatingState = TrackRatingState.UNRATED,
    val isFavorited: Boolean = false,
    val isPlaying: Boolean = false,
    val isBuffering: Boolean = false,
    val shuffleEnabled: Boolean = false,
    val repeatMode: Int = Player.REPEAT_MODE_OFF,
    val hasNext: Boolean = false,
    val hasPrevious: Boolean = false,
    val errorMessage: String? = null
)

/**
 * UI-facing controller talking to [PlaybackService] through Media3 [MediaController].
 * Strictly enforces offline-first URI resolution so local tracks play with zero network calls.
 */
class PlaybackController(
    private val context: Context,
    private val offlineRepository: OfflineRepository,
    private val settingsRepository: SettingsRepository,
    private val ensureInitialized: suspend () -> Unit = { settingsRepository.ensureInitialized() },
    private val diagnosticsStore: PlaybackDiagnosticsStore? = null
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val controllerMutex = Mutex()
    private var controller: MediaController? = null
    private var tickerJob: Job? = null
    private var queueSyncJob: Job? = null

    @Volatile
    private var isUiActive: Boolean = false
    @Volatile
    private var isPlayerVisible: Boolean = false
    @Volatile
    private var queueGeneration: Long = 0L
    private var isBatchMutatingQueue: Boolean = false
    private var lastSyncedMediaId: String? = null
    private var lastSyncedOffsetMs: Long = 0L
    private val positionSmoother = PlaybackPositionSmoother()
    private val offsetTracker = PlaybackOffsetTracker()

    private var cachedArtworkKey: Triple<String, String?, String?>? = null
    private var cachedArtworkModel: Any? = null

    private val _uiState = MutableStateFlow(PlaybackUiState())
    val uiState: StateFlow<PlaybackUiState> = _uiState.asStateFlow()

    private val _positionState = MutableStateFlow(PlaybackPositionState())
    val positionState: StateFlow<PlaybackPositionState> = _positionState.asStateFlow()

    private val _queueState = MutableStateFlow<List<QueueItemUi>>(emptyList())
    val queueState: StateFlow<List<QueueItemUi>> = _queueState.asStateFlow()

    private val _currentQueueIndex = MutableStateFlow(0)
    val currentQueueIndex: StateFlow<Int> = _currentQueueIndex.asStateFlow()

    fun connect() {
        if (controller != null) return
        scope.launch {
            try {
                val built = requireController()
                syncStateFromPlayer(built)
                syncQueueFromPlayer(built)
                ensureTickerIfNeeded(built)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                // Service bind retries on next user action or foreground transition.
            }
        }
    }

    private suspend fun requireController(): MediaController = controllerMutex.withLock {
        controller?.let { return it }
        val token = SessionToken(context, ComponentName(context, PlaybackService::class.java))
        val future = MediaController.Builder(context, token)
            .setListener(controllerListener)
            .buildAsync()
        val built = try {
            future.await()
        } catch (cancelled: CancellationException) {
            MediaController.releaseFuture(future)
            throw cancelled
        }
        controller = built
        built.addListener(playerListener)
        built
    }

    private val controllerListener = object : MediaController.Listener {
        override fun onCustomCommand(
            controller: MediaController,
            command: SessionCommand,
            args: Bundle
        ): ListenableFuture<SessionResult> {
            when (command.customAction) {
                PlaybackService.ACTION_TERMINAL_PLAYBACK_ERROR -> {
                    val message = PlaybackErrorStatePolicy.onTerminalError(
                        args.getString(PlaybackService.EXTRA_ERROR_MESSAGE)
                    )
                    if (message != null) {
                        _uiState.value = _uiState.value.copy(errorMessage = message)
                    }
                }
                PlaybackService.ACTION_CLEAR_PLAYBACK_ERROR -> {
                    _uiState.value = _uiState.value.copy(errorMessage = null)
                }
                PlaybackService.ACTION_IDLE_STOPPING -> {
                    if (!isUiActive) {
                        scope.launch {
                            releaseIdleController(controller)
                        }
                    }
                }
            }
            return Futures.immediateFuture(SessionResult(SessionResult.RESULT_SUCCESS))
        }

        override fun onDisconnected(disconnectedController: MediaController) {
            if (controller === disconnectedController) {
                controller = null
            }
            tickerJob?.cancel()
            tickerJob = null
            queueSyncJob?.cancel()
            queueSyncJob = null
            positionSmoother.invalidate()
            _uiState.value = _uiState.value.copy(isPlaying = false, isBuffering = false)
        }
    }

    /**
     * Releases the backgrounded idle [MediaController] binding so `PlaybackService.onDestroy()`
     * can unregister its network callback and free ExoPlayer, while preserving the last known
     * UI state for flicker-free re-entry on next foreground.
     */
    private suspend fun releaseIdleController(target: MediaController) {
        if (isUiActive || target.isPlaying || (target.playWhenReady && target.playbackState == Player.STATE_BUFFERING)) {
            return
        }
        val toRelease = controllerMutex.withLock {
            if (controller !== target) return@withLock null
            // Re-check after acquiring lock so a concurrent foreground transition never detaches.
            if (isUiActive || target.isPlaying || (target.playWhenReady && target.playbackState == Player.STATE_BUFFERING)) {
                return@withLock null
            }
            controller = null
            target
        } ?: return
        tickerJob?.cancel()
        tickerJob = null
        queueSyncJob?.cancel()
        queueSyncJob = null
        positionSmoother.invalidate()
        _uiState.value = _uiState.value.copy(isPlaying = false, isBuffering = false)
        toRelease.removeListener(playerListener)
        toRelease.release()
    }

    fun setUiActive(active: Boolean) {
        if (isUiActive == active) return
        isUiActive = active
        val player = controller
        if (active) {
            if (player != null) {
                syncStateFromPlayer(player)
                ensureTickerIfNeeded(player)
            } else {
                connect()
            }
        } else {
            tickerJob?.cancel()
            tickerJob = null
        }
    }

    fun setPlayerVisible(visible: Boolean) {
        if (isPlayerVisible == visible) return
        isPlayerVisible = visible
        val player = controller
        if (visible && player != null) {
            syncStateFromPlayer(player)
            ensureTickerIfNeeded(player)
        } else if (!visible) {
            tickerJob?.cancel()
            tickerJob = null
        }
    }

    suspend fun playTracks(
        tracks: List<MediaTrack>,
        startIndex: Int = 0,
        offlineOnly: Boolean = false,
        enableShuffle: Boolean = false,
        startPositionMs: Long = 0L,
        repeatMode: Int? = null
    ): Result<Long> = try {
        Result.success(playTracksInternal(tracks, startIndex, offlineOnly, enableShuffle, startPositionMs, repeatMode))
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (t: Throwable) {
        Result.failure(t)
    }

    private suspend fun playTracksInternal(
        tracks: List<MediaTrack>,
        startIndex: Int,
        offlineOnly: Boolean,
        enableShuffle: Boolean,
        startPositionMs: Long,
        repeatMode: Int?
    ): Long {
        require(tracks.isNotEmpty()) { "Queue is empty." }
        ensureInitialized()
        val settings = settingsRepository.settingsFlow.first()

        // Enforce watch-safe queue cap across all callers (playlists, offline, artists, radio).
        val (cappedTracks, cappedStartIndex) = if (enableShuffle && startIndex == 0 && tracks.size > WatchQueuePolicy.MAX_WATCH_QUEUE_SIZE) {
            WatchQueuePolicy.capShuffledSample(tracks, WatchQueuePolicy.MAX_WATCH_QUEUE_SIZE) to 0
        } else {
            WatchQueuePolicy.capSequentialWindow(tracks, startIndex, WatchQueuePolicy.MAX_WATCH_QUEUE_SIZE)
        }

        val (resolvedItems, mappedStartIndex) = resolveMediaItems(
            tracks = cappedTracks,
            startIndex = cappedStartIndex,
            offlineOnly = offlineOnly,
            baseUrl = settings.activeBaseUrl,
            streamQuality = settings.streamQuality,
            clientIdentifier = settings.clientIdentifier
        )

        if (resolvedItems.isEmpty()) {
            val msg = if (offlineOnly) {
                "Track files are missing on watch storage."
            } else {
                "No playable tracks found."
            }
            _uiState.value = _uiState.value.copy(errorMessage = msg)
            error(msg)
        }

        val safeStart = mappedStartIndex.coerceIn(0, resolvedItems.lastIndex)
        val safePositionMs = startPositionMs.coerceAtLeast(0L)
        val preparedItems = if (safePositionMs >= 2_000L) {
            val startItem = resolvedItems[safeStart]
            val startUri = startItem.localConfiguration?.uri?.toString().orEmpty()
            val offsetRewrite = MediaUrlBuilder.withTranscodeOffsetAndFreshSession(
                url = startUri,
                positionMs = safePositionMs,
                sessionId = java.util.UUID.randomUUID().toString()
            )
            if (offsetRewrite != null) {
                val nextExtras = (startItem.mediaMetadata.extras?.let { android.os.Bundle(it) } ?: android.os.Bundle()).apply {
                    putLong(PlaybackService.EXTRA_STREAM_OFFSET_MS, offsetRewrite.second)
                }
                resolvedItems.toMutableList().apply {
                    this[safeStart] = startItem.buildUpon()
                        .setUri(offsetRewrite.first.toUri())
                        .setMediaMetadata(startItem.mediaMetadata.buildUpon().setExtras(nextExtras).build())
                        .build()
                }
            } else {
                resolvedItems
            }
        } else {
            resolvedItems
        }
        val initialPlayerSeekMs = if (preparedItems !== resolvedItems) 0L else safePositionMs
        val batchPlan = QueueBatchPlanner.splitForSet(preparedItems, safeStart)
        return withContext(Dispatchers.Main.immediate) {
            val player = requireController()
            val newGeneration = ++queueGeneration
            isBatchMutatingQueue = true
            try {
                player.setMediaItems(batchPlan.initialChunk, batchPlan.initialStartIndex, initialPlayerSeekMs)
                player.shuffleModeEnabled = enableShuffle
                if (repeatMode != null) {
                    player.repeatMode = repeatMode
                }
                player.prepare()
                player.play()
                for (prefixChunk in batchPlan.prefixChunksToPrepend) {
                    if (queueGeneration != newGeneration) break
                    player.addMediaItems(0, prefixChunk)
                }
                for (suffixChunk in batchPlan.suffixChunksToAppend) {
                    if (queueGeneration != newGeneration) break
                    player.addMediaItems(suffixChunk)
                }
            } finally {
                isBatchMutatingQueue = false
            }
            val startMetaDuration = resolvedItems[safeStart]
                .mediaMetadata.extras?.getLong(PlaybackService.EXTRA_DURATION_MS, 0L) ?: 0L
            val startOffsetMs = preparedItems[safeStart]
                .mediaMetadata.extras?.getLong(PlaybackService.EXTRA_STREAM_OFFSET_MS, 0L) ?: 0L
            val startMediaId = resolvedItems[safeStart].mediaId
            lastSyncedMediaId = startMediaId
            lastSyncedOffsetMs = startOffsetMs
            offsetTracker.reset(startMediaId, startOffsetMs)
            val clampedStartPos = positionSmoother.reset(
                mediaId = startMediaId,
                positionMs = safePositionMs,
                durationMs = startMetaDuration.coerceAtLeast(0L),
                isAdvancing = false
            )
            _positionState.value = PlaybackPositionState(
                positionMs = clampedStartPos,
                durationMs = startMetaDuration.coerceAtLeast(0L)
            )
            syncStateFromPlayer(player)
            syncQueueFromPlayer(player)
            ensureTickerIfNeeded(player)
            newGeneration
        }
    }

    /**
     * Appends remaining paginated tracks to the active ExoPlayer queue only if the queue
     * started with [expectedGeneration] is still active, chunked into Binder-safe batches.
     */
    suspend fun appendTracksIfQueueMatches(
        expectedGeneration: Long,
        tracks: List<MediaTrack>,
        offlineOnly: Boolean = false
    ) {
        if (tracks.isEmpty() || queueGeneration != expectedGeneration) return
        val capacityBeforeResolve = withContext(Dispatchers.Main.immediate) {
            val active = controller ?: return@withContext 0
            WatchQueuePolicy.remainingAppendCapacity(active.mediaItemCount)
        }
        if (capacityBeforeResolve <= 0) return
        val boundedTracks = tracks.take(capacityBeforeResolve)
        ensureInitialized()
        val settings = settingsRepository.settingsFlow.first()
        val (resolvedItems, _) = resolveMediaItems(
            tracks = boundedTracks,
            startIndex = 0,
            offlineOnly = offlineOnly,
            baseUrl = settings.activeBaseUrl,
            streamQuality = settings.streamQuality,
            clientIdentifier = settings.clientIdentifier
        )
        if (resolvedItems.isEmpty()) return
        withContext(Dispatchers.Main.immediate) {
            if (queueGeneration != expectedGeneration) return@withContext
            val player = controller ?: return@withContext
            val remainingCapacity = WatchQueuePolicy.remainingAppendCapacity(player.mediaItemCount)
            if (remainingCapacity <= 0) return@withContext
            val batches = QueueBatchPlanner.splitForAppend(resolvedItems.take(remainingCapacity))
            isBatchMutatingQueue = true
            try {
                for (batch in batches) {
                    if (queueGeneration != expectedGeneration) break
                    player.addMediaItems(batch)
                }
            } finally {
                isBatchMutatingQueue = false
            }
            syncStateFromPlayer(player)
            syncQueueFromPlayer(player)
        }
    }

    private suspend fun resolveMediaItems(
        tracks: List<MediaTrack>,
        startIndex: Int,
        offlineOnly: Boolean,
        baseUrl: String,
        streamQuality: io.github.wristtunes.data.model.StreamQuality,
        clientIdentifier: String
    ): Pair<List<MediaItem>, Int> = withContext(Dispatchers.IO) {
        val targetIdx = startIndex.coerceIn(0, tracks.lastIndex)
        val keysNeedingLookup = tracks
            .filter { it.localFilePath.isNullOrBlank() }
            .map { it.ratingKey }
        val batchResolver = if (keysNeedingLookup.isEmpty()) {
            offlineRepository.resolver
        } else {
            val localMap = offlineRepository.getLocalTrackRecords(keysNeedingLookup)
            OfflineTrackResolver(lookup = OfflineTrackLookup { key -> localMap[key] })
        }
        val items = ArrayList<MediaItem>(tracks.size)
        var resolvedStart: Int? = null
        tracks.forEachIndexed { idx, track ->
            val resolved = batchResolver.resolve(
                track = track,
                offlineOnly = offlineOnly,
                baseUrl = baseUrl,
                streamQuality = streamQuality,
                clientIdentifier = clientIdentifier
            )
            val item = MediaItemFactory.buildMediaItem(
                track = track,
                resolved = resolved,
                baseUrl = baseUrl,
                offlineOnlyQueue = offlineOnly
            )
            if (item != null) {
                if (resolvedStart == null && idx >= targetIdx) {
                    resolvedStart = items.size
                }
                items.add(item)
            }
        }
        items to (resolvedStart ?: 0)
    }

    fun togglePlayPause() {
        val player = controller
        if (player == null) {
            // After overnight idle detach, rebind and immediately fulfill the user's tap.
            scope.launch {
                try {
                    val rebound = requireController()
                    syncStateFromPlayer(rebound)
                    syncQueueFromPlayer(rebound)
                    ensureTickerIfNeeded(rebound)
                    togglePlayPauseOn(rebound)
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    // Service bind retries on next user action or foreground transition.
                }
            }
            return
        }
        togglePlayPauseOn(player)
    }

    private fun togglePlayPauseOn(player: Player) {
        val effectivelyPlaying = PlaybackIntentPolicy.isEffectivelyPlaying(
            player.playWhenReady,
            player.playbackState
        )
        if (effectivelyPlaying) {
            player.pause()
        } else {
            if (player.playbackState == Player.STATE_IDLE && player.mediaItemCount > 0) {
                player.prepare()
            }
            player.play()
        }
    }

    fun seekToNext() {
        val player = controller ?: return
        val canSkipNext = QueueNavigationPolicy.computeHasNext(
            mediaItemCount = player.mediaItemCount,
            currentIndex = player.currentMediaItemIndex,
            repeatMode = player.repeatMode,
            shuffleEnabled = player.shuffleModeEnabled,
            playerHasNext = player.hasNextMediaItem(),
            nextMediaItemIndex = player.nextMediaItemIndex
        )
        if (canSkipNext) {
            diagnosticsStore?.record(DiagnosticTag.QUEUE, "Skip: Next")
            player.seekToNextMediaItem()
        }
    }

    fun seekToPrevious() {
        val player = controller ?: return
        val currentItem = player.currentMediaItem
        val currentExtras = currentItem?.mediaMetadata?.extras
        val streamOffsetMs = currentExtras?.getLong(PlaybackService.EXTRA_STREAM_OFFSET_MS, 0L) ?: 0L
        val currentMetaDur = currentExtras?.getLong(PlaybackService.EXTRA_DURATION_MS, 0L) ?: 0L
        val currentDur = PlaybackDurationResolver.resolveDurationMs(
            playerDurationMs = player.duration,
            metadataDurationMs = currentMetaDur,
            streamOffsetMs = streamOffsetMs
        )
        val effectivePos = PlaybackPositionResolver.effectivePositionMs(
            playerPositionMs = player.currentPosition,
            streamOffsetMs = streamOffsetMs,
            durationMs = currentDur
        )
        if (effectivePos > PREVIOUS_RESTART_THRESHOLD_MS || !player.hasPreviousMediaItem()) {
            diagnosticsStore?.record(DiagnosticTag.QUEUE, "Skip: Restart")
            val dur = _positionState.value.durationMs
            val isAdvancing = player.isPlaying && player.playbackState != Player.STATE_BUFFERING
            positionSmoother.reset(
                mediaId = currentItem?.mediaId,
                positionMs = 0L,
                durationMs = dur,
                isAdvancing = isAdvancing
            )
            _positionState.value = _positionState.value.copy(positionMs = 0L)
            // Always route restarts through PlaybackService so universal transcodes (even at
            // offset=0) receive a fresh session UUID while local/direct items simply seek to 0:00.
            player.sendCustomCommand(
                SessionCommand(PlaybackService.ACTION_RESTART_CURRENT_TRACK, android.os.Bundle.EMPTY),
                android.os.Bundle.EMPTY
            )
            return
        }
        diagnosticsStore?.record(DiagnosticTag.QUEUE, "Skip: Prev")
        positionSmoother.invalidate()
        player.seekToPrevious()
    }

    fun seekTo(positionMs: Long) {
        val player = controller ?: return
        val currentDur = _positionState.value.durationMs
        val safePos = if (currentDur > 0L) {
            positionMs.coerceIn(0L, currentDur)
        } else {
            positionMs.coerceAtLeast(0L)
        }
        val isAdvancing = player.isPlaying && player.playbackState != Player.STATE_BUFFERING
        positionSmoother.reset(
            mediaId = player.currentMediaItem?.mediaId,
            positionMs = safePos,
            durationMs = currentDur,
            isAdvancing = isAdvancing
        )
        _positionState.value = _positionState.value.copy(positionMs = safePos)
        // Route through PlaybackService because MediaController strips localConfiguration.uri,
        // which the service needs to handle universal transcode offset seeks accurately.
        player.sendCustomCommand(
            SessionCommand(PlaybackService.ACTION_SEEK_TO_POSITION, Bundle.EMPTY),
            Bundle().apply { putLong(PlaybackService.EXTRA_SEEK_POSITION_MS, safePos) }
        )
    }

    fun skipToQueueIndex(index: Int) {
        val player = controller ?: return
        if (index !in 0 until player.mediaItemCount) return
        diagnosticsStore?.record(DiagnosticTag.QUEUE, "Skip: Queue #${index + 1}")
        positionSmoother.invalidate()
        val targetOffsetMs = player.getMediaItemAt(index).mediaMetadata.extras
            ?.getLong(PlaybackService.EXTRA_STREAM_OFFSET_MS, 0L) ?: 0L
        if (targetOffsetMs > 0L) {
            player.sendCustomCommand(
                SessionCommand(PlaybackService.ACTION_PLAY_QUEUE_INDEX, Bundle.EMPTY),
                Bundle().apply { putInt(PlaybackService.EXTRA_QUEUE_INDEX, index) }
            )
            _currentQueueIndex.value = index
            return
        }
        player.seekToDefaultPosition(index)
        player.play()
        syncStateFromPlayer(player)
        _currentQueueIndex.value = index
    }

    /**
     * Removes a non-playing upcoming or past queue entry while preserving the currently
     * playing track and immediately refreshing `queueState` + `currentQueueIndex`.
     */
    fun removeQueueItem(index: Int): Boolean {
        val player = controller ?: return false
        if (index !in 0 until player.mediaItemCount) return false
        if (index == player.currentMediaItemIndex) return false
        player.removeMediaItem(index)
        syncStateFromPlayer(player)
        syncQueueFromPlayer(player)
        return true
    }

    fun toggleShuffle() {
        val player = controller ?: return
        player.shuffleModeEnabled = !player.shuffleModeEnabled
        syncStateFromPlayer(player)
    }

    fun cycleRepeatMode() {
        val player = controller ?: return
        player.repeatMode = when (player.repeatMode) {
            Player.REPEAT_MODE_OFF -> Player.REPEAT_MODE_ALL
            Player.REPEAT_MODE_ALL -> Player.REPEAT_MODE_ONE
            else -> Player.REPEAT_MODE_OFF
        }
        syncStateFromPlayer(player)
    }

    fun clearError() {
        _uiState.value = _uiState.value.copy(errorMessage = null)
    }

    fun updateTrackUserRating(ratingKey: String, rating: Float) {
        if (_uiState.value.ratingKey == ratingKey) {
            val nextState = TrackRatingState.fromUserRating(rating)
            _uiState.value = _uiState.value.copy(
                userRating = rating.takeIf { it > 0f },
                ratingState = nextState,
                isFavorited = nextState == TrackRatingState.LIKED
            )
        }
        // Update rating metadata inside PlaybackService via custom command so MediaController
        // never calls replaceMediaItem() on the currently playing item across Binder.
        val player = controller ?: return
        player.sendCustomCommand(
            SessionCommand(PlaybackService.ACTION_UPDATE_USER_RATING, Bundle.EMPTY),
            Bundle().apply {
                putString(PlaybackService.EXTRA_RATING_KEY, ratingKey)
                putFloat(PlaybackService.EXTRA_RATING_VALUE, rating)
            }
        )
    }

    private val playerListener = object : Player.Listener {
        override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
            val nextId = mediaItem?.mediaId
            val streamOffsetMs = mediaItem?.mediaMetadata?.extras
                ?.getLong(PlaybackService.EXTRA_STREAM_OFFSET_MS, 0L) ?: 0L
            if (nextId != lastSyncedMediaId || streamOffsetMs != lastSyncedOffsetMs) {
                lastSyncedMediaId = nextId
                lastSyncedOffsetMs = streamOffsetMs
                val metaDur = mediaItem?.mediaMetadata?.extras
                    ?.getLong(PlaybackService.EXTRA_DURATION_MS, 0L) ?: 0L
                offsetTracker.reset(nextId, streamOffsetMs)
                val safeDur = metaDur.coerceAtLeast(0L)
                val clampedStart = PlaybackPositionResolver.effectivePositionMs(
                    playerPositionMs = 0L,
                    streamOffsetMs = streamOffsetMs,
                    durationMs = safeDur
                )
                positionSmoother.reset(
                    mediaId = nextId,
                    positionMs = clampedStart,
                    durationMs = safeDur,
                    isAdvancing = false
                )
                _positionState.value = PlaybackPositionState(
                    positionMs = clampedStart,
                    durationMs = safeDur
                )
            }
            controller?.let {
                syncStateFromPlayer(it)
                if (!isBatchMutatingQueue) {
                    scheduleQueueSync(it)
                }
                ensureTickerIfNeeded(it)
            }
        }

        override fun onPositionDiscontinuity(
            oldPosition: Player.PositionInfo,
            newPosition: Player.PositionInfo,
            reason: Int
        ) {
            if (reason != Player.DISCONTINUITY_REASON_INTERNAL) {
                positionSmoother.invalidate()
            }
        }

        override fun onEvents(player: Player, events: Player.Events) {
            syncStateFromPlayer(player)
            if (!isBatchMutatingQueue && events.containsAny(
                    Player.EVENT_TIMELINE_CHANGED,
                    Player.EVENT_MEDIA_ITEM_TRANSITION
                )
            ) {
                scheduleQueueSync(player)
            }
            ensureTickerIfNeeded(player)
        }

        override fun onPlayerError(error: PlaybackException) {
            // Suppress raw Media3 errors (e.g., transient "Source error") while PlaybackService
            // runs offset-aware direct retries, codec fallbacks, or server failover. Only explicit
            // terminal errors broadcast via ACTION_TERMINAL_PLAYBACK_ERROR surface to the user.
            val nextError = PlaybackErrorStatePolicy.onRawPlayerError(_uiState.value.errorMessage)
            if (nextError != _uiState.value.errorMessage) {
                _uiState.value = _uiState.value.copy(errorMessage = nextError)
            }
        }
    }

    private fun resolveArtworkModel(
        ratingKey: String,
        localThumb: String?,
        remoteArt: String?,
        artworkUri: Uri?
    ): Any? {
        val cacheKey = Triple(ratingKey, localThumb, remoteArt)
        if (cachedArtworkKey == cacheKey) {
            return cachedArtworkModel
        }
        val resolved: Any? = when {
            !localThumb.isNullOrBlank() -> File(localThumb)
            !remoteArt.isNullOrBlank() -> remoteArt
            artworkUri != null -> artworkUri
            else -> null
        }
        cachedArtworkKey = cacheKey
        cachedArtworkModel = resolved
        return resolved
    }

    private fun syncStateFromPlayer(player: Player) {
        val item = player.currentMediaItem
        val meta = item?.mediaMetadata
        val extras = meta?.extras
        val localThumb = extras?.getString(PlaybackService.EXTRA_LOCAL_THUMB_PATH)
        val remoteArt = extras?.getString(PlaybackService.EXTRA_ARTWORK_URL)
        val ratingKey = item?.mediaId.orEmpty()
        val artworkModel = resolveArtworkModel(ratingKey, localThumb, remoteArt, meta?.artworkUri)
        val metadataDurationMs = extras?.getLong(PlaybackService.EXTRA_DURATION_MS, 0L) ?: 0L

        val streamOffsetMs = extras?.getLong(PlaybackService.EXTRA_STREAM_OFFSET_MS, 0L) ?: 0L
        val transitionReset = ratingKey.isNotEmpty() && ratingKey != lastSyncedMediaId
        if (transitionReset) {
            lastSyncedMediaId = ratingKey
            lastSyncedOffsetMs = streamOffsetMs
        } else if (ratingKey.isEmpty()) {
            lastSyncedMediaId = null
            lastSyncedOffsetMs = 0L
            offsetTracker.reset(null, 0L)
        } else if (streamOffsetMs != lastSyncedOffsetMs) {
            lastSyncedOffsetMs = streamOffsetMs
        }

        val dur = PlaybackDurationResolver.resolveDurationMs(
            playerDurationMs = player.duration,
            metadataDurationMs = metadataDurationMs,
            streamOffsetMs = streamOffsetMs
        )
        val (rawPos, offsetChanged) = offsetTracker.resolvePositionMs(
            mediaId = ratingKey.takeIf { it.isNotEmpty() },
            playerPositionMs = player.currentPosition,
            streamOffsetMs = streamOffsetMs,
            durationMs = dur,
            isReady = player.playbackState == Player.STATE_READY
        )
        val isAdvancing = player.isPlaying && player.playbackState != Player.STATE_BUFFERING
        val pos = when {
            ratingKey.isEmpty() -> positionSmoother.reset(
                mediaId = null,
                positionMs = 0L,
                durationMs = dur,
                isAdvancing = false
            )
            transitionReset || offsetChanged -> positionSmoother.reset(
                mediaId = ratingKey,
                positionMs = rawPos,
                durationMs = dur,
                isAdvancing = isAdvancing
            )
            else -> positionSmoother.update(
                mediaId = ratingKey,
                rawPositionMs = rawPos,
                durationMs = dur,
                isAdvancing = isAdvancing
            )
        }
        _positionState.value = PlaybackPositionState(positionMs = pos, durationMs = dur)

        val isOffline = extras?.getBoolean(PlaybackService.EXTRA_IS_OFFLINE, false) ?: false
        val formatBadge = extras?.getString(PlaybackService.EXTRA_PLAYBACK_FORMAT_LABEL)
            ?.takeIf { it.isNotBlank() }
            ?: if (isOffline) "OFFLINE" else ""
        val albumRatingKey = extras?.getString(PlaybackService.EXTRA_ALBUM_RATING_KEY)
        val artistRatingKey = extras?.getString(PlaybackService.EXTRA_ARTIST_RATING_KEY)
        val userRating = if (extras != null && extras.containsKey(PlaybackService.EXTRA_USER_RATING)) {
            extras.getFloat(PlaybackService.EXTRA_USER_RATING)
        } else {
            null
        }
        val ratingState = TrackRatingState.fromUserRating(userRating)

        val effectivelyPlaying = PlaybackIntentPolicy.isEffectivelyPlaying(
            player.playWhenReady,
            player.playbackState
        )
        _uiState.value = _uiState.value.copy(
            hasActiveItem = item != null,
            ratingKey = ratingKey,
            title = meta?.title?.toString().orEmpty().ifBlank { "Nothing playing" },
            artist = meta?.artist?.toString().orEmpty(),
            album = meta?.albumTitle?.toString().orEmpty(),
            artworkModel = artworkModel,
            isOfflineTrack = isOffline,
            formatBadge = formatBadge,
            albumRatingKey = albumRatingKey,
            artistRatingKey = artistRatingKey,
            userRating = userRating,
            ratingState = ratingState,
            isFavorited = ratingState == TrackRatingState.LIKED,
            isPlaying = effectivelyPlaying,
            isBuffering = player.playbackState == Player.STATE_BUFFERING,
            shuffleEnabled = player.shuffleModeEnabled,
            repeatMode = player.repeatMode,
            hasNext = QueueNavigationPolicy.computeHasNext(
                mediaItemCount = player.mediaItemCount,
                currentIndex = player.currentMediaItemIndex,
                repeatMode = player.repeatMode,
                shuffleEnabled = player.shuffleModeEnabled,
                playerHasNext = player.hasNextMediaItem(),
                nextMediaItemIndex = player.nextMediaItemIndex
            ),
            hasPrevious = player.hasPreviousMediaItem() || pos > PREVIOUS_RESTART_THRESHOLD_MS,
            errorMessage = PlaybackErrorStatePolicy.resolveErrorOnPlayerState(
                existingError = _uiState.value.errorMessage,
                isEffectivelyPlaying = effectivelyPlaying,
                isReadyAndPlaying = player.playbackState == Player.STATE_READY && player.isPlaying
            )
        )
        _currentQueueIndex.value = player.currentMediaItemIndex.coerceAtLeast(0)
    }

    private fun scheduleQueueSync(player: Player) {
        queueSyncJob?.cancel()
        queueSyncJob = scope.launch {
            delay(QUEUE_SYNC_DEBOUNCE_MS)
            val active = controller ?: player
            if (!isBatchMutatingQueue) {
                syncQueueFromPlayer(active)
            }
        }
    }

    private fun syncQueueFromPlayer(player: Player) {
        queueSyncJob?.cancel()
        queueSyncJob = null
        val count = player.mediaItemCount
        if (count == 0) {
            _queueState.value = emptyList()
            _currentQueueIndex.value = 0
            return
        }
        val items = ArrayList<QueueItemUi>(count)
        val thumbFileCache = HashMap<String, File>()
        for (i in 0 until count) {
            val item = player.getMediaItemAt(i)
            val meta = item.mediaMetadata
            val extras = meta.extras
            val localThumb = extras?.getString(PlaybackService.EXTRA_LOCAL_THUMB_PATH)
            val remoteArt = extras?.getString(PlaybackService.EXTRA_ARTWORK_URL)
            val artModel: Any? = when {
                !localThumb.isNullOrBlank() -> thumbFileCache.getOrPut(localThumb) { File(localThumb) }
                !remoteArt.isNullOrBlank() -> remoteArt
                meta.artworkUri != null -> meta.artworkUri
                else -> null
            }
            items.add(
                QueueItemUi(
                    index = i,
                    mediaId = item.mediaId,
                    title = meta.title?.toString().orEmpty().ifBlank { "Track ${i + 1}" },
                    artist = meta.artist?.toString().orEmpty(),
                    durationMs = extras?.getLong(PlaybackService.EXTRA_DURATION_MS, 0L) ?: 0L,
                    isOffline = extras?.getBoolean(PlaybackService.EXTRA_IS_OFFLINE, false) ?: false,
                    artworkModel = artModel
                )
            )
        }
        _queueState.value = items
        _currentQueueIndex.value = player.currentMediaItemIndex.coerceIn(0, (count - 1).coerceAtLeast(0))
    }

    private fun syncPositionOnly(player: Player): Long {
        val item = player.currentMediaItem
        val extras = item?.mediaMetadata?.extras
        val metaDur = extras?.getLong(PlaybackService.EXTRA_DURATION_MS, 0L) ?: 0L
        val streamOffsetMs = extras?.getLong(PlaybackService.EXTRA_STREAM_OFFSET_MS, 0L) ?: 0L
        val dur = PlaybackDurationResolver.resolveDurationMs(
            playerDurationMs = player.duration,
            metadataDurationMs = metaDur,
            streamOffsetMs = streamOffsetMs
        )
        val (rawPos, offsetChanged) = offsetTracker.resolvePositionMs(
            mediaId = item?.mediaId?.takeIf { it.isNotEmpty() },
            playerPositionMs = player.currentPosition,
            streamOffsetMs = streamOffsetMs,
            durationMs = dur,
            isReady = player.playbackState == Player.STATE_READY
        )
        val isAdvancing = player.isPlaying && player.playbackState != Player.STATE_BUFFERING
        val pos = if (offsetChanged) {
            positionSmoother.reset(
                mediaId = item?.mediaId,
                positionMs = rawPos,
                durationMs = dur,
                isAdvancing = isAdvancing
            )
        } else {
            positionSmoother.update(
                mediaId = item?.mediaId,
                rawPositionMs = rawPos,
                durationMs = dur,
                isAdvancing = isAdvancing
            )
        }
        _positionState.value = PlaybackPositionState(positionMs = pos, durationMs = dur)
        val hasPreviousNow = player.hasPreviousMediaItem() || pos > PREVIOUS_RESTART_THRESHOLD_MS
        if (_uiState.value.hasPrevious != hasPreviousNow) {
            _uiState.value = _uiState.value.copy(hasPrevious = hasPreviousNow)
        }
        return pos
    }

    private fun ensureTickerIfNeeded(player: Player) {
        val shouldTick = isUiActive && isPlayerVisible &&
            (player.isPlaying || (player.playWhenReady && player.playbackState == Player.STATE_BUFFERING))
        if (shouldTick) {
            if (tickerJob?.isActive != true) {
                var spawned: Job? = null
                spawned = scope.launch {
                    try {
                        while (true) {
                            val active = controller ?: break
                            val keepTicking = isUiActive && isPlayerVisible &&
                                (active.isPlaying ||
                                    (active.playWhenReady && active.playbackState == Player.STATE_BUFFERING))
                            if (!keepTicking) break
                            syncPositionOnly(active)
                            delay(POSITION_TICK_MS)
                        }
                    } finally {
                        if (tickerJob === spawned) {
                            tickerJob = null
                        }
                    }
                }
                tickerJob = spawned
            }
        } else {
            tickerJob?.cancel()
            tickerJob = null
        }
    }

    companion object {
        private const val PREVIOUS_RESTART_THRESHOLD_MS = 3_000L
        private const val POSITION_TICK_MS = 500L
        private const val QUEUE_SYNC_DEBOUNCE_MS = 120L
    }
}
