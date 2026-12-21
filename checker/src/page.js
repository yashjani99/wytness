import { collect } from './files.js';
import { explain, verify } from './verify.js';
import { policy } from './policy.js';
const $ = id => document.getElementById(id);
const el = (tag, text, cls) => { const e = document.createElement(tag); if (text !== undefined) e.textContent = text; if (cls) e.className = cls; return e; };
const ICON = { good: 'm5 12 5 5 9-10', bad: 'M6 6l12 12M18 6 6 18', warn: 'M12 4v10M12 19v.01' };
let run = 0;

function card(tone, title, text) {
  const c = el('div', undefined, 'card ' + tone), h = el('h2');
  if (ICON[tone]) {
    const s = document.createElementNS('http://www.w3.org/2000/svg', 'svg'), p = document.createElementNS('http://www.w3.org/2000/svg', 'path');
    for (const [k, v] of Object.entries({ viewBox: '0 0 24 24', fill: 'none', stroke: 'currentColor', 'stroke-width': 3, 'stroke-linecap': 'round', 'aria-hidden': true })) s.setAttribute(k, v);
    p.setAttribute('d', ICON[tone]); s.append(p); h.append(s);
  }
  h.append(title); c.append(h, el('p', text)); $('out').replaceChildren(c); return c;
}

async function check(picked) {
  if (!picked.length) return;
  const mine = ++run;
  const c = card('', 'Checking…', 'Reading files.');
  try {
    const files = await collect(picked);
    const r = await verify(files, policy, { progress: (i, n) => { if (mine === run) c.lastChild.textContent = `Piece ${i + 1} of ${n}`; } });
    if (mine === run) show(r);
  } catch (e) { if (mine === run) card('bad', 'Can’t check this', e.message); }
}

function show(r) {
  const e = explain(r), c = card(e.tone, e.title, e.text);
  if (r.chunks && r.chunks <= 2000) {
    const s = el('ol', undefined, 'strip'); s.setAttribute('aria-label', 'Pieces');
    for (let i = 0; i < r.chunks; i++) { const bad = r.bad.includes(i), gone = r.missing.includes(i), li = el('li', String(i + 1), bad ? 'b' : gone ? 'm' : ''); li.setAttribute('aria-label', `Piece ${i + 1}: ${bad ? 'changed' : gone ? 'missing' : 'matches'}`); s.append(li); }
    c.append(s);
  }
  const u = el('ul'); for (const n of [...(r.verdict === 'invalid' ? [] : r.problems), ...e.notes]) u.append(el('li', n)); c.append(u);
  if (r.info) {
    const d = el('dl'), row = (k, v) => { if (!v) return; const w = el('div'); w.append(el('dt', k), el('dd', String(v))); d.append(w); };
    row('Started (phone clock)', r.info.startedAt); row('Ended (phone clock)', r.info.endedAt); row('Length', Math.round(r.info.durationMs / 1000) + ' seconds');
    row('Phone', r.info.device); row('Mode', r.info.mode); if (r.info.gps) row('First location', `${r.info.gps.lat}, ${r.info.gps.lon}`); row('Recording ID', r.info.id);
    if (r.verdict === 'tampered') c.append(el('p', 'Some records were changed, so don’t rely on the details below.'));
    c.append(d);
  }
}

const fromInput = i => [...i.files].map(file => ({ path: file.webkitRelativePath || file.name, file }));
for (const [b, i] of [['pickFiles', 'files'], ['pickDir', 'dir']]) { $(b).onclick = () => $(i).click(); $(i).onchange = () => { check(fromInput($(i))); $(i).value = ''; }; }

async function walk(entry, out) {
  if (entry.isFile) return out.push({ path: entry.fullPath, file: await new Promise((y, n) => entry.file(y, n)) });
  const rd = entry.createReader();
  for (;;) { const batch = await new Promise((y, n) => rd.readEntries(y, n)); if (!batch.length) return; for (const e of batch) await walk(e, out); }
}
addEventListener('dragover', e => { e.preventDefault(); $('drop').classList.add('over'); });
addEventListener('dragleave', e => { if (!e.relatedTarget) $('drop').classList.remove('over'); });
addEventListener('drop', async e => {
  e.preventDefault(); $('drop').classList.remove('over');
  const entries = [...e.dataTransfer.items].map(i => i.webkitGetAsEntry()).filter(Boolean), out = [];
  for (const x of entries) await walk(x, out);
  check(out);
});
$('asof').textContent = `Phone trust list as of ${policy.revokedAsOf}.`;
