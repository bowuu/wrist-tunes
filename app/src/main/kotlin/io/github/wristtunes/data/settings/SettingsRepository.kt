package io.github.wristtunes.data.settings

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.MutablePreferences
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import io.github.wristtunes.BuildConfig
import io.github.wristtunes.data.api.MediaServerApi
import io.github.wristtunes.data.api.MediaUrlBuilder
import io.github.wristtunes.data.api.ProtocolHeaders
import io.github.wristtunes.data.model.AccentColor
import io.github.wristtunes.data.model.AppSettings
import io.github.wristtunes.data.model.DownloadQuality
import io.github.wristtunes.data.model.OfflineStorageLimit
import io.github.wristtunes.data.model.PlayerBackgroundMode
import io.github.wristtunes.data.model.ProgressRingStyle
import io.github.wristtunes.data.model.RatingControlMode
import io.github.wristtunes.data.model.SavedServer
import io.github.wristtunes.data.model.StreamQuality
import io.github.wristtunes.data.network.DataUsageSnapshot
import io.github.wristtunes.data.network.DataUsageStorage
import io.github.wristtunes.data.update.AvailableUpdate
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.serialization.encodeToString
import java.util.UUID

private val Context.settingsDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "wristtunes_settings"
)

class SettingsRepository(
    private val context: Context,
    private val onAuthChanged: (
        clientId: String,
        baseUrl: String,
        token: String,
        allowedOrigins: Set<String>
    ) -> Unit = { _, _, _, _ -> }
) {

    private val json = MediaServerApi.DefaultJson
    private val cacheLock = Any()
    private var cachedServersRaw: String? = null
    private var cachedServersParsed: List<SavedServer> = emptyList()
    private var cachedUpdateRaw: String? = null
    private var cachedUpdateParsed: AvailableUpdate? = null
    private var cachedPinnedTitlesRaw: String? = null
    private var cachedPinnedTitlesParsed: Map<String, String> = emptyMap()

    val settingsFlow: Flow<AppSettings> = context.settingsDataStore.data.map { prefs ->
        val savedServers = parseSavedServers(prefs[KEY_SAVED_SERVERS])

        val cachedUpdateJson = prefs[KEY_CACHED_UPDATE_JSON]
        val cachedUpdate = if (!cachedUpdateJson.isNullOrBlank()) {
            synchronized(cacheLock) {
                if (cachedUpdateJson == cachedUpdateRaw) {
                    cachedUpdateParsed
                } else {
                    runCatching { json.decodeFromString<AvailableUpdate>(cachedUpdateJson) }
                        .getOrNull()
                        .also {
                            cachedUpdateRaw = cachedUpdateJson
                            cachedUpdateParsed = it
                        }
                }
            }
        } else {
            null
        }

        val pinnedTitlesJson = prefs[KEY_PINNED_PLAYLIST_TITLES]
        val pinnedPlaylistTitles = if (!pinnedTitlesJson.isNullOrBlank()) {
            synchronized(cacheLock) {
                if (pinnedTitlesJson == cachedPinnedTitlesRaw) {
                    cachedPinnedTitlesParsed
                } else {
                    runCatching { json.decodeFromString<Map<String, String>>(pinnedTitlesJson) }
                        .getOrDefault(emptyMap())
                        .also {
                            cachedPinnedTitlesRaw = pinnedTitlesJson
                            cachedPinnedTitlesParsed = it
                        }
                }
            }
        } else {
            emptyMap()
        }

        AppSettings(
            activeBaseUrl = prefs[KEY_ACTIVE_BASE_URL].orEmpty(),
            activeToken = prefs[KEY_ACTIVE_TOKEN].orEmpty(),
            accountToken = prefs[KEY_ACCOUNT_TOKEN].orEmpty(),
            activeServerId = prefs[KEY_ACTIVE_SERVER_ID].orEmpty(),
            activeServerName = prefs[KEY_ACTIVE_SERVER_NAME].orEmpty(),
            activeSectionId = prefs[KEY_ACTIVE_SECTION_ID].orEmpty(),
            activeSectionTitle = prefs[KEY_ACTIVE_SECTION_TITLE].orEmpty(),
            streamQuality = StreamQuality.fromStored(prefs[KEY_STREAM_QUALITY]),
            downloadQuality = DownloadQuality.fromStored(prefs[KEY_DOWNLOAD_QUALITY]),
            accentColor = AccentColor.fromStored(prefs[KEY_ACCENT_COLOR]),
            playerBackgroundMode = PlayerBackgroundMode.fromStored(prefs[KEY_PLAYER_BACKGROUND_MODE]),
            progressRingStyle = ProgressRingStyle.fromStored(prefs[KEY_PROGRESS_RING_STYLE]),
            ratingControlMode = RatingControlMode.fromStored(prefs[KEY_RATING_CONTROL_MODE]),
            pinnedPlaylistKeys = readPinnedPlaylistKeys(prefs),
            pinnedPlaylistTitles = pinnedPlaylistTitles,
            loudnessLevelingEnabled = prefs[KEY_LOUDNESS_LEVELING] ?: true,
            audioOffloadEnabled = readAudioOffloadEnabled(prefs),
            requireBluetoothForPlayback = prefs[KEY_REQUIRE_BLUETOOTH] ?: true,
            offlineStorageLimit = OfflineStorageLimit.fromStored(prefs[KEY_OFFLINE_STORAGE_LIMIT]),
            downloadOnWifiOnly = readDownloadOnWifiOnly(prefs),
            warnLargeLteDownloads = prefs[KEY_WARN_LARGE_LTE_DOWNLOADS] ?: true,
            clientIdentifier = prefs[KEY_CLIENT_ID].orEmpty(),
            savedServers = savedServers,
            lastPlayedTrackKey = prefs[KEY_LAST_TRACK_KEY].orEmpty(),
            lastPlayedTitle = prefs[KEY_LAST_TITLE].orEmpty(),
            lastPlayedArtist = prefs[KEY_LAST_ARTIST].orEmpty(),
            lastPlayedAlbum = prefs[KEY_LAST_ALBUM].orEmpty(),
            lastPlayedOfflineOnly = prefs[KEY_LAST_OFFLINE_ONLY] ?: false,
            autoCheckUpdates = prefs[KEY_AUTO_CHECK_UPDATES] ?: true,
            lastUpdateCheckEpochMs = prefs[KEY_LAST_UPDATE_CHECK_MS] ?: 0L,
            cachedAvailableUpdate = cachedUpdate
        )
    }

    /**
     * Ensures a persistent random client identifier exists and optionally seeds
     * `BuildConfig.MEDIA_SERVER_URL` / `MEDIA_SERVER_TOKEN` for the dev fast path.
     */
    suspend fun ensureInitialized(): AppSettings {
        val current = context.settingsDataStore.data.first()
        val needsClientId = current[KEY_CLIENT_ID].isNullOrBlank()
        val needsAccentMigration = current[KEY_ACCENT_COLOR] == LEGACY_ACCENT_AMBER
        val signedOut = current[KEY_MANUAL_SIGN_OUT] ?: false
        val hasCreds = !current[KEY_ACTIVE_BASE_URL].isNullOrBlank() &&
            !current[KEY_ACTIVE_TOKEN].isNullOrBlank()
        val devUrl = BuildConfig.MEDIA_SERVER_URL
        val devToken = BuildConfig.MEDIA_SERVER_TOKEN
        val needsDevSeed = BuildConfig.DEBUG &&
            !signedOut &&
            !hasCreds &&
            devUrl.isNotBlank() &&
            devToken.isNotBlank()

        val prefs = if (needsClientId || needsAccentMigration || needsDevSeed) {
            context.settingsDataStore.edit { mutablePrefs ->
                if (mutablePrefs[KEY_CLIENT_ID].isNullOrBlank()) {
                    mutablePrefs[KEY_CLIENT_ID] = UUID.randomUUID().toString()
                }
                migrateLegacyAccentColor(mutablePrefs)
                val stillSignedOut = mutablePrefs[KEY_MANUAL_SIGN_OUT] ?: false
                val stillHasCreds = !mutablePrefs[KEY_ACTIVE_BASE_URL].isNullOrBlank() &&
                    !mutablePrefs[KEY_ACTIVE_TOKEN].isNullOrBlank()
                if (BuildConfig.DEBUG && !stillSignedOut && !stillHasCreds &&
                    devUrl.isNotBlank() && devToken.isNotBlank()
                ) {
                    mutablePrefs[KEY_ACTIVE_BASE_URL] = MediaUrlBuilder.normalizeBaseUrl(devUrl)
                    mutablePrefs[KEY_ACTIVE_TOKEN] = devToken.trim()
                    mutablePrefs[KEY_ACTIVE_SERVER_NAME] = "Dev Server"
                }
            }
        } else {
            current
        }
        notifyAuthChanged(prefs)
        return settingsFlow.first()
    }

    suspend fun saveServerCredentials(
        baseUrl: String,
        token: String,
        serverId: String = "",
        serverName: String = "Media Server",
        accountToken: String? = null,
        sectionId: String = "",
        sectionTitle: String = ""
    ) {
        val normalizedUrl = MediaUrlBuilder.normalizeBaseUrl(baseUrl)
        val trimmedToken = token.trim()
        val updated = context.settingsDataStore.edit { prefs ->
            prefs[KEY_ACTIVE_BASE_URL] = normalizedUrl
            prefs[KEY_ACTIVE_TOKEN] = trimmedToken
            prefs[KEY_ACTIVE_SERVER_ID] = serverId
            prefs[KEY_ACTIVE_SERVER_NAME] = serverName
            prefs[KEY_MANUAL_SIGN_OUT] = false
            if (accountToken != null) {
                prefs[KEY_ACCOUNT_TOKEN] = accountToken
            }
            if (sectionId.isNotBlank()) {
                prefs[KEY_ACTIVE_SECTION_ID] = sectionId
                prefs[KEY_ACTIVE_SECTION_TITLE] = sectionTitle
            } else {
                prefs.remove(KEY_ACTIVE_SECTION_ID)
                prefs.remove(KEY_ACTIVE_SECTION_TITLE)
            }
        }
        notifyAuthChanged(updated)
    }

    suspend fun saveDiscoveredServers(accountToken: String, servers: List<SavedServer>) {
        val updated = context.settingsDataStore.edit { prefs ->
            prefs[KEY_ACCOUNT_TOKEN] = accountToken
            prefs[KEY_SAVED_SERVERS] = json.encodeToString(servers)
        }
        notifyAuthChanged(updated)
    }

    /**
     * Switches `active_base_url` after automatic failover only if the user is still signed into
     * the same server and the stored base URL still matches [expectedOldBaseUrl].
     */
    suspend fun updateActiveBaseUrlIfMatches(
        expectedServerId: String,
        expectedOldBaseUrl: String,
        newBaseUrl: String
    ): Boolean {
        val normalizedNew = MediaUrlBuilder.normalizeBaseUrl(newBaseUrl)
        if (expectedServerId.isBlank() || normalizedNew.isBlank()) return false
        var updatedPrefs: Preferences? = null
        var applied = false
        context.settingsDataStore.edit { prefs ->
            val currentServerId = prefs[KEY_ACTIVE_SERVER_ID].orEmpty()
            val currentBaseUrl = prefs[KEY_ACTIVE_BASE_URL].orEmpty()
            val currentToken = prefs[KEY_ACTIVE_TOKEN].orEmpty()
            if (currentServerId == expectedServerId &&
                currentToken.isNotBlank() &&
                MediaUrlBuilder.sameOrigin(currentBaseUrl, expectedOldBaseUrl)
            ) {
                prefs[KEY_ACTIVE_BASE_URL] = normalizedNew
                updatedPrefs = prefs.toPreferences()
                applied = true
            }
        }
        if (applied) {
            updatedPrefs?.let(::notifyAuthChanged)
        }
        return applied
    }

    suspend fun setActiveSection(sectionId: String, sectionTitle: String) {
        context.settingsDataStore.edit { prefs ->
            writeActiveSection(prefs, sectionId, sectionTitle)
        }
    }

    suspend fun setStreamQuality(quality: StreamQuality) {
        context.settingsDataStore.edit { prefs ->
            prefs[KEY_STREAM_QUALITY] = quality.name
        }
    }

    suspend fun setDownloadQuality(quality: DownloadQuality) {
        context.settingsDataStore.edit { prefs ->
            prefs[KEY_DOWNLOAD_QUALITY] = quality.name
        }
    }

    suspend fun setAccentColor(accentColor: AccentColor) {
        context.settingsDataStore.edit { prefs ->
            prefs[KEY_ACCENT_COLOR] = accentColor.name
        }
    }

    suspend fun setPlayerBackgroundMode(mode: PlayerBackgroundMode) {
        context.settingsDataStore.edit { prefs ->
            prefs[KEY_PLAYER_BACKGROUND_MODE] = mode.name
        }
    }

    suspend fun setProgressRingStyle(style: ProgressRingStyle) {
        context.settingsDataStore.edit { prefs ->
            prefs[KEY_PROGRESS_RING_STYLE] = style.name
        }
    }

    suspend fun setRatingControlMode(mode: RatingControlMode) {
        context.settingsDataStore.edit { prefs ->
            prefs[KEY_RATING_CONTROL_MODE] = mode.name
        }
    }

    suspend fun togglePinnedPlaylist(ratingKey: String, title: String = ""): Boolean {
        val normalized = ratingKey.trim()
        if (normalized.isEmpty()) return false
        var isNowPinned = false
        context.settingsDataStore.edit { prefs ->
            isNowPinned = togglePinnedPlaylistKey(prefs, normalized)
            val titles = readPinnedPlaylistTitles(prefs, json).toMutableMap()
            if (isNowPinned && title.isNotBlank()) {
                titles[normalized] = title.trim()
            } else if (!isNowPinned) {
                titles.remove(normalized)
            }
            prefs[KEY_PINNED_PLAYLIST_TITLES] = json.encodeToString(titles)
        }
        return isNowPinned
    }

    suspend fun setDownloadOnWifiOnly(wifiOnly: Boolean) {
        context.settingsDataStore.edit { prefs ->
            prefs[KEY_DOWNLOAD_WIFI_ONLY] = wifiOnly
        }
    }

    suspend fun setLoudnessLevelingEnabled(enabled: Boolean) {
        context.settingsDataStore.edit { prefs ->
            prefs[KEY_LOUDNESS_LEVELING] = enabled
        }
    }

    suspend fun setAudioOffloadEnabled(enabled: Boolean) {
        context.settingsDataStore.edit { prefs ->
            writeAudioOffloadEnabled(prefs, enabled)
        }
    }

    suspend fun setRequireBluetooth(required: Boolean) {
        context.settingsDataStore.edit { prefs ->
            prefs[KEY_REQUIRE_BLUETOOTH] = required
        }
    }

    suspend fun setOfflineStorageLimit(limit: OfflineStorageLimit) {
        context.settingsDataStore.edit { prefs ->
            prefs[KEY_OFFLINE_STORAGE_LIMIT] = limit.name
        }
    }

    suspend fun setWarnLargeLteDownloads(enabled: Boolean) {
        context.settingsDataStore.edit { prefs ->
            prefs[KEY_WARN_LARGE_LTE_DOWNLOADS] = enabled
        }
    }

    suspend fun setAutoCheckUpdates(enabled: Boolean) {
        context.settingsDataStore.edit { prefs ->
            prefs[KEY_AUTO_CHECK_UPDATES] = enabled
        }
    }

    suspend fun setLastUpdateCheckEpochMs(epochMs: Long) {
        context.settingsDataStore.edit { prefs ->
            prefs[KEY_LAST_UPDATE_CHECK_MS] = epochMs.coerceAtLeast(0L)
        }
    }

    suspend fun setCachedAvailableUpdate(update: AvailableUpdate) {
        context.settingsDataStore.edit { prefs ->
            prefs[KEY_CACHED_UPDATE_JSON] = json.encodeToString(update)
        }
    }

    suspend fun clearCachedAvailableUpdate() {
        context.settingsDataStore.edit { prefs ->
            prefs.remove(KEY_CACHED_UPDATE_JSON)
        }
    }

    /**
     * Atomically updates the last update check timestamp and cached release metadata in a single
     * DataStore write so cold-boot update checks avoid back-to-back disk transactions.
     */
    suspend fun recordUpdateCheck(epochMs: Long, availableUpdate: AvailableUpdate?) {
        context.settingsDataStore.edit { prefs ->
            prefs[KEY_LAST_UPDATE_CHECK_MS] = epochMs.coerceAtLeast(0L)
            if (availableUpdate != null) {
                prefs[KEY_CACHED_UPDATE_JSON] = json.encodeToString(availableUpdate)
            } else {
                prefs.remove(KEY_CACHED_UPDATE_JSON)
            }
        }
    }

    val dataUsageStorage: DataUsageStorage = object : DataUsageStorage {
        override suspend fun load(): DataUsageSnapshot = readDataUsage()

        override suspend fun addDeltasAndEnsureSince(
            wifiDelta: Long,
            cellularDelta: Long,
            otherDelta: Long,
            nowEpochMs: Long
        ): DataUsageSnapshot = addDataUsageDeltas(wifiDelta, cellularDelta, otherDelta, nowEpochMs)

        override suspend fun reset(nowEpochMs: Long): DataUsageSnapshot = resetDataUsage(nowEpochMs)
    }

    suspend fun readDataUsage(): DataUsageSnapshot =
        readDataUsagePrefs(context.settingsDataStore.data.first())

    suspend fun addDataUsageDeltas(
        wifiDelta: Long,
        cellularDelta: Long,
        otherDelta: Long,
        nowEpochMs: Long = System.currentTimeMillis()
    ): DataUsageSnapshot {
        val updated = context.settingsDataStore.edit { prefs ->
            applyDataUsageDeltas(prefs, wifiDelta, cellularDelta, otherDelta, nowEpochMs)
        }
        return readDataUsagePrefs(updated)
    }

    suspend fun resetDataUsage(nowEpochMs: Long = System.currentTimeMillis()): DataUsageSnapshot {
        val updated = context.settingsDataStore.edit { prefs ->
            writeDataUsageReset(prefs, nowEpochMs)
        }
        return readDataUsagePrefs(updated)
    }

    suspend fun updateLastPlayed(
        trackKey: String,
        title: String,
        artist: String,
        album: String,
        offlineOnly: Boolean
    ) {
        context.settingsDataStore.edit { prefs ->
            prefs[KEY_LAST_TRACK_KEY] = trackKey
            prefs[KEY_LAST_TITLE] = title
            prefs[KEY_LAST_ARTIST] = artist
            prefs[KEY_LAST_ALBUM] = album
            prefs[KEY_LAST_OFFLINE_ONLY] = offlineOnly
        }
    }

    suspend fun clearCredentials(downloadedPlaylistKeys: Set<String> = emptySet()) {
        val updated = context.settingsDataStore.edit { prefs ->
            prefs.remove(KEY_ACTIVE_BASE_URL)
            prefs.remove(KEY_ACTIVE_TOKEN)
            prefs.remove(KEY_ACCOUNT_TOKEN)
            prefs.remove(KEY_ACTIVE_SERVER_ID)
            prefs.remove(KEY_ACTIVE_SERVER_NAME)
            prefs.remove(KEY_ACTIVE_SECTION_ID)
            prefs.remove(KEY_ACTIVE_SECTION_TITLE)
            prefs.remove(KEY_SAVED_SERVERS)
            prunePinnedPlaylistsForLogout(prefs, downloadedPlaylistKeys, json)
            prefs[KEY_MANUAL_SIGN_OUT] = true
        }
        onAuthChanged(updated[KEY_CLIENT_ID].orEmpty(), "", "", emptySet())
    }

    private fun parseSavedServers(serversJson: String?): List<SavedServer> =
        if (!serversJson.isNullOrBlank()) {
            synchronized(cacheLock) {
                if (serversJson == cachedServersRaw) {
                    cachedServersParsed
                } else {
                    runCatching { json.decodeFromString<List<SavedServer>>(serversJson) }
                        .getOrDefault(emptyList())
                        .also {
                            cachedServersRaw = serversJson
                            cachedServersParsed = it
                        }
                }
            }
        } else {
            emptyList()
        }

    private fun notifyAuthChanged(prefs: Preferences) {
        val baseUrl = prefs[KEY_ACTIVE_BASE_URL].orEmpty()
        val token = prefs[KEY_ACTIVE_TOKEN].orEmpty()
        val allowedOrigins = if (baseUrl.isNotBlank() && token.isNotBlank()) {
            ProtocolHeaders.buildVerifiedOrigins(
                activeBaseUrl = baseUrl,
                activeServerId = prefs[KEY_ACTIVE_SERVER_ID].orEmpty(),
                savedServers = parseSavedServers(prefs[KEY_SAVED_SERVERS])
            )
        } else {
            emptySet()
        }
        onAuthChanged(
            prefs[KEY_CLIENT_ID].orEmpty(),
            baseUrl,
            token,
            allowedOrigins
        )
    }

    companion object {
        internal const val LEGACY_ACCENT_AMBER = "AMBER"
        private val KEY_ACTIVE_BASE_URL = stringPreferencesKey("active_base_url")
        private val KEY_ACTIVE_TOKEN = stringPreferencesKey("active_token")
        private val KEY_ACCOUNT_TOKEN = stringPreferencesKey("account_token")
        private val KEY_ACTIVE_SERVER_ID = stringPreferencesKey("active_server_id")
        private val KEY_ACTIVE_SERVER_NAME = stringPreferencesKey("active_server_name")
        private val KEY_ACTIVE_SECTION_ID = stringPreferencesKey("active_section_id")
        private val KEY_ACTIVE_SECTION_TITLE = stringPreferencesKey("active_section_title")
        private val KEY_STREAM_QUALITY = stringPreferencesKey("stream_quality")
        private val KEY_DOWNLOAD_QUALITY = stringPreferencesKey("download_quality")
        private val KEY_ACCENT_COLOR = stringPreferencesKey("accent_color")
        private val KEY_PLAYER_BACKGROUND_MODE = stringPreferencesKey("player_background_mode")
        private val KEY_PROGRESS_RING_STYLE = stringPreferencesKey("progress_ring_style")
        private val KEY_RATING_CONTROL_MODE = stringPreferencesKey("rating_control_mode")
        private val KEY_PINNED_PLAYLIST_KEYS = stringSetPreferencesKey("pinned_playlist_keys")
        private val KEY_PINNED_PLAYLIST_TITLES = stringPreferencesKey("pinned_playlist_titles_json")
        private val KEY_LOUDNESS_LEVELING = booleanPreferencesKey("loudness_leveling_enabled")
        private val KEY_AUDIO_OFFLOAD = booleanPreferencesKey("audio_offload_enabled")
        private val KEY_REQUIRE_BLUETOOTH = booleanPreferencesKey("require_bluetooth")
        private val KEY_OFFLINE_STORAGE_LIMIT = stringPreferencesKey("offline_storage_limit")
        private val KEY_DOWNLOAD_WIFI_ONLY = booleanPreferencesKey("download_on_wifi_only")
        private val KEY_WARN_LARGE_LTE_DOWNLOADS = booleanPreferencesKey("warn_large_lte_downloads")
        private val KEY_CLIENT_ID = stringPreferencesKey("client_identifier")
        private val KEY_SAVED_SERVERS = stringPreferencesKey("saved_servers_json")
        private val KEY_MANUAL_SIGN_OUT = booleanPreferencesKey("manual_sign_out")
        private val KEY_LAST_TRACK_KEY = stringPreferencesKey("last_track_key")
        private val KEY_LAST_TITLE = stringPreferencesKey("last_title")
        private val KEY_LAST_ARTIST = stringPreferencesKey("last_artist")
        private val KEY_LAST_ALBUM = stringPreferencesKey("last_album")
        private val KEY_LAST_OFFLINE_ONLY = booleanPreferencesKey("last_offline_only")
        private val KEY_AUTO_CHECK_UPDATES = booleanPreferencesKey("auto_check_updates")
        private val KEY_LAST_UPDATE_CHECK_MS = longPreferencesKey("last_update_check_epoch_ms")
        private val KEY_CACHED_UPDATE_JSON = stringPreferencesKey("cached_available_update_json")
        private val KEY_DATA_BYTES_WIFI = longPreferencesKey("data_bytes_wifi")
        private val KEY_DATA_BYTES_CELLULAR = longPreferencesKey("data_bytes_cellular")
        private val KEY_DATA_BYTES_OTHER = longPreferencesKey("data_bytes_other")
        private val KEY_DATA_USAGE_SINCE_MS = longPreferencesKey("data_usage_since_ms")

        internal fun readDataUsagePrefs(prefs: Preferences): DataUsageSnapshot = DataUsageSnapshot(
            wifiBytes = (prefs[KEY_DATA_BYTES_WIFI] ?: 0L).coerceAtLeast(0L),
            cellularBytes = (prefs[KEY_DATA_BYTES_CELLULAR] ?: 0L).coerceAtLeast(0L),
            otherBytes = (prefs[KEY_DATA_BYTES_OTHER] ?: 0L).coerceAtLeast(0L),
            sinceEpochMs = (prefs[KEY_DATA_USAGE_SINCE_MS] ?: 0L).coerceAtLeast(0L)
        )

        internal fun applyDataUsageDeltas(
            prefs: MutablePreferences,
            wifiDelta: Long,
            cellularDelta: Long,
            otherDelta: Long,
            nowEpochMs: Long
        ) {
            if (wifiDelta > 0L) {
                prefs[KEY_DATA_BYTES_WIFI] = (prefs[KEY_DATA_BYTES_WIFI] ?: 0L).coerceAtLeast(0L) + wifiDelta
            }
            if (cellularDelta > 0L) {
                prefs[KEY_DATA_BYTES_CELLULAR] = (prefs[KEY_DATA_BYTES_CELLULAR] ?: 0L).coerceAtLeast(0L) + cellularDelta
            }
            if (otherDelta > 0L) {
                prefs[KEY_DATA_BYTES_OTHER] = (prefs[KEY_DATA_BYTES_OTHER] ?: 0L).coerceAtLeast(0L) + otherDelta
            }
            if ((prefs[KEY_DATA_USAGE_SINCE_MS] ?: 0L) <= 0L) {
                prefs[KEY_DATA_USAGE_SINCE_MS] = nowEpochMs.coerceAtLeast(0L)
            }
        }

        internal fun writeDataUsageReset(prefs: MutablePreferences, nowEpochMs: Long) {
            prefs[KEY_DATA_BYTES_WIFI] = 0L
            prefs[KEY_DATA_BYTES_CELLULAR] = 0L
            prefs[KEY_DATA_BYTES_OTHER] = 0L
            prefs[KEY_DATA_USAGE_SINCE_MS] = nowEpochMs.coerceAtLeast(0L)
        }

        internal fun writeActiveSection(
            prefs: MutablePreferences,
            sectionId: String,
            sectionTitle: String
        ) {
            if (sectionId.isNotBlank()) {
                prefs[KEY_ACTIVE_SECTION_ID] = sectionId
                prefs[KEY_ACTIVE_SECTION_TITLE] = sectionTitle
            } else {
                prefs.remove(KEY_ACTIVE_SECTION_ID)
                prefs.remove(KEY_ACTIVE_SECTION_TITLE)
            }
        }

        internal fun readActiveSection(prefs: Preferences): Pair<String, String> =
            prefs[KEY_ACTIVE_SECTION_ID].orEmpty() to prefs[KEY_ACTIVE_SECTION_TITLE].orEmpty()

        internal fun togglePinnedPlaylistKey(
            prefs: MutablePreferences,
            ratingKey: String
        ): Boolean {
            val normalized = ratingKey.trim()
            if (normalized.isEmpty()) return false
            val current = prefs[KEY_PINNED_PLAYLIST_KEYS]?.toMutableSet() ?: mutableSetOf()
            val isNowPinned = if (current.contains(normalized)) {
                current.remove(normalized)
                false
            } else {
                current.add(normalized)
                true
            }
            prefs[KEY_PINNED_PLAYLIST_KEYS] = current
            return isNowPinned
        }

        internal fun readPinnedPlaylistKeys(prefs: Preferences): Set<String> =
            prefs[KEY_PINNED_PLAYLIST_KEYS] ?: emptySet()

        internal fun readPinnedPlaylistTitles(
            prefs: Preferences,
            json: kotlinx.serialization.json.Json = MediaServerApi.DefaultJson
        ): Map<String, String> {
            val raw = prefs[KEY_PINNED_PLAYLIST_TITLES] ?: return emptyMap()
            return runCatching { json.decodeFromString<Map<String, String>>(raw) }
                .getOrDefault(emptyMap())
        }

        internal fun writePinnedPlaylistTitle(
            prefs: MutablePreferences,
            ratingKey: String,
            title: String,
            json: kotlinx.serialization.json.Json = MediaServerApi.DefaultJson
        ) {
            val normalized = ratingKey.trim()
            if (normalized.isEmpty() || title.isBlank()) return
            val titles = readPinnedPlaylistTitles(prefs, json).toMutableMap()
            titles[normalized] = title.trim()
            prefs[KEY_PINNED_PLAYLIST_TITLES] = json.encodeToString(titles)
        }

        internal fun prunePinnedPlaylistsForLogout(
            prefs: MutablePreferences,
            downloadedPlaylistKeys: Set<String>,
            json: kotlinx.serialization.json.Json = MediaServerApi.DefaultJson
        ) {
            val normalizedDownloaded = downloadedPlaylistKeys
                .map { it.trim().removePrefix("playlist:") }
                .filter { it.isNotEmpty() }
                .toSet()
            val retainedKeys = readPinnedPlaylistKeys(prefs)
                .filterTo(LinkedHashSet()) { it in normalizedDownloaded }
            if (retainedKeys.isEmpty()) {
                prefs.remove(KEY_PINNED_PLAYLIST_KEYS)
                prefs.remove(KEY_PINNED_PLAYLIST_TITLES)
            } else {
                prefs[KEY_PINNED_PLAYLIST_KEYS] = retainedKeys
                val retainedTitles = readPinnedPlaylistTitles(prefs, json)
                    .filterKeys { it in retainedKeys }
                if (retainedTitles.isEmpty()) {
                    prefs.remove(KEY_PINNED_PLAYLIST_TITLES)
                } else {
                    prefs[KEY_PINNED_PLAYLIST_TITLES] = json.encodeToString(retainedTitles)
                }
            }
        }

        internal fun readDownloadOnWifiOnly(prefs: Preferences): Boolean =
            prefs[KEY_DOWNLOAD_WIFI_ONLY] ?: true

        internal fun writeDownloadOnWifiOnly(prefs: MutablePreferences, wifiOnly: Boolean) {
            prefs[KEY_DOWNLOAD_WIFI_ONLY] = wifiOnly
        }

        internal fun readAudioOffloadEnabled(prefs: Preferences): Boolean =
            prefs[KEY_AUDIO_OFFLOAD] ?: true

        internal fun writeAudioOffloadEnabled(prefs: MutablePreferences, enabled: Boolean) {
            prefs[KEY_AUDIO_OFFLOAD] = enabled
        }

        internal fun readPlayerBackgroundMode(prefs: Preferences): PlayerBackgroundMode =
            PlayerBackgroundMode.fromStored(prefs[KEY_PLAYER_BACKGROUND_MODE])

        internal fun writePlayerBackgroundMode(
            prefs: MutablePreferences,
            mode: PlayerBackgroundMode
        ) {
            prefs[KEY_PLAYER_BACKGROUND_MODE] = mode.name
        }

        internal fun readProgressRingStyle(prefs: Preferences): ProgressRingStyle =
            ProgressRingStyle.fromStored(prefs[KEY_PROGRESS_RING_STYLE])

        internal fun writeProgressRingStyle(
            prefs: MutablePreferences,
            style: ProgressRingStyle
        ) {
            prefs[KEY_PROGRESS_RING_STYLE] = style.name
        }

        internal fun readRatingControlMode(prefs: Preferences): RatingControlMode =
            RatingControlMode.fromStored(prefs[KEY_RATING_CONTROL_MODE])

        internal fun writeRatingControlMode(
            prefs: MutablePreferences,
            mode: RatingControlMode
        ) {
            prefs[KEY_RATING_CONTROL_MODE] = mode.name
        }

        internal fun migrateLegacyAccentColor(prefs: MutablePreferences): Boolean {
            if (prefs[KEY_ACCENT_COLOR] == LEGACY_ACCENT_AMBER) {
                prefs[KEY_ACCENT_COLOR] = AccentColor.CORAL.name
                return true
            }
            return false
        }

        internal fun writeAccentColorRaw(prefs: MutablePreferences, raw: String) {
            prefs[KEY_ACCENT_COLOR] = raw
        }

        internal fun readAccentColorRaw(prefs: Preferences): String? =
            prefs[KEY_ACCENT_COLOR]
    }
}
