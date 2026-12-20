// Media time comes from HTMLAudioElement. This module never reads a clock or the DOM.
export class LyricTimeline {
  constructor(lines, advanceMs = 400, holdMs = 800) {
    this.lines = lines;
    this.frames = [];
    const events = [];
    lines.forEach((line, i) => {
      if (!Number.isFinite(line.timeMs) || !Number.isFinite(line.endMs) || line.endMs <= line.timeMs) return;
      const visualStart = Math.max(0, line.timeMs - advanceMs);
      const nextEntry = lines.reduce((best, next) => {
        const t = Number.isFinite(next.timeMs) ? Math.max(0, next.timeMs - advanceMs) : Infinity;
        return next.groupId !== line.groupId && t > visualStart ? Math.min(best, t) : best;
      }, Infinity);
      const interval = (start, end, track) => {
        if (end <= start) return;
        events.push({ t: start, i, track, start: true }, { t: end, i, track, start: false });
      };
      interval(line.timeMs, line.endMs, 0);
      interval(visualStart, line.endMs, 1);
      interval(line.endMs, Math.min(nextEntry, line.endMs + holdMs), 2);
    });
    events.sort((a, b) => a.t - b.t || Number(a.start) - Number(b.start) || a.i - b.i);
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
  if (!Number.isFinite(fromMs) || !Number.isFinite(untilMs) || untilMs <= fromMs) return widths.map(() => null);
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
