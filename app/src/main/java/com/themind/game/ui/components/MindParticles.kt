package com.themind.game.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalDensity
import com.themind.game.core.contract.MindPalette
import com.themind.game.core.contract.ParticleBurstType
import com.themind.game.core.contract.ParticleTrigger
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.random.Random

/**
 * High-FPS particle overlay. A preallocated struct-of-arrays pool is simulated in a
 * `withFrameNanos` loop only while particles are alive; the Canvas redraws once per frame and
 * never recomposes. The overlay never consumes touches.
 */
@Composable
internal fun ParticlesOverlay(trigger: ParticleTrigger, modifier: Modifier) {
    val density = LocalDensity.current.density
    val field = remember { ParticleField() }
    val frame = remember { mutableLongStateOf(0L) }
    val lastSeen = remember { longArrayOf(trigger.id) }

    LaunchedEffect(trigger.id) {
        // Never replay a stale trigger that was already current when the overlay appeared.
        if (trigger.id == lastSeen[0] || trigger.type == ParticleBurstType.NONE) return@LaunchedEffect
        lastSeen[0] = trigger.id
        var waits = 0
        while (field.canvasSize.width <= 0f && waits++ < 3) withFrameNanos { }
        if (field.canvasSize.width <= 0f) return@LaunchedEffect
        field.spawn(trigger, density, Random(trigger.id * 7919L + 17L))
        var last = -1L
        while (field.hasLife()) {
            withFrameNanos { now ->
                val dt = if (last < 0L) 1f / 120f else ((now - last) / 1_000_000_000f).coerceIn(0f, 1f / 30f)
                last = now
                field.step(dt)
                frame.longValue = now
            }
        }
        frame.longValue = frame.longValue + 1
    }

    Canvas(modifier = modifier.fillMaxSize()) {
        frame.longValue // subscribe: redraw once per simulated frame
        field.canvasSize = size
        field.draw(this, density)
    }
}

private const val KIND_DOT = 0
private const val KIND_SPARK = 1
private const val KIND_SHARD = 2
private const val KIND_STAR = 3

private class ParticleField(private val capacity: Int = 520) {
    var canvasSize = Size.Zero

    private val alive = BooleanArray(capacity)
    private val kind = IntArray(capacity)
    private val x = FloatArray(capacity)
    private val y = FloatArray(capacity)
    private val vx = FloatArray(capacity)
    private val vy = FloatArray(capacity)
    private val age = FloatArray(capacity)
    private val life = FloatArray(capacity)
    private val delay = FloatArray(capacity)
    private val extent = FloatArray(capacity)
    private val rot = FloatArray(capacity)
    private val vrot = FloatArray(capacity)
    private val drag = FloatArray(capacity)
    private val gravity = FloatArray(capacity)
    private val color = IntArray(capacity)
    private val link = IntArray(capacity) { -1 }
    private var cursor = 0

    // Expanding rings.
    private val ringCap = 24
    private val ringAlive = BooleanArray(ringCap)
    private val ringX = FloatArray(ringCap)
    private val ringY = FloatArray(ringCap)
    private val ringR0 = FloatArray(ringCap)
    private val ringR1 = FloatArray(ringCap)
    private val ringAge = FloatArray(ringCap)
    private val ringLife = FloatArray(ringCap)
    private val ringDelay = FloatArray(ringCap)
    private val ringWidth = FloatArray(ringCap)
    private val ringColor = IntArray(ringCap)

    // Shuriken blade flight.
    private var bladeActive = false
    private var bladeAge = 0f
    private var bladeLife = 0.55f
    private var bladeFrom = Offset.Zero
    private var bladeTo = Offset.Zero
    private var bladeSize = 0f

    private val scratch = Path()

    fun hasLife(): Boolean {
        if (bladeActive) return true
        for (i in 0 until ringCap) if (ringAlive[i]) return true
        for (i in 0 until capacity) if (alive[i]) return true
        return false
    }

    private fun slot(): Int {
        for (n in 0 until capacity) {
            val i = (cursor + n) % capacity
            if (!alive[i]) {
                cursor = (i + 1) % capacity
                return i
            }
        }
        val i = cursor
        cursor = (cursor + 1) % capacity
        return i
    }

    private fun emit(
        k: Int, px: Float, py: Float, pvx: Float, pvy: Float, plife: Float, psize: Float, pcolor: Color,
        pdelay: Float = 0f, pdrag: Float = 0f, pgravity: Float = 0f, prot: Float = 0f, pvrot: Float = 0f,
        plink: Int = -1
    ): Int {
        val i = slot()
        alive[i] = true
        kind[i] = k
        x[i] = px; y[i] = py; vx[i] = pvx; vy[i] = pvy
        age[i] = 0f; life[i] = plife; delay[i] = pdelay
        extent[i] = psize; rot[i] = prot; vrot[i] = pvrot
        drag[i] = pdrag; gravity[i] = pgravity
        color[i] = pcolor.toArgb()
        link[i] = plink
        return i
    }

    private fun ring(cx: Float, cy: Float, r0: Float, r1: Float, lifeS: Float, width: Float, c: Color, delayS: Float = 0f) {
        var idx = -1
        for (i in 0 until ringCap) if (!ringAlive[i]) { idx = i; break }
        if (idx < 0) return
        ringAlive[idx] = true
        ringX[idx] = cx; ringY[idx] = cy; ringR0[idx] = r0; ringR1[idx] = r1
        ringAge[idx] = 0f; ringLife[idx] = lifeS; ringDelay[idx] = delayS
        ringWidth[idx] = width; ringColor[idx] = c.toArgb()
    }

    fun spawn(trigger: ParticleTrigger, d: Float, rnd: Random) {
        val w = canvasSize.width
        val h = canvasSize.height
        val m = min(w, h)
        val cx = w / 2f
        val cy = h / 2f
        val accent = trigger.accentColor
        fun r(a: Float, b: Float) = a + rnd.nextFloat() * (b - a)
        fun pick(c: List<Color>) = c[rnd.nextInt(c.size)]
        val tau = (PI * 2).toFloat()

        when (trigger.type) {
            ParticleBurstType.NONE -> Unit

            ParticleBurstType.SYNC_RIPPLE -> {
                ring(cx, cy, m * 0.08f, m * 0.78f, 1.2f, 3f * d, MindPalette.AstralCyan)
                ring(cx, cy, m * 0.05f, m * 0.62f, 1.45f, 2f * d, MindPalette.CosmicViolet, 0.12f)
                ring(cx, cy, m * 0.02f, m * 0.45f, 1.1f, 1.2f * d, Color.White, 0.24f)
                repeat(72) {
                    val a = r(0f, tau)
                    val rr = r(0f, m * 0.36f)
                    emit(
                        KIND_DOT, cx + cos(a) * rr, cy + sin(a) * rr,
                        r(-20f, 20f) * d, r(-130f, -40f) * d, r(1.3f, 2.4f), r(1.4f, 3.4f) * d,
                        pick(listOf(MindPalette.AstralCyan, Color.White, MindPalette.CosmicViolet, MindPalette.ElectricBlue, accent)),
                        pdelay = r(0f, 0.35f), pdrag = 0.3f, pgravity = -12f * d
                    )
                }
            }

            ParticleBurstType.CARD_PLAY -> {
                ring(cx, cy, m * 0.05f, m * 0.40f, 0.5f, 2.5f * d, accent)
                repeat(58) {
                    val a = r(0f, tau)
                    val sp = r(180f, 560f) * d
                    emit(
                        KIND_SPARK, cx, cy, cos(a) * sp, sin(a) * sp, r(0.45f, 0.9f), r(1.2f, 2.6f) * d,
                        pick(listOf(accent, Color.White, MindPalette.AstralCyan, accent)), pdrag = 2.8f
                    )
                }
                repeat(20) {
                    val a = r(0f, tau)
                    val sp = r(60f, 200f) * d
                    emit(
                        KIND_DOT, cx, cy, cos(a) * sp, sin(a) * sp, r(0.8f, 1.3f), r(2f, 4f) * d,
                        pick(listOf(accent, Color.White)), pdrag = 1.6f
                    )
                }
            }

            ParticleBurstType.SHURIKEN_SLASH -> {
                bladeActive = true
                bladeAge = 0f
                bladeLife = 0.55f
                bladeFrom = Offset(w * 0.06f, h * 0.76f)
                bladeTo = Offset(w * 0.94f, h * 0.24f)
                bladeSize = 26f * d
                val dir = (bladeTo - bladeFrom) / (bladeTo - bladeFrom).getDistance()
                val nrm = Offset(-dir.y, dir.x)
                repeat(84) {
                    val t = rnd.nextFloat()
                    val p = bladeFrom + (bladeTo - bladeFrom) * t
                    val side = if (rnd.nextBoolean()) 1f else -1f
                    val sp = r(80f, 340f) * d
                    emit(
                        KIND_SPARK, p.x, p.y,
                        nrm.x * sp * side + dir.x * 60f * d, nrm.y * sp * side + dir.y * 60f * d,
                        r(0.35f, 0.8f), r(1f, 2.4f) * d,
                        pick(listOf(MindPalette.AstralCyan, Color.White, MindPalette.ElectricBlue, Color(0xFFBFF6FF))),
                        pdelay = t * bladeLife, pdrag = 3.2f
                    )
                }
                ring(bladeTo.x, bladeTo.y, 4f * d, m * 0.22f, 0.45f, 2f * d, MindPalette.AstralCyan, bladeLife * 0.95f)
            }

            ParticleBurstType.MISTAKE_SHATTER -> {
                ring(cx, cy, m * 0.04f, m * 0.55f, 0.6f, 3f * d, MindPalette.CrimsonFracture)
                repeat(40) {
                    val a = r(0f, tau)
                    val sp = r(140f, 520f) * d
                    emit(
                        KIND_SHARD, cx + cos(a) * 6f * d, cy + sin(a) * 6f * d, cos(a) * sp, sin(a) * sp - 80f * d,
                        r(1.1f, 1.7f), r(6f, 20f) * d,
                        pick(listOf(MindPalette.CrimsonFracture, MindPalette.NeonRose, Color(0xFFFFE3EA), MindPalette.CrimsonFracture)),
                        pdrag = 0.6f, pgravity = 900f * d, prot = r(0f, tau), pvrot = r(-7f, 7f)
                    )
                }
                repeat(44) {
                    val a = r(0f, tau)
                    val sp = r(200f, 620f) * d
                    emit(
                        KIND_SPARK, cx, cy, cos(a) * sp, sin(a) * sp, r(0.4f, 0.8f), r(1f, 2.2f) * d,
                        pick(listOf(MindPalette.CrimsonFracture, Color.White, MindPalette.NeonRose)), pdrag = 3f, pgravity = 300f * d
                    )
                }
            }

            ParticleBurstType.LEVEL_REWARD -> {
                ring(cx, cy, m * 0.06f, m * 0.6f, 0.9f, 2.5f * d, MindPalette.SolarGold)
                repeat(5) { g ->
                    val ax = w * r(0.18f, 0.82f)
                    val ay = h * r(0.52f, 0.80f)
                    val vy0 = r(-95f, -55f) * d
                    val vx0 = r(-14f, 14f) * d
                    val lifeS = r(2.2f, 2.8f)
                    val delayS = g * 0.12f
                    var prev = -1
                    var px = ax
                    var py = ay
                    repeat(6) {
                        px += r(-26f, 26f) * d
                        py += r(-30f, 4f) * d
                        prev = emit(
                            KIND_STAR, px, py, vx0, vy0, lifeS, r(3.5f, 6.5f) * d,
                            pick(listOf(MindPalette.SolarGold, MindPalette.CosmicMagenta, Color.White, MindPalette.SolarGold)),
                            pdelay = delayS, prot = r(0f, tau), plink = prev
                        )
                    }
                }
                repeat(48) {
                    val a = r(-PI.toFloat(), 0f)
                    val sp = r(150f, 420f) * d
                    emit(
                        if (rnd.nextFloat() < 0.3f) KIND_STAR else KIND_DOT, cx, cy, cos(a) * sp, sin(a) * sp,
                        r(0.9f, 1.5f), r(1.8f, 3.6f) * d,
                        pick(listOf(MindPalette.SolarGold, MindPalette.NeonRose, Color.White, MindPalette.CosmicMagenta)),
                        pdrag = 1.2f, pgravity = 260f * d, prot = r(0f, tau)
                    )
                }
            }

            ParticleBurstType.VICTORY_SUPERNOVA -> {
                val centers = arrayOf(Offset(w * 0.5f, h * 0.42f), Offset(w * 0.27f, h * 0.30f), Offset(w * 0.73f, h * 0.34f))
                val palette = arrayOf(MindPalette.AstralCyan, MindPalette.CosmicMagenta, MindPalette.SolarGold, MindPalette.EtherealPurple, Color.White)
                centers.forEachIndexed { wave, c ->
                    val delayS = wave * 0.38f
                    ring(c.x, c.y, m * 0.03f, m * 0.55f, 0.9f, 3f * d, palette[wave], delayS)
                    ring(c.x, c.y, m * 0.02f, m * 0.36f, 1.1f, 1.5f * d, Color.White, delayS + 0.1f)
                    repeat(66) { i ->
                        val a = r(0f, tau)
                        val sp = r(120f, 470f) * d
                        emit(
                            if (i % 3 == 0) KIND_DOT else KIND_SPARK, c.x, c.y, cos(a) * sp, sin(a) * sp,
                            r(1.2f, 2.0f), r(1.4f, 3.2f) * d, palette[(i + wave) % palette.size],
                            pdelay = delayS, pdrag = 1.1f, pgravity = 140f * d
                        )
                    }
                }
                repeat(32) {
                    emit(
                        KIND_STAR, w * r(0.06f, 0.94f), h * r(0.08f, 0.85f), 0f, r(-12f, -4f) * d,
                        r(0.8f, 1.4f), r(4f, 9f) * d, palette[rnd.nextInt(palette.size)],
                        pdelay = r(0f, 1.3f), prot = r(0f, tau)
                    )
                }
            }
        }
    }

    fun step(dt: Float) {
        for (i in 0 until capacity) {
            if (!alive[i]) continue
            if (delay[i] > 0f) {
                delay[i] -= dt
                continue
            }
            age[i] += dt
            if (age[i] >= life[i]) {
                alive[i] = false
                continue
            }
            val damp = max(0f, 1f - drag[i] * dt)
            vx[i] *= damp
            vy[i] = vy[i] * damp + gravity[i] * dt
            x[i] += vx[i] * dt
            y[i] += vy[i] * dt
            rot[i] += vrot[i] * dt
        }
        for (i in 0 until ringCap) {
            if (!ringAlive[i]) continue
            if (ringDelay[i] > 0f) {
                ringDelay[i] -= dt
                continue
            }
            ringAge[i] += dt
            if (ringAge[i] >= ringLife[i]) ringAlive[i] = false
        }
        if (bladeActive) {
            bladeAge += dt
            if (bladeAge >= bladeLife + 0.2f) bladeActive = false
        }
    }

    fun draw(scope: DrawScope, d: Float) = with(scope) {
        // Rings first (beneath sparks).
        for (i in 0 until ringCap) {
            if (!ringAlive[i] || ringDelay[i] > 0f) continue
            val t = (ringAge[i] / ringLife[i]).coerceIn(0f, 1f)
            val e = 1f - (1f - t) * (1f - t) * (1f - t)
            val rr = ringR0[i] + (ringR1[i] - ringR0[i]) * e
            val a = (1f - t) * (1f - t)
            val c = Color(ringColor[i])
            drawCircle(c, rr, Offset(ringX[i], ringY[i]), alpha = a * 0.25f, style = Stroke(ringWidth[i] * 4f), blendMode = BlendMode.Plus)
            drawCircle(c, rr, Offset(ringX[i], ringY[i]), alpha = a, style = Stroke(ringWidth[i]), blendMode = BlendMode.Plus)
        }

        // Constellation lines.
        for (i in 0 until capacity) {
            if (!alive[i] || kind[i] != KIND_STAR || delay[i] > 0f) continue
            val j = link[i]
            if (j < 0 || !alive[j] || kind[j] != KIND_STAR || delay[j] > 0f) continue
            val a = fade(i) * 0.55f
            drawLine(
                Color(color[i]).copy(alpha = a), Offset(x[j], y[j]), Offset(x[i], y[i]),
                strokeWidth = 0.9f * d, cap = StrokeCap.Round, blendMode = BlendMode.Plus
            )
        }

        for (i in 0 until capacity) {
            if (!alive[i] || delay[i] > 0f) continue
            val a = fade(i)
            if (a <= 0.003f) continue
            val c = Color(color[i])
            val p = Offset(x[i], y[i])
            when (kind[i]) {
                KIND_DOT -> {
                    drawCircle(c, extent[i] * 2.8f, p, alpha = a * 0.22f, blendMode = BlendMode.Plus)
                    drawCircle(c, extent[i], p, alpha = a, blendMode = BlendMode.Plus)
                }
                KIND_SPARK -> {
                    val k = 0.028f
                    val tail = Offset(x[i] - vx[i] * k, y[i] - vy[i] * k)
                    drawLine(c, tail, p, strokeWidth = extent[i] * 2.6f, cap = StrokeCap.Round, alpha = a * 0.25f, blendMode = BlendMode.Plus)
                    drawLine(c, tail, p, strokeWidth = extent[i], cap = StrokeCap.Round, alpha = a, blendMode = BlendMode.Plus)
                }
                KIND_SHARD -> {
                    val s = extent[i]
                    val r0 = rot[i]
                    scratch.reset()
                    scratch.moveTo(p.x + cos(r0) * s, p.y + sin(r0) * s)
                    scratch.lineTo(p.x + cos(r0 + 2.35f) * s * 0.55f, p.y + sin(r0 + 2.35f) * s * 0.55f)
                    scratch.lineTo(p.x + cos(r0 + 3.7f) * s * 0.75f, p.y + sin(r0 + 3.7f) * s * 0.75f)
                    scratch.close()
                    drawPath(scratch, c, alpha = a * 0.75f)
                    drawPath(scratch, Color.White, alpha = a * 0.85f, style = Stroke(width = 0.8f * d))
                }
                KIND_STAR -> {
                    val tw = 0.65f + 0.35f * sin(age[i] * 13f + i)
                    val s = extent[i] * tw
                    drawCircle(c, s * 1.6f, p, alpha = a * 0.25f, blendMode = BlendMode.Plus)
                    scratch.reset()
                    scratch.addAstralStar(p, s, s * 0.22f, rotationRadians = rot[i])
                    drawPath(scratch, Color.White, alpha = a, blendMode = BlendMode.Plus)
                }
            }
        }

        if (bladeActive) drawBlade(d)
    }

    private fun fade(i: Int): Float {
        val t = age[i] / life[i]
        val fadeIn = min(1f, t / 0.06f)
        val out = 1f - t
        return (fadeIn * out * (0.6f + 0.4f * out)).coerceIn(0f, 1f)
    }

    private fun DrawScope.drawBlade(d: Float) {
        val t = (bladeAge / bladeLife).coerceIn(0f, 1f)
        val overall = if (bladeAge > bladeLife) (1f - (bladeAge - bladeLife) / 0.2f).coerceIn(0f, 1f) else 1f
        for (k in 7 downTo 0) {
            val tk = (t - k * 0.035f).coerceIn(0f, 1f)
            val e = 1f - (1f - tk) * (1f - tk)
            val p = bladeFrom + (bladeTo - bladeFrom) * e
            val a = overall * (1f - k / 8f) * if (k == 0) 1f else 0.35f
            val spin = (bladeAge - k * 0.02f) * 34f
            val s = bladeSize * (1f - k * 0.05f)
            drawCircle(MindPalette.AstralCyan, s * 1.5f, p, alpha = a * 0.22f, blendMode = BlendMode.Plus)
            rotate(degrees = spin * 57.3f, pivot = p) {
                scratch.reset()
                scratch.addAstralStar(p, s, s * 0.28f)
                drawPath(scratch, if (k == 0) Color.White else MindPalette.AstralCyan, alpha = a, blendMode = BlendMode.Plus)
                if (k == 0) drawCircle(MindPalette.AstralCyan, s * 0.16f, p, alpha = a)
            }
        }
    }
}
