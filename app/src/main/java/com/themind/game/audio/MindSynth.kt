package com.themind.game.audio

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.tan
import kotlin.math.tanh

/**
 * Zero-asset procedural sound design for The Mind.
 *
 * Every generator returns a mono float buffer (-1..1) at [sampleRate]. All buffers start from
 * silence (sine phase 0 + raised-cosine attack) and end with a raised-cosine taper, then get
 * peak-normalized, so playback is free of clicks, pops and clipping.
 *
 * Pure Kotlin (no Android APIs) so the DSP can be verified in plain JVM unit tests.
 */
class MindSynth(val sampleRate: Int = DEFAULT_SAMPLE_RATE) {

    private val sr = sampleRate.toDouble()

    // ---------------------------------------------------------------------------------------------
    // Game sounds
    // ---------------------------------------------------------------------------------------------

    /** Ethereal glass / Rhodes bell whose pitch walks the C-Lydian scale from G3 (card 1) to C6 (card 100). */
    fun cardChime(value: Int): FloatArray {
        val f0 = frequencyForCard(value)
        val tau = (1.05 * (330.0 / f0).pow(0.35)).coerceIn(0.45, 1.6)
        val buf = buffer(seconds = (tau * 1.9).coerceIn(1.2, 2.2))
        bell(buf, 0, f0, amp = 1.0, tau = tau)
        malletNoise(buf, 0, centerHz = min(f0 * 6.0, 7_000.0), amp = 0.05, seconds = 0.012)
        softAttackFilter(buf, startHz = 2_200.0, endHz = 14_000.0, sweepSeconds = 0.045)
        return finish(buf, peak = 0.62f, fadeSeconds = 0.08)
    }

    /** Neutral muffled chime for face-down (Blind Mode) plays: deliberately reveals nothing about the value. */
    fun faceDownChime(): FloatArray {
        val buf = buffer(0.9)
        bell(buf, 0, 293.66, amp = 0.9, tau = 0.38, brightness = 0.35)
        thump(buf, 0, startHz = 120.0, endHz = 70.0, dropSeconds = 0.08, tau = 0.09, amp = 0.55)
        lowpass(buf, 1_600.0)
        return finish(buf, peak = 0.45f, fadeSeconds = 0.08)
    }

    /**
     * Ultra-soft ~18 ms crystalline tick. Only *subtly* pitched (a narrow band around 2.4 kHz) so
     * the texture follows the card without audibly broadcasting your hand to the table.
     */
    fun hoverTick(value: Int): FloatArray {
        val v = value.coerceIn(1, 100)
        val f = 2_150.0 * 2.0.pow((v - 1) / 99.0 * 0.32)
        val buf = buffer(0.018)
        partial(buf, 0, f, amp = 1.0, tau = 0.0055, attack = 0.0008)
        partial(buf, 0, f * 2.01, amp = 0.28, tau = 0.003, attack = 0.0006)
        return finish(buf, peak = 0.14f, fadeSeconds = 0.004)
    }

    /** Warm rising harmonic shimmer while a finger rests on the Concentration Orb. */
    fun concentrationShimmer(): FloatArray {
        val seconds = 1.35
        val buf = buffer(seconds)
        val voices = listOf(261.63 to 1.0, 392.0 to 0.62, 523.25 to 0.45, 659.26 to 0.22, 783.99 to 0.12)
        for ((index, entry) in voices.withIndex()) {
            val (freq, amp) = entry
            for (detuneCents in doubleArrayOf(-4.0, 4.0)) {
                glide(
                    buf, freq * cents(detuneCents), freq * cents(detuneCents) * 1.06, glideSeconds = seconds,
                    amp = amp * 0.5, attack = 0.28, release = 0.45,
                    tremoloHz = if (index >= 2) 5.5 else 0.0, tremoloDepth = 0.2
                )
            }
        }
        lowpass(buf, 3_800.0)
        return finish(buf, peak = 0.34f, fadeSeconds = 0.12)
    }

    /** Gentle exhale when the finger leaves the orb. */
    fun concentrationRelease(): FloatArray {
        val buf = buffer(0.42)
        glide(buf, 392.0, 329.63, glideSeconds = 0.3, amp = 1.0, attack = 0.015, release = 0.3)
        glide(buf, 784.0, 659.26, glideSeconds = 0.3, amp = 0.25, attack = 0.015, release = 0.25)
        return finish(buf, peak = 0.16f, fadeSeconds = 0.08)
    }

    /** Resonant singing-bowl fifth (C + G) blooming when every mind is synchronized. */
    fun syncBloom(): FloatArray {
        val buf = buffer(4.0)
        singingBowl(buf, 261.63, amp = 1.0)
        singingBowl(buf, 392.0, amp = 0.7)
        partial(buf, 0, 130.81, amp = 0.35, tau = 2.2, attack = 0.25)
        partial(buf, 0, 261.63 * 2.0, amp = 0.12, tau = 1.6, attack = 0.18)
        return finish(buf, peak = 0.6f, fadeSeconds = 0.35)
    }

    /** Crisp ascending airy ping when a throwing star is proposed. */
    fun shurikenProposed(): FloatArray {
        val buf = buffer(0.7)
        sweepTone(buf, 880.0, 1_318.51, sweepSeconds = 0.11, amp = 1.0, tau = 0.28, attack = 0.004)
        sweepTone(buf, 1_760.0, 2_637.02, sweepSeconds = 0.11, amp = 0.22, tau = 0.14, attack = 0.004)
        noiseBand(buf, 0, 0.32, centerStartHz = 5_200.0, centerEndHz = 6_400.0, q = 1.2, amp = 0.14, attack = 0.03)
        return finish(buf, peak = 0.45f, fadeSeconds = 0.08)
    }

    /** Fast metallic whoosh + dual sparkling chime as the throwing star slices the lowest cards. */
    fun shurikenExecuted(): FloatArray {
        val buf = buffer(1.05)
        whoosh(buf, seconds = 0.55)
        partial(buf, at(0.15), 2_300.0, amp = 0.16, tau = 0.08, attack = 0.002)
        partial(buf, at(0.15), 3_450.0, amp = 0.1, tau = 0.06, attack = 0.002)
        bell(buf, at(0.2), 1_567.98, amp = 0.55, tau = 0.35, brightness = 0.6)
        bell(buf, at(0.32), 2_093.0, amp = 0.5, tau = 0.32, brightness = 0.6)
        return finish(buf, peak = 0.6f, fadeSeconds = 0.1)
    }

    /** Gentle descending muted pluck when the vote is declined. */
    fun shurikenCancelled(): FloatArray {
        val buf = buffer(0.62)
        pluck(buf, 0, 523.25, amp = 1.0, tau = 0.16)
        pluck(buf, at(0.12), 392.0, amp = 0.9, tau = 0.2)
        lowpass(buf, 1_800.0)
        return finish(buf, peak = 0.32f, fadeSeconds = 0.08)
    }

    /** Deep sub-thump (90 Hz -> 45 Hz) + dissonant crystalline glass fracture. */
    fun mistake(): FloatArray {
        val buf = buffer(1.5)
        thump(buf, 0, startHz = 90.0, endHz = 45.0, dropSeconds = 0.35, tau = 0.32, amp = 1.0, drive = 1.6)
        // Second harmonic so small phone speakers still convey the impact.
        thump(buf, 0, startHz = 180.0, endHz = 90.0, dropSeconds = 0.35, tau = 0.2, amp = 0.35)
        val rng = XorShift(0x6D15_7A4E)
        val cluster = doubleArrayOf(2_489.0, 2_637.0, 2_793.8, 3_322.4, 3_951.1, 4_698.6)
        for (freq in cluster) {
            val detune = 1.0 + (rng.nextDouble() - 0.5) * 0.012
            partial(
                buf, at(0.012 + rng.nextDouble() * 0.03), freq * detune,
                amp = 0.08 + rng.nextDouble() * 0.08, tau = 0.25 + rng.nextDouble() * 0.35, attack = 0.0015
            )
        }
        repeat(9) { i ->
            val start = rng.nextDouble() * 0.26
            crackle(
                buf, at(start), seconds = 0.002 + rng.nextDouble() * 0.004,
                amp = (0.35 - i * 0.025) * (1.0 - start), seed = 1_000 + i
            )
        }
        return finish(buf, peak = 0.75f, fadeSeconds = 0.12)
    }

    /** Lush ascending arpeggiated Cmaj9 for a cleared level. */
    fun levelCleared(): FloatArray {
        val buf = buffer(2.7)
        pad(buf, doubleArrayOf(130.81, 196.0), amp = 0.22, attack = 0.3, release = 1.0)
        val notes = doubleArrayOf(261.63, 329.63, 392.0, 493.88, 587.33)
        notes.forEachIndexed { i, f -> bell(buf, at(i * 0.095), f, amp = 0.75, tau = 1.25) }
        return finish(buf, peak = 0.6f, fadeSeconds = 0.25)
    }

    /** Grand cosmic major-9th cascade for victory. */
    fun victory(): FloatArray {
        val buf = buffer(3.8)
        pad(buf, doubleArrayOf(130.81, 196.0, 329.63), amp = 0.24, attack = 0.45, release = 1.4)
        val notes = doubleArrayOf(261.63, 329.63, 392.0, 493.88, 587.33, 783.99, 1_046.5, 1_318.51)
        notes.forEachIndexed { i, f -> bell(buf, at(i * 0.085), f, amp = 0.72, tau = 1.5) }
        // Final shimmering chord.
        doubleArrayOf(523.25, 659.26, 987.77, 1_174.66).forEach { f -> bell(buf, at(0.82), f, amp = 0.35, tau = 1.8, brightness = 0.7) }
        return finish(buf, peak = 0.66f, fadeSeconds = 0.35)
    }

    /** Slow melancholy descending A-minor swell. */
    fun defeat(): FloatArray {
        val buf = buffer(3.4)
        val notes = doubleArrayOf(329.63, 261.63, 220.0)
        notes.forEachIndexed { i, f ->
            padNote(buf, at(i * 0.55), f, seconds = 1.7, amp = 0.55, attack = 0.35, release = 0.9)
        }
        padNote(buf, 0, 110.0, seconds = 3.3, amp = 0.32, attack = 1.1, release = 1.8)
        lowpass(buf, 1_400.0)
        return finish(buf, peak = 0.5f, fadeSeconds = 0.3)
    }

    /** Low muted "lub-dub" double pulse; [intensity] 0..1 adds a little weight as tension peaks. */
    fun heartbeat(intensity: Float): FloatArray {
        val i = intensity.coerceIn(0f, 1f).toDouble()
        val buf = buffer(0.46)
        thump(buf, 0, startHz = 62.0, endHz = 44.0, dropSeconds = 0.08, tau = 0.06, amp = 1.0)
        thump(buf, 0, startHz = 124.0, endHz = 88.0, dropSeconds = 0.08, tau = 0.045, amp = 0.4)
        thump(buf, at(0.17), startHz = 58.0, endHz = 42.0, dropSeconds = 0.08, tau = 0.055, amp = 0.7)
        thump(buf, at(0.17), startHz = 116.0, endHz = 84.0, dropSeconds = 0.08, tau = 0.04, amp = 0.28)
        lowpass(buf, 320.0)
        return finish(buf, peak = (0.2 + 0.18 * i).toFloat(), fadeSeconds = 0.06)
    }

    /** Blind Mode reveal: soft chime in order, a small fracture when out of order. */
    fun blindReveal(value: Int, outOfOrder: Boolean): FloatArray {
        if (outOfOrder) {
            val buf = buffer(0.8)
            thump(buf, 0, startHz = 85.0, endHz = 50.0, dropSeconds = 0.2, tau = 0.18, amp = 0.8, drive = 1.4)
            partial(buf, at(0.01), 2_637.0, amp = 0.12, tau = 0.25, attack = 0.002)
            partial(buf, at(0.012), 2_793.8, amp = 0.1, tau = 0.22, attack = 0.002)
            crackle(buf, at(0.02), seconds = 0.004, amp = 0.25, seed = 77)
            return finish(buf, peak = 0.5f, fadeSeconds = 0.08)
        }
        val f0 = frequencyForCard(value)
        val buf = buffer(0.85)
        bell(buf, 0, f0, amp = 0.8, tau = 0.45, brightness = 0.6)
        return finish(buf, peak = 0.4f, fadeSeconds = 0.08)
    }

    /** Two-note welcome ping when a mind joins the lobby. */
    fun playerJoined(): FloatArray {
        val buf = buffer(0.85)
        bell(buf, 0, 392.0, amp = 0.8, tau = 0.45, brightness = 0.6)
        bell(buf, at(0.09), 587.33, amp = 0.8, tau = 0.5, brightness = 0.6)
        return finish(buf, peak = 0.3f, fadeSeconds = 0.08)
    }

    /** Whisper-quiet glass tick that accompanies the haptic click on primary buttons. */
    fun buttonTick(): FloatArray {
        val buf = buffer(0.03)
        partial(buf, 0, 1_760.0, amp = 1.0, tau = 0.006, attack = 0.0008)
        partial(buf, 0, 3_520.0, amp = 0.2, tau = 0.003, attack = 0.0006)
        return finish(buf, peak = 0.1f, fadeSeconds = 0.006)
    }

    // ---------------------------------------------------------------------------------------------
    // Building blocks
    // ---------------------------------------------------------------------------------------------

    private fun buffer(seconds: Double): FloatArray = FloatArray(max(1, (seconds * sr).roundToInt()))

    private fun at(seconds: Double): Int = (seconds * sr).roundToInt()

    private fun cents(c: Double): Double = 2.0.pow(c / 1200.0)

    /** Raised-cosine 0 -> 1 ramp over [length] samples. */
    private fun ramp(i: Int, length: Int): Double =
        if (length <= 0 || i >= length) 1.0 else 0.5 - 0.5 * cos(PI * i / length)

    /**
     * Exponentially decaying sine partial using a rotating phasor (no per-sample trig).
     * Starts at phase 0 so the waveform begins exactly at zero.
     */
    private fun partial(
        buf: FloatArray,
        start: Int,
        freq: Double,
        amp: Double,
        tau: Double,
        attack: Double = 0.005
    ) {
        if (freq <= 0.0 || freq >= sr * 0.45 || start >= buf.size) return
        val w = 2.0 * PI * freq / sr
        val cw = cos(w)
        val sw = sin(w)
        var re = 1.0
        var im = 0.0
        val decay = exp(-1.0 / (tau * sr))
        var env = amp
        val attackSamples = (attack * sr).roundToInt()
        val end = buf.size
        var i = 0
        var idx = start
        while (idx < end) {
            buf[idx] += (env * ramp(i, attackSamples) * im).toFloat()
            val nRe = re * cw - im * sw
            im = re * sw + im * cw
            re = nRe
            env *= decay
            if (env < 1e-5 && i > attackSamples) break
            i++
            idx++
        }
    }

    /** Glass / Rhodes bell: harmonic body + inharmonic glassy overtones + slow chorus beating. */
    private fun bell(
        buf: FloatArray,
        start: Int,
        f0: Double,
        amp: Double,
        tau: Double,
        brightness: Double = 1.0
    ) {
        partial(buf, start, f0, amp, tau, attack = 0.005)
        partial(buf, start, f0 * 1.0021, amp * 0.35, tau * 0.9, attack = 0.006)
        partial(buf, start, f0 * 2.0, amp * 0.38 * brightness, tau * 0.55, attack = 0.004)
        partial(buf, start, f0 * 3.0, amp * 0.12 * brightness, tau * 0.35, attack = 0.003)
        partial(buf, start, f0 * 4.16, amp * 0.1 * brightness, tau * 0.22, attack = 0.003)
        partial(buf, start, f0 * 5.43, amp * 0.05 * brightness, tau * 0.15, attack = 0.003)
        partial(buf, start, f0 * 7.2, amp * 0.025 * brightness, tau * 0.08, attack = 0.002)
    }

    /** Singing bowl: inharmonic modes, each a slightly detuned pair for the characteristic beating. */
    private fun singingBowl(buf: FloatArray, f0: Double, amp: Double) {
        val ratios = doubleArrayOf(1.0, 2.76, 5.4, 8.93)
        val amps = doubleArrayOf(1.0, 0.45, 0.22, 0.1)
        val taus = doubleArrayOf(3.2, 2.0, 1.2, 0.7)
        val attacks = doubleArrayOf(0.16, 0.11, 0.08, 0.05)
        for (k in ratios.indices) {
            val f = f0 * ratios[k]
            partial(buf, 0, f - 0.6, amp * amps[k] * 0.5, taus[k], attacks[k])
            partial(buf, 0, f + 0.6, amp * amps[k] * 0.5, taus[k], attacks[k])
        }
    }

    /** Sustained tone gliding exponentially [fromHz] -> [toHz], with smooth attack/release and optional tremolo. */
    private fun glide(
        buf: FloatArray,
        fromHz: Double,
        toHz: Double,
        glideSeconds: Double,
        amp: Double,
        attack: Double,
        release: Double,
        tremoloHz: Double = 0.0,
        tremoloDepth: Double = 0.0
    ) {
        val n = buf.size
        val attackSamples = (attack * sr).roundToInt()
        val releaseSamples = (release * sr).roundToInt().coerceAtMost(n)
        val glideSamples = max(1, (glideSeconds * sr).roundToInt())
        val ratio = ln(toHz / fromHz)
        var phase = 0.0
        for (i in 0 until n) {
            val progress = min(1.0, i.toDouble() / glideSamples)
            val f = fromHz * exp(ratio * progress)
            val env = ramp(i, attackSamples) * ramp(n - 1 - i, releaseSamples)
            val trem = if (tremoloHz > 0.0) 1.0 - tremoloDepth * (0.5 - 0.5 * cos(2.0 * PI * tremoloHz * i / sr)) else 1.0
            buf[i] += (amp * env * trem * sin(phase)).toFloat()
            phase += 2.0 * PI * f / sr
            if (phase > 2.0 * PI) phase -= 2.0 * PI
        }
    }

    /** Short percussive tone with an exponential pitch sweep (pings). */
    private fun sweepTone(
        buf: FloatArray,
        fromHz: Double,
        toHz: Double,
        sweepSeconds: Double,
        amp: Double,
        tau: Double,
        attack: Double
    ) {
        val attackSamples = (attack * sr).roundToInt()
        val sweepSamples = max(1, (sweepSeconds * sr).roundToInt())
        val ratio = ln(toHz / fromHz)
        val decay = exp(-1.0 / (tau * sr))
        var env = amp
        var phase = 0.0
        for (i in buf.indices) {
            val f = fromHz * exp(ratio * min(1.0, i.toDouble() / sweepSamples))
            buf[i] += (env * ramp(i, attackSamples) * sin(phase)).toFloat()
            phase += 2.0 * PI * f / sr
            env *= decay
            if (env < 1e-5) break
        }
    }

    /** Sub-bass impact with pitch drop; [drive] > 1 adds gentle tanh saturation. */
    private fun thump(
        buf: FloatArray,
        start: Int,
        startHz: Double,
        endHz: Double,
        dropSeconds: Double,
        tau: Double,
        amp: Double,
        drive: Double = 1.0
    ) {
        val dropSamples = max(1, (dropSeconds * sr).roundToInt())
        val attackSamples = (0.004 * sr).roundToInt()
        val ratio = ln(endHz / startHz)
        val decay = exp(-1.0 / (tau * sr))
        val norm = if (drive > 1.0) 1.0 / tanh(drive) else 1.0
        var env = amp
        var phase = 0.0
        var i = 0
        var idx = start
        while (idx < buf.size) {
            val f = startHz * exp(ratio * min(1.0, i.toDouble() / dropSamples))
            val s = sin(phase)
            val shaped = if (drive > 1.0) tanh(drive * s) * norm else s
            buf[idx] += (env * ramp(i, attackSamples) * shaped).toFloat()
            phase += 2.0 * PI * f / sr
            env *= decay
            if (env < 1e-5) break
            i++
            idx++
        }
    }

    /** Muted string pluck: fundamental + quickly fading second harmonic. */
    private fun pluck(buf: FloatArray, start: Int, freq: Double, amp: Double, tau: Double) {
        partial(buf, start, freq, amp, tau, attack = 0.003)
        partial(buf, start, freq * 2.0, amp * 0.25, tau * 0.5, attack = 0.002)
        partial(buf, start, freq * 3.0, amp * 0.08, tau * 0.3, attack = 0.002)
    }

    /** Soft sustained chord bed. */
    private fun pad(buf: FloatArray, freqs: DoubleArray, amp: Double, attack: Double, release: Double) {
        for (f in freqs) padNote(buf, 0, f, buf.size / sr, amp, attack, release)
    }

    private fun padNote(
        buf: FloatArray,
        start: Int,
        freq: Double,
        seconds: Double,
        amp: Double,
        attack: Double,
        release: Double
    ) {
        val n = min((seconds * sr).roundToInt(), buf.size - start)
        if (n <= 0) return
        val attackSamples = (attack * sr).roundToInt()
        val releaseSamples = (release * sr).roundToInt().coerceAtMost(n)
        val w = 2.0 * PI * freq / sr
        for (i in 0 until n) {
            val env = ramp(i, attackSamples) * ramp(n - 1 - i, releaseSamples)
            val p = w * i
            val s = sin(p) + 0.25 * sin(2.0 * p) + 0.08 * sin(3.0 * p)
            buf[start + i] += (amp * env * s).toFloat()
        }
    }

    /** Short band-limited noise transient giving the bell its mallet articulation. */
    private fun malletNoise(buf: FloatArray, start: Int, centerHz: Double, amp: Double, seconds: Double) {
        val n = min((seconds * sr).roundToInt(), buf.size - start)
        val filter = Svf()
        val rng = XorShift(0x1234_5678)
        for (i in 0 until n) {
            val env = ramp(i, (0.0015 * sr).roundToInt()) * ramp(n - 1 - i, n / 2)
            val bp = filter.process(rng.nextSigned(), centerHz, q = 2.0, sr = sr).band
            buf[start + i] += (amp * env * bp).toFloat()
        }
    }

    /** Breathy filtered noise with a moving band center. */
    private fun noiseBand(
        buf: FloatArray,
        start: Int,
        seconds: Double,
        centerStartHz: Double,
        centerEndHz: Double,
        q: Double,
        amp: Double,
        attack: Double
    ) {
        val n = min((seconds * sr).roundToInt(), buf.size - start)
        val filter = Svf()
        val rng = XorShift(0x0BAD_5EED)
        val attackSamples = (attack * sr).roundToInt()
        for (i in 0 until n) {
            val t = i.toDouble() / n
            val fc = centerStartHz + (centerEndHz - centerStartHz) * t
            val env = ramp(i, attackSamples) * ramp(n - 1 - i, n - attackSamples)
            val bp = filter.process(rng.nextSigned(), fc, q, sr).band
            buf[start + i] += (amp * env * bp).toFloat()
        }
    }

    /** Metallic band-pass noise sweep (500 Hz -> 5 kHz -> 1.4 kHz). */
    private fun whoosh(buf: FloatArray, seconds: Double) {
        val n = min((seconds * sr).roundToInt(), buf.size)
        val filter = Svf()
        val rng = XorShift(0x5EED_CAFE)
        val upSamples = (0.22 * sr).roundToInt()
        for (i in 0 until n) {
            val fc = if (i < upSamples) {
                500.0 * (5_000.0 / 500.0).pow(i.toDouble() / upSamples)
            } else {
                val t = (i - upSamples).toDouble() / max(1, n - upSamples)
                5_000.0 * (1_400.0 / 5_000.0).pow(t)
            }
            val window = sin(PI * i / n)
            val env = window * window
            val out = filter.process(rng.nextSigned(), fc, q = 2.5, sr = sr).band
            buf[i] += (0.9 * env * out).toFloat()
        }
    }

    /** Micro burst of high-passed noise: a single glass crack. */
    private fun crackle(buf: FloatArray, start: Int, seconds: Double, amp: Double, seed: Int) {
        val n = min((seconds * sr).roundToInt(), buf.size - start)
        if (n <= 0) return
        val filter = Svf()
        val rng = XorShift(seed)
        for (i in 0 until n) {
            val env = sin(PI * i / n)
            val hp = filter.process(rng.nextSigned(), 3_000.0, q = 0.8, sr = sr).high
            buf[start + i] += (amp * env * hp).toFloat()
        }
    }

    /** One-pole low-pass smoothing over the whole buffer. */
    private fun lowpass(buf: FloatArray, cutoffHz: Double) {
        val a = 1.0 - exp(-2.0 * PI * cutoffHz / sr)
        var y = 0.0
        for (i in buf.indices) {
            y += a * (buf[i] - y)
            buf[i] = y.toFloat()
        }
    }

    /** Time-varying one-pole low-pass that opens up during the attack (soft, non-clicky strike). */
    private fun softAttackFilter(buf: FloatArray, startHz: Double, endHz: Double, sweepSeconds: Double) {
        val sweep = max(1, (sweepSeconds * sr).roundToInt())
        var y = 0.0
        for (i in buf.indices) {
            if (i >= sweep) {
                // Fully open: keep the tail untouched apart from continuity with the filtered head.
                val a = 1.0 - exp(-2.0 * PI * endHz / sr)
                y += a * (buf[i] - y)
                buf[i] = y.toFloat()
                continue
            }
            val fc = startHz * (endHz / startHz).pow(i.toDouble() / sweep)
            val a = 1.0 - exp(-2.0 * PI * fc / sr)
            y += a * (buf[i] - y)
            buf[i] = y.toFloat()
        }
    }

    /** Fade edges, remove DC, and normalize to [peak] — guarantees click-free, clip-free playback. */
    private fun finish(buf: FloatArray, peak: Float, fadeSeconds: Double): FloatArray {
        removeDc(buf)
        val fadeIn = min(buf.size / 4, (0.0015 * sr).roundToInt())
        for (i in 0 until fadeIn) buf[i] = (buf[i] * ramp(i, fadeIn)).toFloat()
        val fadeOut = min(buf.size / 2, (fadeSeconds * sr).roundToInt())
        for (i in 0 until fadeOut) {
            val idx = buf.size - 1 - i
            buf[idx] = (buf[idx] * ramp(i, fadeOut)).toFloat()
        }
        var maxAbs = 0f
        for (s in buf) maxAbs = max(maxAbs, abs(s))
        if (maxAbs > 1e-6f) {
            val gain = peak / maxAbs
            for (i in buf.indices) buf[i] *= gain
        }
        return buf
    }

    private fun removeDc(buf: FloatArray) {
        // Gentle DC blocker (~10 Hz) keeps sub thumps centered without touching audible bass.
        val r = exp(-2.0 * PI * 10.0 / sr)
        var x1 = 0.0
        var y1 = 0.0
        for (i in buf.indices) {
            val x = buf[i].toDouble()
            val y = x - x1 + r * y1
            x1 = x
            y1 = y
            buf[i] = y.toFloat()
        }
    }

    /** Topology-preserving (Simper) state-variable filter: stable under fast cutoff modulation. */
    private class Svf {
        private var ic1 = 0.0
        private var ic2 = 0.0
        var low = 0.0
            private set
        var band = 0.0
            private set
        var high = 0.0
            private set

        fun process(x: Double, cutoffHz: Double, q: Double, sr: Double): Svf {
            val fc = cutoffHz.coerceIn(20.0, sr * 0.45)
            val g = tan(PI * fc / sr)
            val k = 1.0 / q
            val a1 = 1.0 / (1.0 + g * (g + k))
            val a2 = g * a1
            val a3 = g * a2
            val v3 = x - ic2
            val v1 = a1 * ic1 + a2 * v3
            val v2 = ic2 + a2 * ic1 + a3 * v3
            ic1 = 2.0 * v1 - ic1
            ic2 = 2.0 * v2 - ic2
            low = v2
            band = v1
            high = x - k * v1 - v2
            return this
        }
    }

    /** Tiny deterministic PRNG so every sound renders identically each time. */
    private class XorShift(seed: Int) {
        private var state = if (seed == 0) 0x2545_F491 else seed

        fun nextInt(): Int {
            var x = state
            x = x xor (x shl 13)
            x = x xor (x ushr 17)
            x = x xor (x shl 5)
            state = x
            return x
        }

        fun nextDouble(): Double = (nextInt().toLong() and 0xFFFF_FFFFL).toDouble() / 4_294_967_296.0

        fun nextSigned(): Double = nextDouble() * 2.0 - 1.0
    }

    companion object {
        const val DEFAULT_SAMPLE_RATE: Int = 44_100

        /** C-Lydian notes (MIDI) from G3 to C6: card 1 = 196 Hz, card 100 = 1046.5 Hz. */
        private val LYDIAN_MIDI = intArrayOf(55, 57, 59, 60, 62, 64, 66, 67, 69, 71, 72, 74, 76, 78, 79, 81, 83, 84)

        fun frequencyForCard(value: Int): Double {
            val v = value.coerceIn(1, 100)
            val index = ((v - 1) * (LYDIAN_MIDI.size - 1) / 99.0).roundToInt()
            val midi = LYDIAN_MIDI[index]
            return 440.0 * 2.0.pow((midi - 69) / 12.0)
        }
    }
}
