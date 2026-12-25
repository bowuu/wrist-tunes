package io.github.wristtunes.data.offline

import io.github.wristtunes.data.model.MediaTrack
import io.github.wristtunes.data.model.StreamQuality
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class OfflineTrackResolverTest {

    @Test
    fun `resolves directly to local file with zero network even when online url exists`() = runTest {
        val fakePath = "/data/user/0/io.github.wristtunes/files/offline_music/101.mp3"
        val fakeThumb = "/data/user/0/io.github.wristtunes/files/offline_art/50.jpg"
        val resolver = OfflineTrackResolver(
            lookup = OfflineTrackLookup { key ->
                if (key == "101") LocalTrackRecord(fakePath, fakeThumb) else null
            },
            fileExists = { it == fakePath || it == fakeThumb }
        )

        val track = MediaTrack(
            ratingKey = "101",
            title = "Signal Dawn",
            artist = "Echo Harbor",
            album = "Night Drive",
            partKey = "/library/parts/8001/file.flac"
        )

        // Even with offlineOnly = false and a valid server base URL, local disk file MUST win.
        val resolved = resolver.resolve(
            track = track,
            offlineOnly = false,
            baseUrl = "https://unreachable.example.test:32400",
            streamQuality = StreamQuality.LTE_128
        )

        assertTrue(resolved is ResolvedPlaybackSource.LocalFile)
        val local = resolved as ResolvedPlaybackSource.LocalFile
        assertEquals(fakePath, local.path)
        assertEquals(fakeThumb, local.localThumbPath)
        assertTrue(local.toFileUriString().startsWith("file:"))
    }

    @Test
    fun `offlineOnly mode returns UnavailableOffline instead of issuing remote url`() = runTest {
        val resolver = OfflineTrackResolver(
            lookup = OfflineTrackLookup { null },
            fileExists = { false }
        )

        val track = MediaTrack(
            ratingKey = "999",
            title = "Cloud Only",
            artist = "Echo Harbor",
            album = "Night Drive",
            partKey = "/library/parts/9999/file.mp3"
        )

        val resolved = resolver.resolve(
            track = track,
            offlineOnly = true,
            baseUrl = "https://unreachable.example.test:32400",
            streamQuality = StreamQuality.ORIGINAL
        )

        assertEquals(ResolvedPlaybackSource.UnavailableOffline("999"), resolved)
    }

    @Test
    fun `stale Room entry missing on disk falls back to unavailable in offlineOnly mode`() = runTest {
        val stalePath = "/data/user/0/io.github.wristtunes/files/offline_music/101.mp3"
        val resolver = OfflineTrackResolver(
            lookup = OfflineTrackLookup { LocalTrackRecord(stalePath, null) },
            fileExists = { false }
        )

        val track = MediaTrack(
            ratingKey = "101",
            title = "Signal Dawn",
            artist = "Echo Harbor",
            album = "Night Drive",
            partKey = "/library/parts/8001/file.mp3"
        )

        val offlineResolved = resolver.resolve(
            track = track,
            offlineOnly = true,
            baseUrl = "https://media.example.test:32400",
            streamQuality = StreamQuality.LTE_128
        )
        assertTrue(offlineResolved is ResolvedPlaybackSource.UnavailableOffline)

        val onlineResolved = resolver.resolve(
            track = track,
            offlineOnly = false,
            baseUrl = "https://media.example.test:32400",
            streamQuality = StreamQuality.LTE_128,
            sessionId = "sess-x"
        )
        assertTrue(onlineResolved is ResolvedPlaybackSource.RemoteStream)
        val remote = onlineResolved as ResolvedPlaybackSource.RemoteStream
        assertTrue(remote.url.contains("maxAudioBitrate=128"))
        assertEquals(
            "https://media.example.test:32400/library/parts/8001/file.mp3",
            remote.directFallbackUrl
        )
        assertFalse(remote.url.contains("X-Plex-Token"))
    }

    @Test
    fun `inline local file resolves without touching Room lookup`() = runTest {
        val tempFile = File.createTempFile("wristtunes-test-", ".mp3")
        tempFile.writeBytes(byteArrayOf(1, 2, 3, 4))
        try {
            var lookupCalled = false
            val resolver = OfflineTrackResolver(
                lookup = OfflineTrackLookup {
                    lookupCalled = true
                    null
                }
            )
            val track = MediaTrack(
                ratingKey = "555",
                title = "Offline Hit",
                artist = "Local Artist",
                album = "Pocket Tape",
                localFilePath = tempFile.absolutePath
            )

            val resolved = resolver.resolve(
                track = track,
                offlineOnly = true,
                baseUrl = "",
                streamQuality = StreamQuality.LTE_128
            )
            assertTrue(resolved is ResolvedPlaybackSource.LocalFile)
            assertFalse(lookupCalled)
        } finally {
            tempFile.delete()
        }
    }
}
