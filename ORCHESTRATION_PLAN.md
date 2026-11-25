# The Mind — 4-Claude Orchestration Plan

**Game:** *The Mind* (Wolfgang Warsch / Oliver Freudenreich — NSV / Pandasaurus Games)
**Target Device:** vivo V2348 (`10AE7P1P3Y0010X`), Android 16 (API 36), 1080×2400 AMOLED, `arm64-v8a`
**Modes:** Local Wi-Fi / LAN Multiplayer (Host Phone + QR Browser/APK Join) · **Offline 2-Player Same-Phone Split Tabletop (180° Face-to-Face + Hold-to-Peek)** · Solo Practice with 6 AI Minds · Official Blind Mode
**Stack:** Native Android (Kotlin + Jetpack Compose + AGSL RuntimeShaders + Embedded Ktor CIO LAN HTTP/WebSocket + Matching Mobile Web Companion + Procedural PCM Audio & Haptics)
**Orchestrator:** Antigravity (Gemini 4)

---

## Architecture & Zero-Conflict Ownership Matrix

All shared contracts live in `app/src/main/java/com/themind/game/core/**` and `MainActivity.kt` (plus `build.gradle.kts`, `AndroidManifest.xml`, and `res/drawable-nodpi/**`). These are **FROZEN** on `main` — no Claude worker should edit them.

| Worker | Worktree Folder | Git Branch | Exclusive Files Owned |
|---|---|---|---|
| **Orchestrator** | `/mnt/data/Antigravity/TheMind` | `main` | Gradle config, bespoke art (`res/drawable-nodpi/*`, `assets/web/art/*`), `core/model/**`, `core/contract/**`, `MainActivity.kt`, integration, final APK build & `adb` deploy |
| **Claude #1 (Engine & AI)** | `/mnt/data/Antigravity/TheMind-claude-1-engine` | `feat/claude-1-engine` | `app/src/main/java/com/themind/game/engine/**`<br>`app/src/test/java/com/themind/game/engine/**` |
| **Claude #2 (Graphics & Shaders)** | `/mnt/data/Antigravity/TheMind-claude-2-graphics` | `feat/claude-2-graphics` | `app/src/main/java/com/themind/game/ui/theme/**`<br>`app/src/main/java/com/themind/game/ui/shaders/**`<br>`app/src/main/java/com/themind/game/ui/components/**` |
| **Claude #3 (Screens & UX)** | `/mnt/data/Antigravity/TheMind-claude-3-screens` | `feat/claude-3-screens` | `app/src/main/java/com/themind/game/ui/state/**`<br>`app/src/main/java/com/themind/game/ui/screens/**` |
| **Claude #4 (LAN, Web & Audio)** | `/mnt/data/Antigravity/TheMind-claude-4-network-audio` | `feat/claude-4-network-audio` | `app/src/main/java/com/themind/game/network/**`<br>`app/src/main/java/com/themind/game/audio/**`<br>`app/src/main/assets/web/**` (excluding `art/*`)<br>`app/src/test/java/com/themind/game/network/**` |

---

## How to Run Your 4 Claude Desktop Profiles

1. Open **4 separate Claude Desktop app profiles**, each pointing to its own worktree folder above.
2. Each worktree automatically includes a `CLAUDE.md` (guardrails) and `DUTY.md` (complete technical spec).
3. Send the matching launch prompt (provided in chat) to each Claude profile — all 4 work in parallel with zero merge conflicts!
4. Each Claude verifies its own work with `./gradlew assembleDebug testDebugUnitTest` and commits on its `feat/claude-*` branch.
5. Once all 4 finish, tell the Orchestrator **"All 4 Claudes are done — merge, verify, and deploy!"** and the Orchestrator will merge all 4 branches, audit integration, run all tests, build the APK, install on your plugged-in vivo V2348, and screenshot-verify every screen.
