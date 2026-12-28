package io.github.wristtunes.data.offline

import android.content.ContentValues
import android.database.sqlite.SQLiteDatabase
import androidx.room.Room
import androidx.room.testing.MigrationTestHelper
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class WristTunesDatabaseMigrationTest {

    @get:Rule
    val helper: MigrationTestHelper = MigrationTestHelper(
        InstrumentationRegistry.getInstrumentation(),
        WristTunesDatabase::class.java
    )

    private val createdDbNames = mutableListOf<String>()

    @After
    fun tearDown() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        createdDbNames.forEach { dbName ->
            context.deleteDatabase(dbName)
        }
        createdDbNames.clear()
    }

    private fun trackDbName(name: String): String {
        createdDbNames.add(name)
        return name
    }

    @Test
    fun migrate1To2() {
        val dbName = trackDbName("migration_1_to_2_test.db")
        helper.createDatabase(dbName, 1).use { db ->
            insertV1SampleData(db)
        }

        val migratedDb = helper.runMigrationsAndValidate(
            dbName,
            2,
            true,
            WristTunesDatabase.MIGRATION_1_2
        )
        migratedDb.use { db ->
            val columns = readTableColumns(db, "offline_tracks")
            assertTrue("audio_codec missing", columns.containsKey("audio_codec"))
            assertTrue("bitrate_kbps missing", columns.containsKey("bitrate_kbps"))
            assertTrue("gain_db missing", columns.containsKey("gain_db"))
            assertEquals("TEXT", columns["audio_codec"]?.type)
            assertEquals(false, columns["audio_codec"]?.notNull)
            assertEquals("INTEGER", columns["bitrate_kbps"]?.type)
            assertEquals(false, columns["bitrate_kbps"]?.notNull)
            assertEquals("REAL", columns["gain_db"]?.type)
            assertEquals(false, columns["gain_db"]?.notNull)

            db.query(
                "SELECT rating_key, title, artist, album, file_size_bytes, quality, " +
                    "audio_codec, bitrate_kbps, gain_db FROM offline_tracks WHERE rating_key = ?",
                arrayOf("1001")
            ).use { cursor ->
                assertTrue(cursor.moveToFirst())
                assertEquals("1001", cursor.getString(0))
                assertEquals("Midnight Signal", cursor.getString(1))
                assertEquals("Echo Park", cursor.getString(2))
                assertEquals("Night Transit", cursor.getString(3))
                assertEquals(5_242_880L, cursor.getLong(4))
                assertEquals("mp3_192", cursor.getString(5))
                assertTrue(cursor.isNull(6))
                assertTrue(cursor.isNull(7))
                assertTrue(cursor.isNull(8))
            }

            db.query(
                "SELECT collection_key, type, title, track_count FROM offline_collections WHERE collection_key = ?",
                arrayOf("album:2001")
            ).use { cursor ->
                assertTrue(cursor.moveToFirst())
                assertEquals("album:2001", cursor.getString(0))
                assertEquals("album", cursor.getString(1))
                assertEquals("Night Transit", cursor.getString(2))
                assertEquals(1, cursor.getInt(3))
            }

            db.query(
                "SELECT collection_key, rating_key, position FROM offline_collection_tracks WHERE collection_key = ?",
                arrayOf("album:2001")
            ).use { cursor ->
                assertTrue(cursor.moveToFirst())
                assertEquals("album:2001", cursor.getString(0))
                assertEquals("1001", cursor.getString(1))
                assertEquals(0, cursor.getInt(2))
            }

            val updated = db.update(
                "offline_tracks",
                SQLiteDatabase.CONFLICT_ABORT,
                ContentValues().apply {
                    put("audio_codec", "aac")
                    put("bitrate_kbps", 192)
                    put("gain_db", -2.5f)
                },
                "rating_key = ?",
                arrayOf("1001")
            )
            assertEquals(1, updated)
        }
    }

    @Test
    fun migrate2To3() {
        val dbName = trackDbName("migration_2_to_3_test.db")
        helper.createDatabase(dbName, 2).use { db ->
            insertV2SampleData(db)
        }

        val migratedDb = helper.runMigrationsAndValidate(
            dbName,
            3,
            true,
            WristTunesDatabase.MIGRATION_2_3
        )
        migratedDb.use { db ->
            val columns = readTableColumns(db, "offline_tracks")
            assertTrue("user_rating missing", columns.containsKey("user_rating"))
            assertEquals("REAL", columns["user_rating"]?.type)
            assertEquals(false, columns["user_rating"]?.notNull)

            db.query(
                "SELECT rating_key, audio_codec, bitrate_kbps, gain_db, user_rating FROM offline_tracks WHERE rating_key = ?",
                arrayOf("1002")
            ).use { cursor ->
                assertTrue(cursor.moveToFirst())
                assertEquals("1002", cursor.getString(0))
                assertEquals("opus", cursor.getString(1))
                assertEquals(128, cursor.getInt(2))
                assertEquals(-1.25f, cursor.getFloat(3), 0.001f)
                assertTrue(cursor.isNull(4))
            }

            val expectedTables = listOf(
                "saved_queue_items",
                "saved_playback_state",
                "pending_scrobbles",
                "pending_ratings"
            )
            expectedTables.forEach { table ->
                assertTrue("Missing table $table", tableExists(db, table))
            }

            insertV3OnlySampleData(db)

            db.query("SELECT rating_key, title, user_rating FROM saved_queue_items WHERE position = 0").use { c ->
                assertTrue(c.moveToFirst())
                assertEquals("1002", c.getString(0))
                assertEquals("Harbor Lights", c.getString(1))
                assertEquals(10.0f, c.getFloat(2), 0.001f)
            }
            db.query("SELECT id, current_index, position_ms, shuffle_mode, repeat_mode, offline_only FROM saved_playback_state WHERE id = 1").use { c ->
                assertTrue(c.moveToFirst())
                assertEquals(1, c.getInt(0))
                assertEquals(0, c.getInt(1))
                assertEquals(45_000L, c.getLong(2))
                assertEquals(1, c.getInt(3))
                assertEquals(2, c.getInt(4))
                assertEquals(1, c.getInt(5))
            }
            db.query("SELECT rating_key, played_at_epoch_ms FROM pending_scrobbles").use { c ->
                assertTrue(c.moveToFirst())
                assertEquals("1002", c.getString(0))
                assertEquals(1_735_000_123_000L, c.getLong(1))
            }
            db.query("SELECT rating_key, rating, updated_at_epoch_ms FROM pending_ratings WHERE rating_key = '1002'").use { c ->
                assertTrue(c.moveToFirst())
                assertEquals("1002", c.getString(0))
                assertEquals(8.0f, c.getFloat(1), 0.001f)
                assertEquals(1_735_000_456_000L, c.getLong(2))
            }
        }
    }

    @Test
    fun migrate3To4() {
        val dbName = trackDbName("migration_3_to_4_test.db")
        helper.createDatabase(dbName, 3).use { db ->
            insertV2SampleData(db)
            db.update(
                "offline_tracks",
                SQLiteDatabase.CONFLICT_ABORT,
                ContentValues().apply { put("user_rating", 10.0f) },
                "rating_key = ?",
                arrayOf("1002")
            )
            insertV3OnlySampleData(db)
        }

        val migratedDb = helper.runMigrationsAndValidate(
            dbName,
            4,
            true,
            WristTunesDatabase.MIGRATION_3_4
        )
        migratedDb.use { db ->
            assertTrue("Missing table recent_played_tracks", tableExists(db, "recent_played_tracks"))

            db.insert(
                "recent_played_tracks",
                SQLiteDatabase.CONFLICT_ABORT,
                ContentValues().apply {
                    put("rating_key", "1003")
                    put("title", "City Overpass")
                    put("artist", "Northline")
                    put("album", "Late Bus")
                    put("album_rating_key", "2003")
                    put("artist_rating_key", "3003")
                    put("duration_ms", 215_000L)
                    put("thumb_path", "/library/metadata/2003/thumb")
                    put("part_key", "/library/parts/3003/file.flac")
                    put("container", "flac")
                    put("audio_codec", "flac")
                    put("bitrate_kbps", 950)
                    put("gain_db", -3.0f)
                    put("user_rating", 6.0f)
                    put("local_file_path", "/data/user/0/io.github.wristtunes/files/offline/1003.flac")
                    put("local_thumb_path", "/data/user/0/io.github.wristtunes/files/offline/1003.jpg")
                    put("played_at_epoch_ms", 1_735_000_999_000L)
                }
            )

            db.query("SELECT rating_key, title, played_at_epoch_ms FROM recent_played_tracks WHERE rating_key = '1003'").use { c ->
                assertTrue(c.moveToFirst())
                assertEquals("1003", c.getString(0))
                assertEquals("City Overpass", c.getString(1))
                assertEquals(1_735_000_999_000L, c.getLong(2))
            }

            // Prior rows survive intact across 3 -> 4.
            db.query("SELECT rating_key, user_rating FROM offline_tracks WHERE rating_key = '1002'").use { c ->
                assertTrue(c.moveToFirst())
                assertEquals("1002", c.getString(0))
                assertEquals(10.0f, c.getFloat(1), 0.001f)
            }
            db.query("SELECT COUNT(*) FROM saved_queue_items").use { c ->
                assertTrue(c.moveToFirst())
                assertEquals(1, c.getInt(0))
            }
            db.query("SELECT position_ms FROM saved_playback_state WHERE id = 1").use { c ->
                assertTrue(c.moveToFirst())
                assertEquals(45_000L, c.getLong(0))
            }
            db.query("SELECT COUNT(*) FROM pending_scrobbles").use { c ->
                assertTrue(c.moveToFirst())
                assertEquals(1, c.getInt(0))
            }
            db.query("SELECT rating FROM pending_ratings WHERE rating_key = '1002'").use { c ->
                assertTrue(c.moveToFirst())
                assertEquals(8.0f, c.getFloat(0), 0.001f)
            }
        }
    }

    @Test
    fun migrateAll1To4AndValidateSchema() {
        val dbName = trackDbName("migration_1_to_4_full_test.db")
        helper.createDatabase(dbName, 1).use { db ->
            insertV1SampleData(db)
        }

        helper.runMigrationsAndValidate(
            dbName,
            4,
            true,
            WristTunesDatabase.MIGRATION_1_2,
            WristTunesDatabase.MIGRATION_2_3,
            WristTunesDatabase.MIGRATION_3_4
        ).close()

        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val roomDb = Room.databaseBuilder(
            context,
            WristTunesDatabase::class.java,
            dbName
        )
            .addMigrations(
                WristTunesDatabase.MIGRATION_1_2,
                WristTunesDatabase.MIGRATION_2_3,
                WristTunesDatabase.MIGRATION_3_4
            )
            .build()

        try {
            runBlocking {
                val dao = roomDb.offlineDao()
                val migratedTrack = dao.getTrack("1001")
                assertNotNull(migratedTrack)
                assertEquals("Midnight Signal", migratedTrack!!.title)
                assertEquals("Echo Park", migratedTrack.artist)
                assertEquals("Night Transit", migratedTrack.album)
                assertEquals("2001", migratedTrack.albumRatingKey)
                assertEquals("3001", migratedTrack.artistRatingKey)
                assertEquals(198_000L, migratedTrack.durationMs)
                assertEquals(1, migratedTrack.trackNumber)
                assertEquals("/library/metadata/2001/thumb", migratedTrack.thumbPath)
                assertEquals("/library/parts/1001/file.mp3", migratedTrack.partKey)
                assertEquals("mp3", migratedTrack.container)
                assertNull(migratedTrack.audioCodec)
                assertNull(migratedTrack.bitrateKbps)
                assertNull(migratedTrack.gainDb)
                assertNull(migratedTrack.userRating)
                assertEquals(5_242_880L, migratedTrack.fileSizeBytes)
                assertEquals("mp3_192", migratedTrack.quality)

                val collection = dao.getCollection("album:2001")
                assertNotNull(collection)
                assertEquals("Night Transit", collection!!.title)
                val collectionTracks = dao.getTracksForCollection("album:2001")
                assertEquals(1, collectionTracks.size)
                assertEquals("1001", collectionTracks[0].ratingKey)

                assertTrue(dao.getSavedQueueItems().isEmpty())
                assertNull(dao.getSavedPlaybackState())
                assertTrue(dao.getPendingScrobbles().isEmpty())
                assertTrue(dao.getPendingRatings().isEmpty())
                assertTrue(dao.getRecentPlayedTracks().isEmpty())

                dao.recordRecentPlayed(
                    RecentPlayedTrackEntity.fromMediaTrack(
                        migratedTrack.toMediaTrack(),
                        playedAtEpochMs = 1_735_001_000_000L
                    )
                )
                assertEquals(1, dao.getRecentPlayedTracks().size)
            }
        } finally {
            roomDb.close()
        }
    }

    private fun insertV1SampleData(db: SupportSQLiteDatabase) {
        db.insert(
            "offline_tracks",
            SQLiteDatabase.CONFLICT_ABORT,
            ContentValues().apply {
                put("rating_key", "1001")
                put("title", "Midnight Signal")
                put("artist", "Echo Park")
                put("album", "Night Transit")
                put("album_rating_key", "2001")
                put("artist_rating_key", "3001")
                put("duration_ms", 198_000L)
                put("track_number", 1)
                put("thumb_path", "/library/metadata/2001/thumb")
                put("part_key", "/library/parts/1001/file.mp3")
                put("container", "mp3")
                put("local_file_path", "/data/user/0/io.github.wristtunes/files/offline/1001.mp3")
                put("local_thumb_path", "/data/user/0/io.github.wristtunes/files/offline/1001.jpg")
                put("file_size_bytes", 5_242_880L)
                put("quality", "mp3_192")
                put("downloaded_at_epoch_ms", 1_700_000_000_000L)
            }
        )
        db.insert(
            "offline_collections",
            SQLiteDatabase.CONFLICT_ABORT,
            ContentValues().apply {
                put("collection_key", "album:2001")
                put("type", "album")
                put("title", "Night Transit")
                put("subtitle", "Echo Park")
                put("local_thumb_path", "/data/user/0/io.github.wristtunes/files/offline/1001.jpg")
                put("track_count", 1)
                put("created_at_epoch_ms", 1_700_000_000_000L)
            }
        )
        db.insert(
            "offline_collection_tracks",
            SQLiteDatabase.CONFLICT_ABORT,
            ContentValues().apply {
                put("collection_key", "album:2001")
                put("rating_key", "1001")
                put("position", 0)
            }
        )
    }

    private fun insertV2SampleData(db: SupportSQLiteDatabase) {
        db.insert(
            "offline_tracks",
            SQLiteDatabase.CONFLICT_ABORT,
            ContentValues().apply {
                put("rating_key", "1002")
                put("title", "Harbor Lights")
                put("artist", "Low Tide")
                put("album", "Pier Sessions")
                put("album_rating_key", "2002")
                put("artist_rating_key", "3002")
                put("duration_ms", 242_000L)
                put("track_number", 3)
                put("thumb_path", "/library/metadata/2002/thumb")
                put("part_key", "/library/parts/1002/file.opus")
                put("container", "ogg")
                put("audio_codec", "opus")
                put("bitrate_kbps", 128)
                put("gain_db", -1.25f)
                put("local_file_path", "/data/user/0/io.github.wristtunes/files/offline/1002.opus")
                put("local_thumb_path", "/data/user/0/io.github.wristtunes/files/offline/1002.jpg")
                put("file_size_bytes", 3_872_000L)
                put("quality", "opus_128")
                put("downloaded_at_epoch_ms", 1_720_000_000_000L)
            }
        )
        db.insert(
            "offline_collections",
            SQLiteDatabase.CONFLICT_ABORT,
            ContentValues().apply {
                put("collection_key", "album:2002")
                put("type", "album")
                put("title", "Pier Sessions")
                put("subtitle", "Low Tide")
                put("local_thumb_path", "/data/user/0/io.github.wristtunes/files/offline/1002.jpg")
                put("track_count", 1)
                put("created_at_epoch_ms", 1_720_000_000_000L)
            }
        )
        db.insert(
            "offline_collection_tracks",
            SQLiteDatabase.CONFLICT_ABORT,
            ContentValues().apply {
                put("collection_key", "album:2002")
                put("rating_key", "1002")
                put("position", 0)
            }
        )
    }

    private fun insertV3OnlySampleData(db: SupportSQLiteDatabase) {
        db.insert(
            "saved_queue_items",
            SQLiteDatabase.CONFLICT_ABORT,
            ContentValues().apply {
                put("position", 0)
                put("rating_key", "1002")
                put("title", "Harbor Lights")
                put("artist", "Low Tide")
                put("album", "Pier Sessions")
                put("album_rating_key", "2002")
                put("artist_rating_key", "3002")
                put("duration_ms", 242_000L)
                put("track_number", 3)
                put("thumb_path", "/library/metadata/2002/thumb")
                put("part_key", "/library/parts/1002/file.opus")
                put("container", "ogg")
                put("audio_codec", "opus")
                put("bitrate_kbps", 128)
                put("gain_db", -1.25f)
                put("user_rating", 10.0f)
                put("local_file_path", "/data/user/0/io.github.wristtunes/files/offline/1002.opus")
                put("local_thumb_path", "/data/user/0/io.github.wristtunes/files/offline/1002.jpg")
            }
        )
        db.insert(
            "saved_playback_state",
            SQLiteDatabase.CONFLICT_ABORT,
            ContentValues().apply {
                put("id", 1)
                put("current_index", 0)
                put("position_ms", 45_000L)
                put("shuffle_mode", 1)
                put("repeat_mode", 2)
                put("offline_only", 1)
                put("updated_at_epoch_ms", 1_735_000_000_000L)
            }
        )
        db.insert(
            "pending_scrobbles",
            SQLiteDatabase.CONFLICT_ABORT,
            ContentValues().apply {
                put("rating_key", "1002")
                put("played_at_epoch_ms", 1_735_000_123_000L)
            }
        )
        db.insert(
            "pending_ratings",
            SQLiteDatabase.CONFLICT_ABORT,
            ContentValues().apply {
                put("rating_key", "1002")
                put("rating", 8.0f)
                put("updated_at_epoch_ms", 1_735_000_456_000L)
            }
        )
    }

    private data class ColumnInfo(val type: String, val notNull: Boolean)

    private fun readTableColumns(db: SupportSQLiteDatabase, table: String): Map<String, ColumnInfo> {
        val result = mutableMapOf<String, ColumnInfo>()
        db.query("PRAGMA table_info(`$table`)").use { cursor ->
            val nameIdx = cursor.getColumnIndexOrThrow("name")
            val typeIdx = cursor.getColumnIndexOrThrow("type")
            val notNullIdx = cursor.getColumnIndexOrThrow("notnull")
            while (cursor.moveToNext()) {
                result[cursor.getString(nameIdx)] = ColumnInfo(
                    type = cursor.getString(typeIdx),
                    notNull = cursor.getInt(notNullIdx) != 0
                )
            }
        }
        return result
    }

    private fun tableExists(db: SupportSQLiteDatabase, table: String): Boolean {
        db.query(
            "SELECT name FROM sqlite_master WHERE type = 'table' AND name = ?",
            arrayOf(table)
        ).use { cursor ->
            return cursor.moveToFirst()
        }
    }
}
