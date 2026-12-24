# The bind gap: where a prepared open loses 105 to 125 ms, and why back costs more

**What was built from it (#589, 2026-12-24), Mac QuickJS, ms, medians of three interleaved passes (20 laps, 3 rounds each):**

| Arm | open, total: before → #589 | back, total: before → #589 | back, main composition | after a back (the moved shell) |
|---|---|---|---|---|
| prepared | 11.66 → 7.66 | 9.29 → 4.64 | 4.73 → 3.00 | 1.18 → 5.17 |
| + reveal | 13.16 → 8.85 | 9.57 → 4.94 | 4.82 → 3.22 | 1.16 → 5.28 |
| + reveal, heavy | 17.94 → 13.39 | 14.37 → 4.78 | 4.86 → 3.12 | 1.17 → 9.60 |
| `ret` (control) | 12.61 → 12.56 | 3.67 → 3.60 | 3.03 → 2.97 | 0.72 → 0.70 |

## On the A12 (2026-12-24, 60 Hz): before (keliver-nav of 05be64c7b) and after (#589), the same kit

Milliseconds from the finger's UP to the end of the frame that draws it: the median of the launch medians, and in brackets the standard
deviation of those medians (stage `back`: 3 launches per arm, 27 opens and 27 system backs). Shell: the destination's first draw.

| Stage `back` | open, shell: before → after | open, data: before → after | back: before → after |
|---|---|---|---|
| simple, `ret` (control) | - | 224.7 (5.6) → 223.7 (15.3) | 90.6 (2.0) → 94.2 (4.3) |
| simple, kept | - | 209.0 (1.2) → **145.2** (4.6) | 176.2 (1.5) → **101.3** (11.2) |
| simple, kept + reveal | 21.0 → 22.2 | 233.2 (4.0) → **161.8** (0.7) | 175.6 (7.4) → **110.8** (7.1) |
| heavy, `ret` (control) | - | 634.5 (8.0) → 635.1 (8.3) | 125.2 (4.7) → 128.8 (2.4) |
| heavy, kept | - | 282.4 (2.8) → **212.5** (7.9) | 236.5 (4.8) → **104.7** (5.2) |
| heavy, kept + reveal | 25.2 → 25.1 | 297.5 (0.6) → **227.9** (5.1) | 237.5 (0.8) → **109.7** (2.6) |

B-4 (back no slower than `ret`): before MISSED by 85 ms (simple) and 112 (heavy); after, heavy is 19 to 24 ms FASTER (MET), simple 7 to 17 ms
slower, inside the spread of three launches (NOT DISTINGUISHABLE). Stage `quick`, after only, 5 launches, a FRESH preparation: simple data
131.1 (0.7), with the reveal shell 20.4 and data 160.5 (2.9); native 27.6. B-1's 100 ms for a simple screen is still not reached.

| Stage `retap` (another row, tapped as soon as the list is drawn; 2 launches, 18 taps) | before | #589 as it was | after its fix (**estimate**, not measured on a phone) |
|---|---|---|---|
| simple, kept: data; kept entry bound | 210.7; 18 of 18 | **235.6; 0 of 18** | about 190 to 215; all |
| simple, kept + reveal | 231.3 (shell 17.7); 18 of 18 | **235.9; 0 of 18** | about 190 to 215, no shell; all |
| heavy, kept | 276.8; 18 of 18 | **619.5; 0 of 18** | about 300 to 340; all |
| heavy, kept + reveal | 297.0 (shell 22.5); 18 of 18 | **637.4; 0 of 18** | about 300 to 340, no shell; all |
| `ret`, simple; heavy | 217.8 to 219.1; 617.2 to 619.7 | the same | |

The same steps on the Mac (QuickJS, guest work only, ms; medians of 5 passes of 20 laps, the three bundles interleaved; the re-tap comes after the
back's own frame and no other). The harness shows the regression, and what the fix makes of it:

| Arm | | before | #589 as it was | after its fix |
|---|---|---|---|---|
| kept, simple | open | 11.77 | 13.68 (inline) | 7.93 |
| | back | 9.50 | 4.18 (nothing kept) | 4.77 |
| | quick re-tap | 12.27 | 13.89 (inline) | 12.42, of it 4.49 the click with the park |
| kept, heavy | open | 16.46 | 43.76 (inline) | 12.66 |
| | back | 14.39 | 6.61 (nothing kept) | 4.81 |
| | quick re-tap | 17.11 | 44.15 (inline) | 22.21, of it 9.28 the click with the park |

**The regression.** A park is told to its content one frame late, and the content composes it in the frame after that. A tap before then found an
entry whose park had not composed, and `tryBind` dropped such an entry and composed the detail inline. Under the default gate nothing prepares
the kind again, so one quick tap ended it for as long as the list stayed. Now the tap composes the park itself and binds the entry
(`docs/nf5-b2/DESIGN.md`, 2.3). What stays different from before: a tap that quick has no shell (the kept content is not at its epoch when the
finger lifts, so the container has nothing to show). A tap about a tenth of a second after the list is drawn, or later, has it as before.

**The work after the back** (`AFTER`): 45 ms (simple) and 91 ms (heavy) of guest work in one frame, once the list is on screen, over 180 and
225 ms after the UP. It is the work the back's frame no longer does, moved, not added. **What a person can notice:** nothing is drawn from
it, and what the host does alone (a press highlight, a scroll over rows that are there) goes on. A tap, or a fling that needs new rows, in
those milliseconds waits up to 45 or 91 ms for the guest. Before, everyone waited that long for the list itself, at every back.
**Not split, not put off:** it is one composition, which Compose does not interrupt. Splitting it takes kinds with sections (a
composition per section, one per frame), which `docs/nf5-b2/DESIGN.md` prices at about 9.5 agent-days with the heavy and list kinds. Waiting for an idle moment is small to write, but until that
moment the kept entry has no shell to show, and a tap has to compose the park itself: more taps would lose the reveal than now wait.

## The rest

The late tell of a park (`p` below) is an effect that is ALWAYS composed. A first version composed it only while a park waited, and that group,
before the whole stack in the slot table, kept the back's main composition at 4.3 to 4.6 ms: cause 2 below, once more. The branch
`spike/bind-gap` holds the harness and the patches; the commands at the end run there only. The rest of this page is the spike's, as written.

Spike of 2026-12-23 (branch `spike/bind-gap`, throwaway patches, not for merge). It explains the A12 session of the
same day (70 launches). Nothing here ran on a phone or on the emulator: the A12 numbers are that session's, the Mac numbers are QuickJS
(Zipline's engine, 20 laps, three rounds, the patches interleaved in one bundle), and "A12 after" is an **estimate**.

## What each field marks

| Field | What it is |
|---|---|
| `click` | the guest's click handler starts |
| `composed` | a `DisposableEffect` of the DETAIL ran. In `ret` the detail is in the main composition, so this is the end of ALL the guest's work. In a prepared or parked open the detail has a composition of its own, which runs FIRST in the frame, so this is about the middle |
| `batchSent` | the host's `sendChanges` returned: the end of the guest's frame |
| `composed` of a back | an effect of the MAIN composition, in every arm |

So the gap of 105 to 125 ms is one thing: **the main composition's recomposition, in the same guest frame**. In `ret` the same work is
before `composed`. The fields are right, but `composed` cannot be compared between `ret` and the kind arms.

## Phase by phase (QuickJS on the Mac, ms)

| Arm | step | click | queue | the entry's composition | main composition | batch | sum |
|---|---|---|---|---|---|---|---|
| `ret` simple | open | 0.14 | 0.36 | - | 11.66 | 0.23 | 12.4 |
| prepared or parked | open | 0.57 | 0.62 | 3.31 | **6.65** | 0.03 | 11.2 |
| the same + reveal | open | 0.70 | 0.72 | 3.41 | **8.29** | 0.04 | 13.1 |
| the same + reveal, heavy | open | 0.71 | 0.82 | 7.92 | **8.23** | 0.05 | 17.7 |
| `ret` simple | back | 0.11 | 0.43 | - | 2.90 | 0.06 | 3.5 |
| kept entry, simple | back | 0.52 | 0.66 | **3.32** | 4.40 | 0.03 | 8.9 |
| kept entry, heavy | back | 0.55 | 0.78 | **8.07** | 4.53 | 0.05 | 13.9 |

The check: A12 gap / Mac main composition is 105 / 6.65 = 15.8, 124 / 8.29 = 15.0, 104 / 6.86 = 15.2 (heavy), 123 / 8.23 = 14.9
(heavy, reveal). One ratio explains the four arms, so nothing else of size hides in the gap.

## The causes

1. **The container's order (patch `o`).** keliver-nav puts prepared entries BEFORE the shown stack. A bind moves the detail after the list, and
   Compose does that by moving the LIST's groups in the slot table: every row's groups and anchors are copied (`moveGroup`, `moveAnchors`:
   2.8 of 4.9 ms in the V8 profile). A park moves back. With the prepared entries AFTER the stack nothing moves. The host does not care: with
   `retainedContainer@2` it shows the entry DECLARED `Shown`, not the last one.
2. **A conditional group (patch `r`).** `RevealAnswers` emits `if (pending != null) SideEffect { … }`: a group that appears in the bind's
   composition and goes in the next, before the whole list in the slot table. An unconditional `SideEffect`, and the wire's text as a derived
   state, take it away; the second recomposition after the open halves too (3.8 to 1.9 ms).
3. **The park composes in the back's frame (patch `p`).** The popped detail is recomposed into the shell (all its texts) before the list
   can be shown, in the same batch. The host does not need it: the entry is declared `Prepared` at the new epoch, so its old content is
   `Pending` and never drawn. The patch tells the content one frame later. The effects are held in the pop's task, as before.
4. **What stays:** the app's root, `KeliverNavHost` and the two entries' frames recompose (2.7 ms; 3.7 with the reveal).

| Patches | open, simple | open, reveal | open, reveal, heavy | back, simple | back, heavy |
|---|---|---|---|---|---|
| none | 11.18 | 13.12 | 17.73 | 8.94 | 13.92 |
| `o` | 7.28 | 9.97 | 14.60 | 7.31 | 11.99 |
| `o` `r` `p` | 7.19 | 8.49 | 13.30 | 3.99 (`k`) | 4.23 (`k`) |

`k` is the KIT's own share: the bench's detail reads the running count of taps, which a back changes, so the parked detail recomposes in the
back's frame although nothing asks it to (1.0 ms simple, 3.2 heavy). An app's detail does not do that. The rows with `k` leave it out.

## The "production gate" is not faster

The medians of `revi` (composed 104, batch 111) are two kinds of back mixed, 8 and 8. After an open that BOUND the entry (`n_atTap` 2): 138, 144,
drawn 163 to 179, the same as `rev`. After an open whose entry was dropped at the tap (`n_atTap` 1, nothing to park): 71, 79, 97 to 107. The heavy
`revi` rows have no kept entry at all (66 of 66 inline). The gate itself saves nothing on a back.

## System back never uses the host's own back

The kit gives the prototype's `LocalHostBackDispatcher`, which core's container does not read, so a system back goes through the guest. The
production template does the same on purpose (`HostFeatures.kt`: `LocalHostBackDispatcher` stays null). So B-4 measures production, and
production does not use NF1's host back, which shows the list in the frame of the press (THREE_WAY_BENCHMARK.md, the prototype: first draw
20.5 ms simple, 14 ms heavy).

## A12 after (estimates: A12 today minus the Mac saving x 15 for the main composition, x 12 for the rest)

| | today | with `o` `r` `p` |
|---|---|---|
| fresh prepared, simple, no reveal: drawn | 191-204 | about 127-140 |
| fresh prepared, simple, reveal: data drawn | 220-230 | about 151-161 |
| parked, reveal, heavy: data drawn | 274-300 | about 208-234 |
| back, kept entry, simple: drawn | 160-178 | about 97-115 (`ret` 85-94) |
| back, kept entry, heavy: drawn | 213-239 | about 100-126 (`ret` 120-129) |

**100 ms for a simple screen is not reached by these fixes.** What is left of about 155 ms: the wait for the vsync (about 12), the click and the
queue (17), the entry's own texts (40), the main composition (55), the host's apply and draw (28). Two larger steps remain: the general cost of
the core group (another spike), and the content first (patch `s`: under a reveal the host already draws an entry's content before it is live,
so the data can go a frame before the declared state). `s` as tried saves 1 ms on the Mac, because the app's root recomposes the host anyway, and
it breaks 10 tests that pin "the answer leaves in the frame that declares the state": it needs a design, not a patch.

## Tests

- `p` and `r` alone: keliver-nav, nav-testing, nav-core-frame and core-composeui pass, all of them.
- `o` (with `p`, `r`): 7 tests fail, each only because it spells the entries' order: 4 in keliver-nav, 2 in `KindEntryEpochTest`, and the golden
  `kinds-container2.golden`. `keliver-nav-testing` needed one line (`GuestTree.kindContent` took the first entry). No other test changed.
- No API and no schema changes. The batch of a bind loses its `move`. An app that ships `keliver-nav` 0.5.0 on a `@2` host works in either order.

## How to repeat it

```
gradle.sh <worktree> -Pkeliver.guestProfile :keliver-compose-bench:profileQuickJs "-PprofileArgs=gap=retainhost;prepkind;prepkind+reveal;prepkind+reveal+heavy,flags=;o;opr;oprk,iterations=20,rounds=3"
  # a12=<dir of the session's keep/> in the same args prints the A12 medians per arm and entry state
gradle.sh <worktree> -Pkeliver.guestProfile :keliver-compose-bench:jsNodeProductionRun "-PprofileArgs=gap=prepkind+reveal,flags=opr,count=1,iterations=20" -PprofileJitless
  # what ran per phase, and the changes; with -PprofileCpu -PprofileOut=<dir> instead of count=1, then:
gradle.sh <worktree> -Pkeliver.guestProfile :keliver-compose-bench:gapProfile -PcpuDir=<dir>/cpu -Plaps=203
sample-gradle.sh <worktree> --publish :host-android:assembleBenchmark    # one APK, both arms
kit-dryrun.sh gap                                                          # the emulator: each kind arm without and with `spike`
run.sh gap                                                                 # the A12: 20 launches (R_GAP=2)
```
