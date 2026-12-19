package com.example.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

@Database(
    entities = [
        ListingEntity::class,
        PriceHistoryEntity::class,
        SellerEntity::class,
        RequestLogEntity::class,
    ],
    version = 1,
    exportSchema = false,
)
abstract class ScoutDatabase : RoomDatabase() {
    abstract fun scoutDao(): ScoutDao

    companion object {
        @Volatile
        private var INSTANCE: ScoutDatabase? = null

        fun getInstance(context: Context): ScoutDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    ScoutDatabase::class.java,
                    "vinted_scout.db"
                ).build().also { INSTANCE = it }
            }
        }
    }
}
