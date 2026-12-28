package io.github.wristtunes.playback

import androidx.annotation.OptIn
import androidx.media3.common.ParserException
import androidx.media3.common.PlaybackException
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.FileDataSource
import androidx.media3.datasource.HttpDataSource
import androidx.media3.exoplayer.source.ShuffleOrder
import io.github.wristtunes.data.api.MediaUrlBuilder
import java.io.IOException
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

    /**
     * Disables Media3 Loader auto-retries for live Plex universal transcode URLs so stream drops
     * surface immediately to `onPlayerError` for offset-aware recovery (`offset=` + fresh session)
     * instead of silently resetting to 0:00 inside `ProgressiveMediaPeriod`.
     */
    fun shouldRetryLoadError(
        cause: Throwable?,
        requestUri: String?,
        resolvedUri: String?
    ): Boolean {
        if ((!requestUri.isNullOrBlank() && MediaUrlBuilder.isUniversalTranscodeUrl(requestUri)) ||
            (!resolvedUri.isNullOrBlank() && MediaUrlBuilder.isUniversalTranscodeUrl(resolvedUri))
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
