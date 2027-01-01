package com.example

import android.Manifest
import android.app.Application
import com.example.data.local.BackendAuthTokenStore
import com.example.data.local.BackendAuthTokens
import com.example.data.remote.ApiEnvelope
import com.example.data.remote.NetworkClient
import com.example.data.remote.RaceRoomDto
import com.example.data.remote.RealtimeSocketClient
import com.example.data.remote.RoomParticipantDto
import com.example.data.remote.RoomUserSummaryDto
import com.example.data.remote.ServerClock
import com.example.data.remote.WalkingTogetherApi
import com.example.data.repository.RaceRepository
import com.example.domain.model.LeaderboardCategory
import com.example.domain.model.LeaderboardEntry
import com.example.domain.model.LivePublicRace
import com.example.domain.model.RaceMode
import com.example.domain.model.RaceResult
import com.example.domain.model.TrainingPlanDay
import com.example.domain.model.UserAggregateStats
import com.example.tracking.TrackingSessionManager
import com.example.ui.viewmodel.ActiveTrackingViewModel
import com.example.ui.viewmodel.RacePortalViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.lang.reflect.Proxy
import java.util.concurrent.atomic.AtomicInteger

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class FreshInstallRegressionTest {

    private val testDispatcher = StandardTestDispatcher()

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
    }

    @After
    fun tearDown() {
        ServerClock.resetForTest()
        Dispatchers.resetMain()
    }

    private fun stubRepo(): RaceRepository = object : RaceRepository {
        override val isBackendConfigured: Boolean = false
        override fun observeRaceHistory() = emptyFlow<List<RaceResult>>()
        override fun observeUserStats() = emptyFlow<UserAggregateStats>()
        override fun observeTrainingPlan() = emptyFlow<List<TrainingPlanDay>>()
        override suspend fun saveRaceResult(result: RaceResult, authenticatedUid: String): Long = 1L
        override suspend fun getRaceById(raceId: Long): RaceResult? = null
        override suspend fun toggleTrainingDay(dayNumber: Int, completed: Boolean) = Unit
        override suspend fun getLeaderboard(category: LeaderboardCategory, currentUserId: String) =
            Result.success(emptyList<LeaderboardEntry>())
        override suspend fun getLivePublicRaces() = Result.success(emptyList<LivePublicRace>())
        override suspend fun createFriendInviteCode(mode: RaceMode, durationMinutes: Int) = Result.success("")
        override suspend fun joinRaceByInviteCode(code: String) = Result.success("")
    }

    private fun sampleRoom(
        id: String = "room_fresh_1",
        status: String = "IN_PROGRESS",
        userId: String = "u1",
        distanceMeters: Double = 420.5,
        steps: Int = 540,
        calories: Double = 24.3,
        lastSequence: Int = 7
    ): RaceRoomDto = RaceRoomDto(
        id = id,
        roomName = "Fresh Install Race",
        raceType = "sprint",
        durationMinutes = 15,
        capacity = 4,
        participantCount = 1,
        visibility = "PUBLIC",
        inviteCode = "FRSH01",
        status = status,
        startedAt = "2026-12-31T10:00:00.000Z",
        endedAt = "2026-12-31T10:15:00.000Z",
        serverTime = "2026-12-31T10:01:00.000Z",
        creator = RoomUserSummaryDto(id = userId, displayName = "Walker One"),
        participants = listOf(
            RoomParticipantDto(
                userId = userId,
                displayName = "Walker One",
                isReady = true,
                distanceMeters = distanceMeters,
                steps = steps,
                calories = calories,
                lastSequence = lastSequence
            )
        )
    )

    @Test
    fun racePortalViewModel_coldStartUnloadedTokenStore_awaitsEnsureSessionLoaded() = runTest(testDispatcher) {
        val lazyLoaded = AtomicInteger(0)
        val coldStartStore = object : BackendAuthTokenStore {
            private val flow = MutableStateFlow(false)
            private var loaded = false
            private val persisted = BackendAuthTokens(
                accessToken = "header.payload.sig",
                refreshToken = "refresh_val",
                backendUserId = "u1",
                accessTokenExpiresAtMs = System.currentTimeMillis() + 600_000L
            )
            override val hasSessionFlow: StateFlow<Boolean> = flow.asStateFlow()
            override fun hasSession(): Boolean = loaded // false before cold-start DataStore load
            override suspend fun ensureSessionLoaded(): Boolean {
                lazyLoaded.incrementAndGet()
                loaded = true
                flow.value = true
                return true
            }
            override suspend fun getTokens(): BackendAuthTokens {
                loaded = true
                flow.value = true
                return persisted
            }
            override suspend fun saveTokens(accessToken: String, refreshToken: String, backendUserId: String) = Unit
            override suspend fun clear() = Unit
        }

        val activeRoomCalls = AtomicInteger(0)
        val listRoomCalls = AtomicInteger(0)
        val inviteCalls = AtomicInteger(0)
        val fakeRoom = sampleRoom()

        val fakeApi = Proxy.newProxyInstance(
            WalkingTogetherApi::class.java.classLoader,
            arrayOf(WalkingTogetherApi::class.java)
        ) { _, method, _ ->
            when (method.name) {
                "getActiveRaceRoom" -> {
                    activeRoomCalls.incrementAndGet()
                    ApiEnvelope(data = fakeRoom)
                }
                "listRaceRooms" -> {
                    listRoomCalls.incrementAndGet()
                    ApiEnvelope(data = listOf(fakeRoom))
                }
                "listPendingRaceInvitations" -> {
                    inviteCalls.incrementAndGet()
                    ApiEnvelope(data = emptyList<Any>())
                }
                else -> null
            }
        } as WalkingTogetherApi

        val client = NetworkClient(backendTokenStore = coldStartStore).apply {
            apiOverrideForTest = fakeApi
        }
        val socketClient = RealtimeSocketClient { null }
        val portalVm = RacePortalViewModel(client, socketClient)

        assertFalse("Session is not loaded yet synchronously on cold start", client.hasBackendSession())

        portalVm.recoverActiveRoom()
        portalVm.refreshPortal()
        portalVm.refreshInvitations()
        advanceUntilIdle()

        assertTrue("Expected ensureSessionLoaded() to be awaited", lazyLoaded.get() >= 3)
        assertEquals(1, activeRoomCalls.get())
        assertEquals(1, listRoomCalls.get())
        assertEquals(1, inviteCalls.get())
        assertEquals("room_fresh_1", portalVm.uiState.value.activeRoom?.id)
    }

    @Test
    fun startMultiplayerRace_missingActivityRecognition_disablesHasStepSensorFlag() {
        val app = RuntimeEnvironment.getApplication() as Application
        shadowOf(app).grantPermissions(
            Manifest.permission.ACCESS_FINE_LOCATION,
            Manifest.permission.ACCESS_COARSE_LOCATION
        )
        shadowOf(app).denyPermissions(Manifest.permission.ACTIVITY_RECOGNITION)

        val sessionManager = TrackingSessionManager(stubRepo())
        val vm = ActiveTrackingViewModel(sessionManager)

        val started = vm.startMultiplayerRace(
            context = app,
            room = sampleRoom(),
            userWeightKg = 72f,
            currentUserId = "u1"
        )

        assertTrue(started)
        assertFalse(
            "hasStepSensor must be false when ACTIVITY_RECOGNITION is denied to prevent false stationary deadband/mismatch",
            vm.trackingState.value.hasStepSensor
        )
        // Server progress must be seeded when currentUserId is supplied
        assertEquals(420.5, vm.trackingState.value.distanceMeters, 0.01)
        assertEquals(540, vm.trackingState.value.steps)
        assertEquals(24.3, vm.trackingState.value.caloriesBurned, 0.01)
    }

    @Test
    fun startMultiplayerRace_coarseOnlyLocation_setsPreciseWarningAndPreservesOnUnusableFix() {
        val app = RuntimeEnvironment.getApplication() as Application
        shadowOf(app).grantPermissions(Manifest.permission.ACCESS_COARSE_LOCATION)
        shadowOf(app).denyPermissions(
            Manifest.permission.ACCESS_FINE_LOCATION,
            Manifest.permission.ACTIVITY_RECOGNITION
        )

        val sessionManager = TrackingSessionManager(stubRepo())
        val vm = ActiveTrackingViewModel(sessionManager)
        val room = sampleRoom(distanceMeters = 0.0, steps = 0, calories = 0.0, lastSequence = -1)

        val started = vm.startMultiplayerRace(app, room, 70f, currentUserId = "u1")
        assertTrue(started)
        assertEquals(ActiveTrackingViewModel.PRECISE_LOCATION_WARNING, vm.trackingState.value.gpsError)

        val raceStartMs = ServerClock.parseIsoUtcMillis(room.startedAt) ?: 1_800_000_000_000L
        // Unusable coarse fix (>65m) must NOT clear the precise-location warning
        sessionManager.onLocationUpdate(
            latitude = 35.6892,
            longitude = 51.3890,
            accuracyMeters = 120f,
            speedMps = 0f,
            isMock = false,
            timestampMs = raceStartMs + 5_000L
        )
        assertEquals(ActiveTrackingViewModel.PRECISE_LOCATION_WARNING, vm.trackingState.value.gpsError)

        // Usable high-accuracy fix clears the warning
        sessionManager.onLocationUpdate(
            latitude = 35.6892,
            longitude = 51.3890,
            accuracyMeters = 8f,
            speedMps = 0f,
            isMock = false,
            timestampMs = raceStartMs + 10_000L
        )
        assertNull(vm.trackingState.value.gpsError)
    }

    @Test
    fun updateStepSensorAvailability_midSession_preservesRecordedMetrics() {
        val sessionManager = TrackingSessionManager(stubRepo())
        val started = sessionManager.beginMultiplayerSession(
            roomId = "room_mid_1",
            roomName = "Mid Grant",
            durationMinutes = 15,
            weightKg = 70f,
            hasStepSensor = false,
            startedAtMs = 1_800_000_000_000L,
            endedAtMs = 1_800_000_900_000L,
            initialServerDistanceMeters = 120.0,
            initialServerSteps = 160,
            initialServerCalories = 8.4
        )
        assertTrue(started)
        assertFalse(sessionManager.state.value.hasStepSensor)

        sessionManager.updateStepSensorAvailability(true)
        assertTrue(sessionManager.state.value.hasStepSensor)
        assertEquals(120.0, sessionManager.state.value.distanceMeters, 0.001)
        assertEquals(160, sessionManager.state.value.steps)
        assertEquals(8.4, sessionManager.state.value.caloriesBurned, 0.001)
        assertNotNull(sessionManager.state.value.multiplayerRoomId)
    }
}
