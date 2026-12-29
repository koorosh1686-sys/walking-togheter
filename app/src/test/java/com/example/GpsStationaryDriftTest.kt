package com.example

import com.example.domain.anticheat.AntiCheatEngine
import com.example.domain.model.RaceMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class GpsStationaryDriftTest {

    @Test
    fun stationaryDeskNoise_accumulatesZeroDistance() {
        val engine = AntiCheatEngine(RaceMode.SPRINT)
        val baseTs = 1_800_000_000_000L

        // Initial fix
        engine.onLocationUpdate(35.68920, 51.38900, 12f, 0f, false, baseTs, hasStepSensor = true, recentStepDelta = 0)

        val jitterFixes = listOf(
            Triple(35.68923, 51.38901, 12f),
            Triple(35.68917, 51.38899, 14f),
            Triple(35.68925, 51.38902, 16f),
            Triple(35.68916, 51.38900, 18f),
            Triple(35.68924, 51.38898, 15f),
            Triple(35.68921, 51.38903, 12f)
        )
        var total = 0.0
        jitterFixes.forEachIndexed { idx, (lat, lng, acc) ->
            val eval = engine.onLocationUpdate(
                latitude = lat,
                longitude = lng,
                accuracyMeters = acc,
                reportedSpeedMps = 0.1f,
                isMockLocation = false,
                timestampMs = baseTs + (idx + 1) * 2_000L,
                hasStepSensor = true,
                recentStepDelta = 0
            )
            total += eval.creditedDistanceMeters
            assertEquals("stationary_drift", eval.rejectReason)
        }
        assertEquals(0.0, total, 0.001)
    }

    @Test
    fun genuineSlowWalk_withStepEvidence_accumulatesDistance() {
        val engine = AntiCheatEngine(RaceMode.SPRINT)
        val baseTs = 1_800_000_000_000L
        engine.onLocationUpdate(35.68920, 51.38900, 10f, 1.2f, false, baseTs, hasStepSensor = true, recentStepDelta = 0)

        var total = 0.0
        for (i in 1..5) {
            val eval = engine.onLocationUpdate(
                latitude = 35.68920 + i * 0.000025, // ~2.78m per 2s
                longitude = 51.38900,
                accuracyMeters = 10f,
                reportedSpeedMps = 1.4f,
                isMockLocation = false,
                timestampMs = baseTs + i * 2_000L,
                hasStepSensor = true,
                recentStepDelta = 4
            )
            assertNull(eval.rejectReason)
            total += eval.creditedDistanceMeters
        }
        assertTrue("Expected >12m for 5 slow-walk segments, got $total", total > 12.0)
    }

    @Test
    fun genuineSlowWalk_withoutStepSensor_accumulatesOncePastDeadband() {
        val engine = AntiCheatEngine(RaceMode.SPRINT)
        val baseTs = 1_800_000_000_000L
        engine.onLocationUpdate(35.68920, 51.38900, 10f, 1.0f, false, baseTs, hasStepSensor = false, recentStepDelta = 0)

        var total = 0.0
        for (i in 1..6) {
            val eval = engine.onLocationUpdate(
                latitude = 35.68920 + i * 0.000018, // ~2m per step, exceeds 6.5m deadband on fix 4
                longitude = 51.38900,
                accuracyMeters = 10f,
                reportedSpeedMps = 1.0f,
                isMockLocation = false,
                timestampMs = baseTs + i * 2_000L,
                hasStepSensor = false,
                recentStepDelta = 0
            )
            total += eval.creditedDistanceMeters
        }
        assertTrue("Anchor should accumulate slow walk without step sensor, got $total", total >= 6.5)
    }

    @Test
    fun invalidDuplicateOutOfOrderPoorAccuracyMockAndJumps_returnZero() {
        val engine = AntiCheatEngine(RaceMode.SPRINT)
        val baseTs = 1_800_000_000_000L

        assertEquals("invalid_coordinates", engine.onLocationUpdate(Double.NaN, 51.0, 10f, 0f, false, baseTs).rejectReason)
        assertEquals("poor_accuracy", engine.onLocationUpdate(35.6892, 51.3890, 0f, 0f, false, baseTs).rejectReason)
        assertEquals("poor_accuracy", engine.onLocationUpdate(35.6892, 51.3890, 80f, 0f, false, baseTs).rejectReason)

        engine.onLocationUpdate(35.6892, 51.3890, 8f, 0f, false, baseTs)
        assertEquals("duplicate_or_out_of_order_timestamp", engine.onLocationUpdate(35.6893, 51.3890, 8f, 1f, false, baseTs).rejectReason)
        assertEquals("duplicate_or_out_of_order_timestamp", engine.onLocationUpdate(35.6893, 51.3890, 8f, 1f, false, baseTs - 1000L).rejectReason)
        assertEquals("duplicate_coordinates", engine.onLocationUpdate(35.6892, 51.3890, 8f, 0f, false, baseTs + 2000L).rejectReason)
        assertEquals("gps_jump", engine.onLocationUpdate(35.6902, 51.3890, 8f, 1f, false, baseTs + 4000L).rejectReason)
        assertEquals("mock_location", engine.onLocationUpdate(35.6903, 51.3890, 8f, 1f, true, baseTs + 6000L).rejectReason)
    }
}
