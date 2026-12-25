package com.example

import com.example.domain.anticheat.AntiCheatEngine
import com.example.domain.logic.FitnessMetricsCalculator
import com.example.domain.logic.LevelCalculator
import com.example.domain.model.AntiCheatStatus
import com.example.domain.model.RaceMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class WalkingTogetherDomainTest {

    @Test
    fun `level calculator awards 1 level per 10 km`() {
        val lvl1 = LevelCalculator.calculate(0.0)
        assertEquals(1, lvl1.level)
        assertEquals(10.0, lvl1.nextLevelTargetKm, 0.01)

        val lvl1Almost = LevelCalculator.calculate(9_900.0)
        assertEquals(1, lvl1Almost.level)
        assertEquals(0.99f, lvl1Almost.progressFraction, 0.01f)

        val lvl2 = LevelCalculator.calculate(10_000.0)
        assertEquals(2, lvl2.level)
        assertEquals(10.0, lvl2.currentLevelStartKm, 0.01)
        assertEquals(20.0, lvl2.nextLevelTargetKm, 0.01)

        val lvl13 = LevelCalculator.calculate(128_400.0)
        assertEquals(13, lvl13.level)
        assertEquals(0.84f, lvl13.progressFraction, 0.02f)
    }

    @Test
    fun `anti cheat decision thresholds match specification`() {
        assertEquals(AntiCheatStatus.VALID, AntiCheatEngine.scoreToStatus(0))
        assertEquals(AntiCheatStatus.VALID, AntiCheatEngine.scoreToStatus(34))
        assertEquals(AntiCheatStatus.SLIGHTLY_SUSPICIOUS, AntiCheatEngine.scoreToStatus(35))
        assertEquals(AntiCheatStatus.SLIGHTLY_SUSPICIOUS, AntiCheatEngine.scoreToStatus(69))
        assertEquals(AntiCheatStatus.NEEDS_MANUAL_REVIEW, AntiCheatEngine.scoreToStatus(70))
        assertEquals(AntiCheatStatus.NEEDS_MANUAL_REVIEW, AntiCheatEngine.scoreToStatus(99))
        assertEquals(AntiCheatStatus.INVALIDATED, AntiCheatEngine.scoreToStatus(100))
    }

    @Test
    fun `anti cheat flags mock location with 100 points and invalidates`() {
        val engine = AntiCheatEngine(RaceMode.SPRINT)
        engine.onLocationUpdate(
            latitude = 37.7749,
            longitude = -122.4194,
            accuracyMeters = 5f,
            reportedSpeedMps = 2.5f,
            isMockLocation = true,
            timestampMs = 1_000L
        )
        assertEquals(100, engine.getCurrentScore())
        assertEquals(AntiCheatStatus.INVALIDATED, engine.getCurrentStatus())
        assertEquals(1, engine.getEvents().size)
    }

    @Test
    fun `anti cheat detects GPS jump and ignores bogus distance`() {
        val engine = AntiCheatEngine(RaceMode.SPRINT)
        val first = engine.onLocationUpdate(37.7749, -122.4194, 5f, 2.0f, false, 1_000L)
        assertEquals(0.0, first.creditedDistanceMeters, 0.01)

        // Normal ~11m stride in 4 seconds (~10 km/h)
        val normal = engine.onLocationUpdate(37.7750, -122.4194, 5f, 2.7f, false, 5_000L)
        assertTrue(normal.creditedDistanceMeters in 9.0..13.0)
        assertEquals(0, engine.getCurrentScore())

        // Sudden ~1.1 km teleport in 3 seconds -> +25 pts and 0m credited
        val jump = engine.onLocationUpdate(37.7850, -122.4194, 5f, 2.5f, false, 8_000L)
        assertEquals(0.0, jump.creditedDistanceMeters, 0.01)
        assertEquals(25, engine.getCurrentScore())
    }

    @Test
    fun `anti cheat detects unrealistic speed and step distance mismatch`() {
        val engine = AntiCheatEngine(RaceMode.SPRINT)
        engine.onLocationUpdate(37.7749, -122.4194, 5f, 2.0f, false, 1_000L)

        // ~32 km/h (8.9 m/s) over 5 seconds -> ~44m -> +20 pts (>28 km/h)
        engine.onLocationUpdate(37.7753, -122.4194, 5f, 9.0f, false, 6_000L)
        assertEquals(20, engine.getCurrentScore())

        // Strong step-distance mismatch: 1 km covered with only 50 steps -> +30 pts
        engine.evaluateStepDistanceConsistency(
            distanceMeters = 1_000.0,
            steps = 50,
            hasStepSensor = true,
            timestampMs = 20_000L
        )
        assertEquals(50, engine.getCurrentScore())
        assertEquals(AntiCheatStatus.SLIGHTLY_SUSPICIOUS, engine.getCurrentStatus())
    }

    @Test
    fun `calorie and pace calculation uses 70kg default and formats correctly`() {
        val kcal = FitnessMetricsCalculator.estimateCaloriesForSegment(
            distanceDeltaMeters = 1000.0,
            deltaSeconds = 600.0, // 6 km/h -> 10 min
            weightKg = 0f // triggers 70kg default
        )
        assertTrue("Expected positive calorie burn, got $kcal", kcal in 40.0..100.0)
        assertEquals("05:00".removePrefix("0"), FitnessMetricsCalculator.formatPace(300))
        assertEquals("04:15".removePrefix("0"), FitnessMetricsCalculator.formatPace(255))
        assertEquals("01:05", FitnessMetricsCalculator.formatDuration(65))
    }

    @Test
    fun `anti cheat flags poor GPS accuracy streak`() {
        val engine = AntiCheatEngine(RaceMode.SPRINT)
        var t = 1_000L
        repeat(5) {
            val res = engine.onLocationUpdate(37.7749, -122.4194, 120f, 1.5f, false, t)
            assertEquals(0.0, res.creditedDistanceMeters, 0.001)
            t += 2_000L
        }
        assertEquals(15, engine.getCurrentScore())
        assertTrue(engine.getEvents().any { it.ruleName == "Poor GPS Accuracy" })
    }

    @Test
    fun `anti cheat detects unnatural stationary phone shaking`() {
        val engine = AntiCheatEngine(RaceMode.SPRINT)
        var t = 0L
        repeat(45) { idx ->
            val z = if (idx % 2 == 0) 21.0f else 0.5f
            engine.onAccelerometerSample(0f, 0f, z, t, distanceMovedLast10sMeters = 1.0)
            t += 100L
        }
        assertEquals(22, engine.getCurrentScore())
        assertTrue(engine.getEvents().any { it.ruleName == "Unnatural Phone Shaking" })
    }

    @Test
    fun `anti cheat flags extended GPS signal loss and sprint idle pause`() {
        val engine = AntiCheatEngine(RaceMode.SPRINT)
        engine.onLocationUpdate(37.7749, -122.4194, 5f, 1.5f, false, 1_000L)
        // Legitimate pause resets idle timers without adding suspicion
        engine.checkSignalLossAndPauses(nowMs = 200_000L, isPaused = true)
        assertEquals(0, engine.getCurrentScore())
        // Extended unpaused gap (>50s signal loss + >180s idle)
        engine.checkSignalLossAndPauses(nowMs = 400_000L, isPaused = false)
        assertEquals(26, engine.getCurrentScore())
        assertTrue(engine.getEvents().any { it.ruleName == "Extended GPS Signal Loss" })
        assertTrue(engine.getEvents().any { it.ruleName == "Abnormal Idle Pause" })
    }
}
