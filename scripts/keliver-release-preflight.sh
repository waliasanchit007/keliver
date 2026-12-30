#!/usr/bin/env bash
#
# keliver release preflight — everything that must be green before an
# IRREVERSIBLE publish to Maven Central.
#
#   scripts/keliver-release-preflight.sh [version]                every part, one after another
#   scripts/keliver-release-preflight.sh --part <name> [version]  one part
#   scripts/keliver-release-preflight.sh --list-parts             the parts' names, one a line
#
# Version defaults to KELIVER_VERSION in RedwoodBuildPlugin.kt. Pass one
# explicitly to preflight a candidate before bumping the constant.
#
# This script is the single definition of the release gate:
# .github/workflows/release-gate.yml runs THIS FILE, one job per part, and both
# publishing workflows call it. Do not fork the task list into the workflow —
# two copies drift, and the copy that drifts is the one guarding an irreversible
# operation. A new part also goes into that workflow's matrix
# (scripts/keliver-release-gate-selftest.sh compares the two).
#
#   stage      publish into a disposable repository (never ~/.m2), compare it with
#              scripts/keliver-published-modules.txt, apiCheck, fresh generated portal
#              code, the wasm host, the zero-checkout consumer proof. apiCheck is here
#              because it needs the Apple klibs this part has just compiled.
#   tests      `test` of every module but the Compose generator
#   generator  the Compose generator's tests (about half an hour alone)
#   portal     the multiplatform portal suites, which `test` does not reach
#
# Environment overrides:
#   PREFLIGHT_ALLOW_DIRTY=1   skip the clean-tree check (local iteration only)
#   PREFLIGHT_SKIP_CONSUMER=1 skip the zero-checkout consumer proof
#   MAVEN_REPO_LOCAL=<dir>    stage into this new or empty directory, and keep it
#
set -euo pipefail

PARTS=(stage tests generator portal)

usage() { sed -nE '/^#   scripts\//s/^# +//p' "${BASH_SOURCE[0]}" >&2; exit 2; }
RUN=("${PARTS[@]}")
case "${1:-}" in
  --list-parts) printf '%s\n' "${PARTS[@]}"; exit 0 ;;
  --part)
    RUN=()
    for p in "${PARTS[@]}"; do [ "$p" != "${2:-}" ] || RUN=("$p"); done
    [ "${#RUN[@]}" = 1 ] || { echo "ERROR: no part '${2:-}'; the parts: ${PARTS[*]}" >&2; exit 2; }
    shift 2 ;;
  -*) usage ;;
esac
[ $# -le 1 ] || usage
case "${1:-}" in -*) usage ;; esac

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
cd "$ROOT"

# The repo requires Java 17. Do not preserve an inherited JAVA_HOME blindly:
# Android Studio shells commonly export JDK 11, which lets the preflight start
# but makes Gradle fail before the first real gate.
JAVA_HOME="$(/usr/libexec/java_home -v 17)"
export JAVA_HOME

VERSION_CONST_FILE="build-support/src/main/kotlin/dev/keliver/buildsupport/RedwoodBuildPlugin.kt"
VERSION="${1:-$(grep 'KELIVER_VERSION' "$VERSION_CONST_FILE" | head -1 | sed -E 's/.*"([^"]+)".*/\1/')}"

# The gradle-plugin lint fixtures (FixtureTest > lintMpp*) spin up a sub-build
# containing an Android module, which needs an SDK. GitHub's macOS runners
# pre-set ANDROID_HOME; a local shell usually does not, and the resulting
# failure ("SDK location not found") surfaces inside a nested TestKit build two
# minutes into the run, which reads like a real regression. Detect it, and fail
# immediately and legibly if we can't.
if [ -z "${ANDROID_HOME:-}" ]; then
  for candidate in "$HOME/Library/Android/sdk" "$HOME/Android/Sdk" /usr/local/share/android-sdk; do
    [ -d "$candidate" ] && { export ANDROID_HOME="$candidate"; break; }
  done
fi
if [ -z "${ANDROID_HOME:-}" ]; then
  echo "ERROR: ANDROID_HOME is unset and no SDK found in the usual locations." >&2
  echo "       :keliver-gradle-plugin:test's lintMpp* fixtures need it." >&2
  exit 1
fi

# Same class of trap, different cause. On a network with a TLS-inspecting proxy
# (Netskope/Zscaler), the FixtureTest sub-builds fetch their own Kotlin plugin
# from Maven Central in a FRESH JVM that does not inherit the outer build's
# already-warm Gradle cache. They fail with
#   PKIX path building failed: unable to find valid certification path
# and it surfaces as a dozen failing :keliver-gradle-plugin:test cases — which
# reads like a real regression in the plugin, not a certificate problem. The
# outer build can be perfectly green because everything it needs is cached.
# Probe an uncached coordinate directly and say so up front.
if ! curl -sf -m 15 -o /dev/null https://repo.maven.apache.org/maven2/org/jetbrains/kotlin/kotlin-gradle-plugin/maven-metadata.xml 2>/dev/null; then
  echo "WARNING: cannot reach Maven Central over HTTPS — the fixture sub-builds will fail." >&2
elif [ -z "${JAVA_TOOL_OPTIONS:-}" ] && ! "$JAVA_HOME/bin/keytool" -list \
       -keystore "$JAVA_HOME/lib/security/cacerts" -storepass changeit >/dev/null 2>&1; then
  echo "WARNING: default JDK truststore unreadable; if you are behind a TLS-inspecting" >&2
  echo "         proxy, export JAVA_TOOL_OPTIONS with -Djavax.net.ssl.trustStore=… so the" >&2
  echo "         nested TestKit builds trust it. See docs/CI_RUNNER_SETUP.md." >&2
fi

# Every gradle invocation goes through this. --console=plain is not cosmetic:
# the rich console collapses `e:` compiler lines and has produced false greens
# in this repo. `set -e` plus gradle's exit code is what actually gates.
#
# -PkeliverVersion is passed to EVERY invocation, not just the publish: mixing
# versions across steps re-stamps jars/poms between them, and would mean the
# tests ran against a different version than the one staged for the consumer
# proof.
run_gradle() {
  local label="$1"; shift
  echo
  echo "==> $label"
  ./gradlew --console=plain \
    -DRELEASE_SIGNING_ENABLED=false \
    -PkeliverVersion="$VERSION" \
    "$@"
}

echo "=============================================="
echo " keliver release preflight — version $VERSION"
echo " parts:   ${RUN[*]:-}"
echo " java:    $("$JAVA_HOME/bin/java" -version 2>&1 | head -1)"
echo " android: $ANDROID_HOME"
echo "=============================================="

# ---------------------------------------------------------------- 0. clean tree
# A release must be reproducible from the tagged ref. Uncommitted work means
# what you validated is not what gets published.
if [ "${PREFLIGHT_ALLOW_DIRTY:-0}" != "1" ]; then
  if [ -n "$(git status --porcelain)" ]; then
    echo "ERROR: working tree is dirty. Commit or stash first," >&2
    echo "       or set PREFLIGHT_ALLOW_DIRTY=1 for local iteration." >&2
    git status --short >&2
    exit 1
  fi
  echo "==> working tree clean"
fi

WORK="$(mktemp -d)"
trap 'rm -rf "$WORK"' EXIT

# ================================================================= part: stage
part_stage() {
  # A disposable repository: what an earlier publish left in ~/.m2 can neither hide a missing
  # module nor reach the consumer proof, and no unsigned release version stays behind there.
  STAGED="${MAVEN_REPO_LOCAL:-$WORK/staged}"
  mkdir -p "$STAGED"
  if [ -n "$(ls -A "$STAGED")" ]; then
    echo "ERROR: $STAGED is not empty; the candidate is staged into a new directory." >&2
    exit 1
  fi
  STAGED="$(cd "$STAGED" && pwd)"

  # Signing is a -D system property, NOT a -P project property. Getting this wrong
  # fails late, inside the publish task.
  run_gradle "build + publishToMavenLocal @ $VERSION, into $STAGED" \
    -Dmaven.repo.local="$STAGED" \
    publishToMavenLocal \
    -x test -x allTests

  echo
  echo "==> the staged modules are the ones a release publishes"
  bash scripts/keliver-published-modules-check.sh "$STAGED" "$VERSION"

  run_gradle "apiCheck" apiCheck

  # The committed GeneratedCatalog/GeneratedExporter/GeneratedRenderNode must match
  # what the schemas produce. If this fails: regenerate with
  # `./gradlew :portal-schema-codegen:generatePortalCode` and commit. Never
  # hand-edit generated output — fix the emitter.
  run_gradle "portal generated code is fresh" \
    :portal-schema-codegen:checkPortalCode

  # publishToMavenLocal compiles each library's wasmJs klib, but not the generic
  # web host that transitively links the whole render chain.
  run_gradle "compile Compose-for-Web (Wasm) host" \
    :web-spike:compileKotlinWasmJs

  if [ "${PREFLIGHT_SKIP_CONSUMER:-0}" = "1" ]; then
    echo "==> zero-checkout consumer proof SKIPPED (PREFLIGHT_SKIP_CONSUMER=1)"
  else
    consumer_proof
  fi
}

# ================================================================= part: tests
# :keliver-gradle-plugin:test starts Gradle builds with an empty home, which would download the
# Kotlin, Compose and Android plugins again and meet Maven Central's 429 on GitHub's shared
# addresses. As in ci.yml, they read a read-only copy of what this checkout has resolved. So that
# module's tests run last: after the other tests and the modules it publishes for itself (their
# list is its own build file's), and the copy is made between two Gradle runs, while nothing
# writes to the cache.
part_tests() {
  local plugin_needs=() line
  while IFS= read -r line; do plugin_needs+=("$line"); done < <(
    sed -nE "s/^  dependsOn\('(:[^']+:publishAllPublicationsToLocalMavenRepository)'\)$/\1/p" keliver-gradle-plugin/build.gradle)
  [ "${#plugin_needs[@]}" -gt 0 ] || { echo "ERROR: keliver-gradle-plugin/build.gradle names no module its tests publish." >&2; exit 1; }

  run_gradle "test (without the generator's and the Gradle plugin's)" \
    test -x :keliver-compose-generator:test -x :keliver-gradle-plugin:test \
    ${plugin_needs[@]+"${plugin_needs[@]}"} \
    :keliver-gradle-plugin:resolveNestedTestBuildExtras

  bash scripts/keliver-seed-ro-dep-cache.sh "${GRADLE_USER_HOME:-$HOME/.gradle}" "$WORK/ro-dep-cache"
  GRADLE_RO_DEP_CACHE="$WORK/ro-dep-cache" run_gradle "test (the Gradle plugin's)" \
    :keliver-gradle-plugin:test
}

# ============================================================= part: generator
part_generator() {
  run_gradle "test (the Compose generator's)" \
    :keliver-compose-generator:test
}

# ================================================================ part: portal
# Multiplatform portal modules register jsTest/wasmJsTest/jvmTest and NO `test`,
# so the aggregate above skips them entirely. Keep this list in sync with the
# "Test (portal multiplatform modules)" step in ci.yml. portal-render's
# wasmJsTest is the K1 preview-vs-device parity gate.
part_portal() {
  run_gradle "portal multiplatform tests (incl. K1 parity)" \
    :portal-render:wasmJsTest \
    :portal-render:jsTest \
    :portal-preview:wasmJsTest \
    :portal-preview:jsTest \
    :portal-document:jvmTest \
    :portal-document:jsTest \
    :portal-editor:wasmJsTest \
    :portal-editor-legacy:wasmJsTest \
    :portal-app-lib:wasmJsTest \
    :portal-sql:jvmTest
}

# ----------------------------------------------- stage: zero-checkout consumer
# The claim the release makes is "an adopter with no keliver checkout can build
# both a guest and its portal editor against these coordinates." Prove it
# against the CANDIDATE staged above, not against whatever is already on
# Central.
#
# MS4-53 slice 3b: this is the 0.5 line's proof (the line main releases): a generated-only
# app (keliver-init) and its generated-only editor (keliver-new-editor.sh), which is portal-editor,
# portal-preview, portal-compose-render, portal-flow and the app's groups, with NO legacy
# artifact: the legacy modules publish only with -PkeliverLegacy, which no release passes, so the
# graph must not name them (the report is checked both ways).
#
# The consumer builds read the staged repository instead of ~/.m2.
consumer_proof() {
  local M2_OPT="-Dmaven.repo.local=$STAGED"
  local CONSUMER_DIR="$WORK/preflight" DEPENDENCY_REPORT artifact

  echo
  echo "==> zero-checkout consumer proof @ $VERSION"
  KELIVER_USE_MAVEN_LOCAL=1 KELIVER_VERSION="$VERSION" \
    scripts/keliver-init Preflight "$CONSUMER_DIR"

  ( cd "$CONSUMER_DIR" && ./gradlew --console=plain "$M2_OPT" compileKotlinJs )

  (
    cd "$CONSUMER_DIR"
    KELIVER_USE_MAVEN_LOCAL=1 KELIVER_VERSION="$VERSION" \
      "$ROOT/scripts/keliver-new-editor.sh" Preflight
  )
  if grep -Rqs 'includeBuild' "$CONSUMER_DIR/editor"; then
    echo "ERROR: generated editor uses a composite build; consumer proof is not zero-checkout." >&2
    exit 1
  fi
  DEPENDENCY_REPORT="$CONSUMER_DIR/editor-dependencies.txt"
  (
    cd "$CONSUMER_DIR/editor"
    ./gradlew --console=plain "$M2_OPT" dependencies --configuration wasmJsCompileClasspath
  ) | tee "$DEPENDENCY_REPORT"
  # The graph the 0.5 editor must resolve (portal-flow: keliver-new-editor.sh's editor names it) ...
  for artifact in \
    portal-core \
    portal-document \
    portal-preview \
    portal-flow \
    portal-editor \
    portal-compose-render
  do
    if ! grep -Fq "dev.keliver:$artifact:$VERSION" "$DEPENDENCY_REPORT"; then
      echo "ERROR: candidate editor graph did not resolve dev.keliver:$artifact:$VERSION." >&2
      exit 1
    fi
  done
  # ... and what it must not: legacy's artifacts, which a release does not publish (-PkeliverLegacy).
  if grep -Eq 'dev\.keliver:(portal-render|portal-legacy-catalog|portal-editor-legacy|keliver-material-[a-z0-9-]+):' "$DEPENDENCY_REPORT"; then
    echo "ERROR: candidate editor graph names a legacy artifact (a release does not publish it):" >&2
    grep -Eo 'dev\.keliver:(portal-render|portal-legacy-catalog|portal-editor-legacy|keliver-material-[a-z0-9-]+):[^ ]*' "$DEPENDENCY_REPORT" | sort -u >&2
    exit 1
  fi
  (
    cd "$CONSUMER_DIR/editor"
    ./gradlew --console=plain "$M2_OPT" wasmJsBrowserDistribution
  )
  test -f "$CONSUMER_DIR/editor/build/dist/wasmJs/productionExecutable/preflight-editor.js"
  echo "==> guest + generated-only editor distribution linked against dev.keliver:*:$VERSION"
}

# Called plainly, never in a condition: `set -e` is off inside `f || …` and `if f`.
for part in ${RUN[@]+"${RUN[@]}"}; do
  echo
  echo "=== part $part, started $(date -u +%H:%MZ)"
  "part_$part"
  echo "=== part $part: green, ended $(date -u +%H:%MZ)"
done

if [ "${#RUN[@]}" -lt "${#PARTS[@]}" ]; then
  echo "This was one part (${RUN[*]:-}) of ${PARTS[*]}: a release needs them all."
  exit 0
fi

echo
echo "=============================================="
echo " PREFLIGHT GREEN — $VERSION"
echo "=============================================="
echo
case "$VERSION" in
  *-SNAPSHOT)
    echo "$VERSION is a SNAPSHOT — this validated the build, not a release."
    echo "To preflight an actual release, bump KELIVER_VERSION in"
    echo "$VERSION_CONST_FILE and re-run with that version."
    ;;
  *)
    echo "Publishing to Maven Central is IRREVERSIBLE: the workflow holds the upload for review,"
    echo "and a person presses Publish in the Central Portal (docs/MAVEN_CENTRAL_SETUP.md)."
    echo "Next, if you intend to release: RELEASING.md, rows R1 to R5 (KELIVER_VERSION is $VERSION,"
    echo "the tag names the merge commit by its sha, then the publishing workflow)."
    ;;
esac
