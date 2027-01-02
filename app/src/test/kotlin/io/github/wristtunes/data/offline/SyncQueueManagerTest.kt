package io.github.wristtunes.data.offline

import androidx.datastore.preferences.core.mutablePreferencesOf
import androidx.sqlite.db.SupportSQLiteDatabase
import io.github.wristtunes.data.api.MediaServerApi
import io.github.wristtunes.data.api.MediaServerApi.Companion.toMediaTrack
import io.github.wristtunes.data.model.AppSettings
import io.github.wristtunes.data.model.MediaTrack
import io.github.wristtunes.data.model.ProgressRingStyle
import io.github.wristtunes.data.model.RatingControlMode
import io.github.wristtunes.data.model.StarFill
import io.github.wristtunes.data.model.TrackRatingHelper
import io.github.wristtunes.data.model.TrackRatingState
import io.github.wristtunes.data.settings.SettingsRepository
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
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
        assertEquals(TrackRatingState.UNRATED, TrackRatingState.fromUserRating(Float.NaN))
        assertEquals(TrackRatingState.UNRATED, TrackRatingState.fromUserRating(-1f))
        assertEquals(TrackRatingState.UNRATED, TrackRatingState.fromUserRating(0f))
        assertEquals(TrackRatingState.DISLIKED, TrackRatingState.fromUserRating(1f))
        assertEquals(TrackRatingState.DISLIKED, TrackRatingState.fromUserRating(2f))
        assertEquals(TrackRatingState.DISLIKED, TrackRatingState.fromUserRating(4f))
        assertEquals(TrackRatingState.DISLIKED, TrackRatingState.fromUserRating(4.9f))
        assertEquals(TrackRatingState.LIKED, TrackRatingState.fromUserRating(5f))
        assertEquals(TrackRatingState.LIKED, TrackRatingState.fromUserRating(6f))
        assertEquals(TrackRatingState.LIKED, TrackRatingState.fromUserRating(7f))
        assertEquals(TrackRatingState.LIKED, TrackRatingState.fromUserRating(8f))
        assertEquals(TrackRatingState.LIKED, TrackRatingState.fromUserRating(9f))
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

        val threeAndHalfTrack = MediaTrack("1b", "T", "A", "Alb", userRating = 7f)
        assertEquals(TrackRatingState.LIKED, threeAndHalfTrack.ratingState)
        assertTrue(threeAndHalfTrack.isFavorited)

        val fourAndHalfTrack = MediaTrack("1c", "T", "A", "Alb", userRating = 9f)
        assertEquals(TrackRatingState.LIKED, fourAndHalfTrack.ratingState)
        assertTrue(fourAndHalfTrack.isFavorited)

        val likedTrack = MediaTrack("2", "T", "A", "Alb", userRating = 10f)
        assertEquals(TrackRatingState.LIKED, likedTrack.ratingState)
        assertTrue(likedTrack.isFavorited)

        val unratedTrack = MediaTrack("3", "T", "A", "Alb", userRating = null)
        assertEquals(TrackRatingState.UNRATED, unratedTrack.ratingState)
        assertFalse(unratedTrack.isFavorited)
    }

    @Test
    fun `half-star metadata DTO and offline track propagate 3_5 and 4_5 stars cleanly`() = runTest {
        val parsed = MediaServerApi.DefaultJson.decodeFromString<io.github.wristtunes.data.api.dto.MediaContainerEnvelopeDto>(
            """{"MediaContainer": {"Metadata": [{"ratingKey": "10", "title": "HalfA", "userRating": 7.0}, {"ratingKey": "11", "title": "HalfB", "userRating": 9.0}]}}"""
        )
        val t1 = parsed.mediaContainer.metadata[0].toMediaTrack()
        val t2 = parsed.mediaContainer.metadata[1].toMediaTrack()
        assertEquals(7f, t1.userRating!!, 0.001f)
        assertEquals(TrackRatingState.LIKED, t1.ratingState)
        assertEquals(9f, t2.userRating!!, 0.001f)
        assertEquals(TrackRatingState.LIKED, t2.ratingState)

        val offlineHalf = OfflineTrackEntity(
            ratingKey = "10",
            title = "HalfA",
            artist = "Artist",
            album = "Album",
            userRating = 7f,
            localFilePath = "/files/10.ogg"
        ).toMediaTrack()
        assertEquals(7f, offlineHalf.userRating!!, 0.001f)
        assertEquals(TrackRatingState.LIKED, offlineHalf.ratingState)
    }

    @Test
    fun `TrackRatingHelper handles half-star stepping, rounding, star fills, thumbs, and clear`() {
        // Half-star stepping and bounds
        assertEquals(1f, TrackRatingHelper.stepHalfStar(null, TrackRatingHelper.HALF_STAR_STEP)!!, 0.001f)
        assertNull(TrackRatingHelper.stepHalfStar(null, -TrackRatingHelper.HALF_STAR_STEP))
        assertNull(TrackRatingHelper.stepHalfStar(1f, -TrackRatingHelper.HALF_STAR_STEP))
        assertEquals(8f, TrackRatingHelper.stepHalfStar(7f, TrackRatingHelper.HALF_STAR_STEP)!!, 0.001f)
        assertEquals(6f, TrackRatingHelper.stepHalfStar(7f, -TrackRatingHelper.HALF_STAR_STEP)!!, 0.001f)
        assertEquals(10f, TrackRatingHelper.stepHalfStar(10f, TrackRatingHelper.HALF_STAR_STEP)!!, 0.001f)
        // Rounding non-integer incoming rating before step
        assertEquals(8f, TrackRatingHelper.stepHalfStar(7.2f, TrackRatingHelper.HALF_STAR_STEP)!!, 0.001f)

        // Tap active star clears; tap different star sets full star value
        assertEquals(8f, TrackRatingHelper.toggleStarTap(null, 4, RatingControlMode.FIVE_STAR_HALF)!!, 0.001f)
        assertEquals(8f, TrackRatingHelper.toggleStarTap(7f, 4, RatingControlMode.FIVE_STAR_HALF)!!, 0.001f)
        assertNull(TrackRatingHelper.toggleStarTap(8f, 4, RatingControlMode.FIVE_STAR_HALF))
        assertEquals(6f, TrackRatingHelper.toggleStarTap(null, 3, RatingControlMode.FIVE_STAR_WHOLE)!!, 0.001f)
        assertNull(TrackRatingHelper.toggleStarTap(6f, 3, RatingControlMode.FIVE_STAR_WHOLE))

        // Thumbs toggle and clear
        assertEquals(10f, TrackRatingHelper.toggleThumbsTap(null, isUp = true)!!, 0.001f)
        assertNull(TrackRatingHelper.toggleThumbsTap(10f, isUp = true))
        assertNull(TrackRatingHelper.toggleThumbsTap(7f, isUp = true)) // >= 5 is positive/liked in thumbs
        assertEquals(2f, TrackRatingHelper.toggleThumbsTap(10f, isUp = false)!!, 0.001f)
        assertNull(TrackRatingHelper.toggleThumbsTap(2f, isUp = false))
        assertNull(TrackRatingHelper.toggleThumbsTap(4f, isUp = false)) // < 5 is negative/disliked in thumbs

        // Wire rating uses -1f for clear
        assertEquals(-1f, TrackRatingHelper.wireRatingFor(null), 0.001f)
        assertEquals(-1f, TrackRatingHelper.wireRatingFor(0f), 0.001f)
        assertEquals(7f, TrackRatingHelper.wireRatingFor(7f), 0.001f)

        // Star fill slots for 3.5 stars (7.0)
        assertEquals(StarFill.FULL, TrackRatingHelper.starFillForSlot(7f, 1))
        assertEquals(StarFill.FULL, TrackRatingHelper.starFillForSlot(7f, 2))
        assertEquals(StarFill.FULL, TrackRatingHelper.starFillForSlot(7f, 3))
        assertEquals(StarFill.HALF, TrackRatingHelper.starFillForSlot(7f, 4))
        assertEquals(StarFill.EMPTY, TrackRatingHelper.starFillForSlot(7f, 5))
        assertEquals(StarFill.EMPTY, TrackRatingHelper.starFillForSlot(null, 1))

        // Formatting
        assertEquals("Unrated", TrackRatingHelper.formatLabel(null, RatingControlMode.FIVE_STAR_HALF))
        assertEquals("3.5★", TrackRatingHelper.formatLabel(7f, RatingControlMode.FIVE_STAR_HALF))
        assertEquals("4★", TrackRatingHelper.formatLabel(8f, RatingControlMode.FIVE_STAR_WHOLE))
        assertEquals("Liked", TrackRatingHelper.formatLabel(9f, RatingControlMode.THUMBS))
        assertEquals("Disliked", TrackRatingHelper.formatLabel(3f, RatingControlMode.THUMBS))
    }

    @Test
    fun `ProgressRingStyle and RatingControlMode default and round-trip through DataStore`() {
        assertEquals(4, ProgressRingStyle.entries.size)
        assertEquals(ProgressRingStyle.CLASSIC_DOT, ProgressRingStyle.DEFAULT)
        assertEquals(ProgressRingStyle.CLASSIC_DOT, AppSettings().progressRingStyle)
        assertEquals(ProgressRingStyle.CLASSIC_DOT, ProgressRingStyle.fromStored(null))
        assertEquals(ProgressRingStyle.CLASSIC_DOT, ProgressRingStyle.fromStored("UNKNOWN"))

        assertEquals(4, RatingControlMode.entries.size)
        assertEquals(RatingControlMode.FIVE_STAR_HALF, RatingControlMode.DEFAULT)
        assertEquals(RatingControlMode.FIVE_STAR_HALF, AppSettings().ratingControlMode)
        assertEquals(RatingControlMode.FIVE_STAR_HALF, RatingControlMode.fromStored(null))
        assertEquals(RatingControlMode.FIVE_STAR_HALF, RatingControlMode.fromStored("UNKNOWN"))

        val prefs = mutablePreferencesOf()
        assertEquals(ProgressRingStyle.CLASSIC_DOT, SettingsRepository.readProgressRingStyle(prefs))
        assertEquals(RatingControlMode.FIVE_STAR_HALF, SettingsRepository.readRatingControlMode(prefs))

        ProgressRingStyle.entries.forEach { style ->
            SettingsRepository.writeProgressRingStyle(prefs, style)
            assertEquals(style, SettingsRepository.readProgressRingStyle(prefs))
        }
        RatingControlMode.entries.forEach { mode ->
            SettingsRepository.writeRatingControlMode(prefs, mode)
            assertEquals(mode, SettingsRepository.readRatingControlMode(prefs))
        }
    }

    @Test
    fun `nextMonotonicTimestampMs stays strictly monotonic within the same millisecond`() {
        val last = java.util.concurrent.atomic.AtomicLong(0L)
        assertEquals(1_700_000_000_000L, SyncQueueManager.nextMonotonicTimestampMs(last, 1_700_000_000_000L))
        assertEquals(1_700_000_000_001L, SyncQueueManager.nextMonotonicTimestampMs(last, 1_700_000_000_000L))
        assertEquals(1_700_000_000_002L, SyncQueueManager.nextMonotonicTimestampMs(last, 1_699_999_999_999L))
        assertEquals(1_700_000_005_000L, SyncQueueManager.nextMonotonicTimestampMs(last, 1_700_000_005_000L))
    }
}
