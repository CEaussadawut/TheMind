/* The Mind — play in the browser (vanilla, zero dependencies).
 *
 * The table UI is the LAN Web Companion's (app/src/main/assets/web/app.js); instead of a
 * WebSocket to a host phone it drives engine.js — a faithful port of the native rules engine
 * and AI Minds — right here in the page. Two modes: with 1–3 AI Minds, or two players
 * sharing one screen (top seat rotated, hold-to-peek hands).
 */
(function () {
  'use strict';

  // ------------------------------------------------------------------------------------------
  // Helpers
  // ------------------------------------------------------------------------------------------

  var $ = function (id) { return document.getElementById(id); };
  var body = document.body;

  function el(tag, className, text) {
    var node = document.createElement(tag);
    if (className) node.className = className;
    if (text != null) node.textContent = String(text);
    return node;
  }

  function clamp(v, lo, hi) { return Math.max(lo, Math.min(hi, v)); }
  function now() { return Date.now(); }
  function hexColor(argb) {
    if (typeof argb !== 'number' || !isFinite(argb)) return '#2CE8F5';
    var rgb = (argb >>> 0) & 0xffffff;
    return '#' + ('000000' + rgb.toString(16)).slice(-6);
  }

  var STORE_KEY = 'themind.web.v1';
  function loadStore() {
    try { return JSON.parse(localStorage.getItem(STORE_KEY) || '{}') || {}; } catch (e) { return {}; }
  }
  function saveStore(patch) {
    var data = loadStore();
    for (var k in patch) if (Object.prototype.hasOwnProperty.call(patch, k)) data[k] = patch[k];
    try { localStorage.setItem(STORE_KEY, JSON.stringify(data)); } catch (e) { /* private mode */ }
  }

  // Official rules mirrored from GameRules for previews.
  var Rules = {
    maxLevelFor: function (n) { n = clamp(n, 2, 4); return n === 2 ? 12 : n === 3 ? 10 : 8; },
    livesFor: function (n) { return clamp(n, 2, 4); },
    rewardFor: function (level) {
      if (level === 2 || level === 5 || level === 8) return 'SHURIKEN';
      if (level === 3 || level === 6 || level === 9) return 'LIFE';
      return 'NONE';
    }
  };

  // ------------------------------------------------------------------------------------------
  // State
  // ------------------------------------------------------------------------------------------

  var store = loadStore();
  var params = new URLSearchParams(location.search);
  var PERSONALITIES = Object.keys(MindEngine.Personalities);
  var MODES = ['solo', 'duo', 'online'];
  var SEATS = ['p1', 'p2'];

  var S = {
    engine: null,
    net: null,
    invite: MindRoom.normalizeCode(params.get('room')),
    setupError: '',
    confirmAction: null,
    mode: MODES.indexOf(store.mode) !== -1 ? store.mode : 'solo',
    minds: sanitizeMinds(store.minds),
    playerId: 'p1',
    view: null,
    view2: null,
    prevView: null,
    muted: store.muted === true,
    paused: false,
    renderQueued: false,
    touching: false,
    playLockUntil: 0,
    launchingValue: null,
    pileKey: '',
    overlayKey: '',
    starArmedUntil: 0,
    lastHeartbeatAt: 0,
    toastKeys: {},
    seatHold: { p1: false, p2: false },
    seatStarArmedUntil: { p1: 0, p2: 0 },
    seatAskArmedUntil: { p1: 0, p2: 0 },
    questionArmedUntil: 0,
    recapSeen: '',
    seatKeys: { p1: '', p2: '' }
  };
  if (S.invite) S.mode = 'online';
  // One rules source: the engine's reward schedule drives the HUD tags (Question cards only
  // exist at tables with two or more humans).
  Rules.rewardFor = function (level) {
    return MindEngine.Rules.rewardFor(level, !!(S.view && S.view.questionsEnabled));
  };

  function sanitizeMinds(list) {
    var picked = (Array.isArray(list) ? list : ['ZEN', 'ORACLE']).filter(function (p, i, all) {
      return PERSONALITIES.indexOf(p) !== -1 && all.indexOf(p) === i;
    }).slice(0, 3);
    return picked.length ? picked : ['ZEN'];
  }

  // ------------------------------------------------------------------------------------------
  // Web Audio chimes (lightweight mirror of the native Kotlin synth)
  // ------------------------------------------------------------------------------------------

  var Sound = (function () {
    var ctx = null;
    var master = null;
    var noiseBuffer = null;
    var LYDIAN = [55, 57, 59, 60, 62, 64, 66, 67, 69, 71, 72, 74, 76, 78, 79, 81, 83, 84];

    function mtof(m) { return 440 * Math.pow(2, (m - 69) / 12); }
    function freqForCard(v) { return mtof(LYDIAN[Math.round((clamp(v, 1, 100) - 1) * 17 / 99)]); }

    function unlock() {
      try {
        if (!ctx) {
          var AC = window.AudioContext || window.webkitAudioContext;
          if (!AC) return;
          ctx = new AC();
          var comp = ctx.createDynamicsCompressor();
          comp.threshold.value = -14;
          comp.ratio.value = 4;
          master = ctx.createGain();
          master.gain.value = 0.85;
          master.connect(comp);
          comp.connect(ctx.destination);
          // iOS: a silent buffer in the gesture fully unlocks output.
          var silent = ctx.createBuffer(1, 1, 22050);
          var src = ctx.createBufferSource();
          src.buffer = silent;
          src.connect(ctx.destination);
          src.start(0);
        }
        if (ctx.state === 'suspended') ctx.resume();
      } catch (e) { /* audio unavailable */ }
    }

    function ready() { return ctx && master && !S.muted && ctx.state !== 'closed'; }

    function noise() {
      if (!noiseBuffer) {
        var len = Math.floor(ctx.sampleRate * 1.2);
        noiseBuffer = ctx.createBuffer(1, len, ctx.sampleRate);
        var data = noiseBuffer.getChannelData(0);
        for (var i = 0; i < len; i++) data[i] = Math.random() * 2 - 1;
      }
      return noiseBuffer;
    }

    // Decaying sine partial: raised attack, exponential decay (time constant tau), clean stop.
    function partial(freq, gain, tau, when, attack, dest) {
      if (freq <= 0 || freq > ctx.sampleRate * 0.45) return;
      var t = ctx.currentTime + (when || 0);
      var a = attack || 0.005;
      var o = ctx.createOscillator();
      var g = ctx.createGain();
      o.type = 'sine';
      o.frequency.setValueAtTime(freq, t);
      g.gain.setValueAtTime(0, t);
      g.gain.linearRampToValueAtTime(gain, t + a);
      g.gain.setTargetAtTime(0, t + a, tau);
      o.connect(g);
      g.connect(dest || master);
      o.start(t);
      o.stop(t + a + tau * 7 + 0.05);
    }

    function bell(f0, gain, tau, when, brightness) {
      var b = brightness == null ? 1 : brightness;
      partial(f0, gain, tau, when, 0.005);
      partial(f0 * 1.0021, gain * 0.35, tau * 0.9, when, 0.006);
      partial(f0 * 2, gain * 0.38 * b, tau * 0.55, when, 0.004);
      partial(f0 * 3, gain * 0.12 * b, tau * 0.35, when, 0.003);
      partial(f0 * 4.16, gain * 0.1 * b, tau * 0.22, when, 0.003);
      partial(f0 * 5.43, gain * 0.05 * b, tau * 0.15, when, 0.003);
    }

    function sweep(from, to, sweepSec, gain, tau, when, type) {
      var t = ctx.currentTime + (when || 0);
      var o = ctx.createOscillator();
      var g = ctx.createGain();
      o.type = type || 'sine';
      o.frequency.setValueAtTime(from, t);
      o.frequency.exponentialRampToValueAtTime(to, t + sweepSec);
      g.gain.setValueAtTime(0, t);
      g.gain.linearRampToValueAtTime(gain, t + 0.004);
      g.gain.setTargetAtTime(0, t + 0.004, tau);
      o.connect(g);
      g.connect(master);
      o.start(t);
      o.stop(t + tau * 7 + sweepSec + 0.05);
    }

    function noiseBurst(opts) {
      var t = ctx.currentTime + (opts.when || 0);
      var src = ctx.createBufferSource();
      src.buffer = noise();
      var filter = ctx.createBiquadFilter();
      filter.type = opts.filter || 'bandpass';
      filter.Q.value = opts.q || 1;
      filter.frequency.setValueAtTime(opts.from || 1000, t);
      if (opts.peak) filter.frequency.exponentialRampToValueAtTime(opts.peak, t + opts.peakAt);
      if (opts.to) filter.frequency.exponentialRampToValueAtTime(opts.to, t + opts.dur);
      var g = ctx.createGain();
      g.gain.setValueAtTime(0, t);
      g.gain.linearRampToValueAtTime(opts.gain, t + (opts.attack || 0.01));
      g.gain.linearRampToValueAtTime(0, t + opts.dur);
      src.connect(filter);
      filter.connect(g);
      g.connect(master);
      src.start(t, Math.random() * 0.5);
      src.stop(t + opts.dur + 0.05);
    }

    function thump(from, to, drop, gain, tau, when) {
      sweep(from, to, drop, gain, tau, when, 'sine');
      sweep(from * 2, to * 2, drop, gain * 0.35, tau * 0.7, when, 'sine');
    }

    function pad(freq, gain, attack, hold, release, when) {
      var t = ctx.currentTime + (when || 0);
      var o = ctx.createOscillator();
      var g = ctx.createGain();
      var lp = ctx.createBiquadFilter();
      lp.type = 'lowpass';
      lp.frequency.value = 1400;
      o.type = 'triangle';
      o.frequency.setValueAtTime(freq, t);
      g.gain.setValueAtTime(0, t);
      g.gain.linearRampToValueAtTime(gain, t + attack);
      g.gain.setValueAtTime(gain, t + attack + hold);
      g.gain.linearRampToValueAtTime(0, t + attack + hold + release);
      o.connect(lp);
      lp.connect(g);
      g.connect(master);
      o.start(t);
      o.stop(t + attack + hold + release + 0.05);
    }

    function guard(fn) {
      return function () {
        if (!ready()) return;
        try { fn.apply(null, arguments); } catch (e) { /* ignore */ }
      };
    }

    return {
      unlock: unlock,
      card: guard(function (v) {
        var f = freqForCard(v);
        var tau = clamp(1.05 * Math.pow(330 / f, 0.35), 0.45, 1.6);
        bell(f, 0.3, tau, 0, 1);
      }),
      faceDown: guard(function () {
        bell(293.66, 0.2, 0.38, 0, 0.35);
        thump(120, 70, 0.08, 0.25, 0.09, 0);
      }),
      touch: guard(function (on) {
        if (on) {
          [261.63, 392, 523.25, 659.26].forEach(function (f, i) {
            var t = ctx.currentTime;
            var o = ctx.createOscillator();
            var g = ctx.createGain();
            o.frequency.setValueAtTime(f, t);
            o.frequency.exponentialRampToValueAtTime(f * 1.06, t + 1.3);
            g.gain.setValueAtTime(0, t);
            g.gain.linearRampToValueAtTime(0.07 / (i + 1), t + 0.28);
            g.gain.linearRampToValueAtTime(0, t + 1.35);
            o.connect(g);
            g.connect(master);
            o.start(t);
            o.stop(t + 1.4);
          });
        } else {
          sweep(392, 329.63, 0.3, 0.06, 0.12, 0);
        }
      }),
      sync: guard(function () {
        [[261.63, 0.22], [392, 0.16]].forEach(function (pair) {
          [1, 2.76, 5.4, 8.93].forEach(function (r, k) {
            var amp = pair[1] * [1, 0.45, 0.22, 0.1][k] * 0.5;
            var tau = [3.2, 2, 1.2, 0.7][k];
            partial(pair[0] * r - 0.6, amp, tau, 0, 0.12);
            partial(pair[0] * r + 0.6, amp, tau, 0, 0.12);
          });
        });
        partial(130.81, 0.08, 2.2, 0, 0.25);
      }),
      shurikenProposed: guard(function () {
        sweep(880, 1318.51, 0.11, 0.18, 0.28, 0);
        noiseBurst({ from: 5200, to: 6400, dur: 0.32, q: 1.2, gain: 0.05, attack: 0.03 });
      }),
      shurikenExecuted: guard(function () {
        noiseBurst({ from: 500, peak: 5000, peakAt: 0.22, to: 1400, dur: 0.55, q: 2.5, gain: 0.35, attack: 0.12 });
        bell(1567.98, 0.12, 0.35, 0.2, 0.6);
        bell(2093, 0.11, 0.32, 0.32, 0.6);
      }),
      shurikenCancelled: guard(function () {
        partial(523.25, 0.14, 0.16, 0, 0.003);
        partial(1046.5, 0.035, 0.08, 0, 0.002);
        partial(392, 0.13, 0.2, 0.12, 0.003);
        partial(784, 0.03, 0.1, 0.12, 0.002);
      }),
      mistake: guard(function () {
        thump(90, 45, 0.35, 0.5, 0.32, 0);
        [2489, 2637, 2793.8, 3322.4, 3951.1, 4698.6].forEach(function (f) {
          partial(f * (1 + (Math.random() - 0.5) * 0.012), 0.025 + Math.random() * 0.025, 0.25 + Math.random() * 0.35, 0.012 + Math.random() * 0.03, 0.0015);
        });
        for (var i = 0; i < 7; i++) {
          noiseBurst({ when: Math.random() * 0.26, filter: 'highpass', from: 3000, dur: 0.006, q: 0.8, gain: 0.2 - i * 0.02, attack: 0.001 });
        }
      }),
      level: guard(function () {
        pad(130.81, 0.05, 0.3, 1.0, 1.0, 0);
        pad(196, 0.04, 0.3, 1.0, 1.0, 0);
        [261.63, 329.63, 392, 493.88, 587.33].forEach(function (f, i) { bell(f, 0.17, 1.25, i * 0.095, 1); });
      }),
      victory: guard(function () {
        pad(130.81, 0.05, 0.45, 1.5, 1.4, 0);
        pad(196, 0.04, 0.45, 1.5, 1.4, 0);
        [261.63, 329.63, 392, 493.88, 587.33, 783.99, 1046.5, 1318.51].forEach(function (f, i) { bell(f, 0.16, 1.5, i * 0.085, 1); });
        [523.25, 659.26, 987.77, 1174.66].forEach(function (f) { bell(f, 0.08, 1.8, 0.82, 0.7); });
      }),
      defeat: guard(function () {
        [329.63, 261.63, 220].forEach(function (f, i) { pad(f, 0.09, 0.35, 0.5, 0.9, i * 0.55); });
        pad(110, 0.07, 1.1, 0.4, 1.8, 0);
      }),
      heartbeat: guard(function (intensity) {
        var g = 0.22 + 0.2 * clamp(intensity, 0, 1);
        thump(62, 44, 0.08, g, 0.06, 0);
        thump(58, 42, 0.08, g * 0.7, 0.055, 0.17);
      }),
      reveal: guard(function (v, bad) {
        if (bad) {
          thump(85, 50, 0.2, 0.35, 0.18, 0);
          partial(2637, 0.04, 0.25, 0.01, 0.002);
          partial(2793.8, 0.035, 0.22, 0.012, 0.002);
        } else {
          bell(freqForCard(v), 0.16, 0.45, 0, 0.6);
        }
      }),
      joined: guard(function () {
        bell(392, 0.1, 0.45, 0, 0.6);
        bell(587.33, 0.1, 0.5, 0.09, 0.6);
      }),
      tick: guard(function () {
        partial(1760, 0.03, 0.006, 0, 0.0008);
      })
    };
  })();

  function buzz(pattern) {
    if (S.muted || !navigator.vibrate) return;
    try { navigator.vibrate(pattern); } catch (e) { /* unsupported */ }
  }

  // ------------------------------------------------------------------------------------------
  // Local engine (replaces the LAN WebSocket)
  // ------------------------------------------------------------------------------------------

  var Intent = {
    touch: function (on, id) { return { type: 'set_table_touch', playerId: id || S.playerId, isTouching: !!on }; },
    tension: function (t) { return { type: 'set_focus_tension', playerId: S.playerId, tension: t }; },
    play: function (id) { return { type: 'play_lowest_card', playerId: id || S.playerId }; },
    propose: function (id) { return { type: 'propose_shuriken', playerId: id || S.playerId }; },
    ask: function (id) { return { type: 'ask_question', playerId: id || S.playerId }; },
    vote: function (agree, id) { return { type: 'vote_shuriken', playerId: id || S.playerId, agree: !!agree }; },
    ack: function () { return withPhase({ type: 'acknowledge_overlay', playerId: S.playerId }); },
    blind: function () { return withPhase({ type: 'continue_blind_mode', requesterId: S.playerId }); },
    restart: function () { return withPhase({ type: 'restart_game', requesterId: S.playerId }); },
    lobby: function () { return { type: 'return_to_lobby', requesterId: S.playerId }; }
  };

  /** Overlay buttons name the screen they answer, so a host ignores a tap that arrives late. */
  function withPhase(intent) {
    if (S.view) {
      intent.phase = S.view.phase;
      intent.level = S.view.level;
    }
    return intent;
  }

  function send(intent) {
    if (S.net && S.net.role === 'guest') return guestSend(intent);
    if (!S.engine) return false;
    S.engine.dispatch(intent);
    return true;
  }

  function startGame(config) {
    closeNet();
    var engine = new MindEngine.Engine();
    S.engine = engine;
    S.mode = config.mode;
    S.playerId = 'p1';
    S.view = S.view2 = S.prevView = null;
    S.touching = false;
    S.seatHold = { p1: false, p2: false };
    S.seatKeys = { p1: '', p2: '' };
    S.pileKey = S.overlayKey = '';
    $('hand').textContent = '';

    engine.on('state', function () {
      if (S.engine !== engine) return;
      S.view = engine.projectForPlayer('p1');
      S.view2 = S.mode === 'duo' ? engine.projectForPlayer('p2') : null;
      scheduleRender();
    });
    engine.initLobby('p1', config.name, 'LOCAL');
    if (config.mode === 'duo') {
      engine.dispatch({ type: 'join_player', playerId: 'p2', name: config.name2, isAi: false });
    } else {
      config.minds.forEach(function (p, i) {
        engine.dispatch({
          type: 'join_player',
          playerId: 'ai' + (i + 1),
          name: MindEngine.Personalities[p].displayName,
          isAi: true,
          aiPersonality: p
        });
      });
    }
    engine.dispatch({ type: 'set_blind_mode', enabled: !!config.blind });
    // Subscribe to events only now, so seating the table does not toast "X joined".
    engine.on('event', function (e) { if (S.engine === engine) onGameEvent(e); });
    engine.dispatch({ type: 'start_game', requesterId: 'p1' });
  }

  function endGame() {
    closeNet();
    hideBanner();
    S.engine = null;
    S.view = S.view2 = S.prevView = null;
    S.playerId = 'p1';
    S.touching = false;
    S.seatHold = { p1: false, p2: false };
    body.style.setProperty('--tension', '0');
    scheduleRender();
  }

  function isHosting() { return !!(S.net && S.net.role === 'host'); }

  // ~30 Hz simulation clock. Local games pause while hidden or behind a modal; an online host
  // keeps the room running for everyone (hidden tabs tick about once a second).
  var lastTick = 0;
  setInterval(function () {
    var t = performance.now();
    var online = isHosting();
    var dt = lastTick ? Math.min(t - lastTick, online ? 1000 : 100) : 0;
    lastTick = t;
    if (!S.engine || dt <= 0) return;
    if (!online && (S.paused || document.hidden)) return;
    if (S.engine.phase !== 'LOBBY') S.engine.tick(dt);
  }, 33);

  document.addEventListener('visibilitychange', function () {
    if (document.hidden) {
      if (S.touching) releaseOrb();
      SEATS.forEach(function (id) { if (S.seatHold[id]) seatRelease(id); });
      return;
    }
    Sound.unlock();
    // Phones often drop the link while asleep: rejoin the seat right away on wake.
    var net = S.net;
    if (net && net.role === 'guest' && net.welcomed && !(net.conn && net.conn.open) && !net.retryTimer) {
      net.attempts = 0;
      reconnectGuest(net);
    }
  });

  window.addEventListener('beforeunload', function (ev) {
    if (isHosting() && S.net.room && S.net.room.guestCount() > 0) {
      ev.preventDefault();
      ev.returnValue = '';
    }
  });

  // ------------------------------------------------------------------------------------------
  // Online rooms (peer-to-peer over WebRTC via PeerJS)
  // ------------------------------------------------------------------------------------------
  // The host's page runs the engine and serves each guest only its own view (docs/room.js);
  // guests are thin clients speaking the LAN wire protocol over a WebRTC data channel.

  var LIBS = {
    peer: {
      src: 'https://cdn.jsdelivr.net/npm/peerjs@1.5.5/dist/peerjs.min.js',
      integrity: 'sha256-dgTYwxvsTxNLDRXC2AsdCV6hivAFNU9DnxQpH817QWg=',
      ready: function () { return window.Peer || (window.peerjs && window.peerjs.Peer); }
    },
    qr: {
      src: 'https://cdn.jsdelivr.net/npm/qrcode-generator@2.0.4/dist/qrcode.js',
      integrity: 'sha256-eeyG+ChWAFsciHkFz8z8++w4Icphx/1alS+qX3ePeRw=',
      ready: function () { return window.qrcode; }
    }
  };
  var libLoads = {};
  var PEER_OPTIONS = { debug: 0 };
  var GUEST_RETRY_MS = [800, 1500, 2500, 4000, 6000, 8000];
  var SEAT_KEY = 'themind.web.seat';

  /** Loads a pinned, integrity-checked library only when online play needs it. */
  function loadLib(name) {
    var lib = LIBS[name];
    if (lib.ready()) return Promise.resolve(lib.ready());
    if (!libLoads[name]) {
      libLoads[name] = new Promise(function (resolve, reject) {
        var script = document.createElement('script');
        script.src = lib.src;
        script.integrity = lib.integrity;
        script.crossOrigin = 'anonymous';
        script.async = true;
        script.onload = function () { if (lib.ready()) resolve(lib.ready()); else reject(new Error(name)); };
        script.onerror = function () {
          delete libLoads[name];
          script.remove();
          reject(new Error(name));
        };
        document.head.appendChild(script);
      });
    }
    return libLoads[name];
  }

  function loadSeat() {
    try { return JSON.parse(sessionStorage.getItem(SEAT_KEY) || 'null'); } catch (e) { return null; }
  }
  function saveSeat(seat) {
    try { sessionStorage.setItem(SEAT_KEY, JSON.stringify(seat)); } catch (e) { /* private mode */ }
  }
  function clearSeat() {
    try { sessionStorage.removeItem(SEAT_KEY); } catch (e) { /* private mode */ }
  }

  function shareUrl(code) { return location.origin + location.pathname + '?room=' + code; }

  function clearInvite() {
    S.invite = null;
    if (location.search) history.replaceState(null, '', location.pathname);
  }

  /** Tears down any room connection (host or guest) without touching the local view. */
  function closeNet() {
    var net = S.net;
    if (!net) return;
    S.net = null;
    net.closed = true;
    clearTimeout(net.retryTimer);
    clearTimeout(net.connectTimer);
    if (net.room) net.room.close();
    if (net.conn) { try { net.conn.close(); } catch (e) { /* already closed */ } }
    // Give a final room_closed message a moment to flush before the peer goes away.
    if (net.peer) setTimeout(function () { try { net.peer.destroy(); } catch (e) { /* gone */ } }, 400);
  }

  /** A room could not be opened or joined: back to setup with the reason. */
  function netFail(message) {
    closeNet();
    hideBanner();
    S.engine = null;
    S.view = S.prevView = null;
    S.setupError = message;
    scheduleRender();
  }

  function notice(title, text) {
    $('notice-title').textContent = title;
    $('notice-text').textContent = text;
    openModal('notice-modal');
  }

  function watchSignaling(net, peer) {
    // Lost the matchmaking server: open data channels keep working, but reconnect so the
    // room stays reachable for new or returning players.
    peer.on('disconnected', function () {
      setTimeout(function () {
        if (S.net === net && !peer.destroyed && peer.disconnected) {
          try { peer.reconnect(); } catch (e) { /* retried on the next drop */ }
        }
      }, 1500);
    });
  }

  // -------------------------------------------------------------- Hosting

  function hostRoom(name) {
    closeNet();
    S.setupError = '';
    S.engine = null;
    S.view = S.prevView = null;
    S.mode = 'online';
    S.playerId = 'p1';
    var net = { role: 'host', name: name, code: null, peer: null, room: null, attempts: 0 };
    S.net = net;
    scheduleRender();
    loadLib('peer').then(function (Peer) {
      if (S.net === net) openHostPeer(net, Peer);
    }, function () {
      if (S.net === net) netFail('Could not load the online module. Check your internet connection and try again.');
    });
  }

  function openHostPeer(net, Peer) {
    var code = MindRoom.randomCode();
    var peer = new Peer(MindRoom.peerIdFor(code), PEER_OPTIONS);
    net.peer = peer;
    net.code = code;
    peer.on('open', function () {
      if (S.net !== net || net.peer !== peer || net.room) return;
      beginHostedLobby(net, code);
    });
    peer.on('connection', function (conn) {
      if (S.net === net && net.room) acceptGuest(net, conn);
      else conn.close();
    });
    peer.on('error', function (err) {
      if (S.net !== net || net.peer !== peer) return;
      if (!net.room) {
        if (err.type === 'unavailable-id' && net.attempts++ < 5) {
          peer.destroy();
          openHostPeer(net, Peer);
          return;
        }
        netFail('Could not open an online room (' + err.type + '). Check your connection and try again.');
        return;
      }
      if (/network|server-error|socket/.test(err.type)) toast('Matchmaking server unreachable — reconnecting…', true);
    });
    watchSignaling(net, peer);
  }

  function beginHostedLobby(net, code) {
    var engine = new MindEngine.Engine();
    S.engine = engine;
    S.view = S.view2 = S.prevView = null;
    S.pileKey = S.overlayKey = '';
    $('hand').textContent = '';
    engine.on('state', function () {
      if (S.engine !== engine) return;
      S.view = engine.projectForPlayer('p1');
      scheduleRender();
    });
    engine.initLobby('p1', net.name, code);
    engine.on('event', function (e) { if (S.engine === engine) onGameEvent(e); });
    net.room = new MindRoom.RoomHost(engine, { hostId: 'p1', hostName: net.name, roomCode: code });
    clearInvite();
    scheduleRender();
  }

  function acceptGuest(net, conn) {
    var link = {
      send: function (message) { if (conn.open) conn.send(message); },
      close: function () { setTimeout(function () { try { conn.close(); } catch (e) { /* gone */ } }, 250); }
    };
    conn.on('data', function (message) { if (S.net === net && net.room) net.room.receive(link, message); });
    conn.on('close', function () { if (S.net === net && net.room) net.room.drop(link); });
    conn.on('error', function () { if (S.net === net && net.room) net.room.drop(link); });
  }

  function hostEngine() {
    return isHosting() && S.net.room ? S.engine : null;
  }

  function closeRoom() {
    endGame();
  }

  // -------------------------------------------------------------- Joining

  function joinRoom(code, name) {
    closeNet();
    S.setupError = '';
    S.engine = null;
    S.view = S.prevView = null;
    S.mode = 'online';
    S.playerId = null;
    var seat = loadSeat();
    var net = {
      role: 'guest',
      code: code,
      name: name,
      peer: null,
      conn: null,
      welcomed: false,
      attempts: 0,
      hostName: '',
      lastMessageAt: now(),
      playerId: seat && seat.room === code ? seat.playerId : null
    };
    S.net = net;
    scheduleRender();
    loadLib('peer').then(function (Peer) {
      if (S.net !== net) return;
      var peer = new Peer(PEER_OPTIONS);
      net.peer = peer;
      peer.on('open', function () { if (S.net === net && !net.conn) connectToHost(net); });
      peer.on('error', function (err) {
        if (S.net !== net) return;
        if (err.type === 'peer-unavailable') {
          if (net.welcomed) guestLost(net, 'The host left, so the room has closed.');
          else netFail('Room ' + code + ' was not found. Check the code, or ask the host for a fresh link.');
        } else if (!net.welcomed && !net.conn) {
          netFail('Could not reach the matchmaking server (' + err.type + '). Check your connection and try again.');
        }
      });
      watchSignaling(net, peer);
    }, function () {
      if (S.net === net) netFail('Could not load the online module. Check your internet connection and try again.');
    });
  }

  function connectToHost(net) {
    var conn = net.peer.connect(MindRoom.peerIdFor(net.code), { reliable: true, serialization: 'json' });
    net.conn = conn;
    clearTimeout(net.connectTimer);
    net.connectTimer = setTimeout(function () {
      if (S.net === net && net.conn === conn && !conn.open) {
        try { conn.close(); } catch (e) { /* gone */ }
        onGuestLinkLost(net, conn);
      }
    }, 15000);
    conn.on('open', function () {
      if (S.net !== net || net.conn !== conn) return;
      clearTimeout(net.connectTimer);
      net.lastMessageAt = now();
      conn.send({ type: 'hello', name: net.name, playerId: net.playerId || undefined });
    });
    conn.on('data', function (message) {
      if (S.net !== net || net.conn !== conn) return;
      net.lastMessageAt = now();
      onHostMessage(net, message);
    });
    conn.on('close', function () { onGuestLinkLost(net, conn); });
    conn.on('error', function () { onGuestLinkLost(net, conn); });
  }

  function onHostMessage(net, message) {
    switch (message && message.type) {
      case 'welcome':
        net.welcomed = true;
        net.attempts = 0;
        net.playerId = message.assignedPlayerId;
        net.hostName = message.hostName || '';
        S.playerId = message.assignedPlayerId;
        saveSeat({ room: net.code, playerId: net.playerId });
        hideBanner();
        scheduleRender();
        break;
      case 'server_state':
        if (message.view) {
          S.view = message.view;
          scheduleRender();
        }
        break;
      case 'server_event':
        if (message.event) onGameEvent(message.event);
        break;
      case 'error_notice':
        if (net.welcomed) {
          toast(message.message || 'Action refused', true);
        } else {
          net.refused = true;
          netFail(message.message || 'The host refused the connection.');
        }
        break;
      case 'room_closed':
        net.refused = true;
        guestLost(net, message.reason || 'The host closed the room.');
        break;
    }
  }

  function onGuestLinkLost(net, conn) {
    if (S.net !== net || net.conn !== conn || net.closed || net.refused) return;
    net.conn = null;
    clearTimeout(net.connectTimer);
    reconnectGuest(net);
  }

  function reconnectGuest(net) {
    clearTimeout(net.retryTimer);
    net.retryTimer = 0;
    if (net.attempts >= GUEST_RETRY_MS.length) {
      if (net.welcomed) guestLost(net, 'Lost the connection to the room.');
      else netFail('Could not connect to room ' + net.code + '. Some networks block direct connections — try another Wi-Fi or mobile data.');
      return;
    }
    if (net.welcomed) showBanner('Connection lost — reconnecting…');
    net.retryTimer = setTimeout(function () {
      net.retryTimer = 0;
      if (S.net !== net || net.conn) return;
      if (net.peer.disconnected) {
        try { net.peer.reconnect(); } catch (e) { /* the open handler reconnects */ }
        return; // 'open' fires again and connects to the host
      }
      connectToHost(net);
    }, GUEST_RETRY_MS[net.attempts++]);
  }

  function guestSend(intent) {
    var net = S.net;
    if (!net.welcomed || !net.conn || !net.conn.open) {
      toast('Not connected to the room', true);
      return false;
    }
    try {
      net.conn.send({ type: 'client_intent', intent: intent });
      return true;
    } catch (e) {
      return false;
    }
  }

  /** The room ended or became unreachable after we had joined it. */
  function guestLost(net, reason) {
    if (S.net !== net) return;
    clearSeat();
    clearInvite();
    endGame();
    notice('Room closed', reason);
  }

  function leaveRoom() {
    clearSeat();
    clearInvite();
    endGame();
  }

  // Heartbeats both ways; a silent link is closed and (for guests) rejoined.
  setInterval(function () {
    var net = S.net;
    if (!net) return;
    if (net.role === 'host') {
      if (net.room) net.room.heartbeat();
      return;
    }
    var conn = net.conn;
    if (!conn || !conn.open) return;
    try { conn.send({ type: 'heartbeat' }); } catch (e) { /* closing */ }
    if (net.welcomed && now() - net.lastMessageAt > 13000) {
      try { conn.close(); } catch (e) { /* gone */ }
      onGuestLinkLost(net, conn);
    }
  }, 4000);

  function showBanner(text) {
    $('conn-text').textContent = text;
    $('conn-banner').hidden = false;
  }

  function hideBanner() { $('conn-banner').hidden = true; }

  $('conn-leave').addEventListener('click', function () { Sound.tick(); leaveRoom(); });

  // -------------------------------------------------------------- Lobby view

  function renderLobby(v) {
    var net = S.net;
    var hosting = net.role === 'host';
    $('lobby-room').textContent = net.code || '····';
    if (hosting) {
      renderShare(net);
    } else {
      $('lobby-title').textContent = net.welcomed ? (net.hostName ? net.hostName + '’s room' : 'Connected') : 'Connecting…';
      $('lobby-wait').textContent = net.welcomed ? 'waiting for the host to begin…' : 'reaching room ' + net.code + '…';
    }

    var players = v && v.players ? v.players : [];
    $('lobby-count').textContent = players.length + ' / 4';
    reconcile($('lobby-roster'), players, function (p) { return p.id; }, function () {
      var li = el('li');
      li.appendChild(el('span', 'avatar'));
      li.appendChild(el('span', 'name'));
      li.appendChild(el('span', 'tags'));
      var kick = el('button', 'kick', '×');
      kick.type = 'button';
      kick.addEventListener('click', function () {
        Sound.tick();
        hostRemove(li.dataset.key);
      });
      li.appendChild(kick);
      return li;
    }, function (li, p) {
      li.style.setProperty('--accent', hexColor(p.avatarColorHex));
      li.children[1].textContent = p.name;
      li.classList.toggle('is-me', p.id === S.playerId);
      li.classList.toggle('is-offline', !p.isConnected);
      var tags = li.children[2];
      var wanted = [];
      if (p.isHost) wanted.push(['HOST', 'tag tag-host']);
      if (p.id === S.playerId) wanted.push(['YOU', 'tag tag-you']);
      if (p.isAi) wanted.push([(p.aiPersonality || 'AI') + ' MIND', 'tag tag-ai']);
      if (!p.isConnected && !p.isAi) wanted.push(['OFFLINE', 'tag tag-off']);
      var sig = JSON.stringify(wanted);
      if (tags.dataset.sig !== sig) {
        tags.dataset.sig = sig;
        tags.textContent = '';
        wanted.forEach(function (t) { tags.appendChild(el('span', t[1], t[0])); });
      }
      var kick = li.children[3];
      kick.hidden = !hosting || p.isHost;
      kick.setAttribute('aria-label', 'Remove ' + p.name);
    });

    var free = !hosting || players.length >= 4 ? [] : PERSONALITIES.filter(function (key) {
      return !players.some(function (p) { return p.isAi && p.aiPersonality === key; });
    });
    $('add-ai').hidden = !free.length;
    reconcile($('ai-add-row'), free, function (key) { return key; }, function (key) {
      var info = MindEngine.Personalities[key];
      var chip = el('button', 'ai-add');
      chip.type = 'button';
      chip.style.setProperty('--accent', hexColor(info.accentHex));
      chip.title = info.tagline;
      chip.appendChild(el('span', 'mind-dot'));
      chip.appendChild(document.createTextNode('+ ' + info.displayName));
      chip.addEventListener('click', function () {
        Sound.tick();
        hostAddAi(key);
      });
      return chip;
    }, function () {});

    var n = players.length;
    $('lobby-rules').textContent = n < 2
      ? 'Waiting for at least one more mind'
      : n + ' Minds · Levels 1–' + Rules.maxLevelFor(n) + ' · ' + Rules.livesFor(n) + ' Lives · 1 Throwing Star' +
        (players.filter(function (p) { return !p.isAi; }).length >= 2 ? ' · 1 Question' : '');
    $('lobby-blind-toggle').checked = !!(v && v.isBlindMode);
    $('lobby-blind').hidden = !(v && v.isBlindMode);
    var ready = hosting && !!net.room && n >= 2;
    $('lobby-start').disabled = !ready;
    $('lobby-hint').textContent = !net.room
      ? ''
      : n < 2 ? 'Share the link, or add an AI Mind to begin' : 'Friends can still join until you begin';
  }

  function renderShare(net) {
    var url = net.room ? shareUrl(net.code) : '';
    $('share-url').textContent = url || 'Opening your room…';
    $('copy-link').disabled = !url;
    $('share-link').hidden = !url || typeof navigator.share !== 'function';
    var box = $('share-qr');
    if (url && net.qrFor !== url) {
      net.qrFor = url;
      box.textContent = '';
      loadLib('qr').then(function (qrcode) {
        if (S.net !== net) return;
        var qr = qrcode(0, 'M');
        qr.addData(url);
        qr.make();
        box.innerHTML = qr.createSvgTag({ cellSize: 4, margin: 2, scalable: true });
        box.hidden = false;
      }, function () { box.hidden = true; });
    }
  }

  function selectShareUrl() {
    var range = document.createRange();
    range.selectNodeContents($('share-url'));
    var selection = window.getSelection();
    selection.removeAllRanges();
    selection.addRange(range);
  }

  $('copy-link').addEventListener('click', function () {
    var net = S.net;
    if (!net || !net.room) return;
    Sound.unlock();
    var url = shareUrl(net.code);
    var fallback = function () {
      selectShareUrl();
      toast('Copy the highlighted link');
    };
    if (navigator.clipboard && navigator.clipboard.writeText) {
      navigator.clipboard.writeText(url).then(function () { toast('Link copied — send it to your friends'); }, fallback);
    } else {
      fallback();
    }
  });

  $('share-link').addEventListener('click', function () {
    var net = S.net;
    if (!net || !net.room || typeof navigator.share !== 'function') return;
    navigator.share({ title: 'The Mind', text: 'Join my room in The Mind (code ' + net.code + ')', url: shareUrl(net.code) })
      .catch(function () { /* dismissed */ });
  });

  $('lobby-start').addEventListener('click', function () {
    var engine = hostEngine();
    if (!engine) return;
    Sound.unlock();
    engine.dispatch({ type: 'start_game', requesterId: 'p1' });
  });

  $('lobby-blind-toggle').addEventListener('change', function (ev) {
    var engine = hostEngine();
    if (engine) engine.dispatch({ type: 'set_blind_mode', enabled: ev.target.checked });
  });

  function hostAddAi(key) {
    var engine = hostEngine();
    if (!engine) return;
    engine.dispatch({
      type: 'join_player',
      playerId: 'ai-' + key.toLowerCase(),
      name: MindEngine.Personalities[key].displayName,
      isAi: true,
      aiPersonality: key
    });
  }

  function hostRemove(playerId) {
    var engine = hostEngine();
    if (!engine || playerId === 'p1') return;
    var seat = engine.projectForPlayer('p1').players.filter(function (p) { return p.id === playerId; })[0];
    if (!seat) return;
    if (seat.isAi) engine.dispatch({ type: 'remove_player', playerId: playerId });
    else S.net.room.kick(playerId);
  }

  // ------------------------------------------------------------------------------------------
  // Game events -> sound, haptics, VFX
  // ------------------------------------------------------------------------------------------

  function onGameEvent(e) {
    switch (e.type) {
      case 'player_joined':
        Sound.joined();
        if (e.playerName && e.playerName !== S.name) toast(e.playerName + ' joined the table');
        break;
      case 'concentration_synced':
        Sound.sync();
        fx('sync', 1100);
        buzz([20, 40, 60]);
        break;
      case 'card_played':
        if (e.wasFaceDown) Sound.faceDown(); else Sound.card(e.value);
        fx('play', 600);
        if (e.playerId === S.playerId) buzz(25);
        break;
      case 'mistake_triggered':
        Sound.mistake();
        fx('mistake', 900);
        shake();
        buzz([90, 70, 150]);
        break;
      case 'shuriken_proposed':
        Sound.shurikenProposed();
        buzz(15);
        break;
      case 'shuriken_executed':
        Sound.shurikenExecuted();
        fx('slash', 750);
        buzz([22, 60, 22, 60, 26]);
        break;
      case 'shuriken_cancelled':
        Sound.shurikenCancelled();
        if (e.byPlayerName) toast(e.byPlayerName + ' declined the throwing star');
        break;
      case 'level_cleared':
        Sound.level();
        fx('reward', 1400);
        buzz([30, 50, 30, 50, 40, 50, 60]);
        break;
      case 'blind_card_revealed':
        if (e.entry) {
          Sound.reveal(e.entry.value, e.entry.isOutOfOrder);
          if (e.entry.isOutOfOrder) { buzz(70); shake(); }
        }
        break;
      case 'victory_achieved':
        Sound.victory();
        fx('victory', 1800);
        buzz([40, 50, 40, 50, 60, 60, 220]);
        break;
      case 'game_defeated':
        Sound.defeat();
        fx('defeat', 2000);
        buzz([120, 120, 160]);
        break;
      case 'question_asked':
        Sound.shurikenProposed();
        fx('question', 1300);
        buzz([15, 40, 15]);
        break;
      case 'info_toast':
        if (e.message) toast(e.message);
        break;
    }
  }

  function fx(kind, ms) {
    var layer = $('fx-layer');
    var node = el('div', 'fx fx-' + kind);
    layer.appendChild(node);
    setTimeout(function () { node.remove(); }, ms + 50);
  }

  function shake() {
    body.classList.remove('is-shaking');
    void body.offsetWidth;
    body.classList.add('is-shaking');
    setTimeout(function () { body.classList.remove('is-shaking'); }, 520);
  }

  function toast(message, isError) {
    var key = (isError ? 'e:' : 'i:') + message;
    if (S.toastKeys[key] && now() - S.toastKeys[key] < 1500) return;
    S.toastKeys[key] = now();
    var stack = $('toasts');
    var node = el('div', 'toast' + (isError ? ' is-error' : ''), message);
    stack.appendChild(node);
    while (stack.children.length > 3) stack.firstChild.remove();
    setTimeout(function () {
      node.classList.add('is-leaving');
      setTimeout(function () { node.remove(); }, 360);
    }, 2600);
  }

  // ------------------------------------------------------------------------------------------
  // Setup view
  // ------------------------------------------------------------------------------------------

  var setupName = $('setup-name');
  var setupName2 = $('setup-name2');
  var setupBlind = $('setup-blind');
  var picker = $('mind-picker');

  setupName.value = store.name || '';
  setupName2.value = store.name2 || '';
  setupBlind.checked = store.blind === true;

  PERSONALITIES.forEach(function (key) {
    var info = MindEngine.Personalities[key];
    var chip = el('button', 'mind-chip');
    chip.type = 'button';
    chip.dataset.personality = key;
    chip.setAttribute('aria-pressed', 'false');
    chip.style.setProperty('--accent', hexColor(info.accentHex));
    chip.appendChild(el('span', 'mind-dot'));
    var text = el('span', 'mind-text');
    text.appendChild(el('b', null, info.displayName));
    text.appendChild(el('small', null, info.tagline));
    chip.appendChild(text);
    chip.addEventListener('click', function () {
      Sound.unlock();
      var i = S.minds.indexOf(key);
      if (i >= 0) {
        if (S.minds.length === 1) { toast('Seat at least one AI Mind'); return; }
        S.minds.splice(i, 1);
      } else {
        if (S.minds.length >= 3) { toast('The table seats up to 3 AI Minds'); return; }
        S.minds.push(key);
      }
      Sound.tick();
      saveStore({ minds: S.minds });
      renderSetup();
    });
    picker.appendChild(chip);
  });

  var joinCode = $('join-code');
  if (S.invite) joinCode.value = S.invite;

  document.querySelectorAll('.mode-tab').forEach(function (tab) {
    tab.addEventListener('click', function () {
      Sound.unlock();
      Sound.tick();
      S.mode = tab.dataset.mode;
      S.setupError = '';
      saveStore({ mode: S.mode });
      scheduleRender();
    });
  });

  setupBlind.addEventListener('change', function () {
    saveStore({ blind: setupBlind.checked });
    renderSetup();
  });

  joinCode.addEventListener('input', function () {
    var pos = joinCode.selectionStart;
    joinCode.value = joinCode.value.toUpperCase().replace(/[^A-Z]/g, '').slice(0, 4);
    try { joinCode.setSelectionRange(pos, pos); } catch (e) { /* ignore */ }
  });
  joinCode.addEventListener('keydown', function (ev) {
    if (ev.key !== 'Enter') return;
    ev.preventDefault(); // Enter here joins; it must not submit the form (which hosts).
    tryJoin();
  });
  $('join-btn').addEventListener('click', function () { tryJoin(); });

  $('invite-dismiss').addEventListener('click', function () {
    Sound.tick();
    clearInvite();
    S.mode = 'solo';
    S.setupError = '';
    scheduleRender();
  });

  function cleanName(input) { return input.value.replace(/\s+/g, ' ').trim().slice(0, 20); }

  function setupError(message, field) {
    S.setupError = message;
    renderSetup();
    if (field) field.focus();
  }

  function tryJoin() {
    Sound.unlock();
    var name = cleanName(setupName);
    var code = MindRoom.normalizeCode(joinCode.value);
    if (!name) return setupError('Choose a name so your teammates know you', setupName);
    if (!code) return setupError('Enter the 4-letter room code', joinCode);
    saveStore({ name: name });
    if (document.activeElement) document.activeElement.blur();
    joinRoom(code, name);
  }

  $('setup-form').addEventListener('submit', function (ev) {
    ev.preventDefault();
    Sound.unlock();
    saveStore({ name: cleanName(setupName), name2: cleanName(setupName2), blind: setupBlind.checked, mode: S.mode, minds: S.minds });
    if (S.mode === 'online') {
      if (S.invite) return tryJoin();
      if (!cleanName(setupName)) return setupError('Choose a name so your teammates know you', setupName);
      if (document.activeElement) document.activeElement.blur();
      hostRoom(cleanName(setupName));
      return;
    }
    S.setupError = '';
    var name = cleanName(setupName) || (S.mode === 'duo' ? 'North' : 'You');
    var name2 = cleanName(setupName2) || 'South';
    if (document.activeElement) document.activeElement.blur();
    startGame({ mode: S.mode, name: name, name2: name2, minds: S.minds.slice(), blind: setupBlind.checked });
  });

  function renderSetup() {
    var invited = !!S.invite;
    body.dataset.mode = S.mode;
    body.dataset.invite = invited ? '1' : '0';
    document.querySelectorAll('.mode-tab').forEach(function (tab) {
      var on = tab.dataset.mode === S.mode;
      tab.classList.toggle('is-active', on);
      tab.setAttribute('aria-checked', on ? 'true' : 'false');
    });
    $('invite-code').textContent = S.invite || '';
    $('start-btn').querySelector('.btn-label').textContent = S.mode === 'online' ? 'HOST A ROOM' : 'BEGIN EXPERIMENT';
    var joinBtn = $('join-btn');
    joinBtn.classList.toggle('btn-primary', invited);
    joinBtn.classList.toggle('btn-glow', invited);
    joinBtn.classList.toggle('btn-violet', !invited);
    var status = $('setup-status');
    status.textContent = S.setupError;
    status.classList.toggle('is-error', !!S.setupError);
    $('name-label').textContent = S.mode === 'duo' ? 'First player (bottom seat)' : 'Your mind name';
    picker.querySelectorAll('.mind-chip').forEach(function (chip) {
      var on = S.minds.indexOf(chip.dataset.personality) !== -1;
      chip.classList.toggle('is-on', on);
      chip.setAttribute('aria-pressed', on ? 'true' : 'false');
    });
    var n = S.mode === 'duo' ? 2 : 1 + S.minds.length;
    $('setup-rules').textContent = n + ' Minds · Levels 1–' + Rules.maxLevelFor(n) + ' · ' +
      Rules.livesFor(n) + ' Lives · 1 Throwing Star' + (S.mode === 'duo' ? ' · 1 Question' : '') +
      (setupBlind.checked ? ' · Blind' : '');
  }

  // ------------------------------------------------------------------------------------------
  // Help items: throwing stars & question cards
  // ------------------------------------------------------------------------------------------

  /** One compact chip per help item (art + count), so 5 lives, 3 stars and 3 questions fit a phone HUD. */
  function renderHelp(container, kind, count, usable, onTap) {
    var chip = container.querySelector('.help-chip');
    if (!chip) {
      chip = el('button', 'help-chip ' + kind);
      chip.type = 'button';
      chip.appendChild(kind === 'question' ? el('span', 'help-art q-face', '?') : el('span', 'help-art'));
      chip.appendChild(el('span', 'help-count'));
      chip.addEventListener('click', onTap);
      container.appendChild(chip);
    }
    count = Math.max(0, count | 0);
    chip.querySelector('.help-count').textContent = '×' + count;
    chip.setAttribute('aria-label', (kind === 'star' ? 'Throwing stars: ' : 'Question cards: ') + count);
    chip.classList.toggle('is-empty', count === 0);
    chip.classList.toggle('is-usable', usable);
    if (!usable) chip.classList.remove('is-armed');
  }

  function rewardIcon(reward) {
    if (reward === 'QUESTION') return el('span', 'q-face q-mini', '?');
    var img = el('img');
    img.alt = '';
    img.src = reward === 'LIFE' ? 'art/art_life_rabbit.jpg' : 'art/art_shuriken_card.jpg';
    return img;
  }

  function questionArt() {
    var art = el('div', 'ov-art q-face q-art');
    art.appendChild(el('span', null, '?'));
    return art;
  }

  function onQuestionTap(ev) {
    var v = S.view;
    if (S.mode === 'duo' || !v || v.phase !== 'PLAYING' || v.questions <= 0) return;
    var chip = ev.currentTarget;
    if (now() < S.questionArmedUntil) {
      S.questionArmedUntil = 0;
      chip.classList.remove('is-armed');
      send(Intent.ask());
      return;
    }
    S.questionArmedUntil = now() + 2500;
    chip.classList.add('is-armed');
    Sound.tick();
    buzz(10);
    toast('Tap again to use a question card: the game pauses so you can talk');
    setTimeout(function () { chip.classList.remove('is-armed'); }, 2500);
  }

  /** Question time: the game is paused so the players can ask each other anything. */
  function buildQuestion(card, v) {
    var me = (v.players || []).filter(function (p) { return p.id === S.playerId; })[0];
    var asker = v.questionAskedByName || 'A mind';
    var mine = S.mode !== 'duo' && me && me.name === v.questionAskedByName;
    card.appendChild(el('p', 'ov-eyebrow', 'QUESTION CARD'));
    card.appendChild(el('h2', 'ov-title is-gold', mine ? 'Ask your question' : asker + ' has a question'));
    card.appendChild(questionArt());
    var online = !!S.net;
    card.appendChild(el('p', 'ov-text', online
      ? 'The game is paused. Ask each other anything: type below, or just talk if you share a call.'
      : 'The game is paused. Ask each other anything out loud, then resume.'));
    if (online) {
      var log = el('ul', 'q-log');
      log.id = 'q-log';
      log.hidden = true;
      card.appendChild(log);
      var form = el('form', 'q-form');
      var input = el('input');
      input.id = 'q-input';
      input.type = 'text';
      input.maxLength = MindEngine.MAX_QUESTION_MESSAGE_LENGTH;
      input.placeholder = 'Type a question or an answer…';
      input.autocomplete = 'off';
      input.setAttribute('enterkeyhint', 'send');
      input.setAttribute('aria-label', 'Question or answer');
      var sendBtn = el('button', 'btn btn-violet', 'SEND');
      sendBtn.type = 'submit';
      form.appendChild(input);
      form.appendChild(sendBtn);
      form.addEventListener('submit', function (ev) {
        ev.preventDefault();
        var text = input.value.replace(/\s+/g, ' ').trim();
        if (text && send({ type: 'question_message', playerId: S.playerId, text: text })) input.value = '';
      });
      card.appendChild(form);
    }
    var actions = el('div', 'ov-actions');
    actions.appendChild(button('RESUME PLAY', 'btn-primary btn-glow', function (b) {
      b.disabled = true;
      send(Intent.ack());
    }));
    card.appendChild(actions);
    renderQuestionChat(v);
  }

  /** Keeps the typed questions and answers current without rebuilding (and wiping) the input. */
  function renderQuestionChat(v) {
    var log = $('q-log');
    if (!log) return;
    var messages = v.phase === 'QUESTION' ? v.questionMessages || [] : [];
    var last = messages[messages.length - 1];
    var sig = messages.length + ':' + (last ? last.byName + '\u0000' + last.text : '');
    if (log.dataset.sig === sig) return;
    log.dataset.sig = sig;
    log.textContent = '';
    messages.forEach(function (m) {
      var li = el('li');
      li.appendChild(el('b', null, m.byName));
      li.appendChild(document.createTextNode(' ' + m.text));
      log.appendChild(li);
    });
    log.hidden = !messages.length;
    log.scrollTop = log.scrollHeight;
  }

  /** A teammate's remaining hand as a small fan of face-down backs (values stay secret). */
  function renderMateFan(fan, count) {
    var shown = Math.min(Math.max(count | 0, 0), 12);
    while (fan.children.length < shown) fan.appendChild(el('span', 'mate-back'));
    while (fan.children.length > shown) fan.lastChild.remove();
    fan.classList.toggle('is-empty', shown === 0);
    fan.style.setProperty('--step', (shown <= 4 ? 8 : shown <= 8 ? 5 : 3.5) + 'px');
    Array.prototype.forEach.call(fan.children, function (back, i) {
      var t = shown > 1 ? i / (shown - 1) - 0.5 : 0;
      back.style.setProperty('--r', (t * Math.min(7 * shown, 36)).toFixed(1) + 'deg');
    });
    fan.setAttribute('aria-label', count === 1 ? '1 card left' : count + ' cards left');
  }

  // ------------------------------------------------------------------------------------------
  // Level recap: the true card order, shown before every level result
  // ------------------------------------------------------------------------------------------

  /** Identifies one level ending; null when there is nothing to recap (Blind Mode has its own reveal). */
  function levelRecapKey(v) {
    if (v.isBlindMode || !v.levelRecap || !v.levelRecap.length) return null;
    if (v.phase !== 'LEVEL_COMPLETE' && v.phase !== 'VICTORY' && v.phase !== 'DEFEAT') return null;
    return v.phase + ':' + v.level + ':' + v.levelRecap.map(function (c) { return c.value; }).join('.');
  }

  var FATE_LABEL = { DISCARDED: 'lost', STAR: 'star', UNPLAYED: 'unplayed' };

  function buildRecap(card, v, recapKey) {
    var cards = v.levelRecap;
    var failed = v.phase === 'DEFEAT';
    var counts = {};
    cards.forEach(function (c) { counts[c.fate] = (counts[c.fate] || 0) + 1; });
    card.appendChild(el('p', 'ov-eyebrow', 'LEVEL ' + v.level + ' · THE TRUE ORDER'));
    card.appendChild(el('h2', 'ov-title' + (failed ? ' is-crimson' : counts.MISTAKE ? '' : ' is-gold'),
      failed ? 'Where it slipped' : counts.MISTAKE ? 'Every card, in order' : 'Perfectly in sync'));
    var row = el('div', 'ov-cards recap-cards' + (cards.length > 16 ? ' is-dense' : ''));
    cards.forEach(function (c, i) {
      var item = el('div', 'ov-card-item recap-item fate-' + c.fate);
      var node = makeCard(c.value, false, 'is-mini' + (c.fate === 'MISTAKE' ? ' is-error' : ''));
      node.style.animationDelay = Math.min(i * 0.06, 1.6) + 's';
      item.appendChild(node);
      var mine = c.playerId === S.playerId && S.mode !== 'duo';
      item.appendChild(el('span', 'recap-name', mine ? 'you' : c.playerName));
      var fate = c.fate === 'PLAYED' || c.fate === 'MISTAKE'
        ? '#' + c.order + (c.fate === 'MISTAKE' ? ' ✗' : '')
        : FATE_LABEL[c.fate] || '';
      item.appendChild(el('span', 'recap-fate', fate));
      row.appendChild(item);
    });
    card.appendChild(row);
    var stats = el('div', 'ov-stats');
    stats.appendChild(stat('In order', counts.PLAYED || 0));
    if (counts.MISTAKE) stats.appendChild(stat('Out of order', counts.MISTAKE));
    if (counts.DISCARDED) stats.appendChild(stat('Lost', counts.DISCARDED));
    if (counts.STAR) stats.appendChild(stat('Stars', counts.STAR));
    if (counts.UNPLAYED) stats.appendChild(stat('Unplayed', counts.UNPLAYED));
    card.appendChild(stats);
    card.appendChild(el('p', 'ov-note', '#n is the order each card was played'));
    var actions = el('div', 'ov-actions');
    actions.appendChild(button('SEE RESULT →', 'btn-primary btn-glow', function () {
      S.recapSeen = recapKey;
      scheduleRender();
    }));
    card.appendChild(actions);
  }

  // ------------------------------------------------------------------------------------------
  // Table view
  // ------------------------------------------------------------------------------------------

  var orb = $('orb');
  var hand = $('hand');

  function renderTable(v) {
    var prev = S.prevView;
    var players = v.players || [];

    // HUD
    $('lvl-num').textContent = v.level;
    $('lvl-max').textContent = '/' + v.maxLevel;
    var reward = Rules.rewardFor(v.level);
    var rewardTag = $('lvl-reward');
    if (reward === 'NONE') {
      rewardTag.hidden = true;
    } else if (rewardTag.dataset.reward !== reward || rewardTag.hidden) {
      rewardTag.hidden = false;
      rewardTag.dataset.reward = reward;
      rewardTag.textContent = '';
      rewardTag.appendChild(rewardIcon(reward));
      rewardTag.appendChild(document.createTextNode('+1'));
    }
    $('lvl-blind').hidden = !v.isBlindMode;
    renderTokens($('lives'), 'life', v.lives, false);
    var canPropose = S.mode !== 'duo' && v.phase === 'PLAYING' && v.shurikens > 0 && v.cardsRemainingInLevel > 0;
    renderHelp($('stars'), 'star', v.shurikens, canPropose, onStarTap);
    var canAsk = S.mode !== 'duo' && v.questionsEnabled && v.phase === 'PLAYING' && v.questions > 0 && v.cardsRemainingInLevel > 0;
    renderHelp($('questions'), 'question', v.questions, canAsk, onQuestionTap);
    $('questions').hidden = !v.questionsEnabled;

    // Silence tension
    var tension = v.phase === 'PLAYING' ? clamp((v.silenceDurationMs || 0) / 9000, 0, 1) : 0;
    body.style.setProperty('--tension', tension.toFixed(3));
    body.dataset.tensionHigh = tension > 0.5 ? '1' : '0';
    if (tension > 0.5) {
      var k = (tension - 0.5) / 0.5;
      var interval = 1800 - 900 * k;
      if (now() - S.lastHeartbeatAt > interval) {
        S.lastHeartbeatAt = now();
        Sound.heartbeat(k);
      }
    }

    if (S.mode === 'duo') {
      renderSeats();
    } else {
      renderTeammates(v, players);
      renderHand(v);
    }
    renderAltar(v, players, prev);
    renderOverlay(v, players);
    renderQuestionChat(v);
  }

  function renderTokens(container, kind, count, usable) {
    count = Math.max(0, count | 0);
    var tokens = container.querySelectorAll('.token');
    for (var i = tokens.length; i < count; i++) {
      var t = el('button', 'token ' + kind);
      t.type = 'button';
      t.setAttribute('aria-label', kind === 'life' ? 'Life' : 'Throwing star');
      if (kind === 'star') t.addEventListener('click', onStarTap);
      else t.tabIndex = -1;
      container.appendChild(t);
    }
    for (var j = tokens.length - 1; j >= count; j--) tokens[j].remove();
    var empty = container.querySelector('.token-empty');
    if (count === 0 && !empty) container.appendChild(el('span', 'token-empty', kind === 'life' ? 'no lives' : 'no stars'));
    if (count > 0 && empty) empty.remove();
    if (kind === 'star') {
      container.querySelectorAll('.token').forEach(function (t) {
        t.classList.toggle('is-usable', usable);
        if (!usable) t.classList.remove('is-armed');
      });
    }
  }

  function onStarTap(ev) {
    var v = S.view;
    if (S.mode === 'duo' || !v || v.phase !== 'PLAYING' || v.shurikens <= 0) return;
    var t = ev.currentTarget;
    if (now() < S.starArmedUntil) {
      S.starArmedUntil = 0;
      t.classList.remove('is-armed');
      send(Intent.propose());
      return;
    }
    S.starArmedUntil = now() + 2500;
    t.classList.add('is-armed');
    Sound.tick();
    buzz(10);
    toast('Tap the star again to propose it to the team');
    setTimeout(function () { t.classList.remove('is-armed'); }, 2500);
  }

  function renderTeammates(v, players) {
    var mates = players.filter(function (p) { return p.id !== S.playerId; });
    reconcile($('teammates'), mates, function (p) { return p.id; }, function () {
      var chip = el('div', 'mate');
      var mini = el('div', 'mate-fan');
      var text = el('div', 'mate-text');
      text.appendChild(el('span', 'mate-name'));
      text.appendChild(el('span', 'mate-state'));
      chip.appendChild(mini);
      chip.appendChild(text);
      return chip;
    }, function (chip, p) {
      chip.style.setProperty('--accent', hexColor(p.avatarColorHex));
      chip.style.setProperty('--t', clamp(p.focusTension || 0, 0, 1).toFixed(2));
      renderMateFan(chip.querySelector('.mate-fan'), p.cardCount);
      chip.querySelector('.mate-name').textContent = p.name;
      chip.classList.toggle('is-offline', !p.isConnected);
      chip.classList.toggle('is-touching', v.phase === 'CONCENTRATING' && p.isTouchingTable);
      chip.className = chip.className.replace(/\bvote-\w+/g, '').trim();
      var state;
      if (!p.isConnected && !p.isAi) state = 'OFFLINE';
      else if (v.phase === 'CONCENTRATING') state = p.isTouchingTable ? 'HOLDING' : 'NOT YET';
      else if (v.phase === 'SHURIKEN_VOTE') {
        chip.classList.add('vote-' + p.shurikenVote);
        state = p.shurikenVote === 'AGREED' ? 'AGREES' : p.shurikenVote === 'DECLINED' ? 'DECLINED' : 'DECIDING';
      } else if (p.isAi) state = (p.aiPersonality || 'AI') + ' MIND';
      else state = 'MIND';
      chip.querySelector('.mate-state').textContent = state;
    });
  }

  function renderAltar(v, players, prev) {
    var caption = $('altar-caption');
    if (v.phase === 'CONCENTRATING') {
      if (prev && prev.phase !== 'CONCENTRATING') S.touching = false;
      var progress = clamp(v.concentrationProgress || 0, 0, 1);
      $('ring-progress').style.strokeDashoffset = String(100 - progress * 100);
      var holding = S.mode === 'duo' ? S.seatHold.p1 || S.seatHold.p2 : S.touching;
      orb.classList.toggle('is-held', holding);
      $('orb-label').textContent = progress >= 0.999 ? 'SYNCED' : holding ? 'HOLDING' : S.mode === 'duo' ? 'BOTH HOLD' : 'HOLD';
      renderOrbDots(players);
      var waiting = players.filter(function (p) { return !p.isTouchingTable && p.isConnected; }).length;
      if (S.mode === 'duo') {
        caption.textContent = waiting > 0 ? 'Both minds hold their pads together' : 'All minds together…';
        return;
      }
      caption.textContent = S.touching
        ? (waiting > 0 ? 'Holding · waiting for ' + waiting + ' more mind' + (waiting === 1 ? '' : 's') : 'All minds together…')
        : 'Silence — all minds hold together';
      return;
    }
    if (S.touching) S.touching = false;

    var pile = v.centerPile || [];
    $('pile-empty').hidden = pile.length > 0;
    var last = pile[pile.length - 1];
    var key = pile.length + ':' + (last ? last.timestampMs + ':' + last.value + ':' + last.wasFaceDown : '');
    if (key !== S.pileKey) {
      var isNew = pile.length > 0 && S.pileKey !== '' && (!prev || (prev.centerPile || []).length < pile.length);
      S.pileKey = key;
      var stack = $('pile-stack');
      stack.textContent = '';
      var rotations = ['-5deg', '3deg', '0deg'];
      var recent = pile.slice(-3);
      recent.forEach(function (rec, i) {
        var offset = 3 - recent.length + i;
        var card = makeCard(rec.value, rec.wasFaceDown && !rec.value);
        card.style.setProperty('--rot', rotations[offset]);
        if (isNew && i === recent.length - 1) card.classList.add('is-new');
        stack.appendChild(card);
      });
    }

    if (v.phase === 'PLAYING' || v.phase === 'SHURIKEN_VOTE' || v.phase === 'MISTAKE_REVEAL') {
      caption.textContent = '';
      var pill = el('span', 'pill');
      var remaining = v.cardsRemainingInLevel;
      var left = remaining === 1 ? '1 card left' : remaining + ' cards left';
      pill.textContent = last ? 'Played by ' + last.playedByName + ' · ' + left : left + ' in the level';
      if (S.mode === 'duo' && v.phase === 'SHURIKEN_VOTE') {
        pill.textContent = (v.shurikenProposedByName || 'A mind') + ' proposes a throwing star · both seats decide';
      }
      caption.appendChild(pill);
    } else {
      caption.textContent = '';
    }
  }

  function renderOrbDots(players) {
    var container = $('orb-dots');
    reconcile(container, players, function (p) { return p.id; }, function () {
      var dot = el('span', 'orb-dot');
      dot.appendChild(el('span', 'orb-dot-name'));
      return dot;
    }, function (dot, p, index) {
      // Two seats on one screen: the bottom player's dot sits at the bottom of the ring.
      var angle = ((S.mode === 'duo' ? 90 : -90) + (360 / Math.max(players.length, 1)) * index) * Math.PI / 180;
      var r = container.clientWidth / 2 + 4;
      dot.style.transform = 'translate(' + (Math.cos(angle) * r).toFixed(1) + 'px,' + (Math.sin(angle) * r).toFixed(1) + 'px)';
      dot.style.setProperty('--accent', hexColor(p.avatarColorHex));
      dot.classList.toggle('is-on', !!p.isTouchingTable);
      dot.firstChild.textContent = p.id === S.playerId && S.mode !== 'duo' ? 'You' : p.name;
    });
  }

  function makeCard(value, faceDown, extraClass) {
    var card = el('div', 'card' + (faceDown ? ' is-back' : '') + (extraClass ? ' ' + extraClass : ''));
    if (!faceDown) {
      card.appendChild(el('span', 'corner tl', value));
      card.appendChild(el('span', 'num', value));
      card.appendChild(el('span', 'corner br', value));
      card.setAttribute('aria-label', 'Card ' + value);
    } else {
      card.setAttribute('aria-label', 'Face-down card');
    }
    return card;
  }

  // Orb gestures
  orb.addEventListener('pointerdown', function (ev) {
    ev.preventDefault();
    Sound.unlock();
    if (S.mode === 'duo' || !S.view || S.view.phase !== 'CONCENTRATING') return;
    try { orb.setPointerCapture(ev.pointerId); } catch (e) { /* ignore */ }
    if (S.touching) return;
    S.touching = true;
    orb.classList.add('is-held');
    send(Intent.touch(true));
    Sound.touch(true);
    buzz(12);
    scheduleRender();
  });
  ['pointerup', 'pointercancel', 'lostpointercapture'].forEach(function (type) {
    orb.addEventListener(type, function () { if (S.touching) releaseOrb(); });
  });
  orb.addEventListener('contextmenu', function (ev) { ev.preventDefault(); });

  function releaseOrb() {
    S.touching = false;
    orb.classList.remove('is-held');
    if (S.view && S.view.phase === 'CONCENTRATING') {
      send(Intent.touch(false));
      Sound.touch(false);
    }
    scheduleRender();
  }

  // Hand fan
  function renderHand(v) {
    var cards = (v.myHand || []).slice();
    var canPlay = v.phase === 'PLAYING' && cards.length > 0;
    hand.classList.toggle('can-play', canPlay);

    var hint = $('hand-hint');
    var hintText = '';
    if (canPlay) hintText = 'Tap or swipe up your lowest card';
    else if (v.phase === 'CONCENTRATING') hintText = cards.length ? 'Your hand · ' + cards.length + (cards.length === 1 ? ' card' : ' cards') : '';
    else if (v.phase === 'SHURIKEN_VOTE') hintText = 'Throwing star vote in progress';
    hint.textContent = hintText;
    hint.classList.toggle('is-live', canPlay);

    var empty = hand.querySelector('.hand-empty');
    if (cards.length === 0 && v.phase === 'PLAYING') {
      if (!empty) hand.appendChild(el('div', 'hand-empty', 'HAND EMPTY — TRUST YOUR TEAMMATES'));
    } else if (empty) {
      empty.remove();
    }

    // Keyed by value (values are unique in The Mind).
    var existing = {};
    hand.querySelectorAll('.card').forEach(function (node) { existing[node.dataset.value] = node; });
    var n = cards.length;
    var width = hand.clientWidth || window.innerWidth;
    var probe = hand.querySelector('.card');
    var cardW = probe ? probe.offsetWidth : clamp(window.innerWidth * 0.195, 62, 96);
    var step = n > 1 ? Math.min(cardW * 0.64, (width - cardW - 24) / (n - 1)) : 0;
    var spread = n > 1 ? Math.min(6 * (n - 1), 44) : 0;

    cards.forEach(function (value, i) {
      var node = existing[value];
      delete existing[value];
      if (!node) {
        node = makeCard(value, false);
        node.dataset.value = value;
        bindCardGestures(node);
        hand.appendChild(node);
      }
      if (node.classList.contains('is-launching')) return;
      var t = n > 1 ? i / (n - 1) - 0.5 : 0;
      var angle = spread * t;
      var x = (i - (n - 1) / 2) * step;
      var y = Math.abs(t) * Math.abs(t) * 46 + (i === 0 ? -16 : 0);
      if (!node.classList.contains('is-dragging')) {
        node.style.setProperty('--x', x.toFixed(1) + 'px');
        node.style.setProperty('--y', y.toFixed(1) + 'px');
        node.style.setProperty('--r', angle.toFixed(2) + 'deg');
      }
      node.style.zIndex = i === 0 ? 50 : String(10 + i);
      node.classList.toggle('is-lowest', i === 0);
    });

    Object.keys(existing).forEach(function (value) {
      var node = existing[value];
      if (node.classList.contains('is-launching')) {
        setTimeout(function () { node.remove(); }, 340);
      } else {
        node.remove();
      }
    });
    if (S.launchingValue != null && cards.indexOf(S.launchingValue) === -1) S.launchingValue = null;
  }

  function bindCardGestures(node) {
    var start = null;
    node.addEventListener('contextmenu', function (ev) { ev.preventDefault(); });
    node.addEventListener('pointerdown', function (ev) {
      ev.preventDefault();
      Sound.unlock();
      Sound.tick();
      if (!node.classList.contains('is-lowest') || !S.view || S.view.phase !== 'PLAYING') return;
      start = { x: ev.clientX, y: ev.clientY, t: now(), id: ev.pointerId };
      try { node.setPointerCapture(ev.pointerId); } catch (e) { /* ignore */ }
      node.classList.add('is-dragging');
      send(Intent.tension(0.85));
    });
    node.addEventListener('pointermove', function (ev) {
      if (!start || ev.pointerId !== start.id) return;
      var dy = Math.min(0, ev.clientY - start.y);
      node.style.setProperty('--y', (dy - 16).toFixed(1) + 'px');
      if (dy < -64) playLowest(node);
    });
    function finish(ev, cancelled) {
      if (!start || (ev && ev.pointerId !== start.id)) return;
      var moved = ev ? Math.hypot(ev.clientX - start.x, ev.clientY - start.y) : 99;
      var quick = now() - start.t < 450;
      var tapped = !cancelled && moved < 12 && quick;
      start = null;
      node.classList.remove('is-dragging');
      if (tapped) {
        playLowest(node);
      } else if (!node.classList.contains('is-launching')) {
        send(Intent.tension(0));
        scheduleRender();
      }
    }
    node.addEventListener('pointerup', function (ev) { finish(ev, false); });
    node.addEventListener('pointercancel', function (ev) { finish(ev, true); });
  }

  function playLowest(node) {
    var v = S.view;
    if (!v || v.phase !== 'PLAYING' || now() < S.playLockUntil) return;
    var value = Number(node.dataset.value);
    if ((v.myHand || [])[0] !== value) return;
    if (!send(Intent.play())) return;
    S.playLockUntil = now() + 450;
    S.launchingValue = value;
    node.classList.remove('is-dragging');
    node.classList.add('is-launching');
    send(Intent.tension(0));
    buzz(18);
    // If the engine did not accept the play (phase changed in the meantime) bring the card back.
    setTimeout(function () {
      if (node.isConnected && S.view && (S.view.myHand || []).indexOf(value) !== -1) {
        node.classList.remove('is-launching');
        S.launchingValue = null;
        scheduleRender();
      }
    }, 1600);
  }

  // ------------------------------------------------------------------------------------------
  // Two players, one screen: seat panels
  // ------------------------------------------------------------------------------------------

  function seatView(id) { return id === 'p1' ? S.view : S.view2; }

  function buildSeat(id) {
    var node = $('seat-' + id);
    if (node.dataset.built) return node;
    node.dataset.built = '1';
    var head = el('div', 'seat-head');
    head.appendChild(el('span', 'seat-dot'));
    head.appendChild(el('span', 'seat-name'));
    head.appendChild(el('span', 'seat-count'));
    head.appendChild(el('span', 'seat-keys', id === 'p1' ? 'A hold · S play · D star · Q ask' : 'L hold · K play · J star · P ask'));
    node.appendChild(head);
    node.appendChild(el('div', 'seat-hand'));

    var actions = el('div', 'seat-actions');
    var pad = el('button', 'seat-pad');
    pad.type = 'button';
    pad.appendChild(el('span', 'seat-pad-label'));
    var play = el('button', 'btn btn-primary seat-play', 'PLAY LOWEST');
    play.type = 'button';
    var star = el('button', 'seat-star');
    star.type = 'button';
    star.setAttribute('aria-label', 'Propose a throwing star');
    actions.appendChild(pad);
    actions.appendChild(play);
    actions.appendChild(star);
    var ask = el('button', 'seat-ask');
    ask.type = 'button';
    ask.setAttribute('aria-label', 'Ask a question: who is next?');
    actions.appendChild(ask);
    node.appendChild(actions);

    var vote = el('div', 'seat-vote');
    var agree = el('button', 'btn btn-cyan', 'AGREE');
    var decline = el('button', 'btn btn-magenta', 'DECLINE');
    agree.type = decline.type = 'button';
    vote.appendChild(agree);
    vote.appendChild(decline);
    vote.appendChild(el('p', 'seat-vote-note'));
    node.appendChild(vote);

    pad.addEventListener('pointerdown', function (ev) {
      ev.preventDefault();
      Sound.unlock();
      try { pad.setPointerCapture(ev.pointerId); } catch (e) { /* ignore */ }
      seatHold(id);
    });
    ['pointerup', 'pointercancel', 'lostpointercapture'].forEach(function (type) {
      pad.addEventListener(type, function () { if (S.seatHold[id]) seatRelease(id); });
    });
    pad.addEventListener('contextmenu', function (ev) { ev.preventDefault(); });
    play.addEventListener('click', function () { seatPlay(id); });
    star.addEventListener('click', function () { seatStar(id, false); });
    ask.addEventListener('click', function () { seatAsk(id, false); });
    agree.addEventListener('click', function () { seatVote(id, true); });
    decline.addEventListener('click', function () { seatVote(id, false); });
    return node;
  }

  function seatHold(id) {
    if (S.seatHold[id] || !S.engine) return;
    S.seatHold[id] = true;
    var v = seatView(id);
    if (v && v.phase === 'CONCENTRATING') {
      send(Intent.touch(true, id));
      Sound.touch(true);
    }
    buzz(12);
    scheduleRender();
  }

  function seatRelease(id) {
    S.seatHold[id] = false;
    var v = seatView(id);
    if (v && v.phase === 'CONCENTRATING') {
      send(Intent.touch(false, id));
      Sound.touch(false);
    }
    scheduleRender();
  }

  function seatPlay(id) {
    var v = seatView(id);
    if (!v || v.phase !== 'PLAYING' || !(v.myHand || []).length) return;
    Sound.unlock();
    send(Intent.play(id));
    buzz(18);
  }

  /** Touch needs a second tap within 2.5s (like the HUD stars); keyboard proposes directly. */
  function seatStar(id, direct) {
    var v = seatView(id);
    if (!v) return;
    if (v.phase === 'SHURIKEN_VOTE') { seatVote(id, true); return; }
    if (v.phase !== 'PLAYING' || v.shurikens <= 0 || v.cardsRemainingInLevel <= 0) return;
    Sound.unlock();
    if (direct || now() < S.seatStarArmedUntil[id]) {
      S.seatStarArmedUntil[id] = 0;
      send(Intent.propose(id));
    } else {
      S.seatStarArmedUntil[id] = now() + 2500;
      Sound.tick();
      toast('Tap the star again to propose it');
      setTimeout(scheduleRender, 2550);
    }
    scheduleRender();
  }

  /** Same two-tap safety as the star on touch; a keyboard press asks directly. */
  function seatAsk(id, direct) {
    var v = seatView(id);
    if (!v || !v.questionsEnabled || v.phase !== 'PLAYING' || v.questions <= 0 || v.cardsRemainingInLevel <= 0) return;
    Sound.unlock();
    if (direct || now() < S.seatAskArmedUntil[id]) {
      S.seatAskArmedUntil[id] = 0;
      send(Intent.ask(id));
    } else {
      S.seatAskArmedUntil[id] = now() + 2500;
      Sound.tick();
      toast('Tap again to use a question card: the game pauses so you can talk');
      setTimeout(scheduleRender, 2550);
    }
    scheduleRender();
  }

  function seatVote(id, agree) {
    var v = seatView(id);
    if (!v || v.phase !== 'SHURIKEN_VOTE') return;
    Sound.unlock();
    send(Intent.vote(agree, id));
    buzz(12);
  }

  function renderSeats() {
    SEATS.forEach(renderSeat);
  }

  function renderSeat(id) {
    var v = seatView(id);
    var node = buildSeat(id);
    if (!v) return;
    var me = (v.players || []).filter(function (p) { return p.id === id; })[0];
    if (!me) return;
    var cards = v.myHand || [];
    var peeking = S.seatHold[id];
    var phase = v.phase;

    node.style.setProperty('--accent', hexColor(me.avatarColorHex));
    node.classList.toggle('is-holding', peeking);
    node.classList.toggle('is-synced', phase === 'CONCENTRATING' && me.isTouchingTable);
    node.querySelector('.seat-name').textContent = me.name;
    node.querySelector('.seat-count').textContent = cards.length === 1 ? '1 card' : cards.length + ' cards';

    var handNode = node.querySelector('.seat-hand');
    var key = (peeking ? 'up:' + cards.join(',') : 'down:' + cards.length) + ':' + phase;
    if (S.seatKeys[id] !== key) {
      S.seatKeys[id] = key;
      handNode.textContent = '';
      cards.forEach(function (value, i) {
        // Face-down cards never carry their value in the DOM.
        var card = peeking ? makeCard(value, false) : makeCard(0, true);
        if (peeking && i === 0) card.classList.add('is-lowest');
        handNode.appendChild(card);
      });
      if (!cards.length) {
        handNode.appendChild(el('span', 'seat-empty', phase === 'PLAYING' ? 'Hand empty — trust your teammate' : ''));
      }
    }
    handNode.classList.toggle('is-peeking', peeking);

    var label = node.querySelector('.seat-pad-label');
    if (phase === 'CONCENTRATING') label.textContent = me.isTouchingTable ? 'HOLDING' : 'HOLD TO SYNC';
    else label.textContent = peeking ? 'PEEKING' : 'HOLD TO PEEK';
    node.querySelector('.seat-pad').classList.toggle('is-sync', phase === 'CONCENTRATING');

    var play = node.querySelector('.seat-play');
    play.disabled = !(phase === 'PLAYING' && cards.length > 0);

    var star = node.querySelector('.seat-star');
    var canStar = phase === 'PLAYING' && v.shurikens > 0 && v.cardsRemainingInLevel > 0;
    star.disabled = !canStar;
    star.classList.toggle('is-armed', canStar && now() < S.seatStarArmedUntil[id]);
    star.textContent = '';
    star.appendChild(el('span', 'seat-star-art'));
    star.appendChild(el('span', 'seat-star-count', '×' + v.shurikens));

    var ask = node.querySelector('.seat-ask');
    var canAsk = v.questionsEnabled && phase === 'PLAYING' && v.questions > 0 && v.cardsRemainingInLevel > 0;
    ask.disabled = !canAsk;
    ask.classList.toggle('is-armed', canAsk && now() < S.seatAskArmedUntil[id]);
    ask.textContent = '';
    ask.appendChild(el('span', 'q-face seat-ask-art', '?'));
    ask.appendChild(el('span', 'seat-star-count', '×' + v.questions));

    var voting = phase === 'SHURIKEN_VOTE';
    node.classList.toggle('is-voting', voting);
    var voted = me.shurikenVote !== 'PENDING';
    node.querySelectorAll('.seat-vote .btn').forEach(function (b) { b.disabled = !voting || voted; });
    node.querySelector('.seat-vote-note').textContent = !voting ? '' : voted
      ? 'You agreed · waiting for your teammate'
      : (v.shurikenProposedByName || 'A mind') + ' proposes a throwing star';
  }

  /** Victory / defeat exit: local games go back to setup, a host to the room lobby, a guest leaves. */
  function lobbyButton() {
    if (S.net && S.net.role === 'guest') return button('LEAVE ROOM', 'btn-ghost', function () { leaveRoom(); });
    return button(S.net ? 'BACK TO LOBBY' : 'CHANGE SETUP', 'btn-ghost', function () { send(Intent.lobby()); });
  }

  // ------------------------------------------------------------------------------------------
  // Overlays
  // ------------------------------------------------------------------------------------------

  function renderOverlay(v, players) {
    var overlay = $('overlay');
    var card = $('overlay-card');
    var me = players.filter(function (p) { return p.id === S.playerId; })[0];
    var key = null;

    switch (v.phase) {
      case 'SHURIKEN_VOTE':
        // Two seats on one screen vote from their own panels instead of a shared modal.
        if (S.mode === 'duo') break;
        key = 'vote:' + (v.shurikenProposedByName || '') + ':' + JSON.stringify(players.map(function (p) { return [p.id, p.shurikenVote, p.name]; }));
        break;
      case 'QUESTION':
        key = 'question:' + v.level + ':' + v.questions + ':' + (v.questionAskedByName || '');
        break;
      case 'MISTAKE_REVEAL':
        key = 'mistake:' + JSON.stringify(v.lastMistake || {});
        break;
      case 'LEVEL_COMPLETE':
        key = 'level:' + v.level + ':' + v.pendingReward;
        break;
      case 'BLIND_REVEAL':
        key = 'blind:' + JSON.stringify(v.blindReveal || {}) + ':' + v.lives;
        break;
      case 'VICTORY':
        key = 'victory:' + v.isBlindMode + ':' + v.lives + ':' + v.shurikens;
        break;
      case 'DEFEAT':
        key = 'defeat:' + v.level + ':' + v.maxLevel;
        break;
    }

    var recapKey = levelRecapKey(v);
    if (recapKey && S.recapSeen !== recapKey) key = 'recap:' + recapKey;

    if (!key) {
      if (!overlay.hidden) overlay.hidden = true;
      S.overlayKey = '';
      return;
    }
    if (key === S.overlayKey) return;
    var samePhase = S.overlayKey.split(':')[0] === key.split(':')[0];
    S.overlayKey = key;
    card.textContent = '';
    if (!samePhase) {
      card.style.animation = 'none';
      void card.offsetWidth;
      card.style.animation = '';
    }
    overlay.hidden = false;
    var isRecap = key.indexOf('recap:') === 0;
    card.classList.toggle('recap-card', isRecap);
    if (isRecap) {
      buildRecap(card, v, recapKey);
      return;
    }

    switch (v.phase) {
      case 'SHURIKEN_VOTE': buildVote(card, v, players, me); break;
      case 'QUESTION': buildQuestion(card, v); break;
      case 'MISTAKE_REVEAL': buildMistake(card, v); break;
      case 'LEVEL_COMPLETE': buildLevel(card, v); break;
      case 'BLIND_REVEAL': buildBlind(card, v); break;
      case 'VICTORY': buildVictory(card, v); break;
      case 'DEFEAT': buildDefeat(card, v); break;
    }
  }

  function artImg(src, cls) {
    var img = el('img', 'ov-art' + (cls ? ' ' + cls : ''));
    img.src = src;
    img.alt = '';
    img.decoding = 'async';
    return img;
  }

  function button(label, cls, onClick) {
    var b = el('button', 'btn ' + cls, label);
    b.type = 'button';
    b.addEventListener('click', function () {
      Sound.unlock();
      Sound.tick();
      onClick(b);
    });
    return b;
  }

  function stat(label, value) {
    var s = el('span', 'ov-stat');
    s.appendChild(document.createTextNode(label + ' '));
    s.appendChild(el('b', null, value));
    return s;
  }

  function buildVote(card, v, players, me) {
    card.appendChild(el('p', 'ov-eyebrow', 'THROWING STAR'));
    card.appendChild(el('h2', 'ov-title', 'Discard together?'));
    card.appendChild(artImg('art/art_shuriken_card.jpg'));
    card.appendChild(el('p', 'ov-text', (v.shurikenProposedByName || 'A mind') +
      ' proposes a throwing star. If everyone agrees, each player discards their lowest card face-up.'));
    var list = el('ul', 'ov-votes');
    players.forEach(function (p) {
      var li = el('li', 'vote-' + p.shurikenVote);
      var dot = el('span', 'avatar');
      dot.style.setProperty('--accent', hexColor(p.avatarColorHex));
      li.appendChild(dot);
      li.appendChild(el('span', null, p.id === S.playerId ? p.name + ' (you)' : p.name));
      li.appendChild(el('span', 'vote-mark', p.shurikenVote === 'AGREED' ? 'AGREES' : p.shurikenVote === 'DECLINED' ? 'DECLINED' : 'DECIDING…'));
      list.appendChild(li);
    });
    card.appendChild(list);
    var voted = me && me.shurikenVote !== 'PENDING';
    var actions = el('div', 'ov-actions is-row');
    var agree = button('AGREE', 'btn-cyan', function () { send(Intent.vote(true)); buzz(12); });
    var decline = button('DECLINE', 'btn-magenta', function () { send(Intent.vote(false)); buzz(12); });
    agree.disabled = decline.disabled = !!voted;
    actions.appendChild(agree);
    actions.appendChild(decline);
    card.appendChild(actions);
    if (voted) card.appendChild(el('p', 'ov-note', 'Vote sent · waiting for the other minds'));
  }

  function buildMistake(card, v) {
    var m = v.lastMistake;
    card.appendChild(el('p', 'ov-eyebrow', 'MIND FRACTURE'));
    card.appendChild(el('h2', 'ov-title is-crimson', 'Out of order'));
    if (m) {
      card.appendChild(el('p', 'ov-text', m.playedByName + ' played ' + m.playedCard + ' — these lower cards were still in play:'));
      var row = el('div', 'ov-cards');
      (m.discardedLowerCards || []).forEach(function (c, i) {
        var item = el('div', 'ov-card-item');
        var cardNode = makeCard(c.value, false, 'is-mini is-error');
        cardNode.style.animationDelay = (i * 0.08) + 's';
        item.appendChild(cardNode);
        item.appendChild(el('span', null, c.ownerPlayerId === S.playerId && S.mode !== 'duo' ? 'you' : c.ownerName));
        row.appendChild(item);
      });
      card.appendChild(row);
    }
    var stats = el('div', 'ov-stats');
    stats.appendChild(stat('Lives left', m ? m.livesRemaining : v.lives));
    card.appendChild(stats);
    var actions = el('div', 'ov-actions');
    actions.appendChild(button('CONTINUE', 'btn-violet', function (b) { b.disabled = true; send(Intent.ack()); }));
    card.appendChild(actions);
  }

  function buildLevel(card, v) {
    card.appendChild(el('p', 'ov-eyebrow', 'MINDS ALIGNED'));
    card.appendChild(el('h2', 'ov-title is-gold', 'Level ' + v.level + ' complete'));
    if (v.pendingReward === 'LIFE') {
      card.appendChild(artImg('art/art_life_rabbit.jpg', 'is-life'));
      card.appendChild(el('p', 'ov-text', '+1 LIFE EARNED'));
    } else if (v.pendingReward === 'SHURIKEN') {
      card.appendChild(artImg('art/art_shuriken_card.jpg'));
      card.appendChild(el('p', 'ov-text', '+1 THROWING STAR EARNED'));
    } else if (v.pendingReward === 'QUESTION') {
      card.appendChild(questionArt());
      card.appendChild(el('p', 'ov-text', '+1 QUESTION CARD EARNED'));
    } else {
      card.appendChild(artImg('art/art_title_rabbit.jpg', 'is-round'));
      card.appendChild(el('p', 'ov-text', 'Next: everyone receives ' + (v.level + 1) + ' cards.'));
    }
    var stats = el('div', 'ov-stats');
    stats.appendChild(stat('Lives', v.lives));
    stats.appendChild(stat('Stars', v.shurikens));
    stats.appendChild(stat('Questions', v.questions));
    card.appendChild(stats);
    var actions = el('div', 'ov-actions');
    actions.appendChild(button('NEXT LEVEL →', 'btn-primary btn-glow', function (b) { b.disabled = true; send(Intent.ack()); }));
    card.appendChild(actions);
  }

  function buildBlind(card, v) {
    var r = v.blindReveal || { entries: [], revealedCount: 0, mistakesFound: 0, livesRemaining: v.lives };
    card.appendChild(el('p', 'ov-eyebrow', 'BLIND MODE'));
    card.appendChild(el('h2', 'ov-title', 'The reveal'));
    var row = el('div', 'ov-cards');
    (r.entries || []).forEach(function (entry, i) {
      var shown = i < r.revealedCount;
      var item = el('div', 'ov-card-item');
      item.appendChild(makeCard(entry.value, !shown, 'is-mini' + (shown && entry.isOutOfOrder ? ' is-error' : '')));
      item.appendChild(el('span', null, shown ? entry.playedByName : '…'));
      row.appendChild(item);
    });
    card.appendChild(row);
    var stats = el('div', 'ov-stats');
    stats.appendChild(stat('Mistakes', r.mistakesFound));
    stats.appendChild(stat('Lives', r.livesRemaining));
    card.appendChild(stats);
    var done = (r.entries || []).length > 0 && r.revealedCount >= r.entries.length;
    if (done) {
      var actions = el('div', 'ov-actions');
      actions.appendChild(button('CONTINUE', 'btn-violet', function (b) { b.disabled = true; send(Intent.ack()); }));
      card.appendChild(actions);
    } else {
      card.appendChild(el('p', 'ov-note', 'Revealing cards in the order they were played…'));
    }
  }

  function buildVictory(card, v) {
    card.appendChild(artImg('art/art_title_rabbit.jpg', 'is-round'));
    card.appendChild(el('p', 'ov-eyebrow', 'MIND SYNCHRONIZED'));
    card.appendChild(el('h2', 'ov-title is-gold', v.isBlindMode ? 'Blind Mode conquered' : 'All levels cleared!'));
    var stats = el('div', 'ov-stats');
    stats.appendChild(stat('Lives', v.lives));
    stats.appendChild(stat('Stars', v.shurikens));
    stats.appendChild(stat('Questions', v.questions));
    card.appendChild(stats);
    var actions = el('div', 'ov-actions');
    if (!v.isBlindMode) actions.appendChild(button('ENTER BLIND MODE', 'btn-magenta', function () { send(Intent.blind()); }));
    actions.appendChild(button('PLAY AGAIN', 'btn-primary', function () { send(Intent.restart()); }));
    actions.appendChild(lobbyButton());
    card.appendChild(actions);
  }

  function buildDefeat(card, v) {
    card.appendChild(el('p', 'ov-eyebrow', 'CONNECTION SEVERED'));
    card.appendChild(el('h2', 'ov-title is-crimson', 'Signal lost'));
    card.appendChild(el('p', 'ov-text', 'The minds reached level ' + v.level + ' of ' + v.maxLevel + '.'));
    var actions = el('div', 'ov-actions');
    actions.appendChild(button('RETRY FROM LEVEL 1', 'btn-primary', function () { send(Intent.restart()); }));
    actions.appendChild(lobbyButton());
    card.appendChild(actions);
  }

  // ------------------------------------------------------------------------------------------
  // Rendering core
  // ------------------------------------------------------------------------------------------

  /** Keyed list reconciliation: keeps DOM nodes (and their animations / pointer captures) alive. */
  function reconcile(container, items, keyOf, create, update) {
    var existing = {};
    Array.prototype.forEach.call(container.children, function (child) {
      if (child.dataset && child.dataset.key != null) existing[child.dataset.key] = child;
    });
    var prevNode = null;
    items.forEach(function (item, index) {
      var key = String(keyOf(item));
      var node = existing[key];
      delete existing[key];
      if (!node) {
        node = create(item);
        node.dataset.key = key;
      }
      update(node, item, index);
      var expected = prevNode ? prevNode.nextSibling : container.firstChild;
      if (node !== expected) container.insertBefore(node, expected);
      prevNode = node;
    });
    Object.keys(existing).forEach(function (k) { existing[k].remove(); });
  }

  function setView(name) {
    if (body.dataset.view !== name) {
      body.dataset.view = name;
      if (name !== 'table') {
        $('overlay').hidden = true;
        S.overlayKey = '';
        S.pileKey = '';
      }
    }
  }

  function scheduleRender() {
    if (S.renderQueued) return;
    S.renderQueued = true;
    requestAnimationFrame(function () {
      S.renderQueued = false;
      render();
    });
  }

  function render() {
    var v = S.view;
    body.dataset.muted = S.muted ? '1' : '0';
    document.querySelectorAll('.mute-btn use').forEach(function (u) { u.setAttribute('href', S.muted ? '#i-muted' : '#i-sound'); });
    body.dataset.mode = S.mode;
    body.dataset.role = S.net ? S.net.role : '';
    if (S.net && (!v || v.phase === 'LOBBY')) {
      body.dataset.phase = 'LOBBY';
      setView('lobby');
      renderLobby(v);
      return;
    }
    if (!v || v.phase === 'LOBBY') {
      if (v) endGame();
      body.dataset.phase = 'LOBBY';
      setView('join');
      renderSetup();
      return;
    }
    body.dataset.phase = v.phase;
    setView('table');
    renderTable(v);
    S.prevView = v;
  }

  // ------------------------------------------------------------------------------------------
  // Modals, keyboard & global wiring
  // ------------------------------------------------------------------------------------------

  function openModal(id) {
    $(id).hidden = false;
    S.paused = true; // only local games pause; an online room keeps running for everyone
    if (S.touching) releaseOrb();
    SEATS.forEach(function (seat) { if (S.seatHold[seat]) seatRelease(seat); });
    var primary = $(id).querySelector('.btn-primary, .btn-ghost');
    if (primary) primary.focus({ preventScroll: true });
  }

  function closeModals() {
    document.querySelectorAll('.modal').forEach(function (m) { m.hidden = true; });
    S.paused = false;
  }

  function modalOpen() {
    return Array.prototype.some.call(document.querySelectorAll('.modal'), function (m) { return !m.hidden; });
  }

  document.querySelectorAll('[data-open-rules]').forEach(function (b) {
    b.addEventListener('click', function () { Sound.unlock(); Sound.tick(); openModal('rules-modal'); });
  });
  document.querySelectorAll('[data-close-modal]').forEach(function (b) {
    b.addEventListener('click', function () { Sound.tick(); closeModals(); });
  });
  document.querySelectorAll('.modal').forEach(function (m) {
    m.addEventListener('click', function (ev) { if (ev.target === m) closeModals(); });
  });
  function confirmAction(opts) {
    $('confirm-eyebrow').textContent = opts.eyebrow;
    $('confirm-title').textContent = opts.title;
    $('confirm-text').textContent = opts.text;
    $('confirm-leave').textContent = opts.action;
    S.confirmAction = opts.onConfirm;
    openModal('confirm-modal');
  }

  /** Exit button: end a local game, close a hosted room, or leave someone else's room. */
  function requestLeave() {
    Sound.unlock();
    Sound.tick();
    var net = S.net;
    var v = S.view;
    if (net && net.role === 'host') {
      var guests = net.room ? net.room.guestCount() : 0;
      if (!guests) { closeRoom(); return; }
      confirmAction({
        eyebrow: 'CLOSE THE ROOM',
        title: 'End the room for everyone?',
        text: guests === 1 ? 'Your guest will be disconnected.' : 'All ' + guests + ' guests will be disconnected.',
        action: 'CLOSE ROOM',
        onConfirm: closeRoom
      });
      return;
    }
    if (net) {
      if (!v || v.phase === 'LOBBY' || v.phase === 'VICTORY' || v.phase === 'DEFEAT') { leaveRoom(); return; }
      confirmAction({
        eyebrow: 'LEAVE THE ROOM',
        title: 'Leave this game?',
        text: 'Your teammates will be stuck without your cards.',
        action: 'LEAVE',
        onConfirm: leaveRoom
      });
      return;
    }
    if (!v || v.phase === 'VICTORY' || v.phase === 'DEFEAT') { endGame(); return; }
    confirmAction({
      eyebrow: 'LEAVE THE TABLE',
      title: 'End this game?',
      text: 'Your progress on this run will be lost.',
      action: 'LEAVE',
      onConfirm: endGame
    });
  }

  $('exit-btn').addEventListener('click', requestLeave);
  document.querySelectorAll('[data-leave]').forEach(function (b) { b.addEventListener('click', requestLeave); });
  $('confirm-leave').addEventListener('click', function () {
    var action = S.confirmAction;
    S.confirmAction = null;
    closeModals();
    if (action) action();
  });

  var DUO_KEYS = {
    a: ['p1', 'hold'], s: ['p1', 'play'], d: ['p1', 'star'], f: ['p1', 'decline'], q: ['p1', 'ask'],
    l: ['p2', 'hold'], k: ['p2', 'play'], j: ['p2', 'star'], h: ['p2', 'decline'], p: ['p2', 'ask']
  };

  function typingTarget(ev) {
    var t = ev.target;
    return t && (t.tagName === 'INPUT' || t.tagName === 'TEXTAREA' || t.isContentEditable);
  }

  document.addEventListener('keydown', function (ev) {
    if (ev.key === 'Escape' && modalOpen()) { closeModals(); return; }
    if (ev.ctrlKey || ev.metaKey || ev.altKey || typingTarget(ev) || modalOpen()) return;
    var v = S.view;
    if (!v || body.dataset.view !== 'table') return;
    Sound.unlock();

    if (ev.key === 'Enter' && !$('overlay').hidden) {
      var action = $('overlay-card').querySelector('.ov-actions .btn:not(:disabled)');
      if (action) { ev.preventDefault(); action.click(); }
      return;
    }

    if (S.mode === 'duo') {
      var binding = DUO_KEYS[ev.key.toLowerCase()];
      if (!binding) return;
      ev.preventDefault();
      if (ev.repeat) return;
      var seat = binding[0];
      if (binding[1] === 'hold') seatHold(seat);
      else if (binding[1] === 'play') seatPlay(seat);
      else if (binding[1] === 'star') seatStar(seat, true);
      else if (binding[1] === 'ask') seatAsk(seat, true);
      else seatVote(seat, false);
      return;
    }

    if ((ev.key === 'q' || ev.key === 'Q') && !ev.repeat) {
      if (v.questionsEnabled && v.phase === 'PLAYING' && v.questions > 0 && v.cardsRemainingInLevel > 0) send(Intent.ask());
      return;
    }

    if (ev.key === ' ') {
      ev.preventDefault();
      if (ev.repeat) return;
      if (v.phase === 'CONCENTRATING' && !S.touching) {
        S.touching = true;
        orb.classList.add('is-held');
        send(Intent.touch(true));
        Sound.touch(true);
        scheduleRender();
      } else if (v.phase === 'PLAYING') {
        var lowest = hand.querySelector('.card.is-lowest');
        if (lowest) playLowest(lowest);
      }
    }
  });

  document.addEventListener('keyup', function (ev) {
    if (S.mode === 'duo') {
      var binding = DUO_KEYS[ev.key.toLowerCase()];
      if (binding && binding[1] === 'hold' && S.seatHold[binding[0]]) seatRelease(binding[0]);
      return;
    }
    if (ev.key === ' ' && S.touching) releaseOrb();
  });

  window.addEventListener('blur', function () {
    if (S.touching) releaseOrb();
    SEATS.forEach(function (id) { if (S.seatHold[id]) seatRelease(id); });
  });

  document.querySelectorAll('.mute-btn').forEach(function (btn) {
    btn.addEventListener('click', function () {
      S.muted = !S.muted;
      saveStore({ muted: S.muted });
      if (!S.muted) { Sound.unlock(); Sound.tick(); }
      toast(S.muted ? 'Sound & vibration off' : 'Sound & vibration on');
      scheduleRender();
    });
  });

  // Block pinch-zoom / double-tap zoom / long-press menus during play.
  document.addEventListener('gesturestart', function (ev) { ev.preventDefault(); }, { passive: false });
  document.addEventListener('dblclick', function (ev) { ev.preventDefault(); }, { passive: false });
  document.addEventListener('touchmove', function (ev) {
    if (ev.touches && ev.touches.length > 1) ev.preventDefault();
  }, { passive: false });
  document.addEventListener('pointerdown', function () { Sound.unlock(); }, { once: true });

  window.addEventListener('resize', scheduleRender);

  // `?debug` exposes live state for inspection from the console.
  if (/[?&]debug\b/.test(location.search)) window.__mind = S;

  render();

  // Reloading the page mid-game: take the same seat back automatically.
  (function rejoin() {
    var seat = loadSeat();
    var name = (store.name || '').trim();
    if (S.invite && seat && seat.room === S.invite && name) joinRoom(S.invite, name);
  })();
})();
