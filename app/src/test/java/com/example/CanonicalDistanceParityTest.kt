package com.example

import com.example.data.remote.RoomParticipantDto
import com.example.data.repository.RaceRepository
import com.example.domain.logic.RaceStandings
import com.example.domain.model.LeaderboardCategory
import com.example.domain.model.LeaderboardEntry
import com.example.domain.model.LivePublicRace
import com.example.domain.model.RaceConfiguration
import com.example.domain.model.RaceMode
import com.example.domain.model.RaceParticipationType
import com.example.domain.model.RaceResult
import com.example.domain.model.TrainingPlanDay
import com.example.domain.model.UserAggregateStats
import com.example.domain.tracking.CanonicalDistanceTracker
import com.example.tracking.TrackingSessionManager
import kotlinx.coroutines.flow.emptyFlow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/**
 * Comprehensive parity and regression suite verifying that Solo Run and Multiplayer
 * share the single canonical distance & stationary-noise algorithm across Scenarios A–H.
 */
class CanonicalDistanceParityTest {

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

    private data class FixStep(
        val offsetMs: Long,
        val lat: Double,
        val lon: Double,
        val accuracy: Float,
        val speedMps: Float,
        val stepDelta: Int = 0,
        val isMock: Boolean = false
    )

    private fun feedFixture(manager: TrackingSessionManager, baseTs: Long, fixture: List<FixStep>) {
        for (step in fixture) {
            if (step.stepDelta > 0) {
                manager.onStepsIncremented(step.stepDelta)
            }
            manager.onLocationUpdate(
                latitude = step.lat,
                longitude = step.lon,
                accuracyMeters = step.accuracy,
                speedMps = step.speedMps,
                isMock = step.isMock,
                timestampMs = baseTs + step.offsetMs
            )
        }
    }

    @Test
    fun soloRunAndMultiplayer_produceIdenticalDistanceAndRejectCountsOnIdenticalFixture() {
        val baseTs = 1_800_000_000_000L
        val mixedFixture = listOf(
            // Initial anchor
            FixStep(0L, 35.68920, 51.38900, 10f, 0f, stepDelta = 0),
            // Indoor stationary bounce + 0 steps (must reject)
            FixStep(2_000L, 35.68930, 51.38900, 12f, 0f, stepDelta = 0),
            FixStep(4_000L, 35.68921, 51.38901, 12f, 0f, stepDelta = 0),
            // Poor accuracy fix (must reject)
            FixStep(6_000L, 35.68960, 51.38900, 90f, 0f, stepDelta = 0),
            // Isolated multipath jump (must reject and keep anchor)
            FixStep(8_000L, 35.69050, 51.38900, 8f, 1.2f, stepDelta = 0),
            // Genuine walking begins with step evidence
            FixStep(10_000L, 35.68926, 51.38900, 8f, 1.4f, stepDelta = 8),
            FixStep(14_000L, 35.68931, 51.38900, 8f, 1.4f, stepDelta = 8),
            FixStep(18_000L, 35.68936, 51.38900, 8f, 1.4f, stepDelta = 8),
            FixStep(22_000L, 35.68941, 51.38900, 8f, 1.4f, stepDelta = 8),
            // Duplicate timestamp (must ignore)
            FixStep(22_000L, 35.68990, 51.38900, 8f, 1.4f, stepDelta = 0)
        )

        val solo = TrackingSessionManager(stubRepo())
        solo.beginSession(
            config = RaceConfiguration(
                mode = RaceMode.SOLO,
                durationMinutes = 10,
                participationType = RaceParticipationType.SOLO
            ),
            weightKg = 70f,
            hasStepSensor = true
        )

        val multiplayer = TrackingSessionManager(stubRepo())
        multiplayer.beginMultiplayerSession(
            roomId = "room-parity",
            roomName = "Parity Room",
            durationMinutes = 10,
            weightKg = 70f,
            hasStepSensor = true,
            startedAtMs = baseTs - 1_000L,
            endedAtMs = baseTs + 600_000L,
            raceType = "sprint"
        )

        feedFixture(solo, baseTs, mixedFixture)
        feedFixture(multiplayer, baseTs, mixedFixture)

        val soloState = solo.state.value
        val mpState = multiplayer.state.value

        assertEquals(soloState.distanceMeters, mpState.distanceMeters, 1e-6)
        assertEquals(soloState.rejectedFixesCount, mpState.rejectedFixesCount)
        assertEquals(soloState.routePoints.size, mpState.routePoints.size)
        assertTrue("Expected real walking distance > 18m, got ${mpState.distanceMeters}", mpState.distanceMeters > 18.0)
        assertTrue("Expected bounce/jump excluded (< 35m), got ${mpState.distanceMeters}", mpState.distanceMeters < 35.0)
    }

    @Test
    fun scenarioA_twoStationaryPhonesWithIndoorBounceAndStraySteps_stayAtZeroMeters() {
        val baseTs = 1_800_000_000_000L
        val stationaryPhoneA = TrackingSessionManager(stubRepo())
        val stationaryPhoneB = TrackingSessionManager(stubRepo())

        stationaryPhoneA.beginMultiplayerSession("room-a", "Room A", 10, 70f, true, baseTs - 1000L, baseTs + 600_000L)
        stationaryPhoneB.beginMultiplayerSession("room-a", "Room A", 10, 75f, true, baseTs - 1000L, baseTs + 600_000L)

        // Indoor 10–18m GPS bounce at 12–15m accuracy, speed=0, plus 2 stray steps spread over 60 seconds
        val bounceA = listOf(
            FixStep(0L, 35.68920, 51.38900, 12f, 0f, stepDelta = 0),
            FixStep(10_000L, 35.68930, 51.38901, 14f, 0f, stepDelta = 0), // ~11m bounce
            FixStep(20_000L, 35.68912, 51.38899, 15f, 0f, stepDelta = 1), // ~10m opposite bounce, 1 stray step
            FixStep(30_000L, 35.68935, 51.38902, 13f, 0f, stepDelta = 0), // ~16.8m unconfirmed bounce
            FixStep(45_000L, 35.68920, 51.38900, 12f, 0f, stepDelta = 0), // back to home
            FixStep(60_000L, 35.68924, 51.38901, 12f, 0f, stepDelta = 1)  // 2nd stray step over 60s (rate = 0.033/s)
        )
        val bounceB = listOf(
            FixStep(0L, 35.70100, 51.40200, 15f, 0f, stepDelta = 0),
            FixStep(12_000L, 35.70116, 51.40200, 14f, 0f, stepDelta = 0), // ~17.8m single indoor spike
            FixStep(24_000L, 35.70100, 51.40200, 15f, 0f, stepDelta = 0), // back to anchor
            FixStep(40_000L, 35.70109, 51.40205, 13f, 0f, stepDelta = 2), // ~11m with only 2 steps over 40s
            FixStep(58_000L, 35.70101, 51.40200, 14f, 0f, stepDelta = 0)
        )

        feedFixture(stationaryPhoneA, baseTs, bounceA)
        feedFixture(stationaryPhoneB, baseTs, bounceB)

        assertEquals(0.0, stationaryPhoneA.state.value.distanceMeters, 0.001)
        assertEquals(0.0, stationaryPhoneB.state.value.distanceMeters, 0.001)
        assertEquals(0.0, stationaryPhoneA.state.value.caloriesBurned, 0.001)
        assertEquals(0.0, stationaryPhoneB.state.value.caloriesBurned, 0.001)
    }

    @Test
    fun scenarioBAndC_stationaryAndWalking_andIndependentWalkers_stayAccurateAndIsolated() {
        val baseTs = 1_800_000_000_000L
        val stationary = TrackingSessionManager(stubRepo())
        val walkerFast = TrackingSessionManager(stubRepo())
        val walkerSlow = TrackingSessionManager(stubRepo())

        stationary.beginMultiplayerSession("room-bc", "Room BC", 10, 70f, true, baseTs - 1000L, baseTs + 600_000L)
        walkerFast.beginMultiplayerSession("room-bc", "Room BC", 10, 70f, true, baseTs - 1000L, baseTs + 600_000L)
        walkerSlow.beginMultiplayerSession("room-bc", "Room BC", 10, 70f, true, baseTs - 1000L, baseTs + 600_000L)

        // Stationary bounces indoors
        val statFix = (0..10).map { i ->
            val latOffset = if (i % 2 == 0) 0.0 else 0.00010 // ~11.1m single-fix oscillation
            FixStep(i * 4_000L, 35.68920 + latOffset, 51.38900, 12f, 0f, stepDelta = 0)
        }
        // Fast walker (~22m every 10s for 5 segments -> ~111m)
        val fastFix = (0..5).map { i ->
            FixStep(i * 10_000L, 35.68920 + i * 0.00020, 51.38900, 7f, 2.2f, stepDelta = if (i == 0) 0 else 28)
        }
        // Slow walker (~3.3m every 4s for 10 segments -> ~33m)
        val slowFix = (0..10).map { i ->
            FixStep(i * 4_000L, 35.70000 + i * 0.00003, 51.40000, 9f, 0.85f, stepDelta = if (i == 0) 0 else 5)
        }

        feedFixture(stationary, baseTs, statFix)
        feedFixture(walkerFast, baseTs, fastFix)
        feedFixture(walkerSlow, baseTs, slowFix)

        assertEquals(0.0, stationary.state.value.distanceMeters, 0.001)
        assertTrue("Fast walker expected ~111m, got ${walkerFast.state.value.distanceMeters}", walkerFast.state.value.distanceMeters in 100.0..125.0)
        assertTrue("Slow walker expected ~33m, got ${walkerSlow.state.value.distanceMeters}", slowFix.isNotEmpty() && walkerSlow.state.value.distanceMeters in 28.0..40.0)
    }

    @Test
    fun scenarioD_unconfirmedStationaryBounce_andNonFiniteInputs_handledCleanly() {
        val tracker = CanonicalDistanceTracker()
        val t0 = 1_800_000_000_000L

        assertTrue(tracker.process(CanonicalDistanceTracker.Fix(35.68920, 51.38900, 12f, 0f, false, t0, 0, true)).accepted)

        // Non-finite coords, poor accuracy, duplicate coords, out-of-order timestamp
        assertEquals("invalid_coordinates", tracker.process(CanonicalDistanceTracker.Fix(Double.NaN, 51.0, 12f, 0f, false, t0 + 1000L, 0, true)).rejectReason)
        assertEquals("invalid_coordinates", tracker.process(CanonicalDistanceTracker.Fix(35.68920, Double.POSITIVE_INFINITY, 12f, 0f, false, t0 + 1000L, 0, true)).rejectReason)
        assertEquals("poor_accuracy", tracker.process(CanonicalDistanceTracker.Fix(35.68920, 51.38900, 75f, 0f, false, t0 + 1000L, 0, true)).rejectReason)
        assertEquals("duplicate_coordinates", tracker.process(CanonicalDistanceTracker.Fix(35.68920, 51.38900, 12f, 0f, false, t0 + 2000L, 0, true)).rejectReason)
        assertEquals("duplicate_or_out_of_order_timestamp", tracker.process(CanonicalDistanceTracker.Fix(35.68940, 51.38900, 12f, 0f, false, t0, 0, true)).rejectReason)

        // A -> B (+16.7m bounce, 0 steps, speed=0) -> held as unconfirmed_stationary_bounce
        val bounceOut = tracker.process(CanonicalDistanceTracker.Fix(35.68935, 51.38900, 12f, 0f, false, t0 + 4000L, 0, true))
        assertFalse(bounceOut.accepted)
        assertEquals("unconfirmed_stationary_bounce", bounceOut.rejectReason)
        assertEquals(0.0, tracker.getTotalDistanceMeters(), 0.001)

        // Back to A -> clears pendingMoveCandidate, 0m credited
        val bounceBack = tracker.process(CanonicalDistanceTracker.Fix(35.68920, 51.38900, 12f, 0f, false, t0 + 6000L, 0, true))
        assertFalse(bounceBack.accepted)
        assertEquals(0.0, tracker.getTotalDistanceMeters(), 0.001)

        // Two consecutive agreeing fixes beyond deadband (e.g. phone moved to new spot) confirm relocation
        val move1 = tracker.process(CanonicalDistanceTracker.Fix(35.68940, 51.38900, 12f, 0f, false, t0 + 8000L, 0, true))
        assertEquals("unconfirmed_stationary_bounce", move1.rejectReason)
        val move2 = tracker.process(CanonicalDistanceTracker.Fix(35.68941, 51.38900, 12f, 0f, false, t0 + 10000L, 0, true))
        assertTrue(move2.accepted)
        assertTrue("Expected ~23m after confirmed shift, got ${tracker.getTotalDistanceMeters()}", tracker.getTotalDistanceMeters() in 20.0..27.0)
    }

    @Test
    fun scenarioEAndF_reconnectHydrationPreservesServerStepsAndMonotonicUploads() {
        val baseTs = 1_800_000_000_000L
        val resumed = TrackingSessionManager(stubRepo())
        resumed.beginMultiplayerSession(
            roomId = "room-resume",
            roomName = "Resume Room",
            durationMinutes = 15,
            weightKg = 70f,
            hasStepSensor = true,
            startedAtMs = baseTs - 60_000L,
            endedAtMs = baseTs + 840_000L,
            raceType = "sprint",
            initialServerDistanceMeters = 120.0,
            initialServerSteps = 160,
            initialServerCalories = 8.5
        )

        assertEquals(120.0, resumed.state.value.distanceMeters, 0.001)
        assertEquals(160, resumed.state.value.steps)
        assertEquals(8.5, resumed.state.value.caloriesBurned, 0.001)

        // New walking fixes after reconnect must upload steps >= 160 (never reset to 0!)
        resumed.onStepsIncremented(10)
        resumed.onLocationUpdate(35.68920, 51.38900, 8f, 1.4f, false, baseTs)
        resumed.onLocationUpdate(35.68930, 51.38900, 8f, 1.4f, false, baseTs + 8_000L)

        val drained = resumed.drainNewTelemetrySamples()
        assertEquals(2, drained.size)
        assertTrue("Steps must never drop below hydrated 160, got ${drained[0].stepsAtCapture}", drained[0].stepsAtCapture >= 170)
        assertTrue(drained[1].stepsAtCapture >= drained[0].stepsAtCapture)
        assertTrue("Distance should advance beyond hydrated 120m, got ${resumed.state.value.distanceMeters}", resumed.state.value.distanceMeters > 130.0)

        // Server correction lowering distance MUST update displayed distance (no stale high lock-in)
        resumed.reconcileServerProgress("room-resume", validatedDistanceMeters = 115.0, serverSteps = 150, serverCalories = 7.0)
        assertEquals(115.0, resumed.state.value.distanceMeters, 0.001)
        assertEquals(115.0, resumed.state.value.serverAcceptedDistanceMeters ?: -1.0, 0.001)
        // Higher local step/calorie values remain monotonic
        assertEquals(170, resumed.state.value.steps)
        assertTrue(resumed.state.value.caloriesBurned >= 8.5)
    }

    @Test
    fun scenarioH_fourParticipantsConcurrentUpdates_haveZeroCrossTalk() {
        val baseTs = 1_800_000_000_000L
        val managers = (0 until 4).map { idx ->
            TrackingSessionManager(stubRepo()).also {
                it.beginMultiplayerSession("room-4p", "4P Room", 10, 70f, true, baseTs - 1000L, baseTs + 600_000L)
                // Verify each is an isolated instance
                assertEquals(0.0, it.state.value.distanceMeters, 0.001)
                assertTrue(idx >= 0)
            }
        }

        val executor = Executors.newFixedThreadPool(4)
        val latch = CountDownLatch(4)
        try {
            managers.forEachIndexed { idx, mgr ->
                executor.execute {
                    try {
                        // idx 0 & 2 stationary with indoor bounce; idx 1 walks ~55m; idx 3 walks ~111m
                        if (idx == 0 || idx == 2) {
                            val stat = (0..8).map { i ->
                                val bounce = if (i % 2 == 0) 0.0 else 0.00011 // ~12.2m single spike
                                FixStep(i * 5_000L, 35.68920 + bounce, 51.38900 + idx * 0.01, 13f, 0f, stepDelta = 0)
                            }
                            feedFixture(mgr, baseTs, stat)
                        } else {
                            val latStep = if (idx == 1) 0.00010 else 0.00020
                            val walk = (0..5).map { i ->
                                FixStep(i * 10_000L, 35.68920 + i * latStep, 51.38900 + idx * 0.01, 7f, 1.8f, stepDelta = if (i == 0) 0 else 20)
                            }
                            feedFixture(mgr, baseTs, walk)
                        }
                    } finally {
                        latch.countDown()
                    }
                }
            }
            assertTrue(latch.await(10, TimeUnit.SECONDS))
        } finally {
            executor.shutdownNow()
        }

        assertEquals(0.0, managers[0].state.value.distanceMeters, 0.001)
        assertTrue(managers[1].state.value.distanceMeters in 50.0..62.0)
        assertEquals(0.0, managers[2].state.value.distanceMeters, 0.001)
        assertTrue(managers[3].state.value.distanceMeters in 105.0..120.0)
    }

    @Test
    fun raceStandings_respectsLowerAuthoritativeServerCorrectionForSelf() {
        val participants = listOf(
            RoomParticipantDto(
                userId = "me",
                displayName = "Me",
                distanceMeters = 120.0,
                steps = 100
            ),
            RoomParticipantDto(
                userId = "peer",
                displayName = "Peer",
                distanceMeters = 80.0,
                steps = 120
            )
        )

        // Server corrected "me" down to 40.0m (e.g. rejected drift); RaceStandings must NOT lock in 120.0m!
        val ranked = RaceStandings.rankParticipants(
            participants = participants,
            currentUserId = "me",
            selfServerAcceptedMeters = 40.0
        )

        assertEquals("peer", ranked[0].participant.userId)
        assertEquals(1, ranked[0].rank)
        assertEquals("me", ranked[1].participant.userId)
        assertEquals(40.0, ranked[1].authoritativeMeters, 0.001)
        assertEquals(2, ranked[1].rank)
    }
}
