# keliver-portal-tools 0.3.19 — release notes

**Status: RELEASED** 2026-12-30, 14:33:13Z. Tag `portal-tools-v0.3.19` (annotated, object
`985c8eeed05120872fd9e8df37b701b294bec04c`) → commit `efd198cf36eaf594cf600a46f7bbca18fd916151`. Not marked Latest, as with
every tools release.

**The libraries are 0.5.0.** This is the first tools release for the 0.5 line: `keliver-init` now
makes a 0.5.0 app. It holds everything built since 0.3.18.

## Read this first

- **If your app is on Keliver 0.4.x, keep tools 0.3.18.** The development device host in 0.3.19
  cannot load a 0.4.x bundle, and says so on the screen.
- **The dependency floor that `--embed` prints is a 0.5.0 module's.**

## New: the development device host is a 0.5 host

- The ready-made Android host in `host/` draws every widget group of 0.5.0, with the theme, dark mode,
  window insets, back gesture, links and limits of a scaffolded host.
- A bundle that does not load, or stops with an error, says why on the screen.
- It stays development-only: an emulator, your own dev server, no production mode.

## New: a 0.5.0 app

- A screen is written in Jetpack Compose's own API, under `dev.keliver.compose.*` imports.
- The app is set up with Kotlin 2.4.21, AGP 9.3.3, compileSdk 37, Gradle 9.7.1 and Keliver's Zipline
  fork, `dev.keliver.zipline` 1.28.0-keliver.3. It gets the agent guide and the catalog pages.
- `keliver-new-editor.sh` writes the app's own editor on the 0.5 line too.
- `bin/keliver-migrate` rewrites 0.4 `keliver-material` screens to the Compose API.
- Scaffolded hosts and tools take the Keliver version from your app's `keliver.portal.json`, and
  refuse a version newer than any line the bundle knows.

Start at [`QUICKSTART_0.5.md`](QUICKSTART_0.5.md).

## New: tools

- `bin/keliver-run-ios.sh`: your screens on an iOS simulator in one command.
- `bin/keliver-check`: checks an app without the editor and prints JSON lines.
- A read-only server for published bundles (`KELIVER_DEVICE_PROXY`), so a phone or emulator on
  your network can load them, and a debug-only link that points a debug host at it.
- `@ScreenState`: the portal can write your app's registry of screen states, and reports the
  functions it cannot use.
- The editor reads much more Compose.

## New: production hosts

These are in the Android and iOS host templates. A host gets them when you scaffold it again.

- **Crash rollback.** A bundle that fails twice before proving healthy is set aside, and the host
  goes back to the last one that did.
- **Start policy.** The default is now `parallel`: the cached bundle loads during the update
  lookup and shows once the lookup confirms it. `network-first` is the old behaviour.
  `keliver-publish --set-start-policy` overrides it per channel.
- **Prefetch.** The host can send your first screen's GETs while the bundle loads.
- **Limits and safety**, among them: a 0.5 release build drops what a guest prints; a guest cannot
  open your own Android app through a link; the guest's database is limited to 256 MiB.
- **Behaviour change on Android:** a `KeliverHost` runs in the app's main process only.
- **iOS:** the scaffolded app asks for an 8 MB main stack. An app with an embedded host, or one
  scaffolded before, adds the setting itself (`EMBED.md`).

The portal's `/report` also takes the new outcomes. Collect reports with a relay from the same
tools release as your hosts.

The [CHANGELOG](../CHANGELOG.md), "Tools bundle", has every item.

## If your app is on Keliver 0.4.x

Nothing forces a move. Keep building and publishing with tools 0.3.18. Its host and scaffolders
stay as published.

A 0.5 host does not run a 0.4 bundle, and a 0.4 host skips every 0.5 bundle. So when you move:

- users see 0.5 screens only after they install a store update with a 0.5 host;
- move the app, its hosts and its channels together;
- keep 0.4 hosts for the channels that still hold 0.4 bundles.

The ten steps are in [`ADOPTER_NOTES_0.5.0.md`](ADOPTER_NOTES_0.5.0.md), "A 0.4 app".

## To upgrade

1. Download the zip and its `.sha256` file from the release, check it, and unzip it.
2. Stop a running portal (`keliver-portal stop .`) and start it from the new `bin/`.
3. For a new app, run `keliver-init`. For a 0.4 app you are moving, follow the steps above.
4. Run `keliver-new-publish-target.sh` again: the new signing block names the bundle's engine.
5. Scaffold your hosts again, keeping your changes, application id, keys and signing setup.

## Verification

| | |
|---|---|
| Source commit | `efd198cf36eaf594cf600a46f7bbca18fd916151` (#680; `sourceDirtyFiles` 0). A first candidate at #679's merge, `81e1652b7`, was not released: its build failed the bash 3.2 lint (run `52745488923`), and its zip lacked `keliver-line-edits.py`, which the host scaffolders need for a 0.5 app |
| Zip SHA-256 / size | `d4e962d5853514cb89890b5ae58308011044ea83ed60b3fb460265b29717bc17` / 101,139,719 bytes |
| `.sha256` file SHA-256 / size | `1655ee1853203c906c7cdc9267a41a9e1624c5604bf73c924c54cfb585bd12fa` / 98 bytes |
| `VERSION.json` | toolsVersion 0.3.19, mavenDependencyVersion 0.5.0 |
| Device host APK SHA-256 | `f941834b280ec17d435cb5e890697692729c94629660ebdbe29b6ca086c1d994`; no embedded portal key |
| Candidate build | `portal-tools.yml` run `52755422601` (job `163282605012`); artifact `18245129374`, `efc641798d9d5bb080a7d5bee5605e64ce1aec59980e22e6bb3ed4c60adbf2e0`, kept until 2027-01-29 |
| Packaged checks in that build | adopter acceptance 25/0, foreign-relay refusal 6/0, store identity 11/0, store recovery 144/0, device-host hygiene 10/0, production host 287/0 (from `scripts/`) and 257/0 (from the package), iOS host 193/0 and 193/0, publish target 75/0 and 47/0, scaffolders 21/0, `keliver-run-android` 22/0, `keliver-run-ios` 46/0, the embed floor 11/0, `keliver-publish` 58/0, key permissions 63/0, guest signing 4/0, the build's own self-test 17/0, the disposable-parent refusal 134/0, the store resolver's home 32/0 and its callers 73/0 |
| Device job | run `52764714132` (job `163314092745`) on the artifact above, APK sha256 pinned: the device verifier 19/0 and its packaged acceptance 28/0, on the CI emulator |
| Checked locally | the artifact downloaded: the zip's sha256 equals the one in the build's log, `VERSION.json`, no key in the APK |
| Tag push | started only `portal-tools.yml`'s read-only rebuild (run `52770822153`), never attached |
| Stored assets | release `504054234`: the zip (asset `972177224`) and the `.sha256` (asset `972177227`), both `uploaded`; server digests and sizes equal to the files above |
| Draft download-back | worked: byte for byte the verified zip |
| Public download | worked without a login after publishing: the same sha256, and the public `.sha256` file passes on it |

## Run before this release

- The device verifier on a local emulator, with a zip built locally before the candidate: 19/0 and 28/0.
- The published 0.5.0 libraries, before the tools moved to them: every file on Maven Central compared
  with the upload, and a new app compiled against them from an empty Gradle cache.

## Not verified for this release

- The device host and the scaffolded hosts of this zip on a phone: only the emulator ran the device host.
- The reference app on this zip: its workflows still download tools 0.3.18.
