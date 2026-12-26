package io.github.wristtunes.data.model

import io.github.wristtunes.data.api.TextSanitizer
import org.junit.Assert.assertEquals
import org.junit.Test
import java.nio.charset.StandardCharsets

class AccentColorAndSanitizerTest {

    @Test
    fun `accent color defaults to Amber and maps all 6 presets accurately`() {
        assertEquals(AccentColor.AMBER, AccentColor.DEFAULT)
        assertEquals(AccentColor.AMBER, AppSettings().accentColor)
        assertEquals(AccentColor.AMBER, AccentColor.fromStored(null))
        assertEquals(AccentColor.AMBER, AccentColor.fromStored("UNKNOWN"))
        assertEquals(6, AccentColor.entries.size)

        assertEquals(0xFFFFB300, AccentColor.AMBER.primaryArgb)
        assertEquals(0xFFFF6E40, AccentColor.CORAL.primaryArgb)
        assertEquals(0xFF2ECC71, AccentColor.EMERALD.primaryArgb)
        assertEquals(0xFF38BDF8, AccentColor.SKY.primaryArgb)
        assertEquals(0xFFA78BFA, AccentColor.VIOLET.primaryArgb)
        assertEquals(0xFF2DD4BF, AccentColor.AQUA.primaryArgb)

        AccentColor.entries.forEach { preset ->
            assertEquals(preset, AccentColor.fromStored(preset.name))
        }
    }

    @Test
    fun `text sanitizer strips control chars replacement boxes and recovers latin1 utf8 mojibake`() {
        assertEquals("Clean Track", TextSanitizer.sanitize("\u0000Clean\u0007  Track\u001F\uFFFD"))
        assertEquals("Björk", TextSanitizer.sanitize("Björk"))
        assertEquals("Café", TextSanitizer.sanitize("Café"))
        assertEquals("東京スカパラダイス", TextSanitizer.sanitize("東京スカパラダイス"))

        val japanese = "テスト"
        val mojibake = String(japanese.toByteArray(StandardCharsets.UTF_8), StandardCharsets.ISO_8859_1)
        assertEquals(japanese, TextSanitizer.sanitize(mojibake))
        assertEquals("", TextSanitizer.sanitize("\uFFFD\u0001  "))
    }
}
