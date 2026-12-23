#!/usr/bin/env bash
# keliver-seed-ro-dep-cache.sh <gradle user home> <destination>
#
# Makes a Gradle read-only dependency cache (GRADLE_RO_DEP_CACHE=<destination>) from a Gradle user
# home's downloaded modules, for builds that start with an empty home of their own: the TestKit
# builds of :keliver-gradle-plugin:test, which otherwise download the Kotlin, Compose and Android
# plugins again and meet Maven Central's 429 on shared CI addresses.
#
# Run it with no Gradle build writing to that home. Downloaded files are hard linked (copied across
# file systems); the metadata index is copied; lock files and gc.properties are left out, as Gradle
# requires. The dev.keliver group is left out, so what a test resolves under it comes from the
# repository the test names, never from an earlier download. (The dev.keliver.zipline fork is a
# different group and stays.)
set -euo pipefail

home="${1:?gradle user home}"
dest="${2:?destination}"
src="$home/caches/modules-2"

[ -e "$dest/modules-2" ] && { echo "keliver-seed-ro-dep-cache: $dest/modules-2 already exists" >&2; exit 1; }
mkdir -p "$dest/modules-2"
if [ ! -d "$src" ]; then
  echo "::warning::keliver-seed-ro-dep-cache: no $src; the cache is empty, the nested builds will download everything"
  exit 0
fi

for dir in "$src"/*/; do
  dir="${dir%/}"
  name="${dir##*/}"
  case "$name" in
    files-*)
      cp -Rl "$dir" "$dest/modules-2/$name" 2>/dev/null || {
        rm -rf "${dest:?}/modules-2/$name"
        cp -R "$dir" "$dest/modules-2/$name"
      }
      ;;
    metadata-*) cp -R "$dir" "$dest/modules-2/$name" ;;
  esac
done

find "$dest/modules-2" -type f \( -name '*.lock' -o -name gc.properties \) -delete
find "$dest/modules-2" -type d -name dev.keliver -prune -exec rm -rf {} +

echo "keliver-seed-ro-dep-cache: $(find "$dest/modules-2" -path '*/files-*' -type f | wc -l | tr -d ' ') files in $dest"
