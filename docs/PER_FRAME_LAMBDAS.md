# Per-frame lambdas: the design note (MS4-51a)

**Status: draft for review, 2026-12-04.** MS4-51a of [`MS4_PLAN.md`](MS4_PLAN.md) (section 2.1, the rows
MS4-51a and MS4-51b; section 5's risk row "the expression binding's mechanism"; section 6.1's Q3 and
Q7). The owner chose on 2026-11-26 **(c), a host-side expression binding, with (b), compile errors, for
anything it cannot express**; review-314 narrowed it to **K12 value lambdas**, with **K7 slots
parameterised by host state staying compile errors**. This note weighs the three mechanisms the row
names, recommends one, re-sizes MS4-51b, and lists what the owner must decide. It decides nothing that
[`DECISIONS.md`](DECISIONS.md) or the plan of record decide. Section 11 records the spike.

Terms used here:
- **a host input**: a value the host has every frame and the guest does not: an animated reference's
  current value (`animate*AsState`, the infinite transitions of MS4-20), or a remote object's field
  (G2, MS4-43: `SwipeToDismissBoxState.progress`);
- **a form**: what crosses instead of the lambda, a small function of one host input that the host
  evaluates each frame;
- **probing**: evaluating the guest's lambda at chosen values of its host input, to recognise its form.

## 0. Summary

1. **Recommended: run-time probing** (the plan's default), with review-314b's four rules, and two
   widenings this note proposes: the forms are **continuous piecewise-linear functions of one input with
   at most 4 corners** (affine, `lerp`, `coerceIn`/`AtLeast`/`AtMost` and `abs` are its cases), and a
   form may be **rounded** (`roundToInt()`) and **built into a hand-codec constructor** (`IntOffset`,
   `Offset`, `IntSize`, `Size`, `Dp`). One host input per lambda (per setter, for `graphicsLayer {}`).
2. **On Google's samples the three routes barely differ.** Of the 695, 11 samples write a per-frame
   lambda or a layer-phase read (section 2.2). Reads only serves 8 of them, probing the same 8, and a
   compiler plugin 9; the other two need no binding (a Boolean field, a guest clock). Google writes the
   simplest lambda that shows each API. **The difference is in app code** (section 2.3): `1f - x`,
   `lerp`, `coerceIn`, scroll and drag offsets scaled or clamped, pager page transforms. Reads only
   serves none of those; probing serves all but the eased and two-input ones.
3. **Of the 22 K12 parameters** the slot classifier reports, the binding serves 4 (`progress` ×2,
   `offset {}`, `absoluteOffset {}`), plus `graphicsLayer {}`'s setters (K10, an error stub in G3 for
   layer-phase reads). The rest are served elsewhere or stay errors (section 2.1).
4. **The wire** is one hand-codec value (`PerFrameForm`, JSON, section 5): the input (an animated
   reference with its target and spec, or a remote object's id and field tag), one form per output
   component, and a fallback value. Its grammar is versioned by a lock entry of the core group, so
   MS4-23's group-level gate covers it.
5. **Host cost per frame:** one snapshot read, at most 4 comparisons, one multiply-add, an optional
   round: the same work as Compose's own lambda. **Nothing crosses the bridge while the input moves.**
   The guest pays for probing once per change: 213–270 lambda calls in the spike (section 11), about a
   millisecond on the A12 by the guest profile's Mac-to-A12 ratio (section 6; an estimate, unmeasured).
6. **What the developer sees:** a K12 parameter the binding never serves, and every K7 slot, fails to
   compile with a message (today's stubs). A lambda the binding cannot express fails **at its first
   composition**, in a debug build and in the editor's canvas, with a message that names what it read,
   what the host evaluates and the alternative; a release build reports it and shows the value at rest
   (section 7). Only a compiler plugin moves those to compile time, and its errors would not show in the
   IDE (bar 5).
7. **Q3 is the owner's.** This note is written for the recommendation, the read log. Under tagging the
   mechanism is the same; section 8 lists the five things that change, about +0.5 day on MS4-51b.
8. **MS4-51b re-sized: 6.5 days** (provisional 5.5–7.5; was 5.5), so MS4-51 is 8.5 of its 6–9. L1 ends
   one working day later (section 9.2). Reads only: about 4.5. The plugin: 12–18 (the row's figure,
   not re-derived).

## 1. Why a per-frame lambda cannot simply be sent

Compose reads these lambdas late, on purpose. `LinearProgressIndicator(progress = { … })` reads its
lambda in the draw phase, `Modifier.offset { … }` in placement, `graphicsLayer { … }` in the layer
phase, so an animated or dragged value changes pixels each frame **without recomposing**. That is
bar 3's "in motion", and the reason Material 3 1.4 deprecated the `Float` overloads of the progress
indicators (eff-codegen C7: the lambda overload is the only non-deprecated determinate one).

In Keliver the lambda is guest code in QuickJS. The host cannot call it per frame: a call is a bridge
round trip, and the guest's frame clock steps at about **2.8 values a second on the A12** (#245). The
generic K12 handling eff-codegen C7 first proposed (evaluate in the guest, re-send when a read changes)
compiles and renders, but at the guest's rate: exactly what animated references (Gate B) avoided.

So the host needs a description of the function. Kotlin/JS gives the guest no way to trace `Float`
arithmetic: a `Float` is a JS number, its operators cannot be overloaded or intercepted, and (a fact
this note relies on) **Kotlin/JS keeps a `Float` as an unrounded double** (MS4-13's fix round of
`CallRecordsTest`, commit `2e89cce32`, says so in its test). A description can come only from evaluating the lambda
(probing), from restricting it to what needs no arithmetic (reads only), or from the compiler
(a plugin). Those are the three routes.

## 2. What needs it

### 2.1 The K12 report

MS4-09's slot classifier reports every function-typed parameter of `core.json`'s 27 packages by kind
(`GenericSurveyTest.slotKindReport`, `keliver-compose-generator/slot-kinds.counts`): **22 are K12**.
Re-run on this branch's base (`49c16f2ec`), by declaration:

| K12 parameter | Count | Disposition in this note |
|---|---|---|
| `LinearProgressIndicator.progress`, `CircularProgressIndicator.progress` (`() -> Float`) | 2 | **Bound** (MS4-51b) |
| `Modifier.offset`, `Modifier.absoluteOffset` (`Density.() -> IntOffset`) | 2 | **Bound** (MS4-51b); the `Density` receiver is the guest's `UiConfiguration.density` (section 3.1) |
| `rememberPagerState.pageCount`, `PagerState.pageCount` (`() -> Int`) | 2 | Served already: G2 samples a factory's lambdas in the guest and re-sends them on change (`RemoteObjectWire.init`). A page count changes with data, not per frame |
| `SheetState.positionalThreshold`, `.velocityThreshold`; `AnchoredDraggableState.velocityThreshold` ×2 (`() -> Float`) | 4 | Factory arguments the host reads at a gesture. Sampled like `pageCount` when they read only guest state; a read of the host's density inside them is an error. MS4-39 and MS4-47 own them |
| `ScrollAxisRange.value`, `.maxValue` (`() -> Float`) | 2 | Semantics (MS4-45): accessibility reads them on demand, not per frame. Sampling suffices; MS4-45 may reuse the form for a scroll-state field |
| `Color.takeOrElse`, `Dp.takeOrElse`, `TextUnit.takeOrElse` (`() -> T`) | 3 | Not per-frame: each is an `inline` function whose block runs at once, in the caller. A classifier refinement (an `inline` function's lambda runs in the guest) makes them plain guest functions; MS4-07 or MS4-13, not this binding |
| `PlatformInsets.getLeft/Top/Right/Bottom` (`() -> Int`) | 4 | A platform type: stays an error stub |
| `MutableContentTransform.initial/targetOffsetVelocityProvider`, `MutableTransform.offsetVelocityProvider` (`() -> Offset`) | 3 | Compose 1.12's experimental transitions: stay error stubs (MS4-07's experimental class) |

Two more containers bind in MS4-51b though they are not K12 by type:
- **`graphicsLayer { … }`'s setters** (K10; MS4-22 records the block in the guest, and a read of a
  layer-phase value is an error stub there). Each setter's value is a form; the row of MS4-51b names it.
- **`ColorProducer`** (`BasicText(color = { … })`): a `fun interface`, so the survey, which counts
  function types, does not see it (eff-codegen C7 names it). Pass-through and constants only (section
  3.1, colours).

Recorded **draw** commands' arguments (`drawBehind { drawRect(color, alpha = anim.value) }`, G3's
follow-up "M4 animated draw arguments") are the same problem in another container. They are not in
MS4-51b's scope; section 10 asks whether they join it.

### 2.2 Google's samples

The 695 AndroidX `@Sampled` functions of eff-samples (material3 1.4.0; foundation, foundation-layout,
animation, animation-core and ui 1.12.1) were classified on the `research/google-samples` branch, whose
`results/` tables name each sample's missing names (`classes.tsv`, `names-all.tsv`). The sources
themselves were not committed (eff-samples §2) and could not be fetched in this session, so the table
below takes **the samples whose missing names include a K12 overload or `graphicsLayer`** from those
tables, and reads each one's lambda from AndroidX's sources at the pinned commits **from memory**.
"Sure" rows follow from the data alone (for example, the progress indicators' only determinate overload
is the lambda); "likely" rows rest on memory. **MS4-05's vendored copy confirms or corrects this table**
(a five-minute check once the samples are in the repository).

| # | Sample (module) | The lambda | Its input | Reads only | Probing | Plugin | Sure? |
|---|---|---|---|---|---|---|---|
| 1 | `LinearProgressIndicatorSample` (material3) | `progress = { animatedProgress }` | animated `Float` | yes | yes | yes | sure |
| 2 | `CircularProgressIndicatorSample` (material3) | `progress = { animatedProgress }` | animated `Float` | yes | yes | yes | sure |
| 3 | `PullToRefreshLinearProgressIndicatorSample` (material3) | `progress = { state.distanceFraction }` | remote field | yes | yes | yes | sure |
| 4 | `OffsetPxModifier` (foundation-layout) | `offset { IntOffset(offset, offset) }` | guest state only | yes (a constant) | yes | yes | sure |
| 5 | `AbsoluteOffsetPxModifier` (foundation-layout) | `absoluteOffset { IntOffset(offset, offset) }` | guest state only | yes (a constant) | yes | yes | sure |
| 6 | `AnchoredDraggableDynamicAnchorsSample` (foundation) | `offset { IntOffset(state.requireOffset().roundToInt(), 0) }` | remote field, rounded | yes (rounded pass-through) | yes | yes | likely; also needs MS4-46 and MS4-47 |
| 7 | `AlphaAnimationSample` (animation-core) | `graphicsLayer { this.alpha = alpha }` | animated `Float` | yes | yes | yes | likely |
| 8 | `InfiniteProgressIndicator` (animation-core) | `graphicsLayer { scaleX = scale.value; scaleY = scale.value }` | infinite transition (MS4-20) | yes | yes | yes | likely |
| 9 | `PullToRefreshScalingSample` (material3) | `graphicsLayer { scaleX = scaleFraction(); … }`, `scaleFraction = { if (isRefreshing) 1f else LinearOutSlowInEasing.transform(state.distanceFraction).coerceIn(0f, 1f) }` | remote field, eased | **no** | **no** (an easing curve) | yes, if its grammar has easing | likely |
| 10 | `CanScrollSample` (foundation) | `graphicsLayer { alpha = if (state.canScrollBackward) 1f else 0f }` | a `Boolean` field | not a per-frame value: read as a field (section 3.1) | same | same | likely |
| 11 | `AnimateFadeIn` (ui) | `graphicsLayer { alpha = animatedAlpha.value }` | a guest `Animatable` | guest clock: a constant re-sent each guest frame, under MS4-21's opt-in | same | same | likely |

So **reads only and probing each serve 8 of the 11** (rows 1–8) **and the plugin 9** (row 9 too, if
its grammar carries easing calls); rows 10 and 11 need no binding. Five more animation-core and
animation samples are classified as needing G3 and MS4-20 (`AnimateFloatSample`, `InitialStateSample`,
`PathEasingSample`, `suspendAnimateFloatVariant`, `AVScopeAnimateEnterExit`); from memory they animate
on the guest clock or through parameters, not through a per-frame lambda, but they are the first to
check against the vendored copy. **Google's samples do not separate the routes**; eff-samples warned
that they measure API breadth, not app usage.

### 2.3 What app code writes

The patterns the routes do separate on, from the plan's own examples (the MS4-51a row; MS4-47; MS4-18)
and from the Compose documentation's guides (pager, swipe, collapsing toolbar):

| Pattern | Form | Reads only | Probing | Plugin |
|---|---|---|---|---|
| A swipe background fading in: `graphicsLayer { alpha = state.progress }` | pass-through | yes | yes | yes |
| An inverted, clamped progress: `progress = { (1f - state.progress).coerceIn(0f, 1f) }` | clamped affine | no | yes | yes |
| A drag offset: `offset { IntOffset(state.requireOffset().roundToInt(), 0) }` | rounded pass-through | yes | yes | yes |
| A scaled swipe background: `graphicsLayer { scaleX = lerp(0.8f, 1.2f, state.progress) }` | affine | no | yes | yes |
| A parallax header: `graphicsLayer { translationY = scroll.value * 0.5f }` | affine (needs `ScrollState.value` as a field; MS4-15 left it unfunded) | no | yes | yes |
| A collapsing header: `offset { IntOffset(0, -min(scroll.value, maxPx)) }` | clamped affine, integer | no | yes | yes |
| A pager page transform: `graphicsLayer { alpha = lerp(0.5f, 1f, 1f - abs(state.getOffsetDistanceInPages(page)).coerceIn(0f, 1f)) }` | three corners | no | **yes, with this note's widening** (corners and a read with an argument) | yes |
| The same written with two fields: `(state.currentPage - page) + state.currentPageOffsetFraction` | two inputs | no | no (its message names `getOffsetDistanceInPages`) | yes |
| An eased pull indicator: `LinearOutSlowInEasing.transform(state.distanceFraction)` | a curve | no | no (its message names an animation spec) | yes, with easing in its grammar |
| A guest drag state times an animation: `offset { IntOffset((drag.value * anim.value).roundToInt(), 0) }` (the row's gate case) | affine in `anim`, re-probed when `drag` changes | no | yes | yes |

## 3. The three routes

### 3.1 Run-time probing (recommended)

**Where it runs.** In the generated stub of a bound parameter, at composition, in the guest: the
lambda is the stub's argument, the stub probes it, and sends the form as the parameter's property.

**Steps.**
1. **Discovery, and the reads of every probe.** The lambda runs once at rest in **probe mode**, under a
   snapshot read observer. Two hooks name the host inputs it reads:
   - an animated reference's `State` getter (MS4-20's read log: in probe mode it records the reference and
     appends **nothing** to the log);
   - `RemoteObject.read(member)` (G2): in probe mode it records `(object id, member)` without marking the
     field observed. **This matters:** an observed field is reported to the guest every frame it changes
     (G2's rule), which is the traffic the binding exists to remove.

   **The hooked reads are recorded at EVERY probe, not only at discovery** (review H2). Discovery's set
   is the form's input set. In probe mode **only the chosen input returns the probe value; any other
   hooked read aborts the probe** with the two-input error, and a probe that does not read the chosen
   input is the same error. Without this, `{ if (a.value < .5f) a.value else b.progress }` discovers `a`
   alone at rest, and at 0.75 `b.progress` would answer 0.75 too, so every result fits a pass-through of
   `a`: the host would show `a` where Compose shows `b`, and a debug check that also evaluates in probe
   mode would reproduce the wrong answer and pass. **The debug check substitutes only the bound input**,
   so that read aborts there too. The spike measures both (section 11): the first draft reads the lambda
   as a pass-through, the revision refuses it.

   Reads of guest snapshot state are recorded by the observer (rule (2)). Discrete host fields
   (`Boolean`, enums) are read as fields, not hooked: they change at events, not per frame, so they
   are constants of the form, re-probed on change, one round trip late (`CanScrollSample`). The
   `offset {}` receiver's `Density` is the guest's `UiConfiguration.density`, a constant re-probed on
   change; a read of the font scale, which the guest does not have, is an error.

   **Which fields are inputs is metadata, not a type** (review M1). `Float`, `Double` and `Int` by type
   would make `currentPage`, `settledPage`, `targetPage` and `firstVisibleItemIndex` (discrete `Int`s)
   inputs, and `alpha = if (listState.firstVisibleItemIndex > 0) 1f else 0f` (the common "shadow once
   scrolled" pattern) a "jump" error, while `firstVisibleItemScrollOffset` is genuinely per-frame. So G2's
   generator (MS4-43; the survey in `keliver-compose-generator`) emits for each remote field **a
   per-frame flag and a domain** (`progress` is per-frame in 0..1; `firstVisibleItemScrollOffset` per-frame
   in 0..2^24 px; `currentPage` is not per-frame: an ordinary observed read). A field without the flag is
   read as an ordinary field, never hooked; **an `Int` field is an input only when flagged**. For an
   animated reference the domain is the value's own (a `Float` animation's is the whole `Float` range; a
   `Dp` animation's 0..2^24 dp), and the flag is always set. The flag and the domain are lock-tracked
   with the field, so a lock reset is the only way to change them (MS4-23's gate carries it).
2. **Count the inputs.** None: the form is a **constant** (it still re-probes when the guest state it
   read changes: rows 4 and 5). Two or more at discovery: an error. One: probe it, with step 1's per-probe
   rule.
3. **The ladder** (rule (1)). The input's usual range (a fraction's 0–1; an offset's ±1000 px: from the
   field's metadata), then powers of two out to **the domain's bound, at most ±2^24** (the range in which a
   `Float` holds every integer), and the bound itself. **The ladder never leaves the domain** (review
   L5): a lambda that validates its input (`require(abs(x) <= 100f)`) or indexes a list throws at ±2^24
   though it is fine on its real domain, and the spike shows the first draft refusing it and the bounded
   ladder recognising it. A throw **inside** the domain is an error; a throw at NaN stays one the form
   records. Probe values are `Float`-representable (`Math.fround` on Kotlin/JS), as the host's inputs are.
   **An `Int` input** (a flagged field only) takes the integers: its ladder is integers, its corners are
   located on integers, and "continuous" means the lambda's values at neighbouring integers lie on the
   segment's line within the tolerance (nothing is claimed between integers, which the host never
   reads).
4. **Repeat** (rule (3)): a run's first and last evaluations are at one input inside the usual range
   (not at a far rung, where a `Float` is too coarse to show a change: at 2^24 a drift of 0.5 rounds
   away, so a first draft of the spike that repeated the far rung would have passed its own `var` case).
   A different result means a read the guest cannot observe (a plain `var`,
   a clock, a random number): an error.
5. **Fit: segmentation and corners** (review M3; each rule below is exercised in section 11).
   - **A segment is a run of at least 2 probes on one line.** The results are walked in input order; a
     probe joins the open run if it lies on the line through the run's point nearest 0 and the run's
     farthest point, within the tolerance plus what those two points' own rounding carries along the line.
     A constant run (the same bits) continues only with the same bits: a clamp's bound is exact.
   - **A corner is located by bisection on the `Float` bit pattern**, between the last point on the open
     run and the first that is not: about 31 probes for any corner, whatever the magnitudes (the "about 30
     per corner" assumes it). Next to a **constant** side the located float is exact and joins its run.
     Between two **sloped** sides the bisection is only as sharp as the tolerance, and the first
     measurement showed the located corner up to 5.7e-7 past the true one (a pager's, 4.5 ULPs), and the
     point it located, on the other line, took the segment's slope off by 5e-7 when it joined the run: so
     that point is **not** added to the run, and the corner is **placed where the two fitted lines meet**.
   - **Two corners between adjacent probes** (`coerceIn(.41f, .42f)`: both between 0.375 and 0.5) put a
     third line between two probes. The bisection assumes one corner, so the validation probes (step 7)
     find the mismatch and the form is **refused**, never misread. The spike measures this case
     (section 11). A developer who writes a clamp that narrow gets the not-piecewise-linear error and
     the alternative.
   - **At most 4 corners**; the fifth is the same error (the spike's five-`abs` sum). The form must be
     continuous: a jump between two probes (a branch, `if (x < 0.3f) 0f else x`) is an error. Constant
     end segments are a clamp's bounds and are kept as **exact values**, so `== 0f` and `== 1f` hold where
     Compose's do.
6. **Rounded forms** (an `Int`-typed output, so the stub knows). Fitted from the **steps**: the first input
   past 0 at which the result leaves its value at 0 has the exact value at a half above it; the first input
   at which it reaches its value at a far input has the exact value at that value less a half. Both are
   located by bisection on the bits, and slope and intercept come from the two steps (the relative error
   in the slope is about 2^-24, not up to 1 ÷ the span as whole numbers would give). A monotone line only;
   a rounded form that clamps, or that has corners, is **not in 0.5.0's grammar** (the spike did not
   cover it; it is an error with the not-piecewise-linear message).
7. **Validation, inside the real domain** (review M3). Two irrational fractions of every gap between
   neighbouring probe points re-check the fit, against a branch hiding between ladder points; since the
   ladder stops at the domain's bound (step 3), all of them are inside the domain. **Sixteen further
   probes at irrational fractions of the usual range** are added, because for an unclamped form the gaps
   beyond the usual range are far outside a fraction's 0–1, where only the ten ladder points would
   otherwise validate. What still hides is caught by the debug-build check (section 7).
8. **Re-probe** when a recorded guest state changes, as G3's `RecordedBlock` re-records under
   `derivedStateOf`. **There is no weaker path for a re-probe** (review M2). A first draft refitted the
   previous corners from a handful of evaluations; the spike shows it passing a form whose corner count
   a guest-state change had changed (`if (pinned) p.coerceAtMost(2000f) else p`: when `pinned` flips,
   eight evaluations in 0..1 still fit the old corner-free form, and only the full ladder finds the
   corner at 2000). **Every re-probe runs steps 1–7 in full**; the only saving allowed is skipping the
   re-location of a corner the ladder has just re-confirmed (2 probes either side instead of the
   bisection), about 30 calls each. A lambda whose guest state changes every guest frame (row 11) pays the
   probe each frame, which the per-site budget of section 9.3 bounds.

**Inputs in 0.5.0:** an animated reference (`Float` and `Dp` take forms; `Color` and MS4-20's vector
types pass through); a remote object's per-frame-flagged `Float`, `Double` or `Int` field; a no-argument
read that is a field in disguise (`requireOffset()`: the `offset` field, with `NaN` an error, as Compose
throws there); and a read with guest-constant arguments where G2 exposes one
(`getOffsetDistanceInPages(page)`, for pagers). **Two of these inputs are not funded elsewhere in the
plan**: `ScrollState.value` (MS4-15 left it unfunded) and `getOffsetDistanceInPages` (a pager
configuration of MS4-38, not recorded there as a dependency of this binding). Until they are, the
patterns that need them (the parallax header, the pager page transform) are errors, and section 2.3 and 3.4
count them so; **MS4-51b depends on both rows adding them, or the patterns drop out of its scope**
(section 10).

**Outputs:** `Float`, `Int`, `Dp`; `IntOffset`, `Offset`, `IntSize`, `Size`, each component its own form
of the **one** input; `Color` only as a pass-through or a constant. A per-channel colour form is not
offered: Compose's colour `lerp` works in Oklab, which is not piecewise-linear in the channels, an
8-bit colour quantises each channel, and a theme colour is a reference whose channels the guest does not
have. A colour that follows an animation is `animateColorAsState`'s job.

**`graphicsLayer {}`.** Each setter is one form, with one input per setter. Which input a setter
depends on is found by perturbation (move one input, see which setters change), not by read order, so
`val p = fraction(); scaleX = p; scaleY = p` works. A setter that depends on two inputs is an error.

### 3.2 Reads only

The fallback the plan holds if probing proves unsound. No fitting and no tolerance: the result must be
**bitwise** the input itself (or the input rounded, inside a constructor whose other components are
constants), or a constant. Discovery, the hooks, the read observer, the repeat, the codec, the host
evaluation and the debug check are the same as probing's. It serves rows 1–8 of section 2.2, and of
section 2.3 only the pass-throughs. Everything with arithmetic gets the error, whose message names
the declarative alternative: animate the derived value with its own `animate*AsState`, which cannot
follow a remote object's field. **For a drag or a swipe that follows the user's finger, reads only has
no answer**: the visuals MS4-47's row expects to bind through MS4-51b would be limited to the raw offset.

### 3.3 A narrow compiler plugin

Q7's contingency. At each bound call site, a Kotlin compiler plugin translates the lambda's body into an
expression tree at compile time, or reports an error. **What it would buy:** any grammar it chooses
(several inputs, branches as selects, easing calls: rows 9 and the two-input pager form), the
**guest's own order of operations** on the host, so equality would be bitwise wherever both sides
compute in `Float` (but not against the guest's own evaluation on Kotlin/JS, which is in doubles), and
errors at build time instead of first composition. **What it costs** (the row, review M1): about 12–18
agent-days; a new published artifact and Gradle subplugin; ordering against the Compose compiler, which
memoises lambdas under strong skipping; FIR diagnostics that IntelliJ's K2 mode does not show for a
third-party plugin (bar 5 wants the error in the editor of code); every guest compilation (the js
bundles, the wasmJs canvas, the jvm and iOS same-source tests) must apply it; re-validation on every
Kotlin minor; and it re-admits a narrow form of C4, which the efficiency review rejected. Nothing in
this note's evidence asks for it: on Google's samples it serves one more sample than probing, and
that sample's easing is better written as an animation spec.

### 3.4 The routes side by side

| | Probing (recommended) | Reads only | Compiler plugin |
|---|---|---|---|
| Google's samples served (section 2.2, rows 1–9) | 8 | 8 | 9 |
| App patterns of section 2.3 served (10 rows) | 8 | 2 | 10 |
| Equality with Compose | bitwise for pass-throughs, constants and clamp bounds; else within 4 ULPs of the largest term, ±1 near a rounding half (section 4) | bitwise | bitwise where both sides compute in `Float`; within ULPs of Kotlin/JS's doubles |
| Where an unexpressible lambda fails | first composition (debug, canvas); reported in release | first composition | build time; not in the IDE |
| A branch between probe values | guarded (off-ladder probes, the debug check), not proven | cannot pass (bitwise at every probe; a branch to another value shows) | n/a: branches are compiled |
| Wire | `PerFrameForm`, one hand codec | the same codec, fewer node kinds | an expression tree: bigger grammar, same versioning |
| Host cost per frame | one read, at most 4 comparisons, one multiply-add, a round | one read, a round | the tree's ops |
| Guest cost per change | 213–270 lambda calls in the spike (fast path: a handful) | 3–5 lambda calls | none |
| New artifacts | none | none | a compiler plugin and a Gradle subplugin |
| MS4-51b | 6.5 days (5.5–7.5) | about 4.5 | 12–18 |

## 4. Correctness risks, and what guards each

| Risk | Example | Guard | Residual |
|---|---|---|---|
| A branch on the input | `if (p < 0.3f) 0f else p` | A jump between two probes is an error (step 5). Off-ladder validation probes (step 7). The debug check compares guest and host at the inputs the host actually sees | A branch to a value that is continuous with the other arm (`max(0f, p)`) is not a jump and binds correctly as a corner. A branch whose arms differ only inside an interval no probe hits (`if (p in 0.41f..0.42f) 1f else p`) passes probing; the debug check reports it if a real input enters the interval. A release build is not checked |
| A branch on guest state | `if (isRefreshing) 1f else p` | The read observer re-probes when the state changes (rule (2)); each probe sees one arm | None |
| Two host inputs | `drag.offset * anim.value`, two fields of a pager | Discovery names every hooked read; a second is an error | A second input read only on a branch no probe takes, as above |
| A read the guest cannot observe | a plain captured `var`, `Clock`, `Random` | The repeat probe (step 4); the debug check after probing | A `var` that changes only after probing, in a release build |
| Side effects | `progress = { counter++; p }`, `println` | Each probe runs in a read-only snapshot, so a snapshot write throws and becomes an error ("a per-frame lambda only reads"). Compose itself calls these lambdas once a frame, so a side effect there is already a bug | A non-snapshot side effect (a log line) runs about 200–300 times per probe. Documented |
| Captured guest state that changes | `drag` a `mutableStateOf` | Rule (2): re-probe, and the host takes the new form from the next frame | The frame the change arrives on: the host shows the old form for the round trip (MS4-51b's gate measures "from the next frame") |
| A value read outside the lambda and captured | `val a = anim.value` in composition, then `progress = { a }` | The form is a constant equal to a just-read animated value: the stub matches it against the read log by exact equality, as the parameter stubs do, and binds it as that reference | The read log's own false positive: a plain value equal to a just-read target is taken as animated |
| Kotlin/JS's unrounded doubles | any arithmetic | The probe results are closer to exact than Compose's `Float` results; the fit error budget assumes `Float` rounding at each step, so it holds a fortiori. Inputs are `fround`ed | The JVM spike measures the `Float` case; MS4-51b re-measures on js |
| NaN, infinities, a throw | `requireOffset()` before the anchors exist | The form records the input's NaN behaviour; a lambda that throws at a probe value is an error unless the throw is at NaN | Compose would crash on that frame; Keliver's host holds the last value and reports, so guest code never crashes the host (bar 4) |
| A discrete field read inside | `if (state.canScrollBackward) 1f else 0f` | Read as an ordinary field (observed): a constant of the form, re-probed on change | One round trip of lag at the change, where Compose has none. Invisible for a fade; for a pager's `currentPage` it would glitch a frame, which is why the two-field pager form is an error that names `getOffsetDistanceInPages` |

## 5. The wire

**The codec.** One hand-codec value class, `PerFrameForm`, in `keliver-compose-values` beside
`AnimatedRef`, encoded as JSON like every generated property. A sketch, not the final names:

```
{"in":{"anim":{"id":3,"target":0.8,"spec":…,"label":"fade"}},     // or {"remote":{"obj":"r4","m":1}}, or absent: a constant
 "out":[{"seg":[[-3.4e38,0,0],[0,-1,1],[1,0,0]],"r":false}],       // per component: segments [from, slope, intercept]
 "ctor":"IntOffset",                                               // absent for a scalar
 "fb":[0.8]}                                                       // the guest's own value at composition
```

- **Inputs:** an animated reference carries its target, spec and label as `AnimatedRef` does, so a new
  target re-sends the input without re-probing (the stub reads the target in composition, outside the
  probe); a remote object carries its guest id and the field's lock tag, and the host reads its own
  state.
- **A component:** a constant (`{"k":y}`), a pass-through (`{"pass":true}`, bitwise), or segments with
  exact constant tails and an optional `roundToInt` (`"r"`). The host evaluates each segment as
  `slope * x + intercept` in `Float`, in that order, with no fused multiply-add, on every platform.
- **The fallback** (`fb`): what a host that cannot evaluate the form draws (the guest's own value at
  composition, updated when guest state changes): the value at rest, as a host that predates
  `ExtraAnimated` draws an animated reference's target.

**Versioning under MS4-23.** The grammar's version is an append-only entry in the core group's lock (as
a parameter's `wire` level is), so a guest compiled against the grammar requires that core level, and
MS4-23's gate skips its bundle on a host below it (Q5's whole-group granularity). A later node kind
(easing, two inputs, per-channel colour) appends a new entry and a new level, never edits one. Inside a
level, a host that meets a node it does not know draws the fallback and reports once, through MS4-04's
`schema-mismatch` path. The K12 overloads themselves are new lock entries, appended by MS4-51b, so no
lock reset is needed; the prototype's `gatea` lock regenerates as usual (section 2.2 of the plan).

**What does not cross:** the per-frame values. The form crosses once per change of guest state, of an
animated target or of the input's identity: MS4-51b's gate counts 0 change batches while the input
moves, and one per change of the guest state.

## 6. On the host, and the cost per frame

**Evaluation.** The host renderer of a bound parameter decodes the form once per change into a plain
Kotlin function and passes Compose a lambda that reads the input and applies it:
`LinearProgressIndicator(progress = { form(input()) }, …)`, `Modifier.offset { form(input()) }`, and
inside the replayed `graphicsLayer` block, each setter's form. **Compose's deferred read is kept**: the
host lambda reads the input `State` in the draw, placement or layer phase, so a moving input
invalidates that phase only, as in native Compose.

**Resolving the input.**
- **An animated reference:** the renderer runs the real `animate*AsState(target, spec)` keyed by the
  reference's id, as Gate B's animated parameters do. A reference consumed both by a parameter and by a
  form runs two host animations, in lockstep when they start together: today's behaviour for a reference
  passed to two parameters, carried over, not introduced.
- **A remote-object field:** G2 binds a host state to its own widget only (`RemoteHost` inside the
  widget's renderer). A form in another widget (a header following a pager, a background following a
  swipe) needs a **registry by guest id**: a plain map, filled during composition by `RemoteHost`,
  emptied when it leaves, provided once at the root of the guest's content. The form's lambda looks the
  state up when it runs, in layout or draw, which comes after every `RemoteHost` of the frame has
  composed, so the first frame already finds it. A typed field reader is generated per class (the
  dispatcher's `read` returns `JsonElement`, an allocation per frame). An id not in the registry
  evaluates the fallback.

**Cost per frame, per bound lambda:** one snapshot read of the input, a segment lookup (at most 4
comparisons), one multiply and one add in `Float`, and an optional `roundToInt`; `IntOffset` is a value
class, so nothing is allocated. That is the arithmetic Compose's own lambda does; the spike measures
the JVM figure (section 11). No bridge traffic.

**Cost per change, in the guest:** the spike counts a full probe at **213 lambda calls** for one line
and **263–270** for two corners (section 11): the ladder's 71 points and the two repeats 73, validation
140 (two fractions of each of the 70 gaps, and 2 more per corner), bisection 23–27 per corner. This note's first
estimate, 100–200, assumed far fewer validation probes; one fraction per gap would bring the count to
about 140–200, at some cost to the branch guard (section 4), and MS4-51b chooses with the A12 timing.
[`GUEST_PROFILE.md`](GUEST_PROFILE.md) estimates the A12's QuickJS at the Mac's times 12–13, so at a few
microseconds a call on the A12 a probe is about a millisecond (an estimate; the A12 figure is
unmeasured). It runs at composition and when guest state the lambda read changes;
the fast path refits a known form in a handful of calls. MS4-51b's frame-by-frame test counts probes.

## 7. What the guest developer sees

**At compile time** (bar 5): a K12 parameter the binding does not serve (section 2.1's error rows) and
every K7 slot keep today's error stubs and messages (MS4-09). MS4-51b turns the bound parameters' stubs
into real overloads, and its compile-fail tests pin that the K7 stubs still fail.

**At the first composition**, for a lambda the binding cannot express. No route but the plugin can see
a lambda's body at compile time, so for a bound parameter the error comes when the stub first probes
it: when the screen first composes, which in a debug build is its first run and in the editor its
first canvas render (the canvas runs the guest on wasmJs and probes the same way). These are the one
place (b)'s compile errors become run-time ones, as the row anticipated. The forms:

| Cause | Message (the shape; MS4-51b writes the text and pins it in tests) |
|---|---|
| Not piecewise-linear | "Keliver: `LinearProgressIndicator(progress = { … })` reads `SwipeToDismissBoxState.progress`, but its result is not a form the host can evaluate each frame (it curves between progress = 0.25 and 0.5). The host evaluates the value itself (`{ state.progress }`), a straight line of it (`1f - p`, `lerp(a, b, p)`), clamped (`coerceIn`), with `abs`, up to 4 corners, and `roundToInt()`. For a curve, animate the value with an easing spec (`animateFloatAsState(…, tween(easing = …))`); or compute it in composition and pass a plain value, which updates once per change, not per frame." |
| A jump | "… jumps from 0.0 to 0.3 at progress ≈ 0.3: a branch (`if`). The host evaluates continuous forms; use `coerceAtLeast`/`coerceIn`, or branch on guest state, which the host follows." |
| Two inputs | "… reads two host values (the animated value 'fade' and `PagerState.currentPageOffsetFraction`). A per-frame lambda may follow one; for a pager page, use `state.getOffsetDistanceInPages(page)`." |
| An unobservable read | "… gave 0.4 and then 0.6 for the same input: it reads something the guest cannot observe (a plain `var`, a clock, a random number). Keep it in `mutableStateOf`, or pass the value itself." |
| A state write | "… writes guest state; a per-frame lambda only reads." |

**In a debug build**, those throw at the composition, with the stub's parameter and the lambda's reads
named (the run-time JS has no source line; an animated value's `label` helps, as MS4-21's audit asks).
**The debug-build check** also runs: a host that declares `keliver.animationAudit@1` (MS4-21's debug
feature, reused) samples a few `(input, value)` pairs per second per form, and at the input's extremes,
and sends them as the widget's event; the guest evaluates its lambda at each input in probe mode, and a
difference beyond the tolerance is reported to `AnimationMismatches` and fails the debug build. That
catches a branch between probe values that a real input crosses, and a plain `var` that changed after
probing. **In a release build**, the stub sends the fallback (the value at rest), reports once through
MS4-21's channel and MS4-04's where the host has it, and the screen does not fail.

**A static pre-check** (a build task reading guest sources with `portal-ingest`'s parser, failing on
lambdas it can prove unexpressible: a call to an unknown function, two distinct state reads) would move
the common errors to build time without a compiler plugin, as a build error, not an IDE one. Not
proposed for 0.5.0 (about 1.5 days); a follow-up if first-composition errors prove slow in practice.

## 8. Q3: written for the read log; what changes under tagging

Q3 is the owner's (MS4_PLAN section 6.1). This note assumes the recommendation, **the read log**
(GATE_B_RESULTS.md's design: `animate*AsState` returns the exact target through a `State` whose getter
appends `(ref, value)` to a short log, which each generated stub matches by exact equality and clears).
Under the read log, probing adds a **probe mode** to that getter (it returns the probe value, records the
reference as the input, and appends nothing), the captured-value case matches the log as the stubs do
(section 4), and the guest's own evaluation (the fallback, the debug check) sees exact targets.

**Under tagging, the mechanism is the same; five things change:**
1. **The interception.** Today's tagged `State` is a plain `rememberUpdatedState(tagged)` unless the host
   declares the audit feature. Probing needs a getter it controls, so MS4-21's `ReadCountingState`
   becomes unconditional, with a probe mode: every animated read pays one branch, release builds
   included.
2. **A captured value** is recognised by its tag (`AnimatedReferences.refOf(result)`): the tag travels
   in the value, so this holds even when the read was long before, which the read log cannot match.
3. **The fallback and the debug check** see tagged targets (a few ULPs off; `0f` reads as
   `Float.MIN_VALUE`): the fallback differs from Compose's value at rest by those ULPs, and a lambda that
   branches on `== target` takes the wrong arm there (never in probing, which substitutes exact
   values). The debug check must evaluate in probe mode, not with the guest's own reads.
4. **MS4-21's audit:** a probe's reads count as reads, so the binding must record a consumption once per
   bound lambda, or the audit reports a bound value as untracked.
5. **Size:** about +0.5 day on MS4-51b (1, 3 and 4). MS4-20's 3.5 days for the read log are not spent.

The ladder, the fit, the numerics, the wire, the host's evaluation and the developer's messages do not
change.

## 9. Recommendation, MS4-51b's size, and the risks

### 9.1 The recommendation

**Run-time probing**, as section 3.1 specifies, with review-314b's four rules and section 4's tolerance,
widened in four places, each inside MS4-51b's size below:
- **continuous piecewise-linear forms with up to 4 corners** (the row's affine, `lerp` and clamped-affine
  are the 0–2 corner cases; `abs` and pager transforms need 1–3). The corners are found by the same
  bisection as a clamp's bounds;
- **reads that are fields in disguise** (`requireOffset()`) and reads with guest-constant arguments
  (`getOffsetDistanceInPages(page)`, where G2 exposes them) as inputs;
- **discrete fields read as ordinary fields**, not bound (no enumeration of `Boolean` or enum inputs);
- **one input per `graphicsLayer` setter**, by perturbation.

And narrowed in one: **`Color` forms are pass-through or constant only** (section 3.1), not per channel.

Reads only stays the plan's fallback (the risk row in MS4_PLAN section 5), if MS4-51b's numerics fail
the tolerance. The compiler plugin stays Q7's contingency, with no evidence here that asks for it.

### 9.2 MS4-51b re-sized

| Piece | Days |
|---|---|
| The probe runtime in `keliver-compose-values`: probe mode on the two hooks, discovery, ladder, repeat, fit with corners, rounded forms by steps, validation, the read observer and the re-probe fast path | 2 |
| `PerFrameForm`: guest encoding, host decoding into a function, constructors, the grammar's lock entry | 0.75 |
| The emitter class (the plan's one emitter per mechanism): the K12 overloads take the lambda; stubs probe; renderers evaluate; the prototype and product groups regenerated | 1 |
| Host inputs: animated references keyed by id; the remote-object registry and typed field readers | 1 |
| `graphicsLayer {}` setters as forms (G3's recorded scope and replayer) | 0.75 |
| The debug-build check over `keliver.animationAudit@1`, the release report, the messages | 0.5 |
| Same-source frame-by-frame tests (JVM and the iOS simulator) and the error-message tests | 0.5 |
| **Total** | **6.5** (provisional 5.5–7.5; the row had 5.5, 4–7) |

So MS4-51 is 8.5 days (2 + 6.5), inside its 6–9. **Section 2.3 of the plan, re-run for this change:**
MS4-51b ends on day 42.75 instead of 41.75; every later L1 PR moves one day; **L1 ends on day 80.25**
(was 79.25), L2 on 78.5 and Track A on 79, so the candidate opens about **day 80.25** and is written up
by about day 82.75: one working day later. Day 0's credit (L1 started about three days ahead, section
2.3) is not taken here, as the plan keeps it for its next full re-run. **Under tagging** (Q3), MS4-51b
is about 7, and MS4-20 sheds its 3.5. **Reads only:** MS4-51b about 4.5. **The plugin:** about 12–18 in
place of 6.5.

### 9.3 Risks

| Risk | Evidence | Mitigation | Fallback |
|---|---|---|---|
| The fit exceeds 4 ULPs on a real form | The spike (section 11): pass-through, affine, `lerp` and clamped affine on the JVM, largest error 2 ULPs (`lerp`), clamp bounds bitwise, 0 differing pixels; corners beyond 2, rounded forms and Kotlin/JS are MS4-51b's to measure | Slopes from the outermost probes of each segment, intercepts from the probe at 0 (rule (4)); corners kept exact | A form that exceeds it is refused, never the tolerance widened: reads only for that form, with (b)'s errors (the row's rule) |
| A branch hides between probes | Section 4 | Off-ladder validation; the debug check | Debug builds catch what a test run crosses; release builds are not checked |
| Probing costs too much where guest state changes each frame, or at first composition | Section 6: 213–270 calls a probe in the spike, about a millisecond on the A12 by estimate | The fast path; MS4-21's opt-in already marks guest-clocked state as costly | A per-site budget: after N re-probes a second, the stub falls back to sending values (the guest clock) and reports once |
| Developers meet errors late (first composition) | Bar 5 asks for compile time | Debug builds and the editor's canvas fail at once; the messages name the alternative | The static pre-check (section 7), about 1.5 days |
| The remote-object registry breaks G2's "one proxy, one widget" rule | G2 binds a state to the widget it is passed to | The registry only reads; commands still go through the owning widget | — |
| The two-field pager form, common in app code, is an error | Section 2.3 | Its message names `getOffsetDistanceInPages` | Two-input forms as a later grammar level (additive under MS4-23) |

## 10. Decisions needed

1. **Owner: the mechanism.** Run-time probing (recommended), reads only, or the compiler plugin
   (Q7's path, about 12–18 days and a published compiler plugin)? Evidence: sections 2.2, 2.3 and 3.4.
   The plan already defaults to probing; a "yes" confirms it with this note's widenings.
2. **Owner: Q3** (already open, needed by about 23 December for MS4-20). This note does not change the
   recommendation (the read log); under tagging MS4-51b is about +0.5 day (section 8).
3. **Owner: the calendar.** MS4-51b at 6.5 days moves the candidate one working day (section 9.2;
   Q18's acknowledgement).
4. **Maintainer: the widenings and the narrowing** of section 9.1: corners up to 4, reads with
   arguments, discrete fields as ordinary reads, one input per `graphicsLayer` setter, and `Color` as
   pass-through or constant only (the row named `Color` among the constructors).
5. **Maintainer or owner: recorded draw arguments.** `drawBehind { drawRect(…, alpha = anim.value) }`
   (G3's follow-up M4) is the same problem in another container: join MS4-51b (about +1.5 days: probe the
   recorded block as a whole, one form per numeric argument, the command list's shape fixed across
   probes), become its own PR after MS4-51b, or stay the target at rest with MS4-21's audit report in
   0.5.0?
6. **Maintainer: the classifier refinement** of section 2.1: an `inline` function's lambda runs in the
   caller, so `takeOrElse` (×3) is a plain guest function, not K12 (MS4-07 or MS4-13).

## 11. The spike

`PerFrameProbeSpikeTest`, in `keliver-compose-core-composeui`'s `jvmTest`
(`src/jvmTest/kotlin/dev/keliver/compose/core/composeui/perframe/`). It runs on the JVM only and changes
no product code. It probes the lambdas a guest writes for `LinearProgressIndicator(progress = { … })`
over a real remote-object field: the generated guest proxy of `SwipeToDismissBoxState`, whose
`progress` reads `RemoteObject.read(1)`, set through the proxy's own report path (`onHostReport`). Its
probe runner follows section 3.1's steps 3–7: the ladder, the repeat at the middle of the usual range,
pass-through and constant forms, corners by bisection with the continuity check, the fit by rule (4)
and validation at two irrational fractions of every gap. It then measures the host's evaluation
against the lambda at 2,001 inputs across the usual range, 2,000 log-uniform inputs out to ±2^24, and
the 33 floats around each corner. On the JVM the lambda's `Float` arithmetic is what native Compose
computes on the host, so the lambda's value is Compose's value.

**11 tests, 0 failures** (`:keliver-compose-core-composeui:jvmTest --tests '*PerFrameProbeSpikeTest'`,
this branch on `49c16f2ec`):

| Lambda (`state` is the guest proxy) | Form recognised | Calls to recognise | Largest error, ULPs of the largest term | Not bitwise |
|---|---|---|---|---|
| `{ state.progress }` | pass-through | 213 | 0 | 0 of 4,001 |
| `{ (1f - state.progress).coerceIn(0f, 1f) }` | 1 below 2.98e-8; −x + 1; 0 from 1.0000001 | 270 | 0 | 0 of 4,067 |
| `{ state.progress + 0.25f }`, an intercept the ±2^24 probes lose | x + 0.25 | 213 | 0 | 0 of 4,001 |
| `lerp(0.2f, 0.9f, state.progress)` in Compose's order of operations | 0.7x + 0.2 | 213 | **2** | 1,281 of 4,001 |
| `{ (state.progress * 1000f).coerceIn(-3000f, 3000f) }`, a clamp the usual range never reaches | −3000; 1000x from −2.9999998; 3000 from 3.0 | 263 | 0 | 0 of 4,067 |
| `{ state.progress * scale.value }`, `scale` guest state set to 2, then 3 | 2x, then 3x after the change | 213 each | 0 | 0 of 4,001 |

- **The tolerance holds with room.** The largest error anywhere is `lerp`'s 2 ULPs, half of rule
  (4)'s 4: its two products round separately, so no single affine form can match it bitwise, and the
  tolerance is what makes `lerp` bindable. Every other case is bitwise at every measured input.
- **Clamp bounds are exact.** Wherever Compose returned a bound, the host returned the same float. The
  located corners are where Compose's own `Float` arithmetic leaves the bound (1 − x rounds to 1 below
  2.98e-8), not the mathematical corner at 0, which is why they are bitwise. The ±3000 clamp, outside
  the usual range, was found by the ladder and placed by bisection.
- **Rule (2):** the probe's snapshot read observer saw `scale`, and a probe after the change gave the
  new slope.
- **Refusals, each with its message:** `p * p` ("not piecewise-linear"), `if (p < 0.3f) 0f else p`
  ("jumps … a branch (`if`)"), and a plain `var` that changes between the two repeats ("it reads
  something the guest cannot observe"). A `var` that changes after probing is caught by the debug
  check: the guest's value at the host's input differs from the host's value.
- **Pixels.** The recognised clamped form, evaluated inside a real Material 3 `LinearProgressIndicator`'s
  `progress` lambda next to the native lambda, under `runComposeUiTest` (Skia on the JVM), at 12 inputs
  from −0.5 to 1.5: **0 differing pixels** in every frame.
- **Host cost.** 4.75 ns per evaluation of the clamped form on the JVM, over 20 million evaluations after
  warm-up, on the build Mac. This is a loop without JMH, so read it only as an order of magnitude.
- **Probe cost.** 213 calls for one line and 263–270 for two corners, above this note's first estimate
  (section 6 now carries the measured count).

**What the spike does not cover**, all MS4-51b's:

- the read hooks that discover and name the input (the test drives the one field itself), and so the
  refusal of a second input;
- the read-only snapshot that turns a write into an error (the spike uses only an observer);
- rounded forms fitted from their steps;
- three or four corners, and `abs`;
- `graphicsLayer` setters;
- Kotlin/JS's unrounded doubles;
- the wire;
- a probe's time in QuickJS on the A12.

MS4-51b's size (section 9.2) stands: this runner is a test's, without any of those.
