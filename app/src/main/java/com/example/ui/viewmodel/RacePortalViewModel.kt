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
import com.example.data.remote.ServerClock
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
    val autoEnterRoomId: String? = null,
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

    // Prevents duplicate auto-navigation for the same room phase while allowing re-entry if cleared
    private var lastAutoEnteredKey: String? = null

    init {
        viewModelScope.launch {
            socketClient.events.collect { event ->
                when (event) {
                    is RealtimeEvent.ConnectionReady -> {
                        val currentRoomId = _uiState.value.activeRoom?.id
                        if (!currentRoomId.isNullOrBlank()) {
                            socketClient.subscribeRaceRoom(currentRoomId)
                            loadRoom(currentRoomId)
                        } else {
                            recoverActiveRoom()
                        }
                    }
                    is RealtimeEvent.RaceRoomSyncNeeded -> {
                        val targetId = _uiState.value.activeRoom?.id
                            ?: event.roomIds.firstOrNull()
                        if (!targetId.isNullOrBlank()) {
                            loadRoom(targetId)
                        } else {
                            recoverActiveRoom()
                        }
                    }
                    is RealtimeEvent.RacePortalChanged -> refreshPortal()
                    is RealtimeEvent.RaceInvitationReceived -> refreshInvitations()
                    is RealtimeEvent.RaceRoomChanged -> handleRaceRoomEvent(event)
                    else -> Unit
                }
            }
        }
    }

    private fun handleRaceRoomEvent(event: RealtimeEvent.RaceRoomChanged) {
        val currentRoom = _uiState.value.activeRoom
        val targetRoomId = event.roomId ?: currentRoom?.id

        ServerClock.syncFromIso(event.serverTime)
        when (event.eventName) {
            "race:participant:updated" -> {
                if (currentRoom != null && event.roomId == currentRoom.id && event.userId != null) {
                    val updatedParticipants = currentRoom.participants.map { p ->
                        if (p.userId == event.userId) {
                            // Ignore stale out-of-order telemetry broadcasts that carry an older sequence
                            val incomingSeq = event.lastSequence
                            if (incomingSeq != null && p.lastSequence >= 0 && incomingSeq < p.lastSequence) {
                                return@map p
                            }
                            p.copy(
                                distanceMeters = event.distanceMeters ?: p.distanceMeters,
                                steps = event.steps ?: p.steps,
                                calories = event.calories ?: p.calories,
                                avgSpeedKmh = event.avgSpeedKmh ?: p.avgSpeedKmh,
                                trackingQuality = event.trackingQuality ?: p.trackingQuality,
                                riskLevel = event.riskLevel ?: p.riskLevel,
                                disqualified = event.disqualified || p.disqualified,
                                disqualificationReason = event.disqualificationReason ?: p.disqualificationReason,
                                lastSequence = incomingSeq ?: p.lastSequence
                            )
                        } else {
                            p
                        }
                    }
                    _uiState.update { it.copy(activeRoom = currentRoom.copy(participants = updatedParticipants)) }
                }
                return
            }
            "race:countdown" -> {
                if (!targetRoomId.isNullOrBlank()) {
                    if (currentRoom != null && currentRoom.id == targetRoomId) {
                        val updated = currentRoom.copy(
                            status = "COUNTDOWN",
                            countdownSeconds = event.countdownSeconds ?: currentRoom.countdownSeconds,
                            countdownStartedAt = currentRoom.countdownStartedAt ?: event.countdownStartedAt,
                            startedAt = currentRoom.startedAt ?: event.startedAt,
                            endedAt = currentRoom.endedAt ?: event.endedAt,
                            serverTime = event.serverTime ?: currentRoom.serverTime
                        )
                        applyActiveRoom(updated)
                    }
                    loadRoom(targetRoomId)
                }
                refreshPortal()
                return
            }
            "race:started" -> {
                if (!targetRoomId.isNullOrBlank()) {
                    if (currentRoom != null && currentRoom.id == targetRoomId) {
                        val updated = currentRoom.copy(
                            status = "IN_PROGRESS",
                            startedAt = currentRoom.startedAt ?: event.startedAt,
                            endedAt = currentRoom.endedAt ?: event.endedAt,
                            serverTime = event.serverTime ?: currentRoom.serverTime
                        )
                        applyActiveRoom(updated)
                    }
                    loadRoom(targetRoomId)
                }
                refreshPortal()
                return
            }
            "race:finished" -> {
                if (!targetRoomId.isNullOrBlank()) {
                    if (currentRoom != null && currentRoom.id == targetRoomId) {
                        val completed = currentRoom.copy(
                            status = "COMPLETED",
                            winnerId = event.winnerId ?: currentRoom.winnerId,
                            endedAt = event.endedAt ?: currentRoom.endedAt,
                            serverTime = event.serverTime ?: currentRoom.serverTime
                        )
                        applyActiveRoom(completed)
                    }
                    loadRoom(targetRoomId)
                    loadResults(targetRoomId)
                }
                refreshPortal()
                return
            }
            "race:cancelled" -> {
                if (currentRoom != null && (event.roomId == null || event.roomId == currentRoom.id)) {
                    val incomingStatus = event.status ?: "CANCELLED"
                    // Never allow a stale cancellation/expiry event to overwrite a COMPLETED race
                    if (currentRoom.status == "COMPLETED" ||
                        statusRank(incomingStatus) < statusRank(currentRoom.status)
                    ) {
                        refreshPortal()
                        return
                    }
                    _uiState.update {
                        it.copy(
                            activeRoom = currentRoom.copy(status = incomingStatus),
                            autoEnterRoomId = null
                        )
                    }
                }
                refreshPortal()
                return
            }
            else -> {
                if (!targetRoomId.isNullOrBlank() && (currentRoom == null || currentRoom.id == targetRoomId)) {
                    loadRoom(targetRoomId)
                }
                refreshPortal()
            }
        }
    }

    private fun statusRank(status: String): Int = when (status) {
        "WAITING_FOR_PLAYERS" -> 1
        "FULL" -> 2
        "READY" -> 3
        "COUNTDOWN" -> 4
        "IN_PROGRESS" -> 5
        "COMPLETED", "CANCELLED", "EXPIRED" -> 6
        else -> 0
    }

    private fun applyActiveRoom(room: RaceRoomDto) {
        ServerClock.syncFromIso(room.serverTime)
        val existing = _uiState.value.activeRoom
        val mergedRoom = if (existing != null && existing.id == room.id) {
            // Never allow out-of-order/stale responses to regress status backward
            if (statusRank(room.status) < statusRank(existing.status)) {
                return
            }
            // Preserve immutable countdown/start/end timestamps once established,
            // and merge participant telemetry monotonically during IN_PROGRESS so stale REST
            // snapshots cannot regress newer socket updates.
            if (room.status == "COUNTDOWN" || room.status == "IN_PROGRESS") {
                val mergedParticipants = if (room.status == "IN_PROGRESS" && existing.status == "IN_PROGRESS") {
                    val existingById = existing.participants.associateBy { it.userId }
                    room.participants.map { incoming ->
                        val prev = existingById[incoming.userId]
                        if (prev != null && prev.lastSequence > incoming.lastSequence) {
                            incoming.copy(
                                distanceMeters = prev.distanceMeters,
                                steps = prev.steps,
                                calories = prev.calories,
                                avgSpeedKmh = prev.avgSpeedKmh,
                                trackingQuality = prev.trackingQuality,
                                riskLevel = prev.riskLevel,
                                disqualified = prev.disqualified || incoming.disqualified,
                                disqualificationReason = prev.disqualificationReason ?: incoming.disqualificationReason,
                                lastSequence = prev.lastSequence
                            )
                        } else {
                            incoming
                        }
                    }
                } else {
                    room.participants
                }
                room.copy(
                    countdownStartedAt = existing.countdownStartedAt ?: room.countdownStartedAt,
                    startedAt = existing.startedAt ?: room.startedAt,
                    endedAt = existing.endedAt ?: room.endedAt,
                    participants = mergedParticipants
                )
            } else {
                room
            }
        } else {
            room
        }

        val isTerminal = mergedRoom.status in setOf("COMPLETED", "CANCELLED", "EXPIRED")
        val autoEnterKey = when (mergedRoom.status) {
            "COUNTDOWN", "IN_PROGRESS" -> "${mergedRoom.id}:${mergedRoom.status}"
            else -> null
        }
        val shouldTriggerAutoEnter = autoEnterKey != null && autoEnterKey != lastAutoEnteredKey
        if (shouldTriggerAutoEnter) {
            lastAutoEnteredKey = autoEnterKey
        }
        _uiState.update { current ->
            current.copy(
                activeRoom = mergedRoom,
                autoEnterRoomId = when {
                    isTerminal -> if (current.autoEnterRoomId == mergedRoom.id) null else current.autoEnterRoomId
                    shouldTriggerAutoEnter -> mergedRoom.id
                    else -> current.autoEnterRoomId
                },
                errorMessage = null
            )
        }
    }

    fun consumeAutoEnterRoom() {
        _uiState.update { it.copy(autoEnterRoomId = null) }
    }

    fun resetAutoEnterTracking(roomId: String? = null) {
        if (roomId == null || lastAutoEnteredKey?.startsWith("$roomId:") == true) {
            lastAutoEnteredKey = null
        }
        _uiState.update { it.copy(autoEnterRoomId = null) }
    }

    /**
     * Fetches any active COUNTDOWN or IN_PROGRESS room the user belongs to so a
     * missed socket event or app restart automatically returns them to the live race.
     */
    fun recoverActiveRoom() {
        val api = networkClient.api ?: return
        viewModelScope.launch {
            if (!networkClient.ensureBackendSessionLoaded()) return@launch
            runCatching { api.getActiveRaceRoom().data }
                .onSuccess { room ->
                    if (room != null) {
                        socketClient.subscribeRaceRoom(room.id)
                        applyActiveRoom(room)
                    }
                }
        }
    }

    fun startWatchingPortal() {
        socketClient.subscribeRacePortal()
        refreshPortal()
        refreshInvitations()
        recoverActiveRoom()
    }

    fun stopWatchingPortal() {
        socketClient.unsubscribeRacePortal()
    }

    fun refreshPortal() {
        val api = networkClient.api ?: return
        viewModelScope.launch {
            if (!networkClient.ensureBackendSessionLoaded()) {
                _uiState.update { it.copy(rooms = emptyList(), myRooms = emptyList(), isLoading = false) }
                return@launch
            }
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
        viewModelScope.launch {
            if (!networkClient.ensureBackendSessionLoaded()) return@launch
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
                        applyActiveRoom(room)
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
        val current = _uiState.value.activeRoom
        // Keep subscription alive while the room is counting down or actively racing
        if (!roomId.isNullOrBlank() &&
            (current == null || current.id != roomId ||
                current.status !in listOf("COUNTDOWN", "IN_PROGRESS"))
        ) {
            socketClient.unsubscribeRaceRoom(roomId)
        }
    }

    fun openRoomConversation(roomId: String, onOpened: (String) -> Unit) {
        val existingConvId = _uiState.value.activeRoom
            ?.takeIf { it.id == roomId }
            ?.conversationId
        if (!existingConvId.isNullOrBlank()) {
            onOpened(existingConvId)
            return
        }
        val api = networkClient.api ?: return
        viewModelScope.launch {
            _uiState.update { it.copy(isBusy = true, errorMessage = null) }
            runCatching { api.getRoomConversation(roomId).data }
                .onSuccess { conv ->
                    val convId = conv?.conversationId.orEmpty()
                    if (convId.isNotBlank()) {
                        _uiState.update { state ->
                            val updatedRoom = state.activeRoom?.takeIf { it.id == roomId }?.copy(conversationId = convId)
                            state.copy(isBusy = false, activeRoom = updatedRoom ?: state.activeRoom)
                        }
                        onOpened(convId)
                    } else {
                        _uiState.update { it.copy(isBusy = false, errorMessage = "Portal chat is not available yet.") }
                    }
                }
                .onFailure { err ->
                    _uiState.update {
                        it.copy(isBusy = false, errorMessage = BackendConfig.extractApiErrorMessage(err))
                    }
                }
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
                lastAutoEnteredKey = null
                _uiState.update { it.copy(isBusy = false, activeRoom = room, activeResults = null, errorMessage = null) }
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
                    applyActiveRoom(room)
                    _uiState.update { it.copy(isBusy = false, activeResults = null) }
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
                    applyActiveRoom(room)
                    _uiState.update { it.copy(isBusy = false, activeResults = null) }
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
                    resetAutoEnterTracking(roomId)
                    _uiState.update { it.copy(isBusy = false, activeRoom = null, activeResults = null) }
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
            _uiState.update { it.copy(errorMessage = null) }
            runCatching { api.setRaceRoomReady(roomId, SetRoomReadyRequest(isReady)).data }
                .onSuccess { room ->
                    if (room != null) applyActiveRoom(room)
                }
                .onFailure { err ->
                    _uiState.update { it.copy(errorMessage = BackendConfig.extractApiErrorMessage(err)) }
                }
        }
    }

    fun startCountdownEarly(roomId: String) {
        val api = networkClient.api ?: return
        if (_uiState.value.isBusy) return
        viewModelScope.launch {
            _uiState.update { it.copy(isBusy = true, errorMessage = null) }
            runCatching { api.startRaceRoomEarly(roomId).data }
                .onSuccess { room ->
                    _uiState.update { it.copy(isBusy = false) }
                    if (room != null) applyActiveRoom(room)
                }
                .onFailure { err ->
                    _uiState.update {
                        it.copy(isBusy = false, errorMessage = BackendConfig.extractApiErrorMessage(err))
                    }
                }
        }
    }

    fun cancelRoom(roomId: String, onCancelled: () -> Unit) {
        val api = networkClient.api ?: return
        viewModelScope.launch {
            runCatching { api.cancelRaceRoom(roomId).data }
                .onSuccess {
                    socketClient.unsubscribeRaceRoom(roomId)
                    resetAutoEnterTracking(roomId)
                    _uiState.update { it.copy(activeRoom = null, activeResults = null) }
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
                    applyActiveRoom(room)
                    _uiState.update { it.copy(isBusy = false, activeResults = null) }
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

    fun applyResults(results: RaceRoomResultsDto) {
        _uiState.update { it.copy(activeResults = results) }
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

    @androidx.annotation.VisibleForTesting
    internal fun setActiveRoomForTest(room: RaceRoomDto) {
        applyActiveRoom(room)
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
