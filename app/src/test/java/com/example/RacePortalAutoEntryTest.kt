package com.example

import com.example.data.remote.NetworkClient
import com.example.data.remote.RaceRoomDto
import com.example.data.remote.RealtimeEvent
import com.example.data.remote.RealtimeSocketClient
import com.example.data.remote.RoomParticipantDto
import com.example.data.remote.RoomUserSummaryDto
import com.example.ui.viewmodel.RacePortalViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class RacePortalAutoEntryTest {

    private val testDispatcher = StandardTestDispatcher()

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    private fun sampleRoom(status: String = "READY"): RaceRoomDto {
        val host = RoomUserSummaryDto(id = "u1", displayName = "Ali", username = "ali", level = 3)
        return RaceRoomDto(
            id = "room-42",
            roomName = "Park Sprint",
            raceType = "sprint",
            durationMinutes = 10,
            capacity = 2,
            participantCount = 2,
            inviteCode = "RACE42",
            visibility = "PUBLIC",
            inviteOnly = false,
            status = status,
            countdownSeconds = 5,
            creator = host,
            conversationId = "conv-42",
            participants = listOf(
                RoomParticipantDto(
                    userId = "u1",
                    displayName = "Ali",
                    username = "ali",
                    role = "CREATOR",
                    isReady = true
                ),
                RoomParticipantDto(
                    userId = "u2",
                    displayName = "Sara",
                    username = "sara",
                    role = "PARTICIPANT",
                    isReady = true
                )
            )
        )
    }

    @Test
    fun countdownAndStartedEvents_triggerAutoEnter_andDeduplicatePerPhase() = runTest {
        val socketClient = RealtimeSocketClient()
        val vm = RacePortalViewModel(NetworkClient(), socketClient)

        vm.setActiveRoomForTest(sampleRoom("READY"))
        advanceUntilIdle()
        assertNull(vm.uiState.value.autoEnterRoomId)

        // Simulate backend broadcasting race:countdown to non-host participant
        socketClient.emitEventForTest(
            RealtimeEvent.RaceRoomChanged(
                eventName = "race:countdown",
                roomId = "room-42",
                status = "COUNTDOWN",
                countdownSeconds = 5,
                countdownStartedAt = "2026-12-28T10:00:00.000Z"
            )
        )
        advanceUntilIdle()
        assertEquals("room-42", vm.uiState.value.autoEnterRoomId)
        assertEquals("COUNTDOWN", vm.uiState.value.activeRoom?.status)

        // Consume navigation trigger
        vm.consumeAutoEnterRoom()
        assertNull(vm.uiState.value.autoEnterRoomId)

        // Duplicate COUNTDOWN event should NOT re-trigger navigation
        socketClient.emitEventForTest(
            RealtimeEvent.RaceRoomChanged(
                eventName = "race:countdown",
                roomId = "room-42",
                status = "COUNTDOWN",
                countdownSeconds = 5
            )
        )
        advanceUntilIdle()
        assertNull(vm.uiState.value.autoEnterRoomId)

        // Transition to IN_PROGRESS triggers auto-enter for the new phase
        socketClient.emitEventForTest(
            RealtimeEvent.RaceRoomChanged(
                eventName = "race:started",
                roomId = "room-42",
                status = "IN_PROGRESS",
                startedAt = "2026-12-28T10:00:05.000Z"
            )
        )
        advanceUntilIdle()
        assertEquals("room-42", vm.uiState.value.autoEnterRoomId)
        assertEquals("IN_PROGRESS", vm.uiState.value.activeRoom?.status)
    }

    @Test
    fun participantUpdatedEvent_mergesLiveDistanceAndAntiCheatFlags() = runTest {
        val socketClient = RealtimeSocketClient()
        val vm = RacePortalViewModel(NetworkClient(), socketClient)

        vm.setActiveRoomForTest(sampleRoom("IN_PROGRESS"))
        advanceUntilIdle()

        socketClient.emitEventForTest(
            RealtimeEvent.RaceRoomChanged(
                eventName = "race:participant:updated",
                roomId = "room-42",
                userId = "u2",
                distanceMeters = 1420.5,
                steps = 1850,
                calories = 94.0,
                avgSpeedKmh = 9.8,
                riskLevel = "SUSPICIOUS",
                disqualified = false
            )
        )
        advanceUntilIdle()

        val updated = vm.uiState.value.activeRoom?.participants?.firstOrNull { it.userId == "u2" }
        assertEquals(1420.5, updated?.distanceMeters ?: 0.0, 0.01)
        assertEquals(1850, updated?.steps)
        assertEquals(9.8, updated?.avgSpeedKmh ?: 0.0, 0.01)
        assertEquals("SUSPICIOUS", updated?.riskLevel)
    }

    @Test
    fun backwardStatusEvent_isIgnored_andImmutableTimestampsPreserved() = runTest {
        val socketClient = RealtimeSocketClient()
        val vm = RacePortalViewModel(NetworkClient(), socketClient)

        vm.setActiveRoomForTest(
            sampleRoom("IN_PROGRESS").copy(
                countdownStartedAt = "2026-12-28T10:00:00.000Z",
                startedAt = "2026-12-28T10:00:05.000Z",
                endedAt = "2026-12-28T10:10:05.000Z"
            )
        )
        advanceUntilIdle()

        // Stale delayed countdown event must NOT regress IN_PROGRESS back to COUNTDOWN
        vm.setActiveRoomForTest(sampleRoom("COUNTDOWN").copy(countdownStartedAt = "2026-12-28T10:01:00.000Z"))
        advanceUntilIdle()

        assertEquals("IN_PROGRESS", vm.uiState.value.activeRoom?.status)
        assertEquals("2026-12-28T10:00:05.000Z", vm.uiState.value.activeRoom?.startedAt)
        assertEquals("2026-12-28T10:10:05.000Z", vm.uiState.value.activeRoom?.endedAt)
    }

    @Test
    fun reconcileServerProgress_correctsLocalDisplayedDriftToServerAcceptedDistance() {
        val repo = object : com.example.data.repository.RaceRepository {
            override val isBackendConfigured: Boolean = false
            override fun observeRaceHistory() = kotlinx.coroutines.flow.emptyFlow<List<com.example.domain.model.RaceResult>>()
            override fun observeUserStats() = kotlinx.coroutines.flow.emptyFlow<com.example.domain.model.UserAggregateStats>()
            override fun observeTrainingPlan() = kotlinx.coroutines.flow.emptyFlow<List<com.example.domain.model.TrainingPlanDay>>()
            override suspend fun saveRaceResult(result: com.example.domain.model.RaceResult, authenticatedUid: String): Long = 1L
            override suspend fun getRaceById(raceId: Long): com.example.domain.model.RaceResult? = null
            override suspend fun toggleTrainingDay(dayNumber: Int, completed: Boolean) = Unit
            override suspend fun getLeaderboard(category: com.example.domain.model.LeaderboardCategory, currentUserId: String) = Result.success(emptyList<com.example.domain.model.LeaderboardEntry>())
            override suspend fun getLivePublicRaces() = Result.success(emptyList<com.example.domain.model.LivePublicRace>())
            override suspend fun createFriendInviteCode(mode: com.example.domain.model.RaceMode, durationMinutes: Int) = Result.success("")
            override suspend fun joinRaceByInviteCode(code: String) = Result.success("")
        }
        val manager = com.example.tracking.TrackingSessionManager(repo)
        manager.beginMultiplayerSession(
            roomId = "room-99",
            roomName = "Sync Test",
            durationMinutes = 15,
            weightKg = 70f,
            hasStepSensor = true
        )
        manager.reconcileServerProgress("room-99", validatedDistanceMeters = 12.4, serverSteps = 18, serverCalories = 1.2)
        assertEquals(12.4, manager.state.value.distanceMeters, 0.001)
        assertEquals(12.4, manager.state.value.serverAcceptedDistanceMeters ?: -1.0, 0.001)
        assertEquals(18, manager.state.value.steps)
    }
}
