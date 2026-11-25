package com.themind.game.network

import com.themind.game.core.contract.GameEngineContract
import com.themind.game.core.model.GameEvent
import com.themind.game.core.model.GamePhase
import com.themind.game.core.model.GameRules
import com.themind.game.core.model.MindJson
import com.themind.game.core.model.PlayerIntent
import com.themind.game.core.model.WireEnvelope
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.Application
import io.ktor.server.application.ApplicationCall
import io.ktor.server.application.install
import io.ktor.server.cio.CIO
import io.ktor.server.cio.CIOApplicationEngine
import io.ktor.server.engine.EmbeddedServer
import io.ktor.server.engine.applicationEnvironment
import io.ktor.server.engine.connector
import io.ktor.server.engine.embeddedServer
import io.ktor.server.response.header
import io.ktor.server.response.respondOutputStream
import io.ktor.server.response.respondText
import io.ktor.server.routing.get
import io.ktor.server.routing.routing
import io.ktor.server.websocket.DefaultWebSocketServerSession
import io.ktor.server.websocket.WebSockets
import io.ktor.server.websocket.webSocket
import io.ktor.websocket.CloseReason
import io.ktor.websocket.Frame
import io.ktor.websocket.close
import io.ktor.websocket.readText
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.selects.select
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.io.IOException
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

/**
 * Embedded Ktor CIO HTTP + WebSocket server that turns the host phone into the authoritative
 * LAN table.
 *
 * - Serves the Mobile Web Companion (`/`, `/style.css`, `/app.js`, `/art/{file}`) and `/health`.
 * - Seats guests on `/ws?name=&code=&playerId=` and relays their intents into [engine] after
 *   [GuestIntentGuard] verification.
 * - Fans out a personalised [WireEnvelope.ServerState] per guest (each socket only ever sees its
 *   own hand) plus every [GameEvent] as [WireEnvelope.ServerEvent].
 *
 * Every guest has a dedicated writer coroutine fed by non-blocking channels, so one slow phone can
 * never stall the engine or the other players. State pushes are conflated: the projection is
 * computed at send time, so a burst of engine revisions collapses into one up-to-date frame.
 */
internal class LanHostServer(
    private val engine: GameEngineContract,
    private val hostName: String,
    private val roomCode: String,
    private val assets: WebAssetSource,
    private val onGuestCountChanged: (Int) -> Unit = {},
    private val config: Config = Config()
) {

    data class Config(
        val minStateIntervalMs: Long = 40L,
        val heartbeatIntervalMs: Long = 5_000L,
        val lobbyReconnectGraceMs: Long = 15_000L,
        val pingPeriodMs: Long = 15_000L,
        val socketTimeoutMs: Long = 30_000L,
        val maxIntentsPerSecond: Int = 40
    )

    private class GuestLink(
        val playerId: String,
        val session: DefaultWebSocketServerSession,
        val remoteAddress: String
    ) {
        val stateSignal = Channel<Unit>(Channel.CONFLATED)
        val events = Channel<GameEvent>(capacity = 128, onBufferOverflow = BufferOverflow.DROP_OLDEST)
        val control = Channel<WireEnvelope>(capacity = 32, onBufferOverflow = BufferOverflow.DROP_OLDEST)
        var lastStateJson: String? = null
        var lastStateSentAt: Long = 0L
        var intentWindowStart: Long = 0L
        var intentsInWindow: Int = 0

        fun closeChannels() {
            stateSignal.close()
            events.close()
            control.close()
        }
    }

    private sealed class Admission {
        data class Seated(val playerId: String, val resumed: Boolean) : Admission()
        data class Refused(val message: String) : Admission()
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val guests = ConcurrentHashMap<String, GuestLink>()

    /** Every seat this server has issued -> last known remote address (for safe reconnects). */
    private val guestSeats = ConcurrentHashMap<String, String>()
    private val lobbyEvictions = ConcurrentHashMap<String, Job>()
    private val admissionMutex = Mutex()

    @Volatile
    private var server: EmbeddedServer<CIOApplicationEngine, CIOApplicationEngine.Configuration>? = null

    @Volatile
    private var running = false

    @Volatile
    var boundPort: Int = -1
        private set

    val connectedGuestCount: Int
        get() = guests.size

    fun connectedGuestIds(): Set<String> = guests.keys.toSet()

    /**
     * Binds to [preferredPort], retrying `preferredPort + 1 .. + maxExtraPorts` when busy.
     * Pass `0` for an ephemeral port (tests). Returns the actually bound port.
     */
    suspend fun start(preferredPort: Int, maxExtraPorts: Int = 5): Int = withContext(Dispatchers.IO) {
        check(server == null) { "Server already started" }
        val candidates = if (preferredPort == 0) {
            listOf(0)
        } else {
            (preferredPort..preferredPort + maxExtraPorts).filter { it in 1..65535 }
        }
        var lastError: Throwable? = null
        for (candidate in candidates) {
            if (candidate != 0 && !isPortFree(candidate)) {
                lastError = IOException("Port $candidate is busy")
                continue
            }
            // Equivalent to embeddedServer(CIO, host = "0.0.0.0", port = candidate) plus SO_REUSEADDR,
            // so re-hosting right after a session keeps port 8080 despite lingering TIME_WAIT sockets.
            val srv = embeddedServer(
                factory = CIO,
                environment = applicationEnvironment { },
                configure = {
                    connector {
                        host = "0.0.0.0"
                        port = candidate
                    }
                    reuseAddress = true
                },
                module = { mindModule() }
            )
            try {
                srv.start(wait = false)
                val actual = srv.engine.resolvedConnectors().firstOrNull()?.port ?: candidate
                server = srv
                boundPort = actual
                running = true
                startBroadcasters()
                LanLog.d("LAN table listening on 0.0.0.0:$actual (room $roomCode)")
                return@withContext actual
            } catch (e: CancellationException) {
                runCatching { srv.stop(0L, 0L) }
                throw e
            } catch (e: Throwable) {
                lastError = e
                LanLog.w("Port $candidate unavailable", e)
                runCatching { srv.stop(0L, 0L) }
            }
        }
        throw IOException(
            "Could not open a LAN port in $preferredPort..${preferredPort + maxExtraPorts}",
            lastError
        )
    }

    suspend fun stop() {
        if (!running && server == null) return
        running = false
        val links = guests.values.toList()
        guests.clear()
        links.forEach { link ->
            runCatching {
                withTimeoutOrNull(300L) {
                    link.session.close(CloseReason(CloseReason.Codes.GOING_AWAY, "Host closed the table"))
                }
            }
            link.closeChannels()
        }
        lobbyEvictions.values.forEach { it.cancel() }
        lobbyEvictions.clear()
        scope.cancel()
        val srv = server
        server = null
        boundPort = -1
        if (srv != null) {
            withContext(Dispatchers.IO) { runCatching { srv.stop(250L, 500L) } }
        }
        onGuestCountChanged(0)
    }

    // ---------------------------------------------------------------------------------------------
    // HTTP + WebSocket module
    // ---------------------------------------------------------------------------------------------

    private fun Application.mindModule() {
        install(WebSockets) {
            pingPeriodMillis = config.pingPeriodMs
            timeoutMillis = config.socketTimeoutMs
            maxFrameSize = MAX_FRAME_BYTES
            masking = false
        }
        routing {
            get("/") { serveAsset(call, "index.html", WebAssets.HTML, NO_CACHE) }
            get("/index.html") { serveAsset(call, "index.html", WebAssets.HTML, NO_CACHE) }
            get("/style.css") { serveAsset(call, "style.css", WebAssets.CSS, NO_CACHE) }
            get("/app.js") { serveAsset(call, "app.js", WebAssets.JS, NO_CACHE) }
            get("/art/{filename}") {
                val name = WebAssets.sanitizeArtName(call.parameters["filename"])
                if (name == null) {
                    call.respondText("Not found", status = HttpStatusCode.NotFound)
                } else {
                    serveAsset(call, "art/$name", WebAssets.contentTypeForArt(name), ART_CACHE)
                }
            }
            get("/health") {
                call.response.header(HttpHeaders.CacheControl, NO_CACHE)
                call.respondText(healthJson(), ContentType.Application.Json)
            }
            get("/favicon.ico") { call.respondText("", status = HttpStatusCode.NoContent) }
            webSocket("/ws") { handleGuest(this) }
        }
    }

    private suspend fun serveAsset(call: ApplicationCall, path: String, type: ContentType, cacheControl: String) {
        val stream = withContext(Dispatchers.IO) { assets.open(path) }
        if (stream == null) {
            call.respondText("Not found", status = HttpStatusCode.NotFound)
            return
        }
        call.response.header(HttpHeaders.CacheControl, cacheControl)
        call.response.header("X-Content-Type-Options", "nosniff")
        call.respondOutputStream(type) {
            stream.use { input -> input.copyTo(this, bufferSize = 32 * 1024) }
        }
    }

    private fun healthJson(): String = buildJsonObject {
        put("ok", true)
        put("roomCode", roomCode)
        put("hostName", hostName)
        put("phase", runCatching { engine.currentPhase.value.name }.getOrDefault(GamePhase.LOBBY.name))
        put("players", runCatching { engine.allPlayerIds().size }.getOrDefault(0))
        put("maxPlayers", GameRules.MAX_PLAYERS)
    }.toString()

    // ---------------------------------------------------------------------------------------------
    // Guest lifecycle
    // ---------------------------------------------------------------------------------------------

    private suspend fun handleGuest(session: DefaultWebSocketServerSession) {
        val params = session.call.request.queryParameters
        val name = PlayerNames.sanitize(params["name"])
        val code = params["code"]
        val requestedId = params["playerId"]
        val remote = runCatching { session.call.request.local.remoteAddress }.getOrDefault("?")

        val admission = admit(name, code, requestedId, remote)
        if (admission is Admission.Refused) {
            runCatching {
                session.send(Frame.Text(encode(WireEnvelope.ErrorNotice(admission.message))))
                session.close(CloseReason(CloseReason.Codes.VIOLATED_POLICY, admission.message.take(120)))
            }
            return
        }
        val seat = admission as Admission.Seated
        val playerId = seat.playerId
        val link = GuestLink(playerId, session, remote)

        lobbyEvictions.remove(playerId)?.cancel()
        guestSeats[playerId] = remote
        if (seat.resumed) runCatching { engine.setPlayerConnected(playerId, true) }

        val previous = guests.put(playerId, link)
        if (previous != null && previous !== link) {
            previous.closeChannels()
            scope.launch {
                runCatching {
                    previous.session.close(CloseReason(CloseReason.Codes.NORMAL, "Resumed on a newer connection"))
                }
            }
        }
        onGuestCountChanged(guests.size)
        LanLog.d("Guest $playerId ($name) ${if (seat.resumed) "resumed" else "joined"} from $remote")

        val writer: Job
        try {
            session.send(Frame.Text(encode(WireEnvelope.Welcome(playerId, roomCode, hostName))))
            link.stateSignal.trySend(Unit)
            writer = session.launch { runWriter(link) }
        } catch (e: Throwable) {
            releaseGuest(link)
            if (e is CancellationException) throw e
            return
        }

        try {
            for (frame in session.incoming) {
                if (frame is Frame.Text) handleGuestFrame(link, frame.readText())
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            LanLog.w("Guest $playerId socket error", e)
        } finally {
            writer.cancel()
            releaseGuest(link)
        }
    }

    private suspend fun admit(name: String, code: String?, requestedId: String?, remote: String): Admission =
        admissionMutex.withLock {
            if (!running) return@withLock Admission.Refused("The host is closing the table")
            if (!code.isNullOrBlank() && !code.trim().equals(roomCode.trim(), ignoreCase = true)) {
                return@withLock Admission.Refused("Wrong room code")
            }

            val seated = runCatching { engine.allPlayerIds() }.getOrDefault(emptyList())
            val phase = engine.currentPhase.value

            // 1) Explicit resume of a seated human guest (never the host or an AI Mind): allowed when
            //    the seat is offline, or from the same device as its live socket (page reload).
            val resumeId = requestedId?.trim()?.takeIf { it in seated && isResumableGuestSeat(it) }
            if (resumeId != null) {
                val live = guests[resumeId]
                if (live == null || live.remoteAddress == remote) {
                    return@withLock Admission.Seated(resumeId, resumed = true)
                }
            }

            // 2) Mid-game rescue: the browser lost its stored id but the device is unambiguous.
            if (phase != GamePhase.LOBBY) {
                val sameDevice = guestSeats.entries
                    .filter { (id, address) -> address == remote && id in seated && guests[id] == null }
                    .map { it.key }
                if (sameDevice.size == 1) return@withLock Admission.Seated(sameDevice.first(), resumed = true)
            }

            // 3) Fresh seat: only in the lobby and only while there is room.
            if (phase != GamePhase.LOBBY || seated.size >= GameRules.MAX_PLAYERS) {
                return@withLock Admission.Refused(ROOM_UNAVAILABLE)
            }
            val playerId = "lan-" + UUID.randomUUID().toString().take(8)
            runCatching { engine.dispatch(PlayerIntent.JoinPlayer(playerId, name, isAi = false)) }
            if (playerId !in runCatching { engine.allPlayerIds() }.getOrDefault(emptyList())) {
                return@withLock Admission.Refused(ROOM_UNAVAILABLE)
            }
            guestSeats[playerId] = remote
            Admission.Seated(playerId, resumed = false)
        }

    private fun isResumableGuestSeat(playerId: String): Boolean {
        if (guestSeats.containsKey(playerId)) return true
        val info = runCatching { engine.projectForPlayer(playerId).players.firstOrNull { it.id == playerId } }.getOrNull()
        return info != null && !info.isHost && !info.isAi
    }

    private fun releaseGuest(link: GuestLink) {
        link.closeChannels()
        if (!guests.remove(link.playerId, link)) return
        onGuestCountChanged(guests.size)
        if (!running) return
        LanLog.d("Guest ${link.playerId} disconnected")
        runCatching { engine.setPlayerConnected(link.playerId, false) }
        scheduleLobbyEviction(link.playerId)
    }

    /** Frees a lobby seat if its guest does not come back (e.g. closed the browser tab). */
    private fun scheduleLobbyEviction(playerId: String) {
        lobbyEvictions.remove(playerId)?.cancel()
        val job = scope.launch {
            delay(config.lobbyReconnectGraceMs)
            if (running && guests[playerId] == null && engine.currentPhase.value == GamePhase.LOBBY) {
                runCatching { engine.dispatch(PlayerIntent.RemovePlayer(playerId)) }
                guestSeats.remove(playerId)
                LanLog.d("Freed lobby seat $playerId after grace period")
            }
        }
        lobbyEvictions[playerId] = job
        job.invokeOnCompletion { lobbyEvictions.remove(playerId, job) }
    }

    private fun handleGuestFrame(link: GuestLink, text: String) {
        if (text.length > MAX_FRAME_BYTES) return
        val envelope = runCatching { MindJson.codec.decodeFromString(WireEnvelope.serializer(), text) }.getOrNull()
        when (envelope) {
            is WireEnvelope.ClientIntent -> {
                if (!allowIntent(link)) return
                when (val verdict = GuestIntentGuard.check(envelope.intent, link.playerId, engine.currentPhase.value)) {
                    is GuestIntentGuard.Verdict.Accept -> runCatching { engine.dispatch(verdict.intent) }
                        .onFailure { LanLog.w("Engine rejected ${verdict.intent}", it) }
                    is GuestIntentGuard.Verdict.Reject -> {
                        LanLog.w("Blocked intent from ${link.playerId}: ${verdict.reason}")
                        link.control.trySend(WireEnvelope.ErrorNotice(verdict.reason))
                    }
                }
            }
            is WireEnvelope.Heartbeat -> Unit
            null -> link.control.trySend(WireEnvelope.ErrorNotice("Malformed message"))
            else -> link.control.trySend(WireEnvelope.ErrorNotice("Unsupported message"))
        }
    }

    private fun allowIntent(link: GuestLink): Boolean {
        val now = System.currentTimeMillis()
        if (now - link.intentWindowStart >= 1_000L) {
            link.intentWindowStart = now
            link.intentsInWindow = 0
        }
        link.intentsInWindow++
        return link.intentsInWindow <= config.maxIntentsPerSecond
    }

    private suspend fun runWriter(link: GuestLink) {
        try {
            while (currentCoroutineContext().isActive) {
                select<Unit> {
                    link.control.onReceive { envelope -> sendRaw(link, encode(envelope)) }
                    link.events.onReceive { event -> sendRaw(link, encode(WireEnvelope.ServerEvent(event))) }
                    link.stateSignal.onReceive { sendState(link) }
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Throwable) {
            // Channel closed or socket gone: the reader loop owns cleanup.
        }
    }

    private suspend fun sendState(link: GuestLink) {
        val wait = link.lastStateSentAt + config.minStateIntervalMs - System.currentTimeMillis()
        if (wait > 0) delay(wait)
        val view = engine.projectForPlayer(link.playerId)
        val json = encode(WireEnvelope.ServerState(view))
        link.lastStateSentAt = System.currentTimeMillis()
        if (json == link.lastStateJson) return
        sendRaw(link, json)
        link.lastStateJson = json
    }

    private suspend fun sendRaw(link: GuestLink, json: String) {
        link.session.send(Frame.Text(json))
    }

    private fun startBroadcasters() {
        scope.launch {
            engine.stateVersion.collect {
                guests.values.forEach { it.stateSignal.trySend(Unit) }
            }
        }
        scope.launch {
            engine.events.collect { event ->
                guests.values.forEach { link -> link.events.trySend(WirePrivacy.eventFor(link.playerId, event)) }
            }
        }
        scope.launch {
            while (isActive) {
                delay(config.heartbeatIntervalMs)
                val beat = WireEnvelope.Heartbeat(System.currentTimeMillis())
                guests.values.forEach { it.control.trySend(beat) }
            }
        }
    }

    private fun encode(envelope: WireEnvelope): String =
        MindJson.codec.encodeToString(WireEnvelope.serializer(), envelope)

    private fun isPortFree(port: Int): Boolean = runCatching {
        ServerSocket().use { socket ->
            socket.reuseAddress = true
            socket.bind(InetSocketAddress("0.0.0.0", port))
        }
        true
    }.getOrDefault(false)

    companion object {
        const val ROOM_UNAVAILABLE = "Room is full or already in progress"
        private const val MAX_FRAME_BYTES = 64L * 1024L
        private const val NO_CACHE = "no-cache, no-store, must-revalidate"
        private const val ART_CACHE = "public, max-age=86400"
    }
}
