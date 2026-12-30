package com.example

import com.example.data.remote.NetworkClient
import com.example.data.remote.RaceRoomDto
import com.example.data.remote.RealtimeEvent
import com.example.data.remote.RealtimeSocketClient
import com.example.data.remote.RoomParticipantDto
import com.example.data.remote.RoomUserSummaryDto
import com.example.data.repository.RaceRepository
import com.example.domain.logic.RaceStandings
import com.example.domain.model.LeaderboardCategory
import com.example.domain.model.LeaderboardEntry
import com.example.domain.model.LivePublicRace
import com.example.domain.model.RaceMode
import com.example.domain.model.RaceResult
import com.example.domain.model.TrainingPlanDay
import com.example.domain.model.UserAggregateStats
import com.example.tracking.TrackingSessionManager
import com.example.ui.navigation.AppRoutes
import com.example.ui.navigation.MultiplayerNavPolicy
import com.example.ui.viewmodel.RacePortalViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class MultiplayerNavAndRankingTest {

    private val testDispatcher = StandardTestDispatcher()

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
    }

    @After
    fun tearDown() {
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
        status: String = "IN_PROGRESS",
        p1Seq: Int = 0,
        p2Seq: Int = 0
    ): RaceRoomDto {
        val host = RoomUserSummaryDto(id = "u1", displayName = "Ali", username = "ali", level = 3)
        return RaceRoomDto(
            id = "room-nav-1",
            roomName = "River Walk",
            raceType = "sprint",
            durationMinutes = 10,
            capacity = 2,
            participantCount = 2,
            inviteCode = "RIVER1",
            visibility = "PUBLIC",
            inviteOnly = false,
            status = status,
            countdownSeconds = 5,
            creator = host,
            conversationId = "conv-nav-1",
            participants = listOf(
                RoomParticipantDto(
                    userId = "u1",
                    displayName = "Ali",
                    username = "ali",
                    role = "CREATOR",
                    isReady = true,
                    lastSequence = p1Seq
                ),
                RoomParticipantDto(
                    userId = "u2",
                    displayName = "Sara",
                    username = "sara",
                    role = "PARTICIPANT",
                    isReady = true,
                    lastSequence = p2Seq
                )
            )
        )
    }

    // ---- Bug A: Navigation Policy & Terminal Exit Tests ----

    @Test
    fun navPolicy_backFromCompletedTracking_goesToCompletedResults_neverLoops() {
        val trackingAction = MultiplayerNavPolicy.resolveTrackingBackAction(
            activeMultiplayerRoomId = "room-nav-1",
            lastCompletedMultiplayerRoomId = null,
            activeRoomStatus = "COMPLETED"
        )
        assertEquals(
            MultiplayerNavPolicy.TrackingBackAction.GoToCompletedResults("room-nav-1"),
            trackingAction
        )

        val trackingActionAfterCleared = MultiplayerNavPolicy.resolveTrackingBackAction(
            activeMultiplayerRoomId = null,
            lastCompletedMultiplayerRoomId = "room-nav-1",
            activeRoomStatus = "COMPLETED"
        )
        assertEquals(
            MultiplayerNavPolicy.TrackingBackAction.GoToCompletedResults("room-nav-1"),
            trackingActionAfterCleared
        )

        // Pressing Back inside completed RaceLobby exits to portal instead of popping to ActiveTracking
        val lobbyBack = MultiplayerNavPolicy.resolveLobbyBackAction(
            roomStatus = "COMPLETED",
            previousRoute = AppRoutes.ACTIVE_TRACKING
        )
        assertEquals(MultiplayerNavPolicy.LobbyBackAction.ExitToPortal, lobbyBack)

        val lobbyBackCancelled = MultiplayerNavPolicy.resolveLobbyBackAction(
            roomStatus = "CANCELLED",
            previousRoute = AppRoutes.RACE_PORTAL
        )
        assertEquals(MultiplayerNavPolicy.LobbyBackAction.ExitToPortal, lobbyBackCancelled)

        val lobbyBackExpired = MultiplayerNavPolicy.resolveLobbyBackAction(
            roomStatus = "EXPIRED",
            previousRoute = AppRoutes.RACE_PORTAL
        )
        assertEquals(MultiplayerNavPolicy.LobbyBackAction.ExitToPortal, lobbyBackExpired)
    }

    @Test
    fun navPolicy_activeRace_backToLobbyWithoutEnding_andBottomNavShownOnlyWhenTerminal() {
        val activeBack = MultiplayerNavPolicy.resolveTrackingBackAction(
            activeMultiplayerRoomId = "room-nav-1",
            lastCompletedMultiplayerRoomId = null,
            activeRoomStatus = "IN_PROGRESS"
        )
        assertEquals(MultiplayerNavPolicy.TrackingBackAction.GoToLobby("room-nav-1"), activeBack)

        val soloBack = MultiplayerNavPolicy.resolveTrackingBackAction(
            activeMultiplayerRoomId = null,
            lastCompletedMultiplayerRoomId = null,
            activeRoomStatus = null
        )
        assertEquals(MultiplayerNavPolicy.TrackingBackAction.GoHome, soloBack)

        // Bottom nav MUST be hidden while race is active or waiting inside lobby
        assertFalse(MultiplayerNavPolicy.shouldShowBottomNavigation("${AppRoutes.RACE_LOBBY}/room-1", "IN_PROGRESS"))
        assertFalse(MultiplayerNavPolicy.shouldShowBottomNavigation("${AppRoutes.RACE_LOBBY}/room-1", "READY"))
        assertFalse(MultiplayerNavPolicy.shouldShowBottomNavigation(AppRoutes.ACTIVE_TRACKING, "COMPLETED"))

        // Bottom nav MUST be visible on terminal RaceLobby so Chat, Friends, Home are immediately reachable
        assertTrue(MultiplayerNavPolicy.shouldShowBottomNavigation("${AppRoutes.RACE_LOBBY}/room-1", "COMPLETED"))
        assertTrue(MultiplayerNavPolicy.shouldShowBottomNavigation("${AppRoutes.RACE_LOBBY}/room-1", "CANCELLED"))
        assertTrue(MultiplayerNavPolicy.shouldShowBottomNavigation("${AppRoutes.RACE_LOBBY}/room-1", "EXPIRED"))

        // Auto-entry MUST never fire for terminal rooms
        assertFalse(MultiplayerNavPolicy.shouldAutoEnterTracking("COMPLETED", true, AppRoutes.HOME))
        assertFalse(MultiplayerNavPolicy.shouldAutoEnterTracking("CANCELLED", true, AppRoutes.RACE_PORTAL))
        assertFalse(MultiplayerNavPolicy.shouldAutoEnterTracking("EXPIRED", true, "${AppRoutes.RACE_LOBBY}/room-1"))
        assertTrue(MultiplayerNavPolicy.shouldAutoEnterTracking("IN_PROGRESS", true, AppRoutes.HOME))
        assertFalse(MultiplayerNavPolicy.shouldAutoEnterTracking("IN_PROGRESS", true, AppRoutes.ACTIVE_TRACKING))
    }

    @Test
    fun markMultiplayerCompleted_clearsActiveIdsAndRecordsLastCompleted() {
        val manager = TrackingSessionManager(stubRepo())
        manager.beginMultiplayerSession(
            roomId = "room-end-1",
            roomName = "Finish Test",
            durationMinutes = 10,
            weightKg = 70f,
            hasStepSensor = true
        )
        assertEquals("room-end-1", manager.state.value.multiplayerRoomId)
        manager.markMultiplayerCompleted("room-end-1")

        assertNull(manager.state.value.multiplayerRoomId)
        assertFalse(manager.state.value.multiplayerTimerExpired)
        assertEquals("room-end-1", manager.state.value.lastCompletedMultiplayerRoomId)
        assertTrue(manager.drainNewTelemetrySamples(50).isEmpty())
    }

    @Test
    fun raceFinishedEvent_immediatelySetsCompletedAndClearsAutoEnter() = runTest {
        val socketClient = RealtimeSocketClient()
        val vm = RacePortalViewModel(NetworkClient(), socketClient)

        vm.setActiveRoomForTest(sampleRoom("IN_PROGRESS"))
        advanceUntilIdle()
        vm.consumeAutoEnterRoom()

        socketClient.emitEventForTest(
            RealtimeEvent.RaceRoomChanged(
                eventName = "race:finished",
                roomId = "room-nav-1",
                status = "COMPLETED",
                winnerId = "u2"
            )
        )
        advanceUntilIdle()

        assertEquals("COMPLETED", vm.uiState.value.activeRoom?.status)
        assertEquals("u2", vm.uiState.value.activeRoom?.winnerId)
        assertNull(vm.uiState.value.autoEnterRoomId)
    }

    @Test
    fun participantUpdatedEvent_ignoresStaleLowerSequenceUpdates() = runTest {
        val socketClient = RealtimeSocketClient()
        val vm = RacePortalViewModel(NetworkClient(), socketClient)

        vm.setActiveRoomForTest(sampleRoom("IN_PROGRESS", p2Seq = 5))
        advanceUntilIdle()

        // Newer seq = 8 updates Sara's distance
        socketClient.emitEventForTest(
            RealtimeEvent.RaceRoomChanged(
                eventName = "race:participant:updated",
                roomId = "room-nav-1",
                userId = "u2",
                lastSequence = 8,
                distanceMeters = 520.0,
                steps = 700
            )
        )
        advanceUntilIdle()

        // Stale delayed packet seq = 6 MUST NOT overwrite seq = 8
        socketClient.emitEventForTest(
            RealtimeEvent.RaceRoomChanged(
                eventName = "race:participant:updated",
                roomId = "room-nav-1",
                userId = "u2",
                lastSequence = 6,
                distanceMeters = 310.0,
                steps = 410
            )
        )
        advanceUntilIdle()

        val p2 = vm.uiState.value.activeRoom?.participants?.first { it.userId == "u2" }
        assertEquals(8, p2?.lastSequence)
        assertEquals(520.0, p2?.distanceMeters ?: 0.0, 0.01)
        assertEquals(700, p2?.steps)
    }

    // ---- Bug B: Ranking & Telemetry Queue Regression Tests ----

    @Test
    fun raceStandings_ordersByAuthoritativeDistance_stepsCannotOverrideDistance() {
        val pA = RoomParticipantDto(
            userId = "uA",
            displayName = "Runner A",
            username = "a",
            distanceMeters = 850.0,
            steps = 980
        )
        val pB = RoomParticipantDto(
            userId = "uB",
            displayName = "Runner B",
            username = "b",
            distanceMeters = 620.0,
            steps = 1400 // More steps, LESS distance -> must still rank #2!
        )

        // From Phone A's perspective
        val viewA = RaceStandings.rankParticipants(listOf(pB, pA), "uA", selfServerAcceptedMeters = 850.0)
        // From Phone B's perspective
        val viewB = RaceStandings.rankParticipants(listOf(pA, pB), "uB", selfServerAcceptedMeters = 620.0)

        assertEquals(listOf("uA", "uB"), viewA.map { it.participant.userId })
        assertEquals(listOf(1, 2), viewA.map { it.rank })
        assertEquals(viewA.map { it.participant.userId }, viewB.map { it.participant.userId })
        assertEquals(viewA.map { it.rank }, viewB.map { it.rank })

        // Reverse: when B walks further than A, B is ranked #1 identically on both phones
        val pBLead = pB.copy(distanceMeters = 1025.0)
        val viewARev = RaceStandings.rankParticipants(listOf(pA, pBLead), "uA", selfServerAcceptedMeters = 850.0)
        val viewBRev = RaceStandings.rankParticipants(listOf(pBLead, pA), "uB", selfServerAcceptedMeters = 1025.0)
        assertEquals(listOf("uB", "uA"), viewARev.map { it.participant.userId })
        assertEquals(listOf("uB", "uA"), viewBRev.map { it.participant.userId })
    }

    @Test
    fun raceStandings_tieBreakerUsesStepsThenUserId_andDemotesUnderReviewAndDq() {
        val tiedLowSteps = RoomParticipantDto(userId = "u1", displayName = "One", username = "u1", distanceMeters = 500.0, steps = 600)
        val tiedHighSteps = RoomParticipantDto(userId = "u2", displayName = "Two", username = "u2", distanceMeters = 500.005, steps = 650)
        val underReview = RoomParticipantDto(userId = "u3", displayName = "Three", username = "u3", distanceMeters = 999.0, riskLevel = "UNDER_REVIEW")
        val dq = RoomParticipantDto(userId = "u4", displayName = "Four", username = "u4", distanceMeters = 1500.0, disqualified = true, riskLevel = "DISQUALIFIED")

        val ranked = RaceStandings.rankParticipants(listOf(dq, underReview, tiedLowSteps, tiedHighSteps), "u1", null)
        assertEquals(listOf("u2", "u1", "u3", "u4"), ranked.map { it.participant.userId })
        assertEquals(listOf(1, 2, null, null), ranked.map { it.rank })
    }

    @Test
    fun telemetryQueue_preservesPerFixStepsAndClientSampleIdsBeyondRouteRingBufferCap() {
        val manager = TrackingSessionManager(stubRepo())
        manager.beginMultiplayerSession(
            roomId = "room-long",
            roomName = "Endurance",
            durationMinutes = 60,
            weightKg = 70f,
            hasStepSensor = true
        )

        val baseTime = 1_760_000_000_000L
        var lat = 35.6892
        // Feed 1600 fixes (exceeds 1500-point Canvas ring buffer cap)
        for (i in 0 until 1600) {
            if (i > 0 && i % 2 == 0) {
                manager.onStepsIncremented(4)
            }
            lat += 0.00003 // ~3.3m north each fix
            manager.onLocationUpdate(
                latitude = lat,
                longitude = 51.3890,
                accuracyMeters = 6f,
                speedMps = 1.4f,
                isMock = false,
                timestampMs = baseTime + i * 2000L
            )
            // Periodically drain like ActiveTrackingViewModel does every ~3s
            if ((i + 1) % 50 == 0) {
                val batch = manager.drainNewTelemetrySamples(60)
                assertTrue("Expected queued samples past ring buffer cap at fix $i", batch.isNotEmpty())
                // Confirm permanent unique sample IDs and non-zero step progression inside batch
                val ids = batch.map { it.clientSampleId }.toSet()
                assertEquals(batch.size, ids.size)
                assertNotEquals(batch.first().stepsAtCapture, batch.last().stepsAtCapture)
            }
        }
        assertTrue(manager.state.value.routePoints.size <= 1500)
    }
}
