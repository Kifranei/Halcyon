// Media time comes from HTMLAudioElement. This module never reads a clock or the DOM.
export const INTERLUDE_MIN_GAP_MS = 7000;

function isBlankLineText(line) {
  return line?.text != null && !String(line.text).trim();
}

export function computeInterludes(lines, minGapMs = INTERLUDE_MIN_GAP_MS) {
  if (!Array.isArray(lines) || !lines.length) return [];
  const intervals = [];
  for (let index = 0; index < lines.length; index++) {
    const line = lines[index];
    if (!Number.isFinite(line?.timeMs) || !Number.isFinite(line?.endMs) || isBlankLineText(line)) continue;
    const start = line.timeMs;
    const end = Math.max(start + 1, line.endMs);
    intervals.push({ start, end, index });
  }
  intervals.sort((a, b) => a.start - b.start || a.index - b.index);
  const result = [];
  let coveredUntil = 0;
  for (const { start, end, index } of intervals) {
    if (start - coveredUntil >= minGapMs) {
      result.push({ startMs: coveredUntil, endMs: start, nextLineIndex: index });
    }
    coveredUntil = Math.max(coveredUntil, end);
  }
  return result;
}

export function defaultCrossGroupHoldPolicy(holdMs = 800, interludeStarts = []) {
  const validInterludeStarts = Array.isArray(interludeStarts)
    ? interludeStarts.filter(Number.isFinite)
    : [];
  return (lineIndex, line, lineEndMs, lines, visualStarts) => {
    if (holdMs === 0) return lineEndMs;
    const visualStart = visualStarts[lineIndex];
    let nextEntry = Infinity;
    for (let other = 0; other < lines.length; other++) {
      if (other === lineIndex) continue;
      const candidate = lines[other];
      if (!Number.isFinite(candidate?.timeMs) || !Number.isFinite(candidate?.endMs) || candidate.endMs <= candidate.timeMs) continue;
      if (isBlankLineText(candidate)) continue;
      const t = visualStarts[other];
      if (t <= visualStart) continue;
      if (!line.groupId || candidate.groupId !== line.groupId) {
        if (t < nextEntry) nextEntry = t;
      }
    }
    let nextInterlude = Infinity;
    for (const startMs of validInterludeStarts) {
      if (startMs >= lineEndMs) {
        nextInterlude = startMs;
        break;
      }
    }
    const cap = Math.min(nextEntry, nextInterlude);
    if (holdMs < 0) return cap;
    return Math.min(cap, lineEndMs + holdMs);
  };
}

export class LyricTimeline {
  constructor(lines, advanceMs = 400, holdMsOrPolicy = 800, interludeStarts = null) {
    this.lines = lines;
    this.advanceMs = advanceMs;
    if (typeof holdMsOrPolicy === 'function') {
      this.holdPolicy = holdMsOrPolicy;
    } else {
      const normalizedHoldMs = Number.isFinite(holdMsOrPolicy) ? holdMsOrPolicy : 800;
      const starts = Array.isArray(interludeStarts)
        ? interludeStarts
        : computeInterludes(lines).map(item => item.startMs);
      this.holdPolicy = defaultCrossGroupHoldPolicy(normalizedHoldMs, starts);
    }
    this.frames = [];
    const visualStarts = lines.map(line =>
      Number.isFinite(line.timeMs) ? Math.max(0, line.timeMs - advanceMs) : Infinity
    );
    const events = [];
    lines.forEach((line, i) => {
      if (!Number.isFinite(line.timeMs) || !Number.isFinite(line.endMs) || line.endMs <= line.timeMs || isBlankLineText(line)) return;
      const visualStart = visualStarts[i];
      const holdUntil = this.holdPolicy(i, line, line.endMs, lines, visualStarts);
      const interval = (start, end, track) => {
        if (end <= start) return;
        events.push({ t: start, i, track, start: true }, { t: end, i, track, start: false });
      };
      interval(line.timeMs, line.endMs, 0);
      interval(visualStart, line.endMs, 1);
      interval(line.endMs, holdUntil, 2);
    });
    events.sort((a, b) => (a.t === b.t ? 0 : a.t < b.t ? -1 : 1) || Number(a.start) - Number(b.start) || a.i - b.i);
    const sets = [new Set(), new Set(), new Set()];
    let lastFocus = -1;
    for (let cursor = 0; cursor < events.length;) {
      const t = events[cursor].t;
      while (cursor < events.length && events[cursor].t === t) {
        const event = events[cursor++];
        if (event.start) sets[event.track].add(event.i); else sets[event.track].delete(event.i);
      }
      const current = this.focus([...sets[0]]);
      if (current >= 0) lastFocus = current;
      this.frames.push({ t, singing: [...sets[0]], visual: [...sets[1]], held: [...sets[2]], focus: lastFocus });
    }
    this.empty = { t: -Infinity, singing: [], visual: [], held: [], focus: -1 };
  }
  focus(indices) {
    return indices.reduce((best, index) => {
      if (best < 0) return index;
      const a = this.lines[best], b = this.lines[index];
      const primary = line => line.role === 'background' ? 0 : 1;
      return primary(b) > primary(a) || primary(a) === primary(b) &&
        (b.timeMs > a.timeMs || b.timeMs === a.timeMs && index > best) ? index : best;
    }, -1);
  }
  frameAt(ms) {
    let low = 0, high = this.frames.length;
    while (low < high) {
      const mid = (low + high) >>> 1;
      if (this.frames[mid].t <= ms) low = mid + 1; else high = mid;
    }
    return this.frames[low - 1] || this.empty;
  }
}

export function sweepFractions(fromMs, untilMs, nowMs, widths) {
  if (!Number.isFinite(fromMs) || !Number.isFinite(untilMs) || untilMs < fromMs) return widths.map(() => null);
  if (untilMs === fromMs) {
    const lit = nowMs >= fromMs ? 1 : 0;
    return widths.map(() => lit);
  }
  const distance = widths.reduce((a, b) => a + Math.max(0, b), 0) || 1;
  const traveled = Math.max(0, Math.min(1, (nowMs - fromMs) / (untilMs - fromMs))) * distance;
  let before = 0;
  return widths.map(width => {
    const w = Math.max(0, width);
    const fraction = w > 0 ? Math.max(0, Math.min(1, (traveled - before) / w)) : Number(nowMs >= untilMs);
    before += w;
    return fraction;
  });
}

/**
 * Tracks active (illuminated) and previously touched vocals so requestAnimationFrame only
 * updates glyphs for active + just-exited vocals on steady frames, while backward seeks
 * cleanly reset any previously swept vocals so no stale highlight remains.
 */
export class ActiveVocalSweepScheduler {
  constructor() {
    this.prevIlluminated = new Set();
    this.touchedVocals = new Set();
    this.lastMs = -Infinity;
  }

  reset() {
    this.prevIlluminated.clear();
    this.touchedVocals.clear();
    this.lastMs = -Infinity;
  }

  selectVocalsToUpdate(illuminated, nowMs) {
    const nextSet = new Set(illuminated);
    const toUpdate = new Set(nextSet);
    for (const idx of this.prevIlluminated) {
      if (!nextSet.has(idx)) toUpdate.add(idx);
    }
    const jumpedBackward = Number.isFinite(this.lastMs) && nowMs < this.lastMs;
    if (jumpedBackward) {
      for (const idx of this.touchedVocals) {
        toUpdate.add(idx);
      }
      this.touchedVocals = new Set(nextSet);
    } else {
      for (const idx of nextSet) {
        this.touchedVocals.add(idx);
      }
    }
    this.prevIlluminated = nextSet;
    this.lastMs = nowMs;
    return [...toUpdate];
  }
}
