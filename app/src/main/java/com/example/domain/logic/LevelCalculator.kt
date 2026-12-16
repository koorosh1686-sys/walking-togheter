package com.example.domain.logic

import com.example.domain.model.LevelProgress
import kotlin.math.floor

/**
 * Calculates user level and progress toward the next level.
 * Rule: Users gain 1 level for every 10 kilometers of recorded valid distance.
 * Level 1 covers 0.0 - 9.999 km, Level 2 covers 10.0 - 19.999 km, etc.
 */
object LevelCalculator {
    const val KM_PER_LEVEL = 10.0

    fun calculate(totalDistanceMeters: Double): LevelProgress {
        val safeKm = (totalDistanceMeters / 1000.0).coerceAtLeast(0.0)
        val completedLevels = floor(safeKm / KM_PER_LEVEL).toInt()
        val level = completedLevels + 1
        val currentStart = completedLevels * KM_PER_LEVEL
        val nextTarget = level * KM_PER_LEVEL
        val fraction = ((safeKm - currentStart) / KM_PER_LEVEL).toFloat().coerceIn(0f, 1f)

        return LevelProgress(
            level = level,
            totalDistanceKm = safeKm,
            currentLevelStartKm = currentStart,
            nextLevelTargetKm = nextTarget,
            progressFraction = fraction
        )
    }
}

/**
 * Estimates calories burned during walking/running and computes running pace.
 * Uses body weight (defaults to 70 kg when unset) with MET-adjusted speed scaling.
 */
object FitnessMetricsCalculator {
    const val DEFAULT_WEIGHT_KG = 70f

    /**
     * Calculates incremental calories burned over [deltaSeconds] at [speedMps].
     * Standard energy cost of walking/running is ~0.92 - 1.03 kcal per kg per km,
     * blended with time-based MET expenditure for stationary/low-speed movement.
     */
    fun estimateCaloriesForSegment(
        distanceDeltaMeters: Double,
        deltaSeconds: Double,
        weightKg: Float
    ): Double {
        val effectiveWeight = if (weightKg > 20f) weightKg else DEFAULT_WEIGHT_KG
        if (deltaSeconds <= 0.0) return 0.0

        val speedKmh = if (deltaSeconds > 0.0) (distanceDeltaMeters / 1000.0) / (deltaSeconds / 3600.0) else 0.0
        val met = when {
            speedKmh < 2.0 -> 2.3
            speedKmh < 5.0 -> 3.5
            speedKmh < 7.5 -> 6.0
            speedKmh < 10.0 -> 9.0
            speedKmh < 13.0 -> 11.5
            else -> 13.5
        }
        // Standard MET formula: kcal/min = (MET * 3.5 * weightKg) / 200
        return (met * 3.5 * effectiveWeight / 200.0) * (deltaSeconds / 60.0)
    }

    /**
     * Computes average pace in seconds per kilometer. Returns 0 when distance < 10m.
     */
    fun calculatePaceSecPerKm(distanceMeters: Double, elapsedSeconds: Long): Int {
        if (distanceMeters < 10.0 || elapsedSeconds <= 0L) return 0
        val distanceKm = distanceMeters / 1000.0
        return (elapsedSeconds / distanceKm).toInt().coerceIn(60, 3599)
    }

    fun formatPace(paceSecPerKm: Int): String {
        if (paceSecPerKm <= 0) return "--:--"
        val mins = paceSecPerKm / 60
        val secs = paceSecPerKm % 60
        return "%d:%02d".format(mins, secs)
    }

    fun formatDuration(totalSeconds: Long): String {
        val safe = totalSeconds.coerceAtLeast(0L)
        val hours = safe / 3600
        val minutes = (safe % 3600) / 60
        val seconds = safe % 60
        return if (hours > 0) {
            "%d:%02d:%02d".format(hours, minutes, seconds)
        } else {
            "%02d:%02d".format(minutes, seconds)
        }
    }
}
