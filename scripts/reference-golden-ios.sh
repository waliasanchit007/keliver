#!/usr/bin/env bash
#
# MS4-33 slice 2: the reference app's seven named states on the iOS simulator (ReferenceAppGoldenIosTest in
# keliver-compose-core-composeui/src/iosTest), compared with the checked-in goldens in
# keliver-compose-core-composeui/src/iosGolden/reference-app, or RECORDED. The twin of the reference-app half of
# scripts/corpus-golden-android.sh; the states, the settle rule, the comparison and the control are the same code
# (src/referenceGolden/.../ReferenceGolden.kt).
#
#   scripts/reference-golden-ios.sh <evidence-dir> <compare|record> [golden-dir] [simulator-udid | create:<iOS major.minor>]
#
#   create:18.5 creates an "iPhone 16" simulator of the iOS 18.5 runtime (KELIVER_IOS_DEVICE_TYPE names another device type),
#   runs on it and deletes it when the script ends; a runtime the machine lacks fails with the list of the ones it has.
#   A golden is for an iOS version (major.minor), the slot, the density and the raster (config.txt): another is refused by
#   name. The runtime's build and the device model are only information, named when pixels differ.
#
#   compare  reads the goldens (golden-dir, default src/iosGolden/reference-app), checks the simulator configuration first
#            (a golden recorded for another one is refused by name), draws the seven states and the control.
#            Writes <evidence>/reference-app-compare/ (the actual pictures and semantics of a state that differs, and
#            reference-control.tsv).
#   record   draws the seven states and writes <evidence>/reference-app/, laid out as the golden folder: copy it as it is
#            over keliver-compose-core-composeui/src/iosGolden/reference-app/ and check it in. Record on CI's simulator
#            (corpus-golden.yml's reference_goldens=record), not on a laptop, unless a laptop run was shown to equal CI's.
#
# Also writes <evidence>/ios-simulator.txt (what this simulator is). The exit status is Gradle's: a golden that differs, a
# configuration that is not the recorded one, a missing golden and a control that does not fail each fail the run, with the
# reason said below. Switches the corpus on (KELIVER_IOS_CORPUS=1: the test is behind it) and the test task is re-run (--rerun):
# the artifacts are files the task does not declare as outputs, so a cached pass would leave none.
set -uo pipefail
# `| grepq`: `| grep` that reads all its input. `grep -q` stops at the first match, and under pipefail the writer's SIGPIPE then reads as no match.
grepq() { local rc=0; grep "$@" || rc=$?; cat >/dev/null; return "$rc"; }
HERE="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd -P)"
REPO="$(cd "$HERE/.." && pwd -P)"
EV="$(mkdir -p "${1:?usage: $0 <evidence-dir> <compare|record> [golden-dir] [simulator-udid | create:<iOS major.minor>]}" && cd "$1" && pwd -P)"
MODE="${2:-}"
case "$MODE" in
  compare | record) ;;
  *) echo "reference-golden-ios: the mode must be compare or record, not '$MODE'" >&2; exit 2 ;;
esac
GOLDENS="${3:-}"
cd "$REPO" || exit 2

{
  echo "date: $(date -u +%Y-%m-%dT%H:%M:%SZ)"
  echo "macOS: $(sw_vers -productVersion 2>/dev/null) ($(sw_vers -buildVersion 2>/dev/null)), $(uname -m)"
  echo "xcode: $(xcodebuild -version 2>/dev/null | tr '\n' ' ')"
  echo "ios runtimes:"
  xcrun simctl list runtimes 2>/dev/null | sed 's/^/  /'
} > "$EV/ios-simulator.txt" 2>&1

# The simulator: none named (Kotlin's default device), a UDID of an existing shut-down one, or `create:<iOS major.minor>` (CI's
# route): a simulator of that NAMED runtime is created here with `xcrun simctl create`, used, and deleted by this script when it
# ends. Only the one it created is ever shut down or deleted: nothing is erased, no other simulator is touched.
SIM="${4:-}"
CREATED=""
# shellcheck disable=SC2329  # run by the EXIT trap below
cleanup() {
  if [ -n "$CREATED" ]; then
    xcrun simctl shutdown "$CREATED" >/dev/null 2>&1
    xcrun simctl delete "$CREATED" >/dev/null 2>&1 && echo "reference-golden-ios: deleted the simulator it created ($CREATED)"
  fi
}
trap cleanup EXIT
case "$SIM" in
  create:*)
    version="${SIM#create:}"
    runtime="com.apple.CoreSimulator.SimRuntime.iOS-${version//./-}"
    if ! xcrun simctl list runtimes available | grepq -qE -- " - ${runtime}( |\$)"; then
      echo "reference-golden-ios: the iOS $version simulator runtime ($runtime) is not on this machine. The runtimes that exist:" >&2
      xcrun simctl list runtimes available >&2
      exit 2
    fi
    devicetype="${KELIVER_IOS_DEVICE_TYPE:-iPhone 16}"
    SIM="$(xcrun simctl create "keliver-reference-golden-$$" "$devicetype" "$runtime")" || {
      echo "reference-golden-ios: could not create a '$devicetype' on $runtime. The device types that exist:" >&2
      xcrun simctl list devicetypes >&2
      exit 2
    }
    CREATED="$SIM"
    echo "reference-golden-ios: created simulator $SIM ($devicetype, iOS $version)"
    echo "simulator: $SIM ($devicetype, $runtime, created by this run, deleted at its end)" >> "$EV/ios-simulator.txt"
    ;;
esac

export KELIVER_IOS_CORPUS=1
export KELIVER_IOS_REFERENCE_GOLDENS="$MODE"
if [ -n "$GOLDENS" ]; then
  GOLDENS="$(cd "$GOLDENS" && pwd -P)" || { echo "reference-golden-ios: no golden folder $GOLDENS" >&2; exit 2; }
  export KELIVER_IOS_REFERENCE_DIR="$GOLDENS"
fi
args=(:keliver-compose-core-composeui:iosSimulatorArm64Test --rerun
  --tests 'dev.keliver.compose.core.composeui.ReferenceAppGoldenIosTest'
  -DRELEASE_SIGNING_ENABLED=false)
[ -n "$SIM" ] && args+=("-Pkeliver.iosTestDevice=$SIM")
G=keliver-compose-core-composeui/build/gate-ios/iosSimulatorArm64Test
rm -rf "$G/reference-app" "$G/reference-app-compare"
LOG="$EV/reference-app-gradle.log"
./gradlew "${args[@]}" 2>&1 | tee "$LOG"
rc="${PIPESTATUS[0]}"
[ -d keliver-compose-core-composeui/build/reports/tests/iosSimulatorArm64Test ] && cp -R keliver-compose-core-composeui/build/reports/tests/iosSimulatorArm64Test "$EV/reference-app-report"

if [ "$MODE" = record ]; then
  OUT="$EV/reference-app"
  rm -rf "$OUT"; mkdir -p "$OUT"
  [ -d "$G/reference-app" ] && cp -R "$G/reference-app/." "$OUT/"
  if [ "$rc" = 0 ] && [ -f "$OUT/config.txt" ] && [ "$(find "$OUT" -name '*.png' | wc -l | tr -d ' ')" = 7 ]; then
    echo "recorded for: $(cat "$OUT/config.txt")"
    ls "$OUT"
  else
    echo "reference-golden-ios: REFERENCE-APP GOLDENS NOT RECORDED (Gradle exited $rc, config.txt present: $([ -f "$OUT/config.txt" ] && echo yes || echo no), pictures: $(find "$OUT" -name '*.png' | wc -l | tr -d ' ') of 7)" >&2
    [ "$rc" != 0 ] || rc=1
  fi
  exit "$rc"
fi

OUT="$EV/reference-app-compare"
rm -rf "$OUT"; mkdir -p "$OUT"
[ -d "$G/reference-app-compare" ] && cp -R "$G/reference-app-compare/." "$OUT/"
if [ "$rc" = 0 ]; then
  # A pass that ran nothing (the switches were off) is not a pass: the control's table is written only when both tests ran.
  [ -f "$OUT/reference-control.tsv" ] || { echo "reference-golden-ios: the run passed but wrote no reference-control.tsv (the test did not run?)" >&2; exit 1; }
  echo "reference app goldens equal (up to the rounding allowance) on this simulator; control:"
  cat "$OUT/reference-control.tsv"
else
  if grep -qs "no checked-in golden" "$LOG" "$EV/reference-app-report"/classes/*.html; then
    echo "reference-golden-ios: REFERENCE-APP GOLDENS: no checked-in golden (record with reference_goldens=record and check the artifact's reference-app/ into keliver-compose-core-composeui/src/iosGolden/reference-app)" >&2
  elif grep -qs "another simulator configuration" "$LOG" "$EV/reference-app-report"/classes/*.html; then
    echo "reference-golden-ios: REFERENCE-APP GOLDENS: recorded for another simulator configuration; nothing was compared (see ios-simulator.txt and config.txt)" >&2
  else
    echo "reference-golden-ios: REFERENCE-APP GOLDENS DIFFER, or the one-pixel control did not fail (Gradle exited $rc; see reference-app-compare/ and reference-app-report/)" >&2
  fi
fi
exit "$rc"
