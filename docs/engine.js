/* The Mind — browser port of the native rules engine and AI Minds.
 *
 * A faithful JavaScript mirror of TheMindEngine.kt and AiMindCoordinator.kt
 * (app/src/main/java/com/themind/game/engine), plus a browser-only level recap and typed
 * questions for online rooms. It accepts the same intent JSON and
 * produces the same PlayerGameView / GameEvent JSON as the LAN wire protocol, so the
 * table UI renders it exactly as it renders a host phone.
 *
 * Works as a browser global (window.MindEngine) and as a CommonJS module (Node tests).
 */
(function (root, factory) {
  if (typeof module === 'object' && module.exports) module.exports = factory();
  else root.MindEngine = factory();
})(typeof self !== 'undefined' ? self : this, function () {
  'use strict';

  // ============================================================== Official rules (GameRules)

  var Rules = {
    MIN_CARD: 1,
    MAX_CARD: 100,
    MIN_PLAYERS: 2,
    MAX_PLAYERS: 4,
    STARTING_SHURIKENS: 1,
    STARTING_QUESTIONS: 1,
    MAX_LIVES: 5,
    MAX_SHURIKENS: 3,
    MAX_QUESTIONS: 3,
    CONCENTRATION_HOLD_MS: 1400,
    maxLevelFor: function (playerCount) {
      var n = clamp(playerCount, 2, 4);
      return n === 2 ? 12 : n === 3 ? 10 : 8;
    },
    startingLivesFor: function (playerCount) { return clamp(playerCount, 2, 4); },
    MIN_HUMANS_FOR_QUESTIONS: 2,
    rewardForLevel: function (level) {
      if (level === 2 || level === 5 || level === 8) return 'SHURIKEN';
      if (level === 3 || level === 6 || level === 9) return 'LIFE';
      return 'NONE';
    },
    /** With two or more humans at the table, every level without a star or life earns a Question card. */
    rewardFor: function (level, questionCards) {
      var reward = Rules.rewardForLevel(level);
      return reward === 'NONE' && questionCards ? 'QUESTION' : reward;
    }
  };

  var Personalities = {
    ZEN: { displayName: 'Zen', tagline: 'Calm, measured internal clock', accentHex: 0xFF2CE8F5 },
    STEADY: { displayName: 'Steady', tagline: 'Consistent rhythm & reliable pace', accentHex: 0xFF7C3AED },
    CAUTIOUS: { displayName: 'Cautious', tagline: 'Waits an extra breath before acting', accentHex: 0xFF60A5FA },
    IMPULSIVE: { displayName: 'Impulsive', tagline: 'Trusts gut instinct early', accentHex: 0xFFE9358A },
    ORACLE: { displayName: 'Oracle', tagline: 'Reads gaps with uncanny intuition', accentHex: 0xFFFFB547 },
    CHAOS: { displayName: 'Chaos', tagline: 'Unpredictable tempo swings', accentHex: 0xFFFF5E7E }
  };

  function clamp(v, lo, hi) { return Math.max(lo, Math.min(hi, v)); }

  /** Seeded PRNG (mulberry32) so games and tests are reproducible. */
  function createRandom(seed) {
    var s = (seed == null ? Math.floor(Math.random() * 4294967296) : seed) >>> 0;
    function next() {
      s = (s + 0x6D2B79F5) >>> 0;
      var t = s;
      t = Math.imul(t ^ (t >>> 15), t | 1);
      t ^= t + Math.imul(t ^ (t >>> 7), t | 61);
      return ((t ^ (t >>> 14)) >>> 0) / 4294967296;
    }
    return {
      next: next,
      /** Integer in [lo, hiExclusive). */
      range: function (lo, hiExclusive) { return lo + Math.floor(next() * (hiExclusive - lo)); },
      /** Double in [lo, hi). */
      between: function (lo, hi) { return lo + next() * (hi - lo); },
      shuffle: function (items) {
        for (var i = items.length - 1; i > 0; i--) {
          var j = Math.floor(next() * (i + 1));
          var t = items[i]; items[i] = items[j]; items[j] = t;
        }
        return items;
      },
      fork: function () { return createRandom(Math.floor(next() * 4294967296)); }
    };
  }

  // ============================================================== AI Minds (AiMindCoordinator)

  var IDLE = -1;
  var AI = {
    TOUCH_FOLLOW_MIN_MS: 150,
    TOUCH_FOLLOW_MAX_MS: 450,
    RELEASE_FOLLOW_MIN_MS: 120,
    RELEASE_FOLLOW_MAX_MS: 320,
    FOCUS_RAMP_MS: 1200,
    MAX_FOCUS_TENSION: 0.95,
    TENSION_RELAX_MS: 180,
    MIN_WAIT_MS: 320,
    MAX_WAIT_MS: 18000,
    SHURIKEN_VOTE_MIN_DELAY_MS: 450,
    SHURIKEN_VOTE_MAX_DELAY_MS: 1100,
    SHURIKEN_STUCK_SILENCE_MS: 2500,
    IMMINENT_GAP: 4,
    CAUTIOUS_MULTIPLIER: 1.22,
    CAUTIOUS_EXTRA_BREATH_MS: 350,
    IMPULSIVE_MULTIPLIER: 0.78,
    IMPULSIVE_GUT_CHANCE: 0.12,
    IMPULSIVE_GUT_FACTOR: 0.62,
    STEADY_BEAT_MS: 60,
    CHAOS_MIN_FACTOR: 0.62,
    CHAOS_MAX_FACTOR: 1.45,
    REACTION_MS: 420,
    STEP_MS: 290,
    COMPRESSION_KNEE: 22
  };

  /**
   * Shared internal-clock curve: ~290ms per number for small gaps, compressing
   * logarithmically so even a gap of 99 resolves in ~11s.
   */
  function baseWaitMs(gap) {
    var g = clamp(gap, 1, Rules.MAX_CARD);
    return Math.round(AI.REACTION_MS + AI.STEP_MS * AI.COMPRESSION_KNEE * Math.log(1 + g / AI.COMPRESSION_KNEE));
  }

  /** Inverse of baseWaitMs: how many numbers an internal count has passed after silenceMs. */
  function estimatedStepsCounted(silenceMs) {
    var counted = (silenceMs - AI.REACTION_MS) / AI.STEP_MS;
    if (counted <= 0) return 0;
    return Math.min(Math.floor(AI.COMPRESSION_KNEE * (Math.exp(counted / AI.COMPRESSION_KNEE) - 1)), Rules.MAX_CARD);
  }

  function Mind(id, personality) {
    this.id = id;
    this.personality = personality;
    this.resetForLevel();
  }
  Mind.prototype.resetForLevel = function () {
    this.touching = false;
    this.touchCountdownMs = IDLE;
    this.releaseCountdownMs = IDLE;
    this.plan = null;
    this.tension = 0;
    this.lastFloor = 0;
    this.blindFloor = 0;
    this.voteCountdownMs = IDLE;
  };

  /**
   * Simulates the AI Minds: orb touches, psychologically paced plays with a visible focus
   * tell, and Throwing Star votes. It only ever sees an AiPerception (own hand + public info)
   * and returns actions for the engine to validate and apply.
   */
  function AiCoordinator(random) {
    this.random = random;
    this.minds = new Map();
  }

  AiCoordinator.prototype.syncRoster = function (roster) {
    var ids = new Set(roster.map(function (r) { return r.id; }));
    var self = this;
    Array.from(this.minds.keys()).forEach(function (id) { if (!ids.has(id)) self.minds.delete(id); });
    roster.forEach(function (r) {
      if (!self.minds.has(r.id)) self.minds.set(r.id, new Mind(r.id, r.personality));
      self.minds.get(r.id).personality = r.personality;
    });
  };

  AiCoordinator.prototype.focusTension = function (id) {
    var m = this.minds.get(id);
    return m ? m.tension : 0;
  };

  AiCoordinator.prototype.plannedWaitMs = function (id) {
    var m = this.minds.get(id);
    return m && m.plan ? m.plan.waitMs : null;
  };

  AiCoordinator.prototype.onLevelDealt = function () {
    this.minds.forEach(function (m) { m.resetForLevel(); });
  };

  AiCoordinator.prototype.onHumanTouchChanged = function (anyHumanTouching, allHumansTouching) {
    var actions = [];
    var r = this.random;
    this.minds.forEach(function (mind) {
      if (allHumansTouching) {
        mind.touchCountdownMs = IDLE;
        mind.releaseCountdownMs = IDLE;
        if (!mind.touching) {
          mind.touching = true;
          actions.push({ type: 'touch', playerId: mind.id, touching: true });
        }
      } else if (anyHumanTouching) {
        mind.releaseCountdownMs = IDLE;
        if (!mind.touching && mind.touchCountdownMs === IDLE) {
          mind.touchCountdownMs = r.range(AI.TOUCH_FOLLOW_MIN_MS, AI.TOUCH_FOLLOW_MAX_MS + 1);
        }
      } else {
        mind.touchCountdownMs = IDLE;
        if (mind.touching && mind.releaseCountdownMs === IDLE) {
          mind.releaseCountdownMs = r.range(AI.RELEASE_FOLLOW_MIN_MS, AI.RELEASE_FOLLOW_MAX_MS + 1);
        }
      }
    });
    return actions;
  };

  AiCoordinator.prototype.tickConcentration = function (deltaMs) {
    var actions = [];
    this.minds.forEach(function (mind) {
      if (mind.touchCountdownMs !== IDLE) {
        mind.touchCountdownMs -= deltaMs;
        if (mind.touchCountdownMs <= 0) {
          mind.touchCountdownMs = IDLE;
          mind.touching = true;
          actions.push({ type: 'touch', playerId: mind.id, touching: true });
        }
      }
      if (mind.releaseCountdownMs !== IDLE) {
        mind.releaseCountdownMs -= deltaMs;
        if (mind.releaseCountdownMs <= 0) {
          mind.releaseCountdownMs = IDLE;
          mind.touching = false;
          actions.push({ type: 'touch', playerId: mind.id, touching: false });
        }
      }
    });
    return actions;
  };

  AiCoordinator.prototype.onPlayingStarted = function () {
    this.minds.forEach(function (m) {
      m.touching = false;
      m.touchCountdownMs = IDLE;
      m.releaseCountdownMs = IDLE;
      m.plan = null;
    });
  };

  AiCoordinator.prototype.recalibrate = function () {
    this.minds.forEach(function (m) { m.plan = null; });
  };

  /** Blind Mode memory: estimate others' face-down cards from silence; remember own cards exactly. */
  AiCoordinator.prototype.onCardPlayed = function (record, silenceBeforeMs) {
    if (!record.wasFaceDown) return;
    this.minds.forEach(function (mind) {
      if (record.playedByPlayerId === mind.id) {
        mind.blindFloor = Math.max(mind.blindFloor, record.value);
      } else {
        var countedFrom = Math.max(mind.blindFloor, mind.lastFloor);
        var estimate = countedFrom + Math.max(1, estimatedStepsCounted(silenceBeforeMs));
        mind.blindFloor = Math.max(mind.blindFloor, Math.min(estimate, Rules.MAX_CARD - 1));
      }
    });
  };

  /** Returns at most one play — the most overdue mind — since any card forces a recount. */
  AiCoordinator.prototype.tickPlaying = function (deltaMs, perceptions) {
    var self = this;
    var dueMind = null;
    var dueRemaining = Infinity;
    var seen = new Set();

    perceptions.forEach(function (p) {
      var mind = self.minds.get(p.selfId);
      if (!mind) return;
      seen.add(mind.id);
      var card = p.ownHand.length ? p.ownHand[0] : null;
      if (card == null) {
        mind.plan = null;
        mind.tension = relaxed(mind.tension, deltaMs, 0);
        return;
      }
      var floor = self._floorFor(mind, p);
      mind.lastFloor = floor;
      var plan = mind.plan && mind.plan.card === card && mind.plan.floor === floor ? mind.plan : null;
      if (!plan) {
        plan = self._makePlan(mind, p, card, floor);
        mind.plan = plan;
      }
      var remaining = plan.waitMs - p.silenceDurationMs;
      var target = focusTarget(remaining);
      mind.tension = target >= mind.tension ? target : relaxed(mind.tension, deltaMs, target);
      if (remaining <= 0 && remaining < dueRemaining) {
        dueMind = mind;
        dueRemaining = remaining;
      }
    });
    this.minds.forEach(function (m) { if (!seen.has(m.id)) m.tension = relaxed(m.tension, deltaMs, 0); });

    if (!dueMind) return [];
    dueMind.plan = null;
    dueMind.tension = 0;
    return [{ type: 'play', playerId: dueMind.id }];
  };

  AiCoordinator.prototype.relax = function (deltaMs) {
    this.minds.forEach(function (m) { m.tension = relaxed(m.tension, deltaMs, 0); });
  };

  AiCoordinator.prototype.onShurikenVoteStarted = function (proposerId) {
    var r = this.random;
    this.minds.forEach(function (m) {
      m.voteCountdownMs = m.id === proposerId
        ? IDLE
        : r.range(AI.SHURIKEN_VOTE_MIN_DELAY_MS, AI.SHURIKEN_VOTE_MAX_DELAY_MS + 1);
    });
  };

  AiCoordinator.prototype.tickShurikenVote = function (deltaMs, perceptions) {
    var self = this;
    var byId = {};
    perceptions.forEach(function (p) { byId[p.selfId] = p; });
    var due = [];
    this.minds.forEach(function (mind) {
      if (mind.voteCountdownMs === IDLE) return;
      mind.voteCountdownMs -= deltaMs;
      if (mind.voteCountdownMs > 0) return;
      var overdue = mind.voteCountdownMs;
      mind.voteCountdownMs = IDLE;
      var p = byId[mind.id];
      var agree = p ? self._decideShurikenVote(mind, p) : true;
      due.push({ overdue: overdue, action: { type: 'vote', playerId: mind.id, agree: agree } });
    });
    due.sort(function (a, b) { return a.overdue - b.overdue; });
    return due.map(function (d) { return d.action; });
  };

  AiCoordinator.prototype.onShurikenVoteEnded = function () {
    this.minds.forEach(function (m) { m.voteCountdownMs = IDLE; });
  };

  AiCoordinator.prototype._decideShurikenVote = function (mind, p) {
    if (!p.ownHand.length) return true;
    var gap = Math.max(1, p.ownHand[0] - this._floorFor(mind, p));
    var tableStuck = p.silenceDurationMs > AI.SHURIKEN_STUCK_SILENCE_MS;
    if (gap <= AI.IMMINENT_GAP && !tableStuck) return this.random.next() >= declineChance(mind.personality);
    return true;
  };

  /** Highest number this mind believes has been passed (others' revealed discards bound them too). */
  AiCoordinator.prototype._floorFor = function (mind, p) {
    var floor = p.faceUpTop;
    if (p.isBlindMode) floor = Math.max(floor, mind.blindFloor);
    if (p.othersRevealedFloors.length) floor = Math.max(floor, Math.min.apply(null, p.othersRevealedFloors));
    return clamp(floor, 0, Rules.MAX_CARD - 1);
  };

  AiCoordinator.prototype._makePlan = function (mind, p, card, floor) {
    var wait = p.otherCardsRemaining === 0
      ? this._lastMindStandingWaitMs(mind.personality)
      : this._personalityWaitMs(mind.personality, Math.max(1, card - floor), floor, p.otherCardsRemaining);
    return { card: card, floor: floor, waitMs: wait };
  };

  AiCoordinator.prototype._personalityWaitMs = function (personality, gap, floor, otherCards) {
    var r = this.random;
    var base = baseWaitMs(gap);
    var jitter = function (spread) { return 1 + spread * (r.next() + r.next() - 1); };
    var ms;
    switch (personality) {
      case 'STEADY':
        ms = Math.round(base * jitter(0.025) / AI.STEADY_BEAT_MS) * AI.STEADY_BEAT_MS;
        break;
      case 'CAUTIOUS':
        ms = base * AI.CAUTIOUS_MULTIPLIER * jitter(0.06) + AI.CAUTIOUS_EXTRA_BREATH_MS;
        break;
      case 'IMPULSIVE': {
        var gutInstinct = gap >= 3 && r.next() < AI.IMPULSIVE_GUT_CHANCE;
        ms = base * AI.IMPULSIVE_MULTIPLIER * jitter(0.10) * (gutInstinct ? AI.IMPULSIVE_GUT_FACTOR : 1);
        break;
      }
      case 'ORACLE':
        ms = base * oracleDensityFactor(gap, floor, otherCards) * jitter(0.04);
        break;
      case 'CHAOS':
        ms = base * r.between(AI.CHAOS_MIN_FACTOR, AI.CHAOS_MAX_FACTOR);
        break;
      default: // ZEN
        ms = base * jitter(0.06);
    }
    return clamp(Math.round(ms), AI.MIN_WAIT_MS, AI.MAX_WAIT_MS);
  };

  AiCoordinator.prototype._lastMindStandingWaitMs = function (personality) {
    var r = this.random;
    var base = r.range(450, 801);
    if (personality === 'CAUTIOUS') return base + 250;
    if (personality === 'IMPULSIVE') return base - 100;
    if (personality === 'CHAOS') return r.range(350, 1101);
    return base;
  };

  function oracleDensityFactor(gap, floor, otherCards) {
    var span = Math.max(1, Rules.MAX_CARD - floor);
    var expectedLower = otherCards * (gap - 1) / span;
    return 0.88 + 0.24 * expectedLower / (1 + expectedLower);
  }

  function focusTarget(remainingMs) {
    if (remainingMs >= AI.FOCUS_RAMP_MS) return 0;
    var x = clamp(1 - remainingMs / AI.FOCUS_RAMP_MS, 0, 1);
    return AI.MAX_FOCUS_TENSION * x * x * (3 - 2 * x);
  }

  function relaxed(current, deltaMs, target) {
    if (current <= target) return target;
    var next = current - (current - target) * Math.min(deltaMs / AI.TENSION_RELAX_MS, 1);
    return next - target < 0.005 ? target : next;
  }

  function declineChance(personality) {
    switch (personality) {
      case 'STEADY': return 0.30;
      case 'CAUTIOUS': return 0.15;
      case 'IMPULSIVE': return 0.55;
      case 'ORACLE': return 0.45;
      case 'CHAOS': return 0.40;
      default: return 0.35; // ZEN
    }
  }

  // ============================================================== Rules engine (TheMindEngine)

  var HIDDEN_CARD_VALUE = 0;
  var BLIND_REVEAL_INTERVAL_MS = 850;
  var MAX_QUESTION_MESSAGES = 30;
  var MAX_QUESTION_MESSAGE_LENGTH = 140;
  var CONCENTRATION_DECAY_FACTOR = 2;
  var MAX_SIM_STEP_MS = 50;
  var MAX_NAME_LENGTH = 20;
  var TENSION_EPSILON = 0.001;
  var HUMAN_PALETTE = [0xFF2CE8F5, 0xFFE9358A, 0xFFFFB547, 0xFFA855F7];

  /**
   * @param {{clock?: function(): number, seed?: number}} [options]
   */
  function Engine(options) {
    options = options || {};
    this.clock = options.clock || function () { return Date.now(); };
    this.random = createRandom(options.seed);
    this.ai = new AiCoordinator(this.random.fork());

    this.version = 0;
    this._listeners = { state: [], event: [] };
    this._queue = [];
    this._depth = 0;
    this._dirty = false;

    this.phase = 'LOBBY';
    this.roomCode = '';
    this.level = 1;
    this.lives = Rules.startingLivesFor(2);
    this.shurikens = Rules.STARTING_SHURIKENS;
    this.questions = Rules.STARTING_QUESTIONS;
    this.questionAskerId = null;
    this.questionMessages = [];
    this.lobbyBlindMode = false;
    this.isBlindMode = false;
    this.concentrationMs = 0;
    this.elapsedLevelMs = 0;
    this.silenceDurationMs = 0;
    this.totalCardsInLevel = 0;
    this.lastAwardedReward = 'NONE';
    this.lastMistake = null;
    this.lastShuriken = null;
    this.blindReveal = null;
    this.shurikenProposerId = null;
    this.seats = [];
    this.hands = {};
    this.centerPile = [];
    this.revealedFloors = {};
    this.levelCards = {};
    this.playCounter = 0;
  }

  /** Subscribe to 'state' (version) or 'event' (GameEvent JSON). Returns an unsubscribe function. */
  Engine.prototype.on = function (kind, listener) {
    var list = this._listeners[kind];
    list.push(listener);
    return function () {
      var i = list.indexOf(listener);
      if (i >= 0) list.splice(i, 1);
    };
  };

  // -------------------------------------------------------------- Contract

  Engine.prototype.initLobby = function (hostPlayerId, hostName, roomCode) {
    this._mutate(function () {
      this.seats = [];
      this.hands = {};
      this.roomCode = roomCode;
      this.lobbyBlindMode = false;
      this.seats.push(newSeat(hostPlayerId, sanitizeName(hostName, 'Host'), true, false, null, HUMAN_PALETTE[0]));
      this.hands[hostPlayerId] = [];
      this._syncAiRoster();
      this._resetToLobby();
    });
  };

  Engine.prototype.dispatch = function (intent) {
    if (!intent || typeof intent.type !== 'string') return;
    this._mutate(function () {
      switch (intent.type) {
        case 'join_player': this._join(intent); break;
        case 'remove_player': this._remove(intent.playerId); break;
        case 'update_player_name': this._rename(intent.playerId, intent.name); break;
        case 'set_blind_mode': this._setBlindMode(!!intent.enabled); break;
        case 'start_game': this._startGame(intent.requesterId); break;
        case 'set_table_touch': this._setTableTouch(intent.playerId, !!intent.isTouching); break;
        case 'set_focus_tension': this._setFocusTension(intent.playerId, intent.tension); break;
        case 'play_lowest_card': this._playLowestCard(intent.playerId); break;
        case 'propose_shuriken': this._proposeShuriken(intent.playerId); break;
        case 'ask_question': this._askQuestion(intent.playerId); break;
        case 'question_message': this._questionMessage(intent.playerId, intent.text); break;
        case 'vote_shuriken': this._voteShuriken(intent.playerId, !!intent.agree); break;
        case 'acknowledge_overlay': this._acknowledge(intent.playerId); break;
        case 'continue_blind_mode': this._continueIntoBlindMode(intent.requesterId); break;
        case 'restart_game': this._restart(intent.requesterId); break;
        case 'return_to_lobby': this._returnToLobby(intent.requesterId); break;
      }
    });
  };

  Engine.prototype.tick = function (deltaMs) {
    if (!(deltaMs > 0)) return;
    this._mutate(function () {
      var remaining = deltaMs;
      while (remaining > 0) {
        var step = Math.min(remaining, MAX_SIM_STEP_MS);
        remaining -= step;
        this._simulate(step);
      }
    });
  };

  /** Privacy-safe projection: only playerId's own hand; face-down cards masked until revealed. */
  Engine.prototype.projectForPlayer = function (playerId) {
    var self = this;
    var reveal = this.blindReveal;
    return {
      localPlayerId: playerId,
      roomCode: this.roomCode,
      phase: this.phase,
      level: this.level,
      maxLevel: Rules.maxLevelFor(this.seats.length),
      lives: this.lives,
      maxLives: Rules.MAX_LIVES,
      shurikens: this.shurikens,
      maxShurikens: Rules.MAX_SHURIKENS,
      questions: this.questions,
      maxQuestions: Rules.MAX_QUESTIONS,
      questionsEnabled: this._questionsEnabled(),
      isBlindMode: this.isBlindMode,
      myHand: (this.hands[playerId] || []).slice(),
      centerPile: this.centerPile.map(function (record, index) {
        var copy = Object.assign({}, record);
        if (!self._isPileCardVisible(record, index)) copy.value = HIDDEN_CARD_VALUE;
        return copy;
      }),
      players: this.seats.map(function (s) { return self._publicInfo(s); }),
      concentrationProgress: clamp(this.concentrationMs / Rules.CONCENTRATION_HOLD_MS, 0, 1),
      pendingReward: this.phase === 'LEVEL_COMPLETE' || this.phase === 'VICTORY'
        ? this.lastAwardedReward
        : Rules.rewardFor(this.level, this._questionsEnabled()),
      lastMistake: this.lastMistake ? deepCopy(this.lastMistake) : null,
      lastShuriken: this.lastShuriken ? deepCopy(this.lastShuriken) : null,
      levelRecap: this._levelEnded() ? this._levelRecap() : null,
      blindReveal: reveal ? {
        entries: reveal.entries.map(function (entry, index) {
          return index < reveal.revealedCount
            ? Object.assign({}, entry)
            : { value: HIDDEN_CARD_VALUE, playedByName: entry.playedByName, isOutOfOrder: false };
        }),
        revealedCount: reveal.revealedCount,
        mistakesFound: reveal.mistakesFound,
        livesRemaining: this.lives
      } : null,
      shurikenProposedByName: this.shurikenProposerId ? (this._seat(this.shurikenProposerId) || {}).name || null : null,
      questionAskedByName: this.questionAskerId ? (this._seat(this.questionAskerId) || {}).name || null : null,
      questionMessages: this.questionMessages.map(function (m) { return { byName: m.byName, text: m.text }; }),
      elapsedLevelMs: this.elapsedLevelMs,
      silenceDurationMs: this.silenceDurationMs,
      totalCardsInLevel: this.totalCardsInLevel,
      cardsRemainingInLevel: this._cardsRemaining()
    };
  };

  Engine.prototype.allPlayerIds = function () {
    return this.seats.map(function (s) { return s.id; });
  };

  Engine.prototype.setPlayerConnected = function (playerId, connected) {
    this._mutate(function () {
      var seat = this._seat(playerId);
      if (seat && !seat.isAi) this._updateConnection(seat, connected);
    });
  };

  /** Test hook: replace dealt hands with exact cards (unique across all hands). */
  Engine.prototype.overrideHandsForTesting = function (newHands) {
    this._mutate(function () {
      if (this.phase !== 'CONCENTRATING' && this.phase !== 'PLAYING') throw new Error('Hands can only be rigged in play');
      var self = this;
      Object.keys(newHands).forEach(function (id) {
        if (!self._seat(id)) throw new Error('Unknown seat ' + id);
        self.hands[id] = newHands[id].slice().sort(byNumber);
      });
      var all = [];
      Object.keys(this.hands).forEach(function (id) { all = all.concat(self.hands[id]); });
      if (new Set(all).size !== all.length) throw new Error('Duplicate cards across hands');
      this.totalCardsInLevel = all.length + this.centerPile.length;
      this._recordDeal();
      this.ai.recalibrate();
      this._dirty = true;
    });
  };

  // -------------------------------------------------------------- Lobby & seating

  Engine.prototype._join = function (intent) {
    var existing = this._seat(intent.playerId);
    if (existing) {
      if (!existing.isAi) this._updateConnection(existing, true);
      return;
    }
    if (this.phase !== 'LOBBY' || this.seats.length >= Rules.MAX_PLAYERS || !intent.playerId) return;
    var personality = intent.isAi ? (Personalities[intent.aiPersonality] ? intent.aiPersonality : 'ZEN') : null;
    var fallback = personality ? Personalities[personality].displayName : 'Mind ' + (this.seats.length + 1);
    var name = sanitizeName(intent.name || '', fallback);
    var color = personality ? Personalities[personality].accentHex : this._nextHumanColor();
    this.seats.push(newSeat(intent.playerId, name, false, !!intent.isAi, personality, color));
    this.hands[intent.playerId] = [];
    this._syncAiRoster();
    this._refreshLobbyResources();
    this._emit({ type: 'player_joined', playerName: name });
    this._dirty = true;
  };

  Engine.prototype._remove = function (playerId) {
    if (this.phase !== 'LOBBY') return;
    var seat = this._seat(playerId);
    if (!seat || seat.isHost) return;
    this.seats.splice(this.seats.indexOf(seat), 1);
    delete this.hands[playerId];
    this._syncAiRoster();
    this._refreshLobbyResources();
    this._dirty = true;
  };

  Engine.prototype._rename = function (playerId, name) {
    var seat = this._seat(playerId);
    if (!seat) return;
    var clean = sanitizeName(name || '', seat.name);
    if (clean !== seat.name) {
      seat.name = clean;
      this._dirty = true;
    }
  };

  Engine.prototype._setBlindMode = function (enabled) {
    if (this.phase !== 'LOBBY') return;
    if (this.lobbyBlindMode !== enabled || this.isBlindMode !== enabled) {
      this.lobbyBlindMode = enabled;
      this.isBlindMode = enabled;
      this._dirty = true;
    }
  };

  Engine.prototype._validTableSize = function () {
    return this.seats.length >= Rules.MIN_PLAYERS && this.seats.length <= Rules.MAX_PLAYERS;
  };

  Engine.prototype._startGame = function (requesterId) {
    if (this.phase !== 'LOBBY' || !this._humanSeat(requesterId) || !this._validTableSize()) return;
    this._beginNewRun();
  };

  Engine.prototype._restart = function (requesterId) {
    if (this.phase === 'LOBBY' || !this._humanSeat(requesterId) || !this._validTableSize()) return;
    this._beginNewRun();
  };

  Engine.prototype._beginNewRun = function () {
    this.level = 1;
    this.lives = Rules.startingLivesFor(this.seats.length);
    this.shurikens = Rules.STARTING_SHURIKENS;
    this.questions = Rules.STARTING_QUESTIONS;
    this.isBlindMode = this.lobbyBlindMode;
    this._dealLevel();
  };

  Engine.prototype._continueIntoBlindMode = function (requesterId) {
    if (this.phase !== 'VICTORY' || !this._humanSeat(requesterId)) return;
    this.isBlindMode = true;
    this.level = 1;
    this._dealLevel();
  };

  Engine.prototype._returnToLobby = function (requesterId) {
    if (this.phase === 'LOBBY' || !this._humanSeat(requesterId)) return;
    this._resetToLobby();
  };

  Engine.prototype._resetToLobby = function () {
    var self = this;
    Object.keys(this.hands).forEach(function (id) { self.hands[id] = []; });
    this._clearLevelState();
    this.totalCardsInLevel = 0;
    this.seats.forEach(resetTransientState);
    this.isBlindMode = this.lobbyBlindMode;
    this._setPhase('LOBBY');
    this._refreshLobbyResources();
    this.ai.onLevelDealt();
    this._dirty = true;
  };

  Engine.prototype._refreshLobbyResources = function () {
    if (this.phase !== 'LOBBY') return;
    this.level = 1;
    this.lives = Rules.startingLivesFor(this.seats.length);
    this.shurikens = Rules.STARTING_SHURIKENS;
    this.questions = Rules.STARTING_QUESTIONS;
  };

  Engine.prototype._updateConnection = function (seat, connected) {
    if (seat.isConnected === connected) return;
    seat.isConnected = connected;
    if (!connected) seat.isTouching = false;
    this._dirty = true;
    if (this.phase !== 'LOBBY') {
      this._emit({ type: 'info_toast', message: seat.name + (connected ? ' reconnected' : ' lost connection') });
    }
    if (this.phase === 'CONCENTRATING') this._onHumanTouchesChanged();
    else if (this.phase === 'SHURIKEN_VOTE') this._executeShurikenIfUnanimous();
  };

  // -------------------------------------------------------------- Dealing & concentration

  Engine.prototype._dealLevel = function () {
    var deck = [];
    for (var c = Rules.MIN_CARD; c <= Rules.MAX_CARD; c++) deck.push(c);
    this.random.shuffle(deck);
    this._clearLevelState();
    var self = this;
    this.seats.forEach(function (seat, index) {
      self.hands[seat.id] = deck.slice(index * self.level, (index + 1) * self.level).sort(byNumber);
      resetTransientState(seat);
    });
    this.totalCardsInLevel = this.seats.length * this.level;
    this._recordDeal();
    this.ai.onLevelDealt();
    this._setPhase('CONCENTRATING');
    this._dirty = true;
  };

  Engine.prototype._clearLevelState = function () {
    this.centerPile = [];
    this.revealedFloors = {};
    this.lastMistake = null;
    this.lastShuriken = null;
    this.blindReveal = null;
    this.shurikenProposerId = null;
    this.questionAskerId = null;
    this.questionMessages = [];
    this.levelCards = {};
    this.playCounter = 0;
    this.lastAwardedReward = 'NONE';
    this.concentrationMs = 0;
    this.elapsedLevelMs = 0;
    this.silenceDurationMs = 0;
  };

  Engine.prototype._setTableTouch = function (playerId, touching) {
    if (this.phase !== 'CONCENTRATING') return;
    var seat = this._humanSeat(playerId);
    if (!seat || seat.isTouching === touching) return;
    seat.isTouching = touching;
    this._dirty = true;
    this._onHumanTouchesChanged();
  };

  Engine.prototype._onHumanTouchesChanged = function () {
    var humans = this._connectedHumans();
    var all = humans.length > 0 && humans.every(function (s) { return s.isTouching; });
    var any = humans.some(function (s) { return s.isTouching; });
    this._applyAiActions(this.ai.onHumanTouchChanged(any, all));
  };

  Engine.prototype._stepConcentration = function (step) {
    this._applyAiActions(this.ai.tickConcentration(step));
    var humans = this._connectedHumans();
    var synced = humans.length > 0 &&
      humans.every(function (s) { return s.isTouching; }) &&
      this.seats.filter(function (s) { return s.isAi; }).every(function (s) { return s.isTouching; });
    if (synced) {
      this.concentrationMs = Math.min(Rules.CONCENTRATION_HOLD_MS, this.concentrationMs + step);
      this._dirty = true;
      if (this.concentrationMs >= Rules.CONCENTRATION_HOLD_MS) this._beginPlaying();
    } else if (this.concentrationMs > 0) {
      this.concentrationMs = Math.max(0, this.concentrationMs - CONCENTRATION_DECAY_FACTOR * step);
      this._dirty = true;
    }
  };

  Engine.prototype._beginPlaying = function () {
    this.seats.forEach(function (s) { s.isTouching = false; });
    this.silenceDurationMs = 0;
    this._setPhase('PLAYING');
    this._emit({ type: 'concentration_synced', level: this.level });
    this.ai.onPlayingStarted();
    this._dirty = true;
  };

  // -------------------------------------------------------------- Silent ascending play

  Engine.prototype._setFocusTension = function (playerId, tension) {
    if (this.phase === 'LOBBY') return;
    var seat = this._humanSeat(playerId);
    if (!seat) return;
    var value = typeof tension === 'number' && !isNaN(tension) ? clamp(tension, 0, 1) : 0;
    if (Math.abs(seat.focusTension - value) > TENSION_EPSILON) {
      seat.focusTension = value;
      this._dirty = true;
    }
  };

  Engine.prototype._playLowestCard = function (playerId) {
    if (this.phase !== 'PLAYING') return;
    var seat = this._seat(playerId);
    if (seat) this._playCard(seat);
  };

  Engine.prototype._playCard = function (seat) {
    var hand = this.hands[seat.id];
    if (!hand || !hand.length) return;
    var played = hand.shift();
    var silenceBefore = this.silenceDurationMs;
    var record = {
      value: played,
      playedByPlayerId: seat.id,
      playedByName: seat.name,
      timestampMs: this.clock(),
      wasFaceDown: this.isBlindMode
    };
    this.centerPile.push(record);
    this.silenceDurationMs = 0;
    this.playCounter++;
    this._setFate(played, 'PLAYED', this.playCounter);
    this._dirty = true;
    // Face-down values never leave the engine before the reveal (events, pitched audio).
    this._emit({
      type: 'card_played',
      value: this.isBlindMode ? HIDDEN_CARD_VALUE : played,
      playerId: seat.id,
      playerName: seat.name,
      wasFaceDown: this.isBlindMode
    });
    this.ai.onCardPlayed(record, silenceBefore);
    this.ai.recalibrate();

    if (this.isBlindMode) {
      if (this._allHandsEmpty()) this._beginBlindReveal();
      return;
    }
    var lower = this._removeCardsBelow(played);
    if (lower.length) {
      // Played too early: it costs the life; every lower card it skipped is lost.
      this._setFate(played, 'MISTAKE');
      var self = this;
      lower.forEach(function (c) { self._setFate(c.value, 'DISCARDED'); });
      this._triggerMistake(seat, played, lower);
    }
    else if (this._allHandsEmpty()) this._completeLevel();
  };

  Engine.prototype._removeCardsBelow = function (played) {
    var self = this;
    var discarded = [];
    this.seats.forEach(function (seat) {
      var hand = self.hands[seat.id];
      if (!hand) return;
      self.hands[seat.id] = hand.filter(function (card) {
        if (card < played) {
          discarded.push({ value: card, ownerPlayerId: seat.id, ownerName: seat.name });
          return false;
        }
        return true;
      });
    });
    return discarded.sort(function (a, b) { return a.value - b.value; });
  };

  Engine.prototype._triggerMistake = function (seat, played, discarded) {
    this.lives = Math.max(0, this.lives - 1);
    var summary = {
      playedCard: played,
      playedByPlayerId: seat.id,
      playedByName: seat.name,
      discardedLowerCards: discarded,
      livesRemaining: this.lives
    };
    this.lastMistake = summary;
    this._emit({ type: 'mistake_triggered', summary: deepCopy(summary) });
    if (this.lives <= 0) this._defeat();
    else this._setPhase('MISTAKE_REVEAL');
  };

  Engine.prototype._acknowledge = function (playerId) {
    if (!this._humanSeat(playerId)) return;
    switch (this.phase) {
      case 'MISTAKE_REVEAL':
        this.lastMistake = null;
        this._dirty = true;
        if (this._allHandsEmpty()) {
          this._completeLevel();
        } else {
          this.silenceDurationMs = 0;
          this.ai.recalibrate();
          this._setPhase('PLAYING');
        }
        break;
      case 'QUESTION':
        // The table has talked it through: silence again, everyone recounts from the top card.
        this.questionAskerId = null;
        this.questionMessages = [];
        this.silenceDurationMs = 0;
        this.ai.recalibrate();
        this._setPhase('PLAYING');
        this._dirty = true;
        break;
      case 'LEVEL_COMPLETE':
        this.level++;
        this._dealLevel();
        break;
      case 'BLIND_REVEAL': {
        var reveal = this.blindReveal;
        if (!reveal || reveal.revealedCount < reveal.entries.length) return;
        if (this.lives <= 0) this._defeat();
        else this._completeLevel();
        break;
      }
    }
  };

  Engine.prototype._stepPlaying = function (step) {
    this.elapsedLevelMs += step;
    this.silenceDurationMs += step;
    this._dirty = true;
    var actions = this.ai.tickPlaying(step, this._aiPerceptions());
    this._syncAiTension();
    for (var i = 0; i < actions.length; i++) {
      if (this.phase !== 'PLAYING') break;
      if (actions[i].type === 'play') {
        var seat = this._seat(actions[i].playerId);
        if (seat) this._playCard(seat);
      }
    }
    this._syncAiTension();
  };

  // -------------------------------------------------------------- Question card

  /** Question cards only exist when at least two humans share the table (AI Minds cannot answer). */
  Engine.prototype._questionsEnabled = function () {
    return this.seats.filter(function (s) { return !s.isAi; }).length >= Rules.MIN_HUMANS_FOR_QUESTIONS;
  };

  /**
   * Spending a Question card breaks the silence: play pauses for everyone (no cards, no AI moves)
   * while the players ask each other anything. Any human resumes with acknowledge_overlay.
   */
  Engine.prototype._askQuestion = function (playerId) {
    if (this.phase !== 'PLAYING' || this.questions <= 0 || !this._questionsEnabled() || this._allHandsEmpty()) return;
    var asker = this._humanSeat(playerId);
    if (!asker) return;
    this.questions--;
    this.questionAskerId = asker.id;
    this.questionMessages = [];
    this._setPhase('QUESTION');
    this._emit({ type: 'question_asked', byPlayerName: asker.name, questionsRemaining: this.questions });
    this._dirty = true;
  };

  /** Online rooms: typed questions and answers while question time lasts. */
  Engine.prototype._questionMessage = function (playerId, text) {
    if (this.phase !== 'QUESTION') return;
    var seat = this._humanSeat(playerId);
    if (!seat) return;
    var clean = String(text == null ? '' : text).replace(/\s+/g, ' ').trim().slice(0, MAX_QUESTION_MESSAGE_LENGTH);
    if (!clean) return;
    this.questionMessages.push({ byName: seat.name, text: clean });
    if (this.questionMessages.length > MAX_QUESTION_MESSAGES) this.questionMessages.shift();
    this._dirty = true;
  };

  // -------------------------------------------------------------- Throwing Star

  Engine.prototype._proposeShuriken = function (playerId) {
    if (this.phase !== 'PLAYING' || this.shurikens <= 0 || this._allHandsEmpty()) return;
    var proposer = this._seat(playerId);
    if (!proposer) return;
    this.seats.forEach(function (s) { s.vote = 'PENDING'; });
    proposer.vote = 'AGREED';
    this.shurikenProposerId = proposer.id;
    this._setPhase('SHURIKEN_VOTE');
    this._emit({ type: 'shuriken_proposed', byPlayerName: proposer.name });
    this.ai.onShurikenVoteStarted(proposer.id);
    this._dirty = true;
    this._executeShurikenIfUnanimous();
  };

  Engine.prototype._voteShuriken = function (playerId, agree) {
    if (this.phase !== 'SHURIKEN_VOTE') return;
    var voter = this._seat(playerId);
    if (voter) this._castVote(voter, agree);
  };

  Engine.prototype._castVote = function (voter, agree) {
    if (!agree) {
      this._endVote();
      this._setPhase('PLAYING');
      this._emit({ type: 'shuriken_cancelled', byPlayerName: voter.name });
      this._dirty = true;
      return;
    }
    if (voter.vote !== 'AGREED') {
      voter.vote = 'AGREED';
      this._dirty = true;
    }
    this._executeShurikenIfUnanimous();
  };

  Engine.prototype._executeShurikenIfUnanimous = function () {
    if (this.phase !== 'SHURIKEN_VOTE') return;
    var waiting = this.seats.some(function (s) { return s.isConnected && s.vote !== 'AGREED'; });
    if (waiting) return;

    var self = this;
    this.shurikens = Math.max(0, this.shurikens - 1);
    var discarded = [];
    this.seats.forEach(function (seat) {
      var hand = self.hands[seat.id];
      if (hand && hand.length) discarded.push({ value: hand.shift(), ownerPlayerId: seat.id, ownerName: seat.name });
    });
    discarded.sort(function (a, b) { return a.value - b.value; });
    discarded.forEach(function (c) {
      self.revealedFloors[c.ownerPlayerId] = Math.max(self.revealedFloors[c.ownerPlayerId] || 0, c.value);
      self._setFate(c.value, 'STAR');
    });
    this._endVote();
    this.silenceDurationMs = 0;
    var summary = { discardedLowestCards: discarded, shurikensRemaining: this.shurikens };
    this.lastShuriken = summary;
    this._emit({ type: 'shuriken_executed', summary: deepCopy(summary) });
    this.ai.recalibrate();
    this._dirty = true;

    if (!this._allHandsEmpty()) this._setPhase('PLAYING');
    else if (this.isBlindMode) this._beginBlindReveal();
    else this._completeLevel();
  };

  Engine.prototype._endVote = function () {
    this.seats.forEach(function (s) { s.vote = 'PENDING'; });
    this.shurikenProposerId = null;
    this.ai.onShurikenVoteEnded();
  };

  Engine.prototype._stepShurikenVote = function (step) {
    this.elapsedLevelMs += step;
    this._dirty = true;
    this.ai.relax(step);
    this._syncAiTension();
    var votes = this.ai.tickShurikenVote(step, this._aiPerceptions());
    for (var i = 0; i < votes.length; i++) {
      if (this.phase !== 'SHURIKEN_VOTE') break;
      var seat = this._seat(votes[i].playerId);
      if (seat) this._castVote(seat, votes[i].agree);
    }
  };

  // -------------------------------------------------------------- Blind Mode reveal

  Engine.prototype._beginBlindReveal = function () {
    var highestSoFar = 0;
    var self = this;
    var entries = this.centerPile.map(function (record) {
      var outOfOrder = record.value < highestSoFar;
      if (!outOfOrder) highestSoFar = record.value;
      else self._setFate(record.value, 'MISTAKE');
      return { value: record.value, playedByName: record.playedByName, isOutOfOrder: outOfOrder };
    });
    this.ai.recalibrate();
    if (!entries.length) {
      this._completeLevel();
      return;
    }
    this.blindReveal = { entries: entries, revealedCount: 0, mistakesFound: 0, timerMs: 0 };
    this._setPhase('BLIND_REVEAL');
    this._dirty = true;
  };

  Engine.prototype._stepBlindReveal = function (step) {
    this._relaxAi(step);
    var reveal = this.blindReveal;
    if (!reveal || reveal.revealedCount >= reveal.entries.length) return;
    reveal.timerMs += step;
    while (reveal.timerMs >= BLIND_REVEAL_INTERVAL_MS && reveal.revealedCount < reveal.entries.length) {
      reveal.timerMs -= BLIND_REVEAL_INTERVAL_MS;
      var index = reveal.revealedCount;
      var entry = reveal.entries[index];
      reveal.revealedCount++;
      if (entry.isOutOfOrder) {
        reveal.mistakesFound++;
        this.lives = Math.max(0, this.lives - 1);
      }
      this._emit({ type: 'blind_card_revealed', entry: Object.assign({}, entry), index: index });
      this._dirty = true;
    }
    if (reveal.revealedCount >= reveal.entries.length && this.lives <= 0) this._defeat();
  };

  // -------------------------------------------------------------- Level recap

  /** Remembers who was dealt every card this level, to reveal the true order once it ends. */
  Engine.prototype._recordDeal = function () {
    var self = this;
    this.levelCards = {};
    this.seats.forEach(function (seat) {
      (self.hands[seat.id] || []).forEach(function (value) {
        self.levelCards[value] = { playerId: seat.id, fate: 'UNPLAYED', order: null };
      });
    });
    this.playCounter = 0;
    this.centerPile.forEach(function (record) {
      self.levelCards[record.value] = { playerId: record.playedByPlayerId, fate: 'PLAYED', order: ++self.playCounter };
    });
  };

  Engine.prototype._setFate = function (value, fate, order) {
    var card = this.levelCards[value];
    if (!card) return;
    card.fate = fate;
    if (order != null) card.order = order;
  };

  Engine.prototype._levelEnded = function () {
    return this.phase === 'LEVEL_COMPLETE' || this.phase === 'VICTORY' || this.phase === 'DEFEAT';
  };

  /**
   * Every card dealt this level in true ascending order, with its holder and fate:
   * PLAYED (with its play order), MISTAKE (played out of order), DISCARDED (lost to a mistake),
   * STAR (thrown away by a throwing star) or UNPLAYED. Only exposed once the level is over.
   */
  Engine.prototype._levelRecap = function () {
    var self = this;
    return Object.keys(this.levelCards).map(Number).sort(byNumber).map(function (value) {
      var card = self.levelCards[value];
      var seat = self._seat(card.playerId);
      return { value: value, playerId: card.playerId, playerName: seat ? seat.name : '', fate: card.fate, order: card.order };
    });
  };

  // -------------------------------------------------------------- Level outcome

  Engine.prototype._completeLevel = function () {
    var nominal = Rules.rewardFor(this.level, this._questionsEnabled());
    var applied = this._applyReward(nominal);
    this.lastAwardedReward = applied;
    this.ai.recalibrate();
    this._emit({ type: 'level_cleared', completedLevel: this.level, reward: applied });
    if (applied !== nominal) {
      var what = nominal === 'LIFE' ? 'lives' : nominal === 'SHURIKEN' ? 'throwing stars' : 'question cards';
      this._emit({ type: 'info_toast', message: 'Already at max ' + what + ' — level ' + this.level + ' bonus forfeited' });
    }
    if (this.level >= Rules.maxLevelFor(this.seats.length)) {
      this._setPhase('VICTORY');
      this._emit({ type: 'victory_achieved', isBlindMode: this.isBlindMode, livesRemaining: this.lives });
    } else {
      this._setPhase('LEVEL_COMPLETE');
    }
    this._dirty = true;
  };

  Engine.prototype._applyReward = function (reward) {
    if (reward === 'LIFE') {
      if (this.lives < Rules.MAX_LIVES) { this.lives++; return 'LIFE'; }
      return 'NONE';
    }
    if (reward === 'SHURIKEN') {
      if (this.shurikens < Rules.MAX_SHURIKENS) { this.shurikens++; return 'SHURIKEN'; }
      return 'NONE';
    }
    if (reward === 'QUESTION') {
      if (this.questions < Rules.MAX_QUESTIONS) { this.questions++; return 'QUESTION'; }
      return 'NONE';
    }
    return 'NONE';
  };

  Engine.prototype._defeat = function () {
    this.ai.recalibrate();
    this._setPhase('DEFEAT');
    this._emit({ type: 'game_defeated', reachedLevel: this.level });
    this._dirty = true;
  };

  // -------------------------------------------------------------- Simulation & AI plumbing

  Engine.prototype._simulate = function (step) {
    switch (this.phase) {
      case 'CONCENTRATING': this._stepConcentration(step); break;
      case 'PLAYING': this._stepPlaying(step); break;
      case 'SHURIKEN_VOTE': this._stepShurikenVote(step); break;
      case 'BLIND_REVEAL': this._stepBlindReveal(step); break;
      case 'LOBBY': break;
      default: this._relaxAi(step); // MISTAKE_REVEAL, LEVEL_COMPLETE, VICTORY, DEFEAT
    }
  };

  Engine.prototype._relaxAi = function (step) {
    this.ai.relax(step);
    this._syncAiTension();
  };

  Engine.prototype._applyAiActions = function (actions) {
    var self = this;
    actions.forEach(function (action) {
      if (action.type !== 'touch') return;
      var seat = self._seat(action.playerId);
      if (!seat || !seat.isAi) return;
      if (seat.isTouching !== action.touching) {
        seat.isTouching = action.touching;
        self._dirty = true;
      }
    });
  };

  Engine.prototype._syncAiTension = function () {
    var self = this;
    this.seats.forEach(function (seat) {
      if (!seat.isAi) return;
      var tension = self.ai.focusTension(seat.id);
      if (Math.abs(seat.focusTension - tension) > TENSION_EPSILON || (tension === 0 && seat.focusTension !== 0)) {
        seat.focusTension = tension;
        self._dirty = true;
      }
    });
  };

  /** Each AI's fair-play view: its own hand plus public information only. */
  Engine.prototype._aiPerceptions = function () {
    var self = this;
    var faceUpTop = 0;
    this.centerPile.forEach(function (r) { if (!r.wasFaceDown) faceUpTop = Math.max(faceUpTop, r.value); });
    var remaining = this._cardsRemaining();
    return this.seats.filter(function (s) { return s.isAi; }).map(function (me) {
      var othersHolding = self.seats.filter(function (s) {
        return s.id !== me.id && (self.hands[s.id] || []).length > 0;
      });
      return {
        selfId: me.id,
        personality: me.personality || 'ZEN',
        ownHand: (self.hands[me.id] || []).slice(),
        faceUpTop: faceUpTop,
        othersRevealedFloors: othersHolding.map(function (s) { return self.revealedFloors[s.id] || 0; }),
        otherCardsRemaining: othersHolding.reduce(function (sum, s) { return sum + self.hands[s.id].length; }, 0),
        cardsRemainingInLevel: remaining,
        playerCount: self.seats.length,
        silenceDurationMs: self.silenceDurationMs,
        isBlindMode: self.isBlindMode
      };
    });
  };

  Engine.prototype._syncAiRoster = function () {
    this.ai.syncRoster(this.seats.filter(function (s) { return s.isAi; }).map(function (s) {
      return { id: s.id, personality: s.personality || 'ZEN' };
    }));
  };

  // -------------------------------------------------------------- Helpers

  /** Runs a state change, then bumps the version and flushes queued events once. */
  Engine.prototype._mutate = function (fn) {
    this._depth++;
    try {
      fn.call(this);
    } finally {
      this._depth--;
      if (this._depth === 0) this._flush();
    }
  };

  Engine.prototype._flush = function () {
    if (this._dirty) {
      this._dirty = false;
      this.version++;
      var version = this.version;
      this._listeners.state.slice().forEach(function (l) { l(version); });
    }
    while (this._queue.length) {
      var event = this._queue.shift();
      this._listeners.event.slice().forEach(function (l) { l(event); });
    }
  };

  Engine.prototype._setPhase = function (next) {
    if (this.phase !== next) {
      this.phase = next;
      this._dirty = true;
    }
  };

  Engine.prototype._emit = function (event) { this._queue.push(event); };

  Engine.prototype._seat = function (id) {
    for (var i = 0; i < this.seats.length; i++) if (this.seats[i].id === id) return this.seats[i];
    return null;
  };

  Engine.prototype._humanSeat = function (id) {
    var seat = this._seat(id);
    return seat && !seat.isAi ? seat : null;
  };

  Engine.prototype._connectedHumans = function () {
    return this.seats.filter(function (s) { return !s.isAi && s.isConnected; });
  };

  Engine.prototype._cardsRemaining = function () {
    var self = this;
    return this.seats.reduce(function (sum, s) { return sum + (self.hands[s.id] || []).length; }, 0);
  };

  Engine.prototype._allHandsEmpty = function () {
    var self = this;
    return this.seats.every(function (s) { return !(self.hands[s.id] || []).length; });
  };

  Engine.prototype._isPileCardVisible = function (record, index) {
    if (!record.wasFaceDown) return true;
    var reveal = this.blindReveal;
    if (!reveal) return false;
    return this.phase !== 'BLIND_REVEAL' || index < reveal.revealedCount;
  };

  Engine.prototype._nextHumanColor = function () {
    var used = this.seats.map(function (s) { return s.colorHex; });
    for (var i = 0; i < HUMAN_PALETTE.length; i++) if (used.indexOf(HUMAN_PALETTE[i]) === -1) return HUMAN_PALETTE[i];
    return HUMAN_PALETTE[this.seats.length % HUMAN_PALETTE.length];
  };

  Engine.prototype._publicInfo = function (seat) {
    return {
      id: seat.id,
      name: seat.name,
      isHost: seat.isHost,
      isAi: seat.isAi,
      aiPersonality: seat.personality,
      isConnected: seat.isConnected,
      cardCount: (this.hands[seat.id] || []).length,
      isTouchingTable: seat.isTouching,
      shurikenVote: seat.vote,
      focusTension: seat.focusTension,
      avatarColorHex: seat.colorHex
    };
  };

  function newSeat(id, name, isHost, isAi, personality, colorHex) {
    return {
      id: id,
      name: name,
      isHost: isHost,
      isAi: isAi,
      personality: personality,
      colorHex: colorHex,
      isConnected: true,
      isTouching: false,
      vote: 'PENDING',
      focusTension: 0
    };
  }

  function resetTransientState(seat) {
    seat.isTouching = false;
    seat.vote = 'PENDING';
    seat.focusTension = 0;
  }

  function sanitizeName(raw, fallback) {
    var clean = String(raw).trim().replace(/\s+/g, ' ').slice(0, MAX_NAME_LENGTH);
    return clean.trim() ? clean : fallback;
  }

  function byNumber(a, b) { return a - b; }

  function deepCopy(value) { return JSON.parse(JSON.stringify(value)); }

  return {
    Engine: Engine,
    AiCoordinator: AiCoordinator,
    Rules: Rules,
    Personalities: Personalities,
    AI: AI,
    baseWaitMs: baseWaitMs,
    estimatedStepsCounted: estimatedStepsCounted,
    createRandom: createRandom,
    HIDDEN_CARD_VALUE: HIDDEN_CARD_VALUE,
    BLIND_REVEAL_INTERVAL_MS: BLIND_REVEAL_INTERVAL_MS,
    MAX_QUESTION_MESSAGE_LENGTH: MAX_QUESTION_MESSAGE_LENGTH
  };
});
