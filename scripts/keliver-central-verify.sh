#!/usr/bin/env bash
# Copyright (C) 2026 Keliver contributors. Licensed under the Apache License, Version 2.0.
#
# keliver-central-verify.sh <SHA1SUMS manifest> [work directory]
#
# After Publish was pressed: every file of the upload's sha1 manifest (keliver-central-manifest.sh,
# the publishing run's artifact) is on Maven Central with that sha1. Downloads the files themselves,
# a few at a time, and hashes them here; Central's own .sha1 files are not asked.
#
# Central shows a release bit by bit (minutes, sometimes an hour): a run that finds files missing
# says how many and exits 1. Run it again with the same work directory (it is printed), and only
# what is not there yet is asked for. A file with ANOTHER sha1 is never a matter of waiting.
#
# KELIVER_CENTRAL_URL  another repository (the self-test's file:// one)
set -euo pipefail

manifest="${1:?the SHA1SUMS manifest of the upload}"
base="${KELIVER_CENTRAL_URL:-https://repo1.maven.org/maven2}"
refuse() { echo "central-verify: $*" >&2; exit 1; }
[ -s "$manifest" ] || refuse "no manifest $manifest, or an empty one."
[ -z "$(tail -c 1 "$manifest")" ] || refuse "$manifest is cut short: its last line does not end."
bad="$(grep -vE '^[0-9a-f]{40}  dev/keliver/[A-Za-z0-9._+/-]+$' "$manifest" || true)"
[ -z "$bad" ] || refuse "not lines of a dev.keliver sha1 manifest: $(head -3 <<< "$bad")"
if grep -F '/../' "$manifest" > /dev/null; then refuse "a path with .. in $manifest."; fi

work="${2:-$(mktemp -d "${TMPDIR:-/tmp}/keliver-central-verify-XXXXXX")}"
mkdir -p "$work/files"
work="$(cd "$work" && pwd)"
total="$(wc -l < "$manifest" | tr -d ' ')"
echo "central-verify: $total files, from $base, into $work"

# What is not here yet, as a curl configuration. A half-written file never gets its final name:
# each download goes to <name>.part.
: > "$work/curl.config"
while read -r _ path; do
  [ -f "$work/files/$path" ] && continue
  mkdir -p "$(dirname "$work/files/$path")"
  rm -f "$work/files/$path.part"
  printf 'url = "%s/%s"\noutput = "%s/files/%s.part"\n' "$base" "$path" "$work" "$path" >> "$work/curl.config"
done < "$manifest"
if [ -s "$work/curl.config" ]; then
  # A missing file is counted below; curl's own status says no more than that.
  curl --silent --show-error --fail --location --retry 3 --retry-delay 5 --connect-timeout 20 --max-time 300 \
    --parallel --parallel-max 4 --remove-on-error --config "$work/curl.config" 2> "$work/curl.log" || true
fi

missing=0; wrong=0; right=0
: > "$work/missing.txt"; : > "$work/wrong.txt"
while read -r sha path; do
  file="$work/files/$path"
  if [ -f "$file.part" ]; then mv "$file.part" "$file"; fi
  if [ ! -f "$file" ]; then
    missing=$((missing + 1)); echo "$path" >> "$work/missing.txt"
  elif [ "$(shasum -a 1 < "$file" | awk '{ print $1 }')" = "$sha" ]; then
    right=$((right + 1))
  else
    wrong=$((wrong + 1)); echo "$path" >> "$work/wrong.txt"
    rm -f "$file" # asked for again by the next run
  fi
done < "$manifest"

echo "central-verify: $right of $total files are there with their sha1; $missing not there; $wrong with another sha1"
if [ "$wrong" != 0 ]; then
  echo "central-verify: ANOTHER sha1 than the uploaded file (all in $work/wrong.txt):" >&2
  head -20 "$work/wrong.txt" >&2
fi
if [ "$missing" != 0 ]; then
  echo "central-verify: not there yet (all in $work/missing.txt, curl's messages in $work/curl.log):" >&2
  head -20 "$work/missing.txt" >&2
  if grep -q '429' "$work/curl.log" 2> /dev/null; then
    echo "central-verify: Maven Central answered 429, too many requests: wait some minutes before the next run." >&2
  fi
  echo "central-verify: run again later: $0 $manifest $work" >&2
fi
[ "$right" = "$total" ] || exit 1
echo "central-verify: ok"
