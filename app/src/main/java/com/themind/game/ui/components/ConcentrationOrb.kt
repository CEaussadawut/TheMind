package com.themind.game.ui.components

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import com.themind.game.R
import com.themind.game.core.contract.MindPalette
import com.themind.game.core.model.PlayerPublicInfo
import com.themind.game.ui.shaders.MindShaders
import com.themind.game.ui.shaders.rememberShaderSeconds
import com.themind.game.ui.shaders.setColor4
import com.themind.game.ui.theme.MindFonts
import com.themind.game.ui.theme.MindMotion
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.sin

private const val ORB_CLOCK_PERIOD = 600
private const val TAU = (PI * 2.0).toFloat()

/**
 * "Touch the table" ritual: a sacred-geometry meditation altar with counter-rotating starlight
 * rings, a breathing white-rabbit core, a cyan→magenta sync arc, and a glowing energy filament
 * from every seated mind that is currently touching the table.
 */
@Composable
internal fun ConcentrationOrbView(
    progress: Float,
    isLocalTouching: Boolean,
    players: List<PlayerPublicInfo>,
    level: Int,
    isBlindMode: Boolean,
    onTouchChanged: (Boolean) -> Unit,
    modifier: Modifier
) {
    val rabbitArt = rememberArt(R.drawable.art_card_back)
    val measurer = rememberTextMeasurer(cacheSize = 12)
    val onTouch by rememberUpdatedState(onTouchChanged)
    var pressed by remember { mutableStateOf(false) }
    val touch = animateFloatAsState(if (pressed || isLocalTouching) 1f else 0f, tween(260), label = "orb_touch")
    val smoothProgress = animateFloatAsState(progress.coerceIn(0f, 1f), tween(140, easing = LinearEasing), label = "orb_progress")
    val pressScale = animateFloatAsState(if (pressed) 0.972f else 1f, MindMotion.Press, label = "orb_press")
    val seconds = rememberShaderSeconds(ORB_CLOCK_PERIOD, "orb_clock")
    val touchingCount = players.count { it.isTouchingTable }
    val accent = if (isBlindMode) MindPalette.SolarGold else MindPalette.AstralCyan
    val levelLabel = if (isBlindMode) "BLIND · LEVEL $level" else "LEVEL $level"

    Box(
        modifier = modifier
            .size(240.dp)
            .graphicsLayer {
                scaleX = pressScale.value
                scaleY = pressScale.value
            }
            .semantics {
                role = Role.Button
                contentDescription = "$levelLabel. Press and hold to synchronise minds. " +
                    "$touchingCount of ${players.size} minds touching."
            }
            .pointerInput(Unit) {
                // Rock-solid hold: stays "touching" until every finger lifts, even if it slides off.
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false)
                    pressed = true
                    onTouch(true)
                    try {
                        do {
                            val event = awaitPointerEvent()
                            event.changes.forEach { if (it.pressed) it.consume() }
                        } while (event.changes.any { it.pressed })
                    } finally {
                        pressed = false
                        onTouch(false)
                    }
                }
            }
            .drawWithCache {
                val geo = OrbGeometry(this.size)
                onDrawBehind {
                    drawOrb(
                        geo = geo,
                        time = seconds.value,
                        touch = touch.value,
                        progress = smoothProgress.value,
                        accent = accent,
                        rabbitArt = rabbitArt,
                        players = players,
                        measurer = measurer,
                        levelLabel = levelLabel,
                        touchingCount = touchingCount
                    )
                }
            }
    )
}

private class OrbGeometry(size: Size) {
    val c = Offset(size.width / 2f, size.height / 2f)
    val r = size.minDimension / 2f
    val ticks = Path().apply {
        for (i in 0 until 72) {
            val a = i * TAU / 72f
            val long = i % 6 == 0
            val r0 = r * if (long) 0.885f else 0.905f
            val r1 = r * 0.935f
            moveTo(c.x + cos(a) * r0, c.y + sin(a) * r0)
            lineTo(c.x + cos(a) * r1, c.y + sin(a) * r1)
        }
    }
    val hexagram = Path().apply {
        val rr = r * 0.55f
        for (tri in 0..1) {
            for (k in 0..2) {
                val a = -PI.toFloat() / 2f + tri * PI.toFloat() / 3f + k * TAU / 3f
                val x = c.x + cos(a) * rr
                val y = c.y + sin(a) * rr
                if (k == 0) moveTo(x, y) else lineTo(x, y)
            }
            close()
        }
    }
    val coreRadius = r * 0.255f
    val coreClip = Path().apply { addOval(Rect(c, coreRadius)) }
    val arcRadius = r * 0.70f
    val dotted = PathEffect.dashPathEffect(floatArrayOf(r * 0.012f, r * 0.045f), 0f)
    val sweep = Brush.sweepGradient(
        0f to MindPalette.AstralCyan,
        0.45f to MindPalette.CosmicViolet,
        0.8f to MindPalette.CosmicMagenta,
        1f to MindPalette.NeonRose,
        center = c
    )
}

private fun DrawScope.drawOrb(
    geo: OrbGeometry,
    time: Float,
    touch: Float,
    progress: Float,
    accent: Color,
    rabbitArt: androidx.compose.ui.graphics.ImageBitmap,
    players: List<PlayerPublicInfo>,
    measurer: TextMeasurer,
    levelLabel: String,
    touchingCount: Int
) {
    val c = geo.c
    val r = geo.r
    val hair = max(1f, 0.8.dp.toPx())
    val cycle = time / ORB_CLOCK_PERIOD * TAU // one revolution per clock period
    val breath = 0.5f + 0.5f * sin(cycle * 100f) // ~6 s breath

    // 0 — Altar aura disc.
    drawCircle(
        brush = Brush.radialGradient(
            0f to lerp(MindPalette.CosmicViolet, accent, touch).copy(alpha = 0.30f + 0.22f * touch),
            0.62f to MindPalette.DeepCosmos.copy(alpha = 0.62f),
            1f to Color.Transparent,
            center = c,
            radius = r
        ),
        radius = r,
        center = c
    )

    // 1 — Telepathic plasma field.
    drawPlasma(c, r * 0.68f, cycle, progress, touch)

    // 2 — Outer orbital ring with clock ticks (slow clockwise).
    rotate(degrees = (cycle * 6f).toDegrees(), pivot = c) {
        drawPath(geo.ticks, MindPalette.RabbitWhite.copy(alpha = 0.30f + 0.2f * touch), style = Stroke(width = hair))
    }
    drawCircle(MindPalette.RabbitWhite.copy(alpha = 0.16f), radius = r * 0.94f, center = c, style = Stroke(width = hair))

    // 3 — Dotted starlight ring (counter-rotating) with four orbiting sparks.
    rotate(degrees = (-cycle * 11f).toDegrees(), pivot = c) {
        drawCircle(
            MindPalette.MistSilver.copy(alpha = 0.38f),
            radius = r * 0.815f,
            center = c,
            style = Stroke(width = hair * 1.4f, cap = StrokeCap.Round, pathEffect = geo.dotted)
        )
        for (k in 0..3) {
            val a = k * TAU / 4f
            val p = Offset(c.x + cos(a) * r * 0.815f, c.y + sin(a) * r * 0.815f)
            drawCircle(accent.copy(alpha = 0.35f), radius = r * 0.035f, center = p)
            val star = Path().apply { addAstralStar(p, r * 0.035f, r * 0.010f) }
            drawPath(star, Color.White.copy(alpha = 0.9f))
        }
    }

    // 4 — Sacred geometry: seed of life (CCW) and hexagram (CW).
    rotate(degrees = (-cycle * 5f).toDegrees(), pivot = c) {
        val sr = r * 0.275f
        val col = MindPalette.EtherealPurple.copy(alpha = 0.20f + 0.18f * touch)
        drawCircle(col, radius = sr, center = c, style = Stroke(width = hair))
        for (k in 0 until 6) {
            val a = k * TAU / 6f
            drawCircle(col, radius = sr, center = Offset(c.x + cos(a) * sr, c.y + sin(a) * sr), style = Stroke(width = hair))
        }
    }
    rotate(degrees = (cycle * 8f).toDegrees(), pivot = c) {
        drawPath(geo.hexagram, accent.copy(alpha = 0.20f + 0.30f * touch), style = Stroke(width = hair))
    }

    // 5 — Sync progress arc (cyan → magenta) with glow and a bright leading spark.
    drawCircle(Color.White.copy(alpha = 0.07f), radius = geo.arcRadius, center = c, style = Stroke(width = 4.dp.toPx()))
    val sweepDeg = 360f * progress
    if (sweepDeg > 0.5f) {
        val tl = Offset(c.x - geo.arcRadius, c.y - geo.arcRadius)
        val arcSize = Size(geo.arcRadius * 2f, geo.arcRadius * 2f)
        rotate(degrees = -90f, pivot = c) {
            drawArc(geo.sweep, 0f, sweepDeg, false, tl, arcSize, alpha = 0.16f, style = Stroke(16.dp.toPx(), cap = StrokeCap.Round))
            drawArc(geo.sweep, 0f, sweepDeg, false, tl, arcSize, alpha = 0.38f, style = Stroke(8.dp.toPx(), cap = StrokeCap.Round))
            drawArc(geo.sweep, 0f, sweepDeg, false, tl, arcSize, style = Stroke(3.5.dp.toPx(), cap = StrokeCap.Round))
        }
        val headA = (-90f + sweepDeg) * PI.toFloat() / 180f
        val head = Offset(c.x + cos(headA) * geo.arcRadius, c.y + sin(headA) * geo.arcRadius)
        drawCircle(
            brush = Brush.radialGradient(listOf(Color.White.copy(alpha = 0.9f), MindPalette.AstralCyan.copy(alpha = 0.4f), Color.Transparent), center = head, radius = 12.dp.toPx()),
            radius = 12.dp.toPx(),
            center = head
        )
        drawCircle(Color.White, radius = 2.6.dp.toPx(), center = head)
    }

    // 6 — Mind-waves rippling out of the core while a finger rests on the altar.
    if (touch > 0.01f) {
        for (k in 0..2) {
            val ph = fract(cycle * 430f / TAU + k / 3f) // ~1.4 s per wave
            val rr = lerpF(geo.coreRadius, r * 0.68f, ph)
            drawCircle(
                accent.copy(alpha = touch * (1f - ph) * (1f - ph) * 0.55f),
                radius = rr,
                center = c,
                style = Stroke(width = hair * (1.5f + 2f * (1f - ph)))
            )
        }
    }

    // 7 — Player energy filaments + seat nodes.
    drawSeats(c, r, cycle, players, measurer)

    // 8 — Breathing white-rabbit core.
    val coreR = geo.coreRadius
    val glowR = coreR * (1.55f + 0.25f * touch)
    drawCircle(
        brush = Brush.radialGradient(
            listOf(lerp(MindPalette.RabbitWhite, accent, 0.5f).copy(alpha = 0.22f + 0.3f * touch + 0.1f * breath), Color.Transparent),
            center = c,
            radius = glowR
        ),
        radius = glowR,
        center = c
    )
    clipPath(geo.coreClip) {
        val zoom = 1f + 0.035f * breath + 0.04f * touch
        val half = coreR * zoom
        // Crop the luminous rabbit out of the card-back medallion.
        drawArtRegion(
            image = rabbitArt,
            src = Rect(left = 268f, top = 478f, right = 580f, bottom = 790f),
            topLeft = Offset(c.x - half, c.y - half),
            dstSize = Size(half * 2f, half * 2f)
        )
        drawCircle(accent.copy(alpha = 0.10f * touch), radius = coreR, center = c)
    }
    drawCircle(
        lerp(MindPalette.MistSilver, accent, 0.4f + 0.6f * touch).copy(alpha = 0.55f + 0.35f * breath),
        radius = coreR + hair,
        center = c,
        style = Stroke(width = hair * 1.6f)
    )

    // 9 — Ritual typography.
    val shadow = Shadow(Color.Black.copy(alpha = 0.85f), Offset.Zero, 8.dp.toPx())
    drawCenteredLabel(
        measurer, levelLabel, Offset(c.x, c.y - r * 0.44f),
        baseStyle(r * 0.085f, FontWeight.Black, accent, 0.22f), shadow
    )
    val status = if (touch > 0.5f) "SYNCING ${(progress * 100f).toInt().coerceIn(0, 100)}%" else "HOLD TO SYNC"
    drawCenteredLabel(
        measurer, status, Offset(c.x, c.y + r * 0.405f),
        baseStyle(r * 0.092f, FontWeight.Bold, MindPalette.RabbitWhite, 0.12f), shadow
    )
    if (players.isNotEmpty()) {
        drawCenteredLabel(
            measurer, "$touchingCount / ${players.size} MINDS", Offset(c.x, c.y + r * 0.53f),
            baseStyle(r * 0.062f, FontWeight.SemiBold, MindPalette.MistSilver, 0.18f), shadow
        )
    }
}

private fun DrawScope.drawPlasma(c: Offset, radius: Float, cycle: Float, progress: Float, touch: Float) {
    val shader = MindShaders.orbPlasma
    if (shader != null) {
        try {
            shader.setFloatUniform("iSize", radius * 2f, radius * 2f)
            shader.setFloatUniform("iSpin", (cycle * 33f) % TAU)
            shader.setFloatUniform("iPhase", (cycle * 10f) % TAU)
            shader.setFloatUniform("iProgress", progress)
            shader.setFloatUniform("iTouch", touch)
            shader.setColor4("iColorA", MindPalette.AstralCyan, 1f)
            shader.setColor4("iColorB", MindPalette.CosmicMagenta, 1f)
            translate(c.x - radius, c.y - radius) {
                drawRect(brush = ShaderBrush(shader), size = Size(radius * 2f, radius * 2f))
            }
            return
        } catch (t: Throwable) {
            MindShaders.retire(MindShaders.KEY_ORB, t)
        }
    }
    drawCircle(
        brush = Brush.radialGradient(
            listOf(
                lerp(MindPalette.AstralCyan, MindPalette.CosmicMagenta, progress).copy(alpha = 0.25f + 0.35f * touch),
                Color.Transparent
            ),
            center = c,
            radius = radius
        ),
        radius = radius,
        center = c
    )
}

private fun DrawScope.drawSeats(c: Offset, r: Float, cycle: Float, players: List<PlayerPublicInfo>, measurer: TextMeasurer) {
    if (players.isEmpty()) return
    val n = players.size
    val nodeR = r * 0.085f
    val seatR = r * 0.90f
    val coreEdge = r * 0.28f
    players.forEachIndexed { i, player ->
        val a = PI.toFloat() / 2f + i * TAU / n
        val dir = Offset(cos(a), sin(a))
        val node = c + dir * seatR
        val color = Color(player.avatarColorHex)
        val dim = if (player.isConnected) 1f else 0.4f

        if (player.isTouchingTable) {
            val target = c + dir * coreEdge
            val perp = Offset(-dir.y, dir.x)
            val bend = r * 0.13f * sin(cycle * 90f + i * 1.7f)
            val ctrl = (node + target) / 2f + perp * bend
            val filament = Path().apply {
                moveTo(node.x, node.y)
                quadraticTo(ctrl.x, ctrl.y, target.x, target.y)
            }
            val brush = Brush.linearGradient(listOf(color, Color.White), start = node, end = target)
            drawPath(filament, brush, alpha = 0.14f * dim, style = Stroke(9.dp.toPx(), cap = StrokeCap.Round))
            drawPath(filament, brush, alpha = 0.34f * dim, style = Stroke(4.dp.toPx(), cap = StrokeCap.Round))
            drawPath(filament, brush, alpha = 0.95f * dim, style = Stroke(1.6.dp.toPx(), cap = StrokeCap.Round))
            // Energy beads streaming inward.
            for (k in 0..2) {
                val s = fract(cycle * 400f / TAU + k / 3f + i * 0.21f) // ~1.5 s per bead
                val u = 1f - s
                val p = node * (u * u) + ctrl * (2f * u * s) + target * (s * s)
                drawCircle(Color.White.copy(alpha = 0.9f * dim * (0.4f + 0.6f * s)), radius = 2.2.dp.toPx(), center = p)
                drawCircle(color.copy(alpha = 0.35f * dim), radius = 5.dp.toPx(), center = p)
            }
            drawCircle(
                brush = Brush.radialGradient(listOf(color.copy(alpha = 0.55f * dim), Color.Transparent), center = node, radius = nodeR * 2.2f),
                radius = nodeR * 2.2f,
                center = node
            )
        }

        drawCircle(
            brush = Brush.radialGradient(
                listOf(lerp(color, Color.White, 0.35f), color.copy(alpha = 0.85f), MindPalette.VoidIndigo),
                center = node - Offset(nodeR * 0.3f, nodeR * 0.3f),
                radius = nodeR * 1.4f
            ),
            radius = nodeR,
            center = node,
            alpha = dim
        )
        drawCircle(
            Color.White.copy(alpha = (if (player.isTouchingTable) 0.95f else 0.45f) * dim),
            radius = nodeR,
            center = node,
            style = Stroke(width = max(1f, 1.2.dp.toPx()))
        )
        val initial = player.name.trim().firstOrNull()?.uppercaseChar()?.toString() ?: "?"
        drawCenteredLabel(
            measurer, initial, node,
            baseStyle(nodeR * 1.05f, FontWeight.Black, MindPalette.VoidIndigo.copy(alpha = dim), 0f),
            null
        )
    }
}

private fun DrawScope.baseStyle(px: Float, weight: FontWeight, color: Color, tracking: Float): TextStyle =
    TextStyle(
        fontFamily = MindFonts.Display,
        fontWeight = weight,
        fontSize = px.toSp(),
        letterSpacing = tracking.em,
        color = color
    )

private fun DrawScope.drawCenteredLabel(
    measurer: TextMeasurer,
    text: String,
    center: Offset,
    style: TextStyle,
    shadow: Shadow?
) {
    val layout = measurer.measure(text, style, softWrap = false, maxLines = 1)
    drawText(
        layout,
        topLeft = Offset(center.x - layout.size.width / 2f, center.y - layout.size.height / 2f),
        shadow = shadow
    )
}

private fun Float.toDegrees(): Float = this * 180f / PI.toFloat()
