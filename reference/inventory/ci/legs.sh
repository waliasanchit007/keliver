#!/usr/bin/env bash
# Which legs of ios-host.yml run, and with T2 or not:
#
#   ci/legs.sh <event> <libraries input> [<base> [<head>]]     (GitHub's event name; the refs for a pull request)
#
# prints key=value lines for $GITHUB_OUTPUT:
#   matrix       the ios-host job's matrix: {"include": [{"libraries": ..., "skip": "yes"|"no"}, ...]}
#   central      run | skip (a pull request nothing of which this leg alone can catch) | none (not asked for)
#   central_why  the reason, for the run's summary
#   t2_central, t2_local   run | skip: M0's T2, two release-type builds, on each leg
#
# THE CENTRAL LEG (Maven Central's 0.4 line) tests the host that this checkout's scaffolder writes
# for a 0.4.1 app. The self-test, on every pull request, compares every file of that host with
# scripts/fixtures/host-0.4.1/*.sha256: a pull request that leaves those manifests alone and passes
# the self-test cannot have changed the host this leg would test. So on a pull request the leg runs
# only when the manifests changed (a line of the host itself, not of its tests), or when something
# else changed that only this leg runs: keliver-publish, the upgrade of an older app's publishing
# (keliver-new-publish-target.sh), M0's timing rows on the 0.4 host, the 0.4 line's app, the embedded app (W2),
# updates and reports (W5), crash rollback (WS6), key rotation (W8), the legacy-to-Compose
# comparison (it needs both legs), this harness, or a tools release being prepared.
# Nightly, on a push to main and by hand nothing is left out.
#
# Anything this script cannot find out means "run". Test: legs-test.sh.
set -uo pipefail

# Files only the central leg would test (see above), one extended regular expression per line.
CENTRAL_FILES='^scripts/(keliver-publish|keliver-store-path\.sh|keliver-new-publish-target\.sh)$
^scripts/templates/publish/
^scripts/templates/ios-host-embed/KeliverScreen\.swift$
^portal-relay/src/main/kotlin/(StaticIndex|KeliverPublish|PublishSignature|KeyRotation)\.kt$
^reference/inventory/app(-0\.5)?/
^reference/embed/ios/
^reference/inventory/ci/(compare|m0)/
^reference/inventory/ci/local-maven/route\.sh$
^reference/inventory/ci/w2/ios-
^reference/inventory/ci/w3/(ios-static|bridge-stub|static_https|tls|tools)
^reference/inventory/ci/w5/(ios-|reports|relay_reports)
^reference/inventory/ci/w8/(ios-|legacy)
^reference/inventory/ci/ws6/ios-
^reference/inventory/ci/(ios|legs|start-lines|launch-wait)\.sh$
^\.github/workflows/ios-host\.yml$
^build-support/portal-tools\.version$'

# T2 on the local-maven leg: what T2 checks is the host's Kotlin and cinterop (a release-type build
# compiles and links all of it), the versions the scaffolder picks for the line, the app shell and its Info.plist, the build
# configurations, the host's Gradle build, and the harness's timing scripts.
T2_FILES='^scripts/templates/ios-host[^/]*/(src/(timing|notiming|debuglink|nodebuglink|iosMain|commonMain|nativeInterop)/|iosApp/|Configuration/|iosApp\.xcodeproj/|build\.gradle|settings\.gradle|gradle\.properties)
^reference/inventory/ci/(m0/|ios\.sh$)
^scripts/templates/production-host/src/(debug/kotlin/DebugBundleLink\.kt$|main/kotlin/ReleaseIdentity\.kt$|line-)
^scripts/(keliver-new-ios-host|keliver-runtime-line)\.sh$
^\.github/workflows/ios-host\.yml$'

# T2 on the central leg: the same release-type builds of the 0.4 line, so only for the files of its
# host that a release-type build treats differently, or T2's own scripts.
T2_HOST_FILES='/src/(timing|notiming|debuglink|nodebuglink|commonMain|nativeInterop)/|^\./(iosApp|iosApp\.xcodeproj|Configuration)/|^\./(build\.gradle|settings\.gradle|gradle\.properties)$|/(HostConfig|ReleaseIdentity|KeliverLine|ConsoleLine)\.kt$'
T2_CENTRAL_FILES='^reference/inventory/ci/(m0/|ios\.sh$)
^\.github/workflows/ios-host\.yml$'

# host_files <manifest diff>: the host's own files that a `git diff -U0` of the manifests names. The
# host's tests run in the self-test and never on a simulator; EMBED.md and .gitignore are not built.
host_files(){
  sed -nE 's/^[+-][0-9a-f]{64}  (.*)$/\1/p' "$1" | grep -vE '/src/(iosTest|jvmTest)/|^\./(EMBED\.md|\.gitignore)$' | LC_ALL=C sort -u
}

# central_why <changed files> <manifest diff>: why the central leg must run; nothing if it need not.
central_why(){
  local hit
  hit="$(host_files "$2" | head -1)"
  if [ -n "$hit" ]; then echo "the 0.4 line's host changed (${hit##*/})"; return; fi
  hit="$(grep -E -f <(printf '%s\n' "$CENTRAL_FILES") "$1" | head -1)"
  if [ -n "$hit" ]; then echo "$hit changed, which only this leg tests"; fi
}

t2_local(){ if grep -qE -f <(printf '%s\n' "$T2_FILES") "$1"; then echo run; else echo skip; fi; }
t2_central(){ # <changed files> <manifest diff>
  if grep -qE -f <(printf '%s\n' "$T2_CENTRAL_FILES") "$1"; then echo run; return; fi
  # shellcheck disable=SC2143  # grep -q could end first, and pipefail read the SIGPIPE as no match
  if [ -n "$(host_files "$2" | grep -E "$T2_HOST_FILES")" ]; then echo run; else echo skip; fi
}

leg(){ printf '{"libraries":"%s","skip":"%s"}' "$1" "$2"; }

legs(){ # <event> <libraries input> [<base> [<head>]]
  local event="$1" input="$2" base="${3:-}" head="${4:-HEAD}" central=run why="$1 runs everything" t2c=run t2l=run d
  local MANIFESTS="scripts/fixtures/host-0.4.1/ios.sha256 scripts/fixtures/host-0.4.1/ios-embed.sha256"
  # The local-maven leg first: on one self-hosted runner its answer then comes first.
  local lm c both
  lm="$(leg local-maven no)"; c="$(leg central no)"; both="$lm,$c"
  case "$event" in
    pull_request)
      # GitHub checks out the merge of the pull request into its base: what the pull request changes
      # is that merge against its first parent. (The event's base can be older than that, and would
      # add what others merged since.)
      if git rev-parse -q --verify "$head^2" > /dev/null 2>&1; then base="$head^1"; fi
      d="$(mktemp -d "${TMPDIR:-/tmp}/legs.XXXXXX")" || return 1
      # shellcheck disable=SC2086  # two paths
      if [ -n "$base" ] && git diff --name-only --no-renames "$base" "$head" > "$d/files" 2> /dev/null && [ -s "$d/files" ] \
         && git diff --no-color --no-ext-diff -U0 --no-renames "$base" "$head" -- $MANIFESTS > "$d/manifests" 2> /dev/null; then
        sed 's/^/  /' "$d/files" >&2
        why="$(central_why "$d/files" "$d/manifests")"
        t2l="$(t2_local "$d/files")"; t2c="$(t2_central "$d/files" "$d/manifests")"
        if [ -z "$why" ]; then
          central=skip t2c=skip
          why="this pull request leaves the 0.4 line's host as it was (scripts/fixtures/host-0.4.1, which the self-test compares) and changes nothing else that only this leg tests; it runs nightly on main"
          both="$lm,$(leg central yes)"
        fi
      else
        why="what the pull request changes could not be read"
      fi
      rm -rf "$d" ;;
    schedule) ;;
    workflow_dispatch)
      case "$input" in
        both) ;;
        local-maven) both="$lm" central=none why="only local-maven was asked for" ;;
        *) both="$c" ;;
      esac ;;
    *) both="$c" ;;   # a push to main: the central leg, as before
  esac
  printf 'matrix={"include":[%s]}\ncentral=%s\ncentral_why=%s\nt2_central=%s\nt2_local=%s\n' "$both" "$central" "$why" "$t2c" "$t2l"
}

if [ "${BASH_SOURCE[0]}" = "$0" ]; then
  legs "${1:?usage: $0 <event> <libraries input> [<base> [<head>]]}" "${2:-}" "${3:-}" "${4:-HEAD}"
fi
