package io.github.wristtunes.data.model

import androidx.datastore.preferences.core.mutablePreferencesOf
import io.github.wristtunes.data.settings.SettingsRepository
import io.github.wristtunes.ui.screens.AmbientGlowProcessor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PlaylistPinningAndPlayerBackgroundTest {

    @Test
    fun `player background defaults to PURE_BLACK and round-trips all 3 modes through DataStore`() {
        assertEquals(3, PlayerBackgroundMode.entries.size)
        assertEquals(PlayerBackgroundMode.PURE_BLACK, PlayerBackgroundMode.DEFAULT)
        assertEquals(PlayerBackgroundMode.PURE_BLACK, AppSettings().playerBackgroundMode)
        assertEquals(PlayerBackgroundMode.PURE_BLACK, PlayerBackgroundMode.fromStored(null))
        assertEquals(PlayerBackgroundMode.PURE_BLACK, PlayerBackgroundMode.fromStored("INVALID"))
        assertEquals(PlayerBackgroundMode.SUBTLE_ART, PlayerBackgroundMode.fromStored("SUBTLE_ART"))
        assertEquals(PlayerBackgroundMode.FOCUSED_ART, PlayerBackgroundMode.fromStored("FOCUSED_ART"))

        val prefs = mutablePreferencesOf()
        assertEquals(PlayerBackgroundMode.PURE_BLACK, SettingsRepository.readPlayerBackgroundMode(prefs))

        SettingsRepository.writePlayerBackgroundMode(prefs, PlayerBackgroundMode.SUBTLE_ART)
        assertEquals(PlayerBackgroundMode.SUBTLE_ART, SettingsRepository.readPlayerBackgroundMode(prefs))

        SettingsRepository.writePlayerBackgroundMode(prefs, PlayerBackgroundMode.FOCUSED_ART)
        assertEquals(PlayerBackgroundMode.FOCUSED_ART, SettingsRepository.readPlayerBackgroundMode(prefs))

        SettingsRepository.writePlayerBackgroundMode(prefs, PlayerBackgroundMode.PURE_BLACK)
        assertEquals(PlayerBackgroundMode.PURE_BLACK, SettingsRepository.readPlayerBackgroundMode(prefs))
    }

    @Test
    fun `ambient glow processor dims pure white covers, keeps dark vivid covers rich, and blurs edges`() {
        val size = 8
        val white = IntArray(size * size) { 0xFFFFFFFF.toInt() }
        AmbientGlowProcessor.processInPlace(white, size, size, radius = 2, passes = 2)
        val whiteOut = white[0]
        val whiteR = (whiteOut ushr 16) and 0xFF
        val whiteG = (whiteOut ushr 8) and 0xFF
        val whiteB = whiteOut and 0xFF
        assertTrue("Expected white cover to be dimmed below 130, got $whiteR", whiteR in 80..120)
        assertEquals(whiteR, whiteG)
        assertEquals(whiteG, whiteB)

        // Moody dark neon magenta/navy cover stays un-dimmed and gains saturation.
        val moody = IntArray(size * size) { idx ->
            if (idx % size < size / 2) 0xFF6A2048.toInt() else 0xFF14182E.toInt()
        }
        AmbientGlowProcessor.processInPlace(moody, size, size, radius = 2, passes = 2)
        val mid = moody[3 * size + 3]
        val midR = (mid ushr 16) and 0xFF
        val midG = (mid ushr 8) and 0xFF
        val midB = mid and 0xFF
        assertTrue("Expected moody cover to blend smoothly across seam", midR > midG && midR < 0x6A)
        assertTrue("Expected blended pixels to retain opaque alpha", (mid ushr 24) == 0xFF)
        assertTrue("Expected blue channel to stay present", midB > 0x18)

        // Tiny / degenerate 1x1 input is handled safely without throwing.
        val single = intArrayOf(0xFF000000.toInt())
        AmbientGlowProcessor.processInPlace(single, 1, 1)
        assertEquals(0xFF000000.toInt(), single[0])
    }

    @Test
    fun `pinned playlist keys toggle and persist in DataStore preferences`() {
        val prefs = mutablePreferencesOf()
        assertTrue(SettingsRepository.readPinnedPlaylistKeys(prefs).isEmpty())

        assertFalse(SettingsRepository.togglePinnedPlaylistKey(prefs, "   "))
        assertTrue(SettingsRepository.togglePinnedPlaylistKey(prefs, "pl_2"))
        assertTrue(SettingsRepository.togglePinnedPlaylistKey(prefs, "pl_1"))
        assertEquals(setOf("pl_1", "pl_2"), SettingsRepository.readPinnedPlaylistKeys(prefs))

        assertFalse(SettingsRepository.togglePinnedPlaylistKey(prefs, "pl_2"))
        assertEquals(setOf("pl_1"), SettingsRepository.readPinnedPlaylistKeys(prefs))
    }

    @Test
    fun `playlist sorter orders pinned first then case-insensitive title ascending`() {
        val playlists = listOf(
            MediaPlaylist(ratingKey = "1", title = "zeta"),
            MediaPlaylist(ratingKey = "2", title = "Alpha"),
            MediaPlaylist(ratingKey = "3", title = "midday"),
            MediaPlaylist(ratingKey = "4", title = "bravo"),
            MediaPlaylist(ratingKey = "5", title = "alpha")
        )

        val sorted = PlaylistSorter.sort(playlists, pinnedKeys = setOf("1", "4"))
        assertEquals(
            listOf("4", "1", "2", "5", "3"),
            sorted.map { it.ratingKey }
        )
    }

    @Test
    fun `logout keeps offline-downloaded pinned playlists and clears server-only pins`() {
        val prefs = mutablePreferencesOf()
        SettingsRepository.togglePinnedPlaylistKey(prefs, "pl_offline")
        SettingsRepository.writePinnedPlaylistTitle(prefs, "pl_offline", "Harbor Walk")
        SettingsRepository.togglePinnedPlaylistKey(prefs, "pl_cloud")
        SettingsRepository.writePinnedPlaylistTitle(prefs, "pl_cloud", "Server Mix")

        SettingsRepository.prunePinnedPlaylistsForLogout(
            prefs = prefs,
            downloadedPlaylistKeys = setOf("playlist:pl_offline", "pl_unpinned_offline")
        )

        assertEquals(setOf("pl_offline"), SettingsRepository.readPinnedPlaylistKeys(prefs))
        assertEquals(mapOf("pl_offline" to "Harbor Walk"), SettingsRepository.readPinnedPlaylistTitles(prefs))

        // When no pinned playlists have offline tracks, both keys and titles are cleared.
        SettingsRepository.prunePinnedPlaylistsForLogout(
            prefs = prefs,
            downloadedPlaylistKeys = emptySet()
        )
        assertTrue(SettingsRepository.readPinnedPlaylistKeys(prefs).isEmpty())
        assertTrue(SettingsRepository.readPinnedPlaylistTitles(prefs).isEmpty())
    }
}
