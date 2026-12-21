#!/usr/bin/env node
import { readFile, readdir } from 'node:fs/promises';
import { join } from 'node:path';
import { explain, verify } from './verify.js';
import { policy } from './policy.js';
const args = process.argv.slice(2), dir = args.find(a => !a.startsWith('--'));
if (!dir) { console.error('Usage: wytness-check <recording folder> [--offline] [--json]'); process.exit(2); }
const files = new Map((await readdir(dir)).map(n => [n, async () => new Uint8Array(await readFile(join(dir, n)))]));
const r = await verify(files, policy, { online: !args.includes('--offline') });
if (args.includes('--json')) console.log(JSON.stringify(r, null, 2));
else { const e = explain(r); console.log(`${e.title.toUpperCase()}\n${e.text}\n`); for (const n of [...r.problems, ...e.notes]) console.log('- ' + n); }
process.exit(r.verdict === 'untouched' ? 0 : 1);
