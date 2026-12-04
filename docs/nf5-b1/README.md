# NF5 B1: the held-effect sub-composition and the reveal protocol (spike)

B1 is (B)'s spike ([`SHOW_BEFORE_COMPUTE.md`](../SHOW_BEFORE_COMPUTE.md), section 9, row B1; its
checklist is section 3.7). It started after the owner adopted R1's re-based identity check
(2026-12-04). Its gate: "feasible with public Compose API, within the slice budget, **and I12, I13
and I14 hold with both orders of the two recomposers' changes**; else (B) stops and goes back to
the owner".

**Verdict:** the protocol half holds. Pausable composition is public. Effects can be held. Locals
pass in. One applier fed by two recomposers works. I12, I13 and I14 hold in 36 host tests, with
both orders forced. **The slice budget is not met** (CHANGED-DESIGN, under "Decisions needed").
Two more findings change (B)'s design: the coalesced park and stale click lambdas. Nothing was run
on a phone. The Mac numbers are converted with ratios 12 to 30.

## What was built (test and bench code only)

No published API changes. Everything is in test or prototype source sets.

- **The guest half** (`keliver-compose-gatea-composeui/src/b1Guest/kotlin`, compiled into that
  module's `jvmTest` and into the guest profile's `jsMain`):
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
- **The slice measurement** (`keliver-compose-gatea-profile`, `B1Slices.kt`, `b1Runs` in
  `QuickJsProfile.kt`): the three-way app's detail (simple and heavy), composed hidden in an
  `EntryComposition` in Zipline's QuickJS (the 2026-06-04 fork). The harness runs one slice per
  step and times each step with the JVM's clock.

## Section 3.7, item by item

| 3.7 item | Result | Evidence |
|---|---|---|
| Pausable composition is public API | **PASS** | Compose runtime 1.12.1: `PausableComposition(applier, parent)`, `setPausableContent`, `PausedComposition.resume/apply/cancel`, no opt-in. `B1SubcompositionTest.pausableCompositionIsPublicApiAndPausesAtEveryRestartableCall` |
| Slice granularity | **CHANGED-DESIGN** (see below) | The runtime asks `shouldPause` before each skippable call it inserts. A "pause" **defers** that scope, and composition continues with its siblings, each also deferred. The next `resume` composes every deferred scope **in full, without asking**. So a slice is bounded by the previous slice's frontier, not by the budget: 30 lines in a column, at 2 checks per slice, composed as `[0,0,0,0,1,29,0,0]`. Member composables with an unstable `this` are not pause points |
| Which effects the held dispatcher holds | **PASS** | Held: `LaunchedEffect`, `produceState`, and `rememberCoroutineScope().launch`. They run when it is released, at the bind. Not held: `SideEffect` and `DisposableEffect`, which are synchronous and run at apply. `B1SubcompositionTest.heldEffectsDoNotStartUntilReleasedAndSynchronousEffectsDo`. keliver-compose's `BackHandler` uses a `LaunchedEffect` too, so inside an entry it is held until the bind. A `collectAsState` in a shell would show its initial value while held |
| Lazy layouts' own effects in a hidden entry | **PASS** | A guest lazy list needs no effect to emit its window: the window comes from the host's viewport report. `aGuestLazyListInAHeldEntryNeedsNoEffect` |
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
   (`aBindKeepsAClickLambdaWhoseOnlyChangeIsWhatItCaptured`). `ModifierEventElement` (gate A and
   `keliver-compose-core-compose`) equals every other event element. So
   `Text("Pay", Modifier.clickable { pay(id) })` is **skipped** when a bind changes only `id`, and
   the shell's lambda (id null) stays the handler. A bind in place makes this the common case, but
   the hazard is general: any recomposition where only a click lambda's captures change. The
   workaround in app code is to read the value through a `State` (`rememberUpdatedState`); the
   fixture's "Buy" button does this.

## Decisions needed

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

## Unverified

- The A12 (B5) and iOS: every number here is from the Mac, converted with the profile's ratio.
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
./gradlew :keliver-compose-gatea-composeui:jvmTest --tests 'dev.keliver.compose.gatea.composeui.b1.*'
# the slices on QuickJS (prints "QJS B1 …" lines; JSON in <out>/b1.jsonl)
./gradlew -Pkeliver.guestProfile :keliver-compose-gatea-profile:profileQuickJs \
  "-PprofileArgs=b1=1,heavy=0+1,budgets=4+16+64+1000000,warmup=3,iterations=20,label=b1" -PprofileOut=<dir>
```
