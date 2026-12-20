import test from 'node:test';
import assert from 'node:assert/strict';
import { bandSegments, buildRoute, languageAt, lineFor, mapDirection, mapStops, serviceOf, typeLogo } from '../screens/west-vision/route.js';

const stop = (entryIndex, filter, learnedTravelSeconds = 60) => ({ entryIndex, filter, learnedTravelSeconds, doors: null });
const station = name => ({ id: null, name, filter: name, resolved: true, doors: null });

test('the default line is JR-A12 Maibara to JR-A85 Himeji with JR West numbering', () => {
  const line = lineFor();
  assert.equal(line.letter, 'A');
  assert.equal(line.color, '#0072bc');
  assert.equal(line.stations.length, 74);
  assert.deepEqual([line.stations[0].ja, line.stations[0].number], ['米原', '12']);
  assert.deepEqual([line.stations[73].ja, line.stations[73].number], ['姫路', '85']);
  for (const name of ['大阪', 'おおさか', 'Osaka', 'Ōsaka', 'A47', '大阪駅']) assert.equal(line.find(name).number, '47');
  assert.equal(line.find('京都').number, '31');
  assert.equal(line.find('三ノ宮').number, '61');
  assert.equal(line.find('Foundry').number, null);
});

test('a rapid train on a declared line shows stopping stations only, with the passed count', () => {
  const data = {
    line: { color: '#0072bc', letter: 'A' },
    stations: [{ name: '大阪', number: 47 }, { name: '新大阪', number: 46 }, { name: '東淀川', number: 45 },
      { name: '吹田', number: 44 }, { name: '茨木', number: 41 }, { name: '高槻', number: 38 }],
  };
  const route = buildRoute({
    status: 'at_station', departureSeconds: 20, currentStation: station('大阪'),
    schedule: { present: true, completed: false, cyclic: false, state: 'post_transit', entryIndex: 0,
      stops: [stop(0, '大阪'), stop(1, '新大阪'), stop(2, '茨木'), stop(3, '高槻')] },
  }, data);
  assert.deepEqual(mapStops(route, 8).map(entry => [entry.station.ja, entry.here, entry.skipped]),
    [['大阪', true, 0], ['新大阪', false, 0], ['茨木', false, 2], ['高槻', false, 0]]);
  assert.equal(mapStops(route, 2).length, 2);
  assert.equal(serviceOf(null, data, route).ja, '快速');
});

test('Navigator decides the train type, with JR West English names and colours as fallbacks', () => {
  const route = { rapid: false };
  assert.deepEqual(serviceOf(null, {}, route), { ja: '普通', en: 'Local', color: '#ffffff', local: true });
  assert.equal(serviceOf({ service: { name: '新快速' } }, {}, route).en, 'Special Rapid Service');
  assert.equal(serviceOf({ service: { name: '新快速', color: '#123456' } }, {}, route).color, '#123456');
  assert.equal(serviceOf(null, { type: 'Liner' }, route).en, 'Liner');
});

test('type logos use the code points listed in the JRW-LOGO font, and other types fall back to text', () => {
  const route = { rapid: false };
  const logo = name => typeLogo(serviceOf({ service: { name } }, {}, route).ja);
  assert.deepEqual(['新快速', '普通', '快速', '区間快速', '特急', '関空快速', '大和路快速', '直通快速'].map(logo),
    ['①', '②', '③', '⑦', 'Ⅶ', '⑪', '⑯', '㍍']);
  assert.equal(typeLogo(serviceOf(null, { type: '直通快速' }, route).ja), '㍍');
  for (const custom of ['Liner', '臨時新快速', '①', '㍍', '__proto__', 'constructor']) {
    const service = serviceOf({ service: { name: custom } }, {}, route);
    assert.equal(service.ja, custom);
    assert.equal(service.en, custom);
    assert.equal(typeLogo(service.ja), null);
  }
});

test('station names cycle Japanese, hiragana and English every four seconds', () => {
  assert.deepEqual([0, 3, 4, 7, 8, 11, 12].map(seconds => languageAt(seconds)), ['ja', 'ja', 'kana', 'kana', 'en', 'en', 'ja']);
});

test('the map runs the way the train moves as seen by a passenger facing the LCD', () => {
  assert.equal(mapDirection('left'), 'right');
  assert.equal(mapDirection('right'), 'left');
  assert.equal(mapDirection(null), 'left');
});

test('through services switch colour at the centre of each boundary, ignoring skipped stations', () => {
  const names = ['南彦根', '彦根', '米原', '醒ケ井', '近江長岡', '柏原'];
  const train = { status: 'moving', line: { color: '#0072bc' }, lastDeparture: { station: station(names[0]) },
    schedule: { present: true, entryIndex: 1, state: 'in_transit',
      stops: [stop(1, '彦根'), { ...stop(2, '米原'), outgoingColor: '#ff7700' },
        { ...stop(4, '近江長岡'), outgoingColor: '#119955' }, stop(5, '柏原')] } };
  const route = buildRoute(train, { stations: names.map(name => ({ name })) });
  const segments = n => bandSegments(mapStops(route, n), route.line.color, i => i * 60 + 40, 400);
  assert.deepEqual(segments(8), [
    { start: 0, width: 160, color: '#0072bc' },
    { start: 160, width: 60, color: '#ff7700' },
    { start: 220, width: 180, color: '#119955' },
  ]);
  assert.deepEqual(segments(2), [{ start: 0, width: 400, color: '#0072bc' }]);
  assert.equal(segments(3).at(-1).color, '#ff7700');
});

test('at the junction the first circle still separates the incoming and outgoing colours', () => {
  const route = buildRoute({ status: 'at_station', currentStation: station('米原'),
    schedule: { present: true, entryIndex: 1, state: 'post_transit', stops: [
      { ...stop(0, '彦根'), outgoingColor: '#0072bc' },
      { ...stop(1, '米原'), outgoingColor: '#ff7700' }, stop(2, '醒ケ井')] } });
  const bands = bandSegments(mapStops(route, 8), route.incomingColor, i => i * 60 + 40, 300);
  assert.deepEqual(bands, [{ start: 0, width: 40, color: '#0072bc' }, { start: 40, width: 260, color: '#ff7700' }]);
});
