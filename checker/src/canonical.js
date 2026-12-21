// Mirrors seal/CanonicalJson.kt: exactly one way to write each signed record.
const MAX_DEPTH = 32;
const text = s => { if (!s.isWellFormed()) throw new Error('broken text'); return JSON.stringify(s); };

export function write(v) {
  if (v === null || typeof v === 'boolean') return String(v);
  if (typeof v === 'number') { if (!Number.isSafeInteger(v) || Object.is(v, -0)) throw new Error('only whole numbers can be signed'); return String(v); }
  if (typeof v === 'string') return text(v);
  if (Array.isArray(v)) return '[' + v.map(write).join(',') + ']';
  if (v instanceof Map) return '{' + [...v.keys()].sort().map(k => text(k) + ':' + write(v.get(k))).join(',') + '}';
  throw new Error('cannot sign this value');
}

/** Strict parser. Objects become Maps, so odd names such as __proto__ are harmless. */
export function parse(s) {
  let i = 0;
  const fail = () => { throw new Error('bad JSON at ' + i); };
  const space = () => { while (i < s.length && ' \t\r\n'.includes(s[i])) i++; };
  const take = c => { if (s[i] !== c) fail(); i++; };
  const str = () => {
    if (s[i] !== '"') fail();
    let j = i + 1;
    while (j < s.length && s[j] !== '"') { if (s[j] < ' ') fail(); j += s[j] === '\\' ? 2 : 1; }
    if (j >= s.length) fail();
    let v; try { v = JSON.parse(s.slice(i, j + 1)); } catch { fail(); }
    if (!v.isWellFormed()) fail();
    i = j + 1; return v;
  };
  const value = d => {
    if (d > MAX_DEPTH) fail();
    space();
    if (s[i] === '{') {
      i++; const m = new Map(); space();
      if (s[i] === '}') { i++; return m; }
      for (;;) {
        space(); const k = str(); if (m.has(k)) fail();
        space(); take(':'); m.set(k, value(d + 1)); space();
        if (s[i] === '}') { i++; return m; } take(',');
      }
    }
    if (s[i] === '[') {
      i++; const a = []; space();
      if (s[i] === ']') { i++; return a; }
      for (;;) { a.push(value(d + 1)); space(); if (s[i] === ']') { i++; return a; } take(','); }
    }
    if (s[i] === '"') return str();
    for (const [w, v] of [['true', true], ['false', false], ['null', null]]) if (s.startsWith(w, i)) { i += w.length; return v; }
    const m = /^-?(0|[1-9][0-9]*)/.exec(s.slice(i, i + 24));
    if (!m) fail();
    i += m[0].length;
    if (i < s.length && '.eE0123456789'.includes(s[i])) fail();
    const n = Number(m[0]);
    if (!Number.isSafeInteger(n) || Object.is(n, -0)) fail();
    return n;
  };
  const v = value(0); space();
  if (i !== s.length) fail();
  return v;
}
