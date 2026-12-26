package io.github.wristtunes.complication

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class NowPlayingComplicationFormatterTest {

    private fun countOccurrences(haystack: String, needle: String): Int =
        haystack.windowed(needle.length).count { it == needle }

    @Test
    fun `paused complication formats long text with single glyph and artist and short text without duplicate glyph`() {
        val payload = ComplicationTextFormatter.format(
            title = "veil",
            artist = "Keina Suda",
            isPlaying = false
        )

        assertEquals("veil ⏸ Keina Suda", payload.longText)
        assertEquals(1, countOccurrences(payload.longText, ComplicationTextFormatter.PAUSED_GLYPH))
        assertEquals(0, countOccurrences(payload.longText, ComplicationTextFormatter.PLAYING_GLYPH))

        assertEquals("veil", payload.shortText)
        assertEquals(ComplicationTextFormatter.PAUSED_GLYPH, payload.shortTitle)
        assertFalse(payload.shortText.contains(ComplicationTextFormatter.PAUSED_GLYPH))
        assertFalse(payload.shortText.contains(ComplicationTextFormatter.PLAYING_GLYPH))

        assertEquals("Paused veil by Keina Suda", payload.contentDescription)
    }

    @Test
    fun `playing complication formats long text with play glyph and artist`() {
        val payload = ComplicationTextFormatter.format(
            title = "Signal Dawn",
            artist = "Echo Harbor",
            isPlaying = true
        )

        assertEquals("Signal Dawn ▶ Echo Harbor", payload.longText)
        assertEquals(1, countOccurrences(payload.longText, ComplicationTextFormatter.PLAYING_GLYPH))
        assertEquals(0, countOccurrences(payload.longText, ComplicationTextFormatter.PAUSED_GLYPH))

        assertEquals("Signal", payload.shortText)
        assertTrue(payload.shortText.length <= 7)
        assertEquals(ComplicationTextFormatter.PLAYING_GLYPH, payload.shortTitle)
        assertFalse(payload.shortText.contains(ComplicationTextFormatter.PLAYING_GLYPH))

        assertEquals("Playing Signal Dawn by Echo Harbor", payload.contentDescription)
    }

    @Test
    fun `blank title and artist fall back cleanly without trailing spaces`() {
        val payload = ComplicationTextFormatter.format(
            title = "   ",
            artist = "",
            isPlaying = false
        )

        assertEquals("WristTunes ⏸", payload.longText)
        assertEquals(1, countOccurrences(payload.longText, ComplicationTextFormatter.PAUSED_GLYPH))
        assertEquals("WristTu", payload.shortText)
        assertEquals(ComplicationTextFormatter.PAUSED_GLYPH, payload.shortTitle)
        assertEquals("Paused WristTunes", payload.contentDescription)
    }
}
