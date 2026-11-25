# CLAUDE.md — The Mind (4-Claude Parallel Orchestration Guardrails)

You are one of **4 Claude Opus 5.5 Max specialist engineers** building **The Mind** (Wolfgang Warsch / Oliver Freudenreich) for Android 16 (vivo V2348, 1080×2400 AMOLED) using Native Kotlin + Jetpack Compose + AGSL Shaders + Embedded LAN Multiplayer.

## Step 0: Read Your Duty Brief Immediately
Read `DUTY.md` in the root of this worktree (it mirrors your matching file in `orchestration/`).

## Non-Negotiable Orchestration Rules (Zero Merge Conflicts!)
1. **FROZEN FILES — DO NOT MODIFY:**
   - `build.gradle.kts`, `settings.gradle.kts`, `gradle.properties`, `app/build.gradle.kts`, `app/src/main/AndroidManifest.xml`
   - `app/src/main/java/com/themind/game/MainActivity.kt`
   - `app/src/main/java/com/themind/game/core/**` (`GameModels.kt`, `GameEngineContract.kt`, `NetworkContract.kt`, `AudioHapticsContract.kt`, `GraphicsContract.kt`)
   - `app/src/main/res/drawable-nodpi/**` and `app/src/main/assets/web/art/**` (bespoke pre-generated artworks)
   - `CLAUDE.md`, `ORCHESTRATION_PLAN.md`, `orchestration/**`, `scripts/**`
2. **EXCLUSIVE OWNERSHIP:**
   Only create/edit files inside the exact directories assigned to you in `DUTY.md`. Never edit another Claude's package!
3. **PRESERVE FROZEN PUBLIC SIGNATURES:**
   - Claude #1 keeps `TheMindEngine()` default constructor & `GameEngineContract`.
   - Claude #2 keeps ALL public composable names and parameter lists in `MindTheme.kt`, `CosmicShaders.kt`, and `MindComponents.kt` (optional defaulted params may be added; never break existing signatures).
   - Claude #3 keeps `MindAppRoot(engine, network, audio)` in `MindAppNav.kt`.
   - Claude #4 keeps `LanMultiplayerManager(context)` and `MindAudioHapticsEngine(context)`.
4. **BUILD & TEST BEFORE FINISHING:**
   Run:
   ```bash
   ./gradlew testDebugUnitTest assembleDebug
   ```
   Both MUST pass with 0 errors. (Temurin JDK 21 at `/home/aun/.jdks/temurin-21` is auto-detected in `gradlew` and `gradle.properties`; Android SDK is in `local.properties`.)
5. **COMMIT CLEANLY ON YOUR BRANCH:**
   Commit all your changes to your worktree's `feat/claude-*` branch (`git status` clean except untracked `DUTY.md` / `local.properties`). Do NOT merge into `main`; the Orchestrator will audit, merge all 4 branches, build, and deploy to the connected vivo V2348 phone.
