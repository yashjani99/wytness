import { test, before } from 'node:test';
import assert from 'node:assert/strict';
import { readdirSync, readFileSync } from 'node:fs';
import { asInput, cert, description, newKey, phone, receipt, recording } from './fake-phone.js';
import { explain, verify } from '../src/verify.js';
import { parse, write } from '../src/canonical.js';
import { concat, hex, sha256 } from '../src/bytes.js';

let p, r;
before(async () => { p = await phone(); r = await recording(p); });
const run = (files, policy = p.policy, o = { online: false }) => verify(asInput(files), policy, o);
const copy = () => new Map(r.files);
const edit = (f, n, a, b) => { const t = Buffer.from(f.get(n)).toString(); assert.ok(t.includes(a)); f.set(n, Buffer.from(t.replace(a, b))); };

test('genuine recording is untouched', async () => { const x = await run(r.files); assert.equal(x.verdict, 'untouched', JSON.stringify(x)); });
test('recording sealed by the Kotlin code matches, but a PC key proves no origin', async () => {
  const d = new URL('./vectors/good/', import.meta.url);
  const x = await run(new Map(readdirSync(d).map(n => [n, readFileSync(new URL(n, d))])));
  assert.equal(x.verdict, 'origin_unproven', x.problems.join()); assert.equal(x.chunks, 3); assert.deepEqual(x.problems, []);
});
test('changed video is tampered, and named', async () => { const f = copy(); f.set('chunk-00001.mp4', new Uint8Array(3000)); const x = await run(f); assert.equal(x.verdict, 'tampered'); assert.deepEqual(x.bad, [1]); assert.match(explain(x).text, /^Piece 2 has/); assert.match(x.problems[0], /^Piece 2’s video/); });
test('changed time, mode or sensor log is tampered', async () => {
  let f = copy(); edit(f, 'chunk-00000.json', '"started_at":"x"', '"started_at":"z"'); assert.equal((await run(f)).verdict, 'tampered');
  f = copy(); edit(f, 'start.json', '"quick"', '"safety"'); assert.equal((await run(f)).verdict, 'tampered');
  f = copy(); f.set('chunk-00002.sensors.jsonl', new Uint8Array(2)); assert.deepEqual((await run(f)).bad, [2]);
});
test('missing pieces, middle and tail', async () => {
  let f = copy(); f.delete('chunk-00001.mp4'); f.delete('chunk-00001.json'); let x = await run(f); assert.equal(x.verdict, 'missing'); assert.deepEqual(x.missing, [1]);
  f = copy(); f.delete('chunk-00002.mp4'); f.delete('chunk-00002.json'); assert.deepEqual((await run(f)).missing, [2]);
});
test('no end record is flagged', async () => { const f = copy(); f.delete('end.json'); assert.equal((await run(f)).verdict, 'unfinished'); });
test('pieces from another recording on the same phone', async () => {
  const o = await recording(p, { id: 'other' }), f = copy(); for (const n of ['chunk-00001.json', 'chunk-00001.mp4']) f.set(n, o.files.get(n)); assert.equal((await run(f)).verdict, 'tampered');
});
test('no start record, or junk', async () => { const f = copy(); f.delete('start.json'); assert.equal((await run(f)).verdict, 'invalid'); f.set('start.json', Buffer.from('[]')); assert.equal((await run(f)).verdict, 'invalid'); });
test('either signature alone is not enough', async () => {
  for (const k of ['ecdsa_p256', 'ml_dsa_65']) { const f = copy(); edit(f, 'end.json', `"${k}":"`, `"x${k}":"`); assert.equal((await run(f)).verdict, 'tampered', k); }
});
test('receipt files: an unrecognised extra file is harmless', async () => { const f = copy(); f.set('notes.txt', new Uint8Array(1)); assert.equal((await run(f)).verdict, 'untouched'); });

const origin = async opts => { const q = await phone(opts), x = await recording(q, { chunks: 1 }); return run(x.files, { ...q.policy }); };
for (const [what, opts] of Object.entries({
  'software key': { level: 0 }, 'another app': { pkg: 'com.evil' }, 'copy of the app signed by someone else': { signer: new Uint8Array(32).fill(1) },
  'unlocked phone': { locked: 0 }, 'modified system': { boot: 2 }, 'imported key': { origin: 2 }, 'multi-purpose key': { purposes: [2, 3] }, 'unbound post-quantum key': { challenge: new Uint8Array(32) }, 'no proof': { chain: [] },
})) test('origin not proven: ' + what, async () => assert.equal((await origin(opts)).verdict, 'origin_unproven'));
test('test builds are never a full pass', async () => { const x = await origin({ signer: new Uint8Array(32).fill(8) }); assert.equal(x.verdict, 'origin_unproven'); const e = explain(x); assert.equal(e.tone, 'warn'); assert.match(e.text, /test version/); });
test('a video added outside the seal is pointed out', async () => { const f = copy(); f.set('chunk-00007.mp4', new Uint8Array(9)); const x = await run(f); assert.deepEqual(x.extra, ['chunk-00007.mp4']); assert.match(explain(x).notes.join(), /chunk-00007.mp4/); assert.deepEqual((await run(r.files)).extra, []); });
test('no secure chip claim when a signature fails', async () => { const f = copy(); edit(f, 'start.json', '"quick"', '"safety"'); assert.doesNotMatch(explain(await run(f)).notes.join(), /Signed by/); });
test('unknown root, revoked certificate, wrong key', async () => {
  assert.equal((await run(r.files, { ...p.policy, roots: (await phone()).policy.roots })).verdict, 'origin_unproven');
  assert.equal((await run(r.files, { ...p.policy, revoked: new Set(['2a']) })).verdict, 'origin_unproven');
  const other = await phone(); assert.equal((await run((await recording({ ...p, leaf: other.leaf })).files)).verdict, 'origin_unproven');
});
test('a real phone key cannot vouch for a fake one', async () => {
  // Attacker holds a genuine attested key and uses it to sign a made-up certificate for a PC key.
  const fake = await newKey(), c = await sha256(concat(new TextEncoder().encode('wytness-key-v1'), p.pq.publicKey));
  const forged = await cert('Fake', fake.spki, 'Leaf', p.leaf.priv, { ext: description(c) });
  const x = await recording({ ...p, leaf: fake, chain: [forged, p.leafCert, p.midCert, p.rootCert] });
  assert.equal((await run(x.files)).verdict, 'origin_unproven');
});

const net = (root, time = 1700000000, second = root) => async url => { const h = 'a'.repeat(64); return url.includes('block-height') ? { text: async () => h } : { json: async () => ({ merkle_root: url.includes('mempool') ? second : root, timestamp: time }) }; };
test('timestamps: confirmed, disagreeing, pending, for something else', async () => {
  const root = hex(concat(r.digests['end.json'], [5]).length === 33 ? Uint8Array.from(concat(await sha256(concat(r.digests['end.json'], [5])))).reverse() : []);
  const f = copy(); f.set('end.ots', receipt(r.digests['end.json'], { height: 9 }));
  let x = await run(f, p.policy, { fetcher: net(root) }); assert.equal(x.times.confirmed, '2023-11-14T22:13:20.000Z'); assert.match(explain(x).notes.join(), /everything here existed by 2023-11-14 22:13/);
  x = await run(f, p.policy, { fetcher: net('00') }); assert.equal(x.times.confirmed, null); assert.equal(x.times.unreadable, 1);
  x = await run(f, p.policy, { fetcher: net(root, 1, '00') }); assert.equal(x.times.confirmed, null);
  const sites = async url => { const b = await net(root)(url); return url.includes('mempool') && !url.includes('block-height') ? { json: async () => ({ ...(await b.json()), timestamp: 5 }) } : b; };
  x = await run(f, p.policy, { fetcher: sites }); assert.equal(x.times.confirmed, null, 'the two sites must agree on the date too');
  f.set('end.ots', receipt(r.digests['end.json'], { pending: true })); assert.equal((await run(f)).times.pending, 1);
  f.set('end.ots', receipt(r.digests['start.json'], { height: 9 })); assert.equal((await run(f)).times.unreadable, 1);
});
test('strict JSON', () => {
  for (const b of ['{"a":1,"a":2}', '1.0', '01', '[1,]', '{} x', '"\u0001"', '', '1e3', '"\\ud800"', '-0', '['.repeat(5000)]) assert.throws(() => parse(b), undefined, b);
  const t = '{"__proto__":1,"a":["\\u0001\\n é"]}'; assert.equal(write(parse(t)), t);
});

test('the shipped app identity lists our own key and the three Google Play keys, apart from test builds', async () => {
  const { policy } = await import('../src/policy.js');
  const { release, development } = policy.app;
  const play = ['bed08cc7105ae7e2a77d5092226f339c5a68199735fc98ebab243efc2d3d9b3a', '8a5afa659926f2e4df8ea17da7d82dc38b67e962fd31293d6304199f5025fbec', 'e2a34506d063dc58a9c169c1ed32643e4b1ccf22494a2b08e35e61fad3039516'];
  assert.deepEqual(release, ['d6e8a46382fae9afd35fa721be3e14c0d91eaf2f95e5c6034dabb7a36c618473', ...play]);
  assert.ok(development.every(d => !release.includes(d)));
});
