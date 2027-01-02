package io.github.wristtunes.playback

import io.github.wristtunes.data.api.EndpointHealth
import io.github.wristtunes.data.api.EndpointType
import io.github.wristtunes.data.api.MediaUrlBuilder
import io.github.wristtunes.data.network.DataUsageSnapshot
import io.github.wristtunes.data.network.NetworkTransport
import io.github.wristtunes.ui.util.FormatUtils
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

enum class AudioOffloadRuntimeState(val label: String) {
    OFF_BY_SETTING("Off"),
    ENABLED_WAITING("Standby"),
    ACTIVE_DSP("Active"),
    SLEEPING_OFFLOAD("Sleeping"),
    SOFTWARE("Software");

    companion object {
        fun resolve(
            settingEnabled: Boolean,
            offloadedPlayback: Boolean?,
            sleepingForOffload: Boolean
        ): AudioOffloadRuntimeState = when {
            !settingEnabled -> OFF_BY_SETTING
            sleepingForOffload -> SLEEPING_OFFLOAD
            offloadedPlayback == true -> ACTIVE_DSP
            offloadedPlayback == false -> SOFTWARE
            else -> ENABLED_WAITING
        }
    }
}

enum class DiagnosticTag(val label: String) {
    NET("NET"),
    URL("URL"),
    FOCUS("FOCUS"),
    OFFLOAD("OFFLOAD"),
    BUF("BUF"),
    ERR("ERR"),
    OTA("OTA"),
    CFG("CFG"),
    QUEUE("QUEUE"),
    TRACK("TRACK")
}

data class ActiveStreamInfo(
    val requestedQualityLabel: String = "",
    val playbackSource: String = "",
    val codec: String = "",
    val bitrateKbps: Int? = null,
    val isTargetBitrate: Boolean = false,
    val sampleRateHz: Int? = null,
    val channelCount: Int? = null,
    val cacheStatus: String? = null,
    val offsetSeconds: Long = 0L,
    val isFallback: Boolean = false
) {
    val isIdle: Boolean
        get() = playbackSource.isBlank() && codec.isBlank()

    fun signature(): String =
        "$requestedQualityLabel|$playbackSource|$codec|${bitrateKbps ?: -1}|$isTargetBitrate|" +
            "${sampleRateHz ?: -1}|${channelCount ?: -1}|${cacheStatus.orEmpty()}|$offsetSeconds|$isFallback"
}

/**
 * Formats sanitized active-stream audio telemetry for `[TRACK]` events and the Walk Log header.
 * Never includes tokens, raw URLs, or personal file paths.
 */
object StreamTelemetryFormatter {
    fun formatSampleRate(sampleRateHz: Int?, withSpace: Boolean): String? {
        val hz = sampleRateHz?.takeIf { it > 0 } ?: return null
        val khz = hz / 1_000.0
        val num = String.format(Locale.US, "%.1f", khz).removeSuffix(".0")
        return if (withSpace) "$num kHz" else "${num}kHz"
    }

    fun formatMimeToCodec(mimeType: String?): String? {
        val mime = mimeType?.trim()?.lowercase(Locale.US)?.takeIf { it.isNotEmpty() } ?: return null
        return when {
            mime == "audio/mpeg" || mime.contains("mp3") -> "MP3"
            mime.contains("opus") -> "OPUS"
            mime.contains("flac") -> "FLAC"
            mime == "audio/mp4a-latm" || mime.contains("aac") -> "AAC"
            mime.contains("vorbis") -> "OGG"
            mime.contains("alac") -> "ALAC"
            mime.contains("raw") || mime.contains("pcm") -> "PCM"
            mime.contains("wav") -> "WAV"
            else -> mime.substringAfter('/').uppercase(Locale.US).take(8).takeIf { it.isNotBlank() }
        }
    }

    fun parseRequestedTranscodeBitrateKbps(url: String?): Int? {
        val clean = url?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        if (!MediaUrlBuilder.isUniversalTranscodeUrl(clean)) return null
        val parsed = clean.toHttpUrlOrNull() ?: return null
        val raw = parsed.queryParameter("musicBitrate")
            ?: parsed.queryParameter("maxAudioBitrate")
        return raw?.toIntOrNull()?.takeIf { it > 0 }
    }

    /**
     * Resolves truthful telemetry for an active stream:
     * - For live transcodes, ignores unreliable frame-1 VBR bitrates (e.g., silent-intro `32k`
     *   frames) and reports the requested target bitrate marked with [ActiveStreamInfo.isTargetBitrate]
     *   (or omits bitrate if unknown), while ALWAYS preserving the genuinely decoded codec and
     *   sample rate from Media3 so any unexpected server codec fallback (e.g., MP3 vs Opus) stays
     *   100% visible.
     * - For Direct Play and Offline tracks, preserves the real decoded or metadata bitrate.
     */
    fun resolveActiveStreamInfo(
        uriString: String?,
        isOffline: Boolean,
        formatLabel: String?,
        isFallback: Boolean,
        decodedMimeType: String?,
        decodedBitrateKbps: Int?,
        decodedSampleRateHz: Int?,
        decodedChannelCount: Int?,
        extraAudioCodec: String?,
        extraContainer: String?,
        extraBitrateKbps: Int?,
        offsetSeconds: Long,
        fallbackRequestedQualityLabel: String = "",
        fallbackTargetBitrateKbps: Int? = null,
        cacheStatus: String? = null
    ): ActiveStreamInfo {
        val isTranscode = !isOffline && !uriString.isNullOrBlank() &&
            MediaUrlBuilder.isUniversalTranscodeUrl(uriString)
        val playbackSource = when {
            isOffline -> "Offline"
            isTranscode -> "Transcode"
            else -> "Direct"
        }
        val codecFromFormat = formatMimeToCodec(decodedMimeType)
        val codec = if (isTranscode) {
            // Never leak the source file's codec (e.g., FLAC) as a live transcode's output codec
            // before Media3 reports the actually decoded output stream format.
            codecFromFormat.orEmpty()
        } else {
            val codecFromExtra = extraAudioCodec?.trim()?.uppercase(Locale.US)?.takeIf { it.isNotEmpty() }
                ?: extraContainer?.trim()?.uppercase(Locale.US)?.takeIf { it.isNotEmpty() }
            codecFromFormat ?: codecFromExtra.orEmpty()
        }

        val urlTargetBitrateKbps = if (isTranscode) parseRequestedTranscodeBitrateKbps(uriString) else null
        val targetBitrateKbps = if (isTranscode) {
            urlTargetBitrateKbps ?: fallbackTargetBitrateKbps?.takeIf { it > 0 }
        } else {
            null
        }
        val (bitrateKbps, isTargetBitrate) = if (isTranscode) {
            targetBitrateKbps to (targetBitrateKbps != null)
        } else {
            val actual = decodedBitrateKbps?.takeIf { it > 0 } ?: extraBitrateKbps?.takeIf { it > 0 }
            actual to false
        }

        val requestedLabel = resolveRequestedQualityLabel(
            isOffline = isOffline,
            isTranscode = isTranscode,
            formatLabel = formatLabel,
            urlTargetBitrateKbps = urlTargetBitrateKbps,
            fallbackRequestedQualityLabel = fallbackRequestedQualityLabel
        )

        return ActiveStreamInfo(
            requestedQualityLabel = requestedLabel,
            playbackSource = playbackSource,
            codec = codec,
            bitrateKbps = bitrateKbps,
            isTargetBitrate = isTargetBitrate,
            sampleRateHz = decodedSampleRateHz?.takeIf { it > 0 },
            channelCount = decodedChannelCount?.takeIf { it > 0 },
            cacheStatus = cacheStatus,
            offsetSeconds = offsetSeconds.coerceAtLeast(0L),
            isFallback = isTranscode && isFallback
        )
    }

    private fun resolveRequestedQualityLabel(
        isOffline: Boolean,
        isTranscode: Boolean,
        formatLabel: String?,
        urlTargetBitrateKbps: Int?,
        fallbackRequestedQualityLabel: String
    ): String {
        if (isOffline) return "Offline"
        if (isTranscode) {
            if (urlTargetBitrateKbps != null) return "${urlTargetBitrateKbps}k Opus"
            val trimmed = formatLabel?.trim().orEmpty()
            val match = Regex("""^(?:OPUS|MP3|AAC)\s+(\d+)$""", RegexOption.IGNORE_CASE).matchEntire(trimmed)
            if (match != null) return "${match.groupValues[1]}k Opus"
        }
        return fallbackRequestedQualityLabel
    }

    fun formatHeaderSummary(info: ActiveStreamInfo?): String {
        if (info == null || info.isIdle) return "Idle"
        val parts = ArrayList<String>(4)
        if (info.playbackSource.isNotBlank()) parts.add(info.playbackSource)
        if (info.codec.isNotBlank()) parts.add(info.codec)
        info.bitrateKbps?.takeIf { it > 0 }?.let {
            parts.add(if (info.isTargetBitrate) "~$it kbps" else "$it kbps")
        }
        formatSampleRate(info.sampleRateHz, withSpace = true)?.let { parts.add(it) }
        val base = parts.joinToString(" · ")
        val suffixParts = ArrayList<String>(3)
        if (info.isFallback) suffixParts.add("fallback")
        if (!info.cacheStatus.isNullOrBlank()) suffixParts.add(info.cacheStatus)
        if (info.offsetSeconds > 0L) suffixParts.add("offset ${info.offsetSeconds}s")
        return if (suffixParts.isNotEmpty()) {
            PlaybackErrorDiagnostics.sanitizeLogMessage("$base (${suffixParts.joinToString(", ")})")
        } else {
            PlaybackErrorDiagnostics.sanitizeLogMessage(base)
        }
    }

    fun formatTrackEvent(info: ActiveStreamInfo): String {
        val parts = ArrayList<String>(8)
        if (info.requestedQualityLabel.isNotBlank()) {
            parts.add("req=${info.requestedQualityLabel}")
        }
        if (info.playbackSource.isNotBlank()) parts.add(info.playbackSource)
        if (info.codec.isNotBlank()) parts.add(info.codec)
        info.bitrateKbps?.takeIf { it > 0 }?.let {
            parts.add(if (info.isTargetBitrate) "~${it}k" else "${it}k")
        }
        formatSampleRate(info.sampleRateHz, withSpace = false)?.let { parts.add(it) }
        info.channelCount?.takeIf { it > 0 }?.let { parts.add("${it}ch") }
        if (!info.cacheStatus.isNullOrBlank()) parts.add("cache=${info.cacheStatus.lowercase(Locale.US)}")
        if (info.offsetSeconds > 0L) parts.add("offset=${info.offsetSeconds}s")
        if (info.isFallback) parts.add("fallback")
        return PlaybackErrorDiagnostics.sanitizeLogMessage(parts.joinToString(" "))
    }
}

data class DiagnosticEvent(
    val timestampMs: Long,
    val tag: DiagnosticTag,
    val message: String,
    val displayMessage: String = DiagnosticEventFormatter.toDisplayMessage(tag, message)
)

/**
 * Formats sanitized technical diagnostic strings into concise, plain-English on-wrist summaries
 * while leaving [DiagnosticEvent.message] intact for detailed walk-log exports.
 */
object DiagnosticEventFormatter {
    private val EVICT_SUFFIX_REGEX = Regex("""\s*;\s*evictAll\b""")
    private val SWITCH_REGEX = Regex("""^Switch\s+(.+?)\s*->\s*(.+)$""")
    private val LOST_REGEX = Regex("""^Lost\s+(.+?)\s*->\s*(.+)$""")
    private val ONLINE_REGEX = Regex("""^Online:\s*([^\s(]+)(?:\s*\(validated\))?$""")
    private val VALIDATED_GAINED_REGEX = Regex("""^VALIDATED gained \(([^)]+)\)$""")
    private val VALIDATED_LOST_REGEX = Regex("""^VALIDATED lost \(([^)]+)\)$""")
    private val RETRYABLE_GAINED_REGEX = Regex("""^Retryable gained \(([^)]+)\)$""")
    private val RETESTING_DIRECT_REGEX = Regex("""^Retesting Direct \(on ([^)]+)\)$""")
    private val BUFFER_STALL_REGEX = Regex("""^Buffering stall (\d+)ms$""")
    private val ERR_REGEX = Regex("""^([a-z_]+)(?:\s+HTTP\s+(\d+))?\s+(ERROR_CODE_[A-Z0-9_]+)(?:\s+\(([^)]+)\))?$""")
    private val COLLAPSED_FLAPS_REGEX = Regex("""^(.+?)\s+\(collapsed (\d+) flaps?\)$""")
    private val OTA_CHECK_REGEX = Regex("""^(Bg )?[Cc]heck \(([^)]+)\)$""")
    private val OTA_FOUND_REGEX = Regex("""^(Bg )?[Ff]ound (v[^\s(]+).*$""")
    private val OTA_UP_TO_DATE_REGEX = Regex("""^(Bg )?[Uu]p to date.*$""")
    private val OTA_DL_WIFI_REGEX = Regex("""^DL (v[^\s]+) acquiring Wi-Fi$""")
    private val OTA_DL_VIA_REGEX = Regex("""^DL (v[^\s]+) via (.+)$""")

    fun toDisplayMessage(tag: DiagnosticTag, sanitizedMessage: String): String {
        val cleaned = sanitizedMessage.replace(EVICT_SUFFIX_REGEX, "").trim()
        if (cleaned.isEmpty()) return ""
        return when (tag) {
            DiagnosticTag.NET -> formatNet(cleaned)
            DiagnosticTag.OFFLOAD -> formatOffload(cleaned)
            DiagnosticTag.FOCUS -> formatFocus(cleaned)
            DiagnosticTag.BUF -> formatBuffer(cleaned)
            DiagnosticTag.ERR -> formatError(cleaned)
            DiagnosticTag.URL -> formatUrl(cleaned)
            DiagnosticTag.OTA -> formatOta(cleaned)
            DiagnosticTag.CFG -> cleaned
            DiagnosticTag.QUEUE -> cleaned
            DiagnosticTag.TRACK -> cleaned
        }
    }

    private fun formatNet(msg: String): String {
        SWITCH_REGEX.matchEntire(msg)?.let {
            return "Switched ${it.groupValues[1]} -> ${it.groupValues[2]}"
        }
        LOST_REGEX.matchEntire(msg)?.let {
            val from = it.groupValues[1]
            val to = it.groupValues[2]
            return if (to.equals("Offline", ignoreCase = true)) "Lost $from" else "Lost $from -> $to"
        }
        ONLINE_REGEX.matchEntire(msg)?.let {
            return "Connected via ${it.groupValues[1]}"
        }
        VALIDATED_GAINED_REGEX.matchEntire(msg)?.let {
            return "Connected via ${it.groupValues[1]}"
        }
        VALIDATED_LOST_REGEX.matchEntire(msg)?.let {
            return "Connection unstable (${it.groupValues[1]})"
        }
        RETRYABLE_GAINED_REGEX.matchEntire(msg)?.let {
            return "Network ready (${it.groupValues[1]})"
        }
        RETESTING_DIRECT_REGEX.matchEntire(msg)?.let {
            return "Checking direct (${it.groupValues[1]})"
        }
        return msg
    }

    private fun formatOffload(msg: String): String {
        val collapsedMatch = COLLAPSED_FLAPS_REGEX.matchEntire(msg)
        val coreMsg = collapsedMatch?.groupValues?.get(1) ?: msg
        val collapsedCount = collapsedMatch?.groupValues?.get(2)?.toIntOrNull() ?: 0
        val rawState = coreMsg
            .removePrefix("Offload:")
            .removePrefix("Low Power:")
            .trim()
            .lowercase(Locale.US)
        val label = when (rawState) {
            "active (dsp)", "active" -> "Low power: active"
            "sleeping" -> "Low power: sleeping"
            "waiting", "standby" -> "Low power: standby"
            "off" -> "Low power: off"
            "software" -> "Low power: software"
            else -> "Low power: $rawState"
        }
        return if (collapsedCount > 0) "$label ($collapsedCount flaps)" else label
    }

    private fun formatFocus(msg: String): String = when (msg.lowercase(Locale.US)) {
        "pause (user)" -> "Paused by you"
        "play (user)" -> "Playing"
        "pause (noisy)" -> "Paused (audio unplugged)"
        "pause (focus loss)" -> "Paused (other audio)"
        "play (focus loss)" -> "Playing"
        "pause (remote)" -> "Paused remotely"
        "play (remote)" -> "Started remotely"
        "pause (end of item)" -> "Track ended"
        "pause (suppressed)" -> "Paused (system)"
        else -> msg
    }

    private fun formatBuffer(msg: String): String {
        BUFFER_STALL_REGEX.matchEntire(msg)?.let { match ->
            val ms = match.groupValues[1].toLongOrNull() ?: return msg
            return if (ms >= 1_000L) {
                val secs = String.format(Locale.US, "%.1fs", ms / 1000.0)
                "Stalled ($secs)"
            } else {
                "Stalled (${ms} ms)"
            }
        }
        return msg
    }

    private fun formatError(msg: String): String {
        val match = ERR_REGEX.matchEntire(msg) ?: return msg
        val branch = match.groupValues[1]
        val httpCode = match.groupValues[2].takeIf { it.isNotBlank() }
        val errorCode = match.groupValues[3]
        val reason = httpCode?.let { "HTTP $it" } ?: when (errorCode) {
            "ERROR_CODE_IO_NETWORK_CONNECTION_FAILED" -> "no connection"
            "ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT" -> "timed out"
            "ERROR_CODE_IO_BAD_HTTP_STATUS" -> "server error"
            "ERROR_CODE_IO_READ_POSITION_OUT_OF_RANGE" -> "stream ended early"
            "ERROR_CODE_IO_UNSPECIFIED" -> "network error"
            "ERROR_CODE_PARSING_CONTAINER_MALFORMED",
            "ERROR_CODE_PARSING_MANIFEST_MALFORMED" -> "bad audio stream"
            "ERROR_CODE_DECODER_INIT_FAILED",
            "ERROR_CODE_DECODING_FAILED",
            "ERROR_CODE_DECODING_FORMAT_UNSUPPORTED" -> "audio decode error"
            "ERROR_CODE_AUDIO_TRACK_INIT_FAILED",
            "ERROR_CODE_AUDIO_TRACK_WRITE_FAILED" -> "audio output error"
            else -> errorCode.removePrefix("ERROR_CODE_").lowercase(Locale.US).replace('_', ' ')
        }
        return when (branch) {
            "direct_offset_retry", "direct_retry" -> "Retry failed ($reason)"
            "failover" -> "Switching server ($reason)"
            "transcode_session_refresh" -> "Refreshed stream ($reason)"
            "codec_fallback" -> "Switched format ($reason)"
            "network_wait" -> "Waiting ($reason)"
            "near_eof_advance" -> "Skipped near end ($reason)"
            "terminal" -> "Playback error ($reason)"
            else -> "$branch ($reason)"
        }
    }

    private fun formatUrl(msg: String): String = when {
        msg.startsWith("Direct upgrade ") -> "Upgraded to direct"
        msg.startsWith("Failover ") -> "Switched server"
        msg.startsWith("Origin ") -> "Server changed"
        else -> msg
    }

    private fun formatOta(msg: String): String {
        OTA_CHECK_REGEX.matchEntire(msg)?.let { match ->
            val label = if (match.groupValues[1].isNotEmpty()) "Auto-check" else "Checking updates"
            return "$label (${match.groupValues[2]})"
        }
        OTA_FOUND_REGEX.matchEntire(msg)?.let {
            return "Update found: ${it.groupValues[2]}"
        }
        OTA_UP_TO_DATE_REGEX.matchEntire(msg)?.let {
            return "Up to date"
        }
        OTA_DL_WIFI_REGEX.matchEntire(msg)?.let {
            return "Update ${it.groupValues[1]}: Wi-Fi"
        }
        OTA_DL_VIA_REGEX.matchEntire(msg)?.let {
            return "Downloading ${it.groupValues[1]} (${it.groupValues[2]})"
        }
        return when (msg) {
            "DL verify failed" -> "Update verify failed"
            else -> msg
        }
    }
}

/**
 * Produces a strictly sanitized plain-text walk log report for local Wi-Fi QR export.
 */
object WalkLogExportFormatter {
    fun formatWalkLogExport(
        versionName: String,
        versionCode: Int,
        exportedAtMs: Long,
        activeTransport: NetworkTransport,
        endpointHealth: EndpointHealth,
        streamQualityLabel: String,
        audioOffloadSettingEnabled: Boolean,
        audioOffloadRuntimeState: AudioOffloadRuntimeState,
        dataUsage: DataUsageSnapshot,
        streamCacheBytes: Long,
        pendingScrobbleCount: Int,
        pendingRatingCount: Int,
        chronologicalEvents: List<DiagnosticEvent>,
        activeStream: ActiveStreamInfo? = null
    ): String {
        val headerDateFormat = SimpleDateFormat("yyyy-MM-dd HH:mm:ss Z", Locale.US)
        val eventTimeFormat = SimpleDateFormat("HH:mm:ss.SSS", Locale.US)
        val serverMode = when {
            endpointHealth.type == EndpointType.OFFLINE || endpointHealth.activeUrl.isBlank() -> "Offline"
            endpointHealth.isRelay -> "Relay (${PlaybackErrorDiagnostics.safeHostForLog(endpointHealth.activeUrl)})"
            endpointHealth.type == EndpointType.LAN_HTTP || endpointHealth.type == EndpointType.LAN_HTTPS ->
                "Direct LAN (${PlaybackErrorDiagnostics.safeHostForLog(endpointHealth.activeUrl)})"
            else -> "Direct (${PlaybackErrorDiagnostics.safeHostForLog(endpointHealth.activeUrl)})"
        }
        val pendingTotal = pendingScrobbleCount + pendingRatingCount
        val lines = ArrayList<String>(chronologicalEvents.size + 20)

        lines.add("WristTunes Walk Log")
        lines.add("===================")
        lines.add("App Version: v$versionName ($versionCode)")
        lines.add("Exported: ${headerDateFormat.format(Date(exportedAtMs))}")
        lines.add("Transport: ${activeTransport.label}")
        lines.add("Server: $serverMode")
        lines.add("Stream Quality: $streamQualityLabel")
        lines.add("Active Stream: ${StreamTelemetryFormatter.formatHeaderSummary(activeStream)}")
        lines.add("Low Power Setting: ${if (audioOffloadSettingEnabled) "On" else "Off"}")
        lines.add("Low Power State: ${audioOffloadRuntimeState.label}")
        lines.add(
            "Data Usage: Wi-Fi ${FormatUtils.formatBytes(dataUsage.wifiBytes)}, " +
                "LTE ${FormatUtils.formatBytes(dataUsage.cellularBytes)}, " +
                "BT/Other ${FormatUtils.formatBytes(dataUsage.otherBytes)} " +
                "(Total ${FormatUtils.formatBytes(dataUsage.totalBytes)})"
        )
        lines.add("Direct Cache: ${FormatUtils.formatBytes(streamCacheBytes)} / 64.0 MB (Direct Play only)")
        lines.add("Pending Sync: $pendingTotal ($pendingScrobbleCount plays / $pendingRatingCount ratings)")
        lines.add("")
        lines.add("Events (${chronologicalEvents.size}, oldest first):")
        if (chronologicalEvents.isEmpty()) {
            lines.add("  (none recorded)")
        } else {
            for (event in chronologicalEvents) {
                val time = eventTimeFormat.format(Date(event.timestampMs))
                val summary = event.displayMessage
                val detail = event.message
                if (summary.isNotBlank() && !summary.equals(detail, ignoreCase = false)) {
                    lines.add("  $time [${event.tag.label}] $summary | $detail")
                } else {
                    lines.add("  $time [${event.tag.label}] $detail")
                }
            }
        }

        // Defense-in-depth: sanitize every emitted line so no token or query string can ever leak.
        return lines.joinToString(separator = "\n") { line ->
            if (line.isBlank()) "" else PlaybackErrorDiagnostics.sanitizeLogMessage(line)
        }
    }
}

/**
 * Lightweight, zero-disk-I/O in-memory diagnostics store exposed via `AppContainer`.
 * Every recorded event passes through [PlaybackErrorDiagnostics.sanitizeLogMessage] so tokens
 * and URL query strings can never enter the ring buffer.
 */
class PlaybackDiagnosticsStore(
    private val clockMs: () -> Long = { System.currentTimeMillis() },
    private val maxEvents: Int = MAX_EVENTS,
    private val offloadDebounceMs: Long = OFFLOAD_FLAP_DEBOUNCE_MS,
    private val offloadScope: CoroutineScope? = null
) {
    private val _activeTransport = MutableStateFlow(NetworkTransport.OFFLINE)
    val activeTransport: StateFlow<NetworkTransport> = _activeTransport.asStateFlow()

    private val _audioOffloadRuntimeState = MutableStateFlow(AudioOffloadRuntimeState.ENABLED_WAITING)
    val audioOffloadRuntimeState: StateFlow<AudioOffloadRuntimeState> =
        _audioOffloadRuntimeState.asStateFlow()

    private val _activeStream = MutableStateFlow<ActiveStreamInfo?>(null)
    val activeStream: StateFlow<ActiveStreamInfo?> = _activeStream.asStateFlow()

    private val offloadLogLock = Any()
    private var lastLoggedOffloadState: AudioOffloadRuntimeState? = null
    private var lastLoggedOffloadMs: Long = Long.MIN_VALUE
    private var suppressedOffloadFlaps: Int = 0
    private var pendingOffloadJob: Job? = null

    private val eventsLock = Any()
    private val eventsRing = ArrayDeque<DiagnosticEvent>(maxEvents.coerceAtLeast(1))
    private val _recentEvents = MutableStateFlow<List<DiagnosticEvent>>(emptyList())
    val recentEvents: StateFlow<List<DiagnosticEvent>> = _recentEvents.asStateFlow()

    fun updateTransport(transport: NetworkTransport) {
        _activeTransport.value = transport
    }

    fun updateActiveStream(info: ActiveStreamInfo?) {
        _activeStream.value = info
    }

    /**
     * Immediately updates the live Diagnostics UI offload state while debouncing/collapsing
     * sub-2-second `Standby <-> Sleeping` flaps using a single-shot coroutine timer (zero polling).
     */
    fun updateAudioOffloadState(
        state: AudioOffloadRuntimeState,
        logTransition: Boolean = true
    ) {
        val previous = _audioOffloadRuntimeState.value
        _audioOffloadRuntimeState.value = state
        if (!logTransition || previous == state) return

        val scope = offloadScope
        var immediateMessage: String? = null
        synchronized(offloadLogLock) {
            pendingOffloadJob?.cancel()
            pendingOffloadJob = null

            if (state == lastLoggedOffloadState) {
                suppressedOffloadFlaps++
                return
            }

            val now = clockMs()
            val shouldLogImmediately = state == AudioOffloadRuntimeState.OFF_BY_SETTING ||
                lastLoggedOffloadState == null ||
                (scope == null && (lastLoggedOffloadMs == Long.MIN_VALUE || now - lastLoggedOffloadMs >= offloadDebounceMs))

            if (shouldLogImmediately) {
                immediateMessage = formatAndCommitOffloadLocked(state, now)
            } else if (scope != null) {
                val targetState = state
                var spawned: Job? = null
                spawned = scope.launch {
                    delay(offloadDebounceMs.coerceAtLeast(0L))
                    val committedMessage = synchronized(offloadLogLock) {
                        if (pendingOffloadJob !== spawned) return@synchronized null
                        pendingOffloadJob = null
                        if (_audioOffloadRuntimeState.value != targetState || targetState == lastLoggedOffloadState) {
                            suppressedOffloadFlaps++
                            return@synchronized null
                        }
                        formatAndCommitOffloadLocked(targetState, clockMs())
                    }
                    if (committedMessage != null) {
                        record(DiagnosticTag.OFFLOAD, committedMessage)
                    }
                }
                pendingOffloadJob = spawned
            } else {
                suppressedOffloadFlaps++
            }
        }
        if (immediateMessage != null) {
            record(DiagnosticTag.OFFLOAD, immediateMessage)
        }
    }

    private fun formatAndCommitOffloadLocked(
        state: AudioOffloadRuntimeState,
        timestampMs: Long
    ): String {
        val flaps = suppressedOffloadFlaps
        suppressedOffloadFlaps = 0
        lastLoggedOffloadState = state
        lastLoggedOffloadMs = timestampMs
        return if (flaps > 0) {
            val word = if (flaps == 1) "flap" else "flaps"
            "Offload: ${state.label} (collapsed $flaps $word)"
        } else {
            "Offload: ${state.label}"
        }
    }

    fun record(tag: DiagnosticTag, rawMessage: String) {
        val sanitized = PlaybackErrorDiagnostics.sanitizeLogMessage(rawMessage)
        if (sanitized.isEmpty()) return
        val event = DiagnosticEvent(
            timestampMs = clockMs(),
            tag = tag,
            message = sanitized
        )
        synchronized(eventsLock) {
            if (eventsRing.size >= maxEvents) {
                eventsRing.removeFirst()
            }
            eventsRing.addLast(event)
            _recentEvents.value = eventsRing.asReversed().toList()
        }
    }

    fun eventsChronological(): List<DiagnosticEvent> = synchronized(eventsLock) {
        eventsRing.toList()
    }

    fun recordUrlChange(label: String, fromUrl: String?, toUrl: String) {
        val toHost = PlaybackErrorDiagnostics.safeHostForLog(toUrl)
        val summary = if (!fromUrl.isNullOrBlank()) {
            val fromHost = PlaybackErrorDiagnostics.safeHostForLog(fromUrl)
            "$label $fromHost -> $toHost"
        } else {
            "$label $toHost"
        }
        record(DiagnosticTag.URL, summary)
    }

    companion object {
        const val MAX_EVENTS = 200
        const val ON_WRIST_MAX_EVENTS = 20
        const val OFFLOAD_FLAP_DEBOUNCE_MS = 2_000L
    }
}
