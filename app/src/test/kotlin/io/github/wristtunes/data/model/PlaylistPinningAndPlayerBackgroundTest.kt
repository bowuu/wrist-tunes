package io.github.wristtunes.data.model

import androidx.datastore.preferences.core.mutablePreferencesOf
import io.github.wristtunes.data.settings.SettingsRepository
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PlaylistPinningAndPlayerBackgroundTest {

    @Test
    fun `player background defaults to PURE_BLACK and round-trips through DataStore preferences`() {
        assertEquals(PlayerBackgroundMode.PURE_BLACK, PlayerBackgroundMode.DEFAULT)
        assertEquals(PlayerBackgroundMode.PURE_BLACK, AppSettings().playerBackgroundMode)
        assertEquals(PlayerBackgroundMode.PURE_BLACK, PlayerBackgroundMode.fromStored(null))
        assertEquals(PlayerBackgroundMode.PURE_BLACK, PlayerBackgroundMode.fromStored("INVALID"))
        assertEquals(PlayerBackgroundMode.SUBTLE_ART, PlayerBackgroundMode.fromStored("SUBTLE_ART"))

        val prefs = mutablePreferencesOf()
        assertEquals(PlayerBackgroundMode.PURE_BLACK, SettingsRepository.readPlayerBackgroundMode(prefs))

        SettingsRepository.writePlayerBackgroundMode(prefs, PlayerBackgroundMode.SUBTLE_ART)
        assertEquals(PlayerBackgroundMode.SUBTLE_ART, SettingsRepository.readPlayerBackgroundMode(prefs))

        SettingsRepository.writePlayerBackgroundMode(prefs, PlayerBackgroundMode.PURE_BLACK)
        assertEquals(PlayerBackgroundMode.PURE_BLACK, SettingsRepository.readPlayerBackgroundMode(prefs))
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
}
