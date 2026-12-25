package io.github.wristtunes.data.offline

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

@Database(
    entities = [
        OfflineTrackEntity::class,
        OfflineCollectionEntity::class,
        OfflineCollectionTrackCrossRef::class
    ],
    version = 1,
    exportSchema = true
)
abstract class WristTunesDatabase : RoomDatabase() {
    abstract fun offlineDao(): OfflineDao

    companion object {
        private const val DB_NAME = "wristtunes_offline.db"

        fun create(context: Context): WristTunesDatabase =
            Room.databaseBuilder(
                context.applicationContext,
                WristTunesDatabase::class.java,
                DB_NAME
            ).fallbackToDestructiveMigration(dropAllTables = true)
                .build()
    }
}
