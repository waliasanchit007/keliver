# NF5 B2: productizing prepared screens in keliver-nav (design note)

Draft of 2026-12-22. **A design only: no production code, nothing run, no number measured here.** Every
figure below is quoted from a document that measured it, with its source; the A12 figures are the Mac
median times 11.5 (SPEED.md's calibration), estimates until the phone run. The decisions that are the
owner's are in section 9, apart from the rest.

**Read with:** [`SHOW_BEFORE_COMPUTE.md`](../SHOW_BEFORE_COMPUTE.md) (3.2 to 3.5, I4b, I6, I12 to I14, section 9),
[`nf5-b1/README.md`](../nf5-b1/README.md) ("Decisions": the owner's 2026-12-20 rulings),
[`nf5-b1/SPEED.md`](../nf5-b1/SPEED.md), [`nf5-b1/SECTIONS.md`](../nf5-b1/SECTIONS.md) (including "Bind cost",
which is on `feat/nf5-b1-bind-cost` until #520 merges), the spike (`keliver-compose-gatea-composeui/src/b1Guest`:
`B1Nav.kt`, `Sections.kt`, `EntryComposition.kt`, `Wire.kt`; its tests in `src/jvmTest/.../b1/`), B0 as merged
(#517: `Retained.kt`, `ExtraRetainedEntry` properties 3 and 4, `ExtraContentEpoch`), B0b's spec
(SECTIONS.md, "What productizing sections in B2 costs", item 1: `ExtraEntrySection`, extras level 5; its branch is
not visible to this session, so this note is written against the spec) and keliver-nav as it is on main.

## 0. Summary

- **Shape.** A destination that can be prepared is a **kind**: `KeliverNavKind<R, A : R>`, with a typed bound
  route `A`, declared **outside composition**. A kind is either *simple* (one composition, composed in one go,
  its content takes `A?`) or *sectioned* (a **skeleton** that places `Slot(section)` and nothing else, plus
  `KeliverNavSection<A>` values declared on the kind, each content lambda taking `A?`). `null` is the
  shell. A section lambda is declared on the kind, so it cannot capture the skeleton's locals: SECTIONS.md's
  route rule holds by what the API can express, not by a lint (section 1.3).
- **Controller.** One `KindEntry` per prepared kind owns **N + 1 compositions** (the skeleton's, one per
  section), each with its own `Recomposer`, held-effect dispatcher and frame clock; they share the entry's
  `route` and `epoch` snapshot state. Sections' compositions are created at their own preparation call (lazy);
  bind and park are single snapshot writes; disposal is all-or-nothing (section 2).
- **Scheduling.** Preparation is a list of **calls**, known before the first runs (the kind declares its
  sections): the entry start, the skeleton, then one call per section, each at most 100 ms of A12 guest work
  (provisional), **one call per frame**, started only when a `PreparationGate` says so. B2 ships the calls,
  the driver and the gate interface; B3 supplies the policy behind the gate (idle, touch-down pause)
  (section 3).
- **Two rules that change what SECTIONS.md tested** (section 4): (a) held effects are released **after the
  bind's recomposition has applied**, not in the click's task, which dissolves the review's objection to the
  route-keyed-effect rule at its root; (b) a skeleton that places a section late is a debug error and a
  tolerated, counted case in release.
- **Wire** (section 5): the guest sends what B0 already defines (entry `state` and `epoch`, the
  `ExtraContentEpoch` root) plus B0b's `ExtraEntrySection` per section, **its `contentEpoch` written by the
  section's own composition in the same batch as the section's content** (a question for B0b, 5.2).
- **Cost** (section 8): my bottom-up reading is **about 13 agent-days** in eight slices (S3 optional, +1), against the plan's 6
  for B2 and SPEED.md's 7 to 9 for productizing sections, which are not additive (they overlap on the
  sub-composition controller, which B1 already built). B0b (1.5) is separate and **blocks S2**.
- **Needs the owner** (section 9): eleven questions. The ones that move the schedule or the contract:
  Q3 (the heavy kind's bar), Q9 (when the spike leaves gatea) and Q11 (13 days against 6).

## 1. The public API

### 1.1 What the owner decided, and what this design takes from it

From README, "Decisions" (2026-12-20): the preparation limit is a provisional **100 ms of guest work per call on
the A12**; the **simple kind is composed in one go**; the **heavy and list kinds are cut into sections at the
screen's own blocks**, each at most 100 ms; **a kind that cannot be cut under 100 ms is not prepared** and
opens the ordinary way; preparation **pauses at touch-down**. From SECTIONS.md: with I14 holding, **the skeleton
(the entry's own composition) holds layout and placeholders only**, because a chrome with 30 fixed widgets costs
107 (112) ms on the A12; **six sections with a skeleton chrome** is the best measured design (largest call 66 ms
(p90 70)); and item 2: **sections are declared on the kind, outside composition, with a typed route**.

### 1.2 The declarations

```kotlin
sealed interface Route {
  data object Orders : Route
  data class Detail(val id: Long) : Route          // the kind's bound route: no DetailShell value
}

// A sectioned kind (heavy, list). Sections are plain values, declared outside any composition.
private val Summary = KeliverNavSection<Route.Detail>("summary") { route ->        // route: Route.Detail?
  SummaryCard(order = route?.let { rememberOrder(it.id) })                         // null = the shell
}
private val Lines = KeliverNavSection<Route.Detail>("lines") { route -> LineItems(route?.id) }
private val Actions = KeliverNavSection<Route.Detail>("actions") { route -> PayBar(route?.id) }

val DetailKind = KeliverNavKind.sectioned<Route, Route.Detail>(
  id = "detail",
  match = { it as? Route.Detail },                  // typed extractor: which routes are this kind
  sections = listOf(Summary, Lines, Actions),       // N is known before anything is composed
  paneTitle = { "Order" },                          // announced at the bind (3.2)
  dataArrives = DataArrives.Fetch,                  // checked by assertDataArrival (decision 7)
  samples = listOf(Route.Detail(1), Route.Detail(2)),
) {                                                 // the skeleton: a KindSkeletonScope, no route
  Column(Modifier.fillMaxSize()) {
    Slot(Summary)
    Slot(Lines, Modifier.weight(1f))
    Slot(Actions)
  }
}

// A simple kind: one composition, one go.
val ProfileKind = KeliverNavKind.simple<Route, Route.Profile>(id = "profile", match = { it as? Route.Profile }, …) { route ->
  ProfileScreen(route?.userId)
}

// At the host:
KeliverNavHost(controller, kinds = KeliverNavKinds(DetailKind, ProfileKind)) { route ->
  when (route) {
    Route.Orders -> OrdersScreen(onOpen = { controller.navigate(Route.Detail(it)) })   // synchronous
    is Route.Detail -> DetailKind.Destination(route)      // see 1.4: reached only without a retained container
    is Route.Profile -> ProfileKind.Destination(route)
  }
}
// On the list, once its data is there (B3 decides when it runs):
KeliverNavPrepare(controller, DetailKind)
```

The public surface, in ten lines:

1. `KeliverNavKind.simple<R, A>(id, match, paneTitle, dataArrives, samples, revealable, content: @Composable (A?) -> Unit)`
2. `KeliverNavKind.sectioned<R, A>(id, match, sections, paneTitle, dataArrives, samples, revealable, skeleton: @Composable KindSkeletonScope.() -> Unit)`
3. `KeliverNavSection<A>(name, content: @Composable (route: A?) -> Unit)`
4. `KindSkeletonScope.Slot(section, modifier)` (the only way a section reaches the screen)
5. `KeliverNavKinds(vararg kinds)`, passed to `KeliverNavHost(controller, kinds = …)` (default: none, today's behaviour)
6. `KeliverNavKind.Destination(route)` (the inline path, 1.4)
7. `KeliverNavPrepare(controller, kind)`, `controller.discard(kind)`
8. `KeliverNavPreparationGate` and `controller.preparationGate` (B3's hook, 3.4)
9. `rememberPerVisit {}`, `rememberSaveablePerVisit {}`, `rememberPerVisitLazyListState()` and the per-visit show counts (3.3 of the plan)
10. `KeliverNavListener.parked(kind)`, `.disposed(kind, leaked)`, `.prepareCall(kind, index, ms)`, `.preparedDropped(kind, reason)`

Nothing in it names a schema type: keliver-nav stays schema-free (section 5.4 says where the stock frame lives).

### 1.3 The route rule, enforced by shape

SECTIONS.md found that a section lambda capturing the enclosing composition's `id` is **not** frozen: Compose
updates it in place when the chrome recomposes, but until it has, the section's composition runs the old
lambda under the new epoch (`aSectionLambdaCapturingTheChromesIdClaimsTheNewEpochWithOldData`). The API makes
that program unwritable:

- A `KeliverNavSection<A>` is constructed **outside** the skeleton, so it is not nested in the skeleton's
  composition and has no skeleton local in scope. What it sees of the entry is its `route: A?` parameter.
- `Slot(section)` takes no arguments but a `Modifier`. Nothing flows from the skeleton to a section.
- The skeleton lambda has **no route parameter** (a skeleton cannot show data), so the one place that could
  hold a bind-dependent value cannot read one. Its only bind-dependent read is the epoch marker, which keliver-nav
  writes itself.
- The section's composition reads `entry.route` and `entry.epoch` **in one composition pass** (they are written
  in one snapshot at the bind), then writes its content under that epoch (section 5.2). It cannot compose
  "new epoch, old data": both come from the same read. (SECTIONS.md's defect read the epoch from the entry and
  the data from a captured lambda.)
- A section lambda **can** still capture things that never change at a bind (a repository, a `val` constant).
  That is the declaration-time capture the rule allows.

**What the shape does not cover:** a skeleton that reads some *other* state and so recomposes (and could
place a slot conditionally), and effect-keying mistakes. Section 4.2 and 4.3 handle both with runtime
checks, not with a promise.

### 1.4 Before and after

**Before** (today, `keliver-nav` on main; and 3.4's table with its `DetailShell` value). A destination is a
route-equality match; an entry is composed from scratch at the tap, or by NF3's touch-down `prepare(route)`:

```kotlin
KeliverNavHost(controller) { route ->
  when (route) {
    Route.Orders -> OrdersScreen(…)
    is Route.Detail -> DetailScreen(route.id)      // composed at the tap: G ≈ the whole composition
  }
}
@Composable fun DetailScreen(id: Long) { /* 99 widgets, one composition, one call */ }
```

**After.** The screen's blocks become sections, the `when` branch becomes `DetailKind.Destination(route)`, and
`DetailScreen`'s body is cut where its blocks already are. What an author writes is one more declaration and
`null`-aware content; what they do **not** write is a `DetailShell` route, a one-call-site rule, or a
`LaunchedEffect` keyed so the unbound key is harmless (4.2 explains why they no longer need to).

**Two paths, one declaration.** With a retained container (`retainedContainer@2`), `KeliverNavHost` handles
kind routes **before** it calls the content lambda: it emits the kind's entry itself (2.1). Without one (an
older host, the browser editor on wasmJs, a test without kinds), the kind is not prepared, and the content
lambda is called, so `Destination(route)` runs: it composes the skeleton with every `Slot` composing
`section.content(route)` **inline in one composition**, and a simple kind composes `content(route)`. Same author code, no
extras emitted, no mismatch on old hosts (I8). The inline path is the **degenerate path**: it has no held
effects and no shell. The keliver-nav tests run it on every kind (section 7, T9).

### 1.5 Deviations from SHOW_BEFORE_COMPUTE 3.4's text (for the rewrite in B2)

| 3.4 says | This design | Why |
|---|---|---|
| `KeliverNavKind(id, unbound, revealable, …)` and `Route.DetailShell` in the route type | `KeliverNavKind<R, A : R>(match, …)`, no `unbound` value, section and content lambdas take `A?` | the stack never holds the shell: only the entry's route state does; `A?` makes the one-call-site rule (the shell and the bound screen are the same composable) the only thing expressible. Q1 |
| `KeliverNavKinds<R>(kindOf: (R) -> KeliverNavKind?)` given to the controller | `KeliverNavKinds(vararg kinds)` given to `KeliverNavHost`; each kind owns `match` | the registry is per host (nested hosts differ); a function that returns a kind and a kind that matches are the same information |
| "Bind: held effects are released" (3.3's table) | released **after the entry's bind recomposition applies** (4.2) | fixes the route-keyed-effect objection at its root |
| one `ExtraContentEpoch` root per entry (B0) | plus one `ExtraEntrySection` per section, each carrying its own `contentEpoch` (B0b) | I14 with N compositions |

## 2. The entry controller

### 2.1 What owns what

```
KeliverNavController<R>
 ├─ stack: List<NavEntry<R>>                 (today; route and epoch become snapshot state, 3.4)
 ├─ kindEntries: Map<Kind, KindEntry>        (at most one per kind, at most maxPreparedKinds = 2 kinds)
 └─ scheduler: PreparationScheduler          (3.1)

KindEntry<R, A>                              (a NavEntry whose composition is split)
 ├─ route: A?   by mutableStateOf            (null = shell)       ┐ written in ONE snapshot
 ├─ epoch: Int  by mutableIntStateOf                              ┘ at prepare, bind, park
 ├─ phase: Planned | Composing(k of N) | Prepared | Bound | Parked(pending) | Disposed
 ├─ main-composition node                    (a SubcomposedEntry the main composition emits; its key carries state and epoch)
 ├─ skeleton: EntryComposition               (holds layout, Slot placeholders, the ExtraContentEpoch root)
 └─ sections: List<EntryComposition?>        (index = declaration order; null until that section's call runs)
```

`EntryComposition` is the spike's: its own `Recomposer` on a `HeldDispatcher`, a `PausableComposition`, and an
`EntryApplier` that moves the main composition's Redwood applier down to the entry's node (one applier fed by
several recomposers). It productizes **unchanged** (it passed B1's 43 and SECTIONS' 15 tests), with the one
addition in 4.2 (the dispatcher classifies starts) and the paced clock of 3.3 (optional).

A **simple** kind is a `KindEntry` with `sections = []` and the content lambda in the skeleton's place: one
composition, which is the B1 spike's entry exactly.

### 2.2 Lazy creation

The spike created every section's `EntryComposition` when the skeleton was applied (a `SideEffect` in
`Section`). SECTIONS.md item 5 asks for lazy creation, measured at about 0.4 ms Mac (about 5 ms A12) moved
out of the skeleton's call. Because sections are declared on the kind, the controller knows N before anything
runs and creates each composition **in that section's own call**:

1. **Call C0, the entry start:** the main composition emits the entry's `SubcomposedEntry` node (1.2 to 1.5 ms
   Mac, paid once).
2. **Call C1, the skeleton:** `EntryComposition(skeleton)` is created and composed (paused or one go) and
   applied. Each `Slot(section)` emits an `ExtraEntrySection` placeholder, `contentEpoch` unset, and
   **records** `(index, node, locals)` in the entry. No section composition exists yet.
3. **Calls C2 to C(N+1), one per section:** create the section's `EntryComposition` on its recorded node,
   compose and apply it. This call also writes the section's `contentEpoch` (5.2).

Preparation is complete when every declared section has been applied (**not** when the skeleton has: the host's
rule holds the entry `Pending` until then, B0b). A section a skeleton failed to place by C1's apply is the
late-section case (4.1).

### 2.3 Bind, park, unpark, disposal

- **Bind** (`navigate(route)` to a kind's route; `ready` = the kind's entry is `Prepared` and complete and its
  park, if it was parked, has composed: B1's `bindOnlyComposedParks`, owner ruling 2 of 2026-12-05):
  *one* `Snapshot.withMutableSnapshot { route = a; epoch++; visitShows = 0 }`, the entry moves to the top of the
  stack (the container's existing reorder), and **each composition's held effects are armed to release after
  its own bind recomposition applies** (4.2). The click's task does no composition work of its own.
  An entry still being prepared is **dropped** (every one of its compositions disposed) and the route is
  composed fresh, in one go, held effects released at once: B1's "tap during a slice" rule, which SECTIONS
  showed holds for all 24 orders.
- **Park** (pop, or the host's back to an entry below): `route = null; epoch++`, all dispatchers **hold**, in
  one snapshot, in the pop's task. The entry joins the prepared set unless its kind already has an entry
  there (then it is disposed). The **park check** runs when *every* composition (skeleton and each section)
  has composed the park, over all their coroutines; 4.2 says what it counts.
- **Unpark** is a bind of a parked entry; there is no separate operation.
- **Disposal** (memory trim, tap during preparation, leak at the park, a second entry of a kind, the
  controller leaving composition): sections first, then the skeleton, each `EntryComposition.dispose()`
  (paused composition cancelled, composition disposed, recomposer cancelled, loop cancelled, effect job
  cancelled). `EntryApplier.clear()` stays a no-op: the entry's removal from the container removes its subtree
  on both sides, so no composition's disposal can emit a removal for a node the container already removed.
- **State and locals.** Composition locals reach every composition through `currentCompositionLocalContext`
  at the entry (B1, 3.7), so `LocalKeliverNavEntry`, the lifecycle and `LocalKeliverNavEntryShows` states are
  the same objects in every section. **Each composition provides its own `SaveableStateHolder` key**
  (`"<entryId>/<section name>"`): two compositions' `rememberSaveable` keys derive from their positions in
  their own composition, so without a key of their own they would collide in the one registry (a new rule; not
  exercised by the spike).
- **Bounded by the kind's declaration.** At most 2 kinds are prepared; a sectioned kind of six sections holds
  eight compositions' recomposers. Memory per prepared entry is unmeasured (Q8).

## 3. Scheduling

### 3.1 The calls, and the call budget

A kind's preparation plan is `[C0 start, C1 skeleton, C2…C(N+1) sections]` for a sectioned kind, `[C0, C1]`
for a simple one (C1 is the whole screen). Measured, six sections with a skeleton chrome (SECTIONS.md): the
skeleton 4.38 ms Mac (about 50 ms A12), header, amount and chips 3.91 (45), four blocks 5.71 to 5.73 (66), actions and footer 3.48 (40); the
**largest call 66 ms (p90 70)**, total 36.00 ms Mac (+26 to +32% against one go) over **8 calls, at least 8
frames, about 130 ms of wall time on an idle phone**. A call is `slice` (compose and apply) plus `emit` (that
call's batch).

**How the 100 ms is held.** It is a *declared* property of the kind (sections cut at its blocks), checked, not
a promise:

- *In CI:* a generated `assertCallBudget(kind)` counts the protocol nodes each call creates (from the guest's
  batches), against `KeliverNavPreparation.MAX_NODES_PER_CALL`, **provisional 35** (SECTIONS.md: 100 ms on
  the A12 is about 8.7 ms Mac, so 30 to 35 widgets including the section's own overhead). A count is
  deterministic on any machine; a wall-time threshold is not. The constant is revisited with the A12 follow-up
  (c). A kind that fails the test is a kind that "cannot be cut under 100 ms": its tests fail and, in release, it is not prepared.
- *In release:* each call is timed on the guest's clock (a millisecond resolution, so a coarse check). A call
  measured over **2 × the limit** (the A12 slowness the Mac count cannot see) marks the kind `tooSlow` for the session:
  no further preparation of it, it opens the ordinary way, counted by `nav.prepareTooSlow(kind)`. That is the
  owner's fallback rule applied at run time. (Q6 asks whether this runtime fallback is wanted.)

### 3.2 One call per frame

The **driver** is a loop in the main composition: each frame it asks the gate and, if allowed, runs *the next
call of the entry being prepared* inside that frame's callback, so the call's batch leaves with that frame.
One call per frame, never two, **even when a frame has time left**: the limit is on a tap's wait for the
guest thread, not on total work (SPEED.md: the limit is "a tap delay, not a total"). A tap arrives between
calls, because a call is synchronous on the guest thread, so the tap waits at most one call.

**A tap during a preparation** (it is likelier now, 8 calls): the entry is dropped and the route composed
fresh, in one go, with the sections' overhead: **35.5 ms Mac (408 ms A12)** against 28.6 for a plain heavy
detail. That is the cost B3's policy should weigh (prepare a kind only when its preparation is likely to finish
before a tap); B2 reports it (`nav.preparedDropped(kind, reason = Tap)`).

### 3.3 The bind: across frames, or filled in place

Measured (SECTIONS.md, "Bind cost", heavy detail, 99 values; Mac median, A12 estimate in brackets):

| Bind design (heavy) | All recomposers in one frame | Largest call if split per composition |
|---|---|---|
| Bound shell (a bar becomes a Text), one go | 21.0 ms Mac (**241 ms**) | 227 ms |
| …, 6 sections | 21.8 (**250 ms**) | **49 ms** (total 265 ms, 8 calls) |
| **In place** (every value a Text from the start; the bind only sets properties), one go | 6.9 (**79 ms**) | 71 ms |
| …, 6 sections | 10.0 (**115 ms**) | **20 ms** |

What the table settles:

1. **Nothing about sections makes the heavy bind small.** The cost is the data's nodes (99 values, 35 KB of
   changes), 73% of the preparation itself. Sections bound the largest *call*, not the total.
2. **The in-place fill is about 3x cheaper** (6.9 against 21.0 ms Mac) and removes the node churn. It costs the
   author a loading look that is not "a bar that becomes a Text" (a background on the Text, say). It is the
   one lever that changes the total.
3. **Which of these the bind uses is the kind's data, not the scheduler's choice.** For a `Fetch` kind the
   *bind* carries only what the arguments carry (a title, the pane title, an id): small. The data's arrival
   is an ordinary recomposition of each section after the load, **not gated by I14** (I14 gates the route's
   epoch, not later data). For an `Arguments` kind the data is in the route and the bind is the 241-250 ms
   case. The 99-value bench is the `Arguments` worst case.

**The two schedules B2 provides** (the entry controller takes a `BindSchedule`):

- **`AllAtOnce`** (default): the bind's snapshot write wakes every recomposer; they all run in the next guest
  frame (the guest's frame clock broadcasts), one batch. Simple, no pacing. For a kind whose bind is small
  (a `Fetch` kind with a skeleton and a title) and for the simple kind.
- **`PerFrame`** (**behind a flag, built only if the A12 follow-up needs it**, slice S3): each composition has
  a **paced frame clock** (a `MonotonicFrameClock` wrapper that delivers a tick only when the scheduler grants
  that composition one) and the scheduler grants **one composition per frame**: the main composition and the
  skeleton first, then the sections in order. I14 holds the reveal (or the non-revealing path's list) until the
  last section is at the new epoch, so the user sees the inert shell for the extra frames. Tap to live is the
  split total (265 ms A12 for the heavy `Arguments` case) plus at least seven frame gaps, **not** less than
  the one-frame 250 ms, in exchange for a frame budget per call.

**The tap's own call.** With `AllAtOnce`, the tap's task does the snapshot write, `hold`/arm bookkeeping and
the main composition's step (which publishes `(state, epoch)`): the skeleton's bind is the epoch marker only
(the skeleton has no route, 1.3), which SECTIONS measured at **20 ms on the A12 with six sections (write +
main + skeleton), 5 ms for the skeleton** (against 235 ms for one go). That is **a bound on that call, not G**
(SECTIONS.md's correction): G, the guest's time from the click until all content is composed, is the whole
bind. The kind's own bind cost is what the bind's `assertBindChurn(kind)` (section 7) counts: nodes created
and removed per section at the bind, against the same `MAX_NODES_PER_CALL`, so a section that churns 99 nodes
at the bind fails its tests and the author is steered to the in-place fill.

**What B2 recommends** (Q3, Q4): ship `AllAtOnce` plus the in-place rule and the churn test; build `PerFrame`
only if the A12 run shows a real shell's bind over the limit with the in-place fill.

### 3.4 The touch-down pause: what B2 exposes, what B3 adds

The owner's (iii): after the host's press signal no new preparation work starts; a tap fires on finger-up,
usually 50 to 150 ms later, so a running call mostly finishes first. A call cannot be interrupted (one
thread), so "pause" means **no call is *started***.

**B2 exposes:**

```kotlin
public interface KeliverNavPreparationGate {
  /** Asked before EVERY call, never during one. False: this frame runs no call. */
  public fun maySpendCall(kind: KeliverNavKind<*, *>, callIndex: Int): Boolean
}
// controller.preparationGate (default: always true), controller.pendingCalls, controller.discard(kind),
// controller.discardAll(reason), and the listener's prepareCall / preparedDropped / prepareTooSlow records.
```

and the driver of 3.2, the call plan, the tap-during-preparation drop and the memory-trim disposal. The
default gate is "always open", so **B2 on its own prepares as soon as `KeliverNavPrepare` is composed** (what
the tests and a dev build want); nothing ships on by default until B3's policy exists.

**B3 adds:** the host's signals ("user input active", "memory pressure": host work, templates), the idle
detector (`KeliverNavIdle(quietMillis = 300)`, decision 16), a gate implementation that is closed from the
`down` event until an `up` plus the quiet period, the order in which kinds are prepared, the discard on
memory pressure and in the background, and "no new section starts after a press" as its test (a fake clock and
fake signals). B3 touches no code in the entry controller: the seam is the gate and `discardAll`.

## 4. The rules SECTIONS.md left to B2

### 4.1 The late-appearing section

SECTIONS.md (pinned broken): a `Section` first appearing after the bind is registered paused (the entry was
first composed as `Prepared`) and nothing ever slices it, so the entry stays `Pending` for the rest of the visit
and, on the non-revealing path, the list stays drawn under the live screen.

**The design closes it in three layers:**

1. **By declaration.** The kind lists its sections, so the controller has N from the start, and `Slot(section)`
   is the only emitter. A section is *declared* whether or not the skeleton places it.
2. **Check at the skeleton's first apply.** Every declared section must have been placed. A missing one
   is a **debug error** (a named failure: "section `lines` of kind `detail` was not placed by the skeleton's
   first composition") and, in release, makes the kind **unpreparable**: the entry is disposed, the kind opens
   the ordinary way, `nav.preparedDropped(kind, SkeletonIncomplete)`. A slot placed **twice** is a
   debug error too (one section, one node).
3. **If a placeholder nevertheless appears later** (the skeleton recomposed and now places a slot it did not
   place before): **debug error**; in release the section composes **at once** (B1's non-prepared branch,
   `setContentNow`) and its placeholder is emitted with `contentEpoch =` the entry's current epoch, so the live
   entry does not drop to `Pending` and expose the list. The section is empty for the frame it takes to compose
   and fills in place. This is the one place a section's `contentEpoch` is *not* "composed for"; it is tolerated
   because an empty area shows no wrong data (I14's concern), and it is counted (`nav.lateSection`). Q6 gives
   the stricter option.

**Skeleton recomposition guard** (the cheap detector for 2 and 3): the skeleton's `changeCount` is expected to
rise only at a bind or a park (the epoch marker); a debug counter, the spike's
`preparedRecompositions()`, names any other rise "the skeleton read state". Hard rule for authors, enforced
in debug: **the skeleton reads nothing**.

### 4.2 Route-keyed effects, the park check, and when held effects release

**The finding** (`findingAKeyedEffectRelaunchedHeldAtThePark`): an effect keyed on the route and composed for
the unbound key (`LaunchedEffect(route)`) relaunches at the park into the held dispatcher. Its coroutine has
not run a line but is active, so the park check counts it alive and **disposes the parked entry**: the fast back
is lost for the usual detail screen. **The first idea**, counting only *started* coroutines, has the review's
objection: the held, unstarted effect starts at the **next bind**, in the click's task, *before* the
recomposition for the new key cancels it, so the unbound key's load runs once, for `null`.

**The root of the objection is the release time, not the count.** In B1 the bind releases every held
dispatcher **in the click's own task**, which is before any composition has seen the new key. Therefore:

> **Rule R-release.** At a bind, a composition's held dispatcher is released **after that composition's bind
> recomposition has applied** (a `SideEffect` in the composition's root, which reads `entry.epoch` and so
> recomposes at the bind, arms the release; the dispatcher releases from it). At a park the dispatcher holds
> **in the pop's task**, as before.

Consequences, each a test (section 7):

- An effect composed for the unbound key is **abandoned** by the bind recomposition (its key changed, so
  Compose forgets it and cancels its job) *before* the release; its queued start is cancelled and never runs.
  **The unbound key's block never runs**, at the first bind and at every later one. The objection does not
  arise.
- The new key's effect is launched by that same recomposition into the still-held queue, and starts at the
  release a moment later. Cost: the load starts after the bind's frame instead of in the click's task: **one
  guest frame later (about 16 ms)**, and, with `PerFrame`, up to N frames later for later sections. A fresh
  open composes first and loads after, so no load starts later than a fresh open's (3.3's promise holds).
  (Q2 asks the owner to accept this, since it edits 3.3's table.)
- An effect with a **constant key** composed fresh at the park, that stays composed through the next bind
  (`if (loading) LaunchedEffect(Unit) { … }`), starts at the release in the next visit: right, because it is
  work that belongs to the loading UI.

**The park check then counts only coroutines that have started.** `HeldDispatcher` classifies a dispatched
block as a *start* (the first dispatch observed for a `Job`) or a *resumption*, and keeps the `Job`s whose
first block has not yet run. The check is `active jobs − unstarted jobs`. A coroutine started UNDISPATCHED is
never in the unstarted set and so counts, correctly. Started and still active at the park means *the visit
leaked*: the entry is disposed, `nav.disposed(kind, leaked)`, and a debug build names the kind and the number.

**What stays in the author's rules.** (a) Work that needs the item: `route?.let { LaunchedEffect(it) { … } }`;
(b) an effect that outlives the visit (a `LaunchedEffect(Unit)` collecting a flow) fails the park check as
documented; (c) **a loading UI that runs a guest-side animation** (`rememberInfiniteTransition` is a
`LaunchedEffect`) started at the bind and still running when the user pops before the data arrives **is a
started coroutine at the park**, so the entry is disposed: the fast back is lost for a pop before the data
arrives. Q5 asks how to handle it; the recommendation is a rule (the loading UI's indicator is a host-side
widget, not a guest effect), recorded in the docs rewrite.

### 4.3 The frozen-lambda window

SECTIONS.md's window: a section's composition, stepped before the skeleton's, claims the new epoch while its
content lambda still closes over the old data; the host's rule could not see it. With sections on the kind:

- The section lambda is **static** (declared outside composition, capturing no skeleton local), so Compose
  has nothing to update when the skeleton recomposes. There is no lambda that is "updated in place later".
- The section reads route and epoch **together** from the entry state, written in one snapshot (1.3). The
  window in which the epoch is new and the data old does not exist.
- B1's other stale-lambda finding (a `Modifier.clickable { pay(id) }` skipped when only a capture changed) is
  fixed on main (`ModifierEventElement` compares its lambda, owner ruling 3). Inside a section the capture is
  the `route` parameter, which changes at the bind, and the fixed element refreshes the handler.
- Under I14 no event from a `Pending` entry can reach a section in the window anyway (the entry is not drawn
  or hit-tested). The only remaining exposure is B1's coalesced park, handled by R-bindOnlyComposedParks (2.3).

**Test** (T4): the negative case of `aSectionLambdaCapturingTheChromesIdClaimsTheNewEpochWithOldData` is
*not expressible* in the new API, so the test is its positive form: the same fixture written as a kind, all
24 orders of the recomposers, no frame in which a section shows the old data under the new epoch.

## 5. The wire

### 5.1 What the guest sends

| What | Where | Source |
|---|---|---|
| Each entry's `state` (Shown, Retained, Prepared) and `epoch` | `ExtraRetainedEntry` props 3 and 4 | B0 (#517), tag unchanged |
| The entry's content root `ExtraContentEpoch(epoch)`, its only direct root | the skeleton's root | B0 (tag 509) |
| One `ExtraEntrySection` per `Slot`, with `contentEpoch`, its content in its children slot | the skeleton's layout | **B0b** (extras level 5) |
| `backHandled`, `onBack(entryId)` | `ExtraRetained` (today) | unchanged |
| The reveal's answers and acks | the container (B4's schema) | B4; the **guest engine** is B2 (S6, 8.2) |

The container's child order is today's: prepared and parked entries first, then the stack, the shown entry
last (the bind moves an entry to the top, the existing reorder). An entry's `(state, epoch)` is published by
the **main** composition; its content by the skeleton's and the sections' compositions, in any order (I14,
tested). With `AllAtOnce` they share one batch per frame; with `PerFrame` they arrive in separate batches.

### 5.2 Section epochs, and one contract question for B0b

SECTIONS.md item 1 gives `ExtraEntrySection` **one `Int` property, `contentEpoch`, one children slot**, and the
host rule `effective()` = `Pending` unless `contentEpoch` and every registered section's `contentEpoch` equal
`epoch`, with an unset section (0) holding the entry `Pending`.

The spec does not say **who writes `contentEpoch`**, and it matters: the placeholder node is emitted by the
*skeleton's* composition, but the content belongs to the *section's* composition, whose root is that node and
which cannot `set` a property of its own root through ordinary composition. Two ways:

- **(a) The skeleton writes it** from a state the section updates. The epoch then reaches the host through the
  skeleton's recomposition, in a batch **after** the section's content, and the skeleton recomposes once per
  section per bind. It works for I14 (the host just waits), but it couples the skeleton to its sections and
  makes the skeleton read state (breaks 4.1's guard).
- **(b) The section's own composition writes it**, through its applier: `EntryApplier` already moves down to
  the section's node in `onBeginChanges`; one more call there sets `contentEpoch` on that node's widget (the
  generated setter with `recordChanged()`, the same call `SubcomposedEntry` makes for `key`). The epoch and
  the section's content then **leave in the same batch, atomically per section**: the host can never see
  "epoch new, content not yet", and the skeleton recomposes once per bind (its own marker).

**This note assumes (b)** (Q8 asks B0b's owner to confirm it, because B0b's wire is the contract). With (b),
B0b's node count per section is one (the spike's three), the host's `onAttach` registry is unchanged, and the
section call C(k+2) is self-contained.

### 5.3 Old hosts, old bundles, and the feature name

- **New bundle on an old host (no `retainedContainer@2`):** keliver-nav does not take the kinds' entry path
  (1.4): it calls the content lambda, `Destination(route)` composes inline, and no extras are emitted. A host that declares
  `retainedContainer@2` renders `ExtraEntrySection`, **if B0b lands before the lock's reset (level 5 is
  final before any host ships `@2`)**, which SECTIONS.md says is the plan. If it does not, a host at level 4
  would crash on the unknown widget (D2), and a **separate feature**, `keliver.nav.entrySections@1`
  (requiring `@2`), is needed and keliver-nav checks both. Recommendation (Q9): fold sections into `@2`.
- **Old bundle on a new host:** a guest that declares no states keeps the container's order rule (B0). A bundle built
  before kinds is unchanged: `KeliverNavHost` with no `kinds` argument behaves as today.
- **`reveal@1`** is B4's: keliver-nav emits `revealsPrepared` only when the host declares it (3.2). B2 changes nothing there.

### 5.4 Where the stock frame lives

keliver-nav "knows no widgets": the frames come from code that knows its schema (`KeliverNavDefaults`; today
the prototype's is the sample's `RetainedStack.kt`). The kind entry needs two schema-specific emissions the spike
did in gatea's generated code: the entry node whose content another composition supplies (`SubcomposedEntry`) and
the content slot (`EntryChildren`), plus `ExtraContentEpoch` and `ExtraEntrySection`. B2 therefore **extends
`KeliverNavHostFrame`** with the kind hooks (`KindEntry(...)`, `Section(...)`, the epoch marker, an
`onNode` callback), and ships **one stock implementation for the core schema in a new small guest module**
(proposed `keliver-nav-core-frame`: depends on keliver-nav and `keliver-compose-core-compose`; apps and
templates stop copying `RetainedStack.kt`). Q10.

## 6. Moving the spike out of gatea (what MS4-40 waits on)

`b1Guest` is compiled by path from three places (`keliver-compose-gatea-composeui`'s jvmTest,
`keliver-compose-gatea-profile`'s jsMain, and `sample/threeway-guest`'s jsMain) and uses gatea's generated
`ExtraRetained*` and widget factories.

| Spike | Goes to | When |
|---|---|---|
| `EntryComposition`, `HeldDispatcher`, `TaskQueue`, `EntryApplier` (`EntryComposition.kt`) | keliver-nav, `internal` (`dev.keliver.nav.entry`); `TaskQueue` to keliver-nav's test fixtures | S1 |
| `SubcomposedEntry`, `EntryChildren`, the entry key encoding (`Wire.kt`) | the frame's kind hooks and the stock core frame (5.4); `Wire.kt`'s in-band keys and control entry **die** (B0 and B4 have real properties) | S1, S6 |
| `B1Nav`, `B1NavEntry`, `B1Kind` | `KindEntry` and the controller (2.1), per section 1's API | S1, S2 |
| `Sections.kt` (`SectionSet`, `Section`, `SectionHost`) | `KindEntry`'s section list and the skeleton scope's `Slot` | S2 |
| The reveal guest half (`reveal`, `cancelReveal`, `revealLive`, `answerFor`, `RevealRecord`) | `KeliverNavReveal` behind a `RevealChannel` interface | S6 |
| `B1Host.kt` (the test host emulating the container, reflection `childrenOf`) | **replaced by** B0's real container (`core-composeui` `Retained.kt`, `RetainedEntryStatesTest`); the reveal states in it stay a test double until B4 | S2, S6 |
| `B1Fixture`, `B1Guest`, the 58 tests | section 7's table | S2 to S6 |
| `B1Slices.kt`, `QuickJsProfile.kt`'s `b1Runs`/`b1SectionRuns`/`b1BindRuns`, `B1Shells.kt`, `B1BoundShells.kt`, `B1Variants.kt` | the guest profile, **retargeted to keliver-nav's internals and the core schema**; the shells rewritten as kinds | S7 |
| `B1Kit.kt` (threeway-guest), `B1ShellsKit.kt` (host-android), `analyse.sh`, `run.sh` | the sample's kit on the core schema; the A12 run sheet is rewritten with it | S7 |

**What MS4-40 (and MS4-08 and C2 behind it) really needs** is that nothing under `keliver-compose-gatea-*` is
referenced by NF5 code. That does **not** require the whole of B2: S7 is a *retarget* of the bench and its
tests to the core schema (which already has `ExtraRetainedEntry` with `state` and `epoch` and `ExtraContentEpoch`),
which can be done on the spike's own code before S1 for about **1 day** (a throwaway move) or after S2 for
about the same cost but no throwaway. Q9.

## 7. The test plan: the invariants over the real protocol

**Principle.** The spike's host is test code emulating a container (and reading widget trees by reflection).
B2's tests run the guest (keliver-nav on the real Compose runtime, the real guest protocol and JSON) against
**B0's real container** (`core-composeui` `Retained.kt`) with B0b's section registry, so what is proved is what
ships. They live in `keliver-nav`'s `jvmTest` with a test-only dependency on `keliver-compose-core-composeui`
(to be verified: that module must not depend on keliver-nav, so no cycle). The reveal's *host* states
(`Revealed`, `Binding`, `Cancelled`, the limits, the back holder) are B4's, so **I12 and I13 stay in B4's host
tests**; B2 ports their *guest* half.

| # | What | Spike source | Port, and what changes |
|---|---|---|---|
| T1 | I6 inert prepared; effects start at the release; cancelled at a drop; per-section queues | `B1EntryLifecycleTest` (7), `B1SubcompositionTest` (7), `B1SectionsTest` I6 | unit, in keliver-nav; **adds R-release**: the release follows the bind recomposition |
| T2 | I14, both orders, then **all (N+2)! orders** of the main, skeleton and N section clocks, revealing and non-revealing; one section lagging; **a section's epoch and content in one batch** | `B1EpochRuleTest` (6), `B1SectionsTest` (13) | against the real container; the sections' ordering comes from B0b's `ExtraEntrySection` registry, no reflection |
| T3 | I4b: node identity and place stay through bind and each data arrival; `assertShellLayoutStable` | `B1SectionsTest`, the generated tests of 3.4 | the generated test per kind (S5) on the real Compose UI host, 2 sizes × 2 font scales |
| T4 | the route rule: no frame where a section shows the old data under the new epoch | `aSectionLambdaCapturingTheChromesId…` | the positive form (4.3); a kind cannot express the defect |
| T5 | tap during a preparation, at every call boundary (C0, C1, each section): dropped, fresh whole, never drawn, back reaches the list; memory trim between calls | `B1SectionsTest` (I12/I13 guest half), `B1EntryLifecycleTest` | at every boundary of a 6-section kind; the gate closed after the skeleton |
| T6 | the park check: leak disposes, `LaunchedEffect(route)` for the unbound key does **not** (the finding), the unbound key's block **never runs** at the next bind (R-release), a constant-key loading effect starts at the next visit, a guest animation at a pop before the data **does** dispose (documented) | `findingAKeyedEffectRelaunchedHeldAtThePark`, `B1EntryLifecycleTest` | the objection's own test, written first |
| T7 | late section: undeclared / unplaced section, placed twice, appears after the bind; release behaviour and counts | `aLateSectionNeverComposes…` (pinned broken) | flipped to the specified behaviour (4.1) |
| T8 | per-visit counts: `LaunchedOnceShown` once per visit, `LaunchedOnReturn` never on a visit's first show; a cancel before `revealLive` runs none | 3.3 of the plan | keliver-nav unit |
| T9 | **the degenerate path**: every kind composed inline (no container, old host features, wasmJs) gives the same tree as the bound kind for `Detail(7)`, and `Destination(route)` outside a kind is an error | — | new; also the editor's wasm route |
| T10 | I7 arguments: `A?` per kind, equal-kind rebind keeps the composition and `SaveableStateHolder` key, sections' `rememberSaveable` keys do not collide | I7 | new |
| T11 | I8: old host (no `@2`) never receives extras; guest with no kinds is byte-identical | I8 | wire-level assertion on the batches |
| T12 | the guest's reveal engine: token-scoped cancel (after a bind, after `otherKind`, after a guest-side back, unknown token), one answer per token, `revealLive` counts the visit's first show | `B1RevealProtocolTest` guest half (about 11 of 23) | behind `RevealChannel`; the host's half stays B4 |
| T13 | counts and budgets: `nav.parked/disposed`, per-call node count, per-bind churn | M6 | the generated `assertCallBudget`, `assertBindChurn`; wall time is **not** asserted |
| T14 | the seven generated tests of 3.4, each run against a deliberately broken kind and expected to fail (a test of the test) | `assertInertWhenPrepared`, `assertInertAfterVisit`, `assertRebindEquivalent`, `assertShellHasNoData`, `assertShellIsLoadingUi`, `assertDataArrival`, `assertShellLayoutStable` | S5 |

Each assertion is checked to bite by a mutation, as the spike did (the host looking at the skeleton's root only
fails the section tests; a bind that does not release fails T1; releasing in the click's task fails T6's new case).
**Device checks are not in B2:** the A12 follow-up (README (a) to (d)) and B5 own the phone.

## 8. Slices, costs and order

### 8.1 Does my reading change the plan's number?

**Yes.** [`MS4_PLAN.md`](../MS4_PLAN.md) carries **B2 = 6 agent-days** (B0 3, B3 2, B4 6); SPEED.md priced
"productizing sections" at **7 to 9** (revised up from 5 to 6) and SECTIONS.md says B2's estimate "is not moved".
Those two are not additive: B1's controller (the sub-composition, held effects, the park check, the epoch
state) is the common part and was in the plan's 6. Bottom-up, with what B1 built as a head start:

| Slice | What | Days | Depends on |
|---|---|---|---|
| **S1** | the entry machinery productized (`EntryComposition`, `HeldDispatcher` with start classification, `EntryApplier`); kinds API (`simple`, `match`, `A?`); `KindEntry` state and epoch; the frame's kind hooks and the stock core frame; the simple kind prepared in one go; bind, park, the park check with R-release; `Destination` inline path; host-feature gating; T1, T8, T9, T10, T11 | **3** | B0 |
| **S2** | **sections**: `KeliverNavSection`, `sectioned`, `Slot`, N compositions, lazy creation, the call plan, the driver and `PreparationGate`, tap-during-preparation, late-section rules, section epochs in the same batch, `saveable` keys; T2, T4, T5, T7 on the real container | **3** | S1, **B0b** |
| S3 | `BindSchedule.PerFrame` (paced clocks), behind a flag, **only if** the A12 follow-up shows a real shell's bind over the limit with the in-place fill | 1 (optional) | S2, A12 run |
| S4 | per-visit helpers, show counts, `dataArrives`, park and dispose counts and the listener; the docs rewrite (retention KDoc, `SCREEN_ARCHITECTURE.md`'s Style B presenter keyed on `A?`) | 1.5 | S1 |
| S5 | the seven generated tests and the two budget tests, in the scaffolder, tests of the tests (`assertShellLayoutStable` on the JVM Compose UI harness is the large one) | 2 | S2 |
| S6 | the guest's reveal engine behind `RevealChannel`: records, per-token answers, the token-scoped cancel with `e_ack`, `revealLive`; T12 | 1.5 | S1 |
| S7 | the spike leaves gatea: bench, profile and kit retargeted to keliver-nav and the core schema; `b1Guest` deleted; the A12 run sheet rewritten | 1 | S2 (or earlier, Q9) |
| S8 | the **list kind**: sections of rows, the 11-row skeleton, the data's append below the fold; needs the list step first (SECTIONS.md: 0.5 to 1 day, not yet done) | 1 | S2, the list measurement |
| | **Total** | **13** (S1 to S8 without S3; 14 with it; 12 without the list kind S8) | |

The total is **about 13 days** (14 if S3 is needed), against 6 in the plan: **+7**, the sections'
addition, at the low end of "6 + (7 to 9)" because B1's controller and 15 section tests exist. B0b (1.5) is
extra and blocks S2. **B2's gate is unchanged** (apiCheck; I6 and I7 unit tests; "inert after a visit").
If B2 is to hold the plan's day 45, Track A's later work (B3 to B5, MS4-19, 48, …) moves by 7 days (Q11).

### 8.2 Order, and the seam with B3 and B4

```
B0b (1.5) ─┐
           ├─► S1 ─► S2 ─► S5 ─► ─────────────────────────────┐
B0 (merged)┘     │     └─► S7 (or earlier, Q9)                 ├─► B2 done
                 ├─► S4 ──────────────────────────────────────┤
                 └─► S6 ──────────────────────────────────────┘
        B3 can start after S2 (the gate, the driver, discardAll are its seam)
        B4 can start after S6 (the guest's reveal engine and RevealChannel) and S1
        S3 and S8 after the A12 follow-up and the list measurement
```

Track A is one agent in `keliver-nav` (MS4_PLAN), so the order is **S1, S2, S6, S4, S5, S7, then S3/S8 as
unblocked**. S6 comes before S4/S5 because B4 waits on it. B3 may overlap S4 to S5 only if a second agent works in
keliver-nav, which the plan says no MS4 PR does until B5.

## 9. OPEN QUESTIONS for the owner

Each has options and a recommendation. Nothing here is decided by this note.

**Q1. The shell is `null`, not a route value (deviation from 3.4).**
(a) As 3.4: `unbound = Route.DetailShell`, a sealed value, one call site by convention.
(b) **`KeliverNavKind<R, A>` with `A?`**: the shell is `null`, the one-call-site rule is the only thing the types allow.
*Recommend (b).* It removes a route value that nothing else uses and the matching `when` branch; it changes 3.4's text and its example.

**Q2. Held effects release after the bind's recomposition, not in the click's task.**
(a) Keep B1's release in the click's task and handle the unbound key by cancelling unstarted effects at the park (this is the review's idea; it fails the objection: the unstarted effect starts at the next bind before the recomposition cancels it).
(b) **R-release** (4.2): release after each composition's bind recomposition applies. The unbound key never runs; a load starts about one frame (16 ms) later than in the click's task, and up to N frames later per section with `PerFrame`.
*Recommend (b).* It edits 3.3's table ("Bind: held effects are released"), and "no load starts later than a fresh open's" still holds. The A12 follow-up should time the added frame.

**Q3. What is the bar for the heavy and list kinds' *live* content?**
The reveal shows the shell at the tap (R1: heavy 12 / 32.4 ms against 41.2 / 98.8 for the ordinary open, A12), but the guest's part of the bind (G) is **not** ≤ 25 ms for any heavy design: 115 ms (in place) to 265 ms (bound shell) on the A12 estimate (SECTIONS.md, "Bind cost"; the simple kind was not measured there: R0's rebind was 14 ms at a ratio of 12).
(a) Hold heavy and list to G ≤ 25: no design meets it, so those kinds would not be prepared.
(b) **Gate them on what the user sees: the inert shell at the tap (R1's reading, already met) and a live-content bound stated per kind (a number to set after the A12 follow-up), not G ≤ 25.**
(c) State no bound; B5 reports it.
*Recommend (b), with (c) until the A12 run gives a number.* Per decision 7 (b) the bar is already split; this asks whether "heavy" has a G of its own.

**Q4. Is the in-place fill a rule or advice?**
(a) Advice: the docs recommend values as Texts from the start for an `Arguments` kind.
(b) **A tested rule for `Arguments` kinds**: `assertBindChurn(kind)` fails a section that creates or removes more than `MAX_NODES_PER_CALL` nodes at the bind.
(c) A rule for every kind.
*Recommend (b).* It is the one lever that cuts the bind (6.9 against 21.0 ms Mac), and a `Fetch` kind's bind is small anyway.

**Q5. A guest-side animation in the loading UI, and the park check.**
A shimmer (`rememberInfiniteTransition`) is a started coroutine; a pop before the data arrives finds it alive, so the entry is disposed and the fast back is lost.
(a) **A rule: the loading UI's indicator is a host-side widget** (an `Indicator` in the schema, host-drawn), recorded in the docs rewrite.
(b) A scope, `ParkSafe { … }`, whose coroutines the park check does not count (the entry is parked with them frozen). More API, and an author can hide a real leak in it.
*Recommend (a)* for 0.5.0; revisit (b) if the reference app's dashboard shows many leaked pops.

**Q6. How strict is the skeleton and section declaration check?**
(a) Debug error only; release tolerates (a late section composes at once, 4.1, and is counted).
(b) **Debug error, and in release a kind whose skeleton did not place every declared section is made unpreparable** (opens the ordinary way); a late placeholder is tolerated and counted (as 4.1, layer 3).
(c) Release disposes the entry on any violation.
Also: whether the run-time `tooSlow` fallback of 3.1 (a call over 2 × the limit stops that kind for the session) is wanted.
*Recommend (b), and yes to `tooSlow`*: both are the owner's "not prepared, opens the ordinary way" rule applied at run time, and both are counted.

**Q7. `maxPreparedKinds` and memory.**
A sectioned kind of six sections holds eight recomposers, two kinds sixteen; their memory is unmeasured.
(a) Keep 2 kinds (3.4's default). (b) Cap by compositions (for example 12). (c) Measure first.
*Recommend (a) and (c)*: B5 measures memory per prepared entry (the plan's size measurement waits until just before 0.5.0 by the owner's rule of 2026-12-05, so this is a B5 line, not a B2 gate).

**Q8. For B0b: who writes `ExtraEntrySection.contentEpoch`?**
(a) The skeleton, from state the section updates (couples the two; the epoch arrives after the content).
(b) **The section's own composition, through its applier, in the same batch as its content** (5.2).
*Recommend (b)*; the question is B0b's owner's, because B0b's PR is the contract and B2 is written against (b).

**Q9. When does the spike leave gatea (MS4-40, MS4-08, C2, C14 wait on it)?**
(a) **After S2**: the retarget is part of replacing the spike's tests with the real ones; no throwaway.
(b) Before S1, as a 1-day retarget of the spike's code to the core schema, so MS4-40 can run on its plan day (37.5 to 40.5, before B2's 39 to 45 start).
(c) Never: MS4-40 keeps gatea's NF5 code until B5.
*Recommend (a) if MS4-40 may follow B2's S2, (b) if it may not.* The plan has MS4-40 before B2; (b) costs about a day of work that S1 and S2 then replace. A related point for B0b: **fold `ExtraEntrySection` into `retainedContainer@2`** (level 5 before any host ships `@2`) rather than a second feature name.

**Q10. Where the stock core frame lives.**
(a) **A new guest module `keliver-nav-core-frame`** (keliver-nav plus `keliver-compose-core-compose`): one implementation for apps and templates.
(b) Inside `keliver-compose-core-compose` (it would depend on keliver-nav).
(c) In each template (as the prototype's sample does today).
*Recommend (a)*: keeps keliver-nav schema-free and the dependency direction as it is.

**Q11. Re-plan: B2 is about 13 agent-days, not 6.**
(a) **Accept 13** (14 if the optional S3 is needed) and move Track A's later work by 7 days.
(b) Cut scope: ship S1 and S4 to S7 (the simple kind, parked pops, kinds, the reveal engine, the generated tests) and **defer sections (S2, S3, S8)**, so heavy and list open the ordinary way in 0.5.0. About 9 days (S1, S4 to S7), but the owner's 2026-12-20 ruling (heavy and list in sections) would not be met.
(c) Ship S2 for the heavy kind only (S8 later), which is the 13 without S8, about 12.
*Recommend (a)*; (b) contradicts the 2026-12-20 ruling and I do not propose it without the owner's word.

## 10. What was not done, and risks

- **Nothing was run.** Every number is a Mac measurement from SECTIONS.md, SPEED.md or README times 11.5 (calibration: the estimate runs 4 to 6% under the measured p90). The A12 follow-up (README (a) to (d), SECTIONS.md "What is left") is still the evidence B2 should consume before S3.
- **B0b's branch was not visible**; section 5 is written against SECTIONS.md item 1. If B0b's wire differs (the property, the registry callback, the feature name) sections 5 and S2 change; the rest does not.
- **The list kind** (sections of rows, data rows appended below the fold) is not designed here beyond S8; SECTIONS.md and SPEED.md say it is unmeasured on this stack.
- **Unmeasured:** a tap during a call is impossible by construction (synchronous), but how often a tap lands inside a *preparation* with the pause on is the A12 follow-up (a); the host's cost of applying N batches in the reveal; `heavy=2` (varied structure); iOS; nested sections.
- **`rememberSaveable` across compositions** (2.3) and **skeleton recomposition** (4.1) are design risks not exercised by the spike.
