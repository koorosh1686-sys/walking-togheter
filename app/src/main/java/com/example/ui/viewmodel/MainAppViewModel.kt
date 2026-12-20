package com.example.ui.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.data.remote.BackendConfig
import com.example.data.repository.RaceRepository
import com.example.data.repository.UserRepository
import com.example.domain.logic.LevelCalculator
import com.example.domain.model.AuthActionState
import com.example.domain.model.LeaderboardCategory
import com.example.domain.model.LeaderboardEntry
import com.example.domain.model.LivePublicRace
import com.example.domain.model.RaceMode
import com.example.domain.model.RaceResult
import com.example.domain.model.TrainingPlanDay
import com.example.domain.model.UserAggregateStats
import com.example.domain.model.UserProfile
import com.google.firebase.FirebaseNetworkException
import com.google.firebase.auth.FirebaseAuthException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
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

    private val _leaderboardEntries = MutableStateFlow<List<LeaderboardEntry>>(emptyList())
    val leaderboardEntries: StateFlow<List<LeaderboardEntry>> = _leaderboardEntries.asStateFlow()

    private val _leaderboardLoading = MutableStateFlow(false)
    val leaderboardLoading: StateFlow<Boolean> = _leaderboardLoading.asStateFlow()

    private val _leaderboardError = MutableStateFlow<String?>(null)
    val leaderboardError: StateFlow<String?> = _leaderboardError.asStateFlow()

    private val _livePublicRaces = MutableStateFlow<List<LivePublicRace>>(emptyList())
    val livePublicRaces: StateFlow<List<LivePublicRace>> = _livePublicRaces.asStateFlow()

    private val _liveRacesError = MutableStateFlow<String?>(null)
    val liveRacesError: StateFlow<String?> = _liveRacesError.asStateFlow()

    private val _authActionState = MutableStateFlow(AuthActionState())
    val authActionState: StateFlow<AuthActionState> = _authActionState.asStateFlow()

    private val _selectedRaceResult = MutableStateFlow<RaceResult?>(null)
    val selectedRaceResult: StateFlow<RaceResult?> = _selectedRaceResult.asStateFlow()

    val isBackendConfigured: Boolean
        get() = BackendConfig.isConfigured && raceRepository.isBackendConfigured

    init {
        viewModelScope.launch {
            userRepository.restoreSession()
            refreshLiveRaces()
            refreshLeaderboard(_selectedLeaderboardCategory.value)
        }
    }

    fun refreshLiveRaces() {
        viewModelScope.launch {
            raceRepository.getLivePublicRaces()
                .onSuccess {
                    _livePublicRaces.value = it
                    _liveRacesError.value = null
                }
                .onFailure { err ->
                    _livePublicRaces.value = emptyList()
                    _liveRacesError.value = err.message ?: "Unable to load live races."
                }
        }
    }

    fun refreshLeaderboard(category: LeaderboardCategory = _selectedLeaderboardCategory.value) {
        viewModelScope.launch {
            _leaderboardLoading.value = true
            val currentUserId = userProfile.value.backendUserId.ifBlank { userProfile.value.id }
            raceRepository.getLeaderboard(category, currentUserId)
                .onSuccess {
                    _leaderboardEntries.value = it
                    _leaderboardError.value = null
                }
                .onFailure { err ->
                    _leaderboardEntries.value = emptyList()
                    _leaderboardError.value = err.message ?: "Unable to load leaderboard."
                }
            _leaderboardLoading.value = false
        }
    }

    fun selectLeaderboardCategory(category: LeaderboardCategory) {
        _selectedLeaderboardCategory.value = category
        refreshLeaderboard(category)
    }

    fun toggleTrainingDay(dayNumber: Int, completed: Boolean) {
        viewModelScope.launch {
            raceRepository.toggleTrainingDay(dayNumber, completed)
        }
    }

    fun updateProfile(displayName: String, weightKg: Float, dailyGoalKm: Float, bio: String? = null) {
        viewModelScope.launch {
            _authActionState.value = AuthActionState(isLoading = true)
            userRepository.updateProfile(displayName, weightKg, dailyGoalKm, bio)
                .onSuccess {
                    _authActionState.value = AuthActionState(infoMessage = "Profile updated.")
                }
                .onFailure { err ->
                    _authActionState.value = AuthActionState(
                        errorMessage = formatAuthError(err)
                    )
                }
        }
    }

    fun signInWithEmail(email: String, password: String, onSuccess: () -> Unit = {}) {
        viewModelScope.launch {
            _authActionState.value = AuthActionState(isLoading = true)
            userRepository.signInWithEmail(email, password)
                .onSuccess {
                    _authActionState.value = AuthActionState(infoMessage = "Signed in successfully.")
                    refreshLiveRaces()
                    refreshLeaderboard()
                    onSuccess()
                }
                .onFailure { err ->
                    _authActionState.value = AuthActionState(errorMessage = formatAuthError(err))
                }
        }
    }

    fun registerAccount(
        displayName: String,
        email: String,
        password: String,
        weightKg: Float,
        dailyGoalKm: Float,
        onSuccess: () -> Unit = {}
    ) {
        viewModelScope.launch {
            _authActionState.value = AuthActionState(isLoading = true)
            userRepository.registerAccount(displayName, email, password, weightKg, dailyGoalKm)
                .onSuccess {
                    _authActionState.value = AuthActionState(
                        infoMessage = "Account created. Verification email sent."
                    )
                    refreshLiveRaces()
                    refreshLeaderboard()
                    onSuccess()
                }
                .onFailure { err ->
                    _authActionState.value = AuthActionState(errorMessage = formatAuthError(err))
                }
        }
    }

    fun sendPasswordReset(email: String) {
        viewModelScope.launch {
            _authActionState.value = AuthActionState(isLoading = true)
            userRepository.sendPasswordReset(email)
                .onSuccess {
                    _authActionState.value = AuthActionState(
                        infoMessage = "Password reset email sent to ${email.trim()}."
                    )
                }
                .onFailure { err ->
                    _authActionState.value = AuthActionState(errorMessage = formatAuthError(err))
                }
        }
    }

    fun sendEmailVerification() {
        viewModelScope.launch {
            _authActionState.value = AuthActionState(isLoading = true)
            userRepository.sendEmailVerification()
                .onSuccess {
                    _authActionState.value = AuthActionState(
                        infoMessage = "Verification link sent. Check your inbox."
                    )
                }
                .onFailure { err ->
                    _authActionState.value = AuthActionState(errorMessage = formatAuthError(err))
                }
        }
    }

    fun refreshVerificationStatus() {
        viewModelScope.launch {
            _authActionState.value = AuthActionState(isLoading = true)
            userRepository.refreshVerificationStatus()
                .onSuccess { verified ->
                    _authActionState.value = AuthActionState(
                        infoMessage = if (verified) "Your email is verified." else "Email is not verified yet."
                    )
                }
                .onFailure { err ->
                    _authActionState.value = AuthActionState(errorMessage = formatAuthError(err))
                }
        }
    }

    fun continueAsGuest(displayName: String = "Guest Runner", weightKg: Float = 70f) {
        viewModelScope.launch {
            userRepository.continueAsGuest(displayName, weightKg)
            _authActionState.value = AuthActionState()
        }
    }

    fun replayOnboarding() {
        viewModelScope.launch {
            userRepository.setOnboardingCompleted(false)
        }
    }

    fun signOut(onSignedOut: () -> Unit = {}) {
        viewModelScope.launch {
            _authActionState.value = AuthActionState(isLoading = true)
            userRepository.signOut()
                .onSuccess {
                    _authActionState.value = AuthActionState(infoMessage = "Signed out.")
                    onSignedOut()
                }
                .onFailure { err ->
                    _authActionState.value = AuthActionState(errorMessage = formatAuthError(err))
                }
        }
    }

    fun deleteAccount(onDeleted: () -> Unit = {}) {
        viewModelScope.launch {
            _authActionState.value = AuthActionState(isLoading = true)
            userRepository.deleteAccount()
                .onSuccess {
                    _authActionState.value = AuthActionState(infoMessage = "Account deleted.")
                    onDeleted()
                }
                .onFailure { err ->
                    _authActionState.value = AuthActionState(errorMessage = formatAuthError(err))
                }
        }
    }

    fun clearAuthFeedback() {
        _authActionState.value = AuthActionState()
    }

    suspend fun generateInviteCode(mode: RaceMode, durationMinutes: Int): Result<String> {
        return raceRepository.createFriendInviteCode(mode, durationMinutes)
    }

    suspend fun joinRaceByInviteCode(code: String): Result<String> {
        return raceRepository.joinRaceByInviteCode(code)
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

    private fun formatAuthError(err: Throwable): String {
        return when (err) {
            is FirebaseNetworkException -> "No internet connection. Please check your network and try again."
            is FirebaseAuthException -> when (err.errorCode) {
                "ERROR_INVALID_CREDENTIAL", "ERROR_WRONG_PASSWORD", "ERROR_USER_NOT_FOUND" ->
                    "Incorrect email or password."
                "ERROR_EMAIL_ALREADY_IN_USE" -> "An account already exists with that email."
                "ERROR_WEAK_PASSWORD" -> "Please choose a stronger password (6+ characters)."
                "ERROR_INVALID_EMAIL" -> "Please enter a valid email address."
                "ERROR_REQUIRES_RECENT_LOGIN" -> "Please sign in again before deleting your account."
                "ERROR_TOO_MANY_REQUESTS" -> "Too many attempts. Please wait a moment and try again."
                else -> err.localizedMessage ?: "Authentication error."
            }
            else -> err.localizedMessage ?: "Something went wrong. Please try again."
        }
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
