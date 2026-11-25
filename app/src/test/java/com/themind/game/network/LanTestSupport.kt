package com.themind.game.network

import com.themind.game.core.contract.GameEngineContract
import com.themind.game.core.model.GameEvent
import com.themind.game.core.model.GamePhase
import com.themind.game.core.model.GameRules
import com.themind.game.core.model.MindJson
import com.themind.game.core.model.PlayedCardRecord
import com.themind.game.core.model.PlayerGameView
import com.themind.game.core.model.PlayerIntent
import com.themind.game.core.model.PlayerPublicInfo
import com.themind.game.core.model.WireEnvelope
import io.ktor.client.HttpClient
import io.ktor.client.engine.cio.CIO
import io.ktor.client.plugins.websocket.DefaultClientWebSocketSession
import io.ktor.client.plugins.websocket.WebSockets
import io.ktor.client.plugins.websocket.webSocketSession
import io.ktor.websocket.Frame
import io.ktor.websocket.close
import io.ktor.websocket.readText
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File
import java.io.InputStream
import java.util.concurrent.CopyOnWriteArrayList

/**
 * Deterministic in-memory engine implementing the frozen [GameEngineContract], so the LAN layer is
 * tested independently of Claude #1's rules engine. Records every dispatched intent.
 */
class FakeGameEngine : GameEngineContract {
    private val lock = Any()
    private val _stateVersion = MutableStateFlow(0L)
    override val stateVersion: StateFlow<Long> = _stateVersion.asStateFlow()
    private val _currentPhase = MutableStateFlow(GamePhase.LOBBY)
    override val currentPhase: StateFlow<GamePhase> = _currentPhase.asStateFlow()
    private val _events = MutableSharedFlow<GameEvent>(extraBufferCapacity = 64)
    override val events: SharedFlow<GameEvent> = _events.asSharedFlow()

    val dispatched = CopyOnWriteArrayList<PlayerIntent>()
    val connectionChanges = CopyOnWriteArrayList<Pair<String, Boolean>>()

    private var roomCode = ""
    private val players = mutableListOf<PlayerPublicInfo>()
    private val hands = mutableMapOf<String, MutableList<Int>>()
    private val pile = mutableListOf<PlayedCardRecord>()
    var blindMode = false

    /** Hands dealt on StartGame, in seating order. */
    var scriptedHands: List<List<Int>> = listOf(listOf(5, 40), listOf(12, 77), listOf(3, 90), listOf(55, 61))

    override fun initLobby(hostPlayerId: String, hostName: String, roomCode: String) = synchronized(lock) {
        this.roomCode = roomCode
        players.clear()
        hands.clear()
        pile.clear()
        players += PlayerPublicInfo(id = hostPlayerId, name = hostName, isHost = true)
        hands[hostPlayerId] = mutableListOf()
        _currentPhase.value = GamePhase.LOBBY
        bump()
    }

    override fun dispatch(intent: PlayerIntent) = synchronized(lock) {
        dispatched += intent
        when (intent) {
            is PlayerIntent.JoinPlayer -> {
                if (_currentPhase.value == GamePhase.LOBBY && players.size < GameRules.MAX_PLAYERS) {
                    players += PlayerPublicInfo(id = intent.playerId, name = intent.name, isAi = intent.isAi)
                    hands[intent.playerId] = mutableListOf()
                    _events.tryEmit(GameEvent.PlayerJoined(intent.name))
                    bump()
                }
            }
            is PlayerIntent.RemovePlayer -> {
                players.removeAll { it.id == intent.playerId && !it.isHost }
                hands.remove(intent.playerId)
                bump()
            }
            is PlayerIntent.StartGame -> {
                players.forEachIndexed { i, p ->
                    hands[p.id] = scriptedHands[i % scriptedHands.size].sorted().toMutableList()
                    players[i] = p.copy(cardCount = hands[p.id]!!.size)
                }
                _currentPhase.value = GamePhase.PLAYING
                bump()
            }
            is PlayerIntent.PlayLowestCard -> {
                val hand = hands[intent.playerId]
                if (_currentPhase.value == GamePhase.PLAYING && hand != null && hand.isNotEmpty()) {
                    val value = hand.removeAt(0)
                    val player = players.first { it.id == intent.playerId }
                    pile += PlayedCardRecord(value, player.id, player.name, 0L, wasFaceDown = blindMode)
                    players.replaceAll { it.copy(cardCount = hands[it.id]?.size ?: 0) }
                    _events.tryEmit(GameEvent.CardPlayed(value, player.id, player.name, blindMode))
                    bump()
                }
            }
            is PlayerIntent.UpdatePlayerName -> {
                players.replaceAll { if (it.id == intent.playerId) it.copy(name = intent.name) else it }
                bump()
            }
            else -> bump()
        }
    }

    override fun tick(deltaMs: Long) = Unit

    override fun projectForPlayer(playerId: String): PlayerGameView = synchronized(lock) {
        PlayerGameView(
            localPlayerId = playerId,
            roomCode = roomCode,
            phase = _currentPhase.value,
            isBlindMode = blindMode,
            myHand = hands[playerId]?.toList().orEmpty(),
            centerPile = pile.map { if (it.wasFaceDown) it.copy(value = 0) else it },
            players = players.toList(),
            cardsRemainingInLevel = hands.values.sumOf { it.size }
        )
    }

    override fun allPlayerIds(): List<String> = synchronized(lock) { players.map { it.id } }

    override fun setPlayerConnected(playerId: String, connected: Boolean) = synchronized(lock) {
        connectionChanges += playerId to connected
        players.replaceAll { if (it.id == playerId) it.copy(isConnected = connected) else it }
        bump()
    }

    fun handOf(playerId: String): List<Int> = synchronized(lock) { hands[playerId]?.toList().orEmpty() }

    fun emit(event: GameEvent) {
        _events.tryEmit(event)
    }

    private fun bump() {
        _stateVersion.value = _stateVersion.value + 1
    }
}

/** Serves the real `src/main/assets/web` folder so tests exercise the shipped companion files. */
object FileWebAssetSource : WebAssetSource {
    val root: File = listOf(File("src/main/assets/web"), File("app/src/main/assets/web"))
        .firstOrNull { it.isDirectory }
        ?: error("Cannot locate src/main/assets/web from ${File(".").absolutePath}")

    override fun open(relativePath: String): InputStream? =
        File(root, relativePath).takeIf { it.isFile }?.inputStream()
}

/**
 * Raw WebSocket peer that speaks the wire protocol exactly like the browser companion does,
 * so tests can send arbitrary (including malicious) frames.
 */
class RawGuest private constructor(
    private val http: HttpClient,
    val session: DefaultClientWebSocketSession,
    scope: CoroutineScope
) {
    val inbox = Channel<WireEnvelope>(Channel.UNLIMITED)
    val received = CopyOnWriteArrayList<WireEnvelope>()

    init {
        scope.launch(Dispatchers.IO) {
            runCatching {
                for (frame in session.incoming) {
                    if (frame is Frame.Text) {
                        val envelope = MindJson.codec.decodeFromString(WireEnvelope.serializer(), frame.readText())
                        received += envelope
                        inbox.send(envelope)
                    }
                }
            }
            inbox.close()
        }
    }

    suspend fun sendIntent(intent: PlayerIntent) = sendRaw(
        MindJson.codec.encodeToString(WireEnvelope.serializer(), WireEnvelope.ClientIntent(intent))
    )

    suspend fun sendRaw(text: String) {
        session.send(Frame.Text(text))
    }

    /** Next envelope matching [predicate], skipping others (heartbeats, intermediate states). */
    suspend fun <T : WireEnvelope> await(
        type: Class<T>,
        timeoutMs: Long = 5_000,
        predicate: (T) -> Boolean = { true }
    ): T = withTimeout(timeoutMs) {
        while (true) {
            val next = inbox.receive()
            if (type.isInstance(next)) {
                val typed = type.cast(next)
                if (predicate(typed)) return@withTimeout typed
            }
        }
        @Suppress("UNREACHABLE_CODE")
        error("unreachable")
    }

    suspend fun awaitState(timeoutMs: Long = 5_000, predicate: (PlayerGameView) -> Boolean = { true }): PlayerGameView =
        await(WireEnvelope.ServerState::class.java, timeoutMs) { predicate(it.view) }.view

    suspend fun awaitClosed(timeoutMs: Long = 5_000): Boolean = withTimeoutOrNull(timeoutMs) {
        while (inbox.receiveCatching().isSuccess) Unit
        true
    } ?: false

    suspend fun close() {
        runCatching { session.close() }
        runCatching { http.close() }
    }

    companion object {
        suspend fun connect(port: Int, query: String, scope: CoroutineScope): RawGuest {
            val http = HttpClient(CIO) { install(WebSockets) }
            val session = http.webSocketSession("ws://127.0.0.1:$port/ws?$query")
            return RawGuest(http, session, scope)
        }
    }
}

suspend fun eventually(timeoutMs: Long = 5_000, stepMs: Long = 20, condition: () -> Boolean) {
    withTimeout(timeoutMs) {
        while (!condition()) delay(stepMs)
    }
}
