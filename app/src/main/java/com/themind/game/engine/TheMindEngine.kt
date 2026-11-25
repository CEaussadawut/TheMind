package com.themind.game.engine

import com.themind.game.core.contract.GameEngineContract
import com.themind.game.core.model.GameEvent
import com.themind.game.core.model.GamePhase
import com.themind.game.core.model.GameRules
import com.themind.game.core.model.LevelReward
import com.themind.game.core.model.PlayerGameView
import com.themind.game.core.model.PlayerIntent
import com.themind.game.core.model.PlayerPublicInfo
import com.themind.game.core.model.PlayedCardRecord
import com.themind.game.core.model.VoteState
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlin.random.Random

/**
 * BASELINE STUB — EXCLUSIVE TO CLAUDE #1 (Game Engine & AI Minds).
 * Replace this baseline stub with the full authoritative rules engine,
 * exact reward & life caps, mistake halt, shuriken unanimous voting,
 * blind mode chronological reveal, and AiMindCoordinator.
 */
class TheMindEngine(
    private val clock: () -> Long = System::currentTimeMillis,
    private val random: Random = Random.Default
) : GameEngineContract {

    private val lock = Any()
    private val _stateVersion = MutableStateFlow(0L)
    override val stateVersion: StateFlow<Long> = _stateVersion.asStateFlow()

    private val _currentPhase = MutableStateFlow(GamePhase.LOBBY)
    override val currentPhase: StateFlow<GamePhase> = _currentPhase.asStateFlow()

    private val _events = MutableSharedFlow<GameEvent>(extraBufferCapacity = 64)
    override val events: SharedFlow<GameEvent> = _events.asSharedFlow()

    private var roomCode: String = "MIND"
    private var level: Int = 1
    private var lives: Int = 2
    private var shurikens: Int = 1
    private var isBlindMode: Boolean = false
    private var concentrationMs: Long = 0L
    private var elapsedLevelMs: Long = 0L
    private var silenceDurationMs: Long = 0L
    private val players = mutableListOf<PlayerPublicInfo>()
    private val hands = mutableMapOf<String, MutableList<Int>>()
    private val centerPile = mutableListOf<PlayedCardRecord>()

    private val palette = listOf(0xFF2CE8F5, 0xFFE9358A, 0xFFFFB547, 0xFFA855F7)

    override fun initLobby(hostPlayerId: String, hostName: String, roomCode: String) = synchronized(lock) {
        this.roomCode = roomCode
        this.level = 1
        this.lives = 2
        this.shurikens = GameRules.STARTING_SHURIKENS
        this.isBlindMode = false
        this.concentrationMs = 0L
        this.elapsedLevelMs = 0L
        this.silenceDurationMs = 0L
        players.clear()
        hands.clear()
        centerPile.clear()
        players.add(
            PlayerPublicInfo(
                id = hostPlayerId,
                name = hostName.ifBlank { "Host" },
                isHost = true,
                isAi = false,
                isConnected = true,
                avatarColorHex = palette[0]
            )
        )
        hands[hostPlayerId] = mutableListOf()
        _currentPhase.value = GamePhase.LOBBY
        bump()
    }

    override fun dispatch(intent: PlayerIntent) = synchronized(lock) {
        when (intent) {
            is PlayerIntent.JoinPlayer -> {
                if (_currentPhase.value == GamePhase.LOBBY && players.size < GameRules.MAX_PLAYERS && players.none { it.id == intent.playerId }) {
                    val color = intent.aiPersonality?.accentHex ?: palette[players.size % palette.size]
                    players.add(
                        PlayerPublicInfo(
                            id = intent.playerId,
                            name = intent.name.ifBlank { "Mind ${players.size + 1}" },
                            isHost = false,
                            isAi = intent.isAi,
                            aiPersonality = intent.aiPersonality,
                            isConnected = true,
                            avatarColorHex = color
                        )
                    )
                    hands[intent.playerId] = mutableListOf()
                    _events.tryEmit(GameEvent.PlayerJoined(intent.name))
                    bump()
                }
            }
            is PlayerIntent.RemovePlayer -> {
                if (_currentPhase.value == GamePhase.LOBBY) {
                    players.removeAll { it.id == intent.playerId && !it.isHost }
                    hands.remove(intent.playerId)
                    bump()
                }
            }
            is PlayerIntent.UpdatePlayerName -> {
                val idx = players.indexOfFirst { it.id == intent.playerId }
                if (idx >= 0) {
                    players[idx] = players[idx].copy(name = intent.name.trim().ifBlank { players[idx].name })
                    bump()
                }
            }
            is PlayerIntent.SetBlindMode -> {
                isBlindMode = intent.enabled
                bump()
            }
            is PlayerIntent.StartGame -> {
                if (players.size in GameRules.MIN_PLAYERS..GameRules.MAX_PLAYERS) {
                    level = 1
                    lives = GameRules.startingLivesFor(players.size)
                    shurikens = GameRules.STARTING_SHURIKENS
                    dealCurrentLevel()
                    bump()
                }
            }
            is PlayerIntent.SetTableTouch -> {
                if (_currentPhase.value == GamePhase.CONCENTRATING) {
                    val idx = players.indexOfFirst { it.id == intent.playerId }
                    if (idx >= 0) {
                        players[idx] = players[idx].copy(isTouchingTable = intent.isTouching)
                        bump()
                    }
                }
            }
            is PlayerIntent.SetFocusTension -> {
                val idx = players.indexOfFirst { it.id == intent.playerId }
                if (idx >= 0) {
                    players[idx] = players[idx].copy(focusTension = intent.tension.coerceIn(0f, 1f))
                    bump()
                }
            }
            is PlayerIntent.PlayLowestCard -> {
                if (_currentPhase.value == GamePhase.PLAYING) {
                    val hand = hands[intent.playerId] ?: return
                    if (hand.isEmpty()) return
                    val played = hand.removeAt(0)
                    val player = players.firstOrNull { it.id == intent.playerId } ?: return
                    centerPile.add(PlayedCardRecord(played, player.id, player.name, clock(), isBlindMode))
                    silenceDurationMs = 0L
                    syncCardCounts()
                    _events.tryEmit(GameEvent.CardPlayed(played, player.id, player.name, isBlindMode))
                    if (hands.values.all { it.isEmpty() }) {
                        _currentPhase.value = GamePhase.LEVEL_COMPLETE
                        _events.tryEmit(GameEvent.LevelCleared(level, GameRules.rewardForLevel(level)))
                    }
                    bump()
                }
            }
            is PlayerIntent.AcknowledgeOverlay -> {
                if (_currentPhase.value == GamePhase.LEVEL_COMPLETE) {
                    if (level < GameRules.maxLevelFor(players.size)) {
                        level++
                        dealCurrentLevel()
                    } else {
                        _currentPhase.value = GamePhase.VICTORY
                    }
                    bump()
                }
            }
            is PlayerIntent.RestartGame -> {
                level = 1
                lives = GameRules.startingLivesFor(players.size)
                shurikens = GameRules.STARTING_SHURIKENS
                dealCurrentLevel()
                bump()
            }
            is PlayerIntent.ReturnToLobby -> {
                _currentPhase.value = GamePhase.LOBBY
                centerPile.clear()
                hands.values.forEach { it.clear() }
                syncCardCounts()
                bump()
            }
            else -> Unit
        }
    }

    override fun tick(deltaMs: Long) = synchronized(lock) {
        if (deltaMs <= 0L) return
        when (_currentPhase.value) {
            GamePhase.CONCENTRATING -> {
                val allHumansTouching = players.filter { !it.isAi }.all { it.isTouchingTable }
                if (allHumansTouching && players.isNotEmpty()) {
                    concentrationMs = (concentrationMs + deltaMs).coerceAtMost(GameRules.CONCENTRATION_HOLD_MS)
                    if (concentrationMs >= GameRules.CONCENTRATION_HOLD_MS) {
                        _currentPhase.value = GamePhase.PLAYING
                        _events.tryEmit(GameEvent.ConcentrationSynced(level))
                    }
                    bump()
                } else if (concentrationMs > 0L) {
                    concentrationMs = (concentrationMs - deltaMs * 2).coerceAtLeast(0L)
                    bump()
                }
            }
            GamePhase.PLAYING -> {
                elapsedLevelMs += deltaMs
                silenceDurationMs += deltaMs
                bump()
            }
            else -> Unit
        }
    }

    override fun projectForPlayer(playerId: String): PlayerGameView = synchronized(lock) {
        val maxLvl = GameRules.maxLevelFor(players.size.coerceAtLeast(GameRules.MIN_PLAYERS))
        val remaining = hands.values.sumOf { it.size }
        PlayerGameView(
            localPlayerId = playerId,
            roomCode = roomCode,
            phase = _currentPhase.value,
            level = level,
            maxLevel = maxLvl,
            lives = lives,
            maxLives = GameRules.MAX_LIVES,
            shurikens = shurikens,
            maxShurikens = GameRules.MAX_SHURIKENS,
            isBlindMode = isBlindMode,
            myHand = hands[playerId]?.toList() ?: emptyList(),
            centerPile = centerPile.toList(),
            players = players.toList(),
            concentrationProgress = (concentrationMs.toFloat() / GameRules.CONCENTRATION_HOLD_MS).coerceIn(0f, 1f),
            pendingReward = GameRules.rewardForLevel(level),
            elapsedLevelMs = elapsedLevelMs,
            silenceDurationMs = silenceDurationMs,
            totalCardsInLevel = players.size * level,
            cardsRemainingInLevel = remaining
        )
    }

    override fun allPlayerIds(): List<String> = synchronized(lock) { players.map { it.id } }

    override fun setPlayerConnected(playerId: String, connected: Boolean) = synchronized(lock) {
        val idx = players.indexOfFirst { it.id == playerId }
        if (idx >= 0) {
            players[idx] = players[idx].copy(isConnected = connected)
            bump()
        }
    }

    private fun dealCurrentLevel() {
        val deck = (GameRules.MIN_CARD..GameRules.MAX_CARD).shuffled(random).iterator()
        centerPile.clear()
        concentrationMs = 0L
        elapsedLevelMs = 0L
        silenceDurationMs = 0L
        players.forEachIndexed { i, p ->
            val hand = MutableList(level) { deck.next() }.apply { sort() }
            hands[p.id] = hand
            players[i] = p.copy(
                cardCount = hand.size,
                isTouchingTable = p.isAi,
                shurikenVote = VoteState.PENDING,
                focusTension = 0f
            )
        }
        _currentPhase.value = GamePhase.CONCENTRATING
    }

    private fun syncCardCounts() {
        players.forEachIndexed { i, p ->
            players[i] = p.copy(cardCount = hands[p.id]?.size ?: 0)
        }
    }

    private fun bump() {
        _stateVersion.value = _stateVersion.value + 1L
    }
}
