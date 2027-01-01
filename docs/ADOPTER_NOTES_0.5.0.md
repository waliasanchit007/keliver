# Keliver 0.5.0: notes for a new adopter

Who this is for: someone (or an agent working for them) writing a first Keliver app on the 0.5 line, or moving a 0.4
app to it. The notes follow the order in which you meet things. The facts are those of the
[CHANGELOG](../CHANGELOG.md)'s 0.5.0 section, which names the source of each.

The list of what you may write is **not** here. It is generated from the catalog into [`llms.txt`](../llms.txt),
[`AGENT_GUIDE.md`](AGENT_GUIDE.md) and `docs/agent/<group>.md`, so it cannot drift from what compiles.

0.5.0 needs **tools 0.3.19** or later. Tools 0.3.18 makes only 0.4 apps, and stays the one for a 0.4.x app.

## What 0.5.0 is

- **A screen is written in Jetpack Compose's own API**: the same names, parameter orders and defaults (`Column`, `Text`,
  `LazyColumn`, `Modifier.padding`, `MaterialTheme`, …), under `dev.keliver.compose.*` imports. It is generated from
  Compose into checked-in sources ([`GENERATED_PACKAGES.md`](GENERATED_PACKAGES.md)).
- **It ships as a signed bundle.** Your Android and iOS apps download the bundle and draw the screen with the real Compose
  functions, so a screen changes without a store release. The app that downloads and draws is the **host**; your screen
  code in the bundle is the **guest**.
- **A name that exists in Compose but not in Keliver fails to compile with a message** that says what to use instead
  (each catalog page's *Not supported* section). A name is never silently missing.
- **Your code runs beside the host, not inside it.** The host scrolls, draws the ripple and runs animations without
  waiting for your code; what your code decides arrives normally a frame or two later.
- **No one outside the project uses it yet.** Everything here was proven on apps we wrote ourselves
  ([`REFERENCE_APP.md`](REFERENCE_APP.md)).

## 1. Before you start

You need JDK 17, Python 3, the Android SDK for an Android host, and macOS with Xcode for an iOS host. The scaffolders
write these versions; you need them yourself only when you put a host into an app you already have (section 4):

| | Version |
|---|---|
| Kotlin | 2.4.21 |
| Compose Multiplatform | 1.12.2; stay on 1.12.x with the 0.5 line |
| Android | minSdk 23, compileSdk 37 |
| Android Gradle Plugin | 9.1.1 or later (a new host gets 9.3.3, on Gradle 9.7.1) |
| Zipline | Keliver's fork, `dev.keliver.zipline` 1.28.0-keliver.3, in place of `app.cash.zipline` |

There is no `iosX64`. In the guest, Kotlin's `Long` is a JavaScript `BigInt` ([`GUEST_PROFILE.md`](GUEST_PROFILE.md)).

## 2. A first app

The commands are in [`QUICKSTART_0.5.md`](QUICKSTART_0.5.md). In short:

1. **Scaffold it:** `keliver-init <Name>` from the tools bundle. It writes
   `screens/home.kt`, a Compose screen that only draws, and `logic/HomePresenter.kt`, which holds the state and joins
   the two. The guest gets the groups `core`, `values`, `icons-core` and `coil`, and the
   `dev.keliver.compose-manifest` Gradle plugin, which writes into the signed manifest what the bundle needs from a host.
   The app also gets `llms.txt`, `docs/AGENT_GUIDE.md` and `docs/agent/*`, so an agent working in it finds the catalog.
2. **Write screens** from the guide and the pages, or [move one you have](MOVING_A_COMPOSE_SCREEN.md). Check them with
   `./gradlew compileKotlinJs`, and with `keliver-check` from the tools bundle.
3. **Start the portal once:** `keliver-portal .`. It is the editor and the preview, and it makes the key that signs your
   bundles. Back that key up: installed apps accept no other.
4. **Make it a bundle:** `keliver-new-device-target.sh` writes the bundle's entry point, `device/Main.kt`, which calls
   the app's `HomeRoot()` (`logic/HomePresenter.kt`), and adds
   `keliver-http`. To see it on an emulator, serve it to the ready-made development host
   ([`DEVICE_HOST.md`](DEVICE_HOST.md), section 1). For a phone, and for your users, publish it and run a host of
   your own (`keliver-run-android.sh`, section 2 there).

## 3. What a screen needs beyond Compose

An ordinary screen needs only the changed imports. The rest is for a screen that wants that one thing; the full list is
the CHANGELOG's "What you write that Compose does not have".

- **The system bars.** A 0.5 host is edge to edge, as Android Studio's own Compose template is. Keep a screen clear with
  `Modifier.safeDrawingPadding()` on its root, or in a `Scaffold` with
  `Modifier.padding(innerPadding).consumeWindowInsets(innerPadding).imePadding()`. New screens from the scaffolders
  already do. From 0.5.1 their icons are dark or light by your theme's background, without code; a screen with a dark header in a
  light theme calls `SystemBarIcons(darkStatusBarIcons = false)` ([`DEVICE_HOST.md`](DEVICE_HOST.md), "The system bars' icons").
- **While a bundle loads** the host follows the phone's light or dark setting. If your app is always light, set `keliver.look=light`
  (iOS `HOST_LOOK`), from tools 0.3.20 ("The host's look").
- **A second screen.** Add `dev.keliver:keliver-nav` and use `KeliverNavHost` with `rememberKeliverNavController`;
  `androidx.navigation`'s `NavHost` does not run in a guest. It pops on the system's back by itself. A `BackHandler`
  inside a screen wins over it. On iOS, back is a swipe from the leading edge that acts when the finger lifts, and no
  picture follows the finger: give each pushed screen a back button.
- **What a screen saves.** `rememberSaveable` and the back stack survive a rotation and a process death on Android, as in
  Compose ([`DEVICE_HOST.md`](DEVICE_HOST.md), "What a screen saves"). Three things to know:
  - mark your routes `@Serializable`, as Navigation asks too, or the stack starts again;
  - an **enum** needs nothing (two rare cases do, and the log names them); a class of your own needs a `Saver`, and the guest's log says so, with the line to write,
    as the screen first composes. `keliver.savedEnums=false` in `gradle.properties` turns the enum step off;
  - a function of your own that is generic in the route (`fun <R : Any> App(start: R)`) must be `inline` with a
    `reified R`, or pass `routeSerializer = …`; otherwise it does not compile.

  At most 128 KB is kept for one screen area and 256 KB together. Nothing is kept across an update of the bundle, or on
  iOS after the system ended the app.
- **Fonts and pictures of the app.** A bundle carries no `res/` folder. The host registers them by name, and the screen
  uses `FontFamily.named("Brand")` and `hostPainter("logo")`. Your own vector icons and Coil images work in the guest.
- **Your API.** `KeliverHttp` calls it through the host, which holds the credentials and decides what may be called. An
  error status is an answer. No answer throws `HostHttpFailed`, with a `kind` (`Offline`, `Timeout`, …). A request ends
  after 60 s unless it runs in `withRequestTimeout`; a body is at most 10 MiB each way ("What HostHttp carries").
  `withRequestProgress(onUpload = { sent, total -> … }) { … }` tells how far a request is.
- **Values on the device.** `KeliverStorage`, at most 1 MiB for one value, stored as plain text ("Storage for guests").
- **Anything else native.** There is no `Context`, `viewModel()` or Hilt in a guest. A bridge, one annotated interface,
  calls your own native code. One line in `keliver.portal.json`, `"bridgeModules": [":bridge"]`, wires its module into both
  0.5 hosts and the editor. By hand you still write the module, the guest's dependency on it and the
  `KeliverBridgeBinding` with your class. No app's own host build with a real bridge has been tested
  ([`BRIDGES_HOWTO.md`](BRIDGES_HOWTO.md), "Read this first"). Haptics need no bridge: `LocalHapticFeedback` works.
- **The phone's 24-hour setting** is `UiConfiguration.current.is24Hour`; a native app reads it from a `Context`.
- **A date picker's `selectableDates`** is asked ahead of time: write the rule in a `remember`.
- **A sheet's `confirmValueChange`** is asked ahead too, when the sheet opens and again whenever its answer may have changed,
  not when the user closes it: let it only read and write Compose state. Do other work (a view model call, a `StateFlow`,
  `launch`, a request) in `onDismissRequest` or in `LaunchedEffect(state.currentValue)`.

## 4. Your hosts

Real users need hosts of your own, with your application id and a production key of its own: make it once with
`keliver-publish --new-signing-key <dir>`. Start the portal once before this, so that your development key exists too
(debug builds trust that one), and commit the **public** key files the scaffolder writes.

1. **Android:** `keliver-new-production-host.sh --bundle-server <url> --api-base-url <url> --overlays --pickers
   --production-key <dir>/ed25519.pub`, then
   `./gradlew -p host-android assembleDebug`. A release build needs `https://` servers and your own signing.
2. **iOS:** `keliver-new-ios-host.sh` with the same flags, then build `host-ios/iosApp.xcodeproj`.
3. **Choose the groups now.** A host's widget groups are fixed until its next store release. Without `--overlays` no
   later bundle can use an `AlertDialog`, a menu or a sheet (`Dialog` and `Popup` need no flag); without `--pickers`, no
   date or time picker. The host refuses such a bundle and keeps the one it has. The guest needs the same groups as dependencies,
   `keliver-compose-material3-overlays-compose` and `keliver-compose-material3-pickers-compose`. The extended icons have
   no flag: put the icon's `ImageVector` file in the app ([how](MOVING_A_COMPOSE_SCREEN.md#4-icons-and-images)).
4. **If your app has accounts, call `session(id)`** before every `start()`, before a `recreate()` that replaces the
   activity, and at each sign-in, sign-out (`null`) and change of user. Without it, what one person typed could come back
   for another. A screen already open at a change of user is yours to clear. The guest's own SQL tables and
   `KeliverStorage` are not separated by `session(id)`: at sign-out call `wipeGuestData()` (`keliver.wipeGuestData()` on
   Android, `Keliver.shared.wipeGuestData()` on iOS), which deletes them, the saved pictures and the images, and starts the
   guest again ([`DEVICE_HOST.md`](DEVICE_HOST.md), "Sign-out: wiping the guest's data"); or key them by person.
5. **Before each store release, set the lowest bundle that build runs:** `keliver.minSequence` (Android) and `MIN_SEQUENCE`
   (iOS), to the newest sequence you have published to everyone. It is 1 until you set it: a new install then
   runs any older bundle your key signed with a sequence. At 0 a release build fails
   ([`DEVICE_HOST.md`](DEVICE_HOST.md), "The build's minimum"). So does a release build that trusts the development key,
   unless it says it is never released ("A release build refuses the development key").
6. **Set a `RequestPolicy`, and name your image services.** With a policy, a guest's images come only from the policy's
   origin and the bundle server's, so a guest cannot send what it read to another server inside an image address. Images
   from anywhere else stop showing until you name their origins: `imageOrigins = ImageOrigins.Also(setOf("https://images.example.com"))`
   in `KeliverConfig.fromBuild` (Android), `Keliver.shared.imageOrigins` before the first screen (iOS). The log says once
   when an image is refused. Sharing your app's own image loader (`shareAppImageLoader`) turns the list off
   ([`DEVICE_HOST.md`](DEVICE_HOST.md), "Images").
7. **In an app you already have:** `--embed --into DIR` writes the host as a module of your app
   ([`DEVICE_HOST.md`](DEVICE_HOST.md), section 4). Your app must build with the versions of section 1; `--embed` warns
   when it reads an Android Gradle Plugin older than 9.1.1, the lowest that Android supports for compileSdk 37.

When a bundle does not load, **Try again** starts the screen clean: what it had saved is gone, on the same release too.

No iPhone run of the 0.5 line is recorded; iOS is checked on the simulator.

## 5. The editor

The web editor reads a **subset** of Compose and writes an edit back as a small change to the `.kt` file. Code outside
the subset still compiles and runs; the editor keeps it as code, does not draw it, and names it in a panel. The list, with
examples, is [`EDITOR_SUBSET.md`](EDITOR_SUBSET.md). What decides most: a screen takes a bindings object and writes an
event as one call on it (`onClick = { b.refresh() }`); `onClick = { onEvent(...) }` is kept as code. The scaffolded
screens have the editable form. The compiler asks for none of this.

**Your own components.** Annotate a composable in your shared (`commonMain`) code with `@KeliverAppComponent`, with
`@OptIn(ExperimentalKeliverAppComponentsApi::class)` ([`USAGE.md`](USAGE.md), "App components"). The `dev.keliver.app-components` Gradle plugin
then makes it available to the editor. With `agentPage` set in the plugin's block, `generateKeliverAppComponents` also
writes a page about your components for coding agents, and `checkKeliverAppComponents` checks that it is fresh.

## 6. Later versions

After 0.5.0 a new bundle and an installed host keep working together by written rules
([`COMPATIBILITY_RULES.md`](COMPATIBILITY_RULES.md)). **Until the release step that freezes the format, it may still
change**: do not give a pre-release 0.5 host to real users.

## A 0.4 app

Nothing forces a move. A 0.4 app keeps building and publishing on the 0.4 libraries and hosts, and `keliver-init` still
writes a 0.4 app unless `KELIVER_VERSION` says otherwise. The scaffolders follow the app's `appRuntime.keliverVersion`.

**A 0.5 host does not run a 0.4 bundle, and a 0.4 host does not run a 0.5 bundle.** Users see 0.5 screens only after a
store update that carries a 0.5 host. Move the app, its hosts and its channels together, and keep 0.4 hosts for the
channels that still hold 0.4 bundles.

Wait for the tools release that follows 0.5.0: `keliver-migrate` and the 0.5 scaffolders ship in it. Then, in this order
(the reference app's port, [`reference/inventory/app-0.5`](../reference/inventory/app-0.5), is the worked example):

1. **Screens and components:** `keliver-migrate --write src/jsMain/kotlin/screens` (and the components directory). It
   rewrites `StyledText`, `Column`, `ListItem` and the rest to Compose's own API. A call it cannot convert exactly is
   reported and stays as written, for you to convert. Look at each screen afterwards: some layouts differ, and
   [`MIGRATION_TOOL.md`](MIGRATION_TOOL.md) says which. It writes **only the files you name**: it does not touch the build
   files or `device/Main.kt`.

   Where Compose has nothing like a 0.4 widget, the converted code calls a **recipe** (`StyledText`, `StyledBox`, …) that
   your app must have. Recipes are app components: copy the ones it names from
   [`migration-recipes`](../migration-recipes/src/commonMain/kotlin/legacy/recipes) in the repository into your shared
   (`commonMain`) code and set up the `dev.keliver.app-components` Gradle plugin ([`USAGE.md`](USAGE.md), "App
   components"). If you put them in another package than `legacy.recipes`, pass `--recipes-package <pkg>`. The one
   exception is `RefreshableLazyColumn`, which is guest code: copy it from
   [`migration-recipes-group`](../migration-recipes-group/compose/src/commonMain/kotlin/dev/keliver/legacy/recipes/RefreshableLazyColumn.kt)
   into your screens' sources.
2. **Build files, by hand:**
   - raise `appRuntime.keliverVersion` in `keliver.portal.json`;
   - in `settings.gradle` take the 0.5 line's Kotlin, Compose and serialization plugin versions, the fork's Zipline plugin
     (`dev.keliver.zipline`) and `dev.keliver.compose-manifest`;
   - in `build.gradle` replace the two widget libraries with the four generated groups
     (`dev.keliver:keliver-compose-core-compose`, `keliver-compose-values`, `keliver-compose-icons-core-compose`,
     `keliver-compose-coil-compose`), apply `dev.keliver.compose-manifest`, add `-Xes-long-as-bigint` and the fork's
     Zipline artifact;
   - remove `keliver-material-protocol-guest-web` too (it has no 0.5.0 release), raise every other `dev.keliver:*`
     version in `build.gradle` to 0.5.0, and take the compose runtime, coroutines and serialization versions from the
     fresh app below;
   - point the Gradle wrapper at the line's Gradle.

   The quickest check of the list is a fresh `keliver-init` on the 0.5 line plus `keliver-new-device-target.sh`, diffed
   against the app. The fork's Zipline plugin and `-Xes-long-as-bigint` come from the device target, the rest from init.
3. **`device/Main.kt`:** replace the legacy protocol factory (`KeliverMaterialProtocolWidgetSystemFactory`). If your app
   has components of its own, or step 1 added recipes, use your own root's `<Root>ProtocolWidgetSystemFactory`, from your
   root's protocol-guest module ([`USAGE.md`](USAGE.md), "App components"). Otherwise use
   `dev.keliver.compose.root.protocol.guest.KeliverComposeProtocolWidgetSystemFactory`, from
   `keliver-compose-root-protocol-guest`, as in the fresh app. The fresh app of step 2 has the file to copy from.
4. **Network code:** a failed request now throws `HostHttpFailed` where it threw `ZiplineException`. Header names in an
   answer are lower case, a GET with a body is refused, and a request ends after 60 s unless it runs in
   `withRequestTimeout`.
5. **Back:** `KeliverNavHost` pops on back by itself. Delete your own `BackHandler(enabled = nav.canPop) { nav.pop() }`,
   or keep it: one press pops once. A `BackHandler` that does something else must be inside a screen or after the host.
6. **Saved state:** mark the routes `@Serializable`, and give a class of your own in `rememberSaveable` a `Saver` (section 3).
   An enum needs none (two rare cases do: section 3).
7. **The system bars:** a 0.4 host padded the root, a 0.5 host does not. Give each screen insets (section 3), or keep the
   padded root: `keliver.padRoot=true` in `host-android/gradle.properties`, and `const val PAD_ROOT: Boolean = true` in the
   iOS host's `HostConfig.kt`. With neither, content sits under the status and navigation bars. An embedded module
   follows its app's activity.
8. **Hosts:** the host scaffolders refuse to write over a host that is there. Move the old `host-android/` and `host-ios/`
   (an embedded host: its module) away. Scaffold again with the same `--application-id` / `--bundle-id` if you gave one,
   the same servers and key, `--overlays --pickers` (section 4) and the new channel of step 10 (`--channel`). Then carry
   your own changes over, signing included, and set `versionCode` (iOS `CURRENT_PROJECT_VERSION`) above what you shipped:
   a new scaffold starts at 1. With another application id, the store update does not update the installed app. In what you
   carry over:
   - `KeliverRoute.from` now takes `allowedSchemes` and `allowedHosts`; any other link gives null, and a debug build logs why;
   - an app that bound a `"storage"` service of its own binds it under another name and copies its values once
     ([`DEVICE_HOST.md`](DEVICE_HOST.md), "An app that bound its own storage"): the 0.5 host has its own store of that name;
   - the guest's database is no longer in the phone's backup, unless you set `keliver.backupGuestDatabase=true` (iOS
     `BACKUP_GUEST_DATABASE`). An older version of the app installed over the new one starts with an empty database;
   - the Android host turns predictive back on, so from Android 14 the system no longer calls `Activity.onBackPressed()` or
     a `KEYCODE_BACK` handler in it: use `OnBackPressedDispatcher` or `BackHandler`;
   - a release build reads `bundles/index.json` and nothing else: a server that has none (a relay from tools 0.3.7 or
     earlier) serves debug builds only.
9. **Accounts:** call `session(id)` (section 4). Only if your host was scaffolded from a checkout after tools 0.3.18:
   `session(id)` replaces its `discardPrefetched()`, which is deprecated but still works.
10. **Publish to a new channel** and move users over host by host. Run `keliver-new-publish-target.sh` again (it replaces
    the signing block that tools 0.3.18 or earlier wrote, and refuses one you edited; "publishing is already wired" means
    there is nothing to do). Then `keliver-publish --out <dir> --channel <new>`, where `<dir>` holds your live
    `bundles/index.json`. The editor's Publish button takes no channel: it publishes to `stable`. Publish before you
    release the store update. A phone that takes the update while it is offline has no 0.5 bundle yet: it shows the
    "unavailable" screen until it is online.

    A bundle is signed for the channel it is published to, and a 0.5 host refuses it on another, except that one signed for
    `stable` runs everywhere. A beta you mean to promote needs `--signed-channels beta,stable`. A module over 8 MiB or a
    bundle over 16 MiB is refused, by `keliver-publish` first.

The 0.4 widget libraries (`keliver-material-*`, `keliver-layout-*`) are not published at 0.5.0; 0.4.1 stays on Maven
Central.

## Google's samples as examples

The realistic examples are Google's own Compose samples (the AndroidX `@Sampled` functions), which Keliver compiles as
guest code and compares with real Compose, by pixels and by accessibility tree. The current counts of samples that compile,
render and match are in the generated [`report.md`](../keliver-compose-google-samples/report.md); the test runs on the JVM,
not on a phone. The samples that do not compile are in `samples.manifest`, each with its reason. When a sample you copy
from Google's documentation does not compile, look it up there before assuming your code is wrong.

They are vendored **unchanged** in
[`keliver-compose-google-samples/vendored/`](../keliver-compose-google-samples/vendored), with their Android Open Source
Project headers: Copyright The Android Open Source Project, licensed under the Apache License, Version 2.0;
[`NOTICE`](../keliver-compose-google-samples/vendored/NOTICE) names the androidx/androidx commits they come from.

## Experimental, and off until you ask

Three things make a slow phone feel faster, each opt-in for one screen: **prepared screens** (composed hidden before the
tap), **the reveal** (the loading look of a prepared screen drawn at once) and **the cached first frame** at a cold start.
The first two need a few extra lines per screen, the third also a switch in the host, `HostFeatures.cachedFrames`. What
they gave on one slow phone, and where they missed our own goals, is in the CHANGELOG under "Experimental". Measure them on
your own slowest phone before your users get them.

## What is not in 0.5.0

The full list is the CHANGELOG's "What does not work, or works differently", and [`KNOWN_BUGS.md`](KNOWN_BUGS.md). What
you are most likely to meet:

- **Does not compile:** `Layout {}`, `Modifier.layout`, `pointerInput`, nested-scroll connections of your own, an
  `inputTransformation` or `outputTransformation` of your own (use a `String` or `TextFieldValue` field: a `VisualTransformation`
  formats what is drawn, `onValueChange` the text), reading the clipboard, `dynamicLightColorScheme` (leave the scheme out: the host's theme follows the wallpaper once its `DYNAMIC_COLOR` is on) and
  `rememberAsyncImagePainter` (use `AsyncImage`). A literal `null` in `KeyboardOptions.copy` needs its argument's name.
- **Is a moment late:** a text formatted in `onValueChange` shows first as typed, then formatted; with a `VisualTransformation`
  typing is right at once and a pasted text is formatted a moment later (in a field whose transformation hides characters,
  a pasted text is masked or missing for that moment). A visual that follows a
  drag is at least one frame behind the finger, except an `AnchoredDraggableState`'s offset read in `Modifier.offset { … }`.
- **Must stay simple:** `progress = { … }`, `offset { … }` and `graphicsLayer { … }` are read once and replayed on the
  device. Anything but simple arithmetic fails in a debug build and shows the starting value in a release build.
- **Is slower than native on a slow phone.** On a Galaxy A12 on 2026-12-26 a simple screen that was not prepared showed its
  data 189 ms after the tap; a native one took 28 ms on 2026-12-24 ([`nf5-b5/BIND_GAP.md`](nf5-b5/BIND_GAP.md)).
- **Makes the app larger.** Over the same three small screens in Compose alone, an arm64 Android APK grows by 3.87 MB and the
  stripped iOS executable by 21.2 MB (5.9 MB packed), or 16.4 MB (4.7 MB) with the `smallBinary` option a new host has. All are
  over our own budget. Measured on the code of this release on 2026-12-29 (the CHANGELOG's "Size").

**Differs in silence.** Nothing fails and nothing is reported. Each is rare:

| You write | What happens | Write instead |
|---|---|---|
| `remember { derivedStateOf { list.… } }` in a **prepared** screen | it goes on reading the previous item's list | `remember(list) { derivedStateOf { … } }` |
| `rememberSaveable { … }` for what a person typed in a **prepared** screen | the next item shows the last one's text | `rememberSaveablePerVisit { … }` (opt-in) |
| an icon of your own filled with `SolidColor(LocalContentColor.current)`, read outside a `Button` or `Card` and drawn inside it | it takes the inner colour | read the colour where the icon is drawn, or pass a fixed one |
| `LocalContentColor.current.luminance()` inside a library's slot | it is the luminance of the colour around the screen; what is drawn is right | compute from the colour you gave the `Card` or `Button` |
| the numbers of `LocalTextStyle.current` in a picker's title or a text field's label | they are the host theme's; what is drawn is right | take the numbers from the style you want, e.g. `MaterialTheme.typography.bodySmall` |
| a `colorScheme` whose roles animate | the widgets change at once, with no cross-fade | animate the colour you pass to a widget |
| a `BackHandler` in a `Popup` that is not focusable | the second of two quick back presses does nothing | `PopupProperties(focusable = true)` |
| a list with more than 32 sticky headers | a fast fling can show placeholders for a moment | nothing; fewer headers avoid it |

Lazy keys of different types with the same `toString()` (`1` and `"1"`) are refused, and that one is reported.
