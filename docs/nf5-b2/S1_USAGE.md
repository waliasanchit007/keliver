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
  **What holds now (B3b, the host half, on a host that declares `keliver.hostSignals@1`: the 0.5 templates, Android and iOS):**
  a kind is prepared when the screen is `ready` (default `{ true }`; it must read snapshot state) and nothing in the guest
  changed for `quietMillis` (300), guest changes pushing the opening back by at most `maxWaitMillis` (1000), **and no touch is
  down and no fling runs** (the host observes every pointer of the content, a nested scroll included, and a lift stays
  "active" for two frames so that the fling it starts is running by then). **Touches inside the shipped overlays
  (`DropdownMenu`, `AlertDialog`, `ModalBottomSheet`, `BasicAlertDialog`, `ExposedDropdownMenu`) are not seen yet** (each is a
  window of its own that the root observer never sees); **flings inside them are** (their scroll containers register with the
  host). So a preparation call can still start while a finger is on a menu item, and that item's click can wait behind it.
  The follow-up is costed in `DESIGN.md` 3.4. A memory warning drops all kinds and holds for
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
  `Visible` and no entry of the kind is on the stack. Not prepared again: a `tooSlow` kind, a kind the app `discard`ed
  (until the screen that asked for it is entered again), a kind past its bound. Only **leaked parks** count for the bound
  (`maxReprepares`, 3 in a row, a clean park starts over); taps that drop the entry have a cap of their own (10, a
  successful bind starts over); memory, background, `discard` and the host leaving never count. Without the idle gate nothing
  of this applies: leaving and re-entering the calling screen is what prepares it again.
- At most two kinds are prepared or parked at once, a park included: a third kind's popped entry is disposed.

## Not in S1

Sections, `Slot`, a presenter and events, the list kind, the public preparation gate and its listener, the reveal (B4), per-visit helpers, the generated tests, the portal. See `DESIGN.md` section 8.
