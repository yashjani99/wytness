import { unzip } from 'fflate';
const OURS = /^(start|end|chunk-\d{5})\.(json|mp4|ots|sensors\.jsonl)$/;
const MAX_UNZIPPED = 1.5e9;

/** Turns picked files (or a ZIP) into name -> reader. Throws a message people can act on. */
export async function collect(picked) {
  const out = new Map();
  const add = (path, read) => {
    const name = path.split(/[\\/]/).pop();
    if (!OURS.test(name)) return;
    if (out.has(name)) throw new Error('These files come from more than one recording. Add one recording at a time.');
    out.set(name, read);
  };
  for (const { path, file } of picked) {
    if (!/\.zip$/i.test(path)) { add(path, async () => new Uint8Array(await file.arrayBuffer())); continue; }
    let total = 0, tooBig = false;
    const inside = await new Promise(async (ok, no) => unzip(new Uint8Array(await file.arrayBuffer()), { filter: f => { if (!OURS.test(f.name.split('/').pop())) return false; total += f.originalSize; if (total > MAX_UNZIPPED) { tooBig = true; return false; } return true; } }, (e, d) => e ? no(new Error('That ZIP can’t be opened.')) : ok(d)));
    if (tooBig) throw new Error('That ZIP is too large to check here. Unzip it, then choose the folder.');
    for (const [n, d] of Object.entries(inside)) add(n, async () => d);
  }
  if (!out.size) throw new Error('No Wytness files found. Add everything from the recording’s folder.');
  return out;
}
