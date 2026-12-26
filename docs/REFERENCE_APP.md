# The reference app — what the published route costs an adopter

**2026-09-22/24; on the newest published tools since PR #92 (0.3.7, 2026-10-08); tools 0.3.10 since PR #118 (2026-10-17); tools 0.3.11 since PR #128 (2026-10-19); tools 0.3.12 since PR #139 (2026-10-21); tools 0.3.13 since PR #154 (2026-10-27); tools 0.3.14 since PR #164 (2026-10-28); tools 0.3.15 since PR #171 (2026-10-29); tools 0.3.16 since PR #183 (2026-10-31); tools 0.3.17 since PR #195 (2026-11-01); tools 0.3.18 since PR #219 (2026-11-05).** An inventory
app built outside this checkout from the **published** `keliver-portal-tools`
release (0.3.5 until PR #92, then each published release; 0.3.18 now) and `dev.keliver:*:0.3.3` on
Maven Central, following [`PORTAL_ADOPTER_GUIDE.md`](PORTAL_ADOPTER_GUIDE.md),
then checked against
[`reference/inventory/EXPECTATIONS.md`](../reference/inventory/EXPECTATIONS.md) —
committed in `1ea4356d9`, the head the first device run (35800642819) tested,
and unchanged since. The macOS compile, ingest, edit and Live-preview runs of
2026-09-22 came before that commit; the Live-preview checks are defined in
`live-scenario.mjs`, not in EXPECTATIONS.

**This is dogfooding.** We wrote the app. It is not evidence that anyone outside
the project has adopted Keliver. Nobody has.

**Two routes. Since PR #92 (tools 0.3.7), both are published-artifacts-only,
apart from the CI harness.**

* **The development route** uses nothing but the public tools zip and Maven
  Central: the guest app, `keliver-init` and the other scaffolders, the relay,
  ingest, the `/ops` write-back, `/publish` and guest signing, and the bundle's
  generic development host APK. E1–E10 and D1–D3 are this route.
* **The production route**, from run 8 (`36616829164`, 2026-09-30) on, compiles
  no Keliver *library* module from source: the production host is scaffolded
  into the app by `keliver-new-production-host.sh` and built by the app's Gradle
  against Maven Central 0.3.3 (54 `dev.keliver` artifacts). The host's own
  Kotlin is that scaffolder's template. **Since PR #92 both come from the
  published zip's `bin/` and `templates/`** (0.3.7 then; 0.3.18 now): `reference-app.yml` run
  `37673830830` (prepare 15/0, device 37/0) and the iOS host, via
  `ios-host.yml` run `37673830745` (48/0, 30/0). Before that, runs 8 to 13 took
  the scaffolders from this repository, because the app was built from the
  0.3.5 zip. Runs 1–7 used `portal-device-android` compiled from Keliver
  **source** at `b5615637`.
  *On PR #90's branch (W3, not yet released), CI sets `KELIVER_SCAFFOLD_FROM=repo`,
  so both hosts come from this repository's `scripts/` again, labelled
  "(W3, unreleased)" in the results. A release that ships W3 removes that.*
* **The CI harness** is this repository's: `ci/*.sh`, `ci/drive.py`, and the
  isolation guard (`scripts/keliver-test-isolation-guard.sh` and the
  `keliver-store-path.sh` it calls), which are not in the tools bundle.
* **A third route, local-maven (MS4-35), checks a LIBRARY change.** The two
  routes above take the libraries from Maven Central at the app's own version
  (0.3.3), so no change to a Keliver library can show on them.
  `reference-app.yml` and `ios-host.yml` also run a `local-maven` leg (the
  matrix's `libraries`). When it runs:
  - on a pull request that triggers those workflows, i.e. one that touches the
    harness or the route's own files (their `paths`; only `reference-app.yml`
    triggers on all of `reference/`, while `ios-host.yml` triggers on a list of
    `reference/inventory/ci/*` directories and files; both list the scaffolders
    and templates, `scripts/keliver-portal`, `scripts/keliver-store-path.sh` and
    `portal-relay/`, on a pull request; a push to `main` triggers on a shorter
    list (the scaffolders, the templates and `scripts/keliver-publish` among
    its entries) and so runs only the central leg). In `reference-app.yml` the
    central leg runs beside it; in `ios-host.yml` only when the pull request
    changes something the central leg alone can catch (next bullet).
    A library-only pull request does **not** trigger them: the maintainer's
    decision (2026-11-26), for runner capacity and speed;
  - **the central leg of `ios-host.yml` on a pull request** (since 2026-12-25;
    `ci/legs.sh` has the list, `ci/legs-test.sh` its cases). It tests the host
    that this checkout's scaffolder writes for a 0.4.1 app, and the self-test
    compares every file of that host with `scripts/fixtures/host-0.4.1/` on every
    pull request. So the leg runs only when those manifests change (other than
    for the host's own tests, `EMBED.md` or `.gitignore`), or when the pull
    request changes `keliver-publish` or the relay code behind it,
    `keliver-new-publish-target.sh`, the reference app or its port, the embedded
    app, the comparison, the harness rows only that leg runs (W2, W5, WS6, W8,
    and M0 on the 0.4 host), `ios.sh`, the workflow, or
    `build-support/portal-tools.version` (a tools release being prepared).
    Otherwise it is **skipped**: green under its usual name, and the run's
    summary says so and why. Then these are not checked on that pull request, but
    nightly on `main` or by hand (`-f libraries=both`): P1-P7 and the W3 rows on
    Maven Central's 0.4 line, W2, W5, WS6, W8 and the legacy-to-Compose
    comparison. T2 (the release-type builds) runs on a pull request only when its
    files change, on a self-hosted runner too;
  - **a hung emulator is not a verdict on the app** (`ci/emulator-health.sh`,
    since 2026-12-25). When "System UI isn't responding" is still there after
    two waits, `drive.py` and `anr_dump` tap "Close app" once, on System UI's
    dialog only; the app's own dialog stays a failure. An emulator whose System
    UI hangs before the first check, or that cannot reach the relay within 60 s,
    is restarted once (a `NOTE` row in `device.results`). If it still hangs,
    then or later, the run ends red with the row "the emulator hung (System UI),
    not a verdict on the app": run it again;
  - nightly on `main` (both workflows' scheduled runs), beside the central leg,
    so a library regression merged to `main` shows within a day. These runs also
    save the leg's own download cache (the 0.5 line's Kotlin/Native, AGP and
    Gradle), which pull requests and runs started by hand restore;
  - by hand, on any branch: `gh workflow run reference-app.yml --ref <branch> -f
    libraries=local-maven` (the emulator) and `gh workflow run ios-host.yml --ref
    <branch> -f libraries=local-maven` (the simulator). **A reviewer of a library
    pull request that changes host-facing behaviour dispatches both.**

  What the leg does:
  - `ci/local-maven/publish.sh` publishes this checkout's libraries that the app
    and its hosts use (35 modules: the ones the app's `build.gradle` and the host
    templates name, plus `keliver-image`, and what their published variants depend
    on), unsigned and without Dokka, only the publications the platform needs,
    into a fresh directory in the runner's temp space (never `~/.m2`), at
    `<KELIVER_VERSION on this checkout's line>-local.<commit>`:
    `0.5.0-local.<commit>` on today's `main`, where `KELIVER_VERSION` is still the
    0.4.1 release and the catalog builds the 0.5 line (`lm_publish_version`);
  - `ci/local-maven/route.sh` moves the bootstrapped app to that version and its
    line (Kotlin 2.4.21, Compose 1.12.2, the Zipline fork, `-Xes-long-as-bigint`,
    Gradle 9.7.1, from `keliver-runtime-line.sh`), and makes the app and the
    scaffolded hosts resolve `dev.keliver` **only** from that repository (Gradle's
    `exclusiveContent`), so a module the route did not publish fails the build;
  - the hosts and the publish wiring are scaffolded by this checkout's `scripts/`,
    and the relay is this checkout's too (`lm_relay_kit`): the published 0.3.18
    relay predates NF2 and names no engine in `bundles/index.json`, which a host
    on the fork's line reads as `quickjs-2021` and skips, so nothing would load.
    The hosts build against the repository and run P1–P7 on the emulator and the
    simulator. Every `dev.keliver` artifact the guest (`jsRuntimeClasspath`) and
    the hosts resolve must be at the local version. `keliver-treehouse-host` logs
    one line naming its build when a host creates its `TreehouseApp.Factory`
    (`keliver-treehouse-host <version>`: on Android `Log.d` with the logcat tag
    `Keliver`, which release builds print too; on iOS standard output); P2 fails
    without this checkout's version;
  - on the emulator, after P7, MS4-04's schema-mismatch report (S1–S4,
    `ci/ms4-04/android-mismatch.sh`): the guest's probe (`SCHEMA_MISMATCH_PROBE`
    in `device/Main.kt`, off in every other bundle) is switched on and published
    as the next version. Two of its texts carry one modifier sent with a tag no
    schema has. The host must load it, still show Stockroom and draw both texts, log exactly one
    `report: schema-mismatch` for that sequence, and the relay must count exactly
    one (`GET /reports`, outcome and reason). The probe is switched off again.
  - **MS4-32 slice 4: the M0 and W3 rows, on both platforms, on the ported app and
    the generated host.** After P7 (and MS4-04 on the emulator) the leg runs
    **W3's static rows** (`ci/w3/android-static.sh`, `ios-static.sh`: S2, S4–S17d, R1,
    W4.1–W4.5, S7, S9, S9b, S9c, including the app bridge `CiStub@1` of S17c/S17d) and
    **M0's timing rows** (T0 in `prepare.sh`: the benchmark build, profileable and not
    debuggable, minified with R8, and the release build without timing code; T1–T4 in
    `ci/m0/android-timing.sh`, `ios-timing.sh`: the marks, the frame profile, the memory
    cycles). `keliver-publish` is the route's relay kit's (`$WORK/relay-kit/bin`), the same
    modules the relay uses. M0 reads the static site "at v9", which on the central legs W5's
    update rows publish (after W2's unchanged v7, which is why W5's first publish is v8); this
    leg runs neither W2 nor W5's rows, so `ci/m0/site-v9.sh` makes the same three publishes (an
    unchanged v7, v8 "Garage", v9 "Cellar") and nothing else, v9 being at the rollback floor (9)
    S9 left on the host. On iOS, T1 runs on W3's static host (the one with the app bridge and
    W3's data), not on an on-resume host as on the central leg, because W5 is skipped; on
    Android W5's on-resume host is built here and T1 runs on it. No T1 check reads the update
    mode. The rows' expectations are the
    central legs' own, unchanged: none needed weakening for the generated host, and the
    generated host has no legacy-only behaviour that these rows read (they read titles on
    screen, the hosts' log lines, the index and the timing marks). The results are labelled
    by route like every other row (`ROUTE`, and a `ROWS` line naming what the leg runs).
  - **MS4-23's R2 scenarios, in the same static sequence** (after S17d; `ci/w3/compose-levels.sh`,
    both platforms): **R2a** v7's index entry needs every generated group one level above
    what the host declares: skipped at lookup, nothing under `bundles/v7/` asked for, the host
    stays on v6; **R2a2** the index stays honest (a generated-only host skips an entry without a
    `compose` constraint, so it cannot be silenced) and v7's manifest asks for one level more (edited
    after signing, the index's sha following): the host reads the requirement from the
    manifest before verifying and refuses it (`compose refused: the bundle needs ...`), fetches
    no module and falls back to the cached v6; **R2c** a forged manifest (one metadata entry added
    after signing, the sha following): it passes the sha, is refused on its signature, nothing of
    it loads. **R2b, a missing app-component level, is not run**: it needs a host that declares the
    app's key 100 (slice 3), see `docs/MS4_PLAN.md`. The two edits the scenarios make to the site
    are tested without a device by `ci/w3/compose-levels-test.sh` (run first by both workflows).
  Still on the central leg only, listed as SKIP: the development route (the zip's generic
  host is on the 0.4 line), W2 (`reference/embed/android` is on AGP 8.12), W5's rows,
  WS6, W8 and A1. Each results file has a `ROUTE` line, and `route.txt` names the route.

Source and reproduction: [`reference/inventory/`](../reference/inventory) —
`bootstrap.sh` recreates the app from the public release; CI runs it end to end
(`.github/workflows/reference-app.yml`).

## What was verified, and where

| check | where it ran | result |
|---|---|---|
| public release download: `.sha256` and pinned hash `4e1c3040…` | GitHub-hosted runner | pass (runs 1, 3, 4, 5, 6, 7) |
| `keliver-init` scaffold compiles against Maven Central 0.3.3, fresh Gradle home | macOS (local, output not committed) and CI | pass |
| two screens ingest with **0 RawCode** (10 and 13 nodes; `Condition` and `Repeat` recognized; full contracts) | macOS (local, not committed) and CI | pass |
| D14's write-back leg: an edit through the relay's `/ops` — 2-line surgical diff, `Compiled_inventory.kt` stamp, `logic/` byte-identical, recompiles | macOS (local, not committed) and CI | pass |
| signed publish: manifest carries a `portal-ed25519` signature from this app's store key | macOS (local, not committed) and CI | pass |
| **Live preview with the real presenters**: 21 checks, real mouse events on the canvas | macOS, headless Chrome 153 | 21/0 |
| development route on the bundle's generic host: E1–E10 | CI emulator, API 33 x86_64 | **30/0** (runs 3–7) |
| D3: the edited title on the device after a rebuild (view hierarchy) | CI emulator | pass |
| **D14's device-render-screenshot leg** | CI emulator | **not met**: runs 1–4 took none; runs 5–7 took 18, all blank (see "Device screenshots") |
| production OTA: P1–P6 | CI emulator, production host built from `b5615637` | **all pass** (runs 1, 3–7) |
| production OTA on the **scaffolded** host from Maven Central: P1–P7 (P7: relay down, starts from the cache) | CI emulator | **all pass** (run 13, `37505534432`) |
| physical Android device | — | **not run** (none attached) |
| arm64 Android | — | **not run** |
| iOS | — | **not run** for this app |

### The CI runs

| run | head | result |
|---|---|---|
| [`35800642819`](https://github.com/waliasanchit007/keliver/actions/runs/35800642819) | `1ea4356d9` | **failed, 1 check**: E3. The *driver* cleared "bean" with four DELs and one was lost, so it typed `bzzz`; the app answered that query correctly (`0 of 8 items match "bzzz"`, the empty state, no rows), but E3 as written was not executed. Every other check, P1–P6 included, passed. The run also overwrote per-step view dumps (one label for five invocations). |
| [`35801890406`](https://github.com/waliasanchit007/keliver/actions/runs/35801890406) | `6fe677f03` | cancelled by me, to add per-invocation evidence labels before it finished |
| [`35802020305`](https://github.com/waliasanchit007/keliver/actions/runs/35802020305) | `ac7de5f75` | **pass**: prepare 13/0, device 30/0; E1–E10 30/0 including the input checks E2.in/E3.in; P1–P6 all pass |
| [`35803336957`](https://github.com/waliasanchit007/keliver/actions/runs/35803336957) | `5fadabaa3` | **pass** (the pull-request run at #81's first reviewed head; only the workflow trigger and README text differ from run 3): prepare 13/0, device 30/0, E 30/0 |
| [`35967437120`](https://github.com/waliasanchit007/keliver/actions/runs/35967437120) | `25249e8ff` | **pass** after the review's corrections: prepare 13/0, device 32/0 — adding P1's `devOnlyHost=false` and D3's E1–E10 re-run after the edit (30/0); E 30/0. Device screenshots: 6 of 6 **BLANK**, outside the count (below). Manifests and key modes kept. |
| [`35969509784`](https://github.com/waliasanchit007/keliver/actions/runs/35969509784) | `98d06e43c` | **pass**, docs-only change: prepare 13/0, device 32/0; screenshots 6/6 BLANK |
| [`35969576311`](https://github.com/waliasanchit007/keliver/actions/runs/35969576311) | `1cc24cf88` | **pass**, evidence-only change: prepare 13/0, device 32/0; screenshots 6/6 BLANK |

E3's assertion did not change between runs 1 and 3; the driver now clears with
spare DELs, reads the field back, and asserts what it typed as its own check.
`P5.results.json` reports two failures **by design**: they are the "is
`Foreign build` on screen?" probes, and `device.sh` records their failure as
the pass ("Foreign build never appeared").

### Live preview (macOS, headless Chrome, CDP)

`keliver-new-editor.sh` + `InventoryPreview.kt` (both screens, real
presenters). Local only; the editor's dependency resolution was not recorded, and
`bootstrap.sh` then unset `KELIVER_USE_MAVEN_LOCAL` only for `keliver-init` —
`keliver-new-editor.sh` writes `mavenLocal()` first when it is 1. It now unsets
it for every scaffolder. `keliver-portal` built `editor/` and reported
`Preview → …/editor/build/dist/wasmJs/productionExecutable (your real
presenters)`. Driven over CDP with real mouse events on the Compose canvas;
values read from the State Inspector. Script and captures:
[`superpowers/evidence/reference-app/live-preview/`](superpowers/evidence/reference-app/live-preview).

| id | check | result |
|---|---|---|
| L0 | mock mode before ▶ Live | pass |
| L1 | fidelity panel: `real presenter — inventory (real presenters)` | pass |
| L2 | real seed value `On hand: 12` | pass |
| L3 | three canvas taps on Add 1: `13`, `14`, `15`, each observed; history `3 adjustments: +1, +1, +1 (net +3)` | pass |
| L4 | ten taps on Remove 1: `14` … `5`, each observed; `isLowStock` false through 6, **true at 5** | pass |
| L5 | Receive 10 → `On hand: 15`; the action console logged `⚡ receive(10) → real presenter` — the literal action argument is delivered | pass |
| L6 | ■ Stop clears the live values | pass |
| L7 | a restarted session starts from the seed again (`On hand: 12`) | pass |
| L8 | the list screen, live: `8 items · 2 low on stock` (the summary is asserted; the eight rows are visible in `L-list-live.png`, not asserted) | pass |

**Not exercised in the preview:** typing into the search field on the canvas,
and navigation (the preview entry logs `open`/`back` rather than switching
screens — navigation lives in `logic/InventoryApp.kt`, which the preview does not
run). A passing preview is a wiring check; the device is where behaviour counts.

## What an adopter has to discover

In the order they were hit. **Severity** is for an adopter trying to ship, not
for us.

### Blocking production

1. **There was no published production host for keliver-material screens** —
   **addressed by `keliver-new-production-host.sh` (#85, in tools 0.3.6)**, which
   scaffolds one built from Maven Central; P1–P7 pass on it (run 13,
   `37505534432`). What follows is what the route cost before it. The
   bundle's `host/README.md` §2 says: copy `sample/host-android` from the
   Keliver repository. That host is built against the *sample's* schema
   (`SampleSchemaHostProtocol`: Box, Text, Column, …), so it cannot render a
   scaffolded app's `StyledText`/`ListItem`/`Button`. The host that can is
   `portal-device-android` — the same source as the bundled development host —
   and it is not published. Getting a production host therefore means a
   Keliver checkout and
   `./gradlew -Pkeliver.devOnlyHost=false -Pkeliver.portalStore=<the app's store> :portal-device-android:assembleDebug`.
   The store override is needed because inside the Keliver checkout the build
   would otherwise resolve **Keliver's** store, not the app's; it is a build-only
   override that warns rather than checks. None of this is in the adopter guide.
   Its production host also keeps the generic host's `applicationId`, reaches the
   relay at `10.0.2.2:8077` (an emulator address), and is a debug build.
2. **Publish was not scaffolded, and failed on a scaffolded app** — **addressed
   by `keliver-new-publish-target.sh` (#86, in tools 0.3.6)**. CI now runs it in the
   app instead of overlaying a hand-written block, and P1–P7 pass on the bundles
   it signs (run `37513078292`). At that run this app's relay was still the
   published 0.3.5 one, which does not check signatures, so #86's relay refusal
   of unsigned bundles was exercised by the adopter acceptance (portal-tools
   `37513071473`), not here. The relay now comes from the pinned tools 0.3.18
   zip, which refuses an unsigned bundle. Here, `prepare.sh` fails an unsigned v1 and the host verifies on the
   device. What follows is the route before it. `POST /publish`
   runs `publishTask` from `keliver.portal.json`, default
   `:portal-published-guest:compileDevelopmentZipline` — Keliver's own module.
   On a scaffolded app that is, measured:
   `Cannot locate tasks that match ':portal-published-guest:compileDevelopmentZipline' as project 'portal-published-guest' not found in root project 'inventory'`.
   The fix is two keys (`publishTask`, `publishOutput`) **and** a signing block
   in `build.gradle` — the relay does not sign; the Zipline compile task does,
   with the store's private key. The block has to come **after** the `kotlin {}`
   block or the bundle compiles unsigned without an error (as it also does,
   by design, when the store has no key). That rule is in Keliver's own build
   files and checks (`portal-published-guest/build.gradle`,
   `keliver-guest-signing-check.sh`) and in this app's block, but in no scaffold
   and no adopter-facing doc.
   *(Superseded, 2026-10-07, by U31 in `KNOWN_BUGS.md`. Setting `signingKeys`
   leaks the key, so the block now signs in a `doLast`, and the ordering rule
   no longer applies.)*
   The reference app's version: `reference/inventory/app/build.gradle` (bottom).
   The adopter guide mentions published bundles and the publisher but does not
   describe how to publish — no `/publish`, no `publishTask`.

### Security

3. **The relay writes the private signing key world-readable.** On macOS with
   the default umask, `keys/ed25519.priv` is created `-rw-r--r--`
   (`Relay.kt#ensureKeys`, `File.writeText`). Any local user can read the key
   that signs production bundles. Not fixed in tools 0.3.5 (KNOWN_BUGS U27).
   The macOS figure was measured locally and is not committed in this PR (#82
   commits a measurement of the released bundle's relay); on Linux, from run 5
   on, the modes are kept as `key-modes.txt`.

### Friction

4. **The device scaffolder wires exactly one screen and one presenter.** With
   two screens it stops and asks for `--screen`/`--presenter` (clear), then
   generates `Show() { InventoryScreen(InventoryPresenter()) }`. A presenter that
   takes its state as an argument does not compile there, so a navigating app
   hand-edits `device/Main.kt`. The scaffolder's own output does say to edit it.
   (Since 0.5.0's tools an app with `<Name>Root()` gets that called instead; this
   app has none.)
5. **The first `keliver-portal` start with an `editor/` builds it silently.**
   Five minutes on a fresh Gradle home, with no progress output; afterwards an
   up-to-date check. `--no-editor-build` exists.
6. **`keliver-new-editor.sh`'s next-steps text** tells you to serve
   `build/dist/wasmJs/productionExecutable` yourself; `keliver-portal` already
   builds and serves it. Harmless, but two instructions for one step.
7. **Editor-canvas ListItems render at content width** — rows of different
   widths (`live-preview/L-list-live.png`). ROADMAP item 7 recorded a
   `fillMaxWidth()` fix with the "canvas visual check pending"; in the published
   0.3.3 editor the rows are still content-width. Which renderer path draws
   them was not traced.
8. **The production host logs a false `codeLoadFailed` on every start** — an
   empty manifest URL, before the bundle lookup answers (see *Production OTA*).
   Fixed for tools 0.3.13 (KNOWN_BUGS U28).
9. **The Bindings panel lags by one update — in every Live capture.** The
   Live-preview checks read the canvas and the State Inspector, which agree;
   the editor's *Bindings* panel shows the value before:

   | capture | canvas and State Inspector | Bindings panel |
   |---|---|---|
   | `L-item-live-12.png` | On hand: 12 | "mock value" |
   | `L-item-live-15.png` | 15, 3 adjustments | On hand: 14, 2 adjustments |
   | `L-item-live-5-low.png` | 5, 13 adjustments | 6, 12 adjustments |
   | `L-list-live.png` | 8 rows | "mock value", row count 3 |

   First written here as "observed once"; the independent review of #81 found
   it in all four, and that is confirmed. Not investigated. It may be related to
   U19 (live-preview re-render); nothing here shows that.

### This machine, not Keliver

10. **TLS interception.** Behind a corporate proxy that re-signs TLS, a fresh
   Gradle home fails the wrapper download (`PKIX path building failed`) until
   the proxy's trust store is configured (`systemProp.javax.net.ssl.trustStore`
   in the Gradle home's `gradle.properties`); Node needs `NODE_EXTRA_CA_CERTS`
   for the editor build. The same proxy blocks
   `release-assets.githubusercontent.com`, so the adopter guide's `curl -LO` of
   the release zip stalls at 0 bytes here. The zip used locally is the retained
   artifact whose hash equals the published asset's; the public download itself
   was checked from a GitHub-hosted runner.

### What worked without friction

* `keliver-init` → a project that compiles against Maven Central on a fresh
  Gradle home (1m16s locally, not recorded; 49s in CI).
* The grammar covered the whole app: search, an empty state, a list, a detail
  screen, conditional warnings, single-argument and literal-argument actions —
  **0 RawCode**, no escape hatches.
* The edit loop: one `SetProp` batch through `/ops` produced exactly the two
  changed lines and left every hand-owned file byte-identical.
* The per-app Live preview ran the real presenters on the first build.

## Production OTA

Every step on an `aosp_atd` API 33 x86_64 emulator on a GitHub-hosted runner,
with app-owned disposable keys generated by the relay inside the run directory.
Verification was never disabled: the development host from the bundle was used
for the development route only, and was not rebuilt, patched or reconfigured.

**The production host, from run 8 on.** Scaffolded by
`keliver-new-production-host.sh --bundle-server http://10.0.2.2:8077
--application-id inventory.host` in the app, built with `./gradlew -p
host-android assembleDebug` from Maven Central only (54 `dev.keliver` artifacts,
all 0.3.3; `ci-run-36616829164/host-keliver-artifacts.txt`). Production-only: a
plain launcher start, no mode switch. Run 8: prepare 14/0, device 33/0 — P1–P6
all pass; `KeliverHost: verifying manifests with portal-ed25519 42c82747…`, v1
then v2 load, the other app's bundle is refused with `codeLoadFailed: manifest
signature for key portal-ed25519 did not verify!`, and there is no empty-URL
load attempt (U28 absent). APK `a51367b1…`; evidence in
`superpowers/evidence/reference-app/ci-run-36616829164/`.

Runs 8–13, all on PR #85's branch:

| run | head | result |
|---|---|---|
| 8 [`36616829164`](https://github.com/waliasanchit007/keliver/actions/runs/36616829164) | `e6629e362` | **pass**: prepare 14/0, device 33/0, P1–P6 |
| 9 [`36619270109`](https://github.com/waliasanchit007/keliver/actions/runs/36619270109) | `6c6adb81d` | **pass** (only docs and run 8's evidence changed since run 8) |
| 10 [`36621274110`](https://github.com/waliasanchit007/keliver/actions/runs/36621274110) | `083416ea0` | **failed, every production check**: `am start -p <pkg>` with only MAIN/LAUNCHER was accepted and started nothing, so no host ran. Fixed in the harness: `device.sh` launches the component that `cmd package resolve-activity` reports for the launcher intent. |
| 11 [`36623080877`](https://github.com/waliasanchit007/keliver/actions/runs/36623080877) | `4132f975c` | cancelled by me (superseded by the launch fix) |
| 12 [`36624478213`](https://github.com/waliasanchit007/keliver/actions/runs/36624478213) | `0e407a125` | **failed, P7 only** (P1–P6 pass): with the relay down, the host started from its saved manifest URL with Treehouse's default freshness checker and got `codeLoadFailed: Failed to connect`. Zipline 1.22 reads its cache only *before* the network and only when the `FreshnessChecker` accepts it; it never falls back to the cache after a network failure. The host was wrong, not the check. |
| 13 [`37505534432`](https://github.com/waliasanchit007/keliver/actions/runs/37505534432) | `f586e41a4` | **pass**: prepare 14/0, device 37/0, P1–P7. The host now looks up the newest bundle first and, only when that fails, starts with a checker that accepts Zipline's pinned, re-verified cache. |

Run 13's P7, from `ci-run-37505534432/logcat-prod-offline.KeliverHost.txt`:
the lookup fails with `ECONNREFUSED`, then `lookup failed; starting from the
cached bundle (last loaded from …/bundles/v2/manifest.zipline.json)` and, 0.34 s
later, `codeLoadSuccess modules=40`; the screen shows `Stockroom`
(`P7.results.json`). Its identities: app key `016e1a14…`, the copy's key
`a370f897…`; manifests v1 `74255e06…`, v2 `d013fd6b…`, foreign `195be429…`
(sha256 of the kept files); APK `24936f26…`; 54 `dev.keliver` artifacts, all
0.3.3. Its six device screenshots are BLANK, like every run's
(*Device screenshots*), so the screen evidence is the view hierarchy.

**The production host, runs 1–7.** `portal-device-android` built from the tools
release's source commit `b5615637` with `-Pkeliver.devOnlyHost=false
-Pkeliver.portalStore=<this app's store>`. Its `assets/portal_ed25519.pub`
equals the store's `keys/ed25519.pub` (P1). Each run builds its own host and
its own keys, so the identities differ per run. The installed APK is kept in
each run's evidence artifact; for runs 1–4 only the manifests' sha256 (and v1's
signer and module count) were kept, and from run 5 on the manifests themselves
(`manifest-v1/-v2/-foreign.zipline.json`).

| | run 3 (`35802020305`) | run 1 (`35800642819`) | run 4 (`35803336957`) | run 5 (`35967437120`) |
|---|---|---|---|---|
| production host APK sha256 | `92af8ceebfec4cc8e47928ed20ff90b89dc50437bc1e5f23979b05c92ce1f2bf` | `58b7b5a640d0644b008f05b5ce1e8424606f13b6dba524b18fd9da8db1924f80` | `ccc7d915aa710aed7e42cf6473e8be8265e26f1fa4beb31fa92d6ca60f93d7f9` | `887774e95068aa869a1854de2e3c83e2337a70cc1e08a8d17da0879632237d32` |
| app key (store `keys/ed25519.pub`) | `4ebb499a…` | `e91529de…` | `e3f98d90…` | `df8437e6…` |
| foreign copy's key | `970839c6…` | `6a825f3b…` | `81734293…` | `249349a9…` |
| v1 manifest sha256 (title Inventory) | `c4e6cd91…` | `243a7d74…` | `99a92715…` | `2e6464af…` |
| v2 manifest sha256 (title Stockroom) | `4a8f6202…` | `883fd1cd…` | `cc6c4dd3…` | `4f4eb2ea…` |

The table below quotes run 3. Evidence names ending `.PortalDevice.txt` are
committed (`superpowers/evidence/reference-app/ci-run-35802020305/`, the
`PortalDevice` lines of each logcat); full logcats and the `*.xml` view dumps
are in the run's artifact only, which expires 30 days after the run.

| id | what happened on the device | evidence |
|---|---|---|
| P1 | host embeds this app's public key; `onCreate — mode=prod, devOnlyHost=false` | `prepare.results`, `logcat-prod-v1.PortalDevice.txt`; from run 5 on `device.sh` also asserts the `devOnlyHost=false` line |
| P2 | `prod mode: verifying manifests with portal-ed25519 4ebb499a…`, then `loading …/bundles/v1/manifest.zipline.json`, `codeLoadSuccess modules=40`; the screen reads **Inventory** — while the *source* already said Stockroom, so this is the signed bundle, not the dev server | `logcat-prod-v1.PortalDevice.txt`, `P2.results.json`; artifact: `P2-*.xml` |
| P3 | three taps on Add 1 in production: `13`, `14`, `15`, each observed | `P3.results.json`; artifact: `P3-*.xml` |
| P4 | after the D2 edit, publish v2 (manifest `4a8f6202…`), relaunch: `loading …/bundles/v2/…`, `codeLoadSuccess`; the screen reads **Stockroom** | `logcat-prod-v2.PortalDevice.txt`, `P4.results.json`; artifact: `P4-*.xml` |
| P5 | a copy of the app, its inherited pointer removed as the guide says, got its own store and key (`970839c6…`) and published `Foreign build`. Host data cleared, relaunched: still verifying with `4ebb499a…`, then **`codeLoadFailed: manifest signature for key portal-ed25519 did not verify!`**, no `codeLoadSuccess`, `Foreign build` never on screen | `logcat-prod-foreign.PortalDevice.txt`, `foreign-screen.txt`, `P5.results.json` |
| P6 | the app's own relay back, host relaunched: verified with `4ebb499a…`, v2 loads, **Stockroom** again | `logcat-prod-recover.PortalDevice.txt`, `P6.results.json`; artifact: `P6-*.xml` |

**Found on the way.** Every production launch first logs
`codeLoadFailed: Expected URL scheme 'http' or 'https' but no scheme was found for`
— an empty URL. `MainActivity.kt:112` starts the manifest flow at `""` in
production mode and only sets the real URL once `/bundles/latest` answers, and
Treehouse tries to load the empty one. Harmless to what loads, but an adopter's
crash reporting on `codeLoadFailed` gets a false failure on every start. (Fixed for tools 0.3.13: KNOWN_BUGS U28.)

**What this does not show.** A production host an adopter could get without
this repository (there is none — finding 1); a production host built from the
**published** Maven Central 0.3.3 libraries (this one compiles Keliver's source
at `b5615637`); production *builds* of the bundles (every bundle here is
`compileDevelopmentExecutableKotlinJsZipline` output, in the runs recorded here: the publish
scaffolder now wires the Production bundle); a physical device, where
`10.0.2.2` does not reach the relay; HTTPS; a release-signed APK; arm64; iOS; and,
for runs 1–4, any device screenshot.


## Device screenshots — D14's third leg

> **2026-11-10:** CI's emulator moved from `aosp_atd` to `google_apis` (the owner's decision;
> `docs/PLAN_2026-11.md` section 14). A local `google_apis` arm64 API 35 emulator gave a valid
> 720×1600 `screencap` of the inventory screen the same night. With `google_apis`, each device
> `screencap` now COUNTS (`KELIVER_SHOTS_MUST_BE_VALID=1`): VALID passes, BLANK fails. The host-side
> capture stays evidence only. The runs below are the `aosp_atd` history.

D14 asks for a *device render screenshot*. **Runs 1–4 took none.** Their device
evidence is the view hierarchy (`uiautomator dump`) and logcat: D3, P2, P4 and P6
assert on-screen text and its bounds, which shows what the device laid out, not
what it drew. So for runs 1–4 the D14 bar is **not met** for this app: compile,
0 RawCode and the surgical write-back are shown; the device screenshot is not.
`EXPECTATIONS.md` said screencap "returns black frames" on the headless
emulator; that was inherited from run 34669956183 (`RELEASE_REVIEW.md`, same
emulator options), not measured in this workflow.

From run 5 on, `device.sh` takes two captures at three points — after E1–E10,
after the D3 edit (`Stockroom`, development host) and after P4 (`Stockroom`,
production host): the device's own `screencap`, and the emulator's host-side
`screenrecord screenshot`. `ci/shot.py` decodes each PNG and records VALID (a
rendered picture: more than a handful of colours, some non-black pixels) or
BLANK in `shots.results`. VALID says a frame was drawn, not that it is right;
what it shows is for a person to look at. A BLANK capture is kept and reported
and never counts toward D14.

**Run 5 ([`35967437120`](https://github.com/waliasanchit007/keliver/actions/runs/35967437120), head `25249e8ff`): all six captures BLANK.**

| point | `screencap` | emulator `screenrecord screenshot` |
|---|---|---|
| after E1–E10 | 1080×2340, 1 colour, 0.0% non-black — BLANK | same — BLANK |
| after D3 (`Stockroom`, development host) | BLANK | BLANK |
| after P4 (`Stockroom`, production host) | BLANK | BLANK |

Both methods return an all-black frame on this emulator (`aosp_atd` API 33
x86_64, `-no-window -gpu swiftshader_indirect`). Every frame is entirely black,
system bars included, which points to the capture rather than the app; the view
hierarchy dumped just before each capture shows the expected layout. Not proven
either way. Runs 6 (`35969509784`, head `98d06e43c`) and 7 (`35969576311`, head
`1cc24cf88`) repeated it exactly: device 32/0, 6 of 6 captures BLANK each.
**Visual verification of the device render is therefore incomplete, and D14's
screenshot leg is not met for this app.** The behavioural evidence is unaffected.
Not tried then: another system image, other `-gpu` modes, a physical device.
The PNGs are in the run's artifact (`shot-*.png`, `shots.results`).

**2026-10-12, W7 prep (PR #100): it is the `aosp_atd` image.** `reference-app.yml`
gained dispatch-only inputs for the image and the `-gpu` mode (pull requests
keep the defaults). Same harness and head (`0ca0f8806`), one variable changed
each:

| run | image | `-gpu` | captures | device |
|---|---|---|---|---|
| [`38203248691`](https://github.com/waliasanchit007/keliver/actions/runs/38203248691) (pull request) | `aosp_atd` | `swiftshader_indirect` | 6 of 6 BLANK | 135/0 |
| [`38203257164`](https://github.com/waliasanchit007/keliver/actions/runs/38203257164) | `aosp_atd` | `swangle_indirect` | 6 of 6 BLANK | 135/0 |
| [`38203251404`](https://github.com/waliasanchit007/keliver/actions/runs/38203251404) | `google_apis` | `swiftshader_indirect` | **6 of 6 VALID** (both methods; 325–993 colours, 96–97% non-black) | 133/2 |
| [`38213948442`](https://github.com/waliasanchit007/keliver/actions/runs/38213948442) (head `ebdd0b31d`, with the retyping fix) | `google_apis` | `swiftshader_indirect` | **6 of 6 VALID** | **135/0** (E3 retyped once: `zzz` read `z`) |

So the black frames come from the Automated Test Device image, not from
headless capture or the renderer: `screencap` and the emulator's own capture
both return real frames from `google_apis` under the same options. A person
still has to look at the VALID PNGs (shot.py only says a frame was drawn).
The two failures on `google_apis` were E2/E3: `adb shell input text` dropped
characters (`bean` became `bn`), not an app fault. `drive.py` now checks the
field and types again, one character at a time, when that happens.
With that fix the `google_apis` run is 135/0 with every capture VALID. Moving CI
to `google_apis` would close D14's screenshot leg for this app (once a person
has looked at the PNGs). It is a larger image; the switch is left as a decision,
not made here.

## The ported app (MS4-32 slices 2 and 3b)

`app/` is the legacy app: the published-only proof (tools 0.3.18, Keliver 0.3.3), run by the central legs. The local-maven
legs (this checkout's libraries, the 0.5 line) run its **port onto the generated API**, `reference/inventory/app-0.5/`:
the two screens as `portal-migrate` writes them (held to its output, byte for byte, by `PortOverlayTest`, whose inputs are
declared), `device/Main.kt` on the **app root's** protocol factory (`InventoryRootProtocolWidgetSystemFactory`; the MS4-04
probe in `ci/ms4-04` delegates to it), a `build.gradle` on the generated guest libraries and the app's own modules, and the
app's one component (below). `ci/local-maven/route.sh`'s `lm_apply_port` lays it over the bootstrapped app before
`lm_move_app` (`local-maven-port.diff`); `bootstrap.sh` and `hand-edits.diff` are unchanged. The production hosts on that
route are the 0.5 line's: generated-only, core, coil, values and icons-core (pickers and overlays are opt-in flags of the
scaffolders), plus the app's group at key 100.

**The one app component (slice 3b).** The tool writes the legacy `StyledText` as its recipe, an app component, so the
screens keep `import dev.keliver.legacy.recipes.StyledText` and the port holds that recipe as the app's ONE component: the
migration-recipes module's own `StyledText.kt`, byte for byte (`PortOverlayTest`), in the layout of design section 27, as
nine directories of the app (each a Gradle project of its own: `components` applies `dev.keliver.app-components`, with
`jvm()` and the iOS targets; `schema`, `widget`, `compose` (the guest stubs, JS), `composeui` (the host renderers: `jvm()`
and the iOS targets, as the host scaffolders need), `root-schema` (core at 10, the group at 100), `root-widget`,
`root-protocol-guest` (JS) and `root-protocol-host`). The generated files and both locks (`keliver-app.lock.json`, level 1,
and `keliver-app-root.lock.json`) are checked in: the route runs `:components:checkKeliverAppComponents` against the
generator it published (tool mode, MS4-54), so a stale file fails the leg. The lock's level is what the bundle's signed
manifest carries as `100@1` (`ci/local-maven/manifest-key100.sh`, run by both legs after the first publish) and what the
scaffolded host declares (`KeliverHostFeatures.compose(ComposeApi.KEY, ComposeApi.LEVEL)` from the app's own composeui),
which MS4-23's R2b (`ci/w3/compose-levels.sh`) then raises by one in v7's manifest alone.

**How the route resolves it.** `publish.sh` publishes, besides the libraries the hosts name, `keliver-compose-generator`,
`keliver-compose-annotations`, the tooling and the libraries the generator plugins add by coordinate
(`lm_publish_modules`), and every plugin marker of `keliver-gradle-plugin` (`pluginMarkers`: `dev.keliver.app-components`,
`dev.keliver.schema`, the generator plugins and `dev.keliver.compose-manifest`). `local_maven.py` writes the plugin
versions and the nine `include`s into the app's `settings.gradle` (the same disposable repository, an exclusive filter
for exactly those plugin ids: never `dev.keliver.zipline`, which is Maven Central's), and moves every module build file's
`dev.keliver` libraries onto the route's version. Nothing of the 0.5 line comes from `~/.m2` or Maven Central. The host
scaffolders' composite build (`includeBuild('..')`) takes the app's `composeui` and `root-protocol-host` from the app's
own build, which resolves the same repository.

**The legacy-to-Compose comparison (owner decision D3).** A job in each workflow (`compare` in `reference-app.yml` and
`ios-host.yml`) reads the two legs of one run (a pull request, the nightly run, or a dispatch with `libraries=both`; in
`ios-host.yml` only a pull request that runs its central leg, see "A third route, local-maven" above) and
compares, for P2 "Inventory", P3's list and item screen, and P4/P6 "Stockroom", the visible strings in order. **Android
reads the view hierarchy's visible text and iOS uses OCR** (D3 names OCR; the Ubuntu runner has none, and the hierarchy
is deterministic): on Android the `uiautomator dump` that `drive.py` keeps, counting only nodes whose rectangle is
non-empty and inside the screen (hidden, zero-size or off-screen text cannot pass); on iOS `ci/ocr.swift`'s OCR of the
screenshot, with the simulator's status bar overridden to a fixed one, status-bar lines dropped, and lines ordered by
rows (overlapping vertical extents, left to right) so a few dp of layout shift cannot swap a headline and its trailing
text. A leg that read no strings fails. Equal strings in the same order is the gate; a per-screen similarity score is recorded and never gates (`ci/compare/compare_legs.py`; the known differences are in
`docs/MIGRATION_TOOL.md`). The M0 and W3 rows (T0-T4, S17*) run on the local-maven legs too since slice 4 (see "What the
leg does" above); neither leg's results have been seen yet, so any row that differs on the generated host is a finding
to record here, not a row to weaken.

**Developers on `/bundles/latest`:** a dev host on the legacy route silently keeps the previous bundle once a guest is
generated (see `PORTAL_USAGE.md`, "Start the stack").

## Golden screens

MS4-33 slice 2. The reference app's named states are checked-in goldens, because no native copy of an app screen exists
to compare with (the corpus goldens of slice 1 compare native with guest instead). `ReferenceAppGoldenAndroidTest`
(`keliver-compose-core-composeui/src/androidGolden`) compiles the app's own `inventory.kt`, `item.kt`, `InventoryState`
and the two presenters (copied by `syncAndroidGoldenSources`), reaches each state the way EXPECTATIONS.md's steps do
(`inventory-list` E1, `inventory-search` E2, `inventory-empty` E3, `item-espresso` E5, `item-adjusted` E6,
`item-low-stock`, `item-floor` E10), draws it through the guest and the real protocol into the generated host
renderers, and compares the picture (every pixel; only up to 16 pixels off by 1/255 in a channel are allowed, because
CI's runners round an anti-aliased edge differently) and the unmerged semantics tree with the files in
`src/androidGolden/assets/reference-app/`. A golden is for one configuration (`config.txt`: API level, ABI, window
pixels and density; CI's is api 35, x86_64, 720x1600, 320 dpi); the configuration is checked first and another one fails
by name before any picture is compared. `aOnePixelChangeToAGoldenFails` is the control. Held still: the test owns the
clock (frames advanced by hand), no touch or focus is sent, the screens show no time, and a state is captured only after
two consecutive frames agree on every pixel and on the semantics (a state that never settles fails).

**Recording and comparing is `corpus-golden.yml`'s `reference_goldens` input** (`compare`, the default and the nightly's;
`record`; `compare-only` and `record-only`, which skip the corpus). `record` writes the artifact's `reference-app/`, laid
out as the assets folder: copy it over `keliver-compose-core-composeui/src/androidGolden/assets/reference-app/` and check
it in, so the goldens are CI's own emulator's. The reference step's verdict is its own: `KELIVER_GOLDEN_REPORT_ONLY` (the
corpus's baseline switch) never excuses it, and until goldens are checked in a compare run says "no checked-in golden"
and fails that step only.

**Not covered:** the app's `StyledText` is an app component the module's host does not have, so the goldens draw the
core `Text` with the same size and weight (`StyledTextStandIn.kt`); the component's own rendering is not golden-tested
yet. **Status (2026-12-22): recorded** by run 50905922099 and compared equal by run
50911611774, both on CI's emulator. A golden difference fails the nightly run; no pull request runs this check, so a pull
request that changes these screens, their presenters or the theme re-records on its own branch (`record-only`) and checks
the pictures in. Leave `emulator_gpu` at its default for both: the goldens are `swiftshader_indirect`'s.
**Two machines (2026-12-26):** the nightly runs 51486554646 and 51879415441 gave byte-identical pictures that differ from the
goldens in the edges of letters (at most 3 of 255, in up to 10,054 pixels of 921,600), while the runs between them match the goldens:
the software renderer rounds in one of two ways, most likely by the machine the job gets. The second pictures of the three states where
this goes past the allowance are checked in as `<state>.runner2.png`; a run must match one of the two with the same allowance (16
pixels, 1/255), and a second picture more than 3 of 255 from the first fails by name. **When re-recording, delete them.** The next run on
the other machine then fails: take `<state>-actual.png` from its `reference-app-compare/`, check that only the edges differ, and check it
in as `<state>.runner2.png`. Every compare run writes the processor (`android-device.txt`) and which picture matched
(`reference-app-compare/matched.tsv`).

**The iOS simulator twin** (MS4-33 slice 2, PR #538): the same seven states, drawn through the guest and the real protocol on
`iosSimulatorArm64Test` (`ReferenceAppGoldenIosTest`; the state list, the settle rule, the comparison `referenceMismatch`
with the same rounding allowance (16 pixels, 1/255) and the control are `src/referenceGolden/.../ReferenceGolden.kt`, one
file the Android test compiles too; the app's own screens and presenters are compiled from `reference/inventory`), compared
with `keliver-compose-core-composeui/src/iosGolden/reference-app/` (declared inputs of the test task). `config.txt` is
checked first and another iOS version (major.minor), slot, density or raster is refused by name; the runtime's build and
the device model are in it as an `info:` line only, and are named in the message when pixels differ. It runs only with
the corpus switch (`KELIVER_IOS_CORPUS=1`) AND a mode, so an ordinary build does not RUN it. What an ordinary pull
request does pay: `ci.yml`'s iOS build compiles seven more files into the iOS test binary (the app's screens and
presenters, copied by a Gradle task), so a change under `reference/inventory` (`app-0.5` screens, `app` logic) can break
that build. `corpus-golden.yml`'s job `ios_reference` is PINNED to the fixed image `macos-15` (as `ios-host.yml`) and the
named runtime iOS 18.5 (Xcode 16.4's; the script creates an iPhone 16 of it with `xcrun simctl create`, deletes it at its
end, and fails with the list of the runtimes on the image if 18.5 is missing: change `IOS_RUNTIME` and re-record). It runs
`scripts/reference-golden-ios.sh <evidence> compare|record [golden-dir] [udid | create:<iOS major.minor>]` with the same
`reference_goldens` input (`record` and `record-only` record, the others compare); a record run's artifact `reference-golden-ios` holds `reference-app/`, laid out as the golden folder: copy it over
`src/iosGolden/reference-app/` and check it in, so the pictures are CI's own simulator's. A compare run also writes
`reference-app-compare/exactness.tsv` (pixels off, largest step, per state, also when it passes). **Reproducibility on one
Mac** (2026-12-22, macOS 27.3, Xcode 27.3, iOS 26.4.1 simulator, iPhone18,1): a recording, a second recording and a compare
against the first are 0 differing pixels in all seven states and equal semantics. The drawing is CPU-only, so the pictures
do not depend on a GPU; they depend on the iOS version's fonts, hence the configuration line. **Status (2026-12-22): recorded** by run
50930263718 on CI's iOS 18.5 simulator (22F77) and compared by run 50935750196: 0 pixels differ in all seven states. What is
NOT known: whether a new build of the same iOS version on the image changes a pixel (it is not refused: if it does, the message
names both builds). This Mac's pictures are not checked in (another iOS version).

## Reproducing

```bash
reference/inventory/bootstrap.sh /tmp/ref            # public release; or pass a zip with the same hash
```

The CI route is `reference/inventory/ci/prepare.sh` then `ci/device.sh` on an
emulator; both run with the JVM's `user.home` inside the work directory and the
repository's isolation guard before every relay start.
On a physical Android phone over USB, the same two scripts run with
`KELIVER_DEVICE=physical` for `prepare.sh` (W7; [`DEVICE_PROOF.md`](DEVICE_PROOF.md)):
the hosts reach this machine through `adb reverse` as `127.0.0.1`, the HTTPS
test APKs carry the throwaway CA, and the generic development host's rows
(E1–E10, D3) are SKIP, because it has `10.0.2.2` compiled in. A
`reference-app.yml` run started by hand with `device_route=physical` rehearses
that route on the emulator; that is not a device result.
