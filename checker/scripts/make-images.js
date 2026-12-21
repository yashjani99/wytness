// Draws the favicon, home screen icon and social preview from the app icon. Run after changing the icon.
import { mkdirSync, readFileSync } from 'node:fs';
import { chromium } from '@playwright/test';
const out = new URL('../../site/src/images/', import.meta.url); mkdirSync(out, { recursive: true });
const font = readFileSync(new URL('../../site/src/fonts/space_grotesk.woff2', import.meta.url)).toString('base64');
const mark = '<path d="M150 64 92 86v46c0 40 25 72 58 86 33-14 58-46 58-86V86l-58-22Z" fill="#f4f6fa"/><path d="M112 140s14-24 38-24 38 24 38 24-14 24-38 24-38-24-38-24Z" fill="#0a1628"/><circle cx="150" cy="140" r="13" fill="#e5484d"/>';
const icon = (s, r, zoom = '0 0 300 300') => `<svg width="${s}" height="${s}" viewBox="${zoom}" style="display:block;background:#13233d;border-radius:${r}%">${mark}</svg>`;
const b = await chromium.launch({ channel: 'chrome' }), p = await b.newPage();
const shot = async (name, w, h, html) => { await p.setViewportSize({ width: w, height: h }); await p.setContent(`<style>@font-face{font-family:G;src:url(data:font/woff2;base64,${font});font-weight:300 700}body{margin:0}</style>${html}`); await p.evaluate(() => document.fonts.ready); await p.screenshot({ path: new URL(name, out).pathname.replace(/^\/(\w:)/, '$1'), omitBackground: true }); };
for (const s of [32, 96]) await shot(`favicon-${s}x${s}.png`, s, s, icon(s, 22, '60 51 180 180'));
await shot('apple-touch-icon.png', 180, 180, icon(180, 0));
await shot('og-image.png', 1200, 630, `<div style="background:#0a1628;height:630px;display:flex;align-items:center;gap:56px;padding:0 80px;box-sizing:border-box;color:#f4f6fa;font-family:G">${icon(270, 22)}<div style="flex:1"><div style="font-size:42px;font-weight:700;color:#2bc4a9">Wytness</div><div style="font-size:74px;line-height:1.05;font-weight:700;margin-top:14px">Video evidence nobody can quietly change.</div></div></div>`);
// Google Play: 512 icon (Play rounds the corners itself) and 1024x500 banner.
await shot('../../../docs/play/icon-512.png', 512, 512, icon(512, 0));
await shot('../../../docs/play/feature-1024x500.png', 1024, 500, `<div style="background:#0a1628;height:500px;display:flex;align-items:center;gap:48px;padding:0 72px;box-sizing:border-box;color:#f4f6fa;font-family:G">${icon(220, 22)}<div style="flex:1;font-size:62px;line-height:1.06;font-weight:700">Video evidence nobody can quietly change.</div></div>`);
await b.close();
