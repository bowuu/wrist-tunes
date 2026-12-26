package io.github.wristtunes.data.model

import androidx.datastore.preferences.core.mutablePreferencesOf
import io.github.wristtunes.data.api.TextSanitizer
import io.github.wristtunes.data.settings.SettingsRepository
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.charset.StandardCharsets

class AccentColorAndSanitizerTest {

    @Test
    fun `accent color defaults to Coral removes Amber and maps legacy AMBER to Coral`() {
        assertEquals(AccentColor.CORAL, AccentColor.DEFAULT)
        assertEquals(AccentColor.CORAL, AppSettings().accentColor)
        assertEquals(AccentColor.CORAL, AccentColor.fromStored(null))
        assertEquals(AccentColor.CORAL, AccentColor.fromStored("AMBER"))
        assertEquals(AccentColor.CORAL, AccentColor.fromStored("UNKNOWN"))
        assertEquals(5, AccentColor.entries.size)
        assertFalse(AccentColor.entries.any { it.name == "AMBER" })

        assertEquals(0xFFFF6E40, AccentColor.CORAL.primaryArgb)
        assertEquals(0xFF2ECC71, AccentColor.EMERALD.primaryArgb)
        assertEquals(0xFF38BDF8, AccentColor.SKY.primaryArgb)
        assertEquals(0xFFA78BFA, AccentColor.VIOLET.primaryArgb)
        assertEquals(0xFF2DD4BF, AccentColor.AQUA.primaryArgb)

        AccentColor.entries.forEach { preset ->
            assertEquals(preset, AccentColor.fromStored(preset.name))
        }

        val prefs = mutablePreferencesOf()
        SettingsRepository.writeAccentColorRaw(prefs, "AMBER")
        assertTrue(SettingsRepository.migrateLegacyAccentColor(prefs))
        assertEquals("CORAL", SettingsRepository.readAccentColorRaw(prefs))
        assertFalse(SettingsRepository.migrateLegacyAccentColor(prefs))

        SettingsRepository.writeAccentColorRaw(prefs, "EMERALD")
        assertFalse(SettingsRepository.migrateLegacyAccentColor(prefs))
        assertEquals("EMERALD", SettingsRepository.readAccentColorRaw(prefs))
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
