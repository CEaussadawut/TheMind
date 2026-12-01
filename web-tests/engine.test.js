// Mirrors app/src/test/java/com/themind/game/engine/*Test.kt against the browser port.
// Run: node --test web-tests/
'use strict';

const test = require('node:test');
const assert = require('node:assert/strict');
const M = require('../docs/engine.js');

const NAMES = ['Ada', 'Bea', 'Cyd', 'Dex'];

function harness({ seed = 42, humans = 2, ai = [], blind = false, start = true } = {}) {
  const h = { now: 1_700_000_000_000, events: [] };
  h.engine = new M.Engine({ clock: () => h.now, seed });
  h.engine.on('event', (e) => h.events.push(e));
  h.humanIds = Array.from({ length: humans }, (_, i) => `p${i + 1}`);
  h.aiIds = ai.map((_, i) => `ai${i + 1}`);
  h.allIds = () => [...h.humanIds, ...h.aiIds];
  h.engine.initLobby('p1', NAMES[0], 'MIND');
  h.humanIds.slice(1).forEach((id, i) => h.engine.dispatch({ type: 'join_player', playerId: id, name: NAMES[i + 1] }));
  ai.forEach((p, i) => h.engine.dispatch({
    type: 'join_player', playerId: h.aiIds[i], name: M.Personalities[p].displayName, isAi: true, aiPersonality: p
  }));
  if (blind) h.engine.dispatch({ type: 'set_blind_mode', enabled: true });
  if (start) h.engine.dispatch({ type: 'start_game', requesterId: 'p1' });

  h.view = (id = 'p1') => h.engine.projectForPlayer(id);
  h.phase = () => h.engine.phase;
  h.hand = (id) => h.view(id).myHand;
  h.tick = (ms) => { h.now += ms; h.engine.tick(ms); };
  h.tickUntil = (maxMs, cond, step = 10) => {
    let elapsed = 0;
    while (!cond()) {
      if (elapsed >= maxMs) assert.fail(`condition not met within ${maxMs}ms (phase=${h.phase()})`);
      h.tick(step);
      elapsed += step;
    }
    return elapsed;
  };
  h.touch = (id, on = true) => h.engine.dispatch({ type: 'set_table_touch', playerId: id, isTouching: on });
  h.concentrate = () => {
    h.humanIds.forEach((id) => h.touch(id));
    h.tick(M.Rules.CONCENTRATION_HOLD_MS);
    assert.equal(h.phase(), 'PLAYING');
  };
  h.rig = (hands) => h.engine.overrideHandsForTesting(hands);
  h.play = (id) => h.engine.dispatch({ type: 'play_lowest_card', playerId: id });
  h.propose = (id) => h.engine.dispatch({ type: 'propose_shuriken', playerId: id });
  h.vote = (id, agree) => h.engine.dispatch({ type: 'vote_shuriken', playerId: id, agree });
  h.ack = (id = 'p1') => h.engine.dispatch({ type: 'acknowledge_overlay', playerId: id });
  h.playLevelPerfectly = () => h.allIds()
    .flatMap((id) => h.hand(id).map((c) => [c, id]))
    .sort((a, b) => a[0] - b[0])
    .forEach(([, id]) => h.play(id));
  h.clearLevel = () => { h.concentrate(); h.playLevelPerfectly(); };
  h.eventsOf = (type) => h.events.filter((e) => e.type === type);
  return h;
}

// ------------------------------------------------------------------ Setup & dealing

test('official setup for two, three and four players', () => {
  for (const [players, maxLevel, lives] of [[2, 12, 2], [3, 10, 3], [4, 8, 4]]) {
    const h = harness({ humans: players });
    const v = h.view();
    assert.equal(v.phase, 'CONCENTRATING');
    assert.equal(v.level, 1);
    assert.equal(v.maxLevel, maxLevel);
    assert.equal(v.lives, lives);
    assert.equal(v.shurikens, 1);
    assert.equal(v.totalCardsInLevel, players);
    h.humanIds.forEach((id) => assert.equal(h.hand(id).length, 1));
  }
});

test('game only starts with two to four seated players', () => {
  assert.equal(harness({ humans: 1 }).phase(), 'LOBBY');
  const h = harness({ humans: 4, start: false });
  h.engine.dispatch({ type: 'join_player', playerId: 'p5', name: 'Eve' });
  assert.equal(h.engine.allPlayerIds().length, 4);
});

test('every level deals unique, strictly ascending hands', () => {
  const h = harness({ humans: 4, seed: 9 });
  for (let level = 1; level <= 8; level++) {
    const all = h.allIds().flatMap((id) => {
      const hand = h.hand(id);
      assert.equal(hand.length, level);
      assert.deepEqual(hand, [...new Set(hand)].sort((a, b) => a - b));
      return hand;
    });
    assert.equal(new Set(all).size, all.length);
    h.clearLevel();
    if (level < 8) h.ack();
  }
  assert.equal(h.phase(), 'VICTORY');
});

// ------------------------------------------------------------------ Rewards & caps

test('two player campaign grants exact rewards and caps stars and questions at three', () => {
  const h = harness();
  assert.equal(h.view().questions, 1, 'everyone starts with one question card');
  assert.equal(h.view().maxQuestions, 3);
  const expected = [
    [2, 1, 2], [2, 2, 2], [3, 2, 2], [3, 2, 3], [3, 3, 3], [4, 3, 3],
    [4, 3, 3], [4, 3, 3], [5, 3, 3], [5, 3, 3], [5, 3, 3], [5, 3, 3]
  ];
  expected.forEach(([lives, stars, questions], i) => {
    h.clearLevel();
    assert.equal(h.view().lives, lives, `lives after level ${i + 1}`);
    assert.equal(h.view().shurikens, stars, `stars after level ${i + 1}`);
    assert.equal(h.view().questions, questions, `questions after level ${i + 1}`);
    if (i < 11) { assert.equal(h.phase(), 'LEVEL_COMPLETE'); h.ack(); }
  });
  assert.equal(h.phase(), 'VICTORY');
  assert.deepEqual(h.eventsOf('level_cleared').map((e) => e.reward), [
    'QUESTION', 'SHURIKEN', 'LIFE', 'QUESTION', 'SHURIKEN', 'LIFE', 'NONE', 'NONE', 'LIFE', 'NONE', 'NONE', 'NONE'
  ]);
  assert.ok(h.eventsOf('info_toast').some((e) => e.message.includes('question cards') && e.message.includes('level 7')));
  assert.deepEqual(h.eventsOf('victory_achieved'), [{ type: 'victory_achieved', isBlindMode: false, livesRemaining: 5 }]);
  assert.ok(h.eventsOf('info_toast').some((e) => e.message.includes('level 8')));
});

test('question card rewards land on every level without a star or a life', () => {
  const rewards = Array.from({ length: 12 }, (_, i) => M.Rules.rewardForLevel(i + 1));
  assert.deepEqual(rewards, [
    'QUESTION', 'SHURIKEN', 'LIFE', 'QUESTION', 'SHURIKEN', 'LIFE',
    'QUESTION', 'SHURIKEN', 'LIFE', 'QUESTION', 'QUESTION', 'QUESTION'
  ]);
});

test('asking names the holder of the lowest card, never its value, and discards nothing', () => {
  const h = harness({ humans: 3 });
  h.concentrate();
  h.rig({ p1: [40, 80], p2: [20, 90], p3: [60] });
  h.tick(700);
  h.engine.dispatch({ type: 'ask_question', playerId: 'p3' });
  const v = h.view();
  assert.equal(v.questions, 0);
  assert.deepEqual(v.questionAnswer, { askedByName: 'Cyd', playerId: 'p2', playerName: 'Bea', remainingMs: M.QUESTION_GLOW_MS });
  assert.deepEqual(h.eventsOf('question_answered'), [
    { type: 'question_answered', byPlayerName: 'Cyd', playerId: 'p2', playerName: 'Bea', questionsRemaining: 0 }
  ]);
  assert.deepEqual(h.hand('p2'), [20, 90], 'nothing is discarded');
  assert.equal(v.silenceDurationMs, 700, 'asking is not a card play');
  const strip = (x) => ({ ...x, localPlayerId: '', myHand: [] });
  assert.deepEqual(strip(h.view('p1')), strip(h.view('p2')), 'everyone sees the same answer');

  h.engine.dispatch({ type: 'ask_question', playerId: 'p1' });
  assert.equal(h.eventsOf('question_answered').length, 1, 'no cards left to ask with');
});

test('questions need the playing phase, a human asker and cards in play', () => {
  const h = harness({ humans: 1, ai: ['ZEN'] });
  h.engine.dispatch({ type: 'ask_question', playerId: 'p1' });
  assert.equal(h.view().questions, 1, 'not during concentration');
  h.concentrate();
  h.engine.dispatch({ type: 'ask_question', playerId: 'ai1' });
  assert.equal(h.view().questions, 1, 'AI minds never ask');
  h.engine.dispatch({ type: 'ask_question', playerId: 'p1' });
  assert.equal(h.view().questions, 0);
});

test('the answer fades after five seconds or as soon as a card lands', () => {
  const h = harness();
  h.concentrate();
  h.rig({ p1: [10, 50], p2: [30, 70] });
  h.engine.dispatch({ type: 'ask_question', playerId: 'p2' });
  h.tick(M.QUESTION_GLOW_MS - 10);
  assert.equal(h.view().questionAnswer.playerId, 'p1');
  h.tick(10);
  assert.equal(h.view().questionAnswer, null);

  const k = harness();
  k.clearLevel(); k.ack();
  k.concentrate();
  k.rig({ p1: [10, 50], p2: [30, 70] });
  k.engine.dispatch({ type: 'ask_question', playerId: 'p1' });
  k.play('p1');
  assert.equal(k.view().questionAnswer, null);
});

test('continue into blind mode keeps question cards; a new run resets them', () => {
  const h = harness({ humans: 4 });
  for (let i = 0; i < 8; i++) { h.clearLevel(); if (i < 7) h.ack(); }
  assert.equal(h.view().questions, 3);
  h.engine.dispatch({ type: 'continue_blind_mode', requesterId: 'p1' });
  assert.equal(h.view().questions, 3);
  h.engine.dispatch({ type: 'restart_game', requesterId: 'p1' });
  assert.equal(h.view().questions, 1);
});

test('an AI named by the answer plays promptly', () => {
  const h = harness({ humans: 1, ai: ['ZEN'] });
  h.concentrate();
  h.rig({ p1: [70], ai1: [30] });
  h.tick(200);
  h.engine.dispatch({ type: 'ask_question', playerId: 'p1' });
  const elapsed = h.tickUntil(5000, () => h.view().centerPile.length > 0);
  assert.equal(h.view().centerPile[0].playedByPlayerId, 'ai1');
  assert.ok(elapsed <= 900, `played ${elapsed}ms after the answer`);
  assert.ok(M.baseWaitMs(30) > 3000, 'it would otherwise have waited far longer');
});

test('other AI minds hold back until the named player plays', () => {
  const h = harness({ humans: 1, ai: ['IMPULSIVE'] });
  h.concentrate();
  h.rig({ p1: [10], ai1: [12] });
  h.engine.dispatch({ type: 'ask_question', playerId: 'p1' });
  h.tick(20000);
  assert.equal(h.view().centerPile.length, 0, 'the AI knows it is not next');
  h.play('p1');
  const elapsed = h.tickUntil(5000, () => h.view().centerPile.length === 2);
  assert.ok(elapsed < 1500);
  assert.equal(h.phase(), 'LEVEL_COMPLETE');
});

test('four player campaign caps lives at five', () => {
  const h = harness({ humans: 4 });
  [4, 4, 5, 5, 5, 5, 5, 5].forEach((lives, i) => {
    h.clearLevel();
    assert.equal(h.view().lives, lives);
    if (i < 7) h.ack();
  });
  const rewards = h.eventsOf('level_cleared').map((e) => e.reward);
  assert.equal(rewards[2], 'LIFE');
  assert.equal(rewards[5], 'NONE');
  assert.equal(h.view().shurikens, 3);
});

// ------------------------------------------------------------------ Concentration

test('concentration needs every human and decays twice as fast', () => {
  const h = harness();
  h.touch('p1');
  h.tick(500);
  assert.equal(h.view().concentrationProgress, 0);
  h.touch('p2');
  h.tick(700);
  assert.equal(h.view().concentrationProgress, 0.5);
  h.touch('p2', false);
  h.tick(100);
  assert.ok(Math.abs(h.view().concentrationProgress - 500 / 1400) < 1e-9);
  h.tick(400);
  assert.equal(h.view().concentrationProgress, 0);
  h.touch('p2');
  h.tick(1399);
  assert.equal(h.phase(), 'CONCENTRATING');
  h.tick(1);
  assert.equal(h.phase(), 'PLAYING');
  assert.deepEqual(h.eventsOf('concentration_synced'), [{ type: 'concentration_synced', level: 1 }]);
  assert.ok(h.view().players.every((p) => !p.isTouchingTable));
});

// ------------------------------------------------------------------ Play & mistakes

test('ascending play clears the level', () => {
  const h = harness();
  h.concentrate();
  h.rig({ p1: [30, 10], p2: [40, 20] });
  h.tick(900);
  assert.equal(h.view().silenceDurationMs, 900);
  h.play('p1');
  assert.equal(h.view().silenceDurationMs, 0);
  h.play('p2'); h.play('p1'); h.play('p2');
  assert.equal(h.phase(), 'LEVEL_COMPLETE');
  assert.deepEqual(h.view().centerPile.map((c) => c.value), [10, 20, 30, 40]);
  assert.equal(h.view().centerPile.at(-1).timestampMs, h.now);
  assert.equal(h.eventsOf('mistake_triggered').length, 0);
});

test('mistake discards every lower card across hands and costs one life', () => {
  const h = harness({ humans: 4 });
  h.concentrate();
  h.rig({ p1: [50, 90], p2: [10, 60], p3: [20, 30], p4: [70] });
  h.play('p1');
  const expected = {
    playedCard: 50, playedByPlayerId: 'p1', playedByName: 'Ada',
    discardedLowerCards: [
      { value: 10, ownerPlayerId: 'p2', ownerName: 'Bea' },
      { value: 20, ownerPlayerId: 'p3', ownerName: 'Cyd' },
      { value: 30, ownerPlayerId: 'p3', ownerName: 'Cyd' }
    ],
    livesRemaining: 3
  };
  assert.equal(h.phase(), 'MISTAKE_REVEAL');
  assert.deepEqual(h.view().lastMistake, expected);
  assert.deepEqual(h.eventsOf('mistake_triggered'), [{ type: 'mistake_triggered', summary: expected }]);
  h.play('p2');
  assert.deepEqual(h.hand('p2'), [60]);
  h.ack();
  assert.equal(h.phase(), 'PLAYING');
  assert.equal(h.view().lastMistake, null);
  h.play('p2'); h.play('p4'); h.play('p1');
  assert.equal(h.phase(), 'LEVEL_COMPLETE');
});

test('losing the last life ends in defeat and restart resets', () => {
  const h = harness();
  h.concentrate();
  h.rig({ p1: [40, 80], p2: [30, 70] });
  h.play('p1');
  h.ack();
  h.play('p1');
  assert.equal(h.phase(), 'DEFEAT');
  assert.deepEqual(h.eventsOf('game_defeated'), [{ type: 'game_defeated', reachedLevel: 1 }]);
  h.engine.dispatch({ type: 'restart_game', requesterId: 'p1' });
  assert.equal(h.phase(), 'CONCENTRATING');
  assert.equal(h.view().lives, 2);
});

test('AI seats cannot acknowledge overlays', () => {
  const h = harness({ humans: 1, ai: ['ZEN'] });
  h.concentrate();
  h.rig({ p1: [60], ai1: [20] });
  h.play('p1');
  h.ack('ai1');
  assert.equal(h.phase(), 'MISTAKE_REVEAL');
  h.ack('p1');
  assert.equal(h.phase(), 'LEVEL_COMPLETE');
});

// ------------------------------------------------------------------ Throwing stars

test('unanimous throwing star discards every lowest card', () => {
  const h = harness({ humans: 3 });
  h.concentrate();
  h.rig({ p1: [15, 60], p2: [25, 70], p3: [35, 80] });
  h.propose('p2');
  assert.equal(h.phase(), 'SHURIKEN_VOTE');
  assert.equal(h.view().shurikenProposedByName, 'Bea');
  assert.deepEqual(h.view().players.map((p) => p.shurikenVote), ['PENDING', 'AGREED', 'PENDING']);
  h.vote('p1', true);
  h.vote('p3', true);
  assert.equal(h.phase(), 'PLAYING');
  assert.equal(h.view().shurikens, 0);
  assert.deepEqual(h.view().lastShuriken.discardedLowestCards.map((c) => c.value), [15, 25, 35]);
  assert.deepEqual(h.hand('p1'), [60]);
});

test('a single decline cancels the star', () => {
  const h = harness({ humans: 3 });
  h.concentrate();
  h.propose('p1');
  h.vote('p2', true);
  h.vote('p3', false);
  assert.equal(h.phase(), 'PLAYING');
  assert.equal(h.view().shurikens, 1);
  assert.deepEqual(h.eventsOf('shuriken_cancelled'), [{ type: 'shuriken_cancelled', byPlayerName: 'Cyd' }]);
});

test('a star that empties every hand completes the level', () => {
  const h = harness();
  h.concentrate();
  h.rig({ p1: [5], p2: [9] });
  h.propose('p1');
  h.vote('p2', true);
  assert.equal(h.phase(), 'LEVEL_COMPLETE');
});

// ------------------------------------------------------------------ Blind mode

test('blind mode hides cards and reveals chronologically with penalties', () => {
  const h = harness({ blind: true });
  h.concentrate();
  h.rig({ p1: [10, 50], p2: [30, 40] });
  h.play('p1'); h.play('p2'); h.play('p1');
  assert.deepEqual(h.view().centerPile.map((c) => c.value), [0, 0, 0]);
  assert.ok(h.eventsOf('card_played').every((e) => e.value === 0 && e.wasFaceDown));
  h.play('p2');
  assert.equal(h.phase(), 'BLIND_REVEAL');
  assert.ok(h.view().blindReveal.entries.every((e) => e.value === 0 && !e.isOutOfOrder));
  h.ack();
  h.tick(849);
  assert.equal(h.view().blindReveal.revealedCount, 0);
  h.tick(1);
  assert.deepEqual(h.view().centerPile.map((c) => c.value), [10, 0, 0, 0]);
  h.tick(3 * M.BLIND_REVEAL_INTERVAL_MS);
  const r = h.view().blindReveal;
  assert.deepEqual(r.entries.map((e) => [e.value, e.isOutOfOrder]), [[10, false], [30, false], [50, false], [40, true]]);
  assert.equal(r.mistakesFound, 1);
  assert.equal(h.view().lives, 1);
  h.ack();
  assert.equal(h.phase(), 'LEVEL_COMPLETE');
});

test('blind reveal that exhausts lives ends in defeat', () => {
  const h = harness({ blind: true });
  h.concentrate();
  h.rig({ p1: [90, 95], p2: [10, 20] });
  h.play('p1'); h.play('p1'); h.play('p2'); h.play('p2');
  h.tick(3 * M.BLIND_REVEAL_INTERVAL_MS);
  assert.equal(h.phase(), 'BLIND_REVEAL');
  h.tick(M.BLIND_REVEAL_INTERVAL_MS);
  assert.equal(h.phase(), 'DEFEAT');
});

test('continue into blind mode keeps lives and stars', () => {
  const h = harness({ humans: 4 });
  for (let i = 0; i < 8; i++) { h.clearLevel(); if (i < 7) h.ack(); }
  h.engine.dispatch({ type: 'continue_blind_mode', requesterId: 'p1' });
  const v = h.view();
  assert.equal(v.phase, 'CONCENTRATING');
  assert.equal(v.isBlindMode, true);
  assert.equal(v.level, 1);
  assert.equal(v.lives, 5);
  assert.equal(v.shurikens, 3);
  h.engine.dispatch({ type: 'return_to_lobby', requesterId: 'p1' });
  assert.equal(h.phase(), 'LOBBY');
  assert.equal(h.view().isBlindMode, false);
});

// ------------------------------------------------------------------ Level recap

const recap = (h) => (h.view().levelRecap || []).map((c) => [c.value, c.playerName, c.fate, c.order]);

test('the true card order is revealed only once the level is over', () => {
  const h = harness();
  h.concentrate();
  h.rig({ p1: [30, 10], p2: [40, 20] });
  h.play('p1'); h.play('p2'); h.play('p1');
  assert.equal(h.view().levelRecap, null, 'never during play');
  h.play('p2');
  assert.equal(h.phase(), 'LEVEL_COMPLETE');
  assert.deepEqual(recap(h), [[10, 'Ada', 'PLAYED', 1], [20, 'Bea', 'PLAYED', 2], [30, 'Ada', 'PLAYED', 3], [40, 'Bea', 'PLAYED', 4]]);
  h.ack();
  assert.equal(h.view().levelRecap, null, 'cleared for the next level');
});

test('a failed level shows the early plays, lost cards and unplayed cards', () => {
  const h = harness();
  h.concentrate();
  h.rig({ p1: [40, 80], p2: [30, 70, 95] });
  h.play('p1');
  assert.equal(h.phase(), 'MISTAKE_REVEAL');
  assert.equal(h.view().levelRecap, null, 'a mistake is not the end of the level');
  h.ack();
  h.play('p1');
  assert.equal(h.phase(), 'DEFEAT');
  assert.deepEqual(recap(h), [
    [30, 'Bea', 'DISCARDED', null],
    [40, 'Ada', 'MISTAKE', 1],
    [70, 'Bea', 'DISCARDED', null],
    [80, 'Ada', 'MISTAKE', 2],
    [95, 'Bea', 'UNPLAYED', null]
  ]);
});

test('throwing star discards are marked in the recap', () => {
  const h = harness();
  h.concentrate();
  h.rig({ p1: [5, 50], p2: [9, 60] });
  h.propose('p1');
  h.vote('p2', true);
  h.play('p1'); h.play('p2');
  assert.deepEqual(recap(h), [[5, 'Ada', 'STAR', null], [9, 'Bea', 'STAR', null], [50, 'Ada', 'PLAYED', 1], [60, 'Bea', 'PLAYED', 2]]);
});

test('blind mode recap marks cards that landed out of order', () => {
  const h = harness({ blind: true });
  h.concentrate();
  h.rig({ p1: [10, 50], p2: [30, 40] });
  h.play('p1'); h.play('p2'); h.play('p1'); h.play('p2');
  h.tick(4 * M.BLIND_REVEAL_INTERVAL_MS);
  assert.equal(h.view().levelRecap, null, 'not during the reveal');
  h.ack();
  assert.deepEqual(recap(h), [[10, 'Ada', 'PLAYED', 1], [30, 'Bea', 'PLAYED', 2], [40, 'Bea', 'MISTAKE', 4], [50, 'Ada', 'PLAYED', 3]]);
});

// ------------------------------------------------------------------ Privacy

test('projection never leaks another hand', () => {
  const h = harness({ humans: 4, seed: 3 });
  h.clearLevel(); h.ack(); h.clearLevel(); h.ack();
  h.concentrate();
  const strip = (v) => ({ ...v, localPlayerId: '', myHand: [] });
  const neutral = strip(h.view('p1'));
  for (const id of [...h.allIds(), 'spectator']) assert.deepEqual(strip(h.view(id)), neutral);
  assert.deepEqual(h.view('spectator').myHand, []);
});

test('state version and events are flushed once per change', () => {
  const h = harness();
  const versions = [];
  h.engine.on('state', (v) => versions.push(v));
  h.touch('p1');
  h.touch('p1');
  h.engine.tick(0);
  assert.equal(versions.length, 1);
});

// ------------------------------------------------------------------ AI minds

test('base wait curve is monotonic and compressed', () => {
  const waits = Array.from({ length: 100 }, (_, i) => M.baseWaitMs(i + 1));
  assert.ok(waits.every((w, i) => i === 0 || w > waits[i - 1]));
  assert.ok(M.baseWaitMs(2) - M.baseWaitMs(1) >= 250 && M.baseWaitMs(2) - M.baseWaitMs(1) <= 320);
  assert.ok(M.baseWaitMs(99) < 12000);
  for (let gap = 1; gap < 100; gap++) {
    const est = M.estimatedStepsCounted(M.baseWaitMs(gap));
    assert.ok(est === gap || est === gap - 1, `gap ${gap} -> ${est}`);
  }
});

test('solo AI plays its lowest card after a gap-paced silence', () => {
  const h = harness({ humans: 1, ai: ['STEADY'] });
  h.concentrate();
  h.rig({ p1: [90], ai1: [6] });
  const elapsed = h.tickUntil(20000, () => h.view().centerPile.length > 0);
  assert.equal(h.view().centerPile[0].playedByPlayerId, 'ai1');
  assert.ok(Math.abs(elapsed - M.baseWaitMs(6)) <= M.baseWaitMs(6) * 0.05);
  h.tick(30000);
  assert.deepEqual(h.hand('p1'), [90]);
});

test('AI never peeks: timing is identical whatever the human holds', () => {
  const timeFor = (humanCard) => {
    const h = harness({ seed: 77, humans: 1, ai: ['ZEN'] });
    h.concentrate();
    h.rig({ p1: [humanCard], ai1: [40] });
    return h.tickUntil(30000, () => h.view().centerPile.length > 0);
  };
  const reference = timeFor(99);
  assert.equal(timeFor(7), reference);
  assert.equal(timeFor(41), reference);
});

test('AI focus tell ramps, caps at 0.95 and resets after the play', () => {
  const h = harness({ humans: 1, ai: ['ZEN'] });
  h.concentrate();
  h.rig({ p1: [99], ai1: [30] });
  const samples = [];
  h.tickUntil(30000, () => {
    samples.push(h.view().players.find((p) => p.id === 'ai1').focusTension);
    return h.view().centerPile.length > 0;
  }, 20);
  const before = samples.slice(0, -1);
  assert.ok(before.slice(0, 100).every((t) => t === 0));
  assert.ok(before.every((t) => t <= 0.95));
  assert.ok(before.at(-1) > 0.85);
  assert.equal(h.view().players.find((p) => p.id === 'ai1').focusTension, 0);
});

test('a table of AI minds clears a level in ascending order', () => {
  const h = harness({ seed: 5, humans: 1, ai: ['STEADY', 'ZEN', 'ORACLE'] });
  h.concentrate();
  h.rig({ p1: [], ai1: [12, 55], ai2: [30, 78], ai3: [41, 90] });
  h.tickUntil(120000, () => h.phase() === 'LEVEL_COMPLETE', 33);
  assert.deepEqual(h.view().centerPile.map((c) => c.value), [12, 30, 41, 55, 78, 90]);
  assert.equal(h.eventsOf('mistake_triggered').length, 0);
});

test('AI minds follow a human onto the orb, instantly when the last human holds', () => {
  const h = harness({ humans: 2, ai: ['CHAOS'] });
  const aiTouching = () => h.view().players.find((p) => p.id === 'ai1').isTouchingTable;
  h.touch('p1');
  h.tick(140);
  assert.equal(aiTouching(), false);
  h.tick(450);
  assert.equal(aiTouching(), true);
  const solo = harness({ humans: 1, ai: ['ZEN', 'ORACLE'] });
  solo.touch('p1');
  assert.ok(solo.view().players.filter((p) => p.isAi).every((p) => p.isTouchingTable));
});

test('AI minds agree to a star when their cards are far away', () => {
  const h = harness({ humans: 1, ai: ['ZEN', 'CAUTIOUS'] });
  h.concentrate();
  h.rig({ p1: [50, 60], ai1: [80, 90], ai2: [85, 95] });
  h.propose('p1');
  h.tick(440);
  assert.equal(h.phase(), 'SHURIKEN_VOTE');
  h.tickUntil(1100, () => h.phase() === 'PLAYING');
  assert.equal(h.view().shurikens, 0);
});

test('an AI with an imminent card occasionally declines the star', () => {
  let declined = 0;
  let agreed = 0;
  for (let seed = 0; seed < 40; seed++) {
    const h = harness({ seed, humans: 1, ai: ['IMPULSIVE'] });
    h.concentrate();
    h.rig({ p1: [50], ai1: [2] });
    h.propose('p1');
    h.tickUntil(1200, () => h.phase() !== 'SHURIKEN_VOTE');
    if (h.eventsOf('shuriken_cancelled').length) declined++;
    if (h.eventsOf('shuriken_executed').length) agreed++;
  }
  assert.equal(declined + agreed, 40);
  assert.ok(declined > 0 && agreed > 0);
});

test('AI plays face down in blind mode without leaking the value', () => {
  const h = harness({ humans: 1, blind: true, ai: ['ZEN'] });
  h.concentrate();
  h.rig({ p1: [80], ai1: [15] });
  h.tickUntil(20000, () => h.view().centerPile.length > 0);
  assert.equal(h.view().centerPile[0].value, 0);
  assert.deepEqual(h.eventsOf('card_played'), [
    { type: 'card_played', value: 0, playerId: 'ai1', playerName: 'Zen', wasFaceDown: true }
  ]);
});

// ------------------------------------------------------------------ Two players, one screen

test('two local humans: isolated hands and a shared star vote', () => {
  const h = harness({ humans: 2, seed: 2026 });
  h.clearLevel(); h.ack(); h.clearLevel(); h.ack();
  h.concentrate();
  const a = h.hand('p1');
  const b = h.hand('p2');
  assert.equal(a.length, 3);
  assert.ok(a.every((c) => !b.includes(c)));
  h.propose('p2');
  h.vote('p1', true);
  assert.equal(h.view().shurikens, 1);
  assert.deepEqual(h.hand('p1'), a.slice(1));
});
