import { OpalInputController } from '../js/input_mapper.js';

export function createInputTestHarness({ isInputBlocked = () => false, onImageClipboard } = {}) {
  const canvasListeners = new Map();
  const imeListeners = new Map();
  const winListeners = new Map();
  const docListeners = new Map();
  const canvasStub = {
    addEventListener(type, fn) { canvasListeners.set(type, fn); },
    removeEventListener(type) { canvasListeners.delete(type); },
    setPointerCapture() {},
    getBoundingClientRect: () => ({ left: 0, top: 0, width: 1920, height: 1080 }),
  };
  const imeStub = {
    id: 'imeBridge',
    tagName: 'TEXTAREA',
    value: '',
    inputMode: '',
    style: {},
    setAttribute() {},
    focus() { globalThis.document.activeElement = imeStub; },
    blur() { globalThis.document.activeElement = null; },
    addEventListener(type, fn) { imeListeners.set(type, fn); },
    removeEventListener(type) { imeListeners.delete(type); },
  };
  globalThis.window = {
    innerWidth: 1920,
    innerHeight: 1080,
    addEventListener(type, fn) { winListeners.set(type, fn); },
    removeEventListener(type) { winListeners.delete(type); },
  };
  globalThis.document = {
    activeElement: imeStub,
    body: { tagName: 'BODY' },
    hidden: false,
    addEventListener(type, fn) { docListeners.set(type, fn); },
    removeEventListener(type) { docListeners.delete(type); },
  };

  let fakeNow = 1000;
  const keys = [];
  const texts = [];
  const mice = [];
  const touches = [];

  const ctrl = new OpalInputController(canvasStub, imeStub, {
    getRemoteSize: () => ({ width: 1920, height: 1080 }),
    onMouse: (action, x, y, buttons, actionButton) => mice.push({ action, x, y, buttons, actionButton }),
    onTouch: (action, idx, pointers) => touches.push({ action, idx, pointers }),
    onKey: (action, code, meta, repeat) => keys.push({ action, code, meta, repeat }),
    onText: (text, commit) => texts.push({ text, commit }),
    onImageClipboard,
    isInputBlocked,
    virtualKeyboardDevice: false,
    now: () => fakeNow,
  });
  ctrl.attach();
  ctrl.setEnabled(true);

  return {
    ctrl,
    imeStub,
    keys,
    texts,
    mice,
    touches,
    advanceTime: (ms) => { fakeNow += ms; },
    fireCanvas: (type, ev) => canvasListeners.get(type)({ preventDefault() {}, ...ev }),
    fireIme: (type, ev = {}) => imeListeners.get(type)({ preventDefault() {}, ...ev }),
    fireWin: (type, ev = {}) => winListeners.get(type)({ preventDefault() {}, ...ev }),
    fireDoc: (type, ev = {}) => docListeners.get(type)(ev),
    cleanup() {
      ctrl.detach();
      delete globalThis.window;
      delete globalThis.document;
    },
  };
}
