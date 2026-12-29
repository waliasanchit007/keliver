#!/usr/bin/env bash
#
# The reference app's production route on iOS: a tools release (the PUBLIC
# 0.3.18 asset by default, or a pinned release candidate), a signed publish, and
# a production host scaffolded by that zip's own bin/keliver-new-ios-host.sh,
# run on an iOS simulator.
#
#   ci/ios.sh <work-dir> <evidence-dir> <keliver-portal-tools-X.Y.Z.zip>
#
# The zip must be the published 0.3.18 asset; its hash is pinned below. To check
# a release CANDIDATE instead, set KELIVER_CANDIDATE_SHA256 to the candidate
# zip's sha256 (from its build run); the version is then read from the zip's
# VERSION.json, and the results say "candidate", never "published".
#
# iOS P-checks, the counterparts of device.sh's P1–P7:
#   P1  the host embeds this app's public key; it builds and installs as its own app
#   P2  signed v1 loads, the screen reads "Inventory", no empty-URL load (U28)
#   P3  Add 1 three times on Espresso beans: 13, 14, 15, each observed (an XCTest
#       UI test, ci/m0/ios-tap, attached to the running host), the screen then
#       reading "On hand: 15"
#   P3b (local-maven only) a swipe from the edge along a button goes back to the
#       list without pressing the button, and a second one, with nothing to go
#       back to, changes nothing
#   P4  an edit, published as v2, reaches the host: "Stockroom"
#   P5  a copy of the app publishes with ITS key; the host refuses that bundle
#   P6  back on this app's relay, its bundle loads again
#   P7  relay down: the host starts from its cached bundle, verified
# The 0.3.6 relay serves no bundles/index.json, so these also show the host's
# fallback to /bundles/latest on a 404.
#
# Then W3/W4, the static route with no relay (ci/w3/ios-static.sh): S2,
# S4-S17 against a static HTTPS server fed only by keliver-publish; and W2, the
# host framework embedded in an existing SwiftUI app (ci/w2/ios-embed.sh).
# Then W5's U1: an update applied when the app returns to the foreground
# (ci/w5/ios-update.sh). Then WS6's crash rollback (ci/ws6/ios-crash.sh):
# C1-C6, C8 and C9. Then M0's timing marks, in the Debug and Benchmark
# builds (ci/m0/ios-timing.sh): T1-T4. Then W8, a signing-key rotation
# (ci/w8/ios-rotation.sh): K1-K8.
#
# The simulator has no view-hierarchy dump. What a screen shows is read from
# its screenshot by macOS Vision (ci/ocr.swift), and every screenshot is kept.
#
# Time: a launch is watched until its console settles, 30 s at most
# (ci/launch-wait.sh; launch-waits.tsv has how long each took), and phases.tsv
# has the minutes of each phase, as a table in the run's summary.
#
# Isolation: every JVM runs with user.home = <work-dir>/home, behind the
# repository's isolation guard. The keys are disposable and app-owned. Nothing
# here reads, prints or copies a private key; the app's signing block is the
# only reader, on each publish (the U31-fixed block from 0.3.7 on: the key is
# never on a command line, in a log or in .gradle/).
#
# Routes (route.txt and the ROUTE line of ios.results name the one taken), as
# prepare.sh has them: the scaffolders are the zip's (KELIVER_SCAFFOLD_FROM=zip)
# or this checkout's (repo), the libraries Maven Central's at the app's version.
# With KELIVER_LOCAL_MAVEN set (local-maven, ci/local-maven/route.sh) the
# libraries are THIS checkout's, published there by ci/local-maven/publish.sh:
# the app moves to their version and line, the guest and the iOS host build
# against them, P2 also checks that the host printed this checkout's
# keliver-treehouse-host version, and the rows after P7 are skipped.
set -uo pipefail

TOOLS_VERSION=0.3.18
TOOLS_SHA256=f85960e47d68f22974a281404c02375f4337d4643ee5525b7d5738d2d9757992
HERE="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd -P)"
REF="$(cd "$HERE/.." && pwd -P)"
REPO="$(cd "$HERE/../../.." && pwd -P)"
. "$HERE/gradle-retry.sh"  # gradle_retry: Gradle (also inside xcodebuild) survives a Plugin Portal outage
WORK="${1:?usage: $0 <work-dir> <evidence-dir> <tools.zip>}"
EV="${2:?}"
ZIP="${3:?}"
mkdir -p "$WORK/home" "$EV"
WORK="$(cd "$WORK" && pwd -P)"; EV="$(cd "$EV" && pwd -P)"

pass=0; fail=0
ok(){ printf '  PASS  %s\n' "$1"; pass=$((pass+1)); echo "PASS $1" >> "$EV/ios.results"; }
bad(){ printf '  FAIL  %s\n' "$1"; fail=$((fail+1)); echo "FAIL $1" >> "$EV/ios.results"; }
sha256(){ if command -v sha256sum >/dev/null 2>&1; then sha256sum "$@"; else shasum -a 256 "$@"; fi; }
# shellcheck source=start-lines.sh
. "$HERE/start-lines.sh"  # took_release, cache_start_after_failed_lookup, lookups_in: either start policy
# shellcheck source=launch-wait.sh
. "$HERE/launch-wait.sh"  # wait_settled: a launch is watched until its console settles, 30 s at most
: > "$EV/ios.results"; : > "$EV/phases.tsv"; : > "$EV/launch-waits.tsv"
# phase <name>: from here to the next phase (or the end) is that phase: phases.tsv, and a table in the
# run's summary (phase_table, at every exit).
phase(){
  printf '%s\t%s\n' "$SECONDS" "$1" >> "$EV/phases.tsv"; echo "==> $1 (at $((SECONDS / 60)) min)"
}
phase_table(){
  { echo "### ${ROUTE%%:*}: minutes per phase (ios.sh)"; echo; echo "| phase | min |"; echo "|---|---|"
    awk -F '\t' -v end="$SECONDS" 'NR>1 {printf "| %s | %.1f |\n", name, ($1-at)/60} {at=$1; name=$2}
      END {if (NR) printf "| %s | %.1f |\n| **all** | **%.1f** |\n", name, (end-at)/60, end/60}' "$EV/phases.tsv"
    echo; awk -F '\t' '{n++; s+=$2; l+=$3} END {printf "%d launches watched for %d s together; the limits add up to %d s.\n", n, s, l}' "$EV/launch-waits.tsv"
  } > "$EV/phases.md"
  cat "$EV/phases.md"
  if [ -n "${GITHUB_STEP_SUMMARY:-}" ]; then { cat "$EV/phases.md"; echo; } >> "$GITHUB_STEP_SUMMARY"; fi
  return 0
}
# ocr <png> [<boxes.tsv>]: what a screenshot reads (ocr.swift), compiled once for all of the leg's screenshots;
# `swift ocr.swift` compiles it again for each. A compiler that refuses leaves the old way.
OCR_BIN=""
ocr_once(){ if [ -n "$OCR_BIN" ]; then "$OCR_BIN" "$@"; else swift "$HERE/ocr.swift" "$@"; fi; }
# Vision itself can throw (run 52021379794: e5rtError; see ocr.swift), which says nothing about the screen: the same picture is
# read again, twice at most, and the retry is logged. A picture that stays unreadable still fails.
ocr(){
  local n=1 text
  until text=$(ocr_once "$@"); do
    [ "$n" -lt 3 ] || return 1
    echo "    ${1##*/}: the text recognition itself failed; reading the same picture again in 5 s" >> "$EV/ios.retries"
    n=$((n + 1)); sleep 5
  done
  printf '%s\n' "$text"
}
# shots: what each screenshot is (shot.py), four at a time, in the order of their names.
# shellcheck disable=SC2016  # the inner sh expands them
shots(){
  find "$EV" -maxdepth 1 -name '*.png' -print0 \
    | xargs -0 -n 1 -P 4 sh -c 'v="$(python3 "$1" "$2")"; printf "%s: %s\n" "$(basename "$2")" "$v"' sh "$HERE/shot.py" \
    | LC_ALL=C sort > "$EV/shots.results"
}
out="$(bash "$HERE/start-lines-test.sh" 2>&1)" && ok "harness: $out" || bad "harness: $out"
out="$(bash "$HERE/launch-wait-test.sh" 2>&1)" && ok "harness: $out" || bad "harness: $out"
out="$(python3 -I "$HERE/nf5/browse_log_test.py" 2>&1)" && ok "harness: $out" || bad "harness: $out"

export JAVA_TOOL_OPTIONS="${JAVA_TOOL_OPTIONS:-} -Duser.home=$WORK/home"
unset PORTAL_STORE KELIVER_USE_MAVEN_LOCAL
# The route: whose scaffolders, and whose libraries (see the header).
LIBRARIES=central
if [ -n "${KELIVER_LOCAL_MAVEN:-}" ]; then
  # shellcheck source=local-maven/route.sh
  . "$HERE/local-maven/route.sh"
  lm_load || { bad "local-maven: $LM_ERROR"; exit 1; }
  [ "${KELIVER_SCAFFOLD_FROM:-zip}" = repo ] \
    || { bad "local-maven: the route scaffolds with this checkout's scripts/ (KELIVER_SCAFFOLD_FROM=repo), not ${KELIVER_SCAFFOLD_FROM:-zip}"; exit 1; }
  out="$(bash "$HERE/local-maven/route-test.sh" 2>&1)" && ok "harness: $out" || { bad "harness: $out"; exit 1; }
  out="$(bash "$HERE/w3/compose-levels-test.sh" 2>&1)" && ok "harness: $out" || { bad "harness: $out"; exit 1; }
  out="$(bash "$HERE/w3/bridge-declare-test.sh" 2>&1)" && ok "harness: $out" || { bad "harness: $out"; exit 1; }
  LIBRARIES=local-maven
  ROUTE="$(lm_route_label)"
  LIBS_FROM="the local repository's $KELIVER_LOCAL_VERSION"
else
  case "${KELIVER_SCAFFOLD_FROM:-zip}" in
    repo) ROUTE="repo-scaffold: this checkout's scripts/; the libraries from Maven Central, at the app's version" ;;
    *)    ROUTE="published-only: the tools zip's scaffolders; the libraries from Maven Central, at the app's version" ;;
  esac
  LIBS_FROM="Maven Central"
fi
echo "ROUTE $ROUTE" >> "$EV/ios.results"; echo "$ROUTE" > "$EV/route.txt"
echo "==> route: $ROUTE"
trap phase_table EXIT   # cleanup (below) takes the trap over, and prints it too
phase "the app"
free_gb="$(df -g "$WORK" | awk 'NR == 2 {print $4}')"
[ "${free_gb:-99}" -ge 18 ] || echo "::warning::only $free_gb GB of disk are free: below about 18 macOS may delete Vision's compiled models at once, and screenshots cannot be read (ocr.swift)" | tee -a "$EV/ios.retries"
xcrun swiftc -O "$HERE/ocr.swift" -o "$WORK/ocr" > "$EV/ocr-build.log" 2>&1 && OCR_BIN="$WORK/ocr" \
  || echo "    ocr.swift did not compile (ocr-build.log); each screenshot runs it with swift instead"
# The relay's port: KELIVER_RELAY_PORT, 8077 by default (hosted CI), as
# prepare.sh has it. Another one on a machine whose :8077 is someone else's
# portal (a self-hosted runner); the editor follows at port + 19. It goes into
# the app's keliver.portal.json, which the foreign copy (P5) inherits.
RELAY_PORT="${KELIVER_RELAY_PORT:-8077}"
case "$RELAY_PORT" in
  ''|*[!0-9]*) bad "KELIVER_RELAY_PORT must be a port number, not $RELAY_PORT"; exit 1 ;;
esac
RELAY_PORT=$((10#$RELAY_PORT))
[ "$RELAY_PORT" -ge 1024 ] && [ "$RELAY_PORT" -le 65516 ] \
  || { bad "KELIVER_RELAY_PORT must be 1024-65516 (the editor takes port + 19), not $RELAY_PORT"; exit 1; }
for taken in 8080 8443 8444 8445; do
  [ "$RELAY_PORT" = "$taken" ] || [ $((RELAY_PORT + 19)) = "$taken" ] \
    && { bad "KELIVER_RELAY_PORT $RELAY_PORT: it or its editor (port + 19) would take :$taken, which the harness uses"; exit 1; }
done

# --- 1. the app, from the tools zip -------------------------------------------
got="$(sha256 "$ZIP" | cut -d' ' -f1)"
if [ -n "${KELIVER_CANDIDATE_SHA256:-}" ]; then
  [ "$got" = "$KELIVER_CANDIDATE_SHA256" ] || { bad "the tools zip is $got, not the candidate $KELIVER_CANDIDATE_SHA256"; exit 1; }
  TOOLS_VERSION="$(unzip -p "$ZIP" '*/VERSION.json' | python3 -c 'import json,sys; print(json.load(sys.stdin)["toolsVersion"])')" \
    || { bad "the candidate zip has no readable VERSION.json"; exit 1; }
  ok "the tools zip is the CANDIDATE $TOOLS_VERSION ($got), not a published release"
  LABEL="candidate $TOOLS_VERSION"
else
  [ "$got" = "$TOOLS_SHA256" ] || { bad "the tools zip is $got, not the published $TOOLS_SHA256"; exit 1; }
  ok "the tools zip is the published $TOOLS_VERSION asset (${TOOLS_SHA256:0:8}…)"
  LABEL="published $TOOLS_VERSION"
fi
mkdir -p "$WORK/tools" && ( cd "$WORK/tools" && unzip -q "$ZIP" )
KP="$WORK/tools/keliver-portal-tools-$TOOLS_VERSION/bin"
# The app's own library version for every scaffolder, as bootstrap.sh does.
KELIVER_VERSION="$(python3 -c 'import json,sys; print(json.load(open(sys.argv[1]))["appRuntime"]["keliverVersion"])' "$REF/app/keliver.portal.json")"
export KELIVER_VERSION
( cd "$WORK" && "$KP/keliver-init" Inventory ) > "$EV/init.log" 2>&1 || { bad "keliver-init failed"; exit 1; }
APP="$WORK/inventory"
# Whose keliver-new-publish-target.sh wires the publishing (below): the zip's, or this checkout's on
# the local-maven route.
PUB_TARGET_FROM="tools $LABEL"
[ "$LIBRARIES" = local-maven ] && PUB_TARGET_FROM="this checkout's scripts/ (local-maven)"
(
  set -e
  cd "$APP"
  rm src/jsMain/kotlin/screens/home.kt src/jsMain/kotlin/logic/HomePresenter.kt
  cp "$REF"/app/src/jsMain/kotlin/screens/*.kt src/jsMain/kotlin/screens/
  cp "$REF"/app/src/jsMain/kotlin/logic/*.kt src/jsMain/kotlin/logic/
  "$KP/keliver-new-device-target.sh" --screen InventoryScreen --presenter InventoryPresenter
  # The files the scaffolders cannot produce (bootstrap.sh's overlay).
  for f in keliver.portal.json build.gradle settings.gradle \
           src/jsMain/kotlin/device/Main.kt src/jsMain/kotlin/device/KeliverTiming.kt; do cp "$REF/app/$f" "$f"; done
  # local-maven: onto this checkout's libraries, their version and line (route.sh).
  if [ "$LIBRARIES" = local-maven ]; then
    # MS4-32 slice 2: the app on this route is its port onto the generated API (app-0.5), before it moves.
    lm_apply_port "$APP" || { echo "local-maven: the app could not be ported onto the generated API: $LM_ERROR"; exit 1; }
    echo "local-maven: the app is the port onto the generated API: $(lm_port_files | tr '\n' ' ')"
    lm_move_app "$APP" || { echo "local-maven: the app could not be moved onto Keliver $KELIVER_LOCAL_VERSION: $LM_ERROR"; exit 1; }
    echo "local-maven: the app is on Keliver $KELIVER_LOCAL_VERSION, dev.keliver only from $KELIVER_LOCAL_MAVEN"
    # This checkout's publish wiring: the 0.3.18 zip's knows only upstream Zipline's plugin.
    "$(lm_publish_target)"
  else
    "$KP/keliver-new-publish-target.sh"
  fi
  python3 -c 'import json,sys; p=sys.argv[1]; c=json.load(open(p)); c["port"]=int(sys.argv[2]); open(p,"w").write(json.dumps(c,indent=2)+"\n")' \
    keliver.portal.json "$RELAY_PORT"
  git init -q && git add -A && git -c user.name=ci -c user.email=ci@invalid commit -qm "inventory, tools $LABEL"
) > "$EV/app.log" 2>&1 && ok "the app: keliver-init and device target from tools $LABEL, publish target from $PUB_TARGET_FROM" \
  || { bad "recreating the app failed"; tail -20 "$EV/app.log"; exit 1; }
# The relay: the zip's, or on the local-maven route this checkout's (lm_relay_kit: the published
# one writes no engine into its index, and a host on the fork's line would load nothing).
PORTAL="$KP/keliver-portal"
if [ "$LIBRARIES" = local-maven ]; then
  lm_relay_kit "$WORK/relay-kit" "$EV/local-maven-relay-build.log" \
    && PORTAL="$WORK/relay-kit/bin/keliver-portal" \
    && ok "local-maven: the relay is this checkout's (keliver-portal and portal-relay), which names each bundle's engine in its index" \
    || { bad "local-maven: $LM_ERROR"; tail -20 "$EV/local-maven-relay-build.log"; exit 1; }
fi
if [ "$LIBRARIES" = local-maven ]; then
  cp "$APP/settings.gradle" "$EV/local-maven-app-settings.gradle"; cp "$APP/build.gradle" "$EV/local-maven-app-build.gradle"
  ok "local-maven: the app is on Keliver $KELIVER_LOCAL_VERSION (the $KELIVER_LINE line: Kotlin $TOOLCHAIN_KOTLIN, $ZIPLINE_GROUP $TOOLCHAIN_ZIPLINE, Gradle $TOOLCHAIN_GRADLE), dev.keliver only from $KELIVER_LOCAL_MAVEN"
  # Where every Keliver artifact of the GUEST came from, as for the host below.
  ( cd "$APP" && gradle_retry ./gradlew --console=plain -q dependencies --configuration jsRuntimeClasspath ) \
    > "$EV/guest-dependencies.txt" 2>&1
  lm_check_artifacts "$EV/guest-dependencies.txt" "$EV/guest-keliver-artifacts.txt" \
    && ok "local-maven: all $(grep -c . "$EV/guest-keliver-artifacts.txt") dev.keliver artifacts of the guest (jsRuntimeClasspath) are $KELIVER_LOCAL_VERSION" \
    || bad "local-maven: the guest's dev.keliver artifacts (jsRuntimeClasspath): $LM_ERROR"
  # MS4-32 slice 3b: the app's ONE component group is fresh against the generator published to the local repository.
  ( cd "$APP" && gradle_retry ./gradlew --console=plain :components:checkKeliverAppComponents ) > "$EV/app-components-check.log" 2>&1 \
    && ok "local-maven: the app's component group is fresh against the generator published to the local repository (:components:checkKeliverAppComponents)" \
    || { bad "local-maven: :components:checkKeliverAppComponents failed"; tail -30 "$EV/app-components-check.log"; }
fi

# --- 2. a relay for this app, isolated -----------------------------------------
# shellcheck source=/dev/null
. "$REPO/scripts/keliver-test-isolation-guard.sh"
portal_up(){  # $1 = app dir, $2 = log
  keliver_require_isolated_store "$WORK" "$1" >> "$EV/guard.log" 2>&1 || { echo "isolation guard refused $1" >&2; return 1; }
  # A relay this run did not start would answer every check below.
  local free=0
  for _ in $(seq 1 10); do curl -s -m 2 -o /dev/null http://localhost:$RELAY_PORT/devstate || { free=1; break; }; sleep 2; done
  [ "$free" = 1 ] || { echo ":$RELAY_PORT already answers: a relay this run did not start" >&2; return 1; }
  ( cd "$1" && nohup "$PORTAL" --no-editor-build . > "$2" 2>&1 & )
  for _ in $(seq 1 60); do curl -sf -m 2 -o /dev/null http://localhost:$RELAY_PORT/devstate && return 0; sleep 3; done
  return 1
}
portal_down(){ ( cd "$1" && "$PORTAL" stop . >/dev/null 2>&1 ); sleep 2; }
# Installed before anything is started, so every exit stops what this run started.
UDID=""; FAPP=""; SPID=""
# The relay's OWN output (its "portal-server: … failed" lines and stack traces) is the launcher's
# server.log, in the run folder the launcher's relay-*.log names ("Logs → <dir>"), not in the relay-*.log
# itself, which is only the launcher's banner. Keep a copy beside it, as relay-*.server.log.
relay_server_log(){  # $1 = a launcher log (relay-*.log)
  local d; d="$(sed -n 's/^ *Logs *→ *//p' "$1" 2>/dev/null | head -1)"
  if [ -n "$d" ] && [ -f "$d/server.log" ]; then cp "$d/server.log" "${1%.log}.server.log"; fi
  return 0
}
cleanup(){
  [ -n "$SPID" ] && kill "$SPID" 2>/dev/null
  for l in "$EV"/relay-A-1.log "$EV"/relay-A-2.log "$EV"/relay-B.log; do relay_server_log "$l"; done
  if [ -n "$UDID" ]; then xcrun simctl shutdown "$UDID" >/dev/null 2>&1; xcrun simctl delete "$UDID" >/dev/null 2>&1; fi
  portal_down "$APP"; [ -n "$FAPP" ] && portal_down "$FAPP"
  phase_table
  return 0
}
trap cleanup EXIT
phase "the relay and publish v1"
portal_up "$APP" "$EV/relay-A-1.log" && ok "the relay for this app answered on :$RELAY_PORT" \
  || { bad "the relay never answered"; tail -30 "$EV/relay-A-1.log"; exit 1; }
STORE="$(cat "$APP/.gradle/keliver-store-path")"
case "$STORE" in "$WORK"/*) ok "the relay's store is inside the work dir" ;; *) bad "the store is OUTSIDE the work dir: $STORE"; exit 1 ;; esac
PUB="$(tr -d ' \n' < "$STORE/keys/ed25519.pub")"
echo "$PUB" > "$EV/app-public-key.hex"
ls -l "$STORE/keys" | awk 'NR>1 {print "key file mode: " $1 "  " $NF}' | tee "$EV/key-modes.txt"

curl -s -m 900 -X POST http://localhost:$RELAY_PORT/publish > "$EV/publish-v1.log" 2>&1
grep -q 'publish OK: bundle v1' "$EV/publish-v1.log" && ok "publish v1: $(grep 'publish OK' "$EV/publish-v1.log" | cut -c1-80)" \
  || { bad "publish v1 failed"; tail -20 "$EV/publish-v1.log"; }
cp "$STORE/bundles/v1/manifest.zipline.json" "$EV/manifest-v1.zipline.json" 2>/dev/null
# MS4-32 slice 3b: the signed manifest names the app component's key 100, at the app lock's level.
if [ "$LIBRARIES" = local-maven ]; then
  out="$(bash "$HERE/local-maven/manifest-key100.sh" "$EV/manifest-v1.zipline.json" "$APP/components/keliver-app.lock.json" 2>&1)" \
    && ok "local-maven: v1's signed manifest carries $out" || bad "local-maven: v1's manifest: $out"
fi

# --- 3. P1: the iOS host, scaffolded, with THIS app's key ----------------------
phase "P1: scaffold, xcodebuild"
BID=inventory.ioshost
# By default the zip's own copy is what is under test (published since 0.3.7),
# so a missing or non-executable one fails here; there is no silent fallback.
# KELIVER_SCAFFOLD_FROM=repo selects this repository's scripts/ explicitly: the
# W3 workflows set it, because W3's index-reading host template exists only here
# until a release ships it; switch it off once one does.
case "${KELIVER_SCAFFOLD_FROM:-zip}" in
  zip)
    if [ -x "$KP/keliver-new-ios-host.sh" ]; then IOS_SCAFFOLD="$KP/keliver-new-ios-host.sh"; WHICH="the tools $LABEL zip's bin/"
    else bad "P1: the tools zip has no executable bin/keliver-new-ios-host.sh"; exit 1; fi ;;
  repo) IOS_SCAFFOLD="$REPO/scripts/keliver-new-ios-host.sh"; WHICH="this repository's scripts/ (W3, unreleased)" ;;
  *) bad "KELIVER_SCAFFOLD_FROM must be zip or repo, not ${KELIVER_SCAFFOLD_FROM}"; exit 1 ;;
esac
# These hosts are never released, and their Release and Benchmark builds trust this app's development key: a scaffolder
# of the 0.5 line that checks it is told so (RELEASE_TRUSTS_DEVELOPMENT_KEY); an older one has no such flag.
TRUST_DEV_KEY=""
# The help is captured first: under pipefail, `--help | grep -q` stopping early can end the writer with SIGPIPE, read as "no flag".
IOS_HELP="$("$IOS_SCAFFOLD" --help 2>/dev/null || true)"
case "$IOS_HELP" in *--release-trusts-development-key*) TRUST_DEV_KEY=--release-trusts-development-key ;; esac
# shellcheck disable=SC2086 # empty, or one word
( cd "$APP" && "$IOS_SCAFFOLD" --bundle-server http://localhost:$RELAY_PORT --bundle-id "$BID" $TRUST_DEV_KEY ) \
  > "$EV/ios-host-scaffold.log" 2>&1 && ok "P1: keliver-new-ios-host.sh ($WHICH) scaffolded host-ios/" \
  || { bad "P1: the iOS host was not scaffolded"; cat "$EV/ios-host-scaffold.log"; exit 1; }
if [ "$LIBRARIES" = local-maven ]; then
  lm_add_repository "$APP/host-ios/settings.gradle" \
    && ok "local-maven: host-ios/settings.gradle resolves dev.keliver only from $KELIVER_LOCAL_MAVEN" \
    || { bad "local-maven: host-ios/settings.gradle: $LM_ERROR"; exit 1; }
fi
CFG="$(find "$APP/host-ios/src/iosMain/kotlin" -name HostConfig.kt | head -1)"
# The 0.5 line's host is edge to edge; the ported screens (portal-migrate's output) handle no window insets, so this route
# takes the documented switch back to the padded root (docs/DEVICE_HOST.md, "Edge to edge"), as prepare.sh does on Android.
if [ "$LIBRARIES" = local-maven ]; then
  sed -i.bak 's/^internal const val PAD_ROOT: Boolean = false$/internal const val PAD_ROOT: Boolean = true/' "$CFG" \
    && rm "$CFG.bak" && grep -qx 'internal const val PAD_ROOT: Boolean = true' "$CFG" \
    && ok "local-maven: host-ios keeps the padded root (PAD_ROOT) for the ported screens" \
    || { bad "local-maven: PAD_ROOT could not be set"; exit 1; }
fi
grep -q "PORTAL_PUBLIC_KEY_HEX: String = \"$PUB\"" "$CFG" \
  && ok "P1: HostConfig.kt embeds this app's public key (${PUB:0:8}…)" || bad "P1: the embedded key is not this app's"
# W6 (V2): this host reports to the relay (a template without REPORT_URL,
# tools 0.3.8 candidate 2 and earlier, is left as it is).
sed -i '' "s|REPORT_URL: String = \"[^\"]*\"|REPORT_URL: String = \"http://localhost:$RELAY_PORT/report\"|" "$CFG"
# The rows before W5 (U1) expect a bundle published while the app runs to show
# only after a relaunch: pin next-launch (a template from tools 0.3.10 on leaves
# UPDATES empty, which a debug build takes as on-resume, or live from the release after 0.3.13).
sed -i '' 's|UPDATES: String = ""|UPDATES: String = "next-launch"|' "$CFG"
( cd "$APP" && gradle_retry xcodebuild -project host-ios/iosApp.xcodeproj -scheme iosApp -configuration Debug \
    -sdk iphonesimulator -destination 'generic/platform=iOS Simulator' -derivedDataPath "$WORK/dd" \
    CODE_SIGNING_ALLOWED=NO build ) > "$EV/xcodebuild.log" 2>&1 \
  && ok "P1: xcodebuild built the host from $LIBS_FROM" \
  || { bad "P1: xcodebuild failed"; grep -E '^e: |error:' "$EV/xcodebuild.log" | head -20; exit 1; }
APPB="$(find "$WORK/dd/Build/Products/Debug-iphonesimulator" -maxdepth 1 -name '*.app' | head -1)"
( cd "$APP/host-ios" && gradle_retry ../gradlew -q dependencies --configuration iosSimulatorArm64CompileKlibraries ) > "$EV/host-dependencies.txt" 2>&1
if [ "$LIBRARIES" = local-maven ]; then
  lm_check_artifacts "$EV/host-dependencies.txt" "$EV/host-keliver-artifacts.txt" \
    && ok "local-maven: all $(grep -c . "$EV/host-keliver-artifacts.txt") dev.keliver artifacts of the host are $KELIVER_LOCAL_VERSION" \
    || bad "local-maven: the host's dev.keliver artifacts: $LM_ERROR"
else
  grep -oE 'dev\.keliver:[a-z0-9-]+:[0-9.]+' "$EV/host-dependencies.txt" | sort -u > "$EV/host-keliver-artifacts.txt"
fi
echo "    $(wc -l < "$EV/host-keliver-artifacts.txt" | tr -d ' ') dev.keliver artifacts: $(cut -d: -f3 "$EV/host-keliver-artifacts.txt" | sort -u | tr '\n' ' ')"
# The 0.5 line's iOS tests (scripts/templates/production-host/src/line-0.5/test-ios/) need a scaffolded 0.5 host, and this
# route builds the only one in CI: they run here.
if [ "$LIBRARIES" = local-maven ]; then
  ( cd "$APP/host-ios" && gradle_retry ../gradlew --console=plain iosSimulatorArm64Test ) > "$EV/host-ios-tests.log" 2>&1 \
    && suites="$(find "$APP/host-ios/build/test-results/iosSimulatorArm64Test" -name 'TEST-*.xml' | grep -c .)" && [ "$suites" -gt 0 ] \
    && ok "local-maven: the scaffolded host's simulator tests pass (iosSimulatorArm64Test, $suites suites)" \
    || { bad "local-maven: the scaffolded host's simulator tests failed"; grep -E 'FAILED|What went wrong' -A3 "$EV/host-ios-tests.log" | head -30; }
fi

phase "the simulator and the tap driver"
# A simulator of our own: the newest iOS runtime, an iPhone it supports.
SIM="$(python3 - <<'PY'
import json, subprocess
j = json.loads(subprocess.check_output(['xcrun', 'simctl', 'list', '-j', 'runtimes']))
rts = [r for r in j['runtimes'] if r.get('isAvailable') and r.get('platform', r['name']).startswith('iOS')]
rt = sorted(rts, key=lambda r: [int(x) for x in r['version'].split('.')])[-1]
# Prefer an iPhone model this runtime ships a default device for (the current
# models); fall back to any iPhone it supports.
devs = json.loads(subprocess.check_output(['xcrun', 'simctl', 'list', '-j', 'devices', 'available']))
shipped = [d['deviceTypeIdentifier'] for d in devs['devices'].get(rt['identifier'], [])
           if d['name'].startswith('iPhone') and 'deviceTypeIdentifier' in d]
phones = [d['identifier'] for d in rt.get('supportedDeviceTypes', []) if d['name'].startswith('iPhone')]
print(rt['identifier'], (shipped or phones)[0])
PY
)"
# Named per run attempt, so a self-hosted runner's reset (ci/selfhosted/reset.sh) can
# tell a CI run's leftover from a simulator someone made by running ios.sh by hand. A
# rerun's attempts share the run id, so the attempt is in the name too: a rerun's
# simulator never shares its name with an earlier attempt's (one an orphaned run may
# still be using or deleting).
SIM_NAME="keliver-ios-ci-local"
[ -n "${GITHUB_RUN_ID:-}" ] && SIM_NAME="keliver-ios-ci-$GITHUB_RUN_ID-${GITHUB_RUN_ATTEMPT:-1}"
UDID="$(xcrun simctl create "$SIM_NAME" ${SIM#* } ${SIM% *})" || { bad "could not create a simulator ($SIM)"; exit 1; }
echo "simulator: $UDID ($SIM)" | tee "$EV/simulator.txt"
sim_boot(){
  xcrun simctl boot "$UDID" && xcrun simctl bootstatus "$UDID" -b > /dev/null 2>&1
  # The status bar is the same on every run and on both legs of the legacy-to-Compose comparison (the clock would
  # otherwise differ between the two legs' screenshots): a fixed time, a full battery, full bars.
  xcrun simctl status_bar "$UDID" override --time 9:41 --batteryState charged --batteryLevel 100 \
    --cellularMode active --cellularBars 4 --wifiMode active --wifiBars 3 --dataNetwork wifi > /dev/null 2>&1 \
    || echo "    (the simulator's status bar could not be overridden; the comparison drops the status-bar inset anyway)"
}
# sim_up: another program on a Mac someone uses can shut this simulator down: Xcode's Device Hub shuts down every
# running one when it quits (run 52450278720, attempt 3: every later check failed). It is started again, and noted;
# the installed app and its data stay. Never silent: ios.retries says so.
sim_up(){
  xcrun simctl list devices | grep -F "$UDID" | grep -q '(Shutdown)' || return 0
  echo "    the simulator was shut down by something else on this Mac; starting it again" | tee -a "$EV/ios.retries"
  sim_boot
}
sim_install(){ sim_up; xcrun simctl install "$UDID" "$1"; }
sim_uninstall(){ sim_up; xcrun simctl uninstall "$UDID" "$BID"; }
sim_boot
xcrun simctl install "$UDID" "$APPB" && ok "P1: the host installed as its own app ($BID)" \
  || { bad "P1: install failed (the simulator is $(xcrun simctl list devices | grep -F "$UDID" | grep -oE '\((Booted|Shutdown|Shutting Down|Booting)\)'))"; exit 1; } # Every later check waits for this app.
# The tap driver for P3 and M0's T3, built once.
# shellcheck source=m0/ios-tap/tap.sh
. "$HERE/m0/ios-tap/tap.sh"
tap_build || bad "P3: the tap driver (ci/m0/ios-tap) did not build: $(grep -E ' error: ' "$EV/ios-tap-build.log" | head -2 | tr '\n' ' ')"

# ax_dump <label>: for a state the legacy-to-Compose comparison reads (compare/compare_legs.py), the strings
# the RUNNING host's accessibility tree shows, beside the screenshot: <label>.ax.tsv. The OCR stays as a
# diagnostic; the comparison gates on this. A failed dump is logged, not a P-row: the comparison reports
# the state EMPTY or DIFFERENT (or MISSING when no file at all); it fails either way.
ax_dump(){
  case "$1" in P2-v1|P3|P4-v2|P6-recover) ;; *) return 0 ;; esac
  if tap_dump "$1"; then printf '    %s: %s strings from the accessibility tree\n' "$1" "$(grep -c . "$EV/$1.ax.tsv")"
  else echo "    $1: the accessibility dump failed: $(grep -E 'error: |D[01]: |ios-tap: ' "$EV/$1-ax.log" 2>/dev/null | head -2 | cut -c1-200 | tr '\n' ' ')" | tee -a "$EV/ios.retries"; fi
}

# banner <png>: iOS shows a notification over the app, whose age reads "now" beside the clock (a new simulator's
# "Ready for Apple Intelligence" hid the title in run 51868702784).
banner(){ ocr "$1" 2>/dev/null | head -4 | grep -qx now; }

# launch <label>: a fresh process; its console (the KeliverHost: lines), a
# screenshot taken while it runs, and what that screenshot reads.
launch(){  # $1 = label; any further arguments go to the app (`-key value`: its UserDefaults)
  local label="$1" pid; shift
  rm -f "$(slow_log "$EV/$label.console.txt")"
  sim_up
  xcrun simctl terminate "$UDID" "$BID" >/dev/null 2>&1
  xcrun simctl launch --console-pty "$UDID" "$BID" "$@" > "$EV/$label.console.txt" 2>&1 &
  pid=$!
  wait_settled "$label" "$EV/$label.console.txt"
  # Nothing at all on the console: the process never started (seen on the first launch after
  # install on a slow CI runner, run for #161: an empty console and the home screen). Launch
  # once more; the first console is kept and the retry logged. A host that started and then
  # failed is not retried.
  if ! grep -qE "KeliverHost:|KeliverTiming:" "$EV/$label.console.txt"; then
    echo "    $label: the app printed nothing in 30 s; launching it once more" | tee -a "$EV/ios.retries"
    kill "$pid" 2>/dev/null; wait "$pid" 2>/dev/null
    mv "$EV/$label.console.txt" "$EV/$label.first.console.txt"
    xcrun simctl terminate "$UDID" "$BID" >/dev/null 2>&1
    xcrun simctl launch --console-pty "$UDID" "$BID" "$@" > "$EV/$label.console.txt" 2>&1 &
    pid=$!
    wait_settled "$label" "$EV/$label.console.txt"
  fi
  # A lookup or a download slower than 3 s shows the stored release for that start, and the newer one at the next
  # (docs/DEVICE_HOST.md, "Start policy"). On a busy Mac that is not what a step tests: one more start, noted.
  if start_again "$EV/$label.console.txt"; then
    echo "    $label: the server was slower than 3 s, so this start showed the stored release; starting once more" | tee -a "$EV/ios.retries"
    kill "$pid" 2>/dev/null; wait "$pid" 2>/dev/null
    mv "$EV/$label.console.txt" "$(slow_log "$EV/$label.console.txt")"
    xcrun simctl terminate "$UDID" "$BID" >/dev/null 2>&1
    xcrun simctl launch --console-pty "$UDID" "$BID" "$@" > "$EV/$label.console.txt" 2>&1 &
    pid=$!
    wait_settled "$label" "$EV/$label.console.txt"
  fi
  xcrun simctl io "$UDID" screenshot "$EV/$label.png" > /dev/null 2>&1
  if banner "$EV/$label.png"; then
    echo "    $label: a system notification covers the top of the screen; looking again in 10 s" | tee -a "$EV/ios.retries"
    mv "$EV/$label.png" "$EV/$label.banner.png"; sleep 10
    xcrun simctl io "$UDID" screenshot "$EV/$label.png" > /dev/null 2>&1
  fi
  ax_dump "$label"
  kill "$pid" 2>/dev/null; wait "$pid" 2>/dev/null
  # A failed reading must not let a "never appeared" check pass: the text stays empty, so the screen is looked at once more
  # below, and only a second look that cannot be read either fails (run 52076785797: Vision threw three times on one picture).
  if ocr "$EV/$label.png" "$EV/$label.ocr.boxes.tsv" > "$EV/$label.ocr.txt" 2>"$EV/$label.ocr.err" && [ -s "$EV/$label.ocr.txt" ]; then
    printf '    %s: %s\n' "$label" "$(head -3 "$EV/$label.ocr.txt" | tr '\n' '|')"
    ! grep -q 'the fast recognizer' "$EV/$label.ocr.err" \
      || echo "    $label: read with the fast recognizer, which finds fewer lines ($label.png is the evidence)" | tee -a "$EV/ios.retries"
  else
    : > "$EV/$label.ocr.txt"
    echo "    $label: the screenshot could not be read ($(head -1 "$EV/$label.ocr.err"))" | tee -a "$EV/ios.retries"
  fi
  # Nothing read, or only the status bar (one line, the clock): the first frame had not rendered
  # yet (seen once on a cold CI simulator, after codeLoadSuccess: run
  # 37935781374). Look once more, 15 s later (the app brought forward); a
  # screen that stays blank still fails. Both shots are kept, and the retry is
  # logged so a slow render stays visible.
  if [ "$(grep -c . "$EV/$label.ocr.txt" 2>/dev/null)" -le 1 ]; then
    echo "    $label: nothing below the status bar was read; looking again in 15 s" | tee -a "$EV/ios.retries"
    xcrun simctl launch "$UDID" "$BID" "$@" >/dev/null 2>&1 || true   # forward if still running; started again if not
    sleep 15
    mv "$EV/$label.png" "$EV/$label.first.png"; mv "$EV/$label.ocr.txt" "$EV/$label.first.ocr.txt"
    xcrun simctl io "$UDID" screenshot "$EV/$label.png" > /dev/null 2>&1
    ax_dump "$label"
    mv "$EV/$label.ocr.boxes.tsv" "$EV/$label.first.ocr.boxes.tsv" 2>/dev/null || true
    ocr "$EV/$label.png" "$EV/$label.ocr.boxes.tsv" > "$EV/$label.ocr.txt" 2>>"$EV/$label.ocr.err" && [ -s "$EV/$label.ocr.txt" ] \
      || bad "$label: the screenshot could not be read, twice ($(tail -1 "$EV/$label.ocr.err"))"
    printf '    %s (again): %s\n' "$label" "$(head -3 "$EV/$label.ocr.txt" | tr '\n' '|')"
  fi
}
reads(){ grep -qx "$2" "$EV/$1.ocr.txt"; }   # the screen has a line exactly equal to $2

# --- P2 -------------------------------------------------------------------------
# On a cold CI runner the relay's first bundles/index.json has taken longer than the host's
# 10 s lookup timeout (the first P2 runs for #158 and #164: "no bundle", and every later step
# green). Ask until it answers quickly twice in a row (relay_warm, 2 minutes at most), and
# keep what that took: P2 then checks the host, and a slow relay stays visible.
phase "P2-P7"
relay_warm "http://localhost:$RELAY_PORT/bundles/index.json" | tee "$EV/relay-first-index.txt"
for p in /bundles/index.json "/bundles/latest?widgetVersion=1&caps="; do
  f="$EV/p2-relay-$(printf '%s' "${p%%\?*}" | tr '/' '_').txt"
  c=$(curl -s -m 30 -o "$f" -w '%{http_code}' "http://localhost:$RELAY_PORT$p")
  echo "    GET $p: HTTP $c: $(head -c 400 "$f" | tr '\n' ' ')"
  { echo "HTTP $c"; cat "$f"; } > "$f.status.txt"
done
relay_server_log "$EV/relay-A-1.log"
launch P2-v1
C="$EV/P2-v1.console.txt"
grep -q "KeliverHost: verifying manifests with portal-ed25519 ${PUB:0:8}" "$C" && ok "P2: the host verifies with this app's key" || bad "P2: no verification line"
grep -q "KeliverHost: loading http://localhost:$RELAY_PORT/bundles/v1/manifest.zipline.json" "$C" && grep -q "codeLoadSuccess" "$C" \
  && ok "P2: signed v1 loaded (codeLoadSuccess)" || bad "P2: v1 did not load"
# Which lookup the host must have used depends on the relay under test: one from
# tools 0.3.7 or earlier serves no bundles/index.json (the host falls back to
# /bundles/latest on the 404); from 0.3.8 it serves the index.
if [ "$(curl -s -o /dev/null -w '%{http_code}' http://localhost:$RELAY_PORT/bundles/index.json)" = 404 ]; then
  grep -q "KeliverHost: no bundles/index.json at http://localhost:$RELAY_PORT; asking bundles/latest" "$C" \
    && ok "P2: this relay serves no index; the host fell back to /bundles/latest on the 404" \
    || bad "P2: no fallback to /bundles/latest in the console"
else
  grep -q "KeliverHost: loading http://localhost:$RELAY_PORT/bundles/v1/manifest.zipline.json (index sequence 1," "$C" \
    && ! grep -q "asking bundles/latest" "$C" \
    && ok "P2: this relay serves bundles/index.json; the host looked v1 up through it" \
    || bad "P2: the relay serves an index, but the host did not look up through it"
fi
grep -q "codeLoadFailed" "$C" && bad "P2: a load failed (U28 would be an empty-URL failure): $(grep codeLoadFailed "$C" | head -1)" \
  || ok "P2: no failed load, so no empty-URL attempt (U28 absent)"
reads P2-v1 Inventory && ok "P2: the screen reads 'Inventory'" || bad "P2: 'Inventory' is not on the screen"
# local-maven: the host runs THIS checkout's keliver-treehouse-host, which names its build on
# standard output: the library change reached the simulator.
if [ "$LIBRARIES" = local-maven ]; then
  # -F, not a whole line: println writes the text and the newline apart, so another thread's
  # output can land between them (ConsoleLine.kt in the host template).
  tr -d '\r' < "$C" | grep -qF "keliver-treehouse-host $KELIVER_LOCAL_VERSION" \
    && ok "local-maven: the host printed '$(lm_marker)' (this checkout's library)" \
    || bad "local-maven: no '$(lm_marker)' line on the host's console: $(grep -m2 'keliver-treehouse-host' "$C" | tr '\n' ' ')"
fi

# --- P3 -------------------------------------------------------------------------
# A launch of its own, its console kept while the UI test taps (launch() would close it
# first), then a screenshot of the item, read like every other.
if [ -n "$TAP_BUILT" ]; then
  xcrun simctl terminate "$UDID" "$BID" >/dev/null 2>&1
  xcrun simctl launch --console-pty "$UDID" "$BID" > "$EV/P3.console.txt" 2>&1 &
  P3_PID=$!
  sleep 30
  tap_run P3 3 12; P3_RC=$?
  xcrun simctl io "$UDID" screenshot "$EV/P3.png" > /dev/null 2>&1
  ax_dump P3
  # P3b: the guest's back swipe, on this checkout's libraries only (Maven Central's 0.4 line has none).
  if [ "$LIBRARIES" = local-maven ]; then
    tap_swipe P3b \
      && ok "P3b: a swipe from the edge along Receive 10 takes the item screen back to the list and does not press it; a second one changes nothing" \
      || bad "P3b: the back swipe: $(grep -E 'error: |BackSwipe: |ios-tap: ' "$EV/P3b-swipe.log" | head -3 | cut -c1-200 | tr '\n' ' ')"
  fi
  kill "$P3_PID" 2>/dev/null; wait "$P3_PID" 2>/dev/null
  ocr "$EV/P3.png" "$EV/P3.ocr.boxes.tsv" > "$EV/P3.ocr.txt" 2>"$EV/P3.ocr.err"
  printf '    P3: %s\n' "$(grep 'On hand' "$EV/P3.ocr.txt" | head -1)"
  # P2 ran v1 from the network; this launch may start it from the cache (start policy parallel),
  # shown once the lookup confirms that same v1, or load it again (network-first).
  { took_release "$EV/P3.console.txt" "http://localhost:$RELAY_PORT/bundles/v1/manifest.zipline.json" 1 \
      || { grep -q "KeliverHost: loading http://localhost:$RELAY_PORT/bundles/v1/manifest.zipline.json" "$EV/P3.console.txt" \
        && grep -q "codeLoadSuccess .* source=network" "$EV/P3.console.txt"; }; } \
    && ok "P3: the presenter runs from the signed v1 (codeLoadSuccess)" || bad "P3: v1 did not load in P3's launch"
  [ "$P3_RC" = 0 ] && ok "P3: Add 1 three times on Espresso beans: 13, 14, 15, each observed ($(tap_steps P3) steps, P3-tap.log)" \
    || bad "P3: Add 1 three times on Espresso beans: $(tap_why P3)"
  reads P3 "On hand: 15" && ok "P3: the screen reads 'On hand: 15'" \
    || bad "P3: 'On hand: 15' is not on the screen: $(grep -i 'hand' "$EV/P3.ocr.txt" | head -2 | tr '\n' ' ')$(head -1 "$EV/P3.ocr.err")"
fi

# --- P4 -------------------------------------------------------------------------
V="$(curl -sf "http://localhost:$RELAY_PORT/doc?project=default&screen=inventory" | python3 -c 'import json,sys; print(json.load(sys.stdin)["version"])')"
# The size edit: target 2 is a StyledText on every leg (the legacy one, and the ported route's app component
# since MS4-32 slice 3b), both with an Int fontSize.
FS_LIT='{"kind": "dev.keliver.portal.document.PropValue.Lit", "tag": "i", "i": 30}'
cat > "$WORK/op-title.json" <<EOF
{"baseVersion": $V, "envelope": {"session": "reference-app-ios", "atMillis": 0}, "ops": [
 {"kind": "dev.keliver.portal.document.DocOp.SetProp", "target": 2, "name": "text",
  "value": {"kind": "dev.keliver.portal.document.PropValue.Lit", "tag": "s", "s": "Stockroom"}},
 {"kind": "dev.keliver.portal.document.DocOp.SetProp", "target": 2, "name": "fontSize",
  "value": $FS_LIT}]}
EOF
curl -s -X POST --data-binary @"$WORK/op-title.json" "http://localhost:$RELAY_PORT/ops?project=default&screen=inventory" > "$EV/ops-title.json"
grep -q '"ok":true' "$EV/ops-title.json" && ok "P4: the relay applied the title edit" || bad "P4: the edit was rejected: $(cat "$EV/ops-title.json")"
sleep 3
curl -s -m 900 -X POST http://localhost:$RELAY_PORT/publish > "$EV/publish-v2.log" 2>&1
grep -q 'publish OK: bundle v2' "$EV/publish-v2.log" && ok "P4: publish v2" || bad "P4: publish v2 failed"
cp "$STORE/bundles/v2/manifest.zipline.json" "$EV/manifest-v2.zipline.json" 2>/dev/null
launch P4-v2
{ { grep -q "loading http://localhost:$RELAY_PORT/bundles/v2/manifest.zipline.json" "$EV/P4-v2.console.txt" && grep -q "codeLoadSuccess" "$EV/P4-v2.console.txt"; } \
  || loaded_new "$EV/P4-v2.console.txt" "http://localhost:$RELAY_PORT/bundles/v2/manifest.zipline.json" 2; } \
  && ok "P4: the host loaded v2" || bad "P4: v2 did not load"
reads P4-v2 Stockroom && ok "P4: the screen reads 'Stockroom'" || bad "P4: 'Stockroom' is not on the screen"
# V2 (W6): this host reports to the relay. A relay that collects reports
# (GET /reports; not in tools 0.3.8 candidate 2 or earlier) must have counted
# v1's and v2's loads. An older relay is a SKIP, not a pass.
if [ "$(curl -s -o /dev/null -w '%{http_code}' -m 5 http://localhost:$RELAY_PORT/reports)" = 200 ]; then
  curl -s -m 5 http://localhost:$RELAY_PORT/reports > "$EV/relay-reports.json"
  python3 "$HERE/w5/relay_reports.py" "$EV/relay-reports.json" ios > "$EV/relay-reports.txt" 2>&1 \
    && ok "V2: the relay counted this host's loads of v1 and v2 (GET /reports)" || bad "V2: $(tail -1 "$EV/relay-reports.txt")"
else
  echo "  SKIP  V2: this relay serves no /reports (it predates W6); not counted"
fi
portal_down "$APP"

# --- P5 -------------------------------------------------------------------------
# Another app's identity: a COPY with its inherited pointer removed gets its own
# store, so its own key. A fresh install, so no cache or saved URL helps.
mkdir -p "$WORK/foreign"
cp -R "$APP" "$WORK/foreign/inventory"
FAPP="$WORK/foreign/inventory"
rm -rf "$FAPP/.gradle/keliver-store-path" "$FAPP/build" "$FAPP/host-ios/build"
portal_up "$FAPP" "$EV/relay-B.log" && ok "P5: a relay for the copy is up" || bad "P5: the copy's relay did not start"
FSTORE="$(cat "$FAPP/.gradle/keliver-store-path")"
FPUB="$(tr -d ' \n' < "$FSTORE/keys/ed25519.pub")"
[ "$FSTORE" != "$STORE" ] && [ "$FPUB" != "$PUB" ] && ok "P5: the copy has its own store and key (${FPUB:0:8}… vs ${PUB:0:8}…)" \
  || bad "P5: the copy shares the identity"
FV="$(curl -sf "http://localhost:$RELAY_PORT/doc?project=default&screen=inventory" | python3 -c 'import json,sys; print(json.load(sys.stdin)["version"])')"
sed -e "s/\"baseVersion\": [0-9]*/\"baseVersion\": $FV/" -e 's/"Stockroom"/"Foreign build"/' "$WORK/op-title.json" > "$WORK/op-foreign.json"
curl -s -X POST --data-binary @"$WORK/op-foreign.json" "http://localhost:$RELAY_PORT/ops?project=default&screen=inventory" > "$EV/ops-foreign.json"
curl -s -m 900 -X POST http://localhost:$RELAY_PORT/publish > "$EV/publish-foreign.log" 2>&1
grep -q 'publish OK' "$EV/publish-foreign.log" && ok "P5: the copy published a bundle signed with ITS key" || bad "P5: the copy did not publish"
sim_uninstall && sim_install "$APPB"
launch P5-foreign
C="$EV/P5-foreign.console.txt"
grep -q "verifying manifests with portal-ed25519 ${PUB:0:8}" "$C" && ok "P5: verification still uses this app's key" || bad "P5: verification key not seen"
grep -qE "codeLoadFailed.*(signature|verif)" "$C" && ok "P5: the foreign-signed bundle was refused on its signature" \
  || bad "P5: no signature refusal: $(grep -E 'codeLoad' "$C" | head -2 | tr '\n' ' ')"
grep -q "codeLoadSuccess" "$C" && bad "P5: something loaded" || ok "P5: no code loaded"
# The console lines above (a signature refusal, no codeLoadSuccess) are the
# proof; the screen says the same.
reads P5-foreign "Foreign build" && bad "P5: 'Foreign build' is on the screen" \
  || ok "P5: 'Foreign build' is not on the screen"
reads P5-foreign "Bundle did not load" && ok "P5: the host says the bundle did not load (not a blank screen)" \
  || bad "P5: no 'Bundle did not load': $(tr '\n' '|' < "$EV/P5-foreign.ocr.txt" | cut -c1-200)"
portal_down "$FAPP"

# --- P6 -------------------------------------------------------------------------
portal_up "$APP" "$EV/relay-A-2.log" || bad "P6: the relay did not come back"
launch P6-recover
grep -q "codeLoadSuccess" "$EV/P6-recover.console.txt" && ok "P6: this app's signed bundle loads again" || bad "P6: no load after recovery"
reads P6-recover Stockroom && ok "P6: the screen reads 'Stockroom'" || bad "P6: 'Stockroom' is not on the screen"
portal_down "$APP"

# --- P7 -------------------------------------------------------------------------
curl -sf -m 2 -o /dev/null http://localhost:$RELAY_PORT/devstate && bad "P7: a relay is still answering" || ok "P7: no bundle server is answering"
launch P7-offline
C="$EV/P7-offline.console.txt"
cache_start_after_failed_lookup "$C" && ok "P7: the lookup failed and the host started from its cache" \
  || bad "P7: it did not start from the cache"
grep -q "codeLoadSuccess" "$C" && ok "P7: code loaded offline (codeLoadSuccess), verified with this app's key" || bad "P7: no load offline"
reads P7-offline Stockroom && ok "P7: the screen reads 'Stockroom' offline" || bad "P7: 'Stockroom' is not on the screen"

# local-maven: after P7 this route runs W3's static rows (S2-S17d, with the app bridge B5 and MS4-23's
# R2 scenarios) and M0's T1-T4 (T2 builds the Benchmark and Release configurations), on the PORTED
# app. W2, W5's rows, WS6 and W8 stay on the other two routes: listed, never counted as passes.
if [ "$LIBRARIES" = local-maven ]; then
  echo "ROWS local-maven: P1-P7, W3 (S2-S17d, B5), R2 (a, a2, c), M0 (T1-T4)" >> "$EV/ios.results"
  phase "W3, R2: the static route"
  # shellcheck source=w3/ios-static.sh
  . "$HERE/w3/ios-static.sh"
  phase "M0: T1-T4"
  # shellcheck source=m0/site-v9.sh
  . "$HERE/m0/site-v9.sh"
  # M0's T2 builds the Benchmark and Release configurations, and a release-type build refuses an http://
  # REPORT_URL (checkReleaseUrls). W6 (above) pointed it at the relay's http://; on the other routes W5's
  # last row clears it (w5/ios-update.sh:121) before M0 runs, and this route skips W5. Clear it the same way.
  sed -i '' 's|REPORT_URL: String = "[^"]*"|REPORT_URL: String = ""|' "$CFG"
  grep -q 'REPORT_URL: String = ""' "$CFG" && ok "M0 (site): HostConfig's REPORT_URL cleared for T2's release-type builds (as W5 leaves it on the other routes)" \
    || bad "M0 (site): REPORT_URL was not cleared: T2's release builds would refuse the http:// one"
  # shellcheck source=m0/ios-timing.sh
  . "$HERE/m0/ios-timing.sh"
  # NF5 B2 S10: the prepared item screen, only when a run asked for it (ios-host.yml's nf5_kind input). LAST: it publishes a
  # bundle, changes the app's source for one build and leaves a newer sequence on the simulator, so nothing may run after it.
  if [ -n "${KELIVER_NF5_KIND:-}" ]; then
    echo "ROWS local-maven (NF5 kind row, last): NF5-K0..K5" >> "$EV/ios.results"
    phase "NF5: the prepared item screen"
    # shellcheck source=nf5/ios-kind.sh
    . "$HERE/nf5/ios-kind.sh"
  fi
  echo "SKIP W2, W5's rows, WS6 and W8: not on the local-maven route (W2's reference app is on the 0.4 line; the others have no generated-host reason to differ, so the repo-scaffold job runs them); M0's site is brought to v9 by m0/site-v9.sh" >> "$EV/ios.results"
  echo "  SKIP  W2, W5's rows, WS6 and W8: not on the local-maven route; the repo-scaffold job runs them"
  phase "the screenshots"
  shots
  [ -s "$EV/ios.retries" ] && echo "ios: $(grep -c . "$EV/ios.retries") launch(es) were repeated or looked at again (ios.retries):" && cat "$EV/ios.retries"
  echo "ios: passed $pass, failed $fail"
  [ "$fail" -eq 0 ]; exit $?
fi

phase "W3, R2: the static route"
# shellcheck source=w3/ios-static.sh
. "$HERE/w3/ios-static.sh"
phase "W2: the embedded host"
# shellcheck source=w2/ios-embed.sh
. "$HERE/w2/ios-embed.sh"
phase "W5: updates and reports"
# shellcheck source=w5/ios-update.sh
. "$HERE/w5/ios-update.sh"
phase "WS6: crash rollback"
# shellcheck source=ws6/ios-crash.sh
. "$HERE/ws6/ios-crash.sh"
phase "M0: T1-T4"
# shellcheck source=m0/ios-timing.sh
. "$HERE/m0/ios-timing.sh"
phase "W8: key rotation"
# shellcheck source=w8/ios-rotation.sh
. "$HERE/w8/ios-rotation.sh"

phase "the screenshots"
shots
# A relaunch can hide a first launch that printed nothing: say how many there were.
[ -s "$EV/ios.retries" ] && echo "ios: $(grep -c . "$EV/ios.retries") launch(es) were repeated or looked at again (ios.retries):" && cat "$EV/ios.retries"
echo "ios: passed $pass, failed $fail"
[ "$fail" -eq 0 ]
