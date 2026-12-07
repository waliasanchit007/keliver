# The migration tool: legacy to the generated Compose API (MS4-31)

*Status: slice 1 (the mapping, its test, the tool's skeleton, one real screen set). Plan row: `docs/MS4_PLAN.md`, MS4-31;
decisions Q13 (the tool is built on `portal-ingest`'s parse) and Q17 (legacy is not published at 0.5.0; this mapping is
the evidence that nothing is lost).*

Three legacy schemas have 98 members in all: `KeliverMaterial` (83: 62 widgets, 21 modifiers), `RedwoodLayout` (13) and
`RedwoodLazyLayout` (2). Each has an entry in one checked-in table, and the tool rewrites a legacy screen by reading
that table.

## Where things are

| What | Where |
|---|---|
| The table (data) | `portal-migrate/src/main/resources/dev/keliver/migrate/legacy-members.json` |
| The tool | `portal-migrate` (`Migrator.kt` the core, `Main.kt` the command, `ValueRules.kt` the named value rules, `LegacySchemas.kt` the member enumeration) |
| The recipes | `migration-recipes` (app components, `legacy.recipes`), plus `migration-recipes/pending/` |
| The tests | `portal-migrate/src/test`: `MappingTest`, `MigratorTest`, `EndToEndTest`; the fixture compile is `compileTestKotlin` |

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
- **`route`** is one of three (Q13's "generated API, an extras widget, or a named recipe"):
  - `generated`: the call or modifier of the generated guest API (`dev.keliver.compose.*`). 87 of the 98 entries.
  - `extras`: a hand-written extra of the generated API (the lazy-list DSL, the modifier-event helpers). None needed
    one: `LazyList` maps to the generated `LazyColumn`/`LazyRow`, whose `items { }` DSL is already generated.
  - `recipe`: a named app component (MS4-11, §27 of `COMPOSE_GENERATOR_DESIGN.md`), for what Compose has no
    equivalent of. 11 entries, 11 recipes: 10 compiled, 1 pending (below).
- **`generated`** is the code the entry maps to. **Every `generated` snippet is compiled** against the product's guest
  API by `:portal-migrate:compileTestKotlin` (a Gradle task writes one `@Composable` per entry from the table), so a
  target that stops compiling fails the build, and a wrong guess about the API is caught by the compiler, not by a
  reader. Recipe entries are compiled as app components instead (below). A `pending` entry is compiled by neither, and is
  listed in the test.
- **`imports`** are what the snippet needs; **`rule`** is the rule in words, including the value-type rules and what is
  not an exact counterpart; **`convert`** is what the tool rewrites today (absent: the tool reports the call).
- **`convert` shapes**: `fn` (a widget renamed, with `args`: a legacy property to a generated parameter, an optional
  `rule`, an optional `default` for a nullable handler Compose wants non-null; `label` puts a `String` property into a
  `Text(..)` content slot; `trailing: children` keeps the trailing lambda); `layout` (`row`, `column`, `box`, `spacer`,
  `lazy`: the layout rules below, in code); `modifier` (an element of a `Modifier` chain, with `shape` taking the
  chain's `CornerRadius`); `layoutModifier` (`margin`, `size`, `flex`, … in code); `recipe` (the call stays, the import
  moves).
- **Named value rules** (`ValueRules.NAMES`): `verbatim`, `dpInt` (`8` to `8.dp`), `color` (`Color(argb)`),
  `roundedShape`, `percentFloat`, `toFloat`; the legacy `Dp(12.0)` becomes `12.dp`.

## RedwoodLayout's value types

| Legacy | Rule |
|---|---|
| `Constraint.Fill` on `width`/`height` | `fillMaxWidth()` / `fillMaxHeight()` in the modifier chain |
| `Constraint.Wrap` (the default) | nothing |
| `Margin(all/horizontal/vertical/start/end/top/bottom)` | `padding(..)`, FIRST in the chain (a margin is outside the size). Positional `Margin(a, b)` is refused: the forms are ambiguous |
| `MainAxisAlignment` (Row `horizontalAlignment`, Column `verticalAlignment`) | `Arrangement.Start/Top, Center, End/Bottom, SpaceBetween, SpaceAround, SpaceEvenly` |
| `CrossAxisAlignment` (Row `verticalAlignment`, Column `horizontalAlignment`) | `Alignment.Top/CenterVertically/Bottom`, `Alignment.Start/CenterHorizontally/End`. **`Stretch` is refused**: Compose has no stretch |
| A Box's two `CrossAxisAlignment`s | `contentAlignment = Alignment.TopStart … BottomEnd` |
| `Overflow.Scroll` | `Modifier.verticalScroll(rememberScrollState())` (Column) / `horizontalScroll` (Row); `Clip` nothing; a Box refuses it |
| `onScroll` | refused: no Compose counterpart on a Column |
| `Flex(v)` | **no exact counterpart** (the legacy flexbox is flex-grow `v` with flex-shrink 1; Compose's `weight` grows but never shrinks): `weight(v)`, reported as a note so the screen is checked against the screenshot (the next slice's tolerance). `v <= 0` is refused |
| `Grow(v)` | `weight(v, fill = false)`, same note |
| `Shrink(v)` | **no counterpart**: dropped, with a note (a Compose child already receives the remaining space as its maximum) |
| `Width`/`Height`/`Size` (`Dp(x)`) | `width(x.dp)`, `height(..)`, `size(w.dp, h.dp)` |
| `HorizontalAlignment`/`VerticalAlignment` | refused: `align` is scope-bound in the generated API; written by hand |
| `Spacer(width, height)` | `Spacer(modifier = Modifier.width(..).height(..))` |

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
| `Reuse`, `SelectionTag` | `Reuse`, `SelectionTag` (modifiers) | identity wrappers; the legacy host ignored `Reuse`, and `SelectionTag` is the editor's geometry reporter. The tool does not handle them in slice 1 (the intended rule: drop the modifier, with a note) |
| `RefreshableLazyColumn` | `RefreshableLazyList` | **PENDING**, below |

**Compiled as app components (MS4-11's route).** `migration-recipes` applies `dev.keliver.app-components`;
`generateKeliverAppComponents` is the acceptance (it refuses a recipe that cannot cross: a list, an app type, a
non-public function), and `check` depends on it. It generates the group into `build/`; the two lock files
(`keliver-app.lock.json`, `keliver-app-root.lock.json`) are the checked-in part, so a recipe that leaves the scan or
whose signature changes is refused as removed. This slice generates 10 components (core at 10, the group at 100).

**Pending, and listed in the test** (`MappingTest.theOnlyPendingEntriesAreTheListedOnes`):
`RedwoodLazyLayout.RefreshableLazyList` to `RefreshableLazyColumn`. Its source is
`migration-recipes/pending/RefreshableLazyColumn.kt.txt`: `PullToRefreshBox` around a `LazyColumn`, with
`pullRefreshContentColor` passed to `PullToRefreshDefaults.Indicator`'s colour. It is GUEST code (a composition of the
generated API: its `content` is a `LazyListScope` block, which cannot cross an app component) and cannot compile until
"MS4-18 remainder" lands the guest `Indicator`. Then the file moves to a guest source set and the test's list empties.

## What the tool does

`keliver-migrate [--write] <screen.kt | dir>`: for each file, ONE `portal-ingest` PSI parse; the output is the parse
tree's own text with a converted call, or a converted `Modifier` chain, substituted for its node. Everything else
(comments, blank lines, other code) survives byte for byte (`MigratorTest.everythingTheToolDoesNotTouch…`). A legacy
call nested in a converted call's lambda is converted by the same pass. Imports are rebuilt from what the conversion
needed; a legacy import is dropped only when nothing uses it.

**What it refuses (it reports, and leaves the call as written).** Exit status 2 when anything was reported; the report
names the line, the member and the reason.

- **A positional argument**: the legacy property order is not guessed (`Text("a")`, `Margin(a, b)`).
- **A property it has no rule for**, or whose rule needs a value it cannot read (`width = someVariable`).
- **A call whose name fails once fails everywhere in the file**: the legacy and generated functions share their names
  (`Column`, `Text`, …), so one import cannot serve both.
- **`Stretch`, `onScroll`, `Overflow.Scroll` on a Box, `Flex(0)`, the lazy windowing properties** (`itemsBefore`,
  `onViewportChanged`, `scrollItemIndex`, `state`), a determinate progress indicator (**no generated counterpart:**
  the generated overload that takes a value is an error stub until MS4-51b or MS4-20), `Button`'s `containerArgb`,
  `contentArgb` and `cornerRadiusDp`, and the entries with no `convert` yet.
- **A Button's colours are the one deliberate loss:** `colors = ButtonDefaults.buttonColors(..)` compiles in the generated
  API, but the portal's recognizer reads the call as `RawCode` (`EndToEndTest` pins this), which breaks D14's bar.
  The tool never emits a screen that would fail the 0-RawCode gate, so it reports them.

## What is proven (slice 1) and what is not

- **Coverage, 98 of 98:** `MappingTest` enumerates the members of the three schemas from their SOURCES (the `@Schema`
  class literals, a second reading by `@Widget`/`@Modifier` annotation, equal sets), and fails on a member with no entry
  and on an entry with no member.
- **Targets compile:** every generated entry's snippet, in `compileTestKotlin`; every recipe, in `:migration-recipes`.
- **One real screen set:** the reference app's `item.kt` and the editor E2E fixture's two screens and six components
  were converted BY THE COMMAND (Gradle's `convertScreens` runs it with `--write`), compile against the generated guest
  API (the recipes' guest *signatures* are compiled, since their full guest stubs need Redwood's generated protocol
  layers, a module chain this slice does not add), and ingest with 0 RawCode (`CountBadge`'s derived local is RawCode
  before and after, unchanged). One hand edit: the fixture's `ActionCard` colours its Button, which the tool reports.
  The reference app's `inventory.kt` (a `TextField`, a `ListItem`) is reported by the tool: its two entries have rules
  in the table and no `convert` yet.
- **Not here:** the screenshot comparison against the legacy screens (the row's "legacy-to-Compose tolerance"), the
  rest of the reference app, the `TextField`/`OutlinedTextField`/`ListItem`/`Icon`/`AsyncImage`/overlay conversions
  (their table rules compile; the tool reports them), the `bin/` launcher, MS4-32's templates.

## How MS4-32 uses it

MS4-32 ports the reference app: it runs `keliver-migrate --write` over the app's screens and components, copies the
recipes the report names into the app's commonMain (the tool names them: the converted imports), runs the app's
`generateKeliverAppComponents`, fixes by hand what the report left (its list is the work list), and checks the app on
MS4-35's route. MS7's 13 private screens go the same way. After the legacy library is deleted (MS6), the tool reads a
frozen copy of the legacy catalog; the table does not depend on the schemas at run time.
