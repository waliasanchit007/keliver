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

- Its **effects do not run until the bind** (they are held while the entry is only prepared or parked), and they start
  after the bind's recomposition has applied: an effect composed for the shell (`LaunchedEffect(route)` with `route == null`)
  never runs, and the effect for the real route starts about a frame after the tap.
- Anything keyed on the route (`LaunchedEffect(route)`, `produceState(null, route)`, `remember(route)`) is the way to keep
  one visit's data out of the next. State remembered with no route in its key survives the park.
- Work that needs the item: `route?.let { LaunchedEffect(it) { … } }`.
- At a back the entry is **parked** (route null, held again) only if nothing from the visit is still running: a coroutine
  that existed at the pop and is still active when the park has composed (a collector under `LaunchedEffect(Unit)`, a launch
  in a remembered scope) makes keliver-nav dispose the entry, and the next tap composes inline. The check cannot see a
  coroutine launched in a detached job or an app-wide scope, nor `NonCancellable` work after cancellation.
- A pop before the bind's first recomposition (a back inside the guest frame after the tap) also disposes the entry.

## Not in S1

Sections, `Slot`, a presenter and events, the list kind, the public preparation gate and its listener, the reveal (B4), the
idle policy (B3), per-visit helpers, the generated tests, the portal. See `DESIGN.md` section 8.
