package com.themind.game.ui.shaders

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.themind.game.core.contract.MindPalette
import com.themind.game.ui.theme.MindMotion
import kotlinx.coroutines.delay
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.sin

/**
 * Android 13–16 AGSL table atmosphere (Claude #2 — Graphics).
 *
 * Frozen public API: [CosmicShaderBackdrop] and [TelepathicAuraModifier].
 *
 * Rendering is split into three layers so it stays effortless at 120 Hz:
 * 1. A quarter-resolution offscreen nebula (domain-warped fbm mist) refreshed at ~30 Hz —
 *    it drifts so slowly that higher rates are invisible.
 * 2. A half-resolution soft FX layer (heartbeat vignette, telepathic shockwave) that renders
 *    only while silence tension or a pulse is live.
 * 3. A near-full-resolution sharp FX layer (shuriken slash, glass fracture) that renders only
 *    during those ~1 s events.
 */
@Composable
fun CosmicShaderBackdrop(
    tension: Float = 0f,
    pulseTrigger: Long = 0L,
    isMistakeFlash: Boolean = false,
    isShurikenSlash: Boolean = false,
    modifier: Modifier = Modifier
) {
    val smoothTension = animateFloatAsState(
        targetValue = tension.coerceIn(0f, 1f),
        animationSpec = tween(durationMillis = 650, easing = LinearOutSlowInEasing),
        label = "backdrop_tension"
    )
    val pulse = remember { Animatable(0f) }
    val slash = remember { Animatable(0f) }
    val fracture = remember { Animatable(0f) }
    val clock = remember { BackdropClock() }
    val initialPulseTrigger = remember { pulseTrigger }

    LaunchedEffect(pulseTrigger) {
        if (pulseTrigger != initialPulseTrigger) {
            pulse.snapTo(0f)
            pulse.animateTo(1f, tween(durationMillis = MindMotion.PulseMillis, easing = LinearEasing))
        }
    }
    LaunchedEffect(isShurikenSlash) {
        if (isShurikenSlash) {
            slash.snapTo(0f)
            slash.animateTo(1f, tween(durationMillis = SLASH_MILLIS, easing = LinearEasing))
        }
    }
    LaunchedEffect(isMistakeFlash) {
        if (isMistakeFlash) {
            fracture.snapTo(0f)
            fracture.animateTo(1f, tween(durationMillis = FRACTURE_MILLIS, easing = LinearEasing))
        }
    }
    LaunchedEffect(clock) {
        clock.run(
            tension = { smoothTension.value },
            fxActive = { pulse.isRunning || slash.isRunning || fracture.isRunning }
        )
    }

    Box(modifier = modifier.fillMaxSize()) {
        // Layer 1 — flowing astral nebula (low-res, upscaled).
        Canvas(modifier = Modifier.fillMaxSize().downsampledLayer(NEBULA_DOWNSAMPLE)) {
            val pulseGlow = if (pulse.isRunning) sin(pulse.value * PI.toFloat()) else 0f
            drawNebula(clock.nebulaSeconds, smoothTension.value, pulseGlow)
        }
        // Layer 2 — soft FX (heartbeat vignette + shockwave) at half resolution.
        Canvas(modifier = Modifier.fillMaxSize().downsampledLayer(SOFT_FX_DOWNSAMPLE)) {
            val ten = smoothTension.value
            val pulseAmp = if (pulse.isRunning) 1f else 0f
            if (ten < TENSION_EPSILON && pulseAmp == 0f) return@Canvas
            drawSoftFx(
                time = clock.fxSeconds,
                tension = ten,
                beat = clock.beat,
                pulse = pulse.value,
                pulseAmp = pulseAmp
            )
        }
        // Layer 3 — sharp FX (shuriken slash + glass fracture), only alive for ~1 s at a time.
        Canvas(modifier = Modifier.fillMaxSize().downsampledLayer(SHARP_FX_DOWNSAMPLE)) {
            val slashAmp = if (slash.isRunning) 1f else 0f
            val fractureAmp = if (fracture.isRunning) 1f else 0f
            if (slashAmp == 0f && fractureAmp == 0f) return@Canvas
            drawSharpFx(
                slash = slash.value,
                slashAmp = slashAmp,
                fracture = fracture.value,
                fractureAmp = fractureAmp
            )
        }
    }
}

/**
 * A soft, multi-ring breathing luminous halo around a card or player pod, proportional to [tension].
 * Apply it before any clip/background so the glow can bloom outside the element's bounds.
 */
@Composable
fun TelepathicAuraModifier(
    tension: Float,
    accentColor: Color,
    cornerRadius: Dp = 18.dp,
    spread: Dp = 26.dp
): Modifier {
    val level = animateFloatAsState(
        targetValue = tension.coerceIn(0f, 1f),
        animationSpec = tween(durationMillis = 520),
        label = "aura_tension"
    )
    val phase = rememberLoopPhase(durationMillis = 2600, label = "aura_phase")
    return Modifier.mindAura(
        color = accentColor,
        cornerRadius = cornerRadius,
        spread = spread,
        intensity = { level.value },
        phase = { phase.value }
    )
}

// ---------------------------------------------------------------------------------------------
// Internals
// ---------------------------------------------------------------------------------------------

private const val NEBULA_DOWNSAMPLE = 4f
private const val SOFT_FX_DOWNSAMPLE = 2f
private const val SHARP_FX_DOWNSAMPLE = 1.5f
private const val NEBULA_FRAME_MILLIS = 33L
private const val CLOCK_WRAP_SECONDS = 600.0
private const val TENSION_EPSILON = 0.004f
private const val SLASH_MILLIS = 820
private const val FRACTURE_MILLIS = 1150

/**
 * Frame clock for the backdrop. Writes are throttled so readers only redraw when needed:
 * the nebula at ~30 Hz, the FX layer every frame but only while something is live.
 */
@Stable
private class BackdropClock {
    var nebulaSeconds by mutableFloatStateOf(0f)
    var fxSeconds by mutableFloatStateOf(0f)
    var beat by mutableFloatStateOf(0f)

    suspend fun run(tension: () -> Float, fxActive: () -> Boolean) {
        var last = -1L
        var lastNebula = Long.MIN_VALUE / 2
        var seconds = 0.0
        var beatPhase = 0.0
        while (true) {
            val active = tension() > TENSION_EPSILON || fxActive()
            if (!active) delay(NEBULA_FRAME_MILLIS)
            withFrameNanos { now ->
                if (last < 0L) last = now
                val dt = ((now - last) / 1_000_000_000.0).coerceIn(0.0, 0.1)
                last = now
                seconds = (seconds + dt) % CLOCK_WRAP_SECONDS
                if (now - lastNebula >= NEBULA_FRAME_MILLIS * 1_000_000L - 2_000_000L) {
                    nebulaSeconds = seconds.toFloat()
                    lastNebula = now
                }
                val ten = tension()
                if (ten > TENSION_EPSILON || fxActive()) fxSeconds = seconds.toFloat()
                if (ten > TENSION_EPSILON) {
                    // Resting ~54 bpm rising to ~100 bpm at peak silence tension.
                    val bpm = 54.0 + 46.0 * ten
                    beatPhase = (beatPhase + dt * bpm / 60.0) % 1.0
                    beat = heartbeatEnvelope(beatPhase.toFloat())
                } else if (beat != 0f) {
                    beat = 0f
                }
            }
        }
    }
}

/** Organic lub-dub: a strong first beat, a softer second ~170 ms later, then rest. */
private fun heartbeatEnvelope(phase: Float): Float {
    fun bump(x: Float, center: Float, width: Float): Float {
        val k = (x - center) / width
        return exp(-k * k)
    }
    val lub = max(bump(phase, 0.05f, 0.05f), bump(phase, 1.05f, 0.05f))
    val dub = 0.62f * max(bump(phase, 0.24f, 0.055f), bump(phase, -0.76f, 0.055f))
    return (lub + dub).coerceIn(0f, 1f)
}

private fun DrawScope.drawNebula(time: Float, tension: Float, pulseGlow: Float) {
    val shader = MindShaders.nebula
    if (shader != null) {
        try {
            shader.setFloatUniform("iResolution", size.width, size.height)
            shader.setFloatUniform("iTime", time)
            shader.setFloatUniform("iTension", tension)
            shader.setFloatUniform("iPulse", pulseGlow)
            drawRect(brush = ShaderBrush(shader))
            return
        } catch (t: Throwable) {
            MindShaders.retire(MindShaders.KEY_NEBULA, t)
        }
    }
    // Fallback: two slowly orbiting radial mists.
    val angle = time / CLOCK_WRAP_SECONDS.toFloat() * 2f * PI.toFloat() * 3f
    val r = size.minDimension * 0.85f
    val c1 = Offset(size.width * (0.5f + 0.35f * sin(angle)), size.height * 0.2f)
    val c2 = Offset(size.width * (0.5f - 0.35f * sin(angle * 0.7f)), size.height * 0.82f)
    val boost = 0.10f + 0.06f * pulseGlow + 0.04f * tension
    drawRect(Brush.radialGradient(listOf(MindPalette.CosmicViolet.copy(alpha = boost), Color.Transparent), c1, r))
    drawRect(Brush.radialGradient(listOf(MindPalette.AstralCyan.copy(alpha = boost * 0.8f), Color.Transparent), c2, r))
}

private fun DrawScope.drawSoftFx(
    time: Float,
    tension: Float,
    beat: Float,
    pulse: Float,
    pulseAmp: Float
) {
    val shader = MindShaders.softFx
    if (shader != null) {
        try {
            shader.setFloatUniform("iResolution", size.width, size.height)
            shader.setFloatUniform("iTime", time)
            shader.setFloatUniform("iTension", tension)
            shader.setFloatUniform("iBeat", beat)
            shader.setFloatUniform("iPulse", pulse)
            shader.setFloatUniform("iPulseAmp", pulseAmp)
            drawRect(brush = ShaderBrush(shader))
            return
        } catch (t: Throwable) {
            MindShaders.retire(MindShaders.KEY_SOFT_FX, t)
        }
    }
    // Canvas fallback keeps every cue readable even without RuntimeShader support.
    val diag = hypot(size.width, size.height) / 2f
    if (tension > TENSION_EPSILON) {
        drawRect(
            Brush.radialGradient(
                0.55f to Color.Transparent,
                1f to MindPalette.CrimsonFracture.copy(alpha = tension * (0.25f + 0.35f * beat)),
                center = center,
                radius = diag
            )
        )
    }
    if (pulseAmp > 0f) {
        val inv = 1f - pulse
        drawCircle(
            color = MindPalette.AstralCyan.copy(alpha = inv * 0.8f),
            radius = (1f - inv * inv * inv) * diag,
            style = Stroke(width = (1f + 5f * pulse).dp.toPx())
        )
    }
}

private fun DrawScope.drawSharpFx(slash: Float, slashAmp: Float, fracture: Float, fractureAmp: Float) {
    val shader = MindShaders.sharpFx
    if (shader != null) {
        try {
            shader.setFloatUniform("iResolution", size.width, size.height)
            shader.setFloatUniform("iSlash", slash)
            shader.setFloatUniform("iSlashAmp", slashAmp)
            shader.setFloatUniform("iFracture", fracture)
            shader.setFloatUniform("iFractureAmp", fractureAmp)
            drawRect(brush = ShaderBrush(shader))
            return
        } catch (t: Throwable) {
            MindShaders.retire(MindShaders.KEY_SHARP_FX, t)
        }
    }
    if (slashAmp > 0f) drawRect(MindPalette.AstralCyan.copy(alpha = 0.22f * (1f - slash)))
    if (fractureAmp > 0f) drawRect(MindPalette.CrimsonFracture.copy(alpha = 0.30f * (1f - fracture)))
}
