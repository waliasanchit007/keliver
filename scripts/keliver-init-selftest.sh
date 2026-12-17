#!/usr/bin/env bash
#
# keliver-init-selftest: what keliver-init writes, on both lines (MS4-32: the 0.5 template).
#
#   scripts/keliver-init-selftest.sh <disposable-parent> [--compile <fresh-maven-dir>]
#
# Without --compile (no Gradle, seconds; CI's "Test + API check" job runs it):
#  - the 0.4 line's output is BYTE FOR BYTE the checked-in fixture (scripts/fixtures/keliver-init-0.4), the
#    legacy template, apart from the Gradle wrapper files; its console output names the 0.4 line and the migration tool;
#  - the 0.5 line writes the generated-only template (owner decisions D1 and D4): the guest depends on core, values,
#    icons-core and coil and applies dev.keliver.compose-manifest, and names no keliver-material-*, keliver-layout-*
#    or StyledText anywhere; home.kt is a Compose screen in Style B (a Model, the Events, a Screen that only draws
#    the Model) whose dev.keliver.compose imports are names of the app's own agent pages.
#
# With --compile <fresh-maven-dir> (heavy: about 10-20 minutes; the directory must not exist, never ~/.m2): this
# checkout's libraries are published into that disposable local Maven repository (the reference app's local-maven
# helper, ci/local-maven/publish.sh), an app is scaffolded at that version with KELIVER_USE_MAVEN_LOCAL=1 (its
# mavenLocal() pointed at the directory with -Dmaven.repo.local), its guest compiles (`compileKotlinJs`), and
# `keliver-check --only editor`, this checkout's relay, ingests home.kt and the presenter with 0 RawCode.
set -uo pipefail
ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd -P)"
PARENT="${1:?usage: $0 <disposable-parent> [--compile <fresh-maven-dir>]}"
MAVEN=""
if [ "${2:-}" = "--compile" ]; then
  MAVEN="${3:?--compile needs a fresh Maven directory (absolute, not ~/.m2)}"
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
H="$A/src/jsMain/kotlin/screens/home.kt"
P="$A/src/jsMain/kotlin/logic/HomePresenter.kt"
if grep -q "^data class HomeModel(" "$H" && grep -q "^sealed interface HomeEvent" "$H" \
   && grep -q "^fun HomeScreen(model: HomeModel, onEvent: (HomeEvent) -> Unit)" "$H" \
   && grep -q "^fun HomePresenter(events: Flow<HomeEvent>): HomeModel" "$P" && grep -q "^fun HomeRoot()" "$P"; then
  ok "home.kt is Style B: HomeModel, HomeEvent, HomeScreen(model, onEvent); logic/ holds HomePresenter(events) and HomeRoot"
else
  bad "the Style B shape is not as AGENT_GUIDE.md's worked screen has it"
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
  [ ! -e "$MAVEN" ] || { echo "$MAVEN exists: the repository must be a fresh directory" >&2; exit 2; }
  EV="$RUN/evidence"; mkdir -p "$EV"
  if bash "$ROOT/reference/inventory/ci/local-maven/publish.sh" "$MAVEN" android "$EV" > "$RUN/publish.log" 2>&1; then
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
  echo "evidence: $RUN"
fi

echo "RESULT: $pass passed, $fail failed"
[ "$fail" = 0 ]
