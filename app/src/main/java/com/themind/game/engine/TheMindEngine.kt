package com.themind.game.engine

import com.themind.game.core.contract.GameEngineContract
import com.themind.game.core.model.AiPersonality
import com.themind.game.core.model.BlindRevealEntry
import com.themind.game.core.model.BlindRevealSummary
import com.themind.game.core.model.GameEvent
import com.themind.game.core.model.GamePhase
import com.themind.game.core.model.GameRules
import com.themind.game.core.model.LevelReward
import com.themind.game.core.model.MistakeSummary
import com.themind.game.core.model.PlayedCardRecord
import com.themind.game.core.model.PlayerGameView
import com.themind.game.core.model.PlayerIntent
import com.themind.game.core.model.PlayerPublicInfo
import com.themind.game.core.model.RevealedCard
import com.themind.game.core.model.ShurikenSummary
import com.themind.game.core.model.VoteState
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.random.Random

/**
 * Authoritative, thread-safe rules engine for Wolfgang Warsch's *The Mind*.
 *
 * Every public entry point runs under a single lock, so the host UI loop, LAN sockets and
 * the 2-players-on-one-phone mode can all dispatch concurrently. Invalid intents (wrong phase,
 * unknown seat, AI impersonation of human-only actions) are ignored silently.
 *
 * Privacy: [projectForPlayer] only ever exposes the requesting player's own hand, and face-down
 * Blind Mode cards stay masked as [HIDDEN_CARD_VALUE] until the end-of-level reveal flips them.
 */
class TheMindEngine(
    private val clock: () -> Long = System::currentTimeMillis,
    private val random: Random = Random.Default
) : GameEngineContract {

    private class Seat(
        val id: String,
        var name: String,
        val isHost: Boolean,
        val isAi: Boolean,
        val personality: AiPersonality?,
        val colorHex: Long,
        var isConnected: Boolean = true,
        var isTouching: Boolean = false,
        var vote: VoteState = VoteState.PENDING,
        var focusTension: Float = 0f
    )

    private class BlindRevealState(val entries: List<BlindRevealEntry>) {
        var revealedCount = 0
        var mistakesFound = 0
        var timerMs = 0L
        val isComplete: Boolean get() = revealedCount >= entries.size
    }

    private val lock = Any()
    private var dirty = false

    private val _stateVersion = MutableStateFlow(0L)
    override val stateVersion: StateFlow<Long> = _stateVersion.asStateFlow()

    private val _currentPhase = MutableStateFlow(GamePhase.LOBBY)
    override val currentPhase: StateFlow<GamePhase> = _currentPhase.asStateFlow()

    private val _events = MutableSharedFlow<GameEvent>(
        extraBufferCapacity = EVENT_BUFFER,
        onBufferOverflow = BufferOverflow.DROP_OLDEST
    )
    override val events: SharedFlow<GameEvent> = _events.asSharedFlow()

    private val ai = AiMindCoordinator(Random(random.nextLong()))

    private var phase = GamePhase.LOBBY
    private var roomCode = ""
    private var level = 1
    private var lives = GameRules.startingLivesFor(GameRules.MIN_PLAYERS)
    private var shurikens = GameRules.STARTING_SHURIKENS
    private var questions = GameRules.STARTING_QUESTIONS
    private var lobbyBlindMode = false
    private var isBlindMode = false
    private var concentrationMs = 0L
    private var elapsedLevelMs = 0L
    private var silenceDurationMs = 0L
    private var totalCardsInLevel = 0
    private var lastAwardedReward = LevelReward.NONE
    private var lastMistake: MistakeSummary? = null
    private var lastShuriken: ShurikenSummary? = null
    private var blindReveal: BlindRevealState? = null
    private var shurikenProposerId: String? = null
    private var questionAskerId: String? = null

    private val seats = mutableListOf<Seat>()
    private val hands = HashMap<String, MutableList<Int>>()
    private val centerPile = mutableListOf<PlayedCardRecord>()

    /** Per player: highest of their cards publicly revealed this level (fair-play AI knowledge). */
    private val revealedFloors = HashMap<String, Int>()

    // ================================================================ Contract

    override fun initLobby(hostPlayerId: String, hostName: String, roomCode: String) = mutate {
        seats.clear()
        hands.clear()
        this.roomCode = roomCode
        lobbyBlindMode = false
        seats += Seat(
            id = hostPlayerId,
            name = sanitizeName(hostName, "Host"),
            isHost = true,
            isAi = false,
            personality = null,
            colorHex = HUMAN_PALETTE[0]
        )
        hands[hostPlayerId] = mutableListOf()
        syncAiRoster()
        resetToLobby()
    }

    override fun dispatch(intent: PlayerIntent) {
        mutate {
            when (intent) {
                is PlayerIntent.JoinPlayer -> join(intent)
                is PlayerIntent.RemovePlayer -> remove(intent.playerId)
                is PlayerIntent.UpdatePlayerName -> rename(intent.playerId, intent.name)
                is PlayerIntent.SetBlindMode -> setBlindMode(intent.enabled)
                is PlayerIntent.StartGame -> startGame(intent.requesterId)
                is PlayerIntent.SetTableTouch -> setTableTouch(intent.playerId, intent.isTouching)
                is PlayerIntent.SetFocusTension -> setFocusTension(intent.playerId, intent.tension)
                is PlayerIntent.PlayLowestCard -> playLowestCard(intent.playerId)
                is PlayerIntent.ProposeShuriken -> proposeShuriken(intent.playerId)
                is PlayerIntent.VoteShuriken -> voteShuriken(intent.playerId, intent.agree)
                is PlayerIntent.AskQuestion -> askQuestion(intent.playerId)
                is PlayerIntent.AcknowledgeOverlay -> acknowledge(intent.playerId)
                is PlayerIntent.ContinueIntoBlindMode -> continueIntoBlindMode(intent.requesterId)
                is PlayerIntent.RestartGame -> restart(intent.requesterId)
                is PlayerIntent.ReturnToLobby -> returnToLobby(intent.requesterId)
            }
        }
    }

    override fun tick(deltaMs: Long) {
        if (deltaMs <= 0L) return
        mutate {
            var remaining = deltaMs
            while (remaining > 0L) {
                val step = min(remaining, MAX_SIM_STEP_MS)
                remaining -= step
                simulate(step)
            }
        }
    }

    override fun projectForPlayer(playerId: String): PlayerGameView = synchronized(lock) {
        val reveal = blindReveal
        PlayerGameView(
            localPlayerId = playerId,
            roomCode = roomCode,
            phase = phase,
            level = level,
            maxLevel = GameRules.maxLevelFor(seats.size),
            lives = lives,
            maxLives = GameRules.MAX_LIVES,
            shurikens = shurikens,
            maxShurikens = GameRules.MAX_SHURIKENS,
            questions = questions,
            maxQuestions = GameRules.MAX_QUESTIONS,
            questionsEnabled = questionsEnabled(),
            isBlindMode = isBlindMode,
            myHand = hands[playerId]?.toList().orEmpty(),
            centerPile = centerPile.mapIndexed { index, record ->
                if (isPileCardVisible(record, index)) record else record.copy(value = HIDDEN_CARD_VALUE)
            },
            players = seats.map { it.toPublicInfo() },
            concentrationProgress = (concentrationMs.toFloat() / GameRules.CONCENTRATION_HOLD_MS).coerceIn(0f, 1f),
            pendingReward = when (phase) {
                GamePhase.LEVEL_COMPLETE, GamePhase.VICTORY -> lastAwardedReward
                else -> GameRules.rewardForLevel(level, questionsEnabled())
            },
            lastMistake = lastMistake,
            lastShuriken = lastShuriken,
            blindReveal = reveal?.let { state ->
                BlindRevealSummary(
                    entries = state.entries.mapIndexed { index, entry ->
                        if (index < state.revealedCount) entry else entry.copy(value = HIDDEN_CARD_VALUE, isOutOfOrder = false)
                    },
                    revealedCount = state.revealedCount,
                    mistakesFound = state.mistakesFound,
                    livesRemaining = lives
                )
            },
            shurikenProposedByName = shurikenProposerId?.let { seat(it)?.name },
            questionAskedByName = questionAskerId?.let { seat(it)?.name },
            elapsedLevelMs = elapsedLevelMs,
            silenceDurationMs = silenceDurationMs,
            totalCardsInLevel = totalCardsInLevel,
            cardsRemainingInLevel = cardsRemaining()
        )
    }

    override fun allPlayerIds(): List<String> = synchronized(lock) { seats.map { it.id } }

    override fun setPlayerConnected(playerId: String, connected: Boolean) = mutate {
        val seat = seat(playerId)
        if (seat != null && !seat.isAi) updateConnection(seat, connected)
    }

    /**
     * Test hook: replaces dealt hands with exact cards so rule scenarios are reproducible.
     * Only valid right after a deal or during play; cards must be unique across all hands.
     */
    internal fun overrideHandsForTesting(newHands: Map<String, List<Int>>) = mutate {
        check(phase == GamePhase.CONCENTRATING || phase == GamePhase.PLAYING) { "Hands can only be rigged in play" }
        newHands.forEach { (id, cards) ->
            requireNotNull(seat(id)) { "Unknown seat $id" }
            hands[id] = cards.sorted().toMutableList()
        }
        val all = hands.values.flatten()
        require(all.size == all.toSet().size) { "Duplicate cards across hands" }
        require(all.all { it in GameRules.MIN_CARD..GameRules.MAX_CARD }) { "Card out of range" }
        totalCardsInLevel = all.size + centerPile.size
        ai.recalibrate()
        dirty = true
    }

    // ================================================================ Lobby & seating

    private fun join(intent: PlayerIntent.JoinPlayer) {
        val existing = seat(intent.playerId)
        if (existing != null) {
            if (!existing.isAi) updateConnection(existing, true)
            return
        }
        if (phase != GamePhase.LOBBY || seats.size >= GameRules.MAX_PLAYERS || intent.playerId.isBlank()) return
        val personality = if (intent.isAi) intent.aiPersonality ?: AiPersonality.ZEN else null
        val name = sanitizeName(intent.name, personality?.displayName ?: "Mind ${seats.size + 1}")
        seats += Seat(
            id = intent.playerId,
            name = name,
            isHost = false,
            isAi = intent.isAi,
            personality = personality,
            colorHex = personality?.accentHex ?: nextHumanColor()
        )
        hands[intent.playerId] = mutableListOf()
        syncAiRoster()
        refreshLobbyResources()
        emit(GameEvent.PlayerJoined(name))
        dirty = true
    }

    private fun remove(playerId: String) {
        if (phase != GamePhase.LOBBY) return
        val seat = seat(playerId) ?: return
        if (seat.isHost) return
        seats.remove(seat)
        hands.remove(playerId)
        syncAiRoster()
        refreshLobbyResources()
        dirty = true
    }

    private fun rename(playerId: String, name: String) {
        val seat = seat(playerId) ?: return
        val clean = sanitizeName(name, seat.name)
        if (clean != seat.name) {
            seat.name = clean
            dirty = true
        }
    }

    private fun setBlindMode(enabled: Boolean) {
        if (phase != GamePhase.LOBBY) return
        if (lobbyBlindMode != enabled || isBlindMode != enabled) {
            lobbyBlindMode = enabled
            isBlindMode = enabled
            dirty = true
        }
    }

    private fun startGame(requesterId: String) {
        if (phase != GamePhase.LOBBY || humanSeat(requesterId) == null) return
        if (seats.size !in GameRules.MIN_PLAYERS..GameRules.MAX_PLAYERS) return
        beginNewRun()
    }

    private fun restart(requesterId: String) {
        if (phase == GamePhase.LOBBY || humanSeat(requesterId) == null) return
        if (seats.size !in GameRules.MIN_PLAYERS..GameRules.MAX_PLAYERS) return
        beginNewRun()
    }

    private fun beginNewRun() {
        level = 1
        lives = GameRules.startingLivesFor(seats.size)
        shurikens = GameRules.STARTING_SHURIKENS
        questions = GameRules.STARTING_QUESTIONS
        isBlindMode = lobbyBlindMode
        dealLevel()
    }

    private fun continueIntoBlindMode(requesterId: String) {
        if (phase != GamePhase.VICTORY || humanSeat(requesterId) == null) return
        isBlindMode = true
        level = 1
        dealLevel()
    }

    private fun returnToLobby(requesterId: String) {
        if (phase == GamePhase.LOBBY || humanSeat(requesterId) == null) return
        resetToLobby()
    }

    private fun resetToLobby() {
        hands.values.forEach { it.clear() }
        clearLevelState()
        totalCardsInLevel = 0
        seats.forEach { it.resetTransientState() }
        isBlindMode = lobbyBlindMode
        setPhase(GamePhase.LOBBY)
        refreshLobbyResources()
        ai.onLevelDealt()
        dirty = true
    }

    private fun refreshLobbyResources() {
        if (phase != GamePhase.LOBBY) return
        level = 1
        lives = GameRules.startingLivesFor(seats.size)
        shurikens = GameRules.STARTING_SHURIKENS
        questions = GameRules.STARTING_QUESTIONS
    }

    private fun updateConnection(seat: Seat, connected: Boolean) {
        if (seat.isConnected == connected) return
        seat.isConnected = connected
        if (!connected) seat.isTouching = false
        dirty = true
        if (phase != GamePhase.LOBBY) {
            emit(GameEvent.InfoToast(if (connected) "${seat.name} reconnected" else "${seat.name} lost connection"))
        }
        when (phase) {
            GamePhase.CONCENTRATING -> onHumanTouchesChanged()
            GamePhase.SHURIKEN_VOTE -> executeShurikenIfUnanimous()
            else -> Unit
        }
    }

    // ================================================================ Dealing & concentration

    private fun dealLevel() {
        val deck = (GameRules.MIN_CARD..GameRules.MAX_CARD).shuffled(random)
        clearLevelState()
        seats.forEachIndexed { index, seat ->
            hands[seat.id] = deck.subList(index * level, (index + 1) * level).sorted().toMutableList()
            seat.resetTransientState()
        }
        totalCardsInLevel = seats.size * level
        ai.onLevelDealt()
        setPhase(GamePhase.CONCENTRATING)
        dirty = true
    }

    private fun clearLevelState() {
        centerPile.clear()
        revealedFloors.clear()
        lastMistake = null
        lastShuriken = null
        blindReveal = null
        shurikenProposerId = null
        questionAskerId = null
        lastAwardedReward = LevelReward.NONE
        concentrationMs = 0L
        elapsedLevelMs = 0L
        silenceDurationMs = 0L
    }

    private fun setTableTouch(playerId: String, touching: Boolean) {
        if (phase != GamePhase.CONCENTRATING) return
        val seat = humanSeat(playerId) ?: return
        if (seat.isTouching == touching) return
        seat.isTouching = touching
        dirty = true
        onHumanTouchesChanged()
    }

    private fun onHumanTouchesChanged() {
        val humans = connectedHumans()
        val all = humans.isNotEmpty() && humans.all { it.isTouching }
        applyAiActions(ai.onHumanTouchChanged(humans.any { it.isTouching }, all))
    }

    private fun stepConcentration(step: Long) {
        applyAiActions(ai.tickConcentration(step))
        val humans = connectedHumans()
        val synced = humans.isNotEmpty() &&
            humans.all { it.isTouching } &&
            seats.filter { it.isAi }.all { it.isTouching }
        if (synced) {
            concentrationMs = min(GameRules.CONCENTRATION_HOLD_MS, concentrationMs + step)
            dirty = true
            if (concentrationMs >= GameRules.CONCENTRATION_HOLD_MS) beginPlaying()
        } else if (concentrationMs > 0L) {
            concentrationMs = max(0L, concentrationMs - CONCENTRATION_DECAY_FACTOR * step)
            dirty = true
        }
    }

    private fun beginPlaying() {
        seats.forEach { it.isTouching = false }
        silenceDurationMs = 0L
        setPhase(GamePhase.PLAYING)
        emit(GameEvent.ConcentrationSynced(level))
        ai.onPlayingStarted()
        dirty = true
    }

    // ================================================================ Silent ascending play

    private fun setFocusTension(playerId: String, tension: Float) {
        if (phase == GamePhase.LOBBY) return
        val seat = humanSeat(playerId) ?: return
        val clamped = if (tension.isNaN()) 0f else tension.coerceIn(0f, 1f)
        if (abs(seat.focusTension - clamped) > TENSION_EPSILON) {
            seat.focusTension = clamped
            dirty = true
        }
    }

    private fun playLowestCard(playerId: String) {
        if (phase != GamePhase.PLAYING) return
        val seat = seat(playerId) ?: return
        playCard(seat)
    }

    private fun playCard(seat: Seat) {
        val hand = hands[seat.id] ?: return
        if (hand.isEmpty()) return
        val played = hand.removeAt(0)
        val silenceBefore = silenceDurationMs
        val record = PlayedCardRecord(played, seat.id, seat.name, clock(), wasFaceDown = isBlindMode)
        centerPile += record
        silenceDurationMs = 0L
        dirty = true
        // Face-down values must not leak through the broadcast event stream (or pitched audio).
        emit(GameEvent.CardPlayed(if (isBlindMode) HIDDEN_CARD_VALUE else played, seat.id, seat.name, isBlindMode))
        ai.onCardPlayed(record, silenceBefore)
        ai.recalibrate()

        if (isBlindMode) {
            if (allHandsEmpty()) beginBlindReveal()
            return
        }
        val lower = removeCardsBelow(played)
        when {
            lower.isNotEmpty() -> triggerMistake(seat, played, lower)
            allHandsEmpty() -> completeLevel()
        }
    }

    private fun removeCardsBelow(played: Int): List<RevealedCard> {
        val discarded = mutableListOf<RevealedCard>()
        for (seat in seats) {
            val iterator = hands[seat.id]?.iterator() ?: continue
            while (iterator.hasNext()) {
                val card = iterator.next()
                if (card < played) {
                    discarded += RevealedCard(card, seat.id, seat.name)
                    iterator.remove()
                }
            }
        }
        return discarded.sortedBy { it.value }
    }

    private fun triggerMistake(seat: Seat, played: Int, discarded: List<RevealedCard>) {
        lives = (lives - 1).coerceAtLeast(0)
        val summary = MistakeSummary(played, seat.id, seat.name, discarded, lives)
        lastMistake = summary
        emit(GameEvent.MistakeTriggered(summary))
        if (lives <= 0) defeat() else setPhase(GamePhase.MISTAKE_REVEAL)
    }

    private fun acknowledge(playerId: String) {
        if (humanSeat(playerId) == null) return
        when (phase) {
            GamePhase.MISTAKE_REVEAL -> {
                lastMistake = null
                dirty = true
                if (allHandsEmpty()) {
                    completeLevel()
                } else {
                    silenceDurationMs = 0L
                    ai.recalibrate()
                    setPhase(GamePhase.PLAYING)
                }
            }
            GamePhase.QUESTION -> {
                // The table has talked it through: silence again, everyone recounts from the top card.
                questionAskerId = null
                silenceDurationMs = 0L
                ai.recalibrate()
                setPhase(GamePhase.PLAYING)
                dirty = true
            }
            GamePhase.LEVEL_COMPLETE -> {
                level++
                dealLevel()
            }
            GamePhase.BLIND_REVEAL -> {
                val reveal = blindReveal ?: return
                if (!reveal.isComplete) return
                if (lives <= 0) defeat() else completeLevel()
            }
            else -> Unit
        }
    }

    private fun stepPlaying(step: Long) {
        elapsedLevelMs += step
        silenceDurationMs += step
        dirty = true
        val actions = ai.tickPlaying(step, aiPerceptions())
        syncAiTension()
        for (action in actions) {
            if (phase != GamePhase.PLAYING) break
            if (action is AiMindCoordinator.Action.PlayLowest) seat(action.playerId)?.let { playCard(it) }
        }
        syncAiTension()
    }

    // ================================================================ Question card

    /** Question cards need someone to answer, so they only exist with two or more humans seated. */
    private fun questionsEnabled(): Boolean = seats.count { !it.isAi } >= GameRules.MIN_HUMANS_FOR_QUESTIONS

    /**
     * Spending a Question card breaks the silence once: play pauses for everyone (no cards, no AI
     * moves) while the players ask each other anything. Any human resumes with AcknowledgeOverlay.
     */
    private fun askQuestion(playerId: String) {
        if (phase != GamePhase.PLAYING || questions <= 0 || !questionsEnabled() || allHandsEmpty()) return
        val asker = humanSeat(playerId) ?: return
        questions--
        questionAskerId = asker.id
        setPhase(GamePhase.QUESTION)
        emit(GameEvent.QuestionAsked(asker.name, questions))
        dirty = true
    }

    // ================================================================ Throwing Star

    private fun proposeShuriken(playerId: String) {
        if (phase != GamePhase.PLAYING || shurikens <= 0 || allHandsEmpty()) return
        val proposer = seat(playerId) ?: return
        seats.forEach { it.vote = VoteState.PENDING }
        proposer.vote = VoteState.AGREED
        shurikenProposerId = proposer.id
        setPhase(GamePhase.SHURIKEN_VOTE)
        emit(GameEvent.ShurikenProposed(proposer.name))
        ai.onShurikenVoteStarted(proposer.id)
        dirty = true
        executeShurikenIfUnanimous()
    }

    private fun voteShuriken(playerId: String, agree: Boolean) {
        if (phase != GamePhase.SHURIKEN_VOTE) return
        val voter = seat(playerId) ?: return
        castVote(voter, agree)
    }

    private fun castVote(voter: Seat, agree: Boolean) {
        if (!agree) {
            endVote()
            setPhase(GamePhase.PLAYING)
            emit(GameEvent.ShurikenCancelled(voter.name))
            dirty = true
            return
        }
        if (voter.vote != VoteState.AGREED) {
            voter.vote = VoteState.AGREED
            dirty = true
        }
        executeShurikenIfUnanimous()
    }

    private fun executeShurikenIfUnanimous() {
        if (phase != GamePhase.SHURIKEN_VOTE) return
        if (seats.filter { it.isConnected }.any { it.vote != VoteState.AGREED }) return

        shurikens = (shurikens - 1).coerceAtLeast(0)
        val discarded = seats.mapNotNull { seat ->
            hands[seat.id]?.takeIf { it.isNotEmpty() }?.removeAt(0)?.let { RevealedCard(it, seat.id, seat.name) }
        }.sortedBy { it.value }
        discarded.forEach { revealedFloors[it.ownerPlayerId] = max(revealedFloors[it.ownerPlayerId] ?: 0, it.value) }
        endVote()
        silenceDurationMs = 0L
        val summary = ShurikenSummary(discarded, shurikens)
        lastShuriken = summary
        emit(GameEvent.ShurikenExecuted(summary))
        ai.recalibrate()
        dirty = true

        when {
            !allHandsEmpty() -> setPhase(GamePhase.PLAYING)
            isBlindMode -> beginBlindReveal()
            else -> completeLevel()
        }
    }

    private fun endVote() {
        seats.forEach { it.vote = VoteState.PENDING }
        shurikenProposerId = null
        ai.onShurikenVoteEnded()
    }

    private fun stepShurikenVote(step: Long) {
        elapsedLevelMs += step
        dirty = true
        ai.relax(step)
        syncAiTension()
        for (action in ai.tickShurikenVote(step, aiPerceptions())) {
            if (phase != GamePhase.SHURIKEN_VOTE) break
            if (action is AiMindCoordinator.Action.VoteShuriken) seat(action.playerId)?.let { castVote(it, action.agree) }
        }
    }

    // ================================================================ Blind Mode reveal

    private fun beginBlindReveal() {
        var highestSoFar = 0
        val entries = centerPile.map { record ->
            val outOfOrder = record.value < highestSoFar
            if (!outOfOrder) highestSoFar = record.value
            BlindRevealEntry(record.value, record.playedByName, outOfOrder)
        }
        ai.recalibrate()
        if (entries.isEmpty()) {
            completeLevel()
            return
        }
        blindReveal = BlindRevealState(entries)
        setPhase(GamePhase.BLIND_REVEAL)
        dirty = true
    }

    private fun stepBlindReveal(step: Long) {
        relaxAi(step)
        val reveal = blindReveal ?: return
        if (reveal.isComplete) return
        reveal.timerMs += step
        while (reveal.timerMs >= BLIND_REVEAL_INTERVAL_MS && !reveal.isComplete) {
            reveal.timerMs -= BLIND_REVEAL_INTERVAL_MS
            val index = reveal.revealedCount
            val entry = reveal.entries[index]
            reveal.revealedCount++
            if (entry.isOutOfOrder) {
                reveal.mistakesFound++
                lives = (lives - 1).coerceAtLeast(0)
            }
            emit(GameEvent.BlindCardRevealed(entry, index))
            dirty = true
        }
        if (reveal.isComplete && lives <= 0) defeat()
    }

    // ================================================================ Level outcome

    private fun completeLevel() {
        val nominal = GameRules.rewardForLevel(level, questionsEnabled())
        val applied = applyReward(nominal)
        lastAwardedReward = applied
        ai.recalibrate()
        emit(GameEvent.LevelCleared(level, applied))
        if (applied != nominal) {
            val what = when (nominal) {
                LevelReward.LIFE -> "lives"
                LevelReward.SHURIKEN -> "throwing stars"
                else -> "question cards"
            }
            emit(GameEvent.InfoToast("Already at max $what — level $level bonus forfeited"))
        }
        if (level >= GameRules.maxLevelFor(seats.size)) {
            setPhase(GamePhase.VICTORY)
            emit(GameEvent.VictoryAchieved(isBlindMode, lives))
        } else {
            setPhase(GamePhase.LEVEL_COMPLETE)
        }
        dirty = true
    }

    /** Applies [reward] within the 5-life / 3-star / 3-question caps and returns what was actually gained. */
    private fun applyReward(reward: LevelReward): LevelReward = when (reward) {
        LevelReward.LIFE -> if (lives < GameRules.MAX_LIVES) {
            lives++
            LevelReward.LIFE
        } else {
            LevelReward.NONE
        }
        LevelReward.SHURIKEN -> if (shurikens < GameRules.MAX_SHURIKENS) {
            shurikens++
            LevelReward.SHURIKEN
        } else {
            LevelReward.NONE
        }
        LevelReward.QUESTION -> if (questions < GameRules.MAX_QUESTIONS) {
            questions++
            LevelReward.QUESTION
        } else {
            LevelReward.NONE
        }
        LevelReward.NONE -> LevelReward.NONE
    }

    private fun defeat() {
        ai.recalibrate()
        setPhase(GamePhase.DEFEAT)
        emit(GameEvent.GameDefeated(level))
        dirty = true
    }

    // ================================================================ Simulation & AI plumbing

    private fun simulate(step: Long) {
        when (phase) {
            GamePhase.CONCENTRATING -> stepConcentration(step)
            GamePhase.PLAYING -> stepPlaying(step)
            GamePhase.SHURIKEN_VOTE -> stepShurikenVote(step)
            GamePhase.BLIND_REVEAL -> stepBlindReveal(step)
            GamePhase.LOBBY -> Unit
            GamePhase.QUESTION,
            GamePhase.MISTAKE_REVEAL,
            GamePhase.LEVEL_COMPLETE,
            GamePhase.VICTORY,
            GamePhase.DEFEAT -> relaxAi(step)
        }
    }

    private fun relaxAi(step: Long) {
        ai.relax(step)
        syncAiTension()
    }

    private fun applyAiActions(actions: List<AiMindCoordinator.Action>) {
        for (action in actions) {
            if (action !is AiMindCoordinator.Action.SetTouch) continue
            val seat = seat(action.playerId)?.takeIf { it.isAi } ?: continue
            if (seat.isTouching != action.touching) {
                seat.isTouching = action.touching
                dirty = true
            }
        }
    }

    private fun syncAiTension() {
        for (seat in seats) {
            if (!seat.isAi) continue
            val tension = ai.focusTension(seat.id)
            if (abs(seat.focusTension - tension) > TENSION_EPSILON || (tension == 0f && seat.focusTension != 0f)) {
                seat.focusTension = tension
                dirty = true
            }
        }
    }

    /** Builds each AI's fair-play view: its own hand plus public information only. */
    private fun aiPerceptions(): List<AiPerception> {
        val faceUpTop = centerPile.filter { !it.wasFaceDown }.maxOfOrNull { it.value } ?: 0
        val remaining = cardsRemaining()
        return seats.filter { it.isAi }.map { self ->
            val othersHolding = seats.filter { it.id != self.id && hands[it.id].orEmpty().isNotEmpty() }
            AiPerception(
                selfId = self.id,
                personality = self.personality ?: AiPersonality.ZEN,
                ownHand = hands[self.id]?.toList().orEmpty(),
                faceUpTop = faceUpTop,
                othersRevealedFloors = othersHolding.map { revealedFloors[it.id] ?: 0 },
                otherCardsRemaining = othersHolding.sumOf { hands[it.id]?.size ?: 0 },
                cardsRemainingInLevel = remaining,
                playerCount = seats.size,
                silenceDurationMs = silenceDurationMs,
                isBlindMode = isBlindMode
            )
        }
    }

    private fun syncAiRoster() {
        ai.syncRoster(seats.filter { it.isAi }.map { it.id to (it.personality ?: AiPersonality.ZEN) })
    }

    // ================================================================ Helpers

    private inline fun <T> mutate(block: () -> T): T = synchronized(lock) {
        try {
            block()
        } finally {
            if (dirty) {
                dirty = false
                _stateVersion.value = _stateVersion.value + 1L
            }
        }
    }

    private fun setPhase(next: GamePhase) {
        if (phase != next) {
            phase = next
            dirty = true
        }
        _currentPhase.value = next
    }

    private fun emit(event: GameEvent) {
        _events.tryEmit(event)
    }

    private fun seat(playerId: String): Seat? = seats.firstOrNull { it.id == playerId }

    private fun humanSeat(playerId: String): Seat? = seat(playerId)?.takeIf { !it.isAi }

    private fun connectedHumans(): List<Seat> = seats.filter { !it.isAi && it.isConnected }

    private fun cardsRemaining(): Int = seats.sumOf { hands[it.id]?.size ?: 0 }

    private fun allHandsEmpty(): Boolean = seats.all { hands[it.id].isNullOrEmpty() }

    private fun isPileCardVisible(record: PlayedCardRecord, index: Int): Boolean {
        if (!record.wasFaceDown) return true
        val reveal = blindReveal ?: return false
        return phase != GamePhase.BLIND_REVEAL || index < reveal.revealedCount
    }

    private fun nextHumanColor(): Long {
        val used = seats.map { it.colorHex }.toSet()
        return HUMAN_PALETTE.firstOrNull { it !in used } ?: HUMAN_PALETTE[seats.size % HUMAN_PALETTE.size]
    }

    private fun sanitizeName(raw: String, fallback: String): String =
        raw.trim().replace(WHITESPACE, " ").take(MAX_NAME_LENGTH).ifBlank { fallback }

    private fun Seat.resetTransientState() {
        isTouching = false
        vote = VoteState.PENDING
        focusTension = 0f
    }

    private fun Seat.toPublicInfo() = PlayerPublicInfo(
        id = id,
        name = name,
        isHost = isHost,
        isAi = isAi,
        aiPersonality = personality,
        isConnected = isConnected,
        cardCount = hands[id]?.size ?: 0,
        isTouchingTable = isTouching,
        shurikenVote = vote,
        focusTension = focusTension,
        avatarColorHex = colorHex
    )

    companion object {
        /** Value shown for a face-down Blind Mode card that has not been revealed yet. */
        const val HIDDEN_CARD_VALUE: Int = 0

        /** Delay between consecutive card flips during the Blind Mode reveal. */
        const val BLIND_REVEAL_INTERVAL_MS: Long = 850L

        /** Concentration progress drains at this multiple of real time when the ritual breaks. */
        const val CONCENTRATION_DECAY_FACTOR: Long = 2L

        /** Large ticks are simulated in slices of at most this size so AI pacing stays precise. */
        const val MAX_SIM_STEP_MS: Long = 50L

        private const val EVENT_BUFFER = 256
        private const val MAX_NAME_LENGTH = 20
        private const val TENSION_EPSILON = 0.001f
        private val WHITESPACE = Regex("\\s+")
        private val HUMAN_PALETTE = listOf(0xFF2CE8F5, 0xFFE9358A, 0xFFFFB547, 0xFFA855F7)
    }
}
