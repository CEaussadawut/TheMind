package com.themind.game.engine

import com.themind.game.core.model.GameEvent
import com.themind.game.core.model.GamePhase
import com.themind.game.core.model.GameRules
import com.themind.game.core.model.PlayerIntent
import com.themind.game.core.model.VoteState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.util.Collections
import java.util.concurrent.CountDownLatch
import java.util.concurrent.CyclicBarrier
import kotlin.concurrent.thread
import kotlin.random.Random

/**
 * Offline 2-Player Same-Phone mode: two humans (`local-p1` bottom seat, `local-p2` top seat)
 * share one engine with no network and no AI, exactly as the split tabletop screen wires it.
 */
class OfflineTwoPlayerModeTest {

    private val p1 = "local-p1"
    private val p2 = "local-p2"
    private var now = 0L
    private lateinit var engine: TheMindEngine
    private val events = Collections.synchronizedList(mutableListOf<GameEvent>())
    private lateinit var scope: CoroutineScope

    @Before
    fun setUp() {
        events.clear()
        scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        engine = TheMindEngine(clock = { now }, random = Random(2026))
        scope.launch(start = CoroutineStart.UNDISPATCHED) { engine.events.collect { events += it } }
        engine.initLobby(p1, "North", "LOCAL")
        engine.dispatch(PlayerIntent.JoinPlayer(p2, "South", isAi = false))
        engine.dispatch(PlayerIntent.StartGame(p1))
    }

    @After
    fun tearDown() = scope.cancel()

    private fun tick(ms: Long) {
        now += ms
        engine.tick(ms)
    }

    private fun bothHold() {
        engine.dispatch(PlayerIntent.SetTableTouch(p1, true))
        engine.dispatch(PlayerIntent.SetTableTouch(p2, true))
        tick(GameRules.CONCENTRATION_HOLD_MS)
    }

    @Test
    fun `two local humans seat with no AI and the official two player setup`() {
        val view = engine.projectForPlayer(p1)
        assertEquals(GamePhase.CONCENTRATING, view.phase)
        assertEquals(listOf(p1, p2), engine.allPlayerIds())
        assertTrue(view.players.none { it.isAi })
        assertEquals(12, view.maxLevel)
        assertEquals(2, view.lives)
        assertEquals(1, view.shurikens)
    }

    @Test
    fun `both thumbs held simultaneously complete the concentration ritual`() {
        engine.dispatch(PlayerIntent.SetTableTouch(p1, true))
        tick(1_000)
        assertEquals(0f, engine.projectForPlayer(p1).concentrationProgress)

        val barrier = CyclicBarrier(2)
        listOf(p1, p2).map { id ->
            thread {
                barrier.await()
                engine.dispatch(PlayerIntent.SetTableTouch(id, true))
            }
        }.forEach { it.join(5_000) }

        val view = engine.projectForPlayer(p2)
        assertTrue(view.players.all { it.isTouchingTable })
        tick(GameRules.CONCENTRATION_HOLD_MS)
        assertEquals(GamePhase.PLAYING, engine.currentPhase.value)
        assertEquals(listOf(GameEvent.ConcentrationSynced(1)), events.filterIsInstance<GameEvent.ConcentrationSynced>())
    }

    @Test
    fun `each seat projection shows only its own hand`() {
        bothHold()
        repeat(4) {
            playPerfectly()
            engine.dispatch(PlayerIntent.AcknowledgeOverlay(p2))
            bothHold()
        }
        val bottom = engine.projectForPlayer(p1)
        val top = engine.projectForPlayer(p2)
        assertEquals(5, bottom.level)
        assertEquals(5, bottom.myHand.size)
        assertEquals(5, top.myHand.size)
        assertTrue(bottom.myHand.intersect(top.myHand.toSet()).isEmpty())
        assertEquals(bottom.myHand.sorted(), bottom.myHand)
        assertEquals(top.copy(localPlayerId = p1, myHand = bottom.myHand), bottom)
        assertEquals(listOf(5, 5), bottom.players.map { it.cardCount })
    }

    @Test
    fun `simultaneous plays from both seats resolve atomically in either order`() {
        repeat(25) { round ->
            if (round > 0) {
                tearDown()
                setUp()
            }
            bothHold()
            engine.overrideHandsForTesting(mapOf(p1 to listOf(10, 70), p2 to listOf(20, 80)))
            val start = CountDownLatch(1)
            listOf(p1, p2).map { id ->
                thread {
                    start.await()
                    engine.dispatch(PlayerIntent.PlayLowestCard(id))
                }
            }.also { start.countDown() }.forEach { it.join(5_000) }

            val view = engine.projectForPlayer(p1)
            val pile = view.centerPile.map { it.value }
            if (pile == listOf(10, 20)) {
                assertEquals(GamePhase.PLAYING, view.phase)
                assertEquals(2, view.lives)
                assertEquals(listOf(70), view.myHand)
                assertEquals(listOf(80), engine.projectForPlayer(p2).myHand)
            } else {
                // Top seat landed first: bottom seat's 10 is a mistake and is discarded.
                assertEquals(listOf(20), pile)
                assertEquals(GamePhase.MISTAKE_REVEAL, view.phase)
                assertEquals(1, view.lives)
                assertEquals(listOf(10), view.lastMistake?.discardedLowerCards?.map { it.value })
                assertEquals(listOf(70), view.myHand)
            }
        }
    }

    @Test
    fun `two human throwing star needs both seats and either can decline`() {
        bothHold()
        engine.overrideHandsForTesting(mapOf(p1 to listOf(33, 66), p2 to listOf(44, 88)))

        engine.dispatch(PlayerIntent.ProposeShuriken(p2))
        assertEquals(GamePhase.SHURIKEN_VOTE, engine.currentPhase.value)
        assertEquals("South", engine.projectForPlayer(p1).shurikenProposedByName)
        assertEquals(VoteState.PENDING, engine.projectForPlayer(p1).localPlayer?.shurikenVote)
        engine.dispatch(PlayerIntent.VoteShuriken(p1, false))
        assertEquals(GamePhase.PLAYING, engine.currentPhase.value)
        assertEquals(listOf(GameEvent.ShurikenCancelled("North")), events.filterIsInstance<GameEvent.ShurikenCancelled>())
        assertEquals(1, engine.projectForPlayer(p1).shurikens)

        engine.dispatch(PlayerIntent.ProposeShuriken(p1))
        tick(5_000)
        assertEquals(GamePhase.SHURIKEN_VOTE, engine.currentPhase.value)
        engine.dispatch(PlayerIntent.VoteShuriken(p2, true))
        assertEquals(GamePhase.PLAYING, engine.currentPhase.value)
        assertEquals(0, engine.projectForPlayer(p1).shurikens)
        assertEquals(listOf(66), engine.projectForPlayer(p1).myHand)
        assertEquals(listOf(88), engine.projectForPlayer(p2).myHand)
        assertEquals(listOf(33, 44), events.filterIsInstance<GameEvent.ShurikenExecuted>().single().summary.discardedLowestCards.map { it.value })
    }

    @Test
    fun `two humans can clear the full twelve level campaign offline`() {
        repeat(12) { index ->
            bothHold()
            playPerfectly()
            if (index < 11) engine.dispatch(PlayerIntent.AcknowledgeOverlay(if (index % 2 == 0) p1 else p2))
        }
        assertEquals(GamePhase.VICTORY, engine.currentPhase.value)
        assertEquals(12, events.filterIsInstance<GameEvent.LevelCleared>().size)
        assertFalse(events.any { it is GameEvent.MistakeTriggered })
    }

    private fun playPerfectly() {
        val owners = listOf(p1, p2).flatMap { id -> engine.projectForPlayer(id).myHand.map { it to id } }.sortedBy { it.first }
        owners.forEach { (_, id) -> engine.dispatch(PlayerIntent.PlayLowestCard(id)) }
    }
}
