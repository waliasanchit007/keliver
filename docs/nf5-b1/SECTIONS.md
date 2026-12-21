# NF5 B1 sections, first step: two sections as separate compositions

Spike of 2026-12-20. The owner's decision (ii) ([`README.md`](README.md), "Decisions") prepares the heavy and
list kinds in sections of at most 100 ms on the A12, and the speed spike (#516, `SPEED.md`, option (c))
found that sections as separate compositions are the only way to bound the apply. This is the first step
that document names: **can one prepared entry be composed as separate per-section compositions without
breaking B1's invariants, and what does a section really cost?** Test and bench code only; no published
API changed. **Nothing was run on a phone.**

**Answer.** Yes on the invariants: I4b, I14, I12/I13 and I6 hold with all 24 orders of the four
recomposers (the main composition, the entry's chrome, two sections), in 13 new host tests (plus two that pin hazards: a late section and the route rule) (and the 43
existing B1 tests still pass). On cost, **two sections do not fit 100 ms and neither does a chrome that
holds the fixed widgets**: the largest call is 130 ms (two sections) or 107 ms (four sections, the
chrome's call) on the A12 estimate. **A skeleton-only chrome with six sections fits: the largest call is
66 ms (p90 70).** One entry start serves all sections (measured, 1.3 ms once), but the sections' own
overhead makes the whole preparation **+26 to +32%** against one go for six sections (+7 to +13% for two,
+14 to +20% for four). The B2 implication is at the end.

## What was built

All in the B1 spike's source sets ([`README.md`](README.md), "What was built").

- **`Sections.kt`** (`keliver-compose-gatea-composeui/src/b1Guest`): `Section(index) { route -> … }`, a
  composable in the entry's chrome. It emits a placeholder entry keyed `@section=<index>` (a child of
  whatever layout the chrome puts it in) and, when the chrome is applied, registers a second
  `EntryComposition` for it in the entry's `SectionSet`: its own `Recomposer`, its own `HeldDispatcher`
  (its own held effects), the main Redwood applier moved down to the placeholder's node (`EntryApplier`,
  exactly as for an entry). The section's content root is `@epoch=N` under the placeholder, **the same
  ContentEpoch marker the chrome's root carries, and N is the epoch the entry has when the section is
  composed**. The chrome, the sections and the main composition share the entry's snapshot state (its
  `route` and `epoch`, one snapshot per bind or park), so they are four recomposers that each see the
  bind in their own frame.
- **`B1Nav`** works on all of an entry's compositions: preparation is a sequence of CALLS (`slice()`:
  the chrome first, which registers the sections, then one section per call; true when none is left);
  a bind releases every held dispatcher in the click's own task and a park holds every one again;
  a dropped, discarded or disposed entry disposes all of them; the park check runs once the chrome AND
  every section have composed the park, over all their coroutines (`parkComposed`).
- **The host** (`B1Host.kt`, test code): an entry's state is effective only when **every** content root
  under it (its own and each `@section=` placeholder's) is at the entry's epoch (`allContentAt`); a
  placeholder without a content root is a section not prepared yet. `allWidgetsUnder` gives a drawn
  tree's node identities.
- **The guest fixture**: `clockPerComposition`, one frame clock per entry composition in creation order
  (chrome, section 0, section 1), so a test steps any recomposer alone; `batches` keeps the guest's
  changes as objects. `B1Fixture(sectioned = true)` is a detail whose chrome has a fixed label
  ("Summary"), a bound "Order n" and the action "Pay", and two sections each with a fixed title, a
  bound data line (a load that completes when the test says) and a bound line, plus a
  `LaunchedEffect(Unit)` per composition.
- **The measurement**: `heavy-s2`, `heavy-s4` and `heavy-s6` shells (`B1Shells.kt`), `b1call` and
  `b1sec=1` (`B1Slices.kt`, `QuickJsProfile.kt`), run on Zipline QuickJS.

**The route rule (a finding).** A section's content gets the entry's CURRENT route as a parameter and
must derive everything that changes at the bind from it. A composable lambda that captures the enclosing
composition's `id` is **not frozen** (a review of this PR assumed it was; the test showed otherwise):
Compose updates it in place when the chrome recomposes and then invalidates the section. But until the
chrome has recomposed it is stale in the section's composition, and a section that steps first writes
its content root at the new epoch with the old data. Once the chrome's root is at the epoch too, the
entry is effective and live, and the section shows **old data under the new epoch for a window of
frames, which the host's rule cannot see** (B1's stale-lambda finding, worse here). Pinned by
`aSectionLambdaCapturingTheChromesIdClaimsTheNewEpochWithOldData` (order main, s0, s1, chrome). The
fixture's other sections never read the chrome's `id`. Enforcement is by API shape, not by lint: see
B2 requirement 2 below.

## The four invariants

`B1SectionsTest` (13 tests for the invariants, 2 more that pin hazards, below). "All 24 orders": the four recomposers' frame clocks stepped in every
permutation, one host frame after each step. Each assertion was checked to bite by two mutations (the
host's rule looking at the chrome's root only: six tests fail; a bind that does not release the sections'
effects: three fail).

| Invariant | Result | What the tests show |
|---|---|---|
| **I4b** the shell does not move under the data | **PASS**, 24 orders | The widgets under the entry (nodes of the chrome and both sections) are the same objects, in the same places, before the tap, after the bind and after each section's data arrives. The fixed labels ("Summary", "Part 0", "Part 1", "Pay") keep their place in the entry's tree. On the wire, after the tap no change creates, adds, moves or removes anything except the container's own children (the bound entry becoming the top one, B1's existing reorder). |
| **I14** state takes effect only with ALL roots at the bound epoch | **PASS**, 24 orders, both paths | Revealing path: the entry stays Pending (the revealed shell inert) after every prefix of every order, effective Shown only after the fourth recomposer sent. Non-revealing path: the list stays drawn until the fourth. One section lagging: chrome and section 0 at the bound epoch, section 1 at the old (`[2, 2, 1]`): Pending through five host frames and another guest run, effective when section 1 sends (`[2, 2, 2]`). |
| **I12/I13** a cancel or a tap between the sections' preparation | **PASS** | A half-prepared entry is Pending, so a tap is not a reveal (`revealSkipped(detail, notPrepared)`); it reaches the guest as a click, which drops the entry (B1's tap-during-a-slice rule) and composes the route fresh and whole. After one call or after two, section 1 was never composed, all of the half-prepared entry's compositions are disposed, it leaves the container, it is never drawn, and back from the fresh detail reaches the list (it is no back target). A memory trim (`discard`) between the calls: same, and nothing is left to slice. A `cancel` for a token nobody started only acks and the preparation continues to a revealable entry. A cancel while a section lags the bound epoch (24 orders, the back after the first two recomposers): the list is drawn in every frame, the host stays `Cancelled` until every root reaches the ack's epoch, the entry is parked (not dropped) and Prepared again. |
| **I6** effects held per section, released together | **PASS**, 24 orders | Prepared: no effect and no load started, each of the three compositions holds its own queue. The click's own task releases all three in order (`chrome, s0, s1`) with no guest frame between; each section's load starts after its own bind (in the order the batches went); the park holds all three again. A leaking effect in section 1 disposes the entry, and only after the chrome and both sections composed the park (not early). |

**A side finding, not about sections** (`findingAKeyedEffectRelaunchedHeldAtThePark`): an effect keyed on
the route and composed for the unbound key relaunches at the park into the HELD dispatcher. The coroutine
is unstarted but active, so the park check counts it as alive and disposes the parked entry. B1's own
detail avoids it by composing the load only for an item. It costs speed, not correctness (the next open
composes fresh, the slow path), but a route-keyed load (`LaunchedEffect(route)`) is the usual pattern,
so many real detail screens would lose the fast back: **a B2 design requirement**. The first idea,
counting only started coroutines, has an objection (review of this PR): the held, unstarted effect
starts at the NEXT bind, before the recomposition for the new key cancels it, so the unbound key's
load would run once. B2 needs a rule of its own (for example, the park cancels the held effects of
the unbound key before the check, or the unbound key never launches a load).

## What a section costs

Zipline QuickJS (the 2026-06-04 fork), the Mac, 3 warm-up + 20 iterations, **three separate runs** (cases
in a different order each run; `build/sections/r1-r3` for one go, two and four sections, `q1-q3` for six
sections; the median of the three runs' medians, the range in brackets, ms). A12 = Mac × 11.5, p90 = +5%
(SPEED.md's calibration; estimates, not run on a phone). A call is what the host would run on the guest
thread between two frames: `slice` (compose and apply) plus `emit` (that call's batch). The entry
**start** (the main composition adds the entry) is a call of its own, 1.2-1.5 ms, **paid once**: the
chrome's apply creates every section's placeholder, so no further main-composition step is needed.

| Design | Calls (slice + emit), Mac | Largest call, Mac | Largest call, A12 est. (p90) | Total (start + calls), Mac | vs one go |
|---|---|---|---|---|---|
| **One go** (the 99-widget heavy shell, start and batch included) | 28.54 (26.98-29.67) | 28.54 | 328 (344) | 28.54 | |
| **2 sections** (chrome with the fixed rows; 2 blocks each) | chrome 8.54 (7.88-8.55), sections 11.00 and 11.15 (10.41-11.29) | 11.29 (10.42-11.32) | **130 (136)** | 32.33 (29.92-32.37) | +7 to +13% |
| **4 sections** (chrome 30 widgets; 1 block each) | chrome 9.29 (8.88-9.36), sections 5.85 5.79 5.79 5.79 (5.53-5.85) | 9.29 (8.88-9.39) | **107 (112)**: the chrome | 33.87 (32.26-34.05) | +14 to +20% |
| **6 sections, skeleton chrome** | skeleton 4.38 (4.36-4.72); header, amount, chips 3.91 (3.87-4.21); four blocks 5.71-5.73 (5.67-6.10); actions, footer 3.48 (3.45-3.83) | 5.77 (5.74-6.42) | **66 (70)** | 36.00 (35.86-39.33) | +26 to +32% |
| *Computed, not built:* 6 sections, **each its own entry start** (+1.26 ms per call, one start per section and the skeleton) | blocks 5.73 + 1.26 = 6.99 | 6.99 | 80 (84) | 36.00 + 6 × 1.26 = 43.56 | +52% |
| *Computed, not built:* 4 sections, each its own start | section 5.85 + 1.30 = 7.15 | chrome 9.29 + 1.30 = 10.59 | 122 (128) | 33.87 + 4 × 1.30 = 39.07 | +37% |

"vs one go" is the range of the same-run ratios (each run's total over that run's one-go shell; the six
runs drifted up to 11% between sessions, so absolute numbers compare only inside a run). The one-go
shell of the sections' own shape (the same code unpaused) is 31.33 (two), 33.51 (four) and 35.48 (six):
the **splitting into calls costs 1-3% over that; the sections' structure costs the rest**.

Reading:

- **One start serves all sections** (SPEED.md asked). It was +6% in the estimate; measured it is +7 to
  +32% because a section costs more than its widgets: about **1.1 ms (Mac) per section** (six sections
  against two, both from the same session, the q-runs: (36.00 - 31.62) / 4; the 32.33 total is from the
  r-runs, another session, and is not mixed in), which is the section's `EntryComposition` (a `Recomposer`, a `Job`,
  a coroutine, a `PausableComposition`; the skeleton call is 4.4 ms for six of them) and about three
  more protocol nodes per section (the placeholder entry, its `@epoch` root and the app's wrapper
  Column: 6-19% more nodes than the plain shell, at 0.23 ms per node). With its own start per section
  the same preparation is +52%.
- **The chrome is a composition too, and its call is bounded by the same limit.** A chrome holding the
  fixed widgets (30 here: header, amount row, chips, actions, footer) costs 107 (112) ms with the
  placeholders, over 100. The rule that fits: **everything is in a section; the entry's own composition
  is the skeleton** (the layout and the placeholders). The fixed labels and actions still keep their
  nodes through the bind (I4b), because they are in sections composed once.
- **Section size:** 5.7-5.85 ms Mac (about 20 widgets: 66-67 ms on the A12, p90 70) per call; the
  largest sections of 38 widgets are 11 ms (130 ms): over 100. The A12 estimate puts 100 ms at about
  **8.7 ms Mac, so 30-35 widgets per call** including the section's own three nodes and its batch.
  75 ms is 6.2 ms Mac, about 25 widgets: six sections pass it with 66 (70) ms, and the outlier run
  (q1's p90 of the largest call, 10.7 ms) would not. Low confidence, as in SPEED.md.
- **What the tap sees.** A tap arrives between calls (one thread). The preparation is now 8 calls (start,
  skeleton, six sections) = at least 8 frames, 130 ms of wall time on an idle phone, so a tap during the
  preparation is likelier than before; it drops the half-prepared entry and composes **fresh, in one go,
  with the sections' overhead**: 35.5 ms Mac (408 ms A12) against 28.6 for a plain heavy detail. That
  is the cost B3's idle policy should weigh (prepare a kind only when its preparation is likely to
  finish before a tap).

## Bind cost

Added 2026-12-21 (the step "What is left" (a) named). **Question:** what does the guest do between the tap
and "every composition has applied the bound data", for the heavy kind as one go, as 2, 4 and 6 sections,
and does it fit the open's budget (SHOW_BEFORE_COMPUTE: G <= 25 ms on the A12 for the guest's part of an
open; R0's floor G = 22.4 ms was the simple kind)? **Zipline QuickJS on the Mac, nothing run on a phone.**

**Answer.** **No: the bind of the heavy detail does not fit G <= 25 ms in any design, sectioned or not.**
As one call it is **241-250 ms on the A12 estimate** (21.0-21.8 ms Mac; **six sections add +0.8 ms (+4%) to one go's 21.0: real
(the ranges do not overlap) and small**; two sections are -2%, inside the noise: the bind's cost is the
data, not the compositions). Even when the data only changes properties of Texts that already exist ("in place"), it is
79 ms (one go) to 115 ms (six sections), and then the sections do cost: +23% (two), +33% (four), +45% (six).
What sections do is **bound the call**: split per composition, the largest call is 227 ms (one go), 88 ms
(two sections), 54 (four) and **49 ms (six)**. The tap's own call (the snapshot write, the main composition
and the chrome) is **20 ms with six sections**, against 235 ms for one go. **That 20 ms is a bound on one
call (the tap's task), NOT G**: G is the guest's running time from the click until the content is composed
(SHOW_BEFORE_COMPUTE, R0's G), and with I14 holding the reveal until every section is bound that is the
whole split total, about 265 ms on the A12; no design's G fits 25. Of the eight calls only the tap's call
(20 ms with the chrome), the chrome's (5 ms) and the actions and footer's (12 ms) are under 25 each; the
six sections' calls are 45-49 ms.
**Binding sections lazily does not help for the heavy kind:** see "Lazy binding" below.

### What was measured

Bench code only (`B1BoundShells.kt`, `B1Slices.kt`, `GuestProfileMain.kt` `b1bind*`, `QuickJsProfile.kt`
`b1BindRuns`; run with `b1bind=1`). A shell is prepared as before (one go, or the chrome and each section
in a call), then the tap's bind is timed on the JVM harness's clock:

- **The bind** is what B1Nav's `bind` does to the guest: the entry's `epoch` (1 -> 2) and `route` (the data,
  `"A1042"`) are written in ONE snapshot (`Snapshot.withMutableSnapshot`), and every composition's held
  effects are released. Then every recomposer that read them (the main composition: the entry's key carries
  the epoch; the chrome: its content root's key and, in the 2 and 4 section designs, the header, amount,
  chips, actions and footer; each section: its content root's key and its data) runs its frame and applies.
  Each of the entry's compositions has a frame clock of its own (`B1SliceStack.clocks`), so a recomposer
  can be stepped alone.
- **The data fills the shell in place** (the bound shells, `bheavy*`): every value bar becomes a Text (the
  bar's node is removed, the Text's created), the title says "Order A1042", the chips and the footer get
  text; the data is read at the root of each composition's content and passed down as a parameter.
  The **in place** variant (`pheavy*`) has a Text for every value from the start (empty while loading), so
  the bind only changes text properties: a **lower bound** (the loading look would need another way to draw
  the bars, for example a background on the Text, which is not modelled here).
- **As one call** (`b1bind`): the write, then all the recomposers' frames, one batch. **Split per
  composition** (`b1bindstep:k`): step 0 is the write plus the main composition, step 1 the chrome, steps
  2.. the sections, each a call with its own batch (what the host would run between two frames).
- **The compositions:** the one-go shell has 2 recomposers (the main composition and the entry), two
  sections 4, four sections 6, six sections **8 (the main composition, the chrome and six sections: the
  "7 compositions" of the entry, plus the main one)**.
- 3 warm-up + 20 iterations, **three separate runs** (`build/bind/r1-r3`, the cases in a different order
  each run), the median of the three runs' medians, the range in brackets, ms. **A12 = Mac x 11.5, p90 = +5%**
  (SPEED.md's calibration). Every iteration checks that the batches carry the data ("Order A1042", the
  last section's values and the footer).
- **Not measured:** the host's cost to apply N batches (the reveal's side), the entry's move to the top of
  the container (B1's reorder), effects (the shells have none), a bind with formatted values (one string is
  reused), a bind with an artificial gap between the write and the frames.

### The table: the bound shells (a bar becomes a Text), heavy kind

| Design | Compositions | All in ONE call, Mac | One call, A12 est. (p90) | Same bind split per composition: total, Mac | Largest call, Mac | Largest call, A12 est. (p90) | Batch |
|---|---|---|---|---|---|---|---|
| **One go** | 2 | 20.96 (20.68-20.98) | **241 (253)** | 20.43 (20.40-20.48) | 19.77 (19.75-19.78) | 227 (239) | 35.5 KB |
| **2 sections** | 4 | 20.47 (20.36-22.05) | **235 (247)** | 20.87 (20.48-21.52) | 7.67 (7.56-7.94) | **88 (93)** | 35.7 KB |
| **4 sections** | 6 | 21.40 (21.38-24.07) | **246 (258)** | 21.32 (21.30-22.54) | 4.68 (4.66-4.92) | **54 (57)** | 35.9 KB |
| **6 sections, skeleton chrome** | 8 | 21.77 (21.75-23.33) | **250 (263)** | 23.05 (22.49-31.26) | 4.28 (3.99-8.28) | **49 (52)** | 36.0 KB |

"vs one go": all in one call -2%, +2%, +4% for 2, 4, 6 sections (two sections' range overlaps one go's (20.36-22.05
against 20.68-20.98): noise; **four and six sections' ranges do not (their lowest runs, 21.38 and 21.75, are
above one go's highest, 20.98): +0.4 and +0.8 ms, real and small**); split total +2%, +4%, +13% (six sections' range includes one run of 31.26,
an outlier whose max step was 8.28; the other two runs 22.49 and 23.05).

The six-section bind, call by call (Mac median of the three runs; A12 estimate in brackets):

| Call | write + main composition | chrome (skeleton) | header + amount + chips | blocks 1-4 | actions + footer |
|---|---|---|---|---|---|
| ms Mac (A12 est.) | 1.24 (14) | 0.47 (5) | 3.89 (45) | 4.05, 4.03, 4.07, 4.06 (46-47) | 1.06 (12) |

So the tap's own call with six sections (write + main + chrome) is **1.71 ms Mac, 20 ms on the A12**: that call
is under 25 ms, but it is one call, not G (see the answer). Each section is 45-47 ms in the median (the
data's own cost; 49 is the median of each iteration's largest call); the eight calls total 23.05 ms (265 ms;
the median of the totals, not the sum of the medians above, 22.87).

### The table: in place (the data only changes properties), heavy kind

| Design | Compositions | All in ONE call, Mac | One call, A12 est. | Split total, Mac | Largest call, Mac | Largest call, A12 est. | Batch |
|---|---|---|---|---|---|---|---|
| **One go** | 2 | 6.89 (6.70-7.23) | **79** | 6.89 (6.82-7.26) | 6.19 (6.15-6.44) | 71 | 2.2 KB |
| **2 sections** | 4 | 8.47 (8.07-8.48) | **97** | 8.26 (8.14-8.76) | 2.82 (2.76-2.91) | 32 | 2.4 KB |
| **4 sections** | 6 | 9.15 (9.12-9.88) | **105** | 9.31 (9.30-10.01) | 1.86 (1.85-1.99) | 21 | 2.5 KB |
| **6 sections, skeleton chrome** | 8 | 9.96 (9.94-10.64) | **115** | 10.71 (10.19-10.91) | 1.70 (1.62-1.79) | **20** | 2.6 KB |

Against one go: +23%, +33%, +45% in one call (distinguishable: the three-run ranges are apart). Here a
composition's fixed cost shows: **about 0.5 ms Mac (6 ms on the A12) per composition** (its recomposer's
frame, the applier's begin/end, its own batch, about 75 bytes) on top of a bind that is only 6.9
ms. The per-section calls are 20 ms (six sections), and the tap's call (write + main + chrome) 1.74 ms,
**20 ms**.

### Reading

- **Against the budget:** a bind that creates the data's nodes (bar -> Text, **99 values**) is as expensive as
  the preparation itself (**73%** of it: the bind is 21.0 ms Mac of `bheavy`, from this step's runs; the
  28.5 ms preparation is the plain `heavy` shell of the "What a section costs" table, **another session
  and another shell**, and `b1BindRuns` does not time preparation; sessions drifted up to 11%, so the
  ratio is good to about that), and 35 KB of changes. It is 10 times G <= 25, in one go or sectioned. Properties-only is 3-4.6 times G. R0
  already called heavy out of reach by the floor step alone (111-114.5 ms); this adds that its bind, on top
  of the floor, is not small. **For a heavy detail the data should not be bound in the tap's task.**
- **What sections cost the bind: nothing measurable when the bind creates nodes** (-2 to +4% in one call),
  and about **0.5 ms Mac per composition** when it only sets properties (+23-45%). One bind step per
  composition is a call of the same shape as the preparation's: 4.3 ms (49 ms) for a 20-widget section
  against 5.8 ms (66 ms) to prepare it (that 5.8 is the sections table's, **another session**, the
  plain sectioned shell, not `bheavy`: comparable to about 11%). **A12 calls under 100 ms hold for all the sectioned designs; under
  75 ms they hold for four and six sections (54 and 49 ms, p90 57 and 52); the two-section design's 88 (93)
  ms does not leave the 100 ms limit any margin.**
- **The batch** does not grow with sections (35.5 -> 36.0 KB, +75 bytes per composition for the
  begin/end of its changes); the bytes are the data's.
- **Lazy binding (visible first):**
  - *The tap's call could be only the write, the main composition and the chrome:* **20 ms with six sections
    (a bound on that call, not G: the bind's G is the split total)** and 64-65 ms with 2 and 4 (the chrome holds the fixed widgets). The sections would
    then bind one per frame afterwards (45-49 ms each, bound; 18-19 ms in place).
  - *But it moves the cost, it does not remove it:* the total guest work is the same (about 250 ms A12 for
    the heavy detail, eight calls), and **I14 keeps the entry Pending until EVERY section is at the bound
    epoch**, so the reveal waits for the last section: tap -> content is the split total (265 ms of guest
    work on the A12, 8 calls) plus the frame gaps between them (at least seven, about 16 ms each on an idle
    phone), rather than 250 ms in one call, in exchange for calls that each fit a frame budget. Without I14 the user would see the shell with some sections filled and others still bars: it
    breaks I4b's promise that data fills a stable shell once, and it needs a host rule (reveal when the
    sections in the viewport are bound).
  - *Visible first has nothing to skip on the heavy kind:* the heavy shell is about 800 dp tall (an
    **estimate**, not measured: 56 + 8 + 40 + 28 + 4 x ~145 + ~86; the A12 shows about 730 dp of content, so
    its footer may be off-screen; the conclusion holds either way), against 891 dp for the tallest first viewport in the design tests, so on
    most phones all six sections are visible. Lazily binding only the off-screen ones pays only on a kind
    taller than the screen (the list: 11 skeleton rows were 920 dp, so about the same).
  - *What would help instead:* the bind's cost is the data's nodes (99 values, 21 ms Mac). A shell whose
    values are Texts from the start roughly **thirds** it (6.9 against 21.0 ms Mac, one go: **measured**,
    the same three runs; the in-place shell's own preparation was **not** measured, so whether it costs
    more to prepare is open), at the price of
    a bar drawn another way. That is the one lever of this step (a shell design, not a bind schedule).
- **For B2:** (1) the entry controller binds all compositions in the click's own task (as B1Nav does), and
  the heavy kind's bind will exceed G <= 25 whatever the sectioning, so **the heavy kind needs the data
  filled in place (property changes) or a bind scheduled across frames with the reveal held by I14**; the
  simple kind (22 widgets) was not measured here (R0's rebind was 14 ms at a ratio of 12). (2) **Six
  sections with a skeleton chrome is the best of the sectioned designs for the bind too:** the tap's call
  is 20 ms (a per-call bound, not G) and no later call passes 49 ms (52 p90); two and four sections have a chrome that holds
  the fixed widgets and reads the data (4.7 ms Mac, 54 ms, in the tap's call). (3) The reveal has to wait
  for N batches, so the host's section rule (item 1 below) must count batches from the guest as separate
  `sendChanges` calls: not measured here (the host's side), the A12 run should include it.

Reproduce: see "How to rerun".

## What productizing sections in B2 costs, and what changes B0's or B2's design

SPEED.md put productizing sections at 7-9 agent-days. **B2's estimate is not moved by this step, but a
B0 ADDITION comes before B2** (item 1); the rest is inside the 7-9:

1. **Sections need a B0 ADDITION before B2, at extras level 5.** B0 (PR #517, merging at extras level 4)
   takes an entry's epoch from ONE `ExtraContentEpoch`, the content's direct root, and the production
   host cannot walk widget trees (this spike's walk is reflection, `B1Host.kt` `childrenOf`, test code).
   With sections, a host that implements #517 as it stands looks only at the chrome's root: that is
   exactly the "host looks only at the chrome's root" mutation, which fails six of the 13 tests, so **I14
   breaks** (a section lagging the bound epoch would be drawn). The addition, free before the freeze's
   lock reset (`core-extras.lock.json` moves to level 5 instead of being final at 4):
   - **a section widget**, `ExtraEntrySection` (a new tag), a transparent wrapper like
     `ExtraContentEpoch`: one `Int` property, `contentEpoch` (the epoch its content was composed for),
     one children slot (the section's content), placed by the guest in the chrome's layout where the
     section goes; it replaces the spike's three nodes per section (placeholder entry, `@epoch` root,
     the app's wrapper Column) by one;
   - **how the host lists an entry's sections without reflection:** the host's `ExtraRetainedEntry`
     widget already receives every descendant's `ChildrenChange` through its own content slot; each
     `ExtraEntrySection` registers itself with the nearest enclosing entry when the factory creates it
     (an `onAttach`-style callback on the widget, so the entry holds a set, not a tree walk) and
     unregisters at `detach`. The entry's rule becomes: `effective()` is `Pending` unless `contentEpoch`
     AND every registered section's `contentEpoch` equal `epoch`. A section widget with no content yet
     has the unset value (0) and so holds the entry Pending, which is the spike's "placeholder without
     a content root";
   - **the host tests:** `RetainedEntryStatesTest`'s two orders extended with N sections, and the
     spike's 24-order matrix ported (the four-recomposer tests port nearly line for line).
   Cost: **about 1.5 agent-days** (the widget and its lock/API files 0.5, the registry and the rule 0.5,
   the tests 0.5), in B0's PR if it is still open or a follow-up PR if not; it is NOT inside B2's 7-9,
   and **B2's design is blocked on it**. The statement in an earlier draft that nothing changes B0's
   schema beyond a "section node" was wrong: it is a schema change with its own lock-file step.
   Rule to write down: **every Section exists from the skeleton's first apply**, because a section that
   appears later breaks the entry (item 6).
2. **B2's section API: the route rule is enforced by the API's shape.** Documented only, the rule is
   not enforceable by a lint (a lint cannot know which captured values the bind changes). The shape
   that enforces it: **sections are declared on the kind, outside composition**, with a typed route:
   `KeliverNavKind<R>(sections = listOf(Section(0) { route: R -> … }, …))`, and the chrome contains
   placeholders by index only (`SectionSlot(0)`). A content lambda declared on the kind cannot capture
   the chrome's locals, because it is not nested in the chrome's composition: it gets `route` and
   nothing else that changes at the bind. Pinned today by the test that shows the hazard
   (`aSectionLambdaCapturingTheChromesIdClaimsTheNewEpochWithOldData`). 0.5-1 day inside the 7-9.
3. **The entry controller (B1Nav's successor) owns a set of compositions**: release, hold, dispose, the
   park check and `changeCount` over all of them, preparation as a sequence of calls. Done in the
   spike's controller and tested; B2 re-implements it in keliver-nav. The park check has the
   route-keyed-effect problem of the side finding above: **a B2 design requirement**, with a rule
   of its own (not only "count started coroutines").
4. **A late section (B2 requirement, found by review, pinned today as broken).** A `Section` that first
   appears after the bind (a data-dependent branch) is registered paused, because the entry was first
   composed as Prepared (`SectionSet.register`, `prepared && env.sliced`), and nothing ever slices it
   (`slice()` looks only at entries in `prepared`; a bound entry is on the stack). Its placeholder never
   gets a content root, so the entry stays Pending for the rest of the visit and, on the non-revealing
   path, the host keeps drawing the list under the live screen (`aLateSectionNeverComposesAndThe
   BoundEntryStaysPendingUnderTheList`). **The fix's shape:** a section registered on a BOUND entry (the
   entry's epoch is past its prepared one, or its state is not Prepared) composes at once, as the
   non-prepared branch already does (`setContentNow`); and, because the host calls the entry effective
   between the chrome's apply and that section's, the rule in item 1 (every section exists from the
   skeleton's first apply) is what keeps a late section from being a late *placeholder*: a conditional
   section should be a section whose content is conditional, not a conditional section. The API shape of
   item 2 (sections declared on the kind) makes that the only form.
5. **B3's idle policy schedules calls**, not entries: one call per frame, the skeleton before the
   sections, and it should create each section's composition at its own call rather than all at the
   skeleton's (unmeasured; moves about 0.4 ms Mac from the skeleton, which is already under the limit).
6. **Chrome-free kinds:** the heavy kind's app code puts the header and actions in sections
   (the skeleton rule), so a kind's layout guidance changes (a doc item in the 7-9).

B0's schema DOES change (item 1: a section widget, extras level 5). What does not change is the host's
reveal protocol (3.2): no invariant needed one, since a half-prepared entry is simply never `Prepared
and effective`, so the existing tap rules apply unchanged. B2's gate is unchanged.

## The list kind

Added 2026-12-22 (the step "What is left" named). **Question:** can the list kind's loading UI, the
viewport-sized skeleton, be prepared as a skeleton-only chrome plus sections of rows, with the same four
invariants and every call under 100 ms on the A12 estimate? **Zipline QuickJS on the Mac for the cost, the
JVM host tests for the invariants; nothing run on a phone.**

**Answer.** **Yes on both, with three rows per section.** The list's sections pass the same 24-order
matrix the heavy kind passes (I4b, I14, I12/I13, I6, and the two hazard tests), in 15 tests per run.
The largest call is **67 ms on the A12 estimate (p90 70)** for the skeleton chrome, a frame section and
four sections of three rows (the last of two), **under 100 ms with a margin of a third**; four rows per
section is 88 ms (93), over 75 and under 100; two rows is 58 ms (61). The whole preparation is
**+20 to +28%** against the 11-row skeleton in one go (24.7 ms Mac, 284 ms A12 est.), in seven calls.

### What was built

- **The shell** (`B1Shells.kt`): `ListShellSectioned(rows, perSection, section)`: the entry's own
  composition is a Column holding only `section(i)` placeholders, no widget of its own (the skeleton rule
  of "What a section costs"). **Section 0 is the list's frame** (the header, the two actions and the
  count line: 11 widgets, `ListFrame`); the 11 skeleton rows follow in sections of `perSection` rows
  (`ListRow`: 8 widgets each; the last section takes what is left). Each section is wrapped in one Column.
  `list11` is the same 11 rows in one go (99 widgets); the old 16-row `list` shell is unchanged.
- **Why 11 rows:** SECTIONS.md's bind-cost reading found 11 skeleton rows of 72 dp, with the 128 dp of
  frame, are 920 dp: the first viewport (891 dp is the tallest the design tests use). The skeleton
  covers the viewport and no more; a list's rows below the fold are not in the entry (the data's rows
  come from the list's own lazy layout, see "Not covered").
- **Why 3 rows per section:** 100 ms on the A12 is about 8.7 ms Mac, 30-35 widgets per call including the
  section's three nodes. A row is 8 widgets, a section of 3 rows 24 + 1 (its Column) + 3 = 28: 5.8 ms
  measured. Four rows are 36 widgets: 7.7 ms, over the 30-35 rule and within 12% of the limit. Two
  rows (4.2 ms) pay more sections for no gain. Cut at the screen's own blocks: the frame is its own
  section (3.5 ms), and the rows, which have no block structure of their own, are cut by count.
- **The suite** (`B1SectionsTest.kt`): one abstract suite, `B1SectionsTestBase(list, lazy)`, run four
  ways: `B1SectionsTest` (heavy, as before), `B1ListSectionsTest`, and the two lazy variants below.
  The fixture's list kind (`B1Fixture(listKind = true)`, `DetailListKind`) has a chrome that holds the
  Column and the placeholders and nothing else; section 0 holds the fixed "Summary", the bound "Order n"
  and the action "Pay" (everything the heavy kind's chrome holds), sections 1.. the rows, with the same
  texts, so the tests' assertions apply to both kinds (those that differ branch on `list`: where
  "Order n" changes, and that the chrome has nothing of its own to bind).
- **The measurement:** the shells `list11`, `list-r2`, `list-r3`, `list-r4` (`B1Shell`, `rowsPerSection`),
  run with the same `b1sec=1` harness; it now checks the number of calls for every sectioned shell.

### The invariants

**The matrix.** All 24 orders of the four recomposers (the main composition, the skeleton chrome, the
frame section, the rows section): I4b, I14 (revealing and non-revealing paths, one section lagging),
I12/I13 (a tap or a memory trim between the calls, a cancel while a section lags, 24 orders), I6 (effects
held per composition, released together, held again at the park, a leaking effect disposing only after
every composition composed the park). **All pass.** The hazard tests apply as they are: the route rule
(a section lambda capturing the chrome's `id`: the same stale window, with the chrome now only a
skeleton, because the lambda still captures a value of the chrome's composition), and the late section
(a section that appears after the bind: same broken behaviour, pinned, B2 requirement 4). The
heavy kind's tests of the first step were generalized to N sections, not rewritten: the heavy run is the
same tests with N = 2.
**Not run:** a wider list (the frame and two row sections: five recomposers, 120 orders). The suite
supports it (`rowSections`), but the 512 MB test JVM ran out of heap on two 120-order classes; the
assertions are generic in N, the cost of an order is one `runComposeUiTest`. Not mutation-checked again
(the first step's two mutations were not re-applied to the list kind).

### What a list section costs

Zipline QuickJS (2026-06-04 fork), the Mac, 3 warm-up + 20 iterations, **three separate runs**
(`build/lazylist/r1-r3`: the ten shells in three different orders: forward, reverse, shuffled); the
median of the three runs' medians, the range in brackets, ms. A12 = Mac x 11.5, p90 = +5% (SPEED.md).
Calls are as in "What a section costs": slice plus emit; the entry start (1.2-1.5 ms) is paid once.
**The Mac was shared with other agents' builds during the runs** (the heavy-build lock admits two): the
three runs' totals drifted up to 8%, so compare inside a run.

| Design | Calls (slice + emit), Mac | Largest call, Mac | Largest call, A12 est. (p90) | Total (start + calls), Mac | vs one go |
|---|---|---|---|---|---|
| **One go** (11-row skeleton, 99 widgets) | 24.68 (23.71-24.84) | 24.68 | 284 (298) | 24.68 | |
| **2 rows per section** (chrome, frame, 6 sections) | chrome 5.01, frame 3.51, rows 4.17 (4.10-4.29), last (1 row) 2.55 | 5.02 (4.90-5.21) | **58 (61)** | 33.33 (32.56-34.34) | +32 to +41% |
| **3 rows per section** (chrome, frame, 4 sections) | chrome 3.92, frame 3.49, rows 5.79 (5.69-6.03), last (2 rows) 4.17 | 5.84 (5.70-6.07) | **67 (70)** | 30.26 (29.68-31.60) | +20 to +28% |
| **4 rows per section** (chrome, frame, 3 sections) | chrome 3.50, frame 3.53, rows 7.60 (7.35-7.68), last (3 rows) 5.98 | 7.69 (7.38-7.76) | **88 (93)** | 29.85 (28.45-30.39) | +15 to +28% |

"vs one go": the range of the same-run ratios. The one-go row is `list11`; the same shells in one go
unpaused (the sections' structure without the calls) are 32-34 ms (2 rows), 29-32 (3) and 28-31 (4).

Reading:

- **Every call fits 100 ms on the A12 estimate for 2, 3 and 4 rows per section**: 58, 67 and 88 ms
  (p90 61, 70, 93). The rule from the heavy kind holds for the list: the skeleton chrome (3.5-5 ms) is not
  the largest call, and a section's call is about **0.29 ms per widget** (5.8 ms / 20 in the heavy
  kind, 5.8 ms / 28 here, which includes the section's own nodes). **3 rows** is the one to use: 33% under
  the limit, against 12% for 4 rows, where a slower phone state or a page of heavier rows (the skeleton's
  rows are 8 widgets; a real row skeleton may have more) crosses it. The sections' overhead is the same
  as before: **about 1.1-1.3 ms Mac per section** (total over one go, divided by the sections).
- **The chrome's call grows with the number of sections** (3.5 ms for 4 sections, 5.0 for 7): the
  compositions' creation, 0.2 ms each, which "Lazy creation" below moves.
- **The preparation is 7 calls (start, skeleton, frame, four row sections), 348 ms of guest work on the
  A12 estimate against 284 in one go**, at least 7 frames of wall time (112 ms on an idle phone): the
  same "a tap during the preparation is likelier" cost as the heavy kind's eight calls, and a tap during it
  composes the list fresh in one go with the sections' overhead (about 30 ms Mac, 340 ms A12).

## Lazy creation

Added 2026-12-22 (SECTIONS.md's B3 item: "create each section's composition at its own call"). **Question:**
what changes when a Prepared entry's section compositions (each a `Recomposer`, a `Job`, a coroutine, a
`PausableComposition`) are created at their own call rather than all when the chrome is applied, for the
heavy and the list kind; and what does it cost the invariants?

**Answer.** **It lowers the chrome's call and nothing else: about 1 ms Mac (the skeleton's call falls 27%
for six sections), moved into the section calls (+0.15-0.2 ms each); the total is unchanged (-3.6% to
+1.5%, inside the noise) and the largest call is lower only when the chrome is the largest.** That is
true of one design here, the heavy kind's four sections (chrome 9.32 -> 8.57 ms: 107 -> **99 ms** on the A12
estimate, p90 113 -> 104), which still is not a design to choose over the skeleton chrome. With a
skeleton chrome the largest call is a section's and it rises by 0.2 ms (+2 ms A12). The invariants hold:
the same 15 tests pass with it on, for the heavy and the list kind.

### What was built

`B1Env(lazySections = true)`; `SectionSet.register` keeps a lazy registration (node, locals, body) instead
of a composition when the entry is Prepared and sliced, and `sliceNext` creates the next section's
composition in the call that composes it; `pendingCount()` counts registered sections whether created or
not, `hasPending()` and `dispose()` cover the lazy registrations; `compositions` is only what exists.
The measurement shells `heavy-s4-lazy`, `heavy-s6-lazy`, `list-r3-lazy`. About 20 lines of guest code.

### The table

Same method and the same three runs as "What a list section costs".

| Design | Chrome call, Mac: eager -> lazy | A section's call: eager -> lazy | Largest call, Mac: eager -> lazy | Largest call, A12 est. (p90): eager -> lazy | Total, Mac: eager -> lazy |
|---|---|---|---|---|---|
| **Heavy, 4 sections** (chrome 30 widgets) | 9.32 -> 8.56 | 5.78 -> 5.95 | 9.33 -> 8.57 | 107 (113) -> **99 (104)** | 33.65 -> 33.61 |
| **Heavy, 6 sections** (skeleton) | 4.55 -> 3.35 | 5.81 -> 5.99 (blocks) | 5.93 -> 6.03 | 68 (72) -> 69 (73) | 36.78 -> 36.29 (-1.4 to +0.07 by run) |
| **List, 3 rows per section** | 3.92 -> 2.99 | 5.79 -> 6.01 (rows) | 5.84 -> 6.07 | 67 (70) -> 70 (73) | 30.26 -> 30.40 |

The same-run differences are consistent (every run has the lazy chrome 0.5-1.2 ms lower and each section
0.1-0.25 ms higher): about **0.2 ms Mac per section moves from the chrome's call to that section's call**,
the cost of creating one composition. Nothing is saved, because every composition is created before the
entry is revealable anyway (I14: the entry is Pending until every section is composed).

### What it costs the invariants

- **I4b, I14, I12/I13, I6: pass** (24 orders each, all four runs). A lazy section that is not created yet
  is a placeholder with no content root, which is exactly what I14 already treats as Pending.
- **What it adds:** `compositions()` is shorter than the registered sections until the last call, so
  every check that walks `compositions()` for "is the preparation finished" must use `hasPending()` /
  `pendingCount()` (done in the spike's controller; a B2 implementer who reads `compositions` alone gets
  a half-prepared entry that looks complete). A tap between the calls drops the entry and the sections
  that were never created need no disposal (tested: the half-prepared entry's created compositions are
  all disposed, the others never existed). The late section is unchanged (registered, never created).
- **A bug the host tests did not catch:** the first version of `sliceNext` read the removed entry's key
  after `remove`; the JVM's `LinkedHashMap` tolerates it and the guest's JavaScript map throws
  `ConcurrentModificationException` ("the backing map has been modified after this entry was obtained").
  Only the QuickJS profile run found it: **a change to the section controller needs the profile run, not
  only the JVM tests.**
- **Verdict:** not worth it for the skeleton designs; worth keeping as a lever only for a chrome that
  holds widgets and is the largest call. B3's schedule needs no per-section creation.

Reproduce:

```
./gradlew :keliver-compose-gatea-composeui:jvmTest --tests '*B1*'
./gradlew -Pkeliver.guestProfile :keliver-compose-gatea-profile:profileQuickJs \
  "-PprofileArgs=b1sec=1,shells=list11+list-r2+list-r3+list-r4+list-r3-lazy+heavy+heavy-s4+heavy-s4-lazy+heavy-s6+heavy-s6-lazy,warmup=3,iterations=20,label=lst" -PprofileOut=<dir>
```

Run it three times with the shells in another order. Code: `Sections.kt` (`SectionSet`, `B1Env.lazySections`
in `B1Nav.kt`), `B1Shells.kt` (`ListShellSectioned`, `ListFrame`, `ListRow`, the `B1Shell` entries),
`B1Slices.kt`, `QuickJsProfile.kt` (`b1SectionRuns`), `B1Fixture.kt` (`listKind`, `lazySections`),
`B1SectionsTest.kt`.

### What changes for B2

The list kind does not change B2's design; it adds one shape and one open question. **The shape:** the
list's skeleton chrome is the heavy kind's rule applied to a kind whose blocks are rows: sections
declared on the kind, outside composition (requirement 2), with a fixed count (the frame, then
`ceil(11 / 3)` row sections), so `KeliverNavKind(sections = ...)` needs a helper that declares N
sections of a row range, not a hand-written list per row; and B0's `ExtraEntrySection` registry (item
1) must carry about **5 sections per entry** (1 frame + 4 row groups), against the heavy kind's 6,
which is no new demand, while the section node replacing three nodes by one lowers the list's call a
little (3 rows is 28 widgets with three nodes of overhead, 26 with one). **The open question:** the
skeleton's rows are `shellOnly` bars that the data's rows replace, so the list's bind is not "data
fills a stable shell in place" (I4b) but "rows replace the skeleton", of an unknown count, and the
list's rows below the fold are not in the entry at all: the host's rule for sections that are replaced
(not filled) is B2's to decide, and is not measured here (this step's list sections fill in place,
the heavy kind's model). Lazy creation changes nothing in B2's design (it is not recommended), and
the 100 ms rule becomes "at most 30 widgets per section call, 3 rows of the skeleton" in B2's layout
guidance (item 6). (docs/nf5-b2 on #527 was not read for this note, only this document.)

## Not covered

- The A12: the sectioned shells (this document's six-section skeleton included) on the phone; SPEED.md's
  "A12 follow-up (c)", 1 agent-day, now with `b1call`.
- The host's cost of applying N batches in the reveal (the guest's bind is measured: "Bind cost"), and
  the bind's A12 run.
- The list kind's BIND (the rows' data replacing the skeleton rows, "The list kind"), the list's rows
  below the first viewport, a 120-order run of five recomposers, `heavy=2` (varied structure), iOS,
  nested sections, a tap that arrives while a call runs (a call is synchronous; it cannot), a Section
  that appears conditionally (pinned as broken, B2 requirement 4).
- The host's section lookup uses reflection over the widgets (test code).

## What is left (agent-days)

Next steps BEFORE B2, in this order:

- (a) **The bind's cost across the 7 compositions: MEASURED on the Mac, 2026-12-21 ("Bind cost" above)**;
  what is left of it is the host applying N batches in the reveal, with the A12 run of the sectioned shells
  (prepare and bind), 1.5.
- (b) **B0's section node** (item 1 above: `ExtraEntrySection` at extras level 5, the host's registry and
  the rule, the 24-order matrix ported): about 1.5, in or after #517.
- **The list kind's sections and the 11-row skeleton: DONE 2026-12-22 ("The list kind")**; what is left of
  it is the list's bind (rows replacing the skeleton) and the A12 run.
- **The lazy-creation variant: MEASURED 2026-12-22 ("Lazy creation")**: not worth it for the skeleton designs.
- Productizing sections (B2): 7-9, not moved by this step (the B0 addition above is separate).

## How to rerun

```
# the host tests (all orders; about 2 s)
./gradlew :keliver-compose-gatea-composeui:jvmTest --tests '*B1SectionsTest*'
# the cost (one go, 2, 4 and 6 sections; run it three times with the shells in another order)
./gradlew -Pkeliver.guestProfile :keliver-compose-gatea-profile:profileQuickJs \
  "-PprofileArgs=b1sec=1,shells=heavy+heavy-s2+heavy-s4+heavy-s6,warmup=3,iterations=20,label=sec" -PprofileOut=<dir>
# the bind's cost (bound shells and in place; three runs, the shells in another order)
./gradlew -Pkeliver.guestProfile :keliver-compose-gatea-profile:profileQuickJs \
  "-PprofileArgs=b1bind=1,shells=bheavy+bheavy-s2+bheavy-s4+bheavy-s6+pheavy+pheavy-s2+pheavy-s4+pheavy-s6,warmup=3,iterations=20,label=bind" -PprofileOut=<dir>
```

Bind code: `B1BoundShells.kt` (`HeavyDetailShellBound`, `B1BindState`), `B1Slices.kt` (`bindWrite`, a frame clock
per composition), `GuestProfileMain.kt` (`b1bind`, `b1bindstep`), `QuickJsProfile.kt` (`b1BindRuns`).

Code: `Sections.kt`, `B1Nav.kt` (the multi-composition controller), `B1SectionsTest.kt`, `B1Fixture.kt`
(`sectioned`), `B1Host.kt` (`allContentAt`), `B1Shells.kt` (`HeavyDetailShellSectioned`,
`HeavyDetailShellSkeleton`), `B1Slices.kt` (`sliceCall`), `QuickJsProfile.kt` (`b1SectionRuns`).
