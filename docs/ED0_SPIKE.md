# ED0 spike: the editor on the generated catalog (Gate B, part f)

Status: **MS4-29 enables generated Compose ingest by default for screens importing generated
product groups.** Legacy screens keep the existing grammar. The relay serves the root-declared
generated catalog at `GET /compose-catalog`; imperative `for` loops remain `RawCode` under D6's
amendment. This document retains the spike's canvas evidence: the **separate canvas library** draws
the generated catalog exactly as the device does for the sample's widgets, but is **not wired into
`portal-editor`**, so the criterion "the editor renders the generated catalog" is only partly met
(§4).

## 1. What was built

| Piece | Where | What it does |
|---|---|---|
| Editor metadata, extended | `keliver-compose-generator` (`Emit.entryJson`), each product group's `<group>.editor.json` | Every parameter in Compose's order (the `modifier` too, so positional arguments map), each value parameter's guest type and nullability, a slot's scope and whether it is optional, the guest's fully qualified name, and widget receiver/scoped modifier scopes |
| The canvas interpreter, generated | `portal-compose-render/src/commonMain/…/GeneratedEditorRender_<Group>.kt`, one per group, plus a generated dispatcher `Generated.kt` over them (from `generateComposeApi`, `--out-editor-render`; covered by `checkComposeApi`) | One branch per widget overload and per modifier, each calling the **generated guest stub** with the node's arguments, or the stub's own default expression where the node sets none |
| The canvas | `portal-compose-render` (`ComposeCanvas`, jvm + wasmJs) | Draws a document node by node through those stubs; Repeat and Condition are evaluated against preview values; anything it cannot draw is reported, never guessed |
| Compose-shaped ingest | `portal-ingest`: `ComposeCatalog`, `ComposeSyntax`, `ComposeValues`, and a guarded branch in `Recognizer` | Default for generated product-group imports; resolution by import, overload choice, ordered modifier lists, Compose values, optional and multiple slots, `forEach` as Repeat; imperative `for` is `RawCode` |
| Byte-stable write-back | `portal-ingest`: `ComposeWriteBack`, a guarded branch in `WriteBack` | Text splices of the smallest piece that changed |
| Routing | `ComposeIngest` | A file importing a generated guest declaration uses the generated catalog; screens without generated-group imports continue through the legacy recognizer and write-back paths. Tests may supply fixture catalogs with `ComposeIngest.with(catalog) { … }` |

The generated catalog and `keliver-compose-values` are on `portal-ingest`'s runtime classpath, so
the relay and tools bundle can perform the default ingest without app-provided metadata.
`ShippedClasspathTest` checks the shipped classpath contains the values module and exercises both
generated-import and legacy routing there.

To let the canvas run in the browser, the Gate A prototype modules (`keliver-compose-values`,
`-gatea-compose`, `-gatea-modifiers`, `-gatea-widget`, `-gatea-protocol-guest`,
`-gatea-protocol-host`, `-gatea-composeui`) gained the `wasmJs` browser target. They stay
unpublished prototypes.

## 2. The document shape (no document-model change)

A Compose node stays a `DocNode.Widget`; ED0 only fills it differently:

- **type** `<guest fq>#<lock tag>`, for example `dev.keliver.compose.material3.Text#10`. The tag
  names the overload (`Box#1` takes content, `Box#2` does not).
- **props**: the arguments the call passes, by parameter name. A Compose value is a `"c"` literal
  holding its wire JSON (the same JSON the protocol carries): `16.dp` is `"16"`,
  `MaterialTheme.colorScheme.primary` is `{"ref":"colorScheme.primary"}`,
  `RoundedCornerShape(12.dp)` is `{"rr":[12,12,12,12]}`. Strings, Ints, Booleans, Floats,
  bindings, templates and actions use today's `PropValue`s.
- **modifiers**: an ordered list flattened into today's map. Element *i* is the key
  `"<i>:<name>#<tag>"` and each argument it passes is `"<i>:<name>#<tag>.<param>"`, so
  `Modifier.padding(8.dp).background(…).padding(4.dp)` keeps both paddings and their order.
- **children**: a widget with exactly one required slot keeps the slot's statements as its
  children (today's D9 shape). Any other slot layout (optional slots, several named slots) has one
  `slot:<name>` child per slot the call passes, in source order; an absent optional slot has none.

## 3. Results

### Ingest: 0 RawCode

| Screen | Nodes | RawCode |
|---|---|---|
| Gate A's sample (`keliver-compose-gatea-composeui/…/samples/guest/SampleCard.kt`), read as a component | 14 (Column, Row, Box, Icon, Spacer, Column, Text, Text, Icon, FlowRow, Repeat, Box, Text, Spacer) | **0** |
| A Style B screen in Compose's shape (`ComposeFixtures.INBOX_SCREEN`: a bindings parameter, theme typography and colours, `Arrangement.spacedBy`, a comment inside the body) | 5 | **0** |

`ComposeIngestTest` (9 tests) covers each item the task names:

- **resolution by import**: a legacy `Text` (`dev.keliver.material.compose.Text`) and the
  generated one in two files of one project, and side by side in one file (with an alias,
  `import …material3.Text as M3Text`). A `dev.keliver.compose.*` name the catalog does not
  generate (`Checkbox`) is RawCode with that reason. It is never read as a legacy widget of the same
  simple name;
- **resolution that is not certain is RawCode**, in a file that imports any guest name: two star
  imports that both give a generated `Text`; a name two guest star imports might give but the
  catalog does not generate (`Checkbox` under `material3.*` and `foundation.layout.*`); an explicit
  import of Compose's own API (`androidx.compose.material3.Card`); a callee shadowed by a
  top-level declaration of the same file (a `Text` function, a `Modifier.padding` extension). A
  file that imports no guest name keeps today's reading even with the flag on;
- **ordered modifier lists with repeats**: `padding, background, padding, clip, background` keeps
  five elements in order;
- **overloads**, chosen as Kotlin chooses them: `padding(16.dp)` / `(horizontal = …)` /
  `(top = …)` / `(PaddingValues(…))`, `size(a)` / `size(a, b)`, `Box` with and without content.
  Of several overloads that fit, the one that uses no default value wins (Kotlin's tie-break is
  yes/no, not a count); any other tie is ambiguous, so `padding()` (#2 and #3, both on defaults
  only) is RawCode, as the compiler refuses it;
- **scoped modifiers** resolve against the parent's content scope: `weight` under `Row` is
  RowScope's and under `Column` is ColumnScope's; `align` is BoxScope's; `weight` under `Box` is
  RawCode with the reason;
- **Compose values** (`ComposeValuesTest`, 4 tests): `dp`, `sp`/`em`, `Color(0xFF…)`,
  `Color.White`, `MaterialTheme.colorScheme.x`, `MaterialTheme.typography.y`,
  `LocalTextStyle.current.copy(…)`, `TextStyle(…)`, `RoundedCornerShape`/`CutCornerShape`/
  `CircleShape`/`RectangleShape`, `FontWeight`, `TextAlign`, `TextOverflow`, `Alignment.*`,
  `Arrangement.*` and `spacedBy`, `PaddingValues(…)`, `Icons.Filled.*`. Every kind's canonical
  spelling reads back as the same value. Values are recognised **by their text, not by import**:
  `Icons.Filled.X` or `MaterialTheme.colorScheme.x` reads as the table's value even where an
  app's own object of that name is meant;
- **optional and multiple slots**: `ListItem` (one required and four optional slots; the group
  does not generate it, so the test describes it in the generator's metadata format) and the
  group's own `TopAppBar` (a required `title` and a RowScope `actions` slot). Its last parameter
  is `scrollBehavior`, so a trailing block does not bind to `actions`: RawCode, as Kotlin refuses it;
- **outside the grammar is RawCode with its reason**: `Color(red = …)`, `Modifier.semantics {}`,
  a parameter that cannot cross to the host (`FlowRow(overflow = …)`), and a modifier held in a
  variable.

The import-routing tests verify generated screens use Compose nodes by default while legacy screens
remain on the existing path.

### Write-back: byte for byte

`ComposeWriteBackTest` (20 tests: **16 round trips with an undo** in 14 tests, 3 refusals, 2
one-way edits and 1 no-op). A round trip applies document ops, writes back through
`WriteBack.attempt` (whose safety net re-reads the result as the document), then writes back the
inverse ops. **The middle text must equal the original with only the edited token changed, and
the final text must equal the original byte for byte.** The one-way edits (a middle element
removed; two adjacent arguments removed, whose undo would add them back named and last) check the
middle text only.

| Edit | Only this changes |
|---|---|
| A property: `fontSize` | `16.sp` → `18.sp` |
| A modifier value: Row padding `horizontal` | `16.dp` → `20.dp` |
| A modifier on a positional argument (`Column(Modifier…padding(16.dp), …)`) | `16.dp` → `24.dp`, still positional |
| A literal replaced by a theme reference | `Color(0xFF1F1F1F)` → `MaterialTheme.colorScheme.primary`; the `Color` import goes when unused and comes back on undo |
| A new argument | `, maxLines = 2` named and last; the undo removes exactly it |
| A new argument on a multi-line call | its own line, same indent, trailing comma kept |
| A modifier element removed | its `.padding(…)` piece and the line break before it |
| A middle element removed (one way) | that element only, and its now unused imports |
| Two adjacent arguments removed from one line (one way) | both with their separators, as one piece |
| An edit inside a named slot (`ListItem`'s `supportingContent`) | the one `Text` literal |
| Gate A's sample (3 round trips): `maxLines`, the card's vertical padding, a chip's background inside the `for` loop (a theme colour) | the one token each |
| The second of two repeated `padding` elements | its `4.dp`; the first `padding` keeps its bytes |
| An event passed as a trailing lambda (`clickable { b.archive() }`) | the lambda, in place |
| The last argument of a multi-line call with no trailing comma | that line and the comma before it; the undo puts both back |
| A modifier argument added to a call with none | `, modifier = Modifier.padding(8.dp)`; the undo removes the whole argument |
| An element inserted at the head of a chain (index 0) | `.padding(8.dp)` right after `Modifier` |
| A no-op merge (both screens) | nothing |
| A reorder of modifier elements | refused, with the reason (`NotSurgical`) |
| Removing an argument beside a comment (`Text("Draft", /* … */ color = …)`) | refused: the comment would go with it |
| Removing both arguments of `.padding(horizontal = …, vertical = …)` | refused: `.padding()` is ambiguous between #2 and #3, so the file would not compile |

### The canvas: the generated catalog, drawn

- `CanvasWireTest` (common: **runs on wasmJs and on the JVM**, 2 tests): the sample document
  (as ingested, 0 RawCode, checked in as a golden that `SampleCardDocumentTest` regenerates and
  compares) drawn by `ComposeCanvas` sends **exactly the protocol changes** (the JSON string)
  that the compiled `SampleCard` sends. After a binding changes (fewer tags), the canvas sends the
  same changes as the compiled screen with the same input.
- `CanvasPixelTest` (JVM, Skia, 1 test): the canvas's changes go through JSON into the
  **generated host renderers** (`keliver-compose-gatea-composeui`, which call the real Compose
  functions). The result is compared with the same screen written in native Compose: **0
  differing pixels** at 360 dp wide (images: `portal-compose-render/build/ed0/`). A tap on the
  canvas runs the document's action (`onOpen`).

## 4. What does not work yet (the spike's limits)

**Moved in MS4-30 slice 1:** the canvas's interpreter is generated for the product groups (core, coil,
material3-pickers, material3-overlays), not gatea; `portal-compose-render` depends on no prototype and no
legacy module and is published (public API: `ComposeCanvas`, `CanvasEnv`). Its tests run on the root
protocol and core's samples, and `CanvasCorpusTest` checks protocol equality for every corpus sample the
canvas can draw (totals pinned per cause in the test). The limits below still stand unless marked.

- **Wired into `portal-editor`'s shell (MS4-30 slice 2); the inspector too (slice 3, below).** The seam is
  `portal-editor`'s `EditorCanvasSeam.kt`, all internal (the editor's published API is unchanged):
  - *One kind per screen* (owner decision 7). The shell reads the kind from the document the relay
    serves: a widget node typed `<guest fq>#<tag>` is generated, any other widget is legacy; logic nodes
    (Repeat, Condition, Else, `slot:`, `lazy:`) and app-component instances are neither. All generated:
    the generated canvas. None: the legacy canvas (`RenderNode`), as before. Both: nothing is drawn and
    the canvas says why. The relay's screen payload needs no new field: its ingest route (decided by the
    file's imports) is already what the node types say. The shell keys its canvas on the kind, so a change
    of kind recreates the guest composition and its host (the two speak different protocols).
  - *The generated canvas*: `ComposeCanvas` in a browser guest composition on the product root's
    protocol (`KeliverComposeProtocolWidgetSystemFactory`, `KeliverComposeHostProtocol`), hosted under a
    `ScopedChildren` root by `keliverComposeWidgetSystem` with every product group (decision 6;
    icons-extended draws its placeholder). It keeps `portalDoc` (the document root, set where the legacy
    projection `portalTree` is set).
  - *Bindings and actions*: preview values are the editor's (`PreviewBindings.mocks`, which Live fills
    from the real presenter): a Repeat's source is its rows (the mock is the row count, 3 by default), each
    row a map whose field `x` is the row's part of `<list>.<item>.x` (or `<item>.x`) split on `|`, as the
    legacy canvas's rows; an unset field shows `{field}`. The canvas reads a bound text as the number or
    Boolean a parameter asks for, and passes an item's field (`open(note.id)`) to an action as the row's
    value. Actions go to the editor's sink: the console in mock mode, the real presenter in Live.
  - *Problems*: what the canvas reports is listed under "Not drawn on the canvas" in the Preview fidelity
    panel, per document.
  - *Selection* (decision 4): in the editor only, the canvas adds the guest's own `Modifier.testTag`
    (`keliver-editor:<handle>`, sent as `ExtraSemantics`) to each drawn widget (`CanvasEnv.tagNodes`;
    off, the canvas sends exactly the compiled screen's changes, which the corpus harness checks). The
    host hook is public, behind an opt-in: `keliver-compose-core-composeui`'s `LocalWidgetDecorator`
    (`@KeliverWidgetDecoratorApi`), which `ScopedChildren` asks for each widget it draws; its answer goes
    in front of the widget's own modifiers. The editor's decorator reads the tag and reports the widget's
    outer bounds to the same `SelectionRegistry` the legacy canvas fills, so click-to-select, hover and the
    outline's reveal work on both canvases. A Repeat's rows carry their template's handle, as on the
    legacy canvas.
  - *App components* (decision 8's follow-up): an app component's instance (a node whose type is a component's name)
    is drawn by expanding the component's body, as the legacy canvas expands a legacy component
    (`expandForPreview`). `GET /components` ships, for a transparent component of Compose-shaped code, its recognized
    body as `docBody` (a `DocNode` tree whose parameters are `Bind`s; `ComponentSpec.body` is only the legacy
    projection and loses Compose values). *Published shape* (settled before the 0.5.0 freeze; neither type was
    released): `CanvasEnv(host: CanvasHost)` holds one interface, `CanvasHost`, with default members `tagNodes`,
    `bind`, `action`, `problem` and `component(name): CanvasComponent?`, so a later canvas need is a compatible
    default member and the constructor never grows (`tagNodes` is an interface property, not a constructor
    parameter, for the same reason); `CanvasComponent` is an interface (`name`, `body`, and defaulted `params`,
    `events`, `defaults`, `slots`, `reason`; a default is a String, a Number, a Boolean or a Compose value's wire JSON).
    The editor hands the canvas each component as a `CanvasComponent`; the canvas binds the instance's arguments to
    the parameters (a literal, a binding or template in the caller's context; a parameter left out takes the
    signature's default), runs the body's events through the instance's own actions, fills each content slot with
    the instance's content for it (its `slot:<name>` child, or for a one-slot component its children; drawn in the
    caller's context, with their own handles), and expands nested components (a cycle, direct or through another
    component, is a placeholder). *The instance's modifiers*: a body that forwards its `modifier` parameter to one widget
    (below) gets the instance's Compose modifiers ON that widget, before the body's own chain (`modifier.padding(8.dp)`),
    as the device's call does; any other body draws them on a Box around the expansion (or first on the placeholder's box),
    which is what the device's layout gives a caller's modifiers. Either way they read the caller's items and scopes, so a
    Row's `weight` or a Column's `align` reaches an instance in it. *Opened component (K2)*: an opened component is drawn inside an inset stage (a Box, 16 dp at the sides and 24 dp above and below, no document node), as on the legacy canvas, so its root's selection tag fits above it; a screen is unchanged. A modifier that is not a Compose element (the recognizer gives an instance the legacy grammar's
    `Padding.allDp`-style keys) is reported in the problems panel, not drawn. *Selection*: every
    widget of the expansion carries the OUTERMOST instance's handle (`ComponentFrame.handle`), so a click anywhere in
    it selects the instance and a double-click opens the component, as on the legacy canvas; slotted content keeps its
    own handles (it belongs to the caller). *Placeholder*: a component with no body (opaque body, a cycle, a relay
    older than `docBody`) is a tinted box with `▢ <Name>: <reason>` at the instance's place and tagged with it, and
    the problems panel says `<Name> is an app component drawn as a placeholder: <reason>`. *Opacity* (lifted in part, MS4-30's follow-up): a body that
    forwards `modifier: Modifier` (declared `modifier: Modifier = Modifier`) to ONE widget, as `Card(modifier = modifier)`
    or `Card(modifier = modifier.padding(8.dp))`, and a body that reads a `Color`, `Dp`, `TextUnit` or `Shape` parameter, are
    recognized. *The forwarded modifier*: the widget that receives it carries `portal.forwardsModifier`
    (`COMPONENT_FORWARDS_MODIFIER_PROP`, which the legacy root forwarding already set) and the body's own chain after
    `modifier`; the widget need not be the root (an `if` or a `Row` may hold it). A body that forwards it to two widgets is
    opaque (`the modifier parameter is forwarded to two widgets …`; a legacy root forwarder and a Compose one count as
    two too); `Modifier.padding(4.dp).then(modifier)` stays opaque with the chain's own reason (`.then(…) is not a
    generated modifier`), and one that uses the parameter in another expression (`if (c) modifier else Modifier`) with
    `… uses the modifier parameter other than as the start of a chain`. Passed to an app component positionally
    (`Foo(modifier)`) the call is RawCode (grammar arguments are named); a local (`val m = modifier`) gives the generic
    `… is not a Modifier.… chain`; a generated widget's positional `Column(modifier)` binds the parameter and reads as
    forwarding, like `Column(modifier = modifier)`. *Compose-typed parameters*: such a parameter is a binding in the body, typed (a
    `Color` parameter feeds only a Color argument; the reason names both types), and its signature default is kept as the
    value's wire JSON when the value table reads it (`color: Color = Color(0xFF112233)`). An INSTANCE's argument of that
    type is a Compose literal (a `"c"` value: `Color(0xFF…)`, `12.dp`, `14.sp`, a shape, or a theme reference when the
    value table reads it) or a binding of the caller's own parameter of the same type; one that is neither is RawCode
    naming the argument. An instance's `modifier` on Compose-shaped code is now read as a Compose chain (it was RawCode;
    the legacy grammar's chain stays the fallback). *Write-back*: an instance that holds a Compose value or a Compose
    modifier chain is written through `ComposeWriteBack` with a catalog entry made from the component's signature
    (`AppComponentEntry`), so an edit to one argument or one modifier value changes only its token and its inverse gives
    the file back byte for byte; `ComposeWriteBack` reads a chain that starts at `modifier` and keeps the forwarded
    parameter when the last own element goes. *Canvas*: `CanvasArgs.value` decodes a bound Compose value (a component
    parameter holds the wire JSON). *Inspector*: the generated controls (color, Dp, TextUnit, shape) edit an instance's
    argument (`appComponentComposeRows`, a "Compose arguments" section under the component's own rows). **Stays opaque**:
    a modifier forwarded to two widgets or used otherwise (above); a Compose-typed parameter whose type is not one of the
    four (`Brush`, `PaddingValues`, `TextStyle`, a lambda or state type: a placeholder, as before); a Compose-typed
    argument the value table cannot read (RawCode with its reason). The corpus moved one row:
    `ItemDetail.kt` `StatCard` (`Card(modifier = modifier, …)`) is read.
  - *Inserting an app component* (MS4-30 remainder): a palette click or drop of an app component on a generated SCREEN
    is built from the component's signature (`ComposeNodes.newComponentNode`), not the legacy sample node: each required
    parameter at a placeholder of its kind (`String` `Label`-style text, `Int` 0, `Boolean` false, `Double` 0.0, `Color`
    `Color(0xFF000000)`, `Dp` `0.dp`, `TextUnit` `14.sp`, `Shape` `RectangleShape`), no optional parameter and no `modifier`,
    the required content slot empty, and a required event ONLY through the action picker (the choice among the screen's
    argument-free actions; with no action, or a cancel, nothing is inserted and the toast names the event; never wired
    silently). A required parameter of a type with no placeholder (a list, a custom class) refuses by name. The writer
    (`WriteBack`'s insert routes an instance holding a Compose value or modifier through `ComposeEmitter` with
    `AppComponentEntry`'s entry, all arguments named) adds the call and, for a component in another package, its import;
    the undo is byte-exact (`ComponentInsertTest`), and the written file compiles together with the component's file
    (`InsertCompile` on both files, the harness `InsertWriteBackTest` uses). Inside an opened component, and on a legacy
    screen, a component keeps the legacy sample node. With nothing selected, a palette click on a generated screen now adds
    at the end of the root Column (it went into the root's first widget, which the writer refused).
  - *Not yet*: the typed-value preview before a commit (E9; the generated canvas redraws on the relay's document), the
    app's guest screen wrapper (K5; it is the legacy guest's), and widgets inside a retained navigation entry
    (`ExtraRetained` draws its own children, undecorated).
- **The inspector and outline on the generated metadata (MS4-30 slice 3).** `portal-editor`'s
  `EditorComposeInspector.kt` and `EditorComposeValues.kt`, internal (the published API is unchanged). The shell
  loads `GET /compose-catalog` once with the workspace and reads it with `ComposeWidgetCatalog.parseCatalog`
  (MS4-53 slice 2's reader; no second reader). A node is inspected on the metadata when the document has it as
  a generated widget (`<fq>#<tag>`), a `slot:<name>` node, a `lazy:` block or the made-up root; every other node
  keeps the legacy inspector.
  - *What it shows*: the widget's simple name, group and tag, its KDoc and opt-ins; one row per value parameter
    with the parameter's KDoc, type and default (source text) as the row's tooltip, "default: …" when not passed,
    and ↺ (remove the argument) when it is passed and has a default or is nullable; its slots (passed or not);
    its events (read-only: wired in code); its unsupported parameters by name; its modifier chain, one element
    per `<i>:<name>#<tag>` with that modifier's own parameters and a ✕ that removes the element (later
    elements re-numbered, one batch).
  - *Binding and in-place text (MS4-30, the 0.4 editor's controls on the generated document)*: a String, Int,
    Boolean or Float row has `@` (a picker of the screen's — or the opened component's — declared fields of that
    type; picking one is one `SetProp` of a `Bind`, written `text = b.field`, and the Bindings interface is not
    touched). On the SCREEN's inspector (not an opened component, whose parameters are its callers') the picker
    also offers "New field…" for the kinds the inspector binds (String, Int, Boolean, Float, Long, Double): the
    name and the parameter's kind are confirmed in the picker's form, and one batch of `ContractEdit` (the field
    joins the document's contract) plus the `SetProp` is sent, so ONE undo gives both back. The relay's contract
    write path declares it: `ScreenWriter.generatedFields` reads the fields the generated document binds and
    `ContractWriteBack.ensure` adds each as a defaulted `TODO(portal)`-marked member of the screen's Bindings
    interface (kept while the document reads it, removed, being marked, when the bind is gone), as the legacy
    exporter's fields are (`DeclareFieldWriteBackTest`); a name the contract has with another type is refused
    inline. A String row also
    has `{}` (a template: the text so far, then a picked field). A bound row shows `@ field`, `⇄` (another
    field) and `unbind` (one `RemoveProp`: back to the default). A required argument cannot be unbound to
    nothing: the document accepts the op and `ComposeWriteBack` refuses the write by name ("`text` is a required
    argument of `Text`"), so the pill says "Change refused" and the file is unchanged. Enter (or F2, a double
    click) on a selected generated widget whose one required String argument is a literal (`Text`'s `text`;
    of several the one called `text`) opens the in-place box over it: Enter writes one `SetProp`, Escape or an
    unchanged text writes nothing; a bound or templated text opens nothing. The palette's search placeholder
    counts the rows the palette lists (it counted the legacy catalog: "Search 0 widgets…").
  - *A control per kind*, committing a `c` literal written with the guest's own codecs (so the JSON is
    exactly what ingest reads back; a bias written as `1` instead of `1.0` would be refused by the safety net):
    colour (ARGB picker, or the theme's `colorScheme` roles as references), dp, text unit (sp/em), shape
    (rectangle, circle, the theme's shapes, equal rounded or cut corners), alignment, horizontal and vertical
    alignment, arrangement (named, or `spacedBy` with its dp), icon (`Theme.Name`), padding (four sides; write-back
    spells one size, `horizontal`/`vertical` or all four), float range `a..b`, the enum kinds (text align,
    overflow, decoration, font weight (named weights only), style and family, content scale, filter quality),
    and strings, ints and floats as before. A value the controls cannot show (a binding, a `*Defaults` call, a
    state, a text style, a percent shape) is shown as its code and edited in code. Every kind is written and
    undone byte for byte in `portal-ingest`'s `InspectorWriteBackTest`; the editor's encoders are checked
    against the same bytes on wasm (`EditorComposeInspectorTest`).
  - *The outline*: generated nodes by their simple name (the full type in the tooltip), lazy blocks as
    `item` / `items` with their list and names (`b.messages { m -> }`), the made-up root as "Screen body".
    Generated widgets take drops when their metadata has one content slot or lazy content; slot nodes and lazy
    blocks take drops.
  - *Lazy blocks*: an `item { }` / `items(…) { }` block of a lazy list or grid shows its list, key, content
    type and names as code (write-back refuses changing them), moves up or down among its list's blocks, and
    adds an empty `item { }` after it (a lazy list or grid adds one at its end). A pager's one `page` block
    (MS4-29d) is shown with its name and neither moved nor added. Write-back inserts a whole `item { }` block (empty, or holding
    statements moved into it in the same batch) and moves whole blocks; a new block with a key or content type
    is refused (added in the source).
  - *U70* (MoveNode write-back): a move into a one-line block (`item { Text("a") }`) opened the block on the
    statement's line at column 0. Write-back now opens a one-line block first (its statements on their own
    lines, indented one step inside the call), whitespace only; through the relay the undo (and redo)
    restores every byte, by the relay's remembered texts (F4); `WriteBack` alone, with no such memory,
    restores the document and leaves the block opened. Moving the only statement out of an `item { }`
    block deletes the emptied block in the same batch (the editor sends `MoveNode` + `DeleteNode`), so no `item { }` is left behind, and
    its undo puts the block back byte for byte.
  - *U71* (the made-up root): the recognizer now tracks the made-up root to the body itself, so a screen whose
    body has several statements takes edits (they were all refused: the root had no source) and reorders its
    statements; the root itself takes no arguments (refused, "not in the source") and the inspector offers it no
    control.
  - *Insert a new widget* (slice 3's remainder): the palette of a generated screen lists the app's groups' widgets by group
    (the relay's `/compose-catalog`; `X-Keliver-Compose-Groups` narrows it, no header = every group), each row with its KDoc, a
    scope-extension widget only under a parent that gives its scope (`ComposeWidgetCatalog.fitsUnder`: the `ScopeChain` rule,
    stopping at an inner scope with the same DSL marker; a plain overload is not offered where the extension overload fits, since
    ingest would read it back as the extension). The node is built from the metadata (`ComposeNodes.newNode`): each REQUIRED
    value parameter at a placeholder of its kind (the parameter's name as text, `0`, `false`, `0f`, black, `0.dp`,
    `14.sp`, `Icons.Filled.Add` only when the app has the icons-core group), each required slot empty (one content slot = the node's own children, several = `slot:<name>` nodes), a required
    event on the argument-free Bindings action the USER chose (never the first one silently: it would fire a real action nobody
    picked; the engine takes `chosenAction`; the editor's action picker lists the screen's argument-free actions and inserts with the one chosen, cancel writes nothing, none refuses); no optional parameter. What would need a guess is
    refused with the reason, never written: a required value with no placeholder (a state, a painter, a shape, a range, an
    alignment), a required event with no chosen action (an empty `{ }` is not written: owner question (a)), a pager.
    `ComposeEmitter` writes `Name(first, second = …) { children }` at the target's depth, the leading required parameters
    positional (until a slot or skipped parameter), the rest named, an event as `onClick = { b.x() }`, the last parameter's slot
    as the trailing lambda; `InsertNode` write-back uses it for every `<fq>#<tag>` node (legacy nodes keep the exporter).
    Unedited files stay byte for byte and insert-then-undo restores every byte (`InsertWriteBackTest`: a plain widget, a widget
    with a required slot and event, a scoped one into a `Row`, one into a lazy `item { }`, and all 142 widgets of the product
    groups through one path: 106 insert and read back at 0 RawCode, the rest are refused with a reason).
  - *Add a modifier element, wire an event*: the inspector's "+ add a modifier" lists the generated modifiers the node's scope
    allows (`weight` only under a Row/Column content), one pick appends `.name(required arguments)` at the end of the chain
    (`ComposeNodes.addModifierElement`: the element key and its required arguments at their placeholders; the same refusals);
    an event row is a choice among the Bindings actions that take no value (`{ b.x() }`; a `b::x` in the source is read as the
    same action and written back as the lambda only when the handler is edited), and an optional event can go back to "not wired".
    Written by `ComposeWriteBack`'s element insert and argument add/replace/remove; undone byte for byte.
  - *The catalog per document* (MS4-53's preconditions (a)–(c)): a document is typed against the catalog of its own kind,
    read from its node types because the wire does not carry the catalog (`documentKindOf`, `UiDocument.typedByItsKind`):
    generated → `ComposeWidgetCatalog`, legacy → the plugged legacy catalog, neither (empty, only app components) → generated
    in an editor with no legacy, legacy where it is plugged in (the dogfood); a generated screen with no catalog yet is typed
    against `WidgetCatalog.Empty`, never against legacy's. `Portal.kt` and portal-mcp's `Tools.decodeDocument` use it. The engine
    refuses a scope-extension widget placed outside its scope.
  - *Not yet*: the 36 widgets with no placeholder or scope (above); a palette preview card for a generated widget; a slot that
    is not passed cannot be added (write-back refuses adding a slot); the relay's own documents stay under `LegacyCatalog`, so
    the relay validates no generated value against its kind.
- **Pixels on wasm are not captured**: this repository's wasm test runner cannot capture Compose
  pixels (skiko, U41). The wasm evidence is the protocol equality. The host renderers are common
  code and compile for wasmJs, but their pixels are checked on the JVM.
- **The canvas does not draw lazy lists** (`LazyColumn`, `LazyRow`, generated since Gate B part a):
  their content is a `LazyListScope` block, not a slot, so the interpreter leaves them out and the
  canvas reports the node. A host-state parameter (`LazyListState`) is never a document value.
- **The canvas draws a bound Compose value (for example a `Color` from a binding) at its
  default** and reports it. Bound Strings, Ints, Booleans and lists are drawn.
- **Write-back that is not surgical** (refused with a reason, never guessed): reordering or
  changing several modifier elements at once; removing a positional argument that a later
  positional argument follows; a new value that is a template or a conditional; adding or
  removing a slot; adding or removing a trailing lambda; removing an argument with a comment
  beside it; an edit that leaves a call with no arguments whose overload is then ambiguous.
- **The value table is fixed**: `Color(red =, …)`, `dimensionResource`, arithmetic on `Dp`, and
  app-defined theme extensions are RawCode (`Color.copy(alpha =)` is read). Extending it is a
  table entry per value form. Values are matched **by their spelling, not their resolved type or
  import**. MS4-29f added the entries the corpus shows most (a solid `BorderStroke` and the `*Defaults` borders, `IntrinsicSize`,
  `ToggleableState`, `PageSize`, a `Long`, `Painter`, `ColorFilter.tint(color)`, `fadeIn()`/`fadeOut()` with no arguments, `tween(literals)`):
  each is a hand mirror in `keliver-compose-values` with its own wire, so each is a hand entry in `ComposeValues.kt`
  (`CommonValueTypesIngestTest`), not a call record from the generated table. What the table still lacks, by sample count in the corpus:
  per-frame lambdas (`progress = { fill }`), state handles held in a local, the other transitions and specs.
- **A template part over an item** (MS4-29f): the item of an `items(list) { name -> }` / `itemsIndexed` block is a bare-name binding when
  the list is a declared `List<String|Int|Long|Boolean>`; the canvas does not substitute it per row yet (as it does not an index).
- **A `val` before the root** (MS4-29f, U71): a plain `val x = <expression>` on a Compose-shaped component, placed BEFORE the first
  composable statement, is code the editor does not touch (no node, no RawCode); a `val` after a composable (a node moved above it would no
  longer compile), a `var`, a delegated local and a read of the local by a widget stay RawCode.
- **Resolution is by the file's imports only.** A same-package declaration in *another* file, and
  a legacy star import that also gives a generated name, are not seen.
- **Conditions on the canvas** read single-term Boolean and emptiness tests only (ingest reads
  more; the canvas reports what it does not evaluate).
- **Overload choice** approximates Kotlin's without types: arguments must read as their
  parameter's kind, and of several candidates the one that uses no default value wins; any other
  tie is ambiguous (RawCode). Two overloads that differ only by a value parameter's type, with the
  same name, can be ambiguous where Kotlin is not; the product groups have such a pair: inside a Column or Row,
  `AnimatedVisibility` resolves to the plain overload where Kotlin picks the scope extension (corpus samples S003 and
  S005, named exemptions in `CanvasCorpusTest`; slice 4's scope chain closes it). A binding
  fits any parameter type, so `Modifier.padding(b.inset)` is ambiguous between #1 and #4 and the
  whole widget is RawCode: safe, but coarse.

## 5. What D6 and D9 would need to say

**D6 (keep the grammar small).** Today it allows "widgets, literal/bind props, Repeat, Condition,
the three event shapes". It would add:

> For a generated group, the grammar also reads **Compose values from a fixed table** (units,
> colours and theme references, shapes, text styles, alignments and arrangements, padding values,
> icons), matched by their spelling, not by their resolved type or import, and a **`Modifier`
> chain as an ordered list** of generated modifiers. Resolution is **by import**: a call is a
> generated widget only when the file's imports name it. In a file that imports a guest name, a
> call is RawCode with its reason when its resolution is ambiguous (two star imports), when it
> names a `dev.keliver.compose.*` declaration the catalog does not generate (or one a guest star
> import might give), when it names Compose's own API, or when a declaration of the same file
> shadows it. Any other callee keeps today's simple-name reading, so legacy widgets and project
> components still mix with generated ones. Everything else is still RawCode with its reason. The
> table grows by entries, not by evaluating Kotlin.

A further **grammar addition, beyond the task**: a `for (x in items) { … }` loop over a list
binding reads as a Repeat (today's grammar has only `items.forEach { x -> … }`). It is in the
spike because Gate A's sample uses it; D6's amendment should accept or drop it on its own.

**D9 (one required trailing slot).** It would add:

> A generated widget may have **optional and several named slots**. A node whose widget has
> exactly one required slot keeps today's shape (the slot's statements are its children). Any other
> slot layout has one `slot:<name>` child per slot the call passes, and an absent optional slot has
> none. Hand-written components keep today's rule.

Both amendments are scoped to generated groups. For today's schemas the grammar and its document
shape stay as they are, as this spike shows: every existing `portal-ingest` test passes with the
code in place.

## 6. Running it

```
./gradlew :keliver-compose-generator:generateComposeApi        # regenerates the metadata and Generated.kt
./gradlew :portal-ingest:test --tests '*Compose*' --tests '*ShippedClasspath*'   # ingest, values, write-back, the flag-off classpath
./gradlew :portal-compose-render:jvmTest :portal-compose-render:wasmJsTest
./gradlew :portal-compose-render:jvmTest -Ped0.updateGolden=true   # after an ingest change: rewrite the golden document
```
