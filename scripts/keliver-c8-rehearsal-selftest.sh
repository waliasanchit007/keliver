#!/usr/bin/env bash
#
# keliver-c8-rehearsal-selftest: keliver-c8-rehearsal.sh's refusals and pure checks, with no Gradle, no relay and no
# device (seconds; ci.yml's linux-build job may run it).
#
#   scripts/keliver-c8-rehearsal-selftest.sh [<disposable-parent>]
#
#  - the arguments it refuses (a relative or existing work directory, ~/.m2, the owner's ports, an unknown option,
#    --reuse without an earlier publish), each BEFORE anything is created;
#  - --check-manifest on fixtures: a 0.5 bundle passes; unsigned, no keliver.compose, quickjs-2021 each fail;
#  - --check-deps on fixtures: all artifacts at the version pass; a keliver-material-* or an artifact at another
#    version fails.
set -uo pipefail
# `| grepq`: `| grep` that reads all its input. `grep -q` stops at the first match, and under pipefail the writer's SIGPIPE then reads as no match.
grepq() { local rc=0; grep "$@" || rc=$?; cat >/dev/null; return "$rc"; }
ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd -P)"
C8="$ROOT/scripts/keliver-c8-rehearsal.sh"
PARENT="${1:-${TMPDIR:-/tmp}}"
mkdir -p "$PARENT"
RUN="$(mktemp -d "$(cd "$PARENT" && pwd -P)/keliver-c8-selftest-XXXXXX")"
pass=0; fail=0
ok(){ echo "  PASS  $1"; pass=$((pass + 1)); }
bad(){ echo "  FAIL  $1"; fail=$((fail + 1)); }
refused() { # label, expected message, args...: exit 2, the message, nothing created at the named path
  local label="$1" msg="$2"; shift 2
  local out rc
  out="$(bash "$C8" "$@" 2>&1)"; rc=$?
  if [ "$rc" = 2 ] && printf '%s' "$out" | grepq -q -- "$msg"; then ok "refused: $label"; else bad "$label (exit $rc): $(printf '%s' "$out" | head -2 | tr '\n' ' ')"; fi
}

echo "=== arguments"
refused "no work directory" "usage:"
refused "a relative work directory" "must be absolute" rel/dir
refused "an existing work directory" "must be fresh" "$RUN"
refused "a work directory under ~/.m2" "never" "$HOME/.m2/c8"
refused "an unknown option" "unknown option" "$RUN/w1" --bogus
refused "the owner's relay port" "owner's portal" "$RUN/w2" --port 8077
refused "the owner's editor port" "owner's portal" "$RUN/w3" --port 8096
refused "a non-numeric port" "must be a number" "$RUN/w4" --port abc
refused "--reuse without an earlier publish" "holds no earlier publish" "$RUN/w5" --maven "$RUN" --reuse
refused "a Maven directory under ~/.m2" "never ~/.m2" "$RUN/w6" --maven "$HOME/.m2/x"
refused "a non-fresh Maven directory without --reuse" "pass --reuse" "$RUN/w7" --maven "$RUN"
refused "--candidate with --no-device" "requires both devices" "$RUN/w8" --candidate --no-device
refused "--no-device before --candidate" "requires both devices" "$RUN/w9" --no-device --candidate
usage="$(bash "$C8" 2>&1)"; printf '%s' "$usage" | grepq -q -- '--candidate' && ok "the usage names --candidate" || bad "the usage does not name --candidate"
# The device policy, read from the script (a real run needs Gradle): a missing device fails, SKIP fails under --candidate.
grep -q 'no emulator is up and no --avd was given' "$C8" && grep -q 'CANDIDATE" = 1 \]; then bad' "$C8" \
  && ok "a missing emulator is a failure and --candidate turns SKIP into a failure (policy present)" || bad "the device policy is missing from the script"
for d in w1 w2 w3 w4 w5 w6 w7 w8 w9; do [ ! -e "$RUN/$d" ] || bad "a refused run created $RUN/$d"; done
ok "no refused run created its work directory"

echo "=== --check-manifest"
GOOD='{"modules":{"a":{"url":"a.zipline"}},"unsigned":{"signatures":{"keliver-ed25519-0123456789abcdef":"s1","portal-ed25519":"s2"},"metadata":{"keliver.compose":"10:3,100:1"}}}'
IDX='{"bundles":[{"sequence":1,"keliver.engine":"quickjs-2026"}]}'
printf '%s' "$GOOD" > "$RUN/m-good.json"; printf '%s' "$IDX" > "$RUN/i-good.json"
out="$(bash "$C8" --check-manifest "$RUN/m-good.json" "$RUN/i-good.json" 0.5.0-local.abc 2>&1)"; rc=$?
[ "$rc" = 0 ] && ok "a signed 0.5 bundle with keliver.compose and quickjs-2026 passes" || bad "the good bundle (exit $rc): $out"
printf '%s' "${GOOD/portal-ed25519/other}" > "$RUN/m-order.json"
bash "$C8" --check-manifest "$RUN/m-order.json" "$RUN/i-good.json" 0.5.0 >/dev/null 2>&1 && bad "portal-ed25519 not last passed" || ok "portal-ed25519 must be the last signature"
printf '%s' "${GOOD/keliver.compose/keliver.other}" > "$RUN/m-nocompose.json"
bash "$C8" --check-manifest "$RUN/m-nocompose.json" "$RUN/i-good.json" 0.5.0 >/dev/null 2>&1 && bad "no keliver.compose passed" || ok "a manifest with no keliver.compose fails"
printf '%s' "${IDX/2026/2021}" > "$RUN/i-2021.json"
bash "$C8" --check-manifest "$RUN/m-good.json" "$RUN/i-2021.json" 0.5.0 >/dev/null 2>&1 && bad "quickjs-2021 passed" || ok "an index naming quickjs-2021 fails"
printf 'not json' > "$RUN/m-bad.json"
bash "$C8" --check-manifest "$RUN/m-bad.json" "$RUN/i-good.json" 0.5.0 >/dev/null 2>&1 && bad "unreadable manifest passed" || ok "an unreadable manifest fails"

echo "=== --check-deps"
V=0.5.0-local.abc123
printf '+--- dev.keliver:keliver-compose-core-compose:%s\n+--- dev.keliver:keliver-compose-values:%s\n\\--- dev.keliver:keliver-treehouse-guest:%s\n' $V $V $V > "$RUN/d-good.txt"
out="$(bash "$C8" --check-deps "$RUN/d-good.txt" $V 2>&1)"; rc=$?
[ "$rc" = 0 ] && printf '%s' "$out" | grepq -q "3 dev.keliver artifacts" && ok "every artifact at the version, none legacy: passes" || bad "the good report (exit $rc): $out"
printf '%s\n+--- dev.keliver:keliver-material-compose:%s\n' "$(cat "$RUN/d-good.txt")" $V > "$RUN/d-legacy.txt"
out="$(bash "$C8" --check-deps "$RUN/d-legacy.txt" $V 2>&1)"; rc=$?
[ "$rc" = 1 ] && printf '%s' "$out" | grepq -q "keliver-material-compose" && ok "a keliver-material-* artifact fails, by name" || bad "legacy artifact (exit $rc): $out"
printf '%s\n+--- dev.keliver:keliver-layout-compose:%s\n' "$(cat "$RUN/d-good.txt")" $V > "$RUN/d-layout.txt"
bash "$C8" --check-deps "$RUN/d-layout.txt" $V >/dev/null 2>&1 && bad "keliver-layout-* passed" || ok "a keliver-layout-* artifact fails"
printf '%s\n+--- dev.keliver:keliver-compose-coil-compose:0.4.1\n' "$(cat "$RUN/d-good.txt")" > "$RUN/d-old.txt"
out="$(bash "$C8" --check-deps "$RUN/d-old.txt" $V 2>&1)"; rc=$?
[ "$rc" = 1 ] && printf '%s' "$out" | grepq -q "not at $V" && ok "an artifact at another version fails" || bad "another version (exit $rc): $out"
printf 'nothing here\n' > "$RUN/d-empty.txt"
bash "$C8" --check-deps "$RUN/d-empty.txt" $V >/dev/null 2>&1 && bad "an empty report passed" || ok "a report naming no dev.keliver artifact fails"

echo "RESULT: $pass passed, $fail failed"
[ "$fail" = 0 ]
