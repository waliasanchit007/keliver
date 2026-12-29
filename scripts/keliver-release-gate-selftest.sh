#!/usr/bin/env bash
# Copyright (C) 2026 Keliver contributors. Licensed under the Apache License, Version 2.0.
#
# The release gate's parts and the workflows around it, read as text (no Gradle, no network):
#   1. release-gate.yml's matrix is exactly what keliver-release-preflight.sh --list-parts prints,
#      and every part has its function; unknown parts and options are refused;
#   2. both publishing workflows call release-gate.yml with their guard's commit, pass it no
#      secrets, and their publish job needs it.
set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
cd "$ROOT"
GATE=scripts/keliver-release-preflight.sh
WORKFLOW=.github/workflows/release-gate.yml

failed=0
ok() { echo "ok: $1"; }
bad() { echo "FAIL: $1"; failed=1; }

parts="$(bash "$GATE" --list-parts)"
matrix="$(sed -nE 's/^        part: \[(.*)\]$/\1/p' "$WORKFLOW" | tr -d ' ' | tr ',' '\n')"
if [ -n "$parts" ] && [ "$parts" = "$matrix" ]; then
  ok "the matrix is --list-parts: $(tr '\n' ' ' <<< "$parts")"
else
  bad "$WORKFLOW runs [$(tr '\n' ' ' <<< "$matrix")], $GATE has [$(tr '\n' ' ' <<< "$parts")]"
fi
while IFS= read -r part; do
  if grep -q "^part_$part() {" "$GATE"; then ok "part $part has its function"; else bad "no part_$part in $GATE"; fi
done <<< "$parts"

refused() {
  local what="$1" status=0; shift
  bash "$GATE" "$@" > /dev/null 2>&1 || status=$?
  if [ "$status" = 2 ]; then ok "refused: $what"; else bad "$what: exit $status, not 2"; fi
}
refused "an unknown part" --part nothing
refused "--part without a name" --part
refused "an unknown option" --all
refused "two versions" 1.0.0 1.0.1
refused "an option after the part" --part stage --list-parts

# A job's own lines: from `  <name>:` to the next key at that depth.
job() { awk -v name="  $2:" '$0 == name { on = 1; next } on && /^  [A-Za-z0-9_-]+:/ { on = 0 } on && !/^ *#/' "$1"; }
for f in .github/workflows/publish.yml .github/workflows/publish-maven-central.yml; do
  gate="$(job "$f" gate)"
  if [ "$gate" = $'    name: Release gate\n    needs: guard\n    uses: ./.github/workflows/release-gate.yml\n    with:\n      commit: ${{ needs.guard.outputs.sha }}' ]; then
    ok "$f: the gate job calls release-gate.yml with the guard's commit, and passes nothing else"
  else
    bad "$f: its gate job is not the call this self-test expects: $gate"
  fi
  publish="$(job "$f" publish)"
  # Without an `if:` a job runs only when every job it needs succeeded.
  if grep -qx '    needs: \[guard, gate\]' <<< "$publish" && ! grep -q '^    if:' <<< "$publish"; then
    ok "$f: publish needs the gate, with no condition of its own"
  else
    bad "$f: publish does not need [guard, gate], or has an if:"
  fi
done

[ "$failed" = 0 ] || exit 1
echo "keliver-release-gate-selftest: ok"
