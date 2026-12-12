import test from 'node:test';
import assert from 'node:assert/strict';
import { subscribe, onTrainEvent, formatDistance, formatDuration, getClock, getLcd } from '../sdk/index.js';
import { inlinePage, loadScreens } from '../tools/bundle.mjs';

test('subscriptions follow data updates, deduplicate events, and unsubscribe', () => {
  globalThis.window = new EventTarget();
  globalThis.trainlcd = { data: {}, train: { id: 'one', lastDeparture: null } };
  let snapshots = 0;
  const stop = subscribe(() => snapshots++);
  const events = [];
  const stopEvents = onTrainEvent('departure', event => events.push(event.sequence));
  const update = train => {
    globalThis.trainlcd.train = train;
    window.dispatchEvent(new Event('trainlcd:train'));
  };
  update({ id: 'one', lastDeparture: { sequence: 1 } });
  update({ id: 'one', lastDeparture: { sequence: 1 } });
  update({ id: 'two', lastDeparture: { sequence: 2 } });
  update({ id: 'two', lastDeparture: { sequence: 3 } });
  assert.deepEqual(events, [1, 3]);
  assert.equal(snapshots, 5);
  stop();
  stopEvents();
  update(null);
  assert.equal(snapshots, 5);
});

test('formatting preserves unavailable information', () => {
  assert.equal(formatDistance(null), '—');
  assert.equal(formatDistance(1450), '1.4 km');
  assert.equal(formatDuration(61.2), '1:02');
  assert.equal(formatDuration(Infinity), '—');
});

test('station updates are optional, preserve train state and unsubscribe without train events', () => {
  globalThis.window = new EventTarget();
  const train = { id: 'one', lastDeparture: { sequence: 1 } };
  globalThis.trainlcd = { data: {}, train };
  assert.equal(getLcd().station, null);
  const values = [];
  const stop = subscribe(lcd => values.push(lcd.station));
  const events = [];
  const stopEvents = onTrainEvent('departure', event => events.push(event));
  const board = { target: { key: 'n:Central', label: 'Central' }, now: 0, status: 'ok', entries: [] };
  trainlcd.station = board;
  window.dispatchEvent(new Event('trainlcd:station'));
  assert.equal(getLcd().station, board);
  assert.equal(getLcd().train, train);
  trainlcd.station = null;
  window.dispatchEvent(new Event('trainlcd:station'));
  assert.deepEqual(values, [null, board, null]);
  assert.deepEqual(events, []);
  stop();
  stopEvents();
  window.dispatchEvent(new Event('trainlcd:station'));
  assert.equal(values.length, 3);
});

test('clock API follows Navigator events, preserves train, and falls back to local PC time', () => {
  globalThis.window = new EventTarget();
  const clock = { source: 'createrailwaysnavigator', hour: 6, minute: 0, second: 0,
    text: '06:00:00', navigatorTicks: 0, timeZone: null };
  globalThis.trainlcd = { data: {}, train: null, clock };
  assert.equal(getClock(), clock);
  const values = [];
  const stop = subscribe(lcd => values.push(lcd.clock.text));
  trainlcd.clock = { ...clock, hour: 7, text: '07:00:00' };
  window.dispatchEvent(new Event('trainlcd:clock'));
  assert.deepEqual(values, ['06:00:00', '07:00:00']);
  assert.equal(getLcd().train, null);
  stop();
  window.dispatchEvent(new Event('trainlcd:clock'));
  assert.equal(values.length, 2);
  delete globalThis.trainlcd;
  const pc = getClock();
  assert.equal(pc.source, 'pc');
  assert.equal(pc.navigatorTicks, null);
  assert.equal(pc.timeZone, Intl.DateTimeFormat().resolvedOptions().timeZone);
  assert.match(pc.text, /^\d{2}:\d{2}:\d{2}$/);
});

test('PC clock fallback works when the JavaScript runtime has no Intl support', () => {
  const previousIntl = globalThis.Intl, previousLcd = globalThis.trainlcd;
  try {
    delete globalThis.Intl;
    delete globalThis.trainlcd;
    const clock = getClock();
    assert.equal(clock.source, 'pc');
    assert.equal(clock.timeZone, null);
    assert.match(clock.text, /^\d{2}:\d{2}:\d{2}$/);
  } finally {
    globalThis.Intl = previousIntl;
    globalThis.trainlcd = previousLcd;
  }
});

test('bundler validates templates, size, script boundaries, and configured paths', async () => {
  assert.throws(() => inlinePage('<body></body>', ''), /markers/);
  const template = '<!-- trainlcd:style --><!-- trainlcd:script -->';
  assert.throws(() => inlinePage(template, 'x'.repeat(4194304)), /limit/);
  const html = inlinePage(template, 'const text = "</script><p>oops</p>";');
  assert.equal((html.match(/<\/script>/g) || []).length, 1);
  assert.ok((await loadScreens()).length >= 2);
});
