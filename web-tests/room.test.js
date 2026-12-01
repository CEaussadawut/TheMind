// Online room host protocol: privacy, validation, reconnects, throttling.
// Run: node --test web-tests/
'use strict';

const test = require('node:test');
const assert = require('node:assert/strict');
const M = require('../docs/engine.js');
const R = require('../docs/room.js');

function fakeConn() {
  return {
    sent: [],
    closed: false,
    send(message) { this.sent.push(JSON.parse(JSON.stringify(message))); },
    close() { this.closed = true; },
    of(type) { return this.sent.filter((m) => m.type === type); },
    lastView() { const s = this.of('server_state'); return s.length ? s[s.length - 1].view : null; }
  };
}

function setup({ interval = 0 } = {}) {
  const t = { now: 0, tasks: [] };
  t.engine = new M.Engine({ seed: 7, clock: () => t.now });
  t.engine.initLobby('p1', 'Host', 'MYRA');
  let n = 0;
  t.room = new R.RoomHost(t.engine, {
    hostId: 'p1',
    hostName: 'Host',
    roomCode: 'MYRA',
    now: () => t.now,
    stateIntervalMs: interval,
    newPlayerId: () => `web-${++n}`,
    schedule: (fn, ms) => { const task = { fn, at: t.now + ms, done: false }; t.tasks.push(task); return task; },
    cancel: (task) => { task.done = true; }
  });
  t.advance = (ms) => {
    t.now += ms;
    t.tasks.filter((k) => !k.done && k.at <= t.now).forEach((k) => { k.done = true; k.fn(); });
  };
  t.join = (name, playerId) => {
    const conn = fakeConn();
    t.room.receive(conn, { type: 'hello', name, playerId });
    return conn;
  };
  t.intent = (conn, intent) => t.room.receive(conn, { type: 'client_intent', intent });
  t.hand = (id) => t.engine.projectForPlayer(id).myHand;
  return t;
}

test('a guest joining the lobby is welcomed with its own seat and a snapshot', () => {
  const t = setup();
  const a = t.join('  Nova  ');
  assert.equal(a.sent[0].type, 'welcome');
  assert.deepEqual(a.sent[0], { type: 'welcome', assignedPlayerId: 'web-1', roomCode: 'MYRA', hostName: 'Host' });
  assert.equal(a.sent[1].type, 'server_state');
  assert.equal(a.lastView().localPlayerId, 'web-1');
  assert.deepEqual(t.engine.allPlayerIds(), ['p1', 'web-1']);
  assert.equal(t.engine.projectForPlayer('p1').players[1].name, 'Nova');

  const b = t.join('Orion');
  assert.ok(a.of('server_event').some((m) => m.event.type === 'player_joined' && m.event.playerName === 'Orion'));
  assert.ok(!b.of('server_event').some((m) => m.event.type === 'player_joined'));
  assert.equal(t.room.guestCount(), 2);
});

test('every guest only ever receives its own hand', () => {
  const t = setup();
  const a = t.join('Nova');
  const b = t.join('Orion');
  t.engine.dispatch({ type: 'start_game', requesterId: 'p1' });
  const va = a.lastView();
  const vb = b.lastView();
  assert.deepEqual(va.myHand, t.hand('web-1'));
  assert.deepEqual(vb.myHand, t.hand('web-2'));
  const strip = (v) => ({ ...v, localPlayerId: '', myHand: [] });
  assert.deepEqual(strip(va), strip(vb));
  for (const conn of [a, b]) {
    for (const m of conn.of('server_state')) {
      assert.equal(m.view.localPlayerId, conn === a ? 'web-1' : 'web-2');
    }
  }
});

test('guests act only as themselves and never with host powers', () => {
  const t = setup();
  const a = t.join('Nova');
  t.intent(a, { type: 'start_game', requesterId: 'web-1' });
  t.intent(a, { type: 'set_blind_mode', enabled: true });
  t.intent(a, { type: 'join_player', playerId: 'evil', name: 'Evil' });
  t.intent(a, { type: 'remove_player', playerId: 'p1' });
  assert.equal(t.engine.phase, 'LOBBY');
  assert.equal(t.engine.isBlindMode, false);
  assert.deepEqual(t.engine.allPlayerIds(), ['p1', 'web-1']);

  t.engine.dispatch({ type: 'start_game', requesterId: 'p1' });
  t.engine.dispatch({ type: 'set_table_touch', playerId: 'p1', isTouching: true });
  t.intent(a, { type: 'set_table_touch', playerId: 'p1', isTouching: false });
  assert.equal(t.engine.projectForPlayer('p1').players[0].isTouchingTable, true, 'cannot release the host');
  t.intent(a, { type: 'set_table_touch', playerId: 'web-1', isTouching: true });
  t.engine.tick(1400);
  assert.equal(t.engine.phase, 'PLAYING');

  const hostCard = t.hand('p1')[0];
  t.intent(a, { type: 'play_lowest_card', playerId: 'p1' });
  assert.deepEqual(t.hand('p1'), [hostCard], 'cannot play the host card');
  const mine = t.hand('web-1')[0];
  t.intent(a, { type: 'play_lowest_card' });
  assert.equal(t.engine.centerPile[0].value, mine);
  assert.equal(t.engine.centerPile[0].playedByPlayerId, 'web-1');
  t.intent(a, { type: 'return_to_lobby', requesterId: 'web-1' });
  assert.notEqual(t.engine.phase, 'LOBBY');
});

test('guests can call question time, type questions and resume', () => {
  const t = setup();
  const a = t.join('Nova');
  t.engine.dispatch({ type: 'start_game', requesterId: 'p1' });
  t.engine.dispatch({ type: 'set_table_touch', playerId: 'p1', isTouching: true });
  t.intent(a, { type: 'set_table_touch', playerId: 'web-1', isTouching: true });
  t.engine.tick(1400);
  t.intent(a, { type: 'ask_question', playerId: 'p1' });
  assert.equal(t.engine.questions, 1, 'cannot ask in the host name');
  t.intent(a, { type: 'ask_question' });
  assert.equal(t.engine.phase, 'QUESTION');
  assert.ok(a.of('server_event').some((m) => m.event.type === 'question_asked' && m.event.byPlayerName === 'Nova'));
  t.intent(a, { type: 'question_message', text: 'anything under 20?' });
  t.intent(a, { type: 'question_message', playerId: 'p1', text: 'spoofed' });
  assert.deepEqual(a.lastView().questionMessages, [{ byName: 'Nova', text: 'anything under 20?' }]);
  t.intent(a, { type: 'acknowledge_overlay', playerId: 'web-1', phase: 'QUESTION', level: 1 });
  assert.equal(t.engine.phase, 'PLAYING');
});

test('a late overlay tap never skips the next screen', () => {
  const t = setup();
  const a = t.join('Nova');
  t.engine.dispatch({ type: 'start_game', requesterId: 'p1' });
  t.engine.dispatch({ type: 'set_table_touch', playerId: 'p1', isTouching: true });
  t.intent(a, { type: 'set_table_touch', playerId: 'web-1', isTouching: true });
  t.engine.tick(1400);
  [[t.hand('p1')[0], 'p1'], [t.hand('web-1')[0], 'web-1']].sort((x, y) => x[0] - y[0])
    .forEach(([, id]) => t.engine.dispatch({ type: 'play_lowest_card', playerId: id }));
  assert.equal(t.engine.phase, 'LEVEL_COMPLETE');

  t.intent(a, { type: 'acknowledge_overlay', playerId: 'web-1', phase: 'MISTAKE_REVEAL', level: 1 });
  t.intent(a, { type: 'acknowledge_overlay', playerId: 'web-1', phase: 'LEVEL_COMPLETE', level: 2 });
  t.intent(a, { type: 'acknowledge_overlay', playerId: 'web-1' });
  assert.equal(t.engine.phase, 'LEVEL_COMPLETE');
  t.intent(a, { type: 'acknowledge_overlay', playerId: 'web-1', phase: 'LEVEL_COMPLETE', level: 1 });
  assert.equal(t.engine.phase, 'CONCENTRATING');
  assert.equal(t.engine.level, 2);

  t.intent(a, { type: 'restart_game', requesterId: 'web-1', phase: 'CONCENTRATING', level: 2 });
  assert.equal(t.engine.level, 2, 'restart only from victory or defeat');
});

test('full rooms and games in progress refuse newcomers', () => {
  const t = setup();
  t.join('A');
  t.join('B');
  t.join('C');
  const late = t.join('D');
  assert.deepEqual(late.sent, [{ type: 'error_notice', message: 'This room is full (4 minds).' }]);
  assert.equal(late.closed, true);

  const u = setup();
  u.join('A');
  u.engine.dispatch({ type: 'start_game', requesterId: 'p1' });
  const midGame = u.join('B');
  assert.equal(midGame.sent[0].type, 'error_notice');
  assert.match(midGame.sent[0].message, /already started/);
  assert.deepEqual(u.engine.allPlayerIds(), ['p1', 'web-1']);
});

test('disconnects free lobby seats but keep in-game seats for a reconnect', () => {
  const t = setup();
  const a = t.join('Nova');
  t.room.drop(a);
  assert.deepEqual(t.engine.allPlayerIds(), ['p1']);

  const b = t.join('Orion');
  t.engine.dispatch({ type: 'start_game', requesterId: 'p1' });
  const hand = t.hand('web-2');
  t.room.drop(b);
  assert.equal(t.engine.projectForPlayer('p1').players[1].isConnected, false);

  const again = t.join('ignored name', 'web-2');
  assert.deepEqual(again.sent[0], { type: 'welcome', assignedPlayerId: 'web-2', roomCode: 'MYRA', hostName: 'Host' });
  assert.deepEqual(again.lastView().myHand, hand);
  const seat = t.engine.projectForPlayer('p1').players[1];
  assert.equal(seat.isConnected, true);
  assert.equal(seat.name, 'Orion');

  const twin = t.join('Orion', 'web-2');
  assert.equal(again.closed, true, 'stale connection is closed when the seat is reclaimed');
  assert.equal(twin.of('welcome').length, 1);
  assert.equal(t.room.guestCount(), 1);
  t.room.drop(again);
  assert.equal(t.engine.projectForPlayer('p1').players[1].isConnected, true, 'old socket closing does not unseat the new one');
});

test('returning to the lobby releases seats of guests who left mid-game', () => {
  const t = setup();
  const a = t.join('Nova');
  t.join('Orion');
  t.engine.dispatch({ type: 'start_game', requesterId: 'p1' });
  t.room.drop(a);
  t.engine.dispatch({ type: 'return_to_lobby', requesterId: 'p1' });
  t.advance(0);
  assert.deepEqual(t.engine.allPlayerIds(), ['p1', 'web-2']);
});

test('snapshots are throttled to the latest state while events go out immediately', () => {
  const t = setup({ interval: 50 });
  const a = t.join('Nova');
  t.engine.dispatch({ type: 'start_game', requesterId: 'p1' });
  t.engine.dispatch({ type: 'set_table_touch', playerId: 'p1', isTouching: true });
  t.intent(a, { type: 'set_table_touch', playerId: 'web-1', isTouching: true });
  const before = a.of('server_state').length;
  t.advance(10);
  t.engine.tick(1400);
  assert.ok(a.of('server_event').some((m) => m.event.type === 'concentration_synced'));
  t.advance(10);
  t.engine.tick(20);
  t.advance(10);
  t.engine.tick(20);
  assert.equal(a.of('server_state').length, before, 'held back inside the window');
  t.advance(50);
  assert.equal(a.of('server_state').length, before + 1, 'one trailing snapshot');
  assert.equal(a.lastView().phase, 'PLAYING');
  assert.equal(a.lastView().silenceDurationMs, 40);
});

test('silent guests are dropped by the heartbeat and kicked guests are told why', () => {
  const t = setup();
  const a = t.join('Nova');
  const b = t.join('Orion');
  t.advance(10000);
  t.room.receive(b, { type: 'heartbeat' });
  t.advance(6000);
  assert.equal(t.room.heartbeat(), 1);
  assert.equal(a.closed, true);
  assert.deepEqual(t.engine.allPlayerIds(), ['p1', 'web-2']);
  assert.ok(b.of('heartbeat').length > 0);

  t.room.kick('web-2');
  assert.deepEqual(b.of('room_closed'), [{ type: 'room_closed', reason: 'The host removed you from the room' }]);
  assert.equal(b.closed, true);
  assert.deepEqual(t.engine.allPlayerIds(), ['p1']);
});

test('closing the room notifies everyone and stops broadcasting', () => {
  const t = setup();
  const a = t.join('Nova');
  t.room.close();
  assert.deepEqual(a.of('room_closed'), [{ type: 'room_closed', reason: 'The host closed the room' }]);
  assert.equal(a.closed, true);
  const count = a.sent.length;
  t.engine.dispatch({ type: 'set_blind_mode', enabled: true });
  assert.equal(a.sent.length, count);
});

test('room codes are short, unambiguous and validated', () => {
  for (let i = 0; i < 200; i++) assert.match(R.randomCode(), /^[A-HJ-NP-Z]{4}$/);
  assert.equal(R.normalizeCode(' myra '), 'MYRA');
  assert.equal(R.normalizeCode('MY-RA'), 'MYRA');
  assert.equal(R.normalizeCode('MYRO'), null, 'O is never used');
  assert.equal(R.normalizeCode('MYR'), null);
  assert.equal(R.peerIdFor('MYRA'), 'the-mind-web-v1-MYRA');
});
