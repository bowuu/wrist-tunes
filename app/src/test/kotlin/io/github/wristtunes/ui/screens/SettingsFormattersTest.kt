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
}
