package io.github.wristtunes.playback

import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.ParserException
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.FileDataSource
import androidx.media3.datasource.HttpDataSource
import androidx.media3.exoplayer.source.ShuffleOrder
import io.github.wristtunes.data.api.ConnectionHealth
import io.github.wristtunes.data.api.MediaUrlBuilder
import io.github.wristtunes.data.network.NetworkTransport
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import java.io.IOException
import kotlin.random.Random

internal data class QueueReplacementBatch<T>(
    val fromIndex: Int,
    val toIndexExclusive: Int,
    val items: List<T>
)

/**
 * Plans contiguous `Player.replaceMediaItems` batches across `0 until itemCount` while strictly
 * excluding [excludeIndex] (the actively playing item during non-error origin switches, or the
 * failing item already replaced with offset-aware recovery) and skipping null/unchanged entries
 * (such as offline `file://` tracks or items already on the target origin).
 */
internal object QueueRebasePlanner {
    fun <T> planReplacements(
        itemCount: Int,
        excludeIndex: Int,
        rebaseAt: (Int) -> T?
    ): List<QueueReplacementBatch<T>> {
        if (itemCount <= 0) return emptyList()
        val batches = ArrayList<QueueReplacementBatch<T>>()
        var runStart = -1
        var runItems = ArrayList<T>()
        fun flush(endExclusive: Int) {
            if (runStart >= 0 && runItems.isNotEmpty()) {
                batches.add(QueueReplacementBatch(runStart, endExclusive, runItems))
                runStart = -1
                runItems = ArrayList()
            }
        }
        for (i in 0 until itemCount) {
            if (i == excludeIndex) {
                flush(i)
                continue
            }
            val updated = rebaseAt(i)
            if (updated != null) {
                if (runStart < 0) runStart = i
                runItems.add(updated)
            } else {
                flush(i)
            }
        }
        flush(itemCount)
        return batches
    }
}

/**
 * Attempts bounded fast retries against a non-Relay Direct endpoint before calling
 * `authRepository.failoverFrom()`, avoiding premature downgrades to throttled 2 Mbps Relay
 * during brief LTE hiccups.
 */
internal object DirectRetryPolicy {
    const val MAX_DIRECT_RETRIES = 2
    private val RETRY_DELAYS_MS = longArrayOf(600L, 1_200L)

    fun nextDirectRetryDelayMs(
        isDirectNonRelay: Boolean,
        isUnreachableLanOnCellular: Boolean,
        hasRetryableNetwork: Boolean,
        directRetriesUsed: Int
    ): Long? {
        if (!isDirectNonRelay || isUnreachableLanOnCellular || !hasRetryableNetwork) return null
        if (directRetriesUsed < 0 || directRetriesUsed >= MAX_DIRECT_RETRIES) return null
        return RETRY_DELAYS_MS[directRetriesUsed]
    }
}

internal enum class PlaybackRecoveryBranch(val label: String) {
    NEAR_EOF_ADVANCE("near_eof_advance"),
    DIRECT_RETRY("direct_retry"),
    DIRECT_OFFSET_RETRY("direct_offset_retry"),
    FAILOVER("failover"),
    TRANSCODE_SESSION_REFRESH("transcode_session_refresh"),
    CODEC_FALLBACK("codec_fallback"),
    NETWORK_WAIT("network_wait"),
    TERMINAL("terminal")
}

/**
 * Pure, JVM-testable diagnostic formatter and user-facing error mapper.
 * Never emits query strings, auth tokens, or bare "Source error" labels where cause is known.
 */
internal object PlaybackErrorDiagnostics {
    private val TOKEN_PATTERN = Regex("""(?i)(x-plex-token|token)([=:\s]+)\S+""")
    private val URL_QUERY_PATTERN = Regex("""\?[^\s)\]]+""")
    private val IO_NETWORK_ERROR_CODES = setOf(
        PlaybackException.ERROR_CODE_IO_UNSPECIFIED,
        PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED,
        PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT,
        PlaybackException.ERROR_CODE_IO_READ_POSITION_OUT_OF_RANGE,
        PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS
    )
    private val DECODER_ERROR_CODES = setOf(
        PlaybackException.ERROR_CODE_DECODER_INIT_FAILED,
        PlaybackException.ERROR_CODE_DECODING_FAILED,
        PlaybackException.ERROR_CODE_DECODING_FORMAT_UNSUPPORTED,
        PlaybackException.ERROR_CODE_AUDIO_TRACK_INIT_FAILED,
        PlaybackException.ERROR_CODE_AUDIO_TRACK_WRITE_FAILED
    )

    @OptIn(UnstableApi::class)
    fun extractHttpStatusCode(causes: List<Throwable>): Int? =
        causes.filterIsInstance<HttpDataSource.InvalidResponseCodeException>()
            .firstOrNull()
            ?.responseCode

    fun safeHostForLog(rawUrl: String): String {
        if (rawUrl.isBlank()) return "unknown-host"
        if (rawUrl.startsWith("file:", ignoreCase = true)) return "local-file"
        val parsed = rawUrl.toHttpUrlOrNull() ?: return "unknown-host"
        return "${parsed.scheme}://${parsed.host}:${parsed.port}"
    }

    fun sanitizeLogMessage(message: String?): String {
        if (message.isNullOrBlank()) return ""
        return message
            .replace(URL_QUERY_PATTERN, "?<redacted>")
            .replace(TOKEN_PATTERN, "$1$2<redacted>")
            .replace('\n', ' ')
            .replace('\r', ' ')
            .trim()
            .take(180)
    }

    fun summarizeCauseChain(root: Throwable?): String {
        if (root == null) return "none"
        return generateSequence(root) { it.cause }
            .take(6)
            .joinToString(separator = " -> ") { throwable ->
                val name = throwable::class.java.simpleName.ifBlank { "Throwable" }
                val msg = sanitizeLogMessage(throwable.message)
                if (msg.isNotEmpty()) "$name($msg)" else name
            }
    }

    fun formatDiagnosticLog(
        errorCodeName: String,
        httpStatus: Int?,
        host: String,
        causeSummary: String,
        branch: PlaybackRecoveryBranch,
        detail: String = ""
    ): String = buildString {
        append("errorCode=").append(errorCodeName)
        append(" http=").append(httpStatus ?: "none")
        append(" host=").append(host)
        append(" branch=").append(branch.label)
        if (detail.isNotBlank()) {
            append(" detail=").append(sanitizeLogMessage(detail))
        }
        append(" causes=[").append(causeSummary).append(']')
    }

    @OptIn(UnstableApi::class)
    fun formatUserErrorMessage(
        errorCode: Int,
        causes: List<Throwable>,
        isLocal: Boolean,
        isOfflineNoNetwork: Boolean
    ): String {
        if (isLocal) return "Offline file unavailable"
        val httpCode = extractHttpStatusCode(causes)
        if (httpCode != null) {
            return when (httpCode) {
                401, 403 -> "Session expired — sign in again"
                404, 410 -> "Track not found on server"
                in 500..599 -> "Server error (HTTP $httpCode)"
                else -> "Playback error (HTTP $httpCode)"
            }
        }
        if (isOfflineNoNetwork) return "Offline — waiting for connection"
        if (causes.any { it is ParserException } ||
            errorCode == PlaybackException.ERROR_CODE_PARSING_CONTAINER_MALFORMED ||
            errorCode == PlaybackException.ERROR_CODE_PARSING_MANIFEST_MALFORMED
        ) {
            return "Unsupported or corrupt audio"
        }
        if (causes.any { it is IOException } || errorCode in IO_NETWORK_ERROR_CODES) {
            return "Connection lost — couldn't resume stream"
        }
        if (errorCode in DECODER_ERROR_CODES) {
            return "Couldn't play audio on watch"
        }
        return "Playback failed"
    }
}

/**
 * Suppresses transient Media3 `onPlayerError` UI notifications so only explicit terminal errors
 * emitted by `PlaybackService` surface to the user, and clears stale errors on recovery.
 */
internal object PlaybackErrorStatePolicy {
    fun onRawPlayerError(existingError: String?): String? = existingError

    fun onTerminalError(rawMessage: String?): String? =
        rawMessage?.trim()?.takeIf { it.isNotEmpty() }

    fun resolveErrorOnPlayerState(
        existingError: String?,
        isEffectivelyPlaying: Boolean,
        isReadyAndPlaying: Boolean
    ): String? = if (isEffectivelyPlaying || isReadyAndPlaying) null else existingError
}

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

    /**
     * Disables Media3 Loader auto-retries for live Plex universal transcode URLs so stream drops
     * surface immediately to `onPlayerError` for offset-aware recovery (`offset=` + fresh session)
     * instead of silently resetting to 0:00 inside `ProgressiveMediaPeriod`, and short-circuits
     * direct-play requests targeting private/LAN hosts (including dashed `*.plex.direct`) when
     * on cellular-only LTE so failover triggers immediately.
     */
    fun shouldRetryLoadError(
        cause: Throwable?,
        requestUri: String?,
        resolvedUri: String?,
        isCellularOnly: Boolean = false
    ): Boolean {
        if ((!requestUri.isNullOrBlank() && MediaUrlBuilder.isUniversalTranscodeUrl(requestUri)) ||
            (!resolvedUri.isNullOrBlank() && MediaUrlBuilder.isUniversalTranscodeUrl(resolvedUri))
        ) {
            return false
        }
        if (isCellularOnly && (
                (!requestUri.isNullOrBlank() && ConnectionHealth.isPrivateOrLinkLocalLanUrl(requestUri)) ||
                    (!resolvedUri.isNullOrBlank() && ConnectionHealth.isPrivateOrLinkLocalLanUrl(resolvedUri))
                )
        ) {
            return false
        }
        return isRetryableLoadError(cause)
    }

    /**
     * Allows bounded `onPlayerError` retries on active, non-suspended networks (including Wear OS
     * BT-proxy and LAN-only Wi-Fi that may lack `NET_CAPABILITY_VALIDATED`) while avoiding doomed
     * retry timers when the watch is truly offline or has no usable transport.
     */
    fun isNetworkRetryEligible(
        hasActiveNetwork: Boolean,
        hasValidatedInternet: Boolean,
        hasUsableTransport: Boolean,
        isNotSuspended: Boolean
    ): Boolean {
        if (!hasActiveNetwork) return false
        return hasValidatedInternet || (hasUsableTransport && isNotSuspended)
    }
}

/**
 * Guards automatic Relay-to-Direct background retests when returning onto Wi-Fi or Bluetooth proxy
 * so bursty network callbacks never spin repeated probes.
 */
internal object RelayDirectRetestPolicy {
    const val COOLDOWN_MS = 60_000L
    const val DEBOUNCE_MS = 1_500L

    fun shouldTriggerRetest(
        isWifiOrBluetooth: Boolean,
        isCurrentlyRelay: Boolean,
        lastRetestElapsedMs: Long,
        nowElapsedMs: Long
    ): Boolean {
        if (!isWifiOrBluetooth || !isCurrentlyRelay) return false
        if (lastRetestElapsedMs >= 0L &&
            nowElapsedMs >= lastRetestElapsedMs &&
            nowElapsedMs - lastRetestElapsedMs < COOLDOWN_MS
        ) {
            return false
        }
        return true
    }
}

/**
 * Decides when ConnectivityManager updates represent genuine radio handoffs requiring pooled
 * socket eviction or pending stream retries, while ignoring noisy same-transport capability ticks
 * (signal-strength or bandwidth fluctuations).
 */
internal object NetworkHandoffPolicy {
    fun shouldEvictConnectionPool(
        networkSwitched: Boolean,
        prevTransport: NetworkTransport,
        newTransport: NetworkTransport,
        regainedInternet: Boolean,
        regainedRetryable: Boolean
    ): Boolean {
        if (networkSwitched || regainedInternet || regainedRetryable) return true
        return prevTransport != newTransport && newTransport != NetworkTransport.OFFLINE
    }

    fun shouldRetryPendingStream(
        networkSwitched: Boolean,
        prevTransport: NetworkTransport,
        newTransport: NetworkTransport,
        regainedInternet: Boolean,
        regainedRetryable: Boolean,
        restoredFromOffline: Boolean,
        isRetryable: Boolean
    ): Boolean {
        if (networkSwitched || regainedInternet || regainedRetryable) return true
        if (restoredFromOffline && isRetryable) return true
        return prevTransport != newTransport &&
            newTransport != NetworkTransport.OFFLINE &&
            isRetryable
    }
}

internal enum class NearEofAction {
    SLEEP_STOP,
    REPEAT_CURRENT,
    ADVANCE_NEXT,
    STOP_END
}

internal object PlaybackServiceHelpers {
    const val NEAR_EOF_TOLERANCE_MS = 5_000L
    const val NEAR_EOF_RATIO = 0.96f

    fun resolveNearEofAction(
        sleepTimerExpiredAtBoundary: Boolean,
        repeatMode: Int,
        hasNextItem: Boolean,
        nextItemIndex: Int,
        currentItemIndex: Int
    ): NearEofAction = when {
        sleepTimerExpiredAtBoundary -> NearEofAction.SLEEP_STOP
        repeatMode == Player.REPEAT_MODE_ONE -> NearEofAction.REPEAT_CURRENT
        hasNextItem && nextItemIndex != currentItemIndex -> NearEofAction.ADVANCE_NEXT
        else -> NearEofAction.STOP_END
    }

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
        metadataDurationMs: Long,
        streamOffsetMs: Long = 0L
    ): Boolean {
        val effectiveDuration = PlaybackDurationResolver.resolveDurationMs(
            playerDurationMs = playerDurationMs,
            metadataDurationMs = metadataDurationMs,
            streamOffsetMs = streamOffsetMs
        )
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
 * Pure policy mapping ExoPlayer playback state to the minimum required Media3 wake mode.
 * Drops strictly to [C.WAKE_MODE_NONE] whenever paused, suppressed, idle, ended, errored, or
 * waiting for a remote network that is currently unavailable so CPU/Wi-Fi locks never leak overnight.
 */
internal object PlaybackWakeModePolicy {
    fun resolveWakeMode(
        isPlaying: Boolean,
        playWhenReady: Boolean,
        playbackState: Int,
        isRemote: Boolean,
        hasRetryableNetwork: Boolean = true
    ): Int {
        val activelyBuffering = playWhenReady &&
            playbackState == Player.STATE_BUFFERING &&
            (!isRemote || hasRetryableNetwork)
        val activelyStreaming = isPlaying || activelyBuffering
        return when {
            !activelyStreaming -> C.WAKE_MODE_NONE
            isRemote -> C.WAKE_MODE_NETWORK
            else -> C.WAKE_MODE_LOCAL
        }
    }
}

/**
 * Controls when [PlaybackService] stays alive vs. releases foreground and shuts down after an
 * idle pause or task removal so short walk pauses remain instant-resume without draining overnight.
 */
internal object PlaybackIdlePolicy {
    const val IDLE_STOP_DELAY_MS = 15L * 60L * 1_000L

    fun shouldStayActive(
        isPlaying: Boolean,
        playWhenReady: Boolean,
        playbackState: Int,
        isRemote: Boolean,
        hasRetryableNetwork: Boolean = true
    ): Boolean {
        if (isPlaying) return true
        return playWhenReady &&
            playbackState == Player.STATE_BUFFERING &&
            (!isRemote || hasRetryableNetwork)
    }

    fun shouldStopOnTaskRemoved(
        isPlaying: Boolean,
        playWhenReady: Boolean,
        playbackState: Int,
        mediaItemCount: Int,
        isRemote: Boolean,
        hasRetryableNetwork: Boolean = true
    ): Boolean {
        if (mediaItemCount <= 0 || playbackState == Player.STATE_ENDED || playbackState == Player.STATE_IDLE) {
            return true
        }
        return !shouldStayActive(
            isPlaying = isPlaying,
            playWhenReady = playWhenReady,
            playbackState = playbackState,
            isRemote = isRemote,
            hasRetryableNetwork = hasRetryableNetwork
        )
    }
}
