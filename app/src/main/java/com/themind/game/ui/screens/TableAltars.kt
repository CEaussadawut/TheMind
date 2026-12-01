package com.themind.game.ui.screens

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.themind.game.R
import com.themind.game.core.contract.MindPalette
import com.themind.game.core.model.BlindRevealSummary
import com.themind.game.core.model.GameRules
import com.themind.game.core.model.LevelReward
import com.themind.game.core.model.PlayedCardRecord
import com.themind.game.core.model.PlayerGameView
import com.themind.game.core.model.PlayerPublicInfo
import com.themind.game.ui.components.GlassActionButton
import com.themind.game.ui.components.LifeRabbitCard
import com.themind.game.ui.components.MindNumberCard
import com.themind.game.ui.components.QuestionCard
import com.themind.game.ui.components.ShurikenCard

/*
 * Phase "altars" shared by GameTableScreen (LAN / solo) and OfflineTwoPlayerTableScreen (same phone).
 */

private val StackRotations = listOf(-5f, 3f, 0f)

/** Last ≤3 played cards fanned with a gentle rotated offset; the newest card drops in with a spring. */
@Composable
internal fun PlayedCardStack(
    centerPile: List<PlayedCardRecord>,
    modifier: Modifier = Modifier,
    cardWidth: Dp = 132.dp
) {
    val visible = centerPile.takeLast(3)
    Box(modifier = modifier, contentAlignment = Alignment.Center) {
        if (visible.isEmpty()) {
            EmptyAltarOutline(width = cardWidth)
        }
        visible.forEachIndexed { index, record ->
            val slot = StackRotations.size - visible.size + index
            val isTop = index == visible.lastIndex
            key(record.timestampMs, record.value, record.playedByPlayerId) {
                PlayedCardEntrance(
                    record = record,
                    rotation = StackRotations[slot],
                    offsetX = ((slot - 2) * 10).dp,
                    dimmed = !isTop,
                    width = cardWidth
                )
            }
        }
    }
}

@Composable
private fun PlayedCardEntrance(
    record: PlayedCardRecord,
    rotation: Float,
    offsetX: Dp,
    dimmed: Boolean,
    width: Dp
) {
    val drop = remember { Animatable(0f) }
    LaunchedEffect(Unit) {
        drop.animateTo(1f, spring(dampingRatio = 0.62f, stiffness = Spring.StiffnessMediumLow))
    }
    val animatedRotation by animateFloatAsState(rotation, tween(320), label = "stack_rotation")
    val dim by animateFloatAsState(if (dimmed) 0.72f else 1f, tween(320), label = "stack_dim")
    MindNumberCard(
        value = record.value,
        isFaceDown = record.wasFaceDown,
        isHighlighted = !dimmed && !record.wasFaceDown,
        modifier = Modifier
            .width(width)
            .graphicsLayer {
                val p = drop.value
                translationX = offsetX.toPx()
                translationY = (1f - p) * -140.dp.toPx()
                scaleX = 1.25f - 0.25f * p
                scaleY = 1.25f - 0.25f * p
                alpha = p.coerceIn(0f, 1f) * dim
                rotationZ = animatedRotation + (1f - p) * 14f
            }
    )
}

/** Glowing dotted outline shown on the altar before the first card of a level lands. */
@Composable
internal fun EmptyAltarOutline(width: Dp, modifier: Modifier = Modifier, label: String = "AWAITING\nFIRST CARD") {
    val transition = rememberInfiniteTransition(label = "altar")
    val glow by transition.animateFloat(
        initialValue = 0.35f,
        targetValue = 0.9f,
        animationSpec = infiniteRepeatable(tween(1800, easing = FastOutSlowInEasing), RepeatMode.Reverse),
        label = "altar_glow"
    )
    Box(
        modifier = modifier
            .width(width)
            .aspectRatio(2f / 3f),
        contentAlignment = Alignment.Center
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val stroke = 2.dp.toPx()
            drawRoundRect(
                color = MindPalette.AstralCyan.copy(alpha = 0.08f * glow),
                cornerRadius = CornerRadius(18.dp.toPx())
            )
            drawRoundRect(
                color = MindPalette.AstralCyan.copy(alpha = glow),
                cornerRadius = CornerRadius(18.dp.toPx()),
                style = Stroke(
                    width = stroke,
                    pathEffect = PathEffect.dashPathEffect(floatArrayOf(4.dp.toPx(), 7.dp.toPx()))
                )
            )
        }
        Text(
            text = label,
            color = MindPalette.AstralCyan.copy(alpha = 0.4f + 0.5f * glow),
            fontSize = if (width < 100.dp) 9.sp else 11.sp,
            fontWeight = FontWeight.ExtraBold,
            letterSpacing = 1.8.sp,
            textAlign = TextAlign.Center,
            lineHeight = 15.sp
        )
    }
}

/** "Played by Maya · 4 cards left" attribution under the altar. */
@Composable
internal fun PlayedAttributionPill(view: PlayerGameView, modifier: Modifier = Modifier) {
    val top = view.centerPile.lastOrNull()
    val remaining = view.cardsRemainingInLevel
    val text = when {
        top == null -> "${remaining.coerceAtLeast(0)} cards in this level · feel the silence"
        top.wasFaceDown -> "${top.playedByName} played face-down · $remaining left"
        else -> "Played by ${top.playedByName} · $remaining left"
    }
    Text(
        text = text,
        modifier = modifier
            .clip(PillShape)
            .background(MindPalette.VoidIndigo.copy(alpha = 0.7f))
            .border(1.dp, MindPalette.GlassBorder, PillShape)
            .padding(horizontal = 14.dp, vertical = 6.dp),
        color = MindPalette.MistSilver,
        fontSize = 12.sp,
        fontWeight = FontWeight.SemiBold,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis
    )
}

/** Concentration ready-checklist pills: who is already holding the table. */
@Composable
internal fun ConcentrationChecklist(players: List<PlayerPublicInfo>, modifier: Modifier = Modifier) {
    Row(
        modifier = modifier,
        horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally)
    ) {
        players.forEach { player ->
            val ready = player.isTouchingTable
            val accent = Color(player.avatarColorHex)
            Row(
                modifier = Modifier
                    .clip(PillShape)
                    .background(if (ready) accent.copy(alpha = 0.22f) else MindPalette.VoidIndigo.copy(alpha = 0.6f))
                    .border(1.dp, if (ready) accent else MindPalette.GlassBorder, PillShape)
                    .padding(horizontal = 9.dp, vertical = 5.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    Modifier
                        .size(7.dp)
                        .clip(CircleShape)
                        .background(if (ready) accent else MindPalette.MistMuted)
                )
                Spacer(Modifier.width(5.dp))
                Text(
                    text = player.name.take(9),
                    color = if (ready) MindPalette.RabbitWhite else MindPalette.MistSilver,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1
                )
            }
        }
    }
}

/** Lives as LifeRabbitCards: shows the current capacity (≥ starting lives) with lost slots dimmed. */
@Composable
internal fun LivesRow(
    lives: Int,
    playerCount: Int,
    modifier: Modifier = Modifier,
    cardModifier: Modifier = Modifier,
    spacing: Dp = 4.dp
) {
    val capacity = maxOf(lives, GameRules.startingLivesFor(playerCount)).coerceAtMost(GameRules.MAX_LIVES)
    Row(modifier = modifier, horizontalArrangement = Arrangement.spacedBy(spacing)) {
        repeat(capacity) { index ->
            LifeRabbitCard(isAlive = index < lives, modifier = cardModifier)
        }
    }
}

@Composable
internal fun ShurikenRow(
    shurikens: Int,
    modifier: Modifier = Modifier,
    cardModifier: Modifier = Modifier,
    isPulsing: Boolean = false,
    onPropose: (() -> Unit)? = null,
    spacing: Dp = 4.dp
) {
    val capacity = maxOf(shurikens, GameRules.STARTING_SHURIKENS).coerceAtMost(GameRules.MAX_SHURIKENS)
    Row(modifier = modifier, horizontalArrangement = Arrangement.spacedBy(spacing)) {
        repeat(capacity) { index ->
            val available = index < shurikens
            ShurikenCard(
                available = available,
                isPulsing = isPulsing && available,
                onClick = if (available) onPropose else null,
                modifier = cardModifier
            )
        }
    }
}

@Composable
internal fun QuestionRow(
    questions: Int,
    modifier: Modifier = Modifier,
    cardModifier: Modifier = Modifier,
    isPulsing: Boolean = false,
    onAsk: (() -> Unit)? = null,
    spacing: Dp = 4.dp
) {
    val capacity = maxOf(questions, GameRules.STARTING_QUESTIONS).coerceAtMost(GameRules.MAX_QUESTIONS)
    Row(modifier = modifier, horizontalArrangement = Arrangement.spacedBy(spacing)) {
        repeat(capacity) { index ->
            val available = index < questions
            QuestionCard(
                available = available,
                isPulsing = isPulsing && available,
                onClick = if (available) onAsk else null,
                modifier = cardModifier
            )
        }
    }
}

/** Question time: play is paused while the players ask each other anything; anyone resumes. */
@Composable
internal fun QuestionTimePanel(
    askedByName: String?,
    onResume: () -> Unit,
    modifier: Modifier = Modifier
) {
    GlassPanel(
        modifier = modifier,
        borderColor = MindPalette.SolarGold.copy(alpha = 0.8f),
        contentPadding = 22.dp
    ) {
        Column(modifier = Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
            SectionLabel("Question card", color = MindPalette.SolarGold)
            Spacer(Modifier.height(6.dp))
            PanelTitle("${(askedByName ?: "A mind").uppercase()} HAS A QUESTION", MindPalette.RabbitWhite, 20.sp)
            Spacer(Modifier.height(20.dp))
            Box(
                modifier = Modifier.graphicsLayer {
                    scaleX = 1.5f
                    scaleY = 1.5f
                },
                contentAlignment = Alignment.Center
            ) {
                QuestionCard(available = true, isPulsing = true)
            }
            Spacer(Modifier.height(28.dp))
            Text(
                text = "The game is paused. Ask each other anything out loud, then resume.",
                color = MindPalette.MistSilver,
                fontSize = 14.sp,
                textAlign = TextAlign.Center,
                lineHeight = 19.sp
            )
            Spacer(Modifier.height(18.dp))
            GlassActionButton(
                text = "RESUME PLAY",
                onClick = onResume,
                accentColor = MindPalette.SolarGold,
                modifier = Modifier.fillMaxWidth()
            )
        }
    }
}

/** A caption printed twice: rotated 180° for the far seat, upright for the near seat. */
@Composable
internal fun MirroredCaption(
    text: String,
    color: Color,
    modifier: Modifier = Modifier,
    fontSize: TextUnit = 13.sp
) {
    Text(
        text = text,
        modifier = modifier.graphicsLayer { rotationZ = 180f },
        color = color,
        fontSize = fontSize,
        fontWeight = FontWeight.ExtraBold,
        letterSpacing = 1.6.sp,
        textAlign = TextAlign.Center
    )
}

@Composable
private fun PanelTitle(text: String, color: Color, fontSize: TextUnit = 24.sp) {
    Text(
        text = text,
        color = color,
        fontSize = fontSize,
        fontWeight = FontWeight.Black,
        letterSpacing = 3.sp,
        textAlign = TextAlign.Center,
        lineHeight = fontSize * 1.15f
    )
}

@Composable
internal fun LevelCompletePanel(
    level: Int,
    maxLevel: Int,
    reward: LevelReward,
    onNextLevel: () -> Unit,
    modifier: Modifier = Modifier
) {
    val bloom = remember { Animatable(0f) }
    LaunchedEffect(level) {
        bloom.snapTo(0f)
        bloom.animateTo(1f, spring(dampingRatio = 0.55f, stiffness = Spring.StiffnessLow))
    }
    GlassPanel(
        modifier = modifier.graphicsLayer {
            scaleX = 0.9f + 0.1f * bloom.value
            scaleY = 0.9f + 0.1f * bloom.value
            alpha = bloom.value.coerceIn(0f, 1f)
        },
        borderColor = MindPalette.SolarGold.copy(alpha = 0.7f),
        contentPadding = 22.dp
    ) {
        Column(modifier = Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
            SectionLabel("Minds in harmony", color = MindPalette.SolarGold)
            Spacer(Modifier.height(6.dp))
            PanelTitle("LEVEL $level COMPLETE", MindPalette.RabbitWhite)
            Spacer(Modifier.height(4.dp))
            Text(
                text = if (level < maxLevel) "Next: Level ${level + 1} of $maxLevel" else "Final level cleared",
                color = MindPalette.MistSilver,
                fontSize = 13.sp
            )
            if (reward != LevelReward.NONE) {
                Spacer(Modifier.height(18.dp))
                Box(
                    modifier = Modifier.graphicsLayer {
                        val s = 0.6f + 0.4f * bloom.value
                        scaleX = s * 1.5f
                        scaleY = s * 1.5f
                    },
                    contentAlignment = Alignment.Center
                ) {
                    when (reward) {
                        LevelReward.LIFE -> LifeRabbitCard(isAlive = true)
                        LevelReward.QUESTION -> QuestionCard(available = true, isPulsing = true)
                        else -> ShurikenCard(available = true, isPulsing = true)
                    }
                }
                Spacer(Modifier.height(26.dp))
                Text(
                    text = when (reward) {
                        LevelReward.LIFE -> "+1 LIFE EARNED"
                        LevelReward.QUESTION -> "+1 QUESTION CARD EARNED"
                        else -> "+1 THROWING STAR EARNED"
                    },
                    color = when (reward) {
                        LevelReward.LIFE -> MindPalette.NeonRose
                        LevelReward.QUESTION -> MindPalette.SolarGold
                        else -> MindPalette.AstralCyan
                    },
                    fontSize = 16.sp,
                    fontWeight = FontWeight.Black,
                    letterSpacing = 2.sp
                )
            }
            Spacer(Modifier.height(20.dp))
            GlassActionButton(
                text = "NEXT LEVEL →",
                onClick = onNextLevel,
                accentColor = MindPalette.SolarGold,
                modifier = Modifier.fillMaxWidth()
            )
        }
    }
}

/** Blind Mode end-of-level reveal: every face-down card flips open in chronological order. */
@Composable
internal fun BlindRevealPanel(
    summary: BlindRevealSummary?,
    lives: Int,
    onContinue: () -> Unit,
    modifier: Modifier = Modifier
) {
    val entries = summary?.entries.orEmpty()
    val revealed = summary?.revealedCount ?: 0
    val complete = summary != null && revealed >= entries.size
    val listState = rememberLazyListState()
    LaunchedEffect(revealed) {
        if (revealed > 0) listState.animateScrollToItem((revealed - 1).coerceAtLeast(0))
    }
    GlassPanel(
        modifier = modifier,
        borderColor = MindPalette.SolarGold.copy(alpha = 0.6f),
        contentPadding = 18.dp
    ) {
        Column(modifier = Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
            SectionLabel("Blind mode", color = MindPalette.SolarGold)
            Spacer(Modifier.height(4.dp))
            PanelTitle(if (complete) "REVEAL COMPLETE" else "THE REVEAL", MindPalette.RabbitWhite, 22.sp)
            Spacer(Modifier.height(14.dp))
            LazyRow(
                state = listState,
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                contentPadding = PaddingValues(horizontal = 8.dp)
            ) {
                itemsIndexed(entries) { index, entry ->
                    val shown = index < revealed
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        MindNumberCard(
                            value = entry.value,
                            isFaceDown = !shown,
                            isErrorCard = shown && entry.isOutOfOrder,
                            isHighlighted = shown && index == revealed - 1 && !entry.isOutOfOrder,
                            modifier = Modifier.width(66.dp)
                        )
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = if (shown) entry.playedByName.take(8) else "#${index + 1}",
                            color = if (shown && entry.isOutOfOrder) MindPalette.CrimsonFracture else MindPalette.MistSilver,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1
                        )
                    }
                }
            }
            Spacer(Modifier.height(14.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                TagBadge(
                    text = "${summary?.mistakesFound ?: 0} OUT OF ORDER",
                    color = if ((summary?.mistakesFound ?: 0) > 0) MindPalette.CrimsonFracture else MindPalette.AstralCyan
                )
                TagBadge(text = "${summary?.livesRemaining ?: lives} LIVES", color = MindPalette.NeonRose)
                TagBadge(text = "$revealed / ${entries.size}", color = MindPalette.SolarGold)
            }
            Spacer(Modifier.height(16.dp))
            GlassActionButton(
                text = if (complete) "CONTINUE" else "REVEALING…",
                onClick = onContinue,
                enabled = complete,
                accentColor = MindPalette.SolarGold,
                modifier = Modifier.fillMaxWidth()
            )
        }
    }
}

@Composable
internal fun VictoryPanel(
    view: PlayerGameView,
    onEnterBlindMode: () -> Unit,
    onPlayAgain: () -> Unit,
    onReturn: () -> Unit,
    returnLabel: String,
    modifier: Modifier = Modifier
) {
    val transition = rememberInfiniteTransition(label = "victory")
    val halo by transition.animateFloat(
        initialValue = 0.94f,
        targetValue = 1.06f,
        animationSpec = infiniteRepeatable(tween(2600, easing = FastOutSlowInEasing), RepeatMode.Reverse),
        label = "victory_halo"
    )
    GlassPanel(
        modifier = modifier,
        borderColor = MindPalette.SolarGold,
        contentPadding = 20.dp
    ) {
        Column(modifier = Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
            Image(
                painter = painterResource(id = R.drawable.art_title_rabbit),
                contentDescription = "The Mind emblem",
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .size(112.dp)
                    .graphicsLayer {
                        scaleX = halo
                        scaleY = halo
                    }
                    .clip(CircleShape)
                    .border(2.dp, MindPalette.SolarGold, CircleShape)
            )
            Spacer(Modifier.height(14.dp))
            SectionLabel(if (view.isBlindMode) "Blind mode conquered" else "Victory", color = MindPalette.SolarGold)
            Spacer(Modifier.height(4.dp))
            PanelTitle("MIND SYNCHRONIZED", MindPalette.RabbitWhite, 22.sp)
            Text(
                text = "ALL ${view.maxLevel} LEVELS CLEARED!",
                color = MindPalette.AstralCyan,
                fontSize = 13.sp,
                fontWeight = FontWeight.ExtraBold,
                letterSpacing = 2.sp
            )
            Spacer(Modifier.height(10.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                TagBadge("${view.lives} LIVES LEFT", MindPalette.NeonRose)
                TagBadge("${view.shurikens} STARS LEFT", MindPalette.AstralCyan)
            }
            if (view.questionsEnabled) {
                Spacer(Modifier.height(6.dp))
                TagBadge("${view.questions} QUESTIONS LEFT", MindPalette.SolarGold)
            }
            Spacer(Modifier.height(16.dp))
            if (!view.isBlindMode) {
                GlassActionButton(
                    text = "ENTER BLIND MODE",
                    onClick = onEnterBlindMode,
                    accentColor = MindPalette.SolarGold,
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(10.dp))
            }
            GlassActionButton(
                text = "PLAY AGAIN",
                onClick = onPlayAgain,
                accentColor = MindPalette.AstralCyan,
                modifier = Modifier.fillMaxWidth()
            )
            Spacer(Modifier.height(10.dp))
            CompactGlassChip(text = returnLabel, onClick = onReturn, modifier = Modifier.fillMaxWidth())
        }
    }
}

@Composable
internal fun DefeatPanel(
    view: PlayerGameView,
    onRetry: () -> Unit,
    onReturn: () -> Unit,
    returnLabel: String,
    modifier: Modifier = Modifier
) {
    GlassPanel(
        modifier = modifier,
        borderColor = MindPalette.CrimsonFracture.copy(alpha = 0.8f),
        contentPadding = 22.dp
    ) {
        Column(modifier = Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
            SectionLabel("The silence broke", color = MindPalette.CrimsonFracture)
            Spacer(Modifier.height(6.dp))
            PanelTitle("SIGNAL LOST", MindPalette.RabbitWhite, 28.sp)
            Spacer(Modifier.height(8.dp))
            Text(
                text = "Level ${view.level} / ${view.maxLevel}",
                color = MindPalette.MistSilver,
                fontSize = 15.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = 1.sp
            )
            Spacer(Modifier.height(4.dp))
            Text(
                text = "Every mind drifts. Breathe, and find the rhythm again.",
                color = MindPalette.MistMuted,
                fontSize = 12.sp,
                textAlign = TextAlign.Center
            )
            Spacer(Modifier.height(18.dp))
            LivesRow(lives = 0, playerCount = view.players.size)
            Spacer(Modifier.height(20.dp))
            GlassActionButton(
                text = "RETRY FROM LEVEL 1",
                onClick = onRetry,
                accentColor = MindPalette.CrimsonFracture,
                modifier = Modifier.fillMaxWidth()
            )
            Spacer(Modifier.height(10.dp))
            CompactGlassChip(text = returnLabel, onClick = onReturn, modifier = Modifier.fillMaxWidth())
        }
    }
}

/** Fallback when a MISTAKE_REVEAL arrives without a summary (keeps the table unblocked). */
@Composable
internal fun MistakeFallbackPanel(lives: Int, onContinue: () -> Unit, modifier: Modifier = Modifier) {
    GlassPanel(modifier = modifier, borderColor = MindPalette.CrimsonFracture) {
        Column(modifier = Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
            PanelTitle("MIND OUT OF SYNC", MindPalette.CrimsonFracture, 20.sp)
            Spacer(Modifier.height(6.dp))
            Text("A card arrived too early. $lives lives remain.", color = MindPalette.RabbitWhite, textAlign = TextAlign.Center)
            Spacer(Modifier.height(16.dp))
            GlassActionButton(text = "CONTINUE", onClick = onContinue, accentColor = MindPalette.CrimsonFracture)
        }
    }
}

/** Shared dimmed scrim behind table overlays. */
@Composable
internal fun TableScrim(alpha: Float = 0.62f, modifier: Modifier = Modifier) {
    Box(
        modifier = modifier
            .fillMaxSize()
            .background(MindPalette.VoidIndigo.copy(alpha = alpha))
    )
}
