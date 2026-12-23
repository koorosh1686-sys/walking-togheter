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
import android.util.Log
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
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

    private val stateLock = Any()
    private val finishMutex = Mutex()
    private var antiCheatEngine: AntiCheatEngine? = null
    private var userWeightKg: Float = FitnessMetricsCalculator.DEFAULT_WEIGHT_KG
    private var opponentTargetSpeedMps: Double = 0.0
    private var lastLocationTimeMs: Long = 0L

    fun beginSession(config: RaceConfiguration, weightKg: Float, hasStepSensor: Boolean) {
        val targetDurationSec = if (config.mode == RaceMode.SOLO) 0L else config.durationMinutes * 60L
        synchronized(stateLock) {
            userWeightKg = if (weightKg > 20f) weightKg else FitnessMetricsCalculator.DEFAULT_WEIGHT_KG
            antiCheatEngine = AntiCheatEngine(config.mode)
            lastLocationTimeMs = System.currentTimeMillis()

            // When challenging a friend offline/MVP, set a realistic target pacemaker (~5:50/km -> 2.65 m/s)
            opponentTargetSpeedMps = if (config.participationType == RaceParticipationType.CHALLENGE_FRIEND && !config.isFriendlyMode) {
                2.65
            } else {
                0.0
            }
        }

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
        if (!paused) {
            synchronized(stateLock) {
                lastLocationTimeMs = System.currentTimeMillis()
            }
        }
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
        val newElapsed: Long
        val newRemaining: Long
        val newOpponentDist: Double
        val score: Int
        val status: AntiCheatStatus
        val events: List<AntiCheatEvent>

        synchronized(stateLock) {
            val engine = antiCheatEngine
            engine?.checkSignalLossAndPauses(nowMs, isPaused)

            if (isPaused) {
                score = engine?.getCurrentScore() ?: current.suspicionScore
                status = engine?.getCurrentStatus() ?: current.antiCheatStatus
                events = engine?.getEvents() ?: current.triggeredEvents
                if (score != current.suspicionScore) {
                    _state.update {
                        it.copy(suspicionScore = score, antiCheatStatus = status, triggeredEvents = events)
                    }
                }
                return false
            }

            newElapsed = current.elapsedSeconds + 1L
            val config = current.configuration
            newRemaining = if (config != null && config.mode != RaceMode.SOLO) {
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

            newOpponentDist = if (opponentTargetSpeedMps > 0.0) {
                current.opponentDistanceMeters + opponentTargetSpeedMps
            } else {
                0.0
            }

            score = engine?.getCurrentScore() ?: current.suspicionScore
            status = engine?.getCurrentStatus() ?: current.antiCheatStatus
            events = engine?.getEvents() ?: current.triggeredEvents
        }

        val newPace = FitnessMetricsCalculator.calculatePaceSecPerKm(current.distanceMeters, newElapsed)
        val config = current.configuration

        _state.update {
            it.copy(
                elapsedSeconds = newElapsed,
                remainingSeconds = newRemaining,
                currentPaceSecPerKm = newPace,
                opponentDistanceMeters = newOpponentDist,
                suspicionScore = score,
                antiCheatStatus = status,
                triggeredEvents = events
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

        val (evaluation, addedCalories, score, status, events) = synchronized(stateLock) {
            val engine = antiCheatEngine ?: return
            val eval = engine.onLocationUpdate(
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

            val cal = if (eval.creditedDistanceMeters > 0.0) {
                FitnessMetricsCalculator.estimateCaloriesForSegment(
                    distanceDeltaMeters = eval.creditedDistanceMeters,
                    deltaSeconds = deltaSeconds,
                    weightKg = userWeightKg
                )
            } else {
                0.0
            }
            LocationSnapshot(eval, cal, engine.getCurrentScore(), engine.getCurrentStatus(), engine.getEvents())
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
                suspicionScore = score,
                antiCheatStatus = status,
                triggeredEvents = events
            )
        }
    }

    fun onStepsIncremented(stepDelta: Int) {
        if (stepDelta <= 0) return
        val current = _state.value
        if (current.lifecycle != TrackingLifecycleState.ACTIVE) return

        val weight = synchronized(stateLock) { userWeightKg }
        // Add subtle step-based calorie contribution when walking indoors/between GPS updates
        val stepCalorieBoost = if (!current.hasGpsLock) stepDelta * 0.038 * (weight / 70.0) else 0.0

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

        val (score, status, events) = synchronized(stateLock) {
            val engine = antiCheatEngine ?: return
            engine.onAccelerometerSample(x, y, z, timestampMs, recentMove)
            Triple(engine.getCurrentScore(), engine.getCurrentStatus(), engine.getEvents())
        }
        if (score != current.suspicionScore) {
            _state.update {
                it.copy(
                    suspicionScore = score,
                    antiCheatStatus = status,
                    triggeredEvents = events
                )
            }
        }
    }

    suspend fun finishAndSaveRace(): Long? = finishMutex.withLock {
        val current = _state.value
        val config = current.configuration ?: return@withLock null
        if (current.lifecycle == TrackingLifecycleState.IDLE ||
            current.lifecycle == TrackingLifecycleState.COMPLETED
        ) {
            return@withLock current.lastCompletedRaceId
        }

        val nowMs = System.currentTimeMillis()
        val (finalScore, finalStatus, finalEvents) = synchronized(stateLock) {
            val engine = antiCheatEngine
            engine?.evaluateStepDistanceConsistency(
                distanceMeters = current.distanceMeters,
                steps = current.steps,
                hasStepSensor = current.hasStepSensor,
                timestampMs = nowMs
            )
            Triple(
                engine?.getCurrentScore() ?: current.suspicionScore,
                engine?.getCurrentStatus() ?: current.antiCheatStatus,
                engine?.getEvents() ?: current.triggeredEvents
            )
        }

        val didWin = when {
            config.mode == RaceMode.SOLO || config.isFriendlyMode -> null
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
            opponentDistanceMeters = if (config.participationType == RaceParticipationType.CHALLENGE_FRIEND && !config.isFriendlyMode) {
                current.opponentDistanceMeters
            } else null,
            didWin = didWin,
            suspicionScore = finalScore,
            antiCheatStatus = finalStatus,
            triggeredEvents = finalEvents,
            routePoints = current.routePoints,
            timestampMs = nowMs,
            isFriendly = config.isFriendlyMode || config.mode == RaceMode.SOLO
        )

        val savedId = try {
            raceRepository.saveRaceResult(result)
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: Exception) {
            Log.e(TAG, "Failed to persist race result: ${e.message}")
            null
        }

        _state.update {
            it.copy(
                lifecycle = TrackingLifecycleState.COMPLETED,
                suspicionScore = finalScore,
                antiCheatStatus = finalStatus,
                triggeredEvents = finalEvents,
                lastCompletedRaceId = savedId
            )
        }
        savedId
    }

    fun resetToIdle() {
        synchronized(stateLock) {
            antiCheatEngine = null
        }
        _state.value = LiveTrackingState()
    }

    private data class LocationSnapshot(
        val evaluation: com.example.domain.anticheat.LocationEvaluation,
        val addedCalories: Double,
        val score: Int,
        val status: AntiCheatStatus,
        val events: List<AntiCheatEvent>
    )

    companion object {
        private const val TAG = "TrackingSessionMgr"
    }
}
