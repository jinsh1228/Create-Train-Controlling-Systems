import test from 'node:test';
import assert from 'node:assert/strict';
import { buildRoute, doorKind, legProgress, lineFor, serviceOf } from '../screens/keihin-tohoku/route.js';

const stop = (entryIndex, filter, learnedTravelSeconds = 60) => ({ entryIndex, filter, learnedTravelSeconds, doors: null });
const station = name => ({ id: null, name, filter: name, resolved: true, doors: null });
const rapidTrain = {
  status: 'travelling', arrivalSeconds: 30, distanceMeters: 400, currentStation: null,
  lastDeparture: { sequence: 3, station: station('田町') },
  schedule: { present: true, completed: false, cyclic: true, state: 'in_transit', entryIndex: 2,
    stops: [stop(0, '田町'), stop(2, '浜松町'), stop(4, '東京', 90), stop(6, '秋葉原', 120), stop(8, '上野'), stop(10, '秋葉原')] },
};

test('station names match kanji, kana, romaji, codes and numbers', () => {
  const line = lineFor();
  assert.equal(line.stations.length, 47);
  for (const name of ['赤羽', '赤羽駅', 'あかばね', 'Akabane', 'ABN', 'JK38', 'jk-38']) assert.equal(line.find(name).number, '38');
  assert.equal(line.find('Ōmiya').ja, '大宮');
  assert.equal(line.find('Omiya').ja, '大宮');
  assert.deepEqual(line.find('Foundry'), { index: null, ja: 'Foundry', kana: 'Foundry', en: 'Foundry', code: null, number: null });
});

test('spellings entered at the station block replace those of the default line and fill other stations', () => {
  const stationNames = {
    Foundry: { kanji: '鋳造所', kana: 'ちゅうぞうしょ', en: null },
    'Platform 3': { kanji: '赤羽', kana: null, en: 'Akabane North' },
    赤羽: { kanji: null, kana: 'あかばね（仮）', en: null },
  };
  const line = lineFor({}, { stationNames });
  assert.deepEqual(line.find('Foundry'), { index: null, code: null, number: null, ja: '鋳造所', kana: 'ちゅうぞうしょ', en: '鋳造所' });
  const placed = line.find('Platform 3');
  assert.deepEqual([placed.number, placed.ja, placed.kana, placed.en], ['38', '赤羽', 'あかばね', 'Akabane North']);
  assert.equal(line.find('赤羽').kana, 'あかばね（仮）');
  assert.equal(line.find('大宮').kana, 'おおみや');
  const declared = lineFor({ stations: [{ name: '赤羽', kana: 'あかはね' }] }, { stationNames });
  assert.equal(declared.find('赤羽').kana, 'あかはね');
  assert.equal(declared.find('Foundry').ja, '鋳造所');
});

test('the default line never invents passed stations, and stops at the turnaround', () => {
  const route = buildRoute(rapidTrain);
  assert.deepEqual(route.ahead.map(entry => [entry.station.ja, entry.pass, entry.seconds]),
    [['浜松町', false, 30], ['東京', false, 120], ['秋葉原', false, 240], ['上野', false, 300]]);
  assert.equal(route.destination.ja, '上野');
  assert.equal(route.rapid, false);
});

test('a declared line supplies numbering, colour and the stations a rapid train passes', () => {
  const data = {
    line: { color: '#f68b1e', letter: 'CR' },
    stations: [{ name: '中央', en: 'Central', code: 'CTR' }, { name: '鋳造所', en: 'Foundry' }, { name: '港', en: 'Harbour' }, { name: '' }],
  };
  const route = buildRoute({
    status: 'travelling', arrivalSeconds: 50, lastDeparture: { sequence: 1, station: station('Central') },
    schedule: { present: true, completed: false, cyclic: true, state: 'in_transit', entryIndex: 1,
      stops: [stop(0, 'Central'), stop(1, 'Harbour')] },
  }, data);
  assert.equal(route.line.color, '#f68b1e');
  assert.equal(route.line.stations.length, 3);
  assert.deepEqual(route.ahead.map(entry => [entry.station.ja, entry.station.number, entry.pass]), [['鋳造所', '02', true], ['港', '03', false]]);
  assert.equal(route.here.code, 'CTR');
  assert.equal(route.rapid, true);
  assert.equal(lineFor({ stations: data.stations }).find('中央').number, null);
});

test('at a station the list starts after it and unknown legs stay unknown', () => {
  const route = buildRoute({
    status: 'at_station', departureSeconds: 10, currentStation: station('Urawa'),
    schedule: { present: true, completed: false, cyclic: false, state: 'post_transit', entryIndex: 0,
      stops: [stop(0, '浦和'), stop(1, '北浦和', 50), stop(2, '与野', null), stop(3, 'さいたま新都心')] },
  }, { destination: '大宮' });
  assert.equal(route.here.ja, '浦和');
  assert.deepEqual(route.ahead.map(entry => [entry.station.ja, entry.seconds]), [['北浦和', 60], ['与野', null], ['さいたま新都心', null]]);
  assert.equal(route.destination.ja, '大宮');
});

test('the current wildcard stop uses the resolved next station without changing arrival times', () => {
  const train = {
    status: 'travelling', arrivalSeconds: 20, lastDeparture: { sequence: 1, station: station('田町') },
    nextStation: station('浜松町'),
    schedule: { present: true, completed: false, cyclic: false, state: 'in_transit', entryIndex: 1,
      stops: [stop(0, '田町'), stop(1, '*', 999), stop(2, '東京', 90)] },
  };
  const route = buildRoute(train);
  assert.equal(route.next.ja, '浜松町');
  assert.equal(route.next.number, '23');
  assert.deepEqual(route.ahead.map(entry => [entry.station.ja, entry.seconds]), [['浜松町', 20], ['東京', 110]]);

  const prefix = buildRoute({ ...train, nextStation: station('上野入谷口'),
    schedule: { ...train.schedule, stops: [stop(0, '田町'), stop(1, '上野*'), stop(2, '田端', 90)] } });
  assert.equal(prefix.next.ja, '上野入谷口');
  assert.equal(prefix.next.number, null);
  assert.deepEqual(prefix.ahead.map(entry => [entry.station.ja, entry.seconds]), [['上野入谷口', 20], ['田端', 110]]);
});

test('resolved navigation does not replace future schedule entries or an unresolved filter', () => {
  const train = {
    status: 'travelling', arrivalSeconds: 20, lastDeparture: { sequence: 1, station: station('田町') },
    nextStation: station('浜松町'),
    schedule: { present: true, completed: false, cyclic: false, state: 'in_transit', entryIndex: 1,
      stops: [stop(0, '田町'), stop(2, '東京')] },
  };
  assert.equal(buildRoute(train).next.ja, '東京');
  assert.equal(buildRoute({ ...train, schedule: { ...train.schedule, entryIndex: 2, state: 'pre_transit' } }).next.ja, '東京');
  assert.equal(buildRoute({ ...train, nextStation: { name: null, filter: '*', resolved: false },
    schedule: { ...train.schedule, entryIndex: 2 } }).next.ja, '東京');
  assert.equal(buildRoute({ ...train, status: 'at_station', currentStation: station('田町'),
    nextStation: station('田町'), schedule: { ...train.schedule, state: 'post_transit', entryIndex: 0 } }).next.ja, '東京');
});

test('unknown stations break inferred passing sections and route direction', () => {
  const data = { stations: ['A', 'B', 'C', 'D', 'E'].map(name => ({ name })) };
  const train = {
    status: 'travelling', arrivalSeconds: 20, lastDeparture: { sequence: 1, station: station('A') },
    schedule: { present: true, completed: false, cyclic: false, state: 'in_transit', entryIndex: 1,
      stops: [stop(0, 'A'), stop(1, 'X'), stop(2, 'C')] },
  };
  assert.deepEqual(buildRoute(train, data).ahead.map(entry => [entry.station.ja, entry.pass]), [['X', false], ['C', false]]);
  const reconnecting = buildRoute({ ...train, lastDeparture: { sequence: 2, station: station('E') },
    schedule: { ...train.schedule, stops: [stop(0, 'E'), stop(1, 'X'), stop(2, 'A'), stop(3, 'D'), stop(4, 'C')] } }, data);
  assert.deepEqual(reconnecting.ahead.map(entry => [entry.station.ja, entry.pass]),
    [['X', false], ['A', false], ['B', true], ['C', true], ['D', false]]);
  assert.equal(reconnecting.destination.ja, 'D');
});

test('leg progress follows the remaining distance and resets on the next departure', () => {
  const leg = {};
  const at = (distanceMeters, sequence = 3) => {
    const train = { ...rapidTrain, distanceMeters, lastDeparture: { ...rapidTrain.lastDeparture, sequence } };
    return legProgress(train, buildRoute(train), leg);
  };
  assert.equal(at(400), 0);
  assert.equal(at(100), 0.75);
  assert.equal(at(0), 1);
  assert.equal(at(300, 4), 0);
  assert.equal(legProgress({ ...rapidTrain, status: 'at_station', currentStation: station('浜松町') }, buildRoute({ status: 'at_station' }), leg), null);
});

test('Navigator categories decide the train type before the screen config and passed stations', () => {
  const local = buildRoute(rapidTrain);
  const navigator = { service: { source: 'createrailwaysnavigator', id: 'x', name: '特急', color: '#123456ff' } };
  assert.deepEqual(serviceOf(navigator, { type: '快速' }, local), { ja: '特急', en: 'Limited Express', color: '#123456ff' });
  assert.deepEqual(serviceOf({ service: { name: '臨時', color: null } }, {}, local), { ja: '臨時', en: '臨時', color: '#ff2000' });
  assert.deepEqual(serviceOf(null, { type: '普通' }, local), { ja: '普通', en: 'Local', color: '#00c8ff' });
  assert.deepEqual(serviceOf(null, {}, local), { ja: '各駅停車', en: 'Local', color: '#00c8ff' });
  assert.equal(serviceOf(null, {}, { ...local, rapid: true }).ja, '快速');
});

test('Navigator supplies the line colour and the terminus before the screen config', () => {
  const data = { destination: '浜松町', line: { color: '#112233' } };
  assert.equal(buildRoute(rapidTrain, data).line.color, '#112233');
  assert.equal(buildRoute(rapidTrain, data).destination.ja, '浜松町');
  const tracked = { ...rapidTrain, line: { id: 'x', name: 'JK', color: '#00b2e5ff' }, destination: { name: 'Tokyo', label: '東京', platform: null } };
  assert.equal(buildRoute(tracked, data).line.color, '#00b2e5ff');
  assert.equal(buildRoute(tracked, data).destination.ja, '東京');
  assert.equal(buildRoute({ ...tracked, line: null, destination: null }).destination.ja, '上野');
  const signed = buildRoute({ ...tracked, direction: '品川・横浜', destination: { name: 'Tokyo', label: '大船', platform: null, custom: true } }, data);
  assert.deepEqual([signed.destination.ja, signed.destination.en, signed.terminus.ja, signed.direction], ['大船', 'Ōfuna', '東京', '品川・横浜'],
    'a destination set in the schedule is shown, while the terminus still decides 終点');
  assert.equal(buildRoute({ ...tracked, destination: { ...tracked.destination, custom: true, label: '車庫' } }, data).destination.ja, '車庫');
  assert.equal(buildRoute(tracked, data).direction, null);
});

test('door messages compare the station side with the LCD side relative to travel', () => {
  assert.equal(doorKind('left', 'left'), 'this');
  assert.equal(doorKind('left', 'right'), 'opposite');
  assert.equal(doorKind('both', 'right'), 'this');
  assert.equal(doorKind('right', 'center'), 'right');
  assert.equal(doorKind('right', null), 'right');
  assert.equal(doorKind('none', 'left'), null);
});
