package com.example.ui.navigation

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.EmojiEvents
import androidx.compose.material.icons.outlined.Flag
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material.icons.rounded.EmojiEvents
import androidx.compose.material.icons.rounded.Flag
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.NavigationRailItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.example.domain.model.RaceMode
import com.example.tracking.TrackingLifecycleState
import com.example.ui.components.RaceResultDetailDialog
import com.example.ui.components.TopographicBackground
import com.example.ui.screens.ActiveTrackingScreen
import com.example.ui.screens.CreateRaceScreen
import com.example.ui.screens.HomeScreen
import com.example.ui.screens.IntroScreen
import com.example.ui.screens.LeaderboardScreen
import com.example.ui.screens.ProfileStatsScreen
import com.example.ui.screens.SignUpScreen
import com.example.ui.theme.CharcoalPanel
import com.example.ui.theme.LimeAccent
import com.example.ui.theme.LimeAccentMuted
import com.example.ui.theme.PanelBorder
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextPrimary
import com.example.ui.viewmodel.ActiveTrackingViewModel
import com.example.ui.viewmodel.MainAppViewModel

object AppRoutes {
    const val INTRO = "intro"
    const val SIGN_UP = "sign_up"
    const val SIGN_UP_WITH_ARG = "sign_up?signIn={signIn}"
    const val HOME = "home"
    const val CREATE_RACE = "create_race"
    const val CREATE_RACE_WITH_ARG = "create_race?mode={mode}"
    const val ACTIVE_TRACKING = "active_tracking"
    const val LEADERBOARD = "leaderboard"
    const val PROFILE = "profile"

    fun createRaceRoute(mode: RaceMode = RaceMode.SPRINT): String =
        "$CREATE_RACE?mode=${mode.name}"

    fun signUpRoute(signIn: Boolean = false): String =
        "$SIGN_UP?signIn=$signIn"
}

private data class TopLevelNavItem(
    val route: String,
    val label: String,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector,
    val testTag: String
)

@Composable
fun WalkingTogetherRoot(
    mainViewModel: MainAppViewModel,
    trackingViewModel: ActiveTrackingViewModel
) {
    val context = LocalContext.current
    val navController = rememberNavController()
    val navBackStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = navBackStackEntry?.destination?.route

    val loadedUserProfile by mainViewModel.loadedUserProfile.collectAsStateWithLifecycle()
    val userProfile by mainViewModel.userProfile.collectAsStateWithLifecycle()
    val userStats by mainViewModel.userStats.collectAsStateWithLifecycle()
    val raceHistory by mainViewModel.raceHistory.collectAsStateWithLifecycle()
    val trainingPlan by mainViewModel.trainingPlan.collectAsStateWithLifecycle()
    val liveRaces by mainViewModel.livePublicRaces.collectAsStateWithLifecycle()
    val selectedCategory by mainViewModel.selectedLeaderboardCategory.collectAsStateWithLifecycle()
    val leaderboardEntries by mainViewModel.leaderboardEntries.collectAsStateWithLifecycle()
    val selectedRaceResult by mainViewModel.selectedRaceResult.collectAsStateWithLifecycle()
    val trackingState by trackingViewModel.trackingState.collectAsStateWithLifecycle()

    var lastHandledCompletedId by rememberSaveable { mutableStateOf<Long?>(null) }

    // Auto-open Match Result modal when a timed race finishes automatically in the background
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

    val navItems = listOf(
        TopLevelNavItem(
            route = AppRoutes.HOME,
            label = "Home",
            selectedIcon = Icons.Rounded.Home,
            unselectedIcon = Icons.Outlined.Home,
            testTag = "nav_home"
        ),
        TopLevelNavItem(
            route = AppRoutes.CREATE_RACE_WITH_ARG,
            label = "Race",
            selectedIcon = Icons.Rounded.Flag,
            unselectedIcon = Icons.Outlined.Flag,
            testTag = "nav_create_race"
        ),
        TopLevelNavItem(
            route = AppRoutes.LEADERBOARD,
            label = "Leaderboard",
            selectedIcon = Icons.Rounded.EmojiEvents,
            unselectedIcon = Icons.Outlined.EmojiEvents,
            testTag = "nav_leaderboard"
        ),
        TopLevelNavItem(
            route = AppRoutes.PROFILE,
            label = "Profile",
            selectedIcon = Icons.Rounded.Person,
            unselectedIcon = Icons.Outlined.Person,
            testTag = "nav_profile"
        )
    )

    val showChromeNavigation = currentRoute != null &&
        currentRoute != AppRoutes.ACTIVE_TRACKING &&
        currentRoute != AppRoutes.INTRO &&
        !currentRoute.startsWith(AppRoutes.SIGN_UP)

    fun navigateTopLevel(targetRoute: String) {
        val actualRoute = if (targetRoute == AppRoutes.CREATE_RACE_WITH_ARG) {
            AppRoutes.createRaceRoute(RaceMode.SPRINT)
        } else {
            targetRoute
        }
        navController.navigate(actualRoute) {
            popUpTo(navController.graph.findStartDestination().id) {
                saveState = true
            }
            launchSingleTop = true
            restoreState = true
        }
    }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val isExpandedWidth = maxWidth >= 600.dp

        Box(modifier = Modifier.fillMaxSize()) {
            TopographicBackground()

            if (loadedUserProfile == null) {
                return@Box
            }

            val startDestination = if (loadedUserProfile?.hasCompletedOnboarding == true) {
                AppRoutes.HOME
            } else {
                AppRoutes.INTRO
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
                                            Icon(
                                                imageVector = if (selected) item.selectedIcon else item.unselectedIcon,
                                                contentDescription = item.label
                                            )
                                        },
                                        label = {
                                            Text(
                                                text = item.label,
                                                style = MaterialTheme.typography.labelSmall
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
                                        Icon(
                                            imageVector = if (selected) item.selectedIcon else item.unselectedIcon,
                                            contentDescription = item.label
                                        )
                                    },
                                    label = {
                                        Text(
                                            text = item.label,
                                            style = MaterialTheme.typography.labelSmall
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
                        startDestination = startDestination,
                        modifier = Modifier.weight(1f)
                    ) {
                        composable(AppRoutes.INTRO) {
                            IntroScreen(
                                onContinueToSignUp = {
                                    navController.navigate(AppRoutes.signUpRoute(signIn = false))
                                },
                                onGoToSignIn = {
                                    navController.navigate(AppRoutes.signUpRoute(signIn = true))
                                }
                            )
                        }

                        composable(
                            route = AppRoutes.SIGN_UP_WITH_ARG,
                            arguments = listOf(
                                navArgument("signIn") {
                                    type = NavType.BoolType
                                    defaultValue = false
                                }
                            )
                        ) { backStackEntry ->
                            val signInArg = backStackEntry.arguments?.getBoolean("signIn") ?: false
                            SignUpScreen(
                                initialSignInMode = signInArg,
                                onBackToIntro = {
                                    if (!navController.popBackStack()) {
                                        navController.navigate(AppRoutes.INTRO) {
                                            popUpTo(navController.graph.id) { inclusive = true }
                                        }
                                    }
                                },
                                onRegisterAccount = { name, email, password, weight, goal ->
                                    mainViewModel.registerAccount(name, email, password, weight, goal)
                                    navController.navigate(AppRoutes.HOME) {
                                        popUpTo(navController.graph.id) { inclusive = true }
                                    }
                                },
                                onSignInAccount = { email, name ->
                                    mainViewModel.signInWithEmail(email, name)
                                    navController.navigate(AppRoutes.HOME) {
                                        popUpTo(navController.graph.id) { inclusive = true }
                                    }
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
                                onSelectRaceMode = { mode ->
                                    navController.navigate(AppRoutes.createRaceRoute(mode))
                                },
                                onResumeActiveRace = {
                                    navController.navigate(AppRoutes.ACTIVE_TRACKING)
                                },
                                onNavigateToLeaderboard = {
                                    navigateTopLevel(AppRoutes.LEADERBOARD)
                                },
                                onNavigateToProfile = {
                                    navigateTopLevel(AppRoutes.PROFILE)
                                },
                                onToggleTrainingDay = { day, completed ->
                                    mainViewModel.toggleTrainingDay(day, completed)
                                }
                            )
                        }

                        composable(
                            route = AppRoutes.CREATE_RACE_WITH_ARG,
                            arguments = listOf(
                                navArgument("mode") {
                                    type = NavType.StringType
                                    defaultValue = RaceMode.SPRINT.name
                                }
                            )
                        ) { backStackEntry ->
                            val modeArg = backStackEntry.arguments?.getString("mode")
                            val initialMode = runCatching {
                                RaceMode.valueOf(modeArg ?: RaceMode.SPRINT.name)
                            }.getOrDefault(RaceMode.SPRINT)

                            CreateRaceScreen(
                                initialMode = initialMode,
                                onGenerateInviteCode = { title ->
                                    mainViewModel.generateInviteCode(title)
                                },
                                onStartRace = { config ->
                                    trackingViewModel.startRace(
                                        context = context,
                                        config = config,
                                        userWeightKg = userProfile.weightKg
                                    )
                                    navController.navigate(AppRoutes.ACTIVE_TRACKING)
                                }
                            )
                        }

                        composable(AppRoutes.ACTIVE_TRACKING) {
                            ActiveTrackingScreen(
                                trackingState = trackingState,
                                dailyGoalKm = userProfile.dailyGoalKm,
                                onPause = { trackingViewModel.pauseRace(context) },
                                onResume = { trackingViewModel.resumeRace(context) },
                                onFinishRace = {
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
                                },
                                onNavigateBackBackground = {
                                    navController.popBackStack(AppRoutes.HOME, inclusive = false)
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
                                onSelectCategory = { mainViewModel.selectLeaderboardCategory(it) },
                                onNavigateToProfile = { navigateTopLevel(AppRoutes.PROFILE) },
                                onNavigateToCreateRace = {
                                    navController.navigate(AppRoutes.createRaceRoute(RaceMode.SPRINT))
                                },
                                onResumeActiveRace = {
                                    navController.navigate(AppRoutes.ACTIVE_TRACKING)
                                }
                            )
                        }

                        composable(AppRoutes.PROFILE) {
                            ProfileStatsScreen(
                                userProfile = userProfile,
                                userStats = userStats,
                                raceHistory = raceHistory,
                                trackingState = trackingState,
                                onOpenRaceResult = { mainViewModel.openRaceResult(it) },
                                onUpdateProfile = { name, weight, goal ->
                                    mainViewModel.updateProfile(name, weight, goal)
                                },
                                onSignInWithEmail = { email, name ->
                                    mainViewModel.signInWithEmail(email, name)
                                },
                                onSwitchToGuest = { mainViewModel.switchToGuestMode() },
                                onReplayIntro = {
                                    mainViewModel.replayOnboarding()
                                    navController.navigate(AppRoutes.INTRO) {
                                        popUpTo(navController.graph.id) { inclusive = true }
                                    }
                                },
                                onResumeActiveRace = {
                                    navController.navigate(AppRoutes.ACTIVE_TRACKING)
                                }
                            )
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

private fun isRouteSelected(currentRoute: String?, itemRoute: String): Boolean {
    if (currentRoute == null) return false
    if (itemRoute == AppRoutes.CREATE_RACE_WITH_ARG) {
        return currentRoute.startsWith(AppRoutes.CREATE_RACE)
    }
    return currentRoute == itemRoute
}
