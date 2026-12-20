package com.example.calls

import android.content.Context
import android.media.AudioManager
import android.util.Log
import io.livekit.android.LiveKit
import io.livekit.android.events.RoomEvent
import io.livekit.android.events.collect
import io.livekit.android.room.Room
import io.livekit.android.room.participant.Participant
import io.livekit.android.room.track.CameraPosition
import io.livekit.android.room.track.LocalVideoTrack
import io.livekit.android.room.track.Track
import io.livekit.android.room.track.VideoTrack
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

enum class ActiveCallPhase {
    IDLE,
    CONNECTING,
    CONNECTED,
    RECONNECTING,
    ENDED,
    ERROR
}

data class CallParticipantUi(
    val identity: String,
    val name: String,
    val isLocal: Boolean,
    val isMuted: Boolean,
    val videoTrack: VideoTrack?
)

data class LiveCallUiState(
    val phase: ActiveCallPhase = ActiveCallPhase.IDLE,
    val callId: String = "",
    val title: String = "",
    val isVideoCall: Boolean = false,
    val isGroup: Boolean = false,
    val isMicEnabled: Boolean = true,
    val isCameraEnabled: Boolean = false,
    val isSpeakerOn: Boolean = true,
    val errorMessage: String? = null,
    val participants: List<CallParticipantUi> = emptyList()
)

/**
 * Manages the LiveKit Room lifecycle strictly using short-lived tokens issued by the backend.
 * Never holds or generates privileged LiveKit API secrets on the Android device.
 */
class CallManager(private val appContext: Context) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var room: Room? = null
    private var eventJob: Job? = null

    private val _state = MutableStateFlow(LiveCallUiState())
    val state: StateFlow<LiveCallUiState> = _state.asStateFlow()

    val currentRoom: Room? get() = room

    suspend fun joinRoom(
        callId: String,
        title: String,
        livekitUrl: String,
        token: String,
        isVideoCall: Boolean,
        isGroup: Boolean
    ): Result<Unit> {
        leaveRoom()
        _state.value = LiveCallUiState(
            phase = ActiveCallPhase.CONNECTING,
            callId = callId,
            title = title,
            isVideoCall = isVideoCall,
            isGroup = isGroup,
            isMicEnabled = true,
            isCameraEnabled = isVideoCall,
            isSpeakerOn = isVideoCall
        )

        return try {
            val createdRoom = LiveKit.create(appContext)
            room = createdRoom
            configureAudioOutput(isVideoCall)

            eventJob = scope.launch {
                createdRoom.events.collect { event ->
                    when (event) {
                        is RoomEvent.Connected -> {
                            _state.update { it.copy(phase = ActiveCallPhase.CONNECTED, errorMessage = null) }
                            refreshParticipants()
                        }
                        is RoomEvent.Reconnecting -> {
                            _state.update { it.copy(phase = ActiveCallPhase.RECONNECTING) }
                        }
                        is RoomEvent.Reconnected -> {
                            _state.update { it.copy(phase = ActiveCallPhase.CONNECTED) }
                            refreshParticipants()
                        }
                        is RoomEvent.Disconnected -> {
                            _state.update { it.copy(phase = ActiveCallPhase.ENDED) }
                        }
                        is RoomEvent.ParticipantConnected,
                        is RoomEvent.ParticipantDisconnected,
                        is RoomEvent.TrackSubscribed,
                        is RoomEvent.TrackUnsubscribed,
                        is RoomEvent.TrackMuted,
                        is RoomEvent.TrackUnmuted,
                        is RoomEvent.TrackPublished,
                        is RoomEvent.TrackUnpublished -> {
                            refreshParticipants()
                        }
                        else -> Unit
                    }
                }
            }

            createdRoom.connect(livekitUrl, token)
            createdRoom.localParticipant.setMicrophoneEnabled(true)
            if (isVideoCall) {
                createdRoom.localParticipant.setCameraEnabled(true)
            }
            refreshParticipants()
            _state.update { it.copy(phase = ActiveCallPhase.CONNECTED) }
            Result.success(Unit)
        } catch (e: Exception) {
            Log.e(TAG, "LiveKit join failed: ${e.message}")
            _state.update {
                it.copy(
                    phase = ActiveCallPhase.ERROR,
                    errorMessage = e.message ?: "Unable to connect to call."
                )
            }
            Result.failure(e)
        }
    }

    suspend fun toggleMicrophone() {
        val r = room ?: return
        val next = !_state.value.isMicEnabled
        runCatching { r.localParticipant.setMicrophoneEnabled(next) }
        _state.update { it.copy(isMicEnabled = next) }
        refreshParticipants()
    }

    suspend fun toggleCamera() {
        val r = room ?: return
        val next = !_state.value.isCameraEnabled
        runCatching { r.localParticipant.setCameraEnabled(next) }
        _state.update { it.copy(isCameraEnabled = next) }
        refreshParticipants()
    }

    fun switchCamera() {
        val localTrack = room?.localParticipant
            ?.getTrackPublication(Track.Source.CAMERA)
            ?.track as? LocalVideoTrack ?: return
        val nextPos = if (localTrack.options.position == CameraPosition.FRONT) {
            CameraPosition.BACK
        } else {
            CameraPosition.FRONT
        }
        localTrack.switchCamera(position = nextPos)
    }

    fun toggleSpeaker() {
        val next = !_state.value.isSpeakerOn
        configureAudioOutput(next)
        _state.update { it.copy(isSpeakerOn = next) }
    }

    fun leaveRoom() {
        eventJob?.cancel()
        eventJob = null
        room?.disconnect()
        room?.release()
        room = null
        _state.value = LiveCallUiState(phase = ActiveCallPhase.IDLE)
    }

    private fun configureAudioOutput(speakerOn: Boolean) {
        runCatching {
            val audioManager = appContext.getSystemService(Context.AUDIO_SERVICE) as AudioManager
            audioManager.mode = AudioManager.MODE_IN_COMMUNICATION
            @Suppress("DEPRECATION")
            audioManager.isSpeakerphoneOn = speakerOn
        }
    }

    private fun refreshParticipants() {
        val r = room ?: return
        val list = mutableListOf<CallParticipantUi>()
        list.add(toUiParticipant(r.localParticipant, true))
        r.remoteParticipants.values.forEach { remote ->
            list.add(toUiParticipant(remote, false))
        }
        _state.update { it.copy(participants = list) }
    }

    private fun toUiParticipant(p: Participant, isLocal: Boolean): CallParticipantUi {
        val videoPub = p.getTrackPublication(Track.Source.CAMERA)
        val audioPub = p.getTrackPublication(Track.Source.MICROPHONE)
        val videoTrack = if (videoPub != null && !videoPub.muted) videoPub.track as? VideoTrack else null
        return CallParticipantUi(
            identity = p.identity?.value ?: p.sid.value,
            name = p.name?.takeIf { it.isNotBlank() } ?: if (isLocal) "You" else "Runner",
            isLocal = isLocal,
            isMuted = audioPub?.muted ?: false,
            videoTrack = videoTrack
        )
    }

    companion object {
        private const val TAG = "CallManager"
    }
}
