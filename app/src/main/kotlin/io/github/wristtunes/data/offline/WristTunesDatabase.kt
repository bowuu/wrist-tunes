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
        OfflineCollectionTrackCrossRef::class
    ],
    version = 2,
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

        fun create(context: Context): WristTunesDatabase =
            Room.databaseBuilder(
                context.applicationContext,
                WristTunesDatabase::class.java,
                DB_NAME
            )
                .addMigrations(MIGRATION_1_2)
                .fallbackToDestructiveMigrationOnDowngrade(dropAllTables = true)
                .build()
    }
}
