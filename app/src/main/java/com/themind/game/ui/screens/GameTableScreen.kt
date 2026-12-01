package com.themind.game.ui.screens

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Logout
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.themind.game.core.contract.MindPalette
import com.themind.game.core.model.GamePhase
import com.themind.game.core.model.MistakeSummary
import com.themind.game.core.model.PlayerGameView
import com.themind.game.core.model.VoteState
import com.themind.game.ui.components.CardHandFan
import com.themind.game.ui.components.ConcentrationOrb
import com.themind.game.ui.components.CosmicBackground
import com.themind.game.ui.components.LevelBadgeCard
import com.themind.game.ui.components.MindParticlesOverlay
import com.themind.game.ui.components.MistakeRevealBanner
import com.themind.game.ui.components.PlayerPresenceBar
import com.themind.game.ui.components.ShurikenVoteOverlay
import com.themind.game.ui.state.GameViewModel
import com.themind.game.ui.state.MindUiState

/** Groups phases that share the same central altar so the played stack never jumps mid-overlay. */
private enum class AltarStage { LOBBY, CONCENTRATE, PLAY, LEVEL_COMPLETE, BLIND_REVEAL, VICTORY, DEFEAT }

private fun GamePhase.altarStage(): AltarStage = when (this) {
    GamePhase.LOBBY -> AltarStage.LOBBY
    GamePhase.CONCENTRATING -> AltarStage.CONCENTRATE
    GamePhase.PLAYING, GamePhase.SHURIKEN_VOTE, GamePhase.QUESTION, GamePhase.MISTAKE_REVEAL -> AltarStage.PLAY
    GamePhase.LEVEL_COMPLETE -> AltarStage.LEVEL_COMPLETE
    GamePhase.BLIND_REVEAL -> AltarStage.BLIND_REVEAL
    GamePhase.VICTORY -> AltarStage.VICTORY
    GamePhase.DEFEAT -> AltarStage.DEFEAT
}

internal fun GamePhase.showsHand(): Boolean =
    this == GamePhase.CONCENTRATING || this == GamePhase.PLAYING || this == GamePhase.SHURIKEN_VOTE ||
        this == GamePhase.QUESTION || this == GamePhase.MISTAKE_REVEAL

/**
 * The vertical LAN / Solo game table: HUD → teammate arc → phase altar → hand fan.
 */
@Composable
fun GameTableScreen(state: MindUiState, vm: GameViewModel, modifier: Modifier = Modifier) {
    val view = state.gameView

    CosmicBackground(
        tension = state.silenceTension,
        pulseTrigger = state.shaderPulseTrigger,
        isMistakeFlash = state.isMistakeFlash,
        isShurikenSlash = state.isShurikenSlash,
        modifier = modifier
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .systemBarsPadding()
        ) {
            TableHud(
                view = view,
                isMuted = state.isMuted,
                onToggleMute = vm::toggleMute,
                onShowRules = { vm.setRulesVisible(true) },
                onExit = vm::requestExit,
                onProposeShuriken = vm::proposeShuriken,
                onAskQuestion = vm::askQuestion
            )
            Spacer(Modifier.height(8.dp))
            PlayerPresenceBar(players = view.players, localPlayerId = view.localPlayerId)

            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                contentAlignment = Alignment.Center
            ) {
                AnimatedContent(
                    targetState = view.phase.altarStage(),
                    transitionSpec = {
                        (fadeIn(tween(380)) + scaleIn(tween(380), initialScale = 0.94f)) togetherWith
                            (fadeOut(tween(220)) + scaleOut(tween(220), targetScale = 1.03f)) using
                            SizeTransform(clip = false)
                    },
                    label = "altar_stage"
                ) { stage ->
                    PhaseAltar(stage = stage, state = state, vm = vm)
                }
            }

            AnimatedVisibility(
                visible = view.phase.showsHand(),
                enter = fadeIn(tween(300)) + expandVertically(),
                exit = fadeOut(tween(200)) + shrinkVertically()
            ) {
                HandZone(view = view, vm = vm)
            }
        }

        ShurikenVoteLayer(view = view, onVote = vm::voteShuriken)
        QuestionLayer(view = view, onResume = vm::acknowledgeOverlay)
        MistakeLayer(view = view, onContinue = vm::acknowledgeOverlay)

        MindParticlesOverlay(trigger = state.particleTrigger)
    }
}

@Composable
private fun TableHud(
    view: PlayerGameView,
    isMuted: Boolean,
    onToggleMute: () -> Unit,
    onShowRules: () -> Unit,
    onExit: () -> Unit,
    onProposeShuriken: () -> Unit,
    onAskQuestion: () -> Unit
) {
    Column(modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            LevelBadgeCard(
                level = view.level,
                maxLevel = view.maxLevel,
                reward = view.nextLevelReward,
                isBlindMode = view.isBlindMode
            )
            Spacer(Modifier.weight(1f))
            if (view.questionsEnabled) {
                QuestionRow(
                    questions = view.questions,
                    cardModifier = Modifier.size(width = 34.dp, height = 48.dp),
                    isPulsing = view.canAskQuestion,
                    onAsk = if (view.canAskQuestion) onAskQuestion else null
                )
                Spacer(Modifier.width(10.dp))
            }
            MuteIconButton(isMuted = isMuted, onToggle = onToggleMute, size = 38.dp)
            Spacer(Modifier.width(8.dp))
            RulesIconButton(onClick = onShowRules, size = 38.dp)
            Spacer(Modifier.width(8.dp))
            GlassIconButton(
                icon = Icons.AutoMirrored.Rounded.Logout,
                contentDescription = "Leave table",
                onClick = onExit,
                size = 38.dp
            )
        }
        Spacer(Modifier.height(8.dp))
        Row(verticalAlignment = Alignment.Bottom) {
            LivesRow(lives = view.lives, playerCount = view.players.size)
            Spacer(Modifier.weight(1f))
            ShurikenRow(
                shurikens = view.shurikens,
                isPulsing = view.canProposeShuriken,
                onPropose = if (view.canProposeShuriken) onProposeShuriken else null
            )
        }
    }
}

@Composable
private fun PhaseAltar(stage: AltarStage, state: MindUiState, vm: GameViewModel) {
    val view = state.gameView
    when (stage) {
        AltarStage.LOBBY -> BreathingText(
            text = "RETURNING TO THE LOBBY…",
            color = MindPalette.MistSilver
        )

        AltarStage.CONCENTRATE -> Column(horizontalAlignment = Alignment.CenterHorizontally) {
            ConcentrationOrb(
                progress = view.concentrationProgress,
                isLocalTouching = state.isLocalTouching,
                players = view.players,
                level = view.level,
                isBlindMode = view.isBlindMode,
                onTouchChanged = vm::setTableTouch
            )
            Spacer(Modifier.height(22.dp))
            BreathingText(
                text = "SILENCE — ALL MINDS HOLD TOGETHER",
                color = MindPalette.AstralCyan,
                fontSize = 12.sp,
                letterSpacing = 2.4.sp
            )
            Spacer(Modifier.height(12.dp))
            ConcentrationChecklist(players = view.players, modifier = Modifier.padding(horizontal = 12.dp))
        }

        AltarStage.PLAY -> Column(horizontalAlignment = Alignment.CenterHorizontally) {
            PlayedCardStack(centerPile = view.centerPile, cardWidth = 132.dp)
            Spacer(Modifier.height(18.dp))
            PlayedAttributionPill(view = view)
            if (view.phase == GamePhase.PLAYING && view.centerPile.isEmpty() && view.myHand.isNotEmpty()) {
                Spacer(Modifier.height(10.dp))
                BreathingText(
                    text = "TAP OR FLICK YOUR LOWEST CARD WHEN THE SILENCE FEELS RIGHT",
                    color = MindPalette.MistSilver,
                    fontSize = 10.sp,
                    letterSpacing = 1.4.sp,
                    modifier = Modifier.padding(horizontal = 28.dp)
                )
            }
        }

        AltarStage.LEVEL_COMPLETE -> AltarPanelBox {
            LevelCompletePanel(
                level = view.level,
                maxLevel = view.maxLevel,
                reward = view.pendingReward,
                onNextLevel = vm::acknowledgeOverlay
            )
        }

        AltarStage.BLIND_REVEAL -> AltarPanelBox {
            BlindRevealPanel(summary = view.blindReveal, lives = view.lives, onContinue = vm::acknowledgeOverlay)
        }

        AltarStage.VICTORY -> AltarPanelBox {
            VictoryPanel(
                view = view,
                onEnterBlindMode = vm::continueIntoBlindMode,
                onPlayAgain = vm::restartGame,
                onReturn = vm::returnToLobby,
                returnLabel = "RETURN TO LOBBY"
            )
        }

        AltarStage.DEFEAT -> AltarPanelBox {
            DefeatPanel(
                view = view,
                onRetry = vm::restartGame,
                onReturn = vm::returnToLobby,
                returnLabel = "RETURN TO LOBBY"
            )
        }
    }
}

@Composable
private fun AltarPanelBox(content: @Composable () -> Unit) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 12.dp),
        contentAlignment = Alignment.Center
    ) {
        Box(modifier = Modifier.widthIn(max = 420.dp)) { content() }
    }
}

@Composable
private fun HandZone(view: PlayerGameView, vm: GameViewModel) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(bottom = 10.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        val caption = when {
            view.phase == GamePhase.CONCENTRATING -> "STUDY YOUR HAND · THEN HOLD THE ORB"
            view.canPlayCard && view.myHand.size == 1 -> "YOUR LAST CARD · PLAY IT WHEN IT FEELS RIGHT"
            view.canPlayCard -> "YOUR HAND · ${view.myHand.size} CARDS · LOWEST PLAYS FIRST"
            view.myHand.isNotEmpty() -> "YOUR HAND · ${view.myHand.size} CARDS"
            else -> null
        }
        if (view.phase == GamePhase.PLAYING && view.myHand.isEmpty()) {
            HandEmptyPill()
        } else {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(184.dp),
                contentAlignment = Alignment.BottomCenter
            ) {
                CardHandFan(
                    cards = view.myHand,
                    canPlay = view.canPlayCard,
                    onPlayLowestCard = vm::playLowestCard,
                    onCardHover = vm::onCardHover
                )
            }
        }
        if (caption != null) {
            Spacer(Modifier.height(6.dp))
            Text(
                text = caption,
                color = MindPalette.MistSilver.copy(alpha = 0.8f),
                fontSize = 10.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = 1.6.sp,
                textAlign = TextAlign.Center
            )
        }
    }
}

@Composable
internal fun HandEmptyPill(modifier: Modifier = Modifier, text: String = "HAND EMPTY — TRUST YOUR TEAMMATES") {
    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(120.dp),
        contentAlignment = Alignment.Center
    ) {
        Box(
            modifier = Modifier
                .clip(PillShape)
                .background(MindPalette.AstralCyan.copy(alpha = 0.1f))
                .border(1.dp, MindPalette.AstralCyan.copy(alpha = 0.6f), PillShape)
                .padding(horizontal = 20.dp, vertical = 12.dp)
        ) {
            BreathingText(
                text = text,
                color = MindPalette.AstralCyan,
                fontSize = 12.sp,
                letterSpacing = 1.8.sp
            )
        }
    }
}

@Composable
private fun ShurikenVoteLayer(view: PlayerGameView, onVote: (Boolean) -> Unit) {
    var lastProposer by remember { mutableStateOf("A mind") }
    view.shurikenProposedByName?.let { lastProposer = it }
    AnimatedVisibility(
        visible = view.phase == GamePhase.SHURIKEN_VOTE,
        enter = fadeIn(tween(260)),
        exit = fadeOut(tween(220))
    ) {
        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            TableScrim(alpha = 0.55f)
            ShurikenVoteOverlay(
                proposedByName = lastProposer,
                players = view.players,
                localVote = view.localPlayer?.shurikenVote ?: VoteState.PENDING,
                onVote = onVote
            )
        }
    }
}

@Composable
private fun QuestionLayer(view: PlayerGameView, onResume: () -> Unit) {
    var lastAsker by remember { mutableStateOf<String?>(null) }
    view.questionAskedByName?.let { lastAsker = it }
    AnimatedVisibility(
        visible = view.phase == GamePhase.QUESTION,
        enter = fadeIn(tween(240)),
        exit = fadeOut(tween(220))
    ) {
        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            TableScrim(alpha = 0.6f)
            QuestionTimePanel(
                askedByName = lastAsker,
                onResume = onResume,
                modifier = Modifier
                    .padding(24.dp)
                    .widthIn(max = 420.dp)
            )
        }
    }
}

@Composable
private fun MistakeLayer(view: PlayerGameView, onContinue: () -> Unit) {
    var lastMistake by remember { mutableStateOf<MistakeSummary?>(null) }
    view.lastMistake?.let { lastMistake = it }
    AnimatedVisibility(
        visible = view.phase == GamePhase.MISTAKE_REVEAL,
        enter = fadeIn(tween(240)),
        exit = fadeOut(tween(220))
    ) {
        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            TableScrim(alpha = 0.6f)
            val summary = lastMistake
            if (summary != null) {
                MistakeRevealBanner(summary = summary, onContinue = onContinue)
            } else {
                MistakeFallbackPanel(lives = view.lives, onContinue = onContinue, modifier = Modifier.padding(24.dp))
            }
        }
    }
}
