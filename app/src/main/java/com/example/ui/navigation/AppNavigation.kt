package com.example.ui.navigation

import android.Manifest
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ChatBubbleOutline
import androidx.compose.material.icons.outlined.EmojiEvents
import androidx.compose.material.icons.outlined.Flag
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.PeopleOutline
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material.icons.rounded.Call
import androidx.compose.material.icons.rounded.CallEnd
import androidx.compose.material.icons.rounded.ChatBubble
import androidx.compose.material.icons.rounded.EmojiEvents
import androidx.compose.material.icons.rounded.Flag
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.People
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.NavigationRailItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.example.R
import com.example.domain.model.RaceMode
import com.example.i18n.ProvideAppLanguage
import com.example.tracking.TrackingLifecycleState
import com.example.ui.components.RaceResultDetailDialog
import com.example.ui.components.TopographicBackground
import com.example.ui.screens.ActiveTrackingScreen
import com.example.ui.screens.CallScreen
import com.example.ui.screens.ChatListScreen
import com.example.ui.screens.ConversationScreen
import com.example.ui.screens.CreateRaceScreen
import com.example.ui.screens.FriendsScreen
import com.example.ui.screens.HomeScreen
import com.example.ui.screens.IntroScreen
import com.example.ui.screens.LeaderboardScreen
import com.example.ui.screens.ProfileStatsScreen
import com.example.ui.screens.PublicProfileScreen
import com.example.ui.screens.RaceLobbyScreen
import com.example.ui.screens.RacePortalScreen
import com.example.ui.screens.SignUpScreen
import com.example.ui.theme.CharcoalPanel
import com.example.ui.theme.LimeAccent
import com.example.ui.theme.LimeAccentMuted
import com.example.ui.theme.OnLimeDark
import com.example.ui.theme.PanelBorder
import com.example.ui.theme.StatusInvalid
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import com.example.ui.viewmodel.ActiveTrackingViewModel
import com.example.ui.viewmodel.FriendsViewModel
import com.example.ui.viewmodel.MainAppViewModel
import com.example.ui.viewmodel.PublicProfileViewModel
import com.example.ui.viewmodel.RacePortalViewModel
import com.example.ui.viewmodel.SocialViewModel

data class DeepLinkPayload(
    val conversationId: String? = null,
    val callId: String? = null,
    val screen: String? = null
)

object AppRoutes {
    const val INTRO = "intro"
    const val SIGN_UP = "sign_up"
    const val SIGN_UP_WITH_ARG = "sign_up?signIn={signIn}"
    const val HOME = "home"
    const val CREATE_RACE = "create_race"
    const val CREATE_RACE_WITH_ARG = "create_race?mode={mode}"
    const val RACE_PORTAL = "race_portal"
    const val RACE_LOBBY = "race_lobby"
    const val RACE_LOBBY_WITH_ARG = "race_lobby/{roomId}"
    const val ACTIVE_TRACKING = "active_tracking"
    const val FRIENDS = "friends"
    const val PUBLIC_PROFILE = "public_profile"
    const val PUBLIC_PROFILE_WITH_ARG = "public_profile/{userId}"
    const val CHAT = "chat"
    const val CONVERSATION = "conversation"
    const val CONVERSATION_WITH_ARG = "conversation/{conversationId}"
    const val CALL = "call"
    const val LEADERBOARD = "leaderboard"
    const val PROFILE = "profile"

    fun createRaceRoute(mode: RaceMode = RaceMode.SPRINT): String = "$CREATE_RACE?mode=${mode.name}"
    fun raceLobbyRoute(roomId: String): String = "$RACE_LOBBY/${Uri.encode(roomId)}"
    fun publicProfileRoute(userId: String): String = "$PUBLIC_PROFILE/${Uri.encode(userId)}"
    fun signUpRoute(signIn: Boolean = false): String = "$SIGN_UP?signIn=$signIn"
    fun conversationRoute(conversationId: String): String = "$CONVERSATION/${Uri.encode(conversationId)}"
}

private data class TopLevelNavItem(
    val route: String,
    val label: String,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector,
    val testTag: String,
    val badgeCount: Int = 0
)

@Composable
fun WalkingTogetherRoot(
    mainViewModel: MainAppViewModel,
    trackingViewModel: ActiveTrackingViewModel,
    socialViewModel: SocialViewModel,
    racePortalViewModel: RacePortalViewModel,
    friendsViewModel: FriendsViewModel,
    publicProfileViewModel: PublicProfileViewModel,
    deepLinkPayload: DeepLinkPayload? = null,
    onConsumeDeepLink: () -> Unit = {}
) {
    val context = LocalContext.current
    val navController = rememberNavController()
    val navBackStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = navBackStackEntry?.destination?.route

    val loadedUserProfile by mainViewModel.loadedUserProfile.collectAsStateWithLifecycle()
    val userProfile by mainViewModel.userProfile.collectAsStateWithLifecycle()
    val currentLanguage by mainViewModel.currentLanguage.collectAsStateWithLifecycle()
    val userStats by mainViewModel.userStats.collectAsStateWithLifecycle()
    val raceHistory by mainViewModel.raceHistory.collectAsStateWithLifecycle()
    val trainingPlan by mainViewModel.trainingPlan.collectAsStateWithLifecycle()
    val liveRaces by mainViewModel.livePublicRaces.collectAsStateWithLifecycle()
    val liveRacesError by mainViewModel.liveRacesError.collectAsStateWithLifecycle()
    val liveRacesErrorResId by mainViewModel.liveRacesErrorResId.collectAsStateWithLifecycle()
    val selectedCategory by mainViewModel.selectedLeaderboardCategory.collectAsStateWithLifecycle()
    val leaderboardEntries by mainViewModel.leaderboardEntries.collectAsStateWithLifecycle()
    val leaderboardLoading by mainViewModel.leaderboardLoading.collectAsStateWithLifecycle()
    val leaderboardError by mainViewModel.leaderboardError.collectAsStateWithLifecycle()
    val leaderboardErrorResId by mainViewModel.leaderboardErrorResId.collectAsStateWithLifecycle()
    val authActionState by mainViewModel.authActionState.collectAsStateWithLifecycle()
    val selectedRaceResult by mainViewModel.selectedRaceResult.collectAsStateWithLifecycle()
    val trackingState by trackingViewModel.trackingState.collectAsStateWithLifecycle()
    val telemetryError by trackingViewModel.telemetryError.collectAsStateWithLifecycle()
    val isFinishingMultiplayer by trackingViewModel.isFinishingMultiplayer.collectAsStateWithLifecycle()
    val socialState by socialViewModel.uiState.collectAsStateWithLifecycle()
    val liveCallState by socialViewModel.liveCallState.collectAsStateWithLifecycle()
    val portalState by racePortalViewModel.uiState.collectAsStateWithLifecycle()
    val friendsState by friendsViewModel.uiState.collectAsStateWithLifecycle()
    val publicProfileState by publicProfileViewModel.uiState.collectAsStateWithLifecycle()

    var lastHandledCompletedId by rememberSaveable { mutableStateOf<Long?>(null) }

    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { /* Gracefully continue regardless of grant */ }

    val requiredTrackingPermissions = remember {
        buildList {
            add(Manifest.permission.ACCESS_FINE_LOCATION)
            add(Manifest.permission.ACCESS_COARSE_LOCATION)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                add(Manifest.permission.ACTIVITY_RECOGNITION)
            }
        }.toTypedArray()
    }

    val locationPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) { grants ->
        val granted = grants[Manifest.permission.ACCESS_FINE_LOCATION] == true ||
            grants[Manifest.permission.ACCESS_COARSE_LOCATION] == true
        val room = portalState.activeRoom
        if (granted && room != null && room.status == "IN_PROGRESS" &&
            room.participants.any { it.userId == userProfile.backendUserId }
        ) {
            trackingViewModel.startMultiplayerRace(
                context = context,
                room = room,
                userWeightKg = userProfile.weightKg,
                currentUserId = userProfile.backendUserId
            )
        }
        trackingViewModel.refreshTrackingPermissions(context)
    }

    LaunchedEffect(Unit) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    // Recover any active multiplayer room (COUNTDOWN / IN_PROGRESS) after sign-in or app restart
    LaunchedEffect(userProfile.backendUserId) {
        if (userProfile.backendUserId.isNotBlank()) {
            racePortalViewModel.recoverActiveRoom()
        }
    }

    // Automatically enter ActiveTrackingScreen on ALL participants' phones when server broadcasts COUNTDOWN/IN_PROGRESS
    LaunchedEffect(portalState.autoEnterRoomId, portalState.activeRoom?.status, currentRoute, userProfile.backendUserId) {
        val targetRoomId = portalState.autoEnterRoomId ?: return@LaunchedEffect
        val room = portalState.activeRoom?.takeIf { it.id == targetRoomId } ?: return@LaunchedEffect
        val isParticipant = userProfile.backendUserId.isNotBlank() &&
            room.participants.any { it.userId == userProfile.backendUserId }
        if (MultiplayerNavPolicy.shouldAutoEnterTracking(room.status, isParticipant, currentRoute)) {
            navController.navigate(AppRoutes.ACTIVE_TRACKING) {
                launchSingleTop = true
            }
            racePortalViewModel.consumeAutoEnterRoom()
        } else if (MultiplayerNavPolicy.isTerminalStatus(room.status)) {
            racePortalViewModel.consumeAutoEnterRoom()
        }
    }

    // Automatically start real foreground GPS tracking when multiplayer room is IN_PROGRESS,
    // sync immutable server timestamps on reconnect, and cleanly stop tracking if COMPLETED/CANCELLED.
    LaunchedEffect(
        portalState.activeRoom?.id,
        portalState.activeRoom?.status,
        portalState.activeRoom?.startedAt,
        portalState.activeRoom?.endedAt,
        userProfile.backendUserId
    ) {
        val room = portalState.activeRoom ?: return@LaunchedEffect
        val isParticipant = userProfile.backendUserId.isNotBlank() &&
            room.participants.any { it.userId == userProfile.backendUserId }
        if (!isParticipant) return@LaunchedEffect

        when (room.status) {
            "IN_PROGRESS" -> {
                val needsStart = trackingState.multiplayerRoomId != room.id ||
                    trackingState.lifecycle == TrackingLifecycleState.IDLE
                if (needsStart) {
                    val started = trackingViewModel.startMultiplayerRace(
                        context = context,
                        room = room,
                        userWeightKg = userProfile.weightKg,
                        currentUserId = userProfile.backendUserId
                    )
                    if (!started) {
                        locationPermissionLauncher.launch(requiredTrackingPermissions)
                    } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q &&
                        ContextCompat.checkSelfPermission(context, Manifest.permission.ACTIVITY_RECOGNITION) != PackageManager.PERMISSION_GRANTED
                    ) {
                        locationPermissionLauncher.launch(requiredTrackingPermissions)
                    }
                } else {
                    trackingViewModel.syncMultiplayerTimestamps(room)
                }
            }
            "COMPLETED", "CANCELLED", "EXPIRED" -> {
                val wasTrackingThisRoom = trackingState.multiplayerRoomId == room.id ||
                    trackingState.lastCompletedMultiplayerRoomId == room.id
                if (trackingState.multiplayerRoomId == room.id &&
                    trackingState.lifecycle != TrackingLifecycleState.IDLE &&
                    trackingState.lifecycle != TrackingLifecycleState.COMPLETED
                ) {
                    trackingViewModel.stopMultiplayerTrackingOnly(context, room.id)
                }
                if (wasTrackingThisRoom && currentRoute == AppRoutes.ACTIVE_TRACKING) {
                    racePortalViewModel.loadResults(room.id)
                    navController.navigate(AppRoutes.raceLobbyRoute(room.id)) {
                        popUpTo(AppRoutes.ACTIVE_TRACKING) { inclusive = true }
                        launchSingleTop = true
                    }
                }
            }
        }
    }

    // Auto-finish multiplayer race when local timer reaches the server duration limit
    LaunchedEffect(trackingState.multiplayerTimerExpired, trackingState.multiplayerRoomId) {
        val roomId = trackingState.multiplayerRoomId
        if (trackingState.multiplayerTimerExpired && !roomId.isNullOrBlank() && !isFinishingMultiplayer) {
            trackingViewModel.finishMultiplayerRace(context, roomId) { results ->
                if (results != null) {
                    racePortalViewModel.applyResults(results)
                }
                racePortalViewModel.loadRoom(roomId)
                navController.navigate(AppRoutes.raceLobbyRoute(roomId)) {
                    popUpTo(AppRoutes.ACTIVE_TRACKING) { inclusive = true }
                    launchSingleTop = true
                }
            }
        }
    }

    LaunchedEffect(deepLinkPayload, loadedUserProfile != null) {
        val payload = deepLinkPayload ?: return@LaunchedEffect
        if (loadedUserProfile == null) return@LaunchedEffect
        when {
            !payload.conversationId.isNullOrBlank() -> {
                socialViewModel.openConversation(payload.conversationId)
                navController.navigate(AppRoutes.conversationRoute(payload.conversationId)) {
                    launchSingleTop = true
                }
            }
            payload.screen == "chat" -> navController.navigate(AppRoutes.CHAT) {
                launchSingleTop = true
            }
            payload.screen == "friends" -> navController.navigate(AppRoutes.FRIENDS) {
                launchSingleTop = true
            }
            payload.screen == "race_portal" -> navController.navigate(AppRoutes.RACE_PORTAL) {
                launchSingleTop = true
            }
            payload.screen == "leaderboard" -> navController.navigate(AppRoutes.LEADERBOARD) {
                launchSingleTop = true
            }
        }
        onConsumeDeepLink()
    }

    LaunchedEffect(socialState.latestLiveNotification?.id) {
        val notification = socialState.latestLiveNotification ?: return@LaunchedEffect
        val data = notification.data.orEmpty()
        val channelId = (data["channelId"] as? String)
            ?: when {
                notification.type.contains("CALL", ignoreCase = true) -> com.example.notifications.NotificationHelper.CHANNEL_CALLS
                notification.type.contains("RACE", ignoreCase = true) -> com.example.notifications.NotificationHelper.CHANNEL_RACES
                else -> com.example.notifications.NotificationHelper.CHANNEL_MESSAGES
            }
        val extras = data.entries
            .mapNotNull { (k, v) -> v?.toString()?.let { k to it } }
            .toMap()
        if (notification.title.isNotBlank() || notification.body.isNotBlank()) {
            com.example.notifications.NotificationHelper.showNotification(
                context = context,
                channelId = channelId,
                title = notification.title.ifBlank { context.getString(R.string.app_name) },
                body = notification.body,
                extras = extras
            )
        }
        socialViewModel.consumeLatestLiveNotification()
    }

    LaunchedEffect(trackingState.lifecycle, trackingState.lastCompletedRaceId) {
        val completedId = trackingState.lastCompletedRaceId
        if (trackingState.lifecycle == TrackingLifecycleState.COMPLETED &&
            completedId != null &&
            completedId != lastHandledCompletedId
        ) {
            lastHandledCompletedId = completedId
            mainViewModel.openRaceResultById(completedId)
            if (currentRoute == AppRoutes.ACTIVE_TRACKING) {
                navController.navigate(AppRoutes.PROFILE) {
                    popUpTo(AppRoutes.HOME) { inclusive = false }
                }
            }
            trackingViewModel.clearCompletedSession()
        }
    }

    val totalUnread = socialState.conversations.sumOf { it.unreadCount }
    val friendsBadge = friendsState.incomingRequests.size + friendsState.raceInvitations.size
    val isSignedInBackend = userProfile.backendUserId.isNotBlank()

    ProvideAppLanguage(language = currentLanguage) {
        val navItems = listOf(
            TopLevelNavItem(AppRoutes.HOME, stringResource(R.string.nav_home), Icons.Rounded.Home, Icons.Outlined.Home, "nav_home"),
            TopLevelNavItem(AppRoutes.CREATE_RACE_WITH_ARG, stringResource(R.string.nav_create), Icons.Rounded.Flag, Icons.Outlined.Flag, "nav_create_race"),
            TopLevelNavItem(AppRoutes.FRIENDS, stringResource(R.string.nav_friends), Icons.Rounded.People, Icons.Outlined.PeopleOutline, "nav_friends", friendsBadge),
            TopLevelNavItem(AppRoutes.CHAT, stringResource(R.string.nav_chat), Icons.Rounded.ChatBubble, Icons.Outlined.ChatBubbleOutline, "nav_chat", totalUnread),
            TopLevelNavItem(AppRoutes.LEADERBOARD, stringResource(R.string.nav_leaderboard), Icons.Rounded.EmojiEvents, Icons.Outlined.EmojiEvents, "nav_leaderboard"),
            TopLevelNavItem(AppRoutes.PROFILE, stringResource(R.string.nav_profile), Icons.Rounded.Person, Icons.Outlined.Person, "nav_profile")
        )

        BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
            val isExpandedWidth = maxWidth >= 600.dp

        Box(modifier = Modifier.fillMaxSize()) {
            TopographicBackground()

            if (loadedUserProfile == null) {
                return@Box
            }

            val initialStartDestination = rememberSaveable {
                if (loadedUserProfile?.hasCompletedOnboarding == true) {
                    AppRoutes.HOME
                } else {
                    AppRoutes.INTRO
                }
            }
            val lobbyRoomIdArg = if (currentRoute?.startsWith(AppRoutes.RACE_LOBBY) == true) {
                val raw = navBackStackEntry?.arguments?.getString("roomId").orEmpty()
                runCatching { Uri.decode(raw) }.getOrDefault(raw)
            } else {
                null
            }
            val currentLobbyStatus = portalState.activeRoom
                ?.takeIf { !lobbyRoomIdArg.isNullOrBlank() && it.id == lobbyRoomIdArg }
                ?.status
            val showChromeNavigation = MultiplayerNavPolicy.shouldShowBottomNavigation(
                currentRoute = currentRoute,
                activeRoomStatus = currentLobbyStatus
            )

            fun navigateTopLevel(targetRoute: String) {
                val actualRoute = if (targetRoute == AppRoutes.CREATE_RACE_WITH_ARG) {
                    AppRoutes.createRaceRoute(RaceMode.SPRINT)
                } else {
                    targetRoute
                }
                if (currentRoute == actualRoute ||
                    (targetRoute == AppRoutes.CREATE_RACE_WITH_ARG && currentRoute?.startsWith(AppRoutes.CREATE_RACE) == true)
                ) {
                    return
                }
                runCatching {
                    navController.navigate(actualRoute) {
                        popUpTo(navController.graph.findStartDestination().id) { saveState = true }
                        launchSingleTop = true
                        restoreState = true
                    }
                }
            }

            fun navigateToCallScreen() {
                if (navController.currentDestination?.route != AppRoutes.CALL) {
                    navController.navigate(AppRoutes.CALL) {
                        launchSingleTop = true
                    }
                }
            }

            Scaffold(
                containerColor = Color.Transparent,
                contentWindowInsets = WindowInsets.safeDrawing,
                bottomBar = {
                    if (showChromeNavigation && !isExpandedWidth) {
                        Column {
                            HorizontalDivider(color = PanelBorder)
                            NavigationBar(
                                containerColor = CharcoalPanel,
                                contentColor = TextPrimary,
                                tonalElevation = 0.dp
                            ) {
                                navItems.forEach { item ->
                                    val selected = isRouteSelected(currentRoute, item.route)
                                    NavigationBarItem(
                                        selected = selected,
                                        onClick = { navigateTopLevel(item.route) },
                                        modifier = Modifier.testTag(item.testTag),
                                        icon = {
                                            BadgedBox(
                                                badge = {
                                                    if (item.badgeCount > 0) {
                                                        Badge(containerColor = LimeAccent, contentColor = OnLimeDark) {
                                                            Text(if (item.badgeCount > 99) "99+" else "${item.badgeCount}")
                                                        }
                                                    }
                                                }
                                            ) {
                                                Icon(
                                                    imageVector = if (selected) item.selectedIcon else item.unselectedIcon,
                                                    contentDescription = item.label
                                                )
                                            }
                                        },
                                        label = {
                                            Text(
                                                text = item.label,
                                                style = MaterialTheme.typography.labelSmall,
                                                maxLines = 1,
                                                softWrap = false,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        },
                                        colors = NavigationBarItemDefaults.colors(
                                            selectedIconColor = LimeAccent,
                                            selectedTextColor = LimeAccent,
                                            indicatorColor = LimeAccentMuted,
                                            unselectedIconColor = TextMuted,
                                            unselectedTextColor = TextMuted
                                        )
                                    )
                                }
                            }
                        }
                    }
                }
            ) { innerPadding ->
                Row(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(innerPadding)
                ) {
                    if (showChromeNavigation && isExpandedWidth) {
                        NavigationRail(
                            containerColor = CharcoalPanel,
                            contentColor = TextPrimary,
                            modifier = Modifier.fillMaxHeight()
                        ) {
                            navItems.forEach { item ->
                                val selected = isRouteSelected(currentRoute, item.route)
                                NavigationRailItem(
                                    selected = selected,
                                    onClick = { navigateTopLevel(item.route) },
                                    modifier = Modifier.testTag(item.testTag),
                                    icon = {
                                        BadgedBox(
                                            badge = {
                                                if (item.badgeCount > 0) {
                                                    Badge(containerColor = LimeAccent, contentColor = OnLimeDark) {
                                                        Text(if (item.badgeCount > 99) "99+" else "${item.badgeCount}")
                                                    }
                                                }
                                            }
                                        ) {
                                            Icon(
                                                imageVector = if (selected) item.selectedIcon else item.unselectedIcon,
                                                contentDescription = item.label
                                            )
                                        }
                                    },
                                    label = {
                                        Text(
                                            item.label,
                                            style = MaterialTheme.typography.labelSmall,
                                            maxLines = 1,
                                            softWrap = false,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    },
                                    colors = NavigationRailItemDefaults.colors(
                                        selectedIconColor = LimeAccent,
                                        selectedTextColor = LimeAccent,
                                        indicatorColor = LimeAccentMuted,
                                        unselectedIconColor = TextMuted,
                                        unselectedTextColor = TextMuted
                                    )
                                )
                            }
                        }
                    }

                    NavHost(
                        navController = navController,
                        startDestination = initialStartDestination,
                        modifier = Modifier.weight(1f)
                    ) {
                        composable(AppRoutes.INTRO) {
                            IntroScreen(
                                currentLanguage = currentLanguage,
                                onSelectLanguage = { mainViewModel.setLanguage(it) },
                                onContinueToSignUp = { navController.navigate(AppRoutes.signUpRoute(signIn = false)) },
                                onGoToSignIn = { navController.navigate(AppRoutes.signUpRoute(signIn = true)) }
                            )
                        }

                        composable(
                            route = AppRoutes.SIGN_UP_WITH_ARG,
                            arguments = listOf(navArgument("signIn") { type = NavType.BoolType; defaultValue = false })
                        ) { backStackEntry ->
                            val signInArg = backStackEntry.arguments?.getBoolean("signIn") ?: false
                            SignUpScreen(
                                initialSignInMode = signInArg,
                                currentLanguage = currentLanguage,
                                onSelectLanguage = { mainViewModel.setLanguage(it) },
                                authState = authActionState,
                                onClearAuthFeedback = { mainViewModel.clearAuthFeedback() },
                                onBackToIntro = {
                                    if (!navController.popBackStack()) {
                                        navController.navigate(AppRoutes.INTRO) {
                                            popUpTo(navController.graph.id) { inclusive = true }
                                        }
                                    }
                                },
                                onRegisterAccount = { name, email, password, weight, goal ->
                                    mainViewModel.registerAccount(name, email, password, weight, goal) {
                                        socialViewModel.refreshAuthAndConversations()
                                        navController.navigate(AppRoutes.HOME) {
                                            popUpTo(navController.graph.id) { inclusive = true }
                                        }
                                    }
                                },
                                onSignInAccount = { email, password ->
                                    mainViewModel.signInWithEmail(email, password) {
                                        socialViewModel.refreshAuthAndConversations()
                                        navController.navigate(AppRoutes.HOME) {
                                            popUpTo(navController.graph.id) { inclusive = true }
                                        }
                                    }
                                },
                                onSendPasswordReset = { email ->
                                    mainViewModel.sendPasswordReset(email)
                                },
                                onConfirmPasswordReset = { email, code, newPassword ->
                                    mainViewModel.confirmPasswordReset(email, code, newPassword)
                                },
                                onContinueAsGuest = { guestName, weight ->
                                    mainViewModel.continueAsGuest(guestName, weight)
                                    navController.navigate(AppRoutes.HOME) {
                                        popUpTo(navController.graph.id) { inclusive = true }
                                    }
                                }
                            )
                        }

                        composable(AppRoutes.HOME) {
                            HomeScreen(
                                userProfile = userProfile,
                                userStats = userStats,
                                trainingPlan = trainingPlan,
                                livePublicRaces = liveRaces,
                                trackingState = trackingState,
                                onSelectRaceMode = { mode -> navController.navigate(AppRoutes.createRaceRoute(mode)) },
                                onResumeActiveRace = { navController.navigate(AppRoutes.ACTIVE_TRACKING) },
                                onNavigateToLeaderboard = { navigateTopLevel(AppRoutes.LEADERBOARD) },
                                onNavigateToProfile = { navigateTopLevel(AppRoutes.PROFILE) },
                                onToggleTrainingDay = { day, completed -> mainViewModel.toggleTrainingDay(day, completed) },
                                onOpenRacePortal = { navController.navigate(AppRoutes.RACE_PORTAL) }
                            )
                        }

                        composable(
                            route = AppRoutes.CREATE_RACE_WITH_ARG,
                            arguments = listOf(navArgument("mode") { type = NavType.StringType; defaultValue = RaceMode.SPRINT.name })
                        ) { backStackEntry ->
                            val modeArg = backStackEntry.arguments?.getString("mode")
                            val initialMode = runCatching { RaceMode.valueOf(modeArg ?: RaceMode.SPRINT.name) }.getOrDefault(RaceMode.SPRINT)
                            CreateRaceScreen(
                                initialMode = initialMode,
                                onGenerateInviteCode = { mode, duration ->
                                    mainViewModel.generateInviteCode(mode, duration)
                                },
                                onStartRace = { config ->
                                    trackingViewModel.startRace(context, config, userProfile.weightKg)
                                    navController.navigate(AppRoutes.ACTIVE_TRACKING)
                                },
                                onOpenRacePortal = { navController.navigate(AppRoutes.RACE_PORTAL) }
                            )
                        }

                        composable(AppRoutes.RACE_PORTAL) {
                            RacePortalScreen(
                                uiState = portalState,
                                currentUserId = userProfile.backendUserId,
                                onBack = { navController.popBackStack() },
                                onStartWatching = { racePortalViewModel.startWatchingPortal() },
                                onStopWatching = { racePortalViewModel.stopWatchingPortal() },
                                onRefresh = {
                                    racePortalViewModel.refreshPortal()
                                    racePortalViewModel.refreshInvitations()
                                },
                                onCreateRoom = { name, raceType, durationMinutes, capacity, visibility ->
                                    racePortalViewModel.createRoom(name, raceType, durationMinutes, capacity, visibility) { room ->
                                        navController.navigate(AppRoutes.raceLobbyRoute(room.id))
                                    }
                                },
                                onJoinRoom = { roomId ->
                                    racePortalViewModel.joinRoom(roomId) { room ->
                                        navController.navigate(AppRoutes.raceLobbyRoute(room.id))
                                    }
                                },
                                onJoinByCode = { code ->
                                    racePortalViewModel.joinByCode(code) { room ->
                                        navController.navigate(AppRoutes.raceLobbyRoute(room.id))
                                    }
                                },
                                onOpenRoom = { roomId ->
                                    navController.navigate(AppRoutes.raceLobbyRoute(roomId))
                                },
                                onOpenProfile = { targetId ->
                                    if (targetId.isNotBlank() && targetId != userProfile.backendUserId) {
                                        navController.navigate(AppRoutes.publicProfileRoute(targetId))
                                    } else {
                                        navigateTopLevel(AppRoutes.PROFILE)
                                    }
                                },
                                onAcceptInvitation = { invitationId ->
                                    racePortalViewModel.acceptInvitation(invitationId) { room ->
                                        navController.navigate(AppRoutes.raceLobbyRoute(room.id))
                                    }
                                },
                                onDeclineInvitation = { invitationId ->
                                    racePortalViewModel.declineInvitation(invitationId)
                                }
                            )
                        }

                        composable(
                            route = AppRoutes.RACE_LOBBY_WITH_ARG,
                            arguments = listOf(navArgument("roomId") { type = NavType.StringType })
                        ) { backStackEntry ->
                            val rawRoomId = backStackEntry.arguments?.getString("roomId").orEmpty()
                            val roomId = runCatching { Uri.decode(rawRoomId) }.getOrDefault(rawRoomId)
                            val roomStatusForNav = portalState.activeRoom?.takeIf { it.id == roomId }?.status
                            fun exitCompletedLobbyTo(targetRoute: String) {
                                if (trackingState.lifecycle == TrackingLifecycleState.COMPLETED &&
                                    (trackingState.lastCompletedMultiplayerRoomId == roomId || trackingState.multiplayerRoomId == null)
                                ) {
                                    trackingViewModel.clearCompletedSession()
                                }
                                if (MultiplayerNavPolicy.isTerminalStatus(roomStatusForNav)) {
                                    racePortalViewModel.resetAutoEnterTracking(roomId)
                                }
                                navController.navigate(targetRoute) {
                                    popUpTo(AppRoutes.HOME) { inclusive = false }
                                    launchSingleTop = true
                                }
                            }
                            RaceLobbyScreen(
                                roomId = roomId,
                                currentUserId = userProfile.backendUserId,
                                uiState = portalState,
                                friends = friendsState.friends,
                                onBack = {
                                    val prevRoute = navController.previousBackStackEntry?.destination?.route
                                    when (MultiplayerNavPolicy.resolveLobbyBackAction(roomStatusForNav, prevRoute)) {
                                        MultiplayerNavPolicy.LobbyBackAction.ExitToPortal -> {
                                            exitCompletedLobbyTo(AppRoutes.RACE_PORTAL)
                                        }
                                        MultiplayerNavPolicy.LobbyBackAction.PopBackStack -> {
                                            if (!navController.popBackStack()) {
                                                exitCompletedLobbyTo(AppRoutes.RACE_PORTAL)
                                            }
                                        }
                                    }
                                },
                                onDoneToHome = { exitCompletedLobbyTo(AppRoutes.HOME) },
                                onBackToPortal = { exitCompletedLobbyTo(AppRoutes.RACE_PORTAL) },
                                onLoadRoom = {
                                    friendsViewModel.refreshAll()
                                    racePortalViewModel.loadRoom(it)
                                },
                                onLeaveSubscription = { racePortalViewModel.leaveRoomSubscription(it) },
                                onToggleReady = { id, ready -> racePortalViewModel.toggleReady(id, ready) },
                                onStartEarly = { id -> racePortalViewModel.startCountdownEarly(id) },
                                onLeaveRoom = { id ->
                                    racePortalViewModel.leaveRoom(id) {
                                        if (!navController.popBackStack()) exitCompletedLobbyTo(AppRoutes.RACE_PORTAL)
                                    }
                                },
                                onCancelRoom = { id ->
                                    racePortalViewModel.cancelRoom(id) {
                                        if (!navController.popBackStack()) exitCompletedLobbyTo(AppRoutes.RACE_PORTAL)
                                    }
                                },
                                onInviteFriends = { id, userIds ->
                                    racePortalViewModel.inviteUsersToRoom(id, userIds)
                                },
                                onOpenProfile = { targetId ->
                                    if (targetId.isNotBlank() && targetId != userProfile.backendUserId) {
                                        navController.navigate(AppRoutes.publicProfileRoute(targetId))
                                    } else {
                                        navigateTopLevel(AppRoutes.PROFILE)
                                    }
                                },
                                onOpenChat = { id ->
                                    racePortalViewModel.openRoomConversation(id) { convId ->
                                        socialViewModel.openConversation(convId)
                                        navController.navigate(AppRoutes.conversationRoute(convId)) {
                                            launchSingleTop = true
                                        }
                                    }
                                },
                                onEnterActiveRace = { _ ->
                                    navController.navigate(AppRoutes.ACTIVE_TRACKING) {
                                        launchSingleTop = true
                                    }
                                }
                            )
                        }

                        composable(AppRoutes.FRIENDS) {
                            FriendsScreen(
                                uiState = friendsState,
                                isSignedIn = isSignedInBackend,
                                onRefresh = { friendsViewModel.refreshAll() },
                                onSearch = { friendsViewModel.searchUsers(it) },
                                onSendRequest = { userId, friendCode, username ->
                                    friendsViewModel.sendFriendRequest(userId = userId, friendCode = friendCode, username = username)
                                },
                                onAcceptRequest = { friendsViewModel.acceptRequest(it) },
                                onRejectRequest = { friendsViewModel.rejectRequest(it) },
                                onCancelOutgoing = { friendsViewModel.cancelOutgoingRequest(it) },
                                onRemoveFriend = { friendsViewModel.removeFriend(it) },
                                onUnblock = { friendsViewModel.unblockUser(it) },
                                onAcceptRaceInvite = { inviteId ->
                                    racePortalViewModel.acceptInvitation(inviteId) { room ->
                                        friendsViewModel.refreshRaceInvitations()
                                        navController.navigate(AppRoutes.raceLobbyRoute(room.id))
                                    }
                                },
                                onDeclineRaceInvite = { inviteId ->
                                    racePortalViewModel.declineInvitation(inviteId)
                                    friendsViewModel.refreshRaceInvitations()
                                },
                                onMessageUser = { targetId ->
                                    socialViewModel.createDirectChat(targetId) { convId ->
                                        navController.navigate(AppRoutes.conversationRoute(convId))
                                    }
                                },
                                onOpenProfile = { targetId ->
                                    if (targetId.isNotBlank() && targetId != userProfile.backendUserId) {
                                        navController.navigate(AppRoutes.publicProfileRoute(targetId))
                                    } else {
                                        navigateTopLevel(AppRoutes.PROFILE)
                                    }
                                },
                                onNavigateToSignIn = { navController.navigate(AppRoutes.signUpRoute(signIn = true)) }
                            )
                        }

                        composable(
                            route = AppRoutes.PUBLIC_PROFILE_WITH_ARG,
                            arguments = listOf(navArgument("userId") { type = NavType.StringType })
                        ) { backStackEntry ->
                            val rawUserId = backStackEntry.arguments?.getString("userId").orEmpty()
                            val targetUserId = runCatching { Uri.decode(rawUserId) }.getOrDefault(rawUserId)
                            PublicProfileScreen(
                                targetUserId = targetUserId,
                                uiState = publicProfileState,
                                onBack = { navController.popBackStack() },
                                onLoadProfile = { publicProfileViewModel.loadProfile(it) },
                                onSendFriendRequest = { publicProfileViewModel.sendFriendRequest(it) },
                                onAcceptFriendRequest = { reqId, uid -> publicProfileViewModel.acceptFriendRequest(reqId, uid) },
                                onRemoveFriend = { publicProfileViewModel.removeFriend(it) },
                                onBlockUser = { publicProfileViewModel.blockUser(it) },
                                onUnblockUser = { publicProfileViewModel.unblockUser(it) },
                                onMessageUser = { uid ->
                                    socialViewModel.createDirectChat(uid) { convId ->
                                        navController.navigate(AppRoutes.conversationRoute(convId))
                                    }
                                },
                                onInviteExistingRoom = { roomId, uid ->
                                    publicProfileViewModel.inviteToExistingRoom(roomId, uid)
                                },
                                onCreateRoomAndInvite = { uid, name, capacity, duration ->
                                    publicProfileViewModel.createRoomAndInvite(uid, name, capacity, duration) { room ->
                                        navController.navigate(AppRoutes.raceLobbyRoute(room.id))
                                    }
                                }
                            )
                        }

                        composable(AppRoutes.ACTIVE_TRACKING) {
                            val activeMpRoom = portalState.activeRoom?.takeIf { room ->
                                val isParticipant = room.participants.any { it.userId == userProfile.backendUserId }
                                isParticipant && (
                                    room.id == trackingState.multiplayerRoomId ||
                                        room.status == "COUNTDOWN" ||
                                        room.status == "IN_PROGRESS"
                                    )
                            }
                            val mpRoomId = trackingState.multiplayerRoomId ?: activeMpRoom?.id

                            ActiveTrackingScreen(
                                trackingState = trackingState,
                                dailyGoalKm = userProfile.dailyGoalKm,
                                multiplayerRoom = activeMpRoom,
                                currentUserId = userProfile.backendUserId,
                                telemetryError = telemetryError,
                                isFinishingMultiplayer = isFinishingMultiplayer,
                                onOpenPortalChat = if (!mpRoomId.isNullOrBlank()) {
                                    {
                                        racePortalViewModel.openRoomConversation(mpRoomId) { convId ->
                                            socialViewModel.openConversation(convId)
                                            navController.navigate(AppRoutes.conversationRoute(convId)) {
                                                launchSingleTop = true
                                            }
                                        }
                                    }
                                } else {
                                    null
                                },
                                onRequestLocationPermission = {
                                    locationPermissionLauncher.launch(requiredTrackingPermissions)
                                },
                                missingStepPermission = Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q &&
                                    !trackingState.hasStepSensor &&
                                    ContextCompat.checkSelfPermission(
                                        context,
                                        Manifest.permission.ACTIVITY_RECOGNITION
                                    ) != PackageManager.PERMISSION_GRANTED &&
                                    ((context.getSystemService(android.content.Context.SENSOR_SERVICE) as? android.hardware.SensorManager)?.let { sm ->
                                        sm.getDefaultSensor(android.hardware.Sensor.TYPE_STEP_COUNTER) != null ||
                                            sm.getDefaultSensor(android.hardware.Sensor.TYPE_STEP_DETECTOR) != null
                                    } == true),
                                onPause = { trackingViewModel.pauseRace(context) },
                                onResume = { trackingViewModel.resumeRace(context) },
                                onFinishRace = {
                                    if (!mpRoomId.isNullOrBlank()) {
                                        trackingViewModel.finishMultiplayerRace(context, mpRoomId) { results ->
                                            if (results != null) {
                                                racePortalViewModel.applyResults(results)
                                            }
                                            racePortalViewModel.loadRoom(mpRoomId)
                                            navController.navigate(AppRoutes.raceLobbyRoute(mpRoomId)) {
                                                popUpTo(AppRoutes.ACTIVE_TRACKING) { inclusive = true }
                                                launchSingleTop = true
                                            }
                                        }
                                    } else {
                                        trackingViewModel.finishRace(context) { savedId ->
                                            if (savedId != null) {
                                                lastHandledCompletedId = savedId
                                                mainViewModel.openRaceResultById(savedId)
                                            }
                                            navController.navigate(AppRoutes.PROFILE) {
                                                popUpTo(AppRoutes.HOME) { inclusive = false }
                                            }
                                            trackingViewModel.clearCompletedSession()
                                        }
                                    }
                                },
                                onNavigateBackBackground = {
                                    val action = MultiplayerNavPolicy.resolveTrackingBackAction(
                                        activeMultiplayerRoomId = trackingState.multiplayerRoomId ?: activeMpRoom?.id,
                                        lastCompletedMultiplayerRoomId = trackingState.lastCompletedMultiplayerRoomId,
                                        activeRoomStatus = portalState.activeRoom?.status
                                    )
                                    when (action) {
                                        is MultiplayerNavPolicy.TrackingBackAction.GoToLobby -> {
                                            navController.navigate(AppRoutes.raceLobbyRoute(action.roomId)) {
                                                launchSingleTop = true
                                            }
                                        }
                                        is MultiplayerNavPolicy.TrackingBackAction.GoToCompletedResults -> {
                                            navController.navigate(AppRoutes.raceLobbyRoute(action.roomId)) {
                                                popUpTo(AppRoutes.ACTIVE_TRACKING) { inclusive = true }
                                                launchSingleTop = true
                                            }
                                        }
                                        MultiplayerNavPolicy.TrackingBackAction.GoHome -> {
                                            navController.popBackStack(AppRoutes.HOME, inclusive = false)
                                        }
                                    }
                                }
                            )
                        }

                        composable(AppRoutes.CHAT) {
                            ChatListScreen(
                                uiState = socialState,
                                onRefresh = { socialViewModel.refreshAuthAndConversations() },
                                onSearchUsers = { socialViewModel.searchUsers(it) },
                                onClearSearch = { socialViewModel.clearSearchResults() },
                                onOpenConversation = { id ->
                                    socialViewModel.openConversation(id)
                                    navController.navigate(AppRoutes.conversationRoute(id))
                                },
                                onStartDirectChat = { userId ->
                                    socialViewModel.createDirectChat(userId) { id ->
                                        navController.navigate(AppRoutes.conversationRoute(id))
                                    }
                                },
                                onCreateGroup = { title, desc, ids ->
                                    socialViewModel.createGroup(title, desc, ids) { id ->
                                        navController.navigate(AppRoutes.conversationRoute(id))
                                    }
                                },
                                onNavigateToSignIn = { navController.navigate(AppRoutes.signUpRoute(signIn = true)) },
                                currentUserBackendId = userProfile.backendUserId,
                                onOpenProfile = { targetId ->
                                    if (targetId.isNotBlank() && targetId != userProfile.backendUserId) {
                                        navController.navigate(AppRoutes.publicProfileRoute(targetId))
                                    } else {
                                        navigateTopLevel(AppRoutes.PROFILE)
                                    }
                                }
                            )
                        }

                        composable(
                            route = AppRoutes.CONVERSATION_WITH_ARG,
                            arguments = listOf(navArgument("conversationId") { type = NavType.StringType })
                        ) { backStackEntry ->
                            val rawConvId = backStackEntry.arguments?.getString("conversationId").orEmpty()
                            val convId = runCatching { Uri.decode(rawConvId) }.getOrDefault(rawConvId)
                            LaunchedEffect(convId) {
                                if (convId.isNotBlank() && socialState.activeConversationId != convId) {
                                    socialViewModel.openConversation(convId)
                                }
                            }
                            ConversationScreen(
                                uiState = socialState,
                                currentUserBackendId = userProfile.backendUserId,
                                onBack = {
                                    socialViewModel.closeActiveConversation()
                                    navController.popBackStack()
                                },
                                onSendMessage = { body, onSuccess -> socialViewModel.sendMessage(body, onSuccess) },
                                onTypingChanged = { socialViewModel.notifyTyping(it) },
                                onLoadOlder = { socialViewModel.loadOlderMessages() },
                                onStartAudioCall = { conv ->
                                    socialViewModel.startCall(
                                        conversationId = conv.id,
                                        title = conv.title,
                                        isVideoCall = false,
                                        isGroup = conv.type.equals("GROUP", ignoreCase = true)
                                    ) {
                                        navigateToCallScreen()
                                    }
                                },
                                onStartVideoCall = { conv ->
                                    socialViewModel.startCall(
                                        conversationId = conv.id,
                                        title = conv.title,
                                        isVideoCall = true,
                                        isGroup = conv.type.equals("GROUP", ignoreCase = true)
                                    ) {
                                        navigateToCallScreen()
                                    }
                                },
                                onSearchUsers = { socialViewModel.searchUsers(it) },
                                onClearSearch = { socialViewModel.clearSearchResults() },
                                onUpdateGroup = { id, title, desc -> socialViewModel.updateGroup(id, title, desc) },
                                onAddMembers = { id, memberIds -> socialViewModel.addGroupMembers(id, memberIds) },
                                onRemoveMember = { id, targetId, leftSelf ->
                                    socialViewModel.removeGroupMember(id, targetId) {
                                        if (leftSelf) {
                                            socialViewModel.closeActiveConversation()
                                            navController.popBackStack()
                                        }
                                    }
                                },
                                onOpenProfile = { targetId ->
                                    if (targetId.isNotBlank() && targetId != userProfile.backendUserId) {
                                        navController.navigate(AppRoutes.publicProfileRoute(targetId))
                                    }
                                }
                            )
                        }

                        composable(AppRoutes.CALL) {
                            CallScreen(
                                callState = liveCallState,
                                callManager = socialViewModel.callManager,
                                onToggleMic = { socialViewModel.toggleMic() },
                                onToggleCamera = { socialViewModel.toggleCamera() },
                                onSwitchCamera = { socialViewModel.switchCamera() },
                                onToggleSpeaker = { socialViewModel.toggleSpeaker() },
                                onEndCall = {
                                    socialViewModel.endActiveCall {
                                        navController.popBackStack()
                                    }
                                }
                            )
                        }

                        composable(AppRoutes.LEADERBOARD) {
                            LeaderboardScreen(
                                userProfile = userProfile,
                                selectedCategory = selectedCategory,
                                entries = leaderboardEntries,
                                livePublicRaces = liveRaces,
                                trackingState = trackingState,
                                isLoading = leaderboardLoading,
                                leaderboardError = leaderboardError ?: leaderboardErrorResId?.let { stringResource(it) },
                                liveRacesError = liveRacesError ?: liveRacesErrorResId?.let { stringResource(it) },
                                onRefresh = {
                                    mainViewModel.refreshLiveRaces()
                                    mainViewModel.refreshLeaderboard()
                                },
                                onSelectCategory = { mainViewModel.selectLeaderboardCategory(it) },
                                onNavigateToProfile = { navigateTopLevel(AppRoutes.PROFILE) },
                                onNavigateToCreateRace = { navController.navigate(AppRoutes.createRaceRoute(RaceMode.SPRINT)) },
                                onResumeActiveRace = { navController.navigate(AppRoutes.ACTIVE_TRACKING) }
                            )
                        }

                        composable(AppRoutes.PROFILE) {
                            ProfileStatsScreen(
                                userProfile = userProfile,
                                userStats = userStats,
                                raceHistory = raceHistory,
                                trackingState = trackingState,
                                authState = authActionState,
                                currentLanguage = currentLanguage,
                                onSelectLanguage = { mainViewModel.setLanguage(it) },
                                isBackendConfigured = mainViewModel.isBackendConfigured,
                                onOpenRaceResult = { mainViewModel.openRaceResult(it) },
                                onUpdateProfile = { name, weight, goal, bio ->
                                    mainViewModel.updateProfile(name, weight, goal, bio)
                                },
                                onUpdateProfileExtended = { name, weight, goal, bio, username, showOnline, showLastSeen ->
                                    mainViewModel.updateProfile(
                                        displayName = name,
                                        weightKg = weight,
                                        dailyGoalKm = goal,
                                        bio = bio,
                                        username = username,
                                        showOnlineStatus = showOnline,
                                        showLastSeen = showLastSeen
                                    )
                                },
                                onNavigateToSignIn = { navController.navigate(AppRoutes.signUpRoute(signIn = true)) },
                                onSendVerificationEmail = { mainViewModel.sendEmailVerification() },
                                onConfirmVerificationCode = { code -> mainViewModel.confirmEmailVerification(code) },
                                onRefreshVerificationStatus = { mainViewModel.refreshVerificationStatus() },
                                onSendPasswordReset = { email -> mainViewModel.sendPasswordReset(email) },
                                onSignOut = {
                                    mainViewModel.signOut {
                                        socialViewModel.refreshAuthAndConversations()
                                    }
                                },
                                onDeleteAccount = {
                                    mainViewModel.deleteAccount {
                                        socialViewModel.refreshAuthAndConversations()
                                        navController.navigate(AppRoutes.INTRO) {
                                            popUpTo(navController.graph.id) { inclusive = true }
                                        }
                                    }
                                },
                                onReplayIntro = {
                                    mainViewModel.replayOnboarding()
                                    navController.navigate(AppRoutes.INTRO) {
                                        popUpTo(navController.graph.id) { inclusive = true }
                                    }
                                },
                                onResumeActiveRace = { navController.navigate(AppRoutes.ACTIVE_TRACKING) }
                            )
                        }
                    }
                }
            }

            // Incoming Call Overlay Banner
            socialState.incomingCall?.let { incoming ->
                Surface(
                    shape = RoundedCornerShape(20.dp),
                    color = CharcoalPanel,
                    border = BorderStroke(1.5.dp, LimeAccent),
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 48.dp)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = stringResource(
                                    if (incoming.type.equals("VIDEO", ignoreCase = true)) {
                                        R.string.call_incoming_video
                                    } else {
                                        R.string.call_incoming_audio
                                    }
                                ),
                                style = MaterialTheme.typography.labelSmall,
                                color = LimeAccent
                            )
                            Text(
                                text = incoming.title.ifBlank { incoming.initiatorName },
                                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                                color = TextPrimary
                            )
                            Text(
                                text = stringResource(R.string.call_incoming_from, incoming.initiatorName),
                                style = MaterialTheme.typography.bodySmall,
                                color = TextSecondary
                            )
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Surface(
                                onClick = { socialViewModel.rejectIncomingCall(incoming) },
                                shape = RoundedCornerShape(50),
                                color = StatusInvalid,
                                modifier = Modifier.size(48.dp)
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Icon(
                                        Icons.Rounded.CallEnd,
                                        contentDescription = stringResource(R.string.call_decline_cd),
                                        tint = Color.White
                                    )
                                }
                            }
                            Surface(
                                onClick = {
                                    socialViewModel.acceptIncomingCall(incoming) {
                                        navigateToCallScreen()
                                    }
                                },
                                shape = RoundedCornerShape(50),
                                color = LimeAccent,
                                modifier = Modifier.size(48.dp)
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Icon(
                                        Icons.Rounded.Call,
                                        contentDescription = stringResource(R.string.call_accept_cd),
                                        tint = OnLimeDark
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }

        selectedRaceResult?.let { result ->
            RaceResultDetailDialog(
                result = result,
                onDismiss = { mainViewModel.dismissRaceResult() }
            )
        }
    }
}

private fun isRouteSelected(currentRoute: String?, itemRoute: String): Boolean {
    if (currentRoute == null) return false
    if (itemRoute == AppRoutes.CREATE_RACE_WITH_ARG) {
        return currentRoute.startsWith(AppRoutes.CREATE_RACE)
    }
    return currentRoute == itemRoute
}
