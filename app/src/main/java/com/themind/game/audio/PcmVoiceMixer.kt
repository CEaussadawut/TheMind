package com.themind.game.audio

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.os.Process
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sign
import kotlin.math.tanh

/**
 * Low-latency polyphonic voice pool on a single streaming 44.1 kHz mono 16-bit [AudioTrack].
 *
 * Pre-rendered voices are summed block-by-block on a dedicated URGENT_AUDIO thread, passed through
 * a soft-knee limiter and written to the track. Compared to one MODE_STATIC track per sound this
 * gives unlimited overlap (rapid card plays, chord blooms) with no per-sound allocation of native
 * tracks and no start/stop clicks. Voice steals and mute use a short fade, never a hard cut.
 * The track pauses itself after a few idle seconds so the audio HAL can sleep.
 */
internal class PcmVoiceMixer(private val sampleRate: Int) {

    private class Voice(val samples: FloatArray, val gain: Float) {
        var position = 0
        var fadeRemaining = -1
        var fadeLength = FADE_FRAMES

        fun startFade(frames: Int) {
            if (fadeRemaining >= 0) return
            fadeLength = frames
            fadeRemaining = frames
        }
        val finished: Boolean
            get() = position >= samples.size || fadeRemaining == 0
    }

    private val pending = LinkedBlockingQueue<Voice>()

    @Volatile
    private var running = false

    @Volatile
    private var released = false

    @Volatile
    private var fadeAllRequested = false

    @Volatile
    private var thread: Thread? = null

    @Volatile
    var masterGain: Float = 0.9f

    fun play(samples: FloatArray, gain: Float = 1f) {
        if (samples.isEmpty() || gain <= 0f || released) return
        ensureRunning()
        pending.offer(Voice(samples, gain))
    }

    /** Smoothly fades every sounding voice (used when muting). */
    fun fadeOutAll() {
        pending.clear()
        fadeAllRequested = true
    }

    fun release() {
        released = true
        running = false
        pending.clear()
        val t = thread
        thread = null
        t?.interrupt()
        runCatching { t?.join(400L) }
    }

    @Synchronized
    private fun ensureRunning() {
        if (released || thread?.isAlive == true) return
        running = true
        thread = Thread(::renderLoop, "MindPcmMixer").apply {
            isDaemon = true
            priority = Thread.MAX_PRIORITY
            start()
        }
    }

    private fun createTrack(): AudioTrack? = runCatching {
        val minBuffer = AudioTrack.getMinBufferSize(
            sampleRate,
            AudioFormat.CHANNEL_OUT_MONO,
            AudioFormat.ENCODING_PCM_16BIT
        )
        val track = AudioTrack.Builder()
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_GAME)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                    .build()
            )
            .setAudioFormat(
                AudioFormat.Builder()
                    .setSampleRate(sampleRate)
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                    .build()
            )
            .setTransferMode(AudioTrack.MODE_STREAM)
            .setPerformanceMode(AudioTrack.PERFORMANCE_MODE_LOW_LATENCY)
            .setBufferSizeInBytes(max(minBuffer, BLOCK_FRAMES * 2 * 4))
            .build()
        if (track.state != AudioTrack.STATE_INITIALIZED) {
            track.release()
            null
        } else {
            track
        }
    }.getOrNull()

    private fun renderLoop() {
        runCatching { Process.setThreadPriority(Process.THREAD_PRIORITY_URGENT_AUDIO) }
        val track = createTrack()
        if (track == null) {
            running = false
            pending.clear()
            return
        }
        val active = ArrayList<Voice>(MAX_VOICES + 4)
        val mix = FloatArray(BLOCK_FRAMES)
        val out = ShortArray(BLOCK_FRAMES)
        var playing = false
        var idleFrames = 0
        try {
            while (running) {
                if (active.isEmpty() && !playing) {
                    // Sleep until a voice arrives.
                    val next = try {
                        pending.poll(250L, TimeUnit.MILLISECONDS)
                    } catch (_: InterruptedException) {
                        null
                    } ?: continue
                    active.add(next)
                }
                drainPending(active)
                if (fadeAllRequested) {
                    fadeAllRequested = false
                    active.forEach { it.startFade(FADE_FRAMES) }
                }

                if (active.isEmpty()) {
                    idleFrames += BLOCK_FRAMES
                    if (idleFrames >= sampleRate * IDLE_PAUSE_SECONDS) {
                        runCatching { track.pause() }
                        runCatching { track.flush() }
                        playing = false
                        idleFrames = 0
                        continue
                    }
                } else {
                    idleFrames = 0
                }

                if (!playing) {
                    runCatching { track.play() }
                    playing = true
                }

                mix.fill(0f)
                for (voice in active) mixVoice(voice, mix)
                active.removeAll { it.finished }

                val gain = masterGain
                for (i in 0 until BLOCK_FRAMES) out[i] = toPcm16(softLimit(mix[i] * gain))
                val written = track.write(out, 0, BLOCK_FRAMES)
                if (written < 0) break
            }
        } catch (_: Throwable) {
            // Audio device lost: fall through to release. A later play() restarts the loop.
        } finally {
            runCatching { track.pause() }
            runCatching { track.flush() }
            runCatching { track.release() }
            running = false
        }
    }

    private fun drainPending(active: MutableList<Voice>) {
        while (true) {
            val voice = pending.poll() ?: break
            if (active.count { it.fadeRemaining < 0 } >= MAX_VOICES) {
                // Steal the oldest still-sounding voice with a short fade instead of a hard cut.
                active.firstOrNull { it.fadeRemaining < 0 }?.startFade(STEAL_FADE_FRAMES)
            }
            active.add(voice)
        }
    }

    private fun mixVoice(voice: Voice, mix: FloatArray) {
        val samples = voice.samples
        val frames = min(BLOCK_FRAMES, samples.size - voice.position)
        var pos = voice.position
        for (i in 0 until frames) {
            var s = samples[pos] * voice.gain
            if (voice.fadeRemaining >= 0) {
                if (voice.fadeRemaining == 0) break
                s *= voice.fadeRemaining.toFloat() / voice.fadeLength
                voice.fadeRemaining--
            }
            mix[i] += s
            pos++
        }
        voice.position = pos
    }

    private fun softLimit(x: Float): Float {
        val a = abs(x)
        if (a <= KNEE) return x
        return sign(x) * (KNEE + (1f - KNEE) * tanh((a - KNEE) / (1f - KNEE)))
    }

    private fun toPcm16(x: Float): Short = (x * 32767f).toInt().coerceIn(-32768, 32767).toShort()

    private companion object {
        const val BLOCK_FRAMES = 256
        const val MAX_VOICES = 20
        const val FADE_FRAMES = 1_100
        const val STEAL_FADE_FRAMES = 440
        const val IDLE_PAUSE_SECONDS = 3
        const val KNEE = 0.82f
    }
}
