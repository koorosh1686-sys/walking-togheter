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
import android.os.IBinder
import android.os.Looper
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.example.MainActivity
import com.example.R
import com.example.WalkingTogetherApp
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
    private lateinit var sensorManager: SensorManager
    private lateinit var sessionManager: TrackingSessionManager

    private var stepCounterBaseline: Float? = null
    private var stepCounterSensor: Sensor? = null
    private var stepDetectorSensor: Sensor? = null
    private var accelerometerSensor: Sensor? = null
    private var isLocationRegistered = false

    private val locationCallback = object : LocationCallback() {
        override fun onLocationResult(result: LocationResult) {
            for (location in result.locations) {
                val isMock = isLocationMocked(location)
                sessionManager.onLocationUpdate(
                    latitude = location.latitude,
                    longitude = location.longitude,
                    accuracyMeters = location.accuracy,
                    speedMps = if (location.hasSpeed()) location.speed else 0f,
                    isMock = isMock,
                    timestampMs = System.currentTimeMillis()
                )
            }
        }
    }

    override fun onCreate() {
        super.onCreate()
        val app = application as WalkingTogetherApp
        sessionManager = app.container.trackingSessionManager
        fusedLocationClient = LocationServices.getFusedLocationProviderClient(this)
        sensorManager = getSystemService(Context.SENSOR_SERVICE) as SensorManager

        stepCounterSensor = sensorManager.getDefaultSensor(Sensor.TYPE_STEP_COUNTER)
        stepDetectorSensor = sensorManager.getDefaultSensor(Sensor.TYPE_STEP_DETECTOR)
        accelerometerSensor = sensorManager.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)

        createNotificationChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_START -> {
                promoteToForeground()
                registerSensors()
                registerLocationUpdates()
                startTimerLoop()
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
        }
        return START_STICKY
    }

    private fun promoteToForeground() {
        val notification = buildNotification()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION
            )
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    private fun registerSensors() {
        stepCounterBaseline = null
        val hasActivityPermission = Build.VERSION.SDK_INT < Build.VERSION_CODES.Q ||
            ContextCompat.checkSelfPermission(
                this,
                Manifest.permission.ACTIVITY_RECOGNITION
            ) == PackageManager.PERMISSION_GRANTED

        if (hasActivityPermission) {
            stepCounterSensor?.let {
                sensorManager.registerListener(this, it, SensorManager.SENSOR_DELAY_NORMAL)
            } ?: stepDetectorSensor?.let {
                sensorManager.registerListener(this, it, SensorManager.SENSOR_DELAY_NORMAL)
            }
        }

        accelerometerSensor?.let {
            sensorManager.registerListener(this, it, SensorManager.SENSOR_DELAY_GAME)
        }
    }

    private fun registerLocationUpdates() {
        if (isLocationRegistered) return
        val hasFine = ContextCompat.checkSelfPermission(
            this,
            Manifest.permission.ACCESS_FINE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED
        val hasCoarse = ContextCompat.checkSelfPermission(
            this,
            Manifest.permission.ACCESS_COARSE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED

        if (!hasFine && !hasCoarse) return

        val request = LocationRequest.Builder(Priority.PRIORITY_HIGH_ACCURACY, 2000L)
            .setMinUpdateIntervalMillis(1000L)
            .setMinUpdateDistanceMeters(1.5f)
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
                val shouldAutoFinish = sessionManager.onTimerTick(System.currentTimeMillis())
                updateNotification()
                if (shouldAutoFinish) {
                    sessionManager.finishAndSaveRace()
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
                if (baseline == null) {
                    stepCounterBaseline = totalSinceBoot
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
                    sessionManager.onAccelerometerSample(
                        x = event.values[0],
                        y = event.values[1],
                        z = event.values[2],
                        timestampMs = System.currentTimeMillis()
                    )
                }
            }
        }
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit

    private fun stopTrackingAndService() {
        timerJob?.cancel()
        sensorManager.unregisterListener(this)
        if (isLocationRegistered) {
            fusedLocationClient.removeLocationUpdates(locationCallback)
            isLocationRegistered = false
        }
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    override fun onDestroy() {
        timerJob?.cancel()
        sensorManager.unregisterListener(this)
        if (isLocationRegistered) {
            fusedLocationClient.removeLocationUpdates(locationCallback)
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
        val manager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        manager.notify(NOTIFICATION_ID, buildNotification())
    }

    companion object {
        private const val CHANNEL_ID = "walking_together_tracking"
        private const val NOTIFICATION_ID = 4021

        const val ACTION_START = "com.example.tracking.START"
        const val ACTION_PAUSE = "com.example.tracking.PAUSE"
        const val ACTION_RESUME = "com.example.tracking.RESUME"
        const val ACTION_STOP = "com.example.tracking.STOP"

        fun startService(context: Context, action: String) {
            val intent = Intent(context, TrackingForegroundService::class.java).apply {
                this.action = action
            }
            if (action == ACTION_START) {
                ContextCompat.startForegroundService(context, intent)
            } else {
                context.startService(intent)
            }
        }
    }
}
