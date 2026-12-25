# NF5 B1: the held-effect sub-composition and the reveal protocol (spike)

B1 is (B)'s spike ([`SHOW_BEFORE_COMPUTE.md`](../SHOW_BEFORE_COMPUTE.md), section 9, row B1; its
checklist is section 3.7). It started after the owner adopted R1's re-based identity check
(2026-12-04). Its gate: "feasible with public Compose API, within the slice budget, **and I12, I13
and I14 hold with both orders of the two recomposers' changes**; else (B) stops and goes back to
the owner".

**Update, 2026-12-05 (decision 1 (d)):** real loading shells cost about what the full detail costs
(M7 makes the shell the destination's layout). On the Mac estimate, none fits the slice budget,
in one go or sliced. The A12 kit and its run sheet are below ("Real shells", "A12 shells run").
The rulings on decisions 2–4 are under "Decisions".

**A12 result, 2026-12-05** ("A12 result (2026-12-05)" below): no real shell fits 8 ms per slice on
the A12, in one go or sliced; every verdict is `neither` in 3 of 3 launches. One go costs a tap
delay (p90) of 70 ms for the simple shell, 283 ms for the heavy shell and 326 ms for the list
shell. The A12 is 11.2–11.9× the Mac.

**Verdict:** the protocol half holds. Pausable composition is public. Effects can be held. Locals
pass in. One applier fed by two recomposers works. I12, I13 and I14 hold in 36 host tests, with
both orders forced. **The 8 ms slice budget is not met**; the owner replaced it on 2026-12-20 (see "Decisions").
Two more findings change (B)'s design: the coalesced park and stale click lambdas. Nothing was run
on a phone. The Mac numbers are converted with ratios 12 to 30.

**Sections, first step (2026-12-20):** one prepared entry composed as a chrome plus separate per-section compositions keeps I4b, I14, I12/I13 and I6 in all 24 recomposer orders, but only a skeleton chrome with six sections fits 100 ms per call on the A12 estimate: [`SECTIONS.md`](SECTIONS.md).

## What was built (test and bench code only)

No published API changes. Everything is in test or prototype source sets.

- **The guest half** (`keliver-compose-bench/src/b1Guest/kotlin` since MS4-40 S2, compiled into
  that module's `jvmTest` and its `jsMain`):
  - `EntryComposition`: an entry's content composed by its OWN `Recomposer`, with a
    `PausableComposition` whose applier is the main composition's Redwood applier moved down to the
    entry's node (`EntryApplier`). The recomposer's effect context is a `HeldDispatcher`, so effects
    do not start while it holds.
  - `B1Nav` and `B1Stack`: a stand-in for keliver-nav's (B). There is at most one Prepared or parked
    entry per kind, bind and park happen in place with an epoch, and it implements the guest's half
    of 3.2: `reveal(t)`, the per-token answers, the token-scoped `cancelReveal(t)` with `e_ack` and
    `revealLive(t)`. There is also the park check and the recompose-when-read counter.
  - `Wire.kt`: **an in-band wire, no schema change**. The entry key is `id|S/R/P|epoch|kind`. The
    content root is a nested entry keyed `@epoch=N` (ContentEpoch). The answers and the ack go in a
    control entry `@ctl;…`. A reveal target is a wrapper entry `@reveals=<kind>`. Host → guest
    events travel over the container's `onBack(String)`. B0 and B4 define the real schema (§3.5).
- **The host half** (`src/jvmTest/.../b1/B1Host.kt`): gate A's NF1 container, extended with (B)'s
  explicit states, the epoch rule with `Pending` (I14), the reveal states
  (`Revealed`/`Binding`/`Declining`/`Cancelled`), `REVEAL_LIMIT`, the indicator, `CANCEL_LIMIT`,
  the held back, the container-level holder of the back callback (N4, M1), inertness (pointer
  input consumed, one "Loading" node) and a code-swap reset. It is installed through a widget
  factory that delegates every other widget, so `Retained.kt` is unchanged.
  **The click dispatch is emulated at the event sink:** the host finds the widget an event came from
  and checks it against the registered reveal targets. B4's generated dispatch does this inside the
  widget.
- **The fixture** (`B1Fixture.kt`, `B1Guest.kt`): the real guest Compose runtime, the guest protocol
  and JSON on the wire, the generated host renderers, and JVM Compose UI with a stopped clock. The
  guest runs one task queue, driven step by step, with two frame clocks (the main composition's
  and the entries'), so a test can force either order. The scripted app has a list whose rows reveal
  the detail kind, a detail whose loading state is its shell (M7, one call site), a login, a
  non-navigating row, a disabled row and a row with a trailing button.
- **The slice measurement** (`keliver-compose-bench`, `B1Slices.kt`, `b1Runs` in
  `QuickJsProfile.kt`): the three-way app's detail (simple and heavy), composed hidden in an
  `EntryComposition` in Zipline's QuickJS (the 2026-06-04 fork). The harness runs one slice per
  step and times each step with the JVM's clock.

## Section 3.7, item by item

| 3.7 item | Result | Evidence |
|---|---|---|
| Pausable composition is public API | **PASS** | Compose runtime 1.12.1: `PausableComposition(applier, parent)`, `setPausableContent`, `PausedComposition.resume/apply/cancel`, no opt-in. `B1SubcompositionTest.pausableCompositionIsPublicApiAndPausesAtEveryRestartableCall` |
| Slice granularity | **CHANGED-DESIGN** (see below) | The runtime asks `shouldPause` before each skippable call it inserts. A "pause" **defers** that scope, and composition continues with its siblings, each also deferred. The next `resume` composes every deferred scope **in full, without asking**. So a slice is bounded by the previous slice's frontier, not by the budget: 30 lines in a column, at 2 checks per slice, composed as `[0,0,0,0,1,29,0,0]`. Member composables with an unstable `this` are not pause points |
| Which effects the held dispatcher holds | **PASS** | Held: `LaunchedEffect`, `produceState`, and `rememberCoroutineScope().launch`. They run when it is released, at the bind. Not held: `SideEffect` and `DisposableEffect`, which are synchronous and run at apply. `B1SubcompositionTest.heldEffectsDoNotStartUntilReleasedAndSynchronousEffectsDo`. keliver-compose's `BackHandler` uses a `LaunchedEffect` too, so inside an entry it is held until the bind. A `collectAsState` in a shell would show its initial value while held |
| Lazy layouts' own effects in a hidden entry | **PASS** | A guest lazy list needs no effect to emit its window: the window comes from the host's viewport report. The one effect it launches, its state's binding (which scroll fields the guest reads), is held like any other. `aGuestLazyListInAHeldEntryNeedsNoEffect` |
| Composition locals into the sub-composition | **PASS** | `currentCompositionLocalContext` at the entry, provided around the content. A change in the main composition reaches the entry. `compositionLocalsReachTheSubCompositionAndFollowTheMain` |
| One Redwood applier fed by two recomposers; I14 with both orders, forced | **PASS** | `oneApplierTwoRecomposersEachOrderForced`, `onOneClockTheSubCompositionsFrameAndTheMainsShareABatch`. In `B1EpochRuleTest`, state first, the shell stays inert until the content's frame. Content first, the bound content is inert until the state's frame. The non-revealing path keeps the list until the content arrives. A park coalesced before a tap never draws the last item |
| The reveal protocol on gate A's container (every 3.7 item), with I12, I13 and I14's host tests | **PASS**, with the two findings below | `B1RevealProtocolTest` (23), `B1EpochRuleTest` (6), `B1EntryLifecycleTest` (7). The list follows |
| Slice budget: ≤ 8 ms of guest work per slice on the A12 (≈ 0.3–0.7 ms on the Mac), stated before measuring | **FAIL** → CHANGED-DESIGN | Table below: the smallest slices on the Mac are 2.2 ms (simple) and 12 ms (heavy) at the median of each open's largest slice |
| Recompose-when-read hazard: a debug counter | **PASS** (the counter works) | `B1Nav.preparedRecompositions()` (the entry recomposer's `changeCount` since it became Prepared). A shell that reads only its route: 0 after 3 pushes, 3 pops and 3 ticks. One that reads the stack depth: 6. `preparedEntriesRecomposeOnlyWhenTheyReadWhatChanges` |
| Structure that differs per item | **not measured** | The profile's `heavy=2` (varied) was not run with slices |

### The host tests (I12, I13, I14), including round 3's list

All are on the stopped host clock. The guest runs only when a test lets it. In the timed tests its
bind batch comes "150 ms after the click".

- **I12:** a guest that never answers: the indicator at 0.7 s, the list and `cancelReveal` at
  1.0 s, and a guest that catches up ends on `[List]` without starting the item's load. A `Bind`
  whose content never arrives: `revealTimeout(Binding)` at 1.0 s. An answer at 0.85 s goes live.
  Stopped at 200 ms and started 10 s later: no timeout. A guest stalled 2 s with backs at 20 and
  300 ms: at the limit the callback goes and the held back reaches the activity, and no frame shows
  the detail. A guest that never acks: 10 s of list frames; a later back reaches the guest; a later
  navigation is not drawn.
- **I13:** `Decline(noNavigation)` shows the list in the decline's frame. `otherKind` shows the
  login in the frame after the decline, with no list frame between (login non-rebindable and
  rebindable). `otherKind` then back before the login is effective: the rebindable login is parked,
  the ack lists it with its `e_ack`, and `Cancelled` holds until its paused composition is
  complete. Back at 0, 20, 80 and 200 ms. Two backs within 100 ms with the guest busy: the second
  is held and re-dispatched after the ack, and a third is dropped. Back then a re-tap within 50 ms,
  with the click in the ack's batch and in the batch after it: in the second the parked entry is
  bound in place. A two-finger tap reveals once. Non-clicks: a disabled row, a trailing button and
  a press that moves off the row do not reveal; the row itself does. A tap on the shell reaches
  nothing and shows the indicator at once; after the bind the same tap reaches the bound id. An
  unrelated batch between the click and the answer changes nothing. The revealed entry removed, then
  a bind of another entry of the kind: the list meanwhile, the callback kept, then `otherKind`. A tap
  during a slice composes fresh. The guest killed at 50 ms. The code swapped at 50 ms and between
  the click and the next composition (no reveal callback left, N4). Activity recreation in
  `Revealed`, `Binding` and `Cancelled`: the same drawing, and back stays the host's.
- **I14 / round 3:** the ack first with the parked content a batch later (`Cancelled` holds until
  `e_ack`). The state first with the content coalesced (`theParkCoalescedWhileATapComes…`).
- **Guest only:** a cancel for an unknown token only acks. A cancel after the guest already went
  back only acks. A cancel after an `otherKind` push pops it. A cancel after the bind parks the
  entry. A keyed effect starts at the bind and stops at the park. An effect that outlives the visit
  is caught by the park check, and the entry is disposed.

### Slice measurements (Zipline QuickJS 2026-06-04 on the Mac, 3 warm-up + 20 iterations)

The budget below is a count of `shouldPause` checks per slice, not a clock: QuickJS's `Date.now`
steps in milliseconds. "Max slice" is the median over the 20 opens of each open's largest slice. A12
is the Mac figure × 12 (the guest profile's ratio; × 30 for tiny steps). What is composed is the
**full detail for an item**, the worst case for a shell; a real shell (the loading UI) is smaller.

| Detail | Checks per slice | Slices | Max slice (p90 / max) | Sum of slices | Unpaused (one slice / `setContent`) |
|---|---|---|---|---|---|
| simple | 4 | 15 | 2.16 ms (2.37 / 5.70) | 18.64 ms | 6.20 / 8.53 ms |
| simple | 16 | 6 | 2.70 ms (2.78 / 3.05) | 11.48 ms | |
| simple | 64 | 2 | 4.33 ms (4.48 / 8.40) | 7.56 ms | |
| heavy | 4 | 19 | 22.07 ms (23.91 / 29.10) | 113.95 ms | 26.33 / 31.94 ms |
| heavy | 16 | 12 | 12.32 ms (12.54 / 14.15) | 82.05 ms | |
| heavy | 64 | 5 | 12.00 ms (12.24 / 14.98) | 45.78 ms | |

The main composition's step that adds the entry costs 1.3 ms. The batch after the last slice
(applied and sent) costs 1.0 ms simple and 4.4 ms heavy. Cancelling after one slice costs 0.01 ms,
the same as the harness's empty step.

**Reading.** The smallest largest slice is 2.2 ms for the simple detail and 12 ms for the heavy one:
about 26 ms and 144 ms on the A12 at ratio 12. The budget is 8 ms. Smaller budgets do not help:
the frontier effect puts a whole section into one resume (heavy at 4 checks: 22 ms). They also
cost more in total: 3× (simple) to 4.3× (heavy) the unpaused composition, because every deferred
scope is entered twice. The unpaused composition is 6–9 ms simple (≈ 75–100 ms on the A12) and
26–32 ms heavy (≈ 320–380 ms).

## Findings that change (B)'s design

1. **Slices are bounded by the frontier, not the budget** (above). As specified, slicing cannot keep
   a tap's wait under 8 ms of A12 guest work.
2. **The coalesced park** (`theParkCoalescedWhileATapComes…`,
   `withoutTheComposedParkRuleACoalescedRebindShowsTheLastItemsData`). The sequence is: item 1
   live, back (the park, `Detail(1)` → shell, epoch e+2), then a tap on item 3 before the park's
   content composed. The entry recomposes `Detail(1)` straight into `Detail(3)` at e+3. The epoch
   rule cannot see this, because the content IS at the bound epoch. But `produceState(null, id)`
   remembers its value without the key, so item 1's data shows under item 3. The spike's rule
   (`bindOnlyComposedParks`, on) binds a parked entry only once its park has composed. Otherwise
   the tap composes fresh, takes the non-revealing path, and the parked entry is dropped.
3. **Stale click lambdas after a bind**
   (`aBindRefreshesAClickLambdaWhoseOnlyChangeIsWhatItCaptured`; **fixed on main since the 2026-12-05
   spike: after the merge of 2026-12-20 the test records the fixed behaviour**). Before the fix,
   `ModifierEventElement` (gate A and
   `keliver-compose-core-compose`) equals every other event element. So
   `Text("Pay", Modifier.clickable { pay(id) })` is **skipped** when a bind changes only `id`, and
   the shell's lambda (id null) stays the handler. A bind in place makes this the common case, but
   the hazard is general: any recomposition where only a click lambda's captures change. The
   workaround in app code is to read the value through a `State` (`rememberUpdatedState`); the
   fixture's "Buy" button does this.

## Real shells (decision 1 (d), 2026-12-05)

The owner chose (d): measure real shells, on the A12, before choosing (a) or (b) per kind. The
shells are in `sample/threeway-guest/.../B1Shells.kt`. They are the loading shells an app would
write for the bench's kinds under (B)'s design.
- 3.2's "What the shell looks like" and 3.4's M7 say a revealable kind's shell **is its loading UI**:
  the destination's own layout for an item whose data has not arrived (the design's
  `DetailScreen(id: Long?)` → `DetailLayout(order = null)`).
- The bind fills the shell in place, so nodes do not move (I4b). The shell therefore keeps every
  fixed label, section title and action.
- Each data text becomes one placeholder bar at the text's line height (decision 13: bars).
- The loading semantics are the header's title, a real `Text("Loading…")`, in the slot the bind
  fills with the route's title (3.4: "texts at nodes the arguments feed aside").
- Skeleton rows that data replaces would be `shellOnly()`. That modifier does not exist yet, so it
  is a comment.

| Shell | What it is | Widgets |
|---|---|---|
| `simple` | `DetailShell`: the header with Back and "Loading…", the amount and the status chip as bars, the four field labels with a bar per value, a bar for the footer | 23 (the full simple detail: 22) |
| `heavy` | `HeavyDetailShell`: the header, the amount row, the four chips as bars, four sections with their titles and six labels each and a bar per value, the three actions (real: an app draws its buttons while it loads), a bar for the footer. The `varied` banner is absent (3.4: a kind whose structure above the fold varies is not revealable unless the shell reserves the space) | 99 (the full heavy detail: 102) |
| `list` | `ListShell`, the large but realistic case: the order list's loading UI, with the header, the two actions, a bar for the count line and **16 skeleton rows** of 72 dp (a title and a subtitle bar, an amount and a chip bar). 16 rows fill 3.4's tallest first viewport (891 dp) | 139 |
| `full` | Not a shell: the detail with its data (simple or heavy), the worst-case reference B1's first numbers measured | 22 / 102 |

### Mac numbers (Zipline QuickJS 2026-06-04, 3 warm-up + 20 iterations, 2026-12-05)

"One go" is one slice with no pause: composition and apply (`slice` at 10⁶ checks). "Step" is the
whole unpaused step: the main composition adds the entry, then composition, apply and the batch
sent. The largest slice is the median over the 20 compositions of each one's largest slice (p90 in
brackets). **A12 estimates are the Mac × 12** (the guest profile's ratio for whole compositions;
tiny steps are up to × 30). They are estimates; the A12 run below replaces them. The budget, 8 ms per
slice on the A12, is ≈ 0.67 ms on the Mac at × 12.

| Case | One go | Step (p90) | 4 checks: slices, largest (p90), sum | 16 checks | 64 checks | A12 est.: one go / best largest slice |
|---|---|---|---|---|---|---|
| `simple` shell | 5.67 | 7.33 (7.57) | 15, 2.57 (2.81), 19.22 | 6, 2.75 (2.92), 9.86 | 2, 4.56 (4.69), 7.23 | **68 / 31 ms** |
| `heavy` shell | 23.55 | 27.20 (28.06) | 19, 16.20 (16.86), 108.58 | 12, 10.96 (11.26), 74.73 | 5, 10.71 (10.98), 41.19 | **283 / 129 ms** |
| `list` shell (16 rows) | 26.98 | 30.81 (31.77) | 30, 19.69 (20.30), 182.12 | 20, 12.23 (12.66), 117.56 | 9, 12.19 (12.70), 49.77 | **324 / 146 ms** |
| `full` simple detail | 5.90 | 8.15 (8.56) | 15, 2.10 (2.13), 18.22 | 6, 2.51 (2.53), 10.82 | 2, 4.09 (4.24), 7.09 | 71 / 25 ms |
| `full` heavy detail | 25.31 | 32.02 (32.80) | 19, 21.42 (21.60), 110.90 | 12, 11.87 (12.17), 78.37 | 5, 11.59 (11.88), 44.91 | 304 / 139 ms |

All times are in ms. Starting a pausable composition costs 1.2–1.4 ms (the main composition adds the
entry). The batch after the last slice costs 0.8 ms (simple shell), 3.0 ms (heavy shell), 2.5 ms
(list shell), 1.0 ms (simple detail) and 4.2 ms (heavy detail). Raw lines: `QUICKJS_B1` in the run's
output and `<out>/b1shells.jsonl`.

**Reading.**
- **A real shell costs about what the full detail costs.** The simple shell takes 5.67 ms against
  5.90 ms; the heavy shell 23.55 ms against 25.31 ms. M7 makes the shell the destination's layout,
  and composition costs per node (≈ 0.24 ms per widget on the Mac here), not per string. So (d)'s
  premise that "real shells are smaller" holds only by the 2–8 % that the data texts cost. The
  16-row list skeleton costs more than the heavy detail.
- **No case fits the budget on the estimate, in one go or sliced.** Even the 23-widget simple shell
  is ≈ 68 ms in one go on the A12, and its smallest largest slice is ≈ 31 ms. That is 4× the budget
  at the finest slicing, because of the frontier (finding 1).
- **At ≈ 3 ms per widget on the A12**, an 8 ms slice holds about 3 widgets. App-structured slices
  (decision 1 (b)) would need sections that small, so (b) as written does not reach the budget
  either. If the A12 confirms the ratio, the choice is between the budget and the tap delay: (a)
  one go with a tap delay up to ≈ 70 ms (small kinds) to ≈ 300 ms (heavy), or (b) with sections
  sized to an accepted delay, not to 8 ms.

## A12 shells run (the run sheet)

**Nothing here has been run on a phone** (the emulator dry run is at the end of this section). The
kit is the sample's benchmark build with the `b1`
experiment (`x=b1`, `bench=b1`):
- The guest: `B1Kit.kt`, the service `ThreewayB1`.
- The host: `B1ShellsKit.kt`, driven from `ThreewayActivity.runBench`.
- On the device: `run.sh` and `analyse.sh` in this directory.

It is the cheapest honest route, for two reasons:
- It is the app's real guest on the phone's QuickJS: the same bundle, the same Zipline thread and
  the same generated Gate A widgets.
- No new harness is needed. Running the profile's JVM QuickJS harness on Android would need an
  instrumented test that loads the profile's bundle into an Android Zipline, which is new code
  with its own differences.

After the list's data is drawn, the host asks the guest to compose each case HIDDEN, in its own
`EntryComposition`, through the same spike code (`src/b1Guest`, compiled into the guest). The hidden
entry is the container's FIRST child: the container shows its last entry, so the list stays on
screen and the hidden entry is never laid out. Each guest call runs synchronously on the Zipline
thread, and the host times it there with `System.nanoTime`:
- **unpaused:** `prep:<case>`, then the host waits for the frame that makes the entry, then `now`
  composes and applies the case in one call;
- **per budget** (4, 16, 64 and 10⁶ checks): `start`, then one `slice:<checks>` per call until the
  last slice applies;
- `reset` between compositions, waiting for the frame that removes the entry.

Each way runs 3 + 20 times. The guest's own `Date.now` reading (`guestMs`, 1 ms steps) is logged as
a cross-check, and 200 empty calls give the bridge's own cost (`nopMs`). The batch the guest sends in
its next frame is not timed (the Mac's "batch" figures above). **`now` is the Mac's "one go"
column**, so the A12 `now` divided by the Mac's one go is the ratio the estimates assumed.

Arms (`run.sh`): `shells` = `x=b1` (the three shells and the simple detail) and `heavy` = `x=b1,heavy`
(the heavy detail), 3 launches each (`R=3`). `analyse.sh` prints per launch and case the unpaused
median and p90, and per budget the slices, the largest slice and the sum. Then it gives one verdict
per case against 8 ms (`BUDGET=<ms>` to change it):
- `one-go`: the unpaused p90 is within 8 ms in every launch;
- `slices@<n>`: the largest slice's p90 is within 8 ms at `<n>` checks per slice, in every launch;
- `neither`.

### The stage B1 (self-contained: run it after A6b's stages)

The stage stands alone. It can follow NF5 A6b's rerun in the same phone session, and it shares
nothing with A6b's stages:
- **Its own build.** It needs **this PR's** `dev.keliver.sample` benchmark build, NOT A6b's. A6b's
  APK (branch `feat/nf5-a6b-order`) has no `bench=b1` (no `B1ShellsKit`, no `ThreewayB1`, no
  `B1Kit.kt` in its guest). So the session **reinstalls** in step 2, and a later stage reinstalls its
  own build.
- **Its own folder:** `/data/local/tmp/nf5b1`, removed in step 7.
- **No phone setting is changed.** It uses only `dev.keliver.sample`; the benchmarks APK is not used.
- **Its end state:**
  - `/data/local/tmp/nf5b1/done.txt` printed `done` (or `stopped: battery …`), and the outputs are
    pulled to `N/b1`;
  - the folder is removed;
  - `dev.keliver.sample` is force-stopped and stays installed with this PR's build;
  - the app's results file (`/sdcard/Android/data/dev.keliver.sample/files/threeway-results.txt`)
    has gained this stage's lines. `run.sh` reads only lines added after each launch, so earlier
    stages' lines do not matter.

### Steps

Conventions as A6's (`docs/nf5-a6/README.md`, on its own branch until it merges):
- `R` is a checkout of this PR's head; `N` a scratch directory; `SERIAL` the A12's serial from
  `adb devices`.
- Every `am` call names `dev.keliver.sample` only; no step changes a setting.
- Never `adb kill-server`, `start-server`, `connect` or `disconnect`.
- Battery ≥ 30% or charging.

**0. The phone.** `adb devices`, the Android version, `adb -s SERIAL shell dumpsys battery`. Record
the power state. `run.sh` stops before a launch when the battery is below 30% and not charging (exit
3, `done.txt` says why; charge, then `run.sh <arm> ...` for the rest).

**1. The build** (about 15 minutes warm), from `R` with no local changes, JDK 17. The sample's own
wrapper (`sample/gradlew`) is required: the root's Gradle 9.7.1 cannot apply the sample's AGP 8.13.2.
Use a different `M2` from A6b's build, or rebuild after it; the two branches' libraries differ.

```
git -C R rev-parse HEAD
M2=$(cd N && pwd)/m2
./gradlew publishToMavenLocal -Dmaven.repo.local=$M2 -PkeliverVersion=0.0.0-gateb \
  -PkeliverComposePrototype -DRELEASE_SIGNING_ENABLED=false
(cd sample && ./gradlew --no-daemon :host-android:assembleBenchmark \
  -Dmaven.repo.local=$M2 -PkeliverComposePrototype)
shasum -a 256 sample/host-android/build/outputs/apk/benchmark/host-android-benchmark.apk
```

Record the commit and the APK's size and sha256. The dry run's APK was built from `54f52bc8c` (later
commits on this branch change only docs and `run.sh`): 20,834,623 bytes, sha256
`0306ab2a29459728d7e288c907de74c287c270549e61b71852d66ffcd1643e0c`. A build of a later head differs
in bytes; record its own.

**2. Install** (REPLACES whatever build the previous stage installed; `-r` keeps the app's data,
which the stage does not rely on):

```
adb -s SERIAL shell am force-stop dev.keliver.sample
adb -s SERIAL install -r -d sample/host-android/build/outputs/apk/benchmark/host-android-benchmark.apk
adb -s SERIAL shell am broadcast -a androidx.profileinstaller.action.INSTALL_PROFILE \
  -n dev.keliver.sample/androidx.profileinstaller.ProfileInstallReceiver
adb -s SERIAL shell cmd package compile -f -m speed-profile dev.keliver.sample
```

**3. The files.**

```
adb -s SERIAL shell mkdir -p /data/local/tmp/nf5b1
adb -s SERIAL push R/docs/nf5-b1/run.sh R/docs/nf5-b1/analyse.sh /data/local/tmp/nf5b1/
```

**4. Run** (about 30 minutes on the estimate for `shells` and `heavy`: 6 launches; **since 2026-12-22 `run.sh`'s default
also runs `sections`, `anim`, `animheavy` and `bind`, about 45 minutes more at R = 3 (about 80 minutes in total: 30 + 45
= 75, plus the app's starts), 24 launches in all: "Review round" below**;
on the emulator a `shells` launch took
60 s and a `heavy` one 18 s, so on the A12 about 8 and 2.5 minutes. Detached; `R=1` before `nohup`
is the dry run's short form; `run.sh` waits 30 minutes at most per launch):

```
adb -s SERIAL shell '(nohup sh /data/local/tmp/nf5b1/run.sh < /dev/null > /data/local/tmp/nf5b1/log.txt 2>&1 &)'
```

Done when `adb -s SERIAL shell cat /data/local/tmp/nf5b1/done.txt` prints `done`.

**5. Check the run.** `adb -s SERIAL shell cat /data/local/tmp/nf5b1/log.txt /data/local/tmp/nf5b1/out/run.log`:
there should be no `TIMEOUT` line, and one `DONE` line per launch (3 per arm).

**6. Read the table:** `adb -s SERIAL shell cat /data/local/tmp/nf5b1/out/analysis.txt`. First check
that no line says `FAILED` or `ERROR`, then read `-- verdicts`. Then read each case's `unpaused`
against the Mac's "one go" (the ratio).

**7. Keep everything, then clean the phone.**

```
mkdir -p N/b1 && adb -s SERIAL pull /data/local/tmp/nf5b1/out N/b1/
adb -s SERIAL shell rm -rf /data/local/tmp/nf5b1
```

The app stays installed (this PR's build, force-stopped). The stage is over; the next stage
installs its own build.

**8. Record** the phone, its power state, the commit, the APK, the table and the verdicts in this
README (a dated section), in its own PR. The owner then chooses (a) or (b) per kind (decision 1).

**What the phone session runs, in one block** (after A6b's step 7; `R`, `N` and `SERIAL` as above; the
APK already built as in step 1):

```
adb -s SERIAL shell dumpsys battery
adb -s SERIAL shell am force-stop dev.keliver.sample
adb -s SERIAL install -r -d R/sample/host-android/build/outputs/apk/benchmark/host-android-benchmark.apk
adb -s SERIAL shell am broadcast -a androidx.profileinstaller.action.INSTALL_PROFILE \
  -n dev.keliver.sample/androidx.profileinstaller.ProfileInstallReceiver
adb -s SERIAL shell cmd package compile -f -m speed-profile dev.keliver.sample
adb -s SERIAL shell mkdir -p /data/local/tmp/nf5b1
adb -s SERIAL push R/docs/nf5-b1/run.sh R/docs/nf5-b1/analyse.sh /data/local/tmp/nf5b1/
adb -s SERIAL shell '(nohup sh /data/local/tmp/nf5b1/run.sh < /dev/null > /data/local/tmp/nf5b1/log.txt 2>&1 &)'
# poll until it prints done (about 30 minutes for shells + heavy; about 80 minutes with the four stages added, see "Review round"; the
# NUMBERS TO READ: the bind's largest step p90 against 100 ms and its `all` for SECTIONS.md's A12 column, never `sumMs`)
adb -s SERIAL shell cat /data/local/tmp/nf5b1/done.txt
adb -s SERIAL shell cat /data/local/tmp/nf5b1/log.txt /data/local/tmp/nf5b1/out/run.log /data/local/tmp/nf5b1/out/analysis.txt
mkdir -p N/b1 && adb -s SERIAL pull /data/local/tmp/nf5b1/out N/b1/
adb -s SERIAL shell rm -rf /data/local/tmp/nf5b1
```

### The dry run, 2026-12-05 (the emulator, not a phone)

The whole stage ran end to end on the Mac's emulator (`emulator-5554`, AVD `keliver_a12_api35`,
Android 15, arm64, headless).
- The steps: the APK above was installed with `install -r -d`, the files pushed to
  `/data/local/tmp/nf5b1`, then `R=1 nohup sh run.sh`. Both arms launched, measured every case and
  logged `"b1":"end"`, with no `TIMEOUT`, `ERROR` or `FAILED` line.
- The timing: `shells` took 60 s and `heavy` 18 s.
- The analysis: `analyse.sh` ran on the emulator's own `sh` and `awk` and printed the table and
  verdicts below.
- Not exercised: step 7. The outputs were read in place with `cat`, not pulled. The emulator was
  shut down before the folder was removed.

The machine was building other agents' work at the same time (load 8 at the start), so the times
are a check of the kit, not a measurement. They are the emulator's: arm64 on the Mac's own cores,
about the Mac's speed.

| Case | Unpaused `now` (p90) | 4 checks: slices, largest (p90), sum | 16 checks | 64 checks | One slice |
|---|---|---|---|---|---|
| `simple` shell | 15.73 (32.77) | 15, 9.27 (24.88), 42.97 | 6, 4.97 (22.31), 17.35 | 2, 6.99 (10.98), 11.16 | 9.04 |
| `heavy` shell | 35.21 (46.28) | 19, 27.18 (47.85), 164.77 | 12, 22.18 (34.28), 128.43 | 5, 21.24 (30.66), 63.40 | 39.74 |
| `list` shell | 61.37 (106.22) | 30, 25.24 (49.62), 252.70 | 20, 13.93 (24.26), 138.24 | 9, 14.26 (16.06), 60.87 | 31.48 |
| `full` simple detail | 7.42 (10.92) | 15, 3.02 (5.61), 24.64 | 6, 3.77 (7.48), 14.12 | 2, 5.49 (7.34), 9.36 | 7.52 |
| `full` heavy detail | 34.21 (43.75) | 19, 25.11 (26.67), 135.99 | 12, 15.05 (18.04), 96.82 | 5, 14.26 (16.80), 53.38 | 33.16 |

All times are in ms. The bridge's empty call costs 0.09–0.15 ms; starting a pausable composition
costs 0.12–0.27 ms. The guest's own clock agrees with the host's to 1 ms (`unpausedGuestMs` 15, 35,
61, 7 and 34).
- **What the dry run shows:** the kit works end to end.
  - The slice counts are the Mac's exactly (15/6/2/1, 19/12/5/1, 30/20/9/1): the same composition
    pauses at the same points.
  - The shells cost what the Mac said, relative to the details.
  - The verdicts print. On this load-noisy run `full-simple` was `slices@64` and every other case
    `neither`.
- **What it does not show:** anything about the A12. Its emulator verdicts are not evidence.

## A12 result (2026-12-05)

The stage above ran on the A12 as written, after NF5 A6b's phone session, with no build. Files:
[`results-a12/`](results-a12/) (`analysis.txt`, `run.log`, and the raw `shells.txt` and
`heavy.txt`).
- **The phone:** a Galaxy A12 (SM-A125F), Android 12.
- **The APK:** the dry run's build of `54f52bc8c`, installed with `pm install -r -d` after
  profileinstaller's broadcast and `speed-profile`. It replaced A6b's build. On the phone it is
  20,834,623 bytes, sha256 `0306ab2a29459728d7e288c907de74c287c270549e61b71852d66ffcd1643e0c`,
  identical to the file pushed.
- **The scripts:** `run.sh` and `analyse.sh` from `d3604878a`.
- **Arms:** `shells`, then `heavy`, R = 3, from 06:22 to 06:43 IST, then one extra `shells` arm
  (below). Each `shells` launch took
  282–288 s and each `heavy` launch 104 s. There was no `TIMEOUT`, `ERROR` or `FAILED` line.
- **Power and thermal:** recorded before every launch (`run.log`). AC power and 100% throughout.
  The battery was at 22.0–23.4 °C in `shells` and 23.7 °C in `heavy`. Thermal status was 0
  throughout. The load average was about 22–23 throughout (the phone's normal level in earlier
  sessions too).

**Every verdict is `neither`, in all 3 launches** (`analysis.txt`, budget 8 ms per slice):

```
simple: neither (3 launches)
heavy: neither (3 launches)
list: neither (3 launches)
full-simple: neither (3 launches)
full-heavy: neither (3 launches)
```

The numbers, per case (ms). Each cell gives the median over the 3 launches of each launch's figure,
with the range across launches in brackets.

| Case | `now` median | `now` p90 | One slice p90 | Smallest largest slice: median, p90 (checks) | A12 `now` ÷ Mac one go |
|---|---|---|---|---|---|
| `simple` shell (23 widgets) | 67.57 (66.72–70.72) | 70.28 (70.11–78.24) | 68.86 | 31.85, 35.10 (4) | 67.57 / 5.67 = **11.9** |
| `heavy` shell (99) | 262.91 (259.67–267.08) | 282.63 (279.68–299.71) | 273.59 | 119.61, 135.99 (16) | 262.91 / 23.55 = **11.2** |
| `list` shell (139) | 302.65 (302.13–305.33) | 326.12 (323.55–329.51) | 316.86 | 142.45, 157.63 (64) | 302.65 / 26.98 = **11.2** |
| `full` simple detail (22) | 69.14 (69.03–69.18) | 71.02 (70.62–71.91) | 72.50 | 25.81, 29.68 (4) | 69.14 / 5.90 = **11.7** |
| `full` heavy detail (102) | 289.61 (285.30–292.46) | 316.92 (302.23–321.19) | 292.51 | 128.58, 141.03 (16) | 289.61 / 25.31 = **11.4** |

- **"One slice p90"** is the p90 of the composition run as a single slice (10⁶ checks), which is
  the same work as `now`.
- **"Smallest largest slice"** is the smallest per-composition largest slice any budget reached.
  It is the slice no budget can split further (the frontier, finding 1); its p90 is the tap delay
  sliced composition still costs.
- **Every timed call includes the bridge's empty call**, 1.2–1.7 ms on the A12 (`nop`). Slicing pays
  it once per slice.
- **Slicing's total** (the sum of slices) is 1.2–1.9× the one go at 64 checks, and 3.3–6.8× at 4
  checks.

**The ratio** of the A12's `now` to the Mac's one go is **11.2–11.9**, nearer 12 than 30. The ×12
estimates held: they were within 10% of every case (68 vs 67.6, 283 vs 263, 324 vs 303 ms).

**Per widget**, one go costs 2.9 ms (simple shell), 2.7 ms (heavy shell) and 2.2 ms (list shell). So
an 8 ms slice holds about 3 widgets.

### The answers for the owner's decisions

1. **Does any real shell fit 8 ms on the A12? No.**
   - None fits in one go.
   - None fits at any slice budget: the smallest largest slice is 31.85 ms for the simple shell,
     4× the budget, and 120–142 ms for the others.
   - The tap delay one go costs, as the p90 of `now` (median of the 3 launches, worst launch in
     brackets):

     | Kind | Tap delay, one go |
     |---|---|
     | simple shell | **70 ms** (78) |
     | heavy shell | **283 ms** (300) |
     | list shell | **326 ms** (330) |
     | full simple detail | 71 ms |
     | full heavy detail | 317 ms |

2. **Per kind, one go or app-structured slices** (a reading of the numbers; the owner decides):
   - **The simple kind: one go (a).** Slicing would cut its worst wait only from ≈ 70 to ≈ 35 ms,
     at 1.8–3.5× the total work, and 35 ms still misses 8 ms.
   - **The heavy and list kinds: not one go.** A 280–330 ms wait for a tap that lands during the
     preparation is longer than the open (B) is meant to save. Pausable slices do not help: the
     frontier keeps the largest slice at 120–160 ms. So these kinds need app-structured slices (b).
     The sections would be sized to an accepted delay, not to 8 ms (at 2.2–2.9 ms per widget, 8 ms
     is 3 widgets). For example, sections of about 20–25 widgets make about 60–70 ms each, so a
     heavy shell would take 4–5 idle frames to prepare. The alternative is not to prepare these
     kinds.
   - **Either way the 8 ms budget is not reachable** on the A12 with Gate A's guest composition as
     it is. The budget decision ("Decisions", "Still needed") is therefore now needed: replace
     8 ms with an accepted tap delay per kind, or prepare no kind.

**The extra `shells` arm (R = 3, 06:44–06:59 IST).** It checks the spread from launch to launch.
Files: [`results-a12/shells-extra/`](results-a12/shells-extra/). Its `analysis.txt` re-reads the
first `heavy.txt`, so the `heavy` lines there are the first run's.
- Power and thermal: AC power, 100%, 23.3–23.8 °C, thermal status 0.
- The same verdicts: `neither` for all four cases, in 3 of 3 launches.

The `now` figures, extra arm against the first arm (ms):

| Case | Extra: `now` | Extra: `now` p90 | First arm: `now` | First arm: `now` p90 |
|---|---|---|---|---|
| `simple` shell | 67.32–68.61 | 71.18–72.91 | 66.72–70.72 | 70.11–78.24 |
| `heavy` shell | 260.70–272.37 | 276.80–280.89 | 259.67–267.08 | 279.68–299.71 |
| `list` shell | 301.42–302.30 | 321.78–344.69 | 302.13–305.33 | 323.55–329.51 |
| `full` simple detail | 69.57–70.20 | 72.80–74.89 | 69.03–69.18 | 70.62–71.91 |

The smallest largest slices in the extra arm were 30.2–30.8 ms (simple, 4 checks), 115.6–119.9 ms
(heavy, 16), 137.8–147.1 ms (list, 64) and 24.9–25.5 ms (simple detail, 4). Six launches of each
shell agree within about 4% on `now`.

**The end state:**
- `/data/local/tmp/nf5b1` is removed.
- `dev.keliver.sample` is force-stopped and stays installed with this PR's kit build (`54f52bc8c`,
  sha256 `0306ab2a…643e0c`), which replaced A6b's build.
- The raw outputs are in the maintainer's scratch directory, not the repo.

**What was not run:** iOS; `heavy=2` (varied structure); the batch the guest sends after the last
slice (the Mac's "batch" figures, 0.8–4.2 ms there, ≈ 10–50 ms at the ratio); a tap actually
arriving during a preparation (the delay above is the composition's time, not a measured tap); the
iPhone.

## Decisions

**Decided by the owner on 2026-12-20** (the slice budget and decision 1; they replace "Still needed"
below).
- **(i) The slice budget is a PROVISIONAL tap-delay limit: at most 100 ms of guest work per
  preparation call on the A12.** It replaces 8 ms, which no real shell meets (A12, one go, p90:
  simple 70, heavy 283, list 326 ms; the smallest largest slice 32, 120 and 142 ms). A speed spike
  (branch `feat/nf5-b1-speed`: cheaper shells, slices that respect a small budget) runs in parallel;
  the limit is tightened before 0.5.0 if it delivers.
- **(ii) Decision 1, per kind.** The simple kind: **(a) one go.** The heavy and list kinds: **(b)
  sections at the screen's own blocks** (cards, list rows, top-level children), each at most 100 ms
  on the A12. A kind whose sections cannot be cut under 100 ms is not prepared: it opens the
  ordinary way, no worse than today.
- **(iii) Preparation pauses at touch-down.** After the host's press signal no new preparation work
  starts (B3's idle policy). A tap fires on finger-up, usually 50-150 ms later, so a running section
  mostly finishes first.

**B1's gate verdict, against (i)-(iii).**
- **Feasible with public Compose API: yes** (`PausableComposition`, held effects, locals, one applier
  fed by two recomposers; the 3.7 table above).
- **I12, I13 and I14 hold with both recomposer orders: yes** (36 host tests, both orders forced).
- **The budget, per the provisional limit: met on the A12 numbers for the simple kind** (one go 70 ms
  p90, 78 in the worst launch, under 100). **Not shown for heavy and list:** one go is 283 and 326 ms,
  and the sections of (b) were neither built nor measured. The estimate is 2.2-2.9 ms per widget
  (sections of about 25 widgets = 60-70 ms). If a section cannot be cut under 100 ms the kind is not
  prepared; that is the stated fallback, not a failure of the gate.
- **Unverified (the "A12 follow-up" section below):** a tap arriving during a preparation (how often,
  how long), the touch-down pause in a realistic session, MS4-20d's animated-values arm, the sectioned
  shells' largest section on the A12, and iOS.

**The earlier rulings, 2026-12-05.**
- **1: the owner chose (d).** Measure real shells on the A12 first (above: the shells, the Mac
  numbers, the run sheet). Then choose (a) one go or (b) app-structured slices per kind from those
  numbers.
- **2: the maintainer ruled (a).** Bind only composed parks, as implemented
  (`bindOnlyComposedParks`).
- **3: the maintainer ruled FIX.** A separate product PR (branch `fix/modifier-event-equality`)
  makes `ModifierEventElement` compare its lambda. This spike does not touch `ModifierEventElement`.
  Its characterization test recorded the behaviour at the time; on 2026-12-20, with the fix on main
  merged, it was flipped and renamed `aBindRefreshesAClickLambdaWhoseOnlyChangeIsWhatItCaptured`.
- **4: the maintainer ruled as written.** The in-band encoding is spike-only.

**Was "Still needed" (2026-12-05); decided on 2026-12-20 above:** the per-kind choice (a) or (b) and
the budget itself. The reading then was (a) for the simple kind and (b) for heavy and list, with an
accepted tap delay in place of 8 ms.

The options as first written (kept for the record):

1. **Slices (finding 1).** Options:
   - (a) No slices: compose the Prepared shell in one go while idle. A tap that arrives during it
     waits up to the whole composition (simple ≈ 75–100 ms on the A12).
   - (b) Slice by app structure: the kind's shell is a skeleton, and its sections are added in later
     idle frames, each its own small composition or gated by a frame counter. The budget then holds
     by construction, but it needs a shell API and lint.
   - (c) Keep pausable slices with a coarse budget and accept a tap delay of up to the largest
     section (simple ≈ 26 ms, heavy ≈ 144 ms on the A12).
   - (d) Measure the shells on the A12 at B5 first. Real shells are smaller than the full detail
     measured here.

   Recommendation: (b) for heavy kinds, (a) for small ones, with (d) before committing.
2. **Coalesced park (finding 2).** Options:
   - (a) Bind only composed parks. This is implemented: a tap within one guest frame of a back
     composes fresh.
   - (b) A rule that keyed state is the app's duty (`remember(route)`), plus a generated test that
     forces the coalescing.
   - (c) Compose the park synchronously at the pop.

   Recommendation: (a). Its cost is only a fresh compose on a re-tap within one guest frame.
3. **Stale click lambdas (finding 3).** This is a product fix outside this spike. Make
   `ModifierEventElement` compare its lambda (identity), so the stub recomposes. The wire chain is
   unchanged, so nothing is resent. Or document `rememberUpdatedState` for shells. The first is
   recommended, with a test; it touches the generator's runtime in both `-compose` modules.
4. **Wire shape.** The in-band encoding (keys, control entry, events over `onBack`) is spike-only.
   B0 and B4 replace it with `keliver.nav.reveal@1` and real properties (§3.5).

## A12 follow-up (written down, not run: the next batched phone checkpoint)

Nothing below has been run. The run command for what the run sheet already supports is "What the
phone session runs, in one block" above (`shells` and `heavy`, R = 3); run it again only if the speed
spike (`feat/nf5-b1-speed`) changes the shells. The four items need more than the sheet has:

- [ ] **(a) A scripted realistic session** counting the taps delayed by preparation, and by how
  much, with the touch-down pause on. **Missing:** the kit composes its cases in a loop; it has no
  tap injection and no pause at touch-down (B3 does not exist yet, so the kit stubs it: the guest
  starts no new slice after a `down` event the host sends over the bridge). Cost: about 1.5
  agent-days (the stub and its test; a scripted `adb shell input` session of taps and scrolls, the
  host logging each tap's wait for the Zipline thread).
- [x] **(b) MS4-20d's animated-values arm** (KIT BUILT 2026-12-22, not run: "The A12 kit's sectioned heavy shell and the animated-values arm" below; section 9's addition: N in {0, 2, 4, 8}, both kinds,
  plain against animated, interleaved by round). The 2026-12-05 run predates it. **Missing:** the
  arm exists only in the guest profile (`nf5=fresh,heavy=0,animopen=0+2+4+8,animkind=plain+animated,rounds=5`,
  JVM QuickJS on the Mac). The sample's guest has no `OpenValues`, so no `x=` value runs it on the
  phone. Cost: about 1 agent-day (a `B1Kit` mode composing the profile's `OpenValues` rows, a host
  arm, `analyse.sh` lines for animated minus plain per N, against G ≤ 25).
- [ ] **(c) The sectioned heavy and list shells' largest section against 100 ms.** (HEAVY half: [x] KIT BUILT 2026-12-22, not run, see the section below; the list half is open.) **Missing:** the
  sectioned shells of decision (ii); `B1Shells.kt` has the one-piece shells only. Cost: about 1
  agent-day (cut at the screen's blocks, a section-per-call loop in `B1Kit`; `analyse.sh` already
  takes `BUDGET=<ms>`, so `BUDGET=100`). Start from the speed spike's shells if it delivers.
- [x] **(d) The iOS simulator ratio** (the simulator against the Mac, same cases): **done 2026-12-22**,
  ratio 0.95-1.03 ("The iOS simulator ratio" at the end of this file). What was written then: **Missing:** the
  stage has no iOS side (the guest profile's QuickJS runs on the JVM only). Cost: about 1 agent-day
  (an iOS host arm calling the same `B1Kit` service, as `scripts/keliver-nf5-a6-ios-sim.sh` does for
  A6).

## Unverified

- iOS. The A12 ran only the shells stage ("A12 result (2026-12-05)"); the rest of B1's numbers are
  from the Mac.
- Accessibility beyond the one "Loading" node: busy, the live region from 500 ms, `paneTitle`,
  traversal order, iOS `.screenChanged` and `accessibilityPerformEscape`. The shell's
  `revealBack()` button was not built.
- Not tested: a long press (Compose fires a click on release when no long-click handler is set),
  a scroll in a real lazy list, the ack forced a batch before the park's `(Prepared, e+1)` for the
  rebindable login (our guest sends them in one batch), and `heavy=2` (varied structure) slices.
- The click dispatch is checked at the host's event sink, not in the generated widget (B4).

## How to rerun

```
# the host tests (43: B1Subcomposition 7, B1EpochRule 6, B1RevealProtocol 23, B1EntryLifecycle 7)
./gradlew -Pkeliver.guestProfile :keliver-compose-bench:jvmTest --tests 'dev.keliver.compose.bench.b1.*'
# the slices on QuickJS (prints "QJS B1 …" lines; JSON in <out>/b1shells.jsonl); shells= picks
# the cases (full = the detail with its data, for each heavy=)
./gradlew -Pkeliver.guestProfile :keliver-compose-bench:profileQuickJs \
  "-PprofileArgs=b1=1,heavy=0+1,shells=simple+heavy+list+full,budgets=4+16+64+1000000,warmup=3,iterations=20,label=b1shells" -PprofileOut=<dir>
```

The A12 kit: "A12 shells run" above.

## The A12 kit's sectioned heavy shell and the animated-values arm (2026-12-22)

**Built, NOT run** (not on a phone, not on the emulator: the maintainer's dry run follows). This closes the
KIT side of "A12 follow-up" (b) and the heavy half of (c); the measurements are the next phone checkpoint.
Test and bench code only; no library changed.

**What was built** (the sample's `x=b1` / `bench=b1` kit, as "A12 shells run" above):
- **The sectioned heavy shell (c).** `B1KitSections.kt` composes the six-section skeleton-only heavy shell
  (`heavy-s6`, `HeavyDetailShellSkeleton`: SECTIONS.md "What a section costs", 66 ms largest call on the A12
  estimate) as the guest profile's `b1sec` run does: the chrome (a Column of six `Section` placeholders), each
  section its own composition. The guest command `call` (`B1Kit.kt`, the profile's `b1call`) composes the chrome,
  then one section per call; the host's `measureCalls` (`B1ShellsKit.kt`) does `start`, then `call` until `done`,
  timing each call on the Zipline thread, 3 + 20 times (7 calls per composition). The host finds out a case is
  sectioned from the guest's `prep` answer (`"sections":6`), so the loop is not tied to this shell.
  The line is `"b1":"calls"`: per call index the median, p90 and max, per composition the largest call and the
  sum. *(As first built, a call's time was compose and apply only and the batch went out untimed in a later
  frame; the review round below fixes that: each call is now followed by a timed `emit`.)*
- **The list hook.** `b1SectionedBody` in `B1KitSections.kt` is the one place a sectioned shell is registered; its
  doc comment says what the list kind adds (`feat/nf5-b1-list-sections`: its `B1Shell` entries with `sections > 0`,
  one branch, `sectionedBody(env, shell) { ... Section(i) { ... } }`). `call`, `measureCalls`, the `sections` stage
  and analyse.sh's `calls` table need no change for it: add its code to `SECTIONS_EXTRA`'s `b1cases` in `run.sh`.
  **Nothing of the list kind's sections is built here.**
- **The animated-values arm (b).** `B1AnimRows.kt` copies the profile's `OpenValues` (`plain` and `animated`;
  the profile's `bypass` is not part of this arm). Case `anim-<plain|animated>-<n>` composes the detail HIDDEN in
  one go (`now`, as the `full` case; the review round below makes it `nowframe`) with N rows beside it, in the
  same pass. The host (`runAnim`,
  `--es b1mode anim`, `--es b1rows 0,2,4,8`, `--ei b1rounds 2`) runs, per round and N, the plain rows then the
  animated rows, 3 + 20 times each, interleaved by round; one `"b1":"anim"` line per round, N and kind. The
  two detail kinds are two launches: `x=b1` (simple) and `x=b1,heavy` (heavy).
- **analyse.sh** reads a results directory that has ANY of the files (`sections.txt`, `anim.txt`, `animheavy.txt`
  join `shells.txt` and `heavy.txt`):
  - The verdicts, the stages and the time they add: see "Review round" below, which replaces what this section
    first said about them.
- **The self-test:** `bash scripts/keliver-nf5-b1-analyse-check.sh` (see "Review round").

### Review round (2026-12-22): what changed, which number the 100 ms is held against

The review of #531 and the maintainer's emulator dry run (which found stale results in `out/`) changed the kit.
Items 1-6 as the review numbered them; the new `bind` stage and the tap's cheap form follow.

1. **Sections: the batch is timed, and the 100 ms is held against call + emit.** After each `call` the host runs
   `emit`, a guest command that runs the guest's frame on the spot (`StandardAppLifecycle.sendFrame`, through a hook
   from `Main.kt` into `B1KitStack`; the profile's `b1emit`): every recomposer that is due recomposes and each UI
   sends the batch its composition made. Reported per call: the call, the emit and call + emit (median, p90, max).
   **The verdict is on call + emit** (`sections-fit`/`sections-over`: the largest call + emit's p90 against `BUDGET` in
   every launch). Why: the owner's 100 ms is a tap-delay limit, "at most 100 ms of guest work per call" the tap can
   wait behind. The batch is guest work on the same thread, sent in a frame the guest runs between two calls, so a tap
   that arrives during it waits for it exactly as it does for the compose; and SECTIONS.md's estimate that the 100 ms
   was weighed against (66 ms, p90 70) is the Mac's slice plus emit times 11.5. The call alone is printed too
   (`the call alone p90`), but it is not the number the limit is held against. The `start` of the entry and its emit
   are printed once per launch (they are not a section's call).
2. **The animated arms hold the composition and the batch, NOT the animations' start: a LOWER BOUND.** The timed
   command is `nowframe`: compose and apply, then the held effects released (the entry's and every section's), then the
   guest's frame, in the one command. `release()` (`EntryComposition.kt`) only puts the held tasks back on the guest's
   event loop; the command does not drain that loop (it would need a synchronous drain of the guest's dispatcher,
   which the kit does not have, and the Zipline thread runs the loop only between calls). So **no animation effect runs
   inside the timed command; only the composition and the batch do** (including the N animated rows' own composition
   and their first batch). Animated minus plain is therefore a LOWER BOUND on what MS4-20d
   (SHOW_BEFORE_COMPUTE.md's paragraph on N animated values) asks for: `animated-ok` does not prove the animations
   fit (`analyse.sh` says so under the verdict), `animated-over` does prove they do not.
3. **The bar is the headroom, not 25.** Animated minus plain is judged against **2.6 ms for the simple kind** (G <= 25
   minus R0's G = 22.4: what the animations may add to the simple open); `HEADROOM=<ms>` changes it. The heavy kind
   has no R0 G: `animheavy` prints the differences with `no bar` and `no verdict` (`HEADROOM_HEAVY=<ms>` gives it one).
   N = 0 is still the noise floor. The self-test's cases changed with it (exactly at the bar, over it, a lower
   `HEADROOM`, the heavy kind without a verdict).
4. **A personal path** in this README was replaced by a placeholder, and the diff has no `/Users/`.
5. **Stale results.** `run.sh` starts by moving an existing, non-empty `out/` aside to `out-<its date>/` inside its own
   folder (its date: its NEWEST file's modification date, i.e. the day the earlier run last wrote, else the last date in its
   `run.log`, else `undated-<now>`; the folder's own date is not used, a move changes it; a second move of the same date
   gets `-2`; nothing is deleted). To run arms in more than one call of one session, the later calls start with
   `--continue` (`run.sh --continue bind`, or `CONTINUE=1`), which keeps `out/` and prints its first `START` line and
   today's date. Re-running an arm that already has results under `--continue` moves its file aside to
   `<arm>.txt.before-<date>-<time>` (and logs an `ASIDE` line) instead of deleting it; `analyse.sh` reads `<arm>.txt` only. `START`, `DONE`, `TIMEOUT` and `STATE` lines carry the date, and every launch writes a
   `{"b1":"start","date":…}` line first to its arm's file. `analyse.sh` prints each file's launches and first start,
   a `-- run dates:` line at the top and the bottom, and, when the files of one analysis are from different days (or
   one has no start line next to files that do), a loud `!! THE FILES OF THIS ANALYSIS ARE FROM DIFFERENT DAYS ...`
   at the top and the bottom. An analysis of the 2026-12-05 results alone prints "no start line: its date is
   unknown" (they predate the lines); that is not a warning. Self-test: files of two days, an undated file next to a
   dated one, two days in one file, and `aside` itself (moves whole, second move, the old START format, an empty
   `out/`).
6. **The `shells` and `heavy` arms run exactly as before.** The host no longer asks the guest anything extra per case:
   the case NAME picks the measurement (`kindOf`: `fresh-<shell>`, `bheavy`/`pheavy` (+ `-s<n>`), `<shell>-s<n>`, else
   the old unpaused-and-sliced one), so `simple`, `heavy`, `list` and `full` do what they did. The extra `prep` / `ready`
   / `reset` per case is gone, and a failed `prep` or a guest shell that is not sectioned when its name says so is an
   error line, never a silent one go. Error lines of the new kinds count in `FAILED lines`.

**The new stages.**
- **`sections`** (`x=b1`): cases `heavy` (one go and one budget slice, as before), `heavy-s6` (one section per call,
  each with its emit), `fresh-heavy` and `fresh-heavy-s6` (the tap's cheap form, below).
- **`bind`** (`x=b1`): the sectioned heavy shell's BIND on the phone, filling SECTIONS.md's "Bind cost" A12 column.
  `bheavy` (one go, 2 compositions: the main one and the entry's) against `bheavy-s6` (the main composition, the chrome
  and six sections: 8 recomposers), both prepared as the design runs them (one go, or one section per call, each
  with its frame), then the tap's guest work as B1Nav's `bind` does it: the entry's epoch and route written in ONE snapshot
  and every composition's held effects released. Timed two ways, 3 + 20 times each: **all** (`bindwrite` and `bindframes`, the sum
  of the two: the write, every composition's frame, the batch; the first version's single `bindall` command was the
  bug of "Review round 2"), and **per composition** (`bindwrite`, then its `emit`, which holds the
  main composition's recomposition and the batch: step 0; then ONE command `bindstep:k` for each composition, each with a
  frame clock of its own as in the profile's `b1bindstep`, running that composition's frame AND the guest's frame, so the
  host's own frame cannot send the step's batch untimed between two commands, as it did in the first version): step 0
  as call, emit and their sum, every other step one number, the largest step and `sumMs` (the median of the sums,
  not the bind's cost: read `all`). A composition with nothing to recompose after the write is an error. The verdict is
  `steps-fit`/`steps-over` (the largest step's p90 against `BUDGET`); G <= 25 itself is not judged (SECTIONS.md: no
  design fits it). The in-place lower bound (`pheavy`, `pheavy-s6`) is in the kit: add the cases to `BIND_EXTRA` in `run.sh`.
  Not measured: the host's cost to apply the batches (the reveal's side).
- **The tap's cheap form** (in `sections`): `fresh-heavy-s6`, the sectioned shell composed fresh in ONE call (the chrome
  and its sections in the same command, as when no preparation is there) plus its frame, against `fresh-heavy`, the plain
  heavy shell the same way (SECTIONS.md's 408 ms estimate against 328 for the plain one go; the sections' overhead).
  analyse.sh prints the sectioned total against the plain one's, with no bar.

**What a phone session now runs, and what it adds.** The default is six arms, R = 3 each: `shells`, `heavy` (as
before), then `sections`, `anim`, `animheavy` and `bind`. The one block under "What the phone session runs, in one block"
needs no change. They add about **45 minutes** at R = 3 to the ~30 of the existing arms: **about 80 minutes in total**
(30 + 45 = 75, plus the app's starts). The first estimate (27 minutes) was too low: the four arms took about 115 s per round
on the emulator, and at this README's own emulator-to-A12 ratio (60 s there, 8 minutes here) that is about 15 minutes a
round, 45 at R = 3. An estimate, not a measurement; the split below is by the arms' share of the emulator's time:

| Arm | Per launch (A12, est.) | R = 3 |
|---|---|---|
| `sections`: `heavy` one go and sliced, `heavy-s6` with its emits, `fresh-heavy`, `fresh-heavy-s6`; 3 + 20 each | about 2.5 min | 7.5 min |
| `anim` (simple): 2 rounds x 4 N x 2 kinds x 23 compositions | about 3.5 min | 10.5 min |
| `animheavy`: the same, heavier | about 6 min | 18 min |
| `bind`: `bheavy` and `bheavy-s6`, the two ways, 46 preparations each | about 3 min | 9 min |
| **Sum** | about 15 min | **45 min** |

**Which numbers to read on the phone (the bind).** `analysis-100.txt`'s `bind` lines: the **largest step's p90** against
100 ms (`steps-fit`/`steps-over`; each step from 1 is ONE command, the composition's frame and the guest's frame, so no
batch is outside the timing), and the one-command number **`all`** for SECTIONS.md's A12 column. **Never read `sumMs` as the
bind's cost**: it is the median of the sums, which is not the sum of the medians and adds the cost of stepping (the
frames and calls between host and guest). The animated arms' verdicts are lower bounds (item 2 of "Review round").

**The dry run for the maintainer (the emulator; `SERIAL` the emulator's, `R` this checkout, `SAMPLE_GRADLE` the
sample wrapper script of the agent setup; as "The dry run, 2026-12-05").** One launch per arm, about 3-4 minutes in all:

```
bash scripts/keliver-nf5-b1-analyse-check.sh        # no device; the self-test, prints "... OK"
SAMPLE_GRADLE R :host-android:assembleBenchmark
adb -s SERIAL shell am force-stop dev.keliver.sample
adb -s SERIAL install -r -d R/sample/host-android/build/outputs/apk/benchmark/host-android-benchmark.apk
adb -s SERIAL shell mkdir -p /data/local/tmp/nf5b1
adb -s SERIAL push R/docs/nf5-b1/run.sh R/docs/nf5-b1/analyse.sh /data/local/tmp/nf5b1/
# the new stages only, one launch each (an earlier out/ is moved aside by run.sh itself):
adb -s SERIAL shell '(R=1 nohup sh /data/local/tmp/nf5b1/run.sh sections anim animheavy bind < /dev/null > /data/local/tmp/nf5b1/log.txt 2>&1 &)'
adb -s SERIAL shell cat /data/local/tmp/nf5b1/done.txt        # until it prints done
adb -s SERIAL shell ls /data/local/tmp/nf5b1                   # out/, and out-<date>/ if an old one was moved
adb -s SERIAL shell cat /data/local/tmp/nf5b1/log.txt /data/local/tmp/nf5b1/out/run.log
adb -s SERIAL shell cat /data/local/tmp/nf5b1/out/analysis-100.txt
# on the Mac, the same files against another limit or headroom:
adb -s SERIAL pull /data/local/tmp/nf5b1/out N/b1new
BUDGET=100 HEADROOM=2.6 sh R/docs/nf5-b1/analyse.sh N/b1new/out
adb -s SERIAL shell rm -rf /data/local/tmp/nf5b1
```

What to check: no `TIMEOUT` in `run.log`, one `DONE` per launch, every `START`/`DONE` line dated; no `FAILED lines` and no
`ERROR`; no `!!` line; `sections.txt` has `heavy-s6` with `"sections":6,"calls":7` and `fresh-heavy`, `fresh-heavy-s6` lines;
`bind.txt` has `bheavy` and `bheavy-s6` lines with `"steps":2` and `"steps":8`; `anim.txt` and `animheavy.txt` have 16
result lines each (2 rounds x 4 N x 2 kinds). The emulator's numbers are not evidence about the A12.
If the arms are run in more than one call of one session, start the later calls with `--continue`.

**What is left for the list kind:** its sectioned shell and its `B1Shell` entries (`feat/nf5-b1-list-sections`), one
branch in `b1SectionedBody`, and its code (a name ending `-s<n>`, e.g. `list-s6`) in `run.sh`'s `SECTIONS_EXTRA`; then
the list half of (c). **Also open:** the host's cost to apply the bind's batches (the reveal's side); a tap during a
call or a section (follow-up (a)); the guest frame's effects that are dispatched but not run (item 2).

### Review round 2 (2026-12-22): the `bind` stage, a device-free test of every kit command

The emulator dry run of the review round's head (R = 1) produced rows for `sections`, the cheap form, `anim` and
`animheavy`, moved an old `out/` aside and dated everything. **`bind` failed in both cases** with
`bindall: composition 1 has nothing to recompose`.

**The cause.** "Composition 1" is the entry's own composition (the first frame clock of a bound shell; for `bheavy` the
only one, for `bheavy-s6` followed by the six sections). Its state was written: `B1BindState` (epoch, data) is what
the profile's `b1bind` writes and what the kit's bound shells read, in the same single snapshot, and the held
effects were released the same way. What was wrong is the ORDER inside one synchronous command. The write
notifies the recomposer, but a recomposer asks its frame clock for a frame only from its own loop coroutine, which the
notification resumes through the guest's dispatcher (the event loop); a command that writes and then steps the
clocks returns before that loop has run, so no clock has an awaiter yet. The profile's `settleClocks` drains its
dispatcher first; the kit's command did not. The guard was right (a composition with no awaiter really cannot be
stepped); the stage was wrong. **Fix:** `bindall` is gone. The host does `bindwrite` (timed), polls `bindready` (true
once every bound composition's recomposer waits for a frame; the event-loop hop is not compute and is outside every
timed command), then `bindframes` (every bound composition's frame and the guest's own: timed), or, per composition,
`emit` and each `bindstep:k` with its `emit` as before. Two residuals, stated: the hop's own cost is not in the
time; and the host's own frame (the guest's clock asked for one when the main composition's recomposer began to wait)
may recompose the main composition during the wait, outside the timed `emit` (it is one key change).

**The test** (`keliver-compose-bench`, `B1KitCommandsTest`, run with
`./gradlew -Pkeliver.guestProfile :keliver-compose-bench:jsNodeTest --tests 'dev.keliver.compose.bench.B1KitCommandsTest'`;
no device, about 20 s). It runs EVERY command of the new arms once, in the host's sequences (`prep`, `ready`, `start`,
`call`, `emit`, `now`, `nowframe`, `bindwrite`, `bindready`, `bindstep`, `bindframes`, `reset`, `gone`), and asserts no
error answer plus:
- `heavy-s6`: `"sections":6`, 7 calls (the skeleton and six sections), each call's frame sends a batch, a second
  preparation after a reset gives 7 again;
- `fresh-heavy` and `fresh-heavy-s6`: one `now` and its frame, a batch; the sectioned one has nothing left for `call`;
- `anim-plain-0|8`, `anim-animated-0|8`: `nowframe` sends a batch;
- `bheavy` (1 composition with a clock of its own, 2 steps) and `bheavy-s6` (7, 8 steps), twice each so no state leaks:
  the prepared batches do not hold the data, the bind's batches (per composition, and in the one-command form) hold
  `A1042`; a step with nothing to recompose is an error;
- the first dry run's failure pinned: right after `bindwrite`, `bindready` is false and `bindstep:1` answers `nothing to
  recompose`; after the event loop has run, it works.

Why this module and not the sample's own build: the sample's guest links for Zipline's QuickJS only (`Zipline.get()` has
no Node, its test target would be a browser), while this module compiles the kit's files (copied by
`copyThreewayScreens`; `B1KitService.kt`, the Zipline service, was split out of `B1Kit.kt` for it) and already
composes the three-way app headlessly against the real generated widgets and Compose runtime with a dispatcher that
runs only when told to, which is what the bind's order depends on. The test's sequences mirror `B1ShellsKit`'s (a
comment says so): a change to one is a change to the other. **It fails on the bug:** with `bindready` made to answer
true at once (the first version's behaviour: frames right after the write) the test fails with the dry run's own text,
`bindstep:1: {"error":"composition 1 has nothing to recompose"}`; on 120a9a10c itself it cannot compile (that
`B1Kit.kt` has the Zipline service in it and no `bindready`).

**Aside's date.** The moved folder is named for its NEWEST file's modification date (the dry run's `out-2026-12-22`
came from the folder's own date, which a move changes); failing that the last date in its `run.log`, else
`undated-<now>`. The self-test sets the files' dates with `touch -t` and checks that neither the folder's date nor
the dates inside the log name it.

**What the emulator run should check besides "no ERROR line in bind.txt":** `bheavy` has `"steps":2` and `bheavy-s6`
`"steps":8`; in each `analysis-100.txt` per-step table step 0 is the write (small) and the sections' steps sum to
about the one-command total (`the bind in ONE command`); `bheavy-s6`'s largest step is far under `bheavy`'s one
step; the one-command total is within a few percent of the per-composition sum; and the old `out-<date>` folder is
named for the day of its files.

## The iOS simulator ratio (2026-12-22; follow-up (d))

**What this is, and is not.** The same B1 steps, the same production guest bytecode (the profile's
bundle, `src/b1Guest`, with the one-piece shells and the sectioned heavy shells), run in Zipline's
**native** QuickJS inside an iOS simulator and in Zipline's **JNI** QuickJS on the Mac's JVM, in
rounds on the same machine. It answers one question: does the Kotlin/Native build of the engine run
this guest slower or faster than the JNI build, on ONE Apple CPU. **It is not a phone number.** The
simulator runs on the Mac's own cores (Apple M4 Pro); no iPhone was used.

**Deviation from the brief (read this).** The arm does not call `B1Kit` through the sample's iOS
host. The sample's iOS host needs a signed app, the sample's Gradle and an installed bundle, and its
bench drives `B1Kit` over the Zipline bridge from a host thread, which is a larger and different
harness than the Mac's. The profile module already holds the exact B1 commands the Mac harness drives
(`b1prep`, `b1slice`, `b1emit`, `b1call`, `b1reset`), and `B1Kit` is the same `src/b1Guest` code
behind a service. So the new arm is a Kotlin/Native command-line executable
(`keliver-compose-bench-ios`, only with `-Pkeliver.guestProfile`, never published) that ports
the Mac harness's `b1Runs` and `b1SectionRuns` loops line for line and writes the same JSON lines.
What it does not exercise: the Zipline bridge's service call (the A12's `nop` was 1.2-1.7 ms),
`ThreewayB1`, the host's thread hop. The A12 kit's `now` is the Mac's "one go" column plus the
bridge, so the rows compare.

**Run:** `scripts/keliver-nf5-b1-ios-sim.sh` (built from this checkout; it creates its own simulator,
an iPhone 11 type on the iOS 26.4 runtime, and deletes it at the end; it never erases one). Three
rounds, each: the Mac's `b1` run (simple, heavy, list), the Mac's `b1sec` run (heavy and
heavy-s2/s4/s6), then the simulator's executable, same arguments (3 warm-up + 20 iterations each).

**The recorded run's order was fixed: the Mac first, the simulator after, in every round.** (The
script, as merged, swaps the order on even rounds; the recorded run predates that.) The Mac's Gradle
legs queued behind other agents on a loaded machine (load average 16-20 over the run), so the load
at the Mac's legs and at the simulator's leg was not the same. The Mac's simple one go rose from
5.67 ms (2026-12-05) to 7.55 ms, and nothing shows the simulator rose by as much. The tight rows
(per-round ratios 0.91-1.12 over 30 rows) make a systematic bias unlikely, not excluded: one rerun at
low load, with the swapped order, would close it. Files: [`results-ios-sim/`](results-ios-sim/)
(`ratio.txt`, `header.txt`).

Run the script directly with `--gradle <wrapper>`, never inside a wrapper that holds a build lock
its Gradle calls need (see the script's header).

Median over 3 rounds (range), ms; ratio = simulator / Mac:

| Case | Mac JVM QuickJS | iOS sim native QuickJS | Ratio (per-round range) |
|---|---|---|---|
| `simple` shell, one go | 7.55 (7.34-7.73) | 7.20 (7.00-7.52) | **0.95** (0.91-1.02) |
| `simple`, largest slice at 4 / 16 / 64 checks | 2.50 / 2.70 / 4.34 | 2.44 / 2.66 / 4.27 | 0.98 / 0.99 / 0.98 |
| `heavy` shell, one go | 27.47 (26.90-27.60) | 26.83 (26.27-27.41) | **0.98** (0.97-1.00) |
| `heavy`, largest slice at 4 / 16 / 64 | 16.30 / 11.00 / 10.73 | 16.52 / 11.38 / 11.10 | 1.01 / 1.03 / 1.03 |
| `list` shell, one go | 31.31 (29.79-31.34) | 31.32 (30.97-32.76) | **1.00** (1.00-1.05) |
| `list`, largest slice at 4 / 16 / 64 | 19.91 / 12.16 / 12.16 | 20.31 / 12.36 / 12.58 | 1.02 / 1.02 / 1.03 |
| `heavy` sections: one go | 27.50 | 28.08 | 1.02 |
| `heavy-s2`: total / largest call | 30.76 / 10.73 | 31.20 / 10.78 | 1.01 / 1.00 |
| `heavy-s4`: total / largest call | 32.82 / 9.02 | 32.58 / 9.05 | 0.99 / 1.00 |
| `heavy-s6`: total / largest call | 35.27 / 5.64 | 35.28 / 5.67 | 1.00 / 1.01 |

Slice counts match on every row (15/6/2, 19/12/5, 30/20/9): the same composition pauses at the same
points. The full table, including the slice counts, is `results-ios-sim/ratio.txt`. The `full` detail
cases are not in the table (the A12 shells arm's `full` rows are the details, not shells; the script
passes `shells=` as in the Mac `b1` command above).

**Reading.**
- On one Apple CPU, Zipline's Kotlin/Native QuickJS runs the B1 guest at **0.95-1.03 of the JNI
  build's time** on the medians (per-round ratios 0.91-1.12), subject to the order caveat above. So
  on iOS the engine build adds nothing over the Mac's JVM build, and **the Mac is the right iOS
  baseline**. This arm does not explain the A12's 11.2-11.9x: the A12 ran the JNI build on Android
  (NDK compiler, ART) on a different CPU, and its `now` includes the Zipline bridge call.
- To estimate an iPhone: the Mac figure x the iPhone's measured ratio to the Mac, plus the bridge
  and host-thread costs. The A12's figure includes those (a `nop` costs 1.2-1.7 ms there); this
  arm's timings do not, because it calls the engine directly. Only a phone run gives the ratio.
- The sectioned shells behave as on the Mac (largest call 10.7 / 9.0 / 5.6 ms for 2 / 4 / 6
  sections), so the iPhone sections need the same per-call check against 100 ms.

**What the next iPhone checkpoint must measure:** the iPhone's ratio to the Mac on the same cases
(`simple`, `heavy`, `list` one go; heavy-s2/s4/s6 largest call), not an iOS-versus-Android ratio.
- **A stock iPhone cannot run a bare command-line executable** (`devicectl` launches apps only), so
  the simulator's executable does not run there. **The wrapper does not exist; it costs about
  1.5 agent-days**: (1) an `iosArm64` target in `keliver-compose-bench-ios`, linked as a
  framework exporting `main`'s body (`runB1(bundleDir, outFile, args)`); (2) a minimal app (one
  `UIApplicationDelegate`, no UI) that calls it on a background thread at launch and has the guest
  bundle (`keliver-compose-bench/build/zipline/.../production`) in its app bundle as a
  resource, writing `ios-r<k>.jsonl` to its Documents directory; (3) a script step that builds,
  signs and installs it, and a test that it runs on the simulator first. Closest model: the sample's
  iOS app (`keliver-compose-gatea-sample-ios`, built into `GateB.app`) and
  `scripts/keliver-nf5-a6-ios-sim.sh`.
- **The signing gate:** this Mac has no Xcode account (blocked #246 on 2026-11-14). The owner must
  sign in to Xcode with an Apple ID, the free provisioning profile lasts 7 days, and the iPhone must
  trust the developer certificate. Nothing below can run before that.
- **The run** (sketch; `devicectl` flags to be checked against the installed Xcode, not run here):
  `xcrun devicectl device install app --device <id> <app>`, then three times
  `xcrun devicectl device process launch --device <id> --terminate-existing <bundle-id>
  -- shells=simple+heavy+list,sections=heavy+heavy-s2+heavy-s4+heavy-s6,warmup=3,iterations=20`, and
  `xcrun devicectl device copy from --device <id> --domain-type appDataContainer
  --domain-identifier <bundle-id> --source Documents/ios-r<k>.jsonl --destination <dir>`. Then run
  the Mac legs (`profileQuickJs b1=1` / `b1sec=1`) in the same session and use the script's
  `--analyse-only --out <dir>` for the table, with the phone's files named `ios-r<k>.jsonl`.
- There is no iPhone number in this PR, so none is predicted here: the checkpoint gives the
  iPhone-to-Mac ratio, and only that ratio tells whether the 100 ms limit holds for the heavy and
  list sections on iOS.
- Record power, thermal state and Low Power Mode as the A12 run did, and use a release (optimised)
  build: debug iOS builds change the numbers by far more than the engine.
