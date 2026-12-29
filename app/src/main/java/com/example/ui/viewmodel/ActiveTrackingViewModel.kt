package com.example.ui.viewmodel

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.hardware.Sensor
import android.hardware.SensorManager
import android.util.Log
import androidx.core.content.ContextCompat
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.data.remote.BackendConfig
import com.example.data.remote.NetworkClient
import com.example.data.remote.RaceRoomDto
import com.example.data.remote.RaceRoomResultsDto
import com.example.data.remote.RaceRoomSampleRequest
import com.example.data.remote.ServerClock
import com.example.data.remote.SubmitRoomSamplesRequest
import com.example.domain.model.RaceConfiguration
import com.example.tracking.LiveTrackingState
import com.example.tracking.TrackingForegroundService
import com.example.tracking.TrackingLifecycleState
import com.example.tracking.TrackingSessionManager
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.util.UUID

class ActiveTrackingViewModel(
    private val sessionManager: TrackingSessionManager,
    private val networkClient: NetworkClient? = null
) : ViewModel() {

    val trackingState: StateFlow<LiveTrackingState> = sessionManager.state

    private val _telemetryError = MutableStateFlow<String?>(null)
    val telemetryError: StateFlow<String?> = _telemetryError.asStateFlow()

    private val _isFinishingMultiplayer = MutableStateFlow(false)
    val isFinishingMultiplayer: StateFlow<Boolean> = _isFinishingMultiplayer.asStateFlow()

    private val uploadMutex = Mutex()
    private var telemetryJob: Job? = null
    private var activeUploadRoomId: String? = null
    private var nextSequence: Int = 0
    private var lastUploadedPointCount: Int = 0
    private val pendingSamples = mutableListOf<RaceRoomSampleRequest>()

    fun startRace(
        context: Context,
        config: RaceConfiguration,
        userWeightKg: Float
    ) {
        val appContext = context.applicationContext
        val sensorManager = appContext.getSystemService(Context.SENSOR_SERVICE) as? SensorManager
        val hasStepSensor = sensorManager?.getDefaultSensor(Sensor.TYPE_STEP_COUNTER) != null ||
            sensorManager?.getDefaultSensor(Sensor.TYPE_STEP_DETECTOR) != null

        stopTelemetryUploader()
        _telemetryError.value = null
        sessionManager.beginSession(
            config = config,
            weightKg = userWeightKg,
            hasStepSensor = hasStepSensor
        )
        TrackingForegroundService.startService(appContext, TrackingForegroundService.ACTION_START)
    }

    /**
     * Starts real foreground GPS + sensor tracking for a server-authoritative multiplayer room
     * and launches the periodic telemetry uploader targeting `/api/v1/race-rooms/:roomId/samples`.
     * Strictly idempotent per `room.id` so reconnects or duplicate events never create duplicate sessions.
     */
    fun startMultiplayerRace(
        context: Context,
        room: RaceRoomDto,
        userWeightKg: Float
    ): Boolean {
        val appContext = context.applicationContext
        if (!hasLocationPermission(appContext)) {
            sessionManager.setGpsError("Location permission is required to track your race.")
            return false
        }

        val sensorManager = appContext.getSystemService(Context.SENSOR_SERVICE) as? SensorManager
        val hasStepSensor = sensorManager?.getDefaultSensor(Sensor.TYPE_STEP_COUNTER) != null ||
            sensorManager?.getDefaultSensor(Sensor.TYPE_STEP_DETECTOR) != null

        ServerClock.syncFromIso(room.serverTime)
        val startedAtMs = ServerClock.parseIsoUtcMillis(room.startedAt)
        val endedAtMs = ServerClock.parseIsoUtcMillis(room.endedAt)
        val startedNew = sessionManager.beginMultiplayerSession(
            roomId = room.id,
            roomName = room.roomName,
            durationMinutes = room.durationMinutes,
            weightKg = userWeightKg,
            hasStepSensor = hasStepSensor,
            startedAtMs = startedAtMs,
            endedAtMs = endedAtMs,
            raceType = room.raceType
        )

        if (startedNew) {
            _telemetryError.value = null
            nextSequence = 0
            lastUploadedPointCount = 0
            synchronized(pendingSamples) { pendingSamples.clear() }
            TrackingForegroundService.startService(appContext, TrackingForegroundService.ACTION_START)
            startTelemetryUploader(room.id)
        } else if (activeUploadRoomId != room.id || telemetryJob?.isActive != true) {
            // Re-ensure foreground service and uploader after process/UI recreation
            TrackingForegroundService.startService(appContext, TrackingForegroundService.ACTION_START)
            startTelemetryUploader(room.id)
        }
        return true
    }

    fun syncMultiplayerTimestamps(room: RaceRoomDto) {
        ServerClock.syncFromIso(room.serverTime)
        sessionManager.syncMultiplayerTimestamps(
            roomId = room.id,
            startedAtMs = ServerClock.parseIsoUtcMillis(room.startedAt),
            endedAtMs = ServerClock.parseIsoUtcMillis(room.endedAt)
        )
    }

    private fun startTelemetryUploader(roomId: String) {
        if (activeUploadRoomId == roomId && telemetryJob?.isActive == true) return
        stopTelemetryUploader()
        activeUploadRoomId = roomId
        telemetryJob = viewModelScope.launch {
            while (isActive) {
                delay(TELEMETRY_INTERVAL_MS)
                val state = sessionManager.state.value
                if (state.multiplayerRoomId != roomId) break
                if (state.lifecycle == TrackingLifecycleState.COMPLETED ||
                    state.lifecycle == TrackingLifecycleState.IDLE
                ) {
                    break
                }
                if (state.lifecycle == TrackingLifecycleState.ACTIVE) {
                    flushTelemetryBatch(roomId = roomId, isFinal = false)
                }
            }
        }
    }

    private fun stopTelemetryUploader() {
        telemetryJob?.cancel()
        telemetryJob = null
        activeUploadRoomId = null
    }

    private suspend fun flushTelemetryBatch(roomId: String, isFinal: Boolean) {
        val api = networkClient?.api ?: return
        uploadMutex.withLock {
            val state = sessionManager.state.value
            val newPoints = if (state.routePoints.size > lastUploadedPointCount) {
                state.routePoints.subList(lastUploadedPointCount, state.routePoints.size)
            } else {
                emptyList()
            }

            if (newPoints.isNotEmpty()) {
                // Only send real GPS points recorded by the device hardware
                val sampled = if (newPoints.size > MAX_NEW_POINTS_PER_BATCH) {
                    newPoints.takeLast(MAX_NEW_POINTS_PER_BATCH)
                } else {
                    newPoints
                }
                sampled.forEachIndexed { idx, pt ->
                    val isLastInBatch = idx == sampled.lastIndex
                    val sample = RaceRoomSampleRequest(
                        sequence = nextSequence++,
                        clientSampleId = UUID.randomUUID().toString(),
                        recordedAt = formatIsoUtc(pt.timestampMs),
                        latitude = pt.latitude,
                        longitude = pt.longitude,
                        accuracy = pt.accuracyMeters.toDouble().coerceIn(0.0, 5000.0),
                        distanceMeters = state.distanceMeters.coerceAtLeast(0.0),
                        steps = state.steps.coerceAtLeast(0),
                        calories = state.caloriesBurned.coerceAtLeast(0.0),
                        speedKmh = (pt.speedMps * 3.6).coerceAtLeast(0.0),
                        accelerationMagnitude = state.lastAccelerationMagnitude.toDouble().coerceAtLeast(0.0),
                        gyroMagnitude = if (state.hasGyroscope) state.lastGyroMagnitudeRadPerSec.toDouble().coerceAtLeast(0.0) else null,
                        hasStepSensor = state.hasStepSensor,
                        hasGyroSensor = state.hasGyroscope,
                        mockLocation = state.lastLocationIsMock,
                        provider = "gps",
                        clientSuspicionScore = state.suspicionScore,
                        isFinal = isFinal && isLastInBatch
                    )
                    synchronized(pendingSamples) {
                        if (pendingSamples.size >= MAX_PENDING_SAMPLES) {
                            pendingSamples.removeAt(0)
                        }
                        pendingSamples.add(sample)
                    }
                }
                lastUploadedPointCount = state.routePoints.size
            } else if (isFinal && state.routePoints.isNotEmpty()) {
                val lastPt = state.routePoints.last()
                val finalSample = RaceRoomSampleRequest(
                    sequence = nextSequence++,
                    clientSampleId = UUID.randomUUID().toString(),
                    recordedAt = formatIsoUtc(ServerClock.nowMs()),
                    latitude = lastPt.latitude,
                    longitude = lastPt.longitude,
                    accuracy = lastPt.accuracyMeters.toDouble().coerceIn(0.0, 5000.0),
                    distanceMeters = state.distanceMeters.coerceAtLeast(0.0),
                    steps = state.steps.coerceAtLeast(0),
                    calories = state.caloriesBurned.coerceAtLeast(0.0),
                    speedKmh = state.lastLocationSpeedKmh.coerceAtLeast(0.0),
                    accelerationMagnitude = state.lastAccelerationMagnitude.toDouble().coerceAtLeast(0.0),
                    gyroMagnitude = if (state.hasGyroscope) state.lastGyroMagnitudeRadPerSec.toDouble().coerceAtLeast(0.0) else null,
                    hasStepSensor = state.hasStepSensor,
                    hasGyroSensor = state.hasGyroscope,
                    mockLocation = state.lastLocationIsMock,
                    provider = "gps",
                    clientSuspicionScore = state.suspicionScore,
                    isFinal = true
                )
                synchronized(pendingSamples) { pendingSamples.add(finalSample) }
            }

            val batch = synchronized(pendingSamples) { pendingSamples.take(30) }
            if (batch.isEmpty()) return@withLock

            runCatching {
                api.submitRoomSamples(roomId, SubmitRoomSamplesRequest(batch)).data
            }.onSuccess { resp ->
                synchronized(pendingSamples) {
                    repeat(batch.size.coerceAtMost(pendingSamples.size)) {
                        pendingSamples.removeAt(0)
                    }
                }
                if (resp != null) {
                    ServerClock.syncFromIso(resp.serverTime)
                    sessionManager.syncMultiplayerTimestamps(
                        roomId = roomId,
                        startedAtMs = ServerClock.parseIsoUtcMillis(resp.startedAt),
                        endedAtMs = ServerClock.parseIsoUtcMillis(resp.endedAt)
                    )
                    // Reconcile displayed distance with authoritative server-validated distance
                    sessionManager.reconcileServerProgress(
                        roomId = roomId,
                        validatedDistanceMeters = resp.validatedDistanceMeters,
                        serverSteps = resp.steps,
                        serverCalories = resp.calories
                    )
                }
                _telemetryError.value = if (resp?.disqualified == true) {
                    resp.disqualificationReason ?: "Fair-play verification failed."
                } else {
                    null
                }
            }.onFailure { err ->
                val message = BackendConfig.extractApiErrorMessage(err)
                Log.w(TAG, "Multiplayer sample upload failed (will retry): $message")
                _telemetryError.value = message
            }
        }
    }

    fun pauseRace(context: Context) {
        sessionManager.setPaused(true)
        TrackingForegroundService.startService(context.applicationContext, TrackingForegroundService.ACTION_PAUSE)
    }

    fun resumeRace(context: Context) {
        sessionManager.setPaused(false)
        TrackingForegroundService.startService(context.applicationContext, TrackingForegroundService.ACTION_RESUME)
    }

    fun finishRace(context: Context, onSaved: (Long?) -> Unit) {
        val appContext = context.applicationContext
        stopTelemetryUploader()
        viewModelScope.launch {
            val savedId = sessionManager.finishAndSaveRace()
            TrackingForegroundService.startService(appContext, TrackingForegroundService.ACTION_STOP)
            onSaved(savedId)
        }
    }

    fun finishMultiplayerRace(
        context: Context,
        roomId: String,
        onFinished: (RaceRoomResultsDto?) -> Unit
    ) {
        if (_isFinishingMultiplayer.value) return
        val appContext = context.applicationContext
        val api = networkClient?.api
        _isFinishingMultiplayer.value = true
        stopTelemetryUploader()

        viewModelScope.launch {
            // Upload any final real GPS points before finishing on the server
            flushTelemetryBatch(roomId = roomId, isFinal = true)
            val results = if (api != null) {
                runCatching { api.finishRaceRoom(roomId).data }
                    .onFailure { err ->
                        _telemetryError.value = BackendConfig.extractApiErrorMessage(err)
                    }
                    .getOrNull()
            } else {
                null
            }
            TrackingForegroundService.startService(appContext, TrackingForegroundService.ACTION_STOP)
            sessionManager.markMultiplayerCompleted()
            _isFinishingMultiplayer.value = false
            onFinished(results)
        }
    }

    fun stopMultiplayerTrackingOnly(context: Context) {
        stopTelemetryUploader()
        TrackingForegroundService.startService(context.applicationContext, TrackingForegroundService.ACTION_STOP)
        sessionManager.markMultiplayerCompleted()
    }

    fun clearCompletedSession() {
        stopTelemetryUploader()
        _telemetryError.value = null
        sessionManager.resetToIdle()
    }

    private fun hasLocationPermission(context: Context): Boolean {
        val fine = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.ACCESS_FINE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED
        val coarse = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.ACCESS_COARSE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED
        return fine || coarse
    }

    override fun onCleared() {
        stopTelemetryUploader()
        super.onCleared()
    }

    class Factory(
        private val sessionManager: TrackingSessionManager,
        private val networkClient: NetworkClient? = null
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return ActiveTrackingViewModel(sessionManager, networkClient) as T
        }
    }

    companion object {
        private const val TAG = "ActiveTrackingVM"
        private const val TELEMETRY_INTERVAL_MS = 3_000L
        private const val MAX_NEW_POINTS_PER_BATCH = 10
        private const val MAX_PENDING_SAMPLES = 90

        private fun formatIsoUtc(timestampMs: Long): String {
            val sdf = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'", Locale.US)
            sdf.timeZone = TimeZone.getTimeZone("UTC")
            return sdf.format(Date(timestampMs))
        }

        private fun parseIsoMillis(raw: String?): Long? {
            if (raw.isNullOrBlank()) return null
            val patterns = listOf(
                "yyyy-MM-dd'T'HH:mm:ss.SSS'Z'",
                "yyyy-MM-dd'T'HH:mm:ss'Z'"
            )
            for (pattern in patterns) {
                val parsed = runCatching {
                    val sdf = SimpleDateFormat(pattern, Locale.US)
                    sdf.timeZone = TimeZone.getTimeZone("UTC")
                    sdf.parse(raw)?.time
                }.getOrNull()
                if (parsed != null) return parsed
            }
            return null
        }
    }
}
