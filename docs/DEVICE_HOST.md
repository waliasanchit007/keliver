# Running your screens on a device

Keliver guests are not Android or iOS application modules. To see your screens
on a device you need a **host**: a small native app that loads your compiled
guest bundle over HTTP and renders it with native widgets.

On Android you have two options; most adopters want the first while they
develop. §3 is the iOS production host.

Before a host of yours reaches a store: from 0.5.0, what may never change between your bundles and hosts
already installed is in [`COMPATIBILITY_RULES.md`](COMPATIBILITY_RULES.md).

## 1. The generic device host (zero Android code) — **development only**

**From tools 0.3.19 this host shows 0.5 apps**, with every widget group of 0.5.0: core, the extras, images,
pickers and overlays. **For a 0.4.x app use the host of tools 0.3.18**: this one refuses a 0.4 bundle, and
says so on the screen.

`keliver-portal-tools` ships a prebuilt host APK in `host/`, plus an installer.
In this guide `bin/` is the unpacked tools bundle's `bin/` folder, not a folder of your app: from your app's
root, call those scripts by their full path.

```bash
# once per device/emulator
bin/keliver-install-device-host.sh              # picks the only attached device
bin/keliver-install-device-host.sh --serial emulator-5554
```

**This APK is a locally built debug artifact that ships inside the tools
bundle.** It is not published to an app store, a Maven repository or a release
page, and the installer never downloads anything. Its SHA-256 sits beside it in
`host/keliver-device-host-<version>.apk.sha256`, and the installer verifies it.

**It is development-only, and it is built that way deliberately.** It carries
**no portal public key**, so it has no identity to verify a signed bundle
against, and it **refuses production mode**:

```
$ adb shell am start -n dev.keliver.portaldevice/dev.keliver.portaldevice.host.MainActivity --es mode prod
```

shows, on the device, "Production mode refused" and tells you to build your own
host. It does not fall back to loading the bundle unverified — an earlier build
did exactly that, logging a warning and continuing with no signature checks.

The key-free property is enforced by the build, not left to the build machine:
the bundle is compiled with `-Pkeliver.devOnlyHost=true`, and
`scripts/build-portal-tools.sh` refuses to package an APK that contains
`assets/portal_ed25519.pub` (KNOWN_BUGS U22).

Then, from your app:

```bash
bin/keliver-new-device-target.sh                # once, adds the device entry point
./gradlew serveDevelopmentZipline --continuous  # serves your bundle on :8080, and rebuilds it after each change
adb shell am start -n dev.keliver.portaldevice/dev.keliver.portaldevice.host.MainActivity
```

The entry point, `device/Main.kt`, calls the app's `HomeRoot()` when it has one
(else `HomeScreen(HomePresenter())`, or your screen's names).

After each Kotlin change, wait for the server's `BUILD SUCCESSFUL`, then force-stop and restart the host
(after an error, its **Retry** is enough). Leave `--continuous` out, and a change is not rebuilt until you serve again.

```bash
adb shell am force-stop dev.keliver.portaldevice
adb shell am start -n dev.keliver.portaldevice/dev.keliver.portaldevice.host.MainActivity
```

### What the host gives your guest

It binds services your presenters can take by name:

| name | type | use |
|---|---|---|
| `HostHttp` | `HostHttpProvider` | your `KeliverHttp` calls; routed through the relay's `/http-replay` (never to a real API) |
| `HostSqlDriver` | `HostSqlDriver` | SQLite for `portal-sql` (host feature `keliver.hostSql@1`, from 0.5.0) |
| `HostStorage` | `HostStorage` | key-value storage, `keliver-storage` (from tools 0.3.19) |

It draws and behaves as a 0.5 host of your own does (§2), because it is built from the same source: the
Material theme with dark mode, edge to edge with the window insets, the locale and text size, the back
gesture, links, and the limits on frames and code size. Two of a scaffolded host's files, `CallGates.kt` and
`GatedHostSqlDriver.kt`, are left out because this host never loads one app behind another. It has no bridges:
a bundle that needs one of your app's own is refused by name.

`HostHttp` fails, stops and limits a request as your own host's does, on the JSON it exchanges with the relay:
the 10 MiB limit on an answer counts that JSON, in which a body of bytes is a third larger (Base64). The relay
refuses a request over 1 MiB.

**When something fails, the screen says so.** A bundle that does not load, an error while your code runs,
a server that does not answer and a refused bundle each show a title, the error and, where there is one,
what to do. **Retry** loads the bundle again: tap it once the server runs, or once the fixed bundle is served.
Opening the host again does not load anything while it is still running. The stack trace is in logcat, under
the tag `PortalDevice`.

The replay fixture set is **hardcoded** in this host, not chosen by you: every
`HostHttp` request asks `http://10.0.2.2:8077/http-replay` for project
`default`, fixture set **`field-researcher`**. So the relay answers from
`field-researcher.json` in your `httpFixturesDir` (default
`portal-fixtures/http/`); with no file of that name, every request fails. Name
your fixture file `field-researcher.json`, or scaffold your own host
(`bin/keliver-new-production-host.sh`) when you need another set or a real API.

### Limits

- **Emulator only.** The host reaches your machine at `10.0.2.2`, the emulator's
  alias for the host loopback. A physical device on your LAN cannot use this
  loop without rebuilding the host against your machine's address.
- **Debug artifact.** Unsigned for release, and it loads UNSIGNED development
  bundles from `serveDevelopmentZipline`. It is a development tool, not a
  shipping container for your app.
- **No production mode.** See above: it refuses, by design.

## 2. Your own production Android host

Shipping to real users needs your own host: your application id, your
portal's public key, signature verification always on. Scaffold one into your
app from this bundle — no Keliver checkout:

```bash
bin/keliver-new-production-host.sh --bundle-server https://bundles.example.com
./gradlew -p host-android assembleDebug        # release: https:// servers + your signing config
```

Run it from your app's root. It writes `host-android/`, a standalone Gradle
build that resolves Keliver from Maven Central only, and that is yours to edit
from then on:

- **production only** — every bundle's manifest must verify against
  `src/main/assets/keliver/portal_ed25519.pub`; there is no development path (that is
  what the generic host above is for);
- **your key, committed** — for a host you will release, make a production key
  first (`keliver-publish --new-signing-key <dir>`) and pass its PUBLIC half:
  `--production-key <dir>/ed25519.pub`. The release build then trusts that key
  alone, and debug builds trust your portal store's, so they keep running what
  your portal publishes ("Give production a key of its own", below). Without it
  the scaffolder copies the store's public key (`keys/ed25519.pub`;
  `bin/keliver-store-path.sh <app>` prints where that is) into every build, and
  warns that the release build trusts a development key. A missing or malformed
  key fails the build;
- **your servers** — `--bundle-server`: the host reads
  `<server>/bundles/index.json` and picks the newest bundle it can run. That is
  the file `keliver-publish` writes, so any static server or CDN works; the
  relay serves it too. Only when the index is a 404 — a relay from tools 0.3.7
  or earlier — does the host ask the relay's
  `GET /bundles/latest?widgetVersion=&caps=` instead, and on the 0.5 line only a
  debug build does: that answer names no hash for the manifest, so any other build
  logs that `bundles/index.json` is missing and loads nothing from that server
  (a cached bundle still starts). (Hosts scaffolded before
  this change know only `/bundles/latest`, so they need the relay.) Optionally, `--api-base-url`, which gives guests the
  `HostHttp` capability over real HTTP, confined to that base (no `..`, no
  redirects, no guest `Host` header). Both live in
  `host-android/gradle.properties`. An `http://` server turns on cleartext
  **app-wide, in debug builds only** — fine for an emulator reaching
  `http://10.0.2.2:8077`; a **release** build with an `http://` server fails
  (the one other exception is the measuring build with loopback servers, "Measuring against the portal", below);
- `--application-id` defaults to `<your package>.host`;
- **the key check** — the scaffolder refuses a file whose real path ends in
  `.priv`. With `--public-key-file` it also refuses a key that is not this app's
  store's `ed25519.pub`, whenever the store resolves: a different key has to be
  named as the production key. With `--production-key` it refuses the store's
  own key, and a file that holds the same key as an `ed25519.priv` beside it or
  in the store (it compares them, and prints neither). A private key has the
  same format as a public one, so it cannot tell every one apart: pass only
  `ed25519.pub`.

### Toolchain per line

The scaffolders write the toolchain that the app's Keliver version
(`appRuntime.keliverVersion`) was built with. Each version has one line, and
each line has one column in `scripts/keliver-runtime-line.sh` (the tools
bundle's `bin/`). For the scaffolders that write a toolchain, that table is
the only place these versions live: `keliver-init`, the device target, the
Android and iOS hosts, the editor (`keliver-new-editor.sh`, since MS4-53
slice 3b: it takes its line's Kotlin and Compose from the table, so a 0.5 app
gets Kotlin 2.4.21 and Compose 1.12.2, and a 0.4 app the 0.4 line's 2.2.0 and
1.8.2) and `keliver-app-wrapper.sh` all read it. The editor of each line is a
different build: the 0.4 editor is `portal-editor`, `portal-flow` and the 0.4
widget libraries; the 0.5 editor is generated-only (`portal-editor`,
`portal-preview`, `portal-compose-render`, `portal-flow` and the guest modules
of the app's `composeGroups`), with no legacy artifact. The release preflight
builds the 0.5 editor at the release version (`docs/PORTAL_TOOLS_RELEASE.md`,
step 0).
The host selftests compare
the 0.4 line's output with recorded sha256 manifests
(`scripts/fixtures/host-0.4.1/`). A deliberate change to it rewrites them, and
their README says why (so far: comments, and NF5 H0's line file and last good
record, below).

**What a line's libraries add, in the line's own files.** The host Kotlin is the
same on every line except two files, which the scaffolders copy from
`templates/production-host/src/line-<line>/kotlin/` into both hosts:
`KeliverLine.kt` holds what needs that line's libraries (the 0.5 line's copy
hands Treehouse the host features the host declares and passes
`TreehouseContent`'s back gate through; the 0.4 line's copy does neither, as
0.4.x hosts never did), and `HostFeatures.kt` is the line's host features
(below). Keliver's build compiles the newest line's copies against its own
libraries (`keliver-treehouse-host-composeui`'s JVM tests); the 0.4 copies are
built by the reference-app and ios-host workflows against the published 0.4.x
libraries.

**Host features.** A host declares the optional features it implements in one
place, its line's `HostFeatures.kt` (`HostFeatures.implemented`; the same file in
the Android and iOS hosts), with the names Keliver defines in
`dev.keliver.compose.KeliverHostFeatures`. A guest uses a feature only where its
host declares it (D2), and everything in the host that asks what it implements
reads that set. The 0.4 line's copy declares none, because its Treehouse hands a
guest none, so declaring a feature for the 0.5 line never changes a 0.4.x app's
host. Adding a feature takes its constant and its `requirements` row in
`KeliverHostFeatures`, then one line in `line-0.5/kotlin/HostFeatures.kt` once
the templates implement it. Keliver's `HostFeaturesTemplateTest` (portal-relay)
holds every line's declaration to Keliver's list and to what each feature
requires; names outside `keliver.` are an app's own, which Keliver neither
defines nor checks.

The lines are named (0.4, 0.5): a version takes the newest line whose
`<major>.<minor>` is not newer than its own (0.3.x takes 0.4). A version past
the newest line the bundle knows is **refused** ("this tools bundle knows
Keliver lines up to 0.5; Keliver 0.6.0 needs a newer tools bundle"), because
the bundle cannot know that line's toolchain. The one exception is a
`-SNAPSHOT` of the next minor (0.6.0-SNAPSHOT), which a checkout builds before
its line exists: it gets the newest line, with a warning. A released line's
column never changes; a new toolchain is a new column. The scaffolders refuse
a `keliver.portal.json` that does not parse or names no
`appRuntime.keliverVersion` (or set `KELIVER_HOST_KELIVER_VERSION`), and print
the version and its line in their summary.

| | 0.4 line (before 0.5.0) | 0.5 line (0.5.x, pre-releases too) | why the 0.5 value |
|---|---|---|---|
| Zipline | `app.cash.zipline` 1.22.0 | `dev.keliver.zipline` 1.28.0-keliver.3 | the fork (NF2) |
| Kotlin | 2.2.0 | 2.4.21 | Keliver's catalog (not 2.4.20, whose Kotlin/JS production builds do not minify member names; the fork's README, "Kotlin compatibility") (the column of the version this checkout builds next, CHANGELOG.md's "Unreleased (X.Y.Z)", must match it: `keliver-runtime-line-selftest.sh`) |
| Compose Multiplatform | 1.8.2 | 1.12.2 | the same |
| coroutines, serialization | 1.10.2, 1.9.0 | 1.11.0, 1.13.0 | the same |
| OkHttp (and `mockwebserver3`) | 5.1.0 | 5.5.1 | the same; the Android hosts call OkHttp themselves |
| Coil, its fetcher, Ktor's Darwin engine | Coil 3.3.0, Ktor 3.1.0, pinned | `dev.keliver:keliver-image` at the app's Keliver version | keliver-image brings Coil, its fetcher (OkHttp on Android, Ktor with the Darwin engine on iOS) and okio at the versions Keliver's libraries resolve. A pin would split them: Keliver 0.5.0 lifts `coil-core` to 3.6.3 while a pinned `coil-network-*` stays behind, and a Ktor client older than its engine fails only when the missing symbol is reached. |
| AGP | 8.12.0 | 9.3.3 | androidx Compose UI, foundation and material 1.12.1 (what CMP 1.12.2 resolves to on Android) declare `minAndroidGradlePluginVersion=9.1.0` in their AAR metadata, and [Google's table](https://developer.android.com/build/releases/about-agp) asks for 9.1.1 or newer with compileSdk 37, so an app that embeds the host needs **9.1.1**. 9.3.3 is what Keliver itself builds with (9.3.1 can dex an unverifiable class that crashes at launch). |
| compileSdk | 35 | 37 | those AARs, and the fork's `zipline-android` and `zipline-loader-android`, declare `minCompileSdk=37` |
| targetSdk | 35 | 36 | no library requires one; 36 is what Keliver's sample targets |
| JDK | 17 | 17 | AGP 8 and 9 both run on 17 |
| Gradle (app wrapper) | 9.0.0 | 9.7.1 | AGP 9.3 refuses Gradle older than 9.5.0 (8.12.0 needs 8.13). 9.7.1 is Keliver's own wrapper, and its sha256 comes from there. |

What the 0.5 line changes in what is written:

- **`keliver-init`** gives the app Gradle 9.7.1 (its `distributionUrl` and
  `distributionSha256Sum`). `host-android` builds with the app's wrapper
  (`./gradlew -p host-android`).
- **The production host** gets AGP 9.3.3, compileSdk 37 and targetSdk 36.
  AGP 9 compiles Kotlin itself (built-in Kotlin) and refuses a module that
  applies `org.jetbrains.kotlin.android`. So the host only puts that plugin on
  the classpath (`apply false`), which pins the Kotlin AGP compiles with to
  2.4.21. `KELIVER_HOST_AGP_VERSION` set to an 8.x applies it again.
  When the app's wrapper is older than the AGP's floor (an app made by an
  earlier `keliver-init`), the scaffolder warns and prints the two lines to set.
- **`--embed`** follows the APP's AGP, which compiles the module: it reads that
  AGP from the app's settings, root build file or version catalog, and
  `android.builtInKotlin` from its `gradle.properties`. On AGP 9 with built-in
  Kotlin (the default) the module applies no Kotlin plugin; on AGP 8, or with
  `android.builtInKotlin=false`, it applies `org.jetbrains.kotlin.android`.
  When the app's AGP cannot be read, the line's is assumed and the scaffolder
  says to check the module's plugins. This holds on the 0.4 line too: a 0.4.1
  host embedded into an AGP 9 app no longer applies the plugin AGP 9 refuses.
  The module gets compileSdk 37, and the scaffolder says the app needs AGP
  9.1.1 or newer, and warns when it reads an older one.
- **A dependency scanner** will report libraries the Android Gradle plugin itself
  brings (Bouncy Castle, jose4j, jdom2, commons-lang3, Guava) for every app built
  with it. They run at build time and are not in the APK. The scaffolded builds
  do not override them; an app that wants newer ones raises them in its root
  build file with `buildscript { dependencies { constraints { classpath
  'group:artifact:version' } } }`, and should then run its release build.
- **The iOS host** and **the device target** take their Zipline, Kotlin and
  Compose from the same table. Neither has an AGP.
- **Images:** the Android hosts (standalone and `--embed`) and the iOS host
  depend on `keliver-image` instead of pinning Coil, its fetcher and Ktor.

At runtime:

| embedded key | what happens |
|---|---|
| present and valid | the latest compatible bundle's manifest is verified against it; a bundle signed by any other key is refused |
| missing or unusable | **refused** with a message; nothing is fetched (and the build would already have failed) |

A production session is never downgraded to "load it anyway". When it starts
(once per process; see "Lifecycle" below) the host asks the bundle server for the newest compatible bundle first (10 s in all; on a first start with nothing cached,
a request gets 5 s to connect on Android and 5 s with no byte on iOS, see below) and follows a manifest URL only on that server's own
origin:

| lookup | what loads |
|---|---|
| answers | the newest compatible bundle, from the network; once it loads, Zipline pins it in its cache |
| fails, and a bundle loaded before | the last good bundle, from Zipline's cache (or by its own manifest, when the cache hands over another: "Start policy", "The release that starts from the phone"), with its manifest verified again against the key; it stays in use until the process restarts |
| fails, nothing loaded before | a "No bundle" screen; the next screen to open looks again, and so does a Keliver screen that comes back to the front, and the default screen's Try again |

With nothing loaded before and no kept crash-rollback bundle to start from, a lookup request whose
connection STALLED or BROKE (a connect or read timeout, a connection refused or closed before a
response) is asked again on Android, a second after it fails, at most twice, while one more fits in
the 10 s (`askAgain` and `lookupAgainAfter`, StartPolicy.kt, tested with an injected clock and sleep):
failing would show "No bundle", so a connection that stalls for a few seconds (a network coming up;
an emulator's first seconds after boot, where one 5 s connect stalled while the system's own probes
to Google took 7.8 s) still starts. Never asked again: with no active network at all (the screen
says so at once, "Check your connection and try again.", and nothing is asked until the user comes
back to the screen or taps Try again), after a TLS, cleartext-not-permitted or key refusal, after a
name that does not resolve, or after any answer, an HTTP error included. With a bundle cached or a
rollback bundle kept, nothing is asked again: that release is what a failed lookup shows, so it does
not wait. A screen the app draws itself for "no bundle" gets no Try again button: it calls
`host.start()` to look again, and an `onUnavailable` fallback is called again on each return to a
screen still showing "no bundle".

**iOS does the same** (the same `askAgain`, StartPolicy.kt, whose `call` and `sleep` may suspend):
the index request of a start with nothing cached and no kept rollback bundle gets **5 s with no byte**
(10 s otherwise): NSURLRequest's `timeoutInterval` is an idle timeout, so a connect, or a slow server's wait for its
first byte, uses it up, a server that needs 5 to 10 s to answer included. **This differs from Android**, whose 5 s is
the connect only and whose answer may take the whole 10 s; on iOS such a server is asked again (-1001) with about 4 s
left. It is accepted: the budget is the same 10 s, and a connection that stalls is what the ask-again is for. The request is
asked again after a second, at most twice, while one more fits in the 10 s,
when it failed with NSURLErrorDomain **timed out** (-1001), **cannot connect to host** (-1004) or
**network connection lost** (-1005) (`urlErrorStalled`, LookupStall.kt; the request's error keeps its
code in `UrlSessionError`). **Not connected to the internet** (-1009; also roaming off, a call in
progress, data not allowed) is shown at once, nothing asked again. A name that does not resolve, TLS
(-1200 to -1206), App Transport Security (-1022), a key refusal and every HTTP answer are shown at
once too. The default screen says "Check your connection and try again." with a **Try again** button
(a developer-text build shows the host's own text and the same button); the host looks up again when
a Keliver screen starts showing again and when the app returns to the front (UIKit's
`UIApplicationWillEnterForegroundNotification`, the first return after "No bundle"). With a cached or
a kept rollback bundle nothing waits. A screen the app draws itself gets no button: it calls
`Keliver.start()`.

**The background on iOS.** The 0.5 line's reveal summary line (`KeliverReveal: reveal: …`) and the
host signals' "app in front" (what makes a guest drop prepared screens in the background) also
listen to UIKit's `UIApplicationDidEnterBackgroundNotification` and
`UIApplicationWillEnterForegroundNotification` (`AppBackgroundWatch`, once per transition), not only
to the lifecycle of the hosted view controller (`ON_STOP`); the summary line is written once per
change, whichever signal comes first. On every line, so does what a screen on show means to the host
(`ScreenOnShow`): crash rollback's "started, not yet healthy" marker and the live listener.

The cache is used only on that second row because of how Zipline 1.22 loads:
it reads its cache *before* the network and only if the `FreshnessChecker`
accepts the cached manifest, and it never falls back to the cache after a
network failure. Treehouse's default checker accepts nothing, so the host passes
one that accepts the cached bundle for that start alone (and for the fall-back
below). A cached manifest that
no longer verifies is never run: Zipline re-verifies it while reading it, with
either checker, and throws. What the app then shows is not measured. Because
that check runs before the network, the host keeps one cache per key (named by
the key's first 16 hex digits): after an update that changes the embedded key,
the new key starts with an empty cache instead of one it cannot verify. That
key-change path is reasoned from Zipline's source, not run on a device.

When the lookup answers but the bundle itself then fails to download or verify,
the host **falls back to the last good bundle**: the last one it recorded, which
it restarts from exactly as in the second row above (the floor holds, and the
manifest is verified against the key again). Zipline's cache hands over the
manifest it stored last, so when that is another release, which never ran here,
it is refused, and the recorded one starts from its own manifest ("Start
policy", "The release that starts from the phone"). Only when no
bundle has loaded before for this key and server, or the cached one fails too,
does it show "Bundle did not load". During crash rollback a 0.5 host first goes
back to the kept bundle ("Crash rollback"). The host then looks up and loads
again in the same process (both hosts; the first three from the release after
tools 0.3.18, the others from 0.3.16):
- the default screen's **Try again** button, or the app's own call to `start()`;
- a Keliver screen that opens later, or comes back to the front;
- on iOS, also the app's return to the front;
- a live-update event (a debug build);
- a return to the foreground with `on-resume` or `live` updates, at least
  30 s after the last lookup, the failed start's included (on Android, an
  app that embeds the host calls `resumed()` for this; see "Updates while
  the app runs");
- the app's own `checkForUpdate()`, whatever its `apply` says.

That load is not an update: no `Applied` or `Failed` event comes for it.
The state (`Running` while it loads) and the reports (`loaded`, or
`not-loaded` again) say how it went. When the index still names the very
bundle that failed (the same manifest and sha256), and that bundle cannot
load whatever the link does (it is below the floor, or its signature did not
verify), it is not fetched again. A sha256 mismatch is fetched again: it can
be a stale CDN copy that refreshes.
With a static server, the failures include:
- an index entry whose `manifestSha256` isn't the manifest served (a `v<N>/`
  overwritten, or a stale CDN copy);
- a `v<N>/` that isn't there yet because the index was uploaded first;
- a newest entry whose manifest is signed for a sequence below the host's
  rollback floor (below).

Upload `v<N>/` before `index.json`, and never overwrite a `v<N>/` (the adopter
guide's "Publish from CI to a static server"): the fall-back keeps hosts that
ran a bundle before on it, but a new install has nothing to fall back to.

**Start policy** (both hosts, from tools 0.3.19). The table above is
`network-first`: nothing shows until the lookup, and then the manifest, have come back. That costs
a cold start the network's round trips (docs/GATE_B_RESULTS.md, "Where the A12's cold start
goes"). The default is `parallel`, since the measured run on a low-end Android phone
([START_POLICY_PHONE_RUN.md](START_POLICY_PHONE_RUN.md): 714 against 1,304 ms to the first frame
from a warm cache, every check clean); hosts scaffolded by tools 0.3.18 and before start
`network-first`. An app can choose how its host starts:

| policy | what a start does | a newer release, published since the last start |
|---|---|---|
| `network-first` | the table above | shows at this start |
| `parallel` (default) | starts loading the cached release at once, in a Treehouse app of its own, while the lookup runs; shows it once the lookup names that same manifest, or fails, and on the 0.5 line after 3 s at the latest (below; the 0.4 line: once the lookup has run out its 10 s). When the lookup names another one, that app is closed (nothing of it shows) and the named one loads from the network in a new app, as `network-first` loads it | shows at this start, if it has loaded within 3 s; else as an update, or at the next start |
| `cache-first` | shows the cached release at once and looks up in the background | shows at the **next** start: a background lookup that found it makes that next start `network-first` (or earlier, as an update: below) |

**A start does not wait for a slow server** (the 0.5 line, both hosts, both kinds). With a good release
stored on the phone, the screen shows it at the latest about 3 s after the start
(`SHOW_STORED_AFTER_MILLIS`, `BundleIndex.kt`), whether the lookup has not answered or the release it named is
still loading. The lookup and the download go on, with their own limits (10 s and 60 s):

| the server | what the person sees |
|---|---|
| answers in time, nothing newer | the stored release, once the answer is there |
| answers, and the newer release has loaded within 3 s | the newer release |
| is silent, or its answer trickles in | the stored release after 3 s |
| answers, but the newer release takes longer than 3 s | the stored release after 3 s |

- **What comes later is an update**, and never replaces the screen by itself. The newer release loads beside
  the running one. When it is complete, it is kept for the next start, and the host's `UPDATES` setting
  applies as to any update: with `on-resume`, a return to the app swaps it in, and so does your own
  `checkForUpdate()`. A check that finds it still loading applies it as soon as it has loaded.
- **The 3 s count from the start**, but nothing shows early while no screen is on show: an app that was left
  before then decides when a screen comes back, and shows the newer release if it has loaded by then.
- **Not shown early:** a release that crash rollback set aside, or any stored release while a rollback is in
  force; one that is below the floor; one that is not older than the release the lookup named (it may have
  loaded late and never run here, and the server may have halted it since: the start then waits for the
  named release, and shows the stored one only when that fails to load); and any stored release under
  `network-first`, whether the app or the index chose it. That is how a release owner makes hosts wait for the server: `--set-start-policy
  network-first`. A start that is `network-first` only because a newer release was seen before does show the
  stored one after 3 s: it still asks for the newer one first.
- **The report says which it was:** `loaded` from `cache` with the reason `slow-lookup` (no answer yet) or
  `slow-download` (the newer release had not loaded). An ordinary start's `loaded` has no reason.
- **With nothing stored**, nothing changes.

The rules are in `EarlyStart.kt` (the same file in both hosts), with tests on a fake clock in
`EarlyStartTest.kt`. Not yet timed on a phone.

**Under `parallel`, the cached release's code starts during the lookup**, held: its guest code is
evaluated and its presenter is created while the lookup runs, but what it sends out waits. A
`HostHttp` request, and the app's own code behind a bridge call (the context the host hands a
binding as `scope.main`), wait until the release shows; when the lookup names another release and
it is dropped, they fail without being sent (a bridge call's guest gets a failure, a fire-and-forget
call is not run). A release that is known to be the older or the newer of two (a `network-first` start's
stored release, and any newer release loading beside a stored one, from the 0.5 line) reaches the app's
local database, `HostSqlDriver` and key-value storage, only once it shows, too. For a release that shows,
the gate is one read per call. Of crash rollback's
records, only its "not yet healthy" marker is written while it is held (it is the release the host
would show, so a process that dies while it evaluates counts against it), cleared when it is
dropped; its exceptions, its load's outcome, the floor and the last good bundle wait until it shows
and are discarded when it is dropped. Not held: `HostSqlDriver` of `parallel`'s cached release (it
is most often the one that shows; dropped, it can have read or
written the app's local database at start-up), and a bridge binding that runs the app's code on a
context of its own rather than `scope.main`. The same holds for an update loading in a new app
(below) until it is swapped in, except the marker: an update loads while another app runs, and the
ledger's trial is that app's, so the update writes no crash record until it is swapped in (the
running app keeps its trial and its failure count when the update is dropped or fails). A held
call's own timeout keeps counting while it waits: the bridge default (30 s) outlasts the lookup
(10 s), but a shorter custom timeout can expire before the release shows.

**Updates after a start from the cache.** Zipline takes no further manifest into an app whose first
load came from its cache, so a `network-first` start from the cache (the lookup failed) applies a
newer release at the next start. Under `parallel` and `cache-first`, a start from the cache (a
confirmed `parallel` start, too) still takes updates (`keliver.updates=on-resume` or `live`,
`checkForUpdate()`): the newer release loads in a new Treehouse app, from the network and through
the same checks, held as above, and is swapped in once it has loaded (`Applied`); when it fails, the
running app stays (`Failed`), as an update into the running app does. One such update loads at a
time; one that has not reported back after two minutes is closed at the next update check (which
loads it again from the start: on a slow link it may never finish). On each
screen the new app's content is composed beneath the old one, unseen, and the old one stays drawn
until the new content has its first changes, so the swap shows no empty frame (at most 10 s, then
the new content shows as it is). The old app is closed once no screen draws it (after 10 s at most:
a screen that does not recompose meanwhile, in a stopped activity say, goes idle and rebinds when
it shows again). Its AppLifecycle close can arrive after its Zipline has closed; for an app the
host has let go of (replaced, or a dropped held load) that one `IllegalStateException: Zipline
closed` is logged as a debug line (`a replaced app's late close is ignored`), not as uncaught, and
never touches the crash ledger; anything else such an app throws is still logged as uncaught
(`LoadFence.isLateClose`). For those moments two apps run: two QuickJS heaps and two UI trees, the swap's
peak memory. The guest's screen state starts again on the new app, as it does for an update that
loads in place.

What the swap does and does not promise:
- "First changes" means Treehouse has bound the content (its Loading widget went away), not that
  the screen is complete: lazy-list items that arrive in a later round trip, images, and the guest's
  own loading state while its fetch runs can still fill in after the swap (as for an update that
  loads in place). Content that never gets its first changes shows as it is after the 10 s cap,
  blank or partly drawn. A route change during the hidden window rebinds the new content, which
  then comes to the front before its first changes (rare).
- The hidden content is out of reach: unseen, not hit by touches, hidden from screen readers, and
  unfocusable (a hardware keyboard or D-pad does not move into it). From the 0.5 line it is out of
  reach of back too (NF5 H0): the host passes `TreehouseContent(backEnabled = false)` for it, so its
  guest's back handlers are registered with the activity disabled until it is shown, and a back
  press during the swap window goes to the app on show. On the 0.4 line (whose `TreehouseContent`
  has no such gate) the hidden guest's back handlers register with the activity at once, and a
  later handler wins: a back press during the swap window goes to the new app's enabled root
  `BackHandler`, if it has one. iOS on the 0.4 line hands guest back handlers to nothing, so it has
  no such case.
- **Back on iOS, from the 0.5 line:** while the guest has a `BackHandler` enabled (keliver-nav's
  stack has one whenever there is a screen to go back to), a swipe from the leading edge (the right
  one where Compose lays the Keliver content out right to left) runs the newest one when the finger
  lifts, as a back press does on Android. Once the swipe has begun, what is under the finger gets a
  cancelled gesture: a row is not clicked, a slider or a pager lets go. Neither the app's code nor
  the host's adds anything for it. If the Keliver screen sits in a `UINavigationController` (SwiftUI's `NavigationStack` is one), the guest's back comes first and the
  navigation controller's own pop, iOS 26's swipe from anywhere in the content included, waits; with
  no guest handler enabled, the swipe is the navigation controller's again. The screen does not
  follow the finger.
- **Predictive back** (Android, the 0.5 line). A Compose app's `NavHost` draws the previous screen under
  the finger while a back gesture runs. `KeliverNavHost` does not in 0.5.0: it pops when the finger lifts,
  and nothing of it moves before that. The system needs Android 15, or Android 14 with the developer
  option "Predictive back animations". Read from the sources of androidx.activity 1.10.1 and Android's own
  documentation; **not yet seen on a device**:

  | | what a person sees |
  |---|---|
  | The guest has a screen to go back to | The system's back arrow at the edge; the stack pops when the finger lifts, and stays when the gesture is given up. |
  | The guest is at its first screen, in a host of its own | Keliver's handler is off, so the system does what it does for any app: the app shrinks towards the home screen under the finger, then goes to the background (from Android 12 the first activity of a launcher app is not closed by back). |
  | The guest is at its first screen, inside your app (`--embed`) | Back is your app's: if your app has predictive back on, your own `NavHost` draws its previous screen under the finger, the whole Keliver screen moving as one. |
  | A dialog is open | The dialog has a back handler of its own and closes when the finger lifts (unless its `dismissOnBackPress` is false); the guest's stack does not hear of it. |
  | A `ModalBottomSheet`, a `SearchBar`, or a `ModalDrawerSheet` that was given its `drawerState` is open | Material 3's own handler, on the host: by Android's documentation it follows the finger by itself, then closes. |

  **`android:enableOnBackInvokedCallback`** in the manifest switches this on. Android 14 and later read it on
  the activity, else on the application; Android 13 on the application only. Missing, it is true on
  Android 16 for an app with `targetSdk` 36, and false otherwise. False, every back is a plain press, and works.

  **What `true` costs:** from Android 14 the system calls neither `Activity.onBackPressed()` nor any handling
  of `KEYCODE_BACK`. `OnBackPressedDispatcher`, Compose's `BackHandler` and `NavHost`, and Keliver go on
  working. So:
  - **A host of the 0.5 line sets it to `true` on its activity.** Its generated `MainActivity` overrides neither,
    no bundle can change a manifest later, and Android 16 does the same to an app with `targetSdk` 36. For a
    back of your own there, use `onBackPressedDispatcher` or `BackHandler`.
  - **An app that embeds the Keliver screen decides for itself**, and Keliver's screen works either way: the
    scaffolder leaves your manifest alone. Before you switch it on, look for `onBackPressed` and
    `KEYCODE_BACK` in every activity it covers, libraries' included, and move them to
    `OnBackPressedDispatcher`: they stop being called, with no error. You can switch on one activity at a time.

  The 0.5 hosts also forward the gesture itself: `ZiplineTreehouseUi.Host.addOnBackGestureCallback` tells a
  guest when a back gesture starts, where the finger is (at most one waiting progress call, always the
  newest) and whether it was given up; the press stays what it was. It is declared as `keliver.backGesture@1`,
  written for Android 14 and later (older versions send the press alone) and for iOS, tested but **not yet seen
  on a device**, and no 0.5.0 guest uses it. It is there because a bundle cannot
  add it to a host that is already installed: with it, a later bundle can draw the screen beneath as the
  finger moves. Neither the app's code nor the host's adds anything for it.

Set it with `keliver.startPolicy` in `gradle.properties` (Android; `KeliverConfig(startPolicy = …)`
in code) or `START_POLICY` in `HostConfig.kt` (iOS), to `network-first`, `parallel` or
`cache-first`; empty is `parallel`, the default (`DEFAULT_START_POLICY` in `StartPolicy.kt`, one
line). **To keep `network-first`**, whatever the index says, set both `keliver.startPolicy=network-first`
and `keliver.startPolicyOverride=none` (iOS: `START_POLICY = "network-first"` and
`START_POLICY_OVERRIDE = "none"`): an empty `startPolicy` follows the default, and without `none`
a release owner's override in the index can still choose another policy.

A release owner can override it per channel: `keliver-publish --out <dir> --set-start-policy
<policy> [--channel <name>]` writes `"startPolicy": {"<channel>": "<policy>"}` at the top of
`bundles/index.json` (`default` removes it). Tools 0.3.18 and earlier do not have this
option; it comes with tools 0.3.19. A host reads its own channel's value, else stable's,
from every index it reads, keeps it, and applies it from the **next** start (it cannot know it
before its lookup). A missing or unknown value means the app's own setting. Hosts from before this
read only `format` and `entries`, so they ignore it; an index without it works as before. The index
is not signed (see "Rollback protection"), so neither is the override: it can only pick one of
these three orders, and an attacker who can rewrite the index can already make a lookup fail, which
already shows the cache. One tampered index read does persist, though: the kept override applies
from the next start until an index read without it. An app that wants its own policy whatever the
index says sets `keliver.startPolicyOverride=none` (Android; `KeliverConfig(startPolicyOverrideAllowed
= false)` in code) or `START_POLICY_OVERRIDE = "none"` in `HostConfig.kt` (iOS); `any`, or empty,
lets the override apply. The start's log line says when an override was refused.

What each start does, whatever the policy, and why none weakens a check:
- **First install, a new key, a moved bundle server** (nothing cached for this key and origin):
  `network-first`.
- **Offline:** all three show the cached release; `network-first` after the lookup
  gives up (10 s), `parallel` then or after 3 s (the 0.4 line: 10 s), `cache-first` at once.
- **Crash rollback** (a bundle set aside, at this start or before, and not yet passed by a newer
  sequence): `network-first`, which decides between a newer release, the kept healthy bundle and
  the app's own view exactly as before.
- **A newer release seen but not yet loaded** (a background or update lookup found a sequence above
  the floor): `network-first`, so `parallel` does not show code it knows is old, and `cache-first`
  applies what it found. On the 0.5 line the stored release loads beside the lookup all the same, held, and
  shows only if the lookup fails or the newer one has not loaded after 3 s. In such a start it is held to the
  sha256 recorded when it last loaded.
- **A stored release that has not run here** (it loaded late, for this start, so its sequence is above the floor): `network-first`,
  also when a later check named an older release again. The server may have withdrawn it, so it is asked first.
- **Two starts in a row ended before their lookup did**, while they ran a stored release: `network-first`, and nothing is shown before the
  lookup has answered or failed. That release may have ended the app itself, and starts that ran it first every time would never hear of the
  one that mends it. One such start changes nothing, and a lookup that ended, with an answer or without, starts the count again. On Android 11
  and later a start that the user or the system ended (a force-stop, a swipe, a low-memory kill in the background) is not counted: only what
  crash rollback counts as a crash is, a low-memory kill in the foreground included. iOS and older Android do not say how a process ended, so
  there two early closes in a row cost one start's wait. The count is two whatever `crashThreshold` / `CRASH_THRESHOLD` says, 0 included.
  It is written beside the load, not before it: only the release's first code waits for the write, when that is not done by then.
- **No lookup recorded for this channel** (the first start after this host version, or after the
  channel changed): `cache-first` starts `network-first`, so it never shows another channel's
  cached code without a lookup. `parallel` needs no record: its lookup decides.
- **Signatures, the floor and set-aside sequences:** every cached start goes through the same
  checker as the second row above (`AcceptCachedBundle`: Zipline verifies the cached manifest
  against the key again; the floor and the set-aside list refuse it, and Zipline then fetches the
  manifest through the same guards). Every network load goes through the same pinning client
  (index sha256, floor, set-aside, bridges). A key the app no longer trusts has no cache (one cache
  per key), so it starts `network-first`; keys do not expire.
- **The release that starts from the phone** is one that has run here, or the last good one the host recorded (what loaded
  last, or, on the 0.5 line, what loaded late for the next start). Zipline's cache hands over the manifest it stored last,
  whatever is asked for. When that is another release, which was only downloaded, the host refuses it (`cached bundle refused:`
  in the log) and the recorded one starts from the manifest crash rollback keeps of it: no server is asked for that, so it
  starts without waiting, offline too, with its files from the phone as long as they are still there. The report says
  `loaded` from `network` for such a start, as after crash rollback. Without a kept manifest (it has not proved healthy yet, it loaded only
  from the cache, its manifest was too large to keep, or crash rollback is off) it comes from the server by its URL, and
  offline the bundle did not load, and is tried again as after any failed load. An install whose record has no sequence (from an older host) starts what the
  cache holds, as before, until its next load from the network.
- **An older release from the cache is not the one the lookup named** (0.5 line). The recorded release may never have run here (it
  loaded late), and Zipline's cache may hand over the older one that did. A lookup that names the recorded release then confirms nothing:
  the host compares the sequence that loaded with the named one, and loads the named one from the network (`Zipline's cache handed over
  sequence 5, not sequence 6` in the log). For that comparison, and only when the named release has never run here, the start waits
  until the stored one has loaded, at most the time below. An update check compares in the same way: it does not say `up to date` while
  an older release than the named one runs.
- **A stored copy that cannot be used** (damaged, or not signed by a key the app trusts) does not end the start on a 0.5 host: the log
  says `a stored copy cannot be used, and the load goes on`, and the next stored one or the server's loads. Nothing is reported and
  crash rollback counts nothing. Stored code that fails as it runs does end the load, and counts.
- **The record of the last good release** (its URL, sha256, engine, sequence and module digest) is written in one step on both
  platforms, so a process that is killed meanwhile leaves the old record or the new one, whole.
- **An app that goes back to a version with an older host** starts from the last good release there too, on both platforms, when both hosts
  run the same engine (the 0.4 line among itself): this host leaves the release's URL under the name that older hosts read. What the older
  host then loads it writes under that name. After the next update this host sees that the URL is not the one it recorded, takes that
  release for the last good one, and uses nothing it recorded of the other (sha256, engine, sequence, digest). Until it loads one from the
  network it has no sequence for it, as after a first update, and the rollback floor alone decides.
  Between a 0.5 host (engine `quickjs-2026`) and a 0.4 host (`quickjs-2021`) this does not help, since neither runs the other's releases:
  the first start after going back needs the server, and so does the first one after the next update. By then the older host's URL
  hides the record of the 0.5 release, which is not used even though it might have started without a network.
- **The index's sha256:** `parallel` confirms the cached release only when the lookup names its
  manifest URL **and** holds it to the sha256 of the manifest bytes that release last loaded from
  (recorded with the last good bundle). When the index holds that URL to another sha256 (the
  server's manifest is not the cached one, or the index is wrong), the start loads it from the
  network as `network-first` does: a mismatch is refused (`manifest sha256 mismatch`) and the host
  falls back to the cached bundle, verified again. An install whose last load predates this record
  has nothing to confirm with, so its first `parallel` start with a cache loads from the network once.
  What a confirmed start shows is held to that same recorded sha256: under `parallel` and
  `cache-first`, the cached release's manifest URL is pinned to it, so when Zipline's cache is empty
  or refuses the bundle (cleared app data or caches) and Zipline fetches that manifest from the
  network, other bytes at that URL, however validly signed, are refused (`manifest sha256 mismatch`)
  rather than shown. A confirmed `parallel` start whose shown load then fails before any code ran
  loads the release the index named from the network once more, held to the index's sha256, as
  `network-first` would (logged `start policy: parallel: the cached release did not load (…)`);
  when that fails too, the host says the bundle did not load, and the next update check loads
  again. A `cache-first` start has no lookup to fall back on: its refused refetch says the bundle
  did not load, where before it showed bytes this install never checked. With no sha256 recorded
  (an upgraded install), the cached release's URL is held to the floor, the set-aside list and the
  bridges only, as before. `network-first`'s start after a failed lookup is unchanged (the floor
  only).
- **A kill switch:** the index has none that stops cached code, under any policy. `rollout: 0`
  halts a release for hosts that have not run it; a host that already ran it has it as its floor,
  so its lookup finds nothing newer (or names that same release), and it shows the cached release
  under `network-first` too. Only a newer sequence replaces it. On the 0.5 line a host can also have
  downloaded a release without running it (it loaded late, for the next start). That start asks the server
  first, under `cache-first` too, and `wipeGuestData()` does not start such a release unless the last check named it or a newer one.
  An answer that names another release keeps the halted one off the screen, however slow the download; but the host still
  shows it when it cannot know: the lookup fails or gives no answer within 3 s, or the release the
  lookup named does not load. Under an index or app that chose `network-first` it shows only after a
  failure, never because of the 3 s. A start in which crash rollback goes back never shows it, and `wipeGuestData()` does not
  while the release that ran is kept and can load, unless the last check named it. Once a start has loaded the release that the answer
  named, that one is the recorded one, and no later start shows the halted one, offline either, although its files are still on the
  phone ("The release that starts from the phone", above); it runs only when a lookup names it again.

Each start logs one `start policy:` line (logcat tag `KeliverHost`; the iOS console) with the
policy, where it came from (the app's setting or the index's override, and an override the app
refused) and what this start does and why (for crash rollback, which of its conditions holds). A
`parallel` start logs a second `start policy: parallel:` line once its lookup is done: what it
decided, and, when it confirms the cache, what the lookup named, as `network-first`'s `loading`
line says it (`the lookup confirms the cached release: <manifest URL> (index sequence N, channel …,
host version …, manifest sha256 …)`). When the stored release shows after 3 s, a line says so and why (`the stored
release shows now, and what is newer is an update`), and a later one what the lookup then found (`the lookup, late, …`)
or that the newer release has loaded. The decision is one pure function, `chooseStart` (`StartPolicy.kt`, the same file in both
hosts), with its tests in `StartPolicyTest.kt`.

Measured on a low-end Android phone (`network-first` against `parallel`: cold start from a warm
cache, the first start after a publish with the dropped release's calls, the on-resume swap, a back
press, a covered screen and the crash ledger): [START_POLICY_PHONE_RUN.md](START_POLICY_PHONE_RUN.md).

**Lifecycle.** The host looks up and loads once per process, and every screen
shares that load: a rotation, a second screen or a screen opened again doesn't
load anything. So, by default, a bundle published while the app runs is picked
up on the next process start, not when a screen reopens. Only a start that
created nothing (the "No bundle" row above) is retried, by the next screen
that opens (on Android also by a screen that comes back to the front).

**Updates while the app runs** (both hosts):
- `keliver.updates=live` (Android) or `UPDATES = "live"` (iOS, `HostConfig.kt`)
  (**a DEBUG build's default: Android from tools 0.3.13, iOS from tools 0.3.14**): `on-resume`, and also, while
  a Keliver screen is on show (Android: a `KeliverScreen` whose lifecycle is
  STARTED; iOS: a `Keliver.viewController()` screen whose lifecycle is STARTED,
  from `viewWillAppear` until it disappears or the app goes to the background),
  the host holds the bundle server's `GET /bundles/events` open and
  runs its ordinary update check on each event, so a bundle you publish
  reaches the open app in a second or two, with no trip to the background.
  The event is only a nudge: what is applied is what `bundles/index.json`
  names and the manifest's signature allows, as on any update, and the screen's
  state may restart with the new code. The portal relay serves the stream (and
  `/devstate` counts the devices listening, which the editor's devices chip
  shows); a static server has none, so the host logs that once and stays
  `on-resume` (so does a 4xx, or a 200 that is not `text/event-stream`). A
  dropped stream is retried after 2 s, doubling to 30 s; with no screen on
  show the host closes the connection. Before the first bundle has loaded
  ("No bundle"), an event starts the host again, so the first publish reaches
  the open app too. The relay accepts at most 32 listeners. Outside a debuggable DEBUG build
  `live` is `on-resume` (the Android template's other build types get
  `on-resume` when you set `live`; on iOS a release binary reads `live` as
  `on-resume`), so it never reaches a store build. The iOS host follows no
  redirect on the stream (a 3xx counts as not served).
- `keliver.updates=on-resume` (Android, in `gradle.properties` or
  `keliver.properties`) or `UPDATES = "on-resume"` (iOS, `HostConfig.kt`),
  which is also what a DEBUG build did when the setting is empty (the
  templates' default from tools 0.3.10 to 0.3.12, and iOS's in 0.3.13; then a
  debug build takes `live` on both platforms; a release build stays `next-launch`; this is a build setting, so a `KeliverConfig` built by hand
  takes its own `updates`, `NEXT_LAUNCH` unless set):
  each time the app comes back to the foreground, at most every 30 s, the host
  looks up again and applies a newer bundle in place. Zipline loads it while
  the running code goes on, swaps it in on success (the floor rises as for any
  load), and keeps the running one on failure. On iOS only a return after the
  app was in the background counts: the launch's own foreground, which
  follows the host's start (NF4: at the first scene's foreground), is no
  resume and makes no check. `next-launch` (a release
  build's default) never looks up while the app runs.
- A DEBUG build also checks at once, applying a newer bundle and not held to
  the 30 s, when told to from the computer: on Android
  `adb shell am broadcast -a dev.keliver.debug.CHECK_FOR_UPDATE -p <applicationId>`
  (a receiver registered at run time by a debug build of a debuggable app,
  reachable only by a sender holding `android.permission.DUMP`, which adb's
  shell has and an installed app does not, short of an `adb shell pm grant`);
  on iOS the Darwin notification
  `<bundle id>.keliver.check-for-update` (`xcrun simctl spawn <udid> notifyutil
  -p …`, `xcrun devicectl device notification post --device <id> --name …`).
  A release build has neither.
- In code: `checkForUpdate(apply)` does one lookup now (`UpToDate`,
  `Available`, `Failed`); `currentBundle` is the running sequence and whether
  it came from the cache; `events` (Android) or `onUpdateEvent` (iOS) report
  updates applied or failed and fall-backs. Android's standalone host calls
  `resumed()` in its activity's `onResume`; an embedding app calls it on the
  main thread, after `start()` (the iOS host watches the foreground itself).
- An update that fails to load is not tried again in that process: a check
  reports it as available for the next start. A newer one is applied as usual.
- A process that started from the cache (offline, or after a fall-back) takes
  no further manifest from Zipline: a newer bundle is reported as available
  and applies at the next start. Under start policy `parallel` or `cache-first`
  it loads in a new app instead, swapped in once it has loaded ("Start policy").
- The same rules as a start hold: the index, the channel, the constraints, the
  floor, the manifest's sha256 and signature. The fall-back to the last good
  bundle loads from the cache; only if the cache misses does it fetch that
  manifest again, held to the floor and to the index's sha256 when the lookup
  gave one for that URL.

**Reports** (both hosts, W6). Every outcome becomes a small record:
- **Fields:** `installId`, `channel`, `hostVersion`, `sequence`, `source`
  (`network` or `cache`), `outcome`, `reason` and `platform`.
- **Outcomes:** `loaded`, `fell-back`, `update-applied`, `update-failed`,
  `not-loaded`, `no-bundle`, `refused`, or `screen-failed`: the code threw
  while a screen showed it, one record per screen on show (Android from tools
  0.3.14, iOS from 0.3.15). From tools 0.3.16, a host
  whose first load failed loads again at the next update check (§2), so one
  process can send `not-loaded` more than once, then `loaded`. WS6 adds
  `crash-rollback`: a bundle was set aside for failing on this install
  ("Crash rollback", below). MS4-04 adds `schema-mismatch` (0.5 line): the
  bundle used a widget, modifier, property, children or event tag the host's
  schema lacks. The host ignores that tag and shows the rest, as it always did,
  and now reports it once per tag for each loaded bundle, however many screens
  meet it. The record's `detail` (the app's only) names the tag, for example
  `unknown modifier 7`. Hosts declare it as `keliver.schemaMismatchReports@1`
  (the line's `HostFeatures.kt`); the 0.4 line never sends it.
- **Reasons**, a fixed set: `sha256-mismatch`, `below-floor`, `set-aside`
  (WS6), `bridge-missing` and `bridge-shape` (B4, below), `bridge-bind` (B5,
  below), `compose-missing` and `compose-legacy` (the 0.5 line's generated API), `engine`,
  `too-large`, `malformed`, `channel`, `app` and `requires` (below), `signature`, `lookup-failed`, `network`, `config`, `exception` (for
  `screen-failed`), `no-answer` and `memory-limit` (the 0.5 line: the guest did
  not answer in time, or needed more than its memory limit, while it ran or
  while it loaded; "A guest that does not answer", below), `slow-lookup` and `slow-download` (for `loaded`, the
  0.5 line: the stored release showed because the server was slow; "Start policy", above), `pin-mismatch` (the 0.5 line: the
  bundle server has none of the keys your app pins; "Hardening the connection to the bundle server", below), `wiped` (for `loaded`, the 0.5 line: the guest started again after
  `wipeGuestData()`; "Sign-out: wiping the guest's data", below), `previous-good`, `newer-bundle` or `app-view` (for
  `crash-rollback`: what runs instead), `schema-mismatch` (for
  `schema-mismatch`), or `other`. The relay stores a reason it does not know,
  as a newer host's, as `other`, and refuses an outcome it does not know. A
  relay from before 0.5.0 refuses both, and that report is lost: upgrade the relay
  before the hosts. The relay
  counts both per bundle (`GET /reports`, `GET /reports/view`).

Where the records go:
- **In code**, always: Android `KeliverHost.reports`, a `SharedFlow` that
  replays the newest to a new collector, and iOS `Keliver.shared.onReport`.
  - Here the record also carries `detail`, the full error message. It can hold
    addresses, file paths or URLs, so it is never sent anywhere by the host.
  - It can also quote what the guest was handling (a JSON parser's error quotes the
    answer), so a release build's log names the exception's class only, for a
    bundle that was refused the reason's category (the report's `reason`), and for
    code that threw or was ended while it ran one word beside the class
    (`no-answer`, `memory-limit`, or `screen-failed` for anything else). It has
    no URL (each is `<url>`) and nothing the bundle server answered. A debug
    build's log has the message, the stack, the URLs and the answers.
  - Forward what you need to your own analytics.
- **To a URL**, only if you set one: `keliver.reportUrl` (Android) or
  `REPORT_URL` (iOS `HostConfig.kt`).
  - The host POSTs each record there as JSON with exactly the eight fields
    above.
  - It is best effort: one try, no redirect followed, never blocking or failing
    a load. Android allows 10 s in all; iOS gives up after 10 s without data.
    On Android each report goes on a connection of its own (`Connection:
    close`): with one try, a report sent on a kept connection your collector
    had already closed would be lost, and reports come in bursts (a crash
    rollback sends `screen-failed` and `crash-rollback` together).
  - The URL may not carry `user@`, a query or a fragment, and it is never
    logged. A release build refuses `http://`.
  - On iOS, use `https://`: the scaffolded App Transport Security exceptions
    cover only the bundle and API hosts.
  - `no-bundle` is sent once per process.
  - Empty, the default, sends nothing anywhere.

**The relay as a collector, for development.** Point the report URL at your
portal relay's `/report`:
- Android: `http://10.0.2.2:8077/report` from an emulator. Debug builds allow
  it.
- iOS: `http://localhost:8077/report` from a simulator, the same host as an
  `http://` bundle server.

The relay keeps the reports in its store (`reports/`, at most 20,000), and
refuses anything that is not exactly the eight fields. It shows the counts:
- `GET /reports`: JSON, per platform, channel and sequence, with distinct
  installs and outcomes, plus the newest records;
- `GET /reports/view`: the same as a page.

For real users, use your own collector over `https://`.

**What a report URL receives about a user:**
- `installId`, the random id made on the device for rollouts. It is a
  persistent pseudonymous identifier, which privacy law such as the GDPR may
  treat as personal data.
- Like any request, the sender's IP address and the HTTP user agent.

Nothing else identifies the user or the device. Say so in your privacy notice
if you set a report URL.

The running sequence makes a useful crash key. Use the bundle that is running,
not every report (an `update-failed` report names the bundle that did not
run):

```kotlin
// Android, in your Application, after creating the host:
appScope.launch {
  keliver.currentBundle.collect { b ->
    Firebase.crashlytics.setCustomKey("keliver_sequence", b?.sequence ?: -1)  // or Sentry.setTag(...)
  }
}
```

```swift
// iOS: after each report, the bundle that is running now
Keliver.shared.onReport = { _ in
  let seq = Keliver.shared.currentBundle()?.sequence ?? -1
  Crashlytics.crashlytics().setCustomValue(seq, forKey: "keliver_sequence")  // or SentrySDK.configureScope
}
```

**Measured:** both platforms' CI checks that the reports reach a URL (V1:
exactly one `loaded`, then one `update-applied`, from one install, with no
failure reported and only the eight fields).

**What the bundle server may send** (both hosts). Zipline checks a file's hash and signature
only once all of it is in memory, so the host bounds each download before that: a manifest to
1 MiB and 20 s in all, a module to 8 MiB and 90 s in all, and the files of one load to 16 MiB
together, counted after decompression and refused while they arrive (`MAX_MANIFEST_BYTES`,
`MAX_DOWNLOAD_BYTES`, `MAX_LOAD_BYTES`, `MANIFEST_BUDGET_MILLIS` and `MODULE_BUDGET_MILLIS` in
`BundleIndex.kt`; a production bundle is about 2 MB). So a load's downloads never hold more than
16 MiB of memory, or 32 MiB for the moment in which finished files are copied. A download past any
of these fails the load, so the host falls back to the last good bundle like after any failed
download (reported as `too-large` or `network`). `keliver-publish` and the relay refuse to publish a
bundle over those sizes. The downloads share no cookies, credentials or disk cache with the rest of
your app: on iOS they have a session of their own (`bundleSession` in `IosHttp.kt`), and on Android the
host's OkHttp client has none of the three. A URL protocol that your iOS app registers for the whole
process (`NSURLProtocol.registerClass`, as some pinning and stubbing libraries do) does not see these
downloads: that session does not use it.
An index or a manifest nested deeper than 64 levels (`MAX_JSON_DEPTH`; theirs take 5) is refused
before it is parsed (`malformed`): the parser may recurse once per level, and an app that ran out of
stack there would end at every start.

**When a good bundle is cached, a whole load has 60 s** (`LOAD_BUDGET_MILLIS`): the manifest and
every module share it, so a server that lets each file arrive just in time cannot hold the app on
its loading view; after 60 s the host shows the cached bundle (on the 0.5 line it is on show after 3 s already,
"Start policy" above, unless the start is `network-first` by choice; the 60 s then end the download). What arrived stays cached, so a
person on a slow connection gets the new bundle over a few starts: a 2 MB one at 12 KB/s in about
four. For that, modules download side by side for the first 10 s only, and one at a time after
that. With nothing cached there is nothing to show instead, and only the files' own times hold.
The 60 s start with the load, so up to 10 s of lookup come first. A module that needs more than
60 s by itself (about 700 KB as sent, at 12 KB/s) never arrives while a release is cached.
The host's record of the good bundle does not say that its files are still in the cache, so the
fall-back to it has 60 s of its own: what it has to fetch again must arrive within them, or the
host says the bundle did not load, and what did arrive stays cached for the next try.

**The signature is the security boundary.** A host runs what your key signed and nothing else. Whoever holds the signing key can run
code in your app, so guard it as you guard the key you sign the app with. The guest runs in a sandbox, which keeps a screen's code to what the host
gives it: its bridges, the requests your `RequestPolicy` allows, its own database. That limits mistakes in your own screens. It does not protect
from a stolen key; do not count on it for that. If a key may have leaked, replace it (`KEY_ROTATION.md`).

**Rollback protection.** Every bundle `keliver-publish` or the relay publishes
carries its sequence inside the signed manifest (`metadata.keliver.sequence`).
The host remembers the highest sequence it has run for its key: its floor.
Below the floor, a manifest is refused:
- on the network;
- from the cache;
- on the cache start's own network fallback.

Once the floor is above 0, a manifest with no sequence is refused too. The
floor rises only after a bundle has loaded, so after Zipline has verified its
signature. Once a host has run a sequenced bundle, whoever controls the bundle
server can't make it run an older one.

**The build's minimum.** A new install has run nothing, and a reinstall or
"clear data" forgets the floor, so there any bundle your key ever signed would
run, one with a bug you have since fixed among them, if whoever controls the
bundle server served it. So each build of the app carries the lowest sequence it
runs at all: `keliver.minSequence` (Android, `gradle.properties` or
`keliver.properties`; `KeliverConfig.minSequence` in code) and `MIN_SEQUENCE`
(iOS, `HostConfig.kt`). **Set it before each store release**, to the newest
sequence every host may take (`bundles/index.json`: an entry on `stable` with no
rollout). It holds everywhere, crash
rollback's own copy included; an app updated past what it has cached starts from
the network. It is refused as `rollback refused: …` and reported as `below-floor`.
A minimum above every published sequence shows no bundle, so never set one ahead.
Every non-debug build prints the sequence it runs bundles from,
and a misspelled `keliver.minSequence` fails the build.
A debug build has no minimum (a development relay numbers its bundles from 1), so
try yours in a release build.

A host scaffolded for Keliver 0.5 starts at 1: a bundle with no signed sequence is
refused from your first release on (`keliver-publish` and the relay's publish always
sign one). Its non-debug build warns while the minimum is still 1, and **fails** at 0
or empty, saying what to write. To allow any bundle all the same, for bundles
with no sequence, or because your code sets `KeliverConfig.minSequence` itself (the build
cannot see that), write `keliver.allowAnySequence=true` (Android, beside
`keliver.minSequence`) or `ALLOW_ANY_SEQUENCE = true` (iOS, `HostConfig.kt`); the
build then only warns. A host for Keliver 0.4 starts at 0, no minimum, and warns.

**The index's sequence.** The host keeps the sequence the index names for a release with that
release's sha256, and a manifest signed for another sequence is refused, as a sha256 mismatch
(`sha256-mismatch`). So an index entry cannot lend a newer sequence's place to an older manifest.

**Not protected:** at 1, a new install runs any bundle your key signed with a sequence;
with no minimum, any bundle your key signed. The index itself is not signed, so whoever
controls the bundle server (or the route to it, for an `http://` server) can:
- serve the entry of a release you took out of the index, and serve an entry without the
  limits the index gave it (its rollout, the host versions it needs): the manifest's signature,
  the floor, the channel and the app still hold;
- serve yesterday's index, so hosts are offered no newer release than it named (a host never
  goes below its floor, so it stays where it is).

The index names no image address: a guest's images come from the signed guest and the data it reads,
and a 0.5 host with a `RequestPolicy` loads them only from the origins it allows ("Guest images and the
request policy", below).

**One key, one sequence space.** The floor is per key, across every server and
route the host has used. During a key rotation (W8) a host reads the highest
floor over the keys it trusts and writes it under each, so the sequence space
carries over to the next key ([`KEY_ROTATION.md`](https://github.com/waliasanchit007/keliver/blob/main/docs/KEY_ROTATION.md); in the tools bundle, `KEY_ROTATION.md` at its root). A newest entry below a host's floor shows **no
bundle** to a new install, and leaves the others on their cached last good
bundle (the fall-back above), never on the newer one. So never let sequences go
backwards. Ways a publisher can do that by mistake:
- an `--init` into an empty directory (it restarts at 1);
- alternating relay publishing (sequence = relay version) and `keliver-publish`
  (the index sequence) with the same key;
- a host once pointed at a development relay that published a high sequence
  with the production key.

**Give production a key of its own.** The portal's relay signs every development
publish for `stable`, with the key in this app's store, and without
`--production-key` the host scaffolders embed that same key (and say so). So with
one key, each development bundle a relay ever made is one your released app
accepts: it may be half-finished work, or call a test server. The build's minimum
may not stop it, because a relay numbers its bundles by its own versions, which can
run ahead of your published sequences. A key of its own separates the two, and
keeps the signing key off developers' machines:
- `keliver-publish --new-signing-key <dir>` makes it. Only the publish job has the
  private half (`KELIVER_SIGNING_KEY_FILE`), with `--public-key-file <dir>/ed25519.pub`.
- Scaffold the hosts (Android and iOS, `--embed` too) with
  `--production-key <dir>/ed25519.pub`. An app already in a store moves to the new key
  by a rotation (`KEY_ROTATION.md`).
- The release build of such a host refuses your relay's bundles. Its debug builds trust
  the store's PUBLIC key (`keys/ed25519.pub`, never `ed25519.priv`) instead:
  `--production-key` writes it where they look, without touching what a release embeds.
  In a host you already have, or one scaffolded where no store was found, add it by hand:
  - Android: put it in `src/debug/keliver/portal_ed25519.pub` of the host module
    (`host-android/`, or `keliver-host/` when embedded). The file is optional, outside
    assets and not packaged; it is read and checked as the one under `src/main`, and
    goes into `BuildConfig` of the `debug` build type only (of your app's build types
    that fall back to `debug`, too, for the embedded module). A malformed one fails the
    build.
  - iOS: set `PORTAL_DEBUG_PUBLIC_KEY_HEX` in `HostConfig.kt` (empty by default). Only
    a debug binary reads it (`Platform.isDebugBinary`); a release binary does not contain
    it. A malformed one fails the build.

  A debug build that uses it trusts that key INSTEAD of the app's (so it refuses
  production bundles), with a cache and rollback floor of its own, and logs one line
  saying so. Release builds are unchanged.

**A release build refuses the development key** (hosts scaffolded for Keliver 0.5, standalone and
`--embed`). When they find this app's store, the scaffolders record the development store's PUBLIC key in
`keliver-development-key.pub` beside the host's build file. Where no store was found (`--public-key-file` alone), nothing is
recorded and only the debug key below is checked: copy the store's `keys/ed25519.pub` there by hand. Each Android variant that is not `debug`
has a task, `checkKeliver<Variant>`, that runs before it builds and fails when the variant trusts that key
(or the debug key above), when its own minimum sequence is below `keliver.minSequence`, or when it has the
debug key. A build type made with `initWith debug` (a staging type, say) has the debug type's minimum 0 and
key, so it fails until it starts from `release` or sets its own values. On iOS the release-only check of
`HostConfig.kt` does the same. For a build that is never released (a measurement, a test), write
`keliver.releaseTrustsDevelopmentKey=true` (Android, beside `keliver.minSequence`) or
`RELEASE_TRUSTS_DEVELOPMENT_KEY = true` (iOS, `HostConfig.kt`); the scaffolders write it with
`--release-trusts-development-key`. The build then only warns. An embedded Android module whose `debug`
variant is used by an app build type that is not debuggable reads the release values at run time
(`BuildConfig.KELIVER_RELEASE_*`), never the debug type's minimum and key. No `checkKeliver<Variant>` task runs for
such a build type, so the host checks it on the device: when the release key is one of the recorded development keys
(`BuildConfig.KELIVER_REFUSED_DEVELOPMENT_KEYS`, empty with `keliver.releaseTrustsDevelopmentKey=true`), it loads
nothing and shows why ("Refusing to load"). The build cannot see that case: which app build type falls back to the
module's `debug` variant, and whether it is debuggable, is decided by your app's build, after this module's. An app build
type that is debuggable keeps the debug values: never ship one (the stores refuse a debuggable app).

**Rolling back** is therefore publishing again, never serving an older index:
`keliver-publish --republish <v> --expect-sequence <n>` (`<n>`: the sequence v`<v>`
was published as) publishes v`<v>`'s unchanged modules as a new `v<N>/` at the next sequence, signed by the app's `keliverResign` task. Hosts
take it because it is newer.

**Crash rollback** (WS6, both hosts; `CrashRollback.kt`, the same file in each).
A bundle newer than the last one that proved healthy on this install is **on
trial**. Each of these is one failure of it, counted per install and per signed
sequence:
- its code did not load, and the failure came from its code: a module threw
  while it evaluated, or the guest's main function or its presenter did.
  Nothing that fails before its code begins to evaluate, or that is a download,
  is counted: the network (offline, a 404, a timeout, a module download that
  fails while another module already evaluated), the signature, the floor, a
  module whose bytes do not match the sha256 its manifest signs, or an app's
  bridge binding (the host's own code, which would fail for any bundle). Such a
  start shows `not-loaded` and the next one tries again;
- its code threw (an uncaught guest exception) before it proved healthy;
- the process ended while a screen showed: while the bundle's code evaluated,
  or once it had loaded and before it proved healthy. A "started, not yet
  healthy" marker, written before the code runs, is still set at the next
  start. It is set only while a screen shows, and cleared when none does, even
  while code is still loading: an app sent to the background and ended there is
  no failure, nor is a load that runs in the background (an update check, a
  start the user left at once). On Android 11 and later the host also asks the
  system how exactly that process ended (`ApplicationExitInfo`, matched by the
  pid stored with the marker): a crash, a native crash, an ANR, a failed start,
  or a low-memory kill while it was in the foreground counts; a force-stop, a
  swipe or a low-memory kill in the background does not. With no record of that
  process (Android 10 and earlier, or after a reboot) the marker alone counts.
  iOS has no such record either, so there any process ended in the foreground
  within the window counts: a crash, a jetsam (memory) kill, and also Xcode's
  stop button or a simulator `terminate`. A user's swipe-away goes through the
  background first, which clears the marker.

A bundle **proves healthy** once screens have shown it for the crash window
with no failure and its code then answers: the host sends the guest's thread a
task that does nothing, and writes the bundle down as healthy only when that
task has run. Code that is still busy is waited for, and stays on trial. At the **threshold** it is **set aside**: persisted, and
skipped on the network and on a cache start until a newer sequence is
published. Then the host goes back to the newest bundle that proved healthy on
this install, in the same process when it can, or, with none (a first install,
or an install from before crash rollback), shows the app's own view
(`onUnavailable`, outcome `crash-rollback`).

When a newer sequence is published and does not load (a 0.5 host; its download
fails, say), the start goes back to that healthy bundle too, from its kept
manifest, and reports `fell-back`: the last bundle the host recorded is then
the one that was set aside, which nothing may run. When the recorded one is
newer than the one set aside, it is tried first.

The bundle the host goes back to gets **a trial of its own**: what the set-aside
bundle left behind (data it migrated, say) can make it fail too. If it reaches
the threshold, it is forgotten along with its kept manifest, and the host shows
the app's own view, without retrying, until a newer sequence is published. (A
download failure, such as a module gone from the server, is not counted for it
either: that start shows `not-loaded`, and the next tries again. It does not
show a newer release that is on the phone but never ran here in its place: that
one runs once a lookup names it.)

**What it does not see.** A bundle is judged only during its window. A crash
after it proved healthy is never counted, so a bundle that crashes only on a
route the user opens later than the window (10 s on show by default) is never
set aside; raise the window (`crashWindowMillis`, `CRASH_WINDOW_MILLIS`) to
watch longer, at the cost of a slower verdict. Android before 11 cannot tell a
crash from a force-stop, so there both count. And a user who leaves the app
before a busy guest reaches its time limit (next section) leaves nothing to
count: an app ended in the background is no failure, so such a bundle stays on
trial, neither set aside nor healthy, until a start in which it is watched for
long enough.

| Setting | Android (`KeliverConfig`) | iOS (`HostConfig.kt`) | Default |
|---|---|---|---|
| Failures that set a bundle aside (0 turns crash rollback off) | `crashThreshold` | `CRASH_THRESHOLD` | 2 |
| How long screens show a new bundle before it proves healthy | `crashWindowMillis` | `CRASH_WINDOW_MILLIS` | 10 000 ms |

**A guest that does not answer, or needs too much memory** (the 0.5 line's
hosts). A guest runs on a thread and in an engine of its own, and each has a
limit. A guest that goes over one is ended, never the app. **All Keliver screens
on show share one guest**, so all of them stop, not only the one that did it;
the app's own screens go on:

| Setting | Android (`KeliverConfig`) | iOS (`HostConfig.kt`) | Default |
|---|---|---|---|
| How long one task of the guest (a frame, an event, a timer, the start of its code) may keep its thread | `guestTurnLimitMillis` | `GUEST_TURN_LIMIT_MILLIS` | 10 000 ms |
| How much memory its engine may use | `guestMemoryLimitBytes` | `GUEST_MEMORY_LIMIT_BYTES` | 256 MiB |

0 turns a limit off, and a negative value is refused at start. Debug and
release builds have the same defaults.

- **What the user sees:** what they see when a screen's code throws: your
  `onUnavailable` (outcome `screen-failed`), or the default screen, "Not
  available" ("This screen stopped" in a debug build). As after any such
  failure that screen has no Try again button; the code runs again when it is
  loaded again (an update, or the app's next start). Code that goes over a limit
  while it loads is "not loaded", and that screen has Try again.
- **What you see:** a `screen-failed` report for each screen that showed the
  code, with the reason `no-answer` or `memory-limit`. Its detail, which stays in the app, is "the
  screen's code did not answer for 10 s, and was ended" or "the screen's code needed more memory than its limit of 256 MiB". While the
  code loads, it is a load that failed (`not-loaded`), with the same reason and
  detail. The engine often has no memory left for a message, and a guest's
  `throw Error()` has none either: the detail then says only that "the engine
  gave no message for it", and the reason is `exception` (`other` for a load).
- **Crash rollback counts it** as it counts any failure of a bundle on trial.
- **What counts as time:** what one task of the guest runs. Every task starts at
  zero, so a screen that works for 5 seconds on its first frame, or for a little
  in every frame, is not ended.
- **How exact it is:** the engine looks at the clock every some 10 000 steps of
  the guest. For light steps that is many times a millisecond, and a plain loop is ended after
  about 10 s. Sorting, parsing and patterns count as steps too. **Heavy steps can
  stretch the 10 s**: between two looks there can be one long operation (copying a
  very long text, a garbage collection; up to some seconds on a slow phone), one
  long call into the host, or a pause of the process. The host
  cannot tell these apart, so each such gap is counted for at most a tenth of the
  limit: a few in one task do not end an honest guest, ten long ones do. With gaps
  of 5 s, that is after about 50 s. The guest is ended only once the operation it
  is in has returned.
- **A state to restore is not kept past a first composition of more than 2 s.**
  See "What a screen saves", below.
- **Kotlin code in the guest cannot catch** the end by time. It can catch
  running out of memory, and then goes on.
- The memory is the engine's: images and what the host draws are not in it.

**What a guest prints** (`println()`, `console.log()`) goes to the platform's log
in a debug build. A release build of a 0.5 host drops it: others may read that
log. So does an Android build that is not debuggable but uses the host's debug
variant (a staging build type, say). To keep it there, set `guestLogInRelease = true` (`KeliverConfig`) or
`GUEST_LOG_IN_RELEASE = true` (`HostConfig.kt`). Your own code can also send it
elsewhere: `EventListener.guestLog` gets it. The host's own lines are not
affected. A host of the 0.4 line writes it to the log in release builds too.

A failure in a guest's timer, or in handing it the host's answer to a call, ends
its screen in the same way on this line. Hosts of the 0.4 line have neither
limit (their published libraries have no place for them): a guest there that
does not answer keeps its thread, but does not prove healthy.

**A tree or a value too deep for the UI thread** (the 0.5 line's hosts). Compose
recurses once per widget and once per layout modifier when it measures, places
and draws, on the UI thread. The host refuses, before any of it reaches a
widget, a change that would make a path from the root too heavy, and the
refusal ends the guest's session as the time and memory limits do
(`screen-failed`); what the guest sent before draws.

| What | Limit |
|---|---|
| A path's weight: 14 per widget (the root too), 3 per modifier element of each widget on it; 11 per drawing layer instead (a widget the larger of 14 and its layers × 11, an element its layers × 11), see below | Half of the UI thread's stack in a release build: its bytes / 1,844, at most 1,134. Android's main thread and an iPhone app linked with an 8 MB main thread: 1,134, 81 widgets without modifiers. An iPhone's default main thread (1,032,192 bytes), a stack the host cannot read (the JVM, a UI thread that is not the main thread) and the editor's canvas in a browser: 559, 39 widgets |
| Widgets one session holds | 100,000 |
| Children of one widget under one tag | 10,000 |
| JSON nested in a value the host decodes further (remote objects and their commands, animation specs, recorded drawing, shapes, brushes, paths, styled text, icons, insets) | 100 levels (icons: 32) |
| JSON nested anywhere in what the guest sends (the wire's reader) | 400 levels |
| Sticky headers of a lazy list | 10,000: past it the first 10,000 stick and the rest scroll (reported once; checked before any run is expanded) |
| Keyboard default actions run in one frame | 8 (reported once) |
| An icon | 1,000 paths and groups, 100,000 characters of path text, 1,000 gradient colours |
| Pinned positions | 1,000,000 |
| Annotations of one text | 10,000 |
| Draw commands of one recording | 10,000 |
| Arrays and objects of one recording | 100,000 |
| A gradient's coordinate or radius | ±1e9 px |
| An animated size | what a layout holds (a width up to 262,142 px), each frame |
| A number from the wire | finite, else the decoder's fallback (reported once) or a refusal of the value |

**What an iPhone gives.** Measured on an iPhone 13: the main thread's stack is
1,032,192 bytes by default (`pthread_get_stacksize_np`); an app linked with
`-Wl,-stack_size,0x800000` gets 8,388,608, and recursion really used 8,095 KB
of it. `getrlimit(RLIMIT_STACK)` says 1,032,192 in both, so it cannot tell. The
simulator gives 8,372,224 without the flag: a limit tried only there is wrong
on a phone. An app scaffolded by Keliver's iOS templates asks for 8 MB. **An
app with an embedded host** adds `-Wl,-stack_size,0x800000` to its app
target's Other Linker Flags (Build Settings) to get the same depth, and
`ENABLE_DEBUG_DYLIB = NO` beside it (Xcode otherwise links a Debug build's code
as a library, where the linker refuses a stack size); without the flag
the limit is 559, about 39 widgets without modifiers. A debug build needs the
flag more: its frames are about three times larger, so 559 units take about
1.5 MB, more than the default stack, and such a build can end before the host
refuses anything.

**One limit per process.** The host reads the stack once, on the UI thread
(`pthread_get_stacksize_np` on iOS's main thread, whichever thread created the
`TreehouseApp`; Android's main thread is taken as 8 MB, its documented size),
and keeps that value for the process. Until then, a part asked on another
thread, or where the stack cannot be read, gets 559 (1,032,192 bytes) without
fixing it. Every part that draws or keeps a tree in the process uses that one
value: a live screen's adapter, a preloaded tree, a cached frame
(`CachedFrameContent`, `ChangeListRenderer`), the frame recorder's fold and the
cached-frame wiring. A frame is replayed under a smaller limit than it was
recorded under in two cases only: a cached frame prepared off the UI thread
before the value is fixed gets 559, and a frame kept from before an app update
meets the new build's limit, which is lower when the update names a smaller
`maxTreeWeight`. A frame heavier than that is refused, and the live screen draws
instead.
An app may name its own limit with `TreehouseApp.Spec.maxTreeWeight` (the
protocol host's `maxTreeWeight`). It applies to the whole process; it must be
positive (0 or less is refused when the app is created). Give every app of the
process the same value and create the app before any screen is drawn: when the
process already draws with another value, that one stays, and the platform's
log names both values and the app. A value far
above what the stack holds switches the protection off: a guest's deep tree
then ends the process instead of its screen. Every refusal names the path's
weight, the limit and that setting, for example "its heaviest path would weigh
573, past this host's limit of 559". An app near the limit sees exactly that: the screen
whose change crossed it ends (`screen-failed`, with that message in the log and
`onUnavailable`), and the screens before it are unchanged; the limit does not
cut a tree short or draw part of it.

The weights are measured in a release build on the iOS simulator's main thread
(8,372,224 bytes), nesting one kind per process until it ended; one unit is
what one padding element took (922 bytes):

| Kind, per level | Bytes |
|---|---|
| Box, AnimatedContent, Box with clickable or graphicsLayer | 5,615 |
| BoxWithConstraints | 4,404 |
| Surface | 8,685 |
| AnimatedVisibility | 9,557 |
| Card | 10,027 |
| Box with verticalScroll (3 elements) | 12,151 |
| Scaffold | 12,743 |

The host sees tag numbers, not kinds, so every widget weighs as the heaviest
kind (Scaffold: 14 units, 12,908 bytes) and every element as the heaviest per
element (3). A guest at the limit uses at most half of the stack in a release
build: 515,398 bytes of an iPhone's default 1,032,192 at 559, 1,045,548 of 8 MB
at 1,134. The other half is for what the weights do not count: the platform's
and Compose's frames below the root, a text's layout at a leaf. A dialog's or a
popup's content is laid out in a window of its own, from the bottom of the
stack, and a lazy list's prefetch runs from the frame loop, so neither adds to
the path above it; the guest counts a dialog's content on its path anyway. A
debug build's frames are about three times larger (about 3.1 MB at 1,134, under
half of 8 MB; see above for 559).

**Time and memory are not limited.** The weight bounds how deep the stack goes,
not how long a frame takes or how much memory it needs, and some widgets
multiply the work with each level they are nested in themselves. Measured on
the JVM: a search bar in a search bar's input field takes 2 s at 14 levels,
20 s at 16 and more than a minute at 18 (on an Android 15 emulator, a debug
build: 4 s at 9 levels, 9 s at 11, 23 s at 13); a medium or large top app bar in
another one's title (Compose composes that title twice) ran out of memory at 50
levels, which weigh less than 1,134; 33 nested lazy lists took more than a
minute. No screen nests these more than two or three deep, and plain Compose
takes as long, but a faulty guest can hold the UI thread with them. The length
of a text is not limited either: one `Text` of 5 million characters took the app
to 1.7 GB on an Android 15 emulator (about 460 MB on Android 7), and a phone
with less memory can end the app over it. Cut a text that comes from a server to what the
screen can show. On Android
11 and later the system's "not responding" end counts for the crash rollback
below; on iOS nothing ends a screen that hangs, and a user's swipe-away does not
count.

**Android's drawing thread.** Measured on arm64 emulators (Android 7 and 15)
with `StackLevelsAndroidTest`, an instrumented test in
keliver-compose-core-composeui: Android's main thread (8 MB) is never what
ends first (a Box 2,286 levels deep, a Scaffold 377, every kind fits at 1,134
units). Android draws a frame on a second thread, libhwui's RenderThread,
whose stack is about 1 MB, and it recurses once per nested drawing layer (a
RenderNode). On Android 15, 214 nested layers draw and 235 end the process
(a stack overflow in the system's native code, the same in a release and a
debug build). A clip, a `graphicsLayer` (a rotation), a Card and a Surface
make one layer each; a vertical scroll and AnimatedVisibility make two a level
(106 and 103 levels fit, 116 and 113 do not). So a drawing layer weighs 11
units: a path may hold 103 layers (1,134 / 11), about half of what the thread
draws. The other half is for the window's and the platform's layers above the
root, and for a layer a member's count missed. iOS replays Compose's frame on
a queue of 536,576 bytes and drew at least 804 nested layers.

Each widget and modifier of Keliver's schemas (the generated groups, and the older
material, layout, lazy layout and basic schemas) declares the layers its host
code nests around its content (`@DrawingLayers` in the schema, counted
whenever a layer exists in some state, a clip while animating, for example),
and the host weighs by them, the same on every platform. The table lists the
generated groups' members; a member of an older schema may count differently (its
`TopAppBar` declares 3):

| Kind | Layers | Weight |
|---|---|---|
| A widget without layers, or with one (Box, Text, Icon, Image, Slider, IconButton, Scaffold, Dialog, a popup) | 0 or 1 | 14 |
| Surface, Card, Button, an assist or suggestion chip, ListItem, a text field, AnimatedVisibility, a FAB, a top app bar, AlertDialog, TooltipBox | 2 | 22 |
| A lazy list or grid, a pager, AnimatedContent, a drawer sheet | 3 | 33 |
| A filter chip, a segmented button, a carousel, an extended FAB, a docked search bar | 4 | 44 |
| An input chip, SnackbarHost, a scrollable tab row, a drawer sheet with its state, BottomSheetScaffold, DateRangePicker | 5 | 55 |
| A dropdown menu, a modal bottom sheet | 7 | 77 |
| DatePicker | 10 | 110 |
| A modifier element without a layer (padding, size, background, border, clickable, offset(x, y), zIndex, animateItem) | 0 | 3 |
| clip, alpha, shadow, rotate, scale, graphicsLayer, offset {}, animateContentSize, sharedElement, a carousel item's maskClip | 1 | 11 |
| horizontalScroll, verticalScroll | 3 | 33 |

Each count was read from the Compose sources of the shipped versions (foundation, ui and animation
1.12.2, material3 1.9.0); the generator configs' `drawingLayers` reasons name the file and function.
Where a layer exists only in some state (an icon's tooling layer, a default drag handle, a window's
own layer) the higher reading is kept. Android's stretch overscroll and a popup's fade are Android-only
code that the unpacked sources do not hold; they are counted as one layer each. `animateItem` is
plain: its layer replaces the list item's own placement layer, which the list counts.

An app component declares its layers on its annotation,
`@KeliverAppComponent(drawingLayers = n)`; left out, it counts **2** (22 units),
so a component that says nothing may still nest about four real layers per
level before the drawing thread ends ([`USAGE.md`](USAGE.md), "App
components"). An app's own hand-written schema that declares nothing keeps 14
and 3, and so does a protocol generated by tools older than this release: it
answers 0 layers for every member, so such an app has no drawing-thread
protection until it regenerates. A widget of your own schema whose host code nests layers
around its content (a clip, a `graphicsLayer`, a scroll, a Surface) says so
with `@DrawingLayers(n)` next to its `@Widget`, and a modifier likewise next to
its `@Modifier`. Declare it before the member's first release: a count is never
raised later.

Android 7.0 aborts in the system ("local reference table overflow", in
RenderNode's removal callback) when more than 512 layers are removed at once.
That is the platform's limit and ordinary Compose hits it too; no host change
helps.

The heaviest path of the repository's 812 sample and reference screens weighs
177 (the DatePicker sample: 3 widgets, a DatePicker 110 of it). Three deeper screens of the
shapes real apps have (`HonestWeightsTest`): navigation around a scaffold
around a pager around a list of cards with nested rows and columns weighs 292,
and with a dialog over it 309; 25 widgets nested in sections, each with two or
three modifiers (67 elements), weigh 669: past 559, and 59% of 1,134. An app
with such screens links its iPhone app with the 8 MB flag. Pointer input is not measured:
the guest API has none. The 0.4 line's hosts have no such limit.

Keliver never lowers these limits in a later version. If you set your own, do
not lower it or take it out in a later release of the app: screens already
published may need it.

**How it keeps the floor.** The floor is unchanged: it still rises as soon as a
load succeeded, and nothing below it runs, with **one** exception. The newest
bundle that proved healthy on this install may run below the floor, and only:
- once every bundle above it that this install loaded has been set aside (the
  highest set aside is at or above the floor), and
- from this install's own copy of its signed manifest, kept when it loaded from
  the network and promoted when it proved healthy (or from Zipline's cache,
  when that still holds it; no other release the cache holds is taken
  instead), never from the network. Zipline verifies its
  signature again; its modules come from the cache, or from the network by the
  sha256 each has in that signed manifest. The kept copy is served for its
  manifest URL until the host pins another URL; pinning the same URL again
  keeps it. So **every published sequence needs its own manifest URL**, as
  `keliver-publish` gives it (`bundles/v<N>/`): a newer bundle published over
  the kept one's URL would not be fetched while the host has gone back.

So someone who can make a new bundle fail (bad API data, say) can bring back
exactly the bundle this install last ran healthily, nothing older, and the
network still serves nothing below the floor. A newer bundle that loads raises
the floor past the set-aside one and ends the exception.

**What a release owner sees.** A `crash-rollback` report (W6) for the set-aside
sequence, with a fixed reason for what runs instead: `previous-good` (the last
healthy bundle, or the running one when an update was set aside),
`newer-bundle` (the index already offers a newer one) or `app-view` (nothing to
go back to; reported once, by the start that set the bundle aside, not by every
later start that shows the app's view). A manifest refused for being set aside
reports `set-aside`. A relay from before these existed rejects (400) every report
with an outcome or reason it does not know, so it loses both `crash-rollback`
and `set-aside` reports: upgrade the relay that collects them.
Counted failures that are below the threshold are not reported; a guest that
threw also reports `screen-failed` for each screen that showed it, as before. A
debug build logs every count and every set-aside loudly (`CRASH ROLLBACK`).
To recover, publish a fix: it is newer, so hosts take it.

**Not protected:** "clear data" or a reinstall forgets what was set aside (and
the floor, as above), and a bundle without a signed sequence is never counted.
The ledger is kept per signing key, as the floor is, so a key rotation (W8)
starts it afresh: nothing is set aside under the new key, and there is nothing
to go back to, until a bundle proves healthy under it. A set-aside sequence
re-signed with the new key gets its tries again. The ledger lives in the app's
preferences next to the floor and shares its trust: it is not authenticated,
and someone who can write those preferences could name an old signed manifest
as the one to go back to and run it below the floor. That is no new hole: they
can already reset the floor itself. An unreadable ledger reads as empty.

**Channels** (both hosts). A host is built for one channel, `--channel` on
either scaffolder (default `stable`; Android `keliver.channel` in
`gradle.properties`, iOS `CHANNEL` in `HostConfig.kt`). It takes that channel's
index entries and stable's, the newest sequence of them. `keliver-publish
--channel beta` reaches only beta hosts; `--promote <sequence> --channel stable`
then offers the same bundle to everyone. The floor is per key, not per channel, so
a host moved to another channel (a rebuild) keeps its floor.

**The signed channel.** The index is not signed, so its channels alone would let
whoever controls the bundle server give a beta bundle to everyone (and raise their
floor past the real release). So the manifest names whom it is for in its signed
metadata: `keliver.channel`, `beta` or `beta,stable`, written by the app's signing
block from what `keliver-publish` passes it (the publish's `--channel`, or
`--signed-channels`); the relay signs for stable. A host refuses a bundle signed for
neither its own channel nor stable, on the network and from its cache (`channel
refused: …`, reported as `channel`). A bundle without the field runs anywhere, as
before: one from an older signing block (`keliver-publish` warns; run
`keliver-new-publish-target.sh` to replace the block) or from a development build.
Promotion signs nothing, so it can only offer a bundle where it was signed for:
publish what you mean to promote with `--channel beta --signed-channels beta,stable`,
or, if you did not, `--republish <version> --expect-sequence <n> --channel stable` signs the same code again.
Signing for both also lets the server offer it to everyone before you promote it.

**The signed app** (hosts scaffolded for Keliver 0.5.0 and later). One signing key may
serve two of your apps, so the manifest also names the app it is for: `keliver.app`,
the `appName` of `keliver.portal.json`. `keliver-new-publish-target.sh` writes that
setting once, from `rootProject.name`, and the signing block signs it into every
compile; both host scaffolders copy it into the host (`keliver.appName` on Android,
`APP_NAME` in `HostConfig.kt`; `rootProject.name` while no `appName` is set). A host
refuses a bundle that names another app, on the network and from its cache (`app
refused: …`, reported as `app`).
- **Keep `appName` once an app is installed**, also when you rename the Gradle
  project: installed hosts refuse every bundle signed under another name.
- When you add `appName` yourself, use the name your installed hosts carry
  (`keliver.appName` / `APP_NAME`), or `rootProject.name` if no 0.5 host exists yet.
- Two apps with the same `appName` are not told apart: give each its own.
- A bundle that names no app runs as before (an older signing block, or no
  `appName`), and so does any bundle on a host that knows no name (an empty
  setting, the 0.4 line). To refuse those pairs too, add `app` to
  `keliver.requires` (below): then the bundle must name an app and the host must know its own.
- `--republish` and `--promote` keep the name the bundle was signed with.

**What a bundle requires of its host.** `keliver.requires`, also signed, lists names
of checks a host must know: a host refuses a bundle that names one it does not
(`requires refused: …`, reported as `requires`), so a check added after your app
shipped is never silently skipped by the installs that lack it. This host knows the
fields it enforces, `sequence`, `channel`, `bridges`, `engine`, `compose` and `app`; the
signing block writes `channel`. To require something your own host kit adds, put
the name in the guest's build (`zipline { metadata.put('keliver.requires', '<name>') }`)
and in `HOST_REQUIREMENTS` (`BundleIndex.kt`, both hosts). The publisher copies any
other name into the entry's `requires` constraint, so hosts without it, older ones
too, skip the entry and keep an earlier one.

**Staged rollouts and host-version gates** (both hosts). An index entry may
carry `constraints`:
- **`rollout` (0–100):** an install takes the entry when its bucket is below
  it. The bucket is the first four bytes of `sha256("<install id>:<sequence>")`,
  mod 100. The install id is random, made once on the device, and never sent
  anywhere. A rollout gates only sequences above the host's floor, so lowering
  or halting it never takes a bundle away from a host that ran it.
- **`minHostVersion` / `maxHostVersion`:** compared with the host build's
  version (Android `versionCode`, iOS `CFBundleVersion`). A host whose version
  is not an integer skips gated entries. Gates hold below the floor too, because
  they are about what the code needs.

- **`bridges`** (B4, from tools 0.3.18): the app's generated bridges
  the bundle calls, each with the oldest version it can talk to and the contract
  shape it was built against (`{"ShopActions": {"min": 2, "shape": "…"}}`). The
  publisher copies it from the manifest's **signed** `keliver.bridges` metadata
  (`ShopActions@2#<shape>`), which the app's build writes with
  `zipline { metadata.put('keliver.bridges', …) }` (0.4 line) or, on the 0.5 line, the
  `dev.keliver.compose-manifest` plugin derives from the generated contracts (MS4-26);
  it is never typed into the
  index. A host takes the entry only when it serves each bridge at that version
  or later (and, at that very version, with the same shape). It checks the
  manifest again at load, on the network and on a cache start, and refuses one
  it cannot serve (`bridge refused: …`, reported as `bridge-missing` or
  `bridge-shape`), even when the index entry says otherwise.
  [`BRIDGE_CODEGEN_DESIGN.md`](BRIDGE_CODEGEN_DESIGN.md), section "B4". A host
  serves the bridges the app declares in its configuration (B5, below), known
  before the first lookup; an app that declares none serves none, and its host
  skips every entry that names one.
- **Serving your app's bridges** (B5, `Bridges.kt`; from tools 0.3.18): list them in
  `KeliverConfig(bridges = …)` or `KeliverConfig.fromBuild(context, …,
  bridges = …)` (Android) or `Keliver.shared.bridges` (iOS, from Swift, before
  the host starts), one `KeliverBridgeBinding` per generated `<Name>Bridge`:
  its `NAME`, `VERSION` and `SHAPE`, and a `bind` that calls the generated
  `bind` (on iOS with your callbacks and `scope.main`). A bad list (a name a
  bundle could not name, a version outside 1..999999999, a shape that is not
  16 lowercase hex digits, a name twice, `HostSqlDriver`, `HostHttp` (on the 0.5
  line `storage` too), or a name starting with `Keliver`, which the host keeps for its own services such as
  a debug build's `KeliverTrace`) is refused when it is set. In an embedded Android host
  (`--embed`), Zipline is the library's own dependency: your module reaches
  `scope.zipline`'s type through the contract module, which depends on Zipline
  with `api`. On the 0.5 line the hosts take that module from your app's build:
  name it in `bridgeModules` in `keliver.portal.json`
  ([`BRIDGES_HOWTO.md`](BRIDGES_HOWTO.md), "Wire the module"). Each code load binds your bridges
  first, on Zipline's thread, then the host's own services. A binding must
  bind exactly its declared name, once; one that binds anything else, or
  throws, fails the load as `bridge bind failed: …` (reason `bridge-bind`), the
  last good bundle too, until a fixed build is installed. The bridges' log
  (a failed call's message) is written in debug builds only.
  [`BRIDGE_CODEGEN_DESIGN.md`](BRIDGE_CODEGEN_DESIGN.md), section "B5". The
  generated code itself (`keliver-bridge*`) is published from 0.5.0.
- **`engine`** (NF2, from tools 0.3.19; see "Engines" below):
  the QuickJS engine the bundle was compiled for, when it is not the default
  `quickjs-2021`. Copied from the manifest's **signed** `keliver.engine`, never
  typed into the index.

A host skipping an entry takes the newest one it may run. An entry with a
constraint key the host doesn't know is skipped, so hosts from before W4.5 skip
every constrained entry, hosts from before B4 skip every entry that needs a
bridge, and hosts from before NF2 skip every entry for an engine other than the
default one.

**Engines** (NF2, both hosts; docs/GUEST_PROFILE.md, "NF2: the Zipline fork").
QuickJS bytecode loads only on the engine that compiled it: Zipline 1.28.0's
QuickJS 2021 writes version 1, the NF2 fork's QuickJS 2026 version 5, and
neither loads the other's. **One engine** (the owner, 2026-11-22): from Keliver
0.5.0 every app builds on Keliver's Zipline fork (`dev.keliver.zipline`), so
every bundle is compiled for `quickjs-2026` and published once; no app ever
shipped on QuickJS 2021, so nothing is published for it. The scaffolders write
the fork only for an app on Keliver 0.5.0 or later (an app on 0.4.x keeps
upstream Zipline 1.22.0, whose bundles name no engine). **The bundled
development host no longer serves the 0.4 line:** it is built from the
checkout, so from NF2 it runs only QuickJS 2026 and cannot load a 0.4.x app's
guest (the development path has no engine check; the guest fails with QuickJS's
own bytecode-version error). The tools zip that carries it therefore also moves
`keliver-init`'s default to 0.5.x (the other scaffolders follow the app's own
version): that is tools 0.3.19. `scripts/build-portal-tools.sh` refuses to build a
zip whose host engine and scaffold default are on different lines
(`docs/PORTAL_TOOLS_RELEASE.md`, "Zipline line"). A 0.4.x app keeps the host
of tools 0.3.18 or earlier. The machinery below
also serves several engines, and each host only ever receives the bundle its
engine loads (D2):
- **Naming.** An engine is `quickjs-2021` (the default: every bundle from
  before NF2) or `quickjs-2026`. A host names its own from the QuickJS its
  Zipline links (`QuickJs.version`, a constant of the build); a QuickJS release
  Keliver does not name is `quickjs-<version>`, which takes only bundles
  published for exactly it.
- **Signing.** The signing block (from tools 0.3.19; run
  `keliver-new-publish-target.sh` again to upgrade) reads the bytecode version of
  every module before it signs: version 5 adds `"keliver.engine": "quickjs-2026"`
  to the signed metadata, version 1 adds nothing. A `keliver.engine` already in
  the manifest (a re-sign, or a build that sets one, `quickjs-2021` included) is
  kept when the bytecode bears it out. Mixed versions, an unknown version, or a
  `keliver.engine` the bytecode does not bear out fail the build; the publisher
  and the hosts apply the same rule.
- **Publishing.** An app on the fork publishes its one build, whose entries carry
  the `engine` constraint `quickjs-2026`. `engineTargets` in `keliver.portal.json`
  (`[{"publishTask": …, "publishOutput": …}]`) names extra builds for other
  engines; with one engine nothing needs it.
  `keliver-publish` builds `publishTask` and then each target, all for one
  sequence, checks every module's bytecode against its signed engine, and
  writes a `v<N>/` and an index entry per engine at that sequence; an entry for
  an engine other than the default carries the `engine` constraint. Two outputs
  for one engine, or any refusal, publish nothing. `--promote`, `--republish`
  and `--set-rollout` act on every engine's entry of the release together. The
  relay's own `/publish` (development) publishes `publishOutput` only, and its
  index names the engine too.
- **Lookup.** A host takes only entries for its engine (an entry that names
  none is for `quickjs-2021`). A release with no entry for its engine is skipped,
  as an unmet constraint is; a host on an engine no entry names finds nothing.
- **Load.** The manifest's signed `keliver.engine` is checked again on the
  network (before any module is fetched), on a cache start and for crash
  rollback's kept copy, and a bundle for another engine is refused
  (`engine refused: …`, reported as `engine`). A host updated to another engine
  therefore never runs what its old engine cached.
- **After an app update to another engine.** A host records the engine with its
  last good bundle (none recorded, as by every host from before NF2, means
  `quickjs-2021`). A last good bundle for another engine counts as nothing
  cached, so the start is network-first under every start policy, and the W5
  fall-back and the "lookup failed" start do not use it; crash rollback likewise
  goes back only to a kept bundle whose signed manifest is for the host's engine.
- **Older tools and relays** (0.3.18 and earlier). Their `keliver-publish`
  refuses an index with two entries at one sequence on a channel, so it cannot
  publish, promote or set a rollout on a multi-engine index (safe: it writes
  nothing; use these tools or later). An older relay drops a host report whose
  reason is `engine`. And an older `keliver-publish` does not check bytecode
  against the signed engine, so it would publish a fork build as an
  unconstrained default-engine entry that reaches every host and fails at load:
  **publish fork builds only with these tools or later**.


**The iOS twin** is §3. **Publishing the bundles it loads.** `keliver-new-publish-target.sh` (run once,
after `keliver-new-device-target.sh`) gives `keliver.portal.json` a
`publishTask`/`publishOutput` for your app and appends the signing block to your
`build.gradle`. The block signs the compiled manifest inside Gradle; the key is
never on a command line, in a build log or in `.gradle/` (U31; to upgrade a
0.3.6 block, run the command again). `POST /publish` then stores a bundle only if
its manifest verifies against your store's public key: an unsigned or
foreign-signed bundle is refused and nothing is stored. **What you still set up
yourself:** your own signing config for a release APK.

The generic host above deliberately does not grow into that. It exists so that
a new adopter can see their screens on a device without writing Android code.

**The debug link** (both hosts, debug builds only; ED3). The relay's device
proxy (`KELIVER_DEVICE_PROXY`, `DEVICE_PROOF.md`) serves the published bundles
on its own port, and the editor's "On a device" panel shows each proxy URL as a
QR code of this link:

```
keliver-<app package>://keliver-debug/bundles?server=<the proxy URL, percent-encoded>
keliver-com.example.shop://keliver-debug/bundles?server=http%3A%2F%2F192.168.1.20%3A8078
```

- **The scheme** is `keliver-` and the app's package (its screens'
  `<package>.screens`, less `.screens`; lower case, `_` as `-`). The
  scaffolders build it in, and the relay computes it from the same screens, so
  one app's link does not open another app. Installs of the same screens share
  it, though: the standalone host and an app that embeds the same screens, or
  two debug flavors, all register it (Android then shows a chooser; iOS picks
  one app by no stated rule), so keep one such debug build on a device.
- **What a debug host accepts**: that scheme and the host `keliver-debug`
  (either in any case), the path `/bundles` exactly, and one `server=`
  parameter, percent-encoded at most once, and nothing else (no fragment). The
  server must be `http://` or `https://`; an IPv4 literal, a bracketed IPv6
  literal (no zone id) or `localhost`, never a host name, so a link cannot
  send the host to a name some DNS answers; a loopback, private, link-local or
  shared address only (IPv4 `127/8`, `10/8`, `172.16/12`, `192.168/16`,
  `169.254/16`, `100.64/10` as VPNs such as Tailscale use; IPv6 `::1`,
  `fc00::/7`, `fe80::/10`), so a link never sends the
  host to the internet; any port from 1024 to 65535 (moving the proxy with
  `KELIVER_DEVICE_PROXY_PORT` needs no change to the host); and no user,
  query, fragment or path. The relay makes no link for a URL outside these
  (a relay on a public address shows its bare URL only). One check does this on both platforms:
  `DebugBundleLink.kt` (the Android template's `src/debug`, copied into the iOS
  host), with its test vectors in `DebugBundleLinkTest.kt`.
- **What it does**: it shows what it would load and asks first (any app or web
  page can open a link). On Android it then writes `files/keliver/bundle-server`,
  as the `adb run-as` switch does, and restarts the app. On iOS it keeps the
  server in the app's defaults and closes the app; open it again (a
  `KELIVER_BUNDLE_SERVER` launch variable still wins). "Use the build's server"
  goes back. It moves only where bundles come from: every manifest still
  verifies against the embedded key, the rollback floor holds, and the cached
  last good bundle is used only on its own origin. The iOS Debug configuration
  allows local networking (`NSAllowsLocalNetworking`) for it.
- **Android hosts built against an `https://` server cannot use the proxy.**
  The device proxy is plain `http://`, and a standalone Android host's debug
  build allows cleartext only when a server it was scaffolded or built with
  (`keliver.bundleServer`, the API base, the report URL) is `http://`. A host
  scaffolded with `--bundle-server https://…` therefore refuses the link
  ("This build cannot reach …", naming the cause) rather than set a server it
  cannot reach; the `adb run-as` switch has the same limit. Build it with an
  `http://` `keliver.bundleServer` for this, or, for an app that embeds the
  host, allow cleartext to the proxy in that app's debug manifest.
- **Debug builds only.** Android: the activity, its check and its intent filter
  are in `src/debug`, and the activity also needs `BuildConfig.DEBUG` and a
  debuggable app. iOS: the `Debug` configuration alone sets
  `KELIVER_DEBUG_LINK` (Kotlin's `src/debuglink`, Swift's `.onOpenURL`) and uses
  `iosApp/Info-Debug.plist`, `Info.plist` plus the URL type and local
  networking; every other configuration compiles `src/nodebuglink`, and a
  release framework refuses `KELIVER_DEBUG_LINK` and a `keliver-` URL scheme in
  its Info.plist (`checkReleaseUrls`). Keep `Info-Debug.plist` in step when you
  edit `Info.plist`. The self-tests check a release APK's manifest and dex, and
  the iOS configurations and plists; CI's T2 checks a Release app's binary and
  Info.plist. A configuration made by duplicating Debug (a "Staging" one
  shipped to testers, say) carries the link too, since `checkReleaseUrls` runs
  only on release framework builds: duplicate Release instead, or remove
  `KELIVER_DEBUG_LINK` and `Info-Debug.plist` from the copy.
- **Opening it.** The iOS Camera app offers to open a registered custom scheme,
  so scanning the QR code works there (not yet tried on a phone). Many Android
  camera and Lens apps show a QR code that is not `http(s)` as plain text with
  nothing to tap, so on Android use adb, the reliable route:
  `adb shell "am start -a android.intent.action.VIEW -d '<link>'"` (quoted
  twice, so the device's shell also sees one argument). A simulator:
  `xcrun simctl openurl booted '<link>'`. The editor shows both, with the
  bare URL and the `adb run-as` command as before.

**Timing marks** (both hosts, from tools 0.3.10; M0 of `ADOPTION_PLAN_2026-10.md`).
For measuring startup, a host records these moments:

| Mark | When |
|---|---|
| `process` | Android only: when the OS started the process (`Process.getStartElapsedRealtime`) |
| `open` | a Keliver screen was asked for (`KeliverScreen` composed; iOS `viewController()`) |
| `code` | the bundle's code loaded (Zipline's `codeLoadSuccess`), each load |
| `first-frame` | one frame after the host applied a screen's first change list |
| `content` | one frame after the guest said its data is shown |

- **Compare speeds in a benchmark build (below), never in a debug one.** On iOS this matters most:
  a debug framework leaves the JavaScript engine's C code unoptimized, and the guest then
  took 6 to 8 times as long in our measurement (iPhone simulator, 2026-12-31). A debug
  build still shows the order of the steps and which one is the longest.
- **Clocks:** monotonic, in nanoseconds: Android `SystemClock.elapsedRealtimeNanos()`,
  iOS `CACurrentMediaTime()`. `first-frame` and the guest's marks are taken one frame
  later (Android: two `Choreographer` callbacks; iOS: two `CADisplayLink` ticks), so
  they count a frame the user can see.
- **Output:** Android logs `KeliverTiming: <name> <nanos>` (tag `KeliverTiming`) and
  appends the same `<name> <nanos>` line to `files/keliver/timing.log`
  (`adb shell run-as <applicationId> cat files/keliver/timing.log`). iOS calls
  `Keliver.shared.onTrace(name, nanos)` on the main thread, prints the line to the
  console, and appends it to `Library/Caches/keliver/timing.log` in the app's container.
  A file over 256 KB starts again when the host starts.
- **The guest's mark:** `keliver-new-device-target.sh` writes
  `src/jsMain/kotlin/device/KeliverTiming.kt`. For an older guest, copy the tools bundle's
  `templates/guest/KeliverTiming.kt` there and replace `@@PACKAGE@@` with the package of
  your `device/Main.kt` minus `.device`. Call `KeliverTiming.mark("content")` once the screen's data is shown;
  pass it to a presenter as a lambda, since presenters are common code. Names are `a-z`,
  `0-9` and `-`, at most 32 characters. Both hosts ignore a guest mark named `frames` or
  `memory`, the names of the hosts' own lines. It calls the
  `KeliverTrace` service, which only a build with the marks binds; anywhere else it does nothing.
- **Which builds have them:** debug builds, and a **benchmark** build that is never
  shipped: release settings (not debuggable, `https://` only, but see "Measuring against the portal" below), minified with R8 as a
  store build should be (the standalone template's `release` leaves minifying to you),
  plus `profileable`, signed with the debug key so it installs. Android:
  `./gradlew -p host-android assembleBenchmark` (the `benchmark` build type; an embedded
  host takes your app's own `benchmark` build type). iOS: the `Benchmark` configuration
  (Release settings, `KOTLIN_FRAMEWORK_BUILD_TYPE = release`), e.g.
  `xcodebuild -configuration Benchmark`.
- **The store build compiles none of it.** Android adds `src/timing/` to the debug and
  benchmark build types only, and `src/notiming/` (the same calls, doing nothing) to
  every other one. iOS compiles `src/timing/` only when Xcode's build setting
  `KELIVER_TIMING` is `YES`, which Debug and Benchmark set; Release, and a build outside
  Xcode, compile `src/notiming/`. An embedded iOS host needs that setting in your own
  project (its `EMBED.md`).

**Measuring against the portal** (hosts for Keliver 0.5 scaffolded by tools 0.3.20 or later). The benchmark build takes
plain `http://` when **every** configured server (bundle server, API base, report URL) is the device's own loopback:
`127.0.0.1` or `localhost`, any port. The host name must be exactly one of those two: `127.0.0.1.example.com` and
`user@` forms are refused. No other build type or configuration changes: a release build refuses `http://` as before.
The build prints a warning that says so. Never ship such a build.
- **Android.** `adb reverse tcp:8077 tcp:8077` makes the device's `localhost:8077` your computer's, then
  `./gradlew -p host-android assembleBenchmark -Pkeliver.bundleServer=http://localhost:8077`. The build type must be
  named `benchmark`; one of your own made with `initWith benchmark` is still refused. The APK's network file
  (`src/benchmark/res/xml/keliver_network_true.xml`) allows cleartext to those two names and nothing else, except on
  Android 6 (API 23), which does not read it and there allows any `http://`. An **embedded** host sets no network rule:
  allow cleartext to those two names in your app's benchmark network security config.
- **iOS.** The `Benchmark` configuration, by that exact name, built by Xcode or `xcodebuild`. A device's loopback is
  itself, so this reaches the portal on your Mac from a simulator. `Info.plist` may hold the exceptions the scaffolder
  writes for `127.0.0.1` and `localhost` (`NSExceptionAllowsInsecureHTTPLoads`); any other exception is still refused.
  If you scaffolded with `https://` and changed `HostConfig.kt` later, add that exception yourself if iOS blocks the
  request, and remove it before a release build.
- **The store's key and lowest sequence** are checked as before: a host that trusts the development key needs
  `keliver.releaseTrustsDevelopmentKey=true` (Android) or `RELEASE_TRUSTS_DEVELOPMENT_KEY` (iOS).
- A `RequestPolicy` built with `allowCleartext` only in debug builds still refuses an `http://` API base here.

**The guest frame profile** (both hosts, in the same builds as the marks; M4 of
`ADOPTION_PLAN_2026-10.md`; from tools 0.3.17). Where the time of each
guest frame goes, as one line per window of up to 60 frames, or 1 s after the window's first
sample:

```
frames <nanos> n=12 empty=3 lists=10 changes=84 guest=850/2100/2400 lead=700/1900/2200 sink=40/90/120 apply=300/900/1100 queue=60/400/700
```

Each span is `p50/p95/max` in microseconds, or `-` when the window has none.

| Field | What it counts |
|---|---|
| `n`, `empty` | the guest's frames (the host's `sendFrame` calls), and those that sent no change list |
| `lists`, `changes` | change lists the guest sent, and the changes in them |
| `guest` | a frame's `sendFrame` call, start to end: the guest's composition, applying it to the guest's tree, encoding, and the host taking the change list |
| `lead` | from a frame's start to its change list reaching the host: the guest's work and encoding, and the host decoding the list |
| `sink` | the host's `sendChanges`: converting the list and queueing it for the main thread |
| `apply` | the host applying the list on the main thread |
| `queue` | the list waiting for the main thread |

When the host was scaffolded for a 0.5 app and the screens are built on library 0.5.0, the same
line goes on with the guest's own time in two parts:

```
… queue=60/400/700 compose=600/1700/1900 encode=100/200/300 open-compose=41000/41000/41000 open-encode=6000/6000/6000
```

| Field | What it counts |
|---|---|
| `compose` | from a frame's start to the end of the guest's composition, also for a frame that sent nothing |
| `encode` | from there to the change list reaching the host: the guest encoding the list, its crossing, the host decoding it. For one list, `compose` + `encode` is its `lead` |
| `open-compose`, `open-encode` | the same two for a screen's first change list, from the screen's start, which is not a frame. Together they are the guest's part of an open; `sink`, `queue` and `apply` are the host's |

- **An older guest or host:** a guest built on a library before 0.5.0 does not report the
  boundary, and its line ends with `queue=`. A host scaffolded for a 0.4 app, or by tools
  0.3.18 and earlier, never prints the split.
- **Where it comes from:** the host's `EventListener` times `sendFrame`
  (`callStart`/`callEnd`), and the timing wrapper around each screen's
  `ZiplineTreehouseUi.Host` times `sendChanges` and posts a message before and after the
  apply (Android: asynchronous messages, as `Dispatchers.Main` posts the apply).
- **What it does not split:** the guest's encoding from the host's decoding: both are in
  `encode`. `apply` is the host's own apply
  of the list. The host UI's own recomposition, layout and draw come at its next frame and
  are not in it, except now and then: main-thread work that gets in between the two posts
  (Android: another asynchronous message due in that moment; iOS: a display-link render while
  the main queue was idle between them) is counted, which shows in p95 and max.
- **The guest's half of the split** (library 0.5.0, `keliver-treehouse-guest`): the guest
  calls `composed()` on the host's `KeliverTrace` once its composition is done, before it
  sends the change lists that composition made: in each frame (inside `sendFrame`) and when a
  screen starts (inside `ZiplineTreehouseUi.start`, which sends the screen's first list).
  Timed by the host when it arrives, it splits `lead` in two. Composition runs from the
  frame's start to that call: the guest recomposes and applies the result to its widgets,
  which records the changes and serializes each changed value as it goes. Encoding runs from
  that call to the change list's arrival: Zipline encodes the list in the guest, the call
  crosses, and the host decodes it. The scaffolded 0.5 hosts take the call; a host of your own
  does by adding `fun composed()` to its `KeliverTrace` interface (by shape, as `mark` is).
  - **Off:** the guest looks the service up once, when its lifecycle starts. A host that binds
    no `KeliverTrace` (a store build) gets no call at all, and a frame costs the guest one null
    check. A host whose `KeliverTrace` has no `composed()` (the templates of tools 0.3.10 to
    0.3.18) fails the first call, and the guest does not call it again. Any other failure of
    the call also turns the profile off, and the guest prints why once (`Keliver: the guest
    frame profile is off; …`), which reaches the host's console (in a release or benchmark
    build of a 0.5 host only with the setting of "What a guest prints", §2).
  - **On:** one more call from the guest to the host per frame and per screen start. It falls
    inside `guest`, and the time it takes to arrive is counted as composition.
- **Output:** the same as the marks' (logcat tag `KeliverTiming`, the iOS console, and
  `timing.log`), but not `Keliver.shared.onTrace`, whose marks are moments. A screen's first
  change list, sent from its start rather than in a frame, has no `lead`. Frames are sent
  when the guest asks for one, and a screen left alone after it opens may ask for none
  (`n=0`, as on the Android emulator) or only for frames that send nothing (`empty`, as on
  the iOS simulator); the reference app's T3 taps a button first (on iOS, an XCTest UI
  test). A frame's `lead` and `sink` are always in the same line as its `guest`; their
  `apply` and `queue` come later and can fall in the next line.
- **Overhead:** per frame, a few small objects and one task on the timing thread; per change
  list, two more main-thread messages and one more timing-thread task; the samples in fixed
  arrays. A store build compiles none of it (`src/notiming/`); only the listener's two
  overrides, returning nothing, remain.

**The memory profile** (both hosts, in the same builds as the marks; M5 of
`ADOPTION_PLAN_2026-10.md`; from tools 0.3.17). What the process, QuickJS
and the host's own heap hold at points of a screen's life, as one line per point. iOS:

```
memory <nanos> at=content cycle=0 footprint=183204 peak=190112 qjs=6120/7012 objects=41230 knheap=-
```

Android:

```
memory <nanos> at=closed cycle=1 rss=162344 java=9120 native=31876 qjs=5144/6020 objects=40112 pss=131020 graphics=30110
```

Sizes are in KiB (the lines say KB); `-` is "not read here".

| Field | What it is |
|---|---|
| `at` | `open` (a Keliver screen is being made: on iOS before its Compose view controller, on Android as the `KeliverScreen` enters the composition), `ui` (one frame after its first composition, two display-link ticks or Choreographer callbacks: the first screen's Loading screen; a later screen's is the guest's at once), `runtime` (a QuickJS runtime was made, before any code), `code` (the bundle's code loaded), `content` (with the guest's `content` mark), `closed` (2 s after a memory cycle closed its screen, after collecting both heaps) |
| `cycle` | 0 for the screen the app shows; then each memory cycle's number |
| `qjs`, `objects` | QuickJS's heap in use / allocated, and its objects (`Zipline.quickJs.memoryUsage`, read on the Zipline thread); `-` before a runtime exists. On Android a minified `benchmark` build reads it only because R8 is told to keep `app.cash.zipline.MemoryUsage`, which QuickJS builds through JNI: the standalone host's `proguard-rules.pro` and the embedded host's consumer rules do; an app minifying with rules of its own instead needs that line too, or `qjs` reads `-` |
| `footprint`, `peak` (iOS) | the process's physical footprint (`task_info` `TASK_VM_INFO` `phys_footprint`: what Xcode's memory gauge shows and iOS's memory limit counts), and its highest so far |
| `knheap` (iOS) | the Kotlin/Native heap's live objects after a full collection; at `closed` only, and `-` there when the runtime does not report it |
| `rss` (Android) | the process's resident memory (`/proc/self/statm`), cheap enough for every point |
| `java`, `native` (Android) | the Java heap in use (at `closed`, after a collection), and the native heap in use (`Debug.getNativeHeapAllocatedSize`), which holds QuickJS's heap |
| `pss`, `graphics` (Android) | the proportional set size, what Android's memory accounting counts, and its GL and graphics share (`Debug.getMemoryInfo`); at `closed` only, since reading them walks every mapping |

- **A memory cycle** opens a second screen over the shown one, waits for its content (at
  most 15 s), closes it and samples `closed`. One runs at a time, and only once the shown
  screen has its content. A debug or Benchmark build runs one on iOS when the
  Darwin notification `<bundle id>.keliver.memory-cycle` is posted (`xcrun simctl spawn
  <udid> notifyutil -p <name>`; `xcrun devicectl device notification post --device <id>
  --name <name>` on a phone). On Android, a debug or benchmark build runs one on
  `adb shell am broadcast -a dev.keliver.debug.MEMORY_CYCLE -p <applicationId>` (only a
  sender holding `DUMP`, as adb's shell does, is heard); its screen is a full-screen dialog
  over the activity in front. Growth from one cycle's `closed` to the next is what a screen
  did not give back (on Android read `pss`); the first cycle's own growth includes one-time
  costs (images, caches).
- **The leak bound:** the reference app's CI (T4) fails when QuickJS's heap in use grew by
  more than 32 KiB from cycle 1's `closed` to cycle 2's (`memory.py --leak-kb 32`; it compares
  cycle 1 with the last of `--cycles N`, so a run of more cycles needs a larger bound). A
  screen's whole share of QuickJS's heap in the reference app is about 150 KiB (a cycle's
  `open` to `content`, and what its close frees from the second cycle on, on a Galaxy A12 and
  an iPhone 13; the first cycle's close frees more, about 250 KiB, since it is the first
  forced collection since launch), so a screen the guest keeps whole shows; every device
  measured grew 4 to 9 KiB a cycle (+9 once, in reference-app run 41430386432), and steadily
  so over eight cycles on a Galaxy A12 (`reference/inventory/m2/results-2026-11-02-a12-memory-
  cycles`). It bounds the guest's heap only: a screen the host keeps (its views, the Java or
  Kotlin heap) is not caught, nor, over T4's two cycles, a guest leak of under about 27 KiB a
  cycle above that steady growth. There is no bound on `pss` or the iOS footprint: over those
  eight cycles `pss` fell for four and then held, and the simulator's footprint grew about 1
  MiB a cycle, so either would follow the platform's caches rather than a leak.
- **Reading it:** `open` to `ui` is mostly the Compose runtime and its first draw;
  `runtime` to `code` adds the loader and the guest's code (`qjs` at `runtime` is the engine
  before any code; `code` minus it is the guest's code and start-up); `code` to `content` is
  the screen (`qjs` for its guest side). A host that starts before its first screen (the
  Android host always does, M3) logs `runtime` and `code` before `open`. A guest mark named
  `memory` or `frames` is ignored: it would read as one of these lines.
- **What it cannot split:** the steps overlap (the lookup and the code load run while
  Compose draws), so differences between points are approximate; only `qjs` is exact.
  Skia, Metal and GL memory is not apart from Compose's, nor the host's widgets from
  Compose. The simulator is a macOS process with no memory limit and other graphics memory,
  and the emulator's graphics are the host machine's: numbers that matter are a phone's. On
  iOS, `closed` collects the Kotlin heap and lets the main thread release what that freed
  before it measures, but pages that collection frees can still be returned after the read,
  so even `closed`'s own footprint is approximate (its `knheap`, from the collection itself,
  is exact); on Android, `closed` collects QuickJS's heap, then the Java heap with its
  finalizers, and then reads `pss`. If the screen's composition is let go later still, its
  guest objects count there (compare `objects` at `closed` with `content`). A cycle whose
  screen did not close says so in the log. A launch whose code loads twice (a fall-back to
  the cached bundle, an update applied) logs `runtime` and `code` twice in cycle 0, so read
  the profile of a plain launch.
- **Output:** the same as the frame profile's: the console (iOS) or logcat (Android), and
  `timing.log`; not `onTrace`.
- **Overhead:** at each point one `task_info` call (iOS) or a read of `statm` and the two
  heaps' counters (Android), and one QuickJS read on the Zipline thread; collections and
  Android's `Debug.getMemoryInfo` only at `closed`. The read at `code` walks QuickJS's heap
  on the Zipline thread before the screen's code runs, so the timing marks of the same
  launch (`first-frame`, `content`) include it; Android registers the cycle's receiver only
  after the first content, off start-up. A store build compiles none of it
  (`src/notiming/`); only the listener's `ziplineCreated` override, doing nothing, remains.

**Baseline profiles** (Android; from library 0.5.0). A baseline profile lists code that Android
compiles ahead of time when an app is installed from Play, so a cold start does not run that code
in the interpreter while the JIT catches up. There are two, one on by default and one off:

- **The host library's profile: on.** `keliver-treehouse-host`'s AAR carries 15 rules (its own
  file, `src/androidMain/baseline-prof.txt`) for the code a cold start runs to load the guest and
  apply its first batch: Keliver's treehouse, protocol and widget packages, Zipline and the
  kotlinx.serialization packages the decoding uses. AGP merges any AAR's profile into the app's.
  *Buys*, measured on a slow phone (the A12 of docs/THREE_WAY_BENCHMARK.md, "NF4: composed to
  drawn on a cold start", series Y, 16 launches per build): the cold start to the first frame with data
  2,921.5 → 2,566.5 ms (**−355 ms**), of which 212 ms before the guest's request (the code loads
  sooner) and 141.5 ms between the guest's first composition and that frame (365 → 223.5 ms).
  *Costs*: about **+1.72 MB** of compiled code (`base.odex`) and **+0.23 MB** of app image
  (`base.art`) per install, and about a second more for the install's compile (8.3–9.1 s → 9.2–9.3
  s on that phone). It applies to the first launches after a Play install or update; a sideloaded
  build gets it from `androidx.profileinstaller` (the template should have it through Compose; that
  was not checked in a template-built app), and an install that has run a while gets the same from
  Android's own profile of it.
  **Opting out**: `keliver.hostBaselineProfile=false` in the production host's
  `gradle.properties` (new hosts scaffolded by tools 0.3.19 or later; for an older host, or an app
  that embeds the host library, add the same lines to the APP module's `build.gradle`):
  ```groovy
  android.buildTypes.configureEach { bt ->
    // AGP's own switch (incubating): the AAR that carries the profile is the
    // Android module Gradle resolves keliver-treehouse-host to.
    bt.optimization.baselineProfile { it.ignoreFrom.add('dev.keliver:keliver-treehouse-host-android') }
  }
  ```
  It needs **AGP 8.2 or later** (the first with `optimization { baselineProfile }` in its DSL; on
  8.0 and 8.1 the build fails at configuration). A scaffolded host uses its line's AGP (8.12.0 on 0.4, 9.3.3 on 0.5). It must be set
  in the app module: a library module's setting does not reach the app's merge. It names Maven
  modules only, so it has no effect on a project dependency (an in-repo build of Keliver). Naming
  `dev.keliver:keliver-treehouse-host` instead matches nothing: AGP logs a warning and the rules
  stay. Checked on a host scaffolded by `keliver-new-production-host.sh` (AGP 8.12.0, the template's
  lines as written, the root `keliver-treehouse-host` dependency, the host library from this
  repository's local Maven build): its release build's merged profile held the 15 rules by default
  and none with the property false. Also checked on AGP 9.3.1, in an app depending on the `-android`
  module directly. CI's production-host selftest builds the scaffolded host with the property false
  on each pull request that changes the template; it takes the host library from Maven Central,
  whose releases before 0.5.0 carry no profile, so until then it shows only that the opt-out
  configures and merges on the template's AGP.
- **A profile for the schema's generated host code: off.** The rules above do not cover the code
  the schema generators write for your schema: the host protocol (its protocol nodes and modifier
  implementations) and the widget and modifier interfaces, of your schema and of each schema it
  depends on. On the phone above, a broad profile that also covered the generated code of the
  benchmark's schema took another 42 ms off between the first composition and the data frame,
  mostly in applying the batch (20 → 7 ms) and drawing (104.5 → 84.5 ms); that part was not
  measured on its own. For the core Compose group (all of `dev.keliver.compose`, in the three-way
  sample, which is not minified) such rules took 85 ms off the first launches after an install
  on that phone (the frame with data at 1,917 → 1,832 ms, medians of 8 launches each), and
  nothing once Android had made its own profile; they cost 8.5 MB of compiled code and 1 MB of
  app image (measured on an emulator). That is why it is off. To add it, apply
  `dev.keliver.generator.host-baseline-profile` to the
  Android module that ships the app (or to an Android library it depends on: its AAR then carries
  the rules) and name the schema:
  ```kotlin
  plugins { id("dev.keliver.generator.host-baseline-profile") version "<keliver version>" }
  keliverHostBaselineProfile {
    source = project(":schema")          // as for the generator plugins
    type = "com.example.schema.MySchema"
  }
  ```
  It writes `build/generated/redwood/hostBaselineProfile/keliver-<schema>-host-baseline-prof.txt`
  (method and startup-class rules for `<schema package>.protocol.host` and below,
  `<package>.widget` and `<package>.modifier` of the schema and each dependency; for a generated group, also its
  `<package>.composeui` renderers and the value codecs, `dev.keliver.compose.ui` and `dev.keliver.compose.wire`) into every
  variant's `baselineProfiles` sources. It is a plugin on the Android module, not an option of the
  generator plugins, because the generated host code usually lives in a JVM module and AGP takes a
  library's profile only from an AAR. Your own widget implementations (hand-written, in your
  packages) are not covered: list them in the app's `src/main/baseline-prof.txt`, or generate a
  profile with the AndroidX Baseline Profile plugin. Its cost scales with the schema; for Keliver's
  material schema (with layout and lazy layout) it is 14 rules, which in a minified build of the
  generic device host matched the 135 protocol classes R8 kept. Its size on a phone was not
  measured.

  **R8 and repackaging** (checked on AGP 9.3.1 only, in one build). Both profiles are package
  rules. AGP 9.3.1 expands them against the app's classes before R8 runs and hands R8 the expanded
  list, which R8 rewrites to the names it gives the classes. So the rules survived renaming and
  `-repackageclasses` there: in one build of the generic device host (project dependencies, a
  variant made non-debuggable) minified with `-repackageclasses ''`, all 135 generated protocol
  classes R8 kept moved to the root package and every one was still listed in the profile under its
  new name. For the host's own packages 108 of 112 were listed; the other 4 had been removed or
  merged by R8 (not checked class by class). What AGP 8.x does here was not checked. No keep rule
  was needed for the profile. A debuggable build skips the profile altogether.

### The cached first frame (NF5 (A); the 0.5 line, off as shipped)

From the 0.5 line the host carries the cached first frame ([`SHOW_BEFORE_COMPUTE.md`](SHOW_BEFORE_COMPUTE.md) is the design): a screen
whose guest marks it with `Modifier.cachedFrame(…)` is drawn on a cold start from a stored recording of its last first frame while the
guest's code loads, and the guest's own tree replaces it at the marker's `ready`. **It is off as shipped**, because the owner reads the
A6 gates (A-1 to A-8) before it is on by default. **What an app author writes:** nothing for the host (the scaffolded host installs the
store and wiring itself, once the switch below is on), `session(id)` in the app's own sign-in code when the app has accounts (below),
and, per screen and only for the screens that want it, `Modifier.cachedFrame(…)` in the Compose code. Nothing else of the app's code
changes, and a screen without the modifier is drawn exactly as before.

**The one off switch** is `HostFeatures.cachedFrames` in `HostFeatures.kt` (`false`). Off, the host declares no
`keliver.cachedFrame@1` (a guest then writes no markers, as before), creates no store and no recorder, and draws exactly the live content.
On, it declares that feature and, when the app has installed the cached frame (`KeliverCachedFrames.install(...)`), wraps the content
on show (never an update's hidden content) in `FrameHandOff` and `CachedFrameContent`, records the next start's frame, and draws a
stored frame only as the start table allows (2.8: `cache-first` and `parallel` draw it at once if its identity is the cached release's,
and under `parallel` it goes the moment the lookup names another release (decision 8, option (c)); `network-first` draws it only after the
lookup names the frame's own manifest). Its rules are the generated root's `KeliverComposeFrameRules` (core, coil, values, icons-core
and the pickers and overlays groups the root includes; a group the host did not ship never sends its tags, and a frame that names an
unknown tag is discarded, never drawn).

**The host installs it itself** (once per process, in `KeliverHost.run` on Android and the start's setup on iOS; a no-op while the switch is
off): the platform's store (`androidFrameStore`: no-backup storage; `iosFrameStore`: Caches, excluded from backup), the cache name, the key of a
frame for a release (the engine, the line's widget version, a digest of the generated frame rules as the schema hash, the screen's route, the
device's configuration and an empty variant: 5.1) and the cached release's recorded identity (the last-good record, H0). **The key's
configuration includes the dark-mode setting** (`KeliverPlatformFrames.kt`, design 5.1): the host's theme follows it (MS4-14b), so a
frame recorded in light mode is never drawn in dark mode. The store opens as `LINE_FRAME_ACCOUNTS` says (`KeliverLine.kt`; `FrameAccounts.HOST`
as shipped; an app with no accounts changes it to `NONE`, one line, and then calls nothing). **Under `HOST` the store refuses every read and
write until your code calls `keliver.session(id)`** (Android `KeliverHost.session`, iOS `Keliver.shared.session(id:)`; null: signed out) at
every start and on every sign-in, sign-out and change of user: an app that never calls it gets no frames (fail closed). It **replaces
`discardPrefetched()`**, which stays, deprecated, for hosts scaffolded from a checkout after tools 0.3.18 (no published release has it): a
change of account drops the prefetched responses as that call did
and deletes every frame of another session before it returns; the first call of a process drops the prefetched responses too, and
`discardPrefetched()` never opens the frame store. A process's first `session` call also deletes any frame file of another session that is left
(a process killed between a write and its deletion). `GUEST` (the guest's own login) opens from the session recorded at the last start, but this
host does not yet take the guest's own report, so it does not declare `keliver.frameScope@1`: use `HOST` or `NONE`.

**The rule for a change of user.** Restore your sign-in state and call `session(id)` before `start()`; call it again on every sign-in,
sign-out and change of user. When the user changes after the guest has started in this process (and also when the first `session(id)` call
of a process comes after `start()`, because the host cannot know whose guest is running), **nothing is recorded from any screen and nothing is
shown from a saved frame until the guest starts again**: the next process start, or a `start()` that makes a new guest (after "no bundle").
The guest's own memory may still hold the old user's data, so no screen of it is trusted, not even one opened or rotated after the change.
The same user again, and a first call before `start()`, change nothing. A frame on screen at the change goes at once. So after an in-app
sign-out or account switch the next cold start has no saved frame for the new user; one later start records it. Clearing the old user's data
from the guest's own state stays your app's job, as before: the rule keeps frames, not live screens, apart.
The switched-off flag is one per process, which is right because a process has one host: a second one is refused, whatever its key
("One host, one key", below).

**What the start does with it** (the 0.5 line's edits to the shared host files, `src/line-0.5/patches/*.edits`, which the scaffolders apply
before substituting placeholders, so the 0.4 line's output stays byte for byte):
- *The start table decides.* `KeliverHost.start` clears the last start's state; after `chooseStart` the host hands the table `StartChoice.mode`
  and whether crash rollback has a say (`rollbackWhy`): a start that crash rollback decides **never shows a frame**, whatever its mode. The
  lookup's answer follows (`SHOW_CACHED` is confirmed, `LOAD_NAMED` names the release's sha256, a failure is failed), always before the held
  app shows. The frame is the cached release's own: its key is filed from the last-good record, and `parallel`/`cache-first` draw it only
  while its identity equals that record's; `network-first` draws it only after the lookup names the frame's own manifest.
- *Drawn before `Running`.* Under `parallel` the host's state is `Loading` while the lookup runs, and `KeliverScreen`/`Keliver.viewController`'s
  loading branch draws the frame there (`KeliverLoadingFrame`) instead of "Loading…": the frame is dead (no touch, no focus; a screen
  reader gets one label for it, the app's `keliver_loading` string, which the loading screen shows too: translate it in your own
  `res/values-<language>` on Android and `Localizable.strings` on iOS; a focus or keyboard command made under the frame runs when
  the content shows, as does one made by a new release composed hidden during an update swap),
  leaves for today's loading screen at its 5 s limit (counted once across both screens) and when the lookup names another release, and the
  running app's screen then draws it again only if it has not left (`cache-first` and a named `network-first` lookup are `Running` already and
  draw it in the running app's screen).
- *Released at `codeLoadSuccess`.* The app that shows reports what it loaded: from a network load the sha256 of the manifest bytes Zipline
  verified with the manifest's own sequence and module digest; from a cache load (which reports no URL) the record's sha256 with this
  manifest's own sequence and digest, so a record that does not match what the cache really loaded makes the identities differ. The live
  content records under that identity (never the cached one's) and a different release than the frame's ends the frame at once
  (`ReleaseMismatch`). `codeLoadFailed` and an uncaught guest exception end it (`GuestStopped`).
- *A failure at any step is today's start.* Each of these calls is guarded: a failure in one (a record the app cannot read, a frame the store
  cannot decode, an install that throws) clears the start's mode, so no frame is drawn and the live content is exactly what it was, and says
  `failed:<step>` in the debug log. A frame that cannot be drawn is discarded; a screen is never blank or wrong because of it.
- *Not wired.* The key's variant (a guest-held theme or language) is empty; the key has no window insets (the screen's size is in it); the
  guest's own session report (`keliver.frameScope@1`); `contentVisible` follows the host's shown-screen count, not the activity's lifecycle.

**What `Shell` does not hide (I2).** A frame's level is the guest's choice per screen: `Whole` keeps everything the screen showed, `Shell` keeps
the structure with the texts replaced by placeholders of the same line count (an allowlist: only `cached()` texts survive). **`Shell` removes
strings; the structure and every non-text value remain**: which nodes exist and how many, numbers, booleans, colours and style tokens. Where
those are sensitive (a balance's bar length, a flag that says an account is overdue), mark the subtree `notCached()` or do not cache the
screen. The generated review list (`KeliverComposeFrameRules.review.txt`) names every property whose value a frame keeps; reading it is how
you decide. A frame is deleted when the session changes, when the app's build changes, when the release differs, at its `maxAge` (24 h at most,
whatever the guest asks), and with `KeliverCachedFrames.clear(route)` for data your native screens change. Frames live in the app's
no-backup storage, are never logged, and never leave the device.

**Which start screens can be saved.** The host saves a screen's first frame only when everything on it is something the frame can draw again
without your code. What stops a screen: a **dialog, bottom sheet, menu, tooltip or picker**, and the **search bars** (`SearchBar`,
`DockedSearchBar`: windows or live input, never saved); **your own component** (a `@KeliverAppComponent` such as a `StyledText`: its widget is
not `@Replayable` in your schema, so the whole screen is refused); a **list, grid or pager that is not at its top** or whose position the host
cannot read yet (every grid and pager today); a widget that holds a host handle (a top bar with `scrollBehavior`, a drawer, pull-to-refresh);
and any **tap, TalkBack action or typing before the screen's `ready`**. A plain **text field** is saved EMPTY (a typed or pre-filled text is
never stored): the frame draws the field with its label and no text, so a field that starts with text jumps at the swap. A refused screen is
not an error: it draws live as before, and the next start looks the same as it does today. **How to see it:** in a Debug build the host logs one
line per start, `cachedFrame: skipped:notReplayable:widget:<tag> (<Name>, not @Replayable)`, naming the first widget the recorder met that it
cannot draw (`<Name>` is the widget or your component's name, as you wrote it; a component added to the app **after the host was scaffolded**
shows only its tag); `cachedFrame: skipped:sessionChanged` means the user changed under this guest
(the rule above), and `cachedFrame: written:<bytes>` means the frame was saved, and
`cachedFrame: hit`, then `shown`, on the next start means it was put on screen (committed, just before the draw), before the live screen's first frame (not necessarily before the code loaded). A release build logs nothing. The reference app's
own start, the stock list, is refused for its `StyledText` (the row C3 in `reference/inventory/EXPECTATIONS.md`); its `StockSummary` screen
(plain `Text`, `Column`, `Spacer`) is saved (C1, C2).

### What a screen saves: a rotation and a process death (the 0.5 line's hosts)

What a guest keeps in `rememberSaveable`, and the back stack of `rememberKeliverNavController`, live as long as they do in a native
Compose screen: they survive a rotation (and every other recreation of the activity) and the system killing the app in the background,
and they are gone when the person swipes the app away or finishes the activity. Neither the app nor the host writes anything for it:
`TreehouseContent` puts the guest's state into the activity's own saved state. Nothing is written to a file of Keliver's.

**Whose state it is.** The state goes back only to the release that wrote it (the same `keliver.sequence` and the same modules), and
only to the person and the route it was saved for: the 0.5 host reads the person from `session(id)`. Anything else starts clean: an update
that arrived in between, somebody else signed in. **Call `session(id)` before every `start()`** (as the cached first frame asks too) **and
before `recreate()`** when you replace the activity at a change of person.

While an update swaps in, two releases run for a moment. The one on show is saved; the one loading beneath it is not, until it is on show.

A guest that runs while the person changes, on show or loading beneath an update swap, may still hold the data of the person before, so
nothing of it is saved from then on; the screens opened after the change save as usual. Two calls under a running guest count as such a change: one that replaces a person who was
signed in, and **the first call of the process, whatever it says**, because until then the host does not know whose the guest is (your app
may have restored a sign-in without telling it). From signed out (`session(null)`) to signed in is no change: what was typed before is the
same person's.

Every order, for a screen on which A typed something (`SavedStateTest.whoSeesWhatWasTyped` runs them). "Recreated" is a rotation or any
other recreation of the activity; "killed" is a process death, after which the app is opened from the recents:

| What happened, in order | Who sees what was typed |
|---|---|
| `session(A)`, `start()`, typed; recreated, or killed and then `session(A)`, `start()` | A |
| … killed, then `session(B)` or `session(null)`, `start()` | nobody: the screen starts clean |
| … killed, then `start()` with no call before it | nobody, A neither |
| `session(A)`, `start()`, typed; `session(B)`, or `session(null)`, or first the one and then the other; recreated or killed | nobody. What B types on the new screen is saved for B |
| the same, but A signs in again: `session(null)`, `session(A)` | nobody, A neither |
| `session(null)`, `start()`, typed, `session(A)`; recreated, or killed and then `session(A)`, `start()` | A: typed before signing in, by the same person |
| … and `session(B)` after `session(A)` | nobody |
| `start()`, typed, and only then the first call (`null`, A or B) and any others; recreated or killed | nobody, A neither: call before `start()` |
| `start()`, typed, no call ever; recreated, or killed and then `start()` | whoever opens the app: it has one owner. An app with accounts must call |
| … killed, then `session(…)` with anybody or `null`, `start()` | nobody |
| `session(A)`, `start()`, typed, **recreated first and `session(B)` after** | **B, on the screen already open**, until your app clears it; the next recreation or process death keeps nothing |
| `start()`, typed, no call, killed; then **`start()` first and `session(B)` after** | **B, on the screen already open**, the same |

The last two rows are screens on show when the person changes. The host does not close them: clearing them is your app's job, as in a
native app, and calling in the order above avoids both.

**A host of your own** provides the same through `LocalGuestStateOwner` around its `TreehouseContent`, and, if one activity can show more
than one content, `LocalGuestStateKey` with a text that is the same for the same screen after a recreation: without it the contents find
their state by their order. The scaffolded host does both.

**What is not saved, and how you learn of it** (`adb logcat -s KeliverHost`; your own host overrides `EventListener.guestStateNotSaved` and
`guestStateNotRestored`):

- A class of the app's own with no `Saver` (Compose on Android refuses it too, unless it is `Parcelable` or `Serializable`). Write
  Compose's own `Saver`: `rememberSaveable(stateSaver = listSaver({ listOf(it.from) }, { Filter(it[0]) })) { mutableStateOf(Filter(1)) }`.
  Every other value on the screen is saved. The guest's log says so once for each type as the screen first appears, with the line to
  write, and the host's log again at a save. Both name the type (`Filter`), never a value.
- An **enum** comes back with no `Saver`, alone or in a list, set, map or `Pair`, as on Android: `dev.keliver.compose-manifest`, which every
  guest applies, compiles the module with a small compiler plugin that registers its enum classes, private ones too, and those of other
  modules that it names. Two cases still need a `Saver`, and the same log says so: an enum of another module of yours that the
  bundle's module never names (or apply the plugin to that module, which then also needs `keliver-treehouse-guest` among its
  dependencies: without it nothing is registered), and an app on another Kotlin release than Keliver's 2.4.x (the build warns).
  A test on the JVM does not show the first case: there every enum comes back, also one that the device loses.
  **To build the guest without this step**, set `keliver.savedEnums=false` in the build's `gradle.properties` (or
  `-Pkeliver.savedEnums=false`): every enum then needs a `Saver`, and the log says so. Do it if the guest's Kotlin compile fails in
  the compiler itself after a Kotlin update; the build warns when your Kotlin is newer than the one Keliver is built for. When the step
  itself fails, the compiler warns and builds the guest without it; with `allWarningsAsErrors` (`-Werror`) that warning, too, fails the build.
- A stack whose routes are not `@Serializable` (Navigation needs the same): it starts at its start route. The guest's log says so.
- More than **128 KB** of one content: nothing of it is saved. Android passes an activity's whole saved state through a buffer of 1 MB
  that the process shares (half of it for this call) and ends the process when it does not fit; Google advises 50 KB. Save the id that
  finds a thing again, not the thing.
- More than **256 KB** of all contents of an activity together: the largest is dropped, then the next, until the rest fits.
  This counts the contents on show at the save, not the states your own native `NavHost` or tabs already hold for guest screens the person
  has left: several large ones can still pass Android's limit together and end the process.
- What an app's own **`rememberSaveableStateHolder` holds inside a prepared screen** (`KeliverNavPrepare`, opt-in): lost at a rotation and at a
  process death, because the screen comes back at another place in the composition. The screen's other `rememberSaveable` values, and a
  `KeliverNavHost` inside it, come back; so does everything in a screen that is not prepared. The guest's log says so once.
- A guest in the middle of something long. It is asked as the activity pauses, without waiting, and again as it stops; only then does
  the main thread wait, for at most **200 ms** for all contents together. If the second answer does not come in time, the one from
  the pause is saved, so what changed between the pause and the stop is lost; if neither came, nothing is saved. An answer that comes later is not used.
  Leaving a guest screen in a native `NavHost` or tab that keeps its state waits in the same way: up to 200 ms for each such screen, on the
  main thread, with no answer from a pause to fall back on.
- A state that was given back to a guest whose **first composition has run for more than 2 seconds** and has not ended when the app saves
  again (a rotation, or the app left at that moment). The state may be what keeps the guest busy, and saved again it would do so at every
  start; so nothing is saved, and the next start is clean. Within the 2 seconds the state is saved again as it was, so two quick rotations
  lose nothing. So is a state that no guest was given yet, because the code is still loading.
- What a widget of the host keeps for itself in `rememberSaveable`. The guest's state is what counts, and it draws the widget again.
- A state whose guest then does not load. The state is taken as the host starts, before the code has loaded; when the load fails and there is
  no cached release to fall back on, the person sees "not loaded", and **Try again starts clean**, on the same release too. Nothing logs it.

"Not saved" is logged in every build, with sizes and types only; why a state was not restored is logged in a debug build. A guest built
before 0.5.0 saves nothing. Content composed hidden (the app loaded beneath the one on show before an update swap) neither takes nor saves state, and
an update that is swapped in starts clean.

**iOS.** Compose Multiplatform does not keep `rememberSaveable` when iOS ends the app, and a rotation does not recreate anything there:
the same here. A screen starts clean after a process death, as a native Compose Multiplatform screen does. Where a save does happen, the
iOS host logs what was not saved as Android's does.

To see it on a phone or emulator: open a screen, type something, put the app in the background, `adb shell am kill <package>`, and open it again from the
recents.

### Edge to edge (the 0.5 line's hosts)

A host scaffolded for Keliver **0.5** is edge to edge, as Android Studio's own Compose template is: Android calls `enableEdgeToEdge()`
and sets `android:windowSoftInputMode="adjustResize"` (without them the keyboard's inset is zero before Android 15), and neither host
pads the root. A screen keeps clear of the bars and the keyboard as a Compose screen does: a `Scaffold`'s `innerPadding`,
`statusBarsPadding()`, `imePadding()`, `windowInsetsPadding(…)`. The host's own screens (loading, unavailable, try again) keep clear of
the bars. The 0.4 line's hosts are unchanged: they pad the root.

**One switch brings the padded root back** for an app whose screens do not handle insets (every inset MODIFIER then reads zero below
it, because the root consumed them):

- Android: `keliver.padRoot=true` in `host-android/gradle.properties`.
- iOS: `const val PAD_ROOT: Boolean = true` in `host-ios/src/iosMain/kotlin/<package>/HostConfig.kt`.

**`asPaddingValues()` is NOT zero under the switch.** As in Compose, it ignores consumption, so a screen that writes
`contentPadding = WindowInsets.navigationBars.asPaddingValues()` under a padded root is padded twice (a native app whose root
already pads is too). Such a screen either drops the switch, or uses `windowInsetsPadding(…)`, which sees what the root consumed.

**Moving an existing app from a 0.4 host to a 0.5 host:** either give its screens insets (`Modifier.safeDrawingPadding()` on the
screen's root, or a `Scaffold`), or set the switch. A `Scaffold` pads its content but does not CONSUME what it pads, so the usual
lines, when the screen also has a keyboard, are
`Modifier.padding(innerPadding).consumeWindowInsets(innerPadding).imePadding()`
(without `imePadding()` the keyboard covers the content; the 0.4 root padded for it). Without either, the screen's top and bottom sit under the system bars. An embedded module follows its app's own
activity: the app decides whether it is edge to edge.

**The guest's database, in the same move.** It is no longer in the phone's backup, nor copied to a new phone: somebody who changes phones
starts without it, unless the app opts in with `keliver.backupGuestDatabase=true` (Android) or `BACKUP_GUEST_DATABASE = true` (iOS;
["Backups"](#4-embedding-the-host-in-an-existing-app)). The 0.5 host moves the database it finds to the new place at its first start, so an **older
version of the app installed over it starts with an empty database**; what that version writes is kept when the newer one returns, but not read.
An app that is killed during the move, or a phone too full for it, loses nothing: the database is used where it is, whole, until it has moved.
On Android, when several hosts or processes of the app start at once, one moves it and the others wait up to 4 seconds for that (a lock on
the empty file `portal-app.db.lock` in `noBackupFilesDir/keliver`). One that waited longer, or could not lock at all, uses the database where
it is, and it moves at a later start; it does not move while a process that waited too long still has it open.
An app that bound its own `"storage"` service has one thing to do: ["Storage for guests"](#storage-for-guests-the-05-lines-hosts).

**The keyboard on iOS.** The iOS host uses `ComposeUIViewController`'s default `onFocusBehavior`, `FocusableAboveKeyboard`, which moves
the whole scene up by what the keyboard covers of the focused field. It does not add to a screen's own `imePadding()`. Checked on an
iPhone 13 (2026-12-27, release build), with a line of text at the top and a `TextField` at the bottom:

| Screen | After a tap on the field |
|---|---|
| `Column(Modifier.fillMaxSize().safeDrawingPadding())` | the field sits directly on the keyboard, the top line stays where it was |
| the same without room for the keyboard (`statusBarsPadding()` only) | the scene moves up: the field sits directly on the keyboard, the top line leaves the screen |

On Android the second screen's field is covered. For the same on iOS, add `onFocusBehavior = OnFocusBehavior.DoNothing` to the `configure`
block of `ComposeUIViewController`: in `KeliverSystemBars.kt` (`keliverScreenController`), where you keep the line `delegate = bars` (the
status bar's icons need it), or in `MainViewController.kt` in a host without that file.

### The system bars' icons

The 0.5 line's hosts from tools 0.3.20. The clock, the battery and the navigation buttons are dark on a light page and light on a dark one,
**without any code in the screen**:

1. What the screen on show asks for with `SystemBarIcons` (below).
2. Else what is readable on the background of the guest's outermost `MaterialTheme`, not what the phone's setting says: a light page on a phone in
   dark mode gets dark icons. This works for a bundle that is already published.
3. Else, while a bundle loads and for a guest without a theme, what is readable on [the host's look](#the-hosts-look).

1 and 2 need the libraries 0.5.1 in the host. A host scaffolded for an app on 0.5.0 has 3 only.

A screen whose top is not its theme's background says so itself, as a native screen does with `isAppearanceLightStatusBars`:

```kotlin
import dev.keliver.compose.extras.SystemBarIcons

@OptIn(KeliverExperimentalApi::class)
@Composable
fun Cover() {
  SystemBarIcons(darkStatusBarIcons = false) // a dark header in a light theme
  // …
}
```

- It holds while the screen is on show, and stops when the screen goes or another covers it. Null, the default of each bar, leaves that
  bar to the rules above.
- During a screen change from a screen that asks to one that does not, the first one's icons stay until it is no longer seen.
- Colours that are written into a screen, without a `MaterialTheme`, are not seen: such a screen needs the call. So does one whose theme
  has a see-through background.
- On a host of 0.5.0 the call does nothing, and the guest's log says so once. It never makes a host skip a bundle.
- iOS has no icons in a navigation bar of the system, so `darkNavigationBarIcons` does nothing there.

**In an app that embeds Keliver.** Only a Keliver screen that lies under a bar has a say in its icons: one below your own toolbar has none. When
the screen goes, the icons are as your app had them before. On Android, Keliver cannot tell everything that happens meanwhile: if your app sets
the value Keliver has just set, or handles a change of the dark setting without a new activity, the icons from before still come back. An app
that sets the icons itself while a Keliver screen is on show turns Keliver's off:

```kotlin
KeliverConfig.fromBuild(context, systemBarIcons = false)
```

```swift
Keliver.shared.systemBarIcons = false
```

On iOS, UIKit asks the front view controller (`preferredStatusBarStyle`), and a tab bar or navigation controller passes that on to the
Keliver screen. SwiftUI, and a container of yours that does not implement `childForStatusBarStyle`, do not pass it on. For them the host opens a
clear window that takes no touches over yours, only while the screen needs other icons than the phone's setting gives. It opens none in an
app whose root view controller limits which ways the phone may turn, because that window would lift the limit: there, pass the question
on yourself. An app with `UIViewControllerBasedStatusBarAppearance` set to `NO` in its `Info.plist` keeps its own icons.

The rules have unit tests (`KeliverPageTest.kt`, `SystemBarsIosTest.kt`). What the bars show has not yet been looked at on a phone.

### The host's look

What a person sees before the first screen, and behind it: the host's background, its loading and unavailable screens, and on Android the
window from the tap on the icon. The host cannot know the guest's theme before it has loaded, so the default follows the phone. **If your
first screen does not follow the phone's light or dark setting, say which one it is**, and nothing flashes:

- Android: `keliver.look=` in `host-android/gradle.properties`, or `KeliverConfig.fromBuild(context, look = "light")`. In an embedded
  module the window is your app's: its theme is yours to set. The window of the standalone host follows the property, not the argument.
- iOS: `const val HOST_LOOK: String = ""` in `HostConfig.kt`. The launch screen before it is your app's storyboard or `Info.plist`.

| Value | The host draws |
|---|---|
| empty or `system` | light or dark, by the phone's setting |
| `light`, `dark` | that one, always |
| `#RRGGBB` | that background, with text and icons that are readable on it. On Android the window before the first frame is the plain light or dark one |

Another value fails the build. A guest's `isSystemInDarkTheme()` stays the phone's. When a guest's theme is known (with the
libraries 0.5.1), its background is behind the screen, and plain text without a colour of its own is readable on it. Loading and unavailable screens of your own (`KeliverScreen`'s slots) get the look's colours from `MaterialTheme`.

### Hardening the connection to the bundle server

The 0.5 line's hosts, standalone and embedded. A bundle is safe on any connection: its manifest is held to your signing key, and each
file to the manifest. An app that wants more of the connection itself sets `bundleHttp`, once, before the host starts:

```kotlin
// Android: with the rest of the host's configuration
KeliverConfig.fromBuild(
  context,
  bundleHttp = KeliverBundleHttp(
    publicKeyPins = listOf("sha256/<the key in use>", "sha256/<the key that comes next>"),
    clientCertificate = null, // an X509KeyManager, for a server that asks for your app's certificate
    headers = { mapOf("X-Gateway-Token" to token()) }, // null: none
  ),
)
```

```swift
// iOS: before the first screen, or Keliver.shared.start(). Swift passes all three, nil for what you do not use
Keliver.shared.bundleHttp = KeliverBundleHttp(
  publicKeyPins: ["sha256/<the key in use>", "sha256/<the key that comes next>"],
  clientCertificate: nil, // URLCredential(identity:certificates:persistence:)
  headers: { done in done(["X-Gateway-Token": token]) }
)
```

It covers the index, the manifests, the modules and a debug build's live updates. It does not cover guests' HostHttp requests (they have
`httpClient` on Android and `requestHeaders` on iOS, §4), images, or the host's reports.

| Setting | What it does |
|---|---|
| `publicKeyPins` | The server's certificates (its own, or an authority's above it) must hold one of these keys. The phone's own trust is still asked for first. A pin is `sha256/` and the base64 of the SHA-256 of the certificate's public key, the same text on both platforms: `openssl x509 -in server.pem -pubkey -noout \| openssl pkey -pubin -outform der \| openssl dgst -sha256 -binary \| base64`. Give at least **two different** keys, the one in use and the one that replaces it, kept somewhere else: with one, no installed app gets a bundle after that key changes, so one alone is refused when the setting is made (an exception on Android, the end of the process on iOS), and so is text that is not a pin |
| `clientCertificate` | Your app's certificate and key, shown to a server that asks for one |
| `headers` | Headers for a gateway in front of the server. Asked for before each request: on a thread of its own on Android, perhaps several at once, and on the main thread on iOS. When there is no answer within 5 s, null, an exception (Android), a header the host sets itself (`Host`, `Range`, `Accept-Encoding`, …) or a value that is not printable ASCII, that request is not sent. The host never logs or reports a value |

What the setting cannot do: turn off the signature, the floor, the limits on size and time, or the rules for addresses. With it set, two
things get stricter, so that your headers and your certificate go to your bundle server only: **no redirect is followed**, and a file
on another origin than the bundle server's is not fetched.

When a check fails, the server counts as **not reached**: the stored release starts, as without a network, and with none stored the
person sees "No bundle". The report says why: a failed pin has the reason `pin-mismatch` (also for a stored release that started because
of it, with `loaded`), headers that were not there have `config`. The next lookup tries again.

Worth knowing:
- Pins and certificates need TLS. With an `http://` server (debug builds only) they are not checked, and the log says so. A debug build
  pointed at another server (the debug link) holds that one to the same pins.
- Set it before the start. Once the host has started, iOS logs a line and what was already asked for went without it.
- Pinning protects against a certificate from an authority the phone trusts but you do not. It also means that a server moved to a key you
  did not pin sends nothing to installed apps until they are updated from the store. Watch for `pin-mismatch` in the reports.
- Android's own `<pin-set>` in a network security configuration works too, for the whole app; its failures are reported as an ordinary
  network failure.

### Hiding the content outside the app

The 0.5 line's hosts, standalone and embedded. One setting, off by default:

```kotlin
// Android: with the rest of the host's configuration
KeliverConfig.fromBuild(context, hideContent = true)
```

```swift
// iOS: before the first screen
Keliver.shared.hideContent = true
```

| | Android | iOS |
|---|---|---|
| The picture in the recents list, or the app switcher | empty | a plain cover in the system's background colour |
| Screenshots and screen recordings | the system refuses a screenshot, and a recording shows black | **not stopped**: iOS has no switch for it |
| How | `FLAG_SECURE` on the window of the activity that shows a Keliver screen; the dialogs, sheets and menus a screen opens take it over | a view over the window that shows a Keliver screen, from the moment the app stops being active until it is active again |

- It lasts as long as a Keliver screen is on show there. Your app's own screens stay yours: an activity you made secure yourself, before the
  Keliver screen was on it, stays secure, and a window without a Keliver screen is never covered.
- On iOS the cover also shows while a system prompt (Face ID, a permission) or the Control Centre is in front of the app.
- On Android a dialog, sheet or menu takes the setting when it opens or is next updated. One that is already open when you change the
  setting keeps the old one until then: set it before the screen opens one.
- A Keliver screen in a dialog window of your own (Android's `DialogFragment`) needs the flag from you: the host sets it on the activity.
- `KeliverHost.hideContent` (Android) and `Keliver.shared.hideContent` (iOS) can be changed at any time, on the main thread. For some screens
  only, let the screen say so through a bridge of yours: [the recipe](BRIDGES_HOWTO.md#hide-the-content-of-some-screens-only).

The rules have unit tests on both platforms (`HideContentTest.kt`, `HideContentIosTest.kt`). What the recents list and the app switcher
show has not yet been looked at on a phone.

### What HostHttp carries

A guest's request travels to the host as one `HttpRequest` and the answer comes back as one `HttpResponse`. What a host can carry has a
**level**, declared as a host feature:

| Level | Declared as | What it adds | Hosts |
|---|---|---|---|
| 1 | nothing (every host) | method, path, one value per query name and header, a text body, a text answer | all |
| 2 | `keliver.hostHttp@2` | a body in bytes, an answer in bytes, a query name or a header that comes more than once, each `Set-Cookie` of an answer | the 0.5 line |
| 3 | `keliver.hostHttp@3` (with 2) | a second call, `executeWithProgress`: the same request and answer, and a listener that hears how far they are | the 0.5 line |

- **Without an API base there is no HTTP.** A host binds `HostHttp`, and declares levels 2 and 3, only while its API base is set:
  `keliver.apiBaseUrl` on Android, `API_BASE_URL` in `HostConfig.kt` on iOS. Without one every request fails with `HostHttpFailed` (kind
  `Refused`), whose message names those two settings, and a guest that asks for the feature is told no. A guest built with an
  older `keliver-http` gets kind `Other` and no setting's name.
- **Nothing is dropped silently.** An older host would ignore a field it does not know, so the guest asks before it sends: a level 2
  request to a host that does not declare `keliver.hostHttp@2` is not sent, and the call throws `HostHttpFailed` (kind `Refused`) with what
  the request needs and which feature is missing. A request says its own level too, and a 0.5 host refuses one above its own. A request
  that uses nothing of level 2 is written exactly as before.
- **Progress is not worth a refusal.** On a host without `keliver.hostHttp@3` a request inside `withRequestProgress` is made with the plain
  call, no listener is called, and the guest logs one line that says so. A request outside `withRequestProgress` always uses the plain call.
- **How it may grow.** A new field of a request or an answer is a new level: a new feature name, a new `HOST_HTTP_LEVEL`, and the hosts that
  serve it; so is a new call (a body in pieces, a request that is paused and resumed). A field added to `HttpProgress` has a default. No field is removed, renamed or given another meaning, so a newer guest works with an older host as far as that host's level
  goes, and an older guest works with a newer host in full. A new failure kind needs no level: an older guest reads it as `Other`.
  `HostHttpLevelsTest` (and `SqlLevelsTest`, for the SQL service) fails when a field is added without a level.

What the 0.5 line's hosts do, the same on Android (`OkHttpHostHttp`) and iOS (`NSURLSessionHostHttp`):

| | Both hosts |
|---|---|
| A text body | sent as the UTF-8 bytes the guest made, with the `Content-Type` the guest wrote, unchanged (`KeliverHttp`'s `post` and `put` write `application/json`). A body of either kind for which it wrote none goes out as `application/octet-stream` |
| Cookies | a host keeps none: an answer's `Set-Cookie` reaches the guest (without `requestHeaders`), which may send `Cookie` itself. A cookie jar in an `OkHttpClient` of your own is your choice, for Android only |
| An answer's text | read in the charset of the byte order mark it begins with, which is dropped; else in the one its `Content-Type` names; else, or when the phone does not know that charset, as UTF-8 |
| An answer in bytes | as the server sent it, byte order mark included |
| An answer's header names | in lower case (`HttpResponse.header("ETag")` finds one in any case); a header sent several times is one value joined with ", ", and each `Set-Cookie` is kept as well (`headerValues("Set-Cookie")`), when the host hands cookies back at all (`RequestPolicy`, below) |
| A request's headers | a name must be a token and a value printable ASCII or tabs; anything else is refused, not altered (percent-encode it) |
| Also refused | a path with `.` or `..` segments or a backslash, a method that is not a word, a GET or HEAD with a body |
| Size | 10 MiB each way (`HOST_HTTP_MAX_BODY_BYTES`), counted in the body's bytes; a larger answer fails as soon as it passes the limit and is not kept in memory; nothing is cut |
| Time | a guest waits 60 s for a whole request (`HOST_HTTP_DEFAULT_TIMEOUT_SECONDS`, in `keliver-http`), or as long as it says: `withRequestTimeout(5.minutes) { … }`. A host allows 10 minutes at most (`HOST_HTTP_MAX_TIMEOUT_SECONDS`), your own client's retries and `requestHeaders` included; without a client of your own, also 30 s in which nothing moves either way, so a server that thinks for longer than that before it answers fails whatever the guest asked for. A request with a body gets longer, 30 s and a second for each 32 KiB of its body, 158 s at most (from 4 MiB up), because a phone sends the last part of an upload out of a buffer where its HTTP client sees nothing move (`hostHttpIdleTimeout`) |
| A cancelled call | the request is stopped: a screen that closes, or `withTimeout`, which ends the whole block it surrounds |
| Progress (`withRequestProgress`) | the newest count at most every 100 ms and the last one before the answer, in order, none after it; a slow guest skips counts and never slows the transfer. Every rule of this table holds for such a request too. **Up:** the bytes the phone's system has taken, which is up to a few MiB ahead of the network. **Down:** the bytes read, against `Content-Length`; the total is null when the server names none or compresses the answer. On Android the count starts again at 0 when your client's retry or `Authenticator` sends the body again; iOS does not tell the host about a second try, and the count stays at most the total. A prefetched answer has no progress |
| No answer | `HostHttpFailed` with a kind (next table) |

If you replace `HostHttp` with your own, count in `executeWithProgress` through `listener.reporting { counter -> … }` (`keliver-http`), which
keeps the pace and closes the guest's listener however the request ends, or remove `keliver.hostHttp@3` from `HostFeatures.kt`.
If you bind it without an API base, also pass `httpBound = true` to `KeliverSpec` (in `KeliverHost.kt`, and in `MainViewController.kt` on iOS):
otherwise the host declares no HTTP feature, and guests refuse to send requests with bytes or repeated names.
A wrapper around Keliver's class (`HostHttpProvider by delegate`, to sign, check or log each request) must override both `execute` and
`executeWithProgress`: a request that asks for progress goes only through the second, straight to the delegate if you leave it out.

Your host may pass a lower `maxBodyBytes` or `timeout` to either class, never a higher one. The 0.4 line's hosts have neither limit, and
none of the rest of this table. A guest that calls the Zipline service itself, without `keliver-http`, has only the host's limits.

A request that gets no answer throws `HostHttpFailed` (`dev.keliver.capabilities`) in the guest, from `KeliverHttp` and from `HostHttp` alike. An
answer with an error status is an answer, not this.

| `kind` | When | Android | iOS (`NSURLErrorDomain`) |
|---|---|---|---|
| `Offline` | the server was not reached, or the connection was lost before the whole answer came | `UnknownHostException`, `SocketException` (`ConnectException` too), a connection closed during the handshake or the answer | -1003 to -1006, -1009, -1018 to -1020; -1200 when the connection closed during the handshake |
| `Timeout` | no whole answer in time | `SocketTimeoutException`, the guest's limit, the host's | -1001, the guest's limit, the host's |
| `Tls` | no secure connection: a certificate that is not trusted or has expired | `SSLHandshakeException`, `SSLPeerUnverifiedException` (an older Android may give the first for a closed connection too) | otherwise -1200 to -1206 |
| `TooLarge` | a body over the size limit, either way | the size rule | the size rule |
| `Refused` | never sent, and it never will be: `RequestPolicy`, a rule of the table above, a host too old for the request, cleartext the app does not allow | the rules, `UnknownServiceException` | the rules, -1022 |
| `NotReady` | not sent: the host has not started the app yet, so what it can serve is not known (a level 2 request only). The same request can succeed afterwards | said by the guest | said by the guest |
| `Other` | anything else: a kind from a newer host, a host that names none (the 0.4 line's), an exception from your own interceptor | | |

After `Offline` or `Timeout` the request may have reached the server: a POST may have been applied, so send it again only when that is safe.

The message is `HostHttp <kind>: <reason>` and names no URL, header or body (in a debug build a policy's refusal names the path). It is what
crosses the bridge: a host of your own throws `HostHttpFailed(kind, reason)` and its guest reads the same kind.

- **The policy sees no difference**: `RequestPolicy`, the dropped headers and the credentials rules hold for repeated headers and for
  bytes as for the rest. A prefetched answer (`KeliverPrefetch`) is text, so a level 2 request never takes one.
- **The name** is `HOST_HTTP_SERVICE` (`"HostHttp"`, `dev.keliver.http`) in the hosts, in guests and in your own host.

### The guest's SQL

A guest gets one database, its own, and opens no other file. Both hosts (Android and iOS, embedded ones too) refuse, before anything
runs, a statement that is `ATTACH`, `DETACH` or `VACUUM` (`VACUUM INTO` too), and the pragmas `temp_store_directory`,
`data_store_directory`, `lock_proxy_file`, `soft_heap_limit` and `hard_heap_limit`, and `writable_schema` (it opens SQLite's own table of
the tables to plain writes: use `CREATE`, `ALTER` and `DROP`). A batch with such a statement runs none of its
statements. The call fails in the guest with Zipline's `ZiplineException`. The first line of its message is the host's class name, then
`HostSqlDriver refused:` and what to do instead; the host's stack frames follow. To tell a refusal from a database that failed, look for the text in that line,
not at its start (in `jsMain`: Zipline has no wasm target):

```kotlin
catch (e: ZiplineException) {
  val refused = "HostSqlDriver refused:" in e.message.orEmpty().lineSequence().first()
}
```

`HostSqlDriver ended the statement:` (a limit below) and `HostStorage refused:` are found the same way. Tables, columns and
texts with these names are not affected, nor is any other pragma: `journal_mode`, `user_version` and `foreign_keys` work as before.
The check is `GuestSql.kt`, the same file in both hosts.

**Transactions.** Send the statements that belong together with `executeBatch`: it runs them in one transaction, all of them or none.
`BEGIN`, `COMMIT`, `END`, `ROLLBACK`, `SAVEPOINT` and `RELEASE` are refused as statements, alone and in a batch, with a message that names
`executeBatch`. A guest that left its own transaction open would stop every later statement of every screen on Android, and on iOS would lose what
is written after it when the app ends. Android looks for a statement's first word in its own way, so there a statement that Android itself takes for one
of the first four is refused too. A comment that ends in `**/` before the statement can make it so: leave that comment out. `ON CONFLICT ROLLBACK`, `INSERT OR ROLLBACK` and a trigger's `RAISE(ROLLBACK, …)` work: in a batch they undo the
whole batch, and the call fails with that statement's error.

**How much, and how long.** The same file holds two limits, which are the host's, not the guest's to change:

| | Limit | Past it |
|---|---|---|
| One result (of a call, or of a statement in a batch) | 8 Mi (8,388,608) characters, all rows together; each row and each value counts 16 more. The same on both platforms and for every script: a letter is one character, most emoji are two (UTF-16 units) | the statement is ended, the call fails, and a batch is undone |
| One read (`SELECT`, `VALUES`, `PRAGMA`, `EXPLAIN`) | 30 seconds | the same |
| One write, or one batch | 2 minutes | the same |

A result is built whole in the app's memory before the guest has any of it, so a query without an end would end the app. 10,000 rows
of ten columns of 20 characters are about 4 Mi: a screen that meets the limit reads what nobody can look at. The error says what to do: read in
pages, `… ORDER BY id LIMIT 200 OFFSET 400`. The 30 seconds are there because Android counts all rows of a query before the host gets the
first. The time a statement waits for the one before it does not count. On iOS one value is at most 64 MiB; Android hands over about 2 MB in one row.
Measured on an Android 7 emulator: the largest allowed result, 8 Mi characters that are not Latin, arrives in 2.4 s on a 128 MB heap; on a
48 MB heap the screen that asked fails with an out-of-memory error, and the app goes on.
The first limit counts what a statement returns: a sort (`ORDER BY` without an index) or `group_concat` builds its data inside SQLite before
the first row is counted, and only the time ends that.

**The database's size.** The guest's database, with `HostStorage` in it, grows to 256 MiB (`MAX_DATABASE_BYTES` in `GuestSql.kt`) and no further, on
both platforms: a write past that fails with SQLite's "database or disk is full", and what was stored stays and can be read and deleted. A
guest cannot raise it: `PRAGMA max_page_count`, `page_size` and `wal_autocheckpoint` are refused. One that is larger already keeps its size and does
not grow. Not counted: the journals, and temporary tables, which end with the connection.

**A database that cannot be opened** (a damaged file, one the phone cannot read) does not end the app or stop a load: the guest runs, and its
SQL and `HostStorage` calls fail. Each call tries to open it again and sets the size limit first; without that limit no call runs. What becomes
of a damaged file:

- **Android** deletes a database it finds damaged; that is Android's own rule. Found when it is opened: the guest gets an empty one. Found
  later, by a statement: that call fails, and so do the ones after it until the app starts again, with an empty one.
- **iOS** keeps the file, and the calls that need the damaged part fail (all of them when it is the beginning), at every start. On the 0.5 line
  `wipeGuestData()` deletes it.

On iOS an argument over 64 MiB fails the call. A statement with more arguments than it has parameters fails on both hosts (iOS used to
ignore the surplus). On both platforms `SELECT *` has the columns its table has now, also right after the guest's
own `ALTER TABLE`.

**A statement ends with its guest.** When the app's session closes, the guest is ended (0.5) or `wipeGuestData()` is called (0.5), a read
that still runs is ended at once. A write or a batch that has begun may take 5 more seconds, so what a screen saves as it closes is saved; one
that takes longer is ended and undone. One that still waits for the statement before it does not begin, so it is not saved: save when
something changes, not only as the screen closes. A guest whose engine could not be closed (it ran out of its memory) is the exception: its statement ends by the limits above.

### Storage for guests (the 0.5 line's hosts)

The 0.5 line's hosts also bind `HostStorage` (`keliver-storage`), under `HOST_STORAGE_SERVICE` (`"storage"`), and declare
`keliver.hostStorage@1`: a guest writes `KeliverStorage(zipline.take<HostStorage>(HOST_STORAGE_SERVICE))` and has key-value storage, with no host
code to add. It is one table, `keliver_storage`, in the guest's own SQL database (`HostSqlDriver`), on purpose: there is no second
file, so **whatever holds for that database holds for storage**, its place, its deletion and whether it is in the phone's backup. A guest's
own SQL can read that table; do not create one of the same name. If your SQL drops it, its values are gone and the next call makes it
again. A value (and a key) is at most **1 MiB** of UTF-8 (`HOST_STORAGE_MAX_VALUE_BYTES`) on both platforms: a larger one fails with
"HostStorage refused: the value is … bytes, over the limit of 1048576", and the old value stays. A value is stored as plain text: encrypt
what must not be readable on the device, or keep it out of the guest. The 0.4 line's hosts bind no storage.

**`session(id)` does not separate it.** The guest's database and its storage belong to the install, not to a person: when A signs out and B
signs in, B's guest reads what A's wrote. Call `wipeGuestData()` at sign-out ("Sign-out: wiping the guest's data", below), have the guest delete it (`for (key in storage.keys("")) storage.set(key, null)` on the
`HostStorage` it took, and its own tables), or begin every key with the person's id.

**An app that bound its own storage.** A 0.4 host bound none, so an app could bind a `HostStorage` of its own (on `DataStore`, on
`NSUserDefaults`) under `"storage"`. The 0.5 host binds that name itself and refuses a bridge with it. Do not only remove yours: the guest
would then read an empty table and nothing would say so, while the old values stay on the phone where no one reads them. Either keep your
service for good, under a name of its own, and take it under that name in the guest; or let the guest copy the values once. The host binds
your old service under another name, in a module with the Zipline plugin (the host's module has it):

```kotlin
KeliverBridgeBinding("AppStorage", 1, null) { it.zipline.bind<HostStorage>("AppStorage", DataStoreHostStorage(dataStore)) }
```

and the guest calls this before it reads any storage (your own code, once; an app that never had such a service needs none of it):

```kotlin
suspend fun copyOldStorage(old: HostStorage, new: HostStorage) {
  if (new.get("copied-from-AppStorage") != null) return
  for (key in old.keys("")) if (new.get(key) == null) new.set(key, old.get(key))
  new.set("copied-from-AppStorage", "yes")
}

copyOldStorage(zipline.take("AppStorage"), zipline.take(HOST_STORAGE_SERVICE))
```

The mark is written last, so a copy that was interrupted goes on at the next start; a value over 1 MiB fails it with the message above. Keep
the old service in the app for as long as people may update from a version that wrote to it, and take the copy out of the guest before you
remove it from the app.

### The guest's files on the phone

**One host, one key.** The guest's database and storage are one file per app, whatever the key. So an Android process refuses a
second `KeliverHost`, for the same key (as before) and now for another key too: two hosts with two keys would hand one guest's data to
the other's bundles. Not a file per key, because a key changes (a rotation, a move from the development key to a production one) and
each change would leave the person's data in a file no guest reads. An app that needs two keys has one host, with both (`KeliverConfig`'s
next key, `KEY_ROTATION.md`). The iOS host is one object, `Keliver.shared`, so it has one key set already.

**Android: the main process only.** A `KeliverHost` made in another process of your app (`android:process` in the manifest) throws, and the
message says so: two processes would write the same database and records. Android calls `Application.onCreate` in each process of the app, so make the
host there behind `if (KeliverHost.isMainProcess(this))`. The main process is the one your manifest's `<application>` names, the package name
if it names none.

**iOS: file protection** (hosts scaffolded from these templates). The guest's database with its journals, Zipline's bundle cache,
the saved first pictures and the images guests loaded (not your own loader's, with `shareAppImageLoader`) are given the class `NSFileProtectionCompleteUntilFirstUserAuthentication` at each start, the files already
there too, and a folder's new files take its class. They cannot be read after a restart until the person unlocks the phone once. A
stronger class is never lowered. An app that must not let anything read them while the phone is locked chooses
`NSFileProtectionComplete`: `FILE_PROTECTION_COMPLETE = true` in `HostConfig.kt` (the 0.5 line), or the entitlement
`com.apple.developer.default-data-protection` = `NSFileProtectionComplete` for all the app's files. The cost: while the phone is locked,
nothing that runs then (a background task, a push that wakes the app) can start the guest or load a bundle; the app does that when it is
next opened. With `BACKUP_GUEST_DATABASE = true` the database lies beside the app's own files, not in the host's folder: the database
and the journals there are given the class at each start, but a journal SQLite makes between two starts takes the app's default class,
not `NSFileProtectionComplete`. An app that needs both sets the entitlement too. Whether a simulator reports the class is not checked:
look at the attribute on a phone.

**iOS: privacy manifest.** The standalone host's app has `iosApp/PrivacyInfo.xcprivacy`, with the reasons for the required-reason APIs
the host uses: `UserDefaults` (`CA92.1`, the floor and the host's records), file timestamps (`C617.1`, the cache) and the system boot time
(`35F9.1`, time limits). An embedded host is in your app: add the same entries to your app's manifest (`EMBED.md`). The host sends a random
install id to your bundle server; count it in the data your app declares.

**Android: the network.** The standalone 0.5 host has a network security configuration (`res/xml/keliver_network_false.xml`, and
`keliver_network_true.xml` for a debug build whose server is `http://`) that trusts only the certificate authorities that come with Android,
so not one that a person or a device policy installed, in a debug build either. Plain http stays where it was allowed before: a debug build
whose configured server is `http://` (and a benchmark build whose servers are all loopback, to those two names only:
"Measuring against the portal"). Android 6 (API 23) does not read the file: there an installed authority is trusted. An app that
must not allow that raises `minSdk` to 24, or pins the server's key (`bundleHttp`'s `publicKeyPins`, above). An embedded host leaves the
configuration to your app: give it the same.

### Sign-out: wiping the guest's data

The 0.5 line's hosts, standalone and embedded. `wipeGuestData()` leaves nothing of the person who signs out in the guest or in its files, and
starts the guest again on its first screen:

```kotlin
// Android: from a coroutine that outlives the screen
keliver.session(null)
val gone = keliver.wipeGuestData()
```

```swift
// iOS
Keliver.shared.session(id: nil)
let gone = try await Keliver.shared.wipeGuestData()
```

| | |
|---|---|
| **Deleted** | the guest's database with its journals, and `HostStorage`, which is a table in it; the saved first pictures; the images it loaded; prefetched responses nobody took; the memory of the running guest and of every screen it keeps. What Android saved with an activity is not deleted there (the system holds it), but no guest gets it any more |
| **Kept** | the bundle on this phone, the rollback floor, crash rollback's record, the install id, the start policy's records. An update that was still loading is dropped, and the next check finds it again |
| **Yours to clear** | your tokens; your cookies and HTTP cache (also of the `httpClient` you gave the host); what your own bridges stored; your Coil loader's cache, when you set `shareAppImageLoader`; web views |

- **Nothing crosses over.** From the moment the wipe begins, no request, database statement or bridge call of the old guest goes out, and
  one that is under way is cancelled or gets no answer (a database write that has begun has up to 5 seconds to finish, and the wipe waits for it; one that waits for its turn does not begin). The new guest's calls wait until the old data is gone. A request the server has
  already received is the server's: end the session there too. A bridge function that is running on your side goes on to its next
  suspension point and is cancelled there.
- **Call it at any time**, from any thread: while a bundle loads, during an update, twice in a row, with no screen on show, before the first start.
  It finishes even when the caller is cancelled. When the app is ended in the middle, the next start deletes the rest before a guest loads.
- **`true`** when all of it is gone. **`false`** when a file could not be deleted, or when the phone could not record the wipe (a full disk): then
  everything is deleted all the same, but a start would not have finished a wipe that was cut short. The log says so. Call it again. No guest
  gets the old database: until it is deleted, and that recorded, the new guest loads and shows, but its SQL and `HostStorage` calls are refused, each after it has tried that again. Images or saved pictures that are still there are deleted by a later start.
- The state goes to `Loading` and back to `Running`, and the report says `loaded` with the reason `wiped`. The guest starts from the
  phone: the release that ran, or a newer one that was complete and waited for the next start (this is one). When the last check did not
  name that newer one or one after it, it may have been withdrawn, and the release that ran starts again:
  - from the manifest crash rollback keeps of it, once it has proved healthy here: the server is not asked for it, so it starts at once,
    offline too. Its files come from the phone, and from the server if the phone no longer has them.
  - without a kept manifest (it has not proved healthy yet, it loaded only from the cache, its manifest was too large to keep, or crash
    rollback is off): from the server.

  Only when that load fails does the newer one start, as at any start whose lookup fails: at once when offline, after up to a minute on a
  slow server.
- A process has one `KeliverHost` (Android) and one `Keliver.shared` (iOS), so there is one guest to end ("One host, one key", above).
- `session(id)` says who the person is; it deletes only the saved pictures and prefetched responses of others. Call both.

## 3. Your own production iOS host

`keliver-new-ios-host.sh` (run from the app root; scaffolding needs bash and
python3, building needs macOS with Xcode) writes `host-ios/`:
- **a Kotlin framework** (`KeliverHost`), a standalone Gradle build on Maven
  Central only;
- **an Xcode app** whose build phase runs
  `./gradlew -p host-ios embedAndSignAppleFrameworkForXcode`. Its
  `PRODUCT_NAME` must differ from `KeliverHost`; the scaffolder sees to that.

```bash
keliver-new-ios-host.sh --bundle-server URL [--api-base-url URL] [--bundle-id ID] [--production-key PATH | --public-key-file PATH] [--channel NAME]
```

It behaves like the Android host in §2:
- **Production-only.** Every manifest must verify against the public key in
  `HostConfig.kt`. Without a valid key the host fetches nothing and shows a
  refusal. There is no unverified fallback.
- **Startup.** The lookup runs first (10 s), then Zipline's verified cache when
  the lookup fails (under `parallel` on the 0.5 line, 3 s after the start at the latest), then "No bundle". As on Android, when a bundle that the
  lookup names then fails to load (a download error, a `manifestSha256`
  mismatch, the floor), the host falls back to the cached last good bundle,
  and shows "Bundle did not load" only without one; see §2. There is one
  Zipline cache per key, and manifest URLs are followed only on the bundle
  server's origin. (Zipline's downloads follow HTTP redirects, as on Android,
  unless you set `bundleHttp`; §2, "Hardening the connection to the bundle server".)
  That is the `network-first` start policy; the default is `parallel`, as on
  Android, and `START_POLICY` in `HostConfig.kt` chooses another, with the same
  names and behaviour as Android's (§2, "Start policy").
  A host scaffolded by tools 0.3.18 or earlier has no `START_POLICY` line: its
  build says so; add `internal const val START_POLICY: String = ""`.
- **When the host starts** (NF4; from tools 0.3.19). The
  scaffolded `iOSApp.swift` calls `Keliver.shared.start()` in the App's
  `init()`, as the Android host's `HostApp` does in `onCreate`, next to where
  a prefetch is declared. On a simulator this alone gained nothing measurable
  over a start at the first screen (the table below: the gain is the
  prefetch's), and it costs nothing in a launch the user made. What §2 says about a
  start at launch holds here too (the download, the `loaded` report, update
  checks, a first load that fails at launch); an app whose Keliver screens are
  rarely opened can delete the line, and the first screen starts the host.
  Unlike Android, **a launch whose scenes stay in the background loads
  nothing**: iOS runs the App's `init()` for a silent push, a background
  fetch or refresh, or a location event too. So `start()` starts the host
  only once one of the app's own window scenes is in the foreground
  (`UiStart.kt`, `StartGate`; a CarPlay or external-display scene doesn't
  count, and an app without scenes counts the application being active).
  Until then it records the wish (a debug build logs `start: no scene in
  the foreground yet; …`), and the host starts at the first of: a scene or
  the app entering the foreground, the app becoming active, or a Keliver
  screen being made while a scene is in the foreground. A screen made in a
  scene iOS connected in the background (SwiftUI may build the template's
  root view, a Keliver screen, then) is not a start: that launch waits for
  the foreground too. So a launch whose scenes stay in the background looks
  nothing up, loads no code and sends nothing. A launch the user made waits
  too, for its first scene, which enters the foreground just before SwiftUI
  makes the first screen. The application state can't tell the two apart
  that early: in `App.init()` there is no shared `UIApplication` yet (the
  read answers `active`, 0, in every launch), and at `didFinishLaunching` a
  scene-based app reads `background` in every launch. Hosts scaffolded by
  tools 0.3.18 or earlier have no `init()` in `iOSApp.swift` (their first
  screen starts the host), and their `start()` has no gate: an app that adds
  `start()` to an `init()` there starts the host, and sends a declared
  prefetch, in every launch, background ones included.
- **`HostHttp`** goes over `NSURLSession` to your API base only, when one is
  set. Paths can't climb out of it; a method that isn't a plain token, or a
  header holding CR or LF, is refused; hop-by-hop headers are dropped; and
  redirects aren't followed. (That last one is the delegate's job. From tools
  0.3.16 it is measured by the host's simulator tests,
  `./gradlew -p host-ios iosSimulatorArm64Test`, against a local server; no
  running guest has used HostHttp yet.) There is one HostHttp per process,
  made when the host FIRST starts, with `requestPolicy` and `requestHeaders`
  as they are then: a start retried after "no bundle" keeps it, and setting
  either after the first start logs that it applies from the next process.
- **`KeliverPrefetch`** (NF4, cold start; from tools 0.3.19): the
  same as Android's (§2), with the same rules from the same file
  (`HostPrefetch.kt`, byte for byte). In Swift, before the host starts:
  `Keliver.shared.prefetch = [KeliverPrefetch(path: "/items", query: ["page": "1"])]`,
  before the scaffolded `Keliver.shared.start()` in your App's `init()` (or in
  your app delegate's `didFinishLaunching`). The scaffolded `iOSApp.swift`
  shows the declaration as a comment.
  - **When it goes out:** once the host has passed its own checks (the key
    and the bundle server, as on Android: a host that refuses to load sends
    nothing) and the process starts toward a screen (`UiStart.kt`). That
    second one is the first of three things: the host starting while a
    connected scene is in the foreground; a scene (or the app) entering the
    foreground, or the app becoming active; or a Keliver screen being made
    while a scene is in the foreground. With `start()` in `init()` that is
    when the first scene enters the foreground, which is also when the host
    starts (above). A process whose scenes stay in the background (a push, a
    background refresh, a location event) holds the host's start, and so
    sends nothing, until the user opens the app in that process.
  - **Who it is for:** it goes out through the guests' HostHttp, so your
    `requestPolicy` applies, and so do your `requestHeaders` as they answer
    then, as the prefetch goes out (when the first scene enters the
    foreground and the host has passed its checks, not at `start()`). The
    guest's request that takes it does not ask them again.
    **Have your session restored by then** (restoring it before `start()` is
    the simple way to be sure). Call
    **`Keliver.shared.session(id:)`** (0.5 line; on the 0.4 line
    `Keliver.shared.discardPrefetched()`, deprecated from 0.5) at every start and when
    the user signs in, signs out or changes. **If your first screen establishes the session, don't declare
    a prefetch.** A prefetch your `requestHeaders` refused (`done(nil)`) is not
    used, and the screen's own request then asks them again.
  - **When the screen takes it, and fresh data:** as on Android: the same
    request, once, within 5 s of the answer, only a 2xx, an in-flight one
    waited for at most 1 s, and any request other than a GET through HostHttp
    drops what was not taken. In a DEBUG binary, an answer that goes unused is
    logged (`KeliverHost: prefetch:`, names only).

  The declaration, `requestPolicy` and `requestHeaders` are taken at the
  host's FIRST start, with the one HostHttp: a start retried after "no
  bundle" keeps them, and the prefetch is sent at most once per process.

  Measured by the host's simulator tests (`HostPrefetchTest`, over
  `NSURLSession` to a local server; `ProcessHostHttpTest`, the host's wiring:
  `start()` twice, a retried start, a screen before `start()`, a refused host;
  `HostPrefetchRaceTest`, shared with Android: 1,000 races of the calls;
  `StartGateTest`, the held start).

  **On a simulator, with a running guest** (`scripts/keliver-nf4-ios-sim.sh
  <parent> [--runs N]`, self-contained: it scaffolds the app and this host,
  publishes a signed bundle to a local server whose API answers after 300 ms,
  and launches the Debug build on a new simulator). Four arms, chosen per
  launch: (a) no `start()` in `init()`, so the first screen starts the host;
  (b) `start()` in `init()`; (c) (b) and the first screen's GET declared as a
  prefetch; (d) (a) and the same prefetch. Medians of 5 process-cold launches
  each (terminate, 1 s, launch; the arms rotated), in milliseconds from the
  process's exec, on an iOS 26.4 iPhone simulator on an Apple-silicon Mac,
  2026-11-22:

  | | (a) first screen | (b) `init()` | (c) (b) + prefetch | (d) (a) + prefetch |
  |---|---|---|---|---|
  | the host starts (lookup) | 325 | 292 | 310 | 339 |
  | the code loaded | 451 | 466 | 471 | 490 |
  | the first frame | 501 | 516 | 512 | 550 |
  | the first frame with its data | 848 | 866 | **762** | **754** |
  | the guest's GET answered in | 320 | 318 | **204** | **194** |

  In every launch of (c) and (d) the server saw one GET, sent 76–141 ms
  before the code loaded, and the guest's request took it. **The gain is the
  prefetch's, about 100 ms on a 300 ms API, and starting in `init()` adds
  nothing measurable to it:** (d), started by the first screen, is as fast
  as (c) (754 against 762, with overlapping ranges), and (b) is no faster
  than (a). The early start moves the lookup about 30 ms earlier, but the
  code load ends at the same time whichever way it starts. In (a) and (d)
  the UI start was the first screen, made while its scene was already in the
  foreground, so the screen's start was never held. `start()` in `init()`
  stays the template's default for other reasons: the gate makes it free in
  a launch the user made (the start waits for the scene's foreground, which
  comes just before the screen anyway), it matches Android's `HostApp`, and
  it sits next to the prefetch declaration. The shared application reads nil
  in `init()` in every launch (above). The first round's (b) and (c)
  launches were slow outliers (about 1 s to the code load); they are in the
  ranges, and a median of 5 is not moved by one. **A simulator is not a phone:** the
  Mac's CPU runs it, it is a Debug build, and the server is on the same
  machine. These numbers compare the arms here and nothing more. To repeat it
  on an iPhone, build the evidence's `iOSApp.swift` (the arm comes from the
  `-nf4Arm` launch argument) in the Benchmark configuration, against a server
  the phone can reach, and launch each arm with `xcrun devicectl device
  process launch --console --terminate-existing --device <id> <bundle id>
  -nf4Arm a|b|c|d`. `scripts/keliver-nf4-ios-sim-report.py` reads the same
  console lines. That has not been run.

  **Not shown on a simulator: a launch in the background.** The run sends a
  content-available push (`xcrun simctl push`, with the background mode set),
  and the simulator did not launch the app for it, so that check reports
  SKIP. The held start is covered by the unit tests (`StartGateTest`,
  including the test binary's own missing shared application) and by the
  launches above, which were all held until the first scene's foreground.
- **Guest SQL** (`HostSqlDriver`) is real SQLite in Application Support, bound
  through `src/nativeInterop/cinterop/sqlite3.def`.
- **Images** load over the network (Coil with Ktor's Darwin engine).

Build-time checks (`host-ios/build.gradle`):
- `checkHostConfig` fails the build on a malformed key or server;
- `checkReleaseUrls`, on every release framework link, refuses `http://`
  servers, and refuses an `Info.plist` that still allows `http://` through an
  App Transport Security exception. What counts as one (tools 0.3.20; before,
  the key's name anywhere in the file was enough):
  - a key set to `<false/>` is off and passes. Any other value, a build
    setting such as `$(ALLOW_HTTP)` among them, counts as on;
  - an `NSAllows…` switch that is on is always refused: it opens the whole app;
  - a domain in `NSExceptionDomains` with `NSExceptionAllowsInsecureHTTPLoads`
    on is refused, unless you name it in `host-ios/gradle.properties`:
    `keliver.releaseHttpDomains=media.example.org` (more with commas; no
    wildcards). Do this only when another part of your app needs that domain
    over `http://`: anyone on the network can read and change what comes from
    it. The build then prints a warning with the domain. An exception that
    covers a server in `HostConfig.kt` is refused even when named;
  - a key for one kind of device, such as `NSAppTransportSecurity~iphone`, counts
    like the plain one;
  - an exception that lowers TLS for a server in `HostConfig.kt` is refused: a
    `NSExceptionMinimumTLSVersion` below 1.2, or `NSExceptionRequiresForwardSecrecy`
    not `<true/>`. For other domains this is not checked;
  - an `Info.plist` that may not be what ships is refused: one that is not an XML
    property list, `INFOPLIST_PREPROCESS` on, text loose in a dictionary (an
    `#include`), or a build setting (`$`) in a top-level key or in a key of these
    settings.

  The one exception to the `http://` rules is the `Benchmark` configuration
  with loopback servers ("Measuring against the portal").

URLs follow one grammar in the scaffolder, the build and the host: plain
ASCII, a host name or `[IPv6]` with no `user@`, an optional port and path,
and no query, fragment or `$`. They become Kotlin string literals, where `$`
would be a template.

For development, `Info.plist` gets an App Transport Security exception only
for the `http://` hosts you scaffolded with. There is none for `https://`, and
none in a release build.

**App size** (0.5 hosts; from tools 0.3.19). A new host builds its release framework with Kotlin/Native's
`smallBinary` option (`build.gradle`, in `t.binaries.framework`): smaller code, which Kotlin calls experimental and says can cost
speed in some cases. Measured on 2026-12-29 with one app of three small screens, all of its code in one stripped arm64 executable:

| | without the option | with it | the same screens in Compose alone, without the option |
|---|---|---|---|
| the executable | 43.2 MB | 36.1 MB | 21.9 MB |
| packed (gzip), about its part of a download | 13.9 MB | 12.0 MB | 8.0 MB |

On an iPhone 13 (2026-12-27, 16 starts of each build in turn, medians, without / with the option): the stored bundle's code was
loaded 101 / 117 ms after the start, the first frame came 76 / 77 ms after the tap that opens the Keliver screen, and ten flings
through a long list missed the same number of frames (78 to 80 / 75 to 82). On an iOS 26 simulator the first frame came as soon
with it as without (25 launches of each). Not measured: memory. Measure your own app's slowest screen. To switch the option
off, delete its line; a debug build never has it, and a host made earlier does not get it.

Linking that framework needs memory: the default host just fits in 4 GB, and one with every component group needs more than 5.
A new 0.5 host's `gradle.properties` therefore gives Gradle 6 GB (`org.gradle.jvmargs=-Xmx6g`), the embedded host's too. A host made
earlier has 4: raise it there when a release build ends with `Java heap space`.

**Measured** on iOS simulators (the evidence is in the Keliver repository,
`docs/superpowers/evidence/ios-host-*`, and its `ios-host.yml` CI runs):
- signed v1 loads;
- three taps on Add 1 show 13, 14, 15 (the reference app's P3, through an XCTest UI test);
- an edit published as v2 is followed (Inventory → Stockroom);
- a bundle signed with another app's key is refused;
- the host recovers when the right relay is back;
- it starts offline from the cache;
- no empty-URL load.

**Not measured:**
- a physical iPhone;
- a release or App Store build;
- HTTPS end to end;
- taps beyond the reference app's: its P3 and T3 tap Add 1 through an XCTest UI test;
- HostHttp, network images and guest SQL in a running app (the reference
  guest uses none of them; the SQLite driver was tested on a macOS harness).

**Rollback protection** is as on Android (§2): a per-key floor in
`NSUserDefaults`, checked on the network and on the cache start. A reinstall
resets it, so set `MIN_SEQUENCE` in `HostConfig.kt` before each store release. The
signed channel and requirements are held to as there.

**The guest's database** (`HostSqlDriver`) is in Application Support, in a directory
excluded from iCloud and computer backups; `BACKUP_GUEST_DATABASE = true` in
`HostConfig.kt` puts it where the app's backups reach (§4, "Backups"). The guest's SQL
stays in it, as on Android (§2, "The guest's SQL").

**Crash rollback** is as on Android (§2, "Crash rollback"), with
`CRASH_THRESHOLD` and `CRASH_WINDOW_MILLIS` in `HostConfig.kt` and its ledger in
`NSUserDefaults` (written through with `synchronize()` before the code runs).
iOS keeps no record of how the last process ended, so a process stopped in the
foreground while a new bundle is in its crash window (Xcode's stop button, a
simulator `terminate`) counts as a failure: when you iterate on a new bundle
in the simulator, let it show for the window first, or set `CRASH_THRESHOLD`
to 0 while you do (and in CI scenarios that terminate the app soon after a new
bundle shows). An app the user sends to the background, or swipes away from
the switcher, is not counted: the background clears the marker first. Reports
reach `Keliver.onReport`. The limits of a guest that does not answer or needs
too much memory (§2) are `GUEST_TURN_LIMIT_MILLIS` and `GUEST_MEMORY_LIMIT_BYTES`
in `HostConfig.kt`; `GUEST_LOG_IN_RELEASE` there keeps what a guest prints in a
release build's log (off, §2).


## 4. Embedding the host in an existing app

`--embed` on either scaffolder writes the host of §2 or §3 as a part of an app
you already have, instead of as an app of its own. Nothing of your app is
edited; the scaffolder prints what to add. In the tools bundle from 0.3.8.

```bash
keliver-new-production-host.sh --embed --into DIR [--module keliver-host] --bundle-server URL \
    [--api-base-url URL] [--production-key PATH | --public-key-file PATH] [--channel NAME]
keliver-new-ios-host.sh --embed --into DIR [--module keliver-host-ios] --bundle-server URL \
    [--api-base-url URL] [--production-key PATH | --public-key-file PATH] [--channel NAME]
```

Run them from your Keliver app's root (the one with `keliver.portal.json`), as
for §2 and §3: they read its package and its store's public key (which only debug
builds trust when you pass `--production-key`, as you should for a release), and the iOS
one copies its Gradle wrapper. The key checks, URL rules and refusals are the
same, and so is the host's behaviour: production only, the lookup first, the
verified cache, the rollback floor, channels, rollouts and host-version gates.

**Android: a library module.** `DIR/keliver-host/` is a `com.android.library`
with the same host Kotlin as `host-android/` (the self-test compares them byte
for byte):
- **`KeliverHost`**: the host. It owns its coroutine scope, the one Treehouse
  app and Zipline, the SQL and HTTP hosts and the image loader, for the life
  of the process. Create it once, in your `Application`:
  `KeliverHost.create(this)`, from the module's build settings and checked
  key. (`KeliverHost.create(this, KeliverConfig(...))` takes a configuration
  built in code, which skips the build's checks of the key and of `https://`.)
  A second `create()` for the same key throws, because two loaders must never
  share a Zipline cache. `start()` is idempotent: the first screen calls it, or
  call it at launch to warm up. It looks the bundle up and, from tools
  0.3.16 (M3), starts loading its code as soon as the lookup
  answers, before any screen asks (earlier hosts loaded the code only when the
  first screen was shown). So a start at launch does the whole load then,
  whether or not a Keliver screen is ever opened:
  - the download (on a first launch, every module) and the code's memory;
  - the `loaded` report, which no longer means a screen was shown;
  - with on-resume or live updates, update checks on each return to the
    foreground (at most one every 30 s), which a host with nothing loaded
    skipped;
  - a first load that fails, fails at launch. The screen opened later does
    not load again: the next update check does (§2, both hosts),
    and with next-launch updates there is none in the process;
  - guest code that crashes with no screen showing is only logged, and the
    first screen loads it again.

  An app whose Keliver screens are rarely used, or opened long after launch,
  can leave `start()` to the first screen. `state` is a `StateFlow` the screens
  observe:
  `Loading`, `Running`, or `Unavailable(outcome, reason, title, message, attempt)` when
  the host cannot show a screen (`outcome` is the report's: `no-bundle`,
  `refused` or `not-loaded`; `reason` its fixed category; `attempt` numbers
  failures in the process from 1, `screen-failed` ones (given to a screen's
  `onUnavailable` only) included, so the same failure on a retry is a new state;
  equality includes it, so compare `outcome` and `reason`, not whole states). Observe it to hide
  your own chrome while `Running`.
- **`KeliverScreen(host, modifier, onUnavailable, loading, unavailable)`**, a
  Composable, and **`KeliverView`**, an `AbstractComposeView` for View layouts
  (set its `host`, and its `onUnavailable`). They only observe the host, so any
  number of them, recreated on every configuration change, share the one lookup
  and the one load. **`onUnavailable`** is where you replace the Keliver
  screen with what it replaced (your web page or native screen, with the route
  you were showing): it is called on the main thread each time a screen is
  composed in an `Unavailable` state, so finish or pop the Keliver screen
  there rather than stacking the fallback over it. It is also called with
  outcome `screen-failed` when the code throws while it shows: Treehouse stops
  that code, so every screen showing it hears it (one report each), and so
  does every screen opened afterwards, until code loads again (an update);
  `state` stays `Running`. After "no bundle" or "not loaded", a
  screen composed later looks up again (`Loading` meanwhile), and so does a
  screen that comes back to the front (its lifecycle STARTED again) and the
  default `unavailable`'s Try again button. **`loading`**
  and **`unavailable`** draw those states; the defaults show the host's own
  text only in a debug build of a debuggable app (`showsDeveloperText`) and
  otherwise only "Loading…" and a generic line, because the host's text can
  name addresses and paths. `KeliverView` needs a lifecycle owner
  in its window, like any Compose view: use it in a `ComponentActivity`
  (`AppCompatActivity`) or a `Fragment`, not a plain `android.app.Activity`.
- **Routes and close** (K1): `KeliverScreen(host, route = KeliverRoute.from(intent.dataString, allowedQueryKeys, allowedSchemes, allowedHosts))`
  shows the guest's screen for that route. `KeliverRoute` keeps a deep
  link's path and only the query keys you allow, so a link's other
  parameters never reach the guest. A new key needs a new app release, so list the
  keys of coming screens before one (from tools 0.3.20 a debug build of a 0.5 host logs
  the names of the keys it left out). **Only your own links are routes**: another
  app can start an exported activity with any URI, and the guest cannot tell, so a
  link gives null unless its scheme is in `allowedSchemes` and, for `http` and
  `https`, its host is in `allowedHosts` (exact names; none by default; `example.com:443`
  is `example.com` for `https`). A debug build logs why a link was dropped. Name what
  your manifest's intent filters declare (the standalone host's `ROUTE_SCHEMES` and
  `ROUTE_HOSTS`, both empty until you add a deep link). Any app can still send your
  custom scheme, so a screen that changes something as it opens asks first. Set a new route (a re-delivered intent's,
  from `onNewIntent`; `KeliverView.route` for Views) and the screen launches
  it. The guest receives it as text (`orders/42?tab=items`) in
  `PortalPresenter.launchRoute(route, screen)`, which
  `keliver-new-device-target.sh` scaffolds; a guest scaffolded before it has
  no `launchRoute`, and the host shows its `launch()` screen instead (logged).
  The route is form-encoded text (UTF-8, `+` for a space) and the same for
  the same link on Android and iOS (one shared `KeliverRoute`). A screen
  closes itself with `screen.closeScreen()`: `KeliverScreen`'s `onClose`, on
  the main thread; without one its activity finishes, an app's first one too,
  as a native screen may end itself. On the 0.5 line a screen opened without a
  route can do the same: its `launchRoute` gets an empty route (hosts on 0.4
  call `launch()`, and `closeScreen()` cannot reach them). In a navigation stack,
  pass `onClose` (pop your entry). A second `closeScreen()` would pop the
  screen beneath, so further ones are ignored until 1 second after `onClose`
  returned or threw, and while the screen is stopped; none after it went (a
  late reply); iOS does the same. An `onClose` that asks "Discard?" and leaves
  the screen up is therefore called again by a close more than a second later.
- **`RequestPolicy`**: what a guest's HostHttp requests may reach, checked in
  Keliver code before anything is sent:
  `KeliverHost.create(this, KeliverConfig.fromBuild(this, RequestPolicy(origin, allowed, allowStateChanging, allowCleartext)))`.
  - `origin` (scheme, host, port) pins the API base: if `keliver.apiBaseUrl`
    is anywhere else, every request is refused. It must be `https` unless
    `allowCleartext`, which you set from `BuildConfig.DEBUG` (a release
    build's settings refuse an http API base anyway);
  - `allowed` holds the calls, one `RequestPolicy.Rule(method, path)` each, paths relative
    to `keliver.apiBaseUrl` and compared part by part. One whole part may be
    variable: `Rule("GET", "orders/{id}")` ("A path with an id in it", below);
  - a state-changing method (anything but GET, HEAD, OPTIONS) also needs
    `allowStateChanging`, a per-build switch.

  **A path with an id in it** (hosts scaffolded by tools 0.3.20 or later, Android and iOS alike).
  `Rule("GET", "orders/{id}")` allows `GET orders/123`, and `Rule("POST", "orders/{id}/cancel")`
  allows `POST orders/123/cancel`:
  - `{name}` is exactly one whole part of the path, never empty. There is no `*`, no rest of the path, no
    `v{x}` inside a part and no regular expression. The name (letters, digits, `_`) is for the reader;
  - a value is made of ASCII letters, digits, `-`, `_`, `.` and `~`, and is not dots alone. These are the
    characters both hosts send as they are, so the value that is checked is the value that is sent.
    Every other value is refused: `%` (so `%2F`, `%2e%2e` and `%252F`), `;`, `\`, `?`, `#`, `:`, `@`,
    `+`, spaces, control characters and other scripts. An id that holds one of these needs a rule with
    its exact path, or a bridge of your own;
  - it allows **every** call of that shape. If your API has `orders/export` too, `orders/{id}` lets a
    bundle call it. List exact paths where that matters, or keep such calls elsewhere in the API;
  - a brace that is not such a `{name}` throws when the rule is made, naming the rule, so the app
    does not start with it. For a path that really holds a brace: `RequestPolicy.Rule.exact("GET", "a/{b}")`,
    on iOS `RequestPolicy.Rule.companion.exact(method: "GET", path: "a/{b}")`;
  - a path without braces is compared as before, character by character.

  In a debug build the refusal names the call the guest made, not the rule: "GET /orders/a;b is not in the
  allow-list". A release build says only "a request outside the app's RequestPolicy", in its log and, on the
  0.5 line, to the guest (a 0.4 host still tells the guest the call).
  Other places that read `{name}` or a path: `keliver-http`'s API generator uses the same `{name}` in
  its paths, but it runs in the guest and limits nothing; a value with a `/` in it becomes two parts there,
  and the host refuses it. The relay's recorder and HTTP replay have no list of paths.

  **Images follow it** (the 0.5 line): with a policy, a guest's images come only from the policy's
  origin and the bundle server's, unless `KeliverConfig.imageOrigins` says otherwise ("Guest images and
  the request policy", below). The policy itself checks HostHttp; the image loader checks the image origins.

  A refused request fails in the guest with "HostHttp refused: …" and is
  logged (the path only in a debug build); nothing reaches the network.
  A guest on `keliver-http` 0.5 catches `HostHttpFailed` with the kind `Refused`
  ("What HostHttp carries"). An older guest, or one that calls the service
  itself, gets Zipline's `ZiplineException`, whose message carries the host's
  text: look for "HostHttp refused: " in it (the reference app's
  `device/Main.kt` does, for X11).
  Without a policy every path under the API base is allowed, as before: an
  app embedding Keliver screens should set one. The policy does not cover
  the guest's images: set the image loader's list of origins with it
  ("Images", below). (On the 0.5 line a release
  build with an API base prints a note about it, set or not: the policy is
  code, which the build does not see.) Redirects are never followed
  and the method-override and path-override headers (`X-HTTP-Method-Override`,
  `X-Original-URL` and kin) are dropped either way (the path-override ones from
  0.3.15). From 0.3.15 the URL is also checked again after your client's
  interceptors and on each network attempt: an interceptor must change a
  request with `newBuilder()`, and one that sends it to another path is
  refused. (An `Authenticator` retry to another path that your client's cache
  answers is not caught.) **Not
  restricted:** the query string, and other headers. With the host's plain
  client a guest can set `Authorization` or `Cookie`. With your own client
  (`KeliverConfig.fromBuild(this, requestPolicy, httpClient = yourClient)`,
  from 0.3.15) they are dropped, and so is a response's `Set-Cookie`. From
  tools 0.3.16, `TRACE`, `TRACK` and `CONNECT` are refused
  through your client even when the policy allows them: a `TRACE` would echo
  your interceptor's headers back to the guest. Your client is used only for
  HostHttp; the bundle server's connection has `bundleHttp` (0.5 line; §2,
  "Hardening the connection to the bundle server").
- **`KeliverPrefetch`** (NF4, cold start; from tools 0.3.19): the
  GETs your first screen makes as soon as it shows, sent by the host while the
  bundle loads:
  `KeliverConfig.fromBuild(this, requestPolicy, prefetch = listOf(KeliverPrefetch("/items", mapOf("page" to "1"))))`.
  - **When it goes out:** only when the process starts toward a screen, at its
    first activity's creation (`onActivityPreCreated`; the host watches for it
    from `KeliverHost.start()`). A process started for a push, a job, a boot or
    a broadcast that shows nothing sends nothing. Call `start()` from
    `Application.onCreate` (as `HostApp` does); a later `start()`, or a process
    restored straight into a deep screen, prefetches at the next activity's
    creation, which can cost one unused GET.
  - **Who it is for:** it goes out through your `httpClient`, with your
    credentials as they are then. **Restore your session before
    `keliver.start()`**, and call **`keliver.session(id)`** (0.5 line; on the 0.4
    line `keliver.discardPrefetched()`, deprecated from 0.5) at every start and when the
    user signs in, signs out or changes, so a screen never gets an answer
    fetched for another session. **If your first activity establishes the
    session** (a PIN, biometric or login screen), **don't declare a prefetch**:
    it would go out before the session exists.
  - **When the screen takes it:** only when its request is the SAME request
    (GET, the same path and query, no body, no header of its own besides the
    ones the host drops), once, within 5 s of the answer's arrival, and only a
    2xx. A request still in flight is waited for at most 1 s. Otherwise the
    screen's request goes out as usual. In debug builds, an answer that expires
    untaken, a GET of the same path that is not the same request, and an answer
    that is not used are logged (`prefetch:` under the host's tag; names only,
    never header or query values).
  - **Fresh data:** any request other than a GET through HostHttp drops every
    answer not taken yet (the screen may have changed what it would show).
  - The prefetch goes through the same client and the same `RequestPolicy` as a
    guest's request (a declared request the policy refuses sends nothing).
    Nothing changes for the guest, so any bundle works with it.

  On the emulator, with the three-way benchmark's 100 ms fixture, it took the
  guest's request to the host's response from about 108 ms to 1–3 ms
  ([`THREE_WAY_BENCHMARK.md`](THREE_WAY_BENCHMARK.md), "NF4, step 1"; that
  prototype sends it at the activity's creation or the process start, before
  this review's start-toward-a-screen rule).
- **`ExternalLinkPolicy.open(context, url)`**: call it from whatever your app
  exposes to screens for opening a link. `https` opens in a Custom Tab, on any
  host. `intent:` is handled as a browser handles it, and stricter: a VIEW
  only, no component or selector, BROWSABLE activities only, none of the
  link's flags (no URI grants, no task games), never this app (named, or one
  of its own deep links), never one that names neither data nor a package
  (Android would offer unrelated apps), and no `file:`, `content:`, `http:`,
  `javascript:`, `data:` or `intent:` data; an https `browser_fallback_url` when nothing
  handles it. Otherwise it reaches any app with a BROWSABLE activity for it,
  custom schemes included. Everything else, `http` included, is refused and
  logged. The address that is opened in the end is checked, a fallback and a page
  an `intent:` link names included: an https address that this app takes itself (its
  own app link) opens in the device's browser. A link that cannot be
  opened, one that is too long for Android for example, is refused (`false`); it does not end the app.
- **A screen's own links (the 0.5 line's hosts: Android, embed, iOS).**
  `LocalUriHandler.current.openUri(uri)` (and a tapped link) goes through the
  handler KeliverLine.kt installs around the guest (design §45.8). The list
  to edit is `KELIVER_LINK_SCHEMES` (`https`, `http`, `tel`, `mailto`, `sms`):
  those open (`https` in the in-app tab on Android). On Android `intent:` and
  your app's own schemes go to `ExternalLinkPolicy.open`, which refuses what it
  does not know; iOS has no policy, so add your scheme to the list.
  `javascript:`, `file:`, `content:`, `data:`, a link with no scheme and
  anything unknown are refused, logged, and the screen's command is failed.
  The rules hold in every window of a screen (dialogs, sheets, menus,
  tooltips, popups, search bars): Compose sets its own handler in a new window,
  and Keliver puts the host's back (`LocalKeliverUriHandler`,
  keliver-widget-composeui). A host that renders Keliver content only has to
  provide `LocalUriHandler` around it; a host widget that wants other link rules
  below itself provides `LocalKeliverUriHandler` too.
  **A `LocalUriHandler` your app sets around the Keliver content** is asked
  first and may only narrow: it gets the links of the listed schemes and no
  other, and opens or refuses each itself; with it, `intent:` and unlisted
  schemes are refused. Compose's own platform handler does not count as yours.
  **A link never opens this app.** On Android the VIEW intent declares
  `BROWSABLE`, names no component, and is refused when an activity of this app
  would take it; an `https` address this app takes opens in the device's browser. On iOS a scheme this app declares
  (`CFBundleURLTypes`) is refused, and the app's own universal links go to
  Safari. Only a well-formed scheme is ever logged. The 0.4 line's hosts install
  no handler.
  **A link can carry data out.** A guest can put what it knows into the address of a link it opens, and `RequestPolicy` does not see links. If that
  matters in your app, set a `LocalUriHandler` around the Keliver content: it is asked first and decides which addresses open.
- **Tests**: the standalone host carries the kit's JVM tests
  (`./gradlew -p host-android testDebugUnitTest`): your own client behind the
  policy (allowed with your token, refused before your client, wrong origin,
  a redirect, an interceptor or authenticator sending the request elsewhere,
  the guest's credential headers, `Set-Cookie`, no policy), the routes
  (`KeliverRoute`), the policy against a local server (allowed, not listed, wrong method, state-changing without the
  switch, a policy for another origin, cleartext, a redirect, encoded `/` and
  `?`, dot segments, method case, method-override headers) and the link rules
  (schemes, and a parsed `intent:` link's action, target and data). Applying
  those rules to a real `Intent` needs a device.
- **Settings**: `keliver.properties` in the module (a subproject's
  `gradle.properties` is not read), each overridable with `-Pkeliver.<name>`.
  The host version that `minHostVersion`/`maxHostVersion` gates compare with is
  your app's `versionCode`, from `PackageManager`.
- **The trust root**: `src/main/assets/keliver/portal_ed25519.pub`, commit it.
  The build checks it and compiles it into `BuildConfig`, and the host trusts
  only that copy. It never reads the key from the APK's merged assets, where
  your app's asset or another library's of the same name would win.
- **The manifest** asks only for `INTERNET`. Everything application-level is
  yours: cleartext for an `http://` development server (debug only; a release
  build of the module refuses `http://`), the theme, and backups.
- **Backups**: the guest's SQLite database can hold a session or a person's data, so
  both hosts keep it out of backups and device transfers by themselves, whatever your
  app's rules say (Android `noBackupFilesDir/keliver/portal-app.db`; iOS a directory
  excluded from backup). One switch puts it with your app's own files instead, for a
  guest whose data should follow a person to a new phone:
  `keliver.backupGuestDatabase=true` (Android; your app's backup rules then decide)
  or `BACKUP_GUEST_DATABASE = true` (iOS). A database an earlier host kept in the
  other place, or one from before you changed the switch, is moved at the next start.
  If both places have one, the host uses the one for the switch, keeps the other as it
  is, and logs that once per start.
  The Android standalone host sets `allowBackup="false"`, and on the 0.5 line names data
  extraction rules (`src/main/res/xml/keliver_transfer.xml`), because from Android 12 on
  `allowBackup` does not stop a move from phone to phone: the host's preferences stay
  behind, and the guest's database with them unless `keliver.backupGuestDatabase=true`.
  Your own files still move; add an `<exclude>` for any that must not. Its activity also
  has an empty `taskAffinity`, so no other app's activity is placed in your app's task.
  A library can't set these, so if your
  app allows backups, also exclude the host's shared preferences (`keliver-host.xml`:
  the floor and the install id) with `dataExtractionRules` and
  `fullBackupContent`, or a restored device starts with another device's floor
  and rollout bucket.
- **Debug-only surfaces** (audited for K1): the bundle server set on the
  device (`files/keliver/bundle-server`), the check-now broadcast, the
  host's own text on screen, and live updates. Each needs both this module's
  debug variant (`BuildConfig.DEBUG`) and a debuggable app, so a release build
  of your app, or a debuggable build that uses the module's release variant,
  has none of them. The check-now receiver is registered at run time, never in
  the manifest, and only a sender holding `android.permission.DUMP` (adb's
  shell, not an app) reaches it. A release build never runs live updates
  (`keliver.updates=live` becomes `on-resume`). The self-test's `--build`
  checks a release APK: `DEBUG` false, not debuggable, and nothing exported
  but the launcher activity unless a permission guards it. The debug link
  (§2, "The debug link") is the module's `src/debug`: an app's debug build
  merges its activity and intent filter, a release build none of it.
- **R8**: the module's consumer rules keep Zipline's bridged services, which
  are called by name. A minified release of the reference app loads and
  renders (X7 below).
- **Your build supplies the plugins**: `com.android.library`,
  `org.jetbrains.kotlin.plugin.compose` and `app.cash.zipline` `1.22.0`, with
  Kotlin 2.2.0 (a 0.4 host). **A 0.5 host:** Kotlin
  2.4.21, AGP 9.1.1 or later, compileSdk 37 and `dev.keliver.zipline`
  1.28.0-keliver.3 ([Toolchain per line](#toolchain-per-line)). The scaffolder
  warns when it can't find them.

**Images (the 0.5 line, Android and iOS).** The guest's images load through a loader of the host's own (`KeliverImage.guestImageLoader`), which sends no
interceptor's header and no cookie of your app's. An embedded host never replaces Coil's singleton, which stays your app's; a standalone host has the
process to itself and makes its loader the singleton too.

- **Limits.** An image that brings more than 20 MiB (counted as it arrives), or whose header names more pixels than the platform's bound, is not loaded:
  the guest gets an ordinary image error (`onError`, the error painter) and the log says so once. The bound is 210 million pixels on Android, whose decoder
  reads the image at about the size asked for, and 50 million on iOS, where Coil unpacks the whole image first (4 bytes a pixel) and then scales it.
  So a 200-megapixel photo (16,320 x 12,240) loads on Android; on iOS a 48-megapixel one (8,064 x 6,048) loads and one of 108 or 200 megapixels does
  not, so serve a smaller copy of such photos. Each must be within 20 MiB too.
  A format the platform's decoder cannot read the size of (an SVG with `coil-svg`) has only the download limit.
  An image that was cut off while it arrived is not downloaded again until the app starts again: the last 200 such addresses are remembered (in memory
  only), and each gets the same image error at once. One whose server says its length first is asked for each time, and nothing of it is read.
  The download limit is on what comes from the network: a file that a standalone host's 0.4 version left in Coil's cache on the device is not
  checked for its bytes after the update, only for its pixels.
  On iOS the host reads an image's whole file (at most the 20 MiB) into memory for a moment to learn its size, for every image it decodes.
- **Memory and disk beside your app's loader.** The two loaders share nothing, so an embedded host's is kept smaller than Coil's default: a memory cache of
  10% of what Coil counts with instead of 20% on Android (of the app's heap) and 15% on iOS (51 MB instead of 77 MB, of the 512 MB Coil counts with there),
  and at most 64 MiB on disk, in a directory of its own (`keliver_image_cache`). A standalone host's has Coil's defaults.
- **Guest images and the request policy.** Without a list of origins a guest's image may come from any `http(s)` address, so a guest could put what
  it read through HostHttp into an image's address (`https://any-host/?d=…`) and send it to any server, without a tap. A 0.5 host therefore sets the
  image loader's `allowedImageOrigins` from a setting beside the policy: `KeliverConfig.imageOrigins` on Android (`KeliverConfig.fromBuild(this,
  requestPolicy, imageOrigins = …)`), `Keliver.shared.imageOrigins` on iOS, set before the first screen.
  - Left unset (null), it follows the policy. **With a `RequestPolicy`**, images come only from the policy's origin and the bundle server's (as the
    host uses it: in a debug build, the local server it was pointed at, `http` included, so a debug build against a local server still shows that
    server's images). **Without a policy**, any address, as before.
  - `ImageOrigins.Also(setOf("https://images.example.com"))` names more origins beside those two (each a scheme, a host and an optional port,
    nothing more; an entry that is not one fails when the host makes its loader, at the first screen, naming it). `ImageOrigins.AnyHttps` says
    "any address" with a policy too (on iOS `ImageOrigins.AnyHttps.shared`).
  - An address outside the list is refused before any connection, and the loader follows redirects itself (at most 5), checking each address
    before it asks it, so a redirect out of the list is refused too. The guest gets the fixed `refused` text (below). The first such refusal in a
    process is logged once by the host, naming `imageOrigins`; a debug build's line (on Android, of a debuggable app: `showsDeveloperText`) adds
    the host the image's address names, and a release line holds no address, host, path or query. The image library logs one line of its own
    as well, once per process, naming its parameter `allowedImageOrigins` (the one `imageOrigins` sets) and no address. Later refusals are not
    logged. An image that fails for any other reason is logged by a debug build only, once for each address, with the address and the reason (the
    screen's `onError` has only the kind, in `it.result.throwable.message`: see below).
  - The list is read when the host makes its loader, at the first screen. On iOS neither `wipeGuestData()` nor `start()` makes it before then (a
    wipe before the first screen clears the images on disk without it), so the settings at the first screen are the ones that hold. Setting
    `requestPolicy` (unless `imageOrigins` is `AnyHttps`), `imageOrigins` or `shareAppImageLoader` after the first screen changes nothing until the next
    process start, and the log says so. On Android both are in the `KeliverConfig` the host is made with.
  - The limits and the disk cache are the same with the list; an image already in the disk cache is shown without a request; `data:` images and
    the app's assets need no network and are not affected. An origin the image library cannot list (an IPv6 address, a host with an `_`) is left
    out of the defaults, and the host logs it.
  - The list is the host's own loader's, whether it is the process's only one (standalone) or one beside your app's (`--embed`). An app that shares
    its own loader instead (below) gets no list: see there.
- **What the guest learns of a failed image** is one fixed text of its kind (`ImageStateWire.message`): `refused` (an address the host would not load),
  `not found` (HTTP 404 or 410), `too large` (the limits above), `network` (any other HTTP answer, or a failure of the network), or `not an image`.
  Never the exception's message, which can name an address or a port. Your app's own code (Coil's listeners) still gets the exception.
  The kind alone does not stop a guest probing your network (`not found` against `network` tells whether something answers at a
  local address): only the list of origins does.
- **To share your app's loader instead**: `KeliverConfig.fromBuild(this, shareAppImageLoader = true)` on Android,
  `Keliver.shared.shareAppImageLoader = true` before the first screen on iOS (where it is the same loader only when your app uses Coil from the same
  framework, Compose Multiplatform). The guest's images then have your loader's cache, and Keliver's limits and the image origins (`imageOrigins`)
  do not hold: a guest can load an image from any address your loader reaches, and so send what it read to any server inside an image address.
  The host says so once in the log when a list would otherwise apply. What still holds: the `RequestPolicy` on HostHttp, the fixed text the guest
  gets for a failed image, and everything else the host checks; to keep the list, leave sharing off. Your loader must be able to fetch
  `https://` addresses (Coil finds the fetcher that comes with the host by itself; one built with `serviceLoaderEnabled(false)` must add one) and to decode
  what your screens show, and an interceptor that adds login headers must look at the request's host first: the addresses come from the guest's data.
  A standalone host ignores the setting.

The 0.4 line's host has a loader of its own, as before, without these limits.

**iOS: a framework build.** `DIR/keliver-host-ios/` is the `KeliverHost`
framework's Gradle build (the same Kotlin as `host-ios/`) with its own wrapper,
plus `KeliverScreen.swift` and `EMBED.md`:
- `public object Keliver { start(); viewController(safeArea:) }`, one per
  process; `KeliverScreen` is the SwiftUI wrapper around `viewController`.
  `MainViewController()` stays, as an alias, for the standalone app.
- **State** (K2, the same shape as Android's): `Keliver.shared.currentState`
  is `KeliverHostStateLoading`, `KeliverHostStateRunning`, or
  `KeliverHostStateUnavailable(outcome, reason, title, message, attempt)`
  (`outcome` the report's: `no-bundle`, `refused` or `not-loaded`; `attempt`
  numbers failures from 1, `screen-failed` ones included, so a repeated
  failure is a new state and the numbers seen here can skip). Read it, then
  set `Keliver.shared.onStateChange`, called on the main thread with each later
  change: hide your own chrome while `Running`. (Kotlin code can collect
  `Keliver.state`, a `StateFlow`.)
- **`viewController(safeArea:onUnavailable:)`** and `KeliverScreen(onUnavailable:)`:
  called on the main thread each time that screen shows an `Unavailable`
  state. Replace the Keliver screen there with what it replaced (your web page
  or native screen, with the route you were showing): dismiss or pop it,
  rather than stacking the fallback over it. The screen holds the closure:
  capture your controller weakly (`[weak self]`). It is also called with
  outcome `screen-failed` when the code throws while it shows, as on Android:
  Treehouse stops that code, so every screen showing it hears it (one report
  each), and so does every screen opened afterwards, until code loads again
  (an update); `currentState` stays `Running`.
- **Routes and close** (K2): `KeliverScreen(route: KeliverRoute.companion.from(uri: url.absoluteString, allowedQueryKeys: ["tab"], allowedSchemes: ["myshop"], allowedHosts: []), onClose: …)`
  or `Keliver.shared.viewController(safeArea:onUnavailable:route:onClose:)`
  shows the guest's screen for that route: one of your own links' path (its
  scheme, and a web link's host, in the lists you give, as on Android) and only the
  query keys you allow (a new key needs a new app release, as on Android), as the same text the Android host sends
  (`orders/42?tab=items`; one shared `KeliverRoute`) to the guest's
  `launchRoute`. A guest scaffolded before it shows its default screen
  (logged). A new route needs a new screen (in SwiftUI, a new `.id`). The
  screen closes itself with `screen.closeScreen()`: your `onClose`, on the
  main thread, or by default the navigation stack pops back to the screen
  below it, or what presents it dismisses it. An app's root screen is neither
  pushed nor presented, and iOS apps do not end themselves: it stays, and on
  the 0.5 line the log says so once per screen. A screen opened without a
  route closes in the same ways on the 0.5 line, with an empty route as on
  Android. A SwiftUI app that shows it in
  a sheet or a NavigationStack passes `onClose` (`dismiss()`, or drop the
  path element), so its own state agrees.
- **`RequestPolicy`** (K2, Android's rules): set `Keliver.shared.requestPolicy
  = RequestPolicy(origin: "https://api.example.com", allowed: [RequestPolicy.Rule(method: "GET", path: "orders")], allowStateChanging: false, allowCleartext: false)`
  before the host starts. The origin must be `API_BASE_URL`'s (otherwise every
  request is refused) and `https` unless `allowCleartext` (pass your DEBUG flag, never `true`); paths
  are relative to the API base, and one whole part may be variable (`orders/{id}`; "A path with an id in it",
  under Android's `RequestPolicy` above); a state-changing method also needs
  `allowStateChanging`. Images follow it, as on Android (the 0.5 line): with a policy, a guest's images
  come only from its origin and the bundle server's unless `Keliver.shared.imageOrigins` says otherwise
  ("Guest images and the request policy"). A refused request fails in the guest ("HostHttp
  refused: …") and nothing is sent; the method-override headers are always
  dropped, and from tools 0.3.16 the path-override ones
  (`X-Original-URL` and kin) too. Not restricted: the query string and other
  headers. Without a policy every path under the API base is allowed, as
  before, so set one; a 0.5 release build with an API base prints a note about it, set or not. It is pure Kotlin, so its tests run on the JVM:
  `./gradlew -p host-ios jvmTest`.
- **`requestHeaders`** (B2, from tools 0.3.16): your app's
  credentials for guests' HostHttp requests, in place of Android's own
  client: `Keliver.shared.requestHeaders = { method, path, done in
  done(["Authorization": "Bearer \(token)"]) }`, set before the host starts.
  It is called on the main thread for each request the policy allowed, with
  its method and its path relative to the API base. Call `done` once, with
  the headers to add (they replace the guest's of the same name), or with
  `nil` to refuse the request, as when nobody is signed in; no answer within
  30 s refuses it too (a busy main thread included: don't block it in the
  callback, answer `done` later), and a refused request sends nothing. It
  needs a `requestPolicy`: without one every request is refused. With it, a
  guest's own `Authorization`, `Proxy-Authorization` and `Cookie` headers are
  dropped, a response's `Set-Cookie` is not handed back, HostHttp keeps no
  cookies, cache or credentials of its own, and `TRACE`, `TRACK` and
  `CONNECT` are refused (`TRACE` would echo your headers back to the guest;
  Android refuses them through your own client too). Only HostHttp gets
  these headers: never
  bundles, the update stream or reports. The rules are measured on a
  simulator against a local server: `./gradlew -p host-ios
  iosSimulatorArm64Test` (`-PkeliverTestSimulator=<name or UDID>` when
  Kotlin's default simulator is not installed).
- **Release text**: only a DEBUG binary (`Keliver.shared.showsDeveloperText`)
  shows the host's own text, which can name addresses and paths; a release
  binary shows "Loading…" and a generic line.
- The settings and key are in `src/iosMain/kotlin/<package>/HostConfig.kt`,
  checked by the build as in §3. `checkReleaseUrls` reads the Info.plist Xcode
  is building (`$SRCROOT/$INFOPLIST_FILE`), so a release build refuses an
  `http://` server, and an App Transport Security exception that is on in your
  app's Info.plist. If your app itself needs a domain over `http://`, name it in
  `keliver.releaseHttpDomains` (§3 has the rules).
- `EMBED.md` has the Xcode edits: the Run Script phase (`embedAndSignAppleFrameworkForXcode`)
  before Compile Sources, `ENABLE_USER_SCRIPT_SANDBOXING = NO`, `-lsqlite3`,
  `-Wl,-stack_size,0x800000` with `ENABLE_DEBUG_DYLIB = NO` (the linker
  refuses a stack size in the library that Xcode otherwise makes of a Debug
  build's code), `CADisableMinimumFrameDurationOnPhone`, and
  adding `KeliverScreen.swift`. The stack flag is for deeply nested screens:
  an iPhone gives the main thread 1,032,192 bytes (measured on an iPhone 13),
  the simulator and Android 8 MB; with the flag the iPhone gives 8 MB too. The
  scaffolded app in `host-ios/` has it.
- The scaffolder refuses an Xcode project that already names a product or
  module `KeliverHost`: Swift would then ignore `import KeliverHost`.

**When a load fails**, the Keliver view's state is `Unavailable`: it calls
`onUnavailable` and shows a message instead of the guest's screen until your
app navigates (in a debug build of a debuggable app, or a DEBUG binary on iOS,
the text below; otherwise a generic line), and nothing else in
your app is affected:
- a missing or invalid key: "Refusing to load";
- the lookup failed and nothing is cached: "No bundle", retried by the next
  Keliver screen that opens (Android: also by one that comes back to the
  front, and by the default screen's Try again);
- a bundle that the lookup named but that then fails (another key's signature,
  a sha256 mismatch, a sequence below the floor): the cached last good bundle,
  if one ran before (§2); otherwise "Bundle did not load", tried again as
  "No bundle" is, and by the next update check (§2).

A running process keeps the bundle it loaded; a newer one is picked up on the
next process start (§2, "Lifecycle").

**Measured** in Keliver's CI, on two plain apps standing in for an existing one
(`reference/embed/android`, a View-based app, and `reference/embed/ios`, a
SwiftUI app), each with only the documented edits, loading from a static HTTPS
server fed by `keliver-publish`:
- Android emulator: the native views and the guest's screen on one screen, the
  guest inside the `KeliverView` (X1); a signed load (X2); taps inside the
  embedded screen (X3); native navigation and a rotation with one lookup and
  one load (X4); the floor stored in the app's own data (X5); another key's
  bundle refused, the app's `onUnavailable` putting its own view there, while
  the native views and the process stay (X6); an
  R8-minified release loading and rendering (X7); and the host kit (K4), from
  the app's deep links: a route reaching the guest with only the allowed query
  keys (X8), the guest closing its screen through the app's `onClose` (X9),
  the guest throwing: `screen-failed`, the app's `onUnavailable`, the
  process alive (X10), and the app's `RequestPolicy` refusing a
  state-changing call and a path outside its allow-list before the network
  (the API server's log has only the allowed request), the guest showing the
  refusals on its screen (X11);
- iOS simulator: the native views and the guest's screen in one screenshot
  (I1); a signed load (I2); the floor stored in the app's defaults (I4);
  another key's bundle looked up and refused, the app's `onUnavailable`
  putting its fallback there, while the native views stay (I5); the host kit
  from a link passed at launch: the route (I6), the close (I7) and
  `screen-failed` (I8).

**Not measured:**
- native navigation on iOS (the simulator CI's only taps are the reference app's P3 and
  T3, in its own host, not the embedded one);
- the app's `RequestPolicy` refusing a call on iOS (X11 runs on the Android
  emulator only; the iOS host's `RequestPolicy` has a JVM unit test, no device run);
- an app on another Kotlin or AGP than the one combination CI builds (CI also
  BUILDS an app on older Compose, activity, core, lifecycle, coroutines and
  OkHttp 4, raised to the floor, but does not run it);
- an iOS app that already embeds a Kotlin framework (it would carry two Kotlin
  runtimes; put the host sources in that framework instead);
- an XCFramework instead of the build phase (documented in `EMBED.md`, not run);
- physical devices.

**Limits:**
- **Kotlin, on Android.** The module is compiled by your app's Kotlin, and on the
  0.4 line Zipline 1.22.0's compiler plugin needs Kotlin 2.2.0 (the 0.5 line:
  Kotlin 2.4.21 with `dev.keliver.zipline`). An app on another Kotlin
  can't embed it as source. A prebuilt, published host library would remove
  that; it isn't published.
- **The theme.** Your own Material theme doesn't reach the Keliver screen. A
  0.5-line host (`appRuntime.keliverVersion` 0.5.0 or later) draws and tells the
  guest a Material 3 theme of its own: the light or dark scheme by the system's
  setting (`isSystemInDarkTheme()`), so a guest's theme reads follow dark mode.
  Dynamic colour (Android 12+) is off; to turn it on, set `DYNAMIC_COLOR` to
  `true` in the host's `KeliverLine.kt`. To use your own colours, edit
  `KeliverTheme` in the same file. A 0.4-line host has Material 1 (no snapshot).
  A screen can also bring its own theme (`MaterialTheme(colorScheme = …) { }`);
  the system bars' icons follow it ("The system bars' icons"). Its font files are the
  host's: register one with `HostResources.registerFontFamily("Brand", family)`,
  and the screen names it `FontFamily.named("Brand")`.
- **Dependency versions.** Compose, OkHttp, Coil and the rest resolve together
  with your app's. From 0.3.15, `--embed` prints the module's dependency floor
  beside your app's declared versions before it writes, and says which of
  yours Gradle will RAISE, which strict or forced pins are below the floor,
  and whether your Kotlin is too old (`templates/production-host-embed/dependency-floor.json`
  holds the full resolved list). A raised app is built in CI, not run.
