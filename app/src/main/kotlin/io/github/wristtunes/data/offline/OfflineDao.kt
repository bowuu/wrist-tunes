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
        SELECT DISTINCT c.collection_key
        FROM offline_collections c
        INNER JOIN offline_collection_tracks ct ON c.collection_key = ct.collection_key
        INNER JOIN offline_tracks t ON ct.rating_key = t.rating_key
        WHERE c.type = 'playlist'
        """
    )
    suspend fun getDownloadedPlaylistCollectionKeys(): List<String>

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

    @Query("UPDATE offline_tracks SET user_rating = :rating WHERE rating_key = :ratingKey")
    suspend fun updateTrackUserRating(ratingKey: String, rating: Float?)

    // --- Saved Queue & Playback Resumption ---

    @Query("SELECT * FROM saved_queue_items ORDER BY position ASC")
    suspend fun getSavedQueueItems(): List<SavedQueueItemEntity>

    @Query("DELETE FROM saved_queue_items")
    suspend fun clearSavedQueueItems()

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertSavedQueueItems(items: List<SavedQueueItemEntity>)

    @Query("SELECT * FROM saved_playback_state WHERE id = 1 LIMIT 1")
    suspend fun getSavedPlaybackState(): SavedPlaybackStateEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertSavedPlaybackState(state: SavedPlaybackStateEntity)

    @Transaction
    suspend fun savePlaybackSnapshot(
        items: List<SavedQueueItemEntity>,
        state: SavedPlaybackStateEntity
    ) {
        clearSavedQueueItems()
        if (items.isNotEmpty()) {
            insertSavedQueueItems(items)
        }
        upsertSavedPlaybackState(state)
    }

    // --- Offline Scrobble & Rating Mutation Queue ---

    @Query("SELECT * FROM pending_scrobbles ORDER BY played_at_epoch_ms ASC")
    suspend fun getPendingScrobbles(): List<PendingScrobbleEntity>

    @Query("SELECT COUNT(*) FROM pending_scrobbles")
    fun observePendingScrobbleCount(): Flow<Int>

    @Query("SELECT * FROM pending_scrobbles WHERE rating_key = :ratingKey ORDER BY played_at_epoch_ms DESC LIMIT 1")
    suspend fun getLatestScrobbleForTrack(ratingKey: String): PendingScrobbleEntity?

    @Transaction
    suspend fun enqueuePendingScrobbleDeduped(
        ratingKey: String,
        playedAtEpochMs: Long,
        dedupWindowMs: Long
    ) {
        val latest = getLatestScrobbleForTrack(ratingKey)
        if (latest != null && kotlin.math.abs(playedAtEpochMs - latest.playedAtEpochMs) < dedupWindowMs) {
            return
        }
        insertPendingScrobble(
            PendingScrobbleEntity(ratingKey = ratingKey, playedAtEpochMs = playedAtEpochMs)
        )
    }

    @Insert
    suspend fun insertPendingScrobble(entity: PendingScrobbleEntity)

    @Query("DELETE FROM pending_scrobbles WHERE id = :id")
    suspend fun deletePendingScrobble(id: Long)

    @Query("SELECT * FROM pending_ratings ORDER BY updated_at_epoch_ms ASC")
    suspend fun getPendingRatings(): List<PendingRatingEntity>

    @Query("SELECT COUNT(*) FROM pending_ratings")
    fun observePendingRatingCount(): Flow<Int>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertPendingRating(entity: PendingRatingEntity)

    @Query("DELETE FROM pending_ratings WHERE rating_key = :ratingKey AND updated_at_epoch_ms <= :expectedTimestamp")
    suspend fun deletePendingRatingIfUnchanged(ratingKey: String, expectedTimestamp: Long)

    // --- Recently Played History (Offline Fallback) ---

    @Query("SELECT * FROM recent_played_tracks ORDER BY played_at_epoch_ms DESC LIMIT :limit")
    fun observeRecentPlayedTracks(limit: Int = 50): Flow<List<RecentPlayedTrackEntity>>

    @Query("SELECT * FROM recent_played_tracks ORDER BY played_at_epoch_ms DESC LIMIT :limit")
    suspend fun getRecentPlayedTracks(limit: Int = 50): List<RecentPlayedTrackEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertRecentPlayedTrack(entity: RecentPlayedTrackEntity)

    @Query(
        """
        DELETE FROM recent_played_tracks
        WHERE rating_key NOT IN (
            SELECT rating_key FROM recent_played_tracks
            ORDER BY played_at_epoch_ms DESC
            LIMIT :keepCount
        )
        """
    )
    suspend fun trimRecentPlayedTracks(keepCount: Int = 50)

    @Transaction
    suspend fun recordRecentPlayed(entity: RecentPlayedTrackEntity, keepCount: Int = 50) {
        upsertRecentPlayedTrack(entity)
        trimRecentPlayedTracks(keepCount)
    }

    @Query("DELETE FROM offline_collection_tracks WHERE collection_key = :collectionKey AND rating_key IN (:ratingKeys)")
    suspend fun deleteCollectionTracks(collectionKey: String, ratingKeys: List<String>)

    @Query("UPDATE offline_collections SET title = :title, subtitle = :subtitle, track_count = :trackCount WHERE collection_key = :collectionKey")
    suspend fun updateCollectionMetadata(collectionKey: String, title: String, subtitle: String, trackCount: Int)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertCollectionTracks(crossRefs: List<OfflineCollectionTrackCrossRef>)

    @Transaction
    suspend fun syncCollectionCrossRefsAtomically(
        collectionKey: String,
        collectionType: String,
        newTitle: String,
        newSubtitle: String,
        crossRefs: List<OfflineCollectionTrackCrossRef>,
        toRemoveKeys: List<String>,
        chunkSize: Int = 500
    ) {
        if (getCollection(collectionKey) == null) {
            upsertCollection(
                OfflineCollectionEntity(
                    collectionKey = collectionKey,
                    type = collectionType,
                    title = newTitle,
                    subtitle = newSubtitle,
                    trackCount = 0
                )
            )
        }
        if (toRemoveKeys.isNotEmpty()) {
            toRemoveKeys.chunked(chunkSize).forEach { chunk ->
                deleteCollectionTracks(collectionKey, chunk)
            }
        }
        if (crossRefs.isNotEmpty()) {
            upsertCollectionTracks(crossRefs)
        }
        val count = countTracksInCollection(collectionKey)
        updateCollectionMetadata(
            collectionKey = collectionKey,
            title = newTitle,
            subtitle = newSubtitle,
            trackCount = count
        )
    }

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
