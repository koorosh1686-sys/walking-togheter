package com.example.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.animation.animateColorAsState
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
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.DirectionsRun
import androidx.compose.material.icons.automirrored.rounded.DirectionsWalk
import androidx.compose.material.icons.rounded.EmojiEvents
import androidx.compose.material.icons.rounded.Flag
import androidx.compose.material.icons.rounded.GpsFixed
import androidx.compose.material.icons.rounded.LocalFireDepartment
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.domain.logic.FitnessMetricsCalculator
import com.example.domain.model.RaceMode
import com.example.domain.model.RaceParticipationType
import com.example.domain.model.TrackPoint
import com.example.i18n.LocalAppLanguage
import com.example.i18n.LocaleManager
import com.example.i18n.fullLabelRes
import com.example.i18n.labelRes
import com.example.tracking.LiveTrackingState
import com.example.tracking.TrackingLifecycleState
import com.example.ui.components.AntiCheatStatusBadge
import com.example.ui.components.FitnessPanelCard
import com.example.ui.theme.CharcoalElevated
import com.example.ui.theme.CharcoalPanel
import com.example.ui.theme.DeepForestShadow
import com.example.ui.theme.LimeAccent
import com.example.ui.theme.LimeAccentMuted
import com.example.ui.theme.MetricCardStyle
import com.example.ui.theme.MetricHeroStyle
import com.example.ui.theme.OnLimeDark
import com.example.ui.theme.PanelBorder
import com.example.ui.theme.StatusWarning
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import kotlin.math.abs

@Composable
fun ActiveTrackingScreen(
    trackingState: LiveTrackingState,
    dailyGoalKm: Float,
    onPause: () -> Unit,
    onResume: () -> Unit,
    onFinishRace: () -> Unit,
    onNavigateBackBackground: () -> Unit,
    modifier: Modifier = Modifier
) {
    val language = LocalAppLanguage.current
    val unitKm = stringResource(R.string.unit_km)
    var showAntiCheatDialog by remember { mutableStateOf(false) }

    BackHandler {
        onNavigateBackBackground()
    }

    val isPaused = trackingState.lifecycle == TrackingLifecycleState.PAUSED
    val config = trackingState.configuration

    val ringProgress = remember(
        trackingState.elapsedSeconds,
        trackingState.distanceKm,
        config,
        dailyGoalKm
    ) {
        when {
            config != null && config.mode != RaceMode.SOLO && config.durationMinutes > 0 -> {
                val totalSec = config.durationMinutes * 60f
                (trackingState.elapsedSeconds / totalSec).coerceIn(0.02f, 1f)
            }
            else -> {
                (trackingState.distanceKm.toFloat() / dailyGoalKm.coerceAtLeast(1f)).coerceIn(0.02f, 1f)
            }
        }
    }

    val progressCaption = when {
        config != null && config.mode != RaceMode.SOLO -> {
            stringResource(
                R.string.tracking_remaining,
                LocaleManager.formatTimer(trackingState.remainingSeconds, language)
            )
        }
        else -> {
            stringResource(
                R.string.tracking_goal_progress,
                (ringProgress * 100).toInt(),
                LocaleManager.formatInteger(dailyGoalKm.toInt(), language)
            )
        }
    }

    val statusPillColor by animateColorAsState(
        targetValue = if (isPaused) StatusWarning else LimeAccent,
        label = "statusPill"
    )

    Box(
        modifier = modifier.fillMaxSize(),
        contentAlignment = Alignment.TopCenter
    ) {
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 720.dp),
            contentPadding = PaddingValues(horizontal = 20.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            // Top Header
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        IconButton(
                            onClick = onNavigateBackBackground,
                            modifier = Modifier.testTag("tracking_back_button")
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                                contentDescription = stringResource(R.string.tracking_back_cd),
                                tint = TextPrimary
                            )
                        }
                        Column {
                            Text(
                                text = stringResource(R.string.app_name),
                                style = MaterialTheme.typography.titleMedium,
                                color = TextPrimary
                            )
                            Text(
                                text = stringResource(
                                    R.string.tracking_live_subtitle,
                                    stringResource(config?.mode?.fullLabelRes() ?: R.string.nav_create)
                                ),
                                style = MaterialTheme.typography.bodySmall,
                                color = TextSecondary
                            )
                        }
                    }

                    Surface(
                        shape = RoundedCornerShape(50),
                        color = statusPillColor.copy(alpha = 0.16f),
                        border = BorderStroke(1.dp, statusPillColor)
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(8.dp)
                                    .clip(CircleShape)
                                    .background(statusPillColor)
                            )
                            Text(
                                text = stringResource(if (isPaused) R.string.status_paused else R.string.status_live),
                                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                color = statusPillColor
                            )
                        }
                    }
                }
            }

            // GPS Signal + Live Anti-Cheat Status Strip
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.GpsFixed,
                            contentDescription = null,
                            tint = if (trackingState.hasGpsLock) LimeAccent else StatusWarning,
                            modifier = Modifier.size(16.dp)
                        )
                        Text(
                            text = if (trackingState.hasGpsLock) {
                                stringResource(
                                    R.string.tracking_gps_locked,
                                    LocaleManager.formatInteger(trackingState.currentGpsAccuracyMeters?.toInt() ?: 0, language)
                                )
                            } else {
                                stringResource(R.string.tracking_gps_acquiring)
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = TextSecondary
                        )
                    }

                    Box(
                        modifier = Modifier
                            .clickable { showAntiCheatDialog = true }
                            .testTag("tracking_anticheat_badge")
                    ) {
                        AntiCheatStatusBadge(
                            status = trackingState.antiCheatStatus,
                            score = trackingState.suspicionScore
                        )
                    }
                }
            }

            // Circular Progress Ring (Distance + Time)
            item {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 4.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Box(
                        modifier = Modifier.size(236.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Canvas(modifier = Modifier.fillMaxSize()) {
                            val strokeWidth = 14.dp.toPx()
                            val inset = strokeWidth / 2f
                            val arcSize = Size(size.width - strokeWidth, size.height - strokeWidth)
                            // Background track
                            drawArc(
                                color = CharcoalElevated,
                                startAngle = 0f,
                                sweepAngle = 360f,
                                useCenter = false,
                                topLeft = Offset(inset, inset),
                                size = arcSize,
                                style = Stroke(width = strokeWidth, cap = StrokeCap.Round)
                            )
                            // Active lime arc
                            drawArc(
                                color = if (isPaused) StatusWarning else LimeAccent,
                                startAngle = -90f,
                                sweepAngle = 360f * ringProgress,
                                useCenter = false,
                                topLeft = Offset(inset, inset),
                                size = arcSize,
                                style = Stroke(width = strokeWidth, cap = StrokeCap.Round)
                            )
                        }

                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(2.dp)
                        ) {
                            Text(
                                text = stringResource(R.string.tracking_distance),
                                style = MaterialTheme.typography.labelSmall,
                                color = TextMuted
                            )
                            Row(verticalAlignment = Alignment.Bottom) {
                                Text(
                                    text = LocaleManager.formatDecimal(trackingState.distanceKm, 2, language),
                                    style = MetricHeroStyle,
                                    color = TextPrimary
                                )
                                Spacer(modifier = Modifier.width(4.dp))
                                Text(
                                    text = unitKm,
                                    style = MaterialTheme.typography.titleMedium,
                                    color = TextSecondary,
                                    modifier = Modifier.padding(bottom = 6.dp)
                                )
                            }

                            HorizontalDivider(
                                modifier = Modifier
                                    .width(120.dp)
                                    .padding(vertical = 6.dp),
                                color = PanelBorder
                            )

                            Text(
                                text = stringResource(R.string.tracking_time),
                                style = MaterialTheme.typography.labelSmall,
                                color = TextMuted
                            )
                            Text(
                                text = LocaleManager.formatTimer(trackingState.elapsedSeconds, language),
                                style = MetricCardStyle,
                                color = TextPrimary
                            )
                            Text(
                                text = progressCaption,
                                style = MaterialTheme.typography.bodySmall,
                                color = LimeAccent
                            )
                        }
                    }
                }
            }

            // Pace, Steps, Calories Panel
            item {
                FitnessPanelCard {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        LiveMetricColumn(
                            icon = Icons.Rounded.Speed,
                            label = stringResource(R.string.tracking_pace),
                            value = FitnessMetricsCalculator.formatPace(trackingState.currentPaceSecPerKm),
                            unit = stringResource(R.string.unit_pace_km),
                            modifier = Modifier.weight(1f)
                        )
                        VerticalDivider(
                            modifier = Modifier.height(58.dp),
                            color = PanelBorder
                        )
                        LiveMetricColumn(
                            icon = Icons.AutoMirrored.Rounded.DirectionsWalk,
                            label = stringResource(R.string.tracking_steps),
                            value = LocaleManager.formatInteger(trackingState.steps, language),
                            unit = stringResource(if (trackingState.hasStepSensor) R.string.unit_steps else R.string.unit_no_sensor),
                            modifier = Modifier.weight(1f)
                        )
                        VerticalDivider(
                            modifier = Modifier.height(58.dp),
                            color = PanelBorder
                        )
                        LiveMetricColumn(
                            icon = Icons.Rounded.LocalFireDepartment,
                            label = stringResource(R.string.tracking_calories),
                            value = LocaleManager.formatInteger(trackingState.caloriesBurned.toInt(), language),
                            unit = stringResource(R.string.unit_kcal),
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }

            // Duel Progress Card (when challenging a friend)
            if (config?.participationType == RaceParticipationType.CHALLENGE_FRIEND) {
                item {
                    val friendName = config.opponentName.ifEmpty { stringResource(R.string.label_friend) }
                    val diffKm = trackingState.distanceKm - trackingState.opponentDistanceKm
                    val maxDist = maxOf(trackingState.distanceKm, trackingState.opponentDistanceKm, 0.25)

                    FitnessPanelCard {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = stringResource(R.string.tracking_duel_progress),
                                style = MaterialTheme.typography.labelMedium,
                                color = TextSecondary
                            )
                            Text(
                                text = stringResource(R.string.tracking_you_vs, friendName),
                                style = MaterialTheme.typography.labelMedium,
                                color = LimeAccent
                            )
                        }
                        Spacer(modifier = Modifier.height(10.dp))

                        DuelProgressRow(
                            name = stringResource(R.string.label_you),
                            distanceKm = trackingState.distanceKm,
                            fraction = (trackingState.distanceKm / maxDist).toFloat().coerceIn(0.05f, 1f),
                            barColor = LimeAccent
                        )
                        Spacer(modifier = Modifier.height(8.dp))
                        DuelProgressRow(
                            name = friendName,
                            distanceKm = trackingState.opponentDistanceKm,
                            fraction = (trackingState.opponentDistanceKm / maxDist).toFloat().coerceIn(0.05f, 1f),
                            barColor = TextMuted
                        )

                        Spacer(modifier = Modifier.height(10.dp))
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.EmojiEvents,
                                contentDescription = null,
                                tint = LimeAccent,
                                modifier = Modifier.size(16.dp)
                            )
                            Text(
                                text = if (diffKm >= 0) {
                                    stringResource(
                                        R.string.tracking_ahead_by,
                                        LocaleManager.formatDecimal(abs(diffKm), 2, language)
                                    )
                                } else {
                                    stringResource(
                                        R.string.tracking_behind_by,
                                        friendName,
                                        LocaleManager.formatDecimal(abs(diffKm), 2, language)
                                    )
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = TextSecondary
                            )
                        }
                    }
                }
            }

            // Pause / Resume + Finish Race Action Buttons
            item {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        OutlinedButton(
                            onClick = { if (isPaused) onResume() else onPause() },
                            modifier = Modifier
                                .weight(1f)
                                .height(54.dp)
                                .testTag("tracking_pause_resume_button"),
                            shape = RoundedCornerShape(16.dp),
                            border = BorderStroke(1.dp, PanelBorder),
                            colors = ButtonDefaults.outlinedButtonColors(
                                containerColor = CharcoalPanel,
                                contentColor = LimeAccent
                            )
                        ) {
                            Icon(
                                imageVector = if (isPaused) Icons.Rounded.PlayArrow else Icons.Rounded.Pause,
                                contentDescription = null,
                                modifier = Modifier.size(20.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = stringResource(if (isPaused) R.string.tracking_resume else R.string.tracking_pause),
                                style = MaterialTheme.typography.labelLarge
                            )
                        }

                        Button(
                            onClick = onFinishRace,
                            modifier = Modifier
                                .weight(1f)
                                .height(54.dp)
                                .testTag("tracking_finish_button"),
                            shape = RoundedCornerShape(16.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = LimeAccent,
                                contentColor = OnLimeDark
                            )
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Flag,
                                contentDescription = null,
                                modifier = Modifier.size(20.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = stringResource(R.string.tracking_finish),
                                style = MaterialTheme.typography.labelLarge
                            )
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.Center,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Lock,
                            contentDescription = null,
                            tint = TextMuted,
                            modifier = Modifier.size(14.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = stringResource(R.string.tracking_background_note),
                            style = MaterialTheme.typography.bodySmall,
                            color = TextSecondary
                        )
                    }
                }
            }

            // Live Route Breadcrumb Canvas
            item {
                RoutePreviewCanvasCard(
                    points = trackingState.routePoints,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }
    }

    if (showAntiCheatDialog) {
        AlertDialog(
            onDismissRequest = { showAntiCheatDialog = false },
            containerColor = CharcoalPanel,
            title = {
                Text(
                    text = stringResource(R.string.tracking_anticheat_title),
                    color = TextPrimary
                )
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = stringResource(
                            R.string.tracking_anticheat_score,
                            trackingState.suspicionScore,
                            stringResource(trackingState.antiCheatStatus.labelRes())
                        ),
                        style = MaterialTheme.typography.titleSmall,
                        color = LimeAccent
                    )
                    Text(
                        text = stringResource(R.string.tracking_anticheat_desc),
                        style = MaterialTheme.typography.bodySmall,
                        color = TextSecondary
                    )
                    if (trackingState.triggeredEvents.isEmpty()) {
                        Text(
                            text = stringResource(R.string.tracking_anticheat_clean),
                            style = MaterialTheme.typography.bodySmall,
                            color = TextPrimary
                        )
                    } else {
                        trackingState.triggeredEvents.forEach { ev ->
                            Text(
                                text = stringResource(
                                    R.string.tracking_anticheat_event_item,
                                    ev.ruleName,
                                    LocaleManager.formatInteger(ev.points, language)
                                ),
                                style = MaterialTheme.typography.bodySmall,
                                color = StatusWarning
                            )
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showAntiCheatDialog = false }) {
                    Text(stringResource(R.string.action_close), color = LimeAccent)
                }
            }
        )
    }
}

@Composable
private fun LiveMetricColumn(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    value: String,
    unit: String,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier.padding(horizontal = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = LimeAccent,
                modifier = Modifier.size(16.dp)
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = TextMuted
            )
        }
        Text(
            text = value,
            style = MetricCardStyle,
            color = TextPrimary
        )
        Text(
            text = unit,
            style = MaterialTheme.typography.bodySmall,
            color = TextSecondary
        )
    }
}

@Composable
private fun DuelProgressRow(
    name: String,
    distanceKm: Double,
    fraction: Float,
    barColor: Color
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Text(
            text = name,
            style = MaterialTheme.typography.bodySmall,
            color = TextSecondary,
            modifier = Modifier.width(64.dp)
        )
        Box(
            modifier = Modifier
                .weight(1f)
                .height(10.dp)
                .clip(RoundedCornerShape(50))
                .background(CharcoalElevated)
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth(fraction)
                    .height(10.dp)
                    .clip(RoundedCornerShape(50))
                    .background(barColor)
            )
        }
        Text(
            text = "${LocaleManager.formatDecimal(distanceKm, 2, LocalAppLanguage.current)} ${stringResource(R.string.unit_km)}",
            style = MaterialTheme.typography.labelMedium,
            color = TextPrimary
        )
    }
}

@Composable
private fun RoutePreviewCanvasCard(
    points: List<TrackPoint>,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier
            .height(132.dp)
            .clip(RoundedCornerShape(20.dp))
            .background(DeepForestShadow)
            .border(1.dp, PanelBorder, RoundedCornerShape(20.dp))
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            // Subtle topographic grid lines
            val gridColor = Color(0xFF173A34)
            val cols = 6
            val rows = 4
            for (i in 1 until cols) {
                val x = size.width * (i / cols.toFloat())
                drawLine(gridColor, Offset(x, 0f), Offset(x, size.height), strokeWidth = 1f)
            }
            for (j in 1 until rows) {
                val y = size.height * (j / rows.toFloat())
                drawLine(gridColor, Offset(0f, y), Offset(size.width, y), strokeWidth = 1f)
            }

            if (points.size >= 2) {
                val minLat = points.minOf { it.latitude }
                val maxLat = points.maxOf { it.latitude }
                val minLng = points.minOf { it.longitude }
                val maxLng = points.maxOf { it.longitude }
                val latSpan = (maxLat - minLat).coerceAtLeast(0.0005)
                val lngSpan = (maxLng - minLng).coerceAtLeast(0.0005)
                val pad = 28f

                fun toOffset(pt: TrackPoint): Offset {
                    val nx = ((pt.longitude - minLng) / lngSpan).toFloat()
                    val ny = 1f - ((pt.latitude - minLat) / latSpan).toFloat()
                    return Offset(
                        x = pad + nx * (size.width - pad * 2),
                        y = pad + ny * (size.height - pad * 2)
                    )
                }

                val path = Path()
                points.forEachIndexed { index, pt ->
                    val o = toOffset(pt)
                    if (index == 0) path.moveTo(o.x, o.y) else path.lineTo(o.x, o.y)
                }
                drawPath(
                    path = path,
                    color = LimeAccent,
                    style = Stroke(width = 5f, cap = StrokeCap.Round)
                )

                val startOffset = toOffset(points.first())
                val endOffset = toOffset(points.last())
                drawCircle(color = CharcoalPanel, radius = 7f, center = startOffset)
                drawCircle(color = LimeAccent, radius = 5f, center = startOffset)
                drawCircle(color = LimeAccent.copy(alpha = 0.25f), radius = 16f, center = endOffset)
                drawCircle(color = TextPrimary, radius = 8f, center = endOffset)
                drawCircle(color = LimeAccent, radius = 5f, center = endOffset)
            }
        }

        if (points.size < 2) {
            Row(
                modifier = Modifier
                    .align(Alignment.Center)
                    .padding(16.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.DirectionsRun,
                    contentDescription = null,
                    tint = LimeAccent,
                    modifier = Modifier.size(18.dp)
                )
                Text(
                    text = stringResource(R.string.tracking_route_placeholder),
                    style = MaterialTheme.typography.bodySmall,
                    color = TextSecondary
                )
            }
        }
    }
}
