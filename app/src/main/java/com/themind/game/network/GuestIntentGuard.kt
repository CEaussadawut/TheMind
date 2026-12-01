package com.themind.game.network

import com.themind.game.core.model.GameEvent
import com.themind.game.core.model.GamePhase
import com.themind.game.core.model.PlayerIntent

/**
 * Host-side security filter for intents arriving from LAN guests (native APK or web companion).
 *
 * Guarantees:
 * - A guest can only act as itself: every intent carrying a `playerId` / `requesterId` must match
 *   the id the server assigned to that socket (no impersonation).
 * - Host-only intents (`StartGame`, `RemovePlayer`, `SetBlindMode`) and raw `JoinPlayer` are refused.
 * - End-of-game flow intents are only honoured on the Victory / Defeat screens, so a guest
 *   cannot restart or abandon a level that is still in progress.
 * - Free-text names are sanitized before reaching the engine.
 */
object GuestIntentGuard {

    sealed class Verdict {
        data class Accept(val intent: PlayerIntent) : Verdict()
        data class Reject(val reason: String) : Verdict()
    }

    fun check(intent: PlayerIntent, assignedPlayerId: String, phase: GamePhase): Verdict {
        fun own(id: String, accepted: PlayerIntent = intent): Verdict =
            if (id == assignedPlayerId) Verdict.Accept(accepted)
            else Verdict.Reject("You can only act for your own seat")

        return when (intent) {
            is PlayerIntent.JoinPlayer -> Verdict.Reject("Seats are assigned by the host")
            is PlayerIntent.StartGame -> Verdict.Reject("Only the host can start the game")
            is PlayerIntent.RemovePlayer -> Verdict.Reject("Only the host can remove players")
            is PlayerIntent.SetBlindMode -> Verdict.Reject("Only the host can change Blind Mode")

            is PlayerIntent.SetTableTouch -> own(intent.playerId)
            is PlayerIntent.SetFocusTension -> {
                val tension = intent.tension.takeIf { it.isFinite() }?.coerceIn(0f, 1f) ?: 0f
                own(intent.playerId, intent.copy(tension = tension))
            }
            is PlayerIntent.PlayLowestCard -> own(intent.playerId)
            is PlayerIntent.ProposeShuriken -> own(intent.playerId)
            is PlayerIntent.VoteShuriken -> own(intent.playerId)
            is PlayerIntent.AskQuestion -> own(intent.playerId)
            is PlayerIntent.AcknowledgeOverlay -> own(intent.playerId)
            is PlayerIntent.UpdatePlayerName -> {
                val clean = PlayerNames.sanitize(intent.name, fallback = "")
                if (clean.isEmpty()) Verdict.Reject("Name cannot be empty")
                else own(intent.playerId, intent.copy(name = clean))
            }

            is PlayerIntent.ContinueIntoBlindMode ->
                if (phase == GamePhase.VICTORY) own(intent.requesterId)
                else Verdict.Reject("Blind Mode can only be entered after victory")
            is PlayerIntent.RestartGame ->
                if (phase == GamePhase.VICTORY || phase == GamePhase.DEFEAT) own(intent.requesterId)
                else Verdict.Reject("The game can only be restarted after it ends")
            is PlayerIntent.ReturnToLobby ->
                if (phase == GamePhase.VICTORY || phase == GamePhase.DEFEAT) own(intent.requesterId)
                else Verdict.Reject("Return to lobby is available after the game ends")
        }
    }
}

/** Display-name hygiene shared by the WebSocket join handshake and rename intents. */
object PlayerNames {
    const val MAX_LENGTH: Int = 20

    fun sanitize(raw: String?, fallback: String = "Guest"): String {
        val cleaned = raw.orEmpty()
            .filter { !it.isISOControl() && it != '﻿' && it != '<' && it != '>' }
            .replace(Regex("\\s+"), " ")
            .trim()
        if (cleaned.isEmpty()) return fallback
        if (cleaned.length <= MAX_LENGTH) return cleaned
        // Avoid splitting a surrogate pair (emoji) in half.
        var end = MAX_LENGTH
        if (Character.isHighSurrogate(cleaned[end - 1])) end--
        return cleaned.substring(0, end).trim()
    }
}

/** Outbound privacy filter applied to every event before it leaves the host. */
object WirePrivacy {
    /**
     * Blind Mode cards are face-down: only the player who played one may learn its value from the
     * live event stream; everyone else receives `value = 0` until the reveal.
     */
    fun eventFor(recipientId: String, event: GameEvent): GameEvent =
        if (event is GameEvent.CardPlayed && event.wasFaceDown && event.playerId != recipientId) {
            event.copy(value = 0)
        } else {
            event
        }
}
