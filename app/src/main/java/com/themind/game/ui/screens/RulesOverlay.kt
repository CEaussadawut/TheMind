package com.themind.game.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.themind.game.core.contract.MindPalette
import com.themind.game.core.model.GameRules
import com.themind.game.ui.components.LifeRabbitCard
import com.themind.game.ui.components.MindCardBack
import com.themind.game.ui.components.MindNumberCard
import com.themind.game.ui.components.ShurikenCard

/**
 * Illustrated rules sheet for The Mind: slides up from the bottom, closes on scrim tap,
 * close button, system back (handled by the root) or a downward drag on the handle.
 */
@Composable
fun RulesOverlay(visible: Boolean, onDismiss: () -> Unit, modifier: Modifier = Modifier) {
    Box(modifier = modifier.fillMaxSize()) {
        AnimatedVisibility(visible = visible, enter = fadeIn(tween(240)), exit = fadeOut(tween(220))) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(MindPalette.VoidIndigo.copy(alpha = 0.72f))
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = onDismiss
                    )
            )
        }
        AnimatedVisibility(
            visible = visible,
            enter = slideInVertically(tween(380)) { it } + fadeIn(tween(240)),
            exit = slideOutVertically(tween(260)) { it } + fadeOut(tween(200)),
            modifier = Modifier.align(Alignment.BottomCenter)
        ) {
            RulesSheet(onDismiss = onDismiss)
        }
    }
}

@Composable
private fun RulesSheet(onDismiss: () -> Unit) {
    var dragOffset by remember { mutableFloatStateOf(0f) }
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .statusBarsPadding()
            .fillMaxHeight(0.92f)
            .graphicsLayer { translationY = dragOffset.coerceAtLeast(0f) },
        shape = RoundedCornerShape(topStart = 30.dp, topEnd = 30.dp),
        color = MindPalette.DeepCosmos.copy(alpha = 0.98f),
        border = BorderStroke(1.dp, MindPalette.GlassBorder)
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            // Drag handle + header (drag down to close).
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .pointerInput(Unit) {
                        detectVerticalDragGestures(
                            onDragEnd = {
                                if (dragOffset > 140.dp.toPx()) onDismiss() else dragOffset = 0f
                            },
                            onDragCancel = { dragOffset = 0f },
                            onVerticalDrag = { change, amount ->
                                change.consume()
                                dragOffset = (dragOffset + amount).coerceAtLeast(0f)
                            }
                        )
                    }
                    .padding(horizontal = 20.dp, vertical = 10.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Box(
                    Modifier
                        .size(width = 44.dp, height = 5.dp)
                        .clip(CircleShape)
                        .background(MindPalette.MistMuted)
                )
                Spacer(Modifier.height(12.dp))
                Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "HOW TO PLAY",
                            color = MindPalette.RabbitWhite,
                            fontSize = 22.sp,
                            fontWeight = FontWeight.Black,
                            letterSpacing = 3.sp
                        )
                        Text(
                            text = "THE MIND · Wolfgang Warsch",
                            color = MindPalette.AstralCyan,
                            fontSize = 12.sp,
                            letterSpacing = 1.4.sp
                        )
                    }
                    GlassIconButton(
                        icon = Icons.Rounded.Close,
                        contentDescription = "Close rules",
                        onClick = onDismiss,
                        tint = MindPalette.RabbitWhite
                    )
                }
            }

            Column(
                modifier = Modifier
                    .weight(1f)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 18.dp)
                    .navigationBarsPadding(),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                RuleSection(
                    number = "01",
                    title = "The Golden Rule",
                    accent = MindPalette.AstralCyan,
                    body = "Absolute silence. No talking, no signals, no turns. Together you play every card into ONE " +
                        "ascending pile from 1 to 100 — guided only by the feeling of time passing.",
                    illustration = {
                        MiniCard(12)
                        ArrowGlyph()
                        MiniCard(37)
                        ArrowGlyph()
                        MiniCard(81)
                    }
                )
                RuleSection(
                    number = "02",
                    title = "Each Level",
                    accent = MindPalette.EtherealPurple,
                    body = "On level N every mind receives N cards. Before play, all minds hold the Concentration Orb " +
                        "together — when everyone is steady, the silence begins. Clear all hands to complete the level.",
                    illustration = {
                        ConcentrationGlyph()
                    }
                )
                RuleSection(
                    number = "03",
                    title = "Setup",
                    accent = MindPalette.SolarGold,
                    body = "Every team starts with ${GameRules.STARTING_SHURIKENS} throwing star.",
                    illustration = null
                ) {
                    SetupTable()
                }
                RuleSection(
                    number = "04",
                    title = "Mistakes",
                    accent = MindPalette.CrimsonFracture,
                    body = "If a card is played while anyone still holds a lower one, the team loses a life. Every lower " +
                        "card is revealed and discarded, then play continues. Lose your last life and the signal is lost.",
                    illustration = {
                        MiniCard(45)
                        ArrowGlyph()
                        MiniCard(31, isError = true)
                    }
                )
                RuleSection(
                    number = "05",
                    title = "Level Rewards",
                    accent = MindPalette.NeonRose,
                    body = "Clearing levels 2, 5 and 8 grants a throwing star. Clearing levels 3, 6 and 9 grants a life. " +
                        "You can hold at most ${GameRules.MAX_LIVES} lives and ${GameRules.MAX_SHURIKENS} throwing stars.",
                    illustration = {
                        RewardGlyph(label = "LV 3 · 6 · 9") { LifeRabbitCard(isAlive = true) }
                        Spacer(Modifier.width(18.dp))
                        RewardGlyph(label = "LV 2 · 5 · 8") { ShurikenCard(available = true) }
                    }
                )
                RuleSection(
                    number = "06",
                    title = "Throwing Stars",
                    accent = MindPalette.AstralCyan,
                    body = "Any mind may propose a throwing star by tapping one. If every mind agrees, each player discards " +
                        "their lowest card face-up — precious information for the silence ahead. A single decline cancels it.",
                    illustration = {
                        ShurikenCard(available = true, isPulsing = true)
                        ArrowGlyph()
                        MiniCard(8)
                        Spacer(Modifier.width(6.dp))
                        MiniCard(23)
                    }
                )
                RuleSection(
                    number = "07",
                    title = "Blind Mode",
                    accent = MindPalette.SolarGold,
                    body = "The extreme challenge: cards are played face-down. At the end of each level they are revealed " +
                        "in order — every card out of sequence costs a life. Enable it in the lobby or unlock it after victory.",
                    illustration = {
                        MindCardBack(modifier = Modifier.width(48.dp))
                        Spacer(Modifier.width(6.dp))
                        MindCardBack(modifier = Modifier.width(48.dp))
                        ArrowGlyph()
                        MiniCard(19)
                        Spacer(Modifier.width(6.dp))
                        MiniCard(54)
                    }
                )
                RuleSection(
                    number = "08",
                    title = "Same-Phone Duel",
                    accent = MindPalette.CosmicMagenta,
                    body = "Lay the phone flat between two players. Cards stay face-down — hold PEEK (hand cupped) to glimpse " +
                        "yours, tap PLAY LOWEST or your lowest card to play, and both hold SYNC to concentrate.",
                    illustration = null
                )
                Spacer(Modifier.height(18.dp))
            }
        }
    }
}

@Composable
private fun RuleSection(
    number: String,
    title: String,
    accent: Color,
    body: String,
    illustration: (@Composable RowScope.() -> Unit)?,
    extra: (@Composable ColumnScope.() -> Unit)? = null
) {
    val shape = RoundedCornerShape(22.dp)
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(
                Brush.verticalGradient(listOf(accent.copy(alpha = 0.1f), MindPalette.VoidIndigo.copy(alpha = 0.55f)))
            )
            .border(1.dp, accent.copy(alpha = 0.35f), shape)
            .padding(16.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = number,
                color = accent,
                fontSize = 13.sp,
                fontWeight = FontWeight.Black,
                letterSpacing = 1.sp
            )
            Spacer(Modifier.width(10.dp))
            Text(
                text = title.uppercase(),
                color = MindPalette.RabbitWhite,
                fontSize = 15.sp,
                fontWeight = FontWeight.Black,
                letterSpacing = 2.sp
            )
        }
        Spacer(Modifier.height(8.dp))
        Text(text = body, color = MindPalette.MistSilver, fontSize = 13.sp, lineHeight = 19.sp)
        if (illustration != null) {
            Spacer(Modifier.height(14.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically,
                content = illustration
            )
        }
        if (extra != null) {
            Spacer(Modifier.height(12.dp))
            extra()
        }
    }
}

@Composable
private fun MiniCard(value: Int, isError: Boolean = false) {
    MindNumberCard(
        value = value,
        isErrorCard = isError,
        modifier = Modifier.width(56.dp)
    )
}

@Composable
private fun ArrowGlyph() {
    Text(
        text = "→",
        color = MindPalette.MistSilver,
        fontSize = 20.sp,
        fontWeight = FontWeight.Bold,
        modifier = Modifier.padding(horizontal = 8.dp)
    )
}

@Composable
private fun RewardGlyph(label: String, card: @Composable () -> Unit) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        card()
        Spacer(Modifier.height(6.dp))
        Text(label, color = MindPalette.RabbitWhite, fontSize = 11.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.sp)
    }
}

@Composable
private fun ConcentrationGlyph() {
    Box(
        modifier = Modifier
            .size(76.dp)
            .clip(CircleShape)
            .background(
                Brush.radialGradient(listOf(MindPalette.AstralCyan.copy(alpha = 0.5f), MindPalette.DeepCosmos))
            )
            .border(2.dp, MindPalette.AstralCyan, CircleShape),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = "HOLD",
            color = MindPalette.RabbitWhite,
            fontSize = 12.sp,
            fontWeight = FontWeight.Black,
            letterSpacing = 2.sp
        )
    }
}

@Composable
private fun SetupTable() {
    val shape = RoundedCornerShape(14.dp)
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .border(1.dp, MindPalette.GlassBorder, shape)
    ) {
        SetupRow(listOf("MINDS", "LEVELS", "LIVES", "STARS"), header = true)
        (GameRules.MIN_PLAYERS..GameRules.MAX_PLAYERS).forEach { n ->
            SetupRow(
                listOf(
                    "${n}P",
                    "1–${GameRules.maxLevelFor(n)}",
                    "${GameRules.startingLivesFor(n)}",
                    "${GameRules.STARTING_SHURIKENS}"
                ),
                header = false
            )
        }
    }
}

@Composable
private fun SetupRow(cells: List<String>, header: Boolean) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(if (header) MindPalette.SolarGold.copy(alpha = 0.14f) else Color.Transparent)
            .padding(vertical = 9.dp)
    ) {
        cells.forEach { cell ->
            Text(
                text = cell,
                modifier = Modifier.weight(1f),
                color = if (header) MindPalette.SolarGold else MindPalette.RabbitWhite,
                fontSize = if (header) 11.sp else 14.sp,
                fontWeight = if (header) FontWeight.ExtraBold else FontWeight.Bold,
                letterSpacing = if (header) 1.6.sp else 0.5.sp,
                textAlign = TextAlign.Center
            )
        }
    }
}
