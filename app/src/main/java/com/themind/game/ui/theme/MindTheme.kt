package com.themind.game.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.LocalTextSelectionColors
import androidx.compose.foundation.text.selection.TextSelectionColors
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.themind.game.core.contract.MindPalette

/**
 * The Mind theme (Claude #2 — Graphics).
 *
 * Frozen public API: [TheMindTheme] and [MindTypography]. Extended tokens (spectrum colours,
 * motion, shapes, glass tints) live in MindTokens.kt.
 */
private val MindDarkColorScheme = darkColorScheme(
    primary = MindPalette.AstralCyan,
    onPrimary = MindPalette.VoidIndigo,
    primaryContainer = Color(0xFF0C3A4A),
    onPrimaryContainer = MindPalette.RabbitWhite,
    secondary = MindPalette.CosmicMagenta,
    onSecondary = MindPalette.RabbitWhite,
    secondaryContainer = Color(0xFF4A1233),
    onSecondaryContainer = MindPalette.RabbitWhite,
    tertiary = MindPalette.CosmicViolet,
    onTertiary = MindPalette.RabbitWhite,
    tertiaryContainer = Color(0xFF2A1758),
    onTertiaryContainer = MindPalette.RabbitWhite,
    background = MindPalette.VoidIndigo,
    onBackground = MindPalette.RabbitWhite,
    surface = MindPalette.DeepCosmos,
    onSurface = MindPalette.RabbitWhite,
    surfaceVariant = MindPalette.NebulaIndigo,
    onSurfaceVariant = MindPalette.MistSilver,
    surfaceTint = MindPalette.AstralCyan,
    surfaceDim = MindPalette.VoidIndigo,
    surfaceBright = MindPalette.NebulaIndigo,
    surfaceContainerLowest = MindPalette.VoidIndigo,
    surfaceContainerLow = Color(0xFF0B0E22),
    surfaceContainer = MindPalette.DeepCosmos,
    surfaceContainerHigh = Color(0xFF141938),
    surfaceContainerHighest = MindPalette.NebulaIndigo,
    inverseSurface = MindPalette.RabbitWhite,
    inverseOnSurface = MindPalette.VoidIndigo,
    inversePrimary = Color(0xFF00687A),
    outline = MindPalette.MistMuted,
    outlineVariant = Color(0xFF2B3360),
    scrim = Color(0xFF000000),
    error = MindPalette.CrimsonFracture,
    onError = MindPalette.RabbitWhite,
    errorContainer = Color(0xFF4D0A1A),
    onErrorContainer = MindPalette.RabbitWhite
)

val MindTypography = Typography(
    displayLarge = TextStyle(
        fontFamily = MindFonts.Display,
        fontWeight = FontWeight.Black,
        fontSize = 54.sp,
        lineHeight = 60.sp,
        letterSpacing = 6.sp
    ),
    displayMedium = TextStyle(
        fontFamily = MindFonts.Display,
        fontWeight = FontWeight.ExtraBold,
        fontSize = 36.sp,
        lineHeight = 42.sp,
        letterSpacing = 3.sp
    ),
    displaySmall = TextStyle(
        fontFamily = MindFonts.Display,
        fontWeight = FontWeight.ExtraBold,
        fontSize = 30.sp,
        lineHeight = 36.sp,
        letterSpacing = 2.sp
    ),
    headlineLarge = TextStyle(
        fontFamily = MindFonts.Display,
        fontWeight = FontWeight.Bold,
        fontSize = 28.sp,
        lineHeight = 34.sp,
        letterSpacing = 2.sp
    ),
    headlineMedium = TextStyle(
        fontFamily = MindFonts.Display,
        fontWeight = FontWeight.Bold,
        fontSize = 24.sp,
        lineHeight = 30.sp,
        letterSpacing = 1.5.sp
    ),
    headlineSmall = TextStyle(
        fontFamily = MindFonts.Display,
        fontWeight = FontWeight.Bold,
        fontSize = 20.sp,
        lineHeight = 26.sp,
        letterSpacing = 1.2.sp
    ),
    titleLarge = TextStyle(
        fontFamily = MindFonts.Display,
        fontWeight = FontWeight.Black,
        fontSize = 20.sp,
        lineHeight = 26.sp,
        letterSpacing = 2.4.sp
    ),
    titleMedium = TextStyle(
        fontFamily = MindFonts.Display,
        fontWeight = FontWeight.SemiBold,
        fontSize = 16.sp,
        lineHeight = 22.sp,
        letterSpacing = 1.sp
    ),
    titleSmall = TextStyle(
        fontFamily = MindFonts.Display,
        fontWeight = FontWeight.SemiBold,
        fontSize = 14.sp,
        lineHeight = 20.sp,
        letterSpacing = 0.8.sp
    ),
    bodyLarge = TextStyle(
        fontFamily = MindFonts.Display,
        fontWeight = FontWeight.Normal,
        fontSize = 16.sp,
        lineHeight = 23.sp,
        letterSpacing = 0.2.sp
    ),
    bodyMedium = TextStyle(
        fontFamily = MindFonts.Display,
        fontWeight = FontWeight.Normal,
        fontSize = 14.sp,
        lineHeight = 20.sp
    ),
    bodySmall = TextStyle(
        fontFamily = MindFonts.Display,
        fontWeight = FontWeight.Normal,
        fontSize = 12.sp,
        lineHeight = 17.sp,
        letterSpacing = 0.2.sp
    ),
    labelLarge = TextStyle(
        fontFamily = MindFonts.Display,
        fontWeight = FontWeight.Bold,
        fontSize = 14.sp,
        letterSpacing = 1.5.sp
    ),
    labelMedium = TextStyle(
        fontFamily = MindFonts.Display,
        fontWeight = FontWeight.Bold,
        fontSize = 12.sp,
        letterSpacing = 1.4.sp
    ),
    labelSmall = TextStyle(
        fontFamily = MindFonts.Display,
        fontWeight = FontWeight.Bold,
        fontSize = 10.sp,
        letterSpacing = 1.6.sp
    )
)

private val MindMaterialShapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp),
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(18.dp),
    large = RoundedCornerShape(24.dp),
    extraLarge = RoundedCornerShape(32.dp)
)

private val MindSelectionColors = TextSelectionColors(
    handleColor = MindPalette.AstralCyan,
    backgroundColor = MindPalette.AstralCyan.copy(alpha = 0.32f)
)

@Composable
fun TheMindTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = MindDarkColorScheme,
        typography = MindTypography,
        shapes = MindMaterialShapes
    ) {
        CompositionLocalProvider(
            LocalContentColor provides MindPalette.RabbitWhite,
            LocalTextSelectionColors provides MindSelectionColors,
            content = content
        )
    }
}
