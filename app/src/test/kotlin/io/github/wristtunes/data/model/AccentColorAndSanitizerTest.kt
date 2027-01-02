package io.github.wristtunes.data.model

import androidx.compose.ui.graphics.toArgb
import androidx.datastore.preferences.core.mutablePreferencesOf
import io.github.wristtunes.data.api.TextSanitizer
import io.github.wristtunes.data.settings.SettingsRepository
import io.github.wristtunes.ui.screens.HomeIconPalette
import io.github.wristtunes.ui.theme.WristTunesPalette
import io.github.wristtunes.ui.theme.watchColorSchemeFor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.charset.StandardCharsets
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow

class AccentColorAndSanitizerTest {

    @Test
    fun `accent color defaults to Coral preserves explicit preferences and maps legacy AMBER to Coral`() {
        assertEquals(AccentColor.CORAL, AccentColor.DEFAULT)
        assertEquals(AccentColor.CORAL, AppSettings().accentColor)
        assertEquals(AccentColor.CORAL, AccentColor.fromStored(null))
        assertEquals(AccentColor.CORAL, AccentColor.fromStored("AMBER"))
        assertEquals(AccentColor.CORAL, AccentColor.fromStored("UNKNOWN"))
        assertEquals(AccentColor.AUTUMN_ORANGE, AccentColor.fromStored("AUTUMN_ORANGE"))
        assertEquals(6, AccentColor.entries.size)
        assertFalse(AccentColor.entries.any { it.name == "AMBER" })

        assertEquals(0xFFFF7A00, AccentColor.AUTUMN_ORANGE.primaryArgb)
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

        SettingsRepository.writeAccentColorRaw(prefs, "AUTUMN_ORANGE")
        assertFalse(SettingsRepository.migrateLegacyAccentColor(prefs))
        assertEquals("AUTUMN_ORANGE", SettingsRepository.readAccentColorRaw(prefs))

        SettingsRepository.writeAccentColorRaw(prefs, "EMERALD")
        assertFalse(SettingsRepository.migrateLegacyAccentColor(prefs))
        assertEquals("EMERALD", SettingsRepository.readAccentColorRaw(prefs))
    }

    @Test
    fun `home icon palette uses 7 unique interleaved high-contrast colors plus neutral silver settings`() {
        val expected = listOf(
            0xFF2ECC71L, // 0: Downloaded -> Emerald
            0xFFFF6E40L, // 1: Playlists -> Coral
            0xFF38BDF8L, // 2: Radios & Mixes -> Sky
            0xFFFBBF24L, // 3: Search -> Gold
            0xFFA78BFAL, // 4: Recently Played -> Violet
            0xFF2DD4BFL, // 5: Recently Added -> Aqua
            0xFFFF7A00L  // 6: Artists -> Autumn Orange
        )
        val actual = (0 until 7).map(HomeIconPalette::browsingIconArgb)
        assertEquals(expected, actual)
        assertEquals(7, actual.distinct().size)
        // Wraps cleanly back to Emerald after the 7th browsing pill.
        assertEquals(expected.first(), HomeIconPalette.browsingIconArgb(7))
        assertEquals(0xFFB8C1CCL, HomeIconPalette.SETTINGS_ICON_ARGB)

        val surface = WristTunesPalette.SurfaceContainer.toArgb()
        val surfaceHigh = WristTunesPalette.SurfaceContainerHigh.toArgb()
        (actual + HomeIconPalette.SETTINGS_ICON_ARGB).forEach { argb ->
            val hex = "0x${argb.toString(16).uppercase()}"
            assertTrue(
                "Home icon $hex contrast on surfaceContainer too low: ${wcagContrast(argb.toInt(), surface)}",
                wcagContrast(argb.toInt(), surface) >= 4.5
            )
            assertTrue(
                "Home icon $hex contrast on surfaceContainerHigh too low: ${wcagContrast(argb.toInt(), surfaceHigh)}",
                wcagContrast(argb.toInt(), surfaceHigh) >= 4.5
            )
        }
        val disabledTint = HomeIconPalette.tintFor(AccentColor.EMERALD.primaryArgb, enabled = false)
        assertEquals(HomeIconPalette.DISABLED_ALPHA, disabledTint.alpha, 0.001f)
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

    @Test
    fun `all 6 accent themes meet WCAG AA 4_5 contrast across primary container and companion tokens`() {
        val minContrast = 4.5
        val bg = WristTunesPalette.Background.toArgb()
        val surface = WristTunesPalette.SurfaceContainer.toArgb()
        val surfaceHigh = WristTunesPalette.SurfaceContainerHigh.toArgb()

        AccentColor.entries.forEach { accent ->
            val scheme = watchColorSchemeFor(accent)
            val checks = listOf(
                "primary/bg" to (scheme.primary.toArgb() to bg),
                "primary/surface" to (scheme.primary.toArgb() to surface),
                "primary/surfaceHigh" to (scheme.primary.toArgb() to surfaceHigh),
                "primary/primaryContainer" to (scheme.primary.toArgb() to scheme.primaryContainer.toArgb()),
                "onPrimary/primary" to (scheme.onPrimary.toArgb() to scheme.primary.toArgb()),
                "onPrimary/primaryDim" to (scheme.onPrimary.toArgb() to scheme.primaryDim.toArgb()),
                "onPrimaryContainer/primaryContainer" to (scheme.onPrimaryContainer.toArgb() to scheme.primaryContainer.toArgb()),
                "onSecondary/secondary" to (scheme.onSecondary.toArgb() to scheme.secondary.toArgb()),
                "onSecondary/secondaryDim" to (scheme.onSecondary.toArgb() to scheme.secondaryDim.toArgb()),
                "onSecondaryContainer/secondaryContainer" to (scheme.onSecondaryContainer.toArgb() to scheme.secondaryContainer.toArgb()),
                "onTertiary/tertiary" to (scheme.onTertiary.toArgb() to scheme.tertiary.toArgb()),
                "onTertiary/tertiaryDim" to (scheme.onTertiary.toArgb() to scheme.tertiaryDim.toArgb()),
                "onTertiaryContainer/tertiaryContainer" to (scheme.onTertiaryContainer.toArgb() to scheme.tertiaryContainer.toArgb())
            )
            checks.forEach { (pairName, colors) ->
                val ratio = wcagContrast(colors.first, colors.second)
                assertTrue(
                    "${accent.name} $pairName contrast $ratio < $minContrast",
                    ratio >= minContrast
                )
            }
        }
    }

    private fun relativeLuminance(argb: Int): Double {
        fun linear(channel: Int): Double {
            val s = channel / 255.0
            return if (s <= 0.03928) s / 12.92 else ((s + 0.055) / 1.055).pow(2.4)
        }
        val r = linear((argb ushr 16) and 0xFF)
        val g = linear((argb ushr 8) and 0xFF)
        val b = linear(argb and 0xFF)
        return 0.2126 * r + 0.7152 * g + 0.0722 * b
    }

    private fun wcagContrast(c1: Int, c2: Int): Double {
        val l1 = relativeLuminance(c1)
        val l2 = relativeLuminance(c2)
        return (max(l1, l2) + 0.05) / (min(l1, l2) + 0.05)
    }
}
