# NF5 B1 speed spike: cheaper shells and budget-respecting slices

Spike of 2026-12-20, ordered by the owner's decision (i) in [`README.md`](README.md) ("Decisions"):
how much cheaper can B1's preparation get on the A12, by (1) cheaper shell composition and (2) slices
that respect a small budget. It builds on #386 (the B1 spike). **Nothing was run on a phone.** Bench
code only; no published API changed.

- **Method.** Zipline QuickJS (the 2026-06-04 fork, Long as BigInt) on the Mac, 3 warm-up + 20
  iterations, the median of one slice (compose + apply, one go). A12 figures are **Mac × 11.5** (the
  A12 is 11.2-11.9× the Mac: README, "A12 result"); they are estimates, used the same way everywhere
  below. Runs: `profileQuickJs` with `b1=1,shells=<case>[@v-<trim>…],b1mode=<encoding>` (the args are in
  "How to rerun").
- **Replication (added after review).** Every figure in the headline and trim tables is the **median
  of three separate runs** (`build/speed2/r1-r3`, 2026-12-20; the cases in a different order in each
  run), with the range (min-max) of the three. The Part 1 first-pass numbers (one run, `build/speed/`)
  are kept only where marked "first pass".
- **Noise, measured.** The spread (max - min over the three runs, as a share of the median) of the
  same case is: sample shell simple 7.9%, heavy 1.4%, list 3.2%; `@v` simple 5.6%, heavy 2.5%, list
  6.6%; the combined trims simple 3.8%, heavy **22%** (one run of three, 24.9 against 20.4-20.8 ms;
  not explained), list 3.9%. Between sessions the same case moved up to 11% (the sample heavy shell
  21.3 ms in the first pass, 23.7 ms in the replication), so **absolute ms are comparable only inside
  one run**; this document uses medians of the replication throughout. **A gain is called
  distinguishable only if its whole three-run range lies on one side of the baseline's range;
  otherwise it is marked "not distinguishable from noise".** (The first version said "differences
  under about 3% are noise"; that was too tight.)
- **Caveat on the baseline.** `<shell>@v` is the same shell written against a set of primitives
  (`B1Variants.kt`) so each trim is an object switch, not a composable `if` (that would add a replace
  group per call). It emits the **same batch** as the sample's `B1Shells.kt` (same hash), but its
  non-restartable primitive methods add one group per widget: `@v` is 5-21% slower than the sample's
  shell (replication medians: simple 6.42 vs 5.70 ms, heavy 25.86 vs 23.71, list 33.05 vs 27.29).
  Trims are compared with `@v`, which **flatters every trim that removes groups** (`fast`, `flat`):
  part of what they gain over `@v` is only the cost `@v` itself added. Every headline figure below is
  therefore **against the sample's shell (`B1Shells.kt`)**, the shell an app has today.

## Answer in brief

All Mac figures: median of three separate runs, (min-max) in brackets, one go = compose + apply of
one composition, ms. A12 = Mac median × 11.5, an **estimate** (not run on the phone). **No row below
uses `skipdef`** (a wire-visible protocol change this document does not recommend; its own row is last).

| | simple | heavy | list |
|---|---|---|---|
| **Sample shell** (`B1Shells.kt`), Mac | 5.70 (5.64-6.09) | 23.71 (23.65-23.98) | 27.29 (27.07-27.95) |
| … A12 estimate / **measured p90 2026-12-05** (worst launch) | 66 / **70** (78) ms | 273 / **283** | 314 / **326** |
| **A: recommended trims** (generator `fast` stubs, `size`/`flat`/`spacer` in the app's layout, `LocalTextStyle` reads kept), Mac | 5.11 (5.06-5.26) | 20.97 (20.80-20.98) | 23.73 (23.42-27.63), 16 rows |
| … A12 estimate | **59 ms** | **241 ms** | **273 ms** |
| … A, list with the viewport's **11 rows** instead of 16 | | | 16.86 (16.76-17.79) |
| … A12 estimate | | | **194 ms** |
| vs the sample shell | -10% | -12% | -13% (16 rows); -38% (11 rows) |
| **B: A + a cheaper modifier encoder** (stand-in "modcache", `LocalTextStyle` reads not kept; its own baseline in the same mode: 4.84 / 19.64 / 21.29), Mac | 4.29 (4.09-4.29) | 16.68 (16.65-17.39) | 13.23 (12.86-13.51), 11 rows |
| … A12 estimate | 49 ms | 192 ms | 152 ms |
| Sections as own compositions, **largest section's slice** (compose + apply), Mac → A12 est., with A's trims (simple: one go, no sections) | n/a | 4.48 (4.36-4.51) → 52 ms (19 widgets) | 5.94 (5.84-5.96) → 68 ms (4 skeleton rows) |
| … the same section **with its entry start (1.3 ms) and batch (0.5-0.6 ms) in the same call** | n/a | 6.4 → **73 ms** | 7.8 → **90 ms** |
| … the same sections without A's trims (`@v`), slice alone / with start and batch | n/a | 5.11 → 59 / 80 ms | 8.06 → 93 / 114 ms |
| … list, **three** rows (interpolated 3/4, NOT measured), A: slice / one call | n/a | n/a | ≈ 51 / 73 ms |
| *Not recommended:* A + `skipdef` (first pass, ONE run, not repeated) | 4.59 → 53 ms | 19.84 → 228 ms | 15.60 → 179 ms (11 rows) |

Reading: the trims that are distinguishable from noise take **10-13%** off a shell (16 rows for the
list); the viewport-sized list skeleton takes a further 30%. They do not bring heavy or list near
100 ms in one go (241 and 194-273 ms). **Sections do** (decision (ii) is right), and **pausable
slices never do** (the apply is one slice, and the frontier grows by level). The first version of
this table headlined the `skipdef` runs (simple 53, heavy 228, list 179 ms); the like-for-like figures
are above. The -38% for 11 rows is against the sample's 16-row shell (rows are 30% of it, the other
trims the rest). Which single trims are distinguishable is in the trim table. Recommendation at the end.

## Part 1: where a shell's time goes

CPU profile, V8 `--jitless --cpu-prof` of the shell composed hidden, 300 iterations
(`b1shell=<case>`, new in `GuestProfileMain.kt`; the harness's batch stringify and driver, 11-13% of
samples, are the stand-in for the bridge and removed below). Attribution rules of GUEST_PROFILE.md
("The profile": each sample once; recording, then serializer lookups, then the first non-stdlib
module up the stack). Shares of the guest's own work:

| Where | simple | heavy | list |
|---|---|---|---|
| Compose runtime (slot table, groups, recomposer) incl. androidx.collection | 66% | 61% | 57% |
| … of which BigInt-backed `Long` helpers (runtime and androidx.collection) | 6% | 6% | 5% |
| kotlinx.serialization (json + core): recording | 12% | 16% | 21% |
| Serializer lookups in widget constructors | 5% | 6% | 5% |
| Generated stubs + protocol widgets + mirror types | 7% | 10% | 10% |
| Other Keliver runtime | 4% | 4% | 5% |
| Coroutines, GC | 4% | 2% | 1% |

(Computed from the profiler's partition after taking out the harness rows, 12-15% of the samples
(batch stringify and hash, driver, the program and loader). It is a V8 profile on a desktop CPU, so
read it as the order of magnitude, as GUEST_PROFILE.md does; `simple` has only 25 nodes per
iteration, so its row carries more of the one-time list setup. The QuickJS differential below is the
measure. The Compose-runtime row includes the cost of the group each stub adds and of the slot-table
writes of every `set(...)`; the profile cannot split a stub's own groups from the runtime's.)

**The QuickJS differential** (the same shells, the encoding switched, `b1mode`): recording off
(`none`; first pass, one run): simple 5.6 → 4.0 ms (-28%), heavy 23.3 → 18.3 (-22%), list 28.0 → 19.3
(-31%). The direct property encoder (`direct`; first pass): 0 (the BigInt guest already made property
encoding cheap). The modifier cache stand-in (`modcache`), medians of three runs: simple 5.70 → 4.84
(-15%), heavy 23.71 → 19.64 (-17%), list 27.29 → 21.29 (-22%) (ranges: 4.78-4.99, 19.64-20.98,
20.89-23.28, all clear of the baselines' ranges). So
**recording is a quarter of a shell and its modifiers are most of it** (heavy: 207 modifier elements
against 669 properties).

**Per widget**, one go costs 0.23 ms on the Mac (simple 5.6/25 nodes, heavy 21.3/101, list 27.9/141),
about 2.6 ms on the A12. Each widget is: the public stub (restart group; `splitModifierEvents`;
`LocalTextStyle` read twice for a `Text`), the `Gen*` stub (second restart group), the node group,
the `Children` group, then **at apply** the widget creation (twelve serializer lookups for a `Text`)
and one `appendPropertyChange` per property: **a `Text` records all 15 properties, defaults
included** (`ProtocolGenText1`). A heavy shell sends 669 properties for 101 widgets.

### The trims, each measured (Mac, slice median of three runs, (min-max); % against `@v` and against the sample)

`@v` = the baseline written through the primitives (it carries one extra group per widget the real
stubs do not, so **the "vs sample" column is the honest one**). D = the whole three-run range lies on
one side of the compared baseline's range; ND = not distinguishable from noise. All batches are the
library's byte for byte (same hash) except where noted. No `skipdef` in this table's rows.

| Trim | What | simple | heavy | list (16 rows) |
|---|---|---|---|---|
| sample shell | `B1Shells.kt` | 5.70 (5.64-6.09) | 23.71 (23.65-23.98) | 27.29 (27.07-27.95) |
| `@v` | baseline | 6.42 (6.13-6.49); +13% vs sample | 25.86 (25.72-26.36); +9% | 33.05 (31.59-33.79); +21% |
| `spacer` | a bar is a `Spacer`, not an empty `Box` | 6.31 (6.18-6.41): -2% vs `@v` **ND** | 26.03 (25.71-26.65): +1% **ND** | 33.22 (32.54-33.49): +1% **ND** |
| `size` | `size(w, h)`: one modifier element for two | 6.15 (6.10-6.20): -4% **ND** | 25.39 (25.36-25.52): -2% (marginal D; below any use) | 31.83 (31.60-32.65): -4% **ND** |
| `flat` | a wrapper that only pads is dropped | 6.02 (5.98-6.09): -6% D vs `@v`; +6% vs sample **ND** | 26.11 (25.26-26.52): +1% **ND** | 29.10 (28.89-29.66): -12% D vs `@v`; +7% vs sample (worse) |
| `spacer-size-flat` | the three | 6.07 (5.97-6.29): -5% **ND**; +6% vs sample **ND** | 25.94 (25.19-26.39): 0% **ND** | 28.89 (27.90-29.17): -13% D vs `@v`; +6% vs sample **ND** |
| `fast` | what a generator change would emit (below); `LocalTextStyle` reads removed | 5.34 (5.23-5.53): -17% vs `@v`; **-6% vs sample, D** | 21.88 (21.03-22.44): -15%; **-8%, D** | 26.59 (26.21-27.24): -20%; -3% **ND** |
| `fast-lts` | `fast`, with the generated `Text`'s two `LocalTextStyle` reads kept | 5.43 (5.28-5.60): **-5% vs sample, D** | 21.75 (21.40-21.84): **-8%, D** | 26.59 (26.32-26.90): -3% (marginal D) |
| `spacer-size-flat-fast` | all shape + fast | 5.03 (4.97-5.16): -22%; **-12% vs sample, D** | 20.83 (20.44-24.91): -19%; -12% (**ND**: one run of three, 24.91) | 23.62 (22.76-23.68): -29%; **-13%, D** |
| `spacer-size-flat-fast-lts` | the same, `lts` reads kept (**recommended combination "A"**) | 5.11 (5.06-5.26): **-10% vs sample, D** | 20.97 (20.80-20.98): **-12%, D** | 23.73 (23.42-27.63): -13% (**ND**: one run of three, 27.63) |
| `v-rows11` | the list's skeleton has 11 rows (the A12's viewport), not 16 | | | 23.24 (23.10-24.15): **-30% vs `@v`, D** |
| `spacer-size-flat-fast-rows11` | all shape + fast + 11 rows | | | 16.99 (16.68-17.29): **-38% vs the sample's 16 rows, D** (-28% vs the same trims at 16 rows) |
| `spacer-size-flat-fast-lts-rows11` | "A" + 11 rows | | | 16.86 (16.76-17.79) |
| `fast-skipdef`, `…-skipdef` (**not recommended; first pass, ONE run, not repeated**; the batch changes) | a property at its default is not sent | 4.59 (-29% vs `@v`, all trims) | 19.84 (-15%) | 22.98 (-28%); 15.60 with 11 rows |

Reading (the figures that matter are the medians and ranges above; the first pass's single-run
percentages, which the replication does not reproduce, are withdrawn):

- **`size`, `spacer`: nothing distinguishable from noise, anywhere. `flat`: -6% (simple) and -12% (list)
  against `@v`, but against the sample's shell all three together are +6% to +9% (worse), i.e. no gain**:
  `@v`'s extra group per widget absorbs what the layout trims save. The first version of this document
  reported them as -12% (simple) and -16% (list) "layout guidance gains"; those were against `@v`, not
  the sample's shell (against the sample: +6% simple, +9% heavy, +6% list). **The layout guidance
  (`size`/`flat`/`spacer`) is not worth recommending for time.** It stays a style note (fewer nodes on
  the wire; the I4b structure must be the real screen's anyway), 0.5 agent-day at most. What remains
  distinguishable on the list is the skeleton's rows.
- **`fast`: simple -6%, heavy -8% against the sample's shell (D); list -3% (ND)**, same batch byte for
  byte. (Against `@v` it looks like -15% to -20%; that includes the group `@v` added.) The stubs are two
  restartable functions deep (public, then `Gen*`); emitting the node in the public stub directly (one
  non-restartable function) removes a group and a call per widget. This is a **generator change**
  (`keliver-compose-generator`, the gate-A and core outputs). The heavy shell is mostly `Text` and
  `Row`, where the two restart groups were already cheap next to recording.
- **`fast` and the `LocalTextStyle` reads (review item 7).** The first `fast` dropped the generated
  `Text`'s two `LocalTextStyle.current` reads (Generated.kt:46, 49, 65: the parameter default and
  `default_style`, which it compares to send `null` for the default style). A real generator emitting
  the same code cannot drop them without a sentinel default. `fast-lts` puts both reads back (a
  non-restartable method on an object: no group is added): simple +2% (5.43 vs 5.34), heavy -1% (21.75
  vs 21.88), list 0% (26.59 vs 26.59), and in the combined trims +2%, +1%, +0%: **inside the noise on
  every kind, so the gain of `fast` survives the reads**. What this does not model: a *sentinel* design
  (cheaper than two reads, unmeasured) and a `Text` whose style is not the default (an extra
  comparison). The headline rows keep the reads.
- **`skipdef`: small in time (first pass, one run: -2% to -4% more) although it cuts the batch by
  40-55%** (properties 669 → 242). It assumes the host widget already holds the schema default, so it
  is a protocol-level change with a host equality check per property. Not recommended: not worth its
  risk for time; worth it for bytes only if the bridge matters, and the serialization share said it
  does not (4-6% of an open). It is **not in any headline row** except the last, separate one.
- **The modifier encoder is the one big library-side lever**: `modcache` alone -15% / -17% / -22% (see
  above, distinguishable); stacked on the trims (without `lts`, so slightly optimistic) simple 4.29
  (4.09-4.29), heavy 16.68 (16.65-17.39), list 11 rows 13.23 (12.86-13.51): row B of "Answer in brief".
  It is a cache stand-in, not a design (GUEST_PROFILE.md, "Cheap code fixes"); a direct modifier
  encoder is the product form.
- **The skeleton's rows are the list's cost** (11 vs 16 rows: -30% vs `@v`, D; the viewport report
  exists, NF3). Whether an 11-row skeleton keeps I4b is below, in the recommendation.
- **`@NonRestartableComposable` helpers and inlining** (not measured): the shell's own helper calls
  are a few groups of 100+; at most 2-3%.
- **Not avoidable from our side:** the Compose runtime's own cost per group, the `Long` helpers in
  `start`/`end` (`compositeKeyHashCode`) and in androidx.collection's `LongArray` metadata
  (`IntObjectMap.get`, `MutableIntSet.remove`): 5-6% of a shell and they are inside the runtime. We
  can only call fewer groups (that is `fast`, `flat`, fewer rows).
- **Serializer lookups (5% of a shell)**: `serializers-once.patch` (GUEST_PROFILE.md measured 5-7%
  on a back). Not re-measured here (it patches the library).

## Part 2: slices that respect a budget

### Why a slice is bounded by the frontier (the Compose runtime's source)

Compose runtime 1.12.x (JetBrains `compose-multiplatform-core`, `jb-main`;
`PausableComposition.kt`, `GapComposer.kt`, `Recomposer.kt`; read through a summariser, and the last
39 KB of `GapComposer.kt` were not read, so the claims below are also checked by the measurements):

- **The check is only in `shouldExecute`**, which the compiler calls at the start of a skippable
  composable, and only `if ((flags and 1) == 0) && (inserting || reusing)` (not a restart) and
  `shouldPauseCallback.shouldPause()` is true and the scope is not `resuming`. Then the scope is
  marked `paused`, reported (`reportPausedScope`) and **its body is skipped**.
- **Siblings are not stopped.** The pause is per scope: every later sibling's `shouldExecute` asks
  the callback again, and an exhausted budget answers true each time, so every later call at every
  ancestor level becomes a deferred scope.
- **A resumed scope's own body is not gated.** `recomposePaused` passes **all** reported scopes to
  `composition.recordModificationsOf(...)` and calls an ordinary recompose; a paused scope re-enters
  by the restart path (flag bit 0, `resuming`), so it composes in full. Only its *children* ask the
  callback again. There is no API to resume a subset of the deferred scopes.
- **`apply()` is one step** (`PausedComposition.apply`), the whole change list in one go. For us the
  apply is the guest's widget creation and recording, so it is a large part of the cost.

So with a budget exhausted early, every resume composes the bodies of **every** deferred scope: the
next level down, breadth first. Slice k costs the width of level k. Measured, heavy shell, one
iteration, budget 1 check (ms per slice): `0.3 0.4 0.4 0.4 0.4 0.3 0.4 0.6 0.8 0.6 0.6 1.1 2.8 7.8
11.9 8.6 6.8 7.5 9.9 18.0 19.3 11.8 1.1 0.9 1.2 0.9 8.4`: tiny slices while the tree is narrow, then
the widest level (the label rows) in 18-19 ms, and the **last slice, the apply, 8.4 ms**. List at
budget 1: the widest 23.7 ms, the apply 16.9 ms.

| Shell, checks per slice | slices | largest slice, p90 | sum |
|---|---|---|---|
| heavy `@v`, 1 | 31 | 22.8 | 146 |
| heavy `@v`, 4 | 22 | 17.5 | 121 |
| heavy `@v`, 16 | 13 | 10.9 | 82 |
| heavy `@v`, 64 | 6 | 9.8 | 45 |
| list `@v`, 1 / 4 / 16 / 64 | 37 / 33 / 22 / 10 | 24.9 / 18.8 / 11.2 / 10.9 | 229 / 192 / 120 / 49 |

**Floor:** the apply slice is 8-10 ms (heavy) and 12-17 ms (list) on the Mac, **100-120 ms and
140-195 ms on the A12 at any budget.** No pausing scheme beats that for a shell composed as one
composition.

### The options

- **(a) A resume driven from our side so deferred scopes also pause.** Not possible with the public
  API: `resume` takes one callback and resumes all deferred scopes; a callback that is true from the
  start only turns each resume into one more level (breadth first, the rows above). The callback
  cannot name a scope. **Rejected, from the source and the measurement.**
- **(b) Restart-scope boundaries in the shell** (each section and row its own `@Composable`; with
  `chunk<N>`, N siblings in a further scope, a balanced tree). Measured: heavy at 16 checks, p90 of
  the largest slice 10.9 (flat), 8.8 (`blocks`), 8.6 (`blocks-chunk2`), 8.2 (`blocks-chunk3`); at 64
  checks 9.8 / 11.4 / 8.9 / 9.3. List: 11.2 / 11.1 / 13.6 (chunk 2) / 14.1 (chunk 4) at 16;
  10.9 / 11.9 / 12.0 / 12.2 at 64. **No gain beyond noise**, because the largest slice is the apply
  (above). A generator or keliver-nav cannot add boundaries that matter. **Rejected.**
- **(c) Blocks composed as separate sub-compositions, each composed and applied on its own** (the
  owner's decision (ii)). Each section is its own pausable (or one-go) composition, so its compose
  *and apply* are bounded by its size. Measured as each part alone in its own **root** entry (one go,
  `part<N>`), three runs, median (min-max) of the slice; "A" = the recommended trims (`fast`,
  `size`/`flat`/`spacer`, `lts` reads kept). Parts 3 and 4 of heavy were measured once (first pass:
  5.15 and 5.23 ms) and are taken equal to parts 1 and 2:

  | Part | widgets | slice, `@v` | slice, A | emit | start of the entry |
  |---|---|---|---|---|---|
  | heavy 0: header, amount row, chips | 21 | 3.91 (3.81-4.01) | 3.23 (3.22-3.36) | 0.33 | 1.2-1.4 |
  | heavy 1-4: one section (title + 6 rows) | 19 | part 1: 5.03 (4.95-5.10); part 2: 5.11 (4.92-5.14) | part 1: 4.48 (4.36-4.51); part 2: 4.44 (4.28-4.46) | 0.59 | 1.2-1.4 |
  | heavy 5: actions, footer | 9 | 3.27 (3.08-3.37) | | 0.31 | 1.2-1.4 |
  | list 0: header, actions, count | 16 | 3.38 (3.25-3.40) | 2.97 (2.86-3.00) | 0.32 | 1.2-1.3 |
  | list 1: four skeleton rows | 32 | 8.06 (7.91-8.51) | 5.94 (5.84-5.96) | 0.55 | 1.2-1.5 |

  **What the totals assume (item 5 of the review).** Compared in total (start + slices + batch), for
  the heavy shell and `@v`: one go costs 1.3 + 25.9 + 2.8 = **30.0 ms**; six sections each in their own
  entry cost 7.7 (six starts) + 27.5 (slices) + 3.0 (six batches) = **38.2 ms, +27%** (the first pass
  measured the same design at +41%). Slices alone are +6% (this run) to +20% (first pass). If the
  skeleton added all section containers in **one** step (one start, unmeasured), the total would be
  about +6%. The list: 5 entries cost 44.5 ms against 36.8 (+21%). **So: "+20% to +40% in total,
  if every section is its own entry with its own batch"; the first version's "+20%" was slices only.**

  **Tap delay, the figure the limit is about.** A call is one slice, or start + slice + batch if the
  host runs them as one call (the design does not say yet; both are shown). Heavy, largest section (19
  widgets): `@v` 5.11 → **59 ms** slice alone, 5.11 + 1.3 + 0.6 = 7.0 → **80 ms** as one call; with A
  4.48 → **52 ms** slice, 6.4 → **73 ms** as one call. List, four rows: `@v` 8.06 → **93 ms** /
  9.9 → **114 ms**; with A 5.94 → **68 ms** / 7.8 → **90 ms**. **Three rows are not measured**; by
  proportion (3/4 of the four-row part) with A: about 51 ms slice / 73 ms as one call; `@v` about 70
  / 91 ms. It is the only option that bounds the apply. **Promising: this is the one to build, but
  the measurement is of roots, not of what B1's design needs; see the risks below.**
  - **Risks the root-entry measurement does not cover** (review item 6):
    - **I4b, the shell does not move under the data.** The bind fills the shell **in place**. With N
      sections the guest holds N compositions whose nodes the bind must find and fill; a section that
      is composed *later* than the data's arrival would appear under data that is already shown, so
      the order "all sections applied, then bind" has to hold for every one of the N entries (a
      longer window than one composition's). Untested.
    - **I14, the epoch rule with N+1 recomposers.** The host tests (36) force both orders of **two**
      recomposers (the shell's and the main). With N sections that is N+1 recomposers feeding one
      applier; each pair of orders is a case. Untested.
    - **I12, I13: cancelling N sections.** A guest that never answers, a decline, a tap during
      section k: the sections already applied must be dropped as one, and section k+1 must not start
      after the cancel. The kit has no tap injection (README, A12 follow-up (a)).
    - **State and effects of one entry applied with its content** (the owner's invariant): held
      effects are per composition; N of them are released, or dropped, together.
  - **What a first step would prove** (1-1.5 agent-days, before the 5-9): a host test with two
    sections of one kind, each its own entry, proving I4b (nodes of section 1 are the nodes the bind
    fills), I14 with 3 recomposers in both orders, and a cancel between section 1 and 2; plus the A12
    run of `part<N>` with the start and batch in the same call. If any fails, the kind is not prepared
    (the owner's fallback), and the heavy and list rows of the recommendation fall away.
- **(d) Anything else found.**
  - **Fewer, deeper pauses do not help** (rows above); **a time-based callback is the same as the
    count** (the callback only ever answers true or false per scope).
  - **The shell is data-independent**, so its batch could be recorded once (build time or first
    run) and the guest composition rebuilt without recording... The bind needs the guest's nodes, so
    this is the "seed frame" backlog item, not a slicing option. Not measured.
  - **Composing the shell in the main composition while idle** (not a sub-composition) has the same
    cost; the sub-composition is for isolation (I12-I14), not speed.

## The generator's `fast`, measured on the real generated API (2026-12-22, GO)

The `fast` rows above were hand-written primitives that dropped **both** groups (and with them the public stub's
skipping). That variant is rejected: a component whose parameters are unchanged would recompose when its caller
does. What survives keeps the public stub (restartable, skippable) and drops the second restart group, the one of
the `Gen*` node function the schema codegen emits (`@NonRestartableComposable`; `keliver-tooling-codegen`,
`composeGeneration.kt`). Nothing an app sees changes: `StubRecompositionPinTest` pins, on main's generator and
unchanged with the change, how often an app's lambdas run (an unchanged component, a changed parent, state read in
a content lambda, a lambda parameter, a changed modifier, a lambda with a receiver, lazy items) and the hash of the
batches, and, from Compose's own trace markers, how often each generated stub itself ran (an unchanged stub that ran
again does not show in the app's lambdas). The rejected variant (public stubs non-restartable) fails three of those
tests, as the mutation of the review round showed; main's generator passes all of them. The batch of every shell is
byte for byte main's (hash 620780640 / 1572146553 / 977053625).

Measured on the real generated API of the Gate A group (the sample's own `B1Shells.kt`, `shells=simple+heavy+list`,
no hand-written primitives), main's bundle against the change's, interleaved, 5 runs each, 20 iterations, slice
median in ms (median, min-max). The Mac was busy (load average 7 to 15: other agents' builds), so a run is
sometimes disturbed; the first table row of the PR shows every run. **The five interleaved runs of `simple` and `heavy`
were not repeated in the review round** (the load average was 5 to 8 when checked; the brief asks for under 4).
How to rerun them: "How to rerun" below.

| | simple | heavy | list (16 rows) | open (ordinary screen) | back |
|---|---|---|---|---|---|
| main | 6.01 (5.81-6.54) | 24.86 (23.62-27.05) | 29.78 (29.12-30.16) | 10.60 (9.99-11.16) | 43.05 (41.07-43.95) |
| change | 5.65 (5.34-8.35) | 22.59 (21.49-23.56) | 27.70 (26.40-28.50) | 9.72 (9.39-9.81) | 40.35 (39.59-41.32) |
| | -6.0%, **ND** (one disturbed run, 8.35; the ranges overlap) | **-9.1%, distinguishable**, but by 0.06 ms at the ranges' ends (change max 23.56, main min 23.62) | **-7.0%, distinguishable** | -8.3%, distinguishable | -6.3%, **ND** (4 of 5 clear is not the rule) |

By the rule at the top (a gain is distinguishable only if the change's whole range lies on one side of main's
range), `simple` and `back` are **not distinguishable**, and heavy clears main by 0.06 ms at the ends of the ranges,
on a loaded machine; list and open are clear. The gate of the brief (heavy and list each better than 4%) is met by the
medians; the figures are Mac figures. **No A12 run has happened** (README, "A12 follow-up"): the phone's
confirmation is below, under the cost.

**Why one group less (-9% / -7%) beats the earlier two-group variant (-8% / -3%)**, a likely reason and not a fact:
the two variants were measured against different baselines (the earlier one against `@v`'s hand-written primitives,
the sample shell's own timing in another session) and on a machine with another load, and a session-to-session drift
of up to 11% is measured above; the two sets of percentages are not on one scale. This section compares main's
bundle with the change's, interleaved on the same machine, and that comparison is the one to trust.

Limiting it to the five widgets of the shells (Text, Row, Column, Box, Spacer) gives simple -7.7%, heavy -7.3%, list
-2.5% (not distinguishable): the list's widgets outside the five matter, so the change applies to every `Gen*` node
function of the generated API. A hand-written schema's composable (the legacy layout's `Row`) IS what an app calls and
keeps its group. `@NonRestartableComposable` was chosen over an `inline` node function (Mac: simple -7.4%, heavy
-11.0% (not distinguishable), list -4.8%; it needs `@PublishedApi` on the scope objects, changes the API dump and
copies the node's code into each stub, which the size budget does not want).

## What each costs to productize

| Item | Gain (Mac, vs sample shell) | Cost (agent-days) | Modules | Published API |
|---|---|---|---|---|
| Sections as sub-compositions (decision (ii)), per kind | per call: heavy 273 → 59-80 ms; list 314 → 70-114 ms (3-4 rows), see (c) (A12 estimates, p90 about 5% higher) | **7-9** (was 5-6; the review's reading): the section API in keliver-nav (a `section` entry per block, a skeleton that adds containers in one step, the per-section apply and ack), host tests for I4b/I14/I12/I13 with N+1 recomposers, B1's test bench. A first step of 1-1.5 days (below, "What a first step would prove") decides whether to go on | keliver-nav, keliver-compose-gatea-composeui (b1Guest → product), guest runtime | yes (new nav API) |
| Generator: node-direct, non-restartable public stubs (`fast`) | **Rejected as measured** (hand-written primitives, public stubs non-restartable: an unchanged component would recompose with its caller). **What is built instead** (PR #558, section "The generator's `fast`, measured on the real generated API"): the `Gen*` node functions lose their own restart group, the public stubs keep theirs. On the real generated API, main's bundle against the change's, interleaved: heavy -9.1% (the ranges' ends 0.06 ms apart), list -7.0%, open -8.3% distinguishable; simple -6.0% and back -6.3% not (ND). | **About 1 day, done** (the change plus its pin test); **left: the A12 session** confirms it on the phone (0.5 day, with the sectioned shells) | keliver-tooling-codegen (`composeGeneration.kt`) | no (signatures unchanged; the annotation changes no JVM or klib signature) |
| Direct modifier encoder | -15% / -17% / -22% alone (the stand-in, medians of three; clear of noise) | 4-5 (GUEST_PROFILE.md's earlier estimate; a design, not the cache) | keliver-compose-gatea-compose, protocol-guest | no |
| Layout guidance (`size`, `flat`, `spacer`) | **none against the sample shell** (+6% to +9%, not distinguishable); not recommended for time | 0.5 as a style note only | docs, app code | no |
| Viewport-sized list skeleton (11 rows) | list -30% (distinguishable) | 1: a doc section and a lint note; the viewport rows from NF3's report | docs, app code | no |
| Skip defaults on first set | 2-4% time (first pass, one run), -45% bytes; **not recommended** | 4-5, with a host default-equality check per property | protocol-guest, host | wire-visible |
| A12 confirmation of the sectioned shells | | 1 (README "A12 follow-up (c)"; start from `B1Variants.kt`'s `part<N>`, with start + slice + batch in one call) | sample kit | no |

## Recommendation: the limit B1 could adopt

Per call, on the A12, p90, **estimates (Mac median × 11.5)** until the phone run. A calibration to
keep in view: the same method applied to the sample shells gives 66 / 273 / 314 ms against the phone's
measured p90 of 70 / 283 / 326 ms, i.e. **the estimate runs 4-6% below the p90**; add about 5% to
every estimate below for a p90. Session-to-session drift on the Mac was up to 11%.

**The limit the evidence supports: keep 100 ms for all three kinds, with sections for heavy and list.
75 ms is not supported for heavy; 75 ms for simple only after the generator change; 90 ms for list
leaves little margin.** In detail (estimate; ×1.05 for a p90 in brackets):

- **Simple kind: one go, 100 ms now.** The sample shell is 66 ms (measured p90 70, worst launch 78):
  **it fails a 75 ms limit in a bad launch, and today's shell cannot be pushed under 75 by layout
  guidance (not distinguishable from noise).** With the generator change `fast` (and the `lts` reads
  kept) it is 62 ms (65 as a p90; 59 ms with the layout trims on top, which are not distinguishable
  from noise by themselves), about 49-53 ms with a cheaper modifier encoder: 75 ms is realistic
  **after** the generator work, not before. That work is now the smaller change of the section "The generator's
  `fast`, measured on the real generated API" (about a day, built in PR #558), whose gain on the real stubs is
  smaller than the hand-written variant's: simple -6.0% is **not distinguishable** (ND) and heavy's clearance is
  0.06 ms. So the 75 ms limit for simple stays **unproven until the A12 session** confirms the gain and the margin on
  the phone (a p90 per launch, against the 70 ms measured p90 of today's shell); keep 100 ms until then.
- **Heavy kind: sections of at most about 20 widgets, 100 ms.** The largest section (19 widgets) is
  59 ms slice alone / 80 ms with its start and batch in one call (`@v`, a root entry); 52 / 73 ms with
  the trims (p90: 55 / 77). **75 ms is borderline** (it needs the trims and the start and batch kept
  out of the call or the section cut to about 15 widgets); 100 ms holds with margin. One go is 241-273
  ms, so it must be sectioned.
- **List kind: an 11-row skeleton in sections of 3 rows, 100 ms.** One go with 11 rows is 194 ms with the
  trims (152 with a modifier encoder), so it must be sectioned. Four rows would be 90-114 ms all-in
  (over 100 without the trims); **three rows, interpolated and not measured, are about 51 ms slice / 73
  ms one call with the trims, 70 / 91 without (p90 77 / 96).** 90 ms leaves little margin without the
  trims; 100 ms holds. The 11-row skeleton: 11 × 72 dp + 128 dp (header, two actions, count bar) =
  920 dp, above the 891 dp the README names as 3.4's tallest first viewport, so it fills the screen
  on that arithmetic; the bind **appends** data rows 12+ below the fold (existing nodes do not
  move, I4b), and replaces skeleton rows in place. Untested with a longer list; it is a risk to put in
  the first step below.
- **A kind whose sections cannot be cut under the limit** is not prepared (the owner's rule, unchanged).
- **Confidence:** moderate for 100 ms (every figure is a Mac estimate with a 4-6% calibration error, the
  trims' gains are 10-13% and the sections have never been run on the phone or under B1's invariants);
  low for 75-90 ms. Tighten only after the 1-day A12 run of sectioned shells (start, slice and batch in
  one call), and after the first step of the sections' risks.

What the spike does **not** change: decision (iii) (the touch-down pause), the per-call limit being a
tap delay, not a total (a sectioned heavy shell takes 5-6 idle frames and costs **20% to 40% more in
total**, depending on whether each section pays its own entry start; see (c)).

## What is left (agent-days)

- The sectioned shells on the A12 (README "A12 follow-up (c)", with a `part` loop in `B1Kit`): 1.
- A first step on sections (two sections of one kind, I4b, I14 with 3 recomposers, a cancel between
  them): 1-1.5, before committing to the rest.
- Productizing sections (decision (ii)): **7-9**. Generator `fast`: done in PR #558 (about 1 day); the A12
  confirmation of it (and of simple's 75 ms) is 0.5, with the sectioned shells. Direct modifier encoder: 4-5.
- Not run: iOS; `heavy=2` (varied structure); a tap arriving during a section; the serializer-lookup
  patch on shells; `@NonRestartableComposable` helpers in the app's own layout.

## How to rerun

```
# the baseline and a variant, in one run (case = <shell>@v-<trim>-…; trims: spacer size flat fast lts skipdef rows<N> blocks chunk<N> part<N>)
# the replication (3 runs, the cases in a different order each time; raw logs were build/speed2/r1-r3, mc1-mc3, p1-p3):
#   shells=<case>+<case>+… ,budgets=1000000,warmup=3,iterations=20  (b1mode=kotlinx, and modcache for row B)
./gradlew -Pkeliver.guestProfile :keliver-compose-gatea-profile:profileQuickJs \
  "-PprofileArgs=b1=1,b1mode=kotlinx,shells=heavy+heavy@v+heavy@v-fast,budgets=16+1000000,warmup=3,iterations=20,label=speed" -PprofileOut=<dir>
# b1mode=none|direct|modcache: the recording bounds. "QJS B1 shape" lines print the batch hash and counts.
# main's bundle against a change's, interleaved (the "generator's fast" section): build each side's bundle ONCE, from
# its own checkout (saveBundle is a Copy: it keeps what else is in the directory), then alternate the runs
./gradlew -Pkeliver.guestProfile :keliver-compose-gatea-profile:saveBundle -PsaveTo=<dir>/bundle-main    # on main
./gradlew -Pkeliver.guestProfile :keliver-compose-gatea-profile:saveBundle -PsaveTo=<dir>/bundle-change  # on the branch
for i in 1 2 3 4 5; do for side in main change; do
  ./gradlew -Pkeliver.guestProfile :keliver-compose-gatea-profile:profileQuickJs -PprofileBundle=<dir>/bundle-$side \
    "-PprofileArgs=b1=1,b1mode=kotlinx,shells=simple+heavy+list,budgets=1000000,warmup=3,iterations=20,label=$side-$i" \
    -PprofileOut=<dir>/out-$side-$i
done; done
# the slice medians are in each run's "QJS B1 shape" / slice lines; check the machine's load average first (under 4)
# the CPU profile of one shell (Node, jitless), then its summary
./gradlew -Pkeliver.guestProfile :keliver-compose-gatea-profile:jsNodeProductionRun -PprofileJitless \
  "-PprofileArgs=b1shell=heavy,iterations=300,warmup=5" -PprofileCpu -PprofileOut=<dir>
./gradlew -Pkeliver.guestProfile :keliver-compose-gatea-profile:profileSummary -PcpuProfile=<file.cpuprofile>
```

Code: `keliver-compose-gatea-profile/src/jsMain/.../B1Variants.kt` (the variants), `B1Slices.kt`,
`GuestProfileMain.kt` (`b1shell`, the variant hook), `QuickJsProfile.kt` (`b1mode`, the shape and
slice lines).
