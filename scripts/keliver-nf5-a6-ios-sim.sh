#!/usr/bin/env bash
#
# keliver-nf5-a6-ios-sim — NF5 A6's iOS arm, gate A-8, on an iOS simulator (docs/nf5-a6/README.md).
#
#   bash scripts/keliver-nf5-a6-ios-sim.sh [--out DIR] [--port PORT] [--runs N] [--debug] [--a5px]
#   bash scripts/keliver-nf5-a6-ios-sim.sh --analyse-only --out DIR   (re-runs only the analysis on DIR)
#
# What it does, from this checkout, prototype modules only (nothing is published), as
# scripts/keliver-gateb-ios-sim.sh does for Gate B:
#   1. builds the sample guest (core group) as a SIGNED Zipline bundle (a scratch key) and the Kotlin-only
#      simulator app (keliver-compose-gateb-sample-ios, -Pkeliver.gatebIos), release by default;
#   2. serves the bundle from 127.0.0.1:PORT (default 8495; never 8077, 8096 or 8478);
#   3. CREATES a simulator (the newest iOS runtime, an iPhone), boots it, installs the app;
#   4. process-cold launches (simctl terminate, 1 s, simctl launch) of the orders sample, each run
#      once unmeasured and then N times:
#      - alternating, per round: `native` (native Compose), `guest` (today's guest) and `cachedframe`
#        (the guest with the cached first frame, session `bench-user`: the round's frame was recorded
#        by the launch before; A6CachedFrameIos.kt);
#      - then, alternating, `guestnf` (the guest) and `noframe` (`cachedframe` with a new session every
#        launch, so the store deletes every frame first: gate A-4's "after a session change"), so the
#        run's order is not A-4's verdict;
#      After them, PXRUNS (--pxruns, default 5) `cfpx` launches (on by default; --no-a5px skips them)
#      capture every frame's pixels from the frame's first draw to the settled screen (px=; A-5), with
#      the first, settled and first bad images copied out as a5-<i>-frame|live|bad.png;
#   5. writes DIR/ios.txt (one line per measured launch: the arm, the launch, first-frame=<ms> and,
#      for the frame arms, the app's `a6 result` fields) and DIR/analysis.txt (docs/nf5-a6/analyse.sh:
#      gate A-8's lines and verdict; the phone's gates print NO DATA here);
#   6. deletes the simulator and stops the server, whatever happened.
# Exits non-zero if a launch did not draw or log its result, or a guest launch did not verify its
# manifest with the scratch key. The verdict is analysis.txt's, not the exit code. A simulator is not
# a phone: the Mac runs it, so the times are for ordering and comparing the arms here.
#
# Needs: macOS with Xcode (xcrun simctl, codesign), python3, JDK 17 for Gradle.
set -euo pipefail
NAME=keliver-nf5-a6-ios-sim
ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd -P)"
fail() { echo "$NAME: $*" >&2; exit 1; }

OUT="$ROOT/build/$NAME"; PORT=8495; RUNS=10; PXRUNS=5; FAULT=0; TYPE=release; A5PX=1; ANALYSE_ONLY=0
while [ $# -gt 0 ]; do
  case "$1" in
    --out) OUT="${2:?--out needs a directory}"; shift 2 ;;
    --port) PORT="${2:?--port needs a number}"; shift 2 ;;
    --runs) RUNS="${2:?--runs needs a number}"; shift 2 ;;
    --pxruns) PXRUNS="${2:?--pxruns needs a number}"; shift 2 ;;
    --debug) TYPE=debug; shift ;;
    --a5px) A5PX=1; shift ;;
    --no-a5px) A5PX=0; shift ;;
    --fault) FAULT=1; shift ;; # A-5's self-check: the cfpx launches draw the swap's later frames empty; A-8 must say NOT MET (A-5 pixels)
    --analyse-only) ANALYSE_ONLY=1; shift ;;
    -h|--help) sed -n '2,32p' "$0" | sed 's/^# \{0,1\}//'; exit 0 ;;
    *) echo "$NAME: unknown argument $1 (see --help)" >&2; exit 2 ;;
  esac
done
case "$PORT" in ''|*[!0-9]*) fail "--port must be a number" ;; esac
case "$RUNS" in ''|*[!0-9]*) fail "--runs must be a number" ;; esac
case "$PORT" in 8077|8096|8478) fail "port $PORT belongs to the owner's portal or the iOS CI relay; choose another" ;; esac

analyse() {
  N="$RUNS" NA5="$PXRUNS" sh "$ROOT/docs/nf5-a6/analyse.sh" "$OUT" > "$OUT/analysis.txt" 2>&1 || fail "the analysis failed; see $OUT/analysis.txt"
  sed -n '/^A-8/p' "$OUT/analysis.txt"
}

if [ "$ANALYSE_ONLY" = 1 ]; then
  [ -f "$OUT/ios.txt" ] || fail "--analyse-only needs an --out directory with ios.txt"
  OUT="$(cd "$OUT" && pwd -P)"
  analyse
  exit 0
fi

command -v xcrun >/dev/null || fail "xcrun is needed (Xcode)."
command -v python3 >/dev/null || fail "python3 is needed."
mkdir -p "$OUT/logs"
OUT="$(cd "$OUT" && pwd -P)"
# An earlier run's output would mix into this one's: remove it (only the names this script writes).
rm -f "$OUT/ios.txt" "$OUT/analysis.txt" "$OUT"/logs/*.log "$OUT"/a5-*.png
rm -f "$OUT"/*.rows

UDID=""; SERVER_PID=""
cleanup() {
  set +e
  if [ -n "$UDID" ]; then
    xcrun simctl terminate "$UDID" dev.keliver.gateb >/dev/null 2>&1
    xcrun simctl shutdown "$UDID" >/dev/null 2>&1
    xcrun simctl delete "$UDID" >/dev/null 2>&1 && echo "$NAME: deleted simulator $UDID"
  fi
  [ -n "$SERVER_PID" ] && kill "$SERVER_PID" 2>/dev/null && echo "$NAME: stopped the bundle server"
}
trap cleanup EXIT
trap 'exit 130' INT TERM

# 1. Build the bundle and the app.
echo "$NAME: building the guest bundle and the $TYPE app (Gradle; log in $OUT/logs/gradle.log)"
( cd "$ROOT" && ./gradlew --console=plain -Pkeliver.gatebIos -PgatebBuildType="$TYPE" -DRELEASE_SIGNING_ENABLED=false \
    -Pkotlin.native.disableCompilerDaemon=true -Pkotlin.native.jvmArgs=-Xmx6g \
    :keliver-compose-gateb-sample-guest:compileProductionExecutableKotlinJsZipline \
    :keliver-compose-gateb-sample-ios:assembleGateBApp ) > "$OUT/logs/gradle.log" 2>&1 \
  || { grep -E '^e: |What went wrong' -A4 "$OUT/logs/gradle.log" | head -30 >&2; fail "the build failed; see $OUT/logs/gradle.log"; }
BUNDLE="$(dirname "$(find "$ROOT/keliver-compose-gateb-sample-guest/build/zipline" -name manifest.zipline.json -path '*roduction*' | head -1)")"
[ -f "$BUNDLE/manifest.zipline.json" ] || fail "no production manifest under keliver-compose-gateb-sample-guest/build/zipline"
grep -q '"gateb-ed25519"' "$BUNDLE/manifest.zipline.json" || fail "the manifest is not signed with the scratch key"
APP="$ROOT/keliver-compose-gateb-sample-ios/build/gateb/$TYPE/GateB.app"
[ -x "$APP/GateB" ] || fail "no app at $APP"
codesign --force --sign - "$APP" >/dev/null 2>&1 || fail "ad-hoc signing $APP failed"

# 2. Serve it.
python3 -I -m http.server "$PORT" --bind 127.0.0.1 --directory "$BUNDLE" > "$OUT/logs/server.log" 2>&1 &
SERVER_PID=$!
MANIFEST="http://127.0.0.1:$PORT/manifest.zipline.json"
for _ in $(seq 1 50); do curl -sf -m 1 -o /dev/null "$MANIFEST" && break; sleep 0.2; done
curl -sf -m 2 -o /dev/null "$MANIFEST" || fail "the bundle server did not answer on $PORT (is the port taken?)"
kill -0 "$SERVER_PID" 2>/dev/null || { cat "$OUT/logs/server.log" >&2; SERVER_PID=""; fail "the bundle server exited (port $PORT taken?)"; }

# 3. A simulator of our own.
read -r RUNTIME DEVTYPE DEVNAME < <(xcrun simctl list -j runtimes devicetypes | python3 -I -c '
import json, sys
d = json.load(sys.stdin)
ios = [r for r in d["runtimes"] if r.get("platform") == "iOS" and r.get("isAvailable")]
if not ios: sys.exit("no available iOS runtime")
r = max(ios, key=lambda r: tuple(int(x) for x in r["version"].split(".")))
supported = {t["identifier"]: t["name"] for t in r.get("supportedDeviceTypes", [])} or {t["identifier"]: t["name"] for t in d["devicetypes"]}
phones = [i for i, n in supported.items() if n.startswith("iPhone") and "Pro" not in n and "Plus" not in n and "Max" not in n and " e" not in n and "SE" not in n]
phones = phones or [i for i, n in supported.items() if n.startswith("iPhone")]
pick = sorted(phones)[-1]
print(r["identifier"], pick, supported[pick].replace(" ", "_"))
') || fail "no iOS runtime or iPhone device type"
UDID="$(xcrun simctl create "keliver-nf5-a6-$$" "$DEVTYPE" "$RUNTIME")" || fail "simctl create failed"
echo "$NAME: created simulator $UDID (${DEVNAME//_/ }, $RUNTIME)"
xcrun simctl boot "$UDID"
xcrun simctl bootstatus "$UDID" -b > /dev/null
xcrun simctl ui "$UDID" appearance light >/dev/null 2>&1 || true
xcrun simctl install "$UDID" "$APP"

# One process-cold launch; prints the line ios.txt gets (without the arm and the launch number).
# native/guest wait for the first-frame line; cachedframe waits for the arm's `a6 result` line too.
launch() { # mode tag [session] [px]
  local log="$OUT/logs/$2.log" line ms result
  xcrun simctl terminate "$UDID" dev.keliver.gateb >/dev/null 2>&1 || true
  sleep 1
  : > "$log"
  # The pixel capture (every frame, on the main thread) is only in its own launches: never a timed one.
  if [ "$1" = cachedframe ] && [ "${4:-}" = px ]; then
    SIMCTL_CHILD_GATEB_LOG="$log" SIMCTL_CHILD_GATEB_A5PX=1 SIMCTL_CHILD_GATEB_A6FAULT="$FAULT" xcrun simctl launch "$UDID" dev.keliver.gateb "$1" orders "$MANIFEST" "${3:-bench-user}" >/dev/null
  else
    SIMCTL_CHILD_GATEB_LOG="$log" xcrun simctl launch "$UDID" dev.keliver.gateb "$1" orders "$MANIFEST" "${3:-bench-user}" >/dev/null
  fi
  for _ in $(seq 1 300); do
    line="$(grep -m1 'GATEB first-frame' "$log" || true)"
    if [ -n "$line" ]; then
      ms="$(printf '%s\n' "$line" | sed -n "s/.*GATEB first-frame mode=$1 ms=\([0-9][0-9]*\)\$/\1/p")"
      [ -n "$ms" ] || break
      if [ "$1" != cachedframe ]; then echo "first-frame=$ms"; return 0; fi
      result="$(grep -m1 'GATEB a6 result' "$log" || true)"
      if [ -n "$result" ]; then echo "first-frame=$ms ${result#*GATEB a6 result }"; return 0; fi
    fi
    grep -q 'codeLoadFailed\|uncaughtException\|manifestParseFailed\|unknownWidget' "$log" && break
    sleep 0.2
  done
  echo "$NAME: launch $2 ($1) did not finish; its log:" >&2; cat "$log" >&2; return 1
}
check_guest_log() { # tag
  local log="$OUT/logs/$1.log"
  grep -q 'manifestVerified key=gateb-ed25519 ' "$log" || { cat "$log" >&2; fail "$1: the manifest was not verified with the scratch key"; }
  grep -q 'codeLoadSuccess' "$log" || { cat "$log" >&2; fail "$1: no codeLoadSuccess"; }
  ! grep -q 'unknownWidget' "$log" || { cat "$log" >&2; fail "$1: an unknown widget"; }
}

# 4. The arms. Launch 0 of each is unmeasured (the first cachedframe launch records the frame).
: > "$OUT/ios.txt"
for i in $(seq 0 "$RUNS"); do
  for arm in native guest cachedframe; do
    r="$(launch "$arm" "$arm-$i")" || fail "launch $i ($arm) failed"
    [ "$arm" = native ] || check_guest_log "$arm-$i"
    name=$arm; [ "$arm" = cachedframe ] && name=cf
    echo "$NAME: $name $i ${r//first-frame=/firstFrame=}"
    [ "$i" = 0 ] || echo "$name $i ${r//first-frame=/firstFrame=}" >> "$OUT/ios.txt"
  done
done
# A-5's pixels: their own launches (arm cfpx: the capture is on the main thread every frame, so no
# timed launch carries it), reading the frame the rounds above left (session bench-user). Each
# launch's images are copied out with its number.
if [ "$A5PX" = 1 ]; then
  DATA="$(xcrun simctl get_app_container "$UDID" dev.keliver.gateb data)" || fail "no data container for the app"
  for i in $(seq 1 "$PXRUNS"); do
    rm -f "$DATA"/Documents/a5-*.png "$DATA"/Documents/a5f-*.png
    r="$(launch cachedframe "cfpx-$i" bench-user px)" || fail "launch $i (cfpx) failed"
    check_guest_log "cfpx-$i"
    echo "$NAME: cfpx $i ${r//first-frame=/firstFrame=}"
    echo "cfpx $i ${r//first-frame=/firstFrame=}" >> "$OUT/ios.txt"
    for p in frame live bad; do
      cp "$DATA/Documents/a5-$p.png" "$OUT/a5-$i-$p.png" 2>/dev/null || true
      cp "$DATA/Documents/a5f-$p.png" "$OUT/a5f-$i-$p.png" 2>/dev/null || true
    done
  done
fi
# A-4: the guest (today) and the no-frame launch alternate, so the order of the run is not the verdict.
for i in $(seq 0 "$RUNS"); do
  r="$(launch guest "guestnf-$i")" || fail "launch $i (guestnf) failed"
  check_guest_log "guestnf-$i"
  echo "$NAME: guestnf $i ${r//first-frame=/firstFrame=}"
  [ "$i" = 0 ] || echo "guestnf $i ${r//first-frame=/firstFrame=}" >> "$OUT/ios.txt"
  r="$(launch cachedframe "noframe-$i" "nf$i")" || fail "launch $i (noframe) failed"
  check_guest_log "noframe-$i"
  echo "$NAME: noframe $i ${r//first-frame=/firstFrame=}"
  [ "$i" = 0 ] || echo "noframe $i ${r//first-frame=/firstFrame=}" >> "$OUT/ios.txt"
done
xcrun simctl terminate "$UDID" dev.keliver.gateb >/dev/null 2>&1 || true
echo "# ${DEVNAME//_/ }, ${RUNTIME##*.}, $TYPE, runs $RUNS, a5px $A5PX" >> "$OUT/ios.txt"

# 5. The analysis (gate A-8 only here).
analyse
echo "$NAME: results in $OUT/ios.txt and $OUT/analysis.txt"
