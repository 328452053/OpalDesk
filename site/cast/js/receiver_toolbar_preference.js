import { DISPLAY_MODE_DEX, SESSION_ROLE_DESKTOP } from './protocol.js';

const STORAGE_KEY = 'opalcast.receiver.toolbarVisible.v1';
const REVEAL_MS = 8000;
const TEXT_INPUT_TAGS = new Set(['INPUT', 'TEXTAREA', 'SELECT']);
const byId = (id) => document.getElementById(id);

export function isDesktopExitNotice(app, state) {
  return app.authenticated && app.sessionRole === SESSION_ROLE_DESKTOP
    && state.displayMode === DISPLAY_MODE_DEX && state.sessionEndReason === 'dex_user_exit';
}

export function isReceiverToolbarHidden(app) {
  return app.sessionRole === SESSION_ROLE_DESKTOP && app.receiverToolbarVisible === false
    && (!app.ws || app.receiverToolbarOverride !== app.ws);
}

export function syncHiddenFullscreenExits(app) {
  const main = app?.authenticated && app.sessionRole === SESSION_ROLE_DESKTOP;
  const remote = byId('hiddenExitRemoteFsBtn');
  const local = byId('hiddenExitLocalFsBtn');
  if (remote) remote.hidden = !(main && app.remoteDisplayMode === DISPLAY_MODE_DEX && app.remoteFullscreenTitle);
  if (local) local.hidden = !(main && (app.isNativeFullscreen || document.fullscreenElement));
}

export function syncReceiverToolbar(app) {
  syncHiddenFullscreenExits(app);
  const hidden = isReceiverToolbarHidden(app);
  byId('stageView')?.classList.toggle('receiver-toolbar-hidden', hidden);
  if (hidden) {
    app.cancelToolbarDrag?.();
    for (const id of ['qualityPopover', 'appsPopover']) {
      const panel = byId(id);
      if (panel) panel.hidden = true;
    }
    if (byId('stageToolbar')?.contains(document.activeElement)
        || document.activeElement === byId('stageRevealHandle')) {
      app.input?.focusIme?.();
    }
  }
}

export function clearReceiverToolbarOverride(app) {
  clearTimeout(app.receiverToolbarRevealTimer);
  app.receiverToolbarOverride = undefined;
  syncReceiverToolbar(app);
}

export function revealReceiverToolbar(app) {
  if (!app.authenticated || !app.ws || app.sessionRole !== SESSION_ROLE_DESKTOP || app.castPreviewActive) return false;
  app.receiverToolbarOverride = app.ws;
  syncReceiverToolbar(app);
  app.bumpToolbarVisibility();
  clearTimeout(app.receiverToolbarRevealTimer);
  const socket = app.ws;
  app.receiverToolbarRevealTimer = setTimeout(() => {
    if (app.ws !== socket) return;
    const controls = byId('stageToolbar');
    if (controls?.matches(':hover, :focus-within')
        || byId('qualityPopover')?.hidden === false || byId('appsPopover')?.hidden === false) {
      revealReceiverToolbar(app);
      return;
    }
    clearReceiverToolbarOverride(app);
  }, REVEAL_MS);
  return true;
}

export function bindReceiverToolbarPreference(app) {
  try { app.receiverToolbarVisible = localStorage.getItem(STORAGE_KEY) !== '0'; }
  catch { app.receiverToolbarVisible = true; }
  const check = byId('castToolbarVisibleCheck');
  if (check) {
    check.checked = app.receiverToolbarVisible;
    check.addEventListener('change', () => {
      app.receiverToolbarVisible = check.checked;
      try { localStorage.setItem(STORAGE_KEY, check.checked ? '1' : '0'); } catch {}
      clearReceiverToolbarOverride(app);
    });
  }
  syncReceiverToolbar(app);
  app.revealReceiverToolbar = () => revealReceiverToolbar(app);
  const recover = () => {
    if (app.receiverToolbarVisible === false) revealReceiverToolbar(app);
  };
  document.addEventListener('visibilitychange', () => {
    if (document.visibilityState === 'visible') recover();
  });
  document.addEventListener('fullscreenchange', () => {
    if (!document.fullscreenElement && !app.exitingLocalFullscreenViaChip) recover();
  });
  if (app.desktop?.enabled) window.addEventListener('focus', recover);
  let consumeRelease = false;
  window.addEventListener('keydown', (event) => {
    const typing = TEXT_INPUT_TAGS.has(event.target?.tagName) && event.target?.id !== 'imeBridge';
    if (typing || event.isComposing || event.code !== 'KeyY' || !event.shiftKey || event.altKey
        || !(event.ctrlKey || event.metaKey)) return;
    if (consumeRelease || revealReceiverToolbar(app)) {
      consumeRelease = true;
      event.preventDefault();
      event.stopImmediatePropagation();
    }
  }, true);
  window.addEventListener('keyup', (event) => {
    if (!consumeRelease || event.code !== 'KeyY') return;
    consumeRelease = false;
    event.preventDefault();
    event.stopImmediatePropagation();
  }, true);
  window.addEventListener('blur', () => { consumeRelease = false; });
}
