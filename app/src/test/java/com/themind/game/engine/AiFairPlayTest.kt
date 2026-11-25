package com.themind.game.engine

import com.themind.game.core.model.AiPersonality
import com.themind.game.core.model.GameEvent
import com.themind.game.core.model.GamePhase
import com.themind.game.core.model.GameRules
import com.themind.game.engine.AiMindCoordinator.Companion.baseWaitMs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** AI Minds seated in a real engine: they act on their own, at a human pace, without peeking. */
class AiFairPlayTest {

    private fun EngineHarness.aiTension(id: String = "ai1"): Float =
        view().players.first { it.id == id }.focusTension

    @Test
    fun `solo practice AI plays its lowest card after a gap-paced silence`() {
        EngineHarness(humans = 1, aiMinds = listOf(AiPersonality.STEADY)).use { h ->
            h.concentrate()
            h.rig("p1" to listOf(90), "ai1" to listOf(6))
            val elapsed = h.tickUntil(20_000) { h.view().centerPile.isNotEmpty() }

            assertEquals(6, h.view().centerPile.single().value)
            assertEquals("ai1", h.view().centerPile.single().playedByPlayerId)
            assertEquals(baseWaitMs(6).toDouble(), elapsed.toDouble(), baseWaitMs(6) * 0.05)
            assertEquals(listOf(90), h.hand("p1"))

            h.tick(30_000)
            assertEquals(listOf(90), h.hand("p1"))
            h.play("p1")
            assertEquals(GamePhase.LEVEL_COMPLETE, h.phase)
        }
    }

    @Test
    fun `AI never peeks - its timing is identical whatever the human holds`() {
        fun aiPlayTime(humanCard: Int): Long = EngineHarness(seed = 77, humans = 1, aiMinds = listOf(AiPersonality.ZEN)).use { h ->
            h.concentrate()
            h.rig("p1" to listOf(humanCard), "ai1" to listOf(40))
            h.tickUntil(30_000) { h.view().centerPile.isNotEmpty() }
        }
        val reference = aiPlayTime(99)
        assertEquals(reference, aiPlayTime(7))
        assertEquals(reference, aiPlayTime(41))
        assertEquals(reference, aiPlayTime(1))
    }

    @Test
    fun `AI focus tell ramps during the final stretch, caps at 0_95 and resets after the play`() {
        EngineHarness(humans = 1, aiMinds = listOf(AiPersonality.ZEN)).use { h ->
            h.concentrate()
            h.rig("p1" to listOf(99), "ai1" to listOf(30))
            val samples = mutableListOf<Float>()
            h.tickUntil(30_000, step = 20) {
                samples += h.aiTension()
                h.view().centerPile.isNotEmpty()
            }
            val beforePlay = samples.dropLast(1)
            assertTrue(beforePlay.take(100).all { it == 0f })
            assertTrue(beforePlay.all { it <= AiMindCoordinator.MAX_FOCUS_TENSION })
            assertTrue(beforePlay.last() > 0.85f)
            val rampStart = beforePlay.indexOfFirst { it > 0f }
            assertTrue((beforePlay.size - rampStart) * 20L <= AiMindCoordinator.FOCUS_RAMP_MS + 20)
            assertEquals(0f, h.aiTension())
        }
    }

    @Test
    fun `a table of AI minds clears a level in ascending order`() {
        EngineHarness(
            seed = 5,
            humans = 1,
            aiMinds = listOf(AiPersonality.STEADY, AiPersonality.ZEN, AiPersonality.ORACLE)
        ).use { h ->
            h.concentrate()
            h.rig("p1" to emptyList(), "ai1" to listOf(12, 55), "ai2" to listOf(30, 78), "ai3" to listOf(41, 90))
            h.tickUntil(120_000, step = 33) { h.phase == GamePhase.LEVEL_COMPLETE }
            val pile = h.view().centerPile
            assertEquals(listOf(12, 30, 41, 55, 78, 90), pile.map { it.value })
            assertEquals(listOf("ai1", "ai2", "ai3", "ai1", "ai2", "ai3"), pile.map { it.playedByPlayerId })
            assertTrue(h.eventsOf<GameEvent.MistakeTriggered>().isEmpty())
        }
    }

    @Test
    fun `AI recounts from a card a human just played`() {
        EngineHarness(humans = 1, aiMinds = listOf(AiPersonality.STEADY)).use { h ->
            h.concentrate()
            h.rig("p1" to listOf(30, 95), "ai1" to listOf(33))
            h.tick(1_000)
            h.play("p1")
            val elapsed = h.tickUntil(20_000) { h.view().centerPile.size == 2 }
            assertEquals(baseWaitMs(3).toDouble(), elapsed.toDouble(), baseWaitMs(3) * 0.05)
            assertEquals(33, h.view().centerPile.last().value)
        }
    }

    @Test
    fun `AI resumes calmly after a mistake is acknowledged`() {
        EngineHarness(humans = 1, aiMinds = listOf(AiPersonality.CAUTIOUS)).use { h ->
            h.concentrate()
            h.rig("p1" to listOf(50, 99), "ai1" to listOf(20, 70))
            h.play("p1")
            assertEquals(GamePhase.MISTAKE_REVEAL, h.phase)
            h.tick(10_000)
            assertEquals(listOf(70), h.hand("ai1"))
            assertEquals(0f, h.aiTension())
            h.ack()
            val elapsed = h.tickUntil(20_000) { h.view().centerPile.size == 2 }
            assertTrue(elapsed > baseWaitMs(20))
            assertEquals(70, h.view().centerPile.last().value)
        }
    }

    @Test
    fun `AI minds join the orb after a human and complete the ritual`() {
        EngineHarness(humans = 2, aiMinds = listOf(AiPersonality.CHAOS)).use { h ->
            h.touch("p1")
            assertFalse(h.view().players.first { it.id == "ai1" }.isTouchingTable)
            h.tick(AiMindCoordinator.TOUCH_FOLLOW_MIN_MS - 10)
            assertFalse(h.view().players.first { it.id == "ai1" }.isTouchingTable)
            h.tick(AiMindCoordinator.TOUCH_FOLLOW_MAX_MS)
            assertTrue(h.view().players.first { it.id == "ai1" }.isTouchingTable)
            assertEquals(0f, h.view().concentrationProgress)
            h.touch("p2")
            h.tick(GameRules.CONCENTRATION_HOLD_MS)
            assertEquals(GamePhase.PLAYING, h.phase)
        }
        EngineHarness(humans = 1, aiMinds = listOf(AiPersonality.ZEN, AiPersonality.ORACLE)).use { h ->
            h.touch("p1")
            assertTrue(h.view().players.filter { it.isAi }.all { it.isTouchingTable })
            h.tick(GameRules.CONCENTRATION_HOLD_MS)
            assertEquals(GamePhase.PLAYING, h.phase)
        }
    }

    @Test
    fun `AI minds agree to a throwing star when their cards are far away`() {
        EngineHarness(humans = 1, aiMinds = listOf(AiPersonality.ZEN, AiPersonality.CAUTIOUS)).use { h ->
            h.concentrate()
            h.rig("p1" to listOf(50, 60), "ai1" to listOf(80, 90), "ai2" to listOf(85, 95))
            h.propose("p1")
            h.tick(AiMindCoordinator.SHURIKEN_VOTE_MIN_DELAY_MS - 10)
            assertEquals(GamePhase.SHURIKEN_VOTE, h.phase)
            h.tickUntil(AiMindCoordinator.SHURIKEN_VOTE_MAX_DELAY_MS) { h.phase == GamePhase.PLAYING }
            assertEquals(0, h.view().shurikens)
            assertEquals(listOf(50, 80, 85), h.eventsOf<GameEvent.ShurikenExecuted>().single().summary.discardedLowestCards.map { it.value })
        }
    }

    @Test
    fun `an AI holding an imminent card occasionally declines the throwing star`() {
        var declined = 0
        var agreed = 0
        repeat(40) { seed ->
            EngineHarness(seed = seed, humans = 1, aiMinds = listOf(AiPersonality.IMPULSIVE)).use { h ->
                h.concentrate()
                h.rig("p1" to listOf(50), "ai1" to listOf(2))
                h.propose("p1")
                h.tickUntil(AiMindCoordinator.SHURIKEN_VOTE_MAX_DELAY_MS + 50) { h.phase != GamePhase.SHURIKEN_VOTE }
                if (h.eventsOf<GameEvent.ShurikenCancelled>().singleOrNull()?.byPlayerName == "Impulsive") declined++
                if (h.eventsOf<GameEvent.ShurikenExecuted>().isNotEmpty()) agreed++
            }
        }
        assertEquals(40, declined + agreed)
        assertTrue(declined > 0)
        assertTrue(agreed > 0)
    }

    @Test
    fun `AI plays face down in blind mode and its value stays hidden`() {
        EngineHarness(humans = 1, blind = true, aiMinds = listOf(AiPersonality.ZEN)).use { h ->
            h.concentrate()
            h.rig("p1" to listOf(80), "ai1" to listOf(15))
            h.tickUntil(20_000) { h.view().centerPile.isNotEmpty() }
            val record = h.view().centerPile.single()
            assertTrue(record.wasFaceDown)
            assertEquals(TheMindEngine.HIDDEN_CARD_VALUE, record.value)
            assertEquals(GameEvent.CardPlayed(0, "ai1", "Zen", true), h.eventsOf<GameEvent.CardPlayed>().single())
            assertTrue(h.hand("ai1").isEmpty())
        }
    }
}
