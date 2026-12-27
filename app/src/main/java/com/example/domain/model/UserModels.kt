package com.example.domain.model

enum class AccountMode(val label: String) {
    GUEST("Guest Mode"),
    EMAIL("Email Account")
}

data class UserProfile(
    val id: String = "",
    val backendUserId: String = "",
    val username: String? = null,
    val displayName: String = "Runner",
    val email: String? = null,
    val emailVerified: Boolean = false,
    val bio: String? = null,
    val friendCode: String? = null,
    val accountMode: AccountMode = AccountMode.GUEST,
    val weightKg: Float = 70f,
    val dailyGoalKm: Float = 5f,
    val hasCompletedOnboarding: Boolean = false,
    val preferredLocale: String = "en",
    val showOnlineStatus: Boolean = true,
    val showLastSeen: Boolean = true
)

data class UserAggregateStats(
    val totalDistanceMeters: Double,
    val totalWins: Int,
    val totalCalories: Double,
    val totalRacesCompleted: Int,
    val validRacesCount: Int,
    val levelProgress: LevelProgress
) {
    val totalDistanceKm: Double get() = totalDistanceMeters / 1000.0
}

enum class LeaderboardCategory(val label: String) {
    TOP_DISTANCE("TOP DISTANCE"),
    MOST_WINS("MOST WINS"),
    HIGHEST_LEVEL("HIGHEST LEVEL")
}

data class LeaderboardEntry(
    val id: String,
    val name: String,
    val totalDistanceKm: Double,
    val totalWins: Int,
    val level: Int,
    val isCurrentUser: Boolean = false
)

data class LivePublicRace(
    val id: String,
    val participantA: String,
    val participantB: String,
    val distanceAKm: Double,
    val distanceBKm: Double,
    val modeLabel: String,
    val durationMinutes: Int,
    val minutesElapsed: Int
)

data class TrainingPlanDay(
    val dayNumber: Int,
    val title: String,
    val targetDurationMinutes: Int,
    val focus: String,
    val tip: String,
    val isCompleted: Boolean = false
)

data class AuthActionState(
    val isLoading: Boolean = false,
    val errorMessage: String? = null,
    val infoMessage: String? = null,
    val errorResId: Int? = null,
    val infoResId: Int? = null,
    val messageArg: String? = null
)
