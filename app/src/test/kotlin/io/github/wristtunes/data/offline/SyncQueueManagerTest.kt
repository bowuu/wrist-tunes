package io.github.wristtunes.data.offline

import androidx.sqlite.db.SupportSQLiteDatabase
import io.github.wristtunes.data.api.MediaServerApi
import io.github.wristtunes.data.model.MediaTrack
import io.github.wristtunes.data.model.TrackRatingState
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.lang.reflect.Proxy

class SyncQueueManagerTest {

    @Test
    fun `scrobble completion tracker enforces 85 percent threshold and handles short tracks`() {
        assertFalse(ScrobbleCompletionTracker.shouldScrobble(84_000L, 100_000L))
        assertTrue(ScrobbleCompletionTracker.shouldScrobble(85_000L, 100_000L))
        assertTrue(ScrobbleCompletionTracker.shouldScrobble(10_000L, 100_000L, ended = true))
        assertFalse(ScrobbleCompletionTracker.shouldScrobble(5_000L, 5_000L, ended = false))
        assertTrue(ScrobbleCompletionTracker.shouldScrobble(5_000L, 5_000L, ended = true))
        assertEquals(35_000L, ScrobbleCompletionTracker.remainingMsUntilThreshold(50_000L, 100_000L))
        assertEquals(0L, ScrobbleCompletionTracker.remainingMsUntilThreshold(95_000L, 100_000L))
    }

    @Test
    fun `Room migration 2 to 3 adds user_rating and creates v0_4 tables safely`() {
        val executedSql = mutableListOf<String>()
        val fakeDb = Proxy.newProxyInstance(
            SupportSQLiteDatabase::class.java.classLoader,
            arrayOf(SupportSQLiteDatabase::class.java)
        ) { _, method, args ->
            if (method.name == "execSQL" && args != null && args.isNotEmpty() && args[0] is String) {
                executedSql.add(args[0] as String)
            }
            null
        } as SupportSQLiteDatabase

        WristTunesDatabase.MIGRATION_2_3.migrate(fakeDb)
        assertTrue(executedSql.any { it.contains("ALTER TABLE `offline_tracks` ADD COLUMN `user_rating` REAL") })
        assertTrue(executedSql.any { it.contains("CREATE TABLE IF NOT EXISTS `saved_queue_items`") })
        assertTrue(executedSql.any { it.contains("CREATE TABLE IF NOT EXISTS `saved_playback_state`") })
        assertTrue(executedSql.any { it.contains("CREATE TABLE IF NOT EXISTS `pending_scrobbles`") })
        assertTrue(executedSql.any { it.contains("CREATE TABLE IF NOT EXISTS `pending_ratings`") })
        assertTrue(executedSql.none { it.contains("DROP", ignoreCase = true) || it.contains("DELETE", ignoreCase = true) })
    }

    @Test
    fun `offline track entity propagates userRating to MediaTrack`() {
        val entity = OfflineTrackEntity(
            ratingKey = "10",
            title = "Fav Track",
            artist = "Artist",
            album = "Album",
            userRating = 10f,
            localFilePath = "/files/10.ogg"
        )
        val track = entity.toMediaTrack()
        assertEquals(10f, track.userRating!!, 0.001f)
        assertTrue(track.isFavorited)
    }

    @Test
    fun `MediaServerApi default json tolerates missing userRating and empty hubs`() = runTest {
        val parsed = MediaServerApi.DefaultJson.decodeFromString<io.github.wristtunes.data.api.dto.MediaContainerEnvelopeDto>(
            """{"MediaContainer": {"Metadata": [{"ratingKey": "1", "title": "Plain"}]}}"""
        )
        assertEquals(1, parsed.mediaContainer.metadata.size)
        assertTrue(parsed.mediaContainer.hubs.isEmpty())
    }

    @Test
    fun `TrackRatingState maps Plex ratings and cycles Unrated to Liked to Disliked`() {
        assertEquals(TrackRatingState.UNRATED, TrackRatingState.fromUserRating(null))
        assertEquals(TrackRatingState.UNRATED, TrackRatingState.fromUserRating(-1f))
        assertEquals(TrackRatingState.UNRATED, TrackRatingState.fromUserRating(0f))
        assertEquals(TrackRatingState.DISLIKED, TrackRatingState.fromUserRating(1f))
        assertEquals(TrackRatingState.DISLIKED, TrackRatingState.fromUserRating(2f))
        assertEquals(TrackRatingState.DISLIKED, TrackRatingState.fromUserRating(4f))
        assertEquals(TrackRatingState.UNRATED, TrackRatingState.fromUserRating(6f))
        assertEquals(TrackRatingState.LIKED, TrackRatingState.fromUserRating(8f))
        assertEquals(TrackRatingState.LIKED, TrackRatingState.fromUserRating(10f))

        assertEquals(TrackRatingState.LIKED, TrackRatingState.UNRATED.next())
        assertEquals(TrackRatingState.DISLIKED, TrackRatingState.LIKED.next())
        assertEquals(TrackRatingState.UNRATED, TrackRatingState.DISLIKED.next())

        assertEquals(-1f, TrackRatingState.UNRATED.wireRating, 0.001f)
        assertEquals(10f, TrackRatingState.LIKED.wireRating, 0.001f)
        assertEquals(2f, TrackRatingState.DISLIKED.wireRating, 0.001f)

        val dislikedTrack = MediaTrack("1", "T", "A", "Alb", userRating = 2f)
        assertEquals(TrackRatingState.DISLIKED, dislikedTrack.ratingState)
        assertFalse(dislikedTrack.isFavorited)

        val likedTrack = MediaTrack("2", "T", "A", "Alb", userRating = 10f)
        assertEquals(TrackRatingState.LIKED, likedTrack.ratingState)
        assertTrue(likedTrack.isFavorited)

        val unratedTrack = MediaTrack("3", "T", "A", "Alb", userRating = null)
        assertEquals(TrackRatingState.UNRATED, unratedTrack.ratingState)
        assertFalse(unratedTrack.isFavorited)
    }
}
