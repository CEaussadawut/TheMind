package com.themind.game.ui.screens

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Psychology
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.themind.game.R
import com.themind.game.core.contract.MindPalette
import com.themind.game.ui.components.GlassActionButton

/**
 * Cinematic title: breathing full-bleed rabbit art, crisp scrims, spaced display title and the four
 * ways into the experiment.
 */
@Composable
fun SplashTitleScreen(
    isMuted: Boolean,
    onToggleMute: () -> Unit,
    onShowRules: () -> Unit,
    onHostLan: () -> Unit,
    onOfflineTwoPlayer: () -> Unit,
    onJoinFriend: () -> Unit,
    onSoloPractice: () -> Unit,
    modifier: Modifier = Modifier
) {
    val ambient = rememberInfiniteTransition(label = "splash_ambient")
    val breath by ambient.animateFloat(
        initialValue = 1.00f,
        targetValue = 1.05f,
        animationSpec = infiniteRepeatable(tween(7_000, easing = FastOutSlowInEasing), RepeatMode.Reverse),
        label = "splash_breath"
    )
    val drift by ambient.animateFloat(
        initialValue = -1f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(11_000, easing = LinearEasing), RepeatMode.Reverse),
        label = "splash_drift"
    )
    val intro = remember { Animatable(0f) }
    LaunchedEffect(Unit) {
        intro.animateTo(1f, tween(1_900, easing = FastOutSlowInEasing))
    }
    val introValue = intro.value

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(MindPalette.VoidIndigo)
    ) {
        Image(
            painter = painterResource(id = R.drawable.art_title_rabbit),
            contentDescription = "The Mind — white rabbit in a cosmic nebula",
            contentScale = ContentScale.Crop,
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer {
                    scaleX = breath
                    scaleY = breath
                    translationX = drift * 6.dp.toPx()
                    alpha = 0.25f + 0.75f * introValue
                }
        )
        // Top scrim keeps the title razor sharp.
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .fillMaxHeight(0.36f)
                .align(Alignment.TopCenter)
                .background(
                    Brush.verticalGradient(
                        listOf(MindPalette.VoidIndigo.copy(alpha = 0.94f), MindPalette.VoidIndigo.copy(alpha = 0.55f), Color.Transparent)
                    )
                )
        )
        // Bottom scrim seats the action stack.
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .fillMaxHeight(0.58f)
                .align(Alignment.BottomCenter)
                .background(
                    Brush.verticalGradient(
                        listOf(
                            Color.Transparent,
                            MindPalette.VoidIndigo.copy(alpha = 0.78f),
                            MindPalette.VoidIndigo.copy(alpha = 0.97f)
                        )
                    )
                )
        )

        Column(
            modifier = Modifier
                .fillMaxSize()
                .systemBarsPadding()
                .padding(horizontal = 24.dp, vertical = 12.dp)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .graphicsLayer { alpha = introValue },
                horizontalArrangement = Arrangement.End
            ) {
                MuteIconButton(isMuted = isMuted, onToggle = onToggleMute)
                Spacer(Modifier.width(10.dp))
                RulesIconButton(onClick = onShowRules)
            }

            Spacer(Modifier.height(18.dp))
            TitleBlock(progress = introValue, modifier = Modifier.fillMaxWidth())

            Spacer(Modifier.weight(1f))

            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(12.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                StaggeredEntrance(progress = introValue, index = 0) {
                    GlassActionButton(
                        text = "HOST LAN TABLE",
                        onClick = onHostLan,
                        accentColor = MindPalette.AstralCyan,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
                StaggeredEntrance(progress = introValue, index = 1) {
                    GlassActionButton(
                        text = "2P SAME PHONE (OFFLINE)",
                        onClick = onOfflineTwoPlayer,
                        accentColor = MindPalette.CosmicMagenta,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
                StaggeredEntrance(progress = introValue, index = 2) {
                    GlassActionButton(
                        text = "JOIN FRIEND'S TABLE",
                        onClick = onJoinFriend,
                        accentColor = MindPalette.CosmicViolet,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
                StaggeredEntrance(progress = introValue, index = 3) {
                    CompactGlassChip(
                        text = "SOLO PRACTICE (WITH AI MINDS)",
                        onClick = onSoloPractice,
                        accent = MindPalette.SolarGold,
                        icon = Icons.Rounded.Psychology
                    )
                }
                Spacer(Modifier.height(4.dp))
                Text(
                    text = "No talking · No signals · One shared mind",
                    color = MindPalette.MistMuted,
                    fontSize = 11.sp,
                    letterSpacing = 1.2.sp,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.graphicsLayer { alpha = ((introValue - 0.7f) / 0.3f).coerceIn(0f, 1f) }
                )
            }
        }
    }
}

@Composable
private fun TitleBlock(progress: Float, modifier: Modifier = Modifier) {
    val titleAlpha = (progress / 0.6f).coerceIn(0f, 1f)
    Column(modifier = modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        Text(
            text = "THE MIND",
            color = MindPalette.RabbitWhite,
            fontSize = 46.sp,
            fontWeight = FontWeight.Black,
            letterSpacing = (16f - 8f * titleAlpha).sp,
            maxLines = 1,
            softWrap = false,
            modifier = Modifier.graphicsLayer { alpha = titleAlpha }
        )
        Spacer(Modifier.height(10.dp))
        Box(
            modifier = Modifier
                .fillMaxWidth(0.55f * titleAlpha.coerceAtLeast(0.01f))
                .height(1.dp)
                .background(
                    Brush.horizontalGradient(
                        listOf(Color.Transparent, MindPalette.AstralCyan, MindPalette.CosmicMagenta, Color.Transparent)
                    )
                )
        )
        Spacer(Modifier.height(10.dp))
        Text(
            text = "WOLFGANG WARSCH · SILENT TELEPATHY",
            color = MindPalette.AstralCyan,
            fontSize = 10.sp,
            fontWeight = FontWeight.Bold,
            letterSpacing = 2.4.sp,
            maxLines = 1,
            softWrap = false,
            modifier = Modifier.graphicsLayer { alpha = ((progress - 0.25f) / 0.5f).coerceIn(0f, 1f) }
        )
    }
}

@Composable
private fun StaggeredEntrance(progress: Float, index: Int, content: @Composable () -> Unit) {
    val local = ((progress - 0.35f - index * 0.1f) / 0.35f).coerceIn(0f, 1f)
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .graphicsLayer {
                alpha = local
                translationY = (1f - local) * 28.dp.toPx()
            },
        contentAlignment = Alignment.Center
    ) {
        content()
    }
}
