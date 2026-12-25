#!/usr/bin/env node
// The editor end-to-end runner. Normally started by run.sh, which builds the
// editor and relay, copies the fixture and starts both servers; this file only
// runs tests against them. Each test gets a fresh Chrome on a fresh profile;
// a failing test leaves a screenshot, the page's console and a DOM summary in
// its artifacts directory.
//
//   E2E_EDITOR_URL   the served editor, e.g. http://127.0.0.1:8412   (required)
//   E2E_RELAY_PORT   the scratch relay's port                         (required)
//   E2E_FIXTURE_DIR  the fixture copy that relay serves               (required)
//   E2E_OUT          artifacts directory        (default: ./editor-e2e-out)
//   E2E_GREP         run only tests whose "id title" matches this regex
//   E2E_TEST_TIMEOUT per-test timeout in ms     (default: 120000)
import fs from 'node:fs';
import path from 'node:path';
import { fileURLToPath, pathToFileURL } from 'node:url';
import { launch, sleep, until } from './lib/browser.mjs';
import { Editor, Relay } from './lib/editor.mjs';
import { snapshot, changedSources, setSettle } from './lib/fixture.mjs';

const here = path.dirname(fileURLToPath(import.meta.url));
const need = (k) => { const v = process.env[k]; if (!v) { console.error(`run.mjs: ${k} is not set (use run.sh)`); process.exit(2); } return v; };

if (typeof WebSocket === 'undefined') {
  console.error('run.mjs: this Node has no global WebSocket. Use Node 22+, or Node 20/21 with --experimental-websocket.');
  process.exit(2);
}

const editorUrl = need('E2E_EDITOR_URL').replace(/\/$/, '');
const relay = new Relay(+need('E2E_RELAY_PORT'));
const fixtureDir = path.resolve(need('E2E_FIXTURE_DIR'));
const out = path.resolve(process.env.E2E_OUT || 'editor-e2e-out');
const grep = process.env.E2E_GREP ? new RegExp(process.env.E2E_GREP, 'i') : null;
const testTimeout = +(process.env.E2E_TEST_TIMEOUT || 120000);
fs.mkdirSync(out, { recursive: true });

// Discover tests: every tests/*.test.mjs default-exports an array of { id, title, run(ctx) }.
const testDir = path.join(here, 'tests');
const tests = [];
for (const f of fs.readdirSync(testDir).filter((f) => f.endsWith('.test.mjs')).sort()) {
  const mod = await import(pathToFileURL(path.join(testDir, f)).href);
  for (const t of mod.default) tests.push({ ...t, file: f });
}
// E2E_FIXTURE_KIND (run.sh): `legacy` (the default) or `generated` (MS4-53 slice 4). A test with a `legacyOnly` string
// (the reason, with the MS4 item that lifts it) does not run on the generated pair: it is listed as skipped, never
// quietly dropped, and its assertions are not changed for the generated fixture.
const kind = process.env.E2E_FIXTURE_KIND || 'legacy';
if (kind !== 'legacy' && kind !== 'generated') { console.error(`run.mjs: E2E_FIXTURE_KIND must be legacy or generated, not ${kind}`); process.exit(2); }
const matching = tests.filter((t) => !grep || grep.test(`${t.id} ${t.title}`));
// A test with a `generatedOnly` string is the generated counterpart of a legacy-only test (E8g beside E8): it runs on the
// generated pair only, and the legacy pair lists it as skipped the same way.
const skipped = matching.filter((t) => (kind === 'generated' ? t.legacyOnly : t.generatedOnly));
const selected = matching.filter((t) => !skipped.includes(t));
if (!selected.length) { console.error('run.mjs: no test matches E2E_GREP'); process.exit(2); }

const pristine = snapshot(fixtureDir);
const slug = (t) => `${t.id}-${t.title}`.toLowerCase().replace(/[^a-z0-9]+/g, '-').replace(/^-|-$/g, '').slice(0, 60);
const results = [];
const started = Date.now();

console.log(`editor-e2e: ${selected.length} test(s) against ${editorUrl} (relay :${relay.port}, ${kind} fixture)\n`);
for (const t of skipped) console.log(`skip  ${t.id.padEnd(6)} ${t.title}\n      ${t.legacyOnly ? `legacy-only: ${t.legacyOnly}` : `generated-only: ${t.generatedOnly}`}`);
if (skipped.length) console.log('');

for (const t of selected) {
  const dir = path.join(out, slug(t));
  fs.rmSync(dir, { recursive: true, force: true });
  fs.mkdirSync(dir, { recursive: true });
  const logLines = [];
  const log = (msg) => { logLines.push(`[${((Date.now() - t0) / 1000).toFixed(1)}s] ${msg}`); };
  const t0 = Date.now();
  let page = null, editor = null, error = null, running = null;
  try {
    page = await launch({ profileDir: path.join(out, 'profiles', slug(t)), artifacts: dir });
    editor = new Editor(page, { url: editorUrl, relay });
    setSettle(() => editor.settle());
    const ctx = { page, editor, relay, fixtureDir, artifacts: dir, log };
    let timer;
    running = t.run(ctx);
    running.catch(() => {}); // after a timeout its own failure is not the runner's
    await Promise.race([
      running,
      new Promise((_, rej) => { timer = setTimeout(() => rej(new Error(`test timed out after ${testTimeout} ms`)), testTimeout); }),
    ]).finally(() => clearTimeout(timer));
    running = null;
  } catch (e) {
    error = e;
  }
  // A test ends with its edits finished, so a late write is blamed on it and not on the next one.
  // (A timed-out test may have left the page unable to say: the checks below still run.)
  if (editor) {
    try { await editor.settle(); } catch (e) { error = error ?? e; }
  }
  // Evidence on failure: what the page looked like, said and selected.
  if (error && page) {
    try { await page.screenshot('failure'); } catch { /* page gone */ }
    try {
      const dom = await page.eval(`JSON.stringify({
        selected: [...document.querySelectorAll('.tree-row.selected')].map(r => r.textContent),
        propsHeader: document.querySelector('.pane.right .card')?.firstElementChild?.textContent ?? null,
        outline: [...document.querySelectorAll('.tree-row')].map(r => r.textContent),
      }, null, 2)`);
      fs.writeFileSync(path.join(dir, 'dom.json'), dom);
    } catch { /* page gone */ }
  }
  if (page) {
    const consoleText = [
      ...page.console.map((c) => `${c.type}: ${c.text}`),
      ...page.exceptions.map((e) => `EXCEPTION: ${e}`),
    ].join('\n');
    fs.writeFileSync(path.join(dir, 'console.log'), consoleText + '\n');
    await page.close();
  }
  // A test that timed out is still running: with its page closed its browser calls fail, and it
  // is given a moment to stop before the next test, so it cannot act on that test's state.
  if (running) await Promise.race([running.catch(() => {}), sleep(10_000)]);
  // With the page closed nothing more is sent; what it had sent may still be waiting to be written.
  for (const query of editor?.docs ?? []) {
    try { await until(async () => !(await relay.unwritten(query)), `the relay never wrote ${query}`); } catch (e) { error = error ?? e; }
  }
  setSettle(null);
  // Every test must leave the fixture's sources as it found them (an edit is undone).
  const dirty = changedSources(pristine, snapshot(fixtureDir));
  if (dirty.length) {
    const msg = `the test left the fixture changed: ${dirty.map((d) => d.file).join(', ')}`;
    error = error ?? new Error(msg);
    log(msg);
    // The relay is to have read what is restored before the next test starts.
    const versions = () => Promise.all([...(editor?.docs ?? [])].map(async (q) => JSON.parse(await relay.get(`/source?${q}`)).version));
    const left = await versions().catch(() => []);
    for (const d of dirty) {
      const p = path.join(fixtureDir, d.file);
      if (pristine[d.file] == null) fs.rmSync(p, { force: true }); else fs.writeFileSync(p, pristine[d.file]);
    }
    await until(async () => (await versions()).some((v, i) => v !== left[i]), 'not re-read', { timeout: 5000 })
      .catch(() => log('the relay did not re-read the restored files within 5 s'));
  }
  const ms = Date.now() - t0;
  if (error) log(`FAILED: ${error.stack ?? error}`);
  fs.writeFileSync(path.join(dir, 'log.txt'), logLines.join('\n') + '\n');
  // A test marked `knownBug` documents a defect that is not fixed yet: its
  // failure is reported (XFAIL) but does not fail the run; once it passes
  // (XPASS) the run fails, so the mark is removed with the fix.
  const status = t.knownBug ? (error ? 'xfail' : 'xpass') : (error ? 'fail' : 'ok');
  results.push({ id: t.id, title: t.title, file: t.file, status, ok: status === 'ok' || status === 'xfail', ms,
    knownBug: t.knownBug ?? null, error: error ? String(error.message ?? error) : null, artifacts: dir });
  const label = { ok: 'ok   ', fail: 'FAIL ', xfail: 'xfail', xpass: 'XPASS' }[status];
  console.log(`${label} ${t.id.padEnd(6)} ${t.title}  (${(ms / 1000).toFixed(1)}s)`);
  if (t.knownBug) console.log(`      known bug: ${t.knownBug}${status === 'xpass' ? '\n      it passes now: remove its knownBug mark' : ''}`);
  if (error) console.log(`      ${String(error.message ?? error).split('\n').join('\n      ')}\n      artifacts: ${dir}`);
}

if (!process.env.E2E_KEEP_PROFILES) fs.rmSync(path.join(out, 'profiles'), { recursive: true, force: true });
const failed = results.filter((r) => !r.ok);
const total = Date.now() - started;
fs.writeFileSync(path.join(out, 'summary.json'), JSON.stringify({
  editorUrl, fixture: kind, total, results,
  skipped: skipped.map((t) => ({ id: t.id, title: t.title, file: t.file, legacyOnly: t.legacyOnly, generatedOnly: t.generatedOnly })),
}, null, 2));
const xfail = results.filter((r) => r.status === 'xfail').length;
console.log(`\neditor-e2e (${kind} fixture): ${results.filter((r) => r.status === 'ok').length} passed, ${failed.length} failed` +
  `${xfail ? `, ${xfail} known bug(s)` : ''}${skipped.length ? `, ${skipped.length} ${kind === 'generated' ? 'legacy-only' : 'generated-only'} skipped` : ''}, ${results.length} total (${(total / 1000).toFixed(1)}s)`);
process.exit(failed.length ? 1 : 0);
