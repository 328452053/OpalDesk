import test from 'node:test';
import assert from 'node:assert/strict';
import { askFileAction, captureFileMutation, isRemoteEntryName } from '../js/file_action_dialog.js';
import { hasBlockingModalOpen } from '../js/input_mapper.js';

test('invalid names do not silently transform into a different file path', () => {
  for (const name of ['', '.', '..', ' .. ', 'a/b', 'a\\b', 'x\u0000', 'x\u007f', 'x'.repeat(256)]) {
    assert.equal(isRemoteEntryName(name), false, JSON.stringify(name));
  }
  assert.equal(isRemoteEntryName('照片 2026.png'), true);
});

test('a file mutation captures the original route and invalidates on directory/session replacement', () => {
  let online = true;
  const browser = {client: {}, route: {isOnline: () => online}, currentPath: '/sdcard/a', directoryGeneration: 4};
  const original = captureFileMutation(browser);
  assert.equal(original.current(), true);
  browser.directoryGeneration++;
  assert.equal(original.current(), false);
  assert.equal(original.sameDirectory(), true);
  const beforeDisconnect = captureFileMutation(browser);
  online = false;
  assert.equal(beforeDisconnect.current(), false);
  browser.route = {isOnline: () => true};
  browser.client = {};
  assert.equal(beforeDisconnect.current(), false);
  assert.notEqual(beforeDisconnect.client, browser.client);
});

function fakeDocument() {
  const doc = {nodes: [], activeElement: null};
  function node(tag) {
    return {
      tag, children: [], listeners: {}, attrs: {}, isConnected: true,
      setAttribute(k,v) { this.attrs[k] = v; },
      append(...items) { this.children.push(...items); },
      addEventListener(k,cb) { this.listeners[k] = cb; },
      focus() { doc.activeElement = this; },
      select() { this.selected = true; },
      showModal() { this.open = true; },
      close() { this.open = false; this.listeners.close?.(); },
      remove() { this.isConnected = false; },
    };
  }
  doc.createElement = tag => { const n = node(tag); doc.nodes.push(n); return n; };
  doc.body = node('body');
  doc.activeElement = node('trigger');
  doc.querySelector = () => doc.nodes.find(n => n.tag === 'dialog' && n.open);
  return doc;
}

test('destructive modal defaults to cancel, blocks remote input and restores the opener', async () => {
  const doc = fakeDocument(), opener = doc.activeElement;
  const previousDocument = globalThis.document;
  globalThis.document = doc;
  try {
    const answer = askFileAction({title:'Delete', message:'Cannot be undone', destructive:true, actionLabel:'Delete'});
    const dialog = doc.nodes.find(n => n.tag === 'dialog');
    assert.equal(doc.activeElement.type, 'button');
    assert.equal(hasBlockingModalOpen(), true);
    assert.equal(await askFileAction({title:'Another', actionLabel:'OK'}), null);
    // An escape/cancel never authorizes the destructive operation.
    dialog.close();
    assert.equal(await answer, null);
    assert.equal(doc.activeElement, opener);
    assert.equal(hasBlockingModalOpen(), false);
  } finally {
    if (previousDocument) globalThis.document = previousDocument;
    else delete globalThis.document;
  }
});

test('form keeps an invalid rename open, then returns the exact validated name', async () => {
  const doc = fakeDocument();
  const answer = askFileAction({owner:doc, title:'Rename', initialName:'Old', actionLabel:'Rename'});
  const input = doc.nodes.find(n => n.tag === 'input');
  const form = doc.nodes.find(n => n.tag === 'form');
  input.value = '../other';
  form.listeners.submit({preventDefault() {}});
  assert.equal(input.attrs['aria-invalid'], 'true');
  assert.ok(doc.querySelector());
  input.value = '新文件';
  form.listeners.submit({preventDefault() {}});
  assert.equal(await answer, '新文件');
});
