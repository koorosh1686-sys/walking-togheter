package com.example.domain.model

enum class RaceMode(val displayName: String) {
    SPRINT("Sprint"),
    ENDURANCE("Endurance 24h"),
    SOLO("Solo / Friendly")
}

enum class RaceParticipationType(val displayName: String, val subtitle: String) {
    SOLO("Solo", "Race against yourself"),
    CHALLENGE_FRIEND("Challenge Friend", "Invite a friend to race")
}

enum class AntiCheatStatus(val label: String, val summary: String) {
    VALID("Valid", "Verified clean activity"),
    SLIGHTLY_SUSPICIOUS("Slightly Suspicious", "Saved with review flag"),
    NEEDS_MANUAL_REVIEW("Needs Manual Review", "High anomaly score detected"),
    INVALIDATED("Invalidated", "Result disqualified by anti-cheat")
}

data class AntiCheatEvent(
    val timestampMs: Long,
    val ruleName: String,
    val description: String,
    val points: Int
)

data class TrackPoint(
    val latitude: Double,
    val longitude: Double,
    val timestampMs: Long,
    val speedMps: Float,
    val accuracyMeters: Float
)

/**
 * Immutable telemetry snapshot captured at the exact instant a GPS fix arrives.
 * Carries a permanent [clientSampleId] so network retries are strictly idempotent and
 * exact per-fix [stepsAtCapture] so server-side slow-walk confirmation uses real step deltas.
 */
data class CapturedTelemetrySample(
    val clientSampleId: String,
    val timestampMs: Long,
    val latitude: Double,
    val longitude: Double,
    val accuracyMeters: Float,
    val speedMps: Float,
    val distanceMetersAtCapture: Double,
    val stepsAtCapture: Int,
    val caloriesAtCapture: Double,
    val accelerationMagnitude: Float,
    val gyroMagnitudeRadPerSec: Float?,
    val hasStepSensor: Boolean,
    val hasGyroSensor: Boolean,
    val isMock: Boolean,
    val clientSuspicionScore: Int
)

data class RaceConfiguration(
    val mode: RaceMode,
    val durationMinutes: Int,
    val participationType: RaceParticipationType,
    val opponentName: String = "",
    val inviteCode: String = "",
    val isFriendlyMode: Boolean = false,
    val multiplayerRoomId: String? = null,
    val roomName: String = ""
)

data class RaceResult(
    val id: Long = 0L,
    val title: String,
    val mode: RaceMode,
    val participationType: RaceParticipationType,
    val durationMinutes: Int,
    val elapsedSeconds: Long,
    val distanceMeters: Double,
    val steps: Int,
    val caloriesBurned: Double,
    val avgPaceSecPerKm: Int,
    val opponentName: String?,
    val opponentDistanceMeters: Double?,
    val didWin: Boolean?,
    val suspicionScore: Int,
    val antiCheatStatus: AntiCheatStatus,
    val triggeredEvents: List<AntiCheatEvent>,
    val routePoints: List<TrackPoint>,
    val timestampMs: Long,
    val isFriendly: Boolean = false
) {
    val distanceKm: Double get() = distanceMeters / 1000.0
    val opponentDistanceKm: Double? get() = opponentDistanceMeters?.div(1000.0)
}

data class LevelProgress(
    val level: Int,
    val totalDistanceKm: Double,
    val currentLevelStartKm: Double,
    val nextLevelTargetKm: Double,
    val progressFraction: Float
)
