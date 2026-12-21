# NF5 B2: productizing prepared screens in keliver-nav (design note)

Draft of 2026-12-22, revision 2 (after the Opus review of #527). **A design only: no production code, nothing
run, no number measured here.** Every figure below is quoted from a document that measured it, with its source;
the A12 figures are the Mac median times 11.5 (SPEED.md's calibration), estimates until the phone run. The
decisions that are the owner's are in section 9, apart from the rest; the ones this note makes itself are in
9.1.

**Read with:** [`SHOW_BEFORE_COMPUTE.md`](../SHOW_BEFORE_COMPUTE.md) (3.2 to 3.5, I4b, I6, I12 to I14, the gates of
section 7, section 9), [`nf5-b1/README.md`](../nf5-b1/README.md) ("Decisions": the owner's 2026-12-20 rulings),
[`nf5-b1/SPEED.md`](../nf5-b1/SPEED.md), [`nf5-b1/SECTIONS.md`](../nf5-b1/SECTIONS.md) (with "Bind cost", on main
since #520), the spike (`keliver-compose-gatea-composeui/src/b1Guest`: `B1Nav.kt`, `Sections.kt`,
`EntryComposition.kt`, `Wire.kt`; tests in `src/jvmTest/.../b1/`), B0 as merged (#517) and **B0b as built**
(PR #526, branch `feat/nf5-b0b-section-node`: `ExtraEntrySection`, `EntrySections`/`LocalEntrySections` in
`core-composeui`'s `Retained.kt`, `RetainedEntrySectionsTest`), keliver-nav as it is on main, and
[`MS4_40_RETIRE_PROTOTYPE.md`](../MS4_40_RETIRE_PROTOTYPE.md) (#525).

## 0. Summary

- **Shape.** A destination that can be prepared is a **kind**: `KeliverNavKind<R, A : R>`, with a typed bound
  route `A`, declared **outside composition**. A kind is either *simple* (one composition, composed in one go,
  its content takes `A?`) or *sectioned* (a **skeleton** that places `Slot(section)` and nothing else, plus
  `KeliverNavSection` values declared on the kind, each taking `A?` and the kind's **per-visit model** `V?`).
  `null` is the shell. A section cannot capture the skeleton's locals, and the data every section shows comes
  from one place the entry owns (1.3, 2.4).
- **Controller.** One `KindEntry` per prepared kind owns **N + 2 compositions** (the skeleton's, one per
  section, and a node-less *state composition* that runs the kind's presenter once), each with its own
  `Recomposer`, held-effect dispatcher and frame clock; they share the entry's `route` and `epoch` snapshot
  state. Sections' compositions are created at their own preparation call; bind and park are single snapshot
  writes; disposal is all-or-nothing (section 2).
- **Scheduling.** Preparation is a list of **calls**, known before the first runs, each at most 100 ms of A12
  guest work (provisional), **one call per frame**, started only when a `PreparationGate` says so (B2 ships the
  driver and the gate, B3 the policy). **A tap during a preparation composes the route fresh through the inline
  path** (one composition, no sections' overhead), so gate **B-3** holds (3.2).
- **Rules that change what SECTIONS.md tested** (section 4): held effects release **after the bind's
  recomposition applies**, not in the click's task; the park check counts the coroutines that **existed when the
  park held the dispatcher** and are still running, which an UNDISPATCHED start cannot evade; a late section
  makes the entry Pending and is **never drawn empty** (B0b as built).
- **Wire** (section 5): the guest sends what B0 defines plus B0b's `ExtraEntrySection`; the section's own
  composition writes the epoch **it read**, in the same batch as its content (decided, 5.2).
- **Cost** (section 8): bottom-up, **about 19.5 agent-days** in ten slices (S3 optional, +1), with portal,
  template and iOS work the first draft left out. The plan's 6 for B2 and SPEED.md's 7 to 9 for sections are not
  the basis of this number. B0b is built (#526); its review fixes land before S2.
- **Heavy kinds are judged by their real bars** (3.3, Q3): B-2/B-2r for kinds whose data is in the route, B-1f for
  kinds that fetch; **not** by G ≤ 25, which R0 already says heavy cannot meet. The in-place fill covers the
  data's **arrival** as well as the bind.
- **Needs the owner** (section 9): Q3 (split by how the data arrives), Q9 together with MS4-40's Q1, Q11 (the
  new total), and a quick yes on Q1, Q5 and Q10. No B-3 waiver is needed.

## 1. The public API

### 1.1 What the owner decided, and what this design takes from it

From README, "Decisions" (2026-12-20): the preparation limit is a provisional **100 ms of guest work per call on
the A12**; the **simple kind is composed in one go**; the **heavy and list kinds are cut into sections at the
screen's own blocks**, each at most 100 ms; **a kind that cannot be cut under 100 ms is not prepared** and
opens the ordinary way; preparation **pauses at touch-down**. From SECTIONS.md: with I14 holding, **the skeleton
holds layout and placeholders only** (a chrome with 30 fixed widgets costs 107 (112) ms on the A12); **six
sections with a skeleton chrome** is the best measured design (largest call 66 ms (p90 70)); item 2: **sections
are declared on the kind, outside composition, with a typed route**.

### 1.2 The declarations

```kotlin
sealed interface Route {
  data object Orders : Route
  data class Detail(val id: Long) : Route          // the kind's bound route: no DetailShell value
}

// The kind's per-visit model: ONE presenter, composed once per entry (2.4), read by every section.
sealed interface OrderModel {
  data object Loading : OrderModel
  data class Ready(val order: Order) : OrderModel
}
@Composable fun OrderPresenter(id: Long?): OrderModel {              // Style B, keyed on the item (3.3 of the plan)
  if (id == null) return OrderModel.Loading
  val order by produceState<Order?>(null, id) { value = orders.load(id) }
  return order?.let(OrderModel::Ready) ?: OrderModel.Loading
}

// A sectioned kind (heavy, list). Sections are plain values, declared outside any composition.
private val Summary = KeliverNavSection<Route.Detail, OrderModel>("summary") { route, model -> SummaryCard(route?.id, model) }
private val Lines = KeliverNavSection<Route.Detail, OrderModel>("lines") { _, model -> LineItems(model) }
private val Actions = KeliverNavSection<Route.Detail, OrderModel>("actions") { route, _ -> PayBar(route?.id) }

val DetailKind = KeliverNavKind.sectioned<Route, Route.Detail, OrderModel>(
  id = "detail",
  match = { it as? Route.Detail },                  // typed extractor: which routes are this kind
  presenter = { route -> OrderPresenter(route?.id) },
  sections = listOf(Summary, Lines, Actions),       // N is known before anything is composed
  paneTitle = { "Order" },                          // announced at the bind (3.2)
  dataArrives = DataArrives.Fetch,                  // checked by assertDataArrival (decision 7)
  samples = listOf(Route.Detail(1), Route.Detail(2)),
) {                                                 // the skeleton: a KindSkeletonScope, no route, no model
  Column(Modifier.fillMaxSize()) {
    Slot(Summary)
    Slot(Lines, Modifier.weight(1f))
    Slot(Actions)
  }
}

// A simple kind: one composition, one go; the presenter is called inline, as today.
val ProfileKind = KeliverNavKind.simple<Route, Route.Profile>(id = "profile", match = { it as? Route.Profile }, …) { route ->
  ProfileScreen(route?.userId)
}

KeliverNavHost(controller, kinds = KeliverNavKinds(DetailKind, ProfileKind)) { route ->
  when (route) {
    Route.Orders -> OrdersScreen(onOpen = { controller.navigate(Route.Detail(it)) })   // synchronous
    is Route.Detail -> DetailKind.Destination(route)      // the inline path (1.4): reached only without a retained container
    is Route.Profile -> ProfileKind.Destination(route)
  }
}
KeliverNavPrepare(controller, DetailKind)           // on the list, once its data is there (B3 decides when it runs)
```

The public surface, in ten lines:

1. `KeliverNavKind.simple<R, A>(id, match, paneTitle, dataArrives, samples, revealable) { route: A? -> … }`
2. `KeliverNavKind.sectioned<R, A, V>(id, match, presenter, sections, paneTitle, dataArrives, samples, revealable) { skeleton }` (`V = Unit` without a presenter)
3. `KeliverNavSection<A, V>(name) { route: A?, model: V? -> … }`
4. `KindSkeletonScope.Slot(section, modifier)`, the only way a section reaches the screen
5. `KeliverNavKinds(vararg kinds)`, passed to `KeliverNavHost(controller, kinds = …)` (default: none, today's behaviour)
6. `KeliverNavKind.Destination(route)`, the inline path
7. `KeliverNavPrepare(controller, kind)`, `controller.discard(kind)`
8. `KeliverNavPreparationGate` and `controller.preparationGate` (B3's hook, 3.4)
9. `rememberPerVisit {}`, `rememberSaveablePerVisit {}`, `rememberPerVisitLazyListState()` and the per-visit show counts
10. `KeliverNavListener.parked(kind)`, `.disposed(kind, leaked)`, `.prepareCall(kind, index, ms)`, `.preparedDropped(kind, reason)`

Nothing in it names a schema type: keliver-nav stays schema-free (5.4 says where the stock frame lives).

### 1.3 The route rule, and what the shape does and does not cover

SECTIONS.md found that a section lambda capturing the enclosing composition's `id` is **not** frozen: Compose
updates it in place when the chrome recomposes, but until it has, the section runs the old lambda under the new
epoch (`aSectionLambdaCapturingTheChromesIdClaimsTheNewEpochWithOldData`). The API makes that program
unwritable, **for the data the entry hands a section**:

- A `KeliverNavSection` is constructed **outside** the skeleton, so no skeleton local is in scope. What it sees
  of the entry is two parameters, `route: A?` and `model: V?`.
- `Slot(section)` takes only a `Modifier`. The skeleton has **no route and no model**, so nothing
  bind-dependent can flow from it to a section. Its one bind-dependent read is the epoch marker, which
  keliver-nav writes itself.
- A section reads `entry.route` and `entry.epoch` **in one composition pass** (they are written in one
  snapshot at the bind). `model` is **versioned** (2.4): a model carries the epoch it was produced for, and a
  section is handed `null` for any model whose epoch is not the entry's current one. So from the instant of the
  bind's snapshot write a previous visit's model is invisible: "new epoch, old data" cannot be composed from
  what the entry hands over.

**What the shape does not cover** (the first draft claimed more): state the author keeps **outside** what
the entry hands over. A `remember { … }` inside a section persists across visits (the composition is kept);
an app-global holder (a singleton `StateFlow` with "the last order") can hold the previous visit's item;
a `produceState` keyed wrongly keeps its value (the coalesced-park finding). None of these is visible to the
epoch rule, because the content really is at the new epoch. Three things bound it, none of them a promise:
(1) the **per-visit helpers** (`rememberPerVisit` is `remember(epoch)`; entry-level state is the model of 2.4),
(2) the park-time **inertness and rebind tests**, and above all (3) **`assertRebindEquivalent(kind)`** (3.4 of
the plan): a fresh `Detail(N)` and `Detail(M)` rebound to `N` must fold to the same tree. That generated test is
the safety net for exactly this class; with `assertShellHasNoData(kind)` it fails a kind whose sections show
item M's data under item N. B2 names it a **required** gate for every sectioned kind (S5).

Two further hazards stay with runtime checks: a skeleton that places slots conditionally (4.1) and effect-keying
mistakes (4.2).

### 1.4 Before and after

**Before** (today, keliver-nav on main; and 3.4's table with its `DetailShell`): a destination is a
route-equality match, composed from scratch at the tap, or by NF3's touch-down `prepare(route)`:

```kotlin
KeliverNavHost(controller) { route ->
  when (route) {
    Route.Orders -> OrdersScreen(…)
    is Route.Detail -> DetailScreen(route.id)      // composed at the tap: G ≈ the whole composition
  }
}
@Composable fun DetailScreen(id: Long) { /* the presenter, then 99 widgets, one composition, one call */ }
```

**After:** the example of 1.2. The screen's blocks become sections, the presenter moves to the kind, the `when`
branch becomes `DetailKind.Destination(route)`. An author does **not** write a `DetailShell` route, a
one-call-site rule, or a `LaunchedEffect` keyed so the unbound key is harmless (4.2).

**Two paths, one declaration.** With a retained container (`retainedContainer@2`), `KeliverNavHost` handles kind
routes **before** it calls the content lambda and emits the kind's entry itself (2.1). Without one (an older
host, the browser editor on wasmJs, a test without kinds) it calls the content lambda, so `Destination(route)`
runs: it composes the skeleton with every `Slot` composing `section.content(route, model)` **inline in one
composition** (the presenter runs in it), and a simple kind composes `content(route)`. No extras are emitted
(I8). **The inline path is also what a tap during a preparation composes** (3.2). The keliver-nav tests run it
on every kind (T9).

### 1.5 Deviations from SHOW_BEFORE_COMPUTE 3.4's text (for the rewrite in B2)

| 3.4 says | This design | Why |
|---|---|---|
| `KeliverNavKind(id, unbound, revealable, …)` and `Route.DetailShell` in the route type | `KeliverNavKind<R, A : R>(match, …)`, no `unbound` value, `A?` and `V?` in the lambdas | the stack never holds the shell, only the entry's route state does; `A?` makes the one-call-site rule the only thing expressible. Q1 |
| `KeliverNavKinds<R>(kindOf: (R) -> KeliverNavKind?)` given to the controller | `KeliverNavKinds(vararg kinds)` given to `KeliverNavHost`; each kind owns `match` | the registry is per host (nested hosts differ) |
| "Bind: held effects are released" (3.3's table) | released **after the entry's bind recomposition applies** (4.2) | the route-keyed-effect objection, at its root. Decided, 9.1 |
| a Style B presenter called inside the screen | for a sectioned kind, **the kind's `presenter`, once per entry** (2.4) | one load for N sections |
| one `ExtraContentEpoch` root per entry (B0) | plus one `ExtraEntrySection` per section, each carrying its own `contentEpoch` (B0b) | I14 with N compositions |

## 2. The entry controller

### 2.1 What owns what

```
KeliverNavController<R>
 ├─ stack: List<NavEntry<R>>                 (today; route and epoch become snapshot state, 3.4)
 ├─ kindEntries: Map<Kind, KindEntry>        (at most one per kind, at most maxPreparedKinds = 2 kinds)
 └─ scheduler: PreparationScheduler          (3.1)

KindEntry<R, A, V>                           (a NavEntry whose composition is split)
 ├─ route: A?   by mutableStateOf            (null = shell)       ┐ written in ONE snapshot
 ├─ epoch: Int  by mutableIntStateOf                              ┘ at prepare, bind, park
 ├─ model: Versioned<V>? by mutableStateOf   (the presenter's output and the epoch it was produced for, 2.4)
 ├─ mode: Sectioned | Inline                 (Inline: composed fresh in one go, 3.2)
 ├─ phase: Planned | Composing(k of N) | Prepared | Bound | Parked(pending) | Disposed
 ├─ main-composition node                    (a SubcomposedEntry the main composition emits; its key carries state and epoch)
 ├─ skeleton: EntryComposition               (layout, Slot placeholders, the ExtraContentEpoch root)
 ├─ presenter: EntryComposition              (no nodes, no applier traffic: runs kind.presenter(route), publishes model)
 └─ sections: List<EntryComposition?>        (declaration order; null until that section's call runs)
```

`EntryComposition` is the spike's: its own `Recomposer` on a `HeldDispatcher`, a `PausableComposition`, and an
`EntryApplier` that moves the main composition's Redwood applier down to the entry's node (one applier fed by
several recomposers). It productizes with two changes: the park check of 4.2 (a snapshot of the coroutines at
the hold, **no start classification**, which the first draft proposed and the review showed cannot work for an
undispatched start) and, optionally, the paced clock of 3.3. The presenter composition uses a no-op applier.
A **simple** kind is a `KindEntry` with no sections and no presenter composition: one composition, the spike's
entry exactly.

### 2.2 Lazy creation

Because sections are declared on the kind, the controller knows N before anything runs and creates each
composition **in that call**:

1. **C0, the entry start:** the main composition emits the entry's `SubcomposedEntry` node (1.2 to 1.5 ms Mac, once).
2. **C1, the skeleton:** `EntryComposition(skeleton)` composed and applied. Each `Slot(section)` emits an
   `ExtraEntrySection` placeholder (`contentEpoch` unset, 0) and **records** `(index, node, locals)`.
3. **C2, the presenter:** the state composition, composing `presenter(null)` (the shell's model): no widgets,
   small (a call of its own so that the plan stays explicit; it may share C1's frame if the A12 run shows it
   under a millisecond).
4. **C3 to C(N+2), one per section:** create the section's `EntryComposition` on its recorded node, compose and
   apply it, and write its `contentEpoch` (5.2).

Preparation is complete when every declared section has been applied (the host holds the entry `Pending` until
then, B0b). A section the skeleton failed to place by C1's apply is the late-section case (4.1).

### 2.3 Bind, park, unpark, disposal

- **Bind** (`navigate(route)` to a kind's route; the kind's entry is `Prepared` and complete, and its park, if
  it was parked, has composed: B1's `bindOnlyComposedParks`, owner ruling 2 of 2026-12-05): *one*
  `Snapshot.withMutableSnapshot { route = a; epoch++; visitShows = 0 }`, the entry moves to the top of the stack
  (the container's reorder), and each composition's held dispatcher is **armed to release after that
  composition's bind recomposition applies** (4.2). The click's task does no composition work of its own.
  An entry still being prepared is **dropped** (every composition disposed) and the route is composed **fresh
  through the inline path** (3.2), held effects released at once.
- **Park** (pop, or the host's back to an entry below): `route = null; epoch++` in one snapshot; **in the same
  task every dispatcher holds and the park check records the coroutines that exist** (4.2). The entry joins the
  prepared set unless its kind already has an entry there (then it is disposed). The check runs when every
  composition has composed the park.
- **Unpark** is a bind of a parked entry. A parked **inline** entry binds in place as a single composition.
- **Disposal** (memory trim, tap during preparation, leak at the park, a second entry of a kind, the controller
  leaving composition): sections, the presenter, the skeleton, each `EntryComposition.dispose()`.
  `EntryApplier.clear()` stays a no-op: the entry's removal from the container removes its subtree on both
  sides.
- **Locals and saved state.** Composition locals reach every composition through `currentCompositionLocalContext`
  at the entry (B1, 3.7). **Each composition provides its own `SaveableStateHolder` key**
  (`"<entryId>/<section name>"`), because two compositions' `rememberSaveable` keys derive from positions in
  their own composition and would collide in the one registry (a new rule; the spike did not exercise it).
- **Bounded by the declaration.** At most 2 kinds are prepared; a six-section kind holds eight recomposers plus
  the presenter's. Memory per prepared entry is unmeasured (Q7, decided: B5 measures).

### 2.4 State the entry owns: the presenter, one load, and the versioned model

**The problem the first draft missed.** Nothing flows from the skeleton to a section, so where does a screen's
Style B presenter (and its load) live? If each section called it, N sections would run N loads, or the author
would keep the state outside the compositions, where it can hold the previous visit's item (1.3).

**The design.** A sectioned kind declares **one `presenter`**. The entry owns a node-less **state composition**
that composes `presenter(entry.route)` and publishes its output as `entry.model = Versioned(epoch, value)`,
where `epoch` and `route` are read **in the same composition pass** that produced `value`. A section reads
`entry.model` and is handed `model = entry.model.value` **only if `entry.model.epoch == entry.epoch`**, else
`null` (the loading look). Therefore:

- **One load.** The presenter runs once per entry; its `produceState` is a held effect of the state
  composition, started by the release after the bind's apply (4.2), keyed on the item. `LaunchedEffect`s in
  sections are for section-local work only.
- **Reset inside the bind's snapshot.** The bind writes `route` and `epoch` together; at that instant every
  model produced for an earlier epoch is stale **by comparison**, with no recomposition needed: the sections
  cannot see item 7's model under item 8's epoch, in any order of the recomposers (T15). The state composition
  then recomposes, produces `Versioned(e+1, Loading)`, and the data's arrival produces `Versioned(e+1, Ready)`.
- **Data arrival** is a presenter recomposition and then **every section that reads the model recomposes in one
  frame**: that frame is the 99-node cost of 3.3, and it is **not gated by I14** (I14 gates epochs, not later
  data).
- **Per-visit local state** (`remember`) is the author's: `rememberPerVisit {}` is `remember(epoch)`.
- **A simple kind** calls its presenter inline in its one composition, as 3.3 of the plan shows.

**Safety net:** `assertRebindEquivalent(kind)` and `assertShellHasNoData(kind)` (generated, S5) catch what this
does not (1.3). The park check counts the state composition's coroutines with the others.

## 3. Scheduling

### 3.1 The calls, and the call budget

A sectioned kind's plan is `[C0 start, C1 skeleton, C2 presenter, C3…C(N+2) sections]`; a simple kind's
`[C0, C1]` (C1 is the whole screen). Measured, six sections with a skeleton chrome (SECTIONS.md): the skeleton
4.38 ms Mac (about 50 ms A12), header, amount and chips 3.91 (45), four blocks 5.71 to 5.73 (66), actions and
footer 3.48 (40); the **largest call 66 ms (p90 70)**, total 36.00 ms Mac (+26 to +32% against one go) over
8 calls (9 with the presenter's, which is not measured), at least that many frames, about 130 ms of wall time on
an idle phone. A call is `slice` plus `emit` (that call's batch).

**How the 100 ms is held:** a *declared* property of the kind, checked:

- *In CI:* a generated `assertCallBudget(kind)` counts the protocol nodes each call creates against
  `KeliverNavPreparation.MAX_NODES_PER_CALL`, **provisional 35** (SECTIONS.md: 100 ms on the A12 is about
  8.7 ms Mac, so 30 to 35 widgets including a section's own overhead). A count is deterministic on any machine,
  a wall time is not. A kind that fails it "cannot be cut under 100 ms": its tests fail and in release it is not
  prepared.
- *In release:* each call is timed on the guest's clock (millisecond resolution). A call over **2 × the limit**
  marks the kind `tooSlow` for the session: no more preparation of it, it opens the ordinary way, counted
  (`nav.prepareTooSlow`). Decided, 9.1 (Q6).

### 3.2 One call per frame, and a tap during a preparation (gate B-3)

The **driver** is a loop in the main composition: each frame it asks the gate and, if allowed, runs *the next
call of the entry being prepared* inside that frame's callback. One call per frame, never two, **even with
time left**: the limit is on a tap's wait for the guest thread, not on total work (SPEED.md). A tap arrives
between calls (a call is synchronous), so it waits at most one call.

**The tap itself, and gate B-3.** B-3 is "a tap while a preparation slice runs: no slower than open without
preparation" (SHOW_BEFORE_COMPUTE section 7). The first draft dropped the entry and composed the route fresh
**with the sections' overhead**: 35.5 ms Mac (408 ms A12) against 28.5 (328 ms) for a plain heavy open, which
**fails B-3**. Two ways to meet it, in numbers (heavy detail, 6 sections, Mac median, A12 estimate; SECTIONS.md):

| Design for a tap during a preparation | Cost at the tap | B-3 |
|---|---|---|
| Drop and compose fresh **sectioned** (first draft) | 35.48 ms Mac, **408 ms** (the sections' own overhead: placeholders and wrappers, +26 to +32%) | **fails** by 80 ms (+24%) |
| **Finish the remaining calls at the tap** | the whole preparation is 36.00 ms; a tap after C0 still owes about 34.7 ms (**399 ms**), after the skeleton about 30 ms (**349 ms**); only a tap after most sections is cheap | **fails** in the early part of the preparation, and the worst case is the likelier one (the first frames) |
| **Drop and compose fresh through the inline path** (chosen) | the same widgets as a plain open in ONE composition, no placeholders, no per-section recomposer, plus one `ExtraContentEpoch` root node: about the plain shell's **28.5 ms Mac, 328 ms** | **holds** (equal to open without preparation, within the noise of the extra node) |

**Chosen: the inline path.** A fresh open of a kind (a tap during a preparation, a tap with nothing prepared, a
kind that is `tooSlow`) composes the skeleton with every `Slot` inline in **one** `Inline` entry: `mode =
Inline`, one composition, effects released at once, `ContentEpoch` root as for any entry (B0's rule, no
`ExtraEntrySection`, so nothing for the host to wait for). Disposing the half-prepared compositions costs
about 0.01 ms (SPEED.md's cancel). Such an entry parks and rebinds in place **as a whole** (a parked `Inline`
entry is a prepared entry whose "preparation" is complete; its bind is `AllAtOnce` in one composition), so
nothing else in B2 changes. T5 asserts the tree equals the sectioned entry's for the same route (T9) and that
its node count is at most the plain shell's plus one; **the A12 run's B-3 arm** (README follow-up) confirms
the time. **No B-3 waiver is requested.**

Reported by B2: `nav.preparedDropped(kind, Tap)`. B3's policy should still weigh how likely a tap during
preparation is (8 calls now); with the inline fallback it costs the preparation's wasted work, not a slower open.

### 3.3 The bind and the data's arrival: across frames, or in place, and the real bars

Measured (SECTIONS.md, "Bind cost", heavy detail, 99 values; Mac median, A12 estimate in brackets):

| Design (heavy) | All recomposers in one frame | Largest call if split per composition |
|---|---|---|
| Bound shell (a bar becomes a Text), one go | 21.0 ms Mac (**241 ms**) | 227 ms |
| …, 6 sections | 21.8 (**250 ms**) | **49 ms** (total 265 ms, 8 calls) |
| **In place** (every value a Text from the start; the change only sets properties), one go | 6.9 (**79 ms**) | 71 ms |
| …, 6 sections | 10.0 (**115 ms**) | **20 ms** |

What the table settles:

1. Sections bound the largest *call*, not the total. The cost is the data's nodes (99 values, 35 KB), 73% of the
   preparation. The in-place fill is about 3x cheaper and the one lever that changes the total.
2. **The same 99-node cost applies at two moments, and the first draft counted only one.** For an
   `Arguments` kind (data in the route) it is the **bind**. For a `Fetch` kind the bind carries only what the
   arguments carry (a title, the pane title) and is small; the **data's arrival** is the presenter's
   recomposition and then every section's, **241 ms in one call** with a bound shell (79/115 in place). I14
   does not gate it, but the user waits for it (B-1f's data bar). So **the in-place rule covers arrival too**
   (`assertFillInPlace`, below).
3. **The bars heavy kinds are judged by** (SHOW_BEFORE_COMPUTE section 7), **not G ≤ 25**:
   G ≤ 25 is R0's test of the *simple* kind (R0: "Heavy is out of reach either way (its floor step alone is
   111–114.5 ms)"). Heavy kinds:
   - **`Arguments` kinds:** **B-2** (open, tap to data drawn: target 150 ms or less, **expected 225–275**, a miss
     the plan already expects) and **B-2r** (with the reveal: the shell's first draw within native's first draw
     + 16.7 ms, R1's bar, **met in R1**: heavy 12 / 32.4 ms against 41.2 / 98.8). The bind's guest work is the
     in-place 79-115 ms or the bound-shell 241-250 ms on top of the floor step, which is why the fill must be in
     place.
   - **`Fetch` kinds:** **B-1f** (guest with the reveal against `native,detailfetch`): the first draw within
     native's + 16.7 ms (the shell, met) and **the data within native's + 100 ms**. The arrival's guest cost is
     79 ms (in place, one frame) to 115 ms (in place, six sections), or 241 ms (bound shell). Against a +100 ms
     allowance over native's own draw of the same data, **in place is on the edge and the bound shell misses
     by well over 100 ms** (estimates, native's own cost not measured on the A12). Q3 puts this to the owner.

**The two schedules B2 provides** (a `BindSchedule`):

- **`AllAtOnce`** (default): the bind's write wakes every recomposer; they run in the next guest frame, one batch.
- **`PerFrame`** (behind a flag, built only if the A12 follow-up needs it, S3): a **paced frame clock** per
  composition (a `MonotonicFrameClock` wrapper delivering a tick only when the scheduler grants it), one
  composition per frame, main and skeleton first, I14 holding the reveal until the last section. Tap to live is
  the split total plus at least seven frame gaps: more than one frame's 250 ms, in exchange for a bound per call.

**The tap's own call:** with `AllAtOnce`, the snapshot write, the arming of the releases and the main composition's
step; the skeleton's bind is the epoch marker only (the skeleton has no route). SECTIONS.md: **20 ms on the A12
with six sections** (write + main + skeleton), 5 ms for the skeleton. A bound on that call, **not G**.

**`assertFillInPlace(kind)`** (generated, S5; replaces the first draft's `assertBindChurn`): with the sample
fixtures, counts the protocol nodes each section **creates or removes** at the bind **and at the data's
arrival**, against `MAX_NODES_PER_CALL`; a section above it fails and the author is steered to Texts that exist
from the shell on. Decided as a rule for every kind, 9.1 (Q4).

### 3.4 The touch-down pause: what B2 exposes, what B3 adds

The owner's (iii): after the host's press signal no new preparation work starts; a tap fires on finger-up,
usually 50 to 150 ms later, so a running call mostly finishes first. A call cannot be interrupted, so "pause"
means **no call is *started***.

**B2 exposes:**

```kotlin
public interface KeliverNavPreparationGate {
  /** Asked before EVERY call, never during one. False: this frame runs no call. */
  public fun maySpendCall(kind: KeliverNavKind<*, *, *>, callIndex: Int): Boolean
}
// controller.preparationGate (default: always true), controller.pendingCalls, controller.discard(kind),
// controller.discardAll(reason), and the listener's prepareCall / preparedDropped / prepareTooSlow records.
```

plus the driver, the call plan, the tap-during-preparation drop and the memory-trim disposal. The default gate
is "always open", so B2 alone prepares as soon as `KeliverNavPrepare` is composed (tests, a dev build);
nothing ships on by default until B3's policy exists.

**B3 adds:** the **wire** for the touch-down pause: the host's signals "user input active" (a touch is down or a
fling runs) and "memory pressure" as **events to the guest** (host work in the templates, new host features),
the idle detector (`KeliverNavIdle(quietMillis = 300)`, decision 16), a gate implementation closed from `down`
until an `up` plus the quiet period, the order kinds are prepared in, discard on memory pressure and in the
background, and "no new section starts after a press" as its test. B3 touches no code in the entry controller:
the seam is the gate and `discardAll`.

## 4. The rules SECTIONS.md left to B2

### 4.1 The late-appearing section (B0b as built)

**What the host does** (B0b, #526): a section registers with its entry **when it is composed** under it
(`LocalEntrySections`, in the composition, not in an effect); a registered section holds its entry `Pending`
until its `contentEpoch` equals the entry's declared epoch, **0 meaning "not composed yet" and never matching**;
a late section therefore makes the entry `Pending` and **the entry is never drawn with the new section empty**.
The host does not fix a section that joins late (its own `aSectionComposedByALazyItemJoinsLate…` test pins it),
and says a list kind's rows live inside **one** section, not as lazy-item sections.

**What B2 does, in three layers:**

1. **By declaration.** The kind lists its sections; `Slot(section)` is the only emitter.
2. **Check at the skeleton's first apply.** Every declared section must have been placed once: a missing one is
   a **debug error** naming kind and section, and in release makes the kind **unpreparable** (the entry is
   disposed, the kind opens through the inline path, `nav.preparedDropped(kind, SkeletonIncomplete)`). A slot
   placed twice is a debug error.
3. **A placeholder that appears later** (the skeleton recomposed and now places a slot it did not before):
   **debug error**. In release the section's composition is created and composed **at once**, in the same guest
   frame as the skeleton's recomposition, so the placeholder and the section's epoch normally leave in the same
   batch; if they do not, the host holds the entry `Pending` (**never drawn empty**, as B0b specifies) until the
   epoch arrives. The cost of the unlucky case is the host's: a live entry falls back to the one below for the
   frames until the section's epoch lands. Counted (`nav.lateSection`). **The first draft's "placeholder born
   with the entry's current epoch, drawn empty for a frame" is withdrawn: it contradicts B0b's contract.**

**The guard is on the slot set, not on recompositions.** The first draft proposed flagging any skeleton
recomposition ("the skeleton read state"); a theme, density or font-scale change legitimately recomposes the
skeleton and must not trip it. The check runs **at each skeleton apply** and compares the set of placed slots
with the first apply's: a different set is the error; a recomposition that places the same slots is fine.
`preparedRecompositions()` stays a debug *report*, not a failure.

### 4.2 Route-keyed effects, the park check, and when held effects release

**The finding** (`findingAKeyedEffectRelaunchedHeldAtThePark`): an effect keyed on the route and composed for the
unbound key (`LaunchedEffect(route)`) relaunches at the park into the held dispatcher. Its coroutine has not run
a line but is active, so the park check counts it alive and **disposes the parked entry**: the fast back is lost
for the usual detail screen. **The first idea**, counting only started coroutines, has the review's objection:
the held, unstarted effect starts at the next bind, in the click's task, *before* the recomposition for the new
key cancels it, so the unbound key's load runs once, for `null`.

**Rule R-release (the objection's root).** At a bind, a composition's held dispatcher is released **after that
composition's bind recomposition has applied** (a `SideEffect` in the composition's root, which reads
`entry.epoch` and so recomposes at the bind, arms the release). At a park the dispatcher holds **in the pop's
task**. Consequences, each a test:

- An effect composed for the unbound key is **abandoned** by the bind recomposition (its key changed) *before*
  the release; its queued start is cancelled and never runs. **The unbound key's block never runs**, at the first
  bind and every later one.
- The new key's effect is launched by that recomposition into the still-held queue and starts at the release a
  moment later: the load starts **one guest frame (about 16 ms) later** than in the click's task. A fresh open
  composes first and loads after, so no load starts later than a fresh open's (3.3 of the plan holds). Decided,
  9.1 (Q2).
- A **constant-key** effect composed fresh at the park that stays composed through the next bind
  (`if (loading) LaunchedEffect(Unit) { … }`) starts at the release in the next visit: right, it is the
  loading UI's work.

**The park check: what it records, and when.** A leak is **a coroutine that already existed when the park held
the dispatcher and is still running once every composition has composed the park.** Coroutines created after
the hold are the park composition's own relaunches and never count.

- **What is recorded, and when.** In the pop's task, in the same call that holds the dispatchers
  (`holdAll()`), keliver-nav records for each composition **the set of active `Job`s under its effect job at that
  instant** (the children, recursively: `LaunchedEffect`, `produceState`, `rememberCoroutineScope().launch`,
  UNDISPATCHED ones included, because the record is taken from the job tree, not from the dispatcher).
  The first draft instead classified a block as a start by its first dispatch; the review showed an
  UNDISPATCHED start is first seen at a **resumption**, so a real leak would be counted unstarted and pass. The
  job-tree record has no such case: a coroutine that exists is in the tree whether or not it ever reached the
  dispatcher.
- **The check.** When every composition (skeleton, presenter, each section) has composed the park, the leak count
  is `recorded jobs that are still active`. Coroutines of the visit keyed on the old item were cancelled by the
  park composition's key change (inactive, not counted); a flow collector under `LaunchedEffect(Unit)` is still
  active and counts; the relaunch for the unbound key was created after the record and does not.
- **The one case it over-counts:** a pop before the bind's recomposition applied (an immediate back after the
  tap): the new key's effects exist, unstarted, at the hold, and are active at the check unless the park
  composition cancelled them (it does, by the key change) or they are constant-key loading effects (then the
  entry is disposed: the slow path, correct, rare).

**Tests (T6), the first three written first:**
`anUndispatchedFlowCollectorFromTheVisitDisposesTheEntry` (a `launch(UNDISPATCHED)` collector under the
visit: must dispose), `aRouteKeyedEffectRelaunchedAtThePark…DoesNotCount` (the finding: must park),
`anEffectCreatedAfterTheHoldIsNotALeak`, `theUnboundKeysBlockNeverRunsAtTheNextBind` (R-release),
`aConstantKeyLoadingEffectStartsAtTheNextVisit`, `aPopBeforeTheBindAppliedDisposesOnlyForConstantKeyEffects`.

**What stays in the author's rules.** Work that needs the item: `route?.let { LaunchedEffect(it) { … } }`; an
effect that outlives the visit fails the check as documented; **a loading UI that runs a guest-side animation**
(`rememberInfiniteTransition` is a `LaunchedEffect`) and a pop before the data arrives is a leak: Q5.

### 4.3 The frozen-lambda window

SECTIONS.md's window: a section stepped before the skeleton claims the new epoch while its lambda still closes
over the old data. With sections on the kind:

- The section lambda is **static** (declared outside composition, no skeleton local), so Compose has nothing to
  update when the skeleton recomposes.
- The section reads route, epoch and the **versioned model** together (1.3, 2.4): the window in which the epoch is
  new and the data old does not exist for what the entry hands over.
- B1's other stale-lambda finding (`Modifier.clickable { pay(id) }` skipped when only a capture changed) is fixed on
  main (owner ruling 3); inside a section the capture is the `route` parameter.
- Under I14 no event from a `Pending` entry reaches a section in the window (not drawn, not hit-tested). The other
  exposure, B1's coalesced park, is R-bindOnlyComposedParks (2.3).

**Test** (T4): the defect is not expressible, so the test is its positive form: the same fixture written as a kind,
all orders of the recomposers, no frame in which a section shows old data under the new epoch. What the shape
does **not** cover is 1.3's list, and T15 and `assertRebindEquivalent` are its tests.

## 5. The wire

### 5.1 What the guest sends

| What | Where | Source |
|---|---|---|
| Each entry's `state` (Shown, Retained, Prepared) and `epoch` | `ExtraRetainedEntry` props 3 and 4 | B0 (#517) |
| The entry's content root `ExtraContentEpoch(epoch)`, its only direct root | the skeleton's root (the inline entry's too) | B0 (tag 509) |
| One `ExtraEntrySection` per `Slot`, with `contentEpoch`, its content in its children slot | the skeleton's layout | **B0b, built (#526)** |
| `backHandled`, `onBack(entryId)` | `ExtraRetained` (today) | unchanged |
| The reveal's answers and acks | the container (B4's schema) | B4; the guest engine is B2 (S6) |
| "user input active", "memory pressure": **host → guest events** | the touch-down pause's wire | **B3's addition** (3.4) |

Order is today's: prepared and parked entries first, then the stack, the shown entry last (the bind moves an entry
to the top, the existing reorder). An entry's `(state, epoch)` is published by the **main** composition; its
content by the skeleton's and the sections' compositions, in any order (I14). With `AllAtOnce` they share one
batch per frame. The model (2.4) never crosses the wire: it is guest state.

### 5.2 Section epochs: decided, and how

B0b's host rule needs each `ExtraEntrySection` to carry the epoch its content was composed for (0 = not yet).
The placeholder is emitted by the **skeleton's** composition but its content belongs to the **section's**
composition, whose root is that node. **Decided: the section's own composition writes `contentEpoch`, in the
same batch as its content** (the host does not care who writes it; B2 chooses). Requirements, because the review
showed this is **not** the call `SubcomposedEntry` makes (that sets properties in the emitting composition's own
`update`, which the section's composition cannot do to its root):

- the value written is the epoch **the section's composition read in the pass being applied**, not one re-read at
  apply time (a re-read could be a newer epoch than the content: exactly the defect I14 exists to catch);
- it leaves in the same batch as that pass's content changes (atomic per section), so the host cannot see "epoch
  new, content old";
- the mechanism (a hook in `EntryApplier`'s begin/end window fed by what the composition read, or a node-level
  update) is chosen in S2's first half-day; it is a requirement here, not an API. Applying side effects after the
  applier's end-of-changes would leave the epoch in a *later* batch (harmless to I14, the host waits) but is
  rejected for the in-batch property.
- test (T2): in every order, a section's `contentEpoch` is never greater than the epoch of the content the host
  holds for it; the 24-order matrix is ported and extended.

The skeleton therefore recomposes once per bind (its own marker) and never reads a section's state.

### 5.3 Old hosts, old bundles, and the feature name

- **New bundle on an old host (no `retainedContainer@2`):** keliver-nav does not take the kinds' entry path (1.4):
  the content lambda runs, `Destination(route)` composes inline, no extras emitted. A host that declares `@2`
  renders `ExtraEntrySection` **because B0b lands before the lock's reset** (extras level 5 final before any host
  ships `@2`): sections fold into `@2`, no second feature name. If B0b were to slip past a shipped `@2`, a
  separate `keliver.nav.entrySections@1` would be needed and keliver-nav would check both.
- **Old bundle on a new host:** a guest that declares no states keeps the container's order rule (B0); a bundle
  built before kinds is unchanged.
- **`reveal@1`** is B4's; keliver-nav emits `revealsPrepared` only when the host declares it.
- **The back-press window** B0b names (a batch that adds a section, before the next composition) shows nothing
  wrong; the guest answers a back from its own state.

### 5.4 Where the stock frame lives

keliver-nav "knows no widgets": frames come from code that knows its schema (today the prototype's is the
sample's `RetainedStack.kt`). The kind entry needs schema-specific emissions: the entry node whose content
another composition supplies (`SubcomposedEntry`), the content slot (`EntryChildren`), `ExtraContentEpoch`,
`ExtraEntrySection`. B2 **extends `KeliverNavHostFrame`** with the kind hooks and ships **one stock core-schema
implementation in a new small guest module** (proposed `keliver-nav-core-frame`: keliver-nav plus
`keliver-compose-core-compose`; Q10), and **the templates adopt it** (S10).

## 6. Moving the spike out of gatea (what MS4-40 waits on)

`b1Guest` is compiled by path from three places (`keliver-compose-gatea-composeui`'s jvmTest,
`keliver-compose-gatea-profile`'s jsMain, `sample/threeway-guest`'s jsMain) and uses gatea's generated
`ExtraRetained*` and widget factories. MS4-40's note (#525) sends the bench to `keliver-compose-bench` on the
core group in its **S2 (1.0 day)** and the 58 spike tests to B2's section 7 table.

| Spike | Goes to | When |
|---|---|---|
| `EntryComposition`, `HeldDispatcher`, `TaskQueue`, `EntryApplier` | keliver-nav, `internal` (`dev.keliver.nav.entry`); `TaskQueue` to its test fixtures | S1 |
| `SubcomposedEntry`, `EntryChildren`, the entry key encoding (`Wire.kt`) | the frame's kind hooks and the stock core frame (5.4); `Wire.kt`'s in-band keys die (B0 and B4 have real properties) | S1, S6 |
| `B1Nav`, `B1NavEntry`, `B1Kind` | `KindEntry` and the controller (2.1) | S1, S2 |
| `Sections.kt` | `KindEntry`'s section list and `Slot` | S2 |
| The reveal guest half (`reveal`, `cancelReveal`, `revealLive`, `answerFor`) | `KeliverNavReveal` behind a `RevealChannel` | S6 |
| `B1Host.kt` (test host, reflection) | replaced by B0's real container (`core-composeui`) | S2, S6 |
| `B1Fixture`, `B1Guest`, the 58 tests | section 7's table | S2 to S6 |
| `B1Slices.kt`, `QuickJsProfile.kt`'s `b1*Runs`, `B1Shells.kt`, `B1BoundShells.kt`, `B1Variants.kt` | the bench module (MS4-40 S2), then rewritten as kinds | MS4-40 S2, then S7 |
| `B1Kit.kt`, `B1ShellsKit.kt`, `analyse.sh`, `run.sh` | the sample's kit on the core schema; the run sheet | MS4-40 S2, then S7 |

**What MS4-40 (and MS4-08, C2, C14) needs** is that nothing under `keliver-compose-gatea-*` is referenced by NF5
code. That is a *retarget* of the spike to the core schema (about 1 day, MS4-40's S2), not B2. **One
recommendation, the same as MS4-40's open question 1: pay the day now (option b)**, so MS4-40 runs on its plan day
(37.5 to 40.5, before B2's start) and gatea leaves CI; B2's S1 and S2 then replace the retargeted code (the day
is partly thrown away, and S7 shrinks to 0.5). The first draft's "(a) after S2" was the weaker option: the
plan has MS4-08 and C2 waiting on MS4-40. Q9.

## 7. The test plan: the invariants over the real protocol

**Principle.** The spike's host is test code emulating a container (and reading widget trees by reflection). B2's
tests run the guest (keliver-nav on the real Compose runtime, the real guest protocol and JSON) against **B0's
and B0b's real container** (`core-composeui`'s `Retained.kt`). **They live in `keliver-compose-core-composeui`'s
`jvmTest`, which already depends on keliver-nav** (`build.gradle:146`: `RetainedHostBackTest`, `PressSignalTest`)
and where B0b's `RetainedEntrySectionsTest` lives; T2 and T5 go there (the first draft's "keliver-nav's jvmTest"
and its "to be verified" are withdrawn). Tests that need no host (the controller, the park check, per-visit
counts, the inline path) stay in keliver-nav's `commonTest`. The reveal's *host* states are B4's; I12 and I13
stay in B4's host tests, and B2 ports their guest half.

| # | What | Spike source | Port, and what changes |
|---|---|---|---|
| T1 | I6 inert prepared; effects start at the release after the bind's apply; cancelled at a drop; per-composition queues | `B1EntryLifecycleTest` (7), `B1SubcompositionTest` (7), `B1SectionsTest` I6 | keliver-nav commonTest; adds R-release |
| T2 | I14, both orders, then **all orders** of the main, skeleton, presenter and N section clocks, revealing and non-revealing; one section lagging; a section's `contentEpoch` never ahead of its content | `B1EpochRuleTest` (6), `B1SectionsTest` (13) | **core-composeui jvmTest**, on B0b's registry |
| T3 | I4b: node identity and place stay through bind and each data arrival; `assertShellLayoutStable` | `B1SectionsTest`, 3.4's generated tests | generated per kind (S5), Compose UI host, 2 sizes × 2 font scales |
| T4 | the route rule: no frame where a section shows old data under the new epoch | `aSectionLambdaCapturingTheChromesId…` | the positive form (4.3) |
| T5 | tap during a preparation at every call boundary (C0, C1, presenter, each section): dropped, composed **inline**, never drawn half-prepared, back reaches the list; the inline tree equals the sectioned bound tree and has at most plain + 1 nodes (the B-3 proxy); memory trim between calls | `B1SectionsTest`, `B1EntryLifecycleTest` | **core-composeui jvmTest**, at every boundary of a 6-section kind |
| T6 | the park check (4.2): the six named tests, the first three first | `findingAKeyedEffectRelaunchedHeldAtThePark`, `B1EntryLifecycleTest` | keliver-nav commonTest |
| T7 | late section: unplaced, placed twice, appears after the bind; release behaviour; the entry is `Pending`, **never drawn empty**; theme/density change does not trip the guard | `aLateSectionNeverComposes…` (pinned broken) | core-composeui jvmTest, on B0b's late-section contract |
| T8 | per-visit counts: `LaunchedOnceShown` once per visit, `LaunchedOnReturn` never on a visit's first show; a cancel before `revealLive` runs none | 3.3 of the plan | keliver-nav unit |
| T9 | **the degenerate path**: every kind inline gives the same tree as the bound kind for `Detail(7)`; `Destination(route)` outside a kind is an error | — | new; also the editor's wasm route |
| T10 | I7 arguments: `A?` per kind, equal-kind rebind keeps the composition and `SaveableStateHolder` key, sections' `rememberSaveable` keys do not collide | I7 | new |
| T11 | I8: old host (no `@2`) never receives extras; guest with no kinds is byte-identical | I8 | wire-level assertion on the batches |
| T12 | the guest's reveal engine: token-scoped cancel, one answer per token, `revealLive` counts the visit's first show | `B1RevealProtocolTest` guest half (about 11 of 23) | behind `RevealChannel`; the host half stays B4 |
| T13 | counts and budgets: `nav.parked/disposed`, per-call node count, per-bind and per-arrival churn | M6 | `assertCallBudget`, `assertFillInPlace`; wall time not asserted |
| T14 | the generated tests of 3.4, each run against a deliberately broken kind and expected to fail | the seven of 3.4 | S5 |
| T15 | **shared state (2.4):** one presenter load for N sections; the model is invisible the instant the epoch changes, in every order; item 7's model never appears under item 8's epoch; a pop and re-tap 20 ms apart; plus `assertRebindEquivalent` on a Style B kind | new | core-composeui jvmTest |

Each assertion is checked to bite by a mutation, as the spike did (the host looking at the skeleton's root only;
a bind that does not release; releasing in the click's task fails T6's new case; a model not versioned fails
T15). **Device checks are not in B2:** the A12 follow-up (README (a) to (d)) and B5 own the phone, including B-3's
time for the inline path and the arrival costs of 3.3.

## 8. Slices, costs and order

### 8.1 The number

The plan carries **B2 = 6 agent-days** (MS4_PLAN); SPEED.md priced "productizing sections" 7 to 9; the first draft
added them to reach 13, which the review showed is not a basis (they overlap on the sub-composition controller,
and S1 and S8 were underpriced and some work absent). Bottom-up, with B1, B0 and B0b as the head start:

| Slice | What | Days | Depends on |
|---|---|---|---|
| **S1** | the entry machinery productized (`EntryComposition`, `HeldDispatcher`, `EntryApplier`, the park check with the job-tree record); kinds API (`simple`, `match`, `A?`); `KindEntry` state and epoch; **the frame's kind hooks and the new published module `keliver-nav-core-frame`** (apiCheck, publishing, docs); the simple kind prepared in one go; bind, park, R-release; the `Destination` inline path (also the tap-during-preparation path); host-feature gating; T1, T6, T8, T9, T10, T11 | **4.5** | B0 |
| **S2** | **sections**: `KeliverNavSection`, `sectioned`, `Slot`, the state composition and the versioned model, N compositions, lazy creation, the call plan, the driver and `PreparationGate`, tap-during-preparation (inline), the late-section rules, the section-epoch write (5.2), saved-state keys; T2, T4, T5, T7, T15 on the real container | **4** | S1, B0b (#526) with its fixes |
| S3 | `BindSchedule.PerFrame` (paced clocks), behind a flag, **only if** the A12 follow-up needs it | 1 (optional) | S2, A12 run |
| **S4** | per-visit helpers, show counts, `dataArrives`, park and dispose counts and the listener; the docs rewrite (retention KDoc, `SCREEN_ARCHITECTURE.md`'s Style B presenter on `A?` and the kind's presenter) | 1.5 | S1 |
| **S5** | the generated tests (the seven of 3.4, `assertCallBudget`, `assertFillInPlace`) in the scaffolder, with tests of the tests (`assertShellLayoutStable` on the Compose UI harness is the large one) | 2 | S2 |
| **S6** | the guest's reveal engine behind `RevealChannel`: records, per-token answers, the token-scoped cancel with `e_ack`, `revealLive`; T12 | 1.5 | S1 |
| **S7** | the rest of the spike leaves: kits and run sheet rewritten as kinds, `b1Guest` deleted | 1 (0.5 under Q9(b), whose retarget is MS4-40's S2) | S2 |
| **S8** | the **list kind**: the rows live inside **one** section (B0b: lazy-item sections join late and are not supported), the 11-row skeleton, data rows appended below the fold; B0b ignores sections never composed, so **I14 says nothing about off-screen rows**: the design needs its own rule for them; needs the list measurement (0.5 to 1 day, SECTIONS.md) first | 2 | S2 |
| **S9** | **the portal reads kind and section files** with 0 RawCode (D14): `portal-ingest`'s recognizer for `KeliverNavKind`/`KeliverNavSection` declarations and the `Slot` skeleton, write-back round trip on a real screen, ScreenState registry (MS4-28) naming sections | 1.5 | S2 |
| **S10** | **templates adopt the core frame** (Android and iOS, scaffolders, the reference app's declared kind) and **an iOS host check** (ios-host workflow: a kind prepared and bound on the simulator, B-7's prerequisite) | 1.5 | S1, S2 |
| | **Total** | **19.5** (20.5 with S3; 19 under Q9(b)) | |

My reading therefore **moves the plan's 6 to about 19.5**, **+13.5**. Confidence is low (±3 days): S2's epoch-write
mechanism and S8's off-screen rule are the two items with design left in them. B0b (#526) is separate and built.
B2's gate is unchanged (apiCheck; I6 and I7 unit tests; "inert after a visit"). Q11.

### 8.2 Order, and the seam with B3 and B4

```
B0, B0b (built) ─► S1 ─► S2 ─► S5 ─► S9 ─► S10 ───────────┐
                    │     └─► S7 (S7 shrinks under Q9(b))   ├─► B2 done
                    ├─► S6 ──────────────────────────────┤
                    └─► S4 ──────────────────────────────┘
  B3 can start after S2 (the gate, the driver and discardAll are its seam; it adds the touch-down wire)
  B4 can start after S6 (the guest's reveal engine and RevealChannel) and S1
  S3 and S8 after the A12 follow-up and the list measurement
```

Track A is one agent in `keliver-nav`, so the order is **S1, S2, S6, S4, S5, S9, S10, S7**, then S3/S8 as unblocked.

## 9. For the owner

### 9.1 Decided in the note (so not questions; each with one sentence why)

- **Q2 (decided: R-release).** Held effects release after the bind's recomposition applies, because it is the only
  ordering under which an effect composed for the unbound key can never run, at the cost of the load starting one
  frame (about 16 ms) later than in the click's task, which is still no later than a fresh open's.
- **Q4 (decided: a rule for every kind).** `assertFillInPlace` fails a section that creates or removes more than
  the call budget's nodes at the bind or the data's arrival, because the 99-node cost (241 ms in one call, 79 to
  115 ms in place) applies to both and the in-place fill is the one lever that cuts it.
- **Q6 (decided: debug error plus run-time fallback).** A skeleton that does not place a declared section makes
  the kind unpreparable (inline open), a late placeholder is counted and held Pending by the host, and a call over
  2 × the limit marks the kind `tooSlow` for the session, because each applies the owner's "not prepared, opens
  the ordinary way" rule at run time and each is counted.
- **Q7 (decided: keep 2 kinds, measure in B5).** `maxPreparedKinds` stays 2 because memory per prepared entry is
  unmeasured and the owner's 2026-12-05 rule defers size measurement to one run before 0.5.0.
- **Q8 (decided: the section's own composition writes the epoch it read, in the same batch).** The host does not
  care who writes it, and this is the only variant with the atomic "epoch with content" property (5.2).

### 9.2 Questions (answer yes or no; each has the options, their cost, and a recommendation)

**Q3. How are heavy and list kinds judged? Split by how their data arrives.** Not by G ≤ 25 (R0: heavy is out of
reach for it). *Why it matters:* the guest cost of the data (99 nodes) is 241-250 ms as a bound shell and 79-115 ms
filled in place (A12 estimates).
- **Q3a: kinds whose data is in the route (`Arguments`).** Judged by **B-2** (target ≤ 150 ms, expected 225-275,
  a miss the plan already expects) and **B-2r** (shell within native's first draw + 16.7 ms; met in R1).
  (a) **Prepare them, with the in-place rule**; cost: the author's loading look is not "a bar that becomes a Text".
  (b) Do not prepare them: they open the ordinary way; cost: no reveal for heavy `Arguments` kinds, none of the
  work above. **Recommend (a).** *Yes = prepare heavy Arguments kinds, in place, judged by B-2/B-2r.*
- **Q3b: kinds that fetch (`Fetch`).** Judged by **B-1f** (shell within native's + 16.7 ms, met in R1; **data within
  native's + 100 ms**). The arrival costs 79 ms (in place, one frame), 115 ms (in place, six sections) or 241 ms
  (bound shell): in place is on the edge of +100, the bound shell misses. (a) **Prepare them, in place, and let
  the A12 follow-up's B-1f arm decide** whether the arrival needs `PerFrame` or a smaller section count (S3,
  +1 day); (b) prepare only the shell and bind the data **paced** from the start (S3 becomes required, +1 day);
  (c) do not prepare heavy `Fetch` kinds. **Recommend (a).** *Yes = prepare heavy Fetch kinds in place and judge
  them by B-1f on the A12.*

**Q9 and MS4-40's Q1 (one question, one answer): when does the spike leave gatea?** (a) after B2's S2: no
throwaway, but gatea and its iOS CI link stay until B2's second week, and MS4-08, C2, C14 and the A12 re-baseline
wait; (b) **pay about 1 day now** (MS4-40's S2 retargets the spike to the core group in a bench module; B2's S1 and
S2 replace it later; S7 shrinks by 0.5): MS4-40 runs on its plan day; (c) never. **Both notes recommend (b)**,
because the plan has MS4-08 and C2 behind MS4-40. *Yes = spend the day (b).* Also for B0b, already assumed: sections
fold into `retainedContainer@2`.

**Q11. The new total.** B2 is **about 19.5 agent-days, not 6** (the plan) and not "6 + 7" (the first draft's 13):
S1 4.5, S2 4, S4 1.5, S5 2, S6 1.5, S7 1, S8 2, S9 1.5, S10 1.5; S3 +1 if needed; ±3. (a) **Accept 19.5** and move
Track A's later work (B3 to B5, MS4-19 and the rest) by about 13.5 days; (b) cut scope: S1, S4, S6, S10 and the
simple kind only (about 9 days), **sections and the list kind deferred**, so heavy and list open the ordinary way
in 0.5.0; this contradicts the owner's 2026-12-20 ruling (heavy and list in sections); (c) ship sections for the
heavy kind only (no S8, about 17.5). **Recommend (a).** *Yes = accept 19.5 days.*

**Quick yeses.**
- **Q1.** The shell is `null` (`A?`), with no `DetailShell` route value: (a) as 3.4, (b) `A?`. Cost of (b): 3.4's
  text and example change. **Recommend (b).**
- **Q5.** A guest-side shimmer in the loading UI is a started coroutine, so a pop before the data arrives disposes
  the entry and loses the fast back: (a) **a rule: the loading UI's indicator is a host-side widget**; (b) a
  `ParkSafe { … }` scope the check does not count (more API; an author can hide a real leak in it). **Recommend (a).**
- **Q10.** One new published guest module `keliver-nav-core-frame` holds the stock core-schema frame:
  (a) **new module**; (b) inside `keliver-compose-core-compose` (it would depend on keliver-nav); (c) copy per
  template (today's way). **Recommend (a).**

**No B-3 waiver is requested:** the inline fallback of 3.2 meets B-3 by design (the A12 run confirms the time).

## 10. What was not done, and risks

- **Nothing was run.** Every number is a Mac measurement from SECTIONS.md, SPEED.md or README times 11.5
  (the estimate runs 4 to 6% under the measured p90). The A12 follow-up (README (a) to (d)) is the evidence B2
  should consume before S3, and should add B-3's inline arm and the arrival costs of 3.3 (B-1f).
- **B0b is built (#526)**; its review fixes are being made. Section 4.1 and 5.2 follow its contract (host registers
  a section when it composes it; late means `Pending`, never drawn empty; lazy-item sections unsupported); if its
  fixes change that, those two sections change and the rest does not.
- **Design left in S2 and S8:** the epoch-write mechanism (5.2) and the off-screen rows rule (S8). Both are named, not
  solved.
- **Unmeasured:** the presenter composition's cost; the sections' overhead at arrival with a model read; a tap landing
  inside a preparation with the pause on (A12 follow-up (a)); the host's cost of applying N batches in the reveal;
  `heavy=2`; iOS; nested sections.
- **`rememberSaveable` across compositions** (2.3) and **the model's versioning** (2.4) are design risks the spike
  did not exercise.
