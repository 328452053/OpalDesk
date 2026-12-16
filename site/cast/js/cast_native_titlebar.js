import { SESSION_ROLE_DESKTOP } from './protocol.js';

const $ = id => document.getElementById(id);

export function castTitlebarMetrics(value) {
  const { height, captionInset } = value ?? {};
  if (!Number.isInteger(height) || height < 16 || height > 64
      || !Number.isInteger(captionInset) || captionInset < 70 || captionInset > 320) return null;
  return { height, captionInset };
}

export function defaultFloatingToolbar(saved, hasTitlebar, nativeFullscreen) {
  if (saved === '0') return false;
  if (saved === '1') return true;
  return !(hasTitlebar || nativeFullscreen);
}

export function bindCastNativeTitlebar(app) {
  if (!app.desktop?.enabled || typeof app.desktop.invoke !== 'function') return;
  const stage = $('stageView');
  const toolbar = $('stageToolbar');
  let active = false;
  let metrics = null;
  let generation = 0;
  let queued = Promise.resolve();
  let resizeTimer;

  function present(next) {
    const changed = Boolean(next) !== Boolean(metrics);
    metrics = next;
    app.hasNativeCastTitlebar = Boolean(next);
    if (next) {
      stage.style.setProperty('--cast-caption-height', next.height + 'px');
      stage.style.setProperty('--cast-caption-inset', next.captionInset + 'px');
      toolbar.inert = false;
    }
    stage.classList.toggle('cast-native-caption', Boolean(next));
    if (changed) app.refreshReceiverToolbarPreference?.();
    if (!next) app.repositionToolbar?.();
  }

  async function update(version, shouldEnable) {
    if (version !== generation || (!shouldEnable && !active)) return;
    try {
      const result = await app.desktop.invoke('set_cast_titlebar', { enabled: shouldEnable });
      const next = shouldEnable ? castTitlebarMetrics(result) : null;
      active = shouldEnable && result !== null;
      if (version === generation) present(next);
    } catch (error) {
      app.diagnostics?.log?.('W', 'Toolbar', 'Windows caption unavailable: ' + String(error));
      if (version === generation) present(null);
    }
  }

  const sync = ({ suspend = false } = {}) => {
    const shouldEnable = !suspend && app.authenticated && !stage.hidden && !app.castPreviewActive
      && !app.isNativeFullscreen && app.sessionRole === SESSION_ROLE_DESKTOP
      && app.savedReceiverToolbar !== '1';
    const version = ++generation;
    if (!shouldEnable) present(null);
    queued = queued.then(() => update(version, shouldEnable));
    return queued;
  };

  app.syncNativeCastTitlebar = sync;
  new MutationObserver(() => sync()).observe(stage, { attributes: true, attributeFilter: ['hidden'] });
  window.addEventListener('resize', () => {
    clearTimeout(resizeTimer);
    resizeTimer = setTimeout(sync, 120);
  });
  sync();
}
