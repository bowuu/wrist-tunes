package io.github.wristtunes.data.api

import io.github.wristtunes.data.model.DownloadQuality
import io.github.wristtunes.data.model.MediaTrack
import io.github.wristtunes.data.model.StreamQuality
import java.net.URLEncoder
import java.nio.charset.StandardCharsets
import java.util.UUID

/**
 * Builds server streaming, download, and artwork URLs without embedding authentication tokens
 * in query parameters. Tokens are injected solely via [AuthHeaderInterceptor].
 */
object MediaUrlBuilder {

    fun normalizeBaseUrl(rawUrl: String): String =
        rawUrl.trim().trimEnd('/')

    fun buildStreamUrl(
        baseUrl: String,
        track: MediaTrack,
        quality: StreamQuality,
        sessionId: String = UUID.randomUUID().toString()
    ): String {
        val base = normalizeBaseUrl(baseUrl)
        return when (quality) {
            StreamQuality.LTE_128 -> buildTranscodeUrl(
                baseUrl = base,
                ratingKey = track.ratingKey,
                maxBitrateKbps = quality.maxBitrateKbps ?: 128,
                sessionId = sessionId
            )

            StreamQuality.ORIGINAL -> {
                if (track.partKey.isNotBlank()) {
                    buildDirectUrl(base, track.partKey)
                } else {
                    buildTranscodeUrl(
                        baseUrl = base,
                        ratingKey = track.ratingKey,
                        maxBitrateKbps = 128,
                        sessionId = sessionId
                    )
                }
            }
        }
    }

    fun buildDownloadUrl(
        baseUrl: String,
        track: MediaTrack,
        quality: DownloadQuality,
        sessionId: String = UUID.randomUUID().toString()
    ): String {
        val base = normalizeBaseUrl(baseUrl)
        return when (quality) {
            DownloadQuality.DATA_SAVER_128 -> buildTranscodeUrl(
                baseUrl = base,
                ratingKey = track.ratingKey,
                maxBitrateKbps = quality.maxBitrateKbps ?: 128,
                sessionId = sessionId
            )

            DownloadQuality.ORIGINAL -> {
                if (track.partKey.isNotBlank()) {
                    buildDirectUrl(base, track.partKey)
                } else {
                    buildTranscodeUrl(
                        baseUrl = base,
                        ratingKey = track.ratingKey,
                        maxBitrateKbps = 128,
                        sessionId = sessionId
                    )
                }
            }
        }
    }

    fun buildDirectUrl(baseUrl: String, partKey: String): String {
        val base = normalizeBaseUrl(baseUrl)
        val path = if (partKey.startsWith('/')) partKey else "/$partKey"
        return "$base$path"
    }

    fun buildTranscodeUrl(
        baseUrl: String,
        ratingKey: String,
        maxBitrateKbps: Int = 128,
        sessionId: String = UUID.randomUUID().toString()
    ): String {
        val base = normalizeBaseUrl(baseUrl)
        val encodedPath = encode("/library/metadata/${encodePathSegment(ratingKey)}")
        val encodedSession = encode(sessionId)
        return "$base/music/:/transcode/universal/start.mp3" +
            "?path=$encodedPath" +
            "&mediaIndex=0" +
            "&partIndex=0" +
            "&protocol=http" +
            "&maxAudioBitrate=$maxBitrateKbps" +
            "&directPlay=0" +
            "&directStream=0" +
            "&session=$encodedSession"
    }

    fun buildArtworkUrl(
        baseUrl: String,
        thumbPath: String?,
        sizePx: Int = 320
    ): String? {
        if (baseUrl.isBlank() || thumbPath.isNullOrBlank()) return null
        if (thumbPath.startsWith("http://", ignoreCase = true) ||
            thumbPath.startsWith("https://", ignoreCase = true)
        ) {
            return thumbPath
        }
        val base = normalizeBaseUrl(baseUrl)
        val normalizedThumb = if (thumbPath.startsWith('/')) thumbPath else "/$thumbPath"
        val encodedThumb = encode(normalizedThumb)
        return "$base/photo/:/transcode?width=$sizePx&height=$sizePx&minSize=1&upscale=1&url=$encodedThumb"
    }

    private fun encodePathSegment(value: String): String =
        URLEncoder.encode(value, StandardCharsets.UTF_8.name()).replace("+", "%20")

    private fun encode(value: String): String =
        URLEncoder.encode(value, StandardCharsets.UTF_8.name()).replace("+", "%20")
}
