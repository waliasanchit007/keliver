# The Keliver 0.5.0 candidate: the report for the owner's "go" (RELEASING.md, R0)

State 2026-12-29. The candidate is #676's branch: `main` (with #669, the limits for what a guest sends, merged
today), the freeze, and `KELIVER_VERSION` 0.5.0. Nothing is published. **PENDING** marks what has not finished.

## The freeze

| # | Result |
|---|---|
| P1 | 53 places say "before the freeze"; each is done, a rule about the freeze itself, decided against, or ruled by the owner on 2026-12-26 |
| P2, P3 | Ruled: U58's wire is final (2026-12-25); U60's two shape names stay unversioned for good (2026-12-26) |
| P5 | Regenerating changes nothing; all seven locks pass the level check |
| P6 | The rehearsal at `758c49182`: 28 passed, every broken freeze was caught. The generator, the locks and the scripts did not change between it and the freeze |
| F1 | **The owner's line is needed**, see the end |
| F2, F3, F3a | `f35341efc`: the extras lock back at level 1, four groups frozen, seven locks and the released strings copied |
| F4, F5 | Regenerating on the frozen locks changes nothing; 16 and 31 guard tests pass (11 skipped: they need the history before the freeze) and compare with the seven copies |
| F6 | The checks are green. The agent test: below, C3 |
| Review | An independent review of the locks: the reset renumbered and reordered nothing, the copies equal the live files, no tag is used twice. Its seven findings were outdated texts, corrected in `131537057`. A second review read every entry of the other five locks: freeze. What came out of it and of a comparison of every guest function with Compose's is in the row below, and a third review of that change says freeze too |
| Appended after the freeze | `Dp.Infinity` crosses (it arrived as 0). `rememberTimePickerState(is24Hour)`, `animateScrollToPage` and `animateScrollToItem(animationSpec)` and `rememberTopAppBarState(initialHeightOffsetLimit)` take the argument Compose has; the generator now refuses to drop one without a reason. Core went from level 43 to 45, material3-pickers from 4 to 5, by adding only. After the third review, with no lock change: the top bar's two fractions and the drawer's `isOpen`/`isClosed` are right from the first frame, and the generator's check covers commands and hand-written factories too |

## The candidate

| # | Result |
|---|---|
| C1 | At `40176ef2f` (main with #677 merged in): CI on #676 green ([run 52532860590](https://github.com/waliasanchit007/keliver/actions/runs/52532860590); the iOS build job runs once the pull request leaves draft), the reference app green ([run 52532860603](https://github.com/waliasanchit007/keliver/actions/runs/52532860603)), and the full build, `build` and `apiCheck` of every module in five shards, green ([run 52532862131](https://github.com/waliasanchit007/keliver/actions/runs/52532862131); the longest shard 157 minutes of its 180). The run before, at `41f1f9fa2` with four shards, passed three shards; its shard 0 reached the 180-minute limit with no task failed, which is why the build now has five. The release gate: green on this branch ([run 52532868375](https://github.com/waliasanchit007/keliver/actions/runs/52532868375)) and on the merge commit `bbac114c4` ([run 52579098263](https://github.com/waliasanchit007/keliver/actions/runs/52579098263)). **Released 2026-12-30:** `docs/DELIVERY_PLAN.md`, status row "0.5.0 released" |
| C2 | 99 published modules, 39 new ones; no prototype name, no legacy artifact, no legacy POM edge ([the comparison](c2-c12/c2-api-diff-2026-12-29.md)). New since the last one: `HostProtocolAdapter`'s constructor has one more parameter, with a default, for the tree's limit. Calls compile as before; compiled code must be rebuilt |
| C3 | The agent test: a new app, `llms.txt` only, two models, three screens and a menu each. A larger model needed one repair (a build line it had not switched on), a smaller one none. Both apps, on a 0.5 production host on an Android 15 emulator: every screen opens and works: switches and saving, the picture grid with its filters, the form's error states, the date picker, the bottom sheet and the snackbar; the larger model's in dark mode too. The outside picture server could not be reached from the emulator here, so the pictures came from this machine. No Keliver fault found by it; the guide should say where a host lets pictures come from |
| C4, C5 | The same-source corpus on an Android emulator and an iOS simulator ([run 52498440040](https://github.com/waliasanchit007/keliver/actions/runs/52498440040), at `41f1f9fa2`): 608 samples, each drawn by Compose and by Keliver: 0 pixel differences (53 with a window of their own are compared by semantics only on Android), 0 semantics differences; the three controls differ as they must. The reference app's golden screens match |
| C6 | The editor, driven by real clicks and keys in Chrome ([run 52498420456](https://github.com/waliasanchit007/keliver/actions/runs/52498420456), at `41f1f9fa2`): 39 of 39 tests on the 0.5 screens and editor, 34 of 34 on the older ones; `:portal-ingest:test` (round trips, `ParityGoldenTest`) green in the same run |
| C7 | The reference app against the candidate's libraries, at `41f1f9fa2`. Android ([run 52498445468](https://github.com/waliasanchit007/keliver/actions/runs/52498445468)): 37 preparation and 176 device checks passed, 0 failed. iOS ([run 52498452272](https://github.com/waliasanchit007/keliver/actions/runs/52498452272)): 185 passed, 0 failed. The engine is `quickjs-2026` on both. The rows this route leaves out are skipped by name, with the reason |
| C8 | A new adopter's path from nothing, with this branch's libraries and scaffolders (`--candidate --ios`, 2026-12-29, at `fd562230f`, whose code is `41f1f9fa2`'s): 43 passed, 0 failed, nothing skipped. The new app is published signed, and its screen is drawn on an Android 15 emulator and an iOS 26.4 simulator |
| C9 | Sizes, measured 2026-12-29: Android +3.87 MB against 2.5, the bundle 2.77 against 2.5, iOS +21.2 against 5 (+16.4 with `smallBinary`). All three missed; accepted by the owner on 2026-12-26 at almost the same numbers, and in the CHANGELOG |
| C10 | A build from nothing takes 2.2 to 2.3 times as long as on 0.4.1 (the bar is 1.5), a build after an edit 1.4 to 1.5; accepted 2026-12-26, in the CHANGELOG |
| C11 | Galaxy A12, 2026-12-26: back, the tap and heavy opens hold; a cold start is 1 to 2 % later, a light open 8 to 13 ms. Accepted that day. iPhone 13, 2026-12-27: a first record. **Both before the last security changes (#672 to #674, #669)**: see "Not checked" |
| C12 | 11 tests, 0 failed, 0 skipped, at `131537057` |
| C13 | `docs-check` clean; the CHANGELOG's section covers every pull request to #675 and #669 |
| C13a | The pages that change once 0.5.0 is published are listed, and prepared on a branch of their own with the tools release |
| C14, C15 | The cached first frame and prepared screens miss some of their own goals on the A12. They ship experimental and off, with their numbers in the CHANGELOG; accepted 2026-12-26 |
| C16 | One open of a screen (emulator, 2026-12-26): the guest composes for 60.7 ms, encoding and decoding take 12.6 ms, the host's conversion 6.3 ms |

## Security

Reviewed in the open source and attacked with a test app on Android 7, Android 15 and the iOS simulator, on the code of
the candidate: bundles with a wrong or missing signature, older ones, damaged ones and ones changed on the phone are refused; a
guest that hangs, uses too much memory or sends trees too deep, too large or out of range is ended or refused, and the app
goes on. Known and written down: a single frame has no limit in time (U93), and the points in KNOWN_BUGS.

## Not checked

- **Phones, on the final code:** the speed after the last security changes, the 32-bit engine on the A12 with the new limits, and
  the drawing thread's limit on a real phone (measured on emulators).
- **By hand:** how scrolling and gestures feel, the buzz, autocorrect, Hindi and Japanese keyboards, TalkBack and VoiceOver.
- An outside penetration test. An app with high security needs should have one made of its own build.

## What the owner decides

1. **F1:** every channel or device that may hold a bundle or a host built before the freeze is reset: the test apps on the A12 and the
   iPhone, the emulators and simulators of this work, and the owner's own dev apps. The owner's line (2026-12-29): no device
   outside those holds Keliver. Their pre-freeze test apps are reinstalled or cleared before they load a 0.5.0 bundle.
2. **The go** for the tag `v0.5.0` (it publishes to GitHub Packages) and for Maven Central, after R1a's repository settings:
   **given by the owner on 2026-12-29.** R1a: the `maven-central` environment asks the owner's approval and allows only
   `main` (set 2026-12-29), and release tags (`v*`, `portal-tools-v*`, `zipline-fork-v*`) may be created, moved or deleted
   only by the repository admin (ruleset 30808311). Moving the four secrets into the environment and deleting the
   repository copies is the owner's step before R2.
