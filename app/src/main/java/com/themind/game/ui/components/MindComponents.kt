package com.themind.game.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.themind.game.R
import com.themind.game.core.contract.MindPalette
import com.themind.game.core.contract.ParticleTrigger
import com.themind.game.core.model.LevelReward
import com.themind.game.core.model.MistakeSummary
import com.themind.game.core.model.PlayerPublicInfo
import com.themind.game.core.model.VoteState
import com.themind.game.ui.shaders.CosmicShaderBackdrop

/**
 * BASELINE STUBS WITH FROZEN PUBLIC SIGNATURES — EXCLUSIVE TO CLAUDE #2.
 *
 * IMPORTANT FOR CLAUDE #2:
 * Keep every public composable function name and parameter list below 100% compatible
 * (you may add optional parameters with defaults, never break existing call sites),
 * and upgrade every visual to museum-grade 120Hz Compose + AGSL artwork!
 */
@Composable
fun CosmicBackground(
    tension: Float = 0f,
    pulseTrigger: Long = 0L,
    isMistakeFlash: Boolean = false,
    isShurikenSlash: Boolean = false,
    modifier: Modifier = Modifier,
    content: @Composable BoxScope.() -> Unit
) {
    Box(modifier = modifier.fillMaxSize().background(MindPalette.VoidIndigo)) {
        Image(
            painter = painterResource(id = R.drawable.art_table_backdrop),
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = Modifier.fillMaxSize().alpha(0.88f)
        )
        CosmicShaderBackdrop(
            tension = tension,
            pulseTrigger = pulseTrigger,
            isMistakeFlash = isMistakeFlash,
            isShurikenSlash = isShurikenSlash
        )
        content()
    }
}

@Composable
fun MindNumberCard(
    value: Int,
    modifier: Modifier = Modifier,
    isPlayable: Boolean = false,
    isHighlighted: Boolean = false,
    isFaceDown: Boolean = false,
    isErrorCard: Boolean = false,
    onClick: (() -> Unit)? = null
) {
    if (isFaceDown) {
        MindCardBack(modifier = modifier)
        return
    }
    val borderColor = when {
        isErrorCard -> MindPalette.CrimsonFracture
        isHighlighted -> MindPalette.AstralCyan
        isPlayable -> MindPalette.RabbitWhite.copy(alpha = 0.85f)
        else -> MindPalette.GlassBorder
    }
    val shape = RoundedCornerShape(18.dp)
    Box(
        modifier = modifier
            .aspectRatio(2f / 3f)
            .clip(shape)
            .border(if (isHighlighted || isErrorCard) 2.5.dp else 1.5.dp, borderColor, shape)
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
    ) {
        Image(
            painter = painterResource(id = R.drawable.art_number_card_bg),
            contentDescription = "Card $value",
            contentScale = ContentScale.Crop,
            modifier = Modifier.fillMaxSize()
        )
        Text(
            text = value.toString(),
            color = MindPalette.RabbitWhite.copy(alpha = 0.85f),
            fontSize = 14.sp,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.align(Alignment.TopStart).padding(10.dp)
        )
        Text(
            text = value.toString(),
            color = MindPalette.RabbitWhite,
            fontSize = 42.sp,
            fontWeight = FontWeight.Black,
            modifier = Modifier.align(Alignment.Center)
        )
        Text(
            text = value.toString(),
            color = MindPalette.RabbitWhite.copy(alpha = 0.85f),
            fontSize = 14.sp,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.align(Alignment.BottomEnd).padding(10.dp)
        )
    }
}

@Composable
fun MindCardBack(
    modifier: Modifier = Modifier,
    glowIntensity: Float = 0.4f
) {
    val shape = RoundedCornerShape(18.dp)
    Box(
        modifier = modifier
            .aspectRatio(2f / 3f)
            .clip(shape)
            .border(1.5.dp, MindPalette.AstralCyan.copy(alpha = glowIntensity.coerceIn(0.2f, 1f)), shape)
    ) {
        Image(
            painter = painterResource(id = R.drawable.art_card_back),
            contentDescription = "The Mind Card Back",
            contentScale = ContentScale.Crop,
            modifier = Modifier.fillMaxSize()
        )
    }
}

@Composable
fun LifeRabbitCard(
    isAlive: Boolean,
    modifier: Modifier = Modifier
) {
    val shape = RoundedCornerShape(10.dp)
    Box(
        modifier = modifier
            .size(width = 36.dp, height = 52.dp)
            .clip(shape)
            .alpha(if (isAlive) 1f else 0.22f)
            .border(1.dp, if (isAlive) MindPalette.CosmicMagenta else MindPalette.MistMuted, shape)
    ) {
        Image(
            painter = painterResource(id = R.drawable.art_life_rabbit),
            contentDescription = "Life",
            contentScale = ContentScale.Crop,
            modifier = Modifier.fillMaxSize()
        )
    }
}

@Composable
fun ShurikenCard(
    available: Boolean,
    isPulsing: Boolean = false,
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null
) {
    val shape = RoundedCornerShape(10.dp)
    Box(
        modifier = modifier
            .size(width = 40.dp, height = 56.dp)
            .clip(shape)
            .alpha(if (available) 1f else 0.22f)
            .border(1.5.dp, if (available) MindPalette.AstralCyan else MindPalette.MistMuted, shape)
            .then(if (available && onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
    ) {
        Image(
            painter = painterResource(id = R.drawable.art_shuriken_card),
            contentDescription = "Throwing Star",
            contentScale = ContentScale.Crop,
            modifier = Modifier.fillMaxSize()
        )
    }
}

@Composable
fun LevelBadgeCard(
    level: Int,
    maxLevel: Int,
    reward: LevelReward,
    isBlindMode: Boolean = false,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(14.dp),
        color = MindPalette.GlassSurface,
        border = BorderStroke(1.dp, if (isBlindMode) MindPalette.SolarGold else MindPalette.GlassBorder)
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(
                text = if (isBlindMode) "BLIND LVL $level/$maxLevel" else "LEVEL $level / $maxLevel",
                color = MindPalette.RabbitWhite,
                fontWeight = FontWeight.ExtraBold,
                fontSize = 13.sp,
                letterSpacing = 1.5.sp
            )
            if (reward != LevelReward.NONE) {
                Text(
                    text = if (reward == LevelReward.LIFE) "+1 LIFE REWARD" else "+1 SHURIKEN REWARD",
                    color = if (reward == LevelReward.LIFE) MindPalette.NeonRose else MindPalette.AstralCyan,
                    fontWeight = FontWeight.Bold,
                    fontSize = 10.sp
                )
            }
        }
    }
}

@Composable
fun CardHandFan(
    cards: List<Int>,
    canPlay: Boolean,
    onPlayLowestCard: () -> Unit,
    onCardHover: (Int) -> Unit = {},
    isFaceDown: Boolean = false,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier.fillMaxWidth().padding(horizontal = 12.dp),
        horizontalArrangement = Arrangement.spacedBy((-18).dp, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.Bottom
    ) {
        cards.forEachIndexed { index, cardVal ->
            val isLowest = index == 0
            MindNumberCard(
                value = cardVal,
                isPlayable = canPlay && isLowest,
                isHighlighted = canPlay && isLowest,
                isFaceDown = isFaceDown,
                onClick = if (canPlay && isLowest) onPlayLowestCard else { { onCardHover(cardVal) } },
                modifier = Modifier.width(if (isLowest) 108.dp else 94.dp)
            )
        }
    }
}

@Composable
fun ConcentrationOrb(
    progress: Float,
    isLocalTouching: Boolean,
    players: List<PlayerPublicInfo>,
    level: Int,
    isBlindMode: Boolean,
    onTouchChanged: (Boolean) -> Unit,
    modifier: Modifier = Modifier
) {
    val shape = CircleShape
    Box(
        modifier = modifier
            .size(210.dp)
            .clip(shape)
            .background(
                Brush.radialGradient(
                    colors = listOf(
                        if (isLocalTouching) MindPalette.AstralCyan.copy(alpha = 0.55f) else MindPalette.CosmicViolet.copy(alpha = 0.35f),
                        MindPalette.DeepCosmos.copy(alpha = 0.88f)
                    )
                )
            )
            .border(2.5.dp, if (isLocalTouching) MindPalette.AstralCyan else MindPalette.CosmicMagenta, shape)
            .pointerInput(Unit) {
                detectTapGestures(
                    onPress = {
                        onTouchChanged(true)
                        tryAwaitRelease()
                        onTouchChanged(false)
                    }
                )
            },
        contentAlignment = Alignment.Center
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                text = if (isBlindMode) "BLIND LEVEL $level" else "LEVEL $level",
                color = MindPalette.AstralCyan,
                fontWeight = FontWeight.Black,
                fontSize = 18.sp,
                letterSpacing = 2.sp
            )
            Spacer(Modifier.height(8.dp))
            Text(
                text = if (isLocalTouching) "SYNCING ${(progress * 100).toInt()}%" else "HOLD TO SYNC\nTHE MIND",
                color = MindPalette.RabbitWhite,
                fontWeight = FontWeight.Bold,
                fontSize = 14.sp,
                textAlign = TextAlign.Center
            )
        }
    }
}

@Composable
fun PlayerPresenceBar(
    players: List<PlayerPublicInfo>,
    localPlayerId: String,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier.fillMaxWidth().padding(horizontal = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally)
    ) {
        players.forEach { player ->
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = MindPalette.GlassSurface,
                border = BorderStroke(
                    1.dp,
                    if (player.id == localPlayerId) MindPalette.AstralCyan else Color(player.avatarColorHex).copy(alpha = 0.6f)
                )
            ) {
                Column(
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text(
                        text = player.name.take(10),
                        color = MindPalette.RabbitWhite,
                        fontWeight = FontWeight.Bold,
                        fontSize = 12.sp
                    )
                    Text(
                        text = "${player.cardCount} cards",
                        color = MindPalette.MistSilver,
                        fontSize = 10.sp
                    )
                }
            }
        }
    }
}

@Composable
fun MindParticlesOverlay(
    trigger: ParticleTrigger,
    modifier: Modifier = Modifier
) {
    // Baseline no-op; Claude #2 upgrades with full 60/120fps Canvas particle burst system!
    Box(modifier = modifier.fillMaxSize())
}

@Composable
fun GlassActionButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    accentColor: Color = MindPalette.AstralCyan,
    enabled: Boolean = true
) {
    Button(
        onClick = onClick,
        enabled = enabled,
        modifier = modifier.height(54.dp),
        shape = RoundedCornerShape(16.dp),
        colors = ButtonDefaults.buttonColors(
            containerColor = accentColor.copy(alpha = 0.22f),
            contentColor = MindPalette.RabbitWhite,
            disabledContainerColor = MindPalette.GlassSurface.copy(alpha = 0.3f),
            disabledContentColor = MindPalette.MistMuted
        ),
        border = BorderStroke(1.5.dp, if (enabled) accentColor else MindPalette.MistMuted.copy(alpha = 0.4f))
    ) {
        Text(
            text = text,
            fontWeight = FontWeight.ExtraBold,
            letterSpacing = 1.8.sp,
            fontSize = 14.sp
        )
    }
}

@Composable
fun ShurikenVoteOverlay(
    proposedByName: String,
    players: List<PlayerPublicInfo>,
    localVote: VoteState,
    onVote: (Boolean) -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier.padding(24.dp),
        shape = RoundedCornerShape(24.dp),
        color = MindPalette.DeepCosmos.copy(alpha = 0.95f),
        border = BorderStroke(1.5.dp, MindPalette.AstralCyan)
    ) {
        Column(
            modifier = Modifier.padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text("THROWING STAR", color = MindPalette.AstralCyan, fontWeight = FontWeight.Black, fontSize = 20.sp)
            Spacer(Modifier.height(6.dp))
            Text("$proposedByName proposes discarding everyone's lowest card.", color = MindPalette.MistSilver, textAlign = TextAlign.Center)
            Spacer(Modifier.height(16.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                GlassActionButton("DECLINE", { onVote(false) }, accentColor = MindPalette.CrimsonFracture, enabled = localVote == VoteState.PENDING)
                GlassActionButton("AGREE", { onVote(true) }, accentColor = MindPalette.AstralCyan, enabled = localVote == VoteState.PENDING)
            }
        }
    }
}

@Composable
fun MistakeRevealBanner(
    summary: MistakeSummary,
    onContinue: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier.padding(24.dp),
        shape = RoundedCornerShape(24.dp),
        color = MindPalette.DeepCosmos.copy(alpha = 0.96f),
        border = BorderStroke(2.dp, MindPalette.CrimsonFracture)
    ) {
        Column(
            modifier = Modifier.padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text("MIND OUT OF SYNC", color = MindPalette.CrimsonFracture, fontWeight = FontWeight.Black, fontSize = 20.sp)
            Spacer(Modifier.height(8.dp))
            Text(
                text = "${summary.playedByName} played ${summary.playedCard} too early! -1 Life (${summary.livesRemaining} left)",
                color = MindPalette.RabbitWhite,
                textAlign = TextAlign.Center
            )
            Spacer(Modifier.height(16.dp))
            GlassActionButton("CONTINUE", onContinue, accentColor = MindPalette.CrimsonFracture)
        }
    }
}
