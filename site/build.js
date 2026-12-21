// Builds the public website into site/dist. Use --release for the real thing: it refuses to build with details missing.
import { cpSync, existsSync, mkdirSync, readFileSync, rmSync, writeFileSync } from 'node:fs';
const at = p => new URL(p, import.meta.url), read = p => readFileSync(at(p), 'utf8');
const release = process.argv.includes('--release'), c = JSON.parse(read('config.json'));
const missing = ['siteUrl', 'contactEmail', 'responsiblePerson', 'businessNumber', 'businessUrl', 'effectiveDate'].filter(k => !c[k]);
if (release && missing.length) { console.error('Fill in site/config.json first: ' + missing.join(', ')); process.exit(1); }
if (!existsSync(at('../checker/dist/index.html'))) { console.error('Build the checker first.'); process.exit(1); }
const esc = s => String(s).replace(/[&<>"]/g, x => ({ '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;' })[x]);
const base = c.siteUrl && c.siteUrl.replace(/\/*$/, '/');
const logo = '<svg width="30" height="30" viewBox="0 0 300 300" aria-hidden="true"><rect width="300" height="300" rx="68" fill="#13233d"/><path d="M150 64 92 86v46c0 40 25 72 58 86 33-14 58-46 58-86V86l-58-22Z" fill="#f4f6fa"/><path d="M112 140s14-24 38-24 38 24 38 24-14 24-38 24-38-24-38-24Z" fill="#0a1628"/><circle cx="150" cy="140" r="13" fill="#e5484d"/></svg>';
const head = `<meta charset="utf-8">
<meta name="viewport" content="width=device-width, initial-scale=1">
<meta http-equiv="Content-Security-Policy" content="default-src 'none'; style-src 'self' 'unsafe-inline'; font-src 'self'; img-src 'self'; manifest-src 'self'; base-uri 'none'; form-action 'none'">
<meta name="referrer" content="no-referrer">
<link rel="icon" type="image/png" sizes="32x32" href="favicon-32x32.png"><link rel="icon" type="image/png" sizes="96x96" href="favicon-96x96.png"><link rel="apple-touch-icon" href="apple-touch-icon.png">
<link rel="stylesheet" href="style.css">
<meta property="og:title" content="Wytness"><meta property="og:description" content="Video evidence nobody can quietly change."><meta property="og:type" content="website">` +
  (base ? `\n<meta property="og:url" content="${esc(base)}"><meta property="og:image" content="${esc(base)}og-image.png"><meta property="og:image:width" content="1200"><meta property="og:image:height" content="630"><meta property="og:image:alt" content="Wytness: video evidence nobody can quietly change"><meta name="twitter:card" content="summary_large_image">` : '');
const nav = { en: ['How it works', 'Modes', 'Check a recording', 'Privacy', 'Download'], fr: ['Fonctionnement', 'Modes', 'Vérifier un enregistrement', 'Confidentialité', 'Télécharger'] };
const header = l => `<header class="top"><div class="w"><a class="brand" href="index.html">${logo}Wytness</a><nav aria-label="${l === 'fr' ? 'Sections' : 'Main'}">${['index.html#how', 'index.html#modes', 'check/', l === 'fr' ? 'confidentialite.html' : 'privacy.html', 'index.html#download'].map((h, i) => `<a href="${h}">${nav[l][i]}</a>`).join('')}</nav></div></header>`;
const footer = l => `<footer><div class="w"><span>© 2026 ${esc(c.responsiblePerson)} · ${l === 'fr' ? 'Conçu en Ontario, Canada' : 'Made in Ontario, Canada'}</span><span><a href="privacy.html">Privacy</a> · <a href="confidentialite.html" lang="fr">Confidentialité</a> · <a href="check/">${l === 'fr' ? 'Vérificateur' : 'Checker'}</a></span></div></footer>`;
const modes = JSON.parse(read('../app/src/main/assets/modes.json')).map(m => `<div class="item"><h3>${esc(m.name)}</h3><p>${esc(m.about)}</p></div>`).join('\n');
const fallback = /CONDUCT = "([^"]+)"/.exec(read('../app/src/main/kotlin/com/wytness/app/rights/Rights.kt'))[1];
const boxes = [
  c.playUrl && `<div class="box"><h3>Google Play</h3><p>Easiest. Updates install automatically.</p><a class="btn teal" href="${esc(c.playUrl)}">Get it on Google Play</a></div>`,
  c.apkUrl && c.apkSha256 && `<div class="box"><h3>Direct download (APK)</h3><p>For phones without Google Play. You’ll update it yourself.</p><a class="btn teal" href="${esc(c.apkUrl)}">Download APK</a><p>SHA-256: <code>${esc(c.apkSha256)}</code></p><ol><li>Download the APK on your phone.</li><li>Allow your browser to install unknown apps when Android asks.</li><li>Check that the SHA-256 matches, then install.</li></ol></div>`,
].filter(Boolean);
const download = boxes.length ? `<div class="grid">${boxes.join('')}</div>` : '<p class="lede">Wytness isn’t out yet. The download will appear here at launch. An iPhone version comes later.</p>';
const text = {
  en: { draft: '<p class="draft">Draft. Not yet in effect: contact details and a legal review are still to come.</p>', effective: d => d ? `In effect from ${esc(d)}` : 'No effective date yet', contact: () => c.contactEmail ? `${esc(c.responsiblePerson)}, responsible for privacy at Wytness: <a href="mailto:${esc(c.contactEmail)}">${esc(c.contactEmail)}</a></p><p>Wytness is made by <a href="${esc(c.businessUrl)}">${esc(c.responsiblePerson)}</a>, a registered sole proprietorship in Ontario, Canada (Ontario Business Number ${esc(c.businessNumber)}).` : 'Contact details will be added before launch.' },
  fr: { draft: '<p class="draft">Ébauche. Pas encore en vigueur : les coordonnées et une révision juridique restent à venir.</p>', effective: d => d ? `En vigueur à compter du ${esc(d)}` : 'Pas encore de date d’entrée en vigueur', contact: () => c.contactEmail ? `${esc(c.responsiblePerson)}, responsable de la protection des renseignements personnels chez Wytness : <a href="mailto:${esc(c.contactEmail)}">${esc(c.contactEmail)}</a></p><p>Wytness est conçu par <a href="${esc(c.businessUrl)}">${esc(c.responsiblePerson)}</a>, entreprise individuelle enregistrée en Ontario, au Canada (numéro d’entreprise de l’Ontario : ${esc(c.businessNumber)}).` : 'Les coordonnées seront ajoutées avant le lancement.' },
};
rmSync(at('dist'), { recursive: true, force: true }); mkdirSync(at('dist/check'), { recursive: true });
for (const f of ['fonts', 'images', 'style.css']) cpSync(at('src/' + f), at(f === 'images' ? 'dist' : 'dist/' + f), { recursive: true });
for (const [f, l] of [['index.html', 'en'], ['privacy.html', 'en'], ['confidentialite.html', 'fr']]) {
  const v = { head, header: header(l), footer: footer(l), modes, fallback: esc(fallback), download, draft: missing.length ? text[l].draft : '', effective: text[l].effective(c.effectiveDate), contact: text[l].contact() };
  writeFileSync(at('dist/' + f), read('src/' + f).replace(/\{\{(\w+)\}\}/g, (_, k) => { if (!(k in v)) throw new Error('unknown ' + k); return v[k]; }));
}
const check = read('../checker/dist/index.html'), brand = '</svg>Wytness</header>';
if (!check.includes(brand)) throw new Error('checker header changed');
writeFileSync(at('dist/check/index.html'), check.replace(brand, '</svg><a href="../index.html" style="color:inherit;text-decoration:none">Wytness</a></header>'));
console.log('site/dist ready' + (missing.length ? ` (DRAFT, missing: ${missing.join(', ')})` : ''));
