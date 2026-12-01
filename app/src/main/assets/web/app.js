/* The Mind — Mobile Web Companion (vanilla, zero dependencies).
 *
 * Protocol (kotlinx.serialization, classDiscriminator = "type"):
 *   server -> browser: welcome | server_state{view} | server_event{event} | error_notice | heartbeat
 *   browser -> server: client_intent{intent:{type:"play_lowest_card", playerId}} ...
 * The host only ever sends this browser its own hand; every action is re-validated host-side.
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

  var STORE_KEY = 'themind.companion.v1';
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
      // With two or more humans at the table, every other level earns a Question card.
      return S.view && S.view.questionsEnabled ? 'QUESTION' : 'NONE';
    }
  };

  // ------------------------------------------------------------------------------------------
  // State
  // ------------------------------------------------------------------------------------------

  var store = loadStore();
  var params = new URLSearchParams(location.search);

  var S = {
    ws: null,
    welcomed: false,
    playerId: null,
    roomCode: '',
    hostName: '',
    name: '',
    code: '',
    view: null,
    prevView: null,
    muted: store.muted === true,
    manualClose: false,
    reconnectAttempts: 0,
    reconnectTimer: 0,
    lastMessageAt: 0,
    pendingError: null,
    renderQueued: false,
    touching: false,
    playLockUntil: 0,
    launchingValue: null,
    pileKey: '',
    overlayKey: '',
    starArmedUntil: 0,
    questionArmedUntil: 0,
    lastHeartbeatAt: 0,
    toastKeys: {}
  };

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
  // Networking
  // ------------------------------------------------------------------------------------------

  var Intent = {
    touch: function (on) { return { type: 'set_table_touch', playerId: S.playerId, isTouching: !!on }; },
    tension: function (t) { return { type: 'set_focus_tension', playerId: S.playerId, tension: t }; },
    play: function () { return { type: 'play_lowest_card', playerId: S.playerId }; },
    propose: function () { return { type: 'propose_shuriken', playerId: S.playerId }; },
    ask: function () { return { type: 'ask_question', playerId: S.playerId }; },
    vote: function (agree) { return { type: 'vote_shuriken', playerId: S.playerId, agree: !!agree }; },
    ack: function () { return { type: 'acknowledge_overlay', playerId: S.playerId }; },
    rename: function (name) { return { type: 'update_player_name', playerId: S.playerId, name: name }; },
    blind: function () { return { type: 'continue_blind_mode', requesterId: S.playerId }; },
    restart: function () { return { type: 'restart_game', requesterId: S.playerId }; },
    lobby: function () { return { type: 'return_to_lobby', requesterId: S.playerId }; }
  };

  function send(intent) {
    if (!S.ws || S.ws.readyState !== 1 || !S.playerId) {
      toast('Not connected to the host', true);
      return false;
    }
    try {
      S.ws.send(JSON.stringify({ type: 'client_intent', intent: intent }));
      return true;
    } catch (e) {
      return false;
    }
  }

  function connect(isRetry) {
    clearTimeout(S.reconnectTimer);
    if (S.ws) {
      S.ws.onclose = null;
      try { S.ws.close(); } catch (e) { /* ignore */ }
    }
    S.manualClose = false;
    S.pendingError = null;
    var query = new URLSearchParams();
    query.set('name', S.name || 'Guest');
    if (S.code) query.set('code', S.code);
    if (S.playerId) query.set('playerId', S.playerId);
    var proto = location.protocol === 'https:' ? 'wss://' : 'ws://';
    var ws;
    try {
      ws = new WebSocket(proto + location.host + '/ws?' + query.toString());
    } catch (e) {
      onDisconnected('Could not open a connection to the host');
      return;
    }
    S.ws = ws;
    if (!isRetry) setJoinBusy(true, 'Connecting to the table');

    ws.onopen = function () {
      S.lastMessageAt = now();
    };
    ws.onmessage = function (msg) {
      S.lastMessageAt = now();
      var data;
      try { data = JSON.parse(msg.data); } catch (e) { return; }
      handleEnvelope(data);
    };
    ws.onclose = function () {
      if (S.ws !== ws) return;
      S.ws = null;
      if (S.manualClose) return;
      onDisconnected(S.pendingError);
    };
    ws.onerror = function () { /* onclose follows */ };
  }

  function handleEnvelope(msg) {
    switch (msg && msg.type) {
      case 'welcome':
        S.welcomed = true;
        S.playerId = msg.assignedPlayerId;
        S.roomCode = msg.roomCode || S.code;
        S.hostName = msg.hostName || S.hostName;
        S.reconnectAttempts = 0;
        saveStore({ playerId: S.playerId, roomCode: S.roomCode, name: S.name, host: location.host });
        setJoinBusy(false);
        hideBanner();
        if (S.touching) send(Intent.touch(true));
        break;
      case 'server_state':
        if (msg.view) {
          S.view = msg.view;
          scheduleRender();
        }
        break;
      case 'server_event':
        if (msg.event) onGameEvent(msg.event);
        break;
      case 'error_notice':
        if (!S.welcomed) {
          S.pendingError = msg.message || 'The host refused the connection';
        } else {
          toast(msg.message || 'Action refused', true);
        }
        break;
      case 'heartbeat':
      default:
        break;
    }
  }

  function onDisconnected(error) {
    var wasSeated = S.welcomed;
    S.welcomed = false;
    if (error) {
      // The host refused us (wrong code, full room…): back to the join form.
      if (/full|progress/i.test(error)) {
        S.playerId = null;
        saveStore({ playerId: null });
      }
      S.view = null;
      setJoinBusy(false);
      setJoinStatus(error, true);
      hideBanner();
      scheduleRender();
      return;
    }
    if (!wasSeated && S.reconnectAttempts === 0) {
      setJoinBusy(false);
      setJoinStatus('Could not reach the host. Same Wi-Fi?', true);
      scheduleRender();
      return;
    }
    scheduleReconnect();
  }

  function scheduleReconnect() {
    var delays = [600, 1200, 2000, 3000, 5000, 8000, 8000, 8000];
    if (S.reconnectAttempts >= delays.length) {
      showBanner('Disconnected from the host', true);
      return;
    }
    var delay = delays[S.reconnectAttempts++];
    showBanner('Connection lost — reconnecting…', false);
    S.reconnectTimer = setTimeout(function () { connect(true); }, delay);
  }

  function reconnectNow() {
    S.reconnectAttempts = 0;
    showBanner('Reconnecting…', false);
    connect(true);
  }

  // Watchdog: the host heartbeats every 5 s; silence means a dead socket (e.g. phone slept).
  setInterval(function () {
    if (S.ws && S.welcomed && now() - S.lastMessageAt > 15000) {
      try { S.ws.close(); } catch (e) { /* ignore */ }
    }
  }, 4000);

  document.addEventListener('visibilitychange', function () {
    if (document.hidden) {
      if (S.touching) releaseOrb();
      return;
    }
    Sound.unlock();
    if (S.playerId && !S.ws && !S.pendingError && loadStore().playerId === S.playerId) reconnectNow();
  });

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
        fx('reward', 1100);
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

  function showBanner(text, offerRetry) {
    $('conn-text').textContent = text;
    $('conn-retry').hidden = !offerRetry;
    $('conn-banner').hidden = false;
  }

  function hideBanner() { $('conn-banner').hidden = true; }

  // ------------------------------------------------------------------------------------------
  // Join view
  // ------------------------------------------------------------------------------------------

  var joinForm = $('join-form');
  var joinName = $('join-name');
  var joinCode = $('join-code');

  function setJoinBusy(busy, label) {
    var btn = $('join-btn');
    btn.disabled = !!busy;
    btn.classList.toggle('is-busy', !!busy);
    btn.querySelector('.btn-label').textContent = busy ? (label || 'Connecting') : 'JOIN THE MIND';
    if (busy) setJoinStatus('', false);
  }

  function setJoinStatus(text, isError) {
    var node = $('join-status');
    node.textContent = text || '';
    node.classList.toggle('is-error', !!isError);
  }

  joinName.value = store.name || '';
  joinCode.value = (params.get('code') || store.roomCode || '').toUpperCase();

  joinForm.addEventListener('submit', function (ev) {
    ev.preventDefault();
    Sound.unlock();
    var name = joinName.value.replace(/\s+/g, ' ').trim().slice(0, 20);
    if (!name) {
      setJoinStatus('Choose a name so your teammates know you', true);
      joinName.focus();
      return;
    }
    S.name = name;
    S.code = joinCode.value.trim().toUpperCase();
    var saved = loadStore();
    // Only offer the stored seat back to the same table + room.
    S.playerId = saved.host === location.host && saved.roomCode === S.code ? saved.playerId || null : null;
    saveStore({ name: name });
    S.reconnectAttempts = 0;
    if (document.activeElement) document.activeElement.blur();
    connect(false);
  });

  joinCode.addEventListener('input', function () {
    var pos = joinCode.selectionStart;
    joinCode.value = joinCode.value.toUpperCase().replace(/[^A-Z0-9]/g, '');
    try { joinCode.setSelectionRange(pos, pos); } catch (e) { /* ignore */ }
  });

  function probeHost() {
    var line = $('host-line');
    var text = $('host-line-text');
    fetch('/health', { cache: 'no-store' })
      .then(function (r) { return r.json(); })
      .then(function (h) {
        S.hostName = h.hostName || '';
        if (!joinCode.value && h.roomCode) joinCode.value = String(h.roomCode).toUpperCase();
        var inLobby = !h.phase || h.phase === 'LOBBY';
        var seats = typeof h.players === 'number' ? h.players + ' / ' + (h.maxPlayers || 4) + ' minds' : '';
        text.textContent = (S.hostName ? S.hostName + "'s table" : 'Host table') +
          (inLobby ? ' · ' + seats : ' · game in progress');
        line.classList.remove('is-error');
      })
      .catch(function () {
        text.textContent = 'Host not reachable — check your Wi-Fi';
        line.classList.add('is-error');
      });
  }

  // ------------------------------------------------------------------------------------------
  // Lobby view
  // ------------------------------------------------------------------------------------------

  $('rename-form').addEventListener('submit', function (ev) {
    ev.preventDefault();
    var input = $('rename-input');
    var name = input.value.replace(/\s+/g, ' ').trim().slice(0, 20);
    if (!name) return;
    if (send(Intent.rename(name))) {
      S.name = name;
      saveStore({ name: name });
      input.value = '';
      input.blur();
      toast('Name updated');
    }
  });

  function renderLobby(v) {
    $('lobby-room').textContent = v.roomCode || S.roomCode || '----';
    var players = v.players || [];
    $('lobby-count').textContent = players.length + ' / 4';
    reconcile($('lobby-roster'), players, function (p) { return p.id; }, function () {
      var li = el('li');
      li.appendChild(el('span', 'avatar'));
      li.appendChild(el('span', 'name'));
      li.appendChild(el('span', 'tags'));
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
      if (p.isAi) wanted.push([(p.aiPersonality ? p.aiPersonality : 'AI') + ' MIND', 'tag tag-ai']);
      if (!p.isConnected && !p.isAi) wanted.push(['OFFLINE', 'tag tag-off']);
      var sig = JSON.stringify(wanted);
      if (tags.dataset.sig !== sig) {
        tags.dataset.sig = sig;
        tags.textContent = '';
        wanted.forEach(function (t) { tags.appendChild(el('span', t[1], t[0])); });
      }
    });
    var n = players.length;
    $('lobby-rules').textContent = n < 2
      ? 'Waiting for at least 2 minds to begin'
      : n + ' Minds · Levels 1–' + Rules.maxLevelFor(n) + ' · ' + Rules.livesFor(n) + ' Lives · 1 Throwing Star' +
        (players.filter(function (p) { return !p.isAi; }).length >= 2 ? ' · 1 Question' : '');
    $('lobby-blind').hidden = !v.isBlindMode;
    var me = players.filter(function (p) { return p.id === S.playerId; })[0];
    if (me) $('rename-input').placeholder = 'Rename “' + me.name + '”';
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
      if (reward === 'QUESTION') {
        rewardTag.appendChild(el('span', 'q-face q-mini', '?'));
      } else {
        var img = el('img');
        img.alt = '';
        img.src = reward === 'LIFE' ? '/art/art_life_rabbit.jpg' : '/art/art_shuriken_card.jpg';
        rewardTag.appendChild(img);
      }
      rewardTag.appendChild(document.createTextNode('+1'));
    }
    $('lvl-blind').hidden = !v.isBlindMode;
    renderTokens($('lives'), 'life', v.lives, false);
    var canPropose = v.phase === 'PLAYING' && v.shurikens > 0 && v.cardsRemainingInLevel > 0;
    renderTokens($('stars'), 'star', v.shurikens, canPropose);
    var canAsk = v.questionsEnabled && v.phase === 'PLAYING' && v.questions > 0 && v.cardsRemainingInLevel > 0;
    renderTokens($('questions'), 'question', v.questions, canAsk);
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

    renderTeammates(v, players);
    renderAltar(v, players, prev);
    renderHand(v);
    renderOverlay(v, players);
  }

  function renderTokens(container, kind, count, usable) {
    count = Math.max(0, count | 0);
    var tokens = container.querySelectorAll('.token');
    for (var i = tokens.length; i < count; i++) {
      var t = el('button', 'token ' + kind);
      t.type = 'button';
      t.setAttribute('aria-label', kind === 'life' ? 'Life' : kind === 'star' ? 'Throwing star' : 'Question card');
      if (kind === 'star') t.addEventListener('click', onStarTap);
      else if (kind === 'question') t.addEventListener('click', onQuestionTap);
      else t.tabIndex = -1;
      container.appendChild(t);
    }
    for (var j = tokens.length - 1; j >= count; j--) tokens[j].remove();
    var empty = container.querySelector('.token-empty');
    if (count === 0 && !empty) {
      container.appendChild(el('span', 'token-empty', kind === 'life' ? 'no lives' : kind === 'star' ? 'no stars' : 'no questions'));
    }
    if (count > 0 && empty) empty.remove();
    if (kind !== 'life') {
      container.querySelectorAll('.token').forEach(function (t) {
        t.classList.toggle('is-usable', usable);
        if (!usable) t.classList.remove('is-armed');
      });
    }
  }

  /** A Question card pauses the whole table, so it takes a second tap to confirm. */
  function onQuestionTap(ev) {
    var v = S.view;
    if (!v || v.phase !== 'PLAYING' || !v.questionsEnabled || v.questions <= 0) return;
    var t = ev.currentTarget;
    if (now() < S.questionArmedUntil) {
      S.questionArmedUntil = 0;
      t.classList.remove('is-armed');
      send(Intent.ask());
      return;
    }
    S.questionArmedUntil = now() + 2500;
    t.classList.add('is-armed');
    Sound.tick();
    buzz(10);
    toast('Tap the question card again to pause the game and talk');
    setTimeout(function () { t.classList.remove('is-armed'); }, 2500);
  }

  function onStarTap(ev) {
    var v = S.view;
    if (!v || v.phase !== 'PLAYING' || v.shurikens <= 0) return;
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
      var mini = el('div', 'mate-mini');
      mini.appendChild(el('span', 'mate-count'));
      var text = el('div', 'mate-text');
      text.appendChild(el('span', 'mate-name'));
      text.appendChild(el('span', 'mate-state'));
      chip.appendChild(mini);
      chip.appendChild(text);
      return chip;
    }, function (chip, p) {
      chip.style.setProperty('--accent', hexColor(p.avatarColorHex));
      chip.style.setProperty('--t', clamp(p.focusTension || 0, 0, 1).toFixed(2));
      chip.querySelector('.mate-count').textContent = p.cardCount;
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
      else state = p.cardCount === 1 ? '1 CARD' : p.cardCount + ' CARDS';
      chip.querySelector('.mate-state').textContent = state;
    });
  }

  function renderAltar(v, players, prev) {
    var caption = $('altar-caption');
    if (v.phase === 'CONCENTRATING') {
      if (prev && prev.phase !== 'CONCENTRATING') S.touching = false;
      var progress = clamp(v.concentrationProgress || 0, 0, 1);
      $('ring-progress').style.strokeDashoffset = String(100 - progress * 100);
      orb.classList.toggle('is-held', S.touching);
      $('orb-label').textContent = progress >= 0.999 ? 'SYNCED' : S.touching ? 'HOLDING' : 'HOLD';
      renderOrbDots(players);
      var waiting = players.filter(function (p) { return !p.isTouchingTable && p.isConnected; }).length;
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
      var angle = (-90 + (360 / Math.max(players.length, 1)) * index) * Math.PI / 180;
      var r = container.clientWidth / 2 + 4;
      dot.style.transform = 'translate(' + (Math.cos(angle) * r).toFixed(1) + 'px,' + (Math.sin(angle) * r).toFixed(1) + 'px)';
      dot.style.setProperty('--accent', hexColor(p.avatarColorHex));
      dot.classList.toggle('is-on', !!p.isTouchingTable);
      dot.firstChild.textContent = p.id === S.playerId ? 'You' : p.name;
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
    if (!S.view || S.view.phase !== 'CONCENTRATING') return;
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
    // If the host did not accept the play (phase changed, network hiccup) bring the card back.
    setTimeout(function () {
      if (node.isConnected && S.view && (S.view.myHand || []).indexOf(value) !== -1) {
        node.classList.remove('is-launching');
        S.launchingValue = null;
        scheduleRender();
      }
    }, 1600);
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
    card.appendChild(artImg('/art/art_shuriken_card.jpg'));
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

  function questionArt() {
    var art = el('div', 'ov-art q-face q-art');
    art.appendChild(el('span', null, '?'));
    return art;
  }

  /** Question time: the host paused play so everyone can ask each other anything out loud. */
  function buildQuestion(card, v) {
    card.appendChild(el('p', 'ov-eyebrow', 'QUESTION CARD'));
    card.appendChild(el('h2', 'ov-title is-gold', (v.questionAskedByName || 'A mind') + ' has a question'));
    card.appendChild(questionArt());
    card.appendChild(el('p', 'ov-text', 'The game is paused. Ask each other anything out loud, then resume.'));
    var actions = el('div', 'ov-actions');
    actions.appendChild(button('RESUME PLAY', 'btn-primary btn-glow', function (b) { b.disabled = true; send(Intent.ack()); }));
    card.appendChild(actions);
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
        item.appendChild(el('span', null, c.ownerPlayerId === S.playerId ? 'you' : c.ownerName));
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
      card.appendChild(artImg('/art/art_life_rabbit.jpg', 'is-life'));
      card.appendChild(el('p', 'ov-text', '+1 LIFE EARNED'));
    } else if (v.pendingReward === 'QUESTION') {
      card.appendChild(questionArt());
      card.appendChild(el('p', 'ov-text', '+1 QUESTION CARD EARNED'));
    } else if (v.pendingReward === 'SHURIKEN') {
      card.appendChild(artImg('/art/art_shuriken_card.jpg'));
      card.appendChild(el('p', 'ov-text', '+1 THROWING STAR EARNED'));
    } else {
      card.appendChild(artImg('/art/art_title_rabbit.jpg', 'is-round'));
      card.appendChild(el('p', 'ov-text', 'Next: everyone receives ' + (v.level + 1) + ' cards.'));
    }
    var stats = el('div', 'ov-stats');
    stats.appendChild(stat('Lives', v.lives));
    stats.appendChild(stat('Stars', v.shurikens));
    if (v.questionsEnabled) stats.appendChild(stat('Questions', v.questions));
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
    card.appendChild(artImg('/art/art_title_rabbit.jpg', 'is-round'));
    card.appendChild(el('p', 'ov-eyebrow', 'MIND SYNCHRONIZED'));
    card.appendChild(el('h2', 'ov-title is-gold', v.isBlindMode ? 'Blind Mode conquered' : 'All levels cleared!'));
    var stats = el('div', 'ov-stats');
    stats.appendChild(stat('Lives', v.lives));
    stats.appendChild(stat('Stars', v.shurikens));
    if (v.questionsEnabled) stats.appendChild(stat('Questions', v.questions));
    card.appendChild(stats);
    var actions = el('div', 'ov-actions');
    if (!v.isBlindMode) actions.appendChild(button('ENTER BLIND MODE', 'btn-magenta', function () { send(Intent.blind()); }));
    actions.appendChild(button('PLAY AGAIN', 'btn-primary', function () { send(Intent.restart()); }));
    actions.appendChild(button('RETURN TO LOBBY', 'btn-ghost', function () { send(Intent.lobby()); }));
    card.appendChild(actions);
  }

  function buildDefeat(card, v) {
    card.appendChild(el('p', 'ov-eyebrow', 'CONNECTION SEVERED'));
    card.appendChild(el('h2', 'ov-title is-crimson', 'Signal lost'));
    card.appendChild(el('p', 'ov-text', 'The minds reached level ' + v.level + ' of ' + v.maxLevel + '.'));
    var actions = el('div', 'ov-actions');
    actions.appendChild(button('RETRY FROM LEVEL 1', 'btn-primary', function () { send(Intent.restart()); }));
    actions.appendChild(button('RETURN TO LOBBY', 'btn-ghost', function () { send(Intent.lobby()); }));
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
    if (!v) {
      setView('join');
      if (!S.welcomed) probeHostThrottled();
      return;
    }
    body.dataset.phase = v.phase;
    if (v.phase === 'LOBBY') {
      setView('lobby');
      renderLobby(v);
    } else {
      setView('table');
      renderTable(v);
    }
    S.prevView = v;
  }

  var lastProbe = 0;
  function probeHostThrottled() {
    if (now() - lastProbe < 4000) return;
    lastProbe = now();
    probeHost();
  }

  // ------------------------------------------------------------------------------------------
  // Global wiring
  // ------------------------------------------------------------------------------------------

  document.querySelectorAll('.mute-btn').forEach(function (btn) {
    btn.addEventListener('click', function () {
      S.muted = !S.muted;
      saveStore({ muted: S.muted });
      if (!S.muted) { Sound.unlock(); Sound.tick(); }
      toast(S.muted ? 'Sound & vibration off' : 'Sound & vibration on');
      scheduleRender();
    });
  });

  $('conn-retry').addEventListener('click', function () {
    Sound.unlock();
    reconnectNow();
  });

  // Block pinch-zoom / double-tap zoom / long-press menus during play.
  document.addEventListener('gesturestart', function (ev) { ev.preventDefault(); }, { passive: false });
  document.addEventListener('dblclick', function (ev) { ev.preventDefault(); }, { passive: false });
  document.addEventListener('touchmove', function (ev) {
    if (ev.touches && ev.touches.length > 1) ev.preventDefault();
  }, { passive: false });
  document.addEventListener('pointerdown', function () { Sound.unlock(); }, { once: true });

  window.addEventListener('resize', scheduleRender);

  // Resume a stored seat for this table automatically (page reloads, phone wake-ups).
  (function boot() {
    render();
    var saved = loadStore();
    var urlCode = (params.get('code') || '').toUpperCase();
    if (saved.playerId && saved.host === location.host && saved.name &&
        (!urlCode || urlCode === saved.roomCode)) {
      S.name = saved.name;
      S.code = saved.roomCode || urlCode;
      S.playerId = saved.playerId;
      setJoinStatus('Rejoining your seat…', false);
      connect(false);
    } else {
      setTimeout(function () { if (!joinName.value) joinName.focus({ preventScroll: true }); }, 400);
    }
  })();
})();
