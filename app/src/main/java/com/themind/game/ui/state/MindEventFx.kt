package com.themind.game.ui.state

import androidx.compose.ui.graphics.Color
import com.themind.game.core.contract.MindPalette
import com.themind.game.core.contract.ParticleBurstType
import com.themind.game.core.model.GameEvent
import com.themind.game.core.model.LevelReward

/** The visual cue a single [GameEvent] produces on the table (particles, shader pulse, flashes, toast). */
data class EventFx(
    val burst: ParticleBurstType = ParticleBurstType.NONE,
    val accent: Color = MindPalette.AstralCyan,
    val pulseShader: Boolean = false,
    val mistakeFlash: Boolean = false,
    val shurikenSlash: Boolean = false,
    val toast: String? = null
)

object MindEventFx {
    const val MISTAKE_FLASH_MS: Long = 900L
    const val SHURIKEN_SLASH_MS: Long = 750L

    fun from(event: GameEvent): EventFx = when (event) {
        is GameEvent.ConcentrationSynced -> EventFx(
            burst = ParticleBurstType.SYNC_RIPPLE,
            accent = MindPalette.AstralCyan,
            pulseShader = true
        )
        is GameEvent.CardPlayed -> EventFx(
            burst = ParticleBurstType.CARD_PLAY,
            accent = if (event.wasFaceDown) MindPalette.MistSilver else cardAccent(event.value),
            pulseShader = true
        )
        is GameEvent.ShurikenExecuted -> EventFx(
            burst = ParticleBurstType.SHURIKEN_SLASH,
            accent = MindPalette.AstralCyan,
            shurikenSlash = true,
            toast = "Throwing star! Everyone discards their lowest card"
        )
        is GameEvent.MistakeTriggered -> EventFx(
            burst = ParticleBurstType.MISTAKE_SHATTER,
            accent = MindPalette.CrimsonFracture,
            mistakeFlash = true
        )
        is GameEvent.LevelCleared -> EventFx(
            burst = ParticleBurstType.LEVEL_REWARD,
            accent = when (event.reward) {
                LevelReward.LIFE -> MindPalette.NeonRose
                LevelReward.SHURIKEN -> MindPalette.AstralCyan
                LevelReward.QUESTION, LevelReward.NONE -> MindPalette.SolarGold
            },
            pulseShader = true
        )
        is GameEvent.VictoryAchieved -> EventFx(
            burst = ParticleBurstType.VICTORY_SUPERNOVA,
            accent = MindPalette.SolarGold,
            pulseShader = true
        )
        is GameEvent.BlindCardRevealed -> if (event.entry.isOutOfOrder) {
            EventFx(
                burst = ParticleBurstType.MISTAKE_SHATTER,
                accent = MindPalette.CrimsonFracture,
                mistakeFlash = true
            )
        } else {
            EventFx(burst = ParticleBurstType.CARD_PLAY, accent = cardAccent(event.entry.value))
        }
        is GameEvent.ShurikenProposed -> EventFx(toast = "${event.byPlayerName} proposes a throwing star")
        is GameEvent.ShurikenCancelled -> EventFx(toast = "${event.byPlayerName} declined the throwing star")
        is GameEvent.QuestionAsked -> EventFx(
            accent = MindPalette.SolarGold,
            pulseShader = true,
            toast = "${event.byPlayerName} used a question card · talk freely"
        )
        is GameEvent.PlayerJoined -> EventFx(toast = "${event.playerName} joined the table")
        is GameEvent.InfoToast -> EventFx(toast = event.message)
        is GameEvent.GameDefeated -> EventFx(accent = MindPalette.CrimsonFracture)
    }

    /** Low cards glow cyan, mid cards violet-magenta, high cards solar gold. */
    fun cardAccent(value: Int): Color = when {
        value <= 33 -> MindPalette.AstralCyan
        value <= 66 -> MindPalette.EtherealPurple
        else -> MindPalette.SolarGold
    }
}
