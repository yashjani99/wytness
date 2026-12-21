// Checks Android Key Attestation: proof, signed by Google, of where a key lives and which app made it.
import { children, int, oid, read } from './der.js';
import { concat, equal, hex, sha256, utf8 } from './bytes.js';

const ATTESTATION = '1.3.6.1.4.1.11129.2.1.17';
const SIG = {
  '1.2.840.113549.1.1.11': ['RSASSA-PKCS1-v1_5', 'SHA-256'], '1.2.840.113549.1.1.12': ['RSASSA-PKCS1-v1_5', 'SHA-384'], '1.2.840.113549.1.1.13': ['RSASSA-PKCS1-v1_5', 'SHA-512'],
  '1.2.840.10045.4.3.2': ['ECDSA', 'SHA-256'], '1.2.840.10045.4.3.3': ['ECDSA', 'SHA-384'], '1.2.840.10045.4.3.4': ['ECDSA', 'SHA-512'],
};
const CURVE = { '1.2.840.10045.3.1.7': ['P-256', 32], '1.3.132.0.34': ['P-384', 48] };

export function parseCert(der) {
  const top = read(der);
  if (top.end !== der.length) throw new Error('extra bytes after certificate');
  const [tbs, alg, sig] = children(top);
  const f = children(tbs);
  if (f[0].cls === 2 && f[0].tag === 0) f.shift();
  const extensions = new Map();
  const ext = f.find(x => x.cls === 2 && x.tag === 3);
  if (ext) for (const e of children(children(ext)[0])) { const c = children(e); extensions.set(oid(c[0].body), c[c.length - 1].body); }
  return { tbs: tbs.raw, sigAlg: oid(children(alg)[0].body), sig: sig.body.subarray(1), serial: hex(f[0].body).replace(/^0+/, ''), issuer: f[2].raw, subject: f[4].raw, spki: f[5].raw, extensions };
}

const isCa = c => { const b = c.extensions.get('2.5.29.19'); if (!b) return false; const k = children(read(b)); return !!k.length && k[0].tag === 1 && k[0].body[0] !== 0; };

export async function signedBy(cert, issuer) {
  const [name, hash] = SIG[cert.sigAlg] ?? [];
  if (!name) return false;
  if (name !== 'ECDSA') {
    const key = await crypto.subtle.importKey('spki', issuer.spki, { name, hash }, false, ['verify']);
    return crypto.subtle.verify(name, key, cert.sig, cert.tbs);
  }
  return ecdsaVerify(issuer.spki, hash, cert.sig, cert.tbs);
}

export async function ecdsaVerify(spki, hash, sig, data, only) {
  const curve = CURVE[oid(children(children(read(spki))[0])[1].body)];
  if (!curve || (only && curve[0] !== only)) return false;
  const seq = read(sig);
  const rs = children(seq);
  if (seq.end !== sig.length || rs.length !== 2) return false;
  const raw = new Uint8Array(curve[1] * 2);
  for (const [i, n] of rs.entries()) {
    let b = n.body; while (b.length > 1 && b[0] === 0) b = b.subarray(1);
    if (n.tag !== 2 || b.length > curve[1]) return false;
    raw.set(b, curve[1] * (i + 1) - b.length);
  }
  const key = await crypto.subtle.importKey('spki', spki, { name: 'ECDSA', namedCurve: curve[0] }, false, ['verify']);
  return crypto.subtle.verify({ name: 'ECDSA', hash }, key, raw, data);
}

function authList(node) { return new Map(children(node).filter(c => c.cls === 2).map(c => [c.tag, read(c.body)])); }

export function keyDescription(ext) {
  const f = children(read(ext));
  const soft = authList(f[6]), hard = authList(f[7]);
  const rot = hard.get(704) ? children(hard.get(704)) : null;
  const app = soft.get(709);
  let packages = [], signers = [];
  if (app) { const [p, d] = children(read(app.body)); packages = children(p).map(x => new TextDecoder().decode(children(x)[0].body)); signers = children(d).map(x => hex(x.body)); }
  return {
    level: Math.min(int(f[1].body), int(f[3].body)), challenge: f[4].body,
    purposes: hard.get(1) ? children(hard.get(1)).map(x => int(x.body)) : [],
    origin: hard.get(702) ? int(hard.get(702).body) : null,
    locked: rot ? rot[1].body[0] !== 0 : false, boot: rot ? int(rot[2].body) : null,
    osPatch: hard.get(706) ? int(hard.get(706).body) : null, packages, signers,
  };
}

/**
 * policy: { roots: [DER], revoked: Set of serials, app: { package, release: [hex], development: [hex] } }
 * Certificate expiry is ignored on purpose: a recording must stay checkable years later.
 */
export async function checkOrigin(chain, spki, pqPublicKey, policy) {
  const no = (...reasons) => ({ proven: false, development: false, level: null, reasons });
  if (!chain.length) return no('The recording carries no proof that its key lives in phone hardware.');
  if (chain.length > 10) return no('The hardware proof is malformed.');
  try {
    const certs = chain.map(parseCert);
    const roots = policy.roots.map(parseCert);
    const root = roots.find(r => equal(r.spki, certs[certs.length - 1].spki));
    if (!root) return no('The key’s hardware proof was not issued by Google.');
    if (!equal(certs[0].spki, spki)) return no('The hardware proof is for a different key.');
    for (let i = 0; i < certs.length; i++) {
      const issuer = i + 1 < certs.length ? certs[i + 1] : root;
      if (!equal(certs[i].issuer, issuer.subject) || !isCa(issuer) || !(await signedBy(certs[i], issuer))) return no('The hardware proof’s certificates do not link up.');
      // Only the first certificate may describe a key. Otherwise a real key could vouch for a fake one.
      if (i > 0 && certs[i].extensions.has(ATTESTATION)) return no('The hardware proof was extended by another key.');
      if (policy.revoked.has(certs[i].serial)) return no('Google has withdrawn trust in this phone’s hardware proof.');
    }
    const ext = certs[0].extensions.get(ATTESTATION);
    if (!ext) return no('The hardware proof does not describe the key.');
    const d = keyDescription(ext);
    const reasons = [];
    if (d.level < 1) reasons.push('The key was made in software, not in a secure chip.');
    if (d.origin !== 0) reasons.push('The key was not created inside the secure chip.');
    if (d.purposes.length !== 1 || d.purposes[0] !== 2) reasons.push('The key was allowed to do more than sign.');
    if (!equal(d.challenge, await sha256(concat(utf8('wytness-key-v1'), pqPublicKey)))) reasons.push('The two signing keys are not tied together.');
    if (!d.locked || d.boot !== 0) reasons.push('The phone was unlocked or running modified system software.');
    const release = d.signers.some(s => policy.app.release.includes(s)), dev = d.signers.some(s => policy.app.development.includes(s));
    if (d.packages.length !== 1 || d.packages[0] !== policy.app.package || d.signers.length !== 1 || !(release || dev)) reasons.push('The key was not made by the genuine Wytness app.');
    const ok = !reasons.length;
    return { proven: ok, development: ok && !release, level: ['software', 'trusted hardware', 'dedicated secure chip'][d.level] ?? 'unknown', reasons };
  } catch { return no('The hardware proof could not be read.'); }
}
