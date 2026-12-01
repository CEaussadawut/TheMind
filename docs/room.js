/* The Mind — online room host protocol (transport-agnostic).
 *
 * The hosting browser runs the authoritative engine; every guest connection receives only its
 * own PlayerGameView, exactly like the Android host phone's LAN server. Messages reuse the LAN
 * wire envelopes:
 *   host -> guest: welcome | server_state | server_event | error_notice | heartbeat | room_closed
 *   guest -> host: hello {name, playerId?} | client_intent {intent} | heartbeat
 *
 * A connection is anything with send(message) and close(); app.js adapts PeerJS to it and the
 * Node tests use in-memory fakes. Works as a browser global (window.MindRoom) and in Node.
 */
(function (root, factory) {
  if (typeof module === 'object' && module.exports) module.exports = factory();
  else root.MindRoom = factory();
})(typeof self !== 'undefined' ? self : this, function () {
  'use strict';

  var CODE_ALPHABET = 'ABCDEFGHJKLMNPQRSTUVWXYZ'; // no I / O to avoid misreads
  var CODE_LENGTH = 4;
  var PEER_PREFIX = 'the-mind-web-v1-';
  var MAX_PLAYERS = 4;
  var HEARTBEAT_TIMEOUT_MS = 15000;

  /** Intents a guest may send, mapped to the field that must name the guest's own seat. */
  var GUEST_INTENTS = {
    set_table_touch: 'playerId',
    set_focus_tension: 'playerId',
    play_lowest_card: 'playerId',
    propose_shuriken: 'playerId',
    ask_question: 'playerId',
    question_message: 'playerId',
    vote_shuriken: 'playerId',
    acknowledge_overlay: 'playerId',
    update_player_name: 'playerId',
    continue_blind_mode: 'requesterId',
    restart_game: 'requesterId'
  };

  /** Overlay buttons carry the phase/level they answer, so a late tap never skips a screen. */
  var PHASE_GUARDED = { acknowledge_overlay: true, continue_blind_mode: true, restart_game: true };

  function randomCode(random) {
    var next = random || Math.random;
    var code = '';
    for (var i = 0; i < CODE_LENGTH; i++) code += CODE_ALPHABET[Math.floor(next() * CODE_ALPHABET.length)];
    return code;
  }

  /** Returns the canonical room code, or null when raw is not a valid code. */
  function normalizeCode(raw) {
    var code = String(raw == null ? '' : raw).toUpperCase().replace(/[^A-Z]/g, '');
    if (code.length !== CODE_LENGTH) return null;
    for (var i = 0; i < code.length; i++) if (CODE_ALPHABET.indexOf(code[i]) === -1) return null;
    return code;
  }

  function peerIdFor(code) { return PEER_PREFIX + code; }

  function defaultPlayerId() { return 'web-' + Math.random().toString(36).slice(2, 8); }

  function cleanName(raw) {
    return String(raw == null ? '' : raw).replace(/\s+/g, ' ').trim().slice(0, 20);
  }

  function safeSend(conn, message) {
    try { conn.send(message); } catch (e) { /* connection already gone */ }
  }

  /**
   * @param engine MindEngine.Engine already in its lobby (initLobby called by the host).
   * @param options {hostId, hostName, roomCode, now?, schedule?, cancel?, stateIntervalMs?, newPlayerId?}
   */
  function RoomHost(engine, options) {
    var self = this;
    this.engine = engine;
    this.hostId = options.hostId;
    this.hostName = options.hostName;
    this.roomCode = options.roomCode;
    this.now = options.now || function () { return Date.now(); };
    this.schedule = options.schedule || function (fn, ms) { return setTimeout(fn, ms); };
    this.cancel = options.cancel || function (handle) { clearTimeout(handle); };
    this.stateIntervalMs = options.stateIntervalMs == null ? 50 : options.stateIntervalMs;
    this.newPlayerId = options.newPlayerId || defaultPlayerId;
    this.guests = [];
    this.closed = false;
    this._pruneQueued = false;
    this._unsubscribe = [
      engine.on('state', function () { self._onState(); }),
      engine.on('event', function (event) { self._broadcast({ type: 'server_event', event: event }); })
    ];
  }

  /** Number of guests currently connected and seated. */
  RoomHost.prototype.guestCount = function () {
    return this.guests.filter(function (g) { return g.welcomed; }).length;
  };

  RoomHost.prototype.isAttached = function (playerId) {
    return !!this._guestById(playerId);
  };

  RoomHost.prototype.receive = function (conn, message) {
    if (this.closed || !message || typeof message !== 'object') return;
    var guest = this._guestFor(conn);
    if (message.type === 'hello') {
      if (!guest) this._hello(conn, message);
      return;
    }
    if (!guest || !guest.welcomed) return;
    guest.lastSeen = this.now();
    if (message.type === 'client_intent') this._intent(guest, message.intent);
  };

  /** A guest connection closed or failed. */
  RoomHost.prototype.drop = function (conn) {
    var guest = this._guestFor(conn);
    if (!guest) return;
    this._detach(guest);
    if (this.closed || !guest.welcomed || this._guestById(guest.playerId)) return;
    if (this.engine.phase === 'LOBBY') this.engine.dispatch({ type: 'remove_player', playerId: guest.playerId });
    else this.engine.setPlayerConnected(guest.playerId, false);
  };

  /** Host removes a seat from the lobby; a connected guest is told why and disconnected. */
  RoomHost.prototype.kick = function (playerId) {
    var guest = this._guestById(playerId);
    if (guest) {
      safeSend(guest.conn, { type: 'room_closed', reason: 'The host removed you from the room' });
      this._detach(guest);
      guest.conn.close();
    }
    this.engine.dispatch({ type: 'remove_player', playerId: playerId });
  };

  /** Sends heartbeats and disconnects guests that have gone silent. Returns how many were dropped. */
  RoomHost.prototype.heartbeat = function () {
    if (this.closed) return 0;
    var now = this.now();
    var stale = [];
    this.guests.forEach(function (g) {
      if (!g.welcomed) return;
      if (now - g.lastSeen > HEARTBEAT_TIMEOUT_MS) stale.push(g);
      else safeSend(g.conn, { type: 'heartbeat', timestampMs: now });
    });
    var self = this;
    stale.forEach(function (g) {
      g.conn.close();
      self.drop(g.conn);
    });
    return stale.length;
  };

  /** Ends the room for everyone. */
  RoomHost.prototype.close = function (reason) {
    if (this.closed) return;
    var message = { type: 'room_closed', reason: reason || 'The host closed the room' };
    this.guests.slice().forEach(function (g) {
      safeSend(g.conn, message);
      g.conn.close();
    }, this);
    this.guests.slice().forEach(this._detach, this);
    this._unsubscribe.forEach(function (off) { off(); });
    this.closed = true;
  };

  // ------------------------------------------------------------------ internals

  RoomHost.prototype._hello = function (conn, message) {
    var engine = this.engine;
    var view = engine.projectForPlayer(this.hostId);
    var wanted = typeof message.playerId === 'string' ? message.playerId : '';
    var hostId = this.hostId;
    var seat = view.players.filter(function (p) { return p.id === wanted && p.id !== hostId && !p.isAi; })[0];
    var guest = { conn: conn, playerId: null, welcomed: false, lastSeen: this.now(), lastStateAt: -Infinity, timer: null };

    if (seat) {
      // Reconnect: the seat follows the newest connection; a stale one still holding it is closed.
      var stale = this._guestById(seat.id);
      if (stale) {
        this._detach(stale);
        stale.conn.close();
      }
      guest.playerId = seat.id;
      this.guests.push(guest);
      engine.dispatch({ type: 'join_player', playerId: seat.id, name: seat.name });
    } else {
      if (view.phase !== 'LOBBY') return this._refuse(conn, 'This game has already started — ask the host to return to the lobby.');
      if (view.players.length >= MAX_PLAYERS) return this._refuse(conn, 'This room is full (4 minds).');
      guest.playerId = this.newPlayerId();
      this.guests.push(guest);
      engine.dispatch({ type: 'join_player', playerId: guest.playerId, name: cleanName(message.name) || 'Guest', isAi: false });
    }

    safeSend(conn, { type: 'welcome', assignedPlayerId: guest.playerId, roomCode: this.roomCode, hostName: this.hostName });
    guest.welcomed = true;
    this._sendState(guest);
  };

  RoomHost.prototype._refuse = function (conn, reason) {
    safeSend(conn, { type: 'error_notice', message: reason });
    conn.close();
  };

  RoomHost.prototype._intent = function (guest, intent) {
    if (!intent || typeof intent !== 'object') return;
    var idField = GUEST_INTENTS[intent.type];
    if (!idField) return;
    if (intent[idField] !== undefined && intent[idField] !== guest.playerId) return; // no impersonation
    var engine = this.engine;
    if (PHASE_GUARDED[intent.type]) {
      if (intent.phase !== engine.phase) return;
      if (intent.level != null && intent.level !== engine.level) return;
    }
    if (intent.type === 'restart_game' && engine.phase !== 'VICTORY' && engine.phase !== 'DEFEAT') return;
    var safe = {};
    Object.keys(intent).forEach(function (k) { if (k !== 'phase' && k !== 'level') safe[k] = intent[k]; });
    safe[idField] = guest.playerId;
    engine.dispatch(safe);
  };

  RoomHost.prototype._onState = function () {
    if (this.closed) return;
    this.guests.forEach(this._queueState, this);
    if (this.engine.phase === 'LOBBY') this._queuePrune();
  };

  /** Back in the lobby, seats of guests who are no longer connected are released. */
  RoomHost.prototype._queuePrune = function () {
    if (this._pruneQueued) return;
    this._pruneQueued = true;
    var self = this;
    this.schedule(function () {
      self._pruneQueued = false;
      if (self.closed || self.engine.phase !== 'LOBBY') return;
      self.engine.projectForPlayer(self.hostId).players.forEach(function (p) {
        if (!p.isAi && p.id !== self.hostId && !self._guestById(p.id)) {
          self.engine.dispatch({ type: 'remove_player', playerId: p.id });
        }
      });
    }, 0);
  };

  /** At most one snapshot per guest every stateIntervalMs, always the latest state. */
  RoomHost.prototype._queueState = function (guest) {
    if (!guest.welcomed || guest.timer) return;
    var wait = guest.lastStateAt + this.stateIntervalMs - this.now();
    if (wait <= 0) {
      this._sendState(guest);
      return;
    }
    var self = this;
    guest.timer = this.schedule(function () {
      guest.timer = null;
      if (self.guests.indexOf(guest) !== -1) self._sendState(guest);
    }, wait);
  };

  RoomHost.prototype._sendState = function (guest) {
    guest.lastStateAt = this.now();
    safeSend(guest.conn, { type: 'server_state', view: this.engine.projectForPlayer(guest.playerId) });
  };

  RoomHost.prototype._broadcast = function (message) {
    this.guests.forEach(function (g) { if (g.welcomed) safeSend(g.conn, message); });
  };

  RoomHost.prototype._detach = function (guest) {
    var i = this.guests.indexOf(guest);
    if (i !== -1) this.guests.splice(i, 1);
    if (guest.timer) {
      this.cancel(guest.timer);
      guest.timer = null;
    }
  };

  RoomHost.prototype._guestFor = function (conn) {
    for (var i = 0; i < this.guests.length; i++) if (this.guests[i].conn === conn) return this.guests[i];
    return null;
  };

  RoomHost.prototype._guestById = function (playerId) {
    for (var i = 0; i < this.guests.length; i++) if (this.guests[i].playerId === playerId) return this.guests[i];
    return null;
  };

  return {
    RoomHost: RoomHost,
    randomCode: randomCode,
    normalizeCode: normalizeCode,
    peerIdFor: peerIdFor,
    cleanName: cleanName,
    CODE_LENGTH: CODE_LENGTH,
    MAX_PLAYERS: MAX_PLAYERS,
    HEARTBEAT_TIMEOUT_MS: HEARTBEAT_TIMEOUT_MS
  };
});
