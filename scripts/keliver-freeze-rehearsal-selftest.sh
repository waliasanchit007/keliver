#!/usr/bin/env bash
#
# keliver-freeze-rehearsal-selftest — the refusals of scripts/keliver-freeze-rehearsal.sh: each must exit 2 with its message
# AND leave nothing behind (no directory created, not even an empty one), because every refusal comes before the first mkdir.
# No Gradle, no copy: the refusals are all before it.
#
#   scripts/keliver-freeze-rehearsal-selftest.sh <disposable-parent>
set -uo pipefail
ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd -P)"
PARENT="${1:?usage: $0 <disposable-parent>}"
mkdir -p "$PARENT"
RUN="$(mktemp -d "$(cd "$PARENT" && pwd -P)/keliver-freeze-selftest-XXXXXX")"
pass=0; fail=0
ok(){ echo "  PASS  $1"; pass=$((pass + 1)); }
bad(){ echo "  FAIL  $1"; fail=$((fail + 1)); }
SCRIPT="$ROOT/scripts/keliver-freeze-rehearsal.sh"

refused(){ # <name> <must-not-exist path or ""> <message> <args...>
  local name="$1" absent="$2" msg="$3" out rc; shift 3
  out="$(bash "$SCRIPT" "$@" 2>&1)"; rc=$?
  [[ $rc -eq 2 ]] && ok "$name: exit 2" || bad "$name: exit $rc, not 2 ($out)"
  grep -qF -- "$msg" <<< "$out" && ok "$name: says \"$msg\"" || bad "$name: no \"$msg\" in: $out"
  if [[ -n "$absent" ]]; then [[ ! -e "$absent" ]] && ok "$name: created nothing ($absent)" || bad "$name: left $absent behind"; fi
}

refused "--work inside the checkout" "$ROOT/freeze-selftest-work" "is under" --work "$ROOT/freeze-selftest-work"
refused "--work nested inside the checkout" "$ROOT/freeze-selftest-a" "is under" --work "$ROOT/freeze-selftest-a/b/c"
refused "--work around the checkout" "" "contains" --work "$(dirname "$ROOT")"
mkdir -p "$RUN/full"; : > "$RUN/full/file"
refused "--work not empty" "" "is not an empty directory" --work "$RUN/full"
: > "$RUN/afile"
refused "--work is a file" "" "is not an empty directory" --work "$RUN/afile"
refused "--evidence inside the checkout" "$RUN/ev-work" "refusing to write evidence inside the checkout" --work "$RUN/ev-work" --evidence "$ROOT/freeze-selftest-evidence"
[[ ! -e "$ROOT/freeze-selftest-evidence" ]] && ok "--evidence inside the checkout: created nothing" || bad "--evidence inside the checkout: left a directory behind"
refused "--evidence is a file" "$RUN/ev-work2" "exists and is not a directory" --work "$RUN/ev-work2" --evidence "$RUN/afile"
refused "unknown argument" "" "unknown argument" --bogus

echo "keliver-freeze-rehearsal-selftest: $pass passed, $fail failed"
rm -rf "$RUN"
[[ $fail -eq 0 ]]
