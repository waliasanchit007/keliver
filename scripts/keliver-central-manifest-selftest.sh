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
  if out="$(bash "$MANIFEST" "$WORK/publish-$3" 1.0.0 "$WORK/m-$3" 2>&1)"; then
    echo "FAIL: $what: passed"; failed=1
  elif [[ "$out" != *"$says"* ]]; then
    echo "FAIL: $what: $out"; failed=1
  else
    echo "ok: $what"
  fi
}

d=dev/keliver/a/1.0.0
bundle good $d/a.jar $d/a.jar.asc $d/a.jar.sha1 $d/a.jar.md5
if bash "$MANIFEST" "$WORK/publish-good" 1.0.0 "$WORK/m" > /dev/null \
  && [ "$(awk '{print $2}' "$WORK/m")" = "$d/a.jar"$'\n'"$d/a.jar.asc" ] \
  && [ "$(head -1 "$WORK/m" | awk '{print $1}')" = "$(printf '%s' $d/a.jar | shasum -a 1 | awk '{print $1}')" ]; then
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

[ "$failed" = 0 ] || exit 1
echo "keliver-central-manifest-selftest: ok"
