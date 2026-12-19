(function (root, factory) {
  const logic = factory();
  if (typeof module === 'object' && module.exports) module.exports = logic;
  if (root) root.PanelLogic = logic;
})(typeof window === 'undefined' ? null : window, function () {
  'use strict';
  const TRIP_GAP_MS = 15 * 60 * 1000;
  const TRIP_BIN_MS = 20000;
  const MAX_TRIP_AGE_MS = 30 * 24 * 60 * 60 * 1000;
  const CLOCK_DRIFT_LIMIT_MS = 2 * 60 * 1000;

  function createPlaybackState(initial, timeoutMs = 2500) {
    let confirmed = Boolean(initial);
    let pending = [];
    function current(now) {
      if (pending.length && now - pending[pending.length - 1].time >= timeoutMs) pending = [];
      return pending.length ? pending[pending.length - 1].playing : confirmed;
    }
    return {
      current,
      toggle(now) {
        const playing = !current(now);
        pending.push({ playing, time: now });
        return playing;
      },
      confirm(playing, now) {
        confirmed = Boolean(playing);
        if (pending.length && pending[0].playing === confirmed) pending.shift();
        return current(now);
      },
      reset(playing) { confirmed = Boolean(playing); pending = []; }
    };
  }

  // Первым грузится то, что окажется на экране: текст, если он открыт или обложка выключена, иначе обложка.
  function mediaOrder({ artworkEnabled, lyricsEnabled, lyricsOpen }) {
    if (!artworkEnabled) return lyricsEnabled ? ['lyrics'] : [];
    if (!lyricsEnabled) return ['art'];
    return lyricsOpen ? ['lyrics', 'art'] : ['art', 'lyrics'];
  }

  function isDoubleTap(previous, tap) {
    if (!previous) return false;
    const elapsed = tap.time - previous.time;
    return elapsed >= 0 && elapsed <= 400 && Math.hypot(tap.x - previous.x, tap.y - previous.y) <= 32;
  }

  // Свайп «назад» решается по первым 12 px: вертикальное движение отдаём прокрутке листа,
  // движение влево не наше, поэтому жест отменяется и больше не перехватывается
  function backSwipeIntent(dx, dy) {
    if (Math.abs(dx) < 12 && Math.abs(dy) < 12) return null;
    return dx > 0 && dx > Math.abs(dy) * 1.5 ? 'back' : 'cancel';
  }

  function backSwipeCommits(dx, velocity, width) {
    return dx > Math.min(120, width / 3) || (dx > 40 && velocity > 0.45);
  }

  // Прошивка отдаёт уровень HFP 0–5 (иногда 0–9 или проценты): точного процента из него не получить,
  // поэтому панель показывает только уровень из пяти делений
  function batteryLevel(raw) {
    const text = String(raw).trim();
    if (!/^\d{1,3}%?$/.test(text)) return null;
    const value = parseInt(text, 10);
    if (value > 100) return null;
    if (text.endsWith('%') || value >= 10) return Math.ceil(value / 20);
    if (value <= 5) return value;
    return Math.ceil((value + 1) / 2);
  }

  function connectedPhoneName(original, devices, aliases) {
    if (!original) return null;
    const all = Array.from(devices);
    if (!all.length) {
      // список сопряжённых ещё не пришёл: узнаём устройство по имени, сохранённому вместе с прозвищем
      const known = Array.from(aliases.values()).filter(alias => alias && alias.original === original && alias.alias);
      return known.length === 1 ? known[0].alias : original;
    }
    const matches = all.filter(device => device && device.name === original);
    if (matches.length !== 1) return original;
    const alias = aliases.get(String(matches[0].addr).toUpperCase());
    return alias && alias.alias ? alias.alias : original;
  }

  function classifyTrackGesture(dx, dy, durationMs) {
    if (Math.abs(dx) > 60 && Math.abs(dx) > Math.abs(dy) * 1.5) return dx < 0 ? 'next' : 'previous';
    if (Math.abs(dx) < 20 && Math.abs(dy) < 20 && durationMs >= 0 && durationMs < 350) return 'tap';
    return null;
  }

  // При запуске ID3 может прийти раньше первого состояния телефона. После разрыва
  // связи запоздалые данные нельзя переносить на следующий телефон.
  function phonePatch(patch, connected) {
    if (patch.fyt === false) patch = { ...patch, phoneConnected: false, source: null };
    if (('phoneConnected' in patch ? patch.phoneConnected : connected) !== false) return patch;
    const next = { ...patch };
    for (const key of ['title', 'artist', 'album', 'durationSec', 'positionSec', 'playing', 'phoneName', 'batteryRaw']) delete next[key];
    return next;
  }

  function metadataValue(previous, incoming, active) {
    const value = typeof incoming === 'string' ? incoming.trim() : '';
    return value || (active ? previous : '');
  }

  function parseLyrics(value) {
    if (typeof value !== 'string') return [];
    const lines = [];
    for (const line of value.split(/\r?\n/)) {
      const stamps = [...line.matchAll(/\[(\d{1,3}):(\d{2})(?:[.:](\d{1,3}))?\]/g)];
      const text = line.replace(/\[(\d{1,3}):(\d{2})(?:[.:](\d{1,3}))?\]/g, '').trim();
      if (!text) continue;
      for (const stamp of stamps) {
        const seconds = Number(stamp[2]);
        if (seconds >= 60) continue;
        lines.push({ time: Number(stamp[1]) * 60 + seconds + Number('0.' + (stamp[3] || '0')), text });
      }
    }
    return lines.sort((a, b) => a.time - b.time);
  }

  function lyricIndex(lines, seconds) {
    let lo = 0, hi = lines.length;
    while (lo < hi) { const mid = (lo + hi) >>> 1; if (lines[mid].time <= seconds) lo = mid + 1; else hi = mid; }
    return lo - 1;
  }

  // Те же правила, что в MediaLookup.kt: телефон и базы по-разному пишут одно и то же
  function normalizeMedia(value) {
    return String(value).toLowerCase()
      .replace(/\s*[(\[][^)\]]*[)\]]/g, '')
      .replace(/\s+-\s+.*(remaster|version|edit|mix|live|mono|stereo|demo|slowed|sped up).*$/, '')
      .replace(/\s+(feat\.?|ft\.?|featuring)\s+.*$/, '')
      .replace(/ё/g, 'е')
      .replace(/[^\p{L}\p{N}]+/gu, ' ')
      .trim();
  }

  // некоторые загрузчики пишут в название «Исполнитель - Песня»
  function matchesTitle(found, wanted, artist = '') {
    const value = normalizeMedia(found);
    return value !== '' && (value === normalizeMedia(wanted) || value === normalizeMedia(`${artist} - ${wanted}`));
  }

  // точная фраза в запросе MusicBrainz не находит «See You Again (feat. Kali Uchis)», а «See You Again» находит
  function searchTitle(value) {
    const clean = String(value).replace(/\s*[(\[][^)\]]*[)\]]/g, '').replace(/\s+(feat\.?|ft\.?|featuring)\s+.*$/i, '').trim();
    return clean || String(value);
  }

  function matchesArtist(found, wanted) {
    const parts = value => String(value).split(/\s*(?:,|&|;|\/|\s+(?:feat\.?|ft\.?|featuring|x|and|и)\s+)\s*/i).map(normalizeMedia).filter(Boolean);
    const a = parts(found), b = parts(wanted);
    return a.length > 0 && b.length > 0 && (b.includes(a[0]) || a.includes(b[0]));
  }

  function newTrip(start) {
    return { start, binMs: TRIP_BIN_MS, bins: [], offAt: null, rest: null, charging: null, chargingSeen: false, activeMs: 0, activeFrom: null };
  }

  function validBin(bin) {
    return Array.isArray(bin) && bin.length >= 4 && bin.slice(0, 4).every(Number.isFinite);
  }
  function recoverRecentTrip(stored, now) {
    const recent = stored.bins.filter(bin => validBin(bin) && bin[0] >= now - TRIP_GAP_MS && bin[0] <= now);
    const trip = newTrip(recent.length ? recent[0][0] : now);
    trip.bins = recent.map(bin => bin.slice(0, 7));
    return trip;
  }

  function restoreTrip(stored, now) {
    if (!stored || !Number.isFinite(stored.start) || !Array.isArray(stored.bins) || !Number.isFinite(stored.binMs) || stored.binMs <= 0) return newTrip(now);
    // испорченный или старый бин ломал бы каждую отрисовку напряжения до очистки хранилища
    const trip = { ...stored, bins: stored.bins.filter(validBin) };
    if (!Number.isFinite(trip.rest)) trip.rest = null;
    if (!Number.isFinite(trip.charging)) trip.charging = null;
    trip.chargingSeen = trip.chargingSeen === true || trip.charging !== null;
    if (!Number.isFinite(trip.offAt)) trip.offAt = null;
    if (trip.start > now + CLOCK_DRIFT_LIMIT_MS || now - trip.start > MAX_TRIP_AGE_MS ||
        (Number.isFinite(trip.activeMs) && trip.activeMs > MAX_TRIP_AGE_MS) ||
        (Number.isFinite(trip.activeFrom) && (trip.activeFrom > now + CLOCK_DRIFT_LIMIT_MS || now - trip.activeFrom > MAX_TRIP_AGE_MS))) return recoverRecentTrip(trip, now);
    if (!Number.isFinite(trip.activeMs) || trip.activeMs < 0) {
      trip.activeMs = trip.offAt ? Math.max(0, trip.offAt - trip.start) : 0;
      trip.activeFrom = trip.offAt ? null : trip.start;
    }
    if (!Number.isFinite(trip.activeFrom)) trip.activeFrom = null;
    return trip;
  }

  function updateAcc(trip, on, now) {
    if (on) {
      if (trip.offAt && now - trip.offAt >= TRIP_GAP_MS) trip = newTrip(now);
      trip.offAt = null;
      if (trip.activeFrom === null) trip.activeFrom = now;
    } else {
      if (trip.activeFrom !== null) {
        trip.activeMs += Math.max(0, now - trip.activeFrom);
        trip.activeFrom = null;
      }
      if (!trip.offAt) trip.offAt = now;
    }
    return trip;
  }

  function reconcileTripClock(trip, previousWall, previousMono, nowWall, nowMono) {
    const drift = (nowWall - previousWall) - (nowMono - previousMono);
    if (!Number.isFinite(drift) || nowMono < previousMono || Math.abs(drift) < CLOCK_DRIFT_LIMIT_MS) return false;
    trip.start += drift;
    if (Number.isFinite(trip.activeFrom)) trip.activeFrom += drift;
    if (Number.isFinite(trip.offAt)) trip.offAt += drift;
    for (const bin of trip.bins) if (Array.isArray(bin) && Number.isFinite(bin[0])) {
      bin[0] += drift;
      for (const index of [4, 5, 6]) if (Number.isFinite(bin[index])) bin[index] += drift;
    }
    return true;
  }

  function tripDuration(trip, now) {
    return trip.activeMs + (trip.activeFrom === null ? 0 : Math.max(0, now - trip.activeFrom));
  }

  function voltageChartWidth(viewport, start, end, windowMs = 3600000) {
    const span = Math.max(60000, end - start);
    return viewport * Math.max(1, span / Math.max(60000, windowMs));
  }

  function voltageZoom(width, viewport, scroll, ratio, anchor, center, maxWidth) {
    const next = Math.max(viewport, Math.min(maxWidth, width * ratio));
    return { width: next, scroll: Math.max(0, Math.min(next - viewport, (scroll + anchor) / width * next - center)) };
  }

  function createVoltageGesture(callbacks, schedule = setTimeout, unschedule = clearTimeout) {
    const pointers = new Map();
    let phase = 'idle', timer = null, origin = null, pinch = null;
    const stopTimer = () => { if (timer !== null) unschedule(timer); timer = null; };
    function pinchInfo() {
      const [a, b] = [...pointers.values()];
      return { distance: Math.max(24, Math.hypot(a.x - b.x, a.y - b.y)), center: (a.x + b.x) / 2 };
    }
    return {
      down(id, x, y) {
        pointers.set(id, { x, y });
        stopTimer();
        if (pointers.size === 1) {
          origin = { x, y }; phase = 'pending';
          timer = schedule(() => {
            timer = null;
            if (phase !== 'pending' || pointers.size !== 1) return;
            phase = 'inspect';
            const point = pointers.values().next().value;
            callbacks.inspect(point.x, point.y);
          }, 220);
        } else if (pointers.size === 2) {
          callbacks.release(); phase = 'pinch'; pinch = pinchInfo();
          callbacks.pinchStart(pinch.center);
        } else { callbacks.release(); phase = 'blocked'; }
      },
      move(id, x, y) {
        if (!pointers.has(id)) return;
        pointers.set(id, { x, y });
        if (phase === 'pinch' && pointers.size === 2) {
          const next = pinchInfo();
          callbacks.pinch(next.distance / pinch.distance, next.center);
        } else if (pointers.size === 1) {
          const dx = x - origin.x, dy = y - origin.y;
          if (phase === 'pending' && Math.hypot(dx, dy) > 8) {
            stopTimer(); phase = Math.abs(dx) > Math.abs(dy) ? 'pan-x' : 'pan-y';
            callbacks.panStart();
          }
          if (phase === 'inspect') callbacks.inspect(x, y);
          else if (phase === 'pan-x' || phase === 'pan-y') callbacks.pan(dx, dy, phase === 'pan-x');
        }
      },
      up(id) {
        if (!pointers.delete(id)) return;
        stopTimer(); callbacks.release();
        phase = pointers.size ? 'blocked' : 'idle';
      },
      reset() { stopTimer(); pointers.clear(); phase = 'idle'; callbacks.release(); }
    };
  }

  function voltageSample(bins, time, end, binMs) {
    if (!bins.length) return null;
    let lo = 0, hi = bins.length;
    while (lo < hi) { const mid = (lo + hi) >>> 1; if (bins[mid][0] <= time) lo = mid + 1; else hi = mid; }
    const index = Math.max(0, lo - 1), bin = bins[index];
    return { index, start: bin[0], end: Math.min(end, index + 1 < bins.length ? bins[index + 1][0] : bin[0] + binMs),
      value: bin[3], min: bin[1], max: bin[2], sampledAt: Number.isFinite(bin[4]) ? bin[4] : null };
  }

  function voltagePeak(bins, time, end, binMs, requestedValue) {
    const sample = voltageSample(bins, time, end, binMs);
    if (!sample) return null;
    const bin = bins[sample.index];
    const candidates = [[sample.value, sample.sampledAt], [sample.min, bin[5]], [sample.max, bin[6]]];
    const [value, stamp] = candidates.reduce((a, b) => Math.abs(a[0] - requestedValue) <= Math.abs(b[0] - requestedValue) ? a : b);
    return { ...sample, value, sampledAt: Number.isFinite(stamp) ? stamp : null };
  }

  return { mediaOrder, isDoubleTap, backSwipeIntent, backSwipeCommits, createPlaybackState, batteryLevel, connectedPhoneName, classifyTrackGesture, phonePatch, metadataValue, parseLyrics, lyricIndex, matchesTitle, matchesArtist, searchTitle, newTrip, restoreTrip, updateAcc, reconcileTripClock, tripDuration, voltageChartWidth, voltageZoom, createVoltageGesture, voltageSample, voltagePeak, TRIP_GAP_MS, TRIP_BIN_MS };
});
