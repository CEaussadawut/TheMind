package com.themind.game.audio

import android.content.Context
import com.themind.game.core.contract.AudioHapticsContract
import com.themind.game.core.model.GameEvent
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * BASELINE STUB — EXCLUSIVE TO CLAUDE #4 (LAN Multiplayer, Web Companion & Audio/Haptics).
 * Replace with rich procedural Web-Audio-grade Kotlin PCM synthesizer (AudioTrack) +
 * Android 16 tactile VibrationEffect haptics!
 */
class MindAudioHapticsEngine(
    private val context: Context
) : AudioHapticsContract {

    private val _isMuted = MutableStateFlow(false)
    override val isMuted: StateFlow<Boolean> = _isMuted.asStateFlow()

    override fun setMuted(muted: Boolean) {
        _isMuted.value = muted
    }

    override fun onEvent(event: GameEvent) = Unit
    override fun onCardHover(cardValue: Int) = Unit
    override fun onConcentrationTouch(active: Boolean) = Unit
    override fun onSilenceTension(normalizedTension: Float) = Unit
    override fun onButtonTap() = Unit
    override fun release() = Unit
}
