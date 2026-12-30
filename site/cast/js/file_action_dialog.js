import { t } from './i18n.js';

// Keep user-entered names as one path segment, rather than silently stripping
// separators or navigating upward when the name is "." or "..".
export function isRemoteEntryName(value) {
  if (typeof value !== 'string' || !value.trim() || value.length > 255) return false;
  const trimmed = value.trim();
  return trimmed !== '.' && trimmed !== '..' && !/[\\/\x00-\x1f\x7f-\x9f]/.test(value);
}

export function captureFileMutation(browser) {
  const { client, route, currentPath, directoryGeneration } = browser;
  const sameDirectory = () => browser.client === client && browser.route === route &&
    browser.currentPath === currentPath && route?.isOnline();
  return {
    client, path: currentPath, sameDirectory,
    current: () => sameDirectory() && browser.directoryGeneration === directoryGeneration,
  };
}

// The native Windows file window and browser workspace use the same form.
// Modal top-layer semantics isolate focus; cancel is the initial destructive focus.
export function askFileAction({ title, message = '', initialName, destructive = false, actionLabel, owner }) {
  const doc = owner || document;
  if (doc.querySelector('.file-action-dialog[open]')) return Promise.resolve(null);
  const element = (tag, className, text) => {
    const node = doc.createElement(tag);
    if (className) node.className = className;
    if (text) node.textContent = text;
    return node;
  };
  const dialog = element('dialog', 'fm-transfer-dialog glass-surface file-action-dialog');
  dialog.setAttribute('aria-label', title);
  const form = element('form', 'file-action-form');
  const body = element('div', 'file-action-body');
  const heading = element('h2', '', title);
  body.append(heading);
  if (message) body.append(element('p', 'hint-text', message));
  const hasName = typeof initialName === 'string';
  const input = hasName ? element('input', 'file-action-input') : null;
  if (input) {
    input.value = initialName;
    input.maxLength = 255;
    input.setAttribute('aria-label', title);
    body.append(input);
  }
  const error = element('p', 'hint-text file-action-error');
  error.setAttribute('role', 'alert');
  error.hidden = true;
  body.append(error);
  form.append(body);
  const actions = element('div', 'file-action-buttons');
  const cancel = element('button', 'ghost-btn', t('common.cancel'));
  cancel.type = 'button';
  const submit = element('button', destructive ? 'btn-pill danger-ghost' : 'primary-btn', actionLabel);
  submit.type = 'submit';
  actions.append(cancel, submit);
  form.append(actions);
  dialog.append(form);
  const opener = doc.activeElement;
  doc.body.append(dialog);
  return new Promise(resolve => {
    let result = null;
    dialog.addEventListener('close', () => {
      dialog.remove();
      if (opener?.isConnected) opener.focus({ preventScroll: true });
      resolve(result);
    }, { once: true });
    cancel.addEventListener('click', () => dialog.close());
    form.addEventListener('submit', event => {
      event.preventDefault();
      const name = input?.value.trim();
      if (input && !isRemoteEntryName(name)) {
        input.setAttribute('aria-invalid', 'true');
        error.textContent = t('fm.invalidEntryName');
        error.hidden = false;
        input.focus();
        return;
      }
      result = input ? name : true;
      dialog.close();
    });
    try {
      dialog.showModal();
      (input || cancel).focus({ preventScroll: true });
      input?.select();
    } catch {
      dialog.remove();
      resolve(null);
    }
  });
}
