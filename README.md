# Keliver

**Write a screen in Jetpack Compose. Ship it to Android and iPhone without a store release.**

[![Maven Central](https://img.shields.io/maven-central/v/dev.keliver/keliver-host?label=Maven%20Central)](https://central.sonatype.com/artifact/dev.keliver/keliver-host)
[![CI](https://github.com/waliasanchit007/keliver/actions/workflows/ci.yml/badge.svg?branch=main)](https://github.com/waliasanchit007/keliver/actions/workflows/ci.yml)
[![License](https://img.shields.io/badge/license-Apache%202.0-blue)](LICENSE.txt)

Keliver compiles your Compose screens into a small signed bundle. Your app downloads it, checks the signature and
draws it with the real Compose and Material 3 functions: Jetpack Compose on Android, Compose Multiplatform on iPhone.
There is no WebView and no JSON format to learn. A screen's layout, state and logic are the Kotlin you already write.

<p align="center">
  <img src="docs/images/hero.webp" width="880" alt="The same Keliver screens on Android and on iPhone: a travel app's home screen with a search field, filter chips and a large illustrated trip card, the same screen on iPhone in dark mode, and the trip's detail screen with a price bar and a Book trip button.">
</p>
<p align="center"><sub>An example app, drawn from one signed bundle on an Android emulator and an iPhone simulator. Every picture in it is drawn in Compose code.</sub></p>

[Quick start](docs/QUICKSTART_0.5.md) ·
[Move a screen you have](docs/MOVING_A_COMPOSE_SCREEN.md) ·
[What compiles](llms.txt) ·
[Changelog](CHANGELOG.md)

## It is ordinary Compose

```kotlin
@Composable
fun TripCard(trip: Trip, onOpen: () -> Unit) {
    var saved by rememberSaveable { mutableStateOf(false) }

    Card(onClick = onOpen, modifier = Modifier.fillMaxWidth()) {
        AsyncImage(
            model = trip.photo,
            contentDescription = trip.name,
            contentScale = ContentScale.Crop,
            modifier = Modifier.fillMaxWidth().height(180.dp),
        )
        Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(trip.name, style = MaterialTheme.typography.titleLarge)
                Text("From $${trip.price}", color = MaterialTheme.colorScheme.primary)
            }
            IconToggleButton(checked = saved, onCheckedChange = { saved = it }) {
                Icon(
                    if (saved) Icons.Filled.Favorite else Icons.Filled.FavoriteBorder,
                    contentDescription = "Save this trip",
                )
            }
        }
    }
}
```

Only the imports differ: `androidx.compose.material3.Card` becomes `dev.keliver.compose.material3.Card`. The names,
parameters and defaults are Compose's own, because Keliver generates its API from Compose. A name it does not have
fails to compile, with a message that says what to use instead.

**We check that against the real thing.** A test draws the same screen once with Compose and once through a Keliver
bundle, then compares every pixel and the accessibility tree. We run it on Google's own Compose samples: 265 of the 695
compile as Keliver screens, and the test can draw 250 of those. 249 match exactly; the other one draws random values
([full report](keliver-compose-google-samples/report.md)).

## How an update reaches a phone

<p align="center">
  <img src="docs/images/update.gif" width="800" alt="Two lines of Kotlin change a card's label from This weekend to 20% off today and its colour from orange to teal; after keliver-publish, the Android app and the iPhone app both show the new card.">
</p>
<p align="center"><sub>Recorded on an Android emulator and an iPhone simulator. A debug build checks for the new version at once; a store build
checks when the app comes back to the front, or at its next start.</sub></p>

1. **Change the Kotlin** in your IDE, or in Keliver's visual editor, which writes the change back to the same `.kt` file.
2. **Publish.** `keliver-publish` compiles the screens, signs the bundle with your key and writes plain files for any
   web server or CDN.
3. **Installed apps pick it up.** The app checks the signature, the version, and whether it can draw everything the
   bundle needs. If something is wrong, it keeps the screens it has.

You can publish to a test channel first, roll a version out to a share of your users, or go back to an earlier one.

## Why not something else?

| | Store release | WebView | JSON-driven UI | Keliver |
|---|---|---|---|---|
| Change a screen without a release | no | yes | yes | **yes** |
| Change its logic too | no | yes | rarely | **yes** |
| Drawn by Compose, not a web page | yes | no | yes | **yes** |
| Written in Compose, with IDE completion | yes | no | no | **yes** |
| One source for Android and iPhone | with Compose Multiplatform | yes | yes | **yes** |

## Start a new app

You need JDK 17 and Python 3, the Android SDK for an Android app, and a Mac with Xcode for an iPhone app. Download and
unzip the [tools](https://github.com/waliasanchit007/keliver/releases/tag/portal-tools-v0.3.19), then:

```bash
export PATH="$PWD/keliver-portal-tools-0.3.19/bin:$PATH"
keliver-init Acme && cd acme
./gradlew compileKotlinJs     # your screens, type-checked
keliver-portal .              # the visual editor and live preview: http://localhost:8096
```

The [quick start](docs/QUICKSTART_0.5.md) goes on from there: a second screen, your API, your own Android and iPhone
apps, and signing. Keliver also
[goes into an app you already have](docs/DEVICE_HOST.md#4-embedding-the-host-in-an-existing-app). Its libraries are on Maven Central;
some of the AndroidX libraries they use are only in Google's repository, so list `google()` beside `mavenCentral()`.

## What is in it

- **Compose and Material 3:** layouts, lists, grids and pagers, text fields, app bars, navigation bars, dialogs, sheets,
  date and time pickers, animation, `Canvas`, gestures, focus and accessibility semantics.
- **App plumbing:** a typed back stack, HTTP through your app (which keeps the credentials), key-value storage, a
  database, and [bridges](docs/BRIDGES_HOWTO.md) to your own native code.
- **Delivery:** signing, channels, staged rollout, rollback, and a lowest version that each store build accepts.
- **A visual editor** for the screens in your git repository. It edits [a subset of Compose](docs/EDITOR_SUBSET.md) and
  leaves the rest as code.
- **Files for coding agents:** each new app has an `llms.txt` and a guide, generated from the catalog that the compiler
  messages come from.

## Security

A release build of your app runs only bundles signed with your key. A bundle runs in a sandbox and reaches only what
your app gives it. If one hangs or uses too much memory, it is stopped and your app goes on.
[How it works](docs/DEVICE_HOST.md) · [Report a weakness in private](SECURITY.md)

## Before you choose it

- **It is young.** Keliver is pre-1.0. Everything here is proven on apps we wrote ourselves; nobody outside the project
  has shipped it yet. If you want to be the first, [open an issue](https://github.com/waliasanchit007/keliver/issues) and
  we will help.
- **It is slower than native on a slow phone.** On a Galaxy A12, a low-end phone, a simple screen showed its data 189 ms
  after the tap; a native one took 28 ms. [Measurements](docs/THREE_WAY_BENCHMARK.md)
- **It makes your app larger:** about 3.9 MB on Android (arm64). On iOS the executable grows by about 21 MB, or 6 MB
  packed.
- **Some of Compose is missing,** such as a custom `Layout {}` and `pointerInput`.
  [What else](docs/ADOPTER_NOTES_0.5.0.md#what-is-not-in-050)
- **The stores have rules about downloaded code.** Read
  [Apple's](https://developer.apple.com/app-store/review/guidelines/) and
  [Google's](https://support.google.com/googleplay/android-developer/answer/16559646), and use updates to improve the app
  they reviewed, not to turn it into another one.

It fits screens that change often: home and product pages, offers, onboarding, forms, settings, help. Keep a screen
native if it has to follow the finger in every frame, such as a camera, a map or a game.

## Documentation

| Page | What it covers |
|---|---|
| [Quick start](docs/QUICKSTART_0.5.md) | From nothing to your own Android and iPhone apps |
| [Moving a Compose screen](docs/MOVING_A_COMPOSE_SCREEN.md) | Imports, ViewModels, navigation, icons, images |
| [Notes for a new adopter](docs/ADOPTER_NOTES_0.5.0.md) | What a screen needs beyond Compose, and what is missing |
| [Hosts](docs/DEVICE_HOST.md) | The Android and iPhone apps that run bundles, and shipping them |
| [Compatibility rules](docs/COMPATIBILITY_RULES.md) | What stays compatible between new bundles and installed apps |
| [Known bugs](docs/KNOWN_BUGS.md) | What is broken, and the workarounds |
| [Roadmap](docs/ROADMAP.md) | What comes next |

**On 0.4.x?** The older line has its own widget library, `keliver-material`, and stays on
[tools 0.3.18](https://github.com/waliasanchit007/keliver/releases/tag/portal-tools-v0.3.18). Nothing forces a move;
[here is how](docs/ADOPTER_NOTES_0.5.0.md#a-04-app) when you want one. Coming from Cash App's Redwood? Read
[the migration guide](docs/MIGRATION_FROM_REDWOOD.md).

## Contributing

Bug reports from a real screen help most: [open an issue](https://github.com/waliasanchit007/keliver/issues) with the
screen and what you expected. For code, start with [CONTRIBUTING.md](CONTRIBUTING.md).

## Credits and license

Keliver continues [Cash App Redwood](https://github.com/cashapp/redwood), which is no longer actively developed, and
runs on [Zipline](https://github.com/cashapp/zipline) and [QuickJS](https://bellard.org/quickjs/). The Redwood team did
the hard architectural work that this builds on. Apache 2.0, see [LICENSE.txt](LICENSE.txt).
