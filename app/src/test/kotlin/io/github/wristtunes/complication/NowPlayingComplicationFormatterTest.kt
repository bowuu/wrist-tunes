package io.github.wristtunes.complication

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class NowPlayingComplicationFormatterTest {

    @Test
    fun `paused complication uses text-presentation play glyph without slash or emoji`() {
        val payload = ComplicationTextFormatter.format(
            title = "Latin Track",
            artist = "Keina Suda",
            isPlaying = false
        )

        assertEquals("▶\uFE0E Latin Track", payload.shortText)
        assertNull(payload.shortTitle)
        assertEquals("▶\uFE0E Latin Track • Keina Suda", payload.longText)
        assertFalse(payload.shortText.contains('\u23F8'))
        assertFalse(payload.longText.contains('\u23F8'))
        assertFalse(payload.shortText.contains(" / "))
        assertFalse(payload.longText.contains(" / "))
        assertEquals("Paused Latin Track by Keina Suda", payload.contentDescription)
    }

    @Test
    fun `playing complication uses monochrome double-bar glyph and preserves full title`() {
        val payload = ComplicationTextFormatter.format(
            title = "Signal Dawn",
            artist = "Echo Harbor",
            isPlaying = true
        )

        assertEquals("❚❚ Signal Dawn", payload.shortText)
        assertNull(payload.shortTitle)
        assertEquals("❚❚ Signal Dawn • Echo Harbor", payload.longText)
        assertTrue(payload.shortText.startsWith(ComplicationTextFormatter.PLAYING_GLYPH))
        assertFalse(payload.shortText.contains('\u23F8'))
        assertFalse(payload.longText.contains('\u23F8'))
        assertFalse(payload.shortText.contains(" / "))
        assertFalse(payload.longText.contains(" / "))
        assertEquals("Playing Signal Dawn by Echo Harbor", payload.contentDescription)
    }

    @Test
    fun `blank title and artist fall back cleanly to WristTunes with paused glyph`() {
        val payload = ComplicationTextFormatter.format(
            title = "   ",
            artist = "",
            isPlaying = false
        )

        assertEquals("▶\uFE0E WristTunes", payload.shortText)
        assertNull(payload.shortTitle)
        assertEquals("▶\uFE0E WristTunes", payload.longText)
        assertFalse(payload.shortText.contains('\u23F8'))
        assertFalse(payload.longText.contains('\u23F8'))
        assertFalse(payload.longText.contains("•"))
        assertEquals("Paused WristTunes", payload.contentDescription)
    }
}
