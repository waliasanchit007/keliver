# Keliver sample

Minimal end-to-end Keliver setup. The guest tree is authored in
Kotlin/JS using a small **Compose-like widget set** — layout (`Column`,
`Row`, `Box`, `Card`, `Spacer`), content (styled `Text`, `Button`), and
inputs (`TextField`, `Checkbox`) — and the host renders it natively on
both Android and iOS. Writing a screen reads almost
exactly like Compose, down to `remember { mutableStateOf }` state and a
`Button` whose `onClick` round-trips over the Zipline bridge:

```kotlin
var count by remember { mutableStateOf(0) }
Column {
  Text(text = "Hello, Keliver!", fontSize = 24, bold = true)
  Card { Text(text = "Inside a Card") }
  Button(text = "Tapped $count times", onClick = { count++ })
}
```

**Recommended architecture.** The default screen is a small **Workouts**
example — an API call (`keliver-http`) + a host-owned "database" (a Zipline
service) + a **Repository → Presenter → Screen** split that reads like native
MVVM. Full guide, both presentation styles, and the host/guest data split:
**[docs/SCREEN_ARCHITECTURE.md](../docs/SCREEN_ARCHITECTURE.md)**. (Host services
live in a shared `SampleHostServices` that both the Android and iOS hosts bind —
the example is verified running on both.)

It's deliberately small. The goal is to be the smallest faithful
demonstration of every required moving part: schema, codegen,
guest bundle, host renderer, and the cross-platform Compose mount
point. It is a demo of the runtime with its **own widget schema**: if you are
building your own schema, this is the file tree to copy. A new app on
Keliver's `keliver-material` widgets starts with `keliver-init` from the
portal tools bundle instead ([docs/GETTING_STARTED.md](../docs/GETTING_STARTED.md)).

## Module map

```
sample/
├── schema/                  # @Schema: Box, Text, Column, Row, Button,
│                            #          Spacer, Card, TextField, Checkbox
├── shared-modifier/         # Codegen: layout modifiers (empty here)
├── shared-widget/           # Codegen: host + guest widget interfaces
├── shared-protocol-host/    # Codegen: host-side protocol adapters
├── shared-protocol-guest/   # Codegen: guest-side widget system factory
├── shared/                  # Cross-platform AppService contract
├── guest/                   # Kotlin/JS bundle (Zipline-packaged)
├── host-compose/            # Compose Multiplatform host code:
│                            #   CmpWidgetFactory, SampleHostApp,
│                            #   iOS MainViewController. Builds an
│                            #   iOS framework named KeliverSampleHost.
└── host-android/            # Android application shell
```

`schema/` is pure JVM. Everything in `shared-*/` is multiplatform
codegen output — you don't write any source there, the Keliver
Gradle plugins do. `guest/` is Kotlin/JS. `host-compose/` targets
Android (`androidTarget`) and iOS (`iosArm64`, `iosSimulatorArm64`).
`host-android/` is a plain `com.android.application` shell.

## How the wire works

```
                   ┌─────────────────────────────┐
                   │ guest/ (Kotlin/JS)          │
                   │ ─ Compose @Composable tree  │
                   │ ─ binds SampleAppService    │
                   └────────────┬────────────────┘
                                │
                  Zipline       │ manifest.zipline.json + .zipline files
                  bundle  ──────┴────────────────────────────────┐
                                                                 ▼
        ┌────────────────────────────────────┐       ┌─────────────────────────┐
        │ host-android/MainActivity          │       │ Swift app  (your Xcode  │
        │ ─ OkHttp client                    │       │ project, embeds         │
        │ ─ TreehouseAppFactory(...)         │       │ KeliverSampleHost.framework)│
        │ ─ setContent { SampleHostApp }     │       │ ─ MainKt.MainViewController│
        └────────────────────────────────────┘       └─────────────────────────┘
                            │                                       │
                            └───── both call ──┬────────────────────┘
                                               ▼
                              host-compose/SampleHostApp
                              ─ TreehouseContent(...) mount
                              ─ CmpWidgetFactory (renderer)
```

Both hosts construct a `TreehouseApp<SampleAppService>` (the only
platform-specific code is HTTP client wiring) and feed it into the
same `SampleHostApp` composable.

## Prerequisites

1. **JDK 17+** on your PATH.
2. **Android SDK** (`ANDROID_HOME` set) for `:host-android`.
3. **No credentials needed.** Keliver is published on **Maven Central**,
   so `mavenCentral()` in `settings.gradle.kts` resolves every artifact —
   no GitHub token, no `gpr.user`/`gpr.token`. Just clone and build. The
   sample pins **`keliver = "0.1.0"`** in `gradle/libs.versions.toml`, not
   the newest release (0.4.1); it has not been moved forward.

4. (iOS only) **Xcode** (the iOS run below was tested with Xcode 26.3; other
   versions are unverified) and CocoaPods / KMP-direct framework
   integration of your choice.

## Run it on Android

```sh
cd sample

# 1. Build the guest bundle.
./gradlew :guest:compileDevelopmentZipline

# 2. Serve the bundle. The Zipline plugin's serve task exposes both
#    HTTP and the WebSocket the hot-reload push needs — run it
#    `--continuous` so guest edits rebuild + reload the app live:
./gradlew :guest:serveDevelopmentZipline --continuous &
#    (A plain `python3 -m http.server 8080` from
#    guest/build/zipline/Development/ also works for a one-shot run,
#    but has no WebSocket, so no hot reload.)

# 3. Install the Android host on an emulator. The 10.0.2.2 manifest
#    URL in `DevConfig.MANIFEST_URL` points at the emulator-side
#    alias for the host machine's localhost. For a physical device,
#    edit it to your laptop's LAN IP.
./gradlew :host-android:installDebug

# 4. Launch:
adb shell am start -n dev.keliver.sample/dev.keliver.sample.host.MainActivity
```

You should see the **Workouts** screen — the guest's `Show()` in
`guest/.../Main.kt` runs `WorkoutsPresenter` and `WorkoutsScreen`, made it
through Zipline, and the host's `CmpWidgetFactory` painted it. Verify in `adb logcat` under the `KeliverSample` tag — the
expected sequence is `manifestReady` → `ziplineCreated` →
`mainFunctionStart`/`End` → `codeLoadSuccess` → `takeService
name=app`.

> **Tested working** against a Pixel 9 emulator (API 37), in both
> Development and **Production** (R8/DCE-minified) bundle modes. The
> sample's first end-to-end run surfaced 5 latent bugs/gaps between
> the README and what actually shipped; the Production-mode pass
> found 0 additional bugs (it specifically confirms DCE doesn't
> strip the reflectively-loaded `@KeliverAppService` adapter). Full
> debugging log + the Production case study are in
> [TESTING.md](TESTING.md).

## Run it on iOS

The sample ships a ready-made Xcode project at
[`iosApp/`](iosApp/) that links against the
`KeliverSampleHost.framework` produced by `:host-compose`. The
Run Script Build Phase in the Xcode project invokes
`./gradlew :host-compose:embedAndSignAppleFrameworkForXcode`
automatically — you don't build the framework manually.

```sh
cd sample

# 1. Build the guest bundle. Same step as Android.
./gradlew :guest:compileDevelopmentZipline

# 2. Serve. The iOS simulator reaches `localhost` directly (no
#    10.0.2.2 alias needed). For a physical device, edit
#    IosDevConfig.manifestUrl in MainViewController.kt to your
#    laptop's LAN IP.
(cd guest/build/zipline/Development && python3 -m http.server 8080) &

# 3. Boot a simulator (pick any iPhone from `xcrun simctl list`).
SIM_UDID=$(xcrun simctl list devices iPhone 2>&1 | grep "iPhone 17" | head -1 | sed -E 's/.*\(([0-9A-F-]+)\).*/\1/')
xcrun simctl boot "$SIM_UDID"
open -a Simulator

# 4. Build the iOS app (the Run Script will compile the framework).
cd iosApp
xcodebuild \
  -project iosApp.xcodeproj -scheme iosApp \
  -configuration Debug -sdk iphonesimulator \
  -destination "platform=iOS Simulator,id=$SIM_UDID" \
  -derivedDataPath build/ \
  CODE_SIGN_IDENTITY="" CODE_SIGNING_REQUIRED=NO build

# 5. Install + launch with --console to capture EventListener output.
xcrun simctl install "$SIM_UDID" \
  build/Build/Products/Debug-iphonesimulator/KeliverSample.app
xcrun simctl launch --console "$SIM_UDID" dev.keliver.sample.KeliverSample
```

You'll see the Workouts screen render in the simulator and the same
`manifestReady` → `ziplineCreated` → `mainFunctionStart` →
`codeLoadSuccess` → `takeService name=app` sequence in the
console.

> **Tested working** against an iPhone 17 Pro simulator (iOS 26.3.1,
> Xcode 26.3). The first iOS run surfaced 3 additional bugs/gaps;
> all fixed in tree. See [TESTING.md § iOS case study](TESTING.md#ios-case-study).

### iOS adopter notes

If you're integrating Keliver into your own Xcode project rather
than using the bundled `iosApp/`:

1. **Run Script Build Phase**: add a "Compile Kotlin Framework"
   Run Script that does
   `cd "$SRCROOT/../path-to-keliver-host-module" && ./gradlew :your-module:embedAndSignAppleFrameworkForXcode`.
2. **Bundle ID**: your Swift target's bundle ID is independent
   of the framework. The framework just exposes
   `MainKt.MainViewController()`.
3. **Stdout capture**: `xcrun simctl launch --console <UDID> <bundle-id>`
   to see Kotlin's `println` output. `os_log` queries via
   `simctl log show` don't pick up plain `println`.
4. **NSLog format strings**: avoid `NSLog("%@", kotlinString)` in
   Kotlin/Native code — it crashes the app with `EXC_BAD_ACCESS`
   on Xcode 26.3. Use `println` or wrap NSLog through a Swift
   helper. Details in TESTING.md § iOS-#3.

## What to copy when you adopt Keliver

The five steps an adopter typically follows when forking this sample
into a real product:

1. **Rename `SampleSchema` to your-domain schema.** Add new
   `@Widget(N)` data classes; bump `widgetVersion` in the guest's
   `StandardAppLifecycle` whenever you ship a non-additive change.

2. **Implement the renderer.** Add an `override fun YourWidget()`
   to `CmpWidgetFactory`, then write the matching `CmpYourWidget`
   class in `host-compose/.../CmpWidgetFactory.kt`.

3. **Replace `EmptySerializersModule()` in both host Spec impls.**
   If you add a `@Serializable` value class as a `@Property`, you'll
   need its serializer registered in the Spec's `serializersModule`
   (and in the guest's `Json { serializersModule = ... }`).

4. **Bind host services.** Inside `Spec.bindServices`, call
   `zipline.bind<YourService>("name", impl)` for any host capability
   the guest needs (HTTP, console, navigation callbacks). Hold
   strong references to the impls in Spec fields — Zipline doesn't
   retain bound services internally and inline anonymous classes
   get GC'd before the guest's first call. See the comment in
   `host-android/MainActivity.kt`.

5. **Swap dev manifest URL for prod.** Replace
   `DevConfig.MANIFEST_URL` with an HTTPS CDN URL and swap
   `ManifestVerifier.NO_SIGNATURE_CHECKS` for a real
   `SignatureChecks(...)` instance keyed off your production
   verifying key.

## Gotchas you'll hit on day one

These five caught us during the sample's first end-to-end run and
matter to any adopter writing their own Keliver project. Full
debugging log lives in [TESTING.md](TESTING.md).

1. **Apply the Zipline plugin to every module with `take`/`bind`
   calls** — not just the service-defining module. The IR plugin
   rewrites call sites; without it you get
   `IllegalStateException: unexpected call to Zipline.take`. The
   sample applies it to `:shared`, `:guest`, `:host-android`, and
   `:host-compose`.

2. **`:shared` also needs the `kotlinSerialization` plugin** for
   Zipline's adapter codegen to emit working `.serializer()`
   lookups. Without it: `Serializer for class 'X' is not found`.

3. **Interfaces that extend `AppService` need a manual
   `Adapter`** — see [Zipline #765](https://github.com/cashapp/zipline/issues/765).
   The sample's `ManualSampleAppServiceAdapter.kt` shows the
   pattern. Symptom of skipping it:
   `codeLoadFailed: Constructor 'Adapter.<init>' can not be called`.
   When you add a new method to `SampleAppService`, add a matching
   `ReturningZiplineFunction` block AND a delegating override in
   the `outboundService(...)` anonymous object, keeping call IDs
   stable across host + guest.

4. **Always wire an `EventListener`** in `TreehouseAppFactory.create(...)`,
   even just a logging one. Without it, every Zipline failure
   (`codeLoadFailed`, `uncaughtException`, `manifestParseFailed`)
   is silent — blank screen, no clue in logcat. The sample's
   `LoggingEventListenerFactory` in `MainActivity.kt` is the
   minimum useful baseline.

5. **Hot reload needs the WebSocket-capable dev server.**
   `./gradlew :guest:serveDevelopmentZipline --continuous` serves the
   bundle over HTTP *and* exposes the WebSocket that
   `withDevelopmentServerPush` (host side) listens on, so guest edits
   reload the running app live (verified on Android + iOS). A plain
   `python3 -m http.server 8080` from `guest/build/zipline/Development/`
   works for a static run but has no push channel.

## What's intentionally missing

To keep the sample focused, none of these are wired up — but each is
documented in the main Keliver repo under `docs/` if you need them:

(Hot reload *is* wired: see gotcha 5 above.)

- **Dev overlay** (error fallback, retry buttons, etc.). The sample has
  none; a failure shows only through its logging `EventListener`
  (gotcha 4).
- **Host-side services beyond HTTP and favorites.** The sample binds
  `HostHttpProvider` (`keliver-http`) and its own `HostFavoritesStore`
  in `SampleHostServices`. Storage (`keliver-storage`) and logging
  (`keliver-console`) are re-exported from `dev.keliver:keliver-host`
  — add the dep and bind them in `Spec.bindServices`.
- **Image loading** (`keliver-image` + Coil). The schema doesn't
  declare an `@Widget(N) Image` here; if you add one, plug in the
  matching `CmpImage` impl.

## Standalone vs. monorepo

This sample is a standalone Gradle build inside the Keliver repo —
its `settings.gradle.kts` is independent of the parent. By default it
resolves the released `dev.keliver:*` artifacts at the version its
`gradle/libs.versions.toml` pins (`0.1.0`) from Maven Central, so it
builds with no extra setup.

If you're hacking on Keliver itself and want the sample to pick up
**unreleased** changes, run `./gradlew publishToMavenLocal` from the
Keliver root (one level up; it publishes `KELIVER_VERSION` from
`RedwoodBuildPlugin.kt`, or `-PkeliverVersion=X.Y.Z`), then set `keliver`
in `sample/gradle/libs.versions.toml` to that version. The sample's
`mavenLocal()` repo is checked first, so the local build then wins over
Central; without the version change the sample keeps resolving 0.1.0.

### Prototype: the Compose-generated API's animation route (Gate B-e)

Not for adopters. With `-PkeliverComposePrototype` the sample moves to main's stack, builds against
Keliver's unpublished Compose-generated groups (core and the generated root; `0.0.0-gateb` by
default, `-PkeliverVersion` to change it) and adds `:gateb-guest` plus a debug/benchmark-only
`GatebActivity` with the animation benchmark screen written in plain Compose. The `Prototype` in the
property and section names is from when these routes ran on a separate prototype group, which
MS4-40 removed. Publish this checkout's libraries to a scratch repository and point both builds at
it:

```
# from the Keliver root
./gradlew publishToMavenLocal -Dmaven.repo.local=/tmp/m2 -PkeliverVersion=0.0.0-gateb \
  -DRELEASE_SIGNING_ENABLED=false
# from sample/
./gradlew :host-android:installDebug -Dmaven.repo.local=/tmp/m2 -PkeliverComposePrototype
adb shell am start -n dev.keliver.sample/dev.keliver.sample.host.gateb.GatebActivity -e mode host   # or guest, native-host, native-guest
./gradlew :benchmarks:connectedBenchmarkAndroidTest -Dmaven.repo.local=/tmp/m2 -PkeliverComposePrototype \
  -Pandroid.testInstrumentationRunnerArguments.class=dev.keliver.sample.benchmarks.GatebAnimationBenchmark
```

The same run with `class=dev.keliver.sample.benchmarks.GatebBridgeCounter` reads the bridge counter
and the host's frames per form, and `GatebStartupBenchmark` times cold start (`host` against
`native-host`, plus three loading experiments on `host`; its traces carry `kg:` sections for the
guest's startup phases). On a phone, add `-Pandroid.testInstrumentationRunnerArguments.gatebMinBattery=50` to
skip measurements below that battery level; each measurement's battery, temperature and charging
state go to `gateb-phone-state.txt` in the test's additional output.

Results and method: [`docs/GATE_B_RESULTS.md`](../docs/GATE_B_RESULTS.md).

The same build also has `:threeway-guest` and `ThreewayActivity`: a list and a detail
screen as native Compose, a guest and a web page (`-e form native|guest|web`), and
`ThreewayStartupBenchmark`. Method, fixture API and results:
[`docs/THREE_WAY_BENCHMARK.md`](../docs/THREE_WAY_BENCHMARK.md).
