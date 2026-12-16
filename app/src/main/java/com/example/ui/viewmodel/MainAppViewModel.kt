package com.example.ui.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.data.repository.RaceRepository
import com.example.data.repository.UserRepository
import com.example.domain.logic.LevelCalculator
import com.example.domain.model.LeaderboardCategory
import com.example.domain.model.LeaderboardEntry
import com.example.domain.model.LivePublicRace
import com.example.domain.model.RaceResult
import com.example.domain.model.TrainingPlanDay
import com.example.domain.model.UserAggregateStats
import com.example.domain.model.UserProfile
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class MainAppViewModel(
    private val raceRepository: RaceRepository,
    private val userRepository: UserRepository
) : ViewModel() {

    val loadedUserProfile: StateFlow<UserProfile?> = userRepository.userProfile
        .stateIn(viewModelScope, SharingStarted.Eagerly, null)

    val userProfile: StateFlow<UserProfile> = userRepository.userProfile
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), UserProfile())

    val userStats: StateFlow<UserAggregateStats> = raceRepository.observeUserStats()
        .stateIn(
            viewModelScope,
            SharingStarted.WhileSubscribed(5000),
            UserAggregateStats(
                totalDistanceMeters = 0.0,
                totalWins = 0,
                totalCalories = 0.0,
                totalRacesCompleted = 0,
                validRacesCount = 0,
                levelProgress = LevelCalculator.calculate(0.0)
            )
        )

    val raceHistory: StateFlow<List<RaceResult>> = raceRepository.observeRaceHistory()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val trainingPlan: StateFlow<List<TrainingPlanDay>> = raceRepository.observeTrainingPlan()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    private val _selectedLeaderboardCategory = MutableStateFlow(LeaderboardCategory.TOP_DISTANCE)
    val selectedLeaderboardCategory: StateFlow<LeaderboardCategory> = _selectedLeaderboardCategory.asStateFlow()

    private val _livePublicRaces = MutableStateFlow<List<LivePublicRace>>(emptyList())
    val livePublicRaces: StateFlow<List<LivePublicRace>> = _livePublicRaces.asStateFlow()

    val leaderboardEntries: StateFlow<List<LeaderboardEntry>> = combine(
        _selectedLeaderboardCategory,
        userProfile,
        userStats
    ) { category, profile, stats ->
        raceRepository.getLeaderboard(category, profile, stats)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    private val _selectedRaceResult = MutableStateFlow<RaceResult?>(null)
    val selectedRaceResult: StateFlow<RaceResult?> = _selectedRaceResult.asStateFlow()

    init {
        refreshLiveRaces()
    }

    fun refreshLiveRaces() {
        viewModelScope.launch {
            _livePublicRaces.value = raceRepository.getLivePublicRaces()
        }
    }

    fun selectLeaderboardCategory(category: LeaderboardCategory) {
        _selectedLeaderboardCategory.value = category
    }

    fun toggleTrainingDay(dayNumber: Int, completed: Boolean) {
        viewModelScope.launch {
            raceRepository.toggleTrainingDay(dayNumber, completed)
        }
    }

    fun updateProfile(displayName: String, weightKg: Float, dailyGoalKm: Float) {
        viewModelScope.launch {
            userRepository.updateProfile(displayName, weightKg, dailyGoalKm)
        }
    }

    fun signInWithEmail(email: String, displayName: String) {
        viewModelScope.launch {
            userRepository.signInWithEmail(email, displayName)
        }
    }

    fun registerAccount(
        displayName: String,
        email: String,
        password: String,
        weightKg: Float,
        dailyGoalKm: Float
    ) {
        viewModelScope.launch {
            userRepository.registerAccount(displayName, email, password, weightKg, dailyGoalKm)
        }
    }

    fun continueAsGuest(displayName: String = "Guest Runner", weightKg: Float = 70f) {
        viewModelScope.launch {
            userRepository.continueAsGuest(displayName, weightKg)
        }
    }

    fun replayOnboarding() {
        viewModelScope.launch {
            userRepository.setOnboardingCompleted(false)
        }
    }

    fun switchToGuestMode() {
        viewModelScope.launch {
            userRepository.switchToGuestMode()
        }
    }

    suspend fun generateInviteCode(raceTitle: String): String {
        return raceRepository.createFriendInviteCode(raceTitle)
    }

    fun openRaceResultById(raceId: Long) {
        viewModelScope.launch {
            _selectedRaceResult.value = raceRepository.getRaceById(raceId)
        }
    }

    fun openRaceResult(result: RaceResult) {
        _selectedRaceResult.value = result
    }

    fun dismissRaceResult() {
        _selectedRaceResult.value = null
    }

    class Factory(
        private val raceRepository: RaceRepository,
        private val userRepository: UserRepository
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return MainAppViewModel(raceRepository, userRepository) as T
        }
    }
}
