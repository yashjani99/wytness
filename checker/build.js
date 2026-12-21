import { build } from 'esbuild';
import { mkdirSync, readFileSync, writeFileSync } from 'node:fs';
const out = await build({ entryPoints: ['src/page.js'], bundle: true, minify: true, format: 'iife', target: 'es2024', write: false, legalComments: 'none' });
const js = out.outputFiles[0].text.replaceAll('</script', '<\\/script');
const hash = 'sha256-' + Buffer.from(await crypto.subtle.digest('SHA-256', Buffer.from(js))).toString('base64');
mkdirSync('dist', { recursive: true });
writeFileSync('dist/index.html', readFileSync('src/page.html', 'utf8').replace('%SCRIPT_HASH%', () => hash).replace('%SCRIPT%', () => js));
console.log('dist/index.html', (js.length / 1024).toFixed(0) + ' KB script');
