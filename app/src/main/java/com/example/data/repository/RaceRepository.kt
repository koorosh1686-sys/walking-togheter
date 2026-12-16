package com.example.data.repository

import com.example.data.local.RaceDao
import com.example.data.local.RaceResultMapper
import com.example.data.local.TrainingProgressEntity
import com.example.data.local.UserPreferencesDataStore
import com.example.data.remote.RemoteRaceBackend
import com.example.domain.logic.LevelCalculator
import com.example.domain.model.AntiCheatStatus
import com.example.domain.model.LeaderboardCategory
import com.example.domain.model.LeaderboardEntry
import com.example.domain.model.LivePublicRace
import com.example.domain.model.RaceResult
import com.example.domain.model.TrainingPlanDay
import com.example.domain.model.UserAggregateStats
import com.example.domain.model.UserProfile
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

interface RaceRepository {
    fun observeRaceHistory(): Flow<List<RaceResult>>
    fun observeUserStats(): Flow<UserAggregateStats>
    fun observeTrainingPlan(): Flow<List<TrainingPlanDay>>
    suspend fun saveRaceResult(result: RaceResult): Long
    suspend fun getRaceById(raceId: Long): RaceResult?
    suspend fun toggleTrainingDay(dayNumber: Int, completed: Boolean)
    suspend fun getLeaderboard(
        category: LeaderboardCategory,
        currentUser: UserProfile,
        userStats: UserAggregateStats
    ): List<LeaderboardEntry>
    suspend fun getLivePublicRaces(): List<LivePublicRace>
    suspend fun createFriendInviteCode(raceTitle: String): String
}

class LocalRaceRepository(
    private val raceDao: RaceDao,
    private val remoteBackend: RemoteRaceBackend
) : RaceRepository {

    override fun observeRaceHistory(): Flow<List<RaceResult>> {
        return raceDao.observeAllRaces().map { entities ->
            entities.map(RaceResultMapper::toDomain)
        }
    }

    override fun observeUserStats(): Flow<UserAggregateStats> {
        return observeRaceHistory().map { races ->
            // Invalidated runs do not count toward official distance, wins, or level progression
            val countableRaces = races.filter { it.antiCheatStatus != AntiCheatStatus.INVALIDATED }
            val totalDistanceMeters = countableRaces.sumOf { it.distanceMeters }
            val totalWins = countableRaces.count { it.didWin == true }
            val totalCalories = countableRaces.sumOf { it.caloriesBurned }
            val validCount = races.count { it.antiCheatStatus == AntiCheatStatus.VALID }

            UserAggregateStats(
                totalDistanceMeters = totalDistanceMeters,
                totalWins = totalWins,
                totalCalories = totalCalories,
                totalRacesCompleted = races.size,
                validRacesCount = validCount,
                levelProgress = LevelCalculator.calculate(totalDistanceMeters)
            )
        }
    }

    override fun observeTrainingPlan(): Flow<List<TrainingPlanDay>> {
        val basePlan = defaultBeginnerTrainingPlan()
        return raceDao.observeTrainingProgress().map { progressList ->
            val completedMap = progressList.associateBy { it.dayNumber }
            basePlan.map { day ->
                day.copy(isCompleted = completedMap[day.dayNumber]?.isCompleted == true)
            }
        }
    }

    override suspend fun saveRaceResult(result: RaceResult): Long {
        val insertedId = raceDao.insertRace(RaceResultMapper.toEntity(result))
        remoteBackend.syncRaceResult("local_user", result.copy(id = insertedId))
        return insertedId
    }

    override suspend fun getRaceById(raceId: Long): RaceResult? {
        return raceDao.getRaceById(raceId)?.let(RaceResultMapper::toDomain)
    }

    override suspend fun toggleTrainingDay(dayNumber: Int, completed: Boolean) {
        raceDao.upsertTrainingProgress(
            TrainingProgressEntity(
                dayNumber = dayNumber,
                isCompleted = completed,
                completedAtMs = if (completed) System.currentTimeMillis() else null
            )
        )
    }

    override suspend fun getLeaderboard(
        category: LeaderboardCategory,
        currentUser: UserProfile,
        userStats: UserAggregateStats
    ): List<LeaderboardEntry> {
        val entries = remoteBackend.fetchLeaderboardCompetitors(currentUser, userStats)
        return when (category) {
            LeaderboardCategory.TOP_DISTANCE -> entries.sortedByDescending { it.totalDistanceKm }
            LeaderboardCategory.MOST_WINS -> entries.sortedWith(
                compareByDescending<LeaderboardEntry> { it.totalWins }
                    .thenByDescending { it.totalDistanceKm }
            )
            LeaderboardCategory.HIGHEST_LEVEL -> entries.sortedWith(
                compareByDescending<LeaderboardEntry> { it.level }
                    .thenByDescending { it.totalDistanceKm }
            )
        }
    }

    override suspend fun getLivePublicRaces(): List<LivePublicRace> {
        return remoteBackend.fetchLivePublicRaces()
    }

    override suspend fun createFriendInviteCode(raceTitle: String): String {
        return remoteBackend.generateFriendInviteCode(raceTitle)
    }

    private fun defaultBeginnerTrainingPlan(): List<TrainingPlanDay> = listOf(
        TrainingPlanDay(1, "Brisk Foundation Walk", 15, "Easy Aerobic", "Keep a steady cadence and focus on upright posture."),
        TrainingPlanDay(2, "Walk & Light Jog Intervals", 20, "Pace Control", "Alternate 3 min brisk walk with 1 min easy jog."),
        TrainingPlanDay(3, "Active Recovery Stroll", 15, "Recovery", "Relaxed stride to build daily consistency."),
        TrainingPlanDay(4, "5K Tempo Builder", 25, "Endurance", "Maintain an even pace through the middle 15 minutes."),
        TrainingPlanDay(5, "Sprint Cadence Drills", 20, "Speed", "Focus on quick, light footfalls with natural arm swing."),
        TrainingPlanDay(6, "Steady Distance Walk/Run", 30, "Stamina", "Stay hydrated and hold a comfortable conversational effort."),
        TrainingPlanDay(7, "Race Day Tune-Up", 15, "Readiness", "Short 15-minute sprint test to set your personal benchmark.")
    )
}

interface UserRepository {
    val userProfile: Flow<UserProfile>
    suspend fun updateProfile(displayName: String, weightKg: Float, dailyGoalKm: Float)
    suspend fun signInWithEmail(email: String, displayName: String)
    suspend fun registerAccount(
        displayName: String,
        email: String,
        password: String,
        weightKg: Float,
        dailyGoalKm: Float
    )
    suspend fun continueAsGuest(displayName: String = "Guest Runner", weightKg: Float = 70f)
    suspend fun switchToGuestMode()
    suspend fun setOnboardingCompleted(completed: Boolean)
}

class LocalUserRepository(
    private val preferencesDataStore: UserPreferencesDataStore
) : UserRepository {
    override val userProfile: Flow<UserProfile> = preferencesDataStore.userProfileFlow

    override suspend fun updateProfile(displayName: String, weightKg: Float, dailyGoalKm: Float) {
        preferencesDataStore.updateProfile(displayName, weightKg, dailyGoalKm)
    }

    override suspend fun signInWithEmail(email: String, displayName: String) {
        preferencesDataStore.signInWithEmail(email, displayName)
    }

    override suspend fun registerAccount(
        displayName: String,
        email: String,
        password: String,
        weightKg: Float,
        dailyGoalKm: Float
    ) {
        preferencesDataStore.registerAccount(displayName, email, password, weightKg, dailyGoalKm)
    }

    override suspend fun continueAsGuest(displayName: String, weightKg: Float) {
        preferencesDataStore.continueAsGuest(displayName, weightKg)
    }

    override suspend fun switchToGuestMode() {
        preferencesDataStore.switchToGuestMode()
    }

    override suspend fun setOnboardingCompleted(completed: Boolean) {
        preferencesDataStore.setOnboardingCompleted(completed)
    }
}
