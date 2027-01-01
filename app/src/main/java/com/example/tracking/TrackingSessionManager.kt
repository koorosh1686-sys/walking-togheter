package com.example.tracking

import com.example.data.remote.ServerClock
import com.example.data.repository.RaceRepository
import com.example.domain.anticheat.AntiCheatEngine
import com.example.domain.logic.FitnessMetricsCalculator
import com.example.domain.model.AntiCheatEvent
import com.example.domain.model.AntiCheatStatus
import com.example.domain.model.CapturedTelemetrySample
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
import java.util.UUID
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
    val serverAcceptedDistanceMeters: Double? = null,
    val steps: Int = 0,
    val hasStepSensor: Boolean = true,
    val hasGyroscope: Boolean = false,
    val lastGyroMagnitudeRadPerSec: Float = 0f,
    val caloriesBurned: Double = 0.0,
    val currentPaceSecPerKm: Int = 0,
    val currentGpsAccuracyMeters: Float? = null,
    val hasGpsLock: Boolean = false,
    val opponentDistanceMeters: Double = 0.0,
    val routePoints: List<TrackPoint> = emptyList(),
    val suspicionScore: Int = 0,
    val antiCheatStatus: AntiCheatStatus = AntiCheatStatus.VALID,
    val triggeredEvents: List<AntiCheatEvent> = emptyList(),
    val lastCompletedRaceId: Long? = null,
    val lastCompletedMultiplayerRoomId: String? = null,
    val multiplayerRoomId: String? = null,
    val startedAtServerMs: Long? = null,
    val endedAtServerMs: Long? = null,
    val lastAccelerationMagnitude: Float = 9.81f,
    val lastLocationSpeedKmh: Double = 0.0,
    val lastLocationIsMock: Boolean = false,
    val multiplayerTimerExpired: Boolean = false,
    val rejectedFixesCount: Int = 0,
    val gpsError: String? = null
) {
    val distanceKm: Double get() = distanceMeters / 1000.0
    val opponentDistanceKm: Double get() = opponentDistanceMeters / 1000.0
    val isMultiplayer: Boolean get() = !multiplayerRoomId.isNullOrBlank()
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
    private var lastSeenFixTimeMs: Long = 0L
    private var lastAcceptedAnchorTimeMs: Long = 0L
    private var lastCreditedStepsSnapshot: Int = 0
    private var authSteps: Int = 0
    private var lastEnqueuedSteps: Int = 0
    private var authDistanceMeters: Double = 0.0
    private var authCaloriesBurned: Double = 0.0
    private var authHasStepSensor: Boolean = true
    private var authHasGyroscope: Boolean = false
    private var authLastAccelMag: Float = 9.81f
    private var authLastGyroMag: Float = 0f
    private var authHasGpsLock: Boolean = false
    private var loggedFirstGpsFix: Boolean = false
    private var loggedFirstStepDelta: Boolean = false
    private var droppedTelemetrySamplesCount: Int = 0
    private val recentRouteRing = ArrayDeque<TrackPoint>(6)
    private var authoritativeStartedAtMs: Long? = null
    private var authoritativeEndedAtMs: Long? = null
    private val telemetryQueue = ArrayDeque<CapturedTelemetrySample>()

    fun drainNewTelemetrySamples(maxCount: Int = 60): List<CapturedTelemetrySample> {
        synchronized(stateLock) {
            if (telemetryQueue.isEmpty()) return emptyList()
            val out = ArrayList<CapturedTelemetrySample>(minOf(maxCount, telemetryQueue.size))
            while (telemetryQueue.isNotEmpty() && out.size < maxCount) {
                out.add(telemetryQueue.removeFirst())
            }
            return out
        }
    }

    fun beginSession(config: RaceConfiguration, weightKg: Float, hasStepSensor: Boolean) {
        val targetDurationSec = if (config.mode == RaceMode.SOLO) 0L else config.durationMinutes * 60L
        synchronized(stateLock) {
            userWeightKg = if (weightKg > 20f) weightKg else FitnessMetricsCalculator.DEFAULT_WEIGHT_KG
            antiCheatEngine = AntiCheatEngine(config.mode)
            lastSeenFixTimeMs = 0L
            lastAcceptedAnchorTimeMs = 0L
            lastCreditedStepsSnapshot = 0
            authSteps = 0
            lastEnqueuedSteps = 0
            authDistanceMeters = 0.0
            authCaloriesBurned = 0.0
            authHasStepSensor = hasStepSensor
            authHasGyroscope = false
            authLastAccelMag = 9.81f
            authLastGyroMag = 0f
            authHasGpsLock = false
            loggedFirstGpsFix = false
            loggedFirstStepDelta = false
            droppedTelemetrySamplesCount = 0
            recentRouteRing.clear()
            authoritativeStartedAtMs = null
            authoritativeEndedAtMs = null
            opponentTargetSpeedMps = 0.0
            telemetryQueue.clear()
        }
        DiagnosticLog.info("Session", "beginSession mode=${config.mode} durationMin=${config.durationMinutes} hasStepSensor=$hasStepSensor weightKg=$weightKg")

        _state.value = LiveTrackingState(
            lifecycle = TrackingLifecycleState.ACTIVE,
            configuration = config,
            elapsedSeconds = 0L,
            remainingSeconds = targetDurationSec,
            distanceMeters = 0.0,
            serverAcceptedDistanceMeters = null,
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
            lastCompletedRaceId = null,
            multiplayerRoomId = config.multiplayerRoomId,
            startedAtServerMs = null,
            endedAtServerMs = null,
            lastAccelerationMagnitude = 9.81f,
            lastLocationSpeedKmh = 0.0,
            lastLocationIsMock = false,
            multiplayerTimerExpired = false,
            rejectedFixesCount = 0,
            gpsError = null
        )
    }

    /**
     * Starts real GPS + sensor tracking for a server-authoritative multiplayer room.
     * Strictly idempotent so reconnects or duplicate socket events never reset distance
     * or spawn a duplicate tracking session.
     */
    fun beginMultiplayerSession(
        roomId: String,
        roomName: String,
        durationMinutes: Int,
        weightKg: Float,
        hasStepSensor: Boolean,
        startedAtMs: Long? = null,
        endedAtMs: Long? = null,
        raceType: String = "sprint",
        initialServerDistanceMeters: Double = 0.0,
        initialServerSteps: Int = 0,
        initialServerCalories: Double = 0.0
    ): Boolean {
        if (roomId.isBlank()) return false
        val existing = _state.value
        if (existing.multiplayerRoomId == roomId &&
            (existing.lifecycle == TrackingLifecycleState.ACTIVE || existing.lifecycle == TrackingLifecycleState.PAUSED)
        ) {
            syncMultiplayerTimestamps(roomId, startedAtMs, endedAtMs)
            return false
        }

        val resolvedDurationMin = durationMinutes.coerceAtLeast(1)
        val totalDurationSec = resolvedDurationMin * 60L
        val (initialElapsedSec, initialRemainingSec) = if (startedAtMs != null) {
            ServerClock.computeRaceClock(
                startedAtMs = startedAtMs,
                endedAtMs = endedAtMs,
                durationMinutes = resolvedDurationMin
            )
        } else {
            0L to totalDurationSec
        }

        val mode = if (raceType.equals("endurance", ignoreCase = true) || resolvedDurationMin >= 24 * 60) {
            RaceMode.ENDURANCE
        } else {
            RaceMode.SPRINT
        }

        val config = RaceConfiguration(
            mode = mode,
            durationMinutes = resolvedDurationMin,
            participationType = RaceParticipationType.CHALLENGE_FRIEND,
            multiplayerRoomId = roomId,
            roomName = roomName
        )

        val safeInitDist = if (initialServerDistanceMeters.isFinite() && initialServerDistanceMeters >= 0.0) {
            initialServerDistanceMeters
        } else {
            0.0
        }
        val safeInitSteps = initialServerSteps.coerceAtLeast(0)
        val safeInitCalories = if (initialServerCalories.isFinite() && initialServerCalories >= 0.0) {
            initialServerCalories
        } else {
            0.0
        }

        synchronized(stateLock) {
            userWeightKg = if (weightKg > 20f) weightKg else FitnessMetricsCalculator.DEFAULT_WEIGHT_KG
            antiCheatEngine = AntiCheatEngine(config.mode).apply {
                syncCanonicalDistance(safeInitDist)
            }
            lastSeenFixTimeMs = 0L
            lastAcceptedAnchorTimeMs = 0L
            lastCreditedStepsSnapshot = safeInitSteps
            authSteps = safeInitSteps
            lastEnqueuedSteps = safeInitSteps
            authDistanceMeters = safeInitDist
            authCaloriesBurned = safeInitCalories
            authHasStepSensor = hasStepSensor
            authHasGyroscope = false
            authLastAccelMag = 9.81f
            authLastGyroMag = 0f
            authHasGpsLock = false
            loggedFirstGpsFix = false
            loggedFirstStepDelta = false
            droppedTelemetrySamplesCount = 0
            recentRouteRing.clear()
            authoritativeStartedAtMs = startedAtMs
            authoritativeEndedAtMs = endedAtMs ?: startedAtMs?.plus(totalDurationSec * 1000L)
            opponentTargetSpeedMps = 0.0
            telemetryQueue.clear()
        }
        DiagnosticLog.info(
            "Session",
            "beginMultiplayerSession roomId=$roomId raceType=$raceType durationMin=$resolvedDurationMin hasStepSensor=$hasStepSensor initDistM=$safeInitDist initSteps=$safeInitSteps initCal=$safeInitCalories startedAtMs=$startedAtMs endedAtMs=$endedAtMs"
        )

        _state.value = LiveTrackingState(
            lifecycle = TrackingLifecycleState.ACTIVE,
            configuration = config,
            elapsedSeconds = initialElapsedSec,
            remainingSeconds = initialRemainingSec,
            distanceMeters = safeInitDist,
            serverAcceptedDistanceMeters = safeInitDist,
            steps = safeInitSteps,
            hasStepSensor = hasStepSensor,
            caloriesBurned = safeInitCalories,
            currentPaceSecPerKm = FitnessMetricsCalculator.calculatePaceSecPerKm(safeInitDist, initialElapsedSec),
            currentGpsAccuracyMeters = null,
            hasGpsLock = false,
            opponentDistanceMeters = 0.0,
            routePoints = emptyList(),
            suspicionScore = 0,
            antiCheatStatus = AntiCheatStatus.VALID,
            triggeredEvents = emptyList(),
            lastCompletedRaceId = null,
            multiplayerRoomId = roomId,
            startedAtServerMs = startedAtMs,
            endedAtServerMs = endedAtMs ?: startedAtMs?.plus(totalDurationSec * 1000L),
            lastAccelerationMagnitude = 9.81f,
            lastLocationSpeedKmh = 0.0,
            lastLocationIsMock = false,
            multiplayerTimerExpired = false,
            rejectedFixesCount = 0,
            gpsError = null
        )
        return true
    }

    /**
     * Hydrates missing authoritative server timestamps on reconnect without resetting
     * tracking state or shifting an already-established `startedAtServerMs`.
     */
    fun syncMultiplayerTimestamps(
        roomId: String,
        startedAtMs: Long?,
        endedAtMs: Long?
    ) {
        if (roomId.isBlank() || _state.value.multiplayerRoomId != roomId) return
        val totalDurationMin = _state.value.configuration?.durationMinutes ?: return
        var changed = false
        val newStart: Long?
        val newEnd: Long?
        synchronized(stateLock) {
            if (authoritativeStartedAtMs == null && startedAtMs != null) {
                authoritativeStartedAtMs = startedAtMs
                changed = true
            }
            if (authoritativeEndedAtMs == null) {
                authoritativeEndedAtMs = endedAtMs
                    ?: authoritativeStartedAtMs?.plus(totalDurationMin * 60_000L)
                if (authoritativeEndedAtMs != null) changed = true
            }
            newStart = authoritativeStartedAtMs
            newEnd = authoritativeEndedAtMs
        }
        if (changed && newStart != null) {
            val (elapsed, remaining) = ServerClock.computeRaceClock(newStart, newEnd, totalDurationMin)
            _state.update {
                it.copy(
                    startedAtServerMs = newStart,
                    endedAtServerMs = newEnd,
                    elapsedSeconds = elapsed,
                    remainingSeconds = remaining
                )
            }
        }
    }

    /**
     * Reconciles UI displayed distance with the server-recomputed authoritative distance
     * so stationary GPS drift cannot diverge from official race standings.
     */
    fun reconcileServerProgress(
        roomId: String,
        validatedDistanceMeters: Double,
        serverSteps: Int? = null,
        serverCalories: Double? = null
    ) {
        if (roomId.isBlank() || !validatedDistanceMeters.isFinite() || validatedDistanceMeters < 0.0) return
        synchronized(stateLock) {
            if (_state.value.multiplayerRoomId != roomId) return
            authDistanceMeters = validatedDistanceMeters
            antiCheatEngine?.syncCanonicalDistance(validatedDistanceMeters)
            if (serverSteps != null && serverSteps >= 0) {
                authSteps = maxOf(authSteps, serverSteps)
            }
            if (serverCalories != null && serverCalories.isFinite() && serverCalories >= 0.0) {
                authCaloriesBurned = maxOf(authCaloriesBurned, serverCalories)
            }
        }
        _state.update { current ->
            if (current.multiplayerRoomId != roomId) return@update current
            val reconciledSteps = if (serverSteps != null && serverSteps >= 0) {
                maxOf(current.steps, serverSteps)
            } else {
                current.steps
            }
            val reconciledCalories = if (serverCalories != null && serverCalories.isFinite() && serverCalories >= 0.0) {
                maxOf(current.caloriesBurned, serverCalories)
            } else {
                current.caloriesBurned
            }
            current.copy(
                distanceMeters = validatedDistanceMeters,
                serverAcceptedDistanceMeters = validatedDistanceMeters,
                steps = reconciledSteps,
                caloriesBurned = reconciledCalories,
                currentPaceSecPerKm = FitnessMetricsCalculator.calculatePaceSecPerKm(
                    validatedDistanceMeters,
                    current.elapsedSeconds
                )
            )
        }
    }

    fun setGpsError(message: String?) {
        _state.update { it.copy(gpsError = message) }
    }

    /**
     * Updates whether step counting is actively permitted/available mid-session without
     * resetting recorded distance, steps, calories, or anti-cheat state.
     */
    fun updateStepSensorAvailability(hasStepSensor: Boolean) {
        synchronized(stateLock) {
            authHasStepSensor = hasStepSensor
        }
        _state.update { current ->
            if (current.hasStepSensor == hasStepSensor) current else current.copy(hasStepSensor = hasStepSensor)
        }
        DiagnosticLog.info("Sensor", "updateStepSensorAvailability hasStepSensor=$hasStepSensor")
    }

    fun markMultiplayerCompleted(roomId: String? = null) {
        _state.update { current ->
            val completedId = roomId ?: current.multiplayerRoomId ?: current.lastCompletedMultiplayerRoomId
            current.copy(
                lifecycle = TrackingLifecycleState.COMPLETED,
                multiplayerRoomId = null,
                lastCompletedMultiplayerRoomId = completedId,
                multiplayerTimerExpired = false,
                gpsError = null
            )
        }
        synchronized(stateLock) {
            telemetryQueue.clear()
        }
    }

    fun setPaused(paused: Boolean) {
        if (!paused) {
            synchronized(stateLock) {
                // Keep lastSeenFixTimeMs/lastAcceptedAnchorTimeMs unchanged so the first real
                // GPS fix after resume is never blocked by a synthetic wall-clock floor.
                lastCreditedStepsSnapshot = authSteps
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

            val config = current.configuration
            val serverStartMs = authoritativeStartedAtMs
            val serverEndMs = authoritativeEndedAtMs
            if (current.isMultiplayer && serverStartMs != null && config != null) {
                // Compute directly from immutable server timestamps via monotonic ServerClock
                val clockNow = if (nowMs > 0L) nowMs else ServerClock.nowMs()
                val pair = ServerClock.computeRaceClock(
                    startedAtMs = serverStartMs,
                    endedAtMs = serverEndMs,
                    durationMinutes = config.durationMinutes,
                    referenceNowMs = clockNow
                )
                newElapsed = pair.first
                newRemaining = pair.second
            } else {
                newElapsed = current.elapsedSeconds + 1L
                newRemaining = if (config != null && config.mode != RaceMode.SOLO) {
                    (current.remainingSeconds - 1L).coerceAtLeast(0L)
                } else {
                    0L
                }
            }

            // Check step-distance consistency every 15 seconds using atomic counters
            if (newElapsed > 0L && newElapsed % 15L == 0L) {
                engine?.evaluateStepDistanceConsistency(
                    distanceMeters = authDistanceMeters,
                    steps = authSteps,
                    hasStepSensor = authHasStepSensor,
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

        val hasStartedOnServer = !current.isMultiplayer ||
            (authoritativeStartedAtMs != null && nowMs >= (authoritativeStartedAtMs ?: 0L))
        val hitZero = hasStartedOnServer &&
            config != null &&
            config.mode != RaceMode.SOLO &&
            newRemaining == 0L
        if (hitZero && current.isMultiplayer) {
            _state.update { it.copy(multiplayerTimerExpired = true) }
            return false
        }
        // Return true if timed solo/local race naturally hit 0 seconds
        return hitZero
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

        // Do not credit distance or capture telemetry during server countdown before race starts
        val startGateMs = synchronized(stateLock) { authoritativeStartedAtMs }
        if (current.isMultiplayer && startGateMs != null && timestampMs < startGateMs) {
            return
        }

        val (evaluation, addedCalories, score, status, events, snapshotDist, snapshotCal) = synchronized(stateLock) {
            val engine = antiCheatEngine ?: return
            if (lastSeenFixTimeMs > 0L && timestampMs <= lastSeenFixTimeMs) {
                return
            }
            val recentStepDelta = (authSteps - lastCreditedStepsSnapshot).coerceAtLeast(0)
            val eval = engine.onLocationUpdate(
                latitude = latitude,
                longitude = longitude,
                accuracyMeters = accuracyMeters,
                reportedSpeedMps = speedMps,
                isMockLocation = isMock,
                timestampMs = timestampMs,
                hasStepSensor = authHasStepSensor,
                recentStepDelta = recentStepDelta,
                totalSteps = authSteps
            )

            // Calorie span uses the exact accepted anchor timestamp (never shifted by rejected drift fixes)
            val deltaSeconds = if (lastAcceptedAnchorTimeMs > 0L) {
                ((timestampMs - lastAcceptedAnchorTimeMs) / 1000.0).coerceIn(0.5, 60.0)
            } else {
                2.0
            }
            val validForQueue = latitude.isFinite() && longitude.isFinite() &&
                latitude in -90.0..90.0 && longitude in -180.0..180.0 &&
                accuracyMeters.isFinite() && accuracyMeters > 0f &&
                accuracyMeters <= AntiCheatEngine.MAX_USABLE_ACCURACY_METERS

            if (eval.rejectReason != "invalid_coordinates" &&
                eval.rejectReason != "duplicate_or_out_of_order_timestamp"
            ) {
                lastSeenFixTimeMs = timestampMs
            }
            if (eval.acceptedPoint != null || eval.anchorRelocated) {
                lastAcceptedAnchorTimeMs = timestampMs
            }
            if (eval.creditedDistanceMeters > 0.0) {
                lastCreditedStepsSnapshot = authSteps
            }

            val cal = if (eval.creditedDistanceMeters > 0.0) {
                FitnessMetricsCalculator.estimateCaloriesForSegment(
                    distanceDeltaMeters = eval.creditedDistanceMeters,
                    deltaSeconds = deltaSeconds,
                    weightKg = userWeightKg
                )
            } else {
                0.0
            }

            authDistanceMeters += eval.creditedDistanceMeters
            authCaloriesBurned += cal
            authHasGpsLock = accuracyMeters.isFinite() && accuracyMeters > 0f &&
                accuracyMeters <= AntiCheatEngine.MAX_USABLE_ACCURACY_METERS

            if (eval.acceptedPoint != null) {
                if (recentRouteRing.size >= 6) recentRouteRing.removeFirst()
                recentRouteRing.addLast(eval.acceptedPoint)
            }

            if (current.isMultiplayer && validForQueue) {
                val safeSteps = maxOf(lastEnqueuedSteps, authSteps.coerceAtLeast(0))
                lastEnqueuedSteps = safeSteps
                val sample = CapturedTelemetrySample(
                    clientSampleId = UUID.randomUUID().toString(),
                    timestampMs = timestampMs,
                    latitude = latitude,
                    longitude = longitude,
                    accuracyMeters = accuracyMeters,
                    speedMps = if (speedMps.isFinite() && speedMps >= 0f) speedMps else 0f,
                    distanceMetersAtCapture = authDistanceMeters.coerceAtLeast(0.0),
                    stepsAtCapture = safeSteps,
                    caloriesAtCapture = authCaloriesBurned.coerceAtLeast(0.0),
                    accelerationMagnitude = authLastAccelMag,
                    gyroMagnitudeRadPerSec = if (authHasGyroscope) authLastGyroMag else null,
                    hasStepSensor = authHasStepSensor,
                    hasGyroSensor = authHasGyroscope,
                    isMock = isMock,
                    clientSuspicionScore = engine.getCurrentScore()
                )
                enqueueTelemetryWithCompaction(sample)
            }

            LocationSnapshot(
                eval, cal, engine.getCurrentScore(), engine.getCurrentStatus(), engine.getEvents(),
                authDistanceMeters, authCaloriesBurned
            )
        }

        val isUsableFix = accuracyMeters.isFinite() && accuracyMeters > 0f &&
            accuracyMeters <= AntiCheatEngine.MAX_USABLE_ACCURACY_METERS
        val shouldLogFirstFix = synchronized(stateLock) {
            if (!loggedFirstGpsFix) {
                loggedFirstGpsFix = true
                true
            } else {
                false
            }
        }
        if (shouldLogFirstFix) {
            DiagnosticLog.info(
                "GPS",
                "firstFix accuracyM=$accuracyMeters usable=$isUsableFix isMock=$isMock rejectReason=${evaluation.rejectReason} creditedM=${evaluation.creditedDistanceMeters}"
            )
        }

        _state.update { state ->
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
            val updatedRejects = if (evaluation.rejectReason != null) {
                state.rejectedFixesCount + 1
            } else {
                state.rejectedFixesCount
            }

            state.copy(
                distanceMeters = snapshotDist,
                caloriesBurned = snapshotCal,
                currentPaceSecPerKm = FitnessMetricsCalculator.calculatePaceSecPerKm(snapshotDist, state.elapsedSeconds),
                currentGpsAccuracyMeters = accuracyMeters,
                hasGpsLock = isUsableFix,
                routePoints = updatedPoints,
                suspicionScore = score,
                antiCheatStatus = status,
                triggeredEvents = events,
                lastLocationSpeedKmh = if (speedMps.isFinite()) (speedMps * 3.6).coerceAtLeast(0.0) else 0.0,
                lastLocationIsMock = isMock,
                rejectedFixesCount = updatedRejects,
                gpsError = when {
                    isMock -> "Mock location detected."
                    isUsableFix -> null
                    else -> state.gpsError
                }
            )
        }
    }

    fun onStepsIncremented(stepDelta: Int) {
        if (stepDelta <= 0) return
        val current = _state.value
        if (current.lifecycle != TrackingLifecycleState.ACTIVE) return

        val (newSteps, newCalories, shouldLogFirstStep) = synchronized(stateLock) {
            // Add subtle step-based calorie contribution when walking indoors/between GPS updates
            val stepCalorieBoost = if (!authHasGpsLock) stepDelta * 0.038 * (userWeightKg / 70.0) else 0.0
            authSteps += stepDelta
            authCaloriesBurned += stepCalorieBoost
            val first = !loggedFirstStepDelta
            if (first) loggedFirstStepDelta = true
            Triple(authSteps, authCaloriesBurned, first)
        }
        if (shouldLogFirstStep) {
            DiagnosticLog.info("Sensor", "firstStepDelta delta=$stepDelta totalSteps=$newSteps cal=$newCalories hasGpsLock=$authHasGpsLock")
        }

        _state.update {
            it.copy(
                steps = maxOf(it.steps, newSteps),
                caloriesBurned = maxOf(it.caloriesBurned, newCalories)
            )
        }
    }

    fun onGyroscopeSample(x: Float, y: Float, z: Float) {
        val current = _state.value
        if (current.lifecycle != TrackingLifecycleState.ACTIVE) return
        val mag = kotlin.math.sqrt((x * x + y * y + z * z).toDouble()).toFloat()
        if (!mag.isFinite()) return
        val shouldEmit = synchronized(stateLock) {
            val changed = !authHasGyroscope || kotlin.math.abs(mag - authLastGyroMag) > 0.15f
            authHasGyroscope = true
            authLastGyroMag = mag
            changed
        }
        if (shouldEmit) {
            _state.update { it.copy(hasGyroscope = true, lastGyroMagnitudeRadPerSec = mag) }
        }
    }

    fun onAccelerometerSample(x: Float, y: Float, z: Float, timestampMs: Long) {
        val current = _state.value
        if (current.lifecycle != TrackingLifecycleState.ACTIVE) return

        val mag = kotlin.math.sqrt((x * x + y * y + z * z).toDouble()).toFloat()
        if (!mag.isFinite()) return
        val (score, status, events, shouldUpdateUi) = synchronized(stateLock) {
            val engine = antiCheatEngine ?: return
            val recentMove = if (recentRouteRing.size >= 2) {
                val first = recentRouteRing.first()
                val last = recentRouteRing.last()
                AntiCheatEngine.haversineMeters(
                    first.latitude, first.longitude,
                    last.latitude, last.longitude
                )
            } else {
                0.0
            }
            engine.onAccelerometerSample(x, y, z, timestampMs, recentMove)
            val prevMag = authLastAccelMag
            authLastAccelMag = mag
            val nextScore = engine.getCurrentScore()
            val changed = nextScore != current.suspicionScore || kotlin.math.abs(mag - prevMag) > 0.35f
            Quad(nextScore, engine.getCurrentStatus(), engine.getEvents(), changed)
        }
        if (shouldUpdateUi) {
            _state.update {
                it.copy(
                    suspicionScore = score,
                    antiCheatStatus = status,
                    triggeredEvents = events,
                    lastAccelerationMagnitude = mag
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

        // Wins are strictly determined server-side once real opponent telemetry is finalized
        val didWin: Boolean? = null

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
            opponentDistanceMeters = null,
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
            lastSeenFixTimeMs = 0L
            lastAcceptedAnchorTimeMs = 0L
            lastCreditedStepsSnapshot = 0
            authSteps = 0
            lastEnqueuedSteps = 0
            authDistanceMeters = 0.0
            authCaloriesBurned = 0.0
            authHasGyroscope = false
            authLastAccelMag = 9.81f
            authLastGyroMag = 0f
            authHasGpsLock = false
            loggedFirstGpsFix = false
            loggedFirstStepDelta = false
            droppedTelemetrySamplesCount = 0
            recentRouteRing.clear()
            authoritativeStartedAtMs = null
            authoritativeEndedAtMs = null
            telemetryQueue.clear()
        }
        _state.value = LiveTrackingState()
    }

    /**
     * Retains real walking segments when the offline queue reaches capacity by
     * evicting redundant stationary duplicates before evicting the oldest sample.
     */
    private fun enqueueTelemetryWithCompaction(sample: CapturedTelemetrySample) {
        if (telemetryQueue.size >= MAX_QUEUED_TELEMETRY_SAMPLES) {
            var evictedStationary = false
            val iter = telemetryQueue.iterator()
            var prev: CapturedTelemetrySample? = null
            while (iter.hasNext()) {
                val curr = iter.next()
                if (prev != null &&
                    !curr.isMock &&
                    curr.stepsAtCapture == prev.stepsAtCapture &&
                    AntiCheatEngine.haversineMeters(
                        prev.latitude, prev.longitude,
                        curr.latitude, curr.longitude
                    ) < 1.5
                ) {
                    iter.remove()
                    evictedStationary = true
                    break
                }
                prev = curr
            }
            if (!evictedStationary) {
                telemetryQueue.removeFirst()
                droppedTelemetrySamplesCount++
                Log.w(TAG, "Telemetry queue overflow; dropped oldest sample (total dropped=$droppedTelemetrySamplesCount)")
            }
        }
        telemetryQueue.addLast(sample)
    }

    private data class LocationSnapshot(
        val evaluation: com.example.domain.anticheat.LocationEvaluation,
        val addedCalories: Double,
        val score: Int,
        val status: AntiCheatStatus,
        val events: List<AntiCheatEvent>,
        val snapshotDistanceMeters: Double,
        val snapshotCalories: Double
    )

    private data class Quad<A, B, C, D>(val first: A, val second: B, val third: C, val fourth: D)

    companion object {
        private const val TAG = "TrackingSessionMgr"
        private const val MAX_QUEUED_TELEMETRY_SAMPLES = 2000
    }
}
