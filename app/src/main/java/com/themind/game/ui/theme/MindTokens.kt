package com.themind.game.ui.theme

import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.Easing
import androidx.compose.animation.core.SpringSpec
import androidx.compose.animation.core.spring
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.DeviceFontFamilyName
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import com.themind.game.core.contract.MindPalette

/**
 * Extended design tokens for The Mind (Claude #2 — Graphics).
 *
 * Everything here builds on the frozen [MindPalette]; nothing in this file is part of the
 * frozen contract, so screens may use it freely but should not depend on exact values.
 */

/** Font families resolved from the device's system fonts (no bundled font assets required). */
object MindFonts {
    /** Clean geometric system sans for display numerals and titles. */
    val Display: FontFamily = FontFamily.SansSerif

    /**
     * Narrow system sans for card corner indices, so every index stays legible in a tight
     * 12-card fan. Falls back to the default sans on devices without the alias.
     */
    val Condensed: FontFamily = FontFamily(
        Font(DeviceFontFamilyName("sans-serif-condensed"), FontWeight.Normal),
        Font(DeviceFontFamilyName("sans-serif-condensed"), FontWeight.Medium),
        Font(DeviceFontFamilyName("sans-serif-condensed"), FontWeight.SemiBold),
        Font(DeviceFontFamilyName("sans-serif-condensed"), FontWeight.Bold),
        Font(DeviceFontFamilyName("sans-serif-condensed"), FontWeight.ExtraBold)
    )

    /** OpenType features for numerals that never jitter as values change. */
    const val TabularFigures = "tnum, lnum"
}

/** Text styles for card numerals and HUD figures (sizes are overridden per card size at draw time). */
object MindTextStyles {
    private val tightLineHeight = LineHeightStyle(
        alignment = LineHeightStyle.Alignment.Center,
        trim = LineHeightStyle.Trim.Both
    )

    val CardHeroNumeral = TextStyle(
        fontFamily = MindFonts.Display,
        fontWeight = FontWeight.Light,
        fontFeatureSettings = MindFonts.TabularFigures,
        letterSpacing = (-0.02).em,
        textAlign = TextAlign.Center,
        lineHeightStyle = tightLineHeight
    )

    val CardCornerIndex = TextStyle(
        fontFamily = MindFonts.Condensed,
        fontWeight = FontWeight.Bold,
        fontFeatureSettings = MindFonts.TabularFigures,
        letterSpacing = (-0.01).em,
        lineHeightStyle = tightLineHeight
    )

    val HudNumeral = TextStyle(
        fontFamily = MindFonts.Display,
        fontWeight = FontWeight.Black,
        fontFeatureSettings = MindFonts.TabularFigures,
        fontSize = 26.sp,
        letterSpacing = 0.5.sp,
        lineHeightStyle = tightLineHeight
    )

    val OverlineCaps = TextStyle(
        fontFamily = MindFonts.Display,
        fontWeight = FontWeight.Bold,
        fontSize = 9.sp,
        letterSpacing = 2.4.sp
    )

    val ButtonLabel = TextStyle(
        fontFamily = MindFonts.Display,
        fontWeight = FontWeight.ExtraBold,
        fontSize = 14.sp,
        letterSpacing = 1.8.sp
    )
}

/** Shapes shared across glass surfaces and cards. */
object MindShapes {
    /** Card corner radius as a fraction of the card width (matches a real bridge-size card). */
    const val CardCornerFraction = 0.085f
    val Panel = RoundedCornerShape(28.dp)
    val Pod = RoundedCornerShape(18.dp)
    val Chip = RoundedCornerShape(12.dp)
    val Badge = RoundedCornerShape(16.dp)
    val Button = RoundedCornerShape(18.dp)
    val MiniCard = RoundedCornerShape(9.dp)
}

/** Motion language: physical springs and expressive easing curves tuned for a 120 Hz panel. */
object MindMotion {
    val EaseOutExpo: Easing = CubicBezierEasing(0.16f, 1f, 0.3f, 1f)
    val EaseOutCubic: Easing = CubicBezierEasing(0.33f, 1f, 0.68f, 1f)
    val EaseInOutSine: Easing = CubicBezierEasing(0.37f, 0f, 0.63f, 1f)
    val EaseOutBack: Easing = CubicBezierEasing(0.34f, 1.56f, 0.64f, 1f)
    val EaseInCubic: Easing = CubicBezierEasing(0.32f, 0f, 0.67f, 0f)

    /** Card slots settling into the fan. */
    val CardSettle: SpringSpec<Float> = spring(dampingRatio = 0.82f, stiffness = 420f)

    /** A dragged card snapping back to its slot. */
    val CardReturn: SpringSpec<Float> = spring(dampingRatio = 0.62f, stiffness = 520f)

    /** Button and card press feedback. */
    val Press: SpringSpec<Float> = spring(dampingRatio = 0.55f, stiffness = 900f)

    /** Gentle glow/intensity changes. */
    val Glow: SpringSpec<Float> = spring(dampingRatio = 1f, stiffness = 140f)

    const val CardFlipMillis = 420
    const val HandFlipMillis = 180
    const val PulseMillis = 900
}

/**
 * Number-spectrum colours for a card value.
 * - 1..33: cool Astral Cyan
 * - 34..66: Cosmic Violet-Magenta
 * - 67..100: warm Solar Gold-Rose
 */
@Immutable
data class CardSpectrum(
    /** Main rim tint. */
    val primary: Color,
    /** Partner tint used for rim gradients. */
    val secondary: Color,
    /** Soft glow / coloured shadow tint. */
    val glow: Color,
    /** Light tint for corner numerals. */
    val ink: Color
)

object MindSpectrum {
    private val RoseGold = Color(0xFFFF7E9C)
    private val SolarWhiteGold = Color(0xFFFFD27A)

    fun forValue(value: Int): CardSpectrum {
        val v = value.coerceIn(1, 100)
        return when {
            v <= 33 -> {
                val t = (v - 1) / 32f
                val primary = lerp(MindPalette.AstralCyan, MindPalette.ElectricBlue, t)
                CardSpectrum(
                    primary = primary,
                    secondary = lerp(MindPalette.ElectricBlue, MindPalette.CosmicViolet, 0.35f + 0.3f * t),
                    glow = lerp(MindPalette.AstralCyan, MindPalette.ElectricBlue, t * 0.6f),
                    ink = lerp(MindPalette.RabbitWhite, primary, 0.38f)
                )
            }
            v <= 66 -> {
                val t = (v - 34) / 32f
                val primary = lerp(MindPalette.EtherealPurple, MindPalette.CosmicMagenta, t)
                CardSpectrum(
                    primary = primary,
                    secondary = lerp(MindPalette.CosmicViolet, MindPalette.NeonRose, t),
                    glow = lerp(MindPalette.CosmicViolet, MindPalette.CosmicMagenta, t),
                    ink = lerp(MindPalette.RabbitWhite, primary, 0.34f)
                )
            }
            else -> {
                val t = (v - 67) / 33f
                val primary = lerp(RoseGold, MindPalette.SolarGold, t)
                CardSpectrum(
                    primary = primary,
                    secondary = lerp(MindPalette.NeonRose, SolarWhiteGold, t),
                    glow = lerp(MindPalette.NeonRose, MindPalette.SolarGold, t),
                    ink = lerp(MindPalette.RabbitWhite, primary, 0.34f)
                )
            }
        }
    }
}

/** Translucent "frosted glass" tints layered over the cosmic table. */
object MindGlass {
    val FillTop = Color(0x2EB4BFE0)
    val FillBottom = Color(0x0FB4BFE0)
    val PanelTop = Color(0xF2141A3D)
    val PanelBottom = Color(0xF708091A)
    val Highlight = Color(0x59FFFFFF)
    val EdgeLight = Color(0x66D7DEFF)
    val EdgeDark = Color(0x14D7DEFF)
}
