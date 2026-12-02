# Size budget: options for the owner (2026-12-02)

Status: **design note for a decision.** Nothing here is built. Sizes are **estimates** from the maintainer's
symbol breakdown of the iOS Product executable and the measurements in
[`MS4_SIZE_2026-11-29.md`](MS4_SIZE_2026-11-29.md) (#352); each says what would confirm it. Costs are in
agent-days, the unit of [`MS4_PLAN.md`](MS4_PLAN.md).

## 1. The problem

Q11's budgets (C9 in [`PLAN_2026-11.md`](PLAN_2026-11.md)), on main with Zipline `.2`:

| Budget | Measured | Over by |
|---|---|---|
| iOS app increase ≤ +5 MB (stripped arm64 executable, over native Compose) | +8.93 MB | **3.93 MB** |
| Android APK increase ≤ +2.5 MB (arm64, libraries stripped) | +2.59 MB (+2.68 with G1+G3) | **0.09 MB** (0.18) |
| Bundle ≤ 2.5 MB | 2.07 MB raw | within |

The maintainer's breakdown of the iOS Product executable (absolute, not the Δ): native/C ≈ 2.4 MB,
`androidx.compose.material3.l10n` 1.2 MB, `androidx.compose.foundation.text` ≈ 0.6, Keliver's generated core
renderers ≈ 0.6 and root ≈ 0.5, the Zipline loader ≈ 0.3, kotlinx.serialization ≈ 0.35, kotlinx.datetime ≈ 0.33.
A bisect of which merges added the +4 MB since #327 is running separately; this note does not depend on its result,
but section 8 says how it changes the order.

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
   none of which has a generated widget yet. This arrived after #327 (MS4-43 is one of the two changes #352 names
   for the growth) and grows with every state class added.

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
**Moving `TimeInput` out of core after the freeze changes a published tag**, which the append-only check forbids.
So (b) for widgets that exist today must land before the candidate; for widgets not yet generated it is only a
choice of which config they are added to.

**Cost.** 2–3 agent-days for `material3-pickers` with `TimeInput` (one group, like coil, on MS4-03's code and MS4-41's
per-group tasks), +1 per further group. Each later picker/overlay widget costs nothing extra.

**Size effect (estimate).** If `TimeInput` is core's **only** caller of Material 3's `getString` (no renderer in
core calls it directly; `Text`, `Button`, `Card`, `Surface`, `TopAppBar`, `Scaffold`, `ListItem`, `IconButton` and
`HorizontalDivider` do not use Material 3's strings, as far as we know of material3 1.9), the l10n tables become
unreachable: **iOS −1.2 MB** for l10n plus the picker internals, **≈ −1.3 to −1.5 MB** in all, for every app that
does not opt in. Android: the time-picker code R8 keeps (≈ −0.05 to −0.1 MB), which would bring Android back under
+2.5 MB on main (not with G1+G3). `text-input` would add ≈ −0.3 MB iOS for apps without input. Without the
type-directed fix of section 6, moving `TimeInput` out also takes the whole remote-object registry with it (its only
caller), so (b) alone would show the registry's saving too; with that fix, (b)'s own share is l10n and the time
picker. To confirm before building: link the iOS Product executable with `-Xlinker -map` (or compare `nm` of the
l10n symbols) with `GenTimeInput1` removed by hand; half a day.

**OTA.** The good outcome by design: it is a **group** decision, which MS4-23's gate already models (the signed
manifest carries the group levels the guest needs, a template declares its own through H0, and a host skips at
lookup and refuses at load with `compose-missing`). One thing to settle in MS4-23's design: an optional group the
host was built **without** must count as a level it lacks (level 0), so a bundle that uses a picker is refused rather
than drawn with an empty node. Until MS4-23 lands, such a node reports once (MS4-04) and draws nothing. An app
chooses its groups once, at the host release, by capability ("we take dates"), not by tracking which widgets its
current screens happen to use. New screens using widgets inside the groups it ships still go over the air.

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

**Size effect.** iOS up to −1.2 MB (all of it, when unreachable; ≈ −1.1 MB with a fork keeping a few locales).
Android: none on the Δ; an adopter's APK loses the other locales' strings (≈0.1–0.3 MB, all libraries together).

**OTA.** None: strings are host code and data; a bundle cannot need a locale the host lacks, but a host built with
`localeFilters` shows Material's built-in labels (e.g. a picker's "Hour") in English for a dropped locale. That is
the adopter's choice, and the same as for a native app.

## 6. Option (d): other levers

| Lever | How, here | Cost | Size effect (estimate) | Risk / OTA |
|---|---|---|---|---|
| **Measure first: a linker map** | Link the iOS Product executable with `-Xlinker -map` in `keliver-compose-size-ios`, attribute by package, diff against Native | 0.5 | none; makes every number here measured | none |
| **Type-directed remote objects** (section 2, item 4) | The generator knows each state parameter's class (it already emits the cast). Emit one creator per class (`hostTimePickerState(wire, report)`, the body of today's `when` branch) and call that from the renderer; keep the `when` only where the class is not static, if anywhere. A wire of another type is reported as a mismatch, as an unknown tag is | 1 | **Unmeasured, possibly the largest single lever**: with `TimeInput` linked, everything but `TimePickerState` (date pickers and their calendar model, sheet, tooltip, sliders, pager, grids) becomes unreachable. Guess: iOS −0.5 to −2 MB, Android −0.05 to −0.2 MB; the linker map decides | none for OTA (the same widgets, the same states, the same wire); a pure generator change with golden tests |
| **QuickJS build flags in the Zipline fork** | `-Os`, LTO and `-dead_strip` on the native library; check which QuickJS features Zipline never calls (e.g. the source parser if every bundle is bytecode; `libunicode` tables only regexes and `normalize` need) | 2–4 + a fork release (owner-gated, review mode) | iOS −0.2 to −0.5 MB; Android `libquickjs.so` −0.1 to −0.3 MB | a feature a guest needs at run time fails only on a phone; needs the fork's full test suite on both ABIs |
| **A table-driven host protocol** | Replace one `WidgetHostProtocol` class per widget (and one serializer branch per modifier) with generated property tables and one generic class | 3–5 | part of root's ≈0.5 MB: −0.2 to −0.3 iOS | touches the hot path NF5 measures (frame rules, `version` paths); a perf re-run is required |
| **kotlinx.datetime** | No Keliver module depends on it directly (no `build.gradle` names it), so it is transitive. Two candidates: Material 3's date-picker calendar model on the non-Android targets, reached through `rememberDatePickerState` in the registry above, or Zipline's loader. The linker map says which. If it is Material 3's, the type-directed row removes it for free; if Zipline's, replace its uses in the fork with `kotlin.time` | 0 or 1 + a fork release | iOS up to −0.33 MB | none, or upstream divergence in the fork |
| **kotlinx.serialization** | The protocol is JSON; generated serializers per property type. The owner's 2026-11-29 decision already says: measure serialization's share before any binary protocol | (measurement only now) | unknown; most of ≈0.35 MB is the runtime, which stays | none now |
| **Adopter guidance** | Do not `export()` Keliver modules into an iOS framework (Objective-C export keeps their whole public API); release builds only | 0.25 (docs) | avoids several MB an adopter could add by accident; not in C9's Δ | none |

## 7. Option (e): raising the budget

Q11's iOS budget was raised once already (+3 → +5 MB, 2026-11-28). Raising it again costs nothing in agent-days.
Arguments for: the Δ is over **native Compose**, an upper bound (#327's M1 caveat); an app not on Compose pays the
Compose baseline too, which no budget counts; the stripped executable is not the App Store's thinned download
(compression roughly halves code), so the metric is pessimistic for users; the Flutter comparison (#291) puts
Flutter's Android cost at 16 MB against Keliver's 3. Arguments against: the budget is what an adopter is told, and
"we raised it twice" invites the question of a third time; the product will grow (G1/G3, MS4's remaining groups)
before 0.5.0, so a raise now must leave room for that or be raised again.

A middle way: **redefine the iOS metric as C9 already words it** ("thinned arm64 build") and measure the App Store's
download and install sizes from an `.ipa` export, which the harness does not do today (1 agent-day; needs a signing
identity only for export, not for a phone).

## 8. Recommendation and order

1. **Linker map now** (0.5 day). It confirms (or refutes) that `TimeInput` is the only path to l10n and turns the
   estimates above into measurements. Fold in the bisect's result: #352 names MS4-43 (remote objects, state classes
   through the protocol) and MS4-07 (include lists, generated stub and curated-error code) as the product changes
   since #327; if the +4 MB is mostly code one of them links but no renderer needs on a phone (error stubs are a
   guest-side concern), fixing that comes first and may be worth more than everything below. G3 is not on main yet
   (no product module depends on `keliver-compose-calls*`), and when it lands it adds to the iOS figure.
2. **Type-directed remote objects** (1 day, section 6's second row). No OTA or API consequence, every app gains,
   and it stops the registry growing into every app as MS4-38 and later add state classes. Do it even if the map
   shows a small saving today. It can run beside step 1.
3. **(b) `material3-pickers` with `TimeInput`, before the 0.5.0 lock freeze** (2–3 days). Best ratio of saving to
   cost (≈ −1.3 to −1.5 MB iOS, Android back under), and its OTA behaviour is the group gate the plan already has.
   Decide now where later pickers, dialogs and sheets go, so none of them lands in core by default. Keep
   `BasicTextField` in core.
4. **(c) Android `localeFilters`** as a documented adopter knob in the production-host template (0.25 day). No iOS
   fork of Material 3.
5. **(d) QuickJS flags (and kotlinx.datetime, if the map puts it in Zipline) in the next Zipline fork release**
   (3–5 days with the release), if iOS is still over after 1–3.
6. **(e) Decide the iOS budget against the measured result of 1–5**, ideally on the thinned/download metric C9
   names. On the estimates, steps 2 and 3 leave iOS somewhere between +5.5 and +7.5 MB: **probably still over
   +5 MB** unless the map shows the registry was most of the +4 MB, so the owner will likely have to choose between
   a raise and (a).
7. **(a) per-app selection: not for 0.5.0.** Revisit after MS4-11 lands and only with MS4-23's gate at tag
   granularity, because it turns "a new screen uses a widget the app had not used" into a store release.
8. Table-driven host protocol: only if still over after all the above, after NF5's measurements close.

## Decisions needed

1. Accept (b) for `TimeInput` (and the rule "pickers, dialogs, sheets are optional groups") before the freeze?
   The type-directed remote objects (step 2) need no decision: they change no API, tag or behaviour, and can be
   scheduled as an ordinary MS4 fix.
2. The iOS budget: keep +5 MB and accept (a) after 0.5.0, raise it after step 4's measurement, or move it to the
   thinned/download metric?
3. A QuickJS size pass in the next Zipline fork release (owner-gated publishing)?
