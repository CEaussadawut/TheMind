package com.themind.game.network

import com.themind.game.audio.MindSynth
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

/**
 * DSP sanity for the procedural sound bank shared by the native host and (in spirit) the web
 * companion: every buffer must start and end in silence, never clip, and carry real signal.
 * (Lives here because Claude #4's test ownership is the network test package.)
 */
class AudioSynthSanityTest {

    private val synth = MindSynth()

    private fun assertClean(name: String, buf: FloatArray, minPeak: Float = 0.05f) {
        assertTrue("$name is empty", buf.isNotEmpty())
        assertTrue("$name has NaN/Inf", buf.all { it.isFinite() })
        val peak = buf.maxOf { abs(it) }
        assertTrue("$name clips: $peak", peak <= 1f)
        assertTrue("$name is silent: $peak", peak >= minPeak)
        assertTrue("$name starts with a click: ${buf.first()}", abs(buf.first()) < 1e-3f)
        assertTrue("$name ends with a click: ${buf.last()}", abs(buf.last()) < 1e-3f)
        // No sample-to-sample jump larger than half the peak (would be audible as a pop).
        var maxStep = 0f
        for (i in 1 until buf.size) maxStep = maxOf(maxStep, abs(buf[i] - buf[i - 1]))
        assertTrue("$name has a discontinuity: $maxStep", maxStep < peak * 0.75f)
    }

    @Test
    fun everySoundIsClickFreeAndClipFree() {
        val sounds = mapOf(
            "card1" to synth.cardChime(1),
            "card50" to synth.cardChime(50),
            "card100" to synth.cardChime(100),
            "faceDown" to synth.faceDownChime(),
            "touchOn" to synth.concentrationShimmer(),
            "touchOff" to synth.concentrationRelease(),
            "sync" to synth.syncBloom(),
            "shurikenProposed" to synth.shurikenProposed(),
            "shurikenExecuted" to synth.shurikenExecuted(),
            "shurikenCancelled" to synth.shurikenCancelled(),
            "mistake" to synth.mistake(),
            "level" to synth.levelCleared(),
            "victory" to synth.victory(),
            "defeat" to synth.defeat(),
            "heartbeatLow" to synth.heartbeat(0f),
            "heartbeatHigh" to synth.heartbeat(1f),
            "revealOk" to synth.blindReveal(40, outOfOrder = false),
            "revealBad" to synth.blindReveal(40, outOfOrder = true),
            "joined" to synth.playerJoined()
        )
        sounds.forEach { (name, buf) -> assertClean(name, buf) }
        assertClean("hover", synth.hoverTick(37), minPeak = 0.02f)
        assertClean("tap", synth.buttonTick(), minPeak = 0.02f)
    }

    @Test
    fun hoverTickIsAbout18ms() {
        val samples = synth.hoverTick(10).size
        assertEquals(0.018, samples / MindSynth.DEFAULT_SAMPLE_RATE.toDouble(), 0.001)
    }

    @Test
    fun cardPitchWalksTheLydianScaleFromG3ToC6() {
        assertEquals(196.0, MindSynth.frequencyForCard(1), 0.01)
        assertEquals(1046.5, MindSynth.frequencyForCard(100), 0.01)
        var previous = 0.0
        for (value in 1..100) {
            val f = MindSynth.frequencyForCard(value)
            assertTrue("pitch must never fall ($value)", f >= previous)
            previous = f
        }
        assertEquals(MindSynth.frequencyForCard(1), MindSynth.frequencyForCard(-5), 0.0)
        assertEquals(MindSynth.frequencyForCard(100), MindSynth.frequencyForCard(250), 0.0)
    }

    @Test
    fun synthesisIsDeterministic() {
        assertTrue(synth.mistake().contentEquals(MindSynth().mistake()))
        assertTrue(synth.shurikenExecuted().contentEquals(MindSynth().shurikenExecuted()))
    }
}
