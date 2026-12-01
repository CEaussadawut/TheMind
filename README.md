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
| Modes | Online rooms (share a link) · 1–3 AI Minds · 2 players on one screen | LAN multiplayer (host phone + QR join from any browser) · 2 players on one phone · AI Minds |
| Rules engine | `docs/engine.js`, a port of the Kotlin engine plus the browser extras below | `app/src/main/java/com/themind/game/engine/` |

Both editions implement the full rulebook: 2–4 players (12 / 10 / 8 levels), level rewards with
the 5-life / 3-star caps, mistakes that discard every lower card, unanimous throwing-star votes,
and Blind Mode with a chronological reveal at the end of each level.

The six AI Minds (Zen, Steady, Cautious, Impulsive, Oracle, Chaos) never see anyone else's cards.
Each one counts in its head from the last card played, and its aura glows just before it acts.

## Browser edition

### Playing online with friends

1. Open the link, pick **Online room**, enter your name and tap **Host a room**.
2. Send friends the link (or the 4-letter code, or let them scan the QR). It looks like
   `https://ceaussadawut.github.io/TheMind/?room=CODE`.
3. They open it in any browser on any network, enter a name and join. You can also fill empty
   seats with AI Minds. Start when 2–4 minds are seated.

Your browser hosts the game: it runs the engine and sends each player only their own cards.
Players connect directly to each other over WebRTC ([PeerJS](https://peerjs.com), loaded from
jsDelivr with pinned integrity hashes). PeerJS's free cloud server only introduces the browsers
to each other, and its relay is used when a network blocks direct connections. Keep the host
page open while you play, because closing it ends the room. A guest who drops out can reopen the
link to take the same seat back.

### Question cards (browser and Android)

When two or more humans share the table, the team starts with one Question card and earns one
on every level that gives no throwing star or life (max 3). Spending one breaks the silence once:
the game pauses for everyone (no cards, no AI moves) so the players can ask each other anything,
and anyone taps **Resume** to continue. Online rooms in the browser add a small chat box for
players who are not on a call together. With only AI teammates there is nobody to ask, so the
card does not appear.

### Browser-only extras

- **The true order.** Before every level result, success or failure, the table shows every card
  of the level in ascending order: who held it, when it was played, and whether it was played out
  of order, lost to a mistake, thrown away by a star or never played.
- **Teammates' hands** appear as face-down card backs instead of a number.

### Running locally

Static files only, served by GitHub Pages from `docs/`. To run it locally:

```bash
python3 -m http.server 8000 --directory docs
```

Engine and room-protocol tests (the engine tests mirror the Kotlin test suite):

```bash
node --test web-tests/engine.test.js web-tests/room.test.js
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
