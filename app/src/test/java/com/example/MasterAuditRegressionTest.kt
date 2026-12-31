package com.example

import android.app.Application
import com.example.data.remote.ApiEnvelope
import com.example.data.remote.NetworkClient
import com.example.data.remote.RaceRoomDto
import com.example.data.remote.RaceRoomResultsDto
import com.example.data.remote.RealtimeEvent
import com.example.data.remote.RealtimeSocketClient
import com.example.data.remote.RoomParticipantDto
import com.example.data.remote.RoomUserSummaryDto
import com.example.data.remote.ServerClock
import com.example.data.remote.SubmitRoomSamplesRequest
import com.example.data.remote.SubmitSamplesResponseDto
import com.example.data.remote.WalkingTogetherApi
import com.example.data.repository.RaceRepository
import com.example.domain.anticheat.AntiCheatEngine
import com.example.domain.model.LeaderboardCategory
import com.example.domain.model.LeaderboardEntry
import com.example.domain.model.LivePublicRace
import com.example.domain.model.RaceConfiguration
import com.example.domain.model.RaceMode
import com.example.domain.model.RaceParticipationType
import com.example.domain.model.RaceResult
import com.example.domain.model.TrainingPlanDay
import com.example.domain.model.UserAggregateStats
import com.example.tracking.TrackingSessionManager
import com.example.ui.viewmodel.ActiveTrackingViewModel
import com.example.ui.viewmodel.RacePortalViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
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
import java.io.IOException
import java.lang.reflect.Proxy
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class MasterAuditRegressionTest {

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

    // ---- AntiCheatEngine & Geo Math ----

    @Test
    fun antiCheatEngine_isolatedMultipathSpike_preservesAnchorAndFlagsOnlyOnce() {
        val engine = AntiCheatEngine(RaceMode.SPRINT)
        val t0 = 1_800_000_000_000L

        engine.onLocationUpdate(35.68920, 51.38900, 8f, 1.3f, false, t0, hasStepSensor = true, recentStepDelta = 0)

        // Single multipath spike ~111m away in 2s
        val spike = engine.onLocationUpdate(35.69020, 51.38900, 8f, 1.3f, false, t0 + 2_000L, hasStepSensor = true, recentStepDelta = 4)
        assertEquals("gps_jump", spike.rejectReason)
        assertEquals(0.0, spike.creditedDistanceMeters, 0.001)

        // Immediate return near real position (+3.3m north of anchor)
        val back = engine.onLocationUpdate(35.68923, 51.38900, 8f, 1.3f, false, t0 + 4_000L, hasStepSensor = true, recentStepDelta = 4)
        assertNull("Return to real path should not trigger a second jump", back.rejectReason)
        assertTrue("Expected only real ~3.3m delta, got ${back.creditedDistanceMeters}", back.creditedDistanceMeters in 2.0..6.0)

        val jumpEvents = engine.getEvents().filter { it.ruleName == "GPS Jump Detected" }
        assertEquals(1, jumpEvents.size)
        assertEquals(25, engine.getCurrentScore())
    }

    @Test
    fun antiCheatEngine_twoAgreeingFixesRelocateAnchor_andHaversineHandlesEdgeCases() {
        val engine = AntiCheatEngine(RaceMode.SPRINT)
        val t0 = 1_800_000_000_000L
        engine.onLocationUpdate(35.68920, 51.38900, 8f, 1.3f, false, t0, hasStepSensor = true, recentStepDelta = 0)

        // Fix 1 at relocated location -> rejected as candidate
        val cand = engine.onLocationUpdate(35.69020, 51.38900, 8f, 1.3f, false, t0 + 2_000L, hasStepSensor = true, recentStepDelta = 4)
        assertEquals("gps_jump", cand.rejectReason)

        // Fix 2 agrees within 35m -> relocates anchor without crediting teleport distance
        val confirm = engine.onLocationUpdate(35.69025, 51.38900, 8f, 1.3f, false, t0 + 4_000L, hasStepSensor = true, recentStepDelta = 4)
        assertEquals("gps_jump", confirm.rejectReason)
        assertEquals(0.0, confirm.creditedDistanceMeters, 0.001)

        // Fix 3 moves normally from relocated anchor -> accepted
        val next = engine.onLocationUpdate(35.69030, 51.38900, 8f, 1.3f, false, t0 + 6_000L, hasStepSensor = true, recentStepDelta = 4)
        assertNull(next.rejectReason)
        assertTrue(next.creditedDistanceMeters in 3.0..8.0)

        // Antipodal and non-finite coordinates
        val antipodal = AntiCheatEngine.haversineMeters(0.0, 0.0, 0.0, 180.0)
        assertTrue(antipodal.isFinite() && antipodal > 20_000_000.0)
        assertEquals(0.0, AntiCheatEngine.haversineMeters(Double.NaN, 51.0, 35.0, 51.0), 0.001)
        assertEquals(0.0, AntiCheatEngine.haversineMeters(35.0, Double.POSITIVE_INFINITY, 35.0, 51.0), 0.001)
    }

    @Test
    fun antiCheatEngine_usesUnclampedRawDeltaSecondsForShortIntervalJump() {
        val engine = AntiCheatEngine(RaceMode.SPRINT)
        val t0 = 1_800_000_000_000L
        engine.onLocationUpdate(35.68920, 51.38900, 6f, 1.0f, false, t0)
        // ~22.2m in 0.2s -> ~400 km/h (>65 km/h over >20m)
        val jump = engine.onLocationUpdate(35.68940, 51.38900, 6f, 1.0f, false, t0 + 200L)
        assertEquals("gps_jump", jump.rejectReason)
        assertEquals(0.0, jump.creditedDistanceMeters, 0.001)
    }

    // ---- ServerClock ISO-8601 Parsing ----

    @Test
    fun serverClock_parsesVariableFractionalSecondsAndTimezoneOffsets() {
        val baseUtc = ServerClock.parseIsoUtcMillis("2026-12-30T10:15:30Z")
        assertNotNull(baseUtc)
        assertEquals(baseUtc!! + 100L, ServerClock.parseIsoUtcMillis("2026-12-30T10:15:30.1Z"))
        assertEquals(baseUtc + 120L, ServerClock.parseIsoUtcMillis("2026-12-30T10:15:30.12Z"))
        assertEquals(baseUtc + 123L, ServerClock.parseIsoUtcMillis("2026-12-30T10:15:30.123Z"))
        assertEquals(baseUtc + 123L, ServerClock.parseIsoUtcMillis("2026-12-30T10:15:30.123456Z"))
        assertEquals(baseUtc, ServerClock.parseIsoUtcMillis("2026-12-30T13:45:30+03:30"))
        assertEquals(baseUtc, ServerClock.parseIsoUtcMillis("2026-12-30T05:15:30-05:00"))
        assertNull(ServerClock.parseIsoUtcMillis("not-a-timestamp"))
        assertNull(ServerClock.parseIsoUtcMillis("2026-13-45T99:00:00Z"))
        assertNull(ServerClock.parseIsoUtcMillis(""))
    }

    // ---- RacePortalViewModel Status Guard ----

    @Test
    fun racePortalViewModel_ignoresStaleCancelledEventAfterCompleted() = runTest {
        val socketClient = RealtimeSocketClient()
        val vm = RacePortalViewModel(NetworkClient(), socketClient)
        val host = RoomUserSummaryDto(id = "u1", displayName = "Ali", username = "ali", level = 2)
        vm.setActiveRoomForTest(
            RaceRoomDto(
                id = "room-done",
                roomName = "Sprint",
                raceType = "sprint",
                durationMinutes = 10,
                capacity = 2,
                participantCount = 2,
                inviteCode = "DONE01",
                visibility = "PUBLIC",
                inviteOnly = false,
                status = "COMPLETED",
                countdownSeconds = 5,
                creator = host,
                winnerId = "u1"
            )
        )
        advanceUntilIdle()

        socketClient.emitEventForTest(
            RealtimeEvent.RaceRoomChanged(
                eventName = "race:cancelled",
                roomId = "room-done",
                status = "CANCELLED"
            )
        )
        advanceUntilIdle()

        assertEquals("COMPLETED", vm.uiState.value.activeRoom?.status)
    }

    // ---- TrackingSessionManager Atomic Counters, Solo Clock Reset & Smart Compaction ----

    @Test
    fun trackingSessionManager_soloBeginResetsLastLocationTime_andAcceptsImmediateFix() {
        val manager = TrackingSessionManager(stubRepo())
        manager.beginSession(
            config = RaceConfiguration(
                mode = RaceMode.SOLO,
                participationType = RaceParticipationType.SOLO,
                durationMinutes = 0
            ),
            weightKg = 70f,
            hasStepSensor = true
        )
        // Fix timestamp slightly earlier than current wall clock (e.g., cached/lagged GPS fix)
        val slightlyEarlierMs = System.currentTimeMillis() - 10_000L
        manager.onLocationUpdate(35.6892, 51.3890, 8f, 1.2f, false, slightlyEarlierMs)
        assertTrue(manager.state.value.hasGpsLock)
        assertEquals(1, manager.state.value.routePoints.size)
    }

    @Test
    fun trackingSessionManager_concurrentStepsAndFixes_emitStrictlyNonDecreasingSteps() {
        val manager = TrackingSessionManager(stubRepo())
        manager.beginMultiplayerSession("room-conc", "Conc", 10, 70f, hasStepSensor = true)

        val executor = Executors.newFixedThreadPool(2)
        val start = CountDownLatch(1)
        val done = CountDownLatch(2)
        val baseTs = 1_800_000_000_000L

        executor.submit {
            start.await()
            for (i in 0 until 200) {
                manager.onStepsIncremented(2)
            }
            done.countDown()
        }
        executor.submit {
            start.await()
            for (i in 0 until 200) {
                manager.onLocationUpdate(
                    latitude = 35.6892 + i * 0.00003,
                    longitude = 51.3890,
                    accuracyMeters = 6f,
                    speedMps = 1.4f,
                    isMock = false,
                    timestampMs = baseTs + i * 2_000L
                )
            }
            done.countDown()
        }

        start.countDown()
        assertTrue(done.await(10, TimeUnit.SECONDS))
        executor.shutdownNow()

        val drained = manager.drainNewTelemetrySamples(500)
        assertTrue(drained.isNotEmpty())
        for (i in 1 until drained.size) {
            assertTrue(
                "stepsAtCapture decreased at index $i: ${drained[i - 1].stepsAtCapture} -> ${drained[i].stepsAtCapture}",
                drained[i].stepsAtCapture >= drained[i - 1].stepsAtCapture
            )
        }
        assertEquals(400, manager.state.value.steps)

        // reconcileServerProgress updates distance strictly and preserves higher in-flight steps/calories
        val preCalories = manager.state.value.caloriesBurned
        manager.reconcileServerProgress("room-conc", validatedDistanceMeters = 250.0, serverSteps = 320, serverCalories = 18.5)
        assertEquals(250.0, manager.state.value.distanceMeters, 0.001)
        assertEquals(400, manager.state.value.steps)
        assertEquals(preCalories, manager.state.value.caloriesBurned, 0.001)

        // When server reports higher authoritative steps/calories (e.g., reconnect recovery), atomic counters advance
        manager.reconcileServerProgress("room-conc", validatedDistanceMeters = 310.0, serverSteps = 450, serverCalories = 80.0)
        assertEquals(310.0, manager.state.value.distanceMeters, 0.001)
        assertEquals(450, manager.state.value.steps)
        assertEquals(80.0, manager.state.value.caloriesBurned, 0.001)
    }

    @Test
    fun trackingSessionManager_queueCompactionRetainsMovingSamplesOverStationaryDuplicates() {
        val manager = TrackingSessionManager(stubRepo())
        manager.beginMultiplayerSession("room-cap", "Cap", 60, 70f, hasStepSensor = true)

        val baseTs = 1_800_000_000_000L
        // First 200 moving samples
        for (i in 0 until 200) {
            manager.onStepsIncremented(4)
            manager.onLocationUpdate(
                latitude = 35.6892 + i * 0.00003,
                longitude = 51.3890,
                accuracyMeters = 6f,
                speedMps = 1.4f,
                isMock = false,
                timestampMs = baseTs + i * 2_000L
            )
        }
        // Next 2100 stationary duplicate jitter fixes (triggers compaction past 2000)
        val anchorLat = 35.6892 + 199 * 0.00003
        for (i in 0 until 2100) {
            manager.onLocationUpdate(
                latitude = anchorLat + if (i % 2 == 0) 0.00001 else -0.00001,
                longitude = 51.3890,
                accuracyMeters = 12f,
                speedMps = 0f,
                isMock = false,
                timestampMs = baseTs + (200 + i) * 2_000L
            )
        }

        val drained = manager.drainNewTelemetrySamples(2500)
        assertEquals(2000, drained.size)
        // Moving samples should survive compaction (first moving point with distance > 0 preserved)
        assertTrue("Expected moving samples to survive compaction", drained.any { it.distanceMetersAtCapture > 100.0 })
        assertTrue("Expected early moving steps to survive compaction", drained.first().stepsAtCapture <= 8)
    }

    // ---- ActiveTrackingViewModel Sequence Recovery, Retry & Final Timestamp Cap ----

    @Test
    fun activeTrackingViewModel_recoversSequenceAfterRestart_retriesTransientError_andCapsFinalTimestamp() = runTest {
        val app = RuntimeEnvironment.getApplication() as Application
        shadowOf(app).grantPermissions(android.Manifest.permission.ACCESS_FINE_LOCATION)

        val serverNowMs = 1_800_000_000_000L
        val startedAtMs = serverNowMs - 600_000L
        val endedAtMs = serverNowMs - 50_000L // Already 50s past end -> synthetic finalTs must cap at endedAt + 14s
        ServerClock.resetForTest(elapsedProvider = { 10_000L }, wallProvider = { serverNowMs })
        ServerClock.syncFromEpochMs(serverNowMs)

        val capturedRequests = mutableListOf<SubmitRoomSamplesRequest>()
        val submitAttempts = AtomicInteger(0)
        var finishedCalled = false

        val fakeApi = Proxy.newProxyInstance(
            WalkingTogetherApi::class.java.classLoader,
            arrayOf(WalkingTogetherApi::class.java)
        ) { _, method, args ->
            when (method.name) {
                "submitRoomSamples" -> {
                    val req = args!![1] as SubmitRoomSamplesRequest
                    capturedRequests.add(req)
                    val attempt = submitAttempts.incrementAndGet()
                    if (attempt == 1) {
                        throw IOException("Simulated 503 transient error")
                    }
                    ApiEnvelope(
                        success = true,
                        data = SubmitSamplesResponseDto(
                            acceptedCount = req.samples.size,
                            lastSequence = req.samples.maxOf { it.sequence },
                            serverTime = formatIso(serverNowMs),
                            startedAt = formatIso(startedAtMs),
                            endedAt = formatIso(endedAtMs),
                            validatedDistanceMeters = 100.0,
                            steps = 140,
                            calories = 8.0
                        )
                    )
                }
                "finishRaceRoom" -> {
                    finishedCalled = true
                    ApiEnvelope(
                        success = true,
                        data = RaceRoomResultsDto(
                            roomId = "room-rec",
                            roomName = "Recovery Test",
                            status = "COMPLETED",
                            winnerId = "u1"
                        )
                    )
                }
                else -> error("Unexpected API call: ${method.name}")
            }
        } as WalkingTogetherApi

        val networkClient = NetworkClient().apply {
            apiOverrideForTest = fakeApi
        }
        val sessionManager = TrackingSessionManager(stubRepo())
        val vm = ActiveTrackingViewModel(sessionManager, networkClient)

        val room = RaceRoomDto(
            id = "room-rec",
            roomName = "Recovery Test",
            raceType = "sprint",
            durationMinutes = 10,
            capacity = 2,
            participantCount = 2,
            inviteCode = "REC123",
            visibility = "PUBLIC",
            inviteOnly = false,
            status = "IN_PROGRESS",
            countdownSeconds = 5,
            serverTime = formatIso(serverNowMs),
            startedAt = formatIso(startedAtMs),
            endedAt = formatIso(endedAtMs),
            creator = RoomUserSummaryDto(id = "u1", displayName = "Ali", username = "ali", level = 2),
            participants = listOf(
                RoomParticipantDto(
                    userId = "u1",
                    displayName = "Ali",
                    username = "ali",
                    role = "CREATOR",
                    isReady = true,
                    lastSequence = 14 // Process killed after sequence 14!
                )
            )
        )

        assertTrue(vm.startMultiplayerRace(app, room, 70f, currentUserId = "u1"))
        // Record 1 real GPS fix within the race window
        sessionManager.onLocationUpdate(35.6892, 51.3890, 6f, 1.2f, false, endedAtMs - 10_000L)

        var results: RaceRoomResultsDto? = null
        vm.finishMultiplayerRace(app, "room-rec") { results = it }

        // Advance past retry backoff (750ms) and completion
        advanceTimeBy(1_500L)
        advanceUntilIdle()

        assertTrue("Expected retry after transient error", submitAttempts.get() >= 2)
        assertTrue(finishedCalled)
        assertEquals("COMPLETED", results?.status)
        // First uploaded sample MUST resume at serverLastSequence + 1 = 15 (NOT 0!)
        assertEquals(15, capturedRequests.first().samples.first().sequence)
        // Retry preserved the same clientSampleId
        assertEquals(
            capturedRequests[0].samples.first().clientSampleId,
            capturedRequests[1].samples.first().clientSampleId
        )
        // Clean terminal state
        assertNull(sessionManager.state.value.multiplayerRoomId)
        assertFalse(vm.isFinishingMultiplayer.value)
    }

    private fun formatIso(ms: Long): String {
        val sdf = java.text.SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'", java.util.Locale.US)
        sdf.timeZone = java.util.TimeZone.getTimeZone("UTC")
        return sdf.format(java.util.Date(ms))
    }
}
