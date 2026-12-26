import test from 'node:test';
import assert from 'node:assert/strict';
import { LyricTimeline, sweepFractions, ActiveVocalSweepScheduler, computeInterludes } from '../../app/src/main/assets/web_player/lyric-timeline.mjs';

const lines = [
  {id:'p:0:v:0',groupId:'p:0',role:'primary',timeMs:1000,endMs:4000},
  {id:'p:0:v:1',groupId:'p:0',role:'background',timeMs:2000,endMs:3000},
];

test('same Kotlin/HTML media-time matrix and half-open boundaries', () => {
  const timeline = new LyricTimeline(lines);
  assert.deepEqual([1500,2500,3500,4500].map(ms => timeline.frameAt(ms).singing), [[0],[0,1],[0],[]]);
  assert.deepEqual(timeline.frameAt(3000).singing,[0]);
  assert.equal(timeline.frameAt(4500).focus,0);
  assert.deepEqual(timeline.frameAt(2500),timeline.frameAt(2500));
  assert.deepEqual(timeline.frameAt(1500).singing,[0]);
});

test('absolute random seeks match independent interval scan, including 80ms overlaps', () => {
  const source = Array.from({length:120},(_,i) => ({id:String(i),groupId:String(i),role:i%3?'primary':'background',timeMs:i*500,endMs:i*500+580}));
  const timeline = new LyricTimeline(source);
  for (let ms=0;ms<61000;ms+=37) {
    assert.deepEqual(timeline.frameAt(ms).singing,source.flatMap((v,i) => ms>=v.timeMs && ms<v.endMs?[i]:[]));
  }
});

test('sweep follows visual distance, preserves pauses, zero-duration instant reveal, and nullable timing', () => {
  assert.deepEqual(sweepFractions(100,500,300,[10,30]),[1,1/3]);
  assert.deepEqual(sweepFractions(100,500,0,[10,30]),[0,0]);
  assert.deepEqual(sweepFractions(null,500,300,[10,30]),[null,null]);
  assert.deepEqual(sweepFractions(100,500,600,[10,30]),[1,1]);
  assert.deepEqual(sweepFractions(18000,18000,17999,[10,20]),[0,0]);
  assert.deepEqual(sweepFractions(18000,18000,18000,[10,20]),[1,1]);
  assert.deepEqual(sweepFractions(18000,18000,20500,[10,20]),[1,1]);
});

test('active vocal scheduler updates only illuminated plus just-exited vocals on forward frames', () => {
  const scheduler = new ActiveVocalSweepScheduler();
  assert.deepEqual(scheduler.selectVocalsToUpdate([0], 1200), [0]);
  assert.deepEqual(scheduler.selectVocalsToUpdate([0], 1250), [0]);
  assert.deepEqual(scheduler.selectVocalsToUpdate([0, 1], 2100).sort((a, b) => a - b), [0, 1]);
  // Vocal 1 exits illuminated: updated once on transition, then dropped on steady frame
  assert.deepEqual(scheduler.selectVocalsToUpdate([0], 3900).sort((a, b) => a - b), [0, 1]);
  assert.deepEqual(scheduler.selectVocalsToUpdate([0], 3950), [0]);
});

test('active vocal scheduler resets all previously touched vocals on backward seek', () => {
  const scheduler = new ActiveVocalSweepScheduler();
  scheduler.selectVocalsToUpdate([0], 1000);
  scheduler.selectVocalsToUpdate([1], 5000);
  scheduler.selectVocalsToUpdate([2], 9000);
  // Seek backward from 9000ms to 1200ms: vocals 0, 1, 2 must all be updated to clear stale highlights
  const resetIndices = scheduler.selectVocalsToUpdate([0], 1200).sort((a, b) => a - b);
  assert.deepEqual(resetIndices, [0, 1, 2]);
  // Next forward frame only updates active vocal 0 again
  assert.deepEqual(scheduler.selectVocalsToUpdate([0], 1250), [0]);
});

test('custom LineHoldPolicy overrides default 800ms cross-group hold without affecting singing', () => {
  const twoGroups = [
    {id:'g0:v0',groupId:'g0',role:'primary',timeMs:1000,endMs:2000},
    {id:'g1:v0',groupId:'g1',role:'primary',timeMs:5000,endMs:6000},
  ];
  const defaultTl = new LyricTimeline(twoGroups);
  assert.deepEqual(defaultTl.frameAt(2500).held, [0]);
  assert.deepEqual(defaultTl.frameAt(2900).held, []);

  // Custom zero-hold policy dims immediately at singing end
  const noHoldTl = new LyricTimeline(twoGroups, 400, (_idx, _line, endMs) => endMs);
  assert.deepEqual(noHoldTl.frameAt(1500).singing, [0]);
  assert.deepEqual(noHoldTl.frameAt(2000).held, []);
  assert.deepEqual(noHoldTl.frameAt(2500).held, []);

  // Custom 1500ms hold policy extends held window cleanly
  const longHoldTl = new LyricTimeline(twoGroups, 400, (_idx, _line, endMs) => endMs + 1500);
  assert.deepEqual(longHoldTl.frameAt(3200).held, [0]);
  assert.deepEqual(longHoldTl.frameAt(3600).held, []);
});

test('numeric holdMs supports 0, -1 until next line, and real interlude clipping', () => {
  const shortGap = [
    {id:'g0:v0',groupId:'g0',role:'primary',timeMs:1000,endMs:2000,text:'Line 1'},
    {id:'g1:v0',groupId:'g1',role:'primary',timeMs:5000,endMs:6000,text:'Line 2'},
  ];
  const zeroHold = new LyricTimeline(shortGap, 400, 0);
  assert.deepEqual(zeroHold.frameAt(2000).held, []);

  const infiniteHold = new LyricTimeline(shortGap, 400, -1);
  assert.deepEqual(infiniteHold.frameAt(3500).held, [0]);
  assert.deepEqual(infiniteHold.frameAt(4599).held, [0]);
  assert.deepEqual(infiniteHold.frameAt(4600).held, []);
  assert.deepEqual(infiniteHold.frameAt(4600).visual, [1]);
  // Final line stays held to the end
  assert.deepEqual(infiniteHold.frameAt(25000).held, [1]);

  const withInterlude = [
    {id:'g0:v0',groupId:'g0',role:'primary',timeMs:1000,endMs:3000,text:'Before'},
    {id:'g1:v0',groupId:'g1',role:'primary',timeMs:11000,endMs:13000,text:'After'},
  ];
  assert.deepEqual(computeInterludes(withInterlude), [{ startMs: 3000, endMs: 11000, nextLineIndex: 1 }]);
  for (const holdMs of [800, -1]) {
    const tl = new LyricTimeline(withInterlude, 400, holdMs);
    assert.deepEqual(tl.frameAt(3000).held, []);
    assert.deepEqual(tl.frameAt(3000).singing, []);
  }

  const withBlank = [
    {id:'g0:v0',groupId:'g0',role:'primary',timeMs:1000,endMs:2000,text:'Line 1'},
    {id:'g1:v0',groupId:'g1',role:'primary',timeMs:2200,endMs:3000,text:'   '},
    {id:'g2:v0',groupId:'g2',role:'primary',timeMs:5000,endMs:6000,text:'Line 2'},
  ];
  const blankTl = new LyricTimeline(withBlank, 400, -1);
  assert.deepEqual(blankTl.frameAt(2500).singing, []);
  assert.deepEqual(blankTl.frameAt(2500).held, [0]);
});
