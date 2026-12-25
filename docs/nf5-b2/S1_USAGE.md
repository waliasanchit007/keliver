# Prepared screens in keliver-nav, S1: the simple kind

**Status: experimental** (`@ExperimentalKeliverNavApi`). The design is [`DESIGN.md`](DESIGN.md); this is what S1 (its
section 8.2) ships and how to use it. An app that declares no kind behaves exactly as before.

## What it is

A **kind** is a destination that can be prepared: composed, hidden, before its tap, and **bound in place** to the route at
the tap. The tap then composes nothing: it writes the route and an epoch in one snapshot, and the entry's compositions,
and the host's widgets under them, are the ones that were prepared. S1 has the **simple** kind: one composition, composed
in one go.

```kotlin
val ProfileKind = KeliverNavKind.simple<Route, Route.Profile>(id = "profile") { route ->
  ProfileScreen(route?.userId)       // route is null while the screen is the shell
}

KeliverNavHost(controller, kinds = KeliverNavKinds(ProfileKind)) { route ->
  when (route) {
    Route.Home -> HomeScreen()
    is Route.Profile -> ProfileKind.Destination(route)   // composed here only when nothing was prepared
  }
}
KeliverNavPrepare(controller, ProfileKind)               // on the screen that opens it, once its data is there
```

Provide `CoreKeliverNavFrame` (`keliver-nav-core-frame`) as the host frame of the app's `KeliverNavDefaults`, so the host's
retained container can declare entry states. keliver-nav picks the host feature itself: a kind frame is chosen on a host that
declares `retainedContainer@2` (every 0.5 host template) or `@1`; the app names no feature.

## What an app adds (a 0.5 starter has no navigation)

The 0.5 templates do not add navigation to the starter: `keliver-init`'s guest is one screen, the scaffolders write no
`keliver-nav` dependency, and an app that has no second screen has nothing to prepare. The hosts side is done: both 0.5 host
templates (Android and iOS, `HostFeatures.kt`) declare `keliver.nav.retainedContainer@2`, and a test holds that to what the
host renders (`HostFeaturesTemplateTest`, both ways). An app that adds navigation and a prepared screen adds this to its guest
(dependencies `dev.keliver:keliver-nav` and `dev.keliver:keliver-nav-core-frame`, both on the app's `keliverVersion`):

```kotlin
sealed interface Route {
  data object Home : Route
  data class Detail(val id: String) : Route
}

val DetailKind = KeliverNavKind.simple<Route, Route.Detail>(
  id = "detail",
  samples = listOf(Route.Detail("a"), Route.Detail("b")),   // the routes its generated tests open it with
) { route ->
  Text(route?.id ?: "")                                     // the screen; route is null while it is the shell
}

/** keliver-nav picks the host feature itself: retainedContainer@2 (every 0.5 host declares it) or @1. */
val NavDefaults = KeliverNavDefaults(hostFrame = CoreKeliverNavFrame)

@Composable
fun App() {
  val nav = rememberKeliverNavController<Route>(Route.Home)
  CompositionLocalProvider(LocalKeliverNavDefaults provides NavDefaults) {
    KeliverNavHost(nav, kinds = KeliverNavKinds(DetailKind)) { route ->
      when (route) {
        Route.Home -> {
          Text("Home")
          KeliverNavPrepare(nav, DetailKind) // on the screen that opens it, once its data is there
        }
        is Route.Detail -> DetailKind.Destination(route)
      }
    }
  }
}
```

That code is compiled in CI: it is `keliver-nav-testing`'s `UsageDocTest` (between its `begin` and `end` markers), and the same
test **compares this block with the compiled text**, so the two cannot drift. It also checks that the defaults choose the kind
frame on a host that declares `@2` alone, on one that declares `@1` alone, and nothing on an older host. **The host feature is
not the app's to name:** `KeliverNavDefaults` looks for `@1` (the host-back wiring) for an ordinary frame, as ever; for a frame
that is a `KeliverNavKindFrame` it accepts `@2` (the entry states, which every 0.5 host declares and no 0.5 host's `TreehouseContent`
yet wires back for) as well. An app that names its own `hostFrameFeature` gets exactly that feature.

**The route is the data.** A prepared screen takes its item from its route (`route?.id`, null while it is the shell), and
nothing else says which item is on screen: not a selection held in state, not an argument captured outside the kind. The back
is only `nav.pop()`; the leaving screen keeps its item until the park, and the shell has none. The reference app's
`logic/InventoryApp.kt` (the 0.5 port, `reference/inventory/app-0.5`) is the worked example, with its `ItemPresenter` taking the
route's id:

```kotlin
val ItemKind = KeliverNavKind.simple<Route, Route.Item>(
  id = "item",
  dataArrives = KeliverNavDataArrives.Arguments,   // the item is in memory: the route's id is all the screen needs
  samples = listOf(Route.Item("bean-dark"), Route.Item("milk-oat")),
  revealable = NF5_REVEAL_ITEM_ROW,                // false as shipped: nothing is awaited, so there is nothing to reveal early
) { route ->
  ItemScreen(itemBindings(LocalInventoryState.current, route?.id, currentKeliverNavController<Route>()))
}
```

Preparation in that app is a flag (`NF5_PREPARE_ITEM_KIND` in its `device/Main.kt`, off as shipped; only the dispatch-only CI
rows switch it on, in their own work copy). Leave preparation off in an app until B3's idle policy exists.

### Everything an app writes for one prepared screen

An app author writes **nothing** for a screen that is not prepared: the screen stays ordinary Compose and `KeliverNavHost`
without `kinds` is the host it always was. For ONE prepared screen, on top of the app's own routes and screen:

| What the app writes | What it is for | Goes when |
|---|---|---|
| dependencies `keliver-nav`, `keliver-nav-core-frame` | the navigation and the stock frame of the core schema | never (an app with navigation has the first) |
| opt-in `ExperimentalKeliverNavApi` (one, for prepared screens and the retained stack) | the API is experimental | at stabilization |
| `KeliverNavKind.simple<Route, Route.Detail>(` ... `)` | declares the screen as a kind | never |
| `id = "detail"` | the kind's identity (listener, debug messages, tests) | could be derived from the route class (see below) |
| the route type in `simple<Route, Route.Detail>` | which routes are this kind: `match` is derived from it (a reified overload). `match = { it as? Route.Detail }` stays as an explicit argument for a kind that matches on more than the class (a tab, a flag in the route) | never |
| `samples = listOf(...)` | the routes its generated tests open it with; tests only | could move to the test |
| `dataArrives`, `revealable` (only when not the defaults) | how its data arrives; whether a reveal may show the shell first | never |
| `{ route -> Screen(route?.id) }` | the screen; `route` is null while it is the shell | never: this is the screen |
| `KeliverNavDefaults(hostFrame = CoreKeliverNavFrame)` and the `CompositionLocalProvider` around the host | which frame retains the stack; one place per app | could be a default of the host (B3) |
| `KeliverNavHost(nav, kinds = KeliverNavKinds(DetailKind))` | the one added argument of an ordinary host | never |
| `is Route.Detail -> DetailKind.Destination(route)` | the screen's inline path: where nothing is prepared, or the host cannot | could go (see below) |
| `KeliverNavPrepare(nav, DetailKind)` | says on which screen it is prepared, and when its data is there | when B3's idle policy prepares on its own |
| a test class of six one-liners (`assertInertWhenPrepared(kind, fixtures)` ...) | the gates: nothing runs before the tap, nothing leaks, the rebind is the same, the shell is a loading look | never (the scaffolder writes it) |

**A loop in the loading look is keyed on the visit** (the one thing here that is a rule of the content, not of the harness): an
animation that runs while the data is awaited (`produceState(0, loading, visiting) { while (loading && visiting) { ... } }`, with
`visiting = route != null`) must end at the park, because a coroutine still running at a park makes keliver-nav dispose the entry
(see "Rules for the content", below) and the next tap composes inline. The test cannot tell such a loop from a leak, and neither can
the park check; and writing the key costs one `route != null` in a loop the screen already has, so nothing is asked to be taken out.
What the app does **not** write: the host feature name (above), the frame's widgets, a shell route, a "loaded" flag, a
`LaunchedEffect` keyed so that the unbound key is harmless, the park or the dispose.

**What could still go, costed, not built:**
- **The `Destination` branch** (about 0.5 day, API addition): `KeliverNavHost` composes a kind's screen inline itself when the
  content lambda has no branch for the route. The cost to the author is an `else ->` in the `when`, which gives up the compiler's
  exhaustiveness over the routes, so it is a trade and not a pure win; today's branch is one line the compiler checks.
- **`id`** (about 0.1 day): the route class's name. Not done: the id is what a stored report and a listener key on, and a renamed
  class would change it silently.
- **`samples`** (about 0.5 day): from the test instead of the declaration. Not done: the scaffolded tests and the portal's reading
  of a kind both use the declaration's samples today.
- **`KeliverNavPrepare` and the defaults' provider** go with B3's idle policy (about 3 agent-days, its own plan).
- **The opt-ins** go when the API is stable, not before.

### Tests of a kind

`keliver-nav-testing` (not published yet, JVM only) has the generated tests. The reference app's kind is tested from **this
repository's build**: `InventoryKindTest` compiles the app's own 0.5 port files (`logic` and `screens`, copied into the test
build by `syncInventoryPort`) and runs the six assertions on the app's real `ItemKind`, `ItemPresenter` and `InventoryState`.
The one stand-in is `StyledText`, the app's generated component, which cannot be built here: the test draws it as a text, and
another test fails if the real file's parameters change.

What the six assertions see beyond the first round (2026-12-22): **a late answer** (item 7's request comes back after the kind was
rebound to item 8, and after item 8's own answer: nothing of 7 may show; and a visit left with a request out must still park);
**events that take arguments** (a `Checkbox`'s Boolean, a number, a string, and a `clickable`'s handle are fired with an argument
made up from the event's type, so a stale handler is found there too; an event it cannot type, such as one that sends payload words
before its handle, is listed in the output and in any failure, never skipped silently); **animated values in the loading look**
(the guest's frame clock is virtual time, so an animation of time is compared with the shell at the same phase; only a value that
counts FRAMES while no time passes keeps an exemption, printed); and **the per-visit effects** (`LaunchedOnceShown`,
`LaunchedOnReturn`, `LaunchedWhileVisible` pass when used as documented; a "screen viewed" fired for the shell, or twice in one
visit, fails: "once per visit" is a marker the TEST FIXTURE's fake sets on the calls it records, `KindCall.oncePerVisit`, never
something the app writes; a call without it may repeat, as a poll, an event logged for two rows or a call made again on
recomposition does). **`delay` is ordinary:** keliver-nav's `HeldDispatcher` is a `Delay` on the test's virtual time (on the
host's timer in production); a timer that ends while the entry is held resumes only at the release, and a park cancels it, so a
debounce in a kind's effect is tested as it runs. A kind that makes no request within the visit's 600 ms of virtual time (a longer
delay) skips the late-answer check, and the test's output says so. A handler of the app's own that throws is reported as that, not
as a wrong argument type, and listed. The animation comparison covers the shell's first phase only (the prepared shell's effects are
held, so it never moves on). A device-free check of the screen's own texts (the shell is a loading
look, the bound screen the route's item, the park leaves a shell again) is in the same file, and so is a test of the test: the
pattern the example used to teach (reading the state's selection instead of the route) fails `assertDataArrival`. The app's kind
is also exercised on a device by the NF5 kind rows (`reference/inventory/ci/nf5`), and the shape of a kind by `UsageDocTest`.

## Where it is on, and where it is not

Kinds are active only where the container can declare entry states: the host has a retention of depth 1 or more whose
frame is a `KeliverNavKindFrame`, **and** declares `keliver.nav.retainedContainer@2`. Elsewhere (an older host, the browser
editor, depth 0) the content lambda runs for every route and `Destination(route)` composes the screen inline: no extra
widget is emitted, and `KeliverNavPrepare` does nothing.

**When kinds are declared and can never be active, keliver-nav says so once** (in debug: `println("keliver-nav: …")` and
`KeliverNavController.kindController.debugErrors`, where #545 reports an app's own mistakes), with the reason and the fix: the
host does not declare `retainedContainer@2`; the frame is not a `KeliverNavKindFrame`; the retention's depth is 0; or there is no
frame at all (said when the app composes a `KeliverNavPrepare`, because an app that leaves preparation off provides none, on
purpose). It says nothing where inline is right: a composition that is bound to no host (the browser editor) and a host older
than host features declare no feature at all, so they are never reported.

A route whose kind has nothing prepared, or an entry still being prepared, is composed **inline** at the tap (an ordinary
entry; it is not parked afterwards).

## Rules for the content of a kind

- **Coroutines wait for the bind; plain effect bodies do not** (SHOW_BEFORE_COMPUTE I6). `LaunchedEffect`, `produceState`,
  `collectAsState`, a `snapshotFlow` and anything launched into a remembered scope are held while the entry is only prepared
  or parked, and start after the bind's recomposition has applied: an effect composed for the shell
  (`LaunchedEffect(route)` with `route == null`) never runs, and the effect for the real route starts about a frame after
  the tap. A **`DisposableEffect` or `SideEffect` body, and a `KeliverNavPrepare` inside the kind's content, run when the
  content is composed, at PREPARE time**, hidden, before any tap. Keep out of them what a user who never opens the screen must
  not have caused: analytics, a read that marks something seen or read, a request that changes the server's state. Put
  that in a `LaunchedEffect` keyed on the route.
- An exception thrown by a released effect is reported to the host exactly as one from the plain path is (the entry's
  effects take the host scope's `CoroutineExceptionHandler`).
- To keep one visit's data out of the next, use `val order = remember(id) { mutableStateOf<Order?>(null) }` with
  `LaunchedEffect(id) { if (id != null) order.value = load(id) }`. Not `produceState(null, id)`: a changed key restarts
  its producer but keeps its value, while `remember(id)` starts fresh in the same composition. State remembered with no
  route in its key survives the park.
- Work that needs the item: `route?.let { LaunchedEffect(it) { … } }`.
- **State that belongs to one visit but is not a function of the item: `rememberPerVisit {}`, `rememberSaveablePerVisit {}`**
  (opt-in, `ExperimentalKeliverNavApi`; each is the Compose function of its name, made fresh at every bind and park;
  `rememberSaveablePerVisit` takes Compose's `saver`). A parked entry is kept, so a plain `remember` holds what the user typed
  and which row was expanded into the next item's visit; write one of these for exactly that (a search box, an expanded row). A
  saved value comes back after process death as Compose's does (the visit that was live; restored whatever the inputs).
  **When `remember(route?.id)` is enough:** state that is a function of the item
  (`val order = remember(id) { mutableStateOf<Order?>(null) }`, above) is already fresh per item and says more; reach for the
  helpers only where the key would be the visit and not the item (the same item opened twice in a row is two visits). A screen
  that is not a kind's content, or is composed inline, has no visit, and each helper behaves exactly as `remember` and
  `rememberSaveable` do, so a screen can use them without knowing whether it is prepared. Not needed by a screen that declares no
  kind. They change a remembered value only, never the composition's identity, so no node is replaced.
- **Lists in a prepared entry (what the host does today).** A guest `LazyColumn`'s scroll state lives on the HOST (the guest's
  `LazyListState` is a mirror; the host's real state is `rememberLazyListState` inside the list's node). The node is kept while the
  entry is parked, so before this change a list the user had scrolled to item 7 opened item 8 at item 7's position: a simple kind
  does NOT refuse a list (nothing in keliver-nav or the host looked for one; the advice was only "use `remember(id)`"), and neither a
  fresh guest state (the wire `(0, 0, no command)` is the same as a finger-scrolled one, so nothing is sent) nor a changed initial
  value (the host's `rememberLazyListState` ignores it) would have moved it. **Now the host resets it at the park:** a kind
  entry's content sees the entry's declared epoch as `LocalEntryVisit`, and `LazyListStateWire.toCompose` keys the remembered state
  on it, so the list starts again at the wire's initial position at each bind and park (the entry is hidden at the park; within a
  visit the epoch is constant and the position is left alone). Nothing for the author to write (but see "A remembered lambda over a
  state" just below): a list is ordinary Compose, and there
  is no helper (`rememberPerVisitLazyListState` was removed). An entry of no kind is never parked and is not touched.
  `rememberLazyListState()`, `rememberScrollState()`, `rememberPagerState { … }`, the grids' and the other generated `remember…State`
  functions start fresh at the park too, on the guest: hoisted above `if (loading) … else LazyColumn`, item 8 reads 0 and opens at the
  top, and a product's photos open at the first one. What a row saved (`rememberSaveable`) before it was scrolled away is kept for its
  visit only; a row of the first screenful is still composed at the park, so what the user typed there needs the per-visit helpers
  above, as anywhere else in the screen. Limits: a state made without them (`remember { LazyListState() }`, or one held in a
  view model) is one object for every visit, and so is `rememberTextFieldState()`; make those with the item as key
  (`key(id) { rememberTextFieldState() }`). Tests: `EntryListResetTest`, `EntryHoistedListTest` (core-composeui).
  **A remembered lambda over a state needs the state as its key, in a prepared entry only.** The next item has another state object, so
  `val showTop by remember { derivedStateOf { list.firstVisibleItemIndex > 0 } }` goes on reading item 7's: on item 8 the button keeps
  what item 7 had and never changes, and nothing reports it. Write `remember(list) { derivedStateOf { … } }`. The same holds for a pager's, a grid's and a `ScrollState`, and for a `remember { snapshotFlow { … } }`; a
  `LaunchedEffect` takes the state as its key as always.
- **The screen's name for a screen reader: the kind's `paneTitle`, or your own, not both.** `KeliverNavKind.simple(…, paneTitle = {
  "Order" }, …)` puts that title on the content root while a route is bound (never on the shell or a parked entry), and the screen
  reader announces it once per visit. A screen that also sets `Modifier.semantics { paneTitle = … }` on its own root (or a
  `cachedFrame` marker's) is announced twice. A kind with no `paneTitle` sends exactly what it always did. Opt-in per kind.
- At a back the entry is **parked** (route null, held again) only if nothing from the visit is still running: a coroutine
  that existed at the pop and is still active when the park has composed (a collector under `LaunchedEffect(Unit)`, which runs
  once per composition and not once per visit, so use `LaunchedOnceShown` for what belongs to a visit and `LaunchedOnReturn` for
  what belongs to a return; or a launch in a remembered scope) makes keliver-nav dispose the entry, and the next tap composes inline. The check cannot see a
  coroutine launched in a detached job or an app-wide scope, nor `NonCancellable` work after cancellation.
- A pop before the bind's first recomposition (a back inside the guest frame after the tap) parks the entry: the visit ran
  nothing, so there is nothing to leak.
- **A tap right after a back binds the kept entry** (2026-12-24), however quick: when the content has not gone back to its shell yet, the
  tap does that first. It opens without the shell on screen (nothing is there to reveal) and costs the tap that one recomposition.
  An app writes nothing for it, and such a tap never uses up the drops a `KeliverNavIdle` allows.
- **A dropped kind stays unprepared.** A tap during preparation, a park check that disposes the entry, `discard` or
  `replaceAll` leave the kind with no entry, and `KeliverNavPrepare` prepares once, when it enters the composition: while
  the screen that calls it stays composed the kind is **not** prepared again (the next tap composes inline), **unless the
  controller's gate is a `KeliverNavIdle`** (B3a: `controller.preparationGate = KeliverNavIdle(ready = { data.isNotEmpty() })`).
  **What holds now (B3b, the host half, on a host that declares `keliver.hostSignals@1`: the 0.5 templates, Android and iOS):**
  a kind is prepared when the screen is `ready` (default `{ true }`; it must read snapshot state) and nothing in the guest
  changed for `quietMillis` (300), guest changes pushing the opening back by at most `maxWaitMillis` (1000), **and no touch is
  down and no fling runs** (the host observes every pointer of the content, a nested scroll included, and a lift stays
  "active" for two frames so that the fling it starts is running by then). **Touches inside the shipped overlays
  (`DropdownMenu`, `ExposedDropdownMenu`, `AlertDialog`, `BasicAlertDialog`, `ModalBottomSheet`, and the picker dialogs) are seen
  too**: each is a window of its own that the root observer never sees, so the generated renderer of a window has each guest
  widget in its slots observe the same input (a touch, a drag, a window that closes under the finger, two windows open). Nothing is
  written in the app for it. A menu's own scroll and a sheet's drag from its handle count as input while they move. What is
  not seen: the chrome Material draws around the guest's widgets (the scrim, a dialog's padding); a preparation call can still start then. A memory warning drops all kinds and holds for
  60 s or until the next return to the front; the background drops all kinds. The host sends these **only while an app has a
  gate installed** and only on a change (a tap is two messages, a fling two; while a touch or fling goes on the host repeats
  "active" every 10 s, and the gate treats 30 s without one as idle again, so a real two-minute hold still holds). **"Background"
  is the activity's lifecycle:** when one of the app's own native screens is on top, the activity is stopped, and that counts as
  background: every prepared kind is dropped and is prepared again when the app returns. **The bound of the race:** a
  preparation call that started before the "active" message arrives runs to its end (one call, about 100 ms of guest work);
  a click that comes in meanwhile can wait behind that one call and no more. **A screen whose scroll never stops** (an
  auto-advancing pager, an endless animation in a scroll container) keeps the answer "active", so nothing is prepared on
  it. **On a host without the feature** (0.4 hosts, an
  old 0.5 build) the gate sees none of it and behaves as in B3a: a call may start with a finger down, and memory and the
  background drop nothing. **Not measured on a phone yet (B5): what a message costs the guest, whether `lowMemory` (read at the
  input's idle, outside the frame) is the right reading on API 34 and later, and how a real fling and a real memory warning
  interleave with a preparation.**
  Turn nothing on in the reference app until B5. A dropped kind is prepared again at the next quiet period while a screen that asked for it is
  `Visible` and no entry of the kind is on the stack. Not prepared again: a kind marked too slow (two preparations in a row had a call over twice the limit, 200 ms by default; one
  slow moment only drops an unfinished entry, keeps a finished one, and the kind is prepared again; a preparation with no slow
  call starts the count over; `prepareTooSlow` is reported for each slow call, with `marked` true once for the mark; the retry waits for the next quiet period), a kind the app `discard`ed
  (until the screen that asked for it is entered again), a kind past its bound. Only **leaked parks** count for the bound
  (`maxReprepares`, 3 in a row, a clean park starts over); taps that drop the entry have a cap of their own (10, a
  successful bind starts over); memory, background, `discard` and the host leaving never count. Without the idle gate nothing
  of this applies: leaving and re-entering the calling screen is what prepares it again.
- At most two kinds are prepared or parked at once, a park included: a third kind's popped entry is disposed.

## What a simple kind has now, and what it does not (2026-12-22, after #543 to #546 and S10)

**Has:** the entry machinery and the park check (S1); the per-visit show counts (`LaunchedOnceShown`, `LaunchedWhileVisible`,
`LaunchedOnReturn`) and the guest's `KeliverNavListener` (`parked`, `disposed(kind, leaked)`, `preparedDropped`, `prepareTooSlow`)
and the public `KeliverNavPreparationGate` (S4); the guest half of the reveal, `RevealEngine` and `KeliverNavReveal` (S6); the
generated tests as functions an app's test calls (`assertInertWhenPrepared` and its siblings, S5, `keliver-nav-testing`, JVM,
unpublished); the portal reading and writing a simple kind's declaration with 0 RawCode (S9); the 0.5 hosts declaring
`retainedContainer@2` and the frame to name for it (S10, above); and a worked app, the reference app's item screen.

**Has, for an app that turns it on** (B3): the idle policy, `controller.preparationGate = KeliverNavIdle(...)`, with the touch-down,
memory and background signals from a host that declares `keliver.hostSignals@1` (the 0.5 templates do). Preparation stays **off by
default** in the reference app until it is measured on a phone (B5).

**Has, for a screen that awaits data and a row the app marks** (B4, 2026-12-22): the reveal. A 0.5 host template declares
`keliver.nav.reveal@1`, so a new 0.5 app needs no host edit; nothing reveals until the app marks a row, and **an app with kinds that
marks no row costs what it cost without the reveal** (the reveal's wire, the container's place and its pointer bookkeeping start with
the first marked row; the template gives the reveal's back its own local, so NF1's host back stays off). Everything an app writes
to reveal ONE screen, **in full** (nothing in the host, no listener, no template edit):

1. **The kind**, in which the screen's data arrives after the tap: `KeliverNavKind.simple(id, match, dataArrives = Fetch or Cache) { route -> … }`
   (`revealable` is true by default; `dataArrives = Arguments` means nothing is awaited, so there is nothing to reveal early).
2. **`KeliverNavPrepare(nav, OrderKind)`**, one line on the screen that lists the rows, once its data is there. **Preparation is off
   until this line is written:** without it every marked tap is counted `skipped[order:notPrepared]` and opens the screen the
   ordinary way.
3. **`.revealsPrepared(OrderKind)` on each row that opens it**, one modifier per row (`dev.keliver.nav.core.revealsPrepared`):

```kotlin
Row(Modifier.clickable { nav.navigate(Route.Order(id)) }.revealsPrepared(OrderKind)) { … }
```

4. **`Modifier.revealBack()`, only in a custom shell** with its own back button (`KeliverNavBackButton` and a top bar's
   navigation icon write it themselves).

Each is per screen and opt-in; Compose has none of them. **What could still go:** item 2, if a marked row turned the preparation of
its kind on by itself; it cannot be done from the modifier (a modifier function is not composable and runs in helpers and `remember`,
so it knows no screen to prepare for), it would need an owner and lifecycle per row, a hold that survives a lazy list's rows leaving
and the choice of which kinds win under the limit of two. Costed at about one agent-day, not built (`docs/nf5-b4/DESIGN.md` 4f).
The kind must be `revealable` and its data must really arrive after the tap; the reference
app's item screen awaits nothing, so it is `revealable = false` and only its `nf5_kind` CI row switches it on, to exercise the
protocol, not because a reveal helps that screen. What the host does with
the mark (the shell at once, input and back held, the bound screen in the frame it is ready, `REVEAL_LIMIT` one second) is
`docs/nf5-b4/DESIGN.md`. The same apps' host counts it, one line per process, logged when the app goes to the background
(Android: logcat tag `KeliverReveal`; iOS: **the host's console**, which `xcrun simctl launch --console-pty` and Xcode show, as
`KeliverReveal: reveal: …`, written through the template's `consoleLine`; the iOS row reads its console file):
`reveal: live=2 (ms 38 52) timeout=0 cancelTimeout=0 declined[order:noNavigation]=1 skipped[order:notPrepared]=3`, from
`nav.revealLive(kind, ms)` (tap to live), `nav.revealDeclined(kind, reason)`, `nav.revealSkipped(kind, reason)`,
`nav.revealTimeout(kind, state)` and `nav.cancelTimeout(kind)`. Two debug failures on the guest, once each, in the debug
list (`kindController.debugErrors`) and the console: a marked row whose click opened another kind (`otherKind`) and one whose click
navigated only after a suspend (`lateBind`: the reveal was declined `noNavigation` and the navigation came within a second
after); the fix for both is not to mark that row.

**Does not have yet:**
- **The reveal's phone checks** (B4g): the iOS simulator's reveal, back and VoiceOver, and what TalkBack and VoiceOver say.
- **Sections, `Slot`, a presenter and events, the list kind** (S2, S8): the heavy and list kinds.
- **An exact `leaked` at the host** (SHOW_BEFORE_COMPUTE 3.5): the host's park and dispose counts exist (below), but the wire
  carries no dispose reason, so the host does not say `leaked`: it says what it saw, `removedShown` (a kind's entry removed while
  `Shown` or `Retained`; a `replaceAll` that disposes a kind's entry reads the same). B-9 reads the guest listener's exact `leaked`
  (`n_leaked`), not the host's `removedShown`. Exact at the host needs a dispose reason on `ExtraRetainedEntry` (a schema change and a lock
  reset, about 0.5 day). The guest's listener has the exact flag.

**Park and dispose counts of every kept entry, a screen of no kind included** (2026-12-23, NF5 B2): the retained container
watches its entries (only when the host provides `LocalRevealReports`; the 0.5 templates do) and reports `nav.parked(kind)` when a
kind's entry goes back to `Prepared`, and `nav.disposed(kind, detail)` when an entry leaves: `removedShown` (a kind's entry removed
while shown: usually the park check failed, but the host cannot know, so it does not say `leaked`), `dropped` (a kind's entry removed while prepared or parked) or `popped` (an entry of no
kind: such a screen is never parked, so every pop is one, and the ratio against `nav.parked` is B-9's). The template's one
summary line at the background carries them: `reveal: live=0 (ms) timeout=0 cancelTimeout=0 parked=3 disposed=2 removedShown=1
parked[item]=3 disposed[item:removedShown]=1 disposed[-:popped]=1` (`-`: no kind). Nothing for an app author to write.

**I4b at the host: the shell's moves** (2026-12-23, NF5 B2; gate B-8): in a **Debug** host build only (the template's
`PLATFORM_MEASURES_SHIFT`; a release or **benchmark** build measures nothing and pays one null check per drawn widget, so the NF5 frame
and Perfetto readings carry no probe), the container records each widget's place, **relative to the container**, in the reveal's
frame, and for 1.5 s after the reveal goes live (**one timer**, not a callback every frame) reports the largest move of a node that is
in both and began inside the first viewport (the container's height), as `nav.layoutShift(kind, dp)`, once per live reveal. A finger on the
container, or a reveal that does not go live, reports nothing (a scroll moves nodes for its own reason). The line carries
` shiftProbe=on` (the host measures) and, per live reveal, ` shift=2 (dp 0.0 0.5) maxdp=0.5`; the kit's `NF5-K8` row
(`reference/inventory/ci/nf5`, Android and iOS) shows it and fails above 1 dp (B-8), **fails when a host that says `shiftProbe=on`
reported a live reveal and no `shift=`**, and says "not measured" only for a host build with no probe (the Android row installs the
production host, which has none). What it does not see: a move after the window (data that arrives
later than 1.5 s), and a node the guest replaces rather than keeps (a different widget is no "same node"). Nothing for an app author
to write; the generated `assertShellLayoutStable` (S5) is the pre-device check of the same rule.
- **Published tests**: `keliver-nav-testing` is not on Maven Central or the local-maven route, so an app's kind tests run only
  where the module is a project dependency.

See `DESIGN.md` section 8.
