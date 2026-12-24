# The migration tool: legacy to the generated Compose API (MS4-31)

*Status: slice 1 (the mapping, its test, the tool's skeleton, one real screen set) and slice 2 (the coloured Button,
`TextField`, `OutlinedTextField`, `ListItem`, `Icon`, `Chip`, tabs and dialogs; positional arguments; the review items;
the recipes' real guest stubs; `RefreshableLazyColumn` compiled), and the picture comparison of the legacy and the
converted widgets and the reference app's two screens (the row's remainder 1, "The picture comparison" below). Plan row: `docs/MS4_PLAN.md`, MS4-31;
decisions Q13 (the tool is built on `portal-ingest`'s parse) and Q17 (legacy is not published at 0.5.0; this mapping is
the evidence that nothing is lost).*

Three legacy schemas have 98 members in all: `KeliverMaterial` (83: 62 widgets, 21 modifiers), `RedwoodLayout` (13) and
`RedwoodLazyLayout` (2). Each has an entry in one checked-in table, and the tool rewrites a legacy screen by reading
that table.

## Where things are

| What | Where |
|---|---|
| The table (data) | `portal-migrate/src/main/resources/dev/keliver/migrate/legacy-members.json`, and `legacy-params.json` beside it (each member's legacy constructor parameters in order: what a positional argument means) |
| The tool | `portal-migrate` (`Migrator.kt` the core, `Main.kt` the command, `ValueRules.kt` the named value rules, `IconNames.kt` the icons the guest has, `LegacySchemas.kt` the member enumeration) |
| The recipes | `migration-recipes` (app components, `legacy.recipes`); their real generated guest stubs are checked in as `migration-recipes-group/{schema,widget,compose}` (mirroring `app-components-fixture`), and the one GUEST recipe, `RefreshableLazyColumn`, is hand-written in `migration-recipes-group/compose` |
| The tests | `portal-migrate/src/test`: `MappingTest`, `MigratorTest`, `EndToEndTest`; the fixture compile is `compileTestKotlin` |
| The picture comparison | `migration-pictures` (unpublished): `src/legacyPairs` (legacy source), `src/test` (`PictureComparisonTest`, `known-differences.tsv`); `./gradlew :migration-pictures:test` |

**Why a JSON file.** The tool reads it at run time, the test reads it, and a reviewer reads its diff. A Kotlin table
would need a recompile to change a rule and could not be handed to a tool that is not this module. The table carries
only data: a rule that needs code (a value type, a chain) names a Kotlin rule the tool implements, and a test fails on
a name the tool does not know (`MappingTest.everyConvertNamesWhatTheToolImplements`).

**Why a module `portal-migrate`, not a `bin/` command yet.** The repository's pattern for a tool built on
`portal-ingest` is a `portal-*` JVM module that the tools bundle ships (the relay does this). The module has a `main`
(`./gradlew :portal-migrate:run --args="<screen.kt|dir>"`, `--write`, `--list-members <checkout>`). Putting it in the
tools bundle as `bin/keliver-migrate` (a launcher beside `keliver-publish`, the module's runtime classpath in the zip)
is MS4-32's first step, because MS4-32 is its first consumer outside this repository.

## The table's format

```json
{ "schema": "KeliverMaterial", "member": "Background", "kind": "modifier", "route": "generated",
  "imports": ["dev.keliver.compose.foundation.background", "…"],
  "generated": ["Box(Modifier.background(Color(-1)))", "…"],
  "convert": { "modifier": "background", "args": [{"from": "colorArgb", "rule": "color"}], "shape": true },
  "rule": "colorArgb -> Color(argb); the shape is the chain's CornerRadius…" }
```

- **`schema` + `member`** is the key (two schemas both have a `Size`). **`kind`** is `widget` or `modifier`.
- **`route`** is one of four (Q13's "generated API, an extras widget, or a named recipe", and **`dropped`**, added in
  the 2026-12-07 review: a member with no counterpart and no need of one):
  - `generated`: the call or modifier of the generated guest API (`dev.keliver.compose.*`). 87 of the 98 entries.
  - `extras`: a hand-written extra of the generated API (the lazy-list DSL, the modifier-event helpers). None needed
    one: `LazyList` maps to the generated `LazyColumn`/`LazyRow`, whose `items { }` DSL is already generated.
  - `recipe`: a named app component (MS4-11, §27 of `COMPOSE_GENERATOR_DESIGN.md`), for what Compose has no
    equivalent of. 9 entries, 9 recipes: 8 app components and 1 guest recipe (`RefreshableLazyColumn`), all compiled;
    none is pending any more.
  - `dropped`: `Reuse` (a reuse hint the legacy host ignored) and `SelectionTag` (the editor's geometry reporter,
    never in a checked-in screen). The tool removes the element and notes it; there is no recipe (the first slice had
    two identity-wrapper recipes, which only added app components to every adopter's group).
- **`generated`** is the code the entry maps to. **Every `generated` snippet is compiled** against the product's guest
  API by `:portal-migrate:compileTestKotlin` (a Gradle task writes one `@Composable` per entry from the table), so a
  target that stops compiling fails the build, and a wrong guess about the API is caught by the compiler, not by a
  reader. Recipe entries are compiled as app components instead (below). A `pending` entry is compiled by neither, and is
  listed in the test.
- **`imports`** are what the snippet needs; **`rule`** is the rule in words, including the value-type rules and what is
  not an exact counterpart; **`convert`** is what the tool rewrites today (absent: the tool reports the call).
- **`convert` shapes**: `fn` (a widget renamed, with `args`: a legacy property to a generated parameter, an optional
  `rule`, an optional `default` for a nullable handler Compose wants non-null; `label` puts a `String` property into a
  `Text(..)` content slot; `trailing: children` keeps the trailing lambda; `buttonStyle` turns `containerArgb`,
  `contentArgb` and `cornerRadiusDp` into `colors = ButtonDefaults.buttonColors(..)` and `shape = RoundedCornerShape(..)`;
  `special` names a converter in code for a widget with several slots or literal rules: `textField`,
  `outlinedTextField`, `listItem`, `icon`, `chip`, `alertDialog`); `layout` (`row`, `column`, `box`, `spacer`,
  `lazy`: the layout rules below, in code); `modifier` (an element of a `Modifier` chain, with `shape` taking the
  chain's `CornerRadius`); `layoutModifier` (`margin`, `size`, `flex`, … in code); `recipe` (the call stays, the import
  moves). **`reported`** (on an entry with no `convert`) is the reason the tool leaves the member to a person although
  its target compiles; it is what the report prints, and `EndToEndTest.whatTheToolStillReportsSaysWhyAndWhichRowUnblocksIt`
  pins each one.
- **Named value rules** (`ValueRules.NAMES`): `verbatim`, `dpInt` (`8` to `8.dp`), `color` (`Color(argb)`),
  `roundedShape`, `percentFloat`, `toFloat`; the legacy `Dp(12.0)` becomes `12.dp`.

## RedwoodLayout's value types

| Legacy | Rule |
|---|---|
| `Constraint.Fill` on `width`/`height` | `fillMaxWidth()` / `fillMaxHeight()` in the modifier chain |
| `Constraint.Wrap` (the default) | nothing |
| `Margin(all/horizontal/vertical/start/end/top/bottom)` | `padding(..)`. Positional `Margin(a, b)` is refused: the forms are ambiguous. `Margin.Zero` adds nothing. **Where it goes depends on whose property it is, see "Order" below** |
| `MainAxisAlignment` (Row `horizontalAlignment`, Column `verticalAlignment`) | `Arrangement.Start/Top, Center, End/Bottom, SpaceBetween, SpaceAround, SpaceEvenly` |
| `CrossAxisAlignment` (Row `verticalAlignment`, Column `horizontalAlignment`) | `Alignment.Top/CenterVertically/Bottom`, `Alignment.Start/CenterHorizontally/End`. **`Stretch` is refused**: Compose has no stretch |
| A Box's two `CrossAxisAlignment`s | `contentAlignment = Alignment.TopStart … BottomEnd` |
| `Overflow.Scroll` | `Modifier.verticalScroll(rememberScrollState())` (Column) / `horizontalScroll` (Row); `Clip` nothing; a Box refuses it. **Converted since MS4-29c** (the editor reads the `rememberScrollState()` call as a code reference) |
| `onScroll` | refused: no Compose counterpart on a Column |
| `Flex(v)` | flex-grow `v`, shrink 1, **basis 0**: exactly `weight(v)` (fill = true). Noted so the screen is checked against the screenshot. `v <= 0` is refused |
| `Grow(v)` | flex-grow `v`, no shrink, auto basis (content size plus the free space): `weight(v)` too. Exact for one grower, which is the push-apart idiom `Spacer(modifier = Modifier.grow(1.0))` (a `fill = false` weight would leave it 0 wide); with several growers of different content sizes the shares differ. Noted |
| `Shrink(v)` | **no counterpart**: dropped, with a note (a Compose child already receives the remaining space as its maximum) |
| `Width`/`Height`/`Size` (`Dp(x)`) | `width(x.dp)`, `height(..)`, `size(w.dp, h.dp)` |
| `HorizontalAlignment`/`VerticalAlignment` | refused: `align` is scope-bound in the generated API; written by hand |
| `Spacer(width, height)` | `Spacer(modifier = Modifier.width(..).height(..))` |

**Order (the legacy host's, from `ComposeUiBox`, `flexboxHelpers.kt` and `KeliverVisualModifiers.kt`).**
- A **container's own properties** (`Row`, `Column`, `Box`, `LazyList`: `width`, `height`, `margin`, `overflow`): the
  author's `modifier` first, then fill, then scroll, then `padding(margin)`. The container's margin is INSIDE the drawn
  area, so a background, border, clip or click area on a container with a margin covers it, and a background is outside
  the scroll.
- A **child modifier** (`margin`, `width`, `height`, `size`, `flex`, `grow`) is a Yoga node property: legacy applies it
  whatever its place in the chain, while the material modifiers run in the written order inside the node. The tool
  moves them to the FRONT: `padding`, then `width`/`height`/`size`, then `weight`, then the rest in order
  (`Modifier.background(c).grow(1.0).margin(m)` becomes `Modifier.padding(..).weight(1f).background(Color(c))`). Two
  `margin()` or two `grow()` in one chain are refused.
- **Reported, not converted (M2):** a child `Margin` or `Size` modifier whose widget is a direct child of a legacy
  **Box** was ignored by the host (a TODO in `ComposeUiBox`), so the tool reports it instead of turning it into space
  that was never there (`MigratorTest.aChildMarginOrSizeInsideALegacyBoxIsReportedNotConverted`). The author deletes it,
  or writes the spacing they now want. A Box's OWN `margin = ` property is converted as for any container.

A `Modifier` chain is converted as a whole, because the legacy host shaped `Background`, `Border` and `Shadow` by the
chain's `CornerRadius` wherever it stood: `Modifier.background(c).cornerRadius(8)` becomes
`Modifier.background(Color(c), RoundedCornerShape(8.dp)).clip(RoundedCornerShape(8.dp))`.

## The recipes

A recipe keeps the legacy name and parameters, so a converted screen's call site is unchanged and only its import
moves, to the recipes' guest package (`dev.keliver.legacy.recipes` by default; the adopter copies the recipes it uses
into its own commonMain, as `@KeliverAppComponent` functions, and the app's build generates the group). Sources are
ports of the legacy host renderers (`keliver-material-composeui`), which already called the real Material 3.

| Recipe | Legacy member | Notes |
|---|---|---|
| `StyledText` | `StyledText` | 14 properties, ARGB ints, `0` unset, `colorRole` |
| `StyledBox` | `StyledBox` | 23 properties; the two list properties cross as comma-separated Strings |
| `RichText` | `RichText` | `spans` crosses as one String (`text|b,c=-65536;…`) |
| `AnimatedBorder` | `AnimatedBorder` | five effects; `colorsArgb` as a String |
| `Shimmer`, `Theme` | `Shimmer`, `Theme` | |
| `GradientBackground` | `GradientBackground` (modifier) | a wrapper: **verified** that the generated `Modifier.background(brush)` does not take a guest-made gradient (`Brush.verticalGradient` returns the recorded-call `Brush`) |
| `BlurBox` | `Blur` (modifier) | `Modifier.blur` is not in the generated API |
| `RefreshableLazyColumn` | `RefreshableLazyList` | a GUEST recipe (below); converted with the lazy list, so under `--accept-rawcode` |

**Compiled as app components (MS4-11's route).** `migration-recipes` applies `dev.keliver.app-components`;
`generateKeliverAppComponents` is the acceptance (it refuses a recipe that cannot cross: a list, an app type, a
non-public function), and `check` depends on it. The two lock files (`keliver-app.lock.json`,
`keliver-app-root.lock.json`) are checked in, so a recipe that leaves the scan or whose signature changes is refused as
removed. It generates 8 components (core at 10, the group at 100).

**The real generated guest stubs (slice 2, review L6 and the "guest stubs" item).** The group's schema and guest stubs
are checked in as three modules, mirroring `app-components-fixture` (`migration-recipes-group/schema`, `widget` and
`compose`; the host renderers and the app root still go to `build/`), so `:portal-migrate`'s tests compile the converted
screens, and every recipe entry's `generated` snippet, against the recipes' REAL generated guest API (the Redwood layers
included), not a copy of its signatures. ci.yml's `:migration-recipes:checkKeliverAppComponents` fails when those files
are stale. `MappingTest.theRecipeEntriesAreExactlyTheLockedAppComponentsPlusTheGuestRecipe` asserts the stubs hold
exactly the table's 8 app-component recipes. (Not yet: the group's host module, `composeui`, which MS4-32 needs when the
reference app renders a recipe on the device.)

**`RefreshableLazyColumn`, compiled (slice 2).** `PullToRefreshBox` around a `LazyColumn`, with the generated
`PullToRefreshDefaults.Indicator` (PR #408's guest `Indicator`, in the `indicator` slot, `Modifier.align(TopCenter)` as
Compose's own default) and `pullRefreshContentColor` as the indicator's colour. It is GUEST code (its `content` is a
`LazyListScope` block, which cannot cross an app component), so it is hand-written in
`migration-recipes-group/compose/src/commonMain/kotlin/dev/keliver/legacy/recipes/RefreshableLazyColumn.kt`, in the
same package as the generated stubs, and an adopter copies it into its own guest sources. The tool converts
`LazyColumn(refreshing = .., onRefresh = .., pullRefreshContentColor = 0x..u)` to it, with the lazy list (so under
`--accept-rawcode`, the content being RawCode on ingest); a refreshable `LazyRow`, a variable colour and
`horizontalAlignment` are reported. The mapping's counts are unchanged (87 generated, 9 recipes, 2 dropped), and the
pending list is empty (`MappingTest.theOnlyPendingEntriesAreTheListedOnes` keeps the mechanism).

## What the tool does

`keliver-migrate [--write] [--accept-rawcode] [--recipes-package <pkg>] <screen.kt | dir>`: for each file, ONE `portal-ingest` PSI parse;
the output is the parse tree's own text with a converted call, or a converted `Modifier` chain, substituted for its
node. Everything outside a converted call (comments, blank lines, other code) survives byte for byte
(`MigratorTest.everythingTheToolDoesNotTouch…`); **inside** a converted call the argument list is rewritten, so a
comment between its arguments is KEPT but moves (L3, slice 2): the call is then written one argument per line with the
comments first, in their order, because a comment cannot stay beside an argument that was renamed or dropped (the same
for a comment inside a `Modifier` chain, which goes right after `Modifier`;
`MigratorTest.commentsInsideAConvertedCallAndChainSurvive`). A legacy call nested in a converted call's lambda is
converted by the same pass. Imports are rebuilt from what the conversion needed: a legacy import (widget, modifier, `dev.keliver.ui.dp`,
`dev.keliver.Modifier`) is dropped when nothing legacy uses it any more, and kept for a name that failed.
`--recipes-package` is the package the app copied the recipes into (default `legacy.recipes`); the recipes' guest stubs
are `dev.keliver.<pkg>.<Recipe>`.

**What counts as legacy.** A file is converted only through its legacy imports: a `Modifier` chain is legacy only in a
file that imports `dev.keliver.Modifier`, a widget only through an explicit import of a legacy package. So a second
run changes nothing (`MigratorTest.runningTheToolTwice…`). A **Jetpack Compose file** (`androidx.compose.` imports
other than `androidx.compose.runtime.*`) is left as it is and REPORTED once (exit 2): it is not this tool's input, and
it does not compile in a guest as it stands ([moving a Compose screen](MOVING_A_COMPOSE_SCREEN.md)). A **star import** of a legacy package, an **aliased** one, and a **fully qualified** legacy name are not
resolved: each is REPORTED (exit 2), never a silent no-op.

**What it refuses (it reports, and leaves the call as written).** Exit status 2 when anything was reported; the report
names the line, the member and the reason.

- **Positional arguments (M7, slice 2) are converted**: the legacy order is the schema's constructor order
  (`legacy-params.json`, which `MappingTest.theParameterOrdersAreTheSchemasOwn` checks against the schemas' sources),
  and the one place after the properties is `modifier` (where Redwood's generated composable puts it), so `Text("a")`
  is `Text(text = "a")` and `Button("Go", false, { })` names its three. What stays refused: one more positional
  argument than that, a positional `Margin(a, b)` (its forms are ambiguous), and the recipes' calls, which keep the
  legacy call as written (name the arguments there).
- **A property it has no rule for**, or whose rule needs a value it cannot read (`width = someVariable`, a colour or a
  radius that is a variable: the legacy host's 0 means unset, which cannot be decided before run time).
- **A call whose name fails once fails everywhere in the file**: the legacy and generated functions share their names
  (`Column`, `Text`, …), so one import cannot serve both.
- **`Stretch`, `onScroll`, `Overflow.Scroll` on a Box, `Flex(0)`, the lazy windowing properties** (`itemsBefore`,
  `onViewportChanged`, `scrollItemIndex`, `state`), a determinate progress indicator (**no generated counterpart:**
  the generated overload that takes a value is an error stub until MS4-51b or MS4-20), a child `Margin` or `Size` of a
  Box (M2: the legacy host ignored it), and the entries with no `convert` yet.
- **What compiles but ingests as RawCode is reported, not emitted** (the M5 gate found each of these, and the tool never
  emits a screen that would fail D14's 0-RawCode bar). **MS4-29c made the editor read `Overflow.Scroll`'s
  `verticalScroll(rememberScrollState())`, `LazyColumn`/`LazyRow` content (`item`/`items`/`itemsIndexed`),
  `animateContentSize()` and `Color(-1)`, so the tool now converts the first three** (the fixtures hold them,
  compiled and ingested at 0 RawCode). What stays reported: a **refreshable** lazy list (the recipe is an app component and
  its `LazyListScope` content cannot cross one; `--accept-rawcode` still converts it). **MS4-29d made the editor read
  `GridCells`, a grid's `item`/`items` content, `rememberPagerState { n }`, `rememberModalBottomSheetState(..)`,
  `KeyboardOptions(..)`, `AsyncImage`/`IconButton`'s overload pick and `padding()`, so the tool now converts**
  `AsyncImage` (url, scale, width/height, click; **reported:** a non-zero `blurDp`, a non-zero `tintArgb` (`ColorFilter` is a
  hand-written value the portal reads as RawCode), a `fillWidth` that is a variable), `IconButton`, `LazyVerticalGrid`/`LazyHorizontalGrid` (a literal count as
  `GridCells.Fixed(n)`, each child call an `item { }`; **reported:** a block statement that is not a widget call, a count that
  is not a literal) and `OutlinedTextField`'s `keyboardType` 1–4 (number, decimal, email, phone). **What still waits**
  (the reason is in the table's `reported` field and in the report): `HorizontalPager`/`VerticalPager` (the legacy children
  are N pages and the generated pager has one page lambda, so the pages need a `when (page)`, which the portal reads as
  RawCode; the editor reads the pager's `state` and page lambda now), `BottomSheet` (the state reads; the legacy host also
  fully expands, lifts above the keyboard and slides out: behaviour the author writes), `DropdownMenu` (it writes an index into
  the author's handler), `OutlinedTextField` with `keyboardType = 5` (password: the legacy host also masked the text with
  `PasswordVisualTransformation`, which reads as RawCode), and an icon that is not in icons-core (MS4-19's extended group,
  with an app allowlist). **A literal Button colour is no longer reported (slice 2):** MS4-17i's ingest reads
  `ButtonDefaults.buttonColors(..)`, so `containerArgb`/`contentArgb` (0 = the theme's, adds nothing) and
  `cornerRadiusDp` convert; only a colour or radius that is a variable or an expression is reported. A colour literal is written in the hex form the editor reads
  (`-1` becomes `Color(0xFFFFFFFF)`; `Color(-1)` reads too since MS4-29c), and a literal `rotate(5)`, `alpha(50)` or `scale(110)`
  becomes `5f`, `0.5f`, `1.1f`.

### The system bars (the 0.5 line)

The tool rewrites screens, not hosts, and it adds no inset modifier. A 0.5 host is edge to edge where a 0.4 host
padded the root, so after converting, give each screen's root `Modifier.safeDrawingPadding()`, or in a `Scaffold`
`Modifier.padding(innerPadding).consumeWindowInsets(innerPadding).imePadding()` (`imePadding()` for a keyboard), or set `keliver.padRoot=true` (iOS `PAD_ROOT`) in the host. A run that changed any file prints one
line saying so (`EdgeToEdgeNoteTest`). More in docs/ADOPTER_NOTES_0.5.0.md, "A 0.4 app".

## What the slice-2 conversions write (and what differs from the legacy screen)

| Legacy | Written | Notes for the screenshot check (MS4-32) |
|---|---|---|
| `Button(text, containerArgb, contentArgb, cornerRadiusDp)` | `Button(onClick, colors = ButtonDefaults.buttonColors(containerColor = Color(0x..), contentColor = ..), shape = RoundedCornerShape(n.dp)) { Text(..) }` | the legacy host always added `fillMaxWidth()` inside the button's own node |
| `TextField(text, placeholder, onValueChange, align)` | `TextField(value, onValueChange, placeholder = { Text(..) }, singleLine = true)` | **`align` other than 0 is REPORTED** (M4): `TextStyle(textAlign = ..)` alone resets the font size to 14sp and loses the placeholder's alignment, and the editor's value table cannot express the legacy `LocalTextStyle.current.copy(textAlign = ..)` yet (MS4-29) |
| `OutlinedTextField(..)` | `OutlinedTextField(value, onValueChange, label/placeholder/supportingText slots, leadingIcon = { Text(..) }, isError, singleLine, maxLines, shape, colors = OutlinedTextFieldDefaults.colors(..))` | `leadingText` stays a `leadingIcon` slot, as the legacy host drew it (Compose's `prefix` shows only while focused); `maxLines = 1` is written when `maxLines` is absent and `singleLine` is not the literal `true` (the legacy default; Compose's is unbounded) |
| `ListItem(headline, supporting, overline, leadingIcon, trailingIcon, onClick)` | `ListItem(headlineContent = { Text(..) }, .., leadingContent = { Icon(..) }, modifier = <author's>.clickable { .. }.fillMaxWidth())` | **M2 (also `OutlinedTextField`'s label/placeholder/supporting/leading text and `AlertDialog`'s `dismissText`):** the legacy host left a slot out when its string was empty at run time. A literal is decided at conversion; a VARIABLE is converted too, with a per-call note, since the converted code always shows the slot (an empty `supporting` keeps the two-line row height: 72dp, not 56dp). The reference app's `supporting = item.stockLine` takes this path. **iOS row width:** the legacy iOS host drew each row only as wide as its content (its chevron sat just right of the text); the converted code's `.fillMaxWidth()` fills the width (chevron at the right edge). A known difference in how the screen looks; it does not gate (the comparison reads strings from the accessibility tree) |
| `Icon(name, sizeDp, tintArgb, contentDescription)` | `Icon(imageVector = Icons.Filled.<Name>, contentDescription, modifier = ..size(n.dp), tint = Color(0x..))` | `ArrowBack`, `ArrowForward`, `List` and `Send` become the AutoMirrored icons, which differ from the legacy plain ones only in right-to-left layouts (L6, known, not changed); an empty description is the icon's name, as the legacy host did |
| `Chip(label, onClick)` | `AssistChip(onClick, label = { Text(..) })` | |
| `TabRow` / `Tab` | `PrimaryTabRow(selectedTabIndex)` / `Tab(selected, onClick, text = { Text(..) })` | `Tab` uses the `text` slot overload (H1: what the legacy host called, a 48dp tab in the tab text style; the content overload has neither). `PrimaryTabRow` draws a content-width 3dp rounded underline where the legacy `TabRow` drew a full-tab-width 2dp one (L1; noted on each converted call) |
| `AlertDialog(..)` / `Dialog(..)` | `AlertDialog(onDismissRequest, confirmButton, dismissButton, title, text)` / `BasicAlertDialog(onDismissRequest) { .. }` | the legacy host called `onDismiss` for both the request and the dismiss button; its `modifier` was ignored (dropped with a note, for `Dialog` too, M3). `BasicAlertDialog` gives its content a 280dp minimum and 560dp maximum width, which the legacy bare window did not: noted on each converted `Dialog`. A property a converter does not handle is reported, not dropped (L2: the guard is `legacy-params.json`) |
| `Text(text)` (M6) | `Text(text = ..)` | **Material 2 to 3:** the legacy `Text` drew Material 2's `body1` (the font's own line height, about 19sp at 16sp) in `onBackground`; Material 3 draws `bodyLarge` (24sp line height) in the surrounding content colour. The tool writes the plain Material 3 `Text`, which follows the theme (a pinned colour would stop following dark mode, and a pinned line height would differ per platform), and says so once per file |

**M0 and W3 on the generated host (MS4-32 slice 4).** The local-maven legs run T0–T4 and S2–S17d on the ported app with the
rows' expectations unchanged. No legacy-only behaviour was found that they read; what they do NOT yet have is a result
for the generated guest, and three things could differ: T3's frame profile (a Compose guest's change lists per frame),
T4's 32 KiB bound on QuickJS heap growth per memory cycle (the generated guest carries Compose's runtime; the bound is
the rows' own and is not loosened here), and T0's R8 build of a host with the generated renderers (keep rules). A
difference found by the first runs is recorded here and in `docs/REFERENCE_APP.md` with its cause.

**Known, not fixed (review of PR #418).** A comment inside a value argument (`text = /* c */ "a"`) is lost (L3); a converted `LazyVerticalGrid`'s
lambda is rebuilt from its statements, so comments and blank lines inside that lambda are dropped (MS4-29d; the code is kept, wrapped in
`item { }`); the
AutoMirrored icons (L6, above). The recipes' hand-written guest file `RefreshableLazyColumn.kt` sits in the group's
`guestDir` beside `Generated.kt`: the generator treats as its own, and so as stale or deletable, only a file NAMED
`Generated.kt` whose header says it wrote it (`AppComponents.kt`, `isOwnGenerated`), so the hand file is never touched,
and `checkKeliverAppComponents` passes with it present.

## The picture comparison (MS4-31, remainder 1)

A converted screen is checked against the legacy one by a picture, with no device: `:migration-pictures:test` draws, in
one JVM Compose window (360 x 480 dp, density 1, the same Material 3 and Material 2 light theme and white ground), each
`convert` entry's legacy widget with the REAL legacy host (`keliver-material-composeui`, RedwoodLayout's and
RedwoodLazyLayout's renderers, through `ComposeUiKeliverMaterialWidgetSystem`, which installs the visual-modifier
translator a hand-built system lacks) beside the tool's conversion of it, drawn by the generated host (the protocol's
real round trip into the product root's renderers). `migration-pictures/src/legacyPairs/` holds the legacy source, one
function per pair (78 widget and modifier pairs: 59 for the `convert` entries, 6 of the fill pairs again in a parent that
has a size, 13 of `StyledText`; and the legacy `item.kt` and `inventory.kt` of the reference app, which give 5 whole-screen
states); Gradle runs THE TOOL on it (`convertPairs`, `--write`; it fails if the tool reports), and the
two copies compile as `pictures.legacy` and `pictures.converted`. A widget is drawn inside a Column of its own side
(what it has as a parent in a screen); a container, a list or a tab row is drawn as it stands. **`StyledText`** (the most
used legacy text widget, a recipe) is drawn on the legacy side by the legacy host's own renderer and on the converted
side by the recipe's REAL host-side body (`legacy.recipes.StyledText` of `migration-recipes`), called directly in the window
with the arguments the tool wrote: there is no host renderer of the recipes' group in this repository, so its guest stub
and the protocol round trip are not drawn (the group's root is generated in an adopter's build). The reference screens'
`StyledText`, which runs inside the generated guest, still goes through `StyledTextShim` (the recipe's body on the
generated API, for the three parameters those screens pass). `Column`, `Row`, `Box` and the fill modifiers are each drawn
twice: in a parent that wraps (the way a lazy screen writes them; the `fill-in-wrapping-parent` rows) and in a parent
that has a size (`Column(width = Fill)`, a filled `Row` or `Box`; the `…Sized` pairs), where nothing may differ.

**What is measured, per pair:** the size of the content; the bounds of every text and every clickable (from the
semantics tree); the content descriptions (what a screen reader says of an icon or an image, in order); the colour of
every text (its ink and the ground under it, read from the picture); the share of the window's pixels that differ visibly
(more than 24 of 255 in a channel); and where. `known-differences.tsv` (beside the tests) lists every pair that is not
equal, with the named differences it shows and a bound on each measurement.

**"Within tolerance", for a person migrating a screen.**
- **Never changes (no table entry can excuse it):** every string and their order; every content description; what is
  clickable (how many, and each one's place is measured with the rest); a text's colour by more than 36 of 255 in any
  channel (a different colour). A pair that breaks one of these fails, whatever the table says.
- **Equal by default (a pair that is not in the table):** the content's size and every text's and clickable's edges
  within 0.5 dp of the legacy one, every text's colour within 8 of 255 per channel, and fewer than 0.02 % of the window's
  pixels different. That is the rasteriser's rounding: nothing a person sees. (One more rounding is known: a child whose width
  is an odd number of pixels may sit ONE PIXEL further left or right when it is centred, because the legacy container rounds
  the other way; seen on CI's Linux font.) **The colour rule, exactly:** 8 by default;
  up to 36 only in the four `text-colour-in-container` rows (Material 3's `onSurface` against black is 32, plus the 4
  steps of margin every bound has), which the table bounds at 36 each. Anywhere else a colour change of more than 8
  (the 34 steps between `secondary` and `onSurfaceVariant`, say) fails.
- **A named difference** (the table below) may move or resize things by up to its bound, which the table records in dp
  (and in colour steps and per cent of the window), no more. The document is the only place a difference gets a name: a
  difference this document does not name fails the test; a named one that stops showing fails it too (delete its row);
  a bound that no longer fits what the pair measures, too loose or passed, fails. **A bound is at most what the pair
  measures plus a slack** (the looseness check, `Table.kt`): 4 dp or 10 %, whichever is more, and for a size or a move
  also a fifth of the legacy content's widest extent, because a font changes that (a difference that is "the window's
  width minus the text's" moves with the font); for the colour, 4 steps over the 32 a fully covered glyph shows (a
  thin-stemmed font covers less, so the measurement can only fall); for the pixel share 0.25 points or 25 %. A pixel
  share that is only the glyphs' own area (the four containers, `ListItem`, the screens whose text wraps) is not gated
  (`*` in the table): its size, move and colour are. The fill rows' sizes are bounded by the window itself, so what
  guards a fill is the `…Sized` pairs, held to equal.

| id | What differs (legacy, then converted) | Pairs |
|---|---|---|
| `fill-in-wrapping-parent` | A `fillMax*` (the generated `HorizontalDivider`, `VerticalDivider`, `Modifier.fillMaxWidth()`, `fillMaxHeight()`, `fillMaxSize()`) in a parent that wraps its content fills the parent's maximum, up to the window; the legacy host gave such a child the size of its siblings (`Divider`: 48 dp wide, as wide as the widest sibling, now 360; `VerticalDivider` beside text: as tall as the text, now the window). Nothing differs inside a parent that has a size: the `DividerSized`, `VerticalDividerSized`, `FillWidthAspectSized`, `CornersSized` and `FillMaxSizeSized` pairs (`Column(width = Fill)`, a filled `Row` or `Box`) are held to equal | `Divider`, `VerticalDivider`, `FillWidthAspect`, `Corners`, `FillMaxSize` |
| `listitem-width` | `ListItem` in a parent that wraps: the legacy row was as wide as its content (149 dp for the fixture's three lines), the converted one fills the width (`.fillMaxWidth()`, written on purpose), so a trailing icon moves to the right edge, and a click target grows. In a parent that has a size (`ListItemSized`, `Column(width = Fill)`) both are 360 dp and nothing differs. On iOS the legacy host did the same (below) | `ListItem`, `ListItemHeadlineOnly`, `screen:inventory` |
| `tab-indicator` | `TabRow`: Material 3's `PrimaryTabRow` draws a content-width 3 dp rounded underline where the legacy row drew a full-tab-width 2 dp one (same colour, same tab text) | `TabRow` |
| `dialog-width` | `Dialog`: `BasicAlertDialog` gives its content a 280 dp minimum width; the legacy window had none (its text moves by up to 99 dp). `AlertDialog` (title, text, two buttons) is equal | `Dialog` |
| `text-colour-in-container` | A `Text` inside a `Card`, `ElevatedCard`, `OutlinedCard` or `Surface` follows the container's content colour (Material 3's `onSurface`, `#1D1B20`); the legacy `Text` was always `onBackground` (`#000000`). 32 of 255 in a channel where a glyph is fully covered, bounded at 36 in the table, never more | `Card`, `ElevatedCard`, `OutlinedCard`, `Surface` |
| `scroll-fill-centres` | A scrolling `Column(height = Fill, overflow = Scroll)` whose content is shorter than the column: the legacy host drew the content in the vertical middle (an empty state, a short list), the converted `verticalScroll` column draws it at the top. **The tool reports this as a review item** on every `Column(height = Fill, overflow = Scroll)` it converts (`SCROLL_FILL_REVIEW`, a note in its output, not a refusal: the conversion is right when the content fills the column, and no single Compose modifier reproduces the centring); centre the content by hand when the screen relied on it. The legacy layout is `ComposeUiFlexContainer`, `commonMain` code that Compose Multiplatform runs on iOS as well, so the iOS legacy host (as far as this checkout shows: there is no separate UIKit layout in it, and no device was run for this) did the same | `ScrollColumn` |
| `lazy-row-box` | A `LazyRow` that wraps its height: the legacy list reported a 40 x 40 dp box for three one-letter items (the picture is the same), the converted row the items' own 31 x 24 dp; a neighbour below moves by 16 dp | `LazyRow` |
| `text-wraps` | A text wider than the screen in a Column that wraps: the legacy host drew it on one line, cut at the edge; the converted Column wraps it to a second line (the screen is 24 dp taller). A `StyledText` with `maxLines` or an ellipsis overflow is the same case: the legacy text had no width limit, so `maxLines = 2` drew one line and an ellipsis never showed; the converted text wraps to its two lines, and the ellipsis shows at the screen's edge. The fixtures are long enough to wrap on any font | `screen:item-long-name`, `StyledTextMaxLines`, `StyledTextEllipsis` |

**Differences the earlier notes named that did not show.** The Material 2 to 3 `Text` line height: both drew 16 sp text
on a 24 dp line here (`Text` and `TextPositional` are equal, including pixels), so on this host the note's "about 19 sp" was
not reproduced; a screen with its own typography is the case to look at. The `Button` always filling its width
(`Button`, `ButtonColoured`, `ButtonDisabled` are equal in a Column: the fill was inside the button's own node), the
`ListItem`'s chevron and the Icon's mirrored forms (equal left to right) likewise.

**The results (this table is the test's input, not a copy of it): 78 widget and modifier pairs and 5 screen states, 83
in all: 64 equal, 19 with a known difference (listed above), 0 unexpected.** Equal pairs include `Button` and its four
variants, the three text fields, `Switch`, `Checkbox`, `Chip`, `Icon` (and its description), `IconButton`, `AsyncImage`
(its box), the cards' and surfaces' boxes, both flows, both grids, the lazy column, every layout rule (margin,
alignment, `flex`, `grow`, child chains, spacers) and every material modifier (background and shape, border, shadow,
padding, size, offset, rotate, scale, alpha, fill and aspect ratio on a text or a box), the six fill and `ListItem`
pairs in a parent that has a size, `StyledText` with each parameter but `maxLines` and the ellipsis (the size, bold,
colour, colour role, alignment, line height, letter spacing, italic, underline, strikethrough and weight pairs: the
recipe's body draws what the legacy host drew), and the reference app's `item` screen in its normal and low-stock
states and its empty `inventory`.

**What a migrating developer must still check by eye** (the picture comparison cannot see it, or does not gate it): a
long text or a row in a parent that wraps (a wrapped line, a divider that grew); `Dialog` content narrower than 280 dp; a
scrolling column whose content is short (the tool prints a review item on each); `StyledBox`, `Shimmer`, `Theme`,
`RichText` and `AnimatedBorder` calls (app components whose host renderer an adopter's build generates: this repository
cannot draw them; **`StyledText` is drawn, but by the recipe's host function called directly, so the guest stub, the
protocol and the group's generated renderer of an adopter's build are not in the picture**, and the reference screens'
`StyledText`, inside the generated guest, goes through `StyledTextShim` for the three parameters they pass); iOS and
Android renderings (the window is Compose Desktop's Skia, the same Compose code but not the device's font or
raster); animation, touch and keyboard behaviour; an image from the network (the pairs use no network).

**What CI runs, and what it costs.** The legacy modules (`keliver-material-*`, the layout and lazy-layout modules) are
in the main build whether or not `-PkeliverLegacy` is given: that flag only decides what is PUBLISHED, so the comparison
needs no flag. `:migration-pictures:test` is reached by the root `test` of ci.yml's Linux job. It compiles the legacy and
the generated guest and host modules for the JVM and draws 83 pairs twice: about 10 seconds of test time on a laptop,
plus the compilation of those modules (cached with the rest of the build). The table, the document, the members file
and the legacy pairs' source are declared test inputs, and the two copy filters carry a version, so a change to any of
them reruns the test; the pictures are never compared with stored images (a stored picture would differ by the machine's
fonts), only the two sides with each other in one run. The font-dependent rows are made robust by their fixtures and
their slack, not by a font: the long name is between one and two screens wide (it wraps to two lines on any font) and
the `StyledText` fixtures are limited by `maxLines`, the container colour is judged against what a fully covered glyph shows, and a pixel share that is only
glyph area is not gated.

## What is proven (slices 1 and 2) and what is not

- **Coverage, 98 of 98:** `MappingTest` enumerates the members of the three schemas from their SOURCES (the `@Schema`
  class literals, a second reading by `@Widget`/`@Modifier` annotation, equal sets), and fails on a member with no entry
  and on an entry with no member.
- **Targets compile:** every generated entry's snippet, in `compileTestKotlin` (the recipes' snippets too, against
  their real guest stubs); every recipe as an app component, in `:migration-recipes`.
- **One real screen set:** the reference app's `item.kt` and `inventory.kt` and the editor E2E fixture's two screens and
  six components were converted BY THE COMMAND (Gradle's `convertScreens` runs it with `--write`), compile against the
  generated guest API and the recipes' real generated guest stubs, and ingest with 0 RawCode (`CountBadge`'s derived
  local is RawCode before and after, unchanged). **No hand edit is left** (slice 1 had one: the fixture's `ActionCard`
  colours its Button, which the tool now converts; and `inventory.kt`, with its `TextField` and `ListItem`, was reported).
- **The gate on the tool's OUTPUT (review M5):** two checked-in LEGACY fixtures, `portal-migrate/src/legacyFixtures/`
  (`widgets.kt`: every converted widget and material modifier; `layout.kt`: margin, `Constraint`, both alignments,
  `flex`/`grow`/`shrink`, `width`/`height`/`size`, a chain with background and margin), are converted by the command,
  compiled against the generated guest API and ingested at 0 RawCode;
  `EndToEndTest.theFixturesUseEveryConvertEntryOfTheTable` fails when a table `convert` entry has no use in them.
  Exempt: RichText (its `spans` list is reported). Since MS4-29c the fixtures also hold the scrolling column, a
  `LazyColumn` and `LazyRow` and `animateContentSize()` (`layout.kt`), which the gate once found as RawCode (with
  `Color(-1)`), none of which the nine converted screens of the first slice could have shown.
- **Slice 2:** the fixtures also hold the coloured Button, `TextField`, `OutlinedTextField`, `ListItem`, `Icon`, `Chip`,
  tabs, both dialogs and a positional `Text`; each is converted by the command, compiled and ingested at 0 RawCode, and
  `theFixturesUseEveryConvertEntryOfTheTable` covers them. The probe behind the "still reported" list (every generated
  target ingested once) is the table's `reported` reasons, each pinned by
  `EndToEndTest.whatTheToolStillReportsSaysWhyAndWhichRowUnblocksIt`.
- **MS4-29d:** the fixtures also hold `AsyncImage` (three forms), `IconButton`, both grids and a `keyboardType`; the
  command converts them, `compileTestKotlin` compiles the result, 0 RawCode on ingest, and
  `EndToEndTest.aPropertyEditOnAConvertedScreenWritesBackSurgically` edits one `Text` in the converted fixture and in the
  converted `inventory.kt` and checks that only that literal's bytes change (D14's last step).
- **The picture comparison (remainder 1):** every `convert` entry's legacy widget beside its conversion, and the reference
  app's two screens, in one JVM window, against a checked-in table of named differences ("The picture comparison",
  above).
- **Not here:** the comparison on a device or an emulator (its pictures are Compose Desktop's), the recipes other than `StyledText` drawn by
  their own host (an adopter's generated group; `StyledText` is drawn through its host function, called directly, not
  through the protocol), the `bin/` launcher and MS4-32's templates, the members that wait on MS4-29's
  reading (above), and the editor reading a `ScrollState`, the lazy DSL, `animateContentSize` and an `Int` colour
  (MS4-29c did them; MS4-29d did the grids, states, `KeyboardOptions` and overloads).

## How MS4-32 uses it

MS4-32 ports the reference app: it runs `keliver-migrate --write` over the app's screens and components, copies the
recipes the report names into the app's commonMain (the tool names them: the converted imports), runs the app's
`generateKeliverAppComponents`, fixes by hand what the report left (its list is the work list), and checks the app on
MS4-35's route. MS7's 13 private screens go the same way. After the legacy library is deleted (MS6), the tool reads a
frozen copy of the legacy catalog; the table does not depend on the schemas at run time.

**The comparison's reading (MS4-32 slice 2, owner decision D3).** The reference app's legacy-to-Compose comparison
(`reference/inventory/ci/compare/compare_legs.py`, the `compare` jobs) gates the same visible strings in the same order.
**Both platforms read the accessibility tree**: on Android the `uiautomator dump`, counting only
nodes with a non-empty rectangle inside the screen (the Ubuntu runner has no OCR, and the hierarchy is deterministic;
if the system's "isn't responding" dialog covers the emulator, the reading taps "Wait", settles and reads again, at most
twice, logged); on iOS an XCUITest (`DumpStrings`, beside `AddOne` in `reference/inventory/ci/m0/ios-tap`) attached to
the running host dumps each element's label, frame and type at the compared state (`<state>.ax.tsv`, beside the
screenshot): elements with a label, a non-empty frame and a place on the screen (the status bar is not in the app's
tree), elements typed image or icon dropped, lines ordered by rows. A parent whose label only repeats what is inside
it, the icons' descriptions included, is dropped: the legacy host labels a `ListItem` row with its chevron's description
alone (`KeyboardArrowRight`), the 0.5 host with its texts and that description, and both rows hold the same texts and
chevron image (ios-host run 49023786645). A row-level icon description with no such picture inside it stays a string
and must match on both legs.
Each state must also contain its own strings on both legs (P2 `Inventory`; P4 and P6 `Stockroom`; on iOS an item
headline too; P3 an item headline, or `On hand: 12` / `Espresso beans` and `On hand: 15`), or it fails as `INCOMPLETE`,
so a reading of only icon descriptions cannot pass as equal. A label that a leg merged is split into its lines and at `, ` the same
way on both platforms and both legs, and a parent that only repeats its children counts once. **Why not OCR on iOS
(the first version):** where the two layouts differ, Vision read an icon as text. The legacy iOS host draws a `ListItem`
as wide as its content, so its chevron sat next to the text and was read into the line (`Paper cups 80z (sleeve of 50) >`,
once as `Paper cuos`); the port's chevron at the far edge was never read. The same pixels read differently from one
screenshot to the next, so no normalisation could make the gate reliable. The OCR still runs, and its similarity is
recorded in the table as a diagnostic that never gates. The line-height, underline and `ListItem` differences listed
above change how a screen looks, not the strings, so they do not gate.
