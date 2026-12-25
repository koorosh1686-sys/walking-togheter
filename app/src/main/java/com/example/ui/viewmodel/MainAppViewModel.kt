package com.example.ui.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.R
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
import com.example.i18n.AppLanguage
import com.example.i18n.LocaleManager
import com.google.firebase.FirebaseNetworkException
import com.google.firebase.auth.FirebaseAuthException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class MainAppViewModel(
    private val raceRepository: RaceRepository,
    private val userRepository: UserRepository
) : ViewModel() {

    val loadedUserProfile: StateFlow<UserProfile?> = userRepository.userProfile
        .onEach { profile ->
            LocaleManager.currentLanguage = AppLanguage.fromTag(profile.preferredLocale)
        }
        .stateIn(viewModelScope, SharingStarted.Eagerly, null)

    val userProfile: StateFlow<UserProfile> = userRepository.userProfile
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), UserProfile())

    val currentLanguage: StateFlow<AppLanguage> = userRepository.userProfile
        .map { AppLanguage.fromTag(it.preferredLocale) }
        .onEach { LocaleManager.currentLanguage = it }
        .stateIn(viewModelScope, SharingStarted.Eagerly, LocaleManager.currentLanguage)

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

    private val _leaderboardErrorResId = MutableStateFlow<Int?>(null)
    val leaderboardErrorResId: StateFlow<Int?> = _leaderboardErrorResId.asStateFlow()

    private val _livePublicRaces = MutableStateFlow<List<LivePublicRace>>(emptyList())
    val livePublicRaces: StateFlow<List<LivePublicRace>> = _livePublicRaces.asStateFlow()

    private val _liveRacesError = MutableStateFlow<String?>(null)
    val liveRacesError: StateFlow<String?> = _liveRacesError.asStateFlow()

    private val _liveRacesErrorResId = MutableStateFlow<Int?>(null)
    val liveRacesErrorResId: StateFlow<Int?> = _liveRacesErrorResId.asStateFlow()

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

    fun setLanguage(language: AppLanguage) {
        LocaleManager.currentLanguage = language
        viewModelScope.launch {
            userRepository.setPreferredLocale(language.tag)
        }
    }

    fun refreshLiveRaces() {
        viewModelScope.launch {
            raceRepository.getLivePublicRaces()
                .onSuccess {
                    _livePublicRaces.value = it
                    _liveRacesError.value = null
                    _liveRacesErrorResId.value = null
                }
                .onFailure { err ->
                    _livePublicRaces.value = emptyList()
                    _liveRacesError.value = err.message
                    _liveRacesErrorResId.value = if (err.message.isNullOrBlank()) R.string.err_load_live_races else null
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
                    _leaderboardErrorResId.value = null
                }
                .onFailure { err ->
                    _leaderboardEntries.value = emptyList()
                    _leaderboardError.value = err.message
                    _leaderboardErrorResId.value = if (err.message.isNullOrBlank()) R.string.err_load_leaderboard else null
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
                    _authActionState.value = AuthActionState(infoResId = R.string.auth_msg_profile_updated)
                }
                .onFailure { err ->
                    _authActionState.value = formatAuthErrorState(err)
                }
        }
    }

    fun signInWithEmail(email: String, password: String, onSuccess: () -> Unit = {}) {
        viewModelScope.launch {
            _authActionState.value = AuthActionState(isLoading = true)
            userRepository.signInWithEmail(email, password)
                .onSuccess {
                    _authActionState.value = AuthActionState(infoResId = R.string.auth_msg_signed_in)
                    refreshLiveRaces()
                    refreshLeaderboard()
                    onSuccess()
                }
                .onFailure { err ->
                    _authActionState.value = formatAuthErrorState(err)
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
                    _authActionState.value = AuthActionState(infoResId = R.string.auth_msg_account_created)
                    refreshLiveRaces()
                    refreshLeaderboard()
                    onSuccess()
                }
                .onFailure { err ->
                    _authActionState.value = formatAuthErrorState(err)
                }
        }
    }

    fun sendPasswordReset(email: String) {
        viewModelScope.launch {
            _authActionState.value = AuthActionState(isLoading = true)
            userRepository.sendPasswordReset(email)
                .onSuccess {
                    _authActionState.value = AuthActionState(
                        infoResId = R.string.auth_msg_reset_sent,
                        messageArg = email.trim()
                    )
                }
                .onFailure { err ->
                    _authActionState.value = formatAuthErrorState(err)
                }
        }
    }

    fun sendEmailVerification() {
        viewModelScope.launch {
            _authActionState.value = AuthActionState(isLoading = true)
            userRepository.sendEmailVerification()
                .onSuccess {
                    _authActionState.value = AuthActionState(infoResId = R.string.auth_msg_verification_sent)
                }
                .onFailure { err ->
                    _authActionState.value = formatAuthErrorState(err)
                }
        }
    }

    fun refreshVerificationStatus() {
        viewModelScope.launch {
            _authActionState.value = AuthActionState(isLoading = true)
            userRepository.refreshVerificationStatus()
                .onSuccess { verified ->
                    _authActionState.value = AuthActionState(
                        infoResId = if (verified) R.string.auth_msg_email_verified else R.string.auth_msg_email_not_verified
                    )
                }
                .onFailure { err ->
                    _authActionState.value = formatAuthErrorState(err)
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
                    _authActionState.value = AuthActionState(infoResId = R.string.auth_msg_signed_out)
                    onSignedOut()
                }
                .onFailure { err ->
                    _authActionState.value = formatAuthErrorState(err)
                }
        }
    }

    fun deleteAccount(onDeleted: () -> Unit = {}) {
        viewModelScope.launch {
            _authActionState.value = AuthActionState(isLoading = true)
            userRepository.deleteAccount()
                .onSuccess {
                    _authActionState.value = AuthActionState(infoResId = R.string.auth_msg_account_deleted)
                    onDeleted()
                }
                .onFailure { err ->
                    _authActionState.value = formatAuthErrorState(err)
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

    private fun formatAuthErrorState(err: Throwable): AuthActionState {
        if (err is FirebaseAuthException) {
            android.util.Log.w("MainAppViewModel", "Firebase auth error code=${err.errorCode}")
        } else {
            android.util.Log.w("MainAppViewModel", "Auth error type=${err::class.simpleName}")
        }
        return when (err) {
            is FirebaseNetworkException -> AuthActionState(errorResId = R.string.auth_err_network)
            is FirebaseAuthException -> when (err.errorCode) {
                "ERROR_INVALID_CREDENTIAL", "ERROR_WRONG_PASSWORD", "ERROR_USER_NOT_FOUND" ->
                    AuthActionState(errorResId = R.string.auth_err_invalid_creds)
                "ERROR_EMAIL_ALREADY_IN_USE" -> AuthActionState(errorResId = R.string.auth_err_email_in_use)
                "ERROR_WEAK_PASSWORD" -> AuthActionState(errorResId = R.string.auth_err_weak_password)
                "ERROR_INVALID_EMAIL" -> AuthActionState(errorResId = R.string.auth_err_email_invalid)
                "ERROR_REQUIRES_RECENT_LOGIN" -> AuthActionState(errorResId = R.string.auth_err_recent_login)
                "ERROR_TOO_MANY_REQUESTS" -> AuthActionState(errorResId = R.string.auth_err_too_many_requests)
                else -> {
                    val code = err.errorCode.takeIf { it.isNotBlank() }
                    val detail = sanitizeDiagnosticMessage(err.localizedMessage)
                    val combined = when {
                        code != null && detail.isNotEmpty() && !detail.contains(code) -> "$detail ($code)"
                        detail.isNotEmpty() -> detail
                        code != null -> code
                        else -> null
                    }
                    if (!combined.isNullOrBlank()) {
                        AuthActionState(errorMessage = combined)
                    } else {
                        AuthActionState(errorResId = R.string.auth_err_generic)
                    }
                }
            }
            else -> {
                val msg = sanitizeDiagnosticMessage(err.localizedMessage)
                if (msg.isNotEmpty()) {
                    AuthActionState(errorMessage = msg)
                } else {
                    AuthActionState(errorResId = R.string.err_something_wrong)
                }
            }
        }
    }

    internal companion object {
        private val API_KEY_PATTERN = Regex("""AIza[0-9A-Za-z_\-]{10,}""")
        private val BEARER_PATTERN = Regex("""Bearer\s+[A-Za-z0-9\-._~+/]+=*""", RegexOption.IGNORE_CASE)
        private val JWT_PATTERN = Regex("""eyJ[A-Za-z0-9_\-]+\.[A-Za-z0-9_\-]+\.[A-Za-z0-9_\-]*""")
        private val EMAIL_PATTERN = Regex("""[A-Za-z0-9._%+\-]+@[A-Za-z0-9.\-]+\.[A-Za-z]{2,}""")

        fun sanitizeDiagnosticMessage(raw: String?): String {
            val trimmed = raw?.trim().orEmpty()
            if (trimmed.isEmpty()) return ""
            if (trimmed.contains("<html", ignoreCase = true) || trimmed.contains("<!doctype", ignoreCase = true)) {
                return if (trimmed.contains("403")) {
                    "Request blocked by server (HTTP 403)."
                } else {
                    "Unexpected server response."
                }
            }
            return trimmed
                .replace(API_KEY_PATTERN, "[redacted]")
                .replace(BEARER_PATTERN, "Bearer [redacted]")
                .replace(JWT_PATTERN, "[redacted]")
                .replace(EMAIL_PATTERN, "[email]")
                .take(220)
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
