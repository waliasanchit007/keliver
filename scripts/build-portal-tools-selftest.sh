#!/usr/bin/env bash
# Copyright (C) 2026 Keliver contributors. Licensed under the Apache License, Version 2.0.
#
# build-portal-tools-selftest — build-portal-tools.sh refuses to build a tools zip whose bundled
# development host runs a different Zipline engine than the apps its scaffolders wire by default
# (NF2): the host is built from the checkout, so it runs the catalog's Zipline (dev.keliver.zipline:
# QuickJS 2026; app.cash.zipline: QuickJS 2021), and keliver-runtime-line.sh says which line the
# scaffolders' default Keliver version is on.
#
#   scripts/build-portal-tools-selftest.sh <disposable-parent> [--package <unpacked tools bundle>]
#
# (--package: also runs that bundle's own bin/keliver-migrate on the migration tool's legacy fixture;
# without it the run uses this checkout's relay install when built, else it is skipped.)
#
# Runs build-portal-tools.sh with KELIVER_TOOLS_PREFLIGHT_ONLY=1 (its checks, no Gradle) in fixture
# copies of this checkout's scripts/, gradle/libs.versions.toml and build-support/portal-tools.version,
# four ways (catalog group x keliver-init's default), plus the refusals (an unknown group, no helper,
# a default past the helper's newest line, a sibling scaffolder with a fixed default) and this
# checkout as it stands.
set -euo pipefail
ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
PARENT="${1:?usage: build-portal-tools-selftest.sh <disposable-parent>}"
mkdir -p "$PARENT"
RUN="$(mktemp -d "$PARENT/build-portal-tools-selftest.XXXXXX")"
pass=0; fail=0
ok() { echo "ok   $*"; pass=$((pass + 1)); }
bad() { echo "FAIL $*"; fail=$((fail + 1)); }

SCRIPTS=(build-portal-tools.sh keliver-runtime-line.sh keliver-init keliver-new-editor.sh
  keliver-new-device-target.sh keliver-new-production-host.sh keliver-new-ios-host.sh)

# fixture <name> <catalog group> <scaffold default>: a root whose catalog names <group> and whose
# keliver-init defaults to <scaffold default> (the same edit a tools release makes). keliver-init is
# the only scaffolder with a default: the others follow the app's own Keliver version, and
# build-portal-tools.sh refuses a sibling that falls back to a fixed one.
fixture() {
  local d="$RUN/$1" group="$2" v="$3" s
  mkdir -p "$d/scripts" "$d/gradle" "$d/build-support"
  for s in "${SCRIPTS[@]}"; do cp "$ROOT/scripts/$s" "$d/scripts/"; done
  cp "$ROOT/build-support/portal-tools.version" "$d/build-support/"
  sed -E "s/^(zipline(-[A-Za-z]+)?[[:space:]]*=[[:space:]]*\{[[:space:]]*module[[:space:]]*=[[:space:]]*\")[^:\"]+:/\1$group:/" \
    "$ROOT/gradle/libs.versions.toml" > "$d/gradle/libs.versions.toml"
  sed -i.bak -E "s/^KELIVER_VERSION=\"\\\$\{KELIVER_VERSION:-[^}]+\}\"/KELIVER_VERSION=\"\${KELIVER_VERSION:-$v}\"/" "$d/scripts/keliver-init"
  grep -qF "KELIVER_VERSION=\"\${KELIVER_VERSION:-$v}\"" "$d/scripts/keliver-init" \
    || { echo "fixture $1: could not set keliver-init's default to $v" >&2; exit 1; }
  rm -f "$d"/scripts/*.bak
  echo "$d"
}

# run_case <label> <root> <expected rc> [<text the output must contain>]
run_case() {
  local label="$1" d="$2" want="$3" text="${4:-}" out rc=0
  out="$(KELIVER_TOOLS_PREFLIGHT_ONLY=1 bash "$d/scripts/build-portal-tools.sh" 2>&1)" || rc=$?
  if [ "$rc" = "$want" ] && { [ -z "$text" ] || grep -qF -- "$text" <<<"$out"; }; then
    ok "$label"
  else
    bad "$label (rc=$rc, wanted $want${text:+ and \"$text\"}): $(tail -3 <<<"$out" | tr '\n' ' ')"
  fi
  # Preflight never reaches Gradle, so nothing is staged. Checked in fixtures only: a real
  # checkout may hold an earlier build's directory (review of #294, L2).
  [ "$d" = "$ROOT" ] || [ ! -e "$d/build/portal-tools" ] || bad "$label: preflight staged $d/build/portal-tools"
}

echo "=== the bundled host's engine must match the scaffolders' default line"
run_case "fork host, scaffolders on 0.4.1: refused, naming both lines" \
  "$(fixture fork-041 dev.keliver.zipline 0.4.1)" 1 "REFUSING to build: the bundled development host would not run"
run_case "fork host, scaffolders on 0.4.1: the message names QuickJS 2026 and keliver 0.4.1" \
  "$RUN/fork-041" 1 "runs QuickJS 2026 (Keliver's Zipline fork)"
run_case "fork host, scaffolders on 0.4.1: the message names the fork's line from the table" \
  "$RUN/fork-041" 1 "the fork line is 0.5"
run_case "fork host, scaffolders on 0.5.0: built" \
  "$(fixture fork-050 dev.keliver.zipline 0.5.0)" 0 "matches"
run_case "fork host, scaffolders on 0.5.0-rc1 (a pre-release is the fork line): built" \
  "$(fixture fork-050rc dev.keliver.zipline 0.5.0-rc1)" 0 "matches"
run_case "upstream host, scaffolders on 0.4.1: built" \
  "$(fixture up-041 app.cash.zipline 0.4.1)" 0 "matches"
run_case "upstream host, scaffolders on 0.5.0: refused" \
  "$(fixture up-050 app.cash.zipline 0.5.0)" 1 "runs QuickJS 2021 (upstream Zipline)"
d="$(fixture nogroup example.invalid 0.4.1)"
run_case "a catalog Zipline group that is neither: refused" "$d" 1 "cannot tell which engine"
d="$(fixture noline dev.keliver.zipline 0.5.0)"; rm "$d/scripts/keliver-runtime-line.sh"
run_case "no keliver-runtime-line.sh: refused" "$d" 1 "keliver-runtime-line.sh is missing"
# A default past the table's newest line: the helper's own reason, not an unbound variable.
run_case "scaffolders on 0.9.0 (past the newest line): refused with the helper's reason" \
  "$(fixture past dev.keliver.zipline 0.9.0)" 1 "needs a newer tools bundle"
d="$(fixture sibling dev.keliver.zipline 0.5.0)"
# shellcheck disable=SC2016 # the ${...} is the script's text, not this shell's
sed -i.bak -E 's/^KELIVER_VERSION="\$\{KELIVER_VERSION:-\}"/KELIVER_VERSION="${KELIVER_VERSION:-0.5.0}"/' "$d/scripts/keliver-new-device-target.sh"
rm -f "$d"/scripts/*.bak
run_case "a sibling scaffolder with a fixed default: refused" "$d" 1 "keliver-new-device-target.sh falls back to a fixed keliver version"

echo "=== this checkout as it stands"
expect_rc=0 expect_text="matches"
if grep -qE '^zipline[[:space:]]*=[[:space:]]*\{[[:space:]]*module[[:space:]]*=[[:space:]]*"dev\.keliver\.zipline:' "$ROOT/gradle/libs.versions.toml" \
  && grep -qE '^KELIVER_VERSION="\$\{KELIVER_VERSION:-0\.[0-4]\.' "$ROOT/scripts/keliver-init"; then
  expect_rc=1  # the fork catalog with a pre-0.5 scaffold default: what NF2's switch leaves until the tools release
  expect_text="REFUSING to build"  # the refusal itself, not any exit 1 (an unbound variable exits 1 too)
fi
run_case "this checkout (expected rc $expect_rc, \"$expect_text\")" "$ROOT" "$expect_rc" "$expect_text"

echo "=== bin/keliver-migrate (MS4-32): the launcher the zip carries beside keliver-publish"
# The relay's install carries the tool (relay/bin/keliver-migrate-jvm runs portal-migrate's main, whose jar
# rides in relay/lib, as keliver-publish-jvm and keliver-check-jvm do); the zip has no second install.
grep -q 'cp scripts/keliver-migrate "\$STAGE/bin/"' "$ROOT/scripts/build-portal-tools.sh" \
  && grep -q 'relay/bin/keliver-migrate-jvm' "$ROOT/scripts/build-portal-tools.sh" \
  && grep -q 'relay/lib' "$ROOT/scripts/build-portal-tools.sh" \
  && ! grep -q 'STAGE/migrate' "$ROOT/scripts/build-portal-tools.sh" \
  && ok "build-portal-tools.sh stages the launcher and checks the relay carries the tool (no second install)" \
  || bad "build-portal-tools.sh does not stage bin/keliver-migrate and check relay/bin/keliver-migrate-jvm"
grep -q 'bin/keliver-migrate' "$ROOT/docs/PORTAL_TOOLS_README.md" \
  && ok "the bundle's README names bin/keliver-migrate" || bad "the bundle's README (docs/PORTAL_TOOLS_README.md) does not name bin/keliver-migrate"
B="$RUN/bundle"; mkdir -p "$B/bin"; cp "$ROOT/scripts/keliver-migrate" "$B/bin/"; chmod +x "$B/bin/keliver-migrate"
rc=0; out="$(env -u KELIVER_RELAY_HOME "$B/bin/keliver-migrate" --help 2>&1)" || rc=$?
if [ "$rc" = 1 ] && grep -qF "relay/bin/keliver-migrate-jvm not found" <<<"$out"; then
  ok "a bundle with no relay install: refused (1), naming the path"
else
  bad "a bundle with no relay install (rc=$rc): $out"
fi
# The launcher on the tool's own legacy fixture runs against an unpacked bundle (--package <dir>, what
# portal-tools.yml passes) or, without one, this checkout's relay install (./gradlew :portal-relay:installDist;
# ci.yml has no Gradle step here, so it skips there and portal-tools.yml carries the real run).
FIXTURE="$ROOT/portal-migrate/src/legacyFixtures/widgets.kt"
LAUNCHER=""
if [ "${2:-}" = "--package" ]; then
  LAUNCHER="${3:?--package needs an unpacked tools bundle}/bin/keliver-migrate"
  [ -x "$LAUNCHER" ] || { bad "the package has no executable bin/keliver-migrate"; LAUNCHER=""; }
  ls "$3"/relay/lib/portal-migrate*.jar > /dev/null 2>&1 && [ ! -e "$3/migrate" ] \
    && ok "the package carries portal-migrate's jar in relay/lib and no second install" || bad "the package's relay/lib has no portal-migrate jar, or it has a migrate/ directory"
elif [ -x "$ROOT/portal-relay/build/install/portal-relay/bin/keliver-migrate-jvm" ]; then
  ln -s "$ROOT/portal-relay/build/install/portal-relay" "$B/relay"
  LAUNCHER="$B/bin/keliver-migrate"
fi
if [ -n "$LAUNCHER" ] && [ -f "$FIXTURE" ]; then
  before="$(shasum "$FIXTURE")"
  rc=0; "$LAUNCHER" "$FIXTURE" > "$RUN/migrate.out" 2> "$RUN/migrate.err" || rc=$?
  # Without --write: the converted source on stdout, the report on stderr, the fixture untouched. The fixture
  # converts completely today (66 converted, 0 reported: exit 0); an exit 2 would mean calls left as written.
  if [ "$rc" = 0 ] && grep -qE "widgets\.kt: [1-9][0-9]* converted, 0 reported" "$RUN/migrate.err" \
    && [ -s "$RUN/migrate.out" ] && [ "$(shasum "$FIXTURE")" = "$before" ]; then
    ok "bin/keliver-migrate on legacyFixtures/widgets.kt: exit 0, the report on stderr ($(grep -E 'widgets\.kt:' "$RUN/migrate.err" | head -1 | sed -E 's/^.*widgets\.kt: //')), the source on stdout, no --write, the fixture unchanged"
  else
    bad "bin/keliver-migrate on widgets.kt (rc=$rc): $(head -3 "$RUN/migrate.err" | tr '\n' ' ')"
  fi
else
  echo "skip bin/keliver-migrate on legacyFixtures/widgets.kt: no --package and no relay install (run ./gradlew :portal-relay:installDist first)"
fi

rm -rf "$RUN"
echo "build-portal-tools-selftest: $pass passed, $fail failed"
[ "$fail" = 0 ]
