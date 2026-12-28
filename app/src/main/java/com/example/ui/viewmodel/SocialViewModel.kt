package com.example.ui.viewmodel

import androidx.annotation.StringRes
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.R
import com.example.calls.CallManager
import com.example.calls.LiveCallUiState
import com.example.data.remote.AddGroupMembersRequest
import com.example.data.remote.BackendConfig
import com.example.data.remote.ChatMessageDto
import com.example.data.remote.ConversationDto
import com.example.data.remote.CreateDirectChatRequest
import com.example.data.remote.CreateGroupRequest
import com.example.data.remote.IncomingCallEvent
import com.example.data.remote.NetworkClient
import com.example.data.remote.NotificationItemDto
import com.example.data.remote.RealtimeEvent
import com.example.data.remote.RealtimeSocketClient
import com.example.data.remote.SendMessageRequest
import com.example.data.remote.StartCallRequest
import com.example.data.remote.UpdateGroupRequest
import com.example.data.remote.UserSearchDto
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.util.UUID

data class SocialUiState(
    val isBackendConfigured: Boolean = BackendConfig.isConfigured,
    val isSignedIn: Boolean = false,
    val isSocketConnected: Boolean = false,
    val isLoadingConversations: Boolean = false,
    val conversations: List<ConversationDto> = emptyList(),
    val conversationsError: String? = null,
    @StringRes val conversationsErrorResId: Int? = null,
    val searchResults: List<UserSearchDto> = emptyList(),
    val isSearchingUsers: Boolean = false,
    val activeConversationId: String? = null,
    val activeConversation: ConversationDto? = null,
    val messages: List<ChatMessageDto> = emptyList(),
    val hasMoreMessages: Boolean = false,
    val isLoadingMessages: Boolean = false,
    val isSendingMessage: Boolean = false,
    val chatError: String? = null,
    @StringRes val chatErrorResId: Int? = null,
    val typingUserLabel: String? = null,
    val typingUserName: String? = null,
    val incomingCall: IncomingCallEvent? = null,
    val notifications: List<NotificationItemDto> = emptyList(),
    val unreadNotificationCount: Int = 0,
    val latestLiveNotification: NotificationItemDto? = null,
    val onlineUserIds: Set<String> = emptySet(),
    val actionFeedback: String? = null,
    @StringRes val actionFeedbackResId: Int? = null
)

class SocialViewModel(
    private val networkClient: NetworkClient,
    private val socketClient: RealtimeSocketClient,
    val callManager: CallManager
) : ViewModel() {

    private fun isSignedIn(): Boolean = networkClient.hasBackendSession()

    private val _uiState = MutableStateFlow(
        SocialUiState(
            isBackendConfigured = BackendConfig.isConfigured,
            isSignedIn = isSignedIn()
        )
    )
    val uiState: StateFlow<SocialUiState> = _uiState.asStateFlow()

    val liveCallState: StateFlow<LiveCallUiState> = callManager.state

    private var typingClearJob: Job? = null
    private var loadConversationsJob: Job? = null
    private var loadMessagesJob: Job? = null
    private var searchUsersJob: Job? = null
    private var isCreatingConversation: Boolean = false
    private var isStartingCall: Boolean = false
    private var lastTypingSentAtMs: Long = 0L

    private suspend inline fun <T> runSuspendCatching(crossinline block: suspend () -> T): Result<T> {
        return try {
            Result.success(block())
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    init {
        viewModelScope.launch {
            networkClient.hasBackendSessionFlow.collect {
                refreshAuthAndConversations()
            }
        }

        viewModelScope.launch {
            socketClient.connected.collect { connected ->
                _uiState.update { it.copy(isSocketConnected = connected) }
            }
        }

        viewModelScope.launch {
            socketClient.events.collect { event ->
                handleRealtimeEvent(event)
            }
        }

        if (isSignedIn() && BackendConfig.isConfigured) {
            connectRealtime()
            loadConversations()
            refreshNotifications()
        }
    }

    fun connectRealtime() {
        viewModelScope.launch {
            if (isSignedIn() && BackendConfig.isConfigured) {
                socketClient.connect()
            }
        }
    }

    fun refreshAuthAndConversations() {
        val signedIn = isSignedIn()
        _uiState.update {
            it.copy(
                isSignedIn = signedIn,
                isBackendConfigured = BackendConfig.isConfigured
            )
        }
        if (signedIn && BackendConfig.isConfigured) {
            connectRealtime()
            loadConversations()
            refreshNotifications()
        } else {
            loadConversationsJob?.cancel()
            loadMessagesJob?.cancel()
            searchUsersJob?.cancel()
            socketClient.disconnect()
            _uiState.update {
                it.copy(
                    conversations = emptyList(),
                    messages = emptyList(),
                    activeConversationId = null,
                    activeConversation = null,
                    incomingCall = null,
                    notifications = emptyList(),
                    unreadNotificationCount = 0,
                    latestLiveNotification = null,
                    onlineUserIds = emptySet(),
                    searchResults = emptyList(),
                    isSocketConnected = false,
                    isLoadingConversations = false,
                    isLoadingMessages = false,
                    isSearchingUsers = false
                )
            }
        }
    }

    fun refreshNotifications() {
        val api = networkClient.api ?: return
        if (!isSignedIn()) return
        viewModelScope.launch {
            runSuspendCatching { api.getNotifications(page = 1, limit = 50, unreadOnly = false) }
                .onSuccess { env ->
                    val data = env.data ?: return@onSuccess
                    _uiState.update {
                        it.copy(
                            notifications = data.items,
                            unreadNotificationCount = data.unreadCount
                        )
                    }
                }
        }
    }

    fun markNotificationRead(notificationId: String) {
        val api = networkClient.api ?: return
        if (!isSignedIn() || notificationId.isBlank()) return
        viewModelScope.launch {
            runSuspendCatching { api.markNotificationRead(notificationId) }
                .onSuccess {
                    _uiState.update { state ->
                        val updated = state.notifications.map { n ->
                            if (n.id == notificationId) n.copy(isRead = true) else n
                        }
                        val nextUnread = updated.count { !it.isRead }
                        state.copy(notifications = updated, unreadNotificationCount = nextUnread)
                    }
                }
        }
    }

    fun markAllNotificationsRead() {
        val api = networkClient.api ?: return
        if (!isSignedIn()) return
        viewModelScope.launch {
            runSuspendCatching { api.markAllNotificationsRead() }
                .onSuccess {
                    _uiState.update { state ->
                        state.copy(
                            notifications = state.notifications.map { it.copy(isRead = true) },
                            unreadNotificationCount = 0
                        )
                    }
                }
        }
    }

    fun consumeLatestLiveNotification() {
        _uiState.update { it.copy(latestLiveNotification = null) }
    }

    fun loadConversations() {
        val api = networkClient.api
        if (api == null) {
            _uiState.update {
                it.copy(
                    isBackendConfigured = false,
                    isLoadingConversations = false,
                    conversationsError = null,
                    conversationsErrorResId = R.string.chat_err_backend_missing
                )
            }
            return
        }
        if (!isSignedIn()) {
            _uiState.update {
                it.copy(
                    isSignedIn = false,
                    isLoadingConversations = false,
                    conversations = emptyList(),
                    conversationsError = null,
                    conversationsErrorResId = R.string.chat_err_signin_needed
                )
            }
            return
        }

        loadConversationsJob?.cancel()
        loadConversationsJob = viewModelScope.launch {
            _uiState.update {
                it.copy(
                    isLoadingConversations = true,
                    conversationsError = null,
                    conversationsErrorResId = null
                )
            }
            runSuspendCatching { api.listConversations() }
                .onSuccess { envelope ->
                    val items = envelope.data.orEmpty()
                    val activeId = _uiState.value.activeConversationId
                    _uiState.update {
                        it.copy(
                            isLoadingConversations = false,
                            conversations = items,
                            activeConversation = items.find { c -> c.id == activeId } ?: it.activeConversation,
                            conversationsError = null,
                            conversationsErrorResId = null
                        )
                    }
                }
                .onFailure { err ->
                    val message = BackendConfig.extractApiErrorMessage(err)
                    _uiState.update {
                        it.copy(
                            isLoadingConversations = false,
                            conversationsError = message,
                            conversationsErrorResId = if (message.isBlank()) R.string.chat_err_load_conversations else null
                        )
                    }
                }
        }
    }

    fun searchUsers(query: String) {
        val api = networkClient.api ?: return
        val trimmed = query.trim()
        searchUsersJob?.cancel()
        if (trimmed.length < 2) {
            _uiState.update { it.copy(searchResults = emptyList(), isSearchingUsers = false) }
            return
        }
        searchUsersJob = viewModelScope.launch {
            _uiState.update { it.copy(isSearchingUsers = true) }
            runSuspendCatching { api.searchUsers(trimmed) }
                .onSuccess { env ->
                    _uiState.update {
                        it.copy(searchResults = env.data.orEmpty(), isSearchingUsers = false)
                    }
                }
                .onFailure {
                    _uiState.update { it.copy(searchResults = emptyList(), isSearchingUsers = false) }
                }
        }
    }

    fun clearSearchResults() {
        searchUsersJob?.cancel()
        _uiState.update { it.copy(searchResults = emptyList(), isSearchingUsers = false) }
    }

    fun createDirectChat(targetUserId: String, onOpened: (String) -> Unit) {
        val api = networkClient.api ?: return
        if (isCreatingConversation) return
        isCreatingConversation = true
        viewModelScope.launch {
            try {
                runSuspendCatching { api.createDirectChat(CreateDirectChatRequest(targetUserId)) }
                    .onSuccess { env ->
                        val conv = env.data
                        if (conv != null) {
                            loadConversations()
                            openConversation(conv.id)
                            onOpened(conv.id)
                        }
                    }
                    .onFailure { err ->
                        val message = BackendConfig.extractApiErrorMessage(err)
                        _uiState.update {
                            it.copy(
                                chatError = message,
                                chatErrorResId = if (message.isBlank()) R.string.chat_err_start_direct else null
                            )
                        }
                    }
            } finally {
                isCreatingConversation = false
            }
        }
    }

    fun createGroup(title: String, description: String?, memberIds: List<String>, onOpened: (String) -> Unit) {
        val api = networkClient.api ?: return
        if (isCreatingConversation) return
        isCreatingConversation = true
        viewModelScope.launch {
            try {
                runSuspendCatching {
                    api.createGroup(
                        CreateGroupRequest(
                            title = title.trim(),
                            description = description?.trim()?.ifBlank { null },
                            memberIds = memberIds
                        )
                    )
                }.onSuccess { env ->
                    val conv = env.data
                    if (conv != null) {
                        loadConversations()
                        openConversation(conv.id)
                        onOpened(conv.id)
                    }
                }.onFailure { err ->
                    val message = BackendConfig.extractApiErrorMessage(err)
                    _uiState.update {
                        it.copy(
                            chatError = message,
                            chatErrorResId = if (message.isBlank()) R.string.chat_err_create_group else null
                        )
                    }
                }
            } finally {
                isCreatingConversation = false
            }
        }
    }

    fun updateGroup(conversationId: String, title: String, description: String?) {
        val api = networkClient.api ?: return
        viewModelScope.launch {
            runCatching {
                api.updateGroup(
                    conversationId,
                    UpdateGroupRequest(
                        title = title.trim().ifBlank { null },
                        description = description?.trim()
                    )
                )
            }.onSuccess { env ->
                env.data?.let { updated ->
                    _uiState.update { state ->
                        state.copy(
                            activeConversation = updated,
                            conversations = state.conversations.map { if (it.id == updated.id) updated else it },
                            actionFeedback = null,
                            actionFeedbackResId = R.string.chat_msg_group_updated
                        )
                    }
                }
            }.onFailure { err ->
                val message = BackendConfig.extractApiErrorMessage(err)
                _uiState.update {
                    it.copy(
                        chatError = message,
                        chatErrorResId = if (message.isBlank()) R.string.chat_err_update_group else null
                    )
                }
            }
        }
    }

    fun addGroupMembers(conversationId: String, memberIds: List<String>) {
        val api = networkClient.api ?: return
        if (memberIds.isEmpty()) return
        viewModelScope.launch {
            runCatching {
                api.addGroupMembers(conversationId, AddGroupMembersRequest(memberIds))
            }.onSuccess { env ->
                env.data?.let { updated ->
                    _uiState.update { state ->
                        state.copy(
                            activeConversation = updated,
                            conversations = state.conversations.map { if (it.id == updated.id) updated else it },
                            actionFeedback = null,
                            actionFeedbackResId = R.string.chat_msg_members_added
                        )
                    }
                }
            }.onFailure { err ->
                val message = BackendConfig.extractApiErrorMessage(err)
                _uiState.update {
                    it.copy(
                        chatError = message,
                        chatErrorResId = if (message.isBlank()) R.string.chat_err_add_members else null
                    )
                }
            }
        }
    }

    fun removeGroupMember(conversationId: String, targetUserId: String, onLeftGroup: () -> Unit = {}) {
        val api = networkClient.api ?: return
        viewModelScope.launch {
            runCatching { api.removeGroupMember(conversationId, targetUserId) }
                .onSuccess {
                    loadConversations()
                    onLeftGroup()
                }
                .onFailure { err ->
                    val message = BackendConfig.extractApiErrorMessage(err)
                    _uiState.update {
                        it.copy(
                            chatError = message,
                            chatErrorResId = if (message.isBlank()) R.string.chat_err_remove_member else null
                        )
                    }
                }
        }
    }

    fun openConversation(conversationId: String) {
        val existing = _uiState.value.conversations.find { it.id == conversationId }
        _uiState.update {
            it.copy(
                activeConversationId = conversationId,
                activeConversation = existing,
                messages = emptyList(),
                hasMoreMessages = false,
                typingUserLabel = null,
                typingUserName = null,
                chatError = null,
                chatErrorResId = null
            )
        }
        socketClient.joinConversation(conversationId)
        loadMessages(conversationId, reset = true)
        markConversationRead(conversationId)
    }

    fun loadOlderMessages() {
        val convId = _uiState.value.activeConversationId ?: return
        if (!_uiState.value.hasMoreMessages || _uiState.value.isLoadingMessages) return
        loadMessages(convId, reset = false)
    }

    private fun loadMessages(conversationId: String, reset: Boolean) {
        val api = networkClient.api ?: return
        val before = if (reset) null else _uiState.value.messages.firstOrNull()?.id
        loadMessagesJob?.cancel()
        loadMessagesJob = viewModelScope.launch {
            _uiState.update { it.copy(isLoadingMessages = true, chatError = null, chatErrorResId = null) }
            runSuspendCatching { api.getMessages(conversationId, limit = 40, before = before) }
                .onSuccess { env ->
                    if (_uiState.value.activeConversationId != conversationId) return@onSuccess
                    val page = env.data
                    val fetched = page?.items.orEmpty()
                    _uiState.update { state ->
                        val merged = if (reset) {
                            fetched
                        } else {
                            (fetched + state.messages).distinctBy { it.id }
                        }
                        state.copy(
                            isLoadingMessages = false,
                            messages = merged,
                            hasMoreMessages = page?.hasMore == true
                        )
                    }
                }
                .onFailure { err ->
                    if (_uiState.value.activeConversationId != conversationId) return@onFailure
                    val message = BackendConfig.extractApiErrorMessage(err)
                    _uiState.update {
                        it.copy(
                            isLoadingMessages = false,
                            chatError = message,
                            chatErrorResId = if (message.isBlank()) R.string.chat_err_load_messages else null
                        )
                    }
                }
        }
    }

    fun sendMessage(body: String, onSuccess: () -> Unit = {}) {
        val convId = _uiState.value.activeConversationId ?: return
        val trimmed = body.trim()
        if (trimmed.isEmpty() || _uiState.value.isSendingMessage) return
        val api = networkClient.api ?: return

        viewModelScope.launch {
            _uiState.update { it.copy(isSendingMessage = true, chatError = null, chatErrorResId = null) }
            val clientMsgId = UUID.randomUUID().toString()
            runSuspendCatching {
                api.sendMessage(
                    convId,
                    SendMessageRequest(body = trimmed, type = "TEXT", clientMsgId = clientMsgId)
                )
            }.onSuccess { env ->
                val created = env.data
                _uiState.update { state ->
                    val updatedList = if (created != null && state.messages.none { it.id == created.id }) {
                        state.messages + created
                    } else {
                        state.messages
                    }
                    state.copy(isSendingMessage = false, messages = updatedList)
                }
                onSuccess()
                socketClient.sendTyping(convId, false)
                loadConversations()
            }.onFailure { err ->
                val message = BackendConfig.extractApiErrorMessage(err)
                _uiState.update {
                    it.copy(
                        isSendingMessage = false,
                        chatError = message,
                        chatErrorResId = if (message.isBlank()) R.string.chat_err_send_message else null
                    )
                }
            }
        }
    }

    fun notifyTyping(isTyping: Boolean) {
        val convId = _uiState.value.activeConversationId ?: return
        val now = System.currentTimeMillis()
        if (!isTyping || now - lastTypingSentAtMs > 1800L) {
            lastTypingSentAtMs = now
            socketClient.sendTyping(convId, isTyping)
        }
    }

    private fun markConversationRead(conversationId: String) {
        val api = networkClient.api ?: return
        viewModelScope.launch {
            runCatching { api.markConversationRead(conversationId) }
                .onSuccess {
                    _uiState.update { state ->
                        state.copy(
                            conversations = state.conversations.map {
                                if (it.id == conversationId) it.copy(unreadCount = 0) else it
                            }
                        )
                    }
                }
        }
    }

    fun startCall(
        conversationId: String,
        title: String,
        isVideoCall: Boolean,
        isGroup: Boolean,
        onReadyToOpenCallScreen: () -> Unit
    ) {
        val api = networkClient.api
        if (api == null) {
            _uiState.update { it.copy(chatError = null, chatErrorResId = R.string.call_err_backend_missing) }
            return
        }
        if (isStartingCall) return
        isStartingCall = true
        viewModelScope.launch {
            try {
                runSuspendCatching {
                    api.startCall(
                        StartCallRequest(
                            conversationId = conversationId,
                            type = if (isVideoCall) "VIDEO" else "AUDIO"
                        )
                    )
                }.onSuccess { env ->
                    val payload = env.data
                    if (payload != null) {
                        onReadyToOpenCallScreen()
                        callManager.joinRoom(
                            callId = payload.call.id,
                            title = title,
                            livekitUrl = payload.livekitUrl,
                            token = payload.token,
                            isVideoCall = isVideoCall,
                            isGroup = isGroup
                        )
                    } else {
                        _uiState.update {
                            it.copy(
                                chatError = env.message,
                                chatErrorResId = if (env.message.isNullOrBlank()) R.string.call_err_no_token else null
                            )
                        }
                    }
                }.onFailure { err ->
                    val message = BackendConfig.extractApiErrorMessage(err)
                    _uiState.update {
                        it.copy(
                            chatError = message,
                            chatErrorResId = if (message.isBlank()) R.string.call_err_start else null
                        )
                    }
                }
            } finally {
                isStartingCall = false
            }
        }
    }

    fun acceptIncomingCall(event: IncomingCallEvent, onReadyToOpenCallScreen: () -> Unit) {
        val api = networkClient.api ?: return
        _uiState.update { it.copy(incomingCall = null) }
        viewModelScope.launch {
            runCatching { api.acceptCall(event.callId) }
                .onSuccess { env ->
                    val payload = env.data
                    if (payload != null) {
                        onReadyToOpenCallScreen()
                        callManager.joinRoom(
                            callId = payload.call.id,
                            title = event.title.ifBlank { event.initiatorName },
                            livekitUrl = payload.livekitUrl,
                            token = payload.token,
                            isVideoCall = event.type.equals("VIDEO", ignoreCase = true),
                            isGroup = event.isGroup
                        )
                    } else {
                        _uiState.update { it.copy(chatError = null, chatErrorResId = R.string.call_err_join) }
                    }
                }
                .onFailure { err ->
                    val message = BackendConfig.extractApiErrorMessage(err)
                    _uiState.update {
                        it.copy(
                            chatError = message,
                            chatErrorResId = if (message.isBlank()) R.string.call_err_accept else null
                        )
                    }
                }
        }
    }

    fun rejectIncomingCall(event: IncomingCallEvent) {
        _uiState.update { it.copy(incomingCall = null) }
        val api = networkClient.api ?: return
        viewModelScope.launch {
            runCatching { api.rejectCall(event.callId) }
        }
    }

    fun endActiveCall(onFinished: () -> Unit) {
        val callId = callManager.state.value.callId
        callManager.leaveRoom()
        onFinished()
        val api = networkClient.api ?: return
        if (callId.isNotBlank()) {
            viewModelScope.launch {
                runCatching { api.endCall(callId) }
            }
        }
    }

    fun toggleMic() {
        viewModelScope.launch { callManager.toggleMicrophone() }
    }

    fun toggleCamera() {
        viewModelScope.launch { callManager.toggleCamera() }
    }

    fun switchCamera() {
        callManager.switchCamera()
    }

    fun toggleSpeaker() {
        callManager.toggleSpeaker()
    }

    fun clearFeedback() {
        _uiState.update {
            it.copy(
                chatError = null,
                chatErrorResId = null,
                actionFeedback = null,
                actionFeedbackResId = null
            )
        }
    }

    fun closeActiveConversation() {
        loadMessagesJob?.cancel()
        typingClearJob?.cancel()
        socketClient.leaveConversation()
        _uiState.update {
            it.copy(
                activeConversationId = null,
                activeConversation = null,
                typingUserLabel = null,
                typingUserName = null
            )
        }
    }

    private fun handleRealtimeEvent(event: RealtimeEvent) {
        when (event) {
            is RealtimeEvent.NewMessage -> {
                val activeId = _uiState.value.activeConversationId
                if (activeId == event.conversationId) {
                    val alreadyExists = _uiState.value.messages.any { it.id == event.messageId }
                    if (!alreadyExists) {
                        val incoming = ChatMessageDto(
                            id = event.messageId,
                            conversationId = event.conversationId,
                            senderId = event.senderId,
                            senderName = event.senderName,
                            type = "TEXT",
                            body = event.body,
                            status = "DELIVERED",
                            isMine = false,
                            createdAt = event.createdAt
                        )
                        _uiState.update { it.copy(messages = it.messages + incoming) }
                    }
                    markConversationRead(event.conversationId)
                }
                loadConversations()
            }

            is RealtimeEvent.ConversationRead -> {
                if (_uiState.value.activeConversationId == event.conversationId) {
                    _uiState.update { state ->
                        state.copy(
                            messages = state.messages.map { msg ->
                                if (msg.isMine) msg.copy(status = "READ") else msg
                            }
                        )
                    }
                }
            }

            is RealtimeEvent.Typing -> {
                if (_uiState.value.activeConversationId == event.conversationId) {
                    typingClearJob?.cancel()
                    if (event.isTyping) {
                        _uiState.update { it.copy(typingUserName = event.displayName, typingUserLabel = null) }
                        typingClearJob = viewModelScope.launch {
                            delay(3500)
                            _uiState.update { it.copy(typingUserName = null, typingUserLabel = null) }
                        }
                    } else {
                        _uiState.update { it.copy(typingUserName = null, typingUserLabel = null) }
                    }
                }
            }

            is RealtimeEvent.IncomingCall -> {
                _uiState.update { it.copy(incomingCall = event.call) }
            }

            is RealtimeEvent.CallEnded -> {
                if (_uiState.value.incomingCall?.callId == event.callId) {
                    _uiState.update { it.copy(incomingCall = null) }
                }
                if (callManager.state.value.callId == event.callId && event.sessionEnded) {
                    callManager.leaveRoom()
                }
            }

            is RealtimeEvent.ConnectionReady -> {
                _uiState.update { it.copy(unreadNotificationCount = event.unreadCount) }
                refreshNotifications()
            }

            is RealtimeEvent.NewNotification -> {
                _uiState.update { state ->
                    val merged = listOf(event.notification) + state.notifications.filterNot { it.id == event.notification.id }
                    state.copy(
                        notifications = merged.take(100),
                        unreadNotificationCount = merged.count { !it.isRead },
                        latestLiveNotification = event.notification
                    )
                }
            }

            is RealtimeEvent.Presence -> {
                _uiState.update { state ->
                    val nextSet = if (event.online) {
                        state.onlineUserIds + event.userId
                    } else {
                        state.onlineUserIds - event.userId
                    }
                    state.copy(onlineUserIds = nextSet)
                }
            }

            is RealtimeEvent.CallAccepted,
            is RealtimeEvent.CallRejected,
            is RealtimeEvent.FriendRequestUpdated,
            is RealtimeEvent.RaceInvitationReceived,
            is RealtimeEvent.RacePortalChanged,
            is RealtimeEvent.RaceRoomChanged,
            is RealtimeEvent.RaceRoomSyncNeeded -> Unit
        }
    }

    override fun onCleared() {
        typingClearJob?.cancel()
        loadConversationsJob?.cancel()
        loadMessagesJob?.cancel()
        searchUsersJob?.cancel()
        socketClient.disconnect()
        callManager.leaveRoom()
        super.onCleared()
    }

    class Factory(
        private val networkClient: NetworkClient,
        private val socketClient: RealtimeSocketClient,
        private val callManager: CallManager
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return SocialViewModel(networkClient, socketClient, callManager) as T
        }
    }
}
