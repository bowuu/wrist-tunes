package io.github.wristtunes.playback

import io.github.wristtunes.data.model.MediaTrack
import io.github.wristtunes.data.model.StreamQuality
import io.github.wristtunes.data.offline.LocalTrackRecord
import io.github.wristtunes.data.offline.OfflineTrackLookup
import io.github.wristtunes.data.offline.OfflineTrackResolver
import io.github.wristtunes.data.offline.ResolvedPlaybackSource
import io.github.wristtunes.tile.SurfaceUpdateThrottler
import io.github.wristtunes.tile.WristTunesTileService
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PlaybackResumptionTest {

    private fun track(
        key: String,
        durationMs: Long = 180_000L,
        localFilePath: String? = null
    ) = MediaTrack(
        ratingKey = key,
        title = "Track $key",
        artist = "Artist",
        album = "Album",
        durationMs = durationMs,
        partKey = "/library/parts/$key/file.flac",
        container = "flac",
        audioCodec = "flac",
        bitrateKbps = 900,
        localFilePath = localFilePath
    )

    @Test
    fun `resumes offline file queue with exact position and zero network`() = runTest {
        val localA = "/files/offline_music/1.ogg"
        val localB = "/files/offline_music/2.ogg"
        val resolver = OfflineTrackResolver(
            lookup = OfflineTrackLookup { key ->
                when (key) {
                    "1" -> LocalTrackRecord(localA, null)
                    "2" -> LocalTrackRecord(localB, null)
                    else -> null
                }
            },
            fileExists = { it == localA || it == localB }
        )
        val snapshot = SavedPlaybackSnapshot(
            items = listOf(track("1"), track("2")),
            currentIndex = 1,
            positionMs = 42_500L,
            shuffleMode = true,
            repeatMode = 2,
            offlineOnly = true
        )

        val plan = PlaybackResumptionPlanner.buildPlan(
            snapshot = snapshot,
            fallbackOfflineTracks = emptyList(),
            resolver = resolver,
            baseUrl = "",
            streamQuality = StreamQuality.HIGH,
            clientIdentifier = "watch-1"
        )
        assertNotNull(plan)
        assertEquals(2, plan!!.resolvedItems.size)
        assertTrue(plan.resolvedItems.all { it.second is ResolvedPlaybackSource.LocalFile })
        assertEquals(1, plan.startIndex)
        assertEquals(42_500L, plan.positionMs)
        assertTrue(plan.shuffleMode)
        assertEquals(2, plan.repeatMode)
    }

    @Test
    fun `resumes mixed queue skipping missing offline item and rebasing start index`() = runTest {
        val localC = "/files/offline_music/3.ogg"
        val resolver = OfflineTrackResolver(
            lookup = OfflineTrackLookup { key ->
                if (key == "3") LocalTrackRecord(localC, null) else null
            },
            fileExists = { it == localC }
        )
        val snapshot = SavedPlaybackSnapshot(
            items = listOf(track("1"), track("2"), track("3")),
            currentIndex = 2,
            positionMs = 15_000L,
            shuffleMode = false,
            repeatMode = 0,
            offlineOnly = true
        )

        val plan = PlaybackResumptionPlanner.buildPlan(
            snapshot = snapshot,
            fallbackOfflineTracks = emptyList(),
            resolver = resolver,
            baseUrl = "",
            streamQuality = StreamQuality.HIGH,
            clientIdentifier = "watch-1"
        )
        assertNotNull(plan)
        assertEquals(1, plan!!.resolvedItems.size)
        assertEquals("3", plan.resolvedItems[0].first.ratingKey)
        assertEquals(0, plan.startIndex)
        assertEquals(15_000L, plan.positionMs)
    }

    @Test
    fun `resumes remote queue with stable cache keys and clamps past-duration position`() = runTest {
        val resolver = OfflineTrackResolver(
            lookup = OfflineTrackLookup { null },
            fileExists = { false }
        )
        val snapshot = SavedPlaybackSnapshot(
            items = listOf(track("10", durationMs = 120_000L)),
            currentIndex = 0,
            positionMs = 150_000L,
            shuffleMode = false,
            repeatMode = 0,
            offlineOnly = false
        )
        val plan = PlaybackResumptionPlanner.buildPlan(
            snapshot = snapshot,
            fallbackOfflineTracks = emptyList(),
            resolver = resolver,
            baseUrl = "https://direct.example.test:32400",
            streamQuality = StreamQuality.HIGH,
            clientIdentifier = "watch-1"
        )
        assertNotNull(plan)
        assertEquals(0L, plan!!.positionMs)
        val remote = plan.resolvedItems[0].second as ResolvedPlaybackSource.RemoteStream
        assertEquals("plex_stream_10_HIGH", remote.cacheKey)
    }

    @Test
    fun `falls back to offline tracks when snapshot empty or returns null when nothing playable`() = runTest {
        val local = "/files/offline_music/9.ogg"
        val resolver = OfflineTrackResolver(
            lookup = OfflineTrackLookup { LocalTrackRecord(local, null) },
            fileExists = { it == local }
        )
        val fallback = PlaybackResumptionPlanner.buildPlan(
            snapshot = null,
            fallbackOfflineTracks = listOf(track("9", localFilePath = local)),
            resolver = resolver,
            baseUrl = "",
            streamQuality = StreamQuality.HIGH,
            clientIdentifier = "watch-1"
        )
        assertNotNull(fallback)
        assertTrue(fallback!!.offlineOnly)
        assertEquals(1, fallback.resolvedItems.size)

        val empty = PlaybackResumptionPlanner.buildPlan(
            snapshot = null,
            fallbackOfflineTracks = emptyList(),
            resolver = resolver,
            baseUrl = "",
            streamQuality = StreamQuality.HIGH,
            clientIdentifier = "watch-1"
        )
        assertNull(empty)
    }

    @Test
    fun `surface update throttler enforces minimum interval and label truncation trims cleanly`() {
        val throttler = SurfaceUpdateThrottler(minIntervalMs = 1_500L)
        assertTrue(throttler.tryAcquire(1_000L))
        assertFalse(throttler.tryAcquire(1_500L))
        assertFalse(throttler.tryAcquire(2_499L))
        assertTrue(throttler.tryAcquire(2_500L))

        assertEquals("Short", WristTunesTileService.truncateLabel("Short", 10))
        assertEquals("Very Long…", WristTunesTileService.truncateLabel("Very Long Playlist Name", 10))
    }
}
