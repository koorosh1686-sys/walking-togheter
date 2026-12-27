package com.example.ui.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.data.remote.BackendConfig
import com.example.data.remote.BlockedUserItemDto
import com.example.data.remote.FriendItemDto
import com.example.data.remote.NetworkClient
import com.example.data.remote.PendingIncomingFriendDto
import com.example.data.remote.PendingOutgoingFriendDto
import com.example.data.remote.PublicUserProfileDto
import com.example.data.remote.RaceInvitationDto
import com.example.data.remote.RealtimeEvent
import com.example.data.remote.RealtimeSocketClient
import com.example.data.remote.SendFriendRequestDto
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class FriendsUiState(
    val isLoading: Boolean = false,
    val friends: List<FriendItemDto> = emptyList(),
    val incomingRequests: List<PendingIncomingFriendDto> = emptyList(),
    val outgoingRequests: List<PendingOutgoingFriendDto> = emptyList(),
    val blockedUsers: List<BlockedUserItemDto> = emptyList(),
    val raceInvitations: List<RaceInvitationDto> = emptyList(),
    val searchResults: List<PublicUserProfileDto> = emptyList(),
    val isSearching: Boolean = false,
    val infoMessage: String? = null,
    val errorMessage: String? = null
)

class FriendsViewModel(
    private val networkClient: NetworkClient,
    private val socketClient: RealtimeSocketClient
) : ViewModel() {

    private val _uiState = MutableStateFlow(FriendsUiState())
    val uiState: StateFlow<FriendsUiState> = _uiState.asStateFlow()

    init {
        viewModelScope.launch {
            socketClient.events.collect { event ->
                when (event) {
                    is RealtimeEvent.Presence -> {
                        _uiState.update { state ->
                            state.copy(
                                friends = state.friends.map { item ->
                                    if (item.friend.id == event.userId) {
                                        item.copy(
                                            online = event.online,
                                            lastSeenAt = event.lastSeenAt ?: item.lastSeenAt,
                                            friend = item.friend.copy(
                                                online = event.online,
                                                lastSeenAt = event.lastSeenAt ?: item.friend.lastSeenAt
                                            )
                                        )
                                    } else {
                                        item
                                    }
                                }
                            )
                        }
                    }
                    is RealtimeEvent.FriendRequestUpdated -> refreshAll()
                    is RealtimeEvent.RaceInvitationReceived -> refreshRaceInvitations()
                    else -> Unit
                }
            }
        }
    }

    fun refreshAll() {
        val api = networkClient.api ?: return
        if (!networkClient.hasBackendSession()) {
            _uiState.update {
                it.copy(
                    friends = emptyList(),
                    incomingRequests = emptyList(),
                    outgoingRequests = emptyList(),
                    blockedUsers = emptyList(),
                    raceInvitations = emptyList(),
                    isLoading = false
                )
            }
            return
        }
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, errorMessage = null) }
            runCatching { api.listFriends("all").data.orEmpty() }
                .onSuccess { list -> _uiState.update { it.copy(friends = list) } }
                .onFailure { err ->
                    _uiState.update { it.copy(errorMessage = BackendConfig.extractApiErrorMessage(err)) }
                }
            runCatching { api.listPendingFriendRequests().data }
                .onSuccess { pending ->
                    if (pending != null) {
                        _uiState.update {
                            it.copy(
                                incomingRequests = pending.incoming,
                                outgoingRequests = pending.outgoing
                            )
                        }
                    }
                }
            runCatching { api.listBlockedUsers().data.orEmpty() }
                .onSuccess { blocked -> _uiState.update { it.copy(blockedUsers = blocked) } }
            refreshRaceInvitations()
            _uiState.update { it.copy(isLoading = false) }
        }
    }

    fun refreshRaceInvitations() {
        val api = networkClient.api ?: return
        if (!networkClient.hasBackendSession()) return
        viewModelScope.launch {
            runCatching { api.listPendingRaceInvitations().data.orEmpty() }
                .onSuccess { invites -> _uiState.update { it.copy(raceInvitations = invites) } }
        }
    }

    fun searchUsers(query: String) {
        val api = networkClient.api ?: return
        val trimmed = query.trim()
        if (trimmed.isEmpty()) {
            _uiState.update { it.copy(searchResults = emptyList(), isSearching = false) }
            return
        }
        viewModelScope.launch {
            _uiState.update { it.copy(isSearching = true, errorMessage = null) }
            runCatching { api.searchDirectoryUsers(trimmed).data.orEmpty() }
                .onSuccess { results ->
                    _uiState.update { it.copy(searchResults = results, isSearching = false) }
                }
                .onFailure { err ->
                    _uiState.update {
                        it.copy(isSearching = false, errorMessage = BackendConfig.extractApiErrorMessage(err))
                    }
                }
        }
    }

    fun clearSearch() {
        _uiState.update { it.copy(searchResults = emptyList(), isSearching = false) }
    }

    fun sendFriendRequest(
        userId: String? = null,
        friendCode: String? = null,
        username: String? = null,
        onDone: () -> Unit = {}
    ) {
        val api = networkClient.api ?: return
        viewModelScope.launch {
            runCatching {
                api.sendFriendRequest(
                    SendFriendRequestDto(userId = userId, friendCode = friendCode, username = username)
                )
            }.onSuccess {
                _uiState.update { it.copy(infoMessage = "Friend request sent.", errorMessage = null) }
                refreshAll()
                onDone()
            }.onFailure { err ->
                _uiState.update { it.copy(errorMessage = BackendConfig.extractApiErrorMessage(err)) }
            }
        }
    }

    fun acceptRequest(requestId: String) {
        val api = networkClient.api ?: return
        viewModelScope.launch {
            runCatching { api.acceptFriendRequest(requestId) }
                .onSuccess {
                    _uiState.update { it.copy(infoMessage = "Friend request accepted.") }
                    refreshAll()
                }
                .onFailure { err ->
                    _uiState.update { it.copy(errorMessage = BackendConfig.extractApiErrorMessage(err)) }
                }
        }
    }

    fun rejectRequest(requestId: String) {
        val api = networkClient.api ?: return
        viewModelScope.launch {
            runCatching { api.rejectFriendRequest(requestId) }
                .onSuccess { refreshAll() }
                .onFailure { err ->
                    _uiState.update { it.copy(errorMessage = BackendConfig.extractApiErrorMessage(err)) }
                }
        }
    }

    fun cancelOutgoingRequest(requestId: String) {
        val api = networkClient.api ?: return
        viewModelScope.launch {
            runCatching { api.cancelFriendRequest(requestId) }
                .onSuccess { refreshAll() }
                .onFailure { err ->
                    _uiState.update { it.copy(errorMessage = BackendConfig.extractApiErrorMessage(err)) }
                }
        }
    }

    fun removeFriend(friendUserId: String) {
        val api = networkClient.api ?: return
        viewModelScope.launch {
            runCatching { api.removeFriend(friendUserId) }
                .onSuccess { refreshAll() }
                .onFailure { err ->
                    _uiState.update { it.copy(errorMessage = BackendConfig.extractApiErrorMessage(err)) }
                }
        }
    }

    fun blockUser(userId: String) {
        val api = networkClient.api ?: return
        viewModelScope.launch {
            runCatching { api.blockUser(userId) }
                .onSuccess { refreshAll() }
                .onFailure { err ->
                    _uiState.update { it.copy(errorMessage = BackendConfig.extractApiErrorMessage(err)) }
                }
        }
    }

    fun unblockUser(userId: String) {
        val api = networkClient.api ?: return
        viewModelScope.launch {
            runCatching { api.unblockUser(userId) }
                .onSuccess { refreshAll() }
                .onFailure { err ->
                    _uiState.update { it.copy(errorMessage = BackendConfig.extractApiErrorMessage(err)) }
                }
        }
    }

    fun clearFeedback() {
        _uiState.update { it.copy(infoMessage = null, errorMessage = null) }
    }

    class Factory(
        private val networkClient: NetworkClient,
        private val socketClient: RealtimeSocketClient
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return FriendsViewModel(networkClient, socketClient) as T
        }
    }
}
