package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ChatBubbleOutline
import androidx.compose.material.icons.rounded.PersonAdd
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.remote.FriendItemDto
import com.example.ui.components.FitnessPanelCard
import com.example.ui.components.UserAvatar
import com.example.ui.theme.LimeAccent
import com.example.ui.theme.LimeAccentMuted
import com.example.ui.theme.OnLimeDark
import com.example.ui.theme.StatusInvalid
import com.example.ui.theme.StatusValid
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import com.example.ui.viewmodel.FriendsUiState

private enum class FriendsTab { ALL, ONLINE, OFFLINE, REQUESTS, ADD }

@Composable
fun FriendsScreen(
    uiState: FriendsUiState,
    isSignedIn: Boolean,
    onRefresh: () -> Unit,
    onSearch: (String) -> Unit,
    onSendRequest: (userId: String?, friendCode: String?, username: String?) -> Unit,
    onAcceptRequest: (String) -> Unit,
    onRejectRequest: (String) -> Unit,
    onCancelOutgoing: (String) -> Unit,
    onRemoveFriend: (String) -> Unit,
    onUnblock: (String) -> Unit,
    onAcceptRaceInvite: (String) -> Unit,
    onDeclineRaceInvite: (String) -> Unit,
    onMessageUser: (String) -> Unit,
    onOpenProfile: (String) -> Unit,
    onNavigateToSignIn: () -> Unit
) {
    var selectedTab by remember { mutableStateOf(FriendsTab.ALL) }
    var searchQuery by remember { mutableStateOf("") }

    LaunchedEffect(isSignedIn) {
        if (isSignedIn) onRefresh()
    }

    Column(modifier = Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column {
                Text(
                    text = stringResource(R.string.friends_title),
                    style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.Bold),
                    color = TextPrimary
                )
                Text(
                    text = stringResource(R.string.friends_subtitle),
                    style = MaterialTheme.typography.bodySmall,
                    color = TextSecondary
                )
            }
            if (isSignedIn) {
                IconButton(onClick = onRefresh, modifier = Modifier.testTag("friends_refresh_button")) {
                    Icon(Icons.Rounded.Refresh, contentDescription = stringResource(R.string.action_refresh), tint = TextSecondary)
                }
            }
        }

        if (!isSignedIn) {
            Box(modifier = Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
                FitnessPanelCard {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(stringResource(R.string.friends_sign_in_prompt), color = TextPrimary, style = MaterialTheme.typography.bodyMedium)
                        Button(
                            onClick = onNavigateToSignIn,
                            colors = ButtonDefaults.buttonColors(containerColor = LimeAccent, contentColor = OnLimeDark),
                            modifier = Modifier.testTag("friends_signin_button")
                        ) {
                            Text(stringResource(R.string.auth_sign_in))
                        }
                    }
                }
            }
            return
        }

        // Filter tabs
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            val reqCount = uiState.incomingRequests.size + uiState.outgoingRequests.size + uiState.raceInvitations.size
            listOf(
                FriendsTab.ALL to stringResource(R.string.friends_tab_all),
                FriendsTab.ONLINE to stringResource(R.string.friends_tab_online),
                FriendsTab.OFFLINE to stringResource(R.string.friends_tab_offline),
                FriendsTab.REQUESTS to if (reqCount > 0) "${stringResource(R.string.friends_tab_requests)} ($reqCount)" else stringResource(R.string.friends_tab_requests),
                FriendsTab.ADD to stringResource(R.string.friends_tab_add)
            ).forEach { (tab, label) ->
                FilterChip(
                    selected = selectedTab == tab,
                    onClick = { selectedTab = tab },
                    label = { Text(label, maxLines = 1, style = MaterialTheme.typography.labelSmall) },
                    colors = FilterChipDefaults.filterChipColors(
                        selectedContainerColor = LimeAccentMuted,
                        selectedLabelColor = LimeAccent
                    ),
                    modifier = Modifier.testTag("friends_tab_${tab.name.lowercase()}")
                )
            }
        }

        uiState.errorMessage?.let { err ->
            Text(err, color = StatusInvalid, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp))
        }
        uiState.infoMessage?.let { info ->
            Text(info, color = StatusValid, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp))
        }

        when (selectedTab) {
            FriendsTab.ALL, FriendsTab.ONLINE, FriendsTab.OFFLINE -> {
                val filtered = when (selectedTab) {
                    FriendsTab.ONLINE -> uiState.friends.filter { it.online }
                    FriendsTab.OFFLINE -> uiState.friends.filter { !it.online }
                    else -> uiState.friends
                }
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    if (uiState.isLoading && filtered.isEmpty()) {
                        item {
                            Box(modifier = Modifier.fillMaxWidth().padding(32.dp), contentAlignment = Alignment.Center) {
                                CircularProgressIndicator(color = LimeAccent)
                            }
                        }
                    } else if (filtered.isEmpty()) {
                        item {
                            FitnessPanelCard {
                                Text(
                                    text = stringResource(R.string.friends_empty_all),
                                    color = TextSecondary,
                                    style = MaterialTheme.typography.bodyMedium
                                )
                            }
                        }
                    } else {
                        items(filtered, key = { it.friendshipId }) { item ->
                            FriendRowCard(
                                item = item,
                                onOpenProfile = { onOpenProfile(item.friend.id) },
                                onMessage = { onMessageUser(item.friend.id) },
                                onRemove = { onRemoveFriend(item.friend.id) }
                            )
                        }
                    }
                }
            }

            FriendsTab.REQUESTS -> {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    if (uiState.raceInvitations.isNotEmpty()) {
                        item { Text(stringResource(R.string.portal_invitations_title), color = LimeAccent, style = MaterialTheme.typography.labelMedium) }
                        items(uiState.raceInvitations, key = { "rinv_${it.id}" }) { inv ->
                            FitnessPanelCard(borderColor = LimeAccent.copy(alpha = 0.5f)) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(inv.roomName, color = TextPrimary, style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold))
                                        Text(inv.inviter.displayName, color = TextSecondary, style = MaterialTheme.typography.bodySmall)
                                    }
                                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                        TextButton(onClick = { onDeclineRaceInvite(inv.id) }) { Text(stringResource(R.string.action_decline), color = TextSecondary) }
                                        Button(
                                            onClick = { onAcceptRaceInvite(inv.id) },
                                            colors = ButtonDefaults.buttonColors(containerColor = LimeAccent, contentColor = OnLimeDark)
                                        ) { Text(stringResource(R.string.action_accept)) }
                                    }
                                }
                            }
                        }
                    }

                    if (uiState.incomingRequests.isNotEmpty()) {
                        item { Text(stringResource(R.string.friends_incoming_title), color = TextPrimary, style = MaterialTheme.typography.labelMedium) }
                        items(uiState.incomingRequests, key = { "in_${it.id}" }) { req ->
                            FitnessPanelCard {
                                Row(
                                    modifier = Modifier.fillMaxWidth().clickable { onOpenProfile(req.from.id) },
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.weight(1f)) {
                                        UserAvatar(req.from.displayName, size = 40.dp)
                                        Column {
                                            Text(req.from.displayName, color = TextPrimary, fontWeight = FontWeight.SemiBold)
                                            req.from.username?.let { Text("@$it", color = TextMuted, style = MaterialTheme.typography.bodySmall) }
                                        }
                                    }
                                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                        TextButton(onClick = { onRejectRequest(req.id) }) { Text(stringResource(R.string.action_decline), color = TextSecondary) }
                                        Button(
                                            onClick = { onAcceptRequest(req.id) },
                                            colors = ButtonDefaults.buttonColors(containerColor = LimeAccent, contentColor = OnLimeDark)
                                        ) { Text(stringResource(R.string.action_accept)) }
                                    }
                                }
                            }
                        }
                    }

                    if (uiState.outgoingRequests.isNotEmpty()) {
                        item { Text(stringResource(R.string.friends_outgoing_title), color = TextPrimary, style = MaterialTheme.typography.labelMedium) }
                        items(uiState.outgoingRequests, key = { "out_${it.id}" }) { req ->
                            FitnessPanelCard {
                                Row(
                                    modifier = Modifier.fillMaxWidth().clickable { onOpenProfile(req.to.id) },
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Row(
                                        modifier = Modifier.weight(1f),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                                    ) {
                                        UserAvatar(req.to.displayName, size = 40.dp)
                                        Text(
                                            text = req.to.displayName,
                                            color = TextPrimary,
                                            fontWeight = FontWeight.SemiBold,
                                            maxLines = 1,
                                            overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis
                                        )
                                    }
                                    OutlinedButton(onClick = { onCancelOutgoing(req.id) }) {
                                        Text(stringResource(R.string.action_cancel), color = TextSecondary, maxLines = 1, softWrap = false)
                                    }
                                }
                            }
                        }
                    }

                    if (uiState.blockedUsers.isNotEmpty()) {
                        item { Text(stringResource(R.string.friends_blocked_title), color = TextMuted, style = MaterialTheme.typography.labelMedium) }
                        items(uiState.blockedUsers, key = { "blk_${it.id}" }) { b ->
                            FitnessPanelCard {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(b.user.displayName, color = TextSecondary)
                                    TextButton(onClick = { onUnblock(b.user.id) }) {
                                        Text(stringResource(R.string.friends_unblock), color = LimeAccent)
                                    }
                                }
                            }
                        }
                    }

                    if (uiState.incomingRequests.isEmpty() && uiState.outgoingRequests.isEmpty() && uiState.raceInvitations.isEmpty() && uiState.blockedUsers.isEmpty()) {
                        item {
                            FitnessPanelCard {
                                Text(stringResource(R.string.friends_no_requests), color = TextSecondary)
                            }
                        }
                    }
                }
            }

            FriendsTab.ADD -> {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedTextField(
                            value = searchQuery,
                            onValueChange = {
                                searchQuery = it
                                onSearch(it)
                            },
                            placeholder = { Text(stringResource(R.string.friends_search_hint), color = TextMuted) },
                            leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null, tint = TextMuted) },
                            singleLine = true,
                            modifier = Modifier
                                .weight(1f)
                                .testTag("friends_search_input")
                        )
                    }
                    LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        items(uiState.searchResults, key = { it.id }) { user ->
                            FitnessPanelCard(onClick = { onOpenProfile(user.id) }) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                                        modifier = Modifier.weight(1f)
                                    ) {
                                        UserAvatar(user.displayName, size = 44.dp, isOnline = user.online)
                                        Column {
                                            Text(user.displayName, color = TextPrimary, fontWeight = FontWeight.Bold)
                                            Text(
                                                text = user.username?.let { "@$it" } ?: user.friendCode.orEmpty(),
                                                color = TextMuted,
                                                style = MaterialTheme.typography.bodySmall
                                            )
                                        }
                                    }
                                    when (user.relationshipStatus) {
                                        "FRIEND" -> Text(stringResource(R.string.friends_status_friends), color = StatusValid, style = MaterialTheme.typography.labelSmall)
                                        "OUTGOING_PENDING" -> Text(stringResource(R.string.friends_status_sent), color = TextMuted, style = MaterialTheme.typography.labelSmall)
                                        else -> {
                                            IconButton(
                                                onClick = { onSendRequest(user.id, null, null) },
                                                modifier = Modifier.testTag("add_friend_button_${user.id}")
                                            ) {
                                                Icon(Icons.Rounded.PersonAdd, contentDescription = stringResource(R.string.friends_add_action), tint = LimeAccent)
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun FriendRowCard(
    item: FriendItemDto,
    onOpenProfile: () -> Unit,
    onMessage: () -> Unit,
    onRemove: () -> Unit
) {
    FitnessPanelCard(onClick = onOpenProfile) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier.weight(1f)
            ) {
                UserAvatar(
                    displayName = item.friend.displayName,
                    size = 46.dp,
                    isOnline = item.online
                )
                Column {
                    Text(item.friend.displayName, color = TextPrimary, style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold))
                    Text(
                        text = buildString {
                            append(if (item.online) "Online" else "Offline")
                            append(" · Lv.${item.friend.level}")
                            item.friend.username?.let { append(" · @$it") }
                        },
                        color = if (item.online) StatusValid else TextMuted,
                        style = MaterialTheme.typography.bodySmall
                    )
                }
            }
            Row {
                IconButton(onClick = onMessage, modifier = Modifier.testTag("friend_message_${item.friend.id}")) {
                    Icon(Icons.Rounded.ChatBubbleOutline, contentDescription = stringResource(R.string.friends_message), tint = LimeAccent)
                }
                TextButton(onClick = onRemove) {
                    Text(stringResource(R.string.action_remove), color = TextMuted, style = MaterialTheme.typography.labelSmall)
                }
            }
        }
    }
}
