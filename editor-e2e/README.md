# Editor end-to-end tests (real input)

These tests drive the web editor (`portal-editor`, in its generic `web-spike`
build) in headless Chrome the way a person does: every click, double-click,
drag, wheel turn and key press goes through the Chrome DevTools protocol's
`Input.dispatchMouseEvent`, `Input.dispatchKeyEvent` and `Input.dispatchDragEvent`.
Page script is used only to READ state: the DOM, element geometry, what the
canvas drew. The tests then check three things:

- the editor's DOM: the selected outline row, the properties header, the
  breadcrumb, the save pill, Undo and Redo, panel widths;
- the canvas pixels, from screenshots. A node is found by the colour the
  fixture gives it, which does not depend on the editor's own hit-testing;
- the fixture's `.kt` files on disk: an edit is surgical, and an edit followed
  by Undo leaves every byte as it was.

There are no npm dependencies. The suite needs Node 22+ (or Node 20/21, run
with `--experimental-websocket`), Chrome or Chromium, and JDK 17 for the relay.

## Run it

```sh
editor-e2e/run.sh                      # build the generic editor + relay, run every test
editor-e2e/run.sh --no-build           # use what this checkout already built
editor-e2e/run.sh --grep 'E14|E15'     # only tests whose "id title" matches
editor-e2e/run.sh --editor-dist DIR --relay BIN   # test another build (e.g. a baseline)
editor-e2e/run.sh --generated          # the GENERATED pair (below): build, then run
```

There are two fixture/editor pairs (MS4-53 slice 4; 0.5.0 ships no legacy group, Q17):

| Pair | Fixture | Editor | Built by |
|---|---|---|---|
| legacy (default; CI's first leg) | `fixture/`, written with keliver-material | the generic `web-spike` (`-Pkeliver.genericEditor=true`), which plugs in legacy's canvas | `:web-spike:wasmJsBrowserDistribution` |
| generated (`--generated`; CI's second leg) | `fixture-generated/`, written on the generated groups (`dev.keliver.compose.*`: core, values; `composeGroups` names core, coil, values, icons-core) | `editor/` (`:editor-e2e-generated-editor`), the 0.5 line's shell: `portal-editor`, `portal-preview`, `portal-compose-render` and the groups' guest modules, no legacy module and no legacy argument to `runPortalEditor`; what `keliver-new-editor.sh` writes for 0.5, built from this checkout | `:editor-e2e-generated-editor:wasmJsBrowserDistribution` |

Both use the same relay and the same tests. A test that cannot run on the generated pair yet carries
`legacyOnly: '<reason> (<MS4 item>)'`: `--generated` lists it as skipped (and in `summary.json`'s `skipped`), and
its assertions are never changed to fit the generated fixture.

`run.sh` does the following, in order:

1. Copies the fixture to a temp dir: `fixture/` (legacy, the default) or
   `fixture-generated/` (`--generated`).
2. Starts `portal-relay` on that copy. The relay gets its own `PORTAL_STORE`
   and a free port.
3. Serves the built editor from a free port. `lib/serve.mjs` serves with no
   caching.
4. Runs `run.mjs`.
5. Always stops what it started.

Artifacts go to `build/editor-e2e/` (or `$E2E_OUT`):

- `summary.json`;
- `relay.log`;
- one directory per test, holding:
  - `log.txt`;
  - `console.log` (the page's console and exceptions);
  - the screenshots the test took;
  - on failure, `failure.png` and `dom.json`.

Chrome is found at `$CHROME`, else in the usual macOS and Linux locations,
else on `PATH`.

Each test gets a fresh Chrome on a fresh, empty profile. A reused profile
could run a stale cached loader, because `web-spike.js` has a constant name.

A test must leave the fixture's source as it found it. If a test leaves a
file changed, the runner fails that test and restores the file.

## The fixture (`fixture/`)

A minimal app the relay can serve. There is no Gradle build: the relay ingests
the source. It is built from the structures that broke the editor:

| Structure | Where |
|---|---|
| A root Column holding component instances | `overview`: `SummaryCard`, `ActionCard`, `CardTitle`, `CountBadge` |
| A component whose definition nests components, with definition-local ids that equal screen handles | `SummaryCard` (one `CardTitle` and three `StatTile`s), `ActionCard` (one `CardTitle`). E2 checks that the collision is real. |
| A component with a button inside | `ActionCard` |
| An opaque component (a body outside the grammar) | `CountBadge` |
| A screen taller than the frame | `logbook` (its footer is only reachable by scrolling) |
| A Repeat over rows | `logbook`: `b.entries.forEach { EntryRow(…) }` |
| Conditions (`if`, `if`/`else`) | `logbook` |

Every box the tests look for has a colour unique on its screen; they are
listed in `tests/fixture-map.mjs`. Keep them unique when you change the
fixture. The relay assigns handles in document order, starting at 1 for the
screen's root. A component's definition is numbered separately, so changing
the fixture can move or remove the id collisions. E2 asserts that they exist,
and fails if they do not.

### The generated fixture (`fixture-generated/`)

The same app (the same two screens and six components, the same tree shape, the same colours: `tests/fixture-map.mjs`
is shared, and the sources hold the same ARGB values as hex) on the generated groups. Three differences come from
what the generated grammar reads, each checked by `E2EGeneratedFixtureTest` (`:portal-relay:test`, which ingests the
fixture the way the relay does: 0 RawCode, every component transparent but `CountBadge`):

- a generated component's body does not read a `Color` or a forwarded `modifier: Modifier` parameter (it turns the
  component opaque), so `StatTile` and `CardTitle` take no colour: `SummaryCard` colours each `StatTile` with a
  `Box` around it, and the screen's tinted `CardTitle` sits in a coloured `Box`;
- `Button` is `Button(onClick = onAction, colors = ButtonDefaults.buttonColors(containerColor = …)) { Text("Start") }`;
- handles are numbered in document order, so the wrapper boxes move them: ids a test hard-codes
  (`ActionCard #35`) are not the legacy fixture's.

## The tests

| File | Id | What (AUDIT id) |
|---|---|---|
| `00-smoke` | smoke | Loads; the outline lists the screen; the screen picker; no exceptions or console errors |
| `10-canvas-selection` | E1 | A click at the centre of each component instance selects that instance; the overlay matches its drawn bounds |
| | E2 | Clicks inside components (nested components, a button, a grid) never select outside the instance; an edit then lands on it, surgically; Undo is byte-exact |
| `20-canvas-scroll` | E3 | The wheel scrolls a screen taller than the frame; a click after scrolling selects the right node |
| `30-panels` | E7 | Splitter drag resizes; double-click collapses and restores; widths and collapsed state persist across reload |
| `40-undo-writeback` | E30 | Undo and Redo are disabled at depth 0, count their steps, and step one edit each |
| | E31 | The undo key inside a field is the field's own: focus stays; typing is not written until the edit is committed |
| | E19 | An insert (a new import) and a new argument, each undone, leave the file byte-identical |
| `50-palette-drop` | E15 | A palette item dragged onto the canvas shows a drop line, inserts there, and the new node is selected |
| `60-components` | E14 | Double-click opens a component: the breadcrumb, and its body in the outline. An internal edit goes to `components/<Name>.kt` only. The crumb returns with the instance selected and drawing the edit. Enter re-opens; Escape steps out. |
| | E14n | A nested component extends the breadcrumb; the crumb and Escape step out one level at a time |
| | E14r | *Known bug.* Returning from a component claims the re-selected instance is "not drawn". |
| | E18 | A refused edit (unbinding a required argument inside a component) leaves "Change refused" (not "Saved") and no file changed |
| | E14x | `/doc?component=Nope` is a 404. Opening a component deleted on disk shows a hint and stays on the screen. |
| `70-properties` | E11 | A number field: `abc` and `-5` are refused inline and never written; `18` + Enter is written once (one undo step, one line) |
| | E10 | A colour shows `#AARRGGBB`; opacity 50 writes the same RGB with alpha `0x80`; Undo is byte-exact |
| | E8 | Layout enums and KDoc-listed codes are dropdowns of names; choosing Center writes `align = 1` only. *macOS headless cannot drive a native select's list: there the value is set by script and a `change` dispatched (logged); on Linux ArrowDown does it.* |
| | E12 | `@` opens a picker of declared fields and writes nothing; picking one changes only the argument (no Bindings member added) |

### One test file, two fixtures

A test never forks per fixture. What the pairs call things is in `lib/vocab.mjs` (`T` the widget type names, `L` the
properties-panel labels, `outlineType`, `clickTextRow`, `nodeWithColor`, `expectSelectedWidget`, `SRC` the source
lines that differ); `E2E_FIXTURE_KIND` (from `run.sh`) picks them. The generated outline lists a plain widget by its
simple name only (`Text`, `Box`, no literal beside it), so a text row is found from the relay's document, which the
smoke test shows is the outline in order.

On the generated pair, `legacyOnly` tests are skipped, with their reasons, in the output and `summary.json`:

| Test | Reason | Item |
|---|---|---|
| E11, E10 | assert the legacy panel's rows and messages (`Font size`, `Color argb`, Int writes) | none: their generated counterparts are E11g (a TextUnit `fontSize`: "Enter a number", "A text size can't be negative", writes `fontSize = 18.sp,`) and E10g (a `Color` value: shows `#AARRGGBB`, opacity writes `Color(0x805F6368)`); both carry `generatedOnly` |
| E8 | asserts legacy's Int-coded enums, which the generated groups do not have | none: its generated counterpart is E8g (a Column's `horizontalAlignment` / `verticalArrangement` dropdowns by Compose's names; choosing writes `Alignment.CenterHorizontally` / `Arrangement.Center`) |
| R4c | a generated Box has no colour parameter | none |

E15c (inserting the fixture's `StatusChip` component from the palette: placeholders incl. a `Color`, no modifier, byte-exact
Undo) and E10c (editing that instance's `Color` argument in the inspector, one changed line, byte-exact Undo) are
`generatedOnly` too: `StatusChip` (a forwarded `modifier` and a `Color` parameter) exists only in the generated fixture.

`55-insert-paths` (all `generatedOnly`; each checks the DOM, a frame diff of the canvas and the `.kt` files, and that Undo is byte-exact):
E12n (the `@` picker's "New field…": the form writes nothing until confirmed; then `val headline: String get() = ""` under a TODO and
`text = b.headline,`, one Undo for both), E15d (dragging `StatusChip` from the palette between `SummaryCard` and the Spacer after it),
E15e (`ActionCard`'s required `onAction`: the action picker lists `archive` and `restock` (the generated fixture declares two, so the
CHOSEN action is told from the first offered), Cancel writes nothing, choosing `restock` writes `onAction = { b.restock() }` as the last child) and E15f (dragging `Card(content)` lands inside the box under the pointer; `NavigationBarItem`, a
`RowScope` widget, is not in the palette at the root and is under a Row).

A test with a `generatedOnly` string (E11g, E10g, E8g, E15c, E10c, E12n, E15d, E15e, E15f) runs on the generated pair only; the legacy pair lists it as
skipped. The palette tests (E19, E15, F3) insert Material 3's `HorizontalDivider` where legacy inserts `Divider`
(`vocab.mjs`'s `DIVIDER`); E15's drop on the title's lower edge lands inside the Box after the `CardTitle`, F3's drop
beside it after the Box (`SRC.afterTitle`, `SRC.afterTitleBeside`). H1, E12, E18 and F1 run on both pairs since #513.

The relay keeps its undo stacks per document for its whole life, and the
editor's session is constant. A test that asserts an untouched stack (E30)
therefore uses a screen no earlier test edits. The relay also keeps an opened
component's document, so E14x relies on no earlier test opening `CountBadge`.

## Add a test

Put an `NN-topic.test.mjs` file in `tests/` that default-exports an array:

```js
import { equal, ok } from '../lib/assert.mjs';
import { COLORS } from './fixture-map.mjs';

export default [
  {
    id: 'E99',                      // the AUDIT id, or a short name
    title: 'what the user does and sees',
    // knownBug: 'why it fails today',  // reported as xfail; it fails the run once it passes (XPASS)
    async run({ page, editor, relay, fixtureDir, artifacts, log }) {
      await editor.open('overview', { readyColor: COLORS.summaryCard });
      const box = await editor.findColor(COLORS.actionCard);   // where the canvas drew it
      await page.click(box.cx, box.cy);                        // real input
      equal(await editor.propsHeader(), 'ActionCard #35 · component', 'clicking the card selects it');
    },
  },
];
```

Files run in name order, and the tests in each file run in array order.

What a test's `run()` gets:

- `page` (`lib/browser.mjs`): real input and screenshots:
  - `click`, `dblclick`, `drag`, `dragAndDrop` (HTML5 drag and drop), `wheel`;
  - `press`, `type`, `undoKey`, `caretToEnd`;
  - `screenshot(name)`, `capture(clip)`.
  - It also has the read-only `eval` and `waitFor`.
- `editor` (`lib/editor.mjs`): reads the editor's state and wraps common gestures:
  - state: `outline`, `propsHeader`, `selectedHandle`, `selectionOverlay`,
    `paneWidths`, `undoRedo`, `pill`, `crumbs`, `canvasHint`, `propField`;
  - canvas: `findColor(argb)`, which says where the canvas drew a colour;
  - real-input wrappers: `clickOutlineRow`, `clickOutlineRowOf`, `clickOn`,
    `appendToField`, `clearSelection`, `clickUndo`, `clickRedo`.
- `relay`: the relay's view, for expectations: `doc(screen)` and
  `components()`. Use `setActive` only on this scratch relay.
- A typed edit is written when committed (Enter or leaving the field), not per keystroke:
  `appendToField(label, text, { commit: true })` presses Enter after typing.
- `fixtureDir`: the fixture copy the relay writes to. `lib/fixture.mjs` has
  `snapshot`, `changedSources`, `waitForFile` and `expectBytes`.
- `artifacts` and `log(msg)`: evidence that is kept with the test's results.

A few rules for new tests:

- Drive the editor only through `page`'s input methods. Never call
  `element.click()` or set values from script.
- Find canvas content by its fixture colour, not through the editor's own
  geometry, unless that geometry is what the test checks.
- Leave the fixture as you found it: undo your edits, then assert
  `expectBytes`.

## CI

The `editor-e2e` job in `.github/workflows/ci.yml` runs on `ubuntu-latest`
(Chrome, on SwiftShader WebGL). It runs:

- on pushes to main;
- on manual runs;
- on pull requests that touch any of these: the editor, `portal-render`,
  `portal-core`, `portal-document`, `portal-ingest`, `portal-relay`,
  `keliver-material-composeui`, `web-spike`, or `editor-e2e`.

On failure it uploads `build/editor-e2e/` (screenshots and logs) as an
artifact. After the legacy run it builds the generated-only editor and runs
`run.sh --generated --no-build` (artifacts in `build/editor-e2e-generated/`);
a red generated leg fails the job. Locally (slice 4b) the generated run is 33
passed, 4 legacy-only skipped, 200 s; the legacy run is 34 of 34 (3 generated-only skipped), 206 s.
