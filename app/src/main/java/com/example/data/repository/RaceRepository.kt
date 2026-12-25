package com.example.data.repository

import android.util.Log
import com.example.data.local.RaceDao
import com.example.data.local.RaceResultMapper
import com.example.data.local.TrainingProgressEntity
import com.example.data.local.UserPreferencesDataStore
import com.example.data.remote.FirestoreProfileRepository
import com.example.data.remote.NetworkClient
import com.example.data.remote.RegisterDeviceRequest
import com.example.data.remote.RemoteRaceBackend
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
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.UserProfileChangeRequest
import com.google.firebase.messaging.FirebaseMessaging
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await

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
    private val firebaseAuthProvider: () -> FirebaseAuth? = {
        runCatching { FirebaseAuth.getInstance() }.getOrNull()
    }
) : RaceRepository {
    private val firebaseAuth: FirebaseAuth? get() = firebaseAuthProvider()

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
        val uid = authenticatedUid.ifBlank { firebaseAuth?.currentUser?.uid.orEmpty() }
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
        if (firebaseAuth?.currentUser == null) {
            return Result.failure(IllegalStateException("Sign in with an email account to generate a live invite code."))
        }
        return remoteBackend.createServerRaceInviteCode(mode, durationMinutes)
    }

    override suspend fun joinRaceByInviteCode(code: String): Result<String> {
        if (firebaseAuth?.currentUser == null) {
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
    val currentFirebaseUid: String?
    suspend fun restoreSession()
    suspend fun updateProfile(displayName: String, weightKg: Float, dailyGoalKm: Float, bio: String? = null): Result<Unit>
    suspend fun signInWithEmail(email: String, password: String): Result<UserProfile>
    suspend fun registerAccount(
        displayName: String,
        email: String,
        password: String,
        weightKg: Float,
        dailyGoalKm: Float
    ): Result<UserProfile>
    suspend fun sendPasswordReset(email: String): Result<Unit>
    suspend fun sendEmailVerification(): Result<Unit>
    suspend fun refreshVerificationStatus(): Result<Boolean>
    suspend fun continueAsGuest(displayName: String = "Guest Runner", weightKg: Float = 70f)
    suspend fun signOut(): Result<Unit>
    suspend fun deleteAccount(): Result<Unit>
    suspend fun setOnboardingCompleted(completed: Boolean)
    suspend fun setPreferredLocale(localeTag: String): Result<Unit>
    suspend fun registerFcmToken(token: String)
}

class FirebaseUserRepository(
    private val preferencesDataStore: UserPreferencesDataStore,
    private val firestoreProfileRepo: FirestoreProfileRepository,
    private val networkClient: NetworkClient,
    private val firebaseAuthProvider: () -> FirebaseAuth? = {
        runCatching { FirebaseAuth.getInstance() }.getOrNull()
    }
) : UserRepository {

    private val repoScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val firebaseAuth: FirebaseAuth? get() = firebaseAuthProvider()

    override val userProfile: Flow<UserProfile> = preferencesDataStore.userProfileFlow

    override val currentFirebaseUid: String?
        get() = firebaseAuth?.currentUser?.uid

    init {
        repoScope.launch {
            preferencesDataStore.purgeLegacyPasswordHash()
        }
    }

    override suspend fun restoreSession() {
        preferencesDataStore.purgeLegacyPasswordHash()
        val user = firebaseAuth?.currentUser ?: return
        try {
            val existingLocal = preferencesDataStore.userProfileFlow.first()
            val remoteProfile = firestoreProfileRepo.fetchProfile(user.uid).getOrNull()
            val backendMe = runCatching { networkClient.api?.getMe()?.data }.getOrNull()

            val resolvedLocale = com.example.i18n.AppLanguage.normalizeTagOrNull(backendMe?.preferredLocale)
                ?: com.example.i18n.AppLanguage.normalizeTagOrNull(remoteProfile?.preferredLocale)
                ?: existingLocal.preferredLocale
            com.example.i18n.LocaleManager.currentLanguage = com.example.i18n.AppLanguage.fromTag(resolvedLocale)

            preferencesDataStore.cacheAuthenticatedProfile(
                uid = user.uid,
                email = user.email,
                emailVerified = user.isEmailVerified,
                displayName = backendMe?.displayName
                    ?: remoteProfile?.displayName
                    ?: user.displayName
                    ?: existingLocal.displayName,
                weightKg = backendMe?.weightKg
                    ?: remoteProfile?.weightKg?.toFloat()
                    ?: existingLocal.weightKg,
                dailyGoalKm = backendMe?.dailyGoalKm
                    ?: remoteProfile?.dailyGoalKm?.toFloat()
                    ?: existingLocal.dailyGoalKm,
                bio = backendMe?.bio ?: remoteProfile?.bio,
                friendCode = backendMe?.friendCode ?: remoteProfile?.friendCode,
                backendUserId = backendMe?.id,
                preferredLocale = resolvedLocale
            )
            syncCurrentFcmToken()
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: Exception) {
            Log.w("FirebaseUserRepo", "restoreSession failed: ${e.message}")
        }
    }

    override suspend fun signInWithEmail(email: String, password: String): Result<UserProfile> {
        return try {
            val auth = firebaseAuth ?: return Result.failure(IllegalStateException("Firebase Auth is not initialized."))
            val result = auth.signInWithEmailAndPassword(email.trim(), password).await()
            val user = result.user ?: return Result.failure(IllegalStateException("Authentication failed."))
            val existingLocal = preferencesDataStore.userProfileFlow.first()
            val remoteProfile = firestoreProfileRepo.fetchProfile(user.uid).getOrNull()
            val backendMe = runCatching { networkClient.api?.getMe()?.data }.getOrNull()

            val displayName = backendMe?.displayName
                ?: remoteProfile?.displayName
                ?: user.displayName
                ?: email.substringBefore("@").replaceFirstChar { it.uppercase() }
            val weight = backendMe?.weightKg ?: remoteProfile?.weightKg?.toFloat() ?: existingLocal.weightKg
            val goal = backendMe?.dailyGoalKm ?: remoteProfile?.dailyGoalKm?.toFloat() ?: existingLocal.dailyGoalKm

            val resolvedLocale = com.example.i18n.AppLanguage.normalizeTagOrNull(backendMe?.preferredLocale)
                ?: com.example.i18n.AppLanguage.normalizeTagOrNull(remoteProfile?.preferredLocale)
                ?: existingLocal.preferredLocale
            com.example.i18n.LocaleManager.currentLanguage = com.example.i18n.AppLanguage.fromTag(resolvedLocale)

            firestoreProfileRepo.upsertProfile(
                uid = user.uid,
                displayName = displayName,
                email = user.email,
                weightKg = weight,
                dailyGoalKm = goal,
                bio = backendMe?.bio ?: remoteProfile?.bio,
                friendCode = backendMe?.friendCode ?: remoteProfile?.friendCode,
                preferredLocale = resolvedLocale,
                isNewAccount = remoteProfile == null
            )

            preferencesDataStore.cacheAuthenticatedProfile(
                uid = user.uid,
                email = user.email,
                emailVerified = user.isEmailVerified,
                displayName = displayName,
                weightKg = weight,
                dailyGoalKm = goal,
                bio = backendMe?.bio ?: remoteProfile?.bio,
                friendCode = backendMe?.friendCode ?: remoteProfile?.friendCode,
                backendUserId = backendMe?.id,
                preferredLocale = resolvedLocale
            )
            syncCurrentFcmToken()
            Result.success(preferencesDataStore.userProfileFlow.first())
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    override suspend fun registerAccount(
        displayName: String,
        email: String,
        password: String,
        weightKg: Float,
        dailyGoalKm: Float
    ): Result<UserProfile> {
        return try {
            val safeName = displayName.trim().ifEmpty { "Runner" }
            val auth = firebaseAuth ?: return Result.failure(IllegalStateException("Firebase Auth is not initialized."))
            val result = auth.createUserWithEmailAndPassword(email.trim(), password).await()
            val user = result.user ?: return Result.failure(IllegalStateException("Account creation failed."))

            runCatching {
                user.updateProfile(
                    UserProfileChangeRequest.Builder().setDisplayName(safeName).build()
                ).await()
            }
            runCatching { user.sendEmailVerification().await() }

            val localLocale = com.example.i18n.AppLanguage.fromTag(
                preferencesDataStore.preferredLocaleFlow.first()
            ).tag
            com.example.i18n.LocaleManager.currentLanguage = com.example.i18n.AppLanguage.fromTag(localLocale)

            firestoreProfileRepo.upsertProfile(
                uid = user.uid,
                displayName = safeName,
                email = user.email,
                weightKg = weightKg,
                dailyGoalKm = dailyGoalKm,
                preferredLocale = localLocale,
                isNewAccount = true
            )

            val backendMe = runCatching {
                networkClient.api?.updateMe(
                    UpdateProfileRequest(
                        displayName = safeName,
                        weightKg = weightKg,
                        dailyGoalKm = dailyGoalKm,
                        preferredLocale = localLocale
                    )
                )?.data
            }.getOrNull()

            preferencesDataStore.cacheAuthenticatedProfile(
                uid = user.uid,
                email = user.email,
                emailVerified = user.isEmailVerified,
                displayName = safeName,
                weightKg = weightKg,
                dailyGoalKm = dailyGoalKm,
                friendCode = backendMe?.friendCode,
                backendUserId = backendMe?.id,
                preferredLocale = localLocale
            )
            syncCurrentFcmToken()
            Result.success(preferencesDataStore.userProfileFlow.first())
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    override suspend fun updateProfile(
        displayName: String,
        weightKg: Float,
        dailyGoalKm: Float,
        bio: String?
    ): Result<Unit> {
        val safeName = displayName.trim().ifEmpty { "Runner" }
        preferencesDataStore.updateProfile(safeName, weightKg, dailyGoalKm, bio)
        val user = firebaseAuth?.currentUser ?: return Result.success(Unit)
        return try {
            runCatching {
                user.updateProfile(
                    UserProfileChangeRequest.Builder().setDisplayName(safeName).build()
                ).await()
            }
            firestoreProfileRepo.upsertProfile(
                uid = user.uid,
                displayName = safeName,
                email = user.email,
                weightKg = weightKg,
                dailyGoalKm = dailyGoalKm,
                bio = bio
            ).onFailure {
                Log.w("FirebaseUserRepo", "Firestore profile sync failed after local save: ${it.message}")
            }
            runCatching {
                networkClient.api?.updateMe(
                    UpdateProfileRequest(
                        displayName = safeName,
                        bio = bio,
                        weightKg = weightKg,
                        dailyGoalKm = dailyGoalKm
                    )
                )
            }.onFailure {
                Log.w("FirebaseUserRepo", "Backend profile sync deferred after local save: ${it.message}")
            }
            Result.success(Unit)
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: Exception) {
            Log.w("FirebaseUserRepo", "updateProfile failed: ${e.message}")
            Result.failure(e)
        }
    }

    override suspend fun sendPasswordReset(email: String): Result<Unit> {
        return try {
            val auth = firebaseAuth ?: return Result.failure(IllegalStateException("Firebase Auth is not initialized."))
            auth.sendPasswordResetEmail(email.trim()).await()
            Result.success(Unit)
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    override suspend fun sendEmailVerification(): Result<Unit> {
        val user = firebaseAuth?.currentUser
            ?: return Result.failure(IllegalStateException("Not signed in."))
        return try {
            user.sendEmailVerification().await()
            Result.success(Unit)
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    override suspend fun refreshVerificationStatus(): Result<Boolean> {
        val user = firebaseAuth?.currentUser
            ?: return Result.failure(IllegalStateException("Not signed in."))
        return try {
            user.reload().await()
            val verified = user.isEmailVerified
            val local = preferencesDataStore.userProfileFlow.first()
            preferencesDataStore.cacheAuthenticatedProfile(
                uid = user.uid,
                email = user.email,
                emailVerified = verified,
                displayName = local.displayName,
                weightKg = local.weightKg,
                dailyGoalKm = local.dailyGoalKm,
                bio = local.bio,
                friendCode = local.friendCode,
                backendUserId = local.backendUserId
            )
            Result.success(verified)
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    override suspend fun continueAsGuest(displayName: String, weightKg: Float) {
        preferencesDataStore.continueAsGuest(displayName, weightKg)
    }

    override suspend fun signOut(): Result<Unit> {
        return try {
            val fcmToken = runCatching { FirebaseMessaging.getInstance().token.await() }.getOrNull()
            if (!fcmToken.isNullOrBlank()) {
                runCatching { networkClient.api?.unregisterDevice(fcmToken) }
            }
            firebaseAuth?.signOut()
            preferencesDataStore.clearSessionToGuest()
            Result.success(Unit)
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    override suspend fun deleteAccount(): Result<Unit> {
        val user = firebaseAuth?.currentUser
            ?: return Result.failure(IllegalStateException("Not signed in."))
        return try {
            // Check recent sign-in BEFORE wiping remote backend/Firestore data so
            // ERROR_REQUIRES_RECENT_LOGIN does not leave an orphaned Auth account with wiped data.
            val tokenResult = user.getIdToken(false).await()
            val authAgeSeconds = (System.currentTimeMillis() / 1000L) - tokenResult.authTimestamp
            if (authAgeSeconds > 300L) {
                return Result.failure(
                    IllegalStateException("Please sign out and sign back in before deleting your account.")
                )
            }

            runCatching { networkClient.api?.deleteMe() }
                .onFailure { Log.w("FirebaseUserRepo", "Backend deleteMe failed: ${it.message}") }
            firestoreProfileRepo.deleteProfile(user.uid)
                .onFailure { Log.w("FirebaseUserRepo", "Firestore deleteProfile failed: ${it.message}") }
            user.delete().await()
            preferencesDataStore.clearSessionToGuest()
            Result.success(Unit)
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    override suspend fun setOnboardingCompleted(completed: Boolean) {
        preferencesDataStore.setOnboardingCompleted(completed)
    }

    override suspend fun setPreferredLocale(localeTag: String): Result<Unit> {
        val language = com.example.i18n.AppLanguage.fromTag(localeTag)
        com.example.i18n.LocaleManager.currentLanguage = language
        preferencesDataStore.setPreferredLocale(language.tag)

        val user = firebaseAuth?.currentUser ?: return Result.success(Unit)
        return try {
            val local = preferencesDataStore.userProfileFlow.first()
            firestoreProfileRepo.upsertProfile(
                uid = user.uid,
                displayName = local.displayName,
                email = user.email,
                weightKg = local.weightKg,
                dailyGoalKm = local.dailyGoalKm,
                bio = local.bio,
                friendCode = local.friendCode,
                preferredLocale = language.tag
            )
            runCatching {
                networkClient.api?.updateMyLocale(
                    com.example.data.remote.UpdateLocaleRequest(preferredLocale = language.tag)
                )
            }
            Result.success(Unit)
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: Exception) {
            Log.w("FirebaseUserRepo", "Locale remote sync deferred: ${e.message}")
            Result.success(Unit)
        }
    }

    override suspend fun registerFcmToken(token: String) {
        preferencesDataStore.saveLastFcmToken(token)
        if (firebaseAuth?.currentUser != null && token.isNotBlank()) {
            runCatching {
                networkClient.api?.registerDevice(
                    RegisterDeviceRequest(
                        token = token,
                        platform = "android",
                        deviceName = android.os.Build.MODEL
                    )
                )
            }
        }
    }

    private suspend fun syncCurrentFcmToken() {
        runCatching {
            val token = FirebaseMessaging.getInstance().token.await()
            if (!token.isNullOrBlank()) {
                registerFcmToken(token)
            }
        }
    }
}
