package com.example.data.remote

import android.os.SystemClock
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone
import kotlin.math.ceil

/**
 * Monotonic server-clock synchronizer used to compute exact race countdowns,
 * elapsed time, and remaining time independent of local device wall-clock skew.
 */
object ServerClock {
    @Volatile
    private var syncedServerEpochMs: Long? = null

    @Volatile
    private var syncedElapsedRealtimeMs: Long = 0L

    @Volatile
    private var elapsedRealtimeProvider: () -> Long = {
        runCatching { SystemClock.elapsedRealtime() }.getOrElse { System.currentTimeMillis() }
    }

    @Volatile
    private var wallClockProvider: () -> Long = { System.currentTimeMillis() }

    /**
     * Calibrates the monotonic offset from an authoritative UTC ISO-8601 `server_time`.
     */
    fun syncFromIso(serverTimeIso: String?) {
        val parsed = parseIsoUtcMillis(serverTimeIso) ?: return
        syncFromEpochMs(parsed)
    }

    /**
     * Calibrates the monotonic offset from an authoritative UTC epoch timestamp in millis.
     */
    fun syncFromEpochMs(serverEpochMs: Long) {
        if (serverEpochMs <= 0L) return
        val nowMono = elapsedRealtimeProvider()
        syncedServerEpochMs = serverEpochMs
        syncedElapsedRealtimeMs = nowMono
    }

    /**
     * Returns current best estimate of authoritative UTC server time in milliseconds.
     * Advances monotonically once calibrated so device wall-clock changes cannot shift timers.
     */
    fun nowMs(): Long {
        val baseServer = syncedServerEpochMs
        return if (baseServer != null) {
            val delta = (elapsedRealtimeProvider() - syncedElapsedRealtimeMs).coerceAtLeast(0L)
            baseServer + delta
        } else {
            wallClockProvider()
        }
    }

    fun isSynced(): Boolean = syncedServerEpochMs != null

    /**
     * Computes remaining countdown seconds using immutable server timestamps (`startedAt`
     * preferred, falling back to `countdownStartedAt + countdownSeconds`).
     */
    fun countdownRemainingSeconds(
        startedAtIso: String?,
        countdownStartedAtIso: String?,
        countdownSeconds: Int,
        referenceNowMs: Long = nowMs()
    ): Int {
        val targetStartMs = parseIsoUtcMillis(startedAtIso)
            ?: parseIsoUtcMillis(countdownStartedAtIso)?.plus(countdownSeconds.coerceAtLeast(1) * 1000L)
            ?: return countdownSeconds.coerceAtLeast(0)
        val remainingMs = (targetStartMs - referenceNowMs).coerceAtLeast(0L)
        return ceil(remainingMs / 1000.0).toInt()
    }

    /**
     * Computes elapsed and remaining seconds for a server-authoritative race directly from
     * immutable `startedAtMs` and `endedAtMs` (never incrementing locally with +1 / -1).
     */
    fun computeRaceClock(
        startedAtMs: Long,
        endedAtMs: Long?,
        durationMinutes: Int,
        referenceNowMs: Long = nowMs()
    ): Pair<Long, Long> {
        val totalDurationSec = (durationMinutes.coerceAtLeast(1) * 60L)
        val resolvedEndMs = endedAtMs ?: (startedAtMs + totalDurationSec * 1000L)
        val totalSpanSec = ((resolvedEndMs - startedAtMs) / 1000L).coerceAtLeast(1L)
        if (referenceNowMs < startedAtMs) {
            return 0L to totalSpanSec
        }
        val elapsedSec = ((referenceNowMs - startedAtMs) / 1000L).coerceIn(0L, totalSpanSec)
        val remainingSec = ((resolvedEndMs - referenceNowMs) / 1000L).coerceAtLeast(0L)
        return elapsedSec to remainingSec
    }

    private val isoRegex = Regex(
        """^(\d{4}-\d{2}-\d{2}T\d{2}:\d{2}:\d{2})(?:\.(\d+))?(Z|[+-]\d{2}:?\d{2})$"""
    )

    fun parseIsoUtcMillis(iso: String?): Long? {
        if (iso.isNullOrBlank()) return null
        val trimmed = iso.trim()
        val match = isoRegex.matchEntire(trimmed)
        if (match != null) {
            val base = match.groupValues[1]
            val fracRaw = match.groupValues[2]
            val zoneRaw = match.groupValues[3]
            val millis = when {
                fracRaw.isEmpty() -> "000"
                fracRaw.length >= 3 -> fracRaw.substring(0, 3)
                else -> fracRaw.padEnd(3, '0')
            }
            val zoneOffsetMs = if (zoneRaw == "Z") {
                0L
            } else {
                val sign = if (zoneRaw.startsWith("-")) -1L else 1L
                val digits = zoneRaw.substring(1).replace(":", "")
                val hours = digits.substring(0, 2).toLongOrNull() ?: return null
                val mins = digits.substring(2, 4).toLongOrNull() ?: return null
                sign * (hours * 3_600_000L + mins * 60_000L)
            }
            val normalizedUtc = "$base.$millis"
            val baseUtcMs = runCatching {
                SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSS", Locale.US).apply {
                    timeZone = TimeZone.getTimeZone("UTC")
                    isLenient = false
                }.parse(normalizedUtc)?.time
            }.getOrNull() ?: return null
            return baseUtcMs - zoneOffsetMs
        }
        val patterns = listOf(
            "yyyy-MM-dd'T'HH:mm:ss.SSS'Z'",
            "yyyy-MM-dd'T'HH:mm:ss'Z'"
        )
        for (pattern in patterns) {
            val parsed = runCatching {
                SimpleDateFormat(pattern, Locale.US).apply {
                    timeZone = TimeZone.getTimeZone("UTC")
                    isLenient = false
                }.parse(trimmed)?.time
            }.getOrNull()
            if (parsed != null) return parsed
        }
        return null
    }

    internal fun resetForTest(
        elapsedProvider: (() -> Long)? = null,
        wallProvider: (() -> Long)? = null
    ) {
        syncedServerEpochMs = null
        syncedElapsedRealtimeMs = 0L
        elapsedRealtimeProvider = elapsedProvider ?: {
            runCatching { SystemClock.elapsedRealtime() }.getOrElse { System.currentTimeMillis() }
        }
        wallClockProvider = wallProvider ?: { System.currentTimeMillis() }
    }
}
