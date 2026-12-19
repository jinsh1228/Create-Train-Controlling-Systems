import assert from 'node:assert/strict';
import test from 'node:test';
import { readFile } from 'node:fs/promises';
import { approachOf, bandColor, bandText, countOf, directionsOf, noticeOf, orderOf, stopsOf, trainName } from '../screens/nankai-lcd/board.js';

const data = { line: { letter: 'NK' }, stations: [{ name: '関西空港', en: 'Kansai-Airport', number: '32' }, { name: '堺', en: 'Sakai', number: '11' }],
  services: [{ name: '特急', en: 'Ltd. Exp.' }] };
const row = { service: '特急', destination: '関西空港', via: ['堺'] };

test('the band names the type and the numbered destination in English', () => {
  assert.equal(bandText(data, row), 'Ltd. Exp. for KANSAI-AIRPORT (NK32)');
  assert.equal(bandText({}, { service: '急行', destination: '和歌山市' }), 'Express for 和歌山市');
  assert.equal(bandText({}, row, { 関西空港: { en: 'Kansai Airport' } }), 'Ltd. Exp. for KANSAI AIRPORT');
});

test('white or grey type colours give way to the built-in band colour', () => {
  assert.equal(bandColor('特急', '#e60033ff'), '#e60033');
  assert.equal(bandColor('普通', '#ffffffff'), '#4f86c6');
  assert.equal(bandColor('急行', null), '#e8780c');
});

test('stops end at the destination, in English only when every stop has a name', () => {
  assert.deepEqual(stopsOf(data, row), { ja: '堺・関西空港', en: 'SAKAI(NK11) · KANSAI-AIRPORT(NK32)' });
  assert.equal(stopsOf(data, { ...row, via: ['泉佐野'] }).en, null);
});

test('directions come from the signage, else the first destinations', () => {
  assert.deepEqual(directionsOf({ direction: '和歌山市・関西空港方面', directionEn: 'for Wakayamashi, Kansai-Airport' }, []),
    [{ ja: '和歌山市方面', en: 'for WAKAYAMASHI' }, { ja: '関西空港方面', en: 'for KANSAI-AIRPORT' }]);
  assert.deepEqual(directionsOf(data, [row, { destination: '和歌山市' }]).map(d => d.ja), ['関西空港方面', '和歌山市方面']);
});

test('named trains drop their number; rows fit the panel height', () => {
  assert.equal(trainName('ラピートβ41号'), 'ラピートβ');
  assert.equal(trainName('Unnamed Train'), null);
  assert.equal(countOf(256, 22, 58, 32), 3);
  assert.equal(countOf(100, 22, 58, 32), 1);
});

test('order labels, the leaving notice and the approach strip', () => {
  assert.deepEqual([0, 1, 2, 3].map(i => orderOf(i)?.ja ?? null), ['先発', '次発', '次々発', null]);
  // a train due soon but not yet in does not say it is leaving
  assert.equal(noticeOf({ now: 1000, entries: [{ departureTick: 1500 }] }), null);
  assert.equal(noticeOf({ entries: [{ arriving: true }] }), 'arriving');
  assert.equal(noticeOf({ entries: [{ standing: true, leaving: true }] }), 'leaving');
  // standing while the arrival broadcast still plays, before the departure melody: no notice yet
  assert.equal(noticeOf({ entries: [{ standing: true, leaving: false }] }), null);
  assert.equal(noticeOf({ entries: [{ standing: true, leaving: true, cancelled: true }] }), null);
  const strip = approachOf(data, { approach: { stations: ['堺', '関西空港'], position: 1.5 } });
  assert.deepEqual(strip.stations.map(s => s.ja), ['関西空港', '堺']);
  assert.equal(strip.at, 0.5);
  assert.equal(approachOf(data, { approach: null }), null);
  assert.equal(countOf(256, 22, 54, 38), 3);
  assert.equal(countOf(256, 22, 54, 82), 2);
});

test('concourse rows follow the setting, else the panel height', async () => {
  const { rowsOf, remarksOf, stationOf } = await import('../screens/nankai-lcd/board.js');
  assert.equal(rowsOf({ rows: 12 }, 256), 12);
  assert.equal(rowsOf({ rows: 30 }, 256), 8);
  assert.equal(rowsOf({}, 512), 16);
  assert.equal(rowsOf({}, 2048), 20);
  const data = { line: { letter: 'NK' }, stations: [{ name: '和泉中央', en: 'Izumi-Chuo', number: 'sb06' }, { name: '堺東', number: '56' }] };
  assert.equal(stationOf(data, '和泉中央').number, 'SB06');
  assert.equal(stationOf(data, '堺東').number, 'NK56');
  const row = { service: '急行', destination: '堺東', via: ['和泉中央'] };
  assert.equal(remarksOf(data, row).ja, '和泉中央・堺東');
  assert.equal(remarksOf(data, { ...row, service: '各停' }).plain, true);
});

test('the approach strip blinks orange every second, with square corners', async () => {
  const css = await readFile(new URL('../screens/nankai-lcd/style.css', import.meta.url), 'utf8');
  assert.match(css, /\.swap-a \{ animation: blink-a 2s step-end infinite; \}/);
  assert.match(css, /\.swap-b, \.fill \{ animation: blink-b 2s step-end infinite; \}/);
  assert.match(css, /\.fill \{[^}]*background: #ffa217/);
  assert.doesNotMatch(css, /border-radius/);
  assert.doesNotMatch(css, /\.mark/);
  assert.doesNotMatch(css, /\.slot\.on \{ background: #ffd400/);
});
