package io.github.wristtunes.complication

import androidx.wear.watchface.complications.data.ComplicationType
import io.github.wristtunes.R
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class NowPlayingComplicationFormatterTest {

    @Test
    fun `paused complication uses orange pause emoji pipe separator and omits image slots on text types`() {
        val payload = ComplicationTextFormatter.format(
            title = "Latin Track",
            artist = "Keina Suda",
            isPlaying = false
        )

        assertEquals("\u23F8\uFE0F Latin Track | Keina Suda", payload.shortText)
        assertNull(payload.shortTitle)
        assertEquals("\u23F8\uFE0F Latin Track | Keina Suda", payload.longText)
        assertFalse(payload.shortText.contains("•"))
        assertFalse(payload.shortText.contains('\uFE0E'))
        assertFalse(payload.shortText.contains("\uD83D\uDFE5"))
        assertFalse(payload.longText.contains("•"))
        assertFalse(payload.longText.contains('\uFE0E'))
        assertFalse(payload.longText.contains("\uD83D\uDFE5"))
        assertEquals("Paused Latin Track by Keina Suda", payload.contentDescription)
        assertEquals(0xFF4ADE80.toInt(), NowPlayingComplicationService.PLAY_ICON_COLOR_HEX)
        assertEquals(0xFFFF6B57.toInt(), NowPlayingComplicationService.PAUSE_ICON_COLOR_HEX)

        val longSpec = ComplicationMapper.map(
            type = ComplicationType.LONG_TEXT,
            title = "Latin Track",
            artist = "Keina Suda",
            isPlaying = false
        )
        assertNotNull(longSpec)
        assertFalse(longSpec!!.includeSmallImage)
        assertFalse(longSpec.includeMonochromaticImage)
        assertEquals(R.drawable.ic_complication_pause_color, longSpec.colorIconRes)
        assertEquals(R.drawable.ic_complication_pause_mono, longSpec.monochromaticIconRes)
        assertEquals(R.drawable.ic_complication_pause_mono, longSpec.monoIconRes)

        val shortSpec = ComplicationMapper.map(
            type = ComplicationType.SHORT_TEXT,
            title = "Latin Track",
            artist = "Keina Suda",
            isPlaying = false
        )
        assertNotNull(shortSpec)
        assertFalse(shortSpec!!.includeSmallImage)
        assertFalse(shortSpec.includeMonochromaticImage)
        assertEquals(R.drawable.ic_complication_pause_color, shortSpec.colorIconRes)
        assertEquals(R.drawable.ic_complication_pause_mono, shortSpec.monochromaticIconRes)
        assertEquals("\u23F8\uFE0F Latin Track | Keina Suda", shortSpec.shortText)
    }

    @Test
    fun `playing complication uses green circle emoji and preserves full long title and artist`() {
        val longTitle = "A Very Long Track Title That Must Not Be Truncated Early In Kotlin"
        val longArtist = "The Extremely Elaborate Orchestra & Ensemble"
        val expected = "\uD83D\uDFE2 $longTitle | $longArtist"

        val payload = ComplicationTextFormatter.format(
            title = longTitle,
            artist = longArtist,
            isPlaying = true
        )

        assertEquals(expected, payload.shortText)
        assertEquals(expected, payload.longText)
        assertNull(payload.shortTitle)
        assertFalse(payload.shortText.contains('❚'))
        assertFalse(payload.shortText.contains('▶'))
        assertFalse(payload.shortText.contains('\uFE0E'))
        assertEquals("Playing $longTitle by $longArtist", payload.contentDescription)

        val longSpec = ComplicationMapper.map(
            type = ComplicationType.LONG_TEXT,
            title = longTitle,
            artist = longArtist,
            isPlaying = true
        )
        assertNotNull(longSpec)
        assertFalse(longSpec!!.includeSmallImage)
        assertFalse(longSpec.includeMonochromaticImage)
        assertEquals(R.drawable.ic_complication_play_color, longSpec.colorIconRes)
        assertEquals(R.drawable.ic_complication_play_mono, longSpec.monochromaticIconRes)
        assertEquals(R.drawable.ic_complication_play_mono, longSpec.monoIconRes)

        val shortSpec = ComplicationMapper.map(
            type = ComplicationType.SHORT_TEXT,
            title = longTitle,
            artist = longArtist,
            isPlaying = true
        )
        assertNotNull(shortSpec)
        assertFalse(shortSpec!!.includeSmallImage)
        assertFalse(shortSpec.includeMonochromaticImage)
        assertEquals(R.drawable.ic_complication_play_color, shortSpec.colorIconRes)
        assertEquals(R.drawable.ic_complication_play_mono, shortSpec.monochromaticIconRes)

        val smallImageSpec = ComplicationMapper.map(
            type = ComplicationType.SMALL_IMAGE,
            title = longTitle,
            artist = longArtist,
            isPlaying = true
        )
        assertNotNull(smallImageSpec)
        assertTrue(smallImageSpec!!.includeSmallImage)
        assertFalse(smallImageSpec.includeMonochromaticImage)

        val monoSpec = ComplicationMapper.map(
            type = ComplicationType.MONOCHROMATIC_IMAGE,
            title = longTitle,
            artist = longArtist,
            isPlaying = false
        )
        assertNotNull(monoSpec)
        assertFalse(monoSpec!!.includeSmallImage)
        assertTrue(monoSpec.includeMonochromaticImage)
        assertEquals(R.drawable.ic_complication_pause_mono, monoSpec.monoIconRes)
        assertEquals(R.drawable.ic_complication_pause_mono, monoSpec.monochromaticIconRes)
    }

    @Test
    fun `blank title and artist fall back cleanly to WristTunes without separator`() {
        val payload = ComplicationTextFormatter.format(
            title = "   ",
            artist = "",
            isPlaying = false
        )

        assertEquals("\u23F8\uFE0F WristTunes", payload.shortText)
        assertNull(payload.shortTitle)
        assertEquals("\u23F8\uFE0F WristTunes", payload.longText)
        assertFalse(payload.longText.contains("•"))
        assertFalse(payload.longText.contains("|"))
        assertEquals("Paused WristTunes", payload.contentDescription)
    }

    @Test
    fun `deduplicator skips identical triples and dispatches genuine state flips`() {
        val dedup = ComplicationUpdateDeduplicator()
        val s1 = NowPlayingSnapshot(hasActiveItem = true, title = "Track A", artist = "Artist 1", isPlaying = true)
        val s1Dup = NowPlayingSnapshot(hasActiveItem = true, title = " Track A ", artist = "Artist 1", isPlaying = true)
        val sPaused = s1.copy(isPlaying = false)
        val sNext = s1.copy(title = "Track B")

        assertTrue(dedup.shouldDispatch(s1))
        assertFalse(dedup.shouldDispatch(s1Dup))
        assertTrue(dedup.shouldDispatch(s1Dup, force = true))
        assertTrue(dedup.shouldDispatch(sPaused))
        assertFalse(dedup.shouldDispatch(sPaused))
        assertTrue(dedup.shouldDispatch(sNext))
    }
}
