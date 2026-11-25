# DUTY — Claude #2: Museum-Grade Visual Graphics, AGSL Shaders & Tactile Card UI

- **Branch:** `feat/claude-2-graphics`
- **Worktree:** `/mnt/data/Antigravity/TheMind-claude-2-graphics`
- **Exclusive Files You Own:**
  - `app/src/main/java/com/themind/game/ui/theme/**`
  - `app/src/main/java/com/themind/game/ui/shaders/**`
  - `app/src/main/java/com/themind/game/ui/components/**`
- **Do NOT touch any files outside those three directories!** Read `app/src/main/java/com/themind/game/core/**` for all frozen design tokens and models.

---

## Mission
Make **The Mind** look like an **Apple Design Award / Play Store Editor's Choice masterpiece** on the user's **vivo V2348 (1080×2400 120Hz AMOLED, Android 16 / API 36)**!
You already have **6 bespoke, museum-grade generated artworks** ready in `res/drawable-nodpi/`:
- `R.drawable.art_title_rabbit` — Iconic surreal white rabbit in magenta/cyan/violet/gold nebula
- `R.drawable.art_table_backdrop` — Deep midnight velvet nebula with sacred-geometry center rings
- `R.drawable.art_card_back` — Symmetrical luxury indigo card back with silver border & white rabbit vortex
- `R.drawable.art_life_rabbit` — Luminous white rabbit over glowing crimson-rose heart nebula
- `R.drawable.art_shuriken_card` — Razor-sharp metallic 4-pointed shuriken in electric cyan energy vortex
- `R.drawable.art_number_card_bg` — Ethereal dark cosmic number card surface with watercolor mist edges & concentric mind-waves

---

## CRITICAL CONTRACT RULE
Keep **ALL** frozen public function names and parameter lists in:
- `ui/theme/MindTheme.kt` (`TheMindTheme`, `MindTypography`)
- `ui/shaders/CosmicShaders.kt` (`CosmicShaderBackdrop`, `TelepathicAuraModifier`)
- `ui/components/MindComponents.kt` (`CosmicBackground`, `MindNumberCard`, `MindCardBack`, `LifeRabbitCard`, `ShurikenCard`, `LevelBadgeCard`, `CardHandFan`, `ConcentrationOrb`, `PlayerPresenceBar`, `MindParticlesOverlay`, `GlassActionButton`, `ShurikenVoteOverlay`, `MistakeRevealBanner`)

You may add optional defaulted parameters or create helper files inside `ui/theme/`, `ui/shaders/`, `ui/components/`, **never** remove or rename existing parameters!

---

## Detailed Visual & Engineering Requirements

### 1. Android 16 AGSL RuntimeShaders (`ui/shaders/CosmicShaders.kt`)
Build genuinely gorgeous, GPU-accelerated AGSL (`RuntimeShader`) effects that run effortlessly at 120fps:
1. **`CosmicShaderBackdrop(tension, pulseTrigger, isMistakeFlash, isShurikenSlash)`**:
   - **Flowing Astral Nebula**: Smooth domain-warped procedural cosmic mist drifting subtly across the deep indigo backdrop (`art_table_backdrop`), shifting subtly between cyan, violet, and magenta without distracting from cards.
   - **Telepathic Wave Pulse**: Whenever `pulseTrigger` changes, launch a smooth animated shockwave progress (`0f -> 1f` over ~900ms using `Animatable`) passed into the shader as `iPulse` — rendering an expanding luminous cyan/white concentric mind-wave ring rippling outward from the center of the table!
   - **Silence Tension Heartbeat Vignette**: Driven by `tension: Float (0f..1f)` — as silence stretches, a subtle organic double-beat (lub-dub!) pulsing crimson-violet edge vignette breathes around the screen perimeter, heightening psychological suspense!
   - **Shuriken Energy Slash (`isShurikenSlash`)**: Animated diagonal electric-cyan katana/shuriken light slash cutting across the table with chromatic glow!
   - **Mistake Crimson Fracture (`isMistakeFlash`)**: Dramatic brief crimson shock vignette + crisp procedural Voronoi/angular glass-fracture energy lines radiating from center!
2. **`TelepathicAuraModifier(tension, accentColor)`**:
   - Custom Modifier drawing a soft multi-ring breathing luminous halo around cards or player pods proportional to `tension`.

### 2. Iconic *The Mind* Tactile Card Suite (`ui/components/`)
1. **`MindNumberCard`**:
   - Layers `R.drawable.art_number_card_bg` inside a crisp rounded playing card (`2:3` aspect ratio) with realistic multi-layered elevation shadow.
   - **Number-Spectrum Subtle Aura**: Low cards (`1..33`) get a cool Astral Cyan rim tint; Mid cards (`34..66`) get Cosmic Violet-Magenta; High cards (`67..100`) get warm Solar Gold-Rose — matching the intuitive cosmic feel while staying unmistakably *The Mind*!
   - **Classic Dual-Corner + Hero Center Typography**:
     - Top-left corner numeral + tiny astral diamond pip.
     - Bottom-right inverted (`rotate(180f)`) corner numeral + pip (authentic playing card detail!).
     - Giant crisp **white center numeral** (tabular figures / ultra-clean geometry) with a subtle luminous soft drop-glow so every digit pops razor-sharp on AMOLED!
   - **Metallic Specular Foil Sheen**: On `isPlayable` or `isHighlighted` cards, render an ultra-subtle animated diagonal glass/foil specular highlight sweep and crisp glowing border!
   - **`isErrorCard`**: Vibrant pulsing crimson fracture border + red inner warning glow.
   - **`isFaceDown`**: Renders `MindCardBack` with smooth 3D Y-axis card flip animation (`graphicsLayer { rotationY = ...; cameraDistance = 12f * density }`) whenever `isFaceDown` transitions!
2. **`MindCardBack`**:
   - Uses `R.drawable.art_card_back` with subtle breathing silver-cyan inner rim glow and crisp card shadow.
3. **`LifeRabbitCard(isAlive)`**:
   - Uses `R.drawable.art_life_rabbit`.
   - Alive: radiant rose-magenta rim glow & gentle alive breathing scale.
   - Lost (`!isAlive`): animated smooth transition to desaturated obsidian silhouette (`ColorFilter.colorMatrix` saturation=0f + dimmed alpha) with a clean translucent diagonal crack overlay!
4. **`ShurikenCard(available, isPulsing, onClick)`**:
   - Uses `R.drawable.art_shuriken_card`.
   - Available: electric cyan glowing border + subtle specular shimmer; when `isPulsing`, gentle glowing aura pulse & press scale spring!
   - Spent: faded obsidian card outline.
5. **`LevelBadgeCard(level, maxLevel, reward, isBlindMode)`**:
   - Designed like the real physical **Level Card** of *The Mind*: sleek dark cosmic glass frame, bold `LEVEL X` numeral with subtle `/ maxLevel`, slim glowing progress bar, golden crown/eclipse trim when `isBlindMode == true`, and a crisp **bottom-right reward medallion** showing a tiny thumbnail of `art_life_rabbit` (for `LIFE`) or `art_shuriken_card` (for `SHURIKEN`)!

### 3. 120Hz Interactive `CardHandFan`
Keep signature:
```kotlin
fun CardHandFan(
    cards: List<Int>,
    canPlay: Boolean,
    onPlayLowestCard: () -> Unit,
    onCardHover: (Int) -> Unit = {},
    isFaceDown: Boolean = false,
    modifier: Modifier = Modifier
)
```
- Displays 1 to 12 sorted cards in a **true organic curved tabletop arc** (cards fan gently across an arc with subtle rotation `-12°..+12°` and gentle Y-curve lift at center!).
- Adapts spacing smoothly from 1 card (large hero card) up to 12 cards (tighter legible fan so ALL 12 numbers remain clearly visible on a 1080px-wide phone!).
- **Privacy Flip Support (`isFaceDown: Boolean = false`) for Offline 2P Same-Phone Mode**:
  - When `isFaceDown == true`, all cards smoothly 3D Y-flip to `MindCardBack` (hiding values from the player sitting across the table!), while STILL allowing the lowest card (index 0) to glow gently and be played via tap/drag when `canPlay == true`!
  - Toggling `isFaceDown` (when the player holds/releases their Peek button) produces a silky 180ms 3D Y-axis card flip animation across the hand!
- **Lowest Card (index 0) Hero Interaction**:
  - Slightly elevated with a luminous breathing cyan-white halo and tiny `"PLAY"` / upward chevron glow cue when `canPlay == true`.
  - Supports **smooth Drag-Upward-to-Throw** (`detectDragGestures`): dragging card 0 upward follows the finger with spring damping, scales up slightly, displays a glowing cosmic launch trail/arc, and once dragged past `-90.dp` fires `onPlayLowestCard()`!
  - ALSO supports **direct Tap** on card 0 when `canPlay == true` for effortless instant reflexes!
- **Higher Cards (index 1..N)**:
  - Pressing/tapping lifts the card briefly so the player can inspect it cleanly and calls `onCardHover(value)` + gentle subtle wiggle if `canPlay` (reminding you that only your lowest card can be played!).

### 4. Interactive `ConcentrationOrb` ("Touch the Table" Ritual)
- Full-glory circular sacred-geometry meditation altar (`230.dp`+):
  - Multi-layered counter-rotating thin orbital starlight rings drawn in Compose `Canvas`.
  - Subtle glowing White Rabbit silhouette / concentric mind-wave core.
  - Smooth circular radial progress arc (`0f..1f`) glowing cyan-to-magenta as minds sync!
  - **Seated Player Filaments**: Render a glowing node for each `PlayerPublicInfo` positioned around the outer perimeter — when `player.isTouchingTable == true`, draw an animated glowing energy filament beam curving from their node into the center orb!
  - Responsive multi-touch / press-and-hold handling (`awaitEachGesture { awaitFirstDown(); onTouchChanged(true); waitForUpOrCancellation(); onTouchChanged(false) }`) so holding feels instantaneous and rock-solid!

### 5. High-FPS `MindParticlesOverlay`
- Dedicated Compose `Canvas` particle engine driven by `withFrameNanos` whenever `trigger.id` increments:
  - `SYNC_RIPPLE`: Expanding double stardust rings + floating upward astral motes
  - `CARD_PLAY`: Crisp luminous burst of sparks radiating from table center
  - `SHURIKEN_SLASH`: High-velocity spinning electric-cyan blade trail + radial icy sparks
  - `MISTAKE_SHATTER`: Dramatic crimson-white angular glass shards bursting outward with gravity
  - `LEVEL_REWARD`: Rising golden-magenta celebratory constellation burst
  - `VICTORY_SUPERNOVA`: Grand multi-wave cosmic nebula fireworks!

### 6. Polished Supporting Components
- `PlayerPresenceBar`: Sleek frosted-glass avatar pods arranged cleanly across the top of the table, showing player name, avatar accent dot, mini fanned card-back icons matching `cardCount`, connection status dot, and a subtle pulsing **Telepathic Tension Halo** driven by `player.focusTension`!
- `GlassActionButton`: Luxury cosmic glass pill with top specular highlight, subtle inner gradient glow, and spring press-scale (`0.96f`).
- `ShurikenVoteOverlay` & `MistakeRevealBanner`: Museum-grade frosted glass modal cards with `art_shuriken_card` / `art_life_rabbit` thumbnails, live vote chips per player, and mini `MindNumberCard` chips showing every discarded lower card on a mistake!

## Verification & Commit
```bash
./gradlew testDebugUnitTest assembleDebug
git add app/src/main/java/com/themind/game/ui/theme app/src/main/java/com/themind/game/ui/shaders app/src/main/java/com/themind/game/ui/components
git commit -m "feat(graphics): implement AGSL cosmic shaders, tactile Mind cards, hand fan, orb, and particles"
```
