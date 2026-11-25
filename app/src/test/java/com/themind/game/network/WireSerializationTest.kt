package com.themind.game.network

import com.themind.game.core.model.AiPersonality
import com.themind.game.core.model.BlindRevealEntry
import com.themind.game.core.model.BlindRevealSummary
import com.themind.game.core.model.GameEvent
import com.themind.game.core.model.GamePhase
import com.themind.game.core.model.LevelReward
import com.themind.game.core.model.MindJson
import com.themind.game.core.model.MistakeSummary
import com.themind.game.core.model.PlayedCardRecord
import com.themind.game.core.model.PlayerGameView
import com.themind.game.core.model.PlayerIntent
import com.themind.game.core.model.PlayerPublicInfo
import com.themind.game.core.model.RevealedCard
import com.themind.game.core.model.ShurikenSummary
import com.themind.game.core.model.VoteState
import com.themind.game.core.model.WireEnvelope
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Round-trips every wire variant through [MindJson.codec] and pins the JSON shape the browser
 * companion (`assets/web/app.js`) relies on.
 */
class WireSerializationTest {

    private val codec = MindJson.codec

    private fun roundTrip(envelope: WireEnvelope): WireEnvelope {
        val json = codec.encodeToString(WireEnvelope.serializer(), envelope)
        val decoded = codec.decodeFromString(WireEnvelope.serializer(), json)
        assertEquals(json, envelope, decoded)
        return decoded
    }

    private fun typeOf(json: String, path: String? = null): String {
        var obj = codec.parseToJsonElement(json).jsonObject
        if (path != null) obj = obj[path]!!.jsonObject
        return obj["type"]!!.jsonPrimitive.content
    }

    @Test
    fun everyPlayerIntentRoundTripsWithItsSerialName() {
        val expected = mapOf(
            PlayerIntent.JoinPlayer("p1", "Nova", isAi = true, aiPersonality = AiPersonality.ORACLE) to "join_player",
            PlayerIntent.RemovePlayer("p2") to "remove_player",
            PlayerIntent.UpdatePlayerName("p1", "Kai") to "update_player_name",
            PlayerIntent.SetBlindMode(true) to "set_blind_mode",
            PlayerIntent.StartGame("host") to "start_game",
            PlayerIntent.SetTableTouch("p1", true) to "set_table_touch",
            PlayerIntent.SetFocusTension("p1", 0.75f) to "set_focus_tension",
            PlayerIntent.PlayLowestCard("p1") to "play_lowest_card",
            PlayerIntent.ProposeShuriken("p1") to "propose_shuriken",
            PlayerIntent.VoteShuriken("p1", agree = false) to "vote_shuriken",
            PlayerIntent.AcknowledgeOverlay("p1") to "acknowledge_overlay",
            PlayerIntent.ContinueIntoBlindMode("p1") to "continue_blind_mode",
            PlayerIntent.RestartGame("p1") to "restart_game",
            PlayerIntent.ReturnToLobby("p1") to "return_to_lobby"
        )
        assertEquals(14, expected.size)
        for ((intent, serialName) in expected) {
            val envelope = WireEnvelope.ClientIntent(intent)
            roundTrip(envelope)
            val json = codec.encodeToString(WireEnvelope.serializer(), envelope)
            assertEquals("client_intent", typeOf(json))
            assertEquals(serialName, typeOf(json, "intent"))
        }
    }

    @Test
    fun everyGameEventRoundTrips() {
        val mistake = MistakeSummary(
            playedCard = 42,
            playedByPlayerId = "p1",
            playedByName = "Nova",
            discardedLowerCards = listOf(RevealedCard(17, "p2", "Kai"), RevealedCard(30, "host", "Aun")),
            livesRemaining = 2
        )
        val expected = mapOf(
            GameEvent.PlayerJoined("Nova") to "player_joined",
            GameEvent.ConcentrationSynced(3) to "concentration_synced",
            GameEvent.CardPlayed(42, "p1", "Nova", wasFaceDown = false) to "card_played",
            GameEvent.MistakeTriggered(mistake) to "mistake_triggered",
            GameEvent.ShurikenProposed("Kai") to "shuriken_proposed",
            GameEvent.ShurikenExecuted(ShurikenSummary(listOf(RevealedCard(4, "p1", "Nova")), 0)) to "shuriken_executed",
            GameEvent.ShurikenCancelled("Aun") to "shuriken_cancelled",
            GameEvent.LevelCleared(2, LevelReward.SHURIKEN) to "level_cleared",
            GameEvent.BlindCardRevealed(BlindRevealEntry(55, "Kai", isOutOfOrder = true), 3) to "blind_card_revealed",
            GameEvent.VictoryAchieved(isBlindMode = true, livesRemaining = 1) to "victory_achieved",
            GameEvent.GameDefeated(7) to "game_defeated",
            GameEvent.InfoToast("Breathe") to "info_toast"
        )
        assertEquals(12, expected.size)
        for ((event, serialName) in expected) {
            val envelope = WireEnvelope.ServerEvent(event)
            roundTrip(envelope)
            val json = codec.encodeToString(WireEnvelope.serializer(), envelope)
            assertEquals("server_event", typeOf(json))
            assertEquals(serialName, typeOf(json, "event"))
        }
    }

    @Test
    fun fullyPopulatedPlayerGameViewRoundTrips() {
        val view = PlayerGameView(
            localPlayerId = "lan-1234abcd",
            roomCode = "KIRA",
            phase = GamePhase.BLIND_REVEAL,
            level = 4,
            maxLevel = 10,
            lives = 3,
            shurikens = 2,
            isBlindMode = true,
            myHand = listOf(3, 18, 64),
            centerPile = listOf(PlayedCardRecord(0, "p2", "Kai", 1_700_000_000_000L, wasFaceDown = true)),
            players = listOf(
                PlayerPublicInfo("host", "Aun", isHost = true, cardCount = 2, avatarColorHex = 0xFFE9358A),
                PlayerPublicInfo(
                    "ai-1", "Oracle", isAi = true, aiPersonality = AiPersonality.ORACLE, isConnected = false,
                    isTouchingTable = true, shurikenVote = VoteState.AGREED, focusTension = 0.9f
                )
            ),
            concentrationProgress = 0.5f,
            pendingReward = LevelReward.LIFE,
            lastMistake = MistakeSummary(9, "p2", "Kai", listOf(RevealedCard(5, "host", "Aun")), 2),
            lastShuriken = ShurikenSummary(listOf(RevealedCard(1, "ai-1", "Oracle")), 1),
            blindReveal = BlindRevealSummary(listOf(BlindRevealEntry(12, "Kai", false)), 1, 0, 3),
            shurikenProposedByName = "Kai",
            elapsedLevelMs = 12_345L,
            silenceDurationMs = 4_321L,
            totalCardsInLevel = 12,
            cardsRemainingInLevel = 5
        )
        val decoded = roundTrip(WireEnvelope.ServerState(view)) as WireEnvelope.ServerState
        assertEquals(view, decoded.view)
        // Computed helpers survive (they are derived, not serialized).
        assertEquals(3, decoded.view.myLowestCard)
    }

    @Test
    fun handshakeAndControlEnvelopesRoundTrip() {
        roundTrip(WireEnvelope.Welcome("lan-0badf00d", "KIRA", "Aun"))
        roundTrip(WireEnvelope.ErrorNotice("Room is full or already in progress"))
        roundTrip(WireEnvelope.Heartbeat(1_732_000_000_000L))
        roundTrip(WireEnvelope.ServerState(PlayerGameView()))
        val welcome = codec.encodeToString(WireEnvelope.serializer(), WireEnvelope.Welcome("lan-1", "KIRA", "Aun"))
        assertEquals("""{"type":"welcome","assignedPlayerId":"lan-1","roomCode":"KIRA","hostName":"Aun"}""", welcome)
    }

    @Test
    fun browserCraftedJsonDecodesExactlyLikeAppJsSendsIt() {
        val frames = mapOf(
            """{"type":"client_intent","intent":{"type":"set_table_touch","playerId":"lan-1","isTouching":true}}""" to
                PlayerIntent.SetTableTouch("lan-1", true),
            """{"type":"client_intent","intent":{"type":"set_focus_tension","playerId":"lan-1","tension":0.85}}""" to
                PlayerIntent.SetFocusTension("lan-1", 0.85f),
            """{"type":"client_intent","intent":{"type":"play_lowest_card","playerId":"lan-1"}}""" to
                PlayerIntent.PlayLowestCard("lan-1"),
            """{"type":"client_intent","intent":{"type":"vote_shuriken","playerId":"lan-1","agree":false}}""" to
                PlayerIntent.VoteShuriken("lan-1", false),
            """{"type":"client_intent","intent":{"type":"continue_blind_mode","requesterId":"lan-1"}}""" to
                PlayerIntent.ContinueIntoBlindMode("lan-1"),
            // Unknown extra keys from future clients are ignored.
            """{"type":"client_intent","intent":{"type":"acknowledge_overlay","playerId":"lan-1","extra":1},"v":2}""" to
                PlayerIntent.AcknowledgeOverlay("lan-1")
        )
        for ((json, intent) in frames) {
            val decoded = codec.decodeFromString(WireEnvelope.serializer(), json)
            assertEquals(WireEnvelope.ClientIntent(intent), decoded)
        }
    }

    @Test
    fun webCompanionSpeaksEveryWireTypeTheHostUses() {
        val appJs = FileWebAssetSource.open("app.js")!!.bufferedReader().readText()
        // Every server -> browser envelope and every game event is handled by app.js.
        val serverTypes = listOf("welcome", "server_state", "server_event", "error_notice", "heartbeat")
        val eventTypes = listOf(
            "player_joined", "concentration_synced", "card_played", "mistake_triggered", "shuriken_proposed",
            "shuriken_executed", "shuriken_cancelled", "level_cleared", "blind_card_revealed",
            "victory_achieved", "game_defeated", "info_toast"
        )
        for (type in serverTypes + eventTypes) {
            assertTrue("app.js does not handle '$type'", appJs.contains("case '$type'"))
        }
        // Every intent app.js emits decodes as a real PlayerIntent.
        val emitted = Regex("type: '([a-z_]+)'").findAll(appJs).map { it.groupValues[1] }.toSet() - "client_intent"
        assertTrue(emitted.size >= 10)
        for (type in emitted) {
            val json = """{"type":"client_intent","intent":{"type":"$type","playerId":"p","requesterId":"p","isTouching":true,"tension":0.5,"agree":true,"name":"n","enabled":true}}"""
            val decoded = codec.decodeFromString(WireEnvelope.serializer(), json) as WireEnvelope.ClientIntent
            assertTrue(type, decoded.intent::class.simpleName!!.isNotEmpty())
        }
    }
}
