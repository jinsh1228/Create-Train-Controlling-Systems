import test from 'node:test';
import assert from 'node:assert/strict';
import { build } from 'esbuild';
import { boardFor } from '../screens/departures/board.js';
import { layoutOf, ROW } from '../screens/jre-led-platform/board.js';

// Load the JSX module with the same JSX runtime as the bundled screens.
const result = await build({
  entryPoints: [new URL('../screens/shared/led.jsx', import.meta.url).pathname],
  bundle: true, write: false, format: 'esm', jsx: 'automatic', jsxImportSource: 'preact',
});
const { glyphRun, glyphPosition, snap, DOT, Dots, boardStation } = await import(`data:text/javascript;base64,${Buffer.from(result.outputFiles[0].text).toString('base64')}`);
const path = 'M0 0h1v1h-1zM0 15h1v1h-1z';
const station = { ledOnly: true, ledGlyphs: { '1': [12, path], '川': [16, path], '𠮷': [16, path], ':': [8, path] } };
const lcd = { data: {}, station };

test('LED glyphs use actual character keys, advances and full-width spaces', () => {
  const run = glyphRun('1:川　𠮷', lcd, 200, 32);
  assert.equal(run.advance, 68);
  assert.equal(run.width, 136);
  assert.equal(run.height, 32);
  assert.equal(run.path, [0, 24, 40, 104].map(x => `M${x} 0H${x + 2}V2H${x}ZM${x} 30H${x + 2}V32H${x}Z`).join(''));
});

test('LED text is condensed horizontally to fit the available width', () => {
  const run = glyphRun('1 川', lcd, 25, 40);
  assert.equal(run.advance, 36);
  assert.equal(run.width, 24);
  assert.equal(run.height, 40);
  assert.equal(run.path, 'M0 0H2V2H0ZM0 38H2V40H0ZM14 0H16V2H14ZM14 38H16V40H14Z');
});

test('Minecraft ASCII double pixels and Unicode thin runs remain on the mask grid', () => {
  const lcd = { data: {}, station: { ledGlyphs: {
    '1': [12, 'M2 2h2v2h-2zM0 4h10v2h-10z'],
    '川': [16, 'M0 0h1v1h-1zM15 15h1v1h-1z'],
  } } };
  const native = glyphRun('1川', lcd, 100, 32);
  assert.equal(native.path, 'M4 4H8V8H4ZM0 8H20V12H0ZM24 0H26V2H24ZM54 30H56V32H54Z');
  for (const size of [13, 20, 26, 32, 40]) {
    const run = glyphRun('1川'.repeat(8), lcd, 37, size);
    assert.ok(run.width <= 37);
    for (const match of run.path.matchAll(/M(\d+) (\d+)H(\d+)V(\d+)H(\d+)Z/g)) {
      const [left, top, right, bottom, close] = match.slice(1).map(Number);
      assert.ok([left, top, right, bottom, close].every(n => n % DOT === 0));
      assert.ok(right > left && bottom > top && right <= run.width && bottom <= run.height);
      assert.equal(close, left);
    }
    assert.equal(run.path.match(/M/g).length, 32);
  }
});

test('odd column origins, centered rows, right-aligned time and approach labels snap relative to the overlay', () => {
  const run = glyphRun('1:川', lcd, 57, 32);
  const boxes = [
    { x: 123, y: 44, width: 61, height: 44 },
    { x: 303, y: snap(17.3) + 48, width: 101, height: 48, align: 'right' },
    { x: 411, y: snap(17.3), width: 107, height: 48 },
    { x: 119, y: 2, width: 171, height: 28 },
    { x: 73.5, y: 173, width: 88, height: 28 },
  ];
  for (const box of boxes) {
    const position = glyphPosition(run, box);
    assert.equal((box.x + position.left) % DOT, 0);
    assert.equal((box.y + position.top) % DOT, 0);
  }
});

test('platform scaling uses a common local grid for the mask and glyphs', () => {
  for (const part of ['all', 'led']) {
    const layout = layoutOf(part, 513, 211);
    const height = layout.ledHeight ?? layout.height;
    const top = snap(Math.max(0, (height - layout.rows * ROW) / 2));
    const mask = Dots({ width: 632, height });
    assert.equal(mask.props.width % DOT, 0);
    assert.equal(mask.props.height % DOT, 0);
    assert.ok(mask.props.height >= height);
    assert.equal(mask.props.viewBox, `0 0 ${mask.props.width} ${mask.props.height}`);
    const box = { x: 303, y: top, width: 101, height: ROW, align: 'right' };
    const run = glyphRun('1:1', lcd, box.width - 4, 32);
    const { left, top: offset } = glyphPosition(run, box);
    // The whole board scales together, including the pitch of the mask.
    const pitch = DOT * layout.scale;
    const x = (box.x + left) * layout.scale;
    const y = (box.y + offset) * layout.scale;
    assert.ok(Math.abs(x / pitch - Math.round(x / pitch)) < 1e-9);
    assert.ok(Math.abs(y / pitch - Math.round(y / pitch)) < 1e-9);
  }
});

test('row font overrides, missing glyphs and preview use the CSS fallback', () => {
  assert.equal(glyphRun('1', { data: { fonts: { rows: 'custom.ttf' } }, station }, 50, 32), null);
  assert.ok(glyphRun('1', { data: { fonts: { heading: 'custom.ttf' } }, station }, 50, 32));
  assert.equal(glyphRun('1', { data: {}, station: null }, 50, 32), null);
  assert.equal(glyphRun('駅', lcd, 50, 32), null);
  assert.equal(glyphRun('1', lcd, 0, 32), null);
});

test('a glyph-only payload retains the board state of an absent station', () => {
  const data = { station: { kind: 'name', value: '川' } };
  assert.equal(boardStation(station), null);
  assert.equal(boardFor(data, boardStation(station)).state, 'loading');
  assert.equal(boardFor({}, boardStation(station)).state, 'unconfigured');
  const live = { ...station, ledOnly: false, status: 'ok', entries: [] };
  assert.equal(boardStation(live), live);
  assert.equal(boardFor(data, boardStation(live)).state, 'empty');
  assert.ok(glyphRun('川', lcd, 50, 32));
});
