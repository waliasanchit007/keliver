#!/usr/bin/env bash
#
# Self-test for docs-check.sh's merge-conflict marker check, in a throwaway git repository.
#
#   scripts/docs-check-selftest.sh
#
# Writes only under a mktemp directory, which it removes. The markers are built at run time so this file carries none.
set -uo pipefail
# `| grepq`: `| grep` that reads all its input. `grep -q` stops at the first match, and under pipefail the writer's SIGPIPE then reads as no match.
grepq() { local rc=0; grep "$@" || rc=$?; cat >/dev/null; return "$rc"; }

HERE="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd -P)"
CHECK="$HERE/docs-check.sh"
W="$(mktemp -d "${TMPDIR:-/tmp}/docs-check-selftest.XXXXXX")" || exit 2
trap 'rm -rf "$W"' EXIT
pass=0; fail=0
ok()  { printf '  PASS  %s\n' "$1"; pass=$((pass+1)); }
bad() { printf '  FAIL  %s\n' "$1"; fail=$((fail+1)); }

OPEN="$(printf '<%.0s' 1 2 3 4 5 6 7) HEAD"
MID="$(printf '=%.0s' 1 2 3 4 5 6 7)"
CLOSE="$(printf '>%.0s' 1 2 3 4 5 6 7) feature"

git init -q "$W/repo"
cd "$W/repo" || exit 2
git config user.email t@example.com
git config user.name t
printf '# Title\n' > base.md
git add base.md
git commit -q -m base
BASE="$(git rev-parse HEAD)"

# expect <name> <0|1> : runs the check against BASE with the working tree as the change.
expect() {
  OUT="$(KELIVER_HYGIENE_PATTERNS=/nonexistent bash "$CHECK" --base "$BASE" 2>&1)"; RC=$?
  if [ "$RC" = "$2" ]; then ok "$1"; else bad "$1 (exit $RC, wanted $2): $OUT"; fi
}
reset() { git rm -q -f --ignore-unmatch -- '*.md' '*.kt' '*Test.kt' >/dev/null 2>&1; printf '# Title\n' > base.md; git add -A; }

echo "=== conflict markers"
printf '# Plan\n%s\nours\n%s\ntheirs\n%s\n' "$OPEN" "$MID" "$CLOSE" > plan.md
git add plan.md
expect "a full marker block in Markdown fails" 1
echo "$OUT" | grepq -q 'conflict marker' && ok "the finding names the conflict marker" || bad "no 'conflict marker' line: $OUT"

reset
printf 'Heading\n%s\nbody\n' "$MID" > setext.md
git add setext.md
expect "a setext heading underline alone is legal" 0

reset
printf 'x\n%s\ny\n' "$MID" > lone.kt
git add lone.kt
expect "a lone ======= in a source file is not flagged" 0

reset
printf 'fun x() {}\n%s\n' "$OPEN" > a.kt
git add a.kt
expect "an opening marker in a source file fails" 1

reset
printf 'val s = 1\n%s\n' "$CLOSE" > ATest.kt
git add ATest.kt
expect "a closing marker in a test source fails too" 1

reset
printf '# Title\nsix ====== is fine\n%s \n' "$MID" > lookalike.md
git add lookalike.md
expect "seven = with a trailing space, no marker, is not flagged" 0

reset
git commit -q -m "a committed file with markers" -a --allow-empty
printf '%s\n' "$OPEN" > base.md
printf '# Title\n%s\n' "$MID" >> base.md
git add base.md
git commit -q -m "touch"
# Markers already in the base are not "added" lines.
BASE="$(git rev-parse HEAD)"
printf '# Title\nmore\n' > other.md
git add other.md
expect "markers that were already committed before the base are not re-flagged" 0

echo "=== $pass passed, $fail failed"
[ "$fail" = 0 ]
