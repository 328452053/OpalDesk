import { TOUCH_CANCEL, TOUCH_DOWN, TOUCH_POINTER_DOWN, TOUCH_POINTER_UP, TOUCH_UP } from './protocol.js';

// Android accepts at most ten simultaneous contacts on this input path.
// Browser identifiers can be much larger than Android pointer IDs.
const CONTACT_LIMIT = 10;

function nextPointerId(active) {
  const used = new Set(Array.from(active.values(), p => p.pointerId));
  for (let id = 0; id < CONTACT_LIMIT; id++) {
    if (!used.has(id)) return id;
  }
  return null;
}

function updateOwnedContacts(controller, touches) {
  for (const finger of touches) {
    const previous = controller.activeTouches.get(finger.identifier);
    if (!previous) continue;
    const pos = controller.mapClientPoint(finger.clientX, finger.clientY);
    if (pos) {
      controller.activeTouches.set(finger.identifier, { ...previous, ...pos, pressure: finger.force || 1 });
    }
  }
}

function acceptNewContacts(controller, changed) {
  for (const finger of changed) {
    if (controller.activeTouches.has(finger.identifier)) continue;
    const pos = controller.mapNewContact(finger.clientX, finger.clientY);
    const pointerId = nextPointerId(controller.activeTouches);
    if (!pos || pointerId === null) continue;
    const point = { pointerId, ...pos, pressure: finger.force || 1 };
    controller.activeTouches.set(finger.identifier, point);
    const pointers = Array.from(controller.activeTouches.values());
    controller.positionImeBridge(finger.clientX, finger.clientY);
    controller.onTouch(pointers.length === 1 ? TOUCH_DOWN : TOUCH_POINTER_DOWN, pointers.length - 1, pointers);
  }
}

function finishContacts(controller, changed) {
  for (const finger of changed) {
    const point = controller.activeTouches.get(finger.identifier);
    if (!point) continue;
    const pointerIndex = Array.from(controller.activeTouches.keys()).indexOf(finger.identifier);
    controller.activeTouches.set(finger.identifier, { ...point, pressure: 0 });
    const pointers = Array.from(controller.activeTouches.values());
    controller.activeTouches.delete(finger.identifier);
    controller.onTouch(pointers.length === 1 ? TOUCH_UP : TOUCH_POINTER_UP, pointerIndex, pointers);
  }
}

function cancelContacts(controller) {
  const pointers = Array.from(controller.activeTouches.values(), p => ({ ...p, pressure: 0 }));
  controller.activeTouches.clear();
  if (pointers.length) controller.onTouch(TOUCH_CANCEL, 0, pointers);
}

export function routeTouchContacts(controller, event, type) {
  if (type !== 'move') controller.flushPendingMove();
  if (type === 'cancel') {
    if (Array.from(event.changedTouches).some(f => controller.activeTouches.has(f.identifier))) {
      cancelContacts(controller);
    }
    return;
  }
  if (controller.primaryTouchPointerId !== null) return;
  const current = Array.from(event.touches);
  const reported = new Set([...current, ...Array.from(event.changedTouches)].map(t => t.identifier));
  if (Array.from(controller.activeTouches.keys()).some(id => !reported.has(id))) {
    controller.cancelPendingMove();
    cancelContacts(controller);
    if (type !== 'start') return;
  }
  updateOwnedContacts(controller, current);
  if (type === 'start') {
    acceptNewContacts(controller, Array.from(event.changedTouches));
  } else if (type === 'move') {
    const pointers = Array.from(controller.activeTouches.values());
    if (pointers.length) controller.queueCoalescedMove({ kind: 'touch', pointers });
  } else {
    updateOwnedContacts(controller, Array.from(event.changedTouches));
    finishContacts(controller, Array.from(event.changedTouches));
  }
}
