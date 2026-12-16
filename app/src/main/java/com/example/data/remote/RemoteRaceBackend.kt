package com.example.data.remote

import com.example.domain.logic.LevelCalculator
import com.example.domain.model.LeaderboardEntry
import com.example.domain.model.LivePublicRace
import com.example.domain.model.RaceResult
import com.example.domain.model.UserAggregateStats
import com.example.domain.model.UserProfile
import kotlin.math.roundToInt

/**
 * Backend-ready service boundary designed so Firebase Firestore / Cloud Functions
 * or a custom REST/WebSocket API can replace [LocalCommunityBackendAdapter]
 * without changing ViewModels or UI layers.
 */
interface RemoteRaceBackend {
    suspend fun syncRaceResult(userId: String, result: RaceResult): Result<Unit>
    suspend fun fetchLeaderboardCompetitors(
        currentUser: UserProfile,
        userStats: UserAggregateStats
    ): List<LeaderboardEntry>
    suspend fun fetchLivePublicRaces(): List<LivePublicRace>
    suspend fun generateFriendInviteCode(raceTitle: String): String
}

/**
 * Offline-capable MVP implementation of [RemoteRaceBackend].
 * Merges the local runner's actual Room-backed statistics into the community
 * leaderboard and provides active public/friend race matchups for discovery.
 *
 * Future integration point: Swap this class with a Firestore or Retrofit
 * implementation in [WalkingTogetherApp] container wiring.
 */
class LocalCommunityBackendAdapter : RemoteRaceBackend {

    override suspend fun syncRaceResult(userId: String, result: RaceResult): Result<Unit> {
        // MVP: Stored durably in Room locally; queued for future cloud sync.
        return Result.success(Unit)
    }

    override suspend fun fetchLeaderboardCompetitors(
        currentUser: UserProfile,
        userStats: UserAggregateStats
    ): List<LeaderboardEntry> {
        val communitySeeds = listOf(
            LeaderboardEntry("seed_1", "Daniel K.", 128.7, 12, LevelCalculator.calculate(128_700.0).level),
            LeaderboardEntry("seed_2", "Sophie L.", 102.4, 9, LevelCalculator.calculate(102_400.0).level),
            LeaderboardEntry("seed_3", "James T.", 89.6, 7, LevelCalculator.calculate(89_600.0).level),
            LeaderboardEntry("seed_4", "Olivia M.", 76.3, 6, LevelCalculator.calculate(76_300.0).level),
            LeaderboardEntry("seed_5", "Noah P.", 65.8, 5, LevelCalculator.calculate(65_800.0).level),
            LeaderboardEntry("seed_6", "Emily R.", 58.9, 4, LevelCalculator.calculate(58_900.0).level),
            LeaderboardEntry("seed_7", "Liam S.", 50.2, 4, LevelCalculator.calculate(50_200.0).level),
            LeaderboardEntry("seed_8", "Maya V.", 31.5, 2, LevelCalculator.calculate(31_500.0).level),
            LeaderboardEntry("seed_9", "Sam H.", 14.2, 1, LevelCalculator.calculate(14_200.0).level)
        )

        val currentUserEntry = LeaderboardEntry(
            id = currentUser.id,
            name = "${currentUser.displayName} (You)",
            totalDistanceKm = ((userStats.totalDistanceKm * 100.0).roundToInt()) / 100.0,
            totalWins = userStats.totalWins,
            level = userStats.levelProgress.level,
            isCurrentUser = true
        )

        return communitySeeds + currentUserEntry
    }

    override suspend fun fetchLivePublicRaces(): List<LivePublicRace> {
        return listOf(
            LivePublicRace(
                id = "live_1",
                participantA = "Sam",
                participantB = "Maya",
                distanceAKm = 5.24,
                distanceBKm = 4.89,
                modeLabel = "30m Sprint",
                durationMinutes = 30,
                minutesElapsed = 22
            ),
            LivePublicRace(
                id = "live_2",
                participantA = "Jordan",
                participantB = "Elena",
                distanceAKm = 3.18,
                distanceBKm = 3.45,
                modeLabel = "15m Sprint",
                durationMinutes = 15,
                minutesElapsed = 11
            ),
            LivePublicRace(
                id = "live_3",
                participantA = "Daniel",
                participantB = "Olivia",
                distanceAKm = 18.60,
                distanceBKm = 17.95,
                modeLabel = "24h Endurance",
                durationMinutes = 1440,
                minutesElapsed = 410
            )
        )
    }

    override suspend fun generateFriendInviteCode(raceTitle: String): String {
        val chars = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789"
        val suffix = (1..5).map { chars.random() }.joinToString("")
        return "WT-$suffix"
    }
}
