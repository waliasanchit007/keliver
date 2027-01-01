# Per-frame lambdas: the design note (MS4-51a)

**Status: revised 2026-12-04 after its review** (it asked for the spike to run and for a hole where a
lambda is silently misread to be closed; the maintainer's addendum accepted the widenings, made Q3 the read
log and moved recorded draw arguments to MS4-51c). MS4-51a of [`MS4_PLAN.md`](MS4_PLAN.md) (section 2.1, the rows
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

1. **Recommended: run-time probing** (the plan's default), with review-314b's four rules, and the
   widenings the maintainer accepted on 2026-12-04, each now measured by the spike (section 11): the forms
   are **continuous piecewise-linear functions of one input with at most 4 corners** (affine, `lerp`,
   `coerceIn`/`AtLeast`/`AtMost` and `abs` are its cases; a fifth corner is refused), and a form may be
   **rounded** (`roundToInt()`, one monotone line) and **built into a hand-codec constructor**
   (`IntOffset`, `Offset`, `IntSize`, `Size`, `Dp`). One host input per lambda (per setter, for
   `graphicsLayer {}`). **The spike's largest error is 2 ULPs** (`lerp`), against the 4 allowed.
   **Two things it found are in the design now:** every probe records its hooked reads and only the chosen
   input answers (otherwise a second input read on one branch is silently misread as a pass-through), and
   a corner between two sloped lines is placed where the lines meet (the first draft put a pager's corner
   4.5 ULPs off).
2. **On Google's samples the three routes barely differ.** Of the 695, 11 samples write a per-frame
   lambda or a layer-phase read (section 2.2). Reads only serves 8 of them, probing the same 8, and a
   compiler plugin 9; the other two need no binding (a Boolean field, a guest clock). Google writes the
   simplest lambda that shows each API. **The difference is in app code** (section 2.3): `1f - x`,
   `lerp`, `coerceIn`, scroll and drag offsets scaled or clamped, pager page transforms. Reads only
   serves two of those ten; probing serves five as the plan is funded today, and eight once two inputs
   that have no host object yet are added: `getOffsetDistanceInPages` (MS4-38, +0.5 day) and
   `ScrollState.value` (the owner's to fund, 1.5 days; section 3.1).
3. **Of the 22 K12 parameters** the slot classifier reports, the binding serves 4 (`progress` ×2,
   `offset {}`, `absoluteOffset {}`), plus `graphicsLayer {}`'s setters (K10, an error stub in G3 for
   layer-phase reads). The rest are served elsewhere or stay errors (section 2.1).
4. **The wire** is one hand-codec value (`PerFrameForm`, JSON, section 5): the input (an animated
   reference with its target and spec, or a remote object's id and field tag), one form per output
   component, and a fallback value. Its grammar is versioned by a lock entry of the core group, so
   MS4-23's group-level gate covers it.
5. **Host cost per frame:** one snapshot read, at most 4 comparisons, one multiply-add, an optional
   round: the same work as Compose's own lambda. **Nothing crosses the bridge while the input moves.**
   The guest pays for probing once per change: **213–306 lambda calls** in the spike (section 11). Its
   time on the A12 is **not known**: nothing here ran in QuickJS, and at the guest profile's 12–13× the
   Mac a call costing a microsecond or two there is tens of microseconds on the A12, a probe a few to a
   dozen milliseconds, against NF5's open slack of about 2.6 ms (G 22.4 of 25). So **probes stay off the
   open path** and MS4-51b's first step measures them (sections 6 and 9.2).
6. **What the developer sees:** a K12 parameter the binding never serves, and every K7 slot, fails to
   compile with a message (today's stubs). A lambda the binding cannot express fails **at its first
   composition**, in a debug build and in the editor's canvas, with a message that names what it read,
   what the host evaluates and the alternative; a release build reports it and shows the value at rest
   (section 7). Only a compiler plugin moves those to compile time, and its errors would not show in the
   IDE (bar 5). **This moves (b)'s compile errors to run time for these lambdas, and in a release build to
   a silent value at rest; that is the owner's to accept (decision 1).**
7. **Q3 is decided: the read log** (owner, 2026-12-04; MS4-20a builds it). This note is written for it;
   section 8 keeps the tagging comparison as the record. The one rule it adds here: the fallback's
   evaluation appends nothing to the log.
8. **MS4-51b re-sized: 8.5 days** (provisional 7–10; the plan has 5.5), so MS4-51 is 10.5 (range 9–12),
   above its 6–9; with MS4-38's +0.5, **L1 ends on day 82.75 (was 79.25) and the candidate is written up
   about day 85.25: 3.5 working days later** (section 9.2 restates every figure). Reads only: about 4.5
   (asserted, not re-derived). The plugin: 12–18 (the row's figure). Recorded draw arguments are **not**
   part of it: their own PR after it, **MS4-51c** (1.5 days, L1, outside the calendar above); until then
   such a value stays at its target in 0.5.0.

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
| `Color.takeOrElse`, `Dp.takeOrElse`, `TextUnit.takeOrElse` (`() -> T`) | 3 | Not per-frame: each is an `inline` function whose block runs at once, in the caller. A classifier refinement (an `inline` function's lambda runs in the guest) makes them plain guest functions; **accepted by the maintainer, 2026-12-04**: MS4-07 or MS4-13 carries it, not this binding |
| `PlatformInsets.getLeft/Top/Right/Bottom` (`() -> Int`) | 4 | A platform type: stays an error stub |
| `MutableContentTransform.initial/targetOffsetVelocityProvider`, `MutableTransform.offsetVelocityProvider` (`() -> Offset`) | 3 | Compose 1.12's experimental transitions: stay error stubs (MS4-07's experimental class) |

Two more containers bind in MS4-51b though they are not K12 by type:
- **`graphicsLayer { … }`'s setters** (K10; MS4-22 records the block in the guest, and a read of a
  layer-phase value is an error stub there). Each setter's value is a form; the row of MS4-51b names it.
- **`ColorProducer`** (`BasicText(color = { … })`): a `fun interface`, so the survey, which counts
  function types, does not see it (eff-codegen C7 names it). Pass-through and constants only (section
  3.1, colours).

Recorded **draw** commands' arguments (`drawBehind { drawRect(color, alpha = anim.value) }`, G3's
follow-up "M4 animated draw arguments") are the same problem in another container. **They are not in
MS4-51b's scope and get their own PR, MS4-51c, after MS4-51b** (the maintainer, 2026-12-04; about 1.5 days
by this note's first estimate, **1.5 days (1–2), on L1 after MS4-51b, and outside 0.5.0's calendar** unless
the owner pulls it in, section 9.2: probe the recorded block as a whole, one form per numeric argument,
the command list's shape fixed across probes). Until it lands, such a value stays at its target in 0.5.0, as
today, with MS4-21's audit report. **Built for 0.5.1: [MOVING_DRAWINGS.md](MOVING_DRAWINGS.md).**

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
its grammar carries easing calls); rows 10 and 11 need no binding. **The eight rest partly on inputs
that must be funded:** row 6 needs `AnchoredDraggableState`'s offset (MS4-46, MS4-47), and the sample
numbers cannot separate the routes at all (rows 1–8 are pass-throughs or constants, the rows marked
"likely" rest on memory, and the app-pattern table below is ten author-chosen rows, not a corpus): they
show that probing costs nothing on Google's samples, not that it wins. Five more animation-core and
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
| A parallax header: `graphicsLayer { translationY = scroll.value * 0.5f }` | affine (needs `ScrollState.value` as a per-frame field; MS4-15 left it unfunded) | no | **yes, once `ScrollState.value` is funded** | yes |
| A collapsing header: `offset { IntOffset(0, -min(scroll.value, maxPx)) }` | clamped affine, integer | no | **yes, once `ScrollState.value` is funded** | yes |
| A pager page transform: `graphicsLayer { alpha = lerp(0.5f, 1f, 1f - abs(state.getOffsetDistanceInPages(page)).coerceIn(0f, 1f)) }` | three corners (measured: 0.5 ULPs, section 11) | no | **yes, with this note's widening and once `getOffsetDistanceInPages` is exposed** (a read with an argument; MS4-38's pager configuration does not list it) | yes |
| The same written with two fields: `(state.currentPage - page) + state.currentPageOffsetFraction` | one per-frame input, `currentPageOffsetFraction`, and a discrete read, `currentPage` (a constant of the form, one round trip late: when the fraction wraps at a page boundary the guest still holds the old page for a frame, a one-frame glitch) | no | **an error by G2's metadata, not by type**: `currentPage` is flagged as paired with `currentPageOffsetFraction`, and a per-frame lambda reading both gets the message that names `getOffsetDistanceInPages`. This is the Compose docs' own pager example: an owner decision (10.1) | yes |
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
   per-frame flag, a domain and a usual range** (`progress` is per-frame, domain and usual range 0..1;
   `firstVisibleItemScrollOffset` per-frame, domain 0..2^24 px, usual range 0..1000; `currentPage` is not
   per-frame: an ordinary observed read). A field without the flag is read as an ordinary field, never
   hooked; **an `Int` field is an input only when flagged**. For an animated reference the flag is
   always set and **the usual range is the one the first draft lacked** (review re-review L-13): the span of
   its current target and its initial value, widened to at least 0..1 (a `Dp` animation: 0..1000 dp, MS4-51b
   confirms both on the gate screens); its domain is the whole `Float` range, so a lambda over
   `animateFloatAsState` that validates its input is refused (the ladder would reach ±2^24) until MS4-51b
   adds a developer-declared domain, which this note does not specify. The flag, domain and usual range are lock-tracked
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
   - **Two corners between adjacent probes** put a third line between two probes. The bisection assumes
     one corner, so the validation probes (step 7) find the mismatch. 0.5.0 refused such a form. Beyond the
     usual range that refused ordinary code: a carousel's eighth card, `abs((offset / 312f + 7).coerceIn(-1.6f, 1.6f))`,
     bends at -2184 and at -2683, and the ladder has no point between -2048 and -4096. **Since 0.5.1 a miss is
     looked at closer** (`lookCloser`), for a lambda of one input: the values known so far become probes, each miss's neighbourhood
     gets two new checks per gap, and the segmentation runs again, at most four times, until a form holds
     at every value. Then it is the form; otherwise the refusal stands, with its first message. A form that
     holds at the first look never comes here, so its coefficients are what they were. A slice of a lambda
     of two or three inputs is still refused: their grid does not look between those probes.
   - **At most 4 corners**; the fifth is the same error (the spike's five-`abs` sum). The form must be
     continuous: a jump between two probes (a branch, `if (x < 0.3f) 0f else x`) is an error. Constant
     end segments are a clamp's bounds and are kept as **exact values**, so `== 0f` and `== 1f` hold where
     Compose's do.
   - **The snap** (MS4-51b; the maintainer's ruling, 2026-12-09). A sloped segment's slope and intercept,
     computed in `Double` from its outermost probes and its anchor, are replaced by the `Float` pair within
     **±2 ULPs** of each that reproduces the most of the segment's probes **bit for bit in the host's
     arithmetic** (a `Float` multiply, then a `Float` add); ties go to the pair that matches more of step 7's
     check points inside the segment, then to the smaller largest error, then to the fit itself. Next to a
     corner the bisection leaves a segment's outermost probes one float inside it, so `1f - p`'s fitted
     slope is -0.99999997, which rounds to a neighbour of -1, and the host's value was a ULP off at some
     inputs. With the snap an affine form the host computes in one multiply and one add comes out with
     exactly its coefficients, bit for bit at every input (`PerFrameProbeTest`: `1f - p`, `p * 120f + 8f`,
     `p * 0.3f + 0.1f`, `p * -2.5f + 1000f` over 4 000+ inputs to ±2^24); `lerp` (two products) stays
     within the tolerance only. It costs no lambda calls (the check points are evaluated once, for the
     tie-break and step 7), changes no tolerance, and step 7 still validates the snapped form.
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
(`getOffsetDistanceInPages(page)`, for pagers). **The wire carries the arguments**: the remote input of
section 5 has an `"args"` slot (a JSON array of the read's guest-constant arguments, in the lock's
parameter order), so `getOffsetDistanceInPages(page)` can cross; a changed argument is a changed form
(the stub re-probes). **Two of these inputs have no host object in 0.5.0's plan, and the note's two
patterns that need them are errors until they do:**
- **`ScrollState.value`** (the parallax and collapsing headers). MS4-15 is delivered and its row left
  `ScrollState`'s host-to-guest fields unfunded "unless the owner funds it" (review-350's option (d)): so
  this is **the owner's decision (section 10.3)**, sized there.
- **`getOffsetDistanceInPages`** (the pager page transform). **Placement chosen: the pager pattern binds
  in MS4-38, after MS4-51b**, not inside MS4-51b: MS4-38 runs on L1 after MS4-51b and owns the pager
  configuration, so a dependency of MS4-51b on it would invert L1's order. MS4-51b ships the grammar and
  the argument slot and tests them (and the 3-corner form) against a fake remote object; **MS4-38 grows by
  0.5 day** to expose the method and add the pager transform's frame test.

**The two widenings that rest on these inputs, reads with arguments and discrete fields read as ordinary
reads, are not measured by the spike** (it has no test for either; the discrete-field case is a constant
of the form and the argument case is a hooked read with a parameter). They are **measured in MS4-51b's
day-0 step, under the same stop rule as the others** (section 9.2): a test for each, with the ULPs for the
argument case, before the rest of the PR is written.

**Outputs:** `Float`, `Int`, `Dp`; `IntOffset`, `Offset`, `IntSize`, `Size`, each component its own form
of the **one** input; `Color` only as a pass-through or a constant. A per-channel colour form is not
offered: Compose's colour `lerp` works in Oklab, which is not piecewise-linear in the channels, an
8-bit colour quantises each channel, and a theme colour is a reference whose channels the guest does not
have. A colour that follows an animation is `animateColorAsState`'s job.

**`graphicsLayer {}`.** Each setter is one form, with one input per setter. Which input a setter
depends on is found by perturbation (move one input, see which setters change), not by read order, so
`val p = fraction(); scaleX = p; scaleY = p` works. **The other input is held at several values, not
one** (review L3): a setter that depends on `b` only through a branch on `a`, `rotationZ = if (b > .5f)
a else b`, does not change with `a` while `b` rests below 0.5, so perturbing at rest reads it as a function
of `b` alone, and the spike shows the fitted form silently ignoring `a` (a clamp of `b` at 0.5). Each
input is therefore moved while every other input is held at its rest value and at the domain's low end,
middle and high end, each clipped to that input's domain (the spike held 0.5, 0.75, −0.75 and 1024 on
two unbounded inputs; a 0..1 field would take 0, 0.5 and 1), and a setter that changes under two inputs
is an error; the spike finds both inputs of that setter this way and one of each of the single-input
setters. **A finite held set has a residual**: a branch whose threshold lies strictly between the held
values (`b in .8f..9f`) is not seen, and the setter then probes as a function of one input (the debug check
is the guard, section 7). Each single-input setter is
then probed over its own input with the others held at rest (the block's other reads return their rest
values, not an abort, since a block reads every setter's inputs). A block with `n` inputs costs
`n × 4 × 10` block evaluations (80 for two inputs), each giving every setter's value, then one probe per
single-input setter.
**`size`** (the layer's own size, `translationX = size.width * (1f - p)`) is the guest's, one round trip
late (`GeneratedRecording.kt`): the form re-probes when it changes, so after a resize the host draws the
old layer for one round trip. Documented, as for a captured guest state in section 4.

**The fallback and the report for a captured per-frame field** (review M4). `fb` is the guest's own value
at composition. It is computed **in probe mode, or with `RemoteObject.peek`** (which observes nothing),
never by calling the lambda normally: a normal call reads the field, which marks it observed for the
object's lifetime (G2's rule, `RemoteObject.kt:95-96`) and reports it to the guest every frame, the traffic
the binding removes; and under the read log (section 8) it would append `(ref, value)` entries that no
generated stub consumes. A host field read **outside** the lambda and captured (`val p = state.progress`
in composition, then `progress = { p }`, or a `derivedStateOf` over it) has the same effect: the read marks
the field observed, every host report recomposes the guest, and the constant is re-sent at the guest's
rate. Nothing can make that right, so the binding **reports it, and never fails the run** (re-review M3:
a throw has no safe detector). The detection does not look at values or at what was re-sent, which would
misfire on a guest-clock constant re-sent in a host-report frame and on 0f/1f at rest. It is a fact about
the **read**: `RemoteObject.read` of a per-frame-flagged field **outside probe mode** is the only way a
per-frame field becomes observed, so the first such read of each flagged field is reported once per
field, naming it ("`progress`, a per-frame field, is read outside a per-frame lambda; it is observed, and
every host report recomposes the screen. Inside `progress = { … }` it costs nothing"), through MS4-21's
channel in debug and release builds. An event handler that reads it on purpose gets the same one-line
report; the message says so, and it is the developer's to dismiss. This is the case the read log's
exact-equality match cannot see (it covers captured animated values only).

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
| App patterns of section 2.3 served (10 rows, author-chosen, not a corpus) | 5 as funded today; 8 once `ScrollState.value` and `getOffsetDistanceInPages` are funded | 2 | 10 |
| Equality with Compose | bitwise for pass-throughs, constants and clamp bounds; else within 4 ULPs of the largest term, ±1 near a rounding half (section 4) | bitwise | bitwise where both sides compute in `Float`; within ULPs of Kotlin/JS's doubles |
| Where an unexpressible lambda fails | first composition (debug, canvas); reported in release | first composition | build time; not in the IDE |
| A branch between probe values | guarded (off-ladder probes, the debug check), not proven | cannot pass (bitwise at every probe; a branch to another value shows) | n/a: branches are compiled |
| Wire | `PerFrameForm`, one hand codec | the same codec, fewer node kinds | an expression tree: bigger grammar, same versioning |
| Host cost per frame | one read, at most 4 comparisons, one multiply-add, a round | one read, a round | the tree's ops |
| Guest cost per change | 213–306 lambda calls in the spike, every re-probe in full (no weaker path); time in QuickJS not measured | 3–5 lambda calls | none |
| New artifacts | none | none | a compiler plugin and a Gradle subplugin |
| MS4-51b | 8.5 days (7–10) | about 4.5 (asserted) | 12–18 |

## 4. Correctness risks, and what guards each

| Risk | Example | Guard | Residual |
|---|---|---|---|
| A branch on the input | `if (p < 0.3f) 0f else p` | A jump between two probes is an error (step 5). Off-ladder validation probes (step 7). The debug check compares guest and host at the inputs the host actually sees | A branch to a value that is continuous with the other arm (`max(0f, p)`) is not a jump and binds correctly as a corner. A branch whose arms differ only inside an interval no probe hits (`if (p in 0.41f..0.42f) 1f else p`) passes probing; the debug check reports it if a real input enters the interval. A release build is not checked |
| A branch on guest state | `if (isRefreshing) 1f else p` | The read observer re-probes when the state changes (rule (2)); each probe sees one arm | None |
| Two host inputs | `drag.offset * anim.value`; `{ if (a.value < .5f) a.value else b.progress }` | **Hooked reads are recorded at every probe** (step 1): discovery names the set, only the chosen input answers in probe mode, any other hooked read aborts the probe, and a probe that does not read the chosen input is the same error. The debug check substitutes only the bound input. **Measured** (section 11): the first draft, where every hooked read answered, read that lambda as a pass-through of `a`; the revision refuses it | A second input read only where the guard's own condition is a *guest* read that no probe flips (a branch on guest state that is false at every probe: the re-probe on the state's change finds it) |
| A read the guest cannot observe | a plain captured `var`, `Clock`, `Random` | The repeat probe (step 4); the debug check after probing | A `var` that changes only after probing, in a release build |
| Side effects | `progress = { counter++; p }`, `println` | Each probe run takes **one** read-only snapshot with one read observer (not one per call), so a snapshot write throws and becomes an error ("a per-frame lambda only reads"). Compose itself calls these lambdas once a frame, so a side effect there is already a bug | A non-snapshot side effect (a log line) runs 213–306 times per probe. Documented |
| Captured guest state that changes | `drag` a `mutableStateOf` | Rule (2): re-probe, and the host takes the new form from the next frame | The frame the change arrives on: the host shows the old form for the round trip (MS4-51b's gate measures "from the next frame") |
| A value read outside the lambda and captured | `val a = anim.value` in composition, then `progress = { a }` | The form is a constant equal to a just-read animated value: the stub matches it against the read log by exact equality, as the parameter stubs do, and binds it as that reference | The read log's own false positive: a plain value equal to a just-read target is taken as animated |
| A host **field** read outside the lambda and captured | `val p = state.progress`, then `progress = { p }` (or a `derivedStateOf` over it) | The read marks the field observed, so every host report recomposes the guest and re-sends a constant at the guest's rate. **A report, never a failure** (section 3.1): the first read of a per-frame-flagged field outside probe mode is reported once per field, naming it, in debug and release (no value comparison, so a guest-clock constant or 0f/1f at rest cannot misfire it). The fallback `fb` is computed in probe mode or with `peek`, so it cannot cause this itself | None once reported; the read log's match covers captured animated values only |
| Kotlin/JS's unrounded doubles | any arithmetic | The probe results are closer to exact than Compose's `Float` results; the fit error budget assumes `Float` rounding at each step, so it holds a fortiori. Inputs are `fround`ed | **Not run in the spike** (the runner is a JVM test): MS4-51b's first step measures it on Kotlin/JS, with the stop rule of section 9.2 |
| NaN, infinities, a throw | `requireOffset()` before the anchors exist | The form records the input's NaN behaviour; a lambda that throws at a probe value **inside the field's domain** is an error, at NaN it is recorded. The ladder stops at the domain (a validating lambda is fine; measured, section 11) | Compose would crash on that frame; Keliver's host holds the last value and reports, so guest code never crashes the host (bar 4) |
| A discrete field read inside | `if (state.canScrollBackward) 1f else 0f` | Read as an ordinary field (observed): a constant of the form, re-probed on change. Which fields are per-frame inputs is G2's per-field metadata, not the type (`firstVisibleItemIndex > 0` is such a constant, not a "jump") | One round trip of lag at the change, where Compose has none. Invisible for a fade; for a pager's `currentPage` it would glitch a frame, which is why the two-field pager form is an error (metadata: `currentPage` paired with `currentPageOffsetFraction`) that names `getOffsetDistanceInPages` |
| A branch between corner-sized gaps | `coerceIn(.41f, .42f)` | Both corners inside one ladder gap: the validation probes find the third line, and the closer look places both corners (step 5; 0.5.0 refused it) | With two or three inputs a real narrow clamp is an error, with the alternative in its message |
| A re-probe after a guest-state change that changes the corner count | `if (pinned) p.coerceAtMost(limit) else p` | Every re-probe runs the full ladder and validation (step 8); a refit of the old corners passes it (measured) | None |

## 5. The wire

**The codec.** One hand-codec value class, `PerFrameForm`, in `keliver-compose-values` beside
`AnimatedRef`, encoded as JSON like every generated property. A sketch, not the final names:

```
{"in":{"anim":{"id":3,"target":0.8,"spec":…,"label":"fade"}},     // or {"remote":{"obj":"r4","m":1,"args":[2]}} ("args": a read's guest-constant arguments, absent for a field), or absent: a constant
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
  **How that is enforced** (review L6): a Kotlin `a * x + b` on JVM and Kotlin/Native is two IEEE
  operations unless the compiler fuses them, which Kotlin does not do, but LLVM on Kotlin/Native could;
  so a **bitwise test on the iOS simulator** evaluates a fixed table of `(slope, x, intercept)` triples
  whose fused and unfused results differ in the last bit and compares them with the JVM's results, as
  MS4-51b's gate (it belongs with the frame-by-frame tests of section 9.2).
- **The fallback** (`fb`): what a host that cannot evaluate the form draws (the guest's own value at
  composition, updated when guest state changes): the value at rest, as a host that predates
  `ExtraAnimated` draws an animated reference's target.

**Versioning under MS4-23.** The grammar's version is an append-only entry in the core group's lock (as
a parameter's `wire` level is), so a guest compiled against the grammar requires that core level, and
MS4-23's gate skips its bundle on a host below it (Q5's whole-group granularity). A later node kind
(easing, two inputs, per-channel colour) appends a new entry and a new level, never edits one.
**The JSON is closed** (review L6): with the core-group level gate, the "unknown node inside a level" path
should never run, but the gate covers the *level*, not the grammar's every key, so the decoder treats an
unknown key, an unknown node kind, a missing `seg`, a non-finite slope or a segment list that is not
increasing in `from` as an error, never as ignorable: the host draws the fallback and reports once
through MS4-04's `schema-mismatch` path. A test pins each. The K12 overloads themselves are new lock entries, appended by MS4-51b, so no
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

**Cost per change, in the guest.** The spike counts a probe by lambda calls (section 11): **213** for
one line, **240** for `abs`, **263–270** for a clamp, **287** for a pager's three corners, **306** for four
corners. Of the 213: the ladder's 71 points and the two repeats 73, validation 140 (two fractions of each
of the 70 gaps); each corner adds about 23–31 bisection calls and 2 validation probes. Step 7's
sixteen usual-range probes add 16. This note's first estimate, 100–200, assumed far fewer validation
probes; one fraction per gap would bring the count to about 140–200, at some cost to the branch guard
(section 4), and MS4-51b chooses with the A12 timing.

**The time is not measured, and the first draft's "about a millisecond" had no source** (review M6):
[`GUEST_PROFILE.md`](GUEST_PROFILE.md) gives the Mac-QuickJS-to-A12 ratio, 12–13×, not a per-call
time. A call here is the lambda, one hooked read and the bookkeeping; if that is 1–2 µs on the Mac's
QuickJS, it is 12–26 µs on the A12, and a probe of 213–306 calls is **3–8 ms**, plus one read-only
snapshot and observer per probe run (the design takes one per run, not one per call). That is more than the
whole of NF5's open slack (G 22.4 ms of 25, R0) for one lambda, and a screen has several: every pager page
times every layer setter is probed in the first composition. So the design **keeps probing off the open
path**: in a release build the stub sends `fb` (the value at rest, which Compose also draws at the first
frame) and probes in an effect after the first frame; a debug build and the editor's canvas probe at once,
for the first-composition error. The cost per change then lands on a frame the user is already looking
at, which the A12 run of MS4-51b's gate bounds (section 9.2). It runs at composition and every time guest
state the lambda read changes; a lambda that changes every guest frame (row 11) pays the full probe each
frame, so the per-site budget of section 9.3 applies.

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
| Two inputs, at discovery or at any probe | "… reads two host values (the animated value 'fade' and `PagerState.currentPageOffsetFraction`), the second only when the first is above 0.5. A per-frame lambda may follow one; for a pager page, use `state.getOffsetDistanceInPages(page)`." |
| A captured per-frame field | "… `progress` was read in composition and its value sent as a constant, so the screen recomposes at every host report. Read it inside the lambda." |
| An unobservable read | "… gave 0.4 and then 0.6 for the same input: it reads something the guest cannot observe (a plain `var`, a clock, a random number). Keep it in `mutableStateOf`, or pass the value itself." |
| A state write | "… writes guest state; a per-frame lambda only reads." |

**In a debug build**, those throw at the composition, with the stub's parameter and the lambda's reads
named (the run-time JS has no source line; an animated value's `label` helps, as MS4-21's audit asks).
**The debug-build check** also runs: a host that declares `keliver.animationAudit@1` (MS4-21's debug
feature, reused) samples a few `(input, value)` pairs per second per form, and at the input's extremes,
and sends them as the widget's event; the guest evaluates its lambda at each input in probe mode, **with
only the bound input substituted** (any other hooked read aborts, as in step 1, so the check does not
reproduce a misread), and a difference beyond the tolerance is reported to `AnimationMismatches` and fails
the debug build. **Each sample carries the version of the form it was taken with** (review L4): a sample
taken with the old form that arrives after guest state changed is dropped, not compared, or a correct
program would fail its own debug run. That catches a branch between probe values that a real input
crosses, and a plain `var` that changed after probing. **In a release build** (**owner decision 1:
this is the behaviour the owner is accepting**), the stub sends the fallback (the value at rest), reports
once through MS4-21's channel and MS4-04's where the host has it, and the screen does not fail. A
lambda it cannot express, or one it misreads in a way no probe sees (a branch hidden between probes, a
plain `var` changed after probing), therefore **ships silently wrong pixels or a value at rest in
release**: the debug check and the tests are the only guard, and bar 1's "equal to Compose" holds for what
a debug run crossed.

**A static pre-check** (a build task reading guest sources with `portal-ingest`'s parser, failing on
lambdas it can prove unexpressible: a call to an unknown function, two distinct state reads) would move
the common errors to build time without a compiler plugin, as a build error, not an IDE one. Not
proposed for 0.5.0 (about 1.5 days); a follow-up if first-composition errors prove slow in practice.
**It is the owner's to decline or take** (decision 1): it would put back, for the common cases, the
compile-time errors option (b) promised, at 1.5 days.

## 8. Q3: DECIDED, the read log; the tagging comparison is kept as the record

**Q3 is decided: the read log** (the owner, 2026-12-04; MS4-20a builds it, branch `feat/ms4-20a-read-log`).
This section is written for it (GATE_B_RESULTS.md's design: `animate*AsState` returns the exact target
through a `State` whose getter appends `(ref, value)` to a short log, which each generated stub matches by
exact equality and clears). Under the read log, probing adds a **probe mode** to that getter (only the
chosen reference returns the probe value; it is recorded as the input; **nothing is appended**), the
captured-value case matches the log as the stubs do (section 4), and the guest's own evaluation sees exact
targets. **The fallback's evaluation must not append to the log** (review M4): `fb` is computed in probe
mode or with `peek` (section 3.1), because a normal call of the lambda appends `(ref, value)` entries no
stub consumes, and the next stub would match one of them by equality with a stale value. MS4-20a's
getter needs the probe-mode branch and a test for it. **That is already funded in MS4-51b** ("probe mode on
the two hooks", section 9.2's runtime line); the plan has no MS4-20a row (MS4-20a is the branch building
MS4-20's read log), so there is no plan edit and nothing is counted twice: MS4-20a only has to leave
the getter reachable from the guest's stub (an internal hook), which MS4-51b adds the probe mode to.

**Under tagging** (not chosen; kept so the comparison stays), **the mechanism is the same; five things change:**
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

**The first draft's 6.5 was asserted piece by piece and is replaced** (review L2). The spike has now run,
and the runner it measured (the ladder, the repeat, segmentation, bisection on the bits, the corner
placement, rounded steps, validation) is about 350 lines that port to `keliver-compose-values`, so the
runtime is not the large piece; what the spike showed is that the pieces *around* it were missing.

| Piece | Days |
|---|---|
| **First step, a day-0 gate with a stop rule:** the spike's runner on **Kotlin/JS in QuickJS** (the guest's real arithmetic: doubles, `fround` inputs): ULPs for each case of section 11, **plus a test for each of the two widenings the spike did not measure** (reads with arguments, discrete fields as ordinary reads), under the stop rule below; the probe's time per call on the Mac's QuickJS × 13 and the probe count for the gate screens (gate below). **The A12 run waits for the next batched phone session** (the owner's emulator-by-default rule), not this half day | 0.5 |
| The probe runtime in `keliver-compose-values`: probe mode on the two hooks with the reads recorded at every probe, discovery, ladder bounded by the domain, repeat, segmentation and corners, rounded forms by steps, validation, one read-only snapshot and observer per run, the full re-probe | 2 |
| `PerFrameForm`: guest encoding, host decoding into a function, constructors, the grammar's lock entry, the closed-JSON decoder and its tests, the bitwise no-FMA table on the iOS simulator | 1 |
| The emitter class (the plan's one emitter per mechanism): the K12 overloads take the lambda; stubs probe; renderers evaluate; the prototype and product groups regenerated | 1 |
| G2's per-field metadata (per-frame flag, domain, paired fields) in the generator and the lock, and the typed field readers | 0.5 |
| Host inputs: animated references keyed by id; the remote-object registry | 1 |
| `graphicsLayer {}` setters as forms (G3's recorded scope and replayer), perturbation at several held values | 0.75 |
| The debug-build check over `keliver.animationAudit@1` (versioned samples), the release report, the captured-field report, `fb` by peek, the messages | 0.75 |
| Same-source frame-by-frame tests on the JVM and the iOS simulator, the pixel gates with their ±1 frame counting, and the error-message and compile-fail tests | 1 |
| **Total** | **8.5** (provisional 7–10; the plan has 5.5, 4–7) |

**Two gates MS4-51b carries** (reviews H1 and M6):
- **The stop rule** (the first step). For each case of section 11 measured on Kotlin/JS: if any form's
  error exceeds 4 ULPs, **that form** takes the plan's fallback (reads only, with (b)'s errors; the
  tolerance is never widened), the widening it belongs to is dropped from 0.5.0's grammar, and this note is
  amended before the rest of the PR is written. If the pager's or any corner case fails, MS4-51b is
  re-sized at once and the owner told.
- **The probe gate** (tied to NF5's open budget). On the A12, on the screens of NF5's R1 reading and the
  gate screens of this PR, MS4-51b records, for the first composition of each: the **number of bound
  lambdas probed**, the **probe count** and the **time** (Mac QuickJS × 13 until the phone runs it). It
  passes only if **release builds add 0 ms to NF5's open measurement** (the probes run after the first
  frame, section 6) and the probes' total on that screen settles within **100 ms** of the first frame.
  **100 ms is about six frames, not one**: during it the value at rest is drawn, which is right for a
  fade or a progress bar at rest and a visible pop for one the user is already dragging; it is a starting
  number, and the A12 run at the next batched session sets it from the measured time. A screen with more
  bound lambdas than that allows falls back to the per-site budget of section 9.3.

**Calendar** (section 2.3 of the plan, re-run for this change; **the figures the owner is asked to
accept in section 10.2 and the maintainer edits in the plan**):
- **MS4-51b 8.5** (was 5.5; provisional range 7–10); **MS4-51 = 2 + 8.5 = 10.5, range 9–12** (the plan's
  was 6–9). **MS4-38 3.25** (was 2.75: the 0.5 for `getOffsetDistanceInPages` and the pager transform's
  frame test, section 3.1). Together **+3.5 agent-days on L1.**
- **Lanes.** MS4-51b ends on day 44.75 (was 41.75); every later L1 PR moves 3 days, and MS4-38's 0.5 adds
  to it: **L1 ends on day 82.75** (was 79.25). So the candidate opens about **day 82.75** and is written
  up by about **day 85.25**: **3.5 working days later**, not the first draft's one. **L2** ends about 80.75
  and **Track A** about 79.75, not "unchanged": MS4-23 on L2 follows MS4-11, and MS4-32 on Track A follows
  MS4-31, which both slide (the re-review's trace; the maintainer's section 2.3 re-run settles them, and
  neither sets the date). Day 0's credit (L1 started about three days ahead) is not taken, as the plan
  keeps it for its next full re-run.
- **Totals the maintainer edits** (`MS4_PLAN.md` section 2.4's totals): MS4 **183.25 → 186.75**; the
  provisional **32 → 35** (MS4-51b's +3); before the go **239.25 → 242.75**; before the candidate opens
  **236.75 → 240.25**. **If the owner funds `ScrollState.value` (section 10.3, 1.5 days on L2): 188.25,
  244.25 and 241.75**, with L2 at about 82.25, under L1's 82.75: **no date effect**.
- **MS4-51c** (recorded draw arguments): **1.5 days (1–2), on L1 after MS4-51b, not in 0.5.0's calendar
  above**: 0.5.0 ships such a value at its target. If the owner pulls it in, L1 moves 1.5 more (the
  candidate opens about 84.25, written up about 86.75) and the totals gain 1.5.
- **If the date matters more than the scope**, the cuts, which recover **1.5 of the 3.5 days**, in order:
  `graphicsLayer {}` setters stay error stubs (−0.75), rounded forms stay constants and pass-throughs
  (−0.5, a drag offset then binds as the raw offset only), the per-field metadata is a hand list for 0.5.0
  (−0.25). The other 2 are not cut by any of these.
- **Under tagging** (not chosen), MS4-51b would be about +0.5. **Reads only:** MS4-51b about 4.5 (asserted:
  no piece is re-derived here). **The plugin:** about 12–18 in place of 8.5.

### 9.3 Risks

| Risk | Evidence | Mitigation | Fallback |
|---|---|---|---|
| The fit exceeds 4 ULPs on a real form | The spike (section 11), on the JVM: pass-through, affine, `lerp`, clamps, `abs`, a pager's 3 corners, a 4-corner double clamp, rounded affine forms: largest error **2 ULPs** (`lerp`); clamp bounds bitwise; 0 differing pixels. **Kotlin/JS and the A12 not run** | Slopes from the outermost probes on the line, intercepts from the probe at 0 (rule (4)); corners between sloped lines placed where the lines meet; constant corners exact | A form that exceeds it is refused, never the tolerance widened: reads only for that form, with (b)'s errors (the row's rule); the stop rule of section 9.2 |
| A branch hides between probes | Section 4; the narrow-clamp case measured: never misread (refused in 0.5.0, recognised since 0.5.1) | Off-ladder validation inside the domain; the debug check | Debug builds catch what a test run crosses; release builds are not checked (decision 1) |
| Probing costs too much where guest state changes each frame, or at first composition | Section 6: 213–306 calls a probe in the spike; the A12 time **not measured**, estimated at 3–8 ms | Probes after the first frame in release; one snapshot per run; the probe gate of section 9.2 | A per-site budget: after N re-probes a second, the stub falls back to sending values (the guest clock) and reports once |
| Developers meet errors late (first composition) | Bar 5 asks for compile time | Debug builds and the editor's canvas fail at once; the messages name the alternative | The static pre-check (section 7), about 1.5 days (decision 1) |
| The remote-object registry breaks G2's "one proxy, one widget" rule | G2 binds a state to the widget it is passed to | The registry only reads; commands still go through the owning widget | — |
| The two-field pager form, common in app code, is an error | Section 2.3 | Its message names `getOffsetDistanceInPages`, which MS4-38's pager configuration must expose (not recorded there today) | Two-input forms as a later grammar level (additive under MS4-23) (decision 1) |
| Two inputs have no host object in the plan | `ScrollState.value` (MS4-15's option (d), the owner's) and `getOffsetDistanceInPages` (MS4-38, after MS4-51b) | MS4-38 gains 0.5 day for the second; the first is owner decision 3 | Without them three of section 2.3's app patterns are errors; the binding still serves five |

## 10. Decisions needed

**Still the owner's** (the maintainer's addendum of 2026-12-04 keeps these two with the owner):

1. **The mechanism, and the behaviour the mechanism carries.** The owner chose (b), compile errors, for
   what the binding cannot express. Probing turns those into run-time behaviour, and four things in
   this note are owner-visible, each with a recommendation:
   - **The mechanism itself:** run-time probing (recommended), reads only, or the compiler plugin (Q7's
     path, 12–18 days and a published compiler plugin). Evidence: sections 2.2, 2.3, 3.4 and 11. The
     plan already defaults to probing; a "yes" confirms it with this note's measured widenings. **Recommend
     probing.**
   - **Run-time and release behaviour** (section 7): a lambda the binding cannot express fails at its
     first composition in a debug build and in the editor, but **in a release build it shows its value at
     rest and reports**, and a lambda it *misreads* (a branch hidden between probes, a plain `var` that
     changes after probing) **ships wrong pixels silently** in release; only the debug check and the tests
     guard it. **Recommend accepting it**, as the cost of not having a compiler plugin.
   - **The static pre-check** (section 7): about 1.5 days, a build task that would move the common errors
     back to build time. The note does not propose it for 0.5.0. **Recommend declining for 0.5.0**, and
     taking it if first-composition errors prove slow in practice; it is the owner's call because it is
     what option (b)'s "compile errors" would otherwise mean for these lambdas.
   - **The scope cuts:** `Color` forms are a pass-through or a constant only (no per-channel colour), and
     the **two-field pager transform** `(currentPage - page) + currentPageOffsetFraction`, which is the
     Compose documentation's own pager example, is an error whose message names
     `getOffsetDistanceInPages`, which MS4-38 exposes (section 3.1). **Recommend both.**
2. **The calendar: +3.5 working days.** MS4-51b is 8.5 days (was 5.5, range 7–10) and MS4-38 grows
   0.5 to 3.25 (the pager input, placed there because MS4-38 runs after MS4-51b on L1). **L1 ends on day
   82.75 (was 79.25); the candidate opens about day 82.75 and is written up about day 85.25**
   (Q18's acknowledgement). The first draft said one day. Not in the figure: MS4-51c (1.5 days, L1,
   after MS4-51b), which 0.5.0 does without; pulling it in is +1.5 more (about 84.25 and 86.75). The cuts
   recover 1.5 of the 3.5 (section 9.2). **Recommend accepting the 3.5 days** over cutting the layer
   setters, which the plan's own gate cases use.
3. **Funding `ScrollState.value`: 1.5 days (1–2), on L2, no date effect.** MS4-15 is delivered, and its
   row reserves `ScrollState`'s host-to-guest fields "unless the owner funds it" (review-350's option
   (d): a G2-style remote object whose report rides a payload on `modifierEvent`, with a restore on the
   guest's side). It is the one input behind the parallax and collapsing-header patterns of section 2.3
   (two of the ten). L2 has about 2 days of slack against L1 (about 80.75 without it and 82.25 with it, against 82.75), so
   the date does not move; the totals gain 1.5 (section 9.2). **Recommend funding it**: without it those
   two patterns are errors in 0.5.0 and the binding serves 5 of the 10, not 7 (with the pager
   transform, 8 at MS4-38).

**For the maintainer** (plan edits; none is the owner's):

4. **MS4-38: 2.75 → 3.25**, the pager's `getOffsetDistanceInPages` and its frame test; **the plan gains
   MS4-51c** (recorded draw arguments, 1.5 days (1–2), L1 after MS4-51b, outside 0.5.0's calendar unless the
   owner pulls it in); **the totals** of section 9.2 (183.25 → 186.75 and the rest); **MS4-07 or MS4-13**
   carries the `inline` classifier refinement below. **No MS4-20a row exists and none is added**: the
   probe-mode getter is inside MS4-51b's runtime line (section 8).

**Decided (kept for the record):**
- **Q3: the read log** (owner, 2026-12-04; MS4-20a). Section 8.
- **The widenings and the narrowing** of section 9.1 (maintainer, 2026-12-04), on the condition that each
  has its test with measured ULPs. **Met by the spike** for corners, `abs`, rounded forms, the layer
  setters' inputs and the narrowing; **not yet met for reads with arguments and discrete fields as
  ordinary reads, and not for Kotlin/JS**: all three are MS4-51b's day-0 step, under its stop rule
  (section 9.2).
- **Recorded draw arguments:** their own PR, MS4-51c, after MS4-51b; the value stays at its target in
  0.5.0 until then.
- **The classifier refinement** of section 2.1 (maintainer, 2026-12-04): an `inline` function's lambda
  runs in the caller, so `takeOrElse` (×3) is a plain guest function, not K12 (MS4-07 or MS4-13).

## 11. The spike

`PerFrameProbeSpikeTest`, in `keliver-compose-core-composeui`'s `jvmTest`
(`src/jvmTest/kotlin/dev/keliver/compose/core/composeui/perframe/`). It runs on the JVM only and changes
no product code. Its first 11 tests (the first draft of this note) probe the lambdas a guest writes for
`LinearProgressIndicator(progress = { … })` over a real remote-object field: the generated guest proxy of
`SwipeToDismissBoxState`, whose `progress` reads `RemoteObject.read(1)`, set through the proxy's own
report path (`onHostReport`). **The revision adds 12 tests** for the review's items; they probe over
**`Hooked`, a stand-in for the two read hooks** (it records itself in the running probe's read set, and
returns the probe value for the chosen input only), because the product hooks are MS4-51b's (and
MS4-20a's). Its probe runner follows section 3.1: discovery, the ladder bounded by a domain, the repeat
at the middle of the usual range, pass-through and constant forms, segmentation and corners by
bisection on the bits with the continuity check, the fit by rule (4) with sloped corners placed where
the lines meet, rounded forms from their steps, and validation at two irrational fractions of every gap.
It then measures the host's evaluation against the lambda at 2,001 inputs across the usual range,
2,000 log-uniform inputs out to ±2^24, and the 33 floats around each corner. On the JVM the lambda's
`Float` arithmetic is what native Compose computes on the host, so the lambda's value is Compose's value.
**The count of lambda calls is the recognition's alone** (a counter that is read after the measurement
sweep includes the sweep's 4,001 calls, which the test's output printed until this revision separated them).

**23 tests, 0 failures** (`:keliver-compose-core-composeui:jvmTest --tests '*PerFrameProbeSpikeTest'`,
this branch, merged with `main` at `6e1a7f410`). **The largest error is 2 ULPs** (`lerp`), against the
4 allowed; every other form is bitwise at every measured input but the rounded `3x − 7.7` (one off at
54 of 6,698 inputs, each within 1.5 ULPs of a half):

| Lambda (`a` a hooked input, `state` the guest proxy) | Form recognised | Calls to recognise | Largest error, ULPs of the largest term | Not bitwise |
|---|---|---|---|---|
| `{ state.progress }` | pass-through | 213 | 0 | 0 of 4,001 |
| `{ (1f - state.progress).coerceIn(0f, 1f) }` | 1 below 2.98e-8; −x + 1; 0 from 1.0000001 | 270 | 0 | 0 of 4,067 |
| `{ state.progress + 0.25f }`, an intercept the ±2^24 probes lose | x + 0.25 | 213 | 0 | 0 of 4,001 |
| `lerp(0.2f, 0.9f, state.progress)` in Compose's order of operations | 0.7x + 0.2 | 213 | **2** | 1,281 of 4,001 |
| `{ (state.progress * 1000f).coerceIn(-3000f, 3000f) }`, a clamp the usual range never reaches | −3000; 1000x from −2.9999998; 3000 from 3.0 | 263 | 0 | 0 of 4,067 |
| `{ state.progress * scale.value }`, `scale` guest state set to 2, then 3 | 2x, then 3x after the change | 213 each | 0 | 0 of 4,001 |
| `{ abs(a) }` (1 corner) | −x; x from −0.0 | 240 | 0 | 0 of 4,034 |
| a pager's `lerp(.5f, 1f, 1f - abs(a).coerceIn(0f, 1f))`, in Compose's order (3 corners) | .5; .5x + 1 from −0.9999999; −.49999997x + 1 from 0; .5 from 1.0000001 | 287 | 0.5 | 204 of 4,100 |
| `{ abs(a).coerceIn(.2f, .8f) }` (4 corners, the limit) | .8; −x; .2; x; .8 (corners ±.8, ±.2) | 306 | 0 | 0 of 4,133 |
| `(a + 24.4f).roundToInt()`, from steps | rounded x + 24.4 | 63 | 0 differ of 6,698 | — |
| `(a * 0.5f + 3.3f).roundToInt()` | rounded .5x + 3.3 | 63 | 0 differ of 6,698 | — |
| `a.roundToInt()` | rounded x | 64 | 0 differ of 6,698 | — |
| `(a * 3f - 7.7f).roundToInt()` | rounded 3x − 7.6999993 | 63 | 54 differ by one, ≤ 1.5 ULPs from a half | — |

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
- **The two-input hole (review H2), measured.** `{ if (a < .5f) a else b }`, with `a` at rest 0.2 and
  `b` 0.9: **the first draft's probe (every hooked read answers with the probe value) recognises a
  pass-through** of `a`, while Compose's value at `a = 0.75` is `b`'s 0.9. The revision (reads recorded
  at every probe, only the chosen input answers, any other hooked read aborts) refuses it with the
  two-input message. Two inputs read at rest (`a * b`) are refused at discovery; a lambda that reads
  none is a constant.
- **The fast path (review M2), measured.** `if (pinned) p.coerceAtMost(2000f) else p`, `pinned` flipping
  from false to true: **9 calls** (discovery and eight evaluations in 0..1) all fit the old corner-free
  pass-through, so the first draft's fast path accepts it; the full ladder (**239 calls**) finds the corner at
  2000. Hence step 8: no weaker path.
- **Corners (review M3 and H1).** One corner (`abs`), three (a pager transform) and four (a double
  clamp) are recognised; **five corners** (a sum of five `abs`) are refused (more than 4 corners).
  **Two corners between adjacent probes** (`coerceIn(.41f, .42f)`) are **refused**, not misread: the
  validation probe at 0.4386 finds 0.42 where the form gives 0.413. The first run put the pager's corner
  at 5.7e-7 instead of 0 and its left slope at .4999995 (4.5 ULPs): the tolerance-late point had joined
  the run. Not adding it, and placing sloped corners where the lines meet, brought the pager to 0.5 ULPs.
- **Domain (reviews M1 and L5).** `{ require(abs(a) <= 100f); a }`: the full ladder to ±2^24 throws
  (`IllegalArgumentException`, an error); the ladder bounded at 100 recognises a pass-through.
- **Rounded forms (review H1), from steps.** Four lines over ±1000 (the fit alone: 63–64 calls each); the one with
  slope 3 and an irrational intercept differs by one at 54 of 6,698 inputs, each within 1.5 ULPs of a half
  (the tolerance); the others at none. **Not covered:** a rounded form with a clamp or corners, and a rounded
  slope beyond the ±2^20 span.
- **`graphicsLayer` setters (review L3).** A block `scaleX = p; scaleY = p; alpha = b; rotationZ = if (b > .5f) a else b`:
  perturbing each input with the other held at 0.5, 0.75, −0.75 and 1024 finds `a` for the first two
  setters, `b` for the third, and **both `a` and `b` for the fourth** (an error); perturbing at rest
  only finds `b` alone for the fourth, and probing it over `b` fits a clamp of `b` at 0.5 that silently
  ignores `a`. The single-input setters probe as pass-throughs.
- **Pixels.** The recognised clamped form, evaluated inside a real Material 3 `LinearProgressIndicator`'s
  `progress` lambda next to the native lambda, under `runComposeUiTest` (Skia on the JVM), at 12 inputs
  from −0.5 to 1.5: **0 differing pixels** in every frame.
- **Host cost.** 4.6–4.8 ns per evaluation of the clamped form on the JVM, over 20 million evaluations after
  warm-up, on the build Mac. This is a loop without JMH, so read it only as an order of magnitude.
- **Probe cost.** 213 calls for one line, 240–306 with corners (section 6 carries them). **A rounded form's
  63–64 calls are the fit only** (the rounded tests call the steps fitter, not the full recognition): the
  product's rounded recognition also runs the ladder, the repeat and the validation, so **count it as about
  213 or more**, never 63. **Time:** not measured here (see below).
- **What the tests do not pin** (recorded for MS4-51b's tests; the re-review's L-6 to L-8 and L-14):
  the exact ULP figures are printed, and only the 4-ULP bound is asserted; the per-probe read check is a
  superset check (`containsAll`), and **the abort is a catchable throw**, so a lambda with `try` around the
  second read would swallow it: the product sets an abort flag and compares the read sets for **equality**
  after the call; the ladder cannot express a one-sided domain (a 0..1 `progress`), which MS4-51b's
  ladder takes from the field's domain; the repeat runs after the ladder, not last as step 4 says (a
  change during bisection or validation is left to validation); the two-corners-in-one-gap test accepts a
  refusal or a correct fit, though the trace refuses it at 0.4386.

**What the spike does not cover**, all MS4-51b's (its first step, section 9.2, takes the first three):

- **Reads with arguments and discrete fields read as ordinary reads** (two of decision 4's widenings): no
  test here (the re-review's M1). They are measured in MS4-51b's day-0 step, with the stop rule, and the
  wire's `"args"` slot (section 5) is specified, not run;

- **Kotlin/JS and QuickJS.** The runner is a JVM test; the guest's doubles, `fround` inputs and QuickJS
  times are unmeasured, so **the table is JVM `Float` evidence only**, and the stop rule of section 9.2 is
  there for that;
- **the probe's time on the A12** (and on the Mac's QuickJS): only a call count; section 6's 3–8 ms is an
  estimate from the guest profile's ratio and an assumed 1–2 µs a call;
- the **product hooks**: `Hooked` stands in for `RemoteObject.read` and the animated `State` getter (the
  real hook does not mark the field observed, which this test cannot show), and for MS4-20a's probe-mode
  getter;
- the **read-only snapshot** that turns a write into an error, and the one-snapshot-per-run design (the
  runner opens an observer per call);
- section 3.1's **sixteen usual-range validation probes** and the re-confirmation of corners on a re-probe
  (specified, not run);
- the **per-field metadata** of G2 (the per-frame flag, the domain, the paired fields) and the `fb` by
  `peek`: design, with no test here;
- a rounded form with corners, and `Int` inputs (the integer ladder);
- the **wire**: the codec, the closed-JSON decoder and the no-FMA table on the iOS simulator.

The size of section 9.2 reflects these. The runner itself is a test's, ported in the runtime's 2 days.
