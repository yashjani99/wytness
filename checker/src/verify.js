// Mirrors seal/Verifier.kt, and adds the origin and timestamp checks.
import { ml_dsa65 } from '@noble/post-quantum/ml-dsa.js';
import { parse, write } from './canonical.js';
import { concat, hex, sha256, unb64, utf8 } from './bytes.js';
import { checkOrigin, ecdsaVerify } from './attestation.js';
import { lookupBlock, readReceipt } from './ots.js';

const ZERO = '0'.repeat(64);
const PREFIX = utf8('wytness-manifest-v1\n');
const base = i => 'chunk-' + String(i).padStart(5, '0');

async function record(files, name) {
  const m = parse(new TextDecoder('utf-8', { fatal: true, ignoreBOM: true }).decode(await files.get(name)()));
  if (!(m instanceof Map)) throw new Error('not a record');
  const sigs = m.get('signatures'); m.delete('signatures');
  const signed = utf8(write(m));
  return { m, sigs, signed, digest: await sha256(signed), hash: hex(await sha256(signed)) };
}

/** files: Map of file name -> async () => Uint8Array */
export async function verify(files, policy, { online = true, progress = () => {}, fetcher } = {}) {
  const problems = [], bad = new Set(), missing = new Set();
  const invalid = why => ({ verdict: 'invalid', chunks: 0, bad: [], missing: [], problems: [why], origin: null, times: null, info: null });
  if (!files.has('start.json')) return invalid('start.json is needed. Add every file from the recording’s folder.');
  let start, ec, pq;
  try { start = await record(files, 'start.json'); const k = start.m.get('keys'); ec = unb64(k.get('ecdsa_p256_spki')); pq = unb64(k.get('ml_dsa_65')); }
  catch { return invalid('start.json can’t be read as a Wytness record.'); }

  const signedOk = async r => {
    try {
      const d = concat(PREFIX, r.signed);
      return await ecdsaVerify(ec, 'SHA-256', unb64(r.sigs.get('ecdsa_p256')), d, 'P-256') && ml_dsa65.verify(unb64(r.sigs.get('ml_dsa_65')), d, pq);
    } catch { return false; }
  };
  let tampered = false;
  const check = async (r, type, what) => {
    const why = r.m.get('v') !== 1 ? `${what} uses an unknown format.`
      : !(await signedOk(r)) ? `${what} was changed: its signature does not match.`
      : r.m.get('type') !== type ? `${what} is the wrong kind of record.`
      : r.m.get('recording_id') !== start.m.get('recording_id') ? `${what} belongs to another recording.` : null;
    if (why) { problems.push(why); tampered = true; }
    return !why;
  };
  await check(start, 'start', 'The start record');
  if (start.m.get('prev') !== ZERO) { problems.push('The start record is linked wrongly.'); tampered = true; }

  let end = null, endOk = false;
  if (files.has('end.json')) {
    try { end = await record(files, 'end.json'); } catch { problems.push('The end record is unreadable.'); tampered = true; }
    if (end) endOk = await check(end, 'end', 'The end record');
  }
  const found = [...files.keys()].map(n => /^chunk-(\d{5})\.json$/.exec(n)).filter(Boolean).map(m => Number(m[1]));
  const count = endOk ? end.m.get('chunks') : Math.max(-1, ...found) + 1;
  if (!Number.isInteger(count) || count < 0 || count > 100000) return invalid('Unreasonable piece count.');

  const good = [['start', start]];
  let prev = start.hash, durationMs = 0, gps = null;
  for (let i = 0; i < count; i++) {
    progress(i, count);
    if (!files.has(base(i) + '.json')) { missing.add(i); prev = null; continue; }
    let r; try { r = await record(files, base(i) + '.json'); } catch { problems.push(`Piece ${i + 1}’s record is unreadable.`); bad.add(i); prev = null; continue; }
    if (!(await check(r, 'chunk', `Piece ${i + 1}’s record`))) bad.add(i);
    if (r.m.get('chunk') !== i) { problems.push(`Piece ${i + 1} is out of order.`); bad.add(i); }
    if (prev !== null && r.m.get('prev') !== prev) { problems.push(`Piece ${i + 1} does not follow the one before it.`); bad.add(i); }
    const video = files.get(base(i) + '.mp4');
    if (!video) missing.add(i);
    else if (hex(await sha256(await video())) !== r.m.get('sha256')) { problems.push(`Piece ${i + 1}’s video was changed.`); bad.add(i); }
    const want = r.m.get('sensors_sha256');
    if (want !== undefined) {
      const s = files.get(base(i) + '.sensors.jsonl');
      if (!s) { problems.push(`Piece ${i + 1}’s sensor log is missing.`); missing.add(i); }
      else if (hex(await sha256(await s())) !== want) { problems.push(`Piece ${i + 1}’s sensor log was changed.`); bad.add(i); }
    }
    if (Number.isInteger(r.m.get('duration_ms'))) durationMs += r.m.get('duration_ms');
    gps ??= r.m.get('gps') ?? null;
    good.push([base(i), r]); prev = r.hash;
  }
  for (const i of found) if (i >= count) { problems.push(`Piece ${i + 1} was added after the end.`); bad.add(i); }
  if (endOk && prev !== null && end.m.get('prev') !== prev) { problems.push('The end record does not follow the last piece.'); tampered = true; }
  if (endOk) good.push(['end', end]);

  const files_ = tampered || bad.size ? 'tampered' : missing.size ? 'missing' : !endOk ? 'unfinished' : 'intact';
  let chain = []; try { chain = start.m.get('keys').get('attestation').map(unb64); } catch { /* reported as no proof */ }
  const origin = await checkOrigin(chain, ec, pq, policy);
  const verdict = files_ === 'intact' ? (origin.proven && !origin.development ? 'untouched' : 'origin_unproven') : files_;
  const extra = [...files.keys()].filter(n => { const m = /^chunk-(\d{5})\.(mp4|sensors\.jsonl)$/.exec(n); return m && Number(m[1]) >= count; }).sort();
  return {
    verdict, extra, sealed: !tampered, chunks: count, bad: [...bad].sort((a, b) => a - b), missing: [...missing].sort((a, b) => a - b), problems, origin,
    times: await timestamps(files, good, files_ === 'tampered', online, fetcher),
    info: { id: start.m.get('recording_id'), startedAt: start.m.get('started_at'), endedAt: endOk ? end.m.get('ended_at') : null, mode: start.m.get('mode'), device: start.m.get('device'), app: start.m.get('app_version'), durationMs, gps: gps && { lat: gps.get('lat'), lon: gps.get('lon'), simulated: gps.get('simulated') === true } },
  };
}

/** Each record commits to all earlier ones, so a receipt on record n also dates everything before it. */
async function timestamps(files, records, tampered, online, fetcher) {
  const out = { confirmed: null, pending: 0, unreadable: 0, unchecked: 0, covers: null, name: null, whole: records.at(-1)[0] === 'end' };
  if (tampered) return out;
  const blocks = new Map();
  for (const [at, [name, r]] of records.entries()) {
    const f = files.get(name + '.ots'); if (!f) continue;
    try {
      const receipt = await readReceipt(await f(), r.digest);
      if (!receipt.bitcoin.length) { out.pending++; continue; }
      let ok = false, looked = false;
      for (const a of receipt.bitcoin) {
        if (!online) continue;
        if (!blocks.has(a.height)) blocks.set(a.height, await lookupBlock(a.height, fetcher));
        const b = blocks.get(a.height);
        if (!b) continue;
        looked = true;
        if (b.merkleRoot === a.merkleRoot) { ok = true; if (out.covers === null || at >= out.covers) { out.covers = at; out.name = name; out.confirmed = new Date(b.time * 1000).toISOString(); } }
      }
      if (!ok) looked ? out.unreadable++ : out.unchecked++;
    } catch { out.unreadable++; }
  }
  return out;
}

const lastName = r => 'chunk-' + String(r.chunks - 1).padStart(5, '0');
const list = a => a.map(i => i + 1).join(', ');
/** Plain-language result, shared by the web page and command line. People count pieces from 1. */
export function explain(r) {
  const many = r.bad.length !== 1, manyM = r.missing.length !== 1;
  const h = {
    untouched: ['good', 'Untouched', 'Every piece is exactly as it was sealed, on a genuine phone, by the Wytness app.'],
    tampered: ['bad', 'Tampered', r.bad.length ? `Piece${many ? 's' : ''} ${list(r.bad)} ${many ? 'have' : 'has'} been changed since recording.` : 'The recording’s records have been changed.'],
    missing: ['warn', 'Pieces missing', `Piece${manyM ? 's' : ''} ${list(r.missing)} of ${r.chunks} ${manyM ? 'are' : 'is'} not here. The rest match.`],
    unfinished: ['warn', 'Ended unexpectedly', 'Every piece here matches, but there is no end record. The phone may have died, or later pieces may have been removed.'],
    origin_unproven: ['warn', 'Origin not proven', 'The files match each other, but nothing proves they came from a real phone running Wytness.'],
    test_build: ['warn', 'Made with a test version', 'The files match each other and the key is in a real phone, but a test version of Wytness made them. Test versions can be altered, so this is not proof.'],
    invalid: ['bad', 'Can’t check this', r.problems[0]],
  }[r.verdict === 'origin_unproven' && r.origin.development ? 'test_build' : r.verdict];
  const notes = [];
  if (r.origin && r.sealed) notes.push(r.origin.proven ? `Signed by a key locked in the phone’s ${r.origin.level}.` : r.origin.reasons.join(' '));
  if (r.extra?.length) notes.push(`Not part of the sealed recording, so don’t rely on ${r.extra.length > 1 ? 'them' : 'it'}: ${r.extra.slice(0, 5).join(', ')}${r.extra.length > 5 ? ` and ${r.extra.length - 5} more` : ''}.`);
  if (r.origin?.development && r.sealed && r.verdict !== 'origin_unproven') notes.push('Made with a test build of Wytness, not the public release.');
  if (r.info?.gps?.simulated) notes.push('The phone reported a simulated location, so don’t rely on the place.');
  const t = r.times;
  if (t && r.verdict !== 'tampered') {
    if (t.confirmed) notes.push(`Public timestamp: ${t.name === 'end' || (!t.whole && t.name === lastName(r)) ? 'everything here' : t.name === 'start' ? 'the start record' : `pieces 1 to ${Number(t.name.slice(6)) + 1} of ${r.chunks}`} existed by ${t.confirmed.slice(0, 16).replace('T', ' ')} UTC.`);
    else if (t.unchecked) notes.push('Public timestamp found, but the public block records could not be reached to confirm it.');
    else if (t.pending) notes.push('Public timestamp submitted, waiting for confirmation. This usually takes a few hours.');
    else notes.push('No confirmed public timestamp, so the date relies on the phone’s own clock.');
    if (t.unreadable) notes.push(`${t.unreadable} timestamp receipt(s) did not match and were ignored.`);
  }
  return { tone: h[0], title: h[1], text: h[2], notes };
}
