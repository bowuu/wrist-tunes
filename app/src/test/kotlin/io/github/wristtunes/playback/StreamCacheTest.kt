package io.github.wristtunes.playback

import io.github.wristtunes.data.api.MediaUrlBuilder
import io.github.wristtunes.data.model.DownloadQuality
import io.github.wristtunes.data.model.MediaTrack
import io.github.wristtunes.data.model.StreamQuality
import io.github.wristtunes.data.offline.OfflineTrackLookup
import io.github.wristtunes.data.offline.OfflineTrackResolver
import io.github.wristtunes.data.offline.ResolvedPlaybackSource
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.io.FileOutputStream

class StreamCacheTest {

    @Test
    fun `cache keys stay identical across rotating hosts and quality tiers isolate variants`() = runTest {
        val track = MediaTrack(
            ratingKey = "4201",
            title = "Neon Rain",
            artist = "Harbor",
            album = "Late Walk",
            partKey = "/library/parts/1/file.flac",
            container = "flac",
            audioCodec = "flac",
            bitrateKbps = 900
        )
        val resolver = OfflineTrackResolver(
            lookup = OfflineTrackLookup { null },
            fileExists = { false }
        )

        val hostA = resolver.resolve(
            track = track,
            offlineOnly = false,
            baseUrl = "https://1-2-3-4.aaa.plex.direct:32400",
            streamQuality = StreamQuality.HIGH,
            sessionId = "s1"
        ) as ResolvedPlaybackSource.RemoteStream

        val hostB = resolver.resolve(
            track = track,
            offlineOnly = false,
            baseUrl = "https://5-6-7-8.bbb.plex.direct:8443",
            streamQuality = StreamQuality.HIGH,
            sessionId = "s2"
        ) as ResolvedPlaybackSource.RemoteStream

        // Rebased URLs differ, but cache keys MUST stay identical.
        assertFalse(hostA.url == hostB.url)
        assertEquals("plex_stream_4201_HIGH", hostA.cacheKey)
        assertEquals(hostA.cacheKey, hostB.cacheKey)

        // Download key matches stream key for the same quality tier.
        val dlKey = StreamCacheKeys.forTrack("4201", StreamCacheKeys.qualityTierForDownload(DownloadQuality.HIGH))
        assertEquals(hostA.cacheKey, dlKey)

        // Fallback variants and alternate tiers never collide with primary Opus entry.
        assertEquals("plex_stream_4201_HIGH_mp3fb", hostA.transcodeFallbackCacheKey)
        assertEquals("plex_stream_4201_HIGH_directfb", hostA.directFallbackCacheKey)
        assertFalse(
            StreamCacheKeys.forTrack("4201", "EFFICIENT") == StreamCacheKeys.forTrack("4201", "HIGH")
        )

        // Scheme checks protect local file:// playback from touching SimpleCache.
        assertTrue(StreamCacheKeys.isLocalScheme("file"))
        assertTrue(StreamCacheKeys.isLocalScheme("CONTENT"))
        assertFalse(StreamCacheKeys.isRemoteScheme("file"))
        assertTrue(StreamCacheKeys.isRemoteScheme("https"))
        assertTrue(StreamCacheKeys.isRemoteScheme("http"))
    }

    @Test
    fun `cache promotion copies full entry atomically and rejects partial or short writes`() {
        val dir = kotlin.io.path.createTempDirectory("wt-cache-promo-").toFile()
        try {
            val payload = ByteArray(1024) { (it % 127).toByte() }
            val temp = File(dir, "4201.ogg.part")
            val target = File(dir, "4201.ogg")

            val fullSource = object : CachePromotionSource {
                override fun cachedContentLength(cacheKey: String): Long = payload.size.toLong()
                override fun isFullyCached(cacheKey: String, contentLength: Long): Boolean = true
                override fun copyCachedToFile(cacheKey: String, contentLength: Long, output: FileOutputStream): Long {
                    output.write(payload)
                    return payload.size.toLong()
                }
            }
            assertTrue(CachePromotionHelper.promoteIfFullyCached(fullSource, "plex_stream_4201_HIGH", temp, target))
            assertTrue(target.exists())
            assertFalse(temp.exists())
            assertTrue(payload.contentEquals(target.readBytes()))

            // Unknown content length (e.g. unbounded chunked stream) must not promote.
            val target2 = File(dir, "4202.ogg")
            val unknownSource = object : CachePromotionSource {
                override fun cachedContentLength(cacheKey: String): Long? = null
                override fun isFullyCached(cacheKey: String, contentLength: Long): Boolean = true
                override fun copyCachedToFile(cacheKey: String, contentLength: Long, output: FileOutputStream): Long = 0L
            }
            assertFalse(CachePromotionHelper.promoteIfFullyCached(unknownSource, "k", temp, target2))
            assertFalse(target2.exists())

            // Partial entry must not promote.
            val partialSource = object : CachePromotionSource {
                override fun cachedContentLength(cacheKey: String): Long = 1024L
                override fun isFullyCached(cacheKey: String, contentLength: Long): Boolean = false
                override fun copyCachedToFile(cacheKey: String, contentLength: Long, output: FileOutputStream): Long = 0L
            }
            assertFalse(CachePromotionHelper.promoteIfFullyCached(partialSource, "k", temp, target2))
            assertFalse(target2.exists())

            // Truncated copy must fail and clean up temp file.
            val shortWriteSource = object : CachePromotionSource {
                override fun cachedContentLength(cacheKey: String): Long = 1024L
                override fun isFullyCached(cacheKey: String, contentLength: Long): Boolean = true
                override fun copyCachedToFile(cacheKey: String, contentLength: Long, output: FileOutputStream): Long {
                    output.write(ByteArray(512))
                    return 512L
                }
            }
            assertFalse(CachePromotionHelper.promoteIfFullyCached(shortWriteSource, "k", temp, target2))
            assertFalse(target2.exists())
            assertFalse(temp.exists())
        } finally {
            dir.deleteRecursively()
        }
    }
}
