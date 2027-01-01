package com.example.ui.screens

import android.content.Intent
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Block
import androidx.compose.material.icons.rounded.ChatBubbleOutline
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Flag
import androidx.compose.material.icons.rounded.PersonAdd
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import com.example.R
import com.example.ui.components.FitnessPanelCard
import com.example.ui.components.UserAvatar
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
import com.example.ui.viewmodel.PublicProfileUiState

@Composable
fun PublicProfileScreen(
    targetUserId: String,
    uiState: PublicProfileUiState,
    onBack: () -> Unit,
    onLoadProfile: (String) -> Unit,
    onSendFriendRequest: (String) -> Unit,
    onAcceptFriendRequest: (requestId: String, targetUserId: String) -> Unit,
    onRemoveFriend: (String) -> Unit,
    onBlockUser: (String) -> Unit,
    onUnblockUser: (String) -> Unit,
    onMessageUser: (String) -> Unit,
    onInviteExistingRoom: (roomId: String, targetUserId: String) -> Unit,
    onCreateRoomAndInvite: (targetUserId: String, targetName: String, capacity: Int, durationMinutes: Int) -> Unit
) {
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    var showInviteDialog by remember { mutableStateOf(false) }

    LaunchedEffect(targetUserId) {
        onLoadProfile(targetUserId)
    }

    Column(modifier = Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onBack, modifier = Modifier.testTag("public_profile_back")) {
                Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = stringResource(R.string.action_back), tint = TextPrimary)
            }
            Text(
                text = stringResource(R.string.public_profile_title),
                style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                color = TextPrimary
            )
        }

        val profile = uiState.profile?.takeIf { it.id == targetUserId }
        if (uiState.isLoading && profile == null) {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(color = LimeAccent)
            }
            return
        }
        if (profile == null) {
            Box(modifier = Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
                Text(uiState.errorMessage ?: stringResource(R.string.public_profile_not_found), color = TextSecondary)
            }
            return
        }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            FitnessPanelCard {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    UserAvatar(
                        displayName = profile.displayName,
                        size = 96.dp,
                        isOnline = profile.online
                    )
                    Text(
                        text = profile.displayName,
                        style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.Bold),
                        color = TextPrimary
                    )
                    profile.username?.let {
                        Text(text = "@$it", style = MaterialTheme.typography.bodyMedium, color = LimeAccent)
                    }
                    Text(
                        text = if (profile.online) stringResource(R.string.status_online) else stringResource(R.string.status_offline),
                        style = MaterialTheme.typography.labelSmall,
                        color = if (profile.online) StatusValid else TextMuted
                    )
                    profile.bio?.takeIf { it.isNotBlank() }?.let {
                        Text(text = it, style = MaterialTheme.typography.bodyMedium, color = TextSecondary)
                    }
                    profile.friendCode?.takeIf { it.isNotBlank() }?.let { code ->
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(text = code, style = MaterialTheme.typography.labelLarge, color = TextPrimary)
                            IconButton(onClick = { clipboard.setText(AnnotatedString(code)) }) {
                                Icon(Icons.Rounded.ContentCopy, contentDescription = stringResource(R.string.action_copy), tint = TextSecondary, modifier = Modifier.size(18.dp))
                            }
                            IconButton(onClick = {
                                val sendIntent = Intent(Intent.ACTION_SEND).apply {
                                    putExtra(Intent.EXTRA_TEXT, code)
                                    type = "text/plain"
                                }
                                context.startActivity(Intent.createChooser(sendIntent, null))
                            }) {
                                Icon(Icons.Rounded.Share, contentDescription = stringResource(R.string.action_share), tint = TextSecondary, modifier = Modifier.size(18.dp))
                            }
                        }
                    }
                }
            }

            // Stats Card
            FitnessPanelCard {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                    ProfileStatMini(label = stringResource(R.string.stat_level), value = "${profile.level}")
                    ProfileStatMini(label = stringResource(R.string.stat_distance), value = "${"%.1f".format(profile.totalDistanceMeters / 1000.0)} km")
                    ProfileStatMini(label = stringResource(R.string.stat_wins), value = "${profile.totalWins}")
                    ProfileStatMini(label = stringResource(R.string.stat_races), value = "${profile.racesCompleted}")
                }
            }

            uiState.infoMessage?.let {
                Text(it, color = StatusValid, style = MaterialTheme.typography.bodySmall)
            }
            uiState.errorMessage?.let {
                Text(it, color = StatusInvalid, style = MaterialTheme.typography.bodySmall)
            }

            // Contextual Relationship Actions
            if (profile.relationshipStatus != "SELF") {
                if (profile.relationshipStatus == "BLOCKED_BY_ME") {
                    OutlinedButton(
                        onClick = { onUnblockUser(profile.id) },
                        modifier = Modifier.fillMaxWidth().height(50.dp)
                    ) {
                        Text(stringResource(R.string.friends_unblock), color = LimeAccent)
                    }
                } else if (profile.relationshipStatus != "BLOCKED_ME") {
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                        Button(
                            onClick = { onMessageUser(profile.id) },
                            colors = ButtonDefaults.buttonColors(containerColor = LimeAccent, contentColor = OnLimeDark),
                            modifier = Modifier.weight(1f).heightIn(min = 50.dp).testTag("public_profile_message")
                        ) {
                            Icon(Icons.Rounded.ChatBubbleOutline, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(
                                text = stringResource(R.string.friends_message),
                                maxLines = 1,
                                overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis
                            )
                        }
                        OutlinedButton(
                            onClick = { showInviteDialog = true },
                            border = BorderStroke(1.dp, LimeAccent),
                            modifier = Modifier.weight(1f).heightIn(min = 50.dp).testTag("public_profile_invite_race")
                        ) {
                            Icon(Icons.Rounded.Flag, contentDescription = null, tint = LimeAccent, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(
                                text = stringResource(R.string.public_profile_invite_race),
                                color = LimeAccent,
                                maxLines = 1,
                                overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis
                            )
                        }
                    }

                    when (profile.relationshipStatus) {
                        "NONE" -> Button(
                            onClick = { onSendFriendRequest(profile.id) },
                            enabled = !uiState.isBusy,
                            modifier = Modifier.fillMaxWidth().height(48.dp).testTag("public_profile_add_friend")
                        ) {
                            Icon(Icons.Rounded.PersonAdd, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(stringResource(R.string.friends_add_action))
                        }
                        "OUTGOING_PENDING" -> OutlinedButton(
                            onClick = {},
                            enabled = false,
                            modifier = Modifier.fillMaxWidth().height(48.dp)
                        ) { Text(stringResource(R.string.friends_status_sent), color = TextMuted) }
                        "INCOMING_PENDING" -> Button(
                            onClick = { profile.pendingRequestId?.let { onAcceptFriendRequest(it, profile.id) } },
                            colors = ButtonDefaults.buttonColors(containerColor = LimeAccent, contentColor = OnLimeDark),
                            modifier = Modifier.fillMaxWidth().height(48.dp)
                        ) { Text(stringResource(R.string.friends_accept_request)) }
                        "FRIEND" -> OutlinedButton(
                            onClick = { onRemoveFriend(profile.id) },
                            modifier = Modifier.fillMaxWidth().height(48.dp)
                        ) { Text(stringResource(R.string.friends_remove_friend), color = TextSecondary) }
                    }

                    TextButton(
                        onClick = { onBlockUser(profile.id) },
                        modifier = Modifier.align(Alignment.CenterHorizontally)
                    ) {
                        Icon(Icons.Rounded.Block, contentDescription = null, tint = StatusInvalid, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(stringResource(R.string.friends_block_user), color = StatusInvalid)
                    }
                }
            }
        }
    }

    if (showInviteDialog && uiState.profile != null) {
        val target = uiState.profile
        var capacity by remember { mutableIntStateOf(2) }
        var duration by remember { mutableIntStateOf(15) }
        Dialog(onDismissRequest = { showInviteDialog = false }) {
            Surface(
                shape = RoundedCornerShape(20.dp),
                color = CharcoalPanel,
                border = BorderStroke(1.dp, PanelBorder)
            ) {
                Column(modifier = Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(stringResource(R.string.public_profile_invite_race), style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold), color = TextPrimary)
                    if (uiState.myOpenRooms.isNotEmpty()) {
                        Text(stringResource(R.string.invite_existing_room), color = TextSecondary, style = MaterialTheme.typography.labelMedium)
                        uiState.myOpenRooms.forEach { r ->
                            OutlinedButton(
                                onClick = {
                                    showInviteDialog = false
                                    onInviteExistingRoom(r.id, target.id)
                                },
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text("${r.roomName} (${r.participantCount}/${r.capacity})", color = LimeAccent)
                            }
                        }
                    }
                    Text(stringResource(R.string.invite_create_new_room), color = TextSecondary, style = MaterialTheme.typography.labelMedium)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf(2, 3, 4).forEach { cap ->
                            FilterChip(
                                selected = capacity == cap,
                                onClick = { capacity = cap },
                                label = { Text("${cap}P") },
                                colors = FilterChipDefaults.filterChipColors(selectedContainerColor = LimeAccentMuted, selectedLabelColor = LimeAccent)
                            )
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf(5, 15, 30).forEach { mins ->
                            FilterChip(
                                selected = duration == mins,
                                onClick = { duration = mins },
                                label = { Text("${mins}m") },
                                colors = FilterChipDefaults.filterChipColors(selectedContainerColor = LimeAccentMuted, selectedLabelColor = LimeAccent)
                            )
                        }
                    }
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                        TextButton(onClick = { showInviteDialog = false }) { Text(stringResource(R.string.action_cancel), color = TextSecondary) }
                        Button(
                            onClick = {
                                showInviteDialog = false
                                onCreateRoomAndInvite(target.id, target.displayName, capacity, duration)
                            },
                            colors = ButtonDefaults.buttonColors(containerColor = LimeAccent, contentColor = OnLimeDark)
                        ) { Text(stringResource(R.string.action_invite)) }
                    }
                }
            }
        }
    }
}

@Composable
private fun ProfileStatMini(label: String, value: String) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(value, style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold), color = TextPrimary)
        Text(label, style = MaterialTheme.typography.labelSmall, color = TextMuted)
    }
}
