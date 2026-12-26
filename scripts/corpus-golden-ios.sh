#!/usr/bin/env bash
#
# MS4-33 slice 1: the corpus's golden screens on the iOS simulator: CorpusTest (pixels, the control) and
# SemanticsCorpusTest with the generated corpus switched on (KELIVER_IOS_CORPUS=1). The same samples, harness and
# verdict format as the Android run (scripts/corpus-golden-android.sh); the native side is Compose on iOS, the guest
# comes through the real protocol into the generated host renderers, in the same slot, one after the other.
#
#   scripts/corpus-golden-ios.sh <evidence-dir> [simulator-udid]
#
# Writes <evidence-dir>/ios/golden.tsv, control.tsv, results.txt, semantics.txt and the differing pictures. The exit status
# is Gradle's, or 1 when Gradle passed without a golden.tsv (the corpus was not switched on). A simulator that is not
# booted is booted by Kotlin's test task itself; a udid picks one (shut down).
set -uo pipefail
HERE="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd -P)"
REPO="$(cd "$HERE/.." && pwd -P)"
EV="$(mkdir -p "${1:?usage: $0 <evidence-dir> [simulator-udid]}" && cd "$1" && pwd -P)"
cd "$REPO" || exit 2
export KELIVER_IOS_CORPUS=1
args=(:keliver-compose-core-composeui:iosSimulatorArm64Test
  --tests 'dev.keliver.compose.core.composeui.CorpusTest'
  --tests 'dev.keliver.compose.core.composeui.SemanticsCorpusTest'
  --tests 'dev.keliver.compose.core.composeui.GoogleSamplesTest'
  -DRELEASE_SIGNING_ENABLED=false)
[ -n "${2:-}" ] && args+=("-Pkeliver.iosTestDevice=$2")
./gradlew "${args[@]}"
rc=$?
OUT="$EV/ios"
rm -rf "$OUT"; mkdir -p "$OUT"
G=keliver-compose-core-composeui/build/gate-ios/iosSimulatorArm64Test
[ -d "$G/corpus" ] && cp -R "$G/corpus/." "$OUT/"
[ -d "$G/corpus-control" ] && cp -R "$G/corpus-control/." "$OUT/control-pictures/"
# MS4-05d: Google's samples (GoogleSamplesTest), the same ratchet as the JVM's; results.txt is one line per sample.
[ -d "$G/google-samples" ] && mkdir -p "$OUT/google-samples" && cp -R "$G/google-samples/." "$OUT/google-samples/"
if [ ! -s "$OUT/golden.tsv" ]; then
  echo "corpus-golden-ios: the run left no golden.tsv" >&2
  [ "$rc" -ne 0 ] || rc=1
fi
if [ -f "$OUT/golden.tsv" ]; then
  echo "samples: $(wc -l < "$OUT/golden.tsv" | tr -d ' ')"
  echo "pixels equal: $(awk -F'\t' '$2=="equal"' "$OUT/golden.tsv" | wc -l | tr -d ' '), differ: $(awk -F'\t' '$2 ~ /^differ/' "$OUT/golden.tsv" | wc -l | tr -d ' '), failed: $(awk -F'\t' '$2 ~ /^failed/' "$OUT/golden.tsv" | wc -l | tr -d ' ')"
  echo "semantics equal: $(awk -F'\t' '$3=="equal"' "$OUT/golden.tsv" | wc -l | tr -d ' '), differ: $(awk -F'\t' '$3 ~ /^differ/' "$OUT/golden.tsv" | wc -l | tr -d ' ')"
fi
exit "$rc"
