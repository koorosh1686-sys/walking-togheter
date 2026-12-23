package com.example.ui.screens

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.VolumeOff
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.CallEnd
import androidx.compose.material.icons.rounded.Cameraswitch
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.MicOff
import androidx.compose.material.icons.rounded.Videocam
import androidx.compose.material.icons.rounded.VideocamOff
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import com.example.R
import com.example.calls.ActiveCallPhase
import com.example.calls.CallManager
import com.example.calls.CallParticipantUi
import com.example.calls.LiveCallUiState
import com.example.i18n.LocalAppLanguage
import com.example.i18n.LocaleManager
import com.example.ui.theme.CharcoalElevated
import com.example.ui.theme.CharcoalPanel
import com.example.ui.theme.DeepForestBackground
import com.example.ui.theme.LimeAccent
import com.example.ui.theme.OnLimeDark
import com.example.ui.theme.PanelBorder
import com.example.ui.theme.StatusInvalid
import com.example.ui.theme.StatusValid
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import io.livekit.android.renderer.SurfaceViewRenderer
import kotlinx.coroutines.launch
import livekit.org.webrtc.RendererCommon

@Composable
fun CallScreen(
    callState: LiveCallUiState,
    callManager: CallManager,
    onToggleMic: () -> Unit,
    onToggleCamera: () -> Unit,
    onSwitchCamera: () -> Unit,
    onToggleSpeaker: () -> Unit,
    onEndCall: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var permissionsDenied by remember { mutableStateOf(false) }

    BackHandler {
        onEndCall()
    }

    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) { results ->
        val micGranted = results[Manifest.permission.RECORD_AUDIO] == true ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
        val camGranted = results[Manifest.permission.CAMERA] == true ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
        permissionsDenied = !micGranted
        if (micGranted || camGranted) {
            scope.launch {
                callManager.enableGrantedMedia(micGranted = micGranted, cameraGranted = camGranted)
            }
        }
    }

    LaunchedEffect(callState.isVideoCall) {
        val needed = buildList {
            if (ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
                add(Manifest.permission.RECORD_AUDIO)
            }
            if (callState.isVideoCall &&
                ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED
            ) {
                add(Manifest.permission.CAMERA)
            }
        }
        if (needed.isNotEmpty()) {
            permissionLauncher.launch(needed.toTypedArray())
        }
    }

    val language = LocalAppLanguage.current
    val statusText = when (callState.phase) {
        ActiveCallPhase.IDLE -> stringResource(R.string.call_preparing)
        ActiveCallPhase.CONNECTING -> stringResource(R.string.call_connecting)
        ActiveCallPhase.CONNECTED -> if (callState.isGroup) {
            stringResource(
                R.string.call_connected_group,
                LocaleManager.formatInteger(callState.participants.size, language)
            )
        } else {
            stringResource(R.string.call_connected)
        }
        ActiveCallPhase.RECONNECTING -> stringResource(R.string.call_reconnecting)
        ActiveCallPhase.ENDED -> stringResource(R.string.call_ended)
        ActiveCallPhase.ERROR -> callState.errorMessage ?: stringResource(R.string.call_error_failed)
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(DeepForestBackground)
            .padding(horizontal = 20.dp, vertical = 20.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.SpaceBetween
    ) {
        // Header
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(
                text = callState.title.ifBlank {
                    stringResource(if (callState.isVideoCall) R.string.call_default_video else R.string.call_default_audio)
                },
                style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.Bold),
                color = TextPrimary
            )
            Surface(
                shape = RoundedCornerShape(50),
                color = CharcoalPanel,
                border = BorderStroke(1.dp, PanelBorder)
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 5.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(8.dp)
                            .clip(CircleShape)
                            .background(
                                when (callState.phase) {
                                    ActiveCallPhase.CONNECTED -> StatusValid
                                    ActiveCallPhase.ERROR, ActiveCallPhase.ENDED -> StatusInvalid
                                    else -> LimeAccent
                                }
                            )
                    )
                    Text(
                        text = statusText,
                        style = MaterialTheme.typography.labelMedium,
                        color = TextSecondary
                    )
                }
            }
        }

        if (permissionsDenied) {
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = StatusInvalid.copy(alpha = 0.14f),
                border = BorderStroke(1.dp, StatusInvalid.copy(alpha = 0.5f)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text(
                        text = stringResource(R.string.call_mic_rationale),
                        style = MaterialTheme.typography.bodySmall,
                        color = TextPrimary
                    )
                    Button(
                        onClick = {
                            permissionLauncher.launch(
                                if (callState.isVideoCall) {
                                    arrayOf(Manifest.permission.RECORD_AUDIO, Manifest.permission.CAMERA)
                                } else {
                                    arrayOf(Manifest.permission.RECORD_AUDIO)
                                }
                            )
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = LimeAccent, contentColor = OnLimeDark)
                    ) {
                        Text(stringResource(R.string.call_allow_permissions), fontWeight = FontWeight.Bold)
                    }
                }
            }
        }

        // Participant Grid
        val participants = callState.participants
        if (participants.isEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
                contentAlignment = Alignment.Center
            ) {
                Box(
                    modifier = Modifier
                        .size(120.dp)
                        .clip(CircleShape)
                        .background(CharcoalElevated)
                        .border(2.dp, LimeAccent, CircleShape),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = callState.title.take(2).uppercase().ifEmpty { "WT" },
                        style = MaterialTheme.typography.displaySmall,
                        color = LimeAccent
                    )
                }
            }
        } else {
            LazyVerticalGrid(
                columns = GridCells.Fixed(if (participants.size <= 1) 1 else 2),
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .padding(vertical = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                items(participants, key = { it.identity }) { participant ->
                    ParticipantTile(
                        participant = participant,
                        callManager = callManager,
                        isSingle = participants.size <= 1
                    )
                }
            }
        }

        // Bottom Controls
        Surface(
            shape = RoundedCornerShape(28.dp),
            color = CharcoalPanel,
            border = BorderStroke(1.dp, PanelBorder),
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 14.dp),
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically
            ) {
                CallControlCircle(
                    icon = if (callState.isMicEnabled) Icons.Rounded.Mic else Icons.Rounded.MicOff,
                    contentDescription = stringResource(
                        if (callState.isMicEnabled) R.string.call_mute_mic_cd else R.string.call_unmute_mic_cd
                    ),
                    active = callState.isMicEnabled,
                    onClick = onToggleMic,
                    testTag = "call_mic_button"
                )
                CallControlCircle(
                    icon = if (callState.isCameraEnabled) Icons.Rounded.Videocam else Icons.Rounded.VideocamOff,
                    contentDescription = stringResource(
                        if (callState.isCameraEnabled) R.string.call_camera_off_cd else R.string.call_camera_on_cd
                    ),
                    active = callState.isCameraEnabled,
                    onClick = onToggleCamera,
                    testTag = "call_camera_button"
                )
                if (callState.isCameraEnabled) {
                    CallControlCircle(
                        icon = Icons.Rounded.Cameraswitch,
                        contentDescription = stringResource(R.string.call_flip_camera_cd),
                        active = false,
                        onClick = onSwitchCamera,
                        testTag = "call_flip_camera_button"
                    )
                }
                CallControlCircle(
                    icon = if (callState.isSpeakerOn) Icons.AutoMirrored.Rounded.VolumeUp else Icons.AutoMirrored.Rounded.VolumeOff,
                    contentDescription = stringResource(
                        if (callState.isSpeakerOn) R.string.call_speaker_off_cd else R.string.call_speaker_on_cd
                    ),
                    active = callState.isSpeakerOn,
                    onClick = onToggleSpeaker,
                    testTag = "call_speaker_button"
                )
                Surface(
                    onClick = onEndCall,
                    shape = CircleShape,
                    color = StatusInvalid,
                    modifier = Modifier
                        .size(56.dp)
                        .testTag("call_end_button")
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.Rounded.CallEnd,
                            contentDescription = stringResource(R.string.call_end_cd),
                            tint = Color.White,
                            modifier = Modifier.size(26.dp)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ParticipantTile(
    participant: CallParticipantUi,
    callManager: CallManager,
    isSingle: Boolean
) {
    val tileHeight = if (isSingle) 340.dp else 210.dp
    Surface(
        shape = RoundedCornerShape(20.dp),
        color = CharcoalPanel,
        border = BorderStroke(1.dp, if (participant.isLocal) LimeAccent.copy(alpha = 0.55f) else PanelBorder),
        modifier = Modifier
            .fillMaxWidth()
            .height(tileHeight)
    ) {
        Box(modifier = Modifier.fillMaxSize()) {
            val videoTrack = participant.videoTrack
            val room = callManager.currentRoom
            if (videoTrack != null && room != null) {
                var rendererRef by remember { mutableStateOf<SurfaceViewRenderer?>(null) }
                AndroidView(
                    factory = { ctx ->
                        SurfaceViewRenderer(ctx).also { view ->
                            room.initVideoRenderer(view)
                            view.setScalingType(RendererCommon.ScalingType.SCALE_ASPECT_FILL)
                            view.setMirror(participant.isLocal)
                            videoTrack.addRenderer(view)
                            rendererRef = view
                        }
                    },
                    update = { view ->
                        view.setMirror(participant.isLocal)
                    },
                    modifier = Modifier.fillMaxSize()
                )
                DisposableEffect(videoTrack, room) {
                    onDispose {
                        rendererRef?.let { view ->
                            runCatching { videoTrack.removeRenderer(view) }
                            runCatching { view.release() }
                        }
                        rendererRef = null
                    }
                }
            } else {
                Box(
                    modifier = Modifier.fillMaxSize(),
                    contentAlignment = Alignment.Center
                ) {
                    Box(
                        modifier = Modifier
                            .size(72.dp)
                            .clip(CircleShape)
                            .background(CharcoalElevated)
                            .border(2.dp, LimeAccent, CircleShape),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = participant.name.take(2).uppercase().ifEmpty { "WT" },
                            style = MaterialTheme.typography.headlineSmall,
                            color = LimeAccent
                        )
                    }
                }
            }

            Surface(
                shape = RoundedCornerShape(50),
                color = Color.Black.copy(alpha = 0.55f),
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .padding(10.dp)
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Text(
                        text = if (participant.isLocal) stringResource(R.string.label_you) else participant.name,
                        style = MaterialTheme.typography.labelSmall,
                        color = TextPrimary
                    )
                    if (participant.isMuted) {
                        Icon(
                            imageVector = Icons.Rounded.MicOff,
                            contentDescription = stringResource(R.string.call_muted),
                            tint = StatusInvalid,
                            modifier = Modifier.size(12.dp)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun CallControlCircle(
    icon: ImageVector,
    contentDescription: String,
    active: Boolean,
    onClick: () -> Unit,
    testTag: String
) {
    Surface(
        onClick = onClick,
        shape = CircleShape,
        color = if (active) LimeAccent else CharcoalElevated,
        border = BorderStroke(1.dp, if (active) LimeAccent else PanelBorder),
        modifier = Modifier
            .size(52.dp)
            .testTag(testTag)
    ) {
        Box(contentAlignment = Alignment.Center) {
            Icon(
                imageVector = icon,
                contentDescription = contentDescription,
                tint = if (active) OnLimeDark else TextPrimary,
                modifier = Modifier.size(22.dp)
            )
        }
    }
}
