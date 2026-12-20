import assert from 'node:assert/strict';
import test from 'node:test';
import { readFile } from 'node:fs/promises';
import { concourseBoard } from '../screens/nankai-concourse/board.js';

const data = { station: { kind: 'name', value: '難波' } };
const entry = (trainId, flags) => ({ trainId, departureTick: 1200, ...flags });
const station = entries => ({ status: 'ok', entries });

test('every leaving train blinks, including later rows and delayed trains, but other calls remain lit', () => {
  const entries = [
    entry('arriving', { arriving: true }),
    entry('leaving', { standing: true, leaving: true }),
    entry('standing', { standing: true }),
    entry('cancelled', { leaving: true, cancelled: true }),
    entry('delayed', { standing: true, leaving: true, delayed: true }),
    entry('unknown', {}),
  ];
  const board = concourseBoard(data, station(entries), 8);
  assert.deepEqual(board.rows.map(row => row.blinking), [false, true, false, false, true, false]);
  assert.equal(concourseBoard(data, null, 8).state, 'loading');
  assert.deepEqual(concourseBoard(data, station([]), 8).rows, []);
});

test('prediction and order updates keep each train’s animation identity; leaving can end', () => {
  const a = entry('a', { standing: true, leaving: true });
  const b = entry('b', {});
  const first = concourseBoard(data, station([a, b]), 8);
  const updated = concourseBoard(data, station([b, { ...a, departureTick: 1240 }]), 8);
  assert.equal(updated.rows[1].key, first.rows[0].key);
  assert.equal(updated.rows[1].blinking, true);
  assert.equal(concourseBoard(data, station([{ ...a, leaving: false }]), 8).rows[0].blinking, false);
});

test('the concourse uses a two-second step animation without changing row layout', async () => {
  const css = await readFile(new URL('../screens/nankai-concourse/style.css', import.meta.url), 'utf8');
  const jsx = await readFile(new URL('../screens/nankai-concourse/main.jsx', import.meta.url), 'utf8');
  assert.match(jsx, /class=\{row\.blinking \? 'row blink' : 'row'\}/);
  assert.match(css, /\.row\.blink \{ animation: departure-blink 2s step-end infinite; \}/);
  assert.match(css, /@keyframes departure-blink \{ 0% \{ opacity: 1; \} 50% \{ opacity: 0; \} \}/);
});
