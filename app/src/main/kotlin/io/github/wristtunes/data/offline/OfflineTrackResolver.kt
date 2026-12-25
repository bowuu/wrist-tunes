package io.github.wristtunes.data.offline

import io.github.wristtunes.data.api.MediaUrlBuilder
import io.github.wristtunes.data.model.MediaTrack
import io.github.wristtunes.data.model.StreamQuality
import java.io.File
import java.util.UUID

sealed interface ResolvedPlaybackSource {
    /** Local file stored on watch flash; playback MUST bypass all network clients. */
    data class LocalFile(val path: String, val localThumbPath: String?) : ResolvedPlaybackSource {
        fun toFileUriString(): String = File(path).toURI().toString()
    }

    /** Remote stream URL built without embedded auth tokens. */
    data class RemoteStream(
        val url: String,
        val directFallbackUrl: String?
    ) : ResolvedPlaybackSource

    /** Track is not available locally and offline-only playback was requested. */
    data class UnavailableOffline(val ratingKey: String) : ResolvedPlaybackSource
}

data class LocalTrackRecord(
    val localFilePath: String,
    val localThumbPath: String?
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
        sessionId: String = UUID.randomUUID().toString()
    ): ResolvedPlaybackSource {
        // 1. Trust inline local path first if present on disk (zero DB + zero network).
        val inlinePath = track.localFilePath
        if (!inlinePath.isNullOrBlank() && fileExists(inlinePath)) {
            val thumb = track.localThumbPath?.takeIf { fileExists(it) }
            return ResolvedPlaybackSource.LocalFile(inlinePath, thumb)
        }

        // 2. Check Room offline index regardless of offlineOnly flag so cached tracks never stream.
        val stored = lookup.findLocalTrack(track.ratingKey)
        if (stored != null && fileExists(stored.localFilePath)) {
            val thumb = stored.localThumbPath?.takeIf { fileExists(it) }
            return ResolvedPlaybackSource.LocalFile(stored.localFilePath, thumb)
        }

        // 3. Strict offline rule: never emit a remote URI when playing from Downloaded hub.
        if (offlineOnly) {
            return ResolvedPlaybackSource.UnavailableOffline(track.ratingKey)
        }

        if (baseUrl.isBlank()) {
            return ResolvedPlaybackSource.UnavailableOffline(track.ratingKey)
        }

        val primaryUrl = MediaUrlBuilder.buildStreamUrl(
            baseUrl = baseUrl,
            track = track,
            quality = streamQuality,
            sessionId = sessionId
        )
        val fallbackUrl = if (streamQuality == StreamQuality.LTE_128 && track.partKey.isNotBlank()) {
            MediaUrlBuilder.buildDirectUrl(baseUrl, track.partKey)
        } else {
            null
        }
        return ResolvedPlaybackSource.RemoteStream(
            url = primaryUrl,
            directFallbackUrl = fallbackUrl
        )
    }
}
