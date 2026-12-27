package com.example.ui.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.data.remote.BackendConfig
import com.example.data.remote.CreateRaceRoomRequest
import com.example.data.remote.CreateRoomInvitationsRequest
import com.example.data.remote.JoinRoomByCodeRequest
import com.example.data.remote.NetworkClient
import com.example.data.remote.RaceInvitationDto
import com.example.data.remote.RaceRoomDto
import com.example.data.remote.RaceRoomResultsDto
import com.example.data.remote.RealtimeEvent
import com.example.data.remote.RealtimeSocketClient
import com.example.data.remote.SetRoomReadyRequest
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class RacePortalUiState(
    val isLoading: Boolean = false,
    val rooms: List<RaceRoomDto> = emptyList(),
    val myRooms: List<RaceRoomDto> = emptyList(),
    val pendingInvitations: List<RaceInvitationDto> = emptyList(),
    val activeRoom: RaceRoomDto? = null,
    val activeResults: RaceRoomResultsDto? = null,
    val errorMessage: String? = null,
    val infoMessage: String? = null,
    val isBusy: Boolean = false
)

class RacePortalViewModel(
    private val networkClient: NetworkClient,
    private val socketClient: RealtimeSocketClient
) : ViewModel() {

    private val _uiState = MutableStateFlow(RacePortalUiState())
    val uiState: StateFlow<RacePortalUiState> = _uiState.asStateFlow()

    init {
        viewModelScope.launch {
            socketClient.events.collect { event ->
                when (event) {
                    is RealtimeEvent.RacePortalChanged -> refreshPortal()
                    is RealtimeEvent.RaceInvitationReceived -> refreshInvitations()
                    is RealtimeEvent.RaceRoomChanged -> {
                        val currentRoomId = _uiState.value.activeRoom?.id
                        if (currentRoomId != null && (event.roomId == null || event.roomId == currentRoomId)) {
                            loadRoom(currentRoomId)
                        }
                        if (event.eventName == "race:finished" && currentRoomId != null) {
                            loadResults(currentRoomId)
                        }
                        refreshPortal()
                    }
                    else -> Unit
                }
            }
        }
    }

    fun startWatchingPortal() {
        socketClient.subscribeRacePortal()
        refreshPortal()
        refreshInvitations()
    }

    fun stopWatchingPortal() {
        socketClient.unsubscribeRacePortal()
    }

    fun refreshPortal() {
        val api = networkClient.api ?: return
        if (!networkClient.hasBackendSession()) {
            _uiState.update { it.copy(rooms = emptyList(), myRooms = emptyList(), isLoading = false) }
            return
        }
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, errorMessage = null) }
            runCatching { api.listRaceRooms().data.orEmpty() }
                .onSuccess { list ->
                    _uiState.update { it.copy(rooms = list, isLoading = false) }
                }
                .onFailure { err ->
                    _uiState.update {
                        it.copy(
                            isLoading = false,
                            errorMessage = BackendConfig.extractApiErrorMessage(err)
                        )
                    }
                }
        }
    }

    fun refreshInvitations() {
        val api = networkClient.api ?: return
        if (!networkClient.hasBackendSession()) return
        viewModelScope.launch {
            runCatching { api.listPendingRaceInvitations().data.orEmpty() }
                .onSuccess { invites ->
                    _uiState.update { it.copy(pendingInvitations = invites) }
                }
        }
    }

    fun loadRoom(roomId: String) {
        val api = networkClient.api ?: return
        socketClient.subscribeRaceRoom(roomId)
        viewModelScope.launch {
            runCatching { api.getRaceRoom(roomId).data }
                .onSuccess { room ->
                    if (room != null) {
                        _uiState.update { it.copy(activeRoom = room, errorMessage = null) }
                        if (room.status == "COMPLETED") {
                            loadResults(roomId)
                        }
                    }
                }
                .onFailure { err ->
                    _uiState.update { it.copy(errorMessage = BackendConfig.extractApiErrorMessage(err)) }
                }
        }
    }

    fun leaveRoomSubscription(roomId: String?) {
        if (!roomId.isNullOrBlank()) {
            socketClient.unsubscribeRaceRoom(roomId)
        }
    }

    fun createRoom(
        roomName: String,
        raceType: String,
        durationMinutes: Int,
        capacity: Int,
        visibility: String,
        onCreated: (RaceRoomDto) -> Unit
    ) {
        val api = networkClient.api ?: run {
            _uiState.update { it.copy(errorMessage = "Server is not configured.") }
            return
        }
        viewModelScope.launch {
            _uiState.update { it.copy(isBusy = true, errorMessage = null) }
            runCatching {
                api.createRaceRoom(
                    CreateRaceRoomRequest(
                        roomName = roomName.trim().ifBlank { "Walking Race" },
                        raceType = raceType,
                        durationMinutes = durationMinutes,
                        capacity = capacity.coerceIn(2, 4),
                        visibility = visibility,
                        inviteOnly = visibility == "PRIVATE"
                    )
                ).data ?: error("Empty room response.")
            }.onSuccess { room ->
                socketClient.subscribeRaceRoom(room.id)
                _uiState.update { it.copy(isBusy = false, activeRoom = room, errorMessage = null) }
                refreshPortal()
                onCreated(room)
            }.onFailure { err ->
                _uiState.update {
                    it.copy(isBusy = false, errorMessage = BackendConfig.extractApiErrorMessage(err))
                }
            }
        }
    }

    fun joinRoom(roomId: String, onJoined: (RaceRoomDto) -> Unit) {
        val api = networkClient.api ?: return
        viewModelScope.launch {
            _uiState.update { it.copy(isBusy = true, errorMessage = null) }
            runCatching { api.joinRaceRoom(roomId).data ?: error("Unable to join room.") }
                .onSuccess { room ->
                    socketClient.subscribeRaceRoom(room.id)
                    _uiState.update { it.copy(isBusy = false, activeRoom = room) }
                    refreshPortal()
                    onJoined(room)
                }
                .onFailure { err ->
                    _uiState.update {
                        it.copy(isBusy = false, errorMessage = BackendConfig.extractApiErrorMessage(err))
                    }
                }
        }
    }

    fun joinByCode(code: String, onJoined: (RaceRoomDto) -> Unit) {
        val api = networkClient.api ?: return
        val trimmed = code.trim().uppercase()
        if (trimmed.length < 4) return
        viewModelScope.launch {
            _uiState.update { it.copy(isBusy = true, errorMessage = null) }
            runCatching { api.joinRaceRoomByCode(JoinRoomByCodeRequest(trimmed)).data ?: error("Room not found.") }
                .onSuccess { room ->
                    socketClient.subscribeRaceRoom(room.id)
                    _uiState.update { it.copy(isBusy = false, activeRoom = room) }
                    refreshPortal()
                    onJoined(room)
                }
                .onFailure { err ->
                    _uiState.update {
                        it.copy(isBusy = false, errorMessage = BackendConfig.extractApiErrorMessage(err))
                    }
                }
        }
    }

    fun leaveRoom(roomId: String, onLeft: () -> Unit) {
        val api = networkClient.api ?: return
        viewModelScope.launch {
            _uiState.update { it.copy(isBusy = true, errorMessage = null) }
            runCatching { api.leaveRaceRoom(roomId).data }
                .onSuccess {
                    socketClient.unsubscribeRaceRoom(roomId)
                    _uiState.update { it.copy(isBusy = false, activeRoom = null) }
                    refreshPortal()
                    onLeft()
                }
                .onFailure { err ->
                    _uiState.update {
                        it.copy(isBusy = false, errorMessage = BackendConfig.extractApiErrorMessage(err))
                    }
                }
        }
    }

    fun toggleReady(roomId: String, isReady: Boolean) {
        val api = networkClient.api ?: return
        viewModelScope.launch {
            runCatching { api.setRaceRoomReady(roomId, SetRoomReadyRequest(isReady)).data }
                .onSuccess { room ->
                    if (room != null) _uiState.update { it.copy(activeRoom = room, errorMessage = null) }
                }
                .onFailure { err ->
                    _uiState.update { it.copy(errorMessage = BackendConfig.extractApiErrorMessage(err)) }
                }
        }
    }

    fun startCountdownEarly(roomId: String) {
        val api = networkClient.api ?: return
        viewModelScope.launch {
            runCatching { api.startRaceRoomEarly(roomId).data }
                .onSuccess { room ->
                    if (room != null) _uiState.update { it.copy(activeRoom = room, errorMessage = null) }
                }
                .onFailure { err ->
                    _uiState.update { it.copy(errorMessage = BackendConfig.extractApiErrorMessage(err)) }
                }
        }
    }

    fun cancelRoom(roomId: String, onCancelled: () -> Unit) {
        val api = networkClient.api ?: return
        viewModelScope.launch {
            runCatching { api.cancelRaceRoom(roomId).data }
                .onSuccess {
                    socketClient.unsubscribeRaceRoom(roomId)
                    _uiState.update { it.copy(activeRoom = null) }
                    refreshPortal()
                    onCancelled()
                }
                .onFailure { err ->
                    _uiState.update { it.copy(errorMessage = BackendConfig.extractApiErrorMessage(err)) }
                }
        }
    }

    fun inviteUsersToRoom(roomId: String, userIds: List<String>, message: String? = null) {
        val api = networkClient.api ?: return
        if (userIds.isEmpty()) return
        viewModelScope.launch {
            runCatching {
                api.sendRoomInvitations(roomId, CreateRoomInvitationsRequest(userIds, message))
            }.onSuccess {
                _uiState.update { it.copy(infoMessage = "Invitation sent.") }
            }.onFailure { err ->
                _uiState.update { it.copy(errorMessage = BackendConfig.extractApiErrorMessage(err)) }
            }
        }
    }

    fun acceptInvitation(invitationId: String, onJoined: (RaceRoomDto) -> Unit) {
        val api = networkClient.api ?: return
        viewModelScope.launch {
            _uiState.update { it.copy(isBusy = true, errorMessage = null) }
            runCatching { api.acceptRaceInvitation(invitationId).data?.room ?: error("Unable to join room.") }
                .onSuccess { room ->
                    socketClient.subscribeRaceRoom(room.id)
                    _uiState.update { it.copy(isBusy = false, activeRoom = room) }
                    refreshInvitations()
                    refreshPortal()
                    onJoined(room)
                }
                .onFailure { err ->
                    _uiState.update {
                        it.copy(isBusy = false, errorMessage = BackendConfig.extractApiErrorMessage(err))
                    }
                }
        }
    }

    fun declineInvitation(invitationId: String) {
        val api = networkClient.api ?: return
        viewModelScope.launch {
            runCatching { api.declineRaceInvitation(invitationId) }
                .onSuccess { refreshInvitations() }
        }
    }

    fun loadResults(roomId: String) {
        val api = networkClient.api ?: return
        viewModelScope.launch {
            runCatching { api.getRaceRoomResults(roomId).data }
                .onSuccess { results ->
                    if (results != null) {
                        _uiState.update { it.copy(activeResults = results) }
                    }
                }
        }
    }

    fun clearFeedback() {
        _uiState.update { it.copy(errorMessage = null, infoMessage = null) }
    }

    class Factory(
        private val networkClient: NetworkClient,
        private val socketClient: RealtimeSocketClient
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return RacePortalViewModel(networkClient, socketClient) as T
        }
    }
}
