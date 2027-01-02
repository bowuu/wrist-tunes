package io.github.wristtunes.data.api

import io.github.wristtunes.data.model.DownloadQuality
import io.github.wristtunes.data.model.MediaTrack
import io.github.wristtunes.data.model.StreamQuality
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import java.net.URLEncoder
import java.nio.charset.StandardCharsets
import java.util.UUID

enum class TranscodeCodec(
    val pathExtension: String,
    val container: String,
    val audioCodec: String,
    val badgePrefix: String,
    val requiresProfileExtra: Boolean
) {
    OPUS(
        pathExtension = "ogg",
        container = "ogg",
        audioCodec = "opus",
        badgePrefix = "OPUS",
        requiresProfileExtra = true
    ),
    AAC(
        pathExtension = "mp4",
        container = "mp4",
        audioCodec = "aac",
        badgePrefix = "AAC",
        requiresProfileExtra = true
    ),
    MP3(
        pathExtension = "mp3",
        container = "mp3",
        audioCodec = "mp3",
        badgePrefix = "MP3",
        requiresProfileExtra = false
    )
}

data class StreamUrlPlan(
    val primaryUrl: String,
    val formatBadge: String,
    val isDirectPlay: Boolean,
    val fileExtension: String,
    val transcodeFallbackUrl: String? = null,
    val transcodeFallbackBadge: String? = null,
    val transcodeFallbackExtension: String? = null,
    val directFallbackUrl: String? = null,
    val directFallbackBadge: String? = null,
    val directFallbackExtension: String? = null
)

/**
 * Builds server streaming, download, and artwork URLs without embedding authentication tokens
 * in query parameters. Tokens are injected solely via [AuthHeaderInterceptor].
 */
object MediaUrlBuilder {

    const val DEFAULT_ARTWORK_SIZE_PX = 256
    const val BACKDROP_ARTWORK_SIZE_PX = 450
    private const val DEFAULT_FALLBACK_BITRATE_KBPS = 192
    private const val DIRECT_PLAY_BITRATE_TOLERANCE_KBPS = 16

    val NATIVE_LOSSY_CODECS: Set<String> = setOf("opus", "aac", "mp3", "ogg", "vorbis")
    val LOSSLESS_CODECS: Set<String> = setOf(
        "flac", "alac", "wav", "aiff", "aif", "dsd", "dsf", "dff", "ape", "wv", "pcm"
    )

    fun normalizeBaseUrl(rawUrl: String): String =
        rawUrl.trim().trimEnd('/')

    fun sameOrigin(firstUrl: String, secondUrl: String): Boolean {
        val first = normalizeBaseUrl(firstUrl).toHttpUrlOrNull() ?: return false
        val second = normalizeBaseUrl(secondUrl).toHttpUrlOrNull() ?: return false
        return first.scheme.equals(second.scheme, ignoreCase = true) &&
            first.host.equals(second.host, ignoreCase = true) &&
            first.port == second.port
    }

    /**
     * Rewrites the scheme/host/port of an HTTP(S) URL onto [newBaseUrl] while preserving
     * encoded path segments and query parameters. Returns null for non-HTTP(S) URIs (e.g. file://).
     */
    fun rebaseUrl(url: String, newBaseUrl: String): String? {
        val current = url.toHttpUrlOrNull() ?: return null
        val target = normalizeBaseUrl(newBaseUrl).toHttpUrlOrNull() ?: return null
        if (target.scheme != "http" && target.scheme != "https") return null
        return preserveProfileExtraEncoding(
            current.newBuilder()
                .scheme(target.scheme)
                .host(target.host)
                .port(target.port)
                .build()
                .toString()
        )
    }

    /**
     * Replaces a query parameter (e.g., `session` after Plex transcode session expiry) while
     * preserving scheme, host, port, encoded path, and all other parameters (never adds tokens).
     */
    fun replaceQueryParameter(url: String, name: String, value: String): String? {
        val current = url.toHttpUrlOrNull() ?: return null
        if (current.scheme != "http" && current.scheme != "https") return null
        return preserveProfileExtraEncoding(
            current.newBuilder()
                .setQueryParameter(name, value)
                .build()
                .toString()
        )
    }

    fun isUniversalTranscodeUrl(url: String): Boolean =
        url.contains("/music/:/transcode/universal/", ignoreCase = true)

    /**
     * Rewrites a Plex universal transcode URL to resume at [positionMs] (whole seconds via
     * `offset=`) with a fresh [sessionId] so reconnecting or switching codec never restarts
     * playback silently at 0:00. Returns null for non-transcode URLs.
     */
    fun withTranscodeOffsetAndFreshSession(
        url: String,
        positionMs: Long,
        sessionId: String
    ): Pair<String, Long>? {
        if (!isUniversalTranscodeUrl(url)) return null
        val current = url.toHttpUrlOrNull() ?: return null
        if (current.scheme != "http" && current.scheme != "https") return null
        val offsetSeconds = (positionMs.coerceAtLeast(0L) / 1_000L)
        val builder = current.newBuilder().setQueryParameter("session", sessionId)
        if (offsetSeconds > 0L) {
            builder.setQueryParameter("offset", offsetSeconds.toString())
        } else {
            builder.removeAllQueryParameters("offset")
        }
        return preserveProfileExtraEncoding(builder.build().toString()) to (offsetSeconds * 1_000L)
    }

    /**
     * Strips any `offset=` query parameter from a Plex universal transcode URL and assigns a
     * fresh [sessionId] when restarting a track from 0:00.
     */
    fun clearTranscodeOffset(
        url: String,
        sessionId: String = UUID.randomUUID().toString()
    ): String? {
        if (!isUniversalTranscodeUrl(url)) return null
        val current = url.toHttpUrlOrNull() ?: return null
        if (current.scheme != "http" && current.scheme != "https") return null
        return preserveProfileExtraEncoding(
            current.newBuilder()
                .removeAllQueryParameters("offset")
                .setQueryParameter("session", sessionId)
                .build()
                .toString()
        )
    }

    fun normalizeCodec(track: MediaTrack): String? {
        val explicit = track.audioCodec?.trim()?.lowercase()?.takeIf { it.isNotEmpty() }
        if (explicit != null) {
            return when (explicit) {
                "libopus", "opus" -> "opus"
                "mp4a", "aac", "lc-aac", "he-aac" -> "aac"
                "libmp3lame", "mp3" -> "mp3"
                "vorbis", "libvorbis", "ogg" -> "vorbis"
                "aif", "aiff" -> "aiff"
                "dsf", "dff", "dsd" -> "dsd"
                else -> explicit
            }
        }
        return when (track.container?.trim()?.lowercase()) {
            "mp3" -> "mp3"
            "opus" -> "opus"
            "ogg" -> "vorbis"
            "m4a" -> "aac"
            "flac" -> "flac"
            "alac" -> "alac"
            "wav" -> "wav"
            "aiff", "aif" -> "aiff"
            "dsf", "dff", "dsd" -> "dsd"
            else -> null
        }
    }

    /**
     * Returns true when [track] should Direct Play its raw part file instead of transcoding:
     * - Always true for [ORIGINAL] (`maxBitrateKbps == null`) when `partKey` is present.
     * - True for ExoPlayer-native lossy sources (`opus`, `aac`, `mp3`, `ogg`/`vorbis`) only when
     *   `bitrateKbps > 0 && bitrateKbps <= (maxBitrateKbps + 16)` so 128k/192k sources avoid
     *   generation loss while 256k/320k sources still transcode down to the selected Opus tier.
     */
    fun shouldDirectPlay(track: MediaTrack, maxBitrateKbps: Int?): Boolean {
        if (track.partKey.isBlank()) return false
        if (maxBitrateKbps == null) return true
        val codec = normalizeCodec(track) ?: return false
        if (codec !in NATIVE_LOSSY_CODECS) return false
        val bitrate = track.bitrateKbps ?: return false
        if (bitrate <= 0) return false
        return bitrate <= (maxBitrateKbps + DIRECT_PLAY_BITRATE_TOLERANCE_KBPS)
    }

    fun formatDirectBadge(track: MediaTrack): String {
        val codec = normalizeCodec(track) ?: return "DIRECT"
        val upper = if (codec == "vorbis") "OGG" else codec.uppercase()
        return if (codec in LOSSLESS_CODECS) upper else "DIRECT $upper"
    }

    fun resolveDirectExtension(track: MediaTrack): String {
        val containerExt = track.container?.trim()?.lowercase()?.replace(Regex("[^a-z0-9]"), "")
            ?.takeIf { it.isNotEmpty() }
        if (containerExt != null) return containerExt
        val fromPart = track.partKey.substringAfterLast('.', "").substringBefore('?')
            .trim().lowercase().replace(Regex("[^a-z0-9]"), "")
            .takeIf { it.isNotEmpty() }
        if (fromPart != null) return fromPart
        return when (normalizeCodec(track)) {
            "opus" -> "opus"
            "vorbis" -> "ogg"
            "aac" -> "m4a"
            "flac" -> "flac"
            "alac" -> "m4a"
            "wav" -> "wav"
            "aiff" -> "aiff"
            else -> "mp3"
        }
    }

    fun resolveStreamPlan(
        baseUrl: String,
        track: MediaTrack,
        quality: StreamQuality,
        sessionId: String = UUID.randomUUID().toString(),
        clientIdentifier: String? = null
    ): StreamUrlPlan = resolvePlan(
        baseUrl = baseUrl,
        track = track,
        maxBitrateKbps = quality.maxBitrateKbps,
        sessionId = sessionId,
        clientIdentifier = clientIdentifier
    )

    fun resolveDownloadPlan(
        baseUrl: String,
        track: MediaTrack,
        quality: DownloadQuality,
        sessionId: String = UUID.randomUUID().toString(),
        clientIdentifier: String? = null
    ): StreamUrlPlan = resolvePlan(
        baseUrl = baseUrl,
        track = track,
        maxBitrateKbps = quality.maxBitrateKbps,
        sessionId = sessionId,
        clientIdentifier = clientIdentifier
    )

    private fun resolvePlan(
        baseUrl: String,
        track: MediaTrack,
        maxBitrateKbps: Int?,
        sessionId: String,
        clientIdentifier: String?
    ): StreamUrlPlan {
        val base = normalizeBaseUrl(baseUrl)
        if (shouldDirectPlay(track, maxBitrateKbps)) {
            return StreamUrlPlan(
                primaryUrl = buildDirectUrl(base, track.partKey),
                formatBadge = formatDirectBadge(track),
                isDirectPlay = true,
                fileExtension = resolveDirectExtension(track)
            )
        }

        val targetBitrate = maxBitrateKbps ?: DEFAULT_FALLBACK_BITRATE_KBPS
        val primaryUrl = buildTranscodeUrl(
            baseUrl = base,
            ratingKey = track.ratingKey,
            maxBitrateKbps = targetBitrate,
            sessionId = sessionId,
            codec = TranscodeCodec.OPUS,
            clientIdentifier = clientIdentifier
        )
        // Safe MP3 fallback omits X-Plex-Client-Profile-Extra so it never hits profile-extra
        // collisions on edge-case Plex server configs, guaranteeing playback never stalls.
        val fallbackUrl = buildTranscodeUrl(
            baseUrl = base,
            ratingKey = track.ratingKey,
            maxBitrateKbps = targetBitrate,
            sessionId = "$sessionId-fb",
            codec = TranscodeCodec.MP3,
            clientIdentifier = clientIdentifier
        )
        val hasPart = track.partKey.isNotBlank()
        return StreamUrlPlan(
            primaryUrl = primaryUrl,
            formatBadge = "${TranscodeCodec.OPUS.badgePrefix} $targetBitrate",
            isDirectPlay = false,
            fileExtension = TranscodeCodec.OPUS.pathExtension,
            transcodeFallbackUrl = fallbackUrl,
            transcodeFallbackBadge = "${TranscodeCodec.MP3.badgePrefix} $targetBitrate",
            transcodeFallbackExtension = TranscodeCodec.MP3.pathExtension,
            directFallbackUrl = if (hasPart) buildDirectUrl(base, track.partKey) else null,
            directFallbackBadge = if (hasPart) formatDirectBadge(track) else null,
            directFallbackExtension = if (hasPart) resolveDirectExtension(track) else null
        )
    }

    fun buildStreamUrl(
        baseUrl: String,
        track: MediaTrack,
        quality: StreamQuality,
        sessionId: String = UUID.randomUUID().toString(),
        clientIdentifier: String? = null
    ): String = resolveStreamPlan(
        baseUrl = baseUrl,
        track = track,
        quality = quality,
        sessionId = sessionId,
        clientIdentifier = clientIdentifier
    ).primaryUrl

    fun buildDownloadUrl(
        baseUrl: String,
        track: MediaTrack,
        quality: DownloadQuality,
        sessionId: String = UUID.randomUUID().toString(),
        clientIdentifier: String? = null
    ): String = resolveDownloadPlan(
        baseUrl = baseUrl,
        track = track,
        quality = quality,
        sessionId = sessionId,
        clientIdentifier = clientIdentifier
    ).primaryUrl

    fun buildDirectUrl(baseUrl: String, partKey: String): String {
        val base = normalizeBaseUrl(baseUrl)
        val path = if (partKey.startsWith('/')) partKey else "/$partKey"
        return "$base$path"
    }

    fun buildTranscodeUrl(
        baseUrl: String,
        ratingKey: String,
        maxBitrateKbps: Int = DEFAULT_FALLBACK_BITRATE_KBPS,
        sessionId: String = UUID.randomUUID().toString(),
        codec: TranscodeCodec = TranscodeCodec.OPUS,
        clientIdentifier: String? = null
    ): String {
        val base = normalizeBaseUrl(baseUrl)
        val encodedPath = encode("/library/metadata/${encode(ratingKey)}")
        val encodedSession = encode(sessionId)
        return buildString {
            append("$base/music/:/transcode/universal/start.${codec.pathExtension}")
            append("?path=$encodedPath")
            append("&mediaIndex=0")
            append("&partIndex=0")
            append("&protocol=http")
            append("&maxAudioBitrate=$maxBitrateKbps")
            append("&musicBitrate=$maxBitrateKbps")
            append("&directPlay=0")
            append("&directStream=0")
            append("&hasMDE=1")
            append("&session=$encodedSession")
            if (!clientIdentifier.isNullOrBlank()) {
                append("&X-Plex-Client-Identifier=${encode(clientIdentifier)}")
            }
            append("&X-Plex-Product=${encode(ProtocolHeaders.PRODUCT_VALUE)}")
            append("&X-Plex-Platform=${encode(ProtocolHeaders.PLATFORM_VALUE)}")
            if (codec.requiresProfileExtra) {
                // replace=true is required so Plex replaces any built-in musicProfile target
                // (e.g., Android/Generic default MP3) instead of rejecting the directive and
                // silently serving MP3 from start.ogg.
                val directive = "add-transcode-target(" +
                    "type=musicProfile" +
                    "&context=streaming" +
                    "&protocol=http" +
                    "&container=${codec.container}" +
                    "&audioCodec=${codec.audioCodec}" +
                    "&replace=true)"
                append("&X-Plex-Client-Profile-Extra=${encode(directive)}")
            }
        }
    }

    private val PROFILE_EXTRA_PARAM_REGEX = Regex("""(X-Plex-Client-Profile-Extra=)([^&#]*)""")

    private fun preserveProfileExtraEncoding(url: String): String =
        PROFILE_EXTRA_PARAM_REGEX.replace(url) { match ->
            val prefix = match.groupValues[1]
            val value = match.groupValues[2]
                .replace("(", "%28")
                .replace(")", "%29")
            "$prefix$value"
        }

    fun buildArtworkUrl(
        baseUrl: String,
        thumbPath: String?,
        sizePx: Int = DEFAULT_ARTWORK_SIZE_PX
    ): String? {
        if (baseUrl.isBlank() || thumbPath.isNullOrBlank()) return null
        val trimmedThumb = thumbPath.trim()
        if (trimmedThumb.isEmpty()) return null
        if (trimmedThumb.startsWith("http://", ignoreCase = true) ||
            trimmedThumb.startsWith("https://", ignoreCase = true)
        ) {
            return trimmedThumb
        }
        val base = normalizeBaseUrl(baseUrl)
        val normalizedThumb = if (trimmedThumb.startsWith('/')) trimmedThumb else "/$trimmedThumb"
        val encodedThumb = encode(normalizedThumb)
        return "$base/photo/:/transcode?width=$sizePx&height=$sizePx&minSize=1&upscale=1&url=$encodedThumb"
    }

    private fun encode(value: String): String =
        URLEncoder.encode(value, StandardCharsets.UTF_8.name()).replace("+", "%20")
}
