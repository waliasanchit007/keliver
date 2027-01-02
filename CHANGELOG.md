# Change Log

> Keliver's history begins with a fork from CashApp Redwood `0.18.0`.
> Entries below `0.18.0` are from upstream Redwood. Keliver's libraries are
> versioned `0.x` on Maven Central (`dev.keliver:*`; the earlier
> `1.0.0-caliclan.N` entries below are pre-Maven history); the tools bundle has
> its own line (`docs/RELEASE_NOTES_TOOLS_*.md`). Compatibility policy:
> `docs/API_STABILITY.md`.

## Unreleased (0.5.1)

An entry marked "tools 0.3.20" is about the host's own files or the tools. An entry that speaks of a new host, a debug host or a host
built with 0.5.1 needs a new build of your app for that part. Everything else is in the bundle only: build your bundle with 0.5.1 and apps
with a 0.5.0 host get it.

- **A drawing follows an animation.** `val sweep by animateFloatAsState(target)` read in `Canvas { drawArc(…, sweep, …) }`,
  `drawBehind {}` or `drawWithContent {}` now moves on every frame, as in Compose, with no guest work while it moves. In 0.5.0
  it jumped to the target and said nothing. Progress rings, gauges and charts that draw themselves need no change. It also follows
  `updateTransition`, `rememberInfiniteTransition` and a gesture's progress; what the drawing computes from them may use `sin`,
  `coerceIn` and `if` (docs/MOVING_DRAWINGS.md).
  - It needs a host built with 0.5.1. On a 0.5.0 host the same bundle runs and the drawing jumps to its target, as before. No
    `keliver.compose` level moves: the host says that it can do this with the feature `keliver.recordedDraw@2`.
  - **A drawing follows one value at a time.** If it reads two that are on their way at once (a progress and a colour), it shows their
    targets at once, as in 0.5.0, says so in the log, and follows again when they have arrived. Give each such value a `Canvas` of its
    own, one over the other, or compute both from one animated value. A colour that goes to a third colour before it has arrived
    jumps too, and says so.
  - A drawing that cannot follow (a text or a number of commands made from the value, among others) stays at the target and now says
    so once in the log, with the reason and what to do. On a host without the feature, a debug build says it for every such drawing.
  - The block runs some twenty times for a value's first new target and a few times for the next ones. It must only draw: a block that
    writes state does not follow. This work is spread over frames, a small share of each for all drawings of the page together, so a
    page's first frame does not wait for it; a drawing sets off one to ten frames after its target changed. If that takes more than ten
    frames, it jumps to that target and may follow the next one; a debug build says so once. That is not rare on a page where many
    change at once: of eight small drawings five jumped the first time. Nothing runs while every animation read has arrived. A gesture's
    field and an infinite animation never count as arrived: a drawing that reads one, a swipe row for example, is sampled after the page
    has opened.
  - The narrowest band of a condition that is surely seen is 1/16 of the range sampled: `if (p > 0.85f && p < 0.98f)` for a value in
    0..1 is seen, one 0.05 wide may not be (then it is not drawn while it moves). The range sampled is wider than the targets: a
    spring's overshoot is added, and room for the next targets (docs/MOVING_DRAWINGS.md).
- **A screen with animated `graphicsLayer {}`, `offset {}` or `progress = { }` lambdas shows its first frame sooner.** In a release build
  the first frame draws each lambda's value at rest; Keliver works out how the host can follow it in the frames after, one lambda per
  frame (docs/COMPOSE_GENERATOR_DESIGN.md §37.6). Measured on a Mac, in the
  app's own JavaScript engine: the guest's part of the first frame of a screen with nine tilting cards goes from 277 ms to 11 ms, or from
  135 ms to 11 ms when the nine lambdas are alike. Not measured on a phone yet.
- **A slow handler no longer leaves a slider behind the finger** (KNOWN_BUGS U91). When the app is behind, `Slider` and `RangeSlider` call
  `onValueChange` with the newest value only. `onValueChangeFinished`, clicks and all other events still arrive, each once and in order.
- **A text cleared on Send stays cleared when the next letters were typed before the app had drawn the clear** (KNOWN_BUGS U87;
  design §57.1).
- **A host's list of allowed calls can name a path with an id in it** (new host files, tools 0.3.20; Android and iOS
  alike). `RequestPolicy.Rule("GET", "orders/{id}")` allows `GET orders/123`. `{id}` is one whole part of the path, and its
  value may hold ASCII letters, digits, `-`, `_`, `.` and `~` only; everything else is refused. It allows every call of that shape,
  so list exact paths where that matters. A host you already have does not change until you take the new files. **Before you take
  them, look at your rules that hold a brace:** an existing rule with `{name}` in it allowed only those characters and now allows
  every such value there, without an error; any other brace stops the app when the rule is made. For a path that really holds a
  brace, use `Rule.exact`. Rules without a brace work as before (docs/DEVICE_HOST.md, "A path with an id in it").
- **An iOS release build reads what the App Transport Security settings say** (tools 0.3.20), and no longer refuses a key's
  name alone. A key set to `<false/>` passes. An exception for one domain is still refused, unless you name that domain in
  `keliver.releaseHttpDomains`; the build then prints a warning. Every `NSAllows…` switch that is on is refused. New
  refusals: weaker TLS for one of the host's own servers, an `Info.plist` that is not XML, and one that Xcode could change after the
  check (`INFOPLIST_PREPROCESS`, loose text, a build setting in a key) (docs/DEVICE_HOST.md, "Build-time checks").
- **Fixed: a drawing that only works at a real size stopped the screen.** `Canvas {}`, `drawBehind {}` and
  `drawWithContent {}` run once in the bundle before the app has reported a size. A block that throws at the size zero, such as one
  that holds a label inside the canvas with `x.coerceIn(left, size.width - labelWidth)`, ended the screen. It now waits for the
  size, as in Compose, which draws only after layout. A block that fails before it reads `size`, or at a real
  size, still stops the screen. The fix is in the bundle: publish again with 0.5.1, no store update is needed.
- **Fixed: a card far along a dragged carousel did not follow the finger.** A `graphicsLayer {}` or another per-frame lambda that
  follows one moving value and bends twice at inputs far from zero, as `abs((offset / step + 7).coerceIn(-1.6f, 1.6f))` does, was refused: a debug build
  threw, and a release build drew it at rest. Keliver now looks closer before it refuses. A lambda whose value bends exactly at
  zero, such as `abs(offset / 312f) * 6f`, could be refused as a "jump" for differences under 1e-38; that is gone too. Also in the
  bundle.
- **Fixed: a text drawn with a font was missing.** `drawText(measurer, "Jul", style = …)` in a `Canvas` was left out in a release
  build when the style set `fontFamily`, `lineHeightStyle`, `fontFeatureSettings`, `textIndent` or one of ten more fields, or came from
  `MaterialTheme.typography`. An app with its own font sets one in every style, so all its chart labels were gone.
  - Publish again with 0.5.1 and the text is drawn, on 0.5.0 hosts too. No `keliver.compose` level moves.
  - Some of it needs a host built with 0.5.1. A 0.5.0 host draws a font it has registered (`FontFamily.named("Brand")`) as the default
    font, so **the characters of an icon font are empty boxes or other signs there**. It draws a `LineHeightStyle` of your own as
    Compose's default one, a theme style without the theme's font and line height style (the text can sit a little higher or lower), and
    `LocalTextStyle.current` without its font. It has that style's size, weight, line height and letter spacing only where the screen sets
    them, or inside a widget that gives its text a style (a `Button`) or a `ProvideTextStyle`; elsewhere they are Compose's defaults.
  - A host built with 0.5.1 takes all that the screen does not set from its own style at the drawing's place, sizes included, as a `Text`
    does. So the text is right under two themes at once, and after the theme changes.
  - A 0.5.0 host can say each of these differences once, if it declares `keliver.animationAudit@1` (a debug build may; the hosts the tools
    write do not). A host that declares the new `keliver.drawnText@1` is told nothing; the production host the tools write declares it with
    0.5.1. What is sent does not depend on either.
  - `localeList` still does not cross: the text is drawn without it and that is reported once. On a host that declares
    `keliver.animationAudit@1` it throws. The message names the call, the field and what to do, and never has the app's text in it.
- **Fixed: a closed screen stayed in memory if it had a `BackHandler`** (KNOWN_BUGS U96). Its `onBack` lambda, and everything that refers to,
  was kept for as long as the app ran, once for each time the screen was opened. Screens with `KeliverNavHost` or a `BackHandler` of their
  own were affected. In the bundle: publish again with 0.5.1, no store update is needed.
- **Fixed: in a debug build of an iPhone app, a deeply nested screen ended with "stack overflow".** Kotlin/Native does not optimize
  the engine's C code in a debug build, so one JavaScript call took about 25 KiB of stack and a guest could go only about 250 calls
  deep. A debug host now gives its guests a stack of 64 MiB, about 2,500 calls. Release builds had room for thousands of calls and
  do not change; Android was not affected.
- **Changed: one walk over a screen's composition is now a loop**, not a function that calls itself for each level: the one that makes
  widgets run again when the first widget of a screen left, or when a screen first asks for it afterwards, while the screen uses focus,
  the keyboard, the clipboard or another platform command. This is in the bundle, so it saves some depth on debug hosts of 0.5.0 too;
  a screen that is too deep for them still needs the new host.
- **Fixed (tools 0.3.20): the portal refused to publish after the starter's `home.kt` was renamed or deleted** ("nothing to
  publish: no canonical screen at …/home.kt"). Publishing compiles the whole app, so it now goes on. The check for contract
  members still marked `TODO(portal)` then reads every `.kt` file under the screens directory; while the active screen's file
  exists it reads that file, as before. An app with no screen at all is still refused (docs/PORTAL_USAGE.md, "Ship it").
- **Fixed (tools 0.3.20): `keliver-new-device-target.sh` refused an app set up for `jsNodeTest`.** A `js { }` block holding
  `browser()` and `nodejs()`, in either order and with comments, is now accepted and keeps its lines. A block with anything
  else in it (a configured `browser { }`, another statement), or a file with two `js` blocks, is still refused and left unchanged.
- **Changed (tools 0.3.20): a new 0.5 host's measuring build can talk to the portal on your computer.** Android's
  `benchmark` build type and iOS's `Benchmark` configuration take plain http when every configured server is the device's
  own loopback (`127.0.0.1` or `localhost`), and say so in the build. Release and every other build refuse `http://` as
  before. A host already scaffolded is not changed (docs/DEVICE_HOST.md, "Measuring against the portal").

## Keliver 0.5.0 - 2026-12-30

*Written for someone who has never seen Keliver. Each claim names the document it comes from. The running log of
every pull request follows this block under "0.5.0: the running log".*

### What 0.5.0 is

You write a screen as ordinary Jetpack Compose. You compile it to a signed bundle. Your Android and iOS apps
download the bundle and draw the screen with the real Compose functions, so you can change a screen without a
store release. Below, the **host** is that app: the Android or iOS app that downloads and draws bundles, and the
**guest** is your screen code inside the bundle. The names, parameters and defaults are Compose's own; only the
imports differ (`dev.keliver.compose.*`) (docs/ADOPTER_NOTES_0.5.0.md; docs/PLAN_2026-11.md, "The bar").

The 0.5 line is a rewrite of the widget API. Keliver generates it from Compose itself, so a name that compiles
is meant to work as it does in Compose; "What does not work, or works differently" below names where it does not. To
start: docs/QUICKSTART_0.5.md. To move a screen you already have: docs/MOVING_A_COMPOSE_SCREEN.md. In 0.4 you wrote
Keliver's own widgets (`StyledText`, `Margin`, `Constraint`).

**There is no outside adopter yet.** Everything below was proven on apps we wrote ourselves, most of all the
reference app (docs/REFERENCE_APP.md: "This is dogfooding. We wrote the app. It is not evidence that anyone outside
the project has adopted Keliver").

### What you get

- **Compose, with a message when it cannot work.** A Compose name that Keliver does not have fails to compile and
  says what to use instead; it is never silently missing (docs/ADOPTER_NOTES_0.5.0.md; #338). The generated API covers
  layouts, Material 3 (buttons, text fields, cards, chips, sliders, switches, top and bottom bars, tabs, navigation
  bars, rails and drawers, snackbars, carousels, dialogs, sheets, menus, date and time pickers), lazy lists, grids and
  pagers, `AnnotatedString` text, text fields with a readable selection, scroll positions, window insets, your own vector
  icons, drawing in `Canvas` and `drawBehind`, animation (`animate*AsState`, `updateTransition`, `AnimatedContent`,
  `Crossfade`), focus, accessibility semantics, gestures such as `draggable` and `anchoredDraggable`, and Coil images.
  The running log lists each one.
- **Checked against real Compose.** The same screens are drawn once by real Compose and once from a guest through
  the protocol, and the pixels and the accessibility trees are compared. Of Google's own 695 Compose samples, 265 compile
  as guest code; 250 of those can be drawn by the test, and 249 match real Compose in every pixel and in the
  accessibility tree. The other one draws random values. This runs on the JVM, not on a phone
  (keliver-compose-google-samples/report.md, 2026-12-25). Of our own samples, on the Android emulator on 2026-12-22 (CI
  run 50932998597), 549 had equal accessibility trees and 507 had equal pixels; 42 overlays are not compared because they
  have their own window (#536).
- **What a person typed stays, on Android.** `rememberSaveable` and the back stack survive a rotation and a process
  death, as in Compose (docs/DEVICE_HOST.md, "What a screen saves"; #596). This is tested in unit tests, not yet on a
  phone.
- **Navigation, the network and storage.** `keliver-nav` has a typed back stack that pops on the system's back.
  `keliver-http` calls your API through the host, which holds the credentials and decides what may be called.
  `keliver-storage` keeps values on the device (docs/MOVING_A_COMPOSE_SCREEN.md; docs/DEVICE_HOST.md, "What HostHttp
  carries", "Storage for guests").
- **Optional groups keep the app small.** Core, values and the core icons are always in. Coil images are in every new
  app. The date and time pickers, the overlays (dialogs, menus and sheets) and the extended icons are separate groups:
  the guest and the host must both have them. **A host's groups are fixed until its next store release**, so scaffold it
  with `--overlays --pickers` unless you are sure (docs/QUICKSTART_0.5.md; #362, #385). The extended icons have no
  scaffold flag: put the icon's `ImageVector` file in the app (docs/MOVING_A_COMPOSE_SCREEN.md).
- **Your own components.** Annotate a composable of your own with `@KeliverAppComponent` and the build makes it
  available to your screens and to the editor (docs/USAGE.md, "App components"; #393).
- **The editor.** The web editor reads Compose screens, shows their named states, and writes an edit back as a small
  change to the `.kt` file. It reads a subset of Compose; a shape outside it is kept as code, not drawn, and named in a
  panel (docs/EDITOR_SUBSET.md; #382, #353, #607).
- **Files for coding agents.** A new app gets `llms.txt`, `docs/AGENT_GUIDE.md` and one page per group, generated from
  the same catalog the compiler uses (docs/ADOPTER_NOTES_0.5.0.md).
- **Signed delivery.** Bundles are signed, versioned and gated. Channels, staged rollout and a rollback floor are in
  tools 0.3.18. Each bundle lists the widget groups it needs; an app that lacks one keeps its current screens instead
  of loading one it cannot draw (#404). A first start on a bad connection is tried again, and the "unavailable" screen
  has a "Try again" button (#565, #571). A bundle is signed for its channel, a module over 8 MiB or a bundle over 16 MiB
  is refused, and `keliver.minSequence` (iOS `MIN_SEQUENCE`) names the lowest bundle a store build runs: raise it at each
  store release. A new host starts at 1, and a release build at 0 fails unless you say so (docs/DEVICE_HOST.md, "The
  build's minimum"; #592, #659). Crash rollback, start policies and prefetch are in the host templates of tools 0.3.19
  (see "Tools bundle" in the running log).
- **Limits on what a bundle can do.** A bundle runs only when it is signed with your key. Even then the host limits it:
  guest code that keeps its thread for 10 seconds or uses more than 256 MiB is ended, and your app goes on. The guest's SQL
  reaches only the guest's own database, and its pictures cannot name a file on the phone. `https`, `http`, `tel`, `mailto`
  and `sms` links open, on Android also `intent:` links as a browser opens them, and the rest is refused
  (docs/DEVICE_HOST.md; #654, #655, #659). `SECURITY.md` says how to report a problem.
- **Rules for later versions.** After 0.5.0 a new bundle and an installed host keep working together by written rules
  (docs/COMPATIBILITY_RULES.md, which also says which of them no test checks).

### What 0.5.0 needs

Kotlin 2.4.21, minSdk 23, compileSdk 37, Compose Multiplatform 1.12.2, AGP 9.1.1 or later on Gradle 9.3.1 or later
with JDK 17, and the Keliver fork of Zipline (`dev.keliver.zipline`) instead of `app.cash.zipline`. There is no
`iosX64`. The exact list, with the reasons, is in the running log below.

**Builds take longer than on 0.4.1.** Our reference app, on an M4 Pro without a Gradle daemon: after a change to the app's
own files, the bundle took 20 s (14 on 0.4.1), the Android host 24 s (17) and the iOS host 31 s (21). A build from nothing
took more than twice as long: 30, 34 and 35 s (13, 14 and 16), mostly for the modules of the app's own components, which its
0.4.1 version does not have. With Kotlin/Native's caches empty, as on a fresh CI machine, the iOS host took 202 s on both.

### If your app is on 0.4

Nothing forces a move. An app on 0.4 keeps building and publishing on the 0.4 libraries and hosts
(docs/ADOPTER_NOTES_0.5.0.md). **A 0.5 host does not run a 0.4 bundle**, and a 0.4 host skips every 0.5 bundle
(hosts installed from tools 0.3.18 do not know its `compose` constraint; hosts scaffolded after #404 also refuse it at
load). So an installed app with a 0.4 host keeps showing its last 0.4 bundle and never loads a 0.5 one. Users get 0.5
screens only after they install a store update that carries a 0.5 host. Move the app, its hosts and its channels
together, and keep 0.4 hosts for the channels that still hold 0.4 bundles.

**If you publish a library built on 0.4.1**, compile it again against 0.5.0: for example, the constructors of
`HttpRequest` and `HttpResponse` gained parameters.

Get tools 0.3.19: `bin/keliver-migrate` and the 0.5 scaffolders ship in it. Tools 0.3.18 does not know the 0.5 line
(CHANGELOG, "Tools bundle"; docs/PORTAL_TOOLS_RELEASE.md), and stays the release for a 0.4 app: the development device
host in tools 0.3.19 does not run one. Then, in this order (docs/ADOPTER_NOTES_0.5.0.md, "A 0.4 app", has the same ten steps with
the detail):

1. **Convert the screens.** Run `keliver-migrate --write` on your screens and components. It rewrites the 0.4
   widgets to Compose's API; it is not for screens already written in Jetpack Compose
   (docs/MOVING_A_COMPOSE_SCREEN.md is). It covers all 98 members of the three legacy schemas: 87 become Compose calls, 9
   become named recipes, and 2 are dropped. A recipe is an app component you copy from `migration-recipes` in the
   repository, with the `dev.keliver.app-components` plugin (docs/USAGE.md, "App components"; the one guest recipe,
   `RefreshableLazyColumn`, is copied into your screens' sources). The tool does not convert pagers, bottom sheets,
   dropdown menus, password fields, an icon outside the core icons, `Stretch` alignment, `onScroll`, a determinate
   progress indicator, the `align` modifiers or a text field's `align`, a refreshable list (unless you pass
   `--accept-rawcode`, and then only a `LazyColumn`), or `RichText` spans that are not literals; it reports each with a
   reason and leaves it as written, and the exit status is 2 then. `Shrink` it drops, with a note. It touches only the
   files you name. A drawn comparison of 83 legacy and converted pairs found 64 equal and 19 with a named difference.
   Examples: in a parent that wraps, a `ListItem` row that was as wide as its content now fills its parent, and a headline
   wider than the screen now wraps (docs/MIGRATION_TOOL.md, "The picture comparison"). Look at each screen.
2. **Change the build files by hand.** Raise `appRuntime.keliverVersion`; take the 0.5 line's plugin versions; replace
   the two widget libraries with the generated groups; apply `dev.keliver.compose-manifest`; use the fork's Zipline.
   Remove `keliver-material-protocol-guest-web`, which has no 0.5.0 release, and raise every other `dev.keliver:*`
   version to 0.5.0. The quickest check is a fresh `keliver-init` on the 0.5 line plus `keliver-new-device-target.sh`,
   diffed against your app.
3. **Change `device/Main.kt`** from the legacy protocol factory to the generated root's
   (`KeliverComposeProtocolWidgetSystemFactory`). If your app has components of its own, or step 1 added recipes, use
   your own root's `<Root>ProtocolWidgetSystemFactory` instead (docs/USAGE.md, "App components").
4. **Check your network code.** A failed request throws `HostHttpFailed`, with a `kind`, where it threw
   `ZiplineException`. A request ends after 60 s unless it runs in `withRequestTimeout`. Header names in an answer are
   lower case, and a GET with a body is refused (docs/DEVICE_HOST.md, "What HostHttp carries"; #599).
5. **Check back.** `KeliverNavHost` now pops on back by itself: delete your own
   `BackHandler(enabled = nav.canPop) { nav.pop() }`, or keep it, one press pops once. A `BackHandler` that does something
   else must be inside a screen or after the host (#604).
6. **Check saved state.** Mark your routes `@Serializable`, or the stack starts again after a rotation, and give a class
   of your own in `rememberSaveable` a `Saver` (#596). An enum needs none (two rare cases do, and the log names them) (#623). Host code that reads inside `StateSnapshot`
   no longer compiles: `content` was a `Map` and is now one text that the host does not read, `notSaved` names the types
   of the values that could not be saved, and `SaveableStateSerializersModule` is gone.
7. **Keep screens clear of the system bars.** A 0.5 host is edge to edge, as Android Studio's own Compose template
   is; a 0.4 host padded the root. Give each screen's root `Modifier.safeDrawingPadding()`, or in a `Scaffold`
   `Modifier.padding(innerPadding).consumeWindowInsets(innerPadding).imePadding()` (`imePadding()` for a screen
   with a keyboard), or keep the padded root with `keliver.padRoot=true`
   (`host-android/gradle.properties`) and `PAD_ROOT` (the iOS host's `HostConfig.kt`). The migration tool says so
   when it rewrites a file (docs/DEVICE_HOST.md, "Edge to edge").
8. **Scaffold the hosts again.** The scaffolders refuse to write over a host that is there, so move the old `host-android/`
   and `host-ios/` away first. Scaffold with the same `--application-id` / `--bundle-id` if you gave one, the same
   servers and key, `--overlays --pickers` and the new channel of step 10 (`--channel`), then carry your changes over,
   and set `versionCode` (iOS `CURRENT_PROJECT_VERSION`) above what you shipped. `KeliverRoute.from` now takes
   `allowedSchemes` and `allowedHosts`; other links give null (#592). An app that bound a `"storage"` service of its own
   binds it under another name and copies its values once (docs/DEVICE_HOST.md, "An app that bound its own storage"; #620).
   The guest's database is no longer in the phone's backup unless you opt in, and an older version of the app installed
   over the new one starts with an empty database (#592, #620). The Android host turns predictive back on: from Android 14
   the system no longer calls `Activity.onBackPressed()` or a `KEYCODE_BACK` handler in it, so use
   `OnBackPressedDispatcher` or `BackHandler` (#620).
9. **If your app has accounts, call `session(id)`** before every `start()`, and at each sign-in, sign-out and change of
   user (`null`: signed out). Without it, one person's saved state could come back for another (docs/DEVICE_HOST.md,
   "What a screen saves"). It does not separate the guest's own SQL and storage: clear those at sign-out, or key them by
   person. Only if your host was scaffolded from a checkout after tools 0.3.18: it replaces
   `discardPrefetched()`, which is deprecated but still works.
10. **Publish to a new channel** and move users over host by host. Run `keliver-new-publish-target.sh` again, then
   `keliver-publish --out <dir> --channel <new>`, where `<dir>` holds your live `bundles/index.json` (the editor's
   Publish button takes no channel). Publish before you release the store update. **A phone that takes the update while it
   is offline has no 0.5 bundle yet** and shows the "unavailable" screen until it is online (#598). A beta you mean to
   promote needs `--signed-channels beta,stable`: a 0.5 host refuses a bundle signed for neither its channel nor stable
   (#592).

The reference app's port, `reference/inventory/app-0.5`, is the worked example.

### Experimental: prepared screens, the reveal and the cached first frame

All of this is opt-in, for one screen at a time. An app that does none of it behaves as it did before
(docs/nf5-b2/S1_USAGE.md).

- **Prepared screens.** You declare a screen as a `KeliverNavKind`. Keliver composes it hidden before the tap and
  binds it to the route at the tap, so the tap composes nothing. With `KeliverNavIdle` it prepares only while the guest is
  quiet, no finger is down, the app is in front and memory is not short. It needs a 0.5 host; every host the 0.5
  scaffolders write has it.
- **The reveal.** A row you mark with `Modifier.revealsPrepared(kind)` draws the prepared screen's loading look at once,
  while the screen gets its data. The 0.5 hosts can do it; nothing happens until you mark a row (#560).
- **What it gives, on one slow phone.** Measured on a Galaxy A12 on 2026-12-26, in milliseconds from the finger's lift to
  the end of the frame that shows the result, medians of three launches (the kit is docs/nf5-b5/README.md):

  | | Simple screen: loading look | data | back | Heavy screen: loading look | data | back |
  |---|---|---|---|---|---|---|
  | Not prepared (the list kept for back, the opt-in below) | none | 189 | 83 | none | 477 | 107 |
  | Prepared | none | 135 | 118 | none | 188 | 100 |
  | Prepared, with the reveal | 24 | 162 | 117 | 27 | 200 | 112 |

  **The goal of 100 ms to a simple screen's data is not met**, and a simple screen's back is about two display frames
  slower. The numbers are for opening the screen again after a back; a simple screen opened for the first time with the
  reveal showed its loading look after 22 ms and its data after 151. **A heavy screen may not be prepared at all:** a
  fresh preparation of this one took 250 to 340 ms, and after two that long Keliver stops preparing it until the app
  starts again; it then opens as if it were not prepared. After a back, the guest works for about another 55 ms (simple)
  or 85 ms (heavy), and a tap in that time waits. The reference app has preparation behind a flag that is off.
  **Measure it on your own slowest phone before your users get it.**
- **The cached first frame.** At a cold start the host can draw a stored copy of a screen's last first frame while the code
  loads. Both 0.5 hosts have all of it, **off as shipped**: one switch, `HostFeatures.cachedFrames`, and the modifier
  `Modifier.cachedFrame(…)` on each screen that wants it. An app with accounts must call `session(id)`, or it gets no
  frames. On a Galaxy A12 on 2026-12-26 a benchmark app drew the stored list about 0.72 s after the start, where the live
  list came at about 1.83 s. The cost: the live screen took over 46 ms (network and stored bundle tried together) to
  150 ms (stored bundle first) later than without the stored copy, and a start with no stored copy was 42 ms slower.
  Both miss our own limits (docs/SHOW_BEFORE_COMPUTE.md, section 0). The scaffolded hosts have not been timed with it
  (docs/DEVICE_HOST.md, "The cached first frame"; #575).
- **The retained back stack in `keliver-nav`.** Opt-in. An app that provides `LocalKeliverNavDefaults` keeps covered
  screens composed, so an effect that ran every time the screen was shown no longer runs on back. Move it to
  `LaunchedOnReturn` or `LaunchedWhileVisible`, or opt the route out (#266).
- **The format between bundle and host is not frozen.** It may still change until the release step that freezes it. Do not
  give a pre-release 0.5 host to real users: a later bundle may not run on it (RELEASING.md).

### What you write that Compose does not have

An ordinary screen needs only the changed imports (`dev.keliver.compose.*`) and, on the guest, the
`dev.keliver.compose-manifest` Gradle plugin, which the scaffolder adds. Each item below is for a screen or an app that
wants that one thing:

- `@OptIn(KeliverGuestClockedAnimation::class)` if you use `Animatable`; `@OptIn(KeliverExperimentalApi::class)` for
  `Shimmer`, `Modifier.pressSignal`, `ClipEntry.withPlainText` and a `drawText` without a measurer (#356, #338, #581,
  #576). `animate*AsState` needs no opt-in.
- An enum in `rememberSaveable` needs nothing: the build registers it (two rare cases are in docs/DEVICE_HOST.md). `keliver.savedEnums=false` in
  `gradle.properties` turns that off, and a build with a Kotlin compiler it does not fit goes on without it, with a
  warning that names the switch (#623). A class of your own needs a `Saver`, as in Compose.
- `FontFamily.named("Brand")` and `hostPainter("logo")` in place of `Font(R.font.…)` and `painterResource(…)`: a bundle
  carries no `res/` folder, so the host registers them by name (docs/MOVING_A_COMPOSE_SCREEN.md, section 4).
- `UiConfiguration.current.is24Hour` for the phone's 24-hour setting, which a native app reads from a `Context` (#603).
- Navigation: `KeliverNavHost` and `rememberKeliverNavController` in place of `androidx.navigation`, whose `NavHost` does
  not run in a guest. Routes are `@Serializable`, as Navigation asks too.
- Your own components: `@KeliverAppComponent`, with `@OptIn(ExperimentalKeliverAppComponentsApi::class)` (docs/USAGE.md).
- Named states for the editor: `@ScreenState` and `NamedState`.
- To make a screen editable: events written as calls on a bindings object (`onClick = { b.refresh() }`). The compiler
  does not need it; the editor does (docs/ADOPTER_NOTES_0.5.0.md).
- Prepared screens: `KeliverNavKind.simple`, `KeliverNavKinds`, `KeliverNavPrepare`, `Destination(route)`, the opt-in
  `@ExperimentalKeliverNavApi`, optionally `paneTitle`, `rememberPerVisit`, `rememberSaveablePerVisit` (for what a
  person typed), `Modifier.revealsPrepared(kind)` on a row,
  `Modifier.revealBack()` in a loading look with its own back button, and `KeliverNavIdle`.
- The cached first frame: `Modifier.cachedFrame(...)`, `cached()` and `notCached()`.
- Retained back stack: `LaunchedOnReturn`, `LaunchedWhileVisible`, `LaunchedOnceShown`.
- Your data and native code: `KeliverHttp` for your API (`HostHttpFailed`, `withRequestTimeout`, `withRequestProgress`), `KeliverStorage` for
  values on the device, and a bridge, one annotated interface, for anything else native, wired into the hosts and the
  editor by one line, `"bridgeModules"` in `keliver.portal.json` (docs/BRIDGES_HOWTO.md; #620). There is
  no `Context`, `viewModel()` or Hilt in a guest.

### What does not work, or works differently

From docs/KNOWN_BUGS.md unless another source is named.

- **Some Compose does not compile in a guest**, and the error names the alternative (each catalog page's "Not supported"
  list). The ones you are most likely to meet:
  - layout: `Layout {}`, `Modifier.layout`, alignment lines of your own, window insets read as numbers;
  - touch and scrolling: `pointerInput`, nested-scroll connections of your own, `Modifier.scrollable` over a state other
    than a `ScrollState`, an `Indication` or `InteractionSource` of your own;
  - text: an `inputTransformation` or `outputTransformation` (use a `String` or `TextFieldValue` field with a
    `VisualTransformation`), measuring text with `TextMeasurer.measure()`;
  - themes and images: `dynamicLightColorScheme` and `dynamicDarkColorScheme`, `rememberAsyncImagePainter`;
  - windows: a `PopupPositionProvider` of your own, the search bars around a `SearchBarState` (write
    `SearchBar(inputField, expanded, onExpandedChange)`);
  - the phone: reading the clipboard, a `Context`;
  - Compose's experimental FlexBox, Grid and Style.

  (U48, U77, U78, U86; #338, #429, #455, #580, #581, #584, #594, #612.)
- **Your screen code answers a moment later.** It runs beside the host, so an answer takes one round trip, normally a frame
  or two. A text formatted in `onValueChange` shows first as typed, then formatted. With a `VisualTransformation` of your
  own, one or two characters of the same kind typed or deleted at the end are right at once; after a paste, or the first edit in the middle, separators can be
  in the wrong place for that moment, and in a field that hides characters the new ones are masked or missing (U89, which
  also names the rare filter that shows one in the clear: for a secret take `PasswordVisualTransformation`). A
  `collectIsPressedAsState()` changes a little after the touch, while the ripple, which the host draws, does not wait
  (#584, #585). In a rare case a busy app
  that clears a field gets its text back (U87), and a key typed while your code edits a `TextFieldState` can be lost
  (U74).
- **What a screen saves has limits.** At most 128 KB for one screen area and 256 KB together. Nothing is kept across an
  update of the bundle, and nothing on iOS after the system ended the app, as in Compose Multiplatform (#596).
- **Back on iOS** is a swipe from the leading edge. It works when the finger lifts; no picture follows the finger. Give
  each pushed screen a back button: people look for one (#598).
- **A picker's `selectableDates` is asked ahead of time**, 24 months first; write the rule in a `remember` (U86). **A sheet's
  `confirmValueChange` is asked ahead too**, when the sheet opens and again whenever its answer may have changed: let it only
  read and write Compose state, and do other work in `onDismissRequest` (docs/ADOPTER_NOTES_0.5.0.md) (#622).
- **A frame of lag.** A visual that follows a drag reads guest state, which changes at least one guest frame after the
  finger moved. An `AnchoredDraggableState`'s offset read inside `Modifier.offset { … }` follows the drag on the host
  (#497); read anywhere else it is a frame late. A custom slot that branches on a host-owned field lags a moving
  gesture by one frame (U64, U51).
- **Accessibility answers are dropped.** A guest's `true` or `false` from a semantics action is not sent back. Leave an
  action out when it cannot be done (U54).
- **Leaving content stops updating.** In `AnimatedContent`, the old content keeps its host animation but no longer
  follows the guest's state while it leaves (U53).
- **Value lambdas must stay simple.** Keliver reads `progress = { … }`, `offset { … }` and `graphicsLayer { … }` once
  and replays them on the device each frame. Keep them to simple arithmetic: anything else fails in a debug build and
  shows the starting value in a release build (U57). Each animated value costs guest time on an opening screen; the
  figure for a phone is an estimate, not a measurement (U61).
- **Rich text, defaults and drawing have gaps.** `platformStyle` carries no field, `Color.toString()` prints
  differently, and a few `*Defaults` constants do not cross (U58, U60).
- **The editor draws some things as boxes.** A component of your own whose body is host Compose shows as a box with
  its name, except the migration tool's `StyledText` recipe (U83). A Compose-shaped component is drawn by expanding its
  body, also when it forwards `modifier` to one widget or takes a `Color`, `Dp`, `TextUnit` or `Shape` parameter; a
  modifier forwarded to two widgets, or a `Brush`, `PaddingValues`, `TextStyle` or state parameter, stays a box
  (#511, #515). The made-up root of a file whose root it cannot
  name is selectable and shows an inspector with inert controls (U71).
- **Slower than native on a slow phone.** The goal is a first response within one frame and a destination within a
  provisional 100 ms on a Galaxy A12 (docs/PLAN_2026-11.md). On that phone on 2026-12-26 a simple screen that was not
  prepared showed its data 189 ms after the tap, a heavy one after 477 ms, and a prepared simple one after 135 ms (the table under
  "Experimental" above); a native one took 28 ms on 2026-12-24 (docs/nf5-b5/BIND_GAP.md). A cold start's first list came about 1.1 s after native's on 2026-12-05
  (docs/SHOW_BEFORE_COMPUTE.md, section 0). Typing in the new text fields and the security round (#652
  to #675) have not been timed on a phone.
- **Size.** Measured on 2026-12-29 on the code of this release, against an app that draws the same three small screens with Compose
  alone (docs/SIZE_OPTIONS.md has the method):

  | | Compose alone | with Keliver 0.5 | more | the budget |
  |---|---|---|---|---|
  | Android, arm64 release APK | 1.40 MB | 5.27 MB | **3.87 MB** | 2.5 MB |
  | iOS, stripped arm64 executable | 21.9 MB | 43.2 MB | **21.2 MB** | 5 MB |
  | iOS, the same packed, about its part of a download | 8.0 MB | 13.9 MB | **5.9 MB** | none |
  | iOS, both with the `smallBinary` option a new host has, stripped | 19.7 MB | 36.1 MB | **16.4 MB** | none |
  | iOS, the same packed | 7.3 MB | 12.0 MB | **4.7 MB** | none |
  | the screens' bundle, as it is / packed | - | 2.77 / 1.15 MB | - | 2.5 MB / none |

  All three budgets are missed; the project's owner accepted that for 0.5.0. An app that already uses Compose's text fields, sheets
  and lists has a part of the iOS code anyway (about 7.5 MB of the 21 are Compose's own). The optional pickers and overlays add
  0.18 MB on Android and 2.8 MB on iOS (0.8 MB packed).
- **Speed against the 0.5 line of a month before.** On a Galaxy A12, charging, the 2026-11-26 build and
  the one of 2026-12-26 (before the security round) in turn, medians: a
  cold start to data 1 to 2 % later, a light screen's data 8 to 13 ms later, a heavy one's 27 ms sooner, back 0 to 4 ms later. In
  a fast fling 77 refreshes of about 870 are missed against 51.5, but frames over 33 ms fell from 14.6 % to 7.9 %.
- **iPhone.** The check app was walked through on an iPhone 13 on 2026-12-26 and 27, release build, by a program that taps and swipes:
  every row passes. Medians: the stored bundle's code is loaded 101 ms after the host starts, and a screen's first frame comes 76 ms
  after the tap that opens it. No earlier numbers exist to compare with. Not tried by hand: how scrolling and gestures feel, VoiceOver.
- **A few things differ in silence**, most of them in prepared screens and in themes inside a screen: the list, with what
  to write instead, is in docs/ADOPTER_NOTES_0.5.0.md, "What is not in 0.5.0".

### The legacy widgets

The 0.4 widgets (`keliver-material-*`, `keliver-layout-*`, with their editor pieces) are **not published at 0.5.0**.
Version 0.4.1 stays on Maven Central, and an app on 0.4 keeps working on its 0.4 hosts. The 0.5 line is generated-only
(decided 2026-12-12): its root has no legacy group, and a 0.5 host skips or refuses a bundle without a
`keliver.compose` level, so legacy screens do not run on a 0.5 host. The migration tool above is the way across. The
legacy modules stay in the repository, unpublished unless built with `-PkeliverLegacy`. When they are deleted is not
decided.

## 0.5.0: the running log

One entry per change, with its pull request. The block above is the summary. An entry says what was true when its pull
request merged; where a later one changed it, the later entry holds. #222 to #431, #520 to #553, #557, #558 and #579
are in the groups below; #432 to #519, #555 to #651, the security round (#652 to #675) and #669 are in the sections at the end of this log. Docs-only pull requests (#524, #525, #527) have no entry.

**Window insets and unknown values (#579).** `WindowInsets` and its `*Defaults` insets, `only`/`union`/`add`/`exclude`,
`asPaddingValues()`, the inset modifiers and `contentWindowInsets`/`windowInsets` compile; `UiConfiguration.fontScale` and
`LocalDensity.current` are readable in a guest; 0.5 hosts are edge to edge (step 7 above), and `keliver-init` and
`keliver-new-screen.sh` write screens that keep clear of the bars. No value decoder throws in a host: a newer guest's form
is reported once and a harmless value drawn (docs/COMPOSE_GENERATOR_DESIGN.md §46).

**What a host cannot read is harmless.** Unknown keys of a wire object are ignored; unknown names and roles give a reported
default or none; an unreadable animated reference does not animate; numbers Compose refuses (corner percent over 100,
negative padding, zero weight, `maxLines = 0`, negative `steps`, a negative line height or list index, a one-colour
gradient, a reversed slider range) are clamped, replaced or left out; the canvas says what it could not read (§46).

Built with Kotlin 2.4.21 and the Keliver fork of Zipline 1.28.0 (`dev.keliver.zipline`
1.28.0-keliver.3; #222, #303, #294, #340), AGP 9.3.3, Gradle 9.7.1 and Compose Multiplatform 1.12.2
(#234, #300). An app on 0.5.0 needs:

- **Kotlin 2.4 or later**: the libraries are Kotlin 2.4 klibs. Zipline comes in as **the
  Keliver fork of Zipline 1.28.0 (`dev.keliver.zipline` 1.28.0-keliver.3)**: same artifact names
  and packages, Gradle plugin id `dev.keliver.zipline`. Use it instead of `app.cash.zipline`, never
  both: the fork's modules declare upstream's capabilities, so Gradle refuses a classpath with both
  (#294).
  Build guests with **Kotlin 2.4.21** or later: 2.4.20's Kotlin/JS production links did not
  minify member names (KT-89449). On one guest (the three-way screens) 2.4.21 is 4.4% smaller
  (2.7% gzipped) in the `.zipline` bundle; with 2.4.20, code load was about 3% slower on the Mac
  JVM harness (#303).
- The Keliver fork of Zipline's Gradle plugin is built with Kotlin 2.4.21: on a build classpath
  with an older Kotlin Gradle plugin, Gradle raises it to 2.4.21 (#303).
- set **minSdk 23** for every Android artifact (AndroidX Compose 1.11 and later, and
  Zipline 1.28, need it).
- set **compileSdk 37** if it depends on a Compose module or the treehouse/Zipline modules:
  AndroidX Compose 1.12's and Zipline 1.28's AARs require it. Apps that use only the
  other modules are not forced to 37.
- drop **iosX64** (the Intel iOS simulator): it is no longer published.
- use **Compose Multiplatform 1.12.2** / **AndroidX Compose 1.12.1**. A per-app editor built
  on `portal-editor` (keliver-new-editor.sh) needs CMP 1.12 too (#234).
- build Android with **AGP 9.1.1 or later** on **Gradle 9.3.1 or later** and **JDK 17**:
  AndroidX Compose UI/foundation/material 1.12.1 declare minAndroidGradlePluginVersion=9.1.0
  and minCompileSdk=37 in their AAR metadata, and compileSdk 37 needs AGP 9.1.1, which needs
  Gradle 9.3.1. Keliver's own build uses AGP 9.3.3 (lint 32.3.3) on Gradle 9.7.1; these are not
  requirements for apps (#300). `dev.keliver:keliver-gradle-plugin` and `keliver-tooling-lint`
  are Java 17 bytecode (AGP 9 and lint 32 publish only Java 17 variants); the libraries are Java
  11 bytecode (#234).
- `dev.keliver.lint` still expects `com.android.library`/`com.android.application` with
  `org.jetbrains.kotlin.android` or `kotlin.multiplatform`'s `androidTarget()`: on AGP 9 set
  `android.builtInKotlin=false` and `android.newDsl=false` (as Keliver's own build does) until it
  learns AGP 9's built-in Kotlin and `com.android.kotlin.multiplatform.library` (#234).

Also on 0.5.0, not requirements:

- **Recommended:** link guests with Kotlin's `Long` as a JavaScript BigInt (`-Xes-long-as-bigint`
  on the `js` executable). On the fork's engine it removes emulated `Long`, which was 38% of the
  guest's time in its hottest path (docs/GUEST_PROFILE.md). The scaffolders set it for a 0.5.0
  guest, and Keliver's own guests use it by default. A guest linked without it still runs (#294).
- One engine, `quickjs-2026`: bundles compiled by the fork load only on the fork's engine, and
  their signed index entries name it (#294).
- The tools zip's bundled development host runs only QuickJS 2026 from the first tools release
  after 0.5.0, and that release's scaffolders default to 0.5.x. An app on 0.4.x keeps tools
  0.3.18's host (#294).

Every multiplatform library's Gradle module metadata carries a constraint raising
kotlinx-coroutines-core to **1.11.0**. Compose runtime 1.11 still asks for 1.9.0, a
Kotlin 2.0 klib that calls a `SubclassOptInRequired` constructor the Kotlin 2.4 stdlib
dropped, so a JS/wasm executable that got coroutines only through Compose would fail to
link. No action is needed. The constraint applies on every platform, Android and JVM
included, for Gradle consumers: an app cannot pin coroutines below 1.11. (A Maven-only JVM
consumer sees it only as `dependencyManagement`, which Maven does not pass on; the link failure
it prevents exists only on JS/wasm, which always build with Gradle.)

Dependencies the libraries bring (#300):

- `androidx.collection:collection` 1.5.0 (CMP 1.12 publishes no
  `org.jetbrains.compose.collection-internal`) (#234).
- OkHttp 5.5.1 (HTTP/2 header cap, IP-canonical hostname checks, blocked eMudhra intermediates),
  Coil 3.6.3, okio 3.18.2, Ktor client darwin 3.6.1, kotlinx-serialization 1.13.0.
- kotlinx-serialization 1.13.0: JSON nested deeper than `maxNestingDepth` (default 400;
  experimental, set in the `Json {}` builder) throws `JsonDecodingException` instead of
  overflowing the stack.
- Coil 3.6.3 caches eligible non-2xx image responses (e.g. 404) and does not cache
  non-cacheable ones (e.g. 500).
- `keliver-image`, `keliver-material-composeui` and `keliver-ui-basic-composeui` declare okio
  (3.18.2) as an `api` dependency, so their Gradle consumers resolve okio 3.18.2 or later (not
  Coil's 3.18.1, whose base64 drops padding) even without keliver-treehouse-host.
- On iOS, `keliver-image` resolves ktor-client-darwin and ktor-client-core at the same version
  (3.6.1).

New:

- `keliver-nav`: `@ScreenState("name")` and `NamedState(route, fixtures)` declare
  a screen's named states next to it: a typed route plus an HTTP fixture set. The
  relay lists them at `GET /states` (`docs/PORTAL_USAGE.md`, "Named states") (#226).
  `@ScreenState` has BINARY retention by design: a device will find states through a
  generated registry, since Kotlin/JS has no runtime annotation reflection (#233). The
  registry and `open()` came in #323; opening a state on a device is still to come (ED3).
- `keliver-http-fixtures` (new module; jvm, iOS, js, wasmJs; Android uses the JVM
  artifact): the relay's HTTP fixture matching rules, shared so hosts can replay fixtures
  too (#224). `HttpFixtureSet`, `HttpFixtureEntry` and `HttpFixtureSelection.Match`/`Miss`
  have no `copy` or `componentN` (Poko classes), so later fields can be added compatibly;
  `requestKey` is opaque. `HttpFixtureRedaction` compares `additionalKeys`
  case-insensitively and leaves any body that is not a JSON object or array unchanged,
  byte for byte. Fixture files have an optional `redactedKeys` list (the extra sensitive
  keys they were recorded with); the matcher redacts the live request with them, so such
  values match on replay. New `HttpFixtureRedaction.isJsonContainer` and
  `sensitiveFormKey`; a fixture whose request holds an
  `application/x-www-form-urlencoded` body with a sensitive key is refused on load (#233).
- `keliver-treehouse-guest`: guests report where each composition ends to a host
  that binds `KeliverTrace` with `fun composed()` (M4's guest frame profile;
  `docs/DEVICE_HOST.md`, "The guest frame profile"). A host that binds no
  `KeliverTrace` gets no call and pays nothing (#237).
- `keliver-http-replay-debug` (new; debug builds only): `DebugHttpReplay` and
  `DebugHttpReplayProvider`, an in-process `HostHttpProvider` that replays reviewed HTTP
  fixture sets with the relay's exact-match rules (the recorded response, or a 424 miss)
  and never makes an outbound call. Add it with `debugImplementation` (Android) or a
  Debug-only dependency (iOS). Wiring and the release-build self-test:
  `docs/DEBUG_HTTP_REPLAY.md` (#232).
- keliver-nav: an experimental retained back stack (opt in with `@ExperimentalKeliverNavApi`).
  `KeliverNavHost(controller, retention, content)` and `KeliverNavRetainedStack(keys, retention, content)`
  keep up to `KeliverNavRetention.depth` (default 2) entries below the top composed and hidden by a
  `KeliverNavFrame`, so going back composes nothing in the guest and creates nothing on the host.
  Hidden entries see `KeliverNavEntryLifecycle.Hidden` (`keliverNavEntryLifecycle()`), their
  `BackHandler`s are disabled, and `LaunchedWhileVisible` runs polling, subscriptions and timers only
  while the screen is shown; a retained stack inside a hidden entry is hidden too (#259).
- keliver-compose: an experimental `LocalBackHandlersEnabled` (opt in with `@ExperimentalKeliverBackApi`).
  A `BackHandler` is enabled only while both its own `enabled` and this composition local are true (#259).
- keliver-nav: experimental host back for retained stacks (`@ExperimentalKeliverNavApi`).
  A `KeliverNavHostFrame` puts the stack in a host container that, on a system back press, shows the
  entry below in the frame of the press; the guest then pops to it (`KeliverNavHost` pops its
  controller; `KeliverNavRetainedStack(keys, retention, onHostBack, content)` calls `onHostBack`).
  A `BackHandler` enabled in the top entry still takes the press (#262).
- keliver-nav: `KeliverNavPreparation` and `KeliverNavPreparedStack` (experimental, `ExperimentalKeliverNavApi`):
  compose a screen while the finger is down and show it at the tap without composing it again (NF3). A prepared
  screen's effects run on press; on a host container the prepared entry is placed under the shown entries.
  keliver-nav exposes `keliver-runtime` as an `api` dependency (#265, #278).
- keliver-nav: `KeliverNavHost(controller, content)` retains the back stack by default where the app
  provides `LocalKeliverNavDefaults` (experimental): the host's retained container on a host that
  declares `keliver.nav.retainedContainer@1`, otherwise the guest frame, otherwise nothing (as before).
  Providing the defaults is app-wide: a covered screen stays composed, so effects that assumed a
  screen is composed again when shown (a `DisposableEffect` that sets a title or status bar, a
  "screen viewed" `LaunchedEffect`) no longer run on back; move them to `LaunchedWhileVisible` or
  `LaunchedOnReturn`, or opt the route out. Hosts nested in a screen do not inherit the defaults (#266).
- keliver-nav: `LaunchedOnReturn` (refresh when a screen is shown again) and `LaunchedOnceShown` (run once
  the screen is first shown; a prepared screen at the tap) (experimental) (#266).
- keliver-nav: results passed back: `KeliverNavResultKey`, `KeliverNavController.popWithResult`,
  `LaunchedOnResult` (experimental). Keys from the `KeliverNavResultKey(name)` constructor are compared by
  identity; `keliverNavResultKey<T>(name)` makes keys that are equal by name and type, so a key written where
  it is used still matches (#266, #271).
- keliver-nav: `KeliverNavController.replaceStack(routes)` for deep links (#266).
- keliver-nav: per-route retention (`KeliverNavEntryRetention.Retain` / `Dispose` / `Discard`) and
  `trimKeliverNavRetention()` for memory pressure (experimental) (#266).
- keliver-treehouse, keliver-treehouse-host: hosts declare optional features (`TreehouseApp.Spec.hostFeatures`,
  experimental; `AppLifecycle.Host.hostFeatures`); guests read them as `LocalHostFeatures` (keliver-compose,
  experimental). Guests see an empty feature set when the host declares none or its `hostFeatures` getter
  fails; a failing getter is reported once on the console. `AppLifecycle.Host.hostFeatures` is abstract, so a
  custom `AppLifecycle.Host` implements it (#266, #271).
- keliver-nav: `KeliverNavController.prepare` / `cancelPreparation`, `Modifier.prepareOnPress`, `KeliverNavPress` /
  `LocalKeliverNavPress` (experimental): compose the screen a tap opens while the finger is down, under
  `KeliverNavHost` with a retention, on a host that declares the press signal. The prepared screen's effects run
  on press (#278).
- Gate A prototype (unpublished): the `ExtraPress` modifier and the host feature `keliver.press@1`; the press waits
  inside scroll containers (`PressSignalTiming`, `LocalPressSignalTiming`); the generator's `scrollContainers`
  config (#278).
- `dev.keliver.generator.host-baseline-profile`, an opt-in Gradle plugin for the Android app (or library) module
  that adds baseline-profile rules for a schema's generated host code (host protocol, widget and modifier packages
  of the schema and its dependencies), from the codegen's new `--host-baseline-profile` output
  (`docs/DEVICE_HOST.md`, "Baseline profiles") (#290).
- New (experimental): the Compose-generated API's product modules (#313).
  - `keliver-compose-root-schema`, `-widget`, `-protocol-guest` and `-protocol-host`: the
    generated root `KeliverCompose`.
  - `keliver-compose-core-schema`, `-widget`, `-modifiers`, `-compose` and `-composeui`: its
    `core` group (Compose's foundation-layout, foundation, ui, material3 and animation, and
    Keliver's extras).
  - `keliver-compose-root-composeui`: `keliverComposeWidgetSystem(coil = …)` for Compose UI
    hosts (#327).
  - `keliver-compose-coil-schema`, `-widget`, `-compose` and `-composeui`: the optional `coil`
    group (Coil's `AsyncImage`). A host built without it passes no `coil`; a guest's
    `AsyncImage` is then reported as an unknown widget once and draws nothing, and the rest of
    the tree renders (#327).
  - `keliver-compose-values` is published for the first time.
  - The generated root has no legacy (`keliver-material`) schema. Tags and the wire may change
    until the 0.5.0 lock freeze.
  - The product's wire starts fresh: the `core` and `coil` groups' tags begin at level 1 with no
    history from the prototype, and the generated root's dependency tags (core 10, coil 17) are
    recorded append-only, so a regeneration that moves one is refused. Tags may still change until
    the 0.5.0 lock freeze (#329).
- keliver-compose: `KeliverHostFeatures` (experimental, `@ExperimentalKeliverHostFeaturesApi`),
  the names of Keliver's host features and what each requires (`missingRequirements`) (#316).
- keliver-treehouse-host-composeui: `TreehouseContent(…, backEnabled)` (experimental,
  `@ExperimentalKeliverBackApi`). While it is false, no back press reaches the content's guest
  (#316).
- `keliver-treehouse-host` logs one line naming its version when a `TreehouseApp.Factory` is
  created (`keliver-treehouse-host 0.5.0`; logcat tag `Keliver` on Android, standard output on
  iOS), so a device log shows which Keliver a host runs (#315).
- `keliver-nav` is also published for wasmJs (browser), so a Kotlin/Wasm editor can depend on it
  (ED2's prerequisite). Its js and jvm artifacts are unchanged (MS4-27, #318).
- `keliver-nav`: a generated `@ScreenState` registry (experimental,
  `@OptIn(ExperimentalKeliverNavScreenStateApi::class)`): `ScreenStateRegistry` and
  `ScreenStateEntry` list an app's named states as ordinary code (no reflection, so Kotlin/JS and
  wasm guests can use them); `open(screen, name, fixtureSets)` gives the state's `NamedState`,
  failing with a sealed `ScreenStateException`: `UnknownScreenStateException`,
  `MissingScreenStateFixturesException` or `StaleScreenStateRegistryException` (#323).
- `keliver-treehouse-host`: `EventListener.schemaMismatch(SchemaMismatch)` (experimental,
  `@KeliverSchemaMismatchApi`, a host-written marker; new kinds may be added), called once per code session for
  each distinct unknown widget, modifier, property, children or event tag (the per-occurrence
  `unknown*` callbacks are unchanged) (#330).
- keliver-compose: `KeliverHostFeatures.SCHEMA_MISMATCH_REPORTS_1` (`keliver.schemaMismatchReports@1`,
  experimental) (#330).
- `keliver-schema`: frame-rule annotations (`@Replayable`, `@AtOrigin`, `@NeverCached`,
  `@BlocksFrameWhenTrue`, `@StyleToken`, `@NotData`) for NF5's cached first frame. Nothing is
  replayable by default (#331).
- `dev.keliver.generator.protocol.host` generates `<Schema>FrameRules` for a schema set that uses
  frame rules, and checks a `<Schema>FrameRules.review.txt` list of the values a `Shell` frame keeps
  (`redwoodFrameRulesCheck`/`redwoodFrameRulesGenerate`; `redwoodSchema { frameRules { strict = true } }`
  fails the build until each is reviewed) (#331).
- Experimental guest API for the cached first frame (NF5): `Modifier.cachedFrame(policy, ready, paneTitle)`, `Modifier.cached()`, `Modifier.notCached()`, `FrameScope`, host features `keliver.cachedFrame@1` and `keliver.frameScope@1`; the host drops the reserved marker tags before widget dispatch. Nothing is emitted on hosts without the features (#334).
- Generated remote objects: guest proxies and host dispatchers for host-owned Compose state (PagerState, LazyGridState, SheetState, pickers, sliders, …) with `remember*` factories, settable primitives as `var`s, command failure and cancellation, and process-death restore; `TimeInput(state)` binds a `TimePickerState` to its widget (#337).
- Guest API (core): `dev.keliver.compose.KeliverExperimentalApi` (`Shimmer` and `Modifier.pressSignal` of keliver-compose-core-compose need `@OptIn(KeliverExperimentalApi::class)`) and the non-public marker `dev.keliver.compose.KeliverErrorStub` (#338).
- keliver-treehouse-host: `ChangeFolder` (experimental, opt-in `@KeliverFrameFoldApi`) folds a content's raw change batches into a snapshot of the cached-frame-marked subtree (NF5 A3a) (#341).
- keliver-treehouse-host: `FrameStore` (experimental, opt-in `@KeliverFrameFoldApi`), the cached-frame file format, `androidFrameStore` and `iosFrameStore` (NF5 A3b) (#344).
- keliver-treehouse-host: `FrameRecorder` (experimental, host only, opt-in `@KeliverFrameFoldApi` and `@KeliverFrameWidgetApi`), `FrameOrigin`, `TextLine`/`TextLines`, and `HostProtocolAdapter.widgetsUnder` (NF5 A3c) (#345).
- Call records: values built in the guest cross as the Compose call that built them (shared `values` lock, lock tags, explicit null kept apart from not passed, non-finite floats as strings), replayed by generated host code (`keliver-compose-calls`, `keliver-compose-calls-composeui`, Android included); host-owned state classes (scroll, drawer, slider, snackbar state) are not call records (#339).
- Recorded draw scopes: `Canvas`, `Modifier.drawBehind {}`, `drawWithContent {}` and `graphicsLayer {}` in the core group, written against Compose's own `DrawScope`/`GraphicsLayerScope` (generated, recorded in the guest on one shared recorder and replayed on the host); the host reports the laid-out size so `size` is real (inside `inset` too), and a block that never reads it draws in the first frame (0 differing pixels against Compose drawing directly). A host declares `keliver.recordedDraw@1` (`KeliverHostFeatures.RECORDED_DRAW_1`) to receive them; a replay skips and reports a command tag it does not know (#346).
- NF5 (A4a), experimental: `TreehouseContent` gains an overload taking a `FrameObserver` (input observer and the recorder's after-layout call); the generated renderers report `FrameOrigin` and `TextLines` while a recorder listens, and a recorded frame keeps only the list rows on screen (#347).
- compose: the core group generates `FlowColumn`, `BasicText`, `wrapContentSize/-Width/-Height`, the `required*` family, `sizeIn/widthIn/heightIn`, `defaultMinSize`, `aspectRatio`, `width/height(IntrinsicSize)`, `selectable`, `selectableGroup`, `toggleable`, `triStateToggleable` and `focusable`; new guest values `IntrinsicSize` and `ToggleableState` (#349).
- Remote objects (G2): `ScrollState.scrollTo`/`animateScrollTo` reach the host through the scroll modifier, each command run once even if the host state is re-made; `ScrollState` had no position fields in the guest then (they came with #580). `TextFieldState` (text, selection, set/clear/select commands) on the same runtime. A restorable field read by a screen no longer re-sends the state's property on every change (#350).
- Slots on the 14-kind classifier: nullable optional slots (present flag), slots with parameters, host-to-guest event arguments (K11) and `Scaffold`'s host-resolved `innerPadding`, with arithmetic (`calculateTopPadding()` …) through the host's report. Per-frame value lambdas (K12) and slots parameterised by host state (K7) are error stubs naming what the guest can do today. `IntSize` and `IntOffset` have one wire format, `[w,h]` (#351).
- Frame rules: `@Url`, `@PositionKey` and `@TextPaths` markers and generated known-property allowlists; a stored frame blocks any property the schema lists don't know (#354).
- NF5 A4b: `CachedFrameContent`, `FrameHandOff`, `FrameTap` (additive, opt-in `@KeliverFrameFoldApi`) (#355).
- Editor metadata: `optIn` and per-parameter `doc` in `<group>.editor.json`; the portal catalog reads every product group's metadata. (#353)
- **Compose API:** `Animatable` (guest clock) now needs `@OptIn(KeliverGuestClockedAnimation::class)` (compile error otherwise). Use `animateFloatAsState`, `animateDpAsState` or `animateColorAsState`, which the host animates at their `animated` parameters. (#356)
- **Host features:** `keliver.animationAudit@1` (`KeliverHostFeatures.ANIMATION_AUDIT_1`), for debug builds. With it, the guest reports once per call site an `animate*AsState` value that was read but did not reach a parameter the host animates (`1f - alpha`, a comparison, `Text(color = …)`). A composeui host routes the report to its mismatch channel. (#356)
- Tools/Build: `scripts/keliver-compose-size.sh --only ios` measures just the iOS Native and Product executables. (#357)
- `keliver-bridge-annotations` (new in 0.5.0) targets jvm, js, iOS and wasmJs (browser), so a browser editor can compile an app's bridge contract (MS4-24, #360); `keliver-bridge` also targets wasmJs. (#360)
- Icons are two groups: `icons-core` (in every host) and opt-in `icons-extended` (an app's allowlist, `keliverComposeWidgetSystem(iconsExtended = IconsExtended)`); core no longer carries icons. An icon the host does not have draws a placeholder and is reported once. `keliverComposeWidgetSystem` gains an `iconsExtended` parameter. (#362)
- Added: `LazyVerticalGrid`, `LazyHorizontalGrid`, `LazyVerticalStaggeredGrid`, `LazyHorizontalStaggeredGrid`, `HorizontalPager` and `VerticalPager` in the generated Compose API, with `GridCells`, `StaggeredGridCells` and `PageSize` (no item spans or sticky headers; #617 adds them). (#363)
- Material 3's `DrawerState`, `SnackbarHostState` and `PullToRefreshState` are available to guests as remote objects; public enums (`DrawerValue`, `SheetValue`, `SnackbarResult`, …) now cross by name in remote objects. (#364)
- Size and position callbacks (onSizeChanged, onGloballyPositioned, onPlaced, onVisibilityChanged) in the generated core API, with LayoutCoordinates as a snapshot (MS4-46). (#366)
- `Offset`, `Size` and `Rect` in the guest are Compose's own types (ui-geometry); host apps register font families and painters by name with `HostResources` for `FontFamily.named(…)` and `hostPainter(…)`. (#367)
- NF5: `@Report` schema annotation for events a host widget sends about its own state; generated `<Schema>FrameRules.reportEvents`; `RecordingRules.reportEvents` (required). (#368)
- NF5: generated `AsyncImage` renderers read only Coil's caches inside a replayed frame (`LocalFrameReplay`). (#368)
- NF5: `FrameHandOff` keeps focus out of the hidden live tree (nested focus groups too) and runs deferred updates when its composable leaves. (#368)
- Focus: `FocusRequester`, `Modifier.focusRequester/onFocusChanged/onFocusEvent/focusProperties/focusRestorer/focusTarget/focusGroup` and `LocalFocusManager` in the generated core group; host feature `keliver.focus@1`. (#369)
- Material 3 part 1 generated from Compose: ElevatedButton, FilledTonalButton, filled/tonal/outlined icon
  buttons and toggle buttons, ElevatedCard, OutlinedCard, selectable/toggleable Surface, assist/filter/input/
  suggestion chips (and elevated forms), VerticalDivider, Badge, BadgedBox, Small/Large/Extended FABs,
  indeterminate Linear/CircularProgressIndicator; determinate progress comes with MS4-51b (#377).
- Material 3 inputs in the generated API: `Checkbox`, `TriStateCheckbox`, `Switch`, `RadioButton`,
  `Slider(value, onValueChange)`, `TextField`/`OutlinedTextField` (on `TextFieldState` and `String`),
  `BasicTextField(state)` and the text-field `*Defaults.colors`. Segmented buttons, `Slider(valueRange)`/
  `Slider(state)`, `RangeSlider`, keyboard options and line limits were not in this step (#383); the entries below add
  them.
- `TimeInput` and the picker, sheet and tooltip states moved from core into the optional groups
  `material3-pickers` and `material3-overlays` (`keliverComposeWidgetSystem(material3Pickers = …,
  material3Overlays = …)`); apps that need them pass the factories. iOS Product −2.6 MB without them (#385).
- `ProtocolMismatchHandler.onStaleEventNode(id, tag)`: a host event for a node the guest has removed (default:
  ignored; the default adapter logs the first one) (#376).
- Guest proxies of host state classes (`DrawerState()` and 13 more; `SnackbarHostState()` too, until #594) now fail to
  compile with a message naming their `remember*` function; a proxy's enum field reads Compose's default before the
  host's first report (#388).
- Animation: `keyframes`, `repeatable`, `infiniteRepeatable`, `updateTransition` (`animateFloat`/`animateDp`/
  `animateColor`) and `rememberInfiniteTransition` (`animateFloat`/`animateColor`) in guest code, animated on the
  host (#387). A value of `updateTransition` whose target changes while it is still moving animates as Compose's
  `Transition` does: a non-spring spec is replaced by the interruption spring, it starts from the last frame with
  its velocity, and a settled value keeps its last velocity. References carry two new optional keys, `"tr"` and
  `"seg"`; a host built before them ignores both (#402).
- App components (experimental): annotate your own commonMain composable with `@KeliverAppComponent`
  (`dev.keliver:keliver-compose-annotations`, opt-in `ExperimentalKeliverAppComponentsApi`). The
  `dev.keliver.app-components` Gradle plugin generates its guest stub, host renderer, editor metadata and an
  append-only lock in your repository, and your root with your group at dependency tag 100. Requires a `jvm()`
  target on the component module. See docs/USAGE.md, "App components" (#393).
- Material 3 date and time pickers (`TimePicker`, `DatePicker`, `DateRangePicker`, `DatePickerDialog`,
  `TimePickerDialog`) in the optional group `material3-pickers`; sheets, dialogs, menus and search bars
  (`ModalBottomSheet`, `BottomSheetScaffold`, `AlertDialog`, `BasicAlertDialog`, `DropdownMenu`,
  `DropdownMenuItem`, `SearchBar`, `DockedSearchBar`) in `material3-overlays`. Core gains
  `CenterAlignedTopAppBar`, `MediumTopAppBar`, `LargeTopAppBar`, `BottomAppBar`, `NavigationBar`,
  `NavigationRail`, `NavigationRailItem`, `PrimaryTabRow`, `SecondaryTabRow`, `Tab` and `LeadingIconTab` (#395);
  and `ModalNavigationDrawer`, `DismissibleNavigationDrawer`, `PermanentNavigationDrawer`, `ModalDrawerSheet`,
  `DismissibleDrawerSheet`, `PermanentDrawerSheet`, `NavigationDrawerItem`, `SnackbarHost`, `Snackbar`,
  `SwipeToDismissBox` and `PullToRefreshBox` (with `DrawerState`, `SnackbarHostState`, `SwipeToDismissBoxState`
  and `PullToRefreshState`), and `Scaffold(floatingActionButtonPosition = FabPosition.…)`. An overload of a
  widget in `material3-pickers` or `material3-overlays` that is not generated is a compile error with a Keliver
  message again (it was an unresolved reference) (#403).
- Text-field input options in the generated API: `keyboardOptions` (`KeyboardOptions`, `KeyboardType`,
  `ImeAction`, `KeyboardCapitalization`) on `TextField`, `OutlinedTextField` and `BasicTextField` (both
  overloads); `visualTransformation` (`PasswordVisualTransformation`) and `keyboardActions` on the `String`
  overloads; `lineLimits` (`TextFieldLineLimits`) and `onKeyboardAction` (`KeyboardActionHandler`) on the
  `TextFieldState` overloads. A handler's `defaultKeyboardAction` / `performDefaultAction` runs on the host after
  the handler returns. `inputTransformation` and `outputTransformation` do not cross (they run on every
  keystroke); their errors name the guest's own filter in `onValueChange` (#400).
- Generated Compose API: widgets that extend their parent's scope generate with Compose's exact shape and
  resolve it as Kotlin does (the nearest enclosing scope): `SingleChoiceSegmentedButtonRow`/
  `MultiChoiceSegmentedButtonRow` with `SegmentedButton`, `NavigationBarItem` (core), and `TooltipBox`/
  `PlainTooltip`/`RichTooltip` with `TooltipState` (material3-overlays) (#401).
- The generated API carries a compatibility level per group: generated `ComposeApi` constants (`KEY`, `LEVEL`)
  for each group, the values lock and an app's components. The `dev.keliver.compose-manifest` Gradle plugin
  writes `keliver.compose` into a guest's signed Zipline manifest from them, and fails the build when a known
  generated-group klib is on the guest's JS classpath, or a key named in `keliverComposeManifest { requiredKeys }`
  (or `100`, when `dev.keliver.app-components` is applied to the module), has no item. A guest that does not
  apply the plugin is not covered yet (KNOWN_BUGS U50) (#404, #407).
- `KeliverHostFeatures.compose(key, level)` and `isComposeLevel(name)`, the host-feature names a host declares
  its generated groups' levels with (#404).
- Guest `Modifier.semantics {}`, `clearAndSetSemantics {}`, `testTag`, `contentType` and `progressSemantics`
  (`contentDescription`, `stateDescription`, `role`, `heading`, `traversalIndex`, …) (#405). Semantics actions
  (`onClick`, `onLongClick`, `customActions`, the scroll, page, text and fill actions, `toggleableState`) are
  answered `true` by the host and sent to the guest as events: the guest's Boolean is dropped, so leave an action
  out when it cannot be performed; an event for an action that has gone is dropped. `FillableData` (text).
  `ExtraSemantics` (tag 511) gains `actions` and `onAction` (#410).
- Guest `PullToRefreshDefaults.Indicator` (with `color`/`containerColor`) in `PullToRefreshBox`'s `indicator`
  slot; `NavigationDrawerItem(shape, colors)` and `NavigationDrawerItemDefaults.colors(...)`;
  `SwipeToDismissBox(onDismiss)` and `rememberSwipeToDismissBoxState(initialValue)` (#408).
- Known difference (U51): a custom slot that branches on a remote state's observed field lags a moving gesture
  by one frame; use the host widget for a visual that must track it (#408).
- Added `WideNavigationRail`, `WideNavigationRailItem` and `rememberWideNavigationRailState` to the generated
  Compose API (core); `NavigationItemIconPosition` (Start/Top) as a recorded call (#411).
- Slider's `valueRange` and `RangeSlider(value, onValueChange, valueRange, steps)` are generated (a float range
  crosses as `FloatRangeWire`; the guest uses Kotlin's own `ClosedFloatingPointRange<Float>`) (#414).
- Guest scopes (`RowScope`, `ColumnScope`, `BoxScope`, `FlowRowScope`, the lazy item scopes) carry Compose's DSL
  markers: an outer receiver behind an inner scope of the same marker is a compile error in a guest, as in
  Compose (#414).
- `AnimatedContent` and `Crossfade` in the generated core group, on the host's real
  `AnimatedContent`/`Crossfade`; host feature `keliver.animatedContent@1` (#415).
- `*Defaults` constants (`ButtonDefaults.IconSize`, `SwitchDefaults.IconSize`,
  `FloatingActionButtonDefaults.LargeIconSize`, `InputChipDefaults.AvatarSize`, the `…ContentPadding` values, …)
  are available to guest code with Compose's values and deprecation warnings (#417).
- Debug-only audit for animated values on open: a guest whose host declares `keliver.animationAudit@1` gets one
  advisory when more than two animated values (`animate*AsState`, `updateTransition`,
  `rememberInfiniteTransition`) are first composed in one pass (the threshold is provisional). `animate*AsState`
  call sites keep their wire reference between recompositions, about 6% off a first composition of animated
  rows in QuickJS. No wire or API change (#421).
- Material 3 carousels: `HorizontalMultiBrowseCarousel`, `HorizontalUncontainedCarousel`,
  `HorizontalCenteredHeroCarousel` with `rememberCarouselState` (commands `scrollToItem`, `animateScrollToItem`;
  fields `currentItem`, `canScrollForward`, …) and the scope's `maskClip`/`maskBorder` (#419).
- `Text(AnnotatedString)` and `BasicText(AnnotatedString)` in the guest, with `buildAnnotatedString`,
  `withStyle`, `withLink`, `LinkAnnotation.Url`/`Clickable`, `TextLinkStyles` and `InlineTextContent`
  (`appendInlineContent`); link listeners run in the guest; core lock level 26 (widgets 122, 123),
  `ExtraInlineContent` (507) (#420).
- `LinearProgressIndicator(progress = { … })`, `CircularProgressIndicator(progress = { … })`,
  `Modifier.offset { … }` and `Modifier.absoluteOffset { … }` in the generated Compose API. The guest probes the
  lambda once and the host evaluates its form each frame (a straight line, clamps and up to 4 corners of one
  animated value, `roundToInt()` of a line), so nothing crosses while the animation runs. A lambda the host
  cannot evaluate fails at its first composition with a message naming the alternative in a debug build (its host
  declares `keliver.animationAudit@1`); a release build draws its value at rest and reports once (MS4-51b,
  design §37; known limits in KNOWN_BUGS U57) (#422).
- `ExposedDropdownMenuBox`, `ExposedDropdownMenu` and `Modifier.menuAnchor` in
  `keliver-compose-material3-overlays`; `TooltipDefaults.rememberTooltipPositionProvider(positioning)`;
  `TooltipAnchorPosition` and `ExposedDropdownMenuAnchorType` in the widget API; new module
  `keliver-compose-material3-overlays-modifiers` (#425).
- `Modifier.semantics { verticalScrollAxisRange = ScrollAxisRange(…); horizontalScrollAxisRange = … }` in the
  guest, for custom scrollers (TalkBack/VoiceOver scroll forward/backward); the range is a frame behind the
  guest's state (#426).
- `Modifier.draggable` with `rememberDraggableState` (deltas, start and stop reach the guest as events;
  `onDragStarted`/`onDragStopped` run in the composition's scope); `rememberScrollableState`/`Modifier.scrollable`
  and guest `NestedScrollConnection` implementations are compile errors that name the alternatives;
  `Modifier.nestedScroll` accepts host-resolved connections (#429).
- Frame rules for the draw-scope and semantics text paths: `@TextPaths` is allowed on a `String` that holds JSON
  (`"@scope"` for a recorded scope block, `"@json:<path>"`; a path starting with `@` on a non-String is refused).
  `drawBehind`, `drawWithContent`, `graphicsLayer` and `Modifier.semantics {}` are `@Replayable`. A `Shell` frame
  replaces every string of a recorded block except the recorder's code arguments (`pathData`, `fontFeatureSettings`,
  `mask`, the `inf`/`-inf`/`NaN` sentinels), drops the progress-bar range command (935), and a replayed frame offers
  no semantics action. Wire unchanged (#521).
- Per-frame forms over three host values: a `graphicsLayer {}` setter or a per-frame lambda may follow one or two of
  three host values (`in3`), and `Modifier.offset { … }` over two values binds (`rnd`: a rounded sum, product or
  shifted product). Wire version 2: no new version, existing forms byte-identical, no lock change. A lambda that
  follows all three values, or that only looks separable, is refused (`NOT_SEPARABLE`); an offset over a NaN draws
  its fallback. A new form kind after 0.5.0 needs a wire version bump (#523).
- keliver-compose-values: the per-frame probe recognises a form 2 to 3 times faster on the Mac (the same forms for the
  nine harness lambdas) and remembers the forms it has seen; a remembered form is verified against the lambda on its
  next open and any miss recognises in full. Additive `PerFrameProbeStats` members (`@KeliverGeneratedApi`):
  `profiling`, `phaseReport`, `phaseReset`, `memoHits`, `memoMisses`, `memoLastMiss`, `memoClear`, `memoEnabled`. The
  first open of a three-value or rounded form is estimated at 0.5 to 0.7 s on the A12 (the Mac's time at 12 times;
  not run on the phone) (#541; KNOWN_BUGS U57).
- Core extras: `ExtraEntrySection` (tag 510, extras level 5; `contentEpoch` Int, one children slot,
  `@Replayable`). The retained container's entry provides a registry; a section joins it when composed under the
  entry. An entry with a declared state takes effect only when the chrome root and every registered section carry
  its epoch; else it stays `Pending`. A section inside a lazy item is not covered: sections are declared on the kind
  (#526).
- Generated core API: `Modifier.animateItem(fadeInSpec, placementSpec, fadeOutSpec)` on the list, grid and staggered
  grid item scopes. An explicit `null` crosses as `AnimationSpecWire.ExplicitNull`. Core lock level 30 to 31. A bundle
  built at level 30 on a level-31 host throws `MissingFieldException`, and the compatibility gate admits it (30 is
  not above 31): accepted until the freeze reset, as no published host or bundle has level 30 (KNOWN_BUGS U67) (#528).
- keliver-nav (experimental, `@ExperimentalKeliverNavApi`): prepared screens, the simple kind.
  `KeliverNavKind.simple<R, A>(id, match, paneTitle, dataArrives, samples, revealable) { route: A? -> … }`,
  `KeliverNavKinds`, `KeliverNavHost(controller, kinds, content)`, `KeliverNavPrepare(controller, kind)`,
  `KeliverNavController.discard(kind)`, `KeliverNavKindFrame`, `KeliverNavEntryState`, `KeliverNavDataArrives`,
  `LocalKeliverNavEntryLoopContext` (under `@KeliverNavTestingApi`, outside the frozen API). A kind has its own composition under the
  container entry, prepared one call per frame, and is bound in place at the tap (one snapshot write of the route and
  the epoch). Effects that wait (`LaunchedEffect`, `produceState`, `collectAsState`, `snapshotFlow`) start after the
  bind; a `DisposableEffect` or `SideEffect` body runs at prepare time. A tap during a preparation, or with nothing
  prepared, composes inline. Active only on a host that declares `keliver.nav.retainedContainer@2` with a retention
  of depth 1 or more; elsewhere nothing new is emitted and an app that declares no kind is unchanged. New module
  `keliver-nav-core-frame` (`CoreKeliverNavFrame`, the stock core-schema frame). API additions only (#542;
  docs/nf5-b2/S1_USAGE.md).
- keliver-nav (experimental): `KeliverNavPreparationGate` (`maySpendCall`), `KeliverNavController.preparationGate`,
  `pendingCalls`, `discardAll(KeliverNavDiscardReason)`; `KeliverNavListener` (`prepareCall`, `preparedDropped`,
  `prepareTooSlow`, `parked`, `disposed`) with `KeliverNavDropReason`. The show effects of a kind are per visit:
  `LaunchedOnceShown` once per visit and never for the shell, `LaunchedOnReturn` never on a visit's first show,
  `LaunchedWhileVisible` per visit. A call longer than twice the limit marks the kind `tooSlow` (#545), until the app
  returns to the front (#621).
- keliver-nav (experimental): `KeliverNavIdle(ready, quietMillis = 300, maxReprepares = 3, maxWaitMillis = 1000,
  memoryHoldMillis = 60_000, maxTapReprepares = 10)`, an idle gate for prepared kinds, installed by one line
  (`controller.preparationGate = KeliverNavIdle(…)`), plus `KeliverNavListener.preparedAgain` and `reprepareStopped`.
  It waits for `ready` and for 300 ms in which the guest changed nothing (1 s at most). The host's touch-down,
  background and memory signals came with #560 (#548).
- keliver-nav (experimental): `KeliverNavDefaults` chooses a `KeliverNavKindFrame` host frame on a host that declares
  `retainedContainer@2` as well as `@1` when `hostFrameFeature` is left at its default, so an app names no host
  feature. A kind that is declared but can never be active is reported once in debug (`println` and
  `kindController.debugErrors`) with the reason and the fix; a composition bound to no host stays silent. No API
  change (#547).
- Reveal wire, core extras level 6: `ExtraRetained` gains `revealAnswers` and `revealAck` (JSON in a string) and the
  events `reveal(Int, String)`, `cancelReveal(Int)` and `revealLive(Int)`, all with defaults. Host feature
  `keliver.nav.reveal@1` (`KeliverHostFeatures.NAV_REVEAL_1`, requires `retainedContainer@2`; the 0.5
  templates declare it since #560). keliver-nav: `KeliverNavRevealFrame`,
  `KeliverNavRevealStackParams`, `KeliverNavRevealWire`, `KeliverNavRevealEvents`; `CoreKeliverNavFrame` implements
  the frame. A guest with kinds inactive answers every `reveal` with `Decline(noNavigation)`. The host's
  `RevealStateMachine` and the reveal's limits are internal. A host below level 6 refuses bundles built on it, as at
  every level. Decided: a reveal does not survive a recreation of the activity or the scene (#549).
- keliver-compose-core-composeui: the retained container draws the reveal the state machine holds: the entry shown
  at the tap is inert, input follows what is drawn, a finger that was down at the tap never clicks, and a default
  indicator is drawn in a layer beside the entries. Nothing public; unreachable until a host declares
  `keliver.nav.reveal@1` and a row is marked (#550).
- keliver-nav (experimental): `KeliverNavKind.paneTitle` is emitted on the bound root of a kind
  (`KeliverNavKindFrame.EpochRoot(epoch, paneTitle, content)`), and a screen reader announces it once per visit; never
  for the shell or a parked entry. The container gives an inert shell one node in semantics (a progress indicator and a
  polite live region from 500 ms, with a `dismiss` action), and gives focus back to the exact field after a cancel, or
  to nothing. An app without reveals pays nothing (#551).
- Reveal on click, core extras level 7: `Modifier.revealsPrepared(kind)` (keliver-nav-core-frame, experimental, an
  ordinary modifier function) marks a row or a widget's own `onClick`; the wire carries it as `ExtraRevealsPrepared`
  (519) on the row and `ExtraEntryKind` (520) on the retained entry (only where the host declares
  `keliver.nav.reveal@1`). On a marked click the host takes a reveal token, draws the entry and sends `reveal(t, key)`
  and the click in one task (`EventBatch.together`, `@RedwoodCodegenApi`). A click that arrives while an entry is
  inert is dropped; the guest binds the entry the reveal names. A host without the feature draws and clicks as before
  (#552).

Changed:

- keliver-tooling-codegen: **this changes the generated API of any schema with no widgets or
  modifiers of its own and at least one dependency (a root of groups):** its widget system takes
  each group as nullable and needs an `absentWidget`, and its host protocol reports an absent
  group's widgets as unknown, once per tag. Every other schema's generated code is unchanged
  (#327).
- `keliver-leak-detector` on wasmJs: `LeakDetector.timeBasedIn` returns a working
  detector, as on js; it uses JS `WeakRef`, and the
  engine's `gc()` when exposed. Without an exposed `gc()` it relies on the engine's own
  collection, so a short `leakThreshold` can report objects the browser has not
  collected yet (#231).
- Generated Compose API (prototype, `keliver-compose-gatea-composeui`): during a fling a lazy list reports to the guest only the window it will come to rest at, predicted from the platform's own default fling, so the guest no longer composes windows the list has left (NF1) (#258).
- Generated Compose API (prototype): rows the guest has not composed yet are drawn as placeholders (never blank, hidden from screen readers) at the measured size of the guest's rows, instead of empty 48 dp spacers (#258).
- Generated API (prototype): a lazy list's first window is sized from the largest viewport the host reported
  for that place in the composition, instead of a fixed 15 rows (`LazyWindowSizing`) (#265).
- Gate A prototype (`keliver-compose-gatea-composeui`): a host back on a retained stack does not recompose the
  entries' content; `LocalHostBackDispatcher` is a dynamic composition local (#276).
- Gate A prototype: generated host renderers hold one Compose snapshot state per widget instead of one per
  property, which cuts the state reads Compose scans after every change (NF1) (#280).
- `keliver-treehouse-host` ships a baseline profile (`baseline-prof.txt` in its AAR) for the library code between
  the guest's change batch and the screen: Keliver's treehouse, protocol and widget packages, Zipline, and the
  kotlinx.serialization packages that decode the batch. After a Play install or update, those first cold starts
  run that code compiled. On a Galaxy A12, as shipped, the data frame's end moves from 2,921.5 to 2,566.5 ms, and
  the guest's composed → frame end from 365 to 223.5 ms. It costs about 1.7 MB of compiled code on the phone
  (THREE_WAY_BENCHMARK.md, "NF4: composed to drawn") (#286). An app can leave it out (see the tools bundle's
  `keliver.hostBaselineProfile`, below) (#290).
- Guest API (core): every public declaration of the included Compose packages that has a guest type for its receiver and is not generated is now a compile error that names the alternative, not "unresolved reference"; FlexBox, Grid and Style say they come in a 0.5.x once Compose stabilises them (#338).
- keliver-tooling-schema: the frame-rule parser refuses a `@NeverCached` property that is neither nullable nor has a default value (NF5 A3a) (#341).
- Zipline fork 1.28.0-keliver.2 (published 2026-11-29; Keliver's own dependency moved to it in #340):
  `libquickjs.so` ships without debug information (1.1–1.6 MB less per ABI, 1.6 MB on arm64-v8a;
  49–63% smaller) (#332).
- A guest's `animateFloatAsState`, `animateDpAsState` and `animateColorAsState` now read as the exact target
  (`if (alpha == 0f)` and `== target` behave as in Compose). A read is matched to the parameter it is passed to
  through a per-frame read log (Q3). A value read in one frame and passed in another no longer animates, and a
  debug host that declares `keliver.animationAudit@1` reports it (#380).
- Removed: `AnimatedReferences` (`keliver-compose-values`) and `untag` (`keliver-compose-core-compose`), both
  generated-code API, replaced by `AnimatedReadLog` (#380).
- Size: `scripts/keliver-size-linkmap.sh` attributes an iOS link map by package; the generated host creates
  remote-object state per class (`hostPagerState`, …), so a renderer links only the state classes its
  parameter can take (iOS −0.25 MB, Android −33 KB measured). No API or wire change (#379).
- `TooltipDefaults` is declared by `keliver-compose-core-compose` (was `keliver-compose-values`; same package and
  members) (#425).
- keliver-nav (experimental): `KeliverNavKindFrame.KindEntry` gained a `kind` parameter (#552) and
  `KeliverNavKindFrame.EpochRoot` gained `paneTitle` (#551); a custom `KeliverNavKindFrame` implements both.

Fixed:

- keliver-compose-core-compose: a lazy list, grid, pager or carousel no longer leaves its last visible item a
  placeholder when the host's first viewport report equals the guest's assumed first window. The first load composed
  the items before the end of the preload, and a report that wrote equal values changed nothing the composition read.
  The window now bumps a snapshot counter when the loaded window does not cover the report; a covered report
  recomposes nothing. Visible before the fix: a grey placeholder for the last visible row or page of the first
  screen when the viewport was exactly 3 pages or 16 rows or cells (KNOWN_BUGS U66) (#536).
- The host's protocol adapter releases its widget system when closed, so iOS widget factories are not kept alive
  after a screen closes (upstream Redwood #2899) (#297).
- A lambda modifier (`Modifier.clickable { … }`, press signal, size and focus callbacks, `toggleable`) whose
  captured value changed kept calling the old lambda; the new one now reaches the widget with no extra protocol
  traffic. A changed `enabled`/`selected`/`state` on a click modifier now reaches the host (#389).

Build:

- CI runs `ziplineApiCheck`, `redwoodApiCheck`, `spotlessCheck` and the Gradle plugin's `validatePlugins`. The
  Zipline service dumps and keliver-material-schema's schema API (`keliver-api.xml`) are committed, so an
  incompatible guest/host service change or a reused widget tag fails the build (#302).
- CI keeps Kotlin/Native's compiler caches for the iOS simulator between runs, saved from main, and the
  Build job's debug simulator links always run there (never from Gradle's build cache), so the saved set
  is complete. `gradle.properties`' `kotlin.native.cacheKind=none`, which does nothing since Kotlin 2.3.20,
  is gone (#322, #328).
- Generator: each group's staleness check covers only its own files; the editor canvas interpreter is
  one generated file per group plus a generated dispatcher; `generateComposeApiEditorRender` and
  `checkComposeApiEditorRender` tasks (#333).
- Same-source corpus generated per lock entry (core, icons-core) with a pixel oracle on the JVM and the iOS
  simulator (nightly, and on PRs that touch what it checks), a host-fault canary and a per-API coverage
  report (#373).
- Google's Compose samples (695) vendored as the realistic same-source corpus, with an expected-status manifest
  (a ratchet: 139 compile as guest code after #403) and a probe that lists newly compiling samples; a semantics
  oracle beside the pixel oracle (native and guest unmerged semantics trees compared over the generated corpus
  and the compiling Google samples); coil's `AsyncImage` has a same-source set of its own (a fake image loader,
  0 differing pixels), and the generator's config gains `corpus.coveredBy` for samples that live in another
  module's tests (#397).
- Spotless names ktlint's code style (`intellij_idea`), so a pull request's check is as strict as main's (#391);
  Tooling test modules fork a fresh JVM every four test classes (#376).
- ktlint's `condition-wrapping` rule is disabled by name, so `spotlessCheck` gives the same verdict in every JVM
  (#431).
- The reference app's seven named states are compared with checked-in golden pictures and accessibility trees on the
  Android emulator (`ReferenceAppGoldenAndroidTest`, #529) and on the iOS simulator (`ReferenceAppGoldenIosTest`,
  #538), recorded and compared by `corpus-golden.yml` (`reference_goldens` = `compare`, `record`, `compare-only`,
  `record-only`). A comparison allows up to 16 pixels off by 1/255 in a channel; the control (one pixel changed) must
  fail. `StyledText` is drawn by a stand-in on Android. The Android corpus golden run is a gate:
  `KELIVER_GOLDEN_REPORT_ONLY` is `'0'` (#536). The editor canvas's wire equals the compiled screens' for the same
  seven states (`ReferenceAppCanvasTest`, #537).
- Google's vendored samples also run on the iOS simulator, with the JVM's ratchet (172 of 695 compile, 164 render, 163
  equal; `SliderSample` uses `String.format` and moved to jvm-only, so the JVM counts went from 173 and 165). The
  JavaScript leg is costed, not built (#532).
- `keliver-nav-testing` (new, JVM only, **not published**): `assertInertWhenPrepared`, `assertInertAfterVisit`,
  `assertRebindEquivalent`, `assertShellHasNoData`, `assertShellIsLoadingUi` and `assertDataArrival`, each with a test
  of the test, for a prepared simple kind and the fixtures an app gives (`KindFixtures`, `KindCallLog`,
  `KindChannel`). The shell-layout assertion waits for the reveal (#546).
- Migration tool pictures: `migration-pictures` (new, unpublished) draws each legacy widget with the legacy host
  beside its conversion with the generated host: 83 pairs, 64 equal, 19 with a named difference, 0 unexpected, against
  a checked-in table of known differences with bounds (docs/MIGRATION_TOOL.md, "The picture comparison") (#540).
- The editor's browser tests cover New field, a component dropped from the palette and a required event (#533).
- NF5 B1 measurements, in the repository and not published: the bind's cost across a sectioned shell, the list kind's
  sections and lazy creation, an iOS simulator arm against the Mac (0.95 to 1.03 of the Mac's JVM time, fixed order on
  a loaded Mac), and the A12 kit's sectioned heavy shell and animated-values arm (built, not run on a phone)
  (docs/nf5-b1; #520, #530, #531, #534).
- CI: the step that compiles two editors' wasm test executables gives the Kotlin daemon 5 GB instead of 3 GB (#543).

Tools bundle (its own release line; in tools 0.3.19, not in the library release):

- `bin/keliver-run-ios.sh` runs the app's screens on an iOS simulator in one command:
  it picks or boots a simulator, scaffolds `host-ios/` when absent, builds a debug host
  pointed at the local portal, installs and launches it, and waits until the host has
  loaded the newest bundle. It never publishes and never targets a physical device (#235).
- `bin/keliver-check` checks an app without the editor: it compiles, ingests every
  screen (RawCode reported with file and line), warns on unsupported APIs and checks the
  bundle budget (`check.bundleBudgetBytes`). It prints JSON lines (keys in
  `docs/KELIVER_CHECK.md`) and exits 0 (no errors), 1 (errors; warnings too with `--strict`) or 2 (could not check)
  (#225).
- The portal's device proxy: `KELIVER_DEVICE_PROXY=loopback|all|<IP>` starts a second,
  read-only server (port + 1) that serves only the published bundles, so a phone or
  emulator on the LAN can load them; the editor's devices chip shows its URLs, QR codes
  and the debug-host command. A LAN client is not authenticated (`docs/DEVICE_PROOF.md`)
  (#227).
- Debug hosts (Android and iOS templates) accept a debug-only link,
  `keliver-<package>://keliver-debug/bundles?server=<url>`, that points them at the relay's
  device proxy; the server must be a loopback, private, link-local or shared (100.64/10)
  address on a port from 1024. Open it from the editor's "On a device" panel: the iPhone
  Camera app on its QR code, `adb shell "am start …"` on Android, or `xcrun simctl openurl`
  on a simulator. Release builds have no such link (ED3) (#240).
- `GET /device-proxy` returns each URL's debug `link` (none for a public address), and its
  QR code now encodes the link instead of the bare URL (#240).
- Portal: recording refuses an `application/x-www-form-urlencoded` request body that
  contains a sensitive key (422 `form_body_with_sensitive_key`) (#233).
- Portal: `GET /states` reports `@ScreenState` functions it cannot read (inside an object
  or class, a qualified or foreign `NamedState`, an unimported annotation) instead of
  skipping them, matches the annotation by import, full name or same-file typealias, and
  re-parses only changed screen files (#233).
- Portal: `keliver.portal.json` `screenStateRegistry` (`out`, `packageName`, `valName`): the
  relay writes the app's registry before each preview build, from the same screen files and
  reader as `GET /states`; `ScreenStateRegistryKt <app-dir> --check` fails when it is stale
  (#323).
- Portal: `GET /states` reports a `@ScreenState` function the generated registry cannot call
  (`private`, `suspend`, generic or `@Composable`, a return type other than `NamedState`, or an
  annotation that might ask callers to opt in) as a problem instead of listing it (#323).
- On the 0.4 line, apps that `keliver-init` creates get the bundle's own Gradle 9.0.0 wrapper
  (`scripts/templates/app-wrapper`), the version the 0.4 line's AGP 8.12.0 needs, not the
  repository's Gradle (#234). Apps on 0.5.x get Gradle 9.7.1 and AGP 9.3.3 (next item, #299).
- A new app on Keliver 0.5.x is scaffolded with the toolchain the 0.5.0 libraries need: Kotlin
  2.4.21, AGP 9.3.3 with built-in Kotlin, compileSdk 37, targetSdk 36, and Gradle 9.7.1 in its
  wrapper. The production host warns when an existing app's Gradle wrapper is older than its AGP
  accepts, and prints the lines to change (#299).
- On 0.5.x, the Android and iOS hosts get Coil, its network fetcher and (iOS) Ktor's Darwin engine
  through `dev.keliver:keliver-image` at your Keliver version, so they match Keliver's libraries
  (#299).
- `--embed` applies Kotlin's Android plugin according to your app's own AGP and
  `android.builtInKotlin` (#299).
- The host scaffolders, `keliver-new-device-target.sh` and `keliver-new-editor.sh` take your app's
  `appRuntime.keliverVersion` from `keliver.portal.json`. If that file cannot be read or names no
  version, they stop and say so (`KELIVER_VERSION`, or `KELIVER_HOST_KELIVER_VERSION` for the
  hosts, overrides). The hosts print the version and line they chose (#299).
- A Keliver version newer than any line your tools bundle knows is refused: get a newer tools
  bundle (#299).
- `keliver-new-editor.sh` supports apps on the 0.4 line only, for now: it refuses an app on 0.5.x
  with a message, instead of writing an editor that cannot build (#299). Superseded before 0.3.19: it
  writes a generated-only editor for a 0.5.x app (MS4-53 slice 3b, "The editor" above).
- Production hosts (Android and iOS templates): crash rollback (WS6). A bundle that fails on
  one install `crashThreshold` times (default 2) before proving healthy (10 s on show) is set
  aside until a newer one is published. Its code failing to load counts, but a download
  failure never does; so do an uncaught exception, or the app ending in the foreground
  (Android 11+: only crashes, ANRs and foreground low-memory kills, per the system's exit
  record). The host goes back to the last bundle that proved healthy on that install, from
  its own copy of the signed manifest (the only bundle allowed below the rollback floor, and
  on trial again itself), or shows the app's own view. Configure with
  `KeliverConfig.crashThreshold`/`crashWindowMillis` or `HostConfig.kt`
  `CRASH_THRESHOLD`/`CRASH_WINDOW_MILLIS`; 0 turns it off. Each published sequence needs its
  own manifest URL, as `keliver-publish` writes them (`bundles/v<N>/`): the kept copy is
  served again for the same URL (`docs/DEVICE_HOST.md`, "Crash rollback") (#242).
- Reports: new outcome `crash-rollback` (reasons `previous-good`, `newer-bundle`,
  `app-view`) and reason `set-aside`. The relay's report collector accepts them (collect
  reports with a relay from the same tools release as the hosts). Android hosts send each
  report with `Connection: close` (#242).
- Production hosts (templates): a start policy, **`parallel` by default** (the cached bundle loads during the lookup, in its own app, and shows once the lookup confirms it), `network-first` (nothing shows until the lookup, and then the manifest, have come back) or `cache-first` (the cached bundle shows at once; a newer one applies at the next start, or as an update). Set `keliver.startPolicy` (Android) or `START_POLICY` in `HostConfig.kt` (iOS); every start logs a `start policy:` line (#249).
- **`parallel`, the default:** starts from a warm cache are faster (714 vs 1,304 ms to the first frame on a low-end Android phone). A cached release the lookup does not confirm is dropped: its start-up `HostHttp` requests and bridge calls (through `scope.main`) are held and never sent, and its crash records are discarded; `HostSqlDriver` is **not** held, so a dropped release may have touched the local database at start-up. **To opt out:** `keliver.startPolicy=network-first` and `keliver.startPolicyOverride=none` (iOS `START_POLICY = "network-first"`, `START_POLICY_OVERRIDE = "none"`) (#249).
- `parallel` shows the cached release only when the index names the same manifest URL at the sha256 of the manifest bytes it was loaded from (recorded with the last good bundle); otherwise the start loads from the network as `network-first` does. Under `parallel` and `cache-first`, when Zipline's cache is gone and it refetches the cached release's manifest, only the recorded bytes are accepted (`manifest sha256 mismatch` otherwise); a confirmed `parallel` start whose cached load fails then loads the named release from the network once (#249).
- Under `parallel` and `cache-first`, a start from the cache still takes updates (on resume, live, `checkForUpdate`): each loads in a new app, swapped in once loaded with no blank frame. A replaced app's late close (`Zipline closed`) is logged at debug, not as an uncaught exception (#249).
- `keliver-publish --set-start-policy <policy|default> [--channel <name>]`: a release owner's per-channel override in `bundles/index.json` (`startPolicy`), applied by hosts from their next start. An app refuses it with `keliver.startPolicyOverride=none` (iOS `START_POLICY_OVERRIDE = "none"`) (#249).
- Production host templates: `KeliverConfig.prefetch` / `KeliverPrefetch`. On a start toward a screen (the
  first activity's creation), the host sends the first screen's declared GETs while the bundle loads, and the
  screen's identical request takes the response: once, 2xx, within 5 s of its arrival, waiting at most 1 s for
  one in flight; same client and RequestPolicy. Any non-GET through HostHttp drops untaken responses;
  `KeliverHost.discardPrefetched()` does too (call it on sign-out). No protocol change (NF4) (#269).
- Production host templates: the guests' HostHttp is one instance per process (#269).
- NF2: one bundle per QuickJS engine. The signing block names a bundle's engine in its signed metadata
  (`keliver.engine`, from the modules' bytecode; QuickJS 2021 bundles name none). `engineTargets`
  in keliver.portal.json makes `keliver-publish` build and publish the release once per engine at one sequence;
  `--promote`, `--republish` and `--set-rollout` act on every engine's bundle of a release (#275).
- Hosts (Android, iOS templates) take only index entries for the engine their Zipline links and refuse a manifest
  for another engine on the network, from the cache and from crash rollback's kept copy (`engine refused`, report
  reason `engine`) (#275).
- `keliver-publish` checks every engine's bundle of a release before writing any `v<N>/`, and leaves none behind
  on a failure (#275).
- iOS host template: `Keliver.shared.prefetch` and `Keliver.shared.discardPrefetched()` (NF4). Once the host has
  passed its checks, the first screen's declared GETs go out at a start toward a screen (never in a background
  launch, never from a host that refuses to load) through the guests' HostHttp (one per process, fixed at the
  first start). The screen's identical request takes the response with the Android host's rules (#279).
- Both host templates: `HostPrefetch.kt` is common Kotlin, identical in the Android and iOS hosts (#279).
- iOS host template: the scaffolded `iOSApp.swift` starts the host in `init()`; `Keliver.start()` waits until one
  of the app's window scenes is in the foreground (a Keliver screen counts only while one is), so a launch whose
  scenes stay in the background (silent push, background refresh, location event) loads no code and sends no
  prefetch (NF4) (#281).
- iOS host template: the launch's own foreground is not a resume, so a launch makes no update check of its own; a
  return to the foreground checks, at most every 30 s (#281).
- Production host template: `keliver.hostBaselineProfile=false` leaves `keliver-treehouse-host`'s baseline profile
  out of the app (AGP's `optimization.baselineProfile.ignoreFrom`, AGP 8.2 or later); on by default. An app not on
  the template adds the `ignoreFrom` line to its app module itself (`docs/DEVICE_HOST.md`, "Baseline profiles")
  (#290).
- Host templates: each Keliver line's `HostFeatures.kt` declares the host features a host
  implements (none yet; none ever on the 0.4 line). In an update swap, the hidden app no longer
  receives back (0.5 line). The last good bundle's record carries the release's sequence and
  module digest and is written through (#316).
- Portal: `/report` accepts the `schema-mismatch` outcome and reason; `GET /reports` counts reasons per
  bundle and `/reports/view` shows them (#330).
- Host templates (0.5 line): a bundle's unknown tag is reported once per tag, with the outcome and reason
  `schema-mismatch` (the tag in the report's app-only `detail`), instead of being ignored silently. The
  0.4 line is unchanged (#330).
- `keliver-new-editor.sh` no longer lists the shut-down JetBrains Space repository, which made a new
  editor's plugin resolution fail (#335).
- Editor: the Compose call-record value reader and speller are generated from G1 (#381); Compose ingest is on
  by default for screens on the generated API, and the relay serves the generated catalog (#382).
- Portal: the `Compiled_<screen>.kt` stamp is a digest of the screen source, so it no longer churns in git on
  edits that leave the source unchanged (#396).
- `keliver-publish` and the relay publish `constraints.compose`. The host templates skip and refuse a
  bundle needing a generated group or level they lack, reported as `compose-missing`; a 0.4 host refuses every
  such bundle (#404).
- Editor: reads `SegmentedButtonDefaults.itemShape`, `*Defaults` colour/position-provider factories,
  scope-receiving widgets nested under wrappers, and `Modifier.semantics {}`/`clearAndSetSemantics {}`/`testTag`
  (#412).
- `keliver-new-publish-target` applies `dev.keliver.compose-manifest` on the 0.5 line (and
  `requiredKeys.add('100')` for an app with components); host templates gate bundles without `keliver.compose`
  (reason `compose-legacy`) once a host renders only generated groups (#423).
- `bin/keliver-migrate` (the MS4-31 migration tool) ships beside `keliver-publish` (#427).
- The editor reads `a..b` float ranges, `LazyColumn`/`LazyRow` `item`/`items`/`itemsIndexed` content,
  `remember<X>State()` factories, `animateContentSize()` and `Color(-1)`; `keliver-migrate` converts
  `Overflow.Scroll`, plain lazy lists and `animateContentSize()` without `--accept-rawcode` (#428).
- The production hosts' 0.5 line is the generated root (core, coil, values, icons-core; `--pickers`/`--overlays`
  add the optional groups); an `--embed` host leaves the app's Coil singleton alone (#430).
- Editor: reads every `TextStyle(...)` field (`fontFeatureSettings`, `background`, `hyphens`, `lineBreak`, `shadow`,
  `brush`, `textIndent`, and the rest; an unknown key is an `IllegalArgumentException` that names it), and a component
  on a generated screen is always written by the generated emitter, falling back to the older emitter when it refuses
  (#522).
- Editor: a slot lambda's `PaddingValues` parameter (`Scaffold { innerPadding -> … }`) is read, kept under the author's
  name, drawn on the canvas and written back byte for byte. Moving a reader out of its slot, or using its name outside
  it, is refused by name. Used as an expression (`innerPadding.calculateTopPadding()`), typed or destructured, a
  `decorationBox` placer or a `BoxWithConstraints` scope stay RawCode with a reason (#535).
- Editor: an app's own `StyledText` is drawn on the canvas as text with its size, weight, colour and alignment, not a
  placeholder. The editor expands only the migration tool's recipe, and only when the package, the parameter types and
  the file's fingerprint (a digest of its tokens) are the known ones; any other component, or an edited copy, is a box
  with its name and up to three text arguments. The relay's `/components` sends `package` and `fingerprint`. The
  expansion is behind `@ExperimentalRecipeExpansions` (KNOWN_BUGS U83) (#539).
- Editor: a screen that a `KeliverNavKind.simple` kind calls with its nullable route reads `route?.f ?: ""` (and
  `route.f` in the data branch of `route == null`) with 0 RawCode and writes each back in the same spelling; the kind
  declaration is kept whole. A kind whose content is not one call of a composable of the same file shows no screen
  for that file (#544).
- Editor: `Modifier.revealsPrepared(Kind)` is read as one element of a modifier chain, kept in its place, and the row
  stays editable. Two markers, a non-name argument or a qualified kind are RawCode with a reason; a marker on a widget
  with no click is a note, not an error (#553).
- `keliver-migrate` prints a review item (`SCROLL_FILL_REVIEW`, a note and not a refusal) for
  `Column(height = Fill, overflow = Scroll)`: the legacy host centred short content in a filling scroll column (#540).
- The relay's report page no longer fails when a phone reported no bundle (#557).
- The generated node functions are 6 to 9% faster in composition on the Mac for three of the five screens measured.
  Not measured on a phone (#558).

In the repository, not the bundle: `scripts/keliver-nf4-ios-sim.sh` measures NF4's cold start on an iOS
  simulator with a running guest (start at the first screen or in `init()`, each with and without a prefetch)
  (#281).

### Pull requests #432 to #519 (merged 2026-12-14 to 2026-12-20)

One line per pull request, written from the pull request texts and `docs/MS4_PLAN.md` (the dates and merge commits
are in `docs/DELIVERY_PLAN.md`, Status). The wire is not frozen: every lock level named here is pre-freeze and is reset
by the freeze step (docs/MS4_PLAN.md, section 3). A pull request with nothing an outside reader notices is named in the
last list.

Guest API (what a screen can write):

- `SpanStyle`, `ParagraphStyle` and `TextStyle` carry every Compose field, in Compose's order, with `copy`, `merge` and
  `plus`; `keliver-compose-values` adds 20 value types (`Shadow`, `Brush`, `TextIndent`, `LineHeightStyle` and the rest)
  and depends on `ui-geometry`; the first nine `TextStyle` fields' positional order changed. The wire's value shapes are
  frozen at 0.5.0: a host reports a newer guest's unknown code or extra element and still draws the rest (#432).
- `TopAppBarDefaults.pinnedScrollBehavior`, `enterAlwaysScrollBehavior` and `exitUntilCollapsedScrollBehavior` work on
  the four top app bars; `Modifier.transformable` and `rememberTransformableState` work. `TopAppBarDefaults` moved from
  `keliver-compose-values` to core's guest; core lock level 28 (#433).
- `Modifier.anchoredDraggable` with `AnchoredDraggableState` and `DraggableAnchors {}` (`animateTo`, `snapTo`, anchors,
  current, settled and target value, offset) and `Modifier.scrollable(ScrollState, …)` (#455).
- The offset of an `AnchoredDraggableState` follows a drag on the host (`Modifier.offset { … requireOffset() … }`,
  `progress`); `AnchoredDraggableDefaults.flingBehavior` takes a positional-threshold lambda; `animateToWithDecay` exists
  and its decay-spec overload is an error stub; extras lock level 3 (#497). The offset and velocity cross to the guest
  only once the guest reads them (#503).
- `ExposedDropdownMenuDefaults.TrailingIcon`, `.textFieldColors()` (Compose's 38 colour parameters), `.ItemContentPadding`
  and `Modifier.exposedDropdownSize` generate; `TextFieldState.setTextAndPlaceCursorAtEnd`, `setTextAndSelectAll` and
  `clearText` are extension functions as in Compose, so callers import them (a source break). Core lock level 29 (#444).
- `SecureTextField` and `OutlinedSecureTextField`, `TextObfuscationMode`, a `Char` obfuscation argument and
  `PasswordVisualTransformation(mask)`; `SwitchDefaults.colors(…)` with any of its 16 colours; `contentPadding` on the
  four text fields. An old host draws the default switch colours and reports it. Core lock level 30, values level 3
  (#508).
- `SharedTransitionLayout`, `Modifier.sharedElement` and `rememberSharedContentState` (shared elements inside one
  screen; host feature `keliver.sharedTransition@1`; `sharedBounds` and the rest are error stubs naming the next
  slice). `AnimatedContentScope` moved from `keliver-compose-values` to `keliver-compose-core-compose` and now extends
  `AnimatedVisibilityScope` (#473).
- `TextStyle.fontSize`, `lineHeight`, `letterSpacing` and `fontWeight` of a theme reference
  (`MaterialTheme.typography.*`) and the corners of `MaterialTheme.shapes.*` read the host's values; `Shapes.*` are typed
  `CornerBasedShape` (KNOWN_BUGS U65) (#487). `Color.red`, `green`, `blue` and the new `luminance()` of a theme reference
  read the host's colour scheme, which `UiConfiguration.theme` carries (#447).
- A modifier event still in flight after the guest changed the element at its index is dropped instead of reaching the
  element now there (U64 (6)); the wire shape is unchanged and older hosts and guests interoperate (#472).
- Per-frame lambdas: `graphicsLayer {}` layer setters and `Density` members work, and `absoluteOffset()` shows Keliver's
  message (#471). A debug host also re-probes `graphicsLayer {}` blocks, reading a per-frame field outside a lambda is
  reported, and the re-probe budget reports per stub on Kotlin/JS (#488). A swipe-to-dismiss state's `progress` and
  `requireOffset()` are per-frame inputs and probes are remembered with a per-site budget (#451). The layer form is
  remembered and counted, and two-input forms are read (#506). A shifted or scaled product of two inputs
  (`1f - p * q`) is a new form inside version 2; a host built before it draws the fallback and reports once (#512).
- Corpus comparison: infinite animations are compared at the same frame (test clock only), and `CornerSize`,
  `RoundedCornerShape`, theme shapes and `Dp` print as Compose prints them in the guest (#485).
- The `keliver.compose` gate sees hand-written extras: the grammar gains `extras@<level>` (for example
  `10@27,extras@1,values@4`), kept by the new `core-extras.lock.json`; every bundle built on this core carries it, and a
  host that lacks the level skips or refuses the bundle instead of dropping the extra (#457). The extras lock records
  each member's default and the declared JSON shape of JSON-in-string members; a property without a default added to an
  existing extra fails generation (#482).
- The debug label left the `AnimatedRef` wire and `ExtraAnimated` gained `label` (not cached); a wire change made before
  the freeze (#478).
- The production retained container understands entry states (`Shown`, `Retained`, `Prepared`) and the epoch rule; the
  new widget `ExtraContentEpoch` (tag 509) and host feature `keliver.nav.retainedContainer@2`; extras level 3 to 4, so a
  bundle built on this core needs a host at extras level 4. A guest that declares no state gets the old order rule
  (#517).

Hosts, scaffolders and templates:

- The host scaffolders write an app with app components a host that renders them and declares their level (key 100):
  the app root's widget system and protocol, and the app's composeui module from its own build; the 0.4 line and an app
  without components are unchanged (#437). The reference app's one app component is the migration tool's `StyledText`
  recipe, with a check that its bundle's signed manifest carries key 100 (#481).
- `keliver-init` on the 0.5 line scaffolds a generated-only app (core, values, icons-core, coil,
  `dev.keliver.compose-manifest`, a Compose `home.kt`) and copies `llms.txt`, the agent guide and the group pages;
  `keliver-new-device-target` and `keliver-new-screen` write the 0.5 line (the generated root's protocol factory, a
  Bindings-form screen without `StyledText`); the 0.4 line is unchanged (#477, #467, #480). On an app with components,
  `keliver-new-device-target` writes the app root's protocol factory; `keliver-new-screen` refuses a missing
  `keliver-runtime-line.sh` and takes `KELIVER_VERSION` (#494).
- `dev.keliver.compose-manifest` also writes the signed `keliver.bridges` from the generated bridge contracts (each
  `<Name>Bridge` gains `MANIFEST_ITEM`); a hand-written `keliver.bridges` fails the compile; the bridge codegen refuses a
  `version` above 999999999 (#439).
- The 0.5 host templates wrap the content in a Material 3 theme that follows the system light and dark setting (dynamic
  colour is opt-in, `DYNAMIC_COLOR = false`; the standalone Android host also sets the bars) (#504). The cached first
  frame is wired into the Android 0.5 template on the generated root's frame rules, off by default (#484). The host
  baseline profile lists a generated group's renderers and value-codec packages (#447).
- `dev.keliver.schema.ComposeGroup` marks a generated group's schema and `--host-baseline-profile` keys on it;
  `keliver-new-device-target.sh` and `keliver-new-production-host.sh --embed` warn when a `dev.keliver.zipline` plugin
  line is pinned to another version than the libraries (#498).
- `keliver-compose-generator` is published (`dev.keliver:keliver-compose-generator`, tool mode with no API dump) and the
  `dev.keliver.app-components` plugin resolves it by coordinate (#436). The plugin gains `agentPage` (#467).

Editor and ingest:

- `portal-core`'s widget catalog is an input (`WidgetCatalog`); legacy's generated catalog and exporter moved to
  `portal-legacy-catalog`; `UiDocument` takes a `catalog` (not on the wire; JSON decodes to `Empty` until the reader sets
  one) (#440). `ComposeWidgetCatalog` builds the editor's catalog from the generated groups' metadata, and the app's group
  set is `composeGroups` in `keliver.portal.json` (written by `--pickers` and `--overlays`; default core, coil, values,
  icons-core); `PropKind` gains Compose kinds (#469).
- `portal-compose-render` (`ComposeCanvas`, `CanvasEnv`) is published and draws the product groups; across 597 corpus
  samples 206 are drawn and equal (#445). The editor shell draws Compose-shaped screens with it, and
  `keliver-compose-core-composeui` gains the opt-in hook `LocalWidgetDecorator`; `portal-document`'s `DocNode.Widget` gains
  `synthetic` (binary-incompatible: its 6-argument constructor and `copy` are removed) (#460). Lazy lists, the scope chain
  and semantics are drawn (219 drawn and equal) (#461).
- The inspector and outline work on the generated metadata, and write-back takes the inspector's edits and whole
  `item { }` blocks (#474). The palette inserts generated widgets, and a modifier element and an event handler are added
  in the inspector; every document is typed against the catalog of its own kind (#491).
- The published `portal-editor` draws the generated canvas only. Legacy's canvas is in the unpublished
  `portal-editor-legacy`, plugged in through `runPortalEditor(entry, flows, legacy)`; `portal-preview` is a new published
  module (same package `dev.keliver.portal.render`); `keliver-material-*`, `portal-render`, `portal-legacy-catalog` and
  `portal-editor-legacy` publish only with `-PkeliverLegacy` (98 published modules, from 108 in the script's report)
  (#483). `keliver-new-editor.sh` writes a generated-only per-app editor for 0.5 apps; 0.4 apps get the same editor as
  before (#492).
- An app component that is Compose-shaped is drawn by expanding its body (`GET /components` sends `docBody`) (#511); one
  that forwards `modifier` to one widget or takes a `Color`, `Dp`, `TextUnit` or `Shape` parameter is drawn, and an
  instance's such arguments and Compose modifiers are edited in the inspector (#515). Inserting an app component writes
  its required arguments and import, and "New field…" declares a screen field (#518).
- Enter edits a literal required text in place; the inspector can bind, template and unbind a String, Int, Boolean or
  Float argument to a declared Bindings field; unbinding a required argument is refused by name (#513).
- The editor reads `GridCells`, lazy grid content, pager and sheet state factories, `KeyboardOptions(..)` and its sibling
  alias types, and `padding()` and `AsyncImage` overloads; `keliver-migrate` converts `AsyncImage`, `IconButton`, lazy
  grids and `keyboardType` 1 to 4 (#449). A string template over a lazy item's or page's index is read as a template
  (#468). The ingest reads common value types, templates over a lambda parameter and a `val` before the root; empty-lambda
  handlers stay RawCode (an owner question is open) (#489).
- The agent pages show an event's callback signature (`onValueChange: (String) -> Unit`); the editor metadata's event
  parameters carry `eventArgs` (additive) (#505); the metadata also carries `eventParamType`, which nothing passes to
  `collectContract` yet (#509).
- `docs-check.sh` refuses merge-conflict markers on added lines, and the agent guide's value-mirrors page lists the
  generated `*Defaults` objects (#459). `llms.txt`, `docs/AGENT_GUIDE.md` and `docs/agent/<group>.md` are generated from
  the catalog (`:keliver-compose-generator:generateComposeApiLlms`; `checkComposeApiLlms` guards them). Links to
  repository-only documents are pinned to `v0.5.0`, a tag that does not exist yet, so they 404 until the release (#438).

Frame rules (NF5; for contributors and host authors):

- Frame rules cover the product groups by category in strict mode, with a checked-in review list
  (`KeliverComposeFrameRules.review.txt`) and the ratchet `ProductCorpusFrameGateTest`; new public API
  `KeliverComposeFrameRules` (additive) (#448). Hooks turn 39 refused corpus samples into equal ones (#478). Non-null
  state handles are recorded only at their origin, and `TextLines` cover `AnnotatedString` text (#486). Empty text fields
  are replayed empty, timer-driven widgets are held at the guest's value, and every corpus sample recorded at `Shell` is
  as tall as the live host (#496). A text Material never lays out no longer blocks the Shell frame (U82) (#500).
- `@Scrolls` is now `@AtOrigin` and `ScrollOrigin` is `FrameOrigin`; the generated lists `scrollingWidgets` and
  `scrollingModifiers` are `atOriginWidgets` and `atOriginModifiers` (all new in 0.5.0) (#493).
- CI refuses a pull request that writes a lock level the base branch already holds
  (`scripts/keliver-lock-levels-check.py`) (#482).

Build and CI (for contributors):

- `ci.yml`'s one macOS build became `linux-build` (everything that does not need a Mac, also on drafts) and `build`
  (Apple compiles, links and simulator tests) (#454). The Build timeout went from 240 to 330 minutes (#453). The
  workflow `corpus-golden.yml` compares every generated corpus sample native-in-place against the guest, on the Android
  emulator and the iOS simulator (#450). The editor's browser tests run on a generated fixture (23 passed, 11
  legacy-only skipped) (#510) and the palette, colour, number and enum tests run on it too (#514).
- Robolectric's SDK jar is a Gradle dependency and its tests run offline (#507). Zipline's plugin resolves from Maven
  Central in CI (#476, #490).

Nothing an outside reader notices (CHANGELOG "none" in the pull request, or a test, a harness or a record): #434
(T0–T4 and S17 rows on the local-maven route), #435 (a batch of lows, 14 ktlint rules named), #441 (a nightly lint
fix), #442 and #458 (Plugin Portal retries), #443 (W2 harness lows), #446 and #462 (plan and design notes), #452 (U43,
U46 recorded), #456 (agent guide regenerated), #463 (compile-time harness), #464 (API diff against 0.4.1), #465 and #470
and #502 (main repaired after merge skew), #466 (local-maven lows), #475 (a relay test), #479 (flake lows), #495 (K5
samples in the corpus), #499 (U73 was the corpus harness), #501 (U70 tests), #516 and #519 (the speed spike and the
first sections step, test and bench code).

### Pull requests #555 to #651 (merged from 2026-12-22)

Written from the pull request texts. The lock levels these pull requests name in their texts were renumbered when they
were merged together; the current ones are in `keliver-compose-generator/*.lock.json`, and the freeze resets them.
#554, #556 and #559 came in through #560, #572 and #573 through #576, and #604 through #598. "Not run on a phone" is
said where a pull request says it.

What a screen can write:

- **Text fields with a selection.** `BasicTextField`, `TextField` and `OutlinedTextField` take
  `value: TextFieldValue`. Fixed with it, for `String` fields too: a field cleared on Send, a formatter and a rejected
  character are no longer undone by what is typed during the round trip to the guest. Limits: a format or a rejection
  shows one round trip later, and a refused character stays about 30 ms more. An app that clears a field and then
  handles queued keystrokes before it draws gets the text back (KNOWN_BUGS U87). Not run on a phone (#585).
  `TextFieldValue` and `TextRange` are each one class with Compose's members (`copy`, `Saver`) (#570).
- **Scroll positions can be read and driven.** `ScrollState.value`, `maxValue`, `viewportSize`, `canScroll*`,
  `isScrollInProgress`; `scrollTo`, `scrollBy` and `animateScrollBy` on lists, grids, pagers and `ScrollState`;
  `PagerState.layoutInfo`; `LazyListState`'s offset, `canScroll*` and `layoutInfo`; `requestScrollToItem`. A list's
  `scrollToItem` is awaited, also before the list is shown. A click no longer waits behind scroll reports. Limits: a
  position that no composition watches can be up to 300 ms old when it is read during a scroll; `interactionSource`,
  `dispatchRawDelta`, `scroll {}` and `scrollIndicatorState` are compile errors (#580).
- **State kept while scrolling.** `rememberSaveable` inside a lazy row, a grid cell, a pager page or a carousel item
  survives scrolling away and back; `movableContentOf` works across parents; one new row is composed once per scrolled row
  (the list was composed four times). `AnimationResult.endValue` is now `endState`, as in Compose (#593).
- **`Dialog`, `Popup`, `DialogProperties` and `PopupProperties`**, `properties` on `AlertDialog` and the others, and the
  date pickers' `yearRange`, `initialDisplayedMonthMillis`, `initialDisplayMode` and `selectableDates`. A window of a
  screen that is not shown stays closed (U85), and back inside a window goes to that window first. A
  `PopupPositionProvider` of your own is a compile error; `selectableDates` is asked ahead (U86) (#601).
- **Baselines:** `alignByBaseline()`, `alignBy(FirstBaseline)` and `alignBy(LastBaseline)` in a `Row` or `FlowRow`,
  `paddingFromBaseline` and `paddingFrom`. Custom alignment lines, `alignBy { }` and `Modifier.layout` are compile errors
  (#612).
- **Your own icons:** `ImageVector.Builder`, `path`, `group`, `PathParser`, `materialIcon`,
  `rememberVectorPainter(image)`, and `Icons.Sharp`, `Icons.TwoTone` and `Icons.AutoMirrored.*` as receivers. An image may
  hold 1,000 paths; the editor keeps such an icon as code. A gradient with a number that is not finite is drawn
  transparent and reported (#610).
- **Names an ordinary screen needs:** `isSystemInDarkTheme()`, `LocalLayoutDirection`, `LocalWindowInfo`,
  `LocalConfiguration`, `SnackbarHostState()`, `BackHandler` under `androidx.activity.compose`'s path,
  `rememberTextMeasurer()` with `drawText` (`measure()` is a compile error), `contentColorFor`, `DpSize`, `DpOffset`,
  `absolutePadding`, `absoluteOffset`, `@PreviewLightDark`, `@PreviewParameter`. **Removed:** `rememberSnackbarHostState()`,
  which Compose does not have; write `remember { SnackbarHostState() }` (#594).
- **The phone's own services:** `LocalSoftwareKeyboardController`, `LocalUriHandler.openUri`, `LocalClipboard.setClipEntry`,
  `LocalClipboardManager.setText` and `LocalHapticFeedback` run on the host. 0.5 hosts open `https`, `http`, `tel`,
  `mailto` and `sms` links, never into the app itself, and refuse the rest. Reading the clipboard is a compile error, and
  so is providing a `LocalUriHandler`. A guest's `file:` or `content:` image address is not loaded. Also
  `showSnackbar(duration = …)`, `Modifier.zIndex` and the scrollable tab rows (#581).
- **Clicks and interaction:** `clickable`, `combinedClickable`, `selectable`, `toggleable` and `triStateToggleable` take
  `role`, `onClickLabel`, `indication = null`, `ripple(…)` and `LocalIndication.current`; long and double clicks; dashed
  lines; `interactionSource` with `collectIsPressedAsState()` and its three siblings. That state is one round trip behind.
  An `Indication` or `InteractionSource` of your own, `interactions` and `emit` are compile errors (#584).
- **Language and settings:** `Locale.current`, `LocaleList.current`; `UiConfiguration.languageTags`, `is24Hour` and
  `motionDurationScale`; slide transitions with offset lambdas (a factor of the size plus a constant; anything else
  throws); `AsyncImage`'s `onLoading`, `onSuccess`, `onError` and `onState`. `Animatable.animateTo` follows the device's
  animation setting (#603).
- **Drawing:** a theme colour in a recorded draw, layer or semantics call no longer throws and follows a theme change; a
  draw command the host cannot decode is left out and reported once; `BorderStroke(width, brush)` draws its gradient. A
  `drawText` without a measurer needs `@OptIn(KeliverExperimentalApi::class)`: Compose has no such function (#576).
- An upload over a slow connection is no longer cut after 30 s (up to 158 s, by the size of the body); a screen opened
  without a route can call `closeScreen()`; a focus or keyboard command that was held keeps its place (#615).

State, back and navigation:

- **What a screen saves survives on Android.** `rememberSaveable` and the stack of `rememberKeliverNavController` come back
  after a rotation and after the system ended the process, for the same release, the same person and the same route.
  Routes must be `@Serializable` (otherwise the stack starts at its start route, and the log says so); a class of your
  own needs a `Saver`, an enum does not (#623). Limits: 128 KB for one content, 256 KB together. iOS does not keep it when it ends the
  app, and nothing is kept across an update. New for a host of your own: `LocalGuestStateOwner`, `LocalGuestStateKey`,
  `EventListener.guestStateNotSaved` and `guestStateNotRestored`. A route type that is a type parameter needs
  `inline`/`reified` or `routeSerializer`. Not run on an emulator or a phone (#596; docs/DEVICE_HOST.md, "What a screen
  saves").
- **Back.** `KeliverNavHost` pops on back while it has more than one entry. A `BackHandler` written before the host is not
  reached while the host can pop; one inside a screen, or after the host, still wins (#604). On iOS a swipe from the
  leading edge is a back press on a 0.5 host: it runs when the finger lifts, with no picture following the finger. An
  extra `closeScreen()` is ignored for 1 s after `onClose` (#598).
- **Prepared screens (experimental).** `simple<Route, Route.Detail>(id) { }` finds its routes from the type (#555). Two
  slow preparations in a row, not one, mark a screen too slow (#564). `rememberPerVisit` and `rememberSaveablePerVisit`;
  a kept screen's lists return to the top when it is left (#577). A back no longer waits for the kept screen to clean up
  (#589; the measured effect is in the summary above). `KeliverPreparedStack` and `KeliverRetainedStack` are now
  `KeliverNavPreparedStack` and `KeliverNavRetainedStack` (#574). One opt-in, `@ExperimentalKeliverNavApi`, replaces two
  (#568).
- **The reveal (experimental).** Both 0.5 host templates declare `keliver.nav.reveal@1` and send the guest finger,
  background and memory signals (`keliver.hostSignals@1`); nothing is revealed until a screen marks a row. A touch in a
  sheet or menu counts too. New: `LocalRevealBackDispatcher`, `KeliverNavKind.noteRevealMark()`,
  `KeliverNavRevealStackParams.started` (#560). `ProvideRevealReports(measureLayoutShift)` reports in debug hosts (#577).

Hosts, scaffolders and the network:

- **First start with a bad connection.** With nothing cached, a 0.5 host asks the bundle server again after a stalled or
  broken connection (on Android at most twice within the lookup's 10 s), and the unavailable screen has a "Try again"
  button. Offline, TLS, cleartext and key errors show it at once. `onUnavailable` is called again each time a Keliver
  screen returns to the front (#565 Android, #571 iOS; the button also on newly scaffolded 0.4 hosts, #598).
- **iOS host:** the bundle cache is in Application Support and out of the backup; fixed: guest frames stopped after a
  native scroll, a crash was miscounted after a start from the background, a late close, the cached frame's key. An app
  updated from 0.4 to 0.5 while offline shows the unavailable screen (#598).
- **`HostHttp`:** bodies and answers in bytes, repeated query names and headers (`KeliverHttp.getBytes`, `postBytes`,
  `putBytes`), 10 MiB each way, all needing a 0.5 host; `HostHttpFailed.kind` replaces `ZiplineException`; a request ends
  after 60 s unless it runs in `withRequestTimeout`, and a host allows 10 minutes. Both platforms now behave alike
  (lower-case answer headers, no cookies kept, a cancelled call stops). `HostStorage` is bound in 0.5 hosts, 1 MiB a
  value. The cost of bytes on a phone is not measured (#599; docs/DEVICE_HOST.md, "What HostHttp carries").
- **Accounts and the cached first frame.** New 0.5 apps' hosts call `session(id)` before `start()`; `discardPrefetched()` is
  deprecated and still works. The hosts carry the whole wiring of the cached first frame, off as shipped. After a change
  of user no frame is recorded or shown until a restart (#575).
- **Accessibility:** a screen reader is told when an update replaces the content; a focus or keyboard request made while a
  screen is hidden runs when it is shown; the loading text is the resource `keliver_loading`, so it can be translated; a
  stored frame is not reused after a change of contrast or bold text (#602).
- `keliver-migrate` lists imports a guest cannot use (Jetpack Compose, activity, navigation, lifecycle, Coil); the host
  scaffolders print which widget groups the host will not have; the 0.5 device target adds `keliver-http`. New pages:
  docs/QUICKSTART_0.5.md and docs/MOVING_A_COMPOSE_SCREEN.md (#604), docs/BRIDGES_HOWTO.md and
  docs/COMPATIBILITY_RULES.md (#606), docs/EDITOR_SUBSET.md (#607).

Fixed, and hosts that no longer throw:

- A bundle that finished loading after its `TreehouseApp` was closed crashed the process; late code is now dropped, and
  `start()` or `restart()` after `close()` does nothing (U84) (#587).
- A range slider value outside its range, a selected tab that does not exist, a repeated lazy key and a repeat of an
  animation without length no longer throw in a host. An app component's own `maxLines`, `minLines`, `steps` and
  `lineHeight` are no longer clamped by the generator (#590). The first three are reported once, a list with a repeated
  key no longer jumps, and `Box`, `Row`, `Column` or `Surface` counts as one tab (#608).

API names (binary changes since 0.4.1, or new and moved before the release):

- `UiConfiguration` gained `theme`; its constructor and `copy` without it stay in the binary. `FrameCacheTags` is behind
  `@KeliverFrameMarksApi`, `ThemeSnapshotState` and `LocalThemeSnapshot` behind `@ExperimentalKeliverHostFeaturesApi`;
  `readCachedFrame` is gone (`readCachedFrameResult`) (#563, #568).
- Host plumbing that a screen could reach (`AnimatedRef`'s factories, `DecodedSpec`, the remote objects) is behind
  `@KeliverGeneratedApi` (#569, #593).

Removed: the unpublished prototype modules `keliver-compose-gatea-*` (#600). Entries above that name them describe code
that is gone; the product modules `keliver-compose-core-*` took over what they proved.

Nothing an outside reader notices: #386 (a test and bench spike), #561 (the phone kit), #562 and #567 (this changelog and
the delivery plan), #566 (a rehearsal of the freeze), #569's locks and golden files, #578 (the Zipline fork's sources moved
to `zipline-fork/`), #583 and #595 (nested test builds download nothing), #586 and #609 (tests), #588 (a sample that draws
random values is not a drawing bug), #591 (the iOS templates compile locally in a minute).

The last ones, merged through #624:

- **Bundles: size, lowest version, channel (#592).** A host refuses a module over 8 MiB or a bundle over 16 MiB while it
  arrives, and gives a manifest 20 s and a module 90 s; `keliver-publish` and the relay refuse to publish a larger one.
  `keliver.minSequence` (Android) and `MIN_SEQUENCE` (iOS): the lowest bundle sequence a build runs, 0 until set, none in a
  debug build. A bundle is signed for its channel (`keliver.channel`) and may name what its host must know
  (`keliver.requires`); a host refuses one for another channel, and `keliver-publish --signed-channels` signs for several.
  An optional public key that only debug builds trust, in place of the app's. The guest's database leaves the phone's backup
  (`keliver.backupGuestDatabase`, `BACKUP_GUEST_DATABASE` put it back). A release build's log names no address and no
  server's answer. **Breaks source:** `KeliverRoute.from` takes `allowedSchemes` and `allowedHosts`.
- **Themes in a screen (#605).** `MaterialTheme(colorScheme, shapes, typography) { }`, `ProvideTextStyle`,
  `lightColorScheme`, `darkColorScheme`, and `CompositionLocalProvider` with `LocalContentColor`, `LocalTextStyle` and
  `LocalMinimumInteractiveComponentSize`. A theme value read outside a `Button`, a `Card` or another slot and used inside
  it is the outer one, as in Compose.
- **Sticky headers and spans (#617).** `stickyHeader` in lists and grids; `GridItemSpan`, `maxLineSpan`,
  `maxCurrentLineSpan` and `StaggeredGridItemSpan` (what still differs: KNOWN_BUGS U88).
- **An explicit `null` (#618)** for `border` on the chips and `OutlinedIconToggleButton`, `title` and `headline` on the date
  pickers, `dragHandle`, `sheetDragHandle` and `AsyncImage`'s `fallback`: left out it is Compose's default, `null` means
  none. `KeyboardOptions.copy` clears `autoCorrectEnabled` and `showKeyboardOnFocus` as Compose does. **This also changes
  what an older bundle shows on a new host.**
- **An enum in `rememberSaveable` needs no `Saver` (#623)**, alone, nullable, or in a list, a set, a map or a `Pair`. The
  `dev.keliver.compose-manifest` Gradle plugin applies a compiler step, the new `keliver-saved-enums-compiler`, to the
  guest. A Kotlin 2.4.x newer than ours still builds, with a warning that names `keliver.savedEnums=false`, the switch that
  turns the step off.
- **Less guest time.** A widget whose modifier has no event no longer pays for events: about 20% less guest time to open a
  screen and 14 to 18% less to go back, measured on a Mac, not on a phone (#613). Position, size and drag reports cross as
  one event each, and a guest that is behind gets the newest position and the sum of the drags. **A host with this needs
  guest bundles built with it** (#597).
- **Bridges, back and the move from 0.4 (#620).** `"bridgeModules": [":bridge"]` in `keliver.portal.json` wires a bridge
  module into both hosts and the editor. A host sends a back gesture's progress to a guest that registers for it
  (`keliver.backGesture@1`); no guest does yet. A scaffolded 0.5 Android host turns predictive back on for Android 14 and
  15. An app that is killed while the guest's database moves to its new place, or a full phone, loses nothing. The timing
  build tells composing from encoding.
- **Prepared screens.** A screen marked too slow to prepare is tried again after the app returns to the front, and `pop()`
  then `navigate()` in one coroutine is no longer called a leak (#621). A list's row keeps what it saved for one visit
  only (#624).
- **A text field in a `Dialog`** moves the focus and the keyboard of its own window, not of the screen behind it. A second
  quick back dismisses only a popup that is focusable (#624).
- The report of two lazy items with one key names their indexes (#621). Compile messages say what to use today, and the
  agent guide has an example app with its test (#616). The generated copies of Compose's values in `dev.keliver.calls.*`
  that no screen names need `@OptIn(KeliverGeneratedApi::class)`; screens use `dev.keliver.compose.*` and are not affected
  (#625). #614 is tests for the compatibility rules.

After #624, merged through #632 and #639 (#622, #626 and #628 have not been run on a phone):

- **Sheets, menus, search and snackbars (#622).** `ModalBottomSheet(properties = …)`, `DropdownMenu(offset = …)`,
  `rememberModalBottomSheetState(confirmValueChange = { … })`, `SearchBarDefaults.InputField(…)`, the `colors` of `SearchBar`
  and `DockedSearchBar`, `BottomSheetDefaults.DragHandle(…)`, `BottomSheetScaffold(scaffoldState = …, snackbarHost = …)` with
  `rememberBottomSheetScaffoldState` and `rememberStandardBottomSheetState`, a snackbar look of your own with
  `SnackbarHost(state) { data -> Snackbar(data, …) }`, `SnackbarData` and `SnackbarVisuals`, `RichTooltip`'s elevations,
  `TooltipDefaults.caretShape` and `caretSize`. Limits: `confirmValueChange` is asked ahead; a snackbar of your own appears one
  round trip later; an `InputField` keeps the host's selection colours; the editor keeps the content of a sheet scaffold's
  `snackbarHost = { state -> … }` as code.
- **A `VisualTransformation` of your own (#626)** (a card number in groups, an amount with separators, a date with its
  placeholder) works on `TextField`, `OutlinedTextField` and `BasicTextField` with a `String` or a `TextFieldValue`, written as
  in Compose. The guest runs it seven times or more per keystroke, so it must be a pure function. One or two characters of the
  same kind typed or deleted at the end are right at once; what a person sees until the guest has answered after any other edit
  is in KNOWN_BUGS U89. Paragraph styles that cross in an `AnnotatedString` no longer crash the host: the later one is left
  out and reported.
- **Shapes, drawing and semantics (#625).** Every corner form of `RoundedCornerShape` and `CutCornerShape` in dp and percent
  (`CutCornerShape(topStart = 8.dp)`, `RoundedCornerShape(topStartPercent = 50)`); a corner in pixels is a compile error.
  `RoundRect` in drawing code is Compose's own class and takes Compose's `CornerRadius`; `Matrix`, `RenderEffect`,
  `BlurEffect` and `OffsetEffect` are in `dev.keliver.compose.ui.graphics`. `ProgressBarRangeInfo(current, range, steps)`, and
  the fields of `ProgressBarRangeInfo.Indeterminate`.
- **A value of Compose that a screen cannot use names the replacement (#625)** in its compile error, its constructor included:
  `ButtonColors(…)` says `ButtonDefaults.buttonColors(…)`, `GenericShape` says `RoundedCornerShape`.
- **How far an upload or a download is (#628).** `withRequestProgress(onUpload, onDownload) { … }` around a request, as Ktor's
  `onUpload` and `onDownload`, at most about ten calls a second. It needs a 0.5.0 host (`keliver.hostHttp@3`); on an older one
  the request is made without it and the guest logs one line. A host with its own `HostHttpProvider` counts in
  `executeWithProgress` through `listener.reporting { counter -> … }` (docs/USAGE.md, "How far an upload or a download is").
- **Guides (#627).** docs/MOVING_A_COMPOSE_SCREEN.md shows how an iOS host registers your font and image, and what to write in
  place of `dynamicLightColorScheme`. A new 0.5 app's `build.gradle` names navigation, overlays, pickers and HTTP as lines to
  uncomment.
- **One state on two widgets is one state (#629).** A drawer's, a sheet's, a pager's or a list's state given to two widgets is
  one real state on the host, as in Compose. Before, back closed only one copy of an open drawer, and the next back left the
  screen. A `BackHandler` inside a drawer's sheet or an open search bar comes first, as in Compose. What still differs is in
  KNOWN_BUGS U90.
- **A screen that is kept but not on show takes no back (#631).** Go on from a screen with its drawer or its search bar open:
  back on the next screen is that screen's own.
- **An app inside another app's screen gets its back right (#633, #635).** When a host widget shows a second app with
  `TreehouseContent`, that app takes no back, and on iOS no back swipe, while the screen around it is covered. It has it again
  once the screen is on show, without starting again. The same holds for a `BackHandler` in `RedwoodContent` on Android. Rare
  cases that are left are in KNOWN_BUGS U90.
- **`fillParentMaxWidth`, `fillParentMaxHeight` and `fillParentMaxSize` apply where you write them (#637),** as in Compose:
  `padding(8.dp).fillParentMaxWidth()` in a lazy list's item is as wide as the list. They work on a widget nested in the item
  too. The host applies them, so a bundle that was built earlier also draws this way on a new host.
- **A 0.5 host says that it has HTTP only when its API base is set (#636),** and a request that fails without one names the
  setting. A host that binds an `HostHttp` of its own without an API base passes `httpBound = true`. New host feature:
  `keliver.hostSql@1`, for the guest's own database.
- **An iOS host made with `--embed` leaves your app's Coil image loader alone (#636).** Before, it replaced the loader, and the
  app lost its image cache and its login headers.
- **An app start does not stop to collect garbage (#646).** The guest's engine first looks for garbage at 32 MiB instead of
  256 KiB. On a Galaxy A12 a cold start shows its data about 145 ms sooner. An app that sets its own `memoryLimit` sets a
  `gcThreshold` below it.
- **The guest builds a serializer when it first sends the thing (#645),** not all of them at the first screen. On the A12 the
  first screen's first message leaves 131 ms sooner. With #646, a cold start to data went from 1,804 to 1,542 ms.
- **A large text post no longer holds the screen to measure itself (#644).** A text post of 5 or 10 MiB was counted byte by
  byte in the guest first. Now the host counts it, and refuses one over the limit with the same `TooLarge`.
- **`keliver-publish` takes `--set-start-policy` (#643),** as the guide says. Its program had the option, the script refused it.
- **`keliver-new-device-target.sh` shows what your app builds in `<Name>Root()` (#650),** on Keliver 0.5: navigation, a menu, a
  presenter's arguments. Before, it called one screen with one presenter, and did not compile when the presenter took a
  parameter. `--root` chooses one. The pages for coding agents (`docs/agent/`) list state objects, their members and
  constants, and grid items beside the grids.
- **A server that hangs up during the TLS handshake is `Offline` (#651),** on Android and iOS, where the 0.5 hosts said `Tls`. A
  certificate that is not trusted stays `Tls`. An older Android may still say `Tls` for both.
- CI and tests only, nothing an app author notices: #630 (the iOS checks), #634 (the Linux build in three parts), #638
  (released wire strings are read back by the host's own readers), #640 and #642 (the nightly runs), #641 (a retried
  download), #647 (golden pictures of two machines) and #649 (Android lint on pull requests).

### The security round (#652 to #675, merged from 2026-12-27)

Written from the pull request texts. #652, #654, #655, #656, #657 and #659 came in through #660.

- **A guest that does not answer is ended (#654).** After 10 seconds in one task it is a failure of its screens
  (`TreehouseApp.Spec.guestTurnLimitMillis`, 0 = off), and your app goes on. A guest's engine may use 256 MiB
  (`guestMemoryLimitBytes`, 0 = none). Host reports have the new reasons `no-answer` and `memory-limit`: **update the relay
  before the hosts**, because an older relay drops these reports. The relay now stores a reason it does not know as `other`.
- **An exception in a guest's timer no longer ends the app (#654),** nor one in handing the guest the host's answer. It ends the
  guest and is told to `EventListener.uncaughtException`. Hosts of both lines: a bundle proves healthy only when its code still
  answers at the end of the crash window. A restored screen state is not saved again once the first composition has run for more
  than 2 seconds without ending.
- **A guest's images have limits (#655):** 20 MiB to download, 210 million pixels on Android and 50 million on iOS
  (`KeliverImageLimits`). A download that was cut off is not repeated until the app starts again.
  `KeliverImage.guestImageLoader` is the loader that has them, and `ComposeUiKeliverComposeCoilWidgetFactory` takes the host's
  `ImageLoader`; without one it uses Coil's singleton, as before.
- **An `--embed` host of the 0.5 line loads a guest's images with its own loader (#655),** without your app's interceptors and
  cookies. `KeliverConfig.shareAppImageLoader` (iOS `Keliver.shareAppImageLoader`) shares your app's instead.
- **Values out of range no longer throw in the host (#655):** counts and sizes in lazy lists, grids, pagers and sliders, values
  nested deeper than 100 levels, and a shared element in a window whose layout is outside of it. Each is limited or left out, and
  reported once.
- **A guest's SQL uses only its own database (#659).** `ATTACH`, `DETACH`, `VACUUM` and pragmas that name files or change
  limits of the process are refused with a message.
- **A bundle names its app (#659).** The signed manifest holds `keliver.app`, from `appName` in `keliver.portal.json`, and a 0.5
  host refuses another app's bundle. A bundle can require the check with `app` in `keliver.requires`.
- **Release hosts of the 0.5 line are stricter (#659).** A new host starts at lowest sequence 1, and a release build at 0 or
  empty fails unless `keliver.allowAnySequence=true` (iOS `ALLOW_ANY_SEQUENCE = true`). It loads only bundles that
  `bundles/index.json` names; `bundles/latest` is for debug builds. With an API base it prints a note about `requestPolicy`.
- **Your app's cookies stay out of bundle downloads on iOS (#659),** and so do its credentials and its cache. The Android
  standalone host has an empty `taskAffinity`, and rules that keep the host's preferences and the guest's database out of a
  move to another phone.
- **A key of its own for production (#656).** `--production-key <file>` in `keliver-new-production-host.sh` and
  `keliver-new-ios-host.sh`: the release build trusts that key, debug builds keep the development key. The scaffolders warn when
  a release host trusts the development key.
- **Signing apart from building (#656).** `keliver-publish --skip-build --sign --approved-manifest <sha256>` signs a finished,
  unsigned build in a job that runs no app code, and only the manifest that hash names. `--inspect` shows the hash and what the
  signature covers, without a key.
- **`keliver-publish --republish <version>` needs `--expect-sequence <n>` (#656),** the sequence that version was published as.
  Without it the command stops with exit 2, says what the version holds and what to run, and publishes nothing. `--republish` and
  `--promote` refuse a bundle whose signed sequence is not its index entry's, or that has none. A publish takes its next sequence
  from signed manifests, so the newest bundle's manifest must be downloaded with the index.
- **The relay answers only the editor's web pages (#656).** List others in `editorOrigins` in `keliver.portal.json`. Requests
  without an `Origin` are unaffected, unless a browser marks them as another site's or another localhost port's. It refuses the
  project names `.`, `..` and `keys`, and request bodies above 4 KiB (names) or 16 MiB (documents).
- **A smaller iOS host (#652).** A new 0.5 host builds its release framework with Kotlin/Native's `smallBinary` option: 43.2 to
  36.1 MB for an app of three small screens, about 2 MB less to download. The code loads about 16 ms later, once per start, on an
  iPhone 13. Gradle gets 6 GB to link it.
- **Debug hosts no longer end when a sheet, a dialog, a menu or a popup opens (#653).**
- **Releases (#657).** Uploads to Maven Central are held for review, both library release workflows refuse a commit that is not on
  `main`, workflows pin their actions to commits, and `SECURITY.md` is new.
- **Sizes no layout can hold no longer end the app (#663).** Compose throws on them while it lays out, where nothing can catch it.
  The host now limits them and says so once in the log: a size to 50,000 dp, any other length to 25,000 dp, a text size to
  1,000 sp (10 em), `minLines` to 1,000, a `fillParentMax*` fraction to 10, the spacing of an `Arrangement.spacedBy` to 1,000 dp,
  a window inset a screen gives to 8,190 pixels, and two sizes too large to be laid out together, or an `aspectRatio` that makes
  them, to what fits. Carousels, tab rows, segmented button rows, adaptive grids and collapsing app bars limit the widths, heights
  and spacings Compose cannot lay out. `Dp.Unspecified` is unchanged, and so is `Dp.Infinity` in the size modifiers
  (a guest's JavaScript once wrote it as null, which the host read as 0: it crosses as `"inf"` since #676).
- **A start does not wait for a slow server (#661).** With a stored bundle that has run, a new 0.5 host shows the screen 3 seconds
  after the start at the latest, while the server has not answered or a newer release is still loading. What they bring is an
  ordinary update. A release that the server took back is not shown early.
- **`wipeGuestData()` for a sign-out (#661):** a 0.5 host ends the guest, deletes what guests stored on the phone and starts the
  guest again.
- **`hideContent` (#661),** off by default: the app is left out of screenshots, recordings and the list of recent apps on Android,
  and covered in the app switcher on iOS, which has no switch against screenshots.
- **`bundleHttp` (#661)** sets key pins, a client certificate or headers for the connection to the bundle server. A failed pin is a
  server that was not reached, with the reason `pin-mismatch`.
- **A guest's SQL has limits (#661),** in new hosts of both lines. One result holds at most 8 Mi characters: read more in pages. A
  read ends after 30 seconds and a write or batch after 2 minutes, and each with its guest. `PRAGMA writable_schema` is refused.
- **Only a release that has run on the phone starts from the cache (#661),** or the one recorded as the last good one. After crash
  rollback the kept release starts from its own manifest, without the server.
- **The Zipline fork `1.28.0-keliver.3` (#658)** frees memory that calls between Kotlin and JavaScript kept, passes exceptions of a
  host's code to the guest on iOS where some ended the app, limits what a guest can make the engine build for the host, and takes the
  engine's own fixes up to 2026-12-27. `zipline-fork/zipline-fork/README.md` has the list.
- **What a host library writes to the platform's log holds no value of a screen or a user (#665):** no text, date, number, address or
  error message. A report names the argument, the kind of error and the host's own limit; a name from the bundle is shown only
  when it is written as a name in code is, else as `(not a name)`. A host tells at most 256 different
  reports in all, then says once that it tells no more.
- **Zipline fork 1.28.0-keliver.3: a guest's `FinalizationRegistry` callback runs at a safe point,** when the host's call
  returns or after `gc()`, not while the engine is freeing a value.
- **A guest's images can be kept to a list of origins.** `KeliverImage.guestImageLoader(…, allowedImageOrigins = setOf("https://images.example.com"))`:
  an `http(s)` image address outside the list is refused before any connection, and so is a redirect out of it (the loader
  then follows redirects itself, at most 5, and checks each address first). Without the list nothing changes. Images are outside
  `RequestPolicy`: without the list a guest can put what it read into an image's address and send it to any server, so a host
  that sets a `RequestPolicy` should set the list too (docs/DEVICE_HOST.md, "Images"). The limits and the guest's disk cache
  are the same either way. The 0.5 host templates set it (next entry).
- **Behaviour change: with a `RequestPolicy`, a 0.5 host loads a guest's images only from the policy's origin and the
  bundle server's (#671).** The setting sits beside the policy: `KeliverConfig.imageOrigins` on Android,
  `Keliver.shared.imageOrigins` on iOS. Left unset it follows the policy (no policy: any address, as before);
  `ImageOrigins.Also(setOf(…))` names more origins, `ImageOrigins.AnyHttps` allows any address with a policy too. A refused
  image gets the guest the fixed `refused` text, and the first refusal in a process is logged once, naming the setting (the
  host name only in a debug build). A host that shares the app's own image loader (`shareAppImageLoader`) gets no list. A
  host that loads images from another service and sets a policy must name that service, or its images stop showing
  (docs/DEVICE_HOST.md, "Images").
- **Behaviour change: a guest learns only the kind of a failed image.** The message of `onError`/`onState`'s error state
  (`ImageStateWire.message`) is now one of `refused`, `not found`, `too large`, `network` or `not an image`. Before, it was the
  exception's own message, which names addresses and ports. A screen that read that text gets the kind instead; the host app's own
  code still sees the exception. The kind alone does not stop a guest probing the device's network: `not found` or `not an image`
  against `network` still tells whether something answers at a local address. Only the list of origins above closes that.
- CI and tests only, nothing an app author notices: #630 (the iOS checks), #634 (the Linux build in three parts), #638
  (released wire strings are read back by the host's own readers) and #640 (the nightly runs).
- **Keliver builds on its Zipline fork 1.28.0-keliver.3** (`dev.keliver.zipline`), which hardens the engine. An engine with no
  memory left can now be closed on iOS too, so an app goes on loading Keliver code after such a guest. A call from a guest that
  the host cannot read fails in that guest; on iOS it ended the app.
- **`EventListener.guestLog` gets what a guest prints**, so a host can drop it in a release app or send it elsewhere. A host that
  does not override it has it in the platform's log, as before.
- **Android: a screen's back callbacks change androidx's back dispatcher on the main thread only.** Before, the guest's thread
  did, while a back press could be reading the same list. The changes of one kind of view (`TreehouseContent`, or
  `RedwoodLayout`) keep their order; between the two kinds there is none. A press that comes to a Keliver callback first makes
  the changes that wait, so a closed screen does not take it. A screen that opened just before the press can still miss it:
  until the main thread has made its change, another enabled callback of the app, or the activity, can take the press first.
- **`stop()` then `start()` while an update loads: the stopped load's code is closed, never run.** Before, code that arrived
  late could replace the code of the new start.
- **An exception from `TreehouseApp.Spec.create()` is a failed load.** The engine is closed and `EventListener.codeLoadFailed`
  is called, after `codeLoadSuccess` of the same load. Before, the app ended. An `Error` still ends it.
- **A content bound after its app's code crashed shows the crashed state** with its restart and the newest crash, also when the
  code was only loaded in advance or crashed with another content. Before, it showed the loading state for ever, or an older crash.
- **`HostSignalHub.Listener`'s functions do nothing by default:** a listener overrides those it needs.
- **Scaffolded 0.5 hosts, in tools 0.3.19:**
  - A stored release that Zipline cannot use no longer ends the load: the host logs it and goes on to the server's.
  - A build that is not a debug build drops what a guest prints. `guestLogInRelease` (iOS: `GUEST_LOG_IN_RELEASE`) keeps it in the log.
  - When the release that the lookup named does not load during crash rollback, the host falls back to the kept release.
  - An older release out of Zipline's cache is no longer taken for the newer one that the lookup named, so the update is offered.
  - An iOS host keeps the manifest of a release that has loaded, so a later start can go back to it. Only the Android host did.
- **iOS hosts of both lines keep the record of the last good release when the app is stopped as they write it.** Before, its
  sequence could be missing at the next start. An app that goes back to a version with an older host still finds its last release when
  both hosts run the same engine. Between 0.5 and 0.4 they do not: the first start after going back, and after the next update, needs the server.
- **Android hosts of both lines do not mix two releases in that record.** After an app had gone back to a version with an older host and was
  updated again, the older host's release was taken with the sha256, engine and sequence of the one before.
- **Hosts of both lines refuse a guest's own `BEGIN`, `COMMIT`, `END`, `ROLLBACK`, `SAVEPOINT` and `RELEASE`** and name
  `executeBatch` instead. A transaction that a guest left open stopped every later statement on Android; on iOS, writes were lost.
  What Android itself takes for one of these is refused there too.
- **The limit of one SQL result counts characters on iOS, as on Android.** iOS counted bytes, so text that is not Latin reached
  the limit up to three times sooner there.
- **On Android a batch that SQLite undoes itself fails with its statement's own error,** and one whose commit fails (a deferred
  foreign key) is undone. Before, its transaction stayed open, so later writes could be lost.
- **Scaffolded hosts, the last reviews before 0.5.0** (both lines where the text does not say otherwise; docs/DEVICE_HOST.md):
  - **Android: no link opens this app**, by any route: the address that is opened in the end is checked, the fallback of an `intent:` link
    included. An `https` address the app takes itself opens in the device's browser. A link that cannot be opened is refused; one that was too long
    ended the app.
  - A stored release that ends the app before the update lookup has answered no longer keeps its own fix out: after two such starts
    in a row the next one asks the server first and shows nothing before the answer. One costs nothing, and on Android 11 and later neither does a
    force-stop, however often. An ordinary start loads its release at once. What the lookup answered is recorded even when the release that shows
    has frozen the main thread.
  - Every storage or SQL call that a host refuses says `HostStorage refused:` or `HostSqlDriver refused:` first; three SQL refusals did not.
  - An update that fails to load no longer restarts the crash count of the release that runs.
  - A rollback floor or a set-aside release that could not be written is written again at the next chance.
  - Android: a crash is counted after the phone's clock was set back, too.
  - **Behaviour change on Android: a `KeliverHost` runs in the app's main process only** and throws in another. An app with a second process
    starts its host behind `KeliverHost.isMainProcess(this)`; a newly scaffolded `HostApp` does.
  - **The guest's database grows to 256 MiB and no further**, and a guest's `PRAGMA max_page_count`, `page_size` and `wal_autocheckpoint` are refused.
  - A guest database that cannot be opened fails the guest's SQL and `HostStorage` calls, never the app or a load; each call tries again.
  - `wipeGuestData()` (0.5): the wipe counts as finished only when the database, images and saved pictures are all deleted; a start finishes a
    wipe that was cut short before a guest loads; one that could not be recorded still deletes, and answers `false`. A release that was
    loading during a wipe is never shown.
  - iOS: `checkForUpdate()` during a wipe answers `failed` and no longer updates the new guest (0.5); the app switcher's cover also covers content
    that came after it (0.5); the guests' images on disk have the file protection of the guest's other files (0.5); the body of the answer to a
    report is not read.
  - **iOS: the scaffolded app asks for an 8 MB main stack** (`-Wl,-stack_size,0x800000`), as the simulator and Android have; an iPhone gives 1,032,192
    bytes by itself, which a deeply nested screen can use up. An app with an embedded host, or one scaffolded before, adds the flag to its app
    target's Other Linker Flags, and `ENABLE_DEBUG_DYLIB = NO` beside it: a Debug build does not link with the flag alone (`EMBED.md`).
- **Developer tools, in tools 0.3.19: `keliver-portal` keeps its run directory owner-only** and refuses one that is
  a symlink or another user's (then set `TMPDIR`). `stop` signals only processes it can show it started; it names any other
  live process id, leaves it alone and keeps its record, which includes an instance started by an older launcher.
- **`keliver-publish` and the relay create the recording token's file owner-only** (rw-------) from the start.
- **`--new-signing-key` checks its directory as the relay checks a new key's:** it refuses one that other users can write to,
  one inside a directory that is another user's or that everyone can write to (`/tmp/x`), and a file system that does not
  keep permissions.
- **A guest image redirected to only a fragment (`#x`), or to an empty address, asks for the same file again;** before, the
  directory was asked instead. A server that answers the same way every time ends in "more than 5 redirects".
- CI and repository scripts only: only the repository owner's own pull requests from this repository go to a self-hosted
  runner; the release workflows use no shared build cache in their preflight; `keliver-dev.sh` and
  `keliver-consumer-smoke.sh` write to new private temporary directories.

### Arguments that were missing

- **`rememberTimePickerState(initialHour, initialMinute, is24Hour)`, `PagerState.animateScrollToPage(…, animationSpec)`,
  `CarouselState.animateScrollToItem(…, animationSpec)` and `rememberTopAppBarState(initialHeightOffsetLimit, …)` take the
  argument Compose has.** Left out, Compose's own default stands (for `is24Hour` the phone's setting). The app bar's limit is the
  first argument, as in Compose: a call that passed the offsets by position now has to pass the limit before them. A state's
  factory that still lacks one of Compose's arguments says so in its KDoc and on its catalog page, with the reason.

### The security round: what a guest sends has limits (#669)

With these, what a faulty or taken-over guest sends ends at most its own screen, not the app. Time and memory are not
limited: widgets nested so that each level doubles the work can still hold the UI thread or use up the memory
([`docs/DEVICE_HOST.md`](docs/DEVICE_HOST.md), "Time and memory are not limited").

- A text field value whose selection or composition lies outside its text is kept inside it, and reported once.
- An anchored draggable's start, target or anchors that are not numbers are left at their defaults, and reported once.
- An easing curve with points that are not finite falls back to linear, and a y far out of range is clamped. An x outside 0..1
  animates as in Compose; at a fraction where Compose cannot evaluate such a curve (it throws there), the fraction is used, and
  reported once.
- `TopAppBarState.heightOffsetLimit` above zero is kept at zero (Compose throws on the next scroll otherwise).
- A generated widget given a remote state of another class, or never given the state it cannot do without, reports it once
  and draws nothing, instead of throwing while it composes (new codegen API `reportStateOfAnotherClass`).
- The legacy material renderers clamp guest sizes, paddings, corners, borders, font and line sizes, letter spacing, aspect
  ratios, divider thickness, grid cells, line counts, durations and selections, to core's limits (sizes up to 50,000 dp, the
  axis beside a very large one limited to what a layout holds).
- The host refuses a change that would make a cycle in the widget tree (a node under itself, its descendant, the root, or
  two parents) or a path from the root too heavy (14 per widget, the root too, and 3 per modifier element of each widget on it;
  11 per drawing layer instead where a member declares layers, see below),
  counted when widgets are added and when a widget's modifiers change, also through a reused widget's subtree, in time linear in
  the change (a stored height that is only an upper bound is made exact before it refuses; removes lower heights once per parent
  at the end of a batch); one modifier change with very many elements is refused before any reaches the widget. The limit is
  half of the UI thread's stack in a release build (its bytes / 1,844, at most 1,134, `TreeWeights.forStackBytes`): 1,134 (81
  widgets without modifiers) on Android's main thread and on an iPhone app linked with an 8 MB main thread
  (`-Wl,-stack_size,0x800000`, which the iOS templates set; an app with an embedded host adds it to its Other Linker Flags, with
  `ENABLE_DEBUG_DYLIB = NO`, without which a Debug build does not link), 559
  (39) on an iPhone's default main thread of 1,032,192 bytes, on a UI thread that is not the main thread, for a stack that
  cannot be read and in the editor's canvas (the editor's refusal says that Android and an iPhone app with the 8 MB main
  stack draw up to 1,134). The stack is read once, on the UI thread, and the process draws, records and
  replays with that one value (new `TreeWeightLimit`, opt-in `KeliverFrameFoldApi`): a live screen, a preloaded tree, a cached
  frame and the frame recorder's fold. Asked off the UI thread, or with a stack it cannot read, it answers 559 without fixing
  it. A frame that weighs more than the limit it meets when it is replayed (prepared that way, or kept from before an app update
  that lowered `maxTreeWeight`) is refused and the live screen draws. An app may name its own with `TreehouseApp.Spec.maxTreeWeight` (new, nullable; the protocol host's `maxTreeWeight`, new
  `TreeWeights`): positive (0 or less is refused when the app is created), the same for every app of the process, set before
  anything is drawn (another value than the one the process already draws with is logged, naming both and the app, and the
  one in use stays); a value far past the stack switches the protection off. The refusal names the weight, the limit and the
  setting. The weights are measured per kind on the iOS simulator's main thread (release build), every widget charged as the
  heaviest kind (Scaffold); the table is in `docs/DEVICE_HOST.md`. The refusal ends the guest's session. The root refuses a property, a modifier or a children tag it does not have with an `IllegalArgumentException`, as
  the other nodes do (it threw `AssertionError`). A refusal of any kind while a preloaded tree is bound goes to the session's
  exception handler, not to the caller of `bind()`, a stack overflow included; only a cancellation and the JVM's other
  `VirtualMachineError`s (out of memory, an internal error) go on up. The frame tap's fold follows the same weights, marks a
  heavier tree inconsistent and never recurses deeply.
- A path's weight counts drawing layers too: Android draws a frame on a thread (libhwui's RenderThread, about 1 MB of stack)
  that recurses once per nested drawing layer and ends the process at about 214 to 235 (a tree of 280 clips weighed 1,064,
  under the limit, and ended the app). A drawing layer weighs 11 units, so a path holds at most 103: a widget weighs the larger
  of 14 and 11 per layer its host code nests around its content, a modifier element 11 per layer instead of 3 (clip, alpha,
  shadow, rotate, scale, `graphicsLayer`, `offset {}`, `animateContentSize`, `sharedElement`: one; the scrolls:
  three). New schema annotation `@DrawingLayers(count)` (keliver-schema); every member of the core schema and the optional
  groups declares it (the generator's configs list each generated member, generation fails on one in neither list), and the
  generated host protocol answers it (new `GeneratedHostProtocol.widgetLayers` / `modifierLayers`, 0 by default) as do the
  frame rules (new `widgetLayers` / `modifierLayers` maps, required `RecordingRules` parameters), so the live adapter, a
  preloaded tree, a cached frame and the recorder's fold weigh a tree the same. The older material, layout, lazy layout and
  basic schemas declare it too, read from their Compose UI renderers. Every count was read from the shipped Compose sources
  (1.12.2, material3 1.9.0), and the configs' reasons name the file and function. An app component declares its own:
  `@KeliverAppComponent(drawingLayers = n)`, 0 to 16 written out, **2 when left out** (never 0); the app's lock records it,
  and a raise after that is refused like the other breaking changes (a lower count is allowed). A hand-written schema that
  declares nothing keeps 14 and 3, and so does a protocol generated by older tools: such an app has no drawing-thread
  protection until it regenerates. The table is in `docs/DEVICE_HOST.md`.
- A modifier chain is walked, compared, hashed and printed without recursion, however long.
- A remote object's arguments, a remote command's, and an animation spec sent in a remote command are refused when nested
  deeper than 100 levels, before the host compares or decodes them; the frame tap stops folding a text value nested deeper than
  100 levels.
- A widget added twice in one batch (moved within it) makes the reused subtrees it is part of ineligible for the pool, so the
  batch runs as sent.
- Numbers from the wire are read in one place (`WireNumbers`): a value that is not finite (NaN, Infinity, 1e999) is refused, or
  falls back by the decoder's existing rule and is reported once, wherever a decoder passes a number to layout or drawing:
  animation ends and keyframes, per-frame inputs and results (a NaN result uses the form's fallback), slider and other ranges,
  alignments and arrangements, gradient coordinates (also kept within ±1e9 px), strokes, shadows, insets and remote command
  arguments. An animated size is kept within what a layout can hold (each frame, so an easing that overshoots too).
- Sticky headers (10,000) and pinned positions are capped before any run is expanded; past 10,000 sticky headers the first
  10,000 stick and the rest scroll (reported once). A text holds at most 10,000 annotations, and its paragraph styles are
  checked against a set; a recording holds at most 10,000 draw commands and 100,000 arrays or objects, and once one command is
  past the values' budget, the commands after it are left out too.
- A later version never lowers these limits nor raises the weights (`docs/COMPATIBILITY_RULES.md`, checked by
  `HostLimitsAreNeverLoweredTest` and `ValueLimitsAreNeverLoweredTest`).
- A session holds at most 100,000 widgets, and a widget at most 10,000 children under one tag, refused like the other shapes.
- A keyboard action replays at most 8 default actions per frame, however large the count the guest sends.
- An unknown widget tag is logged once per tag, not on every change.
- A text field's id assignment no longer takes time quadratic in the text's length.

## Keliver 0.4.1 - 2026-10-27

The editor libraries. Hand-written sources changed only in `portal-editor`,
`portal-core` and `keliver-material-composeui` (and the version in
`build-support`; `keliver-material-schema` gained KDoc only). Every published API
change is additive: the `apiDump` files grew and nothing was removed or changed.
No dependency versions moved (Kotlin 2.2.0); the Zipline wire format and compiled
guests are unchanged, so a device host or guest on 0.4.0 needs nothing. A per-app
editor (`keliver-new-editor.sh`) gets the editor below by moving its
`dev.keliver:*` dependencies to 0.4.1.

Candidate check (local, signing off, `-Dmaven.repo.local` to a scratch repository, at
`418bc6898`, whose library sources are this release's): `publishToMavenLocal
-PkeliverVersion=0.4.1` publishes 378 artifacts and 11 Gradle plugin markers — the same set as
0.4.0 — and `apiCheck` passes.

- **portal-editor** (#140, #141): the visual editor you work in — selection and
  hover boxes, components opened and edited in place, typed property controls,
  cross-document undo whose order is the relay's, the outline keeping its place,
  a top bar that says what each action does and which bundle devices get, a
  palette preview drawn by the canvas, a compact publish card, and Live saying
  when an editor has nothing to run.
- **portal-editor** (#145): the top bar's devices chip also says how many phones
  are listening for live updates (`/devstate`'s `devicesListening`, from a relay
  in tools 0.3.13 or later; an older relay's answer simply has no count).
- **portal-core**: `PropChoice` and the `choices` of a property spec (named
  dropdowns generated from the schemas), `isColorParamName`.
- **keliver-material-composeui**: `SelectionRegistry` gains `hitTest`,
  `rectsOf`, `remove` and `report` (the editor's selection and hover boxes).
  `applyKeliverVisuals` reports a `SelectionTag` through a modifier node that
  withdraws its rect when it leaves the composition. Only the editor injects
  `SelectionTag` into its preview tree; a device's tree never carries it, so a
  device draws as before.
- Not on Maven, shipped by tools 0.3.13: the relay's `/history` (cross-document
  undo order), byte-exact undo of write-back and `GET /bundles/events`; new
  screen files written compactly; the production-host templates' live updates
  and a screen waiting for an on-resume update being drawn once (#141).

## Keliver 0.4.0 - 2026-10-21

The portal grammar and editor-canvas libraries. Hand-written sources changed only in
`portal-core`, `portal-document`, `portal-render` and `portal-editor` (and the version in
`build-support`); no other published module changed since 0.3.4, and no dependency versions
moved (Kotlin 2.2.0). The relay, ingest and tools-bundle entries below are not on Maven:
everything in this section except K6, K7, the compiled component preview's tools side (the
adapter generator, the bundled editor's hook, the relay step) and U37 already shipped in tools
0.3.10/0.3.11; those four shipped in tools 0.3.12 (2026-10-21).

**Source-incompatible with 0.3.4** for code that matches on the portal document model:
`PropValue` (portal-document) gains `Token`, `Conditional`, `Template`, `ListOf`, `Arith` and
`IntDp`, so an exhaustive `when` over it needs a branch for each — see *Library compatibility*.
Everything else is additive (new types, members with defaults, `AppPreviewEntry.screenWrapper`,
`hostWrapper` and `compiledComponents`), but a canvas `WidgetNode.props` value can now also be a
portal-core `Token`, `Conditional`, `Template`, `ListOf`, `Arith` or `IntDp`: code reading props
directly rather than through the typed getters sees them. The Zipline wire format and compiled guests are
unchanged; the portal document tree carries new keys that older readers ignore (see the K6 and
K7 entries).

Candidate check (local, signing off, `-Dmaven.repo.local` to a scratch repository, at
`7c9be494f`): `publishToMavenLocal -PkeliverVersion=0.4.0` publishes 378 artifacts and 11 Gradle
plugin markers — the same set as 0.3.4 — and `apiCheck` passes. A measured adopter app rebuilt against those artifacts (guest, Kotlin/JS): its Zipline
bundles compile, and 101 of its 104 tests pass unchanged; the three that differ are widget-tree
goldens whose only change is `OutlinedTextField`'s `align` property (tag 13, default 0) now being
sent — that property is from 0.3.4, and the app's goldens were recorded on 0.3.3.

### Security
- **portal-relay, keliver-portal, keliver-dev.sh:** the relay and the editor's file server listen on
  127.0.0.1 only (KNOWN_BUGS U35). They listened on every interface, so anyone on the local network
  could read the relay and use its edit, write-back and publish endpoints. `KELIVER_RELAY_BIND=all`
  opts the relay in to every interface (a physical phone on the same Wi-Fi); the relay and both
  launchers then say so, and any other value is refused. The relay also refuses to start when
  something already answers on its port.
- **portal-relay:** a web page in the developer's browser can no longer drive the relay (KNOWN_BUGS
  U36). Every endpoint answered `Access-Control-Allow-Origin: *` and nothing checked `Host`, so any
  page on any site, and a DNS-rebinding page, could read the relay and call its write endpoints,
  whichever interface it listened on. Every request now passes one check before its handler: `Host`
  must name this machine, a request with an `Origin` must come from a loopback origin (echoed, never
  `*`), and a no-`Origin` request a browser marks cross-site is refused. `/undo` and `/redo` take
  POST only.

### Added
- **portal (core, document, ingest, exporter, render, relay, editor, mcp):** Int arithmetic and Ints
  used as Dps are portal grammar (K7). `cornerRadiusDp = size / 2`, `fontSize = b.size * 2 / 5`,
  `widthDp = b.columns * 48 + 8`, `Spacer(height = Dp(gap.toDouble()))` and `(b.gap + 4).dp` are
  recognized where source takes an Int (a widget's Int prop, a component's Int parameter, a
  conditional's branch on one) or a Dp (a catalogued widget's Dp prop): operands are decimal Int
  literals, Int design tokens and Int bindings/parameters/item fields, under `+ - * / %` and
  parentheses, with Kotlin's precedence and 32-bit semantics; `/` and `%` divide only by a non-zero
  Int literal (Kotlin/JS and wasm do not fail alike on zero). A component body's derived Int local
  (`val half = size / 2`) is inlined where it is read. New `Arith`/`ArithOp`/`IntDp` (portal-core)
  and `PropValue.Arith`/`PropValue.IntDp` (portal-document), stored canonical (an expression of
  literals is its literal). Write-back rewrites only the changed operands (the author's parentheses
  and Dp spelling kept); a no-op is byte-identical. The preview computes each expression (an
  unmocked operand renders the prop's default). `ParityArith.kt` pins compiled-vs-interpreted parity
  for every operator, precedence, negative operands, overflow and both Dp spellings on BOTH
  portal-render targets (js, the device's, and wasm). Expressions of literals only, division by a
  non-literal, unary minus on a reference, calls, Long/Double/Float/nullable operands, modifier
  arguments and Margin sides stay RawCode with a diagnostic. `x.uppercase()`/`lowercase()` were
  evaluated and are NOT grammar: the preview targets agree on a Unicode corpus, but the device runs
  Kotlin/JS in QuickJS, whose case tables a browser test cannot vouch for.
  **Compatibility:** the relay sends the new values only to a client asking `/doc?…&arithmetic=1`
  (this release's editor and MCP server). An older editor is served the literal an expression
  computes from literals and tokens, and no prop where it reads a binding; its edits to other props
  keep the expression. The device tree carries a computable expression's value under `"i"`/`"d"`
  plus `"arith"`/`"intDp"`, and no plain value otherwise, so an installed guest renders the value
  or the prop's default, never a wrong number. `PropValue` gains two subtypes: an exhaustive `when`
  over it must handle them. A K6 diagnostic changed: `val active: Int = 1` now says it is not a
  derived Int local (a literal) instead of "not a Boolean".
- **portal (core, document, ingest, exporter, render, relay, editor, mcp):** equality conditions,
  compound conditions and derived Boolean locals are portal grammar (K6).
  `colorArgb = if (b.kind == "card" && b.open) C.Ink else C.Muted`, `if (b.tier == C.Top || b.flagged)
  { … }`, and in a component body `val active = enabled && !loading` read as `if (active)` / `if (!active)`
  are recognized in conditional values (props, events, modifier arguments, Margin sides) and
  conditional children. An equality is `field == <operand>` / `!=` with the field on the left and a
  String, Int or Boolean literal or design token of the field's declared kind; terms join with `&&`
  only or `||` only (no mixing, parentheses or negated groups). A derived local reads only
  parameters and is inlined into each condition reading it (`!active` by De Morgan), so preview
  expansion evaluates it with the instance's arguments. `Cond` gains `operand`, `more` and `join`
  (`terms`, `holdsIn`, `negated`, `reduce`; new `CondJoin`, `CondTest.Eq`); `PropValue.Conditional`
  gains `operand`, `more` (`CondTerm`) and `join`, defaulted and omitted from the JSON, so K3 JSON
  decodes unchanged; a `Condition` node holds term *i* ≥ 1 as `field.i`/`test.i`/`negate.i`/
  `operand.i` plus `join`. Write-back rewrites only a changed branch or term (the author's layout
  between terms kept), adds a compared token's import, and a no-op is byte-identical. The preview
  compares by the operand's kind (a String mock of an Int field as an Int; an unknown String/Int
  equals nothing, an unknown Boolean reads true). The relay sends these values only to a client
  asking `extendedConditions=1` (this release's editor and MCP server); a K3 editor gets the true
  branch. The editor shows such a condition read-only and edits its branches. Mixed joins, a
  Double/Long/template operand, a nullable or mismatched field, field-vs-field, a `var` or
  non-Boolean or shadowing local, a local used before its definition, as a value or reading another
  local stay RawCode (the component opaque) with a diagnostic naming why. `ParityCompound.kt` pins
  compiled-vs-interpreted parity. A condition term, K3 single terms included, whose field's declared
  type is known not to take it (a Boolean test on an `Int`, `String` or `List<…>`, `isEmpty()` on an
  `Int` or `Boolean`, `isBlank()` on a collection, any test on a nullable type) is refused as an op
  (also when removing a Condition's `test`) and read as code by ingest — before, `if (b.count)` with
  `count: Int` could be written; a type the portal does not recognize (an alias, a user or library
  collection) is left to the compile. An equality on a field whose type the document cannot read
  (an item field, an interface declared elsewhere) is placed only where the screen already compares
  that field with the same kind.
  Compatibility: on the device tree an extended condition is carried under `"condition"` (a
  Condition node's at node level, without its condition props), so a device guest or per-app
  editor that predates K6 renders the true branch / then-branch instead of deciding it by the
  first term.
- **portal-render, portal-core, portal-editor, portal-ingest, portal-relay:** compiled component
  preview (docs/COMPILED_COMPONENT_PREVIEW.md). An OPAQUE project component (body outside the
  portal grammar) used to preview as a placeholder; a per-app editor can now draw it with the
  app's own compiled composable. New public API in portal-render: `AppPreviewEntry.compiledComponents`
  (default empty), `CompiledComponent`, `CompiledCall`, `CompiledArgException`,
  `RenderCompiledComponent`, and the editor-internal `CompiledComponentProbe` /
  `compiledComponentProbe`; portal-core gains an `expandForPreview(node, registry, compiled, stack)`
  overload (the existing signature is unchanged). Adapters are generated from the components'
  signatures; `keliver.portal.json` takes an optional `compiledComponents` block (`out`,
  `packageName`, `valName`, `sameModule`) and the relay writes that file before each preview
  build (`:portal-relay:compiledComponentAdapters [-Pcheck]` does the same without a relay).
  Transparent components keep their editable grammar view. A component that throws while
  composing falls back to its placeholder. Without the block nothing changes.
- **portal (codegen, ingest, document, exporter, render, relay, editor, mcp):** string templates
  and lists with references are portal grammar (K4). `text = "Rating: ${b.rating}/${C.Max}"`,
  `"${b.count} items"`, `"$label: $count"` in a component body, and a component argument
  `title = "Hi ${b.name}"` are recognized when each embedded expression is a binding, an item
  field, a component parameter or a design token (`${a + b}`, `${x.uppercase()}` stay RawCode);
  `gradientColorsArgb = listOf(C.Start, C.End)`, `colorsArgb = listOf(16777215, C.A, b.c)` and
  `options = listOf("All", C.Brand)` are recognized on `List<Int>`/`List<String>` props.
  New `PropValue.Template(parts)` and `PropValue.ListOf(tag, items)`, stored canonical, validated by
  the document (fit, reference kinds, item fields in scope) and the relay (component signatures,
  the K2 token gate for every part and element). Write-back rewrites only the changed template part
  (the author's `$x`/`${x}` and escapes kept elsewhere) or list element; a no-op is byte-identical.
  The exporter writes both (with token imports); a template-only field is a `String` in the
  derived contract. The preview evaluates templates with the mocks and token values and resolves
  list elements; the device wire carries the text / resolved list under the usual keys. The relay
  sends the new values only to a client asking `GET /doc?…&templates=1` / `lists=1` (this release's
  editor and MCP server); older editors get the text and the resolved list. The editor edits a
  template as text with `{field}`/`{item.x}`/`{◆C.Name}` references (validated before sending) and
  a list as its elements (`16777215, #FF8800, ◆C.Start, @accent`; in a String list `\@`, `\◆`,
  `\|`, `\\`, `\"` escape and `" a "` / `""` quote, so every list reads back as itself), with a
  token picker. A template never reads a Double or a nullable value (a Double token, a parameter
  declared `Double` or nullable, a field the Bindings interface declares `Double`/`Float`/nullable):
  the device (Kotlin/JS) prints `1.0` as `1` and a null as `null`, the preview `1.0` and nothing,
  so such a call stays RawCode and the document, the relay and the editor refuse one. Ingest reads
  a screen field's type in the screen's Bindings interface in the same file (and its same-file
  supertypes) — the interface the screen's parameter type names as Kotlin reads it (`b: X`, `b: X?`,
  `b: @Ann X`, a same-file `typealias` or an import alias of it, `b: Outer.X` nested; a plain name
  the file does not declare takes the file's only `…Bindings` interface, as before), never the first
  `…Bindings` interface in the file, in ingest and in contract write-back alike — and an item
  field's in its item type when declared in the same file; a type it cannot read (a property
  without a type; any field the interface does not declare in the file when the screen has no
  Bindings parameter, its interface is not in its file, or it extends one declared in another
  file) is unknown, and a template does not read it (`kotlin.Int` etc. are the plain types). The
  contract says so (`Contract.unlistedFieldsUnknown`, a new optional field: absent = the interface
  is read whole), and the document refuses such a template when the op is made, with the reason —
  it was accepted and then refused at write-back, which blocked every later edit of the screen. A
  plain binding of such a field is still allowed. A field a template or a list reads is never also tested
  as a Boolean, unless the Bindings interface declares it `Boolean`; a field a Repeat iterates is
  read whole by no template, list element or text prop. A mocked Int list element is a decimal or
  a `#RRGGBB`/`#AARRGGBB` colour (else left out). `portal-core` adds `mockedIntElement`.
- **portal (codegen, ingest, document, exporter, render, relay, editor, mcp):** conditions are
  portal grammar (D9, K3). One condition model — a field (a screen binding, or a component
  parameter) tested as a Boolean, for String emptiness/blankness, or (component parameters
  declared nullable) for null, optionally negated, each form spelled one way — serves both
  conditional children (`if (!b.x) { … } else { … }`: a `Condition` node with props
  `field`/`test`/`negate` whose last child may be an `Else` node) and conditional values
  (`colorArgb = if (selected) C.Ink else C.Muted`, `onClick = if (enabled) onTap else null`,
  `Margin(top = if (raised) 8.dp else 0.dp)`): `PropValue.Conditional(field, test, negate,
  whenTrue, whenFalse)` (new wire variant) whose branches are literals, tokens, binds, actions or
  null (events and nullable parameters only). Components using these stay transparent; preview
  expansion decides each condition against the instance's arguments (or re-points it at the
  screen binding an argument is, decided by its mock); write-back rewrites only the changed
  condition or branch (a no-op is byte-identical); the exporter writes every form and types each
  condition's field in the contract. The device tree carries the true branch under its usual
  keys plus `"cond"`/`"else"`; the relay serves conditionals only to clients asking
  `conditionals=1` (older editors get the true branch) and checks a component instance's against
  its signature. The editor edits the condition and both branches; the MCP op schema documents
  it. A nullable function parameter is now an optional event; a nullable content slot and any
  non-grammar argument or condition are named in the component's diagnostic (it no longer
  reports "content slot … invoked exactly once (found 0)" when the slot call is hidden by
  RawCode). New portal-core API: `Cond`, `CondTest`, `Conditional`, `condOf`, `chooseBranch`,
  `thenChildren`, `elseNode`, `ELSE_TYPE`, `LOGIC_NODE_TYPES`; portal-document:
  `PropValue.Conditional`, `cond()`, `toPropValue()`, `treeToPropValue`,
  `withoutConditionals`; portal-render: `PreviewBindings.holds`/`chosen`. **Behaviour changes:**
  a WidgetNode prop may hold a `Conditional` (the preview's `*B` getters and `actionOf` resolve
  it against the mocks; code reading `props[key]` directly sees it); `PropValue` has a fifth
  subclass (an exhaustive `when` over it needs a branch); `"Else"` is a reserved component name;
  the catalog's `Condition` spec gains `test`/`negate` props; codegen leaves a non-nullable
  catalog event that has a default out of the catalog (every catalog event is nullable); a
  project-component event whose signature takes a payload exports an action that ignores it as
  `{ _ -> b.x() }` (was `{ b.x() }`), which ingest reads back as the action.
- **portal (relay, editor, render, ingest, core):** the editor canvas shows more of what the
  phone shows (K5; see `docs/EDITOR_FIDELITY.md`).
  - **Images:** a new keliver.portal.json `previewAssetHosts` (exact host names; empty = off)
    turns on the relay's `GET /preview-asset?url=…`, which fetches images from those hosts for
    the canvas (whose page cannot read hosts that send no CORS headers): loopback peers only,
    GET only, default ports only, no client header forwarded, redirects only to listed hosts and
    never https to http, one raster type from a fixed list (no SVG) served under its canonical
    name, 10 MB cap, one deadline per request, its own bounded thread pool (503 when full) so a
    slow host does not hold up the relay's other endpoints, an in-memory LRU cache, and a 30 s
    memory of failures: per URL, and per host:port when no connection to the host could be
    made (DNS, refused, no route, connect timeout, TLS handshake) or when it accepted the
    connection and let the deadline run out three times in a row within 30 s (an image served
    from it ends the run) — any other slow or broken answer costs that URL only. CORS comes from the relay's access gate (U36). Host entries refuse
    `localhost`, single labels and IP literals in any form (IPv4 by the WHATWG rule: a last
    label all digits or `0x` hex; `1.bp.blogspot.com` is a name); DNS for a listed name is
    trusted. `GET /preview-assets` lists the hosts; the editor's image fetcher rewrites only
    those URLs and runs at most one of them at once per image host and three in all, taking
    the host's turn before a shared one, so one hanging host cannot starve the others' images
    and slow images leave connections to the relay free for edits and write-back. A cancelled
    image load aborts its browser request, so its connection is freed with its turn.
  - **Theme:** `AppPreviewEntry` gains `screenWrapper` (the app's guest-side wrapper around
    every screen, e.g. its `Theme`) and `hostWrapper` (the native host's `MaterialTheme`, whose
    scheme a guest `Theme` starts from); the canvas renders inside both. New portal-render API:
    `PreviewWrapper`, `AppScreenFrame`.
  - **Component modifiers:** a component that declares `modifier: Modifier` and passes it to its
    root (`modifier` or `modifier.ext(…)`) is now grammar instead of opaque, and an instance's
    modifiers apply to that root in the instance's parent scope. `/components` lists each
    component's `paramTypes`, so the editor knows which components take modifiers. New
    portal-core API: `COMPONENT_FORWARDS_MODIFIER_PROP`, `isModifierType`.
  - **Editor:** a "Large phone 412×915" frame preset; the Bold box of a StyledText reflects an
    explicit `weight` (which wins on a device) and is disabled while `weight` is set.
- **portal (codegen, ingest, document, exporter, render, relay, editor, mcp):** design tokens are
  portal grammar (D9, K2). An argument referencing a constant in the app's own sources —
  `colorArgb = C.Ink`, `url = Assets.Logo`, `Modifier.background(C.White)` — no longer makes a
  component opaque or a call RawCode. A token is a `const val` (or a `val` with a constant
  initializer) at top level or in a top-level `object` in the screens/components dirs or a new
  optional keliver.portal.json `tokensDirs`; its value is computed at ingest (Int/Long/Double/
  Boolean literals, String literals, templates and `+` concatenations of other constants,
  transitively, cycle-safe). References resolve as Kotlin resolves them (explicit import, same
  package, star import; aliases not followed) with Kotlin's visibility (`private` constants
  evaluate but are referencable only inside their object and never offered). A token is grammar
  only where source takes a plain literal of its own type (String/Int/Double/Boolean props,
  material modifier arguments, scoped Double arguments, component parameters) — never Dp, Float,
  enum or list values; an unknown, private, cyclic or mismatched reference stays RawCode. The
  document carries `PropValue.Token(ref, value, import)` (new wire variant), the canvas renders
  the resolved value, export and write-back write the reference (an unchanged one untouched; an
  inserted one adds its import structurally), and detach writes the literal. The device tree
  carries the literal plus a `"token"` key, so older device guests render the value. The relay
  builds a per-project token table at boot, serves `GET /tokens`, re-recognizes every screen
  when a declaration changes (new value on the canvas; a vanished or re-kinded token becomes
  RawCode), and owns token values (a client names `ref` + `import`; unknown, private or
  ambiguous tokens are refused, values are replaced by the server's). The editor shows a token
  chip (swatch, `◆ C.Ink`, value), a searchable picker of fitting tokens, and detach; the MCP
  server adds `list_tokens`, documents `PropValue.Token` in the op schema and reports token
  usages. New portal-core API: `Token`, `propSourceType`, `tokenFits`, `tokenKindOf`,
  `tokenValue`; portal-document: `PropValue.Token`, `toTreeValue`, `toPropValue`.
  **Behaviour changes:** a WidgetNode prop may now hold a `Token` (its `str`/`int`/`bool`/`dbl`
  getters and the preview's `*B` getters read its value; code reading `props[key] as? Int`
  directly sees a `Token`); `PropValue` has a fourth subclass (an exhaustive `when` over it in
  consumer code needs a branch); a component signature default that references a token now
  previews as its value instead of null; a tree-bootstrapped relay document now passes its
  component registry to write-back; `lit(Long)` now throws instead of producing a String literal.
  Review hardening: a reference is a token only where Kotlin binds it (parameters, lambda
  parameters, locals, aliases and same-package declarations shadow); values are exact on every
  target (no Double rendered into a String, finite literals only, `0xFFxxxxxx.toInt()` supported); the
  relay checks fits on its own values, refuses a token that would mean something else in the
  target file (or rebind an existing reference — the screen's own locals, one import scope per
  batch, Kotlin default imports), re-reads the tokens an undo/redo restores (keeping a refused
  step), routes a
  screen edit as a screen even under a `tokensDirs` ancestor, re-parses only changed files, and
  identifies files by repo-relative path. **Release pairing:** `GET /doc` serves `PropValue.Token`
  only to clients that send `tokens=1` (this release's editor and MCP server); an older per-app
  editor (a library release) is served literal values and keeps working against a newer relay
  (a tools release), and a newer editor against an older relay sees no tokens.
- **portal (codegen, ingest, document, exporter, render, editor):** layout is portal grammar (D9).
  A layout widget's `margin = Margin(…)` and layout's scoped modifiers (`flex`, `grow`, `shrink`,
  `margin`, `width`, `height`, `size(Dp, Dp)`, `horizontalAlignment`, `verticalAlignment`) no
  longer make a component opaque or a call RawCode. A Margin rides as four Double props
  `<prop>.start/.end/.top/.bottom` and exports in its shortest exact form; positional `Margin(…)`
  values are read as Kotlin resolves them (one = all, two = horizontal/vertical, three or four =
  start/end/top/bottom). Scoped modifiers resolve against the node's parent (through
  `if`/`forEach`), are written without an import, are offered by the editor only under a
  Row/Column/Box they fit, and are applied in the preview with the parent's receiver
  (`RenderNode(node, scope)`, `componentPreviewInScope`). Layout's `Size` collides with
  material's and is catalogued as `LayoutSize` (source stays `Modifier.size(…)`); `size(12, 12)`
  inside a Row is still material's. The document refuses a scoped modifier outside its scope and
  strips the ones a move/insert invalidates (undo re-applies only the stripped entries to the live
  nodes); the exporter drops any left outside a valid parent, so saved code compiles. A
  component instance takes modifiers only when its signature declares `modifier: Modifier`. Dp values (Dp props, Margin sides, Dp modifier
  args) are clamped at 0 by the editor, document, exporter, write-back and preview alike. Modifier
  chains keep their author order end to end. Margin and modifier edits write back surgically
  (only the changed side or argument; a Dp keeps its `.dp`/`Dp(…)` spelling), and write-back now
  adds the imports its inserted text needs. Exported files import only what they use (imports
  are derived structurally from what is emitted). Numbers are
  written without exponent notation. `16.dp` is accepted wherever `Dp(16.0)` was.
  `ModifierSpec` gains `scopes`, `extension` and `argTypes` and is now a regular class; its
  constructor, `component1/2` and two-argument `copy` are kept (binary compatible). New
  portal-core helpers: `isValidUnder`, `isDpProp`/`dpPropKeys`, `MARGIN_SIDES`, `marginProps`,
  `modifierSupportImports`, `acceptsModifier`, `kotlinDoubleLiteral`, `kotlinDpLiteral`;
  portal-document: `isClientOp` (engine-internal undo ops are refused by the relay's dry run and
  submit alike).
  **Behaviour changes:** a component instance's `mod.*` entries were exported as invalid named
  arguments (`mod.Flex.value = 1.0`) and are no longer; a Row/Column/Box `margin` that was silently dropped from the preview is
  now rendered; the preview applies modifiers in author order (it was alphabetical); exported
  files no longer import unused layout types; `Dp(16)` (an Int literal, which does not compile) is
  now RawCode; a repeated modifier in one chain (`.flex(1.0).flex(2.0)`) and a Double/Float
  modifier argument written as an integer (`flex(1)`) are now RawCode instead of being coerced,
  while `aspectRatio(1.5f)` — the exporter's own output — is now recognized instead of RawCode.

### Library compatibility
- **portal-document** (published): `PropValue` gained a subclass in K2 (`Token`), in K3
  (`Conditional`) and two in K4 (`Template`, `ListOf`). Consumer code with an exhaustive `when`
  over `PropValue` needs a branch for each (a source break; compiled code that meets one it does
  not know throws `NoWhenBranchMatchedException`). K4 also added `Contract.unlistedFieldsUnknown`,
  a fourth constructor parameter (`copy` argument, `component4`). The 0.3.x three-argument
  constructor and `copy`, with their defaulted forms (`copy$default`, the synthetic defaulted
  constructor), are kept as hidden declarations: JVM code compiled against 0.3.x still links (the
  old `copy` keeps `unlistedFieldsUnknown`), Kotlin source resolves to the new ones, and Java
  source, which sees the old ones as synthetic, uses the four-argument forms. The klib ABI dump
  (`portal-document.klib.api`) changes additively too: the four-argument constructor and `copy`,
  `component4` and `unlistedFieldsUnknown` are added; the three-argument constructor and `copy`
  are still there.
- **portal-document, portal-core** (published): K6 and K7 add `PropValue.Arith` and
  `PropValue.IntDp`, `CondTerm`/`CondJoin`/`CondTest.Eq`, and the shared `termTypeMisfit` rule;
  new in 0.4.0 too: `Cond(field, test, negate, operand, more, join)` and
  `PropValue.Conditional(…, operand, more, join)` (K3 introduced both after 0.3.4). Wire JSON is additive: defaults are
  omitted, and JSON from 0.3.4 decodes to the same values.
- **portal-render** (published): `AppPreviewEntry` gains `screenWrapper`, `hostWrapper` and
  `compiledComponents`, all with defaults, so an existing entry compiles unchanged; new
  `PreviewWrapper`, `AppScreenFrame`, `CompiledComponent`, `CompiledCall` and
  `RenderCompiledComponent`. A per-app editor that uses `compiledComponents` needs these
  libraries and a tools release whose relay writes the adapters file. Also new:
  `PreviewBindings.text(Template)`, `PreviewBindings.intValueOf`, `WidgetNode.intListB` /
  `strListB` and the `RenderNode(node, scope)` overload.
- **Hosts on 0.3.3** (from 0.3.4, restated because guests move straight from 0.3.3): a guest built
  on 0.3.4 or later sends `TextField` / `OutlinedTextField` `align` (property tag 4 on
  `TextField`, 13 on `OutlinedTextField`) for **every** field, set or not. A Treehouse host built with 0.3.3 reports
  the unknown property to its event listener and carries on (start alignment); a host that uses
  `HostProtocol` directly with the default `ProtocolMismatchHandler.Throwing` fails on the first
  text field. Such a host needs 0.3.4 or later first, or a mismatch handler that ignores unknown
  properties.
- **Migrating an exhaustive `when` over `PropValue`:**
  ```kotlin
  when (v) {
    is PropValue.Lit -> …
    is PropValue.Bind -> …
    is PropValue.Action -> …
    is PropValue.Token -> …       // K2
    is PropValue.Conditional -> … // K3, K6
    is PropValue.Template -> …    // K4
    is PropValue.ListOf -> …      // K4
    is PropValue.Arith -> …       // K7
    is PropValue.IntDp -> …       // K7
  }
  ```
  The grammar keeps adding kinds: code that only needs some of them is better off with an
  `else ->` branch than an exhaustive `when`.

### Fixed
- **keliver-composeui (JVM):** on a headless JVM (`java.awt.headless`, a CI runner with no display),
  `safeAreaInsets()` returns zero insets instead of throwing `HeadlessException`, so `RedwoodContent` and
  `TreehouseContent` no longer fail there; a JVM with a display is unchanged (#454).
- **portal-ingest, portal-relay:** any edit of a screen whose Bindings interface extends a type
  declared in another file no longer breaks its compile (KNOWN_BUGS U37). Contract write-back
  declared, in the screen's interface, each inherited field or action the screen read
  (`/** TODO(portal) */ val title: String get() = ""`, `fun open() {}`, an Int arithmetic operand's
  `val size: Int get() = 0`, a list and a second item type) — a redeclaration without `override`; a supertype in the same file had the same effect.
  Write-back now counts a same-file supertype's members as declared, and adds nothing to an
  interface extending a type from another file. A field or action the editor cannot vouch for —
  the interface is not read whole (it extends a type from another file, or is itself declared
  elsewhere: `Contract.unlistedFieldsUnknown`) and the file neither declares nor reads it — is
  refused when the op is made, with the reason (declaring it could redeclare an inherited member;
  a bare reference may not compile). A member the file reads, or read when the relay last read
  it, is still written (an undo of deleting its only read too). On a screen whose interface is in
  another file, this refuses a plain binding of a field the file does not read, which K4 allowed.
  Every tools bundle up to 0.3.11 is affected since contract write-back was added.
- **portal-relay (tests):** a local `:portal-relay:test` run no longer claims the developer's real
  store. This repo's `keliver.portal.json` names `~/.keliver-portal`, so the first test touching the
  relay's top-level state wrote that store's owner marker, and a later run from another checkout of
  the repo exited 70 on the ownership refusal. The test task now sets `PORTAL_STORE` to a directory
  under `build/` (the relay's one-run override: no pointer is written); `HermeticTestStoreTest`
  guards it. A marker an earlier run left in `~/.keliver-portal/owner` is not removed automatically.
- **portal-relay:** an edit the document accepted but write-back then refused blocked every later
  edit of the screen until undone (§7a) — e.g. a template on a list item's field typed `Double` or
  nullable (the contract carries no item types), or a plain binding set on a screen that takes no
  bindings parameter. The relay now plans the write-back of every edit, dry run, undo and redo when
  it is made — the writer's own plan, against the file as it is — and refuses the edit (an undo or
  redo step is dropped) with the reason and "make this change in code". The write itself still
  plans again: a file that changes between the edit and its write, or an I/O failure, is still
  reported as a write-back status. An edit made while the file on disk is not the text last read
  (the author mid-edit, the file not a screen) must also be writable against that text: the author
  may save it back unchanged, which the watcher skips. Cost: one plan per accepted edit (about
  6.6 ms median on this repo's largest screen), two per refused one (about 9 ms), measured under
  the full test load (SCREEN_ARCHITECTURE §7a).
- **portal-ingest:** a statement inserted after the last statement of an `if` block was written
  after the block's closing brace (an `if` block owns its trailing whitespace, unlike a lambda).
- **portal-ingest, portal-relay:** two or more statements inserted in a row (after one kept
  statement, at a block start, into a new else) were written back in reverse order. Write-back
  now also checks every surgical result: it is read back and compared with the document, and is
  written only when they match (otherwise see the write-back guarantee above). The relay
  passes write-back the document it last wrote the file from, so an edited `Condition` keeps its
  own `if` (and comments) and a deleted one plus a new one beside it are a delete and an insert.
- **portal-ingest, portal-relay, portal (editor):** write-back no longer silently destroys author
  code. When a change could not be made in place it used to fall back to the full export
  unchecked — dropping comments, helper functions and the file's bindings parameter name, and
  writing RawCode as a `RawCode(text = …)` call that does not compile. Now the full export is
  written only when it is lossless (the file is exactly the export of its own tree) and reads
  back as the document; otherwise the change is **refused**: the file is left as it is, the
  relay logs it, and the screen's write-back status (`writeBack` on `/doc-events` and
  `/devstate`: `surgical`, `export`, `created`, `refused` or `failed`) says why — the editor shows
  it as a banner. A write error is reported the same way instead of being swallowed. The common
  reasons for the fallback are gone: every node (not only a `Condition`) is matched by identity,
  so an insert or delete beside a same-type sibling is surgical; a moved node is cut with its
  own comments and placed surgically (within a block or between blocks); inserts and changed
  values use the file's bindings parameter name and write RawCode as its text; a modifier
  reorder is written (read-back now compares modifier order). A `ReplaceRaw` that is not exactly
  one statement (`Legacy(2) // c` threw and left the document silently ahead of the file) or
  that reads as a widget is refused as an op. A CRLF line of a mixed-ending file is never
  rewritten as LF (that edit is refused), and an LF file's raw-string `\r\n` survives. The
  editor no longer wedges when an ops request gets no answer (error/timeout), and treats an
  unreadable 200 reply as unknown (refetches) instead of rolling the edit back.
- **portal-ingest, portal-relay, portal (editor):** write-back merged onto a file that had
  changed since the relay last wrote or read it (an IDE undo back to a text the relay once wrote
  was skipped as the relay's own write; an IDE save landed between an edit and its write) by
  pairing statements by position — deleting the author's statement and writing it as surgical.
  Write-back now only merges onto the file it last wrote or read; otherwise the relay reads the
  file and reports the editor's unwritten change as `discarded`. Every read of the file is
  reported (`external`/`discarded`, which clears the editor's warning), a refusal says that
  later edits of the screen are blocked too and which version first failed, the only statement
  of a block can move out and back, a statement placed first in a block no longer glues onto a
  comment above it, multi-line code can move to another depth, a move that takes a local
  declaration away from its uses is refused as an op, the text after the Bindings interface pass
  (and a new file, whose RawCode is now its own text) is what is read back, and a timeout or an
  unreadable reply keeps the editor's edit (the refetch confirms).
- **portal-ingest, portal-relay:** a CRLF screen or component was not recognized (the parser
  drops a `@Composable` before `\r\n`), so the relay's next write replaced it with an LF full
  export; it is now read as its LF text and written back CRLF. A component parameter typed
  `() -> Unit?` (a non-null function) no longer takes a `null` branch; `(() -> Unit)?` does.
- **portal (core):** an opaque component's placeholder drew its name over the "opaque" reason;
  the name now sits above the reason, each ellipsized.
- **portal (editor):** the editor parsed project components without parameter types, so every
  component looked like it had no `modifier: Modifier` parameter there (the modifier panel
  refused modifiers for components that accept them).
- **portal (ingest, exporter, editor, relay):** a text with an escape or a `$` keeps its meaning
  through an editor edit (KNOWN_BUGS U33). Ingest decoded only `\"` and `\\`, so `"A\nB"` showed a
  literal `\n` in the editor and an edit wrote `\\n` back (the device then showed a backslash and
  an `n`); a typed `$` became a string template. `portal-core` adds `kotlinStringLiteral` /
  `parseKotlinStringLiteral`, used by ingest, the generated exporter and preview mocks; the
  editor's Text field is a `<textarea>` (an `<input>` strips newlines).
  **Behaviour change:** a widget whose literal argument is a template (`"Total: ${b.total}"`) or a
  concatenation is now RawCode instead of a widget with that text; format it in the presenter and
  bind it.
- **portal-relay:** a publish whose Gradle build fails with a Kotlin "Internal compiler error" is
  built once more, with both outputs kept in `<store>/publish-logs/` (KNOWN_BUGS U34: the first
  publish after another Gradle build sometimes failed that way and passed on a retry; the cause
  is not known). Any other build failure is reported at once.

## [0.3.4] - 2026-10-16

Widget fixes for Compose UI hosts, plus one schema property. Hand-written sources changed only
in `keliver-widget-composeui`, `keliver-lazylayout-composeui`, `keliver-material-composeui` and
`keliver-material-schema`. Code generated from the schema changed with them in
`keliver-material-compose`, `keliver-material-widget`, `keliver-material-testing` and the portal
catalog (`portal-core`, `portal-render`). No dependency versions moved: Compose UI test and the
Skia desktop runtime are test-only.

**Binary-incompatible with 0.3.3** in those generated APIs. For `TextField` and `OutlinedTextField`,
the composables and the schema and testing value classes gain an `align` parameter, and the
widget interfaces an `align(Int)` member, so code compiled against 0.3.3 that uses them must be
recompiled. Guests are recompiled for every
bundle anyway. The Zipline wire format is unchanged and the property is additive on it (see
`align`, below).

The tools bundle (0.3.9) still scaffolds against 0.3.3 until a tools release moves it.

### Fixed
- **keliver-widget-composeui:** `ComposeWidgetChildren.Render()` now renders each child inside
  `key(widget)`. Before, what a child remembered (a scroll position, a text field's value, an
  animation) belonged to its INDEX, so a widget the guest inserted where another was removed
  inherited the old one's state. Found on a device: the next page of a nav stack opened at the
  previous page's scroll position. Regression test: `ComposeWidgetChildrenStateTest`.
  Scope: containers that render through `ComposeWidgetChildren` (layout Column/Row/Box,
  material containers); lazy lists and pagers are the next entry. Side effect:
  after a Treehouse code swap or hot reload re-inserts the root, host-side remembered state
  (scroll, text) starts fresh instead of surviving by position.
- **keliver-material-composeui / keliver-lazylayout-composeui:** lazy lists, lazy grids and
  pagers render each item inside `key(widget)` too, so item state follows the widget (the
  `items { }` key itself stays the index: on Android a lazy key must fit in a Bundle). Tests:
  `HostGapsTest` (grid, pager), `LazyListItemStateTest`.

The rest were found adopting Keliver in a production app (`docs/ADOPTION_RETRO_2026-10.md`),
where every host had patched them with its own widget overrides:

- **keliver-material `BottomSheet`** opens fully expanded (`skipPartiallyExpanded`): a sheet
  taller than half the screen used to stop half way, cutting off its end (often its buttons).
  It is drawn on the theme's `surface` instead of Material's `surfaceContainerLow`, slides out
  when the guest closes it instead of vanishing (and back in if the guest reopens it mid-slide),
  and closes itself when the guest gave no `onDismiss` (the guest's `visible` then still says
  true: it reopens the sheet by setting false, then true). Every dismiss still reaches the
  guest's `onDismiss`, as in 0.3.3.
- **keliver-material `Theme`** starts from the host's `MaterialTheme.colorScheme` instead of a
  fresh `lightColorScheme()`, so every colour role the guest does not set (containers, slider
  tracks, outlines) is the app's, not Material's default purple. Only when the guest asks for
  the other mode (`dark` on a light host, or the reverse) does it start from Material's scheme
  for that mode, as before. A host with no `MaterialTheme` around the content is unchanged. A
  guest `Theme` nested in another guest `Theme` now inherits the outer one's overrides.
- **keliver-material `ScrollableColumn`** no longer crashes when its height is unbounded (inside
  another vertically scrolling container, or a lazy list item): there it lays its children out
  at full height and lets the parent scroll. It now measures through `BoxWithConstraints`, so it
  cannot answer intrinsic-size queries (`IntrinsicSize.Min/Max` on a parent), which it could.

Tests: `HostGapsTest` (jvmTest, real Compose UI on the desktop JVM, headless; now run by CI).
The tests of what 0.3.3 got wrong fail on 0.3.3's widgets; the rest pin behaviour kept or added.

### Added
- **keliver-material schema:** `TextField.align` and `OutlinedTextField.align` (0 start,
  1 center, 2 end), for the text and the placeholder. A centred or end-aligned field should be
  given a width (its placeholder fills the field); at the default, layout is unchanged. Additive
  on the wire: any guest (the generated composable always sends it) on a Treehouse host built with 0.3.3 gets start alignment
  (a Treehouse host's protocol mismatch handler reports an unknown property and carries on; a host using `HostProtocol` directly defaults to the throwing handler). Like every new schema property it changes the generated `TextField` /
  `OutlinedTextField` composables' and widget interfaces' signatures: guests recompile (they
  always do, per bundle), and a host's own `TextField` / `OutlinedTextField` widget implements
  `align(Int)` (a delegating wrapper gets it for free).

## [0.3.3] - 2026-09-05

Everything in 0.3.2 (which was tagged but **never published to Maven
Central** — its release preflight hit a 60-minute CI ceiling), plus six
first-run defects found by running the portal against an app scaffolded by
`keliver-init`, from outside this repo. Central goes 0.3.1 -> 0.3.3.

Still no runtime, wire-format, or widget changes.

The portal's first run no longer writes files into your repository:

- A parameterless `GET /doc` — which is just opening the editor — created
  `main.kt` and `Compiled_main.kt` inside the app's screens directory,
  because `docFor()` defaulted to a screen literally named "main"
  independently of the active screen, and the document engine materializes
  its backing file. It now defaults to the active screen.
- A newly created screen declared `package dev.keliver.portalpublished.screens`
  — Keliver's own namespace — so the generated file did not match its
  directory and did not compile. The package is now inferred from a sibling
  screen.
- The editor opened on an empty document: a "main" screen was seeded and
  activated before the repo was scanned, while `keliver-init` writes
  `home.kt`. Seeding and activation now happen after the boot scan and
  select a screen that exists.
- `previewBuildTask` / `previewDist` defaulted to `:web-spike:`, Keliver's
  own dogfood editor, so every consumer saw `project 'web-spike' not found`
  and a red "preview build failed" chip immediately. The defaults are now
  empty, meaning "no per-app editor", and the relay reports `enabled:false`
  instead of a failure.
- The preview cache-bust only stamped `web-spike.js`, so consumers whose
  editor is `<app>-editor.js` kept a cached loader with a stale wasm hash.
  The loader name now comes from the page.
- `/projects` listed the relay's own storage directories — including
  `keys/`, which holds the signing keypair — as selectable projects.
- `keliver-init` now scaffolds `appRuntime`.

## [0.3.2] - 2026-09-05 — tagged, never published

Superseded by 0.3.3 before it reached Maven Central. The tag and its GitHub
release exist; the artifacts were never uploaded. Do not expect
`dev.keliver:*:0.3.2` to resolve.


A developer-experience release. No runtime, wire-format, or widget changes —
guest bundles built against 0.3.1 are unaffected.

Adopter tooling:

- Fixed `keliver-new-editor.sh` generating an editor that cannot compile. A
  presenter returns its screen's `Bindings` interface, which `keliver-init`
  declares in `screens/<name>.kt` next to the widget-using composable, but the
  editor scaffolder wired only `logic/` as a source dir — so the build failed
  with `Unresolved reference` and `overrides nothing`. It now accepts any
  number of source dirs, adds a sibling `screens/` automatically, and emits the
  `keliver-material-compose` / `keliver-layout-compose` dependencies that app
  source needs. Found by running the published adopter path end to end for the
  first time; each scaffolder worked in isolation.
- `keliver-portal` waits for the portal server to answer before reporting
  success, and prints the server log and exits non-zero if it does not. It
  previously slept three seconds and printed working URLs for a server that had
  already died.
- Added `keliver-portal stop` and `keliver-portal status`, backed by per-app
  run state, so an instance can be managed from another shell.
- `keliver-portal` no longer kills whatever happens to hold its ports on
  shutdown. A port owned by an unrelated project is reported, not killed, and
  startup refuses rather than fighting for it.
- `keliver-portal` builds and serves the app's own `editor/` when present, so
  the preview runs real presenters, falling back to the bundled editor if that
  build fails. Added `--rerun-tasks` and `--no-editor-build`.
- Fixed a 100% CPU busy-spin in `keliver-portal` and `keliver-dev.sh`. Both
  ended with `while true; do wait || break; done`, which never breaks once the
  last child exits because `wait` then returns 0 immediately. It reproduced
  whenever the portal was stopped out-of-band or both services crashed.

Documentation:

- Reconciled the docs after the development machine was lost. Version claims
  across eleven files pointed at up to three releases back; `CURRENT_STATE.md`
  contradicted itself, reporting six open live-preview issues when five had
  been closed with acceptance evidence; and the reference adoption it named no
  longer exists.
- The portal is now part of the onboarding path. It had zero mentions in
  `GETTING_STARTED.md` and none in `USAGE.md`, so a newcomer following the
  documented path never encountered the visual editor.
- Documented the corporate TLS-inspecting proxy failure mode, including that
  Kotlin/Wasm builds surface a rejected certificate as a missing npm package.

## [0.3.1] - 2026-07-27

Portal authoring and preview:

- Added flow declarations, derived navigation graphs, live walkthroughs with
  real presenters, preserved flow state, and start-from-any-node deep links.
- Added Project Components v2 with one required content slot, including
  recognition, expansion, editing, write-back, and tri-platform rendering.
- Added named preview personas, versioned host capability fixtures,
  deterministic HTTP replay, and an opt-in secure recording workflow that
  writes redacted candidates for explicit review.

Distribution and correctness:

- Published the reusable editor dependency graph as standalone artifacts and
  added zero-checkout guest/editor scaffolds. The release gate now proves a
  full production Wasm editor against all seven new portal/editor coordinates.
- Added compiled-versus-interpreted semantic parity gates for control flow,
  components, slots, modifiers, nesting, and action arguments.
- Added explicit runtime-version skew reporting and repeatable web, Android,
  and iOS layout evidence.
- Hardened Maven Central publishing with exact stable tags, clean-tree checks,
  Java 17 enforcement, explicit portal multiplatform CI tests, API checks, and
  a preflight job that must pass before upload.

## [0.2.0] - 2026-06-21

First Maven Central release to bundle the **`keliver-material`** widget library
(`dev.keliver:keliver-*:0.2.0`, no auth). Released via the
`publish-maven-central.yml` workflow; dogfooded end-to-end (Android APK + guest
bundle) by the first adopter app's consumer against the published artifacts.

Added:
- **`keliver-material` — ~60 Compose/Material3-parity widgets** so adopters can
  author server-driven screens without defining their own schema (layout, text,
  buttons, inputs, images, cards, chips, nav, overlays, lazy lists, feedback).
  See the "fast path" section in [docs/USAGE.md](docs/USAGE.md).
- **Universal visual-modifier system** — chain
  `Modifier.background/cornerRadius/padding/border/shadow/size/fillWidth/offset/
  blur/alpha/gradientBackground/rotate/scale/aspectRatio/animateContentSize` on
  any widget, like native Compose.
- **`RichText` + `TextSpan`** — one text block with inline mixed-style **and
  gradient-filled** runs (AnnotatedString-style spans).
- **`AnimatedBorder`** — a container with five host-side border animations
  (comet / gradientSweep / pulse / marchingAnts / glow); the animation runs
  entirely on the host with zero per-frame protocol traffic.
- **`Clickable`** — wrap any bare content to make it tappable (the addressable
  answer to `Modifier.clickable {}`, which can't be a modifier; see U6).
- **`Theme`** — server-driven Material3 light/dark palette.
- **`StyledBox`** — multi-stop gradients (colors + stops + direction),
  per-corner radii, elevation/border/offset/onClick.
- **`AsyncImage.tintArgb`**, **`Button` container/content/corner styling**, and
  styled **`OutlinedTextField`** (label, leading affix, keyboard type, error +
  supporting text), **ime-aware `BottomSheet`**.

Fixed:
- **Responsive text input** — `TextField`/`OutlinedTextField` keep a host-local
  editing buffer so keystrokes apply immediately instead of being dropped while
  the controlled value waited on the async guest echo.

Fixed / infrastructure:
- **U15 fixed — iOS Zipline cache no longer crashes on a real device.**
  `IosTreehousePlatform.newCache` created the cache directory directly
  under `NSHomeDirectory()` (the app sandbox root). That path is writable
  on the simulator but **not** on a physical device, where only
  `Documents/`, `Library/`, `Library/Caches/`, and `tmp/` are writable —
  so `okio.PosixFileSystem.createDirectory` threw
  `IOException: Operation not permitted` (EPERM) and crashed every
  Treehouse app at startup. The cache directory is now resolved via
  `NSSearchPathForDirectoriesInDomains(NSCachesDirectory, …)`, i.e.
  `<sandbox>/Library/Caches/<name>`, which is device-writable. Regression
  guard added in `keliver-treehouse-host` iosTest
  (`IosTreehousePlatformTest`). **Consumer note:** any app that shipped
  the `cacheName = "Library/Caches/<name>"` workaround must revert to a
  plain `cacheName` when adopting this build — the platform now prepends
  `Library/Caches`, so keeping the prefix would double it into a
  non-writable path. See KNOWN_BUGS U15.
- **U13 fully resolved — all 22 inherited Redwood tests revived.**
  Recovered the upstream `test-app` fixture (schema + 6 codegen
  modules + presenter + presenter-treehouse guest bundle) from git
  history, gated behind `-PkeliverWithTestApp`, and re-enabled the
  complete inherited protocol/codegen/treehouse-integration suite
  (CI runs it). Surfaced + fixed three latent fork-era bugs along the
  way: (1) the stdlib-custom-type serializer codegen bug (PR #64);
  (2) a stripped `FakeTreehouseView` test fixture; (3) `JvmHeap.kt`'s
  leak-walker allowlist missing `dev.keliver` (a package-rename
  migration miss). The presenter guest bundle compiled against
  caliclan.5 with no AppService/treehouse drift. See KNOWN_BUGS U13.

- **Test suite is now green + CI-enforced.** A test-completeness
  audit found that `./gradlew test` failed on a clean checkout and
  that *no CI workflow ran tests* (all passed `-x test`). Root
  cause: the Phase 1.5 fork strip removed upstream Redwood's shared
  `test-app` fixture, but ~22 inherited test files across 7 modules
  still imported its `com.example.redwood.testapp.*` schema — so
  they'd been non-compiling (zero coverage) and undetected. Changes:
  - Quarantined the 22 fixture-dependent files into gated
    `apps*Test` source sets (opt-in via `-PkeliverWithTestApp`).
    This **recovered** the ~25 sibling tests that shared those
    source sets and couldn't compile while the broken files sat
    alongside them.
  - Removed the dangling `:test-app:presenter-treehouse` task
    dependency that made `./gradlew test` fail at configuration.
  - Generated the **9 missing API baselines** (`apiDump`) for
    keliver-vm/nav/storage/console/http/http-annotations/
    http-codegen/image/treehouse-codegen + klib baselines for
    compose/composeui, so `apiCheck` passes.
  - Wired `test` + `apiCheck` into `ci.yml` (was build-only).
  - Full background + restoration path documented in
    `docs/KNOWN_BUGS.md` U13. The quarantined inherited tests
    (Redwood protocol/codegen internals) await a `test-app`
    fixture port — tracked, non-blocking.

New:
- `sample/` — **Production-mode bundle validated**. Prior testing
  ran only the Development (unminified) Zipline bundle; the
  Production pass exercises the R8/DCE-minified ship path on a
  Pixel 9 emulator (API 37). 0 bugs found. Specifically confirms
  Kotlin/JS DCE does **not** strip the reflectively-loaded
  `@KeliverAppService` `Companion.Adapter` (Zipline's IR plugin
  pins it as a retained root) and minification preserves the
  name-based adapter lookup — the highest-risk failure mode for
  the new codegen path in Production. Signed-manifest verification
  (`ManifestVerifier.SignatureChecks`) remains a documented
  follow-up. Full case study in `sample/TESTING.md`.

- `dev.keliver:keliver-treehouse-codegen` — **validated against
  DevoStatus (~120-widget schema, 7+ host services)**. First
  real-world adopter migration: replaced the production
  `ManualSduiAppServiceAdapter.kt` (~95 LoC) with the
  `@KeliverAppService` annotation + 5-line companion wrapper.
  End-to-end verified on Pixel 9 emulator: same Zipline RPC
  sequence, all widget categories render, chip-tap recompose
  works. Confirms the processor + runtime helper are
  production-ready, not just sample-correct.

  Surfaced one adopter prerequisite — KSP must be on the
  `-2.0.x` API line (codegen built against KSP 2.0). Using a
  `-1.0.x` version trips the misleading
  `ksp-<v>-1.0.x is too old for kotlin-2.3.10` config error.
  Documented in U12.

- `dev.keliver:keliver-treehouse-codegen` — KSP processor that
  emits `Generated<Name>Adapter` open classes for
  `@KeliverAppService`-annotated interfaces. Closes the second
  half of U12; adopter cost drops to **~5 LoC + zero
  `@file:Suppress`** (a companion-object wrapper on the
  interface itself). The 5 lines are unavoidable: Zipline IR
  looks up `<Interface>.Companion.Adapter` by name at code-load
  time, and KSP can't inject members into an existing companion
  object. Generated class is `internal` so the public API stays
  clean.

  4 fixture tests via `dev.zacsweers.kctfork:ksp` cover the
  happy path (correct generated source for an interface + its
  inherited `AppService` members), serial-name propagation, and
  the validation diagnostics (rejects classes, rejects
  interfaces that don't extend `AppService`).

  Sample migrated as a proof of API: `SampleAppService.kt`
  drops from ~30 LoC + `ManualSampleAppServiceAdapter.kt`
  (~70 LoC) to a single `@KeliverAppService`-annotated
  interface with the 5-line companion wrapper. End-to-end
  verified on Pixel 9 emulator (API 37): same Zipline RPC
  sequence, same "Hello, Keliver!" rendered.

- `@KeliverAppService` source-retention annotation in
  `keliver-treehouse` — marker that the codegen processor
  picks up. Zero runtime weight (SOURCE retention).

- `sample/benchmarks/` — Performance Phase 2 scaffolding.
  AndroidX Macrobenchmark `ColdStartBenchmark` (cold + warm
  variants) for measuring the sample's startup latency. Includes
  a new `benchmark` build type on `:host-android` configured to
  satisfy Macrobenchmark's safety checks: `isDebuggable = false`,
  debug-key signed (so adb-install works without a release
  keystore), `<profileable android:shell="true">` in the
  manifest, `androidx.profileinstaller` baked in. Runs via
  `./gradlew :benchmarks:connectedBenchmarkAndroidTest`.

  Known limitation: emulator `dumpsys gfxinfo … framestats` is
  slow to populate post-launch, which trips Macrobenchmark's
  activity-launch detection. Physical-device runs work; emulator
  runs need
  `testInstrumentationRunnerArguments["androidx.benchmark.suppressErrors"]
  = "EMULATOR"` (already set) and may still hit the underlying
  upstream issue. See `docs/PERFORMANCE.md` § "Phase 2 known
  limitation" for the full writeup.

- `dev.keliver.treehouse.KeliverAppServiceAdapter<T>` +
  `keliverReturningFunction()` helper + Keliver-blessed
  typealiases for `OutboundCallHandler` / `OutboundService` —
  cuts the [Zipline #765](https://github.com/cashapp/zipline/issues/765)
  manual-adapter boilerplate from ~95 LoC + 7-entry
  `@file:Suppress` to ~70 LoC + 2-entry `@file:Suppress`.
  Adopter imports come from `dev.keliver.treehouse` instead of
  `app.cash.zipline.internal.bridge.*`. Sample's
  `ManualSampleAppServiceAdapter.kt` migrated to the helper as a
  proof of API + ongoing usage example. Closes part of ROADMAP
  item #6; the KSP-based annotation-driven follow-up (full
  elimination of the boilerplate) is queued.

- `docs/KNOWN_BUGS.md` U12 — codifies the [Zipline #765](https://github.com/cashapp/zipline/issues/765)
  manual-adapter requirement that every Keliver `AppService`
  subinterface hits. Documents the symptom (`Constructor 'Adapter.<init>'
  can not be called` at QuickJS load), the root cause (Zipline IR
  plugin can't generate adapters for interfaces that transitively
  extend `ZiplineService` via `AppService`), the ~95-line manual
  workaround, and two possible Keliver-side fix approaches.
  Surfaced during the sample app's first end-to-end test run
  ([`sample/TESTING.md`](sample/TESTING.md)).

- `sample/` — **end-to-end tested on both Android and iOS.** The
  Android pass on a Pixel 9 emulator (API 37) surfaced 5 latent
  bugs/gaps between the README and what shipped: (1) Zipline IR
  plugin missing from every module with `take`/`bind` calls, (2)
  `kotlinSerialization` missing from `:shared`, (3)
  `Adapter.<init>` IrLinkageError per U12, (4) silent failures
  with no `EventListener` wired, (5) README referenced a
  nonexistent `serveDevelopmentZipline` Gradle task.

  The iOS pass on an iPhone 17 Pro simulator (iOS 26.3.1, Xcode
  26.3) surfaced 3 additional bugs/gaps: (iOS-#1) Xcode Run Script
  couldn't find `sample/gradlew`, (iOS-#2) no iOS-side
  `EventListener` (parity with Android #4), (iOS-#3)
  `NSLog("%@", kotlinString)` crashes with `EXC_BAD_ACCESS` on
  Xcode 26.3's pointer-authentication when called from
  Kotlin/Native. All 8 findings fixed in tree.

  Cross-platform parity confirmed: the five Android-side fixes
  apply unchanged on iOS, and only the three iOS-platform-specific
  findings (build-script, NSLog crash) are new. Full debugging log
  in [`sample/TESTING.md`](sample/TESTING.md) with separate
  Android and iOS case studies.

  Ready-made Xcode project at [`sample/iosApp/`](sample/iosApp/)
  links the `KeliverSampleHost.framework` and runs against the
  same `python3 -m http.server`-served bundle as the Android side.

- `docs/PERFORMANCE.md` + `scripts/measure-baselines.sh` — baseline
  performance measurements for adopter planning. Covers four metric
  categories:

  * **Measured today.** APK size (debug 13.4 MB / release 10.8 MB),
    Zipline bundle (Development 2.8 MB / Production 732 KB —
    *of which Keliver own-code is 12 KB*), iOS framework size,
    cold + warm build times. Reproduced from `sample/` against
    `1.0.0-caliclan.4-SNAPSHOT`.

  * **Methodology + target SLAs for runtime metrics.** Cold start
    (proposed P50 ≤ 800 ms / P95 ≤ 1500 ms via AndroidX
    Macrobenchmark), warm mount (P50 ≤ 100 ms via Compose snapshot
    observer), update latency (P50 ≤ 16 ms — single frame at 60 Hz),
    memory footprint (idle overhead ≤ 25 MB beyond a native-Compose
    baseline). Implementation queued for `keliver-benchmarks/` in
    the perf workstream's Phase 2.

  * **Comparison baselines.** Native-Compose-only and upstream
    Cash App Redwood 0.18.0 reference points documented as Phase 3
    (adopter-demand-gated).

  * **Reproducibility.** `scripts/measure-baselines.sh [--cold]`
    rebuilds + emits `key=value` lines that can be diffed across
    releases or piped into a CI artifact. Portable across macOS
    (BSD `stat`) and Linux (GNU `stat`).

  Closes the "performance baselines" line item from the post-caliclan.4
  roadmap. Phase 2 (device-level instrumentation) and Phase 3
  (comparison baselines) are tracked in `docs/PERFORMANCE.md`'s
  roadmap table.

- `sample/` — standalone Gradle build that's the smallest faithful
  Keliver setup adopters can copy. Covers every required moving
  part: a 2-widget custom `@Schema` (`Box`, `Text`), the four
  codegen modules (widget / modifier / protocol-host /
  protocol-guest), a Kotlin/JS `:guest` bundle, a Compose
  Multiplatform `:host-compose` module producing a
  `KeliverSampleHost.framework` for iOS, and a thin
  `:host-android` Android application shell. The whole thing
  renders one `Text` widget reading "Hello, Keliver!" — minimal
  but end-to-end. Adopters point their Swift app at
  `MainKt.MainViewController()` for iOS; the Android side is a
  standard `MainActivity` + `TreehouseAppFactory(...)`. Folds in
  the iOS-host-validation work that was tracked separately in
  the roadmap. See [`sample/README.md`](sample/README.md) for the
  runbook + adoption walkthrough.

- `dev.keliver:keliver-http-codegen` — KSP processor that reads
  `@KeliverApi`-annotated interfaces from `keliver-http-annotations`
  (Phase 1) and emits a companion `*Impl(KeliverHttp)` class per
  interface. Phases 2 + 3 of issue #18; ships the codegen MVP covering
  `@GET`, `@POST`, `@PUT`, `@DELETE`, `@Path`, `@Query`, `@Body`,
  `@Header`, and `@HeaderMap`. Adopter integration:

  ```kotlin
  plugins {
      id("com.google.devtools.ksp")
  }

  dependencies {
      implementation(libs.keliver.guest)   // pulls keliver-http-annotations transitively
      ksp("dev.keliver:keliver-http-codegen:1.0.0-caliclan.4-SNAPSHOT")
  }
  ```

  The processor validates:
  - `@KeliverApi` only on interfaces (rejects classes)
  - All methods must be `suspend`
  - Exactly one HTTP-method annotation per method
  - `@Body` only on `@POST` / `@PUT`; rejected on `@GET` / `@DELETE`
  - Exactly one parameter annotation per parameter
  - Every `{name}` placeholder in the path template has a matching
    `@Path("name")` parameter (and vice versa — orphan `@Path`
    parameters fail the build)
  - `@HeaderMap` parameter must be `Map<String, String>` or
    `Map<String, String?>` (other shapes rejected)

  `@HeaderMap` codegen spreads via `putAll(headers)` for non-nullable
  value maps; for `Map<String, String?>`, emits a `forEach` filter
  that drops null values before insertion — keeps the wire-level
  `Map<String, String>` invariant on `HttpRequest.headers`.

  Generated code uses inline + reified KeliverHttp helpers
  (`http.get<Res>(path, query, headers)`, `http.post(path, body, ...)`
  etc.), so JSON serialization picks up the adopter's
  `KeliverHttp.json` configuration without extra wiring. Auto-service
  registration via `dev.zacsweers.autoservice:auto-service-ksp` — no
  manual META-INF/services entry needed.

  Test coverage: 11 fixture tests via `dev.zacsweers.kctfork:ksp`
  (kotlin-compile-testing fork) — 5 happy-path generated-source
  assertions covering each HTTP verb + `@Path` substitution + both
  `@HeaderMap` shapes, plus 6 validation-diagnostic assertions
  covering each rejected misuse. Tests compile real Kotlin fixture
  sources with the processor installed and assert on either exit
  code or the generated `*Impl.kt` content.

- `dev.keliver.gradle.BundleSizeBudgetTask` — Gradle task that fails
  the build if the sum of `.zipline` bundle module sizes exceeds a
  configurable budget. Adopters register it on their guest module:

  ```kotlin
  tasks.register<dev.keliver.gradle.BundleSizeBudgetTask>("checkBundleSize") {
      bundleFiles.from(fileTree("build/zipline") { include("*.zipline") })
      maxBytes.set(500_000L)
      warnAtBytes.set(400_000L)   // optional soft threshold
  }
  tasks.named("check") { dependsOn("checkBundleSize") }
  ```

  Error output ranks files by size so size-regression diagnosis
  is one log read: the largest file is usually the regression. Soft
  warn threshold is optional. 6/6 unit tests via `ProjectBuilder`.
  Shipped from `keliver-gradle-plugin` — no new plugin id, register
  the task type directly.

- `dev.keliver:keliver-http-annotations` — Retrofit-style HTTP API
  annotations (`@KeliverApi`, `@GET`, `@POST`, `@PUT`, `@DELETE`,
  `@Path`, `@Query`, `@Body`, `@Header`, `@HeaderMap`). Phase 1 of
  the codegen workstream from issue #18; ships the annotation API
  surface so adopters can preview the shape and start drafting
  `@KeliverApi` interfaces today. All annotations are `SOURCE`
  retention — zero runtime weight. The KSP processor that consumes
  them and generates `*Impl(http: KeliverHttp)` classes is queued
  for the next development cycle — full multi-phase design is in
  `docs/HTTP_API_CODEGEN_DESIGN.md`. Re-exported through
  `dev.keliver:keliver-guest`.

Docs:
- USAGE.md § "Reactive data — `Flow<T>` vs Observer callbacks": new
  section explaining when to use Zipline's native `Flow<T>` wire
  type vs the Observer-callback pattern ServerDrivenUI currently
  uses. Includes a side-by-side decision table, the U1 / dispatcher
  caveats, and the recommendation for new providers on caliclan.3+
  to prefer `Flow<T>` returns.
- KNOWN_BUGS U1: clarifies that the suspend-bind hang is specific to
  `suspend fun X(...): List<@Serializable T>` shapes — a non-suspend
  method returning `Flow<T>` is wire-safe because Zipline's
  `FlowSerializer` marshals it as a service proxy rather than an
  inline collection.

New:
- `Spec.requireSerializersOf(vararg types: KType)` — bulk-validate
  that every wire type used across a host's `ZiplineService`
  interfaces has a registered `KSerializer` in the spec's
  `serializersModule`. Equivalent to calling
  `requireSerializerOf<T>()` N times, but the bulk form is more
  discoverable and shorter at each call site:

  ```kotlin
  override suspend fun bindServices(treehouseApp, zipline) {
      requireSerializersOf(
          typeOf<Quote>(),
          typeOf<Wallpaper>(),
          typeOf<SavedCardKey>(),
          typeOf<List<Quote>>(),   // verifies Quote transitively
      )
      bindWithTimeout {
          zipline.bind<HostQuotesProvider>("quotes", impl)
      }
  }
  ```

  Catches U3 (kotlinx-serialization plugin missing on the module
  declaring the type) plus the U4-adjacent silent-failure shape: a
  `SerializationException` thrown inside a `ZiplineService`
  callback's response handler gets swallowed by the protocol path,
  leaving the guest with no response, no error, no log. Validating
  every wire type at bind time forces the failure into the
  actionable surface instead. Multiplatform — works on Android,
  iOS, and JVM hosts. Returns the resolved `KSerializer<*>` list
  in input order. Closes issue #30 (bind-time approach; runtime
  instrumentation is queued as a separate safety-net follow-up).

- `MissingSerializerException` now exposes a public-by-default
  string-named constructor (`@PublishedApi internal`) plus the
  existing `KClass<*>` overload, so the bulk helper can use a
  human-readable type display for generics like `List<Quote>`.

Fixed:
- Schema parser rejects `@Composable` lambdas as `@Property`. Adopters
  who naively reach for `@Property val content: @Composable () -> Unit`
  to model a composition slot got a silent runtime no-op — the codegen
  saw a function-typed property, generated RPC-callback wiring, and
  the @Composable annotation got dropped at the proxy boundary. The
  schema parser FIR check now rejects the shape at build time with a
  clear message pointing at the canonical `@Children` workaround.
  Closes issue #31.

New:
- `dev.keliver.zipline-shapes` Gradle plugin
  (`keliver-gradle-plugin`) — build-time lint that rejects
  `ZiplineService` interface methods with function-typed parameters
  (`(T) -> Unit`, `((A) -> B)?`, etc). The bad signature compiles
  silently today but produces a runtime-broken proxy on `take<T>()`
  in the guest, with every method call no-oping silently —
  KNOWN_BUGS U11. Apply the plugin in any module that declares
  `ZiplineService` interfaces:

  ```kotlin
  plugins {
      id("dev.keliver.zipline-shapes")
  }
  ```

  The plugin auto-registers a `validateZiplineServiceShapes` task,
  scans every `.kt` under `src/`, fails the build with the offending
  interface name + parameter snippet + canonical workaround (a
  callback `ZiplineService` like `SnackbarResultCallback`), and
  hooks into the `check` lifecycle. Replaces the inline Gradle
  task ServerDrivenUI used to ship — adopters get the lint for
  free now. See issue #29, `docs/KNOWN_BUGS.md` U11.

- `dev.keliver:keliver-nav` — guest-side typed navigation. Replaces
  the per-app `HostNavigator` RPC-per-route pattern with a
  guest-owned back stack and a `KeliverNavController<R>` API that
  mirrors Compose Navigation ergonomics.

  Adopters define routes as a sealed interface (args inline,
  type-checked at the call site); `rememberKeliverNavController<R>(start)`
  + `KeliverNavHost(controller) { route -> when … }` is the entire
  setup. Nested screens read the controller via
  `currentKeliverNavController<R>()`.

  Each stack entry is wrapped in its own `SaveableStateHolder` slot,
  so a screen's `rememberSaveable` state survives a navigate-away-
  and-back round-trip; popped entries get their state cleared.

  Controller API: `current`, `backstack`, `canPop`, `navigate`,
  `pop`, `popUntil { … }`, `replaceAll`. v1 is pure guest — host-aware
  back stack, deep linking from the host, and animated transitions
  are queued as additive future work and won't break the existing
  call shape when they land.

  Re-exported through `dev.keliver:keliver-guest`. See issue #25,
  `docs/USAGE.md` "Typed navigation in the guest".

Changed:
- POM metadata for every published artifact now reflects the Keliver fork
  rather than the upstream Cash App Redwood project. Adopters inspecting
  published artifacts (or any consumers using Maven's POM-driven tooling)
  see Keliver-branded `<name>`, `<description>`, `<url>`, `<developers>`,
  and `<scm>` instead of inherited `cashapp/redwood` values. License stays
  Apache-2.0. Required cleanup before Maven Central publishing (Phase 5);
  also removes a real source of confusion on GitHub Packages today.
  Closes #11.

New:
- `dev.keliver:keliver-http` — HTTP shim. `HostHttpProvider :
  ZiplineService` is a generic HTTP proxy the host implements once with
  its existing `HttpClient` (Ktor / Retrofit / OkHttp / etc.).
  `KeliverHttp` is the guest-side typed wrapper exposing `get<Res>`,
  `post<Req, Res>`, `put<Req, Res>`, `delete<Res>`, plus empty-body
  helpers `deleteUnit`, `postEmpty<Res>`, `putEmpty<Res>`, and
  `requestRaw`. Built on inline + reified kotlinx-serialization.
  Non-2xx responses raise `KeliverHttpException(status, body)`.
  Adopters replace N per-endpoint `HostXxxProvider` services with
  one host binding plus a typed API class per backend. Wire types
  (`HttpRequest`, `HttpResponse`) are wire-additive — all fields
  default-valued so future additions (binary bodies, cache policy,
  streaming) can append without breaking older clients. Re-exported
  through both facades. See issues #7 + #28, `docs/USAGE.md`
  "API calls from the guest".

- `dev.keliver:keliver-storage` — key/value persistence shim.
  `HostStorage : ZiplineService` is a minimal `get` / `set` / `keys`
  contract the host implements once with its backend of choice
  (`DataStore<Preferences>` on Android, `NSUserDefaults` on iOS, a
  file-backed JSON blob, an SQLite KV table). `KeliverStorage` is the
  guest-side typed wrapper: `suspend inline fun <reified T> get(key)`
  / `set(key, value)` / `remove(key)` / `keys(prefix)`, with values
  round-tripping through kotlinx-serialization. Closes the common need
  for cross-mount persistence without forcing adopters to write a new
  `HostXxxProvider` per saved-state shape. Re-exported through both
  facades. See issue #10, `docs/USAGE.md` "Key/value persistence from
  the guest".

- `docs/MIGRATION_FROM_REDWOOD.md` — migration guide for teams moving
  from upstream Cash App Redwood (any version up to `0.18.0`) to
  Keliver. Covers what's identical (wire format, runtime semantics,
  type names), what's renamed (Maven coordinates, Gradle plugin IDs,
  package paths), what's removed (Phase 1.5 View / UIView / DOM
  module trim), what's added (production-hardening helpers, facades,
  vm/http/storage shims), a `sed` script handling 90%+ of the rename
  surface, and a step-by-step migration checklist. Closes #13.

- `dev.keliver:keliver-console` — standard host-bound logging service.
  `KeliverConsole : ZiplineService` is the canonical `fun log(level,
  message)` contract every adopter previously rewrote from scratch.
  `DefaultKeliverConsole(tag)` ships as a reference impl that emits
  `"[$tag/$level] $message"` via `println` (lands on Logcat on Android,
  the Xcode console on iOS, stdout on JVM). Subclass and override
  `output(line)` to route through `android.util.Log`, `os_log`, SLF4J,
  or whatever your app uses. Re-exported through `keliver-host`. See
  issue #27, `docs/USAGE.md` Step 2.

- `dev.keliver:keliver-image` — one-line Coil 3 setup. Closes the
  long-standing KNOWN_BUGS U5 silent-failure shape (blank AsyncImage
  with no exception). `KeliverImage.installSingleton()` registers a
  platform-appropriate Coil 3 `ImageLoader` singleton with a default
  network fetcher: OkHttp on Android / JVM (zero new transitive
  weight — OkHttp ships with Zipline anyway), Ktor 3 + Darwin engine
  on iOS. Adopters call it once near the top of their root
  `@Composable`; `AsyncImage` then renders correctly. Configurable
  via `crossfade`, `fetcher`, and `additional` parameters to override
  the default fetcher or tune the `ImageLoader.Builder` (cache size,
  interceptors, custom mappers). Re-exported through the
  `keliver-host` facade. See issue #26, `docs/USAGE.md` "If you use
  AsyncImage", `docs/KNOWN_BUGS.md` U5.

- `dev.keliver:keliver-vm` — guest-side ViewModel helper module.
  `KeliverViewModel` base class owns a `viewModelScope` (`SupervisorJob` +
  `Dispatchers.Main`, the Zipline dispatcher) and an `onCleared` hook;
  the `keliverViewModel { factory() }` `@Composable` entry point
  constructs the VM on first composition, returns the same instance
  across recompositions, and cancels the scope when the hosting
  `@Composable` leaves the tree. Closes the cosmetic gap with native
  Compose-Android ViewModel ergonomics for the parts that port (scope,
  recomposition survival, lifecycle hook). Re-exported through
  `dev.keliver:keliver-guest`. See issue #6 and `docs/USAGE.md` —
  "ViewModel-like patterns in the guest".

- `dev.keliver:keliver-host` and `dev.keliver:keliver-guest` —
  facade modules that aggregate the public adopter-facing surface
  through `api` dependencies. A host module can drop its 8-line
  Keliver dependency block (`keliver-treehouse-host`,
  `keliver-treehouse-host-composeui`, `keliver-compose`,
  `keliver-widget`, `keliver-runtime`, `keliver-protocol`,
  `keliver-protocol-host`, `keliver-treehouse`, plus `zipline` and
  `zipline-loader`) in favor of `implementation(libs.keliver.host)`;
  a guest module collapses its 7-line equivalent into
  `implementation(libs.keliver.guest)`. The pre-facade per-module
  imports continue to work — the facade is additive. See
  PUBLIC_LAUNCH_ROADMAP.md Phase 2 and `docs/USAGE.md` for the
  adoption snippets.

Changed:
- `KeliverViewModel.onCleared()` visibility narrowed from `public open`
  to `protected open`. The Compose helper invokes it through a
  framework-internal trampoline (`@PublishedApi internal
  clearInternal()`), matching the encapsulation pattern Android's
  `ViewModel` uses (`clear` internal → `onCleared` protected).
  Adopters can still override `onCleared` for cleanup; the only break
  is calling `vm.onCleared()` from outside the VM class, which had no
  legitimate use case. Safe pre-1.0-release polish.
- `keliverViewModel { ... }` accepts an optional `key: Any? = null`
  parameter. When `key` changes between recompositions, the current
  VM's `onCleared` runs and the factory builds a fresh instance.
  Mirrors Android's `viewModel(key = ...)` pattern. Useful for
  screens parameterized by an upstream value (`userId`, list filter,
  navigator entry id) that should produce a clean VM when the value
  changes. Existing call sites (no key) keep their current behavior.

Fixed:
- Nothing yet.


## [1.0.0-caliclan.3] - 2026-05-17

Production-hardening release. Mitigations + outright fixes for the
silent-failure shapes the ServerDrivenUI / DevoStatus integration
surfaced over the prior weeks. See `docs/KNOWN_BUGS.md` in the
ServerDrivenUI reference repo for the full historical context per
entry.

New:
- `TreehouseApp.Spec.retain(service)` — strong-ref pass-through helper that
  keeps the given service reachable for the lifetime of the Spec (the
  lifetime of the TreehouseApp). Use this when binding inline anonymous
  service implementations: `zipline.bind<HostFoo>("foo", retain(object :
  HostFoo { … }))`. Zipline holds only weak references internally, so
  inline anon objects were previously GC-eligible the moment `bindServices`
  returned, causing the first guest call to throw "no such service
  (service closed?)". `retain()` removes the requirement to remember the
  `val`-field pattern. Closes integration bug U7 in the ServerDrivenUI
  reference repo.
- `Spec.retainedServices: List<Any>` — read-only view of services
  currently retained, for diagnostics or tests.
- `Spec.bindWithTimeout(timeoutMillis = 30_000L) { block }` — wraps a
  `zipline.bind`/`zipline.take` call with a deadline. Throws
  `ZiplineBindTimeoutException` with a diagnostic message if the bind
  doesn't return in time. Turns two silent-hang failure modes into one
  actionable exception:
  - KNOWN_BUGS U1: `suspend fun X(...): List<@Serializable T>` makes
    bind block forever on Zipline 1.26.
  - KNOWN_BUGS U2: Zipline Gradle plugin not applied to the module
    calling `bind`.

  Healthy binds return in milliseconds, so the timeout never fires in
  normal operation.
- `ZiplineBindTimeoutException` — public exception class thrown by
  `bindWithTimeout`. Carries the underlying
  `TimeoutCancellationException` as `cause`. Message names both U1 and
  U2 as candidates plus the workaround for each.
- `Spec.requireSerializerOf<T>()` — bind-time pre-flight check that
  resolves a `KSerializer<T>` from `serializersModule` and throws
  `MissingSerializerException` with a clear diagnostic if it can't.
  Catches U3 (kotlinx-serialization plugin missing on the module
  declaring a `@Serializable` type) at bind time rather than at first-
  call time. Optional helper — call once per wire type at the top of
  `bindServices` for the strongest diagnostics.
- `MissingSerializerException` — public exception class thrown by
  `requireSerializerOf`. Names the type that couldn't be resolved plus
  the two known causes (missing `@Serializable` annotation, missing
  kotlinx-serialization plugin).

Changed:
- Nothing yet.

Fixed:
- **Schema parser rejects function-typed `@Modifier` properties at build time.**
  Previously, declaring a property like `val onClick: () -> Unit` on a
  `@Modifier` data class compiled on JVM but produced invalid Kotlin in the
  protocol-guest JS codegen output (`ContextualSerializer(Function0<Unit>::class)`
  — class literals aren't allowed on parameterized types). The integrator
  saw a cryptic "expecting class body" error in generated code they didn't
  write. The parser now rejects this shape with a clear message pointing
  at the canonical workaround (put click handlers on widgets as a regular
  `@Property` — see `Button.onClick` / `Box.onClick`). Closes integration
  bug U6 in the ServerDrivenUI reference repo.
- **Modifier serializer codegen no longer white-screens on enum properties.**
  Previously the protocol-guest generator emitted
  `ContextualSerializer(MyEnum::class)` without the fallback constructor
  args for any enum field on a `@Modifier` whose `@Serializable`
  annotation the FIR parser couldn't detect (cross-module enum types
  are the common case). At runtime the encode call threw
  `SerializationException`, which the protocol path swallowed silently,
  resulting in a blank `TreehouseContent` with zero logs — the worst
  documented failure shape in the integration. The codegen now emits the
  `MyEnum.serializer(), emptyArray()` fallback for every non-parameterized
  `ClassName` typed property; `ContextualSerializer` then falls through
  to the auto-generated `.serializer()` companion. Types that aren't
  `@Serializable` produce a clear compile error referencing the missing
  `.serializer()` companion instead of a silent runtime white screen.
  Closes integration bug U10 in the ServerDrivenUI reference repo.


## [1.0.0-caliclan.2] - 2026-04-30

Phase 1.5 cleanup. Keliver now ships only Compose Multiplatform-relevant
modules.

Removed:
- `keliver-layout-{view,uiview,dom}`
- `keliver-lazylayout-{view,uiview,dom}`
- `keliver-ui-basic-{view,uiview,dom}`
- `keliver-widget-{view-test,uiview-test}`
- `keliver-dom-testing`
- `keliver-leak-detector-zipline-test`
- Upstream `test-app/` integration tests
- Upstream `samples/` (Counter, EmojiSearch demo apps)

Module count: 60 → 47. Wire format unchanged from `caliclan.1`;
consumers can upgrade transparently.


## [1.0.0-caliclan.1] - 2026-04-29

Initial Keliver fork from CashApp Redwood `0.18.0`. No functional
changes from upstream — only renames + group/version reset.

Changed:
- Maven group `app.cash.redwood` → `dev.keliver`
- Module names `redwood-*` → `keliver-*`
- Package paths `app.cash.redwood.*` → `dev.keliver.*`
- Version reset to `1.0.0-caliclan.1`

Wire format identical to upstream `0.18.0` — Caliclan migration
verified end-to-end on Android + iOS with no behavior changes.


## [0.18.0] - 2025-08-01
[0.18.0]: https://github.com/cashapp/redwood/releases/tag/0.18.0

New:
- Schema `@Widget`s can now set `internalComposable = true` to have their `@Composable` functions generated as internal. This will require that you define a public version in the main sources of the module which generates the functions. This can be used to hide old widgets that should no longer be used, create more complex widget protocols away from callers, and to conditionally split implementation between two bindings, for example.
- UI changes which come from Treehouse are now converted to their final value on a background thread. Previously JSON deserialization happened on the background thread to an intermediate model, but mapping that model to the final value still occurred on the main thread.

Changed:
- Schema dependencies can now be a graph (i.e., dependencies can have their own dependencies), but the entire transitive set needs to be redeclared on the root schema (for the protocol to work properly).
- Compose UI widget type has been changed from `@Composable () -> Unit` to `@Composable (Modifier) -> Unit` to support unscoped modifiers.
- JVM and Android artifacts now target Java 11 bytecode, as the upstream Compose dependencies now all target Java 11.
- The host protocol type has been renamed from `ProtocolFactory` to `HostProtocol`. An instance of `HostProtocol` is now required when constructing a `TreehouseAppFactory`.
- Enforce that event properties declared in your schema always return `Unit`.
- The root node's children are now identified using the tag 99,999 instead of 1. This attempts to prevent accidentally using the value for non-root nodes. The old value is still supported by the actual root node for compatibility with older guest code.
- In-development snapshots are now published to the Central Portal Snapshots repository at https://central.sonatype.com/repository/maven-snapshots/.

Fixed:
- Don't double insets on insets-aware `UIViews`. Previously we offered the same insets via two mechanisms, which could result in double insets.
- Don't conflate `CrossAxisAlignment.Stretch` with `Contraint.Fill`. We had a bug where `CrossAxisAlignment.Stretch` would cause children to fill their parent container.
- Honor the inbound max width for `Row` and `Column` layouts using `Constraint.Wrap` on iOS. This is necessary for child components that can wrap, like text.
- Using "stretch" cross-axis alignment on a lazy list now works correctly in Compose UI.

Upgraded:
- Kotlin 2.2.0
- Zipline 1.21.0


## [0.17.0] - 2025-01-30
[0.17.0]: https://github.com/cashapp/redwood/releases/tag/0.17.0

Breaking:
- Treehouse hosts running Redwood 0.11.0 or older are not longer actively supported. They will continue to work, but they will experience indefinite memory leaks of native widgets.
- Old, deprecated overloads of `ZiplineTreehouseUi.start` have been removed. The new overloads have been available since Redwood 0.8.0 for over a year.

New:
- `UIConfiguration.viewInsets` tracks the safe area of the specific `RedwoodView` being targeted. This is currently implemented for views on Android and UIViews on iOS.
- `ConsumeInsets {}` composable consumes insets. Most applications should call this in their root composable function.
- Add `TestRedwoodComposition.setContentAndSnapshot` function which is a fused version of `setContent` and `awaitSnapshot`, except that it guarantees the returned snapshot is the result of the initial composition of the content without any additional frames sent.

Fixed:
- Fix inconsistency in margin application between `ComposeUiBox` and `ViewBox`.
- Add support for the Height modifier in `ComposeUiBox`.
- Add support for the Width modifier in `ComposeUiBox`.
- Call `DisposableEffect` when a screen is unbound. We were only calling these when the effect was removed from the composition.
- Support `movableContentOf` in Treehouse (and generally in the Redwood protocol). Note: this requires the host be running version 0.17.0 or newer.
- Fix case where `Column` and `Row` would not update their intrinsic size on iOS if they are not a child of another `Column` or `Row`.


## [0.16.0] - 2024-11-19
[0.16.0]: https://github.com/cashapp/redwood/releases/tag/0.16.0

New:
- Redwood publishes what's happening in bound content through the new `Content.State` type.
- Accept a `ZiplineHttpClient` in `TreehouseAppFactory` on Android.

Changed:
- Drop support for non-incremental layouts in `Row` and `Column`.
- Support for `@Default` annotation has now been removed, as detailed in the 0.15.0 release.

Fixed:
- Fix a layout bug where children of fixed-with `Row` containers were assigned the wrong width.
- Fix inconsistencies between iOS and Android for `Column` and `Row` layouts.
- Fix a layout bug where `Row` and `Column` layouts reported the wrong dimensions if their subviews could wrap.
- Correctly update the layout when a Box's child's modifiers are removed.
- Fix a layout bug where children of `Box` containers were not measured properly.
- Fix a bug where `LazyColumn` didn't honor child widget resizes.

Breaking:
- Replace `CodeListener` with a new `DynamicContentWidgetFactory` API. Now loading and crashed views work like all other child widgets.


## [0.15.0] - 2024-09-30
[0.15.0]: https://github.com/cashapp/redwood/releases/tag/0.15.0

New:
- Default expressions can now be used directly in the schema rather than using the `@Default` annotation. The annotation has been deprecated, and will be removed in the next release.
- `EventListener.Factory.close()` is called by `TreehouseApp.close()` to release any resources held by the factory.
- Lambda parameter names defined in the schema are now propagated to the generated composable and widget interface.
- `ResizableWidget` is an interface that `UIView` widgets must use if their intrinsic sizes may change dynamically. It notifies any enclosing parent views to trigger a new layout.

Changed:
- Removed Wasm JS target. We are not ready to support it yet.

Fixed:
- Breaking the last remaining retain cycle in `UIViewLazyList`.
- Don't leak the `DisplayLink` when a `TreehouseApp` is stopped on iOS.
- Correctly handle dynamic size changes for child widgets of `Box`, `Column`, and `Row`.
- Don't clip elements of `Column` and `Row` layouts whose unbounded size exceeds the container size.
- Correctly implement margins for `Box` on iOS.
- Correctly handle dynamic updates to modifiers on `Column` and `Row`.


## [0.14.0] - 2024-08-29
[0.14.0]: https://github.com/cashapp/redwood/releases/tag/0.14.0

New:
- Source-based schema parser is now the default. The `useFir` Gradle property has been removed.
- `TreehouseAppFactory` accepts a `LeakDetector` which can be used to notify you of reference leaks for native UI nodes, Zipline instances, Redwood's own internal wrappers, and more.
- Introduce a `LoadingStrategy` interface to manage `LazyList` preloading.
- Optimize encoding modifiers in Kotlin/JS.

Changed:
- In Treehouse, events from the UI are now serialized on a background thread. This means that there is both a delay and a thread change between when a UI binding sends an event and when that object is converted to JSON. All arguments to events must not be mutable and support property reads on any thread. Best practice is for all event arguments to be completely immutable.
- `ProtocolFactory` interface is now sealed as arbitrary subtypes were never supported. Only schema-generated subtypes should be used.
- `UIViewLazyList` doesn't crash with a `NullPointerException` if cells are added, removed, and re-added without being reused.
- Change `UiConfiguration.viewportSize` to be nullable. A null `viewportSize` indicates the viewport's size has not been resolved yet.

Fixed:
- Breaking `content: UIView` retain cycle in `UIViewLazyList`'s `LazyListContainerCell`.
- Update `ProtocolNode` widget IDs when recycling widgets. This was causing pooled nodes to be leaked.

Breaking:
- The `TreehouseApp.spec` property is removed. Most callers should be able to use `TreehouseApp.name` instead. This is necessary to avoid a retain cycle.

Upgraded:
- Kotlin 2.0.20
- Zipline 1.17.0


## [0.13.0] - 2024-07-25
[0.13.0]: https://github.com/cashapp/redwood/releases/tag/0.13.0

New:
- Wasm JS added as a target for common Redwood modules. There is no Treehouse support today.
- Add `onScroll` property to `Row` and `Column`. This property is invoked when `overflow = Overflow.Scroll` and the container is scrolled.
- Add `Px` class to represent a raw pixel value in the host's coordinate system.
- New source-based schema parser can be enabled with `redwood { useFir = true }` in your schema module. Please report and failures to the issue tracker. This parser will become the default in 0.14.0.

Changed:
- The `TreehouseApp` type is now an abstract class. This should make it easier to write unit tests for code that integrates Treehouse.
- The `TreehouseApp.Spec.bindServices()` function is now suspending.
- The `TreehouseAppFactory` function now accepts a Zipline `LoaderEventListener` parameter.

Fixed:
- Using a `data object` for a widget of modifier no longer causes schema parsing to crash.
- Ensuring `LazyList`'s `itemsBefore` and `itemsAfter` properties are always within `[0, itemCount]`, to prevent `IndexOutOfBoundsException` crashes.
- Don't crash in `LazyList` when a scroll and content change occur in the same update.
- Updating a flex container's margin now works correctly for Yoga-based layouts.

Breaking:
- The `TreehouseApp.Factory.dispatchers` property is removed, and callers should migrate to `TreehouseApp.dispatchers`. With this update each `TreehouseApp` has its own private thread so a shared `dispatchers` property no longer fits our implementation.
  -`TreehouseApp.Spec.bindServices()` now accepts a `TreehouseApp` parameter.

Upgraded:
- Zipline 1.16.0


## [0.12.0] - 2024-06-18
[0.12.0]: https://github.com/cashapp/redwood/releases/tag/0.12.0

New:
- Upgrade to Kotlin 2.0!
- Added a basic DOM-based `LazyList` implementation.
-`TreehouseApp.close()` stops the app and prevents it from being started again later.
- Added `UiConfiguration.layoutDirection` to support reading the host's layout direction.
- New `keliver-bom` artifact can be used to ensure all Redwood artifacts use the same version. See [Gradle's documentation](https://docs.gradle.org/current/userguide/platforms.html#sub:bom_import) on how to use the BOM in your build.

Changed:
- The `dev.keliver` Gradle plugin has been removed. This plugin did two things: apply the Compose compiler and add a dependency on the `keliver-compose` artifact. The Compose compiler can now be added by applying the `org.jetbrains.kotlin.plugin.compose` Gradle plugin. Dependencies on Redwood artifacts can be added manually.
- Removed deprecated `typealias`es for generated `-WidgetFactories` type which was renamed to `-WidgetSystem` in 0.10.0.
- Removed deprecated `Modifier.flex` extension function which is now supported natively by `Row` and `Column` since 0.8.0.
- Removed deprecated `TreehouseWidgetView` and `TreehouseUIKitView` type aliases for `TreehouseLayout` and `TreehouseUIView` which were renamed in 0.7.0.
- Removed deprecated `TreehouseAppFactory` functions with the old `FileSystem` and `Path` order which were changed in 0.11.0.
- Rename the two types named `ProtocolBridge` to `ProtocolHost` and `ProtocolGuest`.

Fixed:
- Fix memory leaks caused by reference cycles on iOS. We got into trouble mixing garbage-collected Kotlin objects with reference-counted Swift objects.

Breaking:
-`TreehouseApp.zipline` is now a `StateFlow<Zipline?>` instead of a `Zipline?`.
-`CodeListener.onCodeDetached()` replaces `onUncaughtException()`. The new function is called
 whenever code stops driving a view for any reason. The new function accepts a `Throwable?` that is
 non-null if it's detached due to exception.
-`Content.awaitContent()` now accepts an optional `Int` parameter for the number of updates to
 observe before the function returns.
- MacOS targets have been removed from all modules.

Upgraded:
- Kotlin 2.0.0
- Zipline 1.13.0
- kotlinx.serialization 1.7.0


### Gradle plugin removed

This version of Redwood removes the custom Gradle plugin in favor of [the official JetBrains Compose compiler plugin](https://www.jetbrains.com/help/kotlin-multiplatform-dev/compose-compiler.html) which ships as part of Kotlin itself.
Each module in which you had previously applied the `dev.keliver` plugin should be changed to apply `org.jetbrains.kotlin.plugin.compose` instead.
The Redwood dependencies will no longer be added as a result of the plugin change, and so any module which references Redwoods APIs should add those dependencies explicitly.

For posterity, the Kotlin version compatibility table and compiler version customization for our old Redwood Gradle plugin will be archived here:

<details>
<summary>Redwood 0.12.0 Gradle plugin Kotlin compatibility table</summary>
<p>

Since Kotlin compiler plugins are an unstable API, certain versions of Redwood only work with
certain versions of Kotlin.

| Kotlin | Redwood       |
|--------|---------------|
| 1.9.24 | 0.11.0        |
| 1.9.23 | 0.10.0        |
| 1.9.22 | 0.8.0 - 0.9.0 |
| 1.9.10 | 0.7.0         |
| 1.9.0  | 0.6.0         |
| 1.8.22 | 0.5.0         |
| 1.8.20 | 0.3.0 - 0.4.0 |
| 1.7.20 | 0.1.0 - 0.2.1 |

</p>
</details>

<details>
<summary>Redwood 0.12.0 Gradle plugin Compose compiler customization instructions</summary>
<p>

Each version of Redwood ships with a specific JetBrains Compose compiler version which works with
a single version of Kotlin (see [version table](#version-compatibility) above). Newer versions of
the Compose compiler or alternate Compose compilers can be specified using the Gradle extension.

To use a new version of the JetBrains Compose compiler version:
```kotlin
redwood {
  kotlinCompilerPlugin.set("1.4.8")
}
```

To use an alternate Compose compiler dependency:
```kotlin
redwood {
  kotlinCompilerPlugin.set("com.example:custom-compose-compiler:1.0.0")
}
```

</p>
</details>


## [0.11.0] - 2024-05-15
[0.11.0]: https://github.com/cashapp/redwood/releases/tag/0.11.0

New:
- Added `toDebugString` method for `WidgetValue` and `List<WidgetValue>` which returns a formatted string of a widget's children and properties, useful for test debugging.

Changed:
- Removed generated `typealias`es for package names which changed in 0.10.0.
- In `UIViewLazyList`'s `UITableView`, adding special-case handling for programmatic scroll-to-top calls.
- APIs accepting a `FileSystem` and `Path` now have the `FileSystem` coming before the `Path` in the parameter list. Compatibility functions are retained for this version, but will be removed in the next version.
- Change `LazyListState` to be scroll-aware, reducing the size of the preload window while actively scrolling, and optimizing the preload window once the scroll has completed.

Fixed:
- Work around a problem with our memory-leak fix where our old LazyList code would crash when its placeholders were unexpectedly removed.
- Avoid calling into the internal Zipline instance from the UI thread on startup. This would manifest as weird native crashes due to multiple threads mutating shared memory.
- In `UIViewLazyList`, fix `UInt` to `UIColor` conversion math used for  `pullRefreshContentColor`.
- In `YogaUIView`'s `setScrollEnabled` method, only call `setNeedsLayout` if the `scrollEnabled` value is actually changing.
- In `YogaUIView`'s `layoutNodes` method, return early for nested `YogaUIView`s to prevent redundant frame calculations.

Upgraded:
- Zipline 1.10.1.

This version works with Kotlin 1.9.24 by default.


## [0.10.0] - 2024-04-05
[0.10.0]: https://github.com/cashapp/redwood/releases/tag/0.10.0

New:
- Compose UI implementation for `Box`.
- Layout modifier support for HTML DOM layouts.
- Unscoped modifiers provide a global hook for side-effecting behavior on native views. For example, create a background color modifier which changes the platform-native UI node through a factory function.
- `Widget.Children` interface now exposes `widgets: List<Widget<W>>` property. Most subtypes were already exposing this individually.

Changed:
- Disable klib signature clash checks for JS compilations. These occasionally occur as a result of Compose compiler behavior, and are safe to disable (the first-party JetBrains Compose Gradle plugin also disables them).
- `onModifierChanged` callback in `Widget.Children` now receives the index and the `Widget` instance affected by the change.
- The package of 'keliver-protocol-host' changed to `dev.keliver.protocol.host`. This should not affect end-users as its types are mostly for internal use.
- The entire `keliver-yoga` artifact's public API has been annotated with an opt-in annotation indicating that it's only for Redwood internal use and is not stable.
- Revert: Don't block touch events to non-subviews below a `Row`, `Column`, or `Box` in the iOS `UIView` implementation. This matches the behavior of the Android View and Compose UI implementations.
- The generated "widget factories" type (e.g., `MySchemaWidgetFactories`) is now called a "widget system" (e.g., `MySchemaWidgetSystem`). Sometimes it was also referred to as a "provider" in parameter names. A `@Deprecated typealias` is generated for now, but will be removed in the future.
- The package names of some generated code has changed. Deprecated `typealias`es are generated in the old locations for public types and functions, but those will be removed in the next release.
  - Testing code is now under `your.package.testing`.
  - Protocol guest code is now under `your.package.protocol.guest`.
  - Protocol host code is now under `your.package.protocol.host`.
- The 'dev.keliver.generator.compose.protocol' and 'dev.keliver.generator.widget.protocol' Gradle plugins are now deprecated and will be removed in the next release. Use 'dev.keliver.generator.protocol.guest' and 'dev.keliver.generator.protocol.host', respectively.
- The 'keliver-tooling-codegen' CLI flags for protocol codegen have changed from `--compose-protocol` and `--widget-protocol` to `--protocol-guest` and `--protocol-host`, respectively.
- Entrypoints to the protocol on the host-side and guest-side now require supplying the version of Redwood in use on the other side in order to ensure compatibility and work around any bugs in older versions. This uses a new `RedwoodVersion` type, and will be automatically wired if using our Treehouse artifacts.

Fixed:
- Fix failure to release JS resources when calling `CoroutineScope` is being cancelled
- JVM targets now correctly link against Java 8 APIs. Previously they produced Java 8 bytecode, but linked against the compile JDK's APIs (21). This allowed linking against newer APIs that might not exist on older runtimes, which is no longer possible. Android targets which also produce Java 8 bytecode were not affected.
- Fix the `View` implementation of `Box` to wrap its width and height by default. This matches the behavior of the `UIView` implementation and all other layout widgets.
- Fix the `UIView` implementation of `Box` not updating when some of its parameters are changed.
- Fix `Modifier.size` not being applied to children inside a `Box`.
- Fix `Margin` not being applied to the `UIView` implementation of `Box`.
- The `View` implementation of `Box` now applies start/end margins correctly in RTL, and does not crash if set before the native view was attached.
- Fix the backgroundColor for `UIViewLazyList` to be transparent. This matches the behavior of the other `LazyList` platform implementations.
- Fix `TreehouseUIView` to size itself according to the size of its subview.
- In `UIViewLazyList`, adding `beginUpdates`/`endUpdates` calls to `insertRows`/`deleteRows`, and wrapping changes in `UIView.performWithoutAnimation` blocks.
- Fix memory leak in 'protocol-guest' and 'protocol-host' where child nodes beneath a removed node were incorrectly retained in an internal map indefinitely. The guest protocol code has been updated to work around this memory leak when deployed to old hosts by sending individual remove operations for each node in the subtree.
- Ensure that Zipline services are not closed prematurely when disposing a Treehouse UI.
- In `UIViewLazyList`, don't remove subviews from hierarchy during `prepareForReuse` call

This version works with Kotlin 1.9.23 by default.


## [0.9.0] - 2024-02-28
[0.9.0]: https://github.com/cashapp/redwood/releases/tag/0.9.0

Changed:
- Added `Modifier` parameter to `RedwoodContent` which is applied to the root `Box` into which content is rendered (https://android.googlesource.com/platform/frameworks/support/+/androidx-main/compose/docs/compose-api-guidelines.md#elements-accept-and-respect-a-modifier-parameter).
- The parameter order of `LazyRow` and `LazyColumn` have changed to reflect Compose best practices (https://android.googlesource.com/platform/frameworks/support/+/androidx-main/compose/docs/compose-api-guidelines.md#elements-accept-and-respect-a-modifier-parameter).
- The parameter order of `TreehouseContent` has changed to reflect Compose best practices (https://android.googlesource.com/platform/frameworks/support/+/androidx-main/compose/docs/compose-api-guidelines.md#elements-accept-and-respect-a-modifier-parameter).
- The render function of `ComposeWidgetChildren` has been renamed to `Render` to reflect Compose best practices (https://android.googlesource.com/platform/frameworks/support/+/androidx-main/compose/docs/compose-api-guidelines.md#naming-unit-composable-functions-as-entities).
- Disable decoy generation for JS target to make compatible with JetBrains Compose 1.6. This is an ABI-breaking change, so all Compose-based libraries targeting JS will also need to have been recompiled.

Fixed:
- Don't block touch events to non-subviews below a `Row`, `Column`, or `Box` in the iOS `UIView` implementation. This matches the behavior of the Android View and Compose UI implementations.

This version works with Kotlin 1.9.22 by default.


## [0.8.0] - 2024-02-22
[0.8.0]: https://github.com/cashapp/redwood/releases/tag/0.8.0

New:
- `flex(double)` modifier for layouts which acts as a weight along the main axis.
- Allow reserving widget, modifier, property, and children tags in the schema. This can be used to document old items which no longer exist and prevent their values from accidentally being reused.
- Add `dangerZone { }` DSL to the `redwood { }` Gradle extension which allows enabling Compose reports and metrics. Currently these features break build caching as Compose forces the use of absolute paths in the Kotlin compiler arguments when in use (hence why they're marked as dangerous).
- `BackHandler` composable provides a callback for handling hardware back affordances (currently only on Android).
- Expose `frameClock` on `StandardAppLifecycle` to allow monitoring host frames.
- `CodeListener.onUncaughtException` notifies of any uncaught exceptions which occur in Treehouse guest code.
- Preview: Add `Box` widget which stacks children on top of each other. This is currently only implemented for Android views and iOS UIKit.
- Support `rememberSaveable` in plain Redwood compositions.
- Programmatic scrolls on `LazyListState` can now set `animated=true` for an animated scroll.
- Add `ziplineCreated`, `manifestReady`, and `codeLoadSkippedNotFresh` event callbacks to Treehouse `EventListener`.

Changed:
- The Treehouse Zipline disk cache directory is no longer within the cache directory on Android. This ensures it can't be cleared while the app is running. Zipline automatically constrains the directory to a maximum size so old entires will still be purged automatically.
- Set the Zipline thread's stack size to 8MiB on Android to match iOS.
- Use `margin-inline-start` and `margin-inline-end` for the start and end margin, respectively, for the HTML DOM layout bindings.
- `TestRedwoodComposition` now accepts only the initial `UiConfiuration` and exposes a `MutableStateFlow` for changing its value over time.
- `TreehouseLayout` now defines a default ID to allow state saving and restoration to work. Note that this will only work when a single instance is present in the hierarchy. If you have multiple, supply your own unique IDs.
- Emoji Search sample applications now bundle the latest guest code at compile-time and do not require the server running to work.
- The built-in `RedwoodView` for `HTMLElement` now reports density changes to the `UiConfiguration`.
- Redwood protocol modules have been renamed to 'guest' and 'host' to match Treehouse conventions.
- Suppress deprecation warnings in generated code. This code often refers to user types which may be deprecated, and should not cause additional warnings.
- `TreehouseAppContent.preload` is now idempotent.
- `LazyList` on iOS has changed from `UICollectionView` to `UITableView`, and changes to the backing data are now reported granularly rather than reloading everything.
- Allow arbitrary serializable content within `rememberSaveable` inside Treehouse.
- Add a `TreehouseApp` argument to `CodeListener`. Combined with the new uncaught exception callback, this provides an easy way to restart a Treehouse application on a crash.
- `EventListener.Factory` instances are now supplied as part of a `TreehouseApp` instead of a `TreehouseAppFactory`. This more closely scopes them with the lifetime of the `Zipline` instance.

Fixed:
- Ensure changes to modifiers notify their parent widget when using Treehouse.
- Explicitly mark the generated scope objects as `@Stable` to prevent needless recomposition.
- Dispose the old composition when the `RedwoodContent` composable recomposes or is removed from the composition.
- Ensure `UIViewChildren` indexes children using `typedArrangedSubviews` when removing views from a `UIStackView`.
- Correctly parse `data object` modifiers in the schema.
- Remember the default `CodeListener` for `TreehouseContent` to avoid unneccessary recomposition on creation.
- When calling `TreehouseUi.start`, fall back to older API signature when newer one does not match. This is needed because an addiitonal parameter was added in newer versions, but older guest code may have the old signature.
- Persist saved values from Treehouse without jumping back to the UI thread which allows proper restoration after a config change.
- Reset the requested widths and heights of a layout in the underlying Yoga engine when the size is invalidated. This ensures that the engine will properly measure changed content the grows and shrinks in either dimension.

This version works with Kotlin 1.9.22 by default.


## [0.7.0] - 2023-09-13
[0.7.0]: https://github.com/cashapp/redwood/releases/tag/0.7.0

New:
- Expose viewport size and density in `UiConfiguration`.
- `RedwoodView` and platform-specific subtypes provide a turnkey view into which a
  `RedwoodComposition` can be rendered. `TreehouseView` now extends `RedwoodView`.

Changed:
- Remove support for the Kotlin/JS plugin (`org.jetbrains.kotlin.js`). This plugin is deprecated
  and projects should be migrated to Kotlin multiplatform plugin (`org.jetbrains.kotlin.multiplatform`).
- Some `TreehouseView` subtypes were renamed to better match platform conventions:
  - `TreehouseWidgetView` is now `TreehouseLayout` for Android.
  - `TreehouseUIKitView` is now `TreehouseUIView` for iOS.
- `UIViewChildren` now supports `UIStackView` automatically.
- Package name of types in 'lazylayout-dom' artifact is now `lazylayout` instead of just `layout`.

This version works with Kotlin 1.9.10 by default.


## [0.6.0] - 2023-08-10
[0.6.0]: https://github.com/cashapp/redwood/releases/tag/0.6.0

New:
- Support for specifying custom Compose compiler versions. This will allow you to use the latest
  version of Redwood with newer versions of Kotlin than it explicitly supports.

  See [the README](https://github.com/cashapp/redwood/#custom-compose-compiler) for more information.
- `LazyList` can now be programmatically scrolled through its `ScrollItemIndex` parameter.
- Pull-to-refresh indicator color on `LazyList` is now customizable through
  `pullRefreshContentColor` parameter.

Changes:
- Many public types have been migrated away from `data class` to regular classes with
  `equals`/`hashCode`/`toString()`. If you were relying on destructuring or `copy()` for these
  types you will need to migrate to doing this manually.

Fix:
- The emoji search browser sample no longer crashes on first load.
- Lots of rendering and performance fixes for UIKit version of `LazyList`
  - Only measure items which are visible in the active viewport.
  - Remove some default item spacing imposed by the backing `UICollectionViewFlowLayout`.
  - Share most of the internal bookkeeping logic with the Android implementations for consistency
    and correctness.
  - Placeholders are now correctly sized along the main axis.

This version works with Kotlin 1.9.0 by default.


## [0.5.0] - 2023-07-05
[0.5.0]: https://github.com/cashapp/redwood/releases/tag/0.5.0

This release marks Redwood's "beta" period which provides slightly more stability guarantees than
before. All future releases up to (but NOT including) 1.0 will have protocol and service
compatibility with older versions. In practice, what this means is that you can use Redwood 0.6
(and beyond) to compile and deploy Treehouse guest code which will run inside a Treehouse host
from Redwood 0.5.

Redwood still reserves the right to make binary- and source-incompatible changes within the host
code or within the guest code.

New:
- The relevant tags and names from your schema will now automatically be tracked in an API file and
  changes will be validated to be backwards-compatible. The `redwoodApiGenerate` Gradle task will
  generate or update the file, and the `redwoodApiCheck` task will validate the current schema as
  part of the `check` lifecycle task.
- `width`, `height`, and `size` modifiers allow precise control over widget size within
  Redwood layout.
- Preliminary support for `rememberSaveable` within Treehouse guest code with persistence only
  available on Android hosts.

Changes:
- The flexbox implementation has changed from being a Kotlin port of the Google's Java flexbox
  layout to using Facebook's Yoga library.
- `LazyList` now has arguments for `margin` and cross-axis alignment
  (`verticalAlignment` for `LazyRow`, `horizontalAlignment` for `LazyColumn`)
- Remove the ability to use custom implementations of `LazyList`. Any missing functionality from
  the built-in versions should be filed as a feature request.
- The command-line tools (codegen, lint, schema) are now uploaded to Maven Central as standalone
  zip files in addition to each regular jar artifact for use with non-Gradle build systems.

Fixed:
- RTL layout direction is now supported by the Compose UI and View-based implementations of
  Redwood layout.

This version only works with Kotlin 1.8.22.


## [0.4.0] - 2023-06-09
[0.4.0]: https://github.com/cashapp/redwood/releases/tag/0.4.0

New:
- Experimental support for refresh indicators on `LazyRow` and `LazyColumn` via `refreshing` boolean
  and `onRefresh` lambda. These are experimental because we expect refresh support to migrate to
  some kind of future support for widget decorators so that it can be applied to any widget.
- `DisplayLinkClock` is available for iOS and MacOS users of Redwood.
  (Treehouse already had a frame clock for iOS).
- A `WidgetValue` (or `List<WidgetValue>`) produced from the generated testing function's
  `awaitSnapshot()` can now be converted to a `SnapshotChangeList` which can be serialized to JSON.
  That JSON can then later be deserialized and applied to a `TreehouseView` to recreate a full view
  hierarchy from any state. This is useful for unit testing widget implementations, screenshot
  testing, and more.
- Widget implementations can implement the `ChangeListener` interface to receive an `onEndChanges()`
  callback which occurs after all property or event lambda changes in that batch. This can help
  reduce thrashing in response to changes to multiple properties or event lambdas at once.
- `LazyRow` and `LazyColumn` now support a `placeholder` composable slot which will be used with
  Treehouse when a new item is displayed but before its content has loaded. Additionally, the size
  of these widgets can now be controlled through `width` and `height` constraints.

Changes:
- `LayoutModifier` has been renamed to `Modifier`.
- UI primitives like `Dp`, `Density`, and `Margin` have moved from Treehouse into the Redwood
  runtime (in the `dev.keliver.ui` package).
- `HostConfiguration` has moved from Treehouse into the Redwood runtime (in the
  `dev.keliver.ui` package) and is now called `UiConfiguration`.
- Composables running in Treehouse now run on a background thread on iOS. Previously they were
  running on the main thread. Interactions with UIKit still occur on the main thread.
- `RedwoodContent` function for hosting a Redwood composable within Compose UI has moved into a new
  `keliver-composeui` artifact as it will soon require a Compose UI dependency.
- The generated testing function now returns the value which was returned from the testing lambda.

  Before:
  ```kotlin
  suspend fun ExampleTester(body: suspend TestRedwoodComposition.() -> Unit)
  ```

  Now:
  ```kotlin
  suspend fun <R> ExampleTester(body: suspend TestRedwoodComposition.() -> R): R
  ```
- The Redwood and Treehouse frame clocks now send actual values for the frame time instead of 0.

Fixed:
- Widgets which accept nullable lambdas for events now receive an initial `null` value when no
  lambda is set. Previously a `null` would only be seen after a non-`null` lambda.
- Reduce binary impact of each widget's composable function by eliminating a large error string
  generated by the Kotlin compiler for an error case whose occurrence was impossible.
- The iOS implementation of `Row`, `Column`, `Spacer`, and `UIViewChildren` now react to size and
  child view changes more accurately according to UIKit norms.

This version only works with Kotlin 1.8.20.


## [0.3.0] - 2023-05-15
[0.3.0]: https://github.com/cashapp/redwood/releases/tag/0.3.0

New:

- Support for testing Composables with new test-specific code generation. Use the
  'dev.keliver.generator.testing' plugin to generate a lambda-accepting entrypoint function
  (such as `ExampleTester()`). Inside the lambda you can await snapshots of the values which
  would be bound to the UI widgets at that time.
- Redwood Layout now contains a `Spacer` which can be used to create negative space separately
  from padding (which otherwise disappears when the item disappears).
- The host's safe area insets are now included in `HostConfiguration`. Note that these are global
  values which should only be applied when a view is known to be occupying the full window size.
- Use the host's native frame rate to trigger recomposition inside of Treehouse. Pending snapshot
  changes are also required for recomposition to occur.

Changes:

- Widgets are now created, populated, and attached to the native view hierarchy in a different order
  than before. Previously widget was created, attached to its parent, and then its properties were
  all set followed by any language modifiers. Now, the widget is created, all of its properties and
  layout modifiers are set, and then it is added to its parent. Additionally, widgets are added to
  their parents in a bottom-up manner. Code like `Row { Column { Text } }` will see `Text` be added
  to `Column` before `Column` is added to `Row.
- 'keliver-treehouse' module has been split into '-shared', '-guest', and '-host' modules to
  more cleanly delineate where each is used. "Host" is the native application and "guess" is code
  running inside the Zipline JS VM.
- Schema dependencies are not longer parsed when loading a schema. Instead, a JSON representation
  is loaded from the classpath which contains the parsed structure of the dependency. As a result,
  the module which contains the schema files must apply the 'dev.keliver.schema' plugin in
  order to create this JSON.
- Redwood Layout's `Padding` type is now called `Margin`.
- Both Redwood's own API as well as code generated from your schema is now annotated with
  `@ObjCName` to create better-looking APIs in Objective-C (and Swift).
- The `@Deprecated` annotation on a widget or its properties will now propagate into the generated
  Composable and widget interface.
- Event types are no longer always nullable. They will now respect the nullability in the schema.
- Layout modifiers are now generated into a 'modifier' subpackage.

Fixed:

- Redwood Layout `Constraint`s are now correctly propagated into HTML.

This version only works with Kotlin 1.8.20.


## [0.2.1] - 2023-01-31
[0.2.1]: https://github.com/cashapp/redwood/releases/tag/0.2.1

Changed:
- Do not use a `ScrollView`/`HorizontalScrollView` as the parent container for View-based `Row` and
  `Column` display when the container is not scrollable (the default). Use a `FrameLayout` instead.

Fixed:
- Actually publish the `keliver-treehouse-composeui` artifact.

This version only works with Kotlin 1.7.20.


## [0.2.0] - 2023-01-30
[0.2.0]: https://github.com/cashapp/redwood/releases/tag/0.2.0

New:
- `keliver-layout-dom` module provides HTML implementations of `Row` and `Column`.
- Lazy layout's schema artifacts are now published and can be used by other projects.
- Expose `concurrentDownloads` parameter for `TreehouseApp.Factory`. The default is 8.
- Add `moduleLoadStart` and `moduleLoadEnd` events to Treehouse's `EventListener`.

Changed:
- Compile with Android API 33.
- Counter sample now uses shared `Row` and `Column` layouts rather than its own unspecified one.
- JSON serialization on the Compose-side of Treehouse is now faster and emits dramatically
  less code than before.
- Create a dedicated `CoroutineScope` for each `TreehouseView`. When a view leaves, its coroutines
  can now be immediately canceled without waiting for anything on the application-side.
- `TreehouseLauncher` is now called `TreehouseApp.Factory`. Additionally, when you `create()` a
  `TreehouseApp` from a factory you must also call `start()` for it to actually start.
- Use platform-specific collections types in JS for the Compose-side of Treehouse. This is faster,
  more memory-efficient, and produces less code.
- Update to Zipline 0.9.15.

Fixed:
- Do not expose Gradle `Configuration`s created by our plugin. This ensures they are not candidates
  for downstream modules to match against when declaring a dependency on a project using the plugin.
- Change when the Treehouse `FrameClock` is closed to avoid crashing on updates.

This version only works with Kotlin 1.7.20.


## [0.1.0] - 2022-12-23
[0.1.0]: https://github.com/cashapp/redwood/releases/tag/0.1.0

Initial release.

This version only works with Kotlin 1.7.20.
