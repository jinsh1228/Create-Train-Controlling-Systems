import test from 'node:test';
import assert from 'node:assert/strict';
import { boardFor } from '../screens/departures/board.js';
import { LED } from '../screens/shared/jre-board.js';
import { approachGeometry, approachLine, delayOf, destinationOf, layoutOf, typeColor } from '../screens/jrw-led/board.js';

const data = { station: { kind: 'name', value: '大阪', platform: '1' } };
const entry = (id, fields) => ({ trainId: id, departureTick: 1, departureTime: '06:09', scheduledTime: '06:09', destination: '奈良',
  service: '普通', platform: '1', ...fields });
const rows = entries => boardFor(data, { target: { key: 'n:大阪', label: '大阪' }, status: 'ok', entries }, 8).rows;

test('types are green for locals and orange for others unless Navigator gives a coloured type', () => {
  const [local, rapid, coloured, grey] = rows([entry('a', { serviceColor: '#ffffffff' }), entry('b', { service: '区間快速' }),
    entry('c', { service: '普通', serviceColor: '#e60012ff' }), entry('d', { service: '快速', serviceColor: '#808080ff' })]);
  assert.deepEqual([local, rapid, coloured, grey].map(typeColor), [LED.green, LED.orange, LED.red, LED.orange]);
});

test('a loop train coming back to this station shows its next stops with 方面', () => {
  const [loop, through, bare] = rows([entry('a', { destination: '大阪', via: ['西九条', '新今宮', '天王寺'] }),
    entry('b', { destination: '奈良', via: ['天王寺'] }), entry('c', { destination: '大阪' })]);
  assert.deepEqual(destinationOf(loop, '大阪'), { name: '西九条・新今宮', direction: true });
  assert.deepEqual(destinationOf(through, '大阪'), { name: '奈良', direction: false });
  assert.deepEqual(destinationOf(bare, '大阪'), { name: '大阪', direction: false });
  assert.deepEqual(destinationOf({ ...loop, direction: '天王寺' }, '大阪'), { name: '天王寺', direction: true });
  assert.deepEqual(destinationOf({ ...through, direction: '天王寺' }, '大阪'), { name: '奈良', direction: false });
});

test('the delay column shows the minutes late, across midnight, and 運休', () => {
  const [late, night, cancelled, onTime] = rows([entry('a', { departureTime: '06:17', scheduledTime: '06:15', delayed: true }),
    entry('b', { departureTime: '00:03', scheduledTime: '23:58', delayed: true }), entry('c', { cancelled: true }), entry('d', {})]);
  assert.deepEqual([late, night, cancelled, onTime].map(delayOf), ['約2分', '約5分', '運休', '']);
});

test('the approach line keeps the two nearest stations and lights the box or arrow of the first train', () => {
  const approach = position => ({ stations: ['天満', '桜ノ宮', '京橋'], position });
  assert.deepEqual(approachLine(rows([entry('a', { approach: approach(2) })])), { stations: ['桜ノ宮', '天満'], lit: 0 });
  assert.deepEqual(approachLine(rows([entry('a', { approach: approach(1.5) })])), { stations: ['桜ノ宮', '天満'], lit: 0.5 });
  assert.deepEqual(approachLine(rows([entry('a', { approach: approach(0) })])), { stations: ['桜ノ宮', '天満'], lit: 2 });
  assert.deepEqual(approachLine(rows([entry('a', { approach: approach(3) })])), { stations: ['桜ノ宮', '天満'], lit: null });
  assert.deepEqual(approachLine(rows([entry('a', {})])), { stations: [], lit: null });
});

test('a printed header fills its display at the board scale, and the LED part drops the header', () => {
  // A 46x4.5 printed header over a 46x10 LED display: both are 2048 and 1176 CSS px wide at 256 high.
  const sign = layoutOf('sign', 2048, 256, 70);
  assert.equal(sign.scale, 256 / 70);
  assert.equal(sign.layoutWidth, 560);
  assert.deepEqual(layoutOf('led', 1176, 256, 70), { part: 'led', scale: 1, layoutWidth: 1176, ledHeight: 244 });
  assert.deepEqual(layoutOf(undefined, 512, 256, 70), { part: 'all', scale: 1, layoutWidth: 512, ledHeight: 180 });
  assert.equal(layoutOf('other', 512, 256, 70).part, 'all');
});

test('approach arrows are centred in the actual gaps for different widths and numbers of calls', () => {
  for (const width of [160, 280, 496]) {
    for (const calls of [2, 3]) {
      const boxes = approachGeometry(width, calls);
      for (let i = 0; i < calls - 1; i++) {
        const { x, box, arrow, arrowX } = boxes[i];
        assert.ok(arrowX > x + box && arrowX + arrow < boxes[i + 1].x);
        assert.ok(Math.abs((arrowX - x - box) - (boxes[i + 1].x - arrowX - arrow)) < 1e-9);
      }
    }
  }
});

test('rows carry the notice JR West boards show in the train name column, on the Nankai board\'s moments', async () => {
  const { noticeOf } = await import('../screens/jrw-led/board.js');
  const station = { target: { key: 'n:大阪' }, status: 'ok', entries: [
    { trainId: 'a', departureTick: 1, destination: '天王寺', standing: true, leaving: true },
    { trainId: 'b', departureTick: 2, destination: '天王寺', standing: true },
    { trainId: 'c', departureTick: 3, destination: '天王寺', arriving: true },
    { trainId: 'd', departureTick: 4, destination: '天王寺', arriving: true, cancelled: true },
    { trainId: 'e', departureTick: 5, destination: '天王寺' }] };
  const board = boardFor({ station: { kind: 'name', value: '大阪' } }, station, 5);
  assert.deepEqual(board.rows.map(noticeOf), ['leaving', 'standing', 'arriving', null, null]);
});
