package com.themind.game.audio

import android.content.Context
import android.os.Build
import android.os.VibrationAttributes
import android.os.VibrationEffect
import android.os.VibrationEffect.Composition
import android.os.Vibrator
import android.os.VibratorManager
import androidx.annotation.RequiresApi

/**
 * Tactile signatures for The Mind, tuned for modern linear-resonant actuators.
 *
 * Each effect prefers the richest API the device supports and degrades gracefully:
 * Android 16 envelope effects -> haptic primitives (compositions) -> amplitude waveforms ->
 * on/off waveforms / predefined clicks. Every call is fully guarded.
 */
internal class MindHaptics(context: Context) {

    private val vibrator: Vibrator? = runCatching {
        context.getSystemService(VibratorManager::class.java)?.defaultVibrator
    }.getOrNull()

    private val available: Boolean = runCatching { vibrator?.hasVibrator() == true }.getOrDefault(false)
    private val amplitudeControl: Boolean = runCatching { vibrator?.hasAmplitudeControl() == true }.getOrDefault(false)

    private val envelopeEffects: Boolean = Build.VERSION.SDK_INT >= 36 &&
        runCatching { vibrator?.areEnvelopeEffectsSupported() == true }.getOrDefault(false)

    private val supportedPrimitives: Set<Int> = runCatching {
        val all = intArrayOf(
            Composition.PRIMITIVE_CLICK,
            Composition.PRIMITIVE_TICK,
            Composition.PRIMITIVE_LOW_TICK,
            Composition.PRIMITIVE_THUD,
            Composition.PRIMITIVE_SPIN,
            Composition.PRIMITIVE_QUICK_RISE,
            Composition.PRIMITIVE_SLOW_RISE,
            Composition.PRIMITIVE_QUICK_FALL
        )
        val flags = vibrator?.arePrimitivesSupported(*all) ?: BooleanArray(all.size)
        all.filterIndexed { index, _ -> flags.getOrElse(index) { false } }.toSet()
    }.getOrDefault(emptySet())

    private val touchAttributes: VibrationAttributes? = runCatching {
        VibrationAttributes.createForUsage(VibrationAttributes.USAGE_TOUCH)
    }.getOrNull()

    private val gameAttributes: VibrationAttributes? = runCatching {
        VibrationAttributes.createForUsage(VibrationAttributes.USAGE_MEDIA)
    }.getOrNull()

    val isAvailable: Boolean
        get() = available

    fun buttonTap() = touch {
        primitives(Composition.PRIMITIVE_CLICK to 0.7f)
            ?: VibrationEffect.createPredefined(VibrationEffect.EFFECT_CLICK)
    }

    fun hoverTick() = touch {
        primitives(Composition.PRIMITIVE_LOW_TICK to 0.45f)
            ?: primitives(Composition.PRIMITIVE_TICK to 0.35f)
            ?: VibrationEffect.createPredefined(VibrationEffect.EFFECT_TICK)
    }

    fun cardPlay() = game {
        primitives(Composition.PRIMITIVE_THUD to 0.85f)
            ?: primitives(Composition.PRIMITIVE_CLICK to 1f)
            ?: VibrationEffect.createPredefined(VibrationEffect.EFFECT_HEAVY_CLICK)
    }

    fun faceDownPlay() = game {
        primitives(Composition.PRIMITIVE_LOW_TICK to 0.8f)
            ?: VibrationEffect.createPredefined(VibrationEffect.EFFECT_CLICK)
    }

    fun concentrationHold() = touch {
        envelope(0.25f, Triple(0.45f, 0.3f, 220L), Triple(0.2f, 0.25f, 180L))
            ?: primitives(Composition.PRIMITIVE_SLOW_RISE to 0.5f)
            ?: amplitudeWave(longArrayOf(40, 40, 40, 40, 40, 40), intArrayOf(30, 60, 90, 120, 90, 50))
            ?: VibrationEffect.createOneShot(30L, VibrationEffect.DEFAULT_AMPLITUDE)
    }

    fun concentrationRelease() = touch {
        primitives(Composition.PRIMITIVE_TICK to 0.3f)
    }

    fun syncBloom() = game {
        envelope(
            0.35f,
            Triple(0.35f, 0.3f, 90L),
            Triple(0.95f, 0.55f, 160L),
            Triple(0.5f, 0.4f, 200L),
            Triple(0f, 0.3f, 360L)
        )
            ?: primitives(Composition.PRIMITIVE_SLOW_RISE to 0.8f, Composition.PRIMITIVE_QUICK_FALL to 0.7f)
            ?: amplitudeWave(longArrayOf(60, 60, 80, 80, 120, 160), intArrayOf(40, 110, 200, 160, 90, 30))
            ?: VibrationEffect.createWaveform(longArrayOf(0, 120, 80, 60), -1)
    }

    fun shurikenProposed() = game {
        primitives(Composition.PRIMITIVE_QUICK_RISE to 0.6f)
            ?: VibrationEffect.createPredefined(VibrationEffect.EFFECT_TICK)
    }

    /** Three crisp slashes. */
    fun shurikenSlash() = game {
        primitivesSpaced(70, Composition.PRIMITIVE_QUICK_FALL to 0.85f, Composition.PRIMITIVE_QUICK_FALL to 0.9f, Composition.PRIMITIVE_QUICK_FALL to 1f)
            ?: primitivesSpaced(70, Composition.PRIMITIVE_CLICK to 0.8f, Composition.PRIMITIVE_CLICK to 0.9f, Composition.PRIMITIVE_CLICK to 1f)
            ?: amplitudeWave(longArrayOf(0, 22, 60, 22, 60, 26), intArrayOf(0, 230, 0, 240, 0, 255))
            ?: VibrationEffect.createWaveform(longArrayOf(0, 22, 60, 22, 60, 26), -1)
    }

    fun shurikenCancelled() = game {
        primitives(Composition.PRIMITIVE_LOW_TICK to 0.6f, Composition.PRIMITIVE_LOW_TICK to 0.35f)
            ?: VibrationEffect.createPredefined(VibrationEffect.EFFECT_TICK)
    }

    /** Heavy double buzz. */
    fun mistake() = game {
        amplitudeWave(longArrayOf(0, 90, 70, 150), intArrayOf(0, 255, 0, 220))
            ?: VibrationEffect.createWaveform(longArrayOf(0, 90, 70, 150), -1)
    }

    /** Rising crescendo of taps blooming into a swell. */
    fun levelClear() = game {
        envelope(
            0.2f,
            Triple(0.25f, 0.4f, 120L),
            Triple(0.5f, 0.5f, 140L),
            Triple(0.85f, 0.65f, 160L),
            Triple(0f, 0.4f, 260L)
        )
            ?: primitivesSpaced(
                80,
                Composition.PRIMITIVE_TICK to 0.3f,
                Composition.PRIMITIVE_TICK to 0.5f,
                Composition.PRIMITIVE_CLICK to 0.7f,
                Composition.PRIMITIVE_CLICK to 1f
            )
            ?: amplitudeWave(longArrayOf(0, 30, 50, 30, 50, 40, 50, 60), intArrayOf(0, 60, 0, 120, 0, 190, 0, 255))
            ?: VibrationEffect.createWaveform(longArrayOf(0, 30, 50, 30, 50, 40, 50, 60), -1)
    }

    fun victory() = game {
        envelope(
            0.2f,
            Triple(0.3f, 0.4f, 140L),
            Triple(0.6f, 0.55f, 160L),
            Triple(1f, 0.7f, 200L),
            Triple(0.6f, 0.5f, 220L),
            Triple(0f, 0.35f, 420L)
        )
            ?: primitivesSpaced(
                80,
                Composition.PRIMITIVE_TICK to 0.35f,
                Composition.PRIMITIVE_CLICK to 0.6f,
                Composition.PRIMITIVE_CLICK to 0.85f,
                Composition.PRIMITIVE_SPIN to 0.9f
            )
            ?: amplitudeWave(longArrayOf(0, 40, 50, 40, 50, 60, 60, 220), intArrayOf(0, 80, 0, 150, 0, 220, 0, 180))
            ?: VibrationEffect.createWaveform(longArrayOf(0, 40, 50, 40, 50, 60, 60, 220), -1)
    }

    /** Slow fading sigh. */
    fun defeat() = game {
        envelope(0.3f, Triple(0.7f, 0.25f, 180L), Triple(0.35f, 0.2f, 500L), Triple(0f, 0.15f, 700L))
            ?: amplitudeWave(longArrayOf(0, 120, 120, 160, 200, 240), intArrayOf(0, 170, 120, 80, 45, 18))
            ?: VibrationEffect.createOneShot(220L, VibrationEffect.DEFAULT_AMPLITUDE)
    }

    fun blindReveal(outOfOrder: Boolean) = game {
        if (outOfOrder) {
            amplitudeWave(longArrayOf(0, 70), intArrayOf(0, 230))
                ?: VibrationEffect.createPredefined(VibrationEffect.EFFECT_HEAVY_CLICK)
        } else {
            primitives(Composition.PRIMITIVE_TICK to 0.5f)
                ?: VibrationEffect.createPredefined(VibrationEffect.EFFECT_TICK)
        }
    }

    fun lightTick() = game {
        primitives(Composition.PRIMITIVE_TICK to 0.4f)
            ?: VibrationEffect.createPredefined(VibrationEffect.EFFECT_TICK)
    }

    fun cancel() {
        runCatching { vibrator?.cancel() }
    }

    // ---------------------------------------------------------------------------------------------

    private inline fun touch(build: () -> VibrationEffect?) = vibrate(touchAttributes, build)

    private inline fun game(build: () -> VibrationEffect?) = vibrate(gameAttributes, build)

    private inline fun vibrate(attributes: VibrationAttributes?, build: () -> VibrationEffect?) {
        val v = vibrator ?: return
        if (!available) return
        try {
            val effect = build() ?: return
            if (attributes != null) v.vibrate(effect, attributes) else v.vibrate(effect)
        } catch (_: Throwable) {
            // Haptics are a garnish: never let a vendor quirk crash gameplay.
        }
    }

    private fun primitives(vararg steps: Pair<Int, Float>): VibrationEffect? = primitivesSpaced(0, *steps)

    private fun primitivesSpaced(delayMs: Int, vararg steps: Pair<Int, Float>): VibrationEffect? {
        if (steps.isEmpty() || steps.any { it.first !in supportedPrimitives }) return null
        return runCatching {
            val composition = VibrationEffect.startComposition()
            steps.forEachIndexed { index, (primitive, scale) ->
                composition.addPrimitive(primitive, scale.coerceIn(0f, 1f), if (index == 0) 0 else delayMs)
            }
            composition.compose()
        }.getOrNull()
    }

    private fun amplitudeWave(timings: LongArray, amplitudes: IntArray): VibrationEffect? {
        if (!amplitudeControl) return null
        return runCatching { VibrationEffect.createWaveform(timings, amplitudes, -1) }.getOrNull()
    }

    /** Android 16 envelope effect: (intensity, sharpness, durationMs) control points. */
    private fun envelope(initialSharpness: Float, vararg points: Triple<Float, Float, Long>): VibrationEffect? {
        if (!envelopeEffects) return null
        return if (Build.VERSION.SDK_INT >= 36) buildEnvelope(initialSharpness, points) else null
    }

    @RequiresApi(36)
    private fun buildEnvelope(initialSharpness: Float, points: Array<out Triple<Float, Float, Long>>): VibrationEffect? =
        runCatching {
            val builder = VibrationEffect.BasicEnvelopeBuilder().setInitialSharpness(initialSharpness)
            points.forEach { (intensity, sharpness, duration) ->
                builder.addControlPoint(intensity.coerceIn(0f, 1f), sharpness.coerceIn(0f, 1f), duration)
            }
            builder.build()
        }.getOrNull()
}
