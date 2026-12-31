package com.example.data.remote

import android.util.Log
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
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONObject
import java.net.URI

sealed class RealtimeEvent {
    data class ConnectionReady(val userId: String, val unreadCount: Int) : RealtimeEvent()
    data class NewNotification(val notification: NotificationItemDto) : RealtimeEvent()
    data class Presence(val userId: String, val online: Boolean, val lastSeenAt: String?) : RealtimeEvent()
    data class NewMessage(val conversationId: String, val messageId: String, val senderId: String, val senderName: String, val body: String, val createdAt: String) : RealtimeEvent()
    data class ConversationRead(val conversationId: String, val userId: String, val readAt: String) : RealtimeEvent()
    data class Typing(val conversationId: String, val userId: String, val displayName: String, val isTyping: Boolean) : RealtimeEvent()
    data class IncomingCall(val call: IncomingCallEvent) : RealtimeEvent()
    data class CallAccepted(val callId: String, val userId: String) : RealtimeEvent()
    data class CallRejected(val callId: String, val userId: String) : RealtimeEvent()
    data class CallEnded(val callId: String, val sessionEnded: Boolean) : RealtimeEvent()
    data class FriendRequestUpdated(val type: String, val requestId: String?) : RealtimeEvent()
    data class RaceInvitationReceived(val invitationId: String, val roomId: String, val roomName: String, val inviterName: String) : RealtimeEvent()
    data class RacePortalChanged(val eventName: String, val roomId: String?) : RealtimeEvent()
    data class RaceRoomSyncNeeded(val roomIds: List<String>) : RealtimeEvent()
    data class RaceRoomChanged(
        val eventName: String,
        val roomId: String?,
        val userId: String? = null,
        val disqualified: Boolean = false,
        val status: String? = null,
        val distanceMeters: Double? = null,
        val steps: Int? = null,
        val calories: Double? = null,
        val avgSpeedKmh: Double? = null,
        val trackingQuality: Double? = null,
        val riskLevel: String? = null,
        val disqualificationReason: String? = null,
        val countdownSeconds: Int? = null,
        val countdownStartedAt: String? = null,
        val startedAt: String? = null,
        val endedAt: String? = null,
        val serverTime: String? = null,
        val lastSequence: Int? = null,
        val winnerId: String? = null
    ) : RealtimeEvent()
}

class RealtimeSocketClient(
    private val backendAccessTokenProvider: suspend (Boolean) -> String? = { null }
) {
    private val clientScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val connectMutex = Mutex()
    private var tokenRefreshJob: Job? = null
    @Volatile
    private var lastTokenRefreshAttemptMs: Long = 0L
    private var socket: Socket? = null
    @Volatile
    private var activeConversationId: String? = null
    @Volatile
    private var activeRaceRoomId: String? = null
    @Volatile
    private var watchingRacePortal: Boolean = false

    private val _connected = MutableStateFlow(false)
    val connected: StateFlow<Boolean> = _connected.asStateFlow()

    private val _events = MutableSharedFlow<RealtimeEvent>(extraBufferCapacity = 64)
    val events: SharedFlow<RealtimeEvent> = _events.asSharedFlow()

    suspend fun connect(forceTokenRefresh: Boolean = false) {
        connectMutex.withLock {
        val baseUrl = BackendConfig.extractSocketOrigin(
            rawWsUrl = BackendConfig.wsBaseUrl,
            rawApiUrl = BackendConfig.apiBaseUrl
        ) ?: return@withLock

        val accessToken = runCatching {
            backendAccessTokenProvider(forceTokenRefresh)
        }.getOrNull() ?: return@withLock

        disconnect(clearActiveConversation = false, cancelRefreshJob = false)

        runCatching {
            val options = IO.Options.builder()
                .setAuth(mapOf("token" to accessToken))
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
                if (watchingRacePortal) {
                    runCatching { client.emit("race:portal:subscribe") }
                }
                activeRaceRoomId?.let { roomId ->
                    runCatching {
                        client.emit("race:room:subscribe", JSONObject().put("roomId", roomId))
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

            client.on("connection:ready") { args ->
                val root = args.firstOrNull() as? JSONObject ?: return@on
                _events.tryEmit(
                    RealtimeEvent.ConnectionReady(
                        userId = root.optString("userId"),
                        unreadCount = root.optInt("unreadCount", 0)
                    )
                )
            }

            client.on("notification:new") { args ->
                val root = args.firstOrNull() as? JSONObject ?: return@on
                val dataObj = root.optJSONObject("data")
                val dataMap = if (dataObj != null) {
                    buildMap<String, Any?> {
                        val keys = dataObj.keys()
                        while (keys.hasNext()) {
                            val k = keys.next()
                            put(k, dataObj.opt(k)?.takeIf { it != JSONObject.NULL })
                        }
                    }
                } else null
                _events.tryEmit(
                    RealtimeEvent.NewNotification(
                        NotificationItemDto(
                            id = root.optString("id"),
                            type = root.optString("type", "SYSTEM"),
                            title = root.optString("title"),
                            body = root.optString("body"),
                            data = dataMap,
                            isRead = root.optBoolean("is_read", false),
                            createdAt = root.optString("created_at")
                        )
                    )
                )
            }

            client.on("user:presence") { args ->
                val root = args.firstOrNull() as? JSONObject ?: return@on
                _events.tryEmit(
                    RealtimeEvent.Presence(
                        userId = root.optString("userId"),
                        online = root.optBoolean("online", false),
                        lastSeenAt = root.optString("lastSeenAt").takeIf { it.isNotBlank() }
                    )
                )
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

            client.on("friend:request:updated") { args ->
                val root = args.firstOrNull() as? JSONObject ?: return@on
                _events.tryEmit(
                    RealtimeEvent.FriendRequestUpdated(
                        type = root.optString("type", "updated"),
                        requestId = root.optString("request_id").takeIf { it.isNotBlank() }
                    )
                )
            }

            client.on("race:invitation:new") { args ->
                val root = args.firstOrNull() as? JSONObject ?: return@on
                _events.tryEmit(
                    RealtimeEvent.RaceInvitationReceived(
                        invitationId = root.optString("id"),
                        roomId = root.optString("room_id"),
                        roomName = root.optString("room_name"),
                        inviterName = root.optString("inviter_name", "Runner")
                    )
                )
            }

            client.on("race:room:sync_needed") { args ->
                val root = args.firstOrNull() as? JSONObject ?: return@on
                val arr = root.optJSONArray("room_ids")
                val ids = buildList {
                    if (arr != null) {
                        for (i in 0 until arr.length()) {
                            val id = arr.optString(i)
                            if (id.isNotBlank()) add(id)
                        }
                    }
                }
                _events.tryEmit(RealtimeEvent.RaceRoomSyncNeeded(ids))
            }

            val portalEvents = listOf(
                "race:portal:snapshot",
                "race:room:created",
                "race:room:updated",
                "race:finished",
                "race:cancelled"
            )
            portalEvents.forEach { ev ->
                client.on(ev) { args ->
                    val root = args.firstOrNull() as? JSONObject
                    val roomId = root?.optString("room_id")?.takeIf { it.isNotBlank() }
                        ?: root?.optString("id")?.takeIf { it.isNotBlank() }
                    _events.tryEmit(RealtimeEvent.RacePortalChanged(ev, roomId))
                    if (ev == "race:room:updated" || ev == "race:finished" || ev == "race:cancelled") {
                        _events.tryEmit(parseRaceRoomEvent(ev, root))
                    }
                }
            }

            val roomEvents = listOf(
                "race:room:joined",
                "race:room:left",
                "race:room:full",
                "race:room:ready",
                "race:countdown",
                "race:started",
                "race:participant:updated",
                "race:participant:disconnected",
                "race:participant:reconnected"
            )
            roomEvents.forEach { ev ->
                client.on(ev) { args ->
                    val root = args.firstOrNull() as? JSONObject
                    _events.tryEmit(parseRaceRoomEvent(ev, root))
                }
            }

            client.connect()
            socket = client
        }.onFailure { err ->
            Log.w(TAG, "Failed to initialize WebSocket: ${err.message}")
        }
        }
    }

    fun subscribeRacePortal() {
        watchingRacePortal = true
        runCatching { socket?.emit("race:portal:subscribe") }
    }

    fun unsubscribeRacePortal() {
        watchingRacePortal = false
        runCatching { socket?.emit("race:portal:unsubscribe") }
    }

    fun subscribeRaceRoom(roomId: String) {
        if (roomId.isBlank()) return
        activeRaceRoomId = roomId
        runCatching {
            socket?.emit("race:room:subscribe", JSONObject().put("roomId", roomId))
        }
    }

    fun unsubscribeRaceRoom(roomId: String) {
        if (roomId.isBlank()) return
        if (activeRaceRoomId == roomId) {
            activeRaceRoomId = null
        }
        runCatching {
            socket?.emit("race:room:unsubscribe", JSONObject().put("roomId", roomId))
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

    fun disconnect(clearActiveConversation: Boolean = true, cancelRefreshJob: Boolean = true) {
        if (cancelRefreshJob) {
            tokenRefreshJob?.cancel()
            tokenRefreshJob = null
        }
        if (clearActiveConversation) {
            activeConversationId = null
            activeRaceRoomId = null
            watchingRacePortal = false
        }
        runCatching { socket?.disconnect() }
        runCatching { socket?.off() }
        socket = null
        _connected.value = false
    }

    private fun parseRaceRoomEvent(eventName: String, root: JSONObject?): RealtimeEvent.RaceRoomChanged {
        val nestedRoom = root?.optJSONObject("room")
        val roomId = root?.optString("room_id")?.takeIf { it.isNotBlank() }
            ?: root?.optString("id")?.takeIf { it.isNotBlank() }
            ?: nestedRoom?.optString("id")?.takeIf { it.isNotBlank() }
        val userId = root?.optString("user_id")?.takeIf { it.isNotBlank() }
        val dq = root?.optBoolean("disqualified", false) ?: false
        val status = root?.optString("status")?.takeIf { it.isNotBlank() }
            ?: nestedRoom?.optString("status")?.takeIf { it.isNotBlank() }
        return RealtimeEvent.RaceRoomChanged(
            eventName = eventName,
            roomId = roomId,
            userId = userId,
            disqualified = dq,
            status = status,
            distanceMeters = root?.takeIf { it.has("distance_meters") && !it.isNull("distance_meters") }?.optDouble("distance_meters")?.takeIf { it.isFinite() },
            steps = root?.takeIf { it.has("steps") && !it.isNull("steps") }?.optInt("steps"),
            calories = root?.takeIf { it.has("calories") && !it.isNull("calories") }?.optDouble("calories")?.takeIf { it.isFinite() },
            avgSpeedKmh = root?.takeIf { it.has("avg_speed_kmh") && !it.isNull("avg_speed_kmh") }?.optDouble("avg_speed_kmh")?.takeIf { it.isFinite() },
            trackingQuality = root?.takeIf { it.has("tracking_quality") && !it.isNull("tracking_quality") }?.optDouble("tracking_quality")?.takeIf { it.isFinite() },
            riskLevel = root?.optString("risk_level")?.takeIf { it.isNotBlank() },
            disqualificationReason = root?.optString("disqualification_reason")?.takeIf { it.isNotBlank() },
            countdownSeconds = root?.takeIf { it.has("countdown_seconds") && !it.isNull("countdown_seconds") }?.optInt("countdown_seconds")
                ?: nestedRoom?.takeIf { it.has("countdown_seconds") && !it.isNull("countdown_seconds") }?.optInt("countdown_seconds"),
            countdownStartedAt = root?.optString("countdown_started_at")?.takeIf { it.isNotBlank() }
                ?: nestedRoom?.optString("countdown_started_at")?.takeIf { it.isNotBlank() },
            startedAt = root?.optString("started_at")?.takeIf { it.isNotBlank() }
                ?: nestedRoom?.optString("started_at")?.takeIf { it.isNotBlank() },
            endedAt = root?.optString("ended_at")?.takeIf { it.isNotBlank() }
                ?: nestedRoom?.optString("ended_at")?.takeIf { it.isNotBlank() },
            serverTime = root?.optString("server_time")?.takeIf { it.isNotBlank() }
                ?: nestedRoom?.optString("server_time")?.takeIf { it.isNotBlank() },
            lastSequence = root?.takeIf { it.has("last_sequence") && !it.isNull("last_sequence") }?.optInt("last_sequence"),
            winnerId = root?.optString("winner_id")?.takeIf { it.isNotBlank() }
                ?: nestedRoom?.optString("winner_id")?.takeIf { it.isNotBlank() }
        )
    }

    @androidx.annotation.VisibleForTesting
    internal fun emitEventForTest(event: RealtimeEvent) {
        _events.tryEmit(event)
    }

    companion object {
        private const val TAG = "RealtimeSocketClient"
        private const val TOKEN_REFRESH_COOLDOWN_MS = 15_000L
    }
}
