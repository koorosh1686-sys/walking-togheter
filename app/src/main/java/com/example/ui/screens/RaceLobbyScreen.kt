package com.example.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.Chat
import androidx.compose.material.icons.automirrored.rounded.DirectionsRun
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.PersonAdd
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import com.example.R
import com.example.data.remote.FriendItemDto
import com.example.data.remote.RaceRoomResultsDto
import com.example.data.remote.RoomParticipantDto
import com.example.data.remote.ServerClock
import com.example.domain.logic.RaceStandings
import kotlinx.coroutines.delay
import com.example.ui.components.FitnessPanelCard
import com.example.ui.components.UserAvatar
import com.example.ui.theme.CharcoalElevated
import com.example.ui.theme.CharcoalPanel
import com.example.ui.theme.LimeAccent
import com.example.ui.theme.LimeAccentMuted
import com.example.ui.theme.OnLimeDark
import com.example.ui.theme.PanelBorder
import com.example.ui.theme.StatusInvalid
import com.example.ui.theme.StatusValid
import com.example.ui.theme.StatusWarning
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import com.example.ui.viewmodel.RacePortalUiState

@Composable
fun RaceLobbyScreen(
    roomId: String,
    currentUserId: String,
    uiState: RacePortalUiState,
    friends: List<FriendItemDto>,
    onBack: () -> Unit,
    onLoadRoom: (String) -> Unit,
    onLeaveSubscription: (String) -> Unit,
    onToggleReady: (String, Boolean) -> Unit,
    onStartEarly: (String) -> Unit,
    onLeaveRoom: (String) -> Unit,
    onCancelRoom: (String) -> Unit,
    onInviteFriends: (String, List<String>) -> Unit,
    onOpenProfile: (String) -> Unit,
    onOpenChat: (String) -> Unit = {},
    onEnterActiveRace: (String) -> Unit = {},
    onDoneToHome: () -> Unit = onBack,
    onBackToPortal: () -> Unit = onBack
) {
    val clipboard = LocalClipboardManager.current
    var showInviteDialog by remember { mutableStateOf(false) }

    BackHandler { onBack() }

    DisposableEffect(roomId) {
        onLoadRoom(roomId)
        onDispose { onLeaveSubscription(roomId) }
    }

    val room = uiState.activeRoom?.takeIf { it.id == roomId }
    val me = room?.participants?.firstOrNull { it.userId == currentUserId }
    val isCreator = room?.creator?.id == currentUserId
    val allParticipantsReady = room != null && room.participants.size >= 2 && room.participants.all { it.isReady }

    var liveCountdownSec by remember(room?.id, room?.countdownStartedAt, room?.startedAt, room?.status) {
        mutableIntStateOf(
            if (room?.status == "COUNTDOWN") {
                ServerClock.countdownRemainingSeconds(room.startedAt, room.countdownStartedAt, room.countdownSeconds)
            } else {
                0
            }
        )
    }
    LaunchedEffect(room?.id, room?.countdownStartedAt, room?.startedAt, room?.status) {
        if (room?.status == "COUNTDOWN") {
            ServerClock.syncFromIso(room.serverTime)
            while (true) {
                liveCountdownSec = ServerClock.countdownRemainingSeconds(
                    room.startedAt,
                    room.countdownStartedAt,
                    room.countdownSeconds
                )
                if (liveCountdownSec <= 0) break
                delay(200L)
            }
        }
    }

    Column(modifier = Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                IconButton(onClick = onBack, modifier = Modifier.testTag("lobby_back_button")) {
                    Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = stringResource(R.string.action_back), tint = TextPrimary)
                }
                Column {
                    Text(
                        text = room?.roomName ?: stringResource(R.string.lobby_title),
                        style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                        color = TextPrimary
                    )
                    if (room != null) {
                        val durLabel = if (room.raceType.equals("endurance", ignoreCase = true) || room.durationMinutes >= 1440) {
                            stringResource(R.string.portal_duration_24h_short)
                        } else {
                            "${room.durationMinutes} min"
                        }
                        Text(
                            text = "${room.status.replace('_', ' ')} · $durLabel · ${room.participantCount}/${room.capacity}",
                            style = MaterialTheme.typography.labelSmall,
                            color = LimeAccent
                        )
                    }
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (room != null) {
                    IconButton(
                        onClick = { onOpenChat(room.id) },
                        modifier = Modifier.testTag("lobby_chat_button")
                    ) {
                        Icon(
                            Icons.AutoMirrored.Rounded.Chat,
                            contentDescription = stringResource(R.string.lobby_open_chat),
                            tint = LimeAccent
                        )
                    }
                }
                if (room != null && (room.status == "WAITING_FOR_PLAYERS" || room.status == "FULL" || room.status == "READY")) {
                    IconButton(
                        onClick = { showInviteDialog = true },
                        modifier = Modifier.testTag("lobby_invite_friends_button")
                    ) {
                        Icon(Icons.Rounded.PersonAdd, contentDescription = stringResource(R.string.lobby_invite_friends), tint = LimeAccent)
                    }
                }
            }
        }

        uiState.errorMessage?.let { err ->
            Surface(
                color = StatusInvalid.copy(alpha = 0.14f),
                border = BorderStroke(1.dp, StatusInvalid.copy(alpha = 0.45f)),
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 4.dp)
            ) {
                Text(
                    text = err,
                    color = StatusInvalid,
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.padding(12.dp)
                )
            }
        }

        if (room == null) {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(color = LimeAccent)
            }
            return
        }

        LazyColumn(
            modifier = Modifier.weight(1f),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // Invite Code Card
            item {
                FitnessPanelCard {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column {
                            Text(stringResource(R.string.lobby_room_code), style = MaterialTheme.typography.labelSmall, color = TextMuted)
                            Text(
                                text = room.inviteCode,
                                style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.Bold),
                                color = LimeAccent
                            )
                        }
                        IconButton(
                            onClick = { clipboard.setText(AnnotatedString(room.inviteCode)) },
                            modifier = Modifier.testTag("lobby_copy_code_button")
                        ) {
                            Icon(Icons.Rounded.ContentCopy, contentDescription = stringResource(R.string.action_copy), tint = TextSecondary)
                        }
                    }
                }
            }

            // Persistent Portal Group Chat Card
            item {
                FitnessPanelCard(
                    onClick = { onOpenChat(room.id) },
                    borderColor = LimeAccent.copy(alpha = 0.4f),
                    modifier = Modifier.testTag("lobby_chat_card")
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            modifier = Modifier.weight(1f),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Icon(
                                Icons.AutoMirrored.Rounded.Chat,
                                contentDescription = null,
                                tint = LimeAccent
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = stringResource(R.string.lobby_open_chat),
                                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                                    color = TextPrimary,
                                    maxLines = 1,
                                    overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis
                                )
                                Text(
                                    text = stringResource(R.string.lobby_chat_subtitle),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = TextSecondary
                                )
                            }
                        }
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = stringResource(R.string.lobby_open_chat_action),
                            style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                            color = LimeAccent,
                            maxLines = 1,
                            softWrap = false
                        )
                    }
                }
            }

            if (room.status == "COUNTDOWN" || room.status == "IN_PROGRESS") {
                item {
                    Surface(
                        color = LimeAccentMuted,
                        border = BorderStroke(1.5.dp, LimeAccent),
                        shape = RoundedCornerShape(16.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Text(
                                text = if (room.status == "COUNTDOWN") {
                                    stringResource(R.string.lobby_countdown_banner, liveCountdownSec.coerceAtLeast(0))
                                } else {
                                    stringResource(R.string.lobby_in_progress_banner)
                                },
                                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                                color = LimeAccent
                            )
                            if (me != null) {
                                Button(
                                    onClick = { onEnterActiveRace(room.id) },
                                    colors = ButtonDefaults.buttonColors(containerColor = LimeAccent, contentColor = OnLimeDark),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(48.dp)
                                        .testTag("lobby_enter_race_button")
                                ) {
                                    Icon(Icons.AutoMirrored.Rounded.DirectionsRun, contentDescription = null)
                                    Spacer(Modifier.width(8.dp))
                                    Text(stringResource(R.string.lobby_enter_race))
                                }
                            }
                        }
                    }
                }
            }

            item {
                Text(
                    text = stringResource(R.string.lobby_participants_title, room.participantCount, room.capacity),
                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                    color = TextPrimary
                )
            }

            items(room.participants, key = { it.userId }) { p ->
                LobbyParticipantRow(
                    participant = p,
                    isSelf = p.userId == currentUserId,
                    isHost = p.userId == room.creator.id,
                    onClick = { onOpenProfile(p.userId) }
                )
            }

            // Results Section when completed
            val results = uiState.activeResults?.takeIf { it.roomId == roomId }
            if (room.status == "COMPLETED") {
                item {
                    if (results != null) {
                        RaceResultsSection(results = results, onOpenProfile = onOpenProfile)
                    } else {
                        val fallbackRanked = RaceStandings.rankParticipants(
                            participants = room.participants,
                            currentUserId = currentUserId,
                            selfServerAcceptedMeters = null
                        )
                        FitnessPanelCard(borderColor = LimeAccent.copy(alpha = 0.5f)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = stringResource(R.string.lobby_results_title),
                                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                                    color = LimeAccent
                                )
                                CircularProgressIndicator(
                                    color = LimeAccent,
                                    strokeWidth = 2.dp,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                            Spacer(Modifier.height(8.dp))
                            fallbackRanked.forEach { entry ->
                                val p = entry.participant
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(vertical = 4.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = "${if (p.disqualified) "DQ" else "#${entry.rank ?: "-"}"} ${p.displayName}",
                                        color = if (p.disqualified) StatusInvalid else TextPrimary,
                                        style = MaterialTheme.typography.bodyMedium
                                    )
                                    Text(
                                        text = "${"%.2f".format(entry.authoritativeMeters / 1000.0)} km · ${p.steps}",
                                        color = TextSecondary,
                                        style = MaterialTheme.typography.bodySmall
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        // Terminal Action Bar so completed/cancelled/expired races always have explicit exit controls
        if (room.status in listOf("COMPLETED", "CANCELLED", "EXPIRED")) {
            Surface(color = CharcoalPanel, border = BorderStroke(1.dp, PanelBorder)) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Button(
                        onClick = onDoneToHome,
                        colors = ButtonDefaults.buttonColors(containerColor = LimeAccent, contentColor = OnLimeDark),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(50.dp)
                            .testTag("lobby_done_home_button")
                    ) {
                        Text(stringResource(R.string.action_done), fontWeight = FontWeight.Bold)
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(
                            onClick = onBackToPortal,
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("lobby_back_to_portal_button")
                        ) {
                            Text(stringResource(R.string.portal_title), color = TextPrimary, maxLines = 1)
                        }
                        OutlinedButton(
                            onClick = { onOpenChat(room.id) },
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("lobby_results_chat_button")
                        ) {
                            Text(stringResource(R.string.lobby_open_chat), color = LimeAccent, maxLines = 1)
                        }
                    }
                }
            }
        }

        // Action Bar
        if (room.status in listOf("WAITING_FOR_PLAYERS", "FULL", "READY")) {
            Surface(color = CharcoalPanel, border = BorderStroke(1.dp, PanelBorder)) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    if (me != null) {
                        Button(
                            onClick = { onToggleReady(room.id, !me.isReady) },
                            colors = ButtonDefaults.buttonColors(
                                containerColor = if (me.isReady) CharcoalElevated else LimeAccent,
                                contentColor = if (me.isReady) LimeAccent else OnLimeDark
                            ),
                            border = if (me.isReady) BorderStroke(1.dp, LimeAccent) else null,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(50.dp)
                                .testTag("lobby_ready_button")
                        ) {
                            Text(if (me.isReady) stringResource(R.string.lobby_ready_cancel) else stringResource(R.string.lobby_ready_action))
                        }
                    }
                    if (isCreator && room.participants.size >= 2) {
                        Button(
                            onClick = { onStartEarly(room.id) },
                            enabled = allParticipantsReady && !uiState.isBusy,
                            colors = ButtonDefaults.buttonColors(
                                containerColor = LimeAccent,
                                contentColor = OnLimeDark,
                                disabledContainerColor = CharcoalElevated,
                                disabledContentColor = TextMuted
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(50.dp)
                                .testTag("lobby_start_now_button")
                        ) {
                            Icon(Icons.Rounded.PlayArrow, contentDescription = null)
                            Spacer(Modifier.width(6.dp))
                            Text(
                                text = stringResource(R.string.lobby_start_race),
                                fontWeight = FontWeight.Bold
                            )
                        }
                        if (!allParticipantsReady) {
                            Text(
                                text = stringResource(R.string.lobby_wait_all_ready),
                                style = MaterialTheme.typography.bodySmall,
                                color = TextSecondary
                            )
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(
                            onClick = { onLeaveRoom(room.id) },
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("lobby_leave_button")
                        ) {
                            Text(stringResource(R.string.lobby_leave), color = TextSecondary)
                        }
                        if (isCreator) {
                            OutlinedButton(
                                onClick = { onCancelRoom(room.id) },
                                border = BorderStroke(1.dp, StatusInvalid.copy(alpha = 0.6f)),
                                modifier = Modifier
                                    .weight(1f)
                                    .height(48.dp)
                                    .testTag("lobby_cancel_button")
                            ) {
                                Text(stringResource(R.string.action_cancel), color = StatusInvalid)
                            }
                        }
                    }
                }
            }
        }
    }

    if (showInviteDialog) {
        Dialog(onDismissRequest = { showInviteDialog = false }) {
            Surface(
                shape = RoundedCornerShape(20.dp),
                color = CharcoalPanel,
                border = BorderStroke(1.dp, PanelBorder)
            ) {
                Column(modifier = Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        stringResource(R.string.lobby_invite_friends),
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                        color = TextPrimary
                    )
                    if (friends.isEmpty()) {
                        Text(stringResource(R.string.friends_empty_all), color = TextSecondary, style = MaterialTheme.typography.bodySmall)
                    } else {
                        Column(
                            modifier = Modifier
                                .heightIn(max = 320.dp)
                                .verticalScroll(rememberScrollState()),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            friends.forEach { item ->
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(vertical = 4.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Row(
                                        modifier = Modifier.weight(1f),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                                    ) {
                                        UserAvatar(item.friend.displayName, size = 36.dp, isOnline = item.online)
                                        Text(
                                            text = item.friend.displayName,
                                            color = TextPrimary,
                                            style = MaterialTheme.typography.bodyMedium,
                                            maxLines = 1,
                                            overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis
                                        )
                                    }
                                    TextButton(onClick = { onInviteFriends(roomId, listOf(item.friend.id)) }) {
                                        Text(stringResource(R.string.action_invite), color = LimeAccent, maxLines = 1, softWrap = false)
                                    }
                                }
                            }
                        }
                    }
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                        TextButton(onClick = { showInviteDialog = false }) {
                            Text(stringResource(R.string.action_done), color = TextSecondary)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun LobbyParticipantRow(
    participant: RoomParticipantDto,
    isSelf: Boolean,
    isHost: Boolean,
    onClick: () -> Unit
) {
    FitnessPanelCard(onClick = onClick) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                UserAvatar(
                    displayName = participant.displayName,
                    size = 44.dp,
                    isOnline = participant.online && participant.isConnected
                )
                Column {
                    val label = buildString {
                        append(participant.displayName)
                        if (isSelf) append(" (You)")
                        if (isHost) append(" · Host")
                    }
                    Text(
                        text = label,
                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                        color = TextPrimary
                    )
                    Text(
                        text = buildString {
                            append("Lv.${participant.level}")
                            if (!participant.isConnected) append(" · Reconnecting...")
                            else if (participant.distanceMeters > 0) append(" · ${"%.2f".format(participant.distanceMeters / 1000.0)} km")
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = if (!participant.isConnected) StatusWarning else TextSecondary
                    )
                }
            }
            when {
                participant.disqualified -> {
                    Icon(Icons.Rounded.WarningAmber, contentDescription = "Disqualified", tint = StatusInvalid)
                }
                participant.isReady -> {
                    Icon(Icons.Rounded.CheckCircle, contentDescription = "Ready", tint = StatusValid)
                }
                else -> {
                    Text(stringResource(R.string.lobby_waiting), style = MaterialTheme.typography.labelSmall, color = TextMuted)
                }
            }
        }
    }
}

@Composable
private fun RaceResultsSection(
    results: RaceRoomResultsDto,
    onOpenProfile: (String) -> Unit
) {
    FitnessPanelCard(borderColor = LimeAccent.copy(alpha = 0.5f)) {
        Text(
            text = stringResource(R.string.lobby_results_title),
            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
            color = LimeAccent
        )
        Spacer(Modifier.height(10.dp))
        results.results.forEach { row ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { onOpenProfile(row.userId) }
                    .padding(vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = if (row.disqualified) "DQ" else "#${row.finalPosition ?: "-"}",
                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                        color = if (row.disqualified) StatusInvalid else LimeAccent,
                        modifier = Modifier.width(32.dp)
                    )
                    UserAvatar(row.displayName, size = 36.dp)
                    Column {
                        Text(row.displayName, color = TextPrimary, style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold))
                        Text(
                            text = if (row.disqualified) {
                                row.disqualificationReason ?: stringResource(R.string.result_disqualified)
                            } else {
                                "${"%.2f".format(row.distanceMeters / 1000.0)} km · ${row.steps} · ${row.riskLevel}"
                            },
                            color = if (row.disqualified) StatusInvalid else TextSecondary,
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                }
            }
        }
    }
}
