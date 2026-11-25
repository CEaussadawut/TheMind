package com.themind.game.core

import com.themind.game.core.model.GameRules
import com.themind.game.core.model.LevelReward
import com.themind.game.core.model.MindJson
import com.themind.game.core.model.PlayerIntent
import com.themind.game.core.model.WireEnvelope
import org.junit.Assert.assertEquals
import org.junit.Test

class GameRulesTest {
    @Test
    fun officialSetupMatchesRulebook() {
        assertEquals(12, GameRules.maxLevelFor(2))
        assertEquals(10, GameRules.maxLevelFor(3))
        assertEquals(8, GameRules.maxLevelFor(4))

        assertEquals(2, GameRules.startingLivesFor(2))
        assertEquals(3, GameRules.startingLivesFor(3))
        assertEquals(4, GameRules.startingLivesFor(4))

        assertEquals(LevelReward.SHURIKEN, GameRules.rewardForLevel(2))
        assertEquals(LevelReward.LIFE, GameRules.rewardForLevel(3))
        assertEquals(LevelReward.SHURIKEN, GameRules.rewardForLevel(5))
        assertEquals(LevelReward.LIFE, GameRules.rewardForLevel(6))
        assertEquals(LevelReward.SHURIKEN, GameRules.rewardForLevel(8))
        assertEquals(LevelReward.LIFE, GameRules.rewardForLevel(9))
        assertEquals(LevelReward.NONE, GameRules.rewardForLevel(1))
        assertEquals(LevelReward.NONE, GameRules.rewardForLevel(4))
    }

    @Test
    fun wireEnvelopeRoundTripSerializesCleanly() {
        val envelope: WireEnvelope = WireEnvelope.ClientIntent(PlayerIntent.PlayLowestCard("p1"))
        val json = MindJson.codec.encodeToString(WireEnvelope.serializer(), envelope)
        val decoded = MindJson.codec.decodeFromString(WireEnvelope.serializer(), json)
        assertEquals(envelope, decoded)
    }
}
