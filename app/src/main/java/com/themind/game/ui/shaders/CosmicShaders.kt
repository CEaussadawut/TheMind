package com.themind.game.ui.shaders

import android.graphics.RuntimeShader
import android.os.Build
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ShaderBrush
import com.themind.game.core.contract.MindPalette

/**
 * BASELINE STUB — EXCLUSIVE TO CLAUDE #2 (Visual Graphics, Shaders & Card UI).
 * Android 13–16 AGSL RuntimeShader showcase. Expand into full flowing nebula warp,
 * telepathic wave ripple on pulseTrigger, rising silence heartbeat vignette,
 * shuriken cyan energy slash, and crimson glass-fracture mistake overlay!
 */
private const val BASELINE_NEBULA_AGSL = """
uniform float2 iResolution;
uniform float iTime;
uniform float iTension;

half4 main(float2 fragCoord) {
    float2 uv = fragCoord / max(iResolution, float2(1.0));
    float2 p = uv - 0.5;
    float d = length(p);
    float wave = sin(d * 18.0 - iTime * 1.4) * 0.5 + 0.5;
    float aura = exp(-d * 3.5) * (0.14 + 0.12 * wave);
    float3 cyan = float3(0.17, 0.91, 0.96);
    float3 magenta = float3(0.91, 0.21, 0.54);
    float3 col = mix(cyan, magenta, smoothstep(0.0, 0.7, uv.x + sin(iTime * 0.3) * 0.2)) * aura;
    float vignette = smoothstep(0.35, 0.85, d) * iTension * 0.35;
    col += float3(1.0, 0.18, 0.33) * vignette;
    return half4(half3(col), half(clamp(aura + vignette, 0.0, 0.55)));
}
"""

@Composable
fun CosmicShaderBackdrop(
    tension: Float = 0f,
    pulseTrigger: Long = 0L,
    isMistakeFlash: Boolean = false,
    isShurikenSlash: Boolean = false,
    modifier: Modifier = Modifier
) {
    val transition = rememberInfiniteTransition(label = "cosmic_shader")
    val time by transition.animateFloat(
        initialValue = 0f,
        targetValue = 62.8318f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 40_000, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "shader_time"
    )

    val shader = remember {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            RuntimeShader(BASELINE_NEBULA_AGSL)
        } else null
    }

    Canvas(modifier = modifier.fillMaxSize()) {
        if (shader != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            shader.setFloatUniform("iResolution", size.width, size.height)
            shader.setFloatUniform("iTime", time)
            shader.setFloatUniform("iTension", tension.coerceIn(0f, 1f))
            drawRect(brush = ShaderBrush(shader))
        }
        if (isMistakeFlash) {
            drawRect(MindPalette.CrimsonFracture.copy(alpha = 0.28f))
        }
        if (isShurikenSlash) {
            drawRect(MindPalette.AstralCyan.copy(alpha = 0.22f))
        }
    }
}

@Composable
fun TelepathicAuraModifier(tension: Float, accentColor: Color): Modifier = Modifier
