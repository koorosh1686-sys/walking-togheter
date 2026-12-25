package com.example.data.remote

import android.util.Log
import com.google.firebase.auth.FirebaseAuth
import io.socket.client.IO
import io.socket.client.Socket
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await
import org.json.JSONObject
import java.net.URI

sealed class RealtimeEvent {
    data class NewMessage(val conversationId: String, val messageId: String, val senderId: String, val senderName: String, val body: String, val createdAt: String) : RealtimeEvent()
    data class ConversationRead(val conversationId: String, val userId: String, val readAt: String) : RealtimeEvent()
    data class Typing(val conversationId: String, val userId: String, val displayName: String, val isTyping: Boolean) : RealtimeEvent()
    data class IncomingCall(val call: IncomingCallEvent) : RealtimeEvent()
    data class CallAccepted(val callId: String, val userId: String) : RealtimeEvent()
    data class CallRejected(val callId: String, val userId: String) : RealtimeEvent()
    data class CallEnded(val callId: String, val sessionEnded: Boolean) : RealtimeEvent()
}

class RealtimeSocketClient(
    private val firebaseAuthProvider: () -> FirebaseAuth? = {
        runCatching { FirebaseAuth.getInstance() }.getOrNull()
    }
) {
    private val clientScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var tokenRefreshJob: Job? = null
    @Volatile
    private var lastTokenRefreshAttemptMs: Long = 0L
    private var socket: Socket? = null
    @Volatile
    private var activeConversationId: String? = null

    private val _connected = MutableStateFlow(false)
    val connected: StateFlow<Boolean> = _connected.asStateFlow()

    private val _events = MutableSharedFlow<RealtimeEvent>(extraBufferCapacity = 64)
    val events: SharedFlow<RealtimeEvent> = _events.asSharedFlow()

    suspend fun connect(forceTokenRefresh: Boolean = false) {
        val baseUrl = BackendConfig.extractSocketOrigin(
            rawWsUrl = BackendConfig.wsBaseUrl,
            rawApiUrl = BackendConfig.apiBaseUrl
        ) ?: return

        val currentUser = runCatching { firebaseAuthProvider()?.currentUser }.getOrNull() ?: return
        val idToken = runCatching {
            currentUser.getIdToken(forceTokenRefresh).await().token
        }.getOrNull() ?: return

        disconnect(clearActiveConversation = false)

        runCatching {
            val options = IO.Options.builder()
                .setAuth(mapOf("token" to idToken))
                .setReconnection(true)
                .setReconnectionAttempts(Int.MAX_VALUE)
                .setReconnectionDelay(1500)
                .setTransports(arrayOf("websocket", "polling"))
                .build()

            val client = IO.socket(URI.create("$baseUrl/ws"), options)
            client.on(Socket.EVENT_CONNECT) {
                _connected.value = true
                activeConversationId?.let { convId ->
                    runCatching {
                        client.emit("conversation:join", JSONObject().put("conversationId", convId))
                    }
                }
            }
            client.on(Socket.EVENT_DISCONNECT) { _connected.value = false }
            client.on(Socket.EVENT_CONNECT_ERROR) { args ->
                _connected.value = false
                Log.w(TAG, "Socket connect error: ${args.firstOrNull()}")
                val now = System.currentTimeMillis()
                if (now - lastTokenRefreshAttemptMs >= TOKEN_REFRESH_COOLDOWN_MS && tokenRefreshJob?.isActive != true) {
                    lastTokenRefreshAttemptMs = now
                    tokenRefreshJob = clientScope.launch {
                        connect(forceTokenRefresh = true)
                    }
                }
            }

            client.on("message:new") { args ->
                val root = args.firstOrNull() as? JSONObject ?: return@on
                val convId = root.optString("conversation_id")
                val msg = root.optJSONObject("message") ?: return@on
                _events.tryEmit(
                    RealtimeEvent.NewMessage(
                        conversationId = convId,
                        messageId = msg.optString("id"),
                        senderId = msg.optString("sender_id"),
                        senderName = msg.optString("sender_name"),
                        body = msg.optString("body"),
                        createdAt = msg.optString("created_at")
                    )
                )
            }

            client.on("message:read") { args ->
                val root = args.firstOrNull() as? JSONObject ?: return@on
                _events.tryEmit(
                    RealtimeEvent.ConversationRead(
                        conversationId = root.optString("conversation_id"),
                        userId = root.optString("user_id"),
                        readAt = root.optString("read_at")
                    )
                )
            }

            client.on("conversation:typing") { args ->
                val root = args.firstOrNull() as? JSONObject ?: return@on
                _events.tryEmit(
                    RealtimeEvent.Typing(
                        conversationId = root.optString("conversationId"),
                        userId = root.optString("userId"),
                        displayName = root.optString("displayName"),
                        isTyping = root.optBoolean("isTyping")
                    )
                )
            }

            client.on("call:incoming") { args ->
                val root = args.firstOrNull() as? JSONObject ?: return@on
                _events.tryEmit(
                    RealtimeEvent.IncomingCall(
                        IncomingCallEvent(
                            callId = root.optString("call_id"),
                            conversationId = root.optString("conversation_id"),
                            roomName = root.optString("room_name"),
                            type = root.optString("type", "AUDIO"),
                            isGroup = root.optBoolean("is_group"),
                            initiatorName = root.optString("initiator_name", "Runner"),
                            title = root.optString("title", "Incoming Call")
                        )
                    )
                )
            }

            client.on("call:accepted") { args ->
                val root = args.firstOrNull() as? JSONObject ?: return@on
                _events.tryEmit(
                    RealtimeEvent.CallAccepted(
                        callId = root.optString("call_id"),
                        userId = root.optString("user_id")
                    )
                )
            }

            client.on("call:rejected") { args ->
                val root = args.firstOrNull() as? JSONObject ?: return@on
                _events.tryEmit(
                    RealtimeEvent.CallRejected(
                        callId = root.optString("call_id"),
                        userId = root.optString("user_id")
                    )
                )
            }

            client.on("call:ended") { args ->
                val root = args.firstOrNull() as? JSONObject ?: return@on
                _events.tryEmit(
                    RealtimeEvent.CallEnded(
                        callId = root.optString("call_id"),
                        sessionEnded = root.optBoolean("session_ended", true)
                    )
                )
            }

            client.connect()
            socket = client
        }.onFailure { err ->
            Log.w(TAG, "Failed to initialize WebSocket: ${err.message}")
        }
    }

    fun joinConversation(conversationId: String) {
        if (conversationId.isBlank()) return
        activeConversationId = conversationId
        runCatching {
            socket?.emit("conversation:join", JSONObject().put("conversationId", conversationId))
        }.onFailure { err ->
            Log.w(TAG, "Failed to join conversation: ${err.message}")
        }
    }

    fun leaveConversation() {
        activeConversationId = null
    }

    fun sendTyping(conversationId: String, isTyping: Boolean) {
        if (conversationId.isBlank()) return
        runCatching {
            socket?.emit(
                "conversation:typing",
                JSONObject().put("conversationId", conversationId).put("isTyping", isTyping)
            )
        }.onFailure { err ->
            Log.w(TAG, "Failed to emit typing event: ${err.message}")
        }
    }

    fun disconnect(clearActiveConversation: Boolean = true) {
        tokenRefreshJob?.cancel()
        tokenRefreshJob = null
        if (clearActiveConversation) {
            activeConversationId = null
        }
        runCatching { socket?.disconnect() }
        runCatching { socket?.off() }
        socket = null
        _connected.value = false
    }

    companion object {
        private const val TAG = "RealtimeSocketClient"
        private const val TOKEN_REFRESH_COOLDOWN_MS = 15_000L
    }
}
