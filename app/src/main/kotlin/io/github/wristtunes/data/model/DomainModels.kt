package io.github.wristtunes.data.model

import io.github.wristtunes.data.update.AvailableUpdate
import kotlinx.serialization.Serializable

enum class StreamQuality(val maxBitrateKbps: Int?, val label: String) {
    LTE_128(128, "128 kbps LTE"),
    ORIGINAL(null, "Original");

    companion object {
        fun fromStored(value: String?): StreamQuality =
            entries.firstOrNull { it.name == value } ?: LTE_128
    }
}

enum class DownloadQuality(val maxBitrateKbps: Int?, val label: String, val extension: String) {
    DATA_SAVER_128(128, "128 kbps MP3", "mp3"),
    ORIGINAL(null, "Original file", "");

    companion object {
        fun fromStored(value: String?): DownloadQuality =
            entries.firstOrNull { it.name == value } ?: DATA_SAVER_128
    }
}

data class LibrarySection(
    val id: String,
    val title: String,
    val type: String
)

data class MediaArtist(
    val ratingKey: String,
    val title: String,
    val thumbPath: String? = null,
    val summary: String? = null
)

data class MediaAlbum(
    val ratingKey: String,
    val title: String,
    val artistName: String,
    val artistRatingKey: String? = null,
    val year: Int? = null,
    val thumbPath: String? = null,
    val trackCount: Int = 0
)

data class MediaPlaylist(
    val ratingKey: String,
    val title: String,
    val thumbPath: String? = null,
    val trackCount: Int = 0,
    val durationMs: Long = 0L
)

data class MediaTrack(
    val ratingKey: String,
    val title: String,
    val artist: String,
    val album: String,
    val albumRatingKey: String? = null,
    val artistRatingKey: String? = null,
    val durationMs: Long = 0L,
    val trackNumber: Int? = null,
    val thumbPath: String? = null,
    val partKey: String = "",
    val container: String? = null,
    val sizeBytes: Long? = null,
    val bitrateKbps: Int? = null,
    val localFilePath: String? = null,
    val localThumbPath: String? = null
) {
    val isOfflineAvailable: Boolean
        get() = !localFilePath.isNullOrBlank()
}

@Serializable
data class SavedServerConnection(
    val uri: String,
    val local: Boolean,
    val relay: Boolean,
    val reachable: Boolean = false,
    val latencyMs: Long = Long.MAX_VALUE
)

@Serializable
data class SavedServer(
    val clientIdentifier: String,
    val name: String,
    val accessToken: String,
    val owned: Boolean,
    val connections: List<SavedServerConnection>
)

data class PinChallenge(
    val id: Long,
    val code: String,
    val expiresAt: String? = null
)

data class AppSettings(
    val activeBaseUrl: String = "",
    val activeToken: String = "",
    val accountToken: String = "",
    val activeServerId: String = "",
    val activeServerName: String = "",
    val activeSectionId: String = "",
    val activeSectionTitle: String = "",
    val streamQuality: StreamQuality = StreamQuality.LTE_128,
    val downloadQuality: DownloadQuality = DownloadQuality.DATA_SAVER_128,
    val requireBluetoothForPlayback: Boolean = true,
    val clientIdentifier: String = "",
    val savedServers: List<SavedServer> = emptyList(),
    val lastPlayedTrackKey: String = "",
    val lastPlayedTitle: String = "",
    val lastPlayedArtist: String = "",
    val lastPlayedAlbum: String = "",
    val lastPlayedOfflineOnly: Boolean = false,
    val autoCheckUpdates: Boolean = true,
    val lastUpdateCheckEpochMs: Long = 0L,
    val cachedAvailableUpdate: AvailableUpdate? = null
) {
    val hasServerCredentials: Boolean
        get() = activeBaseUrl.isNotBlank() && activeToken.isNotBlank()
}
