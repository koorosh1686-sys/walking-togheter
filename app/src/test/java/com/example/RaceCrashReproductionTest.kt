package com.example

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import com.example.calls.CallManager
import com.example.data.remote.NetworkClient
import com.example.data.remote.RealtimeSocketClient
import com.example.data.repository.RaceRepository
import com.example.data.repository.UserRepository
import com.example.domain.logic.LevelCalculator
import com.example.domain.model.AccountMode
import com.example.domain.model.LeaderboardCategory
import com.example.domain.model.LeaderboardEntry
import com.example.domain.model.LivePublicRace
import com.example.domain.model.RaceMode
import com.example.domain.model.RaceResult
import com.example.domain.model.TrainingPlanDay
import com.example.domain.model.UserAggregateStats
import com.example.domain.model.UserProfile
import com.example.tracking.TrackingSessionManager
import com.example.ui.navigation.WalkingTogetherRoot
import com.example.ui.theme.WalkingTogetherTheme
import com.example.ui.viewmodel.ActiveTrackingViewModel
import com.example.ui.viewmodel.FriendsViewModel
import com.example.ui.viewmodel.MainAppViewModel
import com.example.ui.viewmodel.PublicProfileViewModel
import com.example.ui.viewmodel.RacePortalViewModel
import com.example.ui.viewmodel.SocialViewModel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w411dp-h891dp-xxhdpi")
class RaceCrashReproductionTest {

    @get:Rule
    val composeRule = createComposeRule()

    private data class TestStack(
        val mainVm: MainAppViewModel,
        val trackingVm: ActiveTrackingViewModel,
        val socialVm: SocialViewModel,
        val racePortalVm: RacePortalViewModel,
        val friendsVm: FriendsViewModel,
        val publicProfileVm: PublicProfileViewModel
    )

    private fun createStack(
        initialProfile: UserProfile = UserProfile(
            id = "guest_1",
            displayName = "Runner",
            accountMode = AccountMode.GUEST,
            weightKg = 70f,
            dailyGoalKm = 5f,
            hasCompletedOnboarding = true,
            preferredLocale = "en"
        ),
        inviteResult: Result<String> = Result.failure(IllegalStateException("Backend server URL is not configured."))
    ): TestStack {
        val fakeRaceRepo = FakeRaceRepo(inviteResult = inviteResult)
        val fakeUserRepo = FakeUserRepo(initialProfile)
        val context = RuntimeEnvironment.getApplication()
        val networkClient = NetworkClient()
        val socketClient = RealtimeSocketClient()
        val mainVm = MainAppViewModel(fakeRaceRepo, fakeUserRepo)
        val trackingVm = ActiveTrackingViewModel(TrackingSessionManager(fakeRaceRepo))
        val socialVm = SocialViewModel(
            networkClient = networkClient,
            socketClient = socketClient,
            callManager = CallManager(context)
        )
        val racePortalVm = RacePortalViewModel(networkClient, socketClient)
        val friendsVm = FriendsViewModel(networkClient, socketClient)
        val publicProfileVm = PublicProfileViewModel(networkClient)
        return TestStack(mainVm, trackingVm, socialVm, racePortalVm, friendsVm, publicProfileVm)
    }

    @Test
    fun tapRaceTab_repeatedly_and_switchModes() {
        val stack = createStack()
        composeRule.setContent {
            WalkingTogetherTheme {
                WalkingTogetherRoot(
                    mainViewModel = stack.mainVm,
                    trackingViewModel = stack.trackingVm,
                    socialViewModel = stack.socialVm,
                    racePortalViewModel = stack.racePortalVm,
                    friendsViewModel = stack.friendsVm,
                    publicProfileViewModel = stack.publicProfileVm
                )
            }
        }
        composeRule.waitForIdle()

        // Tap Race tab from Home
        composeRule.onNodeWithTag("nav_create_race").assertIsDisplayed().performClick()
        composeRule.waitForIdle()

        assertTrue(
            "Expected Portal Race mode card to be displayed",
            composeRule.onAllNodesWithTag("mode_card_portal").fetchSemanticsNodes().isNotEmpty()
        )
        assertTrue(
            "Expected Solo Run mode card to be displayed",
            composeRule.onAllNodesWithTag("mode_card_solo").fetchSemanticsNodes().isNotEmpty()
        )
        assertTrue(
            "Expected CreateRace screen CTA to be displayed",
            composeRule.onAllNodesWithTag("create_race_cta_button").fetchSemanticsNodes().isNotEmpty()
        )

        // Toggle Solo Run open vs timed modes
        composeRule.onNodeWithTag("mode_tab_solo_timed").performScrollTo().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("duration_15_min").performScrollTo().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("duration_60_min").performScrollTo().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("mode_tab_solo").performScrollTo().performClick()
        composeRule.waitForIdle()

        // Navigate away and back repeatedly
        composeRule.onNodeWithTag("nav_leaderboard").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("nav_create_race").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("nav_chat").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("nav_create_race").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("nav_profile").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("nav_home").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("nav_create_race").performClick()
        composeRule.waitForIdle()
    }

    @Test
    fun tapRaceTab_withRealInviteCode_thenShareInvite() {
        val stack = createStack(
            inviteResult = Result.success("WT-ABC123")
        )
        composeRule.setContent {
            WalkingTogetherTheme {
                WalkingTogetherRoot(
                    mainViewModel = stack.mainVm,
                    trackingViewModel = stack.trackingVm,
                    socialViewModel = stack.socialVm,
                    racePortalViewModel = stack.racePortalVm,
                    friendsViewModel = stack.friendsVm,
                    publicProfileViewModel = stack.publicProfileVm
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("nav_create_race").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("create_race_open_portal_button").performScrollTo().performClick()
        composeRule.waitForIdle()
        assertTrue(
            "Expected Race Portal screen to open",
            composeRule.onAllNodesWithTag("portal_back_button").fetchSemanticsNodes().isNotEmpty()
        )
    }

    @Test
    fun guestOnboarding_thenTapRaceTab() {
        val stack = createStack(
            initialProfile = UserProfile(hasCompletedOnboarding = false, preferredLocale = "en")
        )
        composeRule.setContent {
            WalkingTogetherTheme {
                WalkingTogetherRoot(
                    mainViewModel = stack.mainVm,
                    trackingViewModel = stack.trackingVm,
                    socialViewModel = stack.socialVm,
                    racePortalViewModel = stack.racePortalVm,
                    friendsViewModel = stack.friendsVm,
                    publicProfileViewModel = stack.publicProfileVm
                )
            }
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("intro_skip_button").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("signup_guest_button").performScrollTo().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("nav_create_race").performClick()
        composeRule.waitForIdle()
        assertTrue(
            composeRule.onAllNodesWithTag("create_race_cta_button").fetchSemanticsNodes().isNotEmpty()
        )
    }

    @Test
    fun persianRtl_tapRaceTab() {
        val stack = createStack(
            initialProfile = UserProfile(
                hasCompletedOnboarding = true,
                preferredLocale = "fa",
                displayName = "کوروش"
            )
        )
        composeRule.setContent {
            WalkingTogetherTheme {
                WalkingTogetherRoot(
                    mainViewModel = stack.mainVm,
                    trackingViewModel = stack.trackingVm,
                    socialViewModel = stack.socialVm,
                    racePortalViewModel = stack.racePortalVm,
                    friendsViewModel = stack.friendsVm,
                    publicProfileViewModel = stack.publicProfileVm
                )
            }
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("nav_create_race").performClick()
        composeRule.waitForIdle()
        assertTrue(
            composeRule.onAllNodesWithTag("mode_card_portal").fetchSemanticsNodes().isNotEmpty()
        )
        composeRule.onNodeWithTag("mode_tab_solo_timed").performScrollTo().performClick()
        composeRule.waitForIdle()
    }

    private class FakeRaceRepo(
        private val inviteResult: Result<String>
    ) : RaceRepository {
        override val isBackendConfigured: Boolean = false
        private val races = MutableStateFlow<List<RaceResult>>(emptyList())
        private val plan = MutableStateFlow<List<TrainingPlanDay>>(emptyList())
        private var nextId = 1L

        override fun observeRaceHistory(): Flow<List<RaceResult>> = races
        override fun observeUserStats(): Flow<UserAggregateStats> = races.map { list ->
            val total = list.sumOf { it.distanceMeters }
            UserAggregateStats(
                totalDistanceMeters = total,
                totalWins = list.count { it.didWin == true },
                totalCalories = list.sumOf { it.caloriesBurned },
                totalRacesCompleted = list.size,
                validRacesCount = list.size,
                levelProgress = LevelCalculator.calculate(total)
            )
        }
        override fun observeTrainingPlan(): Flow<List<TrainingPlanDay>> = plan
        override suspend fun saveRaceResult(result: RaceResult, authenticatedUid: String): Long {
            val id = nextId++
            races.value = races.value + result.copy(id = id)
            return id
        }
        override suspend fun getRaceById(raceId: Long): RaceResult? = races.value.firstOrNull { it.id == raceId }
        override suspend fun toggleTrainingDay(dayNumber: Int, completed: Boolean) = Unit
        override suspend fun getLeaderboard(
            category: LeaderboardCategory,
            currentUserId: String
        ): Result<List<LeaderboardEntry>> = Result.success(emptyList())
        override suspend fun getLivePublicRaces(): Result<List<LivePublicRace>> = Result.success(emptyList())
        override suspend fun createFriendInviteCode(mode: RaceMode, durationMinutes: Int): Result<String> = inviteResult
        override suspend fun joinRaceByInviteCode(code: String): Result<String> = Result.failure(IllegalStateException("offline"))
    }

    private class FakeUserRepo(initialProfile: UserProfile) : UserRepository {
        private val _profile = MutableStateFlow(initialProfile)
        override val userProfile: Flow<UserProfile> = _profile
        override val currentUserId: String? = null
        override suspend fun restoreSession() = Unit
        override suspend fun updateProfile(
            displayName: String,
            weightKg: Float,
            dailyGoalKm: Float,
            bio: String?,
            username: String?,
            showOnlineStatus: Boolean?,
            showLastSeen: Boolean?
        ): Result<Unit> {
            _profile.value = _profile.value.copy(
                displayName = displayName,
                weightKg = weightKg,
                dailyGoalKm = dailyGoalKm,
                bio = bio,
                username = username ?: _profile.value.username,
                showOnlineStatus = showOnlineStatus ?: _profile.value.showOnlineStatus,
                showLastSeen = showLastSeen ?: _profile.value.showLastSeen
            )
            return Result.success(Unit)
        }
        override suspend fun signInWithEmail(email: String, password: String): Result<UserProfile> =
            Result.failure(IllegalStateException("offline"))
        override suspend fun registerAccount(displayName: String, email: String, password: String, weightKg: Float, dailyGoalKm: Float): Result<UserProfile> =
            Result.failure(IllegalStateException("offline"))
        override suspend fun sendPasswordReset(email: String): Result<Unit> = Result.success(Unit)
        override suspend fun confirmPasswordReset(email: String, code: String, newPassword: String): Result<Unit> = Result.success(Unit)
        override suspend fun sendEmailVerification(): Result<Unit> = Result.success(Unit)
        override suspend fun confirmEmailVerification(code: String): Result<Boolean> = Result.success(true)
        override suspend fun refreshVerificationStatus(): Result<Boolean> = Result.success(false)
        override suspend fun continueAsGuest(displayName: String, weightKg: Float) {
            _profile.value = _profile.value.copy(
                displayName = displayName,
                weightKg = weightKg,
                accountMode = AccountMode.GUEST,
                hasCompletedOnboarding = true
            )
        }
        override suspend fun signOut(): Result<Unit> = Result.success(Unit)
        override suspend fun deleteAccount(): Result<Unit> = Result.success(Unit)
        override suspend fun setOnboardingCompleted(completed: Boolean) {
            _profile.value = _profile.value.copy(hasCompletedOnboarding = completed)
        }
        override suspend fun setPreferredLocale(localeTag: String): Result<Unit> {
            _profile.value = _profile.value.copy(preferredLocale = localeTag)
            return Result.success(Unit)
        }
    }
}
