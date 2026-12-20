import test from 'node:test';
import assert from 'node:assert/strict';
import { build } from 'esbuild';
import { boardFor } from '../screens/departures/board.js';

// Load the JSX module with the same JSX runtime as the bundled screens.
const result = await build({
  entryPoints: [new URL('../screens/shared/led.jsx', import.meta.url).pathname],
  bundle: true, write: false, format: 'esm', jsx: 'automatic', jsxImportSource: 'preact',
});
const { glyphRun, boardStation } = await import(`data:text/javascript;base64,${Buffer.from(result.outputFiles[0].text).toString('base64')}`);
const path = 'M0 0H1V16H0Z';
const station = { ledOnly: true, ledGlyphs: { '1': [12, path], '川': [16, path], '𠮷': [16, path], ':': [8, path] } };
const lcd = { data: {}, station };

test('LED glyphs use actual character keys, advances and full-width spaces', () => {
  const run = glyphRun('1:川　𠮷', lcd, 200, 32);
  assert.equal(run.advance, 68);
  assert.equal(run.width, 136);
  assert.deepEqual(run.paths.map(glyph => glyph.x), [0, 12, 20, 52]);
  assert.ok(run.paths.every(glyph => glyph.d === path));
});

test('LED text is condensed horizontally to fit the available width', () => {
  const run = glyphRun('1 川', lcd, 25, 40);
  assert.equal(run.advance, 36);
  assert.equal(run.width, 25);
  assert.deepEqual(run.paths.map(glyph => glyph.x), [0, 20]);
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
