# NF5 B5: the A12 kit for the production reveal

Status: draft (2026-12-22, after the emulator dry run of the kit's second cut and the fixes of its faults, section 4a). Sections 1 and 2 say
where the arms live and what they are; the run sheet is section 3. **The kit has run once, on the emulator (60 Hz, one round, N=6), and
that run found the faults of section 4a; the fixes have not run on a device yet**: the minutes are estimates, and the device-free check
(`scripts/keliver-nf5-b5-kit-check.sh`) proves the kit's logic and replays the dry run's own files, it is not a measurement.

**The rule the kit follows:** no number is printed as MET or MISSED unless the row proves that its opens are what the gate asks
about. Everything else is printed with its own name, counted, and (when a row cannot be read) NOT MEASURED with the reason.

## 1. Where the arms live (step 1, decided before code)

The kit must measure the PRODUCTION container: keliver-nav's kinds on the core group's root protocol, the retained
container of `keliver-compose-core-composeui`, and the real tap (`Modifier.revealsPrepared`, which only the core group
wires: `RevealClick.kt` is emitted for groups that list `RevealsPrepared`, and `gatea` does not). Four places were
compared:

| Place | Native, retained "as shipped" and prepared in ONE APK, same screens | Production container | Cost |
|---|---|---|---|
| the threeway bench as it was (`sample/threeway-guest`, `ThreewayActivity`) | yes (native and `retainhost`) | **no**: the then prototype group's container and hand-written frames; `revealsPrepared` did nothing there | 0 |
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

When this was written, the B1 shell kit (`x=b1`) and A6's cached frame stayed on the prototype group, on purpose: they
measure the guest's composition cost, which does not depend on the group. MS4-40 has since moved them to the core group
(S2/S3) and removed the prototype (S5); "gatea" in this document names that removed group. They still do not run in the
production container.

## 2. The arms

One APK, two guests (the bench's `threeway` bundle and the new `threewaycore` one) and the native copy. A launch is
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
| `sysretap` | an open, a system back, and **another row tapped as soon as the list is drawn** (`open-re`: no pause, the finger is down in the message after the draw and lifts after the usual hold), then an ordinary back | the quick re-tap (`RETAP`) |
| `navprep` | "Load 20" (the core guest drops the prepared detail with the old page), the new page prepares it again, and the row is tapped **from the guest's own frames, no delay guessed**: the finger goes DOWN at the start of the guest frame after the first long one (a preparation call, seen by the host at `sendFrame`), and lifts after the usual 40 ms hold; the baseline (`ret`) is aimed at the first frame by the same rule. A kind arm laps past `--ei n` until `--ei landtarget` of its opens landed in a preparation or `--ei lapcap` laps ran | B-3 |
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
| `prep` | `ret`, `revi` (the idle gate and the host's signals) × simple, heavy, N=12, tap aimed from the frames, up to 36 laps for 6 landings (the no-gate `rev` arm is NOT run: it landed 2 of 33 and 1 of 33 taps in the second dry run) | 2 | 8 | 12 | B-3 |
| `fetch` | `natf`, `fprepf`, `frevf` × simple, heavy, N=12 | 2 | 12 | 11 | B-1f, B-6 |
| `browse` | `rev` × simple, heavy, 24 laps | 1 | 2 | 3 | B-9, B-10 |
| **default total** | | | **70** (at most 80) | **76** | |
| `retap` | `ret`, `prep`, `rev` × simple, heavy, `sysretap`, N=12 | 2 | 12 | 12 | what a user gets who taps a row as soon as the back drew the list (NOT in the default) |
| `frame` | `rev`, `ret` × simple, heavy, `x=mainlog` | 1 | 4 | 5 | the main thread in the tap's frame (NOT in the default: 78 launches) |
| `nodefn` | the `x=b1,heavy` full case of the installed APK (`LABEL=main`, `direct-stubs`, `main2`) | 2 per APK | 6 | 15 | the generated node functions |

With the gates between launches, the installs, the profile steps and the pulls (about 8 minutes) the default is about **90 minutes**
(the `prep` stage is the one whose launches vary: an arm that does not land goes on to its lap cap, at most about 2 minutes), `nodefn`
(three APKs) 15 more. A launch is estimated at 1 to 1.3 minutes (15 s of start, N opens and backs, the fresh arms' 1.5 s back pause);
the estimate is not measured (no phone here), so the dry run times one.

**Launches each gate needs.** `analyse.sh` computes it from the spread it sees: when a row is NOT DISTINGUISHABLE it prints the launches per
arm that would settle it (the Student interval of the launch medians against the margin to the limit, up to 40) and the cost,
`(needed − now) × arms × 1.25 min`. What the plan gives each gate: B-1/B-2/B-1r/B-2r/the 100 ms: 5 launches per arm and size (30 launches);
B-4: 3 per arm; B-3: 2 per row; B-1f: 2 per arm. The default is at 74 of 80 launches, so any extension replaces a stage: the order to cut
is `browse`, `fetch`, `prep`, `back`; `quick` is never cut.

### What the table says (the words)

`analyse.sh` puts every open in one word, from what the guest said at the click (`n_atTap`: 0 nothing, 1 half prepared, 2 complete, 3 parked;
`n_tooSlow`), what the container reported (`n_hLive` and the rest, the host's tally of `LocalRevealReports`, the same counts as the
production host's `KeliverRevealCounts`) and what the host saw of the finger (`n_landed`, section 4):

| Word | Means |
|---|---|
| `revealed` | complete at the tap and the container reported a live reveal |
| `prepared` | complete at the tap, the arm has no reveal |
| `prepared-noreveal` | complete at the tap but the container did not reveal (declined, timeout) and the host saw no landing |
| `parked` | the entry had been popped and kept: a rebind, not a fresh preparation |
| `landed` | **the finger met a preparation** (`n_landed` 1: a guest frame holding a preparation call was in flight at the DOWN or the UP, or the container skipped the reveal with `notPrepared` over an entry that existed at the click, or the entry was half done at the click). The guest handles the click AFTER its call, so it can read the entry complete (`n_atTap` 2) while the container, whose last batch had not been applied, did not reveal: that was the dry run's "prepared-noreveal 2 of 9" (section 4a) |
| `inline-none` | nothing was prepared (also: "inline because nothing was prepared") |
| `inline-tooslow` | nothing usable was prepared and the production rule had **marked** the kind too slow (`n_tooSlowMarked`; a build that does not write it: inline after a slow call). A slow call that marked nothing is not this word: the `SLOW` lines count those |
| `dropped` | the entry was kept (`n_atTap` 3) and the tap did not bind it (`n_bound` 0; older builds: `n_landedInPrep` 1): the detail was composed inline. Since 2026-12-24 only a leaked park does that; the `RETAP` verdict fails on it |
| `plain` | an arm with no kinds, a back, a reload |

A row takes only **its own** word (`fprep`: prepared; `frev`, `frevf`, `revi`: revealed; `rev`, `prep`: parked; B-3: landed); the others are
counted per arm in the `OPENS` lines and never mixed in; an arm with fewer than half its opens of the row's word is NOT MEASURED, with the
mix. **The heavy kind may be marked too slow by the production rule** (two preparations in a row with a call over twice the limit, 200 ms;
430 and 500 ms on the A12): the output then has a `TOOSLOW` line: in how many launches, at which open, the call's milliseconds, how many opens were inline since,
and what a user gets then (an ordinary inline open for the rest of the session, no reveal). That is an answer, not a fault of the kit, and
B-2 and B-2r are then NOT MEASURED with the reason. A `SLOW` line lists every call over 200 ms by open, marked or not: on the A12 a simple
kind had one, always at open 11 or 12, which is the garbage collector (`docs/nf5-b2/DESIGN.md`, Q6) and marks nothing. (Since 0.5.0's
last candidate the first collection waits for 32 MiB, `docs/GUEST_PROFILE.md`, so it comes much later or not at all in these runs.)

| Gate | Number printed | Limit |
|---|---|---|
| B-1, B-2 | `frev` revealed opens, tap to data drawn, **frame end** (the message after the draw's), median of launch medians | 100, 150 ms (`LIMIT_B1`, `LIMIT_B2`); beside it: native, `fprep`, and the PARKED rebinds under their own name |
| B-1r, B-2r | `frev` **destination** first draw end minus `nat`'s, ms and **in frames** (the display's rate is read from the run); "draw end, **not presented**". The destination's first draw is the first frame in which a node of the destination is drawn (section 4), never any other draw | 16.7 ms (`FRAME`); a limit on the frame grid: one frame late passes, one frame + 1 ms does not |
| B-1f | `frevf` minus `natf`: destination first draw end; data drawn end | 16.7 ms; 100 ms (`FETCH_DATA`, the owner's choice, recorded as such) |
| B-3 | **landed** opens only (`n_landed`: the host saw the finger meet a preparation), minus the same steps without preparation (`ret`, navprep, aimed at the first frame); how many landed, and the wait the tap saw (the guest was busy this long after the UP; click minus tap) beside it. **Production row** `revi` (idle gate + host signals; judged) and **no gate** `rev` (reported, not judged) | 0 ms (`NOISE`); NOT MEASURED when no tap landed, with the count of laps and misses |
| B-4 | `prep` and `rev` back minus `ret` back, **through the system back key**, on the backs that PARK an entry only (`n_atTapBack` 2 or 3); the others are printed beside it, never pooled | 0 ms (`NOISE`) |
| `AFTER` | the work a back moved out of its own frame: the longest guest frame after the back's own, their sum, and when the last long one ends; `ret` beside it | none (reported) |
| `RETAP` | the quick re-tap's data drawn, minus `ret`'s quick re-tap; how many taps bound the kept entry and how many dropped it, with the ms of each and of an ordinary later tap; how long the tap waited for the guest | none (reported) |
| `RETAP … the kept entry was bound on` | re-taps of **every** lap (warm-up included) and opens after the warm-up that bound the entry the guest had, of all of them | **all of them**: one fewer is MISSED, with a `!! RETAP` line |
| B-6 | `fprepf` minus `fprep`, fresh prepared opens, reported | none |
| B-9 | `n_parked` / pops over the script | 95% (`PARK`) |
| B-10 | the container's own counts over the script: live, declined, timeouts, skipped notPrepared | no `revealTimeout`, no `cancelTimeout`, no decline (the script opens one kind); notPrepared reported |
| the 100 ms | **call + emit**: the duration of **the guest frame that held each preparation call** (`sendFrame`'s time, which holds the call, the compose around it and the batch it sends), found in the host's frame log by WHEN the call ran (the listener's wall-clock end), the largest of an open's calls, p90 per launch, tenths of a ms, MET only if every launch has calls found and is within; the call alone (listener, whole ms, truncated: a lower bound); the number of calls, how many found a frame, and the window frames; **the first cold call after launch** and **each heavy window** on lines of their own. A call with no frame, or a frame shorter than its call, is a KIT FAULT; zero or missing is never MET | 100 ms (`BUDGET`) |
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

**The emulator dry run** (one round of every stage, `agents/kit-dryrun.sh quick back prep fetch browse frame`: 6 + 6 + 6 + 6 + 2 + 4 = 30 launches,
about 35 minutes; the emulator is charged and cool, so the gates pass; `R_*=1` is one round, `N=6` six laps for `quick`, the other stages keep
their own N). The first dry run (`quick`, `back`, `prep`, `fetch`: 6 + 6 + 8 + 6 = 26 launches) took 15 minutes (22:43 to 22:58); the
estimate above is that, plus `browse` and `frame` and the prep stage's laps to its landing target. The commands the script runs:

```
adb -s EMU install -r -d R/sample/host-android/build/outputs/apk/benchmark/host-android-benchmark.apk
adb -s EMU shell am broadcast -a androidx.profileinstaller.action.INSTALL_PROFILE -n dev.keliver.sample/androidx.profileinstaller.ProfileInstallReceiver
adb -s EMU shell cmd package compile -f -m speed-profile dev.keliver.sample
adb -s EMU shell mkdir -p /data/local/tmp/nf5b5
adb -s EMU push R/docs/nf5-b5/run.sh R/docs/nf5-b5/analyse.sh /data/local/tmp/nf5b5/
adb -s EMU shell '(N=6 R_QUICK=1 R_BACK=1 R_PREP=1 R_FETCH=1 LAUNCH_TIMEOUT=240 nohup sh /data/local/tmp/nf5b5/run.sh quick back prep fetch browse frame < /dev/null > /data/local/tmp/nf5b5/log.txt 2>&1 &)'
adb -s EMU shell cat /data/local/tmp/nf5b5/done.txt        # `done`
adb -s EMU shell cat /data/local/tmp/nf5b5/out/analysis.txt
```

What the dry run must show: no `FAILED` or `TIMEOUT`; **no `KIT FAULT` line** (the sanity block, section 4a; any fault means no verdicts and
the run is read for the fault, not for the numbers); the `OPENS` lines have the words they should (`frev` **revealed**, `fprep` **prepared**,
`rev` **parked**, `revi` **revealed** and **landed**, B-3 with some opens landed); `n_hz10` is read (the `-- display … Hz` line); the
`COMPILE` line shows what was compiled; the `threewaycore` bundle loaded (a missing asset is an error line). A mixed or empty `OPENS` line is
the first thing to fix, before any number is read. The whole default (`quick back prep fetch browse frame`) runs as a dry run too, with the
same `N`, `R_*` and `LAUNCH_TIMEOUT`.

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

**A change to a back or to a bind, before and after** (#589: the order of the entries, the late tell of a park). Both APKs carry the
NEW kit (its guest no longer recomposes the app's root for its own counter, which made every arm's step slower), so "before" is this PR's
head with the older `keliver-nav`: in a scratch worktree of this PR's head, `git checkout 05be64c7b -- keliver-nav/src/commonMain` (#577's last
commit, no file added or removed since), then the two build commands above with a Maven directory of its own. Per APK: install, the profile, `cmd package compile` as in the session, then

```
adb -s $SERIAL shell '(nohup sh /data/local/tmp/nf5b5/run.sh back retap < /dev/null > /data/local/tmp/nf5b5/log.txt 2>&1 &)'
```

30 launches, about 25 minutes per APK. A second run on the same day moves the first one's `out/` to `out-<date>/`, so pull each before
the next. Read: B-4's two lines with their "backs by the open before", the `AFTER` lines (`prep` and `rev` against `ret`), the `RETAP` lines, and
the parked rebinds' time in stage `back` ("for reference" under B-1).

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

**One clock.** Every host-side time of an open is **microseconds on one monotonic clock** (`SystemClock.elapsedRealtimeNanos`, `B5Clock`),
from the tap's UP: the data's draw **`drawnUs`** (the draw's START) and **`drawnEndUs`** (the end of that frame's main-thread work, the message
after the draw's: the gates' "frame end"; not the frame presented, which needs a trace), and **`destUs`**, **`destEndUs`**: the DESTINATION's
first draw, below. Nothing of an open is read from `currentTimeMillis` any more except the guest's own marks (`click`, `composed`, ...): QuickJS
has no other clock than `Date.now()` in whole wall-clock milliseconds, so those stay milliseconds (the wait of a landed tap is also read in
microseconds on the host's clock, `n_upLeftUs`); the only place the two meet is the call-to-frame lookup, to a tolerance of 3.5 ms.

**The destination's first draw** (`destUs`, `destEndUs`; opens only, in every arm, native too): the first frame in which a **node of the
destination** is drawn, end of the frame's message. It is NOT the first draw of the window after the UP: a press highlight, a ripple or the
list's own frame is a draw too (the dry run read 4 ms for a prepared open whose data came at 53, and the same for every back). How each arm
reports it, by the same kind of probe as the data's:
- `nat`, `ret`, `fprep`, `prep`: the destination and its data are composed in the same frame; the probe is the draw of the composition that
  applied the destination's first content (the data's own draw). The relation is asserted: `nat` and `ret` within 3 ms of their data, `fprep` and `prep` within one frame.
- the core guest, any revealed arm: the destination's root carries a test tag (`Modifier.testTag("b5.dest")`, bench code in `CoreThreewayApp.kt`);
  the host's `WidgetDecorator` turns it into a probe that runs in the layout and the draw of the **shown** destination (the container does not
  lay out or draw a hidden entry: `Retained.kt`), so the shell's first frame is a hit and the prepared, hidden shell is not.
- `natf`, `fprepf`, `frevf`: the fetch detail's loading look reports `composed("shell")` like the data reports `composed("detail")`; a revealed
  shell is the decorator's.
A back and a reload have **no** destination and **no** first draw: the row has none (asserted). With `mainlog`, the main thread's window ends at the destination's first draw.

What else each open reports (host side, one JSON line, ms from the UP unless `n_` or `…Us`): `click` (the guest's click), `n_hz10` (the display
rate in tenths of Hz). **The guest's state at the click** (from keliver-nav's own `KeliverNavListener`): `n_atTap` (0 nothing, 1 half prepared, 2
complete, 3 parked), `n_tooSlow` and `n_tooSlowMs` (calls over twice the limit, the last one's ms), `n_tooSlowMarked` (how
often a kind was marked too slow for it), `n_bound` (1: the tap bound the entry that was there, 0: composed inline), `n_prepCalls`, `n_prepMaxMs`, `n_prepSumMs`,
`n_prepOver100` (the calls since the last open, in whole milliseconds), `n_pcm0..7` (each call's ms), `n_parked`, `n_disposed`, `n_leaked`,
`n_dropped` (cumulative), `n_landedInPrep`. A **back** of a kind arm carries `n_atTapBack`, the `n_atTap` of the open before
it (B-4 is judged on 2 and 3: only a back after a bound open has an entry to park). **What the guest did after a back's own frame**
(every core arm; keliver-nav tells the popped content of its park one frame late, so its shell composes when the list is already on
screen): a back with a pause is logged 100 ms before the pause ends, with every guest frame since its UP: `n_afterOwnUs` (the first, the back's
own), `n_afterFrames`, `n_afterMaxUs`, `n_afterSumUs` (the others) and `n_afterEndUs` (from the UP to the end of the last one of 8 ms or more, 0: none). **What the container reported** (the host's tally of `LocalRevealReports`, read 150 ms after the
data is drawn, since the report comes in the frame that ends the reveal): `n_hLive`, `n_hDeclined`, `n_hSkipped`, `n_hNotPrepared`, `n_hTimeout`,
`n_hLiveMs`. **The guest's frames** (the host's side of Zipline: `sendFrame` start and end in the frame log): `n_cfCalls` (the calls the
listener reported since the last open), `n_cfFound` (how many were found in a frame by when they ran), `n_cfMissing`, `n_cfBelow` (frames
shorter than their call: impossible, a KIT FAULT), `n_cfMaxUs` (the longest of those frames, microseconds: **call + emit**); and the window
`n_pfFrames`, `n_pfMaxUs`, `n_pfOver100`, `n_pfOver200`: every frame that STARTED between the data of the last back or reload being drawn
and this tap, by time (the first open's window holds everything since launch, the list's load included). **The finger** (an aimed tap):
`n_aimed`, `n_aimMissed` (no frame qualified in 3 s), `n_downInPrep`, `n_upInPrep` (the frame in flight at the DOWN / the UP held a
call), `n_upLeftUs` (the guest was still busy this long after the UP), and **`n_landed`**. With `mainlog`: `n_mainBusyUs`, `n_mainMaxUs`,
`n_mainFrameUs`, and a `"bench":"mainlog"` line naming the longest message. `scripts/keliver-nf5-b5-kit-check.sh` fails if analyse.sh reads a
field no source writes.

## 4a. The dry run and its faults (emulator, 2026-12-22, 60 Hz, `R_*=1`, N=6) and what changed

The dry run's output is in `scripts/fixtures/nf5-b5-dryrun/` (the quick stage whole, one launch of the idle arm, the first launches of
the back stage; no serial), and **the device-free check replays it**: the old output is now a `KIT FAULT`. `analyse.sh`'s sanity block asserts
on every output (a broken relation prints `KIT FAULT …` and there are no verdicts):
- every post-warm open has its data's and its destination's draw (start and end) in microseconds, the destination's end is never after its data's;
- `nat` and `ret`: the destination's first draw within 3 ms of the data's; `fprep` and `prep`: within one frame;
- no back or reload row carries a first draw or a destination;
- every preparation call found a frame; none has a frame shorter than itself (call + emit is never below the call); a missing
  or zero call + emit is never MET (the whole row is a KIT FAULT or NOT MEASURED).

| # | What the dry run showed | What it was | Fix |
|---|---|---|---|
| 1 | `fprep` (prepared, NO reveal) read a first draw of 4 ms for data at 53, and so did every back; `ret`'s read the data's time | `firstDraw` was ANY draw after the UP: a press highlight, a ripple, the list's own frame | the destination probe (above), every arm; the relations above |
| 2 | the 100 ms read MET at 0.0 ms ("call + emit 0.0", "call only" 17 and 18 ms, 24 calls reported, 8 frames) | the frame counter was reset when the back's or reload's RESULT was logged, 150 ms after its data, which was after the preparation's frames | the frames are a log with start and end; the window is by time; each call is looked up as the frame that held it; below-the-call and missing are faults |
| 3 | no tap landed in a preparation in any B-3 arm (0, 300, 340 ms) | the delays were guesses | the tap is aimed from the guest's frames; landings are counted; laps go on to a target or a cap |
| 4 | `prep revi h 300`: `prepared-noreveal 2 of 9` | **the product, correctly**: opens 11 and 12 were taps that met the end of the preparation. The guest had finished its last call (the entry read complete at the click, `n_atTap` 2, and the click ran 0 and 1 ms after the UP), but the entry's last batch was still on its way: the old bench holds the main thread for the 40 ms of the touch, so a batch sent in those 40 ms is applied after the UP, and the container found nothing prepared (`nav.revealSkipped:notPrepared`, `n_hNotPrepared` 1). It skipped the reveal and the guest bound the complete entry as an ordinary open (data drawn at 67 and 53 ms, no shell first). These are landings: the B-3 case | the word `landed` is decided by the host's evidence (`n_landed`: the container's `notPrepared` over an entry that existed, or a call in flight at the DOWN or the UP), not only by `n_atTap` 1 |
| 5 | ms from `currentTimeMillis` | the wall clock | one monotonic clock in microseconds for every host time of an open |
| 6 | a "first draw" on back rows | same as 1 | none on back and reload rows |
| 7 | see below | | |

**Other lines of the dry run, read for numbers that cannot be true** (what was checked, and what it showed): the arms table's `fEnd` on reload
rows (181 ms data, 5 ms "first draw": the same fault 1); "shell drawn before the data on 9 of 9 opens" for the PARKED arms (computed from the
old first draw: now from the destination); B-1r's negative differences (−2, −10: any-draw arithmetic); the "prep calls/open 2.0" next to
"frames in the windows 8" and "calls reported 24" (fault 2); the window of the first open of a launch (it holds the list's load: kept apart as
"the first cold call", with its own line); `n_hLiveMs` 53 to 67 ms against `drawn` 55 to 69 (consistent: data drawn 2 ms after the container went
live); "expected 120-150 with the reveal" against 66 (the expectation is the A12's, this was an emulator, so it is not a fault); the back rows'
`dEnd` 52 to 79 ms for `rev` and `prep` against `ret`'s 59 to 61 (plausible on an emulator: reported, B-4's arms); `up=` and `load=` in
`run.log` (monotonic, the load falling as the emulator settled: plausible); the launch durations (12 s native, 20 to 38 s guest: plausible
for N=6 with 1.5 s back pauses); battery, thermal and `refreshHz=60.000004` (an emulator: the gates passed as they should); the compile state
(speed-profile, `reason=cmdline`: as installed).

## 4b. The second dry run (emulator, 2026-12-23, `quick back prep fetch browse frame`) and what changed

Its files are in `scripts/fixtures/nf5-b5-dryrun-2/` (the quick stage, the fetch stage, the heavy browse launch); the device-free check replays them.

| # | What it showed | Why | Fix and test |
|---|---|---|---|
| 1 | `frev` read its first draw at 67 ms, equal to its data; `frevf` at 55 to 66 (native 7). The product was right (the film shows the shell 184 ms before the data) | the probe never ran: the host picked the destination's tagged element by its exact class name, `ExtraSemantics`, and the element the host receives is the generated `ExtraSemanticsImpl`. No decoration was ever applied, so `drawBehind` and `onGloballyPositioned` did not exist. (The other suspects are cleared by the JVM test: a Prepared entry's decoration draws and is positioned in the frame the reveal first places it, `armed` at the UP is early enough.) | the rule is a prefix (`isDestinationTag`, B5Probes.kt). JVM test `RevealDestinationProbeTest` on the real container, a Prepared entry and the tap: both hooks hit in the reveal's frame; the old exact-name rule hits nothing. `B5ProbesTest` covers the rule. Sanity relation: a REVEALED open's first draw is at least 10 ms before its data, else `KIT FAULT` (the second run's `frev` output is refused by the check) |
| 2 | back and reload rows carried a first draw (the last open's, negative) | the probe kept the last open's time when the next step was a back | `DestinationProbe.disarm()` clears it on a back or reload; the existing `back rows carry a first draw` fault refuses the old output |
| 3 | `prep rev` (no gate) landed 2 of 33 and 1 of 33 taps and cost 4 minutes | the arm has no gate, so the preparation is over before a finger lands | the arm is not run (B-3's no-gate row says NOT MEASURED, with the reason); the default is 70 launches |
| 4 | one slow call (296 ms, a busy Mac) marked the heavy kind too slow and the whole `browse` launch opened inline | the product rule at the time was one slow call (the branch `fix/nav-two-strikes` changes it to two in a row) | the `TOOSLOW` line reports after how many slow calls the launches show; B-9 and B-10 say NOT MEASURED for such a launch |

## 4c. The A12 run of #589 (2026-12-24, `retap back quick`) and what changed

Two launches of its stage `retap` are in `scripts/fixtures/nf5-b5-a12-retap/` (`dropped.txt`: #589 as it was; `bound.txt`: the keliver-nav
before it); the device-free check replays them. The numbers are in [`BIND_GAP.md`](BIND_GAP.md).

| # | What it showed | Why | Fix and test |
|---|---|---|---|
| 1 | in `retap` no tap of 18 bound the kept entry, and no ordinary open either; the table said `inline-none` and **nothing failed** | the first quick re-tap dropped the entry, in the warm-up laps (not counted), and under the default gate a dropped kind is not prepared again | the product binds it (`KindQuickRetapTest`). The kit: the `RETAP` verdict, over all laps; MISSED on `dropped.txt`, MET on `bound.txt` |
| 2 | `TOOSLOW quick fprep s … marked the kind too slow, after 1 slow call(s)`, and the same for `frev s` | the line read `n_tooSlow`, which counts slow CALLS. The kind was not marked: all its opens were prepared | `n_tooSlowMarked`; `TOOSLOW` only for a mark, `SLOW` for the calls |
| 3 | the heavy opens of `retap` said `inline-tooslow` | the same: they were inline because of fault 1, after one slow call | the same |

## 5. The generated node functions (#558)

One arm: the same heavy shell composed in one go, built by main's generator and by `feat/generator-direct-stubs`'s. **The kit
cannot carry two bundles in one APK**: the node functions are in the guest's compose library (`keliver-compose-core-compose`), one
version per build. It is three installs of the same sample, one session, **each with the profile installed and compiled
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
| **B-8** layout shift (I4b) | needs node bounds in the reveal's frame and in the data's frame; no probe in the kit (costed below). The destination probe's `onGloballyPositioned` is the place to read them |
| the frame **presented**, not only drawn | `onDraw` and its frame message end are not the presented frame; a Perfetto trace (R0's method) is. B-1r's number is "draw end, not presented" |
| **a fling under the shell** | DESIGN.md (B4) says B5 measures a list still flinging under the reveal's shell. It needs a fling driver (a synthetic swipe with velocity, then the tap), a frame-time reading over the reveal's frames and a long list: 0.75 day, over the 0.25 the review allows, so it is listed here, not built |
| the varied detail (`x=…,varied`), memory, battery, scroll-jank rows | the guest reads `varied`, but no arm and no stage runs it; the "Regressions to watch" rows are other kits' |
| the numbers themselves | **the kit has run once, on the emulator, and that run was the one that found the faults of section 4a; none of the fixes has run on a device**; the minutes are estimates |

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

The bench-only code, which an app does NOT write: the destination's test tag (`Modifier.testTag("b5.dest")`) and the host's `WidgetDecorator`
(the probe), the guest's report of each call's end time, the aimed tap, the `fresh` arm's `controller.discard(kind)` after a pop and the re-keyed `KeliverNavPrepare`
(a way to force a fresh preparation for the measurement), `FetchedDetailScreen` and the `detailFetch` flag (a screen that loads after the tap,
in the shared screens file), the `Item.serializer()` request in the core guest, and the host's probes and tallies. No new Compose-looking
API is invented by the kit, and no public API changed (`apiCheck` is unchanged).

## 8. What is left, costed (agent-days)

| Item | Cost |
|---|---|
| the SECOND emulator dry run (the first found the faults of section 4a; the destination probe, the aimed tap and the call-to-frame lookup are device code that only a device can prove), fixing what it finds | 0.5 (maintainer + agent) |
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
