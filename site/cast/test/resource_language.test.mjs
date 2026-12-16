import test from 'node:test';
import assert from 'node:assert/strict';

import { LANGUAGE_SAMPLES } from '../js/locales/resource_samples/language_samples.js';
import { verifyLanguageEnvelope } from '../js/language_pack_verification.js';
import { canonicalLanguage, compatibleLanguageKeys, compatibleMessage, normalizeLanguagePriority, textDirection } from '../js/language_priority.js';
import {
  getLanguagePriority, getDisplayLanguage, getTrustedNativeLanguage, setLanguagePriority, setLanguagePref, t, applyDocumentI18n,
} from '../js/i18n.js';
import {
  installSampleLanguage, reloadLanguagePacks, manageInstalledLanguage, getInstalledLanguagePacks,
} from '../js/language_pack_store.js';

const encoder = new TextEncoder();
const anchors = { [LANGUAGE_SAMPLES.keyId]: LANGUAGE_SAMPLES.publicKey };
const pinned = { [LANGUAGE_SAMPLES.keyId]: LANGUAGE_SAMPLES.fixtures.map(({ digest }) => digest) };

test('real bundled signatures verify for Web and Windows, wrong pins or targets fail closed', async () => {
  const fixture = LANGUAGE_SAMPLES.fixtures[0];
  const raw = encoder.encode(fixture.envelope);
  const result = await verifyLanguageEnvelope(raw, { anchors, pinned, target: 'web' });
  assert.equal(result.pack.content.locale, 'zh-Hant');
  assert.equal(result.digest, fixture.digest);
  assert.equal((await verifyLanguageEnvelope(raw, { anchors, pinned, target: 'windows' })).pack.type, 'language');
  await assert.rejects(verifyLanguageEnvelope(raw, { anchors: {}, target: 'web' }), /Untrusted/);
  await assert.rejects(verifyLanguageEnvelope(raw, { anchors, pinned: { [LANGUAGE_SAMPLES.keyId]: [] }, target: 'web' }), /Not a bundled sample/);
  await assert.rejects(verifyLanguageEnvelope(raw, { anchors, pinned, target: 'android-host' }));
  const frame = JSON.parse(fixture.envelope);
  frame.signature = btoa(' '.repeat(64));
  await assert.rejects(verifyLanguageEnvelope(encoder.encode(JSON.stringify(frame)), { anchors, target: 'web' }), /Invalid language resource signature/);
});

test('priority keeps script distinctions, canonical names, max three, and clear text direction', () => {
  assert.deepEqual(normalizeLanguagePriority(['ZH-hant', 'zh-Hant', 'ja', 'en', 'ar']), ['zh-Hant', 'ja', 'en']);
  assert.equal(canonicalLanguage('zh-cn'), 'zh-CN');
  assert.equal(canonicalLanguage('en-u-ca-gregory'), null);
  assert.ok(!compatibleLanguageKeys('zh-TW').includes('zh'));
  assert.ok(compatibleLanguageKeys('zh-TW').includes('zh-Hant'));
  assert.deepEqual(compatibleLanguageKeys('pt-BR'), ['pt-BR', 'pt-Latn', 'pt']);
  assert.equal(textDirection('ar'), 'rtl');
  assert.equal(textDirection('en'), 'ltr');
});

test('translation arguments and localized plurals check against native message signatures', () => {
  const translated = { arg: 'count', forms: { one: '{count} fichier', other: '{count} fichiers' } };
  assert.equal(compatibleMessage(translated, '{count} files', { count: 1 }, 'fr'), '{count} fichier');
  assert.equal(compatibleMessage(translated, '{count} files', { count: 4 }, 'fr'), '{count} fichiers');
  assert.equal(compatibleMessage(translated, '{count} files', { count: '1' }, 'fr'), null);
  assert.equal(compatibleMessage('Hello {other}', 'Hello {name}', { name: 'Device' }, 'en'), null);
  assert.equal(compatibleMessage(' ', 'Hello', {}, 'en'), null);
});

test('verified packs survive storage restore, and search each locale before the third or trusted fallback', async () => {
  const map = new Map();
  globalThis.localStorage = {
    getItem: (key) => map.get(key) ?? null,
    setItem: (key, value) => map.set(key, value),
  };

  setLanguagePref('zh-CN', { persist: false });
  assert.deepEqual(getLanguagePriority(), ['zh-CN']);
  setLanguagePriority(['zh-Hant', 'ja', 'en']);
  assert.equal(getDisplayLanguage(), 'zh-Hant');
  assert.equal(getTrustedNativeLanguage(), 'en');
  for (const {id} of LANGUAGE_SAMPLES.fixtures) await installSampleLanguage(id);
  assert.equal(t('workspace.deviceLibrary'), '裝置'); // First.
  assert.equal(t('workspace.toolsHeading'), 'デバイスのツール'); // Second.
  assert.equal(t('workspace.manualDevice'), 'Connect by address'); // Third.
  assert.equal(t('workspace.selectDevice', {name: 'Pad'}), '開啟 \u2068Pad\u2069');
  assert.equal(t('tofu.approveBtn'), 'Trust & Connect');
  assert.equal(t('workspace.deviceLibrary', null, 'zh-CN'), '设备');
  await reloadLanguagePacks();
  assert.equal(getInstalledLanguagePacks().length, 2);

  await manageInstalledLanguage(LANGUAGE_SAMPLES.fixtures[0].id, 'disable');
  assert.equal(t('workspace.deviceLibrary'), 'デバイス');
  await manageInstalledLanguage(LANGUAGE_SAMPLES.fixtures[1].id, 'remove');
  assert.equal(t('workspace.deviceLibrary'), 'Devices');
  assert.deepEqual(getLanguagePriority(), ['zh-Hant', 'ja', 'en']);
  await installSampleLanguage(LANGUAGE_SAMPLES.fixtures[1].id);
  assert.equal(t('workspace.toolsHeading'), 'デバイスのツール');

  setLanguagePriority(['ar', 'ja', 'en']);
  const doc = { documentElement: {}, querySelectorAll: () => [] };
  applyDocumentI18n(doc);
  assert.equal(doc.documentElement.lang, 'ar');
  assert.equal(doc.documentElement.dir, 'rtl');
  delete globalThis.localStorage;
});
