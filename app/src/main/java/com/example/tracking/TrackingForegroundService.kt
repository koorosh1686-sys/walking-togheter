package com.example.tracking

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.location.Location
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.IBinder
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.example.MainActivity
import com.example.R
import com.example.WalkingTogetherApp
import com.example.data.remote.ServerClock
import com.example.i18n.LocaleManager
import com.google.android.gms.location.FusedLocationProviderClient
import com.google.android.gms.location.LocationCallback
import com.google.android.gms.location.LocationRequest
import com.google.android.gms.location.LocationResult
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * Foreground Location Service ensuring race tracking, step counting, and anti-cheat
 * monitoring continue uninterrupted when the user locks the screen or switches apps.
 */
class TrackingForegroundService : Service(), SensorEventListener {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var timerJob: Job? = null

    private lateinit var fusedLocationClient: FusedLocationProviderClient
    private var sensorManager: SensorManager? = null
    private lateinit var sessionManager: TrackingSessionManager

    private var stepCounterBaseline: Float? = null
    private var stepCounterSensor: Sensor? = null
    private var stepDetectorSensor: Sensor? = null
    private var accelerometerSensor: Sensor? = null
    private var gyroscopeSensor: Sensor? = null
    private var isLocationRegistered = false
    private var areMotionSensorsRegistered = false
    private var areStepSensorsRegistered = false
    private var lastAcceptedFixTimeMs = 0L
    private var sessionAnchorElapsedNanos = 0L
    private var sessionAnchorUtcMs = 0L
    private var currentSessionToken: String? = null
    private var sensorThread: HandlerThread? = null
    private var sensorHandler: Handler? = null

    private val locationCallback = object : LocationCallback() {
        override fun onLocationResult(result: LocationResult) {
            val nowElapsedNanos = SystemClock.elapsedRealtimeNanos()
            for (location in result.locations) {
                // Reject stale cached fixes older than 10 seconds
                val fixAgeNanos = nowElapsedNanos - location.elapsedRealtimeNanos
                if (location.elapsedRealtimeNanos > 0L && fixAgeNanos > MAX_FIX_AGE_NANOS) {
                    continue
                }
                if (!location.latitude.isFinite() || !location.longitude.isFinite() ||
                    location.latitude !in -90.0..90.0 || location.longitude !in -180.0..180.0
                ) {
                    continue
                }
                if (!location.hasAccuracy() || !location.accuracy.isFinite() || location.accuracy <= 0f) {
                    continue
                }
                // Unified session-anchored monotonic clock for BOTH Solo Run and Multiplayer.
                // Prevents ServerClock RTT re-syncs or device wall-clock changes from dropping
                // valid walking fixes or distorting dtSec in jump/speed checks.
                val fixTimeMs = if (location.elapsedRealtimeNanos > 0L) {
                    if (sessionAnchorElapsedNanos == 0L) {
                        sessionAnchorElapsedNanos = location.elapsedRealtimeNanos
                        sessionAnchorUtcMs = if (sessionManager.state.value.isMultiplayer) {
                            val ageMs = (fixAgeNanos / 1_000_000L).coerceAtLeast(0L)
                            ServerClock.nowMs() - ageMs
                        } else {
                            if (location.time > 0L) location.time else System.currentTimeMillis()
                        }
                    }
                    val deltaMs = (location.elapsedRealtimeNanos - sessionAnchorElapsedNanos) / 1_000_000L
                    sessionAnchorUtcMs + deltaMs
                } else if (location.time > 0L) {
                    location.time
                } else if (sessionManager.state.value.isMultiplayer) {
                    ServerClock.nowMs()
                } else {
                    System.currentTimeMillis()
                }
                if (lastAcceptedFixTimeMs > 0L && fixTimeMs <= lastAcceptedFixTimeMs) {
                    continue
                }
                lastAcceptedFixTimeMs = fixTimeMs

                val isMock = isLocationMocked(location)
                sessionManager.onLocationUpdate(
                    latitude = location.latitude,
                    longitude = location.longitude,
                    accuracyMeters = location.accuracy,
                    speedMps = if (location.hasSpeed()) location.speed else 0f,
                    isMock = isMock,
                    timestampMs = fixTimeMs
                )
            }
        }
    }

    override fun onCreate() {
        super.onCreate()
        val app = application as WalkingTogetherApp
        sessionManager = app.container.trackingSessionManager
        fusedLocationClient = LocationServices.getFusedLocationProviderClient(this)
        sensorManager = getSystemService(Context.SENSOR_SERVICE) as? SensorManager

        stepCounterSensor = sensorManager?.getDefaultSensor(Sensor.TYPE_STEP_COUNTER)
        stepDetectorSensor = sensorManager?.getDefaultSensor(Sensor.TYPE_STEP_DETECTOR)
        accelerometerSensor = sensorManager?.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
        gyroscopeSensor = sensorManager?.getDefaultSensor(Sensor.TYPE_GYROSCOPE)

        createNotificationChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_START -> {
                val incomingSessionToken = intent.getStringExtra(EXTRA_SESSION_ID)
                if (incomingSessionToken != null && incomingSessionToken != currentSessionToken) {
                    currentSessionToken = incomingSessionToken
                    lastAcceptedFixTimeMs = 0L
                    sessionAnchorElapsedNanos = 0L
                    sessionAnchorUtcMs = 0L
                    stepCounterBaseline = null
                }
                if (promoteToForeground()) {
                    registerSensors()
                    registerLocationUpdates()
                    startTimerLoop()
                } else {
                    stopSelf()
                }
            }
            ACTION_REFRESH_PERMISSIONS -> {
                if (promoteToForeground()) {
                    registerSensors()
                    registerLocationUpdates()
                    startTimerLoop()
                }
            }
            ACTION_PAUSE -> {
                sessionManager.setPaused(true)
                updateNotification()
            }
            ACTION_RESUME -> {
                sessionManager.setPaused(false)
                updateNotification()
            }
            ACTION_STOP -> {
                stopTrackingAndService()
            }
            null -> {
                // START_STICKY restart after OS kill
                val lifecycle = sessionManager.state.value.lifecycle
                if (lifecycle == TrackingLifecycleState.ACTIVE || lifecycle == TrackingLifecycleState.PAUSED) {
                    if (promoteToForeground()) {
                        registerSensors()
                        registerLocationUpdates()
                        startTimerLoop()
                    } else {
                        stopSelf()
                    }
                } else {
                    stopSelf()
                }
            }
        }
        return if (sessionManager.state.value.lifecycle == TrackingLifecycleState.ACTIVE ||
            sessionManager.state.value.lifecycle == TrackingLifecycleState.PAUSED
        ) {
            START_STICKY
        } else {
            START_NOT_STICKY
        }
    }

    private fun hasLocationPermission(): Boolean {
        val hasFine = ContextCompat.checkSelfPermission(
            this,
            Manifest.permission.ACCESS_FINE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED
        val hasCoarse = ContextCompat.checkSelfPermission(
            this,
            Manifest.permission.ACCESS_COARSE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED
        return hasFine || hasCoarse
    }

    private fun hasFineLocationPermission(): Boolean {
        return ContextCompat.checkSelfPermission(
            this,
            Manifest.permission.ACCESS_FINE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED
    }

    private fun hasActivityRecognitionPermission(): Boolean {
        return Build.VERSION.SDK_INT < Build.VERSION_CODES.Q ||
            ContextCompat.checkSelfPermission(
                this,
                Manifest.permission.ACTIVITY_RECOGNITION
            ) == PackageManager.PERMISSION_GRANTED
    }

    private fun promoteToForeground(): Boolean {
        val hasFine = hasFineLocationPermission()
        val hasCoarse = ContextCompat.checkSelfPermission(
            this,
            Manifest.permission.ACCESS_COARSE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED
        if (!hasFine && !hasCoarse) {
            DiagnosticLog.warn("FGS", "Missing location permission; cannot start location foreground service.")
            sessionManager.setGpsError("Location permission is required for GPS tracking.")
            sessionManager.setPaused(true)
            return false
        }
        if (hasCoarse && !hasFine) {
            DiagnosticLog.warn("FGS", "Coarse-only location permission granted; precise location required for accurate GPS tracking.")
            sessionManager.setGpsError("Precise location permission is required for accurate GPS tracking.")
        }
        val notification = buildNotification()
        return try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                startForeground(
                    NOTIFICATION_ID,
                    notification,
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION
                )
            } else {
                startForeground(NOTIFICATION_ID, notification)
            }
            DiagnosticLog.info(
                "FGS",
                "promoteToForeground ok session=${currentSessionToken ?: "none"} hasFine=$hasFine hasCoarse=$hasCoarse hasActivity=${hasActivityRecognitionPermission()}"
            )
            true
        } catch (e: SecurityException) {
            DiagnosticLog.warn("FGS", "SecurityException starting foreground location service: ${e.message}")
            sessionManager.setGpsError("Location permission error prevented foreground tracking. Tap retry to resume.")
            sessionManager.setPaused(true)
            false
        } catch (e: IllegalStateException) {
            DiagnosticLog.warn("FGS", "IllegalStateException starting foreground service: ${e.message}")
            sessionManager.setGpsError("Tracking paused because background location could not start. Return to the app to resume.")
            sessionManager.setPaused(true)
            false
        }
    }

    private fun registerSensors() {
        val hasActivityPermission = hasActivityRecognitionPermission()
        val hasHardwareStep = stepCounterSensor != null || stepDetectorSensor != null
        sessionManager.updateStepSensorAvailability(hasHardwareStep && hasActivityPermission)

        val thread = sensorThread ?: HandlerThread("wt_sensors").apply { start() }.also {
            sensorThread = it
            sensorHandler = Handler(it.looper)
        }
        val handler = sensorHandler ?: Handler(thread.looper).also { sensorHandler = it }

        if (!areStepSensorsRegistered) {
            if (hasActivityPermission && hasHardwareStep) {
                stepCounterBaseline = null
                val registered = stepCounterSensor?.let {
                    sensorManager?.registerListener(this, it, SensorManager.SENSOR_DELAY_NORMAL, handler) == true
                } ?: stepDetectorSensor?.let {
                    sensorManager?.registerListener(this, it, SensorManager.SENSOR_DELAY_NORMAL, handler) == true
                } ?: false
                areStepSensorsRegistered = registered
                DiagnosticLog.info(
                    "Sensor",
                    "stepRegistration registered=$registered counterPresent=${stepCounterSensor != null} detectorPresent=${stepDetectorSensor != null}"
                )
            } else {
                DiagnosticLog.warn(
                    "Sensor",
                    "stepRegistration skipped hasActivityPermission=$hasActivityPermission counterPresent=${stepCounterSensor != null} detectorPresent=${stepDetectorSensor != null}"
                )
            }
        }

        if (!areMotionSensorsRegistered) {
            val accelOk = accelerometerSensor?.let {
                sensorManager?.registerListener(this, it, SensorManager.SENSOR_DELAY_UI, handler) == true
            } ?: false
            val gyroOk = gyroscopeSensor?.let {
                sensorManager?.registerListener(this, it, SensorManager.SENSOR_DELAY_NORMAL, handler) == true
            } ?: false
            areMotionSensorsRegistered = accelOk || gyroOk
            DiagnosticLog.info(
                "Sensor",
                "motionRegistration accelOk=$accelOk (present=${accelerometerSensor != null}) gyroOk=$gyroOk (present=${gyroscopeSensor != null})"
            )
        }
    }

    private fun registerLocationUpdates() {
        if (isLocationRegistered) return
        lastAcceptedFixTimeMs = 0L
        val hasFine = ContextCompat.checkSelfPermission(
            this,
            Manifest.permission.ACCESS_FINE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED
        val hasCoarse = ContextCompat.checkSelfPermission(
            this,
            Manifest.permission.ACCESS_COARSE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED

        if (!hasFine && !hasCoarse) return

        // Min distance 0f lets AntiCheatEngine apply accuracy-aware stationary deadband
        // while keeping step-confirmed slow walks accurate.
        val request = LocationRequest.Builder(Priority.PRIORITY_HIGH_ACCURACY, 2000L)
            .setMinUpdateIntervalMillis(1000L)
            .setMinUpdateDistanceMeters(0f)
            .build()

        try {
            fusedLocationClient.requestLocationUpdates(
                request,
                locationCallback,
                Looper.getMainLooper()
            )
            isLocationRegistered = true
        } catch (_: SecurityException) {
            isLocationRegistered = false
        }
    }

    private fun startTimerLoop() {
        timerJob?.cancel()
        timerJob = serviceScope.launch {
            while (isActive) {
                delay(1000L)
                val nowMs = if (sessionManager.state.value.isMultiplayer) {
                    ServerClock.nowMs()
                } else {
                    System.currentTimeMillis()
                }
                val shouldAutoFinish = sessionManager.onTimerTick(nowMs)
                updateNotification()
                if (shouldAutoFinish) {
                    sessionManager.finishAndSaveRace()
                    stopTrackingAndService()
                    break
                }
                val snap = sessionManager.state.value
                val mpEndedAt = snap.endedAtServerMs
                if (snap.isMultiplayer && mpEndedAt != null && nowMs >= mpEndedAt + MULTIPLAYER_GRACE_STOP_MS) {
                    // Screen-off safety: stop GPS polling once past the server's 15s grace window
                    // while leaving queued telemetry intact for upload when the UI resumes.
                    stopTrackingAndService()
                    break
                }
            }
        }
    }

    override fun onSensorChanged(event: SensorEvent) {
        when (event.sensor.type) {
            Sensor.TYPE_STEP_COUNTER -> {
                val totalSinceBoot = event.values.firstOrNull() ?: return
                val baseline = stepCounterBaseline
                if (baseline == null || totalSinceBoot < baseline) {
                    // Initialize baseline or recover after hardware sensor reset/rollover
                    stepCounterBaseline = totalSinceBoot
                    DiagnosticLog.info("Sensor", "stepCounterBaseline initialized=$totalSinceBoot")
                } else {
                    val delta = (totalSinceBoot - baseline).toInt()
                    if (delta > 0) {
                        stepCounterBaseline = totalSinceBoot
                        sessionManager.onStepsIncremented(delta)
                    }
                }
            }
            Sensor.TYPE_STEP_DETECTOR -> {
                sessionManager.onStepsIncremented(1)
            }
            Sensor.TYPE_ACCELEROMETER -> {
                if (event.values.size >= 3) {
                    val tsMs = if (sessionManager.state.value.isMultiplayer) {
                        ServerClock.nowMs()
                    } else {
                        System.currentTimeMillis()
                    }
                    sessionManager.onAccelerometerSample(
                        x = event.values[0],
                        y = event.values[1],
                        z = event.values[2],
                        timestampMs = tsMs
                    )
                }
            }
            Sensor.TYPE_GYROSCOPE -> {
                if (event.values.size >= 3) {
                    sessionManager.onGyroscopeSample(
                        x = event.values[0],
                        y = event.values[1],
                        z = event.values[2]
                    )
                }
            }
        }
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit

    private fun stopTrackingAndService() {
        timerJob?.cancel()
        if (areMotionSensorsRegistered || areStepSensorsRegistered) {
            runCatching { sensorManager?.unregisterListener(this) }
            areMotionSensorsRegistered = false
            areStepSensorsRegistered = false
        }
        sensorThread?.quitSafely()
        sensorThread = null
        sensorHandler = null
        stepCounterBaseline = null
        lastAcceptedFixTimeMs = 0L
        sessionAnchorElapsedNanos = 0L
        sessionAnchorUtcMs = 0L
        if (isLocationRegistered) {
            runCatching { fusedLocationClient.removeLocationUpdates(locationCallback) }
            isLocationRegistered = false
        }
        runCatching { stopForeground(STOP_FOREGROUND_REMOVE) }
        stopSelf()
    }

    override fun onDestroy() {
        timerJob?.cancel()
        if (areMotionSensorsRegistered || areStepSensorsRegistered) {
            runCatching { sensorManager?.unregisterListener(this) }
            areMotionSensorsRegistered = false
            areStepSensorsRegistered = false
        }
        sensorThread?.quitSafely()
        sensorThread = null
        sensorHandler = null
        if (isLocationRegistered) {
            runCatching { fusedLocationClient.removeLocationUpdates(locationCallback) }
            isLocationRegistered = false
        }
        serviceScope.cancel()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun isLocationMocked(location: Location): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            location.isMock
        } else {
            @Suppress("DEPRECATION")
            location.isFromMockProvider
        }
    }

    private fun createNotificationChannel() {
        val localized = LocaleManager.createLocalizedContext(this, LocaleManager.currentLanguage)
        val manager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val channel = NotificationChannel(
            CHANNEL_ID,
            localized.getString(R.string.tracking_channel_name),
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            description = localized.getString(R.string.tracking_channel_description)
        }
        manager.createNotificationChannel(channel)
    }

    private fun buildNotification(): Notification {
        val language = LocaleManager.currentLanguage
        val localized = LocaleManager.createLocalizedContext(this, language)
        val snapshot = sessionManager.state.value
        val openAppIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val statusLabel = localized.getString(
            if (snapshot.lifecycle == TrackingLifecycleState.PAUSED) R.string.status_paused_label else R.string.status_live_label
        )
        val distText = "${LocaleManager.formatDecimal(snapshot.distanceKm, 2, language)} ${localized.getString(R.string.unit_km)}"
        val timeText = LocaleManager.formatTimer(snapshot.elapsedSeconds, language)
        val stepsText = LocaleManager.formatInteger(snapshot.steps, language)

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_launcher_foreground)
            .setContentTitle(localized.getString(R.string.notif_tracking_title, statusLabel))
            .setContentText(localized.getString(R.string.notif_tracking_body, distText, timeText, stepsText))
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(openAppIntent)
            .build()
    }

    private fun updateNotification() {
        val manager = getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
        runCatching {
            manager.notify(NOTIFICATION_ID, buildNotification())
        }.onFailure { err ->
            Log.w(TAG, "Unable to update tracking notification: ${err.message}")
        }
    }

    companion object {
        private const val TAG = "TrackingFgService"
        private const val CHANNEL_ID = "walking_together_tracking"
        private const val NOTIFICATION_ID = 4021
        private const val MAX_FIX_AGE_NANOS = 10_000_000_000L
        private const val MULTIPLAYER_GRACE_STOP_MS = 20_000L

        const val ACTION_START = "com.example.tracking.START"
        const val ACTION_REFRESH_PERMISSIONS = "com.example.tracking.REFRESH_PERMISSIONS"
        const val ACTION_PAUSE = "com.example.tracking.PAUSE"
        const val ACTION_RESUME = "com.example.tracking.RESUME"
        const val ACTION_STOP = "com.example.tracking.STOP"
        const val EXTRA_SESSION_ID = "com.example.tracking.EXTRA_SESSION_ID"

        fun startService(context: Context, action: String, sessionId: String? = null) {
            val appContext = context.applicationContext
            val intent = Intent(appContext, TrackingForegroundService::class.java).apply {
                this.action = action
                if (sessionId != null) {
                    putExtra(EXTRA_SESSION_ID, sessionId)
                }
            }
            runCatching {
                if (action == ACTION_START) {
                    ContextCompat.startForegroundService(appContext, intent)
                } else {
                    appContext.startService(intent)
                }
            }.onFailure { err ->
                Log.w(TAG, "Unable to dispatch tracking service action $action: ${err.message}")
            }
        }
    }
}
