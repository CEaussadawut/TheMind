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
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.net.URLEncoder

/**
 * LAN multiplayer for The Mind.
 *
 * HOST: runs [LanHostServer] (embedded Ktor CIO HTTP + WebSocket on `0.0.0.0:8080`, falling back
 * to `8081..8085` when busy) which serves the Mobile Web Companion and relays guests into the
 * authoritative engine. [hostInfo] carries the Wi-Fi join URL used for the lobby QR code.
 *
 * CLIENT: runs [LanGuestClient] (Ktor CIO WebSocket) against another phone's table and mirrors its
 * sanitized [PlayerGameView] / [GameEvent] stream into [remoteView] / [remoteEvents].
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

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val lifecycle = Mutex()

    private val androidAssets by lazy { AndroidWebAssetSource(context) }

    /** Asset source for the web companion; swappable so JVM tests can serve from `src/main/assets`. */
    internal var webAssets: WebAssetSource = WebAssetSource { path -> androidAssets.open(path) }

    /** Resolves this device's LAN IPv4 (overridable in tests). */
    internal var addressResolver: () -> String = { LanAddressResolver.resolve() }

    private var hostServer: LanHostServer? = null
    private var hostEngine: GameEngineContract? = null
    private var addressWatchJob: Job? = null
    private var guestClient: LanGuestClient? = null

    override suspend fun startHost(
        hostName: String,
        roomCode: String,
        engine: GameEngineContract,
        port: Int
    ): Result<HostSessionInfo> = lifecycle.withLock {
        teardownLocked()
        _role.value = NetworkRole.HOST
        _status.value = ConnectionStatus.STARTING
        _lastError.value = null

        val code = roomCode.trim().ifEmpty { "MIND" }
        val server = LanHostServer(
            engine = engine,
            hostName = PlayerNames.sanitize(hostName, fallback = "Host"),
            roomCode = code,
            assets = webAssets,
            onGuestCountChanged = { count -> _hostInfo.update { it?.copy(connectedGuests = count) } }
        )
        try {
            val boundPort = server.start(port)
            val ip = addressResolver()
            hostServer = server
            hostEngine = engine
            val info = buildHostInfo(code, ip, boundPort, server.connectedGuestCount)
            _hostInfo.value = info
            _status.value = ConnectionStatus.CONNECTED
            watchAddressChanges(code)
            Result.success(info)
        } catch (e: CancellationException) {
            runCatching { server.stop() }
            resetFlows()
            throw e
        } catch (e: Throwable) {
            runCatching { server.stop() }
            resetFlows()
            _status.value = ConnectionStatus.ERROR
            _lastError.value = "Could not open the LAN table: ${e.message ?: e.javaClass.simpleName}"
            Result.failure(e)
        }
    }

    override suspend fun joinRoom(
        hostAddress: String,
        port: Int,
        playerName: String,
        roomCode: String
    ): Result<String> = lifecycle.withLock {
        teardownLocked()
        _lastError.value = null

        val endpoint = try {
            LanEndpoint.parse(hostAddress, port)
        } catch (e: IllegalArgumentException) {
            _status.value = ConnectionStatus.ERROR
            _lastError.value = e.message ?: "Invalid host address"
            return@withLock Result.failure(e)
        }

        _role.value = NetworkRole.CLIENT
        _status.value = ConnectionStatus.STARTING
        lateinit var client: LanGuestClient
        client = LanGuestClient(scope, object : LanGuestClient.Listener {
            private fun isCurrent() = guestClient === client || guestClient == null

            override fun onPlayerId(playerId: String) {
                if (isCurrent()) _localClientPlayerId.value = playerId
            }

            override fun onState(view: PlayerGameView) {
                if (isCurrent()) _remoteView.value = view
            }

            override fun onEvent(event: GameEvent) {
                if (isCurrent()) _remoteEvents.tryEmit(event)
            }

            override fun onNotice(message: String) {
                if (isCurrent()) _lastError.value = message
            }

            override fun onConnectionChanged(status: ConnectionStatus, error: String?) {
                if (!isCurrent()) return
                _status.value = status
                _lastError.value = error
            }
        })

        val result = client.connect(endpoint, PlayerNames.sanitize(playerName), roomCode.trim())
        result.fold(
            onSuccess = { joined ->
                guestClient = client
                _localClientPlayerId.value = joined.playerId
                _status.value = ConnectionStatus.CONNECTED
                Result.success(joined.playerId)
            },
            onFailure = { error ->
                runCatching { client.close() }
                resetFlows()
                _status.value = ConnectionStatus.ERROR
                _lastError.value = describeJoinError(error, endpoint)
                Result.failure(error)
            }
        )
    }

    override suspend fun sendIntent(intent: PlayerIntent) {
        when (_role.value) {
            NetworkRole.CLIENT -> {
                val sent = guestClient?.send(intent) ?: false
                if (!sent) _lastError.value = "Not connected to the host — action not sent"
            }
            // The host plays locally; accept intents here too so callers can route uniformly.
            NetworkRole.HOST -> runCatching { hostEngine?.dispatch(intent) }
            NetworkRole.NONE -> _lastError.value = "Not connected to a LAN table"
        }
    }

    override fun generateQrBitmap(content: String, sizePx: Int): Bitmap? = QrCodeRenderer.render(content, sizePx)

    override suspend fun stopAll() {
        lifecycle.withLock {
            teardownLocked()
            resetFlows()
        }
    }

    private suspend fun teardownLocked() {
        addressWatchJob?.cancel()
        addressWatchJob = null
        guestClient?.let { runCatching { it.close() } }
        guestClient = null
        hostServer?.let { runCatching { it.stop() } }
        hostServer = null
        hostEngine = null
    }

    private fun resetFlows() {
        _role.value = NetworkRole.NONE
        _status.value = ConnectionStatus.IDLE
        _hostInfo.value = null
        _remoteView.value = null
        _localClientPlayerId.value = null
        _lastError.value = null
    }

    /** Keeps the QR code valid if the phone hops Wi-Fi networks or toggles its hotspot. */
    private fun watchAddressChanges(code: String) {
        addressWatchJob = scope.launch {
            while (isActive) {
                delay(ADDRESS_REFRESH_MS)
                val server = hostServer ?: break
                val ip = runCatching { addressResolver() }.getOrNull() ?: continue
                val current = _hostInfo.value ?: break
                if (ip != current.ipAddress) {
                    _hostInfo.value = buildHostInfo(code, ip, current.port, server.connectedGuestCount)
                }
            }
        }
    }

    private fun describeJoinError(error: Throwable, endpoint: LanEndpoint): String = when (error) {
        is LanGuestClient.JoinRefusedException -> error.message ?: "The host refused the connection"
        else -> "Could not reach ${endpoint.host}:${endpoint.port} — check that both phones share the same Wi-Fi" +
            (error.message?.let { " ($it)" } ?: "")
    }

    companion object {
        private const val ADDRESS_REFRESH_MS = 5_000L

        internal fun buildHostInfo(code: String, ip: String, port: Int, guests: Int): HostSessionInfo {
            val encodedCode = URLEncoder.encode(code, "UTF-8")
            return HostSessionInfo(
                roomCode = code,
                ipAddress = ip,
                port = port,
                joinUrl = "http://$ip:$port/?code=$encodedCode",
                wsUrl = "ws://$ip:$port/ws",
                connectedGuests = guests
            )
        }
    }
}
