# DUTY — Claude #1: Game Engine, Official Rules & 6 AI Minds

- **Branch:** `feat/claude-1-engine`
- **Worktree:** `/mnt/data/Antigravity/TheMind-claude-1-engine`
- **Exclusive Files You Own:**
  - `app/src/main/java/com/themind/game/engine/**`
  - `app/src/test/java/com/themind/game/engine/**`
- **Do NOT touch any files outside those two directories!** Read `app/src/main/java/com/themind/game/core/**` for all frozen models and contracts.

---

## Mission
Replace the baseline stub in `TheMindEngine.kt` with a rock-solid, thread-safe, 100% rulebook-faithful implementation of **The Mind** (Wolfgang Warsch / NSV / Pandasaurus Games), plus a psychologically authentic **AI Mind** simulation (`AiMindCoordinator.kt`) and thorough JUnit tests.

## Detailed Requirements

### 1. Authoritative Rules Engine (`TheMindEngine.kt`)
Keep public class signature:
```kotlin
class TheMindEngine(
    private val clock: () -> Long = System::currentTimeMillis,
    private val random: Random = Random.Default
) : GameEngineContract
```
Implement ALL rules faithfully:
1. **Setup & Resources (Official Rulebook):**
   - Supported player counts: **2, 3, or 4** (`GameRules.MIN_PLAYERS..MAX_PLAYERS`).
   - 2 Players -> Levels 1–12, Start **2 Lives**, **1 Shuriken**.
   - 3 Players -> Levels 1–10, Start **3 Lives**, **1 Shuriken**.
   - 4 Players -> Levels 1–8, Start **4 Lives**, **1 Shuriken**.
   - Maximum caps enforced strictly: **5 Lives**, **3 Shurikens**.
   - Exact Level Rewards (applied upon clearing the level):
     - Level 2 -> `+1 Shuriken`
     - Level 3 -> `+1 Life`
     - Level 5 -> `+1 Shuriken`
     - Level 6 -> `+1 Life`
     - Level 8 -> `+1 Shuriken`
     - Level 9 -> `+1 Life`
     - All other levels -> `LevelReward.NONE`
2. **Dealing:**
   - Shuffle deck `1..100` using `random`. Deal `level` cards to each seated player; sort every hand ascending (`myHand` is always strictly ascending).
   - Reset `centerPile`, `lastMistake`, `lastShuriken`, `blindReveal`, `concentrationMs`, `elapsedLevelMs`, `silenceDurationMs`.
   - Enter `GamePhase.CONCENTRATING`.
3. **Concentration Ritual (`CONCENTRATING`):**
   - Connected human players hold the Concentration Orb (`SetTableTouch(id, true)`).
   - AI players should automatically touch the orb naturally (~150–450ms after any human touches, or immediately when the last human touches) so the orb animations feel alive.
   - When all connected human players (and all AI players) are touching, advance `concentrationMs += deltaMs` up to `GameRules.CONCENTRATION_HOLD_MS` (1400ms).
   - If any connected human releases early, smoothly decay `concentrationMs` at 2x speed back toward `0`.
   - Upon reaching `CONCENTRATION_HOLD_MS`, transition to `GamePhase.PLAYING`, emit `GameEvent.ConcentrationSynced(level)`, and notify `AiMindCoordinator` to plan its level cadence.
4. **Silent Ascending Play (`PLAYING`) — Normal Mode (`!isBlindMode`):**
   - `PlayLowestCard(playerId)` plays `hand.first()` (players may ONLY ever play their lowest card).
   - Append `PlayedCardRecord(played, player.id, player.name, clock(), wasFaceDown = false)` to `centerPile`, reset `silenceDurationMs = 0L`, emit `GameEvent.CardPlayed`.
   - **Order Validation & Mistake Halt:**
     - Check ALL seated players' remaining hands for ANY card strictly less than `played`.
     - If one or more lower cards exist:
       - Remove all such cards (`< played`) from every player's hand.
       - Collect them sorted ascending as `List<RevealedCard>`.
       - Decrement `lives = (lives - 1).coerceAtLeast(0)`.
       - Build `MistakeSummary(played, player.id, player.name, discardedLowerCards, lives)`.
       - Emit `GameEvent.MistakeTriggered(summary)`.
       - If `lives <= 0`: transition to `GamePhase.DEFEAT` and emit `GameEvent.GameDefeated(level)`.
       - Else: transition to `GamePhase.MISTAKE_REVEAL`.
     - If NO lower cards exist:
       - Check if all hands are empty -> complete level!
5. **Mistake Acknowledge (`MISTAKE_REVEAL` -> `PLAYING` or `LEVEL_COMPLETE`):**
   - When `AcknowledgeOverlay` is dispatched (by host or any human player):
     - Clear `lastMistake`.
     - If all hands are empty -> complete level!
     - Else return to `GamePhase.PLAYING` and reset `silenceDurationMs = 0L` (also recalibrate AI timers for the new visible top card!).
6. **Throwing Star / Shuriken Unanimous Vote (`SHURIKEN_VOTE`):**
   - `ProposeShuriken(playerId)` valid only in `PLAYING` when `shurikens > 0` and cards remain.
   - Set proposer's `shurikenVote = VoteState.AGREED`, all others `PENDING`, set `shurikenProposedByName`, enter `GamePhase.SHURIKEN_VOTE`, emit `GameEvent.ShurikenProposed`.
   - `VoteShuriken(playerId, agree)`:
     - If `agree == false`: reset all votes to `PENDING`, clear proposer, return to `GamePhase.PLAYING`, emit `GameEvent.ShurikenCancelled(voterName)`.
     - If `agree == true`: set voter's vote to `AGREED`. When ALL connected players have `AGREED`:
       - Decrement `shurikens = (shurikens - 1).coerceAtLeast(0)`.
       - Every player who still holds at least 1 card discards their lowest card (`hand.removeAt(0)`). Collect these sorted ascending into `ShurikenSummary(discardedLowestCards, shurikens)`.
       - Reset votes to `PENDING`, clear proposer, reset `silenceDurationMs = 0L`.
       - Emit `GameEvent.ShurikenExecuted(summary)`.
       - Note: discarded shuriken cards do NOT replace the center pile top card as a mistake, though update AI awareness of the highest revealed number!
       - If all hands are now empty -> complete level! Else return to `GamePhase.PLAYING`.
7. **Level Completion & Rewards (`LEVEL_COMPLETE` / `VICTORY`):**
   - Award `GameRules.rewardForLevel(level)` respecting `MAX_LIVES = 5` and `MAX_SHURIKENS = 3`.
   - Emit `GameEvent.LevelCleared(level, reward)`.
   - If `level >= GameRules.maxLevelFor(players.size)`:
     - Transition directly to `GamePhase.VICTORY` and emit `GameEvent.VictoryAchieved(isBlindMode, lives)`!
   - Else:
     - Transition to `GamePhase.LEVEL_COMPLETE`. On `AcknowledgeOverlay`, increment `level++` and deal next level!
8. **Blind Mode (`isBlindMode == true`):**
   - Official rulebook Blind Mode! Can be toggled in Lobby OR entered from `VICTORY` via `ContinueIntoBlindMode` (which keeps current remaining `lives` and `shurikens`, sets `isBlindMode = true`, resets `level = 1`, and deals Level 1!).
   - During `PLAYING`, `PlayLowestCard` appends `PlayedCardRecord(..., wasFaceDown = true)` WITHOUT checking order or halting!
   - Once all hands are empty, transition to `GamePhase.BLIND_REVEAL`!
   - Construct `BlindRevealSummary`: walk `centerPile` in chronological order; track `highestSoFar`. Any entry with `entry.value < highestSoFar` has `isOutOfOrder = true` (else update `highestSoFar = entry.value`).
   - Start with `revealedCount = 0`. In `tick(deltaMs)`, every **850ms** increment `revealedCount` by 1, emit `GameEvent.BlindCardRevealed(entry, index)`, and if `entry.isOutOfOrder`, decrement `lives = (lives - 1).coerceAtLeast(0)`.
   - When all entries are revealed and user dispatches `AcknowledgeOverlay` (or `lives == 0` after reveal finishes):
     - If `lives <= 0` -> `GamePhase.DEFEAT` + `GameEvent.GameDefeated(level)`.
     - Else -> complete level (awarding reward or reaching `GamePhase.VICTORY`)!
9. **Anti-Cheat Privacy Invariant:**
   - `projectForPlayer(playerId)` MUST ONLY populate `myHand` for `playerId`, NEVER leak other players' cards.
   - During `PLAYING` in Blind Mode, `centerPile` records should mask face-down card values as `0` in `projectForPlayer` until `BLIND_REVEAL` reveals them (up to `revealedCount`)!

### 2. AI Mind Simulation (`AiMindCoordinator.kt`)
Build a genuinely fun, fair-play AI coordinator for all 6 `AiPersonality` types:
- **Strict Fair-Play Rule:** AI NEVER peeks at human players' hands! Each AI only knows:
  - Its own lowest card `c`
  - The highest visible number played/revealed so far `v` (0 if none, or estimated elapsed time in Blind Mode!)
  - Number of players & total cards remaining in the level
  - Elapsed `silenceDurationMs`
- **Psychological Timing Model:**
  - Compute gap `gap = (c - v).coerceAtLeast(1)`.
  - Base wait time uses a natural sub-linear curve (e.g., short gaps ~280ms/step, larger gaps compress gracefully so players never wait 45 boring seconds for card 94!), modulated by each `AiPersonality`:
    - `ZEN`: steady balanced tempo, low jitter
    - `STEADY`: crisp metronomic rhythm
    - `CAUTIOUS`: 1.22x slower multiplier, waits an extra breath
    - `IMPULSIVE`: 0.78x faster multiplier, occasional early gut instinct
    - `ORACLE`: adapts slightly to card density (`cardsRemainingInLevel / (100 - v)`)
    - `CHAOS`: wider bounded random tempo variance per card
- **Subtle Telepathic Focus Tells:**
  - Smoothly ramp each AI's `focusTension` from `0f` up to `0.95f` during the final 1.2 seconds before its planned play — Claude #2 & #3 visualize this as a glowing aura pulse on that AI's seat!
- **Thoughtful Shuriken Voting:**
  - When `SHURIKEN_VOTE` starts, each AI waits 450–1100ms then votes: agrees by default if `silenceDurationMs > 2500` or its lowest card is moderately high (`gap > 12`), or occasionally declines if it holds an imminent card (`gap <= 4`) so the AI feels genuinely smart!

### 3. Unit Tests (`app/src/test/java/com/themind/game/engine/TheMindEngineTest.kt`)
Write comprehensive, deterministic JUnit tests (using seeded `Random` & fake clock) verifying:
- Setup counts (2P/3P/4P), max levels, starting lives/shurikens
- All reward levels (2, 3, 5, 6, 8, 9) and strict caps (5 lives, 3 shurikens)
- Concentration hold, progress accumulation, early release decay, transition to PLAYING
- Normal ascending play & level clear
- Mistake detection, multi-player lower-card discard, life decrement, and defeat at 0 lives
- Shuriken unanimous execution, single-decline cancellation, shuriken finishing a level
- Blind mode face-down hiding, chronological sequential reveal, out-of-order penalties, and `ContinueIntoBlindMode`
- Privacy projection anti-cheat check & AI Mind fair-play play execution!
- **Offline 2-Player Same-Phone Mode (`2 humans, 0 AI`)**: verify two local human players (`isAi = false`) both calling `SetTableTouch(p1, true)` + `SetTableTouch(p2, true)` simultaneously to complete Concentration, independent `projectForPlayer("p1")` and `projectForPlayer("p2")` projections keeping hands strictly isolated, simultaneous `PlayLowestCard`, and 2-human unanimous `Shuriken` proposal/agreement/decline!

## Verification & Commit
```bash
./gradlew testDebugUnitTest assembleDebug
git add app/src/main/java/com/themind/game/engine app/src/test/java/com/themind/game/engine
git commit -m "feat(engine): implement full The Mind rules engine, Blind Mode, and 6 AI Minds"
```
