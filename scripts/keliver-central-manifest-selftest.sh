#!/usr/bin/env bash
# Copyright (C) 2026 Keliver contributors. Licensed under the Apache License, Version 2.0.
#
# keliver-central-manifest.sh on small made-up bundles.
set -euo pipefail

MANIFEST="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)/keliver-central-manifest.sh"
WORK="$(mktemp -d)"
trap 'rm -rf "$WORK"' EXIT

# bundle <name> <path>...   a zip with those files in publish-<name>/
bundle() {
  local name="$1" p; shift
  rm -rf "$WORK/src"; mkdir -p "$WORK/src" "$WORK/publish-$name"
  for p in "$@"; do mkdir -p "$WORK/src/$(dirname "$p")"; printf '%s' "$p" > "$WORK/src/$p"; done
  (cd "$WORK/src" && zip -qr "$WORK/publish-$name/bundle.zip" .)
}

failed=0
expect_refusal() {
  local what="$1" says="$2" out
  if out="$(bash "$MANIFEST" "$WORK/publish-$3" 1.0.0 "$WORK/m-$3" "${4:-$WORK/list}" 2>&1)"; then
    echo "FAIL: $what: passed"; failed=1
  elif [[ "$out" != *"$says"* ]]; then
    echo "FAIL: $what: $out"; failed=1
  else
    echo "ok: $what"
  fi
}

d=dev/keliver/a/1.0.0
pom=$d/a-1.0.0.pom
marker=dev/keliver/x/dev.keliver.x.gradle.plugin/1.0.0/dev.keliver.x.gradle.plugin-1.0.0.pom
printf '# a comment\ndev.keliver:a\n' > "$WORK/list"
printf 'dev.keliver:a\ndev.keliver.x:dev.keliver.x.gradle.plugin  # a plugin marker\n' > "$WORK/list-two"
printf 'dev.keliver:a\ndev.keliver:a\n' > "$WORK/list-twice"
bundle good $d/a.jar $d/a.jar.asc $d/a.jar.sha1 $d/a.jar.md5 $pom $pom.asc
if bash "$MANIFEST" "$WORK/publish-good" 1.0.0 "$WORK/m" "$WORK/list" > /dev/null \
  && [ "$(awk '{print $2}' "$WORK/m")" = "$pom"$'\n'"$pom.asc"$'\n'"$d/a.jar"$'\n'"$d/a.jar.asc" ] \
  && [ "$(awk 'NR == 3 {print $1}' "$WORK/m")" = "$(printf '%s' $d/a.jar | shasum -a 1 | awk '{print $1}')" ]; then
  echo "ok: every file and signature, no checksum files"
else
  echo "FAIL: the good bundle"; failed=1
fi

bundle unsigned $d/a.jar
expect_refusal "an unsigned file" "no signature" unsigned
bundle other dev/keliver/a/0.9.0/a.jar dev/keliver/a/0.9.0/a.jar.asc
expect_refusal "another version" "not of version" other
mkdir -p "$WORK/publish-none"
expect_refusal "no bundle" "found 0" none
bundle two $d/a.jar $d/a.jar.asc
cp "$WORK/publish-two/bundle.zip" "$WORK/publish-two/second.zip"
expect_refusal "two bundles" "found 2" two

# The module list.
bundle marker $pom $pom.asc $marker $marker.asc
if out="$(bash "$MANIFEST" "$WORK/publish-marker" 1.0.0 "$WORK/m2" "$WORK/list-two" 2>&1)"; then
  echo "ok: a library and a plugin marker, both in the list"
else
  echo "FAIL: a library and a plugin marker: $out"; failed=1
fi
expect_refusal "a module that is not in the list" "NOT in the list" marker
expect_refusal "a module of the list that is missing" "in the list, NOT in" good "$WORK/list-two"
bundle pomless $d/a.jar $d/a.jar.asc
expect_refusal "a module without its pom" "without a .pom" pomless
expect_refusal "a list that names a module twice" "twice" good "$WORK/list-twice"
expect_refusal "no list" "no list" good "$WORK/none"

# The checked-in list itself: sorted, `group:artifact`, nothing twice.
real="$(dirname "$MANIFEST")/keliver-published-modules.txt"
sed -E '/^#/d; /^$/d' "$real" > "$WORK/real"
if LC_ALL=C sort -c -u "$WORK/real" 2>/dev/null && ! grep -vE '^dev\.keliver[a-z.-]*:[a-z0-9.-]+$' "$WORK/real"; then
  echo "ok: the checked-in list ($(wc -l < "$WORK/real" | tr -d ' ') modules) is sorted and well formed"
else
  echo "FAIL: $real is not sorted, names a module twice or has a malformed line"; failed=1
fi

[ "$failed" = 0 ] || exit 1
echo "keliver-central-manifest-selftest: ok"
