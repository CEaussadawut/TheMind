package com.themind.game.engine

import com.themind.game.core.model.AiPersonality
import com.themind.game.core.model.GameRules
import com.themind.game.core.model.PlayedCardRecord
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.roundToLong
import kotlin.random.Random

/**
 * Everything one AI Mind is allowed to know when deciding when to act.
 *
 * Fair-play invariant: the engine builds this from the AI's OWN hand plus public table
 * information only (face-up pile, publicly revealed discards, public card counts, timers).
 * It structurally cannot carry another player's private cards.
 */
data class AiPerception(
    val selfId: String,
    val personality: AiPersonality,
    /** The AI's own hand, ascending. */
    val ownHand: List<Int>,
    /** Highest face-up card on the pile this level; 0 when none (always 0 in Blind Mode). */
    val faceUpTop: Int,
    /**
     * One entry per OTHER player still holding cards: the highest of their cards publicly
     * revealed this level (Throwing Star discards), or 0. All their remaining cards are above it.
     */
    val othersRevealedFloors: List<Int>,
    /** Public card count held by every other player combined. */
    val otherCardsRemaining: Int,
    val cardsRemainingInLevel: Int,
    val playerCount: Int,
    val silenceDurationMs: Long,
    val isBlindMode: Boolean
) {
    val lowestCard: Int? get() = ownHand.firstOrNull()
}

/**
 * Simulates the AI Minds seated at the table: orb touches during the Concentration ritual,
 * psychologically paced card plays with a visible focus "tell", and Throwing Star votes.
 *
 * The coordinator never mutates game state itself; it returns [Action]s that the engine
 * validates and applies. It is not thread-safe on its own — [TheMindEngine] only calls it
 * while holding its state lock.
 */
class AiMindCoordinator(private val random: Random = Random.Default) {

    sealed interface Action {
        val playerId: String

        data class SetTouch(override val playerId: String, val touching: Boolean) : Action
        data class PlayLowest(override val playerId: String) : Action
        data class VoteShuriken(override val playerId: String, val agree: Boolean) : Action
    }

    private class Plan(val card: Int, val floor: Int, val waitMs: Long)

    private class Mind(val id: String, var personality: AiPersonality) {
        var touching = false
        var touchCountdownMs = IDLE
        var releaseCountdownMs = IDLE
        var plan: Plan? = null
        var tension = 0f
        var lastFloor = 0
        var blindFloor = 0
        var voteCountdownMs = IDLE

        fun resetForLevel() {
            touching = false
            touchCountdownMs = IDLE
            releaseCountdownMs = IDLE
            plan = null
            tension = 0f
            lastFloor = 0
            blindFloor = 0
            voteCountdownMs = IDLE
        }
    }

    private val minds = LinkedHashMap<String, Mind>()

    /** Adds/removes minds so they match the AI seats at the table (order preserved). */
    fun syncRoster(roster: List<Pair<String, AiPersonality>>) {
        val ids = roster.map { it.first }.toSet()
        minds.keys.retainAll(ids)
        roster.forEach { (id, personality) ->
            minds.getOrPut(id) { Mind(id, personality) }.personality = personality
        }
    }

    fun focusTension(playerId: String): Float = minds[playerId]?.tension ?: 0f

    fun isTouching(playerId: String): Boolean = minds[playerId]?.touching ?: false

    /** Current planned silence (ms since the last card) before [playerId] plays, if planned. */
    fun plannedWaitMs(playerId: String): Long? = minds[playerId]?.plan?.waitMs

    /** Forget all per-level memory (new deal, restart, or lobby). */
    fun onLevelDealt() {
        minds.values.forEach { it.resetForLevel() }
    }

    // ---------------------------------------------------------------- Concentration ritual

    /**
     * Humans changed their orb touches. AIs follow 150–450ms after any human touches, join
     * immediately once every connected human is holding, and drift off when nobody holds.
     */
    fun onHumanTouchChanged(anyHumanTouching: Boolean, allHumansTouching: Boolean): List<Action> {
        val actions = mutableListOf<Action>()
        for (mind in minds.values) {
            when {
                allHumansTouching -> {
                    mind.touchCountdownMs = IDLE
                    mind.releaseCountdownMs = IDLE
                    if (!mind.touching) {
                        mind.touching = true
                        actions += Action.SetTouch(mind.id, true)
                    }
                }
                anyHumanTouching -> {
                    mind.releaseCountdownMs = IDLE
                    if (!mind.touching && mind.touchCountdownMs == IDLE) {
                        mind.touchCountdownMs = random.nextLong(TOUCH_FOLLOW_MIN_MS, TOUCH_FOLLOW_MAX_MS + 1)
                    }
                }
                else -> {
                    mind.touchCountdownMs = IDLE
                    if (mind.touching && mind.releaseCountdownMs == IDLE) {
                        mind.releaseCountdownMs = random.nextLong(RELEASE_FOLLOW_MIN_MS, RELEASE_FOLLOW_MAX_MS + 1)
                    }
                }
            }
        }
        return actions
    }

    fun tickConcentration(deltaMs: Long): List<Action> {
        val actions = mutableListOf<Action>()
        for (mind in minds.values) {
            if (mind.touchCountdownMs != IDLE) {
                mind.touchCountdownMs -= deltaMs
                if (mind.touchCountdownMs <= 0L) {
                    mind.touchCountdownMs = IDLE
                    mind.touching = true
                    actions += Action.SetTouch(mind.id, true)
                }
            }
            if (mind.releaseCountdownMs != IDLE) {
                mind.releaseCountdownMs -= deltaMs
                if (mind.releaseCountdownMs <= 0L) {
                    mind.releaseCountdownMs = IDLE
                    mind.touching = false
                    actions += Action.SetTouch(mind.id, false)
                }
            }
        }
        return actions
    }

    /** Concentration synced: hands leave the orb and every mind plans its level cadence afresh. */
    fun onPlayingStarted() {
        minds.values.forEach {
            it.touching = false
            it.touchCountdownMs = IDLE
            it.releaseCountdownMs = IDLE
            it.plan = null
        }
    }

    // ---------------------------------------------------------------- Silent ascending play

    /** A new reference point appeared (card played, mistake resolved, star thrown): recount. */
    fun recalibrate() {
        minds.values.forEach { it.plan = null }
    }

    /**
     * Blind Mode memory. A face-down card reveals no value, so each mind estimates it from how
     * far its own internal count had run ([silenceBeforeMs] since the previous card). A mind
     * always remembers its own face-down cards exactly. Face-up cards are read from the pile.
     */
    fun onCardPlayed(record: PlayedCardRecord, silenceBeforeMs: Long) {
        if (!record.wasFaceDown) return
        for (mind in minds.values) {
            mind.blindFloor = if (record.playedByPlayerId == mind.id) {
                max(mind.blindFloor, record.value)
            } else {
                val countedFrom = max(mind.blindFloor, mind.lastFloor)
                val estimate = countedFrom + max(1, estimatedStepsCounted(silenceBeforeMs))
                max(mind.blindFloor, estimate.coerceAtMost(GameRules.MAX_CARD - 1))
            }
        }
    }

    /**
     * Advances every mind's internal count. Returns at most one [Action.PlayLowest] — the most
     * overdue mind — because any played card forces everyone else to recount from it.
     */
    fun tickPlaying(deltaMs: Long, perceptions: List<AiPerception>): List<Action> {
        var dueMind: Mind? = null
        var dueRemaining = Long.MAX_VALUE
        val seen = HashSet<String>()

        for (p in perceptions) {
            val mind = minds[p.selfId] ?: continue
            seen += mind.id
            val card = p.lowestCard
            if (card == null) {
                mind.plan = null
                mind.tension = relaxed(mind.tension, deltaMs)
                continue
            }
            val floor = floorFor(mind, p)
            mind.lastFloor = floor
            val plan = mind.plan?.takeIf { it.card == card && it.floor == floor }
                ?: makePlan(mind, p, card, floor).also { mind.plan = it }

            val remaining = plan.waitMs - p.silenceDurationMs
            val target = focusTarget(remaining)
            mind.tension = if (target >= mind.tension) target else relaxed(mind.tension, deltaMs, target)

            if (remaining <= 0L && remaining < dueRemaining) {
                dueMind = mind
                dueRemaining = remaining
            }
        }
        minds.values.filter { it.id !in seen }.forEach { it.tension = relaxed(it.tension, deltaMs) }

        val mind = dueMind ?: return emptyList()
        mind.plan = null
        mind.tension = 0f
        return listOf(Action.PlayLowest(mind.id))
    }

    /** Lets focus tells fade while play is paused (votes, overlays). */
    fun relax(deltaMs: Long) {
        minds.values.forEach { it.tension = relaxed(it.tension, deltaMs) }
    }

    // ---------------------------------------------------------------- Throwing Star vote

    fun onShurikenVoteStarted(proposerId: String) {
        minds.values.forEach {
            it.voteCountdownMs = if (it.id == proposerId) {
                IDLE
            } else {
                random.nextLong(SHURIKEN_VOTE_MIN_DELAY_MS, SHURIKEN_VOTE_MAX_DELAY_MS + 1)
            }
        }
    }

    fun tickShurikenVote(deltaMs: Long, perceptions: List<AiPerception>): List<Action> {
        val byId = perceptions.associateBy { it.selfId }
        val due = mutableListOf<Pair<Long, Action>>()
        for (mind in minds.values) {
            if (mind.voteCountdownMs == IDLE) continue
            mind.voteCountdownMs -= deltaMs
            if (mind.voteCountdownMs > 0L) continue
            val overdue = mind.voteCountdownMs
            mind.voteCountdownMs = IDLE
            val agree = byId[mind.id]?.let { decideShurikenVote(mind, it) } ?: true
            due += overdue to Action.VoteShuriken(mind.id, agree)
        }
        return due.sortedBy { it.first }.map { it.second }
    }

    fun onShurikenVoteEnded() {
        minds.values.forEach { it.voteCountdownMs = IDLE }
    }

    /**
     * Agrees by default — especially when the table has been silent for a while or the AI's
     * lowest card is far away — but may decline when it holds an imminent card.
     */
    private fun decideShurikenVote(mind: Mind, p: AiPerception): Boolean {
        val card = p.lowestCard ?: return true
        val gap = (card - floorFor(mind, p)).coerceAtLeast(1)
        val tableStuck = p.silenceDurationMs > SHURIKEN_STUCK_SILENCE_MS
        if (gap <= IMMINENT_GAP && !tableStuck) {
            return random.nextDouble() >= declineChance(mind.personality)
        }
        return true
    }

    // ---------------------------------------------------------------- Timing model

    /**
     * The highest number this mind believes has already been passed. Others' remaining cards
     * are all above their own revealed discards, so the lowest such floor among players still
     * holding cards is a safe lower bound too.
     */
    private fun floorFor(mind: Mind, p: AiPerception): Int {
        var floor = p.faceUpTop
        if (p.isBlindMode) floor = max(floor, mind.blindFloor)
        p.othersRevealedFloors.minOrNull()?.let { floor = max(floor, it) }
        return floor.coerceIn(0, GameRules.MAX_CARD - 1)
    }

    private fun makePlan(mind: Mind, p: AiPerception, card: Int, floor: Int): Plan {
        val wait = if (p.otherCardsRemaining == 0) {
            lastMindStandingWaitMs(mind.personality)
        } else {
            personalityWaitMs(mind.personality, (card - floor).coerceAtLeast(1), floor, p.otherCardsRemaining)
        }
        return Plan(card, floor, wait)
    }

    private fun personalityWaitMs(personality: AiPersonality, gap: Int, floor: Int, otherCards: Int): Long {
        val base = baseWaitMs(gap).toDouble()
        val ms = when (personality) {
            AiPersonality.ZEN -> base * jitter(0.06)
            AiPersonality.STEADY -> (base * jitter(0.025) / STEADY_BEAT_MS).roundToLong() * STEADY_BEAT_MS.toDouble()
            AiPersonality.CAUTIOUS -> base * CAUTIOUS_MULTIPLIER * jitter(0.06) + CAUTIOUS_EXTRA_BREATH_MS
            AiPersonality.IMPULSIVE -> {
                val gutInstinct = gap >= 3 && random.nextDouble() < IMPULSIVE_GUT_CHANCE
                base * IMPULSIVE_MULTIPLIER * jitter(0.10) * (if (gutInstinct) IMPULSIVE_GUT_FACTOR else 1.0)
            }
            AiPersonality.ORACLE -> base * oracleDensityFactor(gap, floor, otherCards) * jitter(0.04)
            AiPersonality.CHAOS -> base * random.nextDouble(CHAOS_MIN_FACTOR, CHAOS_MAX_FACTOR)
        }
        return ms.roundToLong().coerceIn(MIN_WAIT_MS, MAX_WAIT_MS)
    }

    /**
     * The Oracle senses how crowded the remaining number line is: the expected count of other
     * players' cards hiding below its own decides whether it leans early (0.88x) or late (1.12x).
     */
    private fun oracleDensityFactor(gap: Int, floor: Int, otherCards: Int): Double {
        val span = (GameRules.MAX_CARD - floor).coerceAtLeast(1)
        val expectedLower = otherCards.toDouble() * (gap - 1) / span
        return 0.88 + 0.24 * expectedLower / (1.0 + expectedLower)
    }

    /** Nobody else holds cards: just lay them down in a calm rhythm. */
    private fun lastMindStandingWaitMs(personality: AiPersonality): Long {
        val base = random.nextLong(450L, 801L)
        return when (personality) {
            AiPersonality.CAUTIOUS -> base + 250L
            AiPersonality.IMPULSIVE -> base - 100L
            AiPersonality.CHAOS -> random.nextLong(350L, 1_101L)
            else -> base
        }
    }

    /** Triangular jitter in [1 - spread, 1 + spread], centred on 1. */
    private fun jitter(spread: Double): Double =
        1.0 + spread * (random.nextDouble() + random.nextDouble() - 1.0)

    private fun focusTarget(remainingMs: Long): Float {
        if (remainingMs >= FOCUS_RAMP_MS) return 0f
        val x = (1f - remainingMs.toFloat() / FOCUS_RAMP_MS).coerceIn(0f, 1f)
        return MAX_FOCUS_TENSION * x * x * (3f - 2f * x)
    }

    private fun relaxed(current: Float, deltaMs: Long, target: Float = 0f): Float {
        if (current <= target) return target
        val next = current - (current - target) * (deltaMs.toFloat() / TENSION_RELAX_MS).coerceAtMost(1f)
        return if (next - target < 0.005f) target else next
    }

    private fun declineChance(personality: AiPersonality): Double = when (personality) {
        AiPersonality.ZEN -> 0.35
        AiPersonality.STEADY -> 0.30
        AiPersonality.CAUTIOUS -> 0.15
        AiPersonality.IMPULSIVE -> 0.55
        AiPersonality.ORACLE -> 0.45
        AiPersonality.CHAOS -> 0.40
    }

    companion object {
        private const val IDLE = -1L

        const val TOUCH_FOLLOW_MIN_MS = 150L
        const val TOUCH_FOLLOW_MAX_MS = 450L
        const val RELEASE_FOLLOW_MIN_MS = 120L
        const val RELEASE_FOLLOW_MAX_MS = 320L

        const val FOCUS_RAMP_MS = 1_200L
        const val MAX_FOCUS_TENSION = 0.95f
        private const val TENSION_RELAX_MS = 180f

        const val MIN_WAIT_MS = 320L
        const val MAX_WAIT_MS = 18_000L

        const val SHURIKEN_VOTE_MIN_DELAY_MS = 450L
        const val SHURIKEN_VOTE_MAX_DELAY_MS = 1_100L
        const val SHURIKEN_STUCK_SILENCE_MS = 2_500L
        const val IMMINENT_GAP = 4

        const val CAUTIOUS_MULTIPLIER = 1.22
        const val CAUTIOUS_EXTRA_BREATH_MS = 350.0
        const val IMPULSIVE_MULTIPLIER = 0.78
        private const val IMPULSIVE_GUT_CHANCE = 0.12
        private const val IMPULSIVE_GUT_FACTOR = 0.62
        private const val STEADY_BEAT_MS = 60L
        private const val CHAOS_MIN_FACTOR = 0.62
        private const val CHAOS_MAX_FACTOR = 1.45

        private const val REACTION_MS = 420.0
        private const val STEP_MS = 290.0
        private const val COMPRESSION_KNEE = 22.0

        /**
         * Shared internal-clock curve: ~290ms per number for small gaps, compressing
         * logarithmically so even a gap of 99 resolves in ~11s instead of 30+.
         */
        fun baseWaitMs(gap: Int): Long {
            val g = gap.coerceIn(1, GameRules.MAX_CARD).toDouble()
            return (REACTION_MS + STEP_MS * COMPRESSION_KNEE * ln(1.0 + g / COMPRESSION_KNEE)).roundToLong()
        }

        /** Inverse of [baseWaitMs]: how many numbers an internal count has passed after [silenceMs]. */
        fun estimatedStepsCounted(silenceMs: Long): Int {
            val counted = (silenceMs - REACTION_MS) / STEP_MS
            if (counted <= 0.0) return 0
            return (COMPRESSION_KNEE * (exp(counted / COMPRESSION_KNEE) - 1.0)).toInt()
                .coerceAtMost(GameRules.MAX_CARD)
        }
    }
}
