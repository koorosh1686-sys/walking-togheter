package com.example.ui.viewmodel

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.hardware.Sensor
import android.hardware.SensorManager
import android.os.Build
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
import com.example.tracking.DiagnosticLog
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
    private var firstUploadLoggedRoomId: String? = null
    private var nextSequence: Int = 0
    private val pendingSamples = mutableListOf<RaceRoomSampleRequest>()

    fun startRace(
        context: Context,
        config: RaceConfiguration,
        userWeightKg: Float
    ) {
        val appContext = context.applicationContext
        val hasHardwareStep = hasHardwareStepSensor(appContext)
        val hasActivityPerm = hasActivityRecognitionPermission(appContext)
        val hasStepSensor = hasHardwareStep && hasActivityPerm

        DiagnosticLog.info(
            "StartRace",
            "solo mode=${config.mode} hasFine=${hasPreciseLocationPermission(appContext)} hasAnyLoc=${hasLocationPermission(appContext)} hasHwStep=$hasHardwareStep hasActivityPerm=$hasActivityPerm activeStepSensor=$hasStepSensor"
        )

        stopTelemetryUploader()
        _telemetryError.value = null
        sessionManager.beginSession(
            config = config,
            weightKg = userWeightKg,
            hasStepSensor = hasStepSensor
        )
        if (hasLocationPermission(appContext) && !hasPreciseLocationPermission(appContext)) {
            sessionManager.setGpsError(PRECISE_LOCATION_WARNING)
        }
        TrackingForegroundService.startService(
            appContext,
            TrackingForegroundService.ACTION_START,
            sessionId = "solo:${System.currentTimeMillis()}"
        )
    }

    /**
     * Starts real foreground GPS + sensor tracking for a server-authoritative multiplayer room
     * and launches the periodic telemetry uploader targeting `/api/v1/race-rooms/:roomId/samples`.
     * Strictly idempotent per `room.id` so reconnects or duplicate events never create duplicate sessions.
     */
    fun startMultiplayerRace(
        context: Context,
        room: RaceRoomDto,
        userWeightKg: Float,
        currentUserId: String = ""
    ): Boolean {
        val appContext = context.applicationContext
        val hasAnyLocation = hasLocationPermission(appContext)
        val hasFine = hasPreciseLocationPermission(appContext)
        if (!hasAnyLocation) {
            DiagnosticLog.warn("StartRace", "mp roomId=${room.id} blocked: missing location permission")
            sessionManager.setGpsError("Location permission is required to track your race.")
            return false
        }

        val hasHardwareStep = hasHardwareStepSensor(appContext)
        val hasActivityPerm = hasActivityRecognitionPermission(appContext)
        val hasStepSensor = hasHardwareStep && hasActivityPerm

        ServerClock.syncFromIso(room.serverTime)
        val startedAtMs = ServerClock.parseIsoUtcMillis(room.startedAt)
        val endedAtMs = ServerClock.parseIsoUtcMillis(room.endedAt)
        val myParticipant = if (currentUserId.isNotBlank()) {
            room.participants.firstOrNull { it.userId == currentUserId }
        } else {
            null
        }
        val serverLastSeq = myParticipant?.lastSequence ?: -1
        DiagnosticLog.info(
            "StartRace",
            "mp roomId=${room.id} hasUserId=${currentUserId.isNotBlank()} matchedParticipant=${myParticipant != null} hasFine=$hasFine hasHwStep=$hasHardwareStep hasActivityPerm=$hasActivityPerm activeStepSensor=$hasStepSensor serverLastSeq=$serverLastSeq"
        )
        val startedNew = sessionManager.beginMultiplayerSession(
            roomId = room.id,
            roomName = room.roomName,
            durationMinutes = room.durationMinutes,
            weightKg = userWeightKg,
            hasStepSensor = hasStepSensor,
            startedAtMs = startedAtMs,
            endedAtMs = endedAtMs,
            raceType = room.raceType,
            initialServerDistanceMeters = myParticipant?.distanceMeters ?: 0.0,
            initialServerSteps = myParticipant?.steps ?: 0,
            initialServerCalories = myParticipant?.calories ?: 0.0
        )

        if (!hasFine) {
            sessionManager.setGpsError(PRECISE_LOCATION_WARNING)
        }

        if (startedNew) {
            _telemetryError.value = null
            firstUploadLoggedRoomId = null
            nextSequence = maxOf(0, serverLastSeq + 1)
            synchronized(pendingSamples) { pendingSamples.clear() }
            TrackingForegroundService.startService(
                appContext,
                TrackingForegroundService.ACTION_START,
                sessionId = "mp:${room.id}"
            )
            startTelemetryUploader(room.id)
        } else if (activeUploadRoomId != room.id || telemetryJob?.isActive != true) {
            nextSequence = maxOf(nextSequence, serverLastSeq + 1)
            sessionManager.updateStepSensorAvailability(hasStepSensor)
            // Re-ensure foreground service and uploader after process/UI recreation
            TrackingForegroundService.startService(
                appContext,
                TrackingForegroundService.ACTION_START,
                sessionId = "mp:${room.id}"
            )
            startTelemetryUploader(room.id)
        } else {
            sessionManager.updateStepSensorAvailability(hasStepSensor)
        }
        return true
    }

    /**
     * Re-evaluates location and step-recognition permissions after a runtime permission dialog
     * without resetting an active or paused tracking session.
     */
    fun refreshTrackingPermissions(context: Context) {
        val appContext = context.applicationContext
        val hasHardwareStep = hasHardwareStepSensor(appContext)
        val hasActivityPerm = hasActivityRecognitionPermission(appContext)
        val hasStepSensor = hasHardwareStep && hasActivityPerm
        val hasAnyLoc = hasLocationPermission(appContext)
        val hasFine = hasPreciseLocationPermission(appContext)

        sessionManager.updateStepSensorAvailability(hasStepSensor)
        if (hasAnyLoc && !hasFine) {
            sessionManager.setGpsError(PRECISE_LOCATION_WARNING)
        } else if (hasFine && sessionManager.state.value.gpsError?.contains("permission", ignoreCase = true) == true) {
            sessionManager.setGpsError(null)
        }

        val lifecycle = sessionManager.state.value.lifecycle
        if (hasAnyLoc && (lifecycle == TrackingLifecycleState.ACTIVE || lifecycle == TrackingLifecycleState.PAUSED)) {
            if (lifecycle == TrackingLifecycleState.PAUSED && sessionManager.state.value.isMultiplayer) {
                sessionManager.setPaused(false)
            }
            TrackingForegroundService.startService(
                appContext,
                TrackingForegroundService.ACTION_REFRESH_PERMISSIONS
            )
        }
        DiagnosticLog.info(
            "Permissions",
            "refresh hasAnyLoc=$hasAnyLoc hasFine=$hasFine hasHwStep=$hasHardwareStep hasActivityPerm=$hasActivityPerm activeStepSensor=$hasStepSensor lifecycle=$lifecycle"
        )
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

    private data class FlushOutcome(val hasMore: Boolean, val succeeded: Boolean)

    private suspend fun flushTelemetryBatch(roomId: String, isFinal: Boolean): FlushOutcome {
        val api = networkClient?.api ?: return FlushOutcome(hasMore = false, succeeded = false)
        return uploadMutex.withLock {
            val state = sessionManager.state.value
            if (state.multiplayerRoomId == roomId) {
                val captured = sessionManager.drainNewTelemetrySamples(maxCount = MAX_DRAIN_PER_CYCLE)

                if (captured.isNotEmpty()) {
                    captured.forEachIndexed { idx, pt ->
                        val isLastInBatch = idx == captured.lastIndex
                        val sample = RaceRoomSampleRequest(
                            sequence = nextSequence++,
                            clientSampleId = pt.clientSampleId,
                            recordedAt = formatIsoUtc(pt.timestampMs),
                            latitude = pt.latitude,
                            longitude = pt.longitude,
                            accuracy = pt.accuracyMeters.toDouble().coerceIn(0.0, 5000.0),
                            distanceMeters = pt.distanceMetersAtCapture.coerceAtLeast(0.0),
                            steps = pt.stepsAtCapture.coerceAtLeast(0),
                            calories = pt.caloriesAtCapture.coerceAtLeast(0.0),
                            speedKmh = (pt.speedMps * 3.6).coerceAtLeast(0.0),
                            accelerationMagnitude = pt.accelerationMagnitude.toDouble().coerceAtLeast(0.0),
                            gyroMagnitude = pt.gyroMagnitudeRadPerSec?.toDouble()?.coerceAtLeast(0.0),
                            hasStepSensor = pt.hasStepSensor,
                            hasGyroSensor = pt.hasGyroSensor,
                            mockLocation = pt.isMock,
                            provider = "gps",
                            clientSuspicionScore = pt.clientSuspicionScore,
                            isFinal = isFinal && isLastInBatch && synchronized(pendingSamples) { pendingSamples.isEmpty() }
                        )
                        synchronized(pendingSamples) {
                            enqueuePendingWithCompaction(sample)
                        }
                    }
                } else if (isFinal && synchronized(pendingSamples) { pendingSamples.isEmpty() } && state.routePoints.isNotEmpty()) {
                    val lastPt = state.routePoints.last()
                    val rawFinalTs = maxOf(lastPt.timestampMs + 1L, ServerClock.nowMs())
                    val maxAllowedTs = state.endedAtServerMs?.plus(MAX_FINAL_GRACE_MS)
                    val finalTs = if (maxAllowedTs != null && rawFinalTs > maxAllowedTs) {
                        maxOf(lastPt.timestampMs + 1L, maxAllowedTs)
                    } else {
                        rawFinalTs
                    }
                    if (maxAllowedTs == null || finalTs <= maxAllowedTs) {
                        val finalSample = RaceRoomSampleRequest(
                            sequence = nextSequence++,
                            clientSampleId = UUID.randomUUID().toString(),
                            recordedAt = formatIsoUtc(finalTs),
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
                }
            }

            val batch = synchronized(pendingSamples) { pendingSamples.take(MAX_UPLOAD_BATCH_SIZE) }
            if (batch.isEmpty()) return@withLock FlushOutcome(hasMore = false, succeeded = true)
            val uploadedIds = batch.mapNotNull { it.clientSampleId }.toSet()

            runCatching {
                api.submitRoomSamples(roomId, SubmitRoomSamplesRequest(batch)).data
            }.onSuccess { resp ->
                synchronized(pendingSamples) {
                    if (uploadedIds.isNotEmpty()) {
                        pendingSamples.removeAll { it.clientSampleId in uploadedIds }
                    } else {
                        val uploadedSeqs = batch.map { it.sequence }.toSet()
                        pendingSamples.removeAll { it.sequence in uploadedSeqs }
                    }
                }
                if (resp != null) {
                    val serverSeq = resp.lastSequence
                    if (serverSeq != null && serverSeq >= 0) {
                        nextSequence = maxOf(nextSequence, serverSeq + 1)
                    }
                    ServerClock.syncFromIso(resp.serverTime)
                    sessionManager.syncMultiplayerTimestamps(
                        roomId = roomId,
                        startedAtMs = ServerClock.parseIsoUtcMillis(resp.startedAt),
                        endedAtMs = ServerClock.parseIsoUtcMillis(resp.endedAt)
                    )
                    // Reconcile displayed distance strictly with authoritative server-validated distance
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
                if (firstUploadLoggedRoomId != roomId) {
                    firstUploadLoggedRoomId = roomId
                    DiagnosticLog.info(
                        "Telemetry",
                        "firstUpload accepted roomId=$roomId count=${batch.size} seq=${batch.first().sequence}..${batch.last().sequence} hasStepSensor=${batch.last().hasStepSensor} validatedDistM=${resp?.validatedDistanceMeters} steps=${resp?.steps} cal=${resp?.calories} dq=${resp?.disqualified}"
                    )
                }
                return@withLock FlushOutcome(
                    hasMore = synchronized(pendingSamples) { pendingSamples.isNotEmpty() },
                    succeeded = true
                )
            }.onFailure { err ->
                val message = BackendConfig.extractApiErrorMessage(err)
                Log.w(TAG, "Multiplayer sample upload failed (will retry): $message")
                if (firstUploadLoggedRoomId != roomId) {
                    firstUploadLoggedRoomId = roomId
                    DiagnosticLog.warn(
                        "Telemetry",
                        "firstUpload rejected roomId=$roomId count=${batch.size} seq=${batch.first().sequence}..${batch.last().sequence} reason=$message"
                    )
                }
                _telemetryError.value = message
                return@withLock FlushOutcome(
                    hasMore = synchronized(pendingSamples) { pendingSamples.isNotEmpty() },
                    succeeded = false
                )
            }
            return@withLock FlushOutcome(hasMore = false, succeeded = false)
        }
    }

    private fun enqueuePendingWithCompaction(sample: RaceRoomSampleRequest) {
        if (pendingSamples.size >= MAX_PENDING_SAMPLES) {
            var evicted = false
            for (i in 1 until pendingSamples.size) {
                val prev = pendingSamples[i - 1]
                val curr = pendingSamples[i]
                if (!curr.mockLocation && curr.steps == prev.steps &&
                    kotlin.math.abs(curr.distanceMeters - prev.distanceMeters) < 1.5
                ) {
                    pendingSamples.removeAt(i)
                    evicted = true
                    break
                }
            }
            if (!evicted) {
                pendingSamples.removeAt(0)
            }
        }
        pendingSamples.add(sample)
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
            // Drain & upload remaining real GPS points with bounded retry+backoff on transient errors
            var batches = 0
            var transientFailures = 0
            var done = false
            while (!done && batches < MAX_FINAL_FLUSH_BATCHES && transientFailures < MAX_FINAL_RETRY_ATTEMPTS) {
                batches++
                val outcome = flushTelemetryBatch(roomId = roomId, isFinal = batches == 1)
                if (!outcome.succeeded) {
                    transientFailures++
                    if (transientFailures < MAX_FINAL_RETRY_ATTEMPTS) {
                        delay(transientFailures * 750L)
                    }
                } else {
                    transientFailures = 0
                    done = !outcome.hasMore
                }
            }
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
            sessionManager.markMultiplayerCompleted(roomId)
            _isFinishingMultiplayer.value = false
            onFinished(results)
        }
    }

    fun stopMultiplayerTrackingOnly(context: Context, roomId: String? = null) {
        stopTelemetryUploader()
        TrackingForegroundService.startService(context.applicationContext, TrackingForegroundService.ACTION_STOP)
        sessionManager.markMultiplayerCompleted(roomId)
    }

    fun clearCompletedSession() {
        stopTelemetryUploader()
        _telemetryError.value = null
        synchronized(pendingSamples) { pendingSamples.clear() }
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

    private fun hasPreciseLocationPermission(context: Context): Boolean {
        return ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.ACCESS_FINE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED
    }

    private fun hasActivityRecognitionPermission(context: Context): Boolean {
        return Build.VERSION.SDK_INT < Build.VERSION_CODES.Q ||
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.ACTIVITY_RECOGNITION
            ) == PackageManager.PERMISSION_GRANTED
    }

    private fun hasHardwareStepSensor(context: Context): Boolean {
        val sensorManager = context.getSystemService(Context.SENSOR_SERVICE) as? SensorManager
        return sensorManager?.getDefaultSensor(Sensor.TYPE_STEP_COUNTER) != null ||
            sensorManager?.getDefaultSensor(Sensor.TYPE_STEP_DETECTOR) != null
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
        const val PRECISE_LOCATION_WARNING = "Precise location permission is required for accurate GPS tracking."
        private const val TELEMETRY_INTERVAL_MS = 3_000L
        private const val MAX_DRAIN_PER_CYCLE = 60
        private const val MAX_UPLOAD_BATCH_SIZE = 30
        private const val MAX_FINAL_FLUSH_BATCHES = 10
        private const val MAX_FINAL_RETRY_ATTEMPTS = 3
        private const val MAX_FINAL_GRACE_MS = 14_000L
        private const val MAX_PENDING_SAMPLES = 2000

        private fun formatIsoUtc(timestampMs: Long): String {
            val sdf = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'", Locale.US)
            sdf.timeZone = TimeZone.getTimeZone("UTC")
            return sdf.format(Date(timestampMs))
        }
    }
}
