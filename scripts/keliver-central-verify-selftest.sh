#!/usr/bin/env bash
# Copyright (C) 2026 Keliver contributors. Licensed under the Apache License, Version 2.0.
#
# keliver-central-verify.sh against a repository in a directory (file://): no network.
set -euo pipefail

VERIFY="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)/keliver-central-verify.sh"
WORK="$(mktemp -d)"
trap 'rm -rf "$WORK"' EXIT
export KELIVER_CENTRAL_URL="file://$WORK/central"

d=dev/keliver/a/1.0.0
mkdir -p "$WORK/central/$d"
for f in a-1.0.0.pom a-1.0.0.pom.asc a-1.0.0.jar a-1.0.0.jar.asc; do printf '%s' "$f" > "$WORK/central/$d/$f"; done
(cd "$WORK/central" && shasum -a 1 "$d"/*) > "$WORK/manifest"

failed=0
check() { # <what> <expected status> <text it must say> <arguments>
  local what="$1" want="$2" says="$3" out status=0; shift 3
  out="$(bash "$VERIFY" "$@" 2>&1)" || status=$?
  if [ "$status" = "$want" ] && [[ "$out" == *"$says"* ]]; then echo "ok: $what"; else echo "FAIL: $what (exit $status): $out"; failed=1; fi
}

check "every file there" 0 "4 of 4 files" "$WORK/manifest"

mv "$WORK/central/$d/a-1.0.0.jar" "$WORK/later.jar"
check "a file not there yet" 1 "3 of 4 files are there with their sha1; 1 not there; 0 with" "$WORK/manifest" "$WORK/w"
mv "$WORK/later.jar" "$WORK/central/$d/a-1.0.0.jar"
rm "$WORK/central/$d/a-1.0.0.pom" # already fetched: the second run must not ask for it again
check "the second run asks only for what was missing" 0 "4 of 4 files" "$WORK/manifest" "$WORK/w"

printf 'a-1.0.0.pom' > "$WORK/central/$d/a-1.0.0.pom"
printf 'something else' > "$WORK/central/$d/a-1.0.0.jar"
check "a file with another sha1" 1 "ANOTHER sha1" "$WORK/manifest"

: > "$WORK/empty"
check "an empty manifest" 1 "empty" "$WORK/empty"
printf '%040d  dev/keliver/a/../../../x\n' 0 > "$WORK/dots"
check "a path that climbs out" 1 "a path with .." "$WORK/dots"
printf '%s' "$(cat "$WORK/manifest")" > "$WORK/cut"
check "a manifest whose last line does not end" 1 "cut short" "$WORK/cut"
echo "not a manifest" > "$WORK/text"
check "something else than a manifest" 1 "not lines of" "$WORK/text"

[ "$failed" = 0 ] || exit 1
echo "keliver-central-verify-selftest: ok"
