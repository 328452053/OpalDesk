import test from 'node:test';
import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import * as wire from '../js/protocol.js';

const shared = new URL('../../../shared/opalcast/', import.meta.url);
const spec = JSON.parse(readFileSync(new URL('wire.json', shared), 'utf8'));
const rows = readFileSync(new URL('test-vectors/frames.tsv', shared), 'utf8')
  .split(/\r?\n/).filter(line => line && !line.startsWith('#'));

test('Windows/Web exports implement the declared OpalCast frame set', () => {
  assert.equal(wire.PROTOCOL_VERSION, spec.version);
  assert.equal(wire.HEADER_SIZE, spec.headerSize);
  assert.equal(wire.MAX_PAYLOAD_LEN, spec.maxPayloadLength);
  assert.equal(Buffer.from(wire.MAGIC_BYTES).toString('ascii'), spec.magic);
  const expected = Object.fromEntries(Object.entries(spec.frames)
    .filter(([name]) => !spec.omittedDeclarations.web.includes(name))
    .map(([name, id]) => ['TYPE_' + name, id]));
  const actual = Object.fromEntries(Object.entries(wire).filter(([key]) => key.startsWith('TYPE_')));
  assert.deepEqual(actual, expected);
});

test('Windows/Web codec matches shared OpalCast golden bytes', () => {
  assert.ok(rows.length);
  for (const row of rows) {
    const [name, code, flags, timestamp, data, golden] = row.split('\t');
    const payload = Uint8Array.from(Buffer.from(data === '-' ? '' : data, 'base64'));
    const bytes = Uint8Array.from(Buffer.from(golden, 'base64'));
    const type = wire['TYPE_' + name];
    assert.equal(type, Number(code), name);
    const encoded = wire.encodeFrame(type, Number(flags), BigInt(timestamp), payload);
    assert.deepEqual(encoded, bytes, name);
    const frame = wire.decodeFrame(bytes);
    assert.equal(frame.type, type, name);
    assert.equal(frame.flags, Number(flags), name);
    assert.equal(frame.timestampUs, BigInt(timestamp), name);
    assert.deepEqual(frame.payload, payload, name);
    if (name === 'INPUT_KEY') assert.deepEqual(wire.encodeKeyEvent(1, 66, 4096, 2), payload);
    if (name === 'INPUT_TEXT') assert.deepEqual(wire.encodeTextEvent(1, 4n, '中文'), payload);
    if (name === 'SYSTEM_ACTION') assert.deepEqual(wire.encodeSystemAction(7, 1), payload);
    if (name === 'PING') assert.deepEqual(wire.encodePingPong(0x1122334455667788n), payload);
  }
});
