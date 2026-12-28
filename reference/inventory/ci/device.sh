#!/usr/bin/env bash
#
# On a running emulator or device, after ci/prepare.sh:
#   1. the development route on the GENERIC host from the tools bundle: E1-E10
#   2. D14: a layout edit through the relay, a surgical diff, logic/ untouched,
#      and the rebuilt screen on the device (D2, D3)
#   3. production on the app's OWN host: signed v1, repeated actions, signed v2,
#      a bundle signed by another key rejected, and recovery (P2-P7). The
#      relay is the published tools release's, which serves no
#      bundles/index.json, so the host's fallback to /bundles/latest is shown.
#   4. W3/W4, the static route with no relay (ci/w3/android-static.sh): S2,
#      S4-S17 against a static HTTPS server fed only by keliver-publish
#   5. W2, the host embedded in an existing app (ci/w2/android-embed.sh): X1-X11
#   6. W5, an update applied on resume (ci/w5/android-update.sh): U1
#   6b. WS6, crash rollback (ci/ws6/android-crash.sh): C1-C8
#   7. M0, timing marks (ci/m0/android-timing.sh): T1-T2
#   8. W8, a signing-key rotation (ci/w8/android-rotation.sh): K1-K8
# On the local-maven route (prepare.sh's; ci/local-maven/route.sh) the libraries are this
# checkout's: 1 and D3 are skipped (the generic development host is on the 0.4 line), 3 also
# checks that the host logged this checkout's keliver-treehouse-host version, then MS4-04's
# schema-mismatch report runs (ci/ms4-04/android-mismatch.sh: S1-S4), and 4-8 are skipped.
#
#   ci/device.sh <work-dir> <evidence-dir> [serial]
#
# Checks, not a demo: the E, D2-D3 and P2-P6 rows of EXPECTATIONS.md are asserted
# here on the device's own view hierarchy or log (D1 and P1's key comparison are
# in prepare.sh), and the exit status is non-zero if any fails.
#
# DEVICE SCREENSHOTS are taken too (shot, below) and checked for being a picture
# at all. On an image whose captures are pictures (google_apis, CI's default
# since 2026-11-10) the workflow sets KELIVER_SHOTS_MUST_BE_VALID=1 and each
# device screencap counts: VALID passes, BLANK fails (D14's screenshot leg).
# Otherwise (aosp_atd, whose captures were always black) they stay visual
# evidence outside the count, recorded in shots.results. VALID says a frame was
# drawn, not that it is right; what it shows is for a person to look at.
set -uo pipefail

HERE="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd -P)"
REPO="$(cd "$HERE/../../.." && pwd -P)"
WORK="$(cd "${1:?usage: $0 <work-dir> <evidence-dir> [serial]}" && pwd -P)"
EV="$(mkdir -p "${2:?}" && cd "$2" && pwd -P)"
SERIAL="${3:-$(adb devices | awk 'NR>1 && $2=="device" {print $1; exit}')}"
[ -n "$SERIAL" ] || { echo "no adb device" >&2; exit 2; }
# shellcheck source=/dev/null
unset RELAY_PORT LIBRARIES LOCAL_VERSION PORTAL   # only the work dir says which port, libraries and relay its app was built for
. "$WORK/env"   # APP, KP, STORE, APK, PROD_ID, W3_PUBLISH, W3_TLS, W3_APK, W3_BRIDGED, DEVICE_KIND, HOST_ADDR, RELAY_PORT, LIBRARIES, LOCAL_VERSION, PORTAL
# prepare.sh's route: the libraries from Maven Central, or (local-maven) this checkout's at
# LOCAL_VERSION, whose keliver-treehouse-host logs one line naming that version when a host starts
# (HostBuild.kt). A work dir from before the route has no LIBRARIES line: Maven Central.
LIBRARIES="${LIBRARIES:-central}"
# The relay prepare.sh used: the zip's keliver-portal, or this checkout's on the local-maven route.
PORTAL="${PORTAL:-$KP/keliver-portal}"
# W7: what prepare.sh built the hosts for (KELIVER_DEVICE there). A work dir
# from before W7 has neither line: it was built for the emulator.
DEVICE_KIND="${DEVICE_KIND:-emulator}"; HOST_ADDR="${HOST_ADDR:-10.0.2.2}"
# prepare.sh's KELIVER_RELAY_PORT (a work dir from before it has no line: 8077).
RELAY_PORT="${RELAY_PORT:-8077}"
export KP JAVA_TOOL_OPTIONS="${JAVA_TOOL_OPTIONS:-} -Duser.home=$WORK/home"
unset PORTAL_STORE KELIVER_USE_MAVEN_LOCAL

# Two different apps: the tools bundle's generic DEVELOPMENT host, and this
# app's own scaffolded PRODUCTION host (host-android/, built by prepare.sh).
PKGID=dev.keliver.portaldevice
ACT="$PKGID/dev.keliver.portaldevice.host.MainActivity"
HOST_TAG=KeliverHost
pass=0; fail=0
ok(){ printf '  PASS  %s\n' "$1"; pass=$((pass+1)); echo "PASS $1" >> "$EV/device.results"; }
bad(){ printf '  FAIL  %s\n' "$1"; fail=$((fail+1)); echo "FAIL $1" >> "$EV/device.results"; }
# Not run on this kind of device, and why; never counted as a pass.
skip(){ printf '  SKIP  %s\n' "$1"; echo "SKIP $1" >> "$EV/device.results"; }
sha256(){ if command -v sha256sum >/dev/null 2>&1; then sha256sum "$@"; else shasum -a 256 "$@"; fi; }
# shellcheck source=start-lines.sh
. "$HERE/start-lines.sh"  # took_release, cache_start_after_failed_lookup, lookups_in: either start policy
# shellcheck source=anr-dump.sh
. "$HERE/anr-dump.sh"  # anr_dump: a uiautomator dump that taps "Wait" on the system's ANR dialog (W2, W3)
# shellcheck source=emulator-health.sh
. "$HERE/emulator-health.sh"  # emulator_ready, stop_if_hung: a hung emulator is restarted once, then ends the run
# shellcheck source=launch-wait.sh
. "$HERE/launch-wait.sh"  # relay_warm, before the production host's first launch
: > "$EV/device.results"
# The route prepare.sh took (its route.txt), named in these results too.
[ -f "$EV/route.txt" ] && echo "ROUTE $(cat "$EV/route.txt")" >> "$EV/device.results"
out="$(bash "$HERE/start-lines-test.sh" 2>&1)" && ok "harness: $out" || bad "harness: $out"
out="$(python3 -I "$HERE/nf5/browse_log_test.py" 2>&1)" && ok "harness: $out" || bad "harness: $out"
out="$(python3 -I "$HERE/nf5/cached_start_log_test.py" 2>&1)" && ok "harness: $out" || bad "harness: $out"
out="$(python3 -I "$HERE/anr_dialog_test.py" 2>&1)" && ok "harness: anr_dialog_test.py" || bad "harness: anr_dialog_test.py: $(tail -8 <<<"$out")"
out="$(bash "$HERE/emulator-health-test.sh" 2>&1)" && ok "harness: $out" || bad "harness: $out"
read_screen(){ python3 "$HERE/drive.py" "$SERIAL" "$EV" "$@"; }
# drive.py's exit status is its failure count; fold its checks into ours. 120: System UI hung, and the
# run ends in drive (a caller that sends the output to a file uses read_screen and stop_if_hung, so that
# the line that says so is not lost in that file).
drive(){ local rc; read_screen "$@"; rc=$?; stop_if_hung "$rc"; return "$rc"; }
fold(){ local label="$1" rc="$2"; [ "$rc" -eq 0 ] && ok "$label" || bad "$label ($rc failed checks)"; }
# D14's "device render screenshot", two ways: the device's own screencap, and
# the emulator's host-side capture (on a headless emulator screencap has returned
# black frames before, run 34669956183). Each is checked by shot.py.
shot(){  # $1 = label
  local f="$EV/shot-$1-screencap.png" d="$EV/shot-$1-emulator.d" g
  adb -s "$SERIAL" exec-out screencap -p > "$f" 2>/dev/null
  local v; v="$(python3 "$HERE/shot.py" "$f")"
  printf '%s screencap %s\n' "$1" "$v" | tee -a "$EV/shots.results"
  if [ "${KELIVER_SHOTS_MUST_BE_VALID:-0}" = 1 ]; then
    case "$v" in
      *VALID) ok "D14 screenshot $1: the device's screencap is a picture ($v)" ;;
      *) bad "D14 screenshot $1: the device's screencap is not a picture ($v)" ;;
    esac
  fi
  [ "$IS_EMU" = 1 ] || return 0   # the host-side capture exists only on an emulator
  mkdir -p "$d"
  adb -s "$SERIAL" emu screenrecord screenshot "$d" > "$d.log" 2>&1
  g="$(ls "$d"/*.png 2>/dev/null | head -1)"
  if [ -n "$g" ]; then
    mv "$g" "$EV/shot-$1-emulator.png"
    printf '%s emulator %s\n' "$1" "$(python3 "$HERE/shot.py" "$EV/shot-$1-emulator.png")" | tee -a "$EV/shots.results"
  else
    printf '%s emulator NONE: %s\n' "$1" "$(tr '\n' ' ' < "$d.log")" | tee -a "$EV/shots.results"
  fi
  rm -rf "$d"
}

. "$REPO/scripts/keliver-test-isolation-guard.sh"
SERVE_PID=""
REVERSED=""; ROTATION=""; STAY_ON=""
# The relay's OWN output (its "portal-server: … failed" lines and stack traces) is the launcher's
# server.log, in the run folder the launcher's relay-*.log names ("Logs → <dir>"), not in the relay-*.log
# itself, which is only the launcher's banner. Keep a copy beside it, as relay-*.server.log (2026-12-22: a
# /reports 500 left no trace in the evidence).
relay_server_log(){  # $1 = a launcher log (relay-*.log)
  local d; d="$(sed -n 's/^ *Logs *→ *//p' "$1" 2>/dev/null | head -1)"
  if [ -n "$d" ] && [ -f "$d/server.log" ]; then cp "$d/server.log" "${1%.log}.server.log"; fi
  return 0
}
cleanup(){ [ -n "$SERVE_PID" ] && kill "$SERVE_PID" 2>/dev/null
  for l in "$EV"/relay-A-1.log "$EV"/relay-A-2.log "$EV"/relay-B.log "$EV"/relay-A-ms4-04.log; do relay_server_log "$l"; done
  # W7: undo what this run changed on a phone: its adb reverse ports, and the
  # auto-rotate setting the rotation checks switch off.
  for port in $REVERSED; do adb -s "$SERIAL" reverse --remove "tcp:$port" >/dev/null 2>&1; done
  [ -n "$ROTATION" ] && adb -s "$SERIAL" shell settings put system accelerometer_rotation "$ROTATION" >/dev/null 2>&1
  [ -n "$STAY_ON" ] && adb -s "$SERIAL" shell settings put global stay_on_while_plugged_in "$STAY_ON" >/dev/null 2>&1
  for a in "$APP" "$WORK/foreign/inventory"; do
  [ -d "$a" ] && ( cd "$a" && "$PORTAL" stop . >/dev/null 2>&1 ); done; return 0; }
trap cleanup EXIT

portal_up(){  # $1 app, $2 log
  keliver_require_isolated_store "$WORK" "$1" >> "$EV/guard.log" 2>&1 || { bad "isolation guard refused $1"; return 1; }
  # A relay this run did not start would answer every check below, and take
  # its edits and publishes: refuse a port that still answers after 20 s.
  local free=0
  for _ in $(seq 1 10); do curl -s -m 2 -o /dev/null "http://localhost:$RELAY_PORT/devstate" || { free=1; break; }; sleep 2; done
  # Stop the run: every check after this would edit and publish through it.
  [ "$free" = 1 ] || { bad ":$RELAY_PORT already answers: a relay this run did not start (stop it, or run prepare.sh again with another KELIVER_RELAY_PORT)"; echo "device: passed $pass, failed $fail"; exit 1; }
  ( cd "$1" && nohup "$PORTAL" --no-editor-build . > "$2" 2>&1 & )
  for _ in $(seq 1 60); do curl -sf -m 2 -o /dev/null http://localhost:$RELAY_PORT/devstate && return 0; sleep 3; done
  return 1
}
portal_down(){ ( cd "$1" && "$PORTAL" stop . >/dev/null 2>&1 ); sleep 3; }
launch(){  # $1 = dev|prod ; $2 = logcat file
  rm -f "$(slow_log "$2")"
  launch_once "$@"
  # A lookup or a download slower than 3 s shows the stored release for that start, and the newer one at the next
  # (docs/DEVICE_HOST.md, "Start policy"). On a slow emulator that is not what a step tests: one more start, noted.
  if [ "$1" = prod ] && start_again "$2"; then
    echo "    $(basename "$2"): the server was slower than 3 s, so this start showed the stored release; starting once more" | tee -a "$EV/android.retries"
    mv "$2" "$(slow_log "$2")"
    launch_once "$@"
  fi
}
launch_once(){
  adb -s "$SERIAL" logcat -c || true
  adb -s "$SERIAL" shell am force-stop "$PKGID"
  adb -s "$SERIAL" shell am force-stop "$PROD_ID"
  # The production host is production-only: a plain launcher start.
  if [ "$1" = prod ]; then
    # Its launcher activity, as the device resolves it — not a guess that the
    # application id equals the Kotlin package. (`am start -p <pkg>` with only
    # MAIN/LAUNCHER was accepted and started nothing: run 36621274110.)
    local cmp
    cmp="$(adb -s "$SERIAL" shell cmd package resolve-activity --brief -a android.intent.action.MAIN \
      -c android.intent.category.LAUNCHER "$PROD_ID" | tr -d '\r' | tail -1)"
    echo "    launching $cmp"
    adb -s "$SERIAL" shell am start -n "$cmp" >/dev/null
  else adb -s "$SERIAL" shell am start -n "$ACT" >/dev/null; fi
  sleep 15
  adb -s "$SERIAL" logcat -d -v threadtime > "$2"
}
serve_up(){
  ( cd "$APP" && ./gradlew serveDevelopmentZipline --console=plain > "$EV/serve-$1.log" 2>&1 ) &
  SERVE_PID=$!
  for _ in $(seq 1 60); do curl -sf -m 3 -o /dev/null http://localhost:8080/manifest.zipline.json && return 0; sleep 5; done
  return 1
}
serve_down(){
  [ -n "$SERVE_PID" ] && kill "$SERVE_PID" 2>/dev/null; pkill -f serveDevelopmentZipline 2>/dev/null; SERVE_PID=""
  # A server still answering would hand the host the PREVIOUS bundle.
  for _ in $(seq 1 30); do curl -sf -m 2 -o /dev/null http://localhost:8080/manifest.zipline.json || return 0; sleep 2; done
  bad "the previous bundle server is still answering on :8080"
}

echo "==> device $SERIAL: api $(adb -s "$SERIAL" shell getprop ro.build.version.sdk | tr -d '\r'), abi $(adb -s "$SERIAL" shell getprop ro.product.cpu.abi | tr -d '\r')"
# W7: is this an emulator? Kept as evidence with the device's identity; the
# hosts must have been built for it (10.0.2.2 exists only on an emulator).
prop(){ adb -s "$SERIAL" shell getprop "$1" | tr -d '\r'; }
IS_EMU=0
{ [ "$(prop ro.kernel.qemu)" = 1 ] || [ "$(prop ro.boot.qemu)" = 1 ]; } && IS_EMU=1
case "$SERIAL:$(prop ro.hardware)" in emulator-*|*:ranchu|*:goldfish) IS_EMU=1 ;; esac
{ echo "serial=$SERIAL"; echo "emulator=$IS_EMU"; echo "route=$DEVICE_KIND (hosts built for $HOST_ADDR)"
  for k in ro.product.manufacturer ro.product.model ro.product.cpu.abi ro.build.version.release \
           ro.build.version.sdk ro.build.fingerprint ro.build.type; do echo "$k=$(prop "$k")"; done
} > "$EV/device-facts.txt"
sed 's/^/    /' "$EV/device-facts.txt"
if [ "$DEVICE_KIND" = emulator ] && [ "$IS_EMU" = 0 ]; then
  bad "W7: $SERIAL is not an emulator, but the hosts were built for 10.0.2.2; run prepare.sh again with KELIVER_DEVICE=physical"
  echo "device: passed $pass, failed $fail"; exit 1
fi
if [ "$DEVICE_KIND" = physical ]; then
  [ "$IS_EMU" = 1 ] && echo "    NOTE: the physical-device route on an EMULATOR: a rehearsal, not a physical-device run"
  # The hosts reach this machine as 127.0.0.1: the relay (:$RELAY_PORT) and the static
  # HTTPS servers (:8443, :8444 for W5's L rows, :8445 for its LV rows), each
  # through the adb connection.
  for port in $RELAY_PORT 8443 8444 8445; do
    adb -s "$SERIAL" reverse "tcp:$port" "tcp:$port" >/dev/null && REVERSED="$REVERSED $port" \
      && ok "W7: adb reverse tcp:$port (the device reaches this machine's :$port as 127.0.0.1:$port)" \
      || bad "W7: adb reverse tcp:$port failed"
  done
  ROTATION="$(adb -s "$SERIAL" shell settings get system accelerometer_rotation | tr -d '\r')"
  # The checks read the screen (uiautomator): keep it on while on USB, wake it,
  # and dismiss a swipe lock screen (a PIN or pattern needs a person; set the
  # lock to None or Swipe for the session: docs/DEVICE_PROOF.md).
  STAY_ON="$(adb -s "$SERIAL" shell settings get global stay_on_while_plugged_in | tr -d '\r')"
  adb -s "$SERIAL" shell svc power stayon usb >/dev/null 2>&1
  adb -s "$SERIAL" shell input keyevent KEYCODE_WAKEUP >/dev/null 2>&1
  adb -s "$SERIAL" shell wm dismiss-keyguard >/dev/null 2>&1
  # Best effort: Android versions print the keyguard state differently, so no
  # warning does not prove the phone is unlocked.
  [ "$(adb -s "$SERIAL" shell dumpsys window 2>/dev/null | grep -cE 'mDreamingLockscreen=true|isKeyguardShowing=true|mShowingLockscreen=true|mKeyguardShowing=true|keyguardShowing=true')" = 0 ] \
    || echo "    WARNING: the lock screen still shows; unlock the phone, or the screen checks will fail"
  # The debug key is per work dir (every JVM's user.home is inside it), so hosts
  # from an earlier run, or a release-signed build, would refuse `install -r`
  # (INSTALL_FAILED_UPDATE_INCOMPATIBLE). Start this phone clean.
  for id in "$PROD_ID" "${W2_ID:-com.example.existing}"; do adb -s "$SERIAL" uninstall "$id" >/dev/null 2>&1; done
fi

# Before the first check on the screen: an emulator whose System UI hangs is started again, once.
emulator_ready

# --- 1. the development route on the generic host ----------------------------
echo "--- 1. development route (generic host from the tools bundle)"
# The generic development host has http://10.0.2.2:8080 compiled in (portal-
# device-android), so on a phone it cannot reach this machine: not run there.
DEV_ROUTE=1; NO_DEV_WHY="the generic development host reaches only 10.0.2.2 (an emulator's address); physical-device route"
[ "$DEVICE_KIND" = physical ] && DEV_ROUTE=0
# local-maven: that host is the tools zip's, built on the 0.4 line (upstream Zipline, QuickJS 2021);
# this guest is on the 0.5 line (the fork, Long as a BigInt). Production (section 3) runs it on
# this checkout's libraries instead.
[ "$LIBRARIES" = local-maven ] && DEV_ROUTE=0 \
  && NO_DEV_WHY="the tools zip's generic development host is on the 0.4 line and this guest on the 0.5 line (local-maven route); section 3 runs it on this checkout's host"
if [ "$DEV_ROUTE" = 1 ]; then
adb -s "$SERIAL" uninstall "$PKGID" >/dev/null 2>&1 || true
"$KP/keliver-install-device-host.sh" --serial "$SERIAL" > "$EV/install-dev-host.log" 2>&1 \
  && ok "the bundle's installer installed the generic development host" || bad "the development host did not install"
grep -iE 'sha256|checksum' "$EV/install-dev-host.log" | sed 's/^/    /'
serve_up v1 && ok "serveDevelopmentZipline is serving the app" || bad "the bundle server never answered"
emulator_ready 8080 /manifest.zipline.json
launch dev "$EV/logcat-dev-1.txt"
grep -q "mode=dev" "$EV/logcat-dev-1.txt" && ok "the generic host entered the development path" || bad "no development path in the log"
drive dev Inventory E; fold "E1-E10 on the development route" $?
shot E-end
else
  skip "E1-E10: $NO_DEV_WHY"
fi

# --- 2. D14: edit through the relay, rebuild, observe ------------------------
echo "--- 2. D14 layout edit"
portal_up "$APP" "$EV/relay-A-1.log" && ok "the relay for this app is up" || bad "the relay did not start"
( cd "$APP/src/jsMain/kotlin/logic" && sha256 *.kt ) > "$EV/logic-before.sha256"
( cd "$APP" && git status --porcelain ) > "$EV/git-status-before-edit.txt"
V="$(curl -sf "http://localhost:$RELAY_PORT/doc?project=default&screen=inventory" | python3 -c 'import json,sys; print(json.load(sys.stdin)["version"])')"
# The size edit, in the shape the screen's code takes: target 2 is a StyledText on every leg. The legacy
# one and the ported route's app component (MS4-32 slice 3b; recipe `fontSize: Int`) both have an Int
# fontSize, so the literal is an Int. (Before 3b the ported route's target was the generated Text, whose
# TextUnit fontSize is a "c" literal of its wire JSON text, "30sp"; the relay refuses that on an Int
# parameter: "its properties would read differently".)
FS_LIT='{"kind": "dev.keliver.portal.document.PropValue.Lit", "tag": "i", "i": 30}'; FS_SRC='fontSize = 30,'
cat > "$WORK/op-title.json" <<EOF
{"baseVersion": $V, "envelope": {"session": "reference-app", "atMillis": 0}, "ops": [
 {"kind": "dev.keliver.portal.document.DocOp.SetProp", "target": 2, "name": "text",
  "value": {"kind": "dev.keliver.portal.document.PropValue.Lit", "tag": "s", "s": "Stockroom"}},
 {"kind": "dev.keliver.portal.document.DocOp.SetProp", "target": 2, "name": "fontSize",
  "value": $FS_LIT}]}
EOF
curl -s -X POST --data-binary @"$WORK/op-title.json" "http://localhost:$RELAY_PORT/ops?project=default&screen=inventory" > "$EV/ops-title.json"
grep -q '"ok":true' "$EV/ops-title.json" && ok "D2: the relay applied the title edit: $(cat "$EV/ops-title.json")" || bad "D2: the edit was rejected: $(cat "$EV/ops-title.json")"
sleep 3
( cd "$APP" && git diff -- src/jsMain/kotlin/screens/inventory.kt ) > "$EV/d14-screen.diff"
( cd "$APP" && git diff --numstat ) > "$EV/d14-numstat.txt"
( cd "$APP" && git status --porcelain ) > "$EV/git-status-after-edit.txt"
cat "$EV/d14-screen.diff" | sed 's/^/    /'
[ "$(cat "$EV/d14-numstat.txt")" = "$(printf '2\t2\tsrc/jsMain/kotlin/screens/inventory.kt')" ] \
  && ok "D2: the source change is 2 lines in screens/inventory.kt and nothing else tracked" \
  || bad "D2: unexpected change set: $(tr '\n' ';' < "$EV/d14-numstat.txt")"
grep -q '^+      text = "Stockroom",' "$EV/d14-screen.diff" && grep -qF "+      $FS_SRC" "$EV/d14-screen.diff" \
  && ok "D2: the diff is exactly the title text and size" || bad "D2: the diff is not the edit"
grep -q 'Compiled_inventory.kt' "$EV/git-status-after-edit.txt" && ok "D2: the Compiled_inventory.kt stamp appeared" || bad "D2: no version stamp"
( cd "$APP/src/jsMain/kotlin/logic" && sha256 *.kt ) > "$EV/logic-after.sha256"
cmp -s "$EV/logic-before.sha256" "$EV/logic-after.sha256" \
  && ok "D2: every file under logic/ is byte-identical after the edit" || bad "D2: logic/ changed"
if [ "$DEV_ROUTE" = 1 ]; then
serve_down; serve_up v2 && ok "rebuilt and serving the edited app" || bad "the rebuilt bundle was not served"
launch dev "$EV/logcat-dev-2.txt"
drive title Stockroom D3; fold "D3: the device shows the edited title" $?
shot D3-stockroom
# D3's other half: the behaviour is unchanged after the edit — E1-E10 again,
# on the rebuilt bundle, with the new title.
drive dev Stockroom D3E; fold "D3: E1-E10 unchanged after the edit" $?
serve_down
elif [ "$LIBRARIES" = local-maven ]; then
  skip "D3: shown on the development host ($NO_DEV_WHY); P4 below shows the edit, signed, in production"
else
  skip "D3: shown on the development host, which a phone cannot reach (P4 below shows the edit, signed, in production)"
fi

# --- 3. production on this app's own host ------------------------------------
echo "--- 3. production"
adb -s "$SERIAL" uninstall "$PKGID" >/dev/null 2>&1 || true
adb -s "$SERIAL" install -r "$APK" > "$EV/install-prod-host.log" 2>&1 \
  && ok "installed the production host $(cut -d' ' -f1 < "$EV/production-host.apk.sha256")" || bad "the production host did not install"
PUB="$(cat "$EV/app-public-key.hex")"
# P2: only v1 (title Inventory) is published, although the SOURCE now says
# Stockroom, so a screen reading Inventory is the signed bundle, not the source.
p2_get(){  # $1 = path, $2 = file: print and keep the HTTP status and the body (an empty file said nothing)
  local code; code="$(curl -s -m 30 -o "$2" -w '%{http_code}' "http://localhost:$RELAY_PORT$1")"
  echo "    GET $1: HTTP $code: $(head -c 400 "$2" | tr '\n' ' ')"
  { echo "HTTP $code"; cat "$2"; } > "$2.status.txt"
  [ "$code" = 200 ]
}
p2_get "/bundles/latest?widgetVersion=1&caps=" "$EV/latest-p2.json" || echo "    (/bundles/latest serves hosts of tools 0.3.7 and earlier: 404 is right for a bundle that only newer hosts can load, as on the local-maven route)"
p2_get "/bundles/index.json" "$EV/index-p2.json" || echo "    (/bundles/index.json is not 200: 404 is a relay without an index; anything else is the relay's failure)"
relay_server_log "$EV/relay-A-1.log"
# The production host looks its bundle up ONCE at its first start, with a 5 s connect
# timeout, and a fresh emulator's route to the host machine can come up a minute after
# adb answers (run 47569830849, 2026-12-05: "failed to connect to /10.0.2.2 (port 8077)
# after 5000ms", P2 failed; every later launch reached the relay). So, on the emulator
# route only, wait up to 60 s until the DEVICE can reach the relay's address before the
# first launch; if it cannot, start the emulator again once, and stop the run if that did not
# help (emulator-health.sh). No check's meaning or threshold changes.
emulator_ready "$RELAY_PORT" /devstate
# The relay itself must answer its index quickly too (launch-wait.sh, relay_warm).
relay_warm "http://localhost:$RELAY_PORT/bundles/index.json" | tee "$EV/relay-first-index.txt"
launch prod "$EV/logcat-prod-v1.txt"
adb -s "$SERIAL" shell pm list packages | tr -d '\r' | grep -qx "package:$PROD_ID" \
  && ok "P1: the production host is its own app ($PROD_ID), not the generic development host" \
  || bad "P1: $PROD_ID is not installed"
# U28 was the generic host loading an empty manifest URL on every start; the
# scaffolded host creates its Treehouse app only once the URL is known.
# Which lookup depends on the relay under test: one from tools 0.3.7 or earlier
# serves no bundles/index.json (the host falls back to /bundles/latest on the
# 404); from 0.3.8 it serves the index.
if [ "$(curl -s -o /dev/null -w '%{http_code}' http://localhost:$RELAY_PORT/bundles/index.json)" = 404 ]; then
  grep -q "$HOST_TAG: no bundles/index.json at http://$HOST_ADDR:$RELAY_PORT/; asking bundles/latest" "$EV/logcat-prod-v1.txt" \
    && ok "P2: the relay serves no index; the host fell back to /bundles/latest on the 404" \
    || bad "P2: no fallback to /bundles/latest in the log"
else
  grep -q "$HOST_TAG: loading http://$HOST_ADDR:$RELAY_PORT/bundles/v1/manifest.zipline.json (index sequence 1," "$EV/logcat-prod-v1.txt" \
    && ! grep -q "asking bundles/latest" "$EV/logcat-prod-v1.txt" \
    && ok "P2: the relay serves bundles/index.json; the host looked v1 up through it" \
    || bad "P2: the relay serves an index, but the host did not look up through it"
fi
# The first start asks the bundle server again after a stalled connection (at most twice more): when
# the log says it did, it must also say at which attempt the server answered, or P2 fails.
if grep -q "$HOST_TAG: bundle lookup: no answer from .*asking again" "$EV/logcat-prod-v1.txt"; then
  grep -q "$HOST_TAG: bundle lookup: the bundle server answered at attempt [2-9]" "$EV/logcat-prod-v1.txt" \
    && ok "P2: the lookup stalled, was asked again and answered ($(grep -o 'answered at attempt [2-9]' "$EV/logcat-prod-v1.txt" | head -1))" \
    || bad "P2: the lookup was asked again but the server never answered at a later attempt"
fi
grep -q "$HOST_TAG: codeLoadFailed: Expected URL scheme" "$EV/logcat-prod-v1.txt" \
  && bad "P2: an empty-URL load was attempted (U28)" || ok "P2: no empty-URL load attempt (U28 absent)"
grep -q "$HOST_TAG: verifying manifests with portal-ed25519 ${PUB:0:8}" "$EV/logcat-prod-v1.txt" \
  && ok "P2: production verifies with this app's key (${PUB:0:8}…)" || bad "P2: no verification with this app's key in the log"
grep -q "$HOST_TAG: refusing to load" "$EV/logcat-prod-v1.txt" && bad "P2: the production host refused to load" || ok "P2: the production host did not refuse"
grep -q "$HOST_TAG: codeLoadSuccess" "$EV/logcat-prod-v1.txt" && ok "P2: the signed v1 loaded (codeLoadSuccess)" || bad "P2: v1 did not load"
# local-maven: the host runs THIS checkout's keliver-treehouse-host, which names its build in the
# log (tag Keliver, debug): the library change reached the device.
if [ "$LIBRARIES" = local-maven ]; then
  grep -E " D Keliver *: " "$EV/logcat-prod-v1.txt" | tr -d '\r' | grep -qx ".* D Keliver *: keliver-treehouse-host ${LOCAL_VERSION:-?}" \
    && ok "local-maven: the host logged 'keliver-treehouse-host $LOCAL_VERSION' (this checkout's library, logcat tag Keliver)" \
    || bad "local-maven: no 'keliver-treehouse-host ${LOCAL_VERSION:-?}' line (tag Keliver) in the production host's log: $(grep -E ' Keliver *: ' "$EV/logcat-prod-v1.txt" | head -2 | tr '\n' ' ')"
fi
drive title Inventory P2; fold "P2: v1 shows Inventory in production" $?
drive prod Inventory P3; fold "P3: repeated actions run from the signed bundle" $?

curl -s -m 600 -X POST http://localhost:$RELAY_PORT/publish > "$EV/publish-v2.log" 2>&1
grep -q 'publish OK: bundle v2' "$EV/publish-v2.log" && ok "P4: $(grep 'publish OK' "$EV/publish-v2.log")" || bad "P4: publish v2 failed"
sha256 "$STORE/bundles/v2/manifest.zipline.json" | tee "$EV/manifest-v2.sha256"
cp "$STORE/bundles/v2/manifest.zipline.json" "$EV/manifest-v2.zipline.json"
launch prod "$EV/logcat-prod-v2.txt"
grep -q "$HOST_TAG: codeLoadSuccess" "$EV/logcat-prod-v2.txt" && ok "P4: the signed v2 loaded" || bad "P4: v2 did not load"
drive title Stockroom P4; fold "P4: the second signed version shows Stockroom" $?
shot P4-stockroom-production
# V2 (W6): this host reports to the relay. A relay that collects reports
# (GET /reports; not in tools 0.3.8 candidate 2 or earlier) must have counted
# v1's and v2's loads. An older relay is a SKIP, not a pass.
V2_HTTP="$(curl -s -o "$EV/relay-reports-v2-probe.txt" -w '%{http_code}' -m 5 http://localhost:$RELAY_PORT/reports)"
if [ "$V2_HTTP" = 200 ]; then
  curl -s -m 5 http://localhost:$RELAY_PORT/reports > "$EV/relay-reports.json"
  python3 "$HERE/w5/relay_reports.py" "$EV/relay-reports.json" android > "$EV/relay-reports.txt" 2>&1 \
    && ok "V2: the relay counted this host's loads of v1 and v2 (GET /reports)" || bad "V2: $(tail -1 "$EV/relay-reports.txt")"
else
  echo "  SKIP  V2: this relay serves no /reports (it predates W6); not counted (GET /reports answered $V2_HTTP: $(head -c 200 "$EV/relay-reports-v2-probe.txt" | tr '\n' ' '))"
fi
portal_down "$APP"

# P5: another app's identity. A COPY with its inherited pointer removed — the
# guide's own instruction for a copy — gets its own store, so its own key.
mkdir -p "$WORK/foreign"
cp -R "$APP" "$WORK/foreign/inventory"
FAPP="$WORK/foreign/inventory"
rm -f "$FAPP/.gradle/keliver-store-path"
rm -rf "$FAPP/build" "$FAPP/.gradle/configuration-cache"
portal_up "$FAPP" "$EV/relay-B.log" && ok "P5: a relay for the copy is up" || bad "P5: the copy's relay did not start"
FSTORE="$(cat "$FAPP/.gradle/keliver-store-path")"
FPUB="$(tr -d ' \n' < "$FSTORE/keys/ed25519.pub")"
[ "$FSTORE" != "$STORE" ] && [ "$FPUB" != "$PUB" ] \
  && ok "P5: the copy has its own store and a different key (${FPUB:0:8}… vs ${PUB:0:8}…)" || bad "P5: the copy shares the identity"
FV="$(curl -sf "http://localhost:$RELAY_PORT/doc?project=default&screen=inventory" | python3 -c 'import json,sys; print(json.load(sys.stdin)["version"])')"
sed -e "s/\"baseVersion\": [0-9]*/\"baseVersion\": $FV/" -e 's/"Stockroom"/"Foreign build"/' "$WORK/op-title.json" > "$WORK/op-foreign.json"
curl -s -X POST --data-binary @"$WORK/op-foreign.json" "http://localhost:$RELAY_PORT/ops?project=default&screen=inventory" > "$EV/ops-foreign.json"
curl -s -m 600 -X POST http://localhost:$RELAY_PORT/publish > "$EV/publish-foreign.log" 2>&1
grep -q 'publish OK' "$EV/publish-foreign.log" && ok "P5: the copy published a bundle signed with ITS key" || bad "P5: the copy did not publish"
FM="$(ls -d "$FSTORE"/bundles/v*/ 2>/dev/null | sort -V | tail -1)manifest.zipline.json"
[ -f "$FM" ] && cp "$FM" "$EV/manifest-foreign.zipline.json"
adb -s "$SERIAL" shell pm clear "$PROD_ID" > /dev/null
launch prod "$EV/logcat-prod-foreign.txt"
grep -q "$HOST_TAG: verifying manifests with portal-ed25519 ${PUB:0:8}" "$EV/logcat-prod-foreign.txt" \
  && ok "P5: verification still uses this app's key" || bad "P5: verification key not seen"
grep -E "codeLoadFailed" "$EV/logcat-prod-foreign.txt" | head -3 | sed 's/^/    /'
grep -qE "$HOST_TAG: codeLoadFailed.*(signature|verif)" "$EV/logcat-prod-foreign.txt" \
  && ok "P5: the foreign-signed bundle was rejected on its signature" || bad "P5: no signature rejection in the log"
grep -q "$HOST_TAG: codeLoadSuccess" "$EV/logcat-prod-foreign.txt" && bad "P5: something loaded" || ok "P5: no code loaded"
read_screen title "Foreign build" P5 > "$EV/foreign-screen.txt" 2>&1; stop_if_hung $?
grep -q "PASS  TITLE " "$EV/foreign-screen.txt" && bad "P5: Foreign build is on screen" || ok "P5: Foreign build never appeared"
portal_down "$FAPP"

# P6: back to this app's relay; the good bundle loads again, still verified.
portal_up "$APP" "$EV/relay-A-2.log" || bad "P6: the relay did not come back"
launch prod "$EV/logcat-prod-recover.txt"
grep -q "$HOST_TAG: verifying manifests with portal-ed25519 ${PUB:0:8}" "$EV/logcat-prod-recover.txt" \
  && grep -q "$HOST_TAG: codeLoadSuccess" "$EV/logcat-prod-recover.txt" \
  && ok "P6: this app's signed bundle loads again, verified" || bad "P6: no verified load after recovery"
drive title Stockroom P6; fold "P6: Stockroom is back" $?
portal_down "$APP"

# P7: offline. No relay is running now, so the lookup fails and the host starts
# from the bundle Zipline pinned in its cache at P6, verified again with this
# app's key. (Run 36624478213: an earlier host that loaded the saved URL with
# Zipline's default freshness checker failed here — Zipline 1.22 uses its cache
# only before the network, and only when the checker accepts it.)
curl -sf -m 2 -o /dev/null http://localhost:$RELAY_PORT/devstate && bad "P7: a relay is still answering" || ok "P7: no bundle server is answering"
launch prod "$EV/logcat-prod-offline.txt"
cache_start_after_failed_lookup "$EV/logcat-prod-offline.txt" \
  && ok "P7: the lookup failed and the host started from its cache" || bad "P7: it did not start from the cache"
grep -q "$HOST_TAG: verifying manifests with portal-ed25519 ${PUB:0:8}" "$EV/logcat-prod-offline.txt" \
  && grep -q "$HOST_TAG: codeLoadSuccess" "$EV/logcat-prod-offline.txt" \
  && ok "P7: with the relay down, code loaded (codeLoadSuccess) in the host that verifies with this app's key" \
  || bad "P7: no load offline"
drive title Stockroom P7; fold "P7: Stockroom offline" $?

# local-maven: after P7 this route runs MS4-04's S1-S4 (they need this checkout's libraries: the
# 0.5 line's schema-mismatch reports, so this route only), then, since MS4-32 slice 4, W3's static
# rows (S2-S17d, with R1, W4.x and the S7/S9 offline rows) and M0's timing rows (T1-T4; T0 is
# prepare.sh's), all on the PORTED app and the generated host. W2, W5's rows, WS6, W8 and A1 stay
# on the other two routes (prepare.results and below list them).
if [ "$LIBRARIES" = local-maven ]; then
  # shellcheck source=ms4-04/android-mismatch.sh
  . "$HERE/ms4-04/android-mismatch.sh"
  echo "ROWS local-maven: P1-P7, MS4-04 S1-S4, U0, W3 (S2-S17d, B5), R2 (a, a2, c), M0 (T0-T4)" >> "$EV/device.results"
  # shellcheck source=w3/android-static.sh
  . "$HERE/w3/android-static.sh"
  # shellcheck source=m0/site-v9.sh
  . "$HERE/m0/site-v9.sh"
  # shellcheck source=m0/android-timing.sh
  . "$HERE/m0/android-timing.sh"
  # NF5 A5: the cached first frame on a cold start, only when a run asked for it (reference-app.yml's nf5_cached input). Before the kind
  # row: it rebuilds the host with the switch on and publishes a marked bundle, and puts the work copy back at its end; the kind row's
  # own reinstall of prepare.sh's host (data cleared) then follows.
  if [ -n "${KELIVER_NF5_CACHED:-}" ]; then
    echo "ROWS local-maven (NF5 cached first frame): NF5-C0..C2" >> "$EV/device.results"
    # shellcheck source=nf5/android-cached.sh
    . "$HERE/nf5/android-cached.sh"
  fi
  # NF5 B2 S10: the prepared item screen, only when a run asked for it (reference-app.yml's nf5_kind input). LAST: it publishes a
  # bundle, changes the app's source for one build and leaves a newer sequence on the device, so nothing may run after it.
  if [ -n "${KELIVER_NF5_KIND:-}" ]; then
    echo "ROWS local-maven (NF5 kind row, last): NF5-K0..K5" >> "$EV/device.results"
    # shellcheck source=nf5/android-kind.sh
    . "$HERE/nf5/android-kind.sh"
  fi
  skip "W2, W5's rows, WS6, W8 and A1: not on the local-maven route (W2's reference app is on the 0.4 line; the others have no generated-host reason to differ, so the repo-scaffold job runs them); M0's site is brought to v9 by m0/site-v9.sh"
  echo "device: passed $pass, failed $fail"
  [ "$fail" -eq 0 ]; exit $?
fi

# shellcheck source=w3/android-static.sh
. "$HERE/w3/android-static.sh"
# shellcheck source=w2/android-embed.sh
. "$HERE/w2/android-embed.sh"
# shellcheck source=w5/android-update.sh
. "$HERE/w5/android-update.sh"
# shellcheck source=ws6/android-crash.sh
. "$HERE/ws6/android-crash.sh"
# shellcheck source=m0/android-timing.sh
. "$HERE/m0/android-timing.sh"
# shellcheck source=w8/android-rotation.sh
. "$HERE/w8/android-rotation.sh"
# shellcheck source=a1/android-run.sh
. "$HERE/a1/android-run.sh"

# A repeated start can hide a slow one: say how many there were.
[ -s "$EV/android.retries" ] && echo "device: $(grep -c . "$EV/android.retries") launch(es) were repeated (android.retries):" && cat "$EV/android.retries"
echo "device: passed $pass, failed $fail"
[ "$fail" -eq 0 ]
