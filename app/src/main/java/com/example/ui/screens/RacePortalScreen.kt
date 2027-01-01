package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Groups
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import com.example.R
import com.example.data.remote.RaceInvitationDto
import com.example.data.remote.RaceRoomDto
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
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import com.example.ui.viewmodel.RacePortalUiState

@Composable
fun RacePortalScreen(
    uiState: RacePortalUiState,
    currentUserId: String,
    onBack: () -> Unit,
    onStartWatching: () -> Unit,
    onStopWatching: () -> Unit,
    onRefresh: () -> Unit,
    onCreateRoom: (name: String, raceType: String, durationMinutes: Int, capacity: Int, visibility: String) -> Unit,
    onJoinRoom: (String) -> Unit,
    onJoinByCode: (String) -> Unit,
    onOpenRoom: (String) -> Unit,
    onOpenProfile: (String) -> Unit,
    onAcceptInvitation: (String) -> Unit,
    onDeclineInvitation: (String) -> Unit
) {
    var showCreateDialog by remember { mutableStateOf(false) }
    var inviteCodeInput by remember { mutableStateOf("") }

    DisposableEffect(Unit) {
        onStartWatching()
        onDispose { onStopWatching() }
    }

    Column(modifier = Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                modifier = Modifier.weight(1f),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = onBack, modifier = Modifier.testTag("portal_back_button")) {
                    Icon(
                        Icons.AutoMirrored.Rounded.ArrowBack,
                        contentDescription = stringResource(R.string.action_back),
                        tint = TextPrimary
                    )
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = stringResource(R.string.portal_title),
                        style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.Bold),
                        color = TextPrimary,
                        maxLines = 1,
                        overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis
                    )
                    Text(
                        text = stringResource(R.string.portal_subtitle),
                        style = MaterialTheme.typography.bodySmall,
                        color = TextSecondary,
                        maxLines = 1,
                        overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis
                    )
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onRefresh, modifier = Modifier.testTag("portal_refresh_button")) {
                    Icon(Icons.Rounded.Refresh, contentDescription = stringResource(R.string.action_refresh), tint = TextSecondary)
                }
                Button(
                    onClick = { showCreateDialog = true },
                    shape = RoundedCornerShape(12.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = LimeAccent, contentColor = OnLimeDark),
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("portal_create_room_button")
                ) {
                    Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(4.dp))
                    Text(
                        text = stringResource(R.string.portal_new_room),
                        maxLines = 1,
                        softWrap = false
                    )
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

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // Join by Invite Code card
            item {
                FitnessPanelCard {
                    Text(
                        text = stringResource(R.string.portal_join_by_code),
                        style = MaterialTheme.typography.labelMedium,
                        color = LimeAccent
                    )
                    Spacer(Modifier.height(8.dp))
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedTextField(
                            value = inviteCodeInput,
                            onValueChange = { inviteCodeInput = it.uppercase().take(12) },
                            placeholder = { Text("RM-XXXXXX", color = TextMuted) },
                            singleLine = true,
                            modifier = Modifier
                                .weight(1f)
                                .testTag("portal_code_input")
                        )
                        Button(
                            onClick = {
                                if (inviteCodeInput.length >= 4) {
                                    onJoinByCode(inviteCodeInput)
                                    inviteCodeInput = ""
                                }
                            },
                            enabled = !uiState.isBusy && inviteCodeInput.length >= 4,
                            colors = ButtonDefaults.buttonColors(containerColor = LimeAccent, contentColor = OnLimeDark),
                            modifier = Modifier
                                .height(52.dp)
                                .testTag("portal_join_code_button")
                        ) {
                            Text(stringResource(R.string.portal_join))
                        }
                    }
                }
            }

            // Pending Invitations
            if (uiState.pendingInvitations.isNotEmpty()) {
                item {
                    Text(
                        text = stringResource(R.string.portal_invitations_title),
                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                        color = LimeAccent,
                        modifier = Modifier.padding(top = 4.dp)
                    )
                }
                items(uiState.pendingInvitations, key = { "inv_${it.id}" }) { invite ->
                    RaceInvitationCard(
                        invite = invite,
                        onOpenInviter = { onOpenProfile(invite.inviter.id) },
                        onAccept = { onAcceptInvitation(invite.id) },
                        onDecline = { onDeclineInvitation(invite.id) }
                    )
                }
            }

            item {
                Text(
                    text = stringResource(R.string.portal_open_rooms_title),
                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                    color = TextPrimary,
                    modifier = Modifier.padding(top = 4.dp)
                )
            }

            if (uiState.isLoading && uiState.rooms.isEmpty()) {
                item {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 36.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        CircularProgressIndicator(color = LimeAccent)
                    }
                }
            } else if (uiState.rooms.isEmpty()) {
                item {
                    FitnessPanelCard {
                        Column(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(
                                Icons.Rounded.Groups,
                                contentDescription = null,
                                tint = TextMuted,
                                modifier = Modifier.size(36.dp)
                            )
                            Text(
                                text = stringResource(R.string.portal_empty_rooms),
                                style = MaterialTheme.typography.bodyMedium,
                                color = TextSecondary
                            )
                        }
                    }
                }
            } else {
                items(uiState.rooms, key = { it.id }) { room ->
                    RaceRoomCard(
                        room = room,
                        isAlreadyMember = room.participants.any { it.userId == currentUserId },
                        onOpenCreator = { onOpenProfile(room.creator.id) },
                        onPrimaryAction = {
                            if (room.participants.any { it.userId == currentUserId }) {
                                onOpenRoom(room.id)
                            } else {
                                onJoinRoom(room.id)
                            }
                        }
                    )
                }
            }
        }
    }

    if (showCreateDialog) {
        CreateRaceRoomDialog(
            onDismiss = { showCreateDialog = false },
            onConfirm = { name, type, duration, capacity, visibility ->
                showCreateDialog = false
                onCreateRoom(name, type, duration, capacity, visibility)
            }
        )
    }
}

@Composable
private fun RaceInvitationCard(
    invite: RaceInvitationDto,
    onOpenInviter: () -> Unit,
    onAccept: () -> Unit,
    onDecline: () -> Unit
) {
    FitnessPanelCard(borderColor = LimeAccent.copy(alpha = 0.55f)) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier
                .fillMaxWidth()
                .clickable(onClick = onOpenInviter)
        ) {
            UserAvatar(
                displayName = invite.inviter.displayName,
                size = 44.dp
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = invite.roomName,
                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                    color = TextPrimary
                )
                Text(
                    text = stringResource(R.string.portal_invited_by, invite.inviter.displayName, invite.participantCount, invite.capacity),
                    style = MaterialTheme.typography.bodySmall,
                    color = TextSecondary
                )
            }
        }
        Spacer(Modifier.height(10.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(
                onClick = onDecline,
                modifier = Modifier
                    .weight(1f)
                    .height(48.dp)
            ) {
                Text(stringResource(R.string.action_decline), color = TextSecondary)
            }
            Button(
                onClick = onAccept,
                colors = ButtonDefaults.buttonColors(containerColor = LimeAccent, contentColor = OnLimeDark),
                modifier = Modifier
                    .weight(1f)
                    .height(48.dp)
            ) {
                Text(stringResource(R.string.action_accept))
            }
        }
    }
}

@Composable
private fun RaceRoomCard(
    room: RaceRoomDto,
    isAlreadyMember: Boolean,
    onOpenCreator: () -> Unit,
    onPrimaryAction: () -> Unit
) {
    val isFull = room.participantCount >= room.capacity && !isAlreadyMember
    val statusColor = when (room.status) {
        "IN_PROGRESS" -> StatusValid
        "COUNTDOWN", "READY" -> LimeAccent
        "FULL" -> TextSecondary
        else -> LimeAccent
    }
    FitnessPanelCard {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier
                    .weight(1f)
                    .clickable(onClick = onOpenCreator)
            ) {
                UserAvatar(
                    displayName = room.creator.displayName,
                    size = 42.dp,
                    isOnline = room.creator.online
                )
                Column {
                    Text(
                        text = room.roomName,
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                        color = TextPrimary
                    )
                    Text(
                        text = room.creator.displayName,
                        style = MaterialTheme.typography.bodySmall,
                        color = TextSecondary
                    )
                }
            }
            Surface(
                shape = RoundedCornerShape(50),
                color = CharcoalElevated,
                border = BorderStroke(1.dp, statusColor.copy(alpha = 0.5f))
            ) {
                Text(
                    text = "${room.participantCount}/${room.capacity}",
                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                    color = statusColor,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                )
            }
        }
        Spacer(Modifier.height(10.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                modifier = Modifier.weight(1f),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(Icons.Rounded.Schedule, contentDescription = null, tint = TextMuted, modifier = Modifier.size(16.dp))
                val isEndurance = room.raceType.equals("endurance", ignoreCase = true) || room.durationMinutes >= 1440
                val durationLabel = if (isEndurance) {
                    stringResource(R.string.portal_duration_24h_short)
                } else {
                    "${room.durationMinutes} min"
                }
                val visLabel = when (room.visibility) {
                    "FRIENDS_ONLY" -> stringResource(R.string.portal_visibility_friends)
                    "PRIVATE" -> stringResource(R.string.portal_visibility_private)
                    else -> stringResource(R.string.portal_visibility_public)
                }
                Text(
                    text = "$durationLabel · $visLabel",
                    style = MaterialTheme.typography.bodySmall,
                    color = TextSecondary,
                    maxLines = 1,
                    overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis
                )
            }
            Spacer(Modifier.width(8.dp))
            Button(
                onClick = onPrimaryAction,
                enabled = !isFull,
                colors = ButtonDefaults.buttonColors(
                    containerColor = if (isAlreadyMember) CharcoalElevated else LimeAccent,
                    contentColor = if (isAlreadyMember) LimeAccent else OnLimeDark
                ),
                border = if (isAlreadyMember) BorderStroke(1.dp, LimeAccent) else null,
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .testTag("join_room_button_${room.id}")
            ) {
                Text(
                    text = when {
                        isAlreadyMember -> stringResource(R.string.portal_enter_lobby)
                        isFull -> stringResource(R.string.portal_room_full)
                        else -> stringResource(R.string.portal_join)
                    },
                    maxLines = 1,
                    softWrap = false
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CreateRaceRoomDialog(
    onDismiss: () -> Unit,
    onConfirm: (name: String, raceType: String, durationMinutes: Int, capacity: Int, visibility: String) -> Unit
) {
    var roomName by remember { mutableStateOf("") }
    var raceType by remember { mutableStateOf("sprint") }
    var capacity by remember { mutableIntStateOf(2) }
    var durationMinutes by remember { mutableIntStateOf(15) }
    var visibility by remember { mutableStateOf("PUBLIC") }

    val isEndurance = raceType == "endurance"

    Dialog(onDismissRequest = onDismiss) {
        Surface(
            shape = RoundedCornerShape(22.dp),
            color = CharcoalPanel,
            border = BorderStroke(1.dp, PanelBorder)
        ) {
            Column(
                modifier = Modifier
                    .verticalScroll(rememberScrollState())
                    .padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text(
                    text = stringResource(R.string.portal_create_dialog_title),
                    style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                    color = TextPrimary
                )
                OutlinedTextField(
                    value = roomName,
                    onValueChange = { roomName = it.take(60) },
                    label = { Text(stringResource(R.string.portal_room_name_label)) },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("create_room_name_input")
                )
                Text(stringResource(R.string.portal_race_type_label), style = MaterialTheme.typography.labelMedium, color = TextSecondary)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(
                        selected = !isEndurance,
                        onClick = {
                            raceType = "sprint"
                            if (durationMinutes !in 5..60) durationMinutes = 15
                        },
                        label = { Text(stringResource(R.string.portal_type_sprint)) },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = LimeAccentMuted,
                            selectedLabelColor = LimeAccent
                        ),
                        modifier = Modifier.testTag("race_type_chip_sprint")
                    )
                    FilterChip(
                        selected = isEndurance,
                        onClick = {
                            raceType = "endurance"
                            durationMinutes = 1440
                        },
                        label = { Text(stringResource(R.string.portal_type_endurance)) },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = LimeAccentMuted,
                            selectedLabelColor = LimeAccent
                        ),
                        modifier = Modifier.testTag("race_type_chip_endurance")
                    )
                }
                Text(stringResource(R.string.portal_players_label), style = MaterialTheme.typography.labelMedium, color = TextSecondary)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(2, 3, 4).forEach { count ->
                        FilterChip(
                            selected = capacity == count,
                            onClick = { capacity = count },
                            label = { Text("$count") },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = LimeAccentMuted,
                                selectedLabelColor = LimeAccent
                            ),
                            modifier = Modifier.testTag("capacity_chip_$count")
                        )
                    }
                }
                Text(stringResource(R.string.portal_duration_label), style = MaterialTheme.typography.labelMedium, color = TextSecondary)
                if (isEndurance) {
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = LimeAccentMuted.copy(alpha = 0.35f),
                        border = BorderStroke(1.dp, LimeAccent.copy(alpha = 0.55f)),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("endurance_duration_banner")
                    ) {
                        Text(
                            text = stringResource(R.string.portal_endurance_fixed_duration),
                            style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.SemiBold),
                            color = LimeAccent,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp)
                        )
                    }
                } else {
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            listOf(5, 10, 15).forEach { mins ->
                                FilterChip(
                                    selected = durationMinutes == mins,
                                    onClick = { durationMinutes = mins },
                                    label = { Text("${mins}m") },
                                    colors = FilterChipDefaults.filterChipColors(
                                        selectedContainerColor = LimeAccentMuted,
                                        selectedLabelColor = LimeAccent
                                    ),
                                    modifier = Modifier.testTag("duration_chip_$mins")
                                )
                            }
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            listOf(30, 45, 60).forEach { mins ->
                                FilterChip(
                                    selected = durationMinutes == mins,
                                    onClick = { durationMinutes = mins },
                                    label = { Text("${mins}m") },
                                    colors = FilterChipDefaults.filterChipColors(
                                        selectedContainerColor = LimeAccentMuted,
                                        selectedLabelColor = LimeAccent
                                    ),
                                    modifier = Modifier.testTag("duration_chip_$mins")
                                )
                            }
                        }
                    }
                }
                Text(stringResource(R.string.portal_visibility_label), style = MaterialTheme.typography.labelMedium, color = TextSecondary)
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    listOf(
                        "PUBLIC" to stringResource(R.string.portal_visibility_public),
                        "FRIENDS_ONLY" to stringResource(R.string.portal_visibility_friends),
                        "PRIVATE" to stringResource(R.string.portal_visibility_private)
                    ).forEach { (key, label) ->
                        FilterChip(
                            selected = visibility == key,
                            onClick = { visibility = key },
                            label = { Text(label, maxLines = 1, softWrap = false) },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = LimeAccentMuted,
                                selectedLabelColor = LimeAccent
                            ),
                            modifier = Modifier.testTag("visibility_chip_${key.lowercase()}")
                        )
                    }
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End
                ) {
                    TextButton(onClick = onDismiss) {
                        Text(stringResource(R.string.action_cancel), color = TextSecondary)
                    }
                    Spacer(Modifier.width(8.dp))
                    Button(
                        onClick = {
                            val defaultName = if (isEndurance) {
                                "$capacity-Player 24h Endurance"
                            } else {
                                "$capacity-Player Race"
                            }
                            onConfirm(
                                roomName.ifBlank { defaultName },
                                raceType,
                                if (isEndurance) 1440 else durationMinutes.coerceIn(5, 60),
                                capacity,
                                visibility
                            )
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = LimeAccent, contentColor = OnLimeDark),
                        modifier = Modifier.testTag("create_room_confirm_button")
                    ) {
                        Text(stringResource(R.string.portal_create_action))
                    }
                }
            }
        }
    }
}
