# DUTY — Claude #3: App Screens, UX Flow, ViewModel & Game Table

- **Branch:** `feat/claude-3-screens`
- **Worktree:** `/mnt/data/Antigravity/TheMind-claude-3-screens`
- **Exclusive Files You Own:**
  - `app/src/main/java/com/themind/game/ui/state/**`
  - `app/src/main/java/com/themind/game/ui/screens/**`
- **Do NOT touch any files outside those two directories!** Read `app/src/main/java/com/themind/game/core/**` and `app/src/main/java/com/themind/game/ui/components/MindComponents.kt` for all frozen contracts and composable signatures.

---

## Mission
Build the complete, effortless, silky-smooth screen flow, reactive `GameViewModel`, LAN Lobby (Host QR + Join + AI Minds), and vertical **Game Table** experience for **The Mind** on portrait mobile (1080×2400 AMOLED)!

## CRITICAL CONTRACT RULES
1. Keep the frozen entrypoint signature in `app/src/main/java/com/themind/game/ui/screens/MindAppNav.kt`:
   ```kotlin
   @Composable
   fun MindAppRoot(
       engine: GameEngineContract,
       network: NetworkContract,
       audio: AudioHapticsContract
   )
   ```
2. Call ONLY the frozen public composable signatures in `MindComponents.kt` (Claude #2 is upgrading all of them in parallel on another branch — calling their exact frozen signatures guarantees 100% seamless merge and instant visual upgrade!).
3. Interact with `engine`, `network`, and `audio` strictly through `GameEngineContract`, `NetworkContract`, and `AudioHapticsContract`.

---

## Detailed Requirements

### 1. Reactive State & Simulation Coordinator (`ui/state/GameViewModel.kt`)
Create `MindUiState` and `GameViewModel` (created via a simple `ViewModelProvider.Factory` inside `MindAppRoot` or clean `remember` lifecycle-bound controller with `CoroutineScope` — using `androidx.lifecycle.ViewModel` + `viewModel(factory = ...)` is cleanest so rotation/recomposition preserves live LAN sessions!):
- **Navigation Routes (`AppScreen`):** `SPLASH`, `HOST_LOBBY`, `JOIN_LOBBY`, `GAME_TABLE`
- **State Managed:**
  - `screen: AppScreen`
  - `playerName: String` (default e.g. `"Player 1"` or generated cosmic alias, editable!)
  - `joinAddressInput: String` (e.g. `"192.168.1."`), `joinPortInput: String` (`"8080"`), `joinCodeInput: String`
  - `gameView: PlayerGameView` (projected live from `engine.projectForPlayer(localPlayerId)` in HOST mode, or mirrored from `network.remoteView` in CLIENT mode!)
  - `hostInfo: HostSessionInfo?`, `qrBitmap: Bitmap?` (generated via `network.generateQrBitmap(hostInfo.joinUrl, 512)` whenever `hostInfo` updates!)
  - `connectionStatus: ConnectionStatus`, `networkRole: NetworkRole`, `errorBanner: String?`
  - `particleTrigger: ParticleTrigger`, `shaderPulseTrigger: Long`, `isMistakeFlash: Boolean`, `isShurikenSlash: Boolean`
  - `isMuted: Boolean`, `showRulesSheet: Boolean`, `toastMessage: String?`
- **Host Loop (when `networkRole == NetworkRole.HOST`):**
  - Generate random 4-letter Room Code (avoiding ambiguous O/0/I/1, e.g. `"KIRA"`, `"NOVA"`, `"MIND"`).
  - Call `engine.initLobby(hostPlayerId, playerName, roomCode)` and `network.startHost(playerName, roomCode, engine)`.
  - Run a coroutine ticker every ~33ms (`delay(33L)`) calling `engine.tick(actualDeltaMs)` whenever not in `LOBBY`!
  - Observe `engine.stateVersion` -> refresh `gameView = engine.projectForPlayer(localPlayerId)`.
  - Observe `engine.events` -> forward to `audio.onEvent(event)` AND map events to visual cues:
    - `ConcentrationSynced` -> `ParticleBurstType.SYNC_RIPPLE`, increment `shaderPulseTrigger`
    - `CardPlayed` -> `ParticleBurstType.CARD_PLAY`, increment `shaderPulseTrigger`
    - `ShurikenExecuted` -> `ParticleBurstType.SHURIKEN_SLASH`, flash `isShurikenSlash = true` for 750ms
    - `MistakeTriggered` -> `ParticleBurstType.MISTAKE_SHATTER`, flash `isMistakeFlash = true` for 900ms
    - `LevelCleared` -> `ParticleBurstType.LEVEL_REWARD`, increment `shaderPulseTrigger`
    - `VictoryAchieved` -> `ParticleBurstType.VICTORY_SUPERNOVA`
- **Client Flow (when `networkRole == NetworkRole.CLIENT`):**
  - Call `network.joinRoom(hostAddress, port, playerName, roomCode)`.
  - Observe `network.remoteView` -> update `gameView` (automatically transition from `JOIN_LOBBY` to `GAME_TABLE` as soon as `gameView.phase != GamePhase.LOBBY`!).
  - Observe `network.remoteEvents` -> forward to `audio.onEvent(event)` and trigger identical particles/shaders!
  - All gameplay intents (`SetTableTouch`, `PlayLowestCard`, `ProposeShuriken`, `VoteShuriken`, `AcknowledgeOverlay`, `SetFocusTension`) route cleanly via `if (role == CLIENT) network.sendIntent(intent) else engine.dispatch(intent)`.
- **Silence Tension Feed:**
  - Whenever `gameView.phase == GamePhase.PLAYING`, compute `tension = (gameView.silenceDurationMs / 9000f).coerceIn(0f, 1f)` and pass it to `audio.onSilenceTension(tension)` and `CosmicBackground(tension = tension)`.

### 2. Full-Screen Cinematic Screens (`ui/screens/`)
Design every screen with generous breathing room, `systemBarsPadding()`, crisp AMOLED contrast, and silky `AnimatedContent` transitions!

1. **`SplashTitleScreen.kt`**:
   - Full-bleed `R.drawable.art_title_rabbit` with gentle infinite slow breathing scale (`1.00f -> 1.05f`) + subtle dark top/bottom scrims so text is crystal sharp.
   - Top header: Iconic **"THE MIND"** spaced geometric display title + *"WOLFGANG WARSCH · SILENT TELEPATHY"*.
   - Subtle top-right icon buttons: **Sound Toggle** and **Rules (?)**.
   - Bottom action stack:
     - Primary glowing cyan `GlassActionButton("HOST LAN TABLE")`
     - Secondary magenta/violet `GlassActionButton("JOIN FRIEND'S TABLE")`
     - Tertiary compact `"SOLO PRACTICE (WITH AI MINDS)"` button (starts a local host lobby with 1 AI Mind pre-seated so a single user can jump into play in 1 tap!).

2. **`LobbyScreen.kt` (Host & Join Screens)**:
   - Uses `CosmicBackground` + clean scrollable layout (`verticalScroll`) so everything fits comfortably on any phone height.
   - **Host Lobby:**
     - Editable display name pill ("Your Mind Name").
     - **Instant LAN Join Card**:
       - Crisp framed **QR Code** (`Image(bitmap = qrBitmap.asImageBitmap(), ...)`) inside a glowing white rounded card so friends on iPhone/Android scan and join right in their browser OR via this APK!
       - Displays **Join URL** (e.g. `http://192.168.1.42:8080`), **Room Code** pill (large spaced monospace letters), and live connected guest count badge!
       - Helpful subtle caption: *"Friends on the same Wi-Fi can scan this QR with their camera (no app install needed) or join via IP."*
     - **Seated Minds Roster (2–4 Players)**:
       - Shows all seated players with avatar accent dot, Host/AI/LAN badge, and remove button for guests/AI.
       - **"+ Add AI Mind"** chip row when `< 4` players: lets the host add any of the 6 `AiPersonality` minds (`Zen`, `Steady`, `Cautious`, `Impulsive`, `Oracle`, `Chaos`) with their taglines!
     - **Official Setup & Mode Strip**:
       - Live rule preview for current player count (e.g. *"3 Players · Levels 1–10 · 3 Lives · 1 Shuriken"*).
       - **Blind Mode (Extreme)** toggle switch with brief explanation (*"Cards played face-down & checked at end of level"*).
     - Glowing bottom CTA: **`BEGIN EXPERIMENT`** (enabled when 2–4 players seated; clear helper text when only 1 player is seated).
   - **Join Lobby:**
     - Clean cosmic glass form for **Your Name**, **Host IP / URL** (e.g. `192.168.1.42`), **Port** (default `8080`), and optional **Room Code**.
     - Live connection status indicator & clear error feedback if unreachable.
     - Once connected in `LOBBY` phase: displays the live player roster synced from Host and *"Synced with Host — waiting for the experiment to begin..."*.

3. **`GameTableScreen.kt` (The Crown Jewel Gameplay Table)**:
   - Wrapped in `CosmicBackground(tension, pulseTrigger, isMistakeFlash, isShurikenSlash)` + top-level `MindParticlesOverlay(particleTrigger)`.
   - **Top HUD Bar**:
     - Left: `LevelBadgeCard(level, maxLevel, nextLevelReward, isBlindMode)`
     - Center/Right: Row of `LifeRabbitCard`s (showing `lives` alive out of `maxLives` or current capacity) + Row of `ShurikenCard`s (tapping an available shuriken during `PLAYING` dispatches `ProposeShuriken`!)
     - Utility icons: Mute toggle, Rules `?`, Exit/Lobby button (with clean confirmation dialog so nobody leaves mid-level accidentally!).
   - **Upper Teammate Arc**:
     - `PlayerPresenceBar(players, localPlayerId)` showing every player's card count & live focus tension glow!
   - **Center Play Altar (adapts seamlessly by `GamePhase`):**
     - **`CONCENTRATING`**: Full `ConcentrationOrb(...)` + subtle pulsing reminder *"SILENCE — ALL MINDS HOLD TOGETHER"* + player ready checklist pills!
     - **`PLAYING`**:
       - Shows the central **Played Stack** (`centerPile`): render up to the last 3 played cards stacked with subtle rotated offset (`-5°`, `3°`, `0°`) using `MindNumberCard(value, isFaceDown = record.wasFaceDown)` with smooth animated scale/slide entrance when a new card drops!
       - If `centerPile` is empty: show a glowing translucent dotted altar card outline reading *"AWAITING FIRST CARD"*.
       - Below the stack: subtle attribution pill (`"Played by Maya · 4 cards left"`).
       - Optional tactile **"Pulse Mind"** subtle hint or card-remaining counter.
     - **`SHURIKEN_VOTE`**: Dims table subtly and renders `ShurikenVoteOverlay(...)`!
     - **`MISTAKE_REVEAL`**: Renders `MistakeRevealBanner(lastMistake, onContinue = AcknowledgeOverlay)`!
     - **`LEVEL_COMPLETE`**: Celebratory cosmic glass card:
       - *"LEVEL X COMPLETE"*
       - If `pendingReward != NONE`: displays a glowing hero `LifeRabbitCard(true)` or `ShurikenCard(true)` with *"+1 LIFE EARNED"* or *"+1 THROWING STAR EARNED"*!
       - Shows `"NEXT LEVEL →"` button (Host triggers, or any player can tap to continue!).
     - **`BLIND_REVEAL`**: Dramatic face-down reveal strip:
       - Displays each played card in chronological order flipping open (`MindNumberCard(isFaceDown = idx >= revealedCount, isErrorCard = entry.isOutOfOrder)`) with live mistakes & lives counter + Continue button once reveal completes!
     - **`VICTORY`**: Euphoric victory showcase with `art_title_rabbit` emblem, *"MIND SYNCHRONIZED — ALL LEVELS CLEARED!"*, remaining lives/shurikens summary, authentic **"ENTER BLIND MODE"** button (when not yet in Blind Mode!), **"PLAY AGAIN"**, and **"RETURN TO LOBBY"**.
     - **`DEFEAT`**: Atmospheric *"SIGNAL LOST"* screen showing level reached (`Level X / Y`), quick **"RETRY FROM LEVEL 1"** and **"RETURN TO LOBBY"**.
   - **Bottom Hand Zone**:
     - `CardHandFan(cards = gameView.myHand, canPlay = gameView.canPlayCard, onPlayLowestCard = ..., onCardHover = ...)`
     - When `myHand.isEmpty()` during `PLAYING`: serene glowing pill *"HAND EMPTY — TRUST YOUR TEAMMATES"*.

4. **`RulesOverlay.kt`**:
   - Clean, gorgeous modal bottom sheet / overlay detailing the exact rules of *The Mind*:
     - The Golden Rule (Absolute Silence, No Turns)
     - Setup Table (2P: 12 Lvls / 2 Lives, 3P: 10 Lvls / 3 Lives, 4P: 8 Lvls / 4 Lives — all start with 1 Shuriken)
     - Level Rewards (2, 5, 8 = Shuriken; 3, 6, 9 = Life; Max 5 Lives / 3 Shurikens)
     - Throwing Stars (Unanimous vote -> everyone discards lowest card)
     - Blind Mode (Face-down play -> reveal at end of level)

## Verification & Commit
```bash
./gradlew testDebugUnitTest assembleDebug
git add app/src/main/java/com/themind/game/ui/state app/src/main/java/com/themind/game/ui/screens
git commit -m "feat(screens): implement GameViewModel, Splash, LAN QR Lobby, Game Table, and Rules UI"
```
