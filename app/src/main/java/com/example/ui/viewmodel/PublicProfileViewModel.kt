package com.example.ui.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.data.remote.BackendConfig
import com.example.data.remote.CreateRaceRoomRequest
import com.example.data.remote.CreateRoomInvitationsRequest
import com.example.data.remote.NetworkClient
import com.example.data.remote.PublicUserProfileDto
import com.example.data.remote.RaceRoomDto
import com.example.data.remote.SendFriendRequestDto
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class PublicProfileUiState(
    val isLoading: Boolean = false,
    val profile: PublicUserProfileDto? = null,
    val myOpenRooms: List<RaceRoomDto> = emptyList(),
    val errorMessage: String? = null,
    val infoMessage: String? = null,
    val isBusy: Boolean = false
)

class PublicProfileViewModel(
    private val networkClient: NetworkClient
) : ViewModel() {

    private val _uiState = MutableStateFlow(PublicProfileUiState())
    val uiState: StateFlow<PublicProfileUiState> = _uiState.asStateFlow()

    fun loadProfile(userId: String) {
        val api = networkClient.api ?: return
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, errorMessage = null, infoMessage = null) }
            runCatching { api.getPublicProfile(userId).data }
                .onSuccess { profile ->
                    _uiState.update { it.copy(isLoading = false, profile = profile) }
                }
                .onFailure { err ->
                    _uiState.update {
                        it.copy(
                            isLoading = false,
                            errorMessage = BackendConfig.extractApiErrorMessage(err)
                        )
                    }
                }
            runCatching { api.listMyRaceRooms().data.orEmpty() }
                .onSuccess { rooms ->
                    val open = rooms.filter {
                        it.status == "WAITING_FOR_PLAYERS" || it.status == "FULL"
                    }
                    _uiState.update { it.copy(myOpenRooms = open) }
                }
        }
    }

    fun sendFriendRequest(userId: String) {
        val api = networkClient.api ?: return
        viewModelScope.launch {
            _uiState.update { it.copy(isBusy = true, errorMessage = null) }
            runCatching { api.sendFriendRequest(SendFriendRequestDto(userId = userId)) }
                .onSuccess {
                    _uiState.update { it.copy(isBusy = false, infoMessage = "Friend request sent.") }
                    loadProfile(userId)
                }
                .onFailure { err ->
                    _uiState.update {
                        it.copy(isBusy = false, errorMessage = BackendConfig.extractApiErrorMessage(err))
                    }
                }
        }
    }

    fun acceptFriendRequest(requestId: String, targetUserId: String) {
        val api = networkClient.api ?: return
        viewModelScope.launch {
            runCatching { api.acceptFriendRequest(requestId) }
                .onSuccess {
                    _uiState.update { it.copy(infoMessage = "Friend request accepted.") }
                    loadProfile(targetUserId)
                }
                .onFailure { err ->
                    _uiState.update { it.copy(errorMessage = BackendConfig.extractApiErrorMessage(err)) }
                }
        }
    }

    fun removeFriend(targetUserId: String) {
        val api = networkClient.api ?: return
        viewModelScope.launch {
            runCatching { api.removeFriend(targetUserId) }
                .onSuccess { loadProfile(targetUserId) }
                .onFailure { err ->
                    _uiState.update { it.copy(errorMessage = BackendConfig.extractApiErrorMessage(err)) }
                }
        }
    }

    fun blockUser(targetUserId: String) {
        val api = networkClient.api ?: return
        viewModelScope.launch {
            runCatching { api.blockUser(targetUserId) }
                .onSuccess { loadProfile(targetUserId) }
                .onFailure { err ->
                    _uiState.update { it.copy(errorMessage = BackendConfig.extractApiErrorMessage(err)) }
                }
        }
    }

    fun unblockUser(targetUserId: String) {
        val api = networkClient.api ?: return
        viewModelScope.launch {
            runCatching { api.unblockUser(targetUserId) }
                .onSuccess { loadProfile(targetUserId) }
                .onFailure { err ->
                    _uiState.update { it.copy(errorMessage = BackendConfig.extractApiErrorMessage(err)) }
                }
        }
    }

    fun inviteToExistingRoom(roomId: String, targetUserId: String) {
        val api = networkClient.api ?: return
        viewModelScope.launch {
            _uiState.update { it.copy(isBusy = true, errorMessage = null) }
            runCatching {
                api.sendRoomInvitations(roomId, CreateRoomInvitationsRequest(listOf(targetUserId)))
            }.onSuccess {
                _uiState.update { it.copy(isBusy = false, infoMessage = "Race invitation sent.") }
            }.onFailure { err ->
                _uiState.update {
                    it.copy(isBusy = false, errorMessage = BackendConfig.extractApiErrorMessage(err))
                }
            }
        }
    }

    fun createRoomAndInvite(
        targetUserId: String,
        targetDisplayName: String,
        capacity: Int,
        durationMinutes: Int,
        onRoomCreated: (RaceRoomDto) -> Unit
    ) {
        val api = networkClient.api ?: return
        viewModelScope.launch {
            _uiState.update { it.copy(isBusy = true, errorMessage = null) }
            runCatching {
                val room = api.createRaceRoom(
                    CreateRaceRoomRequest(
                        roomName = "Race with $targetDisplayName",
                        raceType = "sprint",
                        durationMinutes = durationMinutes,
                        capacity = capacity.coerceIn(2, 4),
                        visibility = "FRIENDS_ONLY"
                    )
                ).data ?: error("Failed to create race room.")
                api.sendRoomInvitations(room.id, CreateRoomInvitationsRequest(listOf(targetUserId)))
                room
            }.onSuccess { room ->
                _uiState.update { it.copy(isBusy = false, infoMessage = "Room created & invitation sent.") }
                onRoomCreated(room)
            }.onFailure { err ->
                _uiState.update {
                    it.copy(isBusy = false, errorMessage = BackendConfig.extractApiErrorMessage(err))
                }
            }
        }
    }

    class Factory(
        private val networkClient: NetworkClient
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return PublicProfileViewModel(networkClient) as T
        }
    }
}
