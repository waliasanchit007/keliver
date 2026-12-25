// MS4-30: the generated editor's insert paths that only unit tests covered: "New field…" in the `@` picker, the palette DROP
// of an app component at a chosen place, and an app component with a REQUIRED event (the action picker). Every test checks
// the DOM, the canvas pixels (a screenshot diff of the frame) and the fixture's files, and that Undo gives every byte back.
import fs from 'node:fs';
import path from 'node:path';
import { equal, ok } from '../lib/assert.mjs';
import { sleep } from '../lib/browser.mjs';
import { changedSources, expectBytes, snapshot, waitForFile } from '../lib/fixture.mjs';
import { diffFraction } from '../lib/png.mjs';
import { clickTextRow } from '../lib/vocab.mjs';
import { COLORS } from './fixture-map.mjs';

const overviewKt = (dir) => path.join(dir, 'src/screens/overview.kt');

/** Puts [name] in the palette's search box and returns the centre of its row. */
async function paletteRow(page, editor, name, label = name) {
  await editor.clickOn('.pane.left input');
  await page.eval(`(() => { const i = document.querySelector('.pane.left input'); i.select(); })()`);
  await page.type(name);
  const row = await editor.centreOf('.pal-row .t', label, { exact: true });
  ok(row, `the palette lists ${label}`);
  return row;
}

const frameShot = async (page, editor) => page.capture(await editor.frameRect());

/**
 * Polls the frame until it is drawn as [before] (a diff under 0.1%), for up to [timeout] ms: a slow runner redraws late, and the
 * editor's own hints are drawn over the frame for a few seconds. Returns the last shot's diff; the caller asserts it.
 */
async function frameBackTo(page, editor, before, name, timeout = 10000) {
  const end = Date.now() + timeout;
  let diff;
  for (;;) {
    diff = diffFraction(before, await page.capture(await editor.frameRect(), name));
    if (diff < 0.001 || Date.now() > end) return diff;
    await sleep(300);
  }
}

/**
 * Polls the frame until it differs from [before] by more than [min], for up to [timeout] ms (a slow runner redraws late).
 * Returns the last shot's diff; the caller asserts it.
 */
async function frameChangedFrom(page, editor, before, min, name, timeout = 10000) {
  const end = Date.now() + timeout;
  for (;;) {
    const diff = diffFraction(before, await page.capture(await editor.frameRect(), name));
    if (diff > min || Date.now() > end) return diff;
    await sleep(300);
  }
}

/** The action picker's state, or null when it is not open. */
const pickerState = (page) => page.eval(`(() => {
  const p = document.querySelector('[data-action-picker]');
  if (!p) return null;
  const c = (e) => { const b = e.getBoundingClientRect(); return { x: b.x + b.width / 2, y: b.y + b.height / 2 }; };
  const sel = p.querySelector('select');
  const btn = (t) => [...p.querySelectorAll('button')].find((b) => b.textContent.trim() === t);
  return { options: [...sel.options].map((o) => o.textContent), insertDisabled: btn('Insert').disabled,
    insert: c(btn('Insert')), cancel: c(btn('Cancel')), text: p.textContent };
})()`);

/** Native dropdowns cannot be driven over CDP on macOS headless: set the value as the user would and fire `change` (as R3 does). */
const chooseOption = (page, label) => page.eval(`(() => {
  const s = document.querySelector('[data-action-picker] select');
  const o = [...s.options].find((o) => o.textContent === ${JSON.stringify(label)});
  if (!o) return false; s.focus(); s.value = o.value; s.dispatchEvent(new Event('change')); return true; })()`);

export default [
  {
    id: 'E12n',
    generatedOnly: '"New field…" in the `@` picker is the generated inspector\'s (the legacy panel declares no field from the picker)',
    title: '"New field…" in the @ picker: the form writes nothing until confirmed, then the field is declared in Bindings and the row bound, with one undo for both',
    async run({ page, editor, relay, fixtureDir, log }) {
      await editor.open('overview', { readyColor: COLORS.summaryCard });
      const file = overviewKt(fixtureDir);
      const original = fs.readFileSync(file, 'utf8');
      const pristine = snapshot(fixtureDir);
      const before = await page.capture(await editor.frameRect(), 'E12n-before');
      await clickTextRow(editor, relay, 'overview', 'Synced this morning');
      const selected = await page.capture(await editor.frameRect());
      const r = await page.eval(`(() => {
        const r = [...document.querySelectorAll('.pane.right .prop')].find((p) => p.querySelector('.prop-label')?.textContent === 'text');
        const b = [...r.querySelectorAll('.prop-actions button')].find((b) => b.textContent.trim() === '@'); b.scrollIntoView({ block: 'center' });
        const q = b.getBoundingClientRect(); return { x: q.x + q.width / 2, y: q.y + q.height / 2 }; })()`);
      ok(r, 'the text row has an @ button');
      await page.click(r.x, r.y);
      const offered = await page.eval(`[...document.querySelectorAll('.pane.right .bind-list [data-field]')].map((e) => e.getAttribute('data-field'))`);
      equal(offered, ['subtitle'], 'the picker offers the one declared String field');
      await editor.clickOn('.pane.right .bind-picker button', 'New field…');
      ok(await page.eval(`!!document.querySelector('.pane.right .bind-new:not([hidden])')`), 'the form shows');
      equal(await page.eval(`document.querySelector('.pane.right [aria-label="new field name"]').value`), 'text', 'the name is suggested from the parameter');
      equal(await page.eval(`document.querySelector('.pane.right .bind-preview').textContent`), "+ val text: String   (in the screen's Bindings)",
        'the preview names the member and the interface it is added to');
      await sleep(600);
      await expectBytes(file, original, 'opening the form wrote to overview.kt');

      // A taken name is refused inline and writes nothing: `subtitle` exists; `restock` is a function but not a field, so the
      // form's check is on declared fields (the engine refuses the rest).
      const nameBox = await editor.centreOf('.pane.right [aria-label="new field name"]');
      await page.click(nameBox.x, nameBox.y);
      await page.eval(`document.querySelector('.pane.right [aria-label="new field name"]').select()`);
      await page.type('headline');
      await page.waitFor(`document.querySelector('.pane.right .bind-preview').textContent.includes('val headline: String')`, { message: 'the preview did not follow the typed name' });
      await sleep(600);
      await expectBytes(file, original, 'typing the name wrote to overview.kt');
      await editor.clickOn('.pane.right .bind-new button', 'Add field and bind');

      const text = await waitForFile(file, (t) => t.includes('text = b.headline,'), { message: 'the bound row was never written' });
      log(`interface: ${text.slice(text.lastIndexOf('interface OverviewScreenBindings'))}`);
      ok(text.includes('  /** TODO(portal): implement — auto-added for a portal binding. */\n  val headline: String get() = ""\n}'),
        'the Bindings interface declares `val headline: String` with a default getter, last, under a TODO');
      ok(!text.includes('"Synced this morning"'), 'the literal is gone from the call');
      const changes = changedSources(pristine, snapshot(fixtureDir));
      log(`write-back: ${JSON.stringify(changes)}`);
      equal(changes.map((c) => c.file), ['src/screens/overview.kt'], 'only overview.kt changed');
      // The call and the interface are far apart, so the span diff covers everything between: compare the lines as a multiset.
      const count = (t) => t.split('\n').reduce((m, l) => m.set(l, (m.get(l) ?? 0) + 1), new Map());
      const was = count(original);
      const now = count(text);
      const delta = (a, b) => [...b].flatMap(([l, n]) => Array((n - (a.get(l) ?? 0)) > 0 ? n - (a.get(l) ?? 0) : 0).fill(l));
      equal(delta(now, was), ['      text = "Synced this morning",'], 'one line left the call');
      equal(delta(was, now).sort(),
        ['  /** TODO(portal): implement — auto-added for a portal binding. */', '  val headline: String get() = ""', '      text = b.headline,'].sort(),
        'the call line, the member and its TODO are all that was added');
      equal(await page.eval(`document.querySelector('.bind-picker') == null`), true, 'the picker closed');
      const shown = await page.eval(`(() => { const r = [...document.querySelectorAll('.pane.right .prop')].find((p) => p.querySelector('.prop-label')?.textContent === 'text');
        return r ? r.textContent : null; })()`);
      log(`text row now: ${shown}`);
      ok(shown?.includes('headline'), 'the panel\'s text row shows the bound field');
      await page.screenshot('E12n-after');

      // ONE undo takes both the field and the binding back.
      ok(await frameChangedFrom(page, editor, selected, 0.0003, 'E12n-bound') > 0.0003, 'the canvas redrew the bound text (the selection is the same in both shots)');
      await editor.clickUndo();
      await expectBytes(file, original, 'one Undo did not give overview.kt back byte for byte (field and binding)');
      await editor.clearSelection();
      const diff = await frameBackTo(page, editor, before, 'E12n-undone');
      log(`frame diff after undo: ${diff}`);
      ok(diff < 0.001, 'after Undo the canvas is drawn as it was before');
    },
  },
  {
    id: 'E15d',
    generatedOnly: 'the palette\'s app component insert on a generated screen (StatusChip, fixture-generated/src/components) exists only on the generated pair',
    title: 'dragging an app component from the palette drops it between two siblings, at the line the drop shows, selects it, redraws the canvas, and Undo is byte-exact',
    async run({ page, editor, fixtureDir, log }) {
      await editor.open('overview', { readyColor: COLORS.summaryCard });
      const file = overviewKt(fixtureDir);
      const original = fs.readFileSync(file, 'utf8');
      const before = await frameShot(page, editor);
      const source = await paletteRow(page, editor, 'StatusChip');
      // The lower edge of SummaryCard (an instance): between it and the Spacer that follows.
      const card = await editor.findColor(COLORS.summaryCard);
      ok(card, 'SummaryCard is drawn');
      let marker = null;
      const dragged = await page.dragAndDrop(source.x, source.y, card.cx, card.bottom - 3, {
        during: async () => {
          marker = await page.eval(`(() => { const d = document.querySelector('.drop-line');
            if (!d || getComputedStyle(d).display === 'none') return null;
            const b = d.getBoundingClientRect(); return { cls: d.className, y: b.y + b.height / 2 }; })()`);
          await page.screenshot('E15d-drop-line');
        },
      });
      ok(dragged, 'pressing on the palette row and moving started a drag');
      log(`drop line: ${JSON.stringify(marker)}; card ${JSON.stringify(card)}`);
      ok(marker && marker.cls === 'drop-line', 'a drop line shows while over the card\'s lower edge');
      ok(Math.abs(marker.y - card.bottom) <= 3, 'the line sits on the card\'s bottom edge');

      const text = await waitForFile(file, (t) => t !== original, { message: 'the drop was never written to overview.kt' });
      const placed = /      alerts = "3",\n    \)\n    StatusChip\(label = "Label", tint = Color\(0xFF000000\)\)\n    Spacer\(\n      modifier = Modifier.height\(12.dp\),\n    \)\n    Box\(/;
      ok(placed.test(text), 'the StatusChip call sits between the SummaryCard and the Spacer after it, with placeholders and no modifier');
      equal(text.split('StatusChip(').length - 1, 2, 'one new call beside the fixture\'s own');
      equal(text.split('import fieldnotes.components.StatusChip\n').length - 1, 1, 'the import is not added twice');
      await page.waitFor(`/^StatusChip/.test(document.querySelector('.pane.right .card')?.firstElementChild?.textContent ?? '')`, { timeout: 5000, message: 'the new StatusChip was not selected' });
      const rows = await editor.outline();
      const i = rows.findIndex((r) => r.selected);
      equal(rows[i]?.type, 'StatusChip', 'the selected outline row is the new instance');
      equal(rows[i - 1]?.type, 'SummaryCard', 'the row above it is the SummaryCard');
      ok(await frameChangedFrom(page, editor, before, 0.01, 'E15d-shifted') > 0.01, 'the canvas redrew: everything below the new chip moved');
      await page.screenshot('E15d-after-drop');
      await page.click(1, 1);
      await editor.clickUndo();
      await expectBytes(file, original, 'Undo did not give overview.kt back byte for byte');
      const diff = await frameBackTo(page, editor, before, 'E15d-undone');
      log(`frame diff after undo: ${diff}`);
      ok(diff < 0.001, 'after Undo the canvas is drawn as it was before');
    },
  },
  {
    id: 'E15e',
    generatedOnly: 'ActionCard\'s required `onAction` through the action picker is the generated palette\'s (#491); the legacy palette has no app-component signatures',
    title: 'inserting an app component with a REQUIRED event asks which Bindings action: cancel inserts nothing, choosing writes that action, Undo is byte-exact',
    async run({ page, editor, fixtureDir, log }) {
      await editor.open('overview', { readyColor: COLORS.summaryCard });
      const file = overviewKt(fixtureDir);
      const original = fs.readFileSync(file, 'utf8');
      const before = await frameShot(page, editor);
      const undoBefore = await editor.undoRedo();
      const row = await paletteRow(page, editor, 'ActionCard');
      await page.click(row.x, row.y);
      await page.waitFor(`!!document.querySelector('[data-action-picker]')`, { timeout: 5000, message: 'the action picker never opened' });
      let p = await pickerState(page);
      log(`picker: ${JSON.stringify(p)}`);
      ok(/onAction/.test(p.text), 'the picker names the event: onAction');
      equal(p.options, ['choose an action…', 'archive', 'restock'], 'it offers the screen\'s argument-free Bindings actions, in declaration order');
      equal(p.insertDisabled, true, 'Insert is disabled until an action is chosen');
      await page.screenshot('E15e-picker');
      await sleep(600);
      await expectBytes(file, original, 'opening the picker wrote to overview.kt');

      // Cancel: nothing is inserted.
      await page.click(p.cancel.x, p.cancel.y);
      equal(await page.eval(`!!document.querySelector('[data-action-picker]')`), false, 'Cancel closes the picker');
      await sleep(800);
      await expectBytes(file, original, 'cancelling the picker changed overview.kt');
      equal(await page.eval(`document.querySelector('.pane.right .card')?.firstElementChild?.textContent ?? ''`).then((t) => /^ActionCard/.test(t)), false, 'no ActionCard is selected');
      ok(diffFraction(before, await frameShot(page, editor)) < 0.001, 'the canvas did not change');
      equal(await editor.undoRedo(), undoBefore, 'cancelling left the Undo and Redo buttons as they were');

      // Choose: the call is wired to the chosen action.
      await page.click(row.x, row.y);
      await page.waitFor(`!!document.querySelector('[data-action-picker]')`, { timeout: 5000, message: 'the picker did not reopen' });
      ok(await chooseOption(page, 'restock'), 'the option "restock" (the second offered) is chosen');
      p = await pickerState(page);
      equal(p.insertDisabled, false, 'Insert is enabled once an action is chosen');
      await page.click(p.insert.x, p.insert.y);
      const text = await waitForFile(file, (t) => t !== original, { message: 'the chosen insert was never written to overview.kt' });
      log(`written: ${text.slice(text.lastIndexOf('    ActionCard('))}`);
      equal(text.split('ActionCard(').length - 1, 2, 'one new call beside the fixture\'s own');
      // No selection: the call goes at the end of the root Column, right after the fixture's StatusChip instance.
      ok(text.includes('      modifier = Modifier.padding(4.dp),\n    )\n    ActionCard(label = "Label", hint = "Hint", onAction = { b.restock() })\n  }\n}\n'),
        'the new call is the last child of the root Column, after the StatusChip, wired to the CHOSEN action (restock, not archive)');
      equal(text.split('onAction = { b.restock() }').length - 1, 2, 'restock is wired twice: the fixture\'s own ActionCard and the new one');
      equal(text.includes('b.archive()'), false, 'the action that was offered first (archive) is not wired');
      equal(await page.eval(`!!document.querySelector('[data-action-picker]')`), false, 'the picker is closed');
      await page.waitFor(`/^ActionCard/.test(document.querySelector('.pane.right .card')?.firstElementChild?.textContent ?? '')`, { timeout: 5000, message: 'the new ActionCard was not selected' });
      await sleep(600);
      ok(diffFraction(before, await frameShot(page, editor)) > 0.0005, 'the canvas drew the new card');
      await page.screenshot('E15e-after');
      await page.click(1, 1);
      await editor.clickUndo();
      await expectBytes(file, original, 'Undo did not give overview.kt back byte for byte');
    },
  },
  {
    id: 'E15f',
    generatedOnly: 'the generated palette (groups\' widgets with slots, scope-only widgets under their scope) exists only on the generated pair',
    title: 'dragging a generated widget with a slot (Card) from the palette inserts a container at the drop line; a scope-only widget (NavigationBarItem) is not offered outside a Row, and is inside one',
    async run({ page, editor, relay, fixtureDir, log }) {
      await editor.open('overview', { readyColor: COLORS.summaryCard });
      const file = overviewKt(fixtureDir);
      const original = fs.readFileSync(file, 'utf8');
      const before = await frameShot(page, editor);
      const palette = () => page.eval(`[...document.querySelectorAll('.pal-row .t')].map((e) => e.textContent.trim())`);

      // A scope-only widget: with nothing selected (the root Column's scope) it is not in the palette; under a Row it is.
      await editor.clickOn('.pane.left input');
      await page.type('NavigationBar');
      // The filter has applied once the list shows a NavigationBar widget that is not scoped (the bar itself): only then is "no Item" meaningful.
      await page.waitFor(`[...document.querySelectorAll('.pal-row .t')].some((e) => /^NavigationBar\\b/.test(e.textContent.trim()))`,
        { timeout: 5000, message: 'the palette\'s filter never showed NavigationBar' });
      equal((await palette()).includes('NavigationBarItem'), false, 'NavigationBarItem (RowScope) is not offered at the root Column');
      const i = (await editor.outline()).findIndex((r) => r.type === 'Row');
      ok(i >= 0, 'the overview has a Row');
      await editor.clickOutlineRow(i);
      await page.waitFor(`[...document.querySelectorAll('.pal-row .t')].some((e) => e.textContent.trim() === 'NavigationBarItem')`,
        { timeout: 5000, message: 'NavigationBarItem is not offered with a Row selected' });
      await page.screenshot('E15f-scope-offered');
      await sleep(400);
      await expectBytes(file, original, 'selecting and searching wrote to overview.kt');
      await editor.clearSelection();
      await page.waitFor(`![...document.querySelectorAll('.pal-row .t')].some((e) => e.textContent.trim() === 'NavigationBarItem')`,
        { timeout: 5000, message: 'NavigationBarItem is still offered after the selection moved back out of the Row' });

      // A widget with a slot, dropped at the lower edge of "Cedar marsh"'s box: a new Card there, ready for children.
      const source = await paletteRow(page, editor, 'Card', 'Card(content)'); // the overload with no event
      const sites = await editor.findColor(0xFF43A047 | 0); // 0xFF43A047, the three site boxes (their union)
      ok(sites, 'the site boxes are drawn');
      const x = sites.cx;
      const y = sites.top + sites.height * (2 / 3 - 0.02); // near the bottom of the second box
      let marker = null;
      const dragged = await page.dragAndDrop(source.x, source.y, x, y, {
        during: async () => {
          marker = await page.eval(`(() => { const d = document.querySelector('.drop-line');
            if (!d || getComputedStyle(d).display === 'none') return null;
            const b = d.getBoundingClientRect(); return { cls: d.className, y: b.y + b.height / 2 }; })()`);
          await page.screenshot('E15f-drop-line');
        },
      });
      ok(dragged, 'pressing on the palette row and moving started a drag');
      log(`drop line: ${JSON.stringify(marker)}; boxes ${JSON.stringify(sites)}`);
      ok(marker, 'a drop line or box shows over the canvas');
      const text = await waitForFile(file, (t) => t !== original, { message: 'the Card drop was never written to overview.kt' });
      const at = text.search(/\n\s+Card[ (]/);
      log(`written: ${text.slice(Math.max(at - 150, 0), at + 200)}`);
      ok(/text = "Cedar marsh",\n {8}fontSize = 14\.sp,\n {8}color = Color\(0xFFFFFFFF\),\n {6}\)\n {6}Card \{\n {6}\}\n {4}\}\n {4}Spacer\(/.test(text), 'an empty Card block follows "Cedar marsh"\'s Text, inside that Box (a drop on a container\'s lower edge lands inside, as in E15)');
      ok(text.includes('import dev.keliver.compose.material3.Card\n'), 'its import was added');
      await page.waitFor(`/^Card/.test(document.querySelector('.pane.right .card')?.firstElementChild?.textContent ?? '')`, { timeout: 5000, message: 'the new Card was not selected' });
      ok(await frameChangedFrom(page, editor, before, 0.0003, 'E15f-after-drop') > 0.0003, 'the canvas redrew with the new Card (selection outline and the "Card is empty" hint)');
      await editor.clickUndo();
      await expectBytes(file, original, 'Undo did not give overview.kt back byte for byte');
      await editor.clearSelection();
      // The editor's "Card is empty" hint is drawn over the frame for a few seconds: frameBackTo waits it out.
      const diff = await frameBackTo(page, editor, before, 'E15f-undone', 15000);
      log(`frame diff after undo: ${diff}`);
      ok(diff < 0.001, 'after Undo the canvas is drawn as it was before');
    },
  },
];
