#!/bin/bash
# Assembles the keliver-portal-tools release bundle: the portal server (relay),
# the MCP agent surface, the wasm editor, and the keliver-portal / keliver-init
# launchers — everything a developer needs to run the portal against their OWN
# app repo, WITHOUT cloning keliver. Consumed by the portal-tools release
# workflow (attaches the zip to the GitHub release) and runnable locally.
set -euo pipefail
# `| grepq`: `| grep` that reads all its input. `grep -q` stops at the first match, and under pipefail the writer's SIGPIPE then reads as no match.
grepq() { local rc=0; grep "$@" || rc=$?; cat >/dev/null; return "$rc"; }
ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
cd "$ROOT"
export JAVA_HOME="${JAVA_HOME:-$(/usr/libexec/java_home -v 17 2>/dev/null || true)}"

# The tools bundle has its OWN version line. It ships launchers, the relay, the
# MCP binary and an editor build; the Maven libraries an adopter compiles
# against are versioned separately and are NOT rebuilt or republished by this
# script. Bumping one must never force a bump of the other — naming a ZIP is not
# a reason to move a published library coordinate.
TOOLS_VERSION="${1:-$(tr -d ' \n' < "$ROOT/build-support/portal-tools.version")}"
# The Maven version this bundle's scaffolders wire new projects to: read from
# the scaffolders themselves, not from KELIVER_VERSION. The library line can move
# (a release-prep commit bumps KELIVER_VERSION before Central serves it) while
# the scaffolders stay on the published version until a tools release moves
# them, and VERSION.json must describe what the bundle actually wires in.
scaffold_default() { sed -nE 's/^KELIVER_VERSION="\$\{KELIVER_VERSION:-([^}]+)\}".*/\1/p' "$ROOT/scripts/$1" | head -1; }
MAVEN_VERSION="$(scaffold_default keliver-init)"
[ -n "$MAVEN_VERSION" ] || { echo "build-portal-tools: scripts/keliver-init names no default keliver version" >&2; exit 1; }
# Only keliver-init (which makes the app) has a default version. The scaffolders
# that extend an app have none: the app's Keliver version picks its whole
# toolchain (keliver-runtime-line.sh), so an app whose keliver.portal.json
# cannot be read or parsed, or names none, is refused. A fixed fallback coming
# back would silently give such an app one line's toolchain.
for s in keliver-new-production-host.sh keliver-new-ios-host.sh keliver-new-device-target.sh keliver-new-editor.sh; do
  if [ -n "$(scaffold_default "$s")" ] || grep -qE "(v\.strip\(\) else|except Exception: print\()[ ]*'[0-9]" "$ROOT/scripts/$s"; then
    echo "build-portal-tools: scripts/$s falls back to a fixed keliver version for an app that names none; it must refuse instead" >&2
    exit 1
  fi
done
# NF2: the bundled development host (portal-device-android) is built from THIS checkout, so it runs
# this checkout's Zipline: the fork's QuickJS 2026 when the version catalog names dev.keliver.zipline,
# upstream's QuickJS 2021 when it names app.cash.zipline. The two engines' bytecode is not
# interchangeable (the host refuses a manifest that names another engine), so an app the scaffolders
# wire by default must be on the same line (keliver-runtime-line.sh), or the zip's own host cannot load
# the guests its own keliver-init scaffolds. Since tools 0.3.19 both are the 0.5 line
# (docs/PORTAL_TOOLS_RELEASE.md, "Zipline line").
[ -f "$ROOT/scripts/keliver-runtime-line.sh" ] || { echo "build-portal-tools: scripts/keliver-runtime-line.sh is missing" >&2; exit 1; }
# shellcheck source=keliver-runtime-line.sh
. "$ROOT/scripts/keliver-runtime-line.sh"
keliver_zipline_line "$MAVEN_VERSION" \
  || { echo "build-portal-tools: keliver-init's default '$MAVEN_VERSION': ${KELIVER_LINE_ERROR:-keliver-runtime-line.sh refused it}" >&2; exit 1; }
SCAFFOLD_FORK="$KELIVER_ZIPLINE_FORK"
# The first line on the fork, for the refusal below: the oldest line in the table whose Zipline is the fork.
FORK_LINE=""
for l in $KELIVER_LINES; do
  if (keliver_zipline_line "$l.0" 2>/dev/null && [ "$KELIVER_ZIPLINE_FORK" = true ]); then FORK_LINE="$l"; break; fi
done
CATALOG_ZIPLINE="$(sed -nE 's/^zipline[[:space:]]*=[[:space:]]*\{[[:space:]]*module[[:space:]]*=[[:space:]]*"([^:"]+):zipline".*/\1/p' "$ROOT/gradle/libs.versions.toml" | head -1)"
case "$CATALOG_ZIPLINE" in
  dev.keliver.zipline) HOST_FORK=true; HOST_ENGINE="QuickJS 2026 (Keliver's Zipline fork)" ;;
  app.cash.zipline) HOST_FORK=false; HOST_ENGINE="QuickJS 2021 (upstream Zipline)" ;;
  *) echo "build-portal-tools: gradle/libs.versions.toml's zipline names group '${CATALOG_ZIPLINE:-?}'; cannot tell which engine the bundled host runs" >&2; exit 1 ;;
esac
if [ "$HOST_FORK" != "$SCAFFOLD_FORK" ]; then
  if $HOST_FORK; then
    scaffold_line="keliver $MAVEN_VERSION, upstream Zipline (QuickJS 2021 bytecode); the fork line is ${FORK_LINE:-missing from the table in keliver-runtime-line.sh}"
  else
    scaffold_line="keliver $MAVEN_VERSION, Keliver's Zipline fork (QuickJS 2026 bytecode)"
  fi
  {
    echo "build-portal-tools: REFUSING to build: the bundled development host would not run the apps this zip scaffolds."
    echo "  the host (built from this checkout, catalog group $CATALOG_ZIPLINE) runs $HOST_ENGINE;"
    echo "  keliver-init wires a new app, by default, to $scaffold_line"
    echo "  (the other scaffolders follow the app's own version)."
    echo "  Move the scaffold default (KELIVER_VERSION in keliver-init) to the host's line"
    echo "  once those libraries are on Maven Central, or build from a commit whose Zipline matches it."
    echo "  See docs/PORTAL_TOOLS_RELEASE.md, \"Zipline line\"."
  } >&2
  exit 1
fi
echo "==> zipline line: the bundled host runs $HOST_ENGINE; the scaffolders' default keliver $MAVEN_VERSION matches"
# KELIVER_TOOLS_PREFLIGHT_ONLY=1: stop after the checks above (no Gradle); what the selftest runs.
[ "${KELIVER_TOOLS_PREFLIGHT_ONLY:-0}" = "1" ] && { echo "==> preflight only (KELIVER_TOOLS_PREFLIGHT_ONLY=1): stopping before the build"; exit 0; }
SOURCE_COMMIT="$(git -C "$ROOT" rev-parse HEAD 2>/dev/null || echo unknown)"
SOURCE_DIRTY="$(git -C "$ROOT" status --porcelain 2>/dev/null | wc -l | tr -d ' ')"
VERSION="$TOOLS_VERSION"
OUT="$ROOT/build/portal-tools"
STAGE="$OUT/keliver-portal-tools-$TOOLS_VERSION"
echo "==> building keliver-portal-tools $TOOLS_VERSION"
echo "    maven dependency version: $MAVEN_VERSION (unchanged by this script)"
echo "    source commit: $SOURCE_COMMIT${SOURCE_DIRTY:+ (+$SOURCE_DIRTY uncommitted)}"

echo "==> gradle: relay + mcp installDist, editor wasm dist, device host APK"
# U22: the bundled APK is the GENERIC DEVELOPMENT HOST. -Pkeliver.devOnlyHost=true
# is what makes it one: no portal key is embedded and BuildConfig.DEV_ONLY is
# true, so it refuses production mode instead of running it unverified. This is
# an explicit build input — it must NOT depend on whether the build machine
# happens to have a portal store, which is how a developer's own key ended up
# inside a candidate bundle.
# -Pkeliver.genericEditor=true: the bundled editor is the GENERIC one, with no
# compiled component adapters (they are looked up by name; this repo's would
# draw its sample components in place of an app's). See web-spike/build.gradle.
./gradlew -q -Pkeliver.devOnlyHost=true -Pkeliver.genericEditor=true \
  :portal-relay:installDist \
  :portal-mcp:installDist \
  :web-spike:wasmJsBrowserDistribution \
  :portal-device-android:assembleDebug

rm -rf "$STAGE"
mkdir -p "$STAGE/relay" "$STAGE/mcp" "$STAGE/editor" "$STAGE/bin" "$STAGE/wrapper/gradle/wrapper" "$STAGE/host"

cp -R portal-relay/build/install/portal-relay/. "$STAGE/relay/"
cp -R portal-mcp/build/install/portal-mcp/. "$STAGE/mcp/"
cp -R web-spike/build/dist/wasmJs/productionExecutable/. "$STAGE/editor/"
cp scripts/keliver-portal scripts/keliver-init "$STAGE/bin/"
# W3: publish without the relay, into a static layout (relay/bin/keliver-publish-jvm
# is its JVM entry point, installed with the relay above).
cp scripts/keliver-publish "$STAGE/bin/"
[ -x "$STAGE/relay/bin/keliver-publish-jvm" ] || { echo "relay/bin/keliver-publish-jvm is missing from the relay install" >&2; exit 1; }
# MS4-31/32: keliver-migrate (legacy screens to the generated Compose API); relay/bin/keliver-migrate-jvm
# runs portal-migrate's main, whose jar rides in relay/lib.
cp scripts/keliver-migrate "$STAGE/bin/"
[ -x "$STAGE/relay/bin/keliver-migrate-jvm" ] || { echo "relay/bin/keliver-migrate-jvm is missing from the relay install" >&2; exit 1; }
ls "$STAGE"/relay/lib/portal-migrate*.jar > /dev/null 2>&1 || { echo "portal-migrate's jar is missing from relay/lib" >&2; exit 1; }
# WS5: keliver-check (compile, editor ingest, unsupported APIs, bundle budget);
# relay/bin/keliver-check-jvm is its file-reading half.
cp scripts/keliver-check "$STAGE/bin/"
[ -x "$STAGE/relay/bin/keliver-check-jvm" ] || { echo "relay/bin/keliver-check-jvm is missing from the relay install" >&2; exit 1; }
# Scaffolders so external app repos get the same DX (C1 new-component; ② new-editor).
cp scripts/keliver-new-screen.sh scripts/keliver-new-component.sh scripts/keliver-new-editor.sh \
   scripts/keliver-new-device-target.sh scripts/keliver-install-device-host.sh \
   scripts/keliver-new-production-host.sh scripts/keliver-new-publish-target.sh \
   scripts/keliver-new-ios-host.sh scripts/keliver-run-android.sh scripts/keliver-run-ios.sh "$STAGE/bin/"
# NF2: sourced by keliver-init and those scaffolders (which Zipline an app's Keliver version needs);
# not a command, so not executable.
cp scripts/keliver-runtime-line.sh "$STAGE/bin/"
# Sourced by the two host scaffolders: which key a host trusts. Not executable either.
cp scripts/keliver-production-key.sh "$STAGE/bin/"
# MS4-32 slice 3: what the scaffolders know about an app's own components (key 100): the publish target's guest
# side and the host scaffolders' host side call it, one implementation. A script they run, not a command.
cp scripts/keliver-app-components.py "$STAGE/bin/"
# NF5 A5: what the two host scaffolders apply a line's edits to a shared template file with. Not a command either.
cp scripts/keliver-line-edits.py "$STAGE/bin/"
# MS4-34 (D15): the agent files keliver-init copies into a new app on the 0.5 line (it finds them at
# bin/../agent, in the layout they link in): llms.txt, docs/AGENT_GUIDE.md and docs/agent/*.md. Generated and checked
# in at the repository root; the build fails rather than ship a bundle whose scaffolder has nothing to copy.
mkdir -p "$STAGE/agent/docs/agent"
cp llms.txt "$STAGE/agent/"
cp docs/AGENT_GUIDE.md "$STAGE/agent/docs/"
cp docs/agent/*.md "$STAGE/agent/docs/agent/"
[ -f "$STAGE/agent/llms.txt" ] && [ -f "$STAGE/agent/docs/AGENT_GUIDE.md" ] && [ -f "$STAGE/agent/docs/agent/core.md" ] \
  || { echo "build-portal-tools: the agent files did not reach $STAGE/agent" >&2; exit 1; }
# The production-host scaffolder's templates: an Android module's SOURCE, with
# no key in it — the key is copied from the adopter's own store when they run
# the scaffolder. It finds them at bin/../templates.
mkdir -p "$STAGE/templates"
cp -R scripts/templates/production-host "$STAGE/templates/"
cp -R scripts/templates/production-host-embed "$STAGE/templates/"
# K3: the dependency floor the embedded host imposes on an app, resolved from
# that template now, so the scaffolder can print it before it writes anything.
echo "==> the embed template's dependency floor"
rm -rf "$OUT/embed-floor"
scripts/keliver-embed-floor.sh "$OUT/embed-floor" "$STAGE/templates/production-host-embed/dependency-floor.json"
# keliver-new-publish-target.sh's signing block, appended to an app's build.gradle.
cp -R scripts/templates/publish "$STAGE/templates/"
# keliver-new-ios-host.sh's iOS host: a KMP framework build plus an Xcode app shell.
cp -R scripts/templates/ios-host "$STAGE/templates/"
cp -R scripts/templates/ios-host-embed "$STAGE/templates/"
# keliver-new-device-target.sh's guest timing file (also for upgrading an app by hand).
cp -R scripts/templates/guest "$STAGE/templates/"
# The store contract has to travel with the tools. keliver-record-http.sh asks
# keliver-store-path.sh where this app's store is; without both, an adopter's
# recording client looks for its token in a directory that stopped being the
# store. keliver-adopt-legacy-store.sh is the documented upgrade route.
# keliver-store-recover.sh is the supported answer when an app has been moved,
# renamed, or split across a symlink and its real path — the relay refuses to
# start in those cases and names this command, so it must be in the bundle the
# refusal is printed from.
cp scripts/keliver-store-path.sh scripts/keliver-record-http.sh \
   scripts/keliver-adopt-legacy-store.sh scripts/keliver-store-recover.sh "$STAGE/bin/"
chmod +x "$STAGE/bin/keliver-portal" "$STAGE/bin/keliver-init" "$STAGE/bin/keliver-publish" "$STAGE/bin/keliver-migrate" "$STAGE/bin/keliver-check" \
  "$STAGE/bin/keliver-new-screen.sh" "$STAGE/bin/keliver-new-component.sh" "$STAGE/bin/keliver-new-editor.sh" \
  "$STAGE/bin/keliver-new-device-target.sh" "$STAGE/bin/keliver-install-device-host.sh" \
  "$STAGE/bin/keliver-new-production-host.sh" "$STAGE/bin/keliver-new-publish-target.sh" \
  "$STAGE/bin/keliver-new-ios-host.sh" "$STAGE/bin/keliver-run-android.sh" "$STAGE/bin/keliver-run-ios.sh" \
  "$STAGE/bin/keliver-store-path.sh" "$STAGE/bin/keliver-record-http.sh" \
  "$STAGE/bin/keliver-adopt-legacy-store.sh" "$STAGE/bin/keliver-store-recover.sh"

# The device host APK, so `keliver-new-device-target.sh` has somewhere to run.
# This is a LOCALLY BUILT artifact shipped inside this bundle — it is NOT
# published anywhere, and nothing fetches it from a store or a release page.
APK_SRC=portal-device-android/build/outputs/apk/debug/portal-device-android-debug.apk
# Fail the build rather than ship a host carrying somebody's portal identity.
if unzip -l "$APK_SRC" | grepq -q 'assets/portal_ed25519.pub'; then
  echo "REFUSING to package: $APK_SRC embeds assets/portal_ed25519.pub." >&2
  echo "The bundled host must be development-only and key-free (U22)." >&2
  exit 1
fi
cp "$APK_SRC" "$STAGE/host/keliver-device-host-$VERSION.apk"
( cd "$STAGE/host" && shasum -a 256 "keliver-device-host-$VERSION.apk" > "keliver-device-host-$VERSION.apk.sha256" )
cp docs/DEVICE_HOST.md "$STAGE/host/README.md"
# The gradle wrapper so `keliver-init` scaffolds immediately-buildable projects.
# It names the Gradle the scaffolders' pinned AGP/Kotlin/Compose run on
# (scripts/templates/app-wrapper), NOT this repo's build wrapper: an app on
# AGP 8.12 fails to configure on Gradle 9.6 or later.
bash scripts/keliver-app-wrapper.sh "$STAGE/wrapper"
# A packaged script that runs or sources a file beside itself ("$HERE/keliver-…") has it here: 0.3.19's first candidate
# lacked keliver-line-edits.py, and its host scaffolders refused every 0.5 app.
MISSING_SIBLINGS="$(cd "$STAGE/bin" && grep -ohE '\$(\{HERE\}|HERE|\{SCRIPT_DIR\}|SCRIPT_DIR|\{DIR\}|DIR)/keliver-[A-Za-z0-9.-]+' -- * | sed 's|.*/||' | sort -u \
  | while IFS= read -r s; do [ -e "$s" ] || printf '%s ' "$s"; done)"
[ -z "$MISSING_SIBLINGS" ] || { echo "build-portal-tools: bin/ lacks what its own scripts run beside themselves: $MISSING_SIBLINGS" >&2; exit 1; }
cmp -s scripts/templates/app-wrapper/wrapper.properties "$STAGE/wrapper/gradle/wrapper/gradle-wrapper.properties" \
  || { echo "build-portal-tools: the bundle's wrapper is not scripts/templates/app-wrapper's" >&2; exit 1; }
cp docs/PORTAL_TOOLS_README.md "$STAGE/README.md"
# W8: the signing-key rotation procedure, which README.md, host/README.md and the guide point to.
cp docs/KEY_ROTATION.md "$STAGE/KEY_ROTATION.md"

# What this package IS, recorded inside it. An adopter holding only the zip can
# answer: which tools build is this, what source produced it, and which Maven
# coordinate will my scaffolded project depend on.
cat > "$STAGE/VERSION.json" <<JSON
{
  "toolsVersion": "$TOOLS_VERSION",
  "sourceCommit": "$SOURCE_COMMIT",
  "sourceDirtyFiles": $SOURCE_DIRTY,
  "mavenDependencyVersion": "$MAVEN_VERSION",
  "builtBy": "scripts/build-portal-tools.sh"
}
JSON
printf 'keliver-portal-tools %s\nsource commit %s\nmaven dependency version %s\n' \
  "$TOOLS_VERSION" "$SOURCE_COMMIT" "$MAVEN_VERSION" > "$STAGE/VERSION"

# zip UPDATES an existing archive, so a stale zip keeps entries that no longer
# exist in the staging tree. Remove it first; $STAGE is already rebuilt above.
rm -f "$OUT/keliver-portal-tools-$VERSION.zip"
( cd "$OUT" && zip -qr "keliver-portal-tools-$VERSION.zip" "keliver-portal-tools-$VERSION" )
echo "==> bundle: $OUT/keliver-portal-tools-$VERSION.zip"
ls -lh "$OUT/keliver-portal-tools-$VERSION.zip" | awk '{print "    "$5}'
