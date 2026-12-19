import test from 'node:test';
import assert from 'node:assert/strict';
import { readFile } from 'node:fs/promises';
import { runInNewContext } from 'node:vm';
import { boardFor } from '../screens/departures/board.js';
import { bundle, loadScreens } from '../tools/bundle.mjs';

const data = { station: { kind: 'name', value: 'Central', platform: '1' } };
const entry = (index, values = {}) => ({ trainId: `train-${index}`, name: `Train ${index}`, destination: 'Harbour',
  service: '快速', serviceColor: '#ee8800ff', platform: '2', scheduledTime: '12:00', departureTime: '12:03',
  departureTick: 1200 + index, cancelled: false, delayed: true, ...values });
const station = (entries = [], status = 'ok') => ({ target: { key: 'n:Central', label: '中央駅' }, now: 1000, status, entries });

test('departure board distinguishes unconfigured, loading, empty and unavailable sources without invented rows', () => {
  assert.deepEqual(boardFor(), { title: '発車案内', state: 'unconfigured', rows: [] });
  assert.equal(boardFor({ station: { kind: 'name', value: '  ', platform: '1' } }).state, 'unconfigured');
  assert.equal(boardFor(data).title, 'Central');
  assert.equal(boardFor(data).state, 'loading');
  assert.equal(boardFor(data, station()).state, 'empty');
  for (const status of ['missing', 'inactive', 'error']) {
    const board = boardFor(data, station([entry(1)], status));
    assert.equal(board.state, status);
    assert.equal(board.title, '中央駅');
    assert.deepEqual(board.rows, []);
  }
  assert.equal(boardFor(data, station([], 'unknown')).state, 'error');
  assert.equal(boardFor({ station: { kind: 'tag', value: 'tag-id', platform: '1' } }, station()).state, 'empty');
});

test('departure rows preserve server order, times and missing fields, cap four rows and prioritize cancellation', () => {
  const board = boardFor(data, station([entry(3), entry(1, { cancelled: true }),
    entry(2, { departureTime: null, delayed: false }), entry(4, { destination: null, service: null,
      serviceColor: null, platform: null, departureTime: null, scheduledTime: null }), entry(0)]));
  assert.equal(board.state, 'ok');
  assert.deepEqual(board.rows.map(row => row.name), ['Train 3', 'Train 1', 'Train 2', 'Train 4']);
  assert.deepEqual(board.rows.map(row => row.time), ['12:03', '12:03', '12:00', '—']);
  assert.deepEqual(board.rows.map(row => row.state), ['delayed', 'cancelled', 'scheduled', 'delayed']);
  assert.equal(board.rows[0].scheduled, '12:00');
  assert.equal(board.rows[0].serviceColor, '#ee8800ff');
  assert.equal(board.rows[3].destination, '—');
  // A taller panel passes the rows that fit; the board still never shows more than it was sent.
  const five = [entry(3), entry(1), entry(2), entry(4), entry(0)];
  assert.equal(boardFor(data, station(five), 5).rows.length, 5);
  assert.equal(boardFor(data, station(five), 8).rows.length, 5);
  assert.equal(board.rows[3].service, '—');
  assert.equal(board.rows[3].platform, '—');
  assert.equal(board.rows[3].scheduled, null);
});

test('departure board bundles its flexible template and actual display logic', async () => {
  const screen = (await loadScreens()).find(screen => screen.id === 'create_train_controlling_systems:departures');
  assert.ok(screen);
  const pages = [], failures = [];
  const build = await bundle(screen, (_, html) => pages.push(html), error => failures.push(error));
  try { await build.rebuild(); } finally { await build.dispose(); }
  assert.deepEqual(failures, []);
  assert.equal(pages.length, 1);
  assert.match(pages[0], /name="trainlcd-viewport" content="flexible"/);
  assert.match(pages[0], /Loading departures/);
  assert.match(pages[0], /trainlcd:station/);
  assert.ok(!pages[0].includes('Train 3'));
});

test('preview bridge forwards optional station data and clears it when absent', async () => {
  class CustomEvent extends Event { constructor(type, options) { super(type); this.detail = options.detail; } }
  const context = { window: new EventTarget(), location: { origin: 'http://127.0.0.1:8450' }, parent: {},
    CustomEvent, setInterval: () => 0 };
  runInNewContext(await readFile(new URL('../preview/bridge.js', import.meta.url), 'utf8'), context);
  const values = [];
  context.window.addEventListener('trainlcd:station', event => values.push(event.detail));
  const send = value => context.window.dispatchEvent(Object.assign(new Event('message'), {
    origin: context.location.origin, source: context.parent, data: { type: 'trainlcd-preview', data, train: null, ...value },
  }));
  const board = station([entry(1)]);
  send({ station: board });
  assert.equal(context.trainlcd.station, board);
  send({});
  assert.equal(context.trainlcd.station, null);
  assert.deepEqual(values, [board, null]);
});

test('exact station names need no platform but station tags do', () => {
  assert.equal(boardFor({ station: { kind: 'name', value: 'Central' } }).state, 'loading');
  assert.equal(boardFor({ station: { kind: 'tag', value: 'tag-1' } }).state, 'unconfigured');
});

test('the board names its own station by the kanji entered at the station block, else the tag or Create name', async () => {
  const { hereName } = await import('../screens/departures/board.js');
  const data = { station: { kind: 'name', value: 'OH51 箱根湯本' } };
  assert.equal(hereName(data, { target: { label: 'OH51 箱根湯本' }, stationNames: { 'OH51 箱根湯本': { kanji: '箱根湯本', kana: 'はこねゆもと' } } }), '箱根湯本');
  assert.equal(hereName(data, { target: { label: '箱根湯本駅' }, stationNames: {} }), '箱根湯本駅');
  assert.equal(hereName(data, null), 'OH51 箱根湯本');
});
