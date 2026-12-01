package com.themind.game.core.model

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * FROZEN CONTRACT — Owned by Orchestrator.
 * All 4 Claude modules depend on these exact immutable models & wire schemas.
 * Do NOT rename or remove fields/types in this file.
 */
object MindJson {
    val codec: Json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
        classDiscriminator = "type"
    }
}

/**
 * Official rules constants for Wolfgang Warsch's "The Mind" (NSV / Pandasaurus Games).
 */
object GameRules {
    const val MIN_CARD: Int = 1
    const val MAX_CARD: Int = 100
    const val MIN_PLAYERS: Int = 2
    const val MAX_PLAYERS: Int = 4
    const val STARTING_SHURIKENS: Int = 1
    const val STARTING_QUESTIONS: Int = 1
    const val MAX_LIVES: Int = 5
    const val MAX_SHURIKENS: Int = 3
    const val MAX_QUESTIONS: Int = 3
    const val CONCENTRATION_HOLD_MS: Long = 1400L

    /** Question cards need someone to answer, so they only exist with at least this many humans. */
    const val MIN_HUMANS_FOR_QUESTIONS: Int = 2

    fun maxLevelFor(playerCount: Int): Int = when (playerCount.coerceIn(MIN_PLAYERS, MAX_PLAYERS)) {
        2 -> 12
        3 -> 10
        else -> 8
    }

    fun startingLivesFor(playerCount: Int): Int = playerCount.coerceIn(MIN_PLAYERS, MAX_PLAYERS)

    fun rewardForLevel(level: Int): LevelReward = when (level) {
        2, 5, 8 -> LevelReward.SHURIKEN
        3, 6, 9 -> LevelReward.LIFE
        else -> LevelReward.NONE
    }

    /** With question cards in play, every level without a star or a life earns one. */
    fun rewardForLevel(level: Int, questionCards: Boolean): LevelReward =
        rewardForLevel(level).let { if (it == LevelReward.NONE && questionCards) LevelReward.QUESTION else it }
}

@Serializable
enum class GamePhase {
    LOBBY,
    CONCENTRATING,
    PLAYING,
    SHURIKEN_VOTE,
    /** A Question card is in use: play is paused while the players talk. */
    QUESTION,
    MISTAKE_REVEAL,
    LEVEL_COMPLETE,
    BLIND_REVEAL,
    VICTORY,
    DEFEAT
}

@Serializable
enum class LevelReward {
    NONE,
    LIFE,
    SHURIKEN,
    QUESTION
}

@Serializable
enum class VoteState {
    PENDING,
    AGREED,
    DECLINED
}

@Serializable
enum class AiPersonality(
    val displayName: String,
    val tagline: String,
    val accentHex: Long
) {
    ZEN("Zen", "Calm, measured internal clock", 0xFF2CE8F5),
    STEADY("Steady", "Consistent rhythm & reliable pace", 0xFF7C3AED),
    CAUTIOUS("Cautious", "Waits an extra breath before acting", 0xFF60A5FA),
    IMPULSIVE("Impulsive", "Trusts gut instinct early", 0xFFE9358A),
    ORACLE("Oracle", "Reads gaps with uncanny intuition", 0xFFFFB547),
    CHAOS("Chaos", "Unpredictable tempo swings", 0xFFFF5E7E)
}

@Serializable
data class PlayerPublicInfo(
    val id: String,
    val name: String,
    val isHost: Boolean = false,
    val isAi: Boolean = false,
    val aiPersonality: AiPersonality? = null,
    val isConnected: Boolean = true,
    val cardCount: Int = 0,
    val isTouchingTable: Boolean = false,
    val shurikenVote: VoteState = VoteState.PENDING,
    val focusTension: Float = 0f,
    val avatarColorHex: Long = 0xFF2CE8F5
)

@Serializable
data class PlayedCardRecord(
    val value: Int,
    val playedByPlayerId: String,
    val playedByName: String,
    val timestampMs: Long,
    val wasFaceDown: Boolean = false
)

@Serializable
data class RevealedCard(
    val value: Int,
    val ownerPlayerId: String,
    val ownerName: String
)

@Serializable
data class MistakeSummary(
    val playedCard: Int,
    val playedByPlayerId: String,
    val playedByName: String,
    val discardedLowerCards: List<RevealedCard>,
    val livesRemaining: Int
)

@Serializable
data class ShurikenSummary(
    val discardedLowestCards: List<RevealedCard>,
    val shurikensRemaining: Int
)

@Serializable
data class BlindRevealEntry(
    val value: Int,
    val playedByName: String,
    val isOutOfOrder: Boolean
)

@Serializable
data class BlindRevealSummary(
    val entries: List<BlindRevealEntry>,
    val revealedCount: Int,
    val mistakesFound: Int,
    val livesRemaining: Int
)

/**
 * Sanitized per-player state snapshot.
 * Anti-cheat invariant: ONLY contains `myHand` for `localPlayerId`; other players' cards are NEVER exposed.
 * Shared identically between native Compose UI and the LAN Web Companion client.
 */
@Serializable
data class PlayerGameView(
    val localPlayerId: String = "",
    val roomCode: String = "",
    val phase: GamePhase = GamePhase.LOBBY,
    val level: Int = 1,
    val maxLevel: Int = 12,
    val lives: Int = 2,
    val maxLives: Int = GameRules.MAX_LIVES,
    val shurikens: Int = GameRules.STARTING_SHURIKENS,
    val maxShurikens: Int = GameRules.MAX_SHURIKENS,
    val questions: Int = 0,
    val maxQuestions: Int = GameRules.MAX_QUESTIONS,
    val questionsEnabled: Boolean = false,
    val isBlindMode: Boolean = false,
    val myHand: List<Int> = emptyList(),
    val centerPile: List<PlayedCardRecord> = emptyList(),
    val players: List<PlayerPublicInfo> = emptyList(),
    val concentrationProgress: Float = 0f,
    val pendingReward: LevelReward = LevelReward.NONE,
    val lastMistake: MistakeSummary? = null,
    val lastShuriken: ShurikenSummary? = null,
    val blindReveal: BlindRevealSummary? = null,
    val shurikenProposedByName: String? = null,
    val questionAskedByName: String? = null,
    val elapsedLevelMs: Long = 0L,
    val silenceDurationMs: Long = 0L,
    val totalCardsInLevel: Int = 0,
    val cardsRemainingInLevel: Int = 0
) {
    val canStartGame: Boolean
        get() = phase == GamePhase.LOBBY && players.size in GameRules.MIN_PLAYERS..GameRules.MAX_PLAYERS

    val myLowestCard: Int?
        get() = myHand.firstOrNull()

    val canPlayCard: Boolean
        get() = phase == GamePhase.PLAYING && myHand.isNotEmpty()

    val canProposeShuriken: Boolean
        get() = phase == GamePhase.PLAYING && shurikens > 0 && cardsRemainingInLevel > 0

    val canAskQuestion: Boolean
        get() = phase == GamePhase.PLAYING && questionsEnabled && questions > 0 && cardsRemainingInLevel > 0

    val localPlayer: PlayerPublicInfo?
        get() = players.firstOrNull { it.id == localPlayerId }

    val nextLevelReward: LevelReward
        get() = GameRules.rewardForLevel(level, questionsEnabled)
}

@Serializable
sealed class PlayerIntent {
    @Serializable
    @SerialName("join_player")
    data class JoinPlayer(
        val playerId: String,
        val name: String,
        val isAi: Boolean = false,
        val aiPersonality: AiPersonality? = null
    ) : PlayerIntent()

    @Serializable
    @SerialName("remove_player")
    data class RemovePlayer(val playerId: String) : PlayerIntent()

    @Serializable
    @SerialName("update_player_name")
    data class UpdatePlayerName(val playerId: String, val name: String) : PlayerIntent()

    @Serializable
    @SerialName("set_blind_mode")
    data class SetBlindMode(val enabled: Boolean) : PlayerIntent()

    @Serializable
    @SerialName("start_game")
    data class StartGame(val requesterId: String) : PlayerIntent()

    @Serializable
    @SerialName("set_table_touch")
    data class SetTableTouch(val playerId: String, val isTouching: Boolean) : PlayerIntent()

    @Serializable
    @SerialName("set_focus_tension")
    data class SetFocusTension(val playerId: String, val tension: Float) : PlayerIntent()

    @Serializable
    @SerialName("play_lowest_card")
    data class PlayLowestCard(val playerId: String) : PlayerIntent()

    @Serializable
    @SerialName("propose_shuriken")
    data class ProposeShuriken(val playerId: String) : PlayerIntent()

    @Serializable
    @SerialName("vote_shuriken")
    data class VoteShuriken(val playerId: String, val agree: Boolean) : PlayerIntent()

    /** Spend a Question card: play pauses so the players may ask each other anything. */
    @Serializable
    @SerialName("ask_question")
    data class AskQuestion(val playerId: String) : PlayerIntent()

    @Serializable
    @SerialName("acknowledge_overlay")
    data class AcknowledgeOverlay(val playerId: String) : PlayerIntent()

    @Serializable
    @SerialName("continue_blind_mode")
    data class ContinueIntoBlindMode(val requesterId: String) : PlayerIntent()

    @Serializable
    @SerialName("restart_game")
    data class RestartGame(val requesterId: String) : PlayerIntent()

    @Serializable
    @SerialName("return_to_lobby")
    data class ReturnToLobby(val requesterId: String) : PlayerIntent()
}

@Serializable
sealed class GameEvent {
    @Serializable
    @SerialName("player_joined")
    data class PlayerJoined(val playerName: String) : GameEvent()

    @Serializable
    @SerialName("concentration_synced")
    data class ConcentrationSynced(val level: Int) : GameEvent()

    @Serializable
    @SerialName("card_played")
    data class CardPlayed(
        val value: Int,
        val playerId: String,
        val playerName: String,
        val wasFaceDown: Boolean
    ) : GameEvent()

    @Serializable
    @SerialName("mistake_triggered")
    data class MistakeTriggered(val summary: MistakeSummary) : GameEvent()

    @Serializable
    @SerialName("shuriken_proposed")
    data class ShurikenProposed(val byPlayerName: String) : GameEvent()

    @Serializable
    @SerialName("shuriken_executed")
    data class ShurikenExecuted(val summary: ShurikenSummary) : GameEvent()

    @Serializable
    @SerialName("shuriken_cancelled")
    data class ShurikenCancelled(val byPlayerName: String) : GameEvent()

    @Serializable
    @SerialName("question_asked")
    data class QuestionAsked(val byPlayerName: String, val questionsRemaining: Int) : GameEvent()

    @Serializable
    @SerialName("level_cleared")
    data class LevelCleared(val completedLevel: Int, val reward: LevelReward) : GameEvent()

    @Serializable
    @SerialName("blind_card_revealed")
    data class BlindCardRevealed(val entry: BlindRevealEntry, val index: Int) : GameEvent()

    @Serializable
    @SerialName("victory_achieved")
    data class VictoryAchieved(val isBlindMode: Boolean, val livesRemaining: Int) : GameEvent()

    @Serializable
    @SerialName("game_defeated")
    data class GameDefeated(val reachedLevel: Int) : GameEvent()

    @Serializable
    @SerialName("info_toast")
    data class InfoToast(val message: String) : GameEvent()
}

@Serializable
sealed class WireEnvelope {
    @Serializable
    @SerialName("welcome")
    data class Welcome(
        val assignedPlayerId: String,
        val roomCode: String,
        val hostName: String
    ) : WireEnvelope()

    @Serializable
    @SerialName("client_intent")
    data class ClientIntent(val intent: PlayerIntent) : WireEnvelope()

    @Serializable
    @SerialName("server_state")
    data class ServerState(val view: PlayerGameView) : WireEnvelope()

    @Serializable
    @SerialName("server_event")
    data class ServerEvent(val event: GameEvent) : WireEnvelope()

    @Serializable
    @SerialName("error_notice")
    data class ErrorNotice(val message: String) : WireEnvelope()

    @Serializable
    @SerialName("heartbeat")
    data class Heartbeat(val timestampMs: Long) : WireEnvelope()
}
