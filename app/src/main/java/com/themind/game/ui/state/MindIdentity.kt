package com.themind.game.ui.state

import com.themind.game.core.model.AiPersonality
import kotlin.random.Random

/**
 * Pure helpers for session identity: room codes, player ids, cosmic aliases and join-address parsing.
 * Kept free of Android APIs so they stay trivially unit-testable.
 */
object MindIdentity {
    const val OFFLINE_P1_ID: String = "local-p1"
    const val OFFLINE_P2_ID: String = "local-p2"
    const val OFFLINE_ROOM_CODE: String = "LOCAL"
    const val DEFAULT_PORT: Int = 8080
    const val MAX_NAME_LENGTH: Int = 16

    // Room codes avoid the ambiguous O/0 and I/1 glyphs entirely (letters only, no I or O).
    private const val CONSONANTS = "BCDFGHJKLMNPRSTVZ"
    private const val VOWELS = "AEU"

    private val ALIASES = listOf(
        "Nova", "Lyra", "Vega", "Orion", "Astra", "Echo", "Halo", "Nyx",
        "Sol", "Luna", "Zephyr", "Rigel", "Iris", "Atlas", "Seren", "Kai"
    )

    /** Pronounceable consonant-vowel 4-letter code such as `KAZU`, `LUNE`, `VEGA`. */
    fun roomCode(random: Random = Random.Default): String = buildString {
        repeat(2) {
            append(CONSONANTS[random.nextInt(CONSONANTS.length)])
            append(VOWELS[random.nextInt(VOWELS.length)])
        }
    }

    fun cosmicAlias(random: Random = Random.Default): String = ALIASES[random.nextInt(ALIASES.size)]

    fun hostPlayerId(random: Random = Random.Default): String = "host-${hex(random, 6)}"

    fun aiPlayerId(personality: AiPersonality, random: Random = Random.Default): String =
        "ai-${personality.name.lowercase()}-${hex(random, 4)}"

    fun sanitizeName(raw: String, fallback: String): String =
        raw.trim().replace(Regex("\\s+"), " ").take(MAX_NAME_LENGTH).ifBlank { fallback }

    /** Strips any query/fragment so the network layer receives a clean `ip`, `ip:port` or base URL. */
    fun cleanHostAddress(raw: String): String =
        raw.trim().substringBefore('?').substringBefore('#').trimEnd('/')

    /** Pulls `code=XXXX` out of a pasted join URL such as `http://192.168.1.42:8080/?code=KAZU`. */
    fun roomCodeFromAddress(raw: String): String? =
        Regex("[?&]code=([A-Za-z0-9]{2,8})").find(raw)?.groupValues?.getOrNull(1)?.uppercase()

    fun parsePort(raw: String): Int =
        raw.trim().toIntOrNull()?.takeIf { it in 1..65535 } ?: DEFAULT_PORT

    private fun hex(random: Random, length: Int): String = buildString {
        repeat(length) { append("0123456789abcdef"[random.nextInt(16)]) }
    }
}
