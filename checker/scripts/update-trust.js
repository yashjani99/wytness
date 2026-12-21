// Refreshes Google's root certificates and its list of withdrawn phone certificates. Run before each release.
import { writeFileSync } from 'node:fs';
const get = async p => { const r = await fetch('https://android.googleapis.com/attestation/' + p); if (!r.ok) throw new Error(p + ' ' + r.status); return r.json(); };
const [roots, status] = await Promise.all([get('root'), get('status')]);
const src = new URL('../src/', import.meta.url);
writeFileSync(new URL('google-roots.json', src), JSON.stringify(roots, null, 1) + '\n');
writeFileSync(new URL('revoked.json', src), JSON.stringify({ asOf: new Date().toISOString().slice(0, 10), serials: Object.keys(status.entries).map(s => s.toLowerCase().replace(/^0+/, '')) }) + '\n');
console.log(`${roots.length} roots, ${Object.keys(status.entries).length} withdrawn certificates`);
