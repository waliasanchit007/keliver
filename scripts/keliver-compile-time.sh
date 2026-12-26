#!/usr/bin/env bash
# Copyright (C) 2026 Keliver contributors. Licensed under the Apache License, Version 2.0.
#
# keliver-compile-time.sh: 0.5.0 candidate check C10 (docs/MS4_PLAN.md): the reference app's guest
# compile, Android host build and iOS host link on THIS checkout's libraries, each at most 1.5x the
# same steps on Keliver 0.4.1 (Maven Central), on the same machine. It is a compile-TIME check:
# it measures no APK, IPA or bundle size (C9 and the pre-release size measurement own those).
#
#   scripts/keliver-compile-time.sh [--work DIR] [--runs N] [--sides base,main] [--tasks guest,android,ios]
#                                   [--tools-zip ZIP] [--base-version 0.4.1] [--konan-cache warm|cold]
#                                   [--android-task T] [--ios-task T] [--guest-task T] [--no-warmup]
#   scripts/keliver-compile-time.sh --report-only --work DIR      (re-print the report from DIR/results.tsv)
#   scripts/keliver-compile-time.sh --selftest                    (argument parsing, statistics, report format)
#
# THE TWO SIDES (the same app, the same machine, two toolchains):
#  base  reference/inventory/app (the legacy app, bootstrapped from the PUBLISHED tools 0.3.18 zip by
#        reference/inventory/bootstrap.sh) with every dev.keliver pin moved to --base-version (0.4.1) and
#        its hosts scaffolded by the zip's own bin/ scripts. Libraries from Maven Central. The 0.4 line:
#        upstream Zipline, Kotlin 2.2.0, AGP 8.12.0, Gradle 9.0.0 (scripts/keliver-runtime-line.sh).
#  main  reference/inventory/app-0.5 (the port onto the generated API) laid over the same app, on THIS
#        checkout's libraries, published by reference/inventory/ci/local-maven/publish.sh into a
#        per-run local Maven repository under --work (never ~/.m2), the hosts scaffolded by this
#        checkout's scripts/. The 0.5 line: the Zipline fork, Kotlin 2.4.21, AGP 9.3.3, Gradle 9.7.1.
#  The two sides' toolchains DIFFER ON PURPOSE: the bar compares a release with its predecessor.
#
# WHAT IS TIMED (wall clock of one Gradle invocation, `--no-daemon --no-build-cache
# --no-configuration-cache -Pkotlin.compiler.execution.strategy=in-process`: a fresh JVM, nothing
# of a previous build in memory):
#  guest    <app>: :compileProductionExecutableKotlinJsZipline (the task the portal's publish runs: Kotlin/JS
#           production compile, the Zipline bytecode compile, the dev.keliver.compose-manifest step on 0.5)
#  android  <app>/host-android: assembleDebug. The DEBUG variant: no R8/minify, so the host's dexing and
#           resource steps are timed, not the shrinker (--android-task assembleRelease times that).
#  ios      <app>/host-ios: linkDebugFrameworkIosSimulatorArm64, the Gradle task Xcode's build phase
#           runs (embedAndSignAppleFrameworkForXcode calls it): Kotlin/Native compile and link of the
#           host framework for the simulator. No xcodebuild and no Swift.
#
# CACHE STATE (requested the same on both sides; the iOS state is MEASURED, never assumed):
#  WARM, kept between runs, per side, isolated under --work/gradle-home/<side> and --work/konan/<side>
#   (GRADLE_USER_HOME, KONAN_DATA_DIR, and the JVM's user.home = --work/home/<side>, so ~/.gradle, ~/.konan,
#   ~/.m2 and ~/.android of this machine are neither read nor written): downloaded dependencies and
#   plugins, the Gradle wrapper distributions, Kotlin/Native's compiler AND its dependency caches
#   (<konan>/kotlin-native-prebuilt-*/klib/cache: the libraries' static caches), Node and Yarn and the
#   Yarn package cache. One untimed WARM-UP pass of all three tasks fills them (--no-warmup skips it).
#  COLD before every timed run: the project's own outputs (<project>/build, .gradle, .kotlin of the
#   project being built: every compile task runs), Gradle's build cache (off: --no-build-cache), every
#   daemon (none: --no-daemon). With --konan-cache cold, the K/N klib/cache directory is deleted before
#   each iOS run too (what a fresh CI runner pays: MS4-52 measured about 13 minutes of cold caches on
#   hosted macOS; the warm default measures the compiler's own work).
#  iOS K/N CACHE, MEASURED: after each side's warm-up and before/after every timed iOS run the script
#   records the size and file count of <konan>/kotlin-native-prebuilt-*/klib/cache/ios_simulator_arm64-gSTATIC*
#   (cache.tsv) and the report prints them. A side whose cache is EMPTY after the warm-up (caches off or
#   unused) or that GROWS during a timed run is FLAGGED and never called warm. This matters on the 0.4 line:
#   docs/USAGE.md (CMP-8845) makes `kotlin.native.cacheKind=none` mandatory on Kotlin 2.2, so the 0.4.1 side's
#   iOS link is normally UNCACHED, and that is the honest 0.4.1 cost. C10's iOS comparison is therefore
#   base (uncached) against main cold AND main warm, both labelled: run once with the default and once with
#   `--konan-cache cold --tasks ios` (the cold run also empties base's cache dir, a no-op if it has none).
#  The runs INTERLEAVE (run 1: base guest, main guest, base android, ...; the side that goes first ALTERNATES
#   each run), so thermal state and other load fall on both sides alike. Power state and load average are
#   recorded per run.
#
# Repeat --runs N (default 3). The report gives, per side and task, the median, minimum and maximum
# (spread = (max - min) / median), then main / base against the 1.5x bar. N=1 has no spread: a DRY RUN.
# The report goes to <work>/report.md; results.tsv holds every run; logs/ every Gradle log.
#
# Needs: macOS with Xcode (the iOS link), JDK 17 (JAVA_HOME), the Android SDK (ANDROID_HOME), python3, perl,
# network for the first build of each side, and the tools 0.3.18 zip (--tools-zip, or bootstrap.sh downloads it).
# Heavy: run it under the machine's heavy-build lock when others share the machine.
set -uo pipefail

SELF="${BASH_SOURCE[0]}"
HERE="$(cd "$(dirname "$SELF")" && pwd -P)"
REPO="$(cd "$HERE/.." && pwd -P)"
BAR=1.5
ORIG_JTO="${JAVA_TOOL_OPTIONS:-}"

WORK="$REPO/build/compile-time"
RUNS=3
SIDES="base,main"
TASKS="guest,android,ios"
ZIP=""
BASE_VERSION=0.4.1
KONAN_CACHE=warm
GUEST_TASK=:compileProductionExecutableKotlinJsZipline
ANDROID_TASK=assembleDebug
IOS_TASK=linkDebugFrameworkIosSimulatorArm64
WARMUP=1
MODE=run

die() { echo "keliver-compile-time: $*" >&2; exit 2; }
note() { echo "==> $*"; }

usage() { sed -n '4,12p' "$SELF" | sed 's/^# \{0,1\}//'; }

# ---- statistics and report (pure: selftested) ------------------------------------------------------

# stat_of "<seconds...>" -> "median min max n" (one line)
stat_of() {
  printf '%s\n' $1 | sed '/^$/d' | sort -n | awk '{a[NR]=$1} END {
    if (NR == 0) { print "- - - 0"; exit }
    m = (NR % 2) ? a[(NR+1)/2] : (a[NR/2] + a[NR/2+1]) / 2
    printf "%.1f %.1f %.1f %d\n", m, a[1], a[NR], NR }'
}

# ratio_verdict <main median> <base median> -> "<ratio> PASS|BREACH" (the bar is inclusive)
ratio_verdict() {
  awk -v m="$1" -v b="$2" -v bar="$BAR" 'BEGIN {
    if (b <= 0 || m == "-" || b == "-") { print "- NO-DATA"; exit }
    r = m / b
    printf "%.2f %s\n", r, (r <= bar + 1e-9) ? "PASS" : "BREACH" }'
}

# secs_of <results.tsv> <side> <task> -> the passing runs' seconds, space separated
secs_of() { awk -F'\t' -v s="$2" -v t="$3" '$1==s && $2==t && $5=="ok" {printf "%s ", $4}' "$1"; }
fails_of() { awk -F'\t' -v s="$2" -v t="$3" '$1==s && $2==t && $5!="ok" {n++} END {print n+0}' "$1"; }

# format_report <results.tsv>: the two tables (markdown), no header
format_report() {
  local tsv="$1" t s line med mn mx n sp row base_med main_med rv
  echo "| side | task | runs | median s | min s | max s | spread |"
  echo "|---|---|---|---|---|---|---|"
  for t in guest android ios; do
    for s in base main; do
      grep -q "^$s	$t	" "$tsv" || continue
      line="$(stat_of "$(secs_of "$tsv" "$s" "$t")")"
      read -r med mn mx n <<< "$line"
      if [ "$n" -gt 1 ]; then sp="$(awk -v a="$mn" -v b="$mx" -v m="$med" 'BEGIN {printf "%.0f%%", (b - a) / m * 100}')"; else sp="n/a (one run)"; fi
      row="| $s | $t | $n ok, $(fails_of "$tsv" "$s" "$t") failed | $med | $mn | $mx | $sp |"
      echo "$row"
    done
  done
  echo
  echo "| task | base median s | main median s | main / base | bar $BAR |"
  echo "|---|---|---|---|---|"
  for t in guest android ios; do
    grep -q "^main	$t	" "$tsv" || continue
    read -r base_med _ <<< "$(stat_of "$(secs_of "$tsv" base "$t")")"
    read -r main_med _ <<< "$(stat_of "$(secs_of "$tsv" main "$t")")"
    rv="$(ratio_verdict "$main_med" "$base_med")"
    echo "| $t | $base_med | $main_med | ${rv% *} | ${rv#* } |"
  done
}

# cache_verdict <cache.tsv> <side> <warm|cold> -> one line. cache.tsv: side phase run kb files
# (phase: warmup | before | after). The word "warm" is printed only for a cache that is non-empty after
# the warm-up and does not grow during any timed run; every other state is a FLAG.
cache_verdict() {
  awk -F'\t' -v s="$2" -v mode="$3" '
    $1 != s { next }
    $2 == "warmup" { wf = $5; haveW = 1 }
    $2 == "before" { bkb[$3] = $4; bf[$3] = $5; if (!haveB) { firstbf = $5; haveB = 1 } }
    $2 == "after"  { akb[$3] = $4; af[$3] = $5; runs[$3] = 1 }
    END {
      if (!haveW && !haveB) { print "no iOS cache data"; exit }
      grow = 0; emptyafter = 0
      for (r in runs) { if (af[r] + 0 == 0) emptyafter = 1; if (akb[r] + 0 > bkb[r] + 0 || af[r] + 0 > bf[r] + 0) grow = 1 }
      ref = haveW ? wf : firstbf
      if (mode == "cold") {
        if (emptyafter) print "FLAG: cold was requested, but a run leaves NO cache behind (caches off or unused)"
        else print "cold (requested: the cache directory is emptied before every timed run)"
      } else if (ref + 0 == 0) print "FLAG: no usable cache: EMPTY after the untimed pass (caches off or unused, e.g. kotlin.native.cacheKind=none)"
      else if (grow) print "FLAG: no steady cache: it GROWS during a timed run"
      else print "warm (non-empty after the untimed pass, unchanged by every timed run)"
    }' "$1"
}

# cache_report <cache.tsv> <mode>: the measured iOS cache table (markdown) and the flags
cache_report() {
  local tsv="$1" mode="$2" s v w
  [ -s "$tsv" ] || { echo "iOS Kotlin/Native cache: not measured (no iOS task ran)."; return 0; }
  echo "iOS Kotlin/Native klib cache (\`klib/cache/ios_simulator_arm64-gSTATIC*\`, measured: KB / files):"
  echo
  echo "| side | after untimed pass | per timed run: before -> after | state |"
  echo "|---|---|---|---|"
  for s in base main; do
    grep -q "^$s	" "$tsv" || continue
    v="$(cache_verdict "$tsv" "$s" "$mode")"
    w="$(awk -F'\t' -v s="$s" '$1==s && $2=="warmup" {printf "%s / %s", $4, $5}' "$tsv")"
    echo "| $s | ${w:--} | $(awk -F'\t' -v s="$s" '$1==s && $2=="before" {b[$3]=$4 " / " $5} $1==s && $2=="after" {a[$3]=$4 " / " $5} END {for (r = 1; r in b; r++) printf "run %d: %s -> %s; ", r, b[r], a[r]}' "$tsv") | $v |"
  done
  echo
  echo "Reading it: on the 0.4 line \`kotlin.native.cacheKind=none\` is mandatory (docs/USAGE.md, CMP-8845), so an empty base cache is the likely, honest 0.4.1 cost. C10's iOS comparison is base (as measured) against main COLD (\`--konan-cache cold --tasks ios\`) and main with the cache as measured above; quote both, each with its state."
}

side_order() {  # <run> -> the sides in the order this run uses: alternates each run
  if [ $(( $1 % 2 )) -eq 1 ]; then echo "$SIDES" | tr ',' ' '; else echo "$SIDES" | tr ',' '\n' | sort -r | tr '\n' ' '; fi
}

# jto_ok <value>: JAVA_TOOL_OPTIONS must not already carry -Duser.home (it would break the per-side isolation)
jto_ok() { case "$1" in *"-Duser.home="*) return 1 ;; esac; return 0; }

# ---- arguments (pure: selftested) -----------------------------------------------------------------

parse_args() {
  while [ $# -gt 0 ]; do
    case "$1" in
      --work)         [ $# -ge 2 ] || die "--work needs a directory"; WORK="$2"; shift 2 ;;
      --runs)         [ $# -ge 2 ] || die "--runs needs a number"; RUNS="$2"; shift 2 ;;
      --sides)        [ $# -ge 2 ] || die "--sides needs base, main or base,main"; SIDES="$2"; shift 2 ;;
      --tasks)        [ $# -ge 2 ] || die "--tasks needs guest, android, ios (comma separated)"; TASKS="$2"; shift 2 ;;
      --tools-zip)    [ $# -ge 2 ] || die "--tools-zip needs a path"; ZIP="$2"; shift 2 ;;
      --base-version) [ $# -ge 2 ] || die "--base-version needs a version"; BASE_VERSION="$2"; shift 2 ;;
      --konan-cache)  [ $# -ge 2 ] || die "--konan-cache needs warm or cold"; KONAN_CACHE="$2"; shift 2 ;;
      --guest-task)   [ $# -ge 2 ] || die "--guest-task needs a task"; GUEST_TASK="$2"; shift 2 ;;
      --android-task) [ $# -ge 2 ] || die "--android-task needs a task"; ANDROID_TASK="$2"; shift 2 ;;
      --ios-task)     [ $# -ge 2 ] || die "--ios-task needs a task"; IOS_TASK="$2"; shift 2 ;;
      --no-warmup)    WARMUP=0; shift ;;
      --report-only)  MODE=report; shift ;;
      --selftest)     MODE=selftest; shift ;;
      -h|--help)      usage; exit 0 ;;
      *)              die "unknown argument: $1 (see --help)" ;;
    esac
  done
  case "$RUNS" in ''|*[!0-9]*|0) die "--runs must be a positive integer, not '$RUNS'" ;; esac
  case "$KONAN_CACHE" in warm|cold) ;; *) die "--konan-cache must be warm or cold, not '$KONAN_CACHE'" ;; esac
  local x
  for x in $(echo "$SIDES" | tr ',' ' '); do
    case "$x" in base|main) ;; *) die "--sides names base and main, not '$x'" ;; esac
  done
  for x in $(echo "$TASKS" | tr ',' ' '); do
    case "$x" in guest|android|ios) ;; *) die "--tasks names guest, android and ios, not '$x'" ;; esac
  done
  case "$BASE_VERSION" in [0-9]*.[0-9]*.[0-9]*) ;; *) die "--base-version must look like 0.4.1, not '$BASE_VERSION'" ;; esac
  case "$WORK" in /*) ;; *) WORK="$PWD/$WORK" ;; esac
  return 0
}

# ---- selftest ---------------------------------------------------------------------------------------

selftest() {
  local fails=0 got tsv
  check() { if [ "$2" = "$3" ]; then echo "  ok   $1"; else echo "  FAIL $1: got '$2', want '$3'"; fails=$((fails + 1)); fi; }
  check "median of three" "$(stat_of "30 10 20")" "20.0 10.0 30.0 3"
  check "median of two" "$(stat_of "10 20")" "15.0 10.0 20.0 2"
  check "median of none" "$(stat_of "")" "- - - 0"
  check "ratio at the bar passes" "$(ratio_verdict 150 100)" "1.50 PASS"
  check "ratio over the bar breaches" "$(ratio_verdict 151 100)" "1.51 BREACH"
  check "no data" "$(ratio_verdict - 100)" "- NO-DATA"
  tsv="$(mktemp)"
  printf 'base\tguest\t1\t100.0\tok\nbase\tguest\t2\t110.0\tok\nbase\tguest\t3\t90.0\tok\nmain\tguest\t1\t140.0\tok\nmain\tguest\t2\t150.0\tok\nmain\tguest\t3\t160.0\tok\nbase\tios\t1\t50.0\tok\nmain\tios\t1\t80.0\tok\nmain\tios\t2\t0\tfail\n' > "$tsv"
  got="$(format_report "$tsv")"
  case "$got" in *"| base | guest | 3 ok, 0 failed | 100.0 | 90.0 | 110.0 | 20% |"*) echo "  ok   report row with spread" ;;
    *) echo "  FAIL report row with spread:"; echo "$got"; fails=$((fails + 1)) ;; esac
  case "$got" in *"| guest | 100.0 | 150.0 | 1.50 | PASS |"*) echo "  ok   ratio row at the bar" ;;
    *) echo "  FAIL ratio row at the bar:"; echo "$got"; fails=$((fails + 1)) ;; esac
  case "$got" in *"| main | ios | 1 ok, 1 failed | 80.0 | 80.0 | 80.0 | n/a (one run) |"*) echo "  ok   one run, one failure" ;;
    *) echo "  FAIL one run, one failure:"; echo "$got"; fails=$((fails + 1)) ;; esac
  case "$got" in *"| ios | 50.0 | 80.0 | 1.60 | BREACH |"*) echo "  ok   breach row" ;;
    *) echo "  FAIL breach row:"; echo "$got"; fails=$((fails + 1)) ;; esac
  rm -f "$tsv"
  local ctsv; ctsv="$(mktemp)"
  # base: empty after the pass (caches off); main: non-empty and steady; grow: grows in a timed run
  printf 'base\twarmup\t0\t0\t0\nbase\tbefore\t1\t0\t0\nbase\tafter\t1\t0\t0\nmain\twarmup\t0\t900\t40\nmain\tbefore\t1\t900\t40\nmain\tafter\t1\t900\t40\ngrow\twarmup\t0\t100\t5\ngrow\tbefore\t1\t100\t5\ngrow\tafter\t1\t300\t9\ncld\tbefore\t1\t0\t0\ncld\tafter\t1\t900\t40\ncld0\tbefore\t1\t0\t0\ncld0\tafter\t1\t0\t0\n' > "$ctsv"
  check "cache: empty side is flagged" "$(cache_verdict "$ctsv" base warm | cut -d: -f1-2)" "FLAG: no usable cache"
  check "cache: steady side is warm" "$(cache_verdict "$ctsv" main warm | cut -c1-4)" "warm"
  check "cache: growing side is flagged" "$(cache_verdict "$ctsv" grow warm | cut -c1-30)" "FLAG: no steady cache: it GROW"
  check "cache: cold requested" "$(cache_verdict "$ctsv" cld cold | cut -c1-4)" "cold"
  check "cache: cold, nothing written" "$(cache_verdict "$ctsv" cld0 cold | cut -c1-5)" "FLAG:"
  check "cache: no data" "$(cache_verdict "$ctsv" none warm)" "no iOS cache data"
  case "$(cache_verdict "$ctsv" base warm)$(cache_verdict "$ctsv" grow warm)" in *warm*) echo "  FAIL a flagged state prints 'warm'"; fails=$((fails + 1)) ;; *) echo "  ok   flagged states never print 'warm'" ;; esac
  case "$(cache_report "$ctsv" warm)" in *"| base | 0 / 0 |"*"FLAG"*) echo "  ok   cache report row" ;; *) echo "  FAIL cache report row"; fails=$((fails + 1)) ;; esac
  rm -f "$ctsv"
  SIDES=base,main
  check "side order, run 1" "$(side_order 1)" "base main"
  check "side order, run 2" "$(side_order 2)" "main base "
  if jto_ok "-Xmx1g -Duser.home=/x"; then echo "  FAIL accepted a JAVA_TOOL_OPTIONS user.home"; fails=$((fails + 1)); else echo "  ok   refused a JAVA_TOOL_OPTIONS user.home"; fi
  jto_ok "-Xmx1g" && echo "  ok   accepted other JAVA_TOOL_OPTIONS" || { echo "  FAIL refused other JAVA_TOOL_OPTIONS"; fails=$((fails + 1)); }
  for bad in "--runs 0" "--runs x" "--sides side" "--tasks guest,web" "--konan-cache tepid" "--base-version 4" "--nope" "--work"; do
    # shellcheck disable=SC2086 # the word splitting is the point
    if ( parse_args $bad ) > /dev/null 2>&1; then echo "  FAIL accepted: $bad"; fails=$((fails + 1)); else echo "  ok   refused: $bad"; fi
  done
  ( parse_args --runs 5 --sides main --tasks ios,guest --work /tmp/ct --base-version 0.4.2 --konan-cache cold ) > /dev/null 2>&1 \
    && echo "  ok   accepted a full valid command line" || { echo "  FAIL refused a valid command line"; fails=$((fails + 1)); }
  [ "$fails" -eq 0 ] && echo "keliver-compile-time selftest: all passed" || { echo "keliver-compile-time selftest: $fails failed"; return 1; }
}

# ---- the machine -----------------------------------------------------------------------------------

now() { perl -MTime::HiRes=time -e 'printf "%.3f\n", time' 2>/dev/null || date +%s; }
power_state() { pmset -g batt 2>/dev/null | sed -n '1s/^Now drawing from //p;2s/^ -[^	]*	//p' | tr '\n' ' ' | sed 's/ *$//'; }
load_avg() { uptime | sed 's/.*load averages*: //'; }
other_builds() { pgrep -fl 'GradleDaemon|KotlinCompileDaemon|xcodebuild' 2>/dev/null | wc -l | tr -d ' '; }

machine_block() {  # <when>: "at start" (written by a run) or "at report time" (a --report-only re-print)
  echo "- machine: $(sysctl -n machdep.cpu.brand_string 2>/dev/null || uname -m), $(sysctl -n hw.ncpu 2>/dev/null) cores, $(( $(sysctl -n hw.memsize 2>/dev/null || echo 0) / 1073741824 )) GB; $(sw_vers -productName 2>/dev/null) $(sw_vers -productVersion 2>/dev/null)"
  echo "- load average ${1:-at start}: $(load_avg); power: $(power_state); Gradle/Kotlin daemons or xcodebuild running: $(other_builds)"
  echo "- JDK: $("${JAVA_HOME:+$JAVA_HOME/bin/}java" -version 2>&1 | grep -v 'Picked up' | head -1) (JAVA_HOME's, which Gradle uses); Xcode: $(xcodebuild -version 2>/dev/null | head -1)"
  echo "- checkout: $(git -C "$REPO" rev-parse --short=12 HEAD) ($(git -C "$REPO" rev-parse --abbrev-ref HEAD))"
}

# ---- per-side environment -------------------------------------------------------------------------

side_env() {  # <side>: GRADLE_USER_HOME, KONAN_DATA_DIR and user.home under WORK, per side
  local s="$1"
  mkdir -p "$WORK/gradle-home/$s" "$WORK/konan/$s" "$WORK/home/$s"
  export GRADLE_USER_HOME="$WORK/gradle-home/$s" KONAN_DATA_DIR="$WORK/konan/$s"
  export KELIVER_USE_MAVEN_LOCAL=0
  unset PORTAL_STORE
  # always rebuilt from the caller's original value (run_all refuses one that sets user.home)
  export JAVA_TOOL_OPTIONS="$ORIG_JTO -Duser.home=$WORK/home/$s"
  [ -n "${ANDROID_HOME:-}" ] || export ANDROID_HOME="$HOME/Library/Android/sdk"
}

app_dir() { echo "$WORK/$1/boot/inventory"; }

# ---- preparing the two apps (untimed) -------------------------------------------------------------

DUMMY_KEY_FILE=""
write_dummy_key() {
  # The hosts embed a PUBLIC key; a build reads it as a constant, so a fixed one times the same compile.
  DUMMY_KEY_FILE="$WORK/dummy-public-key.hex"
  echo "0123456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef" > "$DUMMY_KEY_FILE"
}

prepare_base() {
  local d="$WORK/base" app kp
  app="$(app_dir base)"
  if [ -f "$d/.prepared" ]; then note "base: already prepared ($app)"; return 0; fi
  [ ! -e "$d" ] || die "$d exists but is not a prepared base (remove it): no $d/.prepared"
  side_env base
  note "base: bootstrapping the reference app from the published tools zip"
  mkdir -p "$d"
  bash "$REPO/reference/inventory/bootstrap.sh" "$d/boot" ${ZIP:+"$ZIP"} > "$d/bootstrap.log" 2>&1 \
    || { tail -20 "$d/bootstrap.log"; die "base: bootstrap.sh failed ($d/bootstrap.log)"; }
  kp="$(ls -d "$d"/boot/tools/keliver-portal-tools-*/bin)"
  # Every dev.keliver pin onto the base version (the app is pinned at 0.3.3, the same 0.4 line's toolchain).
  perl -pi -e "s/(dev\\.keliver:[a-z0-9-]+:)[0-9][0-9A-Za-z.+-]*/\${1}$BASE_VERSION/g" "$app/build.gradle" \
    && perl -pi -e "s/(\"keliverVersion\": \")[^\"]+/\${1}$BASE_VERSION/" "$app/keliver.portal.json" \
    || die "base: could not move the pins to $BASE_VERSION"
  grep -q "dev.keliver:keliver-treehouse-guest:$BASE_VERSION" "$app/build.gradle" || die "base: the pins did not move to $BASE_VERSION"
  write_dummy_key
  ( cd "$app" \
    && "$kp/keliver-new-publish-target.sh" \
    && "$kp/keliver-new-production-host.sh" --bundle-server http://10.0.2.2:8077 --application-id inventory.host --public-key-file "$DUMMY_KEY_FILE" \
    && "$kp/keliver-new-ios-host.sh" --bundle-server http://localhost:8077 --bundle-id inventory.host --public-key-file "$DUMMY_KEY_FILE" \
  ) > "$d/scaffold.log" 2>&1 || { tail -20 "$d/scaffold.log"; die "base: a scaffolder failed ($d/scaffold.log)"; }
  printf 'sdk.dir=%s\n' "$ANDROID_HOME" > "$app/host-android/local.properties"
  date > "$d/.prepared"
}

prepare_main() {
  local d="$WORK/main" app plat
  app="$(app_dir main)"
  if [ -f "$d/.prepared" ]; then note "main: already prepared ($app)"; return 0; fi
  [ ! -e "$d" ] || die "$d exists but is not a prepared main (remove it): no $d/.prepared"
  side_env main
  mkdir -p "$d/evidence"
  for plat in android ios; do
    note "main: publishing this checkout's libraries ($plat) into $d/m2-$plat (minutes)"
    bash "$REPO/reference/inventory/ci/local-maven/publish.sh" "$d/m2-$plat" "$plat" "$d/evidence/$plat" > "$d/publish-$plat.log" 2>&1 \
      || { tail -30 "$d/publish-$plat.log"; die "main: publish.sh $plat failed ($d/publish-$plat.log)"; }
  done
  # One repository for both: the app's own component modules are built for each host, so the app needs both platforms' libraries.
  # The two hold the same version of the same commit, and a module's own file names every platform in both.
  rm -f "$d/m2-ios/keliver-ref-app.env"
  cp -R "$d/m2-ios/." "$d/m2-android/" && mv "$d/m2-android" "$d/m2" && rm -rf "$d/m2-ios" || die "main: could not join the two repositories"
  note "main: bootstrapping the reference app, laying the port over it, moving it onto the local libraries"
  bash "$REPO/reference/inventory/bootstrap.sh" "$d/boot" ${ZIP:+"$ZIP"} > "$d/bootstrap.log" 2>&1 \
    || { tail -20 "$d/bootstrap.log"; die "main: bootstrap.sh failed ($d/bootstrap.log)"; }
  # shellcheck source=../reference/inventory/ci/local-maven/route.sh
  . "$REPO/reference/inventory/ci/local-maven/route.sh"
  export KELIVER_LOCAL_MAVEN="$d/m2"
  lm_load || die "main: $LM_ERROR"
  lm_apply_port "$app" || die "main: $LM_ERROR"
  lm_move_app "$app" || die "main: $LM_ERROR"
  write_dummy_key
  ( cd "$app" \
    && "$REPO/scripts/keliver-new-publish-target.sh" \
    && "$REPO/scripts/keliver-new-production-host.sh" --bundle-server http://10.0.2.2:8077 --application-id inventory.host --public-key-file "$DUMMY_KEY_FILE" \
    && "$REPO/scripts/keliver-new-ios-host.sh" --bundle-server http://localhost:8077 --bundle-id inventory.host --public-key-file "$DUMMY_KEY_FILE" \
  ) > "$d/scaffold.log" 2>&1 || { tail -20 "$d/scaffold.log"; die "main: a scaffolder failed ($d/scaffold.log)"; }
  lm_add_repository "$app/host-android/settings.gradle" || die "main: $LM_ERROR"
  lm_add_repository "$app/host-ios/settings.gradle" || die "main: $LM_ERROR"
  printf 'sdk.dir=%s\n' "$ANDROID_HOME" > "$app/host-android/local.properties"
  echo "$KELIVER_LOCAL_VERSION" > "$d/.local-version"
  date > "$d/.prepared"
}

# ---- one timed run --------------------------------------------------------------------------------

task_dir_and_args() {  # <side> <task> -> sets T_DIR (where the build outputs live) and T_ARGS
  local app; app="$(app_dir "$1")"
  case "$2" in
    guest)   T_DIR="$app";              T_ARGS="$GUEST_TASK" ;;
    android) T_DIR="$app/host-android"; T_ARGS="-p host-android $ANDROID_TASK" ;;
    ios)     T_DIR="$app/host-ios";     T_ARGS="-p host-ios $IOS_TASK" ;;
  esac
}

clean_outputs() {  # <side> <task>: the project's own outputs, never the shared caches
  task_dir_and_args "$1" "$2"
  rm -rf "$T_DIR/build" "$T_DIR/.gradle" "$T_DIR/.kotlin"
  if [ "$2" = ios ] && [ "$KONAN_CACHE" = cold ]; then
    rm -rf "$WORK/konan/$1"/kotlin-native-prebuilt-*/klib/cache
  fi
}

# cache_record <side> <phase> <run>: append the side's iOS klib cache size (KB) and file count to cache.tsv
cache_record() {
  local d kb=0 files=0 k f
  for d in "$WORK/konan/$1"/kotlin-native-prebuilt-*/klib/cache/ios_simulator_arm64-gSTATIC*; do
    [ -d "$d" ] || continue
    k="$(du -sk "$d" | awk '{print $1}')"; f="$(find "$d" -type f | wc -l | tr -d ' ')"
    kb=$((kb + k)); files=$((files + f))
  done
  printf '%s\t%s\t%s\t%s\t%s\n' "$1" "$2" "$3" "$kb" "$files" >> "$WORK/cache.tsv"
}

# run_gradle <side> <task> <label> -> exit code; seconds in RUN_SECS
run_gradle() {
  local side="$1" task="$2" label="$3" app t0 t1 rc
  app="$(app_dir "$side")"
  task_dir_and_args "$side" "$task"
  side_env "$side"
  mkdir -p "$WORK/logs"
  t0="$(now)"
  # shellcheck disable=SC2086 # T_ARGS is several words
  ( cd "$app" && ./gradlew --console=plain --no-daemon --no-build-cache --no-configuration-cache \
      -Pkotlin.compiler.execution.strategy=in-process $T_ARGS ) > "$WORK/logs/$label.log" 2>&1
  rc=$?
  t1="$(now)"
  RUN_SECS="$(awk -v a="$t0" -v b="$t1" 'BEGIN {printf "%.1f", b - a}')"
  return $rc
}

versions_block() {
  local s app
  echo "| side | Keliver libraries | Kotlin | AGP | Gradle | Zipline |"
  echo "|---|---|---|---|---|---|"
  for s in $(echo "$SIDES" | tr ',' ' '); do
    app="$(app_dir "$s")"
    [ -d "$app" ] || continue
    local kv kotlin agp gradle zip
    kv="$(sed -n 's/.*"keliverVersion": "\([^"]*\)".*/\1/p' "$app/keliver.portal.json" | head -1)"
    kotlin="$(sed -n "s/.*'org.jetbrains.kotlin.multiplatform' version '\\([^']*\\)'.*/\\1/p" "$app/settings.gradle" | head -1)"
    agp="$(sed -n "s/.*'com.android.application' version '\\([^']*\\)'.*/\\1/p" "$app/host-android/build.gradle" | head -1)"
    gradle="$(sed -n 's/.*gradle-\([0-9.]*\)-bin.zip.*/\1/p' "$app/gradle/wrapper/gradle-wrapper.properties" | head -1)"
    zip="$(sed -n "s/.*id '\\([a-z.]*zipline\\)' version '\\([^']*\\)'.*/\\1 \\2/p" "$app/settings.gradle" | head -1)"
    echo "| $s | ${kv:-?} | ${kotlin:-?} | ${agp:-?} | ${gradle:-?} | ${zip:-?} |"
  done
}

write_report() {
  local out="$WORK/report.md"
  {
    echo "# C10 compile time ($(date '+%Y-%m-%d %H:%M'))"
    echo
    echo "Runs per cell: $(awk -F'\t' '{if ($3 > m) m = $3} END {print m + 0}' "$WORK/results.tsv"). Bar: main at most ${BAR}x base, per task. Tasks: guest \`$GUEST_TASK\`, android \`$ANDROID_TASK\` (host-android), ios \`$IOS_TASK\` (host-ios)."
    echo "Cache state: Gradle home, Konan dir and user.home isolated per side under \`$WORK\` (dependency caches kept between runs; untimed warm-up pass: $([ "$WARMUP" = 1 ] && echo yes || echo NO)); project outputs deleted before every run; no daemon, no build cache. The iOS Kotlin/Native cache is requested \`$KONAN_CACHE\` and MEASURED below, not assumed."
    echo
    if [ -f "$WORK/machine.md" ]; then cat "$WORK/machine.md"; else machine_block "at report time (a re-print, not the run's)"; fi
    echo
    versions_block
    echo
    format_report "$WORK/results.tsv"
    echo
    cache_report "$WORK/cache.tsv" "$KONAN_CACHE"
  } > "$out"
  cat "$out"
  note "report: $out"
}

run_all() {
  local s t r label rc
  [ -z "${JAVA_HOME:-}" ] && { JAVA_HOME="$(/usr/libexec/java_home -v 17 2>/dev/null)" && export JAVA_HOME; }
  jto_ok "$ORIG_JTO" || die "JAVA_TOOL_OPTIONS already sets -Duser.home ('$ORIG_JTO'): it would defeat the per-side isolation; unset it"
  mkdir -p "$WORK"
  case "$SIDES" in *base*) prepare_base ;; esac
  case "$SIDES" in *main*) prepare_main ;; esac
  : > "$WORK/results.tsv"
  : > "$WORK/cache.tsv"
  machine_block "at start" > "$WORK/machine.md"
  if [ "$WARMUP" = 1 ]; then
    for s in $(echo "$SIDES" | tr ',' ' '); do
      for t in $(echo "$TASKS" | tr ',' ' '); do
        note "warm-up (untimed): $s $t"
        clean_outputs "$s" "$t"
        run_gradle "$s" "$t" "warmup-$s-$t" || { tail -30 "$WORK/logs/warmup-$s-$t.log"; die "warm-up failed: $s $t (log: $WORK/logs/warmup-$s-$t.log)"; }
        [ "$t" = ios ] && cache_record "$s" warmup 0
      done
    done
  fi
  r=1
  while [ "$r" -le "$RUNS" ]; do
    for t in $(echo "$TASKS" | tr ',' ' '); do
      for s in $(side_order "$r"); do
        label="$s-$t-$r"
        echo "    load $(load_avg); power $(power_state)" >> "$WORK/logs/loads.txt"
        clean_outputs "$s" "$t"
        [ "$t" = ios ] && cache_record "$s" before "$r"
        run_gradle "$s" "$t" "$label"; rc=$?
        [ "$t" = ios ] && cache_record "$s" after "$r"
        if [ "$rc" -eq 0 ]; then
          printf '%s\t%s\t%s\t%s\tok\n' "$s" "$t" "$r" "$RUN_SECS" >> "$WORK/results.tsv"
        else
          printf '%s\t%s\t%s\t%s\tfail\n' "$s" "$t" "$r" "$RUN_SECS" >> "$WORK/results.tsv"
          tail -15 "$WORK/logs/$label.log"
        fi
        note "run $r/$RUNS $s $t: ${RUN_SECS}s $([ "$rc" -eq 0 ] && echo ok || echo FAILED) (load $(load_avg))"
      done
    done
    r=$((r + 1))
  done
  write_report
}

parse_args "$@"
case "$MODE" in
  selftest) selftest ;;
  report)   [ -f "$WORK/results.tsv" ] || die "no $WORK/results.tsv"; write_report ;;
  run)      run_all ;;
esac
