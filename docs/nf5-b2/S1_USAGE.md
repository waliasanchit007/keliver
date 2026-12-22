# Prepared screens in keliver-nav, S1: the simple kind

**Status: experimental** (`@ExperimentalKeliverNavKindApi`). The design is [`DESIGN.md`](DESIGN.md); this is what S1 (its
section 8.2) ships and how to use it. An app that declares no kind behaves exactly as before.

## What it is

A **kind** is a destination that can be prepared: composed, hidden, before its tap, and **bound in place** to the route at
the tap. The tap then composes nothing: it writes the route and an epoch in one snapshot, and the entry's compositions,
and the host's widgets under them, are the ones that were prepared. S1 has the **simple** kind: one composition, composed
in one go.

```kotlin
val ProfileKind = KeliverNavKind.simple<Route, Route.Profile>(id = "profile", match = { it as? Route.Profile }) { route ->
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
retained container can declare entry states. See "What an app adds" below: the frame must be **named for
`retainedContainer@2`**, which is what every 0.5 host template declares.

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
  match = { it as? Route.Detail },
  samples = listOf(Route.Detail("a"), Route.Detail("b")),   // the routes its generated tests open it with
) { route ->
  Text(route?.id ?: "")                                     // the screen; route is null while it is the shell
}

/** The 0.5 hosts declare retainedContainer@2 (the entry states), not @1 (the host-back wiring): the frame is named for @2. */
val NavDefaults = KeliverNavDefaults(
  hostFrame = CoreKeliverNavFrame,
  hostFrameFeature = KeliverHostFeatures.NAV_RETAINED_CONTAINER_2,
)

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

That code is compiled in CI: it is `keliver-nav-testing`'s `UsageDocTest` (between its `begin` and `end` markers), which also
checks that the defaults choose the kind frame on a host that declares `@2` alone and choose nothing on an older host. **Why
`hostFrameFeature`:** `KeliverNavDefaults` looks for `@1` by default, the host-back wiring that no 0.5 template declares yet
(`TreehouseContent` provides no back dispatcher), so without the line the frame is never chosen and the kind never active, with no
error. Where the app **already has a navigation** of its own (as the reference app's did), adopt `KeliverNavHost` first; the
reference app's `logic/InventoryApp.kt` (the 0.5 port, `reference/inventory/app-0.5`) is a worked example: its list opens an item
through the controller and `InventoryState` in the same click, so its presenters stay as they were, and preparation is a flag
(`NF5_PREPARE_ITEM_KIND` in its `device/Main.kt`, off as shipped; only the dispatch-only CI rows switch it on, in their own
work copy). Leave preparation off in an app until B3's idle policy exists.

### Tests of a kind

`keliver-nav-testing` (not published yet, JVM only) has the generated tests; the reference app declares its kind with `samples`
but its tests are **not** run from the app: a guest module of the local-maven route is Kotlin/JS and the testing module is
neither published nor JS. The app's kind is exercised on a device by the NF5 kind rows (`reference/inventory/ci/nf5`); the shape
of a kind is exercised in-repo by `UsageDocTest` and by the testing module's own tests.

## Where it is on, and where it is not

Kinds are active only where the container can declare entry states: the host has a retention of depth 1 or more whose
frame is a `KeliverNavKindFrame`, **and** declares `keliver.nav.retainedContainer@2`. Elsewhere (an older host, the browser
editor, depth 0) the content lambda runs for every route and `Destination(route)` composes the screen inline: no extra
widget is emitted, and `KeliverNavPrepare` does nothing.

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
- At a back the entry is **parked** (route null, held again) only if nothing from the visit is still running: a coroutine
  that existed at the pop and is still active when the park has composed (a collector under `LaunchedEffect(Unit)`, a launch
  in a remembered scope) makes keliver-nav dispose the entry, and the next tap composes inline. The check cannot see a
  coroutine launched in a detached job or an app-wide scope, nor `NonCancellable` work after cancellation.
- A pop before the bind's first recomposition (a back inside the guest frame after the tap) parks the entry: the visit ran
  nothing, so there is nothing to leak.
- **A dropped kind stays unprepared.** A tap during preparation, a park check that disposes the entry, `discard` or
  `replaceAll` leave the kind with no entry, and `KeliverNavPrepare` prepares once, when it enters the composition: while
  the screen that calls it stays composed the kind is **not** prepared again (the next tap composes inline). Re-preparation
  is B3's (the idle policy). Until then, leaving and re-entering the calling screen is what prepares it again.
- At most two kinds are prepared or parked at once, a park included: a third kind's popped entry is disposed.

## What a simple kind has now, and what it does not (2026-12-22, after #543 to #546 and S10)

**Has:** the entry machinery and the park check (S1); the per-visit show counts (`LaunchedOnceShown`, `LaunchedWhileVisible`,
`LaunchedOnReturn`) and the guest's `KeliverNavListener` (`parked`, `disposed(kind, leaked)`, `preparedDropped`, `prepareTooSlow`)
and the public `KeliverNavPreparationGate` (S4); the guest half of the reveal, `RevealEngine` and `KeliverNavReveal` (S6); the
generated tests as functions an app's test calls (`assertInertWhenPrepared` and its siblings, S5, `keliver-nav-testing`, JVM,
unpublished); the portal reading and writing a simple kind's declaration with 0 RawCode (S9); the 0.5 hosts declaring
`retainedContainer@2` and the frame to name for it (S10, above); and a worked app, the reference app's item screen.

**Does not have yet:**
- **The reveal's host half** (B4): `revealable` is declared, and nothing on the host answers a press yet.
- **The idle policy, touch-down and memory-pressure events** (B3): a dropped kind stays dropped while its screen stays composed;
  re-preparation is leaving and re-entering the calling screen. Preparation is therefore **off by default** in the reference app.
- **Sections, `Slot`, a presenter and events, the list kind** (S2, S8): the heavy and list kinds.
- **The per-visit helpers** (`rememberPerVisit`, `rememberSaveablePerVisit`, `rememberPerVisitLazyListState`): use `remember(id)`.
- **The host's own park and dispose counts** (SHOW_BEFORE_COMPUTE 3.5): the wire carries neither the kind nor `leaked`; see
  `DESIGN.md`, "S10 status". The guest's listener has both, and the reference app shows its counts as a line of text in the
  prepared mode.
- **Published tests**: `keliver-nav-testing` is not on Maven Central or the local-maven route, so an app's kind tests run only
  where the module is a project dependency.

See `DESIGN.md` section 8.
