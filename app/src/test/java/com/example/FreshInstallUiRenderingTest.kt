package com.example

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.height
import androidx.compose.ui.unit.width
import com.example.data.remote.RaceRoomDto
import com.example.data.remote.RoomParticipantDto
import com.example.data.remote.RoomUserSummaryDto
import com.example.domain.model.LevelProgress
import com.example.domain.model.RaceConfiguration
import com.example.domain.model.RaceMode
import com.example.domain.model.RaceParticipationType
import com.example.domain.model.UserAggregateStats
import com.example.domain.model.UserProfile
import com.example.i18n.AppLanguage
import com.example.i18n.LocalAppLanguage
import com.example.tracking.LiveTrackingState
import com.example.tracking.TrackingLifecycleState
import com.example.ui.screens.ActiveTrackingScreen
import com.example.ui.screens.CreateRaceScreen
import com.example.ui.screens.HomeScreen
import com.example.ui.screens.RacePortalScreen
import com.example.ui.theme.WalkingTogetherTheme
import com.example.ui.viewmodel.RacePortalUiState
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w320dp-h740dp-xxhdpi")
class FreshInstallUiRenderingTest {

    @get:Rule
    val composeRule = createComposeRule()

    private fun emptyStats() = UserAggregateStats(
        totalDistanceMeters = 0.0,
        totalWins = 0,
        totalCalories = 0.0,
        totalRacesCompleted = 0,
        validRacesCount = 0,
        levelProgress = LevelProgress(
            level = 1,
            totalDistanceKm = 0.0,
            currentLevelStartKm = 0.0,
            nextLevelTargetKm = 10.0,
            progressFraction = 0f
        )
    )

    @Test
    fun homeScreen_modeBadges_neverCollapseOnNarrowScreenWithLargeFontScale() {
        composeRule.setContent {
            val baseDensity = LocalDensity.current
            CompositionLocalProvider(
                LocalDensity provides Density(baseDensity.density, fontScale = 1.5f),
                LocalAppLanguage provides AppLanguage.ENGLISH
            ) {
                WalkingTogetherTheme {
                    HomeScreen(
                        userProfile = UserProfile(displayName = "Fresh Install Walker"),
                        userStats = emptyStats(),
                        trainingPlan = emptyList(),
                        livePublicRaces = emptyList(),
                        trackingState = LiveTrackingState(),
                        onSelectRaceMode = {},
                        onResumeActiveRace = {},
                        onNavigateToLeaderboard = {},
                        onNavigateToProfile = {},
                        onToggleTrainingDay = { _, _ -> }
                    )
                }
            }
        }

        composeRule.onNode(androidx.compose.ui.test.hasScrollToNodeAction())
            .performScrollToNode(androidx.compose.ui.test.hasTestTag("home_race_portal_card"))
        val badges = composeRule.onAllNodesWithTag("home_mode_badge", useUnmergedTree = true)
        val count = badges.fetchSemanticsNodes().size
        assertTrue("Expected 2 mode badges on HomeScreen, got $count", count >= 2)
        for (idx in 0 until 2) {
            val node = badges[idx]
            node.assertIsDisplayed()
            val b = node.getUnclippedBoundsInRoot()
            val text = node.fetchSemanticsNode().children.joinToString("") {
                it.config.getOrElse(androidx.compose.ui.semantics.SemanticsProperties.Text) { emptyList() }.joinToString("")
            }
            assertTrue("Expected non-empty badge[$idx] text", text.isNotBlank())
            // Horizontal padding alone is 16.dp (8.dp each side); require strictly > 16.dp so text is never squeezed to 0.
            // Note: Robolectric JVM stubs custom TTF glyph advance widths at ~1px/glyph, so exact device pixel widths are larger.
            assertTrue(
                "Expected badge[$idx] ('$text') width > 16dp (horizontal padding), got ${b.width}",
                b.width > 16.dp
            )
            assertTrue(
                "Expected badge[$idx] ('$text') height >= 20dp, got ${b.height}",
                b.height >= 20.dp
            )
        }
    }

    @Test
    fun homeScreen_rtlPersian_rendersModeBadgeWithoutCollapse() {
        composeRule.setContent {
            CompositionLocalProvider(
                LocalAppLanguage provides AppLanguage.PERSIAN,
                LocalLayoutDirection provides LayoutDirection.Rtl
            ) {
                WalkingTogetherTheme {
                    HomeScreen(
                        userProfile = UserProfile(displayName = "کاربر جدید"),
                        userStats = emptyStats(),
                        trainingPlan = emptyList(),
                        livePublicRaces = emptyList(),
                        trackingState = LiveTrackingState(),
                        onSelectRaceMode = {},
                        onResumeActiveRace = {},
                        onNavigateToLeaderboard = {},
                        onNavigateToProfile = {},
                        onToggleTrainingDay = { _, _ -> }
                    )
                }
            }
        }

        composeRule.onNode(androidx.compose.ui.test.hasScrollToNodeAction())
            .performScrollToNode(androidx.compose.ui.test.hasTestTag("home_race_portal_card"))
        val firstBadge = composeRule.onAllNodesWithTag("home_mode_badge", useUnmergedTree = true)[0]
        firstBadge.assertIsDisplayed()
        val text = firstBadge.fetchSemanticsNode().children.joinToString("") {
            it.config.getOrElse(androidx.compose.ui.semantics.SemanticsProperties.Text) { emptyList() }.joinToString("")
        }
        assertTrue("Expected non-empty RTL badge text", text.isNotBlank())
        val bounds = firstBadge.getUnclippedBoundsInRoot()
        assertTrue("Expected RTL badge width > 16dp (horizontal padding), got ${bounds.width}", bounds.width > 16.dp)
        assertTrue("Expected RTL badge height >= 20dp, got ${bounds.height}", bounds.height >= 20.dp)
    }

    @Test
    fun activeTrackingScreen_pausedMultiplayer_showsStatusPillAndStepPermissionBanner() {
        val room = RaceRoomDto(
            id = "r_long",
            roomName = "Very Long Multiplayer Championship Walking Room Title 2026",
            raceType = "sprint",
            durationMinutes = 15,
            capacity = 4,
            participantCount = 1,
            visibility = "PUBLIC",
            inviteCode = "LNG123",
            status = "IN_PROGRESS",
            creator = RoomUserSummaryDto(id = "u1", displayName = "Runner One"),
            participants = listOf(
                RoomParticipantDto(
                    userId = "u1",
                    displayName = "Runner One",
                    isReady = true
                )
            )
        )
        composeRule.setContent {
            val baseDensity = LocalDensity.current
            CompositionLocalProvider(
                LocalDensity provides Density(baseDensity.density, fontScale = 1.4f),
                LocalAppLanguage provides AppLanguage.ENGLISH
            ) {
                WalkingTogetherTheme {
                    ActiveTrackingScreen(
                        trackingState = LiveTrackingState(
                            lifecycle = TrackingLifecycleState.PAUSED,
                            configuration = RaceConfiguration(
                                mode = RaceMode.SPRINT,
                                durationMinutes = 15,
                                participationType = RaceParticipationType.CHALLENGE_FRIEND,
                                multiplayerRoomId = room.id,
                                roomName = room.roomName
                            ),
                            multiplayerRoomId = room.id,
                            hasStepSensor = false
                        ),
                        dailyGoalKm = 5f,
                        onPause = {},
                        onResume = {},
                        onFinishRace = {},
                        onNavigateBackBackground = {},
                        multiplayerRoom = room,
                        currentUserId = "u1",
                        onRequestLocationPermission = {},
                        missingStepPermission = true
                    )
                }
            }
        }

        val pill = composeRule.onNodeWithTag("tracking_status_pill")
        pill.assertIsDisplayed()
        val pillBounds = pill.getUnclippedBoundsInRoot()
        assertTrue("Expected non-collapsed status pill width (>40dp), got ${pillBounds.width}", pillBounds.width > 40.dp)
        assertTrue("Expected non-collapsed status pill height (>=28dp), got ${pillBounds.height}", pillBounds.height >= 28.dp)

        composeRule.onNodeWithTag("tracking_step_permission_banner").assertIsDisplayed()
        val btnBounds = composeRule.onNodeWithTag("tracking_allow_step_permission_button").getUnclippedBoundsInRoot()
        assertTrue("Expected button height >= 48dp, got ${btnBounds.height}", btnBounds.height >= 48.dp)
    }

    @Test
    fun racePortalScreen_headerAndJoinButtons_keepFullBoundsOnNarrowScreen() {
        val room = RaceRoomDto(
            id = "r1",
            roomName = "Evening City Walk With Friends",
            raceType = "sprint",
            durationMinutes = 30,
            capacity = 4,
            participantCount = 1,
            visibility = "FRIENDS_ONLY",
            inviteCode = "EVN999",
            status = "WAITING_FOR_PLAYERS",
            creator = RoomUserSummaryDto(id = "u_host", displayName = "Host"),
            participants = listOf(
                RoomParticipantDto(
                    userId = "u_host",
                    displayName = "Host",
                    isReady = false
                )
            )
        )
        composeRule.setContent {
            val baseDensity = LocalDensity.current
            CompositionLocalProvider(
                LocalDensity provides Density(baseDensity.density, fontScale = 1.4f),
                LocalAppLanguage provides AppLanguage.ENGLISH
            ) {
                WalkingTogetherTheme {
                    RacePortalScreen(
                        uiState = RacePortalUiState(rooms = listOf(room)),
                        currentUserId = "u_me",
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
        }

        val createBtnBounds = composeRule.onNodeWithTag("portal_create_room_button").getUnclippedBoundsInRoot()
        assertTrue("Expected + New button width > 48dp, got ${createBtnBounds.width}", createBtnBounds.width > 48.dp)
        assertTrue("Expected + New button height >= 48dp, got ${createBtnBounds.height}", createBtnBounds.height >= 48.dp)

        val joinBtnBounds = composeRule.onNodeWithTag("join_room_button_r1").getUnclippedBoundsInRoot()
        assertTrue("Expected Join button width > 48dp, got ${joinBtnBounds.width}", joinBtnBounds.width > 48.dp)
        assertTrue("Expected Join button height >= 48dp, got ${joinBtnBounds.height}", joinBtnBounds.height >= 48.dp)
    }

    @Test
    fun createRaceScreen_durationCard_keepsMinimumHeightAtLargeFontScale() {
        composeRule.setContent {
            val baseDensity = LocalDensity.current
            CompositionLocalProvider(
                LocalDensity provides Density(baseDensity.density, fontScale = 1.5f),
                LocalAppLanguage provides AppLanguage.ENGLISH
            ) {
                WalkingTogetherTheme {
                    CreateRaceScreen(
                        initialMode = RaceMode.SOLO,
                        onGenerateInviteCode = { _, _ -> Result.success("ABC123") },
                        onStartRace = {}
                    )
                }
            }
        }

        composeRule.onNodeWithTag("mode_tab_solo_timed").performClick()
        val cardBounds = composeRule.onNodeWithTag("duration_15_min").getUnclippedBoundsInRoot()
        assertTrue("Expected duration card height >= 88dp, got ${cardBounds.height}", cardBounds.height >= 88.dp)
    }
}
