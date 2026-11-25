package com.themind.game.engine

import com.themind.game.core.model.AiPersonality
import com.themind.game.core.model.PlayedCardRecord
import com.themind.game.engine.AiMindCoordinator.Action
import com.themind.game.engine.AiMindCoordinator.Companion.baseWaitMs
import com.themind.game.engine.AiMindCoordinator.Companion.estimatedStepsCounted
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

class AiMindCoordinatorTest {

    private fun perception(
        personality: AiPersonality = AiPersonality.ZEN,
        hand: List<Int> = listOf(40),
        top: Int = 0,
        othersFloors: List<Int> = listOf(0),
        otherCards: Int = 3,
        silence: Long = 0L,
        blind: Boolean = false,
        id: String = "ai1"
    ) = AiPerception(
        selfId = id,
        personality = personality,
        ownHand = hand,
        faceUpTop = top,
        othersRevealedFloors = othersFloors,
        otherCardsRemaining = otherCards,
        cardsRemainingInLevel = otherCards + hand.size,
        playerCount = 2,
        silenceDurationMs = silence,
        isBlindMode = blind
    )

    private fun coordinator(personality: AiPersonality = AiPersonality.ZEN, seed: Int = 1) =
        AiMindCoordinator(Random(seed)).apply { syncRoster(listOf("ai1" to personality)) }

    private fun plannedWait(c: AiMindCoordinator, p: AiPerception): Long {
        c.recalibrate()
        assertTrue(c.tickPlaying(1, listOf(p)).isEmpty())
        return requireNotNull(c.plannedWaitMs(p.selfId))
    }

    private fun sampleWaits(personality: AiPersonality, gap: Int, otherCards: Int = 3, samples: Int = 400): List<Long> {
        val c = coordinator(personality, seed = 11)
        return List(samples) { plannedWait(c, perception(personality, hand = listOf(gap), otherCards = otherCards)) }
    }

    /** Ticks a single mind until it plays; returns (silence when played, tension history). */
    private fun runUntilPlay(c: AiMindCoordinator, base: AiPerception, step: Long = 10L): Pair<Long, List<Pair<Long, Float>>> {
        var silence = 0L
        val history = mutableListOf<Pair<Long, Float>>()
        while (silence < 30_000L) {
            silence += step
            val actions = c.tickPlaying(step, listOf(base.copy(silenceDurationMs = silence)))
            if (actions.isNotEmpty()) {
                assertEquals(listOf(Action.PlayLowest(base.selfId)), actions)
                return silence to history
            }
            history += silence to c.focusTension(base.selfId)
        }
        throw AssertionError("AI never played")
    }

    // ================================================================ Timing curve

    @Test
    fun `base wait rises with the gap but compresses so high cards never drag`() {
        val waits = (1..100).map { baseWaitMs(it) }
        assertTrue(waits.zipWithNext().all { (a, b) -> b > a })
        assertTrue(baseWaitMs(2) - baseWaitMs(1) in 250L..320L)
        assertTrue(baseWaitMs(90) - baseWaitMs(89) < 120L)
        assertTrue(baseWaitMs(1) in 600L..800L)
        assertTrue(baseWaitMs(99) < 12_000L)
        assertEquals(baseWaitMs(1), baseWaitMs(-5))
    }

    @Test
    fun `internal count estimate inverts the base curve`() {
        for (gap in 1..99) {
            assertTrue("gap $gap", estimatedStepsCounted(baseWaitMs(gap)) in (gap - 1)..gap)
        }
        assertEquals(0, estimatedStepsCounted(100L))
    }

    // ================================================================ Personalities

    @Test
    fun `cautious waits an extra breath and impulsive leans early`() {
        val zen = sampleWaits(AiPersonality.ZEN, gap = 10).average()
        val cautious = sampleWaits(AiPersonality.CAUTIOUS, gap = 10).average()
        val impulsive = sampleWaits(AiPersonality.IMPULSIVE, gap = 10)
        assertEquals(baseWaitMs(10).toDouble(), zen, baseWaitMs(10) * 0.02)
        assertTrue(cautious > zen * 1.22)
        assertTrue(impulsive.average() < zen * 0.80)
        assertTrue(impulsive.average() > zen * 0.65)
        assertTrue("gut instinct", impulsive.any { it < baseWaitMs(10) * 0.78 * 0.80 })
    }

    @Test
    fun `steady keeps a metronomic beat while chaos swings widely`() {
        val steady = sampleWaits(AiPersonality.STEADY, gap = 20)
        val chaos = sampleWaits(AiPersonality.CHAOS, gap = 20)
        assertTrue(steady.all { it % 60L == 0L })
        assertTrue((steady.max() - steady.min()).toDouble() / steady.average() < 0.07)
        assertTrue((chaos.max() - chaos.min()).toDouble() / chaos.average() > 0.6)
        assertTrue(chaos.all { it in (baseWaitMs(20) * 0.6).toLong()..(baseWaitMs(20) * 1.46).toLong() })
    }

    @Test
    fun `oracle reads card density`() {
        val sparse = sampleWaits(AiPersonality.ORACLE, gap = 10, otherCards = 1).average()
        val crowded = sampleWaits(AiPersonality.ORACLE, gap = 10, otherCards = 20).average()
        assertTrue(crowded > sparse * 1.08)
        assertTrue(sparse < baseWaitMs(10))
    }

    @Test
    fun `every personality stays within sane bounds`() {
        for (personality in AiPersonality.entries) {
            for (gap in listOf(1, 2, 5, 30, 99)) {
                sampleWaits(personality, gap, samples = 50).forEach {
                    assertTrue("$personality gap $gap -> $it", it in AiMindCoordinator.MIN_WAIT_MS..AiMindCoordinator.MAX_WAIT_MS)
                }
            }
        }
    }

    // ================================================================ Playing & focus tells

    @Test
    fun `mind plays once its planned silence elapses with a rising focus tell`() {
        val c = coordinator(AiPersonality.ZEN)
        val base = perception(hand = listOf(25, 60))
        val planned = plannedWait(c, base)
        val (playedAt, history) = runUntilPlay(c, base)

        assertTrue(playedAt in planned until planned + 10)
        assertTrue(history.filter { (s, _) -> planned - s > AiMindCoordinator.FOCUS_RAMP_MS }.all { it.second == 0f })
        val ramp = history.filter { (s, _) -> planned - s <= AiMindCoordinator.FOCUS_RAMP_MS }.map { it.second }
        assertTrue(ramp.zipWithNext().all { (a, b) -> b >= a })
        assertTrue(ramp.last() > 0.9f)
        assertTrue(history.all { it.second <= AiMindCoordinator.MAX_FOCUS_TENSION })
        assertEquals(0f, c.focusTension("ai1"))
        assertNull(c.plannedWaitMs("ai1"))
    }

    @Test
    fun `only the most overdue mind acts in a single tick`() {
        val c = AiMindCoordinator(Random(5)).apply {
            syncRoster(listOf("ai1" to AiPersonality.STEADY, "ai2" to AiPersonality.STEADY))
        }
        val first = perception(AiPersonality.STEADY, hand = listOf(10), id = "ai1")
        val second = perception(AiPersonality.STEADY, hand = listOf(30), id = "ai2")
        c.tickPlaying(1, listOf(first, second))
        val actions = c.tickPlaying(10, listOf(first.copy(silenceDurationMs = 20_000), second.copy(silenceDurationMs = 20_000)))
        assertEquals(listOf(Action.PlayLowest("ai1")), actions)
    }

    @Test
    fun `an empty hand never plays and its tell fades`() {
        val c = coordinator()
        assertTrue(c.tickPlaying(50, listOf(perception(hand = emptyList(), silence = 60_000))).isEmpty())
        assertEquals(0f, c.focusTension("ai1"))
    }

    @Test
    fun `revealed throwing star discards prove everyone else is higher`() {
        val c = coordinator(AiPersonality.ZEN)
        val unaware = plannedWait(c, perception(hand = listOf(20), top = 5, othersFloors = listOf(0, 0)))
        val informed = plannedWait(c, perception(hand = listOf(20), top = 5, othersFloors = listOf(30, 45)))
        assertTrue(unaware > baseWaitMs(15) * 0.9)
        assertTrue(informed < baseWaitMs(1) * 1.1)
    }

    @Test
    fun `last mind holding cards lays them down in a calm rhythm`() {
        val wait = plannedWait(coordinator(AiPersonality.ZEN), perception(hand = listOf(99), otherCards = 0, othersFloors = emptyList()))
        assertTrue(wait in 450L..800L)
    }

    @Test
    fun `blind mode estimates face-down cards from silence, never from their hidden value`() {
        fun planAfterHiddenCard(hiddenValue: Int): Long {
            val c = coordinator(AiPersonality.ZEN, seed = 3)
            c.tickPlaying(1, listOf(perception(hand = listOf(35), blind = true)))
            c.onCardPlayed(PlayedCardRecord(hiddenValue, "p1", "Ada", 0L, wasFaceDown = true), baseWaitMs(30))
            c.recalibrate()
            c.tickPlaying(1, listOf(perception(hand = listOf(35), blind = true)))
            return requireNotNull(c.plannedWaitMs("ai1"))
        }
        val honest = planAfterHiddenCard(31)
        assertEquals(honest, planAfterHiddenCard(97))
        assertEquals(honest, planAfterHiddenCard(2))
        assertTrue(honest < baseWaitMs(6) * 1.07)
        assertTrue(honest > baseWaitMs(4) * 0.93)
    }

    @Test
    fun `a mind remembers its own face-down cards exactly`() {
        val c = coordinator(AiPersonality.ZEN)
        c.onCardPlayed(PlayedCardRecord(50, "ai1", "Zen", 0L, wasFaceDown = true), 4_000L)
        val wait = plannedWait(c, perception(hand = listOf(52), blind = true))
        assertTrue(wait < baseWaitMs(2) * 1.07)
    }

    // ================================================================ Concentration ritual

    @Test
    fun `minds follow a human onto the orb after a natural delay`() {
        val c = coordinator()
        assertTrue(c.onHumanTouchChanged(anyHumanTouching = true, allHumansTouching = false).isEmpty())
        assertTrue(c.tickConcentration(AiMindCoordinator.TOUCH_FOLLOW_MIN_MS - 1).isEmpty())
        val touched = (0 until 40).flatMap { c.tickConcentration(10) }
        assertEquals(listOf(Action.SetTouch("ai1", true)), touched)
        assertTrue(c.isTouching("ai1"))

        assertTrue(c.onHumanTouchChanged(anyHumanTouching = false, allHumansTouching = false).isEmpty())
        assertTrue(c.tickConcentration(AiMindCoordinator.RELEASE_FOLLOW_MIN_MS - 1).isEmpty())
        assertEquals(listOf(Action.SetTouch("ai1", false)), c.tickConcentration(AiMindCoordinator.RELEASE_FOLLOW_MAX_MS.toLong()))
    }

    @Test
    fun `minds join instantly when the last human holds`() {
        val c = coordinator()
        assertEquals(
            listOf(Action.SetTouch("ai1", true)),
            c.onHumanTouchChanged(anyHumanTouching = true, allHumansTouching = true)
        )
        assertTrue(c.tickConcentration(1_000).isEmpty())
    }

    // ================================================================ Throwing Star votes

    private fun voteOf(personality: AiPersonality, p: AiPerception, seed: Int): Pair<Long, Action.VoteShuriken> {
        val c = coordinator(personality, seed)
        c.onShurikenVoteStarted("p1")
        var elapsed = 0L
        while (elapsed < 2_000L) {
            elapsed += 10
            val votes = c.tickShurikenVote(10, listOf(p))
            if (votes.isNotEmpty()) return elapsed to votes.single() as Action.VoteShuriken
        }
        throw AssertionError("AI never voted")
    }

    @Test
    fun `minds take a thoughtful pause before voting`() {
        repeat(50) { seed ->
            val (elapsed, _) = voteOf(AiPersonality.ZEN, perception(hand = listOf(60)), seed)
            assertTrue(elapsed in AiMindCoordinator.SHURIKEN_VOTE_MIN_DELAY_MS..(AiMindCoordinator.SHURIKEN_VOTE_MAX_DELAY_MS + 10))
        }
    }

    @Test
    fun `far cards, long silences and empty hands always agree`() {
        for (personality in AiPersonality.entries) {
            repeat(30) { seed ->
                assertTrue(voteOf(personality, perception(personality, hand = listOf(40), top = 20), seed).second.agree)
                assertTrue(voteOf(personality, perception(personality, hand = listOf(22), top = 20, silence = 3_000), seed).second.agree)
                assertTrue(voteOf(personality, perception(personality, hand = emptyList()), seed).second.agree)
            }
        }
    }

    @Test
    fun `an imminent card sometimes declines, impulsive more often than cautious`() {
        fun declines(personality: AiPersonality) = (0 until 300).count { seed ->
            !voteOf(personality, perception(personality, hand = listOf(23), top = 20), seed).second.agree
        }
        val impulsive = declines(AiPersonality.IMPULSIVE)
        val cautious = declines(AiPersonality.CAUTIOUS)
        assertTrue(cautious in 1 until 300)
        assertTrue(impulsive in 1 until 300)
        assertTrue(impulsive > cautious * 2)
    }

    @Test
    fun `the proposing mind does not vote again`() {
        val c = coordinator()
        c.onShurikenVoteStarted("ai1")
        assertTrue(c.tickShurikenVote(5_000, listOf(perception())).isEmpty())
        c.onShurikenVoteStarted("p1")
        c.onShurikenVoteEnded()
        assertTrue(c.tickShurikenVote(5_000, listOf(perception())).isEmpty())
    }

    @Test
    fun `roster sync keeps existing minds and drops departed ones`() {
        val c = coordinator()
        c.tickPlaying(1, listOf(perception()))
        assertNotNull(c.plannedWaitMs("ai1"))
        c.syncRoster(listOf("ai1" to AiPersonality.ZEN, "ai2" to AiPersonality.CHAOS))
        assertNotNull(c.plannedWaitMs("ai1"))
        c.syncRoster(listOf("ai2" to AiPersonality.CHAOS))
        assertNull(c.plannedWaitMs("ai1"))
        assertEquals(0f, c.focusTension("ai1"))
    }
}
