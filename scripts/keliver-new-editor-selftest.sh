#!/usr/bin/env bash
#
# keliver-new-editor-selftest: what keliver-new-editor.sh writes, on both lines (MS4-53 slice 3b).
#
#   scripts/keliver-new-editor-selftest.sh <disposable-parent>
#   scripts/keliver-new-editor-selftest.sh <disposable-parent> --update-fixture <new-editor script>
#
# No Gradle (seconds; ci.yml's linux-build job runs it):
#  - the 0.4 line's editor is BYTE FOR BYTE the checked-in fixture (scripts/fixtures/keliver-new-editor-0.4),
#    apart from the Gradle wrapper files: portal-editor, portal-flow and the 0.4 widget libraries, Kotlin 2.2.0
#    and Compose 1.8.2;
#  - the 0.5 line writes the generated-only editor: portal-editor, portal-preview, portal-compose-render,
#    portal-flow and the guest modules of the app's groups (composeGroups of keliver.portal.json, else core,
#    coil, values and icons-core), Kotlin 2.4.21 and Compose 1.12.2, and names no legacy module anywhere
#    (keliver-material-*, keliver-layout-*, portal-render, portal-legacy-catalog, portal-editor-legacy); main()
#    passes no legacy argument; an unknown group is refused, nothing written.
# --update-fixture regenerates the 0.4 fixture with the given script (the one that wrote it before a change).
set -uo pipefail
ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd -P)"
PARENT="${1:?usage: $0 <disposable-parent> [--update-fixture <script>]}"
mkdir -p "$PARENT"
RUN="$(mktemp -d "$(cd "$PARENT" && pwd -P)/keliver-new-editor-XXXXXX")"
pass=0; fail=0
ok(){ echo "  PASS  $1"; pass=$((pass + 1)); }
bad(){ echo "  FAIL  $1"; fail=$((fail + 1)); }
ED="$ROOT/scripts/keliver-new-editor.sh"
FIXTURE="$ROOT/scripts/fixtures/keliver-new-editor-0.4"

# An app root: keliver.portal.json (version, optional composeGroups line) and the keliver-init layout's dirs.
app() { # <name> <version> [composeGroups JSON array]
  local d="$RUN/$1"
  mkdir -p "$d/src/jsMain/kotlin/logic" "$d/src/jsMain/kotlin/screens"
  {
    printf '{\n  "screensDir": "src/jsMain/kotlin/screens",\n  "port": 8077,\n'
    [ -n "${3:-}" ] && printf '  "composeGroups": %s,\n' "$3"
    printf '  "appRuntime": {\n    "keliverVersion": "%s",\n    "widgetVersion": 1\n  }\n}\n' "$2"
  } > "$d/keliver.portal.json"
  echo "$d"
}
editor() { # <app dir> <script> [src dirs]  (the version comes from keliver.portal.json)
  local d="$1" s="$2"; shift 2
  ( cd "$d" && env -u KELIVER_VERSION -u KELIVER_USE_MAVEN_LOCAL bash "$s" Acme "$@" )
}

if [ "${2:-}" = "--update-fixture" ]; then
  S="${3:?--update-fixture needs the script that writes the 0.4 editor}"
  case "$S" in /*) ;; *) S="$PWD/$S" ;; esac
  A="$(app fixture 0.4.1)"
  editor "$A" "$S" src/jsMain/kotlin/logic > "$RUN/fixture.log" 2>&1 || { echo "the script failed"; cat "$RUN/fixture.log"; exit 1; }
  rm -rf "$FIXTURE"; mkdir -p "$FIXTURE"
  cp -R "$A/editor" "$FIXTURE/editor"
  rm -rf "$FIXTURE/editor/gradle" "$FIXTURE/editor/gradlew" "$FIXTURE/editor/gradlew.bat"
  echo "fixture written: $FIXTURE"
  exit 0
fi

echo "=== the 0.4 line: byte for byte the checked-in editor"
A="$(app acme041 0.4.1)"
editor "$A" "$ED" src/jsMain/kotlin/logic > "$RUN/e041.log" 2>&1; rc=$?
if [ "$rc" = 0 ] && diff -r -x gradle -x gradlew -x gradlew.bat "$FIXTURE/editor" "$A/editor" > "$RUN/diff041.txt" 2>&1; then
  ok "0.4.1: every file equals scripts/fixtures/keliver-new-editor-0.4 (wrapper files aside)"
else
  bad "0.4.1 editor differs from the fixture (rc=$rc): $(head -5 "$RUN/diff041.txt" 2>/dev/null | tr '\n' ' ')"
fi
grep -q 'keliver-material-compose' "$A/editor/build.gradle.kts" && ! grep -q 'portal-compose-render\|portal-preview' "$A/editor/build.gradle.kts" \
  && ok "0.4.1 keeps the legacy widget libraries and names no 0.5 module" || bad "the 0.4 editor's dependencies changed"
A3="$(app acme033 0.3.3)"
editor "$A3" "$ED" > "$RUN/e033.log" 2>&1; rc=$?
[ "$rc" = 0 ] && grep -q 'dev.keliver:portal-editor:0.3.3' "$A3/editor/build.gradle.kts" && grep -q 'version "2.2.0"' "$A3/editor/build.gradle.kts" \
  && ok "0.3.3 gets a 0.3.3 editor on the 0.4 toolchain" || bad "the 0.3.3 editor (rc=$rc)"

echo "=== the 0.5 line: generated-only"
LEGACY='keliver-material|keliver-layout|keliver-lazylayout|portal-render|portal-legacy-catalog|portal-editor-legacy|StyledText'
for v in 0.5.0 0.5.0-SNAPSHOT 0.5.0-pre.1; do
  A="$(app "acme$(echo "$v" | tr -d '.-')" "$v")"
  editor "$A" "$ED" src/jsMain/kotlin/logic > "$RUN/e$v.log" 2>&1; rc=$?
  B="$A/editor/build.gradle.kts"
  miss=""
  for dep in portal-editor portal-preview portal-compose-render portal-flow keliver-compose-core-compose keliver-compose-values \
             keliver-compose-icons-core-compose keliver-compose-coil-compose; do
    grep -q "implementation(\"dev.keliver:$dep:$v\")" "$B" || miss="$miss $dep"
  done
  if [ "$rc" = 0 ] && [ -z "$miss" ] \
     && grep -q 'kotlin("multiplatform") version "2.4.21"' "$B" && grep -q 'kotlin("plugin.compose") version "2.4.21"' "$B" \
     && grep -q 'id("org.jetbrains.compose") version "1.12.2"' "$B" \
     && ! grep -rEq "$LEGACY" "$A/editor" --include='*.kts' --include='*.kt' --include='*.html' \
     && grep -q '^fun main() = runPortalEditor(AcmePreview)$' "$A/editor/src/wasmJsMain/kotlin/Main.kt" \
     && grep -q 'gradle-9.7.1-bin.zip' "$A/editor/gradle/wrapper/gradle-wrapper.properties"; then
    ok "$v: the generated-only editor (portal-editor, -preview, -compose-render, -flow, the default groups), Kotlin 2.4.21, Compose 1.12.2, Gradle 9.7.1, no legacy name"
  else
    bad "$v editor (rc=$rc), missing:$miss $(grep -rEho "$LEGACY" "$A/editor" --include='*.kts' --include='*.kt' 2>/dev/null | sort -u | tr '\n' ' ')"
  fi
done
# The same editor without source dirs still names the groups (the canvas is generated, not the app's sources).
A="$(app nosrc 0.5.0)"; editor "$A" "$ED" > "$RUN/nosrc.log" 2>&1; rc=$?
[ "$rc" = 0 ] && grep -q 'keliver-compose-core-compose:0.5.0' "$A/editor/build.gradle.kts" && ! grep -q 'kotlin.srcDir(' "$A/editor/build.gradle.kts" \
  && ok "0.5.0 without source dirs still names the groups" || bad "0.5.0 without source dirs (rc=$rc)"
# The app's own pictures (Res.drawable): one generated directory per module the sources come from, next to them.
A="$(app pictures 0.5.0)"; mkdir -p "$A/guest/src/jsMain/kotlin/logic" "$A/guest/src/jsMain/kotlin/screens"
editor "$A" "$ED" guest/src/jsMain/kotlin/logic src/jsMain/kotlin/logic > "$RUN/pictures.log" 2>&1; rc=$?
[ "$rc" = 0 ] && [ "$(grep 'generated/keliver/pictures' "$A/editor/build.gradle.kts" | tr -d ' ' | tr '\n' ';')" = \
  'kotlin.srcDir("../build/generated/keliver/pictures/kotlin");kotlin.srcDir("../guest/build/generated/keliver/pictures/kotlin");' ] \
  && ok "0.5.0 compiles the Res.drawable of each module it takes sources from" || bad "the editor's picture names (rc=$rc)"
A="$RUN/nosrc"
# The app's bridge modules: the editor's build reads bridgeModules of keliver.portal.json itself, as both hosts' do.
grep -q '^val bridgeModules = file("../keliver.portal.json").takeIf { it.isFile }$' "$A/editor/build.gradle.kts" \
  && grep -q '^      kotlin.srcDirs(bridgeSources)$' "$A/editor/build.gradle.kts" \
  && grep -q '^          implementation("dev.keliver:keliver-bridge-annotations:0.5.0")$' "$A/editor/build.gradle.kts" \
  && ! grep -q 'bridge' "$RUN/acme041/editor/build.gradle.kts" \
  && ok "0.5.0 compiles the sources of the app's bridge modules; the 0.4 editor knows none" || bad "the editor's bridge modules"
# keliver.portal.json's composeGroups picks the groups: pickers and overlays come with --pickers and --overlays.
A="$(app picked 0.5.0 '["core", "coil", "values", "icons-core", "material3-pickers"]')"
editor "$A" "$ED" src/jsMain/kotlin/logic > "$RUN/picked.log" 2>&1; rc=$?
[ "$rc" = 0 ] && grep -q 'keliver-compose-material3-pickers-compose:0.5.0' "$A/editor/build.gradle.kts" \
  && ! grep -q 'material3-overlays' "$A/editor/build.gradle.kts" \
  && ok "composeGroups with pickers: the pickers guest module, not overlays" || bad "composeGroups with pickers (rc=$rc)"
A="$(app partial 0.5.0 '["core"]')"
editor "$A" "$ED" > "$RUN/partial.log" 2>&1; rc=$?
[ "$rc" = 0 ] && grep -q 'keliver-compose-values:0.5.0' "$A/editor/build.gradle.kts" && ! grep -q 'coil' "$A/editor/build.gradle.kts" \
  && ok "composeGroups [core]: values (every screen's value types) is added, coil is not" || bad "composeGroups [core] (rc=$rc)"
A="$(app unknown 0.5.0 '["core", "keliver-material"]')"
editor "$A" "$ED" > "$RUN/unknown.log" 2>&1; rc=$?
[ "$rc" = 1 ] && grep -q 'names keliver-material, which the editor cannot draw' "$RUN/unknown.log" && [ ! -e "$A/editor" ] \
  && ok "a composeGroups entry the editor cannot draw is refused, no editor/ written" || bad "an unknown group (rc=$rc): $(tail -1 "$RUN/unknown.log")"
# The 0.5 app's own gradlew is reused when there is one (the line's Gradle is the app's).
A="$(app ownwrap 0.5.0)"; mkdir -p "$A/gradle/wrapper"; printf '#!/bin/sh\n' > "$A/gradlew"
printf 'a\n' > "$A/gradle/wrapper/gradle-wrapper.jar"; printf 'distributionUrl=x\n' > "$A/gradle/wrapper/gradle-wrapper.properties"
editor "$A" "$ED" > "$RUN/ownwrap.log" 2>&1; rc=$?
[ "$rc" = 0 ] && grep -q 'distributionUrl=x' "$A/editor/gradle/wrapper/gradle-wrapper.properties" \
  && ok "the app's own wrapper is reused" || bad "the app's wrapper (rc=$rc)"

echo "=== other lines"
A="$(app past 1.0.0)"
editor "$A" "$ED" > "$RUN/past.log" 2>&1; rc=$?
[ "$rc" = 1 ] && grep -q 'knows Keliver lines up to 0.5; Keliver 1.0.0 needs a newer tools bundle' "$RUN/past.log" && [ ! -e "$A/editor" ] \
  && ok "a version past the newest line is refused, nothing written" || bad "1.0.0 (rc=$rc): $(tail -1 "$RUN/past.log")"

echo "RESULT: $pass passed, $fail failed"
echo "artifacts: $RUN"
[ "$fail" = 0 ]
