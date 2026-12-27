package com.example.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.rounded.Call
import androidx.compose.material.icons.rounded.DoneAll
import androidx.compose.material.icons.rounded.Groups
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.PersonAdd
import androidx.compose.material.icons.rounded.PersonRemove
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Videocam
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.remote.ChatMessageDto
import com.example.data.remote.ConversationDto
import com.example.data.remote.UserSearchDto
import com.example.i18n.LocalAppLanguage
import com.example.i18n.LocaleManager
import com.example.ui.components.UserAvatar
import com.example.ui.theme.CharcoalElevated
import com.example.ui.theme.CharcoalPanel
import com.example.ui.theme.LimeAccent
import com.example.ui.theme.LimeAccentMuted
import com.example.ui.theme.OnLimeDark
import com.example.ui.theme.PanelBorder
import com.example.ui.theme.StatusInvalid
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import com.example.ui.viewmodel.SocialUiState

@Composable
fun ConversationScreen(
    uiState: SocialUiState,
    currentUserBackendId: String,
    onBack: () -> Unit,
    onSendMessage: (body: String, onSuccess: () -> Unit) -> Unit,
    onTypingChanged: (Boolean) -> Unit,
    onLoadOlder: () -> Unit,
    onStartAudioCall: (ConversationDto) -> Unit,
    onStartVideoCall: (ConversationDto) -> Unit,
    onSearchUsers: (String) -> Unit,
    onClearSearch: () -> Unit,
    onUpdateGroup: (conversationId: String, title: String, description: String?) -> Unit,
    onAddMembers: (conversationId: String, memberIds: List<String>) -> Unit,
    onRemoveMember: (conversationId: String, targetUserId: String, leftSelf: Boolean) -> Unit,
    modifier: Modifier = Modifier,
    onOpenProfile: (String) -> Unit = {}
) {
    BackHandler { onBack() }

    val conversation = uiState.activeConversation
    val isGroup = conversation?.type?.equals("GROUP", ignoreCase = true) == true
    val otherMember = if (!isGroup) {
        conversation?.members?.firstOrNull { it.userId != currentUserBackendId && it.userId.isNotBlank() }
    } else null
    var messageText by remember { mutableStateOf("") }
    var showGroupInfoDialog by remember { mutableStateOf(false) }

    val listState = rememberLazyListState()
    LaunchedEffect(uiState.messages.size) {
        if (uiState.messages.isNotEmpty()) {
            listState.animateScrollToItem(uiState.messages.lastIndex)
        }
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .imePadding(),
        contentAlignment = Alignment.TopCenter
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 720.dp)
        ) {
            // Top bar
            Surface(color = CharcoalPanel, tonalElevation = 0.dp) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 6.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(
                        onClick = onBack,
                        modifier = Modifier.testTag("conversation_back_button")
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                            contentDescription = stringResource(R.string.conv_back_cd),
                            tint = TextPrimary
                        )
                    }

                    Row(
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(10.dp))
                            .clickable(enabled = otherMember != null) {
                                otherMember?.userId?.let(onOpenProfile)
                            }
                            .padding(horizontal = 4.dp, vertical = 4.dp)
                            .testTag("conversation_header_profile_button"),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        if (!isGroup && conversation != null) {
                            UserAvatar(
                                displayName = conversation.title.ifBlank { "R" },
                                size = 36.dp,
                                isOnline = otherMember?.online
                            )
                        }
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(2.dp)
                        ) {
                            Text(
                                text = conversation?.title?.ifBlank {
                                    stringResource(if (isGroup) R.string.chat_default_group else R.string.chat_action_chat)
                                } ?: stringResource(R.string.conv_default_title),
                                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                                color = TextPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            val typingLabel = uiState.typingUserName?.let { rawName ->
                                val resolvedName = rawName.ifBlank { stringResource(R.string.chat_someone) }
                                stringResource(R.string.chat_typing_label, resolvedName)
                            } ?: uiState.typingUserLabel
                            val subtitle = typingLabel ?: if (isGroup) {
                                pluralStringResource(R.plurals.plural_members, conversation.memberCount, conversation.memberCount)
                            } else {
                                stringResource(
                                    if (uiState.isSocketConnected) R.string.conv_realtime_connected else R.string.conv_offline_syncing
                                )
                            }
                            Text(
                                text = subtitle,
                                style = MaterialTheme.typography.bodySmall,
                                color = if (typingLabel != null) LimeAccent else TextSecondary,
                                maxLines = 1
                            )
                        }
                    }

                    if (conversation != null) {
                        IconButton(
                            onClick = { onStartAudioCall(conversation) },
                            modifier = Modifier.testTag("conversation_audio_call_button")
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Call,
                                contentDescription = stringResource(R.string.conv_audio_call_cd),
                                tint = LimeAccent
                            )
                        }
                        IconButton(
                            onClick = { onStartVideoCall(conversation) },
                            modifier = Modifier.testTag("conversation_video_call_button")
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Videocam,
                                contentDescription = stringResource(R.string.conv_video_call_cd),
                                tint = LimeAccent
                            )
                        }
                        if (isGroup) {
                            IconButton(
                                onClick = { showGroupInfoDialog = true },
                                modifier = Modifier.testTag("conversation_group_info_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Info,
                                    contentDescription = stringResource(R.string.conv_group_info_cd),
                                    tint = TextSecondary
                                )
                            }
                        }
                    }
                }
            }
            HorizontalDivider(color = PanelBorder)

            val resolvedChatError = uiState.chatErrorResId?.let { stringResource(it) } ?: uiState.chatError
            resolvedChatError?.let { err ->
                Surface(
                    color = StatusInvalid.copy(alpha = 0.14f),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = err,
                        style = MaterialTheme.typography.bodySmall,
                        color = StatusInvalid,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
                    )
                }
            }

            // Messages List
            LazyColumn(
                state = listState,
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                if (uiState.hasMoreMessages) {
                    item(key = "load_older") {
                        Box(
                            modifier = Modifier.fillMaxWidth(),
                            contentAlignment = Alignment.Center
                        ) {
                            TextButton(onClick = onLoadOlder) {
                                Text(stringResource(R.string.conv_load_older), color = LimeAccent)
                            }
                        }
                    }
                }

                if (uiState.isLoadingMessages && uiState.messages.isEmpty()) {
                    item(key = "loading") {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(24.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            CircularProgressIndicator(color = LimeAccent)
                        }
                    }
                }

                items(uiState.messages, key = { it.id }) { message ->
                    MessageBubble(
                        message = message,
                        showSender = isGroup,
                        onSenderClick = {
                            if (!message.isMine && message.senderId.isNotBlank() && message.senderId != currentUserBackendId) {
                                onOpenProfile(message.senderId)
                            }
                        }
                    )
                }
            }

            // Composer Bar
            HorizontalDivider(color = PanelBorder)
            Surface(color = CharcoalPanel) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedTextField(
                        value = messageText,
                        onValueChange = {
                            messageText = it
                            onTypingChanged(it.isNotBlank())
                        },
                        placeholder = { Text(stringResource(R.string.conv_message_placeholder), color = TextMuted) },
                        maxLines = 4,
                        shape = RoundedCornerShape(24.dp),
                        modifier = Modifier
                            .weight(1f)
                            .testTag("conversation_message_input"),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = LimeAccent,
                            unfocusedBorderColor = PanelBorder,
                            focusedTextColor = TextPrimary,
                            unfocusedTextColor = TextPrimary,
                            cursorColor = LimeAccent
                        )
                    )

                    Surface(
                        onClick = {
                            if (messageText.isNotBlank() && !uiState.isSendingMessage) {
                                val toSend = messageText
                                onSendMessage(toSend) {
                                    if (messageText == toSend) {
                                        messageText = ""
                                    }
                                }
                            }
                        },
                        shape = CircleShape,
                        color = if (messageText.isNotBlank()) LimeAccent else CharcoalElevated,
                        modifier = Modifier
                            .size(48.dp)
                            .testTag("conversation_send_button")
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            if (uiState.isSendingMessage) {
                                CircularProgressIndicator(
                                    color = OnLimeDark,
                                    strokeWidth = 2.dp,
                                    modifier = Modifier.size(20.dp)
                                )
                            } else {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Rounded.Send,
                                    contentDescription = stringResource(R.string.conv_send_cd),
                                    tint = if (messageText.isNotBlank()) OnLimeDark else TextMuted,
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    if (showGroupInfoDialog && conversation != null) {
        GroupInfoDialog(
            conversation = conversation,
            currentUserBackendId = currentUserBackendId,
            searchResults = uiState.searchResults,
            onSearchUsers = onSearchUsers,
            onUpdateGroup = { title, desc -> onUpdateGroup(conversation.id, title, desc) },
            onAddMember = { userId -> onAddMembers(conversation.id, listOf(userId)) },
            onRemoveMember = { targetId ->
                onRemoveMember(conversation.id, targetId, targetId == currentUserBackendId)
                if (targetId == currentUserBackendId) {
                    showGroupInfoDialog = false
                }
            },
            onDismiss = {
                onClearSearch()
                showGroupInfoDialog = false
            }
        )
    }
}

@Composable
private fun MessageBubble(
    message: ChatMessageDto,
    showSender: Boolean,
    onSenderClick: () -> Unit = {}
) {
    val isMine = message.isMine
    Column(
        modifier = Modifier.fillMaxWidth(),
        horizontalAlignment = if (isMine) Alignment.End else Alignment.Start
    ) {
        Surface(
            shape = RoundedCornerShape(
                topStart = 18.dp,
                topEnd = 18.dp,
                bottomStart = if (isMine) 18.dp else 4.dp,
                bottomEnd = if (isMine) 4.dp else 18.dp
            ),
            color = if (isMine) LimeAccentMuted else CharcoalPanel,
            border = BorderStroke(
                1.dp,
                if (isMine) LimeAccent.copy(alpha = 0.45f) else PanelBorder
            ),
            modifier = Modifier.widthIn(max = 290.dp)
        ) {
            Column(
                modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                if (!isMine && showSender && message.senderName.isNotBlank()) {
                    Text(
                        text = message.senderName,
                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                        color = LimeAccent,
                        modifier = Modifier.clickable(onClick = onSenderClick)
                    )
                }
                Text(
                    text = message.body,
                    style = MaterialTheme.typography.bodyMedium,
                    color = TextPrimary
                )
                Row(
                    modifier = Modifier.align(Alignment.End),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    val timeLabel = message.createdAt.substringAfter("T", "").take(5)
                    if (timeLabel.isNotBlank()) {
                        Text(
                            text = timeLabel,
                            style = MaterialTheme.typography.labelSmall,
                            color = TextMuted
                        )
                    }
                    if (isMine) {
                        Icon(
                            imageVector = Icons.Rounded.DoneAll,
                            contentDescription = message.status,
                            tint = if (message.status.equals("READ", ignoreCase = true)) LimeAccent else TextMuted,
                            modifier = Modifier.size(14.dp)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun GroupInfoDialog(
    conversation: ConversationDto,
    currentUserBackendId: String,
    searchResults: List<UserSearchDto>,
    onSearchUsers: (String) -> Unit,
    onUpdateGroup: (String, String?) -> Unit,
    onAddMember: (String) -> Unit,
    onRemoveMember: (String) -> Unit,
    onDismiss: () -> Unit
) {
    var title by remember(conversation.title) { mutableStateOf(conversation.title) }
    var description by remember(conversation.description) { mutableStateOf(conversation.description.orEmpty()) }
    var searchQuery by remember { mutableStateOf("") }

    val language = LocalAppLanguage.current
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = CharcoalPanel,
        title = {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Icon(Icons.Rounded.Groups, contentDescription = null, tint = LimeAccent)
                Text(stringResource(R.string.conv_group_details_title), color = TextPrimary)
            }
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = title,
                    onValueChange = { title = it },
                    label = { Text(stringResource(R.string.conv_group_title_label)) },
                    singleLine = true,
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
                    label = { Text(stringResource(R.string.conv_group_desc_label)) },
                    singleLine = true,
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = LimeAccent,
                        unfocusedBorderColor = PanelBorder,
                        focusedTextColor = TextPrimary,
                        unfocusedTextColor = TextPrimary
                    )
                )
                Button(
                    onClick = { onUpdateGroup(title, description) },
                    enabled = title.trim().length >= 2,
                    colors = ButtonDefaults.buttonColors(containerColor = LimeAccent, contentColor = OnLimeDark),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(stringResource(R.string.conv_save_group_info), fontWeight = FontWeight.Bold)
                }

                HorizontalDivider(color = PanelBorder)
                Text(
                    text = stringResource(
                        R.string.conv_members_header,
                        LocaleManager.formatInteger(conversation.members.size, language)
                    ),
                    style = MaterialTheme.typography.labelMedium,
                    color = LimeAccent
                )

                conversation.members.take(6).forEach { member ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(member.displayName, color = TextPrimary, style = MaterialTheme.typography.bodySmall)
                            Text(member.role, color = TextMuted, style = MaterialTheme.typography.labelSmall)
                        }
                        if (member.userId != currentUserBackendId) {
                            IconButton(onClick = { onRemoveMember(member.userId) }) {
                                Icon(Icons.Rounded.PersonRemove, contentDescription = stringResource(R.string.conv_remove_member_cd), tint = StatusInvalid)
                            }
                        }
                    }
                }

                OutlinedTextField(
                    value = searchQuery,
                    onValueChange = {
                        searchQuery = it
                        onSearchUsers(it)
                    },
                    label = { Text(stringResource(R.string.conv_add_member_label)) },
                    leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null, tint = LimeAccent) },
                    singleLine = true,
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = LimeAccent,
                        unfocusedBorderColor = PanelBorder,
                        focusedTextColor = TextPrimary,
                        unfocusedTextColor = TextPrimary
                    )
                )
                searchResults.take(3).forEach { candidate ->
                    Surface(
                        onClick = { onAddMember(candidate.id) },
                        shape = RoundedCornerShape(10.dp),
                        color = CharcoalElevated,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.padding(10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(candidate.displayName, color = TextPrimary)
                            Icon(Icons.Rounded.PersonAdd, contentDescription = stringResource(R.string.conv_add_member_cd), tint = LimeAccent, modifier = Modifier.size(18.dp))
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = { onRemoveMember(currentUserBackendId) },
                enabled = currentUserBackendId.isNotBlank()
            ) {
                Text(
                    stringResource(R.string.conv_leave_group),
                    color = if (currentUserBackendId.isNotBlank()) StatusInvalid else TextMuted
                )
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.action_close), color = TextSecondary)
            }
        }
    )
}
