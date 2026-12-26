package io.github.wristtunes.data.model

import io.github.wristtunes.data.update.AvailableUpdate
import kotlinx.serialization.Serializable

enum class StreamQuality(
    val maxBitrateKbps: Int?,
    val label: String,
    val shortLabel: String,
    val compactLabel: String
) {
    EFFICIENT(128, "128 kbps Opus", "OPUS 128", "128k Opus"),
    HIGH(192, "192 kbps Opus", "OPUS 192", "192k Opus"),
    ORIGINAL(null, "Original", "ORIGINAL", "Original");

    companion object {
        fun fromStored(value: String?): StreamQuality = when (value) {
            EFFICIENT.name -> EFFICIENT
            ORIGINAL.name -> ORIGINAL
            HIGH.name, "LTE_128", null -> HIGH
            else -> HIGH
        }
    }
}

enum class DownloadQuality(
    val maxBitrateKbps: Int?,
    val label: String,
    val shortLabel: String,
    val extension: String
) {
    EFFICIENT(128, "128 kbps Opus", "OPUS 128", "ogg"),
    HIGH(192, "192 kbps Opus", "OPUS 192", "ogg"),
    ORIGINAL(null, "Original file", "ORIGINAL", "");

    companion object {
        fun fromStored(value: String?): DownloadQuality = when (value) {
            EFFICIENT.name -> EFFICIENT
            ORIGINAL.name -> ORIGINAL
            HIGH.name, "DATA_SAVER_128", null -> HIGH
            else -> HIGH
        }
    }
}

enum class OfflineStorageLimit(
    val limitBytes: Long?,
    val label: String,
    val shortLabel: String
) {
    ONE_GB(1L * 1024L * 1024L * 1024L, "1 GB", "1 GB"),
    TWO_GB(2L * 1024L * 1024L * 1024L, "2 GB", "2 GB"),
    FOUR_GB(4L * 1024L * 1024L * 1024L, "4 GB", "4 GB"),
    EIGHT_GB(8L * 1024L * 1024L * 1024L, "8 GB", "8 GB"),
    UNLIMITED(null, "Unlimited", "No limit");

    companion object {
        fun fromStored(value: String?): OfflineStorageLimit =
            entries.firstOrNull { it.name == value } ?: FOUR_GB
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

data class MediaStation(
    val key: String,
    val title: String,
    val subtitle: String? = null,
    val thumbPath: String? = null,
    val uri: String? = null,
    val stationType: String = "station"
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
    val audioCodec: String? = null,
    val sizeBytes: Long? = null,
    val bitrateKbps: Int? = null,
    val gainDb: Float? = null,
    val userRating: Float? = null,
    val localFilePath: String? = null,
    val localThumbPath: String? = null
) {
    val isOfflineAvailable: Boolean
        get() = !localFilePath.isNullOrBlank()

    val isFavorited: Boolean
        get() = (userRating ?: 0f) >= FAVORITE_RATING_THRESHOLD

    companion object {
        const val FAVORITE_RATING_VALUE = 10f
        const val CLEAR_RATING_VALUE = -1f
        const val FAVORITE_RATING_THRESHOLD = 8f
    }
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
    val streamQuality: StreamQuality = StreamQuality.HIGH,
    val downloadQuality: DownloadQuality = DownloadQuality.HIGH,
    val loudnessLevelingEnabled: Boolean = true,
    val requireBluetoothForPlayback: Boolean = true,
    val offlineStorageLimit: OfflineStorageLimit = OfflineStorageLimit.FOUR_GB,
    val warnLargeLteDownloads: Boolean = true,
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
