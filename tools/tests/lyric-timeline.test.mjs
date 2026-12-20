import test from 'node:test';
import assert from 'node:assert/strict';
import { LyricTimeline, sweepFractions } from '../../app/src/main/assets/web_player/lyric-timeline.mjs';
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
test('sweep follows visual distance, preserves pauses and nullable timing', () => {
  assert.deepEqual(sweepFractions(100,500,300,[10,30]),[1,1/3]);
  assert.deepEqual(sweepFractions(100,500,0,[10,30]),[0,0]);
  assert.deepEqual(sweepFractions(null,500,300,[10,30]),[null,null]);
  assert.deepEqual(sweepFractions(100,500,600,[10,30]),[1,1]);
});
