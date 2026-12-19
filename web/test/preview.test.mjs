import test from 'node:test';
import assert from 'node:assert/strict';
import { readFile } from 'node:fs/promises';
import { runInNewContext } from 'node:vm';
import { makeMock, PRESETS, previewViewport, SAMPLE_CLOCK } from '../preview/state.js';
import { buildRoute } from '../screens/keihin-tohoku/route.js';
import { boardFor } from '../screens/departures/board.js';
import { bundle, loadScreens } from '../tools/bundle.mjs';

const initial = JSON.parse(await readFile(new URL('../preview/mock.json', import.meta.url), 'utf8'));

test('stopped mock advances the schedule and retains upcoming stations instead of clearing the route', () => {
  const stopped = makeMock(initial, 'stopped');
  const route = buildRoute(stopped.train, stopped.data);
  assert.equal(stopped.train.schedule.state, 'post_transit');
  assert.equal(stopped.train.currentStation.name, 'Foundry');
  assert.equal(stopped.train.lastArrival.station.name, 'Foundry');
  assert.equal(stopped.train.nextStation.name, 'Harbour');
  assert.equal(stopped.train.display.travelSide, null);
  assert.equal(route.next.ja, 'Harbour');
  // The mock spells Central out the way a station block would (train.stationNames).
  assert.deepEqual([route.destination.ja, route.destination.kana, route.destination.en], ['中央', 'ちゅうおう', 'Central']);
  assert.deepEqual(route.ahead.map(entry => [entry.station.ja, entry.seconds]), [['Harbour', 60], ['Grove', 110], ['中央', 200]]);
  assert.equal(initial.train.status, 'travelling');
  assert.equal(initial.train.schedule.state, 'in_transit');
});

test('preview train and station presets use distinct complete states without stale station responses', () => {
  const keihin = makeMock(initial, 'stopped', 'create_train_controlling_systems:keihin_tohoku');
  assert.equal(buildRoute(keihin.train, keihin.data).here.number, '23');
  assert.equal(buildRoute(keihin.train, keihin.data).next.ja, '東京');
  const arriving = makeMock(initial, 'arriving');
  assert.equal(arriving.train.status, 'arriving');
  assert.ok(arriving.train.arrivalSeconds <= 20);
  const reversing = makeMock(initial, 'reversing');
  assert.ok(reversing.train.signedSpeedMps < 0);
  assert.equal(reversing.train.display.travelSide, 'right');
  const signal = makeMock(initial, 'signal');
  assert.equal(signal.train.signal.waiting, true);
  assert.equal(signal.train.arrivalSeconds, null);
  assert.equal(signal.train.speedMps, 0);
  for (const preset of PRESETS) {
    const mock = makeMock(initial, preset.id);
    if (/^(jr[ew]|nankai|hanshin|osaka-metro)-/.test(preset.id)) {
      assert.equal(mock.train, null);
      assert.equal(boardFor(mock.data, mock.station).state, 'ok');
    } else if (preset.id.startsWith('departures')) {
      assert.equal(mock.train, null);
      assert.equal(mock.clock.text, '08:00:00');
      const expected = preset.id === 'departures' ? 'ok' : preset.id.slice('departures-'.length);
      assert.equal(boardFor(mock.data, mock.station).state, expected);
    } else assert.equal(mock.station, null);
  }
  const rows = boardFor(makeMock(initial, 'departures').data, makeMock(initial, 'departures').station).rows;
  assert.deepEqual(rows.map(row => row.state), ['scheduled', 'delayed', 'cancelled', 'scheduled']);
  assert.equal(makeMock(initial, 'unlinked').train, null);
});

test('preview sizes match fixed and flexible game viewports and reject invalid dimensions', () => {
  const fixed = '<html><head><meta charset="utf-8"></head></html>';
  const flexible = '<meta content="flexible" name="trainlcd-viewport">';
  assert.deepEqual(previewViewport(fixed, 1024), { width: 512, height: 256, flexible: false });
  for (const width of [512, 1024]) {
    assert.deepEqual(previewViewport(flexible, width), { width, height: 256, flexible: true });
  }
  assert.deepEqual(previewViewport(flexible, 512, 512), { width: 512, height: 512, flexible: true });
  assert.deepEqual(previewViewport(fixed, 512, 512), { width: 512, height: 256, flexible: false });
  // The game grows one side only and never goes below 512 × 256.
  for (const width of [0, 64, 513, 2049, 'invalid']) assert.equal(previewViewport(flexible, width).width, 512);
  for (const [width, height] of [[1024, 512], [512, 255], [512, 2056], [512, 'invalid']]) {
    assert.deepEqual(previewViewport(flexible, width, height), { width: 512, height: 256, flexible: true });
  }
});

test('preview bridge sets viewport before scripts and handles clock overrides, clearing and origin checks', async () => {
  class CustomEvent extends Event { constructor(type, options) { super(type); this.detail = options.detail; } }
  let tick;
  const context = { window: new EventTarget(), location: { origin: 'http://127.0.0.1:8450' }, parent: {},
    document: { currentScript: { dataset: { width: '1024', height: '256' } } },
    CustomEvent, setInterval: callback => { tick = callback; } };
  runInNewContext(await readFile(new URL('../preview/bridge.js', import.meta.url), 'utf8'), context);
  assert.equal(context.trainlcd.width, 1024);
  assert.equal(context.trainlcd.height, 256);
  const clocks = [];
  context.window.addEventListener('trainlcd:clock', event => clocks.push(event.detail));
  const send = (value, origin = context.location.origin) => context.window.dispatchEvent(Object.assign(new Event('message'), {
    origin, source: context.parent, data: { type: 'trainlcd-preview', data: {}, train: null, ...value },
  }));
  send({ clock: SAMPLE_CLOCK, station: { status: 'ok', entries: [] } });
  assert.equal(context.trainlcd.clock, SAMPLE_CLOCK);
  tick();
  assert.equal(context.trainlcd.clock, SAMPLE_CLOCK);
  assert.equal(clocks.length, 1);
  send({}, 'https://example.org');
  assert.equal(context.trainlcd.clock, SAMPLE_CLOCK);
  assert.equal(context.trainlcd.station.status, 'ok');
  send({});
  assert.equal(context.trainlcd.clock.source, 'pc');
  assert.equal(context.trainlcd.station, null);
  assert.equal(clocks.length, 2);
});

test('the existing clock joins development and resource-pack builds with its original design', async () => {
  const clock = (await loadScreens()).find(screen => screen.id === 'create_train_controlling_systems:clock');
  assert.ok(clock);
  const pages = [], failures = [];
  const build = await bundle(clock, (_, html) => pages.push(html), error => failures.push(error));
  try { await build.rebuild(); } finally { await build.dispose(); }
  assert.deepEqual(failures, []);
  assert.equal(pages.length, 1);
  assert.match(pages[0], /CREATE RAILWAY/);
  assert.match(pages[0], /#142524/);
  assert.match(pages[0], /font-size:72px/);
  // The clock fills the panel, so the preview gives it the requested size.
  assert.equal(previewViewport(pages[0], 1024).width, 1024);
});
