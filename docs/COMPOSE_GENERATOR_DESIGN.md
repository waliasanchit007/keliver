# The Compose-generated guest API — design

> **Reading order.** Sections are numbered in the order they were written, not the order to read them
> in, and other documents cite the numbers, so they are not renumbered. In the file, §34 comes before
> §31, and §37 before §36 before §35. Read by number, not by position.

MS2 (Gate A) of [`PLAN_2026-11.md`](PLAN_2026-11.md), decision PD2 and workstream WS2: generate the
guest API from Compose's own API and sources, and have hosts call the real Compose functions.
This note fixes the generator's shape before code, as
[`BRIDGE_CODEGEN_DESIGN.md`](BRIDGE_CODEGEN_DESIGN.md) did for the bridges. Gate A builds a
prototype for one screen of the private 2026-10 feature (its listing screen); Gate B (MS3) confirms
or drops PD2. Nothing here amends D6 or D9 ([`DECISIONS.md`](DECISIONS.md)); section 13 says what
the editor would need, and that stays on a branch until a pull request after Gate B.

## What Keliver does today (the starting point)

- **Schemas to code.** A schema is Kotlin data classes annotated `@Widget`/`@Property`/`@Children`/
  `@Modifier` and listed in `@Schema(members)`. `keliver-tooling-schema` parses it with a K2 FIR
  session over sources and a classpath (`schemaParserFir.kt`, `kotlin-compiler-embeddable`), and
  `keliver-tooling-codegen` emits the guest `@Composable`s, the protocol adapters on both sides,
  the host's widget interfaces and testing helpers. Host renderers are written by hand
  (`keliver-material-composeui`, about 30 lines a widget, `WIDGET_PARITY.md`).
- **Parameters are Keliver's, not Compose's.** `Background(colorArgb: Int)`,
  `Padding(allDp: Int)`, `Icon(name: String, sizeDp: Int)`; 19 universal modifiers applied by
  `applyKeliverVisuals`, which pre-scans `CornerRadius` so shadow, border and clip share a shape
  whatever the order. `Row`/`Column` are Yoga flex containers (`ComposeUiFlexContainer`), not
  Compose's `Row`/`Column`.
- **The wire.** `Create(id, tag)`; `PropertyChange(id, widgetTag, tag, value: JsonElement)`,
  every property sent at creation; `ModifierChange(id, [[tag, json]…])`, where a modifier's JSON
  object omits properties equal to their `@Default`; children `Add`/`Move`/`Remove` by children
  tag; events `(id, tag, args)`. A dependency schema's tags are offset by `tag × 1,000,000`
  (`MAX_MEMBER_TAG`), so `keliver-material` sees layout at 1 and lazy layout at 2.
- **Mismatches.** A host's `ProtocolMismatchHandler` gets unknown widgets, modifiers, properties and
  children; the treehouse host forwards them to `EventListener.unknownWidget` etc., whose defaults
  do nothing, and the host templates do not override them. So today an unknown tag is ignored
  silently.
- **The gate (D2).** An index entry carries `widgetVersion` (one integer) and `constraints`;
  hosts skip an entry with a constraint key they do not know (`KNOWN_CONSTRAINTS` in
  `BundleIndex.kt`), which B4 used for `bridges`.
- **The editor.** `portal-schema-codegen` reads the same schemas and emits the catalog, exporter
  and `RenderNode`. The recognizer finds a widget by its simple callee name (`widgetSpec(type)`),
  and holds a modifier chain as one value per modifier name: a chain that repeats a modifier is
  `RawCode` (`ModifierChain.resolve`, "a repeat would be lossy").
- **The guest already runs the real Compose runtime** (`org.jetbrains.compose.runtime`, through
  `keliver-compose`), with a frame clock the host drives. Only the UI layer is Keliver's.

Sections 1 to 14 are the decisions; 15 is a worked example; 16 and 17 scope the gates.

## 1. Input: Compose's binaries for signatures, its source jars for defaults

| What | Read from | How |
|---|---|---|
| Declarations, parameters and types, `@Composable` function types and their receivers (`RowScope.() -> Unit`), `inline`, nullability, which parameters declare a default, `@Deprecated` levels, opt-in markers, `const` values | The Compose Multiplatform **desktop JVM** artifacts (`foundation-layout-desktop`, `foundation-desktop`, `ui-*-desktop`, `material3-desktop`, `animation-desktop`) and third-party ones (`coil-compose`) at the pinned versions (CMP 1.8.2 for Gate A, which is AndroidX Material 3 1.3.2 on Android) | A K2 FIR session over the jars, the same setup `schemaParserFir.kt` already runs; Kotlin metadata keeps everything in the left column |
| Default **expressions** (`LocalTextStyle.current`, `ButtonDefaults.shape`), KDoc | The same artifacts' `-sources.jar` (they carry `commonMain`) | PSI, as `portal-ingest` parses screens; matched to the FIR declaration by fully qualified name and parameter types |
| Which declarations are common | The sources' `commonMain` | A declaration only in `androidMain`/`desktopMain` is never generated as supported |

Not used: the binary-compatibility `.api` dumps (JVM shapes with `$default` methods and
`Composer` parameters, no defaults; at most a quick diff when Compose moves), AndroidX's Metalava
`current.txt` (not published as an artifact), and KLIB metadata (the same declarations, through a
loader the repository does not run today).

What is generated is chosen per group (section 14) by an include list of packages and fully
qualified names. Every other public declaration in an included package becomes an error stub
(section 11), so a guest never sees "unresolved reference" for a Compose name, only an error that
names the alternative.

## 2. The pipeline: emit a Redwood schema, reuse everything after it

The generator (a JVM tool module, `keliver-compose-generator`, run by a Gradle task with a
`check…` staleness guard as `portal-schema-codegen` has) emits **checked-in sources**, per group:

1. **A Redwood schema** (`@Schema` with `@Widget(tag, internalComposable = true)` data classes and
   `@Modifier` classes, tags from the lock file, section 3). The existing `keliver-tooling-codegen`
   turns it into the protocol adapters, the host widget interfaces and internal guest composables,
   unchanged. One new emitter instead of three; the protocol, its mismatch handling and its tests
   are already reviewed.
2. **Guest stubs** in `dev.keliver.compose.*` (section 4) that encode their arguments and call
   the internal composables.
3. **Host renderers** implementing the generated widget interfaces by calling the real Compose
   function (section 8).
4. **Editor metadata** (section 13).

Checked in, every regeneration is a reviewable diff, and the lock file's diff is the API change.

## 3. Overloads, tags and the lock file

- **One wire widget per Compose overload.** The guest compiler picks the overload, because the
  stubs have the same overload set as Compose; the chosen stub knows its own tag. No resolution
  logic exists outside the Kotlin compiler.
- **The lock key** is the declaration's canonical signature:
  `androidx.compose.material3/Text(String,Modifier,Color,TextUnit,FontStyle?,…,TextStyle)`.
  Each key holds its widget or modifier tag, and each parameter its property or children tag by
  name: at first generation, its 1-based position in the signature (the `modifier` position goes
  unused, since the modifier chain has its own channel); a later parameter gets the next free tag.
- **Append-only.** A key never changes its tag, and a removed key's tag goes to
  `reservedWidgets`/`reservedModifiers` (the schema annotation already has both). The staleness
  guard fails a regeneration that changes anything but appends.
- **Compose's own evolution.** Compose adds a parameter by adding an overload and keeping the old
  one for binary compatibility, hidden from callers. In CMP 1.8.2, `material3.Text(String, …)`
  exists twice in the jar: the current one and an older one without `minLines`. A hidden overload
  keeps its tag (an old guest built against it still renders), gets no stub, and its renderer calls
  the current function with the new parameter left at its default.
- **The group level** is an integer in the lock that grows by one whenever a generation appends
  anything to that group. It is what the compatibility gate compares (section 12).

## 4. Guest stubs: Compose's signatures in `dev.keliver.compose.*`

- **Package rule:** prefix `dev.keliver.` and drop a leading `androidx.`:
  `androidx.compose.material3.Text` becomes `dev.keliver.compose.material3.Text`,
  `coil3.compose.AsyncImage` becomes `dev.keliver.coil3.compose.AsyncImage`.
  `androidx.compose.runtime.*` stays as it is: the guest runs the real runtime, so `remember`,
  `mutableStateOf`, `LaunchedEffect` and `@Composable` need no import change.
- **Same names, parameter order, types, defaults, `inline`ness and receivers.** Scope members
  (`RowScope.weight`) are members of a guest `RowScope` interface, as in Compose. `Row` is
  `inline` in Compose, so a native screen may `return` from inside its content; the stub is
  `inline` too, but Redwood's `RedwoodComposeContent.Children` is not, so the content lambda must
  be `crossinline` unless the emitted code inlines the children node (a small codegen change Gate
  A tries; otherwise such a `return` fails to compile, rare in screen code).
- **Value types are guest mirrors** with Compose's API: `Dp`, `TextUnit`, `Color`, `Shape`,
  `TextStyle`, `Alignment`, `Arrangement`, `PaddingValues`, `ImageVector` and so on, in the mirrored
  packages (`dev.keliver.compose.ui.unit.dp`). They are not the real classes because the real
  `ui-graphics`/`ui-text` pull Skia bindings into Kotlin/JS, and because a guest value must be able
  to be a theme reference (section 7). `Modifier` is a typealias of Redwood's `dev.keliver.Modifier`,
  so legacy and generated widgets nest inside each other in one tree.
- **What a stub does at run time:** encode each argument with its codec, decide default against
  explicit (section 5), and call the internal composable, which emits `Create`, `PropertyChange`,
  `ModifierChange` and children changes through Redwood's protocol, as today. A modifier stub
  (`Modifier.padding(16.dp)`) appends a Redwood modifier element, in chain order; repeats are
  allowed.
- **Parameters that cannot cross** (a host-measured result such as `onTextLayout:
  (TextLayoutResult) -> Unit`, or a per-frame producer such as `Icon`'s `ColorProducer` overload):
  the main stub leaves the parameter out, and a second overload that keeps it is
  `@Deprecated(level = ERROR)` with the alternative in its message. A call that does not pass it
  resolves to the main stub (Kotlin prefers the candidate with fewer unused defaults); a call that
  passes it fails to compile with the message. Kotlin has no deprecation on a single parameter,
  so this is the only compile-time route.

## 5. Default against explicit

A host must call Compose with Compose's default when the guest left the argument out. Each
parameter falls into one of three cases, decided by the generator from the default expression:

1. **Literal default** (`null`, `true`, `1`, `Int.MAX_VALUE`, `TextOverflow.Clip`,
   `Color.Unspecified`, `TextUnit.Unspecified`, `Arrangement.Start`, a `const val`): copied into
   the stub, the schema (`@Default`) and the renderer. The value is always sent; an explicit value
   equal to the default renders the same.
2. **Non-literal default** (`LocalTextStyle.current`, `LocalContentColor.current`,
   `MaterialTheme.shapes.small`, `ButtonDefaults.buttonColors()`): the stub's default is the same
   expression, copied verbatim. In the guest it evaluates to a reference or a call record
   (sections 6 and 7). The stub sends `null` ("the default") when the argument equals that value,
   and the value otherwise; the wire type is nullable. The renderer passes `arg ?: <the same
   expression>`, evaluated on the host, inside the same composition locals as Compose's own default
   would be. Copying the expression, not its value, means the app's resolved Compose version
   supplies the value.
3. **A default that references non-public API**, so the copied expression does not compile on the
   host: the renderer splits on presence instead
   (`if (x == null) F(…) else F(…, x = x)`). At most two such parameters per function; beyond that
   the function is excluded and the generator says why. A parameter that is nullable with a
   non-null default (rare) is wrapped (`[v]` explicit, `null` default) so that an explicit `null`
   survives.

Why not every combination: Kotlin can only use a default by leaving the argument out of the call
text, so "pass it only when present" for n parameters is 2ⁿ call sites. Case 2 covers almost all
of them with one call site.

### 5.1 An explicit null is not the default: case 3 as built (MS4-08, `feat/ms4-08-null-params`)

**The parameters.** Every nullable parameter of the product groups whose default is not `null` was listed; those whose explicit
`null` did not cross are the scope, and nothing beyond them is built.

| Function | Parameter | An explicit `null` before | Now |
|---|---|---|---|
| `AssistChip`, `FilterChip`, `InputChip`, `SuggestionChip`, `OutlinedIconToggleButton` | `border` | compile error (so was a value) | no border, as in Compose |
| `DatePicker`, `DateRangePicker` | `title`, `headline` | compile error (so was a slot) | no title or headline |
| `ModalBottomSheet` | `dragHandle` | compile error (so was a slot) | no handle |
| `BottomSheetScaffold` | `sheetDragHandle` | compile error (so was a slot) | no handle |
| coil's `AsyncImage` | `fallback` (default `error`) | compile error (so was a painter) | nothing is drawn without a model |
| `KeyboardOptions.copy` | `autoCorrectEnabled` | **silently kept the receiver's value** | cleared |
| `KeyboardOptions.copy` | `showKeyboardOnFocus` (its default IS `null`: `copy` does not keep it) | **silently kept the receiver's value**, also when left out | cleared in both cases |
| `Button`, `ElevatedButton`, `FilledTonalButton`, `OutlinedButton`, `OutlinedIconButton`, the chips | `elevation`, `border` where the guest can write the default | crossed (`ExplicitNull`) | unchanged |
| `animateItem` | the three specs | crossed (§36.2) | unchanged |
| `DatePicker`, `DateRangePicker`; the lazy lists | `focusRequester`; `overscrollEffect` | compile error (so is a value: neither type crosses) | unchanged |
| `clickable`, `combinedClickable`, `selectable`, `toggleable`, `triStateToggleable` | `role`, `onClickLabel`, `onLongClickLabel` | crossed (§46b); their default is `null`, so an explicit `null` is the default | unchanged |

**How** (`splitHostOnlyDefaults` in `Plan.kt`). The guest's default becomes a stand-in no screen passes, so the three states are told
apart where the stub is called; the wire says "left out" with a null, which is also what a bundle that never sends the field means
(U67).

- **A border**: `HostDefaultBorderStroke`, as `HostDefaultWindowInsets` is for insets (§46). It is sent as null and the host evaluates
  Compose's own text (`AssistChipDefaults.assistChipBorder(enabled)`); a screen's `null` is `BorderStroke.ExplicitNull`.
- **A slot**: `HostDefaultSlot`, and the slot's "present" flag is nullable: null left out, false an explicit `null`, true a slot. The
  host's call is split (`when { p_titlePresent == null && p_headlinePresent == null -> DatePicker(…) … }`), because the default
  names Compose's internals (`DatePickerTitlePadding`). A call site passes a slot or leaves it out for as long as it lives (a `null` is
  passed), so a widget never moves from one branch to another and keeps its state. At most two slots per function; a third stops the
  generator with the reason. In the lock the flag is `<slot>.passed`, not the two-state `<slot>.present`: a widget that already had
  the old one keeps its tag reserved and gains the new one. That is a compatible append only where no released stub had the slot, so no
  bundle ever sent the old flag: the date pickers' `title` and `headline`. Everywhere else the generator refuses the change, in both
  directions (`changedSlotFlags`): an older bundle would say "I have this slot" with a flag the new host does not read.
- **A painter** (`fallback`): the guest can write the default, so only the explicit `null` needed a form, `{"null":1}`
  (`Painter.ExplicitNull`).
- **A `Boolean?` of a recorded `copy`**: a Boolean has no stand-in, so the guest has an overload with it and one without
  (`autoCorrectEnabled`). The wire is unchanged: absent, or JSON null, which the host's replay already read. Where Compose's default is a
  literal `null` (`showKeyboardOnFocus`) the replay no longer puts the receiver's value in its place, and the guest reads back null.

**What still differs from Compose.** `KeyboardOptions.copy(x, null)` with a positional literal `null` does not compile (it fits two
of the overloads); name the argument. An app component with such a parameter is still refused by its plugin. In the visual editor a
slot given `null` is raw code. The parameters whose default the guest cannot write and which are NOT nullable (`cursorBrush`,
`flingBehavior`, `strokeCap`, `SegmentedButton`'s `border` and `icon`, …) are a compile error as before: there is no explicit null to tell apart.

**Checked by** `ExplicitNullTest` (core-composeui's same-source set: left out, `null` and a value for each, and a `null` that becomes a
slot while the picker lives), `CoilSameSourceTest`, `CallRecordsTest` and the generator's `HostOnlyDefaultsTest`.

## 6. Value codecs (written by hand, once)

Each mirror type has one `@Serializable(with = …)` serializer (guest and host) and one host
converter to the real Compose value, given a theme resolver. Encodings are short JSON, chosen to
read well in a protocol trace:

| Type | Wire | Notes |
|---|---|---|
| `Dp`, `TextUnit` | `16` / `"16sp"`, `"1.2em"`; `"u"` for `Unspecified` | `Unspecified` is a literal default, sent as `"u"` |
| `Color` | `4279983648` (ARGB, sRGB), `"u"`, or `{"ref":"colorScheme.primary","a":0.5}` | the mirror stays a 64-bit value class; a reference uses a colour-space id Compose never assigns, plus an index and the alpha, so `.copy(alpha = …)` works on both |
| `Brush` | `{"lin":[c…],"stops":[…],"from":[x,y],"to":[x,y]}`, `vert`, `horiz`, `rad`, `sweep`, `solid` | colours may be references |
| `Shape` | `"rect"`, `{"rr":[ts,te,be,bs]}` (dp) or `{"rr%":[…]}`, `"circle"`, `{"cut":[…]}`, `{"ref":"shapes.medium"}` | a guest-defined `Shape` subclass is an error stub (it is per-layout code) |
| `TextStyle` | `{"ref":"typography.titleMedium","set":{"fontWeight":700,"color":…}}` | only fields the guest set; the host takes the reference and `merge`s the set fields; `copy` on a reference records into `set` |
| `FontWeight`, `FontStyle`, `TextAlign`, `TextOverflow`, `TextDecoration`, `ContentScale` | an int or a short name | |
| `FontFamily` | `"sans"`, `"serif"`, `"mono"`, or a host-registered name | a resource font is an error stub (section 11) |
| `Alignment` (+ `.Horizontal`, `.Vertical`) | biases `[h,v]` / `h` / `v` | named constants are biases, as in Compose |
| `Arrangement` | `"start"`, `"sb"` (space between) …, `{"sp":8,"a":-1}` for `spacedBy` | a custom `Arrangement` is an error stub |
| `PaddingValues` | `[s,t,e,b]`, `{"abs":[l,t,r,b]}` | |
| `ImageVector` | `"Filled.Search"` (an icon from an included icon group), or an object with the paths of an app's own icon (§54) | |
| `Painter` | `{"vec":…}`, `{"color":…}` | `painterResource` is an error stub |
| `*Defaults.*()` factories (`ButtonDefaults.buttonColors(containerColor = …)`) | `{"call":"ButtonDefaults.buttonColors","args":{…}}` | one hand-written call-record codec; the factories themselves are generated like widgets, and the host calls the real factory |
| Coil `model: Any?` | a URL string, or an `ImageRequest` call record (`data`, `crossfade`) | another runtime type is reported, not sent |

## 7. Theme references resolve on the host

`MaterialTheme.colorScheme.primary`, `MaterialTheme.typography.titleMedium`,
`MaterialTheme.shapes.medium`, `LocalContentColor.current` and `LocalTextStyle.current` are
references in the guest, not snapshot values. The host resolves them where the widget renders,
under the app's `MaterialTheme`, so dark mode, dynamic colour and an app's own typography apply
with no guest change and no recomposition in the guest. For guest logic that reads a value
(`primary.luminance() > 0.5f`), the host also sends a snapshot of its theme with the
`UiConfiguration` it already sends (dark mode, insets, density): a read gets the snapshot's value,
and the value's reference is kept as long as no arithmetic touches it (an arithmetic result is a
literal; a lint check can flag that).

## 8. Host renderers call the real function

A generated renderer implements the generated widget interface for the Compose host (the
`Widget<@Composable (Modifier) -> Unit>` shape every composeui widget has today): each property
setter stores the decoded value in a `mutableStateOf`, and `value` calls the Compose function with
them (section 15 has one). Layout, drawing, semantics, ripples and defaults are Compose's, by
construction; there is no hand-written renderer for a generated widget ("no host overrides" in
Gate A). The renderers are common Kotlin against Compose Multiplatform, so the same code serves
Android, the iOS host and the editor's wasm canvas (ED0).

The modifier chain becomes a real Compose chain in the guest's order: one generated `when` from
element tag to the real modifier call. There is no pre-scan; that exists in
`applyKeliverVisuals` only because `CornerRadius` is not a Compose concept. Legacy elements in a
generated widget's chain still go through `applyKeliverVisuals`.

Lambda modifiers (`Modifier.clickable { … }`, `toggleable`, `selectable`): today's schema parser
refuses function-typed modifier properties (U6). The generated stub keeps the lambda in the
guest, in a per-node table, and the element carries only a handle; every generated widget has a
reserved event `modifierEvent(handle, args)` that the host's `clickable` calls. Recomposing
replaces the lambda in the table without changing the chain, so a new lambda does not resend
modifiers. Every guest event element (click, pair, words) compares its callback's identity (by
reference, as Compose's own `ClickableElement` does) and its wire element by value (`factory(0)`),
so a changed capture recomposes the stub and the table gets the new lambda (equal elements would
skip the stub and leave the old lambda, with stale captures, in the table), and a changed
`enabled`/`selected`/`state`/threshold reaches the host; the wire modifier is unchanged for a
lambda-only change. Where the lambda is an adapter the generator builds (`toggleable`, the words
events), the user's callback is the element's `identity`, so the adapter does not make every call
unequal. With strong skipping a user's lambda is memoized by its captures (stable captures are
compared with `==`, unstable ones by instance identity), so it is new only when a capture
changes. A modifier built outside
composition (a plain helper function) is a new lambda on each call, so its stub recomposes on
each parent recomposition (no wire traffic). Handles are positions in the split's table: a
change of the chain's shape (a conditional modifier before a lambda one) renumbers them, and
an event the host sent against the old chain reaches whatever is now at its position. The words
events rely on no guest frame coming between a value's words and its handle
(`ModifierWordsEventElement`). This works on generated widgets; a legacy widget keeps its own click properties.

## 9. Slots, children and scopes

- `content: @Composable RowScope.() -> Unit` is a `@Children` with that scope (Redwood supports
  scoped children). Several slots (`TopAppBar`'s `title`, `navigationIcon`, `actions`) are several
  `@Children` tags.
- **An optional slot** (`leadingContent: (@Composable () -> Unit)? = null`) gets a hidden boolean
  property, "present", and the renderer passes `null` when it is absent: Material lays out an
  absent slot differently from an empty one (`ListItem`'s leading space).
- **Scoped modifiers** (`weight`, `align`, `alignBy`, `matchParentSize`) are Redwood modifiers
  with scopes. The parent's renderer converts each child's chain inside its own content lambda,
  with its real scope as receiver (`children.Render(scope = this)`, a scoped variant of
  `ComposeWidgetChildren.Render`), so `Modifier.weight(1f)` is the real `RowScope.weight`, at its
  place in the chain.
- **Slots with parameters** (all Gate B), by what the parameter is: guest data
  (`AnimatedContent(target) { state -> … }`) is composed in the guest, the host keeping the
  outgoing children for the transition; a host-measured value (`Scaffold`'s `PaddingValues`,
  `BoxWithConstraints`) comes to the guest as an event when it changes, one round trip; a
  composable to place (`decorationBox`'s `innerTextField`) is a placeholder child the host fills.

## 10. Host-owned state and per-frame APIs

| API | Runs on | Crosses the bridge |
|---|---|---|
| `rememberScrollState`, `rememberLazyListState`, `rememberPagerState`, `SheetState`, `TextFieldState` | the host owns the real object, created by an id the guest's mirror carries as a property | commands guest to host (`scrollToItem`, `animateScrollToPage`; a `suspend` command returns when the host reports completion); fields host to guest (`firstVisibleItemIndex`, `currentPage`, `isScrollInProgress`) only when the guest reads them, on change, at most once a frame. Text editing reuses `keliver-material-api`'s `TextFieldState` round trip (its `userEditCount`) |
| `AnimatedVisibility`, `AnimatedContent`, `Crossfade`, `animateContentSize`, `animateItem`, enter and exit specs | the host (generated composables and modifiers) | the flag or target, and the spec, once per change |
| `animate*AsState`, `rememberInfiniteTransition().animate*` | proposed: the host. The stub returns a `State` whose value is an animated reference (target + spec); the renderer wraps that argument in the real `animate*AsState` | the target and spec once per change; a guest read gets the exact target, through the read log (Q3, MS4-20a: each read is logged, and the stub of an `animated` parameter matches the value it gets against the reads of the same composition pass). The alternative (the guest's frame clock, a `PropertyChange` per frame) is what Gate B measures against. Built (§22). Only the `animated` parameters animate; a use elsewhere (`1f - alpha`, a comparison, `Text(color = c)`, `graphicsLayer { alpha = a }`), or a value read in one pass and passed in another, shows the target at once, and a host that declares `keliver.animationAudit@1` (its debug builds) has the guest report each read no stub consumed, once per call site (MS4-21) |
| `Animatable` with `animateTo` in a `LaunchedEffect` | the guest, on the frame clock the host drives | one change per frame: allowed and measured, behind the opt-in `@OptIn(KeliverGuestClockedAnimation::class)` at ERROR level (MS4-21; the class and its Float and Color factories carry it, and the error names the host-clocked `animate*AsState` alternatives) |
| `Modifier.graphicsLayer { … }` | the block runs in the guest at composition, against a recording scope; the assigned values become a static element (animated references stay references) | the recorded values on change; reading layer-phase values (`size`) in the block is an error stub |
| `Canvas`, `drawBehind`, `drawWithContent` | drawing commands recorded in the guest, replayed by the host; `size` comes from the host after the first layout | the command list on change (Gate B) |

## 11. What cannot work fails at compile time

Error stubs are `@Deprecated(message, level = ERROR)` declarations with Compose's signature, so a
call fails to compile with a message that names the alternative. A curated table maps each to its
message; any other public declaration of an included package that is not generated gets a generic
one naming its category. First entries:

| Declaration | Message points to |
|---|---|
| `Layout {}`, `SubcomposeLayout`, `Modifier.layout {}` | `Row`/`Column`/`Box` with `weight`/`align`, `FlowRow`, or an app component (section 14) |
| `Modifier.pointerInput`, `detectTapGestures`, `detectDragGestures` | `clickable`, `combinedClickable`, `draggable`, `anchoredDraggable` |
| `LocalContext`, `LocalView`, `LocalActivity`-style Android locals | a generated bridge (`BRIDGE_CODEGEN_DESIGN.md`) |
| `stringResource`, `painterResource`, `vectorResource`, `Font(R.font…)` | strings in the guest; `AsyncImage`; an icon group; host-registered images and fonts (open question 6) |
| `onTextLayout`, `ColorProducer` overloads, a custom `Shape`/`Arrangement` | the declarative alternative, by name |
| Android-only APIs (`AndroidView`, `BackHandler` from activity) | `dev.keliver.compose.BackHandler` (exists today), an app component |

## 12. The compatibility gate (extends D2)

(The plan, as written before MS4-23. What MS4-23 builds, with the exact shapes, is §33: the manifest keys
a group by its dependency tag, not its name, and also carries the values lock's level.)

- **What a bundle needs** is written by its build into the signed manifest metadata,
  `keliver.compose = "foundation-layout@1,material3@1"`: each generated group the guest depends
  on, at the level it was compiled against. Gradle reads it from the generated `ComposeApi`
  constants of the guest's dependencies, so nobody writes it by hand (nor `keliver.bridges`, which the same plugin writes from the generated bridge contracts' `MANIFEST_ITEM`s: MS4-26).
- **The index entry is derived from the manifest**, on the same paths B4 derives `bridges`
  (`publishStatic`, republish and promotion, the relay's per-request index):
  `constraints.compose = {"foundation-layout": 1, "material3": 1}`.
- **A host** knows the groups and levels its generated renderers were built from (constants, no
  app configuration). At lookup it skips an entry needing a group it lacks or a higher level; at
  load (`ManifestPinningHttpClient`, `AcceptCachedBundle`) it refuses such a manifest with
  `compose refused: …`, reported as `compose-missing`, through the paths a refused bridge takes.
- **Old hosts** skip the entry, since `compose` is a constraint key they do not know (W4.5's
  fail-closed rule). The relay's legacy `/bundles/latest` route leaves out bundles with this
  metadata.
- **Inside the gate**, `ProtocolMismatchHandler` stays the second line: an unknown widget,
  modifier, property or children tag is ignored, as today, and the host templates now report it
  (a `schema-mismatch` report reason, de-duplicated by tag) instead of dropping it silently.
  Built by MS4-04: `keliver-treehouse-host`'s `EventListener.schemaMismatch` receives each
  distinct unknown widget, modifier, property, children or event tag once per code session (one
  loaded bundle, across all its screens), and the 0.5 line's host templates, which declare
  `keliver.schemaMismatchReports@1`, report it with the outcome and reason `schema-mismatch`.
- **Granularity:** a whole group's level is coarse. A guest compiled at `material3@5` that uses
  only level-1 widgets is refused by a level-4 host. Computing the levels a bundle actually uses
  (the stubs' tags are constants that survive dead-code elimination, so a manifest step can scan
  the JavaScript) is open question 4.

## 13. The editor

- **Metadata the generator emits, per widget, modifier and parameter:** palette group (the Compose
  package), property kind (from the codec: colour, dp, text unit, text style, shape, alignment,
  arrangement, icon, padding), the default as source text ("default:
  `MaterialTheme.typography.bodyLarge`"), the first KDoc sentence, slot names and whether each is
  optional, and opt-in markers. (Amended by MS4-10: the generator writes this metadata itself, and
  the editor reads it through `ComposeCatalog`; the generated schemas do not flow through
  `portal-schema-codegen`, so its `MappedKind` gains nothing. Compose kinds matter to `portal-core`'s
  `PropKind`, which MS4-29 and MS4-53 take from this metadata.)
- **What the recognizer would need** (ED0): resolution by import, not by simple name (a legacy
  `Text` and `dev.keliver.compose.material3.Text` can be in one project); ordered modifier lists
  with repeats; Compose values (`16.dp` is read today as K1; theme references,
  `RoundedCornerShape(12.dp)`, `TextStyle(…)` are not); optional and multiple slots. That is the
  D6 and D9 amendment; it stays on a branch until Gate B's evidence and the owner's agreement.
- **The canvas** calls the generated renderers on wasm, so the canvas draws what a device draws.
- **Gate A does not exercise the editor** (the plan: Gate A uses D14's compile and screenshot
  steps). It emits the metadata, so that Gate B starts from it.

## 14. The legacy schema, side by side, and widget groups

- **Wire:** `KeliverMaterial` stays the root schema with its tags, so every bundle and host
  built today is unchanged. The generated groups join it as Redwood dependencies at new dependency
  tags (offset `× 1,000,000`), next to layout (1) and lazy layout (2). One tree can mix legacy and
  generated widgets in either direction (same `Modifier`, same composeui widget shape).
- **Groups**, each a schema with its own lock level:

| Group (dependency tag) | Compose packages | Gate |
|---|---|---|
| `foundation-layout` (10) | `androidx.compose.foundation.layout` | A: `Box`, `Row`, `Column`, `Spacer`, `padding`, `size`/`width`/`height`, `fillMax*`, `weight`, `align` |
| `foundation` (11) | `androidx.compose.foundation` (+ `.shape`): `background`, `border`, `clickable`, `Image`, shapes; later `lazy`, `pager`, `text` | A in part |
| `ui` (12) | `androidx.compose.ui` modifiers (`clip`, `alpha`, `rotate`, `graphicsLayer`) and the value packages | A in part |
| `material3` (13) | `androidx.compose.material3` | A: `Text` (the `String` overload), `Icon` (the `ImageVector` overload), theme references |
| `icons-core` (14), `icons-extended` (15) | `material-icons-*` as names | A: core; extended is opt-in per app with an allowlist (today's curated `MaterialIcons.kt` exists for the same size reason) |
| `animation` (16) | `androidx.compose.animation(.core)` | B |
| `coil` (17) | `coil3.compose` | A: `AsyncImage` (URL model) |
| `extras` (18) | Keliver-only, imported from `dev.keliver.compose.extras` so a reader sees it is not Compose | A: the shimmer, the one hand-written renderer |
| app components (100+) | an app's own composables, exported by explicit opt-in | MS4-11 (§27): generated in the app's build |

- **Groups and app size:** a host ships only the groups it includes. Gate A shipped every group
  it used; Gate B measured app size, and #244's decision 3 asked for absent groups. Built by
  MS4-03 (below).
- **Migration:** a tool that rewrites legacy calls (`Background(colorArgb)` to
  `Modifier.background(Color(…))`) is MS4's.
- **The product's layout, as built (MS4-01, [`MS4_PLAN.md`](MS4_PLAN.md)).** It differs from the
  table above:
  - **A generated root.** `KeliverCompose` (`keliver-compose-generator/root.json`) has no widgets
    of its own. Each group is a dependency at its own tag, and the protocol modules are the root's.
    The root has **no legacy schema**: a tree cannot mix legacy and generated widgets, and a
    legacy screen stays on the legacy root.
  - **One core group** (dependency tag 10). `core.json` covers foundation-layout, foundation, ui,
    material3, animation and the extras (Q1). It holds no icons since MS4-19.
  - **The icon groups** (MS4-19). An icon is not a widget: a guest sends the name of an
    `ImageVector` (`"Filled.Close"`) and the host looks it up. So `icons-core` and `icons-extended`
    have no schema, lock, tag or entry in the root: each is an allowlist (`icons-core.json`,
    `icons-extended.json`) that the generator's `--icons` mode turns into a guest stub per name
    (`GeneratedIconsCore.kt` in each theme's package of `keliver-compose-icons-core-compose`) and a
    host `IconResolver` object (`IconsCore`, a `when` on the name, in
    `keliver-compose-icons-core-composeui`). The resolver links exactly the listed icons, so R8
    keeps only those. **`icons-core`** is material-icons-core's common names and is in every host:
    `keliverComposeWidgetSystem()` installs it. **`icons-extended`** is opt-in, per app, and its
    allowlist is the file: an app lists the material-icons-extended names it draws, the host passes
    `iconsExtended = IconsExtended` and is the only build that depends on material-icons-extended.
    Core resolves through `IconRegistry` (process-wide, installed by the widget system: **one
    widget system per process**; a second installation with different groups is refused, reported
    once, and the first is kept). The generator checks every name against the material-icons
    desktop jars (`Filled.NoSuchIcon` fails at generation: `--icon-jars`). `ChevronRight`,
    `History`, `Receipt` and `TrendingUp` were core-host names before MS4-19 and are extended-only
    now: a host that draws them passes `iconsExtended`. An icon no installed group has draws `Icons.Filled.Info` and is reported once per name
    (`GeneratedMismatches`, the same channel as an unknown `*Defaults` factory). A name belongs to
    one group (the generator refuses an overlap). Changing an allowlist is not wire-breaking: a
    removed name gives a newer host's older guest the placeholder, never a crash.
  - **The coil group** (dependency tag 17, MS4-03; Q1: optional). `coil.json` is Coil's
    `AsyncImage` alone. It names core as its `base`: its renderers use core's applier, converters
    and widget runtime, which core shares (`sharedRuntime`: public behind `@RedwoodCodegenApi`).
    A group with a base has widgets only; its own modifiers, extras or `*Defaults` factories would
    need the base to dispatch to it (Q1's cross-group dispatch), and the generator refuses them.
  - **The optional Material 3 groups** (dependency tags 18 and 19, SIZE_OPTIONS step 3).
    `material3-pickers` (`TimeInput`, the picker states) and `material3-overlays` (the sheet and tooltip
    states; their widgets come with MS4-18) are based on core as coil is, and may also hold remote objects: each has its own
    `GeneratedRemoteObjects` (public behind `@RedwoodCodegenApi`) on core's public `RemoteHost`. A based group may name
    `*Defaults` factories the values owner's lock already has (core's), whose stubs and replay stay core's
    (`TimePickerColors.toCompose` is public for it: config `publicConverters`). Their guest files carry a suffix
    (`GeneratedPickers.kt`, config `guestFileSuffix`) because they write into core's guest package.
    **A host built without such a group** reports its widgets once and draws nothing, but the guest still binds the
    group's state (`TimePickerState`): its setters queue commands that no host acknowledges (the queue grows, and the
    property is re-sent on each change), and a suspend command (`SheetState.show()`) waits until its caller is
    cancelled. MS4-23 fixes this at the gate (§33: an absent group is level 0, and a bundle that needs it is refused with
    `compose-missing`). `AbsentGroupTest` pins that link, and that without the gate (a test, the editor's canvas) nothing
    throws and the tree keeps rendering.
    **Moving a declaration out of core is recorded, not removed**: core's config lists it under `moved` (`widget` or
    `remote`, and the target group); the lock drops the entry and records `moved` (its tags stay reserved by the
    counters), and `checkAppendOnly` accepts that one removal only while the lock's `frozen` flag is false. The
    release step that tags `v0.5.0` sets `"frozen": true` in every product lock; after it, a move is refused by the
    generator and by the check, and a frozen lock never unfreezes.
  - **Fresh product locks** (MS4-06, Q2). `core.lock.json` and `coil.lock.json` started over at
    level 1, with none of the prototype's history: tags from 1 with no gap, every entry at level 1.
    The product's configs therefore list no overload Compose hides (a hidden overload keeps only an
    entry its lock already has, for an older guest, and the product has none), so `core.json` drops
    the pre-`autoSize` `Text` and the pre-`interactionSource` `clickable` that `gatea.json` keeps.
    The locks are free until the `v0.5.0` tag, then append-only. Every generation already refuses a
    lock change other than an append; the generator's tests also keep the level-1 locks as fixtures
    (`src/test/resources/product-level-1/`) and check the checked-in locks against them, so a reset
    before the freeze replaces those fixtures in the open. A group's lock starts empty when it has
    none; no lock is seeded from another group's.
  - **The root's lock** (`root.lock.json`, MS4-06). Each group's dependency tag offsets all of its
    tags on the wire, and the root's `keliver-api.xml` holds only the schema type, so Redwood's API
    check cannot see a changed one. The root's lock records each group's tag and the level it was
    added at; `generateComposeApi` refuses, and `checkComposeApi` fails, when a group's tag changes,
    a group is removed or a new group takes a tag another had. A new group is an append (the root's
    level grows by one). The root's check also fails on a `Generated.kt` under its output root that
    it no longer writes, and a generation deletes it, as the groups' runs do.
  - **Absent groups** (MS4-03, #244 decision 3). keliver-tooling-codegen treats a schema with no
    members of its own (the generated root) as a list of groups a host may leave out: its widget
    system takes each group's factory as nullable (`KeliverComposeCoilOrNull`), plus an
    `absentWidget`. A guest's widget from an absent group is reported once per tag
    (`ProtocolMismatchHandler.onUnknownWidget`, which a Treehouse app passes to its EventListener)
    and an `AbsentProtocolNode` keeps its place: it draws nothing, ignores properties and keeps its
    children undrawn, so the guest's later changes still find their nodes. A guest always has every
    group. Every other schema's generated code is unchanged. `keliverComposeWidgetSystem(coil = …)`
    (keliver-compose-root-composeui) builds the root's system on Compose UI; without `coil` the
    host links no Coil.
  - **The core group owns `keliver-compose-values`.** It writes the `*Defaults` mirrors, and its
    lock holds their factory tags. The prototype (`gatea`) and coil read those tags
    (`--factories-lock`) and write no values.
  - **No legacy module.** The guest's lazy lists keep their own copy of the legacy window's loading
    strategy (MS4-03), so no product module depends on a `keliver-lazylayout-*` or
    `keliver-material-*` module.
  - **Modules and artifacts:** `keliver-compose-<group>-<role>` (Q14). The root's roles are
    `-schema`, `-widget`, `-protocol-guest`, `-protocol-host` and `-composeui` (the widget system on
    Compose UI, so no group's host module depends on another's). The core group's roles are
    `-schema`, `-widget`, `-modifiers`, `-compose` and `-composeui`; the coil group has no
    modifiers, so no `-modifiers`.

## 15. A worked example

The screen code, as written for Android (only the imports differ in the guest):

```kotlin
@Composable
fun ItemRow(title: String, quantity: String) {
  Row(
    modifier = Modifier.fillMaxWidth()
      .background(MaterialTheme.colorScheme.surfaceVariant, RoundedCornerShape(12.dp))
      .padding(horizontal = 16.dp, vertical = 12.dp),
    verticalAlignment = Alignment.CenterVertically,
  ) {
    Text(title, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
    Text(quantity, color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Bold)
  }
}
```

The guest's imports are the native file's with `androidx.` replaced by `dev.keliver.`
(`dev.keliver.compose.foundation.layout.Row`, `dev.keliver.compose.foundation.background`, …,
`dev.keliver.compose.ui.unit.dp`); `androidx.compose.runtime.Composable` is unchanged. Two of the
generated stubs:

```kotlin
// dev/keliver/compose/foundation/layout/Row.kt (generated)
@Composable
public inline fun Row(
  modifier: Modifier = Modifier,
  horizontalArrangement: Arrangement.Horizontal = Arrangement.Start,
  verticalAlignment: Alignment.Vertical = Alignment.Top,
  content: @Composable RowScope.() -> Unit,   // crossinline unless the children node is inlined (section 4)
) {
  // RowW1: the Redwood composable from the emitted schema (internal, @PublishedApi for inline)
  RowW1(horizontalArrangement, verticalAlignment, modifier) { RowScopeInstance.content() }
}

// dev/keliver/compose/material3/Text.kt (generated; 10 parameters elided, copied in order;
// onTextLayout moves to an ERROR overload, section 4)
@Composable
public fun Text(
  text: String,
  modifier: Modifier = Modifier,
  color: Color = Color.Unspecified,
  fontWeight: FontWeight? = null,
  /* … */
  minLines: Int = 1,
  style: TextStyle = LocalTextStyle.current,   // in the guest: a reference to the host's local
) {
  TextW1(text, color, fontWeight, /* … */ minLines,
    style = style.takeUnless { it == LocalTextStyle.current }, modifier = modifier)
}
```

The wire for the first `Text`, in the protocol's change list (framing abbreviated; `material3` is
dependency 13, so its `Text` overload 1 is widget tag `13_000_001`):

```
create   id=9 tag=13000001
property id=9 tag=1 "Packing tape"                                // text
property id=9 tag=3 "u"                                           // color: Color.Unspecified, a literal default, sent
property id=9 tag=17 {"ref":"typography.titleMedium"}             // style
modifier id=9 [[10000301,{"weight":1.0}]]                         // RowScope.weight, foundation-layout
add      id=7 tag=4 childId=9 index=0                             // into the Row's content (its 4th parameter)
```

(`fill = true` is omitted because it equals its `@Default`, as Redwood's modifier serializers do
today.) The generated host renderer for that overload:

```kotlin
internal class ComposeUiTextW1 : TextW1<@Composable (Modifier) -> Unit> {
  private var text by mutableStateOf("")
  private var style by mutableStateOf<WTextStyle?>(null)   // null: the guest left it out
  /* … one state and one setter per property: override fun style(style: WTextStyle?) { … } … */
  override val value: @Composable (Modifier) -> Unit = { m ->
    androidx.compose.material3.Text(
      text = text,
      modifier = m,
      color = color.resolve(),
      fontWeight = fontWeight?.toCompose(),
      /* … */
      style = style?.resolve() ?: LocalTextStyle.current,   // absent: Compose's own default expression
    )
  }
}
```

`m` comes from the `Row`'s renderer, which converted the child's chain inside its content lambda
with its `RowScope` as receiver, so `weight` is Compose's.

## 16. What Gate A exercises, and what waits for Gate B

**Gate A** (on Kotlin 2.2.0, Zipline 1.22.0, CMP 1.8.2, the Android emulator), only what the
listing screen needs:
- the generator reading the real artifacts and source jars, for the include list in section 14's
  "A" column, with the lock file and group levels;
- codecs for `Dp`, `TextUnit`, `Color` (with references), `Shape` (rectangle, rounded, circle,
  theme references), `TextStyle` (with references), `FontWeight`, `Alignment`, `Arrangement`,
  `ImageVector` (icon names) and the Coil URL model;
- `Box`, `Row`, `Column`, `Spacer`; `background`, `clip`, `border`, `padding`, `size`, `fillMax*`,
  `weight`, `align`; `Text` with `TextStyle`; `Icon`; `AsyncImage`; the shimmer as an extra;
  `Modifier.clickable` if the screen's rows are tappable (open question 2);
- the generated renderers in the Android development host; the screen ported from its native
  source with only imports changed, and compared with today's port on the emulator.

**The baseline is native Compose, not only today's port.** The listing screen is written once as
one plain-Compose source file. The same file is compiled twice: as native Compose (Compose's
imports) inside the host app, and as the guest (`dev.keliver.compose.*` imports); a script writes
one from the other and diffs them, so "only imports differ" is checked, not claimed. The host app
draws the native copy in an activity set up exactly as the Keliver screen (the same edge-to-edge
window, theme and insets), so three screenshots are taken on the same emulator and host: A
(today's Keliver port), B (the generated-API guest) and native. The web version is a fourth only
if it is reachable without signing in; nobody signs in or requests a one-time password for it.

Its criteria are the plan's: plain Compose with only imports changed (the import diff is the
whole diff, outside the app's own private helpers, which are counted and reported); screenshots
match (B against native pixel for pixel where nothing animates; A against both by eye, since
today's layouts are Yoga's); no hand-written renderer for a generated widget; first frame no slower than today's port;
a new component costs minutes (timed: add one Compose function outside the set, regenerate, see
it render). Also recorded: the guest bundle's size against today's port, and how many of the
generated parameters needed case 3 of section 5.

**Gate B** (MS3, upgraded stack): two more screens; the iOS simulator; an agent writing a screen
from its spec; `LazyColumn` (through the existing lazy-layout windowing, behind a Compose-shaped
`LazyListScope`), state objects, slots with parameters, `Canvas`; host-side against guest-side
animation, timed; the gate of section 12 in the hosts and the publishing paths; the editor
(section 13) with 0 `RawCode` and byte-stable write-back; app size with groups; the lock carried
across the Compose version MS1 brings, with appends only.

## 17. Risks and open questions

| # | Risk or question | Answered by |
|---|---|---|
| 1 | A copied default expression drifts from the app's Compose (the expression changes between versions) or references non-public API | Gate A counts case-3 parameters in its set; Gate B regenerates on MS1's Compose and diffs the copied expressions (a change is a lock-review item) |
| 2 | **Decide:** include `Modifier.clickable` (the modifier-event design, section 8) in Gate A, or defer it | The main session; proposed: include it if the listing rows are tappable, since a listing without taps is not a port |
| 3 | First frame and tree size: references and style objects make properties larger; real `Row`/`Column` replace Yoga | Gate A measures the first frame against today's port on the emulator; batching or a binary encoding later if needed (plan, section 11) |
| 4 | **Decide:** the gate's granularity: whole group level (simple, refuses more) or levels actually used (scan of the dead-code-eliminated JavaScript) | Gate A uses whole levels; Gate B decides with the lock's first real version change |
| 5 | **Decide:** mirror value types (proposed) or the real `ui-unit` on JS for `Dp`/`TextUnit` | Gate A measures what the real `ui-unit` adds to a bundle; mirrors stay for `Color`, `TextStyle`, `Shape` either way (references) |
| 6 | **Decide:** app images, icons and fonts the native screen takes from resources: host-registered names in `extras` (`KeliverImages.named("…")`), an app component, or `AsyncImage` URLs | The listing screen's port shows which it needs; the choice is recorded at Gate A |
| 7 | Animated values on the host (references) against the guest's frame clock | Gate B's timing measurement (plan WS2) |
| 8 | App size: renderers referencing all of Material 3 keep R8 from removing it | Gate B measures; groups, and optional groups in the host factory if needed |
| 9 | Overload parity: a call resolves to the same overload in the guest as in Compose | By construction for mirrored overloads; MS4's same-source corpus compiles one file against both |
| 10 | Theme values read by guest logic lose their reference after arithmetic | The snapshot (section 7) plus a lint check; Gate B's agent-written screen shows how often it happens |
| 11 | The editor's grammar against Compose-shaped code (D6, D9) | Gate B, then a pull request against `DECISIONS.md` |
| 12 | Hosts that embed a generated renderer raise the app's Compose floor (item 3's K3) | The floor report; Gate B on the upgraded stack |
| 13 | Error stubs that miss a declaration leave "unresolved reference" | The generic stub for every non-generated public declaration of an included package; Gate B's agent-written screen |

## 18. Steps (phase 2)

1. `keliver-compose-generator`: the FIR and source-jar readers, the lock file, the group levels,
   golden-file tests on Gate A's include list.
2. The mirrors and codecs of section 16, with round-trip tests (guest encode, host decode).
3. The emitted schema, stubs and renderers for the Gate A set; `apiCheck`; a compile test of the
   worked example against both Compose and the stubs (imports swapped).
4. The renderers in the Android development host; the listing screen ported; screenshots, first
   frame and bundle size against today's port on the emulator. The private code and numbers stay
   out of this repository; the verdict goes in, criterion by criterion.

## 19. What the Gate A prototype does differently

The prototype (the `keliver-compose-*` modules) follows this note except where noted; each point is
a Gate B item. Results: [`GATE_A_VERDICT.md`](GATE_A_VERDICT.md).

- **Reader.** Kotlin metadata is read with `kotlin-metadata-jvm` over the desktop jars, not a FIR
  session (§1): the same declarations, with far less setup. Overloads with the same parameter names
  are told apart by a simple type in the config (`size(size:Dp)`).
- **One group, its own root schema.** The generated declarations form one group, `gatea`, whose
  schema is a new root with `keliver-material` (and layout, lazy layout) as dependencies, so nothing
  existing changes (§14 attaches groups to the legacy root instead). A guest that uses it needs the
  root's protocol factory, and its legacy widgets travel under offset tags.
- **Stubs are not `inline`** (§4): Redwood's children node is not inline.
- **Modifiers.** A nullable modifier parameter is left out of the stub (Redwood's modifier
  serializers cannot take one); an expression default in a modifier travels as the value plus an
  `…IsDefault` flag rather than as `null`.
- **Defaults.** Case 3 (§5, the presence split) was not implemented here; no Gate A parameter needed it. MS4-08 built it (§5.1).
- **Error stubs for the rest of an included package (MS4-07, done for `core`).** A group's config
  lists `includePackages`; `ErrorStubs.kt` writes a stub for every public declaration of those
  packages that the group does not generate (functions, properties, classes; the members of a
  generated scope), so no public Compose name there is an "unresolved reference". Differences
  from §11's first sketch: a function stub keeps Compose's parameter *names* and defaults but widens
  every parameter type to `Any?` (many Compose types have no mirror, and the message is what matters);
  **its receiver is never `Any?`** (review of #338, H1): an extension imported by `*` outranks the
  standard library's and the real functions', so an `Any?` receiver would break `count.coerceAtLeast(0)`
  or `error("…")` wherever its package is imported. The receiver is the guest's `Modifier`, a generated
  scope, the guest's mirror of the receiver's class (`Dp`, `Color`, `TextRange`: whatever the values
  module, the hand-written files, the scopes or the placeholders declare) or a non-generic Kotlin
  built-in; a stub with no such receiver is skipped (a class that is itself a stub cannot be a receiver:
  it is `DeprecationLevel.ERROR`), and so is a stub on a built-in or no receiver whose name the standard
  library's file facades also carry (read from its jar). The skipped names are counted in the generator's
  report. A stub on a name the guest already has requires its first parameter, so a call with no
  arguments still picks the real overload. **The trade-off:** a named call that fits only the
  non-generated overload (`FlowRow(maxLines = 2) {}` against a stub whose first parameter is required)
  gets Kotlin's own error, not the stub's message. Two overloads that differ only in parameter names
  keep the first (one Kotlin signature); a class stub is skipped where the guest declares the name
  (hand-written files, the values module, placeholders, scopes). Every stub carries
  `@KeliverErrorStub`, a non-public marker (`apiValidation.nonPublicMarkers`), so the stubs stay out
  of the API dumps. Messages come from the config: `stubMessages`
  (by name glob or by a type in the signature; kinds `never`, `notYet`, `curated`), else a generic
  one naming the category; `extraStubs` names the Android-only declarations the desktop jars lack
  (`LocalContext`, `stringResource`, `AndroidView`, …; every parameter has a default and Compose's
  `vararg` is kept, so `BackHandler { }` and `stringResource(id, a, b)` reach the message). Keliver-only API (`Shimmer`, `pressSignal`)
  needs `@OptIn(KeliverExperimentalApi::class)` (Q10).
- **Not generated yet:** optional slots, the D2 gate's metadata (the
  level is in the lock; nothing reads it yet), widget groups. (Scope supertypes and `*Defaults`
  mirrors: Gate B part a, §20.)

## 20. Gate B, part a: the generator on the stack's Compose, and a wider set

Still the prototype modules, still unpublished (`-PkeliverComposePrototype` only). What changed:

- **Input.** The generator reads the desktop artifacts of the same catalog aliases the renderers
  compile against (`jbCompose` for foundation and ui, material3's own pin, coil), so bumping
  `jbCompose` fails `checkComposeApi` until the group is regenerated. Gate A's separate
  `composeGeneratorInput` pin is gone. The schema's header names the versions read.
- **Hidden overloads (§3).** A configured overload that Compose now hides keeps its lock entry and
  wire shape, gets no stub (an `ERROR`-level one keeps Compose's message), and its renderer calls
  the visible overload with the parameters both have. The generator refuses a hidden overload
  whose visible successor is not configured, so a Compose bump cannot silently drop one. Compose's
  `WARNING` deprecations are copied onto the stubs.
- **The lock records what travels.** Each entry's `wire` maps the parameters sent on the wire to
  the level they started at. A parameter that starts travelling later (its type gained a codec)
  is an append at a new level with the tag it always had; a synthetic one (a lazy list's window)
  takes the next free tag. Stopping, or changing a level, fails `checkAppendOnly`. Factories
  (below) have their own tags. Renderers treat a parameter with a default as "not sent" until it
  arrives, so a guest built before a parameter travelled still renders.
- **`*Defaults` mirrors (§5–§7).** Every `XxxDefaults.member` a configured default names is
  mirrored into `keliver-compose-values` (`GeneratedDefaults.kt`): a `@Composable` getter of a
  colour or shape becomes a reference the host resolves by calling it (`ButtonDefaults.shape`,
  `DividerDefaults.color`); a plain value is read from the jar at generation time and written as a
  literal (`DividerDefaults.Thickness`, `ButtonDefaults.ContentPadding`); a function returning a
  type only factories make (`ButtonColors`, `CardElevation`) is mirrored with all its public
  overloads as a recorded call (`DefaultsCall`, the lock's `factories`) that the host makes with
  the real factory. As for a widget's parameters (§5), the call records only the arguments that
  differ from their defaults, and the host evaluates each missing one with Compose's default
  expression, in parameter order: `CardDefaults.cardColors(containerColor = Color.White)` gets the
  host's `contentColorFor(Color.White)` (which matches White to a theme colour the guest cannot
  see), not the guest's approximation. A default that names a non-public value
  (`FilledButtonTokens.ContainerElevation`, material3's `DisabledAlpha`) has that value written in
  as a literal on both sides. A member that cannot be mirrored, or a factory of a type the config
  says cannot cross (`ScrollableDefaults.flingBehavior()`), becomes an `ERROR` member, and a widget
  parameter defaulting to it is left out of the stub with that reason.
- **Explicit null (§5's wrap).** A nullable parameter with a non-null default (`Button`'s
  `elevation`, `OutlinedButton`'s `border`) sends `null` for "the default" and a marker for an
  explicit `null`, for the types that have one (factory-made types and `BorderStroke`).
- **New codecs:** `BorderStroke` (solid colour, or a factory call), `Painter` (an icon's vector
  painter, `ColorPainter`), `ColorFilter.tint`, and the host-owned `LazyListState` (below).
  `contentColorFor` is mirrored by hand (theme references to their "on" colours).
- **Lazy lists (§16).** A `LazyListScope.() -> Unit` parameter is windowed: the guest's
  hand-written, Compose-shaped `LazyListScope` (`item`, `items`, `itemsIndexed`, keys) feeds
  keliver-lazylayout's loading strategy, which composes only a window of items; each composed item
  travels as one `ExtraLazyItem` node, and the window's place in the list (`content.before`,
  `content.after`) and the host's viewport (`content.viewport`, an event) are synthetic
  properties. The host calls the real `LazyColumn` with the whole count, renders each item's
  children inside the real `LazyItemScope` (so `fillParentMaxWidth` and `animateItem` are
  Compose's), and shows a placeholder outside the window: a drawn block (never blank) of the
  guest rows' measured mean size (48 dp until a row has been measured), as tall as the list in a
  `LazyRow` (its height when it last showed only guest rows), with no semantics (screen readers
  skip it). The generator passes the orientation, so placeholders are right from the first frame.
  The host reports its viewport only when its first or last visible item changes; during a fling
  that travels at least a viewport it reports, once, the window the fling will come to rest at, not
  the windows it passes, so the guest never composes rows the list has already left (NF1,
  `LazyRuntime.kt`; host-only, no protocol change). The distance is the platform's own default
  fling (`ScrollableDefaults.flingBehavior()`, run to its end against a frame clock that never
  waits: the spline on Android and desktop, Compose Multiplatform's own decay on iOS), walked over
  the laid-out items' real offsets and sizes from the item at the viewport's start (content padding
  counts), and over the mean size beyond them. `LazyListState` is host-owned
  (§10): `scrollToItem` and `animateScrollToItem` are commands in the `state` property;
  `firstVisibleItemIndex` and its offset follow the viewport event. The guest's
  `rememberLazyListState` saves the position with a `Saver`, as Compose's does, and the host saves
  the id of the last command it ran beside its state, so a restored subtree does not run the
  guest's last command again. The host keeps that only while the content is on show: nothing of a host
  widget goes into the activity's saved state, so a rotation or a process death brings back the
  guest's state alone (docs/DEVICE_HOST.md, "What a screen saves"), and that only to the release and
  the person it was saved for. A guest state that was not restored numbers its commands from a random
  start, so its first command is not taken for one the host already ran. Known limits of NF1, each a follow-up:
  - **The guest's state sees the predicted position during a fling.** The predicted window travels
    as the viewport event, so the guest's `firstVisibleItemIndex` is the resting index (offset 0)
    until the fling ends, and a process death mid-fling saves that. Separating a "window hint" from
    the position needs a protocol change (D2).
  - **One mean size per list.** Placeholders and the prediction beyond the laid-out items use one
    mean of up to 500 measured rows; a list that mixes headers and rows, or images and text, is
    off by the difference and gets a correcting report at rest. A size per `contentType` (or the
    last measured size per index) is the follow-up.
  - **The placeholder's look** (a grey rounded block, 16 dp side insets in a column) applies to
    every list, edge-to-edge ones included; a guest-set placeholder is a later option.
  - In a `LazyRow` with no fixed height and vertical content padding, a row showing only
    placeholders is taller by that padding (placeholders take the viewport's height, which
    includes it).
  - **Nested scroll is not in the prediction.** The real fling's every `scrollBy` passes through
    nested scrolling, so a parent (a collapsing top app bar) can consume part of the distance; the
    probe counts all of it. The predicted window then lands about (consumed px ÷ row size) rows too
    far, and the list sends one correcting report at rest.
  - **A guest-set `flingBehavior` turns the prediction off.** The generator passes the host's
    predicting fling only when the guest sends none. Today a `FlingBehavior` cannot reach a guest
    (the parameter is left out, `ERROR`), so every list predicts; if a later group lets one travel,
    a list given one (even `ScrollableDefaults.flingBehavior()` passed explicitly) falls back to
    reporting each window it passes, unless that fling is wrapped the same way.
- **A newer guest on an older host.** A `*Defaults` factory the host does not know (appended at a
  later level) gives Compose's own default for that parameter where it renders, and an icon
  outside the host's groups a placeholder; each is reported once (`GeneratedMismatches`), never a
  crash in composition.
- **Scope supertypes** are mirrored (`FlowRowScope : RowScope`).
- **The lock across the Compose move, level by level.** Gate A left level 2 (read from CMP 1.8.2).
  `GeneratorTest.theLockCarriesGateAsWithAppendsOnly` keeps that lock as a fixture and fails if
  any of its tags, parameter tags or levels change; Redwood's own `redwoodApiGenerate`, which
  refuses removals, accepted the schema (198 lines added to `keliver-api.xml`, none removed).
  - *Level 3: CMP 1.11.1 with Gate A's set*, only what Compose itself changed. material3 1.9.0's
    `Text` gained `autoSize` as a new overload and hid the old one: the old one keeps widget 6
    (its renderer calls the new one), the new one is widget 10 (`autoSize` is dropped for now:
    an `ERROR` overload names it). foundation 1.11.1 hid
    `clickable(enabled, onClickLabel, role, onClick)` for one that adds `interactionSource`: the
    old one keeps modifier 20, the new one is modifier 26. While the added parameter does not
    travel, the new overload's wire is the old one's apart from its tags, so its stub still sends
    the old entry (widget 6, modifier 20) and a guest built now renders on a host built before
    level 3; the new entries stay in the lock, and a stub moves to its own entry once an added
    parameter travels (`sentAs`). Each Gate A entry gained its `wire`
    map, at the level it was created (an append nothing reads as new). `FlowRow` carries
    Compose's new `WARNING` deprecation (its `overflow`).
  - *Level 4: the wider set.* Widgets 11–26 (coil's `AsyncImage` with painters, which a `Painter`
    codec now makes possible; `Image` with a painter and with a vector; `LazyColumn`, `LazyRow`;
    `Icon` with a painter; `Surface` and its clickable form; `Card` and its clickable form;
    `Button`, `TextButton`, `OutlinedButton`, `IconButton`; `HorizontalDivider`; `TopAppBar`),
    modifiers 27–31 (`border(BorderStroke, Shape)`; `LazyItemScope`'s `fillParentMaxSize`,
    `fillParentMaxWidth`, `fillParentMaxHeight`, `animateItem`), factories 1–15, and one
    parameter of an old entry that starts travelling: widget 8 (`AsyncImage`) sends
    `colorFilter`, with the tag (9) it always had, from level 4. `Scaffold` is an `ERROR` stub
    (its content takes the host-measured `PaddingValues`).
  - *CMP 1.12.2 (from main's move to it).* The group is now read from CMP 1.12.2 and material3
    1.9.0; the regenerated schema differs only in the versions its header names, so no level 5 was
    needed and level 4 is the newest.

## 21. Gate B, part c: the generated group on the iOS simulator

The renderers are Compose UI code and already compiled for iOS. Part c checks that on iOS they draw
the same pixels as native Compose, in two ways.

- **The same-source test on the simulator.** `SameSourceTest` (its samples, the guest-on-host
  harness, the pixel comparison) moved from `jvmTest` to a `sameSourceTest` source set that both
  `jvmTest` and `iosTest` depend on. It is not `commonTest`, because then Android unit tests and
  JS/wasm would compile it. On iOS the same four tests run under CMP's `runComposeUiTest`: three
  pixel tests (the listing, the item detail, the Gate A card) and the lazy-window test.
  `captureToImage` works there. The tolerance is the JVM's: 0 differing pixels. CI's Build job
  runs `:keliver-compose-gatea-composeui:iosSimulatorArm64Test` in its "Test (portal multiplatform
  modules)" step. The captures land in
  `build/gate-ios/` (the test task passes the directory as `SIMCTL_CHILD_GATE_IOS_ARTIFACTS`).
  `onlyImportsDiffer` stays on the JVM (`SameSourceFilesTest`), because it reads the source files.
  The simulator app keeps a copy of the samples' data (`GateBSampleData`); `SameSourceFilesTest`
  also checks that it equals the test's.
  The test host draws at density 1 (360 × 640 captures), so this is the renderer's fidelity at 1×,
  not at a phone's density.
- **A real simulator app** (`scripts/keliver-gateb-ios-sim.sh`, with two modules that are included
  only with `-Pkeliver.gatebIos`):
  - `keliver-compose-gatea-sample-guest` is a Kotlin/JS Zipline guest. Its sources are the test's
    guest samples (a `srcDir`, not a copy). The production bundle is signed with a scratch Ed25519
    key made in its build directory. It signs after the compile, as `portal-published-guest` does,
    not through `signingKeys` (U31).
  - `keliver-compose-gatea-sample-ios` is an iOS app written only in Kotlin, with no Xcode project.
    It is a Kotlin/Native executable with a `UIApplicationMain` entry point and an `Info.plist`,
    packed into `GateB.app` and signed ad hoc by the script. A launch argument picks one of two
    modes:
    - the native copy of a sample;
    - the same file loaded from the signed bundle through Treehouse, the real protocol and
      `KeliverComposeGateAHostProtocol.Factory`, into the generated renderers.

    Both modes use the same theme and the same safe-area padding. The app trusts only the scratch
    key.
  - `keliver-run-ios` isn't reused because it serves an adopter app. It needs a relay, a published
    bundle and a host scaffolded against Maven Central, and the prototype modules aren't published.
  - The script runs these steps, and deletes the simulator and stops the server whatever happens:
    1. it creates its own simulator (an iPhone on the newest runtime), and with `--with-tests` runs
       the test above on it;
    2. it serves the bundle on its own port (8494 by default; 8077, 8096 and 8478 are refused) and
       fixes the status bar at 9:41;
    3. it screenshots both modes of the three samples (orders, card, item) with
       `simctl io screenshot` and compares the whole screens, status bar included. A control, two
       different samples, must differ. Each guest launch must log the manifest verified with the
       scratch key and `codeLoadSuccess`, and no `unknownWidget`;
    4. it times launches of the two routes, alternating them (5 per route by default, `--runs N`).

    It exits non-zero if any sample differs by a pixel or in size, or if a guest launch fails those
    checks. It first removes the files an earlier run left in its output directory.
  - **What the timed launches are.** Each is process-cold: `simctl terminate`, 1 s, launch. Nothing
    else is cold. The page cache is warm, and the guest's Zipline module cache (`cacheName =
    "gateb"`) was already filled by the screenshot launches. A guest launch therefore fetches and
    verifies the manifest over loopback (the default freshness check never trusts the cache alone)
    and loads the modules from the local cache. It is not a first download. The phone checkpoint
    should measure both an empty cache (a fresh install) and a warm one.
  - First frame is measured from `main()` to the start of the second frame after the one in which
    the sample's root was first composed (two `withFrameNanos`). Both routes mark the root from
    inside its first composition with a `SideEffect`: the native sample directly, the guest through
    a delegating widget factory that wraps the first `Column` the host creates. The first series
    (in PR #243's description) was measured before that: the guest was marked when the host created
    the `Column`, before it was composed, and a `snapshotFlow` can resume before that frame, so the
    guest's number could be early. Re-measured with the symmetric probe (`--runs 7`, same
    simulator), the guest median moved from 185 to 211 ms while native stayed at 122 ms, and the
    host created the guest's first `Column` at 168 ms instead of 161. So the old probe favoured the
    guest by about 20 ms, a little more than one frame, and the gap to native is about +89 ms, not
    +63. Fidelity, the gate's criterion, is unchanged. The phone checkpoint should time both routes
    with this probe.
  - **On a phone:** `scripts/keliver-gateb-ios-device.sh` builds the same app for iosArm64, signs
    it with a development profile, and captures each sample in the app, because devicectl has no
    screenshot. It times both routes with this probe, plus an empty-cache guest series. Its method
    and status: [`GATE_B_RESULTS.md`](GATE_B_RESULTS.md), "Phone checkpoint (iOS)".

## 22. Gate B, part e: animation

Still prototype-only. Results and the timing comparison: [`GATE_B_RESULTS.md`](GATE_B_RESULTS.md).

- **Animated references (§10's proposal), built.** `animateFloatAsState`, `animateDpAsState` and
  `animateColorAsState` are hand-written in `keliver-compose-values` with Compose's signatures. They
  do not animate in the guest: they return a `State` whose value is the target, *tagged* so the
  stubs can recognise it. A `Float` or `Dp` cannot carry a reference (they are plain floats), so
  the tag is the target's bits plus a count (the count-th float away from zero; call sites sharing
  a target take 1, 2, 3…), and arithmetic on it gives an untagged literal (the rule §7 has for
  theme references). A `Color` puts the count in packing bits no component read uses. So a guest
  read is not the target: `==` fails (Colour too), `0f` reads as `Float.MIN_VALUE`, a negative
  target reads slightly more negative; docs/GATE_B_RESULTS.md lists the semantics and the read-log
  alternative, and `AnimatedReferencesTest` pins them. The guest keeps a table from tagged value to
  reference (id, spec, label); a call site's entry leaves the table when it leaves the composition.
  **Since MS4-20a (Q3: the read log), a guest read is the exact target:** the `State`'s getter
  logs the read, and each stub of an `animated` parameter matches its value against the reads of
  the same composition pass (one snapshot) by exact equality, last parameter first, and consumes
  the read; the stubs no longer call `untag`. The table, its counts and tagging's tests are gone;
  the wire is unchanged. docs/GATE_B_RESULTS.md ("Built (MS4-20a)") has the rules and the trade-off.
- **Which parameters accept one** is generator config (`gatea.json`'s `animated`: `alpha`,
  `size`, `width`, `height`, `padding(all)`, `background(color)`, `offset`, `rotate`, `scale`).
  For those, the generated stub sends the exact target and, before the element (when the value
  matches a read, since MS4-20a), an `ExtraAnimated(param, ref)` modifier (a hand-written extra, tag 500; at the end of a widget's own
  chain it names the widget's parameter). The generated renderer wraps that argument in the real
  `animate*AsState`, in a movable group keyed by the element's reference ids, so the host animates
  on its own frame clock, nothing crosses while it runs, and inserting a modifier ahead of it does
  not reset it. A host that predates `ExtraAnimated` ignores it (an unknown modifier) and renders
  the target without animation. **The lock:** no tag, name or parameter of an existing entry
  changes, but the behaviour of six existing entries does (`alpha`, both `size`, `width`, `height`,
  `padding(all)`, `background(color)`: their stubs may now send `ExtraAnimated`, their renderers
  wrap the argument). Each configured entry carries `"animated": true` in the lock. That is not a
  wire change (an old host degrades as above), so it does not raise the level; but
  `checkAppendOnly` refuses dropping it, so taking an entry off the list cannot be silent.
- **Specs, easings, transitions** are hand-written mirrors with codecs (§6): `tween`, `spring`,
  `snap`, the four standard easings and `CubicBezierEasing`; `EnterTransition`/`ExitTransition`
  (`fadeIn`, `scaleIn`, `expandIn`, `expandVertically`/`Horizontally`, `slideInVertically` and their
  exits) travel as the parts they were built from and are combined again with the real `+`. A
  generic Compose type (`FiniteAnimationSpec<IntSize>`) is a new mapping: the stub sends `.wire`
  and the renderer rebuilds the real spec for the parameter's type arguments. Not mirrored:
  `keyframes`, `repeatable`, `infiniteRepeatable`, custom `Easing` lambdas, transitions' lambda
  parameters (`initialOffsetY = { … }`), `finishedListener` (an `ERROR` overload).
- **Generated:** `AnimatedVisibility` (all three overloads: plain, `ColumnScope.` and `RowScope.`;
  a spec may now name an extension receiver, `AnimatedVisibility@ColumnScope(…)`, and a scoped
  overload's renderer calls the plain one with that overload's defaults, which is how Compose's
  overloads differ), `Modifier.animateContentSize` (both overloads), `offset`, `rotate`, `scale`.
  Lock level 5.
- **The guest-side alternative**, hand-written: `Animatable` (Float, Dp, Color in Oklab, as
  Compose's) with `animateTo`/`snapTo`/`stop`, driven by `withFrameNanos` on the guest's frame
  clock. Tween, spring (Compose's closed form) and snap. Each frame's value is a new property or
  modifier value: one change batch per frame.

## 23. MS4-12: foundation names that need no host state

- **Generated:** the `wrapContent*`, `required*` and `*In` sizing modifiers, `defaultMinSize`,
  `aspectRatio`, `width`/`height(IntrinsicSize)` (the enum is mirrored in `keliver-compose-values`),
  `selectable`, `selectableGroup`, `toggleable`, `triStateToggleable` (the mirrored
  `ToggleableState`, with Compose's `ToggleableState(Boolean)`), `focusable`, `FlowRow`,
  `FlowColumn` and `BasicText`. `role` and `interactionSource` are dropped (nullable modifier
  values and host state), as for `clickable`. The overloads with `interactionSource` and
  `indication` get the host-state message; `scrollable` and `scrollableArea` name MS4-15.
- **`toggleable`'s event** travels as a bare handle. Compose calls `onValueChange(!value)`, so the
  guest's lambda does too, keyed on that declaration alone: the generator refuses an event with an
  argument on any other modifier.
- **The stale-value window.** The lambda captures the `value` of the guest's last composition and
  every recomposition sends a fresh one. Compose behaves the same, but only within one frame. When
  the guest is busy (garbage collection, first load, a long frame) and two taps arrive before it
  recomposes, both send `!old` and the second tap is lost. A caller written `{ x = !x }` is immune.
  Sending the host's Boolean instead would be worse, because the host lags the guest. The
  same-source test pins this case.

## 24. MS4-05a: the generated same-source corpus

`CorpusEmit.kt` writes, for every entry of a product group's lock, same-source samples and a coverage
report. It runs inside the group's own generation (`--out-samples`, `--out-corpus-report`), so the
staleness guard (`checkComposeApi`) covers the samples and the report like any generated file.

- **The samples.** Per widget, modifier and `*Defaults` factory (a factory is the argument of the first
  widget that takes its type), an all-defaults call (the required parameters only) and an all-explicit
  call (a representative argument for every parameter that crosses, by the parameter's type and name from
  a hand-written table in `CorpusEmit.kt`, not from `TypeMap` or #312's index: each Color parameter its own
  colour, a content slot two coloured boxes and a `Text`, Scaffold's padding passed on, events with an empty
  lambda, a state class by its `remember` function). An explicit argument is never the parameter's default
  (the generator fails when it would be), and a required Boolean is the opposite of the defaults sample's.
  The oracle also checks that each explicit sample looks different from its defaults sample, and a
  host-fault canary (a renderer that drops `Text.color` or `Surface.contentColor`) must make it fail. Each host-owned state class without a widget in the lock is created
  by a sample of its own. Modifiers are drawn on a coloured box in their scope (`BoxScope`, `ColumnScope`,
  `RowScope`, the lazy item scopes). Every call is by name, so overloads cannot be mixed up.
- **Two copies of one text.** The guest copy's imports name `dev.keliver.compose.*`, the native copy's
  `androidx.compose.*`; the generator writes both from one text and its test checks that they differ in
  nothing else (the file's opt-in markers aside: the guest's API has no class for some of Compose's).
- **The oracle** (`CorpusTest`, in the same-source test set): each pair is rendered, native first and then
  the guest through the real protocol, after 40 frames of the test's clock each, so a finite animation has
  ended; 0 differing pixels. A difference goes into the test's known-differences list with its reason; the
  list may only shrink. A canary pits a native sample against another guest sample and expects a difference.
  It runs on the JVM on every pull request and on the iOS simulator in the nightly (`KELIVER_IOS_CORPUS`).
- **The coverage report** (`corpus.<group>.report.md`, SkipUI's per-API table format): one row per lock
  entry with its support level (full, partial, defaults only, none). A `none` row always says why; the
  generator's test fails on an entry that has neither a sample nor a reason. A declaration is exempted in
  the group's `corpus.exempt` (its spec and the reason). A declaration whose same-source samples are
  hand-written in another module's tests is listed in `corpus.coveredBy` (its spec, the test, the sample
  ids) and counts as covered; coil's two `AsyncImage` overloads are (MS4-05b: keliver-compose-coil-composeui's
  `CoilSameSourceTest`, with a fake image loader, which also checks the ids against the config).
- **Icons** (`icons-core`): one sample per allowlisted icon, drawn through a resolver the corpus writes
  from the same allowlist; the real `IconsCore` is the icon module's own tests.

## 25. MS4-16: Material 3, part 1

- **Generated:** `ElevatedButton`, `FilledTonalButton`; `FilledIconButton`, `FilledTonalIconButton`,
  `OutlinedIconButton`; `IconToggleButton` and the filled, filled-tonal and outlined toggle buttons;
  `ElevatedCard`, `OutlinedCard` (both overloads); `Surface` (selectable and toggleable overloads);
  `AssistChip`, `FilterChip`, `InputChip`, `SuggestionChip` and their elevated forms;
  `VerticalDivider`, `Badge`, `BadgedBox`, and the **indeterminate** `LinearProgressIndicator` and
  `CircularProgressIndicator`; and the floating action buttons `SmallFloatingActionButton`,
  `LargeFloatingActionButton` and both `ExtendedFloatingActionButton` overloads (the same shape as
  the already generated `FloatingActionButton`). `Text(String)`, `Button`, `TextButton`,
  `OutlinedButton`, `IconButton`, `Card`, `Surface`, `HorizontalDivider` and `ListItem` were already
  generated (MS4-09, MS4-39).
- **Not generated, and what a guest is told.** `Text(AnnotatedString, …, inlineContent, …)` is still
  the generic stub: it needs the `AnnotatedString` value type, which is MS4-49 (rich text), and the
  plain `Text(String)` is the generated one. `Divider` is Material 2's name: its stub (a `stubMessages`
  entry) says to use `HorizontalDivider` or `VerticalDivider`.
- **Determinate progress stays an error stub.** `progress = { … }` is a K12 per-frame lambda
  (MS4-51b). Compose 1.12's Material 3 hides the plain-`Float` overload (it is
  `@Deprecated(HIDDEN)` in favour of the lambda one), so there is no plain-value overload to
  generate. Both stubs carry one curated message (`stubMessages`, kind `notYet`) that names MS4-51b,
  `animateFloatAsState` (MS4-20) and the indeterminate indicators.
- **A default that calls a factory the guest cannot mirror is left to the host.** The chips' and
  `OutlinedIconToggleButton`'s `border` default is `XDefaults.xBorder(enabled[, selected])`. Those
  overloads' other parameters default to theme tokens (`AssistChipTokens.FlatOutlineColor.value`) that
  cannot be written in the guest, and `outlinedIconToggleButtonBorder` may return null. A call whose
  arguments no mirrored overload satisfies (every other parameter defaulted with a default the guest
  can write, a non-null result) makes the parameter a DROP, as `interactionSource` is: the host's
  default applies and a guest that passes `border` gets the error. `DefaultsMirror.resolve`
  does this check; the non-elevated chips and the toggle button lose `border` in the guest for now
  (the elevated chips default it to `null`, so they keep it). `ProgressIndicatorDefaults.*StrokeCap`
  cannot be written as a default in the guest (a `StrokeCap` mirror exists since MS4-49b, but no default is a snapshot of
  one), so `strokeCap` is dropped from the progress indicators and the error stubs say so.
- **A type only a deprecated overload returns is not mirrored.** `ChipBorder` (what the deprecated
  `assistChipBorder(borderColor, …)` overloads return; Compose replaced it by `BorderStroke?`) has no
  host converter and no use, so `DefaultsMirror` leaves those overloads out and no `ChipBorder` class
  exists in the values module. The rule is general in the code: a deprecated overload is left out when
  a non-deprecated overload of the same name returns another type.
- **A factory argument the guest did not send does not crash the host.** A mirrored factory parameter
  with no Compose default the host can write (such as `enabled` of `outlinedIconButtonBorder`) used to
  be `error("… not sent")`; it now runs the factory with a stand-in: `true` for a Boolean (`enabled`), so
  Compose's own factory still returns its value (a border). A parameter of another type with no default
  reports one mismatch (`reportMismatchOnce`) and the factory result is null (as for an unknown factory
  tag), which the border converter turns into no border.
- **The double-tap limit of §23 applies here too.** `IconToggleButton` and its filled, tonal and
  outlined forms, and `Surface(checked)`, send `!old` from the value the guest last composed with: two
  taps before the guest recomposes send the negation twice, and the second is lost (as in
  `toggleable`, MS4-12).
- **Lock:** `core.lock.json` is appended, no tag changed (the lock files are the record of the level).
- **Samples:** `M3Panel` and `M3PanelMore` (same-source pairs, 0 differing pixels) draw every generated
  widget of this PR except the determinate indicators; `M3PanelMore` includes an explicit
  `ButtonDefaults.elevatedButtonColors(containerColor = …)` call, the three other floating action
  buttons, and taps that reach the guest as `onCheckedChange(true)` for an icon toggle button and for
  `Surface(checked)`. `M3Progress` draws the indeterminate indicators with the clock paused. Google's
  material3 samples for these families join the ratchet with MS4-05b, and the corpus (§24)
  covers every entry of these families (core: 233 full, 10 partial, 1 none, after MS4-17's inputs; 403 samples with the icons, 398 equal). The
  five known differences: the four indeterminate progress indicator samples (an infinite animation, drawn
  in different clock phases by the native and the guest copy, which `M3Progress` pins equal with the clock
  paused) and #373's own `SwipeToDismissBoxState`. This row's Google-samples gate completes with MS4-05b.

## 26. MS4-17: Material 3, part 2 (inputs)

- **Generated:** `Checkbox`, `TriStateCheckbox`, `Switch`, `RadioButton`, `Slider(value, onValueChange, …)`,
  `TextField(state)` and `OutlinedTextField(state)` (on `TextFieldState`), the `String`-valued
  `TextField`/`OutlinedTextField` overloads, and `BasicTextField(state)` (the MS4-15 carry: it was an error stub).
  `onCheckedChange`, `onClick` and `onValueChange` are K11 events with one argument (no per-frame lambda, MS4-51).
  **A `Slider` draws the guest's `value`**, so on a device the thumb trails the finger by one guest round trip:
  Compose's `SliderState` fires `onValueChange` on every pointer move whose value differs from the (stale) one
  it is given, so each move that changes the value is one event (since 0.5.1 a guest that is behind handles the newest only, §57.1). The events stay in order, and
  `onValueChangeFinished` arrives after the last value. (A host that kept the thumb local, as the text fields
  below do, is MS4-17c's choice to make with the `valueRange` mirror.) `valueRange` is an error stub until MS4-17c
  (a `ClosedFloatingPointRange` does not cross), so the supported slider runs over `0f..1f`; scale in `onValueChange`.
- **The `String` text fields keep their text on the host (review H1).** Compose's `String` overload draws `value`
  and applies the next keystroke to what it draws, so a value that comes back a message later loses keystrokes
  (type `a` then `b` before the guest answers) and resets the IME's composing region. The new config key
  `reconcileStringValue` lists `TextField(value: String)`, `OutlinedTextField(value: String)` and
  `BasicTextField(value: String)`: their renderers call the `TextFieldValue` overload with `ReconciledText`
  (core-composeui's `TextValueReconciler.kt`, written once). The user's typing updates a local `TextFieldValue`
  (text, selection, composition) at once and each text change goes to the guest (`sent` counts them).
  **The guest acknowledges (review N1).** These three widgets carry one more property than Compose's parameters:
  `value.answered`, an `Int` (the schema's `valueAnswered`, lock tag appended at level 14, sent with `value`). The
  guest's generated wrapper counts the value-change events its handler has run in a state and passes the count, so
  the guest redraws, and the host learns the handler ran, even when it left the state as it was (a digits filter, a
  `take(5)` at the cap, `onValueChange = {}`). While `answered < sent` the guest has not handled the last keystroke:
  the local value is kept whatever the guest's `value` is (typing faster than a round trip loses nothing, an answer
  to an older keystroke does not undo a newer one; an uppercasing guest's text stays as typed, lowercase, until it has
  answered the last keystroke: no lost keystroke, but one round trip of the user's own case). Once `answered >= sent`
  the guest's `value` is its answer to the last keystroke: if it differs from the local text it is adopted (the
  filter's, the cap's, the uppercase, a reset), the composition dropped and the selection clamped, a caret at the end
  staying at the end; if it is equal the local value stays, composition included. There is no pending list. Compared
  with Compose, whose `String` field keeps the caret index when the value changes under it, a caret at the end moves
  to the end of the adopted text (review N9). **A field that leaves the host's composition and comes back** (a lazy
  list item scrolled out and in, a pager page) while the guest's widget stays starts counting `sent` from what the
  guest had already answered (review R1; `ReconciledTextTest` pins it, and `M3InputsTest` drops and restores the field in the host's composition
  over a live guest and checks the first keystroke after it is not reverted).
  **A change the guest makes while keystrokes are in flight** (a clear on send, a formatter, a rejected character) is applied
  together with what the user typed since (§45.2, "the chat case"), where they do not overlap; where they do, the user's text
  stays (limits there). A
  `TextFieldState` field needs none of this: the state lives on the host. **Wire change of this round:** the three `String` text fields' widgets (`TextField`, `OutlinedTextField`,
  `BasicTextField`, the `value: String` overloads) gain the property `valueAnswered: Int` (new tag, appended to their
  lock entries); nothing else on any wire changed. A guest built before it never sent it, which is why this is
  pre-freeze work (those guests are this branch's).
- **`TextFieldState` binds through the hand-written remote host.** The new config key
  `handWrittenRemoteObjects` makes a widget parameter of that class bind as a generated remote object does (the
  wire and a report event), and the renderer takes the real state from `handWrittenRemoteHost`
  (core-composeui's `FoundationRemote.kt`, MS4-15) instead of `GeneratedRemoteObjects.host`. So
  `TextFieldState` is not added to the shared `when` that links every generated state class (SIZE_OPTIONS);
  no class is generated.
- **`dropParams`** (new config key, `<declaration spec>#<parameter>`) leaves a defaulted parameter out of the
  guest's function: the renderer does not pass it, so Compose's default applies on the host. `TextField(state)`
  and `OutlinedTextField(state)` drop `labelPosition` (a type that is not mirrored) and `contentPadding`
  (its default reads `label` and `labelPosition` and calls two `PaddingValues` factories the guest cannot mirror).
  The guest's function does not have the parameter, so a call that passes one resolves to the full-signature error
  stub, whose message for it says the generated API leaves it to the host's default. A `dropParams` entry
  `<pkg>.<Owner>.<factory>#<parameter>` does the same for a `*Defaults` factory: `TextFieldDefaults.colors` and
  `OutlinedTextFieldDefaults.colors` drop `selectionColors` (a type with no mirror), so a text field's colours can be
  set; the text-selection colours cannot. A `dropParams`, `reconcileStringValue` or `handWrittenRemoteObjects`
  entry that matches nothing, or a class `handWrittenRemoteHost` has no branch for, or a hand-written class in a
  group with a base, fails the generation (`require`).
- **Error stubs type a parameter that cannot cross as `Any?`, and keep a default for every parameter Compose
  defaults** (`= TODO("unreachable")`, as the widget stubs). The default's text named an internal constant and a
  type with no mirror, which did not compile in the guest module, but with no default at all
  `TextFieldDefaults.colors(focusedContainerColor = …)` failed on 42 missing arguments instead of with the curated
  message (the chip-border stubs had lost the defaults they had). The unreleased 0.5.0 stubs' JVM and klib
  signatures changed with it.
- **Segmented buttons, `Slider(state)` and `RangeSlider` stay curated error stubs** (kind `notYet`, naming the
  follow-up). `SegmentedButton` is an extension of its row's scope (`SingleChoiceSegmentedButtonRowScope`), and the
  generator does not pass a scope receiver into an extension widget (the scoped-row widgets of §22 are called
  without a receiver): MS4-17b. `Slider(valueRange)` and `RangeSlider(value)` need a `ClosedFloatingPointRange<Float>`
  mirror: MS4-17c. `Slider(state)` and its `thumb`/`track` slots read a `SliderState` every drag frame (K7) and stay
  an error by design. The stub's message is matched by name, so it covers every `Slider` overload that is not
  generated and says which part is missing.
- **Text-field input options were not generated in this part (review M4); MS4-17d delivers them (§30).** As of this
  part: `keyboardOptions`,
  `lineLimits`, `onKeyboardAction` (`TextField(state)`, `OutlinedTextField(state)`, `BasicTextField(state)`) and
  `keyboardOptions`, `keyboardActions`, `visualTransformation` (the `String` overloads) do not cross. `KeyboardOptions`
  and `KeyboardActions` DO have G1 call records (`keliver-compose-calls`, `foundation/text/GeneratedCalls.kt`, which
  core-compose already depends on); `TextFieldLineLimits` has none, and `KeyboardActionHandler` is not carried as an
  event. What the generator lacks is **a call-record type as a widget parameter** (a record crosses today only as a
  `*Defaults` factory's result and as a value in a factory call), so a call that passes one of them is the
  full-signature error stub. MS4-17d starts from those records. **Without them a
  login form (a single line, an email keyboard, a password, an IME "Done") cannot be written**: a `TextField` left
  at the defaults is multi-line. `inputTransformation` and `outputTransformation` run synchronously on every
  keystroke, so they cannot cross (the guest answers a message later): the guest's own filter in `onValueChange`
  is the alternative, and they stay curated stubs.
- **The text fields stay in core (maintainer decision, 2026-12-04).** Almost every app needs text input, and the
  owner's size plan moves the pickers, dialogs and sheets to optional groups, not the text fields. Their tags are
  at core lock level 12, which `checkAppendOnly` refuses to remove, so a later move to a group would be an API
  break. **Size** (`scripts/keliver-compose-size.sh`, this part's whole addition against #377's `3e4670d14`: the
  inputs, the text stack, the hand-written host and the reconciler together, not the text fields alone): the Product
  route's arm64-v8a APK +131,237 B (dex +273,844 B), iOS Product executable stripped +1,394,920 B (as linked
  +2,046,232 B). Q11's budgets are measured against the whole product; the pickers, dialogs and sheets are where
  the size plan looks for its optional groups.
- **Checkbox and Switch double tap (review M6).** The host calls `onCheckedChange(!checked)` with the value the guest
  last composed with, so two taps before the guest recomposes send the same value twice (`true`, `true`) where
  Compose, whose state changes at once, ends `false`; with `toggleable` the caller form `{ x = !x }` is safe (§23),
  here the canonical `{ checked = it }` is not. The same limit as §23's and §25's toggle buttons;
  `M3InputsTest.twoTapsBeforeTheGuestRecomposesSendTheSameValueTwice` pins it.
- **A `Switch` cannot be styled yet (review N7).** `SwitchDefaults.colors(...)` with any argument is still an error
  stub: its defaults (`SwitchTokens.SelectedHandleColor.value` and the like) name token values that could not be
  read. `Switch(colors = …)` therefore takes only the default; the colours gap is MS4-17d's list (a 0.5.x row in docs/MS4_PLAN.md, with the `contentPadding` factories).
- **One state, two fields (review L4): FIXED by §32.1.** Each renderer made its own host state for a `TextFieldState` wire, so
  typing in one field did not show in the other. Both fields now have the one real state, as in Compose.
- **A `TextFieldState` edited while its field is hidden (review M2)** updates the guest's copy only (the
  command is not sent when no field is bound, `RemoteObject.isBound`), and the wire's `init` carries the text and
  selection into the host state of the field when it is shown again. The commands still queued from when the field
  was composed are dropped too (`cancelPending`, review N2): the new host state runs every queued command after it is
  made from `init`, and a stale `clearText` would overwrite the hidden edit.
- **Lock:** `core.lock.json` reaches level 14, appended (12 the inputs, 13 the `TextFieldDefaults.colors` and
  `OutlinedTextFieldDefaults.colors` factories, 14 the `valueAnswered` property of the three `String` fields; no tag
  changed).
- **Samples:** `M3InputsPanel` (a same-source pair, 0 differing pixels). `M3InputsTest` types into the real field
  on the JVM host: the edit reaches the guest's `TextFieldState` and comes back once, a second edit lands after the
  first, and a tap on a checkbox and a switch reaches the guest once. The emulator check is
  `scripts/keliver-typing-roundtrip-emulator.sh`; it cannot run until a host app draws the generated API (the
  reference app does after MS4-32), so it is **unverified** here.

## 27. MS4-11: app components (100+)

An app exports its own composable to guests by annotating it. The app's build generates a group for
it, as `keliver-compose-generator` generates `coil`: a Redwood schema, guest stubs, host renderers
that call the app's real function, editor metadata, and an append-only lock. Q8 and Q15 fix where:
a task of the existing `keliver-gradle-plugin` (`dev.keliver.app-components`), running the generator
under its own name (`dev.keliver:keliver-compose-generator`), with the lock in the app's repository.

```kotlin
@OptIn(ExperimentalKeliverAppComponentsApi::class)
@KeliverAppComponent
@Composable
fun SectionCard(title: String, modifier: Modifier = Modifier, content: @Composable () -> Unit) { … }
```

- **The annotation** is `dev.keliver.compose.annotations.KeliverAppComponent`, in a new small
  artifact, `keliver-compose-annotations` (common and wasm targets, no dependencies, as
  `keliver-bridge-annotations` is). Its retention is SOURCE, so it costs nothing at run time. It is
  Keliver's own API, so it needs the opt-in `@ExperimentalKeliverAppComponentsApi` (Q10).
- **How it is found: a source scan, plus the compiled class for the signature.** This follows the
  generator's input model (§1): binaries for signatures, sources for defaults. The plugin hands the
  generator every Kotlin source set of the module, by name (`commonMain`, `androidMain`, `jvmMain`,
  …), and the module's compiled JVM classes (`jvmJar`, with the JVM compile classpath, which already
  holds the Compose jars the app compiles against). The generator then:
  - finds every function annotated `@KeliverAppComponent` in any source set, with PSI, as
    `SourceReader` already reads Compose's sources. The name resolves through the file's imports: a
    same-named annotation from another package is not ours;
  - reads each one's parameters and types from the Kotlin metadata of the JVM classes (`ApiReader`,
    unchanged except that it also reads a directory). That gives types the compiler resolved, where a
    PSI-only reading would have to guess imports, same-package types and type aliases;
  - reads the defaults, KDoc and imports from the commonMain source (`SourceReader`, as for Compose).
  KSP was the third option, and it does not fit: it adds a compiler plugin to the app's build, has no
  place in the generator's input model, and runs once per target compilation. So it cannot see a
  declaration in another source set, and the refusal below needs to see those.
- **What is refused, with the reason printed** (`AppComponents.kt`; a generation writes nothing then):

| Case | Reason text (shortened) |
|---|---|
| Declared outside `commonMain` (`androidMain`, `jvmMain`, `iosMain`, …) | `<fq> is declared in <set> (<file>): an app component must be declared in commonMain, because the host renderers are common code that the Android host, the iOS host and the editor's wasm canvas all call` |
| Not `@Composable`, not public, has a receiver or type parameters, does not return `Unit` | names which rule it breaks, for example `an app component is a public top-level @Composable function returning Unit` |
| A parameter that cannot cross (an app type such as `User`, a `Painter`, a nullable slot of a kind the generator lacks) | `parameter 'user': a example.User cannot cross to the host …` (the generator's own drop message, §11). An app component may not drop a parameter, because the guest would lose part of the app's API without being told |
| Not in the JVM classes (the module has no `jvm()` target, or the class is out of date) | `<fq> is not in the module's compiled JVM classes: add a jvm() target …` |
| `drawingLayers` not a number written out (a constant's name, an expression), or outside 0..16 | `<fq>: @KeliverAppComponent(drawingLayers = LAYERS) is not a number written out: write the count itself (0 to 16) …` / `… is outside 0..16 …` |

- **Drawing layers** (round 8 of the host limits, `DEVICE_HOST.md`): `@KeliverAppComponent(drawingLayers = n)`
  says how many drawing layers the component's own body makes (clip, `graphicsLayer`, shadow, a Surface or Card,
  a scroll). The scan reads the literal from the source (the annotation has SOURCE retention), and the
  generator writes `@DrawingLayers(n)` on every component's schema class, so the host's protocol weighs it
  like Keliver's own members. Left out, it is **2**, never 0: a component that says nothing may nest layers.
  The app's lock records the count per entry (`drawingLayers`), and the append-only check refuses a raise
  (a released host would refuse a bundle that draws today) and allows a lower count. An entry written before
  the field existed takes the count on its next generation without a refusal: no released host weighed app
  components (0.4 has no tree limit).

- **The group is a based group** (§14, MS4-03), as `coil` is. Its `base` is core, so its renderers
  use core's applier, converters and widget runtime. It has widgets only, which is all an app
  component is. Each component gets one widget, with Compose's slot and event rules (§9; the modifier
  rides the chain as on every generated widget). Guest stubs follow the package rule (§4): the guest
  calls `dev.keliver.example.app.SectionCard`, and the native screen calls `example.app.SectionCard`,
  so one screen file differs only in its imports, as the same-source rule needs. Editor metadata
  (MS4-10) is written by the same emitter, so an app component reaches the palette with its kinds,
  defaults and slots.
- **The lock** (`keliver-app.lock.json` by default, in the app's repository) has the format of the
  product's locks (§3, MS4-06): widget tags from 1, parameter tags by position, a `since` per entry,
  and a level that grows by one with each append. It is append-only from its first generation. An
  app has no freeze tag: the first host built at a level is already its release. Two checks guard it:
  - a component that leaves the scan (deleted, unannotated, or its signature changed, which makes it
    a new key) is refused as **removed**, because old bundles still send its tag. To change a
    signature, the app keeps the old overload `@Deprecated(level = HIDDEN)` and annotated. That is
    Compose's own pattern, and the generator's hidden-overload rule (§3) keeps the old tag and calls
    the new function;
  - the lock is checked against the checked-in schema, which records every tag a second time. A
    lock edited by hand (a renumbered entry, or a lock deleted and regenerated from level 1) no
    longer matches, and the generation is refused before it can write sources that agree with the
    edited lock.
  `checkKeliverAppComponents` (a dependency of `check`) fails on either one, and on any checked-in
  file that differs from a fresh generation, as `checkComposeApi` does in this repository.
- **The app's root.** An app with components has its own root, generated by the same task from
  `Root.kt`. It lists Keliver's groups at **Keliver's tags** (core 10, and coil 17 if the app lists
  it), and the app's group at **100**. Tags below 100 stay Keliver's for its future groups (Redwood
  allows up to 2,000). Keliver's tags are kept so that a bundle built against `KeliverCompose`, with
  no app components, encodes the same on the app's root, which is its superset. The root's lock
  (`keliver-app-root.lock.json`) is append-only, as `root.lock.json` is (MS4-06). The generator
  refuses an app group below 100, and a Keliver group at any tag other than Keliver's. One app group
  per app for now. A second one would take 101, and the root's lock already allows that.
- **How the host registers it.** The app's root modules are ordinary Redwood generator modules
  (`-schema`, `-widget`, `-protocol-guest`, `-protocol-host`). The root has no widgets of its own, so
  its generated widget system takes each group's factory as nullable (MS4-03):
  `<AppRoot>WidgetSystem(<AppRoot> = …, KeliverComposeCore = ComposeUiKeliverComposeCoreWidgetFactory(),
  <AppGroup> = ComposeUi<AppGroup>WidgetFactory(), absentWidget = …)`. The guest composes through
  the app root's `ProtocolWidgetSystemFactory`. The host scaffolders write this wiring for an app with components
  (MS4-32 slice 3, §33.1).
- **After the review of #393** (fix round, 2026-12-05):
  - **Stale files are the group's own** (M1). Only a `Generated.kt` whose header says this entry wrote it
    for an app (the components' or the root's) is deleted or reported stale, so an adopter may point
    `guestDir` or `hostDir` at a module that holds other generated files.
  - **A type-only change keeps both overloads** (M2). Overloads that share a name and parameter names are
    told apart by typed specs (`name:Type`, only for the colliding ones). `price: Int` becoming
    `price: Long` keeps the old function annotated beside the new one, each with its own tag. The
    `@Deprecated(HIDDEN)` route stays for a new overload that only adds defaulted parameters: its renderer
    passes the old overload's values to the new function, which compiles only when the types are equal.
  - **A default may not name the app's own declarations** (M4). The stubs copy a default expression into
    the guest (which has no such name) and the renderer into the host module (which cannot see a private
    or internal one). Such a default is refused with the reason; a literal or a Compose value
    (`MaterialTheme.colorScheme.primary`, `Color.Red`) is fine. The host module therefore depends on what
    the app's defaults name (Material 3, here). An app host module also calls core's value converters
    (`Color`, `Dp`, `Shape`, `TextStyle`, …), which are now public behind `@RedwoodCodegenApi`, as coil's are.
  - **Defaults start from names the guest has** (verify of #393, F2 and F3). Each root identifier of a
    default expression (not one after a `.`, so `MaterialTheme.shapes.medium` is not confused with an app
    `medium`) must be an earlier parameter, a Kotlin builtin, or resolve to `kotlin.*` or `androidx.compose.*`
    by an explicit import, or by wildcard imports that are all Compose or Kotlin. A declaration of another
    module of the app (a design system's `AppSpacing.medium`) is refused by name. The rule is conservative:
    a name with no import beside a non-Compose wildcard import is refused too.
  - **`HIDDEN` needs equal types** (F1): a hidden overload whose visible successor changes the type of a
    shared parameter is refused (its renderer would pass one type to the other); keep it as a plain overload.
  - **A missing lock is refused when the group exists** (L1): the root lock lists the group, or one of its
    generated files is on disk. Starting again at level 1 would give old bundles' tags to new widgets.
  - The fixture's `ProductRow` covers an event, a nullable parameter and an expression default in the same-source test.
- **Hooks left for later rows.**
  - MS4-23 writes `keliver.compose` from the guest's generated level constants. The app group's level
    is the `level` in its lock, but the manifest is built in the guest module, a different project from
    the one that owns the lock, and reading another project's file is cross-project access. So the
    generation should also write the level as a constant into the generated guest stubs (the mechanism
    MS4-23 builds for core), and the manifest step reads that. Not built here (review of #393, L2).
  - MS4-31 compiles its recipes (`RefreshableLazyColumn`, `StyledText`, …) as app components: a
    recipe is a commonMain composable with this annotation, in the app or in a module the tool writes.
  - MS4-34's `llms.txt` reads the editor metadata, which an app group writes in the same format.
- **Not in this row:**
  - **Publishing the generator** (MS4-54, gated by C2). Q15 keeps its name, but the build's
    `publishing()` turns on explicit-API mode and an API dump, and the generator declares almost
    nothing `internal`. Built by MS4-54 as the review's smaller path: build-support's `toolPublishing()`
    (POM, sources, javadoc, signing and the BOM entry as `publishing()`, but no explicit API and no
    dump: the generator is reached only through `javaexec`), which `keliver-compose-generator` opts
    into. The plugin resolves it with `redwoodDependency` (`dev.keliver:keliver-compose-generator:<plugin
    version>` outside this repository, the project inside it under `dev.keliver.internal`).
    `AppComponentsPublishedToolTest` (keliver-gradle-plugin) publishes it to the build's local repository and runs
    `checkKeliverAppComponents` on a copy of the fixture against it. Nothing is released until the 0.5.0
    candidate publishes it.
  - An app module with no `jvm()` target. Reading Android's compiled classes instead is a follow-up.
  - More than one app group.
  - The editor canvas (wasm): the components module and the host module would also need a `wasmJs`
    target, which neither the plugin nor the fixture has.
  - A device render of the fixture on Android and iOS. The fixture's same-source test runs on the
    JVM, as `SameSourceTest` does, and its modules build for the JVM (and JS for the guest's), not
    for Android or iOS.

## 28. MS4-20b: the animation family

What MS4-20b generates, what is an error stub and why, and who owns each value (MS4-20a, §22, built the read log;
this is the part of MS4-20's row that needs no new host mechanism. `AnimatedContent`, `Crossfade` and
`animateItem`'s specs are MS4-20c, MS4_PLAN.md).

- **Specs, as data (built).** `keyframes { durationMillis; delayMillis; v at t [using easing]; v atFraction f }`,
  `repeatable`, `infiniteRepeatable`, `RepeatMode`, `StartOffset` and `StartOffsetType` are hand-written mirrors like
  `tween` (AnimationSpec.kt). They travel inside `AnimationSpecWire` as `{"keyframes":[duration,delay,[[0|1,pos,value,easing?]…]]}`,
  `{"repeat":[n,inner,mode,offset,type]}` and `{"infinite":[inner,mode,offset,type]}`, and the host rebuilds the real
  spec (`composeSpec`). A keyframe value travels by its type (a number for `Float` and `Dp`, `[x,y]` for `IntSize` and
  `IntOffset`, the bits as a string for `Color`; a theme colour is an error at the call). `InfiniteRepeatableSpec` is an
  `AnimationSpec`, not a finite one, so `fadeIn(animationSpec = infiniteRepeatable(…))` does not compile, as in Compose.
  `Animatable` on the guest's clock still runs only tween, spring and snap (its error names them).
  **Compatibility (L5):** the new keys are additive inside a JSON value that already travels whole: no tag, no lock
  entry, and no host feature. A host built before them throws `unknown animation spec` on `keyframes`, `repeat` or
  `infinite`. No 0.5.0 host exists yet, so this is not gated; a spec kind added AFTER 0.5.0 needs a host feature
  (D2). **Q10 (L7):** the Keliver-only public additions (`AnimatedRef.infiniteTo`, `AnimatedRef.transition` (MS4-20e),
  `DecodedSpec.Keyframe`, `Keyframes`, `Repeatable`, `Infinite`) are marked `@KeliverGeneratedApi`, as the types they sit
  beside are (§45.4).
- **`updateTransition` (built).** A guest `Transition<S>` holds the target the guest passed and the one before it.
  `animateFloat`, `animateDp` and `animateColor` return the State an `animate*AsState` returns: the exact value for the
  target, through the read log, with a reference carrying the spec `transitionSpec` gave for the segment and the
  transition's id (`"tr":<id>`, MS4-20e). The host runs the value where it is used, as Compose's `Transition` runs it
  (below), so a transition's values are read, matched, audited and kept across a child's own recomposition exactly as
  §22's. The segment is Compose's (previous target to the new target):
  `aSegmentDependentSpringSpecRetargetedMidFlightMatchesNative` retargets A to B to C with a `transitionSpec` that
  branches on `initialState` and gets 0 differing pixels.
- **`rememberInfiniteTransition` (built, Float and Color).** `animateFloat(initial, target, infiniteRepeatable(…))`
  returns `initial` (what Compose's value is at time zero) through the log, and the reference carries `infiniteTo`
  (the other end); the host runs the real infinite transition. `animateValue` (Dp, IntOffset…) stays an error stub. The
  call's `label` does not reach the host (N5).
- **Error stubs (curated, not silent).** `Transition.currentState`, `isRunning`, `playTimeNanos`,
  `createChildTransition`: DeprecationLevel.ERROR with a message (the host owns them; nothing reports them).
  `AnimatedContent` and `Crossfade`: the generator's K5 error stub, whose message names MS4-20c and the alternatives
  (`AnimatedVisibility` per state, an alpha per state). `animateItem`'s spec overload stays dropped (a nullable spec
  with a non-null default needs a wire marker the generator lacks, §5): MS4-20c.

### A value retargeted while it is moving (MS4-20e: matches native)

#387 shipped this as its one accepted divergence (a non-spring spec retargeted mid-flight kept its spec on the host,
so the whole box differed from 96 to 400 ms after such a change). MS4-20e removed it; what follows is what Compose
does, what the host now does, and the one case that still differs.

**What Compose's `Transition` does** (read from `Transition.kt` of animation-core 1.12.2, `TransitionAnimationState`):
when a value's target changes while that value is still running (`!isFinished`), `updateAnimation` replaces its new
spec with `interruptionSpec` unless the new spec is a `SpringSpec`. `interruptionSpec` is `spring` with the type's
entry in `VisibilityThresholdMap` (Float 0.01, Dp 0.1; a Color's converter has no entry, so plain `spring()`). The new
animation starts from the last frame's value with the last frame's velocity VECTOR, and is `delayed` by the
transition's play time, so it starts at the LAST frame's time (at the next frame it is already a frame in). After a
value settles its velocity is kept (a linear tween ends at full speed), and the next segment starts with it.
`animate*AsState` differs in all of these: it keeps the spec; `Animatable.animateTo` passes the velocity as a `T` (a
Color's converter clamps it); and a settled `Animatable` has reset its velocity.

**What the host does (built).** The guest marks a reference of `updateTransition(…).animate*` with its transition's id
(`AnimatedRef.transition`, wire `"tr":<id>`, absent otherwise; `animate*AsState` and the infinite transition do not
send it). For a marked Float, Dp or Color the host runs `animateTransitionValue` (Animation.kt, core and gatea) in
place of `animate*AsState`: one `AnimationState`, its targets fed as `animateValueAsState` feeds them (a SideEffect
into a conflated channel), each new target animated by `AnimationState.animateTo` with the interruption spring when
the state is running and the new spec is not a spring, and `sequentialAnimation` (start at the state's last frame
time) when it is running. `AnimationState` carries the velocity as the vector, keeps it after the value settles, and
cancelling a run leaves its value, velocity and last frame time as they were, which is the transition's arithmetic with
Compose's own frame code. Unmarked references run the real `animate*AsState` as before. A parameter whose reference
switches between a transition's and another kind changes branch and starts again at its target, as one that switches
to an infinite transition does (only the log's false-positive matching can do it).

**Results** (`AnimationFamilyTest`, JVM and iOS simulator; a differing-pixel count says how much of the box differs,
about 9,100 px being the whole 96 dp box, and the largest per-channel difference, 0 to 255, how much):

- The two #387 pins are now equality tests, 0 px at 16, 96, 192 and 400 ms after the change and at rest:
  `aTweenRetargetedMidFlightMatchesNative` (A to B to C) and `aTargetChangedBackMidFlightMatchesNative` (A to B to A).
  With the host's transition path turned off they fail with 9,124 / 9,126 / 9,126 px at 96 / 192 / 400 ms.
- `aDpAndColorTweenRetargetedMidFlightMatchesNative`: a transition's Dp and Color, 0 px. A first host version that ran
  an `Animatable` differed at 96 ms by 48 px (anti-aliased corner pixels, less than 1 of 255 in the colour): the
  Color's velocity clamped through `Animatable`'s `T`. `AnimationState` keeps the vector, and the frame agrees.
- `aSpringAfterASettledTweenMatchesNative`: a tween that settled, then a spring segment: 0 px. The old host (rest
  velocity) differed by the whole box at 96, 192 and 400 ms; this was a second, unnoticed divergence of #387's host.
- `anAnimateAsStateRetargetedMidFlightKeepsItsSpecLikeNative`: `animateFloatAsState` (not a transition) with a tween,
  retargeted mid-flight: no `"tr"` on the wire and 0 px against native `animateFloatAsState`, which keeps its tween.
- Unchanged and still 0 px: test (c) `aSegmentDependentSpringSpecRetargetedMidFlightMatchesNative` (two different
  springs, kept on interruption), `theDefaultSpringRetargetedMidFlightMatchesNative`,
  `aTargetChangedBackAfterTheAnimationSettledMatchesNative` (a change after settling), and
  `twoTargetChangesInOneGuestRoundTripCollapseLikeNative`.

**The 96 ms residual, settled.** #387's mechanism test (native transition against a native `Animatable` that switches
to a spring) differed at 96 ms only, 19 of 255. It was that model's start, not a second Compose mechanism: the model ran
each target in `LaunchedEffect(step)`, and changing the key cancels the running `animateTo` before the new body reads
anything; Animatable's cancellation (`endAnimation`) resets the velocity and the last frame time, so its spring started
from rest a frame late. The same rule started as `animateValueAsState` starts it (a `launch` from a loop already
running, so `animateTo` reads the velocity and the last frame time before it cancels the old run) agrees at every
frame: `aNativeTransitionIsAnAnimatableThatSwitchesToASpringOnInterruption` is now an equality test, and
`theInterruptionSpringStartedByALaunchedEffectDiffersAt96MsOnly` keeps #387's model and pins its residual with this
cause (it reproduces 9,124 px, 19 of 255, at 96 ms only). The control,
`nativeTransitionAndNativeAnimateAsStateDifferOnAMidFlightRetarget`, still shows native `animateFloatAsState` differing
from a native transition.

**Scope.** What decides is the spec of the NEW segment: a spring-to-tween change is switched to the spring, a
tween-to-spring one keeps its spring. Only `tween` is tested; `keyframes`, `repeatable` and `snap` (with a delay)
follow from the same rule (they are not `SpringSpec`s). No corpus sample covers it, so the corpus known-differences
list is unchanged.

**What still differs, two cases, both for one host-only fix** (a per-GUEST registry of transitions keyed by the
reference's `"tr"` id, one per guest because two guests both count ids from 1, ROADMAP item 25).

**U47: a running value whose OWN target is unchanged is not re-created on a state change** (the review of #402's M1).
Compose's `Transition.updateTarget` calls `_animations.fastForEach { it.resetAnimation() }` on every target-STATE change
(Transition.kt 1335 in animation-core 1.12.2), which sets `resetSnapValue = ResetNoSnap` (1636-1637); `updateTargetValue`
returns early only when `resetSnapValue == NoReset` (1710-1716), so a value whose own target is unchanged is re-created,
with `isInterrupted = !isFinished` (1728): while it runs and its spec is not a spring, it becomes the interruption spring
toward the same target (and a settled value keeps its end velocity into a spring). The host runs each value on its own and
sees only its value's target. A transition where alpha is the same in B and C (a common button pattern), A to B and then
to C mid-tween: `aNativeTransitionRecreatesAValueWhoseTargetIsUnchanged` (native against native, alpha on its own) differs
at 96 and 192 ms (the largest channel difference 34 and 28 of 255), and `aRunningValueWhoseTargetIsUnchangedKeepsItsTweenOnTheHost`
pins the host's side (the guest against native: the same frames, 9,124 px at 96 and 192 ms; 0 at 16 ms, 400 ms and rest).
The guest now sends the transition's target-state counter on each value's reference (`AnimatedRef.segment`, wire `"seg":<n>`,
only when non-zero; the host decodes it and ignores it), so the fix needs no wire change. KNOWN_BUGS U47.

**U46: a settled value retargeted while ANOTHER value of its transition still runs.** Compose's
transition is still running, so it starts the settled value's new animation `delayed` by its play time (at the last
frame's time); the host runs each value on its own and starts a settled one at the next frame. The host is one frame
late for that value's new animation: `aSettledValueRetargetedWhileItsTransitionStillRunsIsOneFrameLateOnTheHost`
(alpha `tween(100)` settled, colour `tween(400)` running, retargeted at 160 ms) differs at 96 ms only, the whole box,
17 of 255, which is one 16 ms frame of the 100 ms tween over 0.4 of alpha (0.4 × 16 / 100 × 255 ≈ 16); every other
frame agrees. Fixing it needs the values of one transition to share a running state on the host; the reference already
carries the transition's id for that, so a fix is host-only. Not built (owner's call; it needs values in different
host widgets to share state). KNOWN_BUGS U46. A second interruption while the interruption spring runs (A to B to C to B)
matches: `aSecondInterruptionWhileTheInterruptionSpringRunsMatchesNative`.

### Who owns each value (the round-trip check)

| Value | Compose | Keliver | Pinned by |
|---|---|---|---|
| `transition.targetState` | what the composition passed | the same: the guest's own, exact | `AnimationFamilyTest` (the guest's lambda sees the target) |
| `transition.currentState`, `isRunning`, `playTimeNanos` | the settled state, running flag, play time: they change as the animation runs | host-owned and not reported: **error stubs** | the stubs' deprecation |
| `segment.initialState`, `targetState` | previous target to new target | the same | `aSegmentDependentSpringSpecRetargetedMidFlightMatchesNative` (0 px) |
| two target changes within one guest round trip | the composition sees the last | the guest is not pumped between the two: it sends only the last target | `twoTargetChangesInOneGuestRoundTripCollapseLikeNative` |
| target changed mid-animation, spring spec | the spring is kept | the same (`animateTo`) | `aSegmentDependentSpringSpecRetargetedMidFlightMatchesNative` (the proof: two different springs, 0 px); `theDefaultSpringRetargetedMidFlightMatchesNative` (the default spring, retargeted at 64 ms while it is mid-way, 0 px; it cannot tell kept from replaced by an equal spring) |
| target changed mid-animation (or during its delay), non-spring spec (A to B to A, or a third state) | the new segment's non-spring spec becomes `interruptionSpec`, started at the last frame with the velocity vector | **matches native** (MS4-20e): the host, seeing `"tr"`, does the same; 0 px at every frame, Float, Dp and Color | `aTweenRetargetedMidFlightMatchesNative`, `aTargetChangedBackMidFlightMatchesNative`, `aDpAndColorTweenRetargetedMidFlightMatchesNative`; the mechanism tests |
| target changed after the animation settled | animates | animates | `aTargetChangedBackAfterTheAnimationSettledMatchesNative` |
| a spring segment after a settled tween | starts with the tween's last velocity | the same (MS4-20e; the host's `animate*AsState` started from rest before) | `aSpringAfterASettledTweenMatchesNative` |
| a running value whose own target is unchanged, when the transition's state changes | re-created (the interruption spring, toward the same target) | **known difference (U47)**: keeps its tween; the host never sees the state change (it sends `"seg"` for the later fix) | `aNativeTransitionRecreatesAValueWhoseTargetIsUnchanged`, `aRunningValueWhoseTargetIsUnchangedKeepsItsTweenOnTheHost` |
| a settled value retargeted while another value of its transition still runs | starts at the last frame (`delayed` by the play time) | **known difference (U46)**: starts at the next frame, one frame late; the 96 ms frame differs, 17 of 255 | `aSettledValueRetargetedWhileItsTransitionStillRunsIsOneFrameLateOnTheHost` |
| `animate*AsState` (not a transition) retargeted mid-animation | keeps its spec | the same: no `"tr"`, the real `animate*AsState` | `anAnimateAsStateRetargetedMidFlightKeepsItsSpecLikeNative` |
| a transition value read, kept, used in a later pass | the live animated value | a missing animation (read log); reported when read in a composition pass | `aTransitionValueReadInASideEffectAndKeptDoesNotAnimate` |
| a transition value in arithmetic | animates | plain target; reported by the audit | `aTransitionValueInArithmeticIsReported` |
| an infinite transition's value read by the guest | the live value | `initial` for ever (host-owned, does not cross); arithmetic on it is reported | `anInfiniteTransitionValueInArithmeticIsReported` |
| an infinite transition started late (a guest restart is a new composition on the host) | starts when its composition does | the host's group is new, so it starts from `initial` | `anInfiniteTransitionMountedLateStartsFromItsInitialValues` (L4: it mounts late, it does not restart a guest) |
| `AnimatedContent`'s content keyed by a state that changes again before the host finishes | Compose keeps both outgoing contents | not built (error stub, MS4-20c) | none yet |

### Pixel coverage (M2)

`AnimationFamilyTest` compares native and guest frame by frame with the test's clock stopped, on JVM and the iOS
simulator, with 0 differing pixels and 0 change batches while the host animates: `transition` (float and colour),
`animateDp`, a transition with the default spring, a segment-dependent spring spec, keyframes (plain; with a delay,
an `atFraction` entry and a FastOutSlowIn entry easing; `Dp` and `Color` values), `repeatable` (Restart; Reverse with
a tween delay and a FastForward `StartOffset`) and infinite transitions (Reverse; with a Delay `StartOffset`); since
MS4-20e also a transition's tween retargeted mid-flight (Float A to B to C and A to B to A; Dp and Color), a spring
segment after a settled tween, and `animateFloatAsState` retargeted mid-flight.

**A finding, bisected, not from this PR:** a rounded box drawn with no layer
(`Modifier.size(48.dp).background(color, RoundedCornerShape(12.dp))`, no `alpha`) differs by 3 pixels (largest channel
difference 8 of 255) between native and guest. The bisect (`aStaticRoundedBoxWithoutALayerDiffersByThreePixels` and
`aRoundedBoxSizedByAnAnimatedDpAtRestDiffersByTheSameThreePixels`): a STATIC box with no animation at all differs by
the same 3 pixels, and so does one sized by an animated `Dp` at rest. So animation is not the cause, and nothing in
this PR touches background, shape or size; the corpus's static rounded backgrounds pass at other sizes. It is
recorded in docs/KNOWN_BUGS.md. The two Dp panels keep a constant `alpha(0.9f)` (a layer draws both the same), each
with a comment saying why, and the two bisect tests fail when the difference is fixed, which is the signal to remove
the alpha.

## 29. MS4-18: Material 3, part 3 (containers, navigation; the pickers and overlays groups)

(§27 and §28 are MS4-11's and MS4-20b's.)

- **How an optional group's widget reaches its `*Defaults` members (`factoriesOf`).** A group with a base
  (`material3-pickers`, `material3-overlays`; SIZE_OPTIONS step 3) has widgets only: the `*Defaults` factories its
  widgets' defaults name are the values owner's (core's) — one guest stub in keliver-compose-values, one host replay
  in core-composeui, one tag in `core.lock.json` — and the group names them through `--factories-lock`. Core used to
  derive factories only from the widgets it lists in `declarations` and `moved`, so `DatePicker`
  (`DatePickerDefaults.colors`, `dateFormatter`), `ModalBottomSheet` (`BottomSheetDefaults`) and `AlertDialog`
  (`AlertDialogDefaults`) were refused in their groups. The core config list **`factoriesOf`** names those widgets by
  their spec, exactly as the group lists them. Core resolves their parameters' defaults as it does a moved widget's (the
  `moved` loop in `Main.kt`, generalised), so it writes:
  - the factories they name and the factories' own defaults (guest stubs, host replay, lock entries appended to core's
    lock; the group's lock gets none);
  - the references they name (`AlertDialogDefaults.containerColor`: the guest's member, and the host's by-name
    `defaultsColor`/`defaultsShape` branch that the group's renderer reaches through core's converters);
  - a **public** converter (`@RedwoodCodegenApi`) for every factory-made type such a widget (or a moved one) takes,
    since the group's renderer calls it. `publicConverters` stays for a type listed by hand; the derived set is
    `Config.publicConverterTypes`.
  The widget itself is not core's: no schema entry, no lock entry.
- **Core's corpus exempts each such factory, with its reason.** A factory no core widget takes is sampled in the
  group's corpus (`GeneratedCorpus<Suffix>.kt`, as `TimePickerDefaults.colors` is with `TimeInput`). Core's generation
  fails when a factory whose type only a `factoriesOf` or moved widget takes has no `corpus.exempt` entry: the report's
  `none` row must say where it is sampled, never "no generated widget takes it" by default.
- **Checks.** `factoriesOf` is the values owner's (a config with a base is refused), never lists core's own or a moved
  widget, nor one twice; a group that names a factory core's lock lacks is refused with a message naming `factoriesOf`;
  and the checked-in configs are cross-checked: each `factoriesOf` entry is declared by exactly one optional group
  (`FactoriesOfTest`). A reference the owner did not write is not refused by the group's generation, but the group's
  guest module then fails to compile on the unresolved `XDefaults.member` (the guest object is the owner's).
- **Order.** Core is generated before its groups (`generateComposeApi` already runs them in that order), so a new
  `factoriesOf` entry and the group's widget land in one regeneration. Core skips, in its generic error stubs, the names
  its sibling groups' guests declare, which it reads from disk, so after a group gains widgets a second regeneration
  reaches the fixed point.
- **A based group shares core's guest package (`--base-guest`).** The pickers' and overlays' guests write into
  `dev.keliver.compose.material3`, where core and values already declare the scopes, placeholders and error stubs.
  `generateComposeApi` passes every based group (coil included) core's guest roots (core-compose and values). The
  generator reads the names they declare, and a based group then:
  - writes no scope interface and no placeholder in Compose's mirror space (`androidx.compose.*`). A placeholder
    of the group's own library stays (coil's `AsyncImagePainter`).
  - implements a slot's receiver scope in a file-private object of its own (`ColumnScopeInstancePickers`), because
    core's `ColumnScopeInstance` is internal.
  - types an error stub's parameter as `Any?` when the base has no usable declaration for it. That covers a type the
    base lacks (`DialogProperties`) and one it declares only as an error stub (`@KeliverErrorStub`, deprecated at ERROR
    level: `ModalBottomSheetProperties`, `BottomSheetScaffoldState`, `DpOffset`), which a signature cannot name.
  - seeds its opaque types from the base's factory-made classes (`baseFactoryMadeTypes`: the
    `class X(call: DefaultsCall) : DefaultsValue(call)` declarations in values). This lets the group plan a factory call
    whose argument is one (`DatePickerDefaults.colors(…, dateTextFieldColors: TextFieldColors)`) exactly as the owner
    did. Production runs each group in its own JVM, so nothing else seeds them there.
  - reaches core's host helpers that are not converters (`ProvideHostPadding`, `ReportHostPadding`, the `ScrollState`
    and `BorderStroke` converters) through `@RedwoodCodegenApi public` declarations, so no API dump changes.
- **What the pickers family needed of the generator.**
  - A `*Defaults` function that returns Unit draws (`DatePickerDefaults.DatePickerTitle`). It is an error stub
    ("a composable that draws, not a value"), not a factory of `kotlin.Unit`.
  - A slot whose default the guest cannot write (`DatePicker`'s `title = { DatePickerDefaults.DatePickerTitle(…) }`)
    was dropped: the generated function had no such parameter, the host drew Compose's default, and passing one was the
    error stub with the reason. MS4-08's presence split carries it now (§5.1).
  - A factory default that names a member of its own owner (`yearSelectionSkeleton = YearMonthSkeleton`) is
    snapshotted (`"yMMMM"`), as a non-public token is.
  - Corpus: a factory call equal to the default is left out of the explicit sample (`colors = SwitchDefaults.colors()`),
    a `*Skeleton` string is a valid pattern, and an Int named `*Index` is 0 (a tab row's indicator reads the selected
    tab's position).
- **The corpus captures the whole scene.** A dialog, a sheet or a menu opens a layer of the scene placed in the window,
  not inside the slot's node. CorpusTest therefore runs in a window the size of the slot (360 × 640 at density 1) and
  captures the whole scene; a sample without an overlay gives the slot's picture as before. The guest's box fills the
  slot, as the slot does for the native sample, so a popup (`DropdownMenu`) anchors in the same layout.
- **Not in this slice, and why.**
  - Tooltips (`TooltipBox`, `PlainTooltip`, `RichTooltip`) and `NavigationBarItem` are extensions of a scope
    (`TooltipScope`, NavigationBar's `RowScope`). The host passes a parent's scope only to modifiers (`applyScoped`),
    not into a widget's renderer, so they wait for MS4-17b with `SegmentedButton`. `NavigationBarItem`'s error stub
    says so.
  - `ExposedDropdownMenuBox` needs its scope too (MS4-17b).
  - `TopAppBarScrollBehavior` stays excluded (Gate B part b, nested scrolling): the app bars take no `scrollBehavior`
    yet, so the collapse-on-scroll gate is open.
  - What did not cross here crosses since: the window properties and `WindowInsets` (§55, level 6), `SearchBarColors`,
    `BottomSheetScaffold`'s `scaffoldState` and `DropdownMenu`'s `offset` (§58, which lists what the overlay widgets still lack).

## 30. MS4-17d: call records as a widget's own parameter (text-field input options)

Before this, a G1 call record (MS4-42, `keliver-compose-calls`) crossed only as a `*Defaults` factory's result and as
a value inside another record; a widget's own parameter of a recorded type (`TextField(keyboardOptions = …)`) was a
dropped parameter, so a login form (an email keyboard, a password, an IME "Done") could not be written.

- **Config.** `values.json`'s `widgetAliases` lists the mirrored types a widget takes, with the types their producers
  take (`KeyboardOptions` with `KeyboardType`, `ImeAction`, `KeyboardCapitalization`; `VisualTransformation` with
  `PasswordVisualTransformation`). A group's `callRecordTypes` (core: `KeyboardOptions`, `VisualTransformation`)
  lists the ones its widgets' parameters take; each must be aliased (the generation fails otherwise), and a group
  with a base may list none (the host helper is core's runtime). The same holds for the IME-action bindings below
  (`actionBinding`): a based group's widget that takes one is refused by the generator.
- **The guest's names.** The mirrors live in `dev.keliver.calls.*`; the widget API is Compose's names under
  `dev.keliver` (§4, so a same-source screen differs only in its imports). The values run writes, beside the mirrors,
  `GeneratedCallAliases.kt` in each widget-API package: a typealias per listed type (members and companion constants
  come with it: `ImeAction.Done`, `copy`) and a forwarding function per constructor and top-level producer, with the
  mirror's parameters (`KeyboardOptions(imeAction = …)`, `PasswordVisualTransformation()`). They replace the
  placeholder classes the group run wrote for those names; the group run reads them (`--calls-guest`) so its error
  stubs and placeholders never declare an aliased name, and runs after the values run. `PasswordVisualTransformation`
  has no `mask` (a `Char` does not cross in a record yet): `PasswordVisualTransformation('*')` is an error overload
  that says so; `SecureTextField` waits for the same (MS4-17d's 0.5.x row).
- **The wire.** One hand-written class for every call-record parameter, `CallRecordWire` (keliver-compose-values):
  the record's JSON exactly as the mirror built it (`{"call":<values lock tag>,"args":{…}}`). The schema names this
  class, not the mirror, so neither the widget module nor a host links the mirrors. The parameter is case 3 of §5: the
  guest sends `null` when the value equals Compose's default expression evaluated in the guest
  (`KeyboardOptions.Default`, `VisualTransformation.None`), else `callRecordWire(value)`.
- **The host.** The renderer's local is `(p_x as CallRecordWire?)?.replayAs<T>() ?: <Compose's default>`:
  `replayAs` (core-composeui's `CallRecordParams.kt`) runs the generated `GeneratedReplay` once per distinct record
  (`remember`) and returns null, with a mismatch reported once, for a record this host cannot make (a producer a newer
  guest knows, or a value of another type). Compose's default then applies, as for an unknown `*Defaults` factory. It
  is all or nothing: one argument newer than the host drops the whole record to the default.
  `TextFieldOptionsTest.anUnknownOrWrongTypeRecordRendersComposesDefaultAndReportsOnce` pins both cases (an unknown
  producer tag and a record that makes another type: no value, so Compose's default, and one report each across
  recompositions).
- **Compatibility and MS4-23.** An old guest sends no record and the host uses Compose's default; a new guest on an
  older host is MS4-04's path (the unknown properties are reported and dropped) and MS4-23 refuses the bundle on the
  core level. **A record parameter also depends on the VALUES lock level**: the record names producer tags of
  `values.lock.json` (200, 201, 641), which the core group's level does not capture, so MS4-23's manifest must carry
  the values level (it matters for `*Defaults` arguments the same way). The MS4-23 row says so.
- **Not generated.** A call record as a modifier's parameter, as a nullable widget parameter, or as a `*Defaults`
  factory's argument: dropped or an error stub with a message naming this section. (A guest's own
  `VisualTransformation`, card or phone formatting, was not supported here either; since §59 it is.)
- **IME-action handlers are bound, not recorded (`keyboardActions`).** A handler is guest code, so it cannot ride in a
  record. `TypeMap.actionBinding` makes the parameter a binding, as a remote object's state is (MS4-43): the guest's
  stub binds the value (`rememberKeyboardActionsBinding`, core-compose's `KeyboardActionBindings.kt`) and sends
  `KeyboardActionsWire` (keliver-compose-values): a bit per IME action that has a handler, plus a count of the
  default actions the guest's handlers asked for and the last one's code. The host's action comes back as the
  widget's own event, `<parameter>Event` (`(Int) -> Unit`, the lock's synthetic `<parameter>.event`), carrying the
  action's code. The host's renderer (`rememberHostKeyboardActions`, core-composeui's `KeyboardActionParams.kt`) makes
  Compose's `KeyboardActions` with a handler for each handled action only, so an action without one runs Compose's own
  behaviour, as natively, with no guest event; the value is the same while the handled set is, so a guest's new
  lambdas do not recompose the field. The guest's `KeyboardActions` and `KeyboardActionScope` are hand-written
  (Compose's names and constructor). `KeyboardActionsWire`'s JSON is an array (`[handled, defaultRequests,
  defaultAction]`, as `TextFieldLineLimits`'s), and the class is not a `data class` (no `copy`, no `componentN`).
  A field can be added after the freeze if the three-argument constructor stays as a secondary one (it is in the API
  dumps) and a newer host reads the new element with `getOrNull(3)`, so it accepts an older guest.
- **One difference: default actions run a message later.** `defaultKeyboardAction(ImeAction.Next)` in a guest handler
  runs after the handler returns (each unseen increment of the request count runs Compose's default for its action on
  the scope of the field's last action, in a `SideEffect`), where Compose runs it inside the handler; the focus still
  moves to the next field (`TextFieldOptionsTest.anImeActionRunsTheGuestsHandler`). A handled action that does not
  ask for the default leaves the focus where it is (`aHandledActionThatSkipsTheDefaultLeavesTheFocus`). The requests of
  one guest frame each run a default; the wire names the last requested action only, so requests for different
  actions in one frame all run that one. **Ordering caveat:** the request and a guest `LocalFocusManager`
  command (MS4-44) travel on two different wires, so a late default can run before or after the focus-manager
  commands whatever the order of the calls in the handler (and the tree may have changed by then: a removed field's
  default is lost). Do not mix them in one handler. The fix is a ROADMAP line: route `Next`/`Previous` defaults
  through the FocusManager's sequenced command queue and keep only `Done` on this path. Recorded in KNOWN_BUGS.
- **`onKeyboardAction` (the `TextFieldState` fields) is the same binding.** The guest's `KeyboardActionHandler` (a
  hand-written `fun interface`, Compose's name) binds with `rememberKeyboardActionHandlerBinding`: with a handler,
  every action bit is set; the host (`rememberHostKeyboardActionHandler`) makes Compose's `KeyboardActionHandler`,
  which sends the event and keeps `performDefaultAction`, and runs it once per default request, a message later.
  Compose does not tell a handler which action ran (the same API as Compose's), so the event's code is
  `ImeActionCode.NONE`; the handler runs on any IME action, as natively. Without a handler (`null`, the default) the
  host passes `null` and the field runs its own action.
- **`TextFieldLineLimits` is a mirror, not a record.** Its producers are nested (`TextFieldLineLimits.SingleLine`,
  `TextFieldLineLimits.MultiLine(min, max)`), which the values run does not mirror, so it is a hand-written mirror in
  keliver-compose-values (`foundation/text/input/TextFieldLineLimits.kt`, wire `["single"]` or
  `["multi",min,max]`, Compose's own `require` on the bounds) with a host converter (core-composeui's
  `Converters.kt`), like `PageSize`. `lineLimits` on the three `TextFieldState` fields is case 3 of §5 (null for
  `TextFieldLineLimits.Default`).
- **`inputTransformation` and `outputTransformation` do not cross, by design.** Compose runs an
  `InputTransformation` synchronously inside each edit and an `OutputTransformation` each time the text is drawn; the
  guest answers a message later. Core's `typeMessages` give every overload that takes one a message saying so and
  naming the alternative: the guest's own filter in a `String` field's `onValueChange`, or reading `state.text` and
  correcting it with `setTextAndPlaceCursorAtEnd` (the field shows the typed text until the guest answers), and
  `visualTransformation` for display on a `String` field.
- **Lock.** Core's lock reaches **level 18**, one level for the whole of MS4-17d, appended on top of the stack
  before it (MS4-20b, MS4-11 and MS4-18 took levels up to 17; this part's four steps were regenerated on top of that
  lock, not merged as text). In that one level: `keyboardOptions` on the six text fields, `visualTransformation` and
  `keyboardActions` (with its synthetic `keyboardActions.event`) on the three `String` ones, `lineLimits`,
  `onKeyboardAction` and `onKeyboardAction.event` on the three `TextFieldState` ones. The parameters keep the tags
  their Compose position already had; the two events come after each field's last tag; nothing was removed or
  renumbered. The values lock is unchanged (the aliases call existing producers).
- **Tests.** `CallRecordParamTest` (generator): the aliases, the wire on the six fields, the bindings, the messages,
  the drops and the config's checks. `TextFieldOptionsTest` (JVM and iOS-simulator host): a login form draws 0
  differing pixels from the guest; each composed field's IME action, password flag and height equal native
  Compose's; a guest record replays, through JSON text, to the value Compose builds; an unknown or wrong-type record
  renders the default and reports once; an IME action on the email field runs the guest's `onNext` (which asks for the
  default: the focus moves to the password field), "Done" on the password field reaches the guest's `onDone`; on the
  `TextFieldState` fields, the name field's `onKeyboardAction` calls `performDefaultAction()` (the focus moves to the
  PIN) and the PIN's reaches the guest; an unhandled action runs Compose's default with no guest event; the same
  events, in the same order, as natively.

### 30.1 MS4-17c: `ClosedFloatingPointRange<Float>` (a slider's `valueRange`, `RangeSlider`)

`Slider(value, onValueChange, valueRange = 0f..100f, steps = …)` (the most-used overload) and `RangeSlider(value = a..b,
onValueChange)` were error stubs: the type was unmapped, and a required one blocked the declaration.

- **No guest mirror.** A float range IS Kotlin's `ClosedFloatingPointRange<Float>` (the `..` operator), so `0f..100f`
  compiles in a guest unchanged and the guest's stubs take and give the stdlib type. A call-record mirror would have
  needed a `rangeTo` producer the values run does not read; a hand codec such as `TextFieldLineLimits` would have
  needed a guest class, which `0f..100f` could not build. The mapping is therefore the generator's own
  (`TypeMap.isFloatRange`), not a values-run mirror.
- **The wire.** `FloatRangeWire` (keliver-compose-values): `[start, endInclusive]`, an array. A property sends
  `floatRangeWire(valueRange)`; it is case 3 of §5 for a default (`valueRange: … = 0f..1f`: null when the guest's value
  equals Compose's default expression). The host reads `p_valueRange.toRange()` and Compose's default when not sent.
- **The event.** `RangeSlider.onValueChange` carries a range: the host sends `FloatRangeWire(a.start, a.endInclusive)`
  and the guest's stub calls the screen's lambda with `w.toRange()`.
- **Still errors, by design (K7).** `Slider(state)`, `RangeSlider(state)` and the `thumb`/`track` slots: Compose hands a
  `SliderState` to the slot every drag frame. The stub message says so and names the generated overloads.
- **Editor.** The canvas takes a range's stub default (as it does a call record); a required one (`RangeSlider`'s
  `value`) leaves the branch (no node value codec yet). The editor's value form for a float range (`a..b` literals) is MS4-29's, before 0.5.0
  (MS4_PLAN, MS4-29's "Must also read"); until then every `RangeSlider` and any `Slider` with a non-default `valueRange` is
  raw code in the editor (write-back is safe: unread code stays verbatim).
- **Lock.** Core level 23 (RangeSlider is widget tag 116): `valueRange` joins `Slider`'s and `RangeSlider`'s wire maps
  (the parameters keep their position tags); nothing is removed or renumbered. The values lock is unchanged.
- **One difference.** A slider's `value` reaches the host a message after a drag frame reaches the guest, as for every
  controlled widget (K13): a slider that has not yet seen the guest's new value reports the same drag position once more,
  so the guest can get a repeat of a value (`slider:75, slider:75`) where native Compose's own state stops it. The sequence
  of distinct values and the steps are native's (`SliderRangeTest` compares them with consecutive repeats collapsed).

### 30.2 MS4-17e: `SecureTextField` / `OutlinedSecureTextField` (a `Char` in a call record, `TextObfuscationMode`)

A password on a `TextFieldState` (the `TextFieldState` overloads take no `visualTransformation`) was an error stub: its
`textObfuscationMode` had no mirror, and `textObfuscationCharacter` (a `Char`) crossed nowhere. Both blockers are one mechanism with
`PasswordVisualTransformation(mask)`'s error overload, which this section also closes.

- **`Char` crosses in a record.** `kotlin.Char` is a primitive of the values run (`CallRecordEmit.primitives`): one-character JSON string
  on the wire (`JsonPrimitive(c.toString())`, read with `.content.single()`: JSON has no character type), `kotlin.Char` in the guest. A
  producer parameter with a default is `kotlin.Char? = null` in the guest, as every defaulted parameter is. `PasswordVisualTransformation`
  therefore takes its `mask` (`PasswordVisualTransformation('*')`), at its old lock tag 641 with a new wire field; the hand-written
  error overload (`PasswordMask.kt`) is gone.
- **`TextObfuscationMode` is a recorded alias.** Its companion constants (`Hidden`, `RevealLastTyped`, `System`, `Visible`) are four new
  producers (values lock tags 956–959), the type a `widgetAliases` entry (so the guest writes `TextObfuscationMode.Hidden` under
  `dev.keliver`) and a core `callRecordTypes` entry (§30). The values run now also reads `androidx.compose.foundation.text.input`; its
  other types (`TextFieldState`, `TextFieldLineLimits`, `ExpandPolicy`) are `excludeTypes`, so the package adds the four producers and
  nothing else.
- **The widget parameter `Char`.** A `Char` is a wire primitive of the widget schema too (`Classify.primitives`): `kotlin.Char?` on the
  wire, `null` when the guest's value is Compose's default. The editor's canvas reads one as the first character of the document's
  string.
- **A `Char` is `@StyleToken`.** The recorder's `Shell` level treats a `Char` as a String-bearing property (it replaces its text and asks the
  widget for its lines), and a field's `textObfuscationCharacter` is a mask glyph, a style, never typed text: `FrameRules.category` gives a
  `Char` `@StyleToken` (kept), so the secure fields' Shell frame is recorded (`notMeasured:10000125` otherwise). The two secure fields
  join `ProductCorpusFrameGateTest`'s typed-text test (`TextFieldsHolding`): an empty one replays equal to live, and typed text never
  reaches a stored frame at either level; their `#defaults`/`#explicit` rows in `frame-gate.expected.txt` are `differs: typed text` as
  the other text fields' (the guest's "Sample", drawn as bullets, which a replayed-empty field omits).
- **Defaults that name private members.** Compose's `SecureTextField` defaults `textObfuscationCharacter` to a private constant and
  `keyboardOptions` to a private `SecureTextFieldKeyboardOptions` (neither importable). The config's `defaultOverrides` write them out:
  `'\u2022'` and `KeyboardOptions(autoCorrectEnabled = false, keyboardType = KeyboardType.Password)`, the same text in the guest (where the
  field compares against it) and on the host (Compose's call). `SecureFieldsTest` compares each field's password flag and IME action with
  native Compose's for the same source.
- **Lock.** Core level 30 (the two widgets are tags 125 and 126, nothing renumbered); values level 3 (an append: 4 producers and `mask`).
  An old host without the two widgets skips them (MS4-04) and MS4-23 refuses the bundle on the core level. A `mask` sent to a host that
  predates it is the values level's case (MS4-23 carries the values level, §30): that host's replay of tag 641 builds
  `PasswordVisualTransformation()` from the arguments it knows, so the default bullet shows (not run against an older host here).
- **Tests.** `SecureFieldsTest` (it runs on the JVM and on the iOS simulator: `:keliver-compose-core-composeui:iosSimulatorArm64Test` with this test and `SwitchPaddingTest` passed, 5 tests, on 2026-12-20; the host side did change, with the two renderers, factory 103 and the `Char` decode): the guest draws 0 differing
  pixels from native Compose for a hidden field, a reveal-last-typed one, a visible one, a `'*'` one and a `String` field with
  `PasswordVisualTransformation('*')`; after a character is typed into the reveal field both sides still draw the same pixels (and the
  picture differs from before the edit: the last character is shown); the password flag and IME action of each field are native's.
  `CallRecordParamTest` pins the generated shapes; `PasswordVisualTransformation()` (a `String` field, the login form of §30) is
  unchanged.

### 30.3 MS4-17f: `SwitchDefaults.colors(...)` and the text fields' `contentPadding`

- **`SwitchDefaults.colors(checkedTrackColor = …)`.** The 16 colour defaults name `SwitchTokens` values (`SwitchTokens.SelectedHandleColor.value`),
  which §32's `themeTokenDefaults` already rewrites to the public theme value they stand for (`MaterialTheme.colorScheme.onPrimary`); all 16
  parameters are listed, so the factory is an ordinary `DefaultsCall` (the guest sends only the colours that differ from its default, the
  host's factory-tag-103 branch reads each of the 16 arguments, an unsent one falling back to the host's own copy of Compose's default
  expression, and passes all 16 to `SwitchDefaults.colors`). Seven disabled colours are blends
  (`onSurface.copy(alpha = 0.38f).compositeOver(surface)`): a guest's theme colour is a reference with no value to blend, so the
  config's new `unspecifiedDefaults` gives those parameters the guest default `Color.Unspecified` ("not passed"; sent only when the screen
  gives another colour) and the host keeps Compose's own expression. `colors()` with no argument is the old tag 72; the new overload is
  factory tag 103 (core's lock), so an old host reads an unknown factory: MS4-04 reports it and the switch draws Compose's colours.
- **`contentPadding` on the `TextFieldState` fields.** `PaddingValues` already crosses (`ButtonDefaults.ContentPadding`); the parameter
  was in `dropParams` only because no factory could make a default. `TextField(state)` and `SecureTextField` default it to
  `if (label == null || labelPosition is Above) contentPaddingWithoutLabel() else contentPaddingWithLabel()`; the guest cannot set
  `labelPosition` (dropped: the host's `Attached` applies), so the config's `defaultOverrides` write `if (label == null) …` for the guest. The
  host's renderer has no `label` local (a slot is only its presence flag, `p_labelPresent`), so an override may carry a second text after
  `;host:` (`ParamInfo.hostDefaultText`) and the host's emitter uses that one: `if (p_labelPresent != true) …`. The merge with #496 (the
  text fields replay empty) also puts both secure fields in the group's `replayEmpty` (their `state` is nullable on the wire, like the
  other text fields', and `keliver-api.xml` carries that for the two new widgets; the frame-gate list lost its `notReplayable` rows).
- **The three factories are computed in the guest** (`GuestComputedDefaults`, §31): `TextFieldDefaults.contentPaddingWithLabel` (16, 8,
  16, 8), `contentPaddingWithoutLabel` (16 all round) and `OutlinedTextFieldDefaults.contentPadding` (16 all round) are
  `PaddingValues(start, top, end, bottom)` over four `Dp`s. They replace the error stubs the generator wrote ("a factory of PaddingValues
  is not mirrored"): a computed member now replaces a generated error stub of its name (it still refuses a real generated member).
  `SwitchPaddingTest.theGuestComputedPaddingFactoriesAreComposes` compares each, with and without arguments, with Compose's.
- **Lock.** The same core level 30 as §30.2 (one PR, one level): `contentPadding` joins the two `TextFieldState` fields' wire maps
  (the parameters keep their position tags; `since` 30) and the factory tag 103. The values lock is unchanged by this part.
- **Tests.** `SwitchPaddingTest`: a coloured switch (checked, unchecked, disabled checked, disabled unchecked) and a padded field of
  each kind (`TextField`, `OutlinedTextField`, `SecureTextField`, `OutlinedSecureTextField`) draw 0 differing pixels from native.

## 32. MS4-18 slice 2: containers (drawers, snackbar, swipe to dismiss, pull to refresh)

(§31 is MS4-17b's scope receivers.)

- **A based group stubs the other overloads of its widgets (rv-395 M1).** Core's generic error stubs skip every name a
  sibling group's guest declares (a second declaration would be a duplicate on JS, wasm and iOS). That also dropped the
  overloads of a group widget that the group does not generate, so `SearchBar(state, inputField, …)`,
  `SearchBar(query, …)`, `DockedSearchBar(query, …)` and `AlertDialog(onDismissRequest, modifier, properties, content)`
  were "unresolved reference". The group now writes them (`ErrorStubs.overloadsOf`: `pkg|name` of every widget a
  group with a base declares; each overload of that name the group's own plans do not cover becomes the usual ERROR-level
  stub). Chosen over a by-signature rule in core because core cannot know which overloads a group generates (it would
  stub the generated one too), and the stub should sit beside the widget that owns the name. A stub's first parameter is
  required once its name is taken, so a real overload always wins on specificity. Coil's two non-generated `AsyncImage`
  overloads gain stubs by the same rule.
- **A widget parameter whose default names a non-public design token is left to the host.** `NavigationDrawerItem`'s
  `shape = NavigationDrawerTokens.ActiveIndicatorShape.value` has no text a guest can write (the token object is
  internal, `.value` is a composable), and the generator copied it into the stub, which did not compile. A parameter
  whose default names a member of a non-public class (`DefaultsMirror.nonPublicOwner`, §31's and the same rule: this slice found it first with `NavigationDrawerItem`) is now classed like `windowInsets`:
  the main overload leaves it out, Compose's default applies on the host, and passing it is the error overload with the
  reason. (A factory's token defaults are snapshotted as before.)
- **No placeholder beside a real declaration.** A type that only an error overload names gets a placeholder class
  (§11). One the guest already declares for real (a remote object's value enum, `SwipeToDismissBoxValue`; a generated
  scope, `BoxScope`) gets none: it would be a redeclaration. `Emit` filters the placeholders by what the run's own
  remote file and scope list declare.
- **A bare call of an imported `*Defaults` member.** `PullToRefreshBox`'s default `indicator = { Indicator(…) }` is
  `PullToRefreshDefaults.Indicator`, imported by name, so the qualified-name scan (`DEFAULTS_REF`) missed it and the
  guest copied an import of an object it does not have. `DefaultsMirror.resolve` now also reads a bare call whose name
  the file imports from a `*Defaults` object. A Unit-returning member draws, so the slot is left to the host (the
  default indicator) and passing `indicator` is the error overload. A guest's own `indicator = { PullToRefreshDefaults.Indicator(…) }`
  (the row's "passing the state to `Indicator`") needs `Indicator` as a widget on an object's member: not in this slice.
- **`Scaffold.floatingActionButtonPosition`.** `FabPosition` (companion constants `Start`, `Center`, `End`, `EndOverlay`)
  is a G1 call record of the values lock (MS4-42). Adding it to `values.json`'s `widgetAliases` and to core's
  `callRecordTypes` (§30) is all it took: the guest's `FabPosition.Center` is the record, the host replays it. Scaffold
  keeps `contentWindowInsets` as the host's (window insets are Gate B part b's).
- **Snackbar and drawers need nothing new.** `DrawerState`, `SnackbarHostState`, `SwipeToDismissBoxState` and
  `PullToRefreshState` were already remote objects (MS4-43); the widgets that take them make their corpus entries
  full ("as the state of …"). `SnackbarHost(state)` draws the host's
  default snackbar; the guest passes the message, action label and dismiss action to `showSnackbar` (its `snackbar` slot, an app's
  own look, crosses since §58). The corpus exempts
  `SnackbarHost` (its required state has no native twin to build in a generated sample); `ContainersTest` is its gate
  (both samples write `remember { SnackbarHostState() }` since §53).
- **rv-395 L5: the host replay names a public owner member.** A factory default that names a public member of its own
  `*Defaults` object (`DatePickerDefaults.YearMonthSkeleton`) is `Owner.member` in the host's replay (so a Compose that
  changes the skeleton is followed), and the value snapshotted when generated in the guest's mirror, which has no such member.

### Remainder (PR #408)

What PR #403 left (MS4_PLAN, "MS4-18's remainder"), in the order it was built.

- **A composable member of an object is a widget (`PullToRefreshDefaults#Indicator`).** A config spec `pkg.Owner#member(…)` whose
  owner is an `object` and whose member returns Unit is a widget (`DeclInfo.objectOwner`); the same spec form for a scope's
  member modifier is unchanged. General, not a one-off: any `*Defaults` composable member can be listed.
  - *Guest.* The member is declared in an object of the owner's name, so a call reads as Compose's (`PullToRefreshDefaults.Indicator(…)`;
    an extension would need its own import, which same-source code does not have). One object cannot be declared in two modules, so
    the group that has the widget writes the whole object into its guest, including the `*Defaults` members its defaults name
    (`indicatorColor` references, `IndicatorMaxDistance`), and keliver-compose-values no longer declares it (its `vararg` error stub
    is gone from the API dump). Inside the object, Compose names its own members bare or as `this.x`; the default texts are rewritten
    to `Owner.x` (`DefaultsMirror.qualifyOwnerMembers`) so the ordinary `*Defaults` scan mirrors them.
  - *The slot.* `PullToRefreshBox`'s `indicator` default is `{ Indicator(…) }`, now guest-writable text, so the slot crosses (K3) and
    the error overload is gone. A guest that passes no indicator composes the default one as a child, which the host draws.
    A guest built before this level (core 20) sent no indicator and now draws none: the lock is unfrozen until 0.5.0.
  - *Host.* The member's renderer calls `Owner.member(…)`. It takes a `PullToRefreshState`, which must be the state of the box it sits
    in (a second real state would not follow the gesture). Built here as a hand-down through the box's slots; since §32.1 every
    remote state is one real state per guest state, and the hand-down is gone.
  - *A branching indicator is no K7 error.* The task text expected one; `indicator` is Compose's plain `BoxScope.() -> Unit` (K3), and a
    guest reading `state.distanceFraction` in it is an observed field of the remote state (one frame behind). Gated
    (`aCustomIndicatorThatBranchesOnTheStateFollowsTheRealPull`). A slot parameterised by a state (Slider's `thumb`) stays K7.
- **Drawer item colours and shape (`themeTokenDefaults`).** The defaults name `NavigationDrawerTokens.ActiveIndicatorShape.value`
  and `…Color.value`, internal tokens whose theme values the old rule left to the host. A config entry (`spec#param`, or
  `pkg.Owner.factory#param`) now rewrites such a default, read from the jar, to the public theme value it stands for:
  `MaterialTheme.colorScheme.<token>`, `MaterialTheme.shapes.<size>`, `CircleShape` or `RectangleShape`; anything else (a typography
  or one-sided shape token) is a generation error. The text means the same in the guest (its theme references) and on the host, so no
  second default is written. The guest can pass explicit values and `NavigationDrawerItemDefaults.colors(selectedContainerColor = …)`
  with the rest defaulted (the factory records only differing arguments; the host replays Compose's own defaults). Without a
  listing a token default stays the host's, so no other widget changed.
- **Enum events and enum factory defaults (U48).** `eventEnums` lists public enums a widget's event may carry (K11): the host sends
  the entry's name (`a.name`), the schema's event is `(kotlin.String) -> Unit`, and the guest stub reads the guest's copy back by name
  (an unknown name, an entry of a newer host, calls nothing). The copy is the one a remote object of the group already declares
  (G2: a state's enum field); generation fails if none does. `enumDefaultFactories` lists `remember*` factories that also send an enum
  argument whose default is one of its entries (`rememberSwipeToDismissBoxState(initialValue = Settled)`); elsewhere such a
  parameter is left to the host as before (pickers and overlays unchanged). The state's enum fields are seeded from `initialValue`,
  so a state created at `StartToEnd` reads it from the first frame. `confirmValueChange` and `positionalThreshold` (K13/K12)
  stay host-only: passing one is a compile error. §34's K13 rule (a semantics action answers `true`) does not carry over: a
  `confirmValueChange` that always said yes is no veto, so deciding the change in the guest stays the advice.
  (A modal sheet's `confirmValueChange` crosses since §58, which can do this one too.)

(§33 is MS4-23's gate and §34 MS4-45's semantics; this remainder belongs to §32.)

## 34. MS4-45: semantics (`Modifier.semantics {}`, `clearAndSetSemantics {}`)

(Placed after §32, MS4-18 slice 2; §31 follows it in this file; §33 is MS4-23's gate, further down.)

- **A recorded scope, G3's mechanism.** `SemanticsPropertyReceiver` is a configured scope (`values.json`'s `scopes`): the guest
  mirror records every call and the host replays it on the real receiver inside Compose's own `Modifier.semantics {}`. The block
  runs once per recomposition in the guest (no size: unlike `drawBehind`, a semantics block never reads layout), is sent as the
  recorded commands, and the host replays it from `semantics { … }`, so the host's semantics tree is built by Compose's own
  code from the guest's values. `clearAndSetSemantics {}` is the same element with the "clear" flag.
- **What is new in the emitter: extension properties.** Every semantics property is an extension `var` on the receiver
  (`var SemanticsPropertyReceiver.contentDescription: String`), declared in a package-level file, not a member, so the scope
  emitter (members and extension *functions* only) saw none of them. It now also reads the public extension properties on a
  configured scope in the scope's own package. A `var` whose type crosses is a recorded setter (`contentDescription = "…"` is one
  command, as `GraphicsLayerScope.alpha = …`); a read is the same deprecated-error getter. Its guest declaration is a top-level
  extension property in the guest mirror's package, so same-source `import androidx.compose.ui.semantics.contentDescription`
  resolves after the usual import rewrite. A `val` or a property whose type does not cross is an error stub with the reason.
- **K13, custom actions (decided): answer `true` and send the action as an event.** Compose's callers of a semantics action
  (`CustomAccessibilityAction(label) { Boolean }`, `onClick(label) { Boolean }`, `onFillData`, …) are the accessibility
  services' `performAction`: they call the lambda *synchronously* and hand its Boolean back to the service as "the action was
  performed" (TalkBack announces a failure for `false`, and may also hide an action whose handler throws). The guest runs in
  another thread behind a bridge, so the host cannot ask it, and an error would make every custom action a failing one, which is
  worse for a screen-reader user than an action that sometimes does nothing visible. So the host's handler sends an event and
  returns `true`; the guest's own Boolean result is dropped (documented on the guest's declaration). A guest that cannot perform an
  action *now* must not offer it (state-driven: build the list from state), exactly as on a native screen where `false` is a
  rarely-used refusal. What an accessibility service sees is therefore always success, never a stale tree. The same rule serves
  every Boolean-returning semantics callback. The event path is the modifier-event path (MS4-44's, `ModifierEventElement`).
- **Built in the first slice.** Property setters (String, Int, Float, Boolean, call-record values such as `ContentType`,
  `LiveRegionMode`, `ImeAction`, `AnnotatedString`) and Unit functions with crossing parameters (`heading()`, `error(text)`,
  `disabled()`, …) are generated from Compose (39 setters and functions); the
  two modifiers, `testTag` (Compose's own definition, `semantics { testTag = … }`) and `Modifier.contentType`.
- **Where the guest's names live (`apiPackage`).** The same-source rewrite turns `import androidx.compose.ui.semantics.contentDescription`
  into `dev.keliver.compose.ui.semantics.contentDescription`, while a recorded scope's mirror sits under the calls root
  (`dev.keliver.calls.compose.…`). A scope configured with `apiPackage` keeps the interface and its recorder in the calls
  root and writes its extension properties and functions, plus a typealias of the interface, in the widget API's package.
  A getter's failure is `kotlin.error(…)`: the same package has the recorded `SemanticsPropertyReceiver.error(text)`, which an
  unqualified `error(…)` inside an extension property would call.
- **`Role` is the hand mirror.** `dev.keliver.compose.ui.semantics.Role` (an int on the wire, what `clickable(role = …)` takes)
  is the guest's one `Role`; the call-record emitter excludes `androidx.compose.ui.semantics.Role` so a second class does not
  shadow it, and the scope's `Hand` table decodes the int on the host (`decodeRole`). The hand mirror has all nine roles
  Compose has (0 `Button` … 6 `DropdownList`, 7 `ValuePicker`, 8 `Carousel`), and the host decodes an int it does not know to
  NO role (never `Button`): a newer guest's role on an older host is left unset, not announced wrongly.
- **The record of the lock (level 2 of `values.lock.json`).** It adds 87 entries: the 39 recorded setters and functions, and 48
  call records from adding `androidx.compose.ui.autofill` and `androidx.compose.ui.semantics` to `values.json`'s packages
  (the 36 `ContentType` and 5 `ContentDataType` constants and `ContentType.plus`, `CollectionInfo`, `CollectionItemInfo` and
  `InputTextSuggestionState` constructors, the two `LiveRegionMode` constants, `ProgressBarRangeInfo.Indeterminate`). Each
  is something a guest may construct; the legacy `AutofillTree` and `AutofillType` and the generated `Role` are excluded
  (entries are never dropped later). `awtRole` (desktop-only) is excluded from the guest API (`excluded` in the scope's config).
- **K13 for adopters: the Boolean answer is dropped.** A semantics action's answer to the accessibility service is always
  `true`, so an action the guest cannot perform must be LEFT OUT of the block, not answered `false`. Example: Compose's
  `pageUp`/`pageDown` answer `false` at a list's edge; a guest that always offers them has TalkBack announce success at the edge.
  State-driven availability (`if (canPageDown) pageDown { … }`) is the rule.
- **Slice 2's wire shape (built).** Actions route through the modifier-event path, and `ExtraSemantics` (511) gained two
  fields before the 0.5.0 freeze: `actions` (a JSON array) and `onAction` (the event handle), both with defaults (`"[]"`,
  -1), so a bundle from before the fields simply does not send them. `redwoodApiGenerate` accepts a property added to an
  existing modifier (it refuses removals); after the freeze the same change must take a new tag.
  - **One handle for all of a block's actions.** The guest sends `actions`: `[{"k":kind,"l":label,"n":true,"t":text}]`,
    one entry per action in the order set (`k` is Compose's member name, `l` the label, `n` when the lambda was null,
    `t` is `fillableData`'s text); an entry's POSITION is its action number. A block with no action sends `onAction = -1`
    and is a plain wire element as in slice 1. A block with actions is a `ModifierWordsEventElement` (no host feature).
    A host from before slice 1 skips tag 511 altogether; a host from slice 1 (before the two fields) decodes the element
    with Zipline's Json, which ignores the two unknown keys (pinned by `SemanticsWireJsonTest`), so it applies the
    properties and silently drops the actions.
  - **The event.** The host's handler for action `i` sends payload words (`-1 - word`, never a handle) then the handle:
    word 0 is `i`, word 1 is the 16-bit hash of the action's kind and label (FNV-1a over `kind`, a NUL and `label`,
    folded to 16 bits, computed identically on both sides), then the arguments. A number is two 16-bit words (so a word
    is never negative), a Boolean one word, text a length then one UTF-16 unit per word (so `setText` of N characters
    is N+3 events: acceptable for accessibility). The guest's table calls the lambda of the entry at `i` when its hash
    matches; if the guest's list shifted before the host applied the new one, the first entry with that hash runs; if
    none has it the event is DROPPED (said once). So a stale host node can never run another action. The host
    answers `true` at once (K13), and the guest's Boolean is dropped.
  - **Written by hand, not generated.** The generator's scope config `excluded` list (extended in slice 2 from
    extension properties to functions) leaves out every action name: no stub, no command, no lock entry, so `core.lock.json`
    and `values.lock.json` are unchanged by slice 2. The guest declarations are `SemanticsActions.kt` and
    `FillableData.kt` in keliver-compose-core-compose, and the host's replay is `Semantics.kt` in core-composeui, which calls
    Compose's own `onClick`, `scrollBy`, … on the real receiver. An action kind the host does not know is skipped and
    reported once (a newer guest).
  - **What is in:** `onClick`, `onLongClick`, `expand`, `collapse`, `dismiss`, `requestFocus`, `pageUp`/`Down`/`Left`/`Right`,
    `copyText`, `cutText`, `pasteText`, `clearTextSubstitution`, `scrollBy(x, y)`, `scrollToIndex`,
    `setProgress`, `setSelection(start, end, relative)`, `setText`, `insertTextAtCursor`, `onAutofillText`,
    `setTextSubstitution`, `showTextSubstitution`, `onFillData`, `customActions = listOf(CustomAccessibilityAction(label) { … })`
    `fillableData` (with a guest `FillableData`: `createFromText` and `textValue`) and `toggleableState` (an entry kind
    whose text is the enum's name; no lock line). A text argument is the TEXT only: the guest's `AnnotatedString(text)`
    has no spans.
  - **What is out (KNOWN_BUGS U54), rulings of 2026-12-08:** permanent gaps for 0.5.0: `getTextLayoutResult`,
    `scrollByOffset` (suspending), `getScrollViewportLength` and `indexForKey` (the host would ask the guest and need the
    answer in the same call: K13 has no answer for a value), `onImeAction` (needs an `ImeAction` argument) and
    `performImeAction` (deprecated in Compose). Backlog: the non-text kinds of `FillableData`. They stay error stubs,
    whose messages say which (the scroll axis ranges, scheduled in slice 2, are built: next bullet). `excluded` is guarded: a
    generator test fails when an excluded name has no hand declaration.
  - **Scroll axis ranges (MS4-45's remainder, decided: the guest evaluates and sends numbers).** `ScrollAxisRange(value: () -> Float,
    maxValue: () -> Float, reverseScrolling)`'s lambdas are read by the accessibility service on the host, synchronously (K13).
    (a) **Built:** the guest runs both lambdas where the semantics block is written, in the writer's composition (the same
    place the block's own reads are tracked, so a state they read recomposes the writer), and sends the numbers as new
    `ExtraSemantics` properties (`hasHorizontalRange`, `horizontalValue`, `horizontalMaxValue`, `horizontalReverse` and the four
    vertical ones, all with defaults, so an old bundle sends none and an old host ignores them; no new tag, no lock change).
    The host's lambdas answer the last numbers received (`rememberUpdatedState`; a new message also rebuilds the node's
    semantics, the States are what a service holding an older node still reads):
    a frame or a message behind the guest's state, recorded in KNOWN_BUGS U54/U49. A NaN crosses as 0 and an infinity as the
    largest finite float (JSON has neither; NaN to 0 can offer scroll forward where native offers none, infinity to
    `Float.MAX_VALUE` is equivalent on Android but not oracle-identical).
    **What freezes:** the numbers are read once per run of the block, in the writer's composition, so a range whose modifier is
    `remember`ed, hoisted or built in a callback, or whose lambda reads a non-snapshot value, keeps its first numbers (native
    reads the lambda on every ask and stays right; TalkBack/VoiceOver then offer a stale position and a wrong forward/backward
    at rest); the workaround is to build the modifier in composition and read snapshot state. Not reported in this PR (a
    follow-up could, as #422's per-frame refusals do). **Cost, unmeasured:** the writer recomposes every frame a read state
    moves (native never does) and the whole modifier chain, `block` and `actions` included, is resent each time.
    (b) a lambda reading a host-backed scroll state's field binding to the host
    state directly (the per-frame bindings of §37, MS4-51b): (a) leaves room for it, because the new properties
    are plain values with `has…` flags; (b) would add a binding handle per axis as further defaulted properties and the host
    would prefer it over the number, with no change to the guest's declaration. It needs no new tag after the freeze, though
    the rule above says a change of this kind does: an old 0.5.0 host ignores the handle and falls back to the numbers, which a new
    guest still sends, so the degradation is harmless. A range lambda that reads an input §37 binds per frame brings the
    per-frame recomposition back (against §37's "nothing crosses while the input moves").
    `ScrollAxisRange` is a hand class
    (`excludeTypes`) and the two properties are hand extension `var`s in `SemanticsActions.kt` (`excluded`). A guest
    `verticalScroll`, `horizontalScroll` or lazy list needs none of it: Compose's own modifier sets the range on the host
    (`ScrollAxisRangeTest.aGuestVerticalScrollHasTheHostsOwnRange`). The oracle now compares both ranges (their lambdas' answers).
- **The editor.** A screen with `Modifier.semantics { … }` is RawCode today (`ComposeIngestTest.aScreenWithSemanticsIsRawCodeInTheEditorToday`:
  "`.semantics(…)` is not a generated modifier"): an editor gap owned by MS4-17i, not fixed here.
- **`progressSemantics` is its own wire element** (`ExtraProgressSemantics`, tag 512): Compose sets `progressBarRangeInfo` from a
  `ProgressBarRangeInfo` whose range was not a call record then (it is since §60), so the guest sends the numbers and the host calls Compose's
  `progressSemantics`. The two overloads are the two Google samples' gate.
- **No host-feature flag.** Unlike the draw modifiers (`keliver.recordedDraw@1`), an old host that does not know tag 511 or 512
  skips the modifier, reports it as any unknown modifier, and draws the rest: a missing semantics node is not a wrong picture.
- **The second slice** (above) built the callback members and `FillableData`; a string-carrying event is the length-prefixed
  word list. A semantics block is recorded where the modifier is written, so a state it reads recomposes that writer (not
  the widget's stub, as `drawBehind`'s `RecordedBlock` does); a block with actions is a new element each time it is
  written (its lambdas are new), so the writer's stub recomposes, and the wire chain is resent only when a value changed.

## 31. MS4-17b: scope receivers for extension widgets

Some widgets are extensions of their parent's scope and have no receiver-less overload: `SegmentedButton` on
`SingleChoiceSegmentedButtonRowScope` and `MultiChoiceSegmentedButtonRowScope`, `NavigationBarItem` on NavigationBar's
`RowScope`, `PlainTooltip` and `RichTooltip` on `TooltipScope`. Compose's function needs the real scope object (the segmented
row's scope wrapper carries the row's semantics; `NavigationBarItem` calls `Modifier.weight`), and until this part the host
passed a parent's scope only to the child's scoped modifiers (`applyScoped`, §9), so they were curated `notYet` stubs.

- **Which widgets.** `ApiReader.find` marks a widget spec named with a receiver (`pkg.Name@Scope(…)`, §22) as needing its
  scope (`DeclInfo.needsScope`, `scopeReceiver`) when Compose has no receiver-less function of that name with the same
  parameters. `ColumnScope.AnimatedVisibility` has one, so its renderer keeps calling the plain overload with its own
  defaults (§22), unchanged; nothing else in the lock changes behaviour.
- **The guest keeps Compose's shape.** The stub is the extension of the guest's scope mirror
  (`fun SingleChoiceSegmentedButtonRowScope.SegmentedButton(…)`), as §22's scoped overloads already were, and the scope
  interface extends the guest's `RowScope` because Compose's does, so `Modifier.weight` resolves inside it and same-source code
  compiles unchanged. The generation fails when no generated slot (the group's own, or for a group with a base, its base's)
  gives the receiver: no guest code could call the widget.
- **The host passes the real scope into the renderer.** Such a renderer implements `ScopeReceiving` (core-composeui's
  `Runtime.kt`, `@RedwoodCodegenApi`): its body is `RenderIn(scope, incoming)` instead of the `value` lambda, and it calls
  Compose's extension on the receiver `nearestScope(scope, <Scope>::class) as? <Scope>` (imported under an alias,
  `OnScope<Name>`, because a fully qualified extension call does not resolve against an implicit receiver).
  `ScopedChildren.Render(scope)`, which already receives the real scope object of the parent's content lambda, calls
  `RenderIn` for such a child instead of `value`.
- **The nearest enclosing scope (fix round).** Kotlin resolves the receiver of `NavigationBarItem(…)` to the nearest
  enclosing implicit receiver of its type, which is not always the direct parent's scope: `NavigationBar { AnimatedVisibility(v)
  { NavigationBarItem(…) } }` and `TooltipBox(tooltip = { Column { PlainTooltip { … } } })` compile and draw natively (the DSL
  marker only hides an outer receiver behind another scope with the same marker, and these scopes have none). So each group's
  widget factory registers the scope types its scope-receiving widgets need (`ScopeChain.need(…)`), a `ScopedChildren.Render`
  whose scope is one of them provides it down the composition (a composition-local chain, remembered per scope), and a
  scope-receiving renderer takes `nearestScope`: its direct parent's scope when that is its type, else the nearest provided
  one. Every other slot adds nothing; the cost is one remembered provider per slot whose scope is a registered type: core
  registers `RowScope` for `NavigationBarItem`, so that is every `RowScope` slot (`Row`, `FlowRow`, every Button variant's
  content, the app bars' `actions`, the bottom app bars, `NavigationBar`), plus each segmented row and tooltip slot. A later
  saving: skip the provider when the parent already provides the same scope object (a Button inside a Row).
  Lazy items compose in a subcomposition that inherits composition locals, so
  `NavigationBar { LazyRow { items(n) { NavigationBarItem(…) } } }` takes the same path; it is not pixel-tested.
- **What is supported.** A scope-receiving widget is drawn wherever Kotlin would resolve its receiver: a direct child of a
  slot that gives its scope, inside `if`/`for`/`key`, inside the screen's own composable that extends the scope
  (`@Composable fun MultiChoiceSegmentedButtonRowScope.ItalicButton()`), inside a wrapper with another scope
  (`AnimatedVisibility`, `Column`, `Box`, lazy items) and through a kept scope (`with(row)`). `NestedScopesTest` compares the
  first and the tooltip case with native Compose, 0 differing pixels.
- **What is not drawn.** No enclosing slot gives the scope (the root, a retained entry, a scope captured and used after its
  slot left): the renderer draws nothing and reports once (`reportMissingScope`, through the mismatch sink).
- **DSL markers (MS4-17g).** Each generated guest scope carries the `@DslMarker` annotation its Compose scope has, so an
  outer receiver behind an inner scope of the same marker is refused in the guest as in Compose (a `Row { … }` inside a
  `Column { … }` cannot call the `ColumnScope`'s members unlabelled). The marker is READ from Compose's class files
  (`ApiReader.dslMarker`: the class annotation whose own class is `@DslMarker`), not chosen by the generator:
  `LayoutScopeMarker` on the layout scopes (`BoxScope`, `ColumnScope`, `RowScope`, `FlowRowScope`), `LazyScopeMarker`,
  `LazyGridScopeMarker` and `LazyStaggeredGridScopeMarker` on the lazy item scopes, none on `AnimatedVisibilityScope`
  (Compose has none). The generator declares each marker as a real `@DslMarker public annotation class` in the guest
  package (replacing the error placeholder the generic stubs wrote for it). The hand-written windowed scopes
  (`LazyListScope`, `LazyGridScope`, `LazyStaggeredGridScope`) are annotated by hand with the same names, and
  `ScopeMarkerTest` compares each with Compose's. The gate is a compile-fail fixture built from the generated marker text:
  an outer member behind an inner scope fails, its labelled form and the innermost scope's members compile.
- **The editor (MS4-17i update).** The ingest now reads `itemShape` (Int literals), `*Defaults` factory calls (the generator's editor
  metadata lists `factories` with the lock's tags; the document keeps the `DefaultsCall` wire), a scoped function's receiver, and
  scope-receiving widgets nested under wrappers (the recognizer matches the nearest enclosing scope, as Kotlin does). Only the
  canvas scope chain is open (below, as written at PR #401), deferred to MS4-30. Edit granularity of the new values (accepted
  2026-12-08): editing a factory's argument re-spells the whole `colors = …` argument (named, in declaration order, comments
  inside it lost); an edited semantics block is re-spelled on one line with `; ` separators; an edited `itemShape` becomes a
  concrete `RoundedCornerShape(…)`. An unedited value is never touched (write-back is byte-for-byte for it). The paragraph that
  follows is the state before that PR:
- **The editor (before MS4-17i).** Not at the D14 "0 raw code" bar for these families: every `TooltipBox` is raw code (`positionProvider`: a
  PopupPositionProvider value is not in the ED0 value table); `SegmentedButtonDefaults.itemShape(…)` is not a shape form the
  editor's value table reads, so an idiomatic segmented row is raw code; a scoped widget at the top of a screen's own scoped
  function does not match an overload; and the canvas cannot pass a scope into `renderGenerated`, so it draws no
  scope-receiving widget (a navigation bar shows empty). Write-back is safe (unread code stays raw, verbatim). One editor
  follow-up row is in MS4_PLAN.
- **`SegmentedButtonDefaults.itemShape` is computed in the guest.** Every segmented button takes a `shape` with no default,
  and Compose's samples pass `itemShape(index, count)`; it is not a factory any default names, so the values run did not write
  it. The new config key `guestComputedDefaults` (the values owner's) lists `*Defaults` members the guest computes itself, each
  one the generator knows (`GuestComputedDefaults.kt`): `itemShape` is Compose's arithmetic (the base shape for one button, its
  start for the first, its end for the last, a rectangle between) over `baseShape`, which is the full-corner token Compose draws
  as `CircleShape` whatever the theme. The result is an ordinary rounded or cut `Shape`: no factory tag, no host replay.
- **What the segmented buttons leave to the host.** `border` (its default reads `colors.borderColor(enabled, selected)`, an
  internal member, `dropParams`), `icon` (its default draws `SegmentedButtonDefaults.Icon`, so the slot is dropped as §29's
  pickers' titles are: the host draws Compose's checkmark) and `interactionSource`.
- **Lock.** Core's lock reaches **level 19**, one level for this part's core widgets: `SingleChoiceSegmentedButtonRow`,
  `MultiChoiceSegmentedButtonRow`, both `SegmentedButton` overloads and `NavigationBarItem` (widget tags 95–99), and the
  factories `SegmentedButtonDefaults.colors` (both overloads), `borderStroke` and `NavigationBarItemDefaults.colors` (both).
  No tag changed.
- **Tests.** `ScopeReceiverTest` (generator): which declarations need a scope, the guest's extension stubs and scope
  interface, the renderers' `ScopeReceiving` call, the canvas skip, the guest-computed `itemShape`, and the config's checks.
  `ScopeReceiversTest` (core-composeui, JVM): a screen with both segmented rows (one button drawn by the screen's own
  extension function) and a navigation bar draws 0 differing pixels from native Compose before and after a tap on a segment,
  a toggle and an item, each tap reaching the guest; and `with(row)` inside a `Box` draws, with no report. `NestedScopesTest`:
  the item inside `AnimatedVisibility` and the tooltip inside a `Column`. The corpus samples each widget in its parent
  (CorpusEmit's wrappers).

### Tooltips (material3-overlays level 3; core's tooltip factories are in its level 19)

`TooltipBox` takes `tooltip: @Composable TooltipScope.() -> Unit`, and `PlainTooltip` and `RichTooltip` are extensions of
`TooltipScope`, so the same mechanism applies; three things are new.

- **The scope's guest declaration is core's, with no schema marker.** The overlays group has widgets only and its base's
  scopes, but no core widget has a `TooltipScope` slot, so core's guest would not declare it. `factoriesOf` (§29) lists the
  three tooltip widgets, and the generator now also declares in core's guest the slot receivers of the `factoriesOf` widgets
  (`Emitter.guestOnlyScopes`: the interface and its instance, no `Gen…` marker, since no core slot uses it). The overlays
  guest implements it in a file-private object, as for `ColumnScope`. Compose's scope is a sealed interface whose members
  (`obtainPositionProvider`, `obtainAnchorBounds`) need the host's layout; they are error stubs.
- **`extraFactories` (core.json, the values owner's; overlays names the same ones).** `TooltipBox.positionProvider` is
  required, and no default names its makers, so no factory was generated and the widget had no way to be called. The new key
  lists `*Defaults` factories to generate as if a default named them: the three `TooltipDefaults.remember…PositionProvider`
  overloads (spacing only; the modern one takes a `TooltipAnchorPosition` call record, which factories do not take, §30, so
  it stays an error stub). All three are deprecated at WARNING level in Compose. `PopupPositionProvider` becomes an opaque
  factory-made type (`dev.keliver.compose.ui.window`). A required factory-made parameter whose factory the host does not know
  draws no tooltip (its converter reports once), since it has no default to fall back on; a wrapper with a plain `content` slot
  (TooltipBox) still draws that content (its anchor), as Compose never hides it.
- **Non-public defaults.** `RichTooltip`'s `tonalElevation = ElevationTokens.Level0` and `shadowElevation` name Compose's
  non-public tokens, which neither side can import. `defaultsProblem` now drops a widget parameter whose default names a
  non-public class (the host's default applies); a factory's are snapshotted as before. `RichTooltip`'s two elevations are
  therefore error stubs for a guest that passes them.
- **A quirk of Compose, kept.** `rememberTooltipState(initialIsVisible = true)` shows a tooltip whose transition has not
  run, so it stays transparent; `show()` runs it. Only one tooltip is shown at a time (a shared mutex), and a persistent
  tooltip's `show()` stays until it is dismissed. The corpus's samples use `initialIsVisible = true` (a popup is not in
  their capture; the two `#explicit` samples are listed as unobservable); `TooltipsTest` (core-composeui, JVM) shows the rich
  tooltip, taps its action (which reaches the guest, which dismisses the real state and shows the plain one) and compares both
  images with native Compose: 0 differing pixels. `RichTooltip`'s colours, shape, max width and caret are not pixel-tested
  (the popup is not in the corpus capture; the pixel test uses the defaults). The arrow and the elevations are, since §58.
- **Not done: `ExposedDropdownMenuBox`.** Its content scope is a sealed class whose menu is a *member* composable
  (`ExposedDropdownMenuBoxScope.ExposedDropdownMenu`; member widgets are not supported), its `Modifier.menuAnchor` is a scoped
  modifier of a based group (a based group has widgets only; core's `applyScoped` would have to dispatch to the group), and
  both take the `ExposedDropdownMenuAnchorType` call record, which factories do not. Each is a generator change of its own
  (member widgets; cross-group scoped modifiers; call records as widget arguments). It stays an error stub with its reason.

### 32.1 One guest state is one real state on the host (`fix/shared-host-state`)

A guest state object (`rememberDrawerState()`, `rememberPagerState()`, …) crosses as a `RemoteObjectWire` with an id. Until 0.5.0 every
WIDGET that took it made a real state of its own. Seen on an emulator: `ModalNavigationDrawer(drawerState = drawer, drawerContent = {
ModalDrawerSheet(drawer) { … } })` had one state in the drawer and one in the sheet. Material's back handler is in the sheet, so back closed
the sheet's copy, which nobody sees; the drawer stayed open and the next back left the screen under it.

The rule, for every remote class and not for a list of pairs: **the widgets of one root that take the same guest state (class and id) use
one real state.** The generated host creator calls `hostedRemoteState(wire, dispatcher, report) { init -> <Compose's own factory> }`
(`SharedRemoteState.kt`).

- *Who makes it.* The first widget that composes with the id. A stray sheet (no drawer around it) is simply the first.
- *How long it lives.* Until the last widget that takes it leaves. A widget joins while it composes and leaves when the change is
  applied, so `if (keyboard) TimeInput(time) else TimePicker(time)` keeps the one state through the swap. When no widget has it for a
  frame or longer, the next one starts from the guest's `init`, which is the last value the guest was told (as before).
- *Commands and reports run once.* One place is the reporter (the oldest). It runs the guest's commands and reports the fields. When it
  leaves, the next oldest takes over: it says at once where the state is, and for a command that is still on the wire but already
  finished it repeats the answer instead of running it again (`outcomes`). A command still running at the hand-over is cancelled with its
  widget and run again by the next one: a snackbar that is showing goes on showing in the new host. Not `scrollBy` and `animateScrollBy`:
  run again they would go too far, so the caller's coroutine is told the scroll was cancelled, and it stops where it was. (In Compose the
  scroll belongs to the state and goes on.) If no widget takes the state at that moment, nobody can tell the guest anything: a widget that
  takes it later runs what is still on the wire from the start.
- *A widget on its way out is not the reporter.* `AnimatedContent` and `Crossfade` go on drawing the old content while it leaves, from
  widgets the guest has removed: nothing they report arrives, and no command comes to them. So a widget of the new content reports from the
  start, however old the other one is (`LocalContentLeaving`), and the old one's `init` no longer counts.
- *`init` lambdas* (`pageCount`) read the newest `init`, whichever widget brought it.
- *Answers given ahead* (`confirmValueChange`, §58.3) are the newest too, and "this answer was used" goes to the guest through the widget
  that is the reporter then (`HostedStateScope`, the receiver of the lambda that makes the state). The widget that made the state may be
  gone: a sheet in `if (wide) … else …` kept refusing after the draft was discarded, and its question reached nobody.
- *A rule that a factory updates in the widget's composition* (the date pickers' `selectableDates`, the only one) follows the newest `init`
  too: the pickers get the real state behind a wrapper that reads the rule from there (`HostDatePickers.kt`). The state itself stays, so the
  chosen day, the shown month and the input mode do. A new answer is a new rule object, because Compose remembers each day by the object it
  asked.
- *Not across roots.* A guest composition's root has its own registry (`HostRemoteObjects`), so two guests that both have an `r1` never meet.
- *Not across guests in one root.* Every guest counts its ids from `r1`, and one container shows many guests: an update in place, another
  app loaded in it, another try after a crash, a development reload, a start from the stored copy followed by the network's version, a view
  bound again. What they have in common is that each is a new `HostProtocolAdapter`, which takes the old widgets out and puts the new ones in
  within one frame. So the adapter tells the container before its first changes (`GuestContainer.guestStarting`), and
  `ComposeWidgetChildren` gives everything below it new `RootObjects` for each guest: this registry, the shared scroll states, the held
  commands, the focus requesters and the nested-scroll connections. A guest's container is a root of its own inside another guest's, too.
- *The class* is the dispatcher object, not the class tag: tags repeat between the groups (`PagerState` and `DatePickerState` are both 1).
- `AnchoredDraggableState`, `TextFieldState`, `FocusRequester` and a top app bar's scroll behaviour go through the same function;
  `ScrollState` had its own (`sharedScrollState`, §45.9). The slot hand-down PullToRefreshBox used is gone.

**What stays apart: two lists that show one `LazyListState` at the same time.** The guest composes only the rows a list shows, so each list
has a window of its own and a host state that belongs to it. Each scrolls on its own and the guest's log says so once. One list that
moves in the tree keeps its position (it starts where the state was last reported).

**Back inside a drawer's sheet or a search bar.** Their own back handler is around their content, so in Compose a `BackHandler` inside is
newer and goes first. The generator's `contentBack` list (`core.json`: the modal and the dismissible drawer sheet; `material3-overlays.json`:
`SearchBar`, `DockedSearchBar`) gives such a widget the hidden `windowBack` event of §55, and the host takes back inside the `content` slot
(`ContentBack`), where a handler written there would be. So Compose's exception holds too: a `DockedSearchBar` that is expanded from its
first composition has its own back first, because Material's handler comes after the content. It is not a window: its focus, its keyboard and what it saves are the screen's. `PermanentDrawerSheet` has no back of its
own, so a handler inside it is one of the screen's, as before.

Content that is not on show takes no back there (`ContentBack` asks what a window asks before it opens). And where a host goes back on its own
(`LocalHostBackDispatcher`, a retained stack), the entry must not allow it while such a widget is open or a handler in a drawer's sheet is
enabled: the host's callback would be the newest and pop the screen under an open drawer. So the guest's `WindowBack` tells the screen
around it (`KeliverOwnBackDispatcher`, which keliver-nav's entries provide). A collapsed search bar tells nothing: Compose does not compose
its content.

No lock line changed; the only new thing on the wire is that hidden event on these four widgets. Compared with native Compose in one source
(`SharedStateTest`: the same screen and steps on both, then the values the screen reads and every text's place), through the back dispatcher
(`WindowBackTest`) and with one guest after another in one container (`GuestReplacedTest`).

## 33. MS4-23: the compatibility gate for the generated API (`keliver.compose`)

§12 planned the gate; this is what it is. It extends D2 for the generated groups, on the paths B4's `bridges`
and NF2's `engine` gates take. Q5 (2026-12-04) fixes the comparison: the whole group level in 0.5.0, with the app
components' level beside it. A finer reading (only the levels a bundle uses) stays open question 4.

- **The manifest field.** The signed manifest metadata carries `keliver.compose`, a string of comma-separated
  `<key>@<level>` items, for example `10@19,18@3,100@2,values@4`:
  - `<key>` is a group's dependency tag on the root, in decimal: core 10, coil 17, material3-pickers 18,
    material3-overlays 19 (`root.lock.json`), and an app's components group 100 (§27; the app's root gives it the tag).
    Tags, not names, because a tag is the group's identity on the wire and its root lock keeps it for ever. The
    other keys are `values`, the values lock's level (§30): a call record names producer tags of
    `values.lock.json`, which no group's level captures; and `extras`, the level of core's hand-written extras
    (§33.2), which no lock captured before it.
  - `<level>` is the level of that lock the guest was compiled against, 1 to 999,999,999.
  - Order: tags ascending, then `extras`, then `values`. Each key at most once. `values` (and `extras`) is written
    only beside at least one group (a guest that uses no generated group needs nothing of the values either).
  - No `keliver.compose` (a legacy bundle, or a guest that uses no generated group): the bundle needs no
    generated group, and the gate admits it on every host.
- **Where the levels come from: generated constants.** Every generation writes, beside the group's other files, an
  object `ComposeApi` with the group's `KEY` and `LEVEL`:
  - in the guest, `<schemaPackage>.api.ComposeApi`, with `MANIFEST_ITEM = "keliver.compose[10@19]"` as well;
  - in the host, `<schemaPackage>.composeui.api.ComposeApi`, which a host's declaration names (below).

  Each file takes a name its run already owns, in the new `api` package: `Generated<suffix>.kt` for a group,
  `GeneratedCalls.kt` and `GeneratedReplay.kt` for the values, and `Generated.kt` for an app. So the stale-file
  rules and the modules' spotless exclusions cover them unchanged.

  A product group finds its tag in `root.json` (`--root-config`), so nobody types it, and a group the root does
  not list (the prototype `gatea`) gets no constants. The values run writes `dev.keliver.calls.api.ComposeApi`
  (keliver-compose-calls) and `dev.keliver.calls.composeui.api.ComposeApi` (keliver-compose-calls-composeui) with
  the key `values`. An app's components run writes its group's pair at tag 100 into the app's own guest and host
  directories (the §27 hook: the app's lock is another project's file, and the manifest step reads the constant).
- **The library half: the Gradle plugin `dev.keliver.compose-manifest`** (keliver-gradle-plugin), applied by a guest
  that builds a Zipline bundle. Its task `keliverComposeManifest` reads every `keliver.compose[<key>@<level>]`
  string in the guest's JS main compilation output and in its JS runtime classpath (klib files and klib
  directories). It keeps the highest level per key, and writes the value to `build/keliver/compose-manifest.txt`.
  The plugin puts that value into `zipline { metadata }` as `keliver.compose`, so the manifest the compile writes
  carries it, and the signing block (`signing.gradle`) signs it with the rest of the metadata.
  - **Why read klibs.** A guest's dependencies reach it as klibs, which offer no resource channel a build can rely
    on, so the constants are what the dependency carries.
    The compiler keeps a `const val`'s string in the klib's metadata and IR string tables, byte for byte. Reading
    the resolved artifacts means the manifest names the levels the guest compiled against, from the generated
    constants, with no list in the plugin or the app. The brackets delimit the item, because those tables
    concatenate strings.
  - **Highest wins.** Code that inlined the constant (a module compiled against an older level of the same group)
    carries a lower copy. The resolved artifact is never lower, because locks only append.
  - A `keliver.compose` the app writes into `zipline { metadata }` by hand fails the build, unless it equals the
    derived value. A malformed constant string (a level out of range, a key that is neither a tag nor `values`)
    fails the build too.
- **The tools half: the index constraint.** `constraints.compose` is derived from the signed manifest, never typed
  in: `{"10": 19, "18": 3, "100": 2, "values": 4}`. It uses B4's paths: keliver-publish's `publishStatic`,
  republish and promotion, and the relay's per-request index. A malformed `keliver.compose` refuses the publish,
  as a malformed `keliver.bridges` does. The relay's legacy `/bundles/latest` route leaves out a bundle with
  `keliver.compose`, as it leaves out one whose bridges are malformed. A host from before this gate skips the
  entry, because `compose` is a constraint key it does not know (W4.5's fail-closed rule).
- **The host half: one declaration, one `admits`.** A host template declares what it renders in the H0 declaration,
  `src/line-<line>/kotlin/HostFeatures.kt`, as host-feature names:
  `KeliverHostFeatures.compose(ComposeApi.KEY, ComposeApi.LEVEL)` gives `keliver.compose.<key>@1` up to
  `keliver.compose.<key>@<level>`. This keeps H0's rule: a host declares each level it implements, so a guest can
  also ask `LocalHostFeatures` whether its host has `keliver.compose.18@1` before it uses the pickers group.
  - `BundleIndex.kt` (one file for the Android and iOS hosts) reads that set (`composeLevelsOf`): per key, the highest
    level declared with every level below it. A key with no names is level 0. The rule (`composeProblem`): every
    `(key, level)` the bundle needs has a host level at least as high.
  - **An optional group the host was built without counts as level 0** (SIZE_OPTIONS step 3): a bundle whose manifest
    needs `18@1` is refused by a host without material3-pickers. It is not drawn with an empty node.
  - At lookup, `pickFromIndex` skips an entry whose `compose` constraint the host does not meet, or whose
    constraint is malformed. At load, the manifest is refused on every path that refuses `keliver.bridges`:
    `ManifestPinningHttpClient` on the network, the crash-rollback kept copy, and the cache start's check. The
    detail is `compose refused: the bundle needs 18@3; this host has level 0` (or `… malformed keliver.compose`), and
    the report reason is `compose-missing`.
  - A 0.4-line host declares no compose names, and neither does a 0.5-line template before MS4-32 (its widget system
    is the legacy root), so each refuses every bundle that names `keliver.compose`. That is the correct answer: it
    renders no generated group. MS4-32 makes the generated root the templates' widget system and adds the
    declarations, from the generated host constants.
- **What the gate fixes.** Before it, an absent optional group's widgets were reported once (MS4-04) and drew
  nothing. The guest still bound the group's state: setters queued commands nobody acknowledged, and a suspend
  command (`sheetState.show()`) waited until its caller was cancelled. A refused bundle never runs, so neither can
  happen on a host that declares its levels. `AbsentGroupTest` now pins that the gate refuses such a bundle, and
  keeps its pins of what happens inside the gate (a host that renders without the gate: a test, or the editor's
  canvas).
- **Over-claiming.** The plugin reads the classpath, not the code that runs. Any generated-group klib on the
  resolved classpath, even an unused transitive one, puts its key into `keliver.compose`, so a host built without
  that optional group refuses the bundle. This fails safe. An adopter who chooses size options (SIZE_OPTIONS) must
  keep an unused group's klib off the guest's classpath.
- **When the field is safe to use: after the freeze.** The comparison (host level at least the bundle's) is sound
  only for frozen, append-only locks (§12). Before `v0.5.0` sets `"frozen": true`, a declaration can move to
  another group (the lock drops it) and a pre-freeze reset can put levels back to 1, so a bundle at core N could be
  admitted by a later host at core N or above that no longer has what the bundle uses. Until the freeze, **no
  bundle carrying `keliver.compose` goes to a channel a 0.5 host reads.** The alternative, if one is ever needed
  before the freeze, is a lock identity in the field (a digest of the lock beside each level), at the cost of a
  format change and of every host knowing the digests it renders.
- **Not in the first slice** (MS4-23's PR lists the rest, costed; the plan has "MS4-23's remainder after PR #404"):
  the reference app's scenarios on MS4-35's route, and a way out of the gap that a marker which is not found reads
  as "not needed", so a guest without the plugin is admitted ungated (today a 0.4-era bundle needs that, and a
  generated-API guest after MS4-32 must not have it). A guard that refuses a JS module holding a marker would
  probably find nothing, because dead-code elimination in a production compile likely removes a marker nothing
  references (unconfirmed; check on a production compile). The design to land before MS4-32's declarations:
  - the plugin **fails the build** when the resolved JS classpath holds a known Keliver generated-group klib (by
    its `unique_name`), or the project applies `dev.keliver.app-components`, and the expected key is missing;
  - for a guest built without the plugin, either the marker is made reachable from code the group always runs, or
    the Keliver guest setup applies the plugin itself (the second looks cheaper; both are left open for the row).

  The first of these, and the confirmation of the DCE worry, landed in R3 (§33.1).

### 33.1 R3: the plugin's cross-check, and a guest built without the plugin

- **The fact (confirmed on a production compile).** The plugin's functional fixture (a guest on a stand-in group
  klib plus an app-components-style `ComposeApi` of its own module) compiled both ways:

  | output searched for `keliver.compose[` | development | production |
  |---|---|---|
  | the group klib's compiled JS and its `.zipline` | 0 | 0 |
  | the guest's own module's JS and its `.zipline` (an app's components group) | 1 + 1 | 0 + 0 |
  | the signed manifest's `keliver.compose` (the plugin reads klibs, not output) | present | present |

  Nothing references `ComposeApi`, so a production compile removes the marker, and even a development compile
  removes the one of a dependency's klib. So **a check on the compiled output cannot work**, and a guest without the
  plugin cannot be detected from its output. `FixtureTest.theMarkerDoesNotSurviveAProductionCompile…` pins it.
- **The cross-check (fails closed).** `keliverComposeManifest` fails the build when:
  - the resolved JS classpath holds a klib whose `unique_name` is a known Keliver generated-group klib
    (`keliver-compose-core-compose` 10, `-coil-compose` 17, `-material3-pickers-compose` 18,
    `-material3-overlays-compose` 19, `keliver-compose-calls` `values`; the name is the part after the last `:`, with
    an optional `-js`), and no `keliver.compose[<key>@<level>]` item was found anywhere on the classpath;
  - a key the bundle module **requires** was found nowhere. The setting is `keliverComposeManifest { requiredKeys.add("100") }`
    (a `SetProperty<String>`: a dependency tag or `values`; a malformed key fails the build). It exists because the
    app's group has an arbitrary klib name, so no list can know it, and because the documented layout (USAGE.md)
    applies `dev.keliver.app-components` to the host-side module while the generated key-100 group lives in a
    sibling guest module that the Zipline bundle module depends on: the bundle module never applies the app
    components plugin. A project that DOES apply `dev.keliver.app-components` adds `100` itself (a second source of
    the same requirement). **The scaffolder writes `requiredKeys.add("100")` into the guest build for an app with
    components** (R1's job, the MS4-32 row); until then an app names it by hand (USAGE.md).

  The message names the klib or the key (and where the item should have come from) and what to do. A guest that
  uses no known group and requires no key is unaffected. The check asks that the key was found on the classpath,
  not in which klib: `crossCheck` accepts it from any klib, and the highest level wins.
  The list of known klibs is in the plugin (`ComposeManifest.KNOWN_GROUPS`), and unit tests hold it from both
  sides: the modules that carry a generated item (found by walking `keliver-*/src/commonMain`, not listed) are
  exactly its artifacts with their keys, and its numeric keys are exactly `root.json`'s dependency tags. A new group
  that ships a `ComposeApi` without a line there fails those tests. The files they read are declared inputs of the
  plugin's test task.
- **The scan reads what it needs.** Of a klib only `ir/strings.knt`, `linkdata/` and the manifest are read.
- **A guest built without the plugin: choice (b), and what it still leaves.** Choice (a) (the marker reachable from
  code the group always runs) would change generated code in every group and the generator, and it puts the string
  in the guest's JS (another copy to inline), for a case (b) covers more cheaply. But "the Keliver guest setup"
  is not a Gradle plugin today: a guest applies third-party plugins and `app.cash.zipline` (or
  `dev.keliver.zipline`) and the scaffolders (`keliver-new-publish-target`) append only the signing block. So (b)
  is **having the scaffolders and the docs add `id 'dev.keliver.compose-manifest'` to the guest build**; that
  edit reaches adopters through MS5's tools release and belongs with R1/R5 (MS4-32's templates), not here. Until
  then **a guest that does not apply the plugin gets no `keliver.compose`, and a host admits it ungated** (KNOWN_BUGS
  U50). The closure is MS4-32's (R1), in two parts: the scaffolder and docs apply the plugin to the guest and write
  `requiredKeys.add("100")` for an app with components; and a host that serves only generated groups refuses a
  bundle without `keliver.compose` (it can render nothing of it). (No host serves both schemas: owner decision D1,
  2026-12-12, the 0.5 line's host is generated-only; the 0.4 line's host stays legacy-only.)
- **Not done: always writing the field.** The plugin could write an explicit empty value, so "plugin applied" is
  distinguishable from "plugin not applied". The hosts' parser accepts it (`parseCompose("")` is an empty need), but
  the publisher's and the relay's readings of `constraints.compose` for an empty value are unchecked, and it would
  change the signed metadata of every bundle, including a guest that uses no generated group. Left for MS4-32, which
  can ask for it if its refusal needs the distinction.
- **R1 (MS4-32): what was built, and what waits.**
  - *Scaffolder.* `keliver-new-publish-target` (0.5 line only, where the plugin exists) adds `id 'dev.keliver.compose-manifest'`
    to the guest's `plugins {}` and its version beside the zipline plugin's in `settings.gradle`, staged with the signing
    block (all or nothing). It writes `keliverComposeManifest { requiredKeys.add('100') }` when the app has components,
    which it tells by a `keliver-app.lock.json` under the app or any build file applying `dev.keliver.app-components`.
    The plugin writes the field whenever a generated group's `ComposeApi` item is on the guest's JS classpath: for a
    legacy guest (keliver-material only) it writes none, but for **an app with components** (its group depends on core,
    so the field is `10@N,100@M`, and `requiredKeys` makes sure of it) and for any 0.5 guest written against the
    generated API, it does.
  - *Host gate.* `HostFeatures.servesLegacySchema` (true on the 0.4 line, false on the 0.5 line since MS4-32 slice 2) feeds `HostFacts.legacy` and
    `ManifestPinningHttpClient.legacy`. With it false, `manifestComposeProblem(null, …)` refuses with
    `compose refused: the bundle carries no keliver.compose; …` (report reason `compose-legacy`: the fix is the guest's, not the host's; network, kept copy and
    cache start) and the index lookup skips an entry with no `compose` constraint. With it true (the 0.4 line) a bundle
    without the field is admitted as legacy. No host renders both schemas, so there is no "legacy-only bundle" limit
    (`legacyOnlyBundle` was removed with D1).
  - *Not always writing the field:* not needed. "No field" on a generated-only host means legacy or no plugin, and both
    are refused; the one case lost is a generated guest using no group, which renders nothing.
  - *Done in slice 2:* the 0.5 host is the generated root (core, coil, values and icons-core shipped; pickers and
    overlays only with the scaffolder flags), its `HostFeatures.kt` declares the levels of the groups it ships
    (core, coil, values), and `servesLegacySchema` is false (D1). `HostFeaturesTemplateTest` fails the day a host
    references a group's renderers without declaring its level.
  - *Done in slice 3 (key 100 on the host).* The host scaffolders (Android, Android `--embed`, iOS; the 0.5 line only)
    ask `keliver-app-components.py detect`, the same detection `keliver-new-publish-target` calls (one implementation),
    and for an app with components rewrite the staged host at the line's seam: `KeliverLine.kt` returns the app root's
    `<Root>WidgetSystem` (core, the groups the root lists, the app's group, icons-core installed as the Keliver root
    does) and `<Root>HostProtocol.Factory`; `HostFeatures.kt`'s `generatedLevels()` adds `appComponentsLevels()`, which
    is `KeliverHostFeatures.compose(<composeui package>.api.ComposeApi.KEY, .LEVEL)` (the app's own constants, never a
    number); two files from the line's `app-components/` templates sit beside them. The names are read from the
    app's `keliverAppComponents { … }` block (literals only), the app's modules reach the host by a composite build with
    synthetic coordinates (`keliver-app:<name>`, substituted for the app's composeui and root-protocol-host
    projects), so no group or version of the app's is needed (a later `--app-components-from <group>:<version>` flag, for a
    guest app in another repository, is on the ROADMAP). Review fixes (#437): a root that lists no coil gets a host that
    declares no coil level (the widget system renders none; the line's coil declaration is removed); the block may sit in
    any build file (plugin by id, catalog alias or convention plugin), `hostDir` may be `project(':x').file('…')`, the
    protocol module is found by `redwoodSchema { type }` plus a protocol-host marker by id or alias; values with `$` and an
    unreadable `keliverGroups` are refused. **Target requirements:** the app's composeui module must be consumable by the
    host: on iOS `jvm()` as well as the iOS targets (the host's shared source set, which holds the key-100 level, also
    compiles for the JVM), on Android a `jvm()` or Android target; the scaffolder refuses when the module's own `kotlin { }`
    block lacks them. The relative `includeBuild` of an `--embed` into another repository needs the two checkouts side by
    side. Refusals, with nothing written: no readable block,
    renderers never generated, `--pickers`/`--overlays` for a root that lists no such group. A host of an app without
    components, and the whole 0.4 line, are byte for byte what they were (the 0.4.1 manifests did not move).
    Not built in slice 3: the reference app's component and the local-maven legs' end-to-end check of key 100 (slice 3b,
    after MS4-54 publishes the generator; MS4_PLAN, MS4-32 row).
  - *Slice 3b (draft PR, 2026-12-19): the route resolves the generator and the plugins from the local repository.* The
    local-maven route publishes `keliver-compose-generator` (tool mode), `keliver-compose-annotations`, the tooling the
    schema and generator plugins run and every plugin marker of `keliver-gradle-plugin` into its disposable repository, and
    the reference app's nine component modules (design §27's layout, `reference/inventory/app-0.5`) apply
    `dev.keliver.app-components`, `dev.keliver.schema` and the generator plugins from there (an exclusive filter for exactly
    those ids; the fork's `dev.keliver.zipline` stays Maven Central's). The first real Gradle build of a scaffolded components
    host passed on that repository (Android, locally); `generateKeliverAppComponents`, `checkKeliverAppComponents` and
    `compileKotlinJs` ran on the published generator, and a leg checks that v1's signed manifest names `100@<the app
    lock's level>`. No change to the plugin or the scaffolders was needed. **The local-maven legs' first runs (emulator
    and simulator) still gate the freeze.**
  - *Limits of detection (U50):* detection (`keliver-app-components.py detect`, shared by the publish target and the host
    scaffolders) is a `keliver-app.lock.json` under the app or a build file naming the plugin id (comments stripped). It
    misses an app whose lock was renamed (`lock = …`) AND that applies the plugin through a version-catalog alias or a binary
    convention plugin; the publish target then writes no `requiredKeys` (the plugin still writes `100@M` when the group is
    on the classpath; only the fail-closed check is lost) and the host scaffolders write a host without key 100. An app
    detected by its lock but applying the plugin by alias is fine: the host scaffolders read the `keliverAppComponents {` block
    wherever it sits, whatever applied the plugin. A wrongly detected app fails its build loudly, and the line is removed by
    hand. The detection's own crash exits 2 and the scaffolders refuse on it (only exit 1 means "no components").
  - *Freeze (§33) — what this change does, and the guard (maintainer's ruling 2026-12-09; the owner may overturn).* After
    this change a scaffolded 0.5 app with components, and any 0.5 guest with a generated group on its classpath, publishes
    bundles carrying `keliver.compose`; there is no publish-side refusal. The guard is: (i) no 0.5 libraries reach Maven
    Central before 0.5.0, whose release IS the freeze, so such a bundle can only come from local-maven or snapshot builds
    (CI and the owner's dev apps); (ii) **at the freeze** every channel that may hold one is reset (MS4_PLAN C3a); (iii) a
    0.5 host that declares levels would admit them, so **MS4-32's declarations must not admit a bundle built before
    the freeze**. Owner decision D2 (2026-12-12) amends this: the declarations land before the freeze, on the conditions
    in "At the freeze" below (the channels that may hold such a bundle are reset, MS4_PLAN C3a), so today the 0.5 line's
    host declares the levels of the groups it ships.

### At the freeze

Before `"frozen": true` is set at v0.5.0, reset every channel that may hold a bundle with `keliver.compose` (CI's
local-maven stores, dev apps on local-maven or snapshot 0.5 libraries): delete the bundles or republish them from the
frozen locks. This is the 0.5.0 release checklist's row C3a (MS4_PLAN).

**Amended (owner, 2026-12-12, MS4-32 slice 2): the declarations landed BEFORE the freeze**, in the 0.5 line's
`HostFeatures.kt` (`generatedLevels()`: core, coil and the values lock always; pickers and overlays only when the
scaffolders' `--pickers` / `--overlays` shipped them), under three conditions that replace "after": (1) C3a lists every
channel to reset at the freeze (the owner's dev apps built on local-maven or snapshot 0.5 libraries, the self-hosted
emulator and simulator caches, CI's local-maven stores, which are per run already); (2) no 0.5 artifact or tools release
ships before 0.5.0, so no host with these declarations exists outside those channels; (3) a 0.5 host is never pointed at a
persistent channel. The 0.5 line is generated-only (`servesLegacySchema = false`, D1); the 0.4 line stays legacy and
declares none.
- **The plugin follows both IDs.** `withId("app.cash.zipline")` fires for the fork's `dev.keliver.zipline` too (the
  fork's jar declares both); `FixtureTest.theForksPluginIdWiresTheManifestToo` applies the adopters' ID.

### 33.2 Hand-written extras: the `extras` key (MS4-23, from the review of PR #405)

- **The gap.** Core's extras are the hand-written widgets and modifiers of core's schema, tags from 500 (`Extras.kt`,
  `ExtraSlotPlaceholder.kt`; §14). On main: widgets 500–507, modifiers 500–515 (515 is MS4-47b's `ExtraTransformable`,
  #433); MS4-47c adds modifiers 516–517 and regenerates the lock. They are outside `core.lock.json`, so adding one, or adding a field to one (511 gained its actions in
  MS4-45 slice 2 and its scroll ranges in MS4-45d), does not move core's level. A host built before the change admits
  the bundle and then:
  - drops an unknown extra modifier (it reports the tag once, MS4-04). Semantics (511, 512) are then simply missing,
    and nobody sees it;
  - throws on an unknown extra widget (502, 503, 505–507) while it applies the batch that creates it, which takes
    down the whole content (`Extras.kt`'s note on 502);
  - ignores a field it does not know on a modifier it does know (`Extras.kt`'s note on 511: no range).
- **Three routes, and the one taken.**
  - *(a) A host feature per extra* (D2's `keliver.press@1`, `keliver.focus@1`, `keliver.animatedContent@1`): every host
    admits the bundle, and the guest asks `LocalHostFeatures` where it uses the extra and falls back. This is not a
    gate. A guest that does not ask fails silently (511 and 512 ask nothing), a new field needs a new feature version
    that the guest must also ask about, and a second mechanism decides whether a bundle works on a host. The
    features stay for what they are good at: a guest choosing a fallback (press → click) on a host the gate has
    already admitted.
  - *(b) Count the extras in core's level*: no new key, but `core.lock.json` belongs to the generator (derived from
    Compose's API and checked by `checkAppendOnly`). The generator knows the extras only by name (`core.json`'s
    `extras` and `extraModifiers`), not by tag or field, so the lock would hold entries whose source it does not
    read, and an extras change would move core's level when nothing generated changed.
  - **(c) Chosen: an `extras` key in `keliver.compose`, with its own lock**, as the values lock has `values` (§33: a
    lock that no group's level covers). There is still one field, one `admits` and one rule, and an extra changes the
    number the gate compares.
- **The lock: `keliver-compose-generator/core-extras.lock.json`**, checked in. The core run writes it; nobody edits it
  by hand. Its source is core's schema API file `keliver-compose-core-schema/keliver-api.xml`, which
  `redwoodApiCheck` holds equal to the schema sources: every `<widget>` and `<modifier>` with tag 500 or above, with
  its members (a widget's properties, events and children by kind and tag; a modifier's properties by name, which is
  how its JSON names them) and each member's type. The names must also be exactly `core.json`'s `extras` and
  `extraModifiers`, with the `Extra` prefix.
  - `level` (1 when first written; a pre-freeze reset is a deleted lock, as for the product locks, Q2), and per entry
    `since` and per member `since`.
  - **What moves the level** (by one per run, however much changed): a new extra, or a new member of an existing
    one. Both get the new level as their `since`. Nothing else moves it: a host renderer's change with the same wire,
    or a KDoc change, does not.
  - **Refused at every run, before and after the freeze**: a removed extra or member, a changed tag, kind or member
    type. Each of these changes the wire that bundles carry: add a new member or tag instead. A run whose
    `keliver-api.xml` is older than the schema (an extra in `core.json` that the XML lacks) fails and says to run
    `redwoodApiGenerate` first.
  - **Consequence, stated outright (accepted by the owner 2026-12-16, with "refuse, not limit" for the new key and
    the `extras` key added before the freeze).** Adding a property to an EXISTING extra
    modifier moves the extras level, so it REFUSES every older host, though such a host would in fact ignore the new
    field and still apply the modifier (`SemanticsWireJsonTest` decodes 511 with an unknown key through
    `zipline.json`, as `RealTreehouseApp` does). That is "refuse, not limit" (Q5) applied to the new key: the host
    would silently drop the new semantics. It changes the freeze policy written in that test ("a property may be added
    to a modifier"): after the freeze, adding one refuses every older host. Changes inside a JSON-in-string member
    (511's `actions`, 505's `transition`) need a new member (U68: their declared shape is locked as text, §33.3). Defaults
    are recorded (U67) and two PRs that each add an extra cannot share a level (U69): both in §33.3.
- **Pre-freeze reset (2026-12-16).** Level 1 never shipped, so the lock was deleted and regenerated at level 1 when
  main's 515 arrived (§33.2's "a deleted lock"), rather than moving to level 2, and again when main's 516
  (`ExtraAnchoredDraggable`, MS4-47c, PR #455) arrived.
- **The constants.** Core's run writes a second object, `ExtrasApi` (`KEY = "extras"`, `LEVEL`, and in the guest
  `MANIFEST_ITEM = "keliver.compose[extras@N]"`), beside `ComposeApi` in the same two files (core's guest
  `api/Generated.kt` and host `composeui/api/Generated.kt`). So the files keep their owner and spotless exclusion,
  and every klib that carries core's item also carries the extras item.
- **The field.** The grammar becomes `<tag>@<level>`, `extras@<level>` or `values@<level>`. The order is tags
  ascending, then `extras`, then `values`, for example `10@27,extras@1,values@4`. `extras` is written only beside a group (it
  comes with core's klib). The plugin reads the item as it reads the others, and its cross-check requires
  both `10` and `extras` from a classpath that holds core's klib. The publisher and the relay (`signedCompose`), the
  hosts (`BundleIndex.kt`, Android and iOS) and `KeliverHostFeatures.compose` accept the key.
- **The host.** The 0.5 line's `HostFeatures.kt` declares `KeliverHostFeatures.compose(ExtrasApi.KEY, ExtrasApi.LEVEL)`
  from core's host constants, beside core's own level. `HostFeaturesTemplateTest` fails if a line declares core
  without the extras level.
- **A host one extras level older refuses the bundle.** It does not limit it and report. This is the group rule (Q5,
  the whole level), and the detail is `compose refused: the bundle needs extras@N; this host has level N-1`
  (`compose-missing`). At lookup the entry is skipped, so the host keeps the bundle it has, or takes an older entry
  that it meets. Limit-and-report is what happens today without the gate, and it cannot be made safe: an unknown
  extra widget throws in the batch, and the report would arrive after the user had seen the screen without its
  semantics. A host from before this key exists reads `extras@N` as a malformed `keliver.compose` and refuses too.
  That fails closed, and no such host exists outside C3a's channels (D2's conditions).
- **Over-claiming, as for a group.** The level comes with core's klib, not with the extras a guest uses. Every
  bundle built on a core whose extras level moved is refused by hosts below that level, even if the bundle uses no
  new extra. This is the same today for core's own level. The finer reading (only what a bundle uses) stays open
  question 4.
- **At the freeze.** The extras lock is append-only, with no `frozen` flag (as the values lock). It is copied with
  the others to `keliver-compose-generator/src/test/resources/product-0.5.0/` (MS4_PLAN section 3), and a test then
  holds every later lock append-only against that copy (it passes vacuously until the copy exists). Its pre-freeze
  levels may be reset (by deleting the lock), so a pre-freeze bundle carrying `extras@N` is on C3a's reset list with
  the rest of `keliver.compose`.

### 33.3 Hardening the extras lock before the freeze: defaults, JSON shapes, a shared level (MS4-23; KNOWN_BUGS U67, U68, U69)

Three holes the review of #457 found in §33.2's lock, closed before the freeze. None moves the level (the checked-in lock
stays at level 2; it gains two kinds of text).

- **U67: defaults are recorded, from the sources.** `keliver-api.xml` carries no `default=` for a modifier member, so the lock
  could not say whether a bundle built before a member existed still decodes on a newer host (`MissingFieldException` in
  `decodeFromJsonElement` when the bundle's modifier omits a required field). Core's run now also reads the schema SOURCES
  (`--extras-source`, `keliver-compose-core-schema/src/main/kotlin/dev/keliver/compose/core`): for every `@Widget(n)` /
  `@Modifier(n)` data class with a tag of 500 or more it reads each constructor parameter and whether an `=` follows its type
  (comments, strings and lambda types are skipped: `ExtrasLockTest.theSourceReaderSeesDefaultsThroughCommentsStringsAndLambdaTypes`).
  The lock's member gets `default`. Rules at every run:
  - a NEW property (modifier or widget) of an EXISTING extra needs a default, else generation fails naming the extra and the
    member (`extra modifier 511 (ExtraSemantics) gained the member property:zNew (zNew) without a default …`). A new extra, and
    events and children, are exempt: a host that does not know the extra refuses the bundle on the level, and events and
    children carry no value an older bundle must supply;
  - a default may be added later, and may not be lost (`lost its default: add a new member instead`);
  - a class or member the sources do not declare (the XML and the sources disagree) fails too.
  Existing members that have no default stay as they are: the level they sit at never shipped.
- **U69: CI refuses a level that two pull requests share.** `scripts/keliver-lock-levels-check.py` compares every
  `keliver-compose-generator/*.lock.json` (each group's and the extras lock) with the base branch's tip, which a pull request's
  merge ref already contains: every `since` that the head has and the base does not (an entry, a member, a wire field) must be
  GREATER than the base's `level`, and a `since` that exists on both must be equal. Two pull requests that each add an extra both
  write level 3; the second to meet main's tip finds its additions at a level the base already holds and fails, whether git
  merged the locks without a conflict or someone resolved one by keeping both. The fix is the ordinary one: merge the base,
  regenerate (the lock moves to the next level), commit. It runs in the `Compose-generated group is fresh` step (pull requests
  and a push to main, against `github.event.before`, skipped when that sha is all zeros or cannot be fetched, and on a force-push, whose previous tip need not be an ancestor; the step fetches the base sha, as the job's checkout is shallow), after `scripts/keliver-lock-levels-check-selftest.sh`
  (its cases on a throwaway repository, run by `scripts/keliver-lock-levels-check-selftest.sh`: next level passes; the base's level refused for an entry, a wire field and an extras
  member; a changed `since` refused; a clean reset, a new lock and a frozen lock at its own level pass; a lower level that is
  not a clean reset and a reset of a frozen base are refused). **A lower `level` than the base's is passed only as the pre-freeze
  reset** (C3a), a release step that regenerates every lock at level 1: the head must be at level 1 with every `since` and wire
  field 1, and the base lock must not be `"frozen": true`. A frozen lock refuses any lower level, so deleting and regenerating
  it cannot slip through. The guard compares `since` stamps only, and a push to main runs it against the previous main tip, so a
  collision that two pull requests merged on old green checks fails main at once (it detects after the merge; it does not prevent it).
- **U68: a JSON shape is locked as text, by the line the schema declares.** A string member that carries JSON (511's `actions`,
  505's `transition`) is `kotlin.String` to the lock, so a new action kind or key moved nothing. Two routes were costed:
  - *Read the shape.* The shapes live in the guest's encoder (`SemanticsActions.toJson`, the animation codecs) and the host's
    decoder (`parseActions`, `decodeContentTransform`): hand-written code in two modules the generator does not read, so
    reading them means a parser for each, or moving the shapes into schema types (a wire change, before the freeze, for two
    members). Not cheap.
  - **Chosen: a declared line, locked.** The member carries a `@jsonShape <one line>` marker in the comment above its
    constructor parameter (`Extras.kt`); the lock records it as `jsonShapes` (`<kind>:<tag>:<member key>`), and a changed or
    removed line is refused (`changed its JSON shape from … to …: add a new member`). A marker on a name that is not a member
    fails too. Today 511's `actions` and 505's `transition` carry one. **What it does not do:** it cannot see the encoder, so an
    author who changes the code and does not touch the line changes nothing the lock can see. The line is the contract (the
    KDoc already said it in prose, and now an edit to it is refused rather than silently accepted); the encoder and decoder
    tests are what hold the code to it. Members added later that carry JSON take a marker in the same change. `boundsTransform`
    (518) has none yet: its spec is slice 2's, and it gets the marker with it. The recorded-block members (`block`) are covered by
    the values lock's `scopes` tags, and the focus members' strings are names, not JSON.
- **For the freeze procedure.** The pre-freeze reset still deletes the lock and regenerates it at level 1; the regenerated lock
  carries `default` and `jsonShapes`, and the guard passes the lowered level as a reset. Nothing else in the steps changes.

## 37. MS4-51b slice 1: per-frame value lambdas, the binding

The mechanism of [`PER_FRAME_LAMBDAS.md`](PER_FRAME_LAMBDAS.md) (run-time probing, §3.1), in the product, with its first
three bindings. A K12 value lambda (`progress = { … }`, `offset { … }`) no longer crosses as values the guest re-sends:
the guest runs it against probe values of the ONE animated input it reads, recognises its form, and sends the form once;
the host evaluates the form each frame against its own run of that animation. Nothing crosses while the input moves.

**What landed.**
- **The emitter class** (§2.2's one emitter per mechanism): a function type the generator maps to a per-frame binding
  (`TypeMap.perFrame`: `() -> Float` and `Density.() -> IntOffset`) classifies as a value whose wire type is
  `PerFrameForm`. The guest stub calls the probe (`perFrameFloat(site, lambda)`, `perFrameIntOffset(site, lambda)`) and
  sends its result; the host renderer passes Compose `rememberHostPerFrameFloat(form)` /
  `rememberHostPerFrameIntOffset(form)`, a lambda Compose reads in its own phase (draw for the indicators, placement
  for `offset {}`), so a moving input invalidates that phase only, as natively. A group opts in with
  `"perFrameBindings": true` in its config (core only; a dependency group with `base` may not); without it the K12
  stubs of MS4-09 stay.
- **Declarations bound:** `LinearProgressIndicator(progress: () -> Float, …, gapSize, drawStopIndicator)`,
  `CircularProgressIndicator(progress: () -> Float, …, gapSize)`, `Modifier.offset(offset: Density.() -> IntOffset)`
  and `Modifier.absoluteOffset(…)`. The overloads Material 3 deprecates stay error stubs naming these.
- **The probe runtime** (`keliver-compose-values`, `dev.keliver.compose.perframe`): discovery at rest, the ladder to
  ±2^24, the repeat, segmentation and bisection on the bits (at most 4 corners), rounded forms from their steps,
  validation at two irrational fractions of every gap and 16 usual-range points; tolerance 4 ULPs of the largest term
  (a rounded value may be one off within that tolerance of a half). The probe mode is a branch in the read log's
  getter (Q3, §8 of the note): only the chosen input answers, with the probe value, and nothing is appended to the log;
  any other hooked read aborts the call. The whole run is one `Snapshot.observe` with a write observer (a write is an
  error); its reads merge into the composition's own observer, so **a change of guest state the lambda reads
  recomposes the caller, which probes again** and sends one batch (MS4-51a's read observer).
- **The host evaluator** (`keliver-compose-core-composeui`, `PerFrame.kt`): the form's input is the guest's animated
  reference run here by the same code the animated references use (`animatedFloatState`/`animatedDpState`, split out of
  `Float.animated`/`Dp.animated`). Per frame: one snapshot read, a segment lookup (at most 4 comparisons), one multiply
  and one add in `Float`, an optional `roundToInt()`.

**The wire** (`PerFrameForm`, version 1; a hand codec in `keliver-compose-values/…/wire/PerFrameForm.kt` with golden
tests in `PerFrameFormTest`; the schema property's type is `dev.keliver.compose.wire.PerFrameForm`, so the lock
records it by name):
```
{"v":1,
 "in":{"anim":<AnimatedRef>,"t":"f"|"dp","to":<target>},      absent: a constant form
 "out":[ {"k":c} | {"pass":true} | {"lines":[[b]|[s,b],…],"cuts":[x1,…],"r":true?} ],
 "ctor":"IntOffset"?,                                           absent: one Float
 "fb":[…]}                                                      the value at rest, per component
```
A `lines` component has one more piece than cuts; `[b]` is a constant piece (exact), `[s,b]` is `s*x+b` in `Float`;
`"r"` rounds (`roundToInt()`, one line only in this version). The host's decoder is closed: an unknown key or kind, a
version other than 1, cuts out of order, more than 5 pieces, a non-finite number (checked after rounding to `Float`, so
`1e39` fails on Kotlin/JS too), a rounded form with a corner, or a component count that does not match `ctor` is a
`PerFrameFormException`; the host then draws `fb` and reports once (`reportMismatchOnce`). A later grammar raises `v`.

**The forms supported**: a pass-through, a straight line (`1f - p`, `lerp(a, b, p)`, `p * 120f + 8f`), up to 4 corners
between straight or constant pieces (`coerceIn`, `abs`, a pager transform), constants, and `roundToInt()` of a straight
line (each `IntOffset` component); a `Dp` input as well as a `Float` one; a lambda that reads no animated value is a
constant form.

**Debug and release** (the maintainer's ruling, 2026-12-09). In a debug build (its host declares
`keliver.animationAudit@1`, MS4-21's debug feature) every refused lambda throws `PerFrameLambdaException` at the
composition. In a release build the stub sends the value at rest as a constant form and reports once through
`AnimationMismatches`: an over-the-air screen must not crash on a form only production reaches. The build comes from the
host's features, never from what the lambda read (the verify review of #422 found a remote-field-only lambda, a plain
`var` and a write reported in a debug host, because only an animated input carried the mark):
- A widget stub is a composable call: it passes `perFrameDebugHost()` (the composition's `LocalHostFeatures`) to the
  probe, which throws or reports at once.
- `Modifier.offset { … }` is made outside a composable call, so its probe cannot read the features: the refusal waits in
  the guest, and the next widget stub's `rememberModifierEvents` settles it with its composition's features
  (`settlePerFrameRefusals`). That is the NEXT stub to compose after the modifier is made, usually the one the modifier is
  passed to, but not necessarily (a wrapper composable may compose another stub first; the refusal is a global, so any
  stub's composition settles it with ITS host features). A hand-written composable settles it only through
  `rememberModifierEvents` (the extras' `Shimmer` did not until the review lows of 2026-12-13); a modifier no stub
  follows is not settled at all. The check is one global read per stub. On the host, an input whose animation cannot be set up (a spec it cannot decode, an infinite
transition without its spec) draws `fb` and reports once, as a form it cannot decode does.

**The messages** (every one pinned in `PerFrameProbeTest`; each ends by saying the lambda runs a few hundred times when
probed, so it must be free of side effects); each starts "Keliver: `<site>` reads the animated value '<label>' (<kind>),
but …":
- not piecewise-linear: "its result is not a form the host can evaluate each frame: it curves between the probes (…)",
  then the forms the host evaluates and the alternatives (an easing spec; a plain value computed in composition);
- more than 4 corners, and a rounded value with a clamp or a corner: the same, with that detail;
- a jump: "it jumps from a to b at input ≈ x: a branch (`if`). … use `coerceAtLeast`/`coerceIn`, or branch on guest
  state, which the host follows";
- two inputs, at rest or only at some inputs (also when the second read's abort is caught by a `try` in the lambda):
  "it reads two host values (…). A per-frame lambda may follow one host value; …";
- an unobservable read: "it gave a and then b for the same input: it reads something the guest cannot observe (a plain
  `var`, a clock, a random number). Keep it in `mutableStateOf`, or pass the value itself";
- a write: "it writes guest state; a per-frame lambda only reads";
- a throw at some input, a non-finite value, and a colour read (a colour that follows an animation is
  `animateColorAsState`'s, passed to a colour parameter);
- a remote object's field (the maintainer's ruling, 2026-12-09: refused now, as allowing it later is compatible and
  forbidding it after 0.5.0 is not): "it reads a field of `SwipeToDismissBoxState`, which the host reports at most once a
  frame … not in this version; use the host's own widget for a visual that tracks the gesture".

**The fit's snap** (the note's §3.1, the maintainer's ruling): each sloped piece takes the `Float` slope and intercept
within ±2 ULPs of the fitted ones that reproduce the most probes bit for bit in the host's arithmetic (ties: more check
points matched, then the smaller error). An affine form comes out with exactly its coefficients.

A K7 slot whose type has a host-state parameter stays a compile error with MS4-09's message
(`RemoteStubMessageTest`-style compile test in `SlotEmitTest`); the K12 parameters not bound here keep theirs.

**Tests.** `PerFrameFormTest` (6: goldens, the host's reading, clamp bounds exact, the closed decoder, the fallback,
equality) and `PerFrameProbeTest` (22: every form, every message, the read log untouched, guest state seen by the
caller's observer, the snap's dense bitwise sweep, the release fallback, the remote-field refusal), on the JVM, Kotlin/JS
(Node), wasm and the iOS simulator. Same-source, `PerFrameTest` (core-composeui, JVM and the iOS simulator, 6): the
progress bar and ring, the offset and absolute offset in both directions, and the offset that reads guest state with
three changes mid-animation, frame by frame (every 16 ms) against native Compose; 0 change batches while the host
animates, exactly one per change of the guest state; the curve fails with its message in a debug build and draws its
value at rest with one report in a release build. Every gate is at 0 differing pixels on the JVM and the iOS simulator:
progress 31 frames, offset 61, offset reading guest state 43. The progress gate asserts the exact forms (`{"pass":true}`
and `{"lines":[[1],[-1,1],[0]],…}`). It draws native and guest in two sessions at the same window position: Skia
rasterises an arc's edge pixels by its window position, and `nativeArcsTwoHundredPixelsApartDifferOnTheirOwn` shows
native Compose differing from itself 200 px to the right on exactly the 2 frames (352 ms: 11 pixels, 400 ms: 33) the
first version of the gate reported. `PerFrameIngestTest` (portal-ingest): both lambdas read as RawCode (MS4-29), the
screen round-trips byte for byte and an edit elsewhere is surgical.

**Cost, for MS4-20d.** A Float form costs 230–330 lambda calls to recognise, an `IntOffset` form about 440 (each
component is fitted from its steps); the JVM runs them in well under a millisecond. A target change re-probes in full
(the input's usual range moves with its target), and so does each change of guest state the lambda reads: a lambda that
reads guest state written every frame (a drag offset kept in guest state) probes every frame. That is the per-site
budget of the note's §9.3, not built. **Probe time on QuickJS and on the A12: not measured** (no device runs in this
slice).

**What remains (costed, MS4-51b's remainder, about 4.25 of the note's 8.5 days):**
- **The debug-build sampled check** over `keliver.animationAudit@1` with versioned samples (the release fallback landed
  in the fix round). 0.5 day.
- **Probes after the first frame, remembered** (§6 and the probe gate; remembered probes and the budget DONE in §37.1,
  probing after the first frame still open): probes run at composition and on every
  recomposition of the caller (the stub does not remember the form); remember it keyed on the lambda and the states its
  probe read, draw the value at rest first and probe after, with the per-site budget (a stub that re-probes more than N
  times a second falls back to sending values). 0.5 day.
- **Remote-object fields as inputs** (`SwipeToDismissBoxState.progress`, G2's per-field metadata, the registry): 1.5
  days (the note's 0.5 + 1). DONE in §37.1.
- **`graphicsLayer {}`'s layer-phase setters**, by perturbation (G3's recorded scope): 0.75 day.
- **`Density`'s members** inside `offset { }` (`8.dp.roundToPx()`): the guest's `Density` has none, so a lambda that
  converts units does not compile; the probe density and the host's need the same scale, and the form gains the density
  as a constant. 0.25 day.
- **Kotlin/JS in QuickJS** (the note's day-0 gate on the guest's real engine), the probe's time there, and the iOS
  simulator's bitwise no-FMA table: the JS run here is Node's. Kotlin/JS computes `Float` arithmetic in `Double`, so the
  lambda's `p * 0.3f + 0.1f` rounds once where the host's `Float` multiply and add round twice: on Node the probe test
  measures 1 431 inputs of the dense sweep an ULP apart (within the tolerance; the snap still picks `0.3f` and `0.1f`, so
  the host computes native Compose's `float32` result). The check repeats that on QuickJS. 0.5 day.
- **Int constants beyond 2^24** lose precision in a Float line (an offset of 16 777 217 px); refused or carried exact:
  part of the above.

**The wire after 0.5.0** (review of #422): remote-object inputs need a new kind of `"in"` and `graphicsLayer {}` new
output kinds (and a new modifier tag), so both are a `v` 2 and a new core lock level, as this section's rule says;
`Density`'s members need no wire change, but the guest's `Density` must carry the host's density and a density change
must re-probe.

### 37.1 MS4-51b slice 2a: remote-object fields as per-frame inputs; remembered probes

Slice 1 refused a remote object's field inside a per-frame lambda (the maintainer's ruling of 2026-12-09: refusing first
is compatible, allowing later is additive). This slice allows the fields the generator flags, and stops probing on
recompositions that change nothing. Ownership: the probe runtime and the input side of the wire are this slice's;
`graphicsLayer {}`'s setters, `Density` and the `absoluteOffset` stub rule are slice 2b's (output side).

**Which fields are inputs: metadata, not a type** (the note's §3.1 step 1, review M1). The group config lists them,
`"perFrameFields": ["<class>#<member>=<lo>..<hi>;<usual lo>..<usual hi>", …]`: the field's domain (the ladder never
leaves it, so a lambda that validates its input is not refused at ±2^24) and its usual range (the ladder's dense part).
Core lists `SwipeToDismissBoxState#progress` (domain and usual range 0..1) and `SwipeToDismissBoxState#requireOffset()`
(±2^24, usual ±1000 px). A member is either a `Float` field or **a no-argument `Float` function that is a field in
disguise** (`requireOffset()`, which slice 1's proxy stubbed as "returns a value synchronously"): the proxy gets a real
`requireOffset()` that reads the host's last report (observed from its first read, as a field) and throws Compose's
`IllegalStateException` when there is none, as Compose throws before the anchors exist. The metadata is lock-tracked:
each listed member is a `types` line of the class's lock entry, `"@perFrame.<member>": "<lo>..<hi>;<ulo>..<uhi>"`, and
a function member is a crossing member with its own tag. Both append, so core's lock gains a level (28 on this base); a
changed range is a changed `types` line, which `checkAppendOnly` refuses (a lock reset is the only way to change it).
An unlisted field (`currentValue`, `dismissDirection`, `targetValue`) is **an ordinary read** inside a per-frame lambda:
observed, a constant of the form, re-probed when the host reports a change (one round trip late, the note's
`CanScrollSample` case). No field is refused any more; slice 1's "remote field" message is gone with its rule.

**The guest.** `RemoteObject.perFrame(member, PerFrameField(…))` (the generated factory calls it) records the metadata. In
probe mode `RemoteObject.read` of a listed member goes to the probe, not to the field map: at discovery it returns the
newest value known **without observing it** (`peek`; when there is none, 0 clamped into the domain, so a
`requireOffset()` before the first report probes instead of throwing) and records `(object, member)` as an input; at a
probe it returns the probe value for the chosen input and aborts for any other (slice 1's rules, unchanged: one input,
any second hooked read is the two-input error, animated or remote alike). Nothing a probe does marks a listed field
observed, so **the guest is never told the field per frame**: the traffic the binding removes. A listed field read
outside a probe is an ordinary observed read (a captured value; its report is the remainder).

**The wire: `PerFrameForm` version 2, only where needed.** A form whose input is a remote field is written
```
{"v":2,"in":{"remote":{"obj":"r4","cls":9,"m":1}},"out":[…],"ctor":…?,"fb":[…]}
```
`obj` is the guest's object id, `cls` its class tag (`RemoteObjectWire.type`), `m` the member's lock tag. Every other
form (animated input, constant) is still written as version 1, byte for byte as slice 1 wrote it, so nothing a v1 host
evaluates changes. The decoder reads versions 1 and 2 and stays closed: a `remote` input in a version-1 form, an unknown
key in `remote`, a non-integer `cls` or `m`, or both `anim` and `remote`, is a `PerFrameFormException`.
**What an old host does.** A bundle compiled against level 28 names `10@28` in `keliver.compose`, so a host below it
refuses the bundle (MS4-23's gate; the whole-group level of Q5), whatever forms it sends. Where no gate runs (a test
host, the editor's canvas on an older build), a v1-only decoder meets `"v":2`: `PerFrameFormException`, the host draws
`fb` (the value at rest) and reports once (`reportMismatchOnce`), as for any form it cannot decode.

**The version rule** (the maintainer, 2026-12-15): a form is written at the lowest version that carries it, so every
form slice 1 knew stays version 1 byte for byte. Slice 2b's output kinds (`graphicsLayer {}`) share version 2 if both
slices land before the 0.5.0 freeze (no released host knows version 1 alone: the lock level gates the bundle), and take
version 3 if 2b lands after it.

**The host: a registry by guest id, read in the phase that reads the value.** `RemoteHost` registers `(id → class tag,
real state, dispatcher)` in a `HostRemoteObjects` registry while it is composed, and removes its own entry when it leaves;
only a class whose dispatcher has per-frame members (`hasPerFrameMembers`, generated with `readFloat`) registers (a focus
requester's id can be shared by several widgets, and nothing would read it). The registry is observable state (a snapshot
map), so a form whose lambda looks the id up before the state registers is re-run when it does. It is **per root**, kept in
the root's `RootObjects` (§41: provided by `ComposeWidgetChildren.Render`, the production root, and by `ScopedChildren.Render`
for a core-only root), so a state bound in one slot (a `Scaffold`'s content) reaches a form in a sibling slot (its `topBar`),
and two roots never meet (ids are a guest's own, `r1` in every guest). A lookup that misses is not answered from elsewhere.
Outside any root (a host that renders widgets without `ComposeWidgetChildren`) a process-wide default serves both the
registering widget and the reading form. The renderer passes Compose `{ form(read()) }`, where `read()` is the
dispatcher's typed reader (`readFloat(state, member)`, generated per class for the listed members: `state.progress`; no
JSON, though the `Float` is boxed on the JVM by the function types it passes through, as slice 1's `State<Float>` path
already did). Compose reads it in its own phase (draw for a progress indicator, placement for `offset {}`), so a swipe
re-places or re-draws without recomposing, as natively, and **nothing crosses while the gesture runs**. An id not
registered, a class tag that does not match, or a reader that has no value (`requireOffset()` before the anchors: Compose
throws there) draws `fb`, with no report (a host widget that left while the guest's object lives, a hoisted state read by
a bar elsewhere, draws `fb`, where Compose would keep the last `progress`: U57).

**Remembered probes.** Slice 1 probed on every recomposition of the caller. Now each probe is a `derivedStateOf` over the
lambda, cached by the lambda instance (Compose's strong skipping keeps a lambda instance while its captures are the same):
it is recomputed only when a snapshot state it read changed (guest state, an animated target, a discrete host field), so a
recomposition that changes none of them costs one cache lookup. An animated input whose spec or label changed without its
target also re-probes (the form carries them). The cache is bounded (the most recent 256 lambdas), and since 0.5.1 a lambda's probe
goes with the last place that sends it (§37.8). **The per-site budget**
(the note's §9.3): a call site (the lambda's class: one per lambda literal, not the parameter text every
`Modifier.offset { … }` shares) whose remembered probe runs AGAIN more than 30 times within one second (the guest's
monotonic clock) reports once through `AnimationMismatches`, naming the parameter text and the count, and keeps probing:
a lambda whose guest state changes every guest frame (a drag offset kept in guest state, the note's row 11) is the case.
**Measured limit (this fix round): Kotlin/JS gives every function the same class**, so in the production guest (Kotlin/JS
on QuickJS) all call sites pool into one budget (the JVM and Kotlin/Native give each literal its own class); the pool
is still re-probes only, so the false report of a list composing its items is gone on every platform, but two sites
that each re-probe 16 times a second report together. A per-site key on JS needs the stub to pass one (the generator's
call-site position: a follow-up, 0.25 day). A new lambda instance (a list composing its items, a fast scroll) is a first probe and does not count; a window that
stayed within the budget lets a later excess report again (review of #451, M2); the report goes to the sink directly,
because `AnimationMismatches.report` drops a message it already sent and this one always reads "31 times" (a test sends a second).
Falling back to sending values (the note's option) is not built: it would change pixels, and the report says what to do.
**Not built here: probes after the first frame** (a release build drawing the value at rest first): the remainder, with
the A12 timing that decides it.

**The gate** (`PerFrameTest.aSwipeDrivesItsBarAndMarkerFrameByFrameAndSendsNothingWhileItRuns`, same source, native and
guest each in its own session): `PerFrameSwipePanel` holds a `SwipeToDismissBox`, a bar on `{ state.progress }`, a
marker on `offset { IntOffset(state.requireOffset().roundToInt(), 0) }` and a bar on an animated value. The animated
bar's target changes, a finger drags the box 12 px a frame for 10 frames, lets go, and the box settles over 30 frames:
41 frames compared, 0 differing pixels, 0 batches from the drag's start, on the JVM and the iOS simulator. The forms
crossed are pinned: progress a v2 pass-through of member 1, the marker a v2 `IntOffset` of member 9 (a rounded
pass-through in x, 0 in y), the animated bar a v1 form. On the iOS simulator the marker's intercept is 2^-25, not 0: the
guest probes there in Kotlin/Native, whose `Float.roundToInt()` (`floor(x + 0.5f)`) steps one ULP below 0.5, and slice
1's rounded fit reads the intercept from the step (a slice-1 trait of the fit; pixels equal). `AnchoredDraggableState` is not on main (MS4-47), so the `SwipeToDismissBoxState` stands in for it; its
`requireOffset()` is the same reader.

**What remains after slice 2a (costed):**
- Probes after the first frame, in a release build (draw at rest, probe after; the budget's fallback): 0.5 day. The
  maintainer's decision (2026-12-15): it waits for the A12 timing of the probe.
- A debug-build report of a listed field read OUTSIDE a per-frame lambda (a captured `state.progress` steps at the
  report's rate, U51's lag): 0.25 day.
- `AnchoredDraggableState.offset` and `requireOffset()` with MS4-47's `anchoredDraggable`: one `perFrameFields` line
  each, a lock level, and its same-source drag gate: 0.25 day there.
- A per-lambda-site key from the generator (its call-site position), so Kotlin/JS reports per site instead of pooled: 0.25 day.
- The QuickJS check of the forms and the probe's time (§37's list), unchanged: 0.5 day.

### 37.2 MS4-51b slice 2b: `graphicsLayer {}` setters, `Density`, the sampled check, the QuickJS check

- **`graphicsLayer {}` by perturbation.** The hand-written `Modifier.graphicsLayer(block)` runs the block under `perFrameLayer`
  (values module): a scope that records as G3 does and also keeps each layer-phase setter's number. The first run is the
  recording at rest (reads return the target and nothing enters the read log, so the audit does not flag them); the probe runs
  the block at the input's probe values, one block run per input, memoised across the setters. The setters that follow the
  input are one form, `ctor` `"Layer:alpha,translationX"` (names in `PerFrameLayerForm.SETTERS`), **written as version 2**
  (the version rule of §37.1: the output kind is new). The form travels inside the block's command array as one command with
  tag −51 (no scope command is negative), so no schema property or lock level changes and an older host skips it with G3's
  unknown-command report. The host splits it off, replays the recorded commands, then sets the named setters from the form
  inside the same `graphicsLayer {}` block, so Compose reads the input in the layer phase. Decoder: a layer ctor in a
  version-1 form, an unknown or repeated setter, or a count that does not match the list is a `PerFrameFormException`.
  **Gate** (`PerFrameLayerGateTest`, native and guest each in its own session): three boxes, 61 frames, 0 differing pixels, 0
  batches while animating, on the JVM and the iOS simulator. Side by side in one window 40 of the 61 frames differed at the
  rotated box's antialiased edges (the arcs' window-position effect of §37).
- **`Density`.** The guest's `Density` has `density`, `Dp.toPx()`, `Dp.roundToPx()`, `Int.toDp()`, `Float.toDp()`. The probe
  receiver's density is `hostDensity` (keliver-compose; snapshot state the composition sets from `UiConfiguration.density`,
  which the host sets from `LocalDensity`), so a conversion is a constant of the form and a density change re-probes. No wire
  change. Gate: `densityMembersInAnOffsetFollowTheHostsDensityFrameByFrame` at density 1.5625 (8 dp = 12.5 px, a tie): 31
  frames, 0 differing, JVM and iOS simulator.
  `fontScale`, `TextUnit.toPx()`, `TextUnit.roundToPx()` and `Dp.toSp()` are `@Deprecated(level = ERROR)` members with Keliver's
  message (the guest has no font scale), as `GraphicsLayerScope`'s unreadable members are; `Dp.Unspecified.roundToPx()` is 0 as in
  Compose (review of #471).
- **The sampled check** (`PerFrameCache.sample`): see KNOWN_BUGS U57. Debug hosts only; `PerFrameProbes.sampleEvery` (16). A
  remote per-frame input compares `in`, `out` and `ctor` only: its value at rest (`fb`) is the newest value the host reported,
  which nothing observes. `Modifier.offset { … }` passes no build, so the widget stub it is passed to settles the entry's
  flag together with the refusals (`PerFrameProbes.awaitingBuild`). It does not cover `graphicsLayer {}` (0.1 day, below).
- **What a layer block costs, and its commonest limit** (review of #471; numbers in U57). One probe is 62 ms in QuickJS here
  (three followed setters), about 0.75 s on the A12 (Mac ≈ A12/12). A block is probed once at its first composition, once more
  at the host's size report only if it read `size` (`RecordedBlock` records a block that did not read `size` once), and once per
  caller recomposition that makes a new block instance. The layer form is not kept in `PerFrameCache` and `PerFrameBudget` does
  not count it: 0.25 day to do both. **Two animated values in one block** (a fade plus a slide; two values of one
  `updateTransition`) are `TWO_INPUTS`: a debug host throws at the composition, a release host draws the layer at rest and
  reports once. One form command per input fixes it (the probe perturbs one input at a time, the setters are grouped by the input
  they follow, a setter following two is refused): about 1 day with a gate. Until then: one `graphicsLayer {}` per animated value.
- **The QuickJS check** (`profileQuickJs`, `-Pkeliver.guestProfile=true`, `-PprofileArgs=perframe=1`): the probe and the forms run
  in Zipline's QuickJS (2026-06-04); each case's form is verified against the lambda's arithmetic inside the engine (all within
  1 ULP; the rounded offset exact) and its probe timed. Numbers in U57.
- **`absoluteOffset()`**: `ErrorStubs.functionStub` no longer requires the first parameter of a MODIFIER stub when its only
  same-named declaration is a generated one that needs an argument.
- **Remainder, costed:** a host-reported sampled check (the host sends the form's value at a sampled input through a new event,
  the guest compares): 0.5 day; the sampled check for `graphicsLayer {}`: 0.1 day; an early exit in the fit's snap (QuickJS
  time above): 0.25 day; a phone's probe time: with the A12 run. (§37.3 did the layer check, the early exit, the field report and
  the per-stub site key; the host-reported check and a phone's time are what is left.)

### 37.3 MS4-51b remainder: the layer sampled check, the snap's early exit, the field report, the site key, and C3's K12 sweep

- **C3's K12 sweep** (`GenericSurveyTest.everyK12ParameterBindsOrFailsWithItsMessage`). It reads every K12 parameter (a function
  type the slot classifier calls K12: a value lambda `() -> T` or `Density.() -> T`) on the surface of every package
  `core.json` includes, and asserts that each one is accounted for BY WHAT THE GENERATOR EMITTED in the checked-in guest sources
  (not by the message function, which answers K12 for any K12 type), per parameter and per declaration (every match is tied to
  the declaration's package and name): it BINDS (a generated
  `<param> = …perFrame…("<label>` call site names this parameter: the progress lambdas and `offset`/`absoluteOffset`), is SAMPLED by a
  remote object's factory (an emitted `<name>(…, <param>: () -> …)` that RETURNS a class declared `(public val remote: RemoteObject)`:
  `rememberPagerState`/`rememberCarouselState`; a plain wrapper that keeps the lambda is not this), FAILS WITH K12's MESSAGE (an emitted
  `@Deprecated` text naming this parameter and its type, directly above the next declaration, which must be `<name>` with this
  parameter), fails through its DECLARATION (an error stub of `<name>` in that package holding the parameter as `<param>: Any?`, whose
  message names a parameter of the same stub: the declaration's first PROBLEM parameter, a K12 or a K13 one, e.g.
  `AnchoredDraggableState`'s names `positionalThreshold`, not its K12 `velocityThreshold`), is a CONSTRUCTOR the remote object's class
  refuses (`CarouselState()`, an ERROR: the guest cannot call it, and its factory is the sampled one), or is NOT IN THE GUEST API (no
  declaration, or an ERROR-level "not in the generated API" one: a compile error). A K12
  parameter in none of these fails the test, so a new one cannot arrive silent. Today: 24 parameters, 4 bind, 2 sampled by a factory,
  6 fail with their message, 6 through their declaration's stub, 1 constructor refused, 5 not in the guest API, 0 neither (the counts go to
  `build/k12-sweep.md`). `k12MatchersRefuseNearMisses` calls the matchers on synthetic text: a wrapper that keeps the lambda, a
  normally emitted overload beside a stub, a message for another declaration (and in another package) each land in `neither`. The check
  reads text, so it is as strong as the emitted wording: reword the message and the test says so.
  A shape the binding serves
  (`() -> Float`) binds only where a call site exists: `AnchoredDraggableState.velocityThreshold` and `SheetState`'s thresholds have
  the same shape and are constructor or state lambdas, so they fail with the message. (They are what MS4-47's `anchoredDraggable`
  and a later row's state objects take on, with one `perFrameFields` line each.)
- **The sampled check for `graphicsLayer {}` blocks** (`PerFrameLayerSampler`, a debug host only). The block is probed AGAIN on
  the first composition of the call site and every `PerFrameProbes.sampleEvery`-th after (the same rate as a lambda's check), at
  the size its recording was made at, and its layer form is compared with the one the recording sent (`sameForm`: `in`, `out`,
  `ctor`, and the value at rest only where the input is not remote). A difference is reported through `AnimationMismatches`, never
  thrown. The recording is refreshed first without subscribing the composition to what the block reads. It still compares the
  guest's second probe with its first, not with a host value.
- **The fit's early exit.** When the unsnapped fit already reproduces every probe and every check point bit for bit, the
  coefficient snap returns it without trying its 24 other candidates (same result, since the search keeps the first of equals and
  the fit is its first candidate). `SnapStats` counts early exits and searches for the test.
- **A listed field read outside a lambda.** `RemoteObject.read` of a `perFrameFields` member with no probe running is an
  ordinary observed read: the host then reports the field to the guest on every change. It is reported once per message through
  `AnimationMismatches` (whose sink prints by default), naming the field and the lambda to move the read into. It is reported in
  every build, not only a debug one: the read is legal, only costly.
- **The site key.** `PerFrameBudget`'s key is now the lambda's class AND the generator's site text (the stub's parameter text,
  `LinearProgressIndicator(progress = { … })`, `Modifier.offset { … }`). On the JVM and Kotlin/Native the class still separates
  literals; on Kotlin/JS, where every function has one class, the site text separates STUBS, so two stubs that each re-probe 16
  times a second no longer report together. What the generator cannot do is tell two literals passed to the SAME stub apart (it
  does not see the user's literal), so those still pool on Kotlin/JS. No new generated code: the text was already emitted, so no
  lock level and no regeneration changed.
- **Left, costed.** The host-reported sampled check (the host evaluates the form at a sampled input and sends the value to the
  guest through a new host-to-guest event, a schema change with a lock level; the guest compares): 0.5 day plus the lock level's
  review. A source position per literal (a compiler plugin or the Compose compiler's own key; not available to generated
  stubs): 0.25 day only if a plugin route is taken. The layer form in `PerFrameCache` and `PerFrameBudget` (§37.2): 0.25 day. One form
  per input in a layer block: 1 day. A phone's probe time: with the A12 run. (§37.4 did the layer form in the cache and budget
  and two inputs in one lambda or block, as a sum or a product.)

### 37.4 MS4-51b remainder: the layer form in the cache and budget; two inputs in one lambda or block

**(A) The `Layer:` form is remembered and counted like the others.** `Modifier.graphicsLayer {}` ran its probe on every
recording (`rememberRecordedBlock`'s own `derivedStateOf` was the only cache, per call site, so a caller that recomposed with a
new block instance probed in full, and nothing counted a block that re-probed every frame). `PerFrameCache.remembered` is now
the one entry point (`form()` for a value lambda, `perFrameLayerRemembered` for a block): a `derivedStateOf` per block
instance, keyed by the block and the size it is recorded at (`variant`: a block that read `size` is recorded again at the host's
report, as a first probe), holding the form AND what the caller computed in the same run (the block's recording at rest: the
run that makes the form is the run that makes the recording, so a hit costs no block run at all). A re-probe (guest state the
block read changed, an animated reference's spec or label changed) is counted by `PerFrameBudget` under the site text
`Modifier.graphicsLayer { … }` and the block's class (so on Kotlin/JS every layer block pools into the one site, as every
literal passed to one stub does: §37.3), with the same report past 30 a second. A new block instance is a first probe and
does not count. `PerFrameCache.sample` skips a layer entry: `PerFrameLayerSampler` is the layer's check (it holds the size).
Tests: `PerFrameLayerTest` (a block reused across frames runs 0 more times; a changed state or size probes again; 60 re-probes
a second report once naming the layer site; 100 new instances do not).

**(B) Two inputs: what a form over two host values is.** The form stays separable. The host evaluates one component per frame
from two numbers, so the grammar names the shapes instead of carrying an expression language:

```
{"v":2,"in":<input>,"in2":<input>,"out":[<component>, …],"ctor":…?,"fb":[…]}
<input>     = {"anim":…,"t":…,"to":…} | {"remote":{"obj":…,"cls":…,"m":…}}      (either kind, in either place)
<component> = {"k":c} | {"pass":true} | {"lines":…}            over the FIRST input (the one-input kinds, unchanged)
            | {"y":<part>}                                      follows the second input only
            | {"sum":[<part of x>,<part of y>]}                 a(x) + b(y), in Float
            | {"prod":[<part of x>,<part of y>]}                a(x) * b(y), in Float
            | {"sprod":[k,m,<part of x>,<part of y>]}           k + m * (a(x) * b(y)), in Float, in that order (§37.4 (C))
<part>      = {"k":c} | {"pass":true} | {"lines":…}             never nested, never rounded
```
So `{ state.progress * fill }` is `{"v":2,"in":{"remote":…},"in2":{"anim":…},"out":[{"prod":[{"pass":true},{"pass":true}]}]}`,
and a `graphicsLayer { translationX = state.progress * fill * 160f; alpha = state.progress * fill }` block is one `Layer:` form
(`Layer:alpha,translationX`) whose components are over the same two inputs; a setter that follows one input only is `y`
(second) or the one-input kind (first), a setter that follows neither stays in the recorded commands as before. **What is
refused**: a lambda that is none of a sum, a product or a shifted product of one form of each (`p * p * q`, `p / q`, `max(p, q)`,
`(p * q).coerceIn(0f, 1f)`, `lerp(p, q, r)`, a branch on one input; `1f - p * q` and `p * q + p + q` were refused by §37.4's first
slice and are the shifted product of (C) below), three host values and a `Modifier.offset {}` over two (both are forms since (D) and (E) below,
which supersede this refusal list), and a second read at only some inputs. Each keeps `TWO_INPUTS`'s message where it already applied, and
the new case, `NOT_SEPARABLE`, says: "it reads two host values (A and B), but it is neither a sum nor a product of one function of each
… With two host values the host evaluates a sum `f(a) + g(b)` or a product `f(a) * g(b)` of one form of each".

**The input vector and the probe.** Discovery already records each hooked read in order (animated references and listed
remote fields alike); with exactly two, the first read is `in` and the second `in2`, and both are held at their probe values
(`ProbeRun.x`, `.y`, one `readChosen` flag each: a probe call that does not read both is `TWO_INPUTS`, so a `try` around a
read cannot hide it, as in one input). A third hooked read aborts as before. The lambda is a function `F(x, y)`; `recogniseTwo`
(`Recognise2.kt`) recognises it by slices at a base point `(bx, by)`: `F(x, by)` and `F(bx, y)` are each recognised as a ONE-input
form by the existing `recogniseFloat` (steps 3 to 7 of the note: ladder, corners, snap, validation), so each part keeps the
one-input guarantees (4 ULPs of the largest term, 4 corners). The candidates are built from the two FITTED parts by exact
scaling (product: `f = a/m`, `g = b·m/c`, `c = F(bx, by)`) or shifting (sum: `f = a - s`, `g = b - (c - s)`), because the split of
a constant between the parts is free; the normalisations that make a part the input itself (`m = by` or `m = c/bx`; `s = by` or
`s = c - bx`) are tried with the raw one, and a slope within 2 ULPs of ±1 is ±1 (so `p * fill` comes out as two pass-throughs and
the host computes native's single multiply bit for bit). Scaling the coefficients, not the probed values, matters: shifting a
probed `x + 1f` would put one ULP of 1 into a part that is `x`. A candidate stands only if it matches the lambda within 8 ULPs of
its largest term on a 7 × 7 grid of OFF-AXIS points (irrational fractions of both usual ranges and points beyond them): that is
what separates `p * q` from `p * q + p + q`, whose slices are straight too. The simplest valid candidate over the bases wins (the
values at rest first; then the origin where both domains hold it, which gives a sum without the rounding of a large `c`; then an
interior point; a product whose rest slice is constant, `progress = 0` at rest, is found at the next base). The lambda calls are
about 330 for `progress * fill` and 1 000 to 1 700 for the cases in `PerFrameTwoInputTest` (a block runs once per distinct input
pair: `perFrameLayer` memoises by both inputs), 3 to 5 times a one-input form: the A12's time is with the A12 run. A sampled
check compares `in`, `in2`, `out` and `ctor` as it does for one input (`sameForm`), skipping `fb` when either input is remote.

**The wire version and the lock** (the maintainer's rule: any wire change is a new lock level above main's). The form's payload is
not in any lock: `PerFrameForm` is recorded by name only, and a layer form travels in a block's command array (§37.2). What a
lock gates is a bundle's names (`10@28`): there is nothing to append for a payload grammar. So this slice adds **no lock
level** and writes the new kinds as **version 2**, which §37.1's version rule allows while core is unfrozen (`core.lock.json` has no
`frozen`; no released host knows any version of the form, and a host built from main before this commit that meets `in2` fails its
closed decoder with `PerFrameFormException`, draws `fb` and reports once). **After the freeze** a new kind is `v` 3 and, to
make a host below it refuse the bundle, a lock record (a `types` line on the form's declarations or a new entry in `values.lock.json`,
a level above main's): that rule is unchanged, only its first use is later. No `*.lock.json` differs from origin/main in this PR.
(Decision for the maintainer: if the 0.5.0 freeze is to name the form grammar in the lock, that is a level and a line, 0.25 day,
better before the freeze than after; it belongs to the pre-freeze lock reset, not to this slice or to (C)'s. Done since:
§45.3.)

**The host** (`PerFrame.kt`): `rememberHostPerFrameFloat` and `rememberHostPerFrameLayer` read both inputs in the phase that
reads the value (an animation run here, or the root's registry for a remote field) and evaluate `eval2`; a NaN in either (an
object not bound here) draws `fb`. A form that cannot be set up (`checkInput` over both) draws `fb` and reports once.

**Gate** (`PerFrameTest.aSwipeDrivesItsBarAndMarkerFrameByFrameAndSendsNothingWhileItRuns`, same source, the swipe panel gains
`{ state.progress * fill }` and `graphicsLayer { translationX = state.progress * fill * 160f; alpha = state.progress * fill }`):
41 frames while a finger drags and the box settles with the animated target changing, 0 differing pixels, 0 batches from the
drag's start (the new forms are `in` remote, `in2` animated, products of two pass-throughs; the translation `160x` times `y`).

**(C) A shifted or scaled product: `k + m·f(x)·g(y)`** (MS4-51b, the review of #506's decision 2: before the freeze, because a `sum`
part cannot hold a `prod`, and after it the shape is a version 3 and a lock record). It is one more component kind of version 2,
`{"sprod":[k,m,<part of x>,<part of y>]}`: `k` and `m` are finite Float constants, the parts are the one-input kinds (never nested,
never rounded), and the kind is allowed only in a form with `in2`. A host from main before this change meets an unknown component kind
in its closed decoder, throws `PerFrameFormException`, draws `fb` and reports once, as it does for `in2` (a decoder test pins the
refusal of an unknown kind and of every malformation of this one: a part count, a nested kind, an extra key, a non-finite number, a form
with one input). It covers `{ 1f - state.progress * fill }`, `graphicsLayer { alpha = 1f - p * q }` (a fade-out), `0.25f + 0.5f * p * q`,
`-p * q - 0.5f`, and `p * q + p + q` (= `(p + 1)(q + 1) - 1`: `k = -1`, `m = 1`, parts `p + 1` and `q + 1`).

*The order the host computes in.* `eval2` is `k + m * (a(x) * b(y))`: multiply the parts, scale, then add, three Float operations. Where the
lambda is `1f - p * q` this is native's own order bit for bit, because `m = -1` and `1 + (-1 * z)` is `1 - z` exactly (a negation and
an add of the same two Floats). A power-of-two `m` (`0.25f + 0.5f * p * q`) is exact too: `(0.5f * p) * q` equals `0.5f * (p * q)`
unless a subnormal or an overflow intervenes. Any other `m` or a different association of the lambda (`0.7f * p * q`, `(1f - p) * q` inside
a shift) rounds differently from native's by at most a few ULPs, and the recogniser admits it only within the same 8 ULPs of the
largest term (`k`, the scaled product and the lambda's value) on the 7 × 7 off-axis grid as `prod`: `PerFrameTwoInputTest` measures
0 differing bits of 3 681 points for `1f - p * q`, `1f - q * p`, `0.25f + 0.5f * p * q` and `-p * q - 0.5f`, and at most 4 ULPs for the
others (`2f - 3f * p * q`, `0.2f + 0.7f * p * q`, `p * q + p + q`, `1f - (1f - p) * q`, a clamp in one part).

*How the recogniser fits `k` and `m`* (`shiftedProducts` in `Recognise2.kt`; tried only when neither the sum nor the product candidates
stand, so every form recognised before keeps its spelling). The slices at a base point are fitted as one-input forms exactly as before. With
`F = k + U(x) V(y)` the shifted values form a rank-one matrix, so for one off-axis point `(x1, y1)`
`(F(x1,y1) - k)(F(bx,by) - k) = (F(x1,by) - k)(F(bx,y1) - k)`; the `k²` terms cancel and `k = (P Q - R c) / (P + Q - R - c)` is linear in four
probed values (`c` at the base, `P`, `Q` on the slices, `R` off-axis). Up to three off-axis points are tried (a near-zero denominator, a
pure sum, is skipped), and each estimate is tried rounded to six significant digits when that is within 16 ULPs (the `1f` a person
wrote, not `0.9999995`). The slices minus `k` are made by shifting the fitted coefficients exactly (as `sum` does), their product over
`c - k` is `U(x)·V(y)`, and `m` is the ratio that makes both parts the input itself when both slices are lines through the origin
(snapped to ±1 within 4 ULPs, or to six digits within 16 ULPs), else ±1; the parts are the slices divided by the matching normaliser. A candidate stands
only if it matches the lambda within 8 ULPs of its largest term on the 7 × 7 grid, which is what keeps the refusals: `p * p * q` and
`p / q` (a curved slice, refused before the fit), a branch on one input or on the product (a jump, or a grid miss), `max(p, q)` (not rank
one: `NOT_SEPARABLE`), `(p * q).coerceIn(0f, 0.2f)` and a third value. The lambda calls are 1 400 to 1 550 for the cases above
(`PerFrameTwoInputTest` prints each; 912 for `1f - progress * fill`), about 4 times a product's. The A12's probe time is with the A12 run.

*Gate* (`PerFrameTest.aSwipeDrivesItsBarAndMarkerFrameByFrameAndSendsNothingWhileItRuns`, same source; the swipe panel gains
`LinearProgressIndicator(progress = { 1f - state.progress * fill })` and `Modifier.graphicsLayer { alpha = 1f - state.progress * fill }`):
the bar's form is `{"v":2,"in":{"remote":…},"in2":{"anim":…},"out":[{"sprod":[1,-1,{"pass":true},{"pass":true}]}]}`, the layer's is
`Layer:alpha` with the same component; 41 frames while a finger drags and the box settles with the animated target changing, 0 differing
pixels against native Compose, 0 batches from the drag's start (JVM). The host's evaluation is the shared `eval2`, unchanged; the iOS
simulator run is the maintainer's, with the decoder's own tests running on every target (`keliver-compose-values` `jsNodeTest`, and the klib
targets in CI).

**(D) Three host values: which shapes, and why those** (MS4-51b, "a third value"). The corpus decided it. Google's
`TransformableSample` and `TransformGestureSamples` (three copies and one) write `graphicsLayer { translationX = -offset.x * scale;
translationY = -offset.y * scale; scaleX = scale; scaleY = scale; rotationZ = rotation }`: the BLOCK reads several host values, but
EACH SETTER follows one or two of them. So the form fits components over three inputs that follow ONE or TWO of them, and nothing else.
(The first version of this slice also fitted `p * q * r`, a sum or a product of all three, as `sum3` and `prod3`; the review of #523 dropped
them: no sample in the corpus needs them, the `progress * fill * grow` panel was made up, and they would have frozen speculative public API at
0.5.0. The generated corpus has no lambda of three values at all: its per-frame lambdas are one value, `state.progress`, and a layer block of one.)

```
{"v":2,"in":<input>,"in2":<input>,"in3":<input>,"out":[<component>, …],"ctor":…?,"fb":[…]}      in3 only with in2
<component> = every kind of one and two inputs above (over x, or x and y)
            | {"z":<part>}                          follows the THIRD input only
            | {"on":[i,j],"c":<sum | prod | sprod>}  a component of two inputs over inputs i < j (0 to 2): (0,2) and (1,2) are the new pairs
```
A part is one of the one-input kinds, never nested. `narrow` carries `in3` into a layer block's form beside `in2`.

*The recogniser* (`Recognise3.kt`, `recogniseThree`; `probe` takes it when the lambda reads exactly three values) first finds which
inputs each component seems to depend on, by varying each one alone around three base points (two interior ones, so a clamp that is flat
around one is seen from the other, and the values at rest). No input: a constant. One: that input's one-input form (`y` and `z` for the
second and third). Two: `recogniseTwo` over that pair with the third held at rest, written `on` when the pair is not the first two. Three:
REFUSED (`NOT_SEPARABLE`, "it follows all three of them in one value"). **Then every answer is checked** against the lambda on a 5 × 5 × 5
grid where ALL THREE inputs vary (within 12 ULPs of the largest term), and a form that does not match is refused: the dependence test is a
probe along lines, and `scale * (rot - 1f).coerceAtLeast(0f)` does not move with `scale` where `rot < 1`, so it dropped `scale` and drew the
wrong alpha whenever `rot > 1` (review of #523, item 1; `aSetterThatSeemsToIgnoreAnInputButDoesNotIsRefusedNotDrawnWrong`).
**Not fitted** (refused): a value that follows all three (`p * q * r`, `p + q * r`), `max(p, q, r)`, an outer function of a sum, and a FOURTH
host value. The transform block above reads FOUR values (`offset.x`, `offset.y`, `scale`, `rotation`), so it is still refused as such,
while a block over three of them is a form: `in4` would be `in3` again (`in4`, `{"w":…}`, indices up to 3 in `on`), 0.25 day.

*The host* (`PerFrame.kt`): `rememberHostPerFrameFloat` and `rememberHostPerFrameLayer` read the third input as they read the second (an
animation run here, or a remote field), evaluate `eval3`, and draw `fb` when any of the three is NaN. `PerFrameComponent.eval3` defaults to
`eval2(x, y)`, so a component that follows one or two inputs is unchanged.

*Cost* (measured on this head; nothing caps the calls per probe, so this is the record). The six-setter transform block of
`PerFrameThreeInputTest`: 5 989 lambda calls and 3 452 block runs (each pair is a two-input fit, 1 000 to 1 700 calls, plus the 5 × 5 × 5
check). In QuickJS on this Mac (`perframe=1`, 30 iterations): a three-setter block over three values (`layer3`) 3 319 calls, 120 ms; every
form within 1.7 ULPs of the lambda over the sweep. At the measured Mac ≈ A12 ÷ 12 that block is about 1.4 s on the A12, at its FIRST
composition only (a remembered block is not probed again until guest state it read changes). The A12's own time is with the A12 run; a call
cap is a decision for it.

*Gate* (`PerFrameTest.threeHostValuesAndAnOffsetOverTwoFollowTheSwipeFrameByFrameAndSendNothingWhileItRuns`, same source; the panel is
`PerFrameTriplePanel`: a layer block `translationX = progress * fill * 100f; scaleX = grow; scaleY = grow; alpha = 1f - progress * grow`, and
the offset of (E)): the layer is one `Layer:alpha,translationX,scaleX,scaleY` form with `on:[0,2]` for the alpha and `z` for the scales; 41
frames while a finger drags and the box settles, 0 differing pixels against native Compose, 0 batches from the drag's start (JVM; the iOS
simulator run is listed with the checks of the PR).

**(E) `Modifier.offset {}` over two host values: a rounded sum, product or shifted product.** The component is
`{"rnd":<sum | prod | sprod>}`: the two-input component's Float value, then `roundToInt()`, as native rounds
`(drag * slide).roundToInt()`. An `IntOffset` form with `in2` has, per component: a constant, a rounded line of the first input (`"r":true`),
`{"y":<rounded line>}`, or `rnd`; an unrounded two-input component in an `IntOffset` form, `rnd` in any other form, `rnd` of anything but the three
kinds, and an `IntOffset` over THREE inputs are decoder errors. (`toInt()` truncates: it stays refused, with the one-input rounded
recogniser's message.)

*The recogniser* is `recogniseTwo(…, rounded = true)`: the two slices are fitted as ROUNDED lines (`recogniseRounded`: the steps found by
bisection, so the slope and intercept are exact to the fit, not to the rounding), the candidates are built from those lines UNROUNDED as
for a Float, and a candidate stands when its exact value lies in the lambda's Int's rounding cell at EVERY point of a dense set (25 × 25
over the usual range and from 0.3 of it before to 0.5 after; within a half plus 64 ULPs of the fit). (The first version checked 49 points,
and a `k` off by hundredths passed: a frame away from a half was then off by one pixel, silently; review of #523, item 2.) The base value is
the fitted slice's, not the rounded Int, so a half does not leak into the scale. A shifted product `k + m·f·g`
(`(123.4f - drag * slide * 0.5f).roundToInt()`) estimates `k` from up to four off-axis points with the fitted slices and the rounded value
(each estimate carries up to half an Int of noise), takes the median as a START, and REFINES it against the dense set (steps that shrink by 5,
minimising how far the candidate's exact values fall outside the lambda's rounding cells, stopping at a `k` inside every cell); the spellings
a person would write (whole, 1, 2, 3 decimals) are tried beside it. Among the candidates that stand, the one that misses the fewest Ints on the
dense set wins, then the simplest. Measured: `(123.4f - a * b * 0.5f)` is recovered as `123.4`, and `(a * b * 0.75f - 17.35f)` as an equivalent
form, 0 of 1 681 grid points differing. A `k` that no candidate fits inside every cell is refused.

*What the host computes* is `eval2(x, y).roundToInt()` of the Float value, as native does; the parts carry the fitted scale, so
`(drag * slide * 120f)` is `(120·drag) * slide`, a different association from native's `(drag * slide) * 120`. The two differ by at most a
few ULPs of the unrounded value, so a frame's Int can differ by one only where that value is within them of a half
(`PerFrameThreeInputTest`: `(drag * slide).roundToInt()`, `(a + b * 100f).roundToInt()` and `(100f - a * b).roundToInt()` over a 41 × 41 grid:
0 of 1 681 points differ for each; the swipe gate's offset `(progress * fill * 120f).roundToInt()`: 0 differing pixels in 41 frames). The fit's
parts are not snapped to pass-throughs (`lines [1.0x + -1.8e-10]`): harmless, and a sign of zero can differ (`-0f` against `0f`) where a slope of `-1`
meets a zero input. A NaN in the value (`0 * Infinity`) does not throw in `roundToInt()` any more: `evalInt2OrNull` is null and the host
draws `fb` (`anOffsetCannotThrowOnANaN`).

*Cost* (the dense set costs calls). 2 700 to 4 300 lambda calls (a sum 4 302, a product 3 656, a non-round `k` 2 708; a one-input rounded
offset is 443). In QuickJS on this Mac: the product (`offset2`) 2 679 calls, 57 ms; the shifted product with a non-round `k` (`offsetk`) 2 687
calls, 143 ms (the refinement), about 1.7 s on the A12 at ÷ 12, at the first composition only; every case 0 differing of 121 grid points, and the
check now applies the JVM tests' rule (a difference of one Int only where the exact value is within 1e-3 of a half, else the case fails).

**Wire and lock for (D) and (E).** No new wire version: `in3`, `z`, `on` and `rnd` are version 2, before the freeze, as
(B) and (C) are; the wire of every form recognised before is byte-identical (`everyEarlierFormKeepsItsBytes`: none carries a new key, and the
one- and two-input forms keep their spelling, since the three-value and rounded paths run only for three reads and for a rounded lambda of
two). A host from main before this change meets `in3` or a new kind in its closed decoder, throws `PerFrameFormException`, draws `fb` and
reports once. No `*.lock.json` and no schema differ from origin/main, so there is no frame-rules classification to add. After the freeze these are
`v` 3 and a lock record, as §37.4's rule says: **a new form kind after 0.5.0 needs a wire version bump** (a released 0.5.0 host decodes
version 2 as this grammar and refuses what it does not know, which is safe only because a kind is never added to a version once released).

**Left, costed.** (1) A FOURTH host value (the transform block's `offset.x`, `offset.y`, `scale`, `rotation`): 0.25 day (above); a shifted
value that follows all three, a shifted product of three values and an `IntOffset` over three: no sample needs them. (2) An outer affine over a SUM of two forms
(`lerp(a, b, p + q)` with both read): its slices curve in neither input, so the recogniser fits it as a `sum` only when the outer map is
the identity; not asked for. (3) The A12's probe time for the two-, three-input and rounded forms (about 4 to 5 times the calls of one input;
QuickJS's check is done, above): with the A12 run. (4) The two- and three-input forms in the editor (MS4-29 reads these lambdas as RawCode
already): none. (5) Naming the form grammar in the lock: the pre-freeze lock reset, 0.25 day (above). (6) The host-reported sampled check
and probes after the first frame: as the MS4-51b row says.

### 37.5 MS4-51b: the probe's cost on a phone (where it goes, four routes, the two built, what is left)

**The problem.** Recognition runs in the guest at a call site's first composition, on the guest thread, before the screen's first frame
(§37.4's costs: a three-setter layer block 62 ms, a two-value rounded offset 57 ms, three values 120 to 143 ms in Zipline's QuickJS on this
Mac; the A12 is about 12 times slower: 0.7 to 1.7 s of blocked guest thread when the screen opens). The bars it is measured against:
G <= 25 ms of guest work and P <= 100 ms for an open on the A12 (SHOW_BEFORE_COMPUTE.md, R0), and at most 100 ms of guest work per
preparation call (nf5-b1 README, decision (i), provisional): about 8 ms on the Mac. A probe that costs more is a stall that the user
sees as a screen that does not open.

**Step 1: where the time goes.** `PerFrameProbeStats.profiling` (off by default) accounts every probe by part: the guest's lambda calls
(including the read hooks and the memo lookups made around them), and the recogniser's own work. The QuickJS harness prints it
(`PERFRAME-PARTS`, `profileQuickJs -PprofileArgs=perframe=1`). Milliseconds per probe, from one run of 20 probes of the code before this
section (the totals are the medians of three runs, within 2 % of each other: `layer3` 122.6, 120.6, 120.0 ms), so the parts add to about
10 % more than the median (the clock reads cost):

| case (calls) | lambda calls | ladder, validation, steps (own) | corners (`fits`) | fit + snap | grid, k, pick | other |
|---|---|---|---|---|---|---|
| `affine`, one input (230) | 0.6 | 0.5 | 7.8 | **11.7** | none | 0.4 |
| `layer`, 3 setters of 8 (1 833 calls; 228 block runs) | 8 | 4 | **23.4** | **12.4** | none | 2.6 |
| `layer3`, 3 setters over 3 values (3 319 calls; 1 827 block runs) | 22 | 29 (deps 3, check 6) | **38.5** | **40.2** | 1 | 3.8 |
| `offset2`, `(p * q * 120f).roundToInt()` (2 679) | 27 | 9 | none | none | **31 (grid 21, pick 10)** | 1 |
| `offsetk`, with `k = 123.4` (2 687) | 26 | 9 | none | none | **115 (grid 19, k 87, pick 9)** | 1 |

What the table says, which the hint from #523's review did not: **the lambda is 3 to 40 % of a probe, the recogniser's own arithmetic is
the rest** (its calls are still worth cutting where the lambda is a real screen's block, which costs more than these). In QuickJS a `Float` is a `Double` that `fr` rounds by hand through a typed array, a `HashMap` operation costs about as much as
a cheap lambda call (3 to 10 µs, from the overhead of a first version of the cache below), and a `Long` or a `Triple` key allocates; so (1) `segment`'s `fits` re-checked every point of the run
for every new point (quadratic: 3 000 point checks, each with three ULPs read through `fr`), (2) the coefficient snap tried 25
candidates over about 130 points, each rounded twice, three times (hits, check hits, error) and never exited early (on Kotlin/JS the
lambda's arithmetic is not `Float`'s, so no candidate reproduces it bit for bit), (3) the dense set (625 points for a rounded two-input
lambda) was validated, scored and counted per candidate with the memo's hash in between, and the `k` refinement was 13 passes over it
for each of 6 to 12 shapes, (4) calls did repeat per component: an offset's constant `y` ran its own ladder, slices and 625-point
grid; a layer block's eight setters each ran their ladder and 150 check points.

**Step 2: four routes, each with an estimate and its risk.**

| route | what it is | cost on the first open | risk | built here |
|---|---|---|---|---|
| (a) fewer and cheaper calls | the same recogniser, with the arithmetic of the table's right columns made cheap and the results shared | `layer3` 121 -> 64 ms, `offsetk` 142 -> 57 ms (2.0 to 2.5 times) | none: every form is byte-identical | **yes** |
| (c) remember across opens | a recognised form is kept by what the lambda IS and checked against the lambda on the next open | first open unchanged; every later open 0.3 to 3.5 ms | a lambda that matches the check but differs where it does not look (below) | **yes** |
| (b) defer | draw the first frame with the value at rest, recognise after it, in slices | the first frame pays none of it | a form that arrives late (below); resumable recognisers (1.5 to 2 days) | designed |
| (d) build time | recognise at publish and ship forms keyed by call site | none at run time | needs a call-site identity the guest does not have (below) | designed |

**(a), what changed and what it gave.** Every change but one leaves the recognised forms byte-identical, and "byte-identical" is
a claim about the nine harness lambdas below (`pass`, `affine`, `lerp`, `clamp`, `offset`, `layer`, `layer3`, `offset2`, `offsetk`:
their before and after JSON are `diff`-equal), plus the unit tests' lambdas; it is NOT proved for other lambdas. **The exception, said
plainly (review of #541): the `k` refinement of a rounded shifted product (`shiftedProducts`, `Recognise2.kt`) now takes the shape that
is best at the median and refines `k` for that shape only, where it took the best shape at every `k`. It may therefore settle on a
different `k`, or a different one of the candidate forms, for a lambda those nine do not include; the form is still validated against
the dense set (the same tolerance), so the pixels stay inside it, but the form's bytes may differ from before.** Restoring the best
shape at every `k` costs `offsetk` +7 to +10 ms on the Mac (55 -> 64 to 66 ms in a run of the same harness, more than the 5 ms limit set for it), so it
stays; the other eight cases moved by 3 ms or less (`layer3` +3, `offset2` +2). Every change
is checked by the existing tests plus `PerFrameProbeCostTest`.
- `fits` (corners): the same arithmetic without the allocations (`run + q`, two scans with lambdas), the two ULPs that do not depend on the point
  taken once, `q` checked first, and the points of a run already checked against the same line (same nearest and farthest point) not
  checked again: after the ladder passes zero the line is the same for every later point, so the work is linear.
- `ulpOf`: read from the exponent bits (two conversions of a `Float` instead of five; a unit test compares it with the old formula over 2 000
  random values, every power of two and its neighbours, subnormals and the largest `Float`).
- the snap: the product `fr(cs * x)` made once per slope candidate (5, not 25), one pass over the run for hits, the probes' `Float`
  values rounded once, a candidate with fewer run hits than the best skipped before its check hits and error are computed, and the error
  computed only for a tie on both (`errorOf`). The early exit of §37.3 stays.
- the dense and grid values: the lambda's value at each point is read once into an array (the 625 points of a rounded two-input set went
  through a hash for every candidate); `excess` returns 0 for a value inside its Int's cell before computing the ULP of the largest term
  (the allowance is never negative, so the result is the same); a candidate's misses are counted once; the `k` refinement is done on the
  shape that is best at the median (every shape is still built and validated for the winning `k`).
- results kept across the components of one probe (`ProbeResults`, for two and three inputs: the n-th result at a point within a component's
  pass is the n-th an earlier pass kept; a first pass asks the lambda as before, so the repeat that catches a read the guest cannot
  observe is still a real second call): `offset2` 2 679 -> 1 917 calls, `layer3` 3 319 -> 1 835. One hash operation per request: a first
  version with a second map for the pass counters cost as much as the calls it saved, and one input keeps no cache (`offset` was slower
  with it). The layer block's own memo, the `Long` and `Triple` keys of the recognisers (`PointMemo`: three `Int` bits mixed into one `Int`, the exact bits kept in a chain) and the ladder (made once per range) follow.

Before and after, Mac QuickJS 2026, milliseconds per probe. "Before" is the medians of three runs of the code before this section. The
rest is ONE run of the head of #541 after its review round (30 iterations after 5 warm-ups, medians): the cold column is the FIRST
probe of a FRESH engine (what a user pays on the first open of a launch: three new engines per case, the median; the three never
differed by more than 1.5 ms), the warm one is the next probe in a warmed engine that forgot its remembered forms, and "next open" is
a probe answered from the remembered forms (verified on the full recognition's own points, see (c)). The A12 columns are the Mac's,
times 12:

| case | calls before -> after | before | first open, cold (fresh engine) | first open, warm | A12 estimate, cold | next open (calls) | A12, next open |
|---|---|---|---|---|---|---|---|
| `pass` | 230 -> 237 | 1.03 | 1.4 | 1.05 | 17 | 1.30 (235) | 16 |
| `affine` | 230 -> 237 | 20.5 | 5.1 | 4.8 | 61 | 1.38 (235) | 17 |
| `lerp` | 230 -> 237 | 20.5 | 4.9 | 4.6 | 59 | 1.36 (235) | 16 |
| `clamp` | 287 -> 294 | 2.34 | 2.4 | 2.07 | 29 | 1.39 (238) | 17 |
| `offset` | 443 -> 450 | 3.92 | 4.1 | 3.70 | 49 | 2.90 (235) | 35 |
| `layer` (3 setters) | 1 833 -> 1 840 | 45.8 | 15.4 | 14.7 | 184 | 2.96 (235) | 36 |
| `layer3` | 3 319 -> 1 835 | 120.6 | 61.2 | 61.4 | 735 | 6.59 (346) | 79 |
| `offset2` | 2 679 -> 1 917 | 56.9 | 42.3 | 41.6 | 508 | 5.70 (319) | 68 |
| `offsetk` | 2 687 -> 1 925 | 141.8 | 55.2 | 54.7 | 662 | 5.60 (319) | 67 |

The cold probe is within 0.7 ms of the warm one (`layer3` is 0.2 ms faster, inside the noise), so the first probe of a launch costs
what the warm numbers said. **A remembered form is no longer 0.3 to 3.5 ms**: checking it on the full recognition's own
points (one input: about 235 calls, the ladder, the gaps and the usual points; two and three inputs: also each input's ladder) costs
1.3 to 6.6 ms, 16 to 79 ms on the A12, and for `pass` and `clamp` it is no cheaper than recognising (1.3 against 1.05 and 2.07 ms;
those probes are cheap anyway). (The "calls" of the "before -> after" column include the seven calls the key of (c) makes, which is
the cost of a miss, about 0.1 to 0.5 ms.) **(a) alone is not enough**: the three-value block and the rounded offsets stay at 42 to 61 ms,
5 to 8 times the 8 ms the Mac may spend, because what is left is the ladder, the 625-point grid and the refinement that make the
guarantees of §37.4 (4 corners to ±2^24, a dense set for a rounded form), and a cheaper way to the same guarantees would be a new
recogniser, not a cheaper one.

**(c), remembered across opens, built.** `PerFrameCache` remembers a lambda INSTANCE; a second open makes new instances, and on Kotlin/JS
every function has one class and no source position reaches a generated stub, so the guest cannot name a call site. `FormMemo` keys by what
the lambda IS: the stub's site text, the inputs' ranges, the number of components, and the lambda's values (every component, bit for
bit) at six fixed points of the usual ranges. A key that is known is not trusted: the stored components are VERIFIED against the lambda
on the FULL recognition's own points, skipping only the fit and the snap (review of #541; the first version checked 24 points, and a
lambda that left the line between them and came back, `p * 0.5f + bump(p)` with a bump between 200 and 1100, got the plain line's form
and the bump was never drawn: `aLayerWithABumpBetweenTheCheckPointsDoesNotGetTheLinesForm`). One input: its whole ladder (about 80
points, out to 2^24), the checks the recogniser makes in every gap between the ladder's points and the form's cuts (two fractions of
each gap) and its sixteen usual points. Two and three inputs: the grid that decided the form (7 x 7, or half the dense set for a rounded
form; 5 x 5 x 5 thinned for three) and EACH input's whole ladder with the others at the middle of their ranges
(`aTwoInputLambdaWithABumpOnOneInputDoesNotGetTheSumsForm`). A value must be bit for bit the form's, or within the recognisers' tolerance
(4, 8 and 12 ULPs); a rounded form may be one Int off where its exact value is within the recogniser's own tolerance of a half (the
ladder has such points: `x * 120` at 2^-4). Any miss is a full recognition that
replaces the entry; a lambda that gives two values for the first point asked twice is refused as before (a plain `var`:
`aPlainVarIsRefused`). The stored form is the one the full recognition returned for the same lambda, so a hit changes no pixel and no
byte of the form (the harness's `verify` checks the second probe's JSON against the first's for all nine cases, in QuickJS). What it
costs: about 235 calls for one input, 320 to 350 for two and three; 1.3 to 6.6 ms on the Mac. The 128 most recent entries
are kept; `PerFrameCache.clear()` clears them. The debug build's sampled check probes in FULL (`PerFrameProbes.bypassMemo`), so a
remembered form that is no longer the lambda's is reported there as it was.
- **The site text is the same for every call of an API.** The key's "site text" is a string literal naming the stub (`LAYER_SITE`,
  `Emit.kt`: `graphicsLayer`, `LinearProgressIndicator(progress = …)`, `Modifier.offset { … }`): it survives minification, but it does not
  tell two call sites of the SAME API apart anywhere in the app. The key is therefore the site text, the ranges and six values; two
  different lambdas of one API that agree at those six points share an entry, and it is the verification above that tells them apart.
- **What a hit still cannot see that a full recognition would:** for ONE input, nothing: the points a hit checks are the points the
  full recognition checks for the same form (its ladder, its gap checks, its usual points), so a lambda it tells from the form, the
  hit tells too; the full recognition's extra calls are the bisection that locates a corner and the fit, which a form that already
  matches at every point does not need. (Both have the same blind spot: a feature narrower than the gap between two of those points,
  such as a spike between 190 and 195, is seen by neither.) For TWO and THREE inputs the hit sees the grid and each axis; the full
  recognition also probes each input's slice at the other bases (the shifted points of the origin and an interior point) and, for
  a rounded form, the whole dense set (a hit checks every other point of it): a lambda that matches the form on the grid and on
  every axis at the middle of the others and differs OFF the axes between grid points (a cross term, `p * q` plus a bump at
  `p = 0.3, q = 0.7`) gets the remembered form where a full recognition may have refused or recognised it differently. Two screens
  that use one stub with two such lambdas are what this needs. The sampled check is the net in a debug build; a release build has none.
- **What it does not do:** the FIRST open of a launch pays in full (the table's first-open column). The next open of the same screen in the
  same process, a second screen with a lambda already seen, and a recomposition that makes a new instance (a captured value that
  changed back to one already seen) are 1.3 to 6.6 ms. Across launches the entries could be kept by the host and given to the guest at
  start (they are plain components, `PerFrameComponent` JSON, keyed by a string): a guest-to-host store bridge is a schema change and a
  lock level, 1 day plus review; not built.

**(b), defer: what it would be, what the user sees, what it costs.** (Built since, in another shape and without the frozen value: §37.6.) The stub sends the value at rest as a constant form (one call of the
lambda at rest, the discovery that exists), the first frame draws it, and the probe runs after it. While nothing moves, the value at rest
is exactly what native draws. If the user drags, or an animation the screen started runs, before the form arrives, the host draws the
value at rest (it has no form to follow): a bar that does not move, an offset that stays, until the form comes as a property update and
the next frame follows it. So the first 0.7 to 1.7 s of an open can show a frozen animated value, which is a visible difference from
native that today's route does not have (it shows nothing for that long instead). "Slices of at most N ms" is not available for free:
the recognisers are straight-line functions of callbacks, and a slice boundary needs them resumable (`suspend` through `recogniseFloat`,
`segment`, `fit`, `recogniseTwo`, `recogniseThree` and their callbacks, `yield` between components and phases): 1.5 to 2 days. The
smallest indivisible piece today is one component (a setter of a layer block, one axis of an offset); the two-input ones are the largest
(not measured per component: `layer3` is 64 ms in all after (a), so probably 15 to 30 ms on the Mac, 180 to 360 ms on the A12), so
N = 100 ms on the A12 needs a cut inside a component too (the snap's candidates, the grid's rows, the refinement's rounds), about 1 more day. Two things a
deferred probe must also settle: the snapshot reads the probe makes (the caller's composition records them so a changed guest state
re-probes; outside the composition a deferred probe needs its own observer, or only the discovery call's reads count), and the pause at
touch-down (the guest cannot interrupt a running slice, so the pause is between slices). **A late form is applied like any property update**;
a late form that differs from `fb` at rest is a frame whose value jumps from the rest value to the animation's current one, once. Cost: 3
to 4 days with the slicing, one owner decision (below).

**(d), build time: what it needs and what it cannot do.** Recognise when the bundle is built (the guest runs in Node or QuickJS at publish),
ship the forms keyed by call site and verify a few of them at run time. *Needs:* a call-site identity (the guest has none: §37.3's
"a source position per literal", a compiler plugin or Compose's own key, which a generated stub does not see; or MS6's named screens, so
the publisher can reach the call site at all), the lambda's captured values at publish (a `translationX = progress * fillWidth` whose
`fillWidth` is the host's measured width is not known at build, and `Density` conversions are the host's), a representative run of every
screen's states (which branches the lambda takes). *Cannot:* lambdas whose captures are run-time values (sizes, the host's density, data
the app fetched), call sites that a publish-time run does not compose, and anything a compiler plugin cannot read from the source
(a lambda passed through a variable, built by a helper). *What `FormMemo` already gives it:* its entries are content-addressed, so a
publish-time run in Node can WRITE them (key and components JSON) as a bundle asset that the guest loads at start, and the run-time
verification is the one that exists: no call-site identity and no plugin, a hit wherever the build-time run met the same lambda and the
same ranges (the key holds the inputs' ranges, so a lambda over the host's measured size misses and recognises in full). Cost of that
seeding: an export and an import of the memo (0.5 day), a publish step that runs the screens (MS6's named screens, or the app's own
test run: 1 to 2 days), the asset in the bundle and the manifest (0.5 day). A compiler plugin that reads the lambda's expression: 3 to 5 days, and
it replaces the probe for the lambdas it can read only.

**The recommendation for 0.5.0 (the maintainer agrees with the review of #541, which disagreed with this section's first draft).**
Keep (a) and (c) (built). For the first open, the memo is filled by NF5's preparation, which composes the next screen before the tap,
with no new code: the memo is shared by the whole guest and keyed by content, so the real open, a few hundred milliseconds later, finds
its forms and is a hit (1.3 to 6.6 ms on the Mac, 16 to 79 ms estimated on the A12; measure that on the A12). Seeding the memo at
publish, (d), is NOT first: a key holds values that depend on the host's density (`dp` to px through `ProbeDensity`) and on measured
sizes, so forms seeded at publish miss on any device whose density differs from the publish run's, and it waits for MS6's named
screens. (b), defer, only for the opens that nothing prepared (a deep link, a screen with no preparation), later, if the A12 shows they
matter. **What the owner decides:** whether a frozen animated value in the first second is acceptable for those opens (the (b) rule),
and whether the host stores the remembered forms across launches (a bridge, a lock level). Until then the cost of a first open that
nothing prepared is: 1.4 to 61 ms on the Mac (17 to 735 ms estimated on the A12) by form, cold; later opens 1.3 to 6.6 ms (16 to 79 ms).

**A note for NF5 B3 (the preparation budget).** A single probe can exceed the 100 ms limit per preparation call (nf5-b1's decision (i),
provisional): `layer3` is 61 ms on the Mac and 735 ms on the A12, and one probe is not divisible today (the smallest piece is one
component of a block, probably 15 to 30 ms on the Mac, not measured, and a two-input component is not cut inside). Making a probe pausable, between the
components of a block and between the inputs and phases of a two- or three-input component (the ladder, the grid, the k refinement), is
the same resumable-recogniser work as (b)'s slicing: 1.5 to 2 days for the components, about 1 day more for a cut inside one. B3 can
instead count a probe as one unit and let a preparation call run to its end (the first call of a screen that has a three-value block
then costs 0.7 s on the A12, off the touch path but not under 100 ms); that is B3's decision, with this cost.

**Tests** (`PerFrameProbeCostTest`, 10 tests, JVM and Node; the harness's `verify` in QuickJS): the ULP read from the bits equals the old one
over the cases above; a second open is a hit with the same form and a fifth of the calls or fewer; a lambda that differs only far out
(a clamp at 5, a branch on a third value at `p + q >= 5`) is recognised in full or refused, not drawn as the remembered form; a lambda
that leaves the line between the old check's points and returns to it (one input, in a layer block; two inputs) is not given the line's
form (both tests FAIL on the first version: `expected 0 hits but was 1`), and is remembered and verified on the next open; a rounded
offset over one value and a layer block are remembered; the sampled check's probe bypasses the memo; the memo is bounded; an offset over
two values makes fewer than 2 200 calls (2 679 before). All 104 existing tests of `keliver-compose-values`, the composeui `PerFrameTest`
(0 differing pixels, 41 frames, 0 batches from the drag), `PerFrameLayerGateTest`, `AnchoredPerFrameTest` and core's
`AnchoredPerFrameFormTest` pass on this head; `apiCheck` (root) is green (the new `PerFrameProbeStats` members are additive, under
`@KeliverGeneratedApi`); wasm and the iOS simulator compile. The iOS simulator run is the maintainer's.

### 37.6 The first opening: the value at rest first, then the probe (built for 0.5.1)

§37.5's (b) is built, in the guest only: no wire form, lock or host changes, so a new bundle brings it to every 0.5.0 host.

**What the first frame sends.** One run of the lambda (the discovery, which exists) gives its value at rest and the animations it reads.
The form sent names those animations as its INPUTS and has constants as its outputs. A 0.5.0 host starts an animated input at its target
when it first composes it, so a complete form would draw the same picture at that moment; and it keeps the animations' state when a form
is replaced by another over the same inputs, so nothing jumps when the complete form comes.

**What does not wait**, because the value at rest is not what Compose would draw, or because waiting gains nothing:

| Case | What happens |
|---|---|
| the lambda reads a field the host moves on its own (a scroll position, a drag, a swipe) of an object the host has already, or whose value the guest does not know | probed in the composition: a restored list is already scrolled. An object the host has not been given yet waits since §37.8 |
| the lambda reads an infinite animation | probed in the composition: it never rests |
| the lambda reads no host value | nothing to probe: a constant, as before |
| the first run refuses the lambda (two values for one point, a write) | refused and reported at once |
| a screen nobody sees yet (NF5's preparation) | probed in the composition: filling the memo is what the preparation is for |
| a debug build | probed in the composition, so its exception still names the widget being composed |
| the animation gets a new target or spec, or the lambda reads another animation, before the probe | probed at once, in the composition that sends the new target: the host has the complete form for the whole movement |
| another lambda instance at the same place | probed at once, since §37.8 against the form the place sends: a few runs. Only a place's first one waits |

So the frozen value that §37.5 feared cannot be seen: an animation can only start with a new target, and that composition does not wait. A
screen whose effect starts an animation as it opens gains the first frame only: the probes of what moves run in the next one.

**Turns** (`PerFrameTurn`). One place is probed per frame, in the order the places were composed (the top of a screen first, which is the
nearest the guest can know: it has no layout). A frame in which the user touched something is left to that, 30 frames at most, so a finger
that never rests does not hold a form back for ever. A list or a pager that the app scrolls by itself counts as a finger, for its reports
are the same: on such a screen each place waits those 30 frames, and its picture stays right meanwhile. A place that leaves the composition leaves the queue and is never probed. The probe
runs in the frame's composition, so what it reads is observed as before. **The limit:** one lambda is one piece. A three-setter layer
block over three values still takes its whole 61 ms on the Mac (about 0.7 s estimated on the A12) in one frame; the first picture is on
the screen by then, but a tap in that frame waits. Cutting inside a lambda is §37.5's resumable recogniser, not built.

**A modifier's lambda** (`Modifier.offset { … }`) used to be probed when the modifier was made, outside a composable. It now travels in the
chain as a `ModifierPerFrameElement` and is probed by the widget that carries it, which knows the host's build and has a place. A read
of guest state in it now recomposes that widget and not the caller.

What counts as a touch: every event of the user that the runtime delivers, a widget's (a button, a slider, a text) and a modifier's. What the
host reports of itself does not: a size, a position, a visibility, an image's state, a command that has run. `onFirstVisible`, which
comes once, and a list's or a scroll's report, which a finger mostly causes, do count.

**Refused lambdas** are still reported in a release build, once, when the probe runs, so in their turn: the first place that waits one
frame later than before, the tenth about ten frames later, and each frame left to a finger later still. A place that leaves before its turn
is not reported.

**Cached first frames.** The frame the host keeps for the next launch is recorded from what was sent, so it may hold the value at rest;
it is drawn while nothing moves, and that is its picture.

**Tests:** `PerFrameFirstFrameTest` (the real guest runtime and protocol: what travels in each frame, and the lambda calls);
`PerFrameTest` and `PerFrameLayerGateTest` compare every frame's pixels with native Compose, in a release host too.

**Measured** (2026-12-31, QuickJS on this Mac, a new engine per run, median of 20 runs; `profileQuickJs` with `cards=plain+same+own`): the guest's
time to the first batch of a screen with nine cards, each with a four-setter `graphicsLayer {}` over its own animation.

| Screen | First frame before | First frame after | Later frames after (the first, then the others) |
|---|---|---|---|
| `own`: nine different lambdas | 277.5 ms | 11.4 ms | 31, then about 31 each |
| `same`: nine alike | 135.5 ms | 11.3 ms | 31, then about 13 each |
| `plain`: nine blocks of constants | 6.9 ms | 7.6 ms | none |

`plain` shows the price: about 0.08 ms for each per-frame lambda on the Mac, for the place that is remembered, also where nothing waits. The
later frames of `own` add up to the time the first frame no longer takes, spread over nine frames. **Not measured on a phone.**

### 37.7 The probe of a `graphicsLayer {}` block, cheaper (built for 0.5.1)

§37.6 moves the probe out of the first frame. This makes the probe itself cost less. It is in the guest only, and what crosses to the host is
the same, byte for byte. What was measured, and how: `docs/GUEST_PROFILE.md`, "Opening an ordinary page". A layer block is run at about 240
inputs to check a remembered form, and at more to find a new one. The work around those runs was most of the cost:

- **One recording, not 240.** Only the run at rest is sent. In a release host the other runs now go to a scope that keeps the numbers of the
  eight setters and does nothing else (`LayerNumbersScope`). In a debug host every run is still recorded, because a conversion
  that fails must throw at whichever input it fails.
- **The check points are made once.** They depend on the input's range and on the form's corners. Six blocks that come in the same way have the
  same points (`FormMemo.RangePoints`). Which points are asked did not change: §37.5's review settled that, and a check with fewer is not
  allowed.
- **Near enough, without the bits.** Kotlin/JS reads a `Float`'s bits through a buffer. One ULP of a number is never less than the number times
  2^-24, so a difference within that bound is within the tolerance. Only what is outside it is measured as before, so the check accepts the
  same values.
- **A setter that follows nothing costs one comparison** in the check of a remembered form. Most of the eight are such.
- **A first recognition finds those setters in one pass** (`componentsOf`), at the points `recogniseFloat` asks. It ran for each of the
  eight before. A component that is not one number at every point, a zero with a sign, and any refused input go to `recogniseFloat` as before.
  It asks in the same order as the pass, so it takes the values from there one after the other (`OnePass.at`) and runs the block only for a
  corner's bisection.

**Tests:** `LayerProbeRecordingTest` (how many recordings a probe makes, in a release and in a debug host), `PerFrameProbeCostTest` (the points
are made once; the constants of one pass are the ones the recognition finds; how many calls a block with constant setters takes). The
frame-by-frame comparisons with native Compose are §37.6's, unchanged.

### 37.8 Fewer runs, no work twice, and no frame that waits (built for 0.5.1)

§37.7 makes each run of a lambda cheap. This makes the runs few, and the work between them. It is in the guest only: the forms, the wire and
what a 0.5.0 host does with it are the same.

**What was worked out again although nothing had changed.** A caller that builds a list, or a modifier in a plain function, makes a new lambda
each time it runs, and Compose cannot keep the old one. Every guest frame of a page with such a caller probed its lambdas again. Now the
place (`PerFrameTurn`) keeps the form it sends (`PlaceForm`) and the next lambda there is asked at the points that tell another number:
three of a key's points, the ends of the usual range and of the domain, each corner and a point close to it on each side, all compared bit for
bit. Two more points rotate. A lambda that passes takes the old one's place (`PlaceLambda`): nothing is recorded, compared as text
or sent. The rest of the check's points are asked in the frames after it, 60 runs a frame for the whole page. A point that differs starts the full
recognition.

- **What that leaves.** A lambda that has the old one's values at every telling point and another value between two of them is drawn with
  the old form until the check comes to it: 4 to 35 frames once the lambda rests, about 120 while it changes in every frame. Before,
  it was found in its own frame. No point is left out.
- A new target of an animation is the same lambda over the same range, so it costs its run at rest and the telling points. A range that
  grows (a target outside the usual range) is recognised in full.
- A debug host recognises every lambda in full, at its composition.

**A block that never reads `size` is not probed again at another size.** A `graphicsLayer {}` block is recorded at the size zero first, and was
probed again when the host reported the real one. Now a run that reads `size` says so (`perFrameSizeRead`), at rest or at any probe value.
That also mends a wrong form: a block that came to `size` only while it moved (`if (p > 0f) translationX = p * size.width`, with p = 0 at rest)
kept the form of the size zero, because only the run at rest was asked.

**The straight pieces are read from one pass** (`PieceFinder`). `recogniseFloat` fits some points, halves its way to each corner over the bits
of a `Float` (25 to 30 runs each), asks the points between and begins again where they disagree. One setter of a card took 130 runs and
more. Now one pass asks all the points, for all setters together, and the rest is arithmetic: a piece's end is found by halving over the
points, and a corner is where two lines meet. A component that this does not explain goes to `recogniseFloat`, which gives its
form or its refusal as before. What the checks are, and why nothing is lost:

| Before | Now | Why it shows the same |
|---|---|---|
| the tolerance of rule (4) at the ladder, in the gaps and over the usual range | the same points, the same tolerance | |
| halving to two neighbouring floats at a corner, and no jump there larger than the tolerance | one run on each side of the corner, where the two lines are the tolerance apart | the lambda is on the left line at one and on the right line at the other, so it changes over between them, where the lines differ by no more than the tolerance |
| two points in the gap on each side of a corner | the same | |
| a clamp's bound is exact | the cut is moved into the flat side until the lambda has the bound there; if the lines then are more than twice the tolerance apart at the cut, the lambda jumps, and `recogniseFloat` decides it | |
| the closest coefficients, by every point | by 24 points, those of the usual range first | a preference among forms that all pass; the check uses every point |
| a second setter with the same values: recognised again | takes the first one's form, when all values asked are equal, those at the corners too | |

**No frame waits** (`PerFrameTurn`). §37.6 left lambdas that follow a drag in the first frame. They now wait for a turn as well, while the
host has not been given the object yet: it will make it with the value that the guest knows, so the value at rest is what it draws. One
place is probed in a frame. Places that follow such a field come before those that follow an animation, and a finger does not hold them up.

- **When the finger comes before the form:** a card that has none yet stands where it was. Each frame one more card gets its form, and the host
  draws it at once where the finger is. For nine cards that is nine frames.
- **What does not wait:** an object the host has already (a card that joins a strip while it is dragged), and a value the guest does not know
  (a drag whose anchors come after the first layout). Their value at rest may not be what is on the screen.
- The guest does not know what is on the screen, so the order is that of the composition.
- **The limit** is §37.6's: one lambda is one piece.

**Who keeps a probe** (`PerFrameCache`, `PerFrameTurn.keeps`). The cache is for the whole app and its key is the lambda, which refers to its
screen; so 256 entries kept closed screens alive (KNOWN_BUGS U96). Now the cache counts the places that send each lambda, and an entry goes
with the last one, in release and in debug builds. A debug host's places have a `PerFrameTurn` for this alone.

- **Per lambda, not per composition.** A count of the living places of a whole composition would keep a page that closes inside an app whose
  other pages stay (a bar with one animated layer is enough).
- **Counted in the composition,** not once it is applied: the page that takes another's place is composed first, so a lambda that both send is
  never without a place. A composition that fails gives its places back (`onAbandoned`).
- **The bound of 256** stays, for screens that stay. It is also the only end of an entry made outside a composition, which no generated widget does.
- **What it costs later:** a lambda that an app keeps itself and shows again after its last place has left is recognised again, mostly from the
  remembered forms (§37.5).
- A debug build now keeps the last two lambdas of a place, as a release build did.

**What was judged and not built.** Recording the operations of a lambda once with a tracing number: Kotlin/JS compiles `Float` arithmetic to
plain JavaScript operators, which cannot be replaced. Taking one card's form, shifted, for the next card: the numbers differ per card and
another place may run other code, so it would need the same check, and the check is what costs. Probing a drag only between its anchors: a
spring goes past them. A first form sent before all its points are checked: it could be wrong on the screen.

**Tests:** `PerFramePiecesTest` (the nine cards at four densities against the lambda itself over the whole range, lambdas that have no form,
and the number of runs), `PerFramePlaceFormTest` (a lambda made anew in each frame: its runs, and each way it can differ),
`PerFrameLayerSizeTest`, and `PerFrameDragTest` (one card a frame, a limit on the runs of each frame, a drag that starts before the forms
are there).

**Measured** (2027-01-01, QuickJS on a Mac, a release bundle, a new engine for each run, medians; `keliver-compose-bench`, ms and calls of
the lambdas). "`main`" is a7833ee9f, before §37.6 to §37.8; "With §37.7" is the code this section started from. "Page alone" is the same
page with layers that follow nothing. Not measured on a phone.

| Case | `main` | With §37.7 | With §37.8 | Page alone |
|---|---|---|---|---|
| strip: nine cards on one drag, until all forms are there | 665 / 20033 | 497 / 5946 | 44 / 2788 | 10.5 |
| strip: the longest frame | 665 | 497 | 11–14, the first one (9 calls); each later one 3 to 4 | 10.5 |
| carousel: three cards, in all | 167 / 6715 | 118 / 1687 | 25 / 897 | 5.9 |
| carousel: the longest frame | 167 | – | 8.5–10 | 5.9 |
| bar: each change of a target | 66–131 / 2350–4700 | 15.5–16.4 / 2350 | 13 / 80 | 11.0 |
| fade: the opening, in all | 13.5 / 1840 | 7.5 / 472 | 6.6 / 245 | 2.8 |
| fade: each change of the target | 6.7–12.4 / 235–470 | 1.8–2.0 / 235 | 1.6 / 8 | 1.65–1.9 |
| a frame in which nothing changed | 0.13 / 0 | 0.14 / 0 | 0.13 / 0 | |
| a frame that only makes the bar's lambdas anew | 55 / 2115 | 12.2 / 2115 | 2.7 / 90 | |

The two numbers of a longest frame are two bundles of nearly the same code: about 2 ms come once for each engine, and not always in the same
frame (a garbage collection, most likely).

**The floor.** A form is checked at about 241 inputs, and that number did not go down. So the strip needs 9 × 241 runs, about 10 ms here,
besides the page itself (10.5 ms) and one short frame for each card.

## 36. MS4-20c: `AnimatedContent` and `Crossfade` (K5)

What the K5 error stubs of MS4-09 (§28) are replaced by: the guest composes only the CURRENT target's content, and the
host's real `AnimatedContent` keeps the outgoing one alive.

- **Two new extras** (outside the lock, as every extra; §14): `ExtraAnimatedContent` (widget 505: `key: String`,
  `transition: String`, `contentAlignment`, children) and `ExtraCrossfade` (widget 506: `key`, `animationSpec`, children).
  (504 is `SlotPlaceholder`.) The guest's `AnimatedContent`/`Crossfade` (hand-written, `dev.keliver.compose.animation`)
  call them with `key = wireKey(contentKey(target))` (typed like a lazy item's key; two distinct keys that print alike are
  refused in the guest) and compose `content(target)` inside, under `key(contentKey)` so state is per content as in Compose.
- **The host** (`ComposeUiExtraAnimatedContent`, `ComposeUiExtraCrossfade`, `AnimatedContent.kt`) calls Compose's real
  `AnimatedContent(targetState = key)` / `Crossfade`. For each key it keeps the widgets the guest gave it
  (`ScopedChildren.snapshot`, taken on every pass for the current key, so later changes of the current key's children are
  kept) and draws them from ONE call site: `if (key == current) liveWidgets else kept[key]`, through the same
  `RenderChildren`, so `key(widget)` keeps each widget's host state (a scroll position, a running host animation) when
  its content turns from the current one into a leaving one (the first version had two call sites, which Compose treats
  as two groups: it rebuilt the leaving content as its exit began; review of #415, H1;
  `leavingContentKeepsItsHostStateThroughTheExitLikeNative`). A copy is dropped when Compose disposes its content. Nothing
  crosses the bridge while the host animates; the guest's new target is one batch (key, transition, children).
- **`transitionSpec` runs in the guest**, once per change of key (`remember(wire)`), with `initialState` = the previous
  target and `targetState` = the new one, against `AnimatedContentTransitionScope` (values module): `slideIntoContainer` and
  `slideOutOfContainer` are recorded as parts (a direction code and a spec); the host rebuilds the real transition on its own
  scope (`toCompose(scope)`), where the container's size is known. `togetherWith`, `ContentTransform` (with `using` and
  `targetContentZIndex`) and `SizeTransform` are hand-written mirrors. The `ContentTransform` travels as JSON
  `{"enter":[parts],"exit":[parts],"z":f,"size":null|{"clip":b,"spec":{…}}}`, the same parts `AnimatedVisibility`'s
  `enter`/`exit` send.
- **Decision: a JSON mirror, not the MS4-42 call record (maintainer's ruling 2026-12-09: accepted, the owner may
  overturn).** The row asked for "a call record". `ContentTransform`, `SizeTransform` and `EnterTransition` exist as MS4-42
  call records, but only in `dev.keliver.calls.compose.animation`, a package screens do not import; the `EnterTransition`
  that `fadeIn()` returns for `AnimatedVisibility` is the values module's parts mirror, and using the call records would
  need a second `fadeIn`. So the transition is the data `AnimatedVisibility` already sends. The unused call-record
  producers for `ContentTransform` and `EnterTransition#plus` in `values.lock.json` (tags 1, 5 and 7) STAY: the lock is
  append-only, so they freeze unused with 0.5.0.
- **The format is frozen with 0.5.0, and pinned.** `ContentTransformWireTest` (values) holds the guest's JSON to goldens;
  `ContentTransformDecodeTest` (core-composeui) decodes the same texts, and pins that a missing field, an unknown slide
  direction or text that is not JSON is REPORTED once (the mismatch channel) and the change has no transition, never a
  throw in the host's composition. What changing the format costs after the freeze: a new host feature
  (`keliver.animatedContent@2`) and a host that decodes BOTH formats for as long as a bundle with the old one can run (the
  guest would send the new one only to a host that declares `@2`); the values module's `ContentTransform` class changes
  binary shape. A part added to the existing format (a new slide kind) needs no new feature, only a host that reports an
  unknown part, which every host here does.
- **Without the feature** the guest lays the content out in `Box(modifier, contentAlignment, propagateMinConstraints = true)`
  (Crossfade: `Box(modifier, propagateMinConstraints = true)`): `AnimatedContent` hands its own incoming min constraints to
  the content, which the same-source no-feature test caught (a 30 dp child was stretched to the container's 120 dp natively;
  review of #415, M1).
- **The guest's `SentKeys` is bounded** (review of #415, M4): it remembers the most recent 16 distinct content keys
  (`SENT_KEYS_LIMIT`, most recently used last), for the collision check only. The host does not report finished exits to the
  guest, so a bound by count needs no new event; a collision with a key older than the 16th most recent goes undetected (the
  host shows at most the current key and the ones whose exit is running). `SentKeysTest` holds a counter changing 10,000
  times to 16 entries.
- **Known, not fixed (one line each; U53 has the detail):** a leaving copy is snapshotted when the host recomposes, so a
  batch that changes A and is followed by one that switches to B before a recomposition leaves A's copy without it (L2);
  nothing enforces that nodes under these widgets are never pooled for reuse, though the generated API has no
  `Modifier.reuse` (L5); an exit longer than the host's leak-detector threshold would be reported as a leak (L6).
- **`SizeTransform`'s spec lambda** takes the measured sizes, which the guest does not have: it is called with three probe
  sizes, and a spec that differs between them is an error with a message (U53).
- **D2.** A host without tags 505/506 would throw on the unknown widget. The guest sends them only to a host that declares
  `keliver.animatedContent@1` (`KeliverHostFeatures.ANIMATED_CONTENT_1`, declared by the 0.5 production-host template); on any
  other host the target's content is shown with no transition, and the guest says so once. That fallback is a plain `Box`
  with no semantics node, where Compose's own `AnimatedContent`/`Crossfade` has one: an adopter-visible accessibility
  difference (one empty node fewer) on a host without the feature (U53), fixed by declaring the feature.
- **Stubs.** The generator's K5 stubs for `AnimatedContent`, `Crossfade`, `togetherWith` and `SizeTransform` are gone
  (`handWrittenFunctions` in core.json: a stub twin of a hand-written function shadowed it under an explicit import). What
  stays an error: `Transition<S>.AnimatedContent`/`Crossfade` (hand-written, deprecated, with a message), the
  `initialOffset`/`targetOffset` lambdas of the slide functions and `slideInVertically { it }` style offset lambdas (both built in
  §48); `animateItem`'s spec overload was one too until §36.2.
- **Built in §36.2 (2026-12-21): `animateItem`'s spec overload.** The paragraph below is the reason it waited. It needs the §5 wire marker for a nullable parameter with a non-null default,
  a generator change of its own; left for a follow-up row. (2026-12-19: that wire change is MS4-08's nullable-modifier half
  (`animateItem` is a scoped modifier, whose serializer cannot carry a nullable property, which `Classify` drops), so the marker
  and the three specs are folded into MS4-08, which lands after MS4-40; about 1 agent-day of its 1.5.)
- **Known difference (U53).** The outgoing content is the host's copy of what the guest last composed for that key: it stops
  following the guest's state while it leaves.

### 36.1 K5 samples in the generated corpus (MS4-20c step 3)

C4 says every lock entry has a generated sample. `AnimatedContent` and `Crossfade` have no lock entry (extras 505 and 506,
§33.2: outside the lock, no lock level of its own), so the generator never sampled them, and the hand-written same-source tests
(`AnimatedContentSameSourceTest`) stood in. They now have samples in the generated corpus too:

- **Where they are written.** In `core.json`'s `corpus.handSamples`: an id (`AnimatedContent#defaults`), the API the row names,
  the imports (Compose's; the guest copy's are rewritten as for any sample) and the body. `CorpusEmitter` appends them to its
  sample list after the generated ones and adds one report row per API (kind `hand-written`, support `full`, 2 samples), so the
  report's count goes from 309 to 311 entries (the lock's 309 plus these two). No generator wire change and no lock change.
- **Two samples each**, as for a lock entry: the defaults (the first composition, default transition or spec) and every
  parameter given (`transitionSpec` or `animationSpec`, `contentAlignment` in a box larger than the content, `label`,
  `contentKey`). Crossfade's explicit sample has no `contentKey`: Compose's top-level `Crossfade` takes none (only
  `Transition<T>.Crossfade` does), so the guest's `contentKey` has no native twin to compare against; the native copy would not
  compile. It is a guest-only parameter, noted here.
- **What they check.** The corpus draws one composition, so no transition runs: `CorpusTest` compares the guest and the native
  copy's first composition, and `ProductCorpusFrameGateTest` replays them through the frame recorder. The animation itself stays
  checked by the frame-by-frame same-source tests, which these samples do not replace.
- **The harness declares the feature.** Without `keliver.animatedContent@1` the guest draws the content in a plain `Box` (D2,
  above), which has no semantics node where Compose's `AnimatedContent`/`Crossfade` has one: the first run of the oracle found
  exactly that (pixels equal, trees different). `CorpusTest` now passes `ANIMATED_CONTENT_1` to the guest host (`renderPair`'s
  `features`, empty by default), and the semantics oracle finds the four samples equal on the
  host's real path: 544 of 544 samples equal. `ProductCorpusFrameGateTest` declares it too. So does `GoogleSamplesTest`
  (review fix): Google's `SimpleAnimatedContentSample` and `CrossfadeSample` had listed an unexplained extra node under
  native; it was this same fallback `Box`, and with the feature declared (as the production-host template does) both are
  equal, so their two expected differences are removed.
- **The frame gate.** The recorder refuses these four screens (`not recorded: notReplayable:widget:10000505` and `…506`, the
  same class as `BasicTextField`: a time-driven widget the recorder never replays), so `frame-gate.expected.txt` gains those
  four lines and no existing line moves.
- **Not covered.** `Transition<S>.AnimatedContent`/`Crossfade` stay error stubs (above); no sample, and no row.

### 36.2 `animateItem`'s specs (MS4-20c's remainder, the §5 marker for a nullable modifier parameter)

`Modifier.animateItem(fadeInSpec, placementSpec, fadeOutSpec)` has three `FiniteAnimationSpec<…>?` parameters whose defaults
are springs, not `null`: an explicit `null` means "no fade in" (or no fade out, or no placement animation), which is not the
default. A modifier's serializer cannot carry a nullable property (§19), so `Classify` had dropped all three and the guest
could only write `animateItem()`; the host always applied Compose's defaults.

- **The wire.** Each spec is an ordinary non-null property of the modifier, `AnimationSpecWire` (the JSON the animation family
  already sends: `tween`, `spring`, `snap`, with `repeatable` and the like refused as in `FiniteAnimationSpec`), plus the
  `…IsDefault` flag every non-literal default already has (§5 case 2, as `animateContentSize`'s). The **§5 marker** is a value
  of the wire class: `AnimationSpecWire.ExplicitNull`, the object `{"null":1}` (an object, not `JsonNull`, so no protocol
  path reads it as an absent property), which `isExplicitNull()` recognises. The guest sends
  `spec?.wire ?: AnimationSpecWire.ExplicitNull` and `specIsDefault = spec == default`; the host takes the default when the flag
  is set, `null` for the marker, and otherwise `toCompose<Float>()` (or `<IntOffset>`). Three states, one property, no
  nullable on the modifier. The default is the same expression Compose has, copied (§5 case 2); its local is typed
  (`val default_fadeInSpec: FiniteAnimationSpec<Float>? = spring(…)`), because a `Float`'s `spring` has no type argument to infer.
  The spec values are the animation family's mirrors (MS4-20b), so the call records of `tween`/`spring` are the existing
  `AnimationSpecWire`, not an MS4-42 call record.
- **Scope of the generator change.** Only a **modifier's** parameter whose type is a `TypeMap.generic` one (nullable, with a
  non-null default): `TypeMap.modifierExplicitNull`. A widget's nullable-with-a-non-null-default parameter keeps §5's wrap
  and its own message (`hasExplicitNull`); a nullable modifier parameter of another wire class (`role`, `onClickLabel`) is
  still dropped. The one new member of the lock is the three properties of `animateItem`'s three declarations.
- **The lock.** `core.lock.json`'s level 30 becomes **31** (the generator appends it: the three `animateItem` entries' `wire`
  lists `fadeInSpec`, `placementSpec` and `fadeOutSpec` at 31; their tags and `since` do not move; `core-extras` is not
  touched). The prototype `gatea.lock.json` goes 5 to 6 the same way (never published; MS4-40 retires it). The core lock is at
  level 1 of the product freeze (free until it), so a changed wire for an existing modifier is the lock's ordinary append, as
  `since`/`wire` levels record.
- **An older bundle on a newer host (the direction that matters).** A level-30 bundle sends `{}` for `animateItem`; the
  level-31 modifier class has six required fields (three specs, three flags) with no defaults, so the host's decode throws
  `MissingFieldException`, and MS4-23's gate lets the bundle through (30 <= 31). **Ruling (maintainer): ACCEPTED until the
  freeze reset.** No published host or bundle has level 30, and PLAN C3a resets every pre-freeze bundle and level. (The other
  direction, a level-31 bundle on a level-30 host, is refused by the manifest: the requirement is `ComposeApi.LEVEL`.)
  **After the freeze this is not allowed:** an existing modifier may not gain a required field (KNOWN_BUGS U67). The
  generator must then give the new field a default (for a spec: the `…IsDefault` flag defaulting to `true`, so an absent
  property means "Compose's default"). **No test pins this for the generated groups' locks today** (U67's refusal is the
  extras lock's, `ExtrasLockTest.aNewMemberWithoutADefaultIsRefusedByName`); it is filed as an open item in U67.
- **The tests.** `AnimateItemSameSourceTest`, native Compose and the guest side by side, frame by frame on the test clock
  (16, 96, 192, 304, 400 ms and settled after each of three changes: an item added at the top, one removed from the middle,
  the rest moved), `LazyColumn` with keys, for four panels: Compose's default specs, three 300 ms tweens, `null` for both
  fades, and `placementSpec = null`; and a guard that the marker reaches the host (the null-fade guest differs from native's
  default fades while the added item would fade in). Each asserts 0 differing pixels and 0 change batches after the batch that
  carries the change. The generated corpus samples the three declarations (defaults, and `tween(300)` for every spec).
- **Not covered.** `animateItem` in a pager's or carousel's item scope (no such modifier in Compose); an `AnimationSpec` that
  is not a `FiniteAnimationSpec` (`animateItem` takes none); `placementSpec`'s `visibilityThreshold` in the corpus's explicit
  samples (a `tween` has none).

## 35. MS4-50, MS4-50b: Material 3 1.4's additions (WideNavigationRail and the carousels; loading indicators not yet)

- **What the pinned Compose has.** The stack's Material 3 is the JetBrains `material3` 1.9.0 artifact (on CMP 1.12.2), which
  carries AndroidX material3 1.4.0's API. It has `WideNavigationRail`,
  `WideNavigationRailItem`, `WideNavigationRailState` (an interface, with `rememberWideNavigationRailState`) and the
  carousels (`androidx.compose.material3.carousel`). It does **not** have `LoadingIndicator` or
  `ContainedLoadingIndicator` (no public function of that name exists in the jar; they came with a later material3), so
  there is nothing to generate, no determinate overload to stub, and nothing for MS4-51b to bind. They enter with the
  Compose bump that brings them (the generator reads the jar, so listing their spec then is all it takes).
- **Placement: `WideNavigationRail` and its item go to core.** The row's rule is that navigation and containers are core
  (like `NavigationRail`, `NavigationBar`, the drawers); the overlay-like `ModalWideNavigationRail` (a modal surface,
  `ModalWideNavigationRailProperties`) belongs to `material3-overlays` and is **not** generated here (its three Google
  samples stay listed). **Ruled by the maintainer (2026-12-08): the rail stays in core.** Core already reaches Material 3's
  strings table (`getString`, the 1.25 MB `l10n` table) through `TextField` and `ModalNavigationDrawer` (#399), so the one
  pre-0.5.0 size measurement cannot single out the rail, and moving it to an optional group would not remove the table
  from core. (Whether the rail's own renderer calls `getString` was not checked; it does not change the placement.)
  No size measurement was run (owner's rule).
- **`WideNavigationRailState` is a G2 remote object** (`remoteObjects`, seeded from `initialValue`). Its enum
  (`WideNavigationRailValue`) crosses by name, which needed `rememberWideNavigationRailState` in `enumDefaultFactories`
  (§32: otherwise the factory's `initialValue` is left to the host and the field cannot be seeded). Fields
  `currentValue`, `targetValue` and `isAnimating` are observed; `expand()`, `collapse()`, `toggle()` and `snapTo()` are
  commands. Colours and the item's `iconPosition` follow the existing factory rules (`WideNavigationRailDefaults.colors`,
  `WideNavigationRailItemDefaults.colors` and `.iconPositionFor` are factories in the lock). `windowInsets`, `arrangement`
  and `interactionSource` stay host-side or error overloads, as for the other navigation widgets.
- **The carousels (MS4-50b).** `HorizontalMultiBrowseCarousel`, `HorizontalUncontainedCarousel` and
  `HorizontalCenteredHeroCarousel` (as cheap as the other two: one more declaration line) take
  `content: @Composable CarouselItemScope.(itemIndex: Int) -> Unit`. By its type alone that is K5 (guest data), a slot
  kind with no producer; but the host, not the guest, decides which items a carousel lays out, as it does for a pager's
  pages. So `CarouselItemScope` joins `HOST_CHOOSES` (K7) and `TypeMap.lazyScopes` (K9 windowed content), and the
  carousel is built exactly as `HorizontalPager` is (§16, MS4-38): the generator's `LazyScope.pager` flag (now "pages or
  items") picks the indexed form.
  - **The guest's window.** `rememberCarouselWindow(state, content)` (`CarouselDsl.kt`, hand-written like
    `PagerDsl.kt`) makes a `LazyWindow` that composes the items around the one the host reports laid out, each an
    `ExtraLazyItem`; items outside it are placeholders. The item count is the one the screen gave
    `rememberCarouselState(initialItem, itemCount)`: the generated proxy samples that lambda and sends it, and the
    window reads it from the proxy's wire (`itemCount`), so both sides count the same items. The initial item is the
    `currentItem` field, peeked. The wire's synthetic properties are the lazy ones (`content.before`, `.after`,
    `.viewport`) and `state.report`.
  - **The host's renderer.** The generated widget calls the real carousel with
    `content = { item -> lazyPage(…) }`, where `CarouselItemScope.lazyPage` (in `LazyRuntime.kt`) renders the guest's item
    in the carousel's **real** `CarouselItemScope`, so `maskClip` and `maskBorder` (the scope's two member modifiers,
    generated as scoped modifiers whose host conversion runs `with(scope)`) are the real ones. The guest's scope
    interface carries the same two members and forwards each as a recorded modifier; nothing about the mask is computed
    in the guest. **The viewport.** `CarouselState` has no public layout info (its `pagerState` is internal), so
    `CarouselSource` takes the viewport from the items the carousel composed (each item registers in a
    `DisposableEffect`) widened to `currentItem`, and is `currentItem` alone before the first layout. There is no fling
    prediction (the pager has `targetPage`; the carousel has nothing like it): the multi-browse and centered hero carousels
    advance one item per fling, but the uncontained carousel's default is a free, non-snapping fling, so an ordinary fling
    there can show placeholders at the leading edge until the window follows the host's reports (U52). The range runs from the
    lowest to the highest composed item, so a pinned item far away would widen the guest's window (U52).
  - **Where a mask applies (review-419, M1 and M2).** The carousel's two scope modifiers are the first **in-place** scoped
    modifiers (`TypeMap.isInPlace`): the group's `applyGenerated` walks the guest's whole chain in order
    (`Modifier.forEach`) and applies `maskClip`/`maskBorder` at their place in it, on the nearest enclosing slot scope of
    that type (`nearestScope`, the carousel's scope registered with `ScopeChain.need`), so `padding(8.dp).maskClip(s)` and
    `background(X).maskClip(s)` draw what Compose draws and a mask on a widget nested in the item finds the item's scope.
    A mask composed where no enclosing slot gives that scope reports once and is not applied. **`LazyItemScope`'s
    `fillParentMaxWidth`, `Height` and `Size` are in place too (2026-12-25)**: they measure where they stand, so
    `padding(8.dp).fillParentMaxWidth()` is as wide as the list, as in Compose. The host alone changed: the guest always sent its
    chain in order, so no wire, lock or level moves and an older bundle draws right on a new host. Every other scoped modifier
    (`weight`, `align`, `alignBy`, `matchParentSize`, `animateItem`) is applied first, ahead of the unscoped ones, and draws the same:
    it only gives the parent data, read from the whole chain (`ModifierPlacesTest`: 0 differing pixels each after a padding, a
    background, an offset or a size; `alignBy(line)` is not in that test, `alignByBaseline` is). A widget that is not generated never calls `applyGenerated`, so its slot applies the in-place
    ones first (`applyScoped`'s `inPlaceToo`). A based group's `menuAnchor` stays first (U62).
  - **`CarouselState` is a G2 remote object** (`initialItem=currentItem`, so the item survives save/restore). Observed
    fields: `isScrollInProgress`, `currentItem`, `canScrollForward`, `canScrollBackward`, `lastScrolledForward`,
    `lastScrolledBackward`; awaited commands: `scrollToItem`, `animateScrollToItem` (its `animationSpec` is left to
    Compose's default). `dispatchRawDelta`/`scroll` (a lambda) and `scrollIndicatorState` are error stubs.
  - **Excluded, with reasons.** `carouselItemDrawInfo` (the scope's synchronous read of the item's size and mask, a
    K13 answer: error stub); `rememberMaskShape`; a custom `flingBehavior` (the pager's rule: the carousel's own fling
    applies; the overload that takes one is an error naming it); `contentPadding` and the item widths cross as values.
  - **Gate.** `CarouselTest`: each carousel draws the same pixels natively and as a guest at rest and after a tap whose
    handler sends `scrollToItem(3)` (0 differing); over the real protocol a 500-item carousel composes a window of the
    items, its two commands reach the real widget and `currentItem` / `canScrollBackward` come back, the window follows.
    The corpus has the carousel samples. **Google's five carousel samples stay `android-only`**
    (`R.drawable`, `stringResource`, an `activity` reference): they are not the gate, and each is listed in
    `samples.manifest` with its first blocker.

## 38. MS4-49: `AnnotatedString`'s links and inline content

(Placed last; §35 to §37 are the other parallel PRs'.)

- **What a guest writes.** Compose's own names, rewritten only by the import: `buildAnnotatedString { append(…);
  withStyle(SpanStyle(…)) { … }; withLink(LinkAnnotation.Url(url, TextLinkStyles(…))) { … }; appendInlineContent(id) }`,
  `Text(annotated, inlineContent = mapOf(id to InlineTextContent(Placeholder(…)) { … }))` and `BasicText(annotated, …)`.
  The guest's `AnnotatedString`, its `Builder`, `LinkAnnotation` (`Url`, `Clickable`), `LinkInteractionListener`,
  `SpanStyle`, `ParagraphStyle`, `TextLinkStyles`, `Placeholder`, `PlaceholderVerticalAlign` and `InlineTextContent` are
  hand-written mirrors (§6): keliver-compose-values (`SpanStyle.kt`, `Placeholder.kt`, `wire/AnnotatedStringWire.kt`) and
  keliver-compose-core-compose (`ui/text/AnnotatedString.kt`, `foundation/text/InlineTextContent.kt`). They are not call
  records: the lock's `AnnotatedString` producers (tags 495–500) carry the text only, and the G1 `SpanStyle` mirror takes the
  calls module's own `FontWeight` and `TextAlign`, which would clash with the widget API's hand ones. `SpanStyle` carries
  the fields `TextStyle` does plus `background`; `ParagraphStyle` carries `textAlign` and `lineHeight` (the first slice;
  MS4-49b below added the rest).
- **The wire is a widget parameter, bound to its widget.** `AnnotatedString` joined `TypeMap.actionBinding` (§30's IME
  bindings): the parameter is `AnnotatedStringWire` (a hand JSON class, as `CallRecordWire`), the guest stub binds it
  (`rememberAnnotatedStringBinding`) and the host's event comes back as the widget's own `text.event` (an Int: the link's
  id). The generator needed only a per-binding wire class (`TypeMap.bindingWire`). Two declarations take it: core's
  `Text(AnnotatedString, …)` (GenText2) and `BasicText(AnnotatedString, …)` (GenBasicText2). `AnnotatedString` as another
  parameter's type (a text field's `value`, `Modifier.semantics { text = … }`) is not generated.
- **`AnnotatedStringWire`, frozen at 0.5.0** (goldens: `RichTextTest.theWireIsFrozen`, `theWireKeepsApplicationOrderUtf16OffsetsAndOccurrenceIds`): a JSON array
  `[text, [annotation…]]` in APPLICATION order (see below); an annotation is an array whose first element is its kind and
  whose offsets are UTF-16 units of `text`:
  `["s",start,end,<SpanStyle>]`, `["p",start,end,<ParagraphStyle>]`, `["u",start,end,url,<TextLinkStyles>|null,linkId]`,
  `["c",start,end,tag,<TextLinkStyles>|null,linkId]`, `["a",start,end,tag,annotation]` (a string annotation: Compose's
  inline content is one, with `INLINE_CONTENT_TAG`; its `annotation` is the OCCURRENCE's id `id#n`, n counting the string's
  inline annotations from 0). Styles are objects of the fields set (colours as the `Color` codec's
  number). New kinds append; a reader ignores elements past those it knows.
- **A link's listener stays in the guest; the link crosses as an id.** The guest numbers the links that HAVE a listener in
  annotation order (`linkId`, -1 for none). The host builds Compose's `LinkAnnotation.Url`/`Clickable` with a listener
  that sends the id (the widget's `text.event`), so Compose's own gesture handling (hit testing, focus, hover, the
  semantics `Link` actions, Material's default link style) is what runs; the guest runs the listener of the link at that id
  in the table of its LAST composition (the wire the host holds). A `Url` with no listener has id -1 and no listener on
  the host, so Compose opens it with the platform's `UriHandler`, as natively; a `Url` WITH a listener runs it instead,
  and a `Clickable` with none does nothing, both as in Compose. The listener runs a message after the tap, not inside
  Compose's handler (the K13 rule: nothing it could return crosses). An unchanged wire is the same host `AnnotatedString`
  (the listeners are made once per distinct wire), so a recomposition does not relayout the text; the style colours resolve
  each composition, so a theme reference follows the theme.
- **Annotation order is application order.** The guest's builder keeps annotations in the order they were pushed or added
  (a pushed one is in the list from its push, its end set at pop), as Compose's does, so an outer style comes before the
  style nested in it and the host, adding them in that order, lets the inner one win (`RichTextPanel`'s nested case is
  pixel-equal to native; the golden `theWireKeepsApplicationOrderUtf16OffsetsAndOccurrenceIds`).
- **Inline content is a slot, composed per occurrence.** `inlineContent: Map<String, InlineTextContent>` is the generator's
  new `SlotArg.INLINE`: the schema property is a `@Children` list, and the guest stub composes
  `ComposeInlineContent(text, map)`, which, as Compose does, makes ONE child per OCCURRENCE of an inline annotation in the
  string (an id used twice has two instances, each with its own state), calls the entry's composable with that
  occurrence's ALTERNATE TEXT, and composes nothing for an entry no annotation names. Each child is an `ExtraInlineContent`
  (tag 507; the occurrence's wire id `id#n`, the placeholder's `width`/`height` as `TextUnit`s and its vertical alignment as
  Compose's own number 1–7), and `toWire` writes the same `id#n` into the string's inline annotation. The host's renderer
  makes the map from the children (`rememberHostInlineContent`): `InlineTextContent(Placeholder(…)) { child.Render() }`, so
  Compose's text layout reserves the room and places the real content in the line. The guest's `Placeholder` refuses an
  unspecified size as Compose's does (`RichTextTest.aPlaceholderNeedsASize`).
- **The host reads each annotation alone.** One annotation it cannot read (a newer guest's value form inside a known key,
  a short array) is skipped and reported by its kind and the error's class, never the text or the wire (user text must
  not reach the host's log; the reports are few, so `GeneratedMismatches.seen` stays bounded); a style field the host does
  not know is reported once. A field added to `SpanStyle` after 0.5.0 is dropped by every 0.5.0 host (reported), which is
  why the remaining fields were MS4-49b, before the freeze (below).
- **The lock (core level 26, on #422's level 25; regenerated 2026-12-12).** Two widgets: `Text(text:AnnotatedString, …)` (tag 122,
  `GenText2`) and `BasicText(text:AnnotatedString, …)` (tag 123, `GenBasicText2`); their parameters, `text.event` the synthetic event, and
  `inlineContent` as a children tag. `ExtraInlineContent` (507) is an extra: outside the lock like the other extras (§14, 502–504).
  The values lock is unchanged (no widgetAliases, no producers). Another open PR taking level 26 or tags 122/123 means a
  regenerate at integration (the lock is append-only).
- **The editor leaves them out.** The ingest's catalog skips a widget whose first parameter is an `annotatedString`, so
  `Text("x")` binds to the String overload as before and a `Text(buildAnnotatedString { … })` stays RawCode (MS4-29).
- **Old hosts.** A host from before this level does not know tag 122/123 or 507: MS4-23 refuses a bundle that names the
  widgets on the core level (the level is the manifest's), and an unchecked host takes MS4-04's path (an unknown widget is
  reported and skipped, so the text is missing). The wire itself is forward-compatible on a host that has it: a host skips
  and reports once an annotation kind it does not know, or one whose range is outside the text
  (`RichTextTest.aNewerGuestsWireDrawsWhatThisHostKnows`).
- **MS4-49b: every other `SpanStyle` and `ParagraphStyle` field (2026-12-13).** Both mirrors carry Compose's whole
  constructor, in Compose's order with Compose's defaults, plus `copy`, `merge` and `plus`; a field left unset costs no bytes
  (the first slice's wire is unchanged: `aSpanThatSetsNoNewFieldIsTheFirstSlicesWire`). New hand mirrors in
  keliver-compose-values, all at Compose's own packages (`dev.keliver.compose.…`): `FontSynthesis`, `Locale`, `LocaleList`,
  `BaselineShift`, `TextGeometricTransform`, `TextIndent`, `TextDirection`, `LineHeightStyle` (`Alignment`, `Trim`, `Mode`),
  `LineBreak`, `Hyphens`, `TextMotion`, `Shadow`, `Brush` (`SolidColor` and the five gradient factories), `TileMode`,
  `DrawStyle` (`Fill`, `Stroke`), `StrokeCap`, `StrokeJoin`, `PlatformSpanStyle`, `PlatformParagraphStyle`. `Offset` is
  Compose's own (ui-geometry; keliver-compose-values now depends on it, as keliver-compose-calls does). The generator needed
  no change: it already skips a name the values module declares, so the error stubs and placeholders for these names (and
  only these) left `keliver-compose-core-compose`'s `Generated.kt`; no lock moved (the codec is hand-written). The call-record
  mirrors under `dev.keliver.calls.*` are a different route (MS4-42) and are not these types.
  **The new keys** (all inside the style object; a reader ignores keys it does not know and a host reports each once):
  - `SpanStyle`: `fontSynthesis` (0 None, 1 All, 2 Weight, 3 Style), `fontFeatureSettings` (string),
    `baselineShift` (the multiplier), `textGeometricTransform` (`{"scaleX","skewX"}`), `localeList` (array of language tags),
    `shadow` (`{"color","x","y","blur"}`), `brush` (`["s",color]`, `["l",colors,stops|null,[x0,y0],[x1,y1],tile]`,
    `["r",colors,stops|null,[cx,cy]|null,radius|null,tile]`, `["w",colors,stops|null,[cx,cy]|null]`; an infinite coordinate
    is null) with `alpha`, `platformStyle` (`{}`), `drawStyle` (`["f"]` or `["s",width,miter,cap,join]`). A span with a
    gradient brush has no `color` key (the brush is its foreground, as in Compose); a `SolidColor` brush is the `color` key.
  - `ParagraphStyle`: `textDirection` (1 Ltr, 2 Rtl, 3 Content, 4 ContentOrLtr, 5 ContentOrRtl), `textIndent`
    (`{"firstLine","restLine"}`, `TextUnit`s), `platformStyle` (`{}`), `lineHeightStyle` (`{"alignment":topRatio,"trim":flags,"mode":n}`),
    `lineBreak` (1 Simple, 2 Heading, 3 Paragraph), `hyphens` (1 None, 2 Auto), `textMotion` (1 Static, 2 Animated).
  - **The hand `TextStyle` is complete too (review round, 2026-12-13).** The same freeze argument applies to it (a field
    added after 0.5.0 is dropped by every 0.5.0 host), so it is now a `SpanStyle` and a `ParagraphStyle` together, as
    Compose's is: every field (`color`/`brush`+`alpha`, `fontSize`, `fontWeight`, `fontStyle`, `fontSynthesis`, `fontFamily`,
    `fontFeatureSettings`, `letterSpacing`, `baselineShift`, `textGeometricTransform`, `localeList`, `background`,
    `textDecoration`, `shadow`, `drawStyle`, `textAlign`, `textDirection`, `lineHeight`, `textIndent`, `platformStyle`,
    `lineHeightStyle`, `lineBreak`, `hyphens`, `textMotion`) in Compose's constructor order with Compose's defaults (the
    positional order of the first slice's nine fields therefore changed: no repository caller used it positionally), `copy`
    (both overloads), `merge` (with a `TextStyle?`, a `SpanStyle` and a `ParagraphStyle`), `plus` (the same three),
    `toSpanStyle()` and `toParagraphStyle()`. Wire: `{"ref":…,"set":{…}}` as before; `set` takes the span and paragraph keys
    above, one top-level key per field (the first slice's nine keep their order; `background` and the rest follow in Compose's
    order), with its own `platformStyle` (`{"spanStyle":{},"paragraphStyle":{}}`, each key present when set: Compose's
    `PlatformTextStyle` pairs them; the guest's `PlatformTextStyle` mirror is new). The host reads `set` as the two parts:
    `base.merge(span).merge(paragraph)`, so a reference keeps following the theme. The portal's ingest still recognizes
    only the first slice's nine arguments of a `TextStyle(…)` (anything else stays RawCode, as before).
  - **The wire's shape is frozen at 0.5.0 (review round, 2026-12-13).** After 0.5.0 a later field of an existing value (a
    `Shadow`'s spread, a `Stroke`'s `pathEffect`, a `Brush`'s new parameter) becomes a new TOP-LEVEL key of the style object,
    NEVER a nested key of an existing value, an extra element of an existing array or a new meaning of an existing code or
    number. A 0.5.0 host therefore needs to look only at the top-level keys to know what a newer guest sent, and it also
    REPORTS, once each through the same channel (`reportMismatchOnce`) and never defaults silently, the shapes that rule
    forbids: an unknown enumeration code (`fontSynthesis`, `textDirection`, `lineBreak`, `hyphens`, `textMotion`, a tile mode,
    a cap, a join, a `LineHeightStyle` trim and mode), an extra key inside an object value (`shadow`, `textGeometricTransform`,
    `textIndent`, `lineHeightStyle`), an extra element in an array value (`brush`, `drawStyle`, a brush's point) and a
    non-empty `platformStyle`. What it can read of such a value is still drawn (the unknown code reads as its default).
    The check is `StyleWireCheck` (keliver-compose-values), shared by the annotated-string host and the text style's.
  - **A value Compose THROWS on never reaches composition (review round).** The rule is "skip only what Compose itself
    throws on; pass through anything native Compose draws" (the host is Compose, so a pass-through is pixel identity).
    `ParsedAnnotatedString.of` validates every style inside its per-annotation try/catch (`StyleWireCheck.invalid`): the span
    or link whose style holds a gradient with fewer than two colours or whose colours and stops differ in number (Compose's
    `validateColorStops`, and Android's `Gradient`) or a radial gradient whose radius is not above zero (Android's
    `RadialGradient` throws; Skia tolerates it) is skipped ALONE and reported, as the unknown kinds are, and the rest of the
    string draws. The guest's `LineHeightStyle.Alignment` (outside [0, 1] and not -1) and `ParagraphStyle` (a negative or NaN
    line height) have Compose's own checks, with Compose's exception type (`check`: `IllegalStateException`; quoted from memory,
    the sources were not opened, and the tests `theGuestsAlignmentRefusesWhatComposeRefuses` and
    `aTextStyleValueComposeRejects…` compare the guest's exception class with native's), so a guest fails where native code
    fails, and a wire carrying one fails the decode (the annotation is skipped; a text style leaves the line height out and
    reports it). NOT skipped, because nothing throws: a negative or NaN shadow blur (Android's `setShadowLayer` drops the
    shadow, Skia draws it unblurred), a negative stroke width or miter (Skia ignores the value); those pass through
    (`whatComposeDoesNotThrowOnPassesThrough`), with lower confidence for a NaN blur (U58). A text style whose character
    part holds a gradient Compose throws on leaves that part out and reports it, rather than throwing.
  - **Gate** (`RichTextFieldsTest`, on the JVM and the iOS simulator): twenty-nine panels draw each field (twenty for the
    spans and paragraphs and `merge`/`plus`, nine through `Text(style = TextStyle(…))`) alone, native against the guest, 0
    pixels differing; the host's reading of each field equals Compose's value (`==`, so a field no pixel shows is checked
    too); the guest's `merge`/`plus` result, read by the host, equals Compose's `merge` of the two read styles (49 span, 16
    paragraph and 16 text style pairs, brush against colour included); the wire is golden with every key set (the `TextUnit`
    values pinned as literals); an unknown key, and each shape the frozen-shape rule forbids, is reported once and the rest
    draws; each value Compose rejects skips its annotation alone. The paragraph fields' non-vacuity is a pixel comparison
    against the same text with no paragraph style (indent, line height, merge); `LineBreak` `Heading` against `Paragraph` lay the
    panel's text out alike on the JVM, so no field is claimed visible that is not. `StyleFieldsTest` (values) round-trips every
    field and checks `StyleWireCheck`.
- **Not built (KNOWN_BUGS U58).** `Bullet`s and `withBulletList`; `AnnotatedString.mapAnnotations`, `toUpperCase`/`toLowerCase`,
  `spanStyles`/`getStringAnnotations` reads; `Text`'s `onTextLayout`; the text-field and semantics uses of `AnnotatedString`.
- **The editor.** A screen using `buildAnnotatedString`, `withLink` or `InlineTextContent` is RawCode in the editor today
  (the ingest knows no recognizer for a builder block or an `AnnotatedString` value); recorded for MS4-29.

## 39. MS4-45c: `*Defaults` constants (`SwitchDefaults.IconSize`)

Until now the guest's mirror of a `*Defaults` object (§5–§7) held only the members a generated parameter's default named. A guest
that wrote Compose's own `modifier = Modifier.size(ButtonDefaults.IconSize)` met "unresolved reference" (nine of Google's material3
samples: `IconSize` ×6, `LargeIconSize`, `ButtonWithIconContentPadding`, `AvatarSize`). Adopters meet `ButtonDefaults.IconSize` first.

**What counts as a constant.** A public property of a mirrored object with no receiver, no setter and no `@Composable` getter
(`DefaultsMirror.mirrorConstants`, after every default has been resolved). "Mirrored object" means one the generator already
mirrors: the sweep adds members to those objects and creates no new object. A `@Composable` getter (`ButtonDefaults.shape`,
a colour from `MaterialTheme`) is not a constant: it is mirrored only when a default names it, as a theme reference the host
resolves where the widget renders, exactly as before.

**How the value is read.** As the mirror already reads a snapshot: the object's getter, by reflection on the jar (the value-class
form `getIconSize-D9Ej5fM` included). A design token (`SwitchDefaults.IconSize = SwitchTokens.IconHandleSize`) needs no token
table: the getter returns the number. A `const val` has no getter, so the sweep reads its static field (a parameter's default
keeps its old answer: reading `PagerDefaults.BeyondViewportPageCount` would have turned an unreachable Pager parameter into a wire
property, and that is not this change's to do). Types written: `Dp`, `PaddingValues`, `Float`, `Int`, `Boolean`, `String`,
`Color` (sRGB) and now `TextUnit` (as `TextUnit(14f, TextUnitType.Sp)`, in Compose's own packing). A constant `Shape` (rare:
`PullToRefreshDefaults.indicatorShape`) is a reference like a composable one, resolved by the host by reading Compose's member by name,
and it keeps Compose's getter kind: `@Composable` only where Compose's getter is (a theme colour), so guest code reads a constant
shape outside composition (a helper, `remember {}`, `drawBehind {}`) as it does in Compose (rv-417 M1).

**Deprecation.** The sweep follows Compose's `@Deprecated` on a property as functions do: a WARNING is carried on the guest's constant
with its message and `ReplaceWith` (today `TextFieldDefaults.FocusedBorderThickness`/`UnfocusedBorderThickness`,
`SearchBarDefaults.Elevation`, `PullToRefreshDefaults.shape`; the generator's run lists them), an ERROR is an error stub with
Compose's message, HIDDEN is not mirrored (the class metadata does not carry the level, so it is read from the source). Read
failures name the exception class (`its value could not be read (LibraryLoadException)`); `SliderDefaults` cannot be loaded here
(a field needs Skiko), so its `TickSize` and `TrackStopIndicatorSize` are the design token their initialiser names, read as a
snapshot. A `const val` a parameter's default names (`PagerDefaults.BeyondViewportPageCount`) stays an error stub that says so:
deferred, because reading it would make `beyondViewportPageCount` a wire property.

**What is excluded, and how it is said.** A constant whose type does not cross (`SpringSpec`, `StrokeCap`, `IntRange`,
`SelectableDates`, `DpSize`, `ModalWideNavigationRailProperties`), or whose value could not be read, becomes the same ERROR stub a
non-crossing member always was (it names the constant and the reason), and the generator prints it, with its reason, under
"`*Defaults` constants not mirrored" in its run. Nothing is silently dropped.

**Wire and locks.** None. A snapshot is a guest value: as a parameter's default it never travels (the host evaluates its own);
a guest that passes it sends a `Dp` or `PaddingValues`, types that already cross. No tag, no `core.lock.json` or
`values.lock.json` line, no `ComposeApi` level. The host gains two `defaultsShape` entries (`PullToRefreshDefaults.shape` and
`.indicatorShape`), generated code only. Those two names cross the wire as strings, **unversioned**: a host that lacks an entry (an
older host, or a name added later) draws `RectangleShape` for an unknown name, silently. That is harmless before the 0.5.0 freeze
(guest and host ship together); after it a new constant shape needs a host that knows the name (rv-417 L5).

**Test.** `DefaultsConstantsTest` pins five constants' values against Compose's, read from the jar in the test (never written
out), the padding values, the composable getter that stays a reference, the excluded type and the `TextUnit` packing.


## 40. MS4-17h: call records as factory arguments, member widgets, scoped modifiers of a based group, `ExposedDropdownMenuBox`

Four generator features, each blocking the one after it, and then the widget they were for. §31's "Not done: `ExposedDropdownMenuBox`"
is done by this section.

**(1) A call record as a `*Defaults` factory's argument.** `planFactories` no longer refuses a call-record parameter (a nullable one
still: a factory's wire has no explicit-null form for it). The guest sends the record its mirror holds, as a widget's parameter does
(§30): `defaultsArg(callRecordWire(positioning))`; the host's branch reads `call.arg<CallRecordWire>(tag)?.replayAs<T>()` and, for a
record it cannot make (a producer a newer guest knows), reports once and does not make the factory, so Compose's default applies where
the provider renders (the converter's existing "unknown factory" path). `TooltipAnchorPosition` and `ExposedDropdownMenuAnchorType` join
`values.json`'s `widgetAliases` (their producers, lock tags 227–229 and 291–296, existed; the values lock is unchanged).
- **Where `TooltipDefaults` lives.** The calls module (the mirrors) depends on keliver-compose-values, so a stub taking
  `TooltipAnchorPosition` cannot be declared in values, where every `*Defaults` mirror was. The new config key `guestDefaultsOwners`
  (core.json, the values owner's) names owners whose mirror object core writes into its GUEST module (keliver-compose-core-compose),
  which sees the mirrors, instead of values: `TooltipDefaults` only. The maintainer's ruling 1 (2026-12-12, after the review) keeps it
  there: the object is in core's guest module, not the overlays group's, because the factories' tags and host replay are core's (the
  values owner's lock) and a based group would have had to write an object whose members another group's lock numbers; core-compose is always
  linked, as values was, so no adopter gains or loses a module. Same-source code is unaffected (`TooltipDefaults` is in the same
  package `dev.keliver.compose.material3` and has Compose's members). No lock entry moved: no `LockBuilder.move`.
- **Deprecation.** Compose WARNING-deprecates the three spacing-only providers; the guest carries it (`deprecatedWarning`, now written
  on every non-error factory stub; only these three changed), the modern overload is not deprecated.
- **Lock.** Core: one new factory entry (`TooltipDefaults.rememberTooltipPositionProvider(positioning, spacing…)`, factory tag 101),
  one level (**27**: #420 took level 26 with widget tags 122/123 and no factories, so this entry took the next level, factory tag 101).
- **Core's host.** `replayAs` is public (`@RedwoodCodegenApi`, with `reportMismatchOnce` `@PublishedApi`), so a based group's generated
  code can replay a record.

**(2) A member widget of a scope class.** `ExposedDropdownMenuBoxScope.ExposedDropdownMenu` is a member of an abstract class. The spec
`pkg.Scope#name(…)` for a composable that returns Unit and is not a member of an `object` is read as a scope member
(`DeclInfo.isScopeMember`): a scope-receiving widget (§31) whose receiver is the scope. The guest declares it as a MEMBER of the scope's
mirror (a call needs no import, as in Compose); the host calls `receiver.ExposedDropdownMenu(…)` on the real scope as a member (no
aliased import).
- **A group with a base may declare a scope of its own (`ownScopes`).** The mirror interface carries members only this group has, so
  the group writes the interface, its instance, and the schema marker; core's error placeholders for the names step aside because core
  skips every name a sibling guest declares (so generation runs core, overlays, core once for a new owner; checkComposeApi checks the
  fixpoint).

**(3) A scoped modifier of a based group.** `Modifier.menuAnchor(type, enabled)` is a scoped modifier of `ExposedDropdownMenuBoxScope`.
A group with a base may now declare scoped modifiers of its `ownScopes`; elements are applied by a handler the group's widget factory
registers (`ScopedModifiers.register`, core-composeui's `Runtime.kt`, `@RedwoodCodegenApi`). **The nearest scope (review fix 2026-12-12):**
the handler resolves the box's scope with `nearestScope(scope, Scope::class)` (the parent slot's scope, else the nearest enclosing
slot's of that type; the type is registered with `ScopeChain`), so `ExposedDropdownMenuBox { Column { TextField(…menuAnchor(t)) } }`
and an icon anchor in `trailingIcon` (`menuAnchor(SecondaryEditable)`) work as in Compose. With no such scope the element is
reported once (`reportMissingModifierScope`: the widget is drawn, without its anchor), never dropped silently. **Position in the chain:** the handler still applies the element
through `applyScoped`, i.e. at the front of the widget's modifier chain, not at its place (as the carousel's masks are, §35). An
attempt to apply it in place from `applyGenerated` compiled and found the scope, but a tap on the anchor then no longer reached
`onExpandedChange` (the cause was not found in the time box), so it was dropped (KNOWN_BUGS U62). A same-source sample with
`Modifier.padding(16.dp).menuAnchor(t)` cannot show the difference: Compose sizes and places the menu from the box, not from the
anchor, so the menu's pixels and bounds are the same either way. What does differ is the anchor's tap area (a tap in the padding ring
opens the menu in Keliver, natively it does nothing), offsets (`offset(…).menuAnchor()`: the hit area stays at the un-offset position)
and the accessibility bounds (role, click action and description sit on the outer, padded bounds). Workaround: write `menuAnchor`
first in the chain, or put the padding on a wrapper. The base's lock does not change for this: no core entry. A scoped modifier's non-null call-record parameter crosses (`type`), replayed with `replayAs`; a record the
host cannot make leaves the modifier off (reported once). The group gets a `-modifiers` module
(`keliver-compose-material3-overlays-modifiers`, wired into the group's widget module and the root protocol host).

**(4) `ExposedDropdownMenuBox` in material3-overlays.** `ExposedDropdownMenuBox(expanded, onExpandedChange, modifier, content)` with the
member `ExposedDropdownMenu` (Compose's parameters), `menuAnchor`, and the call-record type. The overlays lock gets **one level (4)**:
widgets 12 (`ExposedDropdownMenuBox`) and 13 (`ExposedDropdownMenu`), modifier 1 (`menuAnchor`).
- **Tests.** Generator: `CallRecordFactoryArgTest`, `ScopeMemberTest`; `ExposedDropdownTest` (core-composeui, same-source, JVM and iOS
  simulator): the closed, open and picked states draw 0 differing pixels from native Compose; the open menu's item rectangle equals
  native's, has the anchor's width, starts at its left edge and is below it; a tap on the field reaches the guest's `onExpandedChange`,
  a tap on an item its `onClick`. Review fixes: `ExposedDropdownNestedPanel` (a field in a `Column` after `padding(16.dp)`, and an
  icon anchor `menuAnchor(SecondaryEditable)` in `trailingIcon`) matches native in four states (0 differing pixels, the same menu item
  bounds and the same bounds of the field's text; the anchors' own bounds are not compared), and
  `TooltipPositionPanel` (a visible tooltip positioned by `rememberTooltipPositionProvider(Below)`) matches native with the tooltip
  below its anchor.
- **Not done.** `ExposedDropdownMenuDefaults` (`TrailingIcon`, `textFieldColors`, `ItemContentPadding`) and `Modifier.exposedDropdownSize`
  stay error stubs / absent: Compose's own samples use them (and `setTextAndPlaceCursorAtEnd`), so none of the three Google samples
  compiles yet (KNOWN_BUGS U62). The editor reads a member widget as raw code (MS4-29's list).
- **Compose's own samples.** Seven more of Google's material3 samples compile as guest code and match natively (material3: 63 to 70
  compile, 58 to 65 match; `report.md`): the four tooltip samples (`PlainTooltipSample`, `PlainTooltipWithManualInvocationSample`,
  `RichTooltipSample`, `RichTooltipWithManualInvocationSample`) and the three app-bar samples (`SimpleTopAppBar`,
  `SimpleCenterAlignedTopAppBar`, `SimpleBottomAppBar`), which named `TooltipAnchorPosition`. The three exposed-dropdown samples do not
  compile yet: they need `ExposedDropdownMenuDefaults.TrailingIcon` / `textFieldColors` / `ItemContentPadding` and
  `setTextAndPlaceCursorAtEnd`.
- **The editor (MS4-29).** A screen using the box is raw code in the editor (`ExposedDropdownPanel.kt`: its stateful locals and
  `expanded` binding are the grammar's known limits, as the other hand-written stateful screens), and the three TooltipBox corpus samples
  that use the modern position provider stop at `positioning`, a call record the ED0 value table does not read as a factory's argument.
  Both are recorded in `GeneratedCorpusIngestTest`'s expectations; write-back leaves unread code verbatim.

**(5) MS4-17h2: `ExposedDropdownMenuDefaults` and `exposedDropdownSize` (U62).** Config lines, plus two small generator changes.
- **Where.** The object-member widget `TrailingIcon(expanded, modifier)`, the factory `textFieldColors` and the constant `ItemContentPadding`
  are **core's** (`core.json`: a `declarations` line, `extraFactories`, `themeTokenDefaults`, `dropParams`), not material3-overlays':
  the factory's tag belongs to the values owner's lock (a group with a base may not number one), `textFieldColors` makes the
  `TextFieldColors` core's `TextField` takes, and one object `ExposedDropdownMenuDefaults` stays in one module. Core lock **level 29**
  (widget tag 124, factory tag 102; #425 held 27 and MS4-47 slice 2 (#433) 28: this PR's entries moved from 28 to 29 on the merge, tags unchanged). The overlays lock gets **level 5**: modifier 2,
  `exposedDropdownSize(matchAnchorWidth)`, a scoped modifier of `ExposedDropdownMenuBoxScope` like `menuAnchor`.
- **`textFieldColors` has the 38 colour parameters in the guest.** Compose's defaults are non-public token colours
  (`FilledAutocompleteTokens.…value`, several with `.copy(alpha = …)`); the config rewrites each to the theme colour it stands for
  (`themeTokenDefaults`: `MaterialTheme.colorScheme.onSurface`, `.copy(alpha = 0.38f)` for the disabled ones), so the guest's factory
  takes every colour with its theme default, a colour the guest passes crosses the wire (arguments 1–39 of factory tag 102, all but
  `selectionColors`) and the host's replay uses it, and `textFieldColors()` is callable with no arguments. `selectionColors` is the one
  parameter left out (`dropParams`: a `TextSelectionColors` is not on the wire); it can arrive later as a wire append at a new level.
  `ExposedDropdownTest` passes a non-default container and trailing-icon colour (box A) and finds them drawn, natively and as a guest.
- **Generator changes.** (a) `Defaults.callable` treats a parameter the config drops as omittable (a factory with a dropped parameter
  could not be named as an `extraFactory`), and the "needs the theme's tokens" refusal names the parameters that block it (names only,
  from the test `callable` makes; nothing when none does); (b) the
  error stub for `ExposedDropdownMenuDefaults` is skipped because this run writes the object (`Main.kt`: the names of the objects the
  plans write for member widgets are declared). No wire change.
- **`setTextAndPlaceCursorAtEnd`, `setTextAndSelectAll`, `clearText`** are extension functions in the guest, as in Compose (a member of that
  name made Google's `import …setTextAndPlaceCursorAtEnd` unresolved); the members became internal helpers they call (keliver-compose-values'
  API dump). Callers import them, as Compose's do.
- **Corpus.** The generated corpus cannot sample an object member (a bare `TrailingIcon(…)`), so both new core entries are `corpus.exempt` with
  `ExposedDropdownDefaultsPanel` (same-source, `ExposedDropdownTest`) as their sample.
- **Google's samples.** `ExposedDropdownMenuSample` compiles as guest code (material3: one more). `EditableExposedDropdownMenuSample` and
  `MultiAutocompleteExposedDropdownMenuSample` still do not: both import `androidx.compose.ui.text.substring` (`CharSequence.substring(TextRange)`),
  which needs a guest `TextRange`; the second also uses `TextFieldState.edit` and `selection`. **Follow-up slice (maintainer's ruling,
  2026-12-14), ~0.5 day, no wire or lock entry:** a `TextRange` value class in the guest, `TextFieldState.selection` built from
  `selectionStart`/`selectionEnd`, and `CharSequence.substring(TextRange)`; `Editable…` should then compile. `MultiAutocomplete…` also
  needs `TextFieldState.edit { }` (MS4-15's territory), costed separately.
- **The editor: not measured.** Whether ingest reads the new calls is unknown: `ExposedDropdownDefaultsPanel` is stateful, so the
  recognizer stops at its first `var … by remember` / `expanded = …` (`generated-compose-raw-expectations.json`), before any new call, and the
  overlays corpus's two `exposedDropdownSize` samples stop at `onExpandedChange = { }`. A stateless fixture would measure it (MS4-29's).
- **Not done: `menuAnchor` in its place in the chain.** Item 3 of the brief (U62's second paragraph) was not attempted: the time went to the
  items above (the build machine's queue). U62 keeps that paragraph.

## 41. MS4-47: gesture states with callbacks (`draggable`, `scrollable`, `nestedScroll`)

(Slice 1. §40 is another open PR's; this section is placed last in the file.)

- **The rule (§10, K11 and K13).** The gesture stays on the host, in Compose's own modifier. What the guest may do with it is
  decided by one question: does the host need an *answer* from the guest in the same call? A callback that only *observes* (a
  drag's delta, start and stop) is a K11 event, as `onSizeChanged` (MS4-46) and a semantics action (§34): payload words, then the
  handle, on the widget's modifier-event channel. A callback that must *answer* (`rememberScrollableState`'s consumed delta,
  `NestedScrollConnection.onPreScroll`'s consumed `Offset`) is K13, and the guest form is an error that names the alternative.
- **`Modifier.draggable(state, orientation, enabled, interactionSource, startDragImmediately, onDragStarted, onDragStopped,
  reverseDirection)`** (Compose's signature, the overload with a `Boolean` `startDragImmediately`), written by hand
  (`foundation/gestures/Draggable.kt`) like the semantics actions: the lambdas are the guest's, so the wire element carries
  only the gesture's settings. `ExtraDraggable` (modifier tag 513, outside the lock like every extra): `orientation` (Compose's
  ordinal), `enabled`, `startDragImmediately`, `reverseDirection`, `onStarted` and `onStopped` (whether the guest passed a
  callback: the host sends no report for one left at its default) and `onEvent`, the event handle. The host's replay is Compose's
  own `draggable` over a host `rememberDraggableState` (`Gestures.kt`).
- **The event.** One handle for the three reports. The host sends payload words (`-1 - word`, never a handle), then the handle,
  in one burst from the UI thread: word 0 the kind (0 a delta, 1 the drag started, 2 it stopped), then each float as **two 16-bit
  words, exact** (a delta; the start position's x and y; the release velocity), so the guest's callback sees the very sequence of
  floats Compose gave the host, to the bit (a test compares them against native Compose's own run). A delta is 4 sink calls, a
  start 6, a stop 4 (since §57 one event each; a guest that is behind gets waiting deltas added up). `ModifierWordsEventElement` carries it (`feature = null`: every host); like `onFocusChanged`, an element is
  equal to its predecessor only for the same lambda instance, so a recomposed writer recomposes the widget's stub, not the wire.
  **No dedup:** unlike `HostWordsReport` (a size or position, sent once per change), equal consecutive deltas are all sent.
- **`rememberDraggableState { delta -> … }`** is the guest's own object (`DraggableState`: `dispatchRawDelta` only; Compose's `drag
  { }` with its `DragScope` is not in the guest). The latest `onDelta` is the one called. A `DraggableState(onDelta)` made in the
  guest, or a custom implementation, works the same: the modifier's event calls `state.dispatchRawDelta`.
- **How the `suspend` lambdas run in the guest.** Compose launches `onDragStarted(Offset)` and `onDragStopped(Float)` in the
  modifier node's coroutine scope, concurrently with the drag: it never waits for them. The guest does the same in a scope of its
  own: the scope of the composition of the widget that carries the modifier (`rememberCoroutineScope()` in
  `rememberModifierEvents`, taken only while the chain has such a modifier). It has the guest's frame clock, so a settle after
  the drag (`withFrameNanos`, `animateScrollTo`) works as in Compose, and it is cancelled when the widget's LAST such modifier leaves
  the chain (Compose cancels per modifier node: U64 (2)). An exception in a callback fails the composition's effect job, like a
  throwing `LaunchedEffect` (in Compose it crashes the app). Each callback is launched `UNDISPATCHED`: it runs inside the event up
  to its first suspension, so started still runs before the first delta. (Review of #429, High 1: the first version used a global `Dispatchers.Unconfined` scope, which had no frame clock.)
- **`Modifier.scrollable` and `rememberScrollableState` are errors (K13)**, with Compose's signatures (`consumeScrollDelta:
  (Float) -> Float`, so a call fails on the deprecation and its message, not on a lambda's missing type). The message names
  `Modifier.draggable` with `rememberDraggableState` (each delta reaches the callback; nothing is consumed), `verticalScroll` /
  `horizontalScroll` with `rememberScrollState()`, and `LazyColumn` / `LazyRow` with `rememberLazyListState()` and their observed
  fields. `scrollable(rememberScrollState(), …)` is the same error for now: carrying a host-owned scroll state on a modifier is
  the G2 remote-object machinery `focusRequester` uses, and is the costed remainder. `ScrollableState` is a name only (the type
  the error stubs of its extension functions are written on).
- **`NestedScrollConnection`.** `onPreScroll` and `onPostScroll` return the consumed `Offset` synchronously (K13), and an
  observe-only connection that consumed nothing would compile and silently differ from Compose (review L3), so a guest
  **implementation** is an error: the interface carries `@SubclassOptInRequired(KeliverGuestNestedScrollConnection::class)`, an
  ERROR-level `@RequiresOptIn` whose message names the host-side connections (Material's scroll behaviours: `Modifier.nestedScroll(
  scrollBehavior.nestedScrollConnection)`, `TopAppBarDefaults.pinnedScrollBehavior` and the others) and, for observing a scroll, the
  scroll states' observed fields. Only implementing is an error, not the type (review-314b, Low 5): a host-resolved connection still
  passes through guest code. `Modifier.nestedScroll(connection)` sends only a `HostNestedScrollConnection` (a guest class, `@
  KeliverGeneratedApi`, that names a connection by a key): `ExtraNestedScroll` (modifier tag 514, `connection: String`); the host
  resolves the key in a registry (`HostNestedScrollRegistry`, `LocalHostNestedScrolls`) that the renderer which made the connection
  fills, and applies Compose's own `Modifier.nestedScroll`. A key the host does not know is reported once (`GeneratedMismatches`)
  and the modifier left out.
- **Opting in is no escape.** A guest object passed to `nestedScroll` after `@OptIn` leaves a `ModifierGuestConnectionElement` in
  the chain, which `rememberModifierEvents` (the stub's composition) fails: **a debug host throws** (one that declares
  `keliver.animationAudit@1`, which is how a guest tells a debug host today) **and a release host reports it once** (the guest's
  console, which the host's schema-mismatch listener, MS4-04, reads) and leaves the modifier out. The element is never sent.
- **What the slice leaves out, with its cost, is the plan row's.** `TopAppBarScrollBehavior` is still a placeholder type in the guest,
  so nothing yet *produces* a `HostNestedScrollConnection`: the collapse gate (a `TopAppBar` whose `scrollBehavior` is wired with
  `Modifier.nestedScroll(scrollBehavior.nestedScrollConnection)` collapses on a scroll) needs the guest's
  `TopAppBarDefaults.*ScrollBehavior(state)` objects, the app bars taking them, and the renderer registering the behaviour it
  makes (`TopAppBarScrollBehaviors.kt` has the host behaviours already). `anchoredDraggable`, `transformable` and `scrollable` with
  a host-owned state are the same machinery as the focus requester's remote element. Visuals that follow the drag every frame
  (`offset { state.requireOffset() }`) bind through MS4-51b.
- **Wire and locks.** Two hand-written modifier tags (513 `ExtraDraggable`, 514 `ExtraNestedScroll`), outside the lock as every
  extra; no `core.lock.json`, `values.lock.json` or `root.lock.json` line, no generated level. A host from before them skips the
  modifiers as unknown ones (a draggable that does not drag; reported by MS4-04's channel).
- **The editor.** A screen with `Modifier.draggable` or `Modifier.nestedScroll` is RawCode in the editor, like `Modifier.semantics`
  (§34): the ingest grammar reads generated modifiers only (MS4-29 owns it).

### 41.1 Slice 2: scroll behaviours on an observable registry, and `transformable`

- **The connection registry is snapshot state, one per root** (review of #429, Low 4; review of #433, H1). `HostNestedScrollRegistry`
  keeps its connections in a `mutableStateMapOf`, so `resolve` is a read. One registry per ROOT lives in the root's `RootObjects`
  (keliver-widget-composeui: a small per-root bag, `LocalRootObjects`, `ProvideRootObjects`), which the outermost render of a root
  provides: `ComposeWidgetChildren.Render` (what `TreehouseContent` and `CachedFrameContent` render in production) and core's
  `ScopedChildren.Render` (a core-only root). So the Scaffold's own modifier, its `topBar` and `content` slots and top-level lazy items
  see the SAME registry, and two roots never share one. (First version: `ScopedChildren.Render` only, which production never calls
  for the root: every slot made its own registry and the canonical Scaffold never collapsed; `ScrollBehaviorTest`'s production-root test
  is the gate.) A registry keeps a stack per key: two bars that share one behaviour register the same id, the newest wins, and the other
  remains when it leaves. In the canonical `Scaffold(Modifier.nestedScroll(
  sb.nestedScrollConnection), topBar = { TopAppBar(scrollBehavior = sb) })` the parent's modifier composes before the bar in the
  `topBar` slot has registered: it resolves nothing, leaves the modifier out for now, and recomposes with the connection when the
  registration lands. A key still missing after a frame is reported (`LaunchedEffect` + `withFrameNanos`), never one that was only late.
- **`TopAppBarScrollBehavior` is a hand-written remote object** (class tag 1004, `HandWrittenRemoteTypes`), like `TextFieldState`
  (§26): the guest's `TopAppBarScrollBehavior` (keliver-compose-core-compose) has `state` (the ordinary `TopAppBarState` proxy: G2,
  observed fields, not synchronous answers), `isPinned` and `nestedScrollConnection` (a `HostNestedScrollConnection` named by the
  behaviour's remote id). Its wire carries its kind and its state's own `RemoteObjectWire` (`init["kind"]`, `init["state"]`); the state's
  reports travel inside the behaviour's report (field `TopAppBarScrollBehaviorMembers.NestedStateReport`, a `RemoteReport` as JSON).
  The host (`handWrittenRemoteHost`) makes the real state with the generated creator, Compose's own behaviour over it
  (`rememberTopAppBarScrollBehavior`), and registers its connection under the behaviour's id in the root's registry.
- **The app bars take it.** The generator's remote-object binding now accepts a NULLABLE parameter (`scrollBehavior: TopAppBarScrollBehavior?
  = null` of `TopAppBar`, `CenterAlignedTopAppBar`, `MediumTopAppBar`, `LargeTopAppBar`): the wire and the report event are nullable, a null
  binds nothing, the editor canvas draws the widget without it. Lock: `scrollBehavior` had its tag already (the old stub dropped it);
  `scrollBehavior.report` is appended to the four bars at core level 28. `TopAppBarScrollBehavior` leaves `typeMessages`. A nullable
  remote object is cast with `as?` on the host: a wire it cannot make a state of (undecodable, another class's) leaves the parameter null.
- **`TopAppBarDefaults.pinnedScrollBehavior / enterAlwaysScrollBehavior / exitUntilCollapsedScrollBehavior(state = rememberTopAppBarState())`**
  must be members (an extension would need its own import, §32). The new config key `objectSupertypes` (`<Owner>:<supertype>`) makes the
  group that has the hand-written class write the whole `*Defaults` object in its guest (as §32's owners of object-member widgets) with a
  hand-written supertype (`TopAppBarScrollBehaviors`, whose members have bodies); keliver-compose-values no longer declares
  `TopAppBarDefaults`. Compose's other parameters (`canScroll`, the snap and fling specs) run per scroll on the host (K13): ERROR overloads
  say so.
- **`Modifier.transformable(state, lockRotationOnZoomPan, enabled)` with `rememberTransformableState { zoom, pan, rotation -> }`**: as
  `draggable` (§41): Compose's own modifier on the host, `ExtraTransformable` (modifier tag 515: `lockRotationOnZoomPan`, `enabled`, `onEvent`),
  events of payload words (kind 0: four exact floats; kind 1: `isTransformInProgress` changed). The guest's `TransformableState` has only
  `isTransformInProgress`; `transform { }` is not in the guest (the `canPan` overload was a K13 error until §49).
- **Not built (costed in MS4_PLAN's MS4-47 row; built in §41.2):** `anchoredDraggable` with `AnchoredDraggableState` / `DraggableAnchors {}` (a generic
  remote object whose `T` crosses as an index into the anchors; anchors as values), `scrollable(ScrollState, …)` over the host's state
  (the verticalScroll handle path), and the drag-following visuals after MS4-51b.

### 41.2 Slice 3: `anchoredDraggable` and `scrollable(ScrollState)`

- **`AnchoredDraggableState<T>` is a remote object carried on the modifier**, as the focus requester is (MS4-44): `Modifier.anchoredDraggable(state,
  orientation, enabled, …)` sends `ExtraAnchoredDraggable` (modifier tag 516: the state's `RemoteObjectWire`, `orientation`, `enabled`,
  `reverseDirection` -1/0/1, `onEvent`), outside the lock. The guest's state is a MIRROR of a real `AnchoredDraggableState<Int>` the host makes
  from the wire. **`T` never crosses:** the guest gives each distinct value a small integer the first time it sees it (an index in its own
  list, kept for the life of the state), the anchors travel in the wire's `init` as `[[id, position], …]`, and the host's state is over those
  ids, so reports are never ambiguous when the anchors change. `DraggableAnchors { A at 0f }` is built in the guest (Compose's own
  `closestAnchor` rules).
- **Host to guest: event words, not a `RemoteReport`.** The modifier channel carries only integers, so the state's fields do not travel as
  tagged JSON fields. `ModifierRemoteElement` gained `onReport` and `settings`: with `onReport` the first word of an event is a kind, 0 the
  command acknowledgements (as the focus objects' words, after the kind), 1 a snapshot: current, settled and target value ids, the
  offset and the last velocity as exact floats (two 16-bit words each), whether an animation runs, and last (the tenth word) the number of the
  anchors the host has applied (the `gen` the wire's `init` carries, echoed back). The host sends a snapshot from a
  `snapshotFlow` when any of them changes (once a frame), never before the anchors are set (the guest keeps its own offset until then).
  A remote element with no feature (`feature = null`) is still bound in `rememberModifierEvents` (its commands need `bind()`).
- **Commands:** `animateTo(target, animationSpec)` and `snapTo(target)` (extension functions, as Compose's) are remote commands
  (`AnchoredDraggableMembers`, hand-written type 1005) awaited until the host's call returns; Compose cancels `animateTo` when a drag begins
  and the guest's caller is cancelled as well. After a command returns the guest's mirror is at the target.
- **`updateAnchors`** snaps the guest's copy at once (Compose's `trySnapTo`) and is sent in the wire; the host applies it in a side effect
  (Compose's own `updateAnchors`). Two overloads replace Compose's default argument so the host, not a one-frame-old guest offset, chooses the
  default target. `AnchoredDraggableState.Saver()` saves the current value.
- **What is not in the guest (errors with a message):** `AnchoredDraggableDefaults.flingBehavior` (a `positionalThreshold` lambda the host asks
  at the end of each drag: K13), `anchoredDrag { }`, `settle`, `dispatchRawDelta`, the deprecated `startDragImmediately` overloads.
  `flingBehavior` and `overscrollEffect` can only be null; the host's default fling applies (`interactionSource` is reported since §46b).
- **Drag-following visuals: built in §41.4 (this paragraph is the plan it followed).** `offset`/`requireOffset()` read the guest's copy (guest snapshot state, not a
  `RemoteObject.read` member), so after MS4-51b slice 2a (#451) a per-frame lambda that reads them
  (`Modifier.offset { IntOffset(state.requireOffset()…) }`) is an ordinary guest-state read: no refusal, but it re-probes when the guest's copy
  changes, one guest frame late. Following the drag every frame needs the state's offset listed as a `perFrameFields` member (#451's
  mechanism) and a per-root registry of hosted states (the host's `AnchoredDraggableState` registered under the wire's id in `RootObjects`,
  as the connection registry is); about one agent-day. The follow-up: declare `AnchoredDraggableState`'s offset/progress as per-frame fields
  (the group config's `perFrameFields`, MS4-51b) so a drag-following lambda is host-evaluated each frame instead of one guest frame late.
  Not in this slice.
- **`Modifier.scrollable(ScrollState, orientation, …)`** (`ExtraScrollable`, tag 517) is Compose's own `scrollable` on the host over the real
  state the `ScrollStateWire` makes, the wire `verticalScroll` carries. The same guest `ScrollState` on two widgets is one host state
  since §45.9 (`sharedScrollState`; U64 (16)). Other states still give §41's K13 error.
- **Wire and locks:** modifier tags 516 and 517 and hand-written remote class 1005, all outside the lock; no `core.lock.json` line. A host
  from before them skips the modifiers as unknown ones (reported by MS4-04's channel). **The editor:** a screen with either is RawCode.
- **Fixes of the review of slice 3.** The wire's `initial` is the state's CURRENT value (read without observation), so a host state made
  again (the modifier left composition and returned) starts where the hoisted state is, and an explicit target is cleared only by a report
  that echoes the anchors' generation (`gen` in the wire's `init`) or a later one, so a report sent before the host composed the new anchors
  does not clear a target it has not seen; `progress(from, to)` and `lastVelocity` read the guest's copy like `offset` (since #451 a per-frame lambda that reads them is an
  ordinary guest-state read, one frame late: see "Drag-following visuals" above); the same-source `scrollable` sample uses `reverseDirection = true` (an upward drag is then a positive delta for the box's own
  state, which takes it; the test asserts that the column behind does not scroll). The per-frame reporting of the offset even when the guest
  never reads it is U64 (17), a decision.

### 41.3 Event handle generations (U64 (6))

A modifier event names its element by a handle, and a handle was the element's position in the widget's chain of event elements.
The host sends an event on its own thread, and the guest may have replaced the chain since (a `draggable` dropped while its deltas are
on their way), so an event could reach whichever element had that index by the time it arrived: `onSizeChanged` would read a drag's
words as a size. The fix is a generation in the handle, checked by the sink.

- **Where it lives.** In the guest, per widget stub: `rememberModifierEvents` keeps a `ChainGenerations` (a `remember`ed object, taken
  by every stub that takes a modifier; its tables are allocated on the first event element) with a *kind* and a *generation* per slot.
  The kind of a slot is what the element is: the wire element's class (for a plain event, a pair and a recorded block, which the
  split builds once with the slot's current handle and rebuilds only when the handle changes), the modifier's name for a words event
  (`Modifier.draggable`, `Modifier.onSizeChanged`), the remote object itself (by identity) for a remote element. When the element at an index changes kind, or the
  slot is vacated (the chain got shorter, or has no event element left) and later used again, the slot gets a new generation from a
  per-widget counter. The same kind keeps its generation, so a recomposed callback does not change the wire (equal wire element,
  nothing resent). A slot never used has generation 0: an unchanging chain has the handles 0, 1, 2… as before.
- **How it is echoed.** The handle is `generation shl 16 or index` (non-negative: 15 bits of generation, 16 of index; a chain with
  more than 65535 event elements is refused with an error). The host never looks inside a handle: it stores the Int in the wire
  element (`onEvent`, `onSizeChanged`, …) and sends it back after the payload words (it only checks `handle >= 0`, as before), so the
  generation the host echoes is the one of the element it knew when it sent the event. The sink (`SplitModifier.events`) decodes the
  handle, compares the generation with the one of that slot in ITS table, and on a mismatch (or an index past the table) clears
  the payload words received for it and drops the event; `StaleModifierEvents.dropped` counts them (internal, for tests and a
  debugger; a drop is normal under load, not an error, so nothing is logged).
- **Wire versioning: compatible, no refusal.** The wire's shape does not change: the handle was already an `Int` the guest assigns
  and the host echoes. Old host + new guest: the host echoes a larger Int, which it never interpreted. New host + old guest: the
  guest's handles are positions, which the host echoes as before (and no stale check happens: the old behaviour). Cost on the wire:
  event arguments are JSON (`protocol.kt:48`), so a handle is a decimal number of up to 10 digits instead of 1 (the largest is
  `0x7FFFFFFF`), sent once with the element and echoed on each event; of a burst of sink calls (a delta's four) only the call that
  carries the handle grows, the payload words do not. No protocol version, no host feature, nothing for the owner's Q5
  "refuse, not limit" rule to refuse: an old peer is not limited, it simply keeps the old (racy) behaviour.
- **Cost per event.** One mask, one shift, one list read and one compare in the sink. Per split: a `ChainGenerations.claim` per event
  element (a list read and an equality test of the kind); a plain event element's wire element is built once more only when its
  generation changed.
- **Not covered.** `splitModifierEvents` (outside a composition) keeps nothing between calls: every slot is generation 0, as before.
  The prototype `keliver-compose-gatea-compose` has its own copy of the split without any of this (it is not a product module). An
  event for an element that is *replaced by the same kind at the same index* (a new `draggable` for the old one) is delivered to the
  new one. For a changed callback that is right: it is the same modifier, and Compose keeps a node across a change of its
  parameters. For a `draggable` given a DIFFERENT state it is not what Compose does: `DraggableNode.update` resets the pointer
  input, so Compose CANCELS the gesture in progress, while Keliver delivers the rest of the gesture to the new state (the
  host's gesture is not told). A remaining gap, recorded in KNOWN_BUGS U64 (6). A new remote object at an index IS a new
  element (its identity is in the kind), so a late acknowledgement or report of the old object is dropped.

### 41.4 MS4-47 remainder: the drag-following offset, fling thresholds, `animateToWithDecay`

(§41.3 is the event handle generations; this is the section the plan reserved for the remainder.)

- **How `Modifier.offset { IntOffset(state.requireOffset().roundToInt(), 0) }` over an `AnchoredDraggableState` binds.** The state is a
  hand-written remote object (class tag 1005, §41.2), so the group config's `perFrameFields` (generated classes, a `types` line in the
  lock) does not apply; the guest records the same metadata itself, at creation (`RemoteObject.perFrame`). **One field:**
  `AnchoredDraggableMembers.Offset` (member 4, domain ±2^24 px, usual ±1000 px). `offset`, `requireOffset()` and `progress(from, to)`
  all read it: inside a per-frame probe they go through `RemoteObject.probedFloat(4)` (public; null with no probe running, so the
  guest's own copy is read and nothing is observed or reported: no U57 "read outside a lambda" message), which is `read`'s probe
  path, and its newest known value at discovery is what the guest last stored with `preset` (the offset from a host report or a local
  snap). The form is the slice 2a form, version 2, `{"v":2,"in":{"remote":{"obj":"r1","cls":1005,"m":4}},…}`.
  `progress(from, to)` in a probe is the CLAMPED LINE `fraction.coerceIn(0f, 1f)`: Compose's own snap of a fraction within 1e-6 of 0 or 1
  is a branch the fit refuses (a first attempt was refused as "jumps from 0.0 to 1.0E-6"), so the form leaves it out, a difference under
  1e-6 of the bar. (The deprecated `progress` PROPERTY still branches, so a lambda that reads it is refused with the jump message.)
  The first probe runs before the anchors exist (`progress` is the constant 1 there, as in Compose); setting the anchors changes
  guest state the lambda read, so the remembered probe runs again and the stub sends the line (one extra property in the first batch).
- **The registry for a state carried on a modifier.** No second registry: `applyExtraAnchoredDraggable` already composes `RemoteHost`
  for the wire, and `RemoteHost` registers a state under its wire's id in the ROOT's `HostRemoteObjects` (§37.1) when its dispatcher says
  `hasPerFrameMembers`. `AnchoredDraggableRemote` now does, and its `readFloat(state, 4)` is `state.offset` (NaN before the anchors:
  the form draws `fb`, as the swipe's `requireOffset()` does). So a bar in a sibling slot, or the same widget's own `offset {}`, reads the
  very state the gesture drives, in the phase that uses it (placement or draw): a drag or a settle re-places without a recomposition,
  and nothing crosses to the guest for the visual. Per root, observable, removed when the modifier leaves.
- **One lock level.** The extras lock (`core-extras.lock.json`) moves to level 3 (a bundle names `extras@3`; a host below refuses it):
  `ExtraAnchoredDraggable` gained `fling: String` (since 3), below. `core.lock.json`, `values.lock.json` and `root.lock.json` do not move
  (the class and its member are hand-written, outside the lock, as 1005 is). Append-only: `fling` is a new member.
  A host without the registration entry would draw every drag-following form at its value at rest, so this gate is what keeps a
  bundle with the forms off such a host.
- **Fling thresholds, answered in advance.** In Compose 1.12.2 the settle after a drag asks `positionalThreshold(distance)` and a fixed
  `125.dp` velocity threshold; the first is a K13 lambda. `AnchoredDraggableDefaults.flingBehavior(state, positionalThreshold, animationSpec)`
  is now real: the host asks only `abs(left - right)` for the two anchors around the offset, which are neighbouring distinct positions (or 0
  when the offset is on an anchor), so the guest EVALUATES its lambda at each such distance when the wire is built and sends the table
  (`ExtraAnchoredDraggable.fling`: `{"pt":[[distance,threshold],…],"spec":<snap spec>}`; "" for the default fling). The host's thresholds
  are a lookup of the NEAREST table distance within a relative tolerance of 1e-4 (at least 1e-4 px; a distance the table lacks gets
  Compose's default, half of it), not of its float bits: Kotlin/JS does not round `Float` arithmetic to 32 bits, so the guest's distance
  between two computed anchors can differ from the host's by ulps (#497). A three-anchor gate (a drag past the middle anchor, non-integer
  anchors) proves the questions are the neighbouring distances and 0. `fling` has a default (`""`) so an extras@2 bundle, which omits it,
  still decodes on a level-3 host (U67), and its JSON shape is locked (U68). Under Compose's own
  `AnchoredDraggableDefaults.flingBehavior`. **The lambda must be a pure function of its distance**; it runs again whenever the anchors or
  what it reads change, never at the drag. The return type is the guest's own `AnchoredFlingBehavior<T>` (Compose's `TargetedFlingBehavior`
  has no guest value: its constructor is private), taken by two new `anchoredDraggable` overloads whose `flingBehavior` parameter is
  required, so a call that leaves it out, or passes null, keeps the old overloads. A behaviour made for another state is refused. The
  velocity threshold is not Compose's parameter here (it is the density's 125 dp), so nothing else crosses; the old six-argument
  constructor with its `velocityThreshold` stays the K12/K13 error stub.
- **`animateToWithDecay(target, velocity, snapAnimationSpec)`** is a remote command (member 3, answered with the consumed velocity; the
  mirror is then at the target) over Compose's own, with its default `exponentialDecay()`. A `DecayAnimationSpec` has no guest value, so
  the four-argument overload is an ERROR stub with a message (`decayAnimationSpec: Any?`).
- **Gates** (`AnchoredPerFrameTest`, native and guest each in its own session, frame by frame on the test clock; samples
  `AnchoredFollowPanel` and `AnchoredFlingPanel`, same source): the follow panel (a box on `requireOffset()`, a bar on
  `progress(Closed, Open)`, a marker on half the offset) while a finger drags 12 px a frame for 10 frames and lets go, then 30 settle frames:
  **41 frames, 0 differing pixels, 0 change batches from the drag's start**. The fling panel (positional threshold a quarter of the distance,
  a release at about 60 px/s with the box at about 60 px, past the quarter and short of the default half): the box settles Open natively
  and in the guest, 31 frames, 0 differing. `animateToWithDecay(Open, 2000f)`: 31 frames; the guest's command starts on the host a guest
  frame or two later than the native call (8 frames differ in that lag, as `animateTo`'s do), the settled frames are identical.
  `AnchoredPerFrameFormTest` (core-compose) pins the forms (member 4 of class 1005, a pass-through, the 1/160 line) and the threshold table.
- **JVM against the iOS simulator** (`:keliver-compose-core-composeui:iosSimulatorArm64Test --tests '*Anchored*'`, the guest in Kotlin/Native):
  slice 3's `AnchoredDraggableTest` (7 tests) and these three pass on both, with the same numbers: follow 41 frames, 0 differing, 5 v2
  forms of the offset, 0 batches; fling 31 frames, 0 differing; decay 31 frames with the same 8-frame start lag and the last 20 identical.
  No platform difference showed (unlike the swipe marker's intercept, §37.1): the offset marker's form is the same rounded line on both.
- **Read-gated reports (U64 (17)).** The host sent the guest its snapshot (ten words and the handle) on every frame of a drag, settle and
  `animateTo`, though no guest state read it in the follow panel. Now the offset and the velocity are in the snapshot only once the guest has
  read them, as `RemoteObject`'s fields are. **Mechanism: the object's read-signal channel, not a state write.** The obstacle was that the
  first read happens inside a composition, where a state write is not allowed. `RemoteObject.read` already solves that for its fields: it
  adds the member to a plain set and `trySend`s on a conflated channel (no Compose state), and the binding's effect, a frame later, moves the
  set into the wire's `observed`. The offset is not a `RemoteObject` field (it is guest state set by the modifier's events), so the guest's
  `offset`, `requireOffset()`, `progress(from, to)` and `lastVelocity` call the new `RemoteObject.observe(member)` (the same two lines
  without the field's value, the per-frame-field warning or the probe), outside a per-frame probe only (inside one the host evaluates the
  form and nothing is observed). Considered and rejected: a one-shot command from a `SideEffect` (needs the state to know its effect scope
  and a second round trip for what the wire already carries), and a `mutableStateOf` flag set in the getter (a state write in a composition).
  The wire's `observed` list is an existing field: **no lock level** (the extras lock stays at 3; `observed` members 4 and 5, the marker 6, are
  hand-written, outside the lock, as the class).
  **Host:** the snapshot's offset and velocity words are the real values only when `observed` has the member, else 0, and word 10 (new, the
  last) is a bit set saying which are real (bit 0 offset, bit 1 velocity); the `snapshotFlow` reads `observed` (a `rememberUpdatedState`), so
  the first read makes the snapshot differ and the host sends it AT ONCE with the current offset. A snapshot still goes out when a value id,
  `isAnimationRunning` or the applied anchors change, never for the offset alone. **Compatibility:** a guest from before this does not put the
  marker `AnchoredDraggableMembers.ReadGatedReports` (6) in its `observed` (the new guest observes it from creation), and the host then
  reports both on every change as before; a host from before this sends ten words, and the guest reads a missing word 10 as both real.
  **Guest:** a report without the offset (and with `isAnimationRunning` false, which a finger drag also is) moves the offset copy to the
  current value's anchor (not "fresh"); during an animation it leaves the copy alone. So a FIRST read mid-drag presents the anchor until the
  host's first report, one round trip later (measured: 2 frames; read at drag frame 5, guest 0.0 on frames 5-6 vs native 54, 66, equal from
  frame 7; test case 4). A correct value sooner is impossible guest-side, so this is documented, not fixed; `updateAnchors`' default target uses the copy only when it is fresh, else the old anchors' position of the current value.
  **Gates** (`AnchoredReadGateTest`, same-source `AnchoredReadGate`, events counted per frame at the host's event sink; a report is 12
  events: eleven words and the handle; 10 drag frames, 8 held, release, 30 settle): (1) never read: **2 reports in 48 frames, 1 in the drag**
  (the target flips past the half way; the settle's end), against 28 reads-from-the-start reports (the old behaviour: 9 of the 10 drag
  frames and 19 of the settle's); the final `Open` is native's. (2) read from the start: a report on 9 of the 10 drag frames, and with the
  finger held the guest's reading equals native's. (3) read at the first held frame (after the drag started): the first report comes two
  frames after the read, and one frame later the guest's reading equals native's. Same-source frames unchanged: follow 41/0 with 0 batches,
  fling 31/0, fling-three 31/0, decay 31 (8 in the start lag, the last 20 identical).
- **Still true.** A guest that reads `offset` outside a per-frame lambda still reads the guest's copy, a frame late, and the first read after
  a long unread stretch sees the at-rest anchor until the host's first report (two frames).

## 42. MS4-48: shared elements (design note and estimate)

(A design note only: nothing here is built. It turns MS4-48's provisional 6 days (4–8) into a costed slice plan. §42 was the
next free number on `main` at `a2436bd46`; if another section 42 merges first, the second merger renumbers this one.)

**The finding that changes the estimate.** The row assumed shared elements would ride "NF1's retained container and NF5's
reveal". **Neither animates.** `ComposeUiExtraRetained` composes every retained entry but measures and places only the shown one
(`keliver-compose-core-composeui/…/Retained.kt:193-211`), so a push or pop is an instant swap in the next frame; a popped entry's
widgets leave with the guest's pop batch, and the host keeps no copy. NF5's (B) design specifies every switch "in that frame"
(SHOW_BEFORE_COMPUTE.md, B4: the reveal shows the shell in the frame of the tap, a cancel draws the entry shown at the tap, I4b
bounds a shell-to-data move to 1 dp), and NF5's B1 spike (#386, draft) keeps placing only the shown entry. A shared element needs
both ends laid out and drawn for the length of a transition, so **across `keliver-nav` destinations MS4-48 needs a host screen
transition first**. That transition is not new scope: the plan of record gives it to NF1 ("The pressed state and screen
transitions run on the host", `PLAN_2026-11.md:299-300`) and `THREE_WAY_BENCHMARK.md:1057` records it as "not built yet". It
is **NF1's unbuilt remainder**, which MS4-48 needs but should not own, so it is its own Track A row (MS4-48n, S3a and S3b below)
and MS4-48 depends on it. Inside one screen (`AnimatedContent`, two `AnimatedVisibility`s) the host already has
both ends (§36's kept content; a guest `AnimatedVisibility` always composes its content and the host's decides), and the work is
scope identity and the modifiers.

### 42.1 What Compose needs at run time, and where each part lives

Compose's API (androidx.compose.animation 1.12.2; Google's samples use it without `@OptIn(ExperimentalSharedTransitionApi::class)`,
so at least the members they call are stable; the full member list is checked against the 1.12.2 sources jar in slice S1, which
this note could not open):
- `SharedTransitionLayout(modifier) { … }`: a `Box` whose content runs in a `SharedTransitionScope`, which **is a `LookaheadScope`**
  (sample `SharedTransitionSamples.kt:622-627`). The lookahead pass computes every element's target size and position.
- Inside the scope (member extensions, so they need the scope as a receiver): `Modifier.sharedElement(state, animatedVisibilityScope,
  boundsTransform, placeholderSize, renderInOverlayDuringTransition, zIndexInOverlay, clipInOverlayDuringTransition)`,
  `Modifier.sharedBounds(…, enter, exit, resizeMode, …)`, `Modifier.sharedElementWithCallerManagedVisibility(state, visible, …)`,
  `Modifier.skipToLookaheadSize()`, `Modifier.skipToLookaheadPosition()`, `Modifier.renderInSharedTransitionScopeOverlay(zIndexInOverlay,
  renderInOverlay, clipInOverlayDuringTransition)`, `scaleInSharedContentToBounds`/`scaleOutSharedContentToBounds`, `OverlayClip(shape)`,
  `isTransitionActive`, `@Composable rememberSharedContentState(key[, config])`, `ResizeMode.scaleToBounds(contentScale, alignment)` and
  `ResizeMode.RemeasureToBounds`.
- `SharedContentState`: `key`, `config`, `isMatchFound` (state), `clipPathInOverlay`, `prepareTransitionWithInitialVelocity(velocity)`
  (sample `:986`). `SharedContentConfig`: an interface with an overridable `SharedContentState.isEnabled` getter (samples `:604-647`,
  `:770-778`) and `alternativeTargetBoundsInTransitionScopeAfterRemoval(Rect, Size): Rect?` (`:679-721`).
- **Matching:** the scope keeps a map from key to the registered elements. A transition runs when, in the SAME `SharedTransitionLayout`
  at the same time, one element with the key is entering and another is leaving, each under the `AnimatedVisibilityScope` passed to
  it (its `transition: Transition<EnterExitState>` says which side it is). So both ends must be composed, laid out and placed together:
  under `AnimatedContent`, two sibling `AnimatedVisibility`s, or a caller-managed `visible` Boolean.
- **Per frame:** a bounds animation (a child of the visibility transition) from the leaving element's bounds to the entering one's
  lookahead bounds, with `boundsTransform(initial, target)`'s spec (called when the animation starts or retargets, not every frame); the
  matched element drawn in the scope's **overlay** (above everything, out of its parents' clips) while the transition runs, clipped by
  `OverlayClip`; `sharedBounds` cross-fades both ends with its own `enter`/`exit`; `placeholderSize` decides the space the element keeps in
  its parent. Reads that happen during layout or draw: `isEnabled`, `renderInOverlay`, `OverlayClip.getClipPath`.

**The split.** Everything per frame is the host's, as for every animation here (§10, §22, §36): the host calls Compose's real
`SharedTransitionLayout` and modifiers, so lookahead, matching, the bounds animation, the overlay and the clip are Compose's own code,
and nothing crosses the bridge while a transition runs. The guest says only **structure and configuration**: where the layout is, which
node carries which modifier with which key, which visibility scope it names, and the configuration values (specs, sizes, z-index,
shapes, resize modes). What the guest may not do is anything Compose calls back synchronously during layout or draw (K13; NF1's and
NF5's rule that the host never waits for the guest in a frame): a guest `SharedContentConfig`, `OverlayClip` or `PlaceholderSize`
implementation, a `renderInOverlay` lambda that reads host state, a `BoundsTransform` whose spec depends on the bounds. Host-owned
state the guest may read follows G2's remote objects (observed fields reported at most once a frame): `isTransitionActive` and
`isMatchFound` are such fields if they are built at all (42.3).

**NF5's frame rules.** A shared-element transition is presentation, like `AnimatedContent`'s: nothing in it is replayable data. The new
extras are `@NotData`/not cached by A1's rules except their children (a cached first frame shows the screen at rest, which is the
layout with no transition: identical to Compose at rest). MS4-36 classifies the new tags when they land (strict mode fails otherwise).

### 42.2 The wire

**Within a screen** (no `keliver-nav`):
- **`ExtraSharedTransitionLayout`** (a new extra widget, outside the lock like every extra; the next free extra tag when it is built):
  `modifier`, children. The host renders Compose's `SharedTransitionLayout(modifier) { … }` and pushes the real `SharedTransitionScope`
  onto the render scope chain (`ScopeChain.need(SharedTransitionScope::class)`, `Runtime.kt:105`), so any descendant finds it with
  `nearestScope` (`Runtime.kt:163`), as §31's scope-receiving widgets do. The guest's `SharedTransitionLayout` is hand-written (the
  generator's stub, `keliver-compose-core-compose/…/animation/Generated.kt:169-171`, goes to `handWrittenFunctions` as in §36) and calls
  its `content` on a per-call scope object (below).
- **`ExtraSharedElement`** (a new extra modifier): `kind` (element, bounds, caller-managed), `key` (`wireKey(key)`, typed as §36's content
  keys and a lazy item's; **object keys** below), `layout` and `visibility` (relative scope references,
  below), `visible` (caller-managed only), and the configuration: `boundsTransform` (absent = Compose's default; else a `Rect` spec as
  §36's JSON spec parts; `Rect` is Compose's own type in the guest since MS4-13, #367), `placeholderSize` (`ContentSize` or `AnimatedSize`),
  `renderInOverlayDuringTransition`, `zIndexInOverlay`, `clip` (absent = `ParentClip`, else a `Shape` for `OverlayClip(shape)`), and for
  `sharedBounds` `enter`/`exit` (the parts `AnimatedVisibility` sends) and `resizeMode` (`scaleToBounds(contentScale, alignment)` or
  `RemeasureToBounds`).
- **`skipToLookaheadSize`, `skipToLookaheadPosition` and `renderInSharedTransitionScopeOverlay`** as extra modifiers too, carrying the
  same `layout` reference; `scaleInSharedContentToBounds`/`scaleOutSharedContentToBounds` as two new parts in §36's enter/exit format
  ("a part added needs no new feature, only a host that reports an unknown part").
- **Object keys (review M5).** Google's `SharedBoundsSample` uses `remember { Any() }` as its key, and object keys are common in
  Compose code. On Kotlin/JS every `Any()` prints as `"[object Object]"`, so printing a key would make two distinct keys equal (a
  wrong match) or, under a "refuse keys that print alike" rule, refuse every such screen. **Decision: a key that is not a
  primitive, an enum or a string is given an id by the guest** (a per-composition lookup table from the key object, **by `equals`, as
  Compose does** (owner to confirm; as built, replacing "by identity" in the first draft), to a small integer, kept in a
  `remember`ed map in the `SharedTransitionLayout`'s scope object); the wire carries the integer, so two keys that are not equal
  never match and equal ones always do. Compose's `SharedTransitionScopeImpl` keeps its elements in a `MutableScatterMap<Any,
  SharedElement>` and `rememberSharedContentState` is `remember(key)`, so two equal data-class keys match natively and identity
  would break parity. Two hazards, both Compose's own: a key mutated after its first use is looked up under its old hash, and two
  equal keys visible on one side at once count as ONE element (the review of PR #473 confirmed Compose does the same).
  Strings, booleans and enums cross as their value, tagged by kind (`s:`, `b:`, `e:<simple name>:<constant>`); numbers cross by
  numeric value (below). Every other key, a `data class` included, takes the id table above (`x:<id>`, by `equals`): nothing
  is printed, so nothing is refused for holding an object. Owner question 5 poses it with this recommendation; if the owner
  prefers the smaller scope, the alternative is to refuse object keys at composition (a limitation in §42.3) and promote
  `SharedBoundsSample` only after its key is rewritten.
  **Known limits of the wire key (as built):**
  - *Numbers key by their numeric value on every guest* (owner to confirm; the review of PR #473 recommended it). Every number
    key (`Int`, `Long`, `Short`, `Byte`, `Float`, `Double`) crosses as `n:<canonical value>`, so `2`, `2L`, `2.0` and `2f` are one
    key, and `2.5` and `2.5f` are one key. In the guest's JavaScript runtime a whole number is an `Int`, a `Double` and a `Float`
    at once, so its type cannot be put on the wire; one rule on the JVM and JS guests beats a refusal that could only be enforced
    on one of them. This differs from JVM Compose, where `2` and `2.0` are two keys, only for code that uses both in one layout.
    The canonical text, as built: a whole value up to the Long range (`abs < 9.2e18`) prints by integer text (`2.0` is `2`, `-0.0`
    is `0`, `1e16` is `10000000000000000`); a fractional value in `[1e-3, 1e7)` prints by its own `toString()`, which JS
    defines as the shortest text that reads back as the same value and the JDK does not always (JDK-4511638: its anomalies,
    such as `2.0E23` and `8.41E21`, lie outside this range, where every platform refuses; inside it a test samples over 200 000 values on the
    JVM and finds the shortest text each time (the whole text is compared, so `0.0020` for `0.002` would fail; a list of named values
    runs beside the sample), a sample and not a proof, so a rare in-range value could still print one digit longer
    on a JVM guest than on JS and key as two elements),
    so `0.1f` and `0.1` are both `0.1` (on the JVM `0.1f.toDouble()` is 0.10000000149011612). Everything else is refused, on
    both platforms (the element is left out and the guest is told why): NaN and the infinities (no numeric value), a fractional
    value with `abs >= 1e7` or `abs < 1e-3`, and a whole value past the Long range. The reason is that the JVM writes those
    in exponent form (`5.0E-4`, `1.23456785E7`) from `1e-3` and `1e7`, and JS only from `1e-6` and `1e21`, so the two
    guests would key one value differently. A `Long` takes its own text first, so it keys exactly beyond 2^53.
  - *Enum keys are told apart by simple class name and constant name.* Two enums of the same simple name in different packages
    with a constant of the same name collide (the JS runtime has no `qualifiedName`).
  - *The id table is never pruned.* It grows by one entry (a key object and an Int) per distinct object key a layout has seen;
    Compose drops a key once nothing uses it. The table lives and dies with the layout's scope object.
- **Applied at their place in the chain.** A shared-element modifier is order-sensitive (what is left of it is its parent, what is right
  of it its content: sample `:373-375`). Today `applyScoped` applies scoped modifiers at the FRONT of the chain (U62), except the in-place
  ones (`TypeMap.isInPlace`, §35). `SharedTransitionScope` and `AnimatedVisibilityScope` join the in-place
  scopes, so these modifiers are applied inside `applyGenerated` where they stand.

**Scope identity: relative references, not ids.** Compose's `sharedElement` takes its visibility scope as an ARGUMENT
(`this@AnimatedContent`, `this@AnimatedVisibility`), and the receiver is whichever `SharedTransitionScope` is in lexical scope. Today the
guest has one singleton per scope type (`AnimatedVisibilityScopeInstance`, `Generated.kt:139`; `AnimatedContentScopeInstance`), the
guest's `AnimatedContentScope` is an empty interface that does NOT extend `AnimatedVisibilityScope` (Compose's does;
`keliver-compose-values/…/ContentTransform.kt:191`), and the host's `AnimatedContent` drops its scope (`RenderSnapshot(widgets, null)`,
`keliver-compose-core-composeui/…/AnimatedContent.kt:83`). The design:
- **Guest:** each `AnimatedVisibility`, `AnimatedContent` and `SharedTransitionLayout` call makes a per-call scope object (`remember`), which records its place in a composition-local stack of enclosing scopes of its kind. The
  modifier sends the scope's **distance up that stack** (0 = the nearest enclosing visibility scope). **The distance is computed
  where the widget carrying the modifier is emitted** (the modifier applies to a node, and the node's position in the composition-local
  stack fixes the distance), not where the `Modifier` value is built: a modifier built higher up and passed down through another
  `AnimatedVisibility` still names a real ancestor, but at a different distance from where it is applied, and a distance counted at
  construction would silently pick the wrong scope. So the modifier carries the scope OBJECT, and the distance is resolved at emit time
  (the object's depth in the stack at the emitting node). A scope that is not an ancestor of
  the modifier's node (one captured elsewhere and passed down a parameter to a sibling) is refused at composition: a debug host throws, a
  release host reports once and leaves the modifier out (MS4-51b's debug/release rule, §37). `AnimatedContentScope` extends
  `AnimatedVisibilityScope`, as in Compose: a binary change to a values interface, so **before the freeze**.
- **Host:** `AnimatedVisibility`'s renderers already pass `this` (`Generated.kt:4186`); `ComposeUiExtraAnimatedContent` passes each
  target's real scope to its kept and live children; both scope types join `ScopeChain.need`. The modifier's renderer walks the chain for
  the n-th `AnimatedVisibilityScope` and the m-th `SharedTransitionScope`. Not found (a tree the host renders differently) is reported
  once (`GeneratedMismatches`) and the modifier left out, never a throw in the host's composition.
- **Why not ids as properties:** an id on `AnimatedVisibility` is a new property of a generated widget (a core lock append for three
  overloads, and the same for every future scope producer); the relative reference needs no lock line and uses the scope chain the host
  already threads (§31; PR #461 gives the editor's canvas the same nearest-of-type `ScopeChain`, so the canvas can resolve references the
  same way when MS4-30 draws these screens).

**Across `keliver-nav` destinations** (needs NF1's host screen transition first: MS4-48n, slices S3a and S3b):
- **The container animates.** Under a new host feature `keliver.nav.transition@1` (which requires NF5's `keliver.nav.retainedContainer@2`,
  B0), the retained container draws the change of the SHOWN entry as Compose's `AnimatedContent(targetState = shownEntry)` would: both
  entries measured, placed and drawn for the transition, each with its own real `AnimatedVisibilityScope`, pushed on the scope chain of
  that entry's content. A popped entry is kept by the host for its exit, as §36 keeps a leaving content (`ScopedChildren.snapshot`; U53's
  known difference: it stops following guest state while it leaves). NF1's host back stays host-only: the host starts the pop's
  transition in the frame of the press and the guest's pop batch arrives into it (0 guest batches are needed to finish it).
- **The guest chooses the spec**, as `AnimatedContent`'s `transitionSpec` (§36): `KeliverNavHost` (or its frame, `KeliverNavDefaults`) gains
  `enterTransition`/`exitTransition`/`popEnterTransition`/`popExitTransition`, named as navigation-compose's `NavHost` names them, sent as
  §36's `ContentTransform` JSON. **Default: none**, which is today's instant swap, so NF5's measurements (B5's B-1…B-10) do not move.
- **A destination's scope:** `keliver-nav`'s content is `@Composable (R) -> Unit` (`KeliverNavHost.kt:123-127`), with no receiver. A
  composition local, `LocalNavAnimatedVisibilityScope` (as Navigation 3 provides `LocalNavAnimatedContentScope`), defined in
  the core group's guest module and provided by the animated frame, keeps `keliver-nav` free of generated types; the screen passes
  `LocalNavAnimatedVisibilityScope.current` to `sharedElement`, and the relative reference resolves it.
- **NF5's states.** A `Prepared`, `Pending` or hidden entry never takes part: its slot provides no visibility scope and its shared-element
  modifiers are inert (`LocalRetainedHidden`), so a destination composed ahead of a tap can never match an element on screen. A reveal
  (B4) **starts** the transition in the frame of the tap toward the shell (`Revealed`), which is inert while it moves (I13); the data
  arriving mid-transition retargets the bounds animation (Compose's own retarget); a cancel reverses the transition toward the entry
  shown at the tap. **Parked pops** (NF5's declared kinds: `SHOW_BEFORE_COMPUTE.md:1147-1153`, `:2072`): a popped entry of a
  declared kind stays live but hidden, so it can be exiting and parked at once. The host keeps its snapshot for the exit as above
  while the parked entry's composition stays live underneath; when the exit ends the snapshot is dropped and only the hidden live
  entry remains (inert, as any hidden entry). A push back to that entry during its exit retargets the transition toward it (the
  live entry is the target, the snapshot the leaving side). That is S3b's work and is untested. **B4's budget is open:** #386's
  A12 run (2026-12-05) found that no real shell fits the slice budget and says "the budget decision is now needed", so S3b's
  reveal shape may change; S3a does not depend on it. This changes the wording of NF5's "in that frame" rules from "X is shown in that frame" to "the transition toward X
  starts in that frame", and I4b's and B-8's 1 dp bounds hold at rest, not mid-transition. **That is an amendment to NF5's design for
  Track A to review**, not something this note decides; with the default "none" the rules hold as written.
- **D2.** Without `keliver.sharedTransition@1` the guest lays `SharedTransitionLayout`'s content out in a `Box` (what it is in Compose) and
  sends no shared-element modifiers: at rest the screen is identical, the transitions are absent, and the guest says so once (as §36's
  no-feature path). 0.5.0 has no older hosts (MS4_PLAN's Q5, decided 2026-12-04), so this fallback is a cheap safeguard,
  following §36's precedent, not a tested path. Without `keliver.nav.transition@1` the guest sends no nav spec and the container swaps as today.

### 42.3 Refused or limited

Each is a compile error with a message naming the alternative (bar 5), a composition-time error under §37's debug/release rule where
the compiler cannot see it, or a KNOWN_BUGS line:
- **K13 implementations:** a guest `SharedContentConfig` (its `isEnabled` getter and `alternativeTargetBounds…` are called by the host
  during layout), `OverlayClip` (`getClipPath` per draw), `PlaceholderSize`, and the `clipInOverlayDuringTransition: (LayoutDirection,
  Density) -> Path?` lambda of `sharedElement`/`renderInSharedTransitionScopeOverlay` (called during layout or draw; the `clip`
  parameter carries `OverlayClip(shape)` instead): `@SubclassOptInRequired` with an ERROR-level marker, as
  `NestedScrollConnection` (§41). The message: enable or disable an element by adding the modifier or not from guest state; clip with
  `OverlayClip(shape)`; size with the two presets.
- **`BoundsTransform` and `renderInOverlay` lambdas:** run in the guest against probe values, as `SizeTransform`'s spec (§36, U53): a
  `BoundsTransform` whose spec is the same for three probe pairs is sent as that spec; one that differs is an error at composition.
  `renderInOverlay` may be left out (Compose's `{ isTransitionActive }`, run by the host) or return a value that reads no host state
  (sent as a constant); anything else is an error.
- **Synchronous host reads:** `lookaheadScopeCoordinates`, `toLookaheadCoordinates` and `LayoutCoordinates` in general stay errors (MS4-46
  sends a snapshot instead). `SharedContentState.clipPathInOverlay` (a host `Path`) is an error.
- **Host state read by the guest:** `isTransitionActive` and `isMatchFound` as G2 observed fields (reported at most once a frame, a frame
  late, as U51) and `prepareTransitionWithInitialVelocity` as a G2 command are **slice S6, not in the core estimate**: until it lands they
  are error stubs that say so.
- **`SharedTransitionScope(content: SharedTransitionScope.(Modifier) -> Unit)`** stays the K7 error it is (`Generated.kt:173-175`), naming
  `SharedTransitionLayout`.
- **`Transition<S>.AnimatedContent`** stays an error for 0.5.0 (§36), and with it `DynamicallyEnableSharedElementsSample`.
- **`movableContentOf` with shared elements:** moving guest content between parents is a remove and an insert on the wire, so host state
  in it (a running animation) restarts. A KNOWN_BUGS line, not an error (bar 1: Compose code that compiles and differs must be listed).
- **No predictive back and no iOS edge-swipe** (`Retained.kt:77`, `KeliverNavHostBack.kt:87`): once screens animate, their absence
  shows; a limitation (KNOWN_BUGS line), fixed in S3a's scope only as far as host back's own transition.
- **Possible `enabled: () -> Boolean` on `skipToLookaheadSize`/`skipToLookaheadPosition`** in recent Compose (unverified): S1's check
  against the 1.12.2 jar confirms it, and a lambda there gets the same probe treatment as `renderInOverlay`.
- **`LookaheadAnimationVisualDebugging`** (`@ExperimentalLookaheadAnimationVisualDebugApi`) is in MS4-07's experimental class: an error
  with that message, unless the owner asks for it (a host-side wrapper widget, about 0.25 day).
- **The editor:** the new modifiers and `SharedTransitionLayout` are RawCode (MS4-29's list owns the grammar; D6: loud, never wrong); the
  canvas draws at rest (no transition), which is what the screen is at rest.
- **D-rules.** D1 unchanged (compiled guests). D2 by the two host features above. D6 as the editor line. D8 unchanged: routes and
  navigation stay data; the transition is presentation on the host. D14 for the screens in the tests. No decision is amended.

### 42.4 The same-source test plan

- **JVM, `sameSourceTest`** (`SharedTransitionSameSourceTest`, built as `AnimatedContentSameSourceTest`: guest on host against native
  Compose, `mainClock.autoAdvance = false`, frames at 0/16/96/192/304/400 ms and settled, 0 differing pixels, 0 change batches while the
  host animates): two sibling `AnimatedVisibility`s with `sharedBounds` and a nested `sharedElement` (`NestedSharedBoundsSample`); an
  `AnimatedContent` list-to-detail; `sharedBounds` with both resize modes; `skipToLookaheadSize`/`Position` (`SharedElementClipRevealSample`);
  an element in the overlay above a FAB (`renderInSharedTransitionScopeOverlay`); `OverlayClip(shape)`; a custom `boundsTransform`; a key on
  one side only (no match: as native); a target changed again mid-transition (retarget); a guest restart mid-transition; the no-feature
  `Box` at rest; and the error cases (a scope that is not an ancestor; two keys that print alike; a K13 implementation as a compile-fail
  fixture).
- **Navigation** (`SharedNavTransitionTest`): the native reference is `SharedTransitionLayout { AnimatedContent(backStack.last(), transitionSpec)
  { … } }`, which is what the container is specified to equal. Push list-to-detail with a shared image; pop; host back (NF1) with 0 guest
  batches until it ends; a second push mid-transition; a `Prepared` entry that never matches; a parked pop exiting and then pushed back mid-exit; a reveal (B4) with a shared element in the
  shell and the data arriving mid-transition; a cancelled reveal reversing; default "none" equal to today's swap (`RetainedHostBackTest`
  unchanged).
- **iOS simulator:** the `sameSource` source set already runs on `iosSimulatorArm64Test`, so every same-source case above runs there.
- **The corpus (MS4-05) and golden screens (MS4-33):** Google's samples in the manifest (13 lines, `samples.manifest:75-87`; the row said
  12): **2 compile and match** (`NestedSharedBoundsSample`, `SharedElementClipRevealSample`); **4 `android-only` samples are adapted by
  hand** (their only Android use is a drawable: `ListToDetailSample`, `SharedBoundsSample`, `SharedElementInAnimatedContentSample`,
  `SharedElementWithFABInOverlaySample`, with a `ColorPainter`) into the same-source set; **5 fail with their curated messages**, asserted
  by the manifest (`DynamicallyEnabledSharedElementInPagerSample` and `SharedContentConfigSample`: K13 configs;
  `DynamicallyEnableSharedElementsSample`: `Transition.AnimatedContent`; the two visual-debugging samples: experimental); **2 stay
  `android-only`** (`SharedElementWithFlingSample`: `draggable2D` and `prepareTransitionWithInitialVelocity`;
  `SharedElementWithMovableContentSample`, which §42.3 makes a KNOWN_BUGS line rather than an error, and whose only Android use is
  the drawable (`:233`), like the 4 adapted samples: **adapt it too in S2 and record the known difference**, which makes it 5
  adapted and 1 `android-only`; the row's count follows when S2 lands). The Pager sample is also blocked on MS4-47 (manifest line
  78); its gate expects the K13 message for `SharedContentConfig` first, not MS4-47's. The semantics oracle runs over every one (the overlay must not change the semantics tree). MS4-33's emulator and
  simulator golden run takes the samples at rest when they land; frames stay on the JVM and the simulator.
- **No phone run** is needed for the gate. With the nav default "none", NF5's B5 numbers stand; turning a spec on is measured in the next
  scheduled A12 session (open with a transition must still meet "destination complete within about 100 ms", counted at the first frame of
  the complete destination, not at the transition's end: owner question 2, an extension of NF5's decision 7(b), the split definition
  of "open", `SHOW_BEFORE_COMPUTE.md:2080-2092`, owner 2026-11-24; compared against a native arm that uses the same transition).

### 42.5 Slices, costs and dependencies

| Slice | Scope | Agent-days | Needs | Before NF5's B5? |
|---|---|---|---|---|
| S1 | Scope identity (per-call guest scope objects, relative references, `AnimatedContentScope : AnimatedVisibilityScope`, the host's `AnimatedContent` passing its scope, both scope types in `ScopeChain.need` and in-place), `ExtraSharedTransitionLayout`, `sharedElement` with its default and value parameters, `rememberSharedContentState`, `keliver.sharedTransition@1` and the no-feature path, the refused list's stubs and markers, the API checked against the 1.12.2 sources; same-source tests on JVM and the iOS simulator | 3.5 (3–4) | MS4-20c (#415, merged), §31's scope chain (merged) | Needs nothing from NF5 (touches no `keliver-nav`); **placed after B5 on Track A** with the row, and may start early on L1 or L2 if the owner says so (question 4) |
| S2 | `sharedBounds` (enter/exit, both resize modes), `sharedElementWithCallerManagedVisibility`, `skipToLookahead*`, `renderInSharedTransitionScopeOverlay`, `scale*SharedContentToBounds`, `OverlayClip(shape)`, the placeholder presets, the `BoundsTransform` and `renderInOverlay` probes; the 2 Google samples promoted, the 4 adapted (and the movable-content one, a 5th), the 5 refusals asserted | 2.5 (2–3) | S1; MS4-13 (`Rect`, merged) | As S1 |
| S3a (row MS4-48n) | **NF1's unbuilt host screen transition:** the container animating the shown entry (`keliver.nav.transition@1` on `@2`), both entries drawn, the kept popped entry, host back's transition, per-entry visibility scopes and `LocalNavAnimatedVisibilityScope`, the specs on `KeliverNavHost` (default none), the public `keliver-nav` API change (apiCheck); `RetainedHostBackTest` unchanged plus the nav cases; JVM and iOS simulator | 2.5 (2–3.5) | NF5's B0 (`@2`) | After B5 (the container's renderer: B-1…B-10's baseline), Track A (owns `keliver-nav`) |
| S3b (row MS4-48n) | NF5 integration: `Prepared`/`Pending`/hidden entries inert, the reveal starting the transition, a cancel reversing it, **parked pops** exiting while parked (42.2); Track A's review of the NF5 wording change | 2.5 (2–3) | S3a; NF5's B4 (`reveal@1`) and its open slice-budget decision (#386) | After B5, Track A |
| S4 | Shared elements across destinations: S1, S2 and MS4-48n together, the nav same-source frames on JVM and the iOS simulator, a reference-app screen on MS4-35's emulator route | 1.5 (1–2) | S2, S3a, S3b | After MS4-48n, Track A |
| **MS4-48 (S1, S2, S4)** | | **7.5 (6–9)** | | |
| **MS4-48n (S3a, S3b)** | NF1's remainder | **5 (4–6.5)** | | |
| **Core total** | | **12.5 (10–15.5)** | | |
| S5 (option) | `LookaheadScope {}` and `Modifier.animateBounds` (the same lookahead scope and relative references): 5 Google samples (`AnimateBounds_*`, manifest `:41-45`; no row owns them today) | 1.25 | S1 | Yes |
| S6 (option) | `isTransitionActive` and `isMatchFound` as G2 observed fields, `prepareTransitionWithInitialVelocity` as a command (a hand-written remote object, as `TopAppBarScrollBehavior`, §41.1) | 1.25 | S1, MS4-43 | Yes |
| Debug wrapper (option) | `LookaheadAnimationVisualDebugging` as a host widget (2 samples) | 0.25 | S1 | Yes |

**The estimate: 12.5 agent-days (10–15.5) in all, against the provisional 6 (4–8): MS4-48 itself 7.5 (6–9; S1, S2, S4) and MS4-48n,
NF1's host screen transition, 5 (4–6.5; S3a, S3b).** The +6.5 is the transition the row assumed existed (5, now its own row, so
the plan's NF1 gap is visible and MS4-48 is not blamed for it) and scope identity (S1, about 1.5). With all options, 15.25. **One
dependency rule, applied everywhere in MS4_PLAN.md: everything is placed after NF5's B5 on Track A** (B0 and B4 are only the
technical minimum for S3a and S3b: S3a edits the container's renderer, and landing it during B5's A12 measurements would put their
baseline at risk even with the default off). S1 (3.5 days) and S2 need nothing from NF5 and could run on L1 or L2, which moves their
days to lanes that end within a day of each other and so moves the date (question 4). The calendar is not re-run: the +6.5 days is
about 2.2 on the date over three lanes (MS4_PLAN's load note), and the calendar's 6-day MS4-48 slot (Track A, days 57.5–63.5) is
now about 12.5.

**Owner questions** (in the PR body; each with the review's recommendation):
1. **Do we drop NF1's host screen transition from 0.5.0?** (The plan of record already promises it; the default "none" leaves that
   item unmet. Without it, shared elements ship within a screen only: S1 + S2, 6 days, with S3a/S3b/S4 after 0.5.0.)
   *Recommendation:* no, keep it: MS4-48n is its own Track A row after B5 with S4 after it. If time runs short, S1 + S2 ship in 0.5.0
   and the rest follows, but only after the owner explicitly amends NF1.
2. **Where is "open within about 100 ms" counted with a transition on?** *Recommendation:* at the first frame the destination is
   drawn, by decision 7(b)'s point (the data where native has it at the tap, the shell otherwise), against a native arm with the same
   transition; not at the transition's end.
3. **The options S5 (`animateBounds`), S6 (G2 fields) and the debug wrapper.** *Recommendation:* S5 yes (1.25 days, reuses S1's
   lookahead path, covers 5 corpus samples no row owns); S6 no for 0.5.0 (error stubs are enough); the debug wrapper no.
4. **Start S1 (and S2) now on L1/L2 instead of in Track A's slot.** *Recommendation:* yes for S1 if a lane has room, because it
   changes a values interface (`AnimatedContentScope : AnimatedVisibilityScope`) that must land before the freeze; S2 follows it.
   The lanes end within a day of each other, so it moves the date unless a lane has slack.
5. **How do plain-object keys cross the wire?** *Recommendation:* the guest assigns each key object an id (identity lookup table), so
   `remember { Any() }` keys (as in `SharedBoundsSample`) work; the alternative is to refuse them (a §42.3 limitation).
6. **NF5's "in that frame" wording** (Track A): *Recommendation:* accept "the transition toward X starts in that frame" as an addendum
   that applies only when a spec is set; B-8's layout-shift measure and I4b's 1 dp bound explicitly leave out transition frames.

Accepted as recommended by the owner, 2026-12-16; S1 started early.

**S1 as built (2026-12-17).** Deviations from the text above, found against the 1.12.2 sources: `clipInOverlayDuringTransition` is an
`OverlayClip` (an interface, not a lambda), `skipToLookaheadSize`/`Position` do take `enabled: () -> Boolean`, and `PlaceholderSize` is
spelled `placeholderSize`. `AnimatedContentScope` moved from keliver-compose-values to keliver-compose-core-compose (same package),
because it must extend the generated, core-owned `AnimatedVisibilityScope`. Per-call scopes come from a new generator key
`scopeWrappers` (core.json). Object keys get ids by `equals` (not identity), which matches Compose's own map. Wire: widget 508,
modifier 518, host feature `keliver.sharedTransition@1` (requires `keliver.animatedContent@1`). S2 stubs are error stubs naming slice 2.

## 44. MS4-14: the theme snapshot for guest reads (§7's second half)

§7 says a guest that *reads* a theme value (`MaterialTheme.colorScheme.primary.luminance() > 0.5f`) gets the host's value from a
snapshot the host sends with the `UiConfiguration`. This section fixes what is in it, when it is sent, how a reference stays a
reference, the wire, the host feature and what an old host does.

- **Contents (`dev.keliver.ui.ThemeSnapshot`, keliver-runtime).** Three maps, keyed by the reference names the guest already
  uses (`ColorRefs.names` and the `typography.*` and `shapes.*` names): `colors` (`colorScheme.primary` → ARGB as an `Int`, since QuickJS emulates `Long`; the
  36 `colorScheme.*` names the renderer's `resolveColor` resolves, and `LocalContentColor` as it is at the host's content root),
  `textStyles` (`typography.titleMedium` → font size, line height and letter spacing in sp, font weight; an unspecified or
  `em` size is null) and `shapes` (`shapes.medium` → the four corner sizes in dp: a rounded shape's; a cut-corner or other shape has no
  entry). Nothing a host cannot state as a number crosses: font families, brushes and the dynamic-colour tonal palette are not in it.
- **When it is sent.** It is a field of `UiConfiguration` (`theme: ThemeSnapshot? = null`), so it travels where dark mode and
  density already do, but **only when it changed**: Zipline's bridge encodes every field of every emission (`encodeDefaults`), and
  the configuration changes for other reasons (the keyboard's insets change every frame while it animates), so a copy of the
  theme in each (about 3 to 4 KB of JSON against 200 B, by estimate, not measured) would be paid per frame. The host's
  binding (`ThemeOnceStateFlow`, keliver-treehouse-host) sends, per collector, the theme in the first configuration that collector
  receives (a guest that starts or restarts always gets it, whatever the other configurations did meanwhile) and in a later one
  only when it differs from the last one sent; otherwise `theme` is null, and **a guest reads null as "unchanged"** and keeps its
  last value. (No theme is lost to conflation: the host's StateFlow collect may skip configurations, but `ThemeOnceStateFlow`
  compares what survives with what it actually sent; Zipline's guest-side StateFlow, `StateFlowSerializer.toStateFlow` in
  `internal/bridge/flows.kt`, is a `channelFlow` whose `send` suspends the bridge call when full and drops nothing.) A host that never sets a theme (one that does not declare `keliver.themeSnapshot@1`) sends null throughout. The host
  builds the theme under its own `MaterialTheme` (`themeSnapshot()` in keliver-compose-core-composeui, remembered per theme)
  and provides it as `LocalThemeSnapshot`. Consequently `LocalUiConfiguration.current.theme` is null on an unchanged
  configuration: read a theme through `ThemeSnapshotState.current` or the `Color` reads, not through the configuration.
- **A scaffolded 0.5 host has a Material 3 theme (MS4-14b).** Before it, the Android template wrapped its content in
  `androidx.compose.material.MaterialTheme` (Material 2) and the iOS template in none, so `themeSnapshot()` was Material 3's
  default light scheme there, correct but constant. Now the 0.5 line's `KeliverLine.kt` wraps `KeliverTreehouseContent`, the live
  content and the cached first frame alike, in `KeliverTheme`: Material 3's light or dark scheme by `isSystemInDarkTheme()`
  (Android's night mode, iOS's appearance), so the snapshot, and with it a guest's `colorScheme.primary.luminance()`, follows the
  system setting, and every rendered reference follows with it (both read the same theme). Dynamic colour (Android 12+) is an
  opt-in: `private const val DYNAMIC_COLOR = false` in that file, one line to turn on; the Android platform file
  (`KeliverPlatformTheme.kt`) supplies the scheme, the iOS one answers null. The 0.4 line's templates are unchanged (its host has
  no theme snapshot).
- **A reference stays a reference.** `MaterialTheme.colorScheme.primary` is still `Color.reference("colorScheme.primary")`: the
  wire of a widget parameter is unchanged and the host still resolves it where the widget renders (§7). The snapshot is read only
  by a *read*: `Color.red/green/blue` and `luminance()` on a reference look the name up in the guest's current snapshot. That
  lookup is a Compose snapshot-state read (`ThemeSnapshotState`, a `mutableStateOf` written by `RedwoodComposition` when a
  configuration arrives), which is the whole recomposition story: a scope that only passes references reads no state, so a
  theme switch invalidates nothing in it; a scope that reads `luminance()` is invalidated and is the only one. Arithmetic on a
  read value is a literal, as §7 says. `TextStyle.fontSize` and the other fields of a style reference were first left as the guest set
  them (they are the *override* the host merges over the reference, §6); §44.1 (MS4-14d) now answers the host's value from the
  snapshot in the getter while the stored field stays the override, for `fontSize`, `lineHeight`, `letterSpacing`,
  `fontWeight` and a shape reference's corners.
- **One holder per guest runtime, shared by its compositions, tracked per composition.** A runtime can hold several compositions
  (one per bound content; the iOS template keeps hidden contents alive beside the shown one) and a read is a plain function
  that cannot ask which composition it is in, so the holder is shared; each composition is a source that records its
  host's latest theme, a read sees the source that wrote most recently among the LIVE ones (last writer wins), and only
  the last source closing returns reads to the baseline. One composition closing therefore never resets another's theme. (The
  alternative, one holder per composition, needs composable reads, which breaks the Compose-identical `luminance()`.) The holder's
  write side is internal to keliver-compose. A test that starts several guests in one JVM shares the holder the same way, and
  closes its guests.
- **Wire and host feature.** `keliver.themeSnapshot@1` (`KeliverHostFeatures.THEME_SNAPSHOT_1`, no requirements): the host
  fills `UiConfiguration.theme`. The field is a new optional key of an already-serializable class: Zipline's JSON ignores unknown
  keys (a guest built before it never reads it), and a guest that has it takes `null` from a host that does not send it.
- **An old host (no snapshot).** `theme` is `null` and a read answers from the Material 3 baseline *light* scheme (the
  `ThemeSnapshot.Baseline` table in the guest). A guest that needs the host's real value checks `LocalHostFeatures.current` for
  the name first (D2); one that does not still renders correctly, because rendering never goes through the snapshot: only a
  branch on a *read* can be wrong (a dark-mode host with no snapshot reads light values).
- **What this does not do.** It does not make `LocalContentColor.current` readable per widget (it differs under every container),
  and it does not send the theme of a guest-provided `MaterialTheme` (providing a theme from the guest is Gate B, §7).
- **Host baseline profile (MS4-14's second half).** The `--host-baseline-profile` rules (#290) listed the schema's protocol,
  widget and modifier packages but not a generated group's host renderers, `<schema package>.composeui`, nor the value codecs
  every generated host decode runs (keliver-compose-values). Both are added only when the set has a generated group: the group's
  `composeui` package (and the root group's, which has no members of its own), and `dev/keliver/compose/{ui/**, wire/*,
  foundation/**, animation/**, material3/*, remote/*}`. An ordinary schema's rules do not change. **Interim detection:** a schema is a
  generated group when every widget and modifier is named `Gen<Name><n>` or `Extra<Name>` (the group's hand-written extras;
  core has them) and at least one is a `Gen`. It is a name heuristic; the exact form is a schema-level marker
  (`@ComposeGroup`, written by the generator, read by the parsers; MS4_PLAN's MS4-14c). The plugin's fixture schema is named so and its test
  checks the rules reach the merged profile and the AAR.
- **A name the snapshot lacks.** A `*Defaults` colour reference (`DividerDefaults.color`) is evaluated by the host only; a read
  of it answers with the baseline's value if the name is there, else transparent black (0), so its `luminance()` is 0.

### 44.1 MS4-14d: a style or shape reference reads the host's numbers, and a read is never an override (KNOWN_BUGS U65)

§44 left `typography.titleMedium.fontSize` unspecified, because a getter that answered the theme's value would turn into an
override as soon as the style is copied. 14d separates what is **stored** from what is **read**.

- **Stored.** A `TextStyle` keeps the fields the guest set in its span and paragraph styles (`toSpanStyle()`, `toParagraphStyle()`),
  as before. `copy`, `merge`, `equals`, `hashCode`, `toString` and `TextStyleCodec.toJson` use the stored fields only. `copy`'s
  default arguments for the four themed fields read the stored field (`fontSize = this.spanStyle.fontSize`, not `this.fontSize`),
  so `style.copy(color = c)` of a reference carries no `fontSize` and the host keeps merging the reference's own.
  An argument the guest passes explicitly, `copy(fontSize = style.fontSize)`, is an override, as in Compose.
- **Read.** The public getters `fontSize`, `lineHeight`, `letterSpacing` and `fontWeight` answer the stored field when it is set,
  else, for a style that has a `reference`, the host's number from `ThemeSnapshotState.current.textStyles[reference]` (a Compose
  state read, as for `Color`: only the reading scope recomposes on a theme switch), else unspecified. No other field is in the
  snapshot, so none changes. `LocalTextStyle` has no snapshot entry (it differs per container) and still reads unspecified.
- **Shape.** `Shapes.medium` and the others are now typed `CornerBasedShape`, as Compose's are. `ShapeReference` is a
  `CornerBasedShape` whose `topStart`, `topEnd`, `bottomEnd` and `bottomStart` (now `open` on `CornerBasedShape`) read
  `ThemeSnapshotState.current.shapes[name]` as dp corners, and zero where the host sent no entry. Its stored corners are zero and
  `equals`/`hashCode` are the name's, as before; `CornerBasedShape.equals` compares the stored corners. A rounded or cut shape of the
  guest's own is unchanged.
- **Before the snapshot arrives.** The baseline holds colours only, so a read of a style or shape before the first snapshot answers
  unspecified / zero (a null `fontWeight`); a guest that branches on it should read after the host's first configuration
  (`LocalHostFeatures` for `keliver.themeSnapshot@1`, D2). A baseline for typography and shapes is not added: it would have to be
  Material 3's default and would be wrong for any host with its own.
- **Wire: unchanged.** A style's wire is `{"ref":…,"set":{…the stored fields…}}` and a shape's `{"ref":…}`; no byte changes, no host
  feature, no lock entry. Only the guest library's API changes (the API dump: the four corner getters are `open`, `ShapeReference`
  extends `CornerBasedShape`, `Shapes.*` return it), which is source-compatible for a caller.
- **Evidence.** `ThemeStyleReadsTest` (core-composeui same-source; JVM and iOS simulator) under a host theme that is not Material
  3's default (title medium 30 sp, medium shape 20 dp): the guest's `fontSize`, `lineHeight`, `letterSpacing`, `fontWeight` and
  corner read the host's numbers, equal to native's; a `copy(color = …)` of a reference still reads (and draws at) the host's own
  size; and a guest column of copies of references draws 0 differing pixels against the same native column. `ThemeReadsTest`
  (values; JVM, JS, wasm, iOS) pins the wire and equality of a read-then-copied style.

## 43. MS4-33 slice 1: golden screens for the corpus, native in place on the emulator and the simulator

MS4-05a's `CorpusTest` already compares every generated sample's native picture with the guest's, but on Skiko (the
JVM, and the iOS simulator in the nightly). Bar 9 (C5) asks for the platforms' own renderers, so slice 1 adds the Android
emulator and gives both platforms one result format and a control.

- **The golden is the native rendering.** No checked-in picture: each sample is drawn natively, then through the guest
  (the real protocol into the generated host renderers), in the same slot of the same window, the host's clock advanced 40
  frames each. Pixels must be equal and the unmerged semantics trees ([`SemanticsOracle`]) equal. Checked-in goldens stay
  for the reference app's named states (slice 2) and the web canvas's protocol equality (after MS4-30).
- **Android: an instrumented test in core-composeui** (`src/androidGolden/.../CorpusGoldenAndroidTest.kt`,
  `connectedDebugAndroidTest`), not a separate app module: the harness needs core's `internal` runtime, and a module of its
  own would have to republish it. It runs the activity's window (`runAndroidComposeUiTest<ComponentActivity>`), the slot
  captured with `captureToImage` (PixelCopy of the window), at the device's density. The shared pieces are the same-source
  files, copied by a `Sync` task (`syncAndroidGoldenSources`) into `build/generated/androidGolden`: `Corpus.kt`,
  `CorpusShared.kt` (`PairOutcome`, the slot, `CorpusTheme`, the verdict lines), `GuestHost.kt` (`guestOnHost`, moved out of
  `SameSourceTest.kt` with no change), `TestRoot.kt`, `SemanticsOracle.kt`, `GoldenChecks.kt` and the generated samples. The
  Skiko harness (`runSkikoComposeUiTest`) and the other same-source tests do not compile on Android, so nothing else is
  copied; `corpusEnabled()` moved to its own file (an `expect` cannot sit in the copy).
- **iOS: the existing path.** `CorpusTest` and `SemanticsCorpusTest` with `KELIVER_IOS_CORPUS=1`; they now also write
  `corpus/golden.tsv` and `corpus/control.tsv`.
- **One format.** A line is `id TAB pixel verdict TAB semantics verdict`; a verdict is `equal`, `differ: ...` or
  `failed: ...`. `scripts/corpus-golden-results.sh` merges the two platforms' files into `results.tsv` (every sample, both
  platforms, both verdicts) and a summary.
- **The control must differ**, on both platforms: a native `Box` sample against the guest's `Box` of another mode (pixels),
  and the `Icon` sample against a host that drops `contentDescription` (same pixels, different tree: the semantics control).
  A control that matches fails the test.
- **The ratchet.** A pixel difference not in the platform's expected list fails, and so does a listed sample that now draws
  equal (the list only shrinks), as for `CorpusTest`. Android's list is `EXPECTED_DIFFERENCES` in the test (with the cause);
  the iOS list is `CorpusTest.KNOWN_DIFFERENCES`.
- **What the Android run does not compare.** A popup, dialog or sheet is a window of its own on Android, outside the slot's
  node, so its pixels are not in the picture (the Skiko runs draw it into the scene); its semantics tree is compared.
  Slice 2 or a window-level capture can close this. **Effect on the counts (review of #450, I2):** the overlay samples
  (`generatedCorpusOverlays`) are written as `not compared (own window)`, are in no pixel count, no blank check and no
  unobservable check, and the results summary has its own "pixels not compared" column. Android's "pixels equal" is
  therefore over the compared samples only; iOS compares every sample (Skiko draws overlays into the scene).
- **The ratchet is CorpusTest's, per platform (I1).** Android's test also asserts: a blank native picture only if listed
  (`EXPECTED_BLANK`), an explicit sample that looks like its defaults only if listed (`UNOBSERVABLE`, one list for all platforms in `CorpusExpectations.kt`), a listed pixel
  difference only within its bound and only if it still differs (`checkPixels`, `<=N`, a size mismatch is a failure), a listed id
  that names no sample, no failed render, and at least 500 samples run. The lists are for the recorded configuration below.
- **Threading and settling (I3).** The test body runs on the instrumentation thread; the guest's batches are applied with
  `runOnUiThread`, where the host's viewport events also run, as in a real host. After the 40 frames each side runs further
  frames (at most 20) until two consecutive captures and trees are identical. The infinite animations never settle (they hit the
  cap); the clock-phase difference between the two sides stays a known harness limit (M3: starting the guest's 40 frames at its
  first applied batch, or pausing the clock as `M3Progress` does, is not done here). **Re-measured with both:** the two pager
  samples differ by exactly the same 126,085 and 108,892 pixels, with the same missing `text=[Page 2]` node, so they are a guest
  finding, suspected at density 2 (the cause is unconfirmed; KNOWN_BUGS U66 has the open reproduction), not a harness artefact;
  they stay in the expected lists with bounds.
- **The recorded Android run (local, API 35 arm64 `google_apis` AVD, 720 x 1600 px, density 2):** 537 samples; 490 pixels
  equal, 7 differ (5 animation phases, 2 pagers), 40 not compared (overlays and the two picker dialogs), 0 failed; semantics
  trees 535 equal, 2 differ (the pagers); both tests pass. The native-blank list is the 3 `AnimatedVisibility` `#explicit` samples
  and `Tab#defaults`; 15 explicit samples look like their defaults (CorpusTest's list, which is the same on Android).
- **The CI device differs from the local one, and the first nightly is a baseline (I4).** The local run was an API 35 arm64
  AVD (720 x 1600 px, density 2 = 320 dpi). The workflow pins CI's emulator to API 35 `google_apis`, 720 x 1600 at 320 dpi
  (`wm size`, `wm density`), but its ABI is x86_64 and the rendering is software (swiftshader), so a pixel can still differ.
  The job was REPORT ONLY until a run's list was recorded (`KELIVER_GOLDEN_REPORT_ONLY: '1'`); **it is `'0'` since MS4-33
  (section 43.2): the job fails on a difference.** Per-PR CI never
  compiles the androidTest sources, so a corpus or generator change can break the test and only the nightly shows it (L2).
  The iOS job repeats what the nightly full build already runs (`KELIVER_IOS_CORPUS=1`); folding the two (the full build
  uploading `golden.tsv`) is a later cleanup (M2).
- **Report-only still fails on a broken harness (M1).** `scripts/corpus-golden-android.sh` returns Gradle's exit code in
  report-only mode when `control.tsv` or `golden.tsv` is missing (the control failed, zero samples, a configuration or compile
  break); only a run that produced both files and failed on the baseline's differences exits 0.
  `scripts/corpus-golden-android-selftest.sh` runs the real script against a fake `adb` and `gradlew` for six cases.
- **Animation bound (L2).** `ANIMATION_BOUND` (1000) is the JVM's 56–239 px with headroom, but on Android the five counts
  are 29–626 px and vary run to run (`LinearProgressIndicator#explicit` was 184 and 626); re-derive it from the CI baseline
  before the job turns failing.
- **JDK mismatch (L3).** The local runs and the Android job use JDK 17 (temurin); the iOS job and the rest of the repo's
  workflows use JDK 21 (zulu, `.github/workflows/.java-version`). The guest is compiled by the same Kotlin compiler either way and
  no pixel has been shown to depend on the JDK, but the recorded lists are from JDK 17 runs.
- **Run it.** `scripts/corpus-golden-android.sh <evidence> [filter] [avd]` and `scripts/corpus-golden-ios.sh <evidence>`
  locally; `.github/workflows/corpus-golden.yml` (manual dispatch and nightly, an `android` and an `ios` job and a `results`
  job whose artifact is `corpus-golden-results`).

### 43.1 MS4-05c: a paused clock for infinite animations, U66's density test, the `toString()` text

Slice 1 left the corpus with differences that were not host bugs: five samples that run an infinite animation (the four indeterminate progress
indicators and `PullToRefreshBox`'s refreshing indicator), the two pagers on the emulator, and Google's samples that print a `Color` or a theme shape.

- **The paused clock (the test clock only).** An infinite animation starts when its widget is first composed, and `renderPair` composed the native copy at
  `setContent` but the guest's host widget one recomposition later, so the two were captured at different frames of the loop (56 to 239 differing pixels).
  `pausedClockSample(id)` (CorpusShared.kt: the declarations of the four indicators and `PullToRefreshBox`, and Google's two Material 3 indeterminate
  samples) makes `renderPair` show each side from an EMPTY slot for the same number of frames: one frame with nothing, the native copy for 40 frames
  and capture, one frame with nothing, the guest for 40 frames and capture. Nothing a widget draws changes; `SameSourceTest`'s `M3Progress` did the same by hand.
  `CorpusGoldenAndroidTest.renderPairOnDevice` does the same staging (not yet run on a device: the first corpus-golden run says whether its five
  Android entries are now equal, and the ratchet then asks for their removal).
- **A sample that was not a phase (U73, fixed).** Google's `animation-core/InfiniteProgressIndicator` still differed after the paused clock (shifting the native
  side by up to 6 frames either way never reached 0). The offsets were not the cause: the corpus guest declared no host features, so the guest never sent
  `graphicsLayer { scaleX = … }` (`keliver.recordedDraw@1` is what lets a guest send a recorded draw scope) and drew three unscaled dots against native's
  staggered ones. `CorpusHostFeatures` (CorpusShared.kt) now declares `recordedDraw@1` for the guest of `renderPair` and of the Android run, as every real host does; the
  sample's id joined `PAUSED_CLOCK_SAMPLES` (it was never in the list). `StaggeredDotsTest` (same-source: one `rememberInfiniteTransition`, three `animateFloat`s,
  both `StartOffsetType`s) is equal at all of 80 frames on a stopped clock, so the host's infinite transitions, the offsets' wire and the per-frame layer were right all along.
- **The corpus host tells the guest its theme.** `renderPair` now sends `UiConfiguration(density, theme = themeSnapshot())` from the content's first frame, as a
  real host does (`keliver.themeSnapshot@1`, §44), and the guest's density is the window's (`guestDensity`, default `density`). All 540 corpus samples and
  Google's stay equal with it.
- **U66 at density 2 does not reproduce on the JVM.** `PagerDensityTest` (same-source, so the iOS simulator runs it too) draws the pager samples at window
  density 2 with the guest told 2 (a device host's case) and told 1, and at window density 1 with the guest told 1: equal in pixels and semantics in all three
  cases (12 renders over the four pager samples). The guest's pager window counts pages, never pixels or dp, so there
  is no pixels-versus-dp error to fix; the Android run now records the host's events and the guest's wire for a differing sample, and KNOWN_BUGS U66
  has the plan. Both pager ids stay in `CorpusGoldenAndroidTest`'s expected lists.
- **`toString()` text.** The guest mirrors print as Compose prints them where the text can match: `CornerSize(size = 8.0.dp)` and `CornerSize(size = 50.0%)`,
  `RoundedCornerShape(topStart = ..., topEnd = ..., bottomEnd = ..., bottomStart = ...)` (`ShapeToStringTest` compares each against Compose's own), `Dp`
  with a `.0` on an integral value on Kotlin/JS too (`toComposeString`, Wire.kt), and a theme shape reference prints the shape it resolves to once the snapshot has
  it (`Shape(ref=shapes.small)` only without a snapshot): Google's `ThemeShapeSample` is equal in pixels and semantics. The JVM and Kotlin/JS agree for integral
  sizes only (JS prints more digits of a non-integral float; the M3 theme shapes are integral). **`Color.toString()` stays a stated divergence** (the maintainer's
  ruling of 2026-12-05, re-examined: it needs the colour-space name and the channel floats, and a non-integral channel prints differently on Kotlin/JS, so a JVM-green
  match would not hold in QuickJS); `google:foundation/SelectableSample` keeps its two listed lines with that reason.
- **Counts (2026-12-19, local).** JVM corpus: 540 samples, 535 equal and 5 differing before, 540 equal after (semantics 540 equal both times). iOS simulator
  corpus: 540 samples, 5 differing before (slice 1's record), 540 equal after, semantics 540 equal. Google's samples: 165 rendered; 7 samples listed as
  different before (Selectable, InfiniteProgressIndicator, the two indeterminate indicators, ThemeShape, SimpleAnimatedContent, Crossfade), 3 after: `SelectableSample` (`Color.toString()`) and the
  semantics-only `SimpleAnimatedContentSample` and `CrossfadeSample` (native's extra node, MS4-20c). Android: not run (CI's corpus-golden.yml).
  Later the same day the corpus host declared what the 0.5 host template declares: `keliver.animatedContent@1` for Google's samples (#495,
  U53: the AnimatedContent and Crossfade lines went) and `keliver.recordedDraw@1` for every sample (#499, U73: InfiniteProgressIndicator
  equal), so 1 Google sample is listed: `SelectableSample`.

### 43.2 MS4-33: the Android corpus run is a gate; the pagers' difference was a product bug (U66), the animated-content ones the harness's

Three nightlies on the pinned CI emulator (API 35 x86_64, 720 x 1600 px, density 2; runs 50421345558, 50556786439, 50702807473) had recorded what differs
on Android. After MS4-05c's paused clock the five animation samples were equal; six remained.

- **The pagers (U66): a PRODUCT bug, proven on the JVM.** The evidence files showed the host sent `Event(tag=18, args=[0, 2, 0])` (pages 0 to 2 visible) and the guest's wire had one batch with pages
  0 and 1. The first load assumes `lastVisibleIndex` = the end of the preload (2 for a pager), so a first report that equals it writes equal values and invalidates nothing:
  the window never loads the last visible item. `FirstViewportReportTest` (same-source; failed before the fix, passes after) composes the real widget once, with no later configuration, and shows it for both pagers,
  a `LazyColumn` and a `LazyVerticalGrid`; `LazyWindow.onViewport` now recomposes the list when a report is not covered by the loaded window (`LazyDsl.kt`), and sends nothing for a covered one. KNOWN_BUGS U66.
  The corpus harness had hidden it on the Skiko platforms: `renderPair`'s theme `SideEffect` recomposes the guest once, and still does, so on the JVM and iOS only `FirstViewportReportTest` guards it. The Android harness no longer does anything of the kind (the configuration is told once, before the guest's first composition), so
  the run is a test of the fix; it also settles only when no event reached the guest and no batch was sent in the round, and a row that hits the settle cap fails as "not settled" (the paused-clock samples excepted).
- **AnimatedContent and Crossfade: the harness's difference.** The Skiko harness gives every sample's guest `keliver.animatedContent@1` (`CorpusTest.differences`); the Android harness gave it only `recordedDraw@1`. Without the feature the guest takes its non-animated path (the final content, no wrapper
  node) while native Compose runs its transition: native had the extra node (the semantics difference in all four samples) and Crossfade#explicit was captured mid-fade (34,434 pixels).
  Not a clock-phase difference and not a product one: the host declares the feature in production. The Android harness now declares it (`CORPUS_HOST_FEATURES` plus `animatedContent@1`, as `CorpusTest`),
  and tells the guest the window's density and the theme snapshot. **The corpus host does NOT declare the whole 0.5 template's set** (`HostFeatures.kt`): it lacks `focus@1`, `sharedTransition@1`, `themeSnapshot@1`
  (the theme is sent as the configuration, as a host that declares it would), `retainedContainer@2` and `schemaMismatchReports@1`; samples that depend on them take the guest's fallback paths in all three platforms' runs alike.
- **The record and the gate.** `EXPECTED_DIFFERENCES` and `EXPECTED_SEMANTICS_DIFFERENCES` are empty (the "not compared (own window)" overlays are the only exception, section 43), and
  `KELIVER_GOLDEN_REPORT_ONLY` is `'0'`. **Expected on the next dispatch of `corpus-golden.yml`:** every compared sample 0 pixels and equal semantics, the control differs in both of its checks, 548 samples
  or more. Not run on a device by the author. A sample that differs is then a finding: list it with its bound and cause, never hidden. Remaining: the iOS job has been equal since MS4-05c and is unchanged; the
  window-level capture of overlays (slice 1's limit) is open.

## 45. The wire's last items before the freeze (`fix/prefreeze-wire`)

RELEASING.md's P1 named four items that were still open. Each, as built or costed.

### 45.1 U67's open half: a new wire field of an existing entry needs a default (built)

`WireDefaults.kt` (`newWireFieldsWithoutDefault`, run by `generate` beside `checkAppendOnly`, so by every group's run and its `--check`) refuses a wire
field that an existing lock entry did not send and the new plan does:

- **a modifier**, whose properties are a data class read with `decodeFromJsonElement`: a property without `= default` throws `MissingFieldException` on
  an older bundle that omits it. Only a `true`/`false` literal default gets `= …` (`modifierProps`), so every other new field is refused, a case-2
  parameter by its `…IsDefault` as well;
- **a widget**, whose renderer reads a property never set as `null`: refused only when the parameter is a VALUE with no Compose default, a non-null wire
  type and no explicit-null marker (nothing for the host to fall back on). Events, slots and the factory-made, per-frame and remote-state values have
  their own fallback. A synthetic property (`value.answered`, `content.before`: bookkeeping counters the generator adds, not Compose parameters) an existing entry gains later is refused
  too (`LockBuilder.lateSynthetic`): an older bundle never sends it and the schema declares it without a default.

Three more parts (review of #569, optional items):

- **Against every recorded level, not only the previous lock.** `wireFieldsWithoutDefaultSince` (the lock's own `wire` map: a field whose level is above its entry's) runs on the new lock too,
  with the 9 fields below allowed BY NAME (`ACCEPTED_LATE_FIELDS`, entry and field), so a hand edit of the lock's `wire` map that then regenerates does not get past the check.
- **The values lock.** A producer or a scope member that gains a wire parameter later, where the parameter has no Compose default (`lateRequiredFields`, in `ValuesLockBuilder.producer` and the scopes'
  `lockEntry`), is refused: an older call record omits it and the host's replay has nothing to take. (An argument left out is Compose's default, §1.1 of the mechanisms.)
- **A nullable modifier field whose Compose default is `null`** gets `= null` in the schema's data class and so passes. (The classifier drops a mapped nullable modifier parameter that has a default before it
  reaches the wire, so no generated field takes this path today; the rule is for the one that will.)

Tests: `WireDefaultsTest` (a modifier field without a default; a literal-default boolean passes; a widget's required non-null field; a widget's defaulted or
nullable field passes; an entry that already shipped a field is not "new"; a nullable `= null` modifier field passes; a hand-edited late field is found against the lock; a late synthetic counter is refused;
a late values-lock parameter without a default is refused). **What today's locks would have failed:** 9 modifier fields, all of core
level 31 (MS4-20c). They are harmless for this reason: the `core` lock is NOT reset at C3a (only the extras lock is, RELEASING F2) and stays at level 31, but F1's channel reset removes every bundle that could hold a core level below 31, so no bundle that omits these fields reaches a host after the freeze: `fadeInSpec`, `placementSpec` and `fadeOutSpec` of the three `animateItem` modifiers (`GenLazyItemScopeAnimateItem1`,
`GenLazyGridItemScopeAnimateItem1`, `GenLazyStaggeredGridItemScopeAnimateItem1`); a test pins that this is the whole set of late modifier fields. Of the 43 late widget
fields (`keyboardOptions`, `visualTransformation`, `valueRange`, `contentPadding`, `scrollBehavior`, …), none would have failed: each has a Compose default or a nullable
wire type (read in the host's renderers). The check does not touch the app-components group (`AppComponents.kt` has its own append-only check; an app's own components have no
frozen lock).

### 45.2 The `TextRange` mirror: built (`feat/textrange-mirror`; the section below is the design it was costed as, "As built" follows it)

**What exists.** Three things, not one: (a) `dev.keliver.calls.compose.ui.text.TextRange`, a call record (values tags 530 `TextRange(index)`, 531 `TextRange(start, end)`, 532
`Zero`; `AnnotatedString.subSequence(range)` is tag 497) whose `start`, `end`, `min`, `max`, `length`, `collapsed` and `reversed` are ERROR stubs ("computed by Compose on the host");
(b) an ERROR placeholder class and two functions of the same name in core's `dev.keliver.compose.ui.text`; (c) `TextFieldState`'s interim members (`TextFieldState.kt`): the constructor
taking two offsets, `selectionStart`, `selectionEnd`, `selectCharsIn(start, end)` and `selection: Nothing` (ERROR). Only (c) is on a screen's path today.

**What Compose's public API has** (and so all a screen may write): `TextFieldState(initialText, initialSelection: TextRange)`, `state.selection: TextRange`, `TextRange(index)`,
`TextRange(start, end)`, `TextRange.Zero`, `start`, `end`, `min`, `max`, `length`, `collapsed`, `reversed`, `contains`, `intersects`, `coerceIn`, `CharSequence.substring(range)`,
and (inside `edit {}`, which MS4-15 owns) `TextFieldBuffer.selection` and `selectCharsIn(range)`. `selectionStart`, `selectionEnd` and `selectCharsIn(Int, Int)` on the state are
Keliver's own (see 45.4).

**The design.** No wire or lock entry changes (the call tags and the report's `start`/`end` stay):
1. The generator gives a call record **readable fields from its factory's arguments** (today only constructor-backed properties are readable, `CallRecordEmit.kt` "readable"; a value
   class's constructor is internal, so `TextRange` has none): a config entry `producerFields` maps `TextRange(index)` to `start = end = index` and `TextRange(start, end)` to its two
   arguments, carried as the record's `fieldValues`, as a constructor's are.
2. The derived members (`min`, `max`, `length`, `collapsed`, `reversed`, `contains`, `intersects`, `coerceIn`) are guest-side functions of `start` and `end` (Compose's own arithmetic,
   a test against Compose's over a table of ranges), and `CharSequence.substring(range)` is `substring(start, end)`; `==` compares the two fields (Compose compares the packed value).
3. `TextFieldState.selection` returns that record built from the host-reported offsets; the constructor takes `initialSelection: TextRange` and seeds the two offsets from it.
   `selectionStart`/`selectionEnd`/`selectCharsIn(Int, Int)` become `@KeliverExperimentalApi` (or go, there being no adopter: the owner rules).
4. The placeholder in (b) goes, so an `import androidx.compose.ui.text.TextRange` resolves to one class.

**What the first review of this plan found missing** (#569; the agent that builds `TextRange` on `feat/textrange-mirror` reads these):
5. **`TextRange.Zero` (values tag 532).** It is a constant, not a factory: `producerFields` maps it to `start = end = 0`. `TextRange.Zero == TextRange(0)` and `== TextRange(0, 0)` must hold on the
   guest (equality compares the two fields).
6. **Compose's default selection.** `TextFieldState(initialText = "", initialSelection = TextRange(initialText.length))`, and the same default on `rememberTextFieldState(initialText, initialSelection)`: the
   guest's constructor and `rememberTextFieldState` take `initialSelection: TextRange = TextRange(initialText.length)`, not two `Int`s with a `0` default. (An old-style call with only `initialText` must put the cursor at the END, as Compose does; the interim
   constructor's defaults put it at 0.)
7. **`composition: TextRange?`.** `TextFieldState.composition` is a nullable `TextRange` (the IME's marked text). It is host-reported like `selection`, `null` when there is no composition; it needs the same
   report field and a mirror member, or a screen that reads it does not compile (today it is neither).
8. **The negative-offset `require`.** Compose's `TextRange(start, end)` throws `IllegalArgumentException` for a negative offset (`require(start >= 0 && end >= 0)`). The guest factories must throw the same,
   at the call, as Compose does: the host's replay would otherwise throw far from the screen's call, in a later frame.
9. **`TextFieldValue.selection` and `TextFieldValue.composition`.** That call record exists, but the factory rule of point 1 reads a record's fields from the arguments the GUEST gave. A `TextFieldValue` the HOST builds
   (the one `BasicTextField(value, onValueChange)` hands to a screen) arrives as a report, not as a guest call, so its `selection` and `composition` are not covered by the rule: they need the reverse decoder (K11)
   building the `TextRange` mirror from the reported offsets, as the `TextFieldState.selection` report does.

**Cost: 1 to 1.5 days**, so not done here: the generator feature and its golden regeneration of the calls module 0.5 to 0.75 day (the readable-from-factory rule must not make
another value's fields readable by accident: the values report lists the types it touches), the guest `TextFieldState` and the derived members 0.25, tests (equality with Compose over a
table, the round trip host report to `selection`, `EditableExposedDropdownMenuSample` compiling) 0.25, `apiCheck` and the docs 0.25. A `value class` over a `Long` was not chosen: Long
arithmetic is emulated in QuickJS (see the guest-profile finding) and `TextRange` is read per keystroke. `MultiAutocompleteExposedDropdownMenuSample` still needs `edit {}` (MS4-15).

**As built** (a cheaper route than the design's generator feature, no wire and no lock change, as the design required):

1. `dev.keliver.compose.ui.text.TextRange` is a hand-written class in keliver-compose-values (`TextRange.kt`), Compose's package and public API: `start`, `end`,
   `min`, `max`, `length`, `collapsed`, `reversed`, `contains(TextRange)`, `contains(Int)`, `intersects`, `TextRange.Zero`, `TextRange(index)`, `TextRange(start, end)`
   (with Compose's message for a negative offset), `TextRange.coerceIn(min, max)` and `CharSequence.substring(range)` (both top-level extensions, as Compose's), `equals`,
   `hashCode`, `toString`. It holds two `Int`s (no `Long`, as costed). core's three ERROR placeholders are gone (`core.json` `handWrittenFunctions` names the functions;
   `generateComposeApi` produced exactly that diff). `TextRangeMirrorTest` compares every member with Compose's own over all pairs of seven offsets.
2. `TextFieldState(initialText, initialSelection: TextRange)`, `rememberTextFieldState(initialText, initialSelection)`, `state.selection: TextRange`, and
   `state.edit { }` with a guest `TextFieldBuffer`: `selection` (get/set), `hasSelection`, `length`, `charAt`, `asCharSequence`, `originalText`, `originalSelection`,
   `replace` (one form: `replace(start, end, text: String)`), `append` (three), `placeCursorBeforeCharAt`, `placeCursorAfterCharAt`, `revertAllChanges`, and the extensions Compose has as extensions:
   `placeCursorAtEnd`, `selectAll`, `insert`, `delete` (native Compose told which is which: `selectCharsIn(range)` is **not** public there, so the design's text on it was wrong
   and the guest has none). The block's result goes to the host as one change (the existing `SetTextAndPlaceCursorAtEnd` command, then `SelectCharsIn` when the selection
   is not the end): the wire is unchanged.
3. The interim members are removed: `selectionStart`, `selectionEnd`, `selectCharsIn(Int, Int)`, the two-offset constructor and the `selection: Nothing` stub.
4. **There is ONE `TextRange` now** (the calls package takes the values class; calls 530 and 531 are encoded from it, 532 stays in the lock for today's bundles and new hosts
   still replay it; no wire change). `TextRange.Zero` crosses as call 530 `{index:0}`, which the host builds as `TextRange(0)`, equal to `Zero`. `edit` is `inline` and publishes
   `startEdit`/`commitEdit`/`finishEditing` (`@PublishedApi`, Compose's names), so the freeze fixes their names and signatures, not their bodies. A text edit moves the selection
   with Compose's own `adjustTextRange` (ported line by line; a reversed selection included), checked against Compose by `TextFieldBufferMirrorTest`.
   **`TextFieldValue` (item 6, first step):** ONE hand-written class in keliver-compose-core-compose (it held the guest's `AnnotatedString`, which values could not see then; §45.5 moved that class to values, and the call records take it now), Compose's
   public API: `text`, `annotatedString`, `selection` and `composition` (both kept inside the text), two `copy`s, `equals`, `toString`, `getSelectedText`,
   `getTextBeforeSelection`, `getTextAfterSelection`, `Saver` (text and selection only). It crosses as calls 647 with 530/531 (`textFieldValueWire`); the generator adopts the
   type (`ADOPTED_GUEST_TYPES`), the call-record class and its widget alias are gone, and the lock and the host's replay are unchanged. `TextFieldValueMirrorTest` compares it
   with Compose's over 63 cases. A value with annotations is readable but refused on the wire (loud); the widget overloads that take it are U76, built below.
   **Still different from Compose:** (a) a `replace` range outside the text: Compose 1.12.2 does not validate it (it clamps or garbles: `replace(-1, 2, "X")` on ten characters
   edits `[0, 2)` and moves the cursor to 4; `replace(5, 11, …)` and `replace(11, 11, …)` clamp), so there is no exception type to mirror; the guest throws
   `IndexOutOfBoundsException`, loudly, and a test pins that. (b) `ExperimentalFoundationApi` is the marker only: no guest declaration carries it, so a missing `@OptIn` is
   accepted silently in the guest. Decided: it is never enforced, the native build of the same source catches it. (c) `TextFieldBuffer.changes`, tracked ranges, `selectCodepointsIn` and the codepoint cursor functions are not mirrored (MS4-15 remainder). (d) `TextRange` is a class,
   not a value class: reflection or `@JvmInline` code on it is not source compatible, and nothing a screen writes is.

**The text fields that take a `TextFieldValue` (U76, `feat/text-field-value`; core lock level 36).** `BasicTextField`, `TextField` and `OutlinedTextField` with
`value: TextFieldValue, onValueChange: (TextFieldValue) -> Unit` compile with Compose's imports only: `var v by remember { mutableStateOf(TextFieldValue("")) }`.

*The design (written before the code).*
1. **Who owns what.** The host owns text, selection and composition from the user's input until the guest has *answered* that input; the guest owns them after it
   answers with something other than an echo. The guest's wrapper counts the handler runs (`valueAnswered`, as the `String` fields; every event the host sent is one run), the host counts the
   events it sent (`sent`). The host keeps `agreed`, the last value both sides hold: the last one it sent, or the guest's own change it adopted.
2. **`answered < sent`**: the guest has not handled the last event. An echo of an older event changes nothing: an answer to an older
   keystroke cannot undo a newer one; typing faster than a round trip loses nothing and reorders nothing (events are in order on the bridge, each carries the whole value).
   A value that is *not* what the guest was sent at that event is the guest's own change, and it is merged with the user's later typing (the chat case, below).
3. **`answered >= sent`**: the guest's `value` is its answer to the last event. Equal to `agreed` it is the echo (or no change): the local value stays, so a caret moved since, and an IME's
   composing region, survive. Anything else is the guest's own edit and is adopted whole, selection and composition as the guest gave them (Compose does the same with a value it is handed).
4. **An edit by the guest** (a phone number formatted while typing, `TextFieldValue(formatted, TextRange(formatted.length))`, a rejected character, a reset, select-all on focus):
   adopted by rule 3, once it has answered; during the round trip the field shows what the user typed (one round trip of the user's own text before the format, as the `String` fields).
   **The chat case (the guest's own change while the user typed on)** is `TextFieldMachine` (core-composeui): one small state machine without Compose and without a clock, whose eleven rules stand in
   its KDoc. Every character has an identity (a letter the guest puts in capitals is the same character). What the guest drew and then took away (a clear on Send) leaves the field, and what the user
   typed since stays, wherever it was typed; the events
   sent before the host knew of the clear bring the old text back to the *guest*, so the host holds the merged text and sends it once the last event is answered (or right before the field's
   next other event). An empty text after a key of the keyboard that the guest has a handler for and that may empty the field (Send, Done, Go, Search) is such a clear even if the guest never drew the
   text; after Next, a size or the focus it is not. A guest's text that may be its rule (a formatter, a filter, a cap, an uppercase) changes nothing until the last event is answered: then it is adopted; if the guest echoes a
   later event as it was, it was no rule but a text set once (a quick-reply chip) and is put into the field, the user's typing after it. The base of an answer is what the guest itself last
   had, an adopted text included. A guest that shows an earlier text than its count says is refusing or **late** (a `StateFlow` whose value lands a frame after the event): such an answer to the
   last event is adopted about 130 ms later (a busy guest may need several of the host's frames to draw what landed), or 30 ms once the guest has drawn an event's own
   characters with its answer, which a late one never does; so a refused character stays that much longer, and a late guest loses no letter. The waits are counted in the time between the host's
   frames: as long at 120 Hz as at 60 Hz, and a frame counts at most 50 ms, so that they stand still while the app is paused. **A guest that refuses a whole value** for one character (`if (it.all(Char::isDigit)) text = it`) refused
   the good ones typed after it with it: only what the *first* refused edit did is undone, and the edits after it are offered again one by one, as a guest that answers at once would have seen them
   (`12a3b4` offers `123`, `123b`, `123b4`, then `1234`). A guest that never drew an event at once is given half a second before that, because the offer writes over the state of one that is only late.
   **What is shown changes only by an edit and where the field reads its value**: the frame callback, which runs after its frame's recomposition, only marks an answer as due, so the keyboard always edits what is on the
   screen. `String` fields too; nothing on the wire changed. **The oracle** (`TextFieldOracleTest`) runs random sessions twice, with an app that answers at once (Compose on one thread) and with a slow one behind the
   real field code, whose keyboard edits what was last drawn, and compares the ends, the caret too where it is certain: apps that echo, filter, format, cap or refuse, that set a text, that draw at once,
   late, or late now and then; keys that keep the text, sizes and the focus at any moment, a field scrolled away and back. **The baseline** (`TextFieldBaselineTest`) runs the same acts in a real
   `BasicTextField` without Keliver: the instant run is what Compose does, character by character and caret by caret.
   **What no answer says, and the machine guesses** (four): `late` and `prompt` (does this guest draw its state some frames after its answer, or with it: a refused character and a letter not drawn yet look
   alike), `lagging` (was its last text an earlier one than its count says), `actions` (did a key of the keyboard empty the field).
5. **The IME's composing region** (Hindi, Japanese): every composing change is sent at once with its region and counted, a commit (the region cleared) included; the echo never touches the local region.
   A guest that returns the value it was given keeps the region (Compose's own behaviour); one that changes the text and passes `copy(text = …)` carries the region it had, clamped.
   **What a device may show when the text changes underneath a composition** (a clear or a format while the user composes): the value Keliver hands to Compose keeps what is left of the region, but
   Compose's own text input ends the input method's composition when the text it holds is changed from outside, and the keyboard restarts. The letters typed stay; the underline may go, and
   the keyboard may start its next suggestion from the following letter. Compose does the same in an app with one thread. Not run on a device yet.
6. **The wire.** `TextFieldValueWire` (keliver-compose-values), `[text, selStart, selEnd, compStart, compEnd]`, no composition = `-1`: the `value` property and the event argument
   (a K11 event with one argument, as a float range's bounds). The guest's class is the hand-written one (§45.2 above); the host's conversions are `toCompose()`/`toWire()`.
   Plain text only (`textFieldValueToWire`): for a value with annotations a debug host (`keliver.animationAudit@1`) throws; a release host reports it once and sends the plain text.
7. **Messages.** A text or composition change (a keystroke, a deletion, a paste, composing text or its commit) is one event, sent at once. A selection-only change (a caret move, a drag)
   is **held and sent on a later frame, only the latest of them, and not while the guest has an unanswered event**: a caret drag is at most one event per frame (the `FrameScheduler` is the
   composition's frame clock; a test supplies its own), and a text event carries the newest selection and drops the pending one. A held move goes at once, unanswered or not, before anything else
   the field sends (a keyboard action, a modifier's event such as focus) and when the field leaves, so the handler reads it. A move back to what the guest has sends nothing.
   A held selection that the guest's answer would overwrite wins when the text is the same (it is newer), and when the guest reformatted the text it stays beside its character, if that survived.
   **The caret of a `String` field**, whose guest has none: at the end it stays at the end when the guest's text differs (`123456` formatted to `12345-6`: after the 6. Compose keeps the offset, so its caret is
   before the 6 and the next digit goes there: on purpose not copied), anywhere else it keeps its offset, as Compose's does.
8. **`visualTransformation`** behaves as for the `String` fields (a `VisualTransformation` call record the host replays): `PasswordVisualTransformation()` works. What the user types and the guest answers is always the
   original text. An app's own `VisualTransformation { … }` did not compile here; since §59 the guest runs it and its result crosses beside the text.
9. **The code.** `ReconciledText` is one class for both: the `String` fields are the same class with `values = false` (they report text changes only; their tests are unchanged), the
   value fields use `currentValue`; the rules of both are `TextFieldMachine`'s (point 4), `ReconciledText` is its place in a composition. The generator routes by the parameter's type: `TypeMap.isTextFieldValue` (property, event argument, `replayEmpty`).
   The three overloads are lock entries with `value.answered` like the `String` ones (appended tags; core level 35 -> 36). Tests: `ReconciledValueTest` (the class, a manual frame),
   `TextFieldValueTest` (the real protocol: fast typing, deletion, a paste, a caret move between keystroke and answer, a guest held 300 ms-equivalent, a phone formatter, a mention picker, select-all
   on focus; messages per keystroke and per caret drag), Google's `BasicTextFieldSample` (the manifest line is `compiles`).
   **Still different from Compose** (the `String` fields too, where they apply): (a) annotated text in the value does not cross (above); (b) the guest's selection
   over the same text loses to a held caret move of the user's (newer; Compose would apply them in the order they happened); (c) one round trip of the user's own text before a guest's format or
   rejection shows (the field is local while the guest has not answered), where Compose applies the guest's value at the next recomposition; a refused character stays 30 ms more
   (130 ms before the guest has accepted any, or if more was typed after it; half a second if both); (d) **the handlers of the
   keystrokes typed before the clear came back see the sent text again** (`helloy`, `helloyo`), then the right text once: a screen that saves a draft or searches in `onValueChange` does so with them;
   (e) **a guest that clears (or sets) its value and then handles queued keystrokes before it draws** (a stalled guest, events processed in one go) never shows the change to the host: those events
   set the old text back, what the guest draws is an echo, and the sent text is back in the field **for good: no correction comes**, and a later Send sends it again
   (`aClearNeverDrawnBringsTheSentTextBack`; KNOWN_BUGS U87; ended for a bundle built with 0.5.1, §57.1); the same for a message typed and sent with a
   *button* before the guest drew any of it (the keyboard's Send is known to the field, and right); (f) **a second Send pressed before the first one's correction reached the guest** can send
   the earlier text again; (g) a guest that applies the value later than 130 ms after `onValueChange` (a delayed coroutine, IO), or later than 30 ms if it drew at once until then: the last letters go
   off the screen until it does, and letters typed, a caret moved, a chip or a Send in that time act on the text without them, so characters can be lost or stay after a Send; one who waits loses nothing (half a
   second if it never showed any of several events). **Ordinary Compose loses more with such a guest, and sooner** (`whatComposeItselfDoesWithALateState`, a real `BasicTextField` whose state lands three
   frames after the event): `hello` ends as `eo` with a letter each frame, as `hlo` with one each two, and in a `String` field as `elloh` with one each four; digits typed over a filter, `12a34`,
   end as `24`, `14` and `2143`. With a state one frame late Compose is right (an app that refuses `12a34` typed within one frame keeps `12`), and so are these fields; (h) a guest's rule (an uppercase, a separator) shows once it has answered the last keystroke, not between two fast ones; (i) a held caret move
   can reach the guest after a tap on another widget that the guest handles (only the field's own events flush it); (j) a guest that keeps its *old value* for a whole refused text (`if (ok) v =
   it`, a cap written `if (it.length <= 10) v = it` too) gets the good characters typed right after the refused one a few round trips later (point 4), so its handler runs again for them: each round undoes one
   refused edit and takes 130 ms, so n letters typed past such a cap within one round trip go one after the other, with up to about n²/2 more runs of the handler; a **Send, or a Done with a handler, pressed
   before that** goes without them, and in an empty field, all of whose text was refused, it empties the field (a Done that sends nothing looks the same; there the wait is half a second, not 130 ms, because the guest never showed any of the text); and a refused *deletion* that the next letter makes
   acceptable is not undone. `filter` and `take` have none of this; (k) the same letter typed over itself selected is no change of text for
   Compose, so a clear that arrives after it takes it; (l) **a chip that sets a text the field itself held a moment before** (the user types `Yes please` fast, and
   presses the chip `Yes` before the app answered) looks like an app that has not drawn the last keystrokes yet: if the user stops there the field shows `Yes`, 30 to 130 ms later; if they type on at once it can keep
   ` please` before the new letters, or put these inside the chip's text when the field held a changed copy of that same text (`Ywides world` for `Yes` and `wide world`). With an app that is late as well, the
   chip can lose to the text it was set over, or take a letter in the other case from it (`no thanks` for `No thanks`): 7 of 200,000 random sessions with chips. Both sides still end equal; (m) an app whose state lands late, a *button* Send pressed before it ever drew a typed letter (a quick-reply chip, then the button), and typing on at once:
   the first letter can go with the sent text, because nothing tells its clear from that of an app that draws at once (the keyboard's Send is known to the field, and right); with a rule of the app's
   (a cap, a filter), what it refused before the button can stay as if typed since; (n) **typing in the same few frames as a Send or a chip** in an app that is late only *now and then*, or late with a
   formatter that puts in characters of its own (`1234 5`): letters can be lost, or the sent ones come back; one who waits until the field is empty loses nothing; (o) a field that comes back (a lazy list) while
   events of before are unanswered: what the app does to them (a clear, a chip) while the field is away, or in the moment the user types on, is not told from an echo; (p) an app that clears and puts the
   sent text back within half a second (a failed send), while the user types: the text can be taken for a late echo of the event it was. (d), (e) and (f) have one cause: an event carries the whole text, made on what the host last knew. **What would end (e):**
   the guest runtime holds a text event until the next frame when a handler has changed state since the last one (guest code only, no wire change, so possible after the freeze; built for 0.5.1,
   §57.1). An event that says which guest text it was made on, rebased by the guest's wrapper before the handler runs (one more argument, a wire change that can be appended later), would end (d) and most of (f), but not (e): the
   wrapper cannot see a clear that was never drawn.

### 45.3 The form grammar is named in the lock, with a version (built)

A *form* is a text grammar inside a string property. The lock gates a bundle by names (`values@N`), not by what a string holds, so a changed grammar was invisible (U68 says the same of
a JSON string's shape; the extras' `@jsonShape` covers the extras' members only). Now `values.lock.json` has a `forms` map: name → `version`, `versions` (the level each version
started at; there is no `since`: naming a form raises no level, and `keliver-lock-levels-check.py` refuses a `since` that is new at the base's level), `source`, `goldens`. The source of truth is the code: the form's KDoc has a line `@form <name> v<version>`, and `generateComposeApiValues` reads those lines (`--forms-source`: the
values', keliver-nav's and core-compose's `commonMain`). Thirteen forms are named: `per-frame` v2 and `per-frame-layer` v2 (`PerFrameForm`, `PerFrameLayerForm`), `animation-spec` v1 (`AnimationSpecWire`),
`animated-ref` v1 (`AnimatedRefCodec`), `enter-exit-transition` v1 (the codecs), `style-wire` v1 (`StyleWireCheck`: `SpanStyle`, `ParagraphStyle`, brushes), `annotated-string` v1 (`AnnotatedStringWire`),
`keyboard-actions` v1 (`KeyboardActionsWire`), `call-record` v1 (`CallRecordWire`: `{"call":tag,"on":…,"args":{…}}`), `defaults-call` v1 (`DefaultsCall`: `{"f":n,"a":{…}}`),
`semantics-actions` v1 (`SemanticsActionRecording.toJson` in core-compose: `[{"k","l","n","t"}]`), `reveal-answers` v1 and `reveal-ack` v1 (`RevealWireCodec`). (Named since, by the change that added it: `lazy-runs` v1, §47.)
(The first version of this item named seven; the review found the other six, among them one whose module was outside `--forms-source`.)

**The rule for what is a form, and what is left out.** A form is a grammar that a guest's hand-written code writes into a string or JSON property and a host parses, and that no lock lists the parts of. Left out:
the call records' ARGUMENTS and the widgets' and modifiers' own properties (the groups' locks and the values lock list every producer, parameter and tag: `call-record` names only the envelope, and each
argument's form is the lock's), the extras' members (`@jsonShape`, U68), the remote objects' wire (`RemoteObjectWire`, `RemoteReport`: tagged by `HandWrittenRemoteTypes` and the groups' `remotes`), and the
event word lists (K13: the payload of a `words` event is frozen by its own tests and carries no grammar a lock could name). A new hand-written grammar of the first kind is named in the same change.

**Rules** (`checkFormsAppendOnly`, inside `checkValuesAppendOnly`): a form is never removed (its `@form` line must stay), its version never goes down, a raised version is a new level of
the values lock (`withForms` raises it; a hand edit without a level is refused), and a recorded version keeps its level. **The cost of a later change is the visible lock change the item asked for:**
a new grammar is `vN+1` in the KDoc line, a regeneration, a values level, and a line in the lock's diff.

**Which check enforces what.** The generator (`checkFormsAppendOnly`, `formGoldenProblems`) compares with the lock in the same checkout, so it stops an honest mistake but not an author who edits the lock
too. The comparison with the BASE branch is `scripts/keliver-lock-levels-check.py` (the CI step "Compose-generated group is fresh"), which reads `values.lock.json`'s `forms` against the base's:
a form removed, a recorded version removed, a recorded version's level changed, a recorded golden hash changed or removed: REFUSED. A version added to an EXISTING form must carry a level greater than the base's
(two pull requests that raise a grammar at the same level are refused, as U69). A form that is new, with its first version, passes at the base's level (naming raises no level). The pre-freeze reset (level 1) passes as for
every lock. Cases: `scripts/keliver-lock-levels-check-selftest.sh` (cases 9a–9h).

**What changed on the wire: nothing, and no level.** Forms are written at the version their code writes today. Naming a form raises NO values level (the lock stays at 3), as the lock's `animated`
flag raises none: a host built from main before this change keeps loading the new bundles (an earlier draft raised the level to 4, which would have made every such host, a pre-built A12 or reveal-kit host
included, refuse them). Only a RAISED version is a new level (a new grammar can break an older host). The reference app's published route (0.4.1) and the local-maven route are unaffected.

**One golden per form, tied to the form's version** (`keliver-compose-generator/forms.goldens.json`: form → version → one encoder output for a fixed sample; two samples joined by a newline where a form has two shapes).
The lock records the golden's SHA-256 per version (`forms.<name>.goldens`, append-only: a recorded version keeps its hash). `generateComposeApiValues` writes each golden at the form's CURRENT version as a constant
(`FormGoldens.<NAME>`, generated `GeneratedFormGoldens.kt` in the tests of keliver-compose-values, keliver-nav and keliver-compose-core-compose), and each form's encoder has a test that compares its output with the
constant (`FormGoldensTest`, `RevealFormGoldensTest`, `CoreFormGoldensTest`). So: a grammar changed with its `@form` version unchanged fails that test; editing the golden to match fails the generator
(the lock's hash differs: "a recorded version keeps its golden"); a changed grammar needs `vN+1`, which needs its own golden (and a values level), and the old version's golden stays in the file and the lock.
Shown failing once: the `KeyboardActionsWire` array written in another order failed `FormGoldensTest.keyboardActions` (expected `[3,1,2]`, was `[1,3,2]`).

**Still not covered:** a golden is one sample, so a grammar change that the sample does not exercise (an optional key that the sample leaves out) passes; the goldens' samples are chosen to carry every key their encoder writes,
the encoder and decoder tests hold the rest. `PerFrameForm.VERSION` is also tied to the lock by `FormsLockTest.theCheckedInLockNamesTheSourcesForms`.
Tests: `FormsLockTest` (read, duplicate name, naming raises no level, a raised version keeps its history, removed and lowered refused, golden missing/changed/stray refused, the checked-in lock equals the sources and the goldens).

### 45.4 The Q10 sweep: public declarations without an opt-in that the documents call unfinished

Q10 (MS4_PLAN, 2026-12-04): Compose mirrors are stable; Keliver-only API is experimental and opts in with `@KeliverExperimentalApi` (or a narrower marker). The sweep read the KDoc and the
design, KNOWN_BUGS and MS4_PLAN text of the hand-written public API of keliver-compose-values, keliver-compose, keliver-compose-core-compose, keliver-nav and its siblings. Declarations that
already opt in are left out (`Shimmer`, `pressSignal`, the reveals' wire, `ExperimentalKeliverNavKindApi`, `…RetentionApi`, `…ScreenStateApi`, `ExperimentalKeliverBackApi`,
`ExperimentalKeliverHostFeaturesApi`, `ExperimentalKeliverAppComponentsApi`, `ExperimentalKeliverSchemaMismatchApi`). **What changed in this PR (review of #569):** the rows marked "done" below are now
`@KeliverGeneratedApi` (the existing, ERROR-level marker for what the generated code and the host use and a screen does not: not experimental, not `internal`, which the separate host module cannot see). The
`TextFieldState` rows are left to the `TextRange` build (45.2, on `feat/textrange-mirror`), and the focus rows to the owner. The rest of the opt-ins change a public API (apiCheck) and the screens and
samples that use it, and the owner rules on them (P1's table).

| Declaration | Where | What the documents call it | A screen's reach | Proposed |
|---|---|---|---|---|
| `TextFieldState(initialText, initialSelectionStart, initialSelectionEnd)`, `selectionStart`, `selectionEnd` | `keliver-compose-values/.../TextFieldState.kt` | "interim form: the real `TextRange` mirror comes before the freeze" (KDoc, design §40) | yes: ordinary screens | **done by 45.2** (replaced by `selection: TextRange`, the members removed) |
| `TextFieldState.selectCharsIn(start, end)` | same | Keliver's own (Compose's takes a `TextRange` inside `edit {}`) | yes | **done by 45.2** (removed: Compose's `selectCharsIn` is not public, a screen sets `edit { selection = … }`) |
| `TextFieldState.selection` (`Nothing`, ERROR) | same | "a TextRange, which the wire does not carry yet" | compile error by design | replaced by 45.2 |
| `AnimatedRef.infiniteTo`, `AnimatedRef.transition`, `AnimatedRef.segment` | `.../animation/core/AnimatedReferences.kt` | design §28 L7: "belong in the Q10 sweep before the freeze" | wire type; reached by the host's codec, not written by a screen | **done: `@KeliverGeneratedApi`** on the three properties (the first draft proposed `@KeliverExperimentalApi`; `internal` cannot work, the host is another module) |
| `DecodedSpec` (and `Tween`, `Spring`, `Snap`, `Keyframe`, `Keyframes`, `Repeatable`, `Infinite`) | `.../animation/core/AnimationSpec.kt` | design §28 L7, same sentence | host-side decoded spec; not written by a screen | **done: `@KeliverGeneratedApi`** (it also leaves `DecodedSpec` out of `docs/agent/value-mirrors.md`, the list of what a screen writes) |
| `FocusRequester`/`FocusManager` commands that return `Unit` where Compose returns `Boolean` (`captureFocus`, `freeFocus`, `requestFocus(direction)`, `saveFocusedChild`, `restoreFocusedChild`, `moveFocus`) | `keliver-compose-core-compose/.../ui/focus/Focus.kt` | "provisional, MS4-44's decision list" | yes: a screen that reads the result does not compile | **a mirror with a different return type, not a Keliver-only addition**: Q10 keeps mirrors stable, so the owner rules (a type change after the freeze is a source break). **Today the failure is loud, never silent:** Compose code that uses the result does not compile (`if (r.captureFocus())`, an `onKeyEvent { fm.moveFocus(Down) }` lambda that must return a `Boolean`); code that ignores it compiles and works (`KeyboardActions(onNext = { fm.moveFocus(Next) })`). **Option A (recommended by the review): `Unit` is final**, recorded as a mirror difference and not an opt-in item. It is the honest signature: the host's answer comes a message later (K13), so any `Boolean` is a guess. **Option B: `Boolean` as Compose has it.** The guest has to answer at once, so `true` would mean "sent", not "focus moved", and it silently breaks the usual `if (!moveFocus(Next)) clearFocus()`; B is a source break for no screen today (none reads the result) and a silent semantic one for every screen written later. **Ruled 2026-12-23: A, `Unit` is final.** |
| `customActions = listOf(CustomAccessibilityAction(label) { … })`'s `Boolean` result (and the other semantics actions' lambdas: `onClick`, `onLongClick`, `pageUp`, …) | `keliver-compose-core-compose/.../ui/semantics/SemanticsActions.kt` | K13: "the Boolean a guest's lambda returns is DROPPED" (file header; KNOWN_BUGS U54) | yes, and it compiles as Compose does: the lambda still returns a `Boolean` | **not an opt-in and not a type change:** the signature is Compose's, the result is dropped (the host answers `true` to the accessibility service at once), so an action the guest cannot perform must be left out of the block. A semantic difference to list beside the focus rows; the owner may rule on a warning, none is proposed. |
| `DrawScope` (constants only) | `keliver-compose-values/.../drawscope/DrawScope.kt` | "only its constants for now" | yes (a subset of Compose's) | a missing part, not an unfinished declaration: no opt-in needed. **Since replaced by the recorded scope (§45.6)** |
| `HandWrittenRemoteTypes`, `*Members` objects, `RemoteObject`, `RemoteReport`, `RemoteRestore` | `keliver-compose-values/.../remote`, `TextFieldState.kt` | infrastructure; no document calls them unfinished | no (generated and hand-written proxies use them) | **done: `@KeliverGeneratedApi`** on `HandWrittenRemoteTypes`, the `*Members` objects, `RemoteObject` and `RemoteRestore`; the generator's guest and host remote emitters and the stubs that bind a state opt in. **`RemoteReport` stays unmarked:** the schemas' Redwood-generated widget interfaces name it, and Redwood's codegen cannot opt in (a marker there is an ERROR in every group's `widget` module) |
| Every codec, command, reference table and serializer of `keliver-compose-values` (`DpCodec`, `ScrollCommand`, `ColorRefs`, `CompiledPerFrameForm`, the generated `X.Codec`s, …) | `keliver-compose-values` | public without an opt-in; no document names them for a screen | no (Keliver's own modules use them, each with a module opt-in) | **done 2026-12-24: `@KeliverGeneratedApi`**, by the type's name; `WirePlumbingIsMarkedTest` fails on a new unmarked one. **The ten schema property types stay unmarked** (`RemoteReport`, `RemoteObjectWire`, `CallRecordWire`, `PerFrameForm`, … listed in that test), for the reason in the row above: an app with a schema of its own compiles the generated widget interfaces that name them |
| `PagerDefaults.BeyondViewportPageCount`; six `*Defaults` constants as ERROR stubs; platform styles as empty mirrors | KNOWN_BUGS U58, U60 | open, recorded | compile error or documented difference | not a declaration without an opt-in; P2 and P3 rule on them |
| `KeliverNavKind.simple` "at most 100 ms of guest work, provisional" | `keliver-nav` | provisional number | already `@ExperimentalKeliverNavKindApi` | none |

**What an app author must write that Compose does not have:** nothing new from this item. Today the Keliver-only calls above that a screen can reach are `TextFieldState`'s interim members
(`selectionStart`, `selectionEnd`, `selectCharsIn(Int, Int)`, the two-`Int` constructor: no opt-in yet, 45.2 replaces them); each opts in at the use site once marked
(`@OptIn(KeliverExperimentalApi::class)`), which is per screen and optional. What this PR marked `@KeliverGeneratedApi` is not reachable from a screen by design (an ERROR without the opt-in, which only
generated code and the host use). The focus rows are Compose mirrors with a different return type (a screen that uses the result does not compile, loudly), not additions: the owner ruled that `Unit` is final (2026-12-23).

### 45.5 One guest class per Compose type: the sweep, `AnnotatedString`, and what is left (`feat/one-class-per-type`)

PR #570's review found that the guest had two `AnnotatedString` classes. The question was asked of every Compose type.

**The sweep.** `GuestTypeDuplicatesTest` (keliver-compose-generator) reads the sources of every guest module (`keliver-compose-*` that is not schema, widget, modifiers, host or protocol code,
and keliver-nav), keys each top-level declaration by its Compose name (`dev.keliver.compose.ui.text.X` and `dev.keliver.calls.compose.ui.text.X` are `compose.ui.text.X`) and lists each Compose
type that has a class in the calls module (a call record: the host replays it) AND a class in a `dev.keliver.compose` package (a hand-written class, a generated `*Defaults` value, an error
stub), or a class in two guest modules. A call record behind a typealias in the guest's package is ONE class (the alias is how a screen names it) and is not a duplicate. The test FAILS on a
type that is not in `keliver-compose-generator/guest-type-duplicates.txt` (today's list, one line per type with the family of the other class), and on a line whose type stopped being a
duplicate; its input is declared in build.gradle, so a cached pass cannot outlive a source change. Done from the sources, not from the API dumps: the stubs are `@KeliverErrorStub` and are outside
the dumps. The sweep found **193** Compose types with two or more guest classes; **16 are one class now (`AnnotatedString` and 15 aliases), 177 are listed** (81 stub, 85 values, 10 core-compose, 1 overlays; since §55 `DisplayMode` is a values class, not a stub: 80 and 86). (`fun interface` counts as an interface: it added `Easing`.) Since §52 `AlignmentLine` and `HorizontalAlignmentLine` are aliases too, so two stubs fewer are listed.
A second pass in the same test reads top-level and extension FUNCTIONS: `guest-function-gaps.txt` lists the 38 lower-case functions declared in `dev.keliver.calls.compose.…` that the guest's own package has no working function of the same name for
(none, or only an ERROR stub): `drawText`, `inset`, `translate`, `rotate`, `rotateRad`, `scale`, `clipRect`, `clipPath`, `withTransform`, `draw`, `drawIntoCanvas`, `addSvg`, `addOutline`, `reverse`, `copy`, `lerp`, `ripple`, … The test fails on a function not in the file and on a listed one that now resolves, so U77's import half is guarded.

| Family (the other class) | Types | What a screen written with Compose's imports gets | Where the call record reaches a screen's signature | Compiles? | After the freeze |
|---|---|---|---|---|---|
| **ONE class by adoption** (hand-written class, the generator uses it for the calls) | `TextRange`, `TextFieldValue` (45.2), **`AnnotatedString`** (this item) | the one class | none: the record class is gone | yes | done |
| **ONE class by alias** (the stub is gone, the call record is named by Compose's name) | `ContentDataType`, `CollectionInfo`, `CollectionItemInfo`, `InputTextSuggestionState`, `LiveRegionMode`, `ProgressBarRangeInfo`, `ClipOp`, `CompositingStrategy`, `LayerOutsets`, `PaintingStyle`, `PathOperation`, `PointMode`, `TransformOrigin`, `VertexMode` (+ the 12 aliased before; `PathFillType` was one until §54; `Matrix`, `RenderEffect`, `BlurEffect` and `OffsetEffect` since §60) | the alias | the semantics, graphicsLayer and draw members take them | yes (`semantics { liveRegion = LiveRegionMode.Polite }`, `transformOrigin = TransformOrigin(0.5f, 0f)` did not) | done |
| **stub** (81): an ERROR stub beside the call record | `Path`, `PathEffect`, `RenderEffect`, `BlurEffect`, `OffsetEffect`, `Shader`, `Matrix`, `ColorMatrix`, `GraphicsLayerScope`, the `Flex*`/`Grid*` layout family, `Constraints`, `DpOffset`/`DpSize`/`DpRect`/`IntRect`/`Velocity`, `Float*Spec`, `DragHandle*`, … (the list file has all) | a compile error that says why (a stub is `@Deprecated(ERROR)` with the reason) | `Path`, `PathEffect`, `RenderEffect`, `Matrix`, `GraphicsLayerScope` are in the draw and graphicsLayer members; the rest are only in call-record signatures | **no** for a screen that names one of these | **additive**: an alias replaces the stub (config, as the 15 above); a stub is outside the dumps, so nothing that compiles changes. (Exception: a stub that is a PROPERTY type or a parameter of a defaulted member follows the rule of the values row.) |
| **values** (84, and `PathFillType` since §54: an icon's paths hold it, and `Path.fillType` takes that class and records its call, as `StrokeCap` does; it costs a record class no screen meets): a real class in keliver-compose-values beside the call record | `Brush`, `ColorFilter`, `BlendMode`, `Shape` (+ `RoundedCornerShape`, `CutCornerShape`, `CornerSize`), `DrawStyle`, `Stroke`, `StrokeCap`, `TextStyle`, `TextOverflow`, `SpanStyle`, `ParagraphStyle`, `Alignment`, `ContentScale`, the 23 `*Colors`/`*Elevation`, `ColorScheme`, `Typography`, `Shapes`, `IntOffset`, `IntSize`, the text `style/` and `font/` families, the animation specs, `DrawScope` (a constants-only placeholder) | the values class, which the widget parameters take | **`DrawScope`'s members** (`drawRect(brush: calls.Brush, style: calls.DrawStyle, colorFilter, blendMode)`, `drawText(style: calls.TextStyle, overflow)`), `graphicsLayer`'s `shape`, `blendMode`, `colorFilter`, and `semantics { shape }`; nothing else (the `*Colors` and the rest are in call-record signatures only) | yes for a widget parameter; **no** for `drawRect(brush = Brush.verticalGradient(…))`, `drawRect(style = Stroke(2f))`, `semantics { shape = RoundedCornerShape(8.dp) }`, and for `fun DrawScope.helper()` called inside a `drawBehind {}` | **a break if the member types change after the freeze, and NOT additive as "added overloads"**: see "Why added overloads are wrong" below. **DECIDED (maintainer, 2026-12-23): the members take the values classes BEFORE the freeze. Done: §45.6** |
| **core-compose** (9): a real hand-written class in core-compose (`Indication` is the values module's since §46) | `FlowRowOverflow`, `FlowColumnOverflow`, `WindowInsets`, `KeyboardActions`, `TextAutoSize`, `DrawerValue`, `SnackbarResult`, `SwipeToDismissBoxValue`, `WideNavigationRailValue` | the core class, which the widget parameters take | none | yes | harmless: no signature takes the record; the record class stays public API (see "what to decide") |
| **overlays** (1) | `SheetValue` | the overlays module's class | none | yes | as above |

**Done here (no wire, no lock change; the values lock stays at level 3, the host's replay is unchanged):**

1. **`AnnotatedString` is one class.** The hand-written class (with `LinkAnnotation`, `Builder`, `buildAnnotatedString`, `withStyle`) moved from keliver-compose-core-compose to keliver-compose-values, which the
   generated calls can see (a file move: the package and the names are unchanged; `INLINE_CONTENT_TAG` moved with it, same package; the three members core-compose reached by `internal` are now
   `@KeliverGeneratedApi`: `hasAnnotations()`, `inlineOccurrences()`, `InlineOccurrence`). `ADOPTED_GUEST_TYPES` names it: the call-record class and its 495–500 producers are gone from the guest (the host's
   replay keeps them), and everything that took the record takes the class: `semantics { text = … }`, `editableText`, `inputText`, `textSubstitution`, `setText`/`insertTextAtCursor`/`onAutofillText`/`setTextSubstitution`
   (their lambdas hand the screen the class), `TransformedText`, the `input/` commands and the recorded `drawText`. **A plain text crosses as call 495**, as the record did. **An annotated text (spans, paragraph styles,
   links, string annotations) is refused with an `IllegalArgumentException` at the call that sets it**: no call carries it (495 takes the text only, 499 and 500 take one whole-text style of the RECORD's `SpanStyle`,
   a different class from the guest's), and a `Text` widget's own parameter is the form that carries it (`AnnotatedStringWire`). Costed, not done: 500 for a text with exactly one whole-range span (and 499 for one
   paragraph style) needs a values `SpanStyle` to record `SpanStyle` converter (0.5 day); annotated text in a semantics property needs a new call or a wire field (a lock change). Tests:
   `SemanticsAnnotatedStringTest` (a semantics text written with the screen's `AnnotatedString` and `buildAnnotatedString` crosses as 941 with 495; every property that takes it takes the class; annotated text is refused).
2. **Fifteen call-record types a semantics or graphicsLayer block sets are named by Compose's name** (`values.json` `widgetAliases`: the error stub in `dev.keliver.compose.ui.semantics` or `.graphics` is replaced by
   a typealias of the record and its constructors and constants; the group run reads the aliases and writes no stub). `GraphicsLayerTypeNamesTest`, `SemanticsAnnotatedStringTest`.
3. **The sweep test and its list** (above).

**What was left here, with its cost** (each row says where it was done; the descriptions are of the state before that):

| Item | Cost | Before the freeze? |
|---|---|---|
| **`DrawScope` is two types**: `dev.keliver.compose.ui.graphics.drawscope.DrawScope` (values; an empty interface with `DefaultFilterQuality`) and the recorded scope `dev.keliver.calls.compose.ui.graphics.drawscope.DrawScope` that `Canvas {}`, `drawBehind {}` and `drawWithContent {}` give. A screen's `fun DrawScope.helper()` (Compose's import) takes the placeholder and cannot be called inside a block. To fix: remove the placeholder, give the generated scope interface a companion with the constants the generator copies (`DefaultFilterQuality`, used by the coil group's defaults), and write the scope's typealias with `apiPackage` | 0.5 to 1 day (a generator feature: a scope's companion constants; coil's regenerated defaults) | **yes**: removing a public class of keliver-compose-values after the freeze breaks; the alias cannot be added while the class is there. **DECIDED: one type before the freeze**, built on `feat/drawing-compose-types` (plan: the generator gives the recorded scope a companion with `DefaultFilterQuality`, the coil group is regenerated, the values placeholder is deleted, a typealias in `dev.keliver.compose.ui.graphics.drawscope` names the recorded scope, `ContentDrawScope` the same; then the extension functions are copied to `dev.keliver.compose.…`). **Done: §45.6** |
| **The scope's extension functions live in `dev.keliver.calls.…`**: `DrawScope.inset/translate/rotate/rotateRad/scale/clipRect/clipPath/withTransform/draw/drawText`, `DrawTransform.inset/rotateRad/scale`, `Path.addSvg/addOutline/reverse/copy/…`. A screen with Compose's imports (`androidx.compose.ui.text.drawText`, `androidx.compose.ui.graphics.drawscope.inset`, rewritten to `dev.keliver.compose.…`) does not resolve them; `DrawnShellSample` imports `dev.keliver.calls.compose.ui.text.drawText` by hand. **This is a Keliver-only spelling a screen must write today** (an import). To fix: `apiPackage` for `DrawScope`, `DrawTransform`, `ContentDrawScope`, `GraphicsLayerScope` and `Path` (as semantics has since MS4-45); the calls-package copies stay | 0.5 day after the `DrawScope` item | additive (new declarations in `dev.keliver.compose.…`), but the calls-package functions stay public API for ever: **Done: §45.6, the functions are in `dev.keliver.compose.…`** |
| **Draw and layer members take the call records** (`Brush`, `ColorFilter`, `BlendMode`, `DrawStyle`/`Stroke`, `StrokeCap`, `Shape`, `TextStyle`, `TextOverflow`) where the screen has the values classes: `drawRect(brush = Brush.verticalGradient(…))`, `style = Stroke(2f)`, `graphicsLayer { shape = RoundedCornerShape(8.dp) }`, `semantics { shape = … }` do not compile. The route is the one `TextRange` took: `ADOPTED_GUEST_TYPES` plus an encoder per class (values class to the record's JSON: `ColorFilter`, `BlendMode`, `StrokeCap`, `DrawStyle` are small; `Shape` with `CornerSize` 0.5 day; `Brush` with its gradients and `TileMode` about 1 day; `TextStyle` is a 25-field converter, about 1 day) | about 1.5 to 2 days if gradients and `TextStyle` are refused loudly for now (as annotated text is); 3 to 4 for the complete encoders | **yes. DECIDED: the members take the values classes through `ADOPTED_GUEST_TYPES`, before the freeze** (a value with no encoder yet is refused with an exception at the call, as `AnnotatedString` is). NOT "additive as added overloads": see below. **Done: §45.6** |
| **81 stubs** whose Compose name a screen cannot use: `Path`, `PathEffect`, `RenderEffect`, `Matrix`, `GraphicsLayerScope` are the ones a draw or layer block reaches | `widgetAliases` per type: minutes each for a type whose constructors forward; `Path` is a builder scope (the `apiPackage` item) | no: an alias replaces a stub, which is outside the dumps |
| **The call-record classes are public API of keliver-compose-calls for all 177**, though only the members above reach a screen | marking the classes that appear in NO signature a screen can reach with an opt-in marker (the generator emits it): about 0.5 day with the test below | **yes, recommended, with a caveat (below)**: without a marker, adopting or hiding one later is an API break. **Built: the record classes carry `@KeliverGeneratedApi`** |

**The opt-in marker is NOT free for every class (caveat, review of #572).** Kotlin requires the opt-in for any function whose parameter, return or receiver type carries the marker, and it sees through typealiases. If `calls.DrawStyle`, `calls.BlendMode` and the like were marked, `drawCircle(Color.Red)` and `drawText("x")` (which take them as defaulted parameters) would need an opt-in in every screen. So **the marker goes only on the record classes that appear in no signature a screen can reach**. The exempt set (unmarked): the types in recorded-scope members (`DrawScope`, `DrawTransform`, `GraphicsLayerScope`, `Path` members), in semantics properties, and the alias targets. The generator works the exempt set out from the schema. Planned test: `Canvas { drawCircle(Color.Red) }` and `drawText("x")` compile WITHOUT the opt-in. The marker does **not** make the U77 repairs free: the exempt classes are exactly the ones those repairs change. Related and cheap: the ERROR readers on records (`pivotFractionX: Nothing`) are in the dumps, and making one readable later would change a dumped getter; marking them `@KeliverErrorStub` takes them out of the dumps.

**Why "added overloads" is wrong (found by the review of #572).**
1. *Ambiguity.* The colour-first members have defaulted record parameters: `drawCircle(color, …, style: DrawStyle? = null, blendMode: BlendMode? = null)`. Add a values-typed overload and `drawCircle(Color.Red)`, `drawRect(Color.Red)` and a call with `style = null` fit BOTH candidates using only defaults. Kotlin has no tie-break for that, so the commonest calls that compile today would stop compiling.
2. *Properties cannot be overloaded.* `GraphicsLayerScope.shape`, `blendMode`, `colorFilter`, `renderEffect` and `SemanticsPropertyReceiver.shape` have one type each. Changing it later breaks source; on the JVM the getter's signature changes; the klib signature leaves the property type out, so an old caller links and then fails at runtime.
3. *The route if it were done later:* add a values-typed member and mark the record one `@Deprecated(level = HIDDEN)`. That is safe for linking and for screens written with Compose's imports; it breaks only code that names a record type. That route is part of the freeze contract for any member left on a record type; the decided fix above makes it unnecessary for the draw, layer and semantics members.

What is safe either way: an app that is already built (the bundle carries its own copy of the library, and the wire does not change); and the overloads' signatures cannot collide (the record classes are ordinary classes; the values `BlendMode` and `StrokeCap` are value classes with mangled names).

**What an app author must write that Compose does not have (this item): nothing.** `AnnotatedString` and the fifteen alias types are Compose's names. **Today's Keliver-only spelling that this sweep found**
(not opt-in, not new, listed in the table above): the `dev.keliver.calls.…` imports of the draw scope's extension functions (`drawText`, `inset`, `translate`, `rotate`, `scale`, `clipRect`, `clipPath`,
`withTransform`) and of the call records themselves, and the refusal of annotated text in a semantics property or a recorded `drawText` (a screen builds the annotated string for a `Text` widget instead).
(The same refusal of a styled `VisualTransformation.filter` result is gone since §59: `TransformedText` is a values class and its text keeps its spans.)
The first two go away with the `feat/drawing-compose-types` work that is decided (one `DrawScope`, the scope's functions in `dev.keliver.compose.…`, the members taking the values classes); the opt-in marker adds no spelling to a screen
if its exempt set is right (test above). No item of this section is opt-in per screen; every one is today's gap, not an addition.

### 45.6 Drawing, layers and semantics take Compose's own types (`feat/drawing-compose-types`, KNOWN_BUGS U77)

The decided fix of the table in 45.5's "Left" part, built. No wire change and no lock change (the values lock stays at its level; no new tag; the host's replay is untouched), so a bundle built before this change still replays (the goldens).

1. **`DrawScope` is one type.** The empty values placeholder (`dev.keliver.compose.ui.graphics.drawscope.DrawScope`) is deleted. `values.json` marks `DrawScope`, `ContentDrawScope` and `DrawTransform` `apiPackage` (as `SemanticsPropertyReceiver` has been since MS4-45): the scope's interface and recorder stay in `dev.keliver.calls.…`, a typealias of each is in `dev.keliver.compose.ui.graphics.drawscope`, and the scope's extension functions are written in the widget API's package
   (`dev.keliver.compose.ui.graphics.drawscope.inset/translate/rotate/rotateRad/scale/clipRect/clipPath/withTransform/draw`, `DrawTransform.inset/rotateRad/scale`, `dev.keliver.compose.ui.text.drawText`), where Compose's imports are rewritten to look. The generated interface carries Compose's companion constants through a new
   `ScopeConfig.companionConstants` (`DefaultFilterQuality`, `DefaultBlendMode`); an import cannot go through an alias, so the coil group's copied default imports the interface (`mirrorFq`). A screen's `fun DrawScope.helper()` is now the recorded scope and is called inside `drawBehind {}`, `Canvas {}` and `drawWithContent {}`.
2. **The members take the classes a screen gets** (`SCOPE_VALUE_TYPES` in `RecordedScopeEmit.kt`, the scope-member counterpart of `ADOPTED_GUEST_TYPES`): `Brush` (solid colour and the five gradient families, with or without stops, any `TileMode`), `ColorFilter` (tint), `BlendMode`, `Shape` (`RectangleShape`, `RoundedCornerShape`, `CutCornerShape`, `CircleShape`), `StrokeCap`, `StrokeJoin`, `DrawStyle` (`Stroke`, `Fill`),
   `TextStyle` and `TextOverflow`, in the draw members, `GraphicsLayerScope`'s `shape`, `blendMode` and `colorFilter`, and `semantics { shape }`. The generated code calls `dev.keliver.calls.runtime.<type>Wire(value)` (`ScopeValueWire.kt`, hand-written, one function per type), which builds the record by the producers the call records already have and sends the record's JSON: the same call, so the same lock tag and the same host decode. The record classes stay public in `dev.keliver.calls.…` (nothing a screen can name).
   Compose's default `style = Fill` has no call and is left out of the command, as when it is not passed (`ScopeValueType.omitWhen`).
   **Refused at the call, with an `IllegalArgumentException` that names the value and why (never dropped from the drawing):** a theme shape on a host that sent no theme snapshot with it (with the snapshot a theme shape is built, see "Review of #573" below), a dash `PathEffect` (no call carries a `FloatArray`; corner and chain cross), a theme text style (`MaterialTheme.typography.x`), a `TextStyle` that sets `fontFamily`, `fontSynthesis`, `fontFeatureSettings`, `baselineShift`, `textGeometricTransform`, `localeList`, `shadow`, `drawStyle`, `textDirection`, `textIndent`, `platformStyle`, `lineHeightStyle`, `lineBreak`, `hyphens` or `textMotion` (the recorded `TextStyle(...)` call carries colour or brush, alpha, `fontSize`, `fontWeight`, `fontStyle`, `letterSpacing`, `background`, `textDecoration`, `textAlign` and `lineHeight`),
   `TextOverflow.Visible` and `StartEllipsis`, and a shape or brush of a kind no call has. Each is a limit of the recorded calls, not of the classes; lifting one is a new call (a lock change), so it is a post-freeze addition, never a break.
   **Since 0.5.1 a text style's fields and a theme text style cross** (KNOWN_BUGS U95), with no new call: the values they need had calls already, and a registered font's name, a `LineHeightStyle`'s parts and the name of a style of the host's (a theme style, or `LocalTextStyle` with its `up`) stand beside the arguments of calls 0.5.0 knows. The arguments also have the numbers the guest only knows (from the theme snapshot, Material's own typography or `SlotTextStyles`), because 0.5.0 has nothing else to draw with; `known` names those. The host merges the arguments that are not in `known` over its own style at the drawing's place (`ReplayTextResources`, provided around each replay), which is what a `Text` with the style draws.
3. **`Modifier.graphicsLayer(alpha = …, rotationZ = …, shape = …, clip = …)`**, Compose's parameter form, is written (the block form with a setter for each value that is not Compose's default). `renderEffect` and `outsets` are not in it (their classes do not cross): the block form takes them as before, and the form with them stays an ERROR stub.
4. **The ERROR readers of the call records** (`pivotFractionX: Nothing` and the like) are `@KeliverErrorStub`: outside the dumps, so making one readable later does not change a dumped getter.

**What stays a record type, and why that is safe.** `GraphicsLayerScope.renderEffect` has no values class and no screen can build the record (its Compose name is an ERROR stub). A later alias of the stub to the record (`widgetAliases`, as the fifteen in 45.5) makes Compose's name the record class: the property's type does not change, so no screen and no dump breaks. It is the one place the owner's decision (45.5) leaves open, and it needs none before the freeze. **`PathEffect` is not in this group any more** (review of #573, B2, below).

**Review of #573 (decided by the maintainer; each is a commit).**
1. **`drawRoundRect` takes the screen's `CornerRadius`** (all four forms): `androidx.compose.ui.geometry.CornerRadius` is Compose's own class in the guest (as `Offset` and `Size`), converted by `cornerRadiusWire` to the record's `CornerRadius(packedValue)` (the two floats' bits, x high, as Compose packs them). Same-source: `DrawingPanel` has a `drawRoundRect(…, cornerRadius = CornerRadius(6f))` line; `RecordedScopeTest.drawRoundRectTakesComposesCornerRadius` compares all four forms (colour and brush, filled and stroked, a round and an elliptical radius) with Compose, 0 pixels.
2. **`PathEffect` is ONE class, in keliver-compose-values, with Compose's API**: `cornerPathEffect`, `dashPathEffect` (an even count of at least two intervals, as Compose requires) and `chainPathEffect`; `stampedPathEffect` is an ERROR stub (its stamp is a `Path`). `Stroke(width, miter, cap, join, pathEffect)` as in Compose, and the draw members' `pathEffect` take it. The values class sits beside the call record (a family `values` in `guest-type-duplicates.txt`), so the dependency problem of the review (calls depends on values, not the other way) does not arise. **Corner and chain cross** as the calls 419 and 418 the host already replays (`RecordedScopeTest.pathEffectsOfComposesApi`: `Stroke(pathEffect = …)` on a rect and a path, a chain on a line, 0 pixels against Compose). **A dash does not cross** (the call records have no form for a `FloatArray`; a new call is a lock change, so not in this item): a draw or layer block that carries one is refused at the call with a message that says so, never drawn without the dashes. A dash inside a text style's `drawStyle` is refused too (its wire form has no slot).
3. **`drawText` without a `TextMeasurer` is `@KeliverExperimentalApi`.** Compose has no such overload (its `drawText` always takes a `TextMeasurer`, which is an ERROR stub in the guest), so the one the guest has is Keliver's own: opt-in per screen, as everything extra. The generator marks every recorded function whose Compose form takes a host-supplied parameter. The earlier claim "`drawText("x")` from Compose's import" was wrong: it needs `@OptIn(KeliverExperimentalApi::class)`; `drawText(textMeasurer, …)` stays an error stub (the item "drawText with a measurer", about half a day, is additive).
4. **`MaterialTheme.shapes.x` in a recorded block becomes a rounded shape** with the snapshot's corner sizes (`ShapeReference.themeCorners()`, a state read: the block is recorded again when the theme changes, `DrawingThemeShapeTest`). The snapshot holds only rounded shapes, so the conversion is exact. Refused only on a host without the snapshot (or a shape that has no entry). **A theme text style stays refused**: the snapshot has the size, line height, letter spacing and weight but not the font, so a guest would draw an app's own font in the default one.
5. **An exception that a CONVERSION throws in a draw or layer block.** The recorded call's arguments are built by `recordConverted`, which catches only the conversion (a value no call can carry): with the per-frame probe's rule and its way to know the build type (`perFrameDebugHost()`: the host declares `keliver.animationAudit@1`), **a debug build throws it** where the value was passed (the composition fails, the message names the value), **a release build reports it once** (`AnimationMismatches`, once per message) **and leaves out that command only**; the rest of the block is drawn (`RecordedScopeTest.aFailedConversionIsThrownInDebugAndLeftOutInRelease`, with an injected sink). An app's own exception is outside the conversion and passes as before. In a unit test or a host replay no policy is set and the exception is rethrown.
6. **Optional items done:** the JSON of a cap, a join and a blend mode is made once; the last brush and the last stroke are kept by identity (`theSameValueIsConvertedOnce`); the three remaining ERROR stubs (`drawIntoCanvas`, `draw`, `drawText(textLayoutResult…)`) are `@KeliverErrorStub`.

**Proof.** `RecordedScopeTest` (calls-composeui): 5 new tests, each recorded in the guest and replayed against Compose drawing the same source on the same host, 0 differing pixels: strokes (width, miter, cap, join), `Fill`, lines with caps, a vertical gradient, gradients with stops, radial and solid brushes, a colour filter with a blend mode, text with a style and `TextOverflow.Ellipsis`, `graphicsLayer { shape = CircleShape; clip = true; colorFilter; blendMode }`; and the refusals above.
`DrawingTypesTest` (core-composeui sameSourceTest): `drawingtypes/guest/DrawingPanel.kt` and `drawingtypes/native/DrawingPanel.kt` differ in their imports only and hold every line of the review (`drawCircle(Color.Red, style = Stroke(4f))`, `drawLine(…, cap = StrokeCap.Round)`, `drawRect(brush = Brush.linearGradient(…))`, `blendMode = BlendMode.SrcIn`, `graphicsLayer { shape = CircleShape }` and the parameter form, a `fun DrawScope.helper()` called in `drawBehind`, `inset`, `translate`, `rotate`, `withTransform`): 0 differing pixels. Google's samples: the guest copy's rewrite keeps `androidx.compose.ui.geometry.` (the guest's draw scope takes Compose's own `Offset` and `Size`), which makes
`foundation/CanvasSample` compile in the guest, render and match (the manifest and report are promoted; the other drawing samples fail for names outside this item: `Modifier.border(brush)`, `drawWithCache`, `Modifier.scale(x, y)`, `ImageBitmap`, `Painter`).

**The opt-in marker (review C): built; the record classes carry `@KeliverGeneratedApi`.** A throwaway compile (a `@RequiresOptIn(ERROR)` class used as a defaulted parameter type, the function called without passing it, also through a typealias) is an error at every call: Kotlin does require the opt-in for a function whose signature carries the marker. So the marker goes only on record classes that appear in no signature a screen can reach, and the exempt set is the types of the recorded members, the semantics properties and the alias targets (45.5). After this item that set is small
(`PathFillType`, `ClipOp`, `TransformOrigin`, `CompositingStrategy`, `LayerOutsets`, `PaintingStyle`, `PointMode`, `VertexMode`, `PathOperation`, `RenderEffect`, `TileMode` and the `Path` builder's types; `PathEffect` is a values class now, review item 2 above), the rest of the 177 records (`Brush`, `BlendMode`, `DrawStyle`, `TextStyle`, … which no signature carries now) carry it (the generator computes the exempt set from the emitted members, a `@file:OptIn` on the generated calls files, the module-wide opt-in for the host and core-compose code that names records, the test that `Canvas { drawCircle(Color.Red) }` and `drawText("x")` compile without it).

**What an app author must write that Compose does not have (this item):** one opt-in, per screen: `@OptIn(KeliverExperimentalApi::class)` on a screen that calls the measurer-less `drawText` (item 3). Nothing else: a screen's other drawing, layer and semantics lines are Compose's, with its imports changed. Every limit above is a refusal at runtime (a debug build throws, a release build leaves out that one command and reports it once) or a compile error that names the reason; none is an addition.

### 45.7 Gradients on ordinary elements, `Modifier.scale(x, y)` and `Path` (`feat/brush-modifiers`, KNOWN_BUGS U77)

Built before the freeze because a host must know a call to replay it: what is on the wire in 0.5.0 works on every 0.5 host; what comes later needs a new store release of every app. **A lock change: core level 31 to 32, gatea level 7** (the modifiers are shared); each new entry is `since` 32, and a host below 32 refuses a bundle that uses one (the level gate, as for every entry).

1. **`Modifier.background(brush: Brush, shape: Shape = RectangleShape, alpha: Float = 1f)`** (`GenBackground2`, modifier tag 73). `brush` is a `StyleToken`: its JSON is the one `Brush` already has (solid, linear, horizontal, vertical, radial and sweep gradients, with or without stops, any `TileMode`), and it may carry a **theme reference**, so a gradient of `MaterialTheme.colorScheme.primary` resolves against the host's theme as a `Color` does, never as a fixed colour.
2. **`Modifier.border(width: Dp, brush: Brush, shape: Shape)`** (tag 74) and **`Modifier.border(border: BorderStroke, shape: Shape)`** with a brush: `BorderStroke(width, brush)` is Compose's constructor: the values class carries the brush, and a gradient border adds `"b":<brush>` to the border's JSON (a solid-colour `BorderStroke`, including `BorderStroke(width, SolidColor(c))`, sends the bytes it always sent). **Caveat:** the existing entry `border(border, shape)` is `since` 1, so the level gate does not see a gradient inside its value; a host built before this change would ignore `"b"` and draw no border. No such host exists (0.5.0 is not released, and the locks are free until the freeze); after the freeze this would have needed a new entry.
3. **`Modifier.scale(scaleX: Float, scaleY: Float)`** (tag 75), next to `scale(scale)`.
4. **`Path` is Compose's name** (`values.json`: the `Path` scope is `apiPackage`): the typealias and the `Path()` function are in `dev.keliver.compose.ui.graphics`, the error stub is gone, and the `Path` extension functions (`addSvg`, `addOutline`, `reverse`, `copy`, …) resolve from Compose's imports; `drawPath(Path().apply { moveTo(…); lineTo(…); close() }, …)` compiles. No wire change.
5. **`BasicTextField(cursorBrush = …)`** crosses as a side effect of the brush being a `StyleToken` (wire entry `cursorBrush`, level 32; it was an error stub before).
- **Older bundles replay**: no existing entry changed; the new fields all have defaults or are new entries. **Refused loudly** (never dropped): a brush whose JSON a host cannot decode is the host's existing decode error, as for `Text`'s `brush`.
- **Proof.** `BrushModifiersTest` (core-composeui sameSourceTest; `brushmodifiers/guest/BrushPanel.kt` and `native/BrushPanel.kt` differ in their imports only; the guest is provided `recordedDraw@1` as a real host declares it): linear, horizontal and vertical gradients with stops, radial (centre, radius, `TileMode.Mirror`), sweep, solid `SolidColor`, `TileMode.Repeated`, alpha, `RoundedCornerShape`/`CircleShape`, borders of width 2 to 5 dp, `scale(0.5f, 1f)` and `scale(scaleX, scaleY)`, a theme colour inside a gradient, and a `Path()` triangle drawn with a colour and with a gradient: **0 differing pixels**.
- **What an app author must write that Compose does not have: nothing.** Every line is Compose's, with its imports changed.

**Review of #576 (decided by the maintainer; each is a commit).**
1. **A theme colour in a recorded draw, layer or semantics call is resolved in the guest** (blocking 3; the bug was on main before this item: the guest sent `{"ref":…}` and the host's draw-phase `decodeColor` refuses a reference, so `drawRect(cs.primary)` threw in the host's draw pass). `ScopeValueWire.resolved` reads the theme snapshot (`Color.themeArgbOrNull()`, a state read, so the block is recorded again when the theme changes: `ThemeDrawTest`, 0 differing pixels against Compose before and after a colour-scheme change, for a colour, `.copy(alpha)`, gradients with and without stops, a tint, a stroke, a line, a path) in every colour the recorded members take (the scope members' `Color` arguments, a `Brush`'s colours, a `ColorFilter`, a `TextStyle`'s colour and background, the layer's shadow colours). The reference's alpha replaces the theme colour's own when it is not 1, as the host's `Color.toCompose` does. **The brush cache keeps no brush that holds a reference** (a cache hit would skip the state read). A name the snapshot lacks (a `*Defaults` colour) is refused at the call, never drawn transparent. A modifier's colour is unchanged: the host resolves it in composition. **`LocalContentColor.current` is the exception:** it is the colour where the widget is, which the guest's snapshot does not know, so the guest sends the reference and the host resolves it from the content colour that the draw, layer or semantics modifier reads in composition (`ReplayContentColor`; an alpha copy replaces the colour's own alpha). **One difference from Compose** (modifier colours have it too): a colour read outside a `Button` (or another container that provides a content colour) but used in a modifier on an element drawn inside it takes the container's colour, where Compose keeps the colour read outside.
   **The host never throws on a recorded command it cannot decode** (the same bug class from the host's side): every replay loop (`replayDrawScope`, the content, layer and semantics scopes, `Path` and `DrawTransform`, nested blocks included) runs a command through `ScopeReplayMismatches.guarded`: a command that throws is left out and reported once per scope, tag and kind of exception, the rest is drawn; only a command whose recorded text cannot be read is remembered and not tried again, while a failure of the drawing itself (an inset too large for this size, an exception inside `drawContent()`) is tried again on the next frame (`RecordedScopeRetryTest`) (`RecordedScopeTest.aCommandTheHostCannotDecodeIsLeftOutAndReportedNeverThrown`: a reference, a wrong shape and a missing argument, at the top level and in a nested block). The other decodes of recorded text that ran outside a guarded path, now closed: `parseBlock` (the block text of a draw, layer or semantics modifier, in composition; not an array is "no recording", reported once) and `hostFling` (a draggable's `fling` text). Already guarded: call records (`replayAs`), the reveal texts, `parseActions`, the content transform. Not a host path: `GenericEmit`'s spike replay (the prototype).
2. **Gate A has the converter** (blocking 1): `K_BorderStroke.toCompose()` in `keliver-compose-gatea-composeui` draws the brush (it drew `Color.Unspecified`: no border and no report), and the brush modifiers have their `Brush` conversion there (the file did not compile on the branch without it: `GenBackground2`/`GenBorder3` called one that Gate A did not have). `GradientBorders` (same-source sample; `Button`, `OutlinedButton`, `Card` and `Surface` with `border = BorderStroke(w, brush)`, and `background(brush, shape)` + `border(w, brush, shape)`): 0 differing pixels. `keliver-compose-gatea-compose` depends on `keliver-compose-calls` (its coil group's generated import names a recorded scope's constant since 45.6; it did not compile).
3. **`BorderStroke.copy` is Compose's** (blocking 2): the one form `copy(width = this.width, brush = this.brush)`; `stroke.copy(width = 4.dp)` keeps a gradient (the colour form is gone: Compose has none).
4. **The refusal of a dash `PathEffect` no longer names its numbers** (an animated phase would add a message, and a log line, per frame to `AnimationMismatches`).
5. **The recognizer keeps a `Brush` argument as written** (optional item): a static `Brush.…Gradient(…)` or `SolidColor(…)` (constants, names through a type, calls of types and of `listOf`, `to` pairs) is `{"code":"<source>"}` as a state factory is, spelled back verbatim, not evaluated (the canvas reports it could not read it and draws the modifier without the brush). The modifier binds, so a screen with a gradient is no longer RawCode (the 3 rows of the corpus go: widgets +6, "matches no generated overload" 53 to 50); an argument that names a binding, local or item variable stays RawCode with the reason (`CommonValueTypesIngestTest.aStaticBrushIsKeptAsWrittenAndABoundOneIsNot`: read, spell, byte-for-byte write-back). The canvas draws the gradient: it reads the kept text back into the guest's own `Brush` (`BrushSource`), and reports a text it cannot read. **Not done:** `BorderStroke(w, brush)` as an argument is still not read (its reader is the solid one).
6. **A change to a value's wire format needs a level raise.** `checkAppendOnly` compares the lock's entries and the fields of calls; it does not see the JSON of a value (`BorderStroke`'s `"b"`, a brush's fields). Such a change is invisible to it, so it is a lock level raise by hand (as this item's 31 to 32), and a reviewer checks for it.

**Item 5 of the task: other overloads that are error stubs in `androidx.compose.foundation` and `androidx.compose.ui` (a count of `@Deprecated(ERROR)` modifiers in the generated core API, 2026-12-23; frequency is for an ordinary app).** The `clickable`, `combinedClickable` and `selectable`/`toggleable` rows are built since (§46b); other rows built since say so.

| Overload (stub) | How common | Host change needed? | Cost |
|---|---|---|---|
| `clickable(enabled, onClickLabel, role, interactionSource, onClick)` | very (accessibility `role = Role.Button`, `onClickLabel`) | **role and onClickLabel: yes**, a nullable modifier value is "Gate B" (a new optional field on the click modifier, a lock change); `interactionSource` stays host state | about 1 day for `role` and `onClickLabel` (new fields on the existing entry, default null; the host sets semantics); `interactionSource` stays a refusal |
| `clickable(interactionSource, indication = null, …)` (no ripple) | very (cards, list rows with `indication = null`) | **yes**: `indication = null` is a new field (no ripple); a non-null `Indication` stays a refusal | about 0.5 day with the field above |
| `combinedClickable(onLongClick, onDoubleClick, …)` | common (long press menus) | **yes**: a new modifier with two more events | about 1.5 days (a new modifier entry, a host event path as `clickable`'s) |
| `selectable`/`toggleable`/`triStateToggleable` with `role` or `interactionSource` | common (radio and checkbox rows with `Role.RadioButton`) | **role: yes**, the same field as `clickable`'s | 0.5 day with the `role` work |
| `pointerInput { detectTapGestures … }` and its overloads | common in gesture code | **no for a guest** (per-event on the host, never in the guest); `draggable`/`transformable` cover the usual cases | not a fix: the stub's text points to them |
| `verticalScroll`/`horizontalScroll` with `flingBehavior` or `overscrollEffect` | rare | yes, and it runs per frame on the host | no: a permanent refusal |
| `drawWithCache {}` (`CacheDrawScope`) | uncommon (custom drawing) | **yes**: a recorded scope whose block returns a `DrawResult` | about 1 day (a scope that returns a value) |
| `onVisibilityChanged`/`onFirstVisible` (viewport-bounds overloads) | uncommon | yes (a bounds holder) | not before the freeze |
| `focusable(interactionSource = …)` | rare | yes, the report a click has | built in §46b |
| `layout {}`, `layoutId`, `layoutBounds` | rare in app code (custom layout) | they run per frame on the host | no |
| `paddingFrom`, `paddingFromBaseline`, `alignBy`, `alignByBaseline` | ordinary (a price and its unit) | **built: §52** | none |
| `scrollableArea`, `scrollable2D`, `animateContentSize(finishedListener)` | rare | yes (per-frame or an event) | no |
| `Modifier.Node` family (24 stubs: custom modifier nodes) | rare in app code | not possible in a guest | none |

**What the table decides.** Of the stubs, only the `clickable`/`selectable`/`toggleable` family's **`role`, `onClickLabel` and `indication = null`** is both common in an ordinary app and a pure wire addition (about 2 days in all, including `combinedClickable`'s long press and double tap as a new modifier). They belonged before the freeze for the reason this item gave (a host must know a call to replay it), and are built, with `combinedClickable` (§46b); `drawWithCache` is the next, optional, item (`paddingFromBaseline` is built: §52). Nothing in the table is opt-in per screen or an addition to what a screen writes: each is a compile error today that names the reason.

### 45.8 The platform locals, the snackbar's duration and `Modifier.zIndex` (`feat/platform-locals`)

What is on the wire before 0.5.0 works on every 0.5 host; what comes later needs a new store release of every app. The plan for the ten everyday screens (sign-in, OTP, search, feed, product, chart, settings, chat, checkout, profile) found these three gaps as compile errors; this builds them, and an app's code stays Compose's with the imports changed.

**The platform locals (plan row A2).**

- **What compiles now.** `LocalSoftwareKeyboardController.current?.show()` / `hide()`, `LocalUriHandler.current.openUri(uri)`, `LocalClipboardManager.current.setText(AnnotatedString)`, `LocalClipboard.current.setClipEntry(ClipEntry.withPlainText(text))` (and `setClipEntry(null)`, which clears) and `LocalHapticFeedback.current.performHapticFeedback(HapticFeedbackType.…)` with Compose's thirteen entries (`LongPress`, `TextHandleMove`, `Confirm`, `ContextClick`, `GestureEnd`, `GestureThresholdActivate`, `Reject`, `SegmentFrequentTick`, `SegmentTick`, `ToggleOff`, `ToggleOn`, `VirtualKey`, `KeyboardTap`, with `values()`). Each local is an `object` with a composable `current`, as `LocalFocusManager` (MS4-44) is; the five share one implementation (`PlatformApi`). Before, each was an error stub (`ui/platform/Generated.kt`); the generator drops a stub whose name hand-written guest code declares, so the stubs are gone and the interfaces (`SoftwareKeyboardController`, `UriHandler`, `ClipboardManager`, `Clipboard`, `HapticFeedback`) are the new ones.
- **One command channel, built like the focus manager's.** `ExtraPlatformCommands` (extras modifier tag 522: `commands`, the remote object's wire, and `onReport`, the acknowledgement handle) rides on one widget of each guest composition (one `ChannelScope` per composition holds the platform proxy and the focus manager's; the composition's one watcher, `ChannelHolder.watches`, carries both. No other widget reads the channels' state, because every widget would pay for the read (`docs/GUEST_PROFILE.md`, "The modifier chain's cost")). **Which widget watches.** The host runs a command only while it draws the widget that carries it, so the watcher must not be a list row the user can scroll away. It is the first widget of a pass that runs every widget of the composition: its first pass, where a parent runs before its contents. The watcher does leave in ordinary apps (a loading screen replaced by the content, a login that is popped). No widget takes over by being the next to run: with a channel in use, every generated widget of the composition that takes a modifier runs once more in the next frame and the first of them watches; with none in use nothing runs, and the same happens when a screen next asks for a local, once for that departure. The app's composables above and between those widgets do not run again for this; a lazy list is such a widget, so its content block and the `items(list) { … }` of its loaded rows do. Nothing goes over the wire but the channel's own element. The content of a window (§55) has a watcher of its own for the window's focus manager and keyboard, chosen the same way; it watches the screen's channels too only while no widget outside a window does. The composition's root cannot carry the channels instead of a widget: it has no widget of its own, and adding one would change every screen's tree and wire. Five commands, never awaited (K13: the host answers a message later): `OpenUri`, `SetClipboardText`, `ShowKeyboard`, `HideKeyboard`, `PerformHapticFeedback` (`PlatformRemoteMembers`, `HapticCodes`, in `keliver-compose-values`; the type is `HandWrittenRemoteTypes.PlatformCommands`, 1006). No host feature is declared (`keliver.focus@1` was D2's route for a guest to ask and fall back): the extras level gates it (§33.2), so a host below extras level 9 refuses the bundle, never drops a command.
- **What a host may restrict: links, the keyboard, the clipboard and the haptics, each by providing its own Compose local around the content.** The host runs every command on ITS OWN `LocalUriHandler`, `LocalSoftwareKeyboardController`, `LocalClipboardManager` and `LocalHapticFeedback`, read where the carrying widget is composed (`applyExtraPlatformCommands`, `Platform.kt` in core-composeui). The guest has no way to open a link itself. **Links on the 0.5 line's hosts (Android, embed, iOS):** the templates install a `LocalUriHandler` around the guest, the cached first frame included (KeliverLine.kt, `KeliverUriHandler`). `https`, `http`, `tel`, `mailto` and `sms` open (the list, `KELIVER_LINK_SCHEMES`, is one editable constant); `intent:` and an app's own schemes go to `ExternalLinkPolicy` on Android (iOS has none: refused unless listed); `javascript:`, `file:`, `content:`, `data:`, a link with no valid scheme and anything unknown are refused, logged and the command fails. The 0.4 line's files are unchanged. A host that is not built from these templates restricts by providing its own `LocalUriHandler`, which throws for a link it refuses.
- **In every window.** Compose sets `LocalUriHandler` back to the platform's in a new window (a dialog, sheet, menu, tooltip, popup). The root's handler travels in `LocalKeliverUriHandler` (`KeepRootUriHandler`, keliver-widget-composeui): `ComposeWidgetChildren.Render` takes it at the root and every generated slot (`ScopedChildren.Render`, `RenderSnapshot`) puts it back, so a host cannot forget a window and a new window widget needs nothing. `WindowLinksTest` has one test per window kind and fails on a window widget it does not list. In the templates an app's own `LocalUriHandler` around the content is asked first and only narrows (listed schemes only; `intent:` and unlisted schemes are then refused); a link never opens this app. Android (`BROWSABLE`, no component): an `https` or `http` link that an activity of this app claims goes to the browser (the VIEW of the link with a `CATEGORY_APP_BROWSER` selector; without a browser it is refused and logged), any other claimed link is refused. iOS refuses a scheme of the app's own `CFBundleURLTypes`, and Safari gets the app's universal links. Only a well-formed scheme is logged.
- **A guest's image does not read the device.** The generated image renderers (coil) give Coil no model for `file:`, `jar:`, `content:`, a string with no scheme (Coil reads it as a file path) or a scheme with a `%` (Coil percent-decodes the scheme first, so `fi%6Ce:` is `file:`), so the error painter or nothing is drawn, said once per scheme without the address; `file:///android_asset/` stays. Both platforms; a host that registers its own Coil fetchers for other schemes keeps them. **iOS has no counterpart of `android_asset`:** the app's own bundled files have `file:` addresses, which are refused. To show one, serve it over `https`, or have the host register a Coil fetcher for a scheme of its own (for example `appimage://name`, read from the bundle) and give the screen that address; the fetcher is host code, so it ships in a store release.
- **A failure is reported and never thrown into the host.** `RemoteHost` catches whatever a command throws (a handler that refuses a link, a host with no keyboard controller (Compose's local is null there), an unknown haptic code from a newer guest) and acknowledges it as failed; the guest says so once per composition (`keliver: platform commands: the host could not run the command (…)`) and goes on. Each failure is said once per distinct message, with the command's name, so a haptic that failed does not hide a refused link.
- **Commands wait for a carrier (the focus manager's and the platform commands', one rule).** The carrier is chosen one recomposition after a screen first asks for the local, so the everyday `LaunchedEffect(Unit) { focusRequester.requestFocus(); keyboard?.show() }` sends before any widget carries the channel. The commands wait, in order, and are sent by the first widget that takes it; at most 64 wait per channel, and the one beyond that is dropped and said so; commands held for a screen that is not seen have a bound of 64 of their own, so a hidden screen cannot drop the visible one's. (A `FocusRequester` is bound while the widget that has `Modifier.focusRequester` is composed, so it needs no queue.) A channel with commands waiting stays published after the screen that asked for the local has left, so "haptic, then change the content" keeps it; it is released when the last is acknowledged (`RemoteObject.onDrained`) and when the composition is disposed, dead held commands with it, and no widget carries or observes anything after that.
- **Each command runs once, also when the carrier changes.** The channel objects are not cancelled when their carrier leaves (a `FocusRequester`'s commands still are, MS4-44): the next carrier sends what has not been acknowledged. The host remembers, by the object's id and the command's sequence number, what it has run (`ChannelLedger`), and only acknowledges a command it has seen. The id of a channel carries a random part, so a reloaded guest, whose counter starts again at `r1`, is a new object to the host. A command that was sent is never run twice and one that was not sent is never lost. The one loss left is a whole composition torn down with commands unacknowledged.
- **A screen the user does not see sends nothing.** A screen prepared on touch-down, a kind's prepared or parked shell, a revealed bind before `revealLive` and a screen retained below another hold their commands (haptics, keyboard, link, clipboard, `FocusManager`, and `requestFocus` of a requester on that screen) until they are shown; a cancelled preparation, a disposed entry and a park (the visit ending) drop them. keliver-nav provides `LocalKeliverScreenPresence` (`keliver-compose`, `ExperimentalKeliverBackApi`); where no one does, a screen is seen. The gate is at the guest's send, so "haptic, then navigate" from a visible screen runs. A local read above the navigation stack and passed down is not gated.
- **The order an author can rely on.** Commands of one channel run in the order sent: the five platform locals are one channel, `LocalFocusManager` another, each `FocusRequester` its own. **Between channels there is no order** (`requestFocus(); keyboard?.hide()` may hide first; KNOWN_BUGS U45). Commands of one screen keep their order when held; a held screen's command does not delay a visible screen's.
- **A new argument of an existing command needs a lock entry of its own** (below, the snackbar's duration).
- **Reading is refused, with the reason.** `ClipboardManager.getText()`/`hasText()` and `Clipboard.getClipEntry()` are `@Deprecated(ERROR)` members whose message says the host's answer would come a message after the call (K13) and points to a bridge. `ClipboardManager.getClip`/`setClip` and `nativeClipboard` are not members of the guest's interface, so they do not compile (unresolved reference); `ClipEntry` has no public constructor (only `withPlainText`).
- **Differences from Compose, all loud or listed.** (1) A command is sent, not awaited: `setClipEntry` returns before the host has set the clipboard, `show()` before the keyboard shows. (2) `setText(AnnotatedString)` copies the plain text, not the spans. (3) `LocalSoftwareKeyboardController.current` is `SoftwareKeyboardController?` as Compose's is, but is never null in a guest; a host without one fails the command (above). (4) `HapticFeedbackType` has the thirteen entries above, not a platform-specific one a newer Compose adds (a compile error until it is added with a code). (5) `ClipEntry.withPlainText(text: String)` is **Keliver's own on Android**: compiled against Compose Multiplatform 1.12.2 it exists on iOS (`@ExperimentalComposeUiApi`) and wasm, and is unresolved on Android and the desktop, so it is not common Compose code. It is a member of `ClipEntry.Companion` (no import of its own) marked `@KeliverExperimentalApi`; the host sets the text through `LocalClipboardManager`, which every target has, and `clipboardManager.setText(AnnotatedString(text))` is the call that compiles everywhere. (6) The guest's `LocalUriHandler` is read-only: `CompositionLocalProvider(LocalUriHandler provides …)`, which Compose allows, is a compile error whose message says why (the link opens on the host's handler; restrict or replace it there, or call your own function from the screen).
- **What an app author must write that Compose does not have:** `@OptIn(KeliverExperimentalApi::class)` on a screen that uses `ClipEntry.withPlainText`. Nothing else.
- **Proof.** `PlatformTest` (core-composeui jvmTest, through the real protocol): every command runs on the host's own local (recording locals provided around the content); a link the host's restricted handler refuses is reported once, opens nothing, does not reach the host, and the next command still runs; a host with no keyboard controller fails the command and the rest still run.

**`showSnackbar(duration = …)` and `SnackbarDuration` (row A5).** `SnackbarHostState.showSnackbar(message, actionLabel, withDismissAction, duration)` now sends the duration. The guest has Compose's own default, `if (actionLabel == null) SnackbarDuration.Short else SnackbarDuration.Indefinite`, copied from the source by the new config list `enumDefaultCommands` (`core.json`; `enumDefaultFactories`'s command counterpart: an enum argument of a remote-object command is sent whatever its default). The guest's enum copy (`dev.keliver.compose.material3.SnackbarDuration`: `Short`, `Long`, `Indefinite`) is made by the remote-object emitter, as `SnackbarResult`'s is, and the stub is gone.
- **What a host does with a key it does not know.** It ignores it, silently. A command's arguments are read by name (`args.getValue("message")`), and a key nobody reads costs nothing, so a 0.5 host from before this change shows every snackbar for `Short` whatever the guest sent. (The two other unknown things are loud: an unknown command NUMBER is a failed command with the message "unknown command N: this host does not have it (a newer guest?)", and an unknown modifier tag is reported once and skipped.) That is why nothing may depend on the host ignoring a key: **the duration is gated by core's level, which this change raises (33 to 34)**, so a bundle built against it is refused by a host that lacks it. **The rule: a new argument of an existing command needs a lock entry of its own**, or nothing raises the level for it (`enumDefaultCommands` alone raises nothing). The generator writes it for each optional argument, as `showSnackbar(…)#duration` (member 2, level 34). The same is true of the next ones (`animationSpec` of a pager or carousel, built below; `mutatePriority`). The platform commands' own members, arguments and haptic codes are locked as text, `@jsonShape` on `ExtraPlatformCommands.commands` (`core-extras.lock.json`'s `jsonShapes`): a change of that line is a new member.
- **The host takes the argument as optional.** A bundle from before (no `duration` key) calls `showSnackbar` without it, so Compose's default stands (`run { val durationSent = …; if (durationSent == null) state.showSnackbar(…) else state.showSnackbar(…, duration = durationSent) }`).
- **An argument whose default the guest cannot copy** (config `optionalArguments`: `animateScrollToPage#animationSpec`, `animateScrollToItem#animationSpec`, `rememberTimePickerState#is24Hour`) is `null` in the guest's signature: left out, nothing is sent and the host calls without it, so Compose's own default stands; a spec the host cannot read counts as left out, reported once. Each has its lock entry (core level 44, material3-pickers level 5).
- **An argument of a state's factory or command that the guest lacks is never silent.** The generation fails unless `droppedArguments` names it with a reason, which is printed in the generated function's KDoc and, for a factory, in the guide's "Make:" line; a factory written by hand is compared with Compose's from the guest's source; an entry that names nothing fails too. No reason allows one that stands before a kept argument of its type: a call by position would compile and mean something else. `rememberTopAppBarState#initialHeightOffsetLimit` was the one such case; its default, `-Float.MAX_VALUE`, is now copied and always sent, as a literal's is (core level 45).
- **A property Compose computes from fields the guest has is right on the first frame.** `TopAppBarState`'s two fractions and `DrawerState.isOpen`/`isClosed` are computed on the guest until the host's first report, then read from it (`BEFORE_THE_FIRST_REPORT`).

**`Modifier.zIndex` (row A6).** A generated modifier (`GenZIndex1`, tag 95; `androidx.compose.ui.zIndex(zIndex)` in `core.json`'s list), rendered by the host with Compose's own `zIndex`. Its lock entry is level 34.

**The locks (one raise each, for the whole PR).** `core.lock.json` 33 → 34 (the `GenZIndex1` entry, tag 95, and the four tab-row widgets, tags 127 to 130, all `since` 34; the lock is regenerated from the base level each time the config changes, so the whole PR is one raise); `core-extras.lock.json` 8 → 9 (`ExtraPlatformCommands`, `since` 9). The values and the other groups are untouched. Two other changes raise the same locks at the same time: whoever merges second regenerates, so that these entries carry the next level.

**The scrollable tab rows and the old `TabRow` (row A4).** Four generated widgets in core (`core.json`, tags 127 to 130, `since` 34): `PrimaryScrollableTabRow`, `SecondaryScrollableTabRow`, `ScrollableTabRow` and `TabRow`, each with Compose's own signature and defaults; the generated corpus (§24) covers them (the same source compiled once against real Compose and once against the guest, compared). `scrollState` of the two new rows is the guest's `ScrollState` (the host-owned state `verticalScroll` already takes, with `rememberScrollState()` as its default). `ScrollableTabRow` and `TabRow` carry Compose's own deprecation ("Replaced with PrimaryScrollableTabRow and SecondaryScrollableTabRow tab variants"), a warning as in Compose. A custom `indicator` stays refused as `PrimaryTabRow`'s is (the deprecated overload that names the reason); the two old rows' `indicator` takes `List<TabPosition>`, so `TabPosition` is a hand-written class with no constructor (`material3/TabPosition.kt`): it exists so that overload's signature is Compose's (the generated stub for it had been `@Deprecated(ERROR)` itself, which does not compile as a parameter type). `Modifier.tabIndicatorOffset` and `TabRowDefaults.SecondaryIndicator(...)` with a position stay compile errors, as before.

### 45.9 Scroll positions as in Compose (`feat/scroll-positions`, core level 38, extras level 12; row A3 and the silent difference C1)

**The difference.** `LazyListState.firstVisibleItemScrollOffset` (and `canScrollBackward`, worked out from it) was set only when the host's first or last visible item
changed. `derivedStateOf { state.firstVisibleItemIndex > 0 || state.firstVisibleItemScrollOffset > 0 }` (a shadow under the top bar, a scroll-to-top button) therefore
stayed off while the list scrolled inside its first item, and stayed on when it came back to the top inside it. Nothing said so.

**The design (the host reports what the guest READS, at the rate the pattern needs; no scroll waits for the guest).**
1. A list's state has a remote object for its fields (`LazyListState.remote`, class 1007, a hand-written `RemoteObject` named `ll`: no id from the counter, and the same wire in every run).
2. A field is observed from its first read, by the same mechanism as the grids' and pagers' (`RemoteObject.read`, recorded by the binding's effect one frame later). The guest
   reads it as `remote.read(tag)` and falls back to what it had before the first report (the viewport's offset; `false`; an empty layout).
3. The list's `state` wire gains `"r"`, the object's `RemoteObjectWire` (the `observed` tags, and the fields as `restore`), for every list a widget binds.
4. The list gains one event, `content.scroll: ((RemoteReport) -> Unit)?` (a `@Report` synthetic, the lock's `content.scroll`, level 36), for `LazyColumn` and `LazyRow` only (the
   config key `listFields`; grids and pagers are remote objects with a report event of their own; the prototype group `gatea` has no remote objects and is not changed).
5. The host's generated renderer calls `ReportListFields(wire.fields, state, p_contentScroll)`: the real state is read by `RemoteHost`'s `snapshotFlow` (the same code the grids
   use), so a report goes out when an observed field changes, at most once a frame, from the layout phase's own snapshot writes. Nothing is sent for an unobserved field and no
   scroll waits for the guest: the guest's value is a frame behind the host's, never the other way round.
6. Tags (`LazyListStateMembers`): 1 `firstVisibleItemScrollOffset`, 2 `canScrollBackward`, 3 `canScrollForward`, 4 `isScrollInProgress`, 5 `layoutInfo` (a JSON object: total count,
   viewport start and end and size, content paddings, spacing, orientation, reverse, and the visible items as `[index, offset, size]`), 6 `firstVisibleItemIndex`,
   7 `lastScrolledForward`, 8 `lastScrolledBackward`. Commands: 10 `scrollToItem`, 11 `animateScrollToItem`, 12 `requestScrollToItem`.
7. `layoutInfo.visibleItemsInfo[i].key` is the guest's own key: the host reports indices and the guest's list content gives the key back (`LazyWindow` sets
   `LazyListState.itemKeyOf` from the intervals; a list with no `key` reports the index, where Compose has its internal `DefaultLazyKey(index)`, which no app can name).
   `contentType` is null.
8. `Orientation` moved from keliver-compose-core-compose to keliver-compose-values (same package and name) so that `LazyListLayoutInfo.orientation` can name it.

**Index and offset are one pair.** `firstVisibleItemIndex` is a remote field too (tag 6): reading either of index or offset observes both, and the host reads both in one
`snapshotFlow`, so no frame of a fling or an `animateScrollToItem` shows the index of one position with the offset of another. A reader of the index ALONE observes the offset
quietly (`RemoteObject.observeAlong`: a threshold nothing crosses), so it is sent with each index change and never for its own, and a scroll-to-top button pays per item, not per
frame; the first read of the offset ends that. The viewport event still moves the guest's window
(`LazyListState.windowIndex`), and at a fling's start names where the fling will rest; it says so with offset -1 (only to a guest that sends `"r"`), and no public field follows it.

**What the host always sends.** Every bound list's `"r"` lists the fields as restorable, so the host sends them as soon as a scroll ends (`isScrollInProgress` turns false: a tap that
stops a fling is a click that already reads where it stopped), once the list has been still for 300 ms after any other change (its layout, a raw delta), and once a frame after its
first layout. A first read in a click handler or an effect therefore sees the last settled values, an unscrolled list's `canScrollForward` and `layoutInfo` included, and a newer
viewport event replaces an unread index, offset or `canScrollBackward`.

**While a scroll runs** the same values go out every 300 ms at most (`SETTLE_MILLIS`), so that a state that leaves in the middle of a fling comes back within 300 ms of travel of where it
was, and a first read in a handler is as old at most. Only a running scroll starts that timer: a list that does not scroll sends nothing. A two second scroll nobody watches costs seven reports (six on the
way and the one when it stops), each replaces an undelivered older one, and no composition of the guest runs for them: a field nobody reads has no reader to invalidate, and a field that is
reported by less than its whole value (a `layoutInfo` whose offsets nobody reads) is left out on the way. When the last widget that shows a state leaves, the guest sets `isScrollInProgress` false
itself (`RemoteObject.whenGone`), as Compose's is after the list is gone. The host builds the layout's JSON for those reports only: between them it watches Compose's `layoutInfo` object
(`RemoteDispatcher.changeKey`).

**When reports stop: they do not.** A field read by a composition, `derivedStateOf` or `snapshotFlow` is reported each frame it changes for the state's whole life. Compose has no public
hook that says a state lost its last reader, so un-observing needs read tracking of our own (not done; no host change needed, so it can come after 0.5.0).

**A state that leaves and comes back, and two that take turns.** The list's `state` wire gains `"p"`: `[turn, index, offset]`, where the host's state starts when that is not the
`"i"`, `"o"` it was made with. `rememberLazyWindow` works it out each time a list starts to show a state (`LazyListState.shownAt`): the position last reported, and which of the
states shown at that place this is (0 for the first), so the host makes a new real state for each turn. An ordinary list never sends it. In a prepared kind's entry `"p"` counts for the visit it
arrived in; the next visit starts at `"i"`, `"o"` as before. That entry's composition is kept from one item to the next, so `rememberLazyListState` and `rememberScrollState` make a new state when the
entry is parked (`LocalContentVisit`, given by `CoreKeliverNavFrame`; null everywhere else, where both are Compose's functions): a state hoisted above `if (loading) … else LazyColumn` opens the next item at
the top (`EntryHoistedListTest`). The generated factories do the same (`rememberPagerState`, the grids', `rememberCarouselState`, `rememberDrawerState`, …): a product photo pager opens at the first photo
of the next product. The new state is made while the entry is hidden, so a bind makes none. Grids and pagers need no such field: their object's id names the state and their factory
arguments carry the last position. A carousel's host state sends a first report too (`reportStart`, as every state that scrolls), so a late report of the one before cannot leave the guest at the wrong item. `SwappedStatesTest` runs each case beside the same screen in Compose.

**Reports are dropped, not queued.** On the host (`SupersedingEvents`) a report takes the place of the older undelivered one of the same widget, event and kind: a list's per-frame fields, its
settled values (`SupersedableEventArg.supersedeKind`) and its viewport event (every `@Report` event of plain values: the generated host marks it) are three kinds. A report with `done`, `failed`
or `cancelled` is always delivered.

**The order between a report and a click.** The events wait in one list; a newer report drops the older one from it and stands last, so what is delivered is what was sent, in the order it was
sent, with only repeated reports missing: a viewport event never overtakes a field report or the other way round. An event that is always delivered (a click) closes the list: what was said
before it is not replaced any more, so its handler reads what the host had at the click, and what is said after it arrives after it. A viewport event closes nothing. So a click waits
behind the event in flight and at most one report of each kind per state, however slow the guest or the drag.

**A report keeps its place in the guest's queue.** Each waiting event has one task on the guest's thread, and a task delivers the first event that waits, not one of its own. A newer report takes over the
task of the one it replaces instead of posting another at the end, so guest work posted in between (the frames of an animation of the guest's own) runs after it: a guest that is never idle still
gets one report after each of its frames.

**Cheaper reports (the wire, this level raise).** `RemoteObjectWire.thresholds` (tag -> values) makes the host report a numeric field only when it crosses one of them; every
object of the wire (the command and the report too) ignores unknown keys from now on. No guest sets it yet (`RemoteObject.threshold`): a later guest that knows every reader of a field only compares
it (`offset > 0`) calls `threshold(tag, listOf(0f))` on the state's object, the wire carries it, and the host of this release already reports the crossings alone, so that guest needs no new host. A list's `layoutInfo` is reported only when indices, sizes, the total or the viewport
change; the first read of an item's `offset` observes tag 7 and then offsets alone count. The guest parses one report once.

**Scrolls are host commands, awaited.** `scrollToItem` and `animateScrollToItem` run on the list's object; they return when the host's scroll has, and a finger cancels the caller, as in Compose.
**Before any list shows the state** both wait for one, as Compose's do. The jump also travels in the list's `state` property, so the list opens at the item (Compose's opens at its start and jumps a frame later);
once the list is there the call is made on its object, which moves nothing, and its answer carries the values the caller reads next. A caller cancelled while it waits takes the jump back.
A state whose list has left (shown before, not now) moves at once and the call returns after a frame. `requestScrollToItem` is sent without a wait.
`scrollBy` and `animateScrollBy` (extensions in `dev.keliver.compose.foundation.gestures`, lists, grids, pager and `ScrollState`) wait for the state to be shown; the answer
carries the observed values, so the caller reads the new position when the call returns.

**Measured, messages in 60 frames of 7 px (one second at 60 Hz; 12 viewport reports always go out).**

| Reader | Field reports |
|---|---|
| nobody | 0 while scrolling, 1 when it stops |
| a top-bar shadow (`offset > 0`) | 60; with a threshold of 0 (not set by any guest yet), 1 |
| "load more" (indices, total) | 10 |
| a parallax header (an item's `offset`, or `firstVisibleItemScrollOffset`) | 60 |

**How old a value can be.** After a scroll has settled every value equals Compose's (the test below). During a scroll a read field is at most one host frame old (reported once a frame
from the frame's layout) plus the guest's own queue (one report, however slow the guest) and frame; the first read of a field costs one frame, before which it has the last settled value.

**The lock.** One raise for the core lock (35 to 36) and one for the extras lock (10 to 11) for the whole of §45.9: 2 entries (`LazyColumn`, `LazyRow`) gain `content.scroll`;
`LockBuilder.lateSynthetic` still refuses a late synthetic counter, and allows this one by name (an event: an older bundle never sends it, the host's property is null and reports
nothing). A host below level 36 refuses a bundle that sends it. The values lock has no
entry for the wire (a hand-written codec); `LazyListStateWire`'s new `"r"` is read as no fields by a host without it (`o["r"]` absent).

**Measured** (`ListScrollPositionsTest`, Compose's own `LazyColumn`, 50 dp rows in a 200 dp viewport, 60 frames of 7 px, scripted frames, no clock): without a reader 0 field reports and 12 viewport
reports; a reader of `firstVisibleItemScrollOffset` 60 field reports (one per frame); a reader of `layoutInfo` 60. The one-time wire cost is about 67 characters per list (the event's property).

**Compared with real Compose.** The same scripted scroll (steps of 10, 33, 70, 120, -45, 400, 5000, -200 px, three frames each, then to the end) drives Compose's real state; after each step the
guest's offset, `canScrollBackward`, `canScrollForward`, `isScrollInProgress`, `totalItemsCount`, viewport offsets and size, paddings, and each visible item's index, offset and size are equal.

**What an app author must write that Compose does not have: nothing.** The code is Compose's with its imports changed. Each `LazyListState` member that is not mirrored (`interactionSource`,
`dispatchRawDelta`, `scrollIndicatorState`) is a compile error that says so.

**Grids.** `LazyGridState.layoutInfo` and `LazyStaggeredGridState.layoutInfo` are remote fields of a JSON type (the config key `jsonFields`: the guest type and decoder are hand
written in the guest package, the encoder in the host): items with index, key, offset, size and row and column (or lane), the total, viewport, paddings, spacing and `maxSpan`. They
are also restorable, so the host sends them settled from the first frame (a first read in a handler has them), and, as a list's, per frame only what is read. Their keys are the guest's
own (the lazy window tells the state how to find one). `GridLayoutInfoTest` compares every value with Compose's own grids after each scripted scroll; "load more" on a grid of 3 columns
reports 10 times in 60 frames. The lock: two more remote members at the same level. Every field of a grid and a pager is restorable (sent settled), so a first read in a
handler of `pageCount`, `canScrollForward` and the others is right too.

**Left:** only un-observing, and it needs no host change.

#### `ScrollState` as in Compose, and the rest of the scroll states (extras level 12)

**The places that take a `ScrollState`** (all from the generated code): `verticalScroll`, `horizontalScroll`, `scrollable(ScrollState, …)`, the state-based
`BasicTextField`, `TextField` and `OutlinedTextField` (`scrollState`), the scrollable tab rows (`scrollState`), and the overlays group's `DropdownMenu` and
`ExposedDropdownMenu`. Its remote object's class is the reserved `HandWrittenRemoteTypes.ScrollState` (1008). A scroll modifier's event carries no payload, and a widget would need its own report property, so the report is one hand-written element that
every one of these adds to its chain: `ExtraScrollStateReport` (tag 524), with the state's `RemoteObjectWire` as JSON (never stored: a replayed frame has no
guest and runs no command), the guest state's id, and the event handle. The generator adds it (`scrollStateReport(state)`), so no place can be forgotten. It is
`@HostReport`, so its events are not input to the frame recorder.

**One host state.** The host keys the real `ScrollState` by the guest's id (`HostRemoteObjects.scrollStates`): every place that takes the guest's state shares it,
as in Compose. The first report element of a state reports and runs commands. A state shown again (its places all left and came back) starts where the last report
said (`ScrollStateWire.initial`), and `rememberScrollState` saves that position. Two states that take turns in one place (`verticalScroll(if (tab == 0) a else b)`) are two real states:
the place's own state and its reports are keyed on the guest's id, so each comes back where it was and its values are sent again.

**Fields.** `value`, `maxValue`, `viewportSize` and the flags (`canScrollForward`, `canScrollBackward`, `isScrollInProgress`, `lastScrolledForward`,
`lastScrolledBackward`) are four fields, so a reader of a flag pays only when one flips. The fields that changed in a frame are the words of **one** report on the modifier's event (§57:
`ScrollStateWords.field`, a word each); an unchanged field is not sent. The settled values
are sent once the state is first shown, as soon as a scroll ends, every 300 ms while one runs, and 300 ms after any other change, so a first read in a handler is right. A two second scroll nobody
watches is seven events: the value in each, and the flags with two of them (it began, it ended). A field a composition reads is observed for
the state's life. **A first read of an unwatched field during a scroll** answers the last value sent, at most 300 ms old; the KDoc
says so. A newer report replaces an undelivered one field by field (`ScrollStateFields`, §57), so a click never waits behind a backlog of them.

**Commands.** `scrollTo`, `animateScrollTo(value, animationSpec)`, `scrollBy` and `animateScrollBy(value, animationSpec)` return when the host's call has, with
what it consumed. `scrollBy` and `animateScrollBy` on lists, grids, the pager and `ScrollState` are one host command (`ScrollByMembers`), run on the real
`ScrollableState`, and wait while nothing shows the state, as Compose's do. `scrollTo` while nothing shows a `ScrollState` is the property's command and `value`
reads the target. A host without the element (the prototype group `gatea`) keeps the property's commands, and its guest's `ScrollState` reads stay at `initial`:
that group is not published.

**Pager.** `PagerState.layoutInfo` crosses by the grids' `jsonFields` route: the pages' indices and offsets, `pageSize`, `pageSpacing`, the viewport and paddings.
`PageInfo.key` is the index (a pager's `key` lambda is not in the generated API).

**Un-observing (designed, not built; guest only).** A field stays observed for its state's life. To drop it, `RemoteObject.read` would keep, per field, the
`Snapshot` read observers that read it: Compose has no public signal that a state lost its last reader, so the guest must track readers itself (a
`derivedStateOf` per field with a `DisposableEffect` in the reading composition does not see reads in handlers or `snapshotFlow`). It is more than half a day
and needs no host change: `observed` is already what the host reads each frame.

**Compared with real Compose** (`ScrollStateReportTest`, `PagerScrollTest`, `SwappedStatesTest`): the host state is Compose's own, read through the real protocol, and each value and each
command's consumed amount is compared after scripted scrolls.

## 46b. Clicks with a role, a label and no ripple, interaction states, long and double click, dashed lines (`feat/clicks-and-dashes`, item 5 of 45.7's table)

**Built (one level raise per lock, above 45.8's: core 34 to 35, core-extras 9 to 10, gatea 7 to 8, values 3 to 4).** All of it is ordinary Compose code with only the imports changed; nothing is opt-in.

1. **`clickable(enabled, onClickLabel, role, interactionSource, onClick)` and `clickable(interactionSource, indication, …)`** (also `selectable`, `toggleable`, `triStateToggleable`): `onClickLabel` and `role` are new fields with a default (a nullable `String` or `Role` crosses as the value plus an `…IsDefault` flag, because Redwood's modifier serializers take no nullable). `interactionSource = null` or a guest `MutableInteractionSource` is accepted; the host owns its own source (`hostConstants`). **`indication`** is `null` (no ripple), `ripple(bounded, radius, color)` (`dev.keliver.compose.material3.ripple`; the `ColorProducer` overload is not available) or `LocalIndication.current` (the theme's, as the plain overload has it). It crosses as one string field (`""`, `theme`, or the recorded `ripple` call, values tag 305), and the host makes the call with Compose's `ripple`, resolving theme colours from its theme. `Indication` and `MutableInteractionSource` are sealed with private classes, so a custom indication or source does not compile. An `Indication` the guest builds itself is refused where it is written.
2. **Interaction states** (`val pressed by source.collectIsPressedAsState()`, and `collectIsFocusedAsState`, `collectIsHoveredAsState`, `collectIsDraggedAsState`), on the click modifiers and on the Material widgets that take an `interactionSource` (`Button` and its styles, the icon and toggle buttons, the floating action buttons, `Card(onClick)`, `Surface(onClick)`, the chips, `Checkbox`, `TriStateCheckbox`, `Switch`, `RadioButton`, `Slider`, the text fields, `Tab`, `LeadingIconTab`, the navigation items, `SegmentedButton`, `DropdownMenuItem`). `InteractionSource` is the supertype and the receiver, as in Compose; `interactions`, `emit` and `tryEmit` are compile errors.
   - **The host owns the source.** It is a real `MutableInteractionSource` that the widget or click gets, so the states are what Compose itself sees: a press that a clickable child takes does not press the parent, a disabled element emits nothing, and a press in a scrolling container is delayed as Compose delays it.
   - **Also the gestures and `focusable`** (third review of #584): `draggable`, `anchoredDraggable` (its four overloads), `scrollable(ScrollState, …)` and `focusable(enabled, interactionSource)` give Compose's own modifier the host's source, so `collectIsDraggedAsState` and `collectIsFocusedAsState` work on them (`InteractionSourceTest.aDragIsReportedForEveryGestureModifier`, guest against native).
   - **The wire** is one modifier, `ExtraInteraction(onState, mask, ack, target)` (tag 523, extras level 10). `target` 0 is the element or widget itself: the modifier that directly follows it in the chain, or, when nothing follows, the widget (the guest puts a widget's own last, after the focus manager's and the platform commands' elements). 1 and 2 are kept for the start and end thumb of a `RangeSlider`. It is sent only while some composition reads the source, for the bits read (`mask`). The host sends the masked state (one payload word, then the handle) only when it changes, and then waits for `ack` (the number of reports the guest took) before the next: a guest that is behind gets the latest state and no queue, and a change that is over by then is dropped.
   - **A state never sticks.** An element that leaves the host's screen while the guest still composes it (a row of a lazy list's window) sends 0 if its last report was not 0, without waiting for an acknowledgement. An element that comes back finds `ack > 0` and tells its state as it is; an acknowledgement of a report it did not send (the 0 of the one that left arrived after its own press) makes it tell a non-zero state again, once per state, so two reporters of one element never answer each other for ever.
   - **Cost.** A press is one report down and one up (one event each, §57) and two guest updates for `ack`; a drag adds one report when it starts and none per move. A report recomposes the widget it is for and the readers, not the other widgets that share the source (a source above a list). A widget whose chain names no source pays a type check per element and no slot-table group.
   - **Difference from Compose: the state follows the host by one round trip** (a frame or two), and a change that is over before the guest took the previous report is not seen.
   - **Difference from Compose: a source given to several elements joins their states in the guest, not on the host.** The guest's state is right (pressed while ANY of them is), but each element has its own source on the host, so they do not draw each other's interactions: a `Switch` that shares its row's source does not grow its thumb, and draws no ripple, when the ROW is pressed. Write what the row's press should change from the guest's state.
   - `keliver-nav`'s `pressSignal` (`ExtraPress`, tag 501) is a Keliver extra and is unchanged: it cancels, but does not stay silent, when a child takes the press.
3. **`combinedClickable`** (both overloads): one modifier entry, `GenCombinedClickable1`/`2` (tags 100, 101), with `onLongClick` and `onDoubleClick` optional. The guest's one element (`ModifierEventListElement`) has one entry per event, null where absent; each event keeps the slot at its own index, so a handler that goes away never hands its place to another (an event in flight for it is dropped, U64 (6)). An absent one sends handle 0 and `…IsDefault = true`, so the host passes `null` (Compose then has no long-click action and no double-tap wait). `hapticFeedbackEnabled`, `onLongClickLabel` cross as plain fields. The prepared-screen click mark (`reveal.click`) wraps `onClick` as on `clickable`.
4. **A dash `PathEffect`**: `dashPathEffect(intervals: FloatArray, phase)` is call 960 (values lock level 4), generated from Compose's own signature (a `FloatArray` named `intervals` crosses as a JSON array, as a `vararg Float` does; other `FloatArray` parameters stay out). The guest's `PathEffect` class records it, so `Stroke(pathEffect = PathEffect.dashPathEffect(floatArrayOf(10f, 5f)))`, the draw members' `pathEffect` and `chainPathEffect(dash, corner)` draw as in Compose (`RecordedScopeTest.aDashPathEffectDrawsAsInCompose`: 0 differing pixels, and more than 0 against a solid stroke). A host below values level 4 refuses a bundle that carries the call (the manifest names `values@4`).

**Compared with Compose** (`ClickModifiersTest`, core-composeui `sameSourceTest`, a guest panel and a native panel that differ in their imports only): pixels at rest and pressed (no ripple with `indication = null`, a ripple without), semantics (`role`, `onClickLabel`, `onLongClickLabel`, the long-click action present only when `onLongClick` is), the counts after a real tap, and the events of a real long press, double tap and tap (each handler runs for its own gesture, in the same order as native). Time is the test clock's (`mainClock.advanceTimeBy`); nothing reads the real one.

**Not done, and why.**
- **`RangeSlider`'s `startInteractionSource` and `endInteractionSource`** are a compile error that says so. Compose has them only on the overload whose `startThumb`, `endThumb` and `track` slots are handed a `RangeSliderState` (K7); generating it without those slots adds a second `RangeSlider` with the same recognized arguments to the guest, the catalog and the editor's recognizer. `ExtraInteraction.target` already names the thumbs, so a later level can add it (a new widget entry, which raises the level itself).
- **`Scaffold`-level or custom sources**: `interactions`, `emit` and `tryEmit` are compile errors (above).
- **A dash inside a text style's `drawStyle`**: the text wire's shape is frozen at 0.5.0 and has no slot for it (§38); refused, as before.
- **`SpanStyle` and `ParagraphStyle` (U58)** already carry every field Compose has (MS4-49b); what U58 still lists is `platformStyle` (empty by design), the field-wise `TextStyle.merge` overload, and the ingest/gatea host reading only `TextStyle`'s first nine arguments. None is a change to a lock level, so none belongs before the freeze.
- `stampedPathEffect` (its stamp is a `Path`), `pointerInput { detectTapGestures }`, `drawWithCache`, `paddingFromBaseline`: see 45.7's table.

## 46. Window insets as in Compose, and the font scale (`feat/window-insets`, KNOWN_BUGS U78)

Built before the freeze because a host must know a call to replay it: what is on the wire in 0.5.0 works on every 0.5 host; what comes later needs a new store release of every app. **A lock change, one raise per lock: core 32 to 33 and material3-overlays 5 to 6; the gatea profile stays at 7** (a group mirrors `WindowInsets` only where its config says `"windowInsets": true`: core and the groups based on it. The gatea profile's guest and host are the Gate A prototype's and do not). Each new modifier is `since` 33; each widget's new `windowInsets` / `contentWindowInsets` field is `since` the group's new level, a field with a default an older bundle does not send, so an older bundle replays unchanged and a host below the level refuses a bundle that uses one (the level gate).

**Why described, not read.** Building `statusBarsPadding` from `UiConfiguration.viewInsets` would pad twice under an ancestor that already consumed the inset (`windowInsetsPadding`, `consumeWindowInsets`; a Scaffold's padding alone consumes nothing) and has no keyboard inset; reading the numbers in the guest would cost a message per frame while the keyboard animates. So a guest holds a DESCRIPTION and the host's own Compose resolves it, in the composition that applies the modifier or renders the widget.

1. **`WindowInsets` (keliver-compose-values, `dev.keliver.compose.foundation.layout`) is a values class with Compose's API:** the named insets as extension properties of `WindowInsets.Companion` (`statusBars`, `navigationBars`, `captionBar`, `systemBars`, `ime`, `tappableElement`, `systemGestures`, `mandatorySystemGestures`, `safeGestures`, `displayCutout`, `waterfall`, `safeDrawing`, `safeContent`, each `@Composable` as in Compose), `WindowInsets(left, top, right, bottom)` in pixels (`Int`) or dp (`Dp`), `add`, `exclude`, `union`, `only` with `WindowInsetsSides` (`Start`, `End`, `Top`, `Bottom`, `Left`, `Right`, `Horizontal`, `Vertical`, `+`). Wire (one JSON value, `WindowInsetsCodec`): a name (`"ime"`), `[l,t,r,b]` pixels, `{"dp":[l,t,r,b]}`, `{"only":[x,bits]}`, `{"union":[a,b]}`, `{"add":[a,b]}`, `{"exclude":[a,b]}`. The host's `toCompose()` (`WindowInsetsConverter.kt` in core-composeui: `@Composable`) walks the tree and calls Compose's own properties and combinators. **A name or form a host does not know is reported once and is zero insets, never thrown**: no lock level sees a name inside a value, and a released host cannot be patched. The same rule applies to EVERY value decoder, because a released host cannot be patched: each `JsonCodec` must name a `harmless()` value (the compiler demands it of a new one), `deserialize` gives it, reported once, for any form it cannot read, and `fromJson` stays strict (the editor's canvas uses it, so it still says a kept value was not read). The harmless values: arrangement `Start`/`Top`; shape and corner `RectangleShape`; painter an empty `ColorPainter(Transparent)`; colour filter none (`tint(Transparent, Dst)`); brush a transparent `SolidColor`; colour `Unspecified`; dp 0; text unit `Unspecified`; alignment `TopStart`/`Start`/`Top`; border a transparent 0 dp; padding zero; int pairs zero; `*Defaults` factories a factory no host knows (Compose's default); transitions none; scroll and list states at 0; animated reference an id no animation has (the value is taken as sent); an image vector the host's placeholder; the rest their Compose default. In the host, an unreadable animation spec, or one inside `repeatable`/`infiniteRepeatable` without a duration, is a tween; an infinite transition's reference without a readable `infiniteRepeatable` holds the value; an enter or exit part it cannot read is no transition. `UnknownFormsAreNeverThrownTest` (values, `jvmTest`) feeds every serializer object of the library, found by scanning the classes, an unknown kind and key and fails when one throws, and fails when `values.lock.json` names a form it has no entry for. The reports go to the host's channel (`WireMismatches.sink` is connected by the core widget factory). **`*Defaults` insets** (`ScaffoldDefaults.contentWindowInsets`, `TopAppBarDefaults.windowInsets` and the bar, rail, drawer, sheet and search-bar siblings) are values that name the member, so `.only(…)` and `.exclude(…)` work; the host reads Compose's own. **`asPaddingValues()`** is a `PaddingValues` that holds the description (`{"ins": …}`); the host resolves it with Compose's own `asPaddingValues()`, which ignores consumption as Compose does, and reading one of its numbers in the guest throws with the reason.
2. **Modifiers (19 new entries in core):** `windowInsetsPadding(insets)`, `consumeWindowInsets(insets)`, `consumeWindowInsets(paddingValues)`, `windowInsetsTopHeight`, `windowInsetsBottomHeight`, `windowInsetsStartWidth`, `windowInsetsEndWidth`, and the twelve no-argument `statusBarsPadding`, `navigationBarsPadding`, `systemBarsPadding`, `imePadding`, `safeDrawingPadding`, `safeContentPadding`, `safeGesturesPadding`, `displayCutoutPadding`, `captionBarPadding`, `waterfallPadding`, `systemGesturesPadding`, `mandatorySystemGesturesPadding`. They are style (frame rules: `WindowInsets` is a style token; the review list names the new modifiers).
3. **Widgets.** `Scaffold(contentWindowInsets)`, `TopAppBar` and its three siblings, `BottomAppBar` (both), `NavigationBar`, `NavigationRail`, `WideNavigationRail`, the drawer sheets and `SearchBar(windowInsets)`: a defaulted parameter whose Compose default is a host composable (`ScaffoldDefaults.contentWindowInsets`). The guest's default is `HostDefaultWindowInsets` (a `@KeliverGeneratedApi` marker); the stub sends **null** for it and the host evaluates Compose's own default expression (`arg ?: ScaffoldDefaults.contentWindowInsets`), as §5's case 2 says. **`ModalBottomSheet(contentWindowInsets: @Composable () -> WindowInsets)`:** the guest runs the lambda in composition (it only describes) and sends the result; the host hands Compose a lambda that resolves it (`toInsetsLambda()`).
4. **Same-source proof (`WindowInsetsTest`, core-composeui):** `windowinsets/guest/InsetsPanel.kt` differs from `windowinsets/native/InsetsPanel.kt` in its imports only, and holds the modifiers, `only`/`union`/`add`/`exclude`, fixed insets in pixels and dp, `consumeWindowInsets` above a `windowInsetsPadding`, the four spacers and a Scaffold with and without contentWindowInsets. A Scaffold does **not** consume the insets it turns into padding (Compose's own sample: "consume insets as scaffold doesn't do it by default"), so the Scaffold panel holds both a content that does not consume and the standard `padding(inner).consumeWindowInsets(inner).imePadding()`, at each keyboard height; `InsetsValues.kt` compares the `*Defaults` insets and `asPaddingValues()` (as a `LazyColumn`'s `contentPadding`). The harness injects the insets as a platform does (`LocalPlatformWindowInsets`: a 24 px status bar, a 30 px navigation bar, a 10 and a 12 px display cutout on the sides, a keyboard), and the pixels are **0 differing against Compose** at three keyboard heights (0, 40 and 80 px); the native picture changes between heights (so the injection is real); **the wire does not grow while the keyboard moves** (no message in either direction). A sheet's `contentWindowInsets` is compared the same way in a popup scene.
5. **`UiConfiguration.fontScale`** (`Double`, default 1.0, after `theme`), a new field a host built before it does not send (the guest reads 1.0, the default size) and a guest built before it never reads. 0.4.1's constructor and `copy` stay as hidden overloads (the same shape as `theme`'s: `UiConfiguration041CompatTest` calls them as 0.4.1's bytecode did). `RedwoodContent` and `TreehouseContent` send `LocalDensity.current.fontScale`, Android's `RedwoodLayout` sends `Configuration.fontScale`, the iOS `RedwoodUIView` sends 1.0 (U78). `LocalDensity.current` in a guest is the host's density and font scale as snapshot state (`hostDensity`, `hostFontScale`), so a guest composes again when either changes; `Density.fontScale` is real (it was an error member); a per-frame lambda is probed again when it changes. **The `sp` conversions stay compile errors** (Android 14 scales text non-linearly).

**Compile errors with their reason (never a silent difference):** `getLeft/getTop/getRight/getBottom`, `asPaddingValues(density)` (the host's measurement), `LocalDensity provides …`, the `sp` conversions, and the stubs that remain (`onConsumedWindowInsetsChanged`, `recalculateWindowInsets`, `fitInside`, `fitOutside`).

**What an app author must write that Compose does not have: nothing.** Every line is Compose's, with its imports changed. (The default `contentWindowInsets` of a Scaffold the screen leaves out is the host's own, as in Compose.)

**Left, costed.**
| Item | Cost | Before the freeze? |
|---|---|---|
| `onConsumedWindowInsetsChanged { }` (an event carrying the consumed insets' numbers) | 0.5 day | no |
| the iOS view host's font scale (`UIFontMetrics`) | 0.25 day, needs a device to see | no (a Compose iOS host sends it) |

**Gating.** `asPaddingValues()` and the new names arrive with this item's core level (33), which every bundle built from these libraries declares, so a host below it refuses the bundle. A later new name is harmless on an older host (zero, reported) and, for the inset grammar, a raised form version (§45.3, `window-insets`) raises a values level.

**Edge to edge (the 0.5 line's hosts).** DEVICE_HOST.md, "Edge to edge": the templates no longer pad the root, one switch brings it back.

**What a host cannot read is harmless (`fix/harmless-rest`, the review of #579).** Before the freeze, since each needs a new host:
- **Unknown keys.** `RemoteCommand`, `RemoteObjectWire` and `RemoteReport` carry `@JsonIgnoreUnknownKeys`, and the host's own `Json`
  defaults (`HostProtocol`, the frame store, `CachedFrameContent`, the guest adapters) ignore them, as Zipline's does.
  `UnknownFormsAreNeverThrownTest` lists the compiler's serializers and fails on a new one.
- **Unreadable.** An animated reference is a `snap` (no animation); a role is no role, for a screen reader too.
- **Unknown names** (arrangement, content scale, blend mode, filter quality, text alignment and overflow): the default, reported once.
- **Numbers out of range.** A corner percent is clamped to 0..100, a negative corner or padding to zero; `maxLines`, `minLines`
  and `steps` to what Compose accepts; a modifier whose factory refuses its numbers (a zero weight or aspect ratio, a negative
  padding) is left out and reported (`harmlessModifier`). `OutOfRangeValuesTest` is the table. NaN and infinity as a plain `Float`
  do not cross the wire (the guest's encoder refuses them).
  Also: a NaN or infinite `sp` or `em` is unspecified and so is a negative line height; a gradient of fewer than two
  colours, or a radial one with no radius above zero, is a solid colour, and stops that do not match the colours are dropped;
  a slider range that ends before it starts is empty at its start; a repeat of fewer than one iteration runs once; and a
  remembered state's arguments are kept in Compose's range (indexes, pages, steps and counts not negative, the page offset in
  -0.5..0.5, hour and minute in range, a date outside the picker's years is no date, §55). A value the guest's own class refuses in its
  constructor (`GridCells.Adaptive(0.dp)`, a line height ratio of 2) is refused in the host's decoder too, which draws the
  harmless value. The list comes from trying values, so it is not a proof that no number is left.
  A range slider's value is kept inside its `valueRange` and its state inside 0..1; a date range's end without a start, or before
  it, is left to Compose, which drops it (no test asserts that); a finite repeat of a zero-length animation ends at once, so the
  value jumps to its target, and an infinite one does not throw. A tab index is kept at 0 or more, and at the last tab when every
  child of the row is known to draw one: a `Tab`, a `LeadingIconTab`, or Compose's `Box`, `Row`, `Column` or `Surface`. A range
  slider's value or a tab index that had to change is reported once. These are Compose's own declarations only: an app
  component's parameters are passed as sent (its `maxLines = 0` means what the app says).
- **Repeated lazy keys.** Compose throws on a key used twice. The host gives the key to one item (the first; later, whichever
  had it, so that a first visible row does not lose it to an earlier repeat that scrolls into the window) and keys the others by
  their place: a server list with a repeated id draws every row, where native Compose would crash. It is reported
  once and without the key, which is the server's data (a report may leave the device).
  **Left:** if the item that holds a repeated key leaves the window while it is still the first visible row (a fling's predicted
  window can do that), the key goes to another copy and the list jumps there.
- **The canvas** reports a value it could not read, `IntSize` and `IntOffset` included.
- **Limits.** A tab index past the last tab of a row with any other child (an app component, which may draw several tabs or none,
  or another widget such as a `Text`) is passed as sent, and Compose throws for it. An unknown key is ignored, so a key that is
  added is safe; a key whose meaning **changes** must raise the level (the three remote wire classes are not in `FormsLockTest`).

## 47. The device's settings a guest reads: languages, 24-hour clock, animation scale (MS4 everyday gaps 2 and 9, 2026-12-24)

`UiConfiguration` gains three defaulted fields, sent by the Compose hosts on both platforms from what the host's OWN Compose reads (`DeviceSettings.kt` in keliver-composeui); the layout direction was there already and gets its Compose name:

| Field | Android | iOS | What a guest writes |
|---|---|---|---|
| `languageTags` | `LocalLocaleList` | `LocalLocaleList` | `Locale.current`, `LocaleList.current`, `LocalLocale.current`, `LocalLocaleList.current` (Compose's names; also outside a composition, as Compose's) |
| `is24Hour` | `DateFormat.is24HourFormat`, watched with a `ContentObserver` (the setting is not in `Configuration`) and read again with every new configuration (a user who never chose has the language's clock) | the current locale's hour format, watched with `NSCurrentLocaleDidChangeNotification` | `UiConfiguration.current.is24Hour`: **Keliver's own name** (Compose has no common one; Android code calls `DateFormat` with a `Context`) |
| `motionDurationScale` | the window recomposer's `MotionDurationScale` (the "animator duration scale" setting; "Remove animations" is 0) | 1: Compose on iOS has none, so a native screen there does not follow Reduce Motion either | nothing: `Animatable.animateTo` runs at it |
| `layoutDirection` (since 0.4.1) | `LocalLayoutDirection` | same | `LocalLayoutDirection.current` |

- **`Animatable.animateTo`** divides the play time by the scale at every frame, as Compose's `doAnimationFrameWithScale`; at 0 its first frame is its last. A `tween` and a `snap` count that time in nanoseconds and a `spring` in whole milliseconds, as Compose's; the guest's spring ends a few frames after Compose's (about 100 ms with the default stiffness), at its target within the threshold. The animations the host runs (`animate*AsState`, transitions, `AnimatedContent`) followed the setting before: they are the host's Compose.
- **An older host** sends none of them: `languageTags` is empty (`Locale.current` is then `und`), `is24Hour` null, the scale 1. **An older guest** ignores the keys. A scale that is no scale (negative, not a number) is 1.
- **The locals' getters are `@ReadOnlyComposable`**, as Compose's, so an app's own `@ReadOnlyComposable` helper compiles unchanged.
- **Limit:** `Locale.current` outside a composition is `und` until the guest's first composition has begun: the languages arrive with it. A value made when the bundle loads (a top-level `val`) should not read it.
- **`provides`** on the three locals is a compile error with the reason: the host lays out and draws in its own, so a provided value would change only what the guest reads.
- **The cached first frame's key** (SHOW_BEFORE_COMPUTE.md 5.1) has all four, in both 0.5 host templates: a frame drawn in another language, for another clock or with animations on is another file, never a wrong picture.
- **Not mirrored:** `Locale.platformLocale`. The view hosts (UIKit, Android views) send the defaults.

## 48. Every slide, with its offset lambda (MS4 everyday gap 6, 2026-12-24)

`slideInHorizontally`, `slideOutHorizontally`, `slideInVertically`, `slideOutVertically`, `slideIn`, `slideOut` and the `initialOffset`/`targetOffset` of `slideIntoContainer`/`slideOutOfContainer` are Compose's, lambdas included. The lambda takes a size that only the host measures, so the guest calls it with sizes of its own and sends the line it finds: `k * size + c`, plus how the product became an `Int` (integer division, a `Float` or `Double` factor, `toInt()` or `roundToInt()`, the constant inside or outside the rounding). The host evaluates the line with the very function the guest checked the lambda against (`SlideOffset.at`), so the offset is the lambda's own, to the pixel, at every size it was checked at.

- **A constant inside the rounding may be a fraction:** `{ (it - 75) / 2 }` is `it / 2 - 37.5`, rounded toward zero (`[0.5, -37.5, 8]`); `/ 3` gives thirds. The lambda's answer for 0 hides the fraction, so it is worked out from all the answers, at 256 more sizes (1 to 128 and 2001 to 2128). Outside a rounding the constant is a whole number, and a host refuses another.
- **Checked at 39 sizes** from 1 to 9973 px (odd, prime and common screen sizes), and at their negatives for a container's slides (the offset for a full slide is negative to the right and down). A lambda of an `IntSize` is checked per axis with the other dimension changing: x must be a line of the width and y of the height.
- **Every percent works:** `it * 30 / 100`, `-it * 80 / 100`, `(it * 0.3f).toInt()`. A slope is exact far from a screen's sizes, but there a lambda that multiplies first leaves an `Int`, so it is taken at up to 15 spans, each half the one before, until a line gives all the answers (tested for 1 to 200 %, both signs).
- **`it - it / 4`** (all but a part) is mode 32: what is left is rounded away from zero, because the part was rounded to it.
- **Asked once, not at each recomposition.** A transition is made again whenever the screen recomposes, mostly from the same lambda instance. The guest keeps the last 8 lines and calls the same instance at 7 sizes instead of 40 or more; when an answer differs (the lambda reads a state) it finds the line again.
- **A lambda that is no such line** (`{ min(it, 300) }`, `{ it * it }`, `{ if (it > 600) … }`, a sum of two rounded parts such as `{ it / 2 + it / 4 }`, a product too large for an `Int` at 9973 px, a factor above 20) is an `IllegalArgumentException` where the transition is made: it names the function, shows four of its answers and lists the forms that work. Never a wrong slide.
- **The limit of a check by samples:** a lambda that differs from its line only at sizes that are not among the 39 (`{ if (it == 1234) 0 else it }`) is sent as the line. For the same reason an uncommon fraction (`it * 617 / 5001`: not a decimal of four places, nor a small denominator) can be 1 px off at a size between them.
- **Wire:** parts `slideIn`, `slideOut` (`"x"`, `"y"`: `[k, c]` or `[k, c, mode]`; an axis left out does not move), `slideIntoContainerBy`, `slideOutOfContainerBy` (`"by"`): form `enter-exit-transition` v2, values level 5. The default slides keep their v1 parts. A host that cannot read a part (an unknown name, mode or shape) reports it once and draws no transition for that part.

## 49. `transformable(canPan = …)`, asked in advance (MS4 everyday gap 8, 2026-12-24)

A picture in a pager writes `Modifier.transformable(state, canPan = { scale > 1f })`: a one-finger movement is the picture's when it is zoomed and the pager's when it is not. Compose asks `canPan` at the touch and must be answered at once, so the guest answers in advance: for the eight exact directions, the sixteen sectors between them and no movement, as 25 bits (`ExtraTransformable.canPan`; -1, the default, says yes everywhere and is what `transformable` without `canPan` sends). The host gives Compose's own `canPan` the bit of the movement's direction.

- **State it reads:** the answers are a derived state read in the widget's stub, so a change of `scale` across 1 sends one modifier and a change from 2 to 3 sends nothing. The new answer is on the host a guest frame later.
- **Exact for** a constant, a test of state, of a sign (`it.x > 0f`), of an axis (`abs(it.x) > abs(it.y)`). A boundary at another angle is right to 22.5°.
- **Not for a distance:** `canPan` is given a movement one pixel long. The guest asks again with 40 px; when that answer differs it reports it once (`AnimationMismatches`) and the one-pixel answer holds.
- `canPan` must have no side effects (Compose's must be cheap and is called per movement).

## 50. An image's state: `onLoading`, `onSuccess`, `onError`, `onState` (MS4 a11y finding 3, 2026-12-24)

The four callbacks of Coil's `AsyncImage` are real. **A state crosses only when the screen passes the callback**: an image without one sends no event (asserted), and each callback is its own event, so `onError` alone sends nothing for an image that loads.

- **What a state carries:** `Loading`; `Success` with `result.image.width` and `height` (the image's pixels, for an aspect ratio); `Error` with `result.throwable.message`, one fixed text of the failure's kind: `refused`, `not found`, `too large`, `network` or `not an image` (never the host's exception's message, which can name addresses and ports; docs/DEVICE_HOST.md, "Images"). `State.painter`, `result.request` and `result.dataSource` are the host's: each is a compile error that says what to use instead. **Limit:** the throwable is the guest's own exception, so its class says nothing and `throwable.cause` is always null.
- **Wire:** `ImageStateWire` (`{"s":"success","w":60,"h":40,"r":2}`), the payload of events 'coil' already numbered. A key the guest does not know is ignored; a state it does not know is reported once and calls no handler.
- **Which request a state is of.** A model that changes in place would get the late state of the one before (an error for an image that is fine). So the guest numbers its requests per image, one more for every model that differs from the last, and sends the number beside the model (`modelRequest`, coil level 2; only when a callback is set); the host puts it in each state (`r`) and the guest drops a state of another number. A count, not the model itself, tells the first `A` of `A`, `B`, `A` from the second.
  - The host may draw only after both changes of `A`, `B`, `A`: to Coil nothing happened, and the guest waits for states of its third request. The host then sends the states it has already told again, with the new number, and asks for no image (`ImageReports`).
  - **An older host** sends no `r`, and its states are given as before; **an older guest** sends no number and gets none. The number is `@NeverCached`: a stored first frame has nobody to answer.
  - **Limit:** a state that arrives after the app changed its model but before the guest composed again still reaches the handler of the old model, as it would natively.
- **In the generator:** `eventValues` in a group's config maps a type that an event carries and no guest can make to its wire class; the host's renderer hands the state to the group's `rememberReports`, which sends it as its wire class; the guest's stub calls `toEventValue<T>(request)`. The number is the synthetic field `model.request` of the lock, and it alone may join an existing entry late, because it has a default (`null`).
- **Late by a message**, as every event: the picture shows first, the guest's own error content a guest frame after it. A placeholder that must be there from the first frame is `placeholder`/`error` (painters, drawn by the host).
- **Not built: `rememberAsyncImagePainter` and `SubcomposeAsyncImage`**, each a compile error that names `AsyncImage` and its callbacks. The painter is a host object a guest cannot hold, and its `state` flow would cross for every image that makes one; the subcomposed slots are composed inside the host's measurement. `transform` and `fallback` do not cross, as before.

## 51. A guest themes part of a screen (`feat/theme-scope`)

`MaterialTheme(colorScheme = …) { }`, `ProvideTextStyle`, `CompositionLocalProvider(LocalContentColor provides …) { }`, `lightColorScheme(…)`: without them an ordinary `AppTheme { }` did not compile in a guest, and no 0.5.0 host could have provided a theme later. **A lock change: the extras from level 12 to 13, one new widget (tag 511).**

**One host widget with children, `ExtraThemeScope`.** The guest never applies a theme itself (a Button sets its own content colour inside it, a dialog is a window of its own), so the scope is a widget and the host provides its values with Compose's own `MaterialTheme` and `CompositionLocalProvider`. Every real function below reads them as it would natively: nested scopes, a dialog's window and a prepared screen's own composition included. All its fields are optional:

| Field | From |
|---|---|
| `materialTheme`, `colorScheme`, `typography`, `shapes` | `MaterialTheme(…)`; a null is the theme around the scope. `materialTheme` alone makes the host call Compose's `MaterialTheme`, which also sets the text style to `bodyLarge`, the ripple and the selection colours |
| `contentColor` | `LocalContentColor provides …` |
| `textStyle`, `textStyleMerges` | `LocalTextStyle provides …` (replaces), `ProvideTextStyle` (merges) |
| `minimumInteractiveComponentSize` | `LocalMinimumInteractiveComponentSize provides …` |

**It adds no layout.** `ScopedChildren` renders a `TransparentWidget`'s children as its own: `Modifier.weight` in a scope is the Row's, and the window's input observer passes through.

**What a reference means (decided).** On the wire `colorScheme.*`, `typography.*` and `shapes.*` always name the HOST's own theme, at any depth: the outermost scope keeps it (`LocalHostTheme`) and the converters resolve there. Otherwise a colour captured outside a scope and used inside it (`val c = MaterialTheme.colorScheme.primary; MaterialTheme(other) { Text(color = c) }`) would change its meaning. Inside a scope the guest's `MaterialTheme.colorScheme.primary` is the scheme's own entry, a literal or a reference, so nothing depends on where it is resolved. `LocalContentColor`, `LocalTextStyle` and what `*Defaults` returns are resolved by the host, because only it knows a Button's, and they say how far out they were read (**Places**, below).

**The guest's classes.** `ColorScheme`, `Typography` and `Shapes` were objects of references and are now classes with Compose's constructors, `copy` and structural equality; `lightColorScheme`, `darkColorScheme`, `Typography()` and `Shapes()` hold Material's values (compared with Compose's in `ThemeScopeTest`). A `Typography()` style is a `baselineTypography.<name>` reference with its numbers, since Material's styles hold fields that do not cross. A screen that provides nothing holds the host's instance, whose entries are the references it always sent.

**Reads take no round trip.** `MaterialTheme.*` reads a composition local of the guest. `LocalContentColor.current` and `LocalTextStyle.current` in a scope are what the scope provided, so `luminance()`, `fontSize` and `copy` answer from it; a merged style keeps, for reads only, the fields it was merged over. `contentColorFor` compares by value as Compose does, a reference by the host's theme snapshot (§44).

### Places: a value read in one place and used in another

`val tint = LocalContentColor.current; Button(…) { Icon(…, tint = tint) }` draws the OUTER colour in Compose. A reference that the host resolves where it draws would give the Button's. So the reference keeps **where it was read**, and the widget that is given it says how many places further out that is:

```
{"ref":"LocalContentColor","a":0.5,"up":2}        {"ref":"LocalTextStyle","up":1,"set":{…}}
{"ref":"DividerDefaults.color","up":1}            {"f":3,"up":1,"a":{…}}          (a *Defaults call)
```

- **A place** is one slot of a library's widget (`placeSlot("Button.content", …)` in the generated stub, `RenderPlace` in the generated renderer) or one theme scope of the guest's. Compose's own layouts, windows and animations are none: they give their content no colour. One rule decides for both sides (`slotPlace` in `Emit.kt`; `PlacesEmitTest` compares the checked-in files).
- **Nothing is sent when it is 0**, the widget's own place, so an ordinary screen's bytes are what they were (`PlacesTest`). `colorScheme.*`, `typography.*` and `shapes.*` have no place: they are the host's own theme everywhere.
- **The host** keeps, per place, the map of locals Compose has there, and walks out `up` places. A read through that map is a read of the local, so a widget with an outer colour is drawn again when that colour changes. A `*Defaults` call is made under the theme, content colour and text style of its place.
- **`up: -1`**, and a depth the host does not have: the value was read in a place that is not around the widget (kept in an object and given to another screen). The current one is used, and reported once. What a scope PROVIDED is known by its value, so it crosses to another screen as it is.
- **A draw or layer block** is recorded for one widget, whose place is taken (`RecordingPlace`).
- **An older host** ignores `up` (it resolves the reference where it draws, as before); an older guest never sends it.

**What it costs a screen that captures nothing** (JVM, medians, before and after; the changes sent are the same byte for byte). In the guest, composition with the changes as JSON:

| Screen | Before | After | |
|---|---|---|---|
| 500 `Button { Text }`, the worst case: nothing but slots | 3.16 ms | 3.25 ms | +2.7 % |
| 100 rows of an ordinary list | 2.16 ms | 2.16 ms | 0 |
| 1000 `Text`s, no slot | 3.58 ms | 3.52 ms | −2 % |
| 500 Buttons given a new `onClick` | 0.41 ms | 0.43 ms | +4 % |

The host's part of the 500 Buttons is 12 to 14 ms, with 0 to 0.9 % more; so guest and host together are about 1 % slower on the worst case. Three things keep it there. The guest's provider is written without `CompositionLocalProvider`'s own group, which alone was 3 % more. Its lambda is kept for as long as the content is the same (`placeSlot`), else every new `onClick` would compose the Button's content again (`StubRecompositionPinTest`). And a stub's `style = LocalTextStyle.current` is a constant that means "of here" (`LocalTextStyleHere`), so a `Text` that names no style looks up no place.

**The text style of a slot.** `LocalTextStyle.current.fontSize` inside a Button is `labelLarge`'s, not that of the scope around it. The guest knows it from a table of Material's slots (`SlotTextStyles`), each entry compared with the real Material slot (`SlotTextStylesTest`). In a slot the table does not name (a text field's label, a `MediumTopAppBar`'s title, a picker, an app's own component) a read answers from the host's theme snapshot, as before scopes existed, never from the scope around the widget. What is DRAWN never depends on the table.

**`CompositionLocalProvider` keeps Compose's import.** `LocalContentColor provides c` cannot be a `ProvidedValue` (that would stay in the guest), so it is a `HostProvidedValue`, and core-compose adds an overload to Compose's own package that takes both kinds in one call: the app's own locals are provided in the guest, the host's by the widget.

**A screen that uses none of it** sends no scope and the same bytes as before (`aScreenThatThemesNothingSendsNothing`). Its host asks one static local per theme reference it resolves.

**On an older or a newer host.** The level gate refuses a bundle that uses the scope on a host below extras level 13. Inside the values, a colour role this host does not know, a style, a corner or a colour it cannot read is reported once and leaves the host theme's own; the others stand.

**Compile errors with their reason:** `providesDefault` and `providesComputed` on the three locals (the guest does not know the value they start from).

**What an app author must write that Compose does not have: nothing**, unless the typography uses a font file: a guest has none, so it names a family the host registered (`FontFamily.named("Brand")`, `docs/DEVICE_HOST.md`). Only the imports change, as everywhere.

**Limits.**
| Limit | Why |
|---|---|
| a value kept in an object and used on another screen (or in a part of this one that is not inside the slot that read it) is the CURRENT one, and is reported | the host keeps the places around a widget, not every place there is; what a scope provided is known by its value and does cross |
| a colour in a semantics block, or given to a factory that is not `@Composable`, has no place, and is resolved where the widget is | those are recorded without a composition around them |
| a path of an app's own icon filled with `SolidColor(LocalContentColor.current)`, read outside a slot and drawn inside it, takes the slot's colour, in silence | an `ImageVector` and its `VectorPainter` do not carry the place |
| an app's own component that puts a `MaterialTheme` of its own around its slot is one place less than the guest thinks | the generator knows a component's slots, not what it draws around them |
| `luminance()` and the channels of `LocalContentColor.current` read INSIDE a library's slot are those of the theme snapshot, the colour around the guest's screen (what is drawn is right) | which of its colours a Button takes (enabled, disabled, its `colors`) is known by the host only |
| the text style's numbers in a slot `SlotTextStyles` does not name are the theme snapshot's | Material animates or measures those (a text field's label, a large top bar's title), or the slot is an app's own |
| a scheme whose roles animate (`scheme.copy(primary = animateColorAsState(…).value)`) does not cross-fade: the widgets' own colours change at once | an animated colour travels as its target, and only a widget's parameter can animate towards one; a colour passed to a widget may still animate |
| the page behind the guest and the system bars keep the host's theme | the scope starts where the guest's screen starts; a `Surface` or `Scaffold` in it draws the page |
| `dynamicLightColorScheme` and `dynamicDarkColorScheme` are compile errors | the wallpaper's colours are the host's (`DYNAMIC_COLOR`); a guest that passes no scheme has them |
| `fontFamily`, `fontStyle` and the like of a style that is a theme reference read as unset | the snapshot holds the five fields of §44 |
| `LocalRippleConfiguration` is not provided | it needs a wire form of `RippleAlpha` |
| the deprecated `ColorScheme` constructors (29 and 36 roles) are absent, so a call of one does not compile | Compose deprecates them for the 48-role one |
| the portal shows a scope as code it does not edit | the recognizer does not know these calls |

## 52. Text on one baseline (`feat/baselines`)

Built before the freeze: the host lays out, so a host must know the modifiers.

**What a screen writes is Compose 1.12's:** `RowScope`'s `alignByBaseline()` and `alignBy(alignmentLine)` (a `FlowRow`'s scope is a
`RowScope`, so it has them), `paddingFromBaseline(top, bottom)` and `paddingFrom(alignmentLine, before, after)` in `Dp` and in `TextUnit`,
with `FirstBaseline` and `LastBaseline` imported from `androidx.compose.ui.layout`. Nothing extra to write.

**All generated.** Core's lock goes up one level; every new modifier is `since` that level, so a host below it refuses a bundle that
uses one. The values lock does not change: the two lines were already call records of it (tags 469 and 472), and `values.json`'s
`widgetAliases` now give `AlignmentLine` and `HorizontalAlignmentLine` Compose's names. New in the generator: a modifier outside a scope
may take a **required** call record (scoped ones could since §40). A nullable or defaulted one is still not generated.

**Harmless on the host.** A line the host cannot make leaves that modifier off, reported once. A negative `Dp` distance, which Compose's
factory refuses, leaves the modifier off too. Two values throw in Compose only while it lays out, where nothing can catch them: an `em`
distance, which `asBaselineDistance()` makes unspecified, and a very large one, which the converters limit as every other length.

**Compile errors that say what to use:** `alignBy { measured -> … }`, a `Column`'s `alignBy(verticalAlignmentLine)` (Compose has no
vertical line of its own, so it only takes a custom one), `HorizontalAlignmentLine(…)`, `VerticalAlignmentLine(…)` and `Modifier.layout`.

**The editor.** The portal's canvas has no reader for a call record, so it does not draw `alignBy` and `paddingFrom`; it draws
`alignByBaseline` and `paddingFromBaseline`.

**Proof.** `BaselinesTest`: 0 pixels differ from native Compose at density 1 and 2, left to right and right to left, for a price and
its unit, three font sizes, two lines of text, a card, a lazy row, a `FlowRow` and the four padding overloads.

## 53. Everyday Compose API that needs no host change (`feat/guest-only-gaps`)

What an ordinary screen writes and the guest lacked, though nothing new has to cross: the guest answers from what the host already sends, or arranges a call the wire already has. **No wire change and no lock change:** a bundle that uses all of it runs on every host the rest of the bundle runs on.

| What compiles now | How |
|---|---|
| `isSystemInDarkTheme()`, `LocalLayoutDirection.current`, `LocalWindowInfo.current` (`containerSize`, `containerDpSize`), `LocalConfiguration.current` (`screenWidthDp`, `screenHeightDp`, `orientation`, `fontScale`) | from `UiConfiguration` (`darkMode`, `layoutDirection`, `viewportSize`, `density`, `fontScale`), each through a composition local of its own, so a configuration per frame (the insets, while the keyboard moves) composes no reader again |
| `remember { SnackbarHostState() }` | the proxy has Compose's public constructor; `rememberSnackbarHostState()`, which Compose does not have, is gone. A command sent before a `SnackbarHost` is composed waits for it, as in Compose (`RemoteObject.waitsForWidget`) |
| `androidx.activity.compose.BackHandler` | the import resolves to the guest's own handler, which the host routes from its back dispatcher |
| `rememberTextMeasurer()`, `drawText(textMeasurer, text, …)` (`String` and `AnnotatedString`) | the recorded `drawText` the host already replays with a measurer of its own; `TextMeasurer.measure` is a compile error (its answer is the host's) |
| `contentColorFor` | compares by value with the theme snapshot (§44), as Compose does: a literal that equals a theme colour is matched |
| `DpSize`, `DpOffset`, and the operators and functions of `Dp`, `TextUnit`, `IntOffset` and `IntSize` (`lerp`, `takeOrElse`, `coerceIn`, `round`, `toSize`, …) with Compose's `toString` | guest values |
| `absolutePadding`, `absoluteOffset(x, y)`, `size(DpSize)`, `requiredSize(DpSize)` | the modifier the wire has, with its arguments arranged (`absolutePadding` reads the host's direction) |
| `state isTransitioningTo other` in `AnimatedContent`'s `transitionSpec` | the scope is a `Transition.Segment`, as in Compose |
| `@OptIn(ExperimentalLayoutApi::class)` and the other experimental markers | real annotations, generated for every included package |
| `@Preview`, `@PreviewLightDark`, `@PreviewParameter` with its `PreviewParameterProvider`, `Configuration.UI_MODE_…` | hand-written annotations and Android's numbers; nothing reads them in the guest, and the preview editor adapts a component that carries the first two |

**Same-source proof.** `everyday/guest/EverydayPanel.kt` differs from `everyday/native/EverydayPanel.kt` in its imports only; `EverydayApiTest` compares them at 0 differing pixels, light and dark, left to right and right to left, at density 1 and 2. `ContainersTest` runs the snackbar panels, `aSnackbarSentBeforeItsHostIsComposedShowsWhenItIs` among them, natively and as a guest. `LocalConfiguration` and `BackHandler` are Android's and have no desktop twin: their tests assert the documented behaviour. Google's samples: `keliver-compose-google-samples/report.md`.

**Described errors instead of "unresolved reference".** The rule: a name an ordinary Compose file writes either works or fails with the way out.
- 14 more packages are stubbed whole, except what is generated (`ui.input.key`, `ui.graphics.painter`, `ui.graphics.vector`, `foundation.relocation`, …), and `ViewModel`, `viewModelScope`, `viewModel()`, `collectAsStateWithLifecycle`, `PredictiveBackHandler` and `rememberLauncherForActivityResult` have a reason of their own.
- **Icons:** each icon of material-icons-core that `icons-core.json` does not list (`Icons.Outlined.Home`, `Icons.Default.ArrowBack`) names the listed one to use (`"stubs": true`).
- **`*Defaults` objects:** each public member the mirror does not have (`BottomAppBarDefaults.bottomAppBarFabColor`) says that the host makes it by name (`DefaultsMirror.describeRest`). It carries the stub marker, so mirroring it later is no API removal.
- **§45.5's list** changes with this: 15 call-record types of `ui.text.input` (`TransformedText`, `OffsetMapping`, the edit commands) now have a stub beside the record (before, Compose's name did not resolve), and `DpSize` and `DpOffset` are values classes instead of stubs: 91 stub, 89 values. Only the call-record modules' own signatures take the record of any of them (no widget, modifier or draw member does), so an alias stays additive.

**What an app author must write that Compose does not have: nothing.**

**Differences to know.** `LocalWindowInfo` and `LocalConfiguration` give the space the host gives the guest, which is the window where the content fills it; until the host has measured it, both give the window's size (`TreehouseContent` and `RedwoodContent` send it, on iOS the screen's if the window has none yet), and they are zero only with a host that sends no size. None of the four can be provided (`provides` is a compile error): the host lays out and draws, so a provided value would change only what the guest reads. `absolutePadding` reads the direction when the modifier is made: one kept in a `remember` or a top-level `val` keeps the direction it was made with.

**Needs the host after all, costed.**
| Item | Why | Cost |
|---|---|---|
| the outlined, rounded, sharp and two-tone icons | the host draws an icon by name from the list it was built with | no wire change: names in `icons-core.json`; the host grows by the icons linked |
| `BottomAppBarDefaults.bottomAppBarFabColor` and its siblings | the host resolves a member by the names it was built with | hours: a config entry, but only a host built with it resolves the name |
| `TextMeasurer.measure` | the answer is synchronous | not possible; `drawText` and `onSizeChanged` cover the usual cases |
| `onKeyEvent`, `onPreviewKeyEvent` | the handler answers at once whether it took the key | a described list of keys to take, about 1 day; a core level |

## 54. An app's own icons (`feat/own-icons`)

An icon file exported from Figma, Android Studio or an SVG converter (`ImageVector.Builder(…).apply { path { … } }.build()`)
compiles in a guest with its imports changed, and the host draws it with Compose's own renderer. Built before the freeze because
a host must know the form to draw it.

1. **Guest types (keliver-compose-values, Compose 1.12's names, parameters, defaults and order):** `ImageVector.Builder`
   (`addPath`, `addGroup`, `clearGroup`, `build`), the `path` and `group` extensions, `PathBuilder`, `PathNode`, `PathData`,
   `PathParser`, `addPathNodes`, `EmptyPath`, the `Default…` constants, `VectorNode`, `VectorGroup`, `VectorPath`, `PathFillType`,
   `materialIcon`, `materialPath`, and `rememberVectorPainter(image)`. `Icon`, `Image` and every parameter of type `ImageVector` or
   `Painter` take the result. The parser reads what Compose's reads, broken text included (`OwnIconParityTest`: a table and 20,000
   random strings).
2. **The wire (`ImageVectorCodec`, form `image-vector` v2).** An icon of a host's group stays its name, byte for byte. An own icon is
   an object: `{"s":[24],"n":"Home","p":["M10 20v-6h4v6l5.5-.25z"]}`. What has Compose's default is left out, a path filled with
   plain black is its SVG text and nothing else, and numbers have the fewest digits that read back as the same float.
3. **The host (`OwnIcons`, core-composeui)** hands each path's text to Compose's own parser and builds Compose's `ImageVector` once
   per icon, colours and tint; the newest 128 icons (and 500,000 characters of paths) are kept. Rows that draw one icon share one
   vector, so Compose's own vector cache works too. Colours of the theme inside an icon are resolved in the composition.
4. **Nothing throws in a frame.** An icon over a limit (1,000 paths and groups, groups 32 deep, 100,000 characters of paths,
   1,000 gradient colours, 0.1 to 4,096 dp), with a number that is none, or with a path that is no path is the host's placeholder
   (`Icons.Filled.Info`) and one report with the icon's name (an icon with none: the start of what it says) and the reason.
   So is a key or a value this version does not know, on the icon, a group, a path or a brush: a released host cannot be patched, and a
   newer guest's icon must not be drawn as something else in silence.
   Every number of a gradient is finite (`null` stays infinity), since a platform's gradient can throw while it draws, outside any
   catch. That holds for every brush on the wire, not only an icon's: elsewhere such a brush is transparent, with one report.
5. **Same-source proof (`OwnIconsTest`):** five exported shapes (a plain fill; strokes with a cap and join; two paths with alpha and an
   even-odd hole; groups with a rotation, a pivot, a scale and a clip; gradients with `autoMirror`), as they are, tinted, faded, through a
   painter, with a tint of their own and in the theme's colours: 0 differing pixels against Compose, left to right, right to left
   and at density 2.625.

**What it costs (`OwnIconParityTest` measures it).** On the wire the five shapes are 94 (a plain fill), 182 (strokes), 184 (two paths), 347
(groups and a clip) and 373 characters (gradients). An icon crosses with each element that draws it, when the element is made or its
icon changes; a recomposition that builds an equal icon sends nothing. 200 rows with the plain icon are 18,800 characters in all, and a lazy
list sends only the rows it holds. A detailed icon costs its path's length per row; a table of icons sent once would save that and needs a new
form, so it waits for a screen that needs it.

**Not in a guest, and how the author learns it.** The content form of `rememberVectorPainter` (`@Composable VectorScope`, a vector
composed by the app) is a compile error with the reason. So is `rememberAnimatedVectorPainter`; `AnimatedImageVector` is not declared,
so its import does not resolve. Reading `root` of an icon of the host's (`Icons.Filled.Home.root`) throws with the reason:
its paths are in the host. The editor's canvas does not draw an own icon, since Kotlin code of the app's makes it: the element stays
as code with that reason, and the device and the compiled preview draw it.
**What an app author must write that Compose does not have: nothing.**

## 55. Windows of screens that are not shown, `Dialog` and `Popup`, dates that cannot be picked (`feat/windows-and-dates`, KNOWN_BUGS U85, U86)

**Locks, one raise each:** core 36 to 37 (`Dialog` 134, `Popup` 135 and 136), material3-overlays 6 to 7, material3-pickers 2 to 3. (The new form `selectable-dates` v1 is named at values level 4: naming a form raises none, core's level gates it.)

1. **Every generated window opens through `GeneratedWindow` (core-composeui).** A renderer that `Emitter.isWindow` calls a window wraps its call to the real Compose function in it, so a new overlay in a schema gets the rule with nothing to add by hand (`WindowHostInputTest` reads the generated files). It composes nothing while the screen is not shown: `LocalRetainedHidden` (a hidden or a prepared entry; a stack nested in one is hidden with it), an inert shell (`LocalRetainedInert`), or `LocalContentShown` false (a cached frame covers the live content). What the renderer holds (the sheet's state, the guest's children) is outside it and stays; what the window's content saves with `rememberSaveable` goes to a holder around the window, because Android gives a dialog a registry of its own that would leave with it. A `TooltipBox` is not a window (it draws its anchor); it gets a state that reads as not visible meanwhile.
2. **`Dialog`, `Popup` (both), `DialogProperties`, `PopupProperties`** are core declarations and values classes with the constructor Compose has on every platform. `properties` of `AlertDialog`, `BasicAlertDialog`, `DropdownMenu`, `DatePickerDialog` and `TimePickerDialog` crosses with it. The wire holds only what differs from Compose's defaults; a name of a newer guest is reported and the others are kept. None is replayable in a frame.
3. **The date pickers' factories are hand-written on both sides** (`handWrittenFactories` in the config: the proxy, the lock's tags and the host's dispatcher stay generated), because `selectableDates` is guest code. `SelectableDatesQuestions` asks it: all years and 24 months (the one shown, the 12 before it and the 11 after) before the first message, then 6 months on each side a frame, published each time the number of answered months doubles. It is asked again when a composition brings another instance, and when state the rule read changes (whichever month read it). The answer (`SelectableDatesAnswer`, form `selectable-dates` v1) is the selectable years as ranges and one 31-bit mask per month, each distinct mask once. The host gives Compose a `SelectableDates` that says yes only to what the answer says yes to; a month outside it, an unreadable answer, or an unreadable `yearRange` is no. A new answer is a new instance, which Compose's own factory gives to the state it already made, as it does with an app's changed rule. A date outside the range throws in the guest, as Compose does; on the host the same argument is reported and left out. A new instance, and a change of state the rule read, start from no answers: a month nobody asked this rule about is never a yes. So a rule written in the call without `remember`, on a screen that keeps recomposing, has answers only for the first 24 months. A throw is the app's for the month shown and a reported no for any other.
4. **Back inside a window: one hidden event, `windowBack`, tag 1001 on every window widget** (`WINDOW_BACK_TAG`, next to `modifierEvent`'s 1000; besides windows only the four `contentBack` widgets of §32.1 have it). Guest: the window's slots provide a back dispatcher of their own (`WindowBack`), so a `BackHandler` in them registers there and not with the screen; the event is non-null while one of them is enabled. An event crosses as its presence, so that is the flag too. Host: `GeneratedWindow` takes the event, and each slot of the window composes a `BackHandler` of the platform (`WindowBackHandler`: activity-compose on Android, navigationevent elsewhere), enabled while the event is there, before the content. It is in the window's own content, so it stands in the order Compose gives a handler written there, on every platform. A press runs the newest enabled handler of the guest; if there is none any more (the second of two quick presses) the guest does what the window would have: `onDismissRequest`, unless the properties' `dismissOnBackPress` is false, or the window is a `Popup` that is not focusable: natively back is the screen's there, and never dismisses it. (That one press then does nothing; it does not go on to the screen, as it would natively.) With no handler inside, nothing is sent and back is the platform window's alone. The host's own back (a retained stack's, a reveal's) is off inside a window: its dispatcher is the screen's.
5. **No window for a frame in an entry with sections.** A section registers with its entry while the content composes, so a window composed before it cannot know that the entry is held. In an entry that declares its state (only a stack with prepared kinds does) a window opens one frame after the composition it appears in, when the container has read its entries again.
6. **A window has a focus manager and a keyboard controller of its own, as in Compose.** `LocalFocusManager` and `LocalSoftwareKeyboardController` read inside a window run on a widget of that window (`LocalGuestWindow`, `ChannelScope.window`): `moveFocus(FocusDirection.Down)` from a dialog's `TextField` goes to the dialog's next one, not to one of the screen behind it. The commands' channels are per window for these two only; a link, a clipboard text or a haptic sent as its dialog closes stays the composition's, so it still runs. Between a window's keyboard and those there is therefore no order. A window that closes takes the commands nothing could carry yet with it. Nothing on the wire changed.
7. **A default that is internal to Compose is left to Compose.** `DropdownMenu`'s `properties` is `DefaultMenuProperties`, `internal expect`. The config names a stand-in with `host:omit`: the guest sends an explicit value always, the stand-in never, and the renderer then calls Compose without the argument.

**What an app author must write that Compose does not have: nothing.**

## 56. Sticky headers and grid spans (`feat/sticky-and-span`)

Built before the freeze because a host has to know both to draw them. **One raise: core 39 to 40** (new properties with a default, no new widget). Ordinary Compose code: `stickyHeader(key, contentType) { index -> … }` in `LazyColumn`, `LazyRow`, `LazyVerticalGrid` and `LazyHorizontalGrid`, and `span` on every `item`, `items` and `itemsIndexed` of the grids (`GridItemSpan`, `maxLineSpan`, `maxCurrentLineSpan`) and of the staggered grids (`StaggeredGridItemSpan.FullLine`, `SingleLane`). An app author writes nothing that Compose does not have.

**What the two have in common.** The host's Compose asks about items the guest never composed: which header is stuck (an item perhaps thousands of rows before the window), and the span of every item up to the last (to find an item's line). It asks while it measures, and cannot wait for the guest (K13). So the guest says it for ALL items, in advance, as text in a property (form `lazy-runs` v1, `LazyRuns`): runs `value*count` with commas between them.

| Property | On | What it holds | Sent |
|---|---|---|---|
| `content.sticky` | lists, grids | the indexes that stick, as gaps: `0,10*99` is a header every ten items | when the headers change, never for a scroll |
| `content.pinned` | lists, grids | which sticky headers outside the window are among the children | when the window moves past a header |
| `content.spans` | grids, staggered grids | the cells each item takes, 0 for the whole line; a last run of 1s is left out | when a span changes, never for a scroll |
| `content.lanes` | grids | an event: the cells of a line, as the host laid the grid out | only when a span reads the line and the cells are `Adaptive` or `FixedSize`; on the first layout and when it changes |

**Sticky headers: the host sticks, the guest keeps the right headers composed.** The host declares each of those indexes with Compose's own `stickyHeader`, so the sticking, the push by the next header and the drawing order are Compose's. The children are the pinned headers before the window, the window, and the pinned headers after it, in item order; `content.before` and `content.after` still count the items outside the window. `pinnedHeaders` (LazyDsl.kt) decides which:
- the last header before the window, always, from the first composition: it is the one stuck when the list starts or jumps there;
- four on each side once the host has reported: a drag brings those before a report is answered;
- **on a fling, every header it passes.** The host predicts where the fling ends and says so as it starts (NF1) with offset -1 (§45.9; now also to a guest whose list has sticky headers); the guest then composes the headers between where the list was and where it will stop, starting with the one stuck now. At most 32 on a side: of more, the first eight and those nearest the end. A fling that passes more sections than that shows a placeholder in the header's place for those in the middle, never another section's header. An animated scroll from the guest does the same until the host's first report of where the list is on the way (U88); an instant one passes nothing and pins nothing.

Two host readings had to change, because Compose lists the stuck header among the visible items although it is not where the scroll is: the viewport's first item (`inPlace`: else the window would stretch back to the header, which is what moves the guest), and the geometry a fling's prediction walks.

**Spans.** The guest evaluates every `span` when the content block changes (a `derivedStateOf`, as Compose's own item provider): a window that moves evaluates none. It fills the lines as Compose does (an item that does not fit starts the next line and keeps the span it answered), so `maxCurrentLineSpan` is right. `maxLineSpan` is the count of `GridCells.Fixed`, known at once. Of `Adaptive` and `FixedSize` it depends on the host's width: until the host says it, it is a large number, so `GridItemSpan(maxLineSpan)`, by far the most common use, is a whole line on the first frame; other arithmetic (`maxLineSpan / 2`) is right one round trip later, and again after a rotation. A `span` that answered the whole line is sent as 0, so it stays a whole line on any width.

**What 10,000 items cost** (`GridSpansTest.tenThousandItemsAreEvaluatedOnceAndNotForAScroll`): 10,000 evaluations when the content changes, 0 for a hundred window moves; a wide item in every ten is 6 KB of text, once. The worst case, a span that changes with every item, is 2 characters an item (20 KB). The host finds an item's span by binary search in the runs, and counts the lines only when a fling asks, once per content.

**Unknown to the other side.** A text a host cannot read is reported once and counts as none: the headers scroll away as rows, each item takes one cell (`LazyShapeTest`). Pins that do not fit the window are reported, and the children are taken as the window. A host built before level 40 does not load a bundle that says it needs 40 (§33); one that draws such a guest anyway reports the properties it does not know and shows each pinned header as one more row. A frame (NF5) holds a list's first rows only and may name headers it does not have: ignored.

**Compared with Compose** (`LazyHeadersAndSpansTest`, a guest and a native panel that differ in their imports only, side by side): the texts in view and their bounds after scripted scrolls, for a list (with content padding too), a row, a grid with headers, every kind of span, `Adaptive`, a horizontal and a staggered grid; and a fling that both take finger by finger over tens of sections while the guest answers once in eight frames: the headers in view are the native ones on every frame.

**Not done.** `contentType` is accepted and not sent, as for every item. A staggered grid has no `stickyHeader` in Compose either. The portal's editor does not write `stickyHeader` or `span` (its recognizer keeps such a block as code).

## 57. A host report is one event, and only the newest position waits (`feat/host-reports-one-event`)

Built before the freeze because it is a form on the wire. A **host report** is what a host-side modifier tells the guest's lambda: words (each an `Int`, 0 or more) and then the lambda's handle, on the widget's `modifierEvent` (§41). Every word used to be an event, so a Zipline call, of its own: a `Modifier.onGloballyPositioned` in a scrolling column sent **1,260 calls in 60 frames** (`SizeCallbacksTest.sixtyScrolledFramesSendOneEventEach`), and a guest on a cheap phone fell behind the finger. It is now 60. A `ScrollState`'s fields (§45.9) travel the same way.

1. **The wire form.** `Event(id, tag = -1000, args = [-1 - w0, -1 - w1, …, handle])`: the event's tag NEGATED, which no schema can have, means "this event, once per argument". The guest's adapters (`DefaultGuestProtocolAdapter`, and `FastGuestProtocolAdapter` in Zipline) call the widget's event once per argument, in order, with no guest frame between two calls, so nothing above them changed: the modifier chain's sink reads the words and the handle as it did (§41.3's generations included). Nothing in a lock changes: no widget, modifier, property or value form is new.
2. **How it is made.** `EventReport.send(sink, words, handle, merge)` (keliver-widget, `@RedwoodCodegenApi`) calls the widget's callback as before; the host adapter's sink collects those calls and sends one event. A callback that is not the adapter's (a test's) still gets them one by one. In core-composeui every sender goes through one function, `report` (`HostReports.kt`), an interaction state (§46b) included.
3. **What a newer report does to one the guest has not taken yet** (`EventReportMerge`, said where the report is sent). The host keeps at most one undelivered report per element of a chain (`UiEvent.supersedeKey`: the widget, the event, the handle with its generation).

| Report | Rule |
|---|---|
| `onGloballyPositioned`, `onPlaced`, `onSizeChanged`, a recorded draw's size | the newest replaces the older |
| a `ScrollState`'s fields, settled ones included | field by field: the newest of each |
| `draggable`: a delta | added to a waiting one that goes the same way; never across a turn, a start or a stop |
| `transformable`: a change | one change that stands for both: the zooms multiplied, the pans and the rotations added |
| `anchoredDraggable`: the state's snapshot | the newest replaces the older, unless the settled value differs (each value it settled at arrives) or the older one carries an offset or a velocity the newer leaves out |
| `draggable`'s start and stop, whether a transformation is in progress, `onVisibilityChanged`, focus, a semantics action, what a scroll command consumed, a command's acknowledgement | always delivered |

   **Why deltas may be added.** Compose's `onDelta` is given a distance, not a promise of how many calls: Compose itself gives one delta for all the samples of a frame. Only deltas that go the same way are added, because the usual callback clamps (`(offset + delta).coerceIn(0f, max)`): two steps the same way end where their sum ends, a step past the end and back does not.

   **Why a pinch's changes are, across a turn too.** The zoom is the ratio of two finger distances and the pan and the rotation are differences, so the product and the sums are what Compose itself gives for the two steps when its own thread was late for the first. The four numbers of a pinch jitter around "no change", so a rule that stops at a turn would hardly ever merge and the changes would pile up. What an author can see: a callback that clamps the scale, or that multiplies the pan by the scale, ends where native Compose ends after a slow frame, not where it ends after two quick ones.
4. **Order.** The queue is §45.9's (`SupersedingEvents`, treehouse-host), which list reports use too: a merged report stands LAST, where the newer one would, and takes over the older one's task. So what arrives is what was sent, in the order it was sent, less the reports a later one said again. Compose reports a frame's size before its position, and the size arrives first, however long an older position has waited (`HostReportsTest.aSizeArrivesBeforeTheNewerPositionOfItsFrame`). An event that is never replaced (a click, a system back, and each "always delivered" report) closes the queue: what was reported before a click is delivered before it, what comes after stays after, and the click waits behind at most one report per element. One case differs: a size that still waits is dropped when the same element reports a newer one, even with another element's position waiting between the two, so that position's callback reads the size from before the dropped one and is not called again unless its own element moves. (Keeping both there would deliver two reports per element to a guest that is behind whenever two elements report in turn, and a third size would drop one all the same.)
5. **An unknown form is harmless.** A guest reads a report only if every argument is an `Int`, the last one a handle (0 or more) and the others words (negative). Anything else is told to its mismatch handler (an unknown event, the negated tag) and left out whole, so no word of it is read into the next report. A kind the guest's modifier does not know (word 0 of a drag's, a transformation's or an anchored draggable's report, or a scroll field) is said once and left out. A guest from before this section does the first with every report: its generated widgets know no negative tag. A guest reads a report's words from the first and ignores those after the ones it knows, so a later host may append words. A command's acknowledgement is one word per command, its status 0 ran, 1 failed or 2 cancelled; 3 is not used, and a guest that gets it says so and takes the command as cancelled.
6. **The cached first frame.** `FrameRecorder` reads the handle, the last argument: a `@HostReport` modifier's report is not input, a drag's or an accessibility action's is.

**What an app author or a host developer must write that Compose does not have: nothing.** What an author can see: a guest that is behind gets fewer callbacks than native Compose would (the newest position, a sum of deltas, one change of a pinch); one that keeps up gets every one.

### 57.1 The guest's side: a slider's newest value, and a text that waits for a clear (built for 0.5.1; U91, U87)

§57 merges on the host, for a modifier's reports. A widget's own events (a slider's value, a field's text) were each a call that the guest
handled at once. `EventQueue` (keliver-treehouse-guest) now stands between Zipline and the widgets. It is in the bundle only: no wire, lock
or host change. The generated widget says what kind its event is (`newestIsEnough()`, `textIsAhead()`), before anything of the app's runs;
the queue decides what to do. An event that says nothing is handled at once, as before.

| Event | Decision | Why |
|---|---|---|
| `Slider` and `RangeSlider`, `onValueChange` | the newest replaces a waiting one of the same slider | it carries the whole value, and Compose gives one value for a frame's moves |
| `onValueChangeFinished` | always delivered; the waiting value goes first | the app saves the last value there |
| `TextField`, `OutlinedTextField`, `BasicTextField`, the search bar's `onQueryChange`: a text | never merged; waits for a frame if the app's state changed after what the host was last sent | the text was typed on what the host showed, and a clear must be drawn to be seen |
| `draggable`: a delta | not merged here | the host already sums what waits (§57), and only the same way: a clamping handler could tell a sum across a turn |
| `draggable`: start and stop | always delivered, in order | the app acts on each |
| `Checkbox`, `Switch`, `onSelect`, `onExpandedChange`, a sheet's `onDismissRequest`, clicks, keys | always delivered, in order | each is one act of the user |
| a remote object's report, positions, sizes, scroll | not merged here | §57 and §45.9 merge them on the host, field by field |
| an app's own component with an `onValueChange(Float)` | always delivered | the generator cannot know that it is a whole value and not a step |

`ValueEventDecisionsTest` reads every lock and fails for a value event with no decision.

**How a value waits.** It is held in a task posted behind the calls that already wait, so when the guest is behind, the newer ones arrive
first and replace it. Any other event, a frame, a system back, a save of the state and the end of the screen first deliver what waits. So
two sliders moved at once keep their order between them, and a guest that keeps up gets every value. Back, a save and the end of the
screen deliver the texts that wait too (`EventQueue.flush`): they came after those texts and must see them. In that one case a text can
still write over a clear that was not drawn, as in 0.5.0.

**How a text waits: versions, not time.** The queue counts the versions of the app's state: a write anywhere but in the field's own handler,
another event handled, and a change of field each make a new one. A text that arrives needs the version of that moment to be drawn. If the
host was sent it, the text is handled at once. Any frame counts as sending it, if Compose had heard of the change before that frame began
(a write takes a few tasks to reach the recomposer; a frame that comes sooner does not draw it). If the host was not sent it, the text and
all that comes after it wait, and the queue asks for a frame; when that frame's changes are sent, it goes on. So a clear on Send is sent with the count of the events before it, and the host's merge (§45.2, "the
chat case") puts the letter typed after Send into the cleared field. The field's own handler does not hold its next keystroke: a filter
or a cap behaves as in Compose. One write of its own does count: a `String` state that is empty after a text that was not (a chat field that
sends on Enter: `text = it; if (it.endsWith("\n")) { send(it); text = "" }`). The next text then waits for that clear like any other. A
state that changes all the time holds a text for a frame or two, not for ever.

**When a text waits though nothing was cleared.** After a change that no frame has drawn: one that nothing on the screen reads costs the
next text one frame, asked for by the queue. The same holds for the first text on a screen whose state changed without an event (data that
was loaded): until a field is used, the queue does not follow such changes, so that an animated screen pays nothing.

**What is not covered.** An app whose clear lands much later than the event (a delay, a request) has no version to wait for (§45.2 (g) and (m)).
A field that clears itself in its own handler is covered for a `String` state only: a `TextFieldValue`, or a text inside a class of the
app's, that is emptied there is not seen, and a text typed before the app drew that clear brings the sent text back, as in 0.5.0. A clear
to another text than the empty one is not seen there either. Nor is a clear that goes through a flow (a view model's `StateFlow<String>`):
the handler itself writes no Compose state.
While the host sends no frames (the app is in the background) a text that must wait does so until they return, or until back, a save or
the end of the screen.

**Tests:** `EventQueueTest` (the rules), `ValueEventsAskTest` (the generated widgets ask), `GuestEventsTest` in keliver-nav-testing (the whole
guest: a real text field, `Slider` and `Button`, frames, back, save, close), `ReconciledMergeTest` (the host's half of the merge).

**What an app author must write: nothing. What one can see:** a handler slower than the finger is called for fewer values.

## 58. The overlay widgets' last everyday parameters, and a question asked ahead (`feat/sheet-parts`)

**One raise each: material3-overlays 8 to 9, core 41 to 42, core-extras 13 to 14.** `ModalBottomSheet(properties = ModalBottomSheetProperties(…))`, `DropdownMenu(offset = DpOffset(…))` and `rememberModalBottomSheetState(confirmValueChange = { … })` were compile errors and are now Compose's own code.

1. **`ModalBottomSheetProperties`** is a values class with the constructor Compose has on every platform (`shouldDismissOnBackPress`, `shouldDismissOnClickOutside`; Android's `isAppearanceLight…Bars` are not in common code). As for a dialog (§55.2, §55.4), the wire holds only what differs from the default, and `windowBack` follows `shouldDismissOnBackPress`.
2. **`DpOffset`** crosses as its two `Dp`s.
3. **`confirmValueChange` is asked ahead.** The host needs the answer in the middle of a gesture and cannot wait for the guest (K13). But the question has few arguments, the entries of an enum. So the guest asks it for every entry (`AskedAhead`) and sends the answers with the state's arguments: `{"no":["Hidden"]}`, or nothing when all are allowed. It asks again when a state the question read changes. The host's lambda (`rememberAskedAhead`) answers at once from them, and says yes for an entry the guest did not name.
   - **A question that writes state** (`if (dirty) { asking = true; false } else true`, the usual "Discard the draft?") is run ahead in a snapshot that is thrown away, so nothing is asked of the user early. Its entries cross as `"tell"` too: when the host uses such an answer it reports the entry, under a field key below zero, and the guest runs the question again, for its writes.
   - **What differs from Compose.** (a) An answer is as old as the last message: a change of state and a swipe in the same frame may use the answer from before it. (b) What the question does besides Compose state (a call to a view model, a log line, a plain `var`) happens when it is asked ahead, not when the sheet moves, and not again when it does unless it also writes state. A question should read and write Compose state only; other work belongs in `onDismissRequest` or in `LaunchedEffect(state.currentValue)`. The KDoc of both functions, the agent guide's page and the adopter notes say so. No debug build warns of it: a question with such work looks the same from outside as one that is only asked again, so a warning would sometimes be wrong.
   - **The config names each argument** (`askedAheadArguments`), so a lock moves only when its group says so. An argument that is not an `(Enum) -> Boolean` with the default `{ true }` fails the generation. `rememberSwipeToDismissBoxState(confirmValueChange)` and `rememberDrawerState(confirmStateChange)` have the same shape and need one line each, and a raise of the core lock.

**What an overlay widget still lacks.** Uses are counted in Google's samples (`keliver-compose-google-samples/vendored`). The drag handles cross since level 8 (§5.1).

| Parameter | | State |
|---|---|---|
| `BottomSheetScaffold(scaffoldState)`, `rememberBottomSheetScaffoldState`, `rememberStandardBottomSheetState` | everyday, 4 uses | crosses, 6 below |
| `BottomSheetScaffold(snackbarHost)` | everyday | crosses, 6 |
| `SnackbarHost(snackbar)` with its `SnackbarData`, and `SnackbarVisuals` | everyday, 2 samples | crosses, 7 |
| `BottomSheetDefaults.DragHandle(…)`, `SearchBarDefaults.InputField(…)` | everyday, 0 and 3 uses | cross, 4 and 5 |
| `SearchBar(colors)`, `DockedSearchBar(colors)` | rare, 0 uses | cross, 4 |
| `RichTooltip(tonalElevation, shadowElevation)` | rare, 0 uses | cross, 8 |
| `TooltipDefaults.caretShape` (a tooltip's arrow) | rare, 9 uses, all in the tooltip samples | crosses, 8 |
| The search bars around a `SearchBarState` (`rememberSearchBarState`, `ExpandedFullScreenSearchBar`, the `InputField` with a `TextFieldState`) | newer, 3 samples | do not cross. Write `SearchBar(inputField, expanded, onExpandedChange)`, which does the same |
| `Popup(popupPositionProvider)` with a provider of the app's own | 1 sample | **impossible**: guest code in the middle of the host's layout. Write `Popup(alignment, offset)`, or a `TooltipBox` with one of `TooltipDefaults`' providers |

4. **`SearchBarDefaults.InputField` and `colors`.** The field is a text field like the others (§30): the guest owns the text, the host reconciles what is typed. `SearchBarDefaults.colors()` and `inputFieldColors()` are factories whose defaults are theme tokens. **What differs:** when the guest changes the text itself, the caret goes where Compose's own `String` overload puts it; the selection colours stay the host's; and Compose's field calls `onQueryChange` once more with the text the owner already has when the keyboard closes, the guest's does not. A field is not replayed from the cached first frame.
5. **`BottomSheetDefaults.DragHandle(…)`** is a widget that is a member of a `Defaults` object; its width and height (32 and 4 dp) are written in the config, because Compose's are internal tokens.
6. **`BottomSheetScaffoldState`** is in the guest what it is in Compose, a plain holder of a `SheetState` and a `SnackbarHostState` (`stateHolders`); only the sheet's state crosses, and the host makes the holder around it. `rememberStandardBottomSheetState` is a second factory of one remote class (`moreFactories`), named in the state's arguments, so that the host calls the right one; its `confirmValueChange` is asked ahead (3). `expand()`, `partialExpand()` and `hide()` are awaited commands. The guest calls the `snackbarHost` slot with its own `SnackbarHostState`. **What differs:** a sheet that starts `Hidden` is made with `skipHiddenState = false` on the host, whatever was passed (Compose refuses the other combination); the guest sends it so from the start, by the app's argument, so that the host keeps that one state wherever the sheet goes. A bundle from before level 9 gets Compose's default state, as it did.
7. **An app's own look of a snackbar** (`SnackbarHost(state) { data -> Snackbar(data, containerColor = …) }`, or any content). `SnackbarData` cannot cross as a slot's argument, since the host has it first (K7). So the host's `SnackbarHostState` stays the queue and the clock and Compose's `SnackbarHost` shows and fades; the guest hears which message is on show (`currentSnackbarData`, a field of the state), composes its content, and sends it under the message's name; the host draws it when that message is up. `performAction()` and `dismiss()` go back with the name, and do nothing if the message is no longer on show. An app's own `SnackbarVisuals` stays in the guest: its four values cross under a number, and `data.visuals` is the app's own object, extra fields included. `showSnackbar("Item deleted", "Undo")` goes the same way, so two messages that say the same are two, and a late tap on the first does nothing to the second. The two widgets are hand-written (`ExtraSnackbarHost`, `ExtraSnackbar`), the state's members are the config's `handWrittenMembers` (of `showSnackbar(message, …)` only the guest's half: its own command and tag stay on the host). `SnackbarHost(state)` without a slot is the generated widget, as before.
   - **What differs from Compose.** (a) The look appears one round trip after the message does. (b) Content on its way out is a kept copy: it follows no more state of the guest. (c) A frame with a message on show is not recorded for the cached first frame.
8. **`RichTooltip`'s elevations** are written in the config (0 and 3 dp, Compose's internal tokens). **`TooltipDefaults.caretShape(caretSize)`** crosses as a form of a shape that holds only the size (`{"caret":[16,8]}`); the host calls Compose's own function, because the arrow points at the anchor, which only the host's layout knows. Used outside a tooltip it is what Compose makes of it there. `TooltipDefaults.caretSize` is a copy of Compose's value.

The numbers copied from Compose in 5 and 8 are compared with the real ones by the tests below, so an update of Compose that changes one is seen.

`AlertDialog`, `BasicAlertDialog`, `Dialog`, `Popup(alignment)`, `DropdownMenuItem`, `ExposedDropdownMenuBox`, `PlainTooltip`, `TooltipBox` and `Snackbar` lack nothing that common code has.

**Compared with Compose** (a guest and a native panel that differ in their imports only; the pixels, and the semantics of every window: a dialog's, a sheet's, a menu's, a tooltip's): `SheetArgumentsTest` (how often a tap outside and back close each sheet; the draft that is refused, asked about, refused again and let go, by a tap and by a swipe; an answer one message old; the handles), `SearchFieldTest` (typed into, closed and expanded, with colours), `SheetStatesTest` (the sheet moved from a coroutine, one that refuses a finger, the scaffold's snackbar), `OwnSnackbarTest` (each answer reaches the caller of `showSnackbar`, two equal messages are two, a message leaves by itself, its content stays while it fades), `TooltipLookTest`. A control loses an argument on the way, and is seen. The shared `renderPair` compares every window's semantics too; the older overlay tests had no difference to show. Twelve more of Google's samples compile unchanged and are compared (`GoogleSamplesTest`): the nine with an arrow, two with an own snackbar, `SimpleBottomSheetScaffoldSample`.

**What an app author must write that Compose does not have: nothing.**

## 59. An app's own `VisualTransformation` (`feat/visual-transformation`)

Built before the freeze because a released host has to know the wire, and what to draw while the guest has not answered. **One raise of the core lock, 42 to 43** (one late, nullable property on the six text fields that take a `visualTransformation`; no new widget). A screen writes ordinary Compose: `visualTransformation = VisualTransformation { text -> TransformedText(AnnotatedString(…), object : OffsetMapping { … }) }`, a class of its own, or a remembered one. **An app author writes nothing that Compose does not have.**

**The problem.** Compose calls `filter` inside the composition that draws the keystroke. The host cannot call the guest there and wait (K13). So the guest runs the author's `filter` and sends its RESULT: the text shown, with its spans, and the offset mapping as numbers, for the exact text it was computed for. What is left is what the host draws in the frames between a keystroke and the guest's answer. Three ways were compared:

| | A card number, `4111` shown, the user types `1` (Compose shows `4111 1`) | Verdict |
|---|---|---|
| (a) the untransformed text until the answer | with `4111 1111` shown, a `1` gives `411111111`, then `4111 1111 1` | the whole text and the caret move twice for every keystroke, TalkBack hears two changes, and a mask of the author's own (`*` for each character) SHOWS THE SECRET for that moment. Rejected |
| (b) the last transformation carried over the edit | `41111`, then `4111 1` | right except beside a separator, where it is one separator off until the answer; the rest of the text stands still; a mask stays a mask |
| (c) results for the likely next texts, sent ahead | `4111 1` at once | right for every text that was sent ahead; says nothing about the others |

**Chosen: (c), and (b) for what (c) did not foresee.** (a) is never drawn. The host's rule is one pure function of the guest's text B, its wire, and the text X the field shows. No clock, no state, no memory of earlier frames: when the answer comes, X is B again and the function gives the author's own result.

**59.1 The wire** (`TransformedTextWire`, form `transformed-text` v1, values module; property `visualTransformationResult`, lock name `visualTransformation.result`, null by default):

- `{"t": text, "o": breaks, "i": breaks, "f": text, "v": [visible, …], "a": [entry, …]}`. `t` is the transformed text: a string, or `[text, [annotation, …]]` (§38) when it has spans. `o` gives a transformed offset for each original one, `i` an original offset for each transformed one, both as flat BREAKS `[at0, value0, at1, value1, …]`: from each `at` on, the value is `value` and goes up by one per offset; before the first break it is the offset itself. A card number costs `"o":[5,6,9,11]` and the like, a left-out one is the identity, and any mapping can be written. `f` is the original text the result is for; left out, it is the widget's own `value`.
- An entry is `[at, delete, insert, {t, o, i}, holes]`: the result for B with `delete` characters at `at` replaced by `insert`. Without `holes` it is for that text only (a backspace). With `holes` it is for ANY inserted characters of the same kinds (digit, letter, other) as those of `insert`: `holes` is flat triples `[k, j, form]`: transformed character `k` is the `j`-th inserted one as typed (0), in upper case (1), in lower case (2). An empty list is a mask: the inserted characters are not shown. **The first entry that is for the text shown is used**: one for a particular character goes before one for all of its kind.
- A `visible` is `[kinds, length, drawn, form]`, the guest's word that the filter hides nothing in a text that has characters of these kinds only (bits: 1 digit, 2 letter, 4 other) and at most `length` of them (-1: any number): its first `drawn` characters (-1: all) are shown in `form`, a hole's, and the others are left out. A card number's is `[7,-1,-1,0]`. **Left out, something may be hidden, and a host never draws a character as typed that no result was sent for.** So a guest that does not send it, or sends one the host cannot read whole, costs a moment's delay and not a secret.
- A host reads the first 64 elements of `v` and of `a` (`TransformedTextWire.MOST`): each entry costs it a text on every frame that is ahead of the guest, and a field needs a handful.
- Append-only: a reader leaves out keys and elements it does not know, and does not use an entry with a hole form it does not know, nor a `visible` with any number more than the four or a form it does not know. The decoder never throws: a wire that cannot be read is reported once, and the characters are drawn hidden rather than guessed.
- It is `@NeverCached`: typed text must not reach a stored first frame (NF5).
- `PasswordVisualTransformation(mask)` and `VisualTransformation.None` cross as before (the call record 641, and nothing): the host's own Compose runs them on every keystroke, with no round trip.

**59.2 The host** (`TransformedTextParams.kt`, core-composeui): a real `VisualTransformation` whose `filter(X)` is:

1. X is B: the author's result.
2. An entry is for exactly X (one with holes takes its characters from X): the author's own result for X. This is the usual case.
3. A `visible` holds for X: of B and the entries, the one with the fewest characters between the common start and the common end of its text and X is taken and the rest of the edit carried over. Deleted characters take what they show with them; inserted ones are drawn as `visible` says. Spans move and stretch.
4. Otherwise the filter may hide what was typed: the edit is carried over from B, and the inserted characters are drawn as the character before them is hidden (its `•`), or not at all where that one is visible or there is none. An entry is used in B's place only when none of its text can be read (two characters typed at once into an empty masked field are two `•`): one that shows a single digit says nothing of the digit's place in a longer text (the last four visible).

A character that B shows stays shown until the answer: the host does not know at which place the filter would hide it. A character that is not drawn is still in the text: the place where it would be maps to after it, so a tap at the end, or the End key, puts the caret behind it, and the start stays the start.

Offsets are clamped into the text and made to rise (Compose's own contract for a mapping) when the wire is read, so a wrong mapping (a guest's bug, a newer form) cannot throw inside Compose's layout or drawing. Compose throws for an `AnnotatedString` with paragraph styles that cross; the host leaves out the later one and reports it once, here and in every `Text` (`ParsedAnnotatedString`, `ParagraphOverlapTest`). `TextFieldMachine` (§45.2) did not change: it decides which text is shown and does not know of a transformation.

**59.3 The guest.** `VisualTransformation`, `TransformedText`, `OffsetMapping` (with `Identity`) and `PasswordVisualTransformation` are Compose's names, written once in the values module (`dev.keliver.compose.ui.text.input`). They replace the call-record classes, whose lock tags stay (`ADOPTED_GUEST_TYPES`, as `TextFieldValue`). The stub asks the author's `filter` as Compose does (once per text and transformation) and, once the field is on the screen, about the likely next texts around the caret: one and two more characters of the kind before the caret, after a sign one sign and one digit (each asked twice, with different characters, which shows where they land), and one and two deleted. That is seven calls for a keystroke. Where the filter hides some digits and shows others, whatever their place, two samples do not speak for the rest: each of the ten is asked by itself and sent as an entry for that text only. A `String` field's guest does not know the caret: it is taken from where the last two texts differ. Nothing is asked ahead for texts over 100 characters. An exception for a text nobody has typed is swallowed and that entry left out; one for the text itself is the author's, as in Compose. For a **wrong mapping** (an offset outside the text) Compose throws: on a debug host the guest throws the same message, a release guest reports it once and clamps.

**When it says `visible`.** Once per transformation object the filter is asked for four texts nobody typed: about sixty mixed characters (two scripts, both cases, signs, an emoji, an address, sixteen digits in a row), and sixteen, twelve and ten digits alone, the lengths of a card, an identity and a telephone number. One hidden character in a number, and nothing is claimed; one in the mixed text only, and at most digits are. If every character of the mixed text can be seen in its result, the claim is for all texts. If the filter throws for the letters or leaves something out, as one that takes numbers only does, the claim is for digits and, after one more question with a decimal point, for digits with signs, and only up to the longest number it took (sixteen, twelve, ten or, after another question, eight). Then every answer the filter gave for THIS field (its text and the ones asked ahead) is checked against the claim, on every message: one hidden character anywhere, and no claim is sent. The claim comes with the first message after the field is on the screen, not with the one that opens it.

**What fools it.** Hiding by place, length or kind is seen as soon as one of the texts above meets the condition: the last four visible, everything after the third character, all but the last typed one, only a complete card, identity or telephone number, only digits, only some of the digits. What is left is a filter that hides under a condition none of them meets: exactly eleven digits, a text that is one whole e-mail address, what follows a certain word, a single letter or sign that the mixed text does not have; and a remembered object that reads changed state, because the long texts are asked once per object. There a pasted (for a single letter also a typed) character is drawn in the clear until the answer, and for good if the guest has stopped. Where nothing at all may be seen for a moment, `PasswordVisualTransformation` runs on the host.

A lambda that is not remembered is a new object in each composition. With the same text it is asked five times (the text and the four above; up to seven for one that takes numbers only); when all answers are as before, the last message stands and nothing is sent.

**59.4 Compared with Compose** (`VisualTransformationTest`: one source for both sides but for the imports, `formatted/native` and `formatted/guest`): a card number in a `BasicTextField(String)`, an amount `$1,234,567.5` in a `TextField(String)` (every digit moves all the separators) and a date `25/12/YYYY` with the untyped part in grey in an `OutlinedTextField(TextFieldValue)`. The script types, deletes across a separator, taps into the middle, steps with the arrow keys, selects, types over a selection and pastes. After the guest's answer the drawn text, its styles and the selection are native Compose's after EVERY step. Before it:

| The guest answers | card, 38 steps | amount, 22 steps | date, 21 steps |
|---|---|---|---|
| each keystroke | 4 differ | 1 | 1 |
| every second one | 5 | 2 | 4 |
| every fifth one | 13 | 7 | 13 |

It lasts one trip to the guest and back, as long as a text formatted in `onValueChange` is drawn unformatted (not timed on a phone). What differs in that time (nearly always where a separator or a placeholder stands):

1. **A paste**: the first two characters are formatted, the rest runs on (`$7654321`, then `$7,654,321`).
2. **The first edit after a tap into the middle of a `String` field**: its guest is not told where the caret is (Compose's `String` overload does not say it either), so nothing was sent ahead for that place. The next edit there is foreseen. A `TextFieldValue` field knows its caret.
3. **The Delete key of a hardware keyboard**, and typing more than two characters ahead of the guest.
4. **A filter that treats particular characters otherwise** (a check digit in red, letters turned to digits): it is asked with samples. Where the samples disagree nothing is sent and the character is drawn as typed, without its colour, if the filter hides nothing, else as 59.2's rule 4 says; where they agree by chance the typed character is drawn as the sample was.
5. **A field that hides something, or whose first message ahead has not come yet:** an unforeseen character is a mask or missing until the answer (59.2, rule 4).
6. **A filter that takes numbers only:** a pasted text of more than sixteen characters (ten for one that reads an `Int`) is not drawn until the answer.

The other cases that were thought through:

- **A mask of the author's own.** Hidden by default (59.2, rule 4), also for TalkBack, which reads the drawn text, and also when the guest never answers. The earlier rule drew an unforeseen character as its neighbour and showed three things in the clear: a digit typed after `•••-` in a field that hides digits, a card number pasted into an empty field that shows the last four, and what is pasted after the visible `j` of `j***@x.com`. They are tests now, beside a property test over ten filters that hide by kind, place or length. What is left: the filters that fool the guest's questions (59.3), and characters that were already readable, which stay so for one trip more.
- **IME composition**: Compose underlines the composed range through the mapping, which is defined for every text the field can show. An autocorrected word is a deletion and an insertion at once: carried over.
- **TalkBack** reads the transformed text, as in Compose: one change for a foreseen keystroke, a second one when the answer moves a separator. With (a) it would be two for every keystroke.
- **Saved state, a field scrolled out of a lazy list and back, a retained screen**: the value and its result cross in one message, so the first frame is right. **A cached first frame** (NF5) holds neither: the field is empty there, also where the filter shows something for an empty text (`+91 `); that appears with the live screen.
- **Cost.** Seven calls of the author's `filter` for a keystroke (Compose: one, and one more in Material's decoration), eleven with a lambda that is not remembered (up to thirteen for one that takes numbers only), six more for one that hides some of the digits only, five to seven for a recomposition with a lambda that is not remembered and the same text, one when a field is opened. A card number's message with its four entries is about 430 characters (`TransformedTextQuestionsTest` prints it). A filter with side effects (a counter, a log) sees texts that nobody typed.
- **An annotated `value`** of a `TextFieldValue` field keeps its spans for the author's `filter`, as in Compose, and the result carries what the filter leaves of them.

**59.5 `OutputTransformation` and `InputTransformation` (not built).** The `TextFieldState` fields' `outputTransformation` can use this wire as it is: the guest would run it on a buffer and send the resulting text and mapping, with `f` (the text of a `TextFieldState` is the host's and moves without a message, so a result must name its text), and the host's own `OutputTransformation` would replay the replacements that the mapping describes. The property is new when it is built, so a 0.5.0 host does not draw it: a raise of the core level then. `InputTransformation` is another thing: it changes the TEXT, so it is the answer to an edit and not a way to draw it. `maxLength(n)`, `allCaps(locale)` and chains of them are Compose's own classes and could cross as recorded calls that the host runs, with no trip; an author's own filter there is what `setTextAndPlaceCursorAtEnd` after the edit is today (§30). Neither needs anything of a 0.5.0 host.

**59.6 The editor.** The portal keeps a field with a transformation of the app's own as code (its canvas cannot run the author's `filter`); the compiled preview and the device draw it.

**What an app author must write that Compose does not have: nothing.**

## 60. Last additions before the freeze: a screen names Compose's names (`feat/freeze-last`)

**What an app author must write that Compose does not have: nothing.** Each item below removes something of that kind, or replaces a bare compiler error with a sentence that says what to write.

1. **`RoundRect` and `CornerRadius` are Compose's own.** A screen imports both from `androidx.compose.ui.geometry`, as it does `Offset`, `Rect` and `Size`: pure Kotlin classes the guest has through Compose's geometry artifact. `RoundRect` was a call record a screen had to import from `dev.keliver.calls`, and it did not take Compose's `CornerRadius`. The recorded scopes now take Compose's class and write the same record as before (`roundRectWire`, `ScopeValueWire.kt`): the call with one radius when the four corners are equal, a `copy` that sets the other three corners otherwise. No tag, no host code and no level changed.
2. **Four more aliases** (`widgetAliases`): `Matrix`, `RenderEffect`, `BlurEffect` and `OffsetEffect` are `dev.keliver.compose.ui.graphics` names, so nothing a screen writes comes from `dev.keliver.calls` (`screenTypes` is empty). `BlurEffect(…)` is written by hand because its `TileMode` is the values module's; the two generated functions of that name are left out (`widgetAliasSkip`).
3. **`ProgressBarRangeInfo(current, range, steps)`** is a call record (tag 961, values level 7). `ClosedFloatingPointRange<Float>` is a type a record's argument can have; it travels as its two ends. `ProgressBarRangeInfo.Indeterminate` reads as Compose's (`current` 0, `range` 0..0, `steps` 0): a constant is a call, so its fields are written in the config (`constantFields`).
4. **A default that changes on purpose** says so in the config: `changedDefaults: {"<entry>#<parameter>": {"text": …, "reason": …}}`. The lock takes the new text and keeps the reason. Before, the only ways past the check were to say that the value was the same or to keep the old one. The level check (`scripts/keliver-lock-levels-check.py`) compares the recorded defaults with the base branch's, so a changed one without a reason fails there too. The hand-written `rememberDatePickerState` and `rememberDateRangePickerState` record their defaults like every generated factory.
5. **A value the guest does not have says what to write instead.** Three rules, all in the config:
   - `stubMessages` has a sentence for each value a screen is likely to reach for (the table);
   - the public constructors of a stubbed class with such a sentence are stubs too. Without them `GenericShape { … }` fails on the class stub's private constructor, and the reader sees an error about arguments;
   - `factoryOnly` (`androidx.compose.material3.*Colors`): the constructor of a class the guest makes with a `*Defaults` factory is a stub that names this group's factories: "Use ButtonDefaults.buttonColors(…), and name the colours you change."

   `"overloads": true` on a message says that the guest has the name and only some of its overloads are stubs, so the agent pages do not call `RoundedCornerShape` unsupported.

| A screen writes | The message says |
|---|---|
| `GenericShape { }`, `Outline.*` | `RoundedCornerShape`, `CutCornerShape`, or a `Path` drawn |
| `AbsoluteRoundedCornerShape`, `AbsoluteCutCornerShape`, `BiasAbsoluteAlignment`, `AbsoluteAlignment` | the start/end form |
| `RoundedCornerShape(8f)`, `CornerSize(8f)`, `CutCornerShape(topStart = 8f)` (pixels) | the Dp and percent forms |
| `ShaderBrush` and the `*Shader` functions | `Brush.*Gradient`, `AsyncImage` |
| `ColorMatrix`, `ColorFilter.colorMatrix`, `ColorFilter.lighting` | `ColorFilter.tint`, a `BlendMode` |
| `BrushPainter`, `BitmapPainter`, `ImageBitmap` | `Modifier.background(brush)`, `AsyncImage` |
| `Shadow(radius, …)`, `Modifier.dropShadow`, `Modifier.innerShadow` | `Modifier.shadow` |
| `FixedScale`, `ScaleFactor` | `ContentScale`'s constants, `Modifier.scale` |
| `Constraints`, `DpRect`, `IntRect`, `Velocity` | size modifiers; Compose's `Rect` and `Offset` |
| `FontFamily(Font(…))` | `FontFamily.named` |
| an `InputTransformation` of one's own | format in `onValueChange` |
| an `OutputTransformation` of one's own | a field with a value and a `VisualTransformation` (§59) |
| `TextSelectionColors`, `ModalWideNavigationRailProperties`, `RippleConfiguration` | leave it out |
| `ButtonColors(…)`, `CardColors(…)` and the other `*Colors(…)` | the component's `*Defaults` factory |
| `PathEasing`, `keyframesWithSpline` | `CubicBezierEasing`, `keyframes` |

`RoundedCornerShape` and `CutCornerShape` take every corner form of Compose's in dp and percent (`CornerBasedShape.kt`, guest only: they cross as the same four corners).

`ScreenNeedsNoOptInTest.aValueTheGuestDoesNotHaveSaysWhatToWrite` compiles one line for each, as a screen writes it, and fails when a line's errors do not name the replacement. None of these values is built: each can be added after the freeze at a new level.
