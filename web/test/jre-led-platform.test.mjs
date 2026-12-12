import test from 'node:test';
import assert from 'node:assert/strict';
import { ems, englishLines, kindOf, layoutOf, platformOf } from '../screens/jre-led-platform/board.js';

test('the type column adds only train names ending in 号', () => {
  assert.equal(kindOf({ service: '特急', name: 'ときわ64号' }), '特急ときわ64号');
  assert.equal(kindOf({ service: '普通', name: 'Unnamed Train' }), '普通');
  assert.equal(kindOf({ service: '—', name: null }), '');
});

test('the platform number is the signage own, else the first train platform', () => {
  assert.equal(platformOf({ platform: '10' }, [{ platform: '9' }]), '10');
  assert.equal(platformOf({}, [{ platform: '9番線' }]), '9');
  assert.equal(platformOf({}, [{ platform: '—' }]), '');
  assert.equal(platformOf({}, []), '');
});

test('half-width digits count as about half a character when LED text is narrowed', () => {
  assert.equal(ems('品川'), 2);
  assert.ok(Math.abs(ems('12:14') - 2.75) < 1e-9);
});

test('the English direction breaks before each slash', () => {
  assert.deepEqual(englishLines('for Yokohama, Odawara, Atami & Itō / Limited Express Odoriko'),
    ['for Yokohama, Odawara, Atami & Itō', '/ Limited Express Odoriko']);
  assert.deepEqual(englishLines(null), []);
});

test('the preset LED display shows two rows and the header fills its display height', () => {
  // The preset's LED display is 40 x 6.25 and its header 48 x 6: viewports 1640 x 256 and 2048 x 256.
  assert.equal(layoutOf('led', 1640, 256).rows, 2);
  const sign = layoutOf('sign', 2048, 256);
  assert.equal(sign.height * sign.scale, 256);
  assert.equal(layoutOf(undefined, 1032, 256).rows, 2);
  assert.equal(layoutOf(undefined, 512, 256).part, 'all');
  // A very wide display still shows a row, the board centred.
  const wide = layoutOf(undefined, 2048, 256);
  assert.equal(wide.rows, 1);
  assert.ok(wide.left > 0);
});
