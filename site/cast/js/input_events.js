import {
  KEY_DOWN,
  KEY_UP,
  MOUSE_BUTTON_DOWN,
  MOUSE_BUTTON_UP,
  MOUSE_HOVER_EXIT,
  MOUSE_SCROLL,
  TOUCH_CANCEL,
  TOUCH_DOWN,
  TOUCH_UP,
} from './protocol.js';
import {
  domButtonToAndroidMask,
  domButtonsToAndroidMask,
  isAltGraphKeyEvent,
  isImeCompositionOrNonAsciiKey,
  isImeToggleShortcut,
  isModifierDomCode,
  mapDomKeyboardEvent,
  shouldPreventDefaultForKeyEvent,
} from './input_keymap.js';

import { attachStageFileDrop } from './stage_file_drop.js';
import { routeTouchContacts } from './input_touch_contacts.js';

const COMPOSITION_DEDUP_WINDOW_MS = 120;
const SAFARI_POST_COMP_ENTER_WINDOW_MS = 50;
const PASTE_MODIFIER_CODES = ['ControlLeft', 'ControlRight', 'MetaLeft', 'MetaRight'];

async function convertImageFileToPngBytes(file) {
  if (!file) return null;
  if (file.type === 'image/png') {
    return new Uint8Array(await file.arrayBuffer());
  }
  if (typeof createImageBitmap !== 'function' || typeof document === 'undefined') {
    return null;
  }
  const bitmap = await createImageBitmap(file);
  try {
    const canvas = document.createElement('canvas');
    canvas.width = bitmap.width;
    canvas.height = bitmap.height;
    const ctx = canvas.getContext('2d');
    if (!ctx) return null;
    ctx.drawImage(bitmap, 0, 0);
    const pngBlob = await new Promise((resolve) => canvas.toBlob(resolve, 'image/png'));
    if (!pngBlob) return null;
    return new Uint8Array(await pngBlob.arrayBuffer());
  } finally {
    try { bitmap.close(); } catch {}
  }
}

// A mouse generates PointerEvent down/up only for its first/last held button.
// Additional chord edges arrive as pointermove; never acquire a new remote
// sequence merely because a still-held physical button appears after blur.
function syncMouseChord(controller, event, point) {
  if (!controller.pressedMouseButtons || !Number.isInteger(event.buttons)) return;
  const physical = domButtonsToAndroidMask(event.buttons);
  const lost = controller.pressedMouseButtons & ~physical;
  const changed = Number.isInteger(event.button) && event.button >= 0
    ? domButtonToAndroidMask(event.button) : 0;
  const acquired = physical & changed & ~controller.pressedMouseButtons;
  if (!lost && !acquired) return;
  controller.flushPendingMove();
  for (let pending = lost; pending; pending &= pending - 1) {
    const bit = pending & -pending;
    controller.pressedMouseButtons &= ~bit;
    controller.onMouse(MOUSE_BUTTON_UP, point.x, point.y, controller.pressedMouseButtons, bit, 0, 0);
  }
  if (acquired && controller.pressedMouseButtons && !(controller.primaryLeftAsTouch && acquired === 1)) {
    controller.pressedMouseButtons |= acquired;
    controller.onMouse(MOUSE_BUTTON_DOWN, point.x, point.y, controller.pressedMouseButtons, acquired, 0, 0);
  }
  if (!controller.pressedMouseButtons) controller.mousePointerOwner = null;
}

export function attachInputEvents(controller) {
    const add = (el, type, fn, opts) => {
      if (!el || typeof el.addEventListener !== 'function') return;
      el.addEventListener(type, fn, opts);
      controller.boundHandlers.push([el, type, fn, opts]);
    };

    add(controller.canvas, 'contextmenu', (e) => {
      if (controller.enabled) e.preventDefault();
    });

    const preventAuxMouseDefault = (e) => {
      if (!controller.enabled) return;
      if (e.button === 1 || e.button >= 3) {
        e.preventDefault();
      }
    };
    add(controller.canvas, 'auxclick', preventAuxMouseDefault);
    add(controller.canvas, 'mousedown', preventAuxMouseDefault);
    add(controller.canvas, 'mouseup', preventAuxMouseDefault);

    add(controller.canvas, 'pointerdown', (e) => {
      if (!controller.enabled || e.pointerType === 'touch') return;
      if (controller.isInputBlocked()) {
        controller.releaseAllInputs();
        return;
      }
      const pt = controller.mapNewContact(e.clientX, e.clientY);
      if (!pt) return;
      const emulating = controller.primaryLeftAsTouch && e.button === 0;
      if (emulating && (controller.primaryTouchPointerId !== null || controller.activeTouches.size)) return;
      if (!emulating && controller.mousePointerOwner && !controller.ownsMousePointer(e)) return;
      controller.onUserGesture();
      e.preventDefault();
      controller.flushPendingMove();
      try { controller.canvas.setPointerCapture(e.pointerId); } catch {}

      if (emulating) {
        controller.primaryTouchPointerId = e.pointerId;
        controller.primaryTouchPointerType = e.pointerType;
        controller.lastTouchPt = pt;
        controller.onTouch(TOUCH_DOWN, 0, [{ pointerId: 0, x: pt.x, y: pt.y, pressure: 1.0 }]);
      } else {
        const actionButton = domButtonToAndroidMask(e.button);
        if (!actionButton || (controller.pressedMouseButtons & actionButton)) return;
        controller.mousePointerOwner = { id: e.pointerId, type: e.pointerType };
        controller.lastMousePt = pt;
        controller.pressedMouseButtons |= actionButton;
        controller.onMouse(
          MOUSE_BUTTON_DOWN,
          pt.x,
          pt.y,
          controller.pressedMouseButtons,
          actionButton,
          0,
          0
        );
      }
      if (controller.composing) {
        controller._resetImeCompositionState(false);
      }
      if (e.pointerType === 'mouse' && controller.virtualKeyboardDevice && !controller.softKeyboardOpen) {
        controller.applyImeInputMode('text');
      }
      controller.positionImeBridge(e.clientX, e.clientY);
      controller.focusIme();
    });

    add(controller.canvas, 'pointermove', (e) => {
      if (!controller.enabled || e.pointerType === 'touch') return;
      if (controller.isInputBlocked()) {
        controller.releaseAllInputs();
        return;
      }
      const ownsPrimary = controller.ownsPrimaryTouch(e);
      if (!ownsPrimary && controller.mousePointerOwner && !controller.ownsMousePointer(e)) return;
      if (!ownsPrimary && controller.primaryTouchPointerId !== null && !controller.ownsMousePointer(e)) return;
      const dragging = ownsPrimary || controller.ownsMousePointer(e);
      const pt = dragging
        ? controller.mapClientPoint(e.clientX, e.clientY)
        : controller.mapNewContact(e.clientX, e.clientY);
      if (!pt) return;
      if (ownsPrimary) {
        if ((e.buttons & 1) === 0) {
          controller.flushPendingMove();
          controller.primaryTouchPointerId = null;
          controller.primaryTouchPointerType = null;
          controller.lastTouchPt = pt;
          controller.onTouch(TOUCH_UP, 0, [{ pointerId: 0, x: pt.x, y: pt.y, pressure: 0 }]);
          return;
        }
        controller.lastTouchPt = pt;
        controller.queueCoalescedMove({
          kind: 'touch',
          pointers: [{ pointerId: 0, x: pt.x, y: pt.y, pressure: 1.0 }],
        });
        return;
      }
      controller.lastMousePt = pt;
      syncMouseChord(controller, e, pt);
      controller.queueCoalescedMove({
        kind: 'mouse',
        x: pt.x,
        y: pt.y,
        buttons: controller.pressedMouseButtons,
      });
    });

    const endPrimaryTouch = (e, cancelled) => {
      if (!controller.ownsPrimaryTouch(e)) return false;
      controller.flushPendingMove();
      controller.primaryTouchPointerId = null;
      controller.primaryTouchPointerType = null;
      const pt = controller.mapClientPoint(e.clientX, e.clientY) || controller.lastTouchPt;
      if (pt) {
        controller.lastTouchPt = pt;
        controller.onTouch(cancelled ? TOUCH_CANCEL : TOUCH_UP, 0, [{ pointerId: 0, x: pt.x, y: pt.y, pressure: 0 }]);
      }
      return true;
    };

    add(controller.canvas, 'pointerup', (e) => {
      if (!controller.enabled || e.pointerType === 'touch') return;
      e.preventDefault();
      if (controller.isInputBlocked()) {
        controller.releaseAllInputs();
        return;
      }
      if (endPrimaryTouch(e, false)) return;
      if (!controller.ownsMousePointer(e)) return;
      controller.flushPendingMove();
      const pt = controller.mapClientPoint(e.clientX, e.clientY) || controller.lastMousePt;
      if (!pt) return;
      const actionButton = domButtonToAndroidMask(e.button);
      if (!actionButton || !(controller.pressedMouseButtons & actionButton)) return;
      controller.lastMousePt = pt;
      controller.pressedMouseButtons &= ~actionButton;
      if (!controller.pressedMouseButtons) controller.mousePointerOwner = null;
      controller.onMouse(
        MOUSE_BUTTON_UP,
        pt.x,
        pt.y,
        controller.pressedMouseButtons,
        actionButton,
        0,
        0
      );
    });

    add(controller.canvas, 'pointercancel', (e) => {
      if (e.pointerType === 'touch') return;
      if (!endPrimaryTouch(e, true) && controller.ownsMousePointer(e)) {
        controller.flushPendingMove();
        controller.releaseMouseButtons(controller.mapClientPoint(e.clientX, e.clientY));
      }
    });

    add(controller.canvas, 'lostpointercapture', (e) => {
      if (e.pointerType === 'touch') return;
      if (!endPrimaryTouch(e, true) && controller.ownsMousePointer(e)) {
        controller.flushPendingMove();
        controller.releaseMouseButtons(controller.mapClientPoint(e.clientX, e.clientY));
      }
    });

    add(controller.canvas, 'pointerleave', (e) => {
      if (!controller.enabled || e.pointerType === 'touch' || e.buttons !== 0 || controller.primaryTouchPointerId !== null || controller.pressedMouseButtons !== 0) return;
      controller.flushPendingMove();
      const pt = controller.mapClientPoint(e.clientX, e.clientY);
      if (pt) controller.onMouse(MOUSE_HOVER_EXIT, pt.x, pt.y, 0, 0, 0, 0);
    });

    add(
      controller.canvas,
      'wheel',
      (e) => {
        if (!controller.enabled || controller.isInputBlocked()) return;
        const pt = controller.mapNewContact(e.clientX, e.clientY);
        if (!pt) return;
        e.preventDefault();
        controller.flushPendingMove();
        // Android AXIS_VSCROLL positive scrolls up; invert DOM deltaY and normalize tick size
        const scale = e.deltaMode === 1 ? 1.0 : 1 / 48;
        const hScroll = Math.max(-8, Math.min(8, -e.deltaX * scale));
        const vScroll = Math.max(-8, Math.min(8, -e.deltaY * scale));
        controller.onMouse(MOUSE_SCROLL, pt.x, pt.y, 0, 0, hScroll, vScroll);
      },
      { passive: false }
    );

    // A TouchEvent may still contain local touches after focus loss or a cancelled gesture.
    // Only fingers that actually opened a remote contact can extend it.
    const emitTouch = (ev, type) => {
      if (!controller.enabled) return;
      ev.preventDefault();
      if (controller.isInputBlocked()) {
        controller.releaseAllInputs();
        return;
      }
      controller.onUserGesture();
      routeTouchContacts(controller, ev, type);
    };
    add(controller.canvas, 'touchstart', (e) => emitTouch(e, 'start'), { passive: false });
    add(controller.canvas, 'touchmove', (e) => emitTouch(e, 'move'), { passive: false });
    add(controller.canvas, 'touchend', (e) => emitTouch(e, 'end'), { passive: false });
    add(controller.canvas, 'touchcancel', (e) => emitTouch(e, 'cancel'), { passive: false });

    // Keyboard & CJK IME bridge
    add(controller.imeInput, 'compositionstart', () => {
      if (!controller.enabled || controller.isInputBlocked()) return;
      controller.composing = true;
      controller._setComposingVisual(Boolean(controller.imeInput?.value));
    });
    add(controller.imeInput, 'compositionupdate', (e) => {
      if (!controller.enabled || controller.isInputBlocked() || !controller.composing) return;
      const preview = (e && typeof e.data === 'string' && e.data.length > 0) ? e.data : (controller.imeInput?.value || '');
      controller._setComposingVisual(Boolean(preview));
    });
    add(controller.imeInput, 'compositionend', (e) => {
      if (!controller.enabled || controller.isInputBlocked() || !controller.composing) {
        const staleText = e.data || controller.imeInput.value;
        controller._resetImeCompositionState(true);
        controller.lastCompositionCommitText = staleText || '';
        controller.lastCompositionEndAt = controller.now();
        return;
      }
      controller.composing = false;
      controller.imeConsumedCodes.clear();
      controller._setComposingVisual(false);
      controller.lastCompositionEndAt = controller.now();
      const text = e.data || controller.imeInput.value;
      controller.imeInput.value = '';
      controller.lastCompositionCommitText = text || '';
      if (controller.enabled && text) {
        controller.onText(text, true);
      }
    });
    add(controller.imeInput, 'compositioncancel', () => {
      controller._resetImeCompositionState(false);
    });
    add(controller.imeInput, 'input', (e) => {
      if (!controller.enabled || controller.isInputBlocked()) {
        controller._resetImeCompositionState(true);
        return;
      }
      if (controller.composing || e?.isComposing || e?.inputType === 'insertCompositionText') {
        return;
      }
      const val = controller.imeInput.value;
      if (!val) return;
      controller.imeInput.value = '';
      const nowMs = controller.now();
      if (
        controller.lastCompositionCommitText
        && val === controller.lastCompositionCommitText
        && (nowMs - controller.lastCompositionEndAt) < COMPOSITION_DEDUP_WINDOW_MS
      ) {
        controller.lastCompositionCommitText = '';
        return;
      }
      const remainder = controller._stripSuppressedEchoPrefix(val, nowMs);
      if (!remainder) return;
      // Commit CJK/non-ASCII punctuation, AltGr characters, and mobile/tablet soft-keyboard text.
      controller.onText(remainder, true);
    });
    add(controller.imeInput, 'blur', () => {
      controller._resetImeCompositionState(true);
      if (controller.virtualKeyboardDevice && controller.softKeyboardOpen) {
        controller.softKeyboardOpen = false;
        controller.applyImeInputMode('none');
        controller.onSoftKeyboardStateChange(false);
      }
    });
    add(controller.imeInput, 'paste', async (e) => {
      if (!controller.enabled || controller.isInputBlocked()) return;
      const dt = e.clipboardData;
      if (!dt) return;
      controller.releaseHeldModifiers(PASTE_MODIFIER_CODES);
      const imgItem = Array.from(dt.items || []).find((it) => it.type && it.type.startsWith('image/'));
      if (imgItem && controller.onImageClipboard) {
        e.preventDefault();
        const file = imgItem.getAsFile();
        const epoch = controller.inputEpoch;
        if (file) {
          try {
            const buf = await convertImageFileToPngBytes(file);
            if (buf?.byteLength > 0 && controller.enabled &&
                controller.inputEpoch === epoch && !controller.isInputBlocked()) {
              controller.onImageClipboard(buf);
            }
          } catch {
            // Fall through silently if browser refuses clipboard image decode
          }
        }
        return;
      }
      const text = dt.getData('text/plain');
      if (text) {
        e.preventDefault();
        controller.onText(text, true);
      }
    });

    const handleKey = (ev, action) => {
      if (!controller.enabled || ev.defaultPrevented) return;
      const code = ev.code || '';

      // Do not steal keystrokes while typing in modal search/input fields or when a modal/popover is open
      const active = typeof document !== 'undefined' ? document.activeElement : null;
      const inOtherInput = Boolean(
        active
        && active !== controller.imeInput
        && active !== document.body
        && ['INPUT', 'TEXTAREA', 'SELECT'].includes(active.tagName)
      );
      if (inOtherInput || (action === KEY_DOWN && controller.isInputBlocked())) {
        if (!(action === KEY_UP && code && controller.pressedKeys.has(code))) {
          return;
        }
      }
      if (
        action === KEY_DOWN
        && !inOtherInput
        && !controller.isInputBlocked()
        && !controller.virtualKeyboardDevice
        && active !== controller.imeInput
      ) {
        controller.focusIme();
      }

      if (isImeToggleShortcut(ev)) {
        if (action === KEY_DOWN && code) {
          controller.imeConsumedCodes.add(code);
        } else if (action === KEY_UP && code) {
          controller.imeConsumedCodes.delete(code);
        }
        return;
      }

      // Always remove IME-consumed key codes on KEY_UP even while `controller.composing` is still true.
      if (action === KEY_UP && code && controller.imeConsumedCodes.delete(code)) {
        return;
      }

      if (
        controller.composing
        || isImeCompositionOrNonAsciiKey(ev)
        || ev.key === 'AltGraph'
        || (isAltGraphKeyEvent(ev) && !isModifierDomCode(code))
      ) {
        if (action === KEY_DOWN && code) {
          controller.imeConsumedCodes.add(code);
          return;
        }
        if (!(action === KEY_UP && code && controller.pressedKeys.has(code))) {
          return;
        }
      }

      // Guard Safari's duplicate Enter keydown fired right after compositionend commits CJK text
      const nowMs = controller.now();
      if (
        action === KEY_DOWN
        && (code === 'Enter' || code === 'NumpadEnter')
        && (nowMs - controller.lastCompositionEndAt) < SAFARI_POST_COMP_ENTER_WINDOW_MS
      ) {
        controller.imeConsumedCodes.add(code);
        return;
      }

      // Let browser handle paste event cleanly when Ctrl/Cmd+V is pressed inside imeInput
      if (
        action === KEY_DOWN
        && (ev.ctrlKey || ev.metaKey)
        && !ev.altKey
        && code === 'KeyV'
        && active === controller.imeInput
      ) {
        controller.imeConsumedCodes.add('KeyV');
        controller.releaseHeldModifiers(PASTE_MODIFIER_CODES);
        return;
      }

      // On macOS, short-pressing CapsLock switches ABC <-> Chinese IME without toggling CapsLock state.
      if (code === 'CapsLock') {
        const capsNow = Boolean(ev.getModifierState && ev.getModifierState('CapsLock'));
        const capsUnchanged = capsNow === controller.lastCapsLockState;
        controller.lastCapsLockState = capsNow;
        if (controller.isMac && capsUnchanged) {
          return;
        }
      }

      const mapped = mapDomKeyboardEvent(ev, controller.isMac);
      if (!mapped) return;
      const keyId = code || `kc:${mapped.androidKeyCode}`;

      // Suppress orphaned KEY_UP when KEY_DOWN was consumed locally (shortcut, IME commit, modal).
      if (action === KEY_UP && !controller.pressedKeys.has(keyId)) {
        return;
      }

      const prevent = shouldPreventDefaultForKeyEvent(ev, {
        imeFocused: active === controller.imeInput,
        isModifier: isModifierDomCode(code),
      });
      if (prevent) {
        ev.preventDefault();
      } else if (
        action === KEY_DOWN
        && active === controller.imeInput
        && typeof ev.key === 'string'
        && ev.key.length === 1
        && /[\x20-\x7e]/.test(ev.key)
      ) {
        controller._enqueueSuppressedEcho(ev.key, nowMs);
      }

      if (action === KEY_DOWN) {
        if (code) controller.imeConsumedCodes.delete(code);
        controller.pressedKeys.set(keyId, {
          androidKeyCode: mapped.androidKeyCode,
          metaState: mapped.metaState,
          isModifier: isModifierDomCode(code),
        });
      } else if (action === KEY_UP) {
        controller.pressedKeys.delete(keyId);
      }
      controller.onKey(action, mapped.androidKeyCode, mapped.metaState, ev.repeat ? 1 : 0);
    };

    if (typeof window !== 'undefined') {
      add(window, 'keydown', (e) => handleKey(e, KEY_DOWN));
      add(window, 'keyup', (e) => handleKey(e, KEY_UP));
      add(window, 'blur', () => controller.releaseAllInputs());
      add(window, 'focus', () => {
        if (!controller.enabled || controller.isInputBlocked()) return;
        const active = typeof document !== 'undefined' ? document.activeElement : null;
        if (!active || active === document.body || !['INPUT', 'TEXTAREA', 'SELECT'].includes(active.tagName)) {
          controller.focusIme();
        }
      });
    }
    if (typeof document !== 'undefined') {
      add(document, 'visibilitychange', () => {
        if (document.hidden) {
          controller.releaseAllInputs();
        }
      });
    }

    controller.clearFileDrop = attachStageFileDrop(controller, add);
  }
