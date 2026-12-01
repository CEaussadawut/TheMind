package com.themind.game.audio

import android.content.Context
import com.themind.game.core.contract.AudioHapticsContract
import com.themind.game.core.model.GameEvent
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong
import kotlin.math.roundToInt

/**
 * Procedural spatial-feeling audio + tactile haptics for The Mind.
 *
 * Sounds are synthesized in Kotlin by [MindSynth] (44.1 kHz mono PCM, zero audio assets),
 * cached after first render on [Dispatchers.Default], and played through the low-latency
 * [PcmVoiceMixer]. Haptics come from [MindHaptics] (Android 16 envelopes / primitives with
 * graceful fallbacks). Mute silences both and is remembered across launches.
 */
class MindAudioHapticsEngine(
    private val context: Context
) : AudioHapticsContract {

    private val prefs by lazy {
        runCatching { context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE) }.getOrNull()
    }

    private val _isMuted = MutableStateFlow(prefs?.getBoolean(KEY_MUTED, false) ?: false)
    override val isMuted: StateFlow<Boolean> = _isMuted.asStateFlow()

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val synth = MindSynth(MindSynth.DEFAULT_SAMPLE_RATE)
    private val mixer = PcmVoiceMixer(MindSynth.DEFAULT_SAMPLE_RATE)
    private val haptics by lazy { MindHaptics(context.applicationContext ?: context) }
    private val cache = ConcurrentHashMap<String, FloatArray>()

    @Volatile
    private var released = false

    private val lastHoverSoundAt = AtomicLong(0L)
    private val lastHoverHapticAt = AtomicLong(0L)
    private val lastHeartbeatAt = AtomicLong(0L)
    private val lastTouchAt = AtomicLong(0L)
    private val lastTapAt = AtomicLong(0L)

    init {
        scope.launch { prewarm() }
    }

    override fun setMuted(muted: Boolean) {
        _isMuted.value = muted
        runCatching { prefs?.edit()?.putBoolean(KEY_MUTED, muted)?.apply() }
        if (muted) {
            mixer.fadeOutAll()
            haptics.cancel()
        }
    }

    override fun onEvent(event: GameEvent) {
        if (silenced()) return
        when (event) {
            is GameEvent.PlayerJoined -> {
                play("joined") { synth.playerJoined() }
                haptics.lightTick()
            }
            is GameEvent.ConcentrationSynced -> {
                play("sync") { synth.syncBloom() }
                haptics.syncBloom()
            }
            is GameEvent.CardPlayed -> {
                if (event.wasFaceDown) {
                    // Blind Mode: never let the pitch betray a hidden card.
                    play("facedown") { synth.faceDownChime() }
                    haptics.faceDownPlay()
                } else {
                    playCardChime(event.value)
                    haptics.cardPlay()
                }
            }
            is GameEvent.MistakeTriggered -> {
                play("mistake") { synth.mistake() }
                haptics.mistake()
            }
            is GameEvent.ShurikenProposed -> {
                play("shuriken-proposed") { synth.shurikenProposed() }
                haptics.shurikenProposed()
            }
            is GameEvent.ShurikenExecuted -> {
                play("shuriken-executed") { synth.shurikenExecuted() }
                haptics.shurikenSlash()
            }
            is GameEvent.QuestionAsked -> {
                play("question") { synth.shurikenProposed() }
                haptics.shurikenProposed()
            }
            is GameEvent.ShurikenCancelled -> {
                play("shuriken-cancelled") { synth.shurikenCancelled() }
                haptics.shurikenCancelled()
            }
            is GameEvent.LevelCleared -> {
                play("level") { synth.levelCleared() }
                haptics.levelClear()
            }
            is GameEvent.BlindCardRevealed -> {
                val entry = event.entry
                if (entry.isOutOfOrder) {
                    play("reveal-bad") { synth.blindReveal(entry.value, outOfOrder = true) }
                } else {
                    val key = "reveal-${MindSynth.frequencyForCard(entry.value).roundToInt()}"
                    play(key) { synth.blindReveal(entry.value, outOfOrder = false) }
                }
                haptics.blindReveal(entry.isOutOfOrder)
            }
            is GameEvent.VictoryAchieved -> {
                play("victory") { synth.victory() }
                haptics.victory()
            }
            is GameEvent.GameDefeated -> {
                play("defeat") { synth.defeat() }
                haptics.defeat()
            }
            is GameEvent.InfoToast -> Unit
        }
    }

    override fun onCardHover(cardValue: Int) {
        if (silenced()) return
        val value = cardValue.coerceIn(1, 100)
        if (throttle(lastHoverSoundAt, HOVER_SOUND_INTERVAL_MS)) {
            play("hover-$value") { synth.hoverTick(value) }
        }
        if (throttle(lastHoverHapticAt, HOVER_HAPTIC_INTERVAL_MS)) {
            haptics.hoverTick()
        }
    }

    override fun onConcentrationTouch(active: Boolean) {
        if (silenced()) return
        if (!throttle(lastTouchAt, TOUCH_INTERVAL_MS)) return
        if (active) {
            play("touch-on") { synth.concentrationShimmer() }
            haptics.concentrationHold()
        } else {
            play("touch-off") { synth.concentrationRelease() }
            haptics.concentrationRelease()
        }
    }

    override fun onSilenceTension(normalizedTension: Float) {
        if (silenced() || !normalizedTension.isFinite() || normalizedTension <= HEARTBEAT_THRESHOLD) return
        val k = ((normalizedTension - HEARTBEAT_THRESHOLD) / (1f - HEARTBEAT_THRESHOLD)).coerceIn(0f, 1f)
        val interval = (HEARTBEAT_SLOW_MS - (HEARTBEAT_SLOW_MS - HEARTBEAT_FAST_MS) * k).toLong()
        if (!throttle(lastHeartbeatAt, interval)) return
        val level = (k * HEARTBEAT_LEVELS).roundToInt()
        play("heartbeat-$level") { synth.heartbeat(level.toFloat() / HEARTBEAT_LEVELS) }
    }

    override fun onButtonTap() {
        if (silenced()) return
        if (!throttle(lastTapAt, TAP_INTERVAL_MS)) return
        haptics.buttonTap()
        play("tap") { synth.buttonTick() }
    }

    override fun release() {
        if (released) return
        released = true
        scope.cancel()
        mixer.release()
        haptics.cancel()
        cache.clear()
    }

    // ---------------------------------------------------------------------------------------------

    private fun silenced(): Boolean = released || _isMuted.value

    private fun playCardChime(value: Int) {
        // Chimes depend only on the quantized scale pitch, so cache by pitch (18 notes total).
        val key = "card-${MindSynth.frequencyForCard(value).roundToInt()}"
        play(key) { synth.cardChime(value) }
    }

    private fun play(key: String, render: () -> FloatArray) {
        val cached = cache[key]
        if (cached != null) {
            mixer.play(cached)
            return
        }
        scope.launch {
            val samples = runCatching { cache.getOrPut(key, render) }.getOrNull() ?: return@launch
            if (!silenced()) mixer.play(samples)
        }
    }

    /** Lock-free rate limiter: true (and records the time) when [intervalMs] has elapsed. */
    private fun throttle(last: AtomicLong, intervalMs: Long): Boolean {
        val now = System.nanoTime() / 1_000_000L
        while (true) {
            val previous = last.get()
            if (previous != 0L && now - previous < intervalMs) return false
            if (last.compareAndSet(previous, now)) return true
        }
    }

    private fun prewarm() {
        val renders: List<Pair<String, () -> FloatArray>> = listOf(
            "tap" to synth::buttonTick,
            "touch-on" to synth::concentrationShimmer,
            "touch-off" to synth::concentrationRelease,
            "sync" to synth::syncBloom,
            "facedown" to synth::faceDownChime,
            "mistake" to synth::mistake,
            "shuriken-proposed" to synth::shurikenProposed,
            "shuriken-executed" to synth::shurikenExecuted,
            "shuriken-cancelled" to synth::shurikenCancelled,
            "level" to synth::levelCleared,
            "joined" to synth::playerJoined
        )
        for ((key, render) in renders) {
            if (released) return
            runCatching { cache.getOrPut(key, render) }
        }
        // One representative card per scale step, low to high.
        for (value in (1..100 step 6) + 100) {
            if (released) return
            val key = "card-${MindSynth.frequencyForCard(value).roundToInt()}"
            runCatching { cache.getOrPut(key) { synth.cardChime(value) } }
        }
    }

    private companion object {
        const val PREFS_NAME = "the_mind_audio"
        const val KEY_MUTED = "muted"

        const val HOVER_SOUND_INTERVAL_MS = 45L
        const val HOVER_HAPTIC_INTERVAL_MS = 60L
        const val TOUCH_INTERVAL_MS = 90L
        const val TAP_INTERVAL_MS = 40L

        const val HEARTBEAT_THRESHOLD = 0.5f
        const val HEARTBEAT_SLOW_MS = 1_800f
        const val HEARTBEAT_FAST_MS = 900f
        const val HEARTBEAT_LEVELS = 4
    }
}
