# C10 compile time: DRY RUN, 2026-12-16 (not the candidate measurement)

One run of `scripts/keliver-compile-time.sh --runs 1` (harness at `846423132c0e`, the checkout this
branch is on; main `a2436bd46`), to prove the harness end to end. **N=1: no spread, no conclusion about
C10.** The candidate's run is `--runs 3` on the candidate commit (docs/MS4_PLAN.md, C10).

## Machine and state

- Apple M4 Pro, 12 cores, 24 GB, macOS 26.5.1, Xcode 26.4.1, JDK 17 for Gradle (`JAVA_HOME`).
- AC power, 100%. Load average (1/5/15 min) at the timed runs: 5.8–11.4 / 8.8–12.1 / 11.7–13.4: **the machine
  was shared** (other agents' builds ran, 3–4 Gradle/Kotlin daemons were alive), so every number carries
  that noise. The runs interleave base and main, so drift falls on both alike, but one run cannot average it out.
- Gradle home, Konan dir and `user.home` isolated per side under `build/compile-time/`; `~/.gradle`,
  `~/.konan`, `~/.m2` untouched. Caches warm after an untimed warm-up pass; project outputs deleted before
  each run; `--no-daemon --no-build-cache --no-configuration-cache`, Kotlin in-process; K/N klib caches warm.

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
- **The base iOS time (183 s against main's 21 s) is unexplained.** Both logs show `compileKotlinIosSimulatorArm64`
  and the link executed. Nothing in either host's `gradle.properties` disables K/N caches. A likely reading is
  that the 0.4.1 side's Kotlin/Native cache of the libraries was not reusable after the warm-up, or that load
  hit that run; I did not investigate. If it repeats at N=3 the base's K/N cache behaviour is the first thing
  to look at, because a base that slow makes the ratio meaningless as a check on 0.5.
- The Android number is the **debug** variant (no R8); the release variant is not covered.
- The guest and Android times (14–17 s) are small, so a few seconds of load is 20–30%.
- iOS is a Gradle link only (no `xcodebuild`, no Swift), the simulator framework only (not `iosArm64`).
- Library publishing and scaffolding are untimed. The cold-K/N-cache mode (`--konan-cache cold`) was not run.
- No size was measured.

Disk: the isolated Gradle home was 5.6 GB and the Konan dir 3.5 GB after the run (over 5 GB), so both
were deleted from `build/compile-time/` when the run was done.
