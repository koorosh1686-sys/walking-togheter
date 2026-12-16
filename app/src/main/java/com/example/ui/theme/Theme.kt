package com.example.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.dp

private val WalkingTogetherDarkColorScheme = darkColorScheme(
    primary = LimeAccent,
    onPrimary = OnLimeDark,
    primaryContainer = LimeAccentMuted,
    onPrimaryContainer = LimeAccent,
    secondary = LimeAccentSoft,
    onSecondary = OnLimeDark,
    secondaryContainer = CharcoalElevated,
    onSecondaryContainer = TextPrimary,
    tertiary = StatusValid,
    onTertiary = OnLimeDark,
    background = DeepForestBackground,
    onBackground = TextPrimary,
    surface = CharcoalPanel,
    onSurface = TextPrimary,
    surfaceVariant = CharcoalElevated,
    onSurfaceVariant = TextSecondary,
    outline = PanelBorder,
    outlineVariant = PanelBorderStrong,
    error = StatusInvalid,
    onError = OnLimeDark
)

val WalkingTogetherShapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp),
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(18.dp),
    large = RoundedCornerShape(24.dp),
    extraLarge = RoundedCornerShape(28.dp)
)

@Composable
fun WalkingTogetherTheme(
    content: @Composable () -> Unit
) {
    MaterialTheme(
        colorScheme = WalkingTogetherDarkColorScheme,
        typography = WalkingTogetherTypography,
        shapes = WalkingTogetherShapes,
        content = content
    )
}
