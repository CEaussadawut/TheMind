package com.themind.game.ui.shaders

import android.graphics.RuntimeShader
import android.util.Log
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.layout
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import kotlin.math.ceil
import kotlin.math.max

/**
 * Process-wide cache of compiled AGSL RuntimeShaders.
 *
 * A single RuntimeShader instance may safely be shared by many draws on the UI thread: each draw
 * call snapshots the current uniforms into an immutable native shader (copy-on-write), so setting
 * uniforms right before every draw is all that is required.
 *
 * Any compile or uniform error is logged once and the shader is retired; every caller has a
 * Canvas fallback, so a driver quirk can never crash the game.
 */
internal object MindShaders {
    private const val TAG = "MindShaders"
    private val compiled = HashMap<String, RuntimeShader>()
    private val broken = HashSet<String>()

    private fun obtain(key: String, source: String): RuntimeShader? {
        if (key in broken) return null
        compiled[key]?.let { return it }
        return try {
            RuntimeShader(source).also { compiled[key] = it }
        } catch (t: Throwable) {
            Log.e(TAG, "AGSL shader '$key' failed to compile — using Canvas fallback", t)
            broken += key
            null
        }
    }

    fun retire(key: String, cause: Throwable) {
        if (broken.add(key)) Log.e(TAG, "AGSL shader '$key' failed at draw time — using Canvas fallback", cause)
        compiled.remove(key)
    }

    val nebula: RuntimeShader? get() = obtain(KEY_NEBULA, AgslSources.NEBULA)
    val softFx: RuntimeShader? get() = obtain(KEY_SOFT_FX, AgslSources.SOFT_FX)
    val sharpFx: RuntimeShader? get() = obtain(KEY_SHARP_FX, AgslSources.SHARP_FX)
    val aura: RuntimeShader? get() = obtain(KEY_AURA, AgslSources.AURA)
    val foil: RuntimeShader? get() = obtain(KEY_FOIL, AgslSources.FOIL)
    val orbPlasma: RuntimeShader? get() = obtain(KEY_ORB, AgslSources.ORB_PLASMA)

    const val KEY_NEBULA = "nebula"
    const val KEY_SOFT_FX = "soft_fx"
    const val KEY_SHARP_FX = "sharp_fx"
    const val KEY_AURA = "aura"
    const val KEY_FOIL = "foil"
    const val KEY_ORB = "orb_plasma"
}

/** Sets `iColor`-style float4 uniforms from a Compose colour. */
internal fun RuntimeShader.setColor4(name: String, color: Color, alpha: Float = color.alpha) {
    setFloatUniform(name, color.red, color.green, color.blue, alpha)
}

/**
 * Renders the content into an offscreen layer [factor]× smaller than the incoming bounds and
 * upscales it with bilinear filtering. Ideal for soft full-screen shaders (nebula mist) where the
 * per-pixel cost would otherwise be paid 2.6 million times per frame.
 */
internal fun Modifier.downsampledLayer(factor: Float): Modifier = layout { measurable, constraints ->
    val fullW = if (constraints.hasBoundedWidth) constraints.maxWidth else constraints.minWidth
    val fullH = if (constraints.hasBoundedHeight) constraints.maxHeight else constraints.minHeight
    val w = max(1, ceil(fullW / factor).toInt())
    val h = max(1, ceil(fullH / factor).toInt())
    val placeable = measurable.measure(Constraints.fixed(w, h))
    layout(fullW, fullH) {
        placeable.placeWithLayer(0, 0) {
            scaleX = fullW / w.toFloat()
            scaleY = fullH / h.toFloat()
            transformOrigin = TransformOrigin(0f, 0f)
            compositingStrategy = CompositingStrategy.Offscreen
        }
    }
}

/**
 * A seconds clock for shaders that only invalidates the draw phase of whoever reads it.
 * Wraps every [periodSeconds]; shaders keep their motion periodic over that window.
 */
@Composable
internal fun rememberShaderSeconds(periodSeconds: Int = 600, label: String = "shader_seconds"): State<Float> {
    val transition = rememberInfiniteTransition(label = label)
    return transition.animateFloat(
        initialValue = 0f,
        targetValue = periodSeconds.toFloat(),
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = periodSeconds * 1000, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = label
    )
}

/** A looping 0..1 phase (for breathing halos and rings). */
@Composable
internal fun rememberLoopPhase(durationMillis: Int, label: String = "loop_phase"): State<Float> {
    val transition = rememberInfiniteTransition(label = label)
    return transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = durationMillis, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = label
    )
}

/**
 * Draws a soft telepathic halo around the current draw bounds (or [elementSize] at the origin).
 * [intensity] 0..1.5 scales brightness, [spreadPx] is how far the glow reaches outside the edge,
 * [rings] 0..1 blends in outward-travelling mind-wave rings driven by [phase].
 */
internal fun DrawScope.drawAura(
    color: Color,
    intensity: Float,
    phase: Float,
    cornerRadiusPx: Float,
    spreadPx: Float,
    rings: Float = 1f,
    elementSize: Size = size
) {
    if (intensity <= 0.005f || elementSize.width <= 0f || elementSize.height <= 0f) return
    val shader = MindShaders.aura
    if (shader != null) {
        try {
            shader.setFloatUniform("iSize", elementSize.width, elementSize.height)
            shader.setFloatUniform("iOrigin", 0f, 0f)
            shader.setFloatUniform("iRadius", cornerRadiusPx)
            shader.setFloatUniform("iIntensity", intensity)
            shader.setFloatUniform("iPhase", phase)
            shader.setFloatUniform("iSpread", spreadPx)
            shader.setFloatUniform("iRings", rings)
            shader.setColor4("iColor", color, 1f)
            drawRect(
                brush = ShaderBrush(shader),
                topLeft = Offset(-spreadPx, -spreadPx),
                size = Size(elementSize.width + spreadPx * 2f, elementSize.height + spreadPx * 2f)
            )
            return
        } catch (t: Throwable) {
            MindShaders.retire(MindShaders.KEY_AURA, t)
        }
    }
    // Canvas fallback: stacked soft strokes.
    val i = intensity.coerceIn(0f, 1.2f)
    for (k in 1..4) {
        val grow = spreadPx * k / 4.5f
        drawRoundRect(
            color = color.copy(alpha = (0.18f * i) / k),
            topLeft = Offset(-grow, -grow),
            size = Size(elementSize.width + grow * 2f, elementSize.height + grow * 2f),
            cornerRadius = CornerRadius(cornerRadiusPx + grow),
            style = Stroke(width = spreadPx / 3.5f)
        )
    }
}

/** Modifier form of [drawAura] with lambdas so animated values are only read in the draw phase. */
internal fun Modifier.mindAura(
    color: Color,
    cornerRadius: Dp,
    spread: Dp,
    intensity: () -> Float,
    phase: () -> Float,
    rings: Float = 1f
): Modifier = drawBehind {
    // Read intensity first: an idle halo must not subscribe to the per-frame phase clock.
    val level = intensity()
    if (level <= 0.005f) return@drawBehind
    drawAura(
        color = color,
        intensity = level,
        phase = phase(),
        cornerRadiusPx = cornerRadius.toPx(),
        spreadPx = spread.toPx(),
        rings = rings
    )
}
