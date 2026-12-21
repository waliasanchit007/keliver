#!/usr/bin/env bash
#
# keliver-nf5-b1-ios-sim — NF5 B1's iOS ratio arm on an iOS simulator (docs/nf5-b1/README.md,
# "The iOS simulator ratio"; follow-up (d)).
#
#   bash scripts/keliver-nf5-b1-ios-sim.sh [--out DIR] [--runs N] [--warmup N] [--iterations N]
#                                          [--gradle "CMD"] [--skip-build]
#   bash scripts/keliver-nf5-b1-ios-sim.sh --analyse-only --out DIR     (re-runs only the table on DIR)
#
# What it does, from this checkout, prototype modules only (nothing is published):
#   1. builds the guest profile's production bundle (keliver-compose-gatea-profile, B1's shells and
#      sections, Zipline QuickJS 2026 fork, Long as BigInt) and the Kotlin/Native executable
#      keliver-compose-gatea-profile-ios (-Pkeliver.guestProfile), release;
#   2. CREATES a simulator (the newest iOS runtime, an iPhone), boots it;
#   3. N times (default 3), one after the other (odd rounds Mac first, even rounds simulator first):
#        mac-rK     the Mac's JVM harness (`profileQuickJs b1=1`, then `b1sec=1`): the cases of
#                   docs/nf5-b1/SPEED.md and SECTIONS.md in Zipline's JNI QuickJS;
#        ios-rK     the same steps driven from the native executable in the simulator
#                   (`simctl spawn`), in Zipline's native QuickJS, the same bytecode;
#   4. writes DIR/ratio.txt: per case, the Mac's and the simulator's median over the N runs with the
#      range, and the simulator/Mac ratio (of the medians, and the range over the paired runs);
#   5. deletes the simulator, whatever happened. It never erases a simulator it did not create.
# A simulator is not a phone: the Mac's own CPU runs it. What the table says is how the iOS build of the
# engine compares with the JVM build ON THE SAME CPU, so the iPhone checkpoint can say what an iPhone
# adds. The A12's ratio to the Mac (11.2-11.9x) is the phone's, not this table's.
#
# Needs: macOS with Xcode (xcrun simctl, codesign), JDK 17 for Gradle. No python.
#
# Locks: run it DIRECTLY, with `--gradle <wrapper>` naming the command that runs Gradle (an agent's
# `agents/gradle.sh <worktree>`, which takes the heavy-build lock per call). Never run it inside a
# wrapper that already holds a build lock its own Gradle calls need (agents/script.sh does): the
# script waits for a slot it is itself holding, and two such runs deadlock each other.
set -euo pipefail
NAME=keliver-nf5-b1-ios-sim
ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd -P)"
fail() { echo "$NAME: $*" >&2; exit 1; }

OUT="$ROOT/build/$NAME"; RUNS=3; WARMUP=3; ITER=20; GRADLE="./gradlew --console=plain"; BUILD=1; ANALYSE_ONLY=0
while [ $# -gt 0 ]; do
  case "$1" in
    --out) OUT="${2:?--out needs a directory}"; shift 2 ;;
    --runs) RUNS="${2:?--runs needs a number}"; shift 2 ;;
    --warmup) WARMUP="${2:?--warmup needs a number}"; shift 2 ;;
    --iterations) ITER="${2:?--iterations needs a number}"; shift 2 ;;
    --gradle) GRADLE="${2:?--gradle needs a command}"; shift 2 ;; # e.g. "agents/gradle.sh <worktree>": the command that runs Gradle
    --skip-build) BUILD=0; shift ;;
    --analyse-only) ANALYSE_ONLY=1; shift ;;
    -h|--help) sed -n '2,36p' "$0" | sed 's/^# \{0,1\}//'; exit 0 ;;
    *) echo "$NAME: unknown argument $1 (see --help)" >&2; exit 2 ;;
  esac
done
case "$RUNS$WARMUP$ITER" in ''|*[!0-9]*) fail "--runs, --warmup and --iterations must be numbers" ;; esac

# The table. Reads DIR/mac-r*.jsonl, mac-sec-r*.jsonl and ios-r*.jsonl (the Mac harness's and the
# native executable's lines have the same fields: b1 lines per shell, b1sections lines per shell).
analyse() {
  [ -n "$(ls "$OUT"/ios-r*.jsonl 2>/dev/null)" ] || fail "no ios-r*.jsonl in $OUT"
  # shellcheck disable=SC2046 # the file list is the point: one word per file, no spaces in our names
  awk '
    function num(s, key,   m) {
      if (match(s, "\"" key "\":-?[0-9.]+")) { m = substr(s, RSTART, RLENGTH); sub(/^[^:]*:/, "", m); return m + 0 }
      return -1
    }
    function str(s, key,   m) {
      if (match(s, "\"" key "\":\"[^\"]*\"")) { m = substr(s, RSTART, RLENGTH); sub(/^[^:]*:"/, "", m); sub(/"$/, "", m); return m }
      return ""
    }
    function put(metric, side, run, v) {
      if (v < 0) return
      if (!(metric in known)) { known[metric] = 1; order[++nm] = metric }
      val[metric, side, run] = v
      if (run > runs) runs = run
    }
    function sorted(metric, side,   n, i, j, t, a) {
      n = 0
      for (i = 1; i <= runs; i++) if ((metric, side, i) in val) a[++n] = val[metric, side, i]
      for (i = 2; i <= n; i++) { t = a[i]; for (j = i - 1; j >= 1 && a[j] > t; j--) a[j + 1] = a[j]; a[j + 1] = t }
      cnt = n; for (i = 1; i <= n; i++) srt[i] = a[i]
    }
    function med(   ) { return (cnt % 2) ? srt[(cnt + 1) / 2] : (srt[cnt / 2] + srt[cnt / 2 + 1]) / 2 }
    {
      file = FILENAME; sub(/.*\//, "", file)
      side = (file ~ /^ios-/) ? "ios" : "mac"
      run = file; sub(/\.jsonl$/, "", run); sub(/.*-r/, "", run); run += 0
      if ($0 ~ /"b1":1/) {
        shell = str($0, "shell")
        put(shell " one go (unpaused, compose+apply)", side, run, num($0, "fullMs"))
        n = split($0, parts, "\\{\"budget\":")
        for (i = 2; i <= n; i++) {
          p = parts[i]; b = p; sub(/[^0-9].*/, "", b)
          if (b == 4 || b == 16 || b == 64) {
            put(shell " largest slice at " b " checks (median)", side, run, num(p, "sliceMaxMedianMs"))
            put(shell " slices at " b " checks (count)", side, run, num(p, "slices"))
          }
        }
      } else if ($0 ~ /"b1sections":1/) {
        shell = str($0, "shell")
        put(shell " sections: one go", side, run, num($0, "oneGoMs"))
        if (shell ~ /-s/) {
          put(shell " sections: total (start + calls)", side, run, num($0, "totalMs"))
          put(shell " sections: largest call (slice+emit)", side, run, num($0, "maxCallMs"))
        }
      }
    }
    END {
      printf "%-52s %-26s %-26s %-8s %s\n", "case", "Mac JVM QuickJS ms med (min-max)", "iOS sim native QuickJS ms", "ratio", "per-run ratio min-max"
      for (k = 1; k <= nm; k++) {
        m = order[k]
        sorted(m, "mac"); nmac = cnt; if (cnt) { mm = med(); mlo = srt[1]; mhi = srt[cnt] }
        sorted(m, "ios"); nios = cnt; if (cnt) { im = med(); ilo = srt[1]; ihi = srt[cnt] }
        if (!nmac || !nios) { printf "%-52s (only one side has it)\n", m; continue }
        rmin = 1e9; rmax = 0
        for (r = 1; r <= runs; r++) if (((m, "mac", r) in val) && ((m, "ios", r) in val) && val[m, "mac", r] > 0) {
          q = val[m, "ios", r] / val[m, "mac", r]; if (q < rmin) rmin = q; if (q > rmax) rmax = q
        }
        printf "%-52s %-26s %-26s %-8s %.2f-%.2f\n", m, sprintf("%.2f (%.2f-%.2f)", mm, mlo, mhi), sprintf("%.2f (%.2f-%.2f)", im, ilo, ihi), sprintf("%.2f", im / mm), rmin, rmax
      }
      printf "runs per side: %d\n", runs
    }
  ' $(ls "$OUT"/mac-r*.jsonl "$OUT"/mac-sec-r*.jsonl "$OUT"/ios-r*.jsonl 2>/dev/null) > "$OUT/ratio.txt"
  cat "$OUT/ratio.txt"
}

if [ "$ANALYSE_ONLY" = 1 ]; then
  [ -d "$OUT" ] || fail "--analyse-only needs an --out directory with the run's jsonl files"
  OUT="$(cd "$OUT" && pwd -P)"
  analyse
  exit 0
fi

command -v xcrun >/dev/null || fail "xcrun is needed (Xcode)."
mkdir -p "$OUT/logs"
OUT="$(cd "$OUT" && pwd -P)"
rm -f "$OUT"/mac-r*.jsonl "$OUT"/mac-sec-r*.jsonl "$OUT"/ios-r*.jsonl "$OUT/ratio.txt"
GRADLE_FLAGS="-Pkeliver.guestProfile -DRELEASE_SIGNING_ENABLED=false -Pkotlin.native.disableCompilerDaemon=true"

UDID=""
cleanup() {
  set +e
  if [ -n "$UDID" ]; then
    xcrun simctl shutdown "$UDID" >/dev/null 2>&1
    xcrun simctl delete "$UDID" >/dev/null 2>&1 && echo "$NAME: deleted simulator $UDID"
  fi
}
trap cleanup EXIT
trap 'exit 130' INT TERM

# 1. Build.
if [ "$BUILD" = 1 ]; then
  echo "$NAME: building the guest bundle and the native executable (Gradle; log in $OUT/logs/gradle.log)"
  # shellcheck disable=SC2086
  ( cd "$ROOT" && $GRADLE $GRADLE_FLAGS -Pkotlin.native.jvmArgs=-Xmx6g \
      :keliver-compose-gatea-profile:compileProductionExecutableKotlinJsZipline \
      :keliver-compose-gatea-profile-ios:linkB1RatioReleaseExecutableIosSimulatorArm64 ) > "$OUT/logs/gradle.log" 2>&1 \
    || { grep -E '^e: |What went wrong' -A4 "$OUT/logs/gradle.log" | head -30 >&2; fail "the build failed; see $OUT/logs/gradle.log"; }
fi
BUNDLE="$(dirname "$(find "$ROOT/keliver-compose-gatea-profile/build/zipline" -name manifest.zipline.json -path '*roduction*' | head -1)")"
[ -f "$BUNDLE/manifest.zipline.json" ] || fail "no production manifest under keliver-compose-gatea-profile/build/zipline"
KEXE="$(find "$ROOT/keliver-compose-gatea-profile-ios/build/bin/iosSimulatorArm64" -type f -name '*.kexe' -path '*elease*' -not -path '*.dSYM*' | head -1)"
[ -x "$KEXE" ] || fail "no release executable under keliver-compose-gatea-profile-ios/build/bin/iosSimulatorArm64"
BIN="$OUT/B1Ratio"
cp "$KEXE" "$BIN"
codesign --force --sign - "$BIN" >/dev/null 2>&1 || fail "ad-hoc signing $BIN failed"

# 2. A simulator of our own.
RUNTIME="$(xcrun simctl list runtimes available | grep '^iOS ' | tail -1 | sed 's/.* - //')"
# The newest iPhone type this runtime accepts (a newer Xcode lists types an older runtime refuses).
DEVTYPES="$(xcrun simctl list devicetypes | grep -E '^iPhone [0-9]+ \(' | sed 's/.*(\(.*\))$/\1/' | tail -r)"
[ -n "$RUNTIME" ] && [ -n "$DEVTYPES" ] || fail "no iOS runtime or iPhone device type"
DEVTYPE=""
for t in $DEVTYPES; do
  if UDID="$(xcrun simctl create "keliver-nf5-b1-$$" "$t" "$RUNTIME" 2>>"$OUT/logs/simctl-create.log")"; then DEVTYPE="$t"; break; fi
  UDID=""
done
[ -n "$DEVTYPE" ] || fail "simctl create failed for every iPhone type on $RUNTIME; see $OUT/logs/simctl-create.log"
echo "$NAME: created simulator $UDID ($DEVTYPE, $RUNTIME)"
xcrun simctl boot "$UDID"
xcrun simctl bootstatus "$UDID" -b > /dev/null

# 3. The runs. Odd rounds: the Mac's two runs, then the simulator. Even rounds: the simulator first,
# then the Mac's two runs, so a drift in the machine's load does not always fall on the same side.
SHELLS="simple+heavy+list"
SECTIONS="heavy+heavy-s2+heavy-s4+heavy-s6"
run_mac() {
  echo "$NAME: round $1: the Mac's JVM harness (b1, then b1sec)"
  # shellcheck disable=SC2086
  ( cd "$ROOT" && $GRADLE $GRADLE_FLAGS :keliver-compose-gatea-profile:profileQuickJs -PprofileOut="$OUT" \
      "-PprofileArgs=b1=1,heavy=0,shells=$SHELLS,warmup=$WARMUP,iterations=$ITER,label=mac-r$1" ) > "$OUT/logs/mac-r$1.log" 2>&1 \
    || fail "Mac run $1 failed; see $OUT/logs/mac-r$1.log"
  # shellcheck disable=SC2086
  ( cd "$ROOT" && $GRADLE $GRADLE_FLAGS :keliver-compose-gatea-profile:profileQuickJs -PprofileOut="$OUT" \
      "-PprofileArgs=b1sec=1,shells=$SECTIONS,warmup=$WARMUP,iterations=$ITER,label=mac-sec-r$1" ) > "$OUT/logs/mac-sec-r$1.log" 2>&1 \
    || fail "Mac sections run $1 failed; see $OUT/logs/mac-sec-r$1.log"
}
run_sim() {
  echo "$NAME: round $1: the simulator's native QuickJS"
  xcrun simctl spawn "$UDID" "$BIN" "$BUNDLE" "$OUT/ios-r$1.jsonl" \
    "shells=$SHELLS,sections=$SECTIONS,warmup=$WARMUP,iterations=$ITER" > "$OUT/logs/ios-r$1.log" 2>&1 \
    || { tail -20 "$OUT/logs/ios-r$1.log" >&2; fail "simulator run $1 failed; see $OUT/logs/ios-r$1.log"; }
  [ -s "$OUT/ios-r$1.jsonl" ] || fail "simulator run $1 wrote no lines"
}
for k in $(seq 1 "$RUNS"); do
  if [ $((k % 2)) = 1 ]; then
    run_mac "$k"
    run_sim "$k"
  else
    run_sim "$k"
    run_mac "$k"
  fi
done
{
  echo "# $(xcrun simctl list devices | grep "$UDID" | sed 's/^ *//; s/ (.*//'), $RUNTIME, runs $RUNS, warmup $WARMUP, iterations $ITER, $(sysctl -n machdep.cpu.brand_string)"
  grep -h 'QJS engine' "$OUT"/logs/mac-r1.log "$OUT"/logs/ios-r1.log | sed 's/^/# /'
} > "$OUT/header.txt"

# 4. The table.
cat "$OUT/header.txt"
analyse
echo "$NAME: results in $OUT/ratio.txt"
