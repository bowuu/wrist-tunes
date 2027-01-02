package io.github.wristtunes.playback

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.os.Bundle
import android.os.SystemClock
import android.util.Log
import androidx.annotation.OptIn
import androidx.core.net.toUri
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.TrackSelectionParameters
import androidx.media3.common.Tracks
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSourceBitmapLoader
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.HttpDataSource
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.DecoderReuseEvaluation
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.analytics.AnalyticsListener
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.upstream.DefaultLoadErrorHandlingPolicy
import androidx.media3.exoplayer.upstream.LoadErrorHandlingPolicy
import androidx.media3.session.CacheBitmapLoader
import androidx.media3.session.DefaultMediaNotificationProvider
import androidx.media3.session.MediaLibraryService
import androidx.media3.session.MediaSession
import androidx.media3.session.SessionCommand
import io.github.wristtunes.MainActivity
import io.github.wristtunes.R
import io.github.wristtunes.WristTunesApp
import io.github.wristtunes.complication.NowPlayingSnapshot
import io.github.wristtunes.complication.NowPlayingSnapshotHolder
import io.github.wristtunes.data.api.ConnectionHealth
import io.github.wristtunes.data.api.MediaUrlBuilder
import io.github.wristtunes.data.model.SavedServerConnection
import io.github.wristtunes.data.model.StreamQuality
import io.github.wristtunes.data.network.NetworkTransport
import io.github.wristtunes.data.offline.OfflineRepository
import io.github.wristtunes.data.offline.ScrobbleCompletionTracker
import io.github.wristtunes.tile.WristTunesSurfaceUpdater
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import java.util.UUID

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
    private var lastNetworkTransport: NetworkTransport = NetworkTransport.OFFLINE
    @Volatile
    private var lastNetworkWasValidated: Boolean = false
    @Volatile
    private var lastNetworkWasRetryable: Boolean = false
    @Volatile
    private var loudnessLevelingEnabled: Boolean = true
    @Volatile
    private var audioOffloadSettingEnabled: Boolean = true
    @Volatile
    private var lastOffloadedPlayback: Boolean? = null
    @Volatile
    private var lastSleepingForOffload: Boolean = false
    @Volatile
    private var activeBaseUrl: String = ""
    @Volatile
    private var lastObservedBaseUrl: String? = null
    @Volatile
    private var lastObservedStreamQuality: StreamQuality? = null
    @Volatile
    private var activeClientIdentifier: String = ""
    @Volatile
    private var isRebuildingQuality: Boolean = false
    private val qualityRebuildMutex = Mutex()
    private val trackTelemetryLock = Any()
    @Volatile
    private var lastLoggedTrackSignature: String? = null
    @Volatile
    private var lastDecodedFormat: Format? = null
    private var activeTrackTelemetryJob: Job? = null
    @Volatile
    private var activeServerConnections: List<SavedServerConnection> = emptyList()
    private val relayRetestLock = Any()
    private var relayRetestJob: Job? = null
    @Volatile
    private var lastRelayRetestElapsedMs: Long = -1L
    private var bufferingStartedElapsedMs: Long = 0L
    private var lastPlaybackState: Int = Player.STATE_IDLE
    private var pendingNetworkRetryMediaId: String? = null
    private var pendingNetworkRetryPositionMs: Long = 0L
    private var pendingNetworkRetryErrorMessage: String = "Connection lost — couldn't resume stream"
    private var networkRetryAttempt: Int = 0
    private var networkRetryJob: Job? = null
    private var directRetryJob: Job? = null
    private var directRetryMediaId: String? = null
    private var directRetryOrigin: String? = null
    private var directRetryAttempts: Int = 0
    private var retriedOnNetwork: Network? = null
    private var retriedOnTransport: NetworkTransport? = null
    private var lastFailoverNetwork: Network? = null
    private var lastQueueMediaIds: List<String> = emptyList()
    private val updatedUserRatings = HashMap<String, Float?>()
    private var queueItemsDirty: Boolean = true
    private var savedQueuePersisted: Boolean = false
    private lateinit var connectivityManager: ConnectivityManager
    private lateinit var player: ExoPlayer

    private val app by lazy { application as WristTunesApp }
    private val authRepository by lazy { app.container.authRepository }
    private val diagnosticsStore by lazy { app.container.diagnosticsStore }
    private val dataUsageTracker by lazy { app.container.dataUsageTracker }
    private val offlineRepository: OfflineRepository by lazy { app.container.offlineRepository }
    private val settingsRepository by lazy { app.container.settingsRepository }
    private val streamCacheManager by lazy { app.container.streamCacheManager }
    private val syncQueueManager by lazy { app.container.syncQueueManager }
    private val mediaServerApi by lazy { app.container.mediaServerApi }

    private val libraryCallback by lazy {
        PlaybackLibraryCallback(
            ownPackageName = packageName,
            serviceScope = serviceScope,
            playerOrNull = { if (::player.isInitialized) player else null },
            ensureInitialized = { app.container.ensureInitialized() },
            settingsRepository = settingsRepository,
            offlineRepository = offlineRepository,
            onUpdateUserRating = { ratingKey, rating ->
                updatedUserRatings[ratingKey] = rating.takeIf { it > 0f }
                queueItemsDirty = true
            },
            withTranscodeOffset = ::withTranscodeOffset,
            clearTranscodeOffset = ::clearTranscodeOffset,
            replaceAndResume = ::replaceAndResume
        )
    }

    private val networkCallback = object : ConnectivityManager.NetworkCallback() {
        override fun onAvailable(network: Network) {
            val previous = activeNetwork
            val prevTransport = lastNetworkTransport
            val switched = previous != null && previous != network
            val restoredFromOffline = previous == null
            activeNetwork = network
            val caps = runCatching { connectivityManager.getNetworkCapabilities(network) }.getOrNull()
            val newTransport = NetworkTransport.fromNetworkCapabilities(caps)
            val transportChanged = prevTransport != newTransport
            val isValidated = caps?.let {
                it.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
                    it.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
            } ?: false
            val isRetryable = isRetryableCapabilities(caps)
            val regainedInternet = isValidated && !lastNetworkWasValidated
            val regainedRetryable = isRetryable && !lastNetworkWasRetryable
            lastNetworkTransport = newTransport
            lastNetworkWasValidated = isValidated
            lastNetworkWasRetryable = isRetryable
            diagnosticsStore.updateTransport(newTransport)
            val shouldEvict = NetworkHandoffPolicy.shouldEvictConnectionPool(
                networkSwitched = switched,
                prevTransport = prevTransport,
                newTransport = newTransport,
                regainedInternet = regainedInternet,
                regainedRetryable = regainedRetryable
            )
            val shouldRetry = NetworkHandoffPolicy.shouldRetryPendingStream(
                networkSwitched = switched,
                prevTransport = prevTransport,
                newTransport = newTransport,
                regainedInternet = regainedInternet,
                regainedRetryable = regainedRetryable,
                restoredFromOffline = restoredFromOffline,
                isRetryable = isRetryable
            )
            if (switched || (!restoredFromOffline && transportChanged && shouldEvict)) {
                diagnosticsStore.record(
                    DiagnosticTag.NET,
                    "Switch ${prevTransport.label} -> ${newTransport.label}; evictAll"
                )
            } else if (restoredFromOffline || transportChanged) {
                val suffix = if (isValidated) " (validated)" else ""
                diagnosticsStore.record(
                    DiagnosticTag.NET,
                    "Online: ${newTransport.label}$suffix"
                )
            }
            serviceScope.launch {
                if (shouldEvict) {
                    app.container.httpClient.connectionPool.evictAll()
                }
                val hasActiveIntent = withContext(Dispatchers.Main.immediate) {
                    ::player.isInitialized && (player.isPlaying || player.playWhenReady)
                }
                if (hasActiveIntent) {
                    if (switched || isValidated) {
                        opportunisticallyFlushOfflineSync()
                    }
                    maybeScheduleRelayDirectRetest(network, caps)
                }
                withContext(Dispatchers.Main.immediate) {
                    if (!::player.isInitialized) return@withContext
                    updateWakeModeFor(player.currentMediaItem)
                    updateIdleStopSchedule()
                    if (shouldRetry) {
                        retryPendingStreamAfterNetworkSwitch(network, newTransport)
                    }
                }
            }
        }

        override fun onCapabilitiesChanged(network: Network, networkCapabilities: NetworkCapabilities) {
            if (network != activeNetwork) return
            val prevTransport = lastNetworkTransport
            val newTransport = NetworkTransport.fromNetworkCapabilities(networkCapabilities)
            val transportChanged = prevTransport != newTransport
            val prevValidated = lastNetworkWasValidated
            val isValidated = networkCapabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
                networkCapabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
            val isRetryable = isRetryableCapabilities(networkCapabilities)
            val regainedInternet = isValidated && !prevValidated
            val lostValidated = !isValidated && prevValidated
            val regainedRetryable = isRetryable && !lastNetworkWasRetryable
            lastNetworkTransport = newTransport
            lastNetworkWasValidated = isValidated
            lastNetworkWasRetryable = isRetryable
            diagnosticsStore.updateTransport(newTransport)
            val shouldEvict = NetworkHandoffPolicy.shouldEvictConnectionPool(
                networkSwitched = false,
                prevTransport = prevTransport,
                newTransport = newTransport,
                regainedInternet = regainedInternet,
                regainedRetryable = regainedRetryable
            )
            val shouldRetry = NetworkHandoffPolicy.shouldRetryPendingStream(
                networkSwitched = false,
                prevTransport = prevTransport,
                newTransport = newTransport,
                regainedInternet = regainedInternet,
                regainedRetryable = regainedRetryable,
                restoredFromOffline = false,
                isRetryable = isRetryable
            )
            val loggedEvictOnSwitch = transportChanged && shouldEvict
            if (transportChanged) {
                val suffix = if (loggedEvictOnSwitch) "; evictAll" else ""
                diagnosticsStore.record(
                    DiagnosticTag.NET,
                    "Switch ${prevTransport.label} -> ${newTransport.label}$suffix"
                )
            }
            when {
                regainedInternet -> {
                    val suffix = if (loggedEvictOnSwitch) "" else "; evictAll"
                    diagnosticsStore.record(
                        DiagnosticTag.NET,
                        "VALIDATED gained (${newTransport.label})$suffix"
                    )
                }
                lostValidated -> diagnosticsStore.record(
                    DiagnosticTag.NET,
                    "VALIDATED lost (${newTransport.label})"
                )
                regainedRetryable -> {
                    val suffix = if (loggedEvictOnSwitch) "" else "; evictAll"
                    diagnosticsStore.record(
                        DiagnosticTag.NET,
                        "Retryable gained (${newTransport.label})$suffix"
                    )
                }
            }
            serviceScope.launch {
                if (shouldEvict) {
                    app.container.httpClient.connectionPool.evictAll()
                }
                val hasActiveIntent = withContext(Dispatchers.Main.immediate) {
                    ::player.isInitialized && (player.isPlaying || player.playWhenReady)
                }
                if (hasActiveIntent) {
                    if (regainedInternet || (transportChanged && (newTransport == NetworkTransport.WIFI || newTransport == NetworkTransport.BLUETOOTH))) {
                        maybeScheduleRelayDirectRetest(network, networkCapabilities)
                    }
                    if (regainedInternet) {
                        opportunisticallyFlushOfflineSync()
                    }
                }
                withContext(Dispatchers.Main.immediate) {
                    if (!isValidated || transportChanged) {
                        retriedOnNetwork = null
                        retriedOnTransport = null
                    }
                    if (::player.isInitialized) {
                        updateWakeModeFor(player.currentMediaItem)
                        updateIdleStopSchedule()
                        if (shouldRetry) {
                            retryPendingStreamAfterNetworkSwitch(network, newTransport)
                        }
                    }
                }
            }
        }

        override fun onLost(network: Network) {
            if (network != activeNetwork) return
            val prevTransport = lastNetworkTransport
            val replacement = runCatching { connectivityManager.activeNetwork }.getOrNull()
                ?.takeIf { it != network }
            activeNetwork = replacement
            val caps = replacement?.let {
                runCatching { connectivityManager.getNetworkCapabilities(it) }.getOrNull()
            }
            val newTransport = NetworkTransport.fromNetworkCapabilities(caps)
            lastNetworkTransport = newTransport
            lastNetworkWasValidated = caps?.let {
                it.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
                    it.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
            } ?: false
            lastNetworkWasRetryable = isRetryableCapabilities(caps)
            diagnosticsStore.updateTransport(newTransport)
            diagnosticsStore.record(
                DiagnosticTag.NET,
                "Lost ${prevTransport.label} -> ${newTransport.label}"
            )
            serviceScope.launch(Dispatchers.Main.immediate) {
                retriedOnNetwork = null
                retriedOnTransport = null
                if (::player.isInitialized) {
                    updateWakeModeFor(player.currentMediaItem)
                    updateIdleStopSchedule()
                }
            }
        }
    }

    @OptIn(UnstableApi::class)
    override fun onCreate() {
        super.onCreate()

        connectivityManager = getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        activeNetwork = connectivityManager.activeNetwork
        lastNetworkTransport = app.container.refreshDiagnosticsTransport()
        lastNetworkWasValidated = hasValidatedInternet()
        lastNetworkWasRetryable = hasRetryableNetwork()

        val loadErrorPolicy = object : DefaultLoadErrorHandlingPolicy(MIN_LOADABLE_RETRY_COUNT) {
            override fun getRetryDelayMsFor(loadErrorInfo: LoadErrorHandlingPolicy.LoadErrorInfo): Long {
                val requestUri = loadErrorInfo.loadEventInfo.dataSpec.uri.toString()
                val resolvedUri = loadErrorInfo.loadEventInfo.uri.toString()
                if (!NetworkRetryBackoff.shouldRetryLoadError(
                        cause = loadErrorInfo.exception,
                        requestUri = requestUri,
                        resolvedUri = resolvedUri,
                        isCellularOnly = isCellularOnly()
                    )
                ) {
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

        player.addAudioOffloadListener(object : ExoPlayer.AudioOffloadListener {
            override fun onSleepingForOffloadChanged(sleepingForOffload: Boolean) {
                lastSleepingForOffload = sleepingForOffload
                publishAudioOffloadRuntimeState(logTransition = true)
            }

            override fun onOffloadedPlayback(offloadedPlayback: Boolean) {
                lastOffloadedPlayback = offloadedPlayback
                publishAudioOffloadRuntimeState(logTransition = true)
            }
        })

        player.addAnalyticsListener(object : AnalyticsListener {
            override fun onAudioInputFormatChanged(
                eventTime: AnalyticsListener.EventTime,
                format: Format,
                decoderReuseEvaluation: DecoderReuseEvaluation?
            ) {
                lastDecodedFormat = format
                publishActiveStreamTelemetry(logEvent = true)
            }
        })

        // Hardware audio offload preference is applied reactively from DataStore below (default
        // enabled) so toggling it in Settings takes effect immediately without restarting the app.
        // In Media3 1.11.2, offload scheduling is enabled automatically when audio offload is
        // enabled and only audio renderers are active. DefaultAudioSink routes player.volume
        // directly to AudioOutput.setVolume(), preserving LoudnessLeveling.
        // Builder starts with C.WAKE_MODE_NONE; updateWakeModeFor() enables C.WAKE_MODE_NETWORK
        // strictly while actively streaming/buffering remote HTTP(S) tracks, C.WAKE_MODE_LOCAL for
        // active offline file:// playback, and drops back to C.WAKE_MODE_NONE when paused/idle/ended.

        serviceScope.launch {
            settingsRepository.settingsFlow
                .map { it.audioOffloadEnabled }
                .distinctUntilChanged()
                .collect { enabled ->
                    audioOffloadSettingEnabled = enabled
                    if (!enabled) {
                        lastOffloadedPlayback = null
                        lastSleepingForOffload = false
                    }
                    withContext(Dispatchers.Main.immediate) {
                        applyAudioOffloadPreferences(enabled)
                    }
                    publishAudioOffloadRuntimeState(logTransition = true)
                }
        }

        serviceScope.launch {
            settingsRepository.settingsFlow
                .map { settings ->
                    val activeConnections = if (settings.activeServerId.isNotBlank()) {
                        settings.savedServers
                            .firstOrNull { it.clientIdentifier == settings.activeServerId }
                            ?.connections
                            .orEmpty()
                    } else {
                        emptyList()
                    }
                    settings.activeBaseUrl to activeConnections
                }
                .distinctUntilChanged()
                .collect { (rawBaseUrl, connections) ->
                    activeServerConnections = connections
                    val normalized = MediaUrlBuilder.normalizeBaseUrl(rawBaseUrl)
                    activeBaseUrl = normalized
                    if (normalized.isBlank()) {
                        lastObservedBaseUrl = null
                        return@collect
                    }
                    val prevOrigin = lastObservedBaseUrl
                    lastObservedBaseUrl = normalized
                    if (!prevOrigin.isNullOrBlank() && !MediaUrlBuilder.sameOrigin(prevOrigin, normalized)) {
                        val wasRelay = ConnectionHealth.isRelayOrigin(prevOrigin, connections)
                        val isNowRelay = ConnectionHealth.isRelayOrigin(normalized, connections)
                        val label = if (wasRelay && !isNowRelay) "Direct upgrade" else "Origin"
                        diagnosticsStore.recordUrlChange(label, prevOrigin, normalized)
                    }
                    withContext(Dispatchers.Main.immediate) {
                        if (!::player.isInitialized || player.mediaItemCount == 0) return@withContext
                        // Keep currentMediaItemIndex playing untouched during background/manual
                        // origin switches so playback never stutters or resets to 0:00.
                        rebaseAllRemoteItems(
                            newBaseUrl = normalized,
                            excludeIndex = player.currentMediaItemIndex
                        )
                    }
                }
        }

        serviceScope.launch {
            settingsRepository.settingsFlow
                .map { it.streamQuality to it.clientIdentifier }
                .distinctUntilChanged()
                .collectLatest { (quality, clientId) ->
                    activeClientIdentifier = clientId
                    val prevQuality = lastObservedStreamQuality
                    lastObservedStreamQuality = quality
                    if (prevQuality == null || prevQuality == quality) return@collectLatest
                    rebuildQueueForStreamQuality(previousQuality = prevQuality, targetQuality = quality)
                }
        }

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
                    broadcastClearPlaybackError()
                    scheduleLookaheadPreCacheIfReady()
                    startOnlineTimelineReporting()
                    scheduleScrobbleThresholdCheck()
                    reportCurrentTimelineState("playing")
                } else {
                    cancelLookaheadPreCache()
                    stopOnlineTimelineReporting()
                    cancelScrobbleThresholdCheck()
                    if (!player.playWhenReady) {
                        cancelNetworkRetryJob()
                        synchronized(relayRetestLock) {
                            relayRetestJob?.cancel()
                            relayRetestJob = null
                        }
                    }
                    if (player.playbackState == Player.STATE_READY) {
                        reportCurrentTimelineState("paused")
                    }
                    persistActiveQueueSnapshot(immediate = true)
                    flushDataUsageAsync()
                }
                pushComplicationSnapshot()
                updateWakeModeFor(player.currentMediaItem)
                updateIdleStopSchedule()
            }

            override fun onPlaybackSuppressionReasonChanged(playbackSuppressionReason: Int) {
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
                        if (!appendedOnly && updatedUserRatings.isNotEmpty()) {
                            updatedUserRatings.keys.retainAll(currentIds.toSet())
                        }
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
                    clearActiveStreamTelemetry()
                }
            }

            override fun onTracksChanged(tracks: Tracks) {
                val selectedAudio = extractSelectedAudioFormat(tracks)
                if (selectedAudio != null && lastDecodedFormat == null) {
                    lastDecodedFormat = selectedAudio
                    publishActiveStreamTelemetry(logEvent = true)
                }
            }

            override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
                diagnosticsStore.record(
                    DiagnosticTag.FOCUS,
                    formatPlayWhenReadyEvent(playWhenReady, reason)
                )
                if (!playWhenReady) {
                    cancelNetworkRetryJob()
                    synchronized(relayRetestLock) {
                        relayRetestJob?.cancel()
                        relayRetestJob = null
                    }
                }
                pushComplicationSnapshot()
                updateWakeModeFor(player.currentMediaItem)
                updateIdleStopSchedule()
            }

            override fun onMediaMetadataChanged(mediaMetadata: MediaMetadata) {
                pushComplicationSnapshot()
            }

            override fun onPlaybackStateChanged(playbackState: Int) {
                val previousState = lastPlaybackState
                lastPlaybackState = playbackState
                if (playbackState == Player.STATE_BUFFERING && previousState != Player.STATE_BUFFERING) {
                    bufferingStartedElapsedMs = SystemClock.elapsedRealtime()
                } else if (playbackState != Player.STATE_BUFFERING && bufferingStartedElapsedMs > 0L) {
                    val stallMs = SystemClock.elapsedRealtime() - bufferingStartedElapsedMs
                    bufferingStartedElapsedMs = 0L
                    if (stallMs > BUFFER_STALL_LOG_THRESHOLD_MS) {
                        diagnosticsStore.record(DiagnosticTag.BUF, "Buffering stall ${stallMs}ms")
                    }
                }
                if (playbackState == Player.STATE_READY && player.isPlaying) {
                    clearPendingNetworkRetry()
                    broadcastClearPlaybackError()
                    scheduleLookaheadPreCacheIfReady()
                    scheduleScrobbleThresholdCheck()
                } else if (playbackState == Player.STATE_IDLE || playbackState == Player.STATE_ENDED) {
                    cancelLookaheadPreCache()
                    stopOnlineTimelineReporting()
                    cancelScrobbleThresholdCheck()
                    flushDataUsageAsync()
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
                        if (player.playWhenReady &&
                            player.repeatMode != Player.REPEAT_MODE_ONE &&
                            player.hasNextMediaItem() &&
                            player.nextMediaItemIndex != player.currentMediaItemIndex
                        ) {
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
                if (reason == Player.MEDIA_ITEM_TRANSITION_REASON_REPEAT && mediaItem != null) {
                    val cleared = clearTranscodeOffset(mediaItem)
                    if (cleared !== mediaItem) {
                        val idx = player.currentMediaItemIndex
                        val wasPlaying = player.playWhenReady
                        player.replaceMediaItem(idx, cleared)
                        player.seekTo(idx, 0L)
                        player.prepare()
                        if (wasPlaying) player.play() else player.pause()
                    }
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
                val rebuilding = isRebuildingQuality
                if (!rebuilding) {
                    scrobbledMediaKey = null
                    cancelScrobbleThresholdCheck()
                }
                lastDecodedFormat = null
                synchronized(trackTelemetryLock) {
                    lastLoggedTrackSignature = null
                }
                activeTrackTelemetryJob?.cancel()
                activeTrackTelemetryJob = null
                if (mediaItem == null) {
                    clearActiveStreamTelemetry()
                } else {
                    publishActiveStreamTelemetry(logEvent = false)
                }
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
                if (reason != Player.MEDIA_ITEM_TRANSITION_REASON_PLAYLIST_CHANGED) {
                    flushDataUsageAsync()
                }
                if (mediaItem != null && !rebuilding) {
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
                        try {
                            offlineRepository.recordRecentPlayed(recentTrack)
                        } catch (cancelled: CancellationException) {
                            throw cancelled
                        } catch (_: Exception) {
                            // Non-critical history write.
                        }
                        WristTunesSurfaceUpdater.requestTileUpdate(this@PlaybackService)
                    }
                }
            }

            override fun onPlayerError(error: PlaybackException) {
                val current = player.currentMediaItem ?: return
                val extras = current.mediaMetadata.extras
                val currentUri = current.localConfiguration?.uri?.toString().orEmpty()
                val isLocal = StreamCacheKeys.isLocalScheme(current.localConfiguration?.uri?.scheme)
                val causes = generateSequence<Throwable>(error.cause) { it.cause }.toList()
                val failedDataSpecUri = causes
                    .filterIsInstance<HttpDataSource.HttpDataSourceException>()
                    .firstOrNull()
                    ?.dataSpec
                    ?.uri
                    ?.toString()
                if (PlaybackErrorStaleGuard.isStaleError(
                        currentMediaId = current.mediaId,
                        currentMediaUri = currentUri,
                        failedDataSpecUri = failedDataSpecUri,
                        causes = causes,
                        samePlayerErrorReference = (player.playerError === error)
                    )
                ) {
                    return
                }
                val httpStatus = PlaybackErrorDiagnostics.extractHttpStatusCode(causes)
                val causeSummary = PlaybackErrorDiagnostics.summarizeCauseChain(error)
                val logHost = PlaybackErrorDiagnostics.safeHostForLog(currentUri)

                if (isLocal || currentUri.isBlank()) {
                    recordDiagError(PlaybackRecoveryBranch.TERMINAL, httpStatus, error.errorCodeName)
                    Log.e(
                        TAG,
                        PlaybackErrorDiagnostics.formatDiagnosticLog(
                            errorCodeName = error.errorCodeName,
                            httpStatus = httpStatus,
                            host = logHost,
                            causeSummary = causeSummary,
                            branch = PlaybackRecoveryBranch.TERMINAL,
                            detail = if (isLocal) "local_file_error" else "blank_uri"
                        )
                    )
                    broadcastTerminalPlaybackError(
                        PlaybackErrorDiagnostics.formatUserErrorMessage(
                            errorCode = error.errorCode,
                            causes = causes,
                            isLocal = isLocal,
                            isOfflineNoNetwork = false
                        )
                    )
                    updateWakeModeFor(current)
                    updateIdleStopSchedule()
                    return
                }

                // If a Plex live-transcode stream errors near EOF, advance cleanly instead of
                // triggering a wasteful transcode/direct fallback on the last few seconds.
                val currentPosMs = currentEffectivePositionMs(player)
                val metaDurationMs = extras?.getLong(EXTRA_DURATION_MS, 0L) ?: 0L
                val streamOffsetMs = extras?.getLong(EXTRA_STREAM_OFFSET_MS, 0L) ?: 0L
                if (PlaybackServiceHelpers.isNearEndOfTrack(currentPosMs, player.duration, metaDurationMs, streamOffsetMs)) {
                    recordDiagError(PlaybackRecoveryBranch.NEAR_EOF_ADVANCE, httpStatus, error.errorCodeName)
                    Log.w(
                        TAG,
                        PlaybackErrorDiagnostics.formatDiagnosticLog(
                            errorCodeName = error.errorCodeName,
                            httpStatus = httpStatus,
                            host = logHost,
                            causeSummary = causeSummary,
                            branch = PlaybackRecoveryBranch.NEAR_EOF_ADVANCE
                        )
                    )
                    maybeRecordScrobbleForCurrent(ended = true)
                    when (
                        PlaybackServiceHelpers.resolveNearEofAction(
                            sleepTimerExpiredAtBoundary = app.container.sleepTimerController.onTrackBoundary(),
                            repeatMode = player.repeatMode,
                            hasNextItem = player.hasNextMediaItem(),
                            nextItemIndex = player.nextMediaItemIndex,
                            currentItemIndex = player.currentMediaItemIndex
                        )
                    ) {
                        NearEofAction.SLEEP_STOP -> {
                            player.pause()
                            pushComplicationSnapshot()
                            updateWakeModeFor(current)
                            updateIdleStopSchedule()
                        }
                        NearEofAction.REPEAT_CURRENT -> {
                            val idx = player.currentMediaItemIndex
                            val cleared = clearTranscodeOffset(current)
                            replaceAndResume(idx, 0L, cleared)
                        }
                        NearEofAction.ADVANCE_NEXT -> {
                            player.seekToNextMediaItem()
                            player.prepare()
                            player.play()
                        }
                        NearEofAction.STOP_END -> {
                            reportCurrentTimelineState("stopped")
                            pushComplicationSnapshot()
                            updateWakeModeFor(current)
                            updateIdleStopSchedule()
                        }
                    }
                    return
                }

                if (isPlaybackFailoverEligible(error)) {
                    val currentBaseUrl = extractOriginUrl(currentUri)
                    val trackedRetryable = activeNetwork?.let { net ->
                        runCatching { connectivityManager.getNetworkCapabilities(net) }.getOrNull()
                    }?.let(::isRetryableCapabilities) ?: false
                    val liveRetryable = hasRetryableNetwork()
                    val onlineDecision = OfflineErrorDecisionPolicy.decide(
                        hasActiveNetwork = (activeNetwork != null || connectivityManager.activeNetwork != null),
                        hasValidatedInternet = hasValidatedInternet(),
                        hasRetryableNetwork = trackedRetryable,
                        hasLivePlatformRetryableNetwork = liveRetryable
                    )
                    val retryableNetwork = onlineDecision == NetworkErrorAction.RETRY_ONLINE
                    val userMessage = PlaybackErrorDiagnostics.formatUserErrorMessage(
                        errorCode = error.errorCode,
                        causes = causes,
                        isLocal = false,
                        isOfflineNoNetwork = !retryableNetwork
                    )
                    pendingNetworkRetryErrorMessage = userMessage

                    if (!retryableNetwork) {
                        recordDiagError(PlaybackRecoveryBranch.TERMINAL, httpStatus, error.errorCodeName)
                        Log.e(
                            TAG,
                            PlaybackErrorDiagnostics.formatDiagnosticLog(
                                errorCodeName = error.errorCodeName,
                                httpStatus = httpStatus,
                                host = logHost,
                                causeSummary = causeSummary,
                                branch = PlaybackRecoveryBranch.TERMINAL,
                                detail = "offline_no_retryable_network"
                            )
                        )
                        broadcastTerminalPlaybackError(userMessage)
                        scheduleNetworkRetry(current.mediaId, currentPosMs, emitTerminalWhenExhausted = false)
                        updateWakeModeFor(current)
                        updateIdleStopSchedule()
                        return
                    }

                    if (!currentBaseUrl.isNullOrBlank()) {
                        val failedIndex = player.currentMediaItemIndex
                        val failedMediaId = current.mediaId
                        val failedUri = currentUri
                        val failedPositionMs = currentPosMs
                        val isRelay = ConnectionHealth.isRelayOrigin(currentBaseUrl, activeServerConnections)
                        val isUnreachableLanOnCellular =
                            isCellularOnly() && ConnectionHealth.isPrivateOrLinkLocalLanUrl(currentBaseUrl)

                        if (directRetryMediaId != failedMediaId ||
                            directRetryOrigin == null ||
                            !MediaUrlBuilder.sameOrigin(directRetryOrigin.orEmpty(), currentBaseUrl)
                        ) {
                            directRetryMediaId = failedMediaId
                            directRetryOrigin = currentBaseUrl
                            directRetryAttempts = 0
                        }

                        val directDelayMs = DirectRetryPolicy.nextDirectRetryDelayMs(
                            isDirectNonRelay = !isRelay,
                            isUnreachableLanOnCellular = isUnreachableLanOnCellular,
                            hasRetryableNetwork = retryableNetwork,
                            directRetriesUsed = directRetryAttempts
                        )
                        if (directDelayMs != null) {
                            val nextAttempt = directRetryAttempts + 1
                            directRetryAttempts = nextAttempt
                            val isTranscode = MediaUrlBuilder.isUniversalTranscodeUrl(currentUri)
                            val branch = if (isTranscode) {
                                PlaybackRecoveryBranch.DIRECT_OFFSET_RETRY
                            } else {
                                PlaybackRecoveryBranch.DIRECT_RETRY
                            }
                            recordDiagError(branch, httpStatus, error.errorCodeName)
                            Log.w(
                                TAG,
                                PlaybackErrorDiagnostics.formatDiagnosticLog(
                                    errorCodeName = error.errorCodeName,
                                    httpStatus = httpStatus,
                                    host = logHost,
                                    causeSummary = causeSummary,
                                    branch = branch,
                                    detail = "attempt=$nextAttempt/${DirectRetryPolicy.MAX_DIRECT_RETRIES} delayMs=$directDelayMs"
                                )
                            )
                            directRetryJob?.cancel()
                            directRetryJob = serviceScope.launch {
                                delay(directDelayMs)
                                withContext(Dispatchers.Main.immediate) {
                                    directRetryJob = null
                                    if (!::player.isInitialized || !player.playWhenReady) return@withContext
                                    val active = player.currentMediaItem ?: return@withContext
                                    val activeUri = active.localConfiguration?.uri?.toString().orEmpty()
                                    if (player.currentMediaItemIndex != failedIndex ||
                                        active.mediaId != failedMediaId ||
                                        activeUri != failedUri ||
                                        StreamCacheKeys.isLocalScheme(active.localConfiguration?.uri?.scheme) ||
                                        player.playerError == null
                                    ) {
                                        return@withContext
                                    }
                                    if (!hasRetryableNetwork()) {
                                        // Hand off to pending network recovery so returning Wi-Fi/BT resumes automatically.
                                        scheduleNetworkRetry(failedMediaId, failedPositionMs, emitTerminalWhenExhausted = false)
                                        return@withContext
                                    }
                                    replaceAndResumeWithOffsetAwareness(failedIndex, failedPositionMs, active)
                                }
                            }
                            return
                        }

                        recordDiagError(PlaybackRecoveryBranch.FAILOVER, httpStatus, error.errorCodeName)
                        Log.w(
                            TAG,
                            PlaybackErrorDiagnostics.formatDiagnosticLog(
                                errorCodeName = error.errorCodeName,
                                httpStatus = httpStatus,
                                host = logHost,
                                causeSummary = causeSummary,
                                branch = PlaybackRecoveryBranch.FAILOVER,
                                detail = "directRetriesUsed=$directRetryAttempts isRelay=$isRelay lanOnCellular=$isUnreachableLanOnCellular"
                            )
                        )
                        val currentNetwork = activeNetwork
                        val triedUrls = if (currentNetwork != null && lastFailoverNetwork == currentNetwork) {
                            ArrayList(extras?.getStringArrayList(EXTRA_TRIED_BASE_URLS).orEmpty())
                        } else {
                            lastFailoverNetwork = currentNetwork
                            ArrayList()
                        }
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
                                val activeUri = active.localConfiguration?.uri?.toString().orEmpty()
                                if (player.currentMediaItemIndex != failedIndex ||
                                    active.mediaId != failedMediaId ||
                                    activeUri != failedUri
                                ) {
                                    return@withContext
                                }
                                if (alternateBaseUrl != null) {
                                    val updatedItem = rebaseMediaItem(
                                        item = active,
                                        newBaseUrl = alternateBaseUrl,
                                        triedUrls = triedUrls
                                    )
                                    if (updatedItem != null) {
                                        diagnosticsStore.recordUrlChange("Failover", currentBaseUrl, alternateBaseUrl)
                                        rebaseAllRemoteItems(
                                            newBaseUrl = alternateBaseUrl,
                                            excludeIndex = failedIndex
                                        )
                                        clearPendingNetworkRetry()
                                        replaceAndResumeWithOffsetAwareness(failedIndex, failedPositionMs, updatedItem)
                                        return@withContext
                                    }
                                }
                                // Do NOT poison an Opus track by downgrading to DIRECT MP3 on a
                                // transient network/IO drop; wait for bounded retry/network recovery.
                                val nextWaitMs = NetworkRetryBackoff.delayForAttemptMs(networkRetryAttempt)
                                val waitBranch = if (nextWaitMs != null) {
                                    PlaybackRecoveryBranch.NETWORK_WAIT
                                } else {
                                    PlaybackRecoveryBranch.TERMINAL
                                }
                                recordDiagError(waitBranch, httpStatus, error.errorCodeName)
                                Log.w(
                                    TAG,
                                    PlaybackErrorDiagnostics.formatDiagnosticLog(
                                        errorCodeName = error.errorCodeName,
                                        httpStatus = httpStatus,
                                        host = logHost,
                                        causeSummary = causeSummary,
                                        branch = waitBranch,
                                        detail = "no_alternate_endpoint retryAttempt=$networkRetryAttempt"
                                    )
                                )
                                scheduleNetworkRetry(active.mediaId, failedPositionMs)
                            }
                        }
                        return
                    }
                    recordDiagError(PlaybackRecoveryBranch.NETWORK_WAIT, httpStatus, error.errorCodeName)
                    Log.w(
                        TAG,
                        PlaybackErrorDiagnostics.formatDiagnosticLog(
                            errorCodeName = error.errorCodeName,
                            httpStatus = httpStatus,
                            host = logHost,
                            causeSummary = causeSummary,
                            branch = PlaybackRecoveryBranch.NETWORK_WAIT,
                            detail = "missing_origin_url"
                        )
                    )
                    scheduleNetworkRetry(current.mediaId, currentPosMs)
                    return
                }

                // Recover once from expired Plex transcode sessions (HTTP 404/410) with a fresh
                // session UUID before downgrading away from Opus.
                if (tryRefreshExpiredTranscodeSession(current, extras, error, player.currentMediaItemIndex, currentPosMs)) {
                    recordDiagError(PlaybackRecoveryBranch.TRANSCODE_SESSION_REFRESH, httpStatus, error.errorCodeName)
                    Log.w(
                        TAG,
                        PlaybackErrorDiagnostics.formatDiagnosticLog(
                            errorCodeName = error.errorCodeName,
                            httpStatus = httpStatus,
                            host = logHost,
                            causeSummary = causeSummary,
                            branch = PlaybackRecoveryBranch.TRANSCODE_SESSION_REFRESH
                        )
                    )
                    return
                }

                // Never cascade MP3/direct fallbacks on rejected credentials (HTTP 401/403).
                if (PlaybackServiceHelpers.isAuthFailureError(causes)) {
                    recordDiagError(PlaybackRecoveryBranch.TERMINAL, httpStatus, error.errorCodeName)
                    Log.e(
                        TAG,
                        PlaybackErrorDiagnostics.formatDiagnosticLog(
                            errorCodeName = error.errorCodeName,
                            httpStatus = httpStatus,
                            host = logHost,
                            causeSummary = causeSummary,
                            branch = PlaybackRecoveryBranch.TERMINAL,
                            detail = "auth_failure"
                        )
                    )
                    broadcastTerminalPlaybackError(
                        PlaybackErrorDiagnostics.formatUserErrorMessage(
                            errorCode = error.errorCode,
                            causes = causes,
                            isLocal = false,
                            isOfflineNoNetwork = false
                        )
                    )
                    updateWakeModeFor(current)
                    updateIdleStopSchedule()
                    return
                }

                val fallbackIndex = player.currentMediaItemIndex
                val fallbackPositionMs = currentPosMs
                if (tryPlaybackFallback(current, extras, fallbackIndex, fallbackPositionMs)) {
                    recordDiagError(PlaybackRecoveryBranch.CODEC_FALLBACK, httpStatus, error.errorCodeName)
                    Log.w(
                        TAG,
                        PlaybackErrorDiagnostics.formatDiagnosticLog(
                            errorCodeName = error.errorCodeName,
                            httpStatus = httpStatus,
                            host = logHost,
                            causeSummary = causeSummary,
                            branch = PlaybackRecoveryBranch.CODEC_FALLBACK
                        )
                    )
                    return
                }

                val terminalMessage = PlaybackErrorDiagnostics.formatUserErrorMessage(
                    errorCode = error.errorCode,
                    causes = causes,
                    isLocal = false,
                    isOfflineNoNetwork = !hasRetryableNetwork()
                )
                recordDiagError(PlaybackRecoveryBranch.TERMINAL, httpStatus, error.errorCodeName)
                Log.e(
                    TAG,
                    PlaybackErrorDiagnostics.formatDiagnosticLog(
                        errorCodeName = error.errorCodeName,
                        httpStatus = httpStatus,
                        host = logHost,
                        causeSummary = causeSummary,
                        branch = PlaybackRecoveryBranch.TERMINAL,
                        detail = "fallbacks_exhausted"
                    )
                )
                broadcastTerminalPlaybackError(terminalMessage)
                updateWakeModeFor(current)
                updateIdleStopSchedule()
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

        val artworkDataSourceFactory: DataSource.Factory = DefaultDataSource.Factory(
            this,
            OkHttpDataSource.Factory(app.container.httpClient)
        )
        val bitmapLoader = CacheBitmapLoader(
            DataSourceBitmapLoader.Builder(this)
                .setDataSourceFactory(artworkDataSourceFactory)
                .build()
        )

        mediaLibrarySession = MediaLibrarySession.Builder(this, player, libraryCallback)
            .setSessionActivity(sessionActivity)
            .setBitmapLoader(bitmapLoader)
            .build()

        // Ensure passive service binds (e.g. app open with nothing playing) still stop cleanly.
        updateIdleStopSchedule()
    }

    @OptIn(UnstableApi::class)
    private fun applyAudioOffloadPreferences(enabled: Boolean) {
        if (!::player.isInitialized) return
        val mode = if (enabled) {
            TrackSelectionParameters.AudioOffloadPreferences.AUDIO_OFFLOAD_MODE_ENABLED
        } else {
            TrackSelectionParameters.AudioOffloadPreferences.AUDIO_OFFLOAD_MODE_DISABLED
        }
        val audioOffloadPreferences = TrackSelectionParameters.AudioOffloadPreferences.Builder()
            .setAudioOffloadMode(mode)
            .setIsGaplessSupportRequired(false)
            .setIsSpeedChangeSupportRequired(false)
            .build()
        player.trackSelectionParameters = player.trackSelectionParameters
            .buildUpon()
            .setAudioOffloadPreferences(audioOffloadPreferences)
            .build()
    }

    @OptIn(UnstableApi::class)
    private fun broadcastTerminalPlaybackError(userMessage: String) {
        if (userMessage.isBlank()) return
        val session = mediaLibrarySession ?: return
        session.broadcastCustomCommand(
            SessionCommand(ACTION_TERMINAL_PLAYBACK_ERROR, Bundle.EMPTY),
            Bundle().apply { putString(EXTRA_ERROR_MESSAGE, userMessage) }
        )
    }

    @OptIn(UnstableApi::class)
    private fun broadcastClearPlaybackError() {
        val session = mediaLibrarySession ?: return
        session.broadcastCustomCommand(
            SessionCommand(ACTION_CLEAR_PLAYBACK_ERROR, Bundle.EMPTY),
            Bundle.EMPTY
        )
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
        val currentStream = uri.toString()
        val extras = item.mediaMetadata.extras
        val currentTranscodeFallback = extras?.getString(EXTRA_TRANSCODE_FALLBACK_URL)
        val currentDirectFallback = extras?.getString(EXTRA_DIRECT_FALLBACK_URL)
        val currentArtwork = extras?.getString(EXTRA_ARTWORK_URL)

        var anyChanged = triedUrls != null
        val rebasedStream = if (!MediaUrlBuilder.sameOrigin(currentStream, newBaseUrl)) {
            MediaUrlBuilder.rebaseUrl(currentStream, newBaseUrl)?.also { anyChanged = true } ?: return null
        } else {
            currentStream
        }
        val rebasedTranscodeFallback = currentTranscodeFallback?.let { fb ->
            if (!MediaUrlBuilder.sameOrigin(fb, newBaseUrl)) {
                MediaUrlBuilder.rebaseUrl(fb, newBaseUrl)?.also { anyChanged = true } ?: fb
            } else {
                fb
            }
        }
        val rebasedDirectFallback = currentDirectFallback?.let { fb ->
            if (!MediaUrlBuilder.sameOrigin(fb, newBaseUrl)) {
                MediaUrlBuilder.rebaseUrl(fb, newBaseUrl)?.also { anyChanged = true } ?: fb
            } else {
                fb
            }
        }
        val rebasedArtwork = currentArtwork?.let { art ->
            if (MediaUrlBuilder.sameOrigin(art, currentStream) && !MediaUrlBuilder.sameOrigin(art, newBaseUrl)) {
                MediaUrlBuilder.rebaseUrl(art, newBaseUrl)?.also { anyChanged = true } ?: art
            } else {
                art
            }
        }
        if (!anyChanged) return null

        val nextExtras = (extras?.let { Bundle(it) } ?: Bundle()).apply {
            if (triedUrls != null) {
                putStringArrayList(EXTRA_TRIED_BASE_URLS, triedUrls)
            }
            if (rebasedTranscodeFallback != null) {
                putString(EXTRA_TRANSCODE_FALLBACK_URL, rebasedTranscodeFallback)
            }
            if (rebasedDirectFallback != null) {
                putString(EXTRA_DIRECT_FALLBACK_URL, rebasedDirectFallback)
            }
            if (rebasedArtwork != null) {
                putString(EXTRA_ARTWORK_URL, rebasedArtwork)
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

    private fun rebaseAllRemoteItems(newBaseUrl: String, excludeIndex: Int) {
        val count = player.mediaItemCount
        if (count <= 0) return
        val batches = QueueRebasePlanner.planReplacements(
            itemCount = count,
            excludeIndex = excludeIndex
        ) { index ->
            rebaseMediaItem(player.getMediaItemAt(index), newBaseUrl)
        }
        for (batch in batches) {
            player.replaceMediaItems(batch.fromIndex, batch.toIndexExclusive, batch.items)
        }
    }

    private fun scheduleNetworkRetry(
        mediaId: String,
        positionMs: Long,
        emitTerminalWhenExhausted: Boolean = true
    ) {
        if (pendingNetworkRetryMediaId != mediaId) {
            networkRetryAttempt = 0
        }
        pendingNetworkRetryMediaId = mediaId
        pendingNetworkRetryPositionMs = positionMs.coerceAtLeast(0L)
        // Avoid spinning doomed retry timers when truly offline (no active usable transport);
        // ConnectivityManager callbacks resume the pending stream once a network returns or validates.
        if (!hasRetryableNetwork()) {
            cancelNetworkRetryJob()
            return
        }
        val delayMs = NetworkRetryBackoff.delayForAttemptMs(networkRetryAttempt)
        if (delayMs == null) {
            if (emitTerminalWhenExhausted) {
                broadcastTerminalPlaybackError(pendingNetworkRetryErrorMessage)
            }
            return
        }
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
                    !hasRetryableNetwork()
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
        directRetryJob?.cancel()
        directRetryJob = null
    }

    private fun clearPendingNetworkRetry() {
        cancelNetworkRetryJob()
        pendingNetworkRetryMediaId = null
        pendingNetworkRetryPositionMs = 0L
        pendingNetworkRetryErrorMessage = "Connection lost — couldn't resume stream"
        networkRetryAttempt = 0
        directRetryMediaId = null
        directRetryOrigin = null
        directRetryAttempts = 0
        retriedOnNetwork = null
        retriedOnTransport = null
        lastFailoverNetwork = null
    }

    private fun retryPendingStreamAfterNetworkSwitch(newNetwork: Network, newTransport: NetworkTransport) {
        val targetMediaId = pendingNetworkRetryMediaId ?: return
        val current = player.currentMediaItem ?: return
        val currentError = player.playerError ?: return
        if (current.mediaId != targetMediaId ||
            StreamCacheKeys.isLocalScheme(current.localConfiguration?.uri?.scheme) ||
            !isPlaybackFailoverEligible(currentError) ||
            (retriedOnNetwork == newNetwork && retriedOnTransport == newTransport)
        ) {
            return
        }
        cancelNetworkRetryJob()
        retriedOnNetwork = newNetwork
        retriedOnTransport = newTransport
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

    private fun publishAudioOffloadRuntimeState(logTransition: Boolean) {
        val state = AudioOffloadRuntimeState.resolve(
            settingEnabled = audioOffloadSettingEnabled,
            offloadedPlayback = lastOffloadedPlayback,
            sleepingForOffload = lastSleepingForOffload
        )
        diagnosticsStore.updateAudioOffloadState(state, logTransition = logTransition)
    }

    private fun flushDataUsageAsync() {
        app.container.appScope.launch {
            try {
                dataUsageTracker.flush(force = true)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                // Next boundary flush retries accumulated deltas.
            }
        }
    }

    private suspend fun rebuildQueueForStreamQuality(
        previousQuality: StreamQuality,
        targetQuality: StreamQuality
    ) {
        qualityRebuildMutex.withLock {
            // Abort immediately if a newer quality choice superseded this rebuild.
            val latestQuality = settingsRepository.settingsFlow.first().streamQuality
            if (latestQuality != targetQuality) return@withLock
            val baseUrl = activeBaseUrl
            val clientId = activeClientIdentifier
            val rebuiltCount = withContext(Dispatchers.Main.immediate) {
                if (!::player.isInitialized || player.mediaItemCount == 0) {
                    return@withContext -1
                }
                if (baseUrl.isBlank()) {
                    return@withContext -2
                }
                val itemCount = player.mediaItemCount
                val currentIndex = player.currentMediaItemIndex.coerceIn(0, itemCount - 1)
                val wasPlaying = player.playWhenReady
                val effectivePosMs = currentEffectivePositionMs(player)
                val savedScrobbledKey = scrobbledMediaKey

                cancelPendingNetworkRetry()
                failoverJob?.cancel()
                failoverJob = null
                failoverMediaId = null
                preCacheController.cancel()

                var touched = 0
                isRebuildingQuality = true
                try {
                    val batches = QueueRebasePlanner.planReplacements(
                        itemCount = itemCount,
                        excludeIndex = currentIndex
                    ) { index ->
                        val item = player.getMediaItemAt(index)
                        buildRebuiltRemoteMediaItem(
                            item = item,
                            baseUrl = baseUrl,
                            newQuality = targetQuality,
                            clientIdentifier = clientId,
                            isActiveItem = false,
                            effectivePositionMs = 0L
                        )?.first
                    }
                    for (batch in batches) {
                        player.replaceMediaItems(batch.fromIndex, batch.toIndexExclusive, batch.items)
                        touched += batch.items.size
                    }

                    val activeItem = player.getMediaItemAt(currentIndex)
                    val activeRebuilt = buildRebuiltRemoteMediaItem(
                        item = activeItem,
                        baseUrl = baseUrl,
                        newQuality = targetQuality,
                        clientIdentifier = clientId,
                        isActiveItem = true,
                        effectivePositionMs = effectivePosMs
                    )
                    if (activeRebuilt != null) {
                        val (updatedItem, seekMs) = activeRebuilt
                        lastDecodedFormat = null
                        synchronized(trackTelemetryLock) {
                            lastLoggedTrackSignature = null
                        }
                        player.replaceMediaItem(currentIndex, updatedItem)
                        player.seekTo(currentIndex, seekMs)
                        player.prepare()
                        if (wasPlaying) player.play() else player.pause()
                        touched++
                    }
                } finally {
                    scrobbledMediaKey = savedScrobbledKey
                    isRebuildingQuality = false
                }

                queueItemsDirty = true
                updateWakeModeFor(player.currentMediaItem)
                applyLoudnessLeveling(player.currentMediaItem)
                publishActiveStreamTelemetry(logEvent = false)
                if (player.playbackState == Player.STATE_READY && player.isPlaying) {
                    scheduleLookaheadPreCacheIfReady(forceReschedule = true)
                }
                pushComplicationSnapshot()
                persistActiveQueueSnapshot(immediate = true)
                touched
            }

            val detail = when (rebuiltCount) {
                -1 -> "no active queue"
                -2 -> "offline/no server"
                0 -> "0 remote tracks"
                1 -> "rebuilt 1 track"
                else -> "rebuilt $rebuiltCount tracks"
            }
            diagnosticsStore.record(
                DiagnosticTag.CFG,
                "Stream quality: ${previousQuality.label} -> ${targetQuality.label} ($detail)"
            )
        }
    }

    @OptIn(UnstableApi::class)
    private fun buildRebuiltRemoteMediaItem(
        item: MediaItem,
        baseUrl: String,
        newQuality: StreamQuality,
        clientIdentifier: String,
        isActiveItem: Boolean,
        effectivePositionMs: Long
    ): Pair<MediaItem, Long>? {
        val extras = item.mediaMetadata.extras
        val isOffline = extras?.getBoolean(EXTRA_IS_OFFLINE, false) ?: false
        val uriScheme = item.localConfiguration?.uri?.scheme
        val track = MediaItemFactory.toMediaTrack(item)
        val plan = StreamQualityQueueRebuilder.planItemRebuild(
            track = track,
            isOffline = isOffline,
            uriScheme = uriScheme,
            baseUrl = baseUrl,
            newQuality = newQuality,
            clientIdentifier = clientIdentifier.takeIf { it.isNotBlank() },
            isActiveItem = isActiveItem,
            effectivePositionMs = effectivePositionMs
        ) ?: return null

        val artworkUrl = extras?.getString(EXTRA_ARTWORK_URL)
            ?.takeIf { it.isNotBlank() }
            ?: MediaUrlBuilder.buildArtworkUrl(
                baseUrl = baseUrl,
                thumbPath = track.thumbPath,
                sizePx = MediaUrlBuilder.BACKDROP_ARTWORK_SIZE_PX
            )
        val nextExtras = (extras?.let { Bundle(it) } ?: Bundle()).apply {
            putBoolean(EXTRA_IS_OFFLINE, false)
            putString(EXTRA_PLAYBACK_FORMAT_LABEL, plan.formatBadge)
            putString(EXTRA_CACHE_KEY, plan.cacheKey)
            putLong(EXTRA_STREAM_OFFSET_MS, plan.streamOffsetMs)
            putString(EXTRA_TRANSCODE_FALLBACK_URL, plan.transcodeFallbackUrl)
            putString(EXTRA_TRANSCODE_FALLBACK_BADGE, plan.transcodeFallbackBadge)
            putString(EXTRA_TRANSCODE_FALLBACK_CACHE_KEY, plan.transcodeFallbackCacheKey)
            putString(EXTRA_DIRECT_FALLBACK_URL, plan.directFallbackUrl)
            putString(EXTRA_DIRECT_FALLBACK_BADGE, plan.directFallbackBadge)
            putString(EXTRA_DIRECT_FALLBACK_CACHE_KEY, plan.directFallbackCacheKey)
            if (!artworkUrl.isNullOrBlank()) {
                putString(EXTRA_ARTWORK_URL, artworkUrl)
            }
            remove(EXTRA_USED_TRANSCODE_FALLBACK)
            remove(EXTRA_USED_DIRECT_FALLBACK)
            remove(EXTRA_REFRESHED_TRANSCODE_SESSION)
            remove(EXTRA_TRIED_BASE_URLS)
            if (updatedUserRatings.containsKey(track.ratingKey)) {
                val overrideRating = updatedUserRatings[track.ratingKey]
                if (overrideRating != null && overrideRating > 0f) {
                    putFloat(EXTRA_USER_RATING, overrideRating)
                } else {
                    remove(EXTRA_USER_RATING)
                }
            }
        }
        val rebuilt = item.buildUpon()
            .setUri(plan.url.toUri())
            .setCustomCacheKey(plan.cacheKey)
            .setMediaMetadata(
                item.mediaMetadata.buildUpon()
                    .setArtworkUri(artworkUrl?.toUri())
                    .setExtras(nextExtras)
                    .build()
            )
            .build()
        return rebuilt to plan.playerSeekMs
    }

    private fun extractSelectedAudioFormat(tracks: Tracks): Format? {
        for (group in tracks.groups) {
            if (group.type == C.TRACK_TYPE_AUDIO && group.isSelected) {
                for (i in 0 until group.length) {
                    if (group.isTrackSelected(i)) {
                        return group.getTrackFormat(i)
                    }
                }
            }
        }
        return null
    }

    private fun cancelPendingNetworkRetry() {
        clearPendingNetworkRetry()
    }

    private fun clearActiveStreamTelemetry() {
        activeTrackTelemetryJob?.cancel()
        activeTrackTelemetryJob = null
        lastDecodedFormat = null
        synchronized(trackTelemetryLock) {
            lastLoggedTrackSignature = null
        }
        diagnosticsStore.updateActiveStream(null)
    }

    @OptIn(UnstableApi::class)
    private fun publishActiveStreamTelemetry(logEvent: Boolean) {
        if (!::player.isInitialized) return
        val item = player.currentMediaItem ?: run {
            clearActiveStreamTelemetry()
            return
        }
        val extras = item.mediaMetadata.extras
        val uriString = item.localConfiguration?.uri?.toString().orEmpty()
        val isOffline = (extras?.getBoolean(EXTRA_IS_OFFLINE, false) ?: false) ||
            StreamCacheKeys.isLocalScheme(item.localConfiguration?.uri?.scheme)
        val isTranscode = !isOffline && MediaUrlBuilder.isUniversalTranscodeUrl(uriString)
        val playbackSource = when {
            isOffline -> "Offline"
            isTranscode -> "Transcode"
            else -> "Direct"
        }
        val decoded = lastDecodedFormat
        val codecFromFormat = StreamTelemetryFormatter.formatMimeToCodec(decoded?.sampleMimeType)
        val codecFromExtra = extras?.getString(EXTRA_AUDIO_CODEC)?.trim()?.uppercase()?.takeIf { it.isNotEmpty() }
            ?: extras?.getString(EXTRA_CONTAINER)?.trim()?.uppercase()?.takeIf { it.isNotEmpty() }
        val codec = codecFromFormat ?: codecFromExtra.orEmpty()
        val formatBitrateKbps = decoded?.let { fmt ->
            val raw = when {
                fmt.bitrate > 0 -> fmt.bitrate
                fmt.averageBitrate > 0 -> fmt.averageBitrate
                fmt.peakBitrate > 0 -> fmt.peakBitrate
                else -> 0
            }
            if (raw > 0) (raw / 1_000) else null
        }
        val extraBitrateKbps = if (extras != null && extras.containsKey(EXTRA_BITRATE_KBPS)) {
            extras.getInt(EXTRA_BITRATE_KBPS).takeIf { it > 0 }
        } else {
            null
        }
        val bitrateKbps = formatBitrateKbps ?: if (!isTranscode) extraBitrateKbps else null
        val sampleRateHz = decoded?.sampleRate?.takeIf { it > 0 }
        val channelCount = decoded?.channelCount?.takeIf { it > 0 }
        val offsetSeconds = (extras?.getLong(EXTRA_STREAM_OFFSET_MS, 0L) ?: 0L) / 1_000L
        val requestedLabel = lastObservedStreamQuality?.compactLabel.orEmpty()
        val cacheKey = if (playbackSource == "Direct") {
            extras?.getString(EXTRA_CACHE_KEY)?.takeIf { it.isNotBlank() }
                ?: item.localConfiguration?.customCacheKey?.takeIf { it.isNotBlank() }
        } else {
            null
        }
        val mediaId = item.mediaId

        val baseInfo = ActiveStreamInfo(
            requestedQualityLabel = requestedLabel,
            playbackSource = playbackSource,
            codec = codec,
            bitrateKbps = bitrateKbps,
            sampleRateHz = sampleRateHz,
            channelCount = channelCount,
            cacheStatus = null,
            offsetSeconds = offsetSeconds
        )
        diagnosticsStore.updateActiveStream(baseInfo)
        if (!logEvent) return

        activeTrackTelemetryJob?.cancel()
        activeTrackTelemetryJob = serviceScope.launch {
            val cacheStatus = cacheKey?.let { key ->
                if (streamCacheManager.hasAnyCachedBytes(key)) "Cached" else "Miss"
            }
            val finalInfo = baseInfo.copy(cacheStatus = cacheStatus)
            diagnosticsStore.updateActiveStream(finalInfo)
            val signature = "$mediaId|${finalInfo.signature()}"
            val shouldRecord = synchronized(trackTelemetryLock) {
                if (signature != lastLoggedTrackSignature && finalInfo.codec.isNotBlank()) {
                    lastLoggedTrackSignature = signature
                    true
                } else {
                    false
                }
            }
            if (shouldRecord) {
                diagnosticsStore.record(
                    DiagnosticTag.TRACK,
                    StreamTelemetryFormatter.formatTrackEvent(finalInfo)
                )
            }
        }
    }

    private fun recordDiagError(
        branch: PlaybackRecoveryBranch,
        httpStatus: Int?,
        errorCodeName: String
    ) {
        val httpPart = httpStatus?.let { " HTTP $it" }.orEmpty()
        val transportLabel = diagnosticsStore.activeTransport.value.label
        val online = hasValidatedInternet()
        diagnosticsStore.record(
            DiagnosticTag.ERR,
            "${branch.label}$httpPart $errorCodeName ($transportLabel, online=$online)"
        )
    }

    private fun formatPlayWhenReadyEvent(playWhenReady: Boolean, reason: Int): String {
        val action = if (playWhenReady) "play" else "pause"
        val why = when (reason) {
            Player.PLAY_WHEN_READY_CHANGE_REASON_USER_REQUEST -> "user"
            Player.PLAY_WHEN_READY_CHANGE_REASON_AUDIO_FOCUS_LOSS -> "focus loss"
            Player.PLAY_WHEN_READY_CHANGE_REASON_AUDIO_BECOMING_NOISY -> "noisy"
            Player.PLAY_WHEN_READY_CHANGE_REASON_REMOTE -> "remote"
            Player.PLAY_WHEN_READY_CHANGE_REASON_END_OF_MEDIA_ITEM -> "end of item"
            Player.PLAY_WHEN_READY_CHANGE_REASON_SUPPRESSED_TOO_LONG -> "suppressed"
            else -> "reason=$reason"
        }
        return "$action ($why)"
    }

    private fun maybeScheduleRelayDirectRetest(network: Network, caps: NetworkCapabilities?) {
        val isWifiOrBt = caps != null &&
            (caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) ||
                caps.hasTransport(NetworkCapabilities.TRANSPORT_BLUETOOTH)) &&
            !(caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) &&
                !caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI))
        val isCurrentlyRelay = activeBaseUrl.isNotBlank() &&
            ConnectionHealth.isRelayOrigin(activeBaseUrl, activeServerConnections)
        val nowElapsed = SystemClock.elapsedRealtime()
        synchronized(relayRetestLock) {
            if (relayRetestJob?.isActive == true) return
            if (!RelayDirectRetestPolicy.shouldTriggerRetest(
                    isWifiOrBluetooth = isWifiOrBt,
                    isCurrentlyRelay = isCurrentlyRelay,
                    lastRetestElapsedMs = lastRelayRetestElapsedMs,
                    nowElapsedMs = nowElapsed
                )
            ) {
                return
            }
            relayRetestJob = serviceScope.launch {
                delay(RelayDirectRetestPolicy.DEBOUNCE_MS)
                val currentCaps = runCatching {
                    connectivityManager.getNetworkCapabilities(connectivityManager.activeNetwork ?: network)
                }.getOrNull()
                val stillWifiOrBt = currentCaps != null &&
                    (currentCaps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) ||
                        currentCaps.hasTransport(NetworkCapabilities.TRANSPORT_BLUETOOTH)) &&
                    !(currentCaps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) &&
                        !currentCaps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI))
                if (!stillWifiOrBt) return@launch
                val settings = try {
                    settingsRepository.settingsFlow.first()
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    null
                } ?: return@launch
                val health = ConnectionHealth.classify(
                    activeBaseUrl = settings.activeBaseUrl,
                    hasCredentials = settings.hasServerCredentials,
                    savedServers = settings.savedServers,
                    activeServerId = settings.activeServerId
                )
                if (!health.isRelay) return@launch
                val retestAllowed = synchronized(relayRetestLock) {
                    val elapsed = SystemClock.elapsedRealtime()
                    if (!RelayDirectRetestPolicy.shouldTriggerRetest(
                            isWifiOrBluetooth = true,
                            isCurrentlyRelay = true,
                            lastRetestElapsedMs = lastRelayRetestElapsedMs,
                            nowElapsedMs = elapsed
                        )
                    ) {
                        false
                    } else {
                        lastRelayRetestElapsedMs = elapsed
                        true
                    }
                }
                if (!retestAllowed) return@launch
                diagnosticsStore.record(DiagnosticTag.NET, "Retesting Direct (on ${NetworkTransport.fromNetworkCapabilities(currentCaps).label})")
                try {
                    authRepository.retestDirectConnections()
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    // Best-effort probe; keep Relay active if Direct is unreachable.
                }
            }
        }
    }

    private suspend fun opportunisticallyFlushOfflineSync() {
        val settings = try {
            settingsRepository.settingsFlow.first()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            null
        } ?: return
        if (!settings.hasServerCredentials || !hasValidatedInternet()) return
        try {
            syncQueueManager.flushPendingMutations()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            // Pending mutations remain queued for the next online flush.
        }
    }

    private fun currentEffectivePositionMs(exoPlayer: ExoPlayer): Long {
        val extras = exoPlayer.currentMediaItem?.mediaMetadata?.extras
        val streamOffsetMs = extras?.getLong(EXTRA_STREAM_OFFSET_MS, 0L) ?: 0L
        val metaDurationMs = extras?.getLong(EXTRA_DURATION_MS, 0L) ?: 0L
        val fullDurationMs = PlaybackDurationResolver.resolveDurationMs(
            playerDurationMs = exoPlayer.duration,
            metadataDurationMs = metaDurationMs,
            streamOffsetMs = streamOffsetMs
        )
        return PlaybackPositionResolver.effectivePositionMs(
            playerPositionMs = exoPlayer.currentPosition,
            streamOffsetMs = streamOffsetMs,
            durationMs = fullDurationMs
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
        val hasRefreshedFlag = extras?.containsKey(EXTRA_REFRESHED_TRANSCODE_SESSION) == true
        val cleanUri = MediaUrlBuilder.clearTranscodeOffset(uri)
        if (!hasOffset && !hasRefreshedFlag && cleanUri == null) return item
        val nextExtras = (extras?.let { Bundle(it) } ?: Bundle()).apply {
            putLong(EXTRA_STREAM_OFFSET_MS, 0L)
            remove(EXTRA_REFRESHED_TRANSCODE_SESSION)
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

    private fun isRemoteMediaItem(mediaItem: MediaItem?): Boolean =
        mediaItem?.localConfiguration?.uri?.scheme
            ?.let { it.equals("http", ignoreCase = true) || it.equals("https", ignoreCase = true) }
            ?: false

    private fun updateWakeModeFor(mediaItem: MediaItem?) {
        val isRemote = isRemoteMediaItem(mediaItem)
        val targetMode = PlaybackWakeModePolicy.resolveWakeMode(
            isPlaying = player.isPlaying,
            playWhenReady = player.playWhenReady,
            playbackState = player.playbackState,
            isRemote = isRemote,
            hasRetryableNetwork = if (isRemote) hasRetryableNetwork() else true
        )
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
        val currentExtras = current.mediaMetadata.extras
        val metaDurationMs = currentExtras?.getLong(EXTRA_DURATION_MS, 0L) ?: 0L
        val streamOffsetMs = currentExtras?.getLong(EXTRA_STREAM_OFFSET_MS, 0L) ?: 0L
        val delayToFullMs = LookaheadPreCachePolicy.delayBeforeFullLookaheadMs(
            positionMs = currentEffectivePositionMs(player),
            playerDurationMs = player.duration,
            metadataDurationMs = metaDurationMs,
            streamOffsetMs = streamOffsetMs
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
                    try {
                        offlineRepository.updateSavedPlaybackState(
                            currentIndex = state.currentIndex,
                            positionMs = state.positionMs,
                            shuffleMode = state.shuffleMode,
                            repeatMode = state.repeatMode,
                            offlineOnly = state.offlineOnly
                        )
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (_: Exception) {
                        // Best-effort resumption state save.
                    }
                }
            } else {
                persistQueueJob?.cancel()
                persistQueueJob = serviceScope.launch {
                    delay(PERSIST_DEBOUNCE_MS)
                    val latest = withContext(Dispatchers.Main.immediate) { capturePlaybackStateWrite() }
                        ?: state
                    try {
                        offlineRepository.updateSavedPlaybackState(
                            currentIndex = latest.currentIndex,
                            positionMs = latest.positionMs,
                            shuffleMode = latest.shuffleMode,
                            repeatMode = latest.repeatMode,
                            offlineOnly = latest.offlineOnly
                        )
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (_: Exception) {
                        // Best-effort resumption state save.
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
                try {
                    offlineRepository.savePlaybackSnapshot(snapshot)
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    // Best-effort resumption snapshot save.
                }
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
                try {
                    offlineRepository.savePlaybackSnapshot(latest)
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    // Best-effort resumption snapshot save.
                }
            }
        }
    }

    private fun hasValidatedInternet(): Boolean = runCatching {
        val network = connectivityManager.activeNetwork ?: return@runCatching false
        val caps = connectivityManager.getNetworkCapabilities(network) ?: return@runCatching false
        caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
            caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
    }.getOrDefault(false)

    private fun hasRetryableNetwork(): Boolean = runCatching {
        val network = connectivityManager.activeNetwork ?: return@runCatching false
        val caps = connectivityManager.getNetworkCapabilities(network) ?: return@runCatching false
        isRetryableCapabilities(caps)
    }.getOrDefault(false)

    private fun isCellularOnly(): Boolean = runCatching {
        val network = connectivityManager.activeNetwork ?: return@runCatching false
        val caps = connectivityManager.getNetworkCapabilities(network) ?: return@runCatching false
        caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) &&
            !caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)
    }.getOrDefault(false)

    private fun isRetryableCapabilities(caps: NetworkCapabilities?): Boolean {
        if (caps == null) return false
        val hasValidated = caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
            caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
        val hasUsableTransport =
            caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) ||
                caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) ||
                caps.hasTransport(NetworkCapabilities.TRANSPORT_BLUETOOTH) ||
                caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) ||
                caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN)
        val isNotSuspended = caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_SUSPENDED)
        return NetworkRetryBackoff.isNetworkRetryEligible(
            hasActiveNetwork = true,
            hasValidatedInternet = hasValidated,
            hasUsableTransport = hasUsableTransport,
            isNotSuspended = isNotSuspended
        )
    }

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
        val itemExtras = item.mediaMetadata.extras
        val streamOffsetMs = itemExtras?.getLong(EXTRA_STREAM_OFFSET_MS, 0L) ?: 0L
        val durationMs = PlaybackDurationResolver.resolveDurationMs(
            playerDurationMs = player.duration,
            metadataDurationMs = itemExtras?.getLong(EXTRA_DURATION_MS, 0L) ?: 0L,
            streamOffsetMs = streamOffsetMs
        )
        app.container.appScope.launch {
            try {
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
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                // Best-effort timeline ping.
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
        val itemExtras = item.mediaMetadata.extras
        val streamOffsetMs = itemExtras?.getLong(EXTRA_STREAM_OFFSET_MS, 0L) ?: 0L
        val durationMs = PlaybackDurationResolver.resolveDurationMs(
            playerDurationMs = player.duration,
            metadataDurationMs = itemExtras?.getLong(EXTRA_DURATION_MS, 0L) ?: 0L,
            streamOffsetMs = streamOffsetMs
        )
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
        val itemExtras = item.mediaMetadata.extras
        val streamOffsetMs = itemExtras?.getLong(EXTRA_STREAM_OFFSET_MS, 0L) ?: 0L
        val durationMs = PlaybackDurationResolver.resolveDurationMs(
            playerDurationMs = player.duration,
            metadataDurationMs = itemExtras?.getLong(EXTRA_DURATION_MS, 0L) ?: 0L,
            streamOffsetMs = streamOffsetMs
        )
        val positionMs = currentEffectivePositionMs(player)
        if (!ScrobbleCompletionTracker.shouldScrobble(positionMs, durationMs, ended)) return
        scrobbledMediaKey = ratingKey
        val online = isCurrentItemRemote() && hasValidatedInternet()
        app.container.appScope.launch {
            try {
                syncQueueManager.recordScrobble(ratingKey = ratingKey, isOnline = online)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                // Best-effort scrobble submission.
            }
        }
    }

    private fun updateIdleStopSchedule() {
        val isRemote = ::player.isInitialized && isRemoteMediaItem(player.currentMediaItem)
        val active = ::player.isInitialized &&
            PlaybackIdlePolicy.shouldStayActive(
                isPlaying = player.isPlaying,
                playWhenReady = player.playWhenReady,
                playbackState = player.playbackState,
                isRemote = isRemote,
                hasRetryableNetwork = if (isRemote) hasRetryableNetwork() else true
            )
        if (active) {
            idleStopJob?.cancel()
            idleStopJob = null
        } else if (idleStopJob?.isActive != true) {
            var spawned: Job? = null
            spawned = serviceScope.launch(Dispatchers.Main.immediate) {
                delay(PlaybackIdlePolicy.IDLE_STOP_DELAY_MS)
                if (idleStopJob !== spawned || !::player.isInitialized) return@launch
                val currentRemote = isRemoteMediaItem(player.currentMediaItem)
                val stillActive = PlaybackIdlePolicy.shouldStayActive(
                    isPlaying = player.isPlaying,
                    playWhenReady = player.playWhenReady,
                    playbackState = player.playbackState,
                    isRemote = currentRemote,
                    hasRetryableNetwork = if (currentRemote) hasRetryableNetwork() else true
                )
                if (!stillActive) {
                    player.setWakeMode(C.WAKE_MODE_NONE)
                    cancelNetworkRetryJob()
                    synchronized(relayRetestLock) {
                        relayRetestJob?.cancel()
                        relayRetestJob = null
                    }
                    cancelLookaheadPreCache()
                    stopOnlineTimelineReporting()
                    cancelScrobbleThresholdCheck()
                    persistActiveQueueSnapshot(immediate = true)
                    serviceScope.launch {
                        try {
                            app.container.httpClient.connectionPool.evictAll()
                        } catch (_: Exception) {
                            // Best-effort idle socket cleanup.
                        }
                    }
                    // Notify same-process backgrounded MediaController to release its binding so
                    // onDestroy() actually runs and unregisters networkCallback + releases ExoPlayer.
                    mediaLibrarySession?.broadcastCustomCommand(
                        SessionCommand(ACTION_IDLE_STOPPING, Bundle.EMPTY),
                        Bundle.EMPTY
                    )
                    stopForeground(STOP_FOREGROUND_REMOVE)
                    stopSelf()
                }
            }
            idleStopJob = spawned
        }
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaLibrarySession? =
        mediaLibrarySession

    override fun onTaskRemoved(rootIntent: Intent?) {
        persistActiveQueueSnapshot(immediate = true)
        val currentPlayer = mediaLibrarySession?.player
        val shouldStop = if (currentPlayer == null) {
            true
        } else {
            val isRemote = isRemoteMediaItem(currentPlayer.currentMediaItem)
            PlaybackIdlePolicy.shouldStopOnTaskRemoved(
                isPlaying = currentPlayer.isPlaying,
                playWhenReady = currentPlayer.playWhenReady,
                playbackState = currentPlayer.playbackState,
                mediaItemCount = currentPlayer.mediaItemCount,
                isRemote = isRemote,
                hasRetryableNetwork = if (isRemote) hasRetryableNetwork() else true
            )
        }
        if (shouldStop) {
            (currentPlayer as? ExoPlayer)?.setWakeMode(C.WAKE_MODE_NONE)
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
        }
    }

    override fun onDestroy() {
        persistActiveQueueSnapshot(immediate = true)
        flushDataUsageAsync()
        lastOffloadedPlayback = null
        lastSleepingForOffload = false
        publishAudioOffloadRuntimeState(logTransition = false)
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
        activeTrackTelemetryJob?.cancel()
        activeTrackTelemetryJob = null
        diagnosticsStore.updateActiveStream(null)
        if (networkCallbackRegistered) {
            try {
                connectivityManager.unregisterNetworkCallback(networkCallback)
            } catch (_: Exception) {
                // Callback may already be unregistered by platform teardown.
            }
            networkCallbackRegistered = false
        }
        failoverJob?.cancel()
        failoverJob = null
        synchronized(relayRetestLock) {
            relayRetestJob?.cancel()
            relayRetestJob = null
        }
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
        const val ACTION_TERMINAL_PLAYBACK_ERROR = "io.github.wristtunes.action.TERMINAL_PLAYBACK_ERROR"
        const val ACTION_CLEAR_PLAYBACK_ERROR = "io.github.wristtunes.action.CLEAR_PLAYBACK_ERROR"
        const val ACTION_IDLE_STOPPING = "io.github.wristtunes.action.IDLE_STOPPING"
        const val EXTRA_ERROR_MESSAGE = "extra_error_message"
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
        private const val TAG = "PlaybackService"
        private const val MIN_LOADABLE_RETRY_COUNT = 4
        private const val MIN_BUFFER_MS = 30_000
        private const val MAX_BUFFER_MS = 180_000
        private const val BUFFER_FOR_PLAYBACK_MS = 750
        private const val BUFFER_FOR_PLAYBACK_AFTER_REBUFFER_MS = 1_500
        private const val TARGET_BUFFER_BYTES = 6 * 1024 * 1024
        private const val PERSIST_DEBOUNCE_MS = 750L
        private const val TIMELINE_REPORT_INTERVAL_MS = 30_000L
        private const val BUFFER_STALL_LOG_THRESHOLD_MS = 300L
        private val FAILOVER_HTTP_STATUS_CODES = setOf(502, 503, 504)
    }
}
