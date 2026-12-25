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
- **A screen is an ordinary composable**: parameters in, callbacks out. Only a screen that you edit in
  the portal's visual editor needs Screen / Presenter / Bindings (Style B). The guide has an example of
  each, and the build compiles both.
- **What a screen saves survives** a rotation and a process death on Android, as in Compose:
  `rememberSaveable`, and the back stack of `rememberKeliverNavController` (its routes `@Serializable`, as
  Navigation's). An enum needs a `Saver`; the guest's log says so, with the line to write, as the screen
  first composes ([`DEVICE_HOST.md`](DEVICE_HOST.md), "What a screen saves"). One call may no longer
  compile: `rememberKeliverNavController(start)` in a function of your own that is generic in the route
  (`fun <R : Any> App(start: R)`) cannot find the route's serializer. Make that function
  `inline` with a `reified R`, or pass `routeSerializer = …`.

## What a first app needs

1. Scaffold it: `keliver-init <Name>` from the tools bundle, with `KELIVER_VERSION` on the 0.5 line.
   The scaffolder copies `llms.txt`, `docs/AGENT_GUIDE.md` and `docs/agent/*` into the app, so an
   agent working inside the app finds the catalog without the Keliver repository.
   The 0.5 template is generated-only (owner decision D1): the guest module depends on the generated
   groups of owner decision D4 (2026-12-12), `dev.keliver:keliver-compose-core-compose`,
   `keliver-compose-values`, `keliver-compose-icons-core-compose` and `keliver-compose-coil-compose`
   (and `portal-sql`), and applies the `dev.keliver.compose-manifest` Gradle plugin (it writes the
   levels the guest compiled against into the signed manifest, which hosts check). It names no
   `keliver-material-*` or `keliver-layout-*` library. `screens/home.kt` is a Compose screen in
   Style B: `HomeScreen(b: HomeScreenBindings)` only draws, `logic/HomePresenter.kt` holds the presenter
   (state, the bindings it returns) and `HomeRoot()`, which joins them. The screen takes the Bindings
   form, as AGENT_GUIDE.md's worked screen does: the visual editor reads an event as a call on the
   bindings (`onClick = { b.refresh() }`) and shows `onClick = { onEvent(...) }` as RawCode (D14), so
   the scaffolded screen is the editable one. `scripts/keliver-init-selftest.sh` pins both lines'
   output; with `--compile <fresh dir> --host` it also publishes this checkout's libraries into a
   disposable repository, compiles the app, ingests it with 0 RawCode and builds its Android host.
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

## A 0.4 app

`keliver-init` picks the line from `KELIVER_VERSION` (default `0.4.1`; the app's
`appRuntime.keliverVersion` is then what every scaffolder follows). On the 0.4 line it writes the
legacy template exactly as before (a fixture pins it, `scripts/fixtures/keliver-init-0.4`): a guest on
`keliver-material-compose` and `keliver-layout-compose` with a `StyledText` `home.kt`, upstream Zipline
and no agent files (they describe the 0.5 API), and it prints a note saying so. A 0.4 app keeps building
and publishing on 0.4 libraries and hosts; nothing forces a move. **A 0.5 host does not run a 0.4
bundle**: the generated-only host (D1) refuses a bundle that carries no `keliver.compose` level, so
move an app, its hosts and its channels together, and keep 0.4 hosts for the channels that still hold
0.4 bundles.

How a 0.4 app moves (by hand today, in this order; the reference app's port is the worked example,
[`reference/inventory/app-0.5`](../reference/inventory/app-0.5)):

1. **Screens and components:** `keliver-migrate --write src/jsMain/kotlin/screens` (and the components
   directory), from the tools bundle. It rewrites `StyledText`, `Column`, `ListItem` and the rest to
   Compose's own API and reports each call it cannot convert exactly, which stays as written for you
   to convert; the recipes it names go into the app. [`MIGRATION_TOOL.md`](MIGRATION_TOOL.md) has the
   table. It writes **only the files you name**: it does not touch the build files or `device/Main.kt`.
2. **Build files, by hand:** raise `appRuntime.keliverVersion` in `keliver.portal.json`; in
   `settings.gradle` take the 0.5 line's Kotlin, Compose and serialization plugin versions (the table in
   `keliver-runtime-line.sh`, which a fresh `keliver-init` on 0.5 writes), the fork's Zipline plugin
   (`dev.keliver.zipline`) and `dev.keliver.compose-manifest` at the new version; in `build.gradle` replace
   the two widget libraries with the four generated groups (step 1 above), apply `dev.keliver.compose-manifest`,
   add `-Xes-long-as-bigint` and the fork's Zipline artifact; point the Gradle wrapper at the line's Gradle.
   The quickest check of the list is a fresh `keliver-init` on the 0.5 line plus `keliver-new-device-target.sh`
   (the fork's Zipline plugin and `-Xes-long-as-bigint` come from the device target, the rest from init), diffed against the app.
3. **`device/Main.kt`:** replace the legacy protocol factory with the generated root's
   (`dev.keliver.compose.root.protocol.guest.KeliverComposeProtocolWidgetSystemFactory`, from
   `keliver-compose-root-protocol-guest`, as in the reference app's port) and drop `StyledText`. On a new app,
   `keliver-new-device-target.sh` does this for you: on the 0.5 line it writes `device/Main.kt` on the generated root's
   protocol and the `keliver-compose-root-protocol-guest` dependency (on the 0.4 line, the legacy material protocol, as before);
   `keliver-new-screen.sh` likewise writes the Bindings-form screen on the generated core widgets on the 0.5 line.
   The line is the app's `appRuntime.keliverVersion`.
4. **Hosts:** re-run the host scaffolders (`keliver-new-production-host.sh`, `keliver-new-ios-host.sh`)
   for the new version, then publish to a new channel and move users over host by host.
5. **The system bars.** A 0.5 host is edge to edge, as Android Studio's own Compose template is; a 0.4 host padded
   the root. Either keep each screen clear of the bars as in Compose (`Modifier.safeDrawingPadding()` on its root,
   or in a `Scaffold` `Modifier.padding(innerPadding).consumeWindowInsets(innerPadding).imePadding()`,
   `imePadding()` for a screen with a keyboard), or keep the padded root:
   `keliver.padRoot=true` in `host-android/gradle.properties`, `const val PAD_ROOT: Boolean = true` in the iOS
   host's `HostConfig.kt`. With neither, content sits under the status and navigation bars. New screens from
   `keliver-init` and `keliver-new-screen.sh` already keep clear. An embedded module follows its app's activity.

`keliver-init` repeats the pointer in its output for a 0.4 app.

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
