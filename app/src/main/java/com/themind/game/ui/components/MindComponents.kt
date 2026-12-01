package com.themind.game.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.unit.dp
import com.themind.game.R
import com.themind.game.core.contract.MindPalette
import com.themind.game.core.contract.ParticleTrigger
import com.themind.game.core.model.LevelReward
import com.themind.game.core.model.MistakeSummary
import com.themind.game.core.model.PlayerPublicInfo
import com.themind.game.core.model.VoteState
import com.themind.game.ui.shaders.CosmicShaderBackdrop
import com.themind.game.ui.shaders.rememberLoopPhase
import kotlin.math.PI
import kotlin.math.sin

/**
 * The Mind component suite (Claude #2 — Graphics). FROZEN PUBLIC SIGNATURES.
 *
 * Every public composable below keeps the exact name and parameter list of the orchestration
 * contract; implementations live in the sibling files of this package:
 * - CardRendering.kt — number card face, card back, 3D flip
 * - HandFan.kt — curved drag-to-throw hand
 * - ConcentrationOrb.kt — the "touch the table" altar
 * - MindParticles.kt — 120 fps particle engine
 * - HudCards.kt — life, shuriken and level cards
 * - PresenceAndOverlays.kt — player pods, shuriken vote, mistake reveal
 * - GlassSurfaces.kt — frosted glass panel / button primitives
 */

/** Full-screen cosmic table: breathing backdrop art + AGSL nebula and telepathic FX. */
@Composable
fun CosmicBackground(
    tension: Float = 0f,
    pulseTrigger: Long = 0L,
    isMistakeFlash: Boolean = false,
    isShurikenSlash: Boolean = false,
    modifier: Modifier = Modifier,
    content: @Composable BoxScope.() -> Unit
) {
    val backdrop = rememberArt(R.drawable.art_table_backdrop)
    val drift = rememberLoopPhase(durationMillis = 28_000, label = "backdrop_drift")
    Box(modifier = modifier.fillMaxSize().background(MindPalette.VoidIndigo)) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            // A barely-perceptible slow zoom keeps the sacred-geometry table alive.
            val breathe = 1.012f + 0.012f * sin(drift.value * 2f * PI.toFloat())
            scale(breathe, pivot = center) {
                drawArtCover(backdrop, alpha = 0.92f)
            }
            drawRect(
                Brush.verticalGradient(
                    0f to MindPalette.VoidIndigo.copy(alpha = 0.55f),
                    0.18f to Color.Transparent,
                    0.82f to Color.Transparent,
                    1f to MindPalette.VoidIndigo.copy(alpha = 0.65f)
                )
            )
        }
        CosmicShaderBackdrop(
            tension = tension,
            pulseTrigger = pulseTrigger,
            isMistakeFlash = isMistakeFlash,
            isShurikenSlash = isShurikenSlash
        )
        content()
    }
}

/**
 * Tactile number card: artwork, number-spectrum aura, dual corner indices + hero numeral,
 * animated foil sheen when playable/highlighted, crimson fracture when [isErrorCard], and a
 * smooth 3D Y-axis flip whenever [isFaceDown] changes. Size it with a width (or height) modifier;
 * it keeps a 2:3 playing-card aspect ratio.
 */
@Composable
fun MindNumberCard(
    value: Int,
    modifier: Modifier = Modifier,
    isPlayable: Boolean = false,
    isHighlighted: Boolean = false,
    isFaceDown: Boolean = false,
    isErrorCard: Boolean = false,
    onClick: (() -> Unit)? = null
) {
    MindCardView(
        value = value,
        modifier = modifier,
        faceDown = isFaceDown,
        playable = isPlayable,
        highlighted = isHighlighted,
        error = isErrorCard,
        elevation = if (isHighlighted || isPlayable) 16.dp else 10.dp,
        onClick = onClick
    )
}

/** Luxury indigo card back with a breathing silver-cyan inner rim glow. */
@Composable
fun MindCardBack(
    modifier: Modifier = Modifier,
    glowIntensity: Float = 0.4f
) {
    MindCardBackView(modifier = modifier, glowIntensity = glowIntensity)
}

/** Life card (36×52 dp by default): radiant while alive, cracked obsidian once lost. */
@Composable
fun LifeRabbitCard(
    isAlive: Boolean,
    modifier: Modifier = Modifier
) {
    LifeRabbitCardView(isAlive = isAlive, modifier = modifier)
}

/** Throwing-star card (40×56 dp by default). Tappable only while [available] and [onClick] is set. */
@Composable
fun ShurikenCard(
    available: Boolean,
    isPulsing: Boolean = false,
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null
) {
    ShurikenCardView(available = available, isPulsing = isPulsing, modifier = modifier, onClick = onClick)
}

/**
 * Question card (40×56 dp by default): spending one pauses play so the players may ask each other
 * anything. Tappable only while [available] and [onClick] is set.
 */
@Composable
fun QuestionCard(
    available: Boolean,
    isPulsing: Boolean = false,
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null
) {
    QuestionCardView(available = available, isPulsing = isPulsing, modifier = modifier, onClick = onClick)
}

/** HUD level card with progress bar, golden eclipse trim in Blind Mode, and a reward medallion. */
@Composable
fun LevelBadgeCard(
    level: Int,
    maxLevel: Int,
    reward: LevelReward,
    isBlindMode: Boolean = false,
    modifier: Modifier = Modifier
) {
    LevelBadgeView(level = level, maxLevel = maxLevel, reward = reward, isBlindMode = isBlindMode, modifier = modifier)
}

/**
 * The player's hand as an organic curved tabletop arc (1–12 cards).
 *
 * - Card 0 (the lowest) is raised with a breathing halo; when [canPlay] it can be tapped, or
 *   dragged upward past the throw line (90 dp) / flung, to fire [onPlayLowestCard].
 * - Pressing any higher card lifts it for inspection and calls [onCardHover] (skipped while
 *   [isFaceDown], so pitched hover audio can never leak a hidden value).
 * - [isFaceDown] flips the whole hand to card backs with a 180 ms 3D Y-flip (2P same-phone peek);
 *   the lowest card still glows and stays playable.
 *
 * Fills the available width; height is a stable ~230 dp (or less if the parent constrains it).
 */
@Composable
fun CardHandFan(
    cards: List<Int>,
    canPlay: Boolean,
    onPlayLowestCard: () -> Unit,
    onCardHover: (Int) -> Unit = {},
    isFaceDown: Boolean = false,
    modifier: Modifier = Modifier
) {
    HandFan(
        cards = cards,
        canPlay = canPlay,
        onPlayLowestCard = onPlayLowestCard,
        onCardHover = onCardHover,
        isFaceDown = isFaceDown,
        modifier = modifier
    )
}

/**
 * Sacred-geometry "touch the table" altar (240 dp by default). Press-and-hold reports
 * `onTouchChanged(true)` instantly and `false` once every finger lifts (or the orb leaves
 * composition mid-hold).
 */
@Composable
fun ConcentrationOrb(
    progress: Float,
    isLocalTouching: Boolean,
    players: List<PlayerPublicInfo>,
    level: Int,
    isBlindMode: Boolean,
    onTouchChanged: (Boolean) -> Unit,
    modifier: Modifier = Modifier
) {
    ConcentrationOrbView(
        progress = progress,
        isLocalTouching = isLocalTouching,
        players = players,
        level = level,
        isBlindMode = isBlindMode,
        onTouchChanged = onTouchChanged,
        modifier = modifier
    )
}

/** Frosted-glass avatar pods for every seated mind, with live focus-tension halos. */
@Composable
fun PlayerPresenceBar(
    players: List<PlayerPublicInfo>,
    localPlayerId: String,
    modifier: Modifier = Modifier
) {
    PresenceBar(players = players, localPlayerId = localPlayerId, modifier = modifier)
}

/**
 * Full-screen particle layer. Fires a burst whenever [trigger]'s id changes (the value current
 * at first composition is treated as already played). Never intercepts touches.
 */
@Composable
fun MindParticlesOverlay(
    trigger: ParticleTrigger,
    modifier: Modifier = Modifier
) {
    ParticlesOverlay(trigger = trigger, modifier = modifier)
}

/** Luxury cosmic glass pill with top specular highlight, inner glow and spring press (0.96). */
@Composable
fun GlassActionButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    accentColor: Color = MindPalette.AstralCyan,
    enabled: Boolean = true
) {
    GlassButton(text = text, onClick = onClick, modifier = modifier, accentColor = accentColor, enabled = enabled)
}

/** Frosted modal for the unanimous throwing-star vote, with live per-player vote chips. */
@Composable
fun ShurikenVoteOverlay(
    proposedByName: String,
    players: List<PlayerPublicInfo>,
    localVote: VoteState,
    onVote: (Boolean) -> Unit,
    modifier: Modifier = Modifier
) {
    ShurikenVoteView(
        proposedByName = proposedByName,
        players = players,
        localVote = localVote,
        onVote = onVote,
        modifier = modifier
    )
}

/** Crimson frosted modal showing the mistimed card, every discarded lower card, and lives left. */
@Composable
fun MistakeRevealBanner(
    summary: MistakeSummary,
    onContinue: () -> Unit,
    modifier: Modifier = Modifier
) {
    MistakeBannerView(summary = summary, onContinue = onContinue, modifier = modifier)
}
