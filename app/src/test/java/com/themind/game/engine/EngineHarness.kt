package com.themind.game.engine

import com.themind.game.core.model.AiPersonality
import com.themind.game.core.model.GameEvent
import com.themind.game.core.model.GamePhase
import com.themind.game.core.model.GameRules
import com.themind.game.core.model.PlayerGameView
import com.themind.game.core.model.PlayerIntent
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import org.junit.Assert.assertEquals
import org.junit.Assert.fail
import java.util.Collections
import kotlin.random.Random

/**
 * Deterministic test table: seeded deck, fake clock, and a synchronous event recorder.
 * Humans are seated as `p1..pN` (p1 hosts), AI minds as `ai1..aiN`.
 */
internal class EngineHarness(
    seed: Int = 42,
    humans: Int = 2,
    aiMinds: List<AiPersonality> = emptyList(),
    blind: Boolean = false,
    start: Boolean = true
) : AutoCloseable {

    var now = 1_700_000_000_000L
    val engine = TheMindEngine(clock = { now }, random = Random(seed))
    val events: MutableList<GameEvent> = Collections.synchronizedList(mutableListOf())
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)

    val humanIds: List<String> = (1..humans).map { "p$it" }
    val aiIds: List<String> = aiMinds.indices.map { "ai${it + 1}" }
    val allIds: List<String> get() = humanIds + aiIds

    init {
        scope.launch(start = CoroutineStart.UNDISPATCHED) { engine.events.collect { events += it } }
        engine.initLobby("p1", NAMES[0], "MIND")
        humanIds.drop(1).forEachIndexed { i, id -> engine.dispatch(PlayerIntent.JoinPlayer(id, NAMES[i + 1])) }
        aiMinds.forEachIndexed { i, personality ->
            engine.dispatch(PlayerIntent.JoinPlayer(aiIds[i], personality.displayName, isAi = true, aiPersonality = personality))
        }
        if (blind) engine.dispatch(PlayerIntent.SetBlindMode(true))
        if (start) engine.dispatch(PlayerIntent.StartGame("p1"))
    }

    val phase: GamePhase get() = engine.currentPhase.value

    fun view(id: String = "p1"): PlayerGameView = engine.projectForPlayer(id)

    fun hand(id: String): List<Int> = view(id).myHand

    fun tick(ms: Long) {
        now += ms
        engine.tick(ms)
    }

    /** Ticks in [step] slices until [condition] holds; returns the simulated time it took. */
    fun tickUntil(maxMs: Long, step: Long = 10L, condition: () -> Boolean): Long {
        var elapsed = 0L
        while (!condition()) {
            if (elapsed >= maxMs) fail("Condition not met within ${maxMs}ms (phase=$phase)")
            tick(step)
            elapsed += step
        }
        return elapsed
    }

    fun touch(id: String, touching: Boolean = true) = engine.dispatch(PlayerIntent.SetTableTouch(id, touching))

    fun concentrate() {
        humanIds.forEach { touch(it) }
        tick(GameRules.CONCENTRATION_HOLD_MS)
        assertEquals(GamePhase.PLAYING, phase)
    }

    fun rig(vararg hands: Pair<String, List<Int>>) = engine.overrideHandsForTesting(hands.toMap())

    fun play(id: String) = engine.dispatch(PlayerIntent.PlayLowestCard(id))

    fun propose(id: String) = engine.dispatch(PlayerIntent.ProposeShuriken(id))

    fun vote(id: String, agree: Boolean) = engine.dispatch(PlayerIntent.VoteShuriken(id, agree))

    fun ack(id: String = "p1") = engine.dispatch(PlayerIntent.AcknowledgeOverlay(id))

    /** Every card still in play with its owner, in the order a perfect team would play them. */
    fun cardsInOrder(): List<Pair<Int, String>> =
        allIds.flatMap { id -> hand(id).map { it to id } }.sortedBy { it.first }

    fun playLevelPerfectly() = cardsInOrder().forEach { (_, owner) -> play(owner) }

    fun clearLevelPerfectly() {
        concentrate()
        playLevelPerfectly()
    }

    inline fun <reified T : GameEvent> eventsOf(): List<T> = synchronized(events) { events.filterIsInstance<T>() }

    override fun close() = scope.cancel()

    companion object {
        val NAMES = listOf("Ada", "Bea", "Cyd", "Dex")
    }
}
