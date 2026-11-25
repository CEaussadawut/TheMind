package com.themind.game.ui.components

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.themind.game.R
import com.themind.game.core.contract.MindPalette
import com.themind.game.ui.shaders.MindShaders
import com.themind.game.ui.shaders.rememberLoopPhase
import com.themind.game.ui.shaders.rememberShaderSeconds
import com.themind.game.ui.shaders.setColor4
import com.themind.game.ui.theme.CardSpectrum
import com.themind.game.ui.theme.MindMotion
import com.themind.game.ui.theme.MindShapes
import com.themind.game.ui.theme.MindSpectrum
import com.themind.game.ui.theme.MindTextStyles
import kotlin.math.PI
import kotlin.math.max
import kotlin.math.sin

/** Playing-card outline: corner radius proportional to the card width at any size. */
internal object CardShape : Shape {
    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density): Outline =
        Outline.Rounded(
            RoundRect(
                left = 0f,
                top = 0f,
                right = size.width,
                bottom = size.height,
                cornerRadius = CornerRadius(size.width * MindShapes.CardCornerFraction)
            )
        )
}

/**
 * The full tactile number card: artwork, number-spectrum aura, dual corner indices, hero numeral,
 * foil sheen, error fracture, and a 3D Y-axis flip to the card back.
 *
 * Every animated value is read only in the draw / layer phase, so a hand of 12 cards never
 * recomposes while it shimmers, breathes or flips.
 */
@Composable
internal fun MindCardView(
    value: Int,
    modifier: Modifier = Modifier,
    faceDown: Boolean = false,
    playable: Boolean = false,
    highlighted: Boolean = false,
    error: Boolean = false,
    flipDurationMillis: Int = MindMotion.CardFlipMillis,
    flipDelayMillis: Int = 0,
    backGlow: Float = 0.4f,
    elevation: Dp = 10.dp,
    onClick: (() -> Unit)? = null
) {
    val front = rememberArt(R.drawable.art_number_card_bg)
    val back = rememberArt(R.drawable.art_card_back)
    val spectrum = remember(value) { MindSpectrum.forValue(value) }
    val textMeasurer = rememberTextMeasurer(cacheSize = 4)

    val flip = animateFloatAsState(
        targetValue = if (faceDown) 180f else 0f,
        animationSpec = tween(durationMillis = flipDurationMillis, delayMillis = flipDelayMillis, easing = FastOutSlowInEasing),
        label = "card_flip"
    )
    val showBack = remember { derivedStateOf { flip.value > 90f } }
    val emphasis = animateFloatAsState(
        targetValue = when {
            highlighted -> 1f
            playable -> 0.7f
            else -> 0f
        },
        animationSpec = MindMotion.Glow,
        label = "card_emphasis"
    )
    val errorLevel = animateFloatAsState(if (error) 1f else 0f, tween(320), label = "card_error")

    // Per-frame clocks only exist while their effect is visible.
    val foilTime: State<Float>? = if (playable || highlighted) rememberShaderSeconds(label = "card_foil") else null
    val errorPulse: State<Float>? = if (error) rememberLoopPhase(1100, "card_error_pulse") else null
    val backBreath: State<Float>? = if (faceDown || showBack.value) rememberLoopPhase(3600, "card_back_breath") else null

    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val pressScale = animateFloatAsState(if (pressed) 0.965f else 1f, MindMotion.Press, label = "card_press")

    val clickModifier = if (onClick != null) {
        Modifier.clickable(
            interactionSource = interaction,
            indication = null,
            role = Role.Button,
            onClick = onClick
        )
    } else {
        Modifier
    }

    Box(
        modifier = modifier
            .aspectRatio(2f / 3f)
            .graphicsLayer {
                rotationY = flip.value
                cameraDistance = 12f * density
                scaleX = pressScale.value
                scaleY = pressScale.value
                shape = CardShape
                clip = true
                shadowElevation = elevation.toPx()
                val tint = if (showBack.value) MindPalette.AstralCyan else spectrum.glow
                ambientShadowColor = tint
                spotShadowColor = tint
            }
            .semantics {
                contentDescription = if (faceDown) "Face-down card" else "Card $value"
            }
            .then(clickModifier)
            .drawWithCache {
                val face = buildCardFace(value, spectrum, textMeasurer)
                onDrawBehind {
                    if (showBack.value) {
                        // The layer is mirrored past 90°; mirror again so the rabbit faces the right way.
                        scale(scaleX = -1f, scaleY = 1f, pivot = center) {
                            drawCardBackFace(back, backGlow, backBreath?.value ?: 0.25f)
                        }
                    } else {
                        drawCardFace(
                            face = face,
                            art = front,
                            spectrum = spectrum,
                            emphasis = emphasis.value,
                            foilTime = foilTime?.value ?: 0f,
                            error = errorLevel.value,
                            errorPulse = errorPulse?.value ?: 0f
                        )
                    }
                }
            }
    )
}

/** Standalone luxury card back with a breathing silver-cyan inner rim. */
@Composable
internal fun MindCardBackView(
    modifier: Modifier = Modifier,
    glowIntensity: Float = 0.4f,
    elevation: Dp = 10.dp
) {
    val back = rememberArt(R.drawable.art_card_back)
    val breath = rememberLoopPhase(3600, "card_back_breath")
    Box(
        modifier = modifier
            .aspectRatio(2f / 3f)
            .graphicsLayer {
                shape = CardShape
                clip = true
                shadowElevation = elevation.toPx()
                ambientShadowColor = MindPalette.AstralCyan
                spotShadowColor = MindPalette.CosmicViolet
            }
            .semantics { contentDescription = "The Mind card back" }
            .drawWithCache {
                onDrawBehind { drawCardBackFace(back, glowIntensity, breath.value) }
            }
    )
}

// ---------------------------------------------------------------------------------------------
// Face construction & drawing
// ---------------------------------------------------------------------------------------------

internal class CardFace(
    val hero: TextLayoutResult,
    val heroTopLeft: Offset,
    val heroGlow: Shadow,
    val corner: TextLayoutResult,
    val cornerTopLeft: Offset,
    val pip: Path,
    val wash: Brush,
    val cornerGlowStart: Brush,
    val cornerGlowEnd: Brush,
    val rim: Brush,
    val rimInset: Float,
    val rimWidth: Float,
    val radius: Float,
    val errorGlow: Brush,
    val crack: Path,
    val hairline: Float
)

internal fun androidx.compose.ui.draw.CacheDrawScope.buildCardFace(
    value: Int,
    spectrum: CardSpectrum,
    textMeasurer: androidx.compose.ui.text.TextMeasurer
): CardFace {
    val w = size.width
    val h = size.height
    val label = value.toString()
    val threeDigits = label.length >= 3

    val heroPx = w * if (threeDigits) 0.34f else 0.46f
    val hero = textMeasurer.measure(
        text = label,
        style = MindTextStyles.CardHeroNumeral.copy(
            fontSize = heroPx.toSp(),
            fontWeight = if (w < 72.dp.toPx()) FontWeight.Normal else FontWeight.Light,
            color = MindPalette.RabbitWhite
        ),
        softWrap = false,
        maxLines = 1
    )
    // Optically centre the digits (cap height ≈ 0.71 em) rather than the line box.
    val heroCap = heroPx * 0.71f
    val heroTopLeft = Offset(
        x = (w - hero.size.width) / 2f,
        y = h / 2f - (hero.firstBaseline - heroCap / 2f)
    )

    val cornerPx = w * if (threeDigits) 0.150f else 0.19f
    val corner = textMeasurer.measure(
        text = label,
        style = MindTextStyles.CardCornerIndex.copy(fontSize = cornerPx.toSp(), color = spectrum.ink),
        softWrap = false,
        maxLines = 1
    )
    val pad = w * 0.075f
    val cornerCap = cornerPx * 0.71f
    val cornerTopLeft = Offset(pad - w * 0.012f, pad - (corner.firstBaseline - cornerCap))
    val pipCenter = Offset(cornerTopLeft.x + corner.size.width / 2f, pad + cornerCap + w * 0.075f)
    val pip = Path().apply { addAstralStar(pipCenter, w * 0.048f, w * 0.014f) }

    val radius = w * MindShapes.CardCornerFraction
    val rimInset = w * 0.034f
    return CardFace(
        hero = hero,
        heroTopLeft = heroTopLeft,
        heroGlow = Shadow(color = spectrum.glow.copy(alpha = 0.92f), offset = Offset.Zero, blurRadius = w * 0.10f),
        corner = corner,
        cornerTopLeft = cornerTopLeft,
        pip = pip,
        wash = Brush.radialGradient(
            0.42f to Color.Transparent,
            1f to spectrum.primary.copy(alpha = 0.30f),
            center = Offset(w / 2f, h / 2f),
            radius = h * 0.70f
        ),
        cornerGlowStart = Brush.radialGradient(
            listOf(spectrum.primary.copy(alpha = 0.26f), Color.Transparent),
            center = Offset.Zero,
            radius = w * 0.75f
        ),
        cornerGlowEnd = Brush.radialGradient(
            listOf(spectrum.secondary.copy(alpha = 0.24f), Color.Transparent),
            center = Offset(w, h),
            radius = w * 0.75f
        ),
        rim = Brush.linearGradient(
            0f to spectrum.primary.copy(alpha = 0.95f),
            0.5f to spectrum.secondary.copy(alpha = 0.45f),
            1f to spectrum.primary.copy(alpha = 0.95f),
            start = Offset.Zero,
            end = Offset(w, h)
        ),
        rimInset = rimInset,
        rimWidth = max(1.dp.toPx(), w * 0.011f),
        radius = radius,
        errorGlow = Brush.radialGradient(
            0.35f to Color.Transparent,
            1f to MindPalette.CrimsonFracture.copy(alpha = 0.62f),
            center = Offset(w / 2f, h / 2f),
            radius = h * 0.66f
        ),
        crack = buildCrackPath(
            start = Offset(w * 0.96f, h * 0.10f),
            end = Offset(w * 0.46f, h * 0.48f),
            jitter = w * 0.06f,
            seed = value
        ).also {
            it.addPath(buildCrackPath(Offset(w * 0.04f, h * 0.88f), Offset(w * 0.40f, h * 0.60f), w * 0.05f, value + 101, 5))
        },
        hairline = max(1f, 0.75.dp.toPx())
    )
}

internal fun DrawScope.drawCardFace(
    face: CardFace,
    art: ImageBitmap,
    spectrum: CardSpectrum,
    emphasis: Float,
    foilTime: Float,
    error: Float,
    errorPulse: Float
) {
    val w = size.width
    val h = size.height

    // 1 — Ethereal artwork surface + number-spectrum mist.
    drawArtCover(art)
    drawRect(face.wash)
    drawRect(face.cornerGlowStart)
    drawRect(face.cornerGlowEnd)

    // 2 — Faint concentric mind-waves behind the numeral.
    for (k in 0..2) {
        drawCircle(
            color = spectrum.primary.copy(alpha = 0.11f - k * 0.03f),
            radius = w * (0.31f + k * 0.085f),
            center = center,
            style = Stroke(width = face.hairline)
        )
    }

    // 3 — Hero numeral with soft luminous drop-glow.
    drawText(face.hero, topLeft = face.heroTopLeft, shadow = face.heroGlow)

    // 4 — Dual corner indices (bottom-right inverted, like a real playing card).
    drawCornerIndex(face, spectrum)
    rotate(degrees = 180f, pivot = center) { drawCornerIndex(face, spectrum) }

    // 5 — Spectrum rim + crisp outer hairline.
    val inset = face.rimInset
    drawRoundRect(
        brush = face.rim,
        topLeft = Offset(inset, inset),
        size = Size(w - inset * 2f, h - inset * 2f),
        cornerRadius = CornerRadius(max(0f, face.radius - inset * 0.6f)),
        style = Stroke(width = face.rimWidth)
    )
    drawRoundRect(
        color = Color.White.copy(alpha = 0.16f),
        topLeft = Offset(face.hairline / 2f, face.hairline / 2f),
        size = Size(w - face.hairline, h - face.hairline),
        cornerRadius = CornerRadius(face.radius),
        style = Stroke(width = face.hairline)
    )

    // 6 — Metallic foil sheen + glowing border for playable / highlighted cards.
    if (emphasis > 0.01f) {
        drawFoil(foilTime, emphasis, spectrum.primary)
        val bw = w * 0.018f
        drawRoundRect(
            color = lerp(spectrum.primary, Color.White, 0.5f).copy(alpha = emphasis.coerceIn(0f, 1f)),
            topLeft = Offset(bw / 2f, bw / 2f),
            size = Size(w - bw, h - bw),
            cornerRadius = CornerRadius(face.radius),
            style = Stroke(width = bw)
        )
    }

    // 7 — Error: pulsing crimson fracture border + inner warning glow.
    if (error > 0.01f) {
        val beat = 0.55f + 0.45f * sin(errorPulse * 2f * PI.toFloat())
        drawRect(face.errorGlow, alpha = error * (0.55f + 0.45f * beat))
        drawPath(
            path = face.crack,
            color = MindPalette.CrimsonFracture.copy(alpha = 0.55f * error),
            style = Stroke(width = w * 0.035f, cap = StrokeCap.Round, join = StrokeJoin.Round)
        )
        drawPath(
            path = face.crack,
            color = Color.White.copy(alpha = 0.9f * error),
            style = Stroke(width = max(1f, w * 0.010f), cap = StrokeCap.Round, join = StrokeJoin.Round)
        )
        val bw = w * 0.032f
        drawRoundRect(
            color = MindPalette.CrimsonFracture.copy(alpha = error * (0.70f + 0.30f * beat)),
            topLeft = Offset(bw / 2f, bw / 2f),
            size = Size(w - bw, h - bw),
            cornerRadius = CornerRadius(face.radius),
            style = Stroke(width = bw)
        )
    }
}

private fun DrawScope.drawCornerIndex(face: CardFace, spectrum: CardSpectrum) {
    drawText(
        face.corner,
        topLeft = face.cornerTopLeft,
        shadow = Shadow(spectrum.glow.copy(alpha = 0.7f), Offset.Zero, size.width * 0.04f)
    )
    drawPath(face.pip, color = spectrum.ink)
}

private fun DrawScope.drawFoil(time: Float, intensity: Float, tint: Color) {
    val shader = MindShaders.foil ?: return
    try {
        shader.setFloatUniform("iSize", size.width, size.height)
        shader.setFloatUniform("iTime", time)
        shader.setFloatUniform("iIntensity", intensity.coerceIn(0f, 1f))
        shader.setColor4("iTint", tint, 1f)
        drawRect(brush = ShaderBrush(shader))
    } catch (t: Throwable) {
        MindShaders.retire(MindShaders.KEY_FOIL, t)
    }
}

/** The card back art with a breathing silver-cyan inner rim and soft central bloom. */
internal fun DrawScope.drawCardBackFace(image: ImageBitmap, glow: Float, breath: Float) {
    val w = size.width
    val h = size.height
    drawArtCover(image)
    val b = 0.5f + 0.5f * sin(breath * 2f * PI.toFloat())
    val g = glow.coerceIn(0f, 1.6f)
    val radius = w * MindShapes.CardCornerFraction
    val rimColor = lerp(MindPalette.MistSilver, MindPalette.AstralCyan, 0.30f + 0.55f * b)

    drawCircle(
        brush = Brush.radialGradient(
            listOf(MindPalette.AstralCyan.copy(alpha = (0.06f + 0.12f * b) * g), Color.Transparent),
            center = center,
            radius = w * 0.5f
        ),
        radius = w * 0.5f,
        center = center
    )
    val softW = w * 0.07f
    drawRoundRect(
        color = rimColor.copy(alpha = ((0.08f + 0.14f * b) * g).coerceIn(0f, 1f)),
        topLeft = Offset(softW / 2f, softW / 2f),
        size = Size(w - softW, h - softW),
        cornerRadius = CornerRadius(radius),
        style = Stroke(width = softW)
    )
    val crisp = max(1f, w * 0.011f)
    val inset = w * 0.022f
    translate(inset, inset) {
        drawRoundRect(
            color = rimColor.copy(alpha = ((0.40f + 0.35f * b) * (0.5f + g)).coerceIn(0f, 1f)),
            size = Size(w - inset * 2f, h - inset * 2f),
            cornerRadius = CornerRadius(max(0f, radius - inset * 0.6f)),
            style = Stroke(width = crisp)
        )
    }
}
