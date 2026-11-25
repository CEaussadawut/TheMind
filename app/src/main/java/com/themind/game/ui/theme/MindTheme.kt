package com.themind.game.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import com.themind.game.core.contract.MindPalette

/**
 * BASELINE STUB — EXCLUSIVE TO CLAUDE #2 (Visual Graphics, Shaders & Card UI).
 * Enhance typography scale, shapes, and extended color tokens while preserving
 * `TheMindTheme` and `MindTypography`.
 */
private val MindDarkColorScheme = darkColorScheme(
    primary = MindPalette.AstralCyan,
    onPrimary = MindPalette.VoidIndigo,
    secondary = MindPalette.CosmicMagenta,
    onSecondary = MindPalette.RabbitWhite,
    tertiary = MindPalette.CosmicViolet,
    onTertiary = MindPalette.RabbitWhite,
    background = MindPalette.VoidIndigo,
    onBackground = MindPalette.RabbitWhite,
    surface = MindPalette.DeepCosmos,
    onSurface = MindPalette.RabbitWhite,
    surfaceVariant = MindPalette.NebulaIndigo,
    onSurfaceVariant = MindPalette.MistSilver,
    error = MindPalette.CrimsonFracture,
    onError = MindPalette.RabbitWhite
)

val MindTypography = Typography(
    displayLarge = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Black,
        fontSize = 54.sp,
        letterSpacing = 6.sp
    ),
    displayMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.ExtraBold,
        fontSize = 36.sp,
        letterSpacing = 3.sp
    ),
    headlineMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Bold,
        fontSize = 24.sp,
        letterSpacing = 1.5.sp
    ),
    titleMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.SemiBold,
        fontSize = 16.sp,
        letterSpacing = 1.sp
    ),
    bodyMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Normal,
        fontSize = 14.sp,
        lineHeight = 20.sp
    ),
    labelLarge = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Bold,
        fontSize = 14.sp,
        letterSpacing = 1.5.sp
    )
)

@Composable
fun TheMindTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = MindDarkColorScheme,
        typography = MindTypography,
        content = content
    )
}
