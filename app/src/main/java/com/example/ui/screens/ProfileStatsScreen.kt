package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.DirectionsRun
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.EmojiEvents
import androidx.compose.material.icons.rounded.Flag
import androidx.compose.material.icons.rounded.LocalFireDepartment
import androidx.compose.material.icons.rounded.PersonOutline
import androidx.compose.material.icons.rounded.Route
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.Verified
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.example.domain.logic.FitnessMetricsCalculator
import com.example.domain.model.AccountMode
import com.example.domain.model.RaceResult
import com.example.domain.model.UserAggregateStats
import com.example.domain.model.UserProfile
import com.example.tracking.LiveTrackingState
import com.example.tracking.TrackingLifecycleState
import com.example.ui.components.AntiCheatStatusBadge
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
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun ProfileStatsScreen(
    userProfile: UserProfile,
    userStats: UserAggregateStats,
    raceHistory: List<RaceResult>,
    trackingState: LiveTrackingState,
    onOpenRaceResult: (RaceResult) -> Unit,
    onUpdateProfile: (String, Float, Float) -> Unit,
    onSignInWithEmail: (String, String) -> Unit,
    onSwitchToGuest: () -> Unit,
    onReplayIntro: () -> Unit,
    onResumeActiveRace: () -> Unit,
    modifier: Modifier = Modifier
) {
    var showEditProfileDialog by remember { mutableStateOf(false) }
    var showAccountSettingsDialog by remember { mutableStateOf(false) }

    val initials = userProfile.displayName
        .split(" ")
        .filter { it.isNotBlank() }
        .take(2)
        .joinToString("") { it.first().uppercase() }
        .ifEmpty { "WT" }

    val hasActiveRace = trackingState.lifecycle == TrackingLifecycleState.ACTIVE ||
        trackingState.lifecycle == TrackingLifecycleState.PAUSED

    val level = userStats.levelProgress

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
                    onAvatarClick = { showEditProfileDialog = true },
                    onLiveBadgeClick = {
                        if (hasActiveRace) onResumeActiveRace() else showAccountSettingsDialog = true
                    }
                )
            }

            // Profile Header
            item {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(16.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(76.dp)
                            .clip(CircleShape)
                            .background(CharcoalElevated)
                            .border(2.5.dp, LimeAccent, CircleShape),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = initials,
                            style = MaterialTheme.typography.displaySmall,
                            color = LimeAccent
                        )
                    }

                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Text(
                                text = userProfile.displayName,
                                style = MaterialTheme.typography.headlineMedium,
                                color = TextPrimary
                            )
                            Icon(
                                imageVector = Icons.Rounded.Verified,
                                contentDescription = "Verified account",
                                tint = LimeAccent,
                                modifier = Modifier.size(18.dp)
                            )
                        }

                        Text(
                            text = "Level ${level.level} • ${
                                if (userProfile.accountMode == AccountMode.EMAIL && !userProfile.email.isNullOrBlank()) {
                                    userProfile.email
                                } else {
                                    "Guest Runner (${userProfile.weightKg.toInt()} kg)"
                                }
                            }",
                            style = MaterialTheme.typography.bodySmall,
                            color = TextSecondary
                        )

                        Surface(
                            shape = RoundedCornerShape(50),
                            color = LimeAccentMuted,
                            border = BorderStroke(1.dp, LimeAccent.copy(alpha = 0.45f))
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Shield,
                                    contentDescription = null,
                                    tint = LimeAccent,
                                    modifier = Modifier.size(14.dp)
                                )
                                Text(
                                    text = "Level ${level.level} • ${userProfile.accountMode.label}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = LimeAccent
                                )
                            }
                        }
                    }
                }
            }

            // 2x2 Stats Grid
            item {
                Column(
                    modifier = Modifier.padding(horizontal = 20.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        ProfileStatBox(
                            icon = Icons.Rounded.Route,
                            label = "Total Distance",
                            value = "${"%.2f".format(userStats.totalDistanceKm)} km",
                            caption = "${userStats.validRacesCount} verified runs",
                            modifier = Modifier.weight(1f)
                        )
                        ProfileStatBox(
                            icon = Icons.Rounded.EmojiEvents,
                            label = "Total Wins",
                            value = "${userStats.totalWins}",
                            caption = "Friend & sprint duels",
                            modifier = Modifier.weight(1f)
                        )
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        ProfileStatBox(
                            icon = Icons.Rounded.LocalFireDepartment,
                            label = "Calories Burned",
                            value = "${userStats.totalCalories.toInt()} kcal",
                            caption = "Est. at ${userProfile.weightKg.toInt()} kg",
                            modifier = Modifier.weight(1f)
                        )
                        ProfileStatBox(
                            icon = Icons.Rounded.Flag,
                            label = "Races Completed",
                            value = "${userStats.totalRacesCompleted}",
                            caption = "All modes combined",
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }

            // Level Progress Card
            item {
                Box(modifier = Modifier.padding(horizontal = 20.dp)) {
                    FitnessPanelCard {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "Level Progress",
                                style = MaterialTheme.typography.titleMedium,
                                color = TextPrimary
                            )
                            Text(
                                text = "${"%.1f".format(level.totalDistanceKm)} km / ${"%.0f".format(level.nextLevelTargetKm)} km",
                                style = MaterialTheme.typography.labelLarge,
                                color = LimeAccent
                            )
                        }

                        Spacer(modifier = Modifier.height(12.dp))

                        LinearProgressIndicator(
                            progress = { level.progressFraction },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(10.dp)
                                .clip(RoundedCornerShape(50)),
                            color = LimeAccent,
                            trackColor = CharcoalElevated
                        )

                        Spacer(modifier = Modifier.height(8.dp))

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = "${"%.0f".format(level.currentLevelStartKm)} km",
                                style = MaterialTheme.typography.bodySmall,
                                color = TextMuted
                            )
                            Text(
                                text = "Level ${level.level}",
                                style = MaterialTheme.typography.labelSmall,
                                color = LimeAccent
                            )
                            Text(
                                text = "Level ${level.level + 1}",
                                style = MaterialTheme.typography.bodySmall,
                                color = TextSecondary
                            )
                        }

                        Spacer(modifier = Modifier.height(10.dp))
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Star,
                                contentDescription = null,
                                tint = LimeAccent,
                                modifier = Modifier.size(16.dp)
                            )
                            Text(
                                text = "Every 10 km = Next Level",
                                style = MaterialTheme.typography.bodySmall,
                                color = TextSecondary
                            )
                        }
                    }
                }
            }

            // Recent Activity (Saved Race Results + Anti-Cheat Badges)
            item {
                Box(modifier = Modifier.padding(horizontal = 20.dp)) {
                    FitnessPanelCard {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "Recent Activity",
                                style = MaterialTheme.typography.titleMedium,
                                color = TextPrimary
                            )
                            Text(
                                text = "${raceHistory.size} saved",
                                style = MaterialTheme.typography.labelMedium,
                                color = LimeAccent
                            )
                        }

                        Spacer(modifier = Modifier.height(10.dp))

                        if (raceHistory.isEmpty()) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 18.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Rounded.DirectionsRun,
                                    contentDescription = null,
                                    tint = TextMuted,
                                    modifier = Modifier.size(32.dp)
                                )
                                Text(
                                    text = "No races or solo runs recorded yet.",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = TextSecondary
                                )
                                Text(
                                    text = "Start a Sprint, 24h Endurance, or Solo Run to track distance and earn levels.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = TextMuted
                                )
                            }
                        } else {
                            val dateFormatter = remember {
                                SimpleDateFormat("MMM d, HH:mm", Locale.getDefault())
                            }
                            raceHistory.forEachIndexed { idx, race ->
                                if (idx > 0) {
                                    HorizontalDivider(
                                        color = PanelBorder,
                                        modifier = Modifier.padding(vertical = 10.dp)
                                    )
                                }
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable { onOpenRaceResult(race) }
                                        .padding(vertical = 4.dp)
                                        .testTag("history_item_${race.id}"),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(40.dp)
                                            .clip(CircleShape)
                                            .background(CharcoalElevated),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Icon(
                                            imageVector = if (race.didWin == true) {
                                                Icons.Rounded.EmojiEvents
                                            } else {
                                                Icons.AutoMirrored.Rounded.DirectionsRun
                                            },
                                            contentDescription = null,
                                            tint = LimeAccent,
                                            modifier = Modifier.size(20.dp)
                                        )
                                    }

                                    Column(
                                        modifier = Modifier.weight(1f),
                                        verticalArrangement = Arrangement.spacedBy(3.dp)
                                    ) {
                                        Text(
                                            text = race.title,
                                            style = MaterialTheme.typography.titleSmall,
                                            color = TextPrimary
                                        )
                                        Text(
                                            text = "${"%.2f".format(race.distanceKm)} km • ${
                                                FitnessMetricsCalculator.formatDuration(race.elapsedSeconds)
                                            } • ${race.caloriesBurned.toInt()} kcal",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = TextSecondary
                                        )
                                        AntiCheatStatusBadge(
                                            status = race.antiCheatStatus,
                                            score = race.suspicionScore
                                        )
                                    }

                                    Column(horizontalAlignment = Alignment.End) {
                                        if (race.didWin != null) {
                                            Text(
                                                text = if (race.didWin) "Won" else "Completed",
                                                style = MaterialTheme.typography.labelMedium,
                                                color = if (race.didWin) LimeAccent else TextSecondary
                                            )
                                        }
                                        Text(
                                            text = dateFormatter.format(Date(race.timestampMs)),
                                            style = MaterialTheme.typography.bodySmall,
                                            color = TextMuted
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // Bottom Action Buttons: Settings / Account + Edit Profile
            item {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    OutlinedButton(
                        onClick = { showAccountSettingsDialog = true },
                        modifier = Modifier
                            .weight(1f)
                            .height(50.dp)
                            .testTag("profile_settings_button"),
                        shape = RoundedCornerShape(14.dp),
                        border = BorderStroke(1.dp, PanelBorder),
                        colors = ButtonDefaults.outlinedButtonColors(
                            containerColor = CharcoalPanel,
                            contentColor = LimeAccent
                        )
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Settings,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Account & Settings", maxLines = 1)
                    }

                    Button(
                        onClick = { showEditProfileDialog = true },
                        modifier = Modifier
                            .weight(1f)
                            .height(50.dp)
                            .testTag("profile_edit_button"),
                        shape = RoundedCornerShape(14.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = LimeAccent,
                            contentColor = OnLimeDark
                        )
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Edit,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Edit Profile", maxLines = 1)
                    }
                }
            }
        }
    }

    if (showEditProfileDialog) {
        EditProfileDialog(
            profile = userProfile,
            onDismiss = { showEditProfileDialog = false },
            onSave = { name, weight, goal ->
                onUpdateProfile(name, weight, goal)
                showEditProfileDialog = false
            }
        )
    }

    if (showAccountSettingsDialog) {
        AccountModeDialog(
            profile = userProfile,
            onDismiss = { showAccountSettingsDialog = false },
            onSignInEmail = { email, name ->
                onSignInWithEmail(email, name)
                showAccountSettingsDialog = false
            },
            onSwitchToGuest = {
                onSwitchToGuest()
                showAccountSettingsDialog = false
            },
            onReplayIntro = {
                showAccountSettingsDialog = false
                onReplayIntro()
            }
        )
    }
}

@Composable
private fun ProfileStatBox(
    icon: ImageVector,
    label: String,
    value: String,
    caption: String,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(18.dp),
        color = CharcoalPanel,
        border = BorderStroke(1.dp, PanelBorder)
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = LimeAccent,
                    modifier = Modifier.size(18.dp)
                )
                Text(
                    text = label,
                    style = MaterialTheme.typography.bodySmall,
                    color = TextSecondary
                )
            }
            Text(
                text = value,
                style = MetricCardStyle,
                color = TextPrimary
            )
            Text(
                text = caption,
                style = MaterialTheme.typography.bodySmall,
                color = LimeAccent
            )
        }
    }
}

@Composable
private fun EditProfileDialog(
    profile: UserProfile,
    onDismiss: () -> Unit,
    onSave: (String, Float, Float) -> Unit
) {
    var name by remember { mutableStateOf(profile.displayName) }
    var weightText by remember { mutableStateOf(profile.weightKg.toInt().toString()) }
    var goalText by remember { mutableStateOf(profile.dailyGoalKm.toInt().toString()) }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = CharcoalPanel,
        title = { Text("Edit Runner Profile", color = TextPrimary) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("Display Name") },
                    singleLine = true,
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = LimeAccent,
                        unfocusedBorderColor = PanelBorder,
                        focusedTextColor = TextPrimary,
                        unfocusedTextColor = TextPrimary
                    )
                )
                OutlinedTextField(
                    value = weightText,
                    onValueChange = { weightText = it.filter { ch -> ch.isDigit() } },
                    label = { Text("Body Weight (kg, default 70)") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = LimeAccent,
                        unfocusedBorderColor = PanelBorder,
                        focusedTextColor = TextPrimary,
                        unfocusedTextColor = TextPrimary
                    )
                )
                OutlinedTextField(
                    value = goalText,
                    onValueChange = { goalText = it.filter { ch -> ch.isDigit() } },
                    label = { Text("Daily Goal (km)") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = LimeAccent,
                        unfocusedBorderColor = PanelBorder,
                        focusedTextColor = TextPrimary,
                        unfocusedTextColor = TextPrimary
                    )
                )
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val weight = weightText.toFloatOrNull() ?: 70f
                    val goal = goalText.toFloatOrNull() ?: 5f
                    onSave(name, weight, goal)
                },
                colors = ButtonDefaults.buttonColors(
                    containerColor = LimeAccent,
                    contentColor = OnLimeDark
                )
            ) {
                Text("Save")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel", color = TextSecondary)
            }
        }
    )
}

@Composable
private fun AccountModeDialog(
    profile: UserProfile,
    onDismiss: () -> Unit,
    onSignInEmail: (String, String) -> Unit,
    onSwitchToGuest: () -> Unit,
    onReplayIntro: () -> Unit
) {
    var email by remember { mutableStateOf(profile.email ?: "") }
    var name by remember { mutableStateOf(profile.displayName) }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = CharcoalPanel,
        title = {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.PersonOutline,
                    contentDescription = null,
                    tint = LimeAccent
                )
                Text("Account Mode", color = TextPrimary)
            }
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = "Currently using ${profile.accountMode.label}. Sign in with your email to prepare your profile for cloud sync, or stay in Guest Mode.",
                    style = MaterialTheme.typography.bodySmall,
                    color = TextSecondary
                )
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("Display Name") },
                    singleLine = true,
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = LimeAccent,
                        unfocusedBorderColor = PanelBorder,
                        focusedTextColor = TextPrimary,
                        unfocusedTextColor = TextPrimary
                    )
                )
                OutlinedTextField(
                    value = email,
                    onValueChange = { email = it },
                    label = { Text("Email Address") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = LimeAccent,
                        unfocusedBorderColor = PanelBorder,
                        focusedTextColor = TextPrimary,
                        unfocusedTextColor = TextPrimary
                    )
                )
                TextButton(
                    onClick = onReplayIntro,
                    modifier = Modifier.testTag("replay_intro_button")
                ) {
                    Text("Replay Intro & Sign Up Screen", color = LimeAccent)
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    if (email.contains("@")) {
                        onSignInEmail(email, name)
                    }
                },
                enabled = email.contains("@"),
                colors = ButtonDefaults.buttonColors(
                    containerColor = LimeAccent,
                    contentColor = OnLimeDark
                )
            ) {
                Text("Save Email Account")
            }
        },
        dismissButton = {
            Row {
                if (profile.accountMode == AccountMode.EMAIL) {
                    TextButton(onClick = onSwitchToGuest) {
                        Text("Use Guest", color = TextSecondary)
                    }
                }
                TextButton(onClick = onDismiss) {
                    Text("Close", color = TextSecondary)
                }
            }
        }
    )
}
