package com.example.ui.screens

import android.util.Patterns
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.DirectionsRun
import androidx.compose.material.icons.rounded.Email
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.domain.model.AuthActionState
import com.example.i18n.AppLanguage
import com.example.ui.components.FitnessPanelCard
import com.example.ui.components.LanguagePickerChip
import com.example.ui.components.LanguagePickerDialog
import com.example.ui.theme.CharcoalPanel
import com.example.ui.theme.LimeAccent
import com.example.ui.theme.LimeAccentMuted
import com.example.ui.theme.OnLimeDark
import com.example.ui.theme.PanelBorder
import com.example.ui.theme.StatusInvalid
import com.example.ui.theme.StatusValid
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary

@Composable
fun SignUpScreen(
    initialSignInMode: Boolean = false,
    currentLanguage: AppLanguage = AppLanguage.ENGLISH,
    onSelectLanguage: (AppLanguage) -> Unit = {},
    authState: AuthActionState = AuthActionState(),
    onClearAuthFeedback: () -> Unit = {},
    onBackToIntro: () -> Unit,
    onRegisterAccount: (
        displayName: String,
        email: String,
        password: String,
        weightKg: Float,
        dailyGoalKm: Float
    ) -> Unit,
    onSignInAccount: (email: String, password: String) -> Unit,
    onSendPasswordReset: (email: String) -> Unit = {},
    onConfirmPasswordReset: (email: String, code: String, newPassword: String) -> Unit = { _, _, _ -> },
    onContinueAsGuest: (displayName: String, weightKg: Float) -> Unit,
    modifier: Modifier = Modifier
) {
    BackHandler { onBackToIntro() }

    var isSignInMode by rememberSaveable(initialSignInMode) { mutableStateOf(initialSignInMode) }
    var fullName by rememberSaveable { mutableStateOf("") }
    var email by rememberSaveable { mutableStateOf("") }
    var password by rememberSaveable { mutableStateOf("") }
    var weightText by rememberSaveable { mutableStateOf("70") }
    var dailyGoalText by rememberSaveable { mutableStateOf("5") }
    var passwordVisible by rememberSaveable { mutableStateOf(false) }
    var localErrorResId by rememberSaveable { mutableIntStateOf(0) }
    var showForgotPasswordDialog by rememberSaveable { mutableStateOf(false) }
    var showLanguagePicker by remember { mutableStateOf(false) }

    val textFieldColors = OutlinedTextFieldDefaults.colors(
        focusedBorderColor = LimeAccent,
        unfocusedBorderColor = PanelBorder,
        focusedLabelColor = LimeAccent,
        unfocusedLabelColor = TextSecondary,
        focusedTextColor = TextPrimary,
        unfocusedTextColor = TextPrimary,
        cursorColor = LimeAccent
    )

    fun validateAndSubmit() {
        val trimmedEmail = email.trim()
        val trimmedName = fullName.trim()
        val isEmailValid = Patterns.EMAIL_ADDRESS.matcher(trimmedEmail).matches()

        if (!isSignInMode && trimmedName.length < 2) {
            localErrorResId = R.string.auth_err_name_short
            return
        }
        if (!isEmailValid) {
            localErrorResId = R.string.auth_err_email_invalid
            return
        }
        val minPasswordLen = if (isSignInMode) 6 else 8
        if (password.length < minPasswordLen || password.length > 72) {
            localErrorResId = R.string.auth_err_password_short
            return
        }

        localErrorResId = 0
        onClearAuthFeedback()
        if (isSignInMode) {
            onSignInAccount(trimmedEmail, password)
        } else {
            val weight = weightText.toFloatOrNull()?.coerceIn(30f, 250f) ?: 70f
            val goal = dailyGoalText.toFloatOrNull()?.coerceIn(1f, 50f) ?: 5f
            onRegisterAccount(trimmedName, trimmedEmail, password, weight, goal)
        }
    }

    val displayedError = when {
        localErrorResId != 0 -> stringResource(localErrorResId)
        authState.errorResId != null -> if (authState.messageArg != null) {
            stringResource(authState.errorResId, authState.messageArg)
        } else {
            stringResource(authState.errorResId)
        }
        else -> authState.errorMessage
    }
    val displayedInfo = when {
        authState.infoResId != null -> if (authState.messageArg != null) {
            stringResource(authState.infoResId, authState.messageArg)
        } else {
            stringResource(authState.infoResId)
        }
        else -> authState.infoMessage
    }
    val guestDefaultName = stringResource(R.string.auth_guest_default_name)

    Box(
        modifier = modifier.fillMaxSize(),
        contentAlignment = Alignment.TopCenter
    ) {
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 600.dp),
            contentPadding = PaddingValues(horizontal = 22.dp, vertical = 18.dp),
            verticalArrangement = Arrangement.spacedBy(18.dp)
        ) {
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    IconButton(
                        onClick = onBackToIntro,
                        modifier = Modifier.testTag("signup_back_button")
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                            contentDescription = stringResource(R.string.auth_back_to_intro_cd),
                            tint = TextPrimary
                        )
                    }

                    Row(
                        modifier = Modifier
                            .weight(1f)
                            .padding(horizontal = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(30.dp)
                                .clip(RoundedCornerShape(8.dp))
                                .background(LimeAccentMuted)
                                .border(1.dp, LimeAccent.copy(alpha = 0.4f), RoundedCornerShape(8.dp)),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Rounded.DirectionsRun,
                                contentDescription = null,
                                tint = LimeAccent,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                        Text(
                            text = stringResource(R.string.app_name),
                            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                            color = TextPrimary,
                            maxLines = 1,
                            overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis
                        )
                    }
                    LanguagePickerChip(
                        currentLanguage = currentLanguage,
                        onClick = { showLanguagePicker = true }
                    )
                }
            }

            item {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        text = stringResource(
                            if (isSignInMode) R.string.auth_welcome_back else R.string.auth_create_account_title
                        ),
                        style = MaterialTheme.typography.displayMedium,
                        color = TextPrimary
                    )
                    Text(
                        text = stringResource(
                            if (isSignInMode) R.string.auth_signin_subtitle else R.string.auth_signup_subtitle
                        ),
                        style = MaterialTheme.typography.bodyMedium,
                        color = TextSecondary
                    )
                }
            }

            item {
                Surface(
                    shape = RoundedCornerShape(16.dp),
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
                        AuthSegmentTab(
                            label = stringResource(R.string.auth_tab_signup),
                            selected = !isSignInMode,
                            onClick = {
                                isSignInMode = false
                                localErrorResId = 0
                                onClearAuthFeedback()
                            },
                            modifier = Modifier
                                .weight(1f)
                                .testTag("auth_tab_signup")
                        )
                        AuthSegmentTab(
                            label = stringResource(R.string.auth_tab_signin),
                            selected = isSignInMode,
                            onClick = {
                                isSignInMode = true
                                localErrorResId = 0
                                onClearAuthFeedback()
                            },
                            modifier = Modifier
                                .weight(1f)
                                .testTag("auth_tab_signin")
                        )
                    }
                }
            }

            item {
                FitnessPanelCard {
                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        AnimatedVisibility(visible = !isSignInMode) {
                            OutlinedTextField(
                                value = fullName,
                                onValueChange = { fullName = it },
                                label = { Text(stringResource(R.string.auth_field_full_name)) },
                                leadingIcon = {
                                    Icon(
                                        imageVector = Icons.Rounded.Person,
                                        contentDescription = null,
                                        tint = LimeAccent
                                    )
                                },
                                singleLine = true,
                                enabled = !authState.isLoading,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("signup_name_input"),
                                colors = textFieldColors
                            )
                        }

                        OutlinedTextField(
                            value = email,
                            onValueChange = { email = it },
                            label = { Text(stringResource(R.string.auth_field_email)) },
                            leadingIcon = {
                                Icon(
                                    imageVector = Icons.Rounded.Email,
                                    contentDescription = null,
                                    tint = LimeAccent
                                )
                            },
                            singleLine = true,
                            enabled = !authState.isLoading,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("signup_email_input"),
                            colors = textFieldColors
                        )

                        OutlinedTextField(
                            value = password,
                            onValueChange = { password = it },
                            label = { Text(stringResource(R.string.auth_field_password)) },
                            leadingIcon = {
                                Icon(
                                    imageVector = Icons.Rounded.Lock,
                                    contentDescription = null,
                                    tint = LimeAccent
                                )
                            },
                            trailingIcon = {
                                IconButton(
                                    onClick = { passwordVisible = !passwordVisible },
                                    modifier = Modifier.testTag("signup_password_toggle")
                                ) {
                                    Icon(
                                        imageVector = if (passwordVisible) {
                                            Icons.Rounded.VisibilityOff
                                        } else {
                                            Icons.Rounded.Visibility
                                        },
                                        contentDescription = stringResource(
                                            if (passwordVisible) {
                                                R.string.auth_hide_password_cd
                                            } else {
                                                R.string.auth_show_password_cd
                                            }
                                        ),
                                        tint = TextSecondary
                                    )
                                }
                            },
                            visualTransformation = if (passwordVisible) {
                                VisualTransformation.None
                            } else {
                                PasswordVisualTransformation()
                            },
                            singleLine = true,
                            enabled = !authState.isLoading,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("signup_password_input"),
                            colors = textFieldColors
                        )

                        if (isSignInMode) {
                            Box(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.CenterEnd) {
                                TextButton(
                                    onClick = { showForgotPasswordDialog = true },
                                    enabled = !authState.isLoading,
                                    modifier = Modifier.testTag("signup_forgot_password_button")
                                ) {
                                    Text(stringResource(R.string.auth_forgot_password), color = LimeAccent)
                                }
                            }
                        }

                        AnimatedVisibility(visible = !isSignInMode) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                OutlinedTextField(
                                    value = weightText,
                                    onValueChange = { weightText = it.filter { ch -> ch.isDigit() } },
                                    label = { Text(stringResource(R.string.auth_field_weight_kg)) },
                                    singleLine = true,
                                    enabled = !authState.isLoading,
                                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                    modifier = Modifier
                                        .weight(1f)
                                        .testTag("signup_weight_input"),
                                    colors = textFieldColors
                                )
                                OutlinedTextField(
                                    value = dailyGoalText,
                                    onValueChange = { dailyGoalText = it.filter { ch -> ch.isDigit() } },
                                    label = { Text(stringResource(R.string.auth_field_daily_goal_km)) },
                                    singleLine = true,
                                    enabled = !authState.isLoading,
                                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                    modifier = Modifier
                                        .weight(1f)
                                        .testTag("signup_goal_input"),
                                    colors = textFieldColors
                                )
                            }
                        }

                        if (displayedError != null) {
                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = StatusInvalid.copy(alpha = 0.14f),
                                border = BorderStroke(1.dp, StatusInvalid.copy(alpha = 0.5f))
                            ) {
                                Text(
                                    text = displayedError,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = StatusInvalid,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(10.dp)
                                )
                            }
                        }

                        if (displayedInfo != null && displayedError == null) {
                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = StatusValid.copy(alpha = 0.14f),
                                border = BorderStroke(1.dp, StatusValid.copy(alpha = 0.5f))
                            ) {
                                Text(
                                    text = displayedInfo,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = StatusValid,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(10.dp)
                                )
                            }
                        }

                        Spacer(modifier = Modifier.height(4.dp))

                        Button(
                            onClick = { validateAndSubmit() },
                            enabled = !authState.isLoading,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(54.dp)
                                .testTag("signup_submit_button"),
                            shape = RoundedCornerShape(16.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = LimeAccent,
                                contentColor = OnLimeDark
                            )
                        ) {
                            if (authState.isLoading) {
                                CircularProgressIndicator(
                                    color = OnLimeDark,
                                    strokeWidth = 2.5.dp,
                                    modifier = Modifier.size(22.dp)
                                )
                            } else {
                                Text(
                                    text = stringResource(
                                        if (isSignInMode) R.string.auth_btn_signin else R.string.auth_btn_create_account
                                    ),
                                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold)
                                )
                            }
                        }
                    }
                }
            }

            item {
                Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        HorizontalDivider(modifier = Modifier.weight(1f), color = PanelBorder)
                        Text(
                            text = stringResource(R.string.action_or),
                            style = MaterialTheme.typography.labelSmall,
                            color = TextMuted
                        )
                        HorizontalDivider(modifier = Modifier.weight(1f), color = PanelBorder)
                    }

                    OutlinedButton(
                        onClick = {
                            val weight = weightText.toFloatOrNull()?.coerceIn(30f, 250f) ?: 70f
                            val guestName = fullName.trim().ifBlank { guestDefaultName }
                            onContinueAsGuest(guestName, weight)
                        },
                        enabled = !authState.isLoading,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(52.dp)
                            .testTag("signup_guest_button"),
                        shape = RoundedCornerShape(16.dp),
                        border = BorderStroke(1.dp, PanelBorder),
                        colors = ButtonDefaults.outlinedButtonColors(
                            containerColor = CharcoalPanel,
                            contentColor = TextPrimary
                        )
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.DirectionsRun,
                            contentDescription = null,
                            tint = LimeAccent,
                            modifier = Modifier.size(20.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = stringResource(R.string.auth_btn_guest),
                            style = MaterialTheme.typography.labelLarge
                        )
                    }
                }
            }
        }
    }

    if (showForgotPasswordDialog) {
        var resetEmail by rememberSaveable { mutableStateOf(email.trim()) }
        var resetCode by rememberSaveable { mutableStateOf("") }
        var newPassword by rememberSaveable { mutableStateOf("") }
        var enterCodeStep by rememberSaveable { mutableStateOf(false) }
        val emailValid = Patterns.EMAIL_ADDRESS.matcher(resetEmail.trim()).matches()
        val confirmValid = emailValid && resetCode.trim().length == 6 && newPassword.length in 8..72

        AlertDialog(
            onDismissRequest = { showForgotPasswordDialog = false },
            containerColor = CharcoalPanel,
            title = { Text(stringResource(R.string.auth_reset_title), color = TextPrimary) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = stringResource(R.string.auth_reset_desc),
                        style = MaterialTheme.typography.bodySmall,
                        color = TextSecondary
                    )
                    OutlinedTextField(
                        value = resetEmail,
                        onValueChange = { resetEmail = it },
                        label = { Text(stringResource(R.string.auth_field_email)) },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email),
                        colors = textFieldColors
                    )
                    if (enterCodeStep) {
                        OutlinedTextField(
                            value = resetCode,
                            onValueChange = { resetCode = it.filter(Char::isDigit).take(6) },
                            label = { Text(stringResource(R.string.auth_reset_code_label)) },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            colors = textFieldColors
                        )
                        OutlinedTextField(
                            value = newPassword,
                            onValueChange = { newPassword = it.take(72) },
                            label = { Text(stringResource(R.string.auth_reset_new_password)) },
                            singleLine = true,
                            visualTransformation = PasswordVisualTransformation(),
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                            colors = textFieldColors
                        )
                    } else {
                        TextButton(onClick = { enterCodeStep = true }) {
                            Text(stringResource(R.string.auth_reset_have_code), color = LimeAccent)
                        }
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        if (enterCodeStep && confirmValid) {
                            onConfirmPasswordReset(resetEmail.trim(), resetCode.trim(), newPassword)
                            showForgotPasswordDialog = false
                        } else if (!enterCodeStep && emailValid) {
                            onSendPasswordReset(resetEmail.trim())
                            enterCodeStep = true
                        }
                    },
                    enabled = if (enterCodeStep) confirmValid else emailValid,
                    colors = ButtonDefaults.buttonColors(containerColor = LimeAccent, contentColor = OnLimeDark)
                ) {
                    Text(
                        stringResource(if (enterCodeStep) R.string.auth_reset_confirm else R.string.auth_reset_send),
                        fontWeight = FontWeight.Bold
                    )
                }
            },
            dismissButton = {
                TextButton(onClick = { showForgotPasswordDialog = false }) {
                    Text(stringResource(R.string.action_cancel), color = TextSecondary)
                }
            }
        )
    }

    if (showLanguagePicker) {
        LanguagePickerDialog(
            currentLanguage = currentLanguage,
            onSelectLanguage = onSelectLanguage,
            onDismiss = { showLanguagePicker = false }
        )
    }
}

@Composable
private fun AuthSegmentTab(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        onClick = onClick,
        modifier = modifier.height(48.dp),
        shape = RoundedCornerShape(12.dp),
        color = if (selected) LimeAccentMuted else Color.Transparent,
        border = if (selected) BorderStroke(1.dp, LimeAccent.copy(alpha = 0.5f)) else null
    ) {
        Box(contentAlignment = Alignment.Center) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelLarge,
                color = if (selected) LimeAccent else TextSecondary
            )
        }
    }
}
