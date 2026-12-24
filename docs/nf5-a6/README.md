# NF5 A6: the cached first frame's bench arms (A12 and simulator session plan)

A6 is the row of [`SHOW_BEFORE_COMPUTE.md`](../SHOW_BEFORE_COMPUTE.md) section 9 that measures (A):
"sample, benchmarks: the bench's `x=cachedframe`, both marks, the throttled lookup; the iOS simulator
arm; A-1 to A-8; the owner reads them before (A) is on by default". The gates are section 7's
"(A) Cold start" table. This directory holds the phone session's script ([`run.sh`](run.sh)), the
analysis ([`analyse.sh`](analyse.sh)); its self-test,
[`scripts/keliver-nf5-a6-analysis-check.sh`](../../scripts/keliver-nf5-a6-analysis-check.sh),
generates the synthetic runs. The iOS simulator arm is
[`scripts/keliver-nf5-a6-ios-sim.sh`](../../scripts/keliver-nf5-a6-ios-sim.sh).
**Nothing here has been run on a phone.** What ran (the Mac, the emulator, the simulator) is under
"The dry run", at the end.

## The arm

Bench and prototype only: the three-way sample (`sample/host-android`'s `threeway` route and
`sample/threeway-guest`) and gate A's simulator app (`keliver-compose-gateb-sample-ios`, with its
guest `keliver-compose-gateb-sample-guest`; both were `-gatea-` until MS4-40 S5). No library changes.

**Android, `-e form guest -e x cachedframe`** ([`A6CachedFrame.kt`](../../sample/host-android/src/threeway/kotlin/dev/keliver/sample/host/threeway/A6CachedFrame.kt)):
- **The guest.** The list's root carries `Modifier.cachedFrame(FrameCachePolicy(Whole, 12 h), ready =
  <the list's first data is in>, paneTitle = "Orders")` (`Shell` with `x=shell`). The app declares
  `keliver.cachedFrame@1` only in this arm, so no other arm's tree changes.
- **The host**, as a production host would wire A3–A5: in onCreate, on the main thread, the store
  (`androidFrameStore`) opens with the session (`store.session`) and the frame is read
  (`readCachedFrameResult`). With a frame, `FrameHandOff` draws it with `CachedFrameContent` over the
  live `TreehouseContent`, which is composed beneath and hidden; without one, the live content alone
  (A4b's 2c). The live content always carries the recorder (`FrameRecorder` with gate A's generated
  `KeliverComposeGateAFrameRules`), which stores the next start's frame at its `ready` edge.
- **The key** (5.1): the release recorded at the last `codeLoadSuccess` (its manifest's sha256 and a
  digest of its modules' sha256s, written with `commit()`), bench constants for the engine, widget
  version and schema hash, the route (`--es a6route`, default `list`), the configuration (window size
  in dp rounded to 8, density, orientation, font scale rounded to 0.05, locale, layout direction, dark
  mode, time zone, 24-hour), the variant `default`, and the session (`--es a6session`, default
  `bench-user`; `-` is signed out). `codeLoadSuccess` with another release than the frame's ends it
  (`ReleaseMismatch`, 2.8); `NoMarker` and `ReleaseMismatch` delete it (2.7).
- **When the frame may show** (2.8): `cachedframe` alone is `cache-first`: at once. `parallel`: after
  the lookup, a GET of the fixture's `/lookup` (LocalFixture, about 2 KB, after its fixed 100 ms),
  sent in onCreate; a 200 is `SHOW_CACHED`, a failure shows the frame too. `throttle` (implies
  `parallel`) gives the lookup gate A-2b's 3G model: 300 ms RTT, 1.6 Mbit/s, cold DNS, TCP and TLS 1.3
  (three round trips) before the request's own, and 2,048 bytes: 4 × 300 + 11 = 1,211 ms
  (`A6Keys.lookupDelayMillis`; `--ei a6rtt`, `a6kbps`, `a6setup`, `a6bytes` change it, and
  `--es a6lookupUrl <url>` sends the lookup to a real server instead).

**The marks** (the `"cold"` line, ms from the process start, as every mark there):
- `frameDrawn`: the start of the window draw that drew the stored frame, read as the bench's `drawn`
  is (an `OnDrawListener` armed in the composition that composed the frame); `frameFrameEnd`, that
  frame's main-thread end (as `dataFrameEnd`);
- `tookOver`: the start of the window draw of the swap, the guest's tree shown and the frame gone;
  `tookOverFrameEnd`;
- `dataDrawn`, as today: the first draw after the guest's list data is in its tree. Without a frame,
  first content is `dataDrawn`.

**The launch's facts** (the cold line's `a6_*` strings): `a6_frame` (`hit`, or `miss:<FrameMiss>`,
or `miss:NoRelease` before any release was recorded), `a6_keyDiff` on a miss (the key fields that
differ from the last frame this app wrote, `|`-separated: gate A-7), `a6_handOff` (the
`HandOffReason`), `a6_rec` (`written:<bytes>` or `skipped:<reason>`), `a6_startMode`, `a6_lookup`,
`a6_lookupModel`, `a6_cfg` (the configuration in the key), `a6_cfgOverride`, `a6_case`, and:
- `a6_draws`, the draw trace: every window draw from onCreate until 1.5 s after the swap, as `N`
  (nothing of the screen: the frame not yet allowed), `F` (the frame), `D` (the guest's tree with the
  list's data) or `L` (the guest's tree without it), run-length encoded as `<state>@<ms>x<draws>`.
  **It is classified from the hand-off's state, not from what was drawn**: a `Ready` swap is always
  `D`, so it cannot show a bad frame and is REPORTED only (the review's H1). A-5 is judged on pixels:
- with `x=a5px`, `a6_a5px`, A-5's pixels: the content records into a layer, and EVERY frame from the
  frame's first draw until the launch settles is read back and hashed (`FrameCapture`, main thread,
  in this arm only: its timings are never read). The last image is the settled live screen; a frame
  that is not it is `bad`. The result is `differing=<pixels of the first image that differ from the
  settled one>;frames=<n>;post=<frames after the swap>;bad=<frames that are not the settled
  screen>;firstBad=<index>;ink=<non-white pixels first/settled>;of=<w>x<h>;png=<name>`, and the
  first, the settled and the first bad image are kept as `<name>-frame.png`, `-live.png` and
  `-bad.png` in the app's external files. (The layer's image lags the draw by one frame and no
  frame is skipped: every iteration waits for the next frame.) A launch needs at least 5 frames, 3 of
  them after the swap, to count;
- `a6_cfgOverride` on EVERY arm's cold line (`-` when none), `a6_lookupDelayMs` (the model's delay),
  and `lookupStart`, `lookupDone`;
- the main thread's `n_frameStoreInitMs` (the store's construction), `n_frameOpenMs`
  (`store.session`, with any deletion), `n_frameReadMs` (the read, check and decode) and
  `n_frameComposeMs` (from the frame's composition starting to its being applied: its prepare, the
  protocol decode and apply, and its first composition): gate A-6.

The cold line waits for the launch to settle: 1.5 s after the data's frame end, not before 1.5 s
after the swap (and the pixel comparison), 8 s after onCreate at most (`a6_settle=capped`).

**A-7's configurations without changing a setting**: `--es a6cfg "fontScale=1.3"`, `"locale=hi-IN"`
or `"night=flip"` (the OPPOSITE of the phone's own mode, so the case always differs; `night=yes`/`no` stay
for a known phone) is stored by the launch that carries it and applied by the next process to the
activity's base context (`A6Config`), so its resources, Compose and the key all see it; `-` clears it.

**iOS, mode `cachedframe`** ([`A6CachedFrameIos.kt`](../../keliver-compose-gateb-sample-ios/src/iosMain/kotlin/dev/keliver/compose/gateb/sample/ios/A6CachedFrameIos.kt)):
the same pieces on iOS (`iosFrameStore`, `FrameHandOff`, `CachedFrameContent`, the recorder), in gate
A's simulator app. The sample guest puts its sample under the marker, ready at once (its data is
static), only when the host declares the feature, so Gate B's own launches see the same tree. Its
times are the app's own: ms from main() to the second frame after the composition that showed the
thing (the app's `first-frame` reading). The frame is replayed through a widget system without the
app's first-widget probe, so `first-frame` stays the live guest's first content.

**The startup Macrobenchmark** gained `ThreewayStartupBenchmark#cachedFrame` (`x=cachedframe` added
to the run's `x`): the system's view of the same launches (time to initial display is about the
frame's first draw; time to full display is the guest's data). Reported, never a gate.

## The arms (`run.sh`)

Each arm: one unmeasured launch (round 0; it also clears A-7's configuration wish), then 10 cold
launches (`am force-stop`, 4 s, `am start` with `--ez localApi true`, wait for the cold line), all
with `-e form`. **The arms of a gate are interleaved**, round after round, so the phone warming over
twenty minutes is not a verdict (A-3's bar is 0 ms, A-4's 10 ms; the review's M3):

| Stage | Arm | Extras | Gate |
|---|---|---|---|
| `stageA` (rounds of one launch each) | `native` | `native` | A-1, A-2's reference (native's list-data frame) |
| | `guest` | `guest` | A-3's reference ("today") |
| | `cf-cachefirst` | `guest -e x cachedframe` | A-1, A-3, A-6 |
| | `cf-parallel` | `guest -e x cachedframe,parallel` | A-2 |
| | `cf-throttle` | `guest -e x cachedframe,throttle` | A-2b |
| | `cf-throttle-items` | `guest -e x cachedframe,throttle,throttleitems` | A-2b's variant, reported not judged: the guest's own `/items` also gets the 3G model (1,222 ms), as a slow network would |
| `stageB` | `guest-nf` | `guest` | A-4's reference ("today") |
| | `cf-noframe` | `guest -e x cachedframe --es a6session nf<k>` (a new session each launch: the store deletes every frame first) | A-4, A-6. It cannot share stageA: a session change deletes every frame, which the arms that read one need |
| `cf-shell` | `cf-shell` | `guest -e x cachedframe,shell` | reported ("data" with `Shell`, section 7) |
| `cf-a5` | `cf-a5` | `guest -e x cachedframe,a5px` (5 launches) | A-5's pixels |
| `a7` | `a7` | the sequence below | A-7 |
| `a5fault` (not in the default run) | `cf-a5-fault` | `cf-a5` with `--es a6fault emptyswap` | A-5's self-check: the swap's frames after its first are drawn empty for 60 ms; the analysis must say NOT MET |

**A-7's sequence** (every launch labelled `--es a6case`): `prime-1`, `prime-2`; then for each of
`fontscale` (`fontScale=1.3`), `locale` (`locale=hi-IN`), `dark` (`night=flip`): `<case>-set` (the
wish stored; this process is still default), `<case>` (the case: a screen recording,
`a7-<case>.mp4`), `<case>-clear` and `<case>-back`; then `signout` (`--es a6session -`),
`signout-back`, `signout-back2`; `deeplink` (`--es a6route detail/7`), `deeplink-back`; `release`
(`--es a6release r2`: the recorded and the loaded identity both change, as a new release's would),
`release-back`, `release-back2`; and `control` (the default again: a frame must draw).

A configuration case (`fontscale`, `locale`, `dark`) whose `a6_cfg` equals the default launch's (the
control's) changed nothing on this phone (`night=yes` on a phone already in dark mode, in A6's A12
run): `analyse.sh` names it **INVALID**, a setup failure, not FAIL or PASS; a FAIL elsewhere still
makes A-7 NOT MET. `run.sh a7` runs the A-7 stage alone.

## A6b: the ordering arms (PR "NF5 A6b")

A6's A12 run (A-3 +133.5 ms, A-4 +32.5 ms) pointed at the host's ORDER: the store's read and the
frame's composition run on the main thread before the guest's code load starts (the code load started
about 104 ms later than the plain guest's; about 30 ms of A-3 and 10 ms of A-4 come after the load has
started). The designed host has the same order (`SHOW_BEFORE_COMPUTE.md` 2.1; `KeliverScreen.kt`
starts the load in a `LaunchedEffect`), so these arms test the claim in the bench. Selectable with
`-e x`, on the same marks (`frameDrawn`, `tookOver`, the draw trace, the pixel check with `a5px`):

| Arm (`x=`) | What it does | Code |
|---|---|---|
| `cachedframe,prestart` | NF4's prestart: the code load starts in `bindApplication` (the provider acts on the PREVIOUS launch's wish: stageP puts a primer launch before every measured one); `takePrestarted` already accepts it (same `x`) and marks `prestartUsed` | `ThreewayPrestart.kt` |
| `cachedframe,loadfirst` | the activity creates the guest app and starts its code load BEFORE `A6CachedFrame` is built; the frame's composition waits for `codeLoadStart` (`frameAllowed`, as `parallel` waits for the lookup). **`loadfirst` also applies to the plain guest** (`-e x loadfirst`: guest-cl, guest-dl): the plain guest otherwise starts its load after the first composition, so the arm would be compared with a later load start, not just a different frame order | `ThreewayActivity.kt` `prepareGuest`, `onCreate`; `A6CachedFrame.start` |
| `cachedframe,ioread` | the store's open and read run on `a6-io`; the frame composes when the read lands (`land`). The hand-off structure is in the first composition (the live tree is not rebuilt), and a miss ends it at once (`discarded`) | `A6CachedFrame.start`, `openAndRead`, `land`, `Host` |
| `cachedframe,loadfirst,ioread` | both | |

Each has a hit arm and a no-frame arm (a new session every launch): run.sh `stageC` (guest-c, guest-cl,
cf-loadfirst, cf-ioread, cf-loadfirst-ioread; interleaved), `stageD` (guest-d, guest-dl and the `-nf`
arms; interleaved), `a5b` (below), `stageP` (guest-prestart, cf-prestart, cf-prestart-nf; interleaved
with primers). `analyse.sh` reports each arm's `codeLoadStart`, `contentSet`, main-thread
`a6Total`/`a6Start` and took-over against its guest, and adds verdict lines **`A-1[<arm>]`** (first
content ≤ stageA's native + 400; NO DATA without it), **`A-3[<arm>]`** (took over ≤ the arm's guest's
data frame + 0) and **`A-4[<arm>]`** (no frame ≤ the arm's guest + 10): the SAME pre-registered bars, no
bar changed. Each is judged against the guest that ran INTERLEAVED with it: guest-c/guest-d for the
ioread arms, **guest-cl/guest-dl for the loadfirst arms** (the same early load start), guest-prestart
for prestart (the same prestarted conditions); stageA's plain guest and stageB's guest-nf are only
REPORTED. **A-3[arm] is INVALID** when the frame drew in fewer than 80% of the launches (a gated frame
that never shows makes the arm the plain guest, which would pass); every line prints "the frame drew in
k of n launches". A prestart arm's launches must carry the `prestartUsed` mark (THIS launch took the
prestarted app; otherwise INVALID, "not prestarted").

**stageP is interleaved, with primers.** The provider prestarts from the PREVIOUS launch's wish and
`takePrestarted` uses it only when this launch's `x` is the same, so each measured launch is preceded by
a primer launch (not recorded) with its own `x`; the three arms then alternate round after round (33
more launches), as the others do, instead of running in blocks minutes apart (A-4's bar is 10 ms). The
primer of cf-prestart-nf has the default session, so the measured launch really changes the session.

**`a5b`: A-5's pixels on the new arms** whose frame lands in a LATER composition (`loadfirst`, `ioread`,
both): `cf-a5-loadfirst`, `cf-a5-ioread`, `cf-a5-loadfirst-ioread`, five measured launches each, images
named per arm (`a5-<arm>-<uptime>-frame|live|bad.png`), and `A-5[<arm>]` lines with cf-a5's rule. Prestart
is not run (its swap is not new). **The A12 session's `a5b` was INVALID** (`missed:frames=36–40`): the
capture rejected a launch whose first and last images had a different pixel count (`a.size != b.size`),
and the first image was taken when `frameComposed` flipped, i.e. at an EARLIER, empty draw of a frame
composed in a later recomposition. Fixed: the capture starts at the first window draw of the frame (`F`,
from the draw listener); a size change after it is a BAD frame (`differing=size`, `bad≥1`, `sizeChanged=true`),
never missed; every result carries `size0` (the first image's size), `state0` (the draw state at the first
capture) and the first image's ink, and the PNGs are always saved (per arm and launch). `missed` is left only
for a launch with no image at all.

**Limitations of the order inside a round.** stageC and stageD ROTATE the arms' order per round (round k
starts at arm k mod 5); stageA, stageB and stageP keep a fixed order (A6's), and a5b runs its arms in blocks
(a pixel check, not a timing, so the order does not matter). Same-setup guests agreed across stages within
about 3–7 ms on the A12, so a position effect looks small.
**stageP's numbers are PRIMED** (each measured launch follows a launch with its own `x`); stageA/C/D's are
not, so they must not be compared across stages: only `A-1[cf-prestart]` crosses (against stageA's native,
with its 400 ms margin).

**Marks (A-6).** The main thread's work that A6 did not account for is now marked: `n_a6TotalMs` (the
whole block in `onCreate`), `n_a6StartMs`, `n_a6ConfigMs` (`configurationOf`), `n_a6RecorderMs`
(`FrameRecorder` construction), `n_a6PrefsMs` (the first read of SharedPreferences). The key diff of a
miss (A-7's bench-only diagnostic) now runs on `a6-io` after the read, off the critical path; under
`ioread` the open and read are `n_frameOpenIoMs`/`n_frameReadIoMs`. Because of that move, **stageB's
cf-noframe no longer pays the main-thread key diff** (a prefs read, decoding, the `hostBuild` lazy): A-4
from this session is a corrected measurement, not identical to A6's, and matters only if the two
sessions' A-4 are compared. `analysis.txt` prints the new marks (cf-cachefirst and cf-noframe).
**A-7's verdict precedence:** a FAIL makes A-7 NOT MET even after an INVALID or missing case (earlier an
INVALID/NO DATA stayed); INVALID alone is INVALID.

## The bar, fixed before the run

Written before any phone run, as R1's ([`../nf5-r1/README.md`](../nf5-r1/README.md)). `analyse.sh`
computes every verdict from the arms' files; its last block, `== verdicts`, is one line per gate.
"Median" is over an arm's valid measured launches; times are ms from the process start.

| Gate | Rule (`analyse.sh`) | Verdict |
|---|---|---|
| A-1 | median first content (cf-cachefirst: `frameDrawn`; a launch whose frame never drew counts at its `tookOver`, one with neither counts as a MISS of the bar, 999999999) ≤ median `dataDrawn` (native) + 400 | MET / NOT MET |
| A-2 | median first content (cf-parallel: `frameDrawn`, or `tookOver` in a launch whose frame never drew) ≤ median `dataDrawn` (native) + 400 | MET / NOT MET |
| A-2b | median lead (cf-throttle: `tookOver − frameDrawn`, 0 in a launch whose frame never drew) ≥ 300 | MET / NOT MET, "decision 8: its options (b) or (c)" |
| A-3 | median `tookOver` (cf-cachefirst; a launch with none counts as a miss, 999999999) ≤ median `dataDrawn` (guest), no tolerance: "not later than today's data frame" | MET / NOT MET; the difference printed |
| A-4 | median `dataDrawn` (cf-noframe) ≤ median `dataDrawn` (guest-nf, its alternating partner) + 10 | MET / NOT MET; the difference printed beside guest-nf's own spread |
| A-5 | in every valid cf-a5 launch, EVERY frame from the frame's first draw to the settled screen is the settled screen (`bad=0`), and the first image and the settled one differ in no pixel (`differing=0`) | MET / NOT MET (which launches; `-bad.png` is the first bad frame) |
| A-6 | `n_frameStoreInitMs`, `n_frameReadMs`, `n_frameOpenMs`, `n_frameComposeMs`: median, p90, range (cf-cachefirst's hits; cf-noframe's open, with the deletion) | REPORTED |
| A-7 | each of `fontscale`, `locale`, `dark`, `signout`, `deeplink`, `release`: no `frameDrawn`, `a6_frame` a miss, and `a6_keyDiff` names the field (`configuration.fontScale`, `configuration.locale`, `configuration.night`, `session`, `route`, `release`); and `control` draws a frame | MET if all seven hold |
| A-8 | iOS simulator (`ios.txt`): the frame drawn before the guest took over in every valid `cf` launch; median first-frame of `noframe` ≤ median first-frame of `guestnf` (its alternating partner) + 10 (A-4); A-5 by pixels, as above (the `cfpx` launches: every frame of the swap). A-1 (`frameDrawn` against native + 400) and A-3 (`tookOver` against guest) reported | MET / NOT MET (which) |

**When an arm counts.** At least 8 of its 10 measured launches (4 of 5 for cf-a5) are valid. **The
number of cold lines is REPORTED, not judged** (`LOST k cold line(s)`, and run.log's `TIMEOUT` lines
are listed at the top and per arm, counted from the LATEST run of each stage, i.e. after its last
`START` line, since run.log is only appended to): one lost launch must not void an arm, the 80% rule
decides. A lost round-0 launch (its TIMEOUT line carries `--es a6cfg -`) shifts nothing: no measured
row is taken for the unmeasured one.
**A launch is dropped only for a setup failure**, and each dropped launch
is printed with its row and reason (`EXCLUDED:`); a launch whose hand-off was a timeout is a result
and stays in the medians (the outcomes are counted in the validity line, `handOff: Ready=9
HandoffTimeout=1`). Setup failures, by kind:
- every arm: a configuration override left on (`a6_cfgOverride` not `-`; A-7's launches excepted);
- native, guest, guest-nf: no `dataDrawn`;
- cf-cachefirst, cf-shell: not `a6_frame=hit` (a miss in a hit arm). **A frame that never drew, or no
  `tookOver`, are RESULTS**: kept, counted as above (a miss of the bar) and printed (`the frame never
  drew in k, no tookOver in m`);
- cf-parallel: not a hit, or the lookup not `showCached` (**a failed lookup makes the launch invalid**:
  it shows the frame at once, which would read as a lead). The frame not drawing (the lookup may come
  after the swap) is a result;
- cf-throttle, cf-throttle-items: the same, and `lookupDone − lookupStart` under the model's delay
  (`a6_lookupDelayMs`: the throttle did not apply);
- cf-noframe: not `miss:Absent` (`miss:Closed` means the store never opened), a frame drew, or no
  `dataDrawn`;
- cf-a5: not a hit, or no pixel result (fewer than 5 frames or 3 after the swap);
- iOS: 8 of 10 per arm (`cf`: a hit; one whose frame never drew, or that never took over, is JUDGED:
  it fails the ordering, and A-1/A-3 count it as the Android arms do; `noframe`: `miss:Absent`, no `frameDrawn`;
  `cfpx`: a hit with a pixel result of at least 5 frames, 3 after the swap, as Android's: 4 of 5).
A gate whose arms do not count prints **INVALID**; one whose files are missing prints **NO DATA**.
Each arm's first, unmeasured launch is printed too (`frame=…, rec=…`: it records the frame the arm's
launches read). An arm that does not count is rerun once (`run.sh <stage>`, then `analyse.sh`); if it
fails again it is reported as it is.

**Also reported, not judged:** cf-parallel's and cf-throttle's `lookupDone`, and in how many
launches their frame drew; cf-throttle-items' lead; cf-parallel's `tookOver` beside A-3; the draw
trace; cf-shell's marks; the A-7 screen recordings and the A-5 images (the owner looks at them);
`ThreewayStartupBenchmark#cachedFrame`.

**What A6 does not say** (rulings of 2026-12-04; each is in the PR's decisions):
- `frameDrawn` and `tookOver` are the START of a window draw (as the bench's `drawn`). In cache-first
  the first can come before the window is visible over the starting window: the user-visible time is
  the Macrobenchmark's time to initial display (`ThreewayStartupBenchmark#cachedFrame`, step 9), which
  is the system's view of it and is read beside A-1.
- A-2b's throttle is a MODEL (4 round trips of 300 ms, 1.6 Mbit/s: 1,211 ms for the lookup) in the
  in-app fixture, not a network shaper; with `/items` unthrottled the guest's data arrives at about
  1.5 s, so the lead is pessimistic. The `cf-throttle-items` variant, reported only, is the same with
  the data under the model too.
- Any 200 from the lookup is `SHOW_CACHED` for timing. `LOAD_NAMED` (decision 8's option (c)) is NOT
  covered by A6.
- A-7 uses in-app overrides, not device settings (the session's rules forbid changing them), so a
  case tests the store's whole-key check and the bench's own key builder (`A6Keys`), NOT the
  template's key derivation (A5's tests). The bench's engine, widget version and schema hash are
  constants and insets are not in the configuration. `night=yes` and `hi-IN` change the key but not
  what this app draws (its background is white and its strings English), `deeplink` and `release` are
  the bench's own key strings (the guest always shows the list): their recordings can show "no frame",
  never "wrong content". An aborted A-7 leaves its wish stored: every arm's unmeasured launch clears
  it (`--es a6cfg -`) and every cold line logs `a6_cfgOverride`, so a leftover is a dropped launch.

**Prediction** (written before any run): A-1 and A-2 MET by a wide margin (the frame needs only the
store's read and one composition: a few hundred ms after the process start, against native's
about 1.13 s); A-3 within a few tens of ms of `guest`, either side (the frame's replay and the
hidden live tree share the main thread with the guest's start); A-2b NOT MET with the fixture's
model (the lookup's 1.2 s lands about when the guest's data does), so decision 8 decides; A-4 MET or
within a few ms of the bar (the recorder's fold, and a session change's deletion, are the only
added work).

## Steps (the run sheet)

Conventions: `R` is a checkout of this PR's head; `N` a scratch directory; `SERIAL` the A12's serial
from `adb devices`. Every `am` call names `dev.keliver.sample` only; no step changes a setting. Never
`adb kill-server`, `start-server`, `connect` or `disconnect`.

**0. The phone.** As R1's step 0: `adb devices`, the Android version, `dumpsys battery`. Record the
power state; `run.sh` stops before an arm when the battery is below 30% and not charging (exit 3,
`done.txt` says why; charge, then `run.sh <arm> ...` for the rest).

**1. The build** (about 15 minutes warm), from `R` with no local changes, JDK 17:

```
git -C R rev-parse HEAD
M2=$(cd N && pwd)/m2
./gradlew publishToMavenLocal -Dmaven.repo.local=$M2 -PkeliverVersion=0.0.0-gateb \
  -PkeliverComposePrototype -DRELEASE_SIGNING_ENABLED=false
(cd sample && ./gradlew --no-daemon :host-android:assembleBenchmark :benchmarks:assembleBenchmark \
  -Dmaven.repo.local=$M2 -PkeliverComposePrototype)
shasum -a 256 sample/host-android/build/outputs/apk/benchmark/host-android-benchmark.apk
```

Record the commit and the APK's size and sha256.

**2. Install** (as R1's): `adb -s SERIAL install -r -d N/host-android-benchmark.apk`, then
profileinstaller's broadcast and `cmd package compile -f -m speed-profile dev.keliver.sample`; and,
for step 9, `adb -s SERIAL install -r -d sample/benchmarks/build/outputs/apk/benchmark/benchmarks-benchmark.apk`.

**3. The files.**

```
adb -s SERIAL shell mkdir -p /data/local/tmp/nf5a6
adb -s SERIAL push R/docs/nf5-a6/run.sh R/docs/nf5-a6/analyse.sh /data/local/tmp/nf5a6/
```

**4. Run** (about 25 minutes: 66 + 22 + 11 + 6 launches of about 11 s, and A-7's 23 with recordings (2 primes, 3 × 4 configuration launches, 3 + 2 + 3 for signout, deeplink and release, the control; a count of 25 in an earlier version of this file was a typo);
detached; `N=2 NA5=1` before `nohup` is the emulator's short form):

```
adb -s SERIAL shell '(nohup sh /data/local/tmp/nf5a6/run.sh < /dev/null > /data/local/tmp/nf5a6/log.txt 2>&1 &)'
```

Done when `adb -s SERIAL shell cat /data/local/tmp/nf5a6/done.txt` prints `done`.

**5. Check the run.** `adb -s SERIAL shell cat /data/local/tmp/nf5a6/log.txt /data/local/tmp/nf5a6/out/run.log`:
the `TIMEOUT` lines (each is a lost launch: `analysis.txt` lists them and says `LOST`); every `DONE`
line lists 11 cold lines per arm (cf-a5 6, a7 23).

**6. Read the verdicts** (the analysis ran at the end of `run.sh`; `sh analyse.sh out` again after a
rerun): `adb -s SERIAL shell cat /data/local/tmp/nf5a6/out/analysis.txt`. Read each arm's validity
line before its numbers, then `== verdicts`.

**7. Keep everything, then clean the phone.**

```
mkdir -p N/a6 && adb -s SERIAL pull /data/local/tmp/nf5a6/out N/a6/
adb -s SERIAL shell rm -rf /data/local/tmp/nf5a6
```

Look at `a7-<case>.mp4` (no frame before the guest's loading state, in each case) and the
`a5-*-frame.png` / `-live.png` / `-bad.png` images (the fault stage's are `a5f-*`). The app stays installed.

**8. The iOS simulator** (about 20 minutes on this Mac: the release link, then 67 launches: 3
alternating arms, 5 pixel launches, then guestnf and noframe alternating):

```
bash scripts/keliver-nf5-a6-ios-sim.sh --out N/a6-ios
cp N/a6-ios/ios.txt N/a6/out/ && sh R/docs/nf5-a6/analyse.sh N/a6/out > N/a6/out/analysis-all.txt
```

The script prints A-8's lines; the second command gives the full block, A-1 to A-8. (`--debug`,
`--runs`, `--pxruns` and `--no-a5px` exist; the verdict is a release run's. `--fault` is A-5's
self-check on iOS: the `cfpx` launches draw the swap's later frames empty and A-5's line must show bad
frames; a debug run with `--runs 3 --pxruns 3 --fault` gave `bad=3/2/1` in 3 of 3 launches.)

**9. Optional: the system's view.** `adb -s SERIAL shell am instrument -w -e class
dev.keliver.sample.benchmarks.ThreewayStartupBenchmark#cachedFrame -e localApi true
dev.keliver.sample.benchmarks/androidx.test.runner.AndroidJUnitRunner` (and `#guest`, `#native`).

**10. Record** a section in THREE_WAY_BENCHMARK.md (the phone, power, the commit and the APK, each
arm's validity, the verdicts, the A-7 recordings looked at), and the verdicts in
SHOW_BEFORE_COMPUTE.md's section 0, in its own PR. The owner reads them before (A) is on by default.

**What the owner reads:** `== verdicts` (A-1 to A-8); A-2b's lead and, if it misses, decision 8;
A-3's difference; A-6's read and open times; the A-7 recordings; the A-5 image pairs.

## The next phone checkpoint: A6b's run sheet (batched with NF5 B1's shells)

Steps 0–3 and 5–7 are the run sheet above, from the A6b head. **One APK:** NF5 B1's stage is STACKED on
A6b's head (B1's branch is based on it), so the phone gets one build and one install, and B1's own
stage runs as one more `run.sh <its stage>` call after this one (a B1 branch that is not based on A6b
needs a second install and its own reference stage). The run, in one detached call (N=10, NA5=5):

```
adb -s SERIAL shell '(nohup sh /data/local/tmp/nf5a6/run.sh stageA stageB stageC stageD a5b stageP a7 < /dev/null > /data/local/tmp/nf5a6/log.txt 2>&1 &)'
```

| Stage | Arms | Launches | Why |
|---|---|---|---|
| `stageA`, `stageB` | A6's references (plain guest, guest-nf, native, the cf arms) | 66 + 22 | **the same-day references** (maintainer's ruling 2026-12-05): A6b's arms are judged against their own interleaved guests and REPORTED against these |
| `stageC` | guest-c, guest-cl, cf-loadfirst, cf-ioread, cf-loadfirst-ioread | 55 | A-1/A-3 per arm |
| `stageD` | guest-d, guest-dl, cf-loadfirst-nf, cf-ioread-nf, cf-loadfirst-ioread-nf | 55 | A-4 per arm |
| `a5b` | cf-a5-loadfirst, cf-a5-ioread, cf-a5-loadfirst-ioread | 18 | A-5 per arm (NA5=5) |
| `stageP` | guest-prestart, cf-prestart, cf-prestart-nf, with a primer before each | 66 | A-1/A-3/A-4 under NF4's prestart |
| `a7` | A-7 alone, with `night=flip` | 23 | A-7's dark case, valid on any phone |

**305 launches** (282 of 10–12 s, about 52 minutes, plus a7's 23 at about 20 s with recordings, about 8
minutes): **about 60–65 minutes of phone time** (without stageA/B: 217 launches, about 45 minutes; the
A6 session's references are then only as same-day as that session). `analysis.txt` ends with the nine A6
verdict lines and then `A-1[<arm>]` / `A-3[<arm>]` / `A-4[<arm>]` / `A-5[<arm>]` lines (`A-1[arm]` and
`A-3[arm]` are INVALID when the frame drew in fewer than 80% of the launches). `out/` keeps the files of
every stage run, a rerun stage replaces its own files (`begin` removes them), and `analyse.sh` re-reads all
of it. `run.sh a7` alone re-runs A-7 (an `a7-*.mp4` per case, to be looked at: the owner's screenshot half).

**A-5 rerun, and A-2's comparability, at the next A12 checkpoint** (install THIS head: one APK):
1. **A-5 rerun: steps 2–6 of the run sheet with `run.sh a5b`**, NA5=5: push `run.sh` and `analyse.sh`
   (step 3), `adb shell '(NA5=5 nohup sh /data/local/tmp/nf5a6/run.sh a5b < /dev/null >
   /data/local/tmp/nf5a6/log.txt 2>&1 &)'` (step 4), poll `done.txt`, read `out/analysis.txt`, pull `out/`
   (step 7), `rm -rf /data/local/tmp/nf5a6` (about 18 launches of about 20 s with the pixel capture,
   **about 6 minutes**). Read `A-5[<arm>]` and, for any BAD or missed launch, `size0`, `firstFms` (the first
   `F` draw, ms after onCreate), `state0`, `ink`, `sizeChangeAt`/`sizeChangePost` and the saved
   `a5-<arm>-<uptime>-*.png` pairs (a size change saves its `-bad.png` even before the swap). **A NOT MET
   caused only by size (`NOT MET (size: k of n …)`) does not count until the PNGs are read**: a window or
   inset change unrelated to the frame (keyguard, system bars) would trip it too.
   **Maintainer ruling (2026-12-05, after the A12 rerun; a definition fix, not a new bar):** when the
   window's height changes BEFORE the swap, A-5 compares the overlapping rows; any differing pixel in the
   overlap, or a size change after the swap, stays BAD. On the A12 every changed launch was the window
   being 28 px taller (1,555 against 1,527) for its first one or two frames, and every saved pair matched
   the settled screen in all 1,527 overlapping rows (PR #394, `docs/nf5-a6/results-a12-c/a5-overlap.txt`).
   `FrameCapture` does not compare the overlap yet: the next kit that measures A-5 implements it (crop
   both images to the smaller height before `pixelDiff`, and keep `sizeChangeAt`/`sizeChangePost`).
2. **A-2's comparability check** (A6b's references moved on the A12: A-2 796.5 against A6's 622.5, the
   frame drawing about 260 ms after the lookup ended against about 120 before; the diff of A6's kit
   against this head does not touch that path, see the PR).
   - **Builds.** **A** = `01ec823b8e17`, the build A6's A12 run used (docs/THREE_WAY_BENCHMARK.md's NF5 A6
     "Provenance"). **B** = this head. The order is **A → B → A** (or B → A → B), so drift shows between the
     two runs of the same build. If A and B differ, build **C** = `d34de2422` (main after #390: it already
     carries #389, #385 and #383, the libraries and the host modifier path) and run it too: C against A
     splits the kit from the libraries.
   - **Each build**: its own worktree and its own scratch `M2` (a separate `-Dmaven.repo.local`; the
     libraries are published per build), the benchmark APK built as in step 1, `adb install -r -d`, then
     the profileinstaller broadcast and `cmd package compile -f -m speed-profile dev.keliver.sample` AFTER
     each install.
   - **Scripts.** THIS head's `run.sh` and `analyse.sh` for every run: A6's build works with them (its kit
     already has every extra stageA passes: `--es a6cfg -`, `--es a6session`, `-e x cachedframe[,parallel|
     throttle|throttleitems]`, and logs `a6_cfgOverride`, `lookupStart`, `lookupDone`, `a6_cfg`; the
     columns this head's `analyse.sh` adds read `-` for it).
   - **Per run**: `run.sh stageA` (N=10, 66 launches, about 12 minutes), then PULL `out/` (`begin` deletes
     stageA's files, and the closing `analysis.txt` is overwritten by the next run) and clean
     `/data/local/tmp/nf5a6`. Three runs (A, B, A): about 40 minutes.
   - **Reading.** From `cf-parallel.rows` (columns named in the header line): column 2 (`frameDrawn`) minus
     column 14 (`lookupDone`), median of the 10 rows; and each run's own `native` and `guest` medians
     (column 1, `dataDrawn`) as the phone's state. The threshold: same-setup medians reproduce within 3–7 ms
     and the effect is about 130 ms, so call the shift **the phone's** if the two A runs sit within about
     20 ms of the B run on that difference, **the kit's (or the libraries')** if A and B differ by more than
     about 60 ms with the two A runs agreeing, otherwise **inconclusive**.

**The iOS A-8 rerun** (the simulator, in parallel on the Mac, about 20 minutes): `bash
scripts/keliver-nf5-a6-ios-sim.sh --out N/a6-ios` as before. **A-8 needs no change**: its arms are
unchanged, and the A6 review's reading is that its miss (noframe 262 against guestnf 240.5 + 10) is
not the store (about 1.65 ms read on iOS) but the simulator's noise (guestnf's own spread was 113 ms).
`--runs 20` would tighten it without touching a bar; whether iOS also needs an ordering arm waits for
the Android ordering result.

## The dry run, 2026-12-04 (no phone; the Mac, its emulator and its simulator)

- **The analysis's self-test**, `scripts/keliver-nf5-a6-analysis-check.sh` (116 expectations over 41
  generated runs, adding a lost cold line, a frame that never drew, no take-over, spread values whose
  median differs from the mean, min and max, and iOS pixel launches with too few frames): the whole run met / mixed / empty; every numeric bar exactly AT its bar (MET) and
  1 ms over (NOT MET), with the printed medians; a swapped frameDrawn/tookOver column; and the validity
  rules (a failed lookup, a lookup faster than its model, miss:Closed in the no-frame arm, a
  configuration override left on, a timed-out hand-off that stays in, a bad frame, a differing
  pixel). The values are made up: they test the rules, not the app.
- **The whole Android kit on the emulator** (`N=2 NA5=1`: every stage and a7, `run.sh` and
  `analyse.sh` run by the emulator's own `sh` and `awk`; the times mean nothing). Every arm came
  back valid with the expected facts:

  | Arm | Valid | Facts read |
  |---|---|---|
  | native, guest, guest-nf | 2 of 2 each | `dataDrawn` |
  | cf-cachefirst | 2 of 2 | `hit`, `Ready`, `rec=written:6260`, frame 177-233 ms, 20 ms read, 17-24 ms compose |
  | cf-parallel | 2 of 2 | `showCached`, lookup done 221-232 ms, frame drew after it |
  | cf-throttle | 2 of 2 | `showCached`, model 1,211 ms, lookup 1,220-1,228 ms, so the guest took over at about 0.7 s BEFORE the lookup and the frame never drew (lead 0: the case A-2b measures; NOT MET here) |
  | cf-throttle-items | 2 of 2 | `/items` at 1,222 ms: frame at 1.29-1.32 s, takeover 1.73-1.86 s, lead 445-546 ms |
  | cf-noframe | 2 of 2 | `miss:Absent`, `rec=written`, open 30-38 ms with the deletion |
  | cf-shell | 2 of 2 | `hit`, `frameContent=shell` |
  | cf-a5 | 1 of 1 | `differing=0;frames=51;post=31;bad=0`, a PNG pair; its unmeasured launch read the shell frame cf-shell had stored and was `bad=33` with `-bad.png`: the skeleton against the full list |
  | a7 | 7 of 7 | fontscale, locale, dark, signout, deeplink: miss, key diff names the field; release: `miss:KeyMismatch`; control: hit; 7 recordings |

- **A-5 can fail** (`run.sh a5fault`: the swap's frames after its first drawn empty for 60 ms): both
  launches came back `differing=0` (first image against the settled one, the OLD test, MET) and
  `bad=2` (two frames that are not the settled screen), and the analysis said `A-5 NOT MET (pixels:
  2 of 2 launches have a frame that is not the settled screen)`.
- The Android arm builds (`:host-android:assembleBenchmark`, `:benchmarks:assembleBenchmark`) and its
  pure parts (`A6Keys`) pass `:host-android:testDebugUnitTest`.
- **The iOS arm** linked and ran on a simulator in a release build, the script's default; its A-8
  lines are in the PR's body.
