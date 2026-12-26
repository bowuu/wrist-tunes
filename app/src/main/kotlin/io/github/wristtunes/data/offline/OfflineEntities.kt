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
