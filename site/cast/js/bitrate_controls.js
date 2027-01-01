import { PRESET_BITRATE_KBPS } from './desktop_bridge_policy.js';

const $ = id => document.getElementById(id);

// Build both surfaces before restoring preferences or localizing the page.
export function mountBitrateControls() {
  for (const scope of ['cast', 'live']) {
    const select = $(scope + 'BitrateSelect');
    const host = $(scope + 'BitrateSteps');
    if (!select || !host || select.options.length) continue;
    function add(value, label, key) {
      const option = new Option(label, value);
      if (key) option.dataset.i18n = key;
      select.add(option);
    }
    const live = scope === 'live';
    add('auto', 'Auto', live ? 'stage.bitrateAutoLive' : 'cast.bitrateAuto');
    for (const kbps of PRESET_BITRATE_KBPS) {
      const mbps = kbps / 1000;
      add(String(kbps), mbps + ' Mbps', live ? null : 'cast.bitrate' + mbps);
    }
    add('custom', 'Custom', 'cast.bitrateCustom');
    const range = document.createElement('input');
    range.type = 'range';
    range.min = '0';
    range.step = '1';
    range.id = scope + 'BitrateRange';
    range.setAttribute('aria-labelledby', scope + 'RateLabel');
    const output = document.createElement('output');
    output.htmlFor.add(range.id);
    host.append(range, output);
  }
}

// Always use the original select's change handler for persistence and live resize.
export function syncBitrateSteps(scope, select) {
  const range = $(scope + 'BitrateRange');
  if (!range) return;
  const steps = $(scope + 'BitrateSteps');
  const position = PRESET_BITRATE_KBPS.indexOf(Number(select.value));
  steps.hidden = position < 0;
  if (steps.hidden) return;
  const show = () => {
    const value = PRESET_BITRATE_KBPS[range.value] / 1000 + ' Mbps';
    steps.querySelector('output').value = value;
    range.setAttribute('aria-valuetext', value);
  };
  range.max = String(PRESET_BITRATE_KBPS.length - 1);
  range.value = String(position);
  range.oninput = show;
  range.onchange = () => {
    const next = String(PRESET_BITRATE_KBPS[range.value]);
    if (next === select.value) return;
    select.value = next;
    select.dispatchEvent(new Event('change', { bubbles: true }));
  };
  range.onpointercancel = () => {
    range.value = String(position);
    show();
  };
  show();
}
