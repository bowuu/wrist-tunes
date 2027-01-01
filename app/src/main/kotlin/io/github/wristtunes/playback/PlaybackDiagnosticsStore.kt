package io.github.wristtunes.playback

import io.github.wristtunes.data.api.EndpointHealth
import io.github.wristtunes.data.api.EndpointType
import io.github.wristtunes.data.network.DataUsageSnapshot
import io.github.wristtunes.data.network.NetworkTransport
import io.github.wristtunes.ui.util.FormatUtils
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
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
    OTA("OTA")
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
    private val ERR_REGEX = Regex("""^([a-z_]+)(?:\s+HTTP\s+(\d+))?\s+(ERROR_CODE_[A-Z0-9_]+)$""")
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
        val rawState = msg
            .removePrefix("Offload:")
            .removePrefix("Low Power:")
            .trim()
            .lowercase(Locale.US)
        return when (rawState) {
            "active (dsp)", "active" -> "Low power: active"
            "sleeping" -> "Low power: sleeping"
            "waiting", "standby" -> "Low power: standby"
            "off" -> "Low power: off"
            "software" -> "Low power: software"
            else -> "Low power: $rawState"
        }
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
        chronologicalEvents: List<DiagnosticEvent>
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
        val lines = ArrayList<String>(chronologicalEvents.size + 18)

        lines.add("WristTunes Walk Log")
        lines.add("===================")
        lines.add("App Version: v$versionName ($versionCode)")
        lines.add("Exported: ${headerDateFormat.format(Date(exportedAtMs))}")
        lines.add("Transport: ${activeTransport.label}")
        lines.add("Server: $serverMode")
        lines.add("Stream Quality: $streamQualityLabel")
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
    private val maxEvents: Int = MAX_EVENTS
) {
    private val _activeTransport = MutableStateFlow(NetworkTransport.OFFLINE)
    val activeTransport: StateFlow<NetworkTransport> = _activeTransport.asStateFlow()

    private val _audioOffloadRuntimeState = MutableStateFlow(AudioOffloadRuntimeState.ENABLED_WAITING)
    val audioOffloadRuntimeState: StateFlow<AudioOffloadRuntimeState> =
        _audioOffloadRuntimeState.asStateFlow()

    private val eventsLock = Any()
    private val eventsRing = ArrayDeque<DiagnosticEvent>(maxEvents.coerceAtLeast(1))
    private val _recentEvents = MutableStateFlow<List<DiagnosticEvent>>(emptyList())
    val recentEvents: StateFlow<List<DiagnosticEvent>> = _recentEvents.asStateFlow()

    fun updateTransport(transport: NetworkTransport) {
        _activeTransport.value = transport
    }

    fun updateAudioOffloadState(
        state: AudioOffloadRuntimeState,
        logTransition: Boolean = true
    ) {
        val previous = _audioOffloadRuntimeState.value
        _audioOffloadRuntimeState.value = state
        if (logTransition && previous != state) {
            record(DiagnosticTag.OFFLOAD, "Offload: ${state.label}")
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
        const val MAX_EVENTS = 120
        const val ON_WRIST_MAX_EVENTS = 20
    }
}
