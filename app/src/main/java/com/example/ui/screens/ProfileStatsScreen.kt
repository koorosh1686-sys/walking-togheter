package com.example.ui.screens

import android.content.Intent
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
import androidx.compose.material.icons.automirrored.rounded.Logout
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DeleteForever
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.EmojiEvents
import androidx.compose.material.icons.rounded.Flag
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material.icons.rounded.LocalFireDepartment
import androidx.compose.material.icons.rounded.MarkEmailRead
import androidx.compose.material.icons.rounded.PersonOutline
import androidx.compose.material.icons.rounded.Route
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Share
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
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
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
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.domain.model.AccountMode
import com.example.domain.model.AuthActionState
import com.example.domain.model.RaceResult
import com.example.domain.model.UserAggregateStats
import com.example.domain.model.UserProfile
import com.example.i18n.AppLanguage
import com.example.i18n.LocalAppLanguage
import com.example.i18n.LocaleManager
import com.example.tracking.LiveTrackingState
import com.example.tracking.TrackingLifecycleState
import com.example.ui.components.AntiCheatStatusBadge
import com.example.ui.components.FitnessPanelCard
import com.example.ui.components.LanguagePickerDialog
import com.example.ui.components.UserAvatar
import com.example.ui.components.WalkingTogetherTopBar
import com.example.ui.theme.CharcoalElevated
import com.example.ui.theme.CharcoalPanel
import com.example.ui.theme.LimeAccent
import com.example.ui.theme.LimeAccentMuted
import com.example.ui.theme.MetricCardStyle
import com.example.ui.theme.OnLimeDark
import com.example.ui.theme.PanelBorder
import com.example.ui.theme.StatusInvalid
import com.example.ui.theme.StatusValid
import com.example.ui.theme.StatusWarning
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary

@Composable
fun ProfileStatsScreen(
    userProfile: UserProfile,
    userStats: UserAggregateStats,
    raceHistory: List<RaceResult>,
    trackingState: LiveTrackingState,
    authState: AuthActionState = AuthActionState(),
    isBackendConfigured: Boolean = false,
    onOpenRaceResult: (RaceResult) -> Unit,
    onUpdateProfile: (displayName: String, weightKg: Float, dailyGoalKm: Float, bio: String?) -> Unit,
    onNavigateToSignIn: () -> Unit,
    onSendVerificationEmail: () -> Unit,
    onConfirmVerificationCode: (String) -> Unit = {},
    onRefreshVerificationStatus: () -> Unit,
    onSendPasswordReset: (String) -> Unit,
    onSignOut: () -> Unit,
    onDeleteAccount: () -> Unit,
    onReplayIntro: () -> Unit,
    onResumeActiveRace: () -> Unit,
    currentLanguage: AppLanguage = AppLanguage.ENGLISH,
    onSelectLanguage: (AppLanguage) -> Unit = {},
    modifier: Modifier = Modifier,
    onUpdateProfileExtended: ((displayName: String, weightKg: Float, dailyGoalKm: Float, bio: String?, username: String?, showOnlineStatus: Boolean?, showLastSeen: Boolean?) -> Unit)? = null
) {
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    val language = LocalAppLanguage.current
    val unitKm = stringResource(R.string.unit_km)
    val unitKcal = stringResource(R.string.unit_kcal)
    var showEditProfileDialog by remember { mutableStateOf(false) }
    var showAccountSettingsDialog by remember { mutableStateOf(false) }
    var showDeleteConfirmDialog by remember { mutableStateOf(false) }
    var showLanguagePickerDialog by remember { mutableStateOf(false) }
    var showVerifyCodeDialog by remember { mutableStateOf(false) }

    val initials = userProfile.displayName
        .split(" ")
        .filter { it.isNotBlank() }
        .take(2)
        .joinToString("") { it.first().uppercase() }
        .ifEmpty { "WT" }

    val hasActiveRace = trackingState.lifecycle == TrackingLifecycleState.ACTIVE ||
        trackingState.lifecycle == TrackingLifecycleState.PAUSED

    val level = userStats.levelProgress
    val isSignedIn = userProfile.accountMode == AccountMode.EMAIL && !userProfile.email.isNullOrBlank()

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
                    UserAvatar(
                        displayName = userProfile.displayName,
                        size = 76.dp,
                        borderColor = LimeAccent
                    )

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
                            if (isSignedIn && userProfile.emailVerified) {
                                Icon(
                                    imageVector = Icons.Rounded.Verified,
                                    contentDescription = stringResource(R.string.profile_verified_email_cd),
                                    tint = LimeAccent,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }

                        if (!userProfile.username.isNullOrBlank()) {
                            Text(
                                text = "@${userProfile.username}",
                                style = MaterialTheme.typography.labelMedium,
                                color = LimeAccent
                            )
                        }

                        Text(
                            text = if (isSignedIn) {
                                userProfile.email.orEmpty()
                            } else {
                                stringResource(
                                    R.string.profile_guest_label,
                                    LocaleManager.formatInteger(userProfile.weightKg.toInt(), language)
                                )
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = TextSecondary
                        )

                        if (!userProfile.bio.isNullOrBlank()) {
                            Text(
                                text = userProfile.bio,
                                style = MaterialTheme.typography.bodySmall,
                                color = TextMuted
                            )
                        }

                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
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
                                        text = stringResource(
                                            R.string.profile_level_badge,
                                            LocaleManager.formatInteger(level.level, language)
                                        ),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = LimeAccent
                                    )
                                }
                            }

                            if (!userProfile.friendCode.isNullOrBlank()) {
                                val code = userProfile.friendCode
                                Surface(
                                    onClick = { clipboard.setText(AnnotatedString(code)) },
                                    shape = RoundedCornerShape(50),
                                    color = CharcoalElevated,
                                    border = BorderStroke(1.dp, PanelBorder)
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                                    ) {
                                        Text(
                                            text = code,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = TextSecondary
                                        )
                                        Icon(
                                            imageVector = Icons.Rounded.ContentCopy,
                                            contentDescription = stringResource(R.string.action_copy),
                                            tint = LimeAccent,
                                            modifier = Modifier.size(12.dp)
                                        )
                                    }
                                }
                                Surface(
                                    onClick = {
                                        val share = Intent(Intent.ACTION_SEND).apply {
                                            type = "text/plain"
                                            putExtra(Intent.EXTRA_TEXT, code)
                                        }
                                        runCatching {
                                            context.startActivity(Intent.createChooser(share, code))
                                        }
                                    },
                                    shape = CircleShape,
                                    color = CharcoalElevated,
                                    border = BorderStroke(1.dp, PanelBorder)
                                ) {
                                    Box(modifier = Modifier.padding(5.dp)) {
                                        Icon(
                                            imageVector = Icons.Rounded.Share,
                                            contentDescription = stringResource(R.string.action_share),
                                            tint = LimeAccent,
                                            modifier = Modifier.size(12.dp)
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // Auth status / feedback banner
            val hasAuthError = authState.errorResId != null || authState.errorMessage != null
            val hasAuthInfo = authState.infoResId != null || authState.infoMessage != null
            if (hasAuthInfo || hasAuthError) {
                item {
                    val resolvedErrorText = when {
                        authState.errorResId != null && authState.messageArg != null ->
                            stringResource(authState.errorResId, authState.messageArg)
                        authState.errorResId != null -> stringResource(authState.errorResId)
                        else -> authState.errorMessage
                    }
                    val resolvedInfoText = when {
                        authState.infoResId != null && authState.messageArg != null ->
                            stringResource(authState.infoResId, authState.messageArg)
                        authState.infoResId != null -> stringResource(authState.infoResId)
                        else -> authState.infoMessage
                    }
                    val isError = resolvedErrorText != null
                    val tint = if (isError) StatusInvalid else StatusValid
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = tint.copy(alpha = 0.14f),
                        border = BorderStroke(1.dp, tint.copy(alpha = 0.45f)),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 20.dp)
                    ) {
                        Text(
                            text = resolvedErrorText ?: resolvedInfoText.orEmpty(),
                            style = MaterialTheme.typography.bodySmall,
                            color = tint,
                            modifier = Modifier.padding(12.dp)
                        )
                    }
                }
            }

            // Unverified Email Reminder Banner
            if (isSignedIn && !userProfile.emailVerified) {
                item {
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = StatusWarning.copy(alpha = 0.12f),
                        border = BorderStroke(1.dp, StatusWarning.copy(alpha = 0.5f)),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 20.dp)
                    ) {
                        Column(
                            modifier = Modifier.padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Icon(Icons.Rounded.MarkEmailRead, contentDescription = null, tint = StatusWarning)
                                Text(stringResource(R.string.profile_verify_email_banner), color = TextPrimary, fontWeight = FontWeight.SemiBold)
                            }
                            @OptIn(ExperimentalLayoutApi::class)
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                OutlinedButton(
                                    onClick = onSendVerificationEmail,
                                    border = BorderStroke(1.dp, StatusWarning)
                                ) {
                                    Text(stringResource(R.string.profile_resend_email), color = StatusWarning, maxLines = 1)
                                }
                                TextButton(onClick = { showVerifyCodeDialog = true }) {
                                    Text(stringResource(R.string.profile_verify_enter_code), color = LimeAccent, maxLines = 1)
                                }
                                TextButton(onClick = onRefreshVerificationStatus) {
                                    Text(stringResource(R.string.profile_i_verified), color = TextSecondary, maxLines = 1)
                                }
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
                            label = stringResource(R.string.profile_stat_distance),
                            value = "${LocaleManager.formatDecimal(userStats.totalDistanceKm, 2, language)} $unitKm",
                            caption = stringResource(
                                R.string.profile_stat_verified_runs,
                                LocaleManager.formatInteger(userStats.validRacesCount, language)
                            ),
                            modifier = Modifier.weight(1f)
                        )
                        ProfileStatBox(
                            icon = Icons.Rounded.EmojiEvents,
                            label = stringResource(R.string.profile_stat_wins),
                            value = LocaleManager.formatInteger(userStats.totalWins, language),
                            caption = stringResource(R.string.profile_stat_wins_caption),
                            modifier = Modifier.weight(1f)
                        )
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        ProfileStatBox(
                            icon = Icons.Rounded.LocalFireDepartment,
                            label = stringResource(R.string.profile_stat_calories),
                            value = "${LocaleManager.formatInteger(userStats.totalCalories.toInt(), language)} $unitKcal",
                            caption = stringResource(
                                R.string.profile_stat_calories_caption,
                                LocaleManager.formatInteger(userProfile.weightKg.toInt(), language)
                            ),
                            modifier = Modifier.weight(1f)
                        )
                        ProfileStatBox(
                            icon = Icons.Rounded.Flag,
                            label = stringResource(R.string.profile_stat_completed),
                            value = LocaleManager.formatInteger(userStats.totalRacesCompleted, language),
                            caption = stringResource(
                                if (isBackendConfigured) R.string.profile_stat_cloud_ready else R.string.profile_stat_local_only
                            ),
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
                            Text(stringResource(R.string.profile_level_progress), style = MaterialTheme.typography.titleMedium, color = TextPrimary)
                            Text(
                                text = "${LocaleManager.formatDecimal(level.totalDistanceKm, 1, language)} $unitKm / ${LocaleManager.formatDecimal(level.nextLevelTargetKm, 0, language)} $unitKm",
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
                            Text("${LocaleManager.formatDecimal(level.currentLevelStartKm, 0, language)} $unitKm", style = MaterialTheme.typography.bodySmall, color = TextMuted)
                            Text(
                                stringResource(R.string.profile_level_badge, LocaleManager.formatInteger(level.level, language)),
                                style = MaterialTheme.typography.labelSmall,
                                color = LimeAccent
                            )
                            Text(
                                stringResource(R.string.profile_level_badge, LocaleManager.formatInteger(level.level + 1, language)),
                                style = MaterialTheme.typography.bodySmall,
                                color = TextSecondary
                            )
                        }
                        Spacer(modifier = Modifier.height(10.dp))
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            Icon(Icons.Rounded.Star, contentDescription = null, tint = LimeAccent, modifier = Modifier.size(16.dp))
                            Text(stringResource(R.string.profile_level_rule), style = MaterialTheme.typography.bodySmall, color = TextSecondary)
                        }
                    }
                }
            }

            // Language Quick Row
            item {
                Box(modifier = Modifier.padding(horizontal = 20.dp)) {
                    FitnessPanelCard(
                        onClick = { showLanguagePickerDialog = true },
                        modifier = Modifier.testTag("profile_language_row")
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Language,
                                    contentDescription = stringResource(R.string.language_button_cd),
                                    tint = LimeAccent,
                                    modifier = Modifier.size(22.dp)
                                )
                                Column {
                                    Text(
                                        text = stringResource(R.string.language_label),
                                        style = MaterialTheme.typography.titleSmall,
                                        color = TextPrimary
                                    )
                                    Text(
                                        text = currentLanguage.englishName,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = TextSecondary
                                    )
                                }
                            }
                            Surface(
                                shape = RoundedCornerShape(50),
                                color = LimeAccentMuted,
                                border = BorderStroke(1.dp, LimeAccent.copy(alpha = 0.45f))
                            ) {
                                Text(
                                    text = currentLanguage.nativeName,
                                    style = MaterialTheme.typography.labelMedium,
                                    color = LimeAccent,
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                                )
                            }
                        }
                    }
                }
            }

            // Recent Activity
            item {
                Box(modifier = Modifier.padding(horizontal = 20.dp)) {
                    FitnessPanelCard {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(stringResource(R.string.profile_recent_activity), style = MaterialTheme.typography.titleMedium, color = TextPrimary)
                            Text(
                                stringResource(R.string.profile_saved_count, LocaleManager.formatInteger(raceHistory.size, language)),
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
                                Icon(Icons.AutoMirrored.Rounded.DirectionsRun, contentDescription = null, tint = TextMuted, modifier = Modifier.size(32.dp))
                                Text(stringResource(R.string.profile_empty_history), style = MaterialTheme.typography.bodyMedium, color = TextSecondary)
                                Text(stringResource(R.string.profile_empty_history_sub), style = MaterialTheme.typography.bodySmall, color = TextMuted)
                            }
                        } else {
                            raceHistory.forEachIndexed { idx, race ->
                                if (idx > 0) {
                                    HorizontalDivider(color = PanelBorder, modifier = Modifier.padding(vertical = 10.dp))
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
                                            imageVector = if (race.didWin == true) Icons.Rounded.EmojiEvents else Icons.AutoMirrored.Rounded.DirectionsRun,
                                            contentDescription = null,
                                            tint = LimeAccent,
                                            modifier = Modifier.size(20.dp)
                                        )
                                    }
                                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                        Text(race.title, style = MaterialTheme.typography.titleSmall, color = TextPrimary)
                                        Text(
                                            text = "${LocaleManager.formatDecimal(race.distanceKm, 2, language)} $unitKm • ${LocaleManager.formatTimer(race.elapsedSeconds, language)} • ${LocaleManager.formatInteger(race.caloriesBurned.toInt(), language)} $unitKcal",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = TextSecondary
                                        )
                                        AntiCheatStatusBadge(status = race.antiCheatStatus, score = race.suspicionScore)
                                    }
                                    Column(horizontalAlignment = Alignment.End) {
                                        if (race.didWin != null) {
                                            Text(
                                                text = stringResource(if (race.didWin) R.string.label_won else R.string.label_completed),
                                                style = MaterialTheme.typography.labelMedium,
                                                color = if (race.didWin) LimeAccent else TextSecondary
                                            )
                                        }
                                        Text(LocaleManager.formatDateTime(race.timestampMs, language), style = MaterialTheme.typography.bodySmall, color = TextMuted)
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // Action Buttons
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
                        colors = ButtonDefaults.outlinedButtonColors(containerColor = CharcoalPanel, contentColor = LimeAccent)
                    ) {
                        Icon(Icons.Rounded.Settings, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(stringResource(R.string.profile_btn_account), maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                    }
                    Button(
                        onClick = { showEditProfileDialog = true },
                        modifier = Modifier
                            .weight(1f)
                            .height(50.dp)
                            .testTag("profile_edit_button"),
                        shape = RoundedCornerShape(14.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = LimeAccent, contentColor = OnLimeDark)
                    ) {
                        Icon(Icons.Rounded.Edit, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(stringResource(R.string.profile_btn_edit), maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                    }
                }
            }
        }
    }

    if (showLanguagePickerDialog) {
        LanguagePickerDialog(
            currentLanguage = currentLanguage,
            onSelectLanguage = onSelectLanguage,
            onDismiss = { showLanguagePickerDialog = false }
        )
    }

    if (showVerifyCodeDialog) {
        var code by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showVerifyCodeDialog = false },
            containerColor = CharcoalPanel,
            title = { Text(stringResource(R.string.profile_verify_code_title), color = TextPrimary) },
            text = {
                OutlinedTextField(
                    value = code,
                    onValueChange = { code = it.filter(Char::isDigit).take(6) },
                    label = { Text(stringResource(R.string.auth_reset_code_label)) },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = LimeAccent,
                        unfocusedBorderColor = PanelBorder,
                        focusedTextColor = TextPrimary,
                        unfocusedTextColor = TextPrimary
                    )
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        onConfirmVerificationCode(code.trim())
                        showVerifyCodeDialog = false
                    },
                    enabled = code.trim().length == 6,
                    colors = ButtonDefaults.buttonColors(containerColor = LimeAccent, contentColor = OnLimeDark)
                ) {
                    Text(stringResource(R.string.action_save), fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { showVerifyCodeDialog = false }) {
                    Text(stringResource(R.string.action_cancel), color = TextSecondary)
                }
            }
        )
    }

    if (showEditProfileDialog) {
        EditProfileDialog(
            profile = userProfile,
            isSignedIn = isSignedIn,
            onDismiss = { showEditProfileDialog = false },
            onSave = { name, weight, goal, bio, username, showOnline, showLastSeen ->
                if (onUpdateProfileExtended != null) {
                    onUpdateProfileExtended(name, weight, goal, bio, username, showOnline, showLastSeen)
                } else {
                    onUpdateProfile(name, weight, goal, bio)
                }
                showEditProfileDialog = false
            }
        )
    }

    if (showAccountSettingsDialog) {
        AccountSettingsDialog(
            profile = userProfile,
            isSignedIn = isSignedIn,
            isBackendConfigured = isBackendConfigured,
            currentLanguage = currentLanguage,
            onOpenLanguagePicker = {
                showAccountSettingsDialog = false
                showLanguagePickerDialog = true
            },
            onDismiss = { showAccountSettingsDialog = false },
            onNavigateToSignIn = {
                showAccountSettingsDialog = false
                onNavigateToSignIn()
            },
            onSendPasswordReset = {
                userProfile.email?.let(onSendPasswordReset)
                showAccountSettingsDialog = false
            },
            onSignOut = {
                showAccountSettingsDialog = false
                onSignOut()
            },
            onRequestDeleteAccount = {
                showAccountSettingsDialog = false
                showDeleteConfirmDialog = true
            },
            onReplayIntro = {
                showAccountSettingsDialog = false
                onReplayIntro()
            }
        )
    }

    if (showDeleteConfirmDialog) {
        AlertDialog(
            onDismissRequest = { showDeleteConfirmDialog = false },
            containerColor = CharcoalPanel,
            title = { Text(stringResource(R.string.profile_delete_title), color = StatusInvalid) },
            text = {
                Text(
                    text = stringResource(R.string.profile_delete_desc),
                    style = MaterialTheme.typography.bodySmall,
                    color = TextSecondary
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        showDeleteConfirmDialog = false
                        onDeleteAccount()
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = StatusInvalid, contentColor = TextPrimary)
                ) {
                    Text(stringResource(R.string.profile_delete_confirm), fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { showDeleteConfirmDialog = false }) {
                    Text(stringResource(R.string.action_cancel), color = TextSecondary)
                }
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
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Icon(icon, contentDescription = null, tint = LimeAccent, modifier = Modifier.size(18.dp))
                Text(label, style = MaterialTheme.typography.bodySmall, color = TextSecondary)
            }
            Text(value, style = MetricCardStyle, color = TextPrimary)
            Text(caption, style = MaterialTheme.typography.bodySmall, color = LimeAccent)
        }
    }
}

@Composable
private fun EditProfileDialog(
    profile: UserProfile,
    isSignedIn: Boolean,
    onDismiss: () -> Unit,
    onSave: (String, Float, Float, String?, String?, Boolean?, Boolean?) -> Unit
) {
    var name by remember { mutableStateOf(profile.displayName) }
    var username by remember { mutableStateOf(profile.username.orEmpty()) }
    var bio by remember { mutableStateOf(profile.bio.orEmpty()) }
    var weightText by remember { mutableStateOf(profile.weightKg.toInt().toString()) }
    var goalText by remember { mutableStateOf(profile.dailyGoalKm.toInt().toString()) }
    var showOnline by remember { mutableStateOf(profile.showOnlineStatus) }
    var showLastSeen by remember { mutableStateOf(profile.showLastSeen) }

    val fieldColors = OutlinedTextFieldDefaults.colors(
        focusedBorderColor = LimeAccent,
        unfocusedBorderColor = PanelBorder,
        focusedTextColor = TextPrimary,
        unfocusedTextColor = TextPrimary
    )

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = CharcoalPanel,
        title = { Text(stringResource(R.string.profile_edit_title), color = TextPrimary) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(value = name, onValueChange = { name = it }, label = { Text(stringResource(R.string.profile_edit_display_name)) }, singleLine = true, colors = fieldColors)
                if (isSignedIn) {
                    OutlinedTextField(
                        value = username,
                        onValueChange = { raw ->
                            username = raw.lowercase().filter { it.isLetterOrDigit() || it == '_' || it == '.' }.take(30)
                        },
                        label = { Text(stringResource(R.string.profile_username_label)) },
                        prefix = { Text("@", color = LimeAccent) },
                        singleLine = true,
                        colors = fieldColors
                    )
                }
                OutlinedTextField(value = bio, onValueChange = { bio = it.take(160) }, label = { Text(stringResource(R.string.profile_edit_bio)) }, maxLines = 2, colors = fieldColors)
                OutlinedTextField(value = weightText, onValueChange = { weightText = it.filter { ch -> ch.isDigit() } }, label = { Text(stringResource(R.string.profile_edit_weight)) }, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), colors = fieldColors)
                OutlinedTextField(value = goalText, onValueChange = { goalText = it.filter { ch -> ch.isDigit() } }, label = { Text(stringResource(R.string.profile_edit_daily_goal)) }, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), colors = fieldColors)
                if (isSignedIn) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(stringResource(R.string.profile_show_online), style = MaterialTheme.typography.bodySmall, color = TextPrimary)
                        Switch(
                            checked = showOnline,
                            onCheckedChange = { showOnline = it },
                            colors = SwitchDefaults.colors(checkedThumbColor = OnLimeDark, checkedTrackColor = LimeAccent)
                        )
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(stringResource(R.string.profile_show_last_seen), style = MaterialTheme.typography.bodySmall, color = TextPrimary)
                        Switch(
                            checked = showLastSeen,
                            onCheckedChange = { showLastSeen = it },
                            colors = SwitchDefaults.colors(checkedThumbColor = OnLimeDark, checkedTrackColor = LimeAccent)
                        )
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val weight = weightText.toFloatOrNull()?.coerceIn(30f, 250f) ?: 70f
                    val goal = goalText.toFloatOrNull()?.coerceIn(1f, 50f) ?: 5f
                    onSave(
                        name,
                        weight,
                        goal,
                        bio.trim().ifBlank { null },
                        username.trim().ifBlank { null },
                        if (isSignedIn) showOnline else null,
                        if (isSignedIn) showLastSeen else null
                    )
                },
                colors = ButtonDefaults.buttonColors(containerColor = LimeAccent, contentColor = OnLimeDark)
            ) { Text(stringResource(R.string.action_save)) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel), color = TextSecondary) }
        }
    )
}

@Composable
private fun AccountSettingsDialog(
    profile: UserProfile,
    isSignedIn: Boolean,
    isBackendConfigured: Boolean,
    currentLanguage: AppLanguage,
    onOpenLanguagePicker: () -> Unit,
    onDismiss: () -> Unit,
    onNavigateToSignIn: () -> Unit,
    onSendPasswordReset: () -> Unit,
    onSignOut: () -> Unit,
    onRequestDeleteAccount: () -> Unit,
    onReplayIntro: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = CharcoalPanel,
        title = {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Icon(Icons.Rounded.PersonOutline, contentDescription = null, tint = LimeAccent)
                Text(stringResource(R.string.profile_settings_title), color = TextPrimary)
            }
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = if (isSignedIn) {
                        stringResource(R.string.profile_settings_signed_in, profile.email.orEmpty())
                    } else {
                        stringResource(R.string.profile_settings_guest)
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = TextSecondary
                )
                Text(
                    text = stringResource(
                        if (isBackendConfigured) R.string.profile_settings_backend_on else R.string.profile_settings_backend_off
                    ),
                    style = MaterialTheme.typography.labelSmall,
                    color = if (isBackendConfigured) StatusValid else StatusWarning
                )

                HorizontalDivider(color = PanelBorder)

                OutlinedButton(
                    onClick = onOpenLanguagePicker,
                    border = BorderStroke(1.dp, PanelBorder),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("settings_language_button")
                ) {
                    Icon(Icons.Rounded.Language, contentDescription = null, tint = LimeAccent, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("${stringResource(R.string.language_label)}: ${currentLanguage.nativeName}", color = TextPrimary)
                }

                if (!isSignedIn) {
                    Button(
                        onClick = onNavigateToSignIn,
                        colors = ButtonDefaults.buttonColors(containerColor = LimeAccent, contentColor = OnLimeDark),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(stringResource(R.string.profile_settings_signin_cta), fontWeight = FontWeight.Bold)
                    }
                } else {
                    TextButton(onClick = onSendPasswordReset) {
                        Text(stringResource(R.string.profile_settings_reset_password), color = LimeAccent)
                    }
                    OutlinedButton(
                        onClick = onSignOut,
                        border = BorderStroke(1.dp, PanelBorder),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(Icons.AutoMirrored.Rounded.Logout, contentDescription = null, tint = TextPrimary, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(stringResource(R.string.profile_settings_signout), color = TextPrimary)
                    }
                    TextButton(onClick = onRequestDeleteAccount) {
                        Icon(Icons.Rounded.DeleteForever, contentDescription = null, tint = StatusInvalid, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(stringResource(R.string.profile_settings_delete), color = StatusInvalid)
                    }
                }

                TextButton(
                    onClick = onReplayIntro,
                    modifier = Modifier.testTag("replay_intro_button")
                ) {
                    Text(stringResource(R.string.profile_settings_replay_intro), color = TextSecondary)
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_close), color = LimeAccent) }
        }
    )
}
