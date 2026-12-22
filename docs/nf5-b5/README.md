# NF5 B5: the A12 kit for the production reveal

Status: draft (2026-12-22). Sections 1 and 2 say where the arms live and what they are; the run sheet is at the end.

## 1. Where the arms live (step 1, decided before code)

The kit must measure the PRODUCTION container: keliver-nav's kinds on the core group's root protocol, the retained
container of `keliver-compose-core-composeui`, and the real tap (`Modifier.revealsPrepared`, which only the core group
wires: `RevealClick.kt` is emitted for groups that list `RevealsPrepared`, and `gatea` does not). Four places were
compared:

| Place | Native, retained "as shipped" and prepared in ONE APK, same screens | Production container | Cost |
|---|---|---|---|
| the threeway bench as it is (`sample/threeway-guest`, `ThreewayActivity`) | yes (native and `retainhost`) | **no**: gatea's prototype container and hand-written frames; `revealsPrepared` does nothing there | 0 |
| the reference app (`reference/inventory/app-0.5`) | **no native arm**; one APK per bundle (the CI row rewrites `Main.kt` and republishes), a relay in the loop | yes | a driver for another app; no same-session comparison |
| a brand-new small guest and host | yes, if written | yes | a second driver, recorder, summary and run kit |
| **the threeway bench plus a second guest module on the core group** | **yes**: `form=native` is the existing native copy of the same screens; the new guest is the same `ThreewayScreens.kt` on the root protocol; the activity, driver, tap, recorder, summary and kit scripts are the existing ones | **yes** | small: one guest module, one host form, one app |

**Chosen: the last.** The bench already has what the comparison needs and what costs days to build: the native copy of
the screens (`ThreewayScreens.kt`, imports rewritten), a driver that taps at fixed positions and times the tap to the
drawn destination, and the kit shape of #531. It lacked the production guest. The new module `:threeway-core-guest`
takes the bench's `commonMain` and `ThreewayScreens.kt` **as they are** (a `srcDir`, no copy: one source for native,
gatea and core, so the numbers compare) and replaces only what is group-specific: the protocol factory (the root's),
the app's navigation (keliver-nav's `KeliverNavHost` with kinds, instead of the bench's `ThreewayStack`), and, on the
host, the widget system, the protocol and the **declared features** (chosen by `x=core`). Both guests are in the same
APK, so every arm is one `am start` away from the others, in one session.

What stays on the prototype group, on purpose: the B1 shell kit (`x=b1`) and A6's cached frame. They measure the guest's
composition cost, which does not depend on the group. This PR does not touch them.

## 2. The arms

One APK, two guests (the prototype's `threeway` bundle and the new `threewaycore` one) and the native copy. A launch is
`am start … --es form <native|guest> --es x <tokens> --es bench <series>`; `x=core` selects the production guest, host
protocol, widget system and declared features (`ThreewayGuest.create(core = true)`: `retainedContainer@2`, core's generated
levels, and `keliver.nav.reveal@1` only when `x` says `reveal`, because no template declares it before B4f).

| Arm | `x` | What runs | Production path it measures |
|---|---|---|---|
| `nat` | `nat,noripple` | the native copy of the screens, no Keliver | the bar |
| `ret` | `core,retainhost,noripple` | `KeliverNavHost` with `KeliverNavDefaults(CoreKeliverNavFrame)`, no kinds: the list stays composed under the detail in the host's retained container | "retained as shipped" |
| `prep` | `core,prepkind,noripple` | the same, the detail a `KeliverNavKind.simple` prepared by `KeliverNavPrepare` once the list's data is there, bound at the tap; the row's click is the guest's | prepared, no reveal |
| `rev` | `core,prepkind,reveal,noripple` | the same, each row `.revealsPrepared(DetailKind)`; the host declares `reveal@1`, so the tap is the host's reveal and the click in one task | **the real tap** |
| `natf`, `prepf`, `revf` | the same with `detailfetch` | the detail shows a header and "Loading…" at the tap and loads its item by id (`GET /item?id=N`, the fixture's fixed delay) | B-1f, B-6 |

Each at two sizes: simple (the bench's detail) and heavy (`heavy`: about 100 widgets). The series (`bench`):

| Series | What it does | Read by |
|---|---|---|
| `nav` | `--ei n` opens and backs (row `(i-1) % 5`, the header's Back), the first 3 dropped | B-1, B-2, B-1r, B-2r, B-1f, B-4, the 100 ms |
| `navprep` | "Load 20" (the core guest drops the prepared detail with the old page), the new page prepares it again, the row is tapped `--ei prepdelay` ms after the page is drawn | B-3 |
| `browse` | 24 laps of another row each, a reload every fourth lap, one last open without a back | B-9, B-10's proxy |
| `nav` with `x=…,mainlog` | the main thread's messages from the tap's UP to the frame of the first draw | the tap's frame |

What each open reports (host side, one JSON line, ms from the UP): `drawn` (tap to data drawn: the first window draw after the
destination's data is in the tree, the bench's existing definition), `firstDraw` (the first window draw after the UP: with the
reveal, the shell's), and the guest's counters, which ride on the open's `click` mark: `n_prepCalls`, `n_prepMaxMs`,
`n_prepSumMs`, `n_prepOver100` (the preparation calls since the last open, from keliver-nav's own `KeliverNavListener.prepareCall`,
against the owner's 100 ms), `n_parked`, `n_disposed`, `n_leaked`, `n_dropped` (cumulative), `n_landedInPrep` (the tap dropped a
preparation: B-3's proof that it met one). `native` and `core` arms arm the same two probes in the host (`firstDraw`, and with
`mainlog` the message window: `n_mainBusyUs`, `n_mainMaxUs`, `n_mainFrameUs` and a `"bench":"mainlog"` line naming the longest).

## 3. The run sheet

`run.sh` (on the phone, `/system/bin/sh`) runs stages; `analyse.sh` prints the table. Stages, in the order that answers the
main question first; **the first three (26 minutes) already give B-1r, B-2r, the 100 ms, B-4 and B-3**. A launch is about a minute
(15 s of start, 23 opens and backs); the estimate is not measured (no phone here), so the dry run times one.

| Stage | Arms | Launches | Minutes | Answers |
|---|---|---|---|---|
| `quick` | `nat`, `prep`, `rev` × simple, heavy | 6 × R2 = 12 | 12 | B-1, B-2, B-1r, B-2r, **the 100 ms** |
| `retain` | `ret` × simple, heavy | 4 | 4 | B-4 (back against `retainhost`) |
| `prep` | `rev` × simple, heavy × prepdelay 0, 40 | 4 × R2 = 8 | 10 | B-3 |
| `fetch` | `natf`, `prepf`, `revf` × simple, heavy | 12 | 13 | B-1f, B-6 |
| `browse` | `rev` × simple, heavy, 24 laps | 2 | 3 | B-9, B-10's proxy |
| `frame` | `rev`, `ret` × simple, heavy, `mainlog` | 4 | 4 | what the main thread did in the tap's frame |
| **default total** | | **42** | **46** | |
| `nodefn` | the `x=b1,heavy` full case of the installed APK (`LABEL=…`), once per build | 2 per build | 5 per build | the generated node functions |

With the gates between launches, the installs and the pulls (about 5 minutes), the default (46) and both `nodefn` runs (2 × 5)
come to about 65-70 minutes; **under the 80-minute ceiling**. `analyse.sh` prints, per gate, the number, the limit and MET, MISSED or
NOT MEASURED with the number of opens behind it; **a gate with no results or no opens is NOT MEASURED, never a pass**.

| Gate | Number printed | Limit |
|---|---|---|
| B-1, B-2 | `rev` open, tap to data drawn, p50 | 100, 150 ms (`LIMIT_B1`, `LIMIT_B2`) |
| B-1r, B-2r | `rev` first draw minus `nat`'s first draw, p50; and the data as B-1, B-2 | 16.7 ms (`FRAME`) |
| B-1f | `revf` minus `natf`: first draw; data drawn | 16.7 ms; 100 ms (`FETCH_DATA`, the owner's choice, recorded as such) |
| B-3 | `open-prep` minus a plain `rev` open, p50, and how many opens landed in a preparation | 0 ms (`NOISE`); NOT MEASURED if none landed |
| B-4 | `prep` and `rev` back minus `ret` back, p50 | 0 ms (`NOISE`) |
| B-6 | `prepf` minus `prep`, reported | none |
| B-9 | `n_parked` / pops over the script | 95% (`PARK`) |
| the 100 ms | the largest preparation call, every open, the first preparation included | 100 ms (`BUDGET`) |
| B-5, B-7, B-8, B-10's counts | always NOT MEASURED here, with the reason | see section 6 |

### Commands

Build (twice for `nodefn`: section 5). `R` is a checkout of this PR's head, `N` a scratch directory, `SERIAL` the phone's, which
the kit never reads, prints or stores: keep it out of saved logs (`adb -s $SERIAL` only on the Mac, and do not paste `adb devices`).

```
M2=$(cd N && pwd)/m2
./gradlew publishToMavenLocal -Dmaven.repo.local=$M2 -PkeliverVersion=0.0.0-gateb -PkeliverComposePrototype -PkeliverLegacy -DRELEASE_SIGNING_ENABLED=false
(cd sample && ./gradlew --no-daemon :host-android:assembleBenchmark -Dmaven.repo.local=$M2 -PkeliverComposePrototype)
shasum -a 256 sample/host-android/build/outputs/apk/benchmark/host-android-benchmark.apk
```

**The emulator dry run** (one stage, 6 laps, a short timeout; the emulator is charged and cool, so the gates pass):

```
adb -s EMU install -r -d R/sample/host-android/build/outputs/apk/benchmark/host-android-benchmark.apk
adb -s EMU shell mkdir -p /data/local/tmp/nf5b5
adb -s EMU push R/docs/nf5-b5/run.sh R/docs/nf5-b5/analyse.sh /data/local/tmp/nf5b5/
adb -s EMU shell '(N=6 LAUNCH_TIMEOUT=240 nohup sh /data/local/tmp/nf5b5/run.sh quick < /dev/null > /data/local/tmp/nf5b5/log.txt 2>&1 &)'
adb -s EMU shell cat /data/local/tmp/nf5b5/done.txt        # `done`
adb -s EMU shell cat /data/local/tmp/nf5b5/out/analysis.txt
```

What the dry run must show: no `FAILED` or `TIMEOUT`; every `quick` arm has opens; `rev` has `first` below `drawn` (the shell was
drawn first, so the reveal happened); `prep` and `rev` carry `prep:` calls; the `core` bundle loaded (a missing `threewaycore`
asset is an error line). Then `NOISE`-free reading of B-1r is the first number to look at.

**The session** (the A12, charged; about 70 minutes):

```
adb -s $SERIAL shell dumpsys battery
adb -s $SERIAL shell am force-stop dev.keliver.sample
adb -s $SERIAL install -r -d R/sample/host-android/build/outputs/apk/benchmark/host-android-benchmark.apk
adb -s $SERIAL shell am broadcast -a androidx.profileinstaller.action.INSTALL_PROFILE -n dev.keliver.sample/androidx.profileinstaller.ProfileInstallReceiver
adb -s $SERIAL shell cmd package compile -f -m speed-profile dev.keliver.sample
adb -s $SERIAL shell mkdir -p /data/local/tmp/nf5b5
adb -s $SERIAL push R/docs/nf5-b5/run.sh R/docs/nf5-b5/analyse.sh /data/local/tmp/nf5b5/
adb -s $SERIAL shell '(nohup sh /data/local/tmp/nf5b5/run.sh < /dev/null > /data/local/tmp/nf5b5/log.txt 2>&1 &)'
# poll: adb -s $SERIAL shell cat /data/local/tmp/nf5b5/done.txt      (`done`, or `stopped: battery …` (3) / `stopped: temperature …` (4))
# a stopped run continues with the stages that did not run: run.sh --continue <stage> ...
adb -s $SERIAL shell cat /data/local/tmp/nf5b5/out/run.log         # one DONE per launch, no TIMEOUT
adb -s $SERIAL shell cat /data/local/tmp/nf5b5/out/analysis.txt    # first the `!!` lines, then the gates
mkdir -p N/b5 && adb -s $SERIAL pull /data/local/tmp/nf5b5/out N/b5/ && adb -s $SERIAL shell rm -rf /data/local/tmp/nf5b5
```

The profile install and `cmd package compile` are the B1 kit's steps (`docs/nf5-b1/README.md`, "Steps"); they act on `dev.keliver.sample`
only. Nothing in the kit changes a phone setting: it reads `dumpsys battery` and `dumpsys thermalservice`, and calls `am` for
`dev.keliver.sample` and `input keyevent KEYCODE_WAKEUP`.

**Gates and data hygiene.** Before every launch: the battery is at 30% or more, or a charger powers the phone, else the run
stops (exit 3, `done.txt` says why). A battery at 40.0 °C or over, or a thermal status of 2 or more, waits in 30-second steps
(`COOL` lines in `run.log`, 20 at most), then stops (exit 4). A run never mixes with an earlier one: an existing `out/` is moved to
`out-<date of its newest file>/`, never deleted; `--continue` adds stages to the same `out/`, and a stage file that already exists is
kept as `<stage>.txt.before-<time>`, never appended to. `analyse.sh` reads only the stage files, and says so loudly (`!!`) when
their start lines carry different days.

## 4. What the lines are

`run.sh` writes `{"b5":"start","stage":…,"arm":…,"size":…,"bench":…,"launch":k,"extras":…,"date":…}` before each launch, then the
lines the app appended to its results file during it (`"form"` lines and errors). `analyse.sh` attributes a line to the last start
line above it. A launch that does not end in `"done":true` within `LAUNCH_TIMEOUT` (600 s) is closed with a `"b5":"timeout"` line.

## 5. The generated node functions (#558)

One arm: the same heavy shell composed in one go, built by main's generator and by `feat/generator-direct-stubs`'s. **The kit
cannot carry two bundles in one APK**: the node functions are in the guest's compose library (`keliver-compose-gatea-compose`,
`-core-compose`), one version per build. It is two installs of the same sample, one session:

```
R-main:   this PR's head                       (publish + assemble as above, its own M2)
R-558:    a scratch worktree of this PR's head with `git merge --no-commit origin/feat/generator-direct-stubs`
          (regenerate first, in a Gradle call of its own: generateComposeApi*; then the same two commands, another M2)
LABEL=main          run.sh --continue nodefn     # with R-main's APK installed (the default session's)
LABEL=direct-stubs  run.sh --continue nodefn     # after `adb install -r -d` of R-558's APK
```

`nodefn` is the sample's `x=b1,heavy` kit, its `full` case in one go (the number SPEED.md's A12 confirmation used), 2 launches of 20
compositions each; `analyse.sh` prints both builds' median and the ratio against SPEED.md's expected -8% for the heavy shell. The
two installs are also the reason `nodefn` is not in the default stage list.

## 6. What cannot be measured here, and why

| What | Why |
|---|---|
| **B-5** the generated inertness tests | a JVM test (`keliver-nav-testing`), not a phone measurement |
| **B-7** the iOS simulator's ordering | the bench host is Android-only; the iOS leg is B4g's (`ios-host.yml`) |
| **B-8** layout shift (I4b) | needs node bounds in the reveal's frame and in the data's frame; no probe in the kit (costed below) |
| **B-10** the reveal outcomes | `revealDeclined/Skipped/Timeout`, `cancelTimeout` are B4f's telemetry, not in this stack. The kit prints a proxy (opens where the shell was drawn before the data) and says NOT MEASURED |
| the frame **presented**, not only drawn | `onDraw` fires at the frame's start; the presented frame needs a Perfetto trace (R0's method). B-1r's number is draw to draw |
| the idle policy | the bench host does not declare `keliver.hostSignals@1` or wire `KeliverHostSignals`, so the preparation gate is the default (at once, when the list's data is there), not `KeliverNavIdle` |
| back through `revealBack()` and the held system back | B4d (#556) is not in this stack: `back` here is the header's Back, a guest click, on the same terms for every arm |
| the varied detail (`x=…,varied`), memory, battery, scroll-jank rows | the guest reads `varied`, but no arm and no stage runs it; the "Regressions to watch" rows are other kits' |
| the numbers themselves | **nothing here has run on a phone or an emulator**; the minutes are estimates |

## 7. What an app author writes that Compose does not have (the owner's main goal)

Nothing in the sample's screens: `ThreewayScreens.kt` is ordinary Compose and compiles unchanged as native code. What the production
guest adds is each opt-in, per screen:

- **a kind declaration** (`KeliverNavKind.simple`, top level), `KeliverNavKinds(kind)` on the host, `KeliverNavPrepare(nav, kind)` on the
  screen that opens it, `kind.Destination(route)` for the inline path (B2);
- **`LocalKeliverNavDefaults provides KeliverNavDefaults(hostFrame = CoreKeliverNavFrame)`** to have the retained container (the `ret` arm);
- **`Modifier.revealsPrepared(kind)` on a row** that opens a declared kind: opt-in per row, absent means no reveal (B4c);
- **a `KeliverNavListener`** only to count (the bench's counters; production needs none).

No new Compose-looking API is invented by the kit; the bench-only code is `FetchedDetailScreen` and the `detailFetch` flag (a
screen that loads after the tap, in the shared screens file), the `Item.serializer()` request in the core guest, and the host's probes.

## 8. What is left, costed (agent-days)

| Item | Cost |
|---|---|
| the emulator dry run, fixing what it finds in `CoreThreewayApp`, the host form and the kit | 0.5 (maintainer + agent) |
| the A12 session, reading the table, the dated results section | 0.5 |
| B-8: node bounds probe (`LayoutCoordinates` of the first-viewport nodes in the reveal's and the data's frames, host side) | 0.75 |
| the presented frame (FrameMetrics or a Perfetto step beside `quick`) for B-1r's "frame presented" | 0.5 |
| the idle arm (`hostSignals@1` and `KeliverHostSignals` in the bench host, `KeliverNavIdle` in the core guest) | 0.5 |
| B-10 counts once B4f merges (a listener seam into `revealEffectSink`, or B4f's telemetry) | 0.25 |
| back through `revealBack()` and a held system back (after #556) | 0.25 |
| the `varied` arm and the "Regressions to watch" rows (PSS, CPU per minute of browsing, F3 flings) on the core guest | 1 |
| the iOS bench for B-7 | 1.5 (B4g's ground) |
EOF
tail -3 docs/nf5-b5/README.md | head -2