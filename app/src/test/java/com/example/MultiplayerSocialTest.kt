package com.example

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import com.example.data.remote.ConversationDto
import com.example.data.remote.ConversationMemberDto
import com.example.data.remote.RaceRoomDto
import com.example.data.remote.RoomParticipantDto
import com.example.data.remote.RoomUserSummaryDto
import com.example.ui.screens.ConversationScreen
import com.example.ui.screens.FriendsScreen
import com.example.ui.screens.RacePortalScreen
import com.example.ui.theme.WalkingTogetherTheme
import com.example.ui.viewmodel.FriendsUiState
import com.example.ui.viewmodel.RacePortalUiState
import com.example.ui.viewmodel.SocialUiState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class MultiplayerSocialTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun `clicking direct chat header opens the OTHER user profile not self`() {
        var openedUserId: String? = null
        val conv = ConversationDto(
            id = "conv-1",
            type = "DIRECT",
            title = "Sara",
            members = listOf(
                ConversationMemberDto(userId = "self-id", displayName = "Me"),
                ConversationMemberDto(userId = "other-user-99", displayName = "Sara")
            )
        )
        composeRule.setContent {
            WalkingTogetherTheme {
                ConversationScreen(
                    uiState = SocialUiState(
                        isBackendConfigured = true,
                        isSignedIn = true,
                        activeConversationId = "conv-1",
                        activeConversation = conv
                    ),
                    currentUserBackendId = "self-id",
                    onBack = {},
                    onSendMessage = { _, _ -> },
                    onTypingChanged = {},
                    onLoadOlder = {},
                    onStartAudioCall = {},
                    onStartVideoCall = {},
                    onSearchUsers = {},
                    onClearSearch = {},
                    onUpdateGroup = { _, _, _ -> },
                    onAddMembers = { _, _ -> },
                    onRemoveMember = { _, _, _ -> },
                    onOpenProfile = { openedUserId = it }
                )
            }
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("conversation_header_profile_button").performClick()
        composeRule.waitForIdle()

        assertEquals("other-user-99", openedUserId)
        assertNotEquals("self-id", openedUserId)
    }

    @Test
    fun `friends screen displays all five management tabs when signed in`() {
        composeRule.setContent {
            WalkingTogetherTheme {
                FriendsScreen(
                    uiState = FriendsUiState(),
                    isSignedIn = true,
                    onRefresh = {},
                    onSearch = {},
                    onSendRequest = { _, _, _ -> },
                    onAcceptRequest = {},
                    onRejectRequest = {},
                    onCancelOutgoing = {},
                    onRemoveFriend = {},
                    onUnblock = {},
                    onAcceptRaceInvite = {},
                    onDeclineRaceInvite = {},
                    onMessageUser = {},
                    onOpenProfile = {},
                    onNavigateToSignIn = {}
                )
            }
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("friends_tab_all").assertIsDisplayed()
        composeRule.onNodeWithTag("friends_tab_online").assertIsDisplayed()
        composeRule.onNodeWithTag("friends_tab_offline").assertIsDisplayed()
        composeRule.onNodeWithTag("friends_tab_requests").assertIsDisplayed()
        composeRule.onNodeWithTag("friends_tab_add").assertIsDisplayed()
    }

    @Test
    fun `race portal renders open multiplayer room and create button`() {
        val sampleRoom = RaceRoomDto(
            id = "room-42",
            roomName = "Park Sprint",
            capacity = 4,
            participantCount = 2,
            status = "WAITING_FOR_PLAYERS",
            creator = RoomUserSummaryDto(id = "u1", displayName = "Ali"),
            participants = listOf(
                RoomParticipantDto(userId = "u1", displayName = "Ali", role = "HOST")
            )
        )
        composeRule.setContent {
            WalkingTogetherTheme {
                RacePortalScreen(
                    uiState = RacePortalUiState(rooms = listOf(sampleRoom)),
                    currentUserId = "u2",
                    onBack = {},
                    onStartWatching = {},
                    onStopWatching = {},
                    onRefresh = {},
                    onCreateRoom = { _, _, _, _, _ -> },
                    onJoinRoom = {},
                    onJoinByCode = {},
                    onOpenRoom = {},
                    onOpenProfile = {},
                    onAcceptInvitation = {},
                    onDeclineInvitation = {}
                )
            }
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("portal_create_room_button").assertIsDisplayed()
        composeRule.onNodeWithTag("join_room_button_room-42").assertIsDisplayed()
    }
}
