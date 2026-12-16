package com.example.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

@Database(
    entities = [RaceResultEntity::class, TrainingProgressEntity::class],
    version = 1,
    exportSchema = false
)
abstract class WalkingTogetherDatabase : RoomDatabase() {
    abstract fun raceDao(): RaceDao

    companion object {
        @Volatile
        private var INSTANCE: WalkingTogetherDatabase? = null

        fun getInstance(context: Context): WalkingTogetherDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    WalkingTogetherDatabase::class.java,
                    "walking_together.db"
                ).build().also { INSTANCE = it }
            }
        }
    }
}
