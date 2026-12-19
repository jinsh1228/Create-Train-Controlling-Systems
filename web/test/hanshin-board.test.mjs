import test from 'node:test';
import assert from 'node:assert/strict';
import { destinationOf, directionColumns, groupsOf, minutesLate, noteOf, rowsPerGroup, serviceOf, spread, statusOf } from '../screens/hanshin-lcd/board.js';

const data = { line: { letter: 'HS' }, stations: [{ name: '大阪梅田', en: 'Osaka-Umeda', number: '01' }, { name: '山陽姫路', en: 'Sanyo-Himeji', number: 'SY43' }],
  services: [{ name: '直通特急', en: 'ltd.exp.' }] };
const row = (platform, fields = {}) => ({ platform, destination: '大阪梅田', service: '普通', via: [], state: 'scheduled', time: '17:40', scheduled: null, ...fields });

test('types take vivid colours, else the built-in box', () => {
  assert.deepEqual(serviceOf(data, '急行', '#e39a12ff'), { en: 'EXPRESS', color: '#e39a12', light: false, ink: null });
  assert.deepEqual(serviceOf(data, '普通', '#ffffffff'), { en: 'LOCAL', color: '#1d3fd1', light: false, ink: null });
  assert.equal(serviceOf(data, '山陽普通', null).light, true);
  assert.equal(serviceOf(data, '直通特急', null).en, 'LTD.EXP.');
  assert.equal(serviceOf(data, '謎', null).en, null);
  assert.equal(spread('普通'), '普　通');
  assert.equal(spread('直通特急'), '直通特急');
});

test('destinations carry their station number, another line marked', () => {
  assert.deepEqual(destinationOf(data, '大阪梅田'), { en: 'OSAKA-UMEDA', badge: { letters: 'HS', digits: '01', foreign: false } });
  assert.deepEqual(destinationOf(data, '山陽姫路').badge, { letters: 'SY', digits: '43', foreign: true });
  assert.equal(destinationOf(data, '不明').badge, null);
});

test('delays, cancellations and notes', () => {
  assert.equal(minutesLate('23:58', '00:03'), 5);
  assert.deepEqual(statusOf(row('1', { state: 'delayed', scheduled: '17:42', time: '17:47' })), { ja: '約5分遅れ', en: 'Delay 5min' });
  assert.equal(statusOf(row('1')), null);
  assert.equal(statusOf(row('1', { state: 'cancelled' })).ja, '運休');
  assert.equal(noteOf(row('1')).text, '各駅に停車します');
  assert.equal(noteOf(row('1', { service: '急行', via: ['尼崎', '野田'] })).stops, '尼崎・野田・大阪梅田');
  assert.equal(noteOf(row('1', { service: '急行' })), null);
});

test('platform signage groups the departures under their plates', () => {
  const rows = [row('1'), row('3'), row('2'), row('4')];
  const groups = groupsOf({ platform: '1・2/3・4', direction: '難波・大阪(梅田)方面／神戸・姫路方面' }, rows);
  assert.deepEqual(groups.map(group => group.rows.map(r => r.platform)), [['1', '2'], ['3', '4']]);
  assert.deepEqual(groups[0].direction, ['難波', '大阪(梅田)']);
  const plain = groupsOf({}, [row('2番線', { destination: '西宮' }), row('1')]);
  assert.deepEqual(plain.map(group => group.platforms), [['1'], ['2']]);
  assert.deepEqual(plain[1].direction, ['西宮']);
  assert.deepEqual(directionColumns('神戸・姫路方面'), ['神戸', '姫路']);
  assert.equal(rowsPerGroup(113, 36, 15), 2);
  assert.equal(rowsPerGroup(300, 36, 15), 5);
});
