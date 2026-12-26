#!/usr/bin/env bash
#
# keliver-init-selftest: what keliver-init writes, on both lines (MS4-32: the 0.5 template).
#
#   scripts/keliver-init-selftest.sh <disposable-parent> [--compile <fresh-maven-dir> [--reuse] [--host]]
#
# Without --compile (no Gradle, seconds; ci.yml's linux-build job runs it):
#  - the 0.4 line's output is BYTE FOR BYTE the checked-in fixture (scripts/fixtures/keliver-init-0.4), the
#    legacy template, apart from the Gradle wrapper files; its console output names the 0.4 line and the migration tool;
#  - the 0.5 line writes the generated-only template (owner decisions D1 and D4): the guest depends on core, values,
#    icons-core and coil and applies dev.keliver.compose-manifest, and names no keliver-material-*, keliver-layout-*
#    or StyledText anywhere; home.kt is a Compose screen in Style B (a Screen that only draws its bindings, the
#    Presenter in logic/) whose dev.keliver.compose imports are names of the app's own agent pages.
#
# With --compile <fresh-maven-dir> (heavy: about 10-20 minutes; the directory must not exist, never ~/.m2): this
# checkout's libraries are published into that disposable local Maven repository (the reference app's local-maven
# helper, ci/local-maven/publish.sh), an app is scaffolded at that version with KELIVER_USE_MAVEN_LOCAL=1 (its
# mavenLocal() pointed at the directory with -Dmaven.repo.local), its guest compiles (`compileKotlinJs`), and
# `keliver-check --only editor`, this checkout's relay, ingests home.kt and the presenter with 0 RawCode.
set -uo pipefail
ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd -P)"
PARENT="${1:?usage: $0 <disposable-parent> [--compile <fresh-maven-dir>]}"
MAVEN=""; REUSE=0; HOST=0
if [ "${2:-}" = "--compile" ]; then
  MAVEN="${3:?--compile needs a fresh Maven directory (absolute, not ~/.m2)}"
  shift 3
  while [ "$#" -gt 0 ]; do
    case "$1" in
      --reuse) REUSE=1 ;;   # the directory already holds an earlier run's publish: skip publishing
      --host) HOST=1 ;;     # also scaffold the Android host and build it on the same repository (C8's rehearsal)
      *) echo "unknown option $1" >&2; exit 2 ;;
    esac
    shift
  done
fi
mkdir -p "$PARENT"
RUN="$(mktemp -d "$(cd "$PARENT" && pwd -P)/keliver-init-XXXXXX")"
pass=0; fail=0
ok(){ echo "  PASS  $1"; pass=$((pass + 1)); }
bad(){ echo "  FAIL  $1"; fail=$((fail + 1)); }
INIT="$ROOT/scripts/keliver-init"
FIXTURE="$ROOT/scripts/fixtures/keliver-init-0.4"

echo "=== the 0.4 line: byte for byte the legacy template"
KELIVER_VERSION=0.4.1 bash "$INIT" Acme "$RUN/acme041" > "$RUN/init041.log" 2>&1; rc=$?
if [ "$rc" = 0 ] && diff -r -x gradle -x gradlew -x gradlew.bat "$FIXTURE" "$RUN/acme041" > "$RUN/diff041.txt" 2>&1; then
  ok "0.4.1: every file equals scripts/fixtures/keliver-init-0.4 (wrapper files aside)"
else
  bad "0.4.1 output differs from the fixture (rc=$rc): $(head -5 "$RUN/diff041.txt" 2>/dev/null | tr '\n' ' ')"
fi
grep -q "keliver-material-compose" "$RUN/acme041/build.gradle" && grep -q "StyledText" "$RUN/acme041/src/jsMain/kotlin/screens/home.kt" \
  && ok "0.4.1 still writes the legacy widget libraries and StyledText" || bad "the 0.4 template changed"
if grep -q "is the 0.4 line" "$RUN/init041.log" && grep -q "keliver-migrate --write" "$RUN/init041.log" \
   && grep -q "ADOPTER_NOTES_0.5.0.md" "$RUN/init041.log"; then
  ok "0.4.1's console output names the line and how a 0.4 app moves (keliver-migrate; ADOPTER_NOTES_0.5.0.md)"
else
  bad "0.4.1's console output lacks the 0.4-app note: $(tail -9 "$RUN/init041.log" | tr '\n' ' ')"
fi
[ ! -e "$RUN/acme041/llms.txt" ] && ok "0.4.1 has no agent files" || bad "agent files in a 0.4.1 app"

echo "=== the 0.5 line: generated-only"
KELIVER_VERSION=0.5.0 bash "$INIT" Acme "$RUN/acme050" > "$RUN/init050.log" 2>&1; rc=$?
A="$RUN/acme050"
[ "$rc" = 0 ] && [ -f "$A/build.gradle" ] && ok "0.5.0 scaffolds" || { bad "0.5.0 scaffold failed (rc=$rc)"; tail -5 "$RUN/init050.log"; }
miss=""
for dep in keliver-compose-core-compose keliver-compose-values keliver-compose-icons-core-compose keliver-compose-coil-compose; do
  grep -q "^        api 'dev.keliver:$dep:0.5.0'" "$A/build.gradle" || miss="$miss $dep"
done
[ -z "$miss" ] && ok "the guest depends on core, values, icons-core and coil (D4), at the app's Keliver version" \
  || bad "missing dependencies:$miss"
grep -q "^  id 'dev.keliver.compose-manifest'$" "$A/build.gradle" \
  && grep -q "^    id 'dev.keliver.compose-manifest' version '0.5.0'$" "$A/settings.gradle" \
  && ok "the guest applies dev.keliver.compose-manifest, declared in settings.gradle at the app's version" \
  || bad "compose-manifest is not applied and declared"
legacy="$(grep -rlE "keliver-material|keliver-layout|StyledText|dev\.keliver\.(material|layout)\.compose|RedwoodLayout" \
  "$A/build.gradle" "$A/settings.gradle" "$A/src" "$A/keliver.portal.json" "$A/README.md" 2>/dev/null || true)"
[ -z "$legacy" ] && ok "no keliver-material-*, keliver-layout-* or StyledText in the build files or sources" \
  || bad "legacy names in: $legacy"
# The libraries a second screen needs, as commented lines: each names a module of this checkout that publishes, at
# the app's version, and each host flag named beside one is an option of both host scaffolders.
badlib=""
for lib in keliver-nav keliver-compose-material3-overlays-compose keliver-compose-material3-pickers-compose keliver-http; do
  grep -qE "^        // (api|implementation) 'dev\.keliver:$lib:0\.5\.0' +// " "$A/build.gradle" || badlib="$badlib $lib(line)"
  grep -q 'publishing()' "$ROOT/$lib/build.gradle" 2>/dev/null || badlib="$badlib $lib(module)"
done
[ -z "$badlib" ] && ok "build.gradle names navigation, overlays, pickers and HTTP as commented lines, each a published module" \
  || bad "commented library lines:$badlib"
badflag=""
for flag in --overlays --pickers --api-base-url; do
  grep -q -- "scaffold hosts with $flag\$" "$A/build.gradle" || badflag="$badflag $flag(build.gradle)"
  for s in keliver-new-production-host.sh keliver-new-ios-host.sh; do
    grep -qE "^ +$flag\)" "$ROOT/scripts/$s" || badflag="$badflag $flag($s)"
  done
done
[ -z "$badflag" ] && ok "each host flag beside them is an option of both host scaffolders" || bad "host flags:$badflag"
# The back handler needs no line: the core group, already a dependency, has it.
grep -q "BackHandler needs no line: core has dev\.keliver\.activity\.compose\.BackHandler" "$A/build.gradle" \
  && [ -f "$ROOT/keliver-compose-core-compose/src/commonMain/kotlin/dev/keliver/activity/compose/BackHandler.kt" ] \
  && ok "build.gradle says BackHandler is in core, and it is" || bad "the BackHandler note"

H="$A/src/jsMain/kotlin/screens/home.kt"
P="$A/src/jsMain/kotlin/logic/HomePresenter.kt"
if grep -q "^fun HomeScreen(b: HomeScreenBindings)" "$H" && grep -q "^interface HomeScreenBindings" "$H" \
   && grep -q "onClick = { b.refresh() }" "$H" \
   && grep -q '^    modifier = Modifier.fillMaxSize().safeDrawingPadding().padding(16.dp),$' "$H" \
   && grep -q '^import dev.keliver.compose.foundation.layout.safeDrawingPadding$' "$H" \
   && grep -q "^fun HomePresenter(): HomeScreenBindings" "$P" && grep -q "^fun HomeRoot()" "$P"; then
  ok "home.kt is Style B: HomeScreen(b) draws HomeScreenBindings; logic/ holds HomePresenter() and HomeRoot()"
else
  bad "the Style B shape (Screen / Presenter / Bindings) is not as written"
fi
# Every dev.keliver.compose import of home.kt must be a name the app's own catalog pages list.
badimp=""
for name in $(sed -n 's/^import dev\.keliver\.compose\.[A-Za-z0-9_.]*\.\([A-Za-z0-9_]*\)$/\1/p' "$H" | sort -u); do
  grep -rqw "$name" "$A/docs/agent" "$A/llms.txt" || badimp="$badimp $name"
done
[ -z "$badimp" ] && ok "every dev.keliver.compose import in home.kt is named in the app's llms.txt / docs/agent pages" \
  || bad "imports the catalog does not name:$badimp"
[ -f "$A/docs/AGENT_GUIDE.md" ] && [ -f "$A/llms.txt" ] && ok "the agent files are there" || bad "no agent files"
grep -q "is on the 0.5 line" "$RUN/init050.log" && ! grep -q "is the 0.4 line" "$RUN/init050.log" \
  && ok "0.5.0's console output says so, and carries no 0.4 note" || bad "0.5.0's console output"

if [ -n "$MAVEN" ]; then
  echo "=== 0.5 end to end: this checkout's libraries in $MAVEN, the guest compiles, the editor reads it with 0 RawCode"
  case "$MAVEN" in /*) ;; *) echo "the Maven directory must be absolute" >&2; exit 2 ;; esac
  case "$MAVEN/" in "$HOME/.m2/"*) echo "never ~/.m2" >&2; exit 2 ;; esac
  EV="$RUN/evidence"; mkdir -p "$EV"
  if [ "$REUSE" = 1 ]; then
    [ -f "$MAVEN/keliver-ref-app.env" ] || { echo "--reuse: $MAVEN holds no earlier publish" >&2; exit 2; }
    echo "  (reusing the publish in $MAVEN)"
  else
    [ ! -e "$MAVEN" ] || { echo "$MAVEN exists: the repository must be a fresh directory" >&2; exit 2; }
  fi
  if [ "$REUSE" = 1 ] || bash "$ROOT/reference/inventory/ci/local-maven/publish.sh" "$MAVEN" android "$EV" > "$RUN/publish.log" 2>&1; then
    ok "this checkout's libraries published into the disposable repository"
  else
    bad "the local-maven publish failed"; tail -20 "$RUN/publish.log"; echo "RESULT: $pass passed, $fail failed"; exit 1
  fi
  KV="$(sed -n 's/^KELIVER_LOCAL_VERSION=//p' "$MAVEN/keliver-ref-app.env")"
  E2E="$RUN/e2e"
  KELIVER_VERSION="$KV" KELIVER_USE_MAVEN_LOCAL=1 bash "$INIT" Acme "$E2E" > "$RUN/init-e2e.log" 2>&1 \
    && ok "keliver-init scaffolds an app at $KV (mavenLocal first)" || { bad "scaffold at $KV failed"; tail -5 "$RUN/init-e2e.log"; }
  ( cd "$E2E" && ./gradlew --console=plain --no-daemon -Dmaven.repo.local="$MAVEN" compileKotlinJs ) > "$RUN/compile.log" 2>&1; rc=$?
  if [ "$rc" = 0 ] && grep -q "BUILD SUCCESSFUL" "$RUN/compile.log"; then
    ok "the 0.5 app's guest compiles (compileKotlinJs) against this checkout's libraries"
  else
    bad "compileKotlinJs failed (rc=$rc)"; grep -E "^e: |What went wrong" -A6 "$RUN/compile.log" | head -40
  fi
  # MS4-32: what C8 needs of a NEW app: the device target (device/Main.kt on the generated root's protocol, the
  # fork's Zipline) and a second screen from keliver-new-screen, the same guest compiling, and the editor's
  # check below reading both screens with 0 RawCode.
  # A HomePresenter with a parameter, as an app grows one: the device target's HomeRoot() call still compiles.
  HP="$E2E/src/jsMain/kotlin/logic/HomePresenter.kt"
  sed 's/^fun HomePresenter()/fun HomePresenter(step: Int)/; s/HomePresenter())/HomePresenter(1))/' "$HP" > "$HP.tmp" && mv "$HP.tmp" "$HP"
  grep -q '^fun HomePresenter(step: Int)' "$HP" && grep -q 'HomePresenter(1))' "$HP" || bad "could not give the template's HomePresenter a parameter"
  if ( cd "$E2E" && bash "$ROOT/scripts/keliver-new-device-target.sh"&& bash "$ROOT/scripts/keliver-new-screen.sh" Profile ) > "$RUN/device-target.log" 2>&1; then
    ok "keliver-new-device-target.sh and keliver-new-screen.sh Profile run on the init'ed app"
  else
    bad "the device target or the new screen failed"; tail -8 "$RUN/device-target.log"
  fi
  grep -q 'KeliverComposeProtocolWidgetSystemFactory' "$E2E/src/jsMain/kotlin/device/Main.kt" 2>/dev/null \
    && ! grep -q 'KeliverMaterial\|StyledText' "$E2E/src/jsMain/kotlin/device/Main.kt" "$E2E/src/jsMain/kotlin/screens/profile.kt" 2>/dev/null \
    && ok "device/Main.kt binds the generated root's protocol; neither it nor the new screen names a 0.4 widget" \
    || bad "device/Main.kt or the new screen names the 0.4 line"
  ( cd "$E2E" && ./gradlew --console=plain --no-daemon -Dmaven.repo.local="$MAVEN" compileKotlinJs ) > "$RUN/compile-device.log" 2>&1; rc=$?
  if [ "$rc" = 0 ] && grep -q "BUILD SUCCESSFUL" "$RUN/compile-device.log"; then
    ok "the guest with its device target and a second screen compiles (compileKotlinJs) against this checkout's libraries"
  else
    bad "compileKotlinJs with the device target failed (rc=$rc)"; grep -E "^e: |What went wrong" -A6 "$RUN/compile-device.log" | head -40
  fi
  # shellcheck source=../reference/inventory/ci/local-maven/route.sh
  . "$ROOT/reference/inventory/ci/local-maven/route.sh"
  if lm_relay_kit "$RUN/kit" "$RUN/relay-kit.log"; then
    KELIVER_RELAY_HOME="$RUN/kit/relay" bash "$ROOT/scripts/keliver-check" "$E2E" --skip-compile --only editor \
      > "$RUN/check.jsonl" 2> "$RUN/check.txt"; rc=$?
    if [ "$rc" = 0 ] && grep -q '0 RawCode' "$RUN/check.jsonl"; then
      ok "keliver-check (the relay's ingest) reads the screens: $(grep -o '[0-9]* screen(s), [0-9]* component(s): 0 RawCode' "$RUN/check.jsonl" | head -1)"
    else
      bad "the editor check found RawCode or failed (rc=$rc)"; cat "$RUN/check.jsonl" | head -10
    fi
  else
    bad "$LM_ERROR"
  fi
  if [ "$HOST" = 1 ]; then
    echo "=== C8's rehearsal: the 0.5 Android host of this app, built on the same repository"
    printf 'ab%.0s' $(seq 1 32) > "$RUN/pub.key"
    if ( cd "$E2E" && bash "$ROOT/scripts/keliver-new-production-host.sh" --bundle-server http://10.0.2.2:8077 \
           --public-key-file "$RUN/pub.key" ) > "$RUN/host-scaffold.log" 2>&1; then
      ok "keliver-new-production-host.sh scaffolds host-android/ for the init'ed app"
      KELIVER_LOCAL_MAVEN="$MAVEN"
      lm_add_repository "$E2E/host-android/settings.gradle" && ok "host-android resolves dev.keliver only from the local repository" || bad "$LM_ERROR"
      printf 'sdk.dir=%s\n' "${ANDROID_HOME:-$HOME/Library/Android/sdk}" > "$E2E/host-android/local.properties"
      ( cd "$E2E" && ./gradlew --console=plain --no-daemon -p host-android assembleDebug ) > "$RUN/host-build.log" 2>&1; rc=$?
      if [ "$rc" = 0 ] && grep -q "BUILD SUCCESSFUL" "$RUN/host-build.log"; then
        ok "the host builds (assembleDebug): $(find "$E2E/host-android/build/outputs/apk/debug" -name '*.apk' | head -1 | xargs -n1 basename)"
      else
        bad "the host build failed (rc=$rc)"; grep -E "^e: |What went wrong" -A8 "$RUN/host-build.log" | head -40
      fi
    else
      bad "the host scaffold failed"; tail -5 "$RUN/host-scaffold.log"
    fi
  fi
  echo "evidence: $RUN"
fi

echo "RESULT: $pass passed, $fail failed"
[ "$fail" = 0 ]
