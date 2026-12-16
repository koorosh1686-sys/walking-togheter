package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.TrendingUp
import androidx.compose.material.icons.rounded.EmojiEvents
import androidx.compose.material.icons.rounded.Landscape
import androidx.compose.material.icons.rounded.MilitaryTech
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.TabRowDefaults
import androidx.compose.material3.TabRowDefaults.tabIndicatorOffset
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.domain.model.LeaderboardCategory
import com.example.domain.model.LeaderboardEntry
import com.example.domain.model.LivePublicRace
import com.example.domain.model.UserProfile
import com.example.tracking.LiveTrackingState
import com.example.tracking.TrackingLifecycleState
import com.example.ui.components.FitnessPanelCard
import com.example.ui.components.WalkingTogetherTopBar
import com.example.ui.theme.CharcoalElevated
import com.example.ui.theme.CharcoalPanel
import com.example.ui.theme.LimeAccent
import com.example.ui.theme.LimeAccentMuted
import com.example.ui.theme.MedalBronze
import com.example.ui.theme.MedalGold
import com.example.ui.theme.MedalSilver
import com.example.ui.theme.OnLimeDark
import com.example.ui.theme.PanelBorder
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary

@Composable
fun LeaderboardScreen(
    userProfile: UserProfile,
    selectedCategory: LeaderboardCategory,
    entries: List<LeaderboardEntry>,
    livePublicRaces: List<LivePublicRace>,
    trackingState: LiveTrackingState,
    onSelectCategory: (LeaderboardCategory) -> Unit,
    onNavigateToProfile: () -> Unit,
    onNavigateToCreateRace: () -> Unit,
    onResumeActiveRace: () -> Unit,
    modifier: Modifier = Modifier
) {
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
                    onLiveBadgeClick = { if (hasActiveRace) onResumeActiveRace() }
                )
            }

            item {
                Text(
                    text = "Every step counts. Together.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = TextSecondary,
                    modifier = Modifier.padding(horizontal = 20.dp)
                )
            }

            // Live Races Section
            item {
                Column(
                    modifier = Modifier.padding(horizontal = 20.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = "LIVE RACES",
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

                    FitnessPanelCard {
                        livePublicRaces.forEachIndexed { idx, race ->
                            if (idx > 0) {
                                HorizontalDivider(
                                    color = PanelBorder,
                                    modifier = Modifier.padding(vertical = 12.dp)
                                )
                            }
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                    modifier = Modifier.weight(1f)
                                ) {
                                    AvatarCircle(race.participantA.take(1))
                                    Column {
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
                                                text = "VS",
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
                                            text = "${"%.2f".format(race.distanceAKm)} km • ${race.modeLabel} • In Progress",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = TextSecondary
                                        )
                                    }
                                }

                                Surface(
                                    onClick = onNavigateToCreateRace,
                                    shape = RoundedCornerShape(50),
                                    color = LimeAccent
                                ) {
                                    Text(
                                        text = "LIVE",
                                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                        color = OnLimeDark,
                                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // Leaderboard Tabs
            item {
                Column(
                    modifier = Modifier.padding(horizontal = 20.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = "LEADERBOARD",
                        style = MaterialTheme.typography.labelMedium,
                        color = TextSecondary
                    )

                    val categories = LeaderboardCategory.entries
                    val selectedIndex = categories.indexOf(selectedCategory)

                    TabRow(
                        selectedTabIndex = selectedIndex,
                        containerColor = Color.Transparent,
                        contentColor = LimeAccent,
                        indicator = { tabPositions ->
                            TabRowDefaults.SecondaryIndicator(
                                modifier = Modifier.tabIndicatorOffset(tabPositions[selectedIndex]),
                                color = LimeAccent,
                                height = 2.5.dp
                            )
                        },
                        divider = { HorizontalDivider(color = PanelBorder) }
                    ) {
                        categories.forEach { category ->
                            val isSelected = category == selectedCategory
                            Tab(
                                selected = isSelected,
                                onClick = { onSelectCategory(category) },
                                modifier = Modifier.testTag("leaderboard_tab_${category.name.lowercase()}"),
                                text = {
                                    Text(
                                        text = category.label,
                                        style = MaterialTheme.typography.labelSmall.copy(
                                            fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium
                                        ),
                                        color = if (isSelected) LimeAccent else TextSecondary,
                                        maxLines = 1
                                    )
                                }
                            )
                        }
                    }
                }
            }

            // Ranked List
            itemsIndexed(entries, key = { _, item -> item.id }) { index, entry ->
                val rank = index + 1
                Box(modifier = Modifier.padding(horizontal = 20.dp)) {
                    LeaderboardRowCard(
                        rank = rank,
                        entry = entry,
                        category = selectedCategory
                    )
                }
            }

            // Motivational Footer Banner
            item {
                Box(modifier = Modifier.padding(horizontal = 20.dp)) {
                    FitnessPanelCard {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Star,
                                contentDescription = null,
                                tint = LimeAccent,
                                modifier = Modifier.size(28.dp)
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "Keep walking. Keep climbing.",
                                    style = MaterialTheme.typography.titleSmall,
                                    color = LimeAccent
                                )
                                Text(
                                    text = "Every 10 km unlocks a new level and boosts your rank.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = TextSecondary
                                )
                            }
                            Icon(
                                imageVector = Icons.AutoMirrored.Rounded.TrendingUp,
                                contentDescription = null,
                                tint = LimeAccent,
                                modifier = Modifier.size(24.dp)
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun AvatarCircle(initial: String) {
    Box(
        modifier = Modifier
            .size(36.dp)
            .clip(CircleShape)
            .background(CharcoalElevated)
            .border(1.dp, LimeAccent.copy(alpha = 0.5f), CircleShape),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = initial.uppercase(),
            style = MaterialTheme.typography.labelLarge,
            color = LimeAccent
        )
    }
}

@Composable
private fun LeaderboardRowCard(
    rank: Int,
    entry: LeaderboardEntry,
    category: LeaderboardCategory
) {
    val medalColor = when (rank) {
        1 -> MedalGold
        2 -> MedalSilver
        3 -> MedalBronze
        else -> null
    }

    val containerColor = when {
        entry.isCurrentUser -> LimeAccentMuted.copy(alpha = 0.55f)
        rank == 1 -> LimeAccentMuted.copy(alpha = 0.25f)
        else -> CharcoalPanel
    }

    val borderColor = when {
        entry.isCurrentUser -> LimeAccent
        rank == 1 -> MedalGold.copy(alpha = 0.5f)
        else -> PanelBorder
    }

    Surface(
        shape = RoundedCornerShape(18.dp),
        color = containerColor,
        border = BorderStroke(1.dp, borderColor),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // Rank / Medal indicator
            Box(
                modifier = Modifier.width(34.dp),
                contentAlignment = Alignment.Center
            ) {
                if (medalColor != null) {
                    Box(
                        modifier = Modifier
                            .size(32.dp)
                            .clip(CircleShape)
                            .background(medalColor.copy(alpha = 0.18f))
                            .border(1.5.dp, medalColor, CircleShape),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = "$rank",
                            style = MaterialTheme.typography.labelLarge,
                            color = medalColor
                        )
                    }
                } else {
                    Text(
                        text = "$rank",
                        style = MaterialTheme.typography.titleMedium,
                        color = TextSecondary
                    )
                }
            }

            AvatarCircle(entry.name.take(1))

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Text(
                    text = entry.name,
                    style = MaterialTheme.typography.titleSmall,
                    color = if (entry.isCurrentUser) LimeAccent else TextPrimary
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.EmojiEvents,
                        contentDescription = null,
                        tint = if (rank <= 3) LimeAccent else TextMuted,
                        modifier = Modifier.size(13.dp)
                    )
                    Text(
                        text = "${entry.totalWins} Wins • Lvl ${entry.level}",
                        style = MaterialTheme.typography.bodySmall,
                        color = TextSecondary
                    )
                }
            }

            Column(horizontalAlignment = Alignment.End) {
                val primaryMetric = when (category) {
                    LeaderboardCategory.TOP_DISTANCE -> "${"%.1f".format(entry.totalDistanceKm)} km"
                    LeaderboardCategory.MOST_WINS -> "${entry.totalWins} wins"
                    LeaderboardCategory.HIGHEST_LEVEL -> "Lvl ${entry.level}"
                }
                val subMetric = when (category) {
                    LeaderboardCategory.TOP_DISTANCE -> "Total"
                    LeaderboardCategory.MOST_WINS -> "${"%.1f".format(entry.totalDistanceKm)} km"
                    LeaderboardCategory.HIGHEST_LEVEL -> "${"%.1f".format(entry.totalDistanceKm)} km"
                }
                Text(
                    text = primaryMetric,
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                    color = TextPrimary
                )
                Text(
                    text = subMetric,
                    style = MaterialTheme.typography.bodySmall,
                    color = TextMuted
                )
            }

            if (medalColor != null) {
                Icon(
                    imageVector = Icons.Rounded.MilitaryTech,
                    contentDescription = "Rank $rank tier",
                    tint = medalColor,
                    modifier = Modifier.size(22.dp)
                )
            }
        }
    }
}
