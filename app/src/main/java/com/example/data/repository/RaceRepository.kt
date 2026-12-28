package com.example.data.repository

import android.util.Log
import com.example.data.local.RaceDao
import com.example.data.local.RaceResultMapper
import com.example.data.local.TrainingProgressEntity
import com.example.data.local.UserPreferencesDataStore
import com.example.data.remote.BackendConfig
import com.example.data.remote.NetworkClient
import com.example.data.remote.RemoteRaceBackend
import com.example.data.remote.UpdateLocaleRequest
import com.example.data.remote.UpdateProfileRequest
import com.example.domain.logic.LevelCalculator
import com.example.domain.model.AntiCheatStatus
import com.example.domain.model.LeaderboardCategory
import com.example.domain.model.LeaderboardEntry
import com.example.domain.model.LivePublicRace
import com.example.domain.model.RaceMode
import com.example.domain.model.RaceResult
import com.example.domain.model.TrainingPlanDay
import com.example.domain.model.UserAggregateStats
import com.example.domain.model.UserProfile
import com.example.i18n.AppLanguage
import com.example.i18n.LocaleManager
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import retrofit2.HttpException

interface RaceRepository {
    val isBackendConfigured: Boolean
    fun observeRaceHistory(): Flow<List<RaceResult>>
    fun observeUserStats(): Flow<UserAggregateStats>
    fun observeTrainingPlan(): Flow<List<TrainingPlanDay>>
    suspend fun saveRaceResult(result: RaceResult, authenticatedUid: String = ""): Long
    suspend fun getRaceById(raceId: Long): RaceResult?
    suspend fun toggleTrainingDay(dayNumber: Int, completed: Boolean)
    suspend fun getLeaderboard(
        category: LeaderboardCategory,
        currentUserId: String
    ): Result<List<LeaderboardEntry>>
    suspend fun getLivePublicRaces(): Result<List<LivePublicRace>>
    suspend fun createFriendInviteCode(mode: RaceMode, durationMinutes: Int): Result<String>
    suspend fun joinRaceByInviteCode(code: String): Result<String>
}

class LocalRaceRepository(
    private val raceDao: RaceDao,
    private val remoteBackend: RemoteRaceBackend,
    private val backendSessionProvider: () -> Boolean = { false },
    private val backendUserIdProvider: suspend () -> String? = { null }
) : RaceRepository {
    private fun isSignedIn(): Boolean = backendSessionProvider()

    override val isBackendConfigured: Boolean
        get() = remoteBackend.isBackendConfigured

    override fun observeRaceHistory(): Flow<List<RaceResult>> {
        return raceDao.observeAllRaces().map { entities ->
            entities.map(RaceResultMapper::toDomain)
        }
    }

    override fun observeUserStats(): Flow<UserAggregateStats> {
        return observeRaceHistory().map { races ->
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

    override suspend fun saveRaceResult(result: RaceResult, authenticatedUid: String): Long {
        val insertedId = raceDao.insertRace(RaceResultMapper.toEntity(result))
        val uid = authenticatedUid
            .ifBlank { backendUserIdProvider().orEmpty() }
        if (uid.isNotBlank() && remoteBackend.isBackendConfigured) {
            remoteBackend.syncRaceResult(uid, result.copy(id = insertedId))
                .onFailure { Log.w(TAG, "Deferred backend race sync: ${it.message}") }
        }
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
        currentUserId: String
    ): Result<List<LeaderboardEntry>> {
        return remoteBackend.fetchLeaderboard(category, currentUserId)
    }

    override suspend fun getLivePublicRaces(): Result<List<LivePublicRace>> {
        return remoteBackend.fetchLivePublicRaces()
    }

    override suspend fun createFriendInviteCode(mode: RaceMode, durationMinutes: Int): Result<String> {
        if (!isSignedIn()) {
            return Result.failure(IllegalStateException("Sign in with an email account to generate a live invite code."))
        }
        return remoteBackend.createServerRaceInviteCode(mode, durationMinutes)
    }

    override suspend fun joinRaceByInviteCode(code: String): Result<String> {
        if (!isSignedIn()) {
            return Result.failure(IllegalStateException("Sign in with an email account to join a live race by invite code."))
        }
        return remoteBackend.joinRaceByInviteCode(code).map { it.id }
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

    companion object {
        private const val TAG = "LocalRaceRepository"
    }
}

interface UserRepository {
    val userProfile: Flow<UserProfile>
    val currentUserId: String?
    suspend fun restoreSession()
    suspend fun updateProfile(
        displayName: String,
        weightKg: Float,
        dailyGoalKm: Float,
        bio: String? = null,
        username: String? = null,
        showOnlineStatus: Boolean? = null,
        showLastSeen: Boolean? = null
    ): Result<Unit>
    suspend fun signInWithEmail(email: String, password: String): Result<UserProfile>
    suspend fun registerAccount(
        displayName: String,
        email: String,
        password: String,
        weightKg: Float,
        dailyGoalKm: Float
    ): Result<UserProfile>
    suspend fun sendPasswordReset(email: String): Result<Unit>
    suspend fun confirmPasswordReset(email: String, code: String, newPassword: String): Result<Unit>
    suspend fun sendEmailVerification(): Result<Unit>
    suspend fun confirmEmailVerification(code: String): Result<Boolean>
    suspend fun refreshVerificationStatus(): Result<Boolean>
    suspend fun continueAsGuest(displayName: String = "Guest Runner", weightKg: Float = 70f)
    suspend fun signOut(): Result<Unit>
    suspend fun deleteAccount(): Result<Unit>
    suspend fun setOnboardingCompleted(completed: Boolean)
    suspend fun setPreferredLocale(localeTag: String): Result<Unit>
}

class BackendUserRepository(
    private val preferencesDataStore: UserPreferencesDataStore,
    private val networkClient: NetworkClient
) : UserRepository {

    private val repoScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    @Volatile
    private var cachedUserId: String? = null

    override val userProfile: Flow<UserProfile> = preferencesDataStore.userProfileFlow

    override val currentUserId: String?
        get() = cachedUserId

    init {
        repoScope.launch {
            preferencesDataStore.purgeLegacyKeys()
            cachedUserId = networkClient.backendTokenStore.getTokens()?.backendUserId
        }
    }

    override suspend fun restoreSession() {
        preferencesDataStore.purgeLegacyKeys()
        val backendTokens = networkClient.backendTokenStore.getTokens() ?: run {
            cachedUserId = null
            return
        }
        cachedUserId = backendTokens.backendUserId
        try {
            val existingLocal = preferencesDataStore.userProfileFlow.first()
            val backendMe = networkClient.api?.getMe()?.data
            if (backendMe != null) {
                cachedUserId = backendMe.id
                val resolvedLocale = AppLanguage.normalizeTagOrNull(backendMe.preferredLocale)
                    ?: existingLocal.preferredLocale
                LocaleManager.currentLanguage = AppLanguage.fromTag(resolvedLocale)
                preferencesDataStore.cacheAuthenticatedProfile(
                    uid = backendMe.id,
                    email = backendMe.email ?: existingLocal.email,
                    emailVerified = backendMe.emailVerified,
                    displayName = backendMe.displayName,
                    weightKg = backendMe.weightKg ?: existingLocal.weightKg,
                    dailyGoalKm = backendMe.dailyGoalKm ?: existingLocal.dailyGoalKm,
                    bio = backendMe.bio ?: existingLocal.bio,
                    friendCode = backendMe.friendCode ?: existingLocal.friendCode,
                    backendUserId = backendMe.id,
                    preferredLocale = resolvedLocale,
                    username = backendMe.username,
                    showOnlineStatus = backendMe.showOnlineStatus,
                    showLastSeen = backendMe.showLastSeen
                )
            } else if (!networkClient.hasBackendSession()) {
                cachedUserId = null
                preferencesDataStore.clearSessionToGuest()
            }
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: HttpException) {
            if (e.code() == 401) {
                cachedUserId = null
                networkClient.backendTokenStore.clear()
                preferencesDataStore.clearSessionToGuest()
            } else {
                Log.w(TAG, "restoreSession backend check failed: HTTP ${e.code()}")
            }
        } catch (e: Exception) {
            Log.w(TAG, "restoreSession backend check deferred (${backendTokens.backendUserId}): ${e.message}")
        }
    }

    override suspend fun signInWithEmail(email: String, password: String): Result<UserProfile> {
        val trimmedEmail = email.trim()
        val response = networkClient.loginViaBackend(trimmedEmail, password)
            .getOrElse { return Result.failure(it) }
        val existingLocal = preferencesDataStore.userProfileFlow.first()
        val user = response.user
        cachedUserId = user.id
        val resolvedLocale = AppLanguage.normalizeTagOrNull(user.preferredLocale)
            ?: existingLocal.preferredLocale
        LocaleManager.currentLanguage = AppLanguage.fromTag(resolvedLocale)
        preferencesDataStore.cacheAuthenticatedProfile(
            uid = user.id,
            email = user.email ?: trimmedEmail,
            emailVerified = user.emailVerified,
            displayName = user.displayName,
            weightKg = user.weightKg ?: existingLocal.weightKg,
            dailyGoalKm = user.dailyGoalKm ?: existingLocal.dailyGoalKm,
            bio = user.bio,
            friendCode = user.friendCode,
            backendUserId = user.id,
            preferredLocale = resolvedLocale,
            username = user.username,
            showOnlineStatus = user.showOnlineStatus,
            showLastSeen = user.showLastSeen
        )
        return Result.success(preferencesDataStore.userProfileFlow.first())
    }

    override suspend fun registerAccount(
        displayName: String,
        email: String,
        password: String,
        weightKg: Float,
        dailyGoalKm: Float
    ): Result<UserProfile> {
        val safeName = displayName.trim().ifEmpty { "Runner" }
        val trimmedEmail = email.trim()
        val response = networkClient.registerViaBackend(
            displayName = safeName,
            email = trimmedEmail,
            password = password,
            weightKg = weightKg,
            dailyGoalKm = dailyGoalKm
        ).getOrElse { return Result.failure(it) }

        val localLocale = AppLanguage.fromTag(
            preferencesDataStore.preferredLocaleFlow.first()
        ).tag
        LocaleManager.currentLanguage = AppLanguage.fromTag(localLocale)
        runCatching {
            networkClient.api?.updateMyLocale(UpdateLocaleRequest(preferredLocale = localLocale))
        }
        val user = response.user
        cachedUserId = user.id
        preferencesDataStore.cacheAuthenticatedProfile(
            uid = user.id,
            email = user.email ?: trimmedEmail,
            emailVerified = user.emailVerified,
            displayName = user.displayName.ifBlank { safeName },
            weightKg = user.weightKg ?: weightKg,
            dailyGoalKm = user.dailyGoalKm ?: dailyGoalKm,
            bio = user.bio,
            friendCode = user.friendCode,
            backendUserId = user.id,
            preferredLocale = localLocale,
            username = user.username,
            showOnlineStatus = user.showOnlineStatus,
            showLastSeen = user.showLastSeen
        )
        return Result.success(preferencesDataStore.userProfileFlow.first())
    }

    override suspend fun updateProfile(
        displayName: String,
        weightKg: Float,
        dailyGoalKm: Float,
        bio: String?,
        username: String?,
        showOnlineStatus: Boolean?,
        showLastSeen: Boolean?
    ): Result<Unit> {
        val safeName = displayName.trim().ifEmpty { "Runner" }
        if (networkClient.hasBackendSession()) {
            try {
                val updated = networkClient.api?.updateMe(
                    UpdateProfileRequest(
                        displayName = safeName,
                        username = username?.trim()?.removePrefix("@")?.takeIf { it.isNotBlank() },
                        bio = bio,
                        weightKg = weightKg,
                        dailyGoalKm = dailyGoalKm,
                        showOnlineStatus = showOnlineStatus,
                        showLastSeen = showLastSeen
                    )
                )?.data
                if (updated != null) {
                    preferencesDataStore.cacheAuthenticatedProfile(
                        uid = updated.id,
                        email = updated.email,
                        emailVerified = updated.emailVerified,
                        displayName = updated.displayName,
                        weightKg = updated.weightKg ?: weightKg,
                        dailyGoalKm = updated.dailyGoalKm ?: dailyGoalKm,
                        bio = updated.bio,
                        friendCode = updated.friendCode,
                        backendUserId = updated.id,
                        preferredLocale = updated.preferredLocale,
                        username = updated.username,
                        showOnlineStatus = updated.showOnlineStatus,
                        showLastSeen = updated.showLastSeen
                    )
                } else {
                    preferencesDataStore.updateProfile(safeName, weightKg, dailyGoalKm, bio)
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (e: HttpException) {
                return Result.failure(IllegalStateException(BackendConfig.extractApiErrorMessage(e), e))
            } catch (e: Exception) {
                preferencesDataStore.updateProfile(safeName, weightKg, dailyGoalKm, bio)
                Log.w(TAG, "Backend profile sync deferred after local save: ${e.message}")
            }
        } else {
            preferencesDataStore.updateProfile(safeName, weightKg, dailyGoalKm, bio)
        }
        return Result.success(Unit)
    }

    override suspend fun sendPasswordReset(email: String): Result<Unit> {
        return networkClient.requestPasswordResetViaBackend(email)
    }

    override suspend fun confirmPasswordReset(
        email: String,
        code: String,
        newPassword: String
    ): Result<Unit> {
        return networkClient.confirmPasswordResetViaBackend(email, code, newPassword)
    }

    override suspend fun sendEmailVerification(): Result<Unit> {
        if (!networkClient.hasBackendSession()) {
            return Result.failure(IllegalStateException("Not signed in."))
        }
        return networkClient.requestEmailVerificationViaBackend()
    }

    override suspend fun confirmEmailVerification(code: String): Result<Boolean> {
        if (!networkClient.hasBackendSession()) {
            return Result.failure(IllegalStateException("Not signed in."))
        }
        return networkClient.confirmEmailVerificationViaBackend(code)
            .mapCatching {
                refreshVerificationStatus().getOrDefault(true)
            }
    }

    override suspend fun refreshVerificationStatus(): Result<Boolean> {
        if (!networkClient.hasBackendSession()) {
            return Result.failure(IllegalStateException("Not signed in."))
        }
        return try {
            val backendMe = networkClient.api?.getMe()?.data
                ?: return Result.failure(IllegalStateException("Unable to load account profile."))
            cachedUserId = backendMe.id
            val local = preferencesDataStore.userProfileFlow.first()
            preferencesDataStore.cacheAuthenticatedProfile(
                uid = backendMe.id,
                email = backendMe.email ?: local.email,
                emailVerified = backendMe.emailVerified,
                displayName = backendMe.displayName,
                weightKg = backendMe.weightKg ?: local.weightKg,
                dailyGoalKm = backendMe.dailyGoalKm ?: local.dailyGoalKm,
                bio = backendMe.bio ?: local.bio,
                friendCode = backendMe.friendCode ?: local.friendCode,
                backendUserId = backendMe.id,
                preferredLocale = backendMe.preferredLocale ?: local.preferredLocale,
                username = backendMe.username,
                showOnlineStatus = backendMe.showOnlineStatus,
                showLastSeen = backendMe.showLastSeen
            )
            Result.success(backendMe.emailVerified)
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: Exception) {
            Result.failure(IllegalStateException(BackendConfig.extractApiErrorMessage(e), e))
        }
    }

    override suspend fun continueAsGuest(displayName: String, weightKg: Float) {
        cachedUserId = null
        networkClient.backendTokenStore.clear()
        preferencesDataStore.continueAsGuest(displayName, weightKg)
    }

    override suspend fun signOut(): Result<Unit> {
        return try {
            networkClient.logoutViaBackend()
            cachedUserId = null
            preferencesDataStore.clearSessionToGuest()
            Result.success(Unit)
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    override suspend fun deleteAccount(): Result<Unit> {
        if (!networkClient.hasBackendSession()) {
            return Result.failure(IllegalStateException("Not signed in."))
        }
        return try {
            networkClient.api?.deleteMe()
            networkClient.backendTokenStore.clear()
            cachedUserId = null
            preferencesDataStore.clearSessionToGuest()
            Result.success(Unit)
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: Exception) {
            Result.failure(IllegalStateException(BackendConfig.extractApiErrorMessage(e), e))
        }
    }

    override suspend fun setOnboardingCompleted(completed: Boolean) {
        preferencesDataStore.setOnboardingCompleted(completed)
    }

    override suspend fun setPreferredLocale(localeTag: String): Result<Unit> {
        val language = AppLanguage.fromTag(localeTag)
        LocaleManager.currentLanguage = language
        preferencesDataStore.setPreferredLocale(language.tag)

        if (networkClient.hasBackendSession()) {
            runCatching {
                networkClient.api?.updateMyLocale(UpdateLocaleRequest(preferredLocale = language.tag))
            }.onFailure {
                Log.w(TAG, "Locale remote sync deferred: ${it.message}")
            }
        }
        return Result.success(Unit)
    }

    companion object {
        private const val TAG = "BackendUserRepository"
    }
}
