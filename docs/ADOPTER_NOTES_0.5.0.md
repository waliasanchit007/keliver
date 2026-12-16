# Keliver 0.5.0: notes for a new adopter

Who this is for: someone (or an agent working for them) writing a first Keliver app on the 0.5 line.
It says what is different from the 0.4 line, what a first app needs, and where to learn the API. The
list of what you may write is **not** here: it is generated from the catalog into
[`llms.txt`](../llms.txt), [`AGENT_GUIDE.md`](AGENT_GUIDE.md) and `docs/agent/<group>.md`, so it cannot
drift from what compiles.

## What 0.5.0 is

- **A screen is written in Jetpack Compose's own API.** The same names, parameter orders and defaults
  (`Column`, `Text`, `Button`, `LazyColumn`, `Modifier.padding`, `MaterialTheme`, …), generated from
  Compose into checked-in sources ([`GENERATED_PACKAGES.md`](GENERATED_PACKAGES.md); the design is in
  [`COMPOSE_GENERATOR_DESIGN.md`](COMPOSE_GENERATOR_DESIGN.md)). The 0.4 widget grammar (`StyledText`,
  `Margin`, `Constraint`) is the older API; do not mix it into new screens.
- **A name that exists in Compose but not in Keliver fails to compile with a message** that says what
  to use instead (each catalog page's *Not supported* section). A name is never silently missing.
- **One engine.** Guests run on Keliver's Zipline fork (QuickJS 2026) on Kotlin 2.4.x; Kotlin's `Long`
  is a JavaScript `BigInt` in the guest. See [`GUEST_PROFILE.md`](GUEST_PROFILE.md).
- **The shape of a screen** is Screen / Presenter (Style B): a model, a presenter that owns state, a
  screen that only draws. The worked screen in the guide is a test file the build compiles.

## What a first app needs

1. Scaffold it: `keliver-init <Name>` from the tools bundle, with `KELIVER_VERSION` on the 0.5 line.
   The scaffolder copies `llms.txt`, `docs/AGENT_GUIDE.md` and `docs/agent/*` into the app, so an
   agent working inside the app finds the catalog without the Keliver repository.
   **Known gap:** the 0.5 scaffold still writes the legacy template. Its guest module depends on
   `dev.keliver:keliver-material-compose`, `dev.keliver:keliver-layout-compose` and
   `dev.keliver:portal-sql`, and its `home.kt` is written with `StyledText`, the old grammar these
   notes say not to mix in. Until the template changes, replace the first two with the generated groups'
   guest artifacts (owner decision D4, 2026-12-12: `core`, `values`, `icons-core` and `coil`, that is
   `dev.keliver:keliver-compose-core-compose`, `keliver-compose-values`, `keliver-compose-icons-core-compose`
   and `keliver-compose-coil-compose`, as in step 2) and rewrite `home.kt` from the guide's worked screen.
   The generated 0.5 template (owner decision D1: the 0.5 line is generated-only) is MS4-32's to write;
   see [`MS4_PLAN.md`](MS4_PLAN.md).
2. Take the groups you use: `core`, `values` and `icons-core` are always present; `coil`,
   `material3-pickers` and `material3-overlays` are separate dependencies that the guest module **and**
   the host both need.
3. Write screens from the guide and the pages; check with `./gradlew compileKotlinJs` (and
   `keliver-check` from the tools bundle).
4. Your own components become a catalog group too: the `dev.keliver.app-components` Gradle plugin writes
   the editor metadata for the app's own `@Composable`s, and, when `agentPage` is set in the plugin's
   block, an agent page for them, `docs/agent/<group>.md` of the app, written by
   `generateKeliverAppComponents` and checked for freshness by `checkKeliverAppComponents`. With
   `agentPage` unset, no page is written or checked.
5. Apps stay on Compose Multiplatform 1.12.x with the 0.5 line (decision Q9, 2026-12-04).

## Google's samples as examples

The realistic examples are Google's own Compose samples (the AndroidX `@Sampled` functions), which
Keliver compiles as guest code and renders natively, comparing the result with real Compose pixel for
pixel and by semantics tree. They are vendored **unchanged** in
[`keliver-compose-google-samples/vendored/`](../keliver-compose-google-samples/vendored), with their
Android Open Source Project headers: Copyright The Android Open Source Project, licensed under the
Apache License, Version 2.0; [`NOTICE`](../keliver-compose-google-samples/vendored/NOTICE) names the
androidx/androidx commits they come from. The current count of samples that compile, render and match
is in the generated [`report.md`](../keliver-compose-google-samples/report.md); the list of those that
do not is `samples.manifest`, each with its reason. When a sample you copy from Google's documentation
does not compile, look it up there before assuming your code is wrong.

## What is not in 0.5.0

[`KNOWN_BUGS.md`](KNOWN_BUGS.md) lists what stays different from Compose. Event
signatures (the types of an `event lambda`'s arguments) are not yet in the catalog pages, which say
only `event lambda`; read the parameter's type in Compose's own documentation.
