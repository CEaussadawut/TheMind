package com.themind.game.engine

import com.themind.game.core.model.AiPersonality
import com.themind.game.core.model.BlindRevealEntry
import com.themind.game.core.model.GameEvent
import com.themind.game.core.model.GamePhase
import com.themind.game.core.model.GameRules
import com.themind.game.core.model.LevelReward
import com.themind.game.core.model.MistakeSummary
import com.themind.game.core.model.PlayerIntent
import com.themind.game.core.model.RevealedCard
import com.themind.game.core.model.ShurikenSummary
import com.themind.game.core.model.VoteState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import kotlin.random.Random

class TheMindEngineTest {

    // ================================================================ Setup & dealing

    @Test
    fun `official setup for two, three and four players`() {
        for ((players, maxLevel, lives) in listOf(Triple(2, 12, 2), Triple(3, 10, 3), Triple(4, 8, 4))) {
            EngineHarness(humans = players).use { h ->
                val view = h.view()
                assertEquals(GamePhase.CONCENTRATING, view.phase)
                assertEquals(1, view.level)
                assertEquals(maxLevel, view.maxLevel)
                assertEquals(lives, view.lives)
                assertEquals(1, view.shurikens)
                assertEquals(GameRules.MAX_LIVES, view.maxLives)
                assertEquals(GameRules.MAX_SHURIKENS, view.maxShurikens)
                assertEquals(players, view.totalCardsInLevel)
                assertEquals(players, view.cardsRemainingInLevel)
                h.humanIds.forEach { assertEquals(1, h.hand(it).size) }
            }
        }
    }

    @Test
    fun `game only starts with two to four seated players`() {
        EngineHarness(humans = 1).use { h ->
            assertEquals(GamePhase.LOBBY, h.phase)
            assertFalse(h.view().canStartGame)
        }
        EngineHarness(humans = 4, start = false).use { h ->
            h.engine.dispatch(PlayerIntent.JoinPlayer("p5", "Eve"))
            assertEquals(4, h.engine.allPlayerIds().size)
            h.engine.dispatch(PlayerIntent.StartGame("p1"))
            assertEquals(GamePhase.CONCENTRATING, h.phase)
        }
    }

    @Test
    fun `lobby supports renaming, removing guests and blind toggle but never removes the host`() {
        EngineHarness(humans = 3, start = false).use { h ->
            h.engine.dispatch(PlayerIntent.UpdatePlayerName("p2", "  Nova   Star  "))
            assertEquals("Nova Star", h.view().players.first { it.id == "p2" }.name)
            h.engine.dispatch(PlayerIntent.RemovePlayer("p1"))
            h.engine.dispatch(PlayerIntent.RemovePlayer("p3"))
            assertEquals(listOf("p1", "p2"), h.engine.allPlayerIds())
            assertEquals(2, h.view().lives)
            h.engine.dispatch(PlayerIntent.SetBlindMode(true))
            assertTrue(h.view().isBlindMode)
            assertEquals(listOf("Bea", "Cyd"), h.eventsOf<GameEvent.PlayerJoined>().map { it.playerName })
        }
    }

    @Test
    fun `every level deals level cards per player, unique and strictly ascending`() {
        EngineHarness(humans = 4, seed = 9).use { h ->
            for (level in 1..8) {
                assertEquals(level, h.view().level)
                val all = h.allIds.flatMap { id ->
                    val hand = h.hand(id)
                    assertEquals(level, hand.size)
                    assertEquals(hand.sorted().distinct(), hand)
                    hand
                }
                assertEquals(all.size, all.toSet().size)
                assertTrue(all.all { it in GameRules.MIN_CARD..GameRules.MAX_CARD })
                h.clearLevelPerfectly()
                if (level < 8) h.ack()
            }
            assertEquals(GamePhase.VICTORY, h.phase)
        }
    }

    // ================================================================ Rewards & caps

    @Test
    fun `two player campaign grants exact rewards and caps throwing stars at three`() {
        EngineHarness(humans = 2).use { h ->
            val expectedAfterLevel = listOf(
                2 to 1, 2 to 2, 3 to 2, 3 to 2, 3 to 3, 4 to 3,
                4 to 3, 4 to 3, 5 to 3, 5 to 3, 5 to 3, 5 to 3
            )
            expectedAfterLevel.forEachIndexed { index, (lives, stars) ->
                h.clearLevelPerfectly()
                val view = h.view()
                assertEquals("lives after level ${index + 1}", lives, view.lives)
                assertEquals("stars after level ${index + 1}", stars, view.shurikens)
                if (index < 11) {
                    assertEquals(GamePhase.LEVEL_COMPLETE, h.phase)
                    h.ack()
                }
            }
            assertEquals(GamePhase.VICTORY, h.phase)
            assertEquals(
                listOf(
                    LevelReward.QUESTION, LevelReward.SHURIKEN, LevelReward.LIFE, LevelReward.QUESTION,
                    LevelReward.SHURIKEN, LevelReward.LIFE, LevelReward.NONE, LevelReward.NONE,
                    LevelReward.LIFE, LevelReward.NONE, LevelReward.NONE, LevelReward.NONE
                ),
                h.eventsOf<GameEvent.LevelCleared>().map { it.reward }
            )
            assertEquals((1..12).toList(), h.eventsOf<GameEvent.LevelCleared>().map { it.completedLevel })
            assertEquals(listOf(GameEvent.VictoryAchieved(false, 5)), h.eventsOf<GameEvent.VictoryAchieved>())
            assertTrue(h.eventsOf<GameEvent.InfoToast>().any { "level 8" in it.message })
        }
    }

    @Test
    fun `four player campaign caps lives at five and wins after level eight`() {
        EngineHarness(humans = 4).use { h ->
            val expectedLives = listOf(4, 4, 5, 5, 5, 5, 5, 5)
            expectedLives.forEachIndexed { index, lives ->
                h.clearLevelPerfectly()
                assertEquals("lives after level ${index + 1}", lives, h.view().lives)
                if (index < 7) h.ack()
            }
            assertEquals(GamePhase.VICTORY, h.phase)
            val rewards = h.eventsOf<GameEvent.LevelCleared>().map { it.reward }
            assertEquals(LevelReward.LIFE, rewards[2])
            assertEquals(LevelReward.NONE, rewards[5])
            assertEquals(LevelReward.NONE, rewards[7])
            assertEquals(3, h.view().shurikens)
        }
    }

    @Test
    fun `level complete view reports the reward just earned`() {
        EngineHarness(humans = 3).use { h ->
            h.clearLevelPerfectly()
            assertEquals(LevelReward.QUESTION, h.view().pendingReward)
            h.ack()
            assertEquals(LevelReward.SHURIKEN, h.view().pendingReward)
            h.clearLevelPerfectly()
            assertEquals(GamePhase.LEVEL_COMPLETE, h.phase)
            assertEquals(LevelReward.SHURIKEN, h.view().pendingReward)
            assertEquals(2, h.view().shurikens)
            assertEquals(GameEvent.LevelCleared(2, LevelReward.SHURIKEN), h.eventsOf<GameEvent.LevelCleared>().last())
        }
    }

    // ================================================================ Concentration ritual

    @Test
    fun `concentration accumulates only while every connected human holds and decays twice as fast`() {
        EngineHarness(humans = 2).use { h ->
            h.touch("p1")
            h.tick(500)
            assertEquals(0f, h.view().concentrationProgress)

            h.touch("p2")
            h.tick(700)
            assertEquals(0.5f, h.view().concentrationProgress, 0.0001f)
            assertTrue(h.view().players.all { it.isTouchingTable })

            h.touch("p2", false)
            h.tick(100)
            assertEquals(500f / 1400f, h.view().concentrationProgress, 0.0001f)
            h.tick(400)
            assertEquals(0f, h.view().concentrationProgress)

            h.touch("p2")
            h.tick(1399)
            assertEquals(GamePhase.CONCENTRATING, h.phase)
            h.tick(1)
            assertEquals(GamePhase.PLAYING, h.phase)
            assertEquals(1f, h.view().concentrationProgress)
            assertEquals(listOf(GameEvent.ConcentrationSynced(1)), h.eventsOf<GameEvent.ConcentrationSynced>())
            assertTrue(h.view().players.none { it.isTouchingTable })
        }
    }

    @Test
    fun `a disconnected guest does not block the concentration ritual`() {
        EngineHarness(humans = 3).use { h ->
            h.engine.setPlayerConnected("p3", false)
            h.touch("p1")
            h.touch("p2")
            h.tick(GameRules.CONCENTRATION_HOLD_MS)
            assertEquals(GamePhase.PLAYING, h.phase)
            assertFalse(h.view().players.first { it.id == "p3" }.isConnected)
            assertTrue(h.eventsOf<GameEvent.InfoToast>().any { "Cyd" in it.message })
        }
    }

    @Test
    fun `table touches are ignored outside the ritual`() {
        EngineHarness(humans = 2).use { h ->
            h.concentrate()
            h.touch("p1")
            assertFalse(h.view().players.first { it.id == "p1" }.isTouchingTable)
        }
    }

    // ================================================================ Silent ascending play

    @Test
    fun `ascending play clears the level with every lowest card in order`() {
        EngineHarness(humans = 2).use { h ->
            h.concentrate()
            h.rig("p1" to listOf(30, 10), "p2" to listOf(40, 20))
            assertEquals(listOf(10, 30), h.hand("p1"))
            h.tick(900)
            assertEquals(900L, h.view().silenceDurationMs)

            h.play("p1")
            assertEquals(0L, h.view().silenceDurationMs)
            assertEquals(listOf(30), h.hand("p1"))
            h.play("p2")
            h.play("p1")
            assertEquals(GamePhase.PLAYING, h.phase)
            h.play("p2")

            assertEquals(GamePhase.LEVEL_COMPLETE, h.phase)
            assertEquals(listOf(10, 20, 30, 40), h.view().centerPile.map { it.value })
            assertTrue(h.view().centerPile.none { it.wasFaceDown })
            assertEquals(listOf("p1", "p2", "p1", "p2"), h.view().centerPile.map { it.playedByPlayerId })
            assertEquals(h.now, h.view().centerPile.last().timestampMs)
            assertEquals(2, h.view().lives)
            assertTrue(h.eventsOf<GameEvent.MistakeTriggered>().isEmpty())
            assertEquals(
                listOf(10, 20, 30, 40),
                h.eventsOf<GameEvent.CardPlayed>().map { it.value }
            )
        }
    }

    @Test
    fun `cards cannot be played before concentration or by unknown seats`() {
        EngineHarness(humans = 2).use { h ->
            h.play("p1")
            assertEquals(1, h.hand("p1").size)
            h.concentrate()
            h.play("ghost")
            assertTrue(h.view().centerPile.isEmpty())
        }
    }

    @Test
    fun `next level is dealt only after acknowledging level complete`() {
        EngineHarness(humans = 2).use { h ->
            h.clearLevelPerfectly()
            assertEquals(GamePhase.LEVEL_COMPLETE, h.phase)
            h.tick(5_000)
            assertEquals(GamePhase.LEVEL_COMPLETE, h.phase)
            h.ack()
            val view = h.view()
            assertEquals(2, view.level)
            assertEquals(GamePhase.CONCENTRATING, view.phase)
            assertTrue(view.centerPile.isEmpty())
            assertEquals(0f, view.concentrationProgress)
            assertEquals(0L, view.elapsedLevelMs)
            assertEquals(4, view.totalCardsInLevel)
        }
    }

    // ================================================================ Mistakes

    @Test
    fun `mistake discards every lower card across all hands and costs one life`() {
        EngineHarness(humans = 4).use { h ->
            h.concentrate()
            h.rig("p1" to listOf(50, 90), "p2" to listOf(10, 60), "p3" to listOf(20, 30), "p4" to listOf(70))
            h.play("p1")

            val expected = MistakeSummary(
                playedCard = 50,
                playedByPlayerId = "p1",
                playedByName = "Ada",
                discardedLowerCards = listOf(
                    RevealedCard(10, "p2", "Bea"),
                    RevealedCard(20, "p3", "Cyd"),
                    RevealedCard(30, "p3", "Cyd")
                ),
                livesRemaining = 3
            )
            assertEquals(GamePhase.MISTAKE_REVEAL, h.phase)
            assertEquals(expected, h.view().lastMistake)
            assertEquals(listOf(GameEvent.MistakeTriggered(expected)), h.eventsOf<GameEvent.MistakeTriggered>())
            assertEquals(listOf(90), h.hand("p1"))
            assertEquals(listOf(60), h.hand("p2"))
            assertTrue(h.hand("p3").isEmpty())

            h.play("p2")
            assertEquals(listOf(60), h.hand("p2"))

            h.tick(3_000)
            h.ack()
            assertEquals(GamePhase.PLAYING, h.phase)
            assertNull(h.view().lastMistake)
            assertEquals(0L, h.view().silenceDurationMs)

            h.play("p2")
            h.play("p4")
            h.play("p1")
            assertEquals(GamePhase.LEVEL_COMPLETE, h.phase)
            assertEquals(3, h.view().lives)
        }
    }

    @Test
    fun `mistake on the final cards resolves to level complete after acknowledgement`() {
        EngineHarness(humans = 2).use { h ->
            h.concentrate()
            h.rig("p1" to listOf(40), "p2" to listOf(30))
            h.play("p1")
            assertEquals(GamePhase.MISTAKE_REVEAL, h.phase)
            assertEquals(0, h.view().cardsRemainingInLevel)
            h.ack()
            assertEquals(GamePhase.LEVEL_COMPLETE, h.phase)
            assertEquals(1, h.view().lives)
        }
    }

    @Test
    fun `losing the last life ends the run in defeat`() {
        EngineHarness(humans = 2).use { h ->
            h.concentrate()
            h.rig("p1" to listOf(40, 80), "p2" to listOf(30, 70))
            h.play("p1")
            h.ack()
            h.play("p1")
            assertEquals(GamePhase.DEFEAT, h.phase)
            assertEquals(0, h.view().lives)
            assertEquals(listOf(GameEvent.GameDefeated(1)), h.eventsOf<GameEvent.GameDefeated>())
            assertEquals(0, h.view().lastMistake?.livesRemaining)

            h.play("p2")
            h.ack()
            assertEquals(GamePhase.DEFEAT, h.phase)

            h.engine.dispatch(PlayerIntent.RestartGame("p1"))
            assertEquals(GamePhase.CONCENTRATING, h.phase)
            assertEquals(1, h.view().level)
            assertEquals(2, h.view().lives)
            assertEquals(1, h.view().shurikens)
        }
    }

    @Test
    fun `AI seats and strangers cannot acknowledge overlays`() {
        EngineHarness(humans = 1, aiMinds = listOf(AiPersonality.ZEN)).use { h ->
            h.concentrate()
            h.rig("p1" to listOf(60), "ai1" to listOf(20))
            h.play("p1")
            assertEquals(GamePhase.MISTAKE_REVEAL, h.phase)
            h.ack("ai1")
            h.ack("nobody")
            assertEquals(GamePhase.MISTAKE_REVEAL, h.phase)
            h.ack("p1")
            assertEquals(GamePhase.LEVEL_COMPLETE, h.phase)
        }
    }

    // ================================================================ Throwing Stars

    @Test
    fun `unanimous throwing star discards every player's lowest card`() {
        EngineHarness(humans = 3).use { h ->
            h.clearLevelPerfectly()
            h.ack()
            h.clearLevelPerfectly()
            h.ack()
            assertEquals(2, h.view().shurikens)
            h.concentrate()
            h.rig("p1" to listOf(15, 60, 95), "p2" to listOf(25, 70, 96), "p3" to listOf(35, 80, 97))
            h.tick(4_000)

            h.propose("p2")
            var view = h.view()
            assertEquals(GamePhase.SHURIKEN_VOTE, view.phase)
            assertEquals("Bea", view.shurikenProposedByName)
            assertEquals(
                listOf(VoteState.PENDING, VoteState.AGREED, VoteState.PENDING),
                view.players.map { it.shurikenVote }
            )
            assertEquals(listOf(GameEvent.ShurikenProposed("Bea")), h.eventsOf<GameEvent.ShurikenProposed>())

            h.play("p1")
            h.propose("p1")
            assertEquals(listOf(15, 60, 95), h.hand("p1"))
            h.tick(1_000)
            assertEquals(4_000L, h.view().silenceDurationMs)

            h.vote("p1", true)
            assertEquals(GamePhase.SHURIKEN_VOTE, h.phase)
            h.vote("p3", true)

            view = h.view()
            val expected = ShurikenSummary(
                listOf(RevealedCard(15, "p1", "Ada"), RevealedCard(25, "p2", "Bea"), RevealedCard(35, "p3", "Cyd")),
                shurikensRemaining = 1
            )
            assertEquals(GamePhase.PLAYING, view.phase)
            assertEquals(1, view.shurikens)
            assertEquals(expected, view.lastShuriken)
            assertEquals(listOf(GameEvent.ShurikenExecuted(expected)), h.eventsOf<GameEvent.ShurikenExecuted>())
            assertEquals(listOf(60, 95), h.hand("p1"))
            assertEquals(listOf(70, 96), h.hand("p2"))
            assertEquals(listOf(80, 97), h.hand("p3"))
            assertTrue(view.centerPile.isEmpty())
            assertNull(view.shurikenProposedByName)
            assertEquals(0L, view.silenceDurationMs)
            assertTrue(view.players.all { it.shurikenVote == VoteState.PENDING })
        }
    }

    @Test
    fun `a single decline cancels the throwing star`() {
        EngineHarness(humans = 3).use { h ->
            h.concentrate()
            h.rig("p1" to listOf(11), "p2" to listOf(22), "p3" to listOf(33))
            h.propose("p1")
            h.vote("p2", true)
            h.vote("p3", false)

            val view = h.view()
            assertEquals(GamePhase.PLAYING, view.phase)
            assertEquals(1, view.shurikens)
            assertNull(view.shurikenProposedByName)
            assertTrue(view.players.all { it.shurikenVote == VoteState.PENDING })
            assertEquals(listOf(11), h.hand("p1"))
            assertEquals(listOf(GameEvent.ShurikenCancelled("Cyd")), h.eventsOf<GameEvent.ShurikenCancelled>())
            assertTrue(h.eventsOf<GameEvent.ShurikenExecuted>().isEmpty())
        }
    }

    @Test
    fun `a throwing star that empties every hand completes the level`() {
        EngineHarness(humans = 2).use { h ->
            h.concentrate()
            h.rig("p1" to listOf(5), "p2" to listOf(9))
            h.propose("p1")
            h.vote("p2", true)
            assertEquals(GamePhase.LEVEL_COMPLETE, h.phase)
            assertEquals(0, h.view().shurikens)
            assertEquals(listOf(GameEvent.LevelCleared(1, LevelReward.QUESTION)), h.eventsOf<GameEvent.LevelCleared>())
        }
    }

    @Test
    fun `throwing stars need stars, cards and the playing phase`() {
        EngineHarness(humans = 2).use { h ->
            h.propose("p1")
            assertEquals(GamePhase.CONCENTRATING, h.phase)
            h.concentrate()
            h.rig("p1" to listOf(3, 50), "p2" to listOf(4, 60))
            h.propose("p1")
            h.vote("p2", true)
            assertEquals(0, h.view().shurikens)
            assertFalse(h.view().canProposeShuriken)
            h.propose("p2")
            assertEquals(GamePhase.PLAYING, h.phase)
            h.vote("p1", true)
            assertEquals(GamePhase.PLAYING, h.phase)
        }
    }

    @Test
    fun `disconnected players are not required to agree`() {
        EngineHarness(humans = 3).use { h ->
            h.concentrate()
            h.rig("p1" to listOf(10, 40), "p2" to listOf(20, 50), "p3" to listOf(30, 60))
            h.propose("p1")
            h.vote("p2", true)
            assertEquals(GamePhase.SHURIKEN_VOTE, h.phase)
            h.engine.setPlayerConnected("p3", false)
            assertEquals(GamePhase.PLAYING, h.phase)
            assertEquals(listOf(60), h.hand("p3"))
        }
    }

    // ================================================================ Blind Mode

    @Test
    fun `blind mode plays face down and reveals chronologically with out-of-order penalties`() {
        EngineHarness(humans = 2, blind = true).use { h ->
            assertTrue(h.view().isBlindMode)
            h.concentrate()
            h.rig("p1" to listOf(10, 50), "p2" to listOf(30, 40))
            h.play("p1")
            h.play("p2")
            h.play("p1")

            var view = h.view()
            assertEquals(GamePhase.PLAYING, view.phase)
            assertEquals(listOf(0, 0, 0), view.centerPile.map { it.value })
            assertTrue(view.centerPile.all { it.wasFaceDown })
            assertEquals(listOf("Ada", "Bea", "Ada"), view.centerPile.map { it.playedByName })
            assertTrue(h.eventsOf<GameEvent.CardPlayed>().all { it.value == 0 && it.wasFaceDown })
            assertTrue(h.eventsOf<GameEvent.MistakeTriggered>().isEmpty())
            assertEquals(2, view.lives)

            h.play("p2")
            view = h.view()
            assertEquals(GamePhase.BLIND_REVEAL, view.phase)
            assertEquals(0, view.blindReveal?.revealedCount)
            assertTrue(view.blindReveal!!.entries.all { it.value == 0 && !it.isOutOfOrder })
            assertTrue(view.centerPile.all { it.value == 0 })

            h.ack()
            h.tick(849)
            assertEquals(0, h.view().blindReveal?.revealedCount)
            h.tick(1)
            view = h.view()
            assertEquals(1, view.blindReveal?.revealedCount)
            assertEquals(listOf(10, 0, 0, 0), view.centerPile.map { it.value })

            h.tick(3 * TheMindEngine.BLIND_REVEAL_INTERVAL_MS)
            view = h.view()
            val reveal = view.blindReveal!!
            assertEquals(
                listOf(
                    BlindRevealEntry(10, "Ada", false),
                    BlindRevealEntry(30, "Bea", false),
                    BlindRevealEntry(50, "Ada", false),
                    BlindRevealEntry(40, "Bea", true)
                ),
                reveal.entries
            )
            assertEquals(4, reveal.revealedCount)
            assertEquals(1, reveal.mistakesFound)
            assertEquals(1, reveal.livesRemaining)
            assertEquals(1, view.lives)
            assertEquals(listOf(10, 30, 50, 40), view.centerPile.map { it.value })
            assertEquals(listOf(0, 1, 2, 3), h.eventsOf<GameEvent.BlindCardRevealed>().map { it.index })
            assertEquals(GamePhase.BLIND_REVEAL, h.phase)

            h.ack()
            assertEquals(GamePhase.LEVEL_COMPLETE, h.phase)
            assertEquals(listOf(10, 30, 50, 40), h.view().centerPile.map { it.value })
        }
    }

    @Test
    fun `blind reveal that exhausts every life ends in defeat`() {
        EngineHarness(humans = 2, blind = true).use { h ->
            h.concentrate()
            h.rig("p1" to listOf(90, 95), "p2" to listOf(10, 20))
            h.play("p1")
            h.play("p1")
            h.play("p2")
            h.play("p2")
            h.tick(3 * TheMindEngine.BLIND_REVEAL_INTERVAL_MS)
            assertEquals(GamePhase.BLIND_REVEAL, h.phase)
            assertEquals(1, h.view().lives)
            h.tick(TheMindEngine.BLIND_REVEAL_INTERVAL_MS)
            assertEquals(GamePhase.DEFEAT, h.phase)
            assertEquals(0, h.view().lives)
            assertEquals(listOf(GameEvent.GameDefeated(1)), h.eventsOf<GameEvent.GameDefeated>())
        }
    }

    @Test
    fun `continue into blind mode keeps lives and stars and restarts at level one`() {
        EngineHarness(humans = 4).use { h ->
            repeat(8) { index ->
                h.clearLevelPerfectly()
                if (index < 7) h.ack()
            }
            assertEquals(GamePhase.VICTORY, h.phase)
            assertEquals(5, h.view().lives)
            assertEquals(3, h.view().shurikens)

            h.engine.dispatch(PlayerIntent.ContinueIntoBlindMode("p1"))
            var view = h.view()
            assertEquals(GamePhase.CONCENTRATING, view.phase)
            assertTrue(view.isBlindMode)
            assertEquals(1, view.level)
            assertEquals(5, view.lives)
            assertEquals(3, view.shurikens)
            assertTrue(view.centerPile.isEmpty())

            repeat(8) { index ->
                h.clearLevelPerfectly()
                assertEquals(GamePhase.BLIND_REVEAL, h.phase)
                h.tickUntil(40_000, step = 50) { h.view().blindReveal?.revealedCount == h.view().blindReveal?.entries?.size }
                h.ack()
                if (index < 7) h.ack()
            }
            view = h.view()
            assertEquals(GamePhase.VICTORY, view.phase)
            assertEquals(GameEvent.VictoryAchieved(true, 5), h.eventsOf<GameEvent.VictoryAchieved>().last())

            h.engine.dispatch(PlayerIntent.ReturnToLobby("p1"))
            view = h.view()
            assertEquals(GamePhase.LOBBY, view.phase)
            assertFalse(view.isBlindMode)
            assertEquals(4, view.lives)
            assertTrue(view.myHand.isEmpty())
        }
    }

    @Test
    fun `blind throwing star discards are public and can end the level into a reveal`() {
        EngineHarness(humans = 2, blind = true).use { h ->
            h.concentrate()
            h.rig("p1" to listOf(12, 70), "p2" to listOf(45))
            h.play("p1")
            h.propose("p2")
            h.vote("p1", true)
            assertEquals(
                listOf(RevealedCard(45, "p2", "Bea"), RevealedCard(70, "p1", "Ada")),
                h.view().lastShuriken?.discardedLowestCards
            )
            assertEquals(GamePhase.BLIND_REVEAL, h.phase)
            assertEquals(1, h.view().blindReveal?.entries?.size)
        }
    }

    // ================================================================ Privacy & robustness

    @Test
    fun `projection never leaks another player's hand`() {
        EngineHarness(humans = 4, seed = 3).use { h ->
            h.clearLevelPerfectly()
            h.ack()
            h.clearLevelPerfectly()
            h.ack()
            h.concentrate()

            val hands = h.allIds.associateWith { h.hand(it) }
            assertTrue(hands.values.all { it.size == 3 })
            assertEquals(12, hands.values.flatten().toSet().size)

            val neutral = h.view("p1").copy(localPlayerId = "", myHand = emptyList())
            for (id in h.allIds + "spectator") {
                val view = h.view(id)
                assertEquals(hands[id].orEmpty(), view.myHand)
                assertEquals(neutral, view.copy(localPlayerId = "", myHand = emptyList()))
            }
            assertTrue(h.view("spectator").myHand.isEmpty())
            assertEquals(listOf(3, 3, 3, 3), h.view().players.map { it.cardCount })
        }
    }

    @Test
    fun `return to lobby and restart reset the table`() {
        EngineHarness(humans = 2, blind = false).use { h ->
            h.concentrate()
            h.rig("p1" to listOf(40), "p2" to listOf(30))
            h.play("p1")
            h.engine.dispatch(PlayerIntent.ReturnToLobby("p1"))
            val view = h.view()
            assertEquals(GamePhase.LOBBY, view.phase)
            assertNull(view.lastMistake)
            assertTrue(view.centerPile.isEmpty())
            assertEquals(0, view.cardsRemainingInLevel)
            assertEquals(2, view.lives)
            h.engine.dispatch(PlayerIntent.StartGame("p1"))
            assertEquals(GamePhase.CONCENTRATING, h.phase)
        }
    }

    @Test
    fun `state version increases monotonically with every change`() {
        EngineHarness(humans = 2).use { h ->
            val before = h.engine.stateVersion.value
            h.touch("p1")
            val afterTouch = h.engine.stateVersion.value
            assertTrue(afterTouch > before)
            h.touch("p1")
            assertEquals(afterTouch, h.engine.stateVersion.value)
            h.engine.tick(0)
            assertEquals(afterTouch, h.engine.stateVersion.value)
        }
    }

    @Test
    fun `concurrent intents and ticks never lose or duplicate a card`() {
        repeat(20) { round ->
            EngineHarness(humans = 4, seed = round).use { h ->
                repeat(4) {
                    h.clearLevelPerfectly()
                    h.ack()
                }
                h.concentrate()
                val total = h.view().totalCardsInLevel
                val pool = Executors.newFixedThreadPool(6)
                val start = CountDownLatch(1)
                val rng = Random(round)
                val jobs = (0 until 6).map { worker ->
                    val seed = rng.nextInt()
                    pool.submit {
                        start.await()
                        val local = Random(seed)
                        repeat(200) {
                            val id = h.humanIds[local.nextInt(h.humanIds.size)]
                            when (local.nextInt(6)) {
                                0, 1 -> h.engine.dispatch(PlayerIntent.PlayLowestCard(id))
                                2 -> h.engine.dispatch(PlayerIntent.ProposeShuriken(id))
                                3 -> h.engine.dispatch(PlayerIntent.VoteShuriken(id, local.nextInt(4) != 0))
                                4 -> if (worker == 0 && h.engine.currentPhase.value == GamePhase.MISTAKE_REVEAL) {
                                    h.engine.dispatch(PlayerIntent.AcknowledgeOverlay(id))
                                }
                                else -> {
                                    h.engine.tick(16)
                                    h.engine.projectForPlayer(id)
                                }
                            }
                        }
                    }
                }
                start.countDown()
                jobs.forEach { it.get(10, TimeUnit.SECONDS) }
                pool.shutdown()

                val view = h.view()
                val inHands = h.humanIds.sumOf { h.hand(it).size }
                val mistakes = h.eventsOf<GameEvent.MistakeTriggered>().sumOf { it.summary.discardedLowerCards.size }
                val stars = h.eventsOf<GameEvent.ShurikenExecuted>().sumOf { it.summary.discardedLowestCards.size }
                assertEquals(total, view.centerPile.size + inHands + mistakes + stars)
                assertEquals(inHands, view.cardsRemainingInLevel)
                assertEquals(
                    view.centerPile.size,
                    h.eventsOf<GameEvent.CardPlayed>().size - (1..4).sumOf { it * 4 }
                )
                if (view.phase != GamePhase.DEFEAT) assertTrue(view.lives > 0)
            }
        }
    }
}
