// The properties panel's typed controls (WP-C): a number is written once, on
// commit, and never while invalid (E11); a colour keeps its alpha (E10); an
// Int-coded prop is a dropdown of names (E8); `@` binds a declared field and
// adds nothing to the contract (E12). Every edit is checked on disk (one
// surgical line) and undone byte for byte.
import fs from 'node:fs';
import path from 'node:path';
import { equal, ok } from '../lib/assert.mjs';
import { changedSources, expectBytes, snapshot, waitForFile } from '../lib/fixture.mjs';
import { sleep } from '../lib/browser.mjs';
import { clickTextRow, L, SRC, outlineTypes } from '../lib/vocab.mjs';
import { COLORS } from './fixture-map.mjs';

const overviewKt = (dir) => path.join(dir, 'src/screens/overview.kt');

/** The properties row labelled [label]: its control's state, and the centres of its parts. */
function row(page, label) {
  return page.eval(`(() => {
    const r = [...document.querySelectorAll('.pane.right .prop')].find(p => p.querySelector('.prop-label')?.textContent === ${JSON.stringify(label)});
    if (!r) return null;
    const c = (e) => { if (!e) return null; const b = e.getBoundingClientRect(); return { x: b.x + Math.min(b.width / 2, 40), y: b.y + b.height / 2 }; };
    const input = r.querySelector('.prop-ctl input:not([type=color]), .prop-ctl textarea');
    const select = r.querySelector('.prop-ctl select');
    return {
      value: input?.value ?? null, input: c(input), invalid: !!input?.classList.contains('invalid'),
      error: r.querySelector('.field-err')?.textContent ?? '',
      select: c(select), selected: select ? select.options[select.selectedIndex].textContent : null,
      options: select ? [...select.options].map(o => o.textContent) : [],
      alpha: c(r.querySelector('.color-ctl .alpha')), hex: r.querySelector('.color-ctl .hex')?.value ?? null,
      buttons: Object.fromEntries([...r.querySelectorAll('.prop-actions button')].map(b => [b.textContent.trim(), c(b)])),
    };
  })()`);
}

/** Selects the focused field's text with real input. */
async function selectAll(page) {
  const mac = process.platform === 'darwin';
  await page.press('a', { modifiers: [mac ? 'Meta' : 'Control'], commands: ['selectAll'] });
}

/** The undo stack's depth, from the Undo button's title. */
async function undoDepth(editor) {
  return Number(/(\d+) step/.exec((await editor.undoRedo()).undo.title)?.[1] ?? NaN);
}

export default [
  {
    id: 'E11',
    legacyOnly: 'it asserts the legacy panel\'s row and messages ("Font size", "Enter a whole number", "Font size must be at least 1", `fontSize = 18,`); the generated counterpart is E11g (a TextUnit fontSize: label `fontSize`, "Enter a number", "A text size can\'t be negative", `fontSize = 18.sp,`)',
    title: 'a number field refuses non-numbers and out-of-range values inline and writes a valid one once, on Enter',
    async run({ page, editor, fixtureDir, log }) {
      await editor.open('overview', { readyColor: COLORS.summaryCard });
      const file = overviewKt(fixtureDir);
      const original = fs.readFileSync(file, 'utf8');
      const pristine = snapshot(fixtureDir);
      await editor.clickOutlineRowOf('StyledText', 'Synced this morning');
      const depth = await undoDepth(editor);
      let r = await row(page, 'Font size');
      equal(r?.value, '11', 'the Font size field shows the argument');

      await page.click(r.input.x, r.input.y);
      await selectAll(page);
      await page.type('abc');
      await page.press('Enter');
      await sleep(600);
      r = await row(page, 'Font size');
      ok(r.invalid, '"abc" marks the field invalid');
      equal(r.error, 'Enter a whole number', 'and says why, under the field');
      await expectBytes(file, original, '"abc" was written to overview.kt');

      await page.click(r.input.x, r.input.y);
      await selectAll(page);
      await page.type('-5');
      await page.press('Tab');
      await sleep(600);
      r = await row(page, 'Font size');
      equal(r.error, 'Font size must be at least 1', '-5 is refused with its reason');
      await expectBytes(file, original, '-5 was written to overview.kt');

      // A two-key value typed then committed: one write, one undo step.
      await page.click(r.input.x, r.input.y);
      await selectAll(page);
      await page.type('18');
      await sleep(600);
      await expectBytes(file, original, 'typing wrote to overview.kt before Enter');
      await page.press('Enter');
      await waitForFile(file, (t) => t.includes('fontSize = 18'), { message: 'fontSize = 18 was never written' });
      const changes = changedSources(pristine, snapshot(fixtureDir));
      log(`write-back: ${JSON.stringify(changes)}`);
      equal(changes.map((c) => [c.file, c.lines.removed, c.lines.added]),
        [['src/screens/overview.kt', ['      fontSize = 11,'], ['      fontSize = 18,']]], 'only the fontSize argument changed');
      await sleep(400);
      equal(await undoDepth(editor), depth + 1, 'the committed value is one undo step');
      await editor.clickUndo();
      await expectBytes(file, original, 'Undo did not restore overview.kt byte for byte');
    },
  },
  {
    id: 'E10',
    legacyOnly: 'it asserts the legacy panel\'s row ("Color argb") and Int write (`colorArgb = -10525848,`); the generated counterpart is E10g (a Color value: label `color`, written as `Color(0x805F6368)`)',
    title: 'a colour shows #AARRGGBB; setting its opacity writes the same colour with the new alpha byte',
    async run({ page, editor, fixtureDir, log }) {
      await editor.open('overview', { readyColor: COLORS.summaryCard });
      const file = overviewKt(fixtureDir);
      const original = fs.readFileSync(file, 'utf8');
      const pristine = snapshot(fixtureDir);
      await editor.clickOutlineRowOf('StyledText', 'Synced this morning');
      let r = await row(page, 'Color argb');
      const argb = -10525848;
      const hex = (v) => '#' + (v >>> 0).toString(16).toUpperCase().padStart(8, '0');
      equal(r?.hex, hex(argb), 'the colour shows as #AARRGGBB');
      await page.click(r.alpha.x, r.alpha.y);
      await selectAll(page);
      await page.type('50');
      await page.press('Enter');
      const half = ((argb & 0xFFFFFF) | 0x80000000) | 0;
      await waitForFile(file, (t) => t.includes(`colorArgb = ${half},`), { message: `colorArgb = ${half} was never written` });
      const changes = changedSources(pristine, snapshot(fixtureDir));
      log(`write-back: ${JSON.stringify(changes)}`);
      equal(changes.map((c) => [c.lines.removed, c.lines.added]),
        [[[`      colorArgb = ${argb},`], [`      colorArgb = ${half},`]]], 'only the colour argument changed, its RGB kept');
      r = await row(page, 'Color argb');
      equal(r.hex, hex(half), 'the hex shows the new alpha');
      await editor.clickUndo();
      await expectBytes(file, original, 'Undo did not restore overview.kt byte for byte');
    },
  },
  {
    id: 'E8',
    legacyOnly: 'it asserts legacy\'s enums by name (Constraint Fill/Wrap, Overflow, CrossAxisAlignment, StyledText.align\'s KDoc codes), none of which exists in the generated groups; the generated counterpart is E8g (a Column\'s `verticalArrangement` / `horizontalAlignment` dropdowns)',
    title: "an Int-coded prop is a dropdown of the schema's names; choosing one writes its code",
    async run({ page, editor, fixtureDir, log }) {
      await editor.open('overview', { readyColor: COLORS.summaryCard });
      const file = overviewKt(fixtureDir);
      const original = fs.readFileSync(file, 'utf8');
      const pristine = snapshot(fixtureDir);
      // The layout enums, by name.
      await editor.clickOutlineRow(0); // the root Column
      equal((await row(page, 'Horizontal alignment'))?.options, ['Start', 'Center', 'End', 'Stretch'], 'Horizontal alignment lists CrossAxisAlignment by name');
      equal((await row(page, 'Width'))?.options, ['Wrap', 'Fill'], 'Width is Wrap / Fill');
      equal((await row(page, 'Overflow'))?.options, ['Clip', 'Scroll'], 'Overflow is Clip / Scroll');
      // A first argument on `Column { … }` (no argument list) goes in a new list after its name;
      // its undo gives the file back as it was.
      await editor.clickOn('.pane.right .prop-label', 'Width', { exact: true });
      const width = `document.getElementById([...document.querySelectorAll('.pane.right .prop-label')]
        .find(l => l.textContent === 'Width').getAttribute('for'))`;
      await page.press('ArrowDown');
      await sleep(800);
      if (fs.readFileSync(file, 'utf8') === original) {
        log('native select: ArrowDown wrote nothing (macOS headless) — Width set by script + change event');
        await page.eval(`(() => { const s = ${width}; s.value = '1'; s.dispatchEvent(new Event('change')); })()`);
      }
      await waitForFile(file, (t) => /Column\(width = Constraint\.Fill\) \{/.test(t), { message: 'Width = Fill was never written as Column(width = Constraint.Fill) {' });
      log(`first argument: ${JSON.stringify(changedSources(pristine, snapshot(fixtureDir)))}`);
      await page.click(1, 1);
      await editor.clickUndo();
      await waitForFile(file, (t) => t === original, { message: 'undoing Width did not give the file back' });

      // A KDoc-listed code (StyledText.align: 0 start, 1 center, 2 end, 3 justify), chosen.
      await editor.clickOutlineRowOf('StyledText', 'Synced this morning');
      const r = await row(page, 'Align');
      equal(r?.options, ['Start', 'Center', 'End', 'Justify'], 'Align lists its codes by name');
      equal(r.selected, 'Start', 'an unset Align shows its default');
      // A click on the label focuses the dropdown without opening its list; ArrowDown then
      // moves it to the next name (Chrome on Linux). Chrome on macOS opens its native list
      // for ArrowDown instead, which a headless browser cannot drive: there — and only
      // there — the value is set by script and a `change` dispatched, as AUDIT.md's method
      // does for native selects. Both paths go through the editor's own change handler.
      await editor.clickOn('.pane.right .prop-label', 'Align', { exact: true });
      equal(await page.eval(`document.activeElement?.tagName`), 'SELECT', 'clicking the label focuses its dropdown');
      const select = `document.getElementById([...document.querySelectorAll('.pane.right .prop-label')]
        .find(l => l.textContent === 'Align').getAttribute('for'))`;
      await page.press('ArrowDown');
      await sleep(800);
      if (fs.readFileSync(file, 'utf8') === original) {
        log(`native select: ArrowDown wrote nothing (value ${await page.eval(`${select}.value`)}; macOS headless) — set by script + change event`);
        await page.eval(`(() => { const s = ${select}; s.value = '1'; s.dispatchEvent(new Event('change')); })()`);
      }
      await waitForFile(file, (t) => t.includes('align = 1,'), { message: 'choosing Center never wrote align = 1' });
      const changes = changedSources(pristine, snapshot(fixtureDir));
      log(`write-back: ${JSON.stringify(changes)}`);
      equal(changes.map((c) => c.lines.added), [['      align = 1,']], 'only the align argument was added');
      equal((await row(page, 'Align'))?.selected, 'Center', 'the dropdown shows Center');
      await page.click(1, 1);
      await editor.clickUndo();
      await expectBytes(file, original, 'Undo did not restore overview.kt byte for byte');
    },
  },
  {
    id: 'E11g',
    generatedOnly: 'E11 for the generated inspector: a TextUnit field (`fontSize`), whose rule is "a number, not negative" (EditorComposeInspector.kt: textUnitEditor); E11 itself asserts the legacy panel',
    title: 'a TextUnit number field (fontSize) refuses non-numbers and a negative value inline and writes a valid one once, on Enter',
    async run({ page, editor, relay, fixtureDir, log }) {
      await editor.open('overview', { readyColor: COLORS.summaryCard });
      const file = overviewKt(fixtureDir);
      const original = fs.readFileSync(file, 'utf8');
      const pristine = snapshot(fixtureDir);
      await clickTextRow(editor, relay, 'overview', 'Synced this morning');
      const depth = await undoDepth(editor);
      let r = await row(page, L.fontSize);
      equal(r?.value, '11', 'the fontSize field shows the argument (11.sp)');

      await page.click(r.input.x, r.input.y);
      await selectAll(page);
      await page.type('abc');
      await page.press('Enter');
      await sleep(600);
      r = await row(page, L.fontSize);
      ok(r.invalid, '"abc" marks the field invalid');
      equal(r.error, 'Enter a number', 'and says why, under the field');
      await expectBytes(file, original, '"abc" was written to overview.kt');

      await page.click(r.input.x, r.input.y);
      await selectAll(page);
      await page.type('-5');
      await page.press('Tab');
      await sleep(600);
      r = await row(page, L.fontSize);
      equal(r.error, "A text size can't be negative", '-5 is refused with its reason');
      await expectBytes(file, original, '-5 was written to overview.kt');

      // A two-key value typed then committed: one write, one undo step.
      await page.click(r.input.x, r.input.y);
      await selectAll(page);
      await page.type('18');
      await sleep(600);
      await expectBytes(file, original, 'typing wrote to overview.kt before Enter');
      await page.press('Enter');
      await waitForFile(file, (t) => t.includes('fontSize = 18.sp'), { message: 'fontSize = 18.sp was never written' });
      const changes = changedSources(pristine, snapshot(fixtureDir));
      log(`write-back: ${JSON.stringify(changes)}`);
      equal(changes.map((c) => [c.file, c.lines.removed, c.lines.added]),
        [['src/screens/overview.kt', [SRC.fontSizeLine(11)], [SRC.fontSizeLine(18)]]],
        'only the fontSize argument changed');
      await sleep(400);
      equal(await undoDepth(editor), depth + 1, 'the committed value is one undo step');
      await editor.clickUndo();
      await expectBytes(file, original, 'Undo did not restore overview.kt byte for byte');
    },
  },
  {
    id: 'E10g',
    generatedOnly: 'E10 for the generated inspector: a Color value (`color`, `Color(0xAARRGGBB)`; EditorComposeInspector.kt: colorEditor, the same colour control); E10 itself asserts the legacy panel and its Int write',
    title: 'a Color value shows #AARRGGBB; setting its opacity writes the same colour with the new alpha byte',
    async run({ page, editor, relay, fixtureDir, log }) {
      await editor.open('overview', { readyColor: COLORS.summaryCard });
      const file = overviewKt(fixtureDir);
      const original = fs.readFileSync(file, 'utf8');
      const pristine = snapshot(fixtureDir);
      await clickTextRow(editor, relay, 'overview', 'Synced this morning');
      let r = await row(page, L.color);
      const argb = 0xFF5F6368 | 0;
      const hex = (v) => '#' + (v >>> 0).toString(16).toUpperCase().padStart(8, '0');
      equal(r?.hex, hex(argb), 'the colour shows as #AARRGGBB');
      await page.click(r.alpha.x, r.alpha.y);
      await selectAll(page);
      await page.type('50');
      await page.press('Enter');
      const half = ((argb & 0xFFFFFF) | 0x80000000) | 0;
      const halfHex = (half >>> 0).toString(16).toUpperCase().padStart(8, '0');
      await waitForFile(file, (t) => t.includes(SRC.colorLine(halfHex)), { message: `${hex(half)} was never written as Color(0x${halfHex})` });
      const changes = changedSources(pristine, snapshot(fixtureDir));
      log(`write-back: ${JSON.stringify(changes)}`);
      equal(changes.map((c) => [c.lines.removed, c.lines.added]),
        [[[SRC.colorLine('FF5F6368')], [SRC.colorLine(halfHex)]]], 'only the colour argument changed, its RGB kept');
      r = await row(page, L.color);
      equal(r.hex, hex(half), 'the hex shows the new alpha');
      await editor.clickUndo();
      await expectBytes(file, original, 'Undo did not restore overview.kt byte for byte');
    },
  },
  {
    id: 'E8g',
    generatedOnly: 'the generated counterpart of E8 (legacy\'s Int-coded enums do not exist in the generated groups): Compose\'s Alignment / Arrangement dropdowns (EditorComposeInspector.kt: wireSelect, arrangementEditor)',
    title: "a Column's alignment and arrangement are dropdowns of Compose's names; choosing one writes it",
    async run({ page, editor, fixtureDir, log }) {
      await editor.open('overview', { readyColor: COLORS.summaryCard });
      const file = overviewKt(fixtureDir);
      const original = fs.readFileSync(file, 'utf8');
      const pristine = snapshot(fixtureDir);
      await editor.clickOutlineRow(0); // the root Column
      const h = await row(page, 'horizontalAlignment');
      equal(h?.options, ['default', 'Start', 'CenterHorizontally', 'End'], 'horizontalAlignment lists Alignment.Horizontal by name');
      equal(h.selected, 'default', 'an unset horizontalAlignment shows "default"');
      const v = await row(page, 'verticalArrangement');
      equal(v?.options, ['default', 'Top', 'Bottom', 'Center', 'SpaceBetween', 'SpaceAround', 'SpaceEvenly', 'spacedBy'],
        'verticalArrangement lists Arrangement.Vertical by name');
      // Native dropdowns cannot be driven over CDP: focus the dropdown as a click on its label does, pick the
      // option by its text, and fire the `change` the editor's own handler listens for.
      const pick = (label, option) => page.eval(`(() => {
        const l = [...document.querySelectorAll('.pane.right .prop-label')].find(l => l.textContent === ${JSON.stringify(label)});
        const s = document.getElementById(l.getAttribute('for'));
        s.focus(); s.value = [...s.options].find(o => o.textContent === ${JSON.stringify(option)}).value;
        s.dispatchEvent(new Event('change')); return true; })()`);
      await editor.clickOn('.pane.right .prop-label', 'horizontalAlignment', { exact: true });
      equal(await page.eval(`document.activeElement?.tagName`), 'SELECT', 'clicking the label focuses its dropdown');
      await pick('horizontalAlignment', 'CenterHorizontally');
      await waitForFile(file, (t) => t.includes('horizontalAlignment = Alignment.CenterHorizontally'), { message: 'choosing CenterHorizontally was never written' });
      const changes = changedSources(pristine, snapshot(fixtureDir));
      log(`write-back: ${JSON.stringify(changes)}`);
      // The line diff pairs the shifted lines positionally, so compare the file with the edit undone by hand: the only
      // differences are the new import and the root Column's first argument list.
      const now = fs.readFileSync(file, 'utf8');
      equal(now, original
        .replace('import dev.keliver.compose.ui.Modifier\n', 'import dev.keliver.compose.ui.Alignment\nimport dev.keliver.compose.ui.Modifier\n')
        .replace('\n  Column {\n', '\n  Column(horizontalAlignment = Alignment.CenterHorizontally) {\n'),
        'only the Alignment import and the root Column\'s horizontalAlignment argument were added');
      equal(changes.map((c) => c.file), ['src/screens/overview.kt'], 'only overview.kt changed');
      equal((await row(page, 'horizontalAlignment'))?.selected, 'CenterHorizontally', 'the dropdown shows the choice');
      await pick('verticalArrangement', 'Center');
      await waitForFile(file, (t) => t.includes('verticalArrangement = Arrangement.Center'), { message: 'choosing Center was never written' });
      equal((await row(page, 'verticalArrangement'))?.selected, 'Center', 'the arrangement dropdown shows the choice');
      await page.click(1, 1);
      for (let i = 0; i < 6 && !(await editor.undoRedo()).undo.disabled; i++) {
        await editor.clickUndo();
        await sleep(400);
      }
      await expectBytes(file, original, 'undoing both choices did not restore overview.kt byte for byte');
    },
  },
  {
    id: 'E12',
    title: '@ opens a picker of declared fields and writes nothing; picking one binds it without touching the Bindings interface',
    async run({ page, editor, relay, fixtureDir, log }) {
      await editor.open('overview', { readyColor: COLORS.summaryCard });
      const file = overviewKt(fixtureDir);
      const original = fs.readFileSync(file, 'utf8');
      const pristine = snapshot(fixtureDir);
      await clickTextRow(editor, relay, 'overview', 'Synced this morning');
      const r = await row(page, L.text);
      ok(r?.buttons['@'], 'the Text row has an @ button');
      await page.click(r.buttons['@'].x, r.buttons['@'].y);
      const offered = await page.eval(`[...document.querySelectorAll('.pane.right .bind-list [data-field]')].map(e => e.getAttribute('data-field'))`);
      equal(offered, ['subtitle'], "the picker offers the screen's String fields");
      await sleep(600);
      await expectBytes(file, original, 'opening the picker wrote to overview.kt');
      await editor.clickOn('.pane.right .bind-list [data-field]', 'subtitle');
      await waitForFile(file, (t) => t.includes('text = b.subtitle,') && !t.includes('"Synced this morning"'), { message: 'the binding was never written' });
      const changes = changedSources(pristine, snapshot(fixtureDir));
      log(`write-back: ${JSON.stringify(changes)}`);
      equal(changes.map((c) => [c.lines.removed, c.lines.added]),
        [[['      text = "Synced this morning",'], ['      text = b.subtitle,']]], 'only the argument changed: no field was added to the interface');
      await editor.clickUndo();
      await expectBytes(file, original, 'Undo did not restore overview.kt byte for byte');
    },
  },
  {
    id: 'R3',
    title: 'a condition changed twice in its dropdown, without leaving it, writes both changes',
    async run({ page, editor, fixtureDir, log }) {
      await editor.open('logbook', { readyColor: COLORS.entryRow });
      const file = path.join(fixtureDir, 'src/screens/logbook.kt');
      const original = fs.readFileSync(file, 'utf8');
      await editor.clickOutlineRowOf('Condition', 'syncPending');
      // Native dropdowns cannot be driven over CDP: focus it as a click does, pick by script, fire `change`.
      const pick = (label) => page.eval(`(() => {
        const s = [...document.querySelectorAll('.pane.right select')].find(s => [...s.options].some(o => o.text === ${JSON.stringify(label)}));
        if (!s) return false; s.focus(); s.value = [...s.options].find(o => o.text === ${JSON.stringify(label)}).value;
        s.dispatchEvent(new Event('change')); return document.activeElement === s; })()`);
      ok(await pick('is false'), 'the test dropdown is focused when "is false" is picked');
      await waitForFile(file, (t) => t.includes('if (!b.syncPending)'), { message: '"is false" was never written' });
      await sleep(800); // its reply has come back; the dropdown still has the keyboard
      ok(await pick('is true'), 'still in the dropdown, "is true" is picked');
      await waitForFile(file, (t) => t === original, { message: 'the second change (back to "is true") was lost' });
      log('both changes written');
    },
  },
  {
    id: 'H1',
    title: 'a text edited in place on the canvas is committed by Enter once; the panel then shows the new text',
    async run({ page, editor, relay, fixtureDir, log }) {
      await editor.open('overview', { readyColor: COLORS.summaryCard });
      const file = overviewKt(fixtureDir);
      const original = fs.readFileSync(file, 'utf8');
      await clickTextRow(editor, relay, 'overview', 'Synced this morning');
      await page.press('Enter'); // edit the selected text in place
      await page.waitFor(`document.activeElement?.classList.contains('inline-edit')`, { message: 'Enter did not open the in-place editor' });
      await page.caretToEnd();
      await page.type('!');
      await page.press('Enter');
      await waitForFile(file, (t) => t.includes('"Synced this morning!"'), { message: 'the in-place edit was never written' });
      await sleep(800);
      equal(await page.eval(`!!document.querySelector('.inline-edit')`), false, 'the in-place editor is closed, not reopened over the old text');
      equal((await editor.propField(L.text))?.value, 'Synced this morning!', 'the panel shows the text just written');
      await page.click(1, 1);
      await editor.clickUndo();
      await expectBytes(file, original, 'Undo did not give overview.kt back byte for byte');
    },
  },
  {
    id: 'E10c',
    generatedOnly: 'an app component\'s instance with a forwarded `modifier` and a `Color` parameter (fixture-generated/src/components/StatusChip.kt) exists only in the generated fixture: the generated grammar reads them (#515); the legacy grammar turns such a component opaque',
    title: 'an app component instance\'s Color argument is edited in the inspector, written as the call\'s own line, and undone byte for byte',
    async run({ page, editor, relay, fixtureDir, log }) {
      await editor.open('overview', { readyColor: COLORS.summaryCard });
      const file = overviewKt(fixtureDir);
      const original = fs.readFileSync(file, 'utf8');
      const pristine = snapshot(fixtureDir);
      const i = outlineTypes(await relay.doc('overview')).indexOf('StatusChip');
      ok(i >= 0, 'the overview has a StatusChip instance');
      await editor.clickOutlineRow(i);
      ok(/^StatusChip/.test((await editor.propsHeader()) ?? ''), 'the instance is selected');
      let r = await row(page, 'tint');
      const argb = 0xFF00897B | 0;
      const hex = (v) => '#' + (v >>> 0).toString(16).toUpperCase().padStart(8, '0');
      equal(r?.hex, hex(argb), 'the Color argument shows as #AARRGGBB in the "Compose arguments" rows');
      await page.click(r.alpha.x, r.alpha.y);
      await selectAll(page);
      await page.type('50');
      await page.press('Enter');
      const half = ((argb & 0xFFFFFF) | 0x80000000) | 0;
      const halfHex = (half >>> 0).toString(16).toUpperCase().padStart(8, '0');
      await waitForFile(file, (t) => t.includes(`      tint = Color(0x${halfHex}),`), { message: `${hex(half)} was never written as the instance's tint = Color(0x${halfHex})` });
      const changes = changedSources(pristine, snapshot(fixtureDir));
      log(`write-back: ${JSON.stringify(changes)}`);
      equal(changes.map((c) => [c.lines.removed, c.lines.added]),
        [[['      tint = Color(0xFF00897B),'], [`      tint = Color(0x${halfHex}),`]]],
        'only the instance\'s tint line changed (its label and modifier lines, and the component\'s own file, untouched)');
      r = await row(page, 'tint');
      equal(r.hex, hex(half), 'the hex shows the new alpha');
      await editor.clickUndo();
      await expectBytes(file, original, 'Undo did not give overview.kt back byte for byte');
    },
  },
];
