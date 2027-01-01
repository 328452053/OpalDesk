import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import test from 'node:test';

const css = (name) => readFileSync(new URL(`../${name}`, import.meta.url), 'utf8');
const card = css('cast.css');
const settings = css('cast-settings.css');
const workspace = css('workspace.css');
const desktop = css('cast-signal.css');

test('browser and Windows Cast share the content-card geometry', () => {
  assert.match(card, /--content-card-radius:\s*22px/);
  assert.match(card, /--content-group-radius:\s*16px/);
  assert.match(card, /--content-card-bg:\s*var\(--glass-bg\)/);
  assert.match(desktop, /body\.desktop-app \{[\s\S]*--content-card-bg:/);
  assert.match(desktop, /--content-card-radius/);
});

test('settings groups are glass cards rather than a flat solid inset', () => {
  const listRule = settings.match(/#workspaceSettingsPanel \.settings-list \{[\s\S]*?\}/)?.[0] ?? '';
  assert.match(listRule, /border-radius:\s*var\(--content-card-radius\)/);
  assert.match(listRule, /background:\s*var\(--content-card-bg\)/);
  assert.match(listRule, /box-shadow:\s*var\(--content-card-shadow\)/);
  assert.doesNotMatch(listRule, /background:\s*var\(--card-top\)/);
  assert.match(settings, /#workspaceSettingsPanel \{[\s\S]*?background:\s*none/);
});

test('the Windows shell no longer substitutes its own settings radius', () => {
  assert.doesNotMatch(desktop, /body\.desktop-app \.workspace-settings-panel\s*\{/);
  assert.doesNotMatch(desktop, /\.workspace-settings-panel[^}]*border-radius:\s*18px/);
  const panel = workspace.match(/\.workspace-settings-panel \{[\s\S]*?\}/)?.[0] ?? '';
  assert.match(panel, /border-radius:\s*var\(--content-card-radius\)/);
  assert.match(panel, /background:\s*var\(--content-card-bg\)/);
});
