# NF5 B2: productizing prepared screens in keliver-nav (design note)

Draft of 2026-12-22, revision 2 (after the Opus review of #527). **A design only: no production code, nothing
run, no number measured here.** Every figure below is quoted from a document that measured it, with its source;
the A12 figures are the Mac median times 11.5 (SPEED.md's calibration), estimates until the phone run. The
scope options are in section 9 and the owner's questions in 10.2, apart from the rest; the decisions this note
makes itself are in 10.1.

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
  `KeliverNavSection` values declared on the kind, each taking `A?`, the kind's **per-visit model** `V?` and a
  `send` for its events `E`). `null` is the shell. A section cannot capture the skeleton's locals; the model
  and events come from one place the entry owns: a Style B presenter composed under `key(epoch)` (1.3, 2.4).
- **Controller.** One `KindEntry` per prepared kind owns **N + 2 compositions** (the skeleton's, one per
  section, and a node-less *state composition* that runs the kind's presenter once), each with its own
  `Recomposer`, held-effect dispatcher and frame clock; they share the entry's `route` and `epoch` snapshot
  state. Sections' compositions are created at their own preparation call; bind and park are single snapshot
  writes; disposal is all-or-nothing (section 2).
- **Scheduling.** Preparation is a list of **calls**, known before the first runs, each at most 100 ms of A12
  guest work (provisional), **one call per frame**, started only when a `PreparationGate` says so (B2 ships the
  driver and the gate, B3 the policy). **A tap during a preparation composes the route fresh through the inline
  path** (one composition, no sections' overhead). Gate **B-3** holds only for a tap preceded by B3's touch-down
  pause: the tap first waits for the running call, so B-3 depends on B3 (3.2, Q12).
- **Rules that change what SECTIONS.md tested** (section 4): held effects release **after the bind's
  recomposition applies**, not in the click's task; the park check counts the coroutines that **existed when the
  park held the dispatcher** and are still running, which an UNDISPATCHED start cannot evade; a late section
  makes the entry Pending (B0b as built; a section in a lazy item is the one exception and is a debug error).
- **Wire** (section 5): the guest sends what B0 defines plus B0b's `ExtraEntrySection`; the section's own
  composition writes the epoch **it read**, in the same batch as its content (decided, 5.2).
- **Cost and scope** (sections 8, 9): bottom-up, **about 19.5 agent-days for all of B2** (S3 optional, +1), with
  portal, template and iOS work the first draft left out; **12.0 days for the simple kind only** (heavy and list
  later, about +9.5). **S1 (8.2, 4.5 days) is identical under every scope** and is the first slice; a coding
  session can start from 8.2 alone. B0b is built (#526).
- **Heavy kinds are judged by their real bars** (3.3, Q3): B-2/B-2r for kinds whose data is in the route, B-1f for
  kinds that fetch; **not** by G ≤ 25, which R0 already says heavy cannot meet. The in-place fill covers the
  data's **arrival** as well as the bind.
- **Needs the owner** (10.2): the **scope** of B2 (section 9: all, simple only, or defer; narrowing it touches
  the 2026-12-20 ruling), Q3 (split by how the data arrives), Q9 together with MS4-40's Q1, Q12 (how B-3 is
  read), and a quick yes on Q5 and Q10. Decided in the note: Q1, Q2, Q4, Q6, Q7, Q8 (10.1).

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

// The kind's per-visit model and events: ONE Style B presenter (docs/SCREEN_ARCHITECTURE.md), composed once per
// entry under key(epoch) (2.4), read by every section.
sealed interface OrderEvent {
  data class Note(val text: String) : OrderEvent
  data object Pay : OrderEvent
}
data class OrderModel(val note: String, val order: Order?)          // order == null: loading

@Composable fun OrderPresenter(id: Long?, events: Flow<OrderEvent>): OrderModel {   // unchanged Style B
  var note by remember { mutableStateOf("") }                        // Style B's `remember { query }`
  var order by remember { mutableStateOf<Order?>(null) }
  LaunchedEffect(Unit) { events.collect { e -> when (e) { is OrderEvent.Note -> note = e.text; OrderEvent.Pay -> id?.let { pay(it) } } } }
  if (id != null) LaunchedEffect(id) { order = orders.load(id) }
  return OrderModel(note, order)
}

// A sectioned kind (heavy, list). Sections are plain values, declared outside any composition. A section is
// handed the route, the model and `send` (an event channel the ENTRY owns, which drops an older epoch's events).
private val Summary = KeliverNavSection<Route.Detail, OrderModel, OrderEvent>("summary") { route, model, send ->
  SummaryCard(route?.id, model, onNote = { send(OrderEvent.Note(it)) })
}
private val Lines = KeliverNavSection<Route.Detail, OrderModel, OrderEvent>("lines") { _, model, _ -> LineItems(model) }
private val Actions = KeliverNavSection<Route.Detail, OrderModel, OrderEvent>("actions") { route, _, send ->
  PayBar(route?.id, onPay = { send(OrderEvent.Pay) })
}

val DetailKind = KeliverNavKind.sectioned<Route, Route.Detail, OrderModel, OrderEvent>(   // returns KeliverNavKind<Route, Route.Detail>
  id = "detail",
  match = { it as? Route.Detail },                  // typed extractor: which routes are this kind
  presenter = { route, events -> OrderPresenter(route?.id, events) },
  sections = listOf(Summary, Lines, Actions),       // N is known before anything is composed
  paneTitle = { "Order" },                          // announced at the bind (3.2)
  dataArrives = KeliverNavDataArrives.Fetch,                  // checked by assertDataArrival (decision 7)
  samples = listOf(Route.Detail(1), Route.Detail(2)),
) {                                                 // the skeleton: a KindSkeletonScope, no route, no model
  Column(Modifier.fillMaxSize()) {
    Slot(Summary)
    Slot(Lines, Modifier.weight(1f))
    Slot(Actions)
  }
}

// A simple kind: one composition, one go; a presenter, if any, is called inline in it, as today (S1 has no
// presenter parameter: a presenter overload is a later, additive factory, 2.4).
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
2. `KeliverNavKind.sectioned<R, A, V, E>(id, match, presenter, sections, paneTitle, dataArrives, samples, revealable) { skeleton }`, returning the same `KeliverNavKind<R, A>`: **V and E never appear on the kind's type**, so adding them later breaks nothing in S1's API (8.2)
3. `KeliverNavSection<A, V, E>(name) { route: A?, model: V?, send: (E) -> Unit -> … }`
4. `KindSkeletonScope.Slot(section, modifier)`, the only way a section reaches the screen
5. `KeliverNavKinds(vararg kinds)`, passed to `KeliverNavHost(controller, kinds = …)` (default: none, today's behaviour)
6. `KeliverNavKind.Destination(route)`, the inline path
7. `KeliverNavPrepare(controller, kind)`, `controller.discard(kind)`
8. `KeliverNavPreparationGate` and `controller.preparationGate` (B3's hook, 3.4)
9. `rememberPerVisit {}`, `rememberSaveablePerVisit {}` and the per-visit show counts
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
  snapshot at the bind). `model` is **versioned** (2.4): it carries the epoch of the **presenter composition
  that produced it, and that composition is keyed on the epoch** (`key(entry.epoch)`), so everything the
  presenter `remember`ed (`produceState`'s inner state, Style B's `remember { query }`) is destroyed with the
  epoch it belonged to. The version therefore records *which visit the data came from*, not merely which bind the
  presenter last ran after (the first revision's version could re-publish visit 7's remembered data stamped with
  visit 8's epoch). A section is handed `null` for a model of any other epoch.
- A section's **events** go through a channel the entry owns, tagged with the epoch the section read; an event
  of an older epoch is dropped (2.4), so a stale closure cannot feed visit 8's presenter with a visit 7 action.

**What is true now:** for **what the entry hands a section** (`route`, `model`, `send`) there is no frame in
which the new epoch is composed over the previous visit's data or events, in any order of the recomposers.
**What the shape still does not cover:** state the author keeps **outside** those three. A `remember { … }`
*inside a section* persists across visits (the section's composition is kept: that is what keeps its nodes, I4b);
an app-global holder (a singleton `StateFlow` with "the last order") can hold the previous visit's item;
a presenter-less **simple** kind's `produceState`, even keyed on the item, keeps its value when the key changes (the coalesced-park finding). None
is visible to the epoch rule, because the content really is at the new epoch. Three things bound it, none of them
a promise: (1) the **per-visit helpers** (`rememberPerVisit` is `remember(epoch)`), (2) the park-time
**inertness tests**, and above all (3) **`assertRebindEquivalent(kind)`** (3.4 of the plan): a fresh `Detail(N)`
and `Detail(M)` rebound to `N` must fold to the same tree. That generated test is the safety net for exactly this
class; with `assertShellHasNoData(kind)` it fails a kind whose sections show item M's data under item N. B2 names
it a **required** gate for every kind (S5).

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
| "Bind: held effects are released" (3.3's table) | released **after the entry's bind recomposition applies** (4.2) | the route-keyed-effect objection, at its root. Decided, 10.1 |
| a Style B presenter called inside the screen | for a sectioned kind, **the kind's `presenter`, once per entry** (2.4) | one load for N sections |
| one `ExtraContentEpoch` root per entry (B0) | plus one `ExtraEntrySection` per section, each carrying its own `contentEpoch` (B0b) | I14 with N compositions |

## 2. The entry controller

### 2.1 What owns what

```
KeliverNavController<R>
 ├─ stack: List<NavEntry<R>>                 (today; route and epoch become snapshot state, 3.4)
 ├─ kindEntries: Map<Kind, KindEntry>        (at most one per kind, at most maxPreparedKinds = 2 kinds)
 └─ scheduler: PreparationScheduler          (3.1)

KindEntry<R, A, V>                           (owns one NavEntry; its composition is split)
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
  `Snapshot.withMutableSnapshot { route = a; epoch++; visitShows = 0 }`, the entry joins the top of the stack
  (nothing moves on the wire: section 5), and each composition's held dispatcher is **armed to release after that
  composition's bind recomposition applies** (4.2). The click's task does no composition work of its own, but for a park
  that has not composed yet (below).
  An entry still being prepared is **dropped** (every composition disposed) and the route is composed **fresh
  through the inline path** (3.2), held effects released at once.
- **Park** (pop, or the host's back to an entry below): `route = null; epoch++` in one snapshot; **in the same
  task every dispatcher holds and the park check records the coroutines that exist** (4.2). The entry joins the
  prepared set unless its kind already has an entry there (then it is disposed). The check runs when every
  composition has composed the park. **The content composes the park after the back's frame** (2026-12-23,
  `docs/nf5-b5/BIND_GAP.md`): until the next frame it reads the visit's route, epoch and shows, so the back's frame
  composes the list only; its root keeps the old epoch meanwhile, so no host draws it (I14).
  **A tap before the park has composed binds the kept entry too** (2026-12-24; until then it dropped the entry, and on the A12
  no tap of a person who browses quickly was ever bound: `docs/nf5-b5/BIND_GAP.md`). The tap tells the content and composes the
  park in its own task (`composeParkNow`), the check runs, and then the entry is bound as any other: the shell lies between two
  visits as always, so nothing a visit remembered shows in the next one, and a leaked park is still found (that entry is dropped
  as leaked and the route composed fresh). It costs the tap the park's composition (45 ms simple, 91 ms heavy on the A12), which
  the back's frame no longer pays, against 200 to 400 ms more for a fresh open. The host cannot show the shell for such a tap:
  the content is not at its declared epoch yet when the finger lifts, so the reveal is skipped and the list stays until the data.
  For this each entry's recomposer runs on a loop that can be run at once (`EntryLoop`).
  **One case still drops at the tap** (2026-12-25): a coroutine of the visit calls `pop()` and then `navigate()` itself (a "next
  item" button on `rememberCoroutineScope`). It is running while the check runs, so it cannot be told from a leak: the route
  composes inline, and the drop is counted as a tap's (`Tap`, `maxTapReprepares`), not as a leak's. (The entry's dispatcher
  says which coroutine is running: `HeldDispatcher.running`.)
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

**The design.** A sectioned kind declares **one `presenter(route, events)`**. The entry owns a node-less **state
composition** that composes

```kotlin
val epoch = entry.epoch; val route = entry.route                     // one pass, one snapshot
key(epoch) {                                                         // the presenter is a NEW composition per epoch
  val model = kind.presenter(route, entry.eventsFor(epoch))
  SideEffect { entry.model = Versioned(epoch, model) }               // what the sections read
}
```

and a section is handed `model = entry.model.value` **only if `entry.model.epoch == entry.epoch`**, else `null`
(the loading look). Therefore:

- **`key(entry.epoch)` is what makes the version mean "which visit".** Every `remember`, `produceState` and
  `LaunchedEffect` in the presenter belongs to one epoch's composition; at a bind or a park the old composition
  leaves (its effects are cancelled by Compose, its `remember`ed state is gone) and a new one starts. The
  presenter's nodes cost nothing (it has none), so replacing it wholesale at every bind and park is cheap; it
  does not touch the sections' nodes (I4b).
- **One load.** The presenter runs once per entry; its effects are held effects of the state composition,
  started by the release after the bind's apply (4.2). `LaunchedEffect`s in sections are section-local work.
- **Events: a channel the entry owns, epoch-checked.** `entry.eventsFor(epoch)` is the flow handed to the
  presenter; a section's `send` is created per composition pass **capturing the epoch it read**
  (`remember(epoch)`), and the entry **drops an event whose epoch is not the current one** (and a presenter's flow
  only carries events of its own epoch). So Style B fits **unchanged**: its `LaunchedEffect(Unit) { events.collect … }`
  lives in the epoch's composition and is cancelled with it at the park (it is not a leak), and a stale
  closure from visit 7 cannot reach visit 8's presenter.
- **Reset inside the bind's snapshot.** At the bind's write every model of an earlier epoch is stale **by
  comparison**, with no recomposition needed (T15). The new presenter composition then produces
  `Versioned(e+1, loading)` and the data's arrival `Versioned(e+1, ready)`.
- **The state composition runs first in every frame.** If a section composed the new epoch before the model was
  published, the data would land **one frame later, in a second batch** (a second pass over every section that
  reads it; the figures of 3.3 leave that out). The entry therefore gives each of its compositions a frame
  clock that delivers the frame tick to the **state composition first**, lets its `SideEffect` publish (the
  global snapshot's apply notification must propagate between the two ticks: S2's first check), then ticks the
  skeleton and the sections. This ordered clock is the same wrapper 3.3's `PerFrame` schedule uses.
- **Data arrival** is a presenter recomposition and then **every section that reads the model recomposes in the
  same frame**: the 99-node cost of 3.3, **not gated by I14** (I14 gates epochs, not later data).
- **Per-visit local state in sections** (`remember`) is the author's: `rememberPerVisit {}` is `remember(epoch)`.
- **A simple kind (S1) has no presenter parameter**: its one composition calls the screen's presenter inline
  and the author keys it as 3.3 of the plan says (`remember(id) { mutableStateOf(null) }` with `LaunchedEffect(id)`,
  never `produceState(null, id)`, whose value survives a key change); putting
  `key(epoch)` around a simple kind's content would replace its nodes at every bind and defeat I4b. A later,
  additive **presenter overload of `simple`** can give a simple kind the entry-owned state composition above
  (about +1 day, in S2's presenter work; not in the simple-kind-only scope of 9).

**Traced: a Style B kind through visit 7, park, visit 8** (`OrderPresenter` of 1.2; epochs as the controller
writes them):

| Step | Epoch / route | State composition | Model the sections see |
|---|---|---|---|
| prepare | 1 / `null` | `key(1)`: `note=""`, `order=null`, collect effect composed, **held**; no load (`id == null`) | `Versioned(1, loading)`: the shell |
| tap on item 7, bind | 2 / `Detail(7)` | `key(1)` leaves (its held effects cancelled, never ran); `key(2)`: fresh `note`, `order`; collect and `load(7)` queued held, **released after apply** | `Versioned(1,…)` is stale at the write; `Versioned(2, loading)` after the state composition's frame |
| user types, data arrives | 2 | `send(Note("abc"))` tagged 2 reaches epoch 2's flow, `note="abc"`; `order = O7` | `Versioned(2, {abc, O7})` |
| back: park | 3 / `null`; dispatchers **hold**, jobs recorded | `key(2)` leaves: collect and load cancelled (inactive at the check: **parked, not a leak**); `key(3)`: `note=""`, `order=null`; collect queued held (created after the hold: not counted) | `Versioned(3, loading)`; visit 7's `{abc, O7}` exists nowhere |
| tap on item 8, bind | 4 / `Detail(8)` | `key(3)` leaves (cancelled, never ran); `key(4)`: fresh; collect and `load(8)` released after apply | `Versioned(4, loading)`, then item 8's data; a late `Note` tagged 2 is dropped |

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
  is a strike; **two preparations in a row with a strike** mark the kind `tooSlow`: no more preparation of
  it until the app next returns to the front (the limit is wall-clock time; with no host signal, for as long as the
  controller lives), it opens the ordinary way, counted (`nav.prepareTooSlow`; the mark: its `marked` argument). Decided, 10.1 (Q6; two
  strikes since 2026-12-23).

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
its node count is at most the plain shell's plus one.

**But the table is not the whole of B-3: the tap first waits for the call that is running.** B-3 is a tap
**while a slice runs**, and a call is synchronous: the click's task cannot start until the running call ends.
The wait is up to the largest call, **66 ms measured (p90 70) for six sections, 100 ms by budget, and up to 200 ms
before `tooSlow` fires**. The worst case is therefore that wait plus the inline compose: **66 + 328 = about
394 ms, up to 100 + 328 = 428 ms**, against the 328 ms of an open without preparation at the same instant:
**B-3 as written fails by up to about 100 ms for a tap that lands inside a call**, with or without the inline
path (the inline path only keeps the rest of the cost from adding to it).

**What B-3 therefore depends on: B3's touch-down pause.** The pause stops any *new* call from starting after
the host's press signal; a call already running finishes in at most 66 to 100 ms, inside the 50 to 150 ms a finger
is typically down, so the click normally meets an idle guest. B-3 holds **for taps preceded by a touch-down** and
only once B3's gate and signal exist; B2 alone cannot meet it, and **a tap with no touch-down** (a TalkBack
double-tap, a keyboard or switch-access activation, a touch shorter than the running call) can still land in a call
and pay up to about 100 ms more than the bar. B2 provides the seam (the gate, `discardAll`, the listener's
`preparedDropped(kind, Tap)` with the call's index) and B5 measures it after B3. Owner-visible: **Q12** (9).

**What the host does in the tap's frame.** The guest's tap composition removes the half-built entry's node
(a `Pending`, undrawn, `Prepared` entry: its removal changes nothing visible) and adds the inline entry's, in the
**same batch**; the host applies both in the tap's own frame. The cost of removing a half-built entry (its
section nodes, up to the 8 compositions' worth) is **unmeasured**; the A12 B-3 arm should include it.

Reported by B2: `nav.preparedDropped(kind, Tap)`. B3's policy should weigh how likely a tap during preparation
is (8 calls now); with the inline fallback it costs the preparation's wasted work plus the wait above.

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
     place. **Tap to data, estimated by this note (not measured):** R0's heavy floor step 111–114.5 ms plus the
     in-place bind 79–115 ms = **about 190–230 ms**; an ordinary open (floor step plus the 328 ms composition)
     is **about 440 ms**. Both estimates; B-2's target (150) is missed either way, as the plan expects.
   - **`Fetch` kinds:** **B-1f** (guest with the reveal against `native,detailfetch`): the first draw within
     native's + 16.7 ms (the shell, met) and **the data within native's + 100 ms**. The arrival's guest cost is
     79 ms (in place, one frame) to 115 ms (in place, six sections), or 241 ms (bound shell). Against a +100 ms
     allowance over native's own draw of the same data, **in place is on the edge and the bound shell misses
     by well over 100 ms** (estimates, native's own cost not measured on the A12). Q3 puts this to the owner.

**The two schedules B2 provides** (a `BindSchedule`):

- **`AllAtOnce`** (default): the bind's write wakes every recomposer; they run in the next guest frame, one batch,
  **the state composition first** (2.4), so the model of the new epoch is published before any section composes
  and the data does not land a frame later in a second batch. The state composition's own frame cost (no nodes) is
  **not in the figures above** and is unmeasured.
- **`PerFrame`** (behind a flag, built only if the A12 follow-up needs it, S3): the **ordered frame clock of 2.4
  made a paced one** (a `MonotonicFrameClock` wrapper delivering a tick only when the scheduler grants it), one
  composition per frame, main and skeleton first, I14 holding the reveal until the last section. Tap to live is
  the split total plus at least seven frame gaps: more than one frame's 250 ms, in exchange for a bound per call.

**The tap's own call:** with `AllAtOnce`, the snapshot write, the arming of the releases and the main composition's
step; the skeleton's bind is the epoch marker only (the skeleton has no route). SECTIONS.md: **20 ms on the A12
with six sections** (write + main + skeleton), 5 ms for the skeleton. A bound on that call, **not G**.

**`assertFillInPlace(kind)`** (generated, S5; replaces the first draft's `assertBindChurn`): with the sample
fixtures, counts the protocol nodes each section **creates or removes** at the bind **and at the data's
arrival**, against `MAX_NODES_PER_CALL`; a section above it fails and the author is steered to Texts that exist
from the shell on. Decided as a rule for every kind, 10.1 (Q4).

### 3.4 The touch-down pause: what B2 exposes, what B3 adds

The owner's (iii): after the host's press signal no new preparation work starts; a tap fires on finger-up,
usually 50 to 150 ms later, so a running call mostly finishes first. A call cannot be interrupted, so "pause"
means **no call is *started***.

**B2 exposes:**

```kotlin
public interface KeliverNavPreparationGate {
  /** Asked before EVERY call, never during one. False: this frame runs no call. */
  public fun maySpendCall(kind: KeliverNavKind<*, *>, callIndex: Int): Boolean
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

**B3a status (2026-12-22): the guest half is built, draft PR `feat/nf5-b3a-idle-policy`** (`KeliverNavIdle`, with the three host signals as internal functions until B3b, preparing again, behind `ExperimentalKeliverNavApi`; the host events and templates are B3b). Where the text above was wrong: the seam was **not enough**. Preparing a dropped kind again needs the controller to know which kinds a screen wants (`KeliverNavPrepare` now registers them, in composed order, with the screen that composed them), so B3a does touch `KindController` (a registry and one more driver loop, nothing in the entry machinery).

**What B3b must send (one sentence each).**
- `userInputActive(true)` at touch-down and again while a fling runs; `userInputActive(false)` only when the finger is up and no fling is running (the quiet period starts at that event).
- `appInFront(false)` when the app goes to the background and `appInFront(true)` when it returns (the return also ends a memory hold early); iOS: the scene's activation, Android: `ProcessLifecycleOwner` or the activity's started state.
- `memoryPressure()` once per system warning: iOS `didReceiveMemoryWarning`; Android below API 34 `onTrimMemory` at `TRIM_MEMORY_RUNNING_LOW` or worse.
- On Android 34 and later, `TRIM_MEMORY_RUNNING_*` is no longer delivered to apps (checked: `ComponentCallbacks2` in the SDK sources, android-36.1: "Apps are not notified of this level since API level 34"), so there B3b should send `memoryPressure()` at finger-up (it sends an event then anyway) when `ActivityManager.MemoryInfo.lowMemory` is true. That `lowMemory` is the right reading there is a proposal: B3b tries it on a device. The A12's Android version decides which of the two paths a device run exercises (below 34: the first).
- Time and ordering: all calls are on the guest's main thread, idempotent, and may repeat (`userInputActive(true)` twice in a row is one touch).
- **As built (B3b).** The events travel as ONE host-to-guest service call, `AppLifecycle.hostSignal(code)`, with codes in
  `dev.keliver.compose.HostSignalCodes`, behind the host feature `keliver.hostSignals@1`; the guest says it wants them with
  `AppLifecycle.Host.hostSignalsWanted(Boolean)` (while a `KeliverNavIdle` runs), and the host's `HostSignals` sends nothing before
  that, and only changes after it (a tap: 2 messages; a fling: 2; none per move). Neither call asks for a frame. The touch is ONE
  observer of the content's pointers (`HostInput`, in `TreehouseContent`), with scroll containers registering their fling and a
  lift staying "active" for two frames; the retained container's idle measure of a `Prepared` entry reads it. Memory: iOS
  `didReceiveMemoryWarning`; Android below API 34 `onTrimMemory` at `RUNNING_LOW`, `RUNNING_CRITICAL` and `BACKGROUND` and worse
  (`UI_HIDDEN` is the background signal's, not memory's); from API 34 `lowMemory`, read at finger-up at most every 10 s.
  Popups: `Modifier.observeHostInput(input, source)` is what a window of its own adds to its content. **As built (overlay
  follow-up):** the generated renderer of every window (the rule: a declaration with an `onDismissRequest`, minus the config's
  `notWindows`, today `TooltipBox`; so `DropdownMenu`, `ExposedDropdownMenu`, `AlertDialog`, `BasicAlertDialog`, `ModalBottomSheet`
  and the two picker dialogs) renders its slots with `ScopedChildren.Render(scope, window = true)`, and that puts
  `observeHostInput(LocalHostInput.current, <the child>)` last on each child widget's modifier, each child a source of its own. The
  window's own `modifier` is NOT used: Material puts a sheet's drag offset after it, so it cannot see the content. With no
  `HostInput` there is no modifier node (`observeHostInput(null)` is the modifier itself), no semantics and no layout change; the
  observer consumes nothing, so a drag to dismiss a sheet goes as before. A window that closes under the finger ends the touch
  (Compose delivers a consumed release when the observer leaves). A new overlay in a schema gets it by the rule, or
  `WindowHostInputTest` fails. **Also seen:** a menu's own `scrollState` (its fling) and a sheet's drag from its handle with the
  settle after it (`RegisterHostScroll`, `RegisterHostSheetMotion`; a sheet's own slide in is not the user's). **Not seen:** the chrome
  Material draws around the guest's widgets (the scrim, a dialog's padding; a touch there is a short tap); a child that moves itself with `offset` is observed where it was put, not where it is drawn.
  **Review round (2026-12-22):** the touch's "down" never sticks (a content that leaves while active tells idle; several
  contents of one app are counted per source; the host repeats "active" every 10 s and the guest treats 30 s without a repeat
  as idle: a real two-minute hold refreshes it); the Android memory read is posted out of the frame callback; "background" is
  the activity's lifecycle, so one of the app's own native screens on top drops the prepared kinds; a scroll that never stops
  (an auto-advancing pager) keeps the answer "active" and nothing is prepared there; a call that started before "active"
  arrives runs to its end (one call), and a click can wait behind that one call.
  **Still open:** a phone check of a menu item tapped during a preparation call (the JVM tests use the compose test engine's
  touches).

## 4. The rules SECTIONS.md left to B2

### 4.1 The late-appearing section (B0b as built)

**What the host does** (B0b, #526): a section registers with its entry **when it is composed** under it
(`LocalEntrySections`, in the composition, not in an effect); a registered section holds its entry `Pending`
until its `contentEpoch` equals the entry's declared epoch, **0 meaning "not composed yet" and never matching**;
a section that joins late through an ordinary batch therefore makes the entry `Pending`, **not drawn with the
new section empty**. **That excludes the lazy-item case** (#526's final contract, head `c9128433b`): a section
inside a lazy item (a `LazyColumn` row) composes during **measure**, after layout chose the entry to place, so
scrolled onto a `Shown` entry it joins late and the entry **is drawn for one frame with the section at 0, then
goes `Pending`**. The host does not fix it (`aSectionComposedByALazyItemJoinsLateAndHoldsTheShownEntryPending`
pins it) and says a list kind's rows live inside **one** section. **Rows inside that one section are not
sections**: they register nothing, hold nothing, and I14 has nothing to say about them (S8, 8.1).

**What B2 does, in three layers:**

1. **By declaration.** The kind lists its sections; `Slot(section)` is the only emitter.
2. **Check at the skeleton's first apply.** Every declared section must have been placed once: a missing one is
   a **debug error** naming kind and section, and in release makes the kind **unpreparable** (the entry is
   disposed, the kind opens through the inline path, `nav.preparedDropped(kind, SkeletonIncomplete)`). A slot
   placed twice is a debug error.
3. **A placeholder that appears later** (the skeleton recomposed and now places a slot it did not before):
   **debug error**. In release the section's composition is created and composed **at once**, in the same guest
   frame as the skeleton's recomposition, so the placeholder and the section's epoch normally leave in the same
   batch; if they do not, the host holds the entry `Pending` (**not drawn with the section empty**, as B0b
   specifies for a section joining through a batch) until the epoch arrives. The cost of the unlucky case is the
   host's: a live entry falls back to the one below for the frames until the section's epoch lands. Counted
   (`nav.lateSection`). **The first draft's "placeholder born with the entry's current epoch, drawn empty for a
   frame" is withdrawn: it contradicts B0b's contract.**
4. **A `Slot` inside a lazy item is a debug error** (and counted in release as `nav.lateSection(lazy)`): its
   section would join during measure, the one case in which the host *does* draw the entry for a frame with the
   section empty (above). The detection is a `Slot` composed outside the skeleton's own composition pass
   (a late placement) or inside a lazy item's scope when the guest lazy library exposes one (S2 checks which);
   the rule for authors is the host's: a section is a direct part of the skeleton, never of a lazy item.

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
  10.1 (Q2).
- A **constant-key** effect composed fresh at the park that stays composed through the next bind
  (`if (loading) LaunchedEffect(Unit) { … }`) starts at the release in the next visit: right, it is the
  loading UI's work.

**The park check: what it records, and when.** A leak is **a coroutine that already existed when the content was
told of its park and is still active once every composition has composed the park.** Coroutines created after
that are the park composition's own relaunches and never count.

- **What is recorded, and when.** In the pop's task, in the same call that holds the dispatchers
  (`holdAll()`), keliver-nav records for each composition **the set of active coroutines under its effect job at
  that instant** (the children, recursively: `LaunchedEffect`, `produceState`, `rememberCoroutineScope().launch`,
  UNDISPATCHED ones included, because the record is taken from the job tree, not from the dispatcher).
  **Coroutines, not bare jobs:** `rememberCoroutineScope()` creates a scope whose own `Job` stays active until the
  composition forgets it, whether or not anything runs in it; a section that keeps a click scope would be a false
  leak. The record keeps only jobs that are **coroutines** (the builders' `AbstractCoroutine`, which is a
  `CoroutineScope`, as the spike's `countLive` already tests) and skips plain `Job()`s; the coroutines
  *launched in* such a scope are counted.
  The first draft instead classified a block as a start by its first dispatch; the review showed an
  UNDISPATCHED start is first seen at a **resumption**, so a real leak would be counted unstarted and pass. The
  job-tree record has no such case: a coroutine that exists is in the tree whether or not it ever reached the
  dispatcher.
  **A park told one frame late takes the record again (2026-12-24).** Since the back's frame no longer composes the
  popped content (`docs/nf5-b5/BIND_GAP.md`), the content keeps the visit's route from the pop until the next frame,
  and it can recompose in between for its own state. An effect it creates there holds the visit's route in a held
  dispatcher; kept, it would start at the next bind for the wrong item. So `tellParks` records the job tree again,
  in the same call that tells the content, and that record replaces the hold's
  (`anEffectCreatedBetweenThePopAndTheTellIsTheVisitsAndALeakIfTheParkKeepsIt`). A tap that comes before the tell takes the
  same record at the tap (`KindQuickRetapTest`).
- **The check.** When every composition (skeleton, presenter, each section) has composed the park, the leak count
  is `recorded jobs that are still active`. Coroutines of the visit keyed on the old item were cancelled by the
  park composition's key change (inactive, not counted); a flow collector under `LaunchedEffect(Unit)` is still
  active and counts; the relaunch for the unbound key was created after the record and does not.
- **A pop before the bind's recomposition applied (an immediate back after the tap)** counts nothing (decided
  in S1's review round, replacing the earlier "over-counts" rule): a composition whose dispatcher is still
  armed at the hold has applied no bind recomposition, so the visit ran nothing in it, and what is queued in
  it (the unbound key's effects, composed at the prepare and never started) is not a leak. Its part of the
  record is empty and the entry parks.

**What the check cannot see** (stated, not solved; each is the author's rule and the generated
`assertInertAfterVisit(kind)`'s job to catch what it can): a coroutine **launched detached from the job tree**
(`launch(Job())`, a `CoroutineScope(Job())` the author builds); work in an **app-wide scope** (a repository's own
scope, `GlobalScope`) started from the visit; and **`NonCancellable` work still running after its coroutine was
cancelled** (the job is no longer active, so it is not counted; counting it would dispose the entry for ordinary
short cleanup in a `finally`). A leak of any of these keeps the fast back and runs outside the entry; the park
check is a guard on what keliver-nav owns, not a proof of inertness.

**Tests (T6), the first three written first**, plus `aRememberedCoroutineScopeWithNothingLaunchedIsNotALeak`:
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

Order (changed 2026-12-23): the stack first, the shown entry its last, then the prepared and parked entries. A bind and a
park then move nothing of the stack's (moving the list's groups cost a back most of its time: `docs/nf5-b5/BIND_GAP.md`); with
one prepared kind they send no move at all. With two, a bind or a park can still send a small `move` among the entries after the
stack (the bound entry steps over the other kind's, a parked one comes after it): entries that are drawn nowhere. The host shows the
entry declared `Shown` whatever the order, so a bundle with the earlier order draws the same. A container that reads no
state (NF3's on an older host) still gets the prepared entry first. An entry's `(state, epoch)` is published by the **main** composition; its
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
| T7 | late section: unplaced, placed twice, appears after the bind; release behaviour; the entry is `Pending` (not drawn with the section empty); a `Slot` in a lazy item is a debug error (the one case drawn for a frame); theme/density change does not trip the guard | `aLateSectionNeverComposes…` (pinned broken) | core-composeui jvmTest, on B0b's late-section contract |
| T8 | per-visit counts: `LaunchedOnceShown` once per visit, `LaunchedOnReturn` never on a visit's first show; a cancel before `revealLive` runs none | 3.3 of the plan | keliver-nav unit |
| T9 | **the degenerate path**: every kind inline gives the same tree as the bound kind for `Detail(7)`; `Destination(route)` outside a kind is an error | — | new; also the editor's wasm route |
| T10 | I7 arguments: `A?` per kind, equal-kind rebind keeps the composition and `SaveableStateHolder` key, sections' `rememberSaveable` keys do not collide | I7 | new |
| T11 | I8: old host (no `@2`) never receives extras; guest with no kinds is byte-identical | I8 | wire-level assertion on the batches |
| T12 | the guest's reveal engine: token-scoped cancel, one answer per token, `revealLive` counts the visit's first show | `B1RevealProtocolTest` guest half (about 11 of 23) | behind `RevealChannel`; the host half stays B4 |
| T13 | counts and budgets: `nav.parked/disposed`, per-call node count, per-bind and per-arrival churn | M6 | `assertCallBudget`, `assertFillInPlace`; wall time not asserted |
| T14 | the generated tests of 3.4, each run against a deliberately broken kind and expected to fail | the seven of 3.4 | S5 |
| T15 | **shared state (2.4):** one presenter load for N sections; the model is invisible the instant the epoch changes, in every order; item 7's model never appears under item 8's epoch; a pop and re-tap 20 ms apart; **the 2.4 trace as a test (visit 7, park, visit 8: `note` and `order` never carry over; the epoch-2 `Note` sent after the bind to epoch 4 is dropped; Style B's `events.collect` is cancelled at the park, not a leak)**; plus `assertRebindEquivalent` on a Style B kind | new | core-composeui jvmTest |

Each assertion is checked to bite by a mutation, as the spike did (the host looking at the skeleton's root only;
a bind that does not release; releasing in the click's task fails T6's new case; a model not versioned fails
T15). **Device checks are not in B2:** the A12 follow-up (README (a) to (d)) and B5 own the phone, including B-3's
time for the inline path and the arrival costs of 3.3.

## 8. Slices, costs and order

### 8.1 The number

The plan carries **B2 = 6 agent-days** (MS4_PLAN); SPEED.md priced "productizing sections" 7 to 9. This note does
not derive its number from either (they overlap on the sub-composition controller). Bottom-up, with B1, B0 and B0b
as the head start, **under option (a) of section 9 (all of B2)**:

| Slice | What | Days | Depends on |
|---|---|---|---|
| **S1** | **the entry machinery and the simple kind: specified in full in 8.2.** Identical under every option of 9 | **4.5** | B0 |
| **S2** | **sections**: `KeliverNavSection`, `sectioned`, `Slot` (and its inline mode, which is where a sectioned kind's inline path is priced: the *simple* kind's is S1's), N compositions, lazy creation, the call plan, the public gate, **the state composition with `key(epoch)`, the entry-owned events channel and the ordered frame clock (2.4)**, the late-section rules, the section-epoch write (5.2), saved-state keys; T2, T4, T5, T7, T15 on the real container | **4.5** | S1, B0b (#526) |
| S3 | `BindSchedule.PerFrame` (paced clocks), behind a flag, **only if** the A12 follow-up needs it | 1 (optional) | S2, A12 run |
| **S4** | per-visit helpers, show counts, `dataArrives`, park and dispose counts and the listener; the docs rewrite (retention KDoc, `SCREEN_ARCHITECTURE.md`'s Style B on `A?`; the kind's presenter is S2's) | 1.5 | S1 |
| **S5** | the generated tests (the seven of 3.4, `assertCallBudget`, `assertFillInPlace`) in the scaffolder, with tests of the tests (`assertShellLayoutStable` on the Compose UI harness is the large one: about 1 day alone) | 2 | S2 |
| **S6** | the guest's reveal engine behind `RevealChannel`: records, per-token answers, the token-scoped cancel with `e_ack`, `revealLive`; T12 | 1.5 | S1 |
| **S7** | the rest of the spike leaves: kits and run sheet rewritten as kinds, `b1Guest` deleted | 0.5 under Q9(b) (MS4-40's S2 does the retarget); 1 under Q9(a) | S2 |
| **S8** | the **list kind** (below) | 2 | S2 |
| **S9** | **the portal reads kind and section files** with 0 RawCode (D14): `portal-ingest`'s recognizer for `KeliverNavKind`/`KeliverNavSection` declarations and the `Slot` skeleton, write-back round trip on a real screen, ScreenState registry (MS4-28) naming sections | 1.5 | S2 |
| **S10** | **templates adopt the core frame** (Android and iOS, scaffolders, the reference app's declared kind) and **an iOS host check** (ios-host workflow: a kind prepared and bound on the simulator, B-7's prerequisite) | 1.5 | S1, S2 |
| | **Total (a)** | **19.5** (20.5 with S3; 20 under Q9(a)) | |

**The total is 19.5, not the 19 of the previous revision:** blocking item 1 added the entry-owned events channel,
`key(epoch)` and the ordered frame clock to S2 (+0.5). The plan's 6 becomes about 19.5 (**+13.5**), low confidence
(±3 days): S2's epoch-write mechanism and the ordered clock's snapshot propagation are the two items with design
left in them, and S8 may end as "not prepared". B0b (#526) is separate and built. B2's gate is unchanged (apiCheck;
I6 and I7 unit tests; "inert after a visit").

**S8, the list kind, against #526's final rule.** A section is never a lazy item, so a list kind's rows live inside
**one** section (a `LazyColumn` in it). **Rows off screen inside that section are not sections:** they register
nothing, hold nothing, and I14 says nothing about them; the first revision's "the design needs its own rule for
off-screen rows" is withdrawn. **The real risk is the budget of that one section:** it composes the viewport's
skeleton, about **11 rows in one call**. SPEED.md measured 32 widgets for 4 skeleton rows, so 11 rows are about
**88 nodes, far above `MAX_NODES_PER_CALL` = 35**; with one section for the list, `assertCallBudget` **fails and the
list kind is never prepared**. The ways out are all design work that S8 owns and may not find: (i) a skeleton of
about 3 rows (24 nodes, fits) that does not fill the viewport, which breaks I4b/the first-viewport rule; (ii) a
section budget above 35 for the list, which the 100 ms limit does not allow on the A12; (iii) several sections of
rows in a plain, non-lazy skeleton that the bind then replaces with the lazy list (it moves nodes: I4b); (iv) the
list kind is **not prepared in 0.5.0** and opens the ordinary way. S8's 2 days buy the list measurement (SECTIONS.md:
0.5 to 1 day, not yet done) and a decision between these, not a guarantee that a list kind ships prepared.

**What SECTIONS.md's "The list kind's bind" (#534) measured, and what it does to this choice.** The data's rows cost
the same prepared or not (**363 against 371 ms**, A12 estimate; Mac 31.6 against 32.3): the prepared row nodes are
thrown away at the data's arrival, so **preparing buys the skeleton at the tap**, 284 ms of guest work earlier
than the unprepared skeleton (and, for a fetch whose data arrives sooner than that, up to 284 ms on the rows), and
does not shorten the rows' own cost. And **3 rows per frame do not fit the 100 ms limit** (118-138 ms for steps of 3
rows); 2 rows per frame **would** fit (about 80 ms, estimated and not measured: scaled from about 7 ms on the Mac; the
one 2-row step that was measured, the last, took 97 ms, and a first step also pays for removing the four sections). Read it before choosing between (iii) and (iv): the
choice is the reveal for list screens, not the bind.

### 8.2 S1: what it builds (a coding session starts from this section alone)

**S1 status (2026-12-22): built, draft PR `feat/nf5-b2-s1-entry`** (entry machinery, simple kind, park check, `keliver-nav-core-frame`; usage in [`S1_USAGE.md`](S1_USAGE.md)); where it differs from the text below: a fourth frame hook (`DeclaredEntry`), `LocalKeliverNavEntryLoopContext` (public, under its own test-only opt-in `KeliverNavTestingApi`), no `PausableComposition`, inline entries are not parked, a pop before the bind applied parks with an empty record (4.2), a park also respects the cap of two prepared kinds, a kind dropped during a tap or a park check is prepared again only by B3 (see the PR).

**S6 status (2026-12-22): built, draft PR `feat/nf5-b2-s6-reveal-guest`** (`RevealEngine`, `KeliverNavReveal`, `RevealChannel`, `KeliverNavController.attachRevealChannel`; `RevealEngineTest` is T12; the host half and the wire are B4's).
**All of it is `internal` in keliver-nav; the public API equals main's.** What B4 makes public, and how: exactly what `keliver-nav-core-frame`'s hook needs to read the guest's half, as **non-data classes with `KeliverNav…` names** (a `data class` freezes its constructor, `copy` and `componentN` in the dump, so a later field would break it), reached through that hook and not through the controller apps use (no public `attachRevealChannel`). The container's composition reads `KeliverNavReveal.wire`, which is snapshot state that already includes the pending answer, so the answer and the entry's new state leave in one batch (3.2); `RevealChannel.publish` is a convenience for tests and need not be public. **Not built in S6, and no later slice owns it yet: B4 builds 3.2's debug failures** (`otherKind` fails loudly in a debug build, and the `lateBind` warning, 3.2's text on the guest's answers), since both need the host's `revealsPrepared` marking.

**Gate slice status (2026-12-22): built, draft PR `feat/nf5-b2-s4-gate`** (option (b)'s 0.5-day "public gate and driver", with the listener): `KeliverNavPreparationGate`, `controller.preparationGate`, `pendingCalls`, `discardAll(reason: KeliverNavDiscardReason)` (memory pressure or background only), `KeliverNavListener` (a throwing listener is caught and reported once in debug) (replaces the internal `log`), `tooSlow` (a call over 2 x the limit); all behind `ExperimentalKeliverNavApi`, api dumps additions only. A closed gate waits on a snapshot read of its own answer (it does not poll frames); the gate may be asked more than once per call, never during one. B3 can start against it.

**S4 status (2026-12-22): built for the simple kind, same PR:** the per-visit show counts (`LaunchedOnceShown` and `LaunchedWhileVisible` per visit, `LaunchedOnReturn` after a visit's first show; the three are keyed on the entry's epoch, which is also what stops them being a park-check leak) and the docs half (the KDoc of the three and of `KeliverNavPrepare`, `SCREEN_ARCHITECTURE.md`'s "Style B in a prepared kind"). **Not in it, still S4's:** `dataArrives`' check (S5's generated test), the per-visit helpers (`rememberPerVisit`, `rememberSaveablePerVisit`: public API over the epoch local this PR adds internally, about 0.5 day), and the host-side `nav.parked` / `nav.disposed` counts of 3.5 (templates, S10: the guest listener here is the guest's view, the host's counters come from the container's wire).

**S10 status (2026-12-22): built except the host counts and I4b's host side, draft PR `feat/nf5-b2-s10-templates`** (stacked on #546).
- **The reference app did not use keliver-nav** (the brief's fact, with the lines): `app/.../logic/InventoryApp.kt:10-17` switches on
  `InventoryState.selectedId` (`InventoryState.kt:48`, set by `open` at `:63`, cleared by `back` at `:64`; the presenters call them,
  `InventoryPresenter.kt:24`, `ItemPresenter.kt:24`), and `device/Main.kt:51` mounts it. **The smallest change keeps `KeliverNavHost`
  untouched** (no library change at all): the 0.5 port's own `logic/InventoryApp.kt` (a port file, `lm_port_files`) runs the same two
  screens in a plain `KeliverNavHost`, with the open and the back going through the controller and `InventoryState` in the same click, so the presenters,
  the texts, E1 to E10 and the legacy route are as they were. With no retention provided (the shipped default) the host composes only the top
  entry, as the old switch did, and `selectedId` and the controller move together, so back, the list's search text and quantities
  (state remembered above the host), and a code swap (the guest restarts at the list) behave as before. No existing row's expectation had to change.
- **A finding the templates would have hit, now fixed in the library:** `KeliverNavDefaults(hostFrame = CoreKeliverNavFrame)` looked for
  `retainedContainer@1` only (`hostFrameFeature` defaults to it), which no 0.5 template declares (it declares `@2`), so the frame was never
  chosen and the kinds never active, silently; the first version of this slice made every adopter write
  `hostFrameFeature = KeliverHostFeatures.NAV_RETAINED_CONTAINER_2`. With `hostFrameFeature` left at its default, a frame that is a
  `KeliverNavKindFrame` is now chosen on a host that declares `@2` or `@1` (no API change; `KindActivationTest`), and the app names no
  feature. Kinds that are declared and can never be active are said once in debug, with the reason and the fix (S1_USAGE.md).
- **Hosts:** both 0.5 templates already declared `@2` since B0; `HostFeaturesTemplateTest` now holds it both ways (declared and not rendered fails,
  rendered and not declared fails, with the check's own two failing cases asserted), and the 0.4 line stays at no features.
- **Guest template:** the starter has no navigation, so nothing is added to it; S1_USAGE.md's "What an app adds" is compiled in CI.
- **Host-side counts (3.5's row), NOT done, wire not changed.** The container's renderer sees, per entry, `key` (an opaque entry id),
  `state`, `epoch` (`ExtraRetainedEntry`), and the entry's removal. It does **not** receive the kind's id (so `nav.parked(kind)` cannot be
  per kind) nor `leaked` (a park-check disposal is a removal like any other). The host could count `Shown -> Prepared` transitions as parks and
  removals of a state-declaring entry as disposals, with no kind and no leak flag. Carrying them needs two new `ExtraRetainedEntry` properties
  (`kind: String`, and a `dispose reason` the guest sends before it removes the entry), a core extras level bump with the lock reset (MS4-23's
  manifest gate, one C3a line more), the host renderer, a `KeliverHost` listener and B-9's script: **about 1 day** (0.5 schema and lock, 0.5 host and
  listener); or **0.5 day** for the kind-less, leak-less count. Until then the guest's listener has both, and the reference app shows its
  counts as a line of text in the prepared mode, which the kind rows read.
- **The reference app's kind:** `ItemKind` (a simple kind with `samples`), prepared from the list by `KeliverNavPrepare` once the list is on
  screen, **only when `NF5_PREPARE_ITEM_KIND` is true** in `device/Main.kt` (false as shipped; only the two dispatch-only rows switch it on, in
  their own work copy). Its generated tests are **not** run from the app: `keliver-nav-testing` is a JVM module that is not published
  (so not on the local-maven route) and the app's guest is Kotlin/JS; moving them needs the module published and a JS-capable harness
  (about 1 day with S5's `assertShellLayoutStable` host half).
- **The rows:** `ci/nf5/android-kind.sh` (reference-app.yml, input `nf5_kind`) and `ci/nf5/ios-kind.sh` (ios-host.yml, `nf5_kind`), by hand
  only, local-maven only: prepare, tap, the detail shown with its own data, Add 1, back (parked 1, disposed 0, leaked 0), another item
  with its own data only, back (parked 2). Texts and counts, no wall time. **I4b's host half is not asserted:** neither XCUITest nor
  UI Automator can tell that the host's widgets are the same objects, and the host logs no creation count; it needs a debug counter in the
  host template's timing configuration (about 0.5 day) and a log line for the row to read. **Not run on an emulator or a simulator by the author.**

S1 is the entry machinery and the **simple kind** in keliver-nav, with B0's real container as the host. It is **the
same under option (a), (b) and (c)'s successors**: nothing in it is about sections, a presenter, events or shared
state. Estimated 4.5 days: the machinery and the park check 1.5; kinds API and controller 1; frame hooks and the new
module 1; host gating, the inline path and the driver 0.5; tests 0.5 on top of those each slice's own (the tests
are priced in the slices).

**Files (package `dev.keliver.nav`; `internal` unless a name says public):**

- `entry/HeldDispatcher.kt`, `entry/EntryApplier.kt`, `entry/EntryComposition.kt`: the spike's classes
  productized (from `b1Guest/EntryComposition.kt`), with R-release (a dispatcher armed to release after its
  composition's bind recomposition applies; `hold()` in the pop's task) and **no start classification**.
  `entry/EntryLoop.kt` (2026-12-24) runs a composition's recomposer, in the guest's frames or at once (a tap before the park composed).
- `entry/ParkRecord.kt`: the park check of 4.2: at `holdAll()`, and again when a park is told a frame late, the
  record of active **coroutines** (not bare `Job()`s) under each composition's effect job; at "every composition has composed the park", the count of
  recorded ones still active.
- `entry/KindEntry.kt`: the entry. `route: A?` and `epoch` as snapshot state (written in one snapshot), `phase`,
  and **`compositions: List<EntryComposition>`**, a list with a role per element (S1 fills it with one).
- `entry/PreparationPlan.kt` and `entry/PreparationDriver.kt`: the plan is an internal list of calls (S1: C0 the
  entry start, C1 the content); the driver runs **one call per frame** with an always-open internal gate. The
  *public* gate is not in S1.
- `entry/KindController.kt`: `kindEntries` (at most one per kind, `maxPreparedKinds` = 2), `prepare(kind)`,
  `discard(kind)`, bind, park, drop (a tap during a preparation), `bindOnlyComposedParks`; the fresh-open and
  tap-during-preparation **inline** composition for the simple kind (the one place the inline path is priced).
- `KeliverNavKind.kt` (public): `KeliverNavKind<R : Any, A : R>` with a **private constructor** and the factory
  `KeliverNavKind.simple<R, A>(id, match, paneTitle, dataArrives, samples, revealable, content: @Composable (A?) -> Unit)`
  on the companion, every parameter with its final type and default now (`paneTitle: (() -> String)?`, `samples: List<A>`,
  `revealable: Boolean`): adding a parameter later breaks binary compatibility;
  `KeliverNavDataArrives { Arguments, Cache, Fetch }`; `@Composable fun Destination(route: A)` (the inline path); an internal
  sealed `KindPlan` whose only S1 member is the simple plan.
- `KeliverNavKinds.kt` (public): `KeliverNavKinds(vararg kinds)`; a new overload
  `KeliverNavHost(controller, kinds, content)`, and `kinds` on the full overload (`retention`, `entryRetention`) as well,
  non-null, so that `KeliverNavHost(nav, null)` still resolves to the retention overload; `KeliverNavPrepare(controller, kind)`.
- `KeliverNavKindFrame.kt` (public, experimental): **`KeliverNavKindFrame : KeliverNavHostFrame`**, a *new*
  interface with four kind hooks (S1 built a fourth, `DeclaredEntry`): `KindEntry(entryId, state, epoch, hostBack, onNode)`;
  `DeclaredEntry(entryId, state, epoch, hostBack, content)`, the entry of a BOUND or inline kind route, whose content the
  main composition itself composes; `EntryContent(content)`, the entry's slot for child widgets (the spike's
  `EntryChildren`, which `EntryComposition` wraps around its content: the slot belongs to the core schema, so keliver-nav
  cannot emit it); and `EpochRoot(epoch, content)`.
- `NavEntry` (`KeliverNavController.kt`, today an internal `data class(id, route: R)`) stops being a data class (identity
  equality) and its `route` becomes `mutableStateOf`. A `KindEntry` owns one `NavEntry`, whose id survives park and unpark
  (the `SaveableStateHolder` key, T10); that `NavEntry` is added to `entries` at the bind and removed at the park.
- Edits: `KeliverNavController.kt` (`NavEntry` as above; the kind branch of `navigate`; `pop`,
  `popToEntry`, `replaceAll`, `replaceStack` dispose or park kind entries; NF3's `prepare(route)` untouched),
  `KeliverNavHost.kt` and `KeliverNavHostBack.kt` (a kind's route is handled **before** the content lambda, only
  when `hostFrame is KeliverNavKindFrame` **and** the host declares `KeliverHostFeatures.NAV_RETAINED_CONTAINER_2`
  (`retainedContainer@2`; today's defaults check only `@1`); otherwise the lambda runs and `Destination` composes inline: I8).
- **New module `keliver-nav-core-frame`** (guest targets, published, api dump): `CoreKeliverNavFrame :
  KeliverNavKindFrame` over the core schema's generated `ExtraRetained`, `ExtraRetainedEntry` (state, epoch) and
  `ExtraContentEpoch`, with the two schema-specific guest composables the spike had in gatea (`SubcomposedEntry`,
  `EntryChildren`); depends on keliver-nav and `keliver-compose-core-compose`.

**Public API S1 adds:** `KeliverNavKind` (+ `simple`, `Destination`), `KeliverNavDataArrives`, `KeliverNavKinds`, the
`KeliverNavHost` overloads, `KeliverNavPrepare`, `KeliverNavKindFrame`, `CoreKeliverNavFrame`, all behind ONE opt-in
annotation. **Not in S1:**
sections, `Slot`, presenters, events, the state composition, the ordered clock, the public gate, the listener,
per-visit helpers, generated tests, the reveal engine, the portal.

**Tests:** keliver-nav `commonTest`: `HeldDispatcherTest` (T1: held, release after apply, per-composition queue),
`ParkCheckTest` (T6: the six named tests of 4.2 and `aRememberedCoroutineScopeWithNothingLaunchedIsNotALeak`),
`KindEntryLifecycleTest` (prepare, bind, park, unpark, drop at a tap, discard, `bindOnlyComposedParks`;
`aPreparedSimpleKindRunsNoEffectBeforeTheBind` (I6); `aParkedSimpleKindRunsNothingUntilTheNextBind` (inert after a visit)),
`KindInlinePathTest` (T9; the simple kind's tap during a preparation composes inline), `KindApiTest` (T10: `A?`,
equal-kind rebind keeps the composition), `KindOldHostTest` (T11: no extras on a host without `@2`; a guest with no
kinds is byte-identical). `keliver-compose-core-composeui` `jvmTest`: `KindEntryEpochTest` (T2 for one composition:
I14 with both orders of main and entry on **B0's real container**, revealing and non-revealing;
`aBoundSimpleKindKeepsItsPreparedHostNodes` (I4b: the same host widgets before and after the bind)). **The spike's tests:**
`B1EntryLifecycleTest` (7) and `B1SubcompositionTest` (7) move to keliver-nav `commonTest` in S1; the single-composition cases of
`B1EpochRuleTest` (6) move to `KindEntryEpochTest`; `B1RevealProtocolTest` (23) stays for S6 and B4, `B1SectionsTest` for S2.
The new module: a unit test per hook. `apiCheck` for keliver-nav and the new module; `spotlessCheck`; the iOS compile of keliver-nav
is unchanged (existing targets).

**How S1 is kept identical under every option, and nothing baked that S2 would have to break:**
1. `KeliverNavKind<R, A>` has **two type parameters**; the presenter's and events' types `V` and `E` appear only
   on S2's factory (`sectioned<R, A, V, E>`), which **returns the same `KeliverNavKind<R, A>`**: adding them later
   changes no S1 type.
2. The constructor is **private** and S1 ships one factory; S2 and the later presenter overload are **new
   factories/overloads**, additive in the api dump.
3. A kind's behaviour hangs on an **internal sealed `KindPlan`** and an entry's `compositions` is a **list with
   roles**: S2 adds a plan and more list elements, with no change to `KindEntry`'s public face (it has none).
4. The frame hooks are a **new interface** `KeliverNavKindFrame`; S2's section hook goes in a further sub-interface
   (`KeliverNavSectionFrame : KeliverNavKindFrame`), so no S1 implementor gains an abstract member. `CoreKeliverNavFrame`
   later gains a supertype, which is compatible.
5. `simple`'s content signature `(A?) -> Unit` is final; a presenter is an **overload** with a different content
   type.
6. **Acceptance for S2: the `apiCheck` diff against S1 is additions only.** A removal or a changed signature in
   that diff means S1 baked something in.

### 8.3 Order, and the seam with B3 and B4

```
B0, B0b (built) ─► S1 ─► S2 ─► S5 ─► S9 ─► S10 ───────────┐
                    │     └─► S7                            ├─► B2 done
                    ├─► S6 ──────────────────────────────┤
                    └─► S4 ──────────────────────────────┘
  B3 can start after S2's public gate (under option (b), after the 0.5-day gate slice); it adds the touch-down wire
  B4 can start after S6 (the guest's reveal engine and RevealChannel) and S1
  S3 and S8 after the A12 follow-up and the list measurement
```

Track A is one agent in `keliver-nav`, so the order is **S1 first (identical under every option)**, then S2, S6,
S4, S5, S9, S10, S7, then S3/S8 as unblocked; under option (b) S2, S3, S8 and their parts wait.

## 9. Scope options (for the owner)

The three scopes, each with its cost, what a user feels, and what it gives up. **Option (b) narrows two things the
owner decided** (the 2026-12-20 ruling that heavy and list kinds are prepared in sections, and "0.5.0 keeps the
full scope"), so **it is the owner's to choose**, not this note's.

| | **(a) All of B2** | **(b) The simple kind now; heavy and list later** | **(c) Defer B2** |
|---|---|---|---|
| What is built | S1 to S10 | S1; S4 (simple subset); the simple kind's generated tests; S6; the public gate and driver; the portal for simple kinds; S10; S7 | nothing now |
| Agent-days | **19.5** (S3 +1 if needed) | **12.0** now; heavy and list later **about +9.5** (7.5 for the rest of (a), +1 re-entry, +1 for S3) = 21.5 in all | **0** now |
| What a user feels: **simple screens** | opened natively: R0's reachable-in-principle result (G 22.4 of 25, P 87.9 of 100 ms) and R1's reveal (shell first draw 13 / 26.5 ms against native's 35.7 / 55.9) | the same | the ordinary open: none of R0/R1's gain ships |
| **heavy screens** | revealed shell at the tap (R1: 12 / 32.4 ms against 41.2 / 98.8); tap to data about **190–230 ms** in place against about **440** for an ordinary open (estimates, 3.3) | the ordinary open: about **440 ms** tap to data, no reveal | the ordinary open |
| **list screens** | prepared only if S8 finds a list kind that fits the call budget (8.1); otherwise ordinary. SECTIONS.md "The list kind's bind" (#534): the rows cost the same prepared or not (363 against 371 ms, A12 estimate), so preparing buys the skeleton at the tap (and, for a fetch whose data arrives sooner, up to 284 ms on the rows); 3 rows per frame do not fit 100 ms, 2 **would** (about 80 ms, estimated and not measured; the one 2-row step measured took 97 ms) | ordinary | ordinary |
| What it gives up | nothing of the rulings | the 2026-12-20 ruling for heavy and list, and "0.5.0 keeps full scope", **for 0.5.0** | NF5 (B) in 0.5.0; the plan's (B) half |

**Option (b)'s slices, checked and corrected** (the review's list was S1 4.5, S4 1, the simple kind's generated tests
1, S6 1.5, gate and driver 0.5, portal 0.5, S10 1.5, S7 0.5 = 11): **two corrections**, the simple kind's generated
tests are **1.5** (the seven generated tests share one harness whose `assertShellLayoutStable` is about a day by
itself, so a simple-kind subset is not 1/2 of S5's 2) and the portal for simple kinds is **1** (a kind declaration
is a new top-level construct with a content lambda taking `A?`; 0 RawCode needs its recognizer and a real-screen
round trip, whatever the kind). **(b) = S1 4.5 + S4 1 + tests 1.5 + S6 1.5 + gate/driver 0.5 + portal 1 + S10 1.5 +
S7 0.5 = 12.0** (12.5 under Q9(a)). Not in it: the presenter overload (+1, so a simple kind follows 3.3's author
rules), sections, `Slot`, S5's budget tests, S8. S1 is the same slice in (a) and (b), so choosing (b) now and (a)
later wastes none of it (8.2).

## 10. For the owner

### 10.1 Decided in the note (so not questions; each with one sentence why)

- **Q1 (decided: `A?` is the shell).** The kind's content and sections take `route: A?` and there is no `DetailShell`
  route value, because the stack never holds the shell (only the entry's route state does) and `A?` makes the
  one-call-site rule the only thing the types allow; it changes 3.4's text and example, which B2's docs rewrite does.
- **Q2 (decided: R-release).** Held effects release after the bind's recomposition applies, because it is the only
  ordering under which an effect composed for the unbound key can never run, at the cost of the load starting one
  frame (about 16 ms) later than in the click's task, which is still no later than a fresh open's.
- **Q4 (decided: a rule for every kind).** `assertFillInPlace` fails a section that creates or removes more than
  the call budget's nodes at the bind or the data's arrival, because the 99-node cost (241 ms in one call, 79 to
  115 ms in place) applies to both and the in-place fill is the one lever that cuts it.
- **Q6 (decided: debug error plus run-time fallback).** A skeleton that does not place a declared section makes
  the kind unpreparable (inline open), a late placeholder is counted and held Pending by the host, a `Slot` in a
  lazy item is a debug error, and two preparations in a row with a call over 2 × the limit mark the kind `tooSlow`
  for the session, because each applies the owner's "not prepared, opens the ordinary way" rule at run time and each
  is counted. As built (S4): the time is the frame callback that runs the call, not the emit that applies its nodes;
  when the slow call was the LAST one, the finished entry is kept for the next tap (an unfinished one is dropped and
  the kind prepared again under the usual policy).
  **Amended 2026-12-23 (the maintainer; this text is ours, not the owner's): two strikes, not one.** On the second dry
  run of the A12 kit one call took 296 ms because the machine was busy (usually 50 ms), and all 22 later opens of the
  kind went the ordinary way; a phone has such moments (a cold start, a garbage collection, another app). A
  preparation with a slow call is one strike; a preparation that finishes without one starts the count over;
  the second strike in a row marks the kind. The second try waits for the NEXT quiet period (a slow call that drops the
  entry closes the idle gate, as a guest change does): a retry one frame later would land in the same busy moment.
  `prepareTooSlow` is reported for every slow call, with `marked` true once, at the mark. No new setting.
  **The A12 counted (2026-12-24, 5 launches per arm, a fresh preparation for each of 20 opens): two is enough.** A *simple* kind had
  ONE slow call per launch, always at the same open: 224 to 257 ms before open 12, 258 to 302 ms before open 11 with the reveal, the
  others 105 to 150. It was not marked: all 85 counted opens of each arm were prepared. That call is QuickJS's **cycle collector**, not a
  busy phone and not the kit (read from the pattern and the engine's rule, not traced on the phone): it runs on an allocation once the heap has grown by half since the last run, so on the same open of every launch, and it adds
  110 to 185 ms to whatever allocates then. The heavy arm, which prepares nothing, shows it as one open 150 to 200 ms slower at open 12 or 13
  of every launch; `docs/GUEST_PROFILE.md` ("Memory growth per navigation") had predicted cycle 11 to 20 on the phone. A run needs many
  opens of garbage first, so two preparations in a row do not both hold one. The *heavy* kind (430, then 500 ms) was marked at its second
  preparation in every launch. The two sequences are tests (`theCollectorsSlowCallEveryDozenOpensNeverMarksTheKind`,
  `aKindWhoseEveryPreparationIsTooSlowIsMarkedAtTheSecond`).
  **The rule, in one place:** (1) a preparation with a call over 2 × the limit is one strike; (2) a preparation that finishes
  without one clears the strike; one that a tap, memory or the background drops half way neither adds nor clears; (3) two strikes in a
  row mark the kind for the session. A median of the last calls was considered and not taken: it needs three heavy preparations
  before it knows, and a tap may wait behind each.
  **Amended 2026-12-25 (review of #589; ours, not the owner's): the mark does not outlive a return to the front.** The limit is
  wall-clock time: a phone about twice as slow as the A12 would lose prepared screens at its second preparation, for as long as
  the guest lives. A return to the front (the host's signal, so only under `KeliverNavIdle`) clears every mark and strike.
  "For the session" in (3) and above means until then.
- **Q7 (decided: keep 2 kinds, measure in B5).** `maxPreparedKinds` stays 2 because memory per prepared entry is
  unmeasured and the owner's 2026-12-05 rule defers size measurement to one run before 0.5.0.
- **Q8 (decided: the section's own composition writes the epoch it read, in the same batch).** The host does not
  care who writes it, and this is the only variant with the atomic "epoch with content" property (5.2).

### 10.2 Questions (answer yes or no; each has the options, their cost, and a recommendation)

**Scope (was Q11).** Which of section 9's options for B2: (a) all of B2, **19.5 agent-days**; (b) the simple kind now,
**12.0 days**, heavy and list later at about +9.5; (c) defer. (b) **narrows the owner's 2026-12-20 ruling and "0.5.0
keeps full scope"**. *What a user feels:* section 9's table (simple screens the same under (a) and (b); heavy about 190–230
ms against 440 ms tap to data under (a) only). **Recommend (b)** while the redesigns of this round (shared state, the
list budget) are checked, with S1 first either way. *Yes = (b); say "a" to keep full scope.*

**Q3. How are heavy and list kinds judged? Split by how their data arrives.** Not by G ≤ 25 (R0: heavy is out of
reach for it). *Why it matters:* the guest cost of the data (99 nodes) is 241-250 ms as a bound shell and 79-115 ms
filled in place (A12 estimates). Only matters under scope (a), or later under (b).
- **Q3a: kinds whose data is in the route (`Arguments`).** Judged by **B-2** (target ≤ 150 ms, expected 225-275,
  a miss the plan already expects) and **B-2r** (shell within native's first draw + 16.7 ms; met in R1).
  (a) **Prepare them, with the in-place rule**: tap to data about **190–230 ms** against about **440 ms** for an
  ordinary open (estimates: R0's floor step 111–114.5 + the in-place bind 79–115, against the floor step + the
  328 ms composition); cost: the loading look is not "a bar that becomes a Text". (b) Do not prepare them: they
  open the ordinary way (about 440 ms, no reveal). **Recommend (a).** *Yes = prepare heavy Arguments kinds, in place.*
- **Q3b: kinds that fetch (`Fetch`).** Judged by **B-1f** (shell within native's + 16.7 ms, met in R1; **data within
  native's + 100 ms**). The arrival costs 79 ms (in place, one frame), 115 ms (in place, six sections) or 241 ms
  (bound shell): in place is on the edge of +100, the bound shell misses. (a) **Prepare them, in place, and let
  the A12 follow-up's B-1f arm decide** whether the arrival needs `PerFrame` or a smaller section count (S3,
  +1 day); (b) prepare only the shell and bind the data **paced** from the start (S3 required, +1 day); (c) do
  not prepare heavy `Fetch` kinds. **Recommend (a).** *Yes = prepare heavy Fetch kinds in place and judge them
  by B-1f on the A12.*

**Q9 together with MS4-40's Q1 (one question, one answer): when does the spike leave gatea?** (a) after B2's S2: no
throwaway, but gatea and its iOS CI link stay until B2's second week, and MS4-08, C2, C14 and the A12 re-baseline
wait; (b) **pay about 1 day now** (MS4-40's S2 retargets the spike to the core group in a bench module; B2's S1 and
S2 replace it later; S7 shrinks by 0.5); (c) never. **Both notes recommend (b)**, because the plan has MS4-08 and
C2 behind MS4-40. *Yes = spend the day (b).* (For B0b, already assumed: sections fold into `retainedContainer@2`.)

**Q12. Gate B-3 (a tap while a preparation call runs: "no slower than open without preparation").** The tap waits
for the running call first (66 ms measured, 100 ms budget), so a tap that lands inside a call costs about **394–428 ms
against 328 ms** (3.2). B-3 holds **only with B3's touch-down pause** (a finger-down stops new calls; a running
one ends inside the 50–150 ms the finger is down); a tap with **no touch-down** (TalkBack double-tap, switch access,
a touch shorter than the call) can still pay up to about 100 ms more. Options: (a) **read B-3 as "a tap preceded by a
touch-down"**, measured after B3, and report the no-touch-down case separately; cost: a narrower bar; (b) keep
B-3 as written and accept that B2/B3 cannot meet it for non-touch taps (a waiver for them); (c) tighten the call
limit to bound the wait (SPEED.md: 75 ms is not supported for heavy). **Recommend (a).** *Yes = read B-3 with the
pause.*

**Quick yeses.**
- **Q5.** A guest-side shimmer in the loading UI is a started coroutine, so a pop before the data arrives disposes
  the entry and loses the fast back: (a) **a rule: the loading UI's indicator is a host-side widget**; (b) a
  `ParkSafe { … }` scope the check does not count (more API; an author can hide a real leak in it). **Recommend (a).**
- **Q10.** One new published guest module `keliver-nav-core-frame` holds the stock core-schema frame:
  (a) **new module**; (b) inside `keliver-compose-core-compose` (it would depend on keliver-nav); (c) copy per
  template (today's way). **Recommend (a).** S1 builds it.

## 11. What was not done, and risks

- **Nothing was run.** Every number is a Mac measurement from SECTIONS.md, SPEED.md or README times 11.5
  (the estimate runs 4 to 6% under the measured p90), or an estimate by this note where it says so (tap to data).
  The A12 follow-up (README (a) to (d)) is the evidence B2 should consume before S3, and should add B-3's inline
  arm (including the host's removal of the half-built entry) and the arrival costs of 3.3 (B-1f).
- **B0b is built (#526, final contract at head `c9128433b`).** Sections 4.1 and 5.2 follow it (the host registers a
  section when it composes it; a late section through a batch makes the entry `Pending`; a lazy-item section is the
  one case drawn for a frame at 0; sections must not be lazy). If its fixes change that, those sections change and
  the rest does not.
- **Design left in S2 and S8:** the epoch-write mechanism (5.2); whether the global snapshot's apply notification
  propagates between the ordered clock's ticks (2.4); and S8's list budget (8.1), which may end as "the list kind
  is not prepared". All named, not solved.
- **What the park check cannot see** (4.2): detached `launch(Job())`, app-wide scopes, `NonCancellable` work
  after a cancel.
- **Unmeasured:** the state composition's frame cost; the sections' overhead at arrival with a model read; the
  host's removal of a half-built entry in the tap's frame; a tap landing inside a preparation with the pause on
  (A12 follow-up (a)); the host's cost of applying N batches in the reveal; `heavy=2`; iOS; nested sections.
- **`rememberSaveable` across compositions** (2.3) and **the model's versioning and events** (2.4) are design risks
  the spike did not exercise.
