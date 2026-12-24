package com.example.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

private val LightColors = lightColorScheme(
    primary = AvaRoyalBlue,
    onPrimary = Color.White,
    primaryContainer = AvaBlueTint,
    onPrimaryContainer = AvaNavyDark,
    secondary = AvaCobaltHover,
    onSecondary = Color.White,
    secondaryContainer = AvaBlueSoft,
    onSecondaryContainer = AvaRoyalBlue,
    tertiary = StatusValidFg,
    onTertiary = Color.White,
    tertiaryContainer = StatusValidBgLight,
    onTertiaryContainer = Color(0xFF14532D),
    error = StatusExpiredFg,
    onError = Color.White,
    errorContainer = StatusExpiredBgLight,
    onErrorContainer = Color(0xFF991B1B),
    background = SlateBgLight,
    onBackground = SlateTextPrimaryLight,
    surface = SlateSurfaceLight,
    onSurface = SlateTextPrimaryLight,
    surfaceVariant = SlateSurfaceVariantLight,
    onSurfaceVariant = SlateTextMutedLight,
    outline = SlateBorderLight,
    outlineVariant = Color(0xFFE9EEF5)
)

private val DarkColors = darkColorScheme(
    primary = Color(0xFF60A5FA),
    onPrimary = AvaNavyDark,
    primaryContainer = AvaRoyalBlue,
    onPrimaryContainer = Color(0xFFDBEAFE),
    secondary = Color(0xFF93C5FD),
    onSecondary = AvaNavyDark,
    secondaryContainer = AvaNavySurface,
    onSecondaryContainer = Color(0xFFBFDBFE),
    tertiary = Color(0xFF4ADE80),
    onTertiary = Color(0xFF052E16),
    tertiaryContainer = StatusValidBgDark,
    onTertiaryContainer = Color(0xFFBBF7D0),
    error = Color(0xFFF87171),
    onError = Color(0xFF450A0A),
    errorContainer = StatusExpiredBgDark,
    onErrorContainer = Color(0xFFFECACA),
    background = SlateBgDark,
    onBackground = SlateTextPrimaryDark,
    surface = SlateSurfaceDark,
    onSurface = SlateTextPrimaryDark,
    surfaceVariant = SlateSurfaceVariantDark,
    onSurfaceVariant = SlateTextMutedDark,
    outline = SlateBorderDark,
    outlineVariant = Color(0xFF1F2A3B)
)

val AvaShapes = Shapes(
    small = RoundedCornerShape(8.dp),
    medium = RoundedCornerShape(12.dp),
    large = RoundedCornerShape(16.dp),
    extraLarge = RoundedCornerShape(22.dp)
)

@Composable
fun AvaFleetTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit
) {
    val colorScheme = if (darkTheme) DarkColors else LightColors
    MaterialTheme(
        colorScheme = colorScheme,
        typography = AppTypography,
        shapes = AvaShapes,
        content = content
    )
}
