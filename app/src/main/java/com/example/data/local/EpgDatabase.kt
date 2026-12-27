package com.example.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import com.example.data.model.EpgChannelEntity
import com.example.data.model.EpgProgrammeEntity
import com.example.data.model.EpgSourceEntity

@Database(
    entities = [
        EpgSourceEntity::class,
        EpgChannelEntity::class,
        EpgProgrammeEntity::class,
    ],
    version = 1,
    exportSchema = false,
)
abstract class EpgDatabase : RoomDatabase() {
    abstract fun epgDao(): EpgDao

    companion object {
        @Volatile
        private var INSTANCE: EpgDatabase? = null

        fun getInstance(context: Context): EpgDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    EpgDatabase::class.java,
                    "epg_cloud_db",
                ).fallbackToDestructiveMigration(dropAllTables = true)
                    .build()
                    .also { INSTANCE = it }
            }
        }
    }
}
