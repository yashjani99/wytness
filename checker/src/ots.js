// Reads OpenTimestamps receipts. Only the operations real calendars use are accepted.
import { concat, equal, hex, sha256, unhex, utf8 } from './bytes.js';
const MAGIC = concat(unhex('004f70656e54696d657374616d7073000050726f6f6600bf89e2e884e89294'), Uint8Array.of(1));
const BITCOIN = '0588960d73d71901', PENDING = '83dfe30d2ef90c8e';

/** Returns { bitcoin: [{height, merkleRoot}], pending: [url] } or throws. */
export async function readReceipt(bytes, digest) {
  let i = 0, steps = 0;
  const take = n => { if (n < 0 || i + n > bytes.length) throw new Error('receipt cut short'); i += n; return bytes.subarray(i - n, i); };
  const varint = () => { let n = 0, m = 1, b; do { b = take(1)[0]; n += (b & 127) * m; m *= 128; if (m > 2 ** 49) throw new Error('bad number'); } while (b & 128); return n; };
  const varbytes = max => { const n = varint(); if (n > max) throw new Error('receipt field too long'); return take(n); };
  if (!equal(take(MAGIC.length), MAGIC)) throw new Error('not a timestamp receipt');
  if (take(1)[0] !== 8 || !equal(take(32), digest)) throw new Error('receipt is for something else');
  const out = { bitcoin: [], pending: [] };
  const step = async (tag, msg, depth) => {
    if (++steps > 5000 || depth > 512) throw new Error('receipt too complex');
    if (tag === 0) {
      const kind = hex(take(8)), body = varbytes(8192);
      if (kind === BITCOIN) { let h = 0, m = 1; for (const b of body) { h += (b & 127) * m; m *= 128; } out.bitcoin.push({ height: h, merkleRoot: hex(Uint8Array.from(msg).reverse()) }); }
      else if (kind === PENDING) out.pending.push(new TextDecoder().decode(body.subarray(1)));
      return;
    }
    let next;
    if (tag === 0xf0) next = concat(msg, varbytes(4096));
    else if (tag === 0xf1) next = concat(varbytes(4096), msg);
    else if (tag === 0x08) next = await sha256(msg);
    else throw new Error('unknown receipt step');
    if (next.length > 65536) throw new Error('receipt too large');
    await node(next, depth + 1);
  };
  const node = async (msg, depth) => {
    let tag = take(1)[0];
    while (tag === 0xff) { await step(take(1)[0], msg, depth); tag = take(1)[0]; }
    await step(tag, msg, depth);
  };
  await node(digest, 0);
  if (i !== bytes.length) throw new Error('extra bytes in receipt');
  return out;
}

const EXPLORERS = ['https://blockstream.info/api', 'https://mempool.space/api'];
/** Looks a block up by height. Two independent sites must agree. Returns {merkleRoot, time} or null if offline. */
export async function lookupBlock(height, fetcher = fetch) {
  const answers = await Promise.all(EXPLORERS.map(async base => {
    try {
      const id = (await (await fetcher(`${base}/block-height/${height}`)).text()).trim();
      if (!/^[0-9a-f]{64}$/.test(id)) return null;
      const b = await (await fetcher(`${base}/block/${id}`)).json();
      return { merkleRoot: b.merkle_root, time: b.timestamp };
    } catch { return null; }
  }));
  const [a, b] = answers;
  if (!a || !b) return null;
  if (a.merkleRoot !== b.merkleRoot || a.time !== b.time) return null;
  return a;
}
