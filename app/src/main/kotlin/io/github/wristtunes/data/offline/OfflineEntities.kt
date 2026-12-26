package io.github.wristtunes.data.offline

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import io.github.wristtunes.data.model.MediaTrack

@Entity(tableName = "offline_tracks")
data class OfflineTrackEntity(
    @PrimaryKey
    @ColumnInfo(name = "rating_key")
    val ratingKey: String,
    val title: String,
    val artist: String,
    val album: String,
    @ColumnInfo(name = "album_rating_key")
    val albumRatingKey: String? = null,
    @ColumnInfo(name = "artist_rating_key")
    val artistRatingKey: String? = null,
    @ColumnInfo(name = "duration_ms")
    val durationMs: Long = 0L,
    @ColumnInfo(name = "track_number")
    val trackNumber: Int? = null,
    @ColumnInfo(name = "thumb_path")
    val thumbPath: String? = null,
    @ColumnInfo(name = "part_key")
    val partKey: String = "",
    val container: String? = null,
    @ColumnInfo(name = "audio_codec")
    val audioCodec: String? = null,
    @ColumnInfo(name = "bitrate_kbps")
    val bitrateKbps: Int? = null,
    @ColumnInfo(name = "gain_db")
    val gainDb: Float? = null,
    @ColumnInfo(name = "user_rating")
    val userRating: Float? = null,
    @ColumnInfo(name = "local_file_path")
    val localFilePath: String,
    @ColumnInfo(name = "local_thumb_path")
    val localThumbPath: String? = null,
    @ColumnInfo(name = "file_size_bytes")
    val fileSizeBytes: Long = 0L,
    val quality: String = "",
    @ColumnInfo(name = "downloaded_at_epoch_ms")
    val downloadedAtEpochMs: Long = System.currentTimeMillis()
) {
    fun toMediaTrack(): MediaTrack = MediaTrack(
        ratingKey = ratingKey,
        title = title,
        artist = artist,
        album = album,
        albumRatingKey = albumRatingKey,
        artistRatingKey = artistRatingKey,
        durationMs = durationMs,
        trackNumber = trackNumber,
        thumbPath = thumbPath,
        partKey = partKey,
        container = container,
        audioCodec = audioCodec,
        sizeBytes = fileSizeBytes,
        bitrateKbps = bitrateKbps,
        gainDb = gainDb,
        userRating = userRating,
        localFilePath = localFilePath,
        localThumbPath = localThumbPath
    )
}

@Entity(tableName = "offline_collections")
data class OfflineCollectionEntity(
    @PrimaryKey
    @ColumnInfo(name = "collection_key")
    val collectionKey: String,
    val type: String, // "album", "playlist", or "track"
    val title: String,
    val subtitle: String,
    @ColumnInfo(name = "local_thumb_path")
    val localThumbPath: String? = null,
    @ColumnInfo(name = "track_count")
    val trackCount: Int = 0,
    @ColumnInfo(name = "created_at_epoch_ms")
    val createdAtEpochMs: Long = System.currentTimeMillis()
) {
    companion object {
        fun albumKey(ratingKey: String): String = "album:$ratingKey"
        fun playlistKey(ratingKey: String): String = "playlist:$ratingKey"
        fun trackKey(ratingKey: String): String = "track:$ratingKey"
    }
}

@Entity(
    tableName = "offline_collection_tracks",
    primaryKeys = ["collection_key", "rating_key"],
    foreignKeys = [
        ForeignKey(
            entity = OfflineCollectionEntity::class,
            parentColumns = ["collection_key"],
            childColumns = ["collection_key"],
            onDelete = ForeignKey.CASCADE
        ),
        ForeignKey(
            entity = OfflineTrackEntity::class,
            parentColumns = ["rating_key"],
            childColumns = ["rating_key"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index(value = ["rating_key"])]
)
data class OfflineCollectionTrackCrossRef(
    @ColumnInfo(name = "collection_key")
    val collectionKey: String,
    @ColumnInfo(name = "rating_key")
    val ratingKey: String,
    val position: Int
)

@Entity(tableName = "saved_queue_items")
data class SavedQueueItemEntity(
    @PrimaryKey
    val position: Int,
    @ColumnInfo(name = "rating_key")
    val ratingKey: String,
    val title: String,
    val artist: String,
    val album: String,
    @ColumnInfo(name = "album_rating_key")
    val albumRatingKey: String? = null,
    @ColumnInfo(name = "artist_rating_key")
    val artistRatingKey: String? = null,
    @ColumnInfo(name = "duration_ms")
    val durationMs: Long = 0L,
    @ColumnInfo(name = "track_number")
    val trackNumber: Int? = null,
    @ColumnInfo(name = "thumb_path")
    val thumbPath: String? = null,
    @ColumnInfo(name = "part_key")
    val partKey: String = "",
    val container: String? = null,
    @ColumnInfo(name = "audio_codec")
    val audioCodec: String? = null,
    @ColumnInfo(name = "bitrate_kbps")
    val bitrateKbps: Int? = null,
    @ColumnInfo(name = "gain_db")
    val gainDb: Float? = null,
    @ColumnInfo(name = "user_rating")
    val userRating: Float? = null,
    @ColumnInfo(name = "local_file_path")
    val localFilePath: String? = null,
    @ColumnInfo(name = "local_thumb_path")
    val localThumbPath: String? = null
) {
    fun toMediaTrack(): MediaTrack = MediaTrack(
        ratingKey = ratingKey,
        title = title,
        artist = artist,
        album = album,
        albumRatingKey = albumRatingKey,
        artistRatingKey = artistRatingKey,
        durationMs = durationMs,
        trackNumber = trackNumber,
        thumbPath = thumbPath,
        partKey = partKey,
        container = container,
        audioCodec = audioCodec,
        bitrateKbps = bitrateKbps,
        gainDb = gainDb,
        userRating = userRating,
        localFilePath = localFilePath,
        localThumbPath = localThumbPath
    )

    companion object {
        fun fromMediaTrack(position: Int, track: MediaTrack): SavedQueueItemEntity =
            SavedQueueItemEntity(
                position = position,
                ratingKey = track.ratingKey,
                title = track.title,
                artist = track.artist,
                album = track.album,
                albumRatingKey = track.albumRatingKey,
                artistRatingKey = track.artistRatingKey,
                durationMs = track.durationMs,
                trackNumber = track.trackNumber,
                thumbPath = track.thumbPath,
                partKey = track.partKey,
                container = track.container,
                audioCodec = track.audioCodec,
                bitrateKbps = track.bitrateKbps,
                gainDb = track.gainDb,
                userRating = track.userRating,
                localFilePath = track.localFilePath,
                localThumbPath = track.localThumbPath
            )
    }
}

@Entity(tableName = "saved_playback_state")
data class SavedPlaybackStateEntity(
    @PrimaryKey
    val id: Int = SINGLETON_ID,
    @ColumnInfo(name = "current_index")
    val currentIndex: Int = 0,
    @ColumnInfo(name = "position_ms")
    val positionMs: Long = 0L,
    @ColumnInfo(name = "shuffle_mode")
    val shuffleMode: Boolean = false,
    @ColumnInfo(name = "repeat_mode")
    val repeatMode: Int = 0,
    @ColumnInfo(name = "offline_only")
    val offlineOnly: Boolean = false,
    @ColumnInfo(name = "updated_at_epoch_ms")
    val updatedAtEpochMs: Long = 0L
) {
    companion object {
        const val SINGLETON_ID = 1
    }
}

@Entity(tableName = "pending_scrobbles")
data class PendingScrobbleEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0L,
    @ColumnInfo(name = "rating_key")
    val ratingKey: String,
    @ColumnInfo(name = "played_at_epoch_ms")
    val playedAtEpochMs: Long
)

@Entity(tableName = "pending_ratings")
data class PendingRatingEntity(
    @PrimaryKey
    @ColumnInfo(name = "rating_key")
    val ratingKey: String,
    val rating: Float,
    @ColumnInfo(name = "updated_at_epoch_ms")
    val updatedAtEpochMs: Long
)

@Entity(tableName = "recent_played_tracks")
data class RecentPlayedTrackEntity(
    @PrimaryKey
    @ColumnInfo(name = "rating_key")
    val ratingKey: String,
    val title: String,
    val artist: String,
    val album: String,
    @ColumnInfo(name = "album_rating_key")
    val albumRatingKey: String? = null,
    @ColumnInfo(name = "artist_rating_key")
    val artistRatingKey: String? = null,
    @ColumnInfo(name = "duration_ms")
    val durationMs: Long = 0L,
    @ColumnInfo(name = "thumb_path")
    val thumbPath: String? = null,
    @ColumnInfo(name = "part_key")
    val partKey: String = "",
    val container: String? = null,
    @ColumnInfo(name = "audio_codec")
    val audioCodec: String? = null,
    @ColumnInfo(name = "bitrate_kbps")
    val bitrateKbps: Int? = null,
    @ColumnInfo(name = "gain_db")
    val gainDb: Float? = null,
    @ColumnInfo(name = "user_rating")
    val userRating: Float? = null,
    @ColumnInfo(name = "local_file_path")
    val localFilePath: String? = null,
    @ColumnInfo(name = "local_thumb_path")
    val localThumbPath: String? = null,
    @ColumnInfo(name = "played_at_epoch_ms")
    val playedAtEpochMs: Long = 0L
) {
    fun toMediaTrack(): MediaTrack = MediaTrack(
        ratingKey = ratingKey,
        title = title,
        artist = artist,
        album = album,
        albumRatingKey = albumRatingKey,
        artistRatingKey = artistRatingKey,
        durationMs = durationMs,
        thumbPath = thumbPath,
        partKey = partKey,
        container = container,
        audioCodec = audioCodec,
        bitrateKbps = bitrateKbps,
        gainDb = gainDb,
        userRating = userRating,
        localFilePath = localFilePath,
        localThumbPath = localThumbPath
    )

    companion object {
        fun fromMediaTrack(track: MediaTrack, playedAtEpochMs: Long): RecentPlayedTrackEntity =
            RecentPlayedTrackEntity(
                ratingKey = track.ratingKey,
                title = track.title,
                artist = track.artist,
                album = track.album,
                albumRatingKey = track.albumRatingKey,
                artistRatingKey = track.artistRatingKey,
                durationMs = track.durationMs,
                thumbPath = track.thumbPath,
                partKey = track.partKey,
                container = track.container,
                audioCodec = track.audioCodec,
                bitrateKbps = track.bitrateKbps,
                gainDb = track.gainDb,
                userRating = track.userRating,
                localFilePath = track.localFilePath,
                localThumbPath = track.localThumbPath,
                playedAtEpochMs = playedAtEpochMs
            )
    }
}
