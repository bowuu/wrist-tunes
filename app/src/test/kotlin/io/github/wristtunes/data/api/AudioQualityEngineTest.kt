package io.github.wristtunes.data.api

import androidx.sqlite.db.SupportSQLiteDatabase
import io.github.wristtunes.data.model.AppSettings
import io.github.wristtunes.data.model.DownloadQuality
import io.github.wristtunes.data.model.MediaTrack
import io.github.wristtunes.data.model.StreamQuality
import io.github.wristtunes.data.offline.OfflineTrackEntity
import io.github.wristtunes.data.offline.WristTunesDatabase
import io.github.wristtunes.playback.LoudnessLeveling
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.lang.reflect.Proxy
import java.net.URLDecoder
import java.nio.charset.StandardCharsets

class AudioQualityEngineTest {

    private val baseUrl = "https://media.example.test:32400"

    private fun track(
        ratingKey: String = "1",
        partKey: String = "/library/parts/1/file.flac",
        container: String? = "flac",
        audioCodec: String? = "flac",
        bitrateKbps: Int? = 980,
        gainDb: Float? = null
    ) = MediaTrack(
        ratingKey = ratingKey,
        title = "Test Track",
        artist = "Test Artist",
        album = "Test Album",
        partKey = partKey,
        container = container,
        audioCodec = audioCodec,
        bitrateKbps = bitrateKbps,
        gainDb = gainDb
    )

    @Test
    fun `FLAC and 320k MP3 transcode to Opus on High and Efficient and direct play on Original`() {
        val flac = track(partKey = "/library/parts/10/file.flac", container = "flac", audioCodec = "flac", bitrateKbps = 980)
        val mp3High = track(partKey = "/library/parts/11/file.mp3", container = "mp3", audioCodec = "mp3", bitrateKbps = 320)

        val flacHighPlan = MediaUrlBuilder.resolveStreamPlan(baseUrl, flac, StreamQuality.HIGH, sessionId = "s1", clientIdentifier = "cid-1")
        assertFalse(flacHighPlan.isDirectPlay)
        assertEquals("OPUS 192", flacHighPlan.formatBadge)
        assertEquals("ogg", flacHighPlan.fileExtension)
        assertTrue(flacHighPlan.primaryUrl.contains("/music/:/transcode/universal/start.ogg?"))
        assertTrue(flacHighPlan.primaryUrl.contains("maxAudioBitrate=192"))
        assertTrue(flacHighPlan.primaryUrl.contains("musicBitrate=192"))
        assertTrue(flacHighPlan.primaryUrl.contains("X-Plex-Client-Identifier=cid-1"))
        assertTrue(flacHighPlan.primaryUrl.contains("X-Plex-Product=WristTunes"))
        assertTrue(flacHighPlan.primaryUrl.contains("X-Plex-Platform=Android"))
        val decoded = URLDecoder.decode(flacHighPlan.primaryUrl, StandardCharsets.UTF_8.name())
        assertTrue(decoded.contains("add-transcode-target(type=musicProfile&context=streaming&protocol=http&container=ogg&audioCodec=opus&replace=true)"))
        assertFalse(flacHighPlan.primaryUrl.contains("X-Plex-Token"))
        assertNotNull(flacHighPlan.transcodeFallbackUrl)
        assertTrue(flacHighPlan.transcodeFallbackUrl!!.contains("/music/:/transcode/universal/start.mp3?"))
        assertFalse(flacHighPlan.transcodeFallbackUrl.contains("X-Plex-Client-Profile-Extra"))
        assertEquals("MP3 192", flacHighPlan.transcodeFallbackBadge)
        assertEquals("mp3", flacHighPlan.transcodeFallbackExtension)
        assertEquals("$baseUrl/library/parts/10/file.flac", flacHighPlan.directFallbackUrl)
        assertEquals("FLAC", flacHighPlan.directFallbackBadge)

        val mp3EffPlan = MediaUrlBuilder.resolveStreamPlan(baseUrl, mp3High, StreamQuality.EFFICIENT, sessionId = "s2")
        assertFalse(mp3EffPlan.isDirectPlay)
        assertEquals("OPUS 128", mp3EffPlan.formatBadge)
        assertTrue(mp3EffPlan.primaryUrl.contains("maxAudioBitrate=128"))
        assertEquals("MP3 128", mp3EffPlan.transcodeFallbackBadge)

        val mp3HighPlan = MediaUrlBuilder.resolveStreamPlan(baseUrl, mp3High, StreamQuality.HIGH, sessionId = "s3")
        assertFalse(mp3HighPlan.isDirectPlay)
        assertEquals("OPUS 192", mp3HighPlan.formatBadge)

        val flacOrigPlan = MediaUrlBuilder.resolveStreamPlan(baseUrl, flac, StreamQuality.ORIGINAL)
        assertTrue(flacOrigPlan.isDirectPlay)
        assertEquals("FLAC", flacOrigPlan.formatBadge)
        assertEquals("flac", flacOrigPlan.fileExtension)
        assertEquals("$baseUrl/library/parts/10/file.flac", flacOrigPlan.primaryUrl)
        assertNull(flacOrigPlan.transcodeFallbackUrl)
    }

    @Test
    fun `smart direct play bypasses transcoding for 192k AAC and 128k Opus`() {
        val aac192 = track(partKey = "/library/parts/20/file.m4a", container = "mp4", audioCodec = "aac", bitrateKbps = 192)
        val aac256 = track(partKey = "/library/parts/21/file.m4a", container = "m4a", audioCodec = "aac", bitrateKbps = 256)
        val opus128 = track(partKey = "/library/parts/22/file.opus", container = "opus", audioCodec = "opus", bitrateKbps = 128)
        val alacInM4a = track(partKey = "/library/parts/23/file.m4a", container = "m4a", audioCodec = "alac", bitrateKbps = 850)

        val aacHigh = MediaUrlBuilder.resolveStreamPlan(baseUrl, aac192, StreamQuality.HIGH)
        assertTrue(aacHigh.isDirectPlay)
        assertEquals("DIRECT AAC", aacHigh.formatBadge)
        assertEquals("$baseUrl/library/parts/20/file.m4a", aacHigh.primaryUrl)

        // 128k MP3 direct-plays on 192k Opus tier without generation loss.
        val mp3128 = track(partKey = "/library/parts/24/file.mp3", container = "mp3", audioCodec = "mp3", bitrateKbps = 128)
        val mp3128High = MediaUrlBuilder.resolveStreamPlan(baseUrl, mp3128, StreamQuality.HIGH)
        assertTrue(mp3128High.isDirectPlay)
        assertEquals("DIRECT MP3", mp3128High.formatBadge)

        // 256k AAC exceeds (192 + 16 = 208 kbps), so it transcodes to 192k Opus to save LTE data.
        val aac256High = MediaUrlBuilder.resolveStreamPlan(baseUrl, aac256, StreamQuality.HIGH, sessionId = "s256")
        assertFalse(aac256High.isDirectPlay)
        assertEquals("OPUS 192", aac256High.formatBadge)

        // On Efficient (128k, ceiling 144k), 192k AAC transcodes to 128k Opus.
        val aacEff = MediaUrlBuilder.resolveStreamPlan(baseUrl, aac192, StreamQuality.EFFICIENT, sessionId = "s4")
        assertFalse(aacEff.isDirectPlay)
        assertEquals("OPUS 128", aacEff.formatBadge)

        // Per-track fallback plan isolation: Track N plan does not affect Track N+1 plan.
        val flacNext = track(ratingKey = "99", partKey = "/library/parts/99/file.flac", container = "flac", audioCodec = "flac", bitrateKbps = 980)
        val trackNPlan = MediaUrlBuilder.resolveStreamPlan(baseUrl, mp3128, StreamQuality.HIGH)
        val trackNPlus1Plan = MediaUrlBuilder.resolveStreamPlan(baseUrl, flacNext, StreamQuality.HIGH, sessionId = "s99")
        assertTrue(trackNPlan.isDirectPlay)
        assertFalse(trackNPlus1Plan.isDirectPlay)
        assertEquals("OPUS 192", trackNPlus1Plan.formatBadge)

        // 128k Opus Direct Plays on BOTH Efficient and High.
        val opusEff = MediaUrlBuilder.resolveStreamPlan(baseUrl, opus128, StreamQuality.EFFICIENT)
        assertTrue(opusEff.isDirectPlay)
        assertEquals("DIRECT OPUS", opusEff.formatBadge)

        val opusHigh = MediaUrlBuilder.resolveStreamPlan(baseUrl, opus128, StreamQuality.HIGH)
        assertTrue(opusHigh.isDirectPlay)
        assertEquals("DIRECT OPUS", opusHigh.formatBadge)

        // Explicit audioCodec=alac overrides m4a container and triggers Opus transcode.
        val alacHigh = MediaUrlBuilder.resolveStreamPlan(baseUrl, alacInM4a, StreamQuality.HIGH, sessionId = "s5")
        assertFalse(alacHigh.isDirectPlay)
        assertEquals("OPUS 192", alacHigh.formatBadge)
    }

    @Test
    fun `missing bitrate or partKey falls back safely to transcoding`() {
        val unknownBitrate = track(partKey = "/library/parts/30/file.mp3", container = "mp3", audioCodec = "mp3", bitrateKbps = null)
        assertFalse(MediaUrlBuilder.shouldDirectPlay(unknownBitrate, 192))

        val noPartKey = track(partKey = "", container = "opus", audioCodec = "opus", bitrateKbps = 128)
        val plan = MediaUrlBuilder.resolveStreamPlan(baseUrl, noPartKey, StreamQuality.ORIGINAL, sessionId = "s6")
        assertFalse(plan.isDirectPlay)
        assertEquals("OPUS 192", plan.formatBadge)
        assertNull(plan.directFallbackUrl)
    }

    @Test
    fun `buildTranscodeUrl supports AAC profile without leaking tokens`() {
        val url = MediaUrlBuilder.buildTranscodeUrl(
            baseUrl = baseUrl,
            ratingKey = "42",
            maxBitrateKbps = 192,
            sessionId = "aac-1",
            codec = TranscodeCodec.AAC,
            clientIdentifier = "watch-id"
        )
        assertTrue(url.startsWith("$baseUrl/music/:/transcode/universal/start.mp4?"))
        val decoded = URLDecoder.decode(url, StandardCharsets.UTF_8.name())
        assertTrue(decoded.contains("container=mp4&audioCodec=aac&replace=true"))
        assertFalse(url.contains("X-Plex-Token"))
    }

    @Test
    fun `128k and 192k opus transcode urls preserve replace=true and encoding across rewrites`() {
        val sources = listOf(
            track(ratingKey = "201", partKey = "/library/parts/201/file.flac", container = "flac", audioCodec = "flac", bitrateKbps = 980),
            track(ratingKey = "202", partKey = "/library/parts/202/file.mp3", container = "mp3", audioCodec = "mp3", bitrateKbps = 320),
            track(ratingKey = "203", partKey = "/library/parts/203/file.m4a", container = "m4a", audioCodec = "aac", bitrateKbps = 256)
        )
        val expectedDirective = "add-transcode-target(type=musicProfile&context=streaming&protocol=http&container=ogg&audioCodec=opus&replace=true)"

        for (src in sources) {
            for (quality in listOf(StreamQuality.EFFICIENT, StreamQuality.HIGH)) {
                val expectedBitrate = quality.maxBitrateKbps!!
                val plan = MediaUrlBuilder.resolveStreamPlan(
                    baseUrl = baseUrl,
                    track = src,
                    quality = quality,
                    sessionId = "ses-$expectedBitrate",
                    clientIdentifier = "cid-watch"
                )
                assertFalse("Expected transcode for ${src.audioCodec} @ $expectedBitrate", plan.isDirectPlay)
                assertTrue(plan.primaryUrl.startsWith("$baseUrl/music/:/transcode/universal/start.ogg?"))
                assertFalse(plan.primaryUrl.contains("/start.mp3"))
                assertTrue(plan.primaryUrl.contains("musicBitrate=$expectedBitrate"))
                assertTrue(plan.primaryUrl.contains("maxAudioBitrate=$expectedBitrate"))
                assertTrue(plan.primaryUrl.contains("%28") && plan.primaryUrl.contains("%29"))
                assertTrue(URLDecoder.decode(plan.primaryUrl, StandardCharsets.UTF_8.name()).contains(expectedDirective))
                assertFalse(plan.primaryUrl.contains("X-Plex-Token"))

                // Rewrites (offset seek, session refresh, clear offset, origin rebase) keep Opus directive & strict encoding intact.
                val withOffset = MediaUrlBuilder.withTranscodeOffsetAndFreshSession(plan.primaryUrl, 42_500L, "ses-off")!!.first
                assertTrue(withOffset.contains("/start.ogg?"))
                assertTrue(withOffset.contains("offset=42"))
                assertTrue(withOffset.contains("%28") && withOffset.contains("%29"))
                assertFalse(withOffset.contains("%2528"))
                assertTrue(URLDecoder.decode(withOffset, StandardCharsets.UTF_8.name()).contains(expectedDirective))

                val cleared = MediaUrlBuilder.clearTranscodeOffset(withOffset, "ses-clear")!!
                assertTrue(cleared.contains("/start.ogg?"))
                assertFalse(cleared.contains("offset="))
                assertTrue(cleared.contains("%28") && cleared.contains("%29"))
                assertTrue(URLDecoder.decode(cleared, StandardCharsets.UTF_8.name()).contains(expectedDirective))

                val rebased = MediaUrlBuilder.rebaseUrl(cleared, "https://alt.example.test:32400")!!
                assertTrue(rebased.startsWith("https://alt.example.test:32400/music/:/transcode/universal/start.ogg?"))
                assertTrue(rebased.contains("%28") && rebased.contains("%29"))
                assertTrue(URLDecoder.decode(rebased, StandardCharsets.UTF_8.name()).contains(expectedDirective))
                assertFalse(rebased.contains("X-Plex-Token"))
            }
        }
    }

    @Test
    fun `quality defaults and legacy DataStore migration map cleanly`() {
        val defaults = AppSettings()
        assertEquals(StreamQuality.HIGH, defaults.streamQuality)
        assertEquals(DownloadQuality.HIGH, defaults.downloadQuality)
        assertTrue(defaults.loudnessLevelingEnabled)

        assertEquals(StreamQuality.HIGH, StreamQuality.fromStored(null))
        assertEquals(StreamQuality.HIGH, StreamQuality.fromStored("LTE_128"))
        assertEquals(StreamQuality.HIGH, StreamQuality.fromStored("HIGH"))
        assertEquals(StreamQuality.EFFICIENT, StreamQuality.fromStored("EFFICIENT"))
        assertEquals(StreamQuality.ORIGINAL, StreamQuality.fromStored("ORIGINAL"))
        assertEquals(StreamQuality.HIGH, StreamQuality.fromStored("UNKNOWN"))

        assertEquals(DownloadQuality.HIGH, DownloadQuality.fromStored(null))
        assertEquals(DownloadQuality.HIGH, DownloadQuality.fromStored("DATA_SAVER_128"))
        assertEquals(DownloadQuality.EFFICIENT, DownloadQuality.fromStored("EFFICIENT"))
        assertEquals(DownloadQuality.ORIGINAL, DownloadQuality.fromStored("ORIGINAL"))
    }

    @Test
    fun `loudness leveling attenuates safely and never boosts above unity`() {
        assertEquals(1.0f, LoudnessLeveling.computeVolume(null, enabled = true), 0.0001f)
        assertEquals(1.0f, LoudnessLeveling.computeVolume(0f, enabled = true), 0.0001f)
        assertEquals(1.0f, LoudnessLeveling.computeVolume(4.5f, enabled = true), 0.0001f)
        assertEquals(1.0f, LoudnessLeveling.computeVolume(-6f, enabled = false), 0.0001f)
        assertEquals(1.0f, LoudnessLeveling.computeVolume(Float.NaN, enabled = true), 0.0001f)
        assertEquals(1.0f, LoudnessLeveling.computeVolume(Float.NEGATIVE_INFINITY, enabled = true), 0.0001f)
        assertEquals(0.5f, LoudnessLeveling.computeVolume(-6.0206f, enabled = true), 0.001f)
        assertEquals(0.05f, LoudnessLeveling.computeVolume(-40f, enabled = true), 0.0001f)
    }

    @Test
    fun `Room migration 1 to 2 preserves offline tables and adds nullable metadata columns`() {
        val executedSql = mutableListOf<String>()
        val fakeDb = Proxy.newProxyInstance(
            SupportSQLiteDatabase::class.java.classLoader,
            arrayOf(SupportSQLiteDatabase::class.java)
        ) { _, method, args ->
            if (method.name == "execSQL" && args != null && args.isNotEmpty() && args[0] is String) {
                executedSql.add(args[0] as String)
            }
            null
        } as SupportSQLiteDatabase

        WristTunesDatabase.MIGRATION_1_2.migrate(fakeDb)
        assertEquals(
            listOf(
                "ALTER TABLE `offline_tracks` ADD COLUMN `audio_codec` TEXT",
                "ALTER TABLE `offline_tracks` ADD COLUMN `bitrate_kbps` INTEGER",
                "ALTER TABLE `offline_tracks` ADD COLUMN `gain_db` REAL"
            ),
            executedSql
        )
        assertTrue(executedSql.none { it.contains("DROP", ignoreCase = true) || it.contains("DELETE", ignoreCase = true) })

        val entity = OfflineTrackEntity(
            ratingKey = "101",
            title = "Legacy Track",
            artist = "Artist",
            album = "Album",
            localFilePath = "/files/101.mp3",
            quality = "DATA_SAVER_128"
        )
        val mapped = entity.toMediaTrack()
        assertNull(mapped.audioCodec)
        assertNull(mapped.bitrateKbps)
        assertNull(mapped.gainDb)
        assertTrue(mapped.isOfflineAvailable)
    }
}
