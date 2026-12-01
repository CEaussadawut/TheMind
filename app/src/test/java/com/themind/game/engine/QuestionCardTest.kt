package com.themind.game.engine

import com.themind.game.core.model.AiPersonality
import com.themind.game.core.model.GameEvent
import com.themind.game.core.model.GamePhase
import com.themind.game.core.model.GameRules
import com.themind.game.core.model.LevelReward
import com.themind.game.core.model.MindJson
import com.themind.game.core.model.PlayerGameView
import com.themind.game.core.model.PlayerIntent
import com.themind.game.core.model.WireEnvelope
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Question cards: a token that lets the players break the silence once and ask each other anything. */
class QuestionCardTest {

    private fun EngineHarness.ask(id: String) = engine.dispatch(PlayerIntent.AskQuestion(id))

    @Test
    fun `question cards fill every level without a star or life, only when two humans can talk`() {
        val withQuestions = (1..12).map { GameRules.rewardForLevel(it, questionCards = true) }
        assertEquals(
            listOf(
                LevelReward.QUESTION, LevelReward.SHURIKEN, LevelReward.LIFE, LevelReward.QUESTION,
                LevelReward.SHURIKEN, LevelReward.LIFE, LevelReward.QUESTION, LevelReward.SHURIKEN,
                LevelReward.LIFE, LevelReward.QUESTION, LevelReward.QUESTION, LevelReward.QUESTION
            ),
            withQuestions
        )
        assertTrue((1..12).none { GameRules.rewardForLevel(it, questionCards = false) == LevelReward.QUESTION })

        EngineHarness(humans = 1, aiMinds = listOf(AiPersonality.ZEN, AiPersonality.ORACLE)).use { h ->
            assertFalse("AI Minds cannot answer questions", h.view().questionsEnabled)
            assertEquals(LevelReward.NONE, h.view().nextLevelReward)
            h.clearLevelPerfectly()
            assertEquals(listOf(GameEvent.LevelCleared(1, LevelReward.NONE)), h.eventsOf<GameEvent.LevelCleared>())
            h.ack()
            h.concentrate()
            h.ask("p1")
            assertEquals(GamePhase.PLAYING, h.phase)
        }
        EngineHarness(humans = 2).use { h ->
            assertTrue(h.view().questionsEnabled)
            assertEquals(1, h.view().questions)
            assertEquals(3, h.view().maxQuestions)
            assertEquals(LevelReward.QUESTION, h.view().nextLevelReward)
        }
    }

    @Test
    fun `asking pauses the whole table until any human resumes`() {
        EngineHarness(humans = 2, aiMinds = listOf(AiPersonality.IMPULSIVE)).use { h ->
            h.concentrate()
            h.rig("p1" to listOf(40, 80), "p2" to listOf(60), "ai1" to listOf(5))
            h.tick(300)
            h.ask("p2")

            var view = h.view()
            assertEquals(GamePhase.QUESTION, view.phase)
            assertEquals(0, view.questions)
            assertEquals("Bea", view.questionAskedByName)
            assertFalse(view.canAskQuestion)
            assertEquals(listOf(GameEvent.QuestionAsked("Bea", 0)), h.eventsOf<GameEvent.QuestionAsked>())

            h.tick(30_000)
            h.play("p1")
            view = h.view()
            assertTrue("no cards and no AI moves while the table talks", view.centerPile.isEmpty())
            assertEquals("the clock is frozen", 300L, view.silenceDurationMs)

            h.ack("ai1")
            assertEquals(GamePhase.QUESTION, h.phase)
            h.ack("p1")
            view = h.view()
            assertEquals(GamePhase.PLAYING, view.phase)
            assertNull(view.questionAskedByName)
            assertEquals("everyone recounts after talking", 0L, view.silenceDurationMs)
            assertEquals("nothing is discarded", 4, view.cardsRemainingInLevel)
        }
    }

    @Test
    fun `question cards need the playing phase, a human asker and cards left`() {
        EngineHarness(humans = 2, aiMinds = listOf(AiPersonality.ZEN)).use { h ->
            h.ask("p1")
            assertEquals("not during concentration", 1, h.view().questions)
            h.concentrate()
            h.ask("ai1")
            assertEquals("AI Minds never ask", 1, h.view().questions)
            h.ask("p1")
            assertEquals(GamePhase.QUESTION, h.phase)
            h.ack("p2")
            h.ask("p2")
            assertEquals("none left", GamePhase.PLAYING, h.phase)
        }
    }

    @Test
    fun `stock caps at three, survives Blind Mode and resets on a new run`() {
        EngineHarness(humans = 4).use { h ->
            repeat(8) { index ->
                h.clearLevelPerfectly()
                if (index < 7) h.ack()
            }
            assertEquals(3, h.view().questions)
            assertTrue(h.eventsOf<GameEvent.InfoToast>().any { "question cards" in it.message })
            h.engine.dispatch(PlayerIntent.ContinueIntoBlindMode("p1"))
            assertEquals(3, h.view().questions)
            h.engine.dispatch(PlayerIntent.RestartGame("p1"))
            assertEquals(1, h.view().questions)
        }
    }

    @Test
    fun `question intents, events and views cross the LAN wire intact`() {
        val intent: WireEnvelope = WireEnvelope.ClientIntent(PlayerIntent.AskQuestion("lan-1"))
        val event: WireEnvelope = WireEnvelope.ServerEvent(GameEvent.QuestionAsked("Nova", 2))
        val view: WireEnvelope = WireEnvelope.ServerState(
            PlayerGameView(phase = GamePhase.QUESTION, questions = 2, questionsEnabled = true, questionAskedByName = "Nova")
        )
        for (envelope in listOf(intent, event, view)) {
            val json = MindJson.codec.encodeToString(WireEnvelope.serializer(), envelope)
            assertEquals(envelope, MindJson.codec.decodeFromString(WireEnvelope.serializer(), json))
        }
        val json = MindJson.codec.encodeToString(WireEnvelope.serializer(), intent)
        assertTrue(json, "\"ask_question\"" in json)
    }
}
