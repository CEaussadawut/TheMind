# The Mind

A digital adaptation of Wolfgang Warsch's silent cooperative card game. Play the cards 1–100 in
ascending order as a team without saying a word.

**▶ Play in your browser: https://ceaussadawut.github.io/TheMind/**

> Unofficial fan-made project. *The Mind* is designed by Wolfgang Warsch and published by NSV /
> Pandasaurus Games; this project is not affiliated with them. If you enjoy it, buy the card game.

## Two editions

| | Browser edition (`docs/`) | Android app (`app/`) |
|---|---|---|
| Play | Open the link above, nothing to install | Kotlin + Jetpack Compose + AGSL shaders |
| Modes | With 1–3 AI Minds · 2 players on one screen | LAN multiplayer (host phone + QR join from any browser) · 2 players on one phone · AI Minds |
| Rules engine | `docs/engine.js`, a line-for-line port of the Kotlin engine | `app/src/main/java/com/themind/game/engine/` |

Both editions implement the full rulebook: 2–4 players (12 / 10 / 8 levels), level rewards with
the 5-life / 3-star caps, mistakes that discard every lower card, unanimous throwing-star votes,
and Blind Mode with a chronological reveal at the end of each level.

The six AI Minds (Zen, Steady, Cautious, Impulsive, Oracle, Chaos) never see anyone else's cards.
Each one counts in its head from the last card played, and its aura glows just before it acts.

## Browser edition

Static files only, served by GitHub Pages from `docs/`. To run it locally:

```bash
python3 -m http.server 8000 --directory docs
```

Engine tests (they mirror the Kotlin test suite):

```bash
node --test web-tests/engine.test.js
```

Controls: tap or swipe up your lowest card, and hold the orb to concentrate. On a keyboard, hold
<kbd>Space</kbd> to concentrate and press it to play. In 2-player mode each seat has a hold-to-peek
pad (bottom seat <kbd>A</kbd>/<kbd>S</kbd>/<kbd>D</kbd>/<kbd>F</kbd>, top seat
<kbd>L</kbd>/<kbd>K</kbd>/<kbd>J</kbd>/<kbd>H</kbd>).

## Android app

Requires JDK 21 and the Android SDK (API 36).

```bash
./gradlew testDebugUnitTest assembleDebug
```

The APK is written to `app/build/outputs/apk/debug/`.
