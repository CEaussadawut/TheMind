package com.themind.game.ui.screens

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.themind.game.R
import com.themind.game.core.contract.AudioHapticsContract
import com.themind.game.core.contract.GameEngineContract
import com.themind.game.core.contract.MindPalette
import com.themind.game.core.contract.NetworkContract
import com.themind.game.ui.components.GlassActionButton

/**
 * BASELINE STUB — EXCLUSIVE TO CLAUDE #3 (Screens, UX Flow & Game Table).
 * Keep `MindAppRoot(engine, network, audio)` signature unchanged;
 * implement full SplashTitleScreen, LobbyScreen (LAN Host QR + Join + AI Minds),
 * GameTableScreen, Concentration Ritual, Shuriken Consensus, Blind Reveal,
 * Rules Overlay, and Victory/Defeat screens!
 */
@Composable
fun MindAppRoot(
    engine: GameEngineContract,
    network: NetworkContract,
    audio: AudioHapticsContract
) {
    Box(modifier = Modifier.fillMaxSize()) {
        Image(
            painter = painterResource(id = R.drawable.art_title_rabbit),
            contentDescription = "The Mind Key Art",
            contentScale = ContentScale.Crop,
            modifier = Modifier.fillMaxSize()
        )
        Column(
            modifier = Modifier
                .fillMaxSize()
                .systemBarsPadding()
                .padding(horizontal = 28.dp, vertical = 36.dp),
            verticalArrangement = Arrangement.SpaceBetween,
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(
                    text = "THE MIND",
                    color = MindPalette.RabbitWhite,
                    fontSize = 44.sp,
                    fontWeight = FontWeight.Black,
                    letterSpacing = 8.sp
                )
                Spacer(Modifier.height(6.dp))
                Text(
                    text = "SILENT TELEPATHIC CO-OP",
                    color = MindPalette.AstralCyan,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 3.sp
                )
            }

            Column(
                modifier = Modifier.fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text(
                    text = "Orchestrator Baseline Ready — awaiting 4 Claude Opus 5.5 modules",
                    color = MindPalette.MistSilver,
                    fontSize = 12.sp,
                    textAlign = TextAlign.Center
                )
                Spacer(Modifier.height(14.dp))
                GlassActionButton(
                    text = "HOST LAN GAME",
                    onClick = { audio.onButtonTap() },
                    modifier = Modifier.fillMaxWidth(),
                    accentColor = MindPalette.AstralCyan
                )
            }
        }
    }
}
