// AUDIT E15: drag a palette item onto the canvas. An insertion line shows
// where it will land, the drop inserts it there, and the new node is selected.
import fs from 'node:fs';
import path from 'node:path';
import { equal, near, ok } from '../lib/assert.mjs';
import { expectBytes, waitForFile } from '../lib/fixture.mjs';
import { DIVIDER, SRC, outlineType } from '../lib/vocab.mjs';
import { COLORS } from './fixture-map.mjs';

export default [
  {
    id: 'E15',
    title: 'dragging a palette item onto the canvas shows a drop line, inserts there and selects the new node',
    async run({ page, editor, fixtureDir, log }) {
      await editor.open('overview', { readyColor: COLORS.summaryCard });
      const file = path.join(fixtureDir, 'src/screens/overview.kt');
      const original = fs.readFileSync(file, 'utf8');

      // Find the Divider in the palette (typing into its search box), and the
      // "Recent sites" title on the canvas: dropping on its lower edge means "after it".
      await editor.clickOn('.pane.left input');
      await page.type(DIVIDER.name);
      const source = await editor.centreOf('.pal-row .t', DIVIDER.name, { exact: true });
      ok(source, `the palette lists ${DIVIDER.name}`);
      const title = await editor.findColor(COLORS.recentSitesTitle);
      ok(title, 'the "Recent sites" title is drawn');

      let marker = null;
      const dragged = await page.dragAndDrop(source.x, source.y, title.cx, title.bottom - 3, {
        during: async () => {
          marker = await page.eval(`(() => { const d = document.querySelector('.drop-line');
            if (!d || getComputedStyle(d).display === 'none') return null;
            const b = d.getBoundingClientRect(); return { cls: d.className, x: b.x, y: b.y, width: b.width, height: b.height }; })()`);
          await page.screenshot('E15-drop-line');
        },
      });
      ok(dragged, 'pressing on the palette row and moving started a drag');
      log(`drop line while over the title: ${JSON.stringify(marker)}; title drawn at ${JSON.stringify(title)}`);
      ok(marker, 'while dragging over the canvas a drop line shows');
      equal(marker.cls, 'drop-line', 'over the lower edge of a leaf the marker is an insertion line (not a container box)');
      near(marker.y + marker.height / 2, title.bottom, 3, 'the insertion line sits on the title\'s bottom edge');
      near(marker.x, title.left, 3, 'the insertion line starts at the title\'s left edge');
      near(marker.width, title.width, 3, 'the insertion line is as wide as the title');

      // The drop inserted a Divider right after the title (and imported it).
      const text = await waitForFile(file, (t) => t !== original, { message: 'the drop was never written to overview.kt' });
      ok(SRC.afterTitle.test(text), `the ${DIVIDER.name} call follows the "Recent sites" title in overview.kt`);
      ok(text.includes(`\nimport ${DIVIDER.importPkg}.${DIVIDER.name}\n`), `overview.kt imports ${DIVIDER.name}`);

      // ... and selected it.
      await page.waitFor(`/${DIVIDER.header}/.test(document.querySelector('.pane.right .card')?.firstElementChild?.textContent ?? '')`,
        { timeout: 5000, message: `the new ${DIVIDER.name} was not selected after the drop` });
      const rows = await editor.outline();
      const i = rows.findIndex((r) => r.selected);
      equal(rows[i]?.type, outlineType(DIVIDER.name), 'the selected outline row is the new Divider');
      ok(SRC.isTitleRow(rows[i - 1]), 'the row above it is the "Recent sites" title');
      await page.screenshot('E15-after-drop');

      await page.click(1, 1);
      await editor.clickUndo();
      await expectBytes(file, original, 'Undo did not give overview.kt back byte for byte');
    },
  },
  {
    id: 'E15c',
    generatedOnly: 'inserting an app component whose parameters are Compose values (a `Color`, a forwarded `modifier`) exists only in the generated fixture (StatusChip): the legacy emitter writes neither',
    title: 'clicking an app component in the palette inserts its call with each required parameter at a placeholder (a Color too), no modifier, and its import; Undo is byte-exact',
    async run({ page, editor, relay, fixtureDir, log }) {
      await editor.open('overview', { readyColor: COLORS.summaryCard });
      const file = path.join(fixtureDir, 'src/screens/overview.kt');
      const original = fs.readFileSync(file, 'utf8');
      await editor.clickOn('.pane.left input');
      await page.type('StatusChip');
      const row = await editor.centreOf('.pal-row .t', 'StatusChip', { exact: true });
      ok(row, 'the palette lists the StatusChip component');
      await page.click(row.x, row.y);
      await new Promise((r) => setTimeout(r, 1500)); log(`DEBUGPILL ${JSON.stringify(await editor.pill())} ${await page.eval(`[...document.querySelectorAll('[title]')].map(e=>e.title).filter(t=>/refus|cannot|not /i.test(t)).join(' || ')`)}`);
      // No selection: the call is added at the end of the root Column, after the instance the fixture has.
      const text = await waitForFile(file, (t) => t !== original, { message: 'the palette click was never written to overview.kt' });
      log(`written: ${text.slice(text.lastIndexOf('    StatusChip('))}`);
      ok(text.endsWith('    )\n    StatusChip(label = "Label", tint = Color(0xFF000000))\n  }\n}\n') || text.includes('\n    StatusChip(label = "Label", tint = Color(0xFF000000))\n'),
        'the call has its label and tint at placeholders, and no modifier');
      equal(text.split('import fieldnotes.components.StatusChip\n').length - 1, 1, 'the import is already there, and is not added twice');
      equal(text.split('StatusChip(').length - 1, 2, 'one new call beside the fixture\'s own');
      await page.waitFor(`/^StatusChip/.test(document.querySelector('.pane.right .card')?.firstElementChild?.textContent ?? '')`,
        { timeout: 5000, message: 'the new StatusChip was not selected' });
      await page.click(1, 1);
      await editor.clickUndo();
      await expectBytes(file, original, 'Undo did not give overview.kt back byte for byte');
    },
  },
  {
    id: 'F3',
    title: 'a drop beside a node, where only the root is under the pointer, lands next to that node (not at the end of the root)',
    async run({ page, editor, fixtureDir, log }) {
      await editor.open('overview', { readyColor: COLORS.summaryCard });
      const file = path.join(fixtureDir, 'src/screens/overview.kt');
      const original = fs.readFileSync(file, 'utf8');
      await editor.clickOn('.pane.left input');
      await page.type(DIVIDER.name);
      const source = await editor.centreOf('.pal-row .t', DIVIDER.name, { exact: true });
      ok(source, `the palette lists ${DIVIDER.name}`);
      const title = await editor.findColor(COLORS.recentSitesTitle);
      const frame = await editor.frameRect();
      ok(title && title.right < frame.x + frame.width - 30, 'the "Recent sites" title is drawn, with room to its right');
      // In the root Column's margin, level with the title's lower half: no node but the root is there.
      const x = frame.x + frame.width - 12;
      const y = title.bottom - 3;
      let marker = null;
      const dragged = await page.dragAndDrop(source.x, source.y, x, y, {
        during: async () => {
          marker = await page.eval(`(() => { const d = document.querySelector('.drop-line');
            if (!d || getComputedStyle(d).display === 'none') return null;
            const b = d.getBoundingClientRect(); return { cls: d.className, x: b.x, y: b.y, width: b.width, height: b.height }; })()`);
          await page.screenshot('F3-drop-line-beside');
        },
      });
      ok(dragged, 'pressing on the palette row and moving started a drag');
      log(`drop line beside the title: ${JSON.stringify(marker)}; title ${JSON.stringify(title)}`);
      ok(marker && marker.cls === 'drop-line', 'an insertion line shows (not the whole root as a box)');
      near(marker.y + marker.height / 2, title.bottom, 3, 'the line sits on the title\'s bottom edge');
      const text = await waitForFile(file, (t) => t !== original, { message: 'the drop was never written to overview.kt' });
      ok(SRC.afterTitleBeside.test(text), `the ${DIVIDER.name} follows the "Recent sites" title, not the end of the screen`);
      await page.click(1, 1);
      await editor.clickUndo();
      await expectBytes(file, original, 'Undo did not give overview.kt back byte for byte');
    },
  },
];
