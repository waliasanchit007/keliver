# Performance: what Keliver 0.5 costs

What an app pays for screens that arrive over the air, compared with the same screens in Compose alone.
Every number here was measured, with its date and device. The phone is a Galaxy A12, a slow phone of 2020,
on purpose: a fast phone hides the difference. **Measure on your own slowest phone before your users get it.**

## Speed

Times from the finger's lift, in milliseconds, medians, release builds on the A12 (2026-12-26; native 2026-12-24).
The Keliver rows are for opening a screen again after a back; a first opening does more work:

| | The screen's data | Back |
|---|---|---|
| A simple screen in native Compose | 28 | - |
| A simple Keliver screen | 189 | 83 |
| The same, prepared before the tap (opt-in) | 135 | 118 |
| The same, prepared, with the reveal (opt-in) | 162 | 117 |
| A heavy Keliver screen | 477 | 107 |
| The same, prepared before the tap (opt-in) | 188 | 100 |
| The same, prepared, with the reveal (opt-in) | 200 | 112 |

- The times for back are with the list kept in memory, which is also opt-in; without it a list is built again.
- **Our goal, 100 ms to a simple screen's data, is not met yet.** With the reveal the screen's loading
  look comes after 24 to 27 ms, so the tap is answered at once, and its data a little later than without it. The [changelog](../CHANGELOG.md) of 0.5.0,
  "Experimental", has the conditions and the costs.
- **A heavy screen may not be prepared at all:** after two slow preparations (this one's took 250 to 340 ms) Keliver stops preparing it until
  the app starts again, and it opens as in the row without preparation.
- **Cold start:** the first list came about 1.1 s after native's (2026-12-05). With the opt-in stored
  first frame, a benchmark app drew the stored list after 0.72 s and the live one after 1.83 s (2026-12-26).
  The cost: the live screen comes 46 to 150 ms later than without it, and a start with nothing stored is 42 ms slower.
- **The movement of a scroll, presses and most animations** run in the app itself, so they do not wait for the
  downloaded code. New rows of a long list do come from it, and a fast fling can show placeholders. A value the downloaded code computes from a drag follows at least one frame behind the finger.
- **What costs time in the downloaded code:** the first composition of a screen, large JSON answers, and `offset {}`
  and `graphicsLayer {}` whose values depend on an animation or a scroll: Keliver tries them at many
  points in advance. Keep those lambdas simple and few on one screen.

An older comparison with a web page in a WebView is in [`THREE_WAY_BENCHMARK.md`](THREE_WAY_BENCHMARK.md). It
measured a prototype from before 0.5: read it for the method, not for today's numbers.

## Size

The same three small screens, with Compose alone and with Keliver 0.5.0 (2026-12-29):

| | Compose alone | With Keliver | More |
|---|---|---|---|
| Android, arm64 release APK | 1.40 MB | 5.27 MB | **3.87 MB** |
| iOS, stripped executable, with the `smallBinary` option a new host has | 19.7 MB | 36.1 MB | **16.4 MB** |
| iOS, the same packed, about its part of a download | 7.3 MB | 12.0 MB | **4.7 MB** |
| iOS, stripped executable, without that option | 21.9 MB | 43.2 MB | **21.2 MB** |
| The screens' bundle, as it is / packed | - | 2.77 / 1.15 MB | - |

You pay this once per app, not per screen, except the bundle, which grows with your screens. All of it is over our own
budgets. An app that already uses Compose's text fields, sheets and lists has about 7.5 MB of the 21.2 MB anyway.
The optional pickers and overlays add 0.18 MB on Android and 2.8 MB on iOS (0.8 MB packed).

## Measure your own app

The hosts that Keliver's tools write record the moments of a start and of a screen's opening, and where each frame's time
goes: [timing marks and the frame profile](DEVICE_HOST.md).

- Use the `benchmark` build (`assembleBenchmark`, or Xcode's `Benchmark` configuration). It has release settings, is minified,
  and has the marks; the store build has none of them.
- **Never compare speeds in a debug build.** On iOS it makes the downloaded code 6 to 8 times slower than it is
  (iPhone simulator, 2026-12-31).
- Use a phone, not an emulator: this computer's processor hides what a slow phone shows.
- Take the median of several launches, and leave the phone on its charger with other apps closed.

To measure the size, build your app with and without the host, and compare release builds.
`scripts/keliver-compose-size.sh` in this repository does that for the Android, the bundle and the iOS rows without the option.

---

The page that stood here until 0.5.0 described a small sample of an early version:
[its last version](https://github.com/waliasanchit007/keliver/blob/v0.5.0/docs/PERFORMANCE.md). `scripts/measure-baselines.sh`
still measures that sample.
