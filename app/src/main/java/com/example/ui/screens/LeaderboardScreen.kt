package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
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
import androidx.compose.material.icons.rounded.CloudOff
import androidx.compose.material.icons.rounded.EmojiEvents
import androidx.compose.material.icons.rounded.MilitaryTech
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
    isLoading: Boolean = false,
    leaderboardError: String? = null,
    liveRacesError: String? = null,
    onRefresh: () -> Unit = {},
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
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = "Every step counts. Together.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = TextSecondary
                    )
                    IconButton(
                        onClick = onRefresh,
                        modifier = Modifier.testTag("leaderboard_refresh_button")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Refresh,
                            contentDescription = "Refresh leaderboards",
                            tint = LimeAccent
                        )
                    }
                }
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
                                .background(if (livePublicRaces.isNotEmpty()) LimeAccent else TextMuted)
                        )
                    }

                    FitnessPanelCard {
                        when {
                            livePublicRaces.isNotEmpty() -> {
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
                                                    Text(race.participantA, style = MaterialTheme.typography.titleSmall, color = TextPrimary)
                                                    Text("VS", style = MaterialTheme.typography.labelSmall, color = LimeAccent)
                                                    Text(race.participantB, style = MaterialTheme.typography.titleSmall, color = TextPrimary)
                                                }
                                                Text(
                                                    text = "${"%.2f".format(race.distanceAKm)} km • ${race.modeLabel}",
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
                            liveRacesError != null -> {
                                Text(
                                    text = liveRacesError,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = TextSecondary
                                )
                            }
                            else -> {
                                Text(
                                    text = "No live public races right now. Start one to compete!",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = TextSecondary
                                )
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

            // States: Loading / Error / Empty / Ranked List
            when {
                isLoading && entries.isEmpty() -> {
                    item {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 28.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            CircularProgressIndicator(color = LimeAccent)
                        }
                    }
                }

                leaderboardError != null -> {
                    item {
                        Box(modifier = Modifier.padding(horizontal = 20.dp)) {
                            FitnessPanelCard {
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(vertical = 14.dp),
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Icon(Icons.Rounded.CloudOff, contentDescription = null, tint = LimeAccent, modifier = Modifier.size(32.dp))
                                    Text("Global Rankings Unavailable", style = MaterialTheme.typography.titleSmall, color = TextPrimary)
                                    Text(leaderboardError, style = MaterialTheme.typography.bodySmall, color = TextSecondary)
                                }
                            }
                        }
                    }
                }

                entries.isEmpty() -> {
                    item {
                        Box(modifier = Modifier.padding(horizontal = 20.dp)) {
                            FitnessPanelCard {
                                Text(
                                    text = "No ranked runners yet. Complete and sync a race to appear on the global leaderboard.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = TextSecondary
                                )
                            }
                        }
                    }
                }

                else -> {
                    itemsIndexed(entries, key = { _, item -> item.id }) { index, entry ->
                        Box(modifier = Modifier.padding(horizontal = 20.dp)) {
                            LeaderboardRowCard(
                                rank = index + 1,
                                entry = entry,
                                category = selectedCategory
                            )
                        }
                    }
                }
            }

            // Footer Banner
            item {
                Box(modifier = Modifier.padding(horizontal = 20.dp)) {
                    FitnessPanelCard {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Icon(Icons.Rounded.Star, contentDescription = null, tint = LimeAccent, modifier = Modifier.size(28.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text("Keep walking. Keep climbing.", style = MaterialTheme.typography.titleSmall, color = LimeAccent)
                                Text("Every 10 km unlocks a new level and boosts your rank.", style = MaterialTheme.typography.bodySmall, color = TextSecondary)
                            }
                            Icon(Icons.AutoMirrored.Rounded.TrendingUp, contentDescription = null, tint = LimeAccent, modifier = Modifier.size(24.dp))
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
        Text(text = initial.uppercase(), style = MaterialTheme.typography.labelLarge, color = LimeAccent)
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
            Box(modifier = Modifier.width(34.dp), contentAlignment = Alignment.Center) {
                if (medalColor != null) {
                    Box(
                        modifier = Modifier
                            .size(32.dp)
                            .clip(CircleShape)
                            .background(medalColor.copy(alpha = 0.18f))
                            .border(1.5.dp, medalColor, CircleShape),
                        contentAlignment = Alignment.Center
                    ) {
                        Text("$rank", style = MaterialTheme.typography.labelLarge, color = medalColor)
                    }
                } else {
                    Text("$rank", style = MaterialTheme.typography.titleMedium, color = TextSecondary)
                }
            }
            AvatarCircle(entry.name.take(1))
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(entry.name, style = MaterialTheme.typography.titleSmall, color = if (entry.isCurrentUser) LimeAccent else TextPrimary)
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Icon(Icons.Rounded.EmojiEvents, contentDescription = null, tint = if (rank <= 3) LimeAccent else TextMuted, modifier = Modifier.size(13.dp))
                    Text("${entry.totalWins} Wins • Lvl ${entry.level}", style = MaterialTheme.typography.bodySmall, color = TextSecondary)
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
                Text(primaryMetric, style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold), color = TextPrimary)
                Text(subMetric, style = MaterialTheme.typography.bodySmall, color = TextMuted)
            }
            if (medalColor != null) {
                Icon(Icons.Rounded.MilitaryTech, contentDescription = "Rank $rank tier", tint = medalColor, modifier = Modifier.size(22.dp))
            }
        }
    }
}
