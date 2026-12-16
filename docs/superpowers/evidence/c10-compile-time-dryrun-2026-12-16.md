# C10 compile time: DRY RUN, 2026-12-16 (not the candidate measurement)

One run of `scripts/keliver-compile-time.sh --runs 1` (harness at `846423132c0e`, the checkout this
branch is on; main `a2436bd46`), to prove the harness end to end. **N=1: no spread, no conclusion about
C10.** The candidate's run is `--runs 3` on the candidate commit (docs/MS4_PLAN.md, C10).

## Machine and state

- Apple M4 Pro, 12 cores, 24 GB, macOS 26.5.1, Xcode 26.4.1, JDK 17 for Gradle (`JAVA_HOME`).
- AC power, 100%. Load average (1/5/15 min) at the timed runs: 5.8–11.4 / 8.8–12.1 / 11.7–13.4: **the machine
  was shared** (other agents' builds ran, 3–4 Gradle/Kotlin daemons were alive), so every number carries
  that noise. The runs interleave base and main, so drift falls on both alike, but one run cannot average it out.
- Gradle home and Konan dir isolated per side under `build/compile-time/`; `~/.gradle`, `~/.konan`, `~/.m2`
  untouched. (This first run shared ONE `user.home` between the sides; the script now gives each side its own
  `home/<side>`, and refuses a `JAVA_TOOL_OPTIONS` that sets `-Duser.home`.) Dependency caches kept after an
  untimed warm-up pass; project outputs deleted before each run; `--no-daemon --no-build-cache
  --no-configuration-cache`, Kotlin in-process.
- **iOS Kotlin/Native cache state: NOT the same on both sides in this first run, and not measured then.**
  Logs: main's untimed warm-up link took 2m56 and its timed link 20 s (the warm-up filled the K/N library caches
  and the timed run reused them); base's warm-up took 2m59 and its timed link 3m02 (it never reached a cached
  state). This file's first version said "K/N klib caches warm" for both sides; that was wrong for base.

## Sides

| side | Keliver libraries | Kotlin | AGP | Gradle | Zipline |
|---|---|---|---|---|---|
| base | 0.4.1 (Maven Central) | 2.2.0 | 8.12.0 | 9.0.0 | app.cash.zipline 1.22.0 |
| main | 0.5.0-local.846423132c0e (local repo) | 2.4.21 | 9.3.3 | 9.7.1 | dev.keliver.zipline 1.28.0-keliver.2 |

base = the legacy reference app with its pins moved from 0.3.3 to 0.4.1, hosts scaffolded by the published
tools 0.3.18 zip; main = `app-0.5` (the port) on this checkout's libraries, hosts from this checkout's scripts.

## Numbers (seconds, wall clock of one Gradle invocation, all tasks executed, none up to date)

| task | Gradle task | base | main | main / base | bar 1.5 |
|---|---|---|---|---|---|
| guest compile | `:compileProductionExecutableKotlinJsZipline` | 14.2 | 16.8 | 1.18 | PASS |
| Android host build | host-android `assembleDebug` | 17.3 | 17.4 | 1.01 | PASS |
| iOS host link | host-ios `linkDebugFrameworkIosSimulatorArm64` | 183.2 | 21.0 | 0.11 | PASS |

## Caveats (read before quoting any of this)

- **N=1.** Not a measurement of C10.
- **The iOS ratio (183 s against 21 s, 0.11) compares an UNCACHED base link with a CACHED main link, so it
  is not a C10 verdict.** The likely cause of the base's uncached link is the one the repo already documents:
  on the 0.4 line (Kotlin 2.2) `kotlin.native.cacheKind=none` is the mandatory CMP-8845 workaround
  (docs/USAGE.md:43-45 and :332-335), and from Kotlin 2.3.20 the property is gone and caches are on. That is
  the likely cause, not a confirmed one: the dry run's Konan dir was deleted afterwards and the script did not
  measure the cache then (it does now, see below). Load is not the explanation (the same 3 minutes in warm-up
  and timed run).
- **Which iOS comparison C10 means:** base uncached is the honest 0.4.1 cost (caches off is mandatory there), so
  C10's iOS number is base as measured against main COLD (`--konan-cache cold --tasks ios`) AND main warm,
  both labelled with the measured cache state. The first run's "0.11" is main warm only.
- The Android number is the **debug** variant (no R8); the release variant is not covered.
- The guest and Android times (14–17 s) are small, so a few seconds of load is 20–30%.
- iOS is a Gradle link only (no `xcodebuild`, no Swift), the simulator framework only (not `iosArm64`).
- Library publishing and scaffolding are untimed. The cold-K/N-cache mode (`--konan-cache cold`) was not run in the first run.
- No size was measured.

## Fix round (2026-12-16): the cache lines were NOT re-measured

The script now records the iOS cache (see its header). One iOS-only dry run (`--runs 1 --tasks ios`) to show
the new cache lines was attempted three times and each stopped at the first step, the Gradle 9.0.0 wrapper
download timing out (`services.gradle.org`, 10 s read timeout; the isolated Gradle home had been deleted).
It was **not run**; the cache lines have only been exercised by `--selftest` (synthetic cache.tsv cases).

Disk: the isolated Gradle home was 5.6 GB and the Konan dir 3.5 GB after the run (over 5 GB), so both
were deleted from `build/compile-time/` when the run was done.
