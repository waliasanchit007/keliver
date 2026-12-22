# NF5 B5: the A12 kit for the production reveal

Status: draft (2026-12-22, after the review round of the kit's first cut). Sections 1 and 2 say where the arms live and what they
are; the run sheet is section 3. **Nothing here has run on a phone or an emulator**: the minutes are estimates, and the device-free
check (`scripts/keliver-nf5-b5-kit-check.sh`) proves the kit's logic, not a measurement.

**The rule the kit follows:** no number is printed as MET or MISSED unless the row proves that its opens are what the gate asks
about. Everything else is printed with its own name, counted, and (when a row cannot be read) NOT MEASURED with the reason.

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
composition cost, which does not depend on the group.

## 2. The arms

One APK, two guests (the prototype's `threeway` bundle and the new `threewaycore` one) and the native copy. A launch is
`am start … --es form <native|guest> --es x <tokens> --es bench <series>`; `x=core` selects the production guest, host
protocol, widget system and declared features (`ThreewayGuest.create(core = true)`: `retainedContainer@2`, core's generated
levels, `keliver.nav.reveal@1` only when `x` says `reveal`, and `keliver.hostSignals@1` only when `x` says `idle`).

**Fresh and parked opens are different arms.** keliver-nav PARKS a popped detail (`KindController.afterRemove`) and the next tap binds
that parked entry. In an arm that only backs and opens again, open 1 is a fresh preparation and opens 2..N are parked rebinds: that is
not "tap a prepared first open". So the gates are read on **fresh** arms (`fresh`: after each back the popped entry is discarded and
`KeliverNavPrepare` is composed anew, so every open binds a new preparation; the next tap waits `--ei backpause 1500` ms for it), and the
parked rebinds are reported beside them under their own name (`rev` and `prep` in stages `back` and `browse`).

| Arm | `x` | What runs | Production path it measures |
|---|---|---|---|
| `nat` | `nat,noripple` | the native copy of the screens, no Keliver | the bar |
| `ret` | `core,retainhost,noripple` | `KeliverNavHost` with `KeliverNavDefaults(CoreKeliverNavFrame)`, no kinds: the list stays composed under the detail in the host's retained container | "retained as shipped" |
| `fprep` | `core,prepkind,fresh,noripple` | the detail a `KeliverNavKind.simple` prepared by `KeliverNavPrepare`, discarded and prepared again after each back; the row's click is the guest's | a fresh preparation, no reveal |
| `frev` | `core,prepkind,reveal,fresh,noripple` | the same, each row `.revealsPrepared(DetailKind)`; the host declares `reveal@1`, so the tap is the host's reveal and the click in one task | **the real tap, a fresh preparation** (B-1, B-2, B-1r, B-2r) |
| `prep`, `rev` | `core,prepkind[,reveal],noripple` | as `fprep`, `frev` without `fresh`: the opens after the first are PARKED rebinds | the parked rebinds (reported, B-4's arms, B-9) |
| `revi` | `core,prepkind,reveal,idle,noripple` | `rev` with `KeliverNavIdle(ready = { page != null })` as the preparation gate; the host declares `keliver.hostSignals@1` and feeds the app in front (the touch is seen by `TreehouseContent` itself) | **production's gate** (B-3's production row) |
| `natf`, `fprepf`, `frevf` | `nat`/`fprep`/`frev` with `detailfetch` | the detail shows a header and "Loading…" at the tap and loads its item by id (`GET /item?id=N`, the fixture's fixed delay) | B-1f, B-6 |

Each at two sizes: simple (the bench's detail) and heavy (`heavy`: about 100 widgets). The series (`bench`):

| Series | What it does | Read by |
|---|---|---|
| `nav` | `--ei n` opens and backs (row `(i-1) % 5`, the header's Back), the first 3 dropped | B-1, B-2, B-1r, B-2r, B-1f, the 100 ms |
| `sysback` | the same, the back is **the system back key** through the host's back dispatcher (`onBackPressedDispatcher.onBackPressed()`) | B-4 |
| `navprep` | "Load 20" (the core guest drops the prepared detail with the old page), the new page prepares it again, the row is tapped `--ei prepdelay` ms after the page is drawn | B-3 |
| `browse` | 24 laps of another row each, a reload every fourth lap, one last open without a back | B-9, B-10 |
| `nav` with `x=…,mainlog` | the main thread's messages from the tap's UP to the frame of the first draw | the tap's frame |

## 3. The run sheet

`run.sh` (on the phone, `/system/bin/sh`) runs stages; `analyse.sh` prints the table. **Interleaved:** a stage is R rounds, a round is ONE
launch of every unit (an arm at a size), and the order of the units is rotated by one from round to round, so no arm always runs first or
at the same heat. A launch is one process; its medians are one observation, and the spread between launches is what the verdicts use.

| Stage | Units (arm × size) | R | Launches | Minutes | Answers |
|---|---|---|---|---|---|
| `quick` | `nat`, `fprep`, `frev` × simple, heavy | 5 | 30 | 37 | B-1, B-2, B-1r, B-2r, the 100 ms (**the first 30 launches**) |
| `back` | `ret`, `prep`, `rev` × simple, heavy, `sysback`, N=12 | 3 | 18 | 13 | B-4, and the parked rebinds' open times |
| `prep` | `ret`, `rev` (no gate, tap at 0 ms), `revi` (tap at 300 and 340 ms) × simple, heavy, N=12 | 2 | 16 | 16 | B-3 |
| `fetch` | `natf`, `fprepf`, `frevf` × simple, heavy, N=12 | 2 | 12 | 11 | B-1f, B-6 |
| `browse` | `rev` × simple, heavy, 24 laps | 1 | 2 | 3 | B-9, B-10 |
| **default total** | | | **78** (at most 80) | **80** | |
| `frame` | `rev`, `ret` × simple, heavy, `x=mainlog` | 1 | 4 | 5 | the main thread in the tap's frame (NOT in the default: 82 launches) |
| `nodefn` | the `x=b1,heavy` full case of the installed APK (`LABEL=main`, `direct-stubs`, `main2`) | 2 per APK | 6 | 15 | the generated node functions |

With the gates between launches, the installs, the profile steps and the pulls (about 8 minutes) the default is about **90 minutes**, `nodefn`
(three APKs) 15 more. A launch is estimated at 1 to 1.3 minutes (15 s of start, N opens and backs, the fresh arms' 1.5 s back pause);
the estimate is not measured (no phone here), so the dry run times one.

**Launches each gate needs.** `analyse.sh` computes it from the spread it sees: when a row is NOT DISTINGUISHABLE it prints the launches per
arm that would settle it (the Student interval of the launch medians against the margin to the limit, up to 40) and the cost,
`(needed − now) × arms × 1.25 min`. What the plan gives each gate: B-1/B-2/B-1r/B-2r/the 100 ms: 5 launches per arm and size (30 launches);
B-4: 3 per arm; B-3: 2 per row; B-1f: 2 per arm. The default is at 78 of 80 launches, so any extension replaces a stage: the order to cut
is `browse`, `fetch`, `prep`, `back`; `quick` is never cut.

### What the table says (the words)

`analyse.sh` puts every open in one word, from what the guest said at the tap (`n_atTap`: 0 nothing, 1 half prepared, 2 complete, 3 parked;
`n_tooSlow`) and what the container reported (`n_hLive` and the rest, the host's tally of `LocalRevealReports`, the same counts as the
production host's `KeliverRevealCounts`):

| Word | Means |
|---|---|
| `revealed` | complete at the tap and the container reported a live reveal |
| `prepared` | complete at the tap, the arm has no reveal |
| `prepared-noreveal` | complete at the tap but the container did not reveal (declined, skipped, timeout) |
| `parked` | the entry had been popped and kept: a rebind, not a fresh preparation |
| `landed` | the tap came while the preparation was half done: the open was composed inline |
| `inline-none` | nothing was prepared (also: "inline because nothing was prepared") |
| `inline-tooslow` | nothing usable was prepared and the production rule had marked the kind too slow |
| `plain` | an arm with no kinds, a back, a reload |

A row takes only **its own** word (`fprep`: prepared; `frev`, `frevf`, `revi`: revealed; `rev`, `prep`: parked; B-3: landed); the others are
counted per arm in the `OPENS` lines and never mixed in; an arm with fewer than half its opens of the row's word is NOT MEASURED, with the
mix. **The heavy kind may be marked too slow by the production rule** (one call over twice the limit, 200 ms; B1 measured 260 to 272 ms on
the A12): the output then has a `TOOSLOW` line: in how many launches, at which open, the call's milliseconds, how many opens were inline since,
and what a user gets then (an ordinary inline open for the rest of the session, no reveal). That is an answer, not a fault of the kit, and
B-2 and B-2r are then NOT MEASURED with the reason.

| Gate | Number printed | Limit |
|---|---|---|
| B-1, B-2 | `frev` revealed opens, tap to data drawn, **frame end** (the message after the draw's), median of launch medians | 100, 150 ms (`LIMIT_B1`, `LIMIT_B2`); beside it: native, `fprep`, and the PARKED rebinds under their own name |
| B-1r, B-2r | `frev` first draw end minus `nat`'s, ms and **in frames** (the display's rate is read from the run); "draw end, **not presented**" | 16.7 ms (`FRAME`); a limit on the frame grid: one frame late passes, one frame + 1 ms does not |
| B-1f | `frevf` minus `natf`: first draw end; data drawn end | 16.7 ms; 100 ms (`FETCH_DATA`, the owner's choice, recorded as such) |
| B-3 | **landed** opens only (`n_atTap` 1), minus the same steps without preparation (`ret`, navprep); the wait (click minus tap) beside it. **Production row** `revi` (idle gate + host signals; judged) and **no gate** `rev` (reported, not judged) | 0 ms (`NOISE`); NOT MEASURED when no tap landed, with the mix |
| B-4 | `prep` and `rev` back minus `ret` back, **through the system back key** | 0 ms (`NOISE`) |
| B-6 | `fprepf` minus `fprep`, fresh prepared opens, reported | none |
| B-9 | `n_parked` / pops over the script | 95% (`PARK`) |
| B-10 | the container's own counts over the script: live, declined, timeouts, skipped notPrepared | no `revealTimeout`, no `cancelTimeout`, no decline (the script opens one kind); notPrepared reported |
| the 100 ms | **call + emit**: the longest guest frame (`sendFrame`'s wall time, which holds the call and the batch it sends) between a back and the next tap, p90 per launch, tenths of a ms, the verdict MET only if every launch is within; the call alone (listener, whole ms, truncated: a lower bound); the number of calls and frames; **the first cold call after launch** and **each heavy window** on lines of their own | 100 ms (`BUDGET`) |
| B-5, B-7, B-8 | always NOT MEASURED here, with the reason | see section 6 |

**Verdicts and spread.** Every number is the median of the per-launch medians. MET or MISSED is printed only when the limit lies outside the
t-interval of the launch medians (for a difference of two arms: of the difference); otherwise NOT DISTINGUISHABLE, with what would settle it.
One launch has no spread and never gives a verdict.

### Commands

Build (twice for `nodefn`: section 5). `R` is a checkout of this PR's head, `N` a scratch directory, `SERIAL` the phone's, which
the kit never reads, prints or stores: keep it out of saved logs (`adb -s $SERIAL` only on the Mac, and do not paste `adb devices`).

```
M2=$(cd N && pwd)/m2
./gradlew publishToMavenLocal -Dmaven.repo.local=$M2 -PkeliverVersion=0.0.0-gateb -PkeliverComposePrototype -PkeliverLegacy -DRELEASE_SIGNING_ENABLED=false
(cd sample && ./gradlew --no-daemon :host-android:assembleBenchmark -Dmaven.repo.local=$M2 -PkeliverComposePrototype)
shasum -a 256 sample/host-android/build/outputs/apk/benchmark/host-android-benchmark.apk
```

**The emulator dry run** (one round of `quick`, `back` and `prep`: 6 + 6 + 8 = 20 launches, about 20 minutes; the emulator is charged and
cool, so the gates pass; `R_*=1` is one round, `N=6` six laps for `quick`, the other stages keep their own N):

```
adb -s EMU install -r -d R/sample/host-android/build/outputs/apk/benchmark/host-android-benchmark.apk
adb -s EMU shell am broadcast -a androidx.profileinstaller.action.INSTALL_PROFILE -n dev.keliver.sample/androidx.profileinstaller.ProfileInstallReceiver
adb -s EMU shell cmd package compile -f -m speed-profile dev.keliver.sample
adb -s EMU shell mkdir -p /data/local/tmp/nf5b5
adb -s EMU push R/docs/nf5-b5/run.sh R/docs/nf5-b5/analyse.sh /data/local/tmp/nf5b5/
adb -s EMU shell '(N=6 R_QUICK=1 R_BACK=1 R_PREP=1 R_FETCH=1 LAUNCH_TIMEOUT=240 nohup sh /data/local/tmp/nf5b5/run.sh quick back prep < /dev/null > /data/local/tmp/nf5b5/log.txt 2>&1 &)'
adb -s EMU shell cat /data/local/tmp/nf5b5/done.txt        # `done`
adb -s EMU shell cat /data/local/tmp/nf5b5/out/analysis.txt
```

What the dry run must show: no `FAILED` or `TIMEOUT`; the `OPENS` lines have the words they should (`frev` **revealed**, `fprep` **prepared**,
`rev` **parked**, `revi` **landed** or at least not all `inline-none`); `n_hz10` is read (the `-- display … Hz` line); `drawnEnd` exists (B-1
is a number or NOT DISTINGUISHABLE, not "the host reported no drawnEnd"); the `COMPILE` line shows what was compiled; the `threewaycore` bundle
loaded (a missing asset is an error line). A mixed or empty `OPENS` line is the first thing to fix, before any number is read.

**The session** (the A12, charged; about 90 minutes plus the `nodefn` installs):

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
adb -s $SERIAL shell cat /data/local/tmp/nf5b5/out/run.log         # one DONE per launch, no TIMEOUT; the COMPILE line
adb -s $SERIAL shell cat /data/local/tmp/nf5b5/out/analysis.txt    # first the `!!` lines, then the gates
mkdir -p N/b5 && adb -s $SERIAL pull /data/local/tmp/nf5b5/out N/b5/ && adb -s $SERIAL shell rm -rf /data/local/tmp/nf5b5
```

The profile install and `cmd package compile` are the B1 kit's steps (`docs/nf5-b1/README.md`, "Steps"); they act on `dev.keliver.sample`
only, and run from the Mac (the kit's own scripts call neither). **No app class is in the baseline profile**, so the native copy and the core
renderers start JIT-only whatever the compile state; `run.sh` records what the package manager reports (`dumpsys package`, read only) as a
`COMPILE` line and `analyse.sh` prints it, so the reading says what was compiled. Nothing in the kit changes a phone setting: it reads
`dumpsys battery`, `dumpsys thermalservice` and `dumpsys package`, and calls `am` for `dev.keliver.sample` and `input keyevent KEYCODE_WAKEUP`.
**At the end the app's results file (`/sdcard/Android/data/dev.keliver.sample/files/threeway-results.txt`) is removed** (out/ holds its
lines) and the `rm -rf` above removes the kit's directory.

**Gates and data hygiene.** Before every launch: the battery is at 30% or more, or a charger powers the phone, else the run
stops (exit 3, `done.txt` says why). A battery at 40.0 °C or over, or a thermal status of 2 or more, waits in 30-second steps
(`COOL` lines in `run.log`, 20 at most), then stops (exit 4). A run never mixes with an earlier one: an existing `out/` is moved to
`out-<date of its newest file>/`, never deleted; `--continue` adds stages to the same `out/`, and a stage file that already exists is
kept as `<stage>.txt.before-<time>`, never appended to. `analyse.sh` reads only the stage files, and says so loudly (`!!`) when
their start lines carry different days.

## 4. What the lines are

`run.sh` writes `{"b5":"start","stage":…,"arm":…,"size":…,"bench":…,"launch":k,"extras":…,"date":…}` before each launch (`launch` is the
round), then the lines the app appended to its results file during it (`"form"` lines and errors). `analyse.sh` attributes a line to the last
start line above it; each start line is one launch. A launch that does not end in `"done":true` within `LAUNCH_TIMEOUT` (600 s) is closed
with a `"b5":"timeout"` line.

What each open reports (host side, one JSON line, ms from the UP unless `n_`): `drawn` (the first window draw after the destination's data is in
the tree: the draw's START), **`drawnEnd`** (the end of that frame's main-thread work, the message after the draw's: the gates' "frame end"; not
the frame presented, which needs a trace), `firstDraw` and **`firstDrawEnd`** (the same for the first draw after the UP; with the reveal, the
shell's), `click` (the guest's click, so the wait of a tap that landed), `n_hz10` (the display rate in tenths of Hz). **The guest's state at
the tap** (from keliver-nav's own `KeliverNavListener`): `n_atTap` (0 nothing, 1 half prepared, 2 complete, 3 parked), `n_tooSlow` and
`n_tooSlowMs` (calls over twice the limit, the last one's ms), `n_prepCalls`, `n_prepMaxMs`, `n_prepSumMs`, `n_prepOver100` (the calls since the
last open, in whole milliseconds), `n_parked`, `n_disposed`, `n_leaked`, `n_dropped` (cumulative), `n_landedInPrep`. **What the container
reported** (the host's tally of `LocalRevealReports`, read 150 ms after the data is drawn, since the report comes in the frame that ends the
reveal): `n_hLive`, `n_hDeclined`, `n_hSkipped`, `n_hNotPrepared`, `n_hTimeout`, `n_hLiveMs`. **The guest's frames** (the host's side of Zipline,
`sendFrame` wall time, which holds the compose, the preparation call and the batch it sends: B1's call + emit): `n_pfFrames`, `n_pfMaxUs`
(microseconds), `n_pfOver100`, `n_pfOver200`, over the window from the last back's or reload's result to this tap (the first open's window
holds everything since launch, the list's load included). With `mainlog`: `n_mainBusyUs`, `n_mainMaxUs`, `n_mainFrameUs`, and a
`"bench":"mainlog"` line naming the longest message. `scripts/keliver-nf5-b5-kit-check.sh` fails if analyse.sh reads a field no source writes.

## 5. The generated node functions (#558)

One arm: the same heavy shell composed in one go, built by main's generator and by `feat/generator-direct-stubs`'s. **The kit
cannot carry two bundles in one APK**: the node functions are in the guest's compose library (`keliver-compose-gatea-compose`,
`-core-compose`), one version per build. It is three installs of the same sample, one session, **each with the profile installed and compiled
the same way** (main runs first and last, so the session's drift shows):

```
R-main:   this PR's head                       (publish + assemble as above, its own M2)
R-558:    a scratch worktree of this PR's head with `git merge --no-commit origin/feat/generator-direct-stubs`
          (regenerate first, in a Gradle call of its own: generateComposeApi*; then the same two commands, another M2)
(install R-main's APK, the profile, `cmd package compile -f -m speed-profile`)  LABEL=main          run.sh --continue nodefn
(install R-558's APK, the profile, compile)                                     LABEL=direct-stubs  run.sh --continue nodefn
(install R-main's APK again, the profile, compile)                              LABEL=main2         run.sh --continue nodefn
```

`nodefn` is the sample's `x=b1,heavy` kit, its `full` case in one go (the number SPEED.md's A12 confirmation used), 2 launches of 20
compositions each; `analyse.sh` pools the `main*` launches as the baseline, prints `main`'s drift between its two installs, and gives a
verdict (FASTER, SLOWER, NOT DISTINGUISHABLE) only when the difference is outside the interval; the ratio is printed against SPEED.md's expected -8%
for the heavy shell. The three installs are the reason `nodefn` is not in the default stage list.

## 6. What cannot be measured here, and why

| What | Why |
|---|---|
| **B-5** the generated inertness tests | a JVM test (`keliver-nav-testing`), not a phone measurement |
| **B-7** the iOS simulator's ordering | the bench host is Android-only; the iOS leg is B4g's (`ios-host.yml`) |
| **B-8** layout shift (I4b) | needs node bounds in the reveal's frame and in the data's frame; no probe in the kit (costed below) |
| the frame **presented**, not only drawn | `onDraw` and its frame message end are not the presented frame; a Perfetto trace (R0's method) is. B-1r's number is "draw end, not presented" |
| **a fling under the shell** | DESIGN.md (B4) says B5 measures a list still flinging under the reveal's shell. It needs a fling driver (a synthetic swipe with velocity, then the tap), a frame-time reading over the reveal's frames and a long list: 0.75 day, over the 0.25 the review allows, so it is listed here, not built |
| the varied detail (`x=…,varied`), memory, battery, scroll-jank rows | the guest reads `varied`, but no arm and no stage runs it; the "Regressions to watch" rows are other kits' |
| the numbers themselves | **nothing here has run on a phone or an emulator**; the minutes are estimates |

## 7. What an app author writes that Compose does not have (the owner's main goal)

Nothing in the sample's screens: `ThreewayScreens.kt` is ordinary Compose and compiles unchanged as native code. What the production
guest adds is each opt-in, per screen:

- **a kind declaration** (`KeliverNavKind.simple`, top level), `KeliverNavKinds(kind)` on the host, `KeliverNavPrepare(nav, kind)` on the
  screen that opens it, `kind.Destination(route)` for the inline path (B2);
- **`LocalKeliverNavDefaults provides KeliverNavDefaults(hostFrame = CoreKeliverNavFrame)`** to have the retained container (the `ret` arm);
- **`Modifier.revealsPrepared(kind)` on a row** that opens a declared kind: opt-in per row, absent means no reveal (B4c);
- **`controller.preparationGate = KeliverNavIdle(ready = { … })`** (the `revi` arm, one line per controller): opt-in; without it a kind is prepared
  as soon as its `KeliverNavPrepare` is composed. The host declares `keliver.hostSignals@1` in its template (no app code);
- **a `KeliverNavListener`** only to count (the bench's counters; production needs none).

The bench-only code, which an app does NOT write: the `fresh` arm's `controller.discard(kind)` after a pop and the re-keyed `KeliverNavPrepare`
(a way to force a fresh preparation for the measurement), `FetchedDetailScreen` and the `detailFetch` flag (a screen that loads after the tap,
in the shared screens file), the `Item.serializer()` request in the core guest, and the host's probes and tallies. No new Compose-looking
API is invented by the kit, and no public API changed (`apiCheck` is unchanged).

## 8. What is left, costed (agent-days)

| Item | Cost |
|---|---|
| the emulator dry run, fixing what it finds in `CoreThreewayApp`, the host form and the kit | 0.5 (maintainer + agent) |
| the A12 session, reading the table, the dated results section | 0.5 |
| a fling under the shell (section 6) | 0.75 |
| B-8: node bounds probe (`LayoutCoordinates` of the first-viewport nodes in the reveal's and the data's frames, host side) | 0.75 |
| the presented frame (FrameMetrics or a Perfetto step beside `quick`) for B-1r's "frame presented" | 0.5 |
| the `varied` arm and the "Regressions to watch" rows (PSS, CPU per minute of browsing) on the core guest | 1 |
| the iOS bench for B-7 | 1.5 (B4g's ground) |
| an `n_` field for the guest's call in microseconds (a keliver-nav listener overload with nanoseconds, an API change) so the call alone is not truncated | 0.25 |

Done in this review round, not left: the fresh arm, per-open evidence from #560's counts and the listener, the idle arm for B-3, B-10 from the
container's counts, back through the system back key, frame-end draws, the 100 ms as call + emit, interleaved rounds with spread verdicts,
`nodefn` main/stubs/main, the compile state, and the results file's removal.
