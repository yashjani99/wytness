// Builds recordings signed by a pretend phone with a pretend Google root, so every path can be tested.
import { ml_dsa65 } from '@noble/post-quantum/ml-dsa.js';
import { concat, hex, sha256, utf8 } from '../src/bytes.js';
import { write } from '../src/canonical.js';
const s = crypto.subtle, EC = { name: 'ECDSA', namedCurve: 'P-256' };
export const der = (tag, ...parts) => {
  const b = concat(...parts.map(p => p instanceof Uint8Array ? p : Uint8Array.from(p)));
  const n = b.length, len = n < 128 ? [n] : n < 256 ? [0x81, n] : n < 65536 ? [0x82, n >> 8, n & 255] : [0x83, n >> 16, (n >> 8) & 255, n & 255];
  return concat(Uint8Array.from(Array.isArray(tag) ? tag : [tag]), Uint8Array.from(len), b);
};
const seq = (...p) => der(0x30, ...p), int = n => der(2, [n]), enm = n => der(10, [n]), oct = b => der(4, b);
const ctx = (n, b) => der(n < 31 ? [0xa0 | n] : [0xbf, 0x80 | (n >> 7), n & 127], b);
const oid = (...b) => der(6, b), ECDSA256 = seq(oid(0x2a, 0x86, 0x48, 0xce, 0x3d, 4, 3, 2));
const name = n => seq(der(0x31, seq(oid(0x55, 4, 3), der(12, utf8(n)))));
const rawToDer = r => { const f = b => { let i = 0; while (i < b.length - 1 && !b[i]) i++; b = b.subarray(i); return der(2, b[0] & 128 ? concat([0], b) : b); }; return seq(f(r.subarray(0, 32)), f(r.subarray(32))); };
export const signDer = async (k, d) => rawToDer(new Uint8Array(await s.sign({ name: 'ECDSA', hash: 'SHA-256' }, k, d)));
export const newKey = async () => { const k = await s.generateKey(EC, true, ['sign', 'verify']); return { priv: k.privateKey, spki: new Uint8Array(await s.exportKey('spki', k.publicKey)) }; };
export async function cert(subject, spki, issuer, issuerKey, { ca = false, ext, serial = 7 } = {}) {
  const e = [];
  if (ca) e.push(seq(oid(0x55, 0x1d, 0x13), oct(seq(der(1, [255])))));
  if (ext) e.push(seq(oid(0x2b, 6, 1, 4, 1, 0xd6, 0x79, 2, 1, 17), oct(ext)));
  const t = der(0x17, utf8('200101000000Z'));
  const tbs = seq(der(0xa0, int(2)), int(serial), ECDSA256, name(issuer), seq(t, t), name(subject), spki, ...(e.length ? [der(0xa3, seq(...e))] : []));
  return seq(tbs, ECDSA256, der(3, [0], await signDer(issuerKey, tbs)));
}
export const description = (challenge, o = {}) => {
  const { level = 2, pkg = 'com.wytness.app', signer = new Uint8Array(32).fill(9), locked = 255, boot = 0, purposes = [2], origin = 0 } = o;
  const app = seq(der(0x31, seq(oct(utf8(pkg)), int(1))), der(0x31, oct(signer)));
  return seq(int(100), enm(level), int(100), enm(level), oct(challenge), oct([]), seq(ctx(709, oct(app))),
    seq(ctx(1, der(0x31, ...purposes.map(int))), ctx(702, int(origin)), ctx(704, seq(oct([1]), der(1, [locked]), enm(boot), oct([1])))));
};
const b64 = b => Buffer.from(b).toString('base64');
const toMap = v => Array.isArray(v) ? v.map(toMap) : v && typeof v === 'object' ? new Map(Object.entries(v).map(([k, x]) => [k, toMap(x)])) : v;

export async function phone(opts = {}) {
  const root = await newKey(), mid = await newKey(), leaf = await newKey(), pq = ml_dsa65.keygen();
  const challenge = opts.challenge ?? await sha256(concat(utf8('wytness-key-v1'), pq.publicKey));
  const rootCert = await cert('Root', root.spki, 'Root', root.priv, { ca: true });
  const midCert = await cert('Mid', mid.spki, 'Root', root.priv, { ca: true, serial: 0x2a });
  const leafCert = await cert('Leaf', leaf.spki, 'Mid', mid.priv, { ext: description(challenge, opts) });
  const policy = { roots: [rootCert], revoked: new Set(), app: { package: 'com.wytness.app', release: ['09'.repeat(32)], development: ['08'.repeat(32)] } };
  return { leaf, mid, pq, policy, challenge, chain: opts.chain ?? [leafCert, midCert, rootCert], leafCert, midCert, rootCert };
}
export async function recording(p, { chunks = 3, end = true, id = 'abc' } = {}) {
  const files = new Map(), digests = {}; let prev = '0'.repeat(64);
  const seal = async (n, o) => {
    const body = { ...o, v: 1, recording_id: id, prev }, bytes = utf8(write(toMap(body))), d = concat(utf8('wytness-manifest-v1\n'), bytes);
    const signatures = { ecdsa_p256: b64(await signDer(p.leaf.priv, d)), ml_dsa_65: b64(ml_dsa65.sign(d, p.pq.secretKey)) };
    files.set(n, utf8(write(toMap({ ...body, signatures })))); digests[n] = await sha256(bytes); prev = hex(digests[n]);
  };
  await seal('start.json', { type: 'start', started_at: '2026-12-21T18:09:00.000Z', mode: 'quick', device: 'Fake', app_version: '1', keys: { ecdsa_p256_spki: b64(p.leaf.spki), ml_dsa_65: b64(p.pq.publicKey), attestation: p.chain.map(b64) } });
  for (let i = 0; i < chunks; i++) {
    const n = 'chunk-0000' + i, v = new Uint8Array(3000).fill(i + 1), sen = utf8(`{"t":${i}}\n`);
    files.set(n + '.mp4', v); files.set(n + '.sensors.jsonl', sen);
    await seal(n + '.json', { type: 'chunk', chunk: i, started_at: 'x', duration_ms: 1000, sha256: hex(await sha256(v)), sensors_sha256: hex(await sha256(sen)), audio: true });
  }
  if (end) await seal('end.json', { type: 'end', ended_at: 'y', chunks, reason: 'user' });
  return { files, digests };
}
export const asInput = f => new Map([...f].map(([k, v]) => [k, async () => v]));
export function receipt(digest, { height, pending } = {}) {
  const head = Buffer.concat([Buffer.from('004f70656e54696d657374616d7073000050726f6f6600bf89e2e884e892940108', 'hex'), digest]);
  if (pending) { const u = utf8('https://x'); return concat(head, [0, 0x83, 0xdf, 0xe3, 0x0d, 0x2e, 0xf9, 0x0c, 0x8e, u.length + 1, u.length], u); }
  return concat(head, [0xf0, 1, 5, 8, 0, 5, 0x88, 0x96, 0x0d, 0x73, 0xd7, 0x19, 1, 1, height]);
}
