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
retained container can declare entry states.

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
- **The screen's name for a screen reader: the kind's `paneTitle`, or your own, not both.** `KeliverNavKind.simple(…, paneTitle = {
  "Order" }, …)` puts that title on the content root while a route is bound (never on the shell or a parked entry), and the screen
  reader announces it once per visit. A screen that also sets `Modifier.semantics { paneTitle = … }` on its own root (or a
  `cachedFrame` marker's) is announced twice. A kind with no `paneTitle` sends exactly what it always did. Opt-in per kind.
- At a back the entry is **parked** (route null, held again) only if nothing from the visit is still running: a coroutine
  that existed at the pop and is still active when the park has composed (a collector under `LaunchedEffect(Unit)`, a launch
  in a remembered scope) makes keliver-nav dispose the entry, and the next tap composes inline. The check cannot see a
  coroutine launched in a detached job or an app-wide scope, nor `NonCancellable` work after cancellation.
- A pop before the bind's first recomposition (a back inside the guest frame after the tap) parks the entry: the visit ran
  nothing, so there is nothing to leak.
- **A dropped kind stays unprepared.** A tap during preparation, a park check that disposes the entry, `discard` or
  `replaceAll` leave the kind with no entry, and `KeliverNavPrepare` prepares once, when it enters the composition: while
  the screen that calls it stays composed the kind is **not** prepared again (the next tap composes inline), **unless the
  controller's gate is a `KeliverNavIdle`** (B3a: `controller.preparationGate = KeliverNavIdle(ready = { data.isNotEmpty() })`).
  **What holds today (B3a, before the host sends its events in B3b):** a kind is prepared when the screen is `ready` (default
  `{ true }`; it must read snapshot state) and nothing in the guest changed for `quietMillis` (300), guest changes pushing the
  opening back by at most `maxWaitMillis` (1000). **A call may start with a finger down, and memory pressure and the
  background do not drop anything yet: preparation is not recommended for users before B3b.** Once the host sends the events
  (no touch down or fling; memory warning drops all kinds and holds for 60 s or until the next return to the front; the
  background drops all kinds), a dropped kind is prepared again at the next quiet period while a screen that asked for it is
  `Visible` and no entry of the kind is on the stack. Not prepared again: a `tooSlow` kind, a kind the app `discard`ed
  (until the screen that asked for it is entered again), a kind past its bound. Only **leaked parks** count for the bound
  (`maxReprepares`, 3 in a row, a clean park starts over); taps that drop the entry have a cap of their own (10, a
  successful bind starts over); memory, background, `discard` and the host leaving never count. Without the idle gate nothing
  of this applies: leaving and re-entering the calling screen is what prepares it again.
- At most two kinds are prepared or parked at once, a park included: a third kind's popped entry is disposed.

## Not in S1

Sections, `Slot`, a presenter and events, the list kind, the public preparation gate and its listener, the reveal (B4), the
idle policy (B3), per-visit helpers, the generated tests, the portal. See `DESIGN.md` section 8.
