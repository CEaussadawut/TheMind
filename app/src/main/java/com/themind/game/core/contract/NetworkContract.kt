package com.themind.game.core.contract

import android.graphics.Bitmap
import com.themind.game.core.model.GameEvent
import com.themind.game.core.model.PlayerGameView
import com.themind.game.core.model.PlayerIntent
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow

/**
 * FROZEN CONTRACT — Owned by Orchestrator.
 * Implemented by Claude #4 in com.themind.game.network.LanMultiplayerManager.
 * Consumed by Claude #3 (GameViewModel / LobbyScreen).
 */
enum class NetworkRole {
    NONE,
    HOST,
    CLIENT
}

enum class ConnectionStatus {
    IDLE,
    STARTING,
    CONNECTED,
    RECONNECTING,
    ERROR
}

data class HostSessionInfo(
    val roomCode: String,
    val ipAddress: String,
    val port: Int,
    val joinUrl: String,
    val wsUrl: String,
    val connectedGuests: Int
)

interface NetworkContract {
    val role: StateFlow<NetworkRole>
    val status: StateFlow<ConnectionStatus>
    val hostInfo: StateFlow<HostSessionInfo?>
    val remoteView: StateFlow<PlayerGameView?>
    val remoteEvents: SharedFlow<GameEvent>
    val localClientPlayerId: StateFlow<String?>
    val lastError: StateFlow<String?>

    /**
     * Starts an embedded HTTP + WebSocket LAN server bound to [port] (default 8080).
     * - Serves the matching Mobile Web Companion app at `/` and `/art/{file}`
     * - Accepts WebSocket joins at `/ws?name=...&code=...`
     * - Routes incoming guest [PlayerIntent] messages into [engine]
     * - Pushes sanitized per-player [PlayerGameView] snapshots & [GameEvent]s to all guests
     */
    suspend fun startHost(
        hostName: String,
        roomCode: String,
        engine: GameEngineContract,
        port: Int = 8080
    ): Result<HostSessionInfo>

    /**
     * Connects as a native Android guest client to a host phone on local Wi-Fi.
     * Accepts either a plain IP (`192.168.1.42`), `ip:port`, or full URL (`http://192.168.1.42:8080`).
     * Returns the assigned player ID on success.
     */
    suspend fun joinRoom(
        hostAddress: String,
        port: Int = 8080,
        playerName: String,
        roomCode: String = ""
    ): Result<String>

    /** Sends a [PlayerIntent] from a connected CLIENT to the HOST server. */
    suspend fun sendIntent(intent: PlayerIntent)

    /** Generates a crisp, high-contrast styled QR code [Bitmap] for [content]. */
    fun generateQrBitmap(content: String, sizePx: Int = 512): Bitmap?

    /** Cleanly closes server sockets and/or client WebSocket sessions. */
    suspend fun stopAll()
}
