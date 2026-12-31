package com.example.domain.tracking

import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Single canonical GPS distance-validation and stationary-noise filter shared by
 * Solo Run, Multiplayer Portal Races, and mirrored 1:1 by backend
 * `AntiCheatService.computeVerifiedDistanceMeters`.
 *
 * Guarantees:
 * - Rejects non-finite/out-of-bounds coordinates, accuracy, speed, mock fixes, and
 *   duplicate/out-of-order timestamps.
 * - Preserves the last accepted anchor on rejected fixes (never accumulates noise or
 *   return-to-path teleport distance).
 * - Prevents indoor stationary GPS bounces (A -> B -> A) from awarding distance using:
 *   1) Time-windowed step-confirmed slow walk (requires plausible cadence, not 2 stray
 *      steps accumulated over minutes).
 *   2) Accuracy-aware stationary deadband (`1.15 * maxAccuracy`, `[6.5m, 30m]`) when a
 *      device with a step sensor has no corroborating step evidence.
 *   3) Hold-and-confirm (`pendingMoveCandidate`) for isolated uncorroborated moves at
 *      stationary/low speed so a single indoor spike never moves the anchor.
 * - Preserves accurate distance for genuine walking (with or without a step sensor).
 */
class CanonicalDistanceTracker {

    data class Fix(
        val latitude: Double,
        val longitude: Double,
        val accuracyMeters: Float,
        val speedMps: Float,
        val isMock: Boolean,
        val timestampMs: Long,
        val steps: Int,
        val hasStepSensor: Boolean
    )

    data class Decision(
        val creditedDistanceMeters: Double,
        val accepted: Boolean,
        val anchorRelocatedWithoutCredit: Boolean,
        val rejectReason: String? = null,
        val isGpsJump: Boolean = false,
        val deltaMetersFromAnchor: Double = 0.0,
        val rawDeltaSeconds: Double = 0.0,
        val anchorTimestampMs: Long? = null
    )

    private var anchor: Fix? = null
    private var pendingJumpCandidate: Fix? = null
    private var pendingMoveCandidate: Fix? = null
    private var totalDistanceMeters: Double = 0.0

    fun getAnchor(): Fix? = anchor
    fun getTotalDistanceMeters(): Double = totalDistanceMeters

    fun reset(initialDistanceMeters: Double = 0.0) {
        anchor = null
        pendingJumpCandidate = null
        pendingMoveCandidate = null
        totalDistanceMeters = if (initialDistanceMeters.isFinite() && initialDistanceMeters >= 0.0) {
            initialDistanceMeters
        } else {
            0.0
        }
    }

    /**
     * Re-seeds cumulative distance without dropping the spatial anchor when reconciling
     * authoritative server state or resuming an interrupted session.
     */
    fun syncCumulativeDistance(distanceMeters: Double) {
        if (distanceMeters.isFinite() && distanceMeters >= 0.0) {
            totalDistanceMeters = distanceMeters
        }
    }

    fun process(fix: Fix): Decision {
        // Layer 0: coordinate, accuracy, speed, timestamp sanity
        if (
            !fix.latitude.isFinite() ||
            !fix.longitude.isFinite() ||
            fix.latitude !in -90.0..90.0 ||
            fix.longitude !in -180.0..180.0
        ) {
            return Decision(0.0, false, false, rejectReason = "invalid_coordinates")
        }

        if (fix.isMock) {
            return Decision(0.0, false, false, rejectReason = "mock_location")
        }

        if (
            !fix.accuracyMeters.isFinite() ||
            fix.accuracyMeters <= 0f ||
            fix.accuracyMeters > MAX_USABLE_ACCURACY_METERS
        ) {
            return Decision(0.0, false, false, rejectReason = "poor_accuracy")
        }

        val prev = anchor
        if (prev != null && fix.timestampMs <= prev.timestampMs) {
            return Decision(0.0, false, false, rejectReason = "duplicate_or_out_of_order_timestamp")
        }

        if (prev == null) {
            anchor = fix
            return Decision(
                creditedDistanceMeters = 0.0,
                accepted = true,
                anchorRelocatedWithoutCredit = false,
                anchorTimestampMs = fix.timestampMs
            )
        }

        val deltaMeters = haversineMeters(
            prev.latitude, prev.longitude,
            fix.latitude, fix.longitude
        )
        if (!deltaMeters.isFinite()) {
            return Decision(0.0, false, false, rejectReason = "invalid_distance")
        }
        if (deltaMeters <= DUPLICATE_COORD_EPSILON_METERS) {
            pendingMoveCandidate = null
            return Decision(0.0, false, false, rejectReason = "duplicate_coordinates")
        }

        val rawDeltaSeconds = (fix.timestampMs - prev.timestampMs) / 1000.0
        if (!rawDeltaSeconds.isFinite() || rawDeltaSeconds <= 0.0) {
            return Decision(0.0, false, false, rejectReason = "duplicate_or_out_of_order_timestamp")
        }

        val impliedSpeedKmh = (deltaMeters / rawDeltaSeconds) * 3.6
        val isGpsJump =
            (deltaMeters > JUMP_DIST_SHORT_METERS && rawDeltaSeconds < JUMP_TIME_SHORT_SECONDS) ||
                (deltaMeters > JUMP_DIST_MED_METERS && rawDeltaSeconds <= JUMP_TIME_MED_SECONDS) ||
                (deltaMeters > JUMP_DIST_LONG_METERS && rawDeltaSeconds <= JUMP_TIME_LONG_SECONDS) ||
                (impliedSpeedKmh > JUMP_SPEED_KMH && deltaMeters > JUMP_SPEED_MIN_METERS)

        if (isGpsJump) {
            pendingMoveCandidate = null
            val pending = pendingJumpCandidate
            val agreesWithPending = pending != null &&
                haversineMeters(pending.latitude, pending.longitude, fix.latitude, fix.longitude) <= JUMP_RELOCATE_RADIUS_METERS
            val relocated = agreesWithPending || rawDeltaSeconds >= JUMP_OUTAGE_RELOCATE_SECONDS
            if (relocated) {
                anchor = fix
                pendingJumpCandidate = null
            } else {
                pendingJumpCandidate = fix
            }
            return Decision(
                creditedDistanceMeters = 0.0,
                accepted = false,
                anchorRelocatedWithoutCredit = relocated,
                rejectReason = "gps_jump",
                isGpsJump = true,
                deltaMetersFromAnchor = deltaMeters,
                rawDeltaSeconds = rawDeltaSeconds,
                anchorTimestampMs = anchor?.timestampMs
            )
        }
        pendingJumpCandidate = null

        val safeSpeedMps = if (fix.speedMps.isFinite() && fix.speedMps >= 0f) fix.speedMps else 0f
        val stepDelta = (fix.steps - prev.steps).coerceAtLeast(0)
        val maxAccuracyMeters = maxOf(prev.accuracyMeters, fix.accuracyMeters).toDouble()

        // Time-windowed step-confirmed slow walk: prevents 2 incidental steps over minutes
        // from unlocking indoor GPS drift while keeping genuine slow walking accurate.
        val stepRatePerSec = stepDelta / rawDeltaSeconds
        val hasPlausibleStepCadence =
            (stepDelta >= 2 && stepRatePerSec >= MIN_WALK_STEP_RATE_PER_SEC) ||
                (stepDelta >= 2 && rawDeltaSeconds <= STEP_BURST_MAX_SECONDS)
        val maxPlausibleStepDistance = maxOf(8.0, stepDelta * MAX_METERS_PER_STEP)
        val stepConfirmedSlowWalk = fix.hasStepSensor &&
            hasPlausibleStepCadence &&
            deltaMeters >= MIN_STEP_CONFIRMED_METERS &&
            deltaMeters <= maxPlausibleStepDistance

        // Uncorroborated indoor stationary protection when device has a step sensor
        val isUncorroboratedStationary =
            fix.hasStepSensor && !stepConfirmedSlowWalk && safeSpeedMps < MOVING_SPEED_MPS

        val deadbandMeters = if (isUncorroboratedStationary) {
            maxOf(
                MIN_STATIONARY_UNCORROBORATED_DEADBAND_METERS,
                minOf(MAX_STATIONARY_UNCORROBORATED_DEADBAND_METERS, maxAccuracyMeters * UNCORROBORATED_ACCURACY_MULTIPLIER)
            )
        } else {
            maxOf(
                MIN_STATIONARY_DEADBAND_METERS,
                minOf(MAX_STATIONARY_DEADBAND_METERS, maxAccuracyMeters * DEFAULT_ACCURACY_MULTIPLIER)
            )
        }

        if (deltaMeters < deadbandMeters && !stepConfirmedSlowWalk) {
            pendingMoveCandidate = null
            return Decision(
                creditedDistanceMeters = 0.0,
                accepted = false,
                anchorRelocatedWithoutCredit = false,
                rejectReason = "stationary_drift",
                deltaMetersFromAnchor = deltaMeters,
                rawDeltaSeconds = rawDeltaSeconds,
                anchorTimestampMs = prev.timestampMs
            )
        }

        // Hold-and-confirm for isolated uncorroborated indoor spikes at stationary/low speed:
        // prevents A -> B (+15m bounce, 0 steps) -> A from crediting 30m of fake distance.
        if (isUncorroboratedStationary) {
            val pendingMove = pendingMoveCandidate
            val confirmedBySecondFix = pendingMove != null &&
                pendingMove.timestampMs < fix.timestampMs &&
                haversineMeters(
                    pendingMove.latitude, pendingMove.longitude,
                    fix.latitude, fix.longitude
                ) <= maxOf(10.0, maxAccuracyMeters * 0.75) &&
                haversineMeters(
                    prev.latitude, prev.longitude,
                    fix.latitude, fix.longitude
                ) >= deadbandMeters
            if (!confirmedBySecondFix) {
                pendingMoveCandidate = fix
                return Decision(
                    creditedDistanceMeters = 0.0,
                    accepted = false,
                    anchorRelocatedWithoutCredit = false,
                    rejectReason = "unconfirmed_stationary_bounce",
                    deltaMetersFromAnchor = deltaMeters,
                    rawDeltaSeconds = rawDeltaSeconds,
                    anchorTimestampMs = prev.timestampMs
                )
            }
        }
        pendingMoveCandidate = null

        anchor = fix
        totalDistanceMeters += deltaMeters
        return Decision(
            creditedDistanceMeters = deltaMeters,
            accepted = true,
            anchorRelocatedWithoutCredit = false,
            deltaMetersFromAnchor = deltaMeters,
            rawDeltaSeconds = rawDeltaSeconds,
            anchorTimestampMs = fix.timestampMs
        )
    }

    companion object {
        const val MAX_USABLE_ACCURACY_METERS = 65f
        const val DUPLICATE_COORD_EPSILON_METERS = 0.01

        const val MIN_STATIONARY_DEADBAND_METERS = 3.5
        const val MAX_STATIONARY_DEADBAND_METERS = 25.0
        const val DEFAULT_ACCURACY_MULTIPLIER = 0.65

        const val MIN_STATIONARY_UNCORROBORATED_DEADBAND_METERS = 6.5
        const val MAX_STATIONARY_UNCORROBORATED_DEADBAND_METERS = 30.0
        const val UNCORROBORATED_ACCURACY_MULTIPLIER = 1.15
        const val MOVING_SPEED_MPS = 0.8f

        const val MIN_WALK_STEP_RATE_PER_SEC = 0.4
        const val STEP_BURST_MAX_SECONDS = 6.0
        const val MIN_STEP_CONFIRMED_METERS = 2.0
        const val MAX_METERS_PER_STEP = 1.5

        const val JUMP_DIST_SHORT_METERS = 40.0
        const val JUMP_TIME_SHORT_SECONDS = 3.0
        const val JUMP_DIST_MED_METERS = 180.0
        const val JUMP_TIME_MED_SECONDS = 6.0
        const val JUMP_DIST_LONG_METERS = 350.0
        const val JUMP_TIME_LONG_SECONDS = 15.0
        const val JUMP_SPEED_KMH = 65.0
        const val JUMP_SPEED_MIN_METERS = 20.0
        const val JUMP_RELOCATE_RADIUS_METERS = 35.0
        const val JUMP_OUTAGE_RELOCATE_SECONDS = 20.0

        private const val EARTH_RADIUS_METERS = 6_371_000.0

        fun haversineMeters(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
            if (!lat1.isFinite() || !lon1.isFinite() || !lat2.isFinite() || !lon2.isFinite()) {
                return 0.0
            }
            val dLat = Math.toRadians(lat2 - lat1)
            val dLon = Math.toRadians(lon2 - lon1)
            val rawA = sin(dLat / 2) * sin(dLat / 2) +
                cos(Math.toRadians(lat1)) * cos(Math.toRadians(lat2)) *
                sin(dLon / 2) * sin(dLon / 2)
            val a = rawA.coerceIn(0.0, 1.0)
            val c = 2 * atan2(sqrt(a), sqrt((1.0 - a).coerceAtLeast(0.0)))
            return EARTH_RADIUS_METERS * c
        }
    }
}
