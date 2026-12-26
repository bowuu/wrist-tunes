package io.github.wristtunes.data.repository

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.edit
import io.github.wristtunes.data.api.MediaServerApi
import io.github.wristtunes.data.model.DownloadQuality
import io.github.wristtunes.data.model.LibrarySection
import io.github.wristtunes.data.model.StreamQuality
import io.github.wristtunes.data.settings.SettingsRepository
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class MultiLibrarySectionTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private lateinit var server: MockWebServer
    private lateinit var api: MediaServerApi

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
        api = MediaServerApi(
            httpClient = OkHttpClient(),
            accountBaseUrl = server.url("/").toString().trimEnd('/')
        )
    }

    @After
    fun tearDown() {
        server.shutdown()
    }

    @Test
    fun `getMusicSections filters strictly to artist sections in server order`() = runTest {
        val body = """
            {
              "MediaContainer": {
                "size": 4,
                "Directory": [
                  { "key": "1", "type": "movie", "title": "Movies" },
                  { "key": "4", "type": "artist", "title": "DiverseM" },
                  { "key": "7", "type": "show", "title": "TV Shows" },
                  { "key": "9", "type": "artist", "title": "Hi-Res FLAC" }
                ]
              }
            }
        """.trimIndent()
        server.enqueue(MockResponse().setBody(body).setResponseCode(200))

        val sections = api.getMusicSections(server.url("/").toString().trimEnd('/'), "tok")
        assertEquals(
            listOf(
                LibrarySection(id = "4", title = "DiverseM", type = "artist"),
                LibrarySection(id = "9", title = "Hi-Res FLAC", type = "artist")
            ),
            sections
        )
    }

    @Test
    fun `resolveActiveSection preserves selected library and falls back only when missing`() {
        val diverseM = LibrarySection(id = "4", title = "DiverseM", type = "artist")
        val hiRes = LibrarySection(id = "9", title = "Hi-Res FLAC", type = "artist")
        val renamedHiRes = hiRes.copy(title = "Lossless")

        assertEquals(hiRes, ServerAuthRepository.resolveActiveSection(listOf(diverseM, hiRes), "9"))
        assertEquals(renamedHiRes, ServerAuthRepository.resolveActiveSection(listOf(diverseM, renamedHiRes), "9"))
        assertEquals(diverseM, ServerAuthRepository.resolveActiveSection(listOf(diverseM, hiRes), "99"))
        assertEquals(diverseM, ServerAuthRepository.resolveActiveSection(listOf(diverseM, hiRes), ""))
        assertNull(ServerAuthRepository.resolveActiveSection(emptyList(), "9"))
    }

    @Test
    fun `active section id and title persist across edits and clearing`() = runTest {
        val memoryStore = InMemoryPreferencesDataStore()

        memoryStore.edit { prefs ->
            SettingsRepository.writeActiveSection(prefs, "9", "Hi-Res FLAC")
        }
        assertEquals(
            "9" to "Hi-Res FLAC",
            SettingsRepository.readActiveSection(memoryStore.data.first())
        )

        memoryStore.edit { prefs ->
            SettingsRepository.writeActiveSection(prefs, "4", "DiverseM")
        }
        assertEquals(
            "4" to "DiverseM",
            SettingsRepository.readActiveSection(memoryStore.data.first())
        )

        memoryStore.edit { prefs ->
            SettingsRepository.writeActiveSection(prefs, "", "")
        }
        assertEquals(
            "" to "",
            SettingsRepository.readActiveSection(memoryStore.data.first())
        )

        // Verify real PreferenceDataStore disk persistence (single write avoids Windows NTFS renameTo limitation on overwrite).
        val storeFile = java.io.File(tempFolder.root, "settings_disk_test.preferences_pb")
        val diskStore = PreferenceDataStoreFactory.create(
            scope = backgroundScope,
            produceFile = { storeFile }
        )
        diskStore.edit { prefs ->
            SettingsRepository.writeActiveSection(prefs, "9", "Hi-Res FLAC")
        }
        assertEquals(
            "9" to "Hi-Res FLAC",
            SettingsRepository.readActiveSection(diskStore.data.first())
        )
    }

    private class InMemoryPreferencesDataStore : androidx.datastore.core.DataStore<androidx.datastore.preferences.core.Preferences> {
        private val state = kotlinx.coroutines.flow.MutableStateFlow(
            androidx.datastore.preferences.core.emptyPreferences()
        )
        override val data = state
        override suspend fun updateData(
            transform: suspend (t: androidx.datastore.preferences.core.Preferences) -> androidx.datastore.preferences.core.Preferences
        ): androidx.datastore.preferences.core.Preferences {
            val next = transform(state.value)
            state.value = next
            return next
        }
    }

    @Test
    fun `quality labels match round-display picker copy`() {
        assertEquals("128 kbps Opus", StreamQuality.EFFICIENT.label)
        assertEquals("192 kbps Opus", StreamQuality.HIGH.label)
        assertEquals("Original", StreamQuality.ORIGINAL.label)

        assertEquals("128 kbps Opus", DownloadQuality.EFFICIENT.label)
        assertEquals("192 kbps Opus", DownloadQuality.HIGH.label)
        assertEquals("Original", DownloadQuality.ORIGINAL.label)
    }
}
