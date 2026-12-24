package com.example.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

@Database(
    entities = [
        FleetRecordEntity::class,
        SyncQueueEntity::class,
        SyncLogEntity::class
    ],
    version = 1,
    exportSchema = false
)
abstract class AvaFleetDatabase : RoomDatabase() {
    abstract fun fleetDao(): FleetDao

    companion object {
        @Volatile
        private var INSTANCE: AvaFleetDatabase? = null

        fun getInstance(context: Context): AvaFleetDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    AvaFleetDatabase::class.java,
                    "ava_fleet_docs_v3.db"
                ).build().also { INSTANCE = it }
            }
        }
    }
}
