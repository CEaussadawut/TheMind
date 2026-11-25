package com.themind.game.network

import com.themind.game.core.contract.ConnectionStatus
import com.themind.game.core.model.GameEvent
import com.themind.game.core.model.MindJson
import com.themind.game.core.model.PlayerGameView
import com.themind.game.core.model.PlayerIntent
import com.themind.game.core.model.WireEnvelope
import io.ktor.client.HttpClient
import io.ktor.client.engine.cio.CIO
import io.ktor.client.plugins.websocket.DefaultClientWebSocketSession
import io.ktor.client.plugins.websocket.WebSockets
import io.ktor.client.plugins.websocket.webSocketSession
import io.ktor.http.URLProtocol
import io.ktor.http.encodedPath
import io.ktor.websocket.CloseReason
import io.ktor.websocket.Frame
import io.ktor.websocket.close
import io.ktor.websocket.readText
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import java.io.IOException

/**
 * Native Ktor CIO WebSocket guest that joins a host phone's LAN table.
 *
 * Handshake: connect to `ws://host:port/ws?name=&code=[&playerId=]`, then wait (bounded) for
 * [WireEnvelope.Welcome] or [WireEnvelope.ErrorNotice]. Afterwards a background reader streams
 * [PlayerGameView]s and [GameEvent]s into [Listener]. If the socket drops unexpectedly the client
 * transparently reconnects with its assigned `playerId` so the host keeps the seat.
 */
internal class LanGuestClient(
    private val scope: CoroutineScope,
    private val listener: Listener,
    private val handshakeTimeoutMs: Long = 8_000L,
    private val reconnectDelaysMs: List<Long> = listOf(800L, 1_500L, 2_500L, 4_000L, 6_000L, 8_000L)
) {

    interface Listener {
        fun onPlayerId(playerId: String) {}
        fun onState(view: PlayerGameView) {}
        fun onEvent(event: GameEvent) {}
        fun onNotice(message: String) {}
        fun onConnectionChanged(status: ConnectionStatus, error: String?) {}
    }

    data class Joined(val playerId: String, val roomCode: String, val hostName: String)

    /** The host answered the handshake with an [WireEnvelope.ErrorNotice] (wrong code, room full…). */
    class JoinRefusedException(message: String) : Exception(message)

    private val http: HttpClient = HttpClient(CIO) {
        install(WebSockets) {
            pingIntervalMillis = 15_000L
            maxFrameSize = 512L * 1024L
        }
        engine {
            requestTimeout = 0L
            endpoint.connectTimeout = 5_000L
            endpoint.connectAttempts = 1
        }
    }

    @Volatile
    private var session: DefaultClientWebSocketSession? = null

    @Volatile
    private var closedByUser = false

    private var readerJob: Job? = null
    private var target: LanEndpoint? = null
    private var playerName: String = "Guest"
    private var roomCode: String = ""

    @Volatile
    var playerId: String? = null
        private set

    val isConnected: Boolean
        get() = session != null

    suspend fun connect(endpoint: LanEndpoint, playerName: String, roomCode: String): Result<Joined> {
        this.target = endpoint
        this.playerName = playerName
        this.roomCode = roomCode
        closedByUser = false
        return openSession(resumeId = null)
    }

    /** Sends [intent] to the host; returns false when there is no live socket. */
    suspend fun send(intent: PlayerIntent): Boolean {
        val ws = session ?: return false
        return try {
            ws.send(Frame.Text(MindJson.codec.encodeToString(WireEnvelope.serializer(), WireEnvelope.ClientIntent(intent))))
            true
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            LanLog.w("Failed to send intent", e)
            false
        }
    }

    suspend fun close() {
        closedByUser = true
        readerJob?.cancel()
        readerJob = null
        val ws = session
        session = null
        if (ws != null) {
            runCatching {
                withTimeoutOrNull(500L) { ws.close(CloseReason(CloseReason.Codes.NORMAL, "Leaving the table")) }
            }
        }
        runCatching { http.close() }
    }

    private suspend fun openSession(resumeId: String?): Result<Joined> {
        val target = target ?: return Result.failure(IllegalStateException("No endpoint"))
        var pending: DefaultClientWebSocketSession? = null
        return try {
            val (live, joined) = withTimeout(handshakeTimeoutMs) {
                val opened = http.webSocketSession {
                    url {
                        protocol = URLProtocol.WS
                        host = target.host
                        port = target.port
                        encodedPath = "/ws"
                        parameters.append("name", playerName)
                        if (roomCode.isNotBlank()) parameters.append("code", roomCode)
                        if (resumeId != null) parameters.append("playerId", resumeId)
                    }
                }
                pending = opened
                opened to awaitWelcome(opened)
            }
            session = live
            playerId = joined.playerId
            listener.onPlayerId(joined.playerId)
            readerJob = scope.launch { readLoop(live) }
            Result.success(joined)
        } catch (e: TimeoutCancellationException) {
            pending?.let { runCatching { it.cancel() } }
            Result.failure(IOException("Host did not answer within ${handshakeTimeoutMs / 1000}s"))
        } catch (e: CancellationException) {
            pending?.let { runCatching { it.cancel() } }
            throw e
        } catch (e: Throwable) {
            pending?.let { runCatching { it.cancel() } }
            Result.failure(e)
        }
    }

    private suspend fun awaitWelcome(ws: DefaultClientWebSocketSession): Joined {
        while (true) {
            val frame = ws.incoming.receive()
            if (frame !is Frame.Text) continue
            when (val envelope = decode(frame.readText())) {
                is WireEnvelope.Welcome -> return Joined(envelope.assignedPlayerId, envelope.roomCode, envelope.hostName)
                is WireEnvelope.ErrorNotice -> throw JoinRefusedException(envelope.message)
                is WireEnvelope.ServerState -> listener.onState(envelope.view)
                else -> Unit
            }
        }
    }

    private suspend fun readLoop(ws: DefaultClientWebSocketSession) {
        try {
            for (frame in ws.incoming) {
                if (frame !is Frame.Text) continue
                when (val envelope = decode(frame.readText())) {
                    is WireEnvelope.ServerState -> listener.onState(envelope.view)
                    is WireEnvelope.ServerEvent -> listener.onEvent(envelope.event)
                    is WireEnvelope.ErrorNotice -> listener.onNotice(envelope.message)
                    is WireEnvelope.Welcome -> {
                        playerId = envelope.assignedPlayerId
                        listener.onPlayerId(envelope.assignedPlayerId)
                    }
                    is WireEnvelope.Heartbeat, is WireEnvelope.ClientIntent, null -> Unit
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            LanLog.w("Host socket ended", e)
        }
        if (session === ws) session = null
        if (!closedByUser) reconnect()
    }

    private suspend fun reconnect() {
        val resumeId = playerId
        listener.onConnectionChanged(ConnectionStatus.RECONNECTING, "Connection to host lost — reconnecting…")
        for (backoff in reconnectDelaysMs) {
            delay(backoff)
            if (closedByUser) return
            val result = openSession(resumeId)
            if (result.isSuccess) {
                listener.onConnectionChanged(ConnectionStatus.CONNECTED, null)
                return
            }
            val error = result.exceptionOrNull()
            if (error is JoinRefusedException) {
                listener.onConnectionChanged(ConnectionStatus.ERROR, error.message)
                return
            }
        }
        if (!closedByUser) {
            listener.onConnectionChanged(ConnectionStatus.ERROR, "Lost connection to the host")
        }
    }

    private fun decode(text: String): WireEnvelope? =
        runCatching { MindJson.codec.decodeFromString(WireEnvelope.serializer(), text) }
            .onFailure { LanLog.w("Undecodable frame from host", it) }
            .getOrNull()
}
