package com.themind.game.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.TouchApp
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.themind.game.core.contract.MindPalette
import com.themind.game.core.model.GamePhase
import com.themind.game.core.model.MistakeSummary
import com.themind.game.core.model.PlayerGameView
import com.themind.game.core.model.VoteState
import com.themind.game.ui.components.CardHandFan
import com.themind.game.ui.components.CosmicBackground
import com.themind.game.ui.components.GlassActionButton
import com.themind.game.ui.components.LevelBadgeCard
import com.themind.game.ui.components.MindParticlesOverlay
import com.themind.game.ui.components.MistakeRevealBanner
import com.themind.game.ui.state.GameViewModel
import com.themind.game.ui.state.MindIdentity
import com.themind.game.ui.state.MindUiState

private val TopSeatAccent = MindPalette.CosmicMagenta
private val BottomSeatAccent = MindPalette.AstralCyan

private val SharedOverlayPhases = setOf(
    GamePhase.QUESTION,
    GamePhase.MISTAKE_REVEAL,
    GamePhase.LEVEL_COMPLETE,
    GamePhase.BLIND_REVEAL,
    GamePhase.VICTORY,
    GamePhase.DEFEAT
)

// =================================================================================================
// OFFLINE 2P SETUP
// =================================================================================================

@Composable
fun OfflineTwoPlayerSetupScreen(state: MindUiState, vm: GameViewModel, modifier: Modifier = Modifier) {
    CosmicBackground(pulseTrigger = state.shaderPulseTrigger, modifier = modifier) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .systemBarsPadding()
                .imePadding()
        ) {
            ScreenTopBar(
                title = "2P SAME PHONE",
                subtitle = "Offline · face-to-face · no Wi-Fi needed",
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
                TabletopDiagram(
                    topName = MindIdentity.sanitizeName(state.secondPlayerName, "Player 2"),
                    bottomName = MindIdentity.sanitizeName(state.playerName, "Player 1"),
                    modifier = Modifier.fillMaxWidth()
                )
                GlassPanel(
                    modifier = Modifier.fillMaxWidth(),
                    borderColor = TopSeatAccent.copy(alpha = 0.5f)
                ) {
                    SectionLabel("Top seat · rotated 180°", color = TopSeatAccent)
                    Spacer(Modifier.height(8.dp))
                    MindTextField(
                        value = state.secondPlayerName,
                        onValueChange = vm::updateSecondPlayerName,
                        label = "Player 2 Name",
                        accent = TopSeatAccent,
                        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words, imeAction = ImeAction.Next)
                    )
                    Spacer(Modifier.height(16.dp))
                    SectionLabel("Bottom seat · upright", color = BottomSeatAccent)
                    Spacer(Modifier.height(8.dp))
                    MindTextField(
                        value = state.playerName,
                        onValueChange = vm::updatePlayerName,
                        label = "Player 1 Name",
                        accent = BottomSeatAccent,
                        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words, imeAction = ImeAction.Done)
                    )
                    Spacer(Modifier.height(16.dp))
                    HorizontalDivider(color = MindPalette.GlassBorder.copy(alpha = 0.4f))
                    Spacer(Modifier.height(12.dp))
                    RulePreview(playerCount = 2)
                    Spacer(Modifier.height(8.dp))
                    MindSwitchRow(
                        title = "BLIND MODE (EXTREME)",
                        subtitle = "Cards played face-down & checked at end of level",
                        checked = state.offlineBlindMode,
                        onCheckedChange = vm::setOfflineBlindMode
                    )
                }
                GlassPanel(modifier = Modifier.fillMaxWidth(), containerAlpha = 0.6f) {
                    Row(verticalAlignment = Alignment.Top) {
                        Icon(
                            imageVector = Icons.Rounded.TouchApp,
                            contentDescription = null,
                            tint = MindPalette.SolarGold,
                            modifier = Modifier.size(26.dp)
                        )
                        Spacer(Modifier.width(12.dp))
                        Text(
                            text = "Lay the phone flat between you. Hold PEEK with your hand cupped to secretly check " +
                                "your cards — both players play in real time!",
                            color = MindPalette.RabbitWhite,
                            fontSize = 13.sp,
                            lineHeight = 19.sp
                        )
                    }
                }
                Spacer(Modifier.height(4.dp))
            }
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(Brush.verticalGradient(listOf(Color.Transparent, MindPalette.VoidIndigo.copy(alpha = 0.92f))))
                    .padding(horizontal = 16.dp, vertical = 12.dp)
            ) {
                GlassActionButton(
                    text = "START 2P TABLE",
                    onClick = vm::startOfflineTwoPlayer,
                    accentColor = MindPalette.CosmicMagenta,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }
    }
}

/** A tiny phone-laid-flat diagram: who sits where, with the top seat reading upside-down. */
@Composable
private fun TabletopDiagram(topName: String, bottomName: String, modifier: Modifier = Modifier) {
    Column(modifier = modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        MirroredCaption(text = "↓ ${topName.uppercase()} SITS HERE", color = TopSeatAccent, fontSize = 11.sp)
        Spacer(Modifier.height(8.dp))
        val shape = RoundedCornerShape(20.dp)
        Column(
            modifier = Modifier
                .size(width = 104.dp, height = 176.dp)
                .clip(shape)
                .background(MindPalette.VoidIndigo.copy(alpha = 0.85f))
                .border(1.5.dp, MindPalette.MistSilver.copy(alpha = 0.7f), shape)
                .padding(6.dp)
        ) {
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(topStart = 14.dp, topEnd = 14.dp))
                    .background(TopSeatAccent.copy(alpha = 0.18f)),
                contentAlignment = Alignment.Center
            ) {
                MirroredCaption(text = "P2", color = TopSeatAccent, fontSize = 18.sp)
            }
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(22.dp)
                    .background(MindPalette.DeepCosmos),
                contentAlignment = Alignment.Center
            ) {
                Box(
                    Modifier
                        .size(width = 12.dp, height = 16.dp)
                        .clip(RoundedCornerShape(3.dp))
                        .border(1.dp, MindPalette.SolarGold, RoundedCornerShape(3.dp))
                )
            }
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(bottomStart = 14.dp, bottomEnd = 14.dp))
                    .background(BottomSeatAccent.copy(alpha = 0.18f)),
                contentAlignment = Alignment.Center
            ) {
                Text("P1", color = BottomSeatAccent, fontSize = 18.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = 1.6.sp)
            }
        }
        Spacer(Modifier.height(8.dp))
        Text(
            text = "↑ ${bottomName.uppercase()} SITS HERE",
            color = BottomSeatAccent,
            fontSize = 11.sp,
            fontWeight = FontWeight.ExtraBold,
            letterSpacing = 1.6.sp
        )
    }
}

// =================================================================================================
// OFFLINE 2P SPLIT TABLETOP
// =================================================================================================

/**
 * Face-to-face split table for one phone laid flat: the top seat is rotated 180° for the player across
 * the table, each seat has its own Hold-to-Peek privacy pad, and both Concentration pads accept
 * simultaneous multi-touch.
 */
@Composable
fun OfflineTwoPlayerTableScreen(state: MindUiState, vm: GameViewModel, modifier: Modifier = Modifier) {
    val bottomView = state.gameView
    val topView = state.secondPlayerView
    val bottomId = state.localPlayerId.ifEmpty { MindIdentity.OFFLINE_P1_ID }
    val topId = state.secondLocalPlayerId ?: MindIdentity.OFFLINE_P2_ID

    CosmicBackground(
        tension = state.silenceTension,
        pulseTrigger = state.shaderPulseTrigger,
        isMistakeFlash = state.isMistakeFlash,
        isShurikenSlash = state.isShurikenSlash,
        modifier = modifier
    ) {
        if (topView == null) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                BreathingText(text = "SETTING THE TABLE…", color = MindPalette.MistSilver)
            }
        } else {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .systemBarsPadding()
            ) {
                SeatPanel(
                    view = topView,
                    playerId = topId,
                    accent = TopSeatAccent,
                    vm = vm,
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .graphicsLayer { rotationZ = 180f }
                )
                CenterAltarBand(
                    bottomView = bottomView,
                    topView = topView,
                    isMuted = state.isMuted,
                    vm = vm
                )
                SeatPanel(
                    view = bottomView,
                    playerId = bottomId,
                    accent = BottomSeatAccent,
                    vm = vm,
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                )
            }

            SharedPhaseOverlay(view = bottomView, vm = vm)
        }
        MindParticlesOverlay(trigger = state.particleTrigger)
    }
}

@Composable
private fun SeatPanel(
    view: PlayerGameView,
    playerId: String,
    accent: Color,
    vm: GameViewModel,
    modifier: Modifier = Modifier
) {
    var peeking by remember { mutableStateOf(false) }
    val peekGlow by animateFloatAsState(if (peeking) 1f else 0f, tween(140), label = "peek_glow")
    val handShape = RoundedCornerShape(22.dp)

    Column(modifier = modifier.padding(horizontal = 12.dp, vertical = 6.dp)) {
        SeatHeader(
            view = view,
            accent = accent,
            peeking = peeking,
            onProposeShuriken = { vm.proposeShurikenFor(playerId) },
            onAskQuestion = { vm.askQuestionFor(playerId) }
        )
        Spacer(Modifier.height(6.dp))
        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .clip(handShape)
                .background(accent.copy(alpha = 0.04f + 0.08f * peekGlow))
                .border(1.dp, accent.copy(alpha = 0.12f + 0.6f * peekGlow), handShape),
            contentAlignment = Alignment.Center
        ) {
            when {
                view.myHand.isNotEmpty() -> CardHandFan(
                    cards = view.myHand,
                    canPlay = view.canPlayCard,
                    onPlayLowestCard = { vm.playLowestCardFor(playerId) },
                    onCardHover = vm::onSeatCardHover,
                    isFaceDown = !peeking
                )
                view.phase == GamePhase.PLAYING || view.phase == GamePhase.SHURIKEN_VOTE ->
                    HandEmptyPill(text = "HAND EMPTY — TRUST YOUR PARTNER")
                else -> Text(
                    text = "NO CARDS IN HAND",
                    color = MindPalette.MistMuted,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 1.6.sp
                )
            }
        }
        Spacer(Modifier.height(8.dp))
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(68.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            HoldPad(
                label = "HOLD TO PEEK",
                activeLabel = "PEEKING",
                accent = accent,
                onHoldChanged = { peeking = it },
                enabled = view.myHand.isNotEmpty(),
                caption = "cup your hand",
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
            )
            SeatActionPad(
                view = view,
                playerId = playerId,
                accent = accent,
                vm = vm,
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
            )
        }
    }
}

@Composable
private fun SeatHeader(
    view: PlayerGameView,
    accent: Color,
    peeking: Boolean,
    onProposeShuriken: () -> Unit,
    onAskQuestion: () -> Unit
) {
    val me = view.localPlayer
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(36.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            Modifier
                .size(10.dp)
                .clip(CircleShape)
                .background(accent)
        )
        Spacer(Modifier.width(8.dp))
        Text(
            text = me?.name ?: "Player",
            color = MindPalette.RabbitWhite,
            fontSize = 15.sp,
            fontWeight = FontWeight.ExtraBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.widthIn(max = 120.dp)
        )
        Spacer(Modifier.width(6.dp))
        Text(
            text = "· ${view.myHand.size} ${if (view.myHand.size == 1) "card" else "cards"}",
            color = MindPalette.MistSilver,
            fontSize = 12.sp,
            maxLines = 1
        )
        Spacer(Modifier.width(8.dp))
        AnimatedVisibility(visible = peeking, enter = fadeIn(tween(100)), exit = fadeOut(tween(120))) {
            TagBadge(text = "PEEKING", color = accent)
        }
        Spacer(Modifier.weight(1f))
        if (view.phase == GamePhase.PLAYING) {
            if (view.questionsEnabled) {
                CompactGlassChip(
                    text = "? ASK",
                    onClick = onAskQuestion,
                    enabled = view.canAskQuestion,
                    accent = MindPalette.SolarGold
                )
                Spacer(Modifier.width(6.dp))
            }
            CompactGlassChip(
                text = "★ STAR",
                onClick = onProposeShuriken,
                enabled = view.canProposeShuriken,
                accent = MindPalette.AstralCyan
            )
        }
    }
}

@Composable
private fun SeatActionPad(
    view: PlayerGameView,
    playerId: String,
    accent: Color,
    vm: GameViewModel,
    modifier: Modifier = Modifier
) {
    val me = view.localPlayer
    when (view.phase) {
        GamePhase.CONCENTRATING -> HoldPad(
            label = "HOLD TO SYNC",
            activeLabel = "SYNCING…",
            accent = MindPalette.SolarGold,
            onHoldChanged = { vm.setSeatTableTouch(playerId, it) },
            isActiveExternally = me?.isTouchingTable == true,
            caption = "both thumbs together",
            modifier = modifier
        )
        GamePhase.PLAYING -> SeatTapPad(
            text = "PLAY LOWEST",
            caption = if (view.canPlayCard) "or tap your lowest card" else "hand empty",
            accent = accent,
            enabled = view.canPlayCard,
            onClick = { vm.playLowestCardFor(playerId) },
            modifier = modifier
        )
        GamePhase.SHURIKEN_VOTE -> {
            val vote = me?.shurikenVote ?: VoteState.PENDING
            if (vote == VoteState.PENDING) {
                Row(modifier = modifier, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    SeatTapPad(
                        text = "NO",
                        caption = "decline",
                        accent = MindPalette.CrimsonFracture,
                        onClick = { vm.voteShurikenFor(playerId, false) },
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight()
                    )
                    SeatTapPad(
                        text = "YES ★",
                        caption = "agree",
                        accent = MindPalette.AstralCyan,
                        onClick = { vm.voteShurikenFor(playerId, true) },
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight()
                    )
                }
            } else {
                SeatTapPad(
                    text = if (vote == VoteState.AGREED) "AGREED ✓" else "DECLINED",
                    caption = "waiting for partner",
                    accent = MindPalette.AstralCyan,
                    enabled = false,
                    onClick = {},
                    modifier = modifier
                )
            }
        }
        else -> SeatTapPad(
            text = "· · ·",
            caption = null,
            accent = accent,
            enabled = false,
            onClick = {},
            modifier = modifier
        )
    }
}

@Composable
private fun SeatTapPad(
    text: String,
    caption: String?,
    accent: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true
) {
    val shape = RoundedCornerShape(20.dp)
    val color = if (enabled) accent else MindPalette.MistMuted
    Box(
        modifier = modifier
            .clip(shape)
            .background(
                Brush.verticalGradient(
                    listOf(color.copy(alpha = if (enabled) 0.28f else 0.06f), MindPalette.VoidIndigo.copy(alpha = 0.6f))
                )
            )
            .border(if (enabled) 1.5.dp else 1.dp, color.copy(alpha = if (enabled) 0.9f else 0.3f), shape)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                text = text,
                color = if (enabled) MindPalette.RabbitWhite else MindPalette.MistMuted,
                fontSize = 14.sp,
                fontWeight = FontWeight.Black,
                letterSpacing = 1.4.sp,
                textAlign = TextAlign.Center,
                maxLines = 1
            )
            if (caption != null) {
                Text(
                    text = caption,
                    color = MindPalette.MistSilver.copy(alpha = if (enabled) 0.85f else 0.5f),
                    fontSize = 10.sp,
                    letterSpacing = 0.6.sp,
                    maxLines = 1
                )
            }
        }
    }
}

/**
 * Shared horizontal altar between both seats: Level badge + central card (or the Dual Sync Bridge ring),
 * flanked by mirrored status columns so each player reads lives, stars and controls upright.
 */
@Composable
private fun CenterAltarBand(
    bottomView: PlayerGameView,
    topView: PlayerGameView,
    isMuted: Boolean,
    vm: GameViewModel
) {
    val concentrating = bottomView.phase == GamePhase.CONCENTRATING
    val bottomTouching = bottomView.localPlayer?.isTouchingTable == true
    val topTouching = topView.localPlayer?.isTouchingTable == true

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 172.dp)
    ) {
        SyncBridgeBackdrop(
            concentrating = concentrating,
            topTouching = topTouching,
            bottomTouching = bottomTouching,
            progress = bottomView.concentrationProgress,
            modifier = Modifier.matchParentSize()
        )
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 10.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            SeatStatusColumn(
                view = bottomView,
                isMuted = isMuted,
                vm = vm,
                modifier = Modifier.weight(1f)
            )
            Column(
                modifier = Modifier.padding(horizontal = 6.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                LevelBadgeCard(
                    level = bottomView.level,
                    maxLevel = bottomView.maxLevel,
                    reward = bottomView.nextLevelReward,
                    isBlindMode = bottomView.isBlindMode
                )
                Spacer(Modifier.height(8.dp))
                Box(
                    modifier = Modifier.size(width = 112.dp, height = 108.dp),
                    contentAlignment = Alignment.Center
                ) {
                    if (concentrating) {
                        DualSyncRing(
                            progress = bottomView.concentrationProgress,
                            topTouching = topTouching,
                            bottomTouching = bottomTouching
                        )
                    } else {
                        PlayedCardStack(centerPile = bottomView.centerPile, cardWidth = 70.dp)
                    }
                }
            }
            SeatStatusColumn(
                view = topView,
                isMuted = isMuted,
                vm = vm,
                modifier = Modifier
                    .weight(1f)
                    .graphicsLayer { rotationZ = 180f }
            )
        }
    }
}

@Composable
private fun SeatStatusColumn(
    view: PlayerGameView,
    isMuted: Boolean,
    vm: GameViewModel,
    modifier: Modifier = Modifier
) {
    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(5.dp)) {
        val headline = when (view.phase) {
            GamePhase.SHURIKEN_VOTE -> "★ STAR PROPOSED · VOTE"
            GamePhase.QUESTION -> "? QUESTION TIME · TALK"
            GamePhase.CONCENTRATING -> "HOLD SYNC TOGETHER"
            else -> "LVL ${view.level}/${view.maxLevel}${if (view.isBlindMode) " · BLIND" else ""} · ${view.cardsRemainingInLevel} LEFT"
        }
        Text(
            text = headline,
            color = when (view.phase) {
                GamePhase.SHURIKEN_VOTE -> MindPalette.AstralCyan
                GamePhase.QUESTION, GamePhase.CONCENTRATING -> MindPalette.SolarGold
                else -> MindPalette.MistSilver
            },
            fontSize = 10.sp,
            fontWeight = FontWeight.ExtraBold,
            letterSpacing = 0.8.sp,
            maxLines = 2,
            lineHeight = 13.sp
        )
        LivesRow(
            lives = view.lives,
            playerCount = view.players.size,
            cardModifier = Modifier.size(width = 18.dp, height = 26.dp),
            spacing = 2.dp
        )
        Row(verticalAlignment = Alignment.CenterVertically) {
            ShurikenRow(
                shurikens = view.shurikens,
                cardModifier = Modifier.size(width = 18.dp, height = 25.dp),
                spacing = 3.dp
            )
            if (view.questionsEnabled) {
                Spacer(Modifier.width(6.dp))
                QuestionRow(
                    questions = view.questions,
                    cardModifier = Modifier.size(width = 18.dp, height = 25.dp),
                    spacing = 3.dp
                )
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            MuteIconButton(isMuted = isMuted, onToggle = vm::toggleMute, size = 30.dp)
            RulesIconButton(onClick = { vm.setRulesVisible(true) }, size = 30.dp)
            GlassIconButton(
                icon = Icons.Rounded.Pause,
                contentDescription = "Pause table",
                onClick = vm::requestExit,
                size = 30.dp
            )
        }
    }
}

/** Band backdrop: glass strip whose top/bottom edges light up as each seat holds its sync pad. */
@Composable
private fun SyncBridgeBackdrop(
    concentrating: Boolean,
    topTouching: Boolean,
    bottomTouching: Boolean,
    progress: Float,
    modifier: Modifier = Modifier
) {
    val pulse = rememberInfiniteTransition(label = "bridge")
    val shimmer by pulse.animateFloat(
        initialValue = 0.55f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(700, easing = FastOutSlowInEasing), RepeatMode.Reverse),
        label = "bridge_shimmer"
    )
    val topGlow by animateFloatAsState(if (concentrating && topTouching) 1f else 0f, tween(180), label = "top_glow")
    val bottomGlow by animateFloatAsState(if (concentrating && bottomTouching) 1f else 0f, tween(180), label = "bottom_glow")
    Canvas(modifier = modifier) {
        drawRect(
            brush = Brush.verticalGradient(
                listOf(
                    MindPalette.VoidIndigo.copy(alpha = 0.2f),
                    MindPalette.DeepCosmos.copy(alpha = 0.82f),
                    MindPalette.DeepCosmos.copy(alpha = 0.82f),
                    MindPalette.VoidIndigo.copy(alpha = 0.2f)
                )
            )
        )
        val hairline = 1.dp.toPx()
        drawLine(MindPalette.GlassBorder, Offset(0f, 0f), Offset(size.width, 0f), hairline)
        drawLine(MindPalette.GlassBorder, Offset(0f, size.height), Offset(size.width, size.height), hairline)
        if (!concentrating) return@Canvas

        val thick = 4.dp.toPx()
        val fill = progress.coerceIn(0f, 1f)
        fun edgeBar(y: Float, color: Color, glow: Float) {
            drawLine(color.copy(alpha = 0.18f + 0.35f * glow), Offset(0f, y), Offset(size.width, y), thick)
            if (fill > 0f) {
                val half = size.width / 2f * fill
                drawLine(
                    color = color.copy(alpha = shimmer),
                    start = Offset(size.width / 2f - half, y),
                    end = Offset(size.width / 2f + half, y),
                    strokeWidth = thick * 1.6f,
                    cap = StrokeCap.Round
                )
            }
            if (glow > 0f) {
                drawRect(
                    brush = Brush.verticalGradient(
                        colors = listOf(color.copy(alpha = 0.22f * glow * shimmer), Color.Transparent),
                        startY = y,
                        endY = if (y == 0f) size.height * 0.45f else size.height * 0.55f
                    ),
                    topLeft = Offset(0f, if (y == 0f) 0f else size.height * 0.55f),
                    size = Size(size.width, size.height * 0.45f)
                )
            }
        }
        edgeBar(0f, TopSeatAccent, topGlow)
        edgeBar(size.height, BottomSeatAccent, bottomGlow)
    }
}

/** Circular progress joining both seats; percentage printed for both players. */
@Composable
private fun DualSyncRing(progress: Float, topTouching: Boolean, bottomTouching: Boolean, size: Dp = 104.dp) {
    val both = topTouching && bottomTouching
    val pulse = rememberInfiniteTransition(label = "sync_ring")
    val breathe by pulse.animateFloat(
        initialValue = 0.92f,
        targetValue = 1.04f,
        animationSpec = infiniteRepeatable(tween(if (both) 420 else 1400, easing = FastOutSlowInEasing), RepeatMode.Reverse),
        label = "sync_breathe"
    )
    val percent = (progress.coerceIn(0f, 1f) * 100).toInt()
    Box(
        modifier = Modifier
            .size(size)
            .graphicsLayer {
                scaleX = breathe
                scaleY = breathe
            },
        contentAlignment = Alignment.Center
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val stroke = 6.dp.toPx()
            val inset = stroke / 2f
            val arcSize = Size(this.size.width - stroke, this.size.height - stroke)
            drawCircle(
                brush = Brush.radialGradient(
                    listOf(
                        (if (both) MindPalette.AstralCyan else MindPalette.CosmicViolet).copy(alpha = 0.45f),
                        MindPalette.VoidIndigo.copy(alpha = 0.9f)
                    )
                )
            )
            drawArc(
                color = MindPalette.GlassBorder,
                startAngle = 0f,
                sweepAngle = 360f,
                useCenter = false,
                topLeft = Offset(inset, inset),
                size = arcSize,
                style = Stroke(stroke)
            )
            // Top half lights for the top seat, bottom half for the bottom seat.
            if (topTouching) {
                drawArc(TopSeatAccent.copy(alpha = 0.5f), 180f, 180f, false, Offset(inset, inset), arcSize, style = Stroke(stroke))
            }
            if (bottomTouching) {
                drawArc(BottomSeatAccent.copy(alpha = 0.5f), 0f, 180f, false, Offset(inset, inset), arcSize, style = Stroke(stroke))
            }
            drawArc(
                brush = Brush.sweepGradient(listOf(MindPalette.AstralCyan, MindPalette.CosmicMagenta, MindPalette.AstralCyan)),
                startAngle = -90f,
                sweepAngle = 360f * progress.coerceIn(0f, 1f),
                useCenter = false,
                topLeft = Offset(inset, inset),
                size = arcSize,
                style = Stroke(stroke, cap = StrokeCap.Round)
            )
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            MirroredCaption(text = "SYNC $percent%", color = TopSeatAccent, fontSize = 11.sp)
            Spacer(Modifier.height(10.dp))
            Text(
                text = "SYNC $percent%",
                color = BottomSeatAccent,
                fontSize = 11.sp,
                fontWeight = FontWeight.ExtraBold,
                letterSpacing = 1.6.sp
            )
        }
    }
}

/** Mistake / level complete / blind reveal / victory / defeat shown once in the middle for both players. */
@Composable
private fun SharedPhaseOverlay(view: PlayerGameView, vm: GameViewModel) {
    var lastPhase by remember { mutableStateOf(GamePhase.LEVEL_COMPLETE) }
    var lastMistake by remember { mutableStateOf<MistakeSummary?>(null) }
    if (view.phase in SharedOverlayPhases) lastPhase = view.phase
    view.lastMistake?.let { lastMistake = it }

    AnimatedVisibility(
        visible = view.phase in SharedOverlayPhases,
        enter = fadeIn(tween(280)) + scaleIn(tween(280), initialScale = 0.96f),
        exit = fadeOut(tween(200)) + scaleOut(tween(200), targetScale = 1.02f)
    ) {
        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            TableScrim(alpha = 0.72f)
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .systemBarsPadding()
                    .padding(horizontal = 20.dp, vertical = 16.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                MirroredCaption(
                    text = topSeatCaption(lastPhase, view),
                    color = if (lastPhase == GamePhase.MISTAKE_REVEAL || lastPhase == GamePhase.DEFEAT) {
                        MindPalette.CrimsonFracture
                    } else {
                        MindPalette.SolarGold
                    },
                    fontSize = 15.sp,
                    modifier = Modifier.padding(horizontal = 8.dp)
                )
                Spacer(Modifier.height(14.dp))
                Box(modifier = Modifier.widthIn(max = 420.dp)) {
                    when (lastPhase) {
                        GamePhase.QUESTION -> QuestionTimePanel(
                            askedByName = view.questionAskedByName,
                            onResume = vm::acknowledgeOverlay
                        )
                        GamePhase.MISTAKE_REVEAL -> {
                            val summary = lastMistake
                            if (summary != null) {
                                MistakeRevealBanner(summary = summary, onContinue = vm::acknowledgeOverlay)
                            } else {
                                MistakeFallbackPanel(lives = view.lives, onContinue = vm::acknowledgeOverlay)
                            }
                        }
                        GamePhase.LEVEL_COMPLETE -> LevelCompletePanel(
                            level = view.level,
                            maxLevel = view.maxLevel,
                            reward = view.pendingReward,
                            onNextLevel = vm::acknowledgeOverlay
                        )
                        GamePhase.BLIND_REVEAL -> BlindRevealPanel(
                            summary = view.blindReveal,
                            lives = view.lives,
                            onContinue = vm::acknowledgeOverlay
                        )
                        GamePhase.VICTORY -> VictoryPanel(
                            view = view,
                            onEnterBlindMode = vm::continueIntoBlindMode,
                            onPlayAgain = vm::restartGame,
                            onReturn = vm::returnToLobby,
                            returnLabel = "NEW 2P SETUP"
                        )
                        GamePhase.DEFEAT -> DefeatPanel(
                            view = view,
                            onRetry = vm::restartGame,
                            onReturn = vm::returnToLobby,
                            returnLabel = "NEW 2P SETUP"
                        )
                        else -> Unit
                    }
                }
            }
        }
    }
}

private fun topSeatCaption(phase: GamePhase, view: PlayerGameView): String = when (phase) {
    GamePhase.QUESTION -> "${(view.questionAskedByName ?: "A MIND").uppercase()} HAS A QUESTION · TALK FREELY"
    GamePhase.MISTAKE_REVEAL -> view.lastMistake?.let { "${it.playedByName.uppercase()} PLAYED ${it.playedCard} TOO EARLY · −1 LIFE" }
        ?: "MIND OUT OF SYNC · −1 LIFE"
    GamePhase.LEVEL_COMPLETE -> "LEVEL ${view.level} COMPLETE"
    GamePhase.BLIND_REVEAL -> "THE REVEAL · ${view.blindReveal?.revealedCount ?: 0}/${view.blindReveal?.entries?.size ?: 0}"
    GamePhase.VICTORY -> "MIND SYNCHRONIZED — ALL LEVELS CLEARED!"
    GamePhase.DEFEAT -> "SIGNAL LOST · LEVEL ${view.level}/${view.maxLevel}"
    else -> ""
}
