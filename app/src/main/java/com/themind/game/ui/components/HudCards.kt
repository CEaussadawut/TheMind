package com.themind.game.ui.components

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.themind.game.R
import com.themind.game.core.contract.MindPalette
import com.themind.game.core.model.LevelReward
import com.themind.game.ui.shaders.drawAura
import com.themind.game.ui.shaders.rememberLoopPhase
import com.themind.game.ui.theme.MindFonts
import com.themind.game.ui.theme.MindMotion
import com.themind.game.ui.theme.MindShapes
import com.themind.game.ui.theme.MindTextStyles
import kotlin.math.PI
import kotlin.math.max
import kotlin.math.sin

private const val TWO_PI = (PI * 2.0).toFloat()

/** Life card: radiant breathing rose rim while alive, cracked obsidian silhouette once lost. */
@Composable
internal fun LifeRabbitCardView(isAlive: Boolean, modifier: Modifier) {
    val art = rememberArt(R.drawable.art_life_rabbit)
    val alive = animateFloatAsState(
        targetValue = if (isAlive) 1f else 0f,
        animationSpec = tween(durationMillis = 760, easing = FastOutSlowInEasing),
        label = "life_alive"
    )
    val breath = rememberLoopPhase(3200, "life_breath")
    Box(
        modifier = modifier
            .size(width = 36.dp, height = 52.dp)
            .graphicsLayer {
                val a = alive.value
                val b = if (a > 0.01f) 0.5f + 0.5f * sin(breath.value * TWO_PI) else 0f
                val s = 1f + 0.035f * b * a - 0.05f * (1f - a)
                scaleX = s
                scaleY = s
            }
            .drawBehind {
                val a = alive.value
                if (a > 0.01f) {
                    drawAura(
                        color = MindPalette.NeonRose,
                        intensity = 0.55f * a,
                        phase = breath.value,
                        cornerRadiusPx = 9.dp.toPx(),
                        spreadPx = 12.dp.toPx(),
                        rings = 0f
                    )
                }
            }
            .clip(MindShapes.MiniCard)
            .semantics { contentDescription = if (isAlive) "Life" else "Lost life" }
            .drawWithCache {
                val w = size.width
                val h = size.height
                val crack = buildCrackPath(Offset(w * 0.94f, h * 0.03f), Offset(w * 0.08f, h * 0.97f), w * 0.14f, seed = 7, segments = 6)
                val radius = 9.dp.toPx()
                val bw = max(1f, 1.2.dp.toPx())
                onDrawBehind {
                    val a = alive.value
                    drawArtCover(
                        art,
                        colorFilter = MindFilters.saturation(a, 0.42f + 0.58f * a),
                        zoom = 1.05f,
                        focus = Offset(0.5f, 0.45f)
                    )
                    if (a < 1f) drawRect(MindPalette.VoidIndigo.copy(alpha = 0.40f * (1f - a)))
                    drawRoundRect(
                        color = lerp(MindPalette.MistMuted, MindPalette.NeonRose, a).copy(alpha = 0.45f + 0.5f * a),
                        topLeft = Offset(bw / 2f, bw / 2f),
                        size = Size(w - bw, h - bw),
                        cornerRadius = CornerRadius(radius),
                        style = Stroke(bw)
                    )
                    if (a < 0.99f) {
                        val c = 1f - a
                        drawPath(crack, Color.White.copy(alpha = 0.16f * c), style = Stroke(3.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
                        drawPath(crack, Color.White.copy(alpha = 0.78f * c), style = Stroke(max(1f, 0.9.dp.toPx()), cap = StrokeCap.Round, join = StrokeJoin.Round))
                    }
                }
            }
    )
}

/** Throwing-star card: electric cyan rim + specular shimmer when available, obsidian outline once spent. */
@Composable
internal fun ShurikenCardView(
    available: Boolean,
    isPulsing: Boolean,
    modifier: Modifier,
    onClick: (() -> Unit)?
) {
    val art = rememberArt(R.drawable.art_shuriken_card)
    val live = animateFloatAsState(if (available) 1f else 0f, tween(600), label = "shuriken_live")
    val pulse = animateFloatAsState(if (isPulsing && available) 1f else 0f, tween(420), label = "shuriken_pulse")
    val phase = rememberLoopPhase(1700, "shuriken_phase")
    val shimmer = rememberLoopPhase(3600, "shuriken_shimmer")
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val pressScale = animateFloatAsState(if (pressed) 0.9f else 1f, MindMotion.Press, label = "shuriken_press")
    val clickable = available && onClick != null

    Box(
        modifier = modifier
            .size(width = 40.dp, height = 56.dp)
            .graphicsLayer {
                val p = pulse.value
                val beat = if (p > 0.01f) 0.5f + 0.5f * sin(phase.value * TWO_PI) else 0f
                val s = pressScale.value * (1f + 0.05f * p * beat)
                scaleX = s
                scaleY = s
            }
            .drawBehind {
                val l = live.value
                if (l > 0.01f) {
                    val p = pulse.value
                    drawAura(
                        color = MindPalette.AstralCyan,
                        intensity = l * (0.32f + 0.75f * p),
                        phase = if (p > 0.01f) phase.value else 0.3f,
                        cornerRadiusPx = 9.dp.toPx(),
                        spreadPx = (12f + 8f * p).dp.toPx(),
                        rings = p
                    )
                }
            }
            .clip(MindShapes.MiniCard)
            .semantics {
                contentDescription = if (available) "Throwing star available" else "Throwing star spent"
            }
            .then(
                if (clickable) {
                    Modifier.clickable(interaction, indication = null, role = Role.Button, onClick = { onClick?.invoke() })
                } else {
                    Modifier
                }
            )
            .drawWithCache {
                val w = size.width
                val h = size.height
                val radius = 9.dp.toPx()
                val bw = max(1f, 1.5.dp.toPx())
                val dash = PathEffect.dashPathEffect(floatArrayOf(3.dp.toPx(), 2.5.dp.toPx()), 0f)
                onDrawBehind {
                    val l = live.value
                    drawArtCover(art, colorFilter = MindFilters.saturation(l, 0.30f + 0.70f * l), zoom = 1.08f)
                    if (l < 1f) drawRect(MindPalette.VoidIndigo.copy(alpha = 0.5f * (1f - l)))
                    if (l > 0.01f) {
                        // Specular glass sweep crossing the card every few seconds.
                        val t = shimmer.value * 2.4f - 0.7f
                        drawRect(
                            Brush.linearGradient(
                                0f to Color.Transparent,
                                0.5f to Color.White.copy(alpha = 0.32f * l),
                                1f to Color.Transparent,
                                start = Offset(w * (t - 0.25f), h * (1f - t + 0.25f)),
                                end = Offset(w * (t + 0.25f), h * (1f - t - 0.25f))
                            )
                        )
                    }
                    drawRoundRect(
                        color = MindPalette.AstralCyan.copy(alpha = 0.55f + 0.45f * pulse.value),
                        topLeft = Offset(bw / 2f, bw / 2f),
                        size = Size(w - bw, h - bw),
                        cornerRadius = CornerRadius(radius),
                        alpha = l,
                        style = Stroke(bw)
                    )
                    if (l < 0.99f) {
                        drawRoundRect(
                            color = MindPalette.MistMuted.copy(alpha = 0.7f),
                            topLeft = Offset(bw / 2f, bw / 2f),
                            size = Size(w - bw, h - bw),
                            cornerRadius = CornerRadius(radius),
                            alpha = 1f - l,
                            style = Stroke(bw, pathEffect = dash)
                        )
                    }
                }
            }
    )
}

/** Question card: cosmic card art with a golden "?" — spend it to pause play and let everyone talk. */
@Composable
internal fun QuestionCardView(
    available: Boolean,
    isPulsing: Boolean,
    modifier: Modifier,
    onClick: (() -> Unit)?
) {
    val art = rememberArt(R.drawable.art_number_card_bg)
    val live = animateFloatAsState(if (available) 1f else 0f, tween(600), label = "question_live")
    val pulse = animateFloatAsState(if (isPulsing && available) 1f else 0f, tween(420), label = "question_pulse")
    val phase = rememberLoopPhase(1900, "question_phase")
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val pressScale = animateFloatAsState(if (pressed) 0.9f else 1f, MindMotion.Press, label = "question_press")
    val clickable = available && onClick != null
    val density = LocalDensity.current

    BoxWithConstraints(
        modifier = modifier
            .size(width = 40.dp, height = 56.dp)
            .graphicsLayer {
                val p = pulse.value
                val beat = if (p > 0.01f) 0.5f + 0.5f * sin(phase.value * TWO_PI) else 0f
                val s = pressScale.value * (1f + 0.05f * p * beat)
                scaleX = s
                scaleY = s
            }
            .drawBehind {
                val l = live.value
                if (l > 0.01f) {
                    val p = pulse.value
                    drawAura(
                        color = MindPalette.SolarGold,
                        intensity = l * (0.3f + 0.75f * p),
                        phase = if (p > 0.01f) phase.value else 0.3f,
                        cornerRadiusPx = 9.dp.toPx(),
                        spreadPx = (12f + 8f * p).dp.toPx(),
                        rings = p
                    )
                }
            }
            .clip(MindShapes.MiniCard)
            .semantics {
                contentDescription = if (available) "Question card available" else "Question card spent"
            }
            .then(
                if (clickable) {
                    Modifier.clickable(interaction, indication = null, role = Role.Button, onClick = { onClick?.invoke() })
                } else {
                    Modifier
                }
            )
            .drawWithCache {
                val w = size.width
                val h = size.height
                val radius = 9.dp.toPx()
                val bw = max(1f, 1.5.dp.toPx())
                val dash = PathEffect.dashPathEffect(floatArrayOf(3.dp.toPx(), 2.5.dp.toPx()), 0f)
                onDrawBehind {
                    val l = live.value
                    drawArtCover(art, colorFilter = MindFilters.saturation(l, 0.30f + 0.70f * l), zoom = 1.1f)
                    if (l < 1f) drawRect(MindPalette.VoidIndigo.copy(alpha = 0.5f * (1f - l)))
                    drawRoundRect(
                        color = MindPalette.SolarGold.copy(alpha = 0.55f + 0.45f * pulse.value),
                        topLeft = Offset(bw / 2f, bw / 2f),
                        size = Size(w - bw, h - bw),
                        cornerRadius = CornerRadius(radius),
                        alpha = l,
                        style = Stroke(bw)
                    )
                    if (l < 0.99f) {
                        drawRoundRect(
                            color = MindPalette.MistMuted.copy(alpha = 0.7f),
                            topLeft = Offset(bw / 2f, bw / 2f),
                            size = Size(w - bw, h - bw),
                            cornerRadius = CornerRadius(radius),
                            alpha = 1f - l,
                            style = Stroke(bw, pathEffect = dash)
                        )
                    }
                }
            },
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = "?",
            fontFamily = MindFonts.Display,
            fontWeight = FontWeight.Black,
            // Sized from the card's width (and immune to font scaling) so small HUD cards stay legible.
            fontSize = with(density) { (maxWidth * 0.62f).toSp() },
            color = lerp(MindPalette.MistMuted, MindPalette.SolarGold, live.value),
            style = TextStyle(shadow = Shadow(MindPalette.SolarGold.copy(alpha = 0.8f * live.value), Offset.Zero, 14f))
        )
    }
}

/** The physical Level Card, reimagined as a dark cosmic-glass HUD badge with a reward medallion. */
@Composable
internal fun LevelBadgeView(
    level: Int,
    maxLevel: Int,
    reward: LevelReward,
    isBlindMode: Boolean,
    modifier: Modifier
) {
    val accent = if (isBlindMode) MindPalette.SolarGold else MindPalette.AstralCyan
    val fraction = if (maxLevel > 0) (level.toFloat() / maxLevel).coerceIn(0f, 1f) else 0f
    val progress = animateFloatAsState(fraction, tween(800, easing = FastOutSlowInEasing), label = "level_progress")
    val hasReward = reward != LevelReward.NONE
    val rewardText = when (reward) {
        LevelReward.LIFE -> ", completing it earns a life"
        LevelReward.SHURIKEN -> ", completing it earns a throwing star"
        LevelReward.QUESTION -> ", completing it earns a question card"
        LevelReward.NONE -> ""
    }

    Box(
        modifier = modifier.semantics {
            contentDescription = (if (isBlindMode) "Blind mode, level" else "Level") + " $level of $maxLevel$rewardText"
        }
    ) {
        Column(
            modifier = Modifier
                .padding(end = if (hasReward) 11.dp else 0.dp, bottom = if (hasReward) 7.dp else 0.dp)
                .clip(MindShapes.Badge)
                .cosmicGlass(
                    accent = accent,
                    cornerRadius = 16.dp,
                    bloom = if (isBlindMode) 0.8f else 0.5f,
                    borderWidth = if (isBlindMode) 1.4.dp else 1.dp,
                    borderBoost = if (isBlindMode) 0.25f else 0f
                )
                .padding(start = 12.dp, end = if (hasReward) 20.dp else 14.dp, top = 7.dp, bottom = 9.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = if (isBlindMode) "BLIND MODE" else "LEVEL",
                    style = MindTextStyles.OverlineCaps,
                    color = accent
                )
                if (isBlindMode) {
                    Spacer(Modifier.width(5.dp))
                    EclipseGlyph(Modifier.size(10.dp))
                }
            }
            Row(verticalAlignment = Alignment.Bottom) {
                Text(
                    text = level.toString(),
                    style = MindTextStyles.HudNumeral.copy(shadow = Shadow(accent.copy(alpha = 0.7f), Offset.Zero, 18f)),
                    color = MindPalette.RabbitWhite
                )
                Text(
                    text = " / $maxLevel",
                    fontFamily = MindFonts.Display,
                    fontWeight = FontWeight.Bold,
                    fontSize = 12.sp,
                    color = MindPalette.MistMuted,
                    modifier = Modifier.padding(bottom = 3.dp)
                )
            }
            Spacer(Modifier.height(5.dp))
            Canvas(modifier = Modifier.width(74.dp).height(4.dp)) {
                val r = CornerRadius(size.height / 2f)
                drawRoundRect(Color.White.copy(alpha = 0.10f), cornerRadius = r)
                val w = size.width * progress.value
                if (w > 0.5f) {
                    drawRoundRect(
                        brush = Brush.horizontalGradient(
                            listOf(accent, if (isBlindMode) MindPalette.NeonRose else MindPalette.CosmicMagenta),
                            endX = size.width
                        ),
                        size = Size(w, size.height),
                        cornerRadius = r
                    )
                    drawCircle(Color.White, radius = size.height * 0.9f, center = Offset(w, size.height / 2f))
                    drawCircle(accent.copy(alpha = 0.35f), radius = size.height * 2.2f, center = Offset(w, size.height / 2f))
                }
            }
        }
        if (hasReward) {
            RewardMedallion(reward, Modifier.align(Alignment.BottomEnd).size(26.dp))
        }
    }
}

@Composable
private fun RewardMedallion(reward: LevelReward, modifier: Modifier) {
    val isLife = reward == LevelReward.LIFE
    val isQuestion = reward == LevelReward.QUESTION
    val art = rememberArt(
        when (reward) {
            LevelReward.LIFE -> R.drawable.art_life_rabbit
            LevelReward.QUESTION -> R.drawable.art_number_card_bg
            else -> R.drawable.art_shuriken_card
        }
    )
    val ring = when (reward) {
        LevelReward.LIFE -> MindPalette.NeonRose
        LevelReward.QUESTION -> MindPalette.SolarGold
        else -> MindPalette.AstralCyan
    }
    val density = LocalDensity.current
    val phase = rememberLoopPhase(2600, "medallion_phase")
    Box(
        modifier = modifier
            .drawBehind {
                drawAura(
                    color = ring,
                    intensity = 0.7f,
                    phase = phase.value,
                    cornerRadiusPx = size.minDimension / 2f,
                    spreadPx = 10.dp.toPx(),
                    rings = 0.6f
                )
            }
            .clip(CircleShape)
            .drawWithCache {
                val bw = max(1f, 1.4.dp.toPx())
                onDrawBehind {
                    drawArtCover(art, zoom = if (isLife) 1.7f else 1.55f, focus = Offset(0.5f, if (isLife) 0.5f else 0.5f))
                    drawCircle(ring, radius = size.minDimension / 2f - bw / 2f, style = Stroke(bw))
                    drawCircle(
                        Brush.verticalGradient(listOf(Color.White.copy(alpha = 0.28f), Color.Transparent), endY = size.height * 0.5f),
                        radius = size.minDimension / 2f
                    )
                }
            },
        contentAlignment = Alignment.Center
    ) {
        if (isQuestion) {
            Text(
                text = "?",
                fontFamily = MindFonts.Display,
                fontWeight = FontWeight.Black,
                fontSize = with(density) { 15.dp.toSp() },
                color = MindPalette.SolarGold
            )
        }
    }
}

@Composable
private fun EclipseGlyph(modifier: Modifier) {
    Canvas(modifier = modifier) {
        val r = size.minDimension / 2f
        drawCircle(
            Brush.radialGradient(listOf(MindPalette.SolarGold.copy(alpha = 0.6f), Color.Transparent), radius = r * 1.6f),
            radius = r * 1.6f
        )
        drawCircle(MindPalette.SolarGold, radius = r * 0.82f)
        drawCircle(MindPalette.VoidIndigo, radius = r * 0.72f, center = center + Offset(r * 0.32f, -r * 0.18f))
    }
}
