# Keliver 0.5 quick start

You need [tools 0.3.19](https://github.com/waliasanchit007/keliver/releases/tag/portal-tools-v0.3.19)
or later; tools 0.3.18 makes only 0.4 apps (setting `KELIVER_VERSION=0.5.0` with it gives an app that does
not build). What is different from 0.4: [`ADOPTER_NOTES_0.5.0.md`](ADOPTER_NOTES_0.5.0.md).

You write screens in Jetpack Compose's own API, under `dev.keliver.compose.*` imports. They ship as
signed bundles and are drawn natively on Android and iOS. Moving screens you already have:
[`MOVING_A_COMPOSE_SCREEN.md`](MOVING_A_COMPOSE_SCREEN.md).

`$KP` is the tools bundle's `bin/` directory. You need JDK 17, Python 3, the Android SDK for an
Android host, and macOS with Xcode for an iOS host.

## 1. A new app

```bash
$KP/keliver-init MyApp && cd myapp       # a 0.5.0 app
./gradlew compileKotlinJs          # type-checks the screens
$KP/keliver-portal .               # the visual editor and live preview, http://localhost:8096
```

`screens/` holds screens that only draw, `logic/` their presenters: the shape the visual editor edits. A
screen that you write by hand can be a plain composable. `llms.txt` and `docs/AGENT_GUIDE.md` in the app
list everything that compiles, with an example app and [how to test a screen](AGENT_GUIDE.md#test-a-screen).

## 2. A second screen

Add `dev.keliver:keliver-nav:0.5.0` to the guest and use `KeliverNavHost` in `HomeRoot()`
(`logic/HomePresenter.kt`), which the bundle's `device/Main.kt` calls; it pops on back while there
is more than one entry ([how](MOVING_A_COMPOSE_SCREEN.md#3-navigation)). Put `@Serializable` on the route
type and every route: the back stack, like `rememberSaveable`, then survives a rotation and a process death
on Android ([what survives what](AGENT_GUIDE.md#instead-of-a-viewmodel)).

## 3. Your API

```bash
$KP/keliver-new-device-target.sh   # the bundle's entry point; adds dev.keliver:keliver-http
```

The `device/Main.kt` it writes calls `HomeRoot()`, so what you build there is what a device shows. With
several Roots pass `--root <Name>Root`; an app without one needs exactly one screen and one presenter.

For your API add `dev.keliver:keliver-http` to the guest (the step above does) and give each host
your base URL (`--api-base-url`, below; an Android host keeps it as `keliver.apiBaseUrl`). To see the
app on an emulator now, run `$KP/keliver-install-device-host.sh` once and
`./gradlew serveDevelopmentZipline --continuous`, then open the installed host ([`DEVICE_HOST.md`](DEVICE_HOST.md), section 1); a phone needs a host of your own
(section 4). How a screen calls your API: the guide's [Data over HTTP](AGENT_GUIDE.md#data-over-http).

## 4. Your hosts

Set up signing and publish once first ([ship to production](PORTAL_ADOPTER_GUIDE.md#ship-to-production)), then:

```bash
$KP/keliver-publish --new-signing-key ~/keliver-production-key   # once: the key your released app will trust
$KP/keliver-new-production-host.sh --bundle-server http://10.0.2.2:8077 --api-base-url https://api.example.com --overlays --pickers --production-key ~/keliver-production-key/ed25519.pub
$KP/keliver-new-ios-host.sh --bundle-server http://localhost:8077 --api-base-url https://api.example.com --overlays --pickers --production-key ~/keliver-production-key/ed25519.pub
```

Debug builds of these hosts run what your portal publishes; release builds run only what you publish with
the production key ([why, and where to keep it](PORTAL_ADOPTER_GUIDE.md#ship-to-production)).

Scaffold every host with `--overlays --pickers` unless you are sure: without them no later bundle can
use `AlertDialog`, `DropdownMenu`, sheets or date pickers until you ship a store update. The guest
needs the matching library too: `dev.keliver:keliver-compose-material3-overlays-compose` (`AlertDialog`,
menus, sheets; `Dialog` and `Popup` need no flag) or `dev.keliver:keliver-compose-material3-pickers-compose` (date and time pickers). No
host flag ships the extended Material icons: put the icon's `ImageVector` file in the app
([how](MOVING_A_COMPOSE_SCREEN.md#4-icons-and-images)).

**A screen's own pictures** (PNG, JPEG, WebP) travel with the bundle, from Keliver 0.5.1 on: put `gold_bar.png` in
`src/jsMain/composeResources/drawable/` and write `Image(painterResource(Res.drawable.gold_bar), null)`
([how](MOVING_A_COMPOSE_SCREEN.md#4-icons-and-images)).

**Your brand's font and the app's images** belong to the hosts: a bundle carries no `res/` folder. Each host
registers them by name, once, before the first screen, and a screen names them. On Android, do it in
`onCreate` of `HostApp` (or of your own `Application`), before `keliver.start()`; iOS has no `R.`, so
[its lines differ](MOVING_A_COMPOSE_SCREEN.md#4-icons-and-images):

```kotlin
// Android host: import dev.keliver.compose.core.composeui.HostResources
HostResources.registerFontFamily("Brand", FontFamily(Font(R.font.brand_regular)))
HostResources.registerPainter("logo") { painterResource(R.drawable.logo) }
```

```kotlin
// screen
val Brand = FontFamily.named("Brand")   // then TextStyle(fontFamily = Brand), or your Typography
Image(hostPainter("logo"), contentDescription = "Our logo")
```

Ship a host with a new name before the bundle that uses it
([more](MOVING_A_COMPOSE_SCREEN.md#4-icons-and-images)).

**Your `Theme.kt`:** `dynamicLightColorScheme(context)` does not compile in a screen, which has no
Android `Context`. Choose your own two schemes with `isSystemInDarkTheme()`, or pass no `colorScheme`
and take the host's ([the wallpaper's colours](MOVING_A_COMPOSE_SCREEN.md#2-what-the-screen-may-not-reach)).

## 5. Into an app you already have

`--embed --into DIR` writes the host as a module of your app
([embedding](DEVICE_HOST.md#4-embedding-the-host-in-an-existing-app)). To embed a 0.5 host, your Android
app must build with Kotlin 2.4.21, AGP 9.1.1 or later, compileSdk 37 and the `dev.keliver.zipline`
plugin 1.28.0-keliver.3.

## 6. Before you ship

- Before your first `keliver-publish --init`, clear the app's data on every phone that ran bundles
  from your relay, or it will refuse the new ones.
- Before each store build, set the lowest bundle sequence that build will run, `keliver.minSequence`
  (Android) and `MIN_SEQUENCE` (iOS), to the newest sequence you have published to everyone. It is 1
  until you set it. **At 1, a new install, a reinstall or cleared app data runs any older bundle your key
  signed with a sequence**, if your bundle server serves it (an install that has already run a sequenced
  bundle still refuses older ones). At 0 a release build fails ([the build's minimum](DEVICE_HOST.md)).
- Back up `keys/ed25519.priv` from your store: installed apps accept only bundles signed with a key
  they already trust.
- To roll back, run `keliver-publish --out <dir> --republish <version>`: it shows what that version
  holds and the command that publishes it again. Upload the result; never serve an older `index.json`.
