#!/usr/bin/env bash
# Copyright (C) 2026 Keliver contributors. Licensed under the Apache License, Version 2.0.
#
# keliver-published-modules-check.sh <directory> <version> [list]
#
# Compares the modules of <version> in <directory>, laid out as a Maven repository (what
# publishToMavenLocal staged, or an unpacked Central bundle), with the checked-in list of what a
# release publishes: scripts/keliver-published-modules.txt, one `group:artifact` a line, platform
# variants and plugin markers included. Fails on a module that is missing, one that is not in the
# list, and one without its .pom.
#
# After a deliberate change (a new published module or target), edit the list by the lines this
# prints; the release gate's `stage` part and the upload both read it.
set -euo pipefail

dir="${1:?directory}"; version="${2:?version}"
list="${3:-$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)/keliver-published-modules.txt}"
refuse() { echo "published-modules: $*" >&2; exit 1; }
[ -d "$dir" ] || refuse "no directory $dir."
[ -f "$list" ] || refuse "no list $list."

work="$(mktemp -d)"
trap 'rm -rf "$work"' EXIT

sed -E 's/#.*//; s/[[:space:]]+$//; /^$/d' "$list" | LC_ALL=C sort > "$work/expected"
[ -s "$work/expected" ] || refuse "$list names no module."
twice="$(uniq -d "$work/expected")"
[ -z "$twice" ] || refuse "$list names a module twice: $twice"

# <group as directories>/<artifact>/<version>/<file>  ->  group:artifact, and `pom` for its .pom
(cd "$dir" && find . -type f) | awk -F/ -v v="$version" '
  NF >= 5 && $(NF - 1) == v {
    group = $2
    for (i = 3; i <= NF - 3; i++) group = group "." $i
    module = group ":" $(NF - 2)
    seen[module] = 1
    if ($NF == $(NF - 2) "-" v ".pom") pom[module] = 1
  }
  END { for (m in seen) print m, (m in pom ? "pom" : "none") }' | LC_ALL=C sort > "$work/found"

failed=0
awk '{ print $1 }' "$work/found" | LC_ALL=C sort > "$work/actual"
LC_ALL=C comm -23 "$work/expected" "$work/actual" > "$work/missing"
LC_ALL=C comm -13 "$work/expected" "$work/actual" > "$work/extra"
awk '$2 == "none" { print $1 }' "$work/found" > "$work/pomless"
if [ -s "$work/missing" ]; then
  failed=1; echo "published-modules: in the list, NOT in $dir at $version:" >&2; sed 's/^/  /' "$work/missing" >&2
fi
if [ -s "$work/extra" ]; then
  failed=1; echo "published-modules: in $dir at $version, NOT in the list:" >&2; sed 's/^/  /' "$work/extra" >&2
fi
if [ -s "$work/pomless" ]; then
  failed=1; echo "published-modules: without a .pom in $dir at $version:" >&2; sed 's/^/  /' "$work/pomless" >&2
fi
[ "$failed" = 0 ] || refuse "$dir does not hold exactly the modules of $list."
echo "published-modules: the $(wc -l < "$work/actual" | tr -d ' ') modules of $version are exactly the list's"
