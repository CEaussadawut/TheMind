# DUTY — Claude #4: Embedded LAN Server, Mobile Web Companion & Audio/Haptics Engine

- **Branch:** `feat/claude-4-network-audio`
- **Worktree:** `/mnt/data/Antigravity/TheMind-claude-4-network-audio`
- **Exclusive Files You Own:**
  - `app/src/main/java/com/themind/game/network/**`
  - `app/src/main/java/com/themind/game/audio/**`
  - `app/src/main/assets/web/**` (KEEP `assets/web/art/*.jpg` intact — serve them!)
  - `app/src/test/java/com/themind/game/network/**`
- **Do NOT touch any files outside those directories!** Read `app/src/main/java/com/themind/game/core/**` for all frozen contracts and wire models (`WireEnvelope`, `MindJson`, `PlayerIntent`, `PlayerGameView`, `GameEvent`).

---

## Mission
Power the two magic pillars that elevate **The Mind** into an unforgettable real-world social & sensory experience:
1. **Zero-Friction Local Wi-Fi / LAN Multiplayer + Matching Mobile Web Companion**: The host phone (vivo V2348) runs an embedded Ktor CIO HTTP + WebSocket server and displays a crisp QR code. Friends on the same Wi-Fi can join from EITHER another Android APK **OR** directly in their iPhone/Android mobile browser by scanning the QR code — with the **exact same cosmic artwork and card-table UX**!
2. **Procedural Spatial Audio & Tactile Haptics Engine**: Crystal-clear Kotlin-synthesized atmospheric chimes, silence tension heartbeat, shuriken swoosh, glass shatter, and crisp Android 16 haptics!

---

## CRITICAL CONTRACT RULES
Keep exact constructors & interface implementations:
- `class LanMultiplayerManager(private val context: Context) : NetworkContract`
- `class MindAudioHapticsEngine(private val context: Context) : AudioHapticsContract`

All WebSocket payloads MUST serialize/deserialize using `MindJson.codec` and `WireEnvelope` from `com.themind.game.core.model`!

---

## Detailed Requirements

### 1. Embedded LAN Host Server & Native WS Client (`app/src/main/java/com/themind/game/network/`)
1. **LAN IPv4 Discovery (`LanAddressResolver.kt` or inside `LanMultiplayerManager.kt`)**:
   - Inspect `NetworkInterface.getNetworkInterfaces()` for active, up, non-loopback IPv4 (`Inet4Address`) addresses.
   - Prioritize `wlan*` / `ap*` / `swlan*` interfaces and RFC1918 site-local addresses (`192.168.*`, `10.*`, `172.16–31.*`). Fall back cleanly to `127.0.0.1` if offline.
2. **Embedded Ktor CIO HTTP + WebSocket Server (`startHost`)**:
   - Use `embeddedServer(CIO, host = "0.0.0.0", port = port)` with `install(WebSockets)`.
   - If `port` is busy, handle cleanly or retry `port + 1` up to `+5` so hosting never crashes!
   - **Static Web Companion Routes** (stream bytes from `context.assets.open(...)`):
     - `GET /` and `GET /index.html` -> `web/index.html` (`ContentType.Text.Html`)
     - `GET /style.css` -> `web/style.css` (`ContentType.Text.CSS`)
     - `GET /app.js` -> `web/app.js` (`ContentType.Application.JavaScript`)
     - `GET /art/{filename}` -> sanitize filename (no `..` or `/`), serve `web/art/$filename` (`ContentType.Image.JPEG`)
     - `GET /health` -> `{"ok":true,"roomCode":"$roomCode","hostName":"$hostName"}`
   - **WebSocket Route `webSocket("/ws")`**:
     - Query params: `name` (default `"Guest"`), `code` (optional; if provided and non-empty, validate case-insensitively against `roomCode`), `playerId` (optional for reconnect).
     - Assign unique `playerId = "lan-" + UUID.randomUUID().toString().take(8)` (or reuse valid existing disconnected `playerId`).
     - If joining fresh: check room capacity & `engine.currentPhase.value == GamePhase.LOBBY`. If full or game already started, send `WireEnvelope.ErrorNotice("Room is full or already in progress")` and close cleanly!
     - Otherwise dispatch `PlayerIntent.JoinPlayer(playerId, safeName, isAi = false)` to `engine` and register the session in a thread-safe `ConcurrentHashMap<String, DefaultWebSocketServerSession>`.
     - Immediately send `WireEnvelope.Welcome(playerId, roomCode, hostName)` and `WireEnvelope.ServerState(engine.projectForPlayer(playerId))`.
     - **State & Event Broadcasters**:
       - Collect `engine.stateVersion` -> for every connected guest `(guestId, session)`, send personalized `WireEnvelope.ServerState(engine.projectForPlayer(guestId))`! (**Anti-cheat guarantee:** each socket ONLY receives its own `myHand`!)
       - Collect `engine.events` -> broadcast `WireEnvelope.ServerEvent(event)` to all connected guests!
     - **Incoming Frame Handling + Security**:
       - Decode `WireEnvelope.ClientIntent(intent)` via `MindJson.codec`.
       - Validate that guest intents carrying a `playerId` (`SetTableTouch`, `SetFocusTension`, `PlayLowestCard`, `ProposeShuriken`, `VoteShuriken`, `UpdatePlayerName`, `AcknowledgeOverlay`) match the socket's own `assignedPlayerId` (prevent impersonation!). Disallow guest from issuing host-only `StartGame`/`RemovePlayer`/`SetBlindMode`.
       - Forward valid intents to `engine.dispatch(intent)`.
     - On disconnect/finally: remove session, call `engine.setPlayerConnected(playerId, false)`, update `hostInfo.connectedGuests`.
3. **Native Ktor CIO WebSocket Client (`joinRoom` & `sendIntent`)**:
   - Accept flexible `hostAddress`: `"192.168.1.42"`, `"192.168.1.42:8080"`, `"http://192.168.1.42:8080"`, or `"ws://192.168.1.42:8080/ws"`. Normalize cleanly!
   - Connect via `HttpClient(CIO) { install(WebSockets) }` to `ws://$host:$port/ws?name=...&code=...`.
   - Wait up to 8s for `WireEnvelope.Welcome` (or `ErrorNotice`), populate `_localClientPlayerId`, `_role = CLIENT`, `_status = CONNECTED`, and keep a background reader updating `_remoteView` and emitting to `_remoteEvents`!
   - `sendIntent(intent)` serializes `WireEnvelope.ClientIntent(intent)` over the active client WebSocket session.
4. **Styled QR Code Generator (`generateQrBitmap`)**:
   - Use `com.google.zxing.qrcode.QRCodeWriter` with `EncodeHintType.MARGIN = 2` and `ErrorCorrectionLevel.M`.
   - Render an ultra-clean ARGB_8888 `Bitmap` with deep cosmos modules (`0xFF070816`) on crisp white (`0xFFFFFFFF`) for instantaneous scanning by any iPhone or Android camera!
5. **`stopAll()`**:
   - Gracefully cancels collector jobs, closes client WS + `HttpClient`, stops embedded Ktor server (`server.stop(250, 500)`), and resets all `StateFlow`s cleanly.

### 2. Matching Mobile Web Companion (`app/src/main/assets/web/`)
Build `index.html`, `style.css`, and `app.js` (vanilla zero-dependency HTML/CSS/JS — instant load over local Wi-Fi with zero CDN dependencies!):
- **Visual Parity**: Uses the EXACT same 6 cosmic artworks at `/art/art_title_rabbit.jpg`, `/art/art_table_backdrop.jpg`, `/art/art_card_back.jpg`, `/art/art_life_rabbit.jpg`, `/art/art_shuriken_card.jpg`, `/art/art_number_card_bg.jpg`, plus the exact color palette (`#070816`, `#2CE8F5`, `#E9358A`, `#7C3AED`, `#FFB547`) and frosted cosmic glassmorphism!
- **Full Interactive Flow over WebSocket (`/ws`)**:
  - **Join View**: Cosmic rabbit hero header, Name input, auto-prefilled Room Code from URL if present, big glowing `JOIN THE MIND` button!
  - **Lobby View**: Live player roster, Blind Mode badge, waiting animation (*"Synced with Host — waiting to begin..."*).
  - **Concentration Ritual**: Interactive full-touch **Concentration Orb** (`pointerdown` / `pointerup` / `pointercancel` with `touch-action: none`) sending `set_table_touch` intents and animating a glowing SVG radial sync ring + per-player touch indicators!
  - **Live Game Table**:
    - Top bar: Level badge + reward tag, Life Rabbit thumbnails, clickable Shuriken thumbnails!
    - Teammates presence chips with live card counts & tension glow!
    - Center discard pile showing latest played card (or card back in Blind Mode) with smooth entrance animation!
    - **Bottom Curved Card Hand Fan**: Sorted cards (`myHand`) with `art_number_card_bg` texture, corner indices, big glowing white center numeral; lowest card highlighted with **tap OR swipe-up-to-play** gesture sending `play_lowest_card`!
    - Overlays for **Shuriken Vote** (Agree/Decline), **Mistake Reveal** (shows discarded lower cards), **Level Complete** (reward showcase), **Blind Reveal** (cards flipping in order), **Victory** & **Defeat**!
  - **Web Audio API Chimes**: Lightweight synthesized chimes on card play, sync, shuriken, and mistake (unlocked on first user gesture, with mute toggle)!
  - **Mobile Polish**: `viewport-fit=cover`, prevent pinch-zoom/text-selection during touch-hold, auto-reconnect hint if disconnected!

### 3. Procedural Audio & Haptics Engine (`app/src/main/java/com/themind/game/audio/MindAudioHapticsEngine.kt`)
Create an atmospheric, zero-asset procedural sound synthesizer + Android 16 tactile haptics engine:
- **PCM Synthesis via `AudioTrack` (`MODE_STATIC` / short fire-and-forget voice pool on `Dispatchers.Default`)**:
  - Clean 44.1kHz mono 16-bit PCM waveform generators with smooth ADSR envelopes (ZERO clicking/popping artifacts — always fade in/out cleanly!).
  - **`CardPlayed(value)`**: Ethereal glassy bell / Rhodes-like harmonic chime whose pitch maps along a lush C-Lydian / pentatonic cosmic scale across `1..100` (card 1 = warm deep ~196Hz, card 100 = crystalline ~1046Hz!), subtle soft-filtered attack.
  - **`ConcentrationTouch(true)`**: Soft warm rising harmonic shimmer; **`ConcentrationSynced`**: Resonant singing-bowl fifth chord bloom!
  - **`ShurikenProposed`**: Crisp ascending airy ping; **`ShurikenExecuted`**: Fast metallic bandpass-like noise whoosh + dual sparkling high chime; **`ShurikenCancelled`**: Gentle descending muted pluck.
  - **`MistakeTriggered`**: Deep resonant sub-thump (90Hz->45Hz pitch drop) + brief dissonant crystalline glass-fracture shimmer!
  - **`LevelCleared` / `VictoryAchieved`**: Lush ascending arpeggiated cosmic major-9th chord!
  - **`GameDefeated`**: Slow melancholy descending minor swell.
  - **`onCardHover(value)`**: Ultra-soft micro crystalline tick (~18ms) subtly pitched to `value`.
  - **`onSilenceTension(normalizedTension)`**: Rate-limited subtle low muted heartbeat double-pulse only when `normalizedTension > 0.50f` (spaced ~1.8s -> 0.9s apart as tension nears 1.0, soft amplitude so it builds atmosphere without annoyance!).
- **Android 16 Haptics (`VibratorManager` / `VibrationEffect`)**:
  - Distinct tactile signatures for button tap, card hover micro-tick, card play thump, concentration hold pulse, sync bloom, shuriken triple-slash, mistake heavy double-buzz, and level-clear crescendo!
  - Always guard with `try/catch` and check `hasVibrator()` + `!isMuted`.

### 4. Integration Tests (`app/src/test/java/com/themind/game/network/LanProtocolTest.kt`)
Write JUnit tests (using a lightweight fake or real `TheMindEngine` implementing `GameEngineContract` and testing Ktor server/client on an ephemeral port `0` or high test port like `18089`!) verifying:
- Wire serialization/deserialization of ALL `WireEnvelope`, `PlayerIntent`, `GameEvent`, and `PlayerGameView` variants
- Real localhost Ktor CIO WebSocket connection: Host starts -> Client joins -> receives `Welcome` & sanitized `ServerState` -> Client sends `PlayLowestCard` -> Host engine receives intent -> impersonation attempt rejected -> clean shutdown!

## Verification & Commit
```bash
./gradlew testDebugUnitTest assembleDebug
git add app/src/main/java/com/themind/game/network app/src/main/java/com/themind/game/audio app/src/main/assets/web app/src/test/java/com/themind/game/network
git commit -m "feat(network-audio): implement Ktor LAN host/client, QR web companion, and procedural audio/haptics"
```
