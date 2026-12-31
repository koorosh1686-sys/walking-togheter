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
    private var pendingJumpCandidate: TrackPoint? = null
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
        timestampMs: Long,
        hasStepSensor: Boolean = true,
        recentStepDelta: Int = 0
    ): LocationEvaluation {
        // Layer 0: Basic coordinate integrity checks
        if (
            !latitude.isFinite() ||
            !longitude.isFinite() ||
            latitude !in -90.0..90.0 ||
            longitude !in -180.0..180.0
        ) {
            return LocationEvaluation(0.0, null, rejectReason = "invalid_coordinates")
        }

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
        if (isMockLocation) {
            return LocationEvaluation(0.0, null, rejectReason = "mock_location")
        }

        // Layer 4: GPS accuracy checks (+15 points for repeated severe inaccuracy)
        if (!accuracyMeters.isFinite() || accuracyMeters <= 0f || accuracyMeters > MAX_USABLE_ACCURACY_METERS) {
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
            return LocationEvaluation(creditedDistanceMeters = 0.0, acceptedPoint = null, rejectReason = "poor_accuracy")
        } else {
            poorAccuracyStreak = 0
        }

        val previous = lastValidPoint
        if (previous != null && timestampMs <= previous.timestampMs) {
            return LocationEvaluation(0.0, null, rejectReason = "duplicate_or_out_of_order_timestamp")
        }

        lastGpsFixTimeMs = timestampMs
        val currentPoint = TrackPoint(
            latitude = latitude,
            longitude = longitude,
            timestampMs = timestampMs,
            speedMps = reportedSpeedMps,
            accuracyMeters = accuracyMeters
        )

        if (previous == null) {
            lastValidPoint = currentPoint
            lastSignificantMoveTimeMs = timestampMs
            return LocationEvaluation(creditedDistanceMeters = 0.0, acceptedPoint = currentPoint)
        }

        val deltaMeters = haversineMeters(
            previous.latitude, previous.longitude,
            latitude, longitude
        )
        if (deltaMeters <= 0.01) {
            return LocationEvaluation(0.0, null, rejectReason = "duplicate_coordinates")
        }

        val rawDeltaSeconds = (timestampMs - previous.timestampMs) / 1000.0
        val deltaSeconds = rawDeltaSeconds.coerceAtLeast(0.5)
        val computedSpeedMps = deltaMeters / deltaSeconds
        val effectiveSpeedKmh = maxOf(computedSpeedMps, reportedSpeedMps.toDouble()) * 3.6

        // Layer 2: GPS jump detection (+25 points per jump)
        // Aligned with server: >40m in <3s, >180m in <=6s, >350m in <=15s, or >65 km/h over >20m
        val isGpsJump = (deltaMeters > 40.0 && rawDeltaSeconds < 3.0) ||
            (deltaMeters > 180.0 && rawDeltaSeconds <= 6.0) ||
            (deltaMeters > 350.0 && rawDeltaSeconds <= 15.0) ||
            (rawDeltaSeconds > 0.0 && (deltaMeters / rawDeltaSeconds) * 3.6 > 65.0 && deltaMeters > 20.0)

        if (isGpsJump) {
            val pending = pendingJumpCandidate
            val agreesWithPending = pending != null &&
                haversineMeters(pending.latitude, pending.longitude, latitude, longitude) <= 35.0
            if (agreesWithPending || rawDeltaSeconds >= 20.0) {
                // Two consecutive fixes agree at the new location (or long outage): relocate anchor
                lastValidPoint = currentPoint
                pendingJumpCandidate = null
            } else {
                pendingJumpCandidate = currentPoint
                if (lastJumpFlagTimeMs == 0L || timestampMs - lastJumpFlagTimeMs > 10_000L) {
                    lastJumpFlagTimeMs = timestampMs
                    addEvent(
                        timestampMs = timestampMs,
                        ruleName = "GPS Jump Detected",
                        description = "Sudden ${deltaMeters.toInt()}m displacement in ${rawDeltaSeconds.toInt()}s.",
                        points = 25
                    )
                }
            }
            // Do NOT credit teleported distance.
            return LocationEvaluation(creditedDistanceMeters = 0.0, acceptedPoint = null, rejectReason = "gps_jump")
        }
        pendingJumpCandidate = null

        // Accuracy-aware stationary deadband: prevents stationary desk/pocket GPS bounce
        // from accumulating walking distance while keeping anchor fixed for genuine slow walks.
        val maxAccuracyMeters = maxOf(previous.accuracyMeters, accuracyMeters).toDouble()
        val deadbandMeters = maxOf(
            MIN_STATIONARY_DEADBAND_METERS,
            minOf(25.0, maxAccuracyMeters * 0.65)
        )
        val stepConfirmedSlowWalk = hasStepSensor && recentStepDelta >= 2 && deltaMeters >= 2.0
        if (deltaMeters < deadbandMeters && !stepConfirmedSlowWalk) {
            return LocationEvaluation(creditedDistanceMeters = 0.0, acceptedPoint = null, rejectReason = "stationary_drift")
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
        const val MIN_STATIONARY_DEADBAND_METERS = 3.5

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
            if (!lat1.isFinite() || !lon1.isFinite() || !lat2.isFinite() || !lon2.isFinite()) {
                return 0.0
            }
            val earthRadius = 6_371_000.0
            val dLat = Math.toRadians(lat2 - lat1)
            val dLon = Math.toRadians(lon2 - lon1)
            val rawA = sin(dLat / 2) * sin(dLat / 2) +
                cos(Math.toRadians(lat1)) * cos(Math.toRadians(lat2)) *
                sin(dLon / 2) * sin(dLon / 2)
            val a = rawA.coerceIn(0.0, 1.0)
            val c = 2 * atan2(sqrt(a), sqrt((1.0 - a).coerceAtLeast(0.0)))
            return earthRadius * c
        }
    }
}

data class LocationEvaluation(
    val creditedDistanceMeters: Double,
    val acceptedPoint: TrackPoint?,
    val rejectReason: String? = null
)
