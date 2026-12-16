package com.example.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface RaceDao {
    @Query("SELECT * FROM race_results ORDER BY timestampMs DESC")
    fun observeAllRaces(): Flow<List<RaceResultEntity>>

    @Query("SELECT * FROM race_results WHERE id = :raceId LIMIT 1")
    suspend fun getRaceById(raceId: Long): RaceResultEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertRace(entity: RaceResultEntity): Long

    @Query("DELETE FROM race_results WHERE id = :raceId")
    suspend fun deleteRaceById(raceId: Long)

    @Query("SELECT * FROM training_progress ORDER BY dayNumber ASC")
    fun observeTrainingProgress(): Flow<List<TrainingProgressEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertTrainingProgress(entity: TrainingProgressEntity)
}
