package com.themind.game.network

import android.content.ContextWrapper
import com.themind.game.core.contract.ConnectionStatus
import com.themind.game.core.contract.NetworkRole
import com.themind.game.core.model.GameEvent
import com.themind.game.core.model.GamePhase
import com.themind.game.core.model.PlayerGameView
import com.themind.game.core.model.PlayerIntent
import com.themind.game.core.model.WireEnvelope
import io.ktor.client.HttpClient
import io.ktor.client.engine.cio.CIO
import io.ktor.client.request.get
import io.ktor.client.statement.bodyAsBytes
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpStatusCode
import io.ktor.http.contentType
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.util.concurrent.CopyOnWriteArrayList

/**
 * End-to-end tests over real localhost sockets: embedded Ktor CIO host server <-> Ktor CIO
 * WebSocket guests (native client and raw "browser-like" peers).
 */
class LanProtocolTest {

    private lateinit var engine: FakeGameEngine
    private lateinit var server: LanHostServer
    private lateinit var scope: CoroutineScope
    private val guestCounts = CopyOnWriteArrayList<Int>()
    private var port = -1
    private val cleanup = mutableListOf<suspend () -> Unit>()

    @Before
    fun setUp() = runBlocking<Unit> {
        scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        engine = FakeGameEngine().apply { initLobby(HOST_ID, "Aun", ROOM) }
        server = LanHostServer(
            engine = engine,
            hostName = "Aun",
            roomCode = ROOM,
            assets = FileWebAssetSource,
            onGuestCountChanged = { guestCounts += it },
            config = LanHostServer.Config(lobbyReconnectGraceMs = 400L, heartbeatIntervalMs = 250L)
        )
        port = server.start(0)
    }

    @After
    fun tearDown() = runBlocking<Unit> {
        cleanup.asReversed().forEach { runCatching { it() } }
        server.stop()
        scope.cancel()
    }

    private suspend fun rawGuest(name: String, code: String? = ROOM, playerId: String? = null): RawGuest {
        val query = buildString {
            append("name=").append(java.net.URLEncoder.encode(name, "UTF-8"))
            if (code != null) append("&code=").append(code)
            if (playerId != null) append("&playerId=").append(playerId)
        }
        return RawGuest.connect(port, query, scope).also { guest -> cleanup += { guest.close() } }
    }

    private suspend fun seatedGuest(name: String): Pair<RawGuest, String> {
        val guest = rawGuest(name)
        val welcome = guest.await(WireEnvelope.Welcome::class.java)
        return guest to welcome.assignedPlayerId
    }

    // ---------------------------------------------------------------------------------------------

    @Test
    fun hostStartsClientJoinsPlaysAndImpersonationIsRejected() = runBlocking<Unit> {
        val states = CopyOnWriteArrayList<PlayerGameView>()
        val events = CopyOnWriteArrayList<GameEvent>()
        val notices = CopyOnWriteArrayList<String>()
        val client = LanGuestClient(scope, object : LanGuestClient.Listener {
            override fun onState(view: PlayerGameView) {
                states += view
            }

            override fun onEvent(event: GameEvent) {
                events += event
            }

            override fun onNotice(message: String) {
                notices += message
            }
        })
        cleanup += { client.close() }

        // Client joins -> Welcome with a fresh LAN seat.
        val joined = client.connect(LanEndpoint.parse("http://127.0.0.1:$port/?code=$ROOM"), "Nova", "kira").getOrThrow()
        assertTrue(joined.playerId.matches(Regex("lan-[0-9a-f]{8}")))
        assertEquals(ROOM, joined.roomCode)
        assertEquals("Aun", joined.hostName)
        assertTrue(engine.dispatched.contains(PlayerIntent.JoinPlayer(joined.playerId, "Nova", isAi = false)))

        // ...followed by its own sanitized ServerState.
        eventually { states.any { it.localPlayerId == joined.playerId && it.players.size == 2 } }
        eventually { server.connectedGuestCount == 1 }

        // Host starts the game: the guest only ever sees its own hand.
        engine.dispatch(PlayerIntent.StartGame(HOST_ID))
        eventually { states.lastOrNull()?.phase == GamePhase.PLAYING }
        val playing = states.last()
        assertEquals(engine.handOf(joined.playerId), playing.myHand)
        assertEquals(listOf(12, 77), playing.myHand)
        assertFalse(playing.myHand.any { it in engine.handOf(HOST_ID) })

        // Client plays its lowest card -> host engine receives it -> event fans out.
        assertTrue(client.send(PlayerIntent.PlayLowestCard(joined.playerId)))
        eventually { engine.dispatched.contains(PlayerIntent.PlayLowestCard(joined.playerId)) }
        eventually { events.any { it is GameEvent.CardPlayed && it.value == 12 } }
        eventually { states.last().myHand == listOf(77) }

        // Impersonation: playing the host's card is refused and never reaches the engine.
        val before = engine.dispatched.size
        assertTrue(client.send(PlayerIntent.PlayLowestCard(HOST_ID)))
        eventually { notices.any { it.contains("own seat") } }
        assertEquals(before, engine.dispatched.size)
        assertEquals(listOf(5, 40), engine.handOf(HOST_ID))

        // Host-only intents are refused too.
        assertTrue(client.send(PlayerIntent.StartGame(joined.playerId)))
        assertTrue(client.send(PlayerIntent.SetBlindMode(true)))
        assertTrue(client.send(PlayerIntent.RemovePlayer(HOST_ID)))
        eventually { notices.size >= 4 }
        assertEquals(before, engine.dispatched.size)

        // Clean shutdown.
        client.close()
        eventually { server.connectedGuestCount == 0 }
        eventually { engine.connectionChanges.contains(joined.playerId to false) }
        server.stop()
        assertEquals(-1, server.boundPort)
    }

    @Test
    fun eachGuestReceivesOnlyItsOwnHand() = runBlocking<Unit> {
        val (alice, aliceId) = seatedGuest("Alice")
        val (bob, bobId) = seatedGuest("Bob")
        engine.dispatch(PlayerIntent.StartGame(HOST_ID))

        val aliceView = alice.awaitState { it.phase == GamePhase.PLAYING }
        val bobView = bob.awaitState { it.phase == GamePhase.PLAYING }
        assertEquals(aliceId, aliceView.localPlayerId)
        assertEquals(bobId, bobView.localPlayerId)
        assertEquals(engine.handOf(aliceId), aliceView.myHand)
        assertEquals(engine.handOf(bobId), bobView.myHand)
        assertNotEquals(aliceView.myHand, bobView.myHand)
        assertEquals(3, aliceView.players.size)
        // Other players are only described by public info (card counts).
        assertEquals(2, aliceView.players.first { it.id == bobId }.cardCount)
    }

    @Test
    fun blindModeCardValuesAreHiddenFromOtherGuests() = runBlocking<Unit> {
        val (alice, aliceId) = seatedGuest("Alice")
        val (bob, _) = seatedGuest("Bob")
        engine.blindMode = true
        engine.dispatch(PlayerIntent.StartGame(HOST_ID))
        alice.awaitState { it.phase == GamePhase.PLAYING }

        alice.sendIntent(PlayerIntent.PlayLowestCard(aliceId))

        val bobEvent = bob.await(WireEnvelope.ServerEvent::class.java) { it.event is GameEvent.CardPlayed }.event as GameEvent.CardPlayed
        val aliceEvent = alice.await(WireEnvelope.ServerEvent::class.java) { it.event is GameEvent.CardPlayed }.event as GameEvent.CardPlayed
        assertTrue(bobEvent.wasFaceDown)
        assertEquals(0, bobEvent.value)
        assertEquals(12, aliceEvent.value)
    }

    @Test
    fun guestIntentsAreValidatedAgainstTheAssignedSeat() = runBlocking<Unit> {
        val (guest, guestId) = seatedGuest("Mallory")

        // Raw browser-style JSON exactly as app.js sends it.
        guest.sendRaw("""{"type":"client_intent","intent":{"type":"set_table_touch","playerId":"$HOST_ID","isTouching":true}}""")
        val notice = guest.await(WireEnvelope.ErrorNotice::class.java)
        assertTrue(notice.message.contains("own seat"))

        guest.sendRaw("""{"type":"client_intent","intent":{"type":"set_table_touch","playerId":"$guestId","isTouching":true}}""")
        eventually { engine.dispatched.contains(PlayerIntent.SetTableTouch(guestId, true)) }
        assertFalse(engine.dispatched.any { it is PlayerIntent.SetTableTouch && it.playerId == HOST_ID })

        // Names are sanitized before they reach the engine.
        guest.sendIntent(PlayerIntent.UpdatePlayerName(guestId, "  <b>Eve</b>\u0000  "))
        eventually { engine.dispatched.contains(PlayerIntent.UpdatePlayerName(guestId, "bEve/b")) }

        // Garbage and server-only envelopes are answered with a notice, never crash the socket.
        guest.sendRaw("{not json")
        guest.await(WireEnvelope.ErrorNotice::class.java) { it.message == "Malformed message" }
        guest.sendIntent(PlayerIntent.JoinPlayer("lan-evil", "Evil"))
        guest.await(WireEnvelope.ErrorNotice::class.java) { it.message.contains("assigned by the host") }
        assertFalse(engine.allPlayerIds().contains("lan-evil"))

        // Still connected and served afterwards.
        engine.dispatch(PlayerIntent.UpdatePlayerName(HOST_ID, "Host!"))
        guest.awaitState { view -> view.players.any { it.name == "Host!" } }
    }

    @Test
    fun wrongRoomCodeFullRoomAndGameInProgressAreRefused() = runBlocking<Unit> {
        val wrong = rawGuest("Lost", code = "nope")
        assertEquals("Wrong room code", wrong.await(WireEnvelope.ErrorNotice::class.java).message)
        assertTrue(wrong.awaitClosed())

        // Code is optional and case-insensitive.
        seatedGuest("A")
        val b = rawGuest("B", code = "kira")
        b.await(WireEnvelope.Welcome::class.java)
        val c = rawGuest("C", code = null)
        c.await(WireEnvelope.Welcome::class.java)
        assertEquals(4, engine.allPlayerIds().size)

        val fifth = rawGuest("E")
        assertEquals(LanHostServer.ROOM_UNAVAILABLE, fifth.await(WireEnvelope.ErrorNotice::class.java).message)
        assertTrue(fifth.awaitClosed())

        engine.dispatch(PlayerIntent.RemovePlayer(engine.allPlayerIds().last()))
        engine.dispatch(PlayerIntent.StartGame(HOST_ID))
        val late = rawGuest("Late")
        assertEquals(LanHostServer.ROOM_UNAVAILABLE, late.await(WireEnvelope.ErrorNotice::class.java).message)
        assertEquals(3, engine.allPlayerIds().size)
    }

    @Test
    fun droppedGuestResumesItsSeatMidGame() = runBlocking<Unit> {
        val (first, guestId) = seatedGuest("Nova")
        engine.dispatch(PlayerIntent.StartGame(HOST_ID))
        first.awaitState { it.phase == GamePhase.PLAYING }

        first.close()
        eventually { engine.connectionChanges.contains(guestId to false) }
        eventually { server.connectedGuestCount == 0 }

        val again = rawGuest("Nova", playerId = guestId)
        val welcome = again.await(WireEnvelope.Welcome::class.java)
        assertEquals(guestId, welcome.assignedPlayerId)
        assertEquals(listOf(12, 77), again.awaitState { it.phase == GamePhase.PLAYING }.myHand)
        eventually { engine.connectionChanges.last() == (guestId to true) }
        assertEquals(1, engine.dispatched.count { it is PlayerIntent.JoinPlayer })
    }

    @Test
    fun abandonedLobbySeatIsFreedAfterGracePeriod() = runBlocking<Unit> {
        val (guest, guestId) = seatedGuest("Ghost")
        assertTrue(guestId in engine.allPlayerIds())
        guest.close()
        eventually(timeoutMs = 4_000) { guestId !in engine.allPlayerIds() }
        assertTrue(engine.dispatched.contains(PlayerIntent.RemovePlayer(guestId)))
    }

    @Test
    fun eventsAndHeartbeatsFanOutToEveryGuest() = runBlocking<Unit> {
        val (a, _) = seatedGuest("A")
        val (b, _) = seatedGuest("B")
        engine.emit(GameEvent.InfoToast("Breathe together"))
        assertEquals(GameEvent.InfoToast("Breathe together"), a.await(WireEnvelope.ServerEvent::class.java) { it.event is GameEvent.InfoToast }.event)
        assertEquals(GameEvent.InfoToast("Breathe together"), b.await(WireEnvelope.ServerEvent::class.java) { it.event is GameEvent.InfoToast }.event)
        a.await(WireEnvelope.Heartbeat::class.java)
        b.await(WireEnvelope.Heartbeat::class.java)
        assertEquals(listOf(1, 2), guestCounts.take(2))
    }

    @Test
    fun servesWebCompanionArtAndHealth() = runBlocking<Unit> {
        val http = HttpClient(CIO)
        cleanup += { http.close() }
        val base = "http://127.0.0.1:$port"

        val index = http.get("$base/")
        assertEquals(HttpStatusCode.OK, index.status)
        assertTrue(index.contentType()!!.match(ContentType.Text.Html))
        assertTrue(index.bodyAsText().contains("JOIN THE MIND"))
        assertEquals(index.bodyAsText(), http.get("$base/index.html").bodyAsText())

        val css = http.get("$base/style.css")
        assertTrue(css.contentType()!!.match(ContentType.Text.CSS))
        val js = http.get("$base/app.js")
        assertTrue(js.contentType()!!.match(ContentType.Application.JavaScript))
        assertTrue(js.bodyAsText().contains("client_intent"))

        for (art in ART_FILES) {
            val response = http.get("$base/art/$art")
            assertEquals(art, HttpStatusCode.OK, response.status)
            assertTrue(response.contentType()!!.match(ContentType.Image.JPEG))
            assertArrayEquals(File(FileWebAssetSource.root, "art/$art").readBytes(), response.bodyAsBytes())
        }

        // Path traversal and unknown files are rejected.
        assertEquals(HttpStatusCode.NotFound, http.get("$base/art/..%2Fapp.js").status)
        assertEquals(HttpStatusCode.NotFound, http.get("$base/art/..%2F..%2Fbuild.gradle.kts").status)
        assertEquals(HttpStatusCode.NotFound, http.get("$base/art/secret.txt").status)
        assertEquals(HttpStatusCode.NotFound, http.get("$base/art/missing.jpg").status)

        val health = Json.parseToJsonElement(http.get("$base/health").bodyAsText()).jsonObject
        assertTrue(health["ok"]!!.jsonPrimitive.boolean)
        assertEquals(ROOM, health["roomCode"]!!.jsonPrimitive.content)
        assertEquals("Aun", health["hostName"]!!.jsonPrimitive.content)
        assertEquals("LOBBY", health["phase"]!!.jsonPrimitive.content)
    }

    @Test
    fun busyPortFallsBackToNextPort() = runBlocking<Unit> {
        val blocker = ServerSocket()
        blocker.reuseAddress = false
        blocker.bind(InetSocketAddress("0.0.0.0", 0))
        val busyPort = blocker.localPort
        val fallback = LanHostServer(FakeGameEngine().apply { initLobby("h", "H", "MIND") }, "H", "MIND", FileWebAssetSource)
        try {
            val bound = fallback.start(busyPort)
            assertTrue("bound $bound for busy $busyPort", bound in (busyPort + 1)..(busyPort + 5))
        } finally {
            fallback.stop()
            blocker.close()
        }
    }

    @Test
    fun managerHostsAndJoinsThroughTheFrozenContract() = runBlocking<Unit> {
        val hostManager = LanMultiplayerManager(ContextWrapper(null)).apply {
            webAssets = FileWebAssetSource
            addressResolver = { "127.0.0.1" }
        }
        val guestManager = LanMultiplayerManager(ContextWrapper(null))
        val hostEngine = FakeGameEngine().apply { initLobby(HOST_ID, "Aun", "NOVA") }
        cleanup += { guestManager.stopAll() }
        cleanup += { hostManager.stopAll() }

        val info = hostManager.startHost("Aun", "NOVA", hostEngine, port = 0).getOrThrow()
        assertEquals(NetworkRole.HOST, hostManager.role.value)
        assertEquals(ConnectionStatus.CONNECTED, hostManager.status.value)
        assertEquals("http://127.0.0.1:${info.port}/?code=NOVA", info.joinUrl)
        assertEquals("ws://127.0.0.1:${info.port}/ws", info.wsUrl)
        assertEquals(0, info.connectedGuests)

        val playerId = guestManager.joinRoom(info.joinUrl, port = 8080, playerName = "Kai", roomCode = "nova").getOrThrow()
        assertEquals(NetworkRole.CLIENT, guestManager.role.value)
        assertEquals(ConnectionStatus.CONNECTED, guestManager.status.value)
        assertEquals(playerId, guestManager.localClientPlayerId.value)
        eventually { guestManager.remoteView.value?.localPlayerId == playerId }
        eventually { hostManager.hostInfo.value?.connectedGuests == 1 }

        hostEngine.dispatch(PlayerIntent.StartGame(HOST_ID))
        eventually { guestManager.remoteView.value?.phase == GamePhase.PLAYING }
        guestManager.sendIntent(PlayerIntent.PlayLowestCard(playerId))
        eventually { hostEngine.dispatched.contains(PlayerIntent.PlayLowestCard(playerId)) }

        // Host-side sendIntent routes straight into its own engine.
        hostManager.sendIntent(PlayerIntent.PlayLowestCard(HOST_ID))
        assertEquals(listOf(40), hostEngine.handOf(HOST_ID))

        guestManager.stopAll()
        assertEquals(NetworkRole.NONE, guestManager.role.value)
        assertEquals(ConnectionStatus.IDLE, guestManager.status.value)
        assertNull(guestManager.remoteView.value)
        assertNull(guestManager.localClientPlayerId.value)
        eventually { hostManager.hostInfo.value?.connectedGuests == 0 }

        hostManager.stopAll()
        assertNull(hostManager.hostInfo.value)
        assertEquals(NetworkRole.NONE, hostManager.role.value)
    }

    @Test
    fun managerReportsUnreachableHostAndWrongCode() = runBlocking<Unit> {
        val manager = LanMultiplayerManager(ContextWrapper(null))
        cleanup += { manager.stopAll() }

        val wrongCode = manager.joinRoom("127.0.0.1:$port", playerName = "Kai", roomCode = "ZZZZ")
        assertTrue(wrongCode.isFailure)
        assertEquals(ConnectionStatus.ERROR, manager.status.value)
        assertEquals("Wrong room code", manager.lastError.value)

        val closedPort = ServerSocket(0).use { it.localPort }
        val unreachable = manager.joinRoom("127.0.0.1", port = closedPort, playerName = "Kai")
        assertTrue(unreachable.isFailure)
        assertEquals(ConnectionStatus.ERROR, manager.status.value)
        assertNotNull(manager.lastError.value)
        assertEquals(NetworkRole.NONE, manager.role.value)

        val invalid = manager.joinRoom("   ", playerName = "Kai")
        assertTrue(invalid.isFailure)
    }

    @Test
    fun nativeClientReconnectsAndKeepsItsSeatAfterHostRestart() = runBlocking<Unit> {
        val statuses = CopyOnWriteArrayList<ConnectionStatus>()
        val client = LanGuestClient(
            scope,
            object : LanGuestClient.Listener {
                override fun onConnectionChanged(status: ConnectionStatus, error: String?) {
                    statuses += status
                }
            },
            reconnectDelaysMs = listOf(150L, 300L, 600L, 1_000L)
        )
        cleanup += { client.close() }
        val joined = client.connect(LanEndpoint("127.0.0.1", port), "Nova", ROOM).getOrThrow()
        engine.dispatch(PlayerIntent.StartGame(HOST_ID))

        // Host table goes down and comes back on the same port with the same engine.
        server.stop()
        eventually { ConnectionStatus.RECONNECTING in statuses }
        server = LanHostServer(engine, "Aun", ROOM, FileWebAssetSource)
        // A fresh server instance re-seats the client from its stored playerId.
        assertEquals(port, server.start(port))
        eventually(timeoutMs = 6_000) { statuses.lastOrNull() == ConnectionStatus.CONNECTED }
        assertEquals(joined.playerId, client.playerId)
        assertTrue(client.send(PlayerIntent.PlayLowestCard(joined.playerId)))
        eventually { engine.handOf(joined.playerId) == listOf(77) }
        delay(50)
    }

    companion object {
        const val HOST_ID = "host-1"
        const val ROOM = "KIRA"
        val ART_FILES = listOf(
            "art_title_rabbit.jpg",
            "art_table_backdrop.jpg",
            "art_card_back.jpg",
            "art_life_rabbit.jpg",
            "art_shuriken_card.jpg",
            "art_number_card_bg.jpg"
        )
    }
}
