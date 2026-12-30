import test from 'node:test';
import assert from 'node:assert/strict';
import { createInputTestHarness } from './input_test_harness.mjs';
import { MOUSE_BUTTON_DOWN, MOUSE_BUTTON_UP, TOUCH_CANCEL, TOUCH_DOWN, TOUCH_MOVE, TOUCH_POINTER_DOWN, TOUCH_UP } from '../js/protocol.js';

test('a late clipboard image conversion and completed composition cannot enter a reconnected cast', async () => {
  const images = [];
  const h = createInputTestHarness({ onImageClipboard: bytes => images.push(bytes) });
  try {
    let decode;
    h.fireIme('compositionstart');
    const pending = h.fireIme('paste', { clipboardData: {
      items: [{ type: 'image/png', getAsFile: () => ({
        type: 'image/png', arrayBuffer: () => new Promise(resolve => { decode = resolve; })
      }) }]
    } });
    h.ctrl.setEnabled(false);
    h.ctrl.setEnabled(true);
    decode(new Uint8Array([1, 2, 3]).buffer);
    await pending;
    h.fireIme('compositionend', { data: 'stale' });
    h.imeStub.value = 'stale';
    h.fireIme('input', { inputType: 'insertFromComposition' });
    assert.deepEqual(images, []);
    assert.deepEqual(h.texts, []);
    h.fireIme('compositionstart');
    h.fireIme('compositionend', { data: '新连接' });
    assert.equal(h.texts[0].text, '新连接');
  } finally { h.cleanup(); }
});

test('another pen or mouse pointer cannot release, inherit, or cancel a held pointer lease', () => {
  const h = createInputTestHarness();
  const mouse = {pointerType:'mouse',pointerId:1,clientX:400,clientY:400};
  const pen = {...mouse,pointerType:'pen',pointerId:7};
  try {
    for (let i = 0; i < 100; i++) {
      h.mice.length = 0;
      h.fireCanvas('pointerdown', {...mouse,button:0,buttons:1});
      h.fireCanvas('pointermove', {...pen,button:-1,buttons:0});
      h.fireCanvas('pointerleave', {...pen,button:-1,buttons:0});
      h.fireCanvas('pointerdown', {...pen,button:2,buttons:2});
      h.fireCanvas('pointercancel', pen);
      h.fireCanvas('lostpointercapture', pen);
      h.fireCanvas('pointerup', {...pen,button:0,buttons:0});
      h.fireCanvas('pointermove', {...mouse,button:-1,buttons:1});
      h.fireCanvas('pointerup', {...mouse,button:0,buttons:0});
      const edges=h.mice.filter(e=>e.action===MOUSE_BUTTON_DOWN || e.action===MOUSE_BUTTON_UP);
      assert.deepEqual(edges.map(e=>[e.action,e.buttons]), [[MOUSE_BUTTON_DOWN,1],[MOUSE_BUTTON_UP,0]]);
      assert.ok(h.mice.some(e=>e.action===0 && e.buttons===1));
      assert.ok(h.mice.every(e=>e.action===MOUSE_BUTTON_DOWN || e.action===MOUSE_BUTTON_UP || e.action===0));
    }
    h.ctrl.setPrimaryLeftAsTouch(true);
    h.fireCanvas('pointerdown',{...mouse,button:0,buttons:1});
    h.fireCanvas('lostpointercapture',pen);
    h.fireCanvas('pointerup',{...mouse,button:0,buttons:0});
    assert.deepEqual(h.touches.map(t=>t.action),[TOUCH_DOWN,TOUCH_UP]);
  } finally { h.cleanup(); }
});

test('100 interrupted gestures never revive released or unaccepted browser touches', () => {
  const h = createInputTestHarness();
  const finger = (identifier, clientX = 500, clientY = 500) => ({ identifier, clientX, clientY });
  try {
    for (let i = 0; i < 100; i++) {
      h.touches.length = 0;
      const a = finger(50000 + i * 2);
      const b = finger(50001 + i * 2);
      const every = [a, b];
      h.fireCanvas('touchstart', { touches: every, changedTouches: every });
      if (i % 3 === 0) h.fireWin('blur');
      else if (i % 3 === 1) h.fireCanvas('touchcancel', { touches: [b], changedTouches: [a] });
      else {
        h.ctrl.setEnabled(false);
        h.ctrl.setEnabled(true);
      }
      h.fireCanvas('touchmove', { touches: every, changedTouches: [b] });
      h.fireCanvas('touchend', { touches: [], changedTouches: every });
      h.ctrl.flushPendingMove();
      assert.deepEqual(h.touches.map(t => t.action), [TOUCH_DOWN, TOUCH_POINTER_DOWN, TOUCH_CANCEL]);
      assert.deepEqual(h.touches[2].pointers.map(p => p.pointerId), [0, 1]);
      assert.equal(h.ctrl.activeTouches.size, 0);
    }
  } finally { h.cleanup(); }
});

test('letterbox and excess contacts never start remote touches or mouse actions', () => {
  const h = createInputTestHarness();
  try {
    h.ctrl.canvas.getBoundingClientRect = () => ({ left: 0, top: 0, width: 1000, height: 1000 });
    const gutter = { identifier: 99, clientX: 100, clientY: 10 };
    const fingers = Array.from({ length: 11 }, (_, i) => ({ identifier: i + 5000, clientX: 500, clientY: 500 + i }));
    h.fireCanvas('touchstart', { touches: [gutter], changedTouches: [gutter] });
    h.fireCanvas('touchstart', { touches: [gutter, ...fingers], changedTouches: fingers });
    assert.equal(h.touches.length, 10);
    h.fireCanvas('touchmove', { touches: [gutter, ...fingers], changedTouches: [gutter] });
    h.ctrl.flushPendingMove();
    assert.equal(h.touches.at(-1).action, TOUCH_MOVE);
    assert.deepEqual(h.touches.at(-1).pointers.map(p => p.pointerId), Array.from({ length: 10 }, (_, i) => i));
    h.fireCanvas('touchend', { touches: [], changedTouches: [gutter, ...fingers] });
    assert.equal(h.touches.at(-1).action, TOUCH_UP);
    assert.equal(h.ctrl.activeTouches.size, 0);
    const event = { pointerType: 'mouse', pointerId: 1, clientX: 500, clientY: 10, button: 0 };
    h.fireCanvas('pointerdown', { ...event, buttons: 1 });
    h.fireCanvas('pointerup', { ...event, buttons: 0 });
    assert.equal(h.mice.length, 0);
  } finally { h.cleanup(); }
});

test('mouse pointermove chord edges and capture loss never leave a button or emulated tap', () => {
  const h = createInputTestHarness();
  const event = { pointerType: 'mouse', pointerId: 1, clientX: 500, clientY: 500 };
  try {
    h.fireCanvas('pointerdown', { ...event, button: 0, buttons: 1 });
    h.fireCanvas('pointermove', { ...event, button: 2, buttons: 3 });
    h.fireCanvas('pointermove', { ...event, button: 0, buttons: 2 });
    h.fireCanvas('pointerup', { ...event, button: 2, buttons: 0 });
    const edges = h.mice.filter(m => m.action === MOUSE_BUTTON_DOWN || m.action === MOUSE_BUTTON_UP);
    assert.deepEqual(edges.map(m => [m.action, m.actionButton, m.buttons]), [
      [MOUSE_BUTTON_DOWN, 1, 1], [MOUSE_BUTTON_DOWN, 2, 3],
      [MOUSE_BUTTON_UP, 1, 2], [MOUSE_BUTTON_UP, 2, 0],
    ]);
    h.ctrl.setPrimaryLeftAsTouch(true);
    h.fireCanvas('pointerdown', { ...event, button: 0, buttons: 1 });
    h.fireCanvas('lostpointercapture', { ...event, buttons: 1 });
    h.fireCanvas('pointerup', { ...event, button: 0, buttons: 0 });
    assert.deepEqual(h.touches.map(t => t.action), [TOUCH_DOWN, TOUCH_CANCEL]);
  } finally { h.cleanup(); }
});
