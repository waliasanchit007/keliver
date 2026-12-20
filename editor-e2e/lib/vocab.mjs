// What each fixture pair calls things, so ONE test file serves both (MS4-53 slice 4). The legacy pair
// (fixture/, the generic web-spike editor) names keliver-material's widgets and props; the generated pair
// (fixture-generated/, the generated-only editor) names Compose's. run.sh passes E2E_FIXTURE_KIND.
//
// Everything that differs is here and says which fixture it is about; a test never branches on the kind itself,
// except through these names. An assertion is never changed to suit a fixture: where the generated editor
// does not have the feature, the test carries `legacyOnly` (run.mjs) instead.

export const GENERATED = (process.env.E2E_FIXTURE_KIND || 'legacy') === 'generated';

/** The outline's type label (and the properties header's type) for a node the tests name. */
export const T = GENERATED
  ? { text: 'Text', box: 'Box', column: 'Column', row: 'Row' }
  : { text: 'StyledText', box: 'StyledBox', column: 'Column', row: 'Row' };

/**
 * Properties-panel labels. The generated inspector labels a widget's parameter by its Kotlin name (the Column's
 * panel reads `verticalArrangement`, `horizontalAlignment`); the legacy one humanises a schema prop name.
 * (A component's props are labelled from its signature in both: `Label`.)
 */
export const L = GENERATED
  ? { text: 'text', maxLines: 'maxLines', fontSize: 'fontSize', color: 'color' }
  : { text: 'Text', maxLines: 'Max lines', fontSize: 'Font size', color: 'Color argb' };

/**
 * The divider the palette tests insert. Legacy's is keliver-material's `Divider`; the generated palette offers Material 3's
 * `HorizontalDivider` (and `VerticalDivider`, so the search is the whole name and the row is matched exactly). It has no
 * required event, so a click or a drop inserts it without the action picker (#491). `header` is a regex source for the
 * properties panel's first line once it is selected; `importPkg` is the package its import line names.
 */
export const DIVIDER = GENERATED
  ? { name: 'HorizontalDivider', header: '^HorizontalDivider', importPkg: 'dev.keliver.compose.material3' }
  : { name: 'Divider', header: '^Divider #', importPkg: 'dev.keliver.material.compose' };

/** The outline row type a relay document node type is shown as: the generated outline drops the package and tag. */
export const outlineType = (type) => (GENERATED ? type.replace(/#\d+$/, '').split('.').pop() : type);

const walk = (n, out = []) => { out.push(n); (n.children ?? []).forEach((c) => walk(c, out)); return out; };

/** The outline's rows for a relay document or component body, in order. */
export const outlineTypes = (tree) => walk(tree).map((n) => outlineType(n.type));

/**
 * The properties header a selected plain widget shows. The legacy panel says `StyledBox #12`; the generated one
 * says `Box` (the `#n` on its next line is the widget's overload tag, not the handle); `Editor.selectedHandle` takes
 * the handle from the selected outline row's place in the relay's document.
 */
export const widgetHeader = (type, handle) => (GENERATED ? type : `${type} #${handle}`);

/**
 * Asserts that the plain widget [handle] of type [type] is selected: the header, and (generated) the handle too,
 * because its header carries none.
 */
export async function expectSelectedWidget(editor, equalFn, type, handle, message) {
  equalFn(await editor.propsHeader(), widgetHeader(type, handle), message);
  if (GENERATED) equalFn(await editor.selectedHandle(), handle, `${message} (handle)`);
}

const hexOf = (argb) => (argb >>> 0).toString(16).toLowerCase().padStart(8, '0');

/**
 * Whether [n] carries [argb] as its colour: the legacy `colorArgb` prop, or (generated) a modifier (`background`)
 * whose value holds it, as hex or as the Int. The value's wire form is not asserted here, only that the colour is in it.
 */
export function hasColor(n, argb) {
  if (!GENERATED) return n.props?.colorArgb === argb;
  const hex = hexOf(argb);
  return Object.values(n.modifiers ?? {}).some((v) => {
    const s = JSON.stringify(v).toLowerCase();
    return s.includes(hex) || s.includes(String(argb)) || s.includes(String(argb >>> 0));
  });
}

/** The first node of [doc] (depth first) with the colour [argb]. */
export const nodeWithColor = (doc, argb) => walk(doc).find((n) => hasColor(n, argb));

/** The index in the outline (= document order) of the first node whose `text` prop includes [text]; -1 if none. */
export const indexOfText = (doc, text) => walk(doc).findIndex((n) => n.type !== 'RawCode' && n.props?.text != null && String(n.props.text).includes(text));

/**
 * Real-clicks the outline row of the text widget showing [text] on [screen]. The legacy outline lists a text's
 * literal beside its type; the generated outline lists the type only, so the row is found from the relay's
 * document (the smoke test asserts that the outline is the document in order).
 */
export async function clickTextRow(editor, relay, screen, text) {
  if (!GENERATED) return editor.clickOutlineRowOf(T.text, text);
  const i = indexOfText(await relay.doc(screen), text);
  if (i < 0) throw new Error(`no ${T.text} showing ${text} in ${screen}`);
  return editor.clickOutlineRow(i);
}

/**
 * Source text that differs between the pairs. `visitsLabelLine` is SummaryCard's StatTile argument line (the
 * generated fixture nests the tile one `Box` deeper); `archiveCall` is logbook's Archive text as the fixture
 * writes it, and `archiveAuthored` the same call in an author's own order and layout (F4).
 */
export const SRC = GENERATED
  ? {
    visitsLabelLine: (suffix) => `            label = "Visits${suffix}",`,
    textCallOpen: 'Text(',
    // Where an insert next to the "Recent sites" title lands: the title is a CardTitle inside a Box here, so a drop on its
    // lower edge lands after it, inside the Box (E15); a drop beside it, in the root's margin, lands after the Box (F3).
    afterTitle: /text = "Recent sites",\n {6}\)\n {6}HorizontalDivider\(\)\n/,
    afterTitleBeside: /text = "Recent sites",\n {6}\)\n {4}\}\n {4}HorizontalDivider\(\)\n/,
    // Whether an outline row is the "Recent sites" title: the generated outline lists the type only.
    isTitleRow: (r) => r?.type === 'CardTitle',
    // The fontSize / colour literals the generated inspector writes (TextUnit and Color values).
    fontSizeLine: (n) => `      fontSize = ${n}.sp,`,
    colorLine: (hex8) => `      color = Color(0x${hex8}),`,
    archiveCall: 'Text(\n        text = "Archive",\n        fontSize = 14.sp,\n        color = Color(0xFF1B1B1F),\n      )',
    archiveAuthored: 'Text(fontSize = 14.sp, text = "Archive", color = Color(0xFF1B1B1F))',
  }
  : {
    visitsLabelLine: (suffix) => `          label = "Visits${suffix}",`,
    textCallOpen: 'StyledText(',
    afterTitle: /tintArgb = -5051406,\n {4}\)\n {4}Divider\(\)\n/,
    afterTitleBeside: /tintArgb = -5051406,\n {4}\)\n {4}Divider\(\)\n/,
    isTitleRow: (r) => /Recent sites/.test(r?.text ?? ''),
    fontSizeLine: (n) => `      fontSize = ${n},`,
    archiveCall: 'StyledText(\n        text = "Archive",\n        fontSize = 14,\n        colorArgb = -15000801,\n      )',
    archiveAuthored: 'StyledText(fontSize = 14, text = "Archive", colorArgb = -15000801)',
  };
