# Using Keliver in another Compose Multiplatform project

> **Historical guide — not the current setup path.** This is the
> integration guide from before Maven Central and before the portal: it
> was written in an earlier reference integration (a separate Compose
> Multiplatform app) and is kept for its runtime and Zipline material —
> the silent-failure cheat sheet, host services, dispatchers, the
> `remember` and data-service patterns. **Its setup steps are
> historical**: git-submodule vendoring, the `:dev-server` module and
> `keliverDev` task, `:presenter`, GitHub Packages and the
> `1.0.0-caliclan.*` versions do not exist in the current repo or
> releases. Code samples keep that integration's names
> (`com.example.serverdrivenui.*`, `Sdui*`); the patterns apply to any
> CMP host.
>
> **The current path:** [GETTING_STARTED.md](GETTING_STARTED.md) (start
> here), [PORTAL_ADOPTER_GUIDE.md](PORTAL_ADOPTER_GUIDE.md) (a new app
> with `keliver-init`, the portal, devices, publishing, production
> hosts) and [SCREEN_ARCHITECTURE.md](SCREEN_ARCHITECTURE.md) (how a
> screen, its presenter and its data are structured).

This guide is for "I have a separate Compose Multiplatform app and I want one
or more of its screens to be Server-Driven UI." It walks through vendoring
Keliver, the minimum host-side boilerplate, defining a new screen on the
guest side, and the gotchas that bite.

If you're working on Keliver itself, see
[CONTRIBUTING.md](../CONTRIBUTING.md) — this doc assumes you're a downstream
consumer.

---

## TL;DR

```bash
# 1. Add mavenCentral() to your settings.gradle.kts repositories
#    (most projects already have it). No git submodule, no GitHub PAT.

# 2. Depend on the single-import facades in your module build.gradle.kts:
#      implementation("dev.keliver:keliver-host:0.4.1")    // host side
#      implementation("dev.keliver:keliver-guest:0.4.1")   // guest module

# 3. If you build for iOS, add kotlin.native.cacheKind=none to your
#    gradle.properties (CMP-8845 workaround; 0.4.x only: Kotlin 2.3.20
#    removed the property, so from 0.5.0, on Kotlin 2.4, leave it out).

# 4. Set up a TreehouseApp.Spec in your activity / view controller (Step 2).

# 5. Write a guest .kt file that extends `Screen` using the schema widgets
#    (Step 4).
```

Prerequisites: **JDK 17**, **Xcode 16+** for iOS, Android SDK
with API 36, **Kotlin 2.2.0+** (keliver's metadata floor — see the Toolchain
section below), Zipline **1.22.0**, Compose Multiplatform **1.8.2**, AGP **8.12+**.

Production-readiness reality check before you commit to this path:

- **Android**: solid. End-to-end verified, hot reload works.
- **iOS**: solid as of 2026-05-13 (gotcha #12 fixed, dispatcher pattern
  enforced via constructor). Verified on iPhone 17 Pro sim.
- **Library distribution**: Maven Central (`dev.keliver:*`, no auth; see
  [MAVEN_CENTRAL_SETUP.md](./MAVEN_CENTRAL_SETUP.md)). The git-submodule
  vendoring in Step 1 is historical.
- **Compose Facade**: landed in `1.0.0-caliclan.4`. Adopters depend on
  a single `dev.keliver:keliver-host` artifact (host modules) and a
  single `dev.keliver:keliver-guest` artifact (guest modules) instead
  of wiring the 8+ underlying modules manually. The old multi-module
  setup still works for projects that want stricter dep control.
- **Production load**: only showcase-level traffic tested. No 60 Hz Flow / large-list stress runs yet.

---

## Silent-failure cheat sheet — read this BEFORE you write code

These five failure shapes account for most "looks like Keliver is broken"
debug sessions. All five are documented in detail in `KNOWN_BUGS.md`;
this section is the at-a-glance index so you can search for the symptom
and jump straight to the fix.

| Symptom | Likely cause | Quick fix |
|---|---|---|
| `bindServices` hangs forever, no log | **U1** — `suspend fun X(...): List<@Serializable T>` | Drop `suspend` from the method; wrap suspect binds in `bindWithTimeout { … }` so you see a clear `ZiplineBindTimeoutException` after 30s instead of a frozen build. |
| `bindServices` hangs forever, no log | **U2** — Zipline Gradle plugin missing on this module | Add `alias(libs.plugins.zipline)` to `plugins {}`. `bindWithTimeout` catches this too — message names both U1 and U2 as candidates. |
| First guest call fails with `Serializer for class 'X' is not found` | **U3** — kotlinx-serialization plugin missing on the module declaring `X` | Add `alias(libs.plugins.kotlinSerialization)` to that module. Or call `requireSerializerOf<X>()` at the top of `bindServices` to catch the same failure at bind time instead. |
| `AsyncImage` with HTTP URL renders blank, no exception | **U5** — Coil 3 default ImageLoader has no network fetcher | Call `KeliverImage.installSingleton()` at the top of your root `@Composable`. Ships in `keliver-image`, re-exported via `keliver-host`. See [§"If you use AsyncImage" below](#if-you-use-asyncimage-call-keliverimageinstallsingleton). |
| Host service callback runs (log fires) but the UI doesn't react | **U8** — host service body runs on the Zipline dispatcher, not the UI thread | Take `uiDispatcher = treehouseApp.dispatchers.ui` as a constructor param; `scope.launch(uiDispatcher) { … }` around `NavController.navigate` / Compose state mutations. |

Production-readiness note: U1, U2, U3 ship with mitigations as of
Keliver `1.0.0-caliclan.3` (the `Spec.bindWithTimeout` /
`Spec.requireSerializerOf` helpers). U5 is mitigated in
`1.0.0-caliclan.4` by `KeliverImage.installSingleton()` from the
`keliver-image` module. U8 is already actionable via
`dispatchers.ui`.

---

## Architecture, in 30 seconds

```
┌─────────────────┐    Zipline RPC over QuickJS    ┌─────────────────┐
│  Your host app  │ ◄────────────────────────────► │  Guest .zipline │
│  (Android/iOS)  │                                 │  (compiled JS)   │
│                 │                                 │                  │
│ TreehouseApp +  │     widget-tag protocol         │  Tier1ShowcaseS- │
│ M3 widgets +    │     (kotlinx-serialization)     │  creen, your     │
│ HostX services  │                                 │  screens, etc.   │
└─────────────────┘                                 └─────────────────┘
```

- **Host** holds the schema-host protocol, the M3 widget implementations, and
  any "HostX" services (HostConsole, HostSnackbar, anything you bind via
  `zipline.bind`).
- **Guest** is a Kotlin/JS module that emits a `.zipline` bundle. The guest
  uses generated `schema.compose.*` widgets which look exactly like normal
  Compose widgets but emit protocol messages instead of rendering directly.
- **Dev server** (in this repo's `dev-server/` module) serves the latest
  `.zipline` bundle over HTTP + hot-reload over WebSocket.

The host never imports guest code; the guest never imports host code. They
communicate through the schema (in `schema/`) and the generated protocol
modules.

---

## The fast path — `keliver-material` (no schema authoring) — NEW in 0.2.0

Steps 1–4 below describe authoring **your own** schema (the
original reference integration's path). Most adopters don't need to: **the
current line ships `keliver-material`, a batteries-included library of 76
Compose/Material3-parity widgets** so you can write server-driven screens that read like native
Compose *without defining a single widget*. This is the recommended starting
point.

```kotlin
// guest screen authored entirely with published keliver-material widgets
import dev.keliver.layout.compose.Column
import dev.keliver.material.compose.StyledText
import dev.keliver.material.compose.StyledBox
import dev.keliver.material.compose.RichText
import dev.keliver.material.compose.AnimatedBorder
import dev.keliver.material.api.TextSpan

@Composable
fun PromoCard() {
  StyledBox(
    gradientColorsArgb = listOf(0xFFFFFCFC.toInt(), 0xFFFFEEEE.toInt(), 0xFFFFF3EE.toInt()),
    gradientStops = listOf(0.0f, 0.55f, 1.0f), gradientDirection = 3, // diagonal
    cornerRadiusDp = 12, fillWidth = true, paddingDp = 16,
  ) {
    Column(width = Constraint.Fill) {
      // inline gradient-filled text (AnnotatedString-style spans)
      RichText(spans = listOf(
        TextSpan(text = "Make your UPI ID ", bold = true, colorArgb = 0xFF111111.toInt()),
        TextSpan(text = "sound like you", bold = true,
                 gradientColorsArgb = listOf(0xFFFF3E3E.toInt(), 0xFFFF552B.toInt())),
      ), fontSize = 18)
      // a comet/glow animated border (host-side animation, zero per-frame RPC)
      AnimatedBorder(effect = 1 /* gradientSweep */, cornerRadiusDp = 8) {
        StyledText(text = "Personalise now", fontSize = 14, bold = true)
      }
    }
  }
}
```

### Widget catalog (highlights)

| Group | Widgets |
|---|---|
| Layout | `Column`, `Row`, `Box`, `Spacer`, `StyledBox` (bg/gradient/border/corner/elevation/padding/offset/onClick), `ScrollableColumn`, `FlowRow`, `FlowColumn`, `Surface`, `Scaffold` |
| Text | `StyledText` (size/weight/color/italic/underline/overflow/letter-spacing/line-height/color-role), **`RichText` + `TextSpan`** (inline mixed-style **and gradient-filled** runs) |
| Buttons & input | `Button` (container/content/corner), `OutlinedButton` (leading icon), `TextButton`, `ElevatedButton`, `FilledTonalButton`, `FAB`/`ExtendedFAB`, `TextField` / `OutlinedTextField` (label, ₹-style `leadingText`, `keyboardType`, `maxLines`, `isError`, `supportingText`, border/corner), `Checkbox`, `Switch`, `RadioButton`, `Slider` |
| Images & media | `AsyncImage` (Coil 3; size, `contentScale`, `blurDp`, `fillWidth`, **`tintArgb`**) |
| Containers | `Card`, `ElevatedCard`, `OutlinedCard`, `Chip`/`FilterChip`/`InputChip`/`SuggestionChip`, `Badge`, `Divider`/`VerticalDivider` |
| Navigation & overlays | `TopAppBar`, `BottomAppBar`, `NavigationBar`, `NavigationRail`, `TabRow`/`Tab`, `BottomSheet` (ime-aware), `AlertDialog`, `Dialog`, `Snackbar`, `DropdownMenu`, `Tooltip` |
| Lazy | `LazyColumn`, `LazyRow`, `LazyVerticalGrid`, `LazyHorizontalGrid`, `HorizontalPager`/`VerticalPager` (auto-scroll + dots) |
| Feedback/anim | `CircularProgressIndicator`, `LinearProgressIndicator`, `Shimmer`, `AnimatedVisibility`, **`AnimatedBorder`** (5 host-side border effects: comet / gradientSweep / pulse / marchingAnts / glow) |
| Theming | `Theme` (server-driven Material3 light/dark palette) |
| Interactivity | `Clickable` (wrap any bare content to make it tappable) |

### Universal modifiers — compose like native

`keliver-material` ships a universal visual-modifier system: chain
`Modifier.background(...).cornerRadius(...).padding(...).border(...).shadow(...)
.size(...).fillWidth().offset(...).blur(...).alpha(...).gradientBackground(...)
.rotate(...).scale(...).aspectRatio(...).animateContentSize()` on **any** widget,
exactly like native Compose — no per-widget plumbing.

Sizing has distinct semantic layers: use `Constraint` for a `Row`, `Column`, or
layout `Box` itself; layout-scope modifiers or parent alignment for its
children; and universal modifiers for non-layout widgets. Modifier order is
observable, and fill operations require bounded parent space. See the
[sizing and layout contract](LAYOUT_CONTRACT.md) for examples and the two
widget-specific `fillWidth` exceptions.

### How to consume it

You depend on the published `keliver-material-*` modules and run **one** codegen
step that generates the treehouse protocol adapters from the **published** schema
(no schema sources of your own). This is exactly the
first adopter app's consumer setup,
verified end-to-end (Android APK + guest bundle) against Central `0.2.0`.

`gradle/libs.versions.toml`:

```toml
[versions]
keliver = "0.4.1"

[libraries]
keliver-material-schema     = { module = "dev.keliver:keliver-material-schema",     version.ref = "keliver" }
keliver-material-widget     = { module = "dev.keliver:keliver-material-widget",     version.ref = "keliver" }
keliver-material-modifiers  = { module = "dev.keliver:keliver-material-modifiers",  version.ref = "keliver" }
keliver-material-compose    = { module = "dev.keliver:keliver-material-compose",    version.ref = "keliver" }  # guest composables
keliver-material-composeui  = { module = "dev.keliver:keliver-material-composeui",  version.ref = "keliver" }  # host renderers

[plugins]
keliver-generator-protocol-guest = { id = "dev.keliver.generator.protocol.guest", version.ref = "keliver" }
keliver-generator-protocol-host  = { id = "dev.keliver.generator.protocol.host",  version.ref = "keliver" }
```

A tiny `:shared-protocol-guest` (and `:shared-protocol-host`) module runs the
codegen off the **published** schema coordinate — pin it to the catalog version
so a single `keliver =` bump can't drift:

```kotlin
// shared-protocol-guest/build.gradle.kts
plugins {
  alias(libs.plugins.kotlinMultiplatform)
  alias(libs.plugins.keliver.generator.protocol.guest)
}
redwoodSchema {
  source = "dev.keliver:keliver-material-schema:${libs.versions.keliver.get()}"
  type   = "dev.keliver.material.KeliverMaterial"
}
```

The host binds the generated widget system from `keliver-material-composeui`
(`ComposeUiKeliverMaterialWidgetSystem(imageLoader)`); the guest authors screens
with the `dev.keliver.material.compose.*` composables. Everything else in this
guide (host `TreehouseApp.Spec`, the dev loop, host services, `keliver-http`)
applies unchanged.

> **When to author your own schema instead** (Steps 1–4): you need bespoke
> widgets `keliver-material` doesn't cover, or a deliberately minimal protocol
> surface. Otherwise prefer `keliver-material` — it's the path under active
> development and the one the reference apps dogfood.

---

## Step 1 — Vendor Keliver

Add it as a git submodule:

```bash
git submodule add https://github.com/waliasanchit007/ServerDrivenUI third_party/keliver
git submodule update --init --recursive
```

In your top-level `settings.gradle.kts`, include each module with its
`projectDir` pointing inside the submodule. (`includeBuild` does not work
here — the Keliver modules don't apply `maven-publish`, so there are no
Maven coordinates to substitute.)

```kotlin
include(":shared")
project(":shared").projectDir = file("third_party/keliver/shared")

include(":shared-widget")
project(":shared-widget").projectDir = file("third_party/keliver/shared-widget")

include(":shared-modifier")
project(":shared-modifier").projectDir = file("third_party/keliver/shared-modifier")

include(":shared-protocol-host")
project(":shared-protocol-host").projectDir = file("third_party/keliver/shared-protocol-host")

include(":shared-protocol-guest")
project(":shared-protocol-guest").projectDir = file("third_party/keliver/shared-protocol-guest")

include(":schema")
project(":schema").projectDir = file("third_party/keliver/schema")

include(":schema-types")
project(":schema-types").projectDir = file("third_party/keliver/schema-types")

include(":presenter")
project(":presenter").projectDir = file("third_party/keliver/presenter")
```

You will also need to copy the `pluginManagement {}` and
`dependencyResolutionManagement {}` blocks from
`third_party/keliver/settings.gradle.kts` (or merge them with yours) — they
declare the Keliver Maven repo and the Compose dev repo that the modules
expect.

### Modules — what to include

**Host side** (always):

| Module                    | Why                                                            |
|---------------------------|----------------------------------------------------------------|
| `shared`                  | `HostConsole`, `HostSnackbar`, `SduiAppService`, `RealHostSnackbar` |
| `shared-widget`           | M3 widget implementations (Box, Column, Button, ...)           |
| `shared-modifier`         | Generated modifier interfaces (transitive — needed at link time)|
| `shared-protocol-host`    | `SduiSchemaHostProtocol.Factory` for TreehouseApp              |
| `schema`                  | Schema sources + `SduiSerializersModule`                       |
| `schema-types`            | Color/typography enums (KMP) used inside `@Modifier` properties |

**Guest side** (always):

| Module                    | Why                                                            |
|---------------------------|----------------------------------------------------------------|
| `presenter`               | The guest Kotlin/JS module — copy wholesale and rename, or model your own on it (see Step 4)|
| `shared-protocol-guest`   | Guest-side protocol counterpart                                |

**Optional**:

| Module                    | Why                                                            |
|---------------------------|----------------------------------------------------------------|
| `composeApp`              | The reference KMP host module — use as-is to skip writing your own iOS framework target, or read it as a template |
| `dev-server`              | Local hot-reload dev server (Ktor + WebSocket)                 |

### gradle.properties — merge these into yours

Keliver's `gradle.properties` has a few keys you MUST merge into the
consumer project, or builds will fail in confusing ways:

```properties
# Workaround for Compose Multiplatform linker issue CMP-8845 — without
# this, iOS link fails. Mandatory on 0.4.x (Kotlin 2.2). Kotlin 2.3.20
# removed the property: from 0.5.0 (Kotlin 2.4) it does nothing but warn,
# so leave it out there.
kotlin.native.cacheKind=none

# Keliver's presenter relies on this being off; turning it on breaks
# JS codegen.
kotlin.incremental.js.ir=false

# Recommended for headroom — Keliver codegen is memory-heavy.
org.gradle.jvmargs=-Xmx4096M -Dfile.encoding=UTF-8

# Android — required by AGP namespace + Compose Compiler integration.
android.nonTransitiveRClass=true
android.useAndroidX=true
```

### Maven Central (no auth)

Keliver `0.4.1` is published to **Maven Central** under `dev.keliver:keliver-*`.
If your build already has `mavenCentral()` in `dependencyResolutionManagement`
(most do), there's **nothing to set up** — no GitHub PAT, no `gpr.user`/
`gpr.token`, no private repo, and no content-filter workaround:

```kotlin
dependencyResolutionManagement {
    repositories {
        mavenCentral()
        google()
    }
}
```

Then depend on the single-import facades:

```kotlin
implementation("dev.keliver:keliver-host:0.4.1")    // host side
implementation("dev.keliver:keliver-guest:0.4.1")   // guest module
```

(`0.4.x` is the current line — `0.1.0` was the first public release, `0.2.0`
added the **`keliver-material`** batteries-included widget library (see the next
section), `0.3.0` added Icon + ListItem, DropdownMenu/SegmentedButtonRow in
the portal, and `dev.keliver:portal-sql`, and `0.4.0` changed the portal
document model (new `PropValue` kinds: tokens, conditions, templates, lists,
arithmetic). Pre-`1.0`, so the API may still evolve; the Zipline wire format is
stable within a line. Kotlin package names stay `dev.keliver.*`, so `import`
statements don't change.)

### Optional: the keliver BOM

Keliver publishes a Bill-of-Materials that pins every `keliver-*` artifact to one
version. Import it as a `platform` and omit versions on the individual deps:

```kotlin
implementation(platform("dev.keliver:keliver-bom:0.4.1"))

implementation("dev.keliver:keliver-host")            // version comes from the BOM
implementation("dev.keliver:keliver-treehouse-host")
implementation("dev.keliver:keliver-guest")
```

Keliver's modules are only guaranteed to work together at the **same** version, so
the BOM (one coordinate to bump) is the recommended way to keep them in lock-step.

### Toolchain — what your build must use

Keliver `0.4.1` is compiled with **Kotlin 2.2.0** (KSP `2.2.0-2.0.2`, Coroutines
`1.10.2`, Serialization `1.9.0`, AGP `8.12`). Kotlin's metadata rule means a
consumer on an **older** Kotlin than 2.2.0 can't read keliver's classes — the
symptom is `Cannot access class '…' — missing or conflicting dependencies` — so
treat **Kotlin 2.2.0 as the floor**.

⚠️ **Zipline can set the real Kotlin version, not your catalog.** Keliver
guests require the Zipline Gradle plugin, and the plugin brings its own
`kotlin-gradle-plugin`. Keliver `0.4.1` is built with Zipline **1.22.0**: pin
that. A newer Zipline plugin floats your build's Kotlin compiler regardless of
what your catalog pins (`zipline-gradle-plugin:1.26.0`, for example, depends on
`kotlin-gradle-plugin:2.3.10`), and then needs a KSP release on that Kotlin's
line.

- Compose Multiplatform **1.8.2** and AGP **8.12+** are what Keliver itself
  builds with.

### Copy-paste version catalog

This `gradle/libs.versions.toml` is the toolchain that built a real multi-module
Compose Multiplatform consumer end-to-end (Android APK + iOS framework),
originally verified against keliver `0.2.0` and unchanged since — `keliver` is
pinned to the current `0.4.1` line. Paste it and trim what you don't use:

```toml
[versions]
keliver = "0.4.1"
kotlin = "2.2.0"            # keliver's metadata floor; see the Toolchain note
ksp = "2.2.0-2.0.2"
zipline = "1.22.0"          # the version keliver 0.4.1 is built with; a newer one can float Kotlin
composeMultiplatform = "1.8.2"
agp = "8.12.0"

[libraries]
# Single-facade artifacts — pull in the host/guest runtime + Zipline.
keliver-host  = { module = "dev.keliver:keliver-host",  version.ref = "keliver" }
keliver-guest = { module = "dev.keliver:keliver-guest", version.ref = "keliver" }
# ...or pin the whole keliver-* set with the BOM (then drop the version.ref above):
# keliver-bom = { module = "dev.keliver:keliver-bom", version.ref = "keliver" }

[plugins]
kotlinMultiplatform  = { id = "org.jetbrains.kotlin.multiplatform", version.ref = "kotlin" }
kotlinAndroid        = { id = "org.jetbrains.kotlin.android", version.ref = "kotlin" }
composeCompiler      = { id = "org.jetbrains.kotlin.plugin.compose", version.ref = "kotlin" }
composeMultiplatform = { id = "org.jetbrains.compose", version.ref = "composeMultiplatform" }
ksp                  = { id = "com.google.devtools.ksp", version.ref = "ksp" }
zipline              = { id = "app.cash.zipline", version.ref = "zipline" }
androidApplication   = { id = "com.android.application", version.ref = "agp" }
androidLibrary       = { id = "com.android.library", version.ref = "agp" }

# Keliver schema + codegen Gradle plugins — only if you define your own schema.
keliver-schema                   = { id = "dev.keliver.schema", version.ref = "keliver" }
keliver-generator-compose        = { id = "dev.keliver.generator.compose", version.ref = "keliver" }
keliver-generator-widget         = { id = "dev.keliver.generator.widget", version.ref = "keliver" }
keliver-generator-protocol-host  = { id = "dev.keliver.generator.protocol.host", version.ref = "keliver" }
keliver-generator-protocol-guest = { id = "dev.keliver.generator.protocol.guest", version.ref = "keliver" }
keliver-generator-modifiers      = { id = "dev.keliver.generator.modifiers", version.ref = "keliver" }
# Optional, from 0.5.0, on the Android app module: a baseline profile for the generated host code
# (off unless applied; docs/DEVICE_HOST.md, "Baseline profiles").
keliver-generator-host-baseline-profile = { id = "dev.keliver.generator.host-baseline-profile", version.ref = "keliver" }
# Experimental, 0.5.0: your own composables as app components (below).
keliver-app-components = { id = "dev.keliver.app-components", version.ref = "keliver" }
```

### App components: your own composables in guest screens (0.5.0, experimental)

Annotate a composable in your **commonMain** with `@KeliverAppComponent`. It comes from
`dev.keliver:keliver-compose-annotations` and needs `@OptIn(ExperimentalKeliverAppComponentsApi::class)`.
A guest screen can then call that composable by the same name, from `dev.keliver.<your package>`, and
the host draws your real function. Apply `dev.keliver.app-components` to the module that declares the
composable. That module needs a `jvm()` target, because the generator reads the signatures from its
JVM classes. If your shared UI module has none (Android and iOS only), put the exported components in
a small dedicated components module that has one; that module needs a JVM `actual` only for what it
declares. Then point `keliverAppComponents { … }` at four modules of yours:

- the group's schema module (`dev.keliver.schema`);
- its widget module (`dev.keliver.generator.widget`);
- its guest module (`dev.keliver.generator.compose`, on top of `keliver-compose-core-compose`);
- its host module (Compose UI, on top of `keliver-compose-core-composeui`, depending on your module).

Name your root as well (`root { packageName; name; schemaDir }`). Keliver's groups keep Keliver's
tags in it (core at 10), and your group takes **100**.

The bundle module (the one that applies `app.cash.zipline` or `dev.keliver.zipline`) is usually not the module
that applies `dev.keliver.app-components`: it depends on your guest module. It applies
`dev.keliver.compose-manifest`, which writes the generated groups and levels the guest compiled against into
the signed manifest (`keliver.compose`; design §33), and **names your group's key itself**:

```
keliverComposeManifest {
  requiredKeys.add("100")
}
```

If no klib on the bundle module's JS classpath carries the key-100 item, the build fails and says where the
item should have come from, instead of producing a bundle that no host can gate. (`keliver-new-publish-target` writes the plugin and this block for an app on 0.5.0 or later that has app components;
an app on 0.4 does not get them, the plugin is not in 0.4's libraries.)

`generateKeliverAppComponents` writes the group and appends to its lock, `keliver-app.lock.json`,
which you commit beside the module. `checkKeliverAppComponents` runs as part of `check`. It fails
when a generated file is stale, when a component was removed or its signature changed (old bundles
still send its tag), or when the lock was edited by hand.

**Drawing layers.** A host refuses a frame whose tree is too deep for its drawing thread (see
[`DEVICE_HOST.md`](DEVICE_HOST.md), "Android's drawing thread"), and weighs your component by the layers
it draws: `@KeliverAppComponent(drawingLayers = n)`. Count 1 for each clip, `graphicsLayer`, alpha,
rotation, scale or shadow, 2 for a `Surface`, `Card` or `AnimatedVisibility`, and 3 for a `verticalScroll`
or `horizontalScroll`, a lazy list or grid, a pager or an `AnimatedContent`: a Card around a clip around a
scroll is 6. The table in [`DEVICE_HOST.md`](DEVICE_HOST.md) has the other widgets; when in doubt, take the
higher number. Left out, the count is 2, so a component that says nothing may still nest about four real
layers per level before Android's drawing thread ends. Write the number itself, 0 to 16 (a constant's name
is refused). Once the lock records it, it may go down, never up: a host with the higher count would refuse a
bundle that draws today, so a component that needs more is a new component with a new name. If no app and no
bundle with the component was released yet, put `keliver-app.lock.json` back as it was before the component
(from git) and generate again.

To change a signature, keep the old function annotated beside the new one. Mark it
`@Deprecated(level = HIDDEN)` when the new one only adds parameters with defaults, as Compose does.
Leave it as a plain annotated overload when a parameter's type changes. The plugin refuses, and says
why, a component that is:

- declared outside commonMain;
- not public, or not `@Composable`;
- a member of a class, or has a receiver or type parameters;
- given a parameter the generated API cannot carry, such as one of your own classes;
- given a default that names one of your own declarations (use a literal or a Compose value such as
  `MaterialTheme.colorScheme.primary`; your host module then depends on Material 3).

**The host (0.5 line).** `keliver-new-production-host.sh` (with or without `--embed`) and `keliver-new-ios-host.sh`
detect an app with components the way `keliver-new-publish-target` does (the plugin in a build file, or a
`keliver-app.lock.json`; one implementation, `keliver-app-components.py`), and write a host that renders them and
declares their level. The host's widget system is the app root's generated `<Root>WidgetSystem` (core, the Keliver
groups your root lists in `keliverAppComponents { root { keliverGroups } }`, and your group), its protocol the
root's, and `HostFeatures.kt` declares key 100 from your composeui module's own `ComposeApi.KEY` and `.LEVEL`; it declares
coil's level only when your root lists `coil` (and the pickers and overlays levels only with the flags). It reads the names
from your `keliverAppComponents { … }` block, in whichever build file holds it (the plugin may be applied by its id, a
version-catalog alias or a convention plugin: the block is what counts), so the block must spell `schemaPackage`,
`schemaName`, `hostDir` (`file('…')` or `project(':x').file('…')`) and `root { packageName; name }` as plain literals (no
`$` interpolation), and `keliverGroups` as a list of string literals; the generated renderers must be committed (it
refuses otherwise: run `generateKeliverAppComponents`). Your modules reach the host **from your build**, as a composite
build: the standalone host's `settings.gradle` gets `includeBuild('..')` with the app's composeui module and the
module that applies the host protocol generator (`dev.keliver.generator.protocol.host`, by id or catalog alias, with
`redwoodSchema { type }` naming your root) substituted in; an `--embed` module in your own Gradle build takes them as
project dependencies, and into another app it prints the lines for that app's `settings.gradle` (a relative
`includeBuild` path: the two repositories must be checked out side by side). **Target requirements:** the composeui
module must be consumable by the host: for iOS it needs `jvm()` **as well as** the iOS targets (the host's shared source
set also compiles for the JVM), and for Android a `jvm()` or Android target; the scaffolder refuses early when the
module's own `kotlin { }` block lacks them. `--pickers` and `--overlays` apply only to a root that lists those groups. An
app without components, and the 0.4 line, get exactly the host they got before.

[`app-components-fixture/`](../app-components-fixture) is a complete example: two components, one
with a slot and one with an event, a nullable parameter and an expression default, and a same-source
pixel test. Design:
[`COMPOSE_GENERATOR_DESIGN.md` §27](COMPOSE_GENERATOR_DESIGN.md).
**Not on Maven Central yet:** the plugin runs `keliver-compose-generator` as
`dev.keliver:keliver-compose-generator:<plugin version>`. The build publishes it
([MS4-54](MS4_PLAN.md): a "tool" publishing mode, no API dump), but no release carries it yet: it goes out
with the 0.5.0 candidate (C2), so until then the plugin works only inside this repository's build or
against a local repository.

---

## Step 2 — Host boilerplate (Android)

The reference `MainActivity` is `androidApp/src/main/kotlin/com/example/serverdrivenui/MainActivity.kt`
(308 lines, includes hot-reload + dev controller wiring). Stripped to
essentials, the minimum looks like this:

```kotlin
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.lifecycle.lifecycleScope
import androidx.compose.runtime.remember
import app.cash.zipline.Zipline
import app.cash.zipline.loader.LoaderEventListener
import app.cash.zipline.loader.ManifestVerifier
import app.cash.zipline.loader.asZiplineHttpClient
import com.example.serverdrivenui.TreehouseHelper                      // Java helper (Android factory)
import com.example.serverdrivenui.schema.SduiSerializersModule
import com.example.serverdrivenui.schema.protocol.host.SduiSchemaHostProtocol
import com.example.serverdrivenui.schema.widget.SduiSchemaWidgetSystem
import dev.keliver.console.DefaultKeliverConsole
import dev.keliver.console.KeliverConsole
import com.example.serverdrivenui.shared.HostSnackbar
import com.example.serverdrivenui.shared.RealHostSnackbar
import com.example.serverdrivenui.shared.SduiAppService
import dev.keliver.treehouse.TreehouseApp
import dev.keliver.treehouse.composeui.TreehouseContent
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import okhttp3.OkHttpClient

class MainActivity : ComponentActivity() {
    private val manifestUrlFlow = MutableStateFlow("https://your-cdn/manifest.zipline.json")

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // Android uses the Android-specific TreehouseAppFactory overload
        // (it needs a Context for cache storage). The repo wraps that in a
        // small Java helper because the Kotlin extension is awkward to call
        // from Kotlin (KT-50800-ish). Either copy `TreehouseHelper.java`
        // from this repo into your app, or call `TreehouseAppFactoryAndroidKt
        // .TreehouseAppFactory(...)` directly with `applicationContext`.
        // The underlying TreehouseAppFactory's loaderEventListener
        // parameter is non-null at the Kotlin layer — passing null
        // crashes at first use with `Parameter specified as non-null
        // is null`. Use a no-op base instance, or override methods like
        // cacheStorageFailed for production observability.
        val loaderListener = object : LoaderEventListener() {}

        val factory = TreehouseHelper.createTreehouseAppFactory(
            /* context = */ applicationContext,
            /* httpClient = */ OkHttpClient().asZiplineHttpClient(),
            /* manifestVerifier = */ ManifestVerifier.NO_SIGNATURE_CHECKS,
            /* loaderEventListener = */ loaderListener,
            /* hostProtocolFactory = */ SduiSchemaHostProtocol.Factory,
        )

        val spec = object : TreehouseApp.Spec<SduiAppService>() {
            override val name = "myapp"
            override val manifestUrl = manifestUrlFlow.asStateFlow()
            override val serializersModule = SduiSerializersModule

            // Hold strong refs to bound host services so Zipline's
            // GC-monitored proxy doesn't lose them. (Gotcha 4 below.)
            //
            // `hostSnackbar` is `lateinit var` because its constructor
            // needs `treehouseApp.dispatchers.zipline`, which only exists
            // once the factory has created the TreehouseApp. Populating
            // it inside bindServices guarantees correct wiring before any
            // guest call can fire. (Gotcha 3 below.)
            //
            // `DefaultKeliverConsole` ships in `keliver-console` (and is
            // re-exported through the `keliver-host` facade). It writes
            // `[Keliver/<level>] <message>` via `println`, which lands
            // on Logcat on Android, the Xcode console on iOS, and
            // stdout on the JVM. Subclass `DefaultKeliverConsole` and
            // override `output(line)` to route to `android.util.Log` /
            // SLF4J / NSLog / your preferred logger.
            //
            // (The original reference integration's `AndroidRealHostConsole`
            // is its own custom impl predating the keliver-console
            // module — adopters writing fresh code should reach for
            // `DefaultKeliverConsole` first.)
            private val hostConsole = DefaultKeliverConsole(tag = "MyApp")
            private lateinit var hostSnackbar: RealHostSnackbar

            override suspend fun bindServices(
                treehouseApp: TreehouseApp<SduiAppService>,
                zipline: Zipline,
            ) {
                zipline.bind<KeliverConsole>("console", hostConsole)
                hostSnackbar = RealHostSnackbar(
                    ziplineDispatcher = treehouseApp.dispatchers.zipline,
                )
                zipline.bind<HostSnackbar>("snackbar", hostSnackbar)
            }

            override fun create(zipline: Zipline) = zipline.take<SduiAppService>("app")
        }

        val treehouseApp = factory.create(appScope = lifecycleScope, spec = spec)

        setContent {
            MaterialTheme {
                val widgetSystem = remember { SduiSchemaWidgetSystem(CmpWidgetFactory) }
                val contentSource = remember { SduiContentSource() }
                TreehouseContent(
                    treehouseApp = treehouseApp,
                    widgetSystem = widgetSystem,
                    contentSource = contentSource,
                )
            }
        }
    }
}
```

For the full reference (hot reload over WebSocket, retry callbacks, dev
controller, curated event listener) see `androidApp/.../MainActivity.kt`
in this repo. `CmpWidgetFactory` and `SduiContentSource` come from
`composeApp/src/commonMain/.../App.kt`.

### ⚠️ Remember stability — DO NOT skip this section

The single biggest silent footgun in Keliver integration: holding a
`TreehouseApp` in a `remember(...)` whose key list contains an
**unstable reference**. This was the reference integration's `KNOWN_BUGS.md` #9
— a day of debugging — and it's still the easiest mistake to make.

**The pattern that breaks.** Anonymous lambdas at the call site get a
NEW identity on every recomposition:

```kotlin
@Composable
fun MyScreen(
    onItemTap: (String) -> Unit,       // anonymous lambda from caller → unstable
    quotesFlow: Flow<List<Quote>>,     // .map { ... } inline at caller → unstable
) {
    val app = remember(activity, onItemTap, quotesFlow) {   // ← KEY INSTABILITY
        createTreehouseApp(...)
    }
    // … TreehouseContent(app, …)
}
```

Every recomposition above this composable creates a new `onItemTap` /
`quotesFlow` identity, `remember` invalidates, the factory block runs
again, a brand-new `TreehouseApp` is built. The OLD one is still
alive (nobody closed it) and the two race for the Zipline runtime.
Symptom: the second `TreehouseApp.Spec.bindServices` silently no-ops
its later binds (`console` + `snackbar` are visible to the guest, but
your domain services like `HostQuotesProvider` are not), and the
guest's `take<>` proxies later error with `no such service (service
closed?)`. **Nothing in any log says "your remember key was
unstable" — that's why this gotcha is invisible.**

**The fix.** Wrap unstable lambdas in `rememberUpdatedState`, then
pass adapter lambdas that delegate via the always-current State:

```kotlin
@Composable
fun MyScreen(
    onItemTap: (String) -> Unit,
    quotesFlow: Flow<List<Quote>>,
) {
    val currentOnItemTap by rememberUpdatedState(onItemTap)

    val app = rememberKeliverApp(activity, quotesFlow) {     // ← STABLE KEYS ONLY
        createTreehouseApp(
            onItemTap = { id -> currentOnItemTap(id) },      // adapter, stable identity
            quotesFlow = quotesFlow,
        )
    }
    // … TreehouseContent(app, …)
}
```

[`rememberKeliverApp`][rkapp] (in `:composeApp` `commonMain`,
`com.example.serverdrivenui.shared.RememberKeliverApp.kt`) is a tiny
helper that wraps `remember(...)` with one extra behavior: if the
factory block runs more than once for the same call site, it logs a
LOUD warning the second time. So if you accidentally pass an unstable
key, you'll see it in `logcat` / Xcode console immediately rather than
debug the gotcha #9 ghost. Substitute your own `remember(...)` if you
prefer — the contract is identical, just lose the warning.

Quick checklist when you write a `rememberKeliverApp(…)`:

  - ✅ Activity / ViewController reference: stable
  - ✅ Stable `Flow` from the caller's own `remember { … }`: stable
  - ✅ ViewModel instance: stable for the screen's lifetime
  - ❌ Anonymous lambdas (`{ x -> … }` inline at the call site): UNSTABLE
  - ❌ Inline `.map { … }` on a Flow: UNSTABLE
  - ❌ New `data class` instances built inside the Composable body: UNSTABLE
  - ❌ `mutableStateOf(…)` values: stable identity but if you key on
        the `.value`, that's unstable

When in doubt, wrap with `rememberUpdatedState` and pass an adapter.
The cost is one extra State allocation per recomposition — negligible.

[rkapp]: ../composeApp/src/commonMain/kotlin/com/example/serverdrivenui/shared/RememberKeliverApp.kt

### Step 2 — Dependencies your module needs

### ⚠️ MANDATORY: apply the Zipline Gradle plugin to your host module

Any module that calls `zipline.bind<T>(...)` or `zipline.take<T>(...)`
**must** apply the Zipline Kotlin compiler plugin. Zipline uses a
compiler plugin to rewrite those calls at compile time so they use
generated serializers. **Without the plugin:**

- `zipline.bind<T>(...)` **silently hangs forever** — no error, no
  exception, no log line. Your host's `bindServices` enters but never
  returns. The screen stays blank and you'll be debugging for hours.
- `zipline.take<T>(...)` throws `IllegalStateException: unexpected
  call to Zipline.take: is the Zipline plugin configured?`

This is the most painful integration footgun in Keliver. Apply the
plugin in your host module's `build.gradle.kts`:

```kotlin
plugins {
    // ... your other plugins ...
    alias(libs.plugins.zipline)   // ← REQUIRED
}
```

`:composeApp`, `:presenter`, and Keliver's own `androidApp` all apply
it. New host modules don't get it by default — you have to remember.

The reason Keliver's own `androidApp/build.gradle.kts` is so short is
that it calls `App(treehouseApp = ...)` from `:composeApp` — and
`:composeApp` hides several deps as `implementation`. If you skip that
wrapper and call `TreehouseContent` directly (as Step 2 above does),
you need to declare those deps yourself. Minimum for the snippet above
to compile:

```kotlin
dependencies {
    // Keliver framework — single facade artifact pulls in all the
    // host-side runtime (TreehouseApp, Spec, dispatchers,
    // TreehouseContent, widget interfaces, the modifier base, the
    // protocol modules, plus Zipline + zipline-loader).
    implementation(libs.keliver.host)

    // Reference-integration modules from the submodule — these are
    // application-specific (your schema, your HostConsole / HostSnackbar
    // impls). External adopters writing their own schema replace these
    // with their own equivalents.
    implementation(project(":composeApp"))             // M3 widget facade + helpers
    implementation(project(":shared"))                 // HostConsole, HostSnackbar, RealHostSnackbar
    implementation(project(":shared-protocol-host"))   // SduiSchemaHostProtocol.Factory

    // Android
    implementation(libs.androidx.activity.compose)
    implementation(libs.okhttp)

    // Compose
    implementation(compose.runtime)
    implementation(compose.foundation)
    implementation(compose.material3)
    implementation(compose.ui)
}
```

The `libs.keliver.host` reference assumes a version catalog entry:

```toml
# gradle/libs.versions.toml
[versions]
keliver = "0.4.1"

[libraries]
keliver-host  = { module = "dev.keliver:keliver-host",  version.ref = "keliver" }
keliver-guest = { module = "dev.keliver:keliver-guest", version.ref = "keliver" }
```

Migration from the pre-facade setup: replace
`libs.redwood.treehouse.host`, `libs.redwood.treehouse.host.composeui`,
`libs.redwood.compose`, `libs.redwood.widget`, `libs.redwood.treehouse`,
`libs.redwood.protocol.host`, `libs.redwood.protocol`,
`libs.zipline.loader`, and `libs.zipline` (host side) with the single
`libs.keliver.host` line. The pre-facade `libs.redwood.*` catalog
entries still work — the facade is additive.

### If you use AsyncImage: call `KeliverImage.installSingleton()`

Keliver's `AsyncImage` widget is backed by **Coil 3**. Coil 3's default
singleton ImageLoader has **no network fetcher** — `AsyncImage` with an
HTTP URL silently fails (empty slot, no exception). The
`keliver-image` module ships a one-line helper that wires the
platform-appropriate fetcher (OkHttp on Android/JVM, Ktor 3 + Darwin
engine on iOS).

Re-exported through `dev.keliver:keliver-host`, so adopters on the
facade get it transparently.

```kotlin
@Composable
fun App(treehouseApp: TreehouseApp<MyAppService>?) {
    KeliverImage.installSingleton()
    MaterialTheme { /* … your host UI … */ }
}
```

Customize the underlying `ImageLoader.Builder` via the `additional`
block — adopter sets disk cache size, custom mappers, headers, etc.:

```kotlin
KeliverImage.installSingleton(
    crossfade = true,
    additional = {
        diskCachePolicy(CachePolicy.ENABLED)
        memoryCacheKeyExtras(mapOf("variant" to "dark"))
    },
)
```

Or replace the default network fetcher entirely (e.g. you already
have an `HttpClient` you want Coil to share):

```kotlin
KeliverImage.installSingleton(
    fetcher = {
        add(KtorNetworkFetcherFactory(httpClient = myExistingHttpClient))
    },
)
```

Closes the long-standing KNOWN_BUGS U5 silent-failure shape.

### Step 2b — Host boilerplate (iOS)

iOS has more surface area: you provide your own `ZiplineHttpClient`
backed by `NSURLSession`, you wire `embedAndSignAppleFrameworkForXcode`
as a Run Script build phase, and you add `NSAppTransportSecurity`
exceptions for dev-server URLs.

The reference is `composeApp/src/iosMain/.../MainViewController.kt`
(343 lines). Copy it wholesale and rename, or model your own on it —
the `TreehouseApp.Spec` shape is identical to Android's, with these
iOS-only differences:

- **HTTP client**: `IosZiplineHttpClient(NSURLSession.sharedSession)`,
  defined in the same file. There is no published Keliver-provided iOS
  client; you own this class.
- **HostConsole impl**: `IosRealHostConsole` (also in
  `MainViewController.kt` — `println("JS: $message")`). Copy or rewrite
  to route to your logger.
- **`TreehouseAppFactory` constructor**: iOS uses the pure-Kotlin
  constructor directly (no Context). Requires
  `@OptIn(dev.keliver.leaks.RedwoodLeakApi::class)` at file or call
  site.

### iOS framework wiring (Xcode side)

This trips up most first integrations:

1. **Framework `baseName`** is `"ComposeApp"` (set in
   `composeApp/build.gradle.kts`). In Swift you `import ComposeApp` and
   call `MainViewControllerKt.MainViewController()`. If you rename the
   `composeApp` module, update both sides.
2. **Link SQLite** — Zipline's bundle cache uses SQLite. Add
   `linkerOpts("-lsqlite3")` inside the `binaries.framework { … }` block
   for each iOS target. Missing this gives an obscure linker error from
   Zipline's loader.
3. **`embedAndSignAppleFrameworkForXcode` build phase** — your Xcode
   target needs a Run Script build phase that invokes
   `./gradlew :composeApp:embedAndSignAppleFrameworkForXcode`. See
   `iosApp/iosApp.xcodeproj/project.pbxproj` in this repo for the exact
   script body.
4. **`Info.plist` ATS exceptions** for the dev server. The repo's
   `iosApp/iosApp/Info.plist` has:
   - `NSAllowsLocalNetworking = true`
   - `NSExceptionDomains` for `127.0.0.1` and `localhost`
     (`NSExceptionAllowsInsecureHTTPLoads = true`,
     `NSIncludesSubdomains = true`)
   - `NSLocalNetworkUsageDescription` text (required by iOS 14+)
   Without these, the iOS sim 401/blocks plaintext HTTP to the dev server.

---

## Step 3 — Wire the SnackbarHost (host side)

If you bind `HostSnackbar`, you also need to anchor a `SnackbarHost`
somewhere in your Compose tree to render the actual snackbars. The
`RealHostSnackbar` writes into a singleton `SnackbarHub.state`; anchor
once at the root:

```kotlin
import androidx.compose.material3.SnackbarHost
import androidx.compose.runtime.remember
import com.example.serverdrivenui.schema.widget.SduiSchemaWidgetSystem
import com.example.serverdrivenui.shared.CmpWidgetFactory
import com.example.serverdrivenui.shared.SduiContentSource
import com.example.serverdrivenui.shared.SnackbarHub
import dev.keliver.treehouse.composeui.TreehouseContent

@Composable
fun App(treehouseApp: TreehouseApp<SduiAppService>) {
    Box(modifier = Modifier.fillMaxSize()) {
        val widgetSystem = remember { SduiSchemaWidgetSystem(CmpWidgetFactory) }
        val contentSource = remember { SduiContentSource() }
        TreehouseContent(
            treehouseApp = treehouseApp,
            widgetSystem = widgetSystem,
            contentSource = contentSource,
            modifier = Modifier.fillMaxSize(),
        )
        SnackbarHost(
            hostState = SnackbarHub.state,
            modifier = Modifier.align(Alignment.BottomCenter),
        )
    }
}
```

Notes on stability:
- `widgetSystem` and `contentSource` MUST be `remember`-ed. If they're
  reconstructed each recomposition, `TreehouseContent` tears down the
  guest session and reconnects on every frame.
- `SduiContentSource` is a class (not an object). The `remember { ... }`
  block is doing real work, not just deduplication.

---

## Step 4 — Define a guest screen

> **For the full screen architecture** — Repository → Presenter → Screen,
> the host/guest data split, API (`keliver-http`) + database (host Zipline
> service) sources, and the two presentation styles — see
> **[SCREEN_ARCHITECTURE.md](SCREEN_ARCHITECTURE.md)**, with a runnable
> Workouts example in [`sample/`](../sample).

The guest side is a Kotlin/JS module that compiles to a `.zipline`
bundle. Keliver's `:presenter` is the canonical reference; the minimum
for a new integrator is a 3-file scaffold:

### 4a. The module's build.gradle.kts

Copy `third_party/keliver/presenter/build.gradle.kts` essentially
verbatim and just rename the package paths:

```kotlin
plugins {
    alias(libs.plugins.kotlinMultiplatform)
    alias(libs.plugins.composeCompiler)
    alias(libs.plugins.zipline)
    alias(libs.plugins.keliver.generator.compose)
    alias(libs.plugins.composeMultiplatform)
}

redwoodSchema {
    source = project(":schema")
    type = "com.example.serverdrivenui.schema.SduiSchema"
}

kotlin {
    js {
        browser()
        binaries.executable()
    }

    sourceSets {
        commonMain.dependencies {
            // Keliver framework — single facade pulls in compose
            // runtime, widget interfaces, treehouse-guest /
            // -guest-compose, protocol-guest, and Zipline.
            implementation(libs.keliver.guest)

            // Reference-integration modules — replace with your
            // own schema definitions when adopting Keliver standalone.
            implementation(project(":shared"))
        }
        val jsMain by getting {
            dependencies {
                implementation(project(":shared-protocol-guest"))
                implementation(project(":shared-widget"))
            }
        }
    }
}
```

Migration from the pre-facade setup: the five guest-side
`libs.redwood.*` + `libs.zipline` entries collapse into the single
`libs.keliver.guest` line. The pre-facade `libs.redwood.*` catalog
entries still work — the facade is additive.

The `keliver.generator.compose` plugin (`dev.keliver.generator.compose`) + `redwoodSchema { source =
project(":schema") }` are load-bearing — they generate the
`com.example.serverdrivenui.schema.compose.Column` / `Text` / `Button`
etc. composables from the schema. Without those, guest screen code
won't resolve.

### 4b. main.kt — bind the SduiAppService

```kotlin
package yourapp.guest

import androidx.compose.runtime.Composable
import app.cash.zipline.Zipline
import com.example.serverdrivenui.schema.SduiSerializersModule
import com.example.serverdrivenui.schema.protocol.guest.SduiSchemaProtocolWidgetSystemFactory
import com.example.serverdrivenui.shared.SduiAppService
import dev.keliver.treehouse.StandardAppLifecycle
import dev.keliver.treehouse.TreehouseUi
import dev.keliver.treehouse.ZiplineTreehouseUi
import dev.keliver.treehouse.asZiplineTreehouseUi
import kotlinx.serialization.json.Json

class YourAppService : SduiAppService {
    override val appLifecycle = StandardAppLifecycle(
        protocolWidgetSystemFactory = SduiSchemaProtocolWidgetSystemFactory,
        json = Json { serializersModule = SduiSerializersModule },
        widgetVersion = 1U,
    )

    override fun launch(): ZiplineTreehouseUi {
        val ui = object : TreehouseUi {
            @Composable override fun Show() { MyScreen() }
        }
        return ui.asZiplineTreehouseUi(appLifecycle)
    }

    override fun close() {}
}

fun main() {
    Zipline.get().bind<SduiAppService>("app", YourAppService())
}
```

### 4c. MyScreen.kt

```kotlin
import com.example.serverdrivenui.schema.SchemaArrangement
import com.example.serverdrivenui.schema.SchemaColor
import com.example.serverdrivenui.schema.SchemaHorizontalAlignment
import com.example.serverdrivenui.schema.SchemaTextStyle
import com.example.serverdrivenui.schema.compose.Column
import com.example.serverdrivenui.schema.compose.Text

@Composable
fun MyScreen() {
    Column(
        verticalArrangement = SchemaArrangement.Start,
        horizontalAlignment = SchemaHorizontalAlignment.Start,
    ) {
        Text(
            text = "Hello from the server",
            style = SchemaTextStyle.HeadlineMedium,
            color = SchemaColor.Primary,
        )
    }
}
```

### Build it

```bash
./gradlew :yourGuestModule:compileDevelopmentExecutableKotlinJsZipline
# → build/zipline/Development/manifest.zipline.json + yourGuestModule.zipline
```

Point your dev-server at that directory and your host's `manifestUrl`
at the dev-server, and the guest renders.

### Gotcha — schema composables have NO default values

`@Property` fields on schema widgets are required at the call site —
the codegen emits constructor parameters without defaults. So:

- `Column(...)` requires `verticalArrangement` AND `horizontalAlignment`.
- `Text(...)` requires `text`, `style`, AND `color`.
- `Button(...)` requires `text`, `onClick`, AND whatever else the
  schema declares.

This is the opposite of stock M3 Compose, where most props have
sensible defaults. Don't be misled by IDE auto-completion suggesting
"shorter" signatures — those are the schema's underlying class
properties, not the codegen'd call. Hit `Ctrl-P` on the call site to
see what's actually required.

Caught empirically with `e: HelloScreen.kt: No value passed for
parameter 'verticalArrangement'`. The fix is just to fill in every
property — there's no workaround inside the schema today.

### Guest-side helpers (showHostSnackbar, navigation)

The fancier guest-side ergonomics — host snackbar bridge, navigator,
console proxy — live in `third_party/keliver/presenter/src/jsMain/`
(`Main.kt` + `Navigator.kt`). They're not part of any library;
copy-paste whichever helpers you need into your guest module.

### ViewModel-like patterns in the guest

Keliver ships a `KeliverViewModel` base class + `keliverViewModel { ... }`
Compose entry point that mirror native Android's `ViewModel` API for the
ergonomics that port across to the QuickJS guest.

Re-exported through `dev.keliver:keliver-guest`, so adopters on the facade
get it transparently. What you get:

- **`viewModelScope`** — a `CoroutineScope` defaulting to
  `Dispatchers.Main` (= Zipline dispatcher in the guest). Cancels when the
  hosting `@Composable` leaves the tree.
- **`onCleared()`** — override for cleanup; always call `super.onCleared()`.
- **Same instance across recomposition** — guaranteed by `remember`.

What you don't get (and why): no configuration-change survival (guest
re-runs the whole bundle), no `NavBackStackEntry`-scoped lifetime (the
guest's `Navigator` is opaque today), no DI integration (Kotlin/JS;
adopters pass deps through the factory lambda).

```kotlin
import dev.keliver.vm.KeliverViewModel
import dev.keliver.vm.keliverViewModel
import kotlinx.coroutines.flow.MutableStateFlow

class QuotesViewModel(
    private val quotes: HostQuotesProvider,
) : KeliverViewModel() {
    val state = MutableStateFlow<List<Quote>>(emptyList())
    init {
        viewModelScope.launch {
            state.value = quotes.getQuotes(filter = null)
        }
    }
}

@Composable
override fun Content(navigator: Navigator) {
    val vm = keliverViewModel {
        QuotesViewModel(HostQuotesProviderBridge.instance!!)
    }
    val quotes by vm.state.collectAsState()  // from kotlinx-coroutines-compose
    LazyColumn { quotes.forEach { LazyItem { QuoteCard(it) } } }
}
```

`keliverViewModel { ... }` accepts an optional `key: Any? = null`
parameter — when it changes between recompositions, the existing
VM's `onCleared` runs and the factory builds a fresh instance.
Useful for screens parameterized by an upstream value (a `userId`,
a list filter) that should produce a clean VM when the value
changes:

```kotlin
@Composable
override fun Content(navigator: Navigator, userId: String) {
    val vm = keliverViewModel(key = userId) {
        QuotesViewModel(userId, HostQuotesProviderBridge.instance!!)
    }
    // VM rebuilds + the old viewModelScope cancels when userId changes
}
```

`onCleared` is `protected` — only the framework should invoke it.
Adopters override the callback for cleanup (always calling
`super.onCleared()` to preserve scope cancellation).

Cross-tab persistence (state surviving the tab being unmounted) is a
separate concern — see the heart-save pattern in
`docs/KNOWN_BUGS.md` and the reference integration's `HostExploreSaver`.

### API calls from the guest

QuickJS is sandboxed — the guest can't reach the network directly. (The sandbox
limits your own screens' code. It does not protect from a stolen signing key:
[`DEVICE_HOST.md`](DEVICE_HOST.md), "The signature is the security boundary".) Every
HTTP call has to route through a `ZiplineService` on the host side. To
avoid the per-endpoint boilerplate of writing N `HostXxxProvider`
services, Keliver ships `keliver-http`: a generic
`HostHttpProvider : ZiplineService` you wire ONCE with your existing
`HttpClient`, plus a `KeliverHttp` typed wrapper your guest screens use.

Re-exported through both facades (`dev.keliver:keliver-host` and
`dev.keliver:keliver-guest`), so adopters on the facade get it
transparently.

#### Host side — wire your existing HttpClient once

Pick whichever client library you already use (Ktor / Retrofit / OkHttp).
Reference adapter for Ktor:

```kotlin
import dev.keliver.http.HostHttpProvider
import dev.keliver.http.HttpRequest
import dev.keliver.http.HttpResponse
import dev.keliver.http.bodyBytes
import dev.keliver.http.headerPairs
import dev.keliver.http.queryPairs
import dev.keliver.http.responseOf
import dev.keliver.http.servingRefusal

class KtorHostHttpProvider(
    private val client: HttpClient,
    private val baseUrl: String,
) : HostHttpProvider {
    override suspend fun execute(request: HttpRequest): HttpResponse {
        request.servingRefusal()?.let { throw it }
        val rs = client.request(baseUrl + request.path) {
            method = HttpMethod.parse(request.method)
            request.queryPairs().forEach { (k, v) -> parameter(k, v) }
            request.headerPairs().forEach { (k, v) -> header(k, v) }
            request.bodyBytes()?.let { setBody(it) }
        }
        return request.responseOf(
            status = rs.status.value,
            headers = rs.headers.flattenEntries(),
            body = rs.bodyAsBytes(),
        )
    }
}
```

The five helpers are what make the adapter serve every field of a request:
read `queryPairs()`, `headerPairs()` and `bodyBytes()` (not `query`,
`headers` and `body`, which hold only a part), and answer with
`responseOf`, which gives text or bytes as the guest asked and writes the
header names in lower case. The adapter above reads the whole answer before
it returns; a limit on its size and on its time is yours to add (the
scaffolded hosts stop at 10 MiB and at 10 minutes, and keep no cookies). Throw
`HostHttpFailed(kind, reason)` for a request that got no answer, with no URL
in the reason and no cause, and the guest can tell the kinds apart; whatever
else you throw reaches it as `Other`.

Bind it in your `TreehouseApp.Spec.bindServices`, under the name every guest
takes it by, `HOST_HTTP_SERVICE` (`"HostHttp"`):

```kotlin
bindWithTimeout {
    zipline.bind<HostHttpProvider>(
        HOST_HTTP_SERVICE,
        retain(KtorHostHttpProvider(httpClient, "https://api.example.com")),
    )
}
```

and declare what it serves, so that a guest may send bytes and repeated names:

```kotlin
@OptIn(ExperimentalKeliverHostFeaturesApi::class)
override val hostFeatures = setOf(HOST_HTTP_FEATURE_2) // dev.keliver.capabilities: "keliver.hostHttp@2"
```

Without that line a guest's plain requests work as before, and a request that
needs level 2 is refused in the guest with a message that says so. The
scaffolded production hosts of the 0.5 line have all of this already.

A guest that shows how far an upload or a download is
(`withRequestProgress`, below) makes a second call, `executeWithProgress`. To
serve it, count with Ktor and declare `HOST_HTTP_FEATURE_3` as well; without
that the request is made and the guest logs that it hears nothing:

```kotlin
override suspend fun execute(request: HttpRequest) = exchange(request) {}

override suspend fun executeWithProgress(request: HttpRequest, listener: HostHttpProgressListener) =
    listener.reporting { counter ->       // at most ten a second; closes the guest's listener
        exchange(request) {               // `execute` as above, with this block inside client.request { }
            onUpload { sent, total -> counter.sent(sent, total) }
            onDownload { received, total -> counter.received(received, total) }
        }
    }
```

**Auth, retries, timeouts, base URL** stay on your `HttpClient` (Ktor's
`install(Auth)`, `install(HttpRequestRetry)`, etc.). The `keliver-http`
wire types deliberately don't model these — your existing interceptors
apply to every guest-originated call for free.

#### Guest side — typed calls through KeliverHttp

```kotlin
import dev.keliver.http.KeliverHttp

class QuotesApi(private val http: KeliverHttp) {
    suspend fun list(filter: String?): List<Quote> =
        http.get("/quotes", mapOf("filter" to (filter ?: "")))
    suspend fun create(quote: NewQuote): Quote =
        http.post("/quotes", quote)
}

class QuotesViewModel(
    private val api: QuotesApi,
) : KeliverViewModel() {
    val state = MutableStateFlow<List<Quote>>(emptyList())
    init {
        viewModelScope.launch {
            state.value = api.list(filter = null)
        }
    }
}

@Composable
override fun Content(navigator: Navigator) {
    val http = remember { KeliverHttp(HostHttpProviderBridge.instance!!) }
    val vm = keliverViewModel { QuotesViewModel(QuotesApi(http)) }
    val quotes by vm.state.collectAsState()
    LazyColumn { quotes.forEach { LazyItem { QuoteCard(it) } } }
}
```

Bridge the host service to a guest singleton the same way you bridge other
host services (see the `HostQuotesProviderBridge.instance` pattern in
Step 4½ below). The bridge is a one-line wrapper.

#### Empty-body endpoints

REST endpoints that return `204 No Content`, or that don't accept a
request body, need explicit helpers — the typed `get` / `post` / `put`
/ `delete` would fail trying to deserialize an empty response body or
serialize a missing request body.

```kotlin
// DELETE that returns 204 No Content
http.deleteUnit("/quotes/1")

// POST with no request body (server reads query params or path only)
val result: Quote = http.postEmpty("/quotes/regenerate")

// PUT with no request body (touch / bump / heartbeat patterns)
val updated: Quote = http.putEmpty("/quotes/1/touch")
```

`deleteUnit` returns nothing on success; the typed `postEmpty<Res>` and
`putEmpty<Res>` still parse a typed response body. All three throw
`KeliverHttpException` on non-2xx, same as the body-having variants.

#### Bytes, and names that come more than once

```kotlin
// ?tag=new&tag=short: a list of pairs instead of a map
val tagged: List<Quote> = http.get("/quotes", listOf("tag" to "new", "tag" to "short"))

// An image, a PDF, a protobuf: the bytes as the server sent them
val photo: ByteArray = http.getBytes("/photos/1")
val saved: Photo = http.postBytes("/photos", png, contentType = "image/png")

// Any method, and the answer's headers
val answer = http.requestRaw(HttpRequest.of("PATCH", "/photos/1", body = png, wantsBytes = true))
answer.bytes()
answer.header("ETag")                // whatever the case; the names in `headers` are lower case
answer.headerValues("Set-Cookie")    // each cookie, where the host hands cookies back
```

- **They need a host from 0.5.0 on** (host feature `keliver.hostHttp@2`, which
  Keliver's hosts declare while their API base is set: `keliver.apiBaseUrl` on
  Android, `API_BASE_URL` in `HostConfig.kt` on iOS). An
  older host would drop these fields without a word, so the guest does not
  send the request: it throws `HostHttpFailed` (kind `Refused`), whose message
  names the field and the feature. A bundle that cannot do without them says so for
  the whole app with `HostHttp@2` in `capabilities.txt`, and is then offered
  only to hosts that have it; a screen that can asks
  `KeliverHostFeatures.HOST_HTTP_2 in LocalHostFeatures.current`.
- **A body is at most 10 MiB** (`HOST_HTTP_MAX_BODY_BYTES`), in a request and
  in an answer. Over it the call fails; nothing is cut. Bytes cross to the
  guest as Base64, a third larger and held in memory whole, so a big file
  belongs in a host service that hands the guest a path or a URL.
- A map stays the usual way: a request made with maps and text is the same as
  before on every host.

#### How far an upload or a download is

Ktor's `onUpload` and `onDownload`, around the call instead of in a request
builder, so the repository that makes the request need not change:

```kotlin
class Photos(private val http: KeliverHttp) {
    suspend fun send(png: ByteArray): Photo = http.postBytes("/photos", png, contentType = "image/png")
}

@Composable
fun SendPhoto(photos: Photos, png: ByteArray) {
    val scope = rememberCoroutineScope()
    var sending by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }
    var part by remember { mutableStateOf<Float?>(null) }

    Column {
        Button(enabled = !sending, onClick = {
            scope.launch {
                sending = true
                failed = false
                part = null
                try {
                    withRequestProgress( // dev.keliver.capabilities
                        onUpload = { sent, total -> part = total?.let { sent.toFloat() / it } },
                    ) {
                        photos.send(png)
                    }
                } catch (e: HostHttpFailed) { // no answer: dev.keliver.capabilities
                    failed = true
                } catch (e: KeliverHttpException) { // an answer that is not 2xx, a 413 say: dev.keliver.http
                    failed = true
                } finally {
                    sending = false
                }
            }
        }) { Text("Send") }

        val sent = part
        if (sending && sent != null && sent < 1f) {
            LinearProgressIndicator(progress = { sent })
        } else if (sending) {
            LinearProgressIndicator() // no number yet, or all is sent and the server is at work
        }
        if (failed) Text("Not sent. Try again.")
    }
}
```

- **Draw the bar without a value until a number comes.** The total is null when
  a server names no length or compresses its answer, and an app installed
  before 0.5.0 (no `keliver.hostHttp@3`) counts nothing: the request is made as
  ever, no listener is called, and the guest logs one line.
- **At most about ten calls a second**, with the newest count, and one at the end;
  none after the request has returned, failed or been cancelled. A listener does
  not suspend, and one that throws does not fail the request.
- **Sent is not received.** The upload counts what the phone's system has taken,
  up to a few MiB ahead of the network, so a small body is at 100 % at once. Only
  the answer says that the server has it.
- **On Android a count can go down:** when the body has to be sent again (a
  retry, new credentials), it starts again at 0. iOS does not tell the host about
  a second try, and the count stays at or below the total.
- **Of nested blocks only the innermost counts.** It replaces the outer one whole:
  a block with only `onUpload` silences the `onDownload` of the block around it.
- A request outside `withRequestProgress` is the same as before in every byte.

#### Error handling

`KeliverHttp` typed helpers raise `KeliverHttpException(status, body)`
for non-2xx responses. Adopters who want to inspect 4xx / 5xx without
exceptions can use `http.requestRaw(HttpRequest(...))` which returns the
raw `HttpResponse` with the status code visible.

A request that got no answer at all throws `HostHttpFailed`, and its `kind`
says why, the same on Android and iOS:

```kotlin
try {
    state.value = Loaded(api.list(filter = null))
} catch (e: HostHttpFailed) { // dev.keliver.capabilities
    state.value = when (e.kind) {
        HostHttpFailureKind.Offline, HostHttpFailureKind.Timeout,
        HostHttpFailureKind.NotReady -> Retry
        else -> Broken // Tls, TooLarge, Refused, Other, and any kind added later
    }
}
```

After `Offline` or `Timeout` the request may have reached the server: send a
POST again only when doing it twice is safe.

A whole request gets 60 s. To give one longer (a big upload) or shorter, wrap
the call, as you would set Ktor's per-request `timeout`:

```kotlin
withRequestTimeout(5.minutes) { // dev.keliver.capabilities
    http.postBytes<Saved>("/videos", video)
}
```

Each request inside has the whole time, up to the host's limit (10 minutes in
the scaffolded hosts). `withTimeout` still ends the whole block and stops the
request, as closing the screen does. [`DEVICE_HOST.md`](DEVICE_HOST.md#what-hosthttp-carries)
has the kinds and limits in full. (A host of the 0.4 line names no kind: all
but its refusals read as `Other`.)

#### When to write a per-endpoint `HostXxxProvider` instead

Stick with `KeliverHttp` for ordinary REST calls. Reach for a dedicated
`HostXxxProvider : ZiplineService` when:

- The host has to do work that *isn't* a network call (read from a local
  database, request a runtime permission, save a bitmap to MediaStore).
- The host wants to expose a `Flow<T>` for reactive updates without
  re-polling.
- The call has business-logic shape that doesn't fit "request URL → JSON
  response" (file picker results, complex pagination state, etc.).

Step 4½ below covers that pattern in full.

### Key/value persistence from the guest

QuickJS guests can't reach disk directly — same sandbox constraint as
the network case. Keliver ships `keliver-storage`: a generic
`HostStorage : ZiplineService` you wire ONCE with whatever key/value
backend you prefer (`DataStore<Preferences>` on Android,
`NSUserDefaults` on iOS, an SQLite key/value table, a file-backed
JSON blob), plus a `KeliverStorage` typed wrapper for the guest.

Re-exported through both facades (`dev.keliver:keliver-host`,
`dev.keliver:keliver-guest`).

#### Host side — wire your preferred backend once

Reference adapter for Android `DataStore<Preferences>`:

```kotlin
import dev.keliver.storage.HostStorage

class DataStoreHostStorage(
    private val store: DataStore<Preferences>,
) : HostStorage {
    override suspend fun get(key: String): String? =
        store.data.first()[stringPreferencesKey(key)]

    override suspend fun set(key: String, value: String?) {
        store.edit { prefs ->
            val pk = stringPreferencesKey(key)
            if (value == null) prefs.remove(pk) else prefs[pk] = value
        }
    }

    override suspend fun keys(prefix: String): List<String> =
        store.data.first().asMap().keys
            .map { it.name }
            .filter { it.startsWith(prefix) }
}
```

Bind in your `Spec.bindServices`:

```kotlin
zipline.bind<HostStorage>(HOST_STORAGE_SERVICE, retain(DataStoreHostStorage(dataStore)))
```

That is for a host you write yourself. The scaffolded production hosts of the
0.5 line bind the name already and refuse a second one (an app that bound its own
on a 0.4 host copies its values over once: [`DEVICE_HOST.md`](DEVICE_HOST.md#storage-for-guests-the-05-lines-hosts)),
on Android and iOS: a table named `keliver_storage` in the guest's own SQL database, so it is
kept, deleted and backed up (or not) as that database is. They declare the host
feature `keliver.hostStorage@1`; a bundle that cannot do without storage lists
`HostStorage@1` in its `capabilities.txt`. The 0.4 line's hosts do not bind it.
The SQL database has a feature too, `keliver.hostSql@1`
(`KeliverHostFeatures.HOST_SQL_1`), beside the capability `HostSqlDriver@1`; a
0.4 host binds the database but declares no feature.
A value is at most 1 MiB of UTF-8 (`HOST_STORAGE_MAX_VALUE_BYTES`); `set` fails
with a message that says so, and the old value stays.

iOS adopters: same pattern with `NSUserDefaults.standard`. Encryption,
migrations, and key-namespacing all stay in the host adapter — the
wire surface is deliberately minimal.

#### Guest side — typed persistence through KeliverStorage

```kotlin
import dev.keliver.storage.KeliverStorage

@Composable
override fun Content(navigator: Navigator) {
    val storage = remember { KeliverStorage(HostStorageBridge.instance!!) }
    val vm = keliverViewModel { QuotesViewModel(storage) }
    // …
}

class QuotesViewModel(
    private val storage: KeliverStorage,
) : KeliverViewModel() {
    val saved = MutableStateFlow<List<Quote>>(emptyList())
    init {
        viewModelScope.launch {
            saved.value = storage.get<List<Quote>>("savedQuotes") ?: emptyList()
        }
    }

    suspend fun save(quote: Quote) {
        val next = saved.value + quote
        saved.value = next
        storage.set("savedQuotes", next)
    }
}
```

`KeliverStorage` accepts any `@Serializable` Kotlin type. `set(key, null)`
removes the entry; equivalently `remove(key)` for readability.

#### When NOT to use KeliverStorage

- **Sensitive data** — encrypt at the host adapter (Android Keystore /
  iOS Keychain), the wire string the guest sees is still plaintext
  inside the QuickJS sandbox.
- **Large blobs** (images, audio) — the JSON-string envelope isn't
  ideal. Use a dedicated `HostXxxStore : ZiplineService` with file paths
  or content URIs.
- **Reactive observation** — `KeliverStorage` is read/write only. If
  you need a `Flow<T>` that emits when a key changes, write a dedicated
  service.

### Typed navigation in the guest

Keliver ships `keliver-nav` for guest-owned typed navigation — back
stack, push / pop / replaceAll, per-entry `rememberSaveable` state
preservation, all without per-route RPC boilerplate. Re-exported
through `dev.keliver:keliver-guest`.

Define your routes as a sealed interface (args inline, type-checked
at the call site):

```kotlin
import dev.keliver.nav.*
import kotlinx.serialization.Serializable

@Serializable sealed interface Route {
    @Serializable data object Home : Route
    @Serializable data class QuoteDetail(val id: String) : Route
    @Serializable data class Search(val initialQuery: String? = null) : Route
}
```

Wire `KeliverNavHost` once at the top of your guest's root
`@Composable`:

```kotlin
@Composable
override fun Content(navigator: Navigator) {
    val nav = rememberKeliverNavController<Route>(start = Route.Home)
    KeliverNavHost(nav) { route ->
        when (route) {
            is Route.Home        -> HomeScreen()
            is Route.QuoteDetail -> QuoteDetailScreen(route.id)
            is Route.Search      -> SearchScreen(initialQuery = route.initialQuery)
        }
    }
}
```

Nested screens read the controller via `currentKeliverNavController<R>()`:

```kotlin
@Composable
fun HomeScreen() {
    val nav = currentKeliverNavController<Route>()
    Button(onClick = { nav.navigate(Route.QuoteDetail("42")) }) {
        Text("Open 42")
    }
}

@Composable
fun QuoteDetailScreen(id: String) {
    val nav = currentKeliverNavController<Route>()
    Button(onClick = { nav.pop() }) { Text("Back") }
    Text("Quote $id")
}
```

API surface on `KeliverNavController<R>`:

| Member | What |
|---|---|
| `current: R` | The top of the stack — what `KeliverNavHost` is rendering |
| `backstack: List<R>` | Read-only view, root first, current last |
| `canPop: Boolean` | `true` when there's more than one entry — wire to back-button enabled state |
| `navigate(route)` | Push |
| `pop(): Boolean` | Pop the top; `false` if at root |
| `popUntil { … }: Boolean` | Pop while the predicate is `false` for the new top, or until root |
| `replaceAll(route)` | Replace the entire stack with a single new root |

#### State preservation across navigate-back

Each stack entry is wrapped in its own `SaveableStateHolder` slot, so
a screen's `rememberSaveable` state survives a navigate-away-and-back
round-trip. Pop the entry permanently and its state is cleared.

```kotlin
@Composable
fun SearchScreen(initialQuery: String?) {
    var query by rememberSaveable { mutableStateOf(initialQuery ?: "") }
    // Navigate away to QuoteDetail, then pop back —
    // `query` still holds whatever the user had typed.
}
```

#### After a rotation or a process death (Keliver 0.5, Android)

The stack and every screen's `rememberSaveable` state come back, as with
Navigation's own `NavController`. Nothing to call; the routes must be
`@Serializable`, the sealed type and every route, as above. A result
not yet received (`popWithResult`) is not saved. What cannot be saved,
the size limit, and iOS:
[DEVICE_HOST.md, "What a screen saves"](DEVICE_HOST.md#what-a-screen-saves-a-rotation-and-a-process-death-the-05-lines-hosts).

Code that does not know its route type at compile time (a generic
function) passes the serializer:
`rememberKeliverNavController(start, routeSerializer)`.

`KeliverViewModel`s tied to a screen via `keliverViewModel { … }` get
`onCleared` when their screen is **popped** (the entry leaves the
stack permanently). VMs intentionally do NOT survive a navigate-away
in v1 — if you need a VM that outlives a single screen, lift it up
to a parent route or pass it through host services.

#### What's NOT in v1

- **Host-aware back stack.** v1 keeps the stack entirely in the guest.
  System back needs nothing from you (0.5.0, not yet published): `KeliverNavHost` pops in the
  guest while there is more than one entry. On 0.4, write
  `dev.keliver.compose.BackHandler(enabled = nav.canPop) { nav.pop() }` in the **guest**, beside
  `KeliverNavHost`. On iOS, on a 0.5 host a swipe from the leading edge runs the newest enabled
  handler; 0.4 hosts have none. Deep linking from a notification tap → guest route is a
  v2 feature (separate `HostNavTrigger : ZiplineService`).
- **Animated transitions.** `KeliverNavHost` renders the top route
  directly; no animated-content wrapper yet. Will be added as an
  additive `transition: ...` parameter without breaking existing
  call sites.
- **NavGraph DSL.** Adopters use a `when` block over the sealed route
  type today. A `navGraph { composable<Route.Foo> { … } }` DSL would
  be syntactic sugar on top — deferred until adopters ask.

---

## Step 4½ — Data services (Provider + Navigator + Observer)

If your guest screen needs **data from the host** (a quote feed, a list
of products, the user's saved items, etc.), you want the three-service
pattern. It's the recipe the reference integration's Quotes tab used — wire it
once and you get filtering, tap navigation, and reactive updates from
the host's view model into the guest screen.

From 0.5.0 you do not write these services by hand for a call into your app's
own code: you write one annotated interface, a bridge
([`BRIDGES_HOWTO.md`](BRIDGES_HOWTO.md)). What may never change between your bundles
and hosts already in the stores is in [`COMPATIBILITY_RULES.md`](COMPATIBILITY_RULES.md).

The contract:

| Service              | Direction         | When it runs                           |
|----------------------|-------------------|----------------------------------------|
| `HostXProvider`      | Guest → Host call | Guest calls `getX(filter)` synchronously |
| `HostXNavigator`     | Guest → Host call | Guest calls when the user taps an item |
| `HostXObserver`      | Host → Guest call | Host calls when its data changes       |

`HostQuotesProvider` / `HostQuoteNavigator` / `HostQuotesObserver` in
`shared/Protocol.kt` are the live reference. Copy the shape for your
own data.

### 4½.a — Define the services

```kotlin
// shared/src/commonMain/kotlin/.../Protocol.kt
@Serializable
data class Product(val id: String, val name: String, val priceMinor: Int)

interface HostProductsProvider : ZiplineService {
    // Non-suspend — Zipline 1.26 hangs bind<>() on suspend methods that
    // return @Serializable lists. See gotcha #14.
    fun getProducts(categoryFilter: String?): List<Product>
    fun observe(observer: HostProductsObserver)
}

interface HostProductSelectionNavigator : ZiplineService {
    fun onProductSelected(productId: String)
}

interface HostProductsObserver : ZiplineService {
    fun onProductsChanged()
}
```

### 4½.b — Implement the services on the host

```kotlin
// host module — Android example, mirror this in iosMain.
private class RealHostProductsProvider(
    private val source: (String?) -> List<Product>,
    private val flow: Flow<List<Product>>?,   // host's data flow
    private val scope: CoroutineScope,
) : HostProductsProvider {
    private var observer: HostProductsObserver? = null
    private var observerJob: Job? = null

    override fun getProducts(filter: String?) = source(filter)

    override fun observe(observer: HostProductsObserver) {
        // Replace previous observer + cancel its job.
        observerJob?.cancel()
        this.observer?.close()
        this.observer = observer
        val f = flow ?: return
        observerJob = scope.launch {
            // drop(1) — the first emission is the value the guest already
            // saw in its initial getProducts() call.
            f.drop(1).collect { observer.onQuotesChanged() }
        }
    }
}
```

Then bind in your `TreehouseApp.Spec.bindServices`:

```kotlin
override suspend fun bindServices(
    treehouseApp: TreehouseApp<MyAppService>,
    zipline: Zipline,
) {
    zipline.bind<HostConsole>("console", hostConsole)
    zipline.bind<HostSnackbar>("snackbar", hostSnackbar)
    zipline.bind<HostProductsProvider>("products", productsProvider)
    zipline.bind<HostProductSelectionNavigator>("product-nav", productNav)
    // No bind for HostProductsObserver — that one is implemented and
    // passed BY the guest. See 4½.c.
}
```

### 4½.c — Consume the services on the guest

```kotlin
// presenter/src/jsMain/kotlin/.../ProductsScreen.kt
class ProductsScreen : Screen {
    @Composable
    override fun Content(navigator: Navigator) {
        val provider = HostProductsProviderBridge.instance
        val productNav = HostProductSelectionNavigatorBridge.instance

        var filter by remember { mutableStateOf<String?>(null) }
        var products by remember { mutableStateOf<List<Product>?>(null) }
        var refreshTick by remember { mutableStateOf(0) }

        // Wire the observer once per provider — graceful fallback if the
        // host is older and didn't ship observe().
        LaunchedEffect(provider) {
            if (provider == null) return@LaunchedEffect
            val observer = object : HostProductsObserver {
                override fun onProductsChanged() { refreshTick++ }
            }
            try {
                provider.observe(observer)
            } catch (t: Throwable) {
                // Old host without observe() → snapshot-only mode.
            }
        }

        // Re-fetch whenever the filter changes OR the host signals.
        LaunchedEffect(filter, refreshTick, provider) {
            products = provider?.getProducts(filter)
        }

        // … render products …
    }
}
```

You'll also need a `HostProductsProviderBridge` object in the presenter
module — see `presenter/src/jsMain/.../Main.kt` for the
`HostQuotesProviderBridge` pattern.

### 4½.d — Make the provider/navigator drive routing (optional)

Have `presenter/RootUi` route to your screen automatically when its
provider is bound:

```kotlin
val firstScreen = when {
    HostProductsProviderBridge.instance != null -> ProductsScreen()
    HostQuotesProviderBridge.instance != null   -> QuotesScreen()
    else                                         -> Tier1ShowcaseScreen()
}
```

This way the same guest bundle can serve multiple screens depending on
which services the host binds. The reference integration's host used this
trick — its Quotes tab and its Demo tab both shipped the same bundle, just
with different `bindServices(...)` impls.

### Why three services, not one fat one?

- Provider, navigator, and observer have **different lifecycles**: the
  observer outlives any single getProducts() call, the navigator fires
  on tap, the provider's getProducts() is request/response. Splitting
  them keeps each interface small.
- Provider is **host-owned** (guest calls in), navigator is
  **host-owned** (guest calls in), observer is **guest-owned** (host
  calls in). Different ownership = different services. This is the same
  pattern as `HostSnackbar` + `SnackbarResultCallback`.
- Old guests can ignore observer entirely and still work — the host
  just won't get reactive notifications. Adding observer to an existing
  Provider as a new method is wire-additive (per the rationale on
  `HostSnackbar.showWithResult`).

### Reactive data — `Flow<T>` vs Observer callbacks

Zipline natively serializes `kotlinx.coroutines.flow.Flow<T>` as a wire
type. A `ZiplineService` method can return `Flow<T>` directly and the
guest receives a real Flow that emits values pushed from the host:

```kotlin
// shared/Protocol.kt — Flow-style alternative to the Observer pattern
interface HostQuotesProvider : ZiplineService {
    fun snapshot(filter: String?): List<Quote>       // synchronous fetch
    fun observe(filter: String?): Flow<List<Quote>>  // reactive stream
}

// guest screen
val quotes by HostQuotesProviderBridge.instance!!
    .observe(filter = null)
    .collectAsState(initial = emptyList())
```

When to pick which:

| Use the **Observer-callback** pattern (the reference integration's default) when… | Use **`Flow<T>` return type** (recommended for new providers) when… |
|---|---|
| Cross-boundary signalling needs to flow guest → host (the guest registers a callback service, the host invokes it). The callback shape is more flexible for one-shot results, multi-method observers, etc. | Data flows host → guest only and the consumer is happy with collect semantics. |
| You need a single observer registration that drives multiple host-side data shapes. | The observer's life is tied to a single guest collect block — re-collect resubscribes. |
| You're bounded by KNOWN_BUGS U1 — pre-`bindWithTimeout` Keliver (caliclan ≤ .2) had the suspend-bind hang for `suspend fun X(...): List<T>` shapes. The observer dodges that by being a non-suspend method on the *guest* interface. | You're on caliclan.3+ with `bindWithTimeout` and have verified the specific signature in your stack. |

**Caveat on U1.** The `suspend fun X(...): List<@Serializable T>` shape
hangs `zipline.bind<>()` indefinitely on Zipline 1.26 (KNOWN_BUGS U1).
The hang triggers at bind time, before any guest call — so the
`Flow<T>` alternative is only safe when the method itself is
**non-suspend** and the Flow is the return type. `suspend fun
observe(): Flow<T>` is closer to the U1 shape and should be wrapped
in `bindWithTimeout { … }` so a hang becomes a 30-second
`ZiplineBindTimeoutException` rather than a frozen build.

**Dispatcher note (Keliver gotcha #12 / U8).** Outbound calls on
guest-supplied service proxies (the callback case) need the host code
path to hop onto `treehouseApp.dispatchers.zipline` before invoking
the proxy. For the Flow return case, Zipline's own serializer handles
the dispatcher correctness internally — the host just emits onto its
own scope and Zipline routes emissions onto the QuickJS thread. Both
patterns are safe when wired correctly; the Flow case has less
boilerplate.

The reference integration used the Observer-callback pattern across
`HostQuotesProvider`, `HostWallpapersProvider`, and `HostExploreSaver`
because it pre-dated `bindWithTimeout` and was built defensively
against U1. New integrations on caliclan.3+ should prefer
`Flow<T>` return types for the reactive-stream shape unless one of
the observer-specific use cases above applies.

---

## Step 5 — Dev loop

The dev server in this repo (`dev-server/`) serves the latest `.zipline`
bundle and pushes hot-reload notifications. To run:

```bash
./gradlew :dev-server:run
# or, for the full one-shot dev experience:
./gradlew keliverDev
```

Your host app's `manifestUrl` should point at the dev server:
- **Android emulator** → `http://10.0.2.2:8080/manifest.zipline.json`
  (the emulator's alias for the host's loopback).
- **Android physical device on USB** → `http://127.0.0.1:8080/...` after
  `adb reverse tcp:8080 tcp:8080` exposes the host port. (Or use the
  host's LAN IP if Wi-Fi.)
- **iOS sim** → `http://127.0.0.1:8080/...` directly — the simulator
  shares the host's loopback, no port-forwarding needed. (`adb reverse`
  is Android-only; do not look for an iOS equivalent.)
- **iOS physical device** → host's LAN IP, or an ngrok HTTPS tunnel.
  IP-literal HTTP URLs require the `NSExceptionDomains` ATS entry — see
  Step 2b.

On each guest source change, recompile:
```bash
./gradlew :presenter:compileDevelopmentExecutableKotlinJsZipline
```
…and the dev server pushes a hot-reload event over WebSocket. The host
re-fetches and swaps in the new bundle without restarting.

---

## Gotchas you should internalize before writing your first screen

These come from the original integration's handover notes, which are not in
this repo; [KNOWN_BUGS.md](KNOWN_BUGS.md) is the searchable reference for
silent failures here. The TL;DR:

1. **Add new enums to `SduiSerializersModule`** if you use them as a field
   on a `@Modifier`. Otherwise the whole protocol batch silently fails and
   you get a white screen on the host.
2. **No lambda-typed properties on `@Modifier` classes.** Click handlers
   live on widgets, never modifiers. The codegen will accept a lambda
   modifier property at compile time and silently fail at runtime on JS.
3. **Outbound calls to `ZiplineService` proxies MUST happen on
   `treehouseApp.dispatchers.zipline`.** This includes `callback.onResult`,
   `callback.close()`, `flow.value`. Wire the dispatcher into your HostX
   service constructor (see `RealHostSnackbar`'s ctor) and `withContext`
   around proxy touches. JVM tolerates the wrong thread by luck; iOS K/N
   crashes with `QuickJsException: stack overflow`.
4. **Hold strong refs to bound host services** as `lateinit var` properties
   of your `TreehouseApp.Spec`. Anonymous inline arguments to `zipline.bind`
   GC out from under Zipline and the next guest call errors with "no such
   service".
5. **Use the right manifest URL per platform.** Android emulator →
   `10.0.2.2`. iOS sim → `127.0.0.1` directly (no `adb reverse` — that's
   Android-only). Android USB device → `127.0.0.1` after
   `adb reverse tcp:8080 tcp:8080`. Physical iOS → LAN IP or ngrok HTTPS.
   iOS additionally needs `NSExceptionDomains` in `Info.plist` for
   IP-literal URLs.
6. **A visual that must track a gesture every frame: use the host widget**
   (e.g. the default `PullToRefreshDefaults.Indicator`) **rather than branching
   on a remote state's observed field** (`state.distanceFraction`,
   `state.dismissDirection`). The guest reads the host's value as last
   reported (at most once a frame), so a branch lags a moving gesture by one
   frame ([KNOWN_BUGS.md](KNOWN_BUGS.md) U51).

For anything mysterious, grep [KNOWN_BUGS.md](KNOWN_BUGS.md) for the symptom
before debugging.

---

## When something breaks

1. **Blank screen on host, no exception**: 95% of the time it's gotcha #10
   (an enum on a `@Modifier` not registered in `SduiSerializersModule`).
   Check the guest console (host → `HostConsole.log`) for SerializationException.
2. **"no such service (service closed?)"**: gotcha #11. You're binding
   inline; hold a strong ref in your Spec.
3. **`QuickJsException: stack overflow` on iOS**: gotcha #12. An outbound
   call to a ZiplineService proxy happened off the zipline dispatcher.
4. **App builds but `take<T>("foo")` returns a null bridge**: your guest
   uses a raw lambda-typed parameter on a ZiplineService method. Wrap it
   in a `ZiplineService` callback type (see `SnackbarResultCallback`).

For anything else, search [KNOWN_BUGS.md](KNOWN_BUGS.md) with the failure
mode keywords.

---

## What's NOT yet in this distribution

If you need any of these, expect to either help land them or work around
them:

- **No production load testing**: only showcase-level traffic verified.
- **iOS verified only on sim**: physical iOS devices not yet tested
  end-to-end on this branch.
- **No StateFlow / Flow patterns demonstrated**: would need the same
  dispatcher pattern as gotcha #12. Pattern works but no example yet.

Already shipped (these used to be listed here): **Maven Central publishing**
(`dev.keliver:keliver-*:0.4.1`, no auth — see the Maven Central section above),
the **single-import facades** (`keliver-host` / `keliver-guest`), and the
**`keliver-material` widget library** (no schema authoring — see the fast-path
section above).
