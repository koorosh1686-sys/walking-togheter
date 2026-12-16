package com.example.domain.anticheat

import com.example.domain.model.AntiCheatEvent
import com.example.domain.model.AntiCheatStatus
import com.example.domain.model.RaceMode
import com.example.domain.model.TrackPoint
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Multi-layer Anti-Cheat Engine for Walking Together.
 *
 * Evaluates live GPS telemetry, step sensor cadence, and accelerometer patterns
 * to compute a cumulative suspicion score and an auditable list of triggered events.
 *
 * Decision Thresholds:
 *  - 0..34   -> VALID
 *  - 35..69  -> SLIGHTLY_SUSPICIOUS (saved with review flag)
 *  - 70..99  -> NEEDS_MANUAL_REVIEW
 *  - 100+    -> INVALIDATED
 */
class AntiCheatEngine(
    private val raceMode: RaceMode
) {
    private val events = mutableListOf<AntiCheatEvent>()
    private var totalScore: Int = 0

    // Flag guards so one continuous anomaly doesn't spam identical events every second
    private var mockLocationFlagged = false
    private var speed28FlaggedCount = 0
    private var speed35FlaggedCount = 0
    private var lastJumpFlagTimeMs = 0L
    private var poorAccuracyStreak = 0
    private var poorAccuracyFlagged = false
    private var stepMismatchFlagged = false
    private var lastShakeFlagTimeMs = 0L
    private var lastSignalLossFlagTimeMs = 0L
    private var lastGpsFixTimeMs = 0L
    private var lastSignificantMoveTimeMs = 0L
    private var pauseFlagged = false

    // Sliding window of recent accelerometer magnitudes (m/s^2)
    private data class AccelSample(val timestampMs: Long, val magnitude: Float)
    private val accelWindow = ArrayDeque<AccelSample>(160)

    private var lastValidPoint: TrackPoint? = null
    private var cumulativeValidDistanceMeters: Double = 0.0

    /**
     * Evaluates a new GPS location fix.
     *
     * @return Distance in meters to credit for this segment (0.0 if rejected as GPS jump/noise).
     */
    fun onLocationUpdate(
        latitude: Double,
        longitude: Double,
        accuracyMeters: Float,
        reportedSpeedMps: Float,
        isMockLocation: Boolean,
        timestampMs: Long
    ): LocationEvaluation {
        // Layer 1: Mock Location detection (+100 points -> auto-invalidate)
        if (isMockLocation && !mockLocationFlagged) {
            mockLocationFlagged = true
            addEvent(
                timestampMs = timestampMs,
                ruleName = "Mock Location Detected",
                description = "Simulated or mock GPS provider was active during the race.",
                points = 100
            )
        }

        // Layer 4: GPS accuracy checks (+15 points for repeated severe inaccuracy)
        if (accuracyMeters > MAX_USABLE_ACCURACY_METERS) {
            poorAccuracyStreak++
            if (poorAccuracyStreak >= 5 && !poorAccuracyFlagged) {
                poorAccuracyFlagged = true
                addEvent(
                    timestampMs = timestampMs,
                    ruleName = "Poor GPS Accuracy",
                    description = "Consecutive location fixes had accuracy worse than ${MAX_USABLE_ACCURACY_METERS.toInt()}m.",
                    points = 15
                )
            }
            // Reject unusable fix from distance accumulation
            return LocationEvaluation(creditedDistanceMeters = 0.0, acceptedPoint = null)
        } else {
            poorAccuracyStreak = 0
        }

        lastGpsFixTimeMs = timestampMs
        val currentPoint = TrackPoint(
            latitude = latitude,
            longitude = longitude,
            timestampMs = timestampMs,
            speedMps = reportedSpeedMps,
            accuracyMeters = accuracyMeters
        )

        val previous = lastValidPoint
        if (previous == null) {
            lastValidPoint = currentPoint
            lastSignificantMoveTimeMs = timestampMs
            return LocationEvaluation(creditedDistanceMeters = 0.0, acceptedPoint = currentPoint)
        }

        val deltaMeters = haversineMeters(
            previous.latitude, previous.longitude,
            latitude, longitude
        )
        val deltaSeconds = ((timestampMs - previous.timestampMs) / 1000.0).coerceAtLeast(0.5)
        val computedSpeedMps = deltaMeters / deltaSeconds
        val effectiveSpeedKmh = maxOf(computedSpeedMps, reportedSpeedMps.toDouble()) * 3.6

        // Ignore micro-jitter smaller than ~1.5m when speed is negligible
        if (deltaMeters < 1.5 && reportedSpeedMps < 0.4f) {
            return LocationEvaluation(creditedDistanceMeters = 0.0, acceptedPoint = null)
        }

        // Layer 2: GPS jump detection (+25 points per jump)
        // A jump is a sudden large displacement (>180m in <= 6s or implied speed > 65 km/h)
        val isGpsJump = (deltaMeters > 180.0 && deltaSeconds <= 6.0) ||
            (deltaMeters > 350.0 && deltaSeconds <= 15.0) ||
            (computedSpeedMps * 3.6 > 65.0 && deltaMeters > 60.0)

        if (isGpsJump) {
            if (lastJumpFlagTimeMs == 0L || timestampMs - lastJumpFlagTimeMs > 10_000L) {
                lastJumpFlagTimeMs = timestampMs
                addEvent(
                    timestampMs = timestampMs,
                    ruleName = "GPS Jump Detected",
                    description = "Sudden ${deltaMeters.toInt()}m displacement in ${deltaSeconds.toInt()}s.",
                    points = 25
                )
            }
            // Update baseline point so subsequent real fixes don't chain-jump,
            // but do NOT credit teleported distance.
            lastValidPoint = currentPoint
            return LocationEvaluation(creditedDistanceMeters = 0.0, acceptedPoint = null)
        }

        // Layer 3: Unrealistic speed detection
        // > 35 km/h -> +40 points; > 28 km/h -> +20 points
        if (effectiveSpeedKmh > 35.0 && deltaMeters > 25.0) {
            if (speed35FlaggedCount < 2) {
                speed35FlaggedCount++
                addEvent(
                    timestampMs = timestampMs,
                    ruleName = "Extreme Speed (>35 km/h)",
                    description = "Detected ${"%.1f".format(effectiveSpeedKmh)} km/h, exceeding human running threshold.",
                    points = 40
                )
            }
        } else if (effectiveSpeedKmh > 28.0 && deltaMeters > 20.0) {
            if (speed28FlaggedCount < 2) {
                speed28FlaggedCount++
                addEvent(
                    timestampMs = timestampMs,
                    ruleName = "Unrealistic Speed (>28 km/h)",
                    description = "Detected sustained ${"%.1f".format(effectiveSpeedKmh)} km/h pace.",
                    points = 20
                )
            }
        }

        if (deltaMeters >= 5.0) {
            lastSignificantMoveTimeMs = timestampMs
        }

        lastValidPoint = currentPoint
        cumulativeValidDistanceMeters += deltaMeters
        return LocationEvaluation(creditedDistanceMeters = deltaMeters, acceptedPoint = currentPoint)
    }

    /**
     * Layer 6: Accelerometer-based detection of unnatural phone shaking (+22 points).
     * Evaluates high-frequency oscillation spikes occurring while GPS displacement is flat.
     */
    fun onAccelerometerSample(x: Float, y: Float, z: Float, timestampMs: Long, distanceMovedLast10sMeters: Double) {
        val magnitude = sqrt(x * x + y * y + z * z)
        accelWindow.addLast(AccelSample(timestampMs, magnitude))
        while (accelWindow.isNotEmpty() && timestampMs - accelWindow.first().timestampMs > 8_000L) {
            accelWindow.removeFirst()
        }

        if (accelWindow.size < 40) return
        if (lastShakeFlagTimeMs != 0L && timestampMs - lastShakeFlagTimeMs < 25_000L) return

        // Count sharp acceleration spikes (> 7.5 m/s^2 away from gravity 9.81)
        var highSpikeCount = 0
        var signReversals = 0
        var prevDelta = 0f
        for (sample in accelWindow) {
            val delta = sample.magnitude - 9.81f
            if (abs(delta) > 7.5f) {
                highSpikeCount++
            }
            if ((delta > 3f && prevDelta < -3f) || (delta < -3f && prevDelta > 3f)) {
                signReversals++
            }
            if (abs(delta) > 3f) prevDelta = delta
        }

        // Unnatural stationary shaking: high reversal cadence with near-zero GPS travel
        if (highSpikeCount >= 18 && signReversals >= 14 && distanceMovedLast10sMeters < 15.0) {
            lastShakeFlagTimeMs = timestampMs
            addEvent(
                timestampMs = timestampMs,
                ruleName = "Unnatural Phone Shaking",
                description = "High-frequency repetitive oscillation detected without forward GPS movement.",
                points = 22
            )
        }
    }

    /**
     * Layer 5: Step count vs distance mismatch (+30 points).
     * Should be checked periodically and at race completion when a hardware step sensor is active.
     */
    fun evaluateStepDistanceConsistency(
        distanceMeters: Double,
        steps: Int,
        hasStepSensor: Boolean,
        timestampMs: Long
    ) {
        if (!hasStepSensor || stepMismatchFlagged) return

        // Case A: Vehicle/bicycle travel (high distance with very few steps; stride > 2.4m/step)
        if (distanceMeters > 450.0 && steps < (distanceMeters / 2.4).toInt()) {
            stepMismatchFlagged = true
            addEvent(
                timestampMs = timestampMs,
                ruleName = "Step-Distance Mismatch",
                description = "${"%.2f".format(distanceMeters / 1000.0)} km covered with only $steps steps (possible vehicle assist).",
                points = 30
            )
            return
        }

        // Case B: Stationary step farming (high steps with negligible GPS displacement)
        if (steps > 900 && distanceMeters < 90.0 && lastValidPoint != null) {
            stepMismatchFlagged = true
            addEvent(
                timestampMs = timestampMs,
                ruleName = "Stationary Step Farming",
                description = "$steps steps recorded with only ${distanceMeters.toInt()}m GPS travel.",
                points = 30
            )
        }
    }

    /**
     * Layer 7: Long abnormal pauses or GPS signal loss during an active (unpaused) race.
     */
    fun checkSignalLossAndPauses(nowMs: Long, isPaused: Boolean) {
        if (isPaused) {
            // Reset idle timers while legitimately paused by user
            lastGpsFixTimeMs = nowMs
            lastSignificantMoveTimeMs = nowMs
            return
        }

        if (lastGpsFixTimeMs > 0L &&
            nowMs - lastGpsFixTimeMs > 50_000L &&
            (lastSignalLossFlagTimeMs == 0L || nowMs - lastSignalLossFlagTimeMs > 120_000L)
        ) {
            lastSignalLossFlagTimeMs = nowMs
            addEvent(
                timestampMs = nowMs,
                ruleName = "Extended GPS Signal Loss",
                description = "No usable GPS fix received for over 50 seconds during active race.",
                points = 14
            )
        }

        if (raceMode == RaceMode.SPRINT &&
            lastSignificantMoveTimeMs > 0L &&
            nowMs - lastSignificantMoveTimeMs > 180_000L &&
            !pauseFlagged
        ) {
            pauseFlagged = true
            addEvent(
                timestampMs = nowMs,
                ruleName = "Abnormal Idle Pause",
                description = "Over 3 minutes of inactivity without pausing during a timed Sprint.",
                points = 12
            )
        }
    }

    fun getCurrentScore(): Int = totalScore

    fun getEvents(): List<AntiCheatEvent> = events.toList()

    fun getCurrentStatus(): AntiCheatStatus = scoreToStatus(totalScore)

    private fun addEvent(timestampMs: Long, ruleName: String, description: String, points: Int) {
        totalScore += points
        events.add(
            AntiCheatEvent(
                timestampMs = timestampMs,
                ruleName = ruleName,
                description = description,
                points = points
            )
        )
    }

    companion object {
        const val MAX_USABLE_ACCURACY_METERS = 65f

        fun scoreToStatus(score: Int): AntiCheatStatus = when {
            score >= 100 -> AntiCheatStatus.INVALIDATED
            score >= 70 -> AntiCheatStatus.NEEDS_MANUAL_REVIEW
            score >= 35 -> AntiCheatStatus.SLIGHTLY_SUSPICIOUS
            else -> AntiCheatStatus.VALID
        }

        /**
         * Haversine great-circle distance in meters between two WGS84 coordinates.
         */
        fun haversineMeters(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
            val earthRadius = 6_371_000.0
            val dLat = Math.toRadians(lat2 - lat1)
            val dLon = Math.toRadians(lon2 - lon1)
            val a = sin(dLat / 2) * sin(dLat / 2) +
                cos(Math.toRadians(lat1)) * cos(Math.toRadians(lat2)) *
                sin(dLon / 2) * sin(dLon / 2)
            val c = 2 * atan2(sqrt(a), sqrt(1 - a))
            return earthRadius * c
        }
    }
}

data class LocationEvaluation(
    val creditedDistanceMeters: Double,
    val acceptedPoint: TrackPoint?
)
