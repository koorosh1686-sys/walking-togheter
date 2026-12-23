package com.example.ui.viewmodel

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorManager
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.domain.model.RaceConfiguration
import com.example.tracking.LiveTrackingState
import com.example.tracking.TrackingForegroundService
import com.example.tracking.TrackingSessionManager
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

class ActiveTrackingViewModel(
    private val sessionManager: TrackingSessionManager
) : ViewModel() {

    val trackingState: StateFlow<LiveTrackingState> = sessionManager.state

    fun startRace(
        context: Context,
        config: RaceConfiguration,
        userWeightKg: Float
    ) {
        val appContext = context.applicationContext
        val sensorManager = appContext.getSystemService(Context.SENSOR_SERVICE) as? SensorManager
        val hasStepSensor = sensorManager?.getDefaultSensor(Sensor.TYPE_STEP_COUNTER) != null ||
            sensorManager?.getDefaultSensor(Sensor.TYPE_STEP_DETECTOR) != null

        sessionManager.beginSession(
            config = config,
            weightKg = userWeightKg,
            hasStepSensor = hasStepSensor
        )
        TrackingForegroundService.startService(appContext, TrackingForegroundService.ACTION_START)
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
        viewModelScope.launch {
            val savedId = sessionManager.finishAndSaveRace()
            TrackingForegroundService.startService(appContext, TrackingForegroundService.ACTION_STOP)
            onSaved(savedId)
        }
    }

    fun clearCompletedSession() {
        sessionManager.resetToIdle()
    }

    class Factory(
        private val sessionManager: TrackingSessionManager
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return ActiveTrackingViewModel(sessionManager) as T
        }
    }
}
