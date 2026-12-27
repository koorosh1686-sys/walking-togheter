package com.example.ui.screens

import android.Manifest
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.DirectionsRun
import androidx.compose.material.icons.rounded.AccessTime
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Flag
import androidx.compose.material.icons.rounded.Groups
import androidx.compose.material.icons.rounded.Landscape
import androidx.compose.material.icons.rounded.LocationOn
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.example.R
import com.example.domain.model.RaceConfiguration
import com.example.domain.model.RaceMode
import com.example.domain.model.RaceParticipationType
import com.example.i18n.LocalAppLanguage
import com.example.i18n.LocaleManager
import com.example.i18n.findActivity
import com.example.i18n.fullLabelRes
import com.example.ui.components.FitnessPanelCard
import com.example.ui.theme.CharcoalElevated
import com.example.ui.theme.CharcoalPanel
import com.example.ui.theme.LimeAccent
import com.example.ui.theme.LimeAccentMuted
import com.example.ui.theme.MetricCardStyle
import com.example.ui.theme.OnLimeDark
import com.example.ui.theme.PanelBorder
import com.example.ui.theme.StatusWarning
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import kotlinx.coroutines.launch

@Composable
fun CreateRaceScreen(
    initialMode: RaceMode,
    onGenerateInviteCode: suspend (RaceMode, Int) -> Result<String>,
    onStartRace: (RaceConfiguration) -> Unit,
    onOpenRacePortal: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val language = LocalAppLanguage.current
    val scope = rememberCoroutineScope()

    var selectedMode by rememberSaveable(initialMode) { mutableStateOf(initialMode) }
    var selectedSprintMinutes by rememberSaveable { mutableIntStateOf(5) }
    var participationType by rememberSaveable { mutableStateOf(RaceParticipationType.SOLO) }
    var opponentName by rememberSaveable { mutableStateOf("") }
    var friendlyMode by rememberSaveable { mutableStateOf(false) }
    var inviteCode by rememberSaveable { mutableStateOf("") }
    var inviteConfigKey by rememberSaveable { mutableStateOf("") }
    var inviteError by rememberSaveable { mutableStateOf<String?>(null) }
    var permissionDeniedWarning by rememberSaveable { mutableStateOf(false) }

    val sprintDurations = remember { listOf(5, 10, 15, 30, 45, 60) }

    val currentDuration = when (selectedMode) {
        RaceMode.SPRINT -> selectedSprintMinutes
        RaceMode.ENDURANCE -> 24 * 60
        RaceMode.SOLO -> 0
    }
    val currentInviteKey = "${selectedMode.name}:$currentDuration"

    LaunchedEffect(participationType, currentInviteKey) {
        if (inviteConfigKey != currentInviteKey) {
            inviteCode = ""
            inviteError = null
            inviteConfigKey = currentInviteKey
        }
        if (participationType == RaceParticipationType.CHALLENGE_FRIEND && inviteCode.isEmpty()) {
            onGenerateInviteCode(selectedMode, currentDuration)
                .onSuccess { code ->
                    inviteCode = code
                    inviteError = null
                }
                .onFailure { err ->
                    inviteError = err.message ?: context.getString(R.string.create_race_invite_server_err)
                }
        }
    }

    fun launchWithCurrentConfig() {
        val duration = when (selectedMode) {
            RaceMode.SPRINT -> selectedSprintMinutes
            RaceMode.ENDURANCE -> 24 * 60
            RaceMode.SOLO -> 0
        }
        onStartRace(
            RaceConfiguration(
                mode = selectedMode,
                durationMinutes = duration,
                participationType = participationType,
                opponentName = if (participationType == RaceParticipationType.CHALLENGE_FRIEND) {
                    opponentName.trim().ifEmpty { context.getString(R.string.label_friend) }
                } else {
                    ""
                },
                inviteCode = inviteCode,
                isFriendlyMode = selectedMode == RaceMode.SOLO || friendlyMode
            )
        )
    }

    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) { results ->
        val fineGranted = results[Manifest.permission.ACCESS_FINE_LOCATION] == true ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) ==
            PackageManager.PERMISSION_GRANTED
        val coarseGranted = results[Manifest.permission.ACCESS_COARSE_LOCATION] == true ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_COARSE_LOCATION) ==
            PackageManager.PERMISSION_GRANTED

        if (fineGranted || coarseGranted) {
            permissionDeniedWarning = false
            launchWithCurrentConfig()
        } else {
            permissionDeniedWarning = true
        }
    }

    fun requestPermissionsAndStart() {
        val missing = buildList {
            if (ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) !=
                PackageManager.PERMISSION_GRANTED
            ) {
                add(Manifest.permission.ACCESS_FINE_LOCATION)
            }
            if (ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_COARSE_LOCATION) !=
                PackageManager.PERMISSION_GRANTED
            ) {
                add(Manifest.permission.ACCESS_COARSE_LOCATION)
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q &&
                ContextCompat.checkSelfPermission(context, Manifest.permission.ACTIVITY_RECOGNITION) !=
                PackageManager.PERMISSION_GRANTED
            ) {
                add(Manifest.permission.ACTIVITY_RECOGNITION)
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) !=
                PackageManager.PERMISSION_GRANTED
            ) {
                add(Manifest.permission.POST_NOTIFICATIONS)
            }
        }

        if (missing.isEmpty()) {
            permissionDeniedWarning = false
            launchWithCurrentConfig()
        } else {
            permissionLauncher.launch(missing.toTypedArray())
        }
    }

    Box(
        modifier = modifier.fillMaxSize(),
        contentAlignment = Alignment.TopCenter
    ) {
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 720.dp),
            contentPadding = PaddingValues(horizontal = 20.dp, vertical = 18.dp),
            verticalArrangement = Arrangement.spacedBy(18.dp)
        ) {
            // Header
            item {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        text = stringResource(R.string.create_race_title),
                        style = MaterialTheme.typography.displayMedium,
                        color = TextPrimary
                    )
                    Text(
                        text = stringResource(R.string.create_race_subtitle),
                        style = MaterialTheme.typography.bodyMedium,
                        color = TextSecondary
                    )
                }
            }

            // Multiplayer Race Portal Banner (2-4 Players)
            item {
                OutlinedButton(
                    onClick = onOpenRacePortal,
                    shape = RoundedCornerShape(14.dp),
                    border = BorderStroke(1.dp, LimeAccent.copy(alpha = 0.65f)),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(50.dp)
                        .testTag("create_race_open_portal_button")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Groups,
                        contentDescription = null,
                        tint = LimeAccent,
                        modifier = Modifier.size(20.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = stringResource(R.string.portal_title),
                        color = LimeAccent,
                        fontWeight = FontWeight.Bold
                    )
                }
            }

            // Mode Segmented Switcher: Sprint | Endurance | Solo
            item {
                Surface(
                    shape = RoundedCornerShape(18.dp),
                    color = CharcoalPanel,
                    border = BorderStroke(1.dp, PanelBorder),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(6.dp),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        ModeSegmentButton(
                            label = stringResource(R.string.mode_sprint),
                            icon = Icons.Rounded.Bolt,
                            selected = selectedMode == RaceMode.SPRINT,
                            onClick = { selectedMode = RaceMode.SPRINT },
                            modifier = Modifier
                                .weight(1f)
                                .testTag("mode_tab_sprint")
                        )
                        ModeSegmentButton(
                            label = stringResource(R.string.mode_endurance),
                            icon = Icons.Rounded.Landscape,
                            selected = selectedMode == RaceMode.ENDURANCE,
                            onClick = { selectedMode = RaceMode.ENDURANCE },
                            modifier = Modifier
                                .weight(1f)
                                .testTag("mode_tab_endurance")
                        )
                        ModeSegmentButton(
                            label = stringResource(R.string.mode_solo),
                            icon = Icons.AutoMirrored.Rounded.DirectionsRun,
                            selected = selectedMode == RaceMode.SOLO,
                            onClick = { selectedMode = RaceMode.SOLO },
                            modifier = Modifier
                                .weight(1f)
                                .testTag("mode_tab_solo")
                        )
                    }
                }
            }

            // Duration Selection
            item {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.AccessTime,
                            contentDescription = null,
                            tint = TextSecondary,
                            modifier = Modifier.size(18.dp)
                        )
                        Text(
                            text = stringResource(R.string.create_race_duration_label),
                            style = MaterialTheme.typography.labelMedium,
                            color = TextSecondary
                        )
                    }

                    when (selectedMode) {
                        RaceMode.SPRINT -> {
                            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                sprintDurations.chunked(2).forEach { rowItems ->
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                                    ) {
                                        rowItems.forEach { minutes ->
                                            DurationGridCard(
                                                minutes = minutes,
                                                selected = selectedSprintMinutes == minutes,
                                                onClick = { selectedSprintMinutes = minutes },
                                                modifier = Modifier
                                                    .weight(1f)
                                                    .testTag("duration_${minutes}_min")
                                            )
                                        }
                                    }
                                }
                            }
                        }

                        RaceMode.ENDURANCE -> {
                            FitnessPanelCard(
                                borderColor = LimeAccent,
                                backgroundColor = LimeAccentMuted.copy(alpha = 0.45f)
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                        Text(
                                            text = stringResource(R.string.create_race_24h_title),
                                            style = MetricCardStyle,
                                            color = LimeAccent
                                        )
                                        Text(
                                            text = stringResource(R.string.create_race_24h_desc),
                                            style = MaterialTheme.typography.bodySmall,
                                            color = TextSecondary
                                        )
                                    }
                                    Icon(
                                        imageVector = Icons.Rounded.CheckCircle,
                                        contentDescription = stringResource(R.string.create_race_24h_selected_cd),
                                        tint = LimeAccent
                                    )
                                }
                            }
                        }

                        RaceMode.SOLO -> {
                            FitnessPanelCard(
                                borderColor = LimeAccent,
                                backgroundColor = LimeAccentMuted.copy(alpha = 0.35f)
                            ) {
                                Text(
                                    text = stringResource(R.string.create_race_solo_open_title),
                                    style = MaterialTheme.typography.labelMedium,
                                    color = LimeAccent
                                )
                                Spacer(modifier = Modifier.height(4.dp))
                                Text(
                                    text = stringResource(R.string.create_race_solo_open_desc),
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = TextSecondary
                                )
                            }
                        }
                    }
                }
            }

            // Race Type: Solo vs Challenge Friend
            item {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Flag,
                            contentDescription = null,
                            tint = TextSecondary,
                            modifier = Modifier.size(18.dp)
                        )
                        Text(
                            text = stringResource(R.string.create_race_type_label),
                            style = MaterialTheme.typography.labelMedium,
                            color = TextSecondary
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        RaceTypeCard(
                            title = stringResource(R.string.create_race_type_solo_title),
                            subtitle = stringResource(R.string.create_race_type_solo_sub),
                            icon = Icons.AutoMirrored.Rounded.DirectionsRun,
                            selected = participationType == RaceParticipationType.SOLO,
                            onClick = { participationType = RaceParticipationType.SOLO },
                            modifier = Modifier
                                .weight(1f)
                                .testTag("race_type_solo")
                        )
                        RaceTypeCard(
                            title = stringResource(R.string.create_race_type_friend_title),
                            subtitle = stringResource(R.string.create_race_type_friend_sub),
                            icon = Icons.Rounded.Groups,
                            selected = participationType == RaceParticipationType.CHALLENGE_FRIEND,
                            onClick = { participationType = RaceParticipationType.CHALLENGE_FRIEND },
                            modifier = Modifier
                                .weight(1f)
                                .testTag("race_type_friend")
                        )
                    }
                }
            }

            // Friend Invite Section when Challenge Friend is active
            if (participationType == RaceParticipationType.CHALLENGE_FRIEND) {
                item {
                    FitnessPanelCard(borderColor = LimeAccent.copy(alpha = 0.45f)) {
                        Text(
                            text = stringResource(R.string.create_race_invite_section),
                            style = MaterialTheme.typography.labelMedium,
                            color = LimeAccent
                        )
                        Spacer(modifier = Modifier.height(10.dp))

                        OutlinedTextField(
                            value = opponentName,
                            onValueChange = { opponentName = it },
                            label = { Text(stringResource(R.string.create_race_friend_name_label)) },
                            placeholder = { Text(stringResource(R.string.label_friend)) },
                            singleLine = true,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("friend_name_input"),
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedBorderColor = LimeAccent,
                                unfocusedBorderColor = PanelBorder,
                                focusedLabelColor = LimeAccent,
                                unfocusedLabelColor = TextSecondary,
                                focusedTextColor = TextPrimary,
                                unfocusedTextColor = TextPrimary,
                                cursorColor = LimeAccent
                            )
                        )

                        Spacer(modifier = Modifier.height(12.dp))

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = stringResource(R.string.create_race_invite_code_label),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = TextMuted
                                )
                                Text(
                                    text = when {
                                        inviteCode.isNotEmpty() -> inviteCode
                                        inviteError != null -> stringResource(R.string.create_race_invite_unavailable)
                                        else -> stringResource(R.string.create_race_invite_generating)
                                    },
                                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                                    color = if (inviteError != null && inviteCode.isEmpty()) StatusWarning else LimeAccent
                                )
                                inviteError?.let { err ->
                                    Text(
                                        text = err,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = TextSecondary
                                    )
                                }
                            }
                            OutlinedButton(
                                onClick = {
                                    scope.launch {
                                        val code = if (inviteCode.isNotEmpty()) {
                                            inviteCode
                                        } else {
                                            val dur = when (selectedMode) {
                                                RaceMode.SPRINT -> selectedSprintMinutes
                                                RaceMode.ENDURANCE -> 24 * 60
                                                RaceMode.SOLO -> 0
                                            }
                                            onGenerateInviteCode(selectedMode, dur).getOrElse { err ->
                                                inviteError = err.message ?: context.getString(R.string.create_race_invite_server_err)
                                                ""
                                            }.also { if (it.isNotEmpty()) { inviteCode = it; inviteError = null } }
                                        }
                                        if (code.isNotEmpty()) {
                                            val shared = shareRaceInvite(context, opponentName, selectedMode, code)
                                            if (!shared) {
                                                inviteError = context.getString(R.string.create_race_invite_server_err)
                                            }
                                        }
                                    }
                                },
                                shape = RoundedCornerShape(12.dp),
                                border = BorderStroke(1.dp, LimeAccent),
                                modifier = Modifier.testTag("share_invite_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Share,
                                    contentDescription = null,
                                    tint = LimeAccent,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(stringResource(R.string.create_race_send_invite), color = LimeAccent)
                            }
                        }

                        if (selectedMode == RaceMode.SOLO) {
                            Spacer(modifier = Modifier.height(10.dp))
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = stringResource(R.string.create_race_friendly_toggle),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = TextSecondary
                                )
                                Switch(
                                    checked = friendlyMode,
                                    onCheckedChange = { friendlyMode = it },
                                    colors = SwitchDefaults.colors(
                                        checkedThumbColor = OnLimeDark,
                                        checkedTrackColor = LimeAccent
                                    )
                                )
                            }
                        }
                    }
                }
            }

            // Permission rationale warning if denied
            if (permissionDeniedWarning) {
                item {
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = StatusWarning.copy(alpha = 0.14f),
                        border = BorderStroke(1.dp, StatusWarning.copy(alpha = 0.6f)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.padding(14.dp),
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.LocationOn,
                                contentDescription = null,
                                tint = StatusWarning
                            )
                            Text(
                                text = stringResource(R.string.create_race_location_warning),
                                style = MaterialTheme.typography.bodySmall,
                                color = TextPrimary
                            )
                        }
                    }
                }
            }

            // Primary CTA Button
            item {
                Button(
                    onClick = { requestPermissionsAndStart() },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(56.dp)
                        .testTag("create_race_cta_button"),
                    shape = RoundedCornerShape(16.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = LimeAccent,
                        contentColor = OnLimeDark
                    )
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.DirectionsRun,
                        contentDescription = null,
                        modifier = Modifier.size(22.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = stringResource(
                            if (selectedMode == RaceMode.SOLO) R.string.create_race_cta_start_run else R.string.create_race_cta_create_race
                        ),
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold)
                    )
                }
            }
        }
    }
}

@Composable
private fun ModeSegmentButton(
    label: String,
    icon: ImageVector,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        onClick = onClick,
        modifier = modifier.height(48.dp),
        shape = RoundedCornerShape(14.dp),
        color = if (selected) LimeAccentMuted else Color.Transparent,
        border = if (selected) BorderStroke(1.dp, LimeAccent.copy(alpha = 0.45f)) else null
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = if (selected) LimeAccent else TextSecondary,
                modifier = Modifier.size(18.dp)
            )
            Spacer(modifier = Modifier.width(5.dp))
            Text(
                text = label,
                style = MaterialTheme.typography.labelLarge,
                color = if (selected) TextPrimary else TextSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun DurationGridCard(
    minutes: Int,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val language = LocalAppLanguage.current
    Surface(
        onClick = onClick,
        modifier = modifier.height(88.dp),
        shape = RoundedCornerShape(18.dp),
        color = if (selected) LimeAccentMuted.copy(alpha = 0.55f) else CharcoalPanel,
        border = BorderStroke(
            width = if (selected) 1.6.dp else 1.dp,
            color = if (selected) LimeAccent else PanelBorder
        )
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(12.dp)
        ) {
            if (selected) {
                Icon(
                    imageVector = Icons.Rounded.CheckCircle,
                    contentDescription = stringResource(R.string.label_selected),
                    tint = LimeAccent,
                    modifier = Modifier
                        .size(20.dp)
                        .align(Alignment.TopEnd)
                )
            }
            Column(
                modifier = Modifier.align(Alignment.Center),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text(
                    text = LocaleManager.formatInteger(minutes, language),
                    style = MetricCardStyle.copy(fontSize = MaterialTheme.typography.displaySmall.fontSize),
                    color = if (selected) LimeAccent else TextPrimary
                )
                Text(
                    text = stringResource(R.string.unit_min),
                    style = MaterialTheme.typography.bodySmall,
                    color = if (selected) LimeAccent else TextSecondary
                )
            }
        }
    }
}

@Composable
private fun RaceTypeCard(
    title: String,
    subtitle: String,
    icon: ImageVector,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        onClick = onClick,
        modifier = modifier.height(78.dp),
        shape = RoundedCornerShape(18.dp),
        color = if (selected) LimeAccentMuted.copy(alpha = 0.5f) else CharcoalPanel,
        border = BorderStroke(
            width = if (selected) 1.6.dp else 1.dp,
            color = if (selected) LimeAccent else PanelBorder
        )
    ) {
        Row(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = if (selected) LimeAccent else TextSecondary,
                modifier = Modifier.size(24.dp)
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleSmall,
                    color = TextPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = TextSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Box(
                modifier = Modifier
                    .size(20.dp)
                    .clip(CircleShape)
                    .background(if (selected) LimeAccent else Color.Transparent)
                    .border(
                        1.5.dp,
                        if (selected) LimeAccent else TextMuted,
                        CircleShape
                    ),
                contentAlignment = Alignment.Center
            ) {
                if (selected) {
                    Icon(
                        imageVector = Icons.Rounded.CheckCircle,
                        contentDescription = null,
                        tint = OnLimeDark,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
        }
    }
}

private fun shareRaceInvite(
    context: Context,
    friendName: String,
    mode: RaceMode,
    inviteCode: String
): Boolean {
    val localized = LocaleManager.createLocalizedContext(context)
    val targetName = friendName.trim().ifEmpty { localized.getString(R.string.label_friend) }
    val modeLabel = localized.getString(mode.fullLabelRes())
    val shareText = localized.getString(R.string.create_race_share_text, targetName, modeLabel, inviteCode)
    val intent = Intent(Intent.ACTION_SEND).apply {
        type = "text/plain"
        putExtra(Intent.EXTRA_SUBJECT, localized.getString(R.string.create_race_share_subject))
        putExtra(Intent.EXTRA_TEXT, shareText)
    }
    val chooser = Intent.createChooser(intent, localized.getString(R.string.create_race_share_chooser)).apply {
        if (context.findActivity() == null) {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
    }
    return try {
        context.startActivity(chooser)
        true
    } catch (_: ActivityNotFoundException) {
        false
    } catch (_: SecurityException) {
        false
    }
}
