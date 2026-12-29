#!/usr/bin/env bash
# Copyright (C) 2026 Keliver contributors. Licensed under the Apache License, Version 2.0.
#
# keliver-central-manifest.sh <build/publish directory> <version> <manifest to write> [module list]
#
# The sha1 of every file in the bundle that vanniktech's plugin uploaded to the Central Portal
# (it writes one zip there and keeps it), each `.asc` included, the checksum files left out:
# what a person compares with the Portal's file list before pressing Publish. Fails, so that the
# deployment is dropped, unless there is exactly one bundle, every file in it is of <version>,
# every file is signed, and its modules are exactly those of the module list
# (keliver-published-modules.txt, through keliver-published-modules-check.sh).
set -euo pipefail
here="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"

dir="${1:?build/publish directory}"; version="${2:?version}"; out="${3:?manifest}"
refuse() { echo "central-manifest: $*" >&2; exit 1; }

shopt -s nullglob
bundles=("$dir"/*.zip)
[ "${#bundles[@]}" = 1 ] || refuse "expected one uploaded bundle in $dir, found ${#bundles[@]}."

work="$(mktemp -d)"
trap 'rm -rf "$work"' EXIT
unzip -q "${bundles[0]}" -d "$work/files"

(cd "$work/files" && find . -type f ! -name '*.md5' ! -name '*.sha1' ! -name '*.sha256' ! -name '*.sha512' \
  | sed 's|^\./||' | LC_ALL=C sort) > "$work/list"
[ -s "$work/list" ] || refuse "the bundle ${bundles[0]} is empty."

while IFS= read -r file; do
  [[ "$file" == */"$version"/* ]] || refuse "$file is not of version $version."
  [[ "$file" == *.asc ]] || [ -f "$work/files/$file.asc" ] || refuse "$file has no signature in the bundle."
done < "$work/list"
bash "$here/keliver-published-modules-check.sh" "$work/files" "$version" ${4:+"$4"} \
  || refuse "the bundle's modules are not the ones a release publishes."

mkdir -p "$(dirname "$out")"
(cd "$work/files" && while IFS= read -r file; do shasum -a 1 "$file"; done < "$work/list") > "$out"
echo "central-manifest: $(wc -l < "$out" | tr -d ' ') files of $version in $out"
