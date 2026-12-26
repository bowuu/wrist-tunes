package io.github.wristtunes.data.offline

import io.github.wristtunes.data.api.MediaUrlBuilder
import io.github.wristtunes.data.model.MediaTrack
import io.github.wristtunes.data.model.StreamQuality
import java.io.File

sealed interface ResolvedPlaybackSource {
    /** Local file stored on watch flash; playback MUST bypass all network clients. */
    data class LocalFile(
        val path: String,
        val localThumbPath: String?,
        val gainDb: Float? = null,
        val formatBadge: String = "OFFLINE"
    ) : ResolvedPlaybackSource {
        fun toFileUriString(): String = File(path).toURI().toString()
    }

    /** Remote stream URL built without embedded auth tokens. */
    data class RemoteStream(
        val url: String,
        val formatBadge: String,
        val cacheKey: String,
        val directFallbackUrl: String? = null,
        val directFallbackBadge: String? = null,
        val directFallbackCacheKey: String? = null,
        val transcodeFallbackUrl: String? = null,
        val transcodeFallbackBadge: String? = null,
        val transcodeFallbackCacheKey: String? = null,
        val gainDb: Float? = null
    ) : ResolvedPlaybackSource

    /** Track is not available locally and offline-only playback was requested. */
    data class UnavailableOffline(val ratingKey: String) : ResolvedPlaybackSource
}

data class LocalTrackRecord(
    val localFilePath: String,
    val localThumbPath: String?,
    val gainDb: Float? = null
)

fun interface OfflineTrackLookup {
    suspend fun findLocalTrack(ratingKey: String): LocalTrackRecord?
}

/**
 * Pure, testable resolver that strictly enforces zero-network local resolution whenever
 * a track exists in Room + on disk, or when [offlineOnly] playback is requested.
 */
class OfflineTrackResolver(
    private val lookup: OfflineTrackLookup,
    private val fileExists: (String) -> Boolean = { path -> File(path).let { it.exists() && it.length() > 0L } }
) {
    suspend fun resolve(
        track: MediaTrack,
        offlineOnly: Boolean,
        baseUrl: String,
        streamQuality: StreamQuality,
        sessionId: String = MediaUrlBuilder.deterministicSessionId(track.ratingKey, streamQuality.maxBitrateKbps),
        clientIdentifier: String? = null
    ): ResolvedPlaybackSource {
        // 1. Trust inline local path first if present on disk (zero DB + zero network).
        val inlinePath = track.localFilePath
        if (!inlinePath.isNullOrBlank() && fileExists(inlinePath)) {
            val thumb = track.localThumbPath?.takeIf { fileExists(it) }
            return ResolvedPlaybackSource.LocalFile(
                path = inlinePath,
                localThumbPath = thumb,
                gainDb = track.gainDb
            )
        }

        // 2. Check Room offline index regardless of offlineOnly flag so cached tracks never stream.
        val stored = lookup.findLocalTrack(track.ratingKey)
        if (stored != null && fileExists(stored.localFilePath)) {
            val thumb = stored.localThumbPath?.takeIf { fileExists(it) }
            return ResolvedPlaybackSource.LocalFile(
                path = stored.localFilePath,
                localThumbPath = thumb,
                gainDb = stored.gainDb ?: track.gainDb
            )
        }

        // 3. Strict offline rule: never emit a remote URI when playing from Downloaded hub.
        if (offlineOnly) {
            return ResolvedPlaybackSource.UnavailableOffline(track.ratingKey)
        }

        if (baseUrl.isBlank()) {
            return ResolvedPlaybackSource.UnavailableOffline(track.ratingKey)
        }

        val plan = MediaUrlBuilder.resolveStreamPlan(
            baseUrl = baseUrl,
            track = track,
            quality = streamQuality,
            sessionId = sessionId,
            clientIdentifier = clientIdentifier
        )
        val tier = io.github.wristtunes.playback.StreamCacheKeys.qualityTierForStream(streamQuality)
        val primaryCacheKey = io.github.wristtunes.playback.StreamCacheKeys.forTrack(
            ratingKey = track.ratingKey,
            qualityTier = tier
        )
        val transcodeFbCacheKey = plan.transcodeFallbackUrl?.let {
            io.github.wristtunes.playback.StreamCacheKeys.forTrack(
                ratingKey = track.ratingKey,
                qualityTier = tier,
                variant = io.github.wristtunes.playback.StreamCacheKeys.VARIANT_MP3_FALLBACK
            )
        }
        val directFbCacheKey = plan.directFallbackUrl?.let {
            io.github.wristtunes.playback.StreamCacheKeys.forTrack(
                ratingKey = track.ratingKey,
                qualityTier = tier,
                variant = io.github.wristtunes.playback.StreamCacheKeys.VARIANT_DIRECT_FALLBACK
            )
        }
        return ResolvedPlaybackSource.RemoteStream(
            url = plan.primaryUrl,
            formatBadge = plan.formatBadge,
            cacheKey = primaryCacheKey,
            directFallbackUrl = plan.directFallbackUrl,
            directFallbackBadge = plan.directFallbackBadge,
            directFallbackCacheKey = directFbCacheKey,
            transcodeFallbackUrl = plan.transcodeFallbackUrl,
            transcodeFallbackBadge = plan.transcodeFallbackBadge,
            transcodeFallbackCacheKey = transcodeFbCacheKey,
            gainDb = track.gainDb
        )
    }
}
