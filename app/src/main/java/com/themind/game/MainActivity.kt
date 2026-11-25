package com.themind.game

import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.ui.Modifier
import com.themind.game.audio.MindAudioHapticsEngine
import com.themind.game.core.contract.AudioHapticsContract
import com.themind.game.core.contract.GameEngineContract
import com.themind.game.core.contract.MindPalette
import com.themind.game.core.contract.NetworkContract
import com.themind.game.engine.TheMindEngine
import com.themind.game.network.LanMultiplayerManager
import com.themind.game.ui.screens.MindAppRoot
import com.themind.game.ui.theme.TheMindTheme

/**
 * FROZEN ENTRYPOINT — Owned by Orchestrator.
 * Wires all 4 specialist modules via frozen contracts without cross-module coupling.
 */
class MainActivity : ComponentActivity() {

    private lateinit var engine: GameEngineContract
    private lateinit var network: NetworkContract
    private lateinit var audio: AudioHapticsContract

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // Keep screen awake during tense silent play sessions
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)

        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
        )

        engine = TheMindEngine()
        network = LanMultiplayerManager(applicationContext)
        audio = MindAudioHapticsEngine(applicationContext)

        setContent {
            TheMindTheme {
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = MindPalette.VoidIndigo
                ) {
                    MindAppRoot(
                        engine = engine,
                        network = network,
                        audio = audio
                    )
                }
            }
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        audio.release()
    }
}
