package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.ChatBubbleOutline
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.CloudOff
import androidx.compose.material.icons.rounded.GroupAdd
import androidx.compose.material.icons.rounded.Groups
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.TabRowDefaults
import androidx.compose.material3.TabRowDefaults.tabIndicatorOffset
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.remote.ConversationDto
import com.example.data.remote.UserSearchDto
import com.example.i18n.LocalAppLanguage
import com.example.i18n.LocaleManager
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
import com.example.ui.viewmodel.SocialUiState

@Composable
fun ChatListScreen(
    uiState: SocialUiState,
    onRefresh: () -> Unit,
    onSearchUsers: (String) -> Unit,
    onClearSearch: () -> Unit,
    onOpenConversation: (String) -> Unit,
    onStartDirectChat: (String) -> Unit,
    onCreateGroup: (title: String, description: String?, memberIds: List<String>) -> Unit,
    onNavigateToSignIn: () -> Unit,
    currentUserBackendId: String = "",
    onOpenProfile: (String) -> Unit = {},
    modifier: Modifier = Modifier
) {
    var selectedTab by remember { mutableIntStateOf(0) } // 0 = All, 1 = Direct, 2 = Groups
    var showNewChatDialog by remember { mutableStateOf(false) }
    var showNewGroupDialog by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        onRefresh()
    }

    val filteredConversations = remember(uiState.conversations, selectedTab) {
        when (selectedTab) {
            1 -> uiState.conversations.filter { it.type.equals("DIRECT", ignoreCase = true) }
            2 -> uiState.conversations.filter { it.type.equals("GROUP", ignoreCase = true) }
            else -> uiState.conversations
        }
    }

    Box(
        modifier = modifier.fillMaxSize(),
        contentAlignment = Alignment.TopCenter
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 720.dp)
                .padding(horizontal = 20.dp)
        ) {
            Spacer(modifier = Modifier.height(14.dp))

            // Top Header
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = stringResource(R.string.chat_title),
                            style = MaterialTheme.typography.displaySmall,
                            color = TextPrimary
                        )
                        if (uiState.isBackendConfigured && uiState.isSignedIn) {
                            Box(
                                modifier = Modifier
                                    .size(9.dp)
                                    .clip(CircleShape)
                                    .background(if (uiState.isSocketConnected) StatusValid else TextMuted)
                            )
                        }
                    }
                    Text(
                        text = stringResource(
                            when {
                                !uiState.isBackendConfigured -> R.string.chat_subtitle_no_backend
                                !uiState.isSignedIn -> R.string.chat_subtitle_signed_out
                                uiState.isSocketConnected -> R.string.chat_subtitle_connected
                                else -> R.string.chat_subtitle_syncing
                            }
                        ),
                        style = MaterialTheme.typography.bodySmall,
                        color = TextSecondary
                    )
                }

                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    if (uiState.isBackendConfigured && uiState.isSignedIn) {
                        IconButton(
                            onClick = { showNewGroupDialog = true },
                            modifier = Modifier.testTag("chat_new_group_button")
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.GroupAdd,
                                contentDescription = stringResource(R.string.chat_new_group_cd),
                                tint = LimeAccent
                            )
                        }
                    }
                    IconButton(
                        onClick = onRefresh,
                        modifier = Modifier.testTag("chat_refresh_button")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Refresh,
                            contentDescription = stringResource(R.string.chat_refresh_cd),
                            tint = TextSecondary
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(12.dp))

            when {
                !uiState.isBackendConfigured -> {
                    Spacer(modifier = Modifier.height(24.dp))
                    FitnessPanelCard {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 18.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.CloudOff,
                                contentDescription = null,
                                tint = LimeAccent,
                                modifier = Modifier.size(38.dp)
                            )
                            Text(
                                text = stringResource(R.string.chat_server_disconnected_title),
                                style = MaterialTheme.typography.titleMedium,
                                color = TextPrimary
                            )
                            Text(
                                text = stringResource(R.string.chat_server_disconnected_desc),
                                style = MaterialTheme.typography.bodySmall,
                                color = TextSecondary
                            )
                        }
                    }
                }

                !uiState.isSignedIn -> {
                    Spacer(modifier = Modifier.height(24.dp))
                    FitnessPanelCard {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 18.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Person,
                                contentDescription = null,
                                tint = LimeAccent,
                                modifier = Modifier.size(38.dp)
                            )
                            Text(
                                text = stringResource(R.string.chat_signin_required_title),
                                style = MaterialTheme.typography.titleMedium,
                                color = TextPrimary
                            )
                            Text(
                                text = stringResource(R.string.chat_signin_required_desc),
                                style = MaterialTheme.typography.bodySmall,
                                color = TextSecondary
                            )
                            Button(
                                onClick = onNavigateToSignIn,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(48.dp)
                                    .testTag("chat_signin_cta"),
                                shape = RoundedCornerShape(14.dp),
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = LimeAccent,
                                    contentColor = OnLimeDark
                                )
                            ) {
                                Text(stringResource(R.string.chat_signin_cta), fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                }

                else -> {
                    val tabTags = listOf("all", "direct", "groups")
                    val tabs = listOf(
                        stringResource(R.string.chat_tab_all),
                        stringResource(R.string.chat_tab_direct),
                        stringResource(R.string.chat_tab_groups)
                    )
                    TabRow(
                        selectedTabIndex = selectedTab,
                        containerColor = Color.Transparent,
                        contentColor = LimeAccent,
                        indicator = { positions ->
                            TabRowDefaults.SecondaryIndicator(
                                modifier = Modifier.tabIndicatorOffset(positions[selectedTab]),
                                color = LimeAccent,
                                height = 2.5.dp
                            )
                        }
                    ) {
                        tabs.forEachIndexed { idx, label ->
                            Tab(
                                selected = selectedTab == idx,
                                onClick = { selectedTab = idx },
                                modifier = Modifier.testTag("chat_tab_${tabTags[idx]}"),
                                text = {
                                    Text(
                                        text = label,
                                        style = MaterialTheme.typography.labelMedium,
                                        color = if (selectedTab == idx) LimeAccent else TextSecondary
                                    )
                                }
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(12.dp))

                    val resolvedConvError = uiState.conversationsErrorResId?.let { stringResource(it) }
                        ?: uiState.conversationsError
                    resolvedConvError?.let { err ->
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = StatusInvalid.copy(alpha = 0.14f),
                            border = BorderStroke(1.dp, StatusInvalid.copy(alpha = 0.45f)),
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(bottom = 10.dp)
                        ) {
                            Text(
                                text = err,
                                style = MaterialTheme.typography.bodySmall,
                                color = StatusInvalid,
                                modifier = Modifier.padding(12.dp)
                            )
                        }
                    }

                    if (uiState.isLoadingConversations && filteredConversations.isEmpty()) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .weight(1f),
                            contentAlignment = Alignment.Center
                        ) {
                            CircularProgressIndicator(color = LimeAccent)
                        }
                    } else if (filteredConversations.isEmpty()) {
                        FitnessPanelCard(modifier = Modifier.padding(top = 12.dp)) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 22.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.ChatBubbleOutline,
                                    contentDescription = null,
                                    tint = TextMuted,
                                    modifier = Modifier.size(36.dp)
                                )
                                Text(
                                    text = stringResource(R.string.chat_empty_title),
                                    style = MaterialTheme.typography.titleMedium,
                                    color = TextPrimary
                                )
                                Text(
                                    text = stringResource(R.string.chat_empty_desc),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = TextSecondary
                                )
                                @OptIn(ExperimentalLayoutApi::class)
                                FlowRow(
                                    horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.CenterHorizontally),
                                    verticalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    OutlinedButton(
                                        onClick = { showNewChatDialog = true },
                                        shape = RoundedCornerShape(12.dp),
                                        border = BorderStroke(1.dp, LimeAccent),
                                        modifier = Modifier.heightIn(min = 48.dp)
                                    ) {
                                        Text(
                                            text = stringResource(R.string.chat_btn_new_chat),
                                            color = LimeAccent,
                                            maxLines = 1,
                                            overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis
                                        )
                                    }
                                    Button(
                                        onClick = { showNewGroupDialog = true },
                                        shape = RoundedCornerShape(12.dp),
                                        colors = ButtonDefaults.buttonColors(
                                            containerColor = LimeAccent,
                                            contentColor = OnLimeDark
                                        ),
                                        modifier = Modifier.heightIn(min = 48.dp)
                                    ) {
                                        Text(
                                            text = stringResource(R.string.chat_btn_new_group),
                                            fontWeight = FontWeight.Bold,
                                            maxLines = 1,
                                            overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis
                                        )
                                    }
                                }
                            }
                        }
                    } else {
                        LazyColumn(
                            modifier = Modifier.weight(1f),
                            contentPadding = PaddingValues(bottom = 88.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            items(filteredConversations, key = { it.id }) { conversation ->
                                val otherMember = if (!conversation.type.equals("GROUP", ignoreCase = true)) {
                                    conversation.members.firstOrNull { it.userId != currentUserBackendId }
                                } else null
                                ConversationListItem(
                                    conversation = conversation,
                                    otherOnline = otherMember?.online,
                                    onClick = { onOpenConversation(conversation.id) },
                                    onAvatarClick = {
                                        if (otherMember != null && otherMember.userId.isNotBlank()) {
                                            onOpenProfile(otherMember.userId)
                                        } else {
                                            onOpenConversation(conversation.id)
                                        }
                                    }
                                )
                            }
                        }
                    }
                }
            }
        }

        if (uiState.isBackendConfigured && uiState.isSignedIn) {
            FloatingActionButton(
                onClick = { showNewChatDialog = true },
                containerColor = LimeAccent,
                contentColor = OnLimeDark,
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(20.dp)
                    .testTag("chat_fab_new")
            ) {
                Icon(
                    imageVector = Icons.Rounded.Add,
                    contentDescription = stringResource(R.string.chat_fab_new_cd)
                )
            }
        }
    }

    if (showNewChatDialog) {
        NewDirectChatDialog(
            searchResults = uiState.searchResults,
            isSearching = uiState.isSearchingUsers,
            onSearch = onSearchUsers,
            onSelectUser = { user ->
                onClearSearch()
                showNewChatDialog = false
                onStartDirectChat(user.id)
            },
            onOpenProfile = { user ->
                onClearSearch()
                showNewChatDialog = false
                onOpenProfile(user.id)
            },
            onDismiss = {
                onClearSearch()
                showNewChatDialog = false
            }
        )
    }

    if (showNewGroupDialog) {
        NewGroupDialog(
            searchResults = uiState.searchResults,
            isSearching = uiState.isSearchingUsers,
            onSearch = onSearchUsers,
            onCreateGroup = { title, desc, ids ->
                onClearSearch()
                showNewGroupDialog = false
                onCreateGroup(title, desc, ids)
            },
            onDismiss = {
                onClearSearch()
                showNewGroupDialog = false
            }
        )
    }
}

@Composable
private fun ConversationListItem(
    conversation: ConversationDto,
    otherOnline: Boolean? = null,
    onClick: () -> Unit,
    onAvatarClick: () -> Unit = onClick
) {
    val language = LocalAppLanguage.current
    val isGroup = conversation.type.equals("GROUP", ignoreCase = true)
    val initials = conversation.title
        .split(" ")
        .filter { it.isNotBlank() }
        .take(2)
        .joinToString("") { it.first().uppercase() }
        .ifEmpty { if (isGroup) "GR" else "WT" }

    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(18.dp),
        color = CharcoalPanel,
        border = BorderStroke(
            width = if (conversation.unreadCount > 0) 1.4.dp else 1.dp,
            color = if (conversation.unreadCount > 0) LimeAccent.copy(alpha = 0.65f) else PanelBorder
        ),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("conversation_item_${conversation.id}")
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            if (isGroup) {
                Box(
                    modifier = Modifier
                        .size(48.dp)
                        .clip(CircleShape)
                        .background(LimeAccentMuted)
                        .border(1.dp, LimeAccent.copy(alpha = 0.45f), CircleShape),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Groups,
                        contentDescription = stringResource(R.string.chat_default_group),
                        tint = LimeAccent,
                        modifier = Modifier.size(24.dp)
                    )
                }
            } else {
                UserAvatar(
                    displayName = conversation.title.ifBlank { initials },
                    size = 48.dp,
                    isOnline = otherOnline,
                    modifier = Modifier
                        .clickable(onClick = onAvatarClick)
                        .testTag("conversation_avatar_${conversation.id}")
                )
            }

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(3.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = conversation.title.ifBlank {
                            stringResource(if (isGroup) R.string.chat_default_group else R.string.chat_default_direct)
                        },
                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                        color = TextPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false)
                    )
                    if (isGroup) {
                        Text(
                            text = LocaleManager.formatInteger(conversation.memberCount, language),
                            style = MaterialTheme.typography.labelSmall,
                            color = TextMuted
                        )
                    }
                }
                Text(
                    // Do NOT translate user-authored message content
                    text = conversation.lastMessage?.let { msg ->
                        if (isGroup && msg.senderName.isNotBlank()) "${msg.senderName}: ${msg.body}" else msg.body
                    } ?: stringResource(R.string.chat_no_messages_yet),
                    style = MaterialTheme.typography.bodySmall,
                    color = if (conversation.unreadCount > 0) TextPrimary else TextSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            if (conversation.unreadCount > 0) {
                Box(
                    modifier = Modifier
                        .size(26.dp)
                        .clip(CircleShape)
                        .background(LimeAccent),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = if (conversation.unreadCount > 99) "99+" else LocaleManager.formatInteger(conversation.unreadCount, language),
                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                        color = OnLimeDark
                    )
                }
            }
        }
    }
}

@Composable
private fun NewDirectChatDialog(
    searchResults: List<UserSearchDto>,
    isSearching: Boolean,
    onSearch: (String) -> Unit,
    onSelectUser: (UserSearchDto) -> Unit,
    onOpenProfile: (UserSearchDto) -> Unit = {},
    onDismiss: () -> Unit
) {
    val language = LocalAppLanguage.current
    var query by remember { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = CharcoalPanel,
        title = { Text(stringResource(R.string.chat_dialog_direct_title), color = TextPrimary) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = query,
                    onValueChange = {
                        query = it
                        onSearch(it)
                    },
                    label = { Text(stringResource(R.string.chat_search_hint)) },
                    leadingIcon = {
                        Icon(Icons.Rounded.Search, contentDescription = null, tint = LimeAccent)
                    },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("chat_search_user_input"),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = LimeAccent,
                        unfocusedBorderColor = PanelBorder,
                        focusedTextColor = TextPrimary,
                        unfocusedTextColor = TextPrimary
                    )
                )

                if (isSearching) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(12.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        CircularProgressIndicator(
                            color = LimeAccent,
                            modifier = Modifier.size(24.dp)
                        )
                    }
                } else if (query.trim().length >= 2 && searchResults.isEmpty()) {
                    Text(
                        text = stringResource(R.string.chat_no_users_found),
                        style = MaterialTheme.typography.bodySmall,
                        color = TextMuted
                    )
                } else {
                    searchResults.take(6).forEach { user ->
                        Surface(
                            onClick = { onSelectUser(user) },
                            shape = RoundedCornerShape(12.dp),
                            color = CharcoalElevated,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                UserAvatar(
                                    displayName = user.displayName,
                                    size = 38.dp,
                                    isOnline = user.online,
                                    modifier = Modifier.clickable { onOpenProfile(user) }
                                )
                                Column(
                                    modifier = Modifier
                                        .weight(1f)
                                        .clickable { onOpenProfile(user) }
                                ) {
                                    Text(user.displayName, color = TextPrimary, fontWeight = FontWeight.SemiBold)
                                    Text(
                                        text = (user.username?.let { "@$it • " } ?: "") + stringResource(
                                            R.string.profile_level_badge,
                                            LocaleManager.formatInteger(user.level, language)
                                        ),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = TextSecondary
                                    )
                                }
                                Text(stringResource(R.string.chat_action_chat), color = LimeAccent, style = MaterialTheme.typography.labelLarge)
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.action_close), color = TextSecondary)
            }
        }
    )
}

@Composable
private fun NewGroupDialog(
    searchResults: List<UserSearchDto>,
    isSearching: Boolean,
    onSearch: (String) -> Unit,
    onCreateGroup: (String, String?, List<String>) -> Unit,
    onDismiss: () -> Unit
) {
    var title by remember { mutableStateOf("") }
    var description by remember { mutableStateOf("") }
    var query by remember { mutableStateOf("") }
    val selectedIds = remember { mutableStateListOf<String>() }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = CharcoalPanel,
        title = { Text(stringResource(R.string.chat_dialog_group_title), color = TextPrimary) },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OutlinedTextField(
                    value = title,
                    onValueChange = { title = it },
                    label = { Text(stringResource(R.string.chat_group_name_label)) },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("group_title_input"),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = LimeAccent,
                        unfocusedBorderColor = PanelBorder,
                        focusedTextColor = TextPrimary,
                        unfocusedTextColor = TextPrimary
                    )
                )
                OutlinedTextField(
                    value = description,
                    onValueChange = { description = it },
                    label = { Text(stringResource(R.string.chat_group_desc_label)) },
                    singleLine = true,
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = LimeAccent,
                        unfocusedBorderColor = PanelBorder,
                        focusedTextColor = TextPrimary,
                        unfocusedTextColor = TextPrimary
                    )
                )
                OutlinedTextField(
                    value = query,
                    onValueChange = {
                        query = it
                        onSearch(it)
                    },
                    label = { Text(stringResource(R.string.chat_search_members_label)) },
                    leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null, tint = LimeAccent) },
                    singleLine = true,
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = LimeAccent,
                        unfocusedBorderColor = PanelBorder,
                        focusedTextColor = TextPrimary,
                        unfocusedTextColor = TextPrimary
                    )
                )
                if (selectedIds.isNotEmpty()) {
                    Text(
                        text = pluralStringResource(R.plurals.plural_selected_members, selectedIds.size, selectedIds.size),
                        style = MaterialTheme.typography.labelSmall,
                        color = LimeAccent
                    )
                }
                if (isSearching) {
                    CircularProgressIndicator(color = LimeAccent, modifier = Modifier.size(20.dp))
                } else {
                    searchResults.take(5).forEach { user ->
                        val picked = selectedIds.contains(user.id)
                        Surface(
                            onClick = {
                                if (picked) selectedIds.remove(user.id) else selectedIds.add(user.id)
                            },
                            shape = RoundedCornerShape(10.dp),
                            color = if (picked) LimeAccentMuted else CharcoalElevated,
                            border = BorderStroke(1.dp, if (picked) LimeAccent else PanelBorder),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 12.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(user.displayName, color = TextPrimary)
                                if (picked) {
                                    Icon(Icons.Rounded.CheckCircle, contentDescription = stringResource(R.string.label_selected), tint = LimeAccent, modifier = Modifier.size(18.dp))
                                } else {
                                    Spacer(modifier = Modifier.width(18.dp))
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = { onCreateGroup(title, description, selectedIds.toList()) },
                enabled = title.trim().length >= 2 && selectedIds.isNotEmpty(),
                colors = ButtonDefaults.buttonColors(containerColor = LimeAccent, contentColor = OnLimeDark)
            ) {
                Text(stringResource(R.string.chat_create_group_btn), fontWeight = FontWeight.Bold)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.action_cancel), color = TextSecondary)
            }
        }
    )
}
