import { expect, test } from '@playwright/test';
import { mkdtempSync, readdirSync, readFileSync, writeFileSync } from 'node:fs';
import { tmpdir } from 'node:os';
import { join } from 'node:path';
import { pathToFileURL } from 'node:url';
import { zipSync } from 'fflate';
const dir = 'test/vectors/good';
const load = () => new Map(readdirSync(dir).map(n => [n, readFileSync(join(dir, n))]));
const save = m => { const d = mkdtempSync(join(tmpdir(), 'wyt-')); return [...m].map(([n, b]) => { writeFileSync(join(d, n), b); return join(d, n); }); };
let errors;
test.beforeEach(async ({ page }) => {
  errors = []; page.on('pageerror', e => errors.push(e.message)); page.on('console', m => m.type() === 'error' && errors.push(m.text()));
  await page.goto(pathToFileURL('dist/index.html').href);
});
test.afterEach(() => expect(errors).toEqual([]));
const heading = page => page.locator('#out h2');

test('good files made on a PC: they match, origin not proven', async ({ page }) => { await page.setInputFiles('#files', save(load())); await expect(heading(page)).toHaveText('Origin not proven'); await expect(page.locator('.strip li')).toHaveCount(3); });
test('tampered video names the piece', async ({ page }) => { const m = load(); m.set('chunk-00001.mp4', Buffer.from('x')); await page.setInputFiles('#files', save(m)); await expect(heading(page)).toHaveText('Tampered'); await expect(page.locator('#out')).toContainText('Piece 2 has been changed'); await expect(page.locator('.strip .b')).toHaveText('2'); });
test('missing piece', async ({ page }) => { const m = load(); m.delete('chunk-00002.mp4'); m.delete('chunk-00002.json'); await page.setInputFiles('#files', save(m)); await expect(heading(page)).toHaveText('Pieces missing'); });
test('wrong manifest', async ({ page }) => { const m = load(); m.set('chunk-00001.json', m.get('chunk-00000.json')); await page.setInputFiles('#files', save(m)); await expect(heading(page)).toHaveText('Tampered'); });
test('ZIP, and two recordings in one ZIP', async ({ page }) => {
  const o = Object.fromEntries([...load()].map(([n, b]) => ['rec/' + n, new Uint8Array(b)]));
  await page.setInputFiles('#files', save(new Map([['a.zip', zipSync(o)]]))); await expect(heading(page)).toHaveText('Origin not proven');
  o['two/start.json'] = o['rec/start.json']; await page.setInputFiles('#files', save(new Map([['b.zip', zipSync(o)]]))); await expect(page.locator('#out')).toContainText('more than one recording');
});
test('unrelated file, and a hostile manifest cannot inject a page', async ({ page }) => {
  await page.setInputFiles('#files', save(new Map([['cat.jpg', 'x']]))); await expect(page.locator('#out')).toContainText('No Wytness files');
  const m = load(); m.set('start.json', Buffer.from(m.get('start.json').toString().replace('"quick"', '"<img src=x onerror=alert(1)>"'))); await page.setInputFiles('#files', save(m));
  await expect(page.locator('#out')).toContainText('<img'); await expect(page.locator('#out img')).toHaveCount(0);
});
test('phone width and large text do not scroll sideways', async ({ page }) => {
  await page.setViewportSize({ width: 360, height: 740 }); await page.addStyleTag({ content: 'html{font-size:200%}' }).catch(() => {}); await page.setInputFiles('#files', save(load())); await expect(heading(page)).toBeVisible();
  expect(await page.evaluate(() => document.documentElement.scrollWidth - innerWidth)).toBeLessThanOrEqual(0);
  await page.screenshot({ path: 'test-results/phone.png', fullPage: true });
});
