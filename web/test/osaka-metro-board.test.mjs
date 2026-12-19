import assert from 'node:assert/strict';
import test from 'node:test';
import { readFile } from 'node:fs/promises';
import { approachOf, APPROACH_FRAMES, handsOf, kanaOf, lineColor, messageOf, noticeOf, onStretch, stationOf, stripOf } from '../screens/osaka-metro-lcd/board.js';

const data = { line: { letter: 'C', color: '#0a9e6dff' }, stations: [{ name: 'コスモスクエア', en: 'Cosmosquare', number: '10' }] };

test('the destination is read in kana, spelled in English with its numbered badge', () => {
  const names = { コスモスクエア: { kanji: 'コスモスクエア', kana: 'こすもすくえあ', en: 'Cosmosquare' } };
  assert.equal(kanaOf(names, 'コスモスクエア'), 'こすもすくえあ');
  assert.equal(kanaOf(names, '本町'), null);
  assert.equal(kanaOf(null, '本町'), null);
  const spell = stationOf(data, 'コスモスクエア');
  assert.deepEqual([spell.plain, spell.number], ['Cosmosquare', 'C10']);
  assert.equal(lineColor(data), '#0a9e6d');
  assert.equal(lineColor({}), '#0aa57e');
});

test('the clock hands creep with the seconds and the minutes', () => {
  assert.deepEqual(handsOf({ hour: 3, minute: 0, second: 0 }), { hour: 90, minute: 0 });
  assert.deepEqual(handsOf({ hour: 15, minute: 30, second: 30 }), { hour: 105, minute: 183 });
  assert.deepEqual(handsOf(null), { hour: 0, minute: 0 });
});

test('the strip lists the stations to pass, this one last, and the train is on a box or between two', () => {
  const approach = approachOf(data, { approach: { stations: ['谷町四丁目', '森ノ宮'], position: 1.5 } });
  const strip = stripOf(approach, { ja: '堺筋本町' });
  assert.deepEqual(strip.slots.map(slot => slot.ja), ['森ノ宮', '谷町四丁目', '堺筋本町']);
  assert.equal(strip.slots[2].here, true);
  // 1.5: between 森ノ宮 and 谷町四丁目, so the arrow in front of box 1
  assert.deepEqual([0, 1, 2].map(index => onStretch(strip, index)), [false, true, false]);
  assert.equal(stripOf(null, { ja: '堺筋本町' }), null);
  const inStation = stripOf(approachOf(data, { approach: { stations: ['谷町四丁目'], position: 1 } }), { ja: '堺筋本町' });
  assert.equal(inStation.at, 0);
  assert.equal([0, 1].some(index => onStretch(inStation, index)), false);
});

test('notices come from the train: arriving, then leaving', () => {
  assert.equal(noticeOf({ entries: [{ arriving: true }] }), 'arriving');
  assert.equal(noticeOf({ entries: [{ standing: true, leaving: true }] }), 'leaving');
  assert.equal(noticeOf({ entries: [{}] }), null);
});

test('the bottom notice says a train is cancelled or late, else where it stops', () => {
  assert.match(messageOf({ state: 'cancelled', time: '9:19', destination: '本町' }, { ja: '' }), /運転を見合わせ/);
  assert.match(messageOf({ state: 'delayed', destination: '本町' }, { ja: '' }), /遅れ/);
  assert.equal(messageOf({ state: 'scheduled' }, { ja: '本町・阿波座' }), 'この電車は、本町、阿波座に停まります。');
  assert.equal(messageOf({ state: 'scheduled' }, { ja: '' }), null);
  assert.equal(messageOf(null, null), null);
});

test('the train rushing at the platform has six one-second frames, each nearer than the last', () => {
  assert.equal(APPROACH_FRAMES.length, 6);
  assert.deepEqual(APPROACH_FRAMES.map(frame => frame.width), [...APPROACH_FRAMES.map(frame => frame.width)].sort((a, b) => a - b));
  const css = readFile(new URL('../screens/osaka-metro-lcd/style.css', import.meta.url), 'utf8');
  return css.then(text => {
    // every second of the 6 s cycle shows exactly one frame; the blinking parts swap every second of a 2 s cycle
    for (let index = 1; index <= 6; index++) assert.match(text, new RegExp(`\\.f${index} \\{ animation: frame-${index} 6s step-end infinite`));
    assert.match(text, /animation: blink-a 2s step-end infinite/);
    assert.match(text, /animation: blink-b 2s step-end infinite/);
    assert.match(text, /@keyframes blink-a \{ 0% \{ opacity: 1; \} 50% \{ opacity: 0; \} \}/);
    assert.match(text, /@keyframes blink-b \{ 0% \{ opacity: 0; \} 50% \{ opacity: 1; \} \}/);
  });
});

test('the line under each notice rotates English, Chinese and Korean every two blinks, drawn as outlines', async () => {
  const { NOTICE_LANGUAGES, NOTICE_ENGLISH } = await import('../screens/osaka-metro-lcd/board.js');
  const { NOTICE_LINES } = await import('../screens/osaka-metro-lcd/notice-lines.js');
  assert.deepEqual(NOTICE_LANGUAGES, ['en', 'zh', 'ko']);
  for (const kind of ['arriving', 'leaving']) {
    assert.ok(NOTICE_ENGLISH[kind]);
    for (const lang of ['zh', 'ko']) assert.match(NOTICE_LINES[kind][lang].d, /^M/);
  }
  const text = await readFile(new URL('../screens/osaka-metro-lcd/style.css', import.meta.url), 'utf8');
  for (const index of [1, 2, 3]) assert.match(text, new RegExp(`\\.l${index} \\{ animation: lang-${index} 12s step-end infinite`));
  assert.match(text, /@keyframes lang-2 \{ 0% \{ opacity: 0; \} 33\.3333% \{ opacity: 1; \} 66\.6667% \{ opacity: 0; \} \}/);
});
