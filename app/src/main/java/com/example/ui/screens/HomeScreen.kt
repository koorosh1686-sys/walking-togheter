package com.example.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.DirectionsRun
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.AccessTime
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.EmojiEvents
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Groups
import androidx.compose.material.icons.rounded.Landscape
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.RadioButtonUnchecked
import androidx.compose.material.icons.rounded.Route
import androidx.compose.material.icons.rounded.Timer
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.domain.logic.FitnessMetricsCalculator
import com.example.domain.model.LivePublicRace
import com.example.domain.model.RaceMode
import com.example.domain.model.TrainingPlanDay
import com.example.domain.model.UserAggregateStats
import com.example.domain.model.UserProfile
import com.example.i18n.LocalAppLanguage
import com.example.i18n.LocaleManager
import com.example.i18n.trainingDayFocusRes
import com.example.i18n.trainingDayTipRes
import com.example.i18n.trainingDayTitleRes
import com.example.tracking.LiveTrackingState
import com.example.tracking.TrackingLifecycleState
import com.example.ui.components.FitnessPanelCard
import com.example.ui.components.WalkingTogetherTopBar
import com.example.ui.theme.CharcoalElevated
import com.example.ui.theme.CharcoalPanel
import com.example.ui.theme.LimeAccent
import com.example.ui.theme.LimeAccentMuted
import com.example.ui.theme.MetricCardStyle
import com.example.ui.theme.OnLimeDark
import com.example.ui.theme.PanelBorder
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary

@Composable
fun HomeScreen(
    userProfile: UserProfile,
    userStats: UserAggregateStats,
    trainingPlan: List<TrainingPlanDay>,
    livePublicRaces: List<LivePublicRace>,
    trackingState: LiveTrackingState,
    onSelectRaceMode: (RaceMode) -> Unit,
    onResumeActiveRace: () -> Unit,
    onNavigateToLeaderboard: () -> Unit,
    onNavigateToProfile: () -> Unit,
    onToggleTrainingDay: (Int, Boolean) -> Unit,
    onOpenRacePortal: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    val language = LocalAppLanguage.current
    var trainingExpanded by rememberSaveable { mutableStateOf(false) }

    val initials = userProfile.displayName
        .split(" ")
        .filter { it.isNotBlank() }
        .take(2)
        .joinToString("") { it.first().uppercase() }
        .ifEmpty { "WT" }

    val hasActiveRace = trackingState.lifecycle == TrackingLifecycleState.ACTIVE ||
        trackingState.lifecycle == TrackingLifecycleState.PAUSED

    Box(
        modifier = modifier.fillMaxSize(),
        contentAlignment = Alignment.TopCenter
    ) {
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 720.dp),
            contentPadding = PaddingValues(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            item {
                WalkingTogetherTopBar(
                    userInitials = initials,
                    hasActiveRace = hasActiveRace,
                    onAvatarClick = onNavigateToProfile,
                    onLiveBadgeClick = {
                        if (hasActiveRace) onResumeActiveRace() else onNavigateToLeaderboard()
                    }
                )
            }

            // Resume active race banner if a race is running in the foreground service
            if (hasActiveRace) {
                item {
                    Box(modifier = Modifier.padding(horizontal = 20.dp)) {
                        Surface(
                            onClick = onResumeActiveRace,
                            shape = RoundedCornerShape(18.dp),
                            color = LimeAccentMuted,
                            border = BorderStroke(1.5.dp, LimeAccent),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("resume_active_race_banner")
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 16.dp, vertical = 14.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(36.dp)
                                            .clip(CircleShape)
                                            .background(LimeAccent),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.PlayArrow,
                                            contentDescription = null,
                                            tint = OnLimeDark
                                        )
                                    }
                                    Column {
                                        Text(
                                            text = if (trackingState.lifecycle == TrackingLifecycleState.PAUSED) {
                                                stringResource(R.string.home_race_paused_banner)
                                            } else {
                                                stringResource(R.string.home_race_live_banner)
                                            },
                                            style = MaterialTheme.typography.labelMedium,
                                            color = LimeAccent
                                        )
                                        Text(
                                            text = stringResource(
                                                R.string.home_race_banner_metrics,
                                                LocaleManager.formatDecimal(trackingState.distanceKm, 2, language),
                                                LocaleManager.formatTimer(trackingState.elapsedSeconds, language),
                                                LocaleManager.formatInteger(trackingState.steps, language)
                                            ),
                                            style = MaterialTheme.typography.bodyMedium,
                                            color = TextPrimary
                                        )
                                    }
                                }
                                Icon(
                                    imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                                    contentDescription = stringResource(R.string.home_return_active_race_cd),
                                    tint = LimeAccent
                                )
                            }
                        }
                    }
                }
            }

            // Hero Banner
            item {
                HeroBanner(
                    modifier = Modifier.padding(horizontal = 20.dp)
                )
            }

            // Multiplayer Race Portal CTA (2-4 Players)
            item {
                Box(modifier = Modifier.padding(horizontal = 20.dp)) {
                    FitnessPanelCard(
                        onClick = onOpenRacePortal,
                        borderColor = LimeAccent.copy(alpha = 0.65f),
                        backgroundColor = LimeAccentMuted.copy(alpha = 0.35f),
                        modifier = Modifier.testTag("home_race_portal_card")
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(14.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(48.dp)
                                    .clip(RoundedCornerShape(14.dp))
                                    .background(LimeAccent),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Groups,
                                    contentDescription = null,
                                    tint = OnLimeDark,
                                    modifier = Modifier.size(26.dp)
                                )
                            }
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = stringResource(R.string.portal_title),
                                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                                    color = TextPrimary
                                )
                                Text(
                                    text = stringResource(R.string.portal_subtitle),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = TextSecondary
                                )
                            }
                            Icon(
                                imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                                contentDescription = stringResource(R.string.portal_title),
                                tint = LimeAccent
                            )
                        }
                    }
                }
            }

            // Core Race Mode Cards
            item {
                Column(
                    modifier = Modifier.padding(horizontal = 20.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    RaceModeHighlightCard(
                        title = stringResource(R.string.home_sprint_title),
                        badgeText = stringResource(R.string.home_sprint_badge),
                        subtitle = stringResource(R.string.home_sprint_subtitle),
                        metaLeft = stringResource(R.string.home_sprint_meta_left),
                        metaRight = stringResource(R.string.home_sprint_meta_right),
                        icon = Icons.Rounded.Bolt,
                        onClick = { onSelectRaceMode(RaceMode.SPRINT) },
                        testTag = "home_sprint_card"
                    )

                    RaceModeHighlightCard(
                        title = stringResource(R.string.home_endurance_title),
                        badgeText = stringResource(R.string.home_endurance_badge),
                        subtitle = stringResource(R.string.home_endurance_subtitle),
                        metaLeft = stringResource(R.string.home_endurance_meta_left),
                        metaRight = stringResource(R.string.home_endurance_meta_right),
                        icon = Icons.Rounded.Timer,
                        onClick = { onSelectRaceMode(RaceMode.ENDURANCE) },
                        testTag = "home_endurance_card"
                    )

                    RaceModeHighlightCard(
                        title = stringResource(R.string.home_solo_title),
                        badgeText = stringResource(R.string.home_solo_badge),
                        subtitle = stringResource(R.string.home_solo_subtitle),
                        metaLeft = stringResource(R.string.home_solo_meta_left),
                        metaRight = stringResource(R.string.home_solo_meta_right),
                        icon = Icons.AutoMirrored.Rounded.DirectionsRun,
                        onClick = { onSelectRaceMode(RaceMode.SOLO) },
                        testTag = "home_solo_card"
                    )
                }
            }

            // Quick Stats Panel
            item {
                Box(modifier = Modifier.padding(horizontal = 20.dp)) {
                    QuickStatsPanel(
                        userStats = userStats,
                        onViewProgress = onNavigateToProfile
                    )
                }
            }

            // Live Races Preview Section
            if (livePublicRaces.isNotEmpty()) {
                item {
                    Box(modifier = Modifier.padding(horizontal = 20.dp)) {
                        LiveRacesPreviewPanel(
                            liveRaces = livePublicRaces.take(2),
                            onViewAll = onNavigateToLeaderboard
                        )
                    }
                }
            }

            // Beginner Daily Training Plan
            item {
                Box(modifier = Modifier.padding(horizontal = 20.dp)) {
                    BeginnerTrainingPlanPanel(
                        plan = trainingPlan,
                        expanded = trainingExpanded,
                        onToggleExpand = { trainingExpanded = !trainingExpanded },
                        onToggleDay = onToggleTrainingDay
                    )
                }
            }
        }
    }
}

@Composable
private fun HeroBanner(modifier: Modifier = Modifier) {
    Box(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(24.dp))
            .background(
                Brush.linearGradient(
                    colors = listOf(
                        Color(0xFF0E2925),
                        Color(0xFF0A1F1C)
                    )
                )
            )
            .border(1.dp, PanelBorder, RoundedCornerShape(24.dp))
    ) {
        // Atmospheric silhouette & track lines drawn via Compose Canvas
        Canvas(
            modifier = Modifier
                .matchParentSize()
        ) {
            // Subtle lime radial aura on the right
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(
                        LimeAccent.copy(alpha = 0.14f),
                        Color.Transparent
                    ),
                    center = Offset(size.width * 0.85f, size.height * 0.45f),
                    radius = size.width * 0.45f
                ),
                radius = size.width * 0.45f,
                center = Offset(size.width * 0.85f, size.height * 0.45f)
            )
            // Abstract dynamic runner stride lines on right edge
            val strokeColor = LimeAccent.copy(alpha = 0.18f)
            for (i in 0..3) {
                val offset = i * 18f
                val path = Path().apply {
                    moveTo(size.width * 0.62f + offset, size.height * 0.92f)
                    quadraticTo(
                        size.width * 0.78f + offset, size.height * 0.42f,
                        size.width * 0.96f, size.height * (0.18f + i * 0.08f)
                    )
                }
                drawPath(
                    path = path,
                    color = strokeColor,
                    style = Stroke(width = 3f, cap = StrokeCap.Round)
                )
            }
        }

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(22.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Text(
                text = stringResource(R.string.hero_title_top),
                style = MaterialTheme.typography.displayLarge,
                color = TextPrimary
            )
            Text(
                text = stringResource(R.string.hero_title_accent),
                style = MaterialTheme.typography.displayLarge,
                color = LimeAccent
            )
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = stringResource(R.string.hero_subtitle),
                style = MaterialTheme.typography.bodyMedium,
                color = TextSecondary
            )
        }
    }
}

@Composable
private fun RaceModeHighlightCard(
    title: String,
    badgeText: String,
    subtitle: String,
    metaLeft: String,
    metaRight: String,
    icon: ImageVector,
    onClick: () -> Unit,
    testTag: String
) {
    FitnessPanelCard(
        modifier = Modifier.testTag(testTag),
        onClick = onClick
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(54.dp)
                    .clip(RoundedCornerShape(16.dp))
                    .background(CharcoalElevated)
                    .border(1.dp, PanelBorder, RoundedCornerShape(16.dp)),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = LimeAccent,
                    modifier = Modifier.size(28.dp)
                )
            }

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = title,
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                        color = TextPrimary
                    )
                    Surface(
                        shape = RoundedCornerShape(50),
                        color = LimeAccentMuted,
                        border = BorderStroke(1.dp, LimeAccent.copy(alpha = 0.4f))
                    ) {
                        Text(
                            text = badgeText,
                            style = MaterialTheme.typography.labelSmall,
                            color = LimeAccent,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                        )
                    }
                }
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodyMedium,
                    color = TextSecondary
                )
                HorizontalDivider(
                    color = PanelBorder,
                    modifier = Modifier.padding(vertical = 4.dp)
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.AccessTime,
                        contentDescription = null,
                        tint = TextMuted,
                        modifier = Modifier.size(14.dp)
                    )
                    Text(
                        text = metaLeft,
                        style = MaterialTheme.typography.bodySmall,
                        color = TextSecondary
                    )
                    Text(text = "•", color = TextMuted)
                    Icon(
                        imageVector = Icons.Rounded.Groups,
                        contentDescription = null,
                        tint = TextMuted,
                        modifier = Modifier.size(14.dp)
                    )
                    Text(
                        text = metaRight,
                        style = MaterialTheme.typography.bodySmall,
                        color = TextSecondary
                    )
                }
            }

            Icon(
                imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                contentDescription = stringResource(R.string.home_select_mode_cd, title),
                tint = LimeAccent,
                modifier = Modifier.size(24.dp)
            )
        }
    }
}

@Composable
private fun QuickStatsPanel(
    userStats: UserAggregateStats,
    onViewProgress: () -> Unit
) {
    val language = LocalAppLanguage.current
    val unitKm = stringResource(R.string.unit_km)
    FitnessPanelCard {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = stringResource(R.string.home_quick_stats_title),
                style = MaterialTheme.typography.labelMedium,
                color = TextSecondary
            )
            Surface(
                onClick = onViewProgress,
                color = Color.Transparent,
                modifier = Modifier.testTag("home_view_progress_button")
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = stringResource(R.string.home_view_progress),
                        style = MaterialTheme.typography.labelMedium,
                        color = LimeAccent
                    )
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                        contentDescription = null,
                        tint = LimeAccent,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(10.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            QuickStatColumn(
                icon = Icons.Rounded.Landscape,
                label = stringResource(R.string.home_stat_level),
                value = LocaleManager.formatInteger(userStats.levelProgress.level, language),
                caption = stringResource(
                    R.string.home_stat_km_to_next,
                    LocaleManager.formatDecimal(
                        userStats.levelProgress.nextLevelTargetKm - userStats.levelProgress.totalDistanceKm,
                        1,
                        language
                    )
                ),
                modifier = Modifier.weight(1f)
            )
            VerticalDivider(
                modifier = Modifier.height(84.dp),
                color = PanelBorder
            )
            QuickStatColumn(
                icon = Icons.Rounded.Route,
                label = stringResource(R.string.home_stat_total_distance),
                value = "${LocaleManager.formatDecimal(userStats.totalDistanceKm, 1, language)} $unitKm",
                caption = stringResource(R.string.home_stat_10km_per_level),
                modifier = Modifier.weight(1f)
            )
            VerticalDivider(
                modifier = Modifier.height(84.dp),
                color = PanelBorder
            )
            QuickStatColumn(
                icon = Icons.Rounded.EmojiEvents,
                label = stringResource(R.string.home_stat_wins),
                value = LocaleManager.formatInteger(userStats.totalWins, language),
                caption = stringResource(
                    R.string.home_stat_races_count,
                    LocaleManager.formatInteger(userStats.totalRacesCompleted, language)
                ),
                modifier = Modifier.weight(1f)
            )
        }
    }
}

@Composable
private fun QuickStatColumn(
    icon: ImageVector,
    label: String,
    value: String,
    caption: String,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier.padding(horizontal = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Box(
            modifier = Modifier
                .size(38.dp)
                .clip(CircleShape)
                .background(CharcoalElevated)
                .border(1.dp, LimeAccent.copy(alpha = 0.4f), CircleShape),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = LimeAccent,
                modifier = Modifier.size(18.dp)
            )
        }
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = TextMuted,
            textAlign = TextAlign.Center
        )
        Text(
            text = value,
            style = MetricCardStyle,
            color = LimeAccent,
            textAlign = TextAlign.Center
        )
        Text(
            text = caption,
            style = MaterialTheme.typography.bodySmall,
            color = TextSecondary,
            textAlign = TextAlign.Center,
            maxLines = 1
        )
    }
}

@Composable
private fun LiveRacesPreviewPanel(
    liveRaces: List<LivePublicRace>,
    onViewAll: () -> Unit
) {
    val language = LocalAppLanguage.current
    val unitKm = stringResource(R.string.unit_km)
    FitnessPanelCard {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    text = stringResource(R.string.home_live_races_title),
                    style = MaterialTheme.typography.labelMedium,
                    color = TextSecondary
                )
                Box(
                    modifier = Modifier
                        .size(8.dp)
                        .clip(CircleShape)
                        .background(LimeAccent)
                )
            }
            Surface(
                onClick = onViewAll,
                color = Color.Transparent,
                modifier = Modifier.testTag("home_live_races_view_all")
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = stringResource(R.string.home_leaderboards_link),
                        style = MaterialTheme.typography.labelMedium,
                        color = LimeAccent
                    )
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                        contentDescription = null,
                        tint = LimeAccent,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(8.dp))

        liveRaces.forEachIndexed { index, race ->
            if (index > 0) {
                HorizontalDivider(
                    color = PanelBorder,
                    modifier = Modifier.padding(vertical = 10.dp)
                )
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(onClick = onViewAll)
                    .padding(vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            text = race.participantA,
                            style = MaterialTheme.typography.titleSmall,
                            color = TextPrimary
                        )
                        Text(
                            text = stringResource(R.string.label_vs_lower),
                            style = MaterialTheme.typography.labelSmall,
                            color = LimeAccent
                        )
                        Text(
                            text = race.participantB,
                            style = MaterialTheme.typography.titleSmall,
                            color = TextPrimary
                        )
                    }
                    Text(
                        text = "${LocaleManager.formatDecimal(race.distanceAKm, 2, language)} $unitKm • ${race.modeLabel}",
                        style = MaterialTheme.typography.bodySmall,
                        color = TextSecondary
                    )
                }

                Surface(
                    shape = RoundedCornerShape(50),
                    color = LimeAccent
                ) {
                    Text(
                        text = stringResource(R.string.status_live),
                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                        color = OnLimeDark,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun BeginnerTrainingPlanPanel(
    plan: List<TrainingPlanDay>,
    expanded: Boolean,
    onToggleExpand: () -> Unit,
    onToggleDay: (Int, Boolean) -> Unit
) {
    val completedCount = plan.count { it.isCompleted }
    val totalCount = plan.size.coerceAtLeast(1)
    val progress = completedCount.toFloat() / totalCount.toFloat()

    FitnessPanelCard(
        modifier = Modifier.testTag("training_plan_card")
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable(onClick = onToggleExpand)
                .padding(vertical = 4.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Text(
                    text = stringResource(R.string.home_training_plan_eyebrow),
                    style = MaterialTheme.typography.labelMedium,
                    color = LimeAccent
                )
                Text(
                    text = stringResource(R.string.home_training_plan_summary, completedCount, totalCount),
                    style = MaterialTheme.typography.titleSmall,
                    color = TextPrimary
                )
            }
            Icon(
                imageVector = if (expanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                contentDescription = stringResource(
                    if (expanded) R.string.home_training_collapse_cd else R.string.home_training_expand_cd
                ),
                tint = LimeAccent
            )
        }

        Spacer(modifier = Modifier.height(10.dp))

        LinearProgressIndicator(
            progress = { progress },
            modifier = Modifier
                .fillMaxWidth()
                .height(8.dp)
                .clip(RoundedCornerShape(50)),
            color = LimeAccent,
            trackColor = CharcoalElevated
        )

        AnimatedVisibility(visible = expanded) {
            Column(
                modifier = Modifier.padding(top = 14.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                plan.forEach { day ->
                    Surface(
                        onClick = { onToggleDay(day.dayNumber, !day.isCompleted) },
                        shape = RoundedCornerShape(14.dp),
                        color = if (day.isCompleted) LimeAccentMuted.copy(alpha = 0.55f) else CharcoalElevated,
                        border = BorderStroke(
                            1.dp,
                            if (day.isCompleted) LimeAccent.copy(alpha = 0.5f) else PanelBorder
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("training_day_${day.dayNumber}")
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Icon(
                                imageVector = if (day.isCompleted) {
                                    Icons.Rounded.CheckCircle
                                } else {
                                    Icons.Rounded.RadioButtonUnchecked
                                },
                                contentDescription = stringResource(
                                    if (day.isCompleted) R.string.label_completed else R.string.label_mark_complete
                                ),
                                tint = if (day.isCompleted) LimeAccent else TextMuted
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = stringResource(
                                        R.string.home_training_day_title,
                                        day.dayNumber,
                                        stringResource(trainingDayTitleRes(day.dayNumber))
                                    ),
                                    style = MaterialTheme.typography.titleSmall,
                                    color = TextPrimary
                                )
                                Text(
                                    text = stringResource(
                                        R.string.home_training_day_meta,
                                        day.targetDurationMinutes,
                                        stringResource(trainingDayFocusRes(day.dayNumber)),
                                        stringResource(trainingDayTipRes(day.dayNumber))
                                    ),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = TextSecondary
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
