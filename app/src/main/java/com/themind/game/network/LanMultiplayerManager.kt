package com.themind.game.network

import android.content.Context
import android.graphics.Bitmap
import com.themind.game.core.contract.ConnectionStatus
import com.themind.game.core.contract.GameEngineContract
import com.themind.game.core.contract.HostSessionInfo
import com.themind.game.core.contract.NetworkContract
import com.themind.game.core.contract.NetworkRole
import com.themind.game.core.model.GameEvent
import com.themind.game.core.model.PlayerGameView
import com.themind.game.core.model.PlayerIntent
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * BASELINE STUB — EXCLUSIVE TO CLAUDE #4 (LAN Multiplayer, Web Companion & Audio/Haptics).
 * Implement embedded Ktor CIO HTTP + WebSocket Server (serving assets/web/ and /ws),
 * native Ktor CIO WebSocket Client, LAN Wi-Fi IPv4 discovery, and ZXing styled QR Bitmap generator.
 */
class LanMultiplayerManager(
    private val context: Context
) : NetworkContract {

    private val _role = MutableStateFlow(NetworkRole.NONE)
    override val role: StateFlow<NetworkRole> = _role.asStateFlow()

    private val _status = MutableStateFlow(ConnectionStatus.IDLE)
    override val status: StateFlow<ConnectionStatus> = _status.asStateFlow()

    private val _hostInfo = MutableStateFlow<HostSessionInfo?>(null)
    override val hostInfo: StateFlow<HostSessionInfo?> = _hostInfo.asStateFlow()

    private val _remoteView = MutableStateFlow<PlayerGameView?>(null)
    override val remoteView: StateFlow<PlayerGameView?> = _remoteView.asStateFlow()

    private val _remoteEvents = MutableSharedFlow<GameEvent>(extraBufferCapacity = 64)
    override val remoteEvents: SharedFlow<GameEvent> = _remoteEvents.asSharedFlow()

    private val _localClientPlayerId = MutableStateFlow<String?>(null)
    override val localClientPlayerId: StateFlow<String?> = _localClientPlayerId.asStateFlow()

    private val _lastError = MutableStateFlow<String?>(null)
    override val lastError: StateFlow<String?> = _lastError.asStateFlow()

    override suspend fun startHost(
        hostName: String,
        roomCode: String,
        engine: GameEngineContract,
        port: Int
    ): Result<HostSessionInfo> {
        val info = HostSessionInfo(
            roomCode = roomCode,
            ipAddress = "127.0.0.1",
            port = port,
            joinUrl = "http://127.0.0.1:$port",
            wsUrl = "ws://127.0.0.1:$port/ws",
            connectedGuests = 0
        )
        _role.value = NetworkRole.HOST
        _status.value = ConnectionStatus.CONNECTED
        _hostInfo.value = info
        return Result.success(info)
    }

    override suspend fun joinRoom(
        hostAddress: String,
        port: Int,
        playerName: String,
        roomCode: String
    ): Result<String> {
        _lastError.value = "LAN client not yet implemented (Claude #4)"
        return Result.failure(UnsupportedOperationException("Awaiting Claude #4 implementation"))
    }

    override suspend fun sendIntent(intent: PlayerIntent) = Unit

    override fun generateQrBitmap(content: String, sizePx: Int): Bitmap? = null

    override suspend fun stopAll() {
        _role.value = NetworkRole.NONE
        _status.value = ConnectionStatus.IDLE
        _hostInfo.value = null
        _remoteView.value = null
        _localClientPlayerId.value = null
    }
}
