package com.example.tracking

import android.util.Log

/**
 * Safe structured diagnostic logger for fresh-install initialization, permission state,
 * sensor registration, GPS lock, foreground service lifecycle, and telemetry uploads.
 *
 * SECURITY: Never pass passwords, JWTs, refresh tokens, emails, API keys, or secrets here.
 */
object DiagnosticLog {
    private const val TAG = "FreshInstallDiag"

    fun info(stage: String, message: String) {
        runCatching { Log.i(TAG, "[$stage] $message") }
    }

    fun warn(stage: String, message: String) {
        runCatching { Log.w(TAG, "[$stage] $message") }
    }
}
