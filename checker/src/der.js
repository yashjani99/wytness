/** Small strict DER reader. */
export function read(buf, at = 0) {
  let i = at;
  const need = n => { if (i + n > buf.length) throw new Error('DER cut short'); };
  need(2);
  const first = buf[i++];
  let tag = first & 31;
  if (tag === 31) { tag = 0; let b, n = 0; do { need(1); b = buf[i++]; tag = tag * 128 + (b & 127); if (++n > 4) throw new Error('DER tag'); } while (b & 128); }
  need(1);
  let len = buf[i++];
  if (len > 127) { let n = len & 127; if (!n || n > 4) throw new Error('DER length'); need(n); len = 0; while (n--) len = len * 256 + buf[i++]; }
  need(len);
  return { cls: first >> 6, constructed: !!(first & 32), tag, body: buf.subarray(i, i + len), raw: buf.subarray(at, i + len), end: i + len };
}
export function children(node) {
  const out = []; let i = 0;
  while (i < node.body.length) { const c = read(node.body, i); out.push(c); i = c.end; }
  return out;
}
export const oid = b => {
  const parts = []; let n = 0;
  for (const x of b) { n = n * 128 + (x & 127); if (!(x & 128)) { parts.push(n); n = 0; } }
  const a = Math.min(2, Math.floor(parts[0] / 40));
  return [a, parts[0] - a * 40, ...parts.slice(1)].join('.');
};
export const int = b => { if (b.length > 6) throw new Error('integer too large'); return b.reduce((n, x) => n * 256 + x, 0); };
