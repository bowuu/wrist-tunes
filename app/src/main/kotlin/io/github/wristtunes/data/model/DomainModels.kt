package io.github.wristtunes.data.model

import io.github.wristtunes.data.update.AvailableUpdate
import kotlinx.serialization.Serializable
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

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
    ORIGINAL(null, "Original", "ORIGINAL", "");

    companion object {
        fun fromStored(value: String?): DownloadQuality = when (value) {
            EFFICIENT.name -> EFFICIENT
            ORIGINAL.name -> ORIGINAL
            HIGH.name, "DATA_SAVER_128", null -> HIGH
            else -> HIGH
        }
    }
}

enum class AccentColor(
    val label: String,
    val primaryArgb: Long,
    val primaryVariantArgb: Long,
    val onPrimaryArgb: Long,
    val containerArgb: Long,
    val onContainerArgb: Long
) {
    AUTUMN_ORANGE(
        label = "Autumn Orange",
        primaryArgb = 0xFFFF7A00,
        primaryVariantArgb = 0xFFE56700,
        onPrimaryArgb = 0xFF2E1200,
        containerArgb = 0xFF4F2400,
        onContainerArgb = 0xFFFFDCC2
    ),
    CORAL(
        label = "Coral",
        primaryArgb = 0xFFFF6E40,
        primaryVariantArgb = 0xFFF4511E,
        onPrimaryArgb = 0xFF2D0B00,
        containerArgb = 0xFF4E1E0E,
        onContainerArgb = 0xFFFFCCBC
    ),
    EMERALD(
        label = "Emerald",
        primaryArgb = 0xFF2ECC71,
        primaryVariantArgb = 0xFF27AE60,
        onPrimaryArgb = 0xFF042914,
        containerArgb = 0xFF0D4424,
        onContainerArgb = 0xFFC6F6D5
    ),
    SKY(
        label = "Sky",
        primaryArgb = 0xFF38BDF8,
        primaryVariantArgb = 0xFF0284C7,
        onPrimaryArgb = 0xFF032336,
        containerArgb = 0xFF0C3B57,
        onContainerArgb = 0xFFBAE6FD
    ),
    VIOLET(
        label = "Violet",
        primaryArgb = 0xFFA78BFA,
        primaryVariantArgb = 0xFF7C3AED,
        onPrimaryArgb = 0xFF1E1045,
        containerArgb = 0xFF362266,
        onContainerArgb = 0xFFDDD6FE
    ),
    AQUA(
        label = "Aqua",
        primaryArgb = 0xFF2DD4BF,
        primaryVariantArgb = 0xFF14B8A6,
        onPrimaryArgb = 0xFF042F2E,
        containerArgb = 0xFF134E4A,
        onContainerArgb = 0xFFCCFBF1
    );

    companion object {
        val DEFAULT: AccentColor = AUTUMN_ORANGE

        fun fromStored(value: String?): AccentColor = when (value) {
            "AMBER" -> CORAL
            null -> DEFAULT
            else -> entries.firstOrNull { it.name == value } ?: DEFAULT
        }
    }
}

enum class PlayerBackgroundMode(val label: String, val subtitle: String) {
    PURE_BLACK("OLED Black", "Best battery life"),
    SUBTLE_ART("Ambient Glow", "Soft blurred art"),
    FOCUSED_ART("Album Art", "In-focus cover");

    companion object {
        val DEFAULT: PlayerBackgroundMode = PURE_BLACK

        fun fromStored(value: String?): PlayerBackgroundMode =
            entries.firstOrNull { it.name == value } ?: DEFAULT
    }
}

enum class ProgressRingStyle(val label: String, val subtitle: String) {
    CLASSIC_DOT("Classic Dot", "Round dot marker"),
    CLASSIC_FLAT("Classic Flat", "Radial tick marker"),
    MINIMAL_RING("Minimal Ring", "Clean, no marker"),
    WAVE_RING("Wave Ring", "Wave while playing");

    companion object {
        val DEFAULT: ProgressRingStyle = CLASSIC_DOT

        fun fromStored(value: String?): ProgressRingStyle =
            entries.firstOrNull { it.name == value } ?: DEFAULT
    }
}

enum class RatingControlMode(val label: String, val subtitle: String) {
    FIVE_STAR_HALF("5-Star (Half Stars)", "0.5 to 5.0 steps"),
    FIVE_STAR_WHOLE("5-Star (Whole Stars)", "1 to 5 whole stars"),
    THUMBS("Thumbs Up / Down", "Like or dislike"),
    HIDDEN("Hidden", "Hide rating button");

    companion object {
        val DEFAULT: RatingControlMode = FIVE_STAR_HALF

        fun fromStored(value: String?): RatingControlMode =
            entries.firstOrNull { it.name == value } ?: DEFAULT
    }
}

enum class StarFill {
    EMPTY,
    HALF,
    FULL
}

object TrackRatingHelper {
    const val HALF_STAR_STEP = 1f
    const val MIN_RATING = 1f
    const val MAX_RATING = 10f

    fun normalize(rating: Float?): Float? {
        if (rating == null || !rating.isFinite() || rating <= 0f) return null
        return rating.coerceIn(MIN_RATING, MAX_RATING)
    }

    fun wireRatingFor(localRating: Float?): Float =
        normalize(localRating) ?: MediaTrack.CLEAR_RATING_VALUE

    fun starFillForSlot(rating: Float?, starIndex1To5: Int): StarFill {
        val safe = normalize(rating)?.roundToInt()?.toFloat() ?: return StarFill.EMPTY
        val fullThreshold = starIndex1To5 * 2f
        val halfThreshold = fullThreshold - 1f
        return when {
            safe >= fullThreshold -> StarFill.FULL
            safe >= halfThreshold -> StarFill.HALF
            else -> StarFill.EMPTY
        }
    }

    fun stepHalfStar(currentRating: Float?, deltaPlex: Float): Float? {
        val base = normalize(currentRating)?.roundToInt()?.toFloat() ?: 0f
        val next = (base + deltaPlex).coerceIn(0f, MAX_RATING)
        return if (next <= 0f) null else next
    }

    fun toggleStarTap(
        currentRating: Float?,
        starIndex1To5: Int,
        mode: RatingControlMode
    ): Float? {
        if (mode == RatingControlMode.HIDDEN || mode == RatingControlMode.THUMBS) {
            return normalize(currentRating)
        }
        val clampedStar = starIndex1To5.coerceIn(1, 5)
        val target = (clampedStar * 2).toFloat()
        val current = normalize(currentRating)?.roundToInt()?.toFloat()
        return if (current != null && abs(current - target) < 0.01f) null else target
    }

    fun toggleThumbsTap(currentRating: Float?, isUp: Boolean): Float? {
        val currentState = TrackRatingState.fromUserRating(currentRating)
        return if (isUp) {
            if (currentState == TrackRatingState.LIKED) null else MediaTrack.FAVORITE_RATING_VALUE
        } else {
            if (currentState == TrackRatingState.DISLIKED) null else MediaTrack.DISLIKED_RATING_VALUE
        }
    }

    fun formatLabel(rating: Float?, mode: RatingControlMode): String {
        val normalized = normalize(rating) ?: return "Unrated"
        if (mode == RatingControlMode.THUMBS) {
            return if (normalized >= MediaTrack.POSITIVE_RATING_THRESHOLD) "Liked" else "Disliked"
        }
        val roundedHalfSteps = normalized.roundToInt()
        val stars = roundedHalfSteps / 2f
        return if (roundedHalfSteps % 2 == 0) {
            "${roundedHalfSteps / 2}★"
        } else {
            "${String.format(Locale.US, "%.1f", stars)}★"
        }
    }

    fun formatToast(rating: Float?, mode: RatingControlMode, online: Boolean): String {
        val suffix = if (online) "" else " (will sync)"
        val normalized = normalize(rating) ?: return "Rating cleared$suffix"
        return if (mode == RatingControlMode.THUMBS) {
            val word = if (normalized >= MediaTrack.POSITIVE_RATING_THRESHOLD) "Liked" else "Disliked"
            "$word$suffix"
        } else {
            "Rated ${formatLabel(normalized, mode)}$suffix"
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

enum class TrackRatingState(
    val wireRating: Float,
    val localRating: Float?,
    val label: String
) {
    UNRATED(
        wireRating = MediaTrack.CLEAR_RATING_VALUE,
        localRating = null,
        label = "Unrated"
    ),
    LIKED(
        wireRating = MediaTrack.FAVORITE_RATING_VALUE,
        localRating = MediaTrack.FAVORITE_RATING_VALUE,
        label = "Liked"
    ),
    DISLIKED(
        wireRating = MediaTrack.DISLIKED_RATING_VALUE,
        localRating = MediaTrack.DISLIKED_RATING_VALUE,
        label = "Disliked"
    );

    fun next(): TrackRatingState = when (this) {
        UNRATED -> LIKED
        LIKED -> DISLIKED
        DISLIKED -> UNRATED
    }

    companion object {
        fun fromUserRating(rating: Float?): TrackRatingState = when {
            rating == null || !rating.isFinite() || rating <= 0f -> UNRATED
            rating >= MediaTrack.POSITIVE_RATING_THRESHOLD -> LIKED
            else -> DISLIKED
        }
    }
}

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

    val ratingState: TrackRatingState
        get() = TrackRatingState.fromUserRating(userRating)

    val isFavorited: Boolean
        get() = ratingState == TrackRatingState.LIKED

    companion object {
        const val FAVORITE_RATING_VALUE = 10f
        const val DISLIKED_RATING_VALUE = 2f
        const val CLEAR_RATING_VALUE = -1f
        const val POSITIVE_RATING_THRESHOLD = 5f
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
    val accentColor: AccentColor = AccentColor.DEFAULT,
    val playerBackgroundMode: PlayerBackgroundMode = PlayerBackgroundMode.DEFAULT,
    val progressRingStyle: ProgressRingStyle = ProgressRingStyle.DEFAULT,
    val ratingControlMode: RatingControlMode = RatingControlMode.DEFAULT,
    val pinnedPlaylistKeys: Set<String> = emptySet(),
    val pinnedPlaylistTitles: Map<String, String> = emptyMap(),
    val loudnessLevelingEnabled: Boolean = true,
    val audioOffloadEnabled: Boolean = true,
    val requireBluetoothForPlayback: Boolean = true,
    val offlineStorageLimit: OfflineStorageLimit = OfflineStorageLimit.FOUR_GB,
    val downloadOnWifiOnly: Boolean = true,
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

object PlaylistSorter {
    fun sort(
        playlists: List<MediaPlaylist>,
        pinnedKeys: Set<String>
    ): List<MediaPlaylist> = playlists.sortedWith(
        compareByDescending<MediaPlaylist> { it.ratingKey in pinnedKeys }
            .thenBy { it.title.lowercase(Locale.ROOT) }
            .thenBy { it.ratingKey }
    )
}
