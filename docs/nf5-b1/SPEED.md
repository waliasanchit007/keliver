# NF5 B1 speed spike: cheaper shells and budget-respecting slices

Spike of 2026-12-20, ordered by the owner's decision (i) in [`README.md`](README.md) ("Decisions"):
how much cheaper can B1's preparation get on the A12, by (1) cheaper shell composition and (2) slices
that respect a small budget. It builds on #386 (the B1 spike). **Nothing was run on a phone.** Bench
code only; no published API changed.

- **Method.** Zipline QuickJS (the 2026-06-04 fork, Long as BigInt) on the Mac, 3 warm-up + 20
  iterations, the median of one slice (compose + apply, one go) with p90 and max in brackets. A12
  figures are **Mac × 11.5** (the A12 is 11.2-11.9× the Mac: README, "A12 result"); they are estimates.
  Runs: `profileQuickJs` with `b1=1,shells=<case>[@v-<trim>…],b1mode=<encoding>` (the args are in "How
  to rerun"). Two independent runs of the simple shell agreed within 0.3 ms; the differences below
  under about 3% are noise.
- **Caveat on the baseline.** `<shell>@v` is the same shell written against a set of primitives
  (`B1Variants.kt`) so each trim is an object switch, not a composable `if` (that would add a replace
  group per call). It emits the **same batch** as the sample's `B1Shells.kt` (same hash), but its
  non-restartable primitive methods add one group per widget: `@v` is 5-17% slower than the sample's
  shell (simple 6.5 vs 5.6 ms, heavy 23.4 vs 21.3, list 31.8 vs 27.9). Trims are compared with `@v`;
  "vs sample" below is against `B1Shells.kt`.

## Answer in brief

| | simple | heavy | list |
|---|---|---|---|
| Baseline one go, Mac (sample shell) | 5.6 ms | 21.3-23.3 | 27.9 |
| A12 estimate (× 11.5) / measured p90 2026-12-05 | 64 / 70 ms | 245 / 283 | 321 / 326 |
| Everything below that is **app or generator side** (shape, fast stubs, viewport-sized rows), Mac | 4.6 | 19.8 | 15.6 (11 rows) |
| … A12 estimate | **53 ms** | **228 ms** | **179 ms** |
| … plus a cheaper modifier encoder (stand-in, "modcache"), Mac | 4.1 | 16.8 | 13.4 |
| … A12 estimate | 47 ms | 194 | 154 |
| Sections as own compositions, largest section + its batch, Mac (A12 est.) | n/a | 5.5 + 0.6 (**70 ms**) | 8.5 + 0.6 for 4 rows (**105 ms**) |

**Cheaper shells alone do not get heavy and list under 100 ms in one go; sections do** (decision (ii)
is right), and **pausable slices never do** (the apply is one slice, and the frontier grows by level).
Recommendation at the end.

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
(`none`): simple 5.6 → 4.0 ms (-28%), heavy 23.3 → 18.3 (-22%), list 28.0 → 19.3 (-31%). The
direct property encoder (`direct`): 0 (the BigInt guest already made property encoding cheap). The
modifier cache stand-in (`modcache`): simple 4.7 (-16%), heavy 19.2 (-18%), list 20.5 (-27%). So
**recording is a quarter of a shell and its modifiers are most of it** (heavy: 207 modifier elements
against 669 properties).

**Per widget**, one go costs 0.23 ms on the Mac (simple 5.6/25 nodes, heavy 21.3/101, list 27.9/141),
about 2.6 ms on the A12. Each widget is: the public stub (restart group; `splitModifierEvents`;
`LocalTextStyle` read twice for a `Text`), the `Gen*` stub (second restart group), the node group,
the `Children` group, then **at apply** the widget creation (twelve serializer lookups for a `Text`)
and one `appendPropertyChange` per property: **a `Text` records all 15 properties, defaults
included** (`ProtocolGenText1`). A heavy shell sends 669 properties for 101 widgets.

### The trims, each measured (Mac, slice median, p90 and max in brackets)

`@v` = the baseline written through the primitives. "Hash" says whether the batch is the library's.

| Trim | What | simple | heavy | list | Batch |
|---|---|---|---|---|---|
| sample shell | `B1Shells.kt` | 5.57 (5.59/5.64) | 21.34 (21.65/27.03) | 27.88 (28.20/32.73) | the reference |
| `@v` | baseline | 6.51 (6.67/6.96) | 23.37 (23.67/27.29) | 31.78 (33.70/36.30) | **same hash** |
| `spacer` | a bar is a `Spacer`, not an empty `Box` | 6.42 | 23.33 | 30.92 | other widget, same size |
| `size` | `size(w, h)`: one modifier element for two | 6.01 (-8%) | 23.35 (0%) | 30.27 (-5%) | 36/207/315 → 36/175/249 elements |
| `flat` | a wrapper that only pads is dropped | 5.80 (-11%) | 23.19 (-1%) | 27.81 (-12%) | one node fewer per wrapper |
| `spacer-size-flat` | the three | 5.73 (-12%) | 25.89 (+11%: one run, not reproduced by the `fast` rows below; read as noise or an interaction not chased) | 26.84 (-16%) | |
| `fast` | what a generator change would emit (below) | 5.07 (-22%) | 21.19 (-9%) | 25.04 (-21%) | **same hash** |
| `fast-skipdef` | + a property at its default is not sent | 4.87 (-25%) | 20.76 (-11%) | 24.24 (-24%) | smaller: heavy 669 → 242 properties, 55.6 → 31.4 KB |
| `spacer-size-flat-fast` | all shape + fast | 4.77 (-27%) | 21.37 (-9%) | 21.97 (-31%) | |
| `…-fast-skipdef` | everything but the rows | 4.59 (-29%) | 19.84 (-15%) | 22.98 (-28%) | |
| `…-rows11` | the list's skeleton has 11 rows (the A12's viewport), not 16 | | | 15.60 (-50%) | rows are the list's cost |

"-%" is against `@v`; against the sample shell the same rows are 18% (simple, all), 7% (heavy, all)
and 44% (list, all with 11 rows). Reading:

- **`size`, `flat`, `spacer`: a few percent, only where the shell has many bars** (simple, list). They
  change no pixel, but they change the wire (fewer nodes and elements) and the I4b structure must be
  the real screen's, so these are guidance for the app's own layout (0.5 agent-day: a doc and a lint),
  not a library change. `spacer` alone does nothing.
- **`fast`: -9% to -22% against `@v`, same batch byte for byte.** The stubs are two restartable
  functions deep (public, then `Gen*`) and re-read `LocalTextStyle`; emitting the node in the public
  stub directly (one non-restartable function) removes a group, a call and the local reads per widget.
  This is a **generator change** (`keliver-compose-generator`, the gate-A and core outputs). The
  honest saving is against the **sample shell**, not `@v` (which carries one extra group per widget
  that the real stubs do not): simple -9% (5.57 → 5.07), list -10% (27.88 → 25.04), heavy about 0
  (21.34 → 21.19). The heavy shell is mostly `Text` and `Row`, where the two restart groups were
  already cheap next to recording.
- **`skipdef`: small in time (-2% to -4%) although it cuts the batch by 40-55%** (properties 669 →
  242). It assumes the host widget already holds the schema default, so it is a protocol-level
  change with a host equality check per property. Not worth its risk for time; worth it for bytes
  only if the bridge matters, and the serialization share said it does not (4-6% of an open).
- **The modifier encoder is the one big library-side lever**: `modcache` (-16% to -27% by itself)
  stacks to simple 4.1, heavy 16.8, list 13.4 ms with everything above (table in "Answer in brief").
  It is a cache stand-in, not a design (GUEST_PROFILE.md, "Cheap code fixes"); a direct modifier
  encoder is the product form.
- **The skeleton's rows are the list's cost** (11 vs 16 rows: -30%; the viewport report exists, NF3).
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
  *and apply* are bounded by its size. Measured as each part alone in its own entry (one go, the
  step included, `part<N>`):

  | Part | widgets | slice median (p90) | emit | start of the entry |
  |---|---|---|---|---|
  | heavy 0: header, amount row, chips | 21 | 3.88 (3.99) | 0.34 | 1.31 |
  | heavy 1-4: one section (title + 6 rows) | 19 | 5.19 / 5.22 / 5.15 / 5.23 (5.35-5.48) | 0.60 | 1.3-1.4 |
  | heavy 5: actions, footer | 9 | 3.45 (3.69) | 0.34 | 1.43 |
  | list 0: header, actions, count | 16 | 3.48 (3.58) | 0.33 | 1.35 |
  | list 1: four skeleton rows | 32 | 8.25 (8.47) | 0.58 | 1.36 |

  The parts add up to 28.1 ms for the heavy shell against 23.4 in one go (+20%: a fixed cost per
  composition of about 0.8 ms). **The largest section, with its batch, is 6.1 ms (heavy) and 9.1 ms
  (4 list rows): 70 ms and 105 ms on the A12**, plus the main composition's step that adds each
  section's container (1.3 ms, ~15 ms, once per section in the measurement; less if the skeleton adds
  the containers in one step). It is the only option that bounds the apply. **Promising: this is the
  one to build.**
- **(d) Anything else found.**
  - **Fewer, deeper pauses do not help** (rows above); **a time-based callback is the same as the
    count** (the callback only ever answers true or false per scope).
  - **The shell is data-independent**, so its batch could be recorded once (build time or first
    run) and the guest composition rebuilt without recording... The bind needs the guest's nodes, so
    this is the "seed frame" backlog item, not a slicing option. Not measured.
  - **Composing the shell in the main composition while idle** (not a sub-composition) has the same
    cost; the sub-composition is for isolation (I12-I14), not speed.

## What each costs to productize

| Item | Gain (Mac, vs sample shell) | Cost (agent-days) | Modules | Published API |
|---|---|---|---|---|
| Sections as sub-compositions (decision (ii)), per kind, ≤ 70 ms A12 | heavy 245 → ~70 per call; list 320 → ~105 per 4 rows (3 rows ≈ 80) | 5-6: the section API in keliver-nav (a `section` entry per block, a skeleton that adds containers in one step, the per-section apply and ack), host tests, B1's test bench | keliver-nav, keliver-compose-gatea-composeui (b1Guest → product), guest runtime | yes (new nav API) |
| Generator: node-direct, non-restartable public stubs (`fast`) | 0-10% (simple -9, list -10, heavy ~0), on every composition, not only shells | 3-4: generator, regenerate gate-A and core, apiCheck dumps, the host protocol tests (batch unchanged, hash-checked) | keliver-compose-generator, -gatea-compose, -core-compose | no (signatures unchanged; apiCheck dump text may change) |
| Direct modifier encoder | 14-27% (the stand-in's range) | 4-5 (GUEST_PROFILE.md's earlier estimate; a design, not the cache) | keliver-compose-gatea-compose, protocol-guest | no |
| Shape guidance (size, flat, viewport-sized skeleton rows) | simple 12%, list 16% (+ 30% from 11 rows) | 1: a doc section and a lint note; the viewport rows from NF3's report | docs, app code | no |
| Skip defaults on first set | 2-4% time, -45% bytes | 4-5, with a host default-equality check per property | protocol-guest, host | wire-visible |
| A12 confirmation of the sectioned shells | | 1 (README "A12 follow-up (c)"; start from `B1Variants.kt`'s `part<N>`) | sample kit | no |

## Recommendation: the limit B1 could adopt

Per call, on the A12, p90, **estimates (Mac × 11.5)** until the phone run:

- **Simple kind: one go, limit 75 ms** (sample shell 64-70 ms measured; ~53 ms with the shape guidance
  and `fast`, ~47 ms with a modifier encoder). 100 ms stays comfortable without the library work; 75
  needs the shell to follow the guidance.
- **Heavy kind: sections of at most about 20 widgets, limit 75 ms** (sections of 19 widgets estimate at
  70 ms; the other trims bring that to about 60). One go is 245-283 ms, so it must be sectioned.
- **List kind: skeleton rows sized to the viewport (11, not 16), in sections of 3 rows, limit 90 ms**
  (4 rows estimate at 105 ms; 3 at about 80). One go with 11 rows
  and the cheaper trims is 154-179 ms, so it must be sectioned too.
- Keep **100 ms as the written limit** if the library work is not done: heavy sections of 20 widgets
  and list sections of 3 rows still pass on the estimate.
- **A kind whose sections cannot be cut under the limit** is not prepared (the owner's rule, unchanged).

What the spike does **not** change: decision (iii) (the touch-down pause), the per-call limit being a
tap delay, not a total (a sectioned heavy shell takes 5-6 idle frames and costs 20% more in total).

## What is left (agent-days)

- The sectioned shells on the A12 (README "A12 follow-up (c)", with a `part` loop in `B1Kit`): 1.
- Productizing sections (decision (ii)): 5-6. Generator `fast`: 3-4. Direct modifier encoder: 4-5.
- Not run: iOS; `heavy=2` (varied structure); a tap arriving during a section; the serializer-lookup
  patch on shells; `@NonRestartableComposable` helpers in the app's own layout.

## How to rerun

```
# the baseline and a variant, in one run (case = <shell>@v-<trim>-…; trims: spacer size flat fast skipdef rows<N> blocks chunk<N> part<N>)
./gradlew -Pkeliver.guestProfile :keliver-compose-gatea-profile:profileQuickJs \
  "-PprofileArgs=b1=1,b1mode=kotlinx,shells=heavy+heavy@v+heavy@v-fast,budgets=16+1000000,warmup=3,iterations=20,label=speed" -PprofileOut=<dir>
# b1mode=none|direct|modcache: the recording bounds. "QJS B1 shape" lines print the batch hash and counts.
# the CPU profile of one shell (Node, jitless), then its summary
./gradlew -Pkeliver.guestProfile :keliver-compose-gatea-profile:jsNodeProductionRun -PprofileJitless \
  "-PprofileArgs=b1shell=heavy,iterations=300,warmup=5" -PprofileCpu -PprofileOut=<dir>
./gradlew -Pkeliver.guestProfile :keliver-compose-gatea-profile:profileSummary -PcpuProfile=<file.cpuprofile>
```

Code: `keliver-compose-gatea-profile/src/jsMain/.../B1Variants.kt` (the variants), `B1Slices.kt`,
`GuestProfileMain.kt` (`b1shell`, the variant hook), `QuickJsProfile.kt` (`b1mode`, the shape and
slice lines).
