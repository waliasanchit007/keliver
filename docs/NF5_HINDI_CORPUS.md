# NF5: the Hindi corpus (Devanagari and the `Shell` frame)

The owner's open question from NF5 A4a ([SHOW_BEFORE_COMPUTE.md](SHOW_BEFORE_COMPUTE.md), invariant I4,
"As built (A4a), and a limit it found"): a `Shell` frame replaces each text with a placeholder of the same
number of lines, and the generated `Text` writes a frame only if that placeholder comes out **exactly as
tall as the text it replaced** (otherwise everything below it would move at the swap). For a script
whose font has taller line metrics than the placeholder's figure spaces, no placeholder matches, so the
screen is not recorded (`notMeasured:height:<tag>`). This page is the measurement for the owner's decision
and how to repeat it on each platform.

## The test

`HindiCorpusTest` (`keliver-compose-core-composeui/src/sameSourceTest/…/HindiCorpusTest.kt`; until MS4-40 S3 it was
in the prototype's module and measured the prototype's `Text`) lays 24
Devanagari texts (sentences with conjuncts, an order sentence, a payment sentence, Devanagari digits and the
rupee sign, repeated to 12, 40, 150 and 400 characters) and 8 Latin controls into the generated `Text`, at
widths 120, 240 and 360 dp, font scales 1.0 and 1.3 and `maxLines` unlimited, 1 and 2, with Material's
typography (its 24 sp line height) and a recorder listening. For each text it asks the widget what it laid
out (`TextLines`). Either the widget answers with the lines and the test builds the placeholder and checks its
height equals the text's, or it answers null with a reason (`unmeasuredReason`), which the recorder reports as
`notMeasured:height:<tag>`.

It asserts the contract and not the count: a Latin control is always recorded; a placeholder the widget promised
is exactly as tall as its text; a text is blocked only for `height` (or has no measure at all, reported as `plain`). It writes the table
to `keliver-compose-core-composeui/build/nf5/hindi-corpus-<platform>.txt`.

## Result: the JVM font stack (this checkout, 2026-11-29, on the prototype's `Text`)

| | Devanagari texts | Recorded | Blocked (`height`) |
|---|---|---|---|
| every width, font scale and `maxLines` | 432 cases (24 × 18) | **0** | **432** |

Latin control: 0 blocked, 0 placeholders of a different height. So **on the desktop font stack no Hindi
screen is recorded**: it keeps failing closed (never a wrong frame, never a moved layout), and the cost is that
Hindi users get today's loading screen and not a cached first frame.

The core group's `Text` gave the same table on 2026-12-23, on the JVM and, for the first time, on the iOS simulator
(432 blocked, 0 recorded, Latin control 0 blocked, on both).

## Repeating it

- **JVM (the Mac):** `./gradlew :keliver-compose-core-composeui:jvmTest --tests '*HindiCorpusTest'`, then read
  `keliver-compose-core-composeui/build/nf5/hindi-corpus-jvm.txt`.
- **iOS simulator:** the test is in the source set the JVM and the iOS simulator share, so
  `./gradlew :keliver-compose-core-composeui:iosSimulatorArm64Test --tests '*HindiCorpusTest'` runs it on the
  simulator's CoreText stack (`hindi-corpus-ios.txt`, under `build/gate-ios/`; the table is also printed in the
  test report's standard output). Run on 2026-12-23 (above); CI's iOS job runs it with core's other tests.
- **A12 (Android device):** the module has no instrumented test source set, and adding one cannot be checked
  without a device, so it is not built here. Two routes, the second needing nothing new:
  1. Add the test to `keliver-compose-core-composeui`'s `syncAndroidGoldenSources` list (it has an instrumented
     source set; the test uses only Compose UI's common test API and `writeArtifact`; the Android actual
     of `writeArtifact` and `platformName` is "android" and a file under `getExternalFilesDir`). Then
     `./gradlew :keliver-compose-core-composeui:connectedAndroidTest --tests '*HindiCorpusTest'` on the A12.
  2. Once A5 wires recording into the production host, install a build whose sample screen shows Hindi text
     (a `Text` of "आपका ऑर्डर भेज दिया गया है", marked `cachedFrame(Shell)`), start it on the A12 and read
     the `cachedFrame.writeSkipped` record: `notMeasured:height:<tag>` says the device blocks it, `written`
     says it does not. The check runs on the device when recording, so this is the authoritative answer.

## What the owner decides

If the A12 and the iOS simulator agree with the desktop (all blocked), the options are: **(a)** accept it (Hindi
screens show today's loading screen; the cost is the cached frame only), **(b)** record Devanagari screens in
`Whole` only (`FrameContent.Whole` has no placeholder, so no height check; the cost is that the stored frame
holds the user's text, I2) or **(c)** make the placeholder script-aware (a placeholder built of characters from
the text's own script, so its line metrics match; a larger change to `PlaceholderText` and the fold, with its
own corpus). If a device records Devanagari, nothing is needed.
