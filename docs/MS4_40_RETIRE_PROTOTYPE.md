# MS4-40: retiring the gatea prototype (design note)

Status: a note, 2026-12-22, written against `origin/main` after #517/#518 (B0, MS4-30 remainder).
**Decisions, 2026-12-23:** the owner said yes to Q1 with option (b) (B1's guest and host halves go to the
bench module). The maintainer takes this note's recommendations for Q2, Q3 and Q5 to Q7. Q4's tag
(`gatea-final`) is NOT made: S5's PR records the last commit that has the prototype instead.
**S1 done** (PR "The Zipline fork moves out of the prototype"): the directory is now top-level
`zipline-fork/` (so the patch set is `zipline-fork/zipline-fork/`, the QuickJS engine tools and
`bigint-ops.js` beside it); the release procedure is unchanged.

**S2 and S3 done** (PR "MS4-40 S2 and S3"). `sample/` builds (2026-12-24: the three guests' Kotlin/JS compile,
`:host-android:assembleBenchmark`, the host's debug unit tests). Left for S3's gate, none of it run: the emulator has
not opened R1/A6's routes, and `keliver-nf5-a6-ios-sim.sh` and `keliver-gateb-ios-sim.sh` have not run (the two modules they
build compile). `sample-guest` and `sample-ios` keep their `gatea` names for S5 to rename.

**S5 done** (PR "The prototype groups are deleted (MS4-40 S5)"): the seven `keliver-compose-gatea-*` modules,
`gatea.json`, `gatea.lock.json` and `lazy-window-10.patch` are deleted, and the two sample modules are now
`keliver-compose-gateb-sample-guest` and `-sample-ios`. The last commit with the prototype is `12ca21974`
(no `gatea-final` tag); documents that name a `gatea` module or file refer to that tree. One difference from
the S5 row below: `sample/`'s `-PkeliverComposePrototype` switch stays. The rest of this note is as written
before the work.

No code in this note. [`MS4_PLAN.md`](MS4_PLAN.md) holds the row (MS4-40, 3 agent-days, L2); this note says what is
in the prototype today, where each piece goes, in what order, what each step takes out of CI, the
risks, and what the owner must decide. Numbers marked *(counted)* were counted in this checkout;
nothing here was measured on CI.

Why now: the prototype was kept "for NF5's measurements" (MS4-01). It has since grown a second job:
NF5's B1 spike (`b1Guest`, 8 `b1` test files, the slice profile) lives in it, and the B1 follow-ups
(bind cost across 7 compositions, list-kind sections, the iOS ratio arm, the A12 kit) are still
editing it. MS4-08 waits for it to be gone (review-314b, Low 6), and C2 ("no `gatea` in any dump") and
C14 ("not on the retired prototype") assume it is.

## 1. Inventory

`gatea` is one generated group (`keliver-compose-generator/gatea.json`, lock `gatea.lock.json` at level 5: 29
widgets, 36 modifiers, 15 factories) plus everything that grew around it.

| Piece | What it holds | Who depends on it | In CI's graph? |
|---|---|---|---|
| `keliver-compose-gatea-{schema,widget,modifiers,compose,protocol-guest,protocol-host}` (6 modules, generated) | The prototype's schema and its generated guest stubs, wire and host protocol. 3 hand files: `extras/Press.kt`, `Shimmer.kt`, `LazyDsl.kt` | `gatea-composeui` and everything below; `keliver-treehouse-host` (`implementation keliverComposeGateaProtocolHost`; its tests `FrameFoldHarness`/`GateaFoldTest`/`FrameRecorderGeneratedRulesTest`/`GeneratedFrameRulesGuardTest` read `KeliverComposeGateAFrameRules`; `HostBaselineProfileTest` names `gatea.composeui.GeneratedKt`) | Yes, always. JVM, Android, JS, wasm and iOS klibs compile |
| `keliver-compose-gatea-composeui` (~65 `.kt` files *(counted)*) | `commonMain`: the generated host renderers plus the NF1 host pieces (`LazyRuntime`, `Retained`, `Press`; copied to `core-composeui` by MS4-01/02). `sameSourceTest`: 6 guest/native sample pairs, `SameSourceTest`, `LazyScrollTest`, `HindiCorpusTest`. `jvmTest`: NF1/NF5 tests (`RetainedHostBackTest`, `OneStatePerWidgetTest`, `PressHostTest`, `HostCompatibilityTest`, `CachedFrame*`, `FrameHooksTest`, `FrameReplayImageTest`, `ReplaySnapTest`), 2 benchmarks (`CachedFrameReplayBenchmark`, `RetainedBackFrameBenchmark`), and `jvmTest/b1/` (host half of B1: `B1Host`, `B1Fixture`, `B1Guest`, 5 test classes). `src/b1Guest`: B1's guest half (`B1Nav`, `EntryComposition`, `Sections`, `Wire`), compiled into `jvmTest` and, by `srcDir`, into the profile and `sample/threeway-guest` | `gatea-sample-guest` and `gatea-sample-ios` (srcDir onto its `sameSourceTest/.../samples/{guest,native}`); `portal-ingest` tests (the `SampleCard.kt` sample; `gatea.editor.json` is in `gatea-schema`); `core-composeui`'s `SameSourceFilesTest` (reads `gatea-sample-guest`'s `GateBSamples.kt`, "MS4-40 moves it") | Yes: `jvmTest` at `ci.yml:301-302`, iOS simulator test at `:717`, K/N link at `kn-cache.yml:144` |
| `keliver-compose-gatea-profile` (`-Pkeliver.guestProfile`) | The guest profile: `GuestProfileMain`, `Nf5Stack`, `B1Slices`, `B1Variants`, `PreparedStack`, `PerFrameProbeProfile`, `ReadLogRows`, `QuickJsProfile` (JVM), `CpuProfileSummary`; `experiments/`. **Also the Zipline fork's home: `engine/` (`zipline-fork/` with `apply.sh`, patches, `checks_test.py`, `check-release.py`, `publish-checks.py`; the QuickJS engine builds; `bigint-ops.js`; device tools)** | `docs/nf5-b1/*.sh`, `docs/GUEST_PROFILE.md`; **`zipline-fork.yml` (path filters `:57-58`, `:144`, `:186`), `scripts/zipline-fork.sh`, `scripts/engine-android.sh`, `libs.versions.toml:22`'s comment, the fork's README ("Publishing the fork")** | Property-gated: not in CI's graph; the fork workflow reads its files by path |
| `keliver-compose-gatea-sample-guest`, `-sample-ios` (`-Pkeliver.gatebIos`) | Gate B part c's signed guest bundle and Kotlin-only iOS simulator app, built from `gatea-composeui`'s sample dirs | `scripts/keliver-gateb-ios-sim.sh`, `keliver-gateb-ios-device.sh`, `keliver-nf5-a6-ios-sim.sh` (A6's iOS arm); `core-composeui`'s `SameSourceFilesTest` | Property-gated |
| `sample/` (its own Gradle build; **it gets the gatea artifacts from Maven local, published with `-PkeliverComposePrototype`**, as `dev.keliver:keliver-compose-gatea-*:<keliverVersion>`) | `threeway-guest` (B1 kit via `srcDir b1Guest`: `B1Kit.kt`; `RetainedStack`, `RevealStack`, `Main`), `gateb-guest`, `shared`, `benchmarks` (`src/gateb`), `host-android` routes (plus `B1ShellsKit.kt` and `B1Shells.kt`'s kit side) `threeway/` and `gateb/` (A6, R1, host back) with `A6KeysTest`; **`host-android` takes `keliver-material-composeui`, which is `sample/`'s only link to legacy** (`build.gradle.kts:165-169`) | `docs/nf5-r1`, `nf5-a6`, `nf5-b1` run sheets | A separate build; its own CI legs |
| `keliver-compose-generator` | The `gatea` group's task block (`build.gradle:78,165-173`), `gatea.json`, `gatea.lock.json`; **5 test files name gatea as the rich fixture** (`GeneratorTest`, `PerGroupTest`, `ValuesTest`, `FrameRuleEmitterTest`, `ComposeApiTest`; resource `gate-a.lock.json`); `Emit.kt`, `ComposeApiEmit.kt`, `Main.kt` mention it | `checkComposeApi`, `generator:test` (both in `linux-build`) | Yes |
| `portal-ingest` | `ComposeCatalog.PROTOTYPE_GROUP = "gatea"`; the ED0 tests read `gatea.editor.json` (`ComposeFixtures.gateAJson`) and the `SampleCard.kt` sample by path (`build.gradle:139-168`) | the editor's catalog tests (`ComposeIngestTest`, `ComposeWriteBackTest`, `AppComponentIntPropWriteBackTest`, group tests) | Yes |
| Docs/scripts | `scripts/keliver-api-diff.sh` counts `gatea` in dumps (**keep: it is C2's guard**); size harness comments; `CHANGELOG.md` | — | — |

CI cost, as far as it can be read without a log: the always-on graph compiles 7 gatea modules on
every target (JVM, Android, JS, wasm for composeui, iOS klibs), runs 2 JVM test tasks (the 8
same-source, 12 lazy-scroll and 58 B1 host tests (7 + 6 + 23 + 15 + 7, since #519) among them, plus the same-source corpus), runs 1 iOS
simulator test link (the largest single item: MS4_PLAN puts the whole iOS test link at 11–14.7 min,
mostly cold K/N caches), runs `checkComposeApi` and the generator's 24 tests against it, and keeps
`kn-cache.yml` linking it. **No per-module time is measured.** S5 records the before/after wall time
of `linux-build` and `build` from one pair of runs, so MS4_PLAN's row "Compile and link time" can say
what it saved.

## 2. Where each piece goes

| Piece | Destination | Why |
|---|---|---|
| gatea generated chain (6 modules) and `gatea.json` / `gatea.lock.json` | **Deleted** (S5) | The product groups (`core`, `coil`, …) generate the same classes; the lock was never published, so no device holds its tags (MS4_PLAN, "the prototype's lock may be reset") |
| `gatea-composeui` `commonMain` | **Deleted**; `core-composeui` already has the NF1 pieces (MS4-01/02) | Fixes go to the product copy only |
| Same-source samples, `SameSourceTest`, `LazyScrollTest`, `HindiCorpusTest` | **Already in `core-composeui`** (MS4-01/05; check by test name, S2). `portal-ingest` points at `core-composeui`'s existing `SampleCard.kt` (which `portal-compose-render` already reads), no new fixture; the 6 sample pairs the product copy lacks move into `core-composeui`'s `sameSourceTest` | One corpus, on the product group, JVM and iOS |
| NF1/NF5 host tests (`RetainedHostBackTest`, `OneStatePerWidgetTest`, `PressHostTest`, `CachedFrame*`, `FrameHooksTest`, `FrameReplayImageTest`, `ReplaySnapTest`, `HostCompatibilityTest`) | **`core-composeui` / `keliver-treehouse-host` tests**, where a copy exists keep the product copy and delete the prototype's; port the rest | C14 re-runs A-7's checks and (A)'s host tests on the product groups |
| `CachedFrameReplayBenchmark`, `RetainedBackFrameBenchmark` | **The bench module** (below) | NF5's measurement code, not product tests |
| `jvmTest/b1/` (B1 host half: `B1Host`, `B1Fixture`, `B1Guest`, the test classes: 58 tests since #519, the I12–I14 suite, both recomposer orders forced) | **Not `core-composeui`.** `B1Host` and `B1SubcompositionTest` import `ComposeUiKeliverMaterialWidgetFactory` and the legacy layout/lazylayout factories, which they get from `gatea-composeui/build.gradle:21` (`api projects.keliverMaterialComposeui`); porting them would put legacy into a product module's tests, against Q17 and MS4-53. **Where they go agrees with B2's design (`docs/nf5-b2/DESIGN.md` §6–§7, PR #527):** `B1Host` is **replaced by B0's real container** (`core-composeui` `Retained.kt`, `RetainedEntryStatesTest`; the reveal states stay a test double until B4), and the 58 tests go to B2's section 7 table (S2 to S6) on the real container, in `keliver-nav`'s tests. Until then they stay with the spike: under option (a) of open question 1, in gatea (unchanged) until B2's S2; under option (b), in the **bench module's** `jvmTest`, with `B1Host` and `B1SubcompositionTest` retargeted from the legacy factories to the core group's (part of the ~1 day) | They are the regression suite B4's production reveal must pass (I12, I13, I14); do not delete them before B2's section 7 has replaced them |
| `b1Guest` (`B1Nav`, `EntryComposition`, `Sections`, `Wire`) | **Option (b): the bench module (`src/b1Guest`, retargeted to the core group), unchanged in behaviour. B2: `keliver-nav`** (`EntryComposition`, sections, the epoch wire; B2 §6's table) with `B1Nav` deleted when B2's own tests replace it | B1Nav is "a stand-in for keliver-nav's (B)" (nf5-b1/README). B2 is 13 agent-days by its own re-plan (its Q11), serial, and starts after the plan's MS4-40 day (open question 1) |
| `gatea-profile` sources | **A bench module, `keliver-compose-bench`** (rename; same `-Pkeliver.guestProfile` gate, never published), on `core-compose` and `core-protocol-guest/host` | The guest profile and R1's/B1's slices run unchanged on the product groups, which is what MS4-40's gate asks |
| `keliver-compose-gatea-profile-ios` (NF5 B1's iOS ratio arm, #530; `B1Ratio.kt`, a Kotlin/Native executable, same `-Pkeliver.guestProfile` gate) and `scripts/keliver-nf5-b1-ios-sim.sh` | **Moves with the profile module: `keliver-compose-bench-ios`** (rename; its `settings.gradle` include sits beside the profile's). The script's names change in the same PR: `:keliver-compose-gatea-profile:compileProductionExecutableKotlinJsZipline`, `:keliver-compose-gatea-profile:profileQuickJs`, `:keliver-compose-gatea-profile-ios:linkB1RatioReleaseExecutableIosSimulatorArm64`, and the `keliver-compose-gatea-profile/build/zipline` and `keliver-compose-gatea-profile-ios/build/bin/iosSimulatorArm64` paths (the `GRADLE`/`BUNDLE`/`KEXE` lines); the iPhone wrapper (nf5-b1/README, "The iOS simulator ratio") is born under the new name | It ports the profile harness's `b1Runs` loops, so it reads the same guest and has to follow the guest's module |
| `gatea-profile/engine/` (the Zipline fork) | **A top-level directory, e.g. `zipline-fork/`**, with every path reference updated in one PR (S1) | It is not a prototype. A delete of the profile directory would take the fork's release tooling with it |
| `sample-guest`, `sample-ios`, the three gateb/nf5 scripts | **Rebased on the product groups, kept** (they are A6's iOS arm and Gate B part c); `sample-ios` may merge into `keliver-compose-size-ios`'s pattern if the script count shrinks (not required) | `core-composeui` already carries the same-source iOS test, so the prototype's iOS link in CI can go before the arms do |
| `sample/` (`threeway-guest`, `gateb-guest`, `host-android` routes) | **Repointed** from `keliver-compose-gatea-*` to the core group's artifacts; `keliver-material-composeui` dropped | MS4-40's row: `sample/`'s only link to legacy |
| Generator tests naming gatea; `gate-a.lock.json` | **Repointed to a test-only fixture config** (not a product group), or to `core` where the test is about core; the fixture lock renamed | C2 is about dumps, not test resources, but a `gatea` word left in `main` is the next reader's question |
| `portal-ingest` ED0 fixtures, `PROTOTYPE_GROUP` | `core.editor.json` as the fixture, `PROTOTYPE_GROUP` and its tests removed | `ComposeCatalogGroupsTest` already lists `core`, `coil` beside `gatea` |
| `keliver-treehouse-host` frame-rules tests | `gateaRecordingRules()` becomes `coreRecordingRules()` on `KeliverComposeCoreFrameRules` (or the union of the product groups); `GateaFoldTest` renamed | The 19 lists are the same category defaults (MS4-36) |

## 3. Order

MS4_PLAN today: MS4-40 on days 37.5–40.5, after B1 (day 15) and A6 (day 36), before B5; MS4-08
starts after it. The planner's note (2026-12-22) reads that as "MS4-40 and MS4-08 wait for B2 to take
the spike out of gatea". B2's design asks the same thing as its **Q9** (`docs/nf5-b2/DESIGN.md` §6,
PR #527): (a) after B2's S2, no throwaway; (b) before B2's S1, a ~1-day retarget of the spike to the
core schema, so MS4-40 runs on its plan day (37.5–40.5, before B2's 39–45 start); (c) never.
**Option (b) costs about 1 day of retargeting that B2's S1 and S2 then replace** (B2 §6: `B1Nav`,
`Sections`, `Wire`, `B1Host` and the 58 tests all die or move into `keliver-nav`); that day is
the throwaway, and it is inside S2 below, not extra. Two options for the owner (open question 1):
**wait for B2's S2** (nothing thrown away; gatea and its iOS link stay in CI until about B2's week 2,
B2 being 19.5 agent-days under its scope (a) and 12 under (b), `docs/nf5-b2/DESIGN.md` §10.2 "Scope") or **pay ~1 day and run on the plan day**. With (b) the move of
B1's code is a repoint (S2), not a promotion; B2 later lifts the part it keeps out of the bench. So:

1. **Freeze**: the B1 follow-ups in flight (the bind-cost measurement, list-kind sections, the A12
   kit, the iOS ratio arm) all touch `b1Guest`, `B1Slices` and `QuickJsProfile.kt`. S2 lands when
   those PRs have merged or been told to rebase onto it; a branch that edits `gatea-profile` after S2
   gets a rename conflict, which `git` resolves with its rename detection if S2 is one `git mv` commit.
2. **S1 → S2 → S3 → S4 → S5**, each its own PR, S1 free of the others.
3. **B2** (`keliver-nav`) starts on the bench's `b1Guest`. B3 and B4 queue behind B2 as planned.
4. **MS4-08** starts after S4 and S5's generator half (no `gatea` group is generated). It does not
   need B2.
5. **The next A12 session re-baselines `x=retainhost`** (MS4-40's gate): S2 and S3 must have merged
   before it, and NF5's B5 compares within that session.

What each step takes out of CI:

| Step | Takes out of CI |
|---|---|
| S1 (fork out of the profile) | Nothing; the fork's workflow paths change (a `zipline-fork.yml` path-filter edit) |
| S2 (bench and B1 move) | Nothing. The jvmTest count in `gatea-composeui` drops by what moves; `core-composeui:jvmTest` grows by the same, except `OneStatePerWidgetTest` and `PressHostTest`, deleted because core's same-source tests already had them. The bench is property-gated, so a step of its own (`-Pkeliver.guestProfile :keliver-compose-bench:jvmTest`) keeps the 58 `b1` tests and the two benchmarks in the Linux build (about 2–3 minutes, an estimate). `RetainedRevealTest` (10) stays in gatea and goes with it in S5: it tests the prototype's `revealOnClick`/`measurePrepared` policy, which core does not have |
| S3 (samples, scripts, `sample/`) | **The iOS simulator test of `gatea-composeui` (`ci.yml:717`) and its K/N link in `kn-cache.yml:144`**: `core-composeui`'s iOS test already runs the product's same-source corpus. This is the largest saving and it comes before the deletion |
| S4 (fixtures) | Nothing; unblocks the deletion and MS4-08 |
| S5 (delete) | The 7 modules from the full graph on every target; `gatea-compose:jvmTest`, `gatea-composeui:jvmTest` (`ci.yml:301-302`); the generator's gatea group in `checkComposeApi` and its tests; wasm/JS/Android compile of the group; the `-PkeliverComposePrototype` publish switch; a `gatea` line in `settings.gradle` (`:83-89`, `:135-136`, `:141`) |

### The 58 spike tests and their ports (2026-12-23)

The bench step stays until `keliver-nav`'s tests replace these. "Port" is a product test of the same rule, matched by
name, not a line-by-line comparison; "none" means no product test was found. B2's sections (S2 of B2) are not in
`keliver-nav`, so most of the guest half of the section tests has none: port the ten section tests with B2's sections,
and keep the bench step until then. The two pausable tests need no port (`keliver-nav` does not use
`PausableComposition`). `onOneClock…` (two compositions on one frame clock share a batch) is not ported: the product
does not rely on a shared batch, the host shows a bound entry only when both halves agree, in either order. In the
port column, `Host:` is a `core-composeui` test and the others are `keliver-nav`'s.

| Spike test | Port |
|---|---|
| **`B1EntryLifecycleTest` (7)** | |
| `aKeyedEffectStartsAtTheBindAndStopsAtThePark` | `KindEntryLifecycleTest.aPreparedSimpleKindRunsNoEffectBeforeTheBind`, `aParkedSimpleKindRunsNothingUntilTheNextBind` |
| `anEffectThatOutlivesTheVisitIsCaughtByTheParkCheck` | `ParkCheckTest.anUndispatchedFlowCollectorFromTheVisitDisposesTheEntry` |
| `preparedEntriesRecomposeOnlyWhenTheyReadWhatChanges` | `KindEntryLifecycleTest.aPreparedEntryRecomposesOnlyWhenItReadsWhatChanged` |
| `aCancelForAnUnknownTokenOnlyAcks` | `RevealEngineTest.aCancelForATokenThisGuestNeverSawChangesNothingAndStillAcks` |
| `aCancelAfterTheGuestWentBackItselfOnlyAcks` | `RevealEngineTest.aCancelAfterAGuestSideBackAlreadyPoppedTheDetailChangesNothingAndAcks` |
| `aCancelAfterAnOtherKindPushPopsIt` | `RevealEngineTest.aCancelAfterAnOtherKindPushPopsItAndAcksOnlyTheRevealedEntry` |
| `aCancelAfterTheBindParksTheEntry` | `RevealEngineTest.aCancelAfterABindRestoresTheRecordedStackAndAcksOnceWithTheParkedEpoch` |
| **`B1EpochRuleTest` (6)** | |
| `theMainPathOnOneClockRevealsInTheTapsFrameAndGoesLiveWithTheBind` | Host: `KindEntryEpochTest.onOneFrameOfBothTheBindShowsAtOnce`, `RevealClickTest.aTapShowsTheShellInItsOwnFrameThenTheBoundDetailThenGoesLive` |
| `stateFirstTheShellStaysInertUntilTheContentsFrame` | Host: `RevealDrawTest.stateFirstTheShellStaysInertUntilTheContentLandsThenTheDetailIsLiveInThatFrame` |
| `contentFirstTheBoundContentIsInertUntilTheStatesFrame` | Host: `KindEntryEpochTest.contentFirstTheBoundContentIsInertUntilTheStatesFrame` |
| `theParkCoalescedWhileATapComesTakesTheNonRevealingPathAndNeverShowsTheLastItem` | Host: `RetainedEntryStatesTest.aStateIsNeverShownWithAnEarlierContent_theCoalescedParkNeverDrawsTheLastItem` |
| `withoutTheComposedParkRuleACoalescedRebindShowsTheLastItemsData` | `KindEntryLifecycleTest.withoutTheComposedParkRuleACoalescedRebindShowsTheLastVisit` |
| `theNonRevealingPathStateBeforeContentKeepsTheListUntilTheContent` | Host: `RetainedEntryStatesTest.stateFirstThenContent_theEntryIsPendingUntilItsContentArrives` |
| **`B1RevealProtocolTest` (23)** | |
| `aGuestThatNeverAnswersShowsTheIndicatorAt700AndTheListAt1000` | Host: `RevealStateMachineTest.aGuestThatNeverAnswersShowsTheIndicatorAt700TheListAt1000AndCancelsAtOnce` |
| `aBindWhoseContentNeverArrivesEndsAtTheLimitInCancelled` | Host: same name, `RevealStateMachineTest` |
| `anAnswerInsideTheIndicatorsWindowIsHandled` | Host: same name, `RevealStateMachineTest` |
| `stoppedAt200AndStarted10sLaterTheRevealResumes` | Host: `RevealDrawTest.stopAndStartPauseBothLimitsThroughTheHostsLifecycleOwner` |
| `aGuestStalled2sWithBackAt20And300` | Host: `RevealStateMachineTest.aStalledGuestWithBackAt20And300HoldsOneBackAndReleasesItAtCancelLimit` |
| `aGuestThatNeverAcksKeepsTheListAndLaterBacksReachIt` | Host: `RevealBackTest.aBackAfterTheLimitReachesTheGuestAtOnceAndIsNotHeld`, `RevealStateMachineTest.aGuestThatNeverAcksLeavesCancelledForever` |
| `aClickThatDoesNotNavigateDeclinesWithTheListInTheDeclinesFrame` | Host: `RevealDrawTest.aDeclineOfNoNavigationShowsTheListInTheFrameItIsApplied` |
| `aClickThatOpensALoginShowsItInTheFrameAfterTheDeclineWithNoListBetween` | Host: `RevealClickTest.aRowWhoseClickOpensAnotherScreenIsDeclinedAndTheListNeverShowsBetween` |
| `otherKindThenBackBeforeTheLoginIsEffective` | `RevealEngineTest.aCancelAfterAnOtherKindPushPopsItAndAcksOnlyTheRevealedEntry` (guest half) |
| `backAt0And20And80And200Ms` | Host: `RevealBackTest.backAt0_20_80And200MsShowsTheListInTheNextFrameAndSendsOneCancel` |
| `theAckFirstWithTheParkedContentABatchLater` | Host: `RevealStateMachineTest.cancelledEndsOnlyWhenTheAckAndEveryListedEntryHasReachedItsEAck` |
| `twoBacksWithin100MsWithTheGuestBusy` | Host: `RevealBackProtocolTest.twoBacksWithin100MsTheSecondIsHeldAndGoesOnceToTheGuestsCallbackAfterTheAck` |
| `backThenARetapWithin50MsTakesTheNonRevealingPath` | Host: `RevealStateMachineTest.backThenARetapIsSkippedAsOutstandingUntilCancelledHasEnded`; `RevealEngineTest.backThenARetapWithNoFrameBetweenComposesItem8FreshAndDisposesTheRevealedEntry` |
| `aTwoFingerTapRevealsOnce` | Host: `RevealClickTest.twoFingersOnTwoRowsOfOneKindRevealOneAndTheOthersClickNeverReachesTheGuest` |
| `nonClicksDoNotReveal` | Host: `RevealClickTest.aSwipeOnARowOfALazyColumnScrollsAndRevealsNothing`, `aPressThatLeavesTheRowAndLiftsOutsideIsNotAClick`, `aDisabledRowSendsNothing` |
| `tapsOnTheShellReachNothingAndShowTheIndicator` | Host: `RevealDrawTest.tapsScrollsAndLongPressesOnTheShellReachNoHandlerAndTheLiveEntryTakesInputAgain`, `aPressOnTheShellShowsTheIndicatorAtOnce` |
| `aBindRefreshesAClickLambdaWhoseOnlyChangeIsWhatItCaptured` | Host: `RevealClickTest.aClickInsideTheDetailAfterTheBindRunsTheLambdaThatCapturedTheBoundRoute` |
| `anUnrelatedBatchBetweenTheClickAndTheAnswerChangesNothing` | Host: same name, `RevealStateMachineTest` |
| `theRevealedEntryRemovedThenABindOfAnotherEntryOfTheKind` | Host: `RevealStateMachineTest.theRevealedEntryRemovedKeepsTheTokenOutstandingUntilAnAnswerOrBack`, `aBindOfAnotherEntryOfTheKindIsTreatedExactlyAsOtherKind` (the two halves, separately) |
| `aTapDuringASliceComposesFresh` | `KindEntryLifecycleTest.aTapDuringThePreparationDropsItAndComposesTheRouteInline` |
| `theGuestKilledAt50Ms` | Host: `RevealBackProtocolTest.theGuestKilledAt50MsLeavesNoShellNoHeldBackAndNoCallback` |
| `theCodeSwappedAt50MsAndBetweenTheClickAndTheNextComposition` | Host: `RevealBackProtocolTest.aCodeSwapBetweenTheClickAndTheFirstCompositionLeavesNoCallbackAndTheNextBackIsOrdinary`, `RevealStateMachineTest.aCodeSwapResetsTheStateAndRemovesTheBackCallbackInThatCall` |
| `activityRecreationInEachStateKeepsBackTheHosts` | Host: `RevealBackTest.aRecreationInEachStateLeavesTheOldContainerNothingAndTheNewOneNoReveal` |
| **`B1SectionsTest` (15, run for 5 shapes)** | |
| `preparedInCallsTheChromeThenEachSectionAndNothingStartsOrShows` | none |
| `eachFrameClockDrivesOnlyItsOwnComposition` | none |
| `i4bBindingFillsEverySectionInPlaceInEveryOrderAndTheFixedLabelsKeepTheirNodes` | none |
| `i14TheEntrysStateTakesEffectOnlyWhenAllRecomposersHaveSentAndALaggardKeepsItPending` | Host: `RetainedEntrySectionsTest.aBindIsEffectiveOnlyWhenTheMainDeclarationTheChromeAndEverySectionAgreeInEveryOrder` (host half) |
| `i14ASectionLaggingAnEpochKeepsTheEntryPendingThroughManyHostFramesAndOtherBatches` | Host: `RetainedEntrySectionsTest.aSectionLaggingAnEpochKeepsTheEntryPendingThroughManyFramesAndOtherBatches` |
| `i14TheNonRevealingPathKeepsTheListUntilAllHaveSent` | Host: `RetainedEntrySectionsTest.theNonRevealingPathKeepsTheListDrawnUntilAllFourHaveSent` |
| `i13ATapBetweenTheSectionsDropsTheEntryAndTheLastSectionIsNeverComposed` | none |
| `i12ACancelBetweenTheSectionsDiscardsTheEntryAndTheLaterSectionsAreNeverComposed` | none |
| `i12ThePreparationContinuesAfterAnUnrelatedCancelAndThenIsRevealable` | none |
| `i12ACancelWhileASectionLagsTheBoundEpochKeepsTheListAndHoldsCancelledUntilEverySectionCaughtUp` | none |
| `i6EffectsAreHeldPerSectionUntilTheRevealAndReleasedTogetherInEveryOrder` | none |
| `findingAKeyedEffectRelaunchedHeldAtThePark` | `ParkCheckTest.aRouteKeyedEffectRelaunchedAtTheParkDoesNotCount` (one composition only) |
| `aLateSectionNeverComposesAndTheBoundEntryStaysPendingUnderTheList` | Host: `RetainedEntrySectionsTest.aSectionNotYetComposedHoldsTheEntryPendingAndASectionAtEpochZeroNeverMatches` (host half) |
| `aSectionLambdaCapturingTheChromesIdClaimsTheNewEpochWithOldData` | none |
| `i6AnEffectThatOutlivesTheVisitInOneSectionDisposesTheEntryOnlyOnceEveryCompositionComposedThePark` | none |
| **`B1SubcompositionTest` (7)** | |
| `pausableCompositionIsPublicApiAndPausesAtEveryRestartableCall` | not needed (`keliver-nav` does not use `PausableComposition`) |
| `nothingIsAppliedUntilTheLastSlice` | not needed (same) |
| `heldEffectsDoNotStartUntilReleasedAndSynchronousEffectsDo` | `HeldDispatcherTest.aNewDispatcherHoldsEveryTask`, `KindEffectsTest.produceStateCollectAsStateSnapshotFlowAndARememberedScopeLaunchWaitForTheBind` (both halves: `DisposableEffect` and `SideEffect` run at prepare time) |
| `aGuestLazyListInAHeldEntryNeedsNoEffect` | Host: `KindEntryEpochTest.aGuestLazyListInAHeldEntryComposesItsFirstWindowWithoutAnEffect` |
| `compositionLocalsReachTheSubCompositionAndFollowTheMain` | `KindEntryLifecycleTest.aCompositionLocalThatChangesReachesAPreparedEntry` |
| `oneApplierTwoRecomposersEachOrderForced` | Host: `KindEntryEpochTest.stateFirstTheListStaysUntilTheContentsFrame`, `contentFirstTheBoundContentIsInertUntilTheStatesFrame` |
| `onOneClockTheSubCompositionsFrameAndTheMainsShareABatch` | not ported (above) |

## 4. Slices and costs

Agent-days, Sonnet writes (the maintainer decides on the rows marked "owner"). The total is the
row's 3, plus 0.25 for the freeze and tag.

| Slice | What | Cost | Gate |
|---|---|---|---|
| S0 | Freeze list; tag `gatea-final` on the last commit that has the prototype (**owner's go-ahead needed**, open question 4); record in the PR which follow-ups were told to rebase | 0.25 | none |
| S1 | `git mv keliver-compose-gatea-profile/engine <new place>`; update `zipline-fork.yml` (paths `:57-58`, `:144`, `:186`; its header), `scripts/zipline-fork.sh`, `scripts/engine-android.sh`, `libs.versions.toml:22`, the README's paths, `checks_test.py` and the publish-check scripts' relative paths, **and also**: `CLAUDE.md` (the Zipline fork release paragraph), `docs/DELIVERY_PLAN.md` (its fork entries), the fork's own `use-fork.init.gradle`, `use-release.init.gradle` and `zipline-build.init.gradle`, and the comment at `keliver-compose-values/src/commonMain/kotlin/dev/keliver/compose/perframe/PerFrameFixtures.kt:26`. These are files the slice edits, not edited by this note. **Maintainer runs** `python3 -I …/checks_test.py` (no python on the agent) and a `zipline-fork.yml` dry dispatch (no publish) | 0.5 | `checks_test.py` green; the workflow's checks pass in a dispatch without `publish` |
| S2 | Rename `gatea-profile` → `keliver-compose-bench` on the core group; `b1Guest` and `jvmTest/b1` follow; benchmarks and the unported NF1/NF5 tests move to `core-composeui`/`treehouse-host`; `docs/nf5-*` run sheets and `docs/GUEST_PROFILE.md` updated | 1.0 | `:keliver-compose-bench:profileQuickJs` and the Node run give the same outputs (the profile run's shape, 3 launches) on a pinned commit; the 58 `b1` tests green in their new home (the bench's `jvmTest`, on the core group's factories, option (b)); this slice carries the ~1 day B2's S1/S2 replace; same-source counts: product ≥ prototype by test name |
| S3 | `sample/` repointed (threeway-guest, gateb-guest, host-android; `keliver-material-composeui` dropped); `sample-guest`/`sample-ios` and the three scripts on the core group; the prototype's iOS test step and its `kn-cache.yml` link removed | 0.5 | `keliver-nf5-a6-ios-sim.sh` and `keliver-gateb-ios-sim.sh` run on the simulator; `sample/` builds and the emulator opens R1/A6's routes; `core-composeui:iosSimulatorArm64Test` stays green |
| S4 | Generator tests, `portal-ingest` fixtures, `treehouse-host` frame-rules tests off gatea | 0.5 | `generator:test`, `portal-ingest:test`, treehouse-host's unit tests; `checkComposeApi` unchanged for the product groups |
| S5 | Delete the modules, `gatea.json`, `gatea.lock.json`, the generator's gatea block, `-PkeliverComposePrototype`, the CI lines, the comments that name it, `settings.gradle` includes; `scripts/keliver-api-diff.sh` and `scripts/keliver-api-diff-selftest.sh` stay (C2's guard and its self-test) | 0.5 | The row's gate: no `gatea` in `settings.gradle`, CI, any dump (`keliver-api-diff.sh`'s section says "None"); full CI; a before/after wall time of both build jobs in the PR body |

Gate for the whole row: the guest profile and the three-way bench's arms (R1's, A6's) build and run
on the emulator with the same outputs, and the next A12 session re-baselines `x=retainhost`.

## 5. Risks

- **The Zipline fork lives inside the module being deleted.** Handled by S1 first. Missing it breaks a
  release workflow that nothing exercises on a pull request except through its path filter.
- **A12 baseline discontinuity.** Moving to the core group changes the generated widgets the profile
  composes (core has fewer/other tags than gatea's 29/36/15 and a different lock level). A number from
  before S2 never compares with one after it (MS4_PLAN's own rule: one commit per before/after pair).
  Record the commit in each result.
- **Core may lack a widget a sample or B1's kit uses** (the 6 sample pairs, the `Retained`/`RetainedEntry`
  extras, `AnimatedVisibility` forms). S2's first commit is a compile of the moved code; anything
  missing is a core-group config change (MS4-06's locks are append-only from level 1) and goes in its
  own PR, not hand-patched.
- **In-flight B1 follow-ups** edit the files S2 renames. Order them; do not run S2 beside them.
- **Frame-rules tests** (`treehouse-host`, 4 files) use the prototype's lists as their only real
  fixture: S4 must keep the "a new list in the generator fails the guard" property.
- **Generator tests** use gatea as the one big config. Repointing to `core` may make them slower or
  fragile to MS4's own additions. A frozen test-only config is safer but is one more file to keep in
  step; pick it in S4 (open question 5).
- **Publishing**: `-PkeliverComposePrototype` publishing mode goes away; confirm nothing in
  `publish-*.yml` passes it (the build file says never).
- **Paths read by tests** (`File("../…")`, the `portal-ingest` system properties): an undeclared test
  input is UP-TO-DATE/FROM-CACHE and passes stale (the 2026-12-06 lesson). S4 declares each as an
  `inputs.file`, as `portal-ingest/build.gradle:166-168` does today.
- **The generator emits `gatea` names** (`ComposeApiEmit.kt`, `Emit.kt`, `Main.kt`, the gradle plugin's
  `KeliverComposeGateA` comment). S5 greps `main` source sets for the word as well as the modules.

## 6. Open questions for the owner

1. **Does MS4-40 wait for NF5's B2? (the same question as B2's Q9; decide them together.)**
   (a) **Wait for B2's S2**: B2's own tests replace the spike's, nothing is thrown away, but gatea and
   its iOS link stay in CI until then, MS4-08 and C2 wait, and the A12 baseline moves later.
   (b) **Pay ~1 day** of retargeting the spike to the core group in a bench module (S2 here) so MS4-40
   runs on its plan day; B2's S1/S2 replace that code. Rec: **(b)** if MS4-08, C2 or the next A12
   session is on the critical path (the plan has them so), else (a). Choosing (b) is a choice to spend
   the day, not a free repoint.
2. **Where does the Zipline fork live?** Rec: top-level `zipline-fork/` (it is a product tool with its own
   release procedure). Alternative: `build-support/zipline-fork`. Either is a path move with the
   workflow's filters, so it changes what a release run reads.
3. **Name and status of the bench module.** Rec: `keliver-compose-bench`, property-gated
   (`-Pkeliver.guestProfile`, kept), never published, no API dump.
4. **Tag the last prototype commit (`gatea-final`) for archaeology?** Rec: yes, a lightweight tag on
   main before S5, no release. A tag is an outward action, so it needs your word.
5. **Generator fixtures**: a frozen test-only config (rec) or `core` for the generator tests.
6. **What to do with the B1 host tests (58).** Rec: keep them with the spike (the bench's `jvmTest`
   under option (b)) until B2's section 7 replaces them on B0's real container in `keliver-nav`'s
   tests; never into `core-composeui` (the legacy factories they import). They are the only
   both-orders test of I12–I14.
7. **MS4-08's start**: after S4 and the generator half of S5 (rec), or after the whole of S5.
8. **Order against the A12 session**: S2 and S3 before the next one (rec), so R1/A6/B-series figures that
   a decision rests on are all from the product groups. If the session comes first, its numbers are on
   the prototype and the next one re-baselines.
