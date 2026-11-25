package com.themind.game.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.WifiOff
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.themind.game.core.contract.ConnectionStatus
import com.themind.game.core.contract.MindPalette
import com.themind.game.core.model.AiPersonality
import com.themind.game.core.model.GameRules
import com.themind.game.core.model.PlayerPublicInfo
import com.themind.game.ui.components.CosmicBackground
import com.themind.game.ui.components.GlassActionButton
import com.themind.game.ui.state.GameViewModel
import com.themind.game.ui.state.MindUiState

// =================================================================================================
// HOST LOBBY
// =================================================================================================

@Composable
fun HostLobbyScreen(state: MindUiState, vm: GameViewModel, modifier: Modifier = Modifier) {
    val view = state.gameView
    val players = view.players
    val roomCode = view.roomCode.ifEmpty { state.hostInfo?.roomCode.orEmpty() }

    CosmicBackground(pulseTrigger = state.shaderPulseTrigger, modifier = modifier) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .systemBarsPadding()
                .imePadding()
        ) {
            ScreenTopBar(
                title = if (state.isSoloPractice) "SOLO PRACTICE" else "HOST TABLE",
                subtitle = "Room $roomCode · ${players.size} of ${GameRules.MAX_PLAYERS} minds seated",
                onBack = vm::leaveToSplash,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp)
            ) {
                MuteIconButton(isMuted = state.isMuted, onToggle = vm::toggleMute)
                RulesIconButton(onClick = { vm.setRulesVisible(true) })
            }

            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                GlassPanel(modifier = Modifier.fillMaxWidth(), contentPadding = 14.dp) {
                    MindTextField(
                        value = state.playerName,
                        onValueChange = vm::updatePlayerName,
                        label = "Your Mind Name",
                        keyboardOptions = KeyboardOptions(
                            capitalization = KeyboardCapitalization.Words,
                            imeAction = ImeAction.Done
                        )
                    )
                }

                LanJoinCard(state = state, roomCode = roomCode)

                SeatedMindsCard(
                    players = players,
                    localPlayerId = view.localPlayerId,
                    seatedPersonalities = state.seatedAiPersonalities,
                    onAddAi = { vm.addAiMind(it) },
                    onRemove = vm::removePlayer
                )

                GlassPanel(modifier = Modifier.fillMaxWidth()) {
                    SectionLabel("Official setup & mode")
                    Spacer(Modifier.height(8.dp))
                    RulePreview(playerCount = players.size)
                    Spacer(Modifier.height(12.dp))
                    HorizontalDivider(color = MindPalette.GlassBorder.copy(alpha = 0.4f))
                    Spacer(Modifier.height(8.dp))
                    MindSwitchRow(
                        title = "BLIND MODE (EXTREME)",
                        subtitle = "Cards played face-down & checked at end of level",
                        checked = view.isBlindMode,
                        onCheckedChange = vm::setBlindMode
                    )
                }
                Spacer(Modifier.height(4.dp))
            }

            BeginExperimentBar(
                playerCount = players.size,
                canStart = view.canStartGame,
                onBegin = vm::beginExperiment
            )
        }
    }
}

@Composable
private fun LanJoinCard(state: MindUiState, roomCode: String) {
    val info = state.hostInfo
    val guests = info?.connectedGuests ?: 0
    GlassPanel(
        modifier = Modifier.fillMaxWidth(),
        borderColor = MindPalette.AstralCyan.copy(alpha = 0.55f)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            SectionLabel("Instant LAN join", color = MindPalette.AstralCyan)
            Spacer(Modifier.weight(1f))
            TagBadge(
                text = if (guests == 1) "1 GUEST" else "$guests GUESTS",
                color = if (guests > 0) MindPalette.AstralCyan else MindPalette.MistMuted
            )
            Spacer(Modifier.width(6.dp))
            ConnectionStatusChip(
                status = if (state.lanUnavailable) ConnectionStatus.ERROR else state.connectionStatus,
                label = if (state.lanUnavailable) "LAN OFF" else null
            )
        }
        Spacer(Modifier.height(14.dp))
        Box(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
            QrFrame(state = state)
        }
        Spacer(Modifier.height(14.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column(modifier = Modifier.weight(1f)) {
                SectionLabel("Join URL")
                Spacer(Modifier.height(4.dp))
                Text(
                    text = info?.let { "http://${it.ipAddress}:${it.port}" }
                        ?: if (state.lanUnavailable) "Wi-Fi needed" else "Opening table…",
                    color = MindPalette.RabbitWhite,
                    fontFamily = FontFamily.Monospace,
                    fontWeight = FontWeight.Bold,
                    fontSize = 13.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Spacer(Modifier.width(10.dp))
            Column(horizontalAlignment = Alignment.End) {
                SectionLabel("Room code")
                Spacer(Modifier.height(4.dp))
                RoomCodePill(code = roomCode.ifEmpty { "····" }, fontSize = 22.sp)
            }
        }
        Spacer(Modifier.height(12.dp))
        Text(
            text = "Friends on the same Wi-Fi can scan this QR with their camera (no app install needed) or join via IP.",
            color = MindPalette.MistSilver,
            fontSize = 12.sp,
            lineHeight = 17.sp
        )
    }
}

@Composable
private fun QrFrame(state: MindUiState) {
    val qr = state.qrBitmap
    val shape = RoundedCornerShape(22.dp)
    Box(
        modifier = Modifier
            .size(212.dp)
            .clip(shape)
            .background(
                Brush.radialGradient(
                    listOf(MindPalette.AstralCyan.copy(alpha = 0.35f), MindPalette.CosmicViolet.copy(alpha = 0.12f), Color.Transparent)
                )
            )
            .padding(10.dp),
        contentAlignment = Alignment.Center
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .clip(RoundedCornerShape(16.dp))
                .background(Color.White)
                .border(2.dp, MindPalette.AstralCyan.copy(alpha = 0.85f), RoundedCornerShape(16.dp))
                .padding(10.dp),
            contentAlignment = Alignment.Center
        ) {
            when {
                qr != null -> Image(
                    bitmap = qr.asImageBitmap(),
                    contentDescription = "QR code to join this table",
                    filterQuality = FilterQuality.None,
                    modifier = Modifier.fillMaxSize()
                )
                state.lanUnavailable -> Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Icon(Icons.Rounded.WifiOff, contentDescription = null, tint = MindPalette.VoidIndigo, modifier = Modifier.size(40.dp))
                    Spacer(Modifier.height(8.dp))
                    Text(
                        text = "LAN unavailable\nAI Minds still work",
                        color = MindPalette.VoidIndigo,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold,
                        textAlign = TextAlign.Center
                    )
                }
                state.hostInfo != null -> Text(
                    text = state.hostInfo.joinUrl,
                    color = MindPalette.VoidIndigo,
                    fontFamily = FontFamily.Monospace,
                    fontWeight = FontWeight.Bold,
                    fontSize = 13.sp,
                    textAlign = TextAlign.Center
                )
                else -> Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    CircularProgressIndicator(color = MindPalette.CosmicViolet, strokeWidth = 3.dp, modifier = Modifier.size(34.dp))
                    Spacer(Modifier.height(10.dp))
                    Text("Opening LAN table…", color = MindPalette.VoidIndigo, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                }
            }
        }
    }
}

@Composable
private fun SeatedMindsCard(
    players: List<PlayerPublicInfo>,
    localPlayerId: String,
    seatedPersonalities: Set<AiPersonality>,
    onAddAi: (AiPersonality) -> Unit,
    onRemove: (String) -> Unit
) {
    GlassPanel(modifier = Modifier.fillMaxWidth().animateContentSize()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            SectionLabel("Seated minds")
            Spacer(Modifier.weight(1f))
            TagBadge(
                text = "${players.size} / ${GameRules.MAX_PLAYERS}",
                color = if (players.size >= GameRules.MIN_PLAYERS) MindPalette.AstralCyan else MindPalette.SolarGold
            )
        }
        Spacer(Modifier.height(10.dp))
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            players.forEach { player ->
                PlayerRosterRow(
                    player = player,
                    isLocal = player.id == localPlayerId,
                    onRemove = if (!player.isHost && player.id != localPlayerId) {
                        { onRemove(player.id) }
                    } else {
                        null
                    }
                )
            }
            repeat((GameRules.MIN_PLAYERS - players.size).coerceAtLeast(0)) {
                EmptySeatRow()
            }
        }
        AnimatedVisibility(visible = players.size < GameRules.MAX_PLAYERS, enter = fadeIn(), exit = fadeOut()) {
            Column {
                Spacer(Modifier.height(14.dp))
                SectionLabel("+ Add AI Mind", color = MindPalette.EtherealPurple)
                Spacer(Modifier.height(8.dp))
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    AiPersonality.entries.forEach { personality ->
                        AiMindChip(
                            personality = personality,
                            seated = personality in seatedPersonalities,
                            onClick = { onAddAi(personality) }
                        )
                    }
                }
            }
        }
    }
}

@Composable
internal fun PlayerRosterRow(
    player: PlayerPublicInfo,
    isLocal: Boolean,
    onRemove: (() -> Unit)?,
    modifier: Modifier = Modifier
) {
    val accent = Color(player.avatarColorHex)
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(MindPalette.VoidIndigo.copy(alpha = 0.5f))
            .border(1.dp, if (isLocal) MindPalette.AstralCyan.copy(alpha = 0.6f) else MindPalette.GlassBorder.copy(alpha = 0.5f), RoundedCornerShape(16.dp))
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(34.dp)
                .clip(CircleShape)
                .background(Brush.radialGradient(listOf(accent.copy(alpha = 0.85f), accent.copy(alpha = 0.25f))))
                .border(1.5.dp, accent, CircleShape),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = player.name.take(1).uppercase(),
                color = MindPalette.RabbitWhite,
                fontWeight = FontWeight.Black,
                fontSize = 15.sp
            )
        }
        Spacer(Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = player.name,
                    color = MindPalette.RabbitWhite,
                    fontWeight = FontWeight.ExtraBold,
                    fontSize = 15.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false)
                )
                if (!player.isConnected) {
                    Spacer(Modifier.width(6.dp))
                    PulsingDot(color = MindPalette.CrimsonFracture, size = 7.dp)
                }
            }
            Text(
                text = when {
                    player.isAi -> player.aiPersonality?.tagline ?: "AI Mind"
                    player.isHost && isLocal -> "Host · this phone"
                    player.isHost -> "Host"
                    !player.isConnected -> "Reconnecting…"
                    isLocal -> "You · connected over LAN"
                    else -> "Connected over LAN"
                },
                color = MindPalette.MistSilver,
                fontSize = 11.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        Spacer(Modifier.width(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
            when {
                player.isHost -> TagBadge("HOST", MindPalette.SolarGold)
                player.isAi -> TagBadge("AI", accent)
                else -> TagBadge("LAN", MindPalette.ElectricBlue)
            }
            if (isLocal) TagBadge("YOU", MindPalette.AstralCyan)
        }
        if (onRemove != null) {
            Spacer(Modifier.width(6.dp))
            GlassIconButton(
                icon = Icons.Rounded.Close,
                contentDescription = "Remove ${player.name}",
                onClick = onRemove,
                size = 32.dp,
                tint = MindPalette.MistSilver
            )
        }
    }
}

@Composable
private fun EmptySeatRow() {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .border(1.dp, MindPalette.GlassBorder.copy(alpha = 0.35f), RoundedCornerShape(16.dp))
            .padding(horizontal = 12.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        PulsingDot(color = MindPalette.MistMuted, size = 8.dp)
        Spacer(Modifier.width(12.dp))
        Text(
            text = "Empty seat — waiting for a mind",
            color = MindPalette.MistMuted,
            fontSize = 13.sp,
            fontWeight = FontWeight.SemiBold
        )
    }
}

@Composable
private fun AiMindChip(personality: AiPersonality, seated: Boolean, onClick: () -> Unit) {
    val accent = Color(personality.accentHex)
    val shape = RoundedCornerShape(18.dp)
    Column(
        modifier = Modifier
            .width(150.dp)
            .clip(shape)
            .background(
                Brush.verticalGradient(
                    listOf(accent.copy(alpha = if (seated) 0.06f else 0.2f), MindPalette.VoidIndigo.copy(alpha = 0.6f))
                )
            )
            .border(1.dp, accent.copy(alpha = if (seated) 0.25f else 0.7f), shape)
            .clickable(enabled = !seated, role = Role.Button, onClick = onClick)
            .padding(12.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier
                    .size(10.dp)
                    .clip(CircleShape)
                    .background(accent)
            )
            Spacer(Modifier.width(8.dp))
            Text(
                text = personality.displayName,
                color = if (seated) MindPalette.MistMuted else MindPalette.RabbitWhite,
                fontWeight = FontWeight.Black,
                fontSize = 15.sp,
                letterSpacing = 1.sp,
                modifier = Modifier.weight(1f)
            )
            if (!seated) {
                Icon(Icons.Rounded.Add, contentDescription = null, tint = accent, modifier = Modifier.size(18.dp))
            }
        }
        Spacer(Modifier.height(6.dp))
        Text(
            text = personality.tagline,
            color = if (seated) MindPalette.MistMuted else MindPalette.MistSilver,
            fontSize = 11.sp,
            lineHeight = 15.sp,
            maxLines = 2,
            minLines = 2,
            overflow = TextOverflow.Ellipsis
        )
        Spacer(Modifier.height(6.dp))
        Text(
            text = if (seated) "SEATED" else "SEAT MIND",
            color = if (seated) MindPalette.MistMuted else accent,
            fontSize = 10.sp,
            fontWeight = FontWeight.ExtraBold,
            letterSpacing = 1.6.sp
        )
    }
}

@Composable
internal fun RulePreview(playerCount: Int, modifier: Modifier = Modifier) {
    val text = if (playerCount < GameRules.MIN_PLAYERS) {
        "Seat 2–4 minds · 2P: 12 levels · 3P: 10 · 4P: 8"
    } else {
        val n = playerCount.coerceAtMost(GameRules.MAX_PLAYERS)
        val shurikens = GameRules.STARTING_SHURIKENS
        "$n Players · Levels 1–${GameRules.maxLevelFor(n)} · ${GameRules.startingLivesFor(n)} Lives · " +
            "$shurikens Shuriken${if (shurikens == 1) "" else "s"}"
    }
    Column(modifier = modifier) {
        Text(
            text = text,
            color = MindPalette.RabbitWhite,
            fontSize = 15.sp,
            fontWeight = FontWeight.Bold,
            letterSpacing = 0.4.sp
        )
        Spacer(Modifier.height(4.dp))
        Text(
            text = "Rewards: ★ Lv 2 · 5 · 8   ♥ Lv 3 · 6 · 9   (max 5 ♥ · 3 ★)",
            color = MindPalette.MistSilver,
            fontSize = 12.sp
        )
    }
}

@Composable
private fun BeginExperimentBar(playerCount: Int, canStart: Boolean, onBegin: () -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(
                Brush.verticalGradient(listOf(Color.Transparent, MindPalette.VoidIndigo.copy(alpha = 0.92f)))
            )
            .padding(horizontal = 16.dp, vertical = 12.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        AnimatedVisibility(visible = !canStart) {
            Text(
                text = when {
                    playerCount < GameRules.MIN_PLAYERS -> "Add an AI Mind or invite a friend — The Mind needs 2–4 minds."
                    playerCount > GameRules.MAX_PLAYERS -> "Too many minds — at most 4 can sit at the table."
                    else -> "Waiting for the table…"
                },
                color = MindPalette.SolarGold,
                fontSize = 12.sp,
                textAlign = TextAlign.Center,
                modifier = Modifier.padding(bottom = 8.dp)
            )
        }
        GlassActionButton(
            text = "BEGIN EXPERIMENT",
            onClick = onBegin,
            enabled = canStart,
            accentColor = MindPalette.AstralCyan,
            modifier = Modifier.fillMaxWidth()
        )
    }
}

// =================================================================================================
// JOIN LOBBY
// =================================================================================================

@Composable
fun JoinLobbyScreen(state: MindUiState, vm: GameViewModel, modifier: Modifier = Modifier) {
    val connected = state.isClient
    CosmicBackground(pulseTrigger = state.shaderPulseTrigger, modifier = modifier) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .systemBarsPadding()
                .imePadding()
        ) {
            ScreenTopBar(
                title = if (connected) "AT THE TABLE" else "JOIN A TABLE",
                subtitle = if (connected) "Room ${state.gameView.roomCode} · synced with host" else "Same Wi-Fi as the host phone",
                onBack = vm::leaveToSplash,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp)
            ) {
                MuteIconButton(isMuted = state.isMuted, onToggle = vm::toggleMute)
                RulesIconButton(onClick = { vm.setRulesVisible(true) })
            }
            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp, vertical = 4.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                if (connected) {
                    ConnectedLobbyCard(state = state, vm = vm)
                } else {
                    JoinForm(state = state, vm = vm)
                }
            }
        }
    }
}

@Composable
private fun JoinForm(state: MindUiState, vm: GameViewModel) {
    GlassPanel(
        modifier = Modifier.fillMaxWidth(),
        borderColor = MindPalette.CosmicViolet.copy(alpha = 0.6f)
    ) {
        SectionLabel("Your mind", color = MindPalette.EtherealPurple)
        Spacer(Modifier.height(8.dp))
        MindTextField(
            value = state.playerName,
            onValueChange = vm::updatePlayerName,
            label = "Your Name",
            accent = MindPalette.EtherealPurple,
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words, imeAction = ImeAction.Next)
        )
        Spacer(Modifier.height(16.dp))
        SectionLabel("Host table", color = MindPalette.EtherealPurple)
        Spacer(Modifier.height(8.dp))
        MindTextField(
            value = state.joinAddressInput,
            onValueChange = vm::updateJoinAddress,
            label = "Host IP / URL",
            placeholder = "192.168.1.42",
            monospace = true,
            accent = MindPalette.EtherealPurple,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Next)
        )
        Spacer(Modifier.height(10.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            MindTextField(
                value = state.joinPortInput,
                onValueChange = vm::updateJoinPort,
                label = "Port",
                monospace = true,
                accent = MindPalette.EtherealPurple,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Next),
                modifier = Modifier.weight(0.38f)
            )
            MindTextField(
                value = state.joinCodeInput,
                onValueChange = vm::updateJoinCode,
                label = "Room Code",
                placeholder = "optional",
                monospace = true,
                accent = MindPalette.EtherealPurple,
                keyboardOptions = KeyboardOptions(
                    capitalization = KeyboardCapitalization.Characters,
                    keyboardType = KeyboardType.Ascii,
                    imeAction = ImeAction.Go
                ),
                modifier = Modifier.weight(0.62f)
            )
        }
        Spacer(Modifier.height(16.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            ConnectionStatusChip(
                status = when {
                    state.isJoining -> ConnectionStatus.STARTING
                    state.errorBanner != null -> ConnectionStatus.ERROR
                    else -> ConnectionStatus.IDLE
                },
                label = when {
                    state.isJoining -> "REACHING HOST"
                    state.errorBanner != null -> "UNREACHABLE"
                    else -> "NOT CONNECTED"
                }
            )
            Spacer(Modifier.width(10.dp))
            if (state.isJoining) {
                CircularProgressIndicator(color = MindPalette.EtherealPurple, strokeWidth = 2.dp, modifier = Modifier.size(18.dp))
            }
        }
        AnimatedVisibility(visible = state.errorBanner != null && !state.isJoining) {
            Text(
                text = state.errorBanner.orEmpty(),
                color = MindPalette.CrimsonFracture,
                fontSize = 12.sp,
                lineHeight = 16.sp,
                modifier = Modifier.padding(top = 8.dp)
            )
        }
        Spacer(Modifier.height(16.dp))
        GlassActionButton(
            text = if (state.isJoining) "CONNECTING…" else "JOIN THE MIND",
            onClick = vm::joinFriend,
            enabled = !state.isJoining,
            accentColor = MindPalette.CosmicViolet,
            modifier = Modifier.fillMaxWidth()
        )
    }
    GlassPanel(modifier = Modifier.fillMaxWidth(), containerAlpha = 0.55f) {
        SectionLabel("Where do I find this?")
        Spacer(Modifier.height(6.dp))
        Text(
            text = "The host's lobby shows a Join URL and Room Code under the QR code. Both phones must be on the same Wi-Fi. " +
                "Friends without the app can simply scan the host's QR with their camera.",
            color = MindPalette.MistSilver,
            fontSize = 12.sp,
            lineHeight = 17.sp
        )
    }
}

@Composable
private fun ConnectedLobbyCard(state: MindUiState, vm: GameViewModel) {
    val view = state.gameView
    GlassPanel(
        modifier = Modifier.fillMaxWidth(),
        borderColor = MindPalette.AstralCyan.copy(alpha = 0.55f)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            SectionLabel("Synced with host", color = MindPalette.AstralCyan)
            Spacer(Modifier.weight(1f))
            ConnectionStatusChip(status = state.connectionStatus)
        }
        Spacer(Modifier.height(14.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            RoomCodePill(code = view.roomCode.ifEmpty { "····" })
            Spacer(Modifier.width(10.dp))
            if (view.isBlindMode) TagBadge("BLIND MODE", MindPalette.SolarGold)
        }
        Spacer(Modifier.height(14.dp))
        MindTextField(
            value = state.playerName,
            onValueChange = vm::updatePlayerName,
            label = "Your Mind Name",
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words, imeAction = ImeAction.Done)
        )
    }
    GlassPanel(modifier = Modifier.fillMaxWidth().animateContentSize()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            SectionLabel("Seated minds")
            Spacer(Modifier.weight(1f))
            TagBadge("${view.players.size} / ${GameRules.MAX_PLAYERS}", MindPalette.AstralCyan)
        }
        Spacer(Modifier.height(10.dp))
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            view.players.forEach { player ->
                PlayerRosterRow(player = player, isLocal = player.id == view.localPlayerId, onRemove = null)
            }
        }
        Spacer(Modifier.height(12.dp))
        RulePreview(playerCount = view.players.size)
    }
    Column(
        modifier = Modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Spacer(Modifier.height(6.dp))
        BreathingText(
            text = "Synced with Host — waiting for the experiment to begin...",
            color = MindPalette.AstralCyan,
            fontSize = 13.sp,
            letterSpacing = 0.8.sp
        )
        Spacer(Modifier.height(14.dp))
        CompactGlassChip(text = "LEAVE TABLE", onClick = vm::leaveToSplash, accent = MindPalette.CrimsonFracture)
        Spacer(Modifier.height(20.dp))
    }
}
