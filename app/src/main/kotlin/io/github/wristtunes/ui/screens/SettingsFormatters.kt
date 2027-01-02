package io.github.wristtunes.ui.screens

import io.github.wristtunes.data.api.EndpointHealth
import io.github.wristtunes.data.api.EndpointType
import io.github.wristtunes.data.model.AccentColor
import io.github.wristtunes.data.model.AppSettings
import io.github.wristtunes.data.model.ProgressRingStyle
import io.github.wristtunes.data.model.StreamQuality
import io.github.wristtunes.data.network.NetworkTransport
import io.github.wristtunes.data.offline.DownloadQueueState
import io.github.wristtunes.data.update.AvailableUpdate
import io.github.wristtunes.data.update.UpdateState
import io.github.wristtunes.playback.StreamCacheManager
import io.github.wristtunes.ui.state.OfflineStorageUiState
import io.github.wristtunes.ui.util.FormatUtils
import java.util.Locale

data class UpdatePillCopy(
    val title: String,
    val subtitle: String,
    val isPrimary: Boolean = false,
    val isBusy: Boolean = false,
    val isError: Boolean = false,
    val showDeterminateProgress: Boolean = false,
    val progress: Float = 0f
)

data class OfflineSyncPillCopy(
    val title: String,
    val subtitle: String,
    val progress: Float
)

/**
 * Pure, JVM-testable formatters that keep Wear OS status pills strictly single-line
 * with zero vertical height-jumps during active downloads, Wi-Fi handoffs, or probes.
 */
object UpdatePillFormatter {
    fun format(
        updateState: UpdateState,
        availableUpdate: AvailableUpdate?,
        installedVersion: String,
        apkSizeLabel: String? = availableUpdate
            ?.takeIf { it.apkSizeBytes > 0L }
            ?.let { FormatUtils.formatBytes(it.apkSizeBytes) },
        forHub: Boolean = false
    ): UpdatePillCopy = when (updateState) {
        is UpdateState.Checking -> UpdatePillCopy(
            title = "Checking…",
            subtitle = "v$installedVersion",
            isBusy = true
        )

        is UpdateState.Downloading -> {
            val clampedProgress = clampProgressFraction(updateState.progress)
            val pct = (clampedProgress * 100f).toInt().coerceIn(0, 100)
            val version = "v${updateState.release.versionName}"
            if (updateState.isAcquiringWifi) {
                UpdatePillCopy(
                    title = "Connecting Wi-Fi",
                    subtitle = version,
                    isBusy = true
                )
            } else {
                val transport = updateState.transportLabel?.takeIf { it.isNotBlank() }
                UpdatePillCopy(
                    title = "Updating $pct%",
                    subtitle = if (transport != null) "$version · $transport" else version,
                    isBusy = true,
                    showDeterminateProgress = true,
                    progress = clampedProgress
                )
            }
        }

        is UpdateState.Committing -> UpdatePillCopy(
            title = "Installing…",
            subtitle = availableUpdate?.let { "v${it.versionName}" } ?: "v$installedVersion",
            isBusy = true
        )

        is UpdateState.AwaitingUserConfirmation -> UpdatePillCopy(
            title = "Confirm Install",
            subtitle = availableUpdate?.let { "v${it.versionName}" } ?: "System prompt",
            isPrimary = true
        )

        is UpdateState.RequiresPermission -> UpdatePillCopy(
            title = if (forHub) "App Updates" else "Allow Installs",
            subtitle = if (forHub) "Permission needed" else "Tap to allow",
            isError = true
        )

        is UpdateState.Error -> UpdatePillCopy(
            title = if (forHub) "App Updates" else "Update Failed",
            subtitle = when {
                updateState.isSignatureMismatch -> "Key mismatch"
                forHub -> "Check failed"
                else -> "Tap to retry"
            },
            isError = true
        )

        else -> when {
            availableUpdate != null -> UpdatePillCopy(
                title = "Update v${availableUpdate.versionName}",
                subtitle = if (forHub) {
                    apkSizeLabel?.let { "$it ready" } ?: "Tap to view"
                } else {
                    apkSizeLabel?.let { "$it · v$installedVersion" }
                        ?: "v$installedVersion → v${availableUpdate.versionName}"
                },
                isPrimary = true
            )

            updateState is UpdateState.UpToDate -> UpdatePillCopy(
                title = if (forHub) "App Updates" else "Check Updates",
                subtitle = "v${updateState.currentVersion} · Up to date"
            )

            else -> UpdatePillCopy(
                title = if (forHub) "App Updates" else "Check Updates",
                subtitle = "v$installedVersion"
            )
        }
    }
}

object OfflineSyncPillFormatter {
    fun format(downloadState: DownloadQueueState): OfflineSyncPillCopy {
        val total = downloadState.totalCount.coerceAtLeast(1)
        val currentIdx = (downloadState.completedCount + 1).coerceAtMost(total)
        val clampedProgress = clampProgressFraction(downloadState.activeProgress)
        val pct = (clampedProgress * 100f).toInt().coerceIn(0, 100)
        return OfflineSyncPillCopy(
            title = "Syncing $currentIdx/$total",
            subtitle = "$pct% · Cancel",
            progress = clampedProgress
        )
    }
}

object SettingsSummaryFormatter {
    fun playbackSummary(settings: AppSettings): String {
        val quality = when (settings.streamQuality) {
            StreamQuality.EFFICIENT -> "128k"
            StreamQuality.HIGH -> "192k"
            StreamQuality.ORIGINAL -> "Original"
        }
        val offload = if (settings.audioOffloadEnabled) "Low Power" else "Standard"
        return "$quality · $offload"
    }

    fun appearanceSummary(settings: AppSettings): String {
        val accent = when (settings.accentColor) {
            AccentColor.AUTUMN_ORANGE -> "Autumn"
            AccentColor.CORAL -> "Coral"
            AccentColor.EMERALD -> "Emerald"
            AccentColor.SKY -> "Sky"
            AccentColor.VIOLET -> "Violet"
            AccentColor.AQUA -> "Aqua"
        }
        val ring = when (settings.progressRingStyle) {
            ProgressRingStyle.CLASSIC_DOT -> "Dot"
            ProgressRingStyle.CLASSIC_FLAT -> "Flat"
            ProgressRingStyle.MINIMAL_RING -> "Minimal"
            ProgressRingStyle.WAVE_RING -> "Wave"
        }
        return "$accent · $ring"
    }

    fun storageSummary(storage: OfflineStorageUiState): String = when {
        storage.usedBytes > 0L -> "${FormatUtils.formatBytes(storage.usedBytes)} offline"
        storage.trackCount > 0 -> "${FormatUtils.formatCount(storage.trackCount)} saved"
        else -> "No downloads"
    }

    fun diagnosticsSummary(
        transport: NetworkTransport,
        endpointHealth: EndpointHealth
    ): String {
        if (transport == NetworkTransport.OFFLINE) return "Offline"
        val endpoint = when (endpointHealth.type) {
            EndpointType.RELAY -> "Relay"
            EndpointType.LAN_HTTPS, EndpointType.LAN_HTTP -> "LAN"
            EndpointType.DIRECT_REMOTE_HTTPS, EndpointType.DIRECT_REMOTE_HTTP -> "Direct"
            EndpointType.OFFLINE -> return transport.label
        }
        return "${transport.label} · $endpoint"
    }

    fun serverSummary(settings: AppSettings): String =
        settings.activeServerName.ifBlank { "Not connected" }

    fun retestDirectLabel(isRetesting: Boolean): String =
        if (isRetesting) "Testing…" else "Retest Direct"

    fun relayRetestLabel(isRetesting: Boolean): String =
        if (isRetesting) "Testing…" else "Retest"
}

object StorageSettingsCopyFormatter {
    fun wifiOnlySubtitle(wifiOnly: Boolean): String =
        if (wifiOnly) "Block LTE downloads" else "Allow LTE downloads"

    fun largeLteDownloadsTitle(): String = "Large LTE Downloads"

    fun largeLteDownloadsSubtitle(wifiOnly: Boolean, warnEnabled: Boolean): String = when {
        wifiOnly -> "Off while Wi-Fi Only is on"
        warnEnabled -> "Ask for 16+ tracks"
        else -> "Download without asking"
    }

    fun directCacheLabel(): String = "Direct Cache"

    /**
     * Compact cache usage label (e.g. `"58.3 / 64 MB"`, `"0 B / 64 MB"`, or `"Direct only"`
     * when `0 B` during an active live transcode) so watch cards stay strictly single-line.
     */
    fun formatDirectCacheUsage(
        cacheBytes: Long,
        maxBytes: Long = StreamCacheManager.MAX_CACHE_BYTES,
        isLiveTranscode: Boolean = false
    ): String {
        val safeUsed = cacheBytes.coerceAtLeast(0L)
        if (safeUsed == 0L && isLiveTranscode) return "Direct only"
        val safeMax = maxBytes.coerceAtLeast(1L)
        val mb = 1024.0 * 1024.0
        val maxMbText = if (safeMax >= mb) {
            "${String.format(Locale.US, "%.1f", safeMax / mb).removeSuffix(".0")} MB"
        } else {
            FormatUtils.formatBytes(safeMax)
        }
        val usedText = if (safeUsed >= mb) {
            String.format(Locale.US, "%.1f", safeUsed / mb).removeSuffix(".0")
        } else {
            FormatUtils.formatBytes(safeUsed)
        }
        return "$usedText / $maxMbText"
    }

    fun clearCacheSubtitle(cacheBytes: Long): String =
        "Direct play · ${FormatUtils.formatBytes(cacheBytes)}"

    fun clearCacheDialogTitle(): String = "Clear direct cache?"

    fun clearCacheDialogMessage(cacheBytes: Long): String =
        "Clears ${FormatUtils.formatBytes(cacheBytes)} of cached Direct Play streams. Downloads stay saved."
}

object StreamQualityFeedbackFormatter {
    fun formatQualityShortLabel(quality: StreamQuality): String = when (quality) {
        StreamQuality.ORIGINAL -> "Original"
        StreamQuality.HIGH -> "192 kbps"
        StreamQuality.EFFICIENT -> "128 kbps"
    }

    fun formatToast(quality: StreamQuality, hasActiveQueue: Boolean): String {
        val base = formatQualityShortLabel(quality)
        return if (hasActiveQueue) "$base · next track" else base
    }
}
