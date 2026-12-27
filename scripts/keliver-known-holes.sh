#!/usr/bin/env bash
# Are there known holes (osv.dev) in the third-party libraries this checkout resolves?
#
#   keliver-known-holes.sh              resolve with ./gradlew, then ask osv.dev
#   keliver-known-holes.sh --lists DIR  ask about lists already resolved into DIR
#   keliver-known-holes.sh --self-test  no Gradle, no network
#
# A hole in what ships (the hosts' release classpaths, the guest bundle's JS classpath, the relay,
# portal-mcp) fails; one in a build tool (the Android build classpath, the yarn locks) only warns.
# scripts/keliver-known-holes-accepted.txt lists accepted ones. Only public package names and
# versions are sent.
#
# Two limits. "What ships" means the 0.5 line: hosts built on the released 0.4 line pin other
# versions and are not covered. Native code (the fork's QuickJS) is looked up only under Zipline's
# Maven name.
#
# Exit codes: 0 pass, 1 a hole in what ships, 2 the lists could not be made, 3 osv.dev not reachable
# (the nightly job turns 3 into a warning and "NOT CHECKED").
#
# Needs JDK 17, an Android SDK (ANDROID_HOME) and python3. No Xcode: the iOS list is resolution only.
set -u

here="$(cd "$(dirname "$0")" && pwd)"
repo="$(dirname "$here")"

if [ "${1:-}" = "--self-test" ]; then
  exec python3 "$here/keliver-known-holes.py" --self-test
fi

tmp=""
trap '[ -n "$tmp" ] && rm -rf "$tmp"' EXIT

if [ "${1:-}" = "--lists" ]; then
  parts="${2:?--lists needs a directory}"
else
  [ $# -eq 0 ] || { echo "keliver-known-holes: unknown argument $1" >&2; exit 2; }
  tmp="$(mktemp -d)" || exit 2
  parts="$tmp"
  (cd "$repo" && ./gradlew --console=plain --no-configuration-cache \
    -I scripts/keliver-known-holes.init.gradle keliverKnownHolesDeps \
    -DkeliverKnownHoles.out="$parts") ||
    { echo "keliver-known-holes: NOT CHECKED, Gradle could not resolve the lists" >&2; exit 2; }
fi

# One file per list from the per-project parts. A list with no part is left missing, which fails.
for list in android-host ios-host guest-js relay mcp android-build; do
  found=""
  for part in "$parts/$list."*.part; do
    [ -f "$part" ] && found=yes
  done
  [ -n "$found" ] && cat "$parts/$list."*.part | sort -u > "$parts/$list.txt"
done

python3 "$here/keliver-known-holes.py" --lists "$parts" --repo "$repo" \
  --accepted "$here/keliver-known-holes-accepted.txt"
