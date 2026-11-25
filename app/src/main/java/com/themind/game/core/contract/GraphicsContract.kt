package com.themind.game.core.contract

import androidx.compose.ui.graphics.Color

/**
 * FROZEN CONTRACT — Owned by Orchestrator.
 * Shared design tokens & particle event identifiers used across Claude #2 (Graphics/Shaders)
 * and Claude #3 (Screens/UX).
 *
 * Pre-generated bespoke artworks live in res/drawable-nodpi/:
 * - R.drawable.art_title_rabbit
 * - R.drawable.art_table_backdrop
 * - R.drawable.art_card_back
 * - R.drawable.art_life_rabbit
 * - R.drawable.art_shuriken_card
 * - R.drawable.art_number_card_bg
 */
object MindPalette {
    val VoidIndigo = Color(0xFF070816)
    val DeepCosmos = Color(0xFF0E122B)
    val NebulaIndigo = Color(0xFF181D42)
    val CosmicViolet = Color(0xFF7C3AED)
    val EtherealPurple = Color(0xFFA855F7)
    val CosmicMagenta = Color(0xFFE9358A)
    val NeonRose = Color(0xFFFF4D94)
    val AstralCyan = Color(0xFF2CE8F5)
    val ElectricBlue = Color(0xFF38BDF8)
    val SolarGold = Color(0xFFFFB547)
    val RabbitWhite = Color(0xFFF8FAFF)
    val MistSilver = Color(0xFFB4BFE0)
    val MistMuted = Color(0xFF6F7AA3)
    val CrimsonFracture = Color(0xFFFF2E54)
    val GlassSurface = Color(0x3314193A)
    val GlassBorder = Color(0x44B4BFE0)
}

enum class ParticleBurstType {
    NONE,
    SYNC_RIPPLE,
    CARD_PLAY,
    SHURIKEN_SLASH,
    MISTAKE_SHATTER,
    LEVEL_REWARD,
    VICTORY_SUPERNOVA
}

data class ParticleTrigger(
    val id: Long = 0L,
    val type: ParticleBurstType = ParticleBurstType.NONE,
    val accentColor: Color = MindPalette.AstralCyan
)
