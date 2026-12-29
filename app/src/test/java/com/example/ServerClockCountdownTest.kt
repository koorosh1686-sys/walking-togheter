package com.example

import com.example.data.remote.ServerClock
import com.example.data.repository.RaceRepository
import com.example.i18n.AppLanguage
import com.example.i18n.LocaleManager
import com.example.tracking.TrackingSessionManager
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import com.example.domain.model.LeaderboardCategory
import com.example.domain.model.LeaderboardEntry
import com.example.domain.model.LivePublicRace
import com.example.domain.model.RaceMode
import com.example.domain.model.RaceResult
import com.example.domain.model.TrainingPlanDay
import com.example.domain.model.UserAggregateStats
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
import org.junit.Test

class ServerClockCountdownTest {

    @After
    fun tearDown() {
        ServerClock.resetForTest()
    }

    @Test
    fun twoPhonesWithOppositeWallClockSkew_computeIdenticalCountdownAndElapsed() {
        val serverNow = 1_800_000_000_000L
        val startedAt = serverNow + 5_000L
        val endedAt = startedAt + 600_000L
        val startedAtIso = formatIso(startedAt)
        val countdownStartedAtIso = formatIso(serverNow)

        // Phone A has +15s local wall clock skew
        var monoA = 100_000L
        ServerClock.resetForTest(
            elapsedProvider = { monoA },
            wallProvider = { serverNow + 15_000L }
        )
        ServerClock.syncFromEpochMs(serverNow)
        val countdownPhoneA = ServerClock.countdownRemainingSeconds(startedAtIso, countdownStartedAtIso, 5)
        monoA += 7_000L
        val (elapsedA, remainingA) = ServerClock.computeRaceClock(startedAt, endedAt, 10)

        // Phone B has -30s local wall clock skew
        var monoB = 500_000L
        ServerClock.resetForTest(
            elapsedProvider = { monoB },
            wallProvider = { serverNow - 30_000L }
        )
        ServerClock.syncFromEpochMs(serverNow)
        val countdownPhoneB = ServerClock.countdownRemainingSeconds(startedAtIso, countdownStartedAtIso, 5)
        monoB += 7_000L
        val (elapsedB, remainingB) = ServerClock.computeRaceClock(startedAt, endedAt, 10)

        assertEquals(5, countdownPhoneA)
        assertEquals(countdownPhoneA, countdownPhoneB)
        assertEquals(2L, elapsedA)
        assertEquals(elapsedA, elapsedB)
        assertEquals(598L, remainingA)
        assertEquals(remainingA, remainingB)
    }

    @Test
    fun reconnectDuringAndAfterCountdown_preservesExactRemainingAndNeverRestarts() {
        val t0 = 1_800_000_000_000L
        val startedAt = t0 + 5_000L
        val endedAt = startedAt + 600_000L
        val startIso = formatIso(startedAt)
        val countdownStartIso = formatIso(t0)

        // Reconnect 2.2s into countdown -> 3s remaining (never reset to 5s)
        var mono = 10_000L
        ServerClock.resetForTest(elapsedProvider = { mono })
        ServerClock.syncFromEpochMs(t0 + 2_200L)
        assertEquals(3, ServerClock.countdownRemainingSeconds(startIso, countdownStartIso, 5))

        // Reconnect 12s after race started -> 0s countdown, 12s elapsed, 588s remaining
        ServerClock.syncFromEpochMs(startedAt + 12_000L)
        assertEquals(0, ServerClock.countdownRemainingSeconds(startIso, countdownStartIso, 5))
        val (elapsed, remaining) = ServerClock.computeRaceClock(startedAt, endedAt, 10)
        assertEquals(12L, elapsed)
        assertEquals(588L, remaining)
    }

    @Test
    fun trackingSessionManager_staysZeroBeforeStart_andComputesFromServerStartAfter() {
        val serverNow = 1_800_000_000_000L
        val startedAt = serverNow + 5_000L
        val endedAt = startedAt + 1440 * 60_000L // 24-hour Endurance
        ServerClock.resetForTest(elapsedProvider = { 10_000L })
        ServerClock.syncFromEpochMs(serverNow)

        val repo = object : RaceRepository {
            override val isBackendConfigured: Boolean = false
            override fun observeRaceHistory(): Flow<List<RaceResult>> = emptyFlow()
            override fun observeUserStats(): Flow<UserAggregateStats> = emptyFlow()
            override fun observeTrainingPlan(): Flow<List<TrainingPlanDay>> = emptyFlow()
            override suspend fun saveRaceResult(result: RaceResult, authenticatedUid: String): Long = 1L
            override suspend fun getRaceById(raceId: Long): RaceResult? = null
            override suspend fun toggleTrainingDay(dayNumber: Int, completed: Boolean) = Unit
            override suspend fun getLeaderboard(category: LeaderboardCategory, currentUserId: String): Result<List<LeaderboardEntry>> = Result.success(emptyList())
            override suspend fun getLivePublicRaces(): Result<List<LivePublicRace>> = Result.success(emptyList())
            override suspend fun createFriendInviteCode(mode: RaceMode, durationMinutes: Int): Result<String> = Result.success("")
            override suspend fun joinRaceByInviteCode(code: String): Result<String> = Result.success("")
        }
        val manager = TrackingSessionManager(repo)
        manager.beginMultiplayerSession(
            roomId = "endurance-1",
            roomName = "24h Test",
            durationMinutes = 1440,
            weightKg = 70f,
            hasStepSensor = true,
            startedAtMs = startedAt,
            endedAtMs = endedAt,
            raceType = "endurance"
        )

        // Tick before startedAt -> elapsed stays 0, does not expire
        val expiredBefore = manager.onTimerTick(serverNow + 3_000L)
        assertFalse(expiredBefore)
        assertEquals(0L, manager.state.value.elapsedSeconds)
        assertEquals(86_400L, manager.state.value.remainingSeconds)

        // Tick 90s after start -> elapsed jumps strictly to 90s (not +1!)
        manager.onTimerTick(startedAt + 90_000L)
        assertEquals(90L, manager.state.value.elapsedSeconds)
        assertEquals(86_310L, manager.state.value.remainingSeconds)
        assertEquals("23:58:30", LocaleManager.formatTimer(manager.state.value.remainingSeconds, AppLanguage.ENGLISH))
    }

    private fun formatIso(ms: Long): String {
        val sdf = java.text.SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'", java.util.Locale.US)
        sdf.timeZone = java.util.TimeZone.getTimeZone("UTC")
        return sdf.format(java.util.Date(ms))
    }
}
