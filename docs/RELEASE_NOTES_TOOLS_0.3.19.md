# keliver-portal-tools 0.3.19 — release notes

**Status: RELEASED** TODO(release): date and time. Tag `portal-tools-v0.3.19` (annotated, object
TODO(release): tag object) → commit TODO(release): tagged commit. Not marked Latest, as with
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
| Source commit | TODO(release) |
| Zip SHA-256 / size | TODO(release) |
| `.sha256` file SHA-256 / size | TODO(release) |
| `VERSION.json` | TODO(release) |
| Device host APK SHA-256 | TODO(release) |
| Candidate build | TODO(release): run, job, artifact id, digest, expiry |
| Packaged checks in that build | TODO(release) |
| Device job | TODO(release) |
| Checked locally | TODO(release) |
| Tag push | TODO(release): run and artifact of the read-only rebuild (not attached) |
| Stored assets | TODO(release): names, ids, digests, state, against the local files |
| Draft download-back | TODO(release) |
| Public download | TODO(release) |

## Run before this release

TODO(release)

## Not verified for this release

TODO(release)
