package com.themind.game.ui.components

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.themind.game.core.contract.MindPalette
import com.themind.game.ui.shaders.drawAura
import com.themind.game.ui.theme.MindGlass
import com.themind.game.ui.theme.MindMotion
import com.themind.game.ui.theme.MindShapes
import com.themind.game.ui.theme.MindTextStyles
import kotlin.math.max

/**
 * Paints a frosted cosmic-glass surface: translucent indigo body, accent bloom, top specular
 * sheen and a light-catching gradient edge. Used by pods, badges, panels and buttons.
 */
internal fun Modifier.cosmicGlass(
    accent: Color,
    cornerRadius: Dp,
    bodyAlpha: Float = 1f,
    bloom: Float = 0.5f,
    borderWidth: Dp = 1.dp,
    borderBoost: Float = 0f
): Modifier = drawWithCache {
    val r = cornerRadius.toPx()
    val bw = max(1f, borderWidth.toPx())
    val body = Brush.verticalGradient(
        listOf(
            lerp(MindGlass.PanelTop, accent, 0.06f).copy(alpha = 0.80f * bodyAlpha),
            MindGlass.PanelBottom.copy(alpha = 0.88f * bodyAlpha)
        )
    )
    val frost = Brush.verticalGradient(listOf(MindGlass.FillTop, MindGlass.FillBottom))
    val bloomBrush = Brush.radialGradient(
        listOf(accent.copy(alpha = 0.28f * bloom), Color.Transparent),
        center = Offset(size.width * 0.5f, 0f),
        radius = max(size.width, size.height) * 0.8f
    )
    val sheen = Brush.verticalGradient(
        0f to Color.White.copy(alpha = 0.13f),
        0.45f to Color.Transparent,
        endY = size.height
    )
    val edge = Brush.verticalGradient(
        listOf(
            lerp(MindGlass.EdgeLight, accent, 0.45f).copy(alpha = (0.75f + borderBoost).coerceAtMost(1f)),
            accent.copy(alpha = (0.28f + borderBoost).coerceAtMost(1f)),
            MindGlass.EdgeDark
        )
    )
    onDrawBehind {
        drawRoundRect(body, cornerRadius = CornerRadius(r))
        drawRoundRect(frost, cornerRadius = CornerRadius(r))
        drawRoundRect(bloomBrush, cornerRadius = CornerRadius(r))
        drawRoundRect(sheen, cornerRadius = CornerRadius(r))
        drawRoundRect(
            brush = edge,
            topLeft = Offset(bw / 2f, bw / 2f),
            size = Size(size.width - bw, size.height - bw),
            cornerRadius = CornerRadius(max(0f, r - bw / 2f)),
            style = Stroke(width = bw)
        )
        drawSpecularLine(r)
    }
}

private fun DrawScope.drawSpecularLine(cornerRadius: Float) {
    val y = max(1f, 1.dp.toPx())
    drawLine(
        brush = Brush.horizontalGradient(
            listOf(Color.Transparent, Color.White.copy(alpha = 0.42f), Color.Transparent),
            startX = cornerRadius * 0.6f,
            endX = size.width - cornerRadius * 0.6f
        ),
        start = Offset(cornerRadius * 0.6f, y),
        end = Offset(size.width - cornerRadius * 0.6f, y),
        strokeWidth = max(1f, 0.8.dp.toPx())
    )
}

/** Museum-grade frosted modal card with an accent bloom and coloured elevation glow. */
@Composable
internal fun FrostedGlassPanel(
    accent: Color,
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit
) {
    val shape = MindShapes.Panel
    Column(
        modifier = modifier
            .widthIn(max = 440.dp)
            .fillMaxWidth()
            .graphicsLayer {
                this.shape = shape
                shadowElevation = 26.dp.toPx()
                ambientShadowColor = accent
                spotShadowColor = accent
            }
            .clip(shape)
            .cosmicGlass(accent = accent, cornerRadius = 28.dp, bloom = 0.9f, borderWidth = 1.4.dp, borderBoost = 0.15f)
            .padding(horizontal = 22.dp, vertical = 24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Top,
        content = content
    )
}

/** Luxury cosmic glass pill button with spring press scale and inner accent glow. */
@Composable
internal fun GlassButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier,
    accentColor: Color,
    enabled: Boolean
) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scale = animateFloatAsState(if (pressed && enabled) 0.96f else 1f, MindMotion.Press, label = "btn_scale")
    val press = animateFloatAsState(if (pressed && enabled) 1f else 0f, tween(110), label = "btn_press")
    val live = animateFloatAsState(if (enabled) 1f else 0f, tween(220), label = "btn_enabled")
    val accent = accentColor
    val shape = RoundedCornerShape(18.dp)

    Box(
        modifier = modifier
            .height(54.dp)
            .graphicsLayer {
                scaleX = scale.value
                scaleY = scale.value
            }
            .drawBehind {
                drawAura(
                    color = accent,
                    intensity = live.value * (0.28f + 0.6f * press.value),
                    phase = 0.25f,
                    cornerRadiusPx = 18.dp.toPx(),
                    spreadPx = 18.dp.toPx(),
                    rings = 0f
                )
            }
            .clip(shape)
            .drawWithCache {
                val r = 18.dp.toPx()
                val bw = max(1f, 1.5.dp.toPx())
                val muted = MindPalette.MistMuted
                val fillLive = Brush.verticalGradient(
                    listOf(accent.copy(alpha = 0.34f), accent.copy(alpha = 0.12f), MindPalette.VoidIndigo.copy(alpha = 0.55f))
                )
                val fillOff = Brush.verticalGradient(
                    listOf(muted.copy(alpha = 0.14f), MindPalette.VoidIndigo.copy(alpha = 0.55f))
                )
                val inner = Brush.radialGradient(
                    listOf(accent.copy(alpha = 0.55f), Color.Transparent),
                    center = Offset(size.width / 2f, size.height * 1.15f),
                    radius = max(size.width * 0.55f, 1f)
                )
                val sheen = Brush.verticalGradient(
                    0f to Color.White.copy(alpha = 0.24f),
                    0.52f to Color.White.copy(alpha = 0.03f),
                    0.53f to Color.Transparent,
                    endY = size.height
                )
                val edgeLive = Brush.verticalGradient(
                    listOf(lerp(accent, Color.White, 0.5f), accent.copy(alpha = 0.75f), accent.copy(alpha = 0.35f))
                )
                onDrawBehind {
                    val e = live.value
                    val p = press.value
                    drawRect(MindPalette.VoidIndigo.copy(alpha = 0.55f))
                    drawRect(fillOff, alpha = 1f - e)
                    drawRect(fillLive, alpha = e)
                    drawRect(inner, alpha = e * (0.45f + 0.55f * p))
                    drawRect(sheen, alpha = 0.6f + 0.4f * e)
                    drawRoundRect(
                        color = muted.copy(alpha = 0.4f * (1f - e)),
                        topLeft = Offset(bw / 2f, bw / 2f),
                        size = Size(size.width - bw, size.height - bw),
                        cornerRadius = CornerRadius(r - bw / 2f),
                        style = Stroke(bw)
                    )
                    drawRoundRect(
                        brush = edgeLive,
                        topLeft = Offset(bw / 2f, bw / 2f),
                        size = Size(size.width - bw, size.height - bw),
                        cornerRadius = CornerRadius(r - bw / 2f),
                        alpha = e,
                        style = Stroke(bw)
                    )
                    drawSpecularLine(r)
                }
            }
            .clickable(
                interactionSource = interaction,
                indication = null,
                enabled = enabled,
                role = Role.Button,
                onClick = onClick
            )
            .padding(horizontal = 20.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = text,
            style = MindTextStyles.ButtonLabel.copy(
                shadow = if (enabled) Shadow(accent.copy(alpha = 0.65f), Offset.Zero, 14f) else null
            ),
            color = if (enabled) MindPalette.RabbitWhite else MindPalette.MistMuted,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center
        )
    }
}

/** Tiny glass chip used for vote states and card owners. */
@Composable
internal fun GlassChip(
    accent: Color,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit
) {
    Box(
        modifier = modifier
            .clip(MindShapes.Chip)
            .cosmicGlass(accent = accent, cornerRadius = 12.dp, bloom = 0.6f)
            .padding(horizontal = 10.dp, vertical = 6.dp),
        contentAlignment = Alignment.Center
    ) { content() }
}
