import { test } from 'node:test';
import assert from 'node:assert/strict';
import { castTitlebarMetrics, defaultFloatingToolbar } from '../js/cast_native_titlebar.js';

test('native title metrics fail closed and require a system caption exclusion zone', () => {
  assert.deepEqual(castTitlebarMetrics({ height: 24, captionInset: 140 }), { height: 24, captionInset: 140 });
  for (const input of [null, {}, { height: 0, captionInset: 140 }, { height: 24, captionInset: 0 }]) {
    assert.equal(castTitlebarMetrics(input), null);
  }
});

test('only unset native preferences default to title controls; retain both explicit settings and Web', () => {
  assert.equal(defaultFloatingToolbar(null, false, false), true);
  assert.equal(defaultFloatingToolbar(null, true, false), false);
  assert.equal(defaultFloatingToolbar(null, false, true), false);
  assert.equal(defaultFloatingToolbar('0', false, false), false);
  assert.equal(defaultFloatingToolbar('1', true, true), true);
});
