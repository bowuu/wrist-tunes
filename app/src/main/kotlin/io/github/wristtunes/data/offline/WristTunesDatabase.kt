package io.github.wristtunes.data.offline

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [
        OfflineTrackEntity::class,
        OfflineCollectionEntity::class,
        OfflineCollectionTrackCrossRef::class,
        SavedQueueItemEntity::class,
        SavedPlaybackStateEntity::class,
        PendingScrobbleEntity::class,
        PendingRatingEntity::class,
        RecentPlayedTrackEntity::class
    ],
    version = 4,
    exportSchema = true
)
abstract class WristTunesDatabase : RoomDatabase() {
    abstract fun offlineDao(): OfflineDao

    companion object {
        private const val DB_NAME = "wristtunes_offline.db"

        /**
         * Adds audio codec, bitrate, and ReplayGain loudness columns without touching
         * existing downloaded offline tracks or collection mappings from v0.2.x (schema v1).
         */
        val MIGRATION_1_2: Migration = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `offline_tracks` ADD COLUMN `audio_codec` TEXT")
                db.execSQL("ALTER TABLE `offline_tracks` ADD COLUMN `bitrate_kbps` INTEGER")
                db.execSQL("ALTER TABLE `offline_tracks` ADD COLUMN `gain_db` REAL")
            }
        }

        /**
         * Adds persistent playback resumption queue/state tables, offline scrobble/rating
         * queues, and `user_rating` on offline tracks without touching existing downloads.
         */
        val MIGRATION_2_3: Migration = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `offline_tracks` ADD COLUMN `user_rating` REAL")
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `saved_queue_items` (
                        `position` INTEGER NOT NULL,
                        `rating_key` TEXT NOT NULL,
                        `title` TEXT NOT NULL,
                        `artist` TEXT NOT NULL,
                        `album` TEXT NOT NULL,
                        `album_rating_key` TEXT,
                        `artist_rating_key` TEXT,
                        `duration_ms` INTEGER NOT NULL,
                        `track_number` INTEGER,
                        `thumb_path` TEXT,
                        `part_key` TEXT NOT NULL,
                        `container` TEXT,
                        `audio_codec` TEXT,
                        `bitrate_kbps` INTEGER,
                        `gain_db` REAL,
                        `user_rating` REAL,
                        `local_file_path` TEXT,
                        `local_thumb_path` TEXT,
                        PRIMARY KEY(`position`)
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `saved_playback_state` (
                        `id` INTEGER NOT NULL,
                        `current_index` INTEGER NOT NULL,
                        `position_ms` INTEGER NOT NULL,
                        `shuffle_mode` INTEGER NOT NULL,
                        `repeat_mode` INTEGER NOT NULL,
                        `offline_only` INTEGER NOT NULL,
                        `updated_at_epoch_ms` INTEGER NOT NULL,
                        PRIMARY KEY(`id`)
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `pending_scrobbles` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `rating_key` TEXT NOT NULL,
                        `played_at_epoch_ms` INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `pending_ratings` (
                        `rating_key` TEXT NOT NULL,
                        `rating` REAL NOT NULL,
                        `updated_at_epoch_ms` INTEGER NOT NULL,
                        PRIMARY KEY(`rating_key`)
                    )
                    """.trimIndent()
                )
            }
        }

        /**
         * Adds persistent recently-played history for instant offline fallback without touching
         * any existing offline downloads, saved queues, or pending sync mutations.
         */
        val MIGRATION_3_4: Migration = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `recent_played_tracks` (
                        `rating_key` TEXT NOT NULL,
                        `title` TEXT NOT NULL,
                        `artist` TEXT NOT NULL,
                        `album` TEXT NOT NULL,
                        `album_rating_key` TEXT,
                        `artist_rating_key` TEXT,
                        `duration_ms` INTEGER NOT NULL,
                        `thumb_path` TEXT,
                        `part_key` TEXT NOT NULL,
                        `container` TEXT,
                        `audio_codec` TEXT,
                        `bitrate_kbps` INTEGER,
                        `gain_db` REAL,
                        `user_rating` REAL,
                        `local_file_path` TEXT,
                        `local_thumb_path` TEXT,
                        `played_at_epoch_ms` INTEGER NOT NULL,
                        PRIMARY KEY(`rating_key`)
                    )
                    """.trimIndent()
                )
            }
        }

        fun create(context: Context): WristTunesDatabase =
            Room.databaseBuilder(
                context.applicationContext,
                WristTunesDatabase::class.java,
                DB_NAME
            )
                .addMigrations(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4)
                .fallbackToDestructiveMigrationOnDowngrade(dropAllTables = true)
                .build()
    }
}
