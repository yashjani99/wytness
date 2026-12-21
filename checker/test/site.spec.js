import { expect, test } from '@playwright/test';
import { readdirSync } from 'node:fs';
import { pathToFileURL } from 'node:url';
const url = p => pathToFileURL('../site/dist/' + p).href;
for (const f of ['index.html', 'privacy.html', 'confidentialite.html', 'check/index.html']) test('website: ' + f, async ({ page }) => {
  const errors = []; page.on('pageerror', e => errors.push(e.message)); page.on('console', m => m.type() === 'error' && errors.push(m.text())); page.on('requestfailed', r => errors.push(r.url()));
  const outside = []; page.on('request', r => /^https?:/.test(r.url()) && outside.push(r.url()));
  await page.setViewportSize({ width: 360, height: 740 }); await page.goto(url(f));
  await expect(page.locator('h1')).toBeVisible();
  const wide = () => page.evaluate(() => document.documentElement.scrollWidth - innerWidth);
  expect(await wide()).toBeLessThanOrEqual(0);
  await page.evaluate(() => { document.documentElement.style.fontSize = '200%'; }); expect(await wide()).toBeLessThanOrEqual(0);
  const text = await page.locator('body').innerText(); expect(text).not.toMatch(/\{\{|court-admissible|official evidence/i);
  for (const h of await page.locator('a[href]').evaluateAll(a => a.map(x => x.href))) {
    if (!h.startsWith('file:')) continue;
    const u = new URL(h), t = decodeURIComponent(u.pathname.split('/site/dist/')[1] ?? ''); const [d, n] = t.includes('/') ? t.split('/') : ['', t];
    expect(readdirSync('../site/dist/' + d), h).toContain(n || 'index.html');
    if (u.hash && u.pathname.endsWith('index.html')) { const q = await page.context().newPage(); await q.goto(h); await expect(q.locator(u.hash)).toHaveCount(1); await q.close(); }
  }
  expect(errors).toEqual([]); expect(outside).toEqual([]);
});
test('website looks', async ({ page }) => {
  await page.setViewportSize({ width: 1280, height: 800 }); await page.goto(url('index.html')); await page.screenshot({ path: 'test-results/site-wide.png', fullPage: true });
  await page.setViewportSize({ width: 390, height: 800 }); await page.emulateMedia({ colorScheme: 'dark' }); await page.screenshot({ path: 'test-results/site-phone.png', fullPage: true });
});
