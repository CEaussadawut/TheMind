package com.themind.game.core.contract

import com.themind.game.core.model.GameEvent
import kotlinx.coroutines.flow.StateFlow

/**
 * FROZEN CONTRACT — Owned by Orchestrator.
 * Implemented by Claude #4 in com.themind.game.audio.MindAudioHapticsEngine.
 * Consumed by Claude #3 (GameViewModel & UI interactions).
 */
interface AudioHapticsContract {
    val isMuted: StateFlow<Boolean>

    fun setMuted(muted: Boolean)

    /** Triggers synchronized procedural audio + tactile haptics for any game event. */
    fun onEvent(event: GameEvent)

    /** Soft crystalline tick when dragging/hovering a card in hand (pitched subtly to 1..100). */
    fun onCardHover(cardValue: Int)

    /** Warm harmonic swell + gentle pulse when holding finger on the Concentration Orb. */
    fun onConcentrationTouch(active: Boolean)

    /** Modulates subtle ambient silence tension drone / soft heartbeat (0f = calm, 1f = peak tension). */
    fun onSilenceTension(normalizedTension: Float)

    /** Crisp tactile click for primary UI buttons. */
    fun onButtonTap()

    /** Releases native AudioTrack / Vibrator resources. */
    fun release()
}
