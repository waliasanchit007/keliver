#!/usr/bin/env bash
#
# keliver-c8-rehearsal: C8's adopter path, end to end, on a fresh 0.5 app (docs/MS4_PLAN.md, C8).
#
#   scripts/keliver-c8-rehearsal.sh <work-dir> [--evidence <dir>] [--port <n>] [--avd <name>] [--maven <dir> --reuse]
#                                   [--no-device] [--ios] [--candidate] [--keep] [--night]
#   scripts/keliver-c8-rehearsal.sh --check-manifest <manifest.zipline.json> <index.json> <keliver-version>
#   scripts/keliver-c8-rehearsal.sh --check-deps <dependency-report.txt> <keliver-version>
#
# WHAT IT PROVES. A NEW app, made only by this checkout's scaffolders against this checkout's libraries (published
# into a disposable local Maven repository at a pre-release version, never ~/.m2), builds, publishes and renders,
# with the generated root as its ONLY widget system:
#   1. publish: ci/local-maven/publish.sh puts this checkout's libraries in <work>/maven at 0.5.0-local.<commit>;
#   2. keliver-init (0.5 line), keliver-new-device-target.sh, keliver-new-screen.sh Profile; the guest compiles and
#      its jsRuntimeClasspath names no keliver-material-* or keliver-layout-* and every dev.keliver artifact at
#      the published version;
#   3. keliver-new-publish-target.sh; a relay (this checkout's, on a FREE port, user.home inside <work>) claims a
#      scratch store bound per docs/STORE_IDENTITY.md (the app's .gradle/keliver-store-path pointer, the store's
#      owner marker); the 0.5 bundle is built with the fork's Zipline plugin and -Xes-long-as-bigint, published
#      (POST /publish) and its manifest checked: portal-ed25519 signature present (last), keliver.compose present,
#      engine quickjs-2026 in the index (WHICH key signed is proven on the device: the host verifies manifests only
#      with the key embedded in its APK, which step 4 compares with the store's key, and refuses a bundle that does
#      not verify, so a render of v1 is a verified signature by the app's key); keliver-publish (static) writes the same bundle into <work>/static;
#   4. keliver-new-production-host.sh, assembleDebug on the same repository; the host's debugRuntimeClasspath
#      has no keliver-material-*; the APK embeds the app's public key;
#   5. on an emulator (headless; one AVD, started here only if no device is up and shut down at the end) the host
#      is installed, pointed at the scratch relay (10.0.2.2:<port>), and the screen the generated root draws is
#      screenshotted and read back (uiautomator's text, logcat's host marker).
#   --ios adds the iOS host (keliver-new-ios-host.sh, a simulator build and screenshot); see its section below.
#   A missing emulator (none up, no --avd) is a FAILURE; only --no-device skips the device steps (a SKIP line).
#   --candidate is THE C8 run: it implies --ios, requires BOTH devices, and turns every SKIP into a failure.
#
# NEVER a persistent channel: no 0.5 bundle goes to a channel a 0.5 host reads before the freeze (C3a). The relay's
# store, keys and bundles live in <work>; its port is free, never :8077 or :8096; the isolation guard checks the
# JVM's effective user.home and the resolved store before the relay starts.
#
# Evidence: <evidence-dir> (default <work>/evidence): rehearsal.results (PASS/FAIL/SKIP lines), logs per step,
# the screenshots, logcat lines, the manifest and index. Exit 0 only when no step failed.
#
# AT THE CANDIDATE: run it on the release candidate's checkout with a fresh work directory
# (scripts/keliver-c8-rehearsal.sh /tmp/c8-<date> --avd <name> --candidate); a green run with a screenshot of the screen
# is C8's evidence. Heavy: 25-45 minutes (the publish and two Gradle builds), 6 GB free.
# Run it from a normal shell: inside a sandboxed agent session Apple's Vision cannot run (ocr.swift stops with
# CRImageReaderError.e5rtError ... 13), the OCR step is a SKIP, and --candidate turns that SKIP into a failure.
# The same error comes when the disk is nearly full (reference/inventory/ci/ocr.swift): keep 18 GB free with --ios.
#
# --check-manifest and --check-deps are the pure checks of steps 3 and 4, runnable on fixtures (the self-test,
# scripts/keliver-c8-rehearsal-selftest.sh, needs no device and no Gradle).
set -uo pipefail
# `| grepq`: `| grep` that reads all its input. `grep -q` stops at the first match, and under pipefail the writer's SIGPIPE then reads as no match.
grepq() { local rc=0; grep "$@" || rc=$?; cat >/dev/null; return "$rc"; }
HERE="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd -P)"
REPO="$(cd "$HERE/.." && pwd -P)"

# ---- the pure checks (also the self-test's) ---------------------------------------------------------------------
check_manifest() { # <manifest> <index> <kv>: prints one line per finding, exit 0 when the bundle is a 0.5 bundle
  python3 -I - "$1" "$2" "$3" <<'PY'
import json, sys
mp, ip, kv = sys.argv[1:4]
bad = 0
def say(ok, what):
    global bad
    print(('ok   ' if ok else 'FAIL ') + what)
    bad += 0 if ok else 1
try:
    raw = open(mp, encoding='utf-8').read()
    m = json.loads(raw)
    idx = json.loads(open(ip, encoding='utf-8').read())
except Exception as e:
    print('FAIL cannot read the manifest or the index: %s' % e); sys.exit(1)
unsigned = m.get('unsigned', {})
sigs = list(unsigned.get('signatures', {}))
say(bool(sigs) and sigs[-1] == 'portal-ed25519', 'manifest carries signatures (%s), portal-ed25519 last (the key itself is proven by the host verifying it on the device)' % ', '.join(sigs))
say(len(m.get('modules', {})) > 0, 'manifest names %d module(s)' % len(m.get('modules', {})))
say('keliver.compose' in raw, 'manifest carries keliver.compose (the generated root\'s level declaration)')
say('quickjs-2026' in raw or 'quickjs-2026' in json.dumps(idx), 'engine quickjs-2026 in the manifest or the index')
say('quickjs-2021' not in raw and 'quickjs-2021' not in json.dumps(idx), 'no quickjs-2021 anywhere')
sys.exit(1 if bad else 0)
PY
}

check_deps() { # <dependency report> <kv>: no legacy widget library, every dev.keliver artifact at <kv>
  local f="$1" kv="$2" arts others legacy
  arts="$(grep -oE 'dev\.keliver:[a-z0-9-]+:[0-9][0-9A-Za-z.+-]*' "$f" | sort -u)"
  [ -n "$arts" ] || { echo "FAIL the report names no dev.keliver artifact"; return 1; }
  legacy="$(printf '%s\n' "$arts" | grep -E 'dev\.keliver:keliver-(material|layout)' || true)"
  [ -z "$legacy" ] || { echo "FAIL legacy widget libraries on the classpath: $(echo $legacy)"; return 1; }
  others="$(printf '%s\n' "$arts" | grep -v ":$kv\$" || true)"
  [ -z "$others" ] || { echo "FAIL not at $kv: $(echo $others)"; return 1; }
  printf 'ok   %s dev.keliver artifacts, all at %s, none keliver-material-* or keliver-layout-*\n' "$(printf '%s\n' "$arts" | wc -l | tr -d ' ')" "$kv"
}

case "${1:-}" in
  --check-manifest) [ $# = 4 ] || { echo "usage: $0 --check-manifest <manifest> <index> <kv>" >&2; exit 2; }; check_manifest "$2" "$3" "$4"; exit $? ;;
  --list-avds)      "${ANDROID_HOME:-$HOME/Library/Android/sdk}/emulator/emulator" -list-avds; exit $? ;;
  --check-deps)     [ $# = 3 ] || { echo "usage: $0 --check-deps <report> <kv>" >&2; exit 2; }; check_deps "$2" "$3"; exit $? ;;
esac

# ---- arguments -------------------------------------------------------------------------------------------------
[ "$#" -ge 1 ] || { echo "usage: $0 <work-dir> [--evidence <dir>] [--port <n>] [--avd <name>] [--maven <dir> --reuse] [--no-device] [--ios] [--candidate] [--keep]" >&2; exit 2; }
WORK="$1"
shift
EVDIR=""; PORT=""; AVD=""; MAVEN=""; REUSE=0; DEVICE=1; IOS=0; KEEP=0; CANDIDATE=0; NODEVICE=0; NIGHT=0
while [ "$#" -gt 0 ]; do
  case "$1" in
    --evidence) EVDIR="${2:?--evidence needs a directory}"; shift ;;
    --port)     PORT="${2:?--port needs a number}"; shift ;;
    --avd)      AVD="${2:?--avd needs a name}"; shift ;;
    --maven)    MAVEN="${2:?--maven needs a directory}"; shift ;;
    --reuse)    REUSE=1 ;;      # --maven already holds an earlier publish of this checkout: skip publishing
    --no-device) DEVICE=0; NODEVICE=1 ;;
    --ios)      IOS=1 ;;
    --candidate) CANDIDATE=1; IOS=1 ;;   # THE C8 run: both devices required, any SKIP is a failure
    --keep)     KEEP=1 ;;       # leave the relay running at the end (never the default)
    --night)    NIGHT=1 ;;      # MS4-14b: the home screen also shows a theme read, and the emulator is screenshotted in dark mode too
    *) echo "unknown option $1" >&2; exit 2 ;;
  esac
  shift
done
[ "$CANDIDATE" = 0 ] || [ "$NODEVICE" = 0 ] || { echo "--candidate requires both devices: it cannot be combined with --no-device" >&2; exit 2; }
case "$WORK" in /*) ;; *) echo "the work directory must be absolute" >&2; exit 2 ;; esac
case "$WORK/" in "$HOME/.m2/"*|"$HOME/.keliver-portal/"*|"$HOME/.gradle/"*|"$HOME/.konan/"*) echo "never $WORK: the work directory is disposable and not a tool cache" >&2; exit 2 ;; esac
[ ! -e "$WORK" ] || { echo "$WORK exists: the work directory must be fresh (a store bound to an earlier app would be refused)" >&2; exit 2; }
[ -n "$MAVEN" ] || MAVEN="$WORK/maven"
case "$MAVEN" in /*) ;; *) echo "--maven must be absolute" >&2; exit 2 ;; esac
case "$MAVEN/" in "$HOME/.m2/"*) echo "never ~/.m2" >&2; exit 2 ;; esac
if [ "$REUSE" = 1 ]; then
  [ -f "$MAVEN/keliver-ref-app.env" ] || { echo "--reuse: $MAVEN holds no earlier publish (keliver-ref-app.env)" >&2; exit 2; }
elif [ "$MAVEN" != "$WORK/maven" ] && [ -e "$MAVEN" ]; then
  echo "$MAVEN exists: pass --reuse to take its publish, or name a fresh directory" >&2; exit 2
fi
if [ -n "$PORT" ]; then
  case "$PORT" in *[!0-9]*|"") echo "--port must be a number" >&2; exit 2 ;; esac
  case "$PORT" in 8077|8096|8080|8076) echo "port $PORT is the owner's portal or the dev server's: use a free port" >&2; exit 2 ;; esac
  [ "$PORT" -ge 1024 ] && [ "$PORT" -le 65000 ] || { echo "--port must be between 1024 and 65000 (the editor takes port+19)" >&2; exit 2; }
fi
mkdir -p "$WORK/home"
WORK="$(cd "$WORK" && pwd -P)"
[ -n "$EVDIR" ] || EVDIR="$WORK/evidence"
mkdir -p "$EVDIR"; EV="$(cd "$EVDIR" && pwd -P)"
[ "$MAVEN" = "$WORK/maven" ] || MAVEN="$(cd "$MAVEN" && pwd -P)"

# A free port: the relay's and the editor's (port + 19) must both answer nothing now.
busy() { curl -s -m 2 -o /dev/null "http://127.0.0.1:$1/" 2>/dev/null || nc -z 127.0.0.1 "$1" 2>/dev/null; }
if [ -z "$PORT" ]; then
  for p in 18477 18577 18677 18777 18877 18977; do
    busy "$p" || busy $((p + 19)) || { PORT="$p"; break; }
  done
  [ -n "$PORT" ] || { echo "no free port among 18477..18977" >&2; exit 2; }
else
  busy "$PORT" && { echo "port $PORT already answers: a relay this run did not start" >&2; exit 2; }
fi

pass=0; fail=0
RES="$EV/rehearsal.results"; : > "$RES"
ok()   { printf '  PASS  %s\n' "$1"; pass=$((pass + 1)); echo "PASS $1" >> "$RES"; }
bad()  { printf '  FAIL  %s\n' "$1"; fail=$((fail + 1)); echo "FAIL $1" >> "$RES"; }
skip() { # under --candidate a SKIP is a failure: nothing may be left unproven
  if [ "$CANDIDATE" = 1 ]; then bad "(--candidate: no SKIP allowed) $1"; return 0; fi
  printf '  SKIP  %s\n' "$1"; echo "SKIP $1" >> "$RES"
}
step() { printf '\n=== %s\n' "$1"; date '+    %H:%M:%S'; }
finish() { echo; echo "RESULT: $pass passed, $fail failed (evidence: $EV)"; echo "RESULT: $pass passed, $fail failed" >> "$RES"; [ "$fail" = 0 ]; }
die() { bad "$1"; shift; [ "$#" -gt 0 ] && "$@"; cleanup; finish; exit 1; }

# The isolation the reference app's harness uses: every JVM here has user.home = <work>/home, so the relay's store,
# its keys and its state are inside <work>; the owner's ~/.keliver-portal is never read or written.
export JAVA_TOOL_OPTIONS="${JAVA_TOOL_OPTIONS:-} -Duser.home=$WORK/home"
unset PORTAL_STORE KELIVER_USE_MAVEN_LOCAL KELIVER_VERSION
ADB="${ANDROID_HOME:-$HOME/Library/Android/sdk}/platform-tools/adb"
EMULATOR="${ANDROID_HOME:-$HOME/Library/Android/sdk}/emulator/emulator"
SERIAL=""; EMU_STARTED=0; EMU_PID=""; PORTAL=""; APP="$WORK/app"; RELAY_UP=0; IOS_UDID=""

cleanup() {
  [ "$RELAY_UP" = 1 ] && [ "$KEEP" = 0 ] && [ -n "$PORTAL" ] && { ( cd "$APP" && "$PORTAL" stop . >/dev/null 2>&1 ); RELAY_UP=0; }
  if [ -n "$SERIAL" ] && [ -x "$ADB" ]; then
    "$ADB" -s "$SERIAL" uninstall c8.rehearsal.host >/dev/null 2>&1 || true
    [ "$EMU_STARTED" = 1 ] && "$ADB" -s "$SERIAL" emu kill >/dev/null 2>&1
  fi
  # The emulator this run started is killed by PID too, so one that never came up (SERIAL empty) does not outlive it.
  if [ "$EMU_STARTED" = 1 ] && [ -n "$EMU_PID" ]; then
    sleep 2; kill "$EMU_PID" >/dev/null 2>&1 || true
    EMU_STARTED=0; EMU_PID=""
  fi
  if [ -n "$IOS_UDID" ]; then
    xcrun simctl shutdown "$IOS_UDID" >/dev/null 2>&1; xcrun simctl delete "$IOS_UDID" >/dev/null 2>&1; IOS_UDID=""
  fi
  return 0
}
trap cleanup EXIT

# shellcheck source=../reference/inventory/ci/local-maven/route.sh
. "$REPO/reference/inventory/ci/local-maven/route.sh"
# shellcheck source=keliver-test-isolation-guard.sh
. "$REPO/scripts/keliver-test-isolation-guard.sh"
gr() { ( cd "$1" && shift && ./gradlew --console=plain --no-daemon -Dmaven.repo.local="$MAVEN" "$@" ); }

echo "C8 rehearsal: work $WORK, relay :$PORT, evidence $EV"

# ---- 1. publish this checkout's libraries ----------------------------------------------------------------------
step "1. this checkout's libraries, published into a disposable repository"
if [ "$REUSE" = 1 ]; then
  ok "the publish of an earlier run is reused ($MAVEN)"
elif bash "$REPO/reference/inventory/ci/local-maven/publish.sh" "$MAVEN" android "$EV" > "$EV/publish-libraries.log" 2>&1; then
  ok "libraries published into $MAVEN: $(grep -m1 'KELIVER_LOCAL_VERSION' "$MAVEN/keliver-ref-app.env")"
else
  bad "the local-maven publish failed"; tail -20 "$EV/publish-libraries.log"; finish; exit 1
fi
export KELIVER_LOCAL_MAVEN="$MAVEN"
lm_load || die "$LM_ERROR"
KV="$KELIVER_LOCAL_VERSION"
case "$KV" in 0.5.*) ok "the version is on the 0.5 line: $KV (the $KELIVER_LINE line: $ZIPLINE_GROUP $TOOLCHAIN_ZIPLINE, Kotlin $TOOLCHAIN_KOTLIN)" ;;
              *) die "the published version $KV is not on the 0.5 line" ;; esac

# ---- 2. a new app: keliver-init, the device target, a second screen ---------------------------------------------
step "2. keliver-init (0.5), keliver-new-device-target.sh, keliver-new-screen.sh Profile"
KELIVER_VERSION="$KV" KELIVER_USE_MAVEN_LOCAL=1 bash "$REPO/scripts/keliver-init" Acme "$APP" > "$EV/init.log" 2>&1 \
  && ok "keliver-init scaffolds a 0.5 app at $KV (mavenLocal first)" || die "keliver-init failed" tail -8 "$EV/init.log"
# The app's mavenLocal() is this run's repository for EVERY Gradle that builds the app, the relay's publish included
# (it runs the app's own Gradle with no -D of ours): gradle.properties carries the system property.
printf '\nsystemProp.maven.repo.local=%s\n' "$MAVEN" >> "$APP/gradle.properties"
( cd "$APP" && bash "$REPO/scripts/keliver-new-device-target.sh" && bash "$REPO/scripts/keliver-new-screen.sh" Profile ) > "$EV/device-target.log" 2>&1 \
  && ok "keliver-new-device-target.sh and keliver-new-screen.sh Profile run on the app" || die "device target / new screen failed" tail -8 "$EV/device-target.log"
# MS4-14b (--night): the home screen reads the host's theme (a guest's `colorScheme.primary.luminance()`, MS4-14) and shows it
# as text, so a dark-mode switch on the device changes what the GUEST reads, beside every colour the host draws.
if [ "$NIGHT" = 1 ]; then
  python3 -I - "$APP/src/jsMain/kotlin/screens/home.kt" <<'PY' && ok "--night: the home screen shows a guest-read theme colour (primary's luminance, per mille)" || die "--night: could not add the theme read to home.kt"
import sys
p = sys.argv[1]
s = open(p, encoding='utf-8').read()
s = s.replace('import dev.keliver.compose.material3.Button\n',
              'import dev.keliver.compose.material3.Button\nimport dev.keliver.compose.material3.MaterialTheme\nimport dev.keliver.compose.ui.graphics.luminance\n', 1)
anchor = '    b.items.forEach { item ->'
assert anchor in s
s = s.replace(anchor, '    Text(text = "primary luminance ${(MaterialTheme.colorScheme.primary.luminance() * 1000).toInt()}")\n' + anchor, 1)
open(p, 'w', encoding='utf-8').write(s)
PY
fi
# What a Zipline guest needs: the fork's plugin, Long as a BigInt.
grep -q "id 'dev.keliver.zipline'" "$APP/build.gradle" && grep -q -- '-Xes-long-as-bigint' "$APP/build.gradle" \
  && grep -q "dev.keliver:keliver-compose-root-protocol-guest:$KV" "$APP/build.gradle" \
  && ok "the guest: the fork's Zipline plugin, -Xes-long-as-bigint, the generated root's protocol library" || bad "the guest's build file lacks the fork's plugin, -Xes-long-as-bigint or the root's protocol"
( cd "$APP" && git init -q . 2>/dev/null; git add -A >/dev/null 2>&1; git -c user.name=c8 -c user.email=c8@invalid commit -qm "keliver-init + device target + Profile" ) >/dev/null 2>&1 || true
gr "$APP" compileKotlinJs > "$EV/compile.log" 2>&1 && grep -q "BUILD SUCCESSFUL" "$EV/compile.log" \
  && ok "the guest compiles (compileKotlinJs) against this checkout's libraries" \
  || { bad "compileKotlinJs failed"; grep -E "^e: |What went wrong" -A6 "$EV/compile.log" | head -30; finish; exit 1; }
gr "$APP" -q dependencies --configuration jsRuntimeClasspath > "$EV/guest-dependencies.txt" 2>&1
if r="$(check_deps "$EV/guest-dependencies.txt" "$KV")"; then ok "the guest (jsRuntimeClasspath): ${r#ok   }"; else bad "the guest's dependencies: ${r#FAIL }"; fi

# ---- 3. publish wiring, a relay on a free port, a bound scratch store, the signed bundle -------------------------
step "3. keliver-new-publish-target.sh, the scratch relay and store, the 0.5 bundle"
( cd "$APP" && bash "$REPO/scripts/keliver-new-publish-target.sh" ) > "$EV/publish-target.log" 2>&1 \
  && ok "keliver-new-publish-target.sh wired publishing (the fork's plugin, the compose manifest)" || die "keliver-new-publish-target.sh failed" cat "$EV/publish-target.log"
( cd "$APP" && git add -A >/dev/null 2>&1; git -c user.name=c8 -c user.email=c8@invalid commit -qm "publish wiring" ) >/dev/null 2>&1 || true
lm_relay_kit "$WORK/relay-kit" "$EV/relay-build.log" && PORTAL="$WORK/relay-kit/bin/keliver-portal" \
  && ok "the relay is this checkout's (portal-relay installDist, laid out as the tools bundle lays it out)" || die "$LM_ERROR"
python3 -I -c 'import json,sys; p=sys.argv[1]; c=json.load(open(p)); c["port"]=int(sys.argv[2]); open(p,"w").write(json.dumps(c,indent=2)+"\n")' \
  "$APP/keliver.portal.json" "$PORT" && ok "the relay's port is $PORT (keliver.portal.json), not :8077" || die "could not set the relay's port"
keliver_require_isolated_store "$WORK" "$APP" > "$EV/guard.log" 2>&1 \
  && ok "isolation guard: the JVM's user.home and the resolved store are inside $WORK" || die "isolation guard refused" cat "$EV/guard.log"
( cd "$APP" && nohup "$PORTAL" --no-editor-build . > "$EV/relay.log" 2>&1 & )
RELAY_UP=1   # from the launch on: a relay that answers late (or never) is still stopped by cleanup
up=0; for _ in $(seq 1 60); do curl -sf -m 2 -o /dev/null "http://127.0.0.1:$PORT/devstate" && { up=1; break; }; sleep 3; done
[ "$up" = 1 ] && ok "the relay answers on :$PORT" || die "the relay never answered" tail -30 "$EV/relay.log"
STORE="$(cat "$APP/.gradle/keliver-store-path" 2>/dev/null || true)"
# STORE_IDENTITY: the pointer (app -> store) and the owner marker (store -> app), mutual, inside the work directory.
case "$STORE" in "$WORK"/*) ok "the store is bound by the app's pointer and lies inside the work directory: ${STORE#$WORK/}" ;;
                 *) die "the app's store pointer ($STORE) is missing or outside $WORK" ;; esac
[ "$(cat "$STORE/owner" 2>/dev/null)" = "$(cd "$APP" && pwd -P)" ] \
  && ok "the store's owner marker names this app (the mutual binding of docs/STORE_IDENTITY.md)" || bad "the store's owner marker does not name $APP: $(cat "$STORE/owner" 2>/dev/null)"
[ "$(bash "$REPO/scripts/keliver-store-path.sh" "$APP" 2>/dev/null)" = "$STORE" ] \
  && ok "keliver-store-path.sh (the shell mirror) resolves the same store" || bad "keliver-store-path.sh resolves another store"
[ -f "$STORE/keys/ed25519.pub" ] && [ -f "$STORE/keys/ed25519.priv" ] && ok "the store holds the app's disposable signing identity" || die "no signing identity in the store"
PUB="$(tr -d ' \n' < "$STORE/keys/ed25519.pub")"
for s in home profile; do
  curl -sf "http://127.0.0.1:$PORT/doc?project=default&screen=$s" > "$EV/doc-$s.json"
  n="$(grep -o 'DocNode.RawCode' "$EV/doc-$s.json" | wc -l | tr -d ' ')"; w="$(grep -o 'DocNode.Widget' "$EV/doc-$s.json" | wc -l | tr -d ' ')"
  [ -s "$EV/doc-$s.json" ] && [ "$n" = 0 ] && [ "$w" -ge 3 ] && ok "the editor's ingest reads $s: $w widget nodes, 0 RawCode" || bad "the editor's ingest of $s: $n RawCode, $w widgets"
done
curl -s -m 900 -X POST "http://127.0.0.1:$PORT/publish" > "$EV/publish-v1.log" 2>&1
grep -q 'publish OK: bundle v1' "$EV/publish-v1.log" && ok "published v1 to the scratch relay: $(grep -m1 'publish OK' "$EV/publish-v1.log")" || die "publish v1 failed" tail -20 "$EV/publish-v1.log"
cp "$STORE/bundles/v1/manifest.zipline.json" "$EV/manifest-v1.zipline.json"
curl -sf "http://127.0.0.1:$PORT/bundles/index.json" > "$EV/index.json" || cp "$STORE/bundles/index.json" "$EV/index.json" 2>/dev/null
m="$(check_manifest "$EV/manifest-v1.zipline.json" "$EV/index.json" "$KV")"; mrc=$?
printf '%s\n' "$m" | sed 's/^/    /'
[ "$mrc" = 0 ] && ok "the bundle: signed, keliver.compose present, engine quickjs-2026" || bad "the bundle's manifest or index is not a 0.5 bundle"
# The static route, with no relay: keliver-publish into its own layout (a second bundle of the same app, same key).
KELIVER_RELAY_HOME="$WORK/relay-kit/relay" bash "$WORK/relay-kit/bin/keliver-publish" "$APP" --out "$WORK/static" --init > "$EV/keliver-publish.log" 2>&1 \
  && ls "$WORK/static/bundles/index.json" >/dev/null 2>&1 \
  && ok "keliver-publish (static, no relay) wrote $(ls "$WORK/static/bundles" | tr '\n' ' ')" || bad "keliver-publish failed"; tail -3 "$EV/keliver-publish.log" 2>/dev/null | sed 's/^/    /'

# ---- 4. the Android host ----------------------------------------------------------------------------------------
step "4. keliver-new-production-host.sh, assembleDebug on the same repository"
HOST_ID=c8.rehearsal.host
( cd "$APP" && bash "$REPO/scripts/keliver-new-production-host.sh" --bundle-server "http://10.0.2.2:$PORT" --application-id "$HOST_ID" ) > "$EV/host-scaffold.log" 2>&1 \
  && ok "keliver-new-production-host.sh scaffolded host-android/ (the key from the app's store)" || die "the host scaffold failed" tail -10 "$EV/host-scaffold.log"
lm_add_repository "$APP/host-android/settings.gradle" && ok "host-android resolves dev.keliver only from the local repository" || die "$LM_ERROR"
printf 'sdk.dir=%s\n' "${ANDROID_HOME:-$HOME/Library/Android/sdk}" > "$APP/host-android/local.properties"
gr "$APP" -p host-android assembleDebug -Pkeliver.updates=next-launch > "$EV/host-build.log" 2>&1 && grep -q "BUILD SUCCESSFUL" "$EV/host-build.log" \
  && ok "the host builds (assembleDebug)" || { bad "the host build failed"; grep -E "^e: |What went wrong" -A8 "$EV/host-build.log" | head -30; finish; exit 1; }
gr "$APP" -q -p host-android dependencies --configuration debugRuntimeClasspath > "$EV/host-dependencies.txt" 2>&1
if r="$(check_deps "$EV/host-dependencies.txt" "$KV")"; then ok "the host (debugRuntimeClasspath): ${r#ok   }"; else bad "the host's dependencies: ${r#FAIL }"; fi
APK="$(find "$APP/host-android/build/outputs/apk/debug" -name '*.apk' | head -1)"; cp "$APK" "$EV/production-host.apk"
EMB="$(unzip -p "$EV/production-host.apk" assets/keliver/portal_ed25519.pub 2>/dev/null | tr -d ' \n')"
[ -n "$EMB" ] && [ "$EMB" = "$PUB" ] && ok "the APK embeds the app's public key (${PUB:0:16}…)" || bad "the embedded key is not the app's"

# ---- 5. render on the emulator ----------------------------------------------------------------------------------
step "5. install on the emulator, point it at the scratch relay, read the screen"
if [ "$DEVICE" = 0 ]; then
  skip "the emulator steps (--no-device)"
else
  "$ADB" start-server >/dev/null 2>&1
  SERIAL="${ANDROID_SERIAL:-}"
  [ -n "$SERIAL" ] && case "$SERIAL" in emulator-*) ;; *) echo "refusing $SERIAL: only an emulator (never a phone)" >&2; SERIAL="" ;; esac
  up_serial() { "$ADB" devices | awk 'NR>1 && $2=="device" && $1 ~ /^emulator-/ {print $1; exit}'; }
  [ -n "$(up_serial)" ] || {
    # A missing device is a FAILURE (a run that never rendered must not exit 0); only --no-device skips the step.
    [ -n "$AVD" ] || { bad "no emulator is up and no --avd was given (pass --avd <name>, or --no-device to skip the device steps)"; DEVICE=0; }
    if [ "$DEVICE" = 1 ]; then
      nohup "$EMULATOR" -avd "$AVD" -no-window -no-audio -no-boot-anim -no-snapshot -gpu swiftshader_indirect > "$EV/emulator.log" 2>&1 < /dev/null &
      EMU_PID=$!
      EMU_STARTED=1
      for _ in $(seq 1 90); do [ -n "$(up_serial)" ] && break; sleep 2; done
    fi
  }
fi
if [ "$DEVICE" = 1 ]; then
  SERIAL="$(up_serial)"
  [ -n "$SERIAL" ] || die "no emulator came up"
  for _ in $(seq 1 90); do [ "$("$ADB" -s "$SERIAL" shell getprop sys.boot_completed 2>/dev/null | tr -d '\r')" = 1 ] && break; sleep 2; done
  # Settings persist in the AVD's data image: change them only on the emulator this run started (and throws away).
  if [ "$EMU_STARTED" = 1 ]; then
    for k in window_animation_scale transition_animation_scale animator_duration_scale; do "$ADB" -s "$SERIAL" shell settings put global $k 0 >/dev/null 2>&1; done
    "$ADB" -s "$SERIAL" shell settings put global hide_error_dialogs 1 >/dev/null 2>&1
  fi
  "$ADB" -s "$SERIAL" shell input keyevent KEYCODE_WAKEUP >/dev/null 2>&1; "$ADB" -s "$SERIAL" shell wm dismiss-keyguard >/dev/null 2>&1
  echo "    device $SERIAL: api $("$ADB" -s "$SERIAL" shell getprop ro.build.version.sdk | tr -d '\r')" | tee "$EV/device.txt"
  HW="$("$ADB" -s "$SERIAL" shell getprop ro.hardware | tr -d '\r')"
  case "$HW" in ranchu|goldfish) ;; *) die "$SERIAL is not an emulator (ro.hardware='$HW')" ;; esac
  "$ADB" -s "$SERIAL" uninstall "$HOST_ID" >/dev/null 2>&1
  "$ADB" -s "$SERIAL" install -r "$EV/production-host.apk" > "$EV/install.log" 2>&1 && ok "the host is installed on $SERIAL" || die "install failed" cat "$EV/install.log"
  # The host looks its bundle up ONCE per start with a 5 s connect timeout, and a fresh emulator's route to the host
  # machine can come up after adb answers (ci/device.sh: run 47569830849): radios on, then wait until the DEVICE
  # reaches the relay's address, up to 4 minutes (toybox nc, an HTTP request answered with a status line).
  "$ADB" -s "$SERIAL" shell settings put global airplane_mode_on 0 >/dev/null 2>&1
  "$ADB" -s "$SERIAL" shell svc wifi enable >/dev/null 2>&1; "$ADB" -s "$SERIAL" shell svc data enable >/dev/null 2>&1
  reach_start=$SECONDS; reached=0
  while [ $((SECONDS - reach_start)) -lt 240 ]; do
    "$ADB" -s "$SERIAL" shell "printf 'GET /devstate HTTP/1.0\r\n\r\n' | toybox nc -w 2 10.0.2.2 $PORT" 2>/dev/null | tr -d '\r' | grepq -q '^HTTP/' && { reached=1; break; }
    sleep 3
  done
  { echo "reached=$reached after $((SECONDS - reach_start)) s"; "$ADB" -s "$SERIAL" shell ip route 2>&1; "$ADB" -s "$SERIAL" shell ip addr 2>&1 | grep -E "inet |^[0-9]+:"; } > "$EV/emulator-network.txt" 2>&1
  [ "$reached" = 1 ] && ok "the emulator reaches the scratch relay (10.0.2.2:$PORT) after $((SECONDS - reach_start)) s" \
    || bad "the emulator did not reach 10.0.2.2:$PORT within 240 s (emulator-network.txt)"
  "$ADB" -s "$SERIAL" logcat -c
  CMP="$("$ADB" -s "$SERIAL" shell cmd package resolve-activity --brief -a android.intent.action.MAIN -c android.intent.category.LAUNCHER "$HOST_ID" | tail -1 | tr -d '\r')"
  "$ADB" -s "$SERIAL" shell am start -n "$CMP" > "$EV/launch.log" 2>&1
  # Wait for the screen's text in the UI; relaunch the host once if it has not appeared (a slow first load).
  seen=0
  for attempt in 1 2; do
    for _ in $(seq 1 30); do
      "$ADB" -s "$SERIAL" shell uiautomator dump /sdcard/c8-ui.xml >/dev/null 2>&1 && "$ADB" -s "$SERIAL" pull /sdcard/c8-ui.xml "$EV/ui.xml" >/dev/null 2>&1
      grep -q 'Refresh' "$EV/ui.xml" 2>/dev/null && { seen=1; break; }
      sleep 2
    done
    [ "$seen" = 1 ] && break
    "$ADB" -s "$SERIAL" shell am force-stop "$HOST_ID"; sleep 2; "$ADB" -s "$SERIAL" shell am start -n "$CMP" >/dev/null 2>&1
  done
  "$ADB" -s "$SERIAL" logcat -d -v threadtime > "$EV/logcat-full.txt"
  grep -iE 'keliver|zipline|AndroidRuntime|FATAL' "$EV/logcat-full.txt" | head -80 > "$EV/logcat-keliver.txt"
  if [ "$seen" = 1 ]; then
    ok "the screen the generated root draws is on the device: uiautomator reads $(grep -o 'text="[^"]\+"' "$EV/ui.xml" | grep -v 'text=""' | head -6 | tr '\n' ' ')"
  else
    bad "the home screen's text never reached the device's UI (see ui.xml, logcat-keliver.txt)"
  fi
  grep -q "keliver-treehouse-host $KV" "$EV/logcat-full.txt" && ok "logcat: the host started ($(grep -m1 "keliver-treehouse-host $KV" "$EV/logcat-full.txt" | sed 's/.*keliver-treehouse-host/keliver-treehouse-host/'))" \
    || bad "logcat: no 'keliver-treehouse-host $KV' marker"
  grep -q 'FATAL EXCEPTION' "$EV/logcat-full.txt" && bad "logcat: a fatal exception (logcat-keliver.txt)" || ok "logcat: no fatal exception"
  # portal-relay keeps no request log: the host's own line is the proof that the bundle came over the network from
  # the scratch relay (never a cache), the same line the reference app's start-lines check reads.
  grep -qE "KeliverHost: codeLoadSuccess modules=[0-9]+ sequence=1 source=network" "$EV/logcat-full.txt" \
    && ok "logcat: the host loaded bundle v1 from the scratch relay ($(grep -m1 -oE 'codeLoadSuccess modules=[0-9]+ sequence=1 source=network' "$EV/logcat-full.txt"))" \
    || bad "logcat: no 'codeLoadSuccess ... sequence=1 source=network' line (the host did not load v1 from 10.0.2.2:$PORT)"
  "$ADB" -s "$SERIAL" exec-out screencap -p > "$EV/screen-home.png" 2>/dev/null
  v="$(python3 -I "$REPO/reference/inventory/ci/shot.py" "$EV/screen-home.png")"; echo "    screencap: $v"
  case "$v" in *VALID) ok "screenshot of the screen: $EV/screen-home.png ($v)" ;; *) bad "the screenshot is not a picture ($v)" ;; esac
  # MS4-14b (--night): the same screen in dark mode, on the emulator only. The host's Material 3 theme follows the system
  # setting, so the guest's read changes and the host's colours (the screenshot) change with it, on a screen that stayed up.
  if [ "$NIGHT" = 1 ]; then
    read_lum() { "$ADB" -s "$SERIAL" shell uiautomator dump /sdcard/c8-ui.xml >/dev/null 2>&1 && "$ADB" -s "$SERIAL" pull /sdcard/c8-ui.xml "$EV/ui-$1.xml" >/dev/null 2>&1; grep -o 'primary luminance [0-9]*' "$EV/ui-$1.xml" 2>/dev/null | head -1; }
    "$ADB" -s "$SERIAL" shell cmd uimode night no >/dev/null 2>&1; sleep 4
    LIGHT_LUM="$(read_lum light)"
    "$ADB" -s "$SERIAL" shell cmd uimode night yes >/dev/null 2>&1
    DARK_LUM=""
    for _ in $(seq 1 20); do sleep 2; DARK_LUM="$(read_lum dark)"; [ -n "$DARK_LUM" ] && [ "$DARK_LUM" != "$LIGHT_LUM" ] && break; done
    "$ADB" -s "$SERIAL" exec-out screencap -p > "$EV/screen-home-dark.png" 2>/dev/null
    "$ADB" -s "$SERIAL" shell cmd uimode night no >/dev/null 2>&1
    echo "    guest-read: light '$LIGHT_LUM', dark '$DARK_LUM'"
    [ -n "$LIGHT_LUM" ] && [ -n "$DARK_LUM" ] && [ "$LIGHT_LUM" != "$DARK_LUM" ] \
      && ok "a guest's colorScheme.primary.luminance() read changes with the system setting: light '$LIGHT_LUM', dark '$DARK_LUM'" \
      || bad "the guest-read theme colour did not change with the night mode (light '$LIGHT_LUM', dark '$DARK_LUM'; ui-light.xml, ui-dark.xml)"
    v="$(python3 -I "$REPO/reference/inventory/ci/shot.py" "$EV/screen-home-dark.png")"
    case "$v" in *VALID) ok "screenshot in dark mode: $EV/screen-home-dark.png ($v)" ;; *) bad "the dark screenshot is not a picture ($v)" ;; esac
    cmp -s "$EV/screen-home.png" "$EV/screen-home-dark.png" && bad "the light and dark screenshots are identical" || ok "the light and dark screenshots differ"
  fi
fi

# ---- 6. the iOS host --------------------------------------------------------------------------------------------
if [ "$IOS" = 1 ]; then
  step "6. the iOS host: its own library publish (the simulator klibs), keliver-new-ios-host.sh, xcodebuild, the simulator"
  # The Android publish carries no iOS klibs: a second repository of the same checkout, the same version.
  MAVEN_IOS="$WORK/maven-ios"
  # The version names this checkout's commit: a commit made between the two publishes would split them, and
  # the host would ask the simulator repository for a version it does not hold.
  if bash "$REPO/reference/inventory/ci/local-maven/publish.sh" "$MAVEN_IOS" ios "$EV" > "$EV/publish-libraries-ios.log" 2>&1 \
     && [ "$(sed -n 's/^KELIVER_LOCAL_VERSION=//p' "$MAVEN_IOS/keliver-ref-app.env")" = "$KV" ]; then
    ok "libraries published for the simulator into $MAVEN_IOS ($(grep -m1 KELIVER_LOCAL_VERSION "$MAVEN_IOS/keliver-ref-app.env"))"
    IOS_ID=c8.rehearsal.ioshost
    ( cd "$APP" && bash "$REPO/scripts/keliver-new-ios-host.sh" --bundle-server "http://localhost:$PORT" --bundle-id "$IOS_ID" ) > "$EV/ios-host-scaffold.log" 2>&1 \
      && ok "keliver-new-ios-host.sh scaffolded host-ios/ (the key from the app's store)" || { bad "the iOS host scaffold failed"; tail -10 "$EV/ios-host-scaffold.log"; }
    if [ -d "$APP/host-ios" ]; then
      KELIVER_LOCAL_MAVEN="$MAVEN_IOS" lm_add_repository "$APP/host-ios/settings.gradle" \
        && ok "host-ios resolves dev.keliver only from the simulator repository" || bad "$LM_ERROR"
      CFG="$(find "$APP/host-ios/src/iosMain/kotlin" -name HostConfig.kt | head -1)"
      grep -q "PORTAL_PUBLIC_KEY_HEX: String = \"$PUB\"" "$CFG" && ok "HostConfig.kt embeds the app's public key (${PUB:0:8}…)" || bad "HostConfig.kt's key is not the app's"
      sed -i '' 's|UPDATES: String = ""|UPDATES: String = "next-launch"|' "$CFG"
      ( cd "$APP" && xcodebuild -project host-ios/iosApp.xcodeproj -scheme iosApp -configuration Debug -sdk iphonesimulator \
          -destination 'generic/platform=iOS Simulator' -derivedDataPath "$WORK/dd" CODE_SIGNING_ALLOWED=NO build ) > "$EV/xcodebuild.log" 2>&1 \
        && ok "xcodebuild links and builds the host for the simulator" || { bad "xcodebuild failed"; grep -E '^e: |error:' "$EV/xcodebuild.log" | head -20; }
      APPB="$(find "$WORK/dd/Build/Products/Debug-iphonesimulator" -maxdepth 1 -name '*.app' 2>/dev/null | head -1)"
      ( cd "$APP/host-ios" && ../gradlew --console=plain --no-daemon -q dependencies --configuration iosSimulatorArm64CompileKlibraries ) > "$EV/host-ios-dependencies.txt" 2>&1
      if r="$(check_deps "$EV/host-ios-dependencies.txt" "$KV")"; then ok "the iOS host (iosSimulatorArm64CompileKlibraries): ${r#ok   }"; else bad "the iOS host's dependencies: ${r#FAIL }"; fi
      if [ -n "$APPB" ]; then
        SIMRT="$(python3 -I - <<'PY'
import json, subprocess
j = json.loads(subprocess.check_output(['xcrun', 'simctl', 'list', '-j', 'runtimes']))
rts = [r for r in j['runtimes'] if r.get('isAvailable') and r.get('platform', r['name']).startswith('iOS')]
rt = sorted(rts, key=lambda r: [int(x) for x in r['version'].split('.')])[-1]
phones = [d['identifier'] for d in rt.get('supportedDeviceTypes', []) if d['name'].startswith('iPhone')]
print(rt['identifier'], phones[-1])
PY
)"
        UDID="$(xcrun simctl create keliver-c8-rehearsal ${SIMRT#* } ${SIMRT% *})" || UDID=""
        if [ -n "$UDID" ]; then
          IOS_UDID="$UDID"
          xcrun simctl boot "$UDID" && xcrun simctl bootstatus "$UDID" -b > /dev/null 2>&1
          xcrun simctl install "$UDID" "$APPB" && ok "the host is installed on the simulator ($IOS_ID)" || bad "install failed"
          xcrun simctl launch --console-pty "$UDID" "$IOS_ID" > "$EV/ios-console.txt" 2>&1 &
          lpid=$!
          sleep 45
          xcrun simctl io "$UDID" screenshot "$EV/screen-home-ios.png" > /dev/null 2>&1
          kill "$lpid" 2>/dev/null; wait "$lpid" 2>/dev/null
          # The host's own console is the gate (it names the bundle it loaded and the first frame); the OCR of the
          # screenshot (Vision) is best-effort: where the machine's text recognition cannot run (a headless session,
          # e5rt errors), the PNG itself is the evidence to read.
          grep -q "KeliverHost: loading http://localhost:$PORT/bundles/v1/manifest.zipline.json" "$EV/ios-console.txt" \
            && grep -q "KeliverTiming: first-frame" "$EV/ios-console.txt" \
            && ok "console: the host loaded v1 from the scratch relay and drew its first frame ($(grep -m1 'KeliverTiming: frames' "$EV/ios-console.txt" | cut -c1-100))" \
            || bad "console: no bundle load from :$PORT and first frame (ios-console.txt)"
          v="$(python3 -I "$REPO/reference/inventory/ci/shot.py" "$EV/screen-home-ios.png")"
          case "$v" in *VALID) ok "screenshot of the simulator's screen: $EV/screen-home-ios.png ($v)" ;; *) bad "the simulator's screenshot is not a picture ($v)" ;; esac
          if swift "$REPO/reference/inventory/ci/ocr.swift" "$EV/screen-home-ios.png" > "$EV/screen-home-ios.ocr.txt" 2>"$EV/ocr.err" && [ -s "$EV/screen-home-ios.ocr.txt" ]; then
            grep -q 'Refresh' "$EV/screen-home-ios.ocr.txt" && ok "OCR reads the screen the generated root draws: $(head -4 "$EV/screen-home-ios.ocr.txt" | tr '\n' '|')" \
              || bad "OCR of the simulator's screen does not read 'Refresh': $(head -4 "$EV/screen-home-ios.ocr.txt" | tr '\n' '|')"
          else
            skip "OCR of the simulator's screenshot could not run here (ocr.err); read the PNG"
          fi
        else
          bad "could not create a simulator"
        fi
      else
        bad "no .app was built"
      fi
    fi
  else
    bad "the simulator publish failed, or its version differs from the Android repository's (a commit between the two)"; tail -15 "$EV/publish-libraries-ios.log"
  fi
fi

if [ "$IOS" = 0 ]; then
  step "6. the iOS host"
  skip "the iOS host (--ios was not given)"
fi

step "done"
cleanup
finish
