package com.themind.game.core.contract

import com.themind.game.core.model.GameEvent
import com.themind.game.core.model.GamePhase
import com.themind.game.core.model.PlayerGameView
import com.themind.game.core.model.PlayerIntent
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow

/**
 * FROZEN CONTRACT — Owned by Orchestrator.
 * Implemented by Claude #1 in com.themind.game.engine.TheMindEngine.
 * Consumed by Claude #3 (GameViewModel) and Claude #4 (LanMultiplayerManager).
 */
interface GameEngineContract {
    /** Monotonically increasing revision emitted whenever any game state changes. */
    val stateVersion: StateFlow<Long>

    /** Current global phase for lightweight observers. */
    val currentPhase: StateFlow<GamePhase>

    /** Discrete high-impact game events for audio, haptics, VFX, and network fan-out. */
    val events: SharedFlow<GameEvent>

    /** Resets engine to a fresh LOBBY with the given host player. */
    fun initLobby(hostPlayerId: String, hostName: String, roomCode: String)

    /** Processes an authoritative player or AI intent. Thread-safe. */
    fun dispatch(intent: PlayerIntent)

    /**
     * Advances simulation timers by [deltaMs] milliseconds:
     * - Concentration hold progress when all human players touch the orb
     * - Silence duration / tension timer during active play
     * - AI Mind pacing, tension pulses, card plays, and shuriken votes
     * - Blind Mode sequential card reveal cadence
     */
    fun tick(deltaMs: Long)

    /** Returns a privacy-safe projection for [playerId] (only their own hand is populated). */
    fun projectForPlayer(playerId: String): PlayerGameView

    /** Returns all player IDs currently seated in the room. */
    fun allPlayerIds(): List<String>

    /** Updates live LAN connection status for a remote player without kicking them mid-round. */
    fun setPlayerConnected(playerId: String, connected: Boolean)
}
