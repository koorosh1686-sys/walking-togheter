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
}
