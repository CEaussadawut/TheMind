package com.themind.game.ui.state

import android.graphics.Bitmap
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.themind.game.core.contract.AudioHapticsContract
import com.themind.game.core.contract.ConnectionStatus
import com.themind.game.core.contract.GameEngineContract
import com.themind.game.core.contract.HostSessionInfo
import com.themind.game.core.contract.NetworkContract
import com.themind.game.core.contract.NetworkRole
import com.themind.game.core.contract.ParticleBurstType
import com.themind.game.core.contract.ParticleTrigger
import com.themind.game.core.model.AiPersonality
import com.themind.game.core.model.GameEvent
import com.themind.game.core.model.GamePhase
import com.themind.game.core.model.PlayerGameView
import com.themind.game.core.model.PlayerIntent
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChangedBy
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlin.math.abs
import kotlin.random.Random

enum class AppScreen {
    SPLASH,
    HOST_LOBBY,
    JOIN_LOBBY,
    OFFLINE_2P_SETUP,
    GAME_TABLE,
    OFFLINE_2P_TABLE
}

/** Who owns the authoritative engine for the current session. */
enum class SessionMode {
    NONE,
    LAN_HOST,
    LAN_CLIENT,
    OFFLINE_2P
}

data class MindUiState(
    val screen: AppScreen = AppScreen.SPLASH,
    val sessionMode: SessionMode = SessionMode.NONE,
    val isSoloPractice: Boolean = false,
    val playerName: String = "Player 1",
    val secondPlayerName: String = "Player 2",
    val localPlayerId: String = "",
    val secondLocalPlayerId: String? = null,
    val secondPlayerView: PlayerGameView? = null,
    val offlineBlindMode: Boolean = false,
    val joinAddressInput: String = "192.168.1.",
    val joinPortInput: String = MindIdentity.DEFAULT_PORT.toString(),
    val joinCodeInput: String = "",
    val isJoining: Boolean = false,
    val gameView: PlayerGameView = PlayerGameView(),
    val hostInfo: HostSessionInfo? = null,
    val qrBitmap: Bitmap? = null,
    val connectionStatus: ConnectionStatus = ConnectionStatus.IDLE,
    val networkRole: NetworkRole = NetworkRole.NONE,
    val lanUnavailable: Boolean = false,
    val errorBanner: String? = null,
    val particleTrigger: ParticleTrigger = ParticleTrigger(),
    val shaderPulseTrigger: Long = 0L,
    val isMistakeFlash: Boolean = false,
    val isShurikenSlash: Boolean = false,
    val silenceTension: Float = 0f,
    val isLocalTouching: Boolean = false,
    val isMuted: Boolean = false,
    val showRulesSheet: Boolean = false,
    val showExitDialog: Boolean = false,
    val toastMessage: String? = null
) {
    /** True when this device runs the authoritative engine (LAN host, solo practice or offline 2P). */
    val isAuthority: Boolean
        get() = sessionMode == SessionMode.LAN_HOST || sessionMode == SessionMode.OFFLINE_2P

    val isClient: Boolean
        get() = sessionMode == SessionMode.LAN_CLIENT

    val seatedAiPersonalities: Set<AiPersonality>
        get() = gameView.players.mapNotNull { it.aiPersonality }.toSet()
}

/**
 * Reactive coordinator between the frozen [GameEngineContract], [NetworkContract] and [AudioHapticsContract].
 *
 * - LAN host / solo practice / offline 2P: owns a 33ms simulation ticker and projects the engine for local seats.
 * - LAN client: mirrors `network.remoteView` and routes every intent through `network.sendIntent`.
 * - Maps every [GameEvent] to audio + particles + shader pulses + flashes + toasts.
 */
class GameViewModel(
    private val engine: GameEngineContract,
    private val network: NetworkContract,
    audio: AudioHapticsContract,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val simulationDispatcher: CoroutineDispatcher = Dispatchers.Default,
    private val random: Random = Random.Default,
    private val monotonicNanos: () -> Long = System::nanoTime
) : ViewModel() {

    @Volatile
    private var audio: AudioHapticsContract = audio

    private val _uiState = MutableStateFlow(MindUiState(playerName = MindIdentity.cosmicAlias(random)))
    val uiState: StateFlow<MindUiState> = _uiState.asStateFlow()

    private val sessionJobs = mutableListOf<Job>()
    private val networkMutex = Mutex()
    private val clientOutbox = Channel<PlayerIntent>(Channel.UNLIMITED)
    private val touchingSeats = mutableSetOf<String>()

    /** Per seat: until when a first tap on a Question card is waiting for its confirming tap. */
    private val questionArmedUntil = mutableMapOf<String, Long>()

    private var muteJob: Job? = null
    private var mistakeFlashJob: Job? = null
    private var shurikenFlashJob: Job? = null
    private var toastJob: Job? = null
    private var focusReleaseJob: Job? = null
    private var particleSeq = 0L
    private var lastTensionSent = -1f
    private var lastFocusSentNs = 0L

    private val state: MindUiState get() = _uiState.value

    init {
        observeMute()
        observeNetwork()
        viewModelScope.launch {
            for (intent in clientOutbox) {
                val result = guarded { withContext(ioDispatcher) { network.sendIntent(intent) } }
                if (result.isFailure && state.isClient) {
                    showError("Couldn't reach the host — check that you're on the same Wi-Fi")
                }
            }
        }
    }

    // ---------------------------------------------------------------------------------------------
    // Wiring
    // ---------------------------------------------------------------------------------------------

    /** Re-points audio output if the hosting Activity hands us a fresh [AudioHapticsContract]. */
    fun bindAudio(newAudio: AudioHapticsContract) {
        if (newAudio === audio) return
        audio = newAudio
        observeMute()
    }

    private fun observeMute() {
        muteJob?.cancel()
        val source = audio
        muteJob = viewModelScope.launch {
            source.isMuted.collect { muted -> _uiState.update { it.copy(isMuted = muted) } }
        }
    }

    private fun observeNetwork() {
        viewModelScope.launch {
            network.role.collect { role -> _uiState.update { it.copy(networkRole = role) } }
        }
        viewModelScope.launch {
            network.status.collect { status ->
                _uiState.update { it.copy(connectionStatus = status) }
                if (status == ConnectionStatus.ERROR && state.isClient) {
                    showError("Signal to the host was lost — check the Wi-Fi connection")
                }
            }
        }
        viewModelScope.launch {
            network.hostInfo.collect { info -> _uiState.update { it.copy(hostInfo = info) } }
        }
        viewModelScope.launch {
            network.hostInfo
                .distinctUntilChangedBy { it?.joinUrl }
                .collectLatest { info ->
                    val qr = info?.let {
                        guarded {
                            withContext(simulationDispatcher) { network.generateQrBitmap(it.joinUrl, QR_SIZE_PX) }
                        }.getOrNull()
                    }
                    _uiState.update { it.copy(qrBitmap = qr) }
                }
        }
        viewModelScope.launch {
            network.lastError.collect { error ->
                if (error != null && state.sessionMode == SessionMode.LAN_CLIENT) showError(error)
            }
        }
    }

    // ---------------------------------------------------------------------------------------------
    // Navigation & chrome
    // ---------------------------------------------------------------------------------------------

    fun onButtonTap() = audio.onButtonTap()

    fun toggleMute() {
        audio.onButtonTap()
        audio.setMuted(!audio.isMuted.value)
    }

    fun setRulesVisible(visible: Boolean) {
        if (visible) audio.onButtonTap()
        _uiState.update { it.copy(showRulesSheet = visible) }
    }

    fun requestExit() {
        audio.onButtonTap()
        _uiState.update { it.copy(showExitDialog = true) }
    }

    fun dismissExit() = _uiState.update { it.copy(showExitDialog = false) }

    fun dismissError() = _uiState.update { it.copy(errorBanner = null) }

    fun dismissToast() = _uiState.update { it.copy(toastMessage = null) }

    /** System back: closes sheets first, asks before abandoning a live table, otherwise returns to the title. */
    fun onBack() {
        val s = state
        when {
            s.showRulesSheet -> setRulesVisible(false)
            s.showExitDialog -> dismissExit()
            s.screen == AppScreen.GAME_TABLE || s.screen == AppScreen.OFFLINE_2P_TABLE -> requestExit()
            s.screen != AppScreen.SPLASH -> leaveToSplash()
        }
    }

    fun leaveToSplash() {
        endSession(stopNetwork = true)
        _uiState.update {
            it.copy(
                screen = AppScreen.SPLASH,
                sessionMode = SessionMode.NONE,
                isSoloPractice = false,
                localPlayerId = "",
                secondLocalPlayerId = null,
                secondPlayerView = null,
                gameView = PlayerGameView(),
                isJoining = false,
                lanUnavailable = false,
                showExitDialog = false,
                isMistakeFlash = false,
                isShurikenSlash = false,
                silenceTension = 0f,
                isLocalTouching = false
            )
        }
    }

    fun openJoinLobby() {
        audio.onButtonTap()
        endSession(stopNetwork = true)
        _uiState.update {
            it.copy(
                screen = AppScreen.JOIN_LOBBY,
                sessionMode = SessionMode.NONE,
                gameView = PlayerGameView(),
                isJoining = false,
                errorBanner = null
            )
        }
    }

    fun openOfflineSetup() {
        audio.onButtonTap()
        endSession(stopNetwork = true)
        _uiState.update {
            it.copy(
                screen = AppScreen.OFFLINE_2P_SETUP,
                sessionMode = SessionMode.NONE,
                secondLocalPlayerId = null,
                secondPlayerView = null,
                gameView = PlayerGameView(),
                showExitDialog = false,
                errorBanner = null
            )
        }
    }

    // ---------------------------------------------------------------------------------------------
    // Text inputs
    // ---------------------------------------------------------------------------------------------

    fun updatePlayerName(raw: String) {
        val name = raw.take(MindIdentity.MAX_NAME_LENGTH)
        _uiState.update { it.copy(playerName = name) }
        val s = state
        val live = s.sessionMode == SessionMode.LAN_HOST || s.sessionMode == SessionMode.LAN_CLIENT
        if (live && name.isNotBlank() && s.gameView.phase == GamePhase.LOBBY && s.localPlayerId.isNotEmpty()) {
            send(PlayerIntent.UpdatePlayerName(s.localPlayerId, name.trim()))
        }
    }

    fun updateSecondPlayerName(raw: String) =
        _uiState.update { it.copy(secondPlayerName = raw.take(MindIdentity.MAX_NAME_LENGTH)) }

    fun updateJoinAddress(raw: String) = _uiState.update { it.copy(joinAddressInput = raw.trim()) }

    fun updateJoinPort(raw: String) = _uiState.update { it.copy(joinPortInput = raw.filter(Char::isDigit).take(5)) }

    fun updateJoinCode(raw: String) =
        _uiState.update { it.copy(joinCodeInput = raw.filter(Char::isLetterOrDigit).uppercase().take(8)) }

    fun setOfflineBlindMode(enabled: Boolean) = _uiState.update { it.copy(offlineBlindMode = enabled) }

    // ---------------------------------------------------------------------------------------------
    // LAN Host & Solo Practice
    // ---------------------------------------------------------------------------------------------

    /** Opens a LAN host lobby. With [soloPractice] one AI Mind is pre-seated so a single player can begin at once. */
    fun startHosting(soloPractice: Boolean = false) {
        audio.onButtonTap()
        endSession(stopNetwork = false)
        val hostId = MindIdentity.hostPlayerId(random)
        val roomCode = MindIdentity.roomCode(random)
        val name = MindIdentity.sanitizeName(state.playerName, "Host")

        engine.initLobby(hostId, name, roomCode)
        _uiState.update {
            it.copy(
                screen = AppScreen.HOST_LOBBY,
                sessionMode = SessionMode.LAN_HOST,
                isSoloPractice = soloPractice,
                playerName = name,
                localPlayerId = hostId,
                secondLocalPlayerId = null,
                secondPlayerView = null,
                lanUnavailable = false,
                errorBanner = null,
                showExitDialog = false
            )
        }
        if (soloPractice) {
            addAiMind(AiPersonality.entries[random.nextInt(AiPersonality.entries.size)], silent = true)
        }
        startEngineSession(hostId, null)
        refreshFromEngine(hostId, null)

        sessionJobs += viewModelScope.launch {
            val result = networkMutex.withLock {
                guarded {
                    withContext(ioDispatcher) {
                        network.stopAll()
                        network.startHost(name, roomCode, engine)
                    }
                }.mapCatching { it.getOrThrow() }
            }
            result.onFailure { error ->
                _uiState.update { it.copy(lanUnavailable = true) }
                if (!soloPractice) {
                    showError("LAN hosting unavailable (${error.message ?: "no Wi-Fi"}). You can still play with AI Minds.")
                }
            }
        }
    }

    fun addAiMind(personality: AiPersonality, silent: Boolean = false) {
        if (!state.isAuthority || engine.currentPhase.value != GamePhase.LOBBY) return
        if (!silent) audio.onButtonTap()
        engine.dispatch(
            PlayerIntent.JoinPlayer(
                playerId = MindIdentity.aiPlayerId(personality, random),
                name = personality.displayName,
                isAi = true,
                aiPersonality = personality
            )
        )
    }

    fun removePlayer(playerId: String) {
        if (!state.isAuthority || playerId == state.localPlayerId) return
        audio.onButtonTap()
        engine.dispatch(PlayerIntent.RemovePlayer(playerId))
    }

    fun setBlindMode(enabled: Boolean) {
        if (!state.isAuthority) return
        engine.dispatch(PlayerIntent.SetBlindMode(enabled))
    }

    fun beginExperiment() {
        val s = state
        if (!s.isAuthority || !s.gameView.canStartGame) return
        audio.onButtonTap()
        engine.dispatch(PlayerIntent.StartGame(s.localPlayerId))
    }

    // ---------------------------------------------------------------------------------------------
    // LAN Client
    // ---------------------------------------------------------------------------------------------

    fun joinFriend() {
        val s = state
        if (s.isJoining) return
        audio.onButtonTap()
        val address = MindIdentity.cleanHostAddress(s.joinAddressInput)
        if (address.isBlank() || address.endsWith(".")) {
            showError("Enter the host's IP address, e.g. 192.168.1.42")
            return
        }
        val port = MindIdentity.parsePort(s.joinPortInput)
        val code = s.joinCodeInput.ifBlank { MindIdentity.roomCodeFromAddress(s.joinAddressInput).orEmpty() }
        val name = MindIdentity.sanitizeName(s.playerName, "Guest")

        endSession(stopNetwork = false)
        _uiState.update { it.copy(isJoining = true, errorBanner = null, playerName = name, joinCodeInput = code) }

        sessionJobs += viewModelScope.launch {
            val result = networkMutex.withLock {
                guarded {
                    withContext(ioDispatcher) {
                        network.stopAll()
                        network.joinRoom(address, port, name, code)
                    }
                }.mapCatching { it.getOrThrow() }
            }
            result.fold(
                onSuccess = { assignedId ->
                    _uiState.update {
                        it.copy(
                            isJoining = false,
                            sessionMode = SessionMode.LAN_CLIENT,
                            localPlayerId = assignedId,
                            errorBanner = null
                        )
                    }
                    startClientSession()
                },
                onFailure = { error ->
                    _uiState.update { it.copy(isJoining = false) }
                    showError(
                        error.message?.takeIf { msg -> msg.isNotBlank() }
                            ?: network.lastError.value
                            ?: "Couldn't reach $address:$port — is the host on the same Wi-Fi?"
                    )
                }
            )
        }
    }

    private fun startClientSession() {
        sessionJobs += viewModelScope.launch {
            network.remoteView.filterNotNull().collect { view -> applyView(view, null) }
        }
        sessionJobs += viewModelScope.launch {
            network.remoteEvents.collect { event -> onGameEvent(event) }
        }
    }

    // ---------------------------------------------------------------------------------------------
    // Offline 2-Player Same-Phone
    // ---------------------------------------------------------------------------------------------

    fun startOfflineTwoPlayer() {
        audio.onButtonTap()
        endSession(stopNetwork = true)
        val p1 = MindIdentity.OFFLINE_P1_ID
        val p2 = MindIdentity.OFFLINE_P2_ID
        val p1Name = MindIdentity.sanitizeName(state.playerName, "Player 1")
        val p2Name = MindIdentity.sanitizeName(state.secondPlayerName, "Player 2")

        engine.initLobby(p1, p1Name, MindIdentity.OFFLINE_ROOM_CODE)
        engine.dispatch(PlayerIntent.JoinPlayer(playerId = p2, name = p2Name, isAi = false))
        if (state.offlineBlindMode) engine.dispatch(PlayerIntent.SetBlindMode(true))
        engine.dispatch(PlayerIntent.StartGame(p1))

        _uiState.update {
            it.copy(
                screen = AppScreen.OFFLINE_2P_TABLE,
                sessionMode = SessionMode.OFFLINE_2P,
                isSoloPractice = false,
                playerName = p1Name,
                secondPlayerName = p2Name,
                localPlayerId = p1,
                secondLocalPlayerId = p2,
                showExitDialog = false,
                errorBanner = null
            )
        }
        startEngineSession(p1, p2)
        refreshFromEngine(p1, p2)
    }

    /** Routes an intent on behalf of one specific local seat (Offline 2P top/bottom seats act independently). */
    fun dispatchForPlayer(playerId: String, intent: PlayerIntent) {
        val s = state
        if (playerId != s.localPlayerId && playerId != s.secondLocalPlayerId) return
        send(intent)
    }

    // ---------------------------------------------------------------------------------------------
    // Gameplay intents (local / primary seat)
    // ---------------------------------------------------------------------------------------------

    fun setTableTouch(touching: Boolean) = setSeatTableTouch(state.localPlayerId, touching)

    /** Concentration hold for a given local seat; multi-touch safe (each seat tracked independently). */
    fun setSeatTableTouch(playerId: String, touching: Boolean) {
        if (playerId.isEmpty()) return
        val phase = viewFor(playerId)?.phase ?: return
        if (touching && phase != GamePhase.CONCENTRATING) return
        val wasAnyTouching = touchingSeats.isNotEmpty()
        val changed = if (touching) touchingSeats.add(playerId) else touchingSeats.remove(playerId)
        if (!changed) return
        val isAnyTouching = touchingSeats.isNotEmpty()
        if (wasAnyTouching != isAnyTouching) audio.onConcentrationTouch(isAnyTouching)
        _uiState.update { it.copy(isLocalTouching = it.localPlayerId in touchingSeats) }
        dispatchForPlayer(playerId, PlayerIntent.SetTableTouch(playerId, touching))
    }

    fun playLowestCard() = playLowestCardFor(state.localPlayerId)

    fun playLowestCardFor(playerId: String) {
        if (viewFor(playerId)?.canPlayCard != true) return
        dispatchForPlayer(playerId, PlayerIntent.PlayLowestCard(playerId))
    }

    fun proposeShuriken() = proposeShurikenFor(state.localPlayerId)

    fun proposeShurikenFor(playerId: String) {
        if (viewFor(playerId)?.canProposeShuriken != true) return
        audio.onButtonTap()
        dispatchForPlayer(playerId, PlayerIntent.ProposeShuriken(playerId))
    }

    fun askQuestion() = askQuestionFor(state.localPlayerId)

    /**
     * Spending a Question card pauses the whole table and cannot be taken back, so the first tap
     * only arms it and a second tap within 2.5 s confirms.
     */
    fun askQuestionFor(playerId: String) {
        if (viewFor(playerId)?.canAskQuestion != true) return
        audio.onButtonTap()
        val now = System.currentTimeMillis()
        if (now > (questionArmedUntil[playerId] ?: 0L)) {
            questionArmedUntil[playerId] = now + QUESTION_CONFIRM_WINDOW_MS
            showToast("Tap the question card again to pause and talk")
            return
        }
        questionArmedUntil.remove(playerId)
        dispatchForPlayer(playerId, PlayerIntent.AskQuestion(playerId))
    }

    fun voteShuriken(agree: Boolean) = voteShurikenFor(state.localPlayerId, agree)

    fun voteShurikenFor(playerId: String, agree: Boolean) {
        if (viewFor(playerId)?.phase != GamePhase.SHURIKEN_VOTE) return
        audio.onButtonTap()
        dispatchForPlayer(playerId, PlayerIntent.VoteShuriken(playerId, agree))
    }

    fun acknowledgeOverlay() {
        audio.onButtonTap()
        send(PlayerIntent.AcknowledgeOverlay(state.localPlayerId))
    }

    fun continueIntoBlindMode() {
        audio.onButtonTap()
        send(PlayerIntent.ContinueIntoBlindMode(state.localPlayerId))
    }

    fun restartGame() {
        audio.onButtonTap()
        _uiState.update { it.copy(showExitDialog = false) }
        send(PlayerIntent.RestartGame(state.localPlayerId))
    }

    /** Host/client: everyone returns to the lobby. Offline 2P: back to the quick setup card. */
    fun returnToLobby() {
        if (state.sessionMode == SessionMode.OFFLINE_2P) {
            openOfflineSetup()
            return
        }
        audio.onButtonTap()
        _uiState.update { it.copy(showExitDialog = false) }
        send(PlayerIntent.ReturnToLobby(state.localPlayerId))
    }

    fun onCardHover(cardValue: Int) {
        audio.onCardHover(cardValue)
        pulseFocusTension()
    }

    /** Offline seats only get the tactile tick — the "tell" would be visible on the same screen anyway. */
    fun onSeatCardHover(cardValue: Int) = audio.onCardHover(cardValue)

    // ---------------------------------------------------------------------------------------------
    // Engine session (authoritative on this device)
    // ---------------------------------------------------------------------------------------------

    private fun startEngineSession(primaryId: String, secondaryId: String?) {
        sessionJobs += viewModelScope.launch {
            engine.stateVersion.collect { refreshFromEngine(primaryId, secondaryId) }
        }
        sessionJobs += viewModelScope.launch {
            engine.events.collect { event -> onGameEvent(event) }
        }
        sessionJobs += viewModelScope.launch(simulationDispatcher) {
            var lastNs = monotonicNanos()
            while (isActive) {
                delay(TICK_MS)
                val nowNs = monotonicNanos()
                val deltaMs = ((nowNs - lastNs) / NANOS_PER_MS).coerceAtLeast(0L)
                if (deltaMs == 0L) continue
                lastNs += deltaMs * NANOS_PER_MS
                if (engine.currentPhase.value != GamePhase.LOBBY && !isSimulationPaused()) {
                    engine.tick(deltaMs.coerceAtMost(MAX_TICK_MS))
                }
            }
        }
    }

    /**
     * Freezes the table while a menu/rules sheet is open — but only when no remote human shares the table
     * (solo practice with AI Minds, or offline 2P), so LAN guests are never stalled by the host's menu.
     */
    private fun isSimulationPaused(): Boolean {
        val s = _uiState.value
        if (!s.showExitDialog && !s.showRulesSheet) return false
        return when (s.sessionMode) {
            SessionMode.OFFLINE_2P -> true
            SessionMode.LAN_HOST -> s.gameView.players.none { !it.isAi && it.id != s.localPlayerId }
            else -> false
        }
    }

    private fun refreshFromEngine(primaryId: String, secondaryId: String?) {
        val s = state
        // A stale collector from a previous session must never overwrite the current one.
        if (s.localPlayerId != primaryId || s.secondLocalPlayerId != secondaryId) return
        applyView(engine.projectForPlayer(primaryId), secondaryId?.let(engine::projectForPlayer))
    }

    private fun applyView(view: PlayerGameView, secondView: PlayerGameView?) {
        val previous = state
        val tension = if (view.phase == GamePhase.PLAYING) {
            (view.silenceDurationMs / SILENCE_TENSION_FULL_MS.toFloat()).coerceIn(0f, 1f)
        } else {
            0f
        }
        if (abs(tension - lastTensionSent) >= TENSION_EPSILON || (tension == 0f && lastTensionSent != 0f)) {
            lastTensionSent = tension
            audio.onSilenceTension(tension)
        }
        if (view.phase != GamePhase.CONCENTRATING && touchingSeats.isNotEmpty()) {
            touchingSeats.clear()
            audio.onConcentrationTouch(false)
        }
        val nextScreen = autoNavigate(previous.screen, previous.sessionMode, view.phase)
        _uiState.update {
            it.copy(
                gameView = view,
                secondPlayerView = secondView,
                localPlayerId = view.localPlayerId.ifEmpty { it.localPlayerId },
                silenceTension = tension,
                isLocalTouching = it.isLocalTouching && view.phase == GamePhase.CONCENTRATING,
                screen = nextScreen,
                showExitDialog = it.showExitDialog && nextScreen == it.screen
            )
        }
    }

    private fun autoNavigate(screen: AppScreen, mode: SessionMode, phase: GamePhase): AppScreen = when (mode) {
        SessionMode.LAN_HOST -> when {
            screen == AppScreen.HOST_LOBBY && phase != GamePhase.LOBBY -> AppScreen.GAME_TABLE
            screen == AppScreen.GAME_TABLE && phase == GamePhase.LOBBY -> AppScreen.HOST_LOBBY
            else -> screen
        }
        SessionMode.LAN_CLIENT -> when {
            screen == AppScreen.JOIN_LOBBY && phase != GamePhase.LOBBY -> AppScreen.GAME_TABLE
            screen == AppScreen.GAME_TABLE && phase == GamePhase.LOBBY -> AppScreen.JOIN_LOBBY
            else -> screen
        }
        SessionMode.OFFLINE_2P -> when {
            screen == AppScreen.OFFLINE_2P_TABLE && phase == GamePhase.LOBBY -> AppScreen.OFFLINE_2P_SETUP
            else -> screen
        }
        SessionMode.NONE -> screen
    }

    private fun onGameEvent(event: GameEvent) {
        audio.onEvent(event)
        val fx = MindEventFx.from(event)
        val trigger = if (fx.burst != ParticleBurstType.NONE) {
            ParticleTrigger(id = ++particleSeq, type = fx.burst, accentColor = fx.accent)
        } else {
            null
        }
        _uiState.update {
            it.copy(
                particleTrigger = trigger ?: it.particleTrigger,
                shaderPulseTrigger = if (fx.pulseShader) it.shaderPulseTrigger + 1 else it.shaderPulseTrigger
            )
        }
        if (fx.mistakeFlash) {
            mistakeFlashJob?.cancel()
            _uiState.update { it.copy(isMistakeFlash = true) }
            mistakeFlashJob = viewModelScope.launch {
                delay(MindEventFx.MISTAKE_FLASH_MS)
                _uiState.update { it.copy(isMistakeFlash = false) }
            }
        }
        if (fx.shurikenSlash) {
            shurikenFlashJob?.cancel()
            _uiState.update { it.copy(isShurikenSlash = true) }
            shurikenFlashJob = viewModelScope.launch {
                delay(MindEventFx.SHURIKEN_SLASH_MS)
                _uiState.update { it.copy(isShurikenSlash = false) }
            }
        }
        val suppressJoinToast = event is GameEvent.PlayerJoined && state.sessionMode == SessionMode.OFFLINE_2P
        fx.toast?.takeUnless { suppressJoinToast }?.let(::showToast)
    }

    // ---------------------------------------------------------------------------------------------
    // Intent routing
    // ---------------------------------------------------------------------------------------------

    private fun send(intent: PlayerIntent) {
        if (state.sessionMode == SessionMode.LAN_CLIENT) {
            clientOutbox.trySend(intent)
        } else if (state.sessionMode != SessionMode.NONE) {
            engine.dispatch(intent)
        }
    }

    private fun viewFor(playerId: String): PlayerGameView? {
        val s = state
        return when (playerId) {
            s.localPlayerId -> s.gameView
            s.secondLocalPlayerId -> s.secondPlayerView
            else -> null
        }
    }

    /** A gentle, throttled "telepathic tell" when the local player fingers their hand mid-level. */
    private fun pulseFocusTension() {
        val s = state
        if (s.sessionMode == SessionMode.OFFLINE_2P || s.gameView.phase != GamePhase.PLAYING) return
        val playerId = s.localPlayerId
        val now = monotonicNanos()
        if (now - lastFocusSentNs > FOCUS_THROTTLE_MS * NANOS_PER_MS) {
            lastFocusSentNs = now
            send(PlayerIntent.SetFocusTension(playerId, FOCUS_PULSE_TENSION))
        }
        focusReleaseJob?.cancel()
        focusReleaseJob = viewModelScope.launch {
            delay(FOCUS_RELEASE_MS)
            if (state.localPlayerId == playerId) send(PlayerIntent.SetFocusTension(playerId, 0f))
        }
    }

    // ---------------------------------------------------------------------------------------------
    // Session lifecycle & helpers
    // ---------------------------------------------------------------------------------------------

    private fun endSession(stopNetwork: Boolean) {
        sessionJobs.forEach { it.cancel() }
        sessionJobs.clear()
        focusReleaseJob?.cancel()
        if (touchingSeats.isNotEmpty()) {
            touchingSeats.clear()
            audio.onConcentrationTouch(false)
        }
        if (lastTensionSent != 0f) {
            lastTensionSent = 0f
            audio.onSilenceTension(0f)
        }
        _uiState.update { it.copy(localPlayerId = "", secondLocalPlayerId = null) }
        if (stopNetwork) {
            viewModelScope.launch {
                networkMutex.withLock { guarded { withContext(ioDispatcher) { network.stopAll() } } }
            }
        }
    }

    private fun showToast(message: String) {
        toastJob?.cancel()
        _uiState.update { it.copy(toastMessage = message) }
        toastJob = viewModelScope.launch {
            delay(TOAST_MS)
            _uiState.update { it.copy(toastMessage = null) }
        }
    }

    private fun showError(message: String) {
        if (state.errorBanner == message) return
        _uiState.update { it.copy(errorBanner = message) }
    }

    /** runCatching that never swallows coroutine cancellation. */
    private suspend fun <T> guarded(block: suspend () -> T): Result<T> = try {
        Result.success(block())
    } catch (cancel: CancellationException) {
        throw cancel
    } catch (error: Throwable) {
        Result.failure(error)
    }

    override fun onCleared() {
        sessionJobs.forEach { it.cancel() }
        sessionJobs.clear()
        clientOutbox.close()
        // viewModelScope is already cancelled here; close sockets on a detached scope.
        CoroutineScope(SupervisorJob() + ioDispatcher).launch {
            try {
                network.stopAll()
            } catch (_: Throwable) {
            }
        }
        super.onCleared()
    }

    companion object {
        private const val QUESTION_CONFIRM_WINDOW_MS: Long = 2_500L
        const val TICK_MS: Long = 33L
        const val MAX_TICK_MS: Long = 250L
        const val SILENCE_TENSION_FULL_MS: Long = 9_000L
        const val QR_SIZE_PX: Int = 512
        private const val NANOS_PER_MS: Long = 1_000_000L
        private const val TENSION_EPSILON: Float = 0.01f
        private const val TOAST_MS: Long = 2_600L
        private const val FOCUS_THROTTLE_MS: Long = 350L
        private const val FOCUS_RELEASE_MS: Long = 1_100L
        private const val FOCUS_PULSE_TENSION: Float = 0.8f

        fun factory(
            engine: GameEngineContract,
            network: NetworkContract,
            audio: AudioHapticsContract
        ): ViewModelProvider.Factory = viewModelFactory {
            initializer { GameViewModel(engine, network, audio) }
        }
    }
}
