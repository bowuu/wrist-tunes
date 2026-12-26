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
    fun `paused complication omits unicode prefixes and uses red pause state icon`() {
        val payload = ComplicationTextFormatter.format(
            title = "Latin Track",
            artist = "Keina Suda",
            isPlaying = false
        )

        assertEquals("Latin Track", payload.shortText)
        assertNull(payload.shortTitle)
        assertEquals("Latin Track • Keina Suda", payload.longText)
        assertFalse(payload.shortText.contains('▶'))
        assertFalse(payload.shortText.contains('❚'))
        assertFalse(payload.shortText.contains('\u23F8'))
        assertFalse(payload.longText.contains('▶'))
        assertFalse(payload.longText.contains('❚'))
        assertFalse(payload.longText.contains('\u23F8'))
        assertEquals("Paused Latin Track by Keina Suda", payload.contentDescription)

        val longSpec = ComplicationMapper.map(
            type = ComplicationType.LONG_TEXT,
            title = "Latin Track",
            artist = "Keina Suda",
            isPlaying = false
        )
        assertNotNull(longSpec)
        assertTrue(longSpec!!.includeSmallImage)
        assertFalse(longSpec.includeMonochromaticImage)
        assertEquals(R.drawable.ic_complication_pause_color, longSpec.colorIconRes)
        assertEquals(R.drawable.ic_complication_pause_mono, longSpec.monoIconRes)
    }

    @Test
    fun `playing complication omits unicode prefixes and uses green play state icon`() {
        val payload = ComplicationTextFormatter.format(
            title = "Signal Dawn",
            artist = "Echo Harbor",
            isPlaying = true
        )

        assertEquals("Signal Dawn", payload.shortText)
        assertNull(payload.shortTitle)
        assertEquals("Signal Dawn • Echo Harbor", payload.longText)
        assertFalse(payload.shortText.contains('▶'))
        assertFalse(payload.shortText.contains('❚'))
        assertFalse(payload.longText.contains('▶'))
        assertFalse(payload.longText.contains('❚'))
        assertEquals("Playing Signal Dawn by Echo Harbor", payload.contentDescription)

        val longSpec = ComplicationMapper.map(
            type = ComplicationType.LONG_TEXT,
            title = "Signal Dawn",
            artist = "Echo Harbor",
            isPlaying = true
        )
        assertNotNull(longSpec)
        assertTrue(longSpec!!.includeSmallImage)
        assertFalse(longSpec.includeMonochromaticImage)
        assertEquals(R.drawable.ic_complication_play_color, longSpec.colorIconRes)
        assertEquals(R.drawable.ic_complication_play_mono, longSpec.monoIconRes)

        val shortSpec = ComplicationMapper.map(
            type = ComplicationType.SHORT_TEXT,
            title = "Signal Dawn",
            artist = "Echo Harbor",
            isPlaying = true
        )
        assertNotNull(shortSpec)
        assertTrue(shortSpec!!.includeSmallImage)
        assertTrue(shortSpec.includeMonochromaticImage)
        assertEquals(R.drawable.ic_complication_play_color, shortSpec.colorIconRes)
        assertEquals(R.drawable.ic_complication_play_mono, shortSpec.monoIconRes)

        val smallImageSpec = ComplicationMapper.map(
            type = ComplicationType.SMALL_IMAGE,
            title = "Signal Dawn",
            artist = "Echo Harbor",
            isPlaying = true
        )
        assertNotNull(smallImageSpec)
        assertTrue(smallImageSpec!!.includeSmallImage)
        assertFalse(smallImageSpec.includeMonochromaticImage)

        val monoSpec = ComplicationMapper.map(
            type = ComplicationType.MONOCHROMATIC_IMAGE,
            title = "Signal Dawn",
            artist = "Echo Harbor",
            isPlaying = false
        )
        assertNotNull(monoSpec)
        assertFalse(monoSpec!!.includeSmallImage)
        assertTrue(monoSpec.includeMonochromaticImage)
        assertEquals(R.drawable.ic_complication_pause_mono, monoSpec.monoIconRes)
    }

    @Test
    fun `blank title and artist fall back cleanly to WristTunes without prefixes`() {
        val payload = ComplicationTextFormatter.format(
            title = "   ",
            artist = "",
            isPlaying = false
        )

        assertEquals("WristTunes", payload.shortText)
        assertNull(payload.shortTitle)
        assertEquals("WristTunes", payload.longText)
        assertFalse(payload.longText.contains("•"))
        assertEquals("Paused WristTunes", payload.contentDescription)
    }
}
