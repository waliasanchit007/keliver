#!/usr/bin/env bash
#
# MS4-33 slice 1: the corpus's golden screens on a running Android emulator or device (CorpusGoldenAndroidTest in
# keliver-compose-core-composeui/src/androidGolden): every generated corpus sample is drawn natively and then through
# the guest in the same place, and the pixels and the semantics trees are compared. The control sample must differ.
#
#   scripts/corpus-golden-android.sh <evidence-dir> [corpusFilter] [avd-to-boot]
#
# Writes <evidence-dir>/android/golden.tsv (one line per sample: id, pixel verdict, semantics verdict),
# control.tsv, the differing samples' pictures, and the Gradle test report. The exit status is Gradle's: non-zero when a
# control does not differ, a sample fails to render, or a difference is not in the test's expected list. With a
# corpusFilter (a substring of a sample id) only those samples run, for a look, and there is no verdict on them.
# Needs one adb device (ANDROID_SERIAL picks it) and JAVA_HOME at JDK 17.
set -uo pipefail
# `| grepq`: `| grep` that reads all its input. `grep -q` stops at the first match, and under pipefail the writer's SIGPIPE then reads as no match.
grepq() { local rc=0; grep "$@" || rc=$?; cat >/dev/null; return "$rc"; }
HERE="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd -P)"
REPO="$(cd "$HERE/.." && pwd -P)"
EV="$(mkdir -p "${1:?usage: $0 <evidence-dir> [corpusFilter]}" && cd "$1" && pwd -P)"
FILTER="${2:-}"
cd "$REPO" || exit 2

adb start-server >/dev/null 2>&1
# A local run with no emulator up: the third argument names an AVD to boot headless (CI's emulator runner boots its own).
AVD="${3:-}"
if [ -n "$AVD" ] && ! adb devices | awk 'NR>1 && $2=="device"' | grepq -q .; then
  EMU="${ANDROID_HOME:-$HOME/Library/Android/sdk}/emulator/emulator"
  nohup "$EMU" -avd "$AVD" -no-window -no-audio -no-boot-anim -no-snapshot -gpu swiftshader_indirect > "$EV/emulator.log" 2>&1 &
  echo "booting $AVD (log: $EV/emulator.log)"
  for _ in $(seq 1 90); do adb devices | awk 'NR>1 && $2=="device"' | grepq -q . && break; sleep 2; done
fi
SERIAL="${ANDROID_SERIAL:-$(adb devices | awk 'NR>1 && $2=="device" {print $1; exit}')}"
[ -n "$SERIAL" ] || { echo "corpus-golden-android: no adb device" >&2; exit 2; }
export ANDROID_SERIAL="$SERIAL"
adb -s "$SERIAL" wait-for-device
for _ in $(seq 1 60); do
  [ "$(adb -s "$SERIAL" shell getprop sys.boot_completed 2>/dev/null | tr -d '\r')" = 1 ] && break
  sleep 2
done
# A system dialog (an ANR of another process on a slow emulator) in front of the test's window makes its captures
# pictures of the dialog: dismiss any and switch the animations off, as the reference app's route does.
adb -s "$SERIAL" shell settings put global window_animation_scale 0 >/dev/null 2>&1
adb -s "$SERIAL" shell settings put global transition_animation_scale 0 >/dev/null 2>&1
adb -s "$SERIAL" shell settings put global animator_duration_scale 0 >/dev/null 2>&1
adb -s "$SERIAL" shell settings put global hide_error_dialogs 1 >/dev/null 2>&1
# Pin the screen to the recorded configuration (CI sets these; a local run leaves the device as it is).
[ -n "${KELIVER_GOLDEN_SIZE:-}" ] && adb -s "$SERIAL" shell wm size "$KELIVER_GOLDEN_SIZE" >/dev/null 2>&1
[ -n "${KELIVER_GOLDEN_DENSITY:-}" ] && adb -s "$SERIAL" shell wm density "$KELIVER_GOLDEN_DENSITY" >/dev/null 2>&1
adb -s "$SERIAL" shell input keyevent KEYCODE_WAKEUP >/dev/null 2>&1
adb -s "$SERIAL" shell wm dismiss-keyguard >/dev/null 2>&1
{
  echo "device: $SERIAL, $(adb -s "$SERIAL" shell getprop ro.product.model | tr -d '\r'), api $(adb -s "$SERIAL" shell getprop ro.build.version.sdk | tr -d '\r')"
  echo "abi: $(adb -s "$SERIAL" shell getprop ro.product.cpu.abi | tr -d '\r')"
  echo "size: $(adb -s "$SERIAL" shell wm size | tr -d '\r' | tail -1), density: $(adb -s "$SERIAL" shell wm density | tr -d '\r' | tail -1)"
  # The machine under the emulator: its software renderer rounds by it (docs/REFERENCE_APP.md, "Two machines").
  if [ -r /proc/cpuinfo ]; then echo "processor: $(sed -n 's/^model name[^:]*: *//p' /proc/cpuinfo | sed -n 1p)"; fi
} | tee "$EV/android-device.txt"

ADDITIONAL=keliver-compose-core-composeui/build/outputs/connected_android_test_additional_output
TEST_PKG=dev.keliver.compose.core.composeui
# KELIVER_REFERENCE_GOLDENS (MS4-33 slice 2): what runs with, or instead of, the corpus. The reference app's named
# states (ReferenceAppGoldenAndroidTest) are checked-in goldens, one verdict of their own that KELIVER_GOLDEN_REPORT_ONLY
# (the corpus's baseline switch) never excuses.
#   compare      the corpus, then the reference app's states compared with src/androidGolden/assets/reference-app (default)
#   record       the corpus, then the states RECORDED into <evidence>/reference-app (laid out as the assets folder)
#   compare-only the reference app's states compared, no corpus (minutes)
#   record-only  the reference app's states recorded, no corpus (minutes)
REF_MODE="${KELIVER_REFERENCE_GOLDENS:-compare}"
case "$REF_MODE" in
  compare | record | compare-only | record-only) ;;
  *) echo "corpus-golden-android: KELIVER_REFERENCE_GOLDENS must be compare, record, compare-only or record-only, not '$REF_MODE'" >&2; exit 2 ;;
esac

OUT="$EV/android"
rm -rf "$OUT"; mkdir -p "$OUT"
corpus_exit=0
case "$REF_MODE" in
  compare | record)
    rm -rf "$ADDITIONAL"
    args=(:keliver-compose-core-composeui:connectedDebugAndroidTest -DRELEASE_SIGNING_ENABLED=false "-Pandroid.testInstrumentationRunnerArguments.class=$TEST_PKG.CorpusGoldenAndroidTest")
    [ -n "$FILTER" ] && args+=("-Pandroid.testInstrumentationRunnerArguments.corpusFilter=$FILTER")
    ./gradlew "${args[@]}"
    rc=$?
    ;;
  *) rc=0 ;;
esac
# AGP copies the test's additional output (golden.tsv, control.tsv, the pictures) here, one directory per device.
if [ "$REF_MODE" = compare ] || [ "$REF_MODE" = record ]; then
found=0
while IFS= read -r d; do
  cp -R "$d"/. "$OUT"/ && found=1
done < <(find "$ADDITIONAL" -type d -name connected 2>/dev/null)
[ -d keliver-compose-core-composeui/build/reports/androidTests ] && cp -R keliver-compose-core-composeui/build/reports/androidTests "$OUT/report"
[ "$found" = 1 ] || echo "corpus-golden-android: the run left no additional test output (see the Gradle report)" >&2
tsv="$(find "$OUT" -name golden.tsv | head -1)"
if [ -n "$tsv" ]; then
  echo "samples: $(grep -c '' "$tsv" | tr -d ' ')"
  echo "pixels equal: $(awk -F'\t' '$2=="equal"' "$tsv" | wc -l | tr -d ' '), differ: $(awk -F'\t' '$2 ~ /^differ/' "$tsv" | wc -l | tr -d ' '), not compared (own window): $(awk -F'\t' '$2 ~ /^not compared/' "$tsv" | wc -l | tr -d ' '), failed: $(awk -F'\t' '$2 ~ /^failed/' "$tsv" | wc -l | tr -d ' ')"
  echo "semantics equal: $(awk -F'\t' '$3=="equal"' "$tsv" | wc -l | tr -d ' '), differ: $(awk -F'\t' '$3 ~ /^differ/' "$tsv" | wc -l | tr -d ' ')"
fi
ctl="$(find "$OUT" -name control.tsv | head -1)"
if [ "$rc" != 0 ] && [ "${KELIVER_GOLDEN_REPORT_ONLY:-0}" = 1 ] && { [ -z "$tsv" ] || [ -z "$ctl" ]; }; then
  # control.tsv is written only after the control test passes: a missing file means the control failed, no sample ran, or the build broke.
  echo "corpus-golden-android: report-only does not excuse a broken harness (control.tsv or golden.tsv missing): Gradle exited $rc" >&2
  corpus_exit="$rc"
elif [ "$rc" != 0 ] && [ "${KELIVER_GOLDEN_REPORT_ONLY:-0}" = 1 ]; then
  echo "corpus-golden-android: REPORT ONLY (KELIVER_GOLDEN_REPORT_ONLY=1, the baseline run for this configuration): Gradle exited $rc, not failing the job" >&2
else
  corpus_exit="$rc"
fi
fi

# The reference app's named states: a verdict of their own, never excused by the corpus's report-only switch.
ref_exit=0
case "$REF_MODE" in
  record | record-only) ref_record=true ;;
  *) ref_record=false ;;
esac
REF_LOG="$EV/reference-app-gradle.log"
rm -rf "$ADDITIONAL"
echo "corpus-golden-android: reference app's named states, mode $REF_MODE"
./gradlew :keliver-compose-core-composeui:connectedDebugAndroidTest -DRELEASE_SIGNING_ENABLED=false \
  "-Pandroid.testInstrumentationRunnerArguments.class=$TEST_PKG.ReferenceAppGoldenAndroidTest" \
  "-Pandroid.testInstrumentationRunnerArguments.recordGoldens=$ref_record" 2>&1 | tee "$REF_LOG"
ref_exit="${PIPESTATUS[0]}"
# A record run lands in <evidence>/reference-app, laid out exactly as src/androidGolden/assets/reference-app (copy it as it is);
# a compare run's actual pictures, semantics and reference-control.tsv land in <evidence>/reference-app-compare.
if [ "$ref_record" = true ]; then REF_OUT="$EV/reference-app"; else REF_OUT="$EV/reference-app-compare"; fi
rm -rf "$REF_OUT"; mkdir -p "$REF_OUT"
while IFS= read -r d; do
  cp -R "$d"/. "$REF_OUT"/
done < <(find "$ADDITIONAL" -type d -name golden-reference-app 2>/dev/null)
[ -d keliver-compose-core-composeui/build/reports/androidTests ] && cp -R keliver-compose-core-composeui/build/reports/androidTests "$EV/reference-app-report"
if [ "$ref_record" = true ]; then
  [ "$ref_exit" = 0 ] && [ -f "$REF_OUT/config.txt" ] || { echo "corpus-golden-android: REFERENCE-APP GOLDENS NOT RECORDED (Gradle exited $ref_exit, config.txt present: $([ -f "$REF_OUT/config.txt" ] && echo yes || echo no))" >&2; [ "$ref_exit" != 0 ] || ref_exit=1; }
  [ "$ref_exit" = 0 ] && { echo "recorded for: $(cat "$REF_OUT/config.txt")"; ls "$REF_OUT"; }
elif [ "$ref_exit" != 0 ]; then
  if grep -rqs "no checked-in golden" "$REF_LOG" "$EV/reference-app-report"; then
    echo "corpus-golden-android: REFERENCE-APP GOLDENS: no checked-in golden (record with reference_goldens=record and check the artifact's reference-app/ into src/androidGolden/assets/reference-app); only this step fails" >&2
  elif grep -rqs "another device configuration" "$REF_LOG" "$EV/reference-app-report"; then
    echo "corpus-golden-android: REFERENCE-APP GOLDENS: recorded for another device configuration; nothing was compared (see config.txt and android-device.txt)" >&2
  else
    echo "corpus-golden-android: REFERENCE-APP GOLDENS DIFFER, or the one-pixel control did not fail (Gradle exited $ref_exit; see reference-app-compare/ and reference-app-report/)" >&2
  fi
fi
if [ "$corpus_exit" != 0 ]; then exit "$corpus_exit"; fi
exit "$ref_exit"
