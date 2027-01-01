package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.DirectionsRun
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.EmojiEvents
import androidx.compose.material.icons.rounded.NotificationsNone
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.Verified
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.R
import com.example.domain.logic.FitnessMetricsCalculator
import com.example.domain.model.AntiCheatStatus
import com.example.domain.model.RaceResult
import com.example.i18n.LocalAppLanguage
import com.example.i18n.LocaleManager
import com.example.i18n.labelRes
import com.example.i18n.summaryRes
import com.example.ui.theme.CharcoalElevated
import com.example.ui.theme.CharcoalPanel
import com.example.ui.theme.DeepForestBackground
import com.example.ui.theme.DeepForestShadow
import com.example.ui.theme.LimeAccent
import com.example.ui.theme.LimeAccentMuted
import com.example.ui.theme.MetricCardStyle
import com.example.ui.theme.OnLimeDark
import com.example.ui.theme.PanelBorder
import com.example.ui.theme.StatusInvalid
import com.example.ui.theme.StatusReview
import com.example.ui.theme.StatusValid
import com.example.ui.theme.StatusWarning
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary

@Composable
fun TopographicBackground(modifier: Modifier = Modifier) {
    Canvas(modifier = modifier.fillMaxSize()) {
        drawRect(
            brush = Brush.verticalGradient(
                colors = listOf(DeepForestShadow, DeepForestBackground, DeepForestBackground)
            )
        )
        val lineColor = Color(0xFF143530).copy(alpha = 0.42f)
        val stepCount = 7
        for (i in 0 until stepCount) {
            val yBase = size.height * (0.08f + i * 0.13f)
            val path = Path().apply {
                moveTo(0f, yBase)
                cubicTo(
                    size.width * 0.28f, yBase - 42f - (i * 8f),
                    size.width * 0.65f, yBase + 46f + (i * 5f),
                    size.width, yBase - 18f
                )
            }
            drawPath(
                path = path,
                color = lineColor,
                style = Stroke(width = 1.6f)
            )
        }
    }
}

@Composable
fun UserAvatar(
    displayName: String,
    size: Dp = 44.dp,
    isOnline: Boolean? = null,
    borderColor: Color = LimeAccent.copy(alpha = 0.65f),
    modifier: Modifier = Modifier
) {
    val initials = displayName
        .trim()
        .split(Regex("\\s+"))
        .filter { it.isNotBlank() }
        .take(2)
        .mapNotNull { it.firstOrNull()?.uppercaseChar() }
        .joinToString("")
        .ifBlank { "R" }

    Box(modifier = modifier.size(size)) {
        Surface(
            shape = CircleShape,
            color = CharcoalElevated,
            border = BorderStroke(1.5.dp, borderColor),
            modifier = Modifier.fillMaxSize()
        ) {
            Box(contentAlignment = Alignment.Center, modifier = Modifier.fillMaxSize()) {
                Text(
                    text = initials,
                    style = MaterialTheme.typography.labelLarge,
                    color = LimeAccent
                )
            }
        }
        if (isOnline == true) {
            Box(
                modifier = Modifier
                    .size((size * 0.28f).coerceIn(10.dp, 16.dp))
                    .align(Alignment.BottomEnd)
                    .clip(CircleShape)
                    .background(DeepForestBackground)
                    .padding(2.dp)
                    .clip(CircleShape)
                    .background(StatusValid)
            )
        }
    }
}

@Composable
fun WalkingTogetherTopBar(
    userInitials: String,
    hasActiveRace: Boolean,
    onAvatarClick: () -> Unit,
    onLiveBadgeClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Row(
            modifier = Modifier.weight(1f),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(34.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(LimeAccentMuted)
                    .border(1.dp, LimeAccent.copy(alpha = 0.35f), RoundedCornerShape(10.dp)),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.DirectionsRun,
                    contentDescription = stringResource(R.string.brand_icon_cd),
                    tint = LimeAccent,
                    modifier = Modifier.size(20.dp)
                )
            }
            Column(modifier = Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = "${stringResource(R.string.brand_walking)} ",
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                        color = TextPrimary,
                        maxLines = 1,
                        overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis
                    )
                    Text(
                        text = stringResource(R.string.brand_together),
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                        color = LimeAccent,
                        maxLines = 1,
                        overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis
                    )
                }
            }
        }

        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            if (hasActiveRace) {
                Surface(
                    onClick = onLiveBadgeClick,
                    shape = RoundedCornerShape(50),
                    color = LimeAccentMuted,
                    border = BorderStroke(1.dp, LimeAccent),
                    modifier = Modifier.testTag("top_live_badge")
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(8.dp)
                                .clip(CircleShape)
                                .background(LimeAccent)
                        )
                        Text(
                            text = stringResource(R.string.status_live),
                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                            color = LimeAccent,
                            maxLines = 1,
                            softWrap = false
                        )
                    }
                }
            } else {
                IconButton(
                    onClick = onLiveBadgeClick,
                    modifier = Modifier.testTag("top_notifications_button")
                ) {
                    Box {
                        Icon(
                            imageVector = Icons.Rounded.NotificationsNone,
                            contentDescription = stringResource(R.string.top_bar_view_live_races_cd),
                            tint = TextSecondary,
                            modifier = Modifier.size(24.dp)
                        )
                        Box(
                            modifier = Modifier
                                .size(8.dp)
                                .align(Alignment.TopEnd)
                                .clip(CircleShape)
                                .background(LimeAccent)
                        )
                    }
                }
            }

            Surface(
                onClick = onAvatarClick,
                shape = CircleShape,
                color = CharcoalElevated,
                modifier = Modifier
                    .size(48.dp)
                    .testTag("top_profile_avatar")
            ) {
                UserAvatar(
                    displayName = userInitials,
                    size = 48.dp,
                    borderColor = LimeAccent
                )
            }
        }
    }
}

@Composable
fun FitnessPanelCard(
    modifier: Modifier = Modifier,
    borderColor: Color = PanelBorder,
    backgroundColor: Color = CharcoalPanel,
    onClick: (() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit
) {
    val cardModifier = if (onClick != null) {
        modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(20.dp))
            .clickable(onClick = onClick)
    } else {
        modifier.fillMaxWidth()
    }

    Card(
        modifier = cardModifier,
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = backgroundColor),
        border = BorderStroke(1.dp, borderColor)
    ) {
        Column(
            modifier = Modifier.padding(18.dp),
            content = content
        )
    }
}

@Composable
fun AntiCheatStatusBadge(
    status: AntiCheatStatus,
    score: Int,
    modifier: Modifier = Modifier
) {
    val (bg, fg, icon) = when (status) {
        AntiCheatStatus.VALID -> Triple(
            StatusValid.copy(alpha = 0.14f),
            StatusValid,
            Icons.Rounded.Verified
        )
        AntiCheatStatus.SLIGHTLY_SUSPICIOUS -> Triple(
            StatusWarning.copy(alpha = 0.14f),
            StatusWarning,
            Icons.Rounded.Shield
        )
        AntiCheatStatus.NEEDS_MANUAL_REVIEW -> Triple(
            StatusReview.copy(alpha = 0.16f),
            StatusReview,
            Icons.Rounded.WarningAmber
        )
        AntiCheatStatus.INVALIDATED -> Triple(
            StatusInvalid.copy(alpha = 0.16f),
            StatusInvalid,
            Icons.Rounded.Security
        )
    }

    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(50),
        color = bg,
        border = BorderStroke(1.dp, fg.copy(alpha = 0.45f))
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            val lang = LocalAppLanguage.current
            val statusLabel = stringResource(status.labelRes())
            Icon(
                imageVector = icon,
                contentDescription = statusLabel,
                tint = fg,
                modifier = Modifier.size(14.dp)
            )
            Text(
                text = "$statusLabel (${LocaleManager.formatInteger(score, lang)})",
                style = MaterialTheme.typography.labelSmall,
                color = fg,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

/**
 * Modal displaying saved Match Result & full Anti-Cheat Verification Breakdown.
 */
@Composable
fun RaceResultDetailDialog(
    result: RaceResult,
    onDismiss: () -> Unit
) {
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .padding(20.dp),
            shape = RoundedCornerShape(24.dp),
            color = CharcoalPanel,
            border = BorderStroke(1.dp, PanelBorder)
        ) {
            Column(
                modifier = Modifier
                    .verticalScroll(rememberScrollState())
                    .padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                val lang = LocalAppLanguage.current
                val kmUnit = stringResource(R.string.unit_km)
                val kcalUnit = stringResource(R.string.unit_kcal)
                val paceUnit = stringResource(R.string.unit_pace_km)
                val friendFallback = stringResource(R.string.label_friend)

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = stringResource(R.string.result_eyebrow),
                            style = MaterialTheme.typography.labelSmall,
                            color = LimeAccent
                        )
                        Text(
                            text = result.title,
                            style = MaterialTheme.typography.headlineMedium,
                            color = TextPrimary
                        )
                    }
                    IconButton(
                        onClick = onDismiss,
                        modifier = Modifier.testTag("close_result_dialog_button")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Close,
                            contentDescription = stringResource(R.string.result_close_cd),
                            tint = TextSecondary
                        )
                    }
                }

                if (result.didWin != null) {
                    val won = result.didWin
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = if (won) LimeAccentMuted else CharcoalElevated,
                        border = BorderStroke(
                            1.dp,
                            if (won) LimeAccent else PanelBorder
                        )
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Row(
                                modifier = Modifier.weight(1f),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.EmojiEvents,
                                    contentDescription = null,
                                    tint = if (won) LimeAccent else TextSecondary
                                )
                                Column {
                                    Text(
                                        text = when {
                                            result.antiCheatStatus == AntiCheatStatus.INVALIDATED ->
                                                stringResource(R.string.result_disqualified)
                                            won -> stringResource(
                                                R.string.result_victory_vs,
                                                result.opponentName ?: friendFallback
                                            )
                                            else -> stringResource(
                                                R.string.result_runner_up_vs,
                                                result.opponentName ?: friendFallback
                                            )
                                        },
                                        style = MaterialTheme.typography.titleSmall,
                                        color = if (won) LimeAccent else TextPrimary
                                    )
                                    result.opponentDistanceKm?.let { oppKm ->
                                        Text(
                                            text = stringResource(
                                                R.string.result_scores_compare,
                                                LocaleManager.formatDecimal(result.distanceKm, 2, lang),
                                                result.opponentName ?: friendFallback,
                                                LocaleManager.formatDecimal(oppKm, 2, lang)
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

                // Core Telemetry Grid
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    ResultMetricBox(
                        label = stringResource(R.string.tracking_distance),
                        value = "${LocaleManager.formatDecimal(result.distanceKm, 2, lang)} $kmUnit",
                        modifier = Modifier.weight(1f)
                    )
                    ResultMetricBox(
                        label = stringResource(R.string.tracking_time),
                        value = FitnessMetricsCalculator.formatDuration(result.elapsedSeconds),
                        modifier = Modifier.weight(1f)
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    ResultMetricBox(
                        label = stringResource(R.string.result_avg_pace),
                        value = "${FitnessMetricsCalculator.formatPace(result.avgPaceSecPerKm)} $paceUnit",
                        modifier = Modifier.weight(1f)
                    )
                    ResultMetricBox(
                        label = stringResource(R.string.tracking_steps),
                        value = LocaleManager.formatInteger(result.steps, lang),
                        modifier = Modifier.weight(1f)
                    )
                    ResultMetricBox(
                        label = stringResource(R.string.tracking_calories),
                        value = "${LocaleManager.formatInteger(result.caloriesBurned.toInt(), lang)} $kcalUnit",
                        modifier = Modifier.weight(1f)
                    )
                }

                HorizontalDivider(color = PanelBorder)

                // Anti-Cheat Audit Section
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = stringResource(R.string.result_anticheat_audit),
                            style = MaterialTheme.typography.labelMedium,
                            color = TextSecondary
                        )
                        AntiCheatStatusBadge(
                            status = result.antiCheatStatus,
                            score = result.suspicionScore
                        )
                    }
                    Text(
                        text = stringResource(result.antiCheatStatus.summaryRes()),
                        style = MaterialTheme.typography.bodySmall,
                        color = TextSecondary
                    )

                    if (result.triggeredEvents.isEmpty()) {
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = CharcoalElevated
                        ) {
                            Text(
                                text = stringResource(R.string.result_all_passed),
                                style = MaterialTheme.typography.bodySmall,
                                color = StatusValid,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(12.dp)
                            )
                        }
                    } else {
                        result.triggeredEvents.forEach { ev ->
                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = CharcoalElevated,
                                border = BorderStroke(1.dp, PanelBorder)
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(12.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.Top
                                ) {
                                    Column(
                                        modifier = Modifier.weight(1f),
                                        verticalArrangement = Arrangement.spacedBy(2.dp)
                                    ) {
                                        Text(
                                            text = ev.ruleName,
                                            style = MaterialTheme.typography.titleSmall,
                                            color = TextPrimary
                                        )
                                        Text(
                                            text = ev.description,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = TextSecondary
                                        )
                                    }
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Text(
                                        text = stringResource(
                                            R.string.anticheat_points_badge,
                                            LocaleManager.formatInteger(ev.points, lang)
                                        ),
                                        style = MaterialTheme.typography.labelMedium,
                                        color = StatusWarning
                                    )
                                }
                            }
                        }
                    }
                }

                Button(
                    onClick = onDismiss,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(50.dp)
                        .testTag("result_done_button"),
                    shape = RoundedCornerShape(14.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = LimeAccent,
                        contentColor = OnLimeDark
                    )
                ) {
                    Text(
                        text = stringResource(R.string.action_done),
                        style = MaterialTheme.typography.labelLarge
                    )
                }
            }
        }
    }
}

@Composable
private fun ResultMetricBox(
    label: String,
    value: String,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(14.dp),
        color = CharcoalElevated,
        border = BorderStroke(1.dp, PanelBorder)
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = TextMuted
            )
            Text(
                text = value,
                style = MetricCardStyle.copy(fontSize = MaterialTheme.typography.titleLarge.fontSize),
                color = TextPrimary,
                maxLines = 1
            )
        }
    }
}
