package com.themind.game.ui.components

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.themind.game.R
import com.themind.game.core.contract.MindPalette
import com.themind.game.core.model.MistakeSummary
import com.themind.game.core.model.PlayerPublicInfo
import com.themind.game.core.model.VoteState
import com.themind.game.ui.shaders.drawAura
import com.themind.game.ui.shaders.mindAura
import com.themind.game.ui.shaders.rememberLoopPhase
import com.themind.game.ui.theme.MindFonts
import com.themind.game.ui.theme.MindShapes
import com.themind.game.ui.theme.MindTextStyles
import kotlin.math.PI
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

// ---------------------------------------------------------------------------------------------
// Player presence
// ---------------------------------------------------------------------------------------------

@Composable
internal fun PresenceBar(players: List<PlayerPublicInfo>, localPlayerId: String, modifier: Modifier) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.Top
    ) {
        players.forEach { player ->
            key(player.id) {
                PlayerPod(
                    player = player,
                    isLocal = player.id == localPlayerId,
                    modifier = Modifier
                        .weight(1f, fill = false)
                        .widthIn(max = 124.dp)
                        .fillMaxWidth()
                )
            }
        }
    }
}

@Composable
private fun PlayerPod(player: PlayerPublicInfo, isLocal: Boolean, modifier: Modifier) {
    val avatar = Color(player.avatarColorHex)
    val accent = if (isLocal) MindPalette.AstralCyan else avatar
    val tension = animateFloatAsState(player.focusTension.coerceIn(0f, 1f), tween(500), label = "pod_tension")
    val touching = animateFloatAsState(if (player.isTouchingTable) 1f else 0f, tween(300), label = "pod_touch")
    val phase = rememberLoopPhase(2200, "pod_phase")
    val dim = if (player.isConnected) 1f else 0.45f
    val role = when {
        isLocal -> "YOU"
        player.isAi -> "AI · ${player.aiPersonality?.displayName?.uppercase() ?: "MIND"}"
        player.isHost -> "HOST"
        !player.isConnected -> "OFFLINE"
        else -> "LAN"
    }

    Column(
        modifier = modifier
            .mindAura(
                color = avatar,
                cornerRadius = 18.dp,
                spread = 22.dp,
                intensity = { tension.value * 0.95f + touching.value * 0.25f },
                phase = { phase.value }
            )
            .clip(MindShapes.Pod)
            .cosmicGlass(
                accent = accent,
                cornerRadius = 18.dp,
                bloom = if (isLocal) 0.75f else 0.4f,
                borderBoost = if (isLocal) 0.2f else 0f
            )
            .semantics {
                contentDescription = "${player.name}, $role, ${player.cardCount} cards" +
                    (if (player.isTouchingTable) ", touching the table" else "") +
                    (if (!player.isConnected) ", disconnected" else "")
            }
            .padding(horizontal = 8.dp, vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        AvatarOrb(player = player, color = avatar, touching = { touching.value }, modifier = Modifier.size(34.dp))
        Spacer(Modifier.height(5.dp))
        Text(
            text = player.name,
            fontFamily = MindFonts.Display,
            fontWeight = FontWeight.Bold,
            fontSize = 12.sp,
            color = MindPalette.RabbitWhite.copy(alpha = dim),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center
        )
        Text(
            text = role,
            style = MindTextStyles.OverlineCaps.copy(fontSize = 8.sp, letterSpacing = 1.4.sp),
            color = (if (isLocal) MindPalette.AstralCyan else MindPalette.MistSilver).copy(alpha = 0.85f * dim),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        Spacer(Modifier.height(5.dp))
        MiniHand(count = player.cardCount, accent = accent, modifier = Modifier.height(18.dp))
    }
}

@Composable
private fun AvatarOrb(player: PlayerPublicInfo, color: Color, touching: () -> Float, modifier: Modifier) {
    val initial = player.name.trim().firstOrNull()?.uppercaseChar()?.toString() ?: "?"
    Box(
        modifier = modifier.drawBehind {
            val r = size.minDimension / 2f
            val t = touching()
            if (t > 0.01f) {
                drawCircle(
                    Brush.radialGradient(listOf(MindPalette.AstralCyan.copy(alpha = 0.55f * t), Color.Transparent), radius = r * 1.8f),
                    radius = r * 1.8f
                )
            }
            drawCircle(
                Brush.radialGradient(
                    listOf(lerp(color, Color.White, 0.4f), color, lerp(color, MindPalette.VoidIndigo, 0.6f)),
                    center = center - Offset(r * 0.35f, r * 0.35f),
                    radius = r * 1.5f
                ),
                radius = r,
                alpha = if (player.isConnected) 1f else 0.45f
            )
            drawCircle(
                lerp(Color.White.copy(alpha = 0.35f), MindPalette.AstralCyan, t),
                radius = r - 0.75.dp.toPx(),
                style = Stroke((1.2f + 1.3f * t).dp.toPx())
            )
            val dotR = r * 0.26f
            val dotC = Offset(size.width - dotR * 0.9f, size.height - dotR * 0.9f)
            val status = when {
                !player.isConnected -> MindPalette.CrimsonFracture
                player.isAi -> MindPalette.EtherealPurple
                else -> Color(0xFF4ADE80)
            }
            drawCircle(MindPalette.VoidIndigo, radius = dotR + 1.5.dp.toPx(), center = dotC)
            drawCircle(status, radius = dotR, center = dotC)
        },
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = initial,
            fontFamily = MindFonts.Display,
            fontWeight = FontWeight.Black,
            fontSize = 15.sp,
            color = MindPalette.VoidIndigo.copy(alpha = 0.9f)
        )
    }
}

/** Fanned mini card-backs matching a player's card count. */
@Composable
private fun MiniHand(count: Int, accent: Color, modifier: Modifier) {
    Row(modifier = modifier, verticalAlignment = Alignment.CenterVertically) {
        val shown = min(count, 8)
        if (shown > 0) {
            Canvas(modifier = Modifier.width((10 + (shown - 1) * 5).dp).height(18.dp)) {
                val cw = 9.dp.toPx()
                val ch = 13.dp.toPx()
                val step = 5.dp.toPx()
                for (i in 0 until shown) {
                    val t = if (shown == 1) 0f else i / (shown - 1f) - 0.5f
                    val cx = cw / 2f + i * step
                    rotate(degrees = t * 22f, pivot = Offset(cx, size.height)) {
                        val tl = Offset(cx - cw / 2f, (size.height - ch) / 2f + kotlin.math.abs(t) * 2f)
                        drawRoundRect(
                            Brush.verticalGradient(
                                listOf(MindPalette.NebulaIndigo, lerp(MindPalette.CosmicViolet, MindPalette.VoidIndigo, 0.4f)),
                                startY = tl.y,
                                endY = tl.y + ch
                            ),
                            topLeft = tl,
                            size = Size(cw, ch),
                            cornerRadius = CornerRadius(2.dp.toPx())
                        )
                        drawRoundRect(
                            MindPalette.MistSilver.copy(alpha = 0.75f),
                            topLeft = tl,
                            size = Size(cw, ch),
                            cornerRadius = CornerRadius(2.dp.toPx()),
                            style = Stroke(max(1f, 0.7.dp.toPx()))
                        )
                        drawCircle(Color.White.copy(alpha = 0.85f), radius = 1.1.dp.toPx(), center = tl + Offset(cw / 2f, ch / 2f))
                    }
                }
            }
            Spacer(Modifier.width(4.dp))
        }
        Text(
            text = if (count > 0) "×$count" else "EMPTY",
            fontFamily = MindFonts.Condensed,
            fontWeight = FontWeight.Bold,
            fontSize = if (count > 0) 12.sp else 9.sp,
            letterSpacing = if (count > 0) 0.sp else 1.2.sp,
            color = if (count > 0) accent else MindPalette.MistMuted
        )
    }
}

// ---------------------------------------------------------------------------------------------
// Shuriken vote
// ---------------------------------------------------------------------------------------------

@Composable
internal fun ShurikenVoteView(
    proposedByName: String,
    players: List<PlayerPublicInfo>,
    localVote: VoteState,
    onVote: (Boolean) -> Unit,
    modifier: Modifier
) {
    val agreed = players.count { it.shurikenVote == VoteState.AGREED }
    FrostedGlassPanel(accent = MindPalette.AstralCyan, modifier = modifier.padding(24.dp)) {
        SpinningEmblem(R.drawable.art_shuriken_card, MindPalette.AstralCyan, Modifier.size(78.dp))
        Spacer(Modifier.height(14.dp))
        Text(
            text = "THROWING STAR",
            style = MaterialTheme.typography.titleLarge.copy(shadow = Shadow(MindPalette.AstralCyan.copy(alpha = 0.7f), Offset.Zero, 22f)),
            color = MindPalette.AstralCyan
        )
        Spacer(Modifier.height(6.dp))
        Text(
            text = "$proposedByName proposes that every mind discards its lowest card, face up.",
            style = MaterialTheme.typography.bodyMedium,
            color = MindPalette.MistSilver,
            textAlign = TextAlign.Center
        )
        Spacer(Modifier.height(16.dp))
        Row(
            modifier = Modifier.horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            players.forEach { player ->
                key(player.id) { VoteChip(player) }
            }
        }
        Spacer(Modifier.height(8.dp))
        Text(
            text = "$agreed OF ${players.size} AGREED",
            style = MindTextStyles.OverlineCaps,
            color = MindPalette.MistMuted
        )
        Spacer(Modifier.height(18.dp))
        if (localVote == VoteState.PENDING) {
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                GlassButton("DECLINE", { onVote(false) }, Modifier.weight(1f), MindPalette.CrimsonFracture, true)
                GlassButton("AGREE", { onVote(true) }, Modifier.weight(1f), MindPalette.AstralCyan, true)
            }
        } else {
            val agreedLocal = localVote == VoteState.AGREED
            Text(
                text = if (agreedLocal) "YOU AGREED — WAITING FOR THE OTHER MINDS" else "YOU DECLINED — THE STAR STAYS SHEATHED",
                style = MindTextStyles.OverlineCaps.copy(fontSize = 10.sp),
                color = if (agreedLocal) MindPalette.AstralCyan else MindPalette.CrimsonFracture,
                textAlign = TextAlign.Center
            )
        }
    }
}

@Composable
private fun VoteChip(player: PlayerPublicInfo) {
    val accent = when (player.shurikenVote) {
        VoteState.AGREED -> MindPalette.AstralCyan
        VoteState.DECLINED -> MindPalette.CrimsonFracture
        VoteState.PENDING -> MindPalette.MistMuted
    }
    GlassChip(accent = accent) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            VoteGlyph(player.shurikenVote, accent, Modifier.size(12.dp))
            Spacer(Modifier.width(6.dp))
            Text(
                text = player.name,
                fontFamily = MindFonts.Display,
                fontWeight = FontWeight.SemiBold,
                fontSize = 12.sp,
                color = MindPalette.RabbitWhite,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.widthIn(max = 96.dp)
            )
        }
    }
}

@Composable
private fun VoteGlyph(state: VoteState, color: Color, modifier: Modifier) {
    val phase = if (state == VoteState.PENDING) rememberLoopPhase(1200, "vote_pending") else null
    Canvas(modifier = modifier) {
        val s = size.minDimension
        val stroke = Stroke(width = max(1.5f, s * 0.16f), cap = StrokeCap.Round, join = StrokeJoin.Round)
        when (state) {
            VoteState.AGREED -> {
                val p = Path().apply {
                    moveTo(s * 0.15f, s * 0.55f)
                    lineTo(s * 0.42f, s * 0.80f)
                    lineTo(s * 0.88f, s * 0.22f)
                }
                drawPath(p, color, style = stroke)
            }
            VoteState.DECLINED -> {
                drawLine(color, Offset(s * 0.2f, s * 0.2f), Offset(s * 0.8f, s * 0.8f), stroke.width, StrokeCap.Round)
                drawLine(color, Offset(s * 0.8f, s * 0.2f), Offset(s * 0.2f, s * 0.8f), stroke.width, StrokeCap.Round)
            }
            VoteState.PENDING -> {
                val t = phase?.value ?: 0f
                for (k in 0..2) {
                    val a = 0.3f + 0.7f * (0.5f + 0.5f * sin((t - k / 3f) * 2f * PI.toFloat()))
                    drawCircle(MindPalette.MistSilver.copy(alpha = a), radius = s * 0.11f, center = Offset(s * (0.18f + k * 0.32f), s / 2f))
                }
            }
        }
    }
}

/** Circular art emblem that slowly spins inside a breathing aura. */
@Composable
private fun SpinningEmblem(artRes: Int, accent: Color, modifier: Modifier, spin: Boolean = true) {
    val art = rememberArt(artRes)
    val phase = rememberLoopPhase(2600, "emblem_phase")
    val rotation = if (spin) rememberLoopPhase(14_000, "emblem_spin") else null
    Box(
        modifier = modifier
            .drawBehind {
                drawAura(
                    color = accent,
                    intensity = 0.9f,
                    phase = phase.value,
                    cornerRadiusPx = size.minDimension / 2f,
                    spreadPx = 20.dp.toPx(),
                    rings = 1f
                )
            }
            .graphicsLayer { rotationZ = (rotation?.value ?: 0f) * 360f }
            .clip(CircleShape)
            .drawWithCache {
                val bw = max(1f, 1.5.dp.toPx())
                onDrawBehind {
                    drawArtCover(art, zoom = 1.45f)
                    drawCircle(accent, radius = size.minDimension / 2f - bw / 2f, style = Stroke(bw))
                }
            }
    )
}

// ---------------------------------------------------------------------------------------------
// Mistake reveal
// ---------------------------------------------------------------------------------------------

@Composable
internal fun MistakeBannerView(summary: MistakeSummary, onContinue: () -> Unit, modifier: Modifier) {
    // The lost life visibly cracks a beat after the banner appears.
    var lifeShattered by remember(summary) { mutableStateOf(false) }
    LaunchedEffect(summary) {
        kotlinx.coroutines.delay(280)
        lifeShattered = true
    }
    FrostedGlassPanel(accent = MindPalette.CrimsonFracture, modifier = modifier.padding(24.dp)) {
        LifeRabbitCardView(isAlive = !lifeShattered, modifier = Modifier.size(width = 46.dp, height = 66.dp))
        Spacer(Modifier.height(14.dp))
        Text(
            text = "MIND OUT OF SYNC",
            style = MaterialTheme.typography.titleLarge.copy(shadow = Shadow(MindPalette.CrimsonFracture.copy(alpha = 0.8f), Offset.Zero, 22f)),
            color = MindPalette.CrimsonFracture
        )
        Spacer(Modifier.height(6.dp))
        Text(
            text = "${summary.playedByName} played ${summary.playedCard} too early.",
            style = MaterialTheme.typography.bodyMedium,
            color = MindPalette.RabbitWhite,
            textAlign = TextAlign.Center
        )
        Spacer(Modifier.height(18.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                MindCardView(value = summary.playedCard, modifier = Modifier.width(68.dp), error = true, elevation = 12.dp)
                Spacer(Modifier.height(6.dp))
                Text("PLAYED", style = MindTextStyles.OverlineCaps, color = MindPalette.CrimsonFracture)
            }
            Spacer(Modifier.width(16.dp))
            Column(modifier = Modifier.weight(1f, fill = false)) {
                Text(
                    text = if (summary.discardedLowerCards.isEmpty()) "NO LOWER CARDS HELD" else "LOWER CARDS DISCARDED",
                    style = MindTextStyles.OverlineCaps,
                    color = MindPalette.MistSilver
                )
                Spacer(Modifier.height(8.dp))
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    summary.discardedLowerCards.forEach { card ->
                        key(card.value) {
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                MindCardView(value = card.value, modifier = Modifier.width(40.dp), elevation = 5.dp)
                                Spacer(Modifier.height(4.dp))
                                Text(
                                    text = card.ownerName,
                                    fontFamily = MindFonts.Display,
                                    fontWeight = FontWeight.SemiBold,
                                    fontSize = 9.sp,
                                    color = MindPalette.MistSilver,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.widthIn(max = 52.dp)
                                )
                            }
                        }
                    }
                }
            }
        }
        Spacer(Modifier.height(18.dp))
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            repeat(summary.livesRemaining.coerceIn(0, 8)) {
                LifeRabbitCardView(isAlive = true, modifier = Modifier.size(width = 20.dp, height = 29.dp))
            }
            Spacer(Modifier.width(4.dp))
            Text(
                text = when (summary.livesRemaining) {
                    0 -> "NO LIVES REMAIN"
                    1 -> "1 LIFE REMAINS"
                    else -> "${summary.livesRemaining} LIVES REMAIN"
                },
                style = MindTextStyles.OverlineCaps,
                color = if (summary.livesRemaining == 0) MindPalette.CrimsonFracture else MindPalette.NeonRose
            )
        }
        Spacer(Modifier.height(20.dp))
        GlassButton("CONTINUE", onContinue, Modifier.fillMaxWidth(), MindPalette.CrimsonFracture, true)
    }
}
