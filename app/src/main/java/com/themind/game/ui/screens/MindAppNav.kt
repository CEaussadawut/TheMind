package com.themind.game.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.themind.game.core.contract.AudioHapticsContract
import com.themind.game.core.contract.GameEngineContract
import com.themind.game.core.contract.MindPalette
import com.themind.game.core.contract.NetworkContract
import com.themind.game.ui.components.GlassActionButton
import com.themind.game.ui.state.AppScreen
import com.themind.game.ui.state.GameViewModel
import com.themind.game.ui.state.MindUiState
import com.themind.game.ui.state.SessionMode

/**
 * FROZEN ENTRY SIGNATURE — `MindAppRoot(engine, network, audio)`.
 * Hosts the lifecycle-aware [GameViewModel] (so live LAN sessions survive recomposition / recreation)
 * and crossfades between every screen of the experiment.
 */
@Composable
fun MindAppRoot(
    engine: GameEngineContract,
    network: NetworkContract,
    audio: AudioHapticsContract
) {
    val factory = remember(engine, network, audio) { GameViewModel.factory(engine, network, audio) }
    val vm: GameViewModel = viewModel(factory = factory)
    LaunchedEffect(vm, audio) { vm.bindAudio(audio) }
    val state by vm.uiState.collectAsStateWithLifecycle()

    BackHandler(enabled = state.screen != AppScreen.SPLASH || state.showRulesSheet) {
        vm.onBack()
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(MindPalette.VoidIndigo)
    ) {
        AnimatedContent(
            targetState = state.screen,
            transitionSpec = {
                (fadeIn(tween(480)) + scaleIn(tween(480), initialScale = 0.985f)) togetherWith
                    fadeOut(tween(280)) using SizeTransform(clip = false)
            },
            label = "mind_screen"
        ) { screen ->
            when (screen) {
                AppScreen.SPLASH -> SplashTitleScreen(
                    isMuted = state.isMuted,
                    onToggleMute = vm::toggleMute,
                    onShowRules = { vm.setRulesVisible(true) },
                    onHostLan = { vm.startHosting(soloPractice = false) },
                    onOfflineTwoPlayer = vm::openOfflineSetup,
                    onJoinFriend = vm::openJoinLobby,
                    onSoloPractice = { vm.startHosting(soloPractice = true) }
                )
                AppScreen.HOST_LOBBY -> HostLobbyScreen(state = state, vm = vm)
                AppScreen.JOIN_LOBBY -> JoinLobbyScreen(state = state, vm = vm)
                AppScreen.OFFLINE_2P_SETUP -> OfflineTwoPlayerSetupScreen(state = state, vm = vm)
                AppScreen.GAME_TABLE -> GameTableScreen(state = state, vm = vm)
                AppScreen.OFFLINE_2P_TABLE -> OfflineTwoPlayerTableScreen(state = state, vm = vm)
            }
        }

        MindMessageHost(
            toast = state.toastMessage,
            error = state.errorBanner.takeUnless { state.screen == AppScreen.JOIN_LOBBY && !state.isClient },
            onDismissError = vm::dismissError,
            modifier = Modifier
                .align(Alignment.TopCenter)
                .statusBarsPadding()
                .padding(top = 56.dp)
        )

        RulesOverlay(
            visible = state.showRulesSheet,
            onDismiss = { vm.setRulesVisible(false) }
        )

        if (state.showExitDialog) {
            ExitTableDialog(state = state, vm = vm)
        }
    }
}

@Composable
private fun ExitTableDialog(state: MindUiState, vm: GameViewModel) {
    Dialog(onDismissRequest = vm::dismissExit) {
        GlassPanel(
            modifier = Modifier.widthIn(max = 380.dp),
            borderColor = MindPalette.AstralCyan.copy(alpha = 0.5f),
            containerAlpha = 0.97f,
            contentPadding = 22.dp
        ) {
            val (title, body) = when (state.sessionMode) {
                SessionMode.OFFLINE_2P -> "TABLE PAUSED" to "Take a breath. Resume when both minds are ready."
                SessionMode.LAN_CLIENT -> "LEAVE THE TABLE?" to "You'll disconnect from the host's experiment."
                else -> "LEAVE THE TABLE?" to
                    if (state.isSoloPractice) {
                        "Your practice level will end."
                    } else {
                        "Ending the session disconnects every mind at this table."
                    }
            }
            Text(
                text = title,
                color = MindPalette.RabbitWhite,
                fontSize = 20.sp,
                fontWeight = FontWeight.Black,
                letterSpacing = 2.4.sp,
                modifier = Modifier.fillMaxWidth(),
                textAlign = TextAlign.Center
            )
            Spacer(Modifier.height(8.dp))
            Text(
                text = body,
                color = MindPalette.MistSilver,
                fontSize = 13.sp,
                lineHeight = 18.sp,
                modifier = Modifier.fillMaxWidth(),
                textAlign = TextAlign.Center
            )
            Spacer(Modifier.height(20.dp))
            GlassActionButton(
                text = if (state.sessionMode == SessionMode.OFFLINE_2P) "RESUME" else "STAY AT THE TABLE",
                onClick = vm::dismissExit,
                accentColor = MindPalette.AstralCyan,
                modifier = Modifier.fillMaxWidth()
            )
            Spacer(Modifier.height(10.dp))
            when (state.sessionMode) {
                SessionMode.LAN_HOST -> {
                    GlassActionButton(
                        text = "RETURN TO LOBBY",
                        onClick = vm::returnToLobby,
                        accentColor = MindPalette.CosmicViolet,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Spacer(Modifier.height(10.dp))
                    CompactGlassChip(
                        text = "END SESSION",
                        onClick = vm::leaveToSplash,
                        accent = MindPalette.CrimsonFracture,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
                SessionMode.OFFLINE_2P -> {
                    GlassActionButton(
                        text = "NEW 2P SETUP",
                        onClick = vm::returnToLobby,
                        accentColor = MindPalette.CosmicMagenta,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Spacer(Modifier.height(10.dp))
                    CompactGlassChip(
                        text = "MAIN MENU",
                        onClick = vm::leaveToSplash,
                        accent = MindPalette.CrimsonFracture,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
                else -> CompactGlassChip(
                    text = "LEAVE TABLE",
                    onClick = vm::leaveToSplash,
                    accent = MindPalette.CrimsonFracture,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }
    }
}
