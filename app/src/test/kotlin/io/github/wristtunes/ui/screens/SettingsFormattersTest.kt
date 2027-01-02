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
import io.github.wristtunes.ui.state.OfflineStorageUiState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SettingsFormattersTest {

    private val sampleRelease = AvailableUpdate(
        tagName = "v0.9.14",
        versionName = "0.9.14",
        title = "WristTunes v0.9.14",
        releaseNotes = "Bug fixes",
        publishedAt = "2026-12-30T00:00:00Z",
        apkName = "wrist-tunes-v0.9.14.apk",
        apkUrl = "https://example.invalid/wrist-tunes-v0.9.14.apk",
        apkSizeBytes = (12.4 * 1024 * 1024).toLong()
    )

    @Test
    fun `update pill formatter produces concise single-line copy across all states`() {
        val idleHub = UpdatePillFormatter.format(UpdateState.Idle, null, "0.9.13", forHub = true)
        assertEquals("App Updates", idleHub.title)
        assertEquals("v0.9.13", idleHub.subtitle)

        val idleScreen = UpdatePillFormatter.format(UpdateState.Idle, null, "0.9.13", forHub = false)
        assertEquals("Check Updates", idleScreen.title)
        assertEquals("v0.9.13", idleScreen.subtitle)

        val upToDate = UpdatePillFormatter.format(
            UpdateState.UpToDate("0.9.13"),
            null,
            "0.9.13",
            forHub = true
        )
        assertEquals("App Updates", upToDate.title)
        assertEquals("v0.9.13 · Up to date", upToDate.subtitle)

        val checking = UpdatePillFormatter.format(UpdateState.Checking, null, "0.9.13")
        assertEquals("Checking…", checking.title)
        assertEquals("v0.9.13", checking.subtitle)
        assertTrue(checking.isBusy)
        assertFalse(checking.showDeterminateProgress)

        val wifi = UpdatePillFormatter.format(
            UpdateState.Downloading(sampleRelease, progress = 0f, isAcquiringWifi = true),
            sampleRelease,
            "0.9.13"
        )
        assertEquals("Connecting Wi-Fi", wifi.title)
        assertEquals("v0.9.14", wifi.subtitle)
        assertTrue(wifi.isBusy)
        assertFalse(wifi.showDeterminateProgress)

        val downloading = UpdatePillFormatter.format(
            UpdateState.Downloading(sampleRelease, progress = 0.42f, transportLabel = "Wi-Fi"),
            sampleRelease,
            "0.9.13"
        )
        assertEquals("Updating 42%", downloading.title)
        assertEquals("v0.9.14 · Wi-Fi", downloading.subtitle)
        assertTrue(downloading.showDeterminateProgress)
        assertEquals(0.42f, downloading.progress, 0.001f)

        val clampedLow = UpdatePillFormatter.format(
            UpdateState.Downloading(sampleRelease, progress = -0.3f, transportLabel = null),
            sampleRelease,
            "0.9.13"
        )
        assertEquals("Updating 0%", clampedLow.title)
        assertEquals("v0.9.14", clampedLow.subtitle)
        assertEquals(0f, clampedLow.progress, 0.001f)

        val clampedHigh = UpdatePillFormatter.format(
            UpdateState.Downloading(sampleRelease, progress = 1.8f, transportLabel = "LTE"),
            sampleRelease,
            "0.9.13"
        )
        assertEquals("Updating 100%", clampedHigh.title)
        assertEquals("v0.9.14 · LTE", clampedHigh.subtitle)
        assertEquals(1f, clampedHigh.progress, 0.001f)

        val committing = UpdatePillFormatter.format(UpdateState.Committing, sampleRelease, "0.9.13")
        assertEquals("Installing…", committing.title)
        assertEquals("v0.9.14", committing.subtitle)
        assertTrue(committing.isBusy)

        val confirm = UpdatePillFormatter.format(
            UpdateState.AwaitingUserConfirmation,
            sampleRelease,
            "0.9.13"
        )
        assertEquals("Confirm Install", confirm.title)
        assertEquals("v0.9.14", confirm.subtitle)
        assertTrue(confirm.isPrimary)

        val permScreen = UpdatePillFormatter.format(
            UpdateState.RequiresPermission,
            sampleRelease,
            "0.9.13",
            forHub = false
        )
        assertEquals("Allow Installs", permScreen.title)
        assertEquals("Tap to allow", permScreen.subtitle)
        assertTrue(permScreen.isError)

        val permHub = UpdatePillFormatter.format(
            UpdateState.RequiresPermission,
            sampleRelease,
            "0.9.13",
            forHub = true
        )
        assertEquals("App Updates", permHub.title)
        assertEquals("Permission needed", permHub.subtitle)
        assertTrue(permHub.isError)

        val sigError = UpdatePillFormatter.format(
            UpdateState.Error("mismatch", isSignatureMismatch = true),
            sampleRelease,
            "0.9.13",
            forHub = false
        )
        assertEquals("Update Failed", sigError.title)
        assertEquals("Key mismatch", sigError.subtitle)
        assertTrue(sigError.isError)

        val genErrorHub = UpdatePillFormatter.format(
            UpdateState.Error("timeout"),
            null,
            "0.9.13",
            forHub = true
        )
        assertEquals("App Updates", genErrorHub.title)
        assertEquals("Check failed", genErrorHub.subtitle)
        assertTrue(genErrorHub.isError)

        val availableHub = UpdatePillFormatter.format(
            UpdateState.UpdateAvailable(sampleRelease),
            sampleRelease,
            "0.9.13",
            forHub = true
        )
        assertEquals("Update v0.9.14", availableHub.title)
        assertEquals("12.4 MB ready", availableHub.subtitle)
        assertTrue(availableHub.isPrimary)

        val availableNoSize = UpdatePillFormatter.format(
            UpdateState.UpdateAvailable(sampleRelease.copy(apkSizeBytes = 0L)),
            sampleRelease.copy(apkSizeBytes = 0L),
            "0.9.13",
            forHub = false
        )
        assertEquals("Update v0.9.14", availableNoSize.title)
        assertEquals("v0.9.13 → v0.9.14", availableNoSize.subtitle)
        assertTrue(availableNoSize.isPrimary)

        val allCopies = listOf(
            idleHub, idleScreen, upToDate, checking, wifi, downloading,
            clampedLow, clampedHigh, committing, confirm, permScreen, permHub, sigError,
            genErrorHub, availableHub, availableNoSize
        )
        allCopies.forEach { copy ->
            assertTrue("Title too long (${copy.title.length}): ${copy.title}", copy.title.length <= 18)
            assertTrue("Subtitle too long (${copy.subtitle.length}): ${copy.subtitle}", copy.subtitle.length <= 22)
        }
    }

    @Test
    fun `offline sync pill formatter clamps counts and progress concisely`() {
        val active = OfflineSyncPillFormatter.format(
            DownloadQueueState(
                isDownloading = true,
                completedCount = 2,
                totalCount = 6,
                activeProgress = 0.45f
            )
        )
        assertEquals("Syncing 3/6", active.title)
        assertEquals("45% · Cancel", active.subtitle)
        assertEquals(0.45f, active.progress, 0.001f)

        val clamped = OfflineSyncPillFormatter.format(
            DownloadQueueState(
                isDownloading = true,
                completedCount = 5,
                totalCount = 0,
                activeProgress = 1.6f
            )
        )
        assertEquals("Syncing 1/1", clamped.title)
        assertEquals("100% · Cancel", clamped.subtitle)
        assertEquals(1f, clamped.progress, 0.001f)
    }

    @Test
    fun `settings summary formatters produce compact hub labels`() {
        assertEquals(
            "128k · Low Power",
            SettingsSummaryFormatter.playbackSummary(
                AppSettings(streamQuality = StreamQuality.EFFICIENT, audioOffloadEnabled = true)
            )
        )
        assertEquals(
            "192k · Standard",
            SettingsSummaryFormatter.playbackSummary(
                AppSettings(streamQuality = StreamQuality.HIGH, audioOffloadEnabled = false)
            )
        )
        assertEquals(
            "Original · Low Power",
            SettingsSummaryFormatter.playbackSummary(
                AppSettings(streamQuality = StreamQuality.ORIGINAL, audioOffloadEnabled = true)
            )
        )

        assertEquals(
            "Autumn · Wave",
            SettingsSummaryFormatter.appearanceSummary(
                AppSettings(accentColor = AccentColor.AUTUMN_ORANGE, progressRingStyle = ProgressRingStyle.WAVE_RING)
            )
        )
        assertEquals(
            "Emerald · Minimal",
            SettingsSummaryFormatter.appearanceSummary(
                AppSettings(accentColor = AccentColor.EMERALD, progressRingStyle = ProgressRingStyle.MINIMAL_RING)
            )
        )

        assertEquals("No downloads", SettingsSummaryFormatter.storageSummary(OfflineStorageUiState()))
        assertEquals(
            "4.9 MB offline",
            SettingsSummaryFormatter.storageSummary(
                OfflineStorageUiState(usedBytes = (4.9 * 1024 * 1024).toLong(), trackCount = 3)
            )
        )
        assertEquals(
            "2 saved",
            SettingsSummaryFormatter.storageSummary(
                OfflineStorageUiState(usedBytes = 0L, trackCount = 2)
            )
        )

        assertEquals(
            "Offline",
            SettingsSummaryFormatter.diagnosticsSummary(
                NetworkTransport.OFFLINE,
                EndpointHealth(EndpointType.DIRECT_REMOTE_HTTPS, "https://example.invalid")
            )
        )
        assertEquals(
            "Wi-Fi · Direct",
            SettingsSummaryFormatter.diagnosticsSummary(
                NetworkTransport.WIFI,
                EndpointHealth(EndpointType.DIRECT_REMOTE_HTTPS, "https://example.invalid")
            )
        )
        assertEquals(
            "Wi-Fi · LAN",
            SettingsSummaryFormatter.diagnosticsSummary(
                NetworkTransport.WIFI,
                EndpointHealth(EndpointType.LAN_HTTP, "http://192.168.1.5:32400")
            )
        )
        assertEquals(
            "LTE · Relay",
            SettingsSummaryFormatter.diagnosticsSummary(
                NetworkTransport.CELLULAR,
                EndpointHealth(EndpointType.RELAY, "https://example.plex.direct")
            )
        )

        assertEquals("Not connected", SettingsSummaryFormatter.serverSummary(AppSettings()))
        assertEquals(
            "Home Server",
            SettingsSummaryFormatter.serverSummary(AppSettings(activeServerName = "Home Server"))
        )

        assertEquals("Testing…", SettingsSummaryFormatter.retestDirectLabel(true))
        assertEquals("Retest Direct", SettingsSummaryFormatter.retestDirectLabel(false))
        assertEquals("Testing…", SettingsSummaryFormatter.relayRetestLabel(true))
        assertEquals("Retest", SettingsSummaryFormatter.relayRetestLabel(false))
    }

    @Test
    fun `clampProgressFraction clamps bounds and non-finite values cleanly`() {
        assertEquals(0f, clampProgressFraction(0f), 0.0001f)
        assertEquals(0.01f, clampProgressFraction(0.01f), 0.0001f)
        assertEquals(0.5f, clampProgressFraction(0.5f), 0.0001f)
        assertEquals(0.99f, clampProgressFraction(0.99f), 0.0001f)
        assertEquals(1f, clampProgressFraction(1f), 0.0001f)
        assertEquals(0f, clampProgressFraction(-0.25f), 0.0001f)
        assertEquals(1f, clampProgressFraction(1.75f), 0.0001f)
        assertEquals(0f, clampProgressFraction(Float.NaN), 0.0001f)
        assertEquals(0f, clampProgressFraction(Float.POSITIVE_INFINITY), 0.0001f)
        assertEquals(0f, clampProgressFraction(Float.NEGATIVE_INFINITY), 0.0001f)
    }

    @Test
    fun `download pill formatters preserve 1 to 99 percent and guard non-finite progress`() {
        listOf(0f to 0, 0.01f to 1, 0.5f to 50, 0.99f to 99, 1f to 100).forEach { (fraction, pct) ->
            val updateCopy = UpdatePillFormatter.format(
                UpdateState.Downloading(sampleRelease, progress = fraction, transportLabel = "Wi-Fi"),
                sampleRelease,
                "1.1.3"
            )
            assertEquals("Updating $pct%", updateCopy.title)
            assertEquals(fraction, updateCopy.progress, 0.0001f)
            assertTrue(updateCopy.showDeterminateProgress)

            val syncCopy = OfflineSyncPillFormatter.format(
                DownloadQueueState(isDownloading = true, completedCount = 0, totalCount = 3, activeProgress = fraction)
            )
            assertEquals("$pct% · Cancel", syncCopy.subtitle)
            assertEquals(fraction, syncCopy.progress, 0.0001f)
        }

        val nanUpdate = UpdatePillFormatter.format(
            UpdateState.Downloading(sampleRelease, progress = Float.NaN, transportLabel = "Wi-Fi"),
            sampleRelease,
            "1.1.3"
        )
        assertEquals("Updating 0%", nanUpdate.title)
        assertEquals(0f, nanUpdate.progress, 0.0001f)

        val nanSync = OfflineSyncPillFormatter.format(
            DownloadQueueState(isDownloading = true, completedCount = 0, totalCount = 2, activeProgress = Float.NaN)
        )
        assertEquals("0% · Cancel", nanSync.subtitle)
        assertEquals(0f, nanSync.progress, 0.0001f)
    }

    @Test
    fun `storage and cache copy formatters describe wifi only lte warning and direct cache clearly`() {
        assertEquals("Block LTE downloads", StorageSettingsCopyFormatter.wifiOnlySubtitle(true))
        assertEquals("Allow LTE downloads", StorageSettingsCopyFormatter.wifiOnlySubtitle(false))

        assertEquals("Large LTE Downloads", StorageSettingsCopyFormatter.largeLteDownloadsTitle())
        assertEquals(
            "Off while Wi-Fi Only is on",
            StorageSettingsCopyFormatter.largeLteDownloadsSubtitle(wifiOnly = true, warnEnabled = true)
        )
        assertEquals(
            "Off while Wi-Fi Only is on",
            StorageSettingsCopyFormatter.largeLteDownloadsSubtitle(wifiOnly = true, warnEnabled = false)
        )
        assertEquals(
            "Ask for 16+ tracks",
            StorageSettingsCopyFormatter.largeLteDownloadsSubtitle(wifiOnly = false, warnEnabled = true)
        )
        assertEquals(
            "Download without asking",
            StorageSettingsCopyFormatter.largeLteDownloadsSubtitle(wifiOnly = false, warnEnabled = false)
        )

        assertEquals("Direct Cache", StorageSettingsCopyFormatter.directCacheLabel())
        assertEquals("0 B / 64 MB", StorageSettingsCopyFormatter.formatDirectCacheUsage(0L))
        assertEquals("Direct only", StorageSettingsCopyFormatter.formatDirectCacheUsage(0L, isLiveTranscode = true))
        assertEquals(
            "58.3 / 64 MB",
            StorageSettingsCopyFormatter.formatDirectCacheUsage((58.3 * 1024 * 1024).toLong(), isLiveTranscode = true)
        )
        assertEquals("512 KB / 64 MB", StorageSettingsCopyFormatter.formatDirectCacheUsage(512L * 1024L))
        assertEquals("1 / 64 MB", StorageSettingsCopyFormatter.formatDirectCacheUsage(1024L * 1024L))
        assertEquals("39.8 / 64 MB", StorageSettingsCopyFormatter.formatDirectCacheUsage((39.8 * 1024 * 1024).toLong()))
        assertEquals("64 / 64 MB", StorageSettingsCopyFormatter.formatDirectCacheUsage(64L * 1024L * 1024L))
        assertEquals("Direct play · 0 B", StorageSettingsCopyFormatter.clearCacheSubtitle(0L))
        assertEquals("Clear direct cache?", StorageSettingsCopyFormatter.clearCacheDialogTitle())
        assertTrue(StorageSettingsCopyFormatter.clearCacheDialogMessage(0L).contains("Direct Play streams"))
        assertTrue(StorageSettingsCopyFormatter.clearCacheDialogMessage(0L).contains("Downloads stay saved"))
    }

    @Test
    fun `stream quality feedback formatter matches active and idle toast copy`() {
        assertEquals("Original · next track", StreamQualityFeedbackFormatter.formatToast(StreamQuality.ORIGINAL, hasActiveQueue = true))
        assertEquals("192 kbps · next track", StreamQualityFeedbackFormatter.formatToast(StreamQuality.HIGH, hasActiveQueue = true))
        assertEquals("128 kbps · next track", StreamQualityFeedbackFormatter.formatToast(StreamQuality.EFFICIENT, hasActiveQueue = true))

        assertEquals("Original", StreamQualityFeedbackFormatter.formatToast(StreamQuality.ORIGINAL, hasActiveQueue = false))
        assertEquals("192 kbps", StreamQualityFeedbackFormatter.formatToast(StreamQuality.HIGH, hasActiveQueue = false))
        assertEquals("128 kbps", StreamQualityFeedbackFormatter.formatToast(StreamQuality.EFFICIENT, hasActiveQueue = false))
    }
}
