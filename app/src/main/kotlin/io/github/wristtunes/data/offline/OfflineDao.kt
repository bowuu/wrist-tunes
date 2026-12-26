package io.github.wristtunes.data.offline

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import kotlinx.coroutines.flow.Flow

@Dao
interface OfflineDao {

    @Query("SELECT * FROM offline_tracks ORDER BY downloaded_at_epoch_ms DESC")
    fun observeAllTracks(): Flow<List<OfflineTrackEntity>>

    @Query("SELECT * FROM offline_tracks ORDER BY downloaded_at_epoch_ms DESC")
    suspend fun getAllTracks(): List<OfflineTrackEntity>

    @Query("SELECT rating_key FROM offline_tracks")
    fun observeDownloadedTrackKeys(): Flow<List<String>>

    @Query("SELECT * FROM offline_tracks WHERE rating_key = :ratingKey LIMIT 1")
    suspend fun getTrack(ratingKey: String): OfflineTrackEntity?

    @Query("SELECT * FROM offline_tracks WHERE rating_key IN (:ratingKeys)")
    suspend fun getTracksByKeys(ratingKeys: List<String>): List<OfflineTrackEntity>

    @Query("SELECT * FROM offline_collections ORDER BY created_at_epoch_ms DESC")
    fun observeAllCollections(): Flow<List<OfflineCollectionEntity>>

    @Query("SELECT * FROM offline_collections WHERE collection_key = :collectionKey LIMIT 1")
    suspend fun getCollection(collectionKey: String): OfflineCollectionEntity?

    @Query(
        """
        SELECT t.* FROM offline_tracks t
        INNER JOIN offline_collection_tracks c ON t.rating_key = c.rating_key
        WHERE c.collection_key = :collectionKey
        ORDER BY c.position ASC
        """
    )
    fun observeTracksForCollection(collectionKey: String): Flow<List<OfflineTrackEntity>>

    @Query(
        """
        SELECT t.* FROM offline_tracks t
        INNER JOIN offline_collection_tracks c ON t.rating_key = c.rating_key
        WHERE c.collection_key = :collectionKey
        ORDER BY c.position ASC
        """
    )
    suspend fun getTracksForCollection(collectionKey: String): List<OfflineTrackEntity>

    @Query("SELECT COUNT(*) FROM offline_collection_tracks WHERE collection_key = :collectionKey")
    suspend fun countTracksInCollection(collectionKey: String): Int

    @Query("SELECT collection_key FROM offline_collection_tracks WHERE rating_key = :ratingKey")
    suspend fun getCollectionKeysForTrack(ratingKey: String): List<String>

    @Query("SELECT COUNT(*) FROM offline_tracks WHERE local_thumb_path = :thumbPath")
    suspend fun countTracksUsingThumb(thumbPath: String): Int

    @Query("SELECT COUNT(*) FROM offline_collections WHERE local_thumb_path = :thumbPath")
    suspend fun countCollectionsUsingThumb(thumbPath: String): Int

    @Query("SELECT COALESCE(SUM(file_size_bytes), 0) FROM offline_tracks")
    fun observeTotalBytesUsed(): Flow<Long>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertTrack(track: OfflineTrackEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertCollection(collection: OfflineCollectionEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertCollectionTrack(crossRef: OfflineCollectionTrackCrossRef)

    @Query("UPDATE offline_collections SET track_count = :trackCount WHERE collection_key = :collectionKey")
    suspend fun updateCollectionTrackCount(collectionKey: String, trackCount: Int)

    @Query(
        """
        UPDATE offline_collections
        SET local_thumb_path = :thumbPath
        WHERE collection_key = :collectionKey AND (local_thumb_path IS NULL OR local_thumb_path = '')
        """
    )
    suspend fun updateCollectionThumbIfMissing(collectionKey: String, thumbPath: String)

    @Query("DELETE FROM offline_collection_tracks WHERE collection_key = :collectionKey")
    suspend fun clearCollectionTracks(collectionKey: String)

    @Query("DELETE FROM offline_collections WHERE collection_key = :collectionKey")
    suspend fun deleteCollection(collectionKey: String)

    @Query("DELETE FROM offline_tracks WHERE rating_key = :ratingKey")
    suspend fun deleteTrack(ratingKey: String)

    @Query(
        """
        SELECT * FROM offline_tracks
        WHERE rating_key NOT IN (SELECT DISTINCT rating_key FROM offline_collection_tracks)
        """
    )
    suspend fun getOrphanTracks(): List<OfflineTrackEntity>

    @Query("DELETE FROM offline_collections")
    suspend fun deleteAllCollections()

    @Query("DELETE FROM offline_tracks")
    suspend fun deleteAllTracks()

    @Transaction
    suspend fun saveTrackAndSyncCollection(
        entity: OfflineTrackEntity,
        collection: OfflineCollectionEntity?,
        position: Int
    ) {
        upsertTrack(entity)
        if (collection != null) {
            val existingCollection = getCollection(collection.collectionKey)
            if (existingCollection == null) {
                upsertCollection(collection.copy(trackCount = 1))
            } else if (!collection.localThumbPath.isNullOrBlank()) {
                updateCollectionThumbIfMissing(collection.collectionKey, collection.localThumbPath)
            }
            upsertCollectionTrack(
                OfflineCollectionTrackCrossRef(
                    collectionKey = collection.collectionKey,
                    ratingKey = entity.ratingKey,
                    position = position
                )
            )
            updateCollectionTrackCount(
                collectionKey = collection.collectionKey,
                trackCount = countTracksInCollection(collection.collectionKey)
            )
        }
    }
}
