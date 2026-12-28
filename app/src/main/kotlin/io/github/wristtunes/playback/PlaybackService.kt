package io.github.wristtunes.playback

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.os.Bundle
import androidx.annotation.OptIn
import androidx.core.net.toUri
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.ParserException
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.TrackSelectionParameters
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.FileDataSource
import androidx.media3.datasource.HttpDataSource
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.source.ShuffleOrder
import androidx.media3.exoplayer.upstream.DefaultLoadErrorHandlingPolicy
import androidx.media3.exoplayer.upstream.LoadErrorHandlingPolicy
import androidx.media3.session.DefaultMediaNotificationProvider
import androidx.media3.session.LibraryResult
import androidx.media3.session.MediaLibraryService
import androidx.media3.session.MediaSession
import androidx.media3.session.SessionCommand
import androidx.media3.session.SessionError
import androidx.media3.session.SessionResult
import com.google.common.collect.ImmutableList
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import io.github.wristtunes.MainActivity
import io.github.wristtunes.R
import io.github.wristtunes.WristTunesApp
import io.github.wristtunes.complication.NowPlayingSnapshot
import io.github.wristtunes.complication.NowPlayingSnapshotHolder
import io.github.wristtunes.data.api.MediaUrlBuilder
import io.github.wristtunes.data.offline.LocalTrackRecord
import io.github.wristtunes.data.offline.OfflineRepository
import io.github.wristtunes.data.offline.OfflineTrackLookup
import io.github.wristtunes.data.offline.OfflineTrackResolver
import io.github.wristtunes.data.offline.ScrobbleCompletionTracker
import io.github.wristtunes.playback.StreamCacheKeys
import io.github.wristtunes.playback.StreamCacheManager
import io.github.wristtunes.tile.WristTunesSurfaceUpdater
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import java.io.File
import java.io.IOException
import java.util.UUID
import kotlin.random.Random

internal object NetworkRetryBackoff {
    const val MAX_ATTEMPTS = 4
    private const val BASE_DELAY_MS = 1_000L
    private const val MAX_DELAY_MS = 8_000L
    private val NON_RETRYABLE_HTTP_STATUS_CODES = setOf(400, 401, 403, 404, 405, 410)
    val TRANSCODE_EXPIRED_STATUS_CODES = setOf(404, 410)

    fun delayForAttemptMs(attempt: Int): Long? {
        if (attempt < 0 || attempt >= MAX_ATTEMPTS) return null
        val shifted = BASE_DELAY_MS shl attempt.coerceAtMost(4)
        return shifted.coerceAtMost(MAX_DELAY_MS)
    }

    fun isRetryableHttpCode(statusCode: Int): Boolean =
        statusCode !in NON_RETRYABLE_HTTP_STATUS_CODES

    @OptIn(UnstableApi::class)
    fun isRetryableLoadError(cause: Throwable?): Boolean {
        val causes = if (cause == null) emptyList() else generateSequence(cause) { it.cause }.toList()
        val httpError = causes.filterIsInstance<HttpDataSource.InvalidResponseCodeException>().firstOrNull()
        if (httpError != null && !isRetryableHttpCode(httpError.responseCode)) {
            return false
        }
        return causes.none { it is FileDataSource.FileDataSourceException || it is ParserException }
    }
}

internal object PlaybackServiceHelpers {
    const val NEAR_EOF_TOLERANCE_MS = 5_000L
    const val NEAR_EOF_RATIO = 0.96f

    @OptIn(UnstableApi::class)
    fun createShuffleOrderWithFirst(
        size: Int,
        firstIndex: Int,
        seed: Long = Random.nextLong()
    ): ShuffleOrder.DefaultShuffleOrder {
        if (size <= 0) return ShuffleOrder.DefaultShuffleOrder(IntArray(0), seed)
        val safeFirst = firstIndex.coerceIn(0, size - 1)
        val rest = (0 until size).filter { it != safeFirst }.shuffled(Random(seed))
        val order = IntArray(size)
        order[0] = safeFirst
        for (i in rest.indices) {
            order[i + 1] = rest[i]
        }
        return ShuffleOrder.DefaultShuffleOrder(order, seed)
    }

    fun isNearEndOfTrack(
        positionMs: Long,
        playerDurationMs: Long,
        metadataDurationMs: Long
    ): Boolean {
        val effectiveDuration = PlaybackDurationResolver.resolveDurationMs(playerDurationMs, metadataDurationMs)
        if (effectiveDuration <= 0L) return false
        val safePos = positionMs.coerceAtLeast(0L)
        return safePos >= (effectiveDuration - NEAR_EOF_TOLERANCE_MS) ||
            safePos.toFloat() >= effectiveDuration.toFloat() * NEAR_EOF_RATIO
    }

    fun isAuthFailureHttpCode(statusCode: Int): Boolean =
        statusCode == 401 || statusCode == 403

    @OptIn(UnstableApi::class)
    fun isAuthFailureError(causes: List<Throwable>): Boolean {
        val httpError = causes.filterIsInstance<HttpDataSource.InvalidResponseCodeException>().firstOrNull()
        return httpError != null && isAuthFailureHttpCode(httpError.responseCode)
    }

    @OptIn(UnstableApi::class)
    fun isFailoverEligibleError(
        errorCode: Int,
        causes: List<Throwable>,
        failoverHttpCodes: Set<Int>
    ): Boolean {
        // ParserException extends IOException; treat container/codec parse errors as fallback
        // candidates (Opus -> MP3 -> Direct) rather than failing over across server origins.
        if (causes.any { it is ParserException }) return false
        val httpError = causes.filterIsInstance<HttpDataSource.InvalidResponseCodeException>().firstOrNull()
        if (httpError != null) {
            return httpError.responseCode in failoverHttpCodes
        }
        return causes.any { it is IOException } ||
            errorCode == PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED ||
            errorCode == PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT ||
            errorCode == PlaybackException.ERROR_CODE_IO_UNSPECIFIED
    }
}

/**
 * Standalone foreground [MediaLibraryService] backed by Media3 [ExoPlayer].
 *
 * - Uses [C.WAKE_MODE_NETWORK] for active remote HTTP(S) streams and switches dynamically to
 *   [C.WAKE_MODE_LOCAL] for offline `file://` items inside mixed queues, dropping to
 *   [C.WAKE_MODE_NONE] immediately when paused/idle.
 * - Monitors [ConnectivityManager] default network switches and validated-internet recovery to
 *   evict stale pooled sockets and recover remote streams stalled after mid-walk LTE drops.
 * - Handles audio focus and becoming-noisy pauses automatically.
 * - Uses [StreamCacheManager.playbackDataSourceFactory] so local `file://` URIs read straight
 *   from watch flash with zero network usage, while remote HTTP(S) streams flow through the
 *   rolling 64 MB cache with auth headers injected via `AuthHeaderInterceptor`.
 */
class PlaybackService : MediaLibraryService() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var mediaLibrarySession: MediaLibrarySession? = null
    private var failoverJob: Job? = null
    private var failoverMediaId: String? = null
    private val preCacheController = DebouncedHeadPreWarmController(
        scope = serviceScope,
        debounceMs = LookaheadPreCachePolicy.HEAD_DEBOUNCE_MS,
        preWarmHead = { expectedMediaId ->
            val target = resolveNextLookaheadTargetIfActive(expectedMediaId) ?: return@DebouncedHeadPreWarmController
            streamCacheManager.preCacheTrack(
                uri = target.first,
                cacheKey = target.second,
                maxBytes = LookaheadPreCachePolicy.HEAD_PRECACHE_MAX_BYTES
            )
        },
        preCacheFull = { expectedMediaId ->
            val target = resolveNextLookaheadTargetIfActive(expectedMediaId) ?: return@DebouncedHeadPreWarmController
            streamCacheManager.preCacheTrack(
                uri = target.first,
                cacheKey = target.second,
                maxBytes = StreamCacheManager.DEFAULT_PRECACHE_MAX_BYTES
            )
        }
    )
    private var persistQueueJob: Job? = null
    private var timelineReportJob: Job? = null
    private var scrobbleCheckJob: Job? = null
    private var scrobbledMediaKey: String? = null
    private var idleStopJob: Job? = null
    private var networkCallbackRegistered = false
    @Volatile
    private var activeNetwork: Network? = null
    @Volatile
    private var lastNetworkWasValidated: Boolean = false
    @Volatile
    private var loudnessLevelingEnabled: Boolean = true
    private var pendingNetworkRetryMediaId: String? = null
    private var pendingNetworkRetryPositionMs: Long = 0L
    private var networkRetryAttempt: Int = 0
    private var networkRetryJob: Job? = null
    private var retriedOnNetwork: Network? = null
    private var lastQueueMediaIds: List<String> = emptyList()
    private val updatedUserRatings = HashMap<String, Float?>()
    private var queueItemsDirty: Boolean = true
    private var savedQueuePersisted: Boolean = false
    private lateinit var connectivityManager: ConnectivityManager
    private lateinit var player: ExoPlayer

    private val app by lazy { application as WristTunesApp }
    private val authRepository by lazy { app.container.authRepository }
    private val offlineRepository: OfflineRepository by lazy { app.container.offlineRepository }
    private val settingsRepository by lazy { app.container.settingsRepository }
    private val streamCacheManager by lazy { app.container.streamCacheManager }
    private val syncQueueManager by lazy { app.container.syncQueueManager }
    private val mediaServerApi by lazy { app.container.mediaServerApi }

    private val networkCallback = object : ConnectivityManager.NetworkCallback() {
        override fun onAvailable(network: Network) {
            val previous = activeNetwork
            val switched = previous != null && previous != network
            activeNetwork = network
            val caps = runCatching { connectivityManager.getNetworkCapabilities(network) }.getOrNull()
            val isValidated = caps?.let {
                it.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
                    it.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
            } ?: false
            lastNetworkWasValidated = isValidated
            serviceScope.launch {
                if (switched) {
                    app.container.httpClient.connectionPool.evictAll()
                }
                if (switched || isValidated) {
                    opportunisticallyFlushOfflineSync()
                }
                withContext(Dispatchers.Main.immediate) {
                    if (!::player.isInitialized) return@withContext
                    updateWakeModeFor(player.currentMediaItem)
                    if (switched || isValidated) {
                        retryPendingStreamAfterNetworkSwitch(network)
                    }
                }
            }
        }

        override fun onCapabilitiesChanged(network: Network, networkCapabilities: NetworkCapabilities) {
            if (network != activeNetwork) return
            val isValidated = networkCapabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
                networkCapabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
            val regainedInternet = isValidated && !lastNetworkWasValidated
            lastNetworkWasValidated = isValidated
            serviceScope.launch {
                if (regainedInternet) {
                    app.container.httpClient.connectionPool.evictAll()
                    opportunisticallyFlushOfflineSync()
                }
                withContext(Dispatchers.Main.immediate) {
                    if (!isValidated) {
                        retriedOnNetwork = null
                    }
                    if (::player.isInitialized) {
                        updateWakeModeFor(player.currentMediaItem)
                        if (regainedInternet) {
                            retryPendingStreamAfterNetworkSwitch(network)
                        }
                    }
                }
            }
        }

        override fun onLost(network: Network) {
            if (network != activeNetwork) return
            val replacement = runCatching { connectivityManager.activeNetwork }.getOrNull()
                ?.takeIf { it != network }
            activeNetwork = replacement
            val caps = replacement?.let {
                runCatching { connectivityManager.getNetworkCapabilities(it) }.getOrNull()
            }
            lastNetworkWasValidated = caps?.let {
                it.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
                    it.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
            } ?: false
            serviceScope.launch(Dispatchers.Main.immediate) {
                retriedOnNetwork = null
                if (::player.isInitialized) {
                    updateWakeModeFor(player.currentMediaItem)
                }
            }
        }
    }

    @OptIn(UnstableApi::class)
    override fun onCreate() {
        super.onCreate()

        connectivityManager = getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        activeNetwork = connectivityManager.activeNetwork
        lastNetworkWasValidated = hasValidatedInternet()

        val loadErrorPolicy = object : DefaultLoadErrorHandlingPolicy(MIN_LOADABLE_RETRY_COUNT) {
            override fun getRetryDelayMsFor(loadErrorInfo: LoadErrorHandlingPolicy.LoadErrorInfo): Long {
                if (!NetworkRetryBackoff.isRetryableLoadError(loadErrorInfo.exception)) {
                    return C.TIME_UNSET
                }
                val base = NetworkRetryBackoff.delayForAttemptMs((loadErrorInfo.errorCount - 1).coerceAtLeast(0))
                return base ?: C.TIME_UNSET
            }
        }
        val mediaSourceFactory = DefaultMediaSourceFactory(streamCacheManager.playbackDataSourceFactory)
            .setLoadErrorHandlingPolicy(loadErrorPolicy)

        val audioAttributes = AudioAttributes.Builder()
            .setUsage(C.USAGE_MEDIA)
            .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
            .build()

        // Fast-start, burst-friendly LoadControl: starts playback in <1s of Opus audio (750ms)
        // while keeping a 180s / 6 MB max buffer so the LTE modem drops to idle between bursts.
        val loadControl = DefaultLoadControl.Builder()
            .setBufferDurationsMs(
                MIN_BUFFER_MS,
                MAX_BUFFER_MS,
                BUFFER_FOR_PLAYBACK_MS,
                BUFFER_FOR_PLAYBACK_AFTER_REBUFFER_MS
            )
            .setTargetBufferBytes(TARGET_BUFFER_BYTES)
            .setPrioritizeTimeOverSizeThresholds(false)
            .setBackBuffer(0, false)
            .build()

        player = ExoPlayer.Builder(this)
            .setMediaSourceFactory(mediaSourceFactory)
            .setLoadControl(loadControl)
            .setAudioAttributes(audioAttributes, /* handleAudioFocus = */ true)
            .setHandleAudioBecomingNoisy(true)
            .setWakeMode(C.WAKE_MODE_NONE)
            .build()

        // Enable hardware audio offload when supported by the device/format.
        // In Media3 1.11.2, experimentalSetOffloadSchedulingEnabled() no longer exists because
        // offload scheduling is enabled automatically by ExoPlayerImplInternal when audio offload
        // is enabled and only audio renderers are active. ExoPlayerImpl.updateWakeAndWifiLock()
        // passes (playWhenReady && !isSleepingForOffload()) to WakeLockManager, so keeping
        // C.WAKE_MODE_LOCAL for local playback still lets the AP sleep during offload while
        // preventing stalls on non-offloadable tracks or transition windows. DefaultAudioSink
        // routes player.volume directly to AudioOutput.setVolume(), preserving LoudnessLeveling.
        val audioOffloadPreferences = TrackSelectionParameters.AudioOffloadPreferences.Builder()
            .setAudioOffloadMode(TrackSelectionParameters.AudioOffloadPreferences.AUDIO_OFFLOAD_MODE_ENABLED)
            .setIsGaplessSupportRequired(false)
            .setIsSpeedChangeSupportRequired(false)
            .build()
        player.trackSelectionParameters = player.trackSelectionParameters
            .buildUpon()
            .setAudioOffloadPreferences(audioOffloadPreferences)
            .build()

        serviceScope.launch {
            settingsRepository.settingsFlow
                .map { it.loudnessLevelingEnabled }
                .distinctUntilChanged()
                .collect { enabled ->
                    loudnessLevelingEnabled = enabled
                    withContext(Dispatchers.Main.immediate) {
                        if (::player.isInitialized) {
                            applyLoudnessLeveling(player.currentMediaItem)
                        }
                    }
                }
        }

        networkCallbackRegistered = runCatching {
            connectivityManager.registerDefaultNetworkCallback(networkCallback)
        }.isSuccess

        app.container.sleepTimerController.setOnExpireListener {
            serviceScope.launch(Dispatchers.Main.immediate) {
                if (::player.isInitialized && player.playWhenReady) {
                    player.pause()
                    pushComplicationSnapshot()
                }
            }
        }

        player.addListener(object : Player.Listener {
            override fun onIsPlayingChanged(isPlaying: Boolean) {
                if (isPlaying) {
                    clearPendingNetworkRetry()
                    scheduleLookaheadPreCacheIfReady()
                    startOnlineTimelineReporting()
                    scheduleScrobbleThresholdCheck()
                    reportCurrentTimelineState("playing")
                } else {
                    cancelLookaheadPreCache()
                    stopOnlineTimelineReporting()
                    cancelScrobbleThresholdCheck()
                    reportCurrentTimelineState("paused")
                    persistActiveQueueSnapshot(immediate = true)
                }
                pushComplicationSnapshot()
                updateWakeModeFor(player.currentMediaItem)
                updateIdleStopSchedule()
            }

            override fun onShuffleModeEnabledChanged(shuffleModeEnabled: Boolean) {
                if (shuffleModeEnabled && player.mediaItemCount > 1) {
                    applyFreshShuffleOrder(player)
                }
                scheduleLookaheadPreCacheIfReady(forceReschedule = true)
                persistActiveQueueSnapshot(immediate = false)
            }

            override fun onRepeatModeChanged(repeatMode: Int) {
                scheduleLookaheadPreCacheIfReady(forceReschedule = true)
                persistActiveQueueSnapshot(immediate = false)
            }

            override fun onPositionDiscontinuity(
                oldPosition: Player.PositionInfo,
                newPosition: Player.PositionInfo,
                reason: Int
            ) {
                if (reason == Player.DISCONTINUITY_REASON_SEEK &&
                    player.playbackState == Player.STATE_READY &&
                    player.isPlaying
                ) {
                    scheduleLookaheadPreCacheIfReady(forceReschedule = true)
                    scheduleScrobbleThresholdCheck()
                }
            }

            override fun onTimelineChanged(timeline: androidx.media3.common.Timeline, reason: Int) {
                if (reason == Player.TIMELINE_CHANGE_REASON_PLAYLIST_CHANGED && player.mediaItemCount > 0) {
                    val currentIds = captureQueueMediaIds(player)
                    val appendedOnly = currentIds.size > lastQueueMediaIds.size &&
                        lastQueueMediaIds.isNotEmpty() &&
                        currentIds.subList(0, lastQueueMediaIds.size) == lastQueueMediaIds
                    if (currentIds != lastQueueMediaIds) {
                        lastQueueMediaIds = currentIds
                        queueItemsDirty = true
                        if (player.shuffleModeEnabled && currentIds.size > 1 && !appendedOnly) {
                            applyFreshShuffleOrder(player)
                        }
                    }
                    persistActiveQueueSnapshot(immediate = false)
                } else if (player.mediaItemCount == 0) {
                    lastQueueMediaIds = emptyList()
                    updatedUserRatings.clear()
                    queueItemsDirty = true
                    savedQueuePersisted = false
                }
            }

            override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
                if (!playWhenReady) {
                    cancelNetworkRetryJob()
                }
                pushComplicationSnapshot()
                updateWakeModeFor(player.currentMediaItem)
                updateIdleStopSchedule()
            }

            override fun onMediaMetadataChanged(mediaMetadata: MediaMetadata) {
                pushComplicationSnapshot()
            }

            override fun onPlaybackStateChanged(playbackState: Int) {
                if (playbackState == Player.STATE_READY && player.isPlaying) {
                    clearPendingNetworkRetry()
                    scheduleLookaheadPreCacheIfReady()
                    scheduleScrobbleThresholdCheck()
                } else if (playbackState == Player.STATE_IDLE || playbackState == Player.STATE_ENDED) {
                    cancelLookaheadPreCache()
                    stopOnlineTimelineReporting()
                    cancelScrobbleThresholdCheck()
                    if (playbackState == Player.STATE_ENDED) {
                        maybeRecordScrobbleForCurrent(ended = true)
                        if (app.container.sleepTimerController.onTrackBoundary()) {
                            player.pause()
                            pushComplicationSnapshot()
                            updateWakeModeFor(player.currentMediaItem)
                            updateIdleStopSchedule()
                            return
                        }
                        // Guard against premature EOS on Plex live-transcode streams stalling the queue.
                        if (player.playWhenReady && player.hasNextMediaItem()) {
                            player.seekToNextMediaItem()
                            player.prepare()
                            player.play()
                            pushComplicationSnapshot()
                            return
                        }
                        reportCurrentTimelineState("stopped")
                    }
                }
                pushComplicationSnapshot()
                updateWakeModeFor(player.currentMediaItem)
                updateIdleStopSchedule()
            }

            override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
                if (reason == Player.MEDIA_ITEM_TRANSITION_REASON_AUTO &&
                    app.container.sleepTimerController.onTrackBoundary()
                ) {
                    applyLoudnessLeveling(mediaItem)
                    player.pause()
                    player.seekTo(0L)
                    pushComplicationSnapshot()
                    updateWakeModeFor(mediaItem)
                    updateIdleStopSchedule()
                    return
                }
                if (mediaItem?.mediaId != failoverMediaId) {
                    failoverJob?.cancel()
                    failoverJob = null
                    failoverMediaId = null
                }
                preCacheController.cancelIfDifferent(mediaItem?.mediaId)
                if (mediaItem?.mediaId != pendingNetworkRetryMediaId) {
                    clearPendingNetworkRetry()
                }
                scrobbledMediaKey = null
                cancelScrobbleThresholdCheck()
                if (!StreamCacheKeys.isRemoteScheme(mediaItem?.localConfiguration?.uri?.scheme)) {
                    stopOnlineTimelineReporting()
                }
                pushComplicationSnapshot()
                updateWakeModeFor(mediaItem)
                applyLoudnessLeveling(mediaItem)
                if (player.playbackState == Player.STATE_READY && player.isPlaying) {
                    scheduleLookaheadPreCacheIfReady()
                    startOnlineTimelineReporting()
                    scheduleScrobbleThresholdCheck()
                    reportCurrentTimelineState("playing")
                }
                persistActiveQueueSnapshot(immediate = false)
                if (mediaItem != null) {
                    val extras = mediaItem.mediaMetadata.extras
                    val offlineOnly = extras?.getBoolean(EXTRA_IS_OFFLINE, false) ?: false
                    val recentTrack = MediaItemFactory.toMediaTrack(mediaItem)
                    serviceScope.launch {
                        settingsRepository.updateLastPlayed(
                            trackKey = mediaItem.mediaId,
                            title = mediaItem.mediaMetadata.title?.toString().orEmpty(),
                            artist = mediaItem.mediaMetadata.artist?.toString().orEmpty(),
                            album = mediaItem.mediaMetadata.albumTitle?.toString().orEmpty(),
                            offlineOnly = offlineOnly
                        )
                        runCatching { offlineRepository.recordRecentPlayed(recentTrack) }
                        WristTunesSurfaceUpdater.requestTileUpdate(this@PlaybackService)
                    }
                }
            }

            override fun onPlayerError(error: PlaybackException) {
                val current = player.currentMediaItem ?: return
                val extras = current.mediaMetadata.extras
                val currentUri = current.localConfiguration?.uri?.toString().orEmpty()
                val isLocal = StreamCacheKeys.isLocalScheme(current.localConfiguration?.uri?.scheme)
                if (isLocal || currentUri.isBlank()) return

                // If a Plex live-transcode stream errors near EOF, advance cleanly instead of
                // triggering a wasteful transcode/direct fallback on the last few seconds.
                val currentPosMs = currentEffectivePositionMs(player)
                val metaDurationMs = extras?.getLong(EXTRA_DURATION_MS, 0L) ?: 0L
                if (PlaybackServiceHelpers.isNearEndOfTrack(currentPosMs, player.duration, metaDurationMs)) {
                    maybeRecordScrobbleForCurrent(ended = true)
                    if (player.hasNextMediaItem()) {
                        player.seekToNextMediaItem()
                        player.prepare()
                        player.play()
                    }
                    return
                }

                if (isPlaybackFailoverEligible(error)) {
                    val currentBaseUrl = extractOriginUrl(currentUri)
                    if (!currentBaseUrl.isNullOrBlank()) {
                        val failedIndex = player.currentMediaItemIndex
                        val failedMediaId = current.mediaId
                        val failedPositionMs = currentPosMs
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
                                    val updatedItem = rebaseMediaItem(
                                        item = active,
                                        newBaseUrl = alternateBaseUrl,
                                        triedUrls = triedUrls
                                    )
                                    if (updatedItem != null) {
                                        rebaseUpcomingRemoteItems(failedIndex + 1, alternateBaseUrl)
                                        clearPendingNetworkRetry()
                                        replaceAndResumeWithOffsetAwareness(failedIndex, failedPositionMs, updatedItem)
                                        return@withContext
                                    }
                                }
                                // Do NOT poison an Opus track by downgrading to DIRECT MP3 on a
                                // transient network/IO drop; wait for network recovery instead.
                                scheduleNetworkRetry(active.mediaId, failedPositionMs)
                            }
                        }
                        return
                    }
                    scheduleNetworkRetry(current.mediaId, currentPosMs)
                    return
                }

                // Recover once from expired Plex transcode sessions (HTTP 404/410) with a fresh
                // session UUID before downgrading away from Opus.
                if (tryRefreshExpiredTranscodeSession(current, extras, error, player.currentMediaItemIndex, currentPosMs)) {
                    return
                }

                // Never cascade MP3/direct fallbacks on rejected credentials (HTTP 401/403).
                val causes = generateSequence<Throwable>(error.cause) { it.cause }.toList()
                if (PlaybackServiceHelpers.isAuthFailureError(causes)) {
                    return
                }

                val fallbackIndex = player.currentMediaItemIndex
                val fallbackPositionMs = currentPosMs
                tryPlaybackFallback(current, extras, fallbackIndex, fallbackPositionMs)
            }
        })

        val openPlayerIntent = Intent(this, MainActivity::class.java).apply {
            action = ACTION_OPEN_PLAYER
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP
            putExtra(EXTRA_OPEN_PLAYER, true)
        }
        val sessionActivity = PendingIntent.getActivity(
            this,
            0,
            openPlayerIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val notificationProvider = DefaultMediaNotificationProvider.Builder(this)
            .build()
            .apply {
                setSmallIcon(R.drawable.ic_stat_wristtunes)
            }
        setMediaNotificationProvider(notificationProvider)

        mediaLibrarySession = MediaLibrarySession.Builder(this, player, libraryCallback)
            .setSessionActivity(sessionActivity)
            .build()
    }

    private fun applyLoudnessLeveling(mediaItem: MediaItem?) {
        if (!::player.isInitialized) return
        val extras = mediaItem?.mediaMetadata?.extras
        val gainDb = if (extras != null && extras.containsKey(EXTRA_GAIN_DB)) {
            extras.getFloat(EXTRA_GAIN_DB)
        } else {
            null
        }
        player.volume = LoudnessLeveling.computeVolume(gainDb, loudnessLevelingEnabled)
    }

    @OptIn(UnstableApi::class)
    private fun tryRefreshExpiredTranscodeSession(
        current: MediaItem,
        extras: Bundle?,
        error: PlaybackException,
        index: Int,
        positionMs: Long
    ): Boolean {
        val uri = current.localConfiguration?.uri?.toString().orEmpty()
        if (!MediaUrlBuilder.isUniversalTranscodeUrl(uri)) return false
        val alreadyRefreshed = extras?.getBoolean(EXTRA_REFRESHED_TRANSCODE_SESSION, false) ?: false
        if (alreadyRefreshed) return false
        val httpError = generateSequence<Throwable>(error.cause) { it.cause }
            .filterIsInstance<HttpDataSource.InvalidResponseCodeException>()
            .firstOrNull() ?: return false
        if (httpError.responseCode !in NetworkRetryBackoff.TRANSCODE_EXPIRED_STATUS_CODES) return false

        val refreshed = MediaUrlBuilder.withTranscodeOffsetAndFreshSession(
            url = uri,
            positionMs = positionMs,
            sessionId = UUID.randomUUID().toString()
        ) ?: return false
        val nextExtras = (extras?.let { Bundle(it) } ?: Bundle()).apply {
            putBoolean(EXTRA_REFRESHED_TRANSCODE_SESSION, true)
            putLong(EXTRA_STREAM_OFFSET_MS, refreshed.second)
        }
        val updatedItem = current.buildUpon()
            .setUri(refreshed.first.toUri())
            .setMediaMetadata(
                current.mediaMetadata.buildUpon()
                    .setExtras(nextExtras)
                    .build()
            )
            .build()
        replaceAndResume(index, 0L, updatedItem)
        return true
    }

    @OptIn(UnstableApi::class)
    private fun tryPlaybackFallback(
        current: MediaItem,
        extras: Bundle?,
        index: Int,
        positionMs: Long
    ): Boolean {
        // Stage 1: If Opus transcode failed (e.g. HTTP 400 / decoder mismatch), retry once
        // with safe MP3 transcode profile (omitting X-Plex-Client-Profile-Extra).
        val transcodeFallbackUrl = extras?.getString(EXTRA_TRANSCODE_FALLBACK_URL)
        val alreadyUsedTranscodeFallback = extras?.getBoolean(EXTRA_USED_TRANSCODE_FALLBACK, false) ?: false
        if (!alreadyUsedTranscodeFallback && !transcodeFallbackUrl.isNullOrBlank()) {
            val fallbackBadge = extras.getString(EXTRA_TRANSCODE_FALLBACK_BADGE) ?: "MP3"
            val fallbackCacheKey = extras.getString(EXTRA_TRANSCODE_FALLBACK_CACHE_KEY)
            val offsetResult = MediaUrlBuilder.withTranscodeOffsetAndFreshSession(
                url = transcodeFallbackUrl,
                positionMs = positionMs,
                sessionId = UUID.randomUUID().toString()
            )
            val targetUrl = offsetResult?.first ?: transcodeFallbackUrl
            val appliedOffsetMs = offsetResult?.second ?: 0L
            val resumeSeekMs = if (offsetResult != null) 0L else positionMs
            val nextExtras = Bundle(extras).apply {
                remove(EXTRA_TRANSCODE_FALLBACK_URL)
                putBoolean(EXTRA_USED_TRANSCODE_FALLBACK, true)
                putString(EXTRA_PLAYBACK_FORMAT_LABEL, fallbackBadge)
                putLong(EXTRA_STREAM_OFFSET_MS, appliedOffsetMs)
                if (!fallbackCacheKey.isNullOrBlank()) {
                    putString(EXTRA_CACHE_KEY, fallbackCacheKey)
                }
            }
            val updatedItem = current.buildUpon()
                .setUri(targetUrl.toUri())
                .setCustomCacheKey(fallbackCacheKey)
                .setMediaMetadata(
                    current.mediaMetadata.buildUpon()
                        .setExtras(nextExtras)
                        .build()
                )
                .build()
            replaceAndResume(index, resumeSeekMs, updatedItem)
            return true
        }

        // Stage 2: Fall back to raw direct part file if transcoding is unavailable.
        val fallbackUrl = extras?.getString(EXTRA_DIRECT_FALLBACK_URL)
        val alreadyUsedFallback = extras?.getBoolean(EXTRA_USED_DIRECT_FALLBACK, false) ?: false
        if (alreadyUsedFallback || fallbackUrl.isNullOrBlank()) return false
        val directBadge = extras.getString(EXTRA_DIRECT_FALLBACK_BADGE) ?: "DIRECT"
        val directCacheKey = extras.getString(EXTRA_DIRECT_FALLBACK_CACHE_KEY)
        val nextExtras = Bundle(extras).apply {
            remove(EXTRA_DIRECT_FALLBACK_URL)
            putBoolean(EXTRA_USED_DIRECT_FALLBACK, true)
            putString(EXTRA_PLAYBACK_FORMAT_LABEL, directBadge)
            putLong(EXTRA_STREAM_OFFSET_MS, 0L)
            if (!directCacheKey.isNullOrBlank()) {
                putString(EXTRA_CACHE_KEY, directCacheKey)
            }
        }
        val updatedItem = current.buildUpon()
            .setUri(fallbackUrl.toUri())
            .setCustomCacheKey(directCacheKey)
            .setMediaMetadata(
                current.mediaMetadata.buildUpon()
                    .setExtras(nextExtras)
                    .build()
            )
            .build()
        replaceAndResume(index, positionMs, updatedItem)
        return true
    }

    private fun rebaseMediaItem(
        item: MediaItem,
        newBaseUrl: String,
        triedUrls: ArrayList<String>? = null
    ): MediaItem? {
        val uri = item.localConfiguration?.uri ?: return null
        val scheme = uri.scheme ?: return null
        if (!scheme.equals("http", ignoreCase = true) && !scheme.equals("https", ignoreCase = true)) {
            return null
        }
        val rebasedStream = MediaUrlBuilder.rebaseUrl(uri.toString(), newBaseUrl) ?: return null
        val extras = item.mediaMetadata.extras
        val nextExtras = (extras?.let { Bundle(it) } ?: Bundle()).apply {
            if (triedUrls != null) {
                putStringArrayList(EXTRA_TRIED_BASE_URLS, triedUrls)
            }
            getString(EXTRA_TRANSCODE_FALLBACK_URL)?.let { fb ->
                MediaUrlBuilder.rebaseUrl(fb, newBaseUrl)
                    ?.let { putString(EXTRA_TRANSCODE_FALLBACK_URL, it) }
            }
            getString(EXTRA_DIRECT_FALLBACK_URL)?.let { fb ->
                MediaUrlBuilder.rebaseUrl(fb, newBaseUrl)
                    ?.let { putString(EXTRA_DIRECT_FALLBACK_URL, it) }
            }
            getString(EXTRA_ARTWORK_URL)?.let { art ->
                MediaUrlBuilder.rebaseUrl(art, newBaseUrl)
                    ?.let { putString(EXTRA_ARTWORK_URL, it) }
            }
        }
        return item.buildUpon()
            .setUri(rebasedStream.toUri())
            .setMediaMetadata(
                item.mediaMetadata.buildUpon()
                    .setArtworkUri(nextExtras.getString(EXTRA_ARTWORK_URL)?.toUri())
                    .setExtras(nextExtras)
                    .build()
            )
            .build()
    }

    private fun rebaseUpcomingRemoteItems(startIndex: Int, newBaseUrl: String) {
        val count = player.mediaItemCount
        if (startIndex >= count) return
        val updated = ArrayList<MediaItem>(count - startIndex)
        var anyChanged = false
        for (i in startIndex until count) {
            val item = player.getMediaItemAt(i)
            val rebased = rebaseMediaItem(item, newBaseUrl)
            if (rebased != null) {
                updated.add(rebased)
                anyChanged = true
            } else {
                updated.add(item)
            }
        }
        if (anyChanged) {
            player.replaceMediaItems(startIndex, count, updated)
        }
    }

    private fun scheduleNetworkRetry(mediaId: String, positionMs: Long) {
        if (pendingNetworkRetryMediaId != mediaId) {
            networkRetryAttempt = 0
        }
        pendingNetworkRetryMediaId = mediaId
        pendingNetworkRetryPositionMs = positionMs.coerceAtLeast(0L)
        // Avoid spinning doomed retry timers in LTE dead zones; ConnectivityManager callbacks
        // will immediately resume the pending stream once validated internet returns.
        if (!hasValidatedInternet()) {
            cancelNetworkRetryJob()
            return
        }
        val delayMs = NetworkRetryBackoff.delayForAttemptMs(networkRetryAttempt) ?: return
        networkRetryAttempt++
        networkRetryJob?.cancel()
        networkRetryJob = serviceScope.launch {
            delay(delayMs)
            withContext(Dispatchers.Main.immediate) {
                if (!::player.isInitialized || !player.playWhenReady) return@withContext
                val current = player.currentMediaItem ?: return@withContext
                if (current.mediaId != mediaId ||
                    StreamCacheKeys.isLocalScheme(current.localConfiguration?.uri?.scheme) ||
                    player.playerError == null ||
                    !hasValidatedInternet()
                ) {
                    return@withContext
                }
                val resumeMs = pendingNetworkRetryPositionMs.coerceAtLeast(currentEffectivePositionMs(player))
                replaceAndResumeWithOffsetAwareness(player.currentMediaItemIndex, resumeMs, current)
            }
        }
    }

    private fun cancelNetworkRetryJob() {
        networkRetryJob?.cancel()
        networkRetryJob = null
    }

    private fun clearPendingNetworkRetry() {
        cancelNetworkRetryJob()
        pendingNetworkRetryMediaId = null
        pendingNetworkRetryPositionMs = 0L
        networkRetryAttempt = 0
        retriedOnNetwork = null
    }

    private fun retryPendingStreamAfterNetworkSwitch(newNetwork: Network) {
        val targetMediaId = pendingNetworkRetryMediaId ?: return
        val current = player.currentMediaItem ?: return
        val currentError = player.playerError ?: return
        if (current.mediaId != targetMediaId ||
            StreamCacheKeys.isLocalScheme(current.localConfiguration?.uri?.scheme) ||
            !isPlaybackFailoverEligible(currentError) ||
            retriedOnNetwork == newNetwork
        ) {
            return
        }
        cancelNetworkRetryJob()
        retriedOnNetwork = newNetwork
        val resumeMs = pendingNetworkRetryPositionMs.coerceAtLeast(currentEffectivePositionMs(player))
        replaceAndResumeWithOffsetAwareness(player.currentMediaItemIndex, resumeMs, current)
    }

    private fun pushComplicationSnapshot(force: Boolean = false) {
        if (!::player.isInitialized) return
        val item = player.currentMediaItem
        val snapshot = NowPlayingSnapshot(
            hasActiveItem = item != null,
            title = item?.mediaMetadata?.title?.toString().orEmpty(),
            artist = item?.mediaMetadata?.artist?.toString().orEmpty(),
            isPlaying = PlaybackIntentPolicy.isEffectivelyPlaying(
                playWhenReady = player.playWhenReady,
                playbackState = player.playbackState
            )
        )
        WristTunesSurfaceUpdater.requestComplicationUpdateIfChanged(
            context = this@PlaybackService,
            snapshot = snapshot,
            force = force
        )
    }

    private suspend fun opportunisticallyFlushOfflineSync() {
        val settings = runCatching { settingsRepository.settingsFlow.first() }.getOrNull() ?: return
        if (!settings.hasServerCredentials || !hasValidatedInternet()) return
        runCatching { syncQueueManager.flushPendingMutations() }
    }

    private fun currentEffectivePositionMs(exoPlayer: ExoPlayer): Long {
        val streamOffsetMs = exoPlayer.currentMediaItem?.mediaMetadata?.extras
            ?.getLong(EXTRA_STREAM_OFFSET_MS, 0L) ?: 0L
        return PlaybackPositionResolver.effectivePositionMs(
            playerPositionMs = exoPlayer.currentPosition,
            streamOffsetMs = streamOffsetMs
        )
    }

    private fun withTranscodeOffset(item: MediaItem, positionMs: Long): Pair<MediaItem, Long> {
        val uri = item.localConfiguration?.uri?.toString().orEmpty()
        val refreshed = MediaUrlBuilder.withTranscodeOffsetAndFreshSession(
            url = uri,
            positionMs = positionMs,
            sessionId = UUID.randomUUID().toString()
        ) ?: return item to positionMs.coerceAtLeast(0L)
        val nextExtras = (item.mediaMetadata.extras?.let { Bundle(it) } ?: Bundle()).apply {
            putLong(EXTRA_STREAM_OFFSET_MS, refreshed.second)
        }
        val updatedItem = item.buildUpon()
            .setUri(refreshed.first.toUri())
            .setMediaMetadata(item.mediaMetadata.buildUpon().setExtras(nextExtras).build())
            .build()
        return updatedItem to 0L
    }

    private fun clearTranscodeOffset(item: MediaItem): MediaItem {
        val uri = item.localConfiguration?.uri?.toString().orEmpty()
        val extras = item.mediaMetadata.extras
        val hasOffset = (extras?.getLong(EXTRA_STREAM_OFFSET_MS, 0L) ?: 0L) > 0L
        val cleanUri = MediaUrlBuilder.clearTranscodeOffset(uri)
        if (!hasOffset && cleanUri == null) return item
        val nextExtras = (extras?.let { Bundle(it) } ?: Bundle()).apply {
            putLong(EXTRA_STREAM_OFFSET_MS, 0L)
        }
        return item.buildUpon()
            .apply { if (cleanUri != null) setUri(cleanUri.toUri()) }
            .setMediaMetadata(item.mediaMetadata.buildUpon().setExtras(nextExtras).build())
            .build()
    }

    private fun replaceAndResumeWithOffsetAwareness(index: Int, effectivePositionMs: Long, item: MediaItem) {
        val (targetItem, seekMs) = withTranscodeOffset(item, effectivePositionMs)
        replaceAndResume(index, seekMs, targetItem)
    }

    private fun replaceAndResume(index: Int, positionMs: Long, updatedItem: MediaItem) {
        player.replaceMediaItem(index, updatedItem)
        player.seekTo(index, positionMs)
        player.prepare()
        player.play()
    }

    private fun isPlaybackFailoverEligible(error: PlaybackException): Boolean {
        val causes = generateSequence<Throwable>(error.cause) { it.cause }.toList()
        return PlaybackServiceHelpers.isFailoverEligibleError(
            errorCode = error.errorCode,
            causes = causes,
            failoverHttpCodes = FAILOVER_HTTP_STATUS_CODES
        )
    }

    private fun extractOriginUrl(rawUrl: String): String? {
        val parsed = rawUrl.toHttpUrlOrNull() ?: return null
        if (parsed.scheme != "http" && parsed.scheme != "https") return null
        return "${parsed.scheme}://${parsed.host}:${parsed.port}"
    }

    @OptIn(UnstableApi::class)
    private fun applyFreshShuffleOrder(exoPlayer: ExoPlayer) {
        val count = exoPlayer.mediaItemCount
        if (count <= 1) return
        val first = exoPlayer.currentMediaItemIndex.coerceIn(0, count - 1)
        exoPlayer.setShuffleOrder(PlaybackServiceHelpers.createShuffleOrderWithFirst(count, first))
    }

    private fun captureQueueMediaIds(exoPlayer: ExoPlayer): List<String> {
        val count = exoPlayer.mediaItemCount
        if (count == 0) return emptyList()
        val ids = ArrayList<String>(count)
        for (i in 0 until count) {
            ids.add(exoPlayer.getMediaItemAt(i).mediaId)
        }
        return ids
    }

    private fun updateWakeModeFor(mediaItem: MediaItem?) {
        val isRemote = mediaItem?.localConfiguration?.uri?.scheme
            ?.let { it.equals("http", ignoreCase = true) || it.equals("https", ignoreCase = true) }
            ?: false
        val activelyStreaming = player.playWhenReady &&
            player.playbackState != Player.STATE_IDLE &&
            player.playbackState != Player.STATE_ENDED
        // Keep WAKE_MODE_NETWORK whenever actively streaming over Wi-Fi OR LTE so CPU/radio do
        // not sleep mid-track; use WAKE_MODE_LOCAL strictly for local file:// playback.
        val targetMode = when {
            !activelyStreaming -> C.WAKE_MODE_NONE
            isRemote -> C.WAKE_MODE_NETWORK
            else -> C.WAKE_MODE_LOCAL
        }
        player.setWakeMode(targetMode)
    }

    private fun cancelLookaheadPreCache() {
        preCacheController.cancel()
    }

    private fun scheduleLookaheadPreCacheIfReady(forceReschedule: Boolean = false) {
        if (!::player.isInitialized || player.playbackState != Player.STATE_READY || !player.isPlaying) {
            return
        }
        val current = player.currentMediaItem ?: return
        if (!StreamCacheKeys.isRemoteScheme(current.localConfiguration?.uri?.scheme)) {
            cancelLookaheadPreCache()
            return
        }
        if (resolveNextLookaheadTarget() == null) {
            cancelLookaheadPreCache()
            return
        }
        val metaDurationMs = current.mediaMetadata.extras?.getLong(EXTRA_DURATION_MS, 0L) ?: 0L
        val delayToFullMs = LookaheadPreCachePolicy.delayBeforeFullLookaheadMs(
            positionMs = currentEffectivePositionMs(player),
            playerDurationMs = player.duration,
            metadataDurationMs = metaDurationMs
        )
        preCacheController.schedule(
            mediaId = current.mediaId,
            delayToFullLookaheadMs = delayToFullMs,
            forceReschedule = forceReschedule
        )
    }

    private suspend fun resolveNextLookaheadTargetIfActive(
        expectedMediaId: String
    ): Pair<android.net.Uri, String>? = withContext(Dispatchers.Main.immediate) {
        if (!::player.isInitialized ||
            !player.isPlaying ||
            player.playbackState != Player.STATE_READY ||
            player.currentMediaItem?.mediaId != expectedMediaId
        ) {
            return@withContext null
        }
        val currentScheme = player.currentMediaItem?.localConfiguration?.uri?.scheme
        if (!StreamCacheKeys.isRemoteScheme(currentScheme)) return@withContext null
        if (!hasValidatedInternet()) return@withContext null
        resolveNextLookaheadTarget()
    }

    @OptIn(UnstableApi::class)
    private fun resolveNextLookaheadTarget(): Pair<android.net.Uri, String>? {
        val count = player.mediaItemCount
        if (count <= 1) return null
        val nextIdx = player.nextMediaItemIndex
        if (nextIdx == C.INDEX_UNSET || nextIdx !in 0 until count || nextIdx == player.currentMediaItemIndex) {
            return null
        }
        val item = player.getMediaItemAt(nextIdx)
        val uri = item.localConfiguration?.uri ?: return null
        if (!StreamCacheKeys.isRemoteScheme(uri.scheme)) return null
        if (MediaUrlBuilder.isUniversalTranscodeUrl(uri.toString())) return null
        val isOffline = item.mediaMetadata.extras?.getBoolean(EXTRA_IS_OFFLINE, false) ?: false
        if (isOffline) return null
        val cacheKey = item.mediaMetadata.extras?.getString(EXTRA_CACHE_KEY)
            ?.takeIf { it.isNotBlank() }
            ?: item.localConfiguration?.customCacheKey
            ?.takeIf { it.isNotBlank() }
            ?: return null
        return uri to cacheKey
    }

    private fun capturePlaybackSnapshot(): SavedPlaybackSnapshot? {
        if (!::player.isInitialized || player.mediaItemCount == 0) return null
        val count = player.mediaItemCount
        val items = ArrayList<io.github.wristtunes.data.model.MediaTrack>(count)
        var offlineOnly = false
        for (i in 0 until count) {
            val item = player.getMediaItemAt(i)
            if (i == 0) {
                offlineOnly = item.mediaMetadata.extras?.getBoolean(EXTRA_OFFLINE_ONLY_QUEUE, false) ?: false
            }
            val baseTrack = MediaItemFactory.toMediaTrack(item)
            val overrideRating = updatedUserRatings[baseTrack.ratingKey]
            items.add(
                if (updatedUserRatings.containsKey(baseTrack.ratingKey)) {
                    baseTrack.copy(userRating = overrideRating)
                } else {
                    baseTrack
                }
            )
        }
        return SavedPlaybackSnapshot(
            items = items,
            currentIndex = player.currentMediaItemIndex.coerceIn(0, (count - 1).coerceAtLeast(0)),
            positionMs = currentEffectivePositionMs(player),
            shuffleMode = player.shuffleModeEnabled,
            repeatMode = player.repeatMode,
            offlineOnly = offlineOnly
        )
    }

    private data class PlaybackStateWrite(
        val currentIndex: Int,
        val positionMs: Long,
        val shuffleMode: Boolean,
        val repeatMode: Int,
        val offlineOnly: Boolean
    )

    private fun capturePlaybackStateWrite(): PlaybackStateWrite? {
        if (!::player.isInitialized || player.mediaItemCount == 0) return null
        val offlineOnly = player.getMediaItemAt(0).mediaMetadata.extras
            ?.getBoolean(EXTRA_OFFLINE_ONLY_QUEUE, false) ?: false
        return PlaybackStateWrite(
            currentIndex = player.currentMediaItemIndex.coerceIn(0, (player.mediaItemCount - 1).coerceAtLeast(0)),
            positionMs = currentEffectivePositionMs(player),
            shuffleMode = player.shuffleModeEnabled,
            repeatMode = player.repeatMode,
            offlineOnly = offlineOnly
        )
    }

    private fun persistActiveQueueSnapshot(immediate: Boolean) {
        if (!::player.isInitialized || player.mediaItemCount == 0) return
        val needsFullQueueSave = queueItemsDirty || !savedQueuePersisted
        if (!needsFullQueueSave) {
            val state = capturePlaybackStateWrite() ?: return
            if (immediate) {
                persistQueueJob?.cancel()
                persistQueueJob = null
                app.container.appScope.launch {
                    runCatching {
                        offlineRepository.updateSavedPlaybackState(
                            currentIndex = state.currentIndex,
                            positionMs = state.positionMs,
                            shuffleMode = state.shuffleMode,
                            repeatMode = state.repeatMode,
                            offlineOnly = state.offlineOnly
                        )
                    }
                }
            } else {
                persistQueueJob?.cancel()
                persistQueueJob = serviceScope.launch {
                    delay(PERSIST_DEBOUNCE_MS)
                    val latest = withContext(Dispatchers.Main.immediate) { capturePlaybackStateWrite() }
                        ?: state
                    runCatching {
                        offlineRepository.updateSavedPlaybackState(
                            currentIndex = latest.currentIndex,
                            positionMs = latest.positionMs,
                            shuffleMode = latest.shuffleMode,
                            repeatMode = latest.repeatMode,
                            offlineOnly = latest.offlineOnly
                        )
                    }
                }
            }
            return
        }

        val snapshot = capturePlaybackSnapshot() ?: return
        if (immediate) {
            queueItemsDirty = false
            savedQueuePersisted = true
            persistQueueJob?.cancel()
            persistQueueJob = null
            app.container.appScope.launch {
                runCatching { offlineRepository.savePlaybackSnapshot(snapshot) }
            }
        } else {
            persistQueueJob?.cancel()
            persistQueueJob = serviceScope.launch {
                delay(PERSIST_DEBOUNCE_MS)
                val latest = withContext(Dispatchers.Main.immediate) {
                    val captured = capturePlaybackSnapshot()
                    if (captured != null) {
                        queueItemsDirty = false
                        savedQueuePersisted = true
                    }
                    captured
                } ?: snapshot
                runCatching { offlineRepository.savePlaybackSnapshot(latest) }
            }
        }
    }

    private fun hasValidatedInternet(): Boolean = runCatching {
        val network = connectivityManager.activeNetwork ?: return@runCatching false
        val caps = connectivityManager.getNetworkCapabilities(network) ?: return@runCatching false
        caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
            caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
    }.getOrDefault(false)

    private fun isCurrentItemRemote(): Boolean {
        if (!::player.isInitialized) return false
        val scheme = player.currentMediaItem?.localConfiguration?.uri?.scheme
        return StreamCacheKeys.isRemoteScheme(scheme)
    }

    private fun reportCurrentTimelineState(state: String) {
        // Never wake the radio solely for timeline pings when playing offline file:// tracks.
        if (!isCurrentItemRemote() || !hasValidatedInternet()) return
        val item = player.currentMediaItem ?: return
        val ratingKey = item.mediaId.takeIf { it.isNotBlank() } ?: return
        val timeMs = currentEffectivePositionMs(player)
        val durationMs = (player.duration.takeIf { it > 0L }
            ?: item.mediaMetadata.extras?.getLong(EXTRA_DURATION_MS, 0L)
            ?: 0L).coerceAtLeast(0L)
        app.container.appScope.launch {
            runCatching {
                authRepository.executeWithFailover { url, token ->
                    mediaServerApi.reportTimeline(
                        baseUrl = url,
                        token = token,
                        ratingKey = ratingKey,
                        state = state,
                        timeMs = timeMs,
                        durationMs = durationMs
                    )
                }
            }
        }
    }

    private fun startOnlineTimelineReporting() {
        if (timelineReportJob?.isActive == true) return
        if (!isCurrentItemRemote()) return
        timelineReportJob = serviceScope.launch {
            while (true) {
                delay(TIMELINE_REPORT_INTERVAL_MS)
                val stillRemotePlaying = withContext(Dispatchers.Main.immediate) {
                    ::player.isInitialized && player.isPlaying && isCurrentItemRemote()
                }
                if (!stillRemotePlaying) break
                withContext(Dispatchers.Main.immediate) {
                    reportCurrentTimelineState("playing")
                }
            }
        }
    }

    private fun stopOnlineTimelineReporting() {
        timelineReportJob?.cancel()
        timelineReportJob = null
    }

    private fun scheduleScrobbleThresholdCheck() {
        if (!::player.isInitialized || !player.isPlaying) return
        val item = player.currentMediaItem ?: return
        val ratingKey = item.mediaId.takeIf { it.isNotBlank() } ?: return
        if (scrobbledMediaKey == ratingKey) return
        val durationMs = player.duration.takeIf { it > 0L }
            ?: item.mediaMetadata.extras?.getLong(EXTRA_DURATION_MS, 0L)
            ?: 0L
        val waitMs = ScrobbleCompletionTracker.remainingMsUntilThreshold(
            positionMs = currentEffectivePositionMs(player),
            durationMs = durationMs
        ) ?: return
        scrobbleCheckJob?.cancel()
        scrobbleCheckJob = serviceScope.launch {
            delay(waitMs.coerceAtLeast(250L))
            withContext(Dispatchers.Main.immediate) {
                if (::player.isInitialized && player.currentMediaItem?.mediaId == ratingKey) {
                    maybeRecordScrobbleForCurrent(ended = false)
                }
            }
        }
    }

    private fun cancelScrobbleThresholdCheck() {
        scrobbleCheckJob?.cancel()
        scrobbleCheckJob = null
    }

    private fun maybeRecordScrobbleForCurrent(ended: Boolean) {
        if (!::player.isInitialized) return
        val item = player.currentMediaItem ?: return
        val ratingKey = item.mediaId.takeIf { it.isNotBlank() } ?: return
        if (scrobbledMediaKey == ratingKey) return
        val durationMs = player.duration.takeIf { it > 0L }
            ?: item.mediaMetadata.extras?.getLong(EXTRA_DURATION_MS, 0L)
            ?: 0L
        val positionMs = currentEffectivePositionMs(player)
        if (!ScrobbleCompletionTracker.shouldScrobble(positionMs, durationMs, ended)) return
        scrobbledMediaKey = ratingKey
        val online = isCurrentItemRemote() && hasValidatedInternet()
        app.container.appScope.launch {
            runCatching {
                syncQueueManager.recordScrobble(ratingKey = ratingKey, isOnline = online)
            }
        }
    }

    private fun updateIdleStopSchedule() {
        val active = ::player.isInitialized &&
            (player.isPlaying ||
                (player.playWhenReady &&
                    player.playbackState != Player.STATE_IDLE &&
                    player.playbackState != Player.STATE_ENDED))
        if (active) {
            idleStopJob?.cancel()
            idleStopJob = null
        } else if (idleStopJob?.isActive != true) {
            idleStopJob = serviceScope.launch(Dispatchers.Main.immediate) {
                delay(IDLE_STOP_DELAY_MS)
                if (!::player.isInitialized) return@launch
                val stillIdle = !player.isPlaying &&
                    (!player.playWhenReady ||
                        player.playbackState == Player.STATE_IDLE ||
                        player.playbackState == Player.STATE_ENDED)
                if (stillIdle) {
                    player.setWakeMode(C.WAKE_MODE_NONE)
                    stopForeground(STOP_FOREGROUND_DETACH)
                    stopSelf()
                }
            }
        }
    }

    private val libraryCallback = object : MediaLibrarySession.Callback {
        @OptIn(UnstableApi::class)
        override fun onConnect(
            session: MediaSession,
            controller: MediaSession.ControllerInfo
        ): MediaSession.ConnectionResult {
            val builder = MediaSession.ConnectionResult.DEFAULT_SESSION_AND_LIBRARY_COMMANDS.buildUpon()
            if (controller.packageName == packageName) {
                builder
                    .add(SessionCommand(ACTION_UPDATE_USER_RATING, Bundle.EMPTY))
                    .add(SessionCommand(ACTION_RESTART_CURRENT_TRACK, Bundle.EMPTY))
                    .add(SessionCommand(ACTION_PLAY_QUEUE_INDEX, Bundle.EMPTY))
                    .add(SessionCommand(ACTION_SEEK_TO_POSITION, Bundle.EMPTY))
            }
            return MediaSession.ConnectionResult.AcceptedResultBuilder(session)
                .setAvailableSessionCommands(builder.build())
                .build()
        }

        override fun onCustomCommand(
            session: MediaSession,
            controller: MediaSession.ControllerInfo,
            customCommand: SessionCommand,
            args: Bundle
        ): ListenableFuture<SessionResult> {
            if (controller.packageName != packageName) {
                return Futures.immediateFuture(SessionResult(SessionError.ERROR_PERMISSION_DENIED))
            }
            when (customCommand.customAction) {
                ACTION_UPDATE_USER_RATING -> {
                    val ratingKey = args.getString(EXTRA_RATING_KEY).orEmpty()
                    val rating = args.getFloat(EXTRA_RATING_VALUE, 0f)
                    if (ratingKey.isNotBlank() && ::player.isInitialized) {
                        updatedUserRatings[ratingKey] = rating.takeIf { it > 0f }
                        queueItemsDirty = true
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
                                        putFloat(EXTRA_USER_RATING, rating)
                                    } else {
                                        remove(EXTRA_USER_RATING)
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

                ACTION_RESTART_CURRENT_TRACK -> {
                    if (::player.isInitialized && player.mediaItemCount > 0) {
                        val idx = player.currentMediaItemIndex
                        val current = player.getMediaItemAt(idx)
                        val cleared = clearTranscodeOffset(current)
                        if (cleared !== current) {
                            replaceAndResume(idx, 0L, cleared)
                        } else {
                            player.seekTo(idx, 0L)
                            player.play()
                        }
                    }
                    return Futures.immediateFuture(SessionResult(SessionResult.RESULT_SUCCESS))
                }

                ACTION_PLAY_QUEUE_INDEX -> {
                    val targetIdx = args.getInt(EXTRA_QUEUE_INDEX, -1)
                    if (::player.isInitialized && targetIdx in 0 until player.mediaItemCount) {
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

                ACTION_SEEK_TO_POSITION -> {
                    val requestedPosMs = args.getLong(EXTRA_SEEK_POSITION_MS, 0L).coerceAtLeast(0L)
                    if (::player.isInitialized && player.mediaItemCount > 0) {
                        val idx = player.currentMediaItemIndex
                        val current = player.getMediaItemAt(idx)
                        val uri = current.localConfiguration?.uri?.toString().orEmpty()
                        val isTranscode = MediaUrlBuilder.isUniversalTranscodeUrl(uri)
                        val hasOffset = (current.mediaMetadata.extras?.getLong(EXTRA_STREAM_OFFSET_MS, 0L) ?: 0L) > 0L
                        if (isTranscode || hasOffset) {
                            val wasPlaying = player.playWhenReady
                            val metaDurationMs = current.mediaMetadata.extras?.getLong(EXTRA_DURATION_MS, 0L) ?: 0L
                            val durationMs = PlaybackDurationResolver.resolveDurationMs(player.duration, metaDurationMs)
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
            val future = com.google.common.util.concurrent.SettableFuture.create<MediaSession.MediaItemsWithStartPosition>()
            serviceScope.launch {
                try {
                    app.container.ensureInitialized()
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
                        if (::player.isInitialized) {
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
                                            Bundle().apply {
                                                putBoolean(EXTRA_IS_OFFLINE, true)
                                                putString(EXTRA_LOCAL_THUMB_PATH, track.localThumbPath)
                                                putString(EXTRA_PLAYBACK_FORMAT_LABEL, "OFFLINE")
                                                putLong(EXTRA_DURATION_MS, track.durationMs)
                                                track.gainDb?.let { putFloat(EXTRA_GAIN_DB, it) }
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
        persistActiveQueueSnapshot(immediate = true)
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
        persistActiveQueueSnapshot(immediate = true)
        app.container.sleepTimerController.setOnExpireListener(null)
        if (::player.isInitialized) {
            val item = player.currentMediaItem
            WristTunesSurfaceUpdater.requestComplicationUpdateIfChanged(
                context = this,
                snapshot = NowPlayingSnapshot(
                    hasActiveItem = item != null,
                    title = item?.mediaMetadata?.title?.toString().orEmpty(),
                    artist = item?.mediaMetadata?.artist?.toString().orEmpty(),
                    isPlaying = false
                )
            )
        } else {
            NowPlayingSnapshotHolder.clear()
        }
        cancelNetworkRetryJob()
        if (networkCallbackRegistered) {
            runCatching { connectivityManager.unregisterNetworkCallback(networkCallback) }
            networkCallbackRegistered = false
        }
        failoverJob?.cancel()
        failoverJob = null
        cancelLookaheadPreCache()
        stopOnlineTimelineReporting()
        cancelScrobbleThresholdCheck()
        persistQueueJob?.cancel()
        persistQueueJob = null
        idleStopJob?.cancel()
        idleStopJob = null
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
        const val ACTION_OPEN_PLAYER = "io.github.wristtunes.action.OPEN_PLAYER"
        const val ACTION_UPDATE_USER_RATING = "io.github.wristtunes.action.UPDATE_USER_RATING"
        const val ACTION_RESTART_CURRENT_TRACK = "io.github.wristtunes.action.RESTART_CURRENT_TRACK"
        const val ACTION_PLAY_QUEUE_INDEX = "io.github.wristtunes.action.PLAY_QUEUE_INDEX"
        const val ACTION_SEEK_TO_POSITION = "io.github.wristtunes.action.SEEK_TO_POSITION"
        const val EXTRA_RATING_KEY = "extra_rating_key"
        const val EXTRA_RATING_VALUE = "extra_rating_value"
        const val EXTRA_QUEUE_INDEX = "extra_queue_index"
        const val EXTRA_SEEK_POSITION_MS = "extra_seek_position_ms"
        const val EXTRA_STREAM_OFFSET_MS = "extra_stream_offset_ms"
        const val EXTRA_CACHE_KEY = "extra_cache_key"
        const val EXTRA_TRANSCODE_FALLBACK_URL = "extra_transcode_fallback_url"
        const val EXTRA_TRANSCODE_FALLBACK_BADGE = "extra_transcode_fallback_badge"
        const val EXTRA_TRANSCODE_FALLBACK_CACHE_KEY = "extra_transcode_fallback_cache_key"
        const val EXTRA_USED_TRANSCODE_FALLBACK = "extra_used_transcode_fallback"
        const val EXTRA_REFRESHED_TRANSCODE_SESSION = "extra_refreshed_transcode_session"
        const val EXTRA_DIRECT_FALLBACK_URL = "extra_direct_fallback_url"
        const val EXTRA_DIRECT_FALLBACK_BADGE = "extra_direct_fallback_badge"
        const val EXTRA_DIRECT_FALLBACK_CACHE_KEY = "extra_direct_fallback_cache_key"
        const val EXTRA_USED_DIRECT_FALLBACK = "extra_used_direct_fallback"
        const val EXTRA_PLAYBACK_FORMAT_LABEL = "extra_playback_format_label"
        const val EXTRA_GAIN_DB = "extra_gain_db"
        const val EXTRA_DURATION_MS = "extra_duration_ms"
        const val EXTRA_TRIED_BASE_URLS = "extra_tried_base_urls"
        const val EXTRA_IS_OFFLINE = "extra_is_offline"
        const val EXTRA_OFFLINE_ONLY_QUEUE = "extra_offline_only_queue"
        const val EXTRA_LOCAL_FILE_PATH = "extra_local_file_path"
        const val EXTRA_LOCAL_THUMB_PATH = "extra_local_thumb_path"
        const val EXTRA_THUMB_PATH = "extra_thumb_path"
        const val EXTRA_PART_KEY = "extra_part_key"
        const val EXTRA_CONTAINER = "extra_container"
        const val EXTRA_AUDIO_CODEC = "extra_audio_codec"
        const val EXTRA_BITRATE_KBPS = "extra_bitrate_kbps"
        const val EXTRA_ALBUM_RATING_KEY = "extra_album_rating_key"
        const val EXTRA_ARTIST_RATING_KEY = "extra_artist_rating_key"
        const val EXTRA_USER_RATING = "extra_user_rating"
        const val EXTRA_ARTWORK_URL = "extra_artwork_url"
        const val EXTRA_OPEN_PLAYER = "extra_open_player"
        private const val MIN_LOADABLE_RETRY_COUNT = 4
        private const val MIN_BUFFER_MS = 30_000
        private const val MAX_BUFFER_MS = 180_000
        private const val BUFFER_FOR_PLAYBACK_MS = 750
        private const val BUFFER_FOR_PLAYBACK_AFTER_REBUFFER_MS = 1_500
        private const val TARGET_BUFFER_BYTES = 6 * 1024 * 1024
        private const val IDLE_STOP_DELAY_MS = 5 * 60 * 1_000L
        private const val PERSIST_DEBOUNCE_MS = 750L
        private const val TIMELINE_REPORT_INTERVAL_MS = 30_000L
        private val FAILOVER_HTTP_STATUS_CODES = setOf(502, 503, 504)
    }
}
