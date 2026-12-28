package io.github.wristtunes.data.offline

import io.github.wristtunes.data.model.MediaTrack
import io.github.wristtunes.data.model.StreamQuality
import kotlinx.coroutines.test.runTest
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.util.UUID

class OfflineTrackResolverTest {

    @Test
    fun `resolves directly to local file with zero network even when online url exists`() = runTest {
        val fakePath = "/data/user/0/io.github.wristtunes/files/offline_music/101.ogg"
        val fakeThumb = "/data/user/0/io.github.wristtunes/files/offline_art/50.jpg"
        val resolver = OfflineTrackResolver(
            lookup = OfflineTrackLookup { key ->
                if (key == "101") LocalTrackRecord(fakePath, fakeThumb, gainDb = -4.2f) else null
            },
            fileExists = { it == fakePath || it == fakeThumb }
        )

        val track = MediaTrack(
            ratingKey = "101",
            title = "Signal Dawn",
            artist = "Echo Harbor",
            album = "Night Drive",
            partKey = "/library/parts/8001/file.flac",
            audioCodec = "flac",
            bitrateKbps = 980
        )

        // Even with offlineOnly = false and a valid server base URL, local disk file MUST win.
        val resolved = resolver.resolve(
            track = track,
            offlineOnly = false,
            baseUrl = "https://unreachable.example.test:32400",
            streamQuality = StreamQuality.HIGH
        )

        assertTrue(resolved is ResolvedPlaybackSource.LocalFile)
        val local = resolved as ResolvedPlaybackSource.LocalFile
        assertEquals(fakePath, local.path)
        assertEquals(fakeThumb, local.localThumbPath)
        assertEquals(-4.2f, local.gainDb!!, 0.001f)
        assertEquals("OFFLINE", local.formatBadge)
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
            partKey = "/library/parts/9999/file.mp3",
            audioCodec = "mp3",
            bitrateKbps = 320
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
    fun `stale Room entry missing on disk falls back to opus transcode with mp3 and direct fallbacks`() = runTest {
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
            partKey = "/library/parts/8001/file.mp3",
            container = "mp3",
            audioCodec = "mp3",
            bitrateKbps = 320
        )

        val offlineResolved = resolver.resolve(
            track = track,
            offlineOnly = true,
            baseUrl = "https://media.example.test:32400",
            streamQuality = StreamQuality.HIGH
        )
        assertTrue(offlineResolved is ResolvedPlaybackSource.UnavailableOffline)

        val onlineResolved = resolver.resolve(
            track = track,
            offlineOnly = false,
            baseUrl = "https://media.example.test:32400",
            streamQuality = StreamQuality.HIGH,
            sessionId = "sess-x",
            clientIdentifier = "watch-1"
        )
        assertTrue(onlineResolved is ResolvedPlaybackSource.RemoteStream)
        val remote = onlineResolved as ResolvedPlaybackSource.RemoteStream
        assertTrue(remote.url.contains("/music/:/transcode/universal/start.ogg?"))
        assertTrue(remote.url.contains("maxAudioBitrate=192"))
        assertEquals("OPUS 192", remote.formatBadge)
        assertNotNull(remote.transcodeFallbackUrl)
        assertTrue(remote.transcodeFallbackUrl!!.contains("/music/:/transcode/universal/start.mp3?"))
        assertEquals("MP3 192", remote.transcodeFallbackBadge)
        assertEquals(
            "https://media.example.test:32400/library/parts/8001/file.mp3",
            remote.directFallbackUrl
        )
        assertEquals("DIRECT MP3", remote.directFallbackBadge)
        assertFalse(remote.url.contains("X-Plex-Token"))
    }

    @Test
    fun `smart direct play bypass skips transcode and has no fallback transcode`() = runTest {
        val resolver = OfflineTrackResolver(
            lookup = OfflineTrackLookup { null },
            fileExists = { false }
        )
        val aacTrack = MediaTrack(
            ratingKey = "202",
            title = "Quiet Harbor",
            artist = "Seafoam",
            album = "Tides",
            partKey = "/library/parts/2020/file.m4a",
            container = "mp4",
            audioCodec = "aac",
            bitrateKbps = 192,
            gainDb = -2.5f
        )
        val resolved = resolver.resolve(
            track = aacTrack,
            offlineOnly = false,
            baseUrl = "https://media.example.test:32400",
            streamQuality = StreamQuality.HIGH
        ) as ResolvedPlaybackSource.RemoteStream

        assertEquals("https://media.example.test:32400/library/parts/2020/file.m4a", resolved.url)
        assertEquals("DIRECT AAC", resolved.formatBadge)
        assertNull(resolved.transcodeFallbackUrl)
        assertNull(resolved.directFallbackUrl)
        assertEquals(-2.5f, resolved.gainDb!!, 0.001f)
    }

    @Test
    fun `inline local file resolves without touching Room lookup`() = runTest {
        val tempFile = File.createTempFile("wristtunes-test-", ".ogg")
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
                localFilePath = tempFile.absolutePath,
                gainDb = -6.0f
            )

            val resolved = resolver.resolve(
                track = track,
                offlineOnly = true,
                baseUrl = "",
                streamQuality = StreamQuality.HIGH
            )
            assertTrue(resolved is ResolvedPlaybackSource.LocalFile)
            assertEquals(-6.0f, (resolved as ResolvedPlaybackSource.LocalFile).gainDb!!, 0.001f)
            assertFalse(lookupCalled)
        } finally {
            tempFile.delete()
        }
    }

    @Test
    fun `default transcode session id is a fresh random uuid per resolve while cache key stays stable`() = runTest {
        val resolver = OfflineTrackResolver(
            lookup = OfflineTrackLookup { null },
            fileExists = { false }
        )
        val track = MediaTrack(
            ratingKey = "777",
            title = "Midnight Drift",
            artist = "Echo Harbor",
            album = "Night Drive",
            partKey = "/library/parts/7770/file.flac",
            container = "flac",
            audioCodec = "flac",
            bitrateKbps = 950
        )

        val first = resolver.resolve(
            track = track,
            offlineOnly = false,
            baseUrl = "https://media.example.test:32400",
            streamQuality = StreamQuality.HIGH
        ) as ResolvedPlaybackSource.RemoteStream
        val second = resolver.resolve(
            track = track,
            offlineOnly = false,
            baseUrl = "https://media.example.test:32400",
            streamQuality = StreamQuality.HIGH
        ) as ResolvedPlaybackSource.RemoteStream

        val firstUrl = first.url.toHttpUrl()
        val secondUrl = second.url.toHttpUrl()
        val firstSession = firstUrl.queryParameter("session")
        val secondSession = secondUrl.queryParameter("session")
        val legacyDeterministic = "wt-${track.ratingKey}-${StreamQuality.HIGH.maxBitrateKbps}"

        assertNotNull(firstSession)
        assertNotNull(secondSession)
        assertNotEquals(firstSession, secondSession)
        assertNotEquals(legacyDeterministic, firstSession)
        assertNotEquals(legacyDeterministic, secondSession)
        assertEquals(firstSession, UUID.fromString(firstSession).toString())
        assertEquals(secondSession, UUID.fromString(secondSession).toString())
        assertEquals(first.cacheKey, second.cacheKey)
        assertFalse(first.url.contains("X-Plex-Token"))
        assertFalse(second.url.contains("X-Plex-Token"))
        assertNull(firstUrl.queryParameter("X-Plex-Token"))
        assertNull(secondUrl.queryParameter("X-Plex-Token"))
    }
}
