package com.example.tracking

import com.example.data.repository.RaceRepository
import com.example.domain.anticheat.AntiCheatEngine
import com.example.domain.logic.FitnessMetricsCalculator
import com.example.domain.model.AntiCheatEvent
import com.example.domain.model.AntiCheatStatus
import com.example.domain.model.RaceConfiguration
import com.example.domain.model.RaceMode
import com.example.domain.model.RaceParticipationType
import com.example.domain.model.RaceResult
import com.example.domain.model.TrackPoint
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlin.math.roundToInt

enum class TrackingLifecycleState {
    IDLE,
    ACTIVE,
    PAUSED,
    COMPLETED
}

data class LiveTrackingState(
    val lifecycle: TrackingLifecycleState = TrackingLifecycleState.IDLE,
    val configuration: RaceConfiguration? = null,
    val elapsedSeconds: Long = 0L,
    val remainingSeconds: Long = 0L,
    val distanceMeters: Double = 0.0,
    val steps: Int = 0,
    val hasStepSensor: Boolean = true,
    val caloriesBurned: Double = 0.0,
    val currentPaceSecPerKm: Int = 0,
    val currentGpsAccuracyMeters: Float? = null,
    val hasGpsLock: Boolean = false,
    val opponentDistanceMeters: Double = 0.0,
    val routePoints: List<TrackPoint> = emptyList(),
    val suspicionScore: Int = 0,
    val antiCheatStatus: AntiCheatStatus = AntiCheatStatus.VALID,
    val triggeredEvents: List<AntiCheatEvent> = emptyList(),
    val lastCompletedRaceId: Long? = null
) {
    val distanceKm: Double get() = distanceMeters / 1000.0
    val opponentDistanceKm: Double get() = opponentDistanceMeters / 1000.0
}

/**
 * Shared state holder bridging [TrackingForegroundService] (background GPS + sensors)
 * and Jetpack Compose ViewModels. Ensures active races survive screen-off and navigation.
 */
class TrackingSessionManager(
    private val raceRepository: RaceRepository
) {
    private val _state = MutableStateFlow(LiveTrackingState())
    val state: StateFlow<LiveTrackingState> = _state.asStateFlow()

    private var antiCheatEngine: AntiCheatEngine? = null
    private var userWeightKg: Float = FitnessMetricsCalculator.DEFAULT_WEIGHT_KG
    private var opponentTargetSpeedMps: Double = 0.0
    private var lastLocationTimeMs: Long = 0L

    fun beginSession(config: RaceConfiguration, weightKg: Float, hasStepSensor: Boolean) {
        userWeightKg = if (weightKg > 20f) weightKg else FitnessMetricsCalculator.DEFAULT_WEIGHT_KG
        antiCheatEngine = AntiCheatEngine(config.mode)
        lastLocationTimeMs = System.currentTimeMillis()

        // When challenging a friend offline/MVP, set a realistic target pacemaker (~5:50/km -> 2.85 m/s)
        opponentTargetSpeedMps = if (config.participationType == RaceParticipationType.CHALLENGE_FRIEND) {
            2.65
        } else {
            0.0
        }

        val targetDurationSec = if (config.mode == RaceMode.SOLO) 0L else config.durationMinutes * 60L

        _state.value = LiveTrackingState(
            lifecycle = TrackingLifecycleState.ACTIVE,
            configuration = config,
            elapsedSeconds = 0L,
            remainingSeconds = targetDurationSec,
            distanceMeters = 0.0,
            steps = 0,
            hasStepSensor = hasStepSensor,
            caloriesBurned = 0.0,
            currentPaceSecPerKm = 0,
            currentGpsAccuracyMeters = null,
            hasGpsLock = false,
            opponentDistanceMeters = 0.0,
            routePoints = emptyList(),
            suspicionScore = 0,
            antiCheatStatus = AntiCheatStatus.VALID,
            triggeredEvents = emptyList(),
            lastCompletedRaceId = null
        )
    }

    fun setPaused(paused: Boolean) {
        _state.update { current ->
            if (current.lifecycle == TrackingLifecycleState.ACTIVE || current.lifecycle == TrackingLifecycleState.PAUSED) {
                current.copy(
                    lifecycle = if (paused) TrackingLifecycleState.PAUSED else TrackingLifecycleState.ACTIVE
                )
            } else {
                current
            }
        }
    }

    fun onTimerTick(nowMs: Long): Boolean {
        val current = _state.value
        if (current.lifecycle != TrackingLifecycleState.ACTIVE &&
            current.lifecycle != TrackingLifecycleState.PAUSED
        ) {
            return false
        }

        val isPaused = current.lifecycle == TrackingLifecycleState.PAUSED
        val engine = antiCheatEngine
        engine?.checkSignalLossAndPauses(nowMs, isPaused)

        if (isPaused) {
            syncAntiCheatSnapshot(engine)
            return false
        }

        val newElapsed = current.elapsedSeconds + 1L
        val config = current.configuration
        val newRemaining = if (config != null && config.mode != RaceMode.SOLO) {
            (current.remainingSeconds - 1L).coerceAtLeast(0L)
        } else {
            0L
        }

        // Check step-distance consistency every 15 seconds
        if (newElapsed % 15L == 0L) {
            engine?.evaluateStepDistanceConsistency(
                distanceMeters = current.distanceMeters,
                steps = current.steps,
                hasStepSensor = current.hasStepSensor,
                timestampMs = nowMs
            )
        }

        val newPace = FitnessMetricsCalculator.calculatePaceSecPerKm(current.distanceMeters, newElapsed)
        val newOpponentDist = if (opponentTargetSpeedMps > 0.0) {
            current.opponentDistanceMeters + opponentTargetSpeedMps
        } else {
            0.0
        }

        _state.update {
            it.copy(
                elapsedSeconds = newElapsed,
                remainingSeconds = newRemaining,
                currentPaceSecPerKm = newPace,
                opponentDistanceMeters = newOpponentDist,
                suspicionScore = engine?.getCurrentScore() ?: it.suspicionScore,
                antiCheatStatus = engine?.getCurrentStatus() ?: it.antiCheatStatus,
                triggeredEvents = engine?.getEvents() ?: it.triggeredEvents
            )
        }

        // Return true if timed race naturally hit 0 seconds
        return config != null && config.mode != RaceMode.SOLO && newRemaining == 0L
    }

    fun onLocationUpdate(
        latitude: Double,
        longitude: Double,
        accuracyMeters: Float,
        speedMps: Float,
        isMock: Boolean,
        timestampMs: Long
    ) {
        val current = _state.value
        if (current.lifecycle != TrackingLifecycleState.ACTIVE) return

        val engine = antiCheatEngine ?: return
        val evaluation = engine.onLocationUpdate(
            latitude = latitude,
            longitude = longitude,
            accuracyMeters = accuracyMeters,
            reportedSpeedMps = speedMps,
            isMockLocation = isMock,
            timestampMs = timestampMs
        )

        val deltaSeconds = if (lastLocationTimeMs > 0L) {
            ((timestampMs - lastLocationTimeMs) / 1000.0).coerceIn(0.5, 30.0)
        } else {
            2.0
        }
        lastLocationTimeMs = timestampMs

        val addedCalories = if (evaluation.creditedDistanceMeters > 0.0) {
            FitnessMetricsCalculator.estimateCaloriesForSegment(
                distanceDeltaMeters = evaluation.creditedDistanceMeters,
                deltaSeconds = deltaSeconds,
                weightKg = userWeightKg
            )
        } else {
            0.0
        }

        _state.update { state ->
            val updatedDist = state.distanceMeters + evaluation.creditedDistanceMeters
            val updatedPoints = if (evaluation.acceptedPoint != null) {
                // Keep route list bounded cleanly for smooth Canvas rendering
                if (state.routePoints.size >= 1500) {
                    state.routePoints.drop(1) + evaluation.acceptedPoint
                } else {
                    state.routePoints + evaluation.acceptedPoint
                }
            } else {
                state.routePoints
            }

            state.copy(
                distanceMeters = updatedDist,
                caloriesBurned = state.caloriesBurned + addedCalories,
                currentPaceSecPerKm = FitnessMetricsCalculator.calculatePaceSecPerKm(updatedDist, state.elapsedSeconds),
                currentGpsAccuracyMeters = accuracyMeters,
                hasGpsLock = accuracyMeters <= AntiCheatEngine.MAX_USABLE_ACCURACY_METERS,
                routePoints = updatedPoints,
                suspicionScore = engine.getCurrentScore(),
                antiCheatStatus = engine.getCurrentStatus(),
                triggeredEvents = engine.getEvents()
            )
        }
    }

    fun onStepsIncremented(stepDelta: Int) {
        if (stepDelta <= 0) return
        val current = _state.value
        if (current.lifecycle != TrackingLifecycleState.ACTIVE) return

        // Add subtle step-based calorie contribution when walking indoors/between GPS updates
        val stepCalorieBoost = if (!current.hasGpsLock) stepDelta * 0.038 * (userWeightKg / 70.0) else 0.0

        _state.update {
            it.copy(
                steps = it.steps + stepDelta,
                caloriesBurned = it.caloriesBurned + stepCalorieBoost
            )
        }
    }

    fun onAccelerometerSample(x: Float, y: Float, z: Float, timestampMs: Long) {
        val current = _state.value
        if (current.lifecycle != TrackingLifecycleState.ACTIVE) return

        val recentPoints = current.routePoints.takeLast(6)
        val recentMove = if (recentPoints.size >= 2) {
            AntiCheatEngine.haversineMeters(
                recentPoints.first().latitude, recentPoints.first().longitude,
                recentPoints.last().latitude, recentPoints.last().longitude
            )
        } else {
            0.0
        }

        val engine = antiCheatEngine ?: return
        engine.onAccelerometerSample(x, y, z, timestampMs, recentMove)
        syncAntiCheatSnapshot(engine)
    }

    suspend fun finishAndSaveRace(): Long? {
        val current = _state.value
        val config = current.configuration ?: return null
        if (current.lifecycle == TrackingLifecycleState.IDLE ||
            current.lifecycle == TrackingLifecycleState.COMPLETED
        ) {
            return current.lastCompletedRaceId
        }

        val nowMs = System.currentTimeMillis()
        val engine = antiCheatEngine
        engine?.evaluateStepDistanceConsistency(
            distanceMeters = current.distanceMeters,
            steps = current.steps,
            hasStepSensor = current.hasStepSensor,
            timestampMs = nowMs
        )

        val finalScore = engine?.getCurrentScore() ?: current.suspicionScore
        val finalStatus = engine?.getCurrentStatus() ?: current.antiCheatStatus
        val finalEvents = engine?.getEvents() ?: current.triggeredEvents

        val didWin = when {
            finalStatus == AntiCheatStatus.INVALIDATED -> false
            config.participationType == RaceParticipationType.CHALLENGE_FRIEND ->
                current.distanceMeters >= current.opponentDistanceMeters
            else -> null
        }

        val title = when (config.mode) {
            RaceMode.SPRINT -> "${config.durationMinutes}-Min Sprint"
            RaceMode.ENDURANCE -> "24h Endurance Challenge"
            RaceMode.SOLO -> if (config.isFriendlyMode && config.opponentName.isNotBlank()) {
                "Friendly Run w/ ${config.opponentName}"
            } else {
                "Solo Run"
            }
        }

        val result = RaceResult(
            title = title,
            mode = config.mode,
            participationType = config.participationType,
            durationMinutes = config.durationMinutes,
            elapsedSeconds = current.elapsedSeconds.coerceAtLeast(1L),
            distanceMeters = ((current.distanceMeters * 10.0).roundToInt()) / 10.0,
            steps = current.steps,
            caloriesBurned = current.caloriesBurned,
            avgPaceSecPerKm = FitnessMetricsCalculator.calculatePaceSecPerKm(
                current.distanceMeters,
                current.elapsedSeconds
            ),
            opponentName = config.opponentName.takeIf { it.isNotBlank() },
            opponentDistanceMeters = if (config.participationType == RaceParticipationType.CHALLENGE_FRIEND) {
                current.opponentDistanceMeters
            } else null,
            didWin = didWin,
            suspicionScore = finalScore,
            antiCheatStatus = finalStatus,
            triggeredEvents = finalEvents,
            routePoints = current.routePoints,
            timestampMs = nowMs,
            isFriendly = config.isFriendlyMode
        )

        val savedId = raceRepository.saveRaceResult(result)
        _state.update {
            it.copy(
                lifecycle = TrackingLifecycleState.COMPLETED,
                suspicionScore = finalScore,
                antiCheatStatus = finalStatus,
                triggeredEvents = finalEvents,
                lastCompletedRaceId = savedId
            )
        }
        return savedId
    }

    fun resetToIdle() {
        antiCheatEngine = null
        _state.value = LiveTrackingState()
    }

    private fun syncAntiCheatSnapshot(engine: AntiCheatEngine?) {
        engine ?: return
        val newScore = engine.getCurrentScore()
        if (newScore != _state.value.suspicionScore) {
            _state.update {
                it.copy(
                    suspicionScore = newScore,
                    antiCheatStatus = engine.getCurrentStatus(),
                    triggeredEvents = engine.getEvents()
                )
            }
        }
    }
}
