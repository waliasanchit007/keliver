# Size budget: options for the owner (2026-12-02)

Status: **design note for a decision.** Nothing here is built. Sizes are **estimates** unless marked *measured*;
the measured ones are the bisect and symbol split of section 1 (#357, [`MS4_SIZE_2026-11-29.md`](MS4_SIZE_2026-11-29.md))
and the maintainer's symbol breakdown (#352); each estimate says what would confirm it. Costs are in
agent-days, the unit of [`MS4_PLAN.md`](MS4_PLAN.md).

## 1. The problem

Q11's budgets (C9 in [`MS4_PLAN.md`](MS4_PLAN.md) line 468), on main with Zipline `.2`, **as measured at `a21a11b74`**
(#352; main has moved since, see below):

| Budget | Measured at `a21a11b74` | Over by |
|---|---|---|
| iOS app increase ≤ +5 MB (stripped arm64 executable, over native Compose) | +8.93 MB | **3.93 MB** |
| Android APK increase ≤ +2.5 MB (arm64, libraries stripped) | +2.59 MB (+2.68 with G1+G3, measured on the G3 branch before it merged) | **0.09 MB** (0.18) |
| Bundle ≤ 2.5 MB | 2.07 MB raw | within |

G1 (#339) and G3 (#346) are now on main, so the +2.68 MB Android figure is the likely state of main, not a
branch figure: **Android is not back under +2.5 MB**, and the iOS figure for G1+G3 was never measured. **Re-measure
`scripts/keliver-compose-size.sh --only ios` (and the full run for Android) at current main before the owner
decides**; every "on main" number here is the `a21a11b74` one.

The maintainer's breakdown of the iOS Product executable (absolute, not the Δ; the iOS Product release executable on
main at `b568fbe94` (#352), no commit named in the breakdown itself, so treat the commit as approximate): native/C ≈
2.4 MB, `androidx.compose.material3.l10n` 1.2 MB, `androidx.compose.foundation.text` ≈ 0.6, Keliver's generated core
renderers ≈ 0.6 and root ≈ 0.5, the Zipline loader ≈ 0.3, kotlinx.serialization ≈ 0.35, kotlinx.datetime ≈ 0.33.

**Attribution, measured (#357).** The bisect found that **#337 (MS4-43, remote objects) is 100% of the iOS growth
since #327**: Product stripped 26,666,264 → 30,719,320 bytes at that one step (+4,053,056; the Δ over Native rose +4,036,632, which is the 4.04 MB step; 4.02 MB is the total since #327), and **MS4-07 contributed 0**. Everything from #328 to #334
moved the Product by −33 KB to −16 KB.

**Symbol split of that step, measured here** (method and caveat: the unstripped Product executables of #334
`a58521a80` (before) and #337 `14394b1b7` (after), kept by #357's bisect; Mach-O `nm` prints every size as 0, so a
symbol's size is the **gap to the next symbol's address** in `nm -n --defined-only`, and the numbers below are
**unstripped symbol sizes** read from address extents, not linker-map attribution; code only, data not counted;
the unstripped files differ by +5,460,712 bytes, of which stripping removes the symbol table):

| Part of the +4 MB | Before (#334) | After (#337) | Measured size, after |
|---|---|---|---|
| `androidx.compose.material3.l10n` (84 per-locale translation functions, 14,900 bytes each) | 0 symbols | 84 | **1,251,600 bytes** (31% of the step) |
| `TimePicker.kt` in Material 3 (`TimePickerColors`, `TimePickerState`, `TimeSelector`, `PeriodToggleImpl`, …; 58 time-named symbols) | 0 | present | **≈ 0.10–0.21 MB** (bounds: the extent to the last time-picker symbol and to the first text-field symbol that follows) |
| `getString`, `Strings`, locale-tag code, `KotlinxDatetimeCalendarModel` | 0 | present | ≈ 15 KB |
| Material 3 `DatePicker*`/`DateRange*`/`Calendar*` (35 symbols) | 0 | present | **≤ 0.28 MB** (upper bound: the extent from the first date-picker symbol to the first time-picker symbol; may include a few unrelated files in between) |
| `kotlinx.datetime` | 6 symbols | 2,109 (650 code) | not summed (the code is spread over the binary); the maintainer's ≈ 0.33 MB total stands |
| Keliver's own remote-object code (`dev.keliver.compose.remote`, 38 code symbols) | 0 | present | ≈ 26 KB |
| `dev.keliver.compose.core.composeui` code (the renderers and the registry) | 620 symbols, ≈ 0.97 MB extent | 678 symbols, ≈ 1.10 MB extent | **+0.13 MB** |
| `TimeInput`/`TimePicker` Keliver symbols | 0 | 313 (any section) | (inside the rows above) |

**Reading.** The time-input path measured here is l10n **1.25 MB** + time picker ≈ 0.1–0.2 MB + glue ≈ 0.02 MB ≈
**1.4–1.5 MB, about a third of the step**. The registry's own Keliver code is small (≈ 0.03 MB remote + 0.13 MB in
core's renderers): the other 11 remote-state classes cost through **what they reach**, and what is itemised of that
(date-picker and calendar code ≤ 0.28 MB, plus kotlinx.datetime's code) is only part of the remaining ≈ 2.5 MB. The
rest (≈ 1.8–2 MB, the floor from subtracting the upper bounds) is **not attributed**: Material 3 sliders, sheets, tooltips and swipe boxes, foundation pager
and lazy grids, and the Compose runtime paths they pull in, none of which has a symbol-name pattern simple enough to
sum by hand. A linker map (section 6, first row) would attribute all of it.

## 2. Why every renderer is linked today

Three generated places make every widget and modifier reachable, whatever a guest uses:

1. **The root's host protocol** (`keliver-tooling-codegen`, `protocolHostGeneration.kt`, `generateHostProtocol`):
   `KeliverComposeHostProtocol` builds one `MutableIntObjectMap` with a `put(tag, …WidgetHostProtocol(…))` for
   **every** widget of every group in the schema set. Each of those calls its group's factory method
   (`widgetSystem.KeliverComposeCore.GenTimeInput1()` and so on). `createModifier` is one `when` over every modifier
   tag.
2. **The group's renderer factory** (`keliver-compose-core-composeui/…/Generated.kt`,
   `ComposeUiKeliverComposeCoreWidgetFactory`): one override per widget (34 widgets and 5 extras today) returning its
   `ComposeUiGen…` class, which calls the real Material 3 / foundation composable. `Modifier.applyGenerated` is one
   `when` over all ~50 unscoped modifiers; `iconByName` one `when` over every icon name; the `*.toCompose()`
   converters cover every `*Defaults` value.
3. **The widget system** (`keliver-compose-root-composeui/…/WidgetSystem.kt`, `keliverComposeWidgetSystem(coil = null)`)
   instantiates `ComposeUiKeliverComposeCoreWidgetFactory()` unconditionally; only `coil` is optional (MS4-03).
4. **The remote objects' registry** (MS4-43, MS4-15; `…/core/composeui/GeneratedRemote.kt`,
   `GeneratedRemoteObjects.host`): one `when (wire.type)` that creates **every** state class the group knows:
   `rememberPagerState`, `rememberLazyGridState`, `rememberLazyStaggeredGridState`, `rememberModalBottomSheetState`,
   `rememberDatePickerState`, `rememberDateRangePickerState`, `rememberTimePickerState`, `rememberTooltipState`,
   `rememberSwipeToDismissBoxState`, `rememberSliderState`, `rememberRangeSliderState`, `rememberTopAppBarState`,
   each with its dispatcher. Its **only** call site in core today is `TimeInput`'s renderer (`Generated.kt`, the
   `as androidx.compose.material3.TimePickerState` line), whose `state` parameter can only ever hold a
   `TimePickerState`. So the one `TimeInput` renderer makes every state's creation and dispatcher reachable,
   including the date pickers' calendar model, the bottom sheet, tooltips, sliders, pagers and staggered grids,
   none of which has a generated widget yet. This arrived after #327 with MS4-43 (#337), which the bisect of section 1
   measured as 100% of the iOS growth since #327, and it grows with every state class added.

Neither R8 nor the Kotlin/Native linker can remove any of it: the map, the factory and the `when`s are reachable
from the entry point, and an override of an interface method that a reachable call site invokes on an instantiated
class is kept. R8 still removes ~79% of Material 3 that **no** renderer reaches (#244); Kotlin/Native's dead-code
elimination works the same way at the IR level but devirtualises less, so iOS keeps more (#352's caveat). The cost of
a widget is therefore not its renderer class (small) but **the Compose library code its renderer reaches**:
`TimeInput` reaches the time-picker internals and, through Material 3's `getString`, every locale's strings
(section 5); `BasicTextField` reaches the editing half of `foundation.text`; `LazyColumn` the lazy layout.

The OTA model makes this a deliberate trade, not an accident: a later bundle may use a widget the guest library has
but the shipped host does not. Today the host has every widget of every non-optional group, so that never happens
inside core. For an absent group (coil), the generated protocol already reports the widget **once per tag** through
`ProtocolMismatchHandler` and stands `absentWidget()` in its place (MS4-03; MS4-04 turns that into a
`schema-mismatch` report to the relay), and MS4-23's compose gate will let a host refuse a bundle that needs a
group level it lacks (the template declares its groups in H0's one list; `admits` reads it). Every option below
must say which of those two outcomes (draw nothing and report, or refuse the bundle) it gives.

## 3. Option (a): per-app renderer selection

**How it would work here.** The app's build produces the set of widget and modifier tags its guest uses, and the
generator emits, in the app's build, a root host protocol and renderer factories with only those entries; every other
tag takes the absent path (one report per tag, an empty node), exactly as an absent group does today but per widget.

- *Where the set comes from.* Three sources, in order of trust: (1) the guest's Kotlin/JS IR dead-code elimination
  already drops the generated composables a guest never calls; its reachability dump
  (`-Xir-dce-dump-reachability-info-to-file`, unverified on Kotlin 2.4.20) lists the `Gen…` emitters that survive,
  hence the tags; (2) a lock written by that step and checked in to the app's repository (append-only like the
  groups' locks, so an app's host only ever gains widgets); (3) an explicit `include`/`exclude` list in the app's
  Gradle configuration for widgets the app wants available to future bundles.
- *Where it is generated.* Not in the library: the published modules must keep every widget. It needs the generator
  running in the adopter's build, which is exactly MS4-11's plumbing (Q8: a `keliver-gradle-plugin` task with the
  generator on its classpath, the lock in the app's repository). (a) is a second output of that task: a
  `KeliverComposeHostProtocol` with a filtered `put` list and a filtered `createModifier`, plus a
  `keliverComposeWidgetSystem` whose core factory is a generated subclass returning `absentWidget()` for excluded
  tags. `protocolHostGeneration.kt` already has the absent branch (`acceptsAbsentGroups`); it would take a tag
  filter instead of only a group filter.
- *The templates* (`scripts/templates/production-host`, `ios-host`; still on the legacy
  `ComposeUiKeliverMaterialWidgetSystem` until MS4-32) would call the app's generated system instead of the
  library's.

**Cost.** 6–8 agent-days after MS4-11 lands (filter in the host-protocol and factory generators 1.5; the
reachability-dump step and lock 2; plugin wiring and template changes 1.5; the gate change below 1; tests and a
fixture app 1–2). Before MS4-11 it is not cheaper: the generator is not in adopters' builds yet.

**Size effect (estimate).** For a typical form-and-list app (Text, Row/Column/Box, Button, Card, Image, Icon,
LazyColumn, Scaffold/TopAppBar, BasicTextField): drops TimePicker/TimeInput and l10n (≈1.2–1.4 MB iOS), the unused
renderer classes (a share of core's 0.6 and root's 0.5: ≈0.3–0.5 MB) and whatever Compose code only they reach.
**iOS −1.5 to −2.0 MB; Android −0.05 to −0.15 MB** (R8 already removed what no renderer reaches; on Android
Material 3's strings are resources, section 5). An app that uses text input keeps `foundation.text`.
Stated after steps 2–3 of section 8: the measured 1.4–1.5 MB of the `TimeInput` path is already gone by then, and an
app without `TimeInput` drops the whole remote-object registry (its only caller), so (a)'s extra effect on top of
(b) is only the unused renderer classes, about 0.3–0.5 MB (estimate), not the 1.5–2.0 MB above.

**OTA.** This is the cost. A later bundle that calls a widget the app's host did not select draws nothing for that
node (and reports it) unless the host refuses the bundle. To be safe the bundle must carry the tags it needs and
`BundleIndex`'s constraint check must refuse it (keeping the previous bundle), which is MS4-23's gate at **tag**
granularity instead of group granularity. Either way, **using a widget the app had not used before becomes a store
release**, which is the opposite of the plan's one over-the-air lane (PD10, the single-lane direction). The
`include` list softens it (an app keeps headroom), but then the saving shrinks to what the app is sure it will never
use.

**Risks.** The reachability dump is a compiler debug flag, not a stable API; a wrong set fails silently on a phone
(an empty node), so the gate is not optional. Two widget sets (the library's and the app's) to test; the editor
canvas renders with the library's full set, so the editor can show a screen the app's host cannot draw.

## 4. Option (b): opt-in heavy groups

**How it would work here.** Q1 already has the machinery: groups compose the generated root, an optional group's
factory parameter is nullable, and its widgets report as unknown on a host without it (MS4-03, as coil does today).
(b) moves the widgets whose Compose code is heavy out of core into optional groups, the same way coil is optional:

- `material3-pickers`: `TimeInput` today; `TimePicker`, `DatePicker`, `DateRangePicker` when they are generated;
- `material3-overlays`: dialogs, `ModalBottomSheet`, `SearchBar`, tooltips, menus, as they are generated;
- `text-input`: `BasicTextField` (and `TextField`/`OutlinedTextField` when generated); a candidate only, since most
  real apps take input (see risks).

Each group is the four modules a group has (schema, widget, compose, composeui; coil's layout), a config and lock
under `keliver-compose-generator/`, a nullable parameter on `keliverComposeWidgetSystem(…)`, a size-harness row and
the editor's per-group catalogue (MS4-10). The guest keeps every group (`protocolGuestGeneration.kt`: "a guest has
every group"), so guest code and the editor are unchanged.

**Timing matters.** A widget's tag lives in its group's lock, and the locks freeze at the `v0.5.0` tag (Q2).
**Moving `TimeInput` out of core after the freeze would remove a tag from core's lock**, which `checkAppendOnly`
(`Lock.kt`) already refuses today, freeze or not; so the move is a pre-freeze change in the generator's own checks
too. What the freeze adds is the cost after it: bundles already published carry the tag and the group levels they
need, so moving the widget later is a published-bundle compatibility problem, not only a lock edit. So (b) for
widgets that exist today should land before the candidate; for widgets not yet generated it is only a choice of
which config they are added to.

**Cost.** 2–3 agent-days for `material3-pickers` with `TimeInput` (one group, like coil, on MS4-03's code and MS4-41's
per-group tasks), +1 per further group. Each later picker/overlay widget costs nothing extra.

**Size effect.** The l10n (1,251,600 bytes) and time-picker code (≈ 0.1–0.2 MB) are **measured** in section 1 as
present only after #337. That they leave with `TimeInput` is an **estimate**: it holds if `TimeInput` is core's
**only** caller of Material 3's `getString` (no renderer in core calls it directly; `Text`, `Button`, `Card`,
`Surface`, `TopAppBar`, `Scaffold`, `ListItem`, `IconButton` and `HorizontalDivider` do not use Material 3's
strings, as far as we know of material3 1.9; before #337 there were 0 l10n symbols with those renderers linked,
which supports it). Then **iOS ≈ −3.8 to −4.0 MB** (estimate) for every app that does not opt in: ≈ 1.4–1.5 MB
measured on the `TimeInput` path, the rest the registry and what only it reaches (below). Android
(estimate): the time-picker code R8 keeps, ≈ −0.05 to −0.1 MB, which would **not** bring Android back under +2.5 MB
once G1+G3 (+2.68 MB, on main) are counted: it would leave it near +2.6 MB. `text-input` would add ≈ −0.3 MB iOS for apps without input (estimate; the breakdown's `foundation.text` ≈ 0.6 MB is not all reachable only through `BasicTextField`). `TimeInput`'s renderer is the registry's **only**
caller (Generated.kt:1202 on main), so moving `TimeInput` out also takes the whole remote-object registry with it for
an app without pickers: (b) alone drops everything reachable only through it, with or without the type-directed fix of
section 6. The fix matters only for apps that keep `material3-pickers`. To confirm before building: link the iOS Product executable with `-Xlinker -map` (or compare `nm` of the
l10n symbols) with `GenTimeInput1` removed by hand; half a day.

**OTA.** The good outcome by design: it is a **group** decision, which MS4-23's gate already models (the signed
manifest carries the group levels the guest needs, a template declares its own through H0, and a host skips at
lookup and refuses at load with `compose-missing`). One thing to settle in MS4-23's design: an optional group the
host was built **without** must count as a level it lacks (level 0), so a bundle that uses a picker is refused rather
than drawn with an empty node. Until MS4-23 lands, such a node reports once (MS4-04) and draws nothing. An app
chooses its groups once, at the host release, by capability ("we take dates"), not by tracking which widgets its
current screens happen to use. New screens using widgets inside the groups it ships still go over the air.

**Same property as (a), per group.** Compare like with like: an app whose host was built without
`material3-pickers` needs a **store release** for its first picker screen, exactly as (a) needs one for the first
use of an unselected widget. The difference is granularity and predictability only: (b) loses a handful of named
capability groups chosen once, (a) loses any widget the app had not used. Neither keeps the single OTA lane intact
for what it excludes; (b) excludes less, and the exclusion is a named, gateable level.

**Risks.** More modules and publications (four per group); a guest that uses a picker against a host without the
group draws nothing until MS4-23 lands; moving `BasicTextField` out of core would make the most common forms
opt-in, which is the wrong default for a product whose bar is "feels native" (recommend against).

## 5. Option (c): trimming Material 3's l10n

**What it is on each platform.** The breakdown lists `androidx.compose.material3.l10n` as **symbols** in the iOS
executable: on the non-Android targets, Compose Multiplatform's Material 3 keeps its strings as Kotlin code (a
translation table per locale, chosen at run time from the current locale), not as Compose resources. So CMP's
resource system (`org.jetbrains.compose.resources`, `Res.string`) and its settings do **not** apply, and Kotlin/Native
has no switch to keep only some locales: the lookup reaches every table. On Android, Material 3 uses Android string
resources (`values-*/strings.xml` in the AAR).

**What is possible.**

- **Android:** yes, cheaply. AGP's `androidResources { localeFilters += listOf("en", "hi", …) }` (the replacement for
  `resourceConfigurations`) keeps only the app's locales of every library's resources. It is an adopter choice:
  one commented line in the production-host template and a paragraph in the adopter guide, 0.25 day. It does **not**
  move C9's Δ, because native Compose (the baseline) carries the same resources.
- **iOS, without forking:** only by not reaching it, which is (b) (or (a)): if no linked component calls
  `getString`, the linker drops every table.
- **iOS, if it is reached:** a Keliver fork of Material 3 with the l10n tables generated for a chosen locale list
  (the Zipline fork's model: a patch, a publication, a review mode); 3–5 agent-days and a fork to rebase on every
  Material 3 release, owner-gated publishing. Or ask JetBrains for a locale filter (no cost, no date). Not
  recommended now.

**Size effect.** iOS up to −1.2 MB (all of it, when unreachable; ≈ −1.1 MB with a fork keeping a few locales; an estimate).
Android: none on the Δ; an adopter's APK loses the other locales' strings (≈0.1–0.3 MB, all libraries together; an estimate).

**OTA.** None: strings are host code and data; a bundle cannot need a locale the host lacks, but a host built with
`localeFilters` shows Material's built-in labels (e.g. a picker's "Hour") in English for a dropped locale. That is
the adopter's choice, and the same as for a native app.

## 6. Option (d): other levers

| Lever | How, here | Cost | Size effect (estimate) | Risk / OTA |
|---|---|---|---|---|
| **Measure first: a linker map** | Link the iOS Product executable with `-Xlinker -map` in `keliver-compose-size-ios`, attribute by package, diff against Native | 0.5 | none; makes every number here measured | none |
| **Type-directed remote objects** (section 2, item 4) | The generator knows each state parameter's class (it already emits the cast). Emit one creator per class (`hostTimePickerState(wire, report)`, the body of today's `when` branch) and call that from the renderer; keep the `when` only where the class is not static, if anywhere. A wire of another type is reported as a mismatch, as an unknown tag is | 1 | **Unmeasured, possibly the largest single lever**: with `TimeInput` linked, everything but `TimePickerState` (date pickers and their calendar model, sheet, tooltip, sliders, pager, grids) becomes unreachable. Guess: iOS at most ~2.5 MB (the unattributed remainder), more likely less; Android −0.05 to −0.2 MB; the linker map decides | none for OTA (the same widgets, the same states, the same wire); a pure generator change with golden tests |
| **QuickJS build flags in the Zipline fork** | `-Os`, LTO and `-dead_strip` on the native library; check which QuickJS features Zipline never calls (e.g. the source parser if every bundle is bytecode; `libunicode` tables only regexes and `normalize` need) | 2–4 + a fork release (owner-gated, review mode) | iOS −0.2 to −0.5 MB; Android `libquickjs.so` −0.1 to −0.3 MB | a feature a guest needs at run time fails only on a phone; needs the fork's full test suite on both ABIs |
| **A table-driven host protocol** | Replace one `WidgetHostProtocol` class per widget (and one serializer branch per modifier) with generated property tables and one generic class | 3–5 | part of root's ≈0.5 MB: −0.2 to −0.3 iOS | touches the hot path NF5 measures (frame rules, `version` paths); a perf re-run is required |
| **kotlinx.datetime** | No Keliver module depends on it directly (no `build.gradle` names it), so it is transitive. It comes from Material 3's calendar model (`KotlinxDatetimeCalendarModel`) through the registry: kotlinx.datetime went from 6 to 2,109 symbols at #337 while Zipline was already linked at #334. The type-directed row removes it for free | 0 | iOS up to −0.33 MB (estimate) | none |
| **kotlinx.serialization** | The protocol is JSON; generated serializers per property type. The owner's 2026-11-29 decision already says: measure serialization's share before any binary protocol | (measurement only now) | unknown; most of ≈0.35 MB is the runtime, which stays | none now |
| **Adopter guidance** | Do not `export()` Keliver modules into an iOS framework (Objective-C export keeps their whole public API); release builds only | 0.25 (docs) | avoids several MB an adopter could add by accident; not in C9's Δ | none |

## 7. Option (e): raising the budget

Q11's iOS budget was raised once already (+3 → +5 MB, 2026-11-28). Raising it again costs nothing in agent-days.
Arguments for: the Δ is over **native Compose**, an upper bound (#327's M1 caveat); an app not on Compose pays the
Compose baseline too, which no budget counts; the stripped executable is not the App Store's thinned download
(compression roughly halves code, an estimate), so the metric is pessimistic for users; the Flutter comparison (#291) puts
Flutter's Android cost at 16 MB against Keliver's 3. Arguments against: the budget is what an adopter is told, and
"we raised it twice" invites the question of a third time; the product has grown (G1 and G3 have merged) and will grow
with MS4's remaining groups before 0.5.0, so a raise now must leave room for that or be raised again.

A middle way: **redefine the iOS metric as C9 already words it** ("thinned arm64 build") and measure the App Store's
download and install sizes from an `.ipa` export, which the harness does not do today (1 agent-day; needs a signing
identity only for export, not for a phone).

## 8. Recommendation and order

1. **Re-measure at current main, then a linker map** (0.5 day). First `scripts/keliver-compose-size.sh --only ios`
   at main (G1 #339 and G3 #346 are merged; the table's iOS figure is `a21a11b74`'s and the G1+G3 iOS cost was never
   measured). The bisect already settled the attribution (#357): #337 is all of the +4 MB, MS4-07 is 0, and this note's
   symbol split puts ≈ 1.4–1.5 MB of it on the `TimeInput` path (l10n 1.25 MB measured) and leaves ≈ 2.5 MB spread over
   what the other state classes reach (reachable only through `TimeInput`'s registry for apps without pickers). A linker map (`-Xlinker -map`) turns the remainder into a measurement and
   confirms `TimeInput` is the only path to l10n.
2. **Type-directed remote objects** (1 day, section 6's second row). No OTA or API consequence. It helps apps that
   keep `material3-pickers` (for apps without, step 3 already drops the registry) and it stops the registry growing
   as MS4-38 and later add state classes. Do it even if the map shows a small saving today. It can run beside step 1.
3. **(b) `material3-pickers` with `TimeInput`, before the 0.5.0 lock freeze** (2–3 days). Best ratio of saving to
   cost (≈ −3.8 to −4.0 MB iOS for apps without pickers, an estimate of which 1.4–1.5 MB is measured on the
   `TimeInput` path; Android only ≈ −0.05 to −0.1 MB, so **not** back under +2.5 MB
   with G1+G3), and its OTA behaviour is the group gate the plan already has, with the same per-group store-release
   property as (a) (section 4).
   Decide now where later pickers, dialogs and sheets go, so none of them lands in core by default. Keep
   `BasicTextField` in core.
   **Done (2026-12-04, feat/size-m3-optional-groups):** `material3-pickers` (tag 18: `TimeInput`, `TimePickerState`,
   `DatePickerState`, `DateRangePickerState`) and `material3-overlays` (tag 19: `SheetState`, `TooltipState`; widgets
   with MS4-18, see its row). Core's lock records the move (`moved`, accepted only while unfrozen). **Measured**
   (at `3019d89aa`, **before #385 merged #377 and #383**, so the row has none of their widgets and the l10n tables are not
   in it; the l10n return is attributed in PR #399 and `docs/size/`; iOS arm64 release, stripped,
   `scripts/keliver-compose-size.sh --only ios`): the Product row (optional groups
   absent) went from 33,332,216 (step 2's result) to **30,724,624 bytes, −2.61 MB**; Product − Native from +11.53 MB to
   **+8.92 MB**, still over the +5 MB budget. The new ProductGroups row (both groups) is 33,332,368, equal to the
   state before the move (+152 bytes): the groups cost what they cost before, and an app without them no longer pays.
   **It is not a shortfall, the estimate was superseded.** The −3.8 to −4.0 MB figure counted about 2.5 MB as reachable
   only through the registry; step 2's type-directed creators had already measured that part at −0.25 MB
   (`docs/size/LINKMAP_2026-12-04.md`), so only the `TimeInput` path (≈ 1.4–1.5 MB measured) was left to remove, and
   −2.61 MB is more than that. The linker maps of this step (`scripts/keliver-size-linkmap.sh`, ProductGroups − Product,
   unstripped symbol bytes: 33,408,603 − 30,800,663 = **+2,607,940**) attribute it: `androidx.compose.material3.l10n`
   **+1,251,600** (absent from Product), the `androidx.compose.material3` package +259,424 (time- and date-picker code),
   `kotlinx.datetime` (`format`, `internal.format`, `internal`) ≈ +0.32 MB (absent from Product's top 60),
   `dev.keliver.compose.material3` (the groups' renderers) +25,632, and the rest compiler-generated symbols
   (+443,360) and Kotlin/Native tables. What stays linked in Product from the moved path is
   only a few entries of `dev.keliver.calls.composeui` (the shared call-record replay: `TimePickerColors` and the picker
   enums among thousands of entries). **The package as a whole is 584,740 bytes in Product, for every call record of
   core's shared lock; the picker entries are a small part of it, not that figure.** **Android** (arm64 APK, stripped libs, Δ over nativeOnly): product +2,841,651 (step 2's record: +2,855,069, so −13 KB), productGroups +2,858,025: as estimated, a few tens of KB, and **not** back under +2.5 MB.
4. **(c) Android `localeFilters`** as a documented adopter knob in the production-host template (0.25 day). No iOS
   fork of Material 3.
5. **(d) QuickJS flags in the next Zipline fork release**
   (3–5 days with the release), if iOS is still over after 1–3.
6. **(e) Decide the iOS budget against the measured result of 1–5**, ideally on the thinned/download metric C9
   names. All of this is an estimate. Step 3 (`TimeInput` out) removes the registry, its only caller, and everything
   reachable only through it, so for an app **without** pickers (C9's Product row: optional groups absent, as coil)
   the result is about **+4.9 to +5.1 MB** on `a21a11b74`'s +8.93 MB basis (#337's +4.04 MB, less what stays of its
   runtime), **plus G1+G3's iOS cost, which was never measured**. Step 2 does not change that case. For an app
   **with** `material3-pickers` the registry stays, so after steps 1 and 3 it stays at about **+8.93 MB** (plus
   G1+G3); at best about **+6.4 MB** once step 2 removes everything only the other 11 state classes reach (≈ 2.5 MB).
   Step 2 matters only there. Re-measuring with `--only ios` at current main
   decides, not a linker map after step 2.
7. **(a) per-app selection: not for 0.5.0.** Revisit after MS4-11 lands and only with MS4-23's gate at tag
   granularity, because it turns "a new screen uses a widget the app had not used" into a store release.
8. Table-driven host protocol: only if still over after all the above, after NF5's measurements close.

## Decisions needed

1. Accept (b) for `TimeInput` (and the rule "pickers, dialogs, sheets are optional groups") before the freeze?
   The type-directed remote objects (step 2) need no decision: they change no API, tag or behaviour, and can be
   scheduled as an ordinary MS4 fix.
2. The iOS budget: #337 added all of the +4 MB. Estimates (section 8): about +4.9 to +5.1 MB for apps without
   pickers after step 3, plus G1+G3's unmeasured cost; for apps with `material3-pickers`, +8.93 MB (plus G1+G3)
   after steps 1 and 3, and at best about +6.4 MB after step 2. Keep +5 MB
   and run steps 1 and 3 first, deciding on the `--only ios` re-measure at main; or move it to the thinned/download
   metric; or accept (a) after 0.5.0 if still over?
3. A QuickJS size pass in the next Zipline fork release (owner-gated publishing)?

## Owner's decisions (2026-12-04)

1. **Yes to (b):** pickers, dialogs and sheets go into optional groups before the v0.5.0 freeze, TimeInput first. Steps 1 (linker map) and 2 (type-directed remote objects) are in progress.
2. **The iOS budget is decided after the measured result** (after steps 1–3).
3. **Yes to a QuickJS size pass in the next Zipline fork release**; publishing stays on the owner's go.

## Attribution: l10n is back in core (2026-12-05)

**Finding.** `androidx.compose.material3.l10n` is in the iOS Product link again at main `8f835d5c3`: 84 symbols
(14,900 bytes each, 1,251,600 bytes) plus `androidx.compose.material3.internal#getString`. #385 had measured Product
without it; the next merge that touched renderers, #383 (MS4-17, inputs, `250082ac9`), brought it back.

**Culprit: Material 3 `TextField` / `OutlinedTextField` (core widgets 77–80: `GenTextField1`,
`GenOutlinedTextField1`, `GenTextField2`, `GenOutlinedTextField2`).** Evidence is a controlled experiment, not a
guess: at `8f835d5c3`, one release link of `keliver-compose-size-ios` `Product` (iosArm64, fresh daemon `-Xmx7g`)
gave 84 l10n symbols and `getString` in the map. The same link with only those four widget factories in
`ComposeUiGeneratedFactory` replaced by `TODO()` (nothing else changed) gave **0** l10n symbols and no
`getString`. Checkbox, TriStateCheckbox, Switch, RadioButton, Slider and BasicTextField were still linked in that
second run, so none of them reaches `getString`. No core renderer calls `getString` itself; the likely path is
Material 3's default error semantics in the text fields (`Strings.DefaultErrorMessage`), which the experiment does not
isolate from the other strings those composables read. What the experiment did not do: name the exact call chain
(ld64's `-why_live` printed nothing through Kotlin/Native, which hides the linker's output; a disassembly was not
run), or tell `TextField` from `OutlinedTextField` (both were stubbed together). The stubbed Product measured
44,213,952 bytes as linked; the unstubbed as-linked size was not kept, so the stripped before/after pair is not
recorded here (the l10n symbols alone are 1,251,600 bytes in the map).

**Not fixed here.** A text field is core by any measure (SIZE_OPTIONS step 3 moves peripheral widgets, never the
ones every form needs), so no optional group was made. Options for the owner, with their costs:

1. **Accept it.** +1.25 MB iOS (stripped, about the l10n symbols), no work; iOS stays further over the +5 MB budget.
2. **Host renderer avoids the default.** Material 3 reads the string only when it builds the default error
   semantics; a renderer that sets its own `semantics { error(...) }` does not change which composable runs, so this
   likely does NOT drop `getString` unless the text field is replaced by a Keliver copy built on `BasicTextField` and
   `TextFieldDefaults` pieces. Cost: days, and a fork of text-field behaviour that must follow Material 3 updates.
3. **Optional group `material3-text-strings` or `material3-text-fields`.** Moves the four widgets out of core; an app
   without them saves the bytes, an app with them pays. Cost: an `@Widget` move through `moved` (locks append-only),
   and every form screen needs the group, so most apps would link it anyway.
4. **Trim l10n (option (c), section 5).** A fork of Material 3's tables for a chosen locale list; the biggest saving
   for any app that needs text fields, the most upkeep.

**Decision needed:** which of 1–4. Recommendation: 4 if text fields stay in core (it is the only option that
removes the bytes for apps that use them), else 1 until the QuickJS pass has measured.
