import test from 'node:test';
import assert from 'node:assert/strict';
import { ink } from '../screens/shared/color.js';
import { bandColor } from '../screens/nankai-lcd/board.js';
import { serviceOf } from '../screens/hanshin-lcd/board.js';
import { typeColor } from '../screens/jrw-led/board.js';
import { LED } from '../screens/shared/jre-board.js';

test('text on a type colour is black on light colours and white on dark ones', () => {
  assert.equal(ink('#ffd400'), '#000');
  assert.equal(ink('#ffffff'), '#000');
  assert.equal(ink('#62c5af'), '#000');
  assert.equal(ink('#1d3fd1'), '#fff');
  assert.equal(ink('#d61f3c'), '#fff');
  assert.equal(ink(null), '#fff');
});

test('a colour set on the type is used as set, even grey or white', () => {
  assert.equal(bandColor('急行', '#ccccccff', true), '#cccccc');
  assert.equal(bandColor('急行', '#ccccccff'), '#e8780c'); // Navigator grey: the built-in colour, as before
  const set = serviceOf({}, '特急', '#ffe600ff', true);
  assert.equal(set.color, '#ffe600');
  assert.equal(set.ink, '#000');
  assert.equal(serviceOf({}, '特急', '#ffe600ff').ink, null);
});

test('the LED colour set on a type wins on LED boards', () => {
  assert.equal(typeColor({ service: '普通', serviceColor: '#3060ffff', serviceLedColor: '#ff3030' }), LED.red);
  assert.equal(typeColor({ service: '普通', serviceColor: '#ff9a1aff', serviceColorSet: true }), LED.orange);
  assert.equal(typeColor({ service: '普通', serviceColor: '#888888ff' }), LED.green);
});
