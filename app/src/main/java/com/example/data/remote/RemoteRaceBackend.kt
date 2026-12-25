package com.example.data.remote

import com.example.domain.model.LeaderboardCategory
import com.example.domain.model.LeaderboardEntry
import com.example.domain.model.LivePublicRace
import com.example.domain.model.RaceMode
import com.example.domain.model.RaceResult
import kotlinx.coroutines.CancellationException
import kotlin.math.roundToInt

/**
 * Production backend boundary for races, leaderboards, and invites.
 * Never fabricates fake competitors, fake live races, or fake sync successes.
 */
interface RemoteRaceBackend {
    val isBackendConfigured: Boolean
    suspend fun syncRaceResult(userId: String, result: RaceResult): Result<Unit>
    suspend fun fetchLeaderboard(
        category: LeaderboardCategory,
        currentUserId: String
    ): Result<List<LeaderboardEntry>>
    suspend fun fetchLivePublicRaces(): Result<List<LivePublicRace>>
    suspend fun createServerRaceInviteCode(mode: RaceMode, durationMinutes: Int): Result<String>
    suspend fun joinRaceByInviteCode(code: String): Result<ApiRaceDto>
}

class ApiRaceBackend(
    private val networkClient: NetworkClient
) : RemoteRaceBackend {

    override val isBackendConfigured: Boolean
        get() = BackendConfig.isConfigured

    override suspend fun syncRaceResult(userId: String, result: RaceResult): Result<Unit> {
        val api = networkClient.api
            ?: return Result.failure(IllegalStateException("Backend server URL is not configured yet."))
        if (userId.isBlank()) {
            return Result.failure(IllegalStateException("Sign in to sync race results with the server."))
        }
        return try {
            val type = when (result.mode) {
                RaceMode.SPRINT -> "sprint"
                RaceMode.ENDURANCE -> "endurance"
                RaceMode.SOLO -> if (result.isFriendly) "friendly" else "solo"
            }
            val resp = api.syncRace(
                SyncRaceRequest(
                    clientRaceKey = "${userId}-${result.timestampMs}-${result.id}",
                    type = type,
                    durationMinutes = result.durationMinutes,
                    elapsedSeconds = result.elapsedSeconds.toInt().coerceAtLeast(1),
                    distanceMeters = result.distanceMeters,
                    steps = result.steps,
                    calories = result.caloriesBurned,
                    completedAtMs = result.timestampMs,
                    clientSuspicionScore = result.suspicionScore,
                    didWin = result.didWin
                )
            )
            if (resp.success) {
                Result.success(Unit)
            } else {
                Result.failure(IllegalStateException(resp.message ?: "Race sync rejected by server."))
            }
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: Exception) {
            Result.failure(IllegalStateException(BackendConfig.extractApiErrorMessage(e), e))
        }
    }

    override suspend fun fetchLeaderboard(
        category: LeaderboardCategory,
        currentUserId: String
    ): Result<List<LeaderboardEntry>> {
        val api = networkClient.api
            ?: return Result.failure(IllegalStateException("Connect the backend server URL to load global leaderboards."))
        return try {
            val pathCategory = when (category) {
                LeaderboardCategory.TOP_DISTANCE -> "distance"
                LeaderboardCategory.MOST_WINS -> "wins"
                LeaderboardCategory.HIGHEST_LEVEL -> "level"
            }
            val resp = api.getLeaderboard(category = pathCategory)
            val items = resp.data?.items.orEmpty().map { dto ->
                LeaderboardEntry(
                    id = dto.userId,
                    name = dto.displayName,
                    totalDistanceKm = ((dto.totalDistanceKm * 100.0).roundToInt()) / 100.0,
                    totalWins = dto.totalWins,
                    level = dto.level,
                    isCurrentUser = dto.userId == currentUserId
                )
            }
            Result.success(items)
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: Exception) {
            Result.failure(IllegalStateException(BackendConfig.extractApiErrorMessage(e), e))
        }
    }

    override suspend fun fetchLivePublicRaces(): Result<List<LivePublicRace>> {
        val api = networkClient.api
            ?: return Result.failure(IllegalStateException("Connect the backend server URL to load live public races."))
        return try {
            val resp = api.getLiveRaces()
            val mapped = resp.data.orEmpty().map(::mapLivePublicRace)
            Result.success(mapped)
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: Exception) {
            Result.failure(IllegalStateException(BackendConfig.extractApiErrorMessage(e), e))
        }
    }

    override suspend fun createServerRaceInviteCode(mode: RaceMode, durationMinutes: Int): Result<String> {
        val api = networkClient.api
            ?: return Result.failure(IllegalStateException("Backend server is not configured. Invite codes require a live server."))
        return try {
            val type = when (mode) {
                RaceMode.SPRINT -> "sprint"
                RaceMode.ENDURANCE -> "endurance"
                RaceMode.SOLO -> "friendly"
            }
            val resp = api.createRace(
                CreateRaceRequest(
                    type = type,
                    durationMinutes = if (mode == RaceMode.ENDURANCE) 1440 else durationMinutes,
                    isPublic = true,
                    generateInviteCode = true
                )
            )
            val code = resp.data?.inviteCode
            if (!code.isNullOrBlank()) {
                Result.success(code)
            } else {
                Result.failure(IllegalStateException(resp.message ?: "Server did not return an invite code."))
            }
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: Exception) {
            Result.failure(IllegalStateException(BackendConfig.extractApiErrorMessage(e), e))
        }
    }

    override suspend fun joinRaceByInviteCode(code: String): Result<ApiRaceDto> {
        val api = networkClient.api
            ?: return Result.failure(IllegalStateException("Backend server is not configured."))
        return try {
            val resp = api.joinRaceByCode(JoinRaceByCodeRequest(inviteCode = code.trim().uppercase()))
            val race = resp.data
            if (resp.success && race != null) {
                Result.success(race)
            } else {
                Result.failure(IllegalStateException(resp.message ?: "Invalid or expired invite code."))
            }
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: Exception) {
            Result.failure(IllegalStateException(BackendConfig.extractApiErrorMessage(e), e))
        }
    }

    internal companion object {
        fun mapLivePublicRace(dto: ApiRaceDto): LivePublicRace {
            val label = when (dto.type.lowercase()) {
                "endurance" -> "24h Endurance"
                "sprint" -> "${dto.durationMinutes}m Sprint"
                "friendly" -> "Friendly"
                else -> "Solo"
            }
            val first = dto.participants.getOrNull(0)
            val second = dto.participants.getOrNull(1)
            return LivePublicRace(
                id = dto.id,
                participantA = first?.displayName ?: dto.creator?.displayName ?: "Runner",
                participantB = second?.displayName ?: dto.opponent?.displayName ?: "Open Slot",
                distanceAKm = (first?.distanceMeters ?: dto.creatorDistanceMeters) / 1000.0,
                distanceBKm = (second?.distanceMeters ?: dto.opponentDistanceMeters) / 1000.0,
                modeLabel = label,
                durationMinutes = dto.durationMinutes,
                minutesElapsed = (dto.elapsedSeconds / 60).coerceAtLeast(0)
            )
        }
    }
}
