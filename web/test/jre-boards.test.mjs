import test from 'node:test';
import assert from 'node:assert/strict';
import { boardFor } from '../screens/departures/board.js';
import { LED, directionOf, headerLine, ledColor, numberingOf, serviceEnglish, stripOf, throughLines } from '../screens/shared/jre-board.js';

const station = entries => ({ target: { key: 'n:蒲田', label: '蒲田' }, now: 0, status: 'ok', entries });
const entry = (id, fields) => ({ trainId: id, departureTick: 1, departureTime: '09:43', scheduledTime: '09:43', destination: '磯子',
  service: '各駅停車', platform: '1', ...fields });
const data = { station: { kind: 'name', value: '蒲田', platform: '1' } };

test('departure rows carry Navigator line, cars, later stops and a bounded approach', () => {
  const rows = boardFor(data, station([
    entry('a', { line: { name: '京浜東北線', color: '#00b2e5ff' }, carriages: 10, via: ['川崎', '', 3],
      approach: { stations: ['大森', '大井町'], position: 1.5 } }),
    entry('b', { carriages: 0, approach: { stations: ['大森'], position: 4 } }),
    entry('c', {}),
  ])).rows;
  assert.deepEqual([rows[0].line, rows[0].carriages, rows[0].via, rows[0].approach],
    [{ name: '京浜東北線', color: '#00b2e5ff' }, 10, ['川崎'], { stations: ['大森', '大井町'], position: 1.5 }]);
  assert.deepEqual([rows[1].carriages, rows[1].approach], [null, { stations: ['大森'], position: null }]);
  assert.deepEqual([rows[2].line, rows[2].via, rows[2].approach], [null, [], null]);
});

test('Navigator colours fall on the three LED colours', () => {
  assert.deepEqual(['#e60012', '#f68b1e', '#ffd400', '#00b2e5', '#80c241', '#f15a22ff', '#888888', null].map(ledColor),
    [LED.red, LED.orange, LED.orange, LED.green, LED.green, LED.orange, LED.orange, LED.orange]);
});

test('the header uses the operator line, then the first Navigator line, and lists other lines served', () => {
  const rows = boardFor(data, station([entry('a', { line: { name: '湘南新宿ライン', color: '#f15a22ff' } }),
    entry('b', { line: { name: '上野東京ライン' } }), entry('c', { line: { name: '湘南新宿ライン' } })])).rows;
  const own = headerLine({ line: { name: '高崎線', en: 'Takasaki Line' } }, rows);
  assert.deepEqual([own.name, own.en, own.color], ['高崎線', 'Takasaki Line', null]);
  assert.deepEqual(throughLines(rows, own), ['湘南新宿ライン', '上野東京ライン']);
  assert.equal(headerLine({}, rows).name, '湘南新宿ライン');
  assert.equal(headerLine({}, [], { target: { label: '蒲田' } }).name, '蒲田');
});

test('the direction comes from the operator or the first departure, in English only when every name has one', () => {
  const rows = boardFor(data, station([entry('a', { via: ['川崎', '鶴見', '新子安', '横浜', '桜木町', '関内'] })])).rows;
  const english = name => numberingOf({}, name)?.en ?? null;
  assert.deepEqual(directionOf({}, rows, 4, english), { ja: '鶴見・横浜・桜木町・磯子方面', en: 'for Tsurumi, Yokohama, Sakuragichō, Isogo' });
  assert.equal(directionOf({}, boardFor(data, station([entry('a', { via: ['Foundry'] })])).rows, 4, english).en, null);
  assert.deepEqual(directionOf({ direction: '大船方面', directionEn: 'for Ōfuna' }, rows), { ja: '大船方面', en: 'for Ōfuna' });
  assert.deepEqual(directionOf({}, []), { ja: null, en: null });
  const signed = boardFor(data, station([entry('a', { direction: '横浜、磯子', via: ['川崎'] })])).rows;
  assert.deepEqual(directionOf({}, signed, 4, english), { ja: '横浜・磯子方面', en: 'for Yokohama, Isogo' }, 'the schedule direction beats the later stops');
  assert.equal(directionOf({ direction: '大船方面' }, signed).ja, '大船方面', 'the board signage beats the schedule');
  assert.equal(directionOf({}, boardFor(data, station([entry('a', { direction: '横浜', destination: null })])).rows).ja, '横浜方面');
});

test('the board station list gives English names and numbers before the Keihin-Tohoku stations', () => {
  assert.deepEqual(numberingOf({}, '磯子'), { letter: 'JK', number: '06', en: 'Isogo' });
  assert.equal(numberingOf({}, 'Foundry'), null);
  assert.equal(numberingOf({ line: { letter: 'JU' } }, '磯子').letter, 'JK');
  const data = { line: { letter: 'R' }, stations: [{ name: '長居', number: 24, en: 'Nagai' }, { name: '鶴ケ丘', en: 'Tsurugaoka' },
    { name: '磯子', en: 'Isogo (own)' }] };
  assert.deepEqual(numberingOf(data, '長居'), { letter: 'R', number: '24', en: 'Nagai' });
  assert.deepEqual(numberingOf(data, 'Tsurugaoka'), { letter: null, number: null, en: 'Tsurugaoka' });
  assert.deepEqual(numberingOf(data, '磯子'), { letter: null, number: null, en: 'Isogo (own)' });
  assert.deepEqual(numberingOf({ stations: [{ name: '長居', number: '24' }] }, '長居'), { letter: null, number: null, en: null });
  assert.equal(numberingOf(data, '大船').number, '01');
  const names = { Foundry: { kanji: null, kana: null, en: 'Foundry Works' }, 磯子: { kanji: null, kana: null, en: 'Isogo (block)' },
    長居: { kanji: null, kana: null, en: 'Nagai (block)' }, 蒲田: { kanji: '蒲田', kana: 'かまた', en: null } };
  assert.deepEqual(numberingOf({}, 'Foundry', names), { letter: null, number: null, en: 'Foundry Works' });
  assert.deepEqual(numberingOf({}, '磯子', names), { letter: 'JK', number: '06', en: 'Isogo (block)' });
  assert.equal(numberingOf(data, '長居', names).en, 'Nagai');
  assert.deepEqual(numberingOf({ line: { letter: 'R' }, stations: [{ name: '長居', number: 24 }] }, '長居', names), { letter: 'R', number: '24', en: 'Nagai (block)' });
  assert.equal(numberingOf({}, '蒲田', names).en, 'Kamata');
});

test('train types take the board list, then the built-in English names', () => {
  const data = { services: [{ name: '快速', en: 'Rapid Service' }, { name: '区間快速', en: 'Regional Rapid' }] };
  assert.deepEqual(['快速', '区間快速', '各駅停車', 'ライナー'].map(name => serviceEnglish(data, name)),
    ['Rapid Service', 'Regional Rapid', 'Local', null]);
  assert.equal(serviceEnglish({}, '快速'), 'Rapid');
});

test('the strip lists earlier stations farthest first and places trains that share them', () => {
  const rows = boardFor(data, station([
    entry('a', { approach: { stations: ['大森', '大井町', '品川'], position: 1 } }),
    entry('b', { approach: { stations: ['大森', '大井町', '品川'], position: 2.5 } }),
    entry('c', { approach: { stations: ['大森', '大井町', '品川'], position: null } }),
    entry('d', { approach: { stations: ['田端'], position: 1 } }),
  ])).rows;
  const strip = stripOf(rows);
  assert.deepEqual(strip.stations, ['品川', '大井町', '大森']);
  assert.deepEqual(strip.trains.map(train => [train.key.split(':')[0], train.slot]), [['a', 2], ['b', 0.5]]);
  assert.deepEqual(stripOf([]), { stations: [], trains: [] });
});
