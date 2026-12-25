#!/usr/bin/env bash
# legs.sh's own cases: which pull requests run the central leg and T2. First the rules, on lists of
# files and manifest diffs written here; then the whole script in a throwaway git repository. Last, a
# mistake that `bash -n` cannot see: a harness function called with no space before its argument.
set -uo pipefail
HERE="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd -P)"
# shellcheck source=legs.sh
. "$HERE/legs.sh"
D="$(mktemp -d "${TMPDIR:-/tmp}/legs-test.XXXXXX")"; trap 'rm -rf "$D"' EXIT
n=0; failed=0
is(){ # <what> <got> <expected>
  n=$((n + 1)); [ "$2" = "$3" ] || { echo "legs: $1: got '$2', expected '$3'"; failed=$((failed + 1)); }
}
H=0000000000000000000000000000000000000000000000000000000000000000
P=com/example/demo/host
rule(){ # <what> <changed files> <host files in the manifests' diff> <central> <T2 central> <T2 local>
  local f w=skip
  for f in $2; do echo "$f"; done > "$D/files"
  { echo "--- a/scripts/fixtures/host-0.4.1/ios.sha256"; echo "+++ b/scripts/fixtures/host-0.4.1/ios.sha256"
    for f in $3; do printf -- '-%s  %s\n+%s  %s\n' "$H" "$f" "$H" "$f"; done; } > "$D/manifests"
  [ -n "$(central_why "$D/files" "$D/manifests")" ] && w=run
  is "$1" "$w $(t2_central "$D/files" "$D/manifests") $(t2_local "$D/files")" "$4 $5 $6"
}
T=scripts/templates/ios-host/src
rule "the host's shared Kotlin" "$T/iosMain/kotlin/Origins.kt" "./src/iosMain/kotlin/$P/Origins.kt" run skip run
rule "its release checks" "$T/iosMain/kotlin/HostConfig.kt" "./src/iosMain/kotlin/$P/HostConfig.kt" run run run
rule "its common Kotlin" "$T/commonMain/kotlin/StartPolicy.kt" "./src/commonMain/kotlin/$P/StartPolicy.kt" run run run
rule "its cinterop" "$T/nativeInterop/cinterop/sqlite3.def" "./src/nativeInterop/cinterop/sqlite3.def" run run run
rule "its timing" "$T/timing/kotlin/KeliverTiming.kt" "./src/timing/kotlin/$P/KeliverTiming.kt" run run run
rule "its Gradle build" "scripts/templates/ios-host/build.gradle" "./build.gradle" run run run
rule "its Info.plist" "scripts/templates/ios-host/iosApp/Info.plist" "./iosApp/Info.plist" run run run
rule "a simulator test only" "$T/iosTest/kotlin/StartGateTest.kt" "./src/iosTest/kotlin/$P/StartGateTest.kt" skip skip skip
rule "a unit test only" "$T/jvmTest/kotlin/StartPolicyTest.kt" "./src/jvmTest/kotlin/$P/StartPolicyTest.kt" skip skip skip
rule "the embedding guide" "scripts/templates/ios-host-embed/EMBED.md" "./EMBED.md" skip skip skip
rule "the 0.5 line's host only" "scripts/templates/production-host/src/line-0.5/kotlin/KeliverLine.kt" "" skip skip run
rule "the scaffolder, the 0.4 output the same" "scripts/keliver-new-ios-host.sh" "" skip skip run
rule "the line's versions, the 0.4 output the same" "scripts/keliver-runtime-line.sh" "" skip skip run
rule "the relay's editor side" "portal-relay/src/main/kotlin/PortalServer.kt" "" skip skip skip
rule "keliver-publish" "scripts/keliver-publish" "" run skip skip
rule "the upgrade of an older app's publishing" "scripts/keliver-new-publish-target.sh" "" run skip skip
rule "the bundle index" "portal-relay/src/main/kotlin/StaticIndex.kt" "" run skip skip
rule "the reference app" "reference/inventory/app/build.gradle" "" run skip skip
rule "its port" "reference/inventory/app-0.5/src/jsMain/kotlin/screens/item.kt" "" run skip skip
rule "crash rollback's rows" "reference/inventory/ci/ws6/ios-crash.sh" "" run skip skip
rule "crash rollback's rows, Android" "reference/inventory/ci/ws6/android-crash.sh" "" skip skip skip
rule "the timing scripts" "reference/inventory/ci/m0/ios-timing.sh" "" run run run
rule "the runner's reset" "reference/inventory/ci/selfhosted/reset.sh" "" skip skip skip
rule "this workflow" ".github/workflows/ios-host.yml" "" run run run
rule "a tools release" "build-support/portal-tools.version" "" run skip skip
rule "a new host file" "$T/iosMain/kotlin/New.kt $T/iosTest/kotlin/NewTest.kt" "./src/iosMain/kotlin/$P/New.kt ./src/iosTest/kotlin/$P/NewTest.kt" run skip run

# The whole script. A pull request is a merge commit, as GitHub checks it out.
git_(){ git -C "$D/repo" -c user.name=t -c user.email=t@invalid -c commit.gpgsign=false "$@" > /dev/null 2>&1; }
M=scripts/fixtures/host-0.4.1/ios.sha256
write(){ mkdir -p "$(dirname "$D/repo/$1")"; printf '%s\n' "$2" >> "$D/repo/$1"; git_ add -A; git_ commit -m "$1"; }
ask(){ ( cd "$D/repo" && bash "$HERE/legs.sh" "$@" 2> /dev/null ); }
key(){ sed -n "s/^$1=//p" <<<"$2"; }
BOTH='{"include":[{"libraries":"local-maven","skip":"no"},{"libraries":"central","skip":"no"}]}'
NO_CENTRAL='{"include":[{"libraries":"local-maven","skip":"no"},{"libraries":"central","skip":"yes"}]}'
mkdir -p "$D/repo" && git_ init -b main
write "$M" "$H  ./src/iosMain/kotlin/$P/Origins.kt"
base="$(git -C "$D/repo" rev-parse HEAD)"
git_ switch -c change; write "$T/iosTest/kotlin/StartGateTest.kt" test
git_ switch main; write "$M" "$H  ./src/iosMain/kotlin/$P/Other.kt"   # another pull request, merged meanwhile
git_ merge --no-ff -m merged change
out="$(ask pull_request "" "$base" HEAD)"
is "a pull request, the leg skipped" "$(key matrix "$out")" "$NO_CENTRAL"
is "  central" "$(key central "$out")" skip
is "  T2" "$(key t2_central "$out") $(key t2_local "$out")" "skip skip"
git_ switch -c host; write "$M" "$H  ./src/iosMain/kotlin/$P/New.kt"
out="$(ask pull_request "" "HEAD^1" HEAD)"
is "a pull request on the 0.4 host" "$(key matrix "$out")" "$BOTH"
is "  why" "$(key central_why "$out")" "the 0.4 line's host changed (New.kt)"
out="$(ask pull_request "" no-such-commit HEAD)"
is "a base that cannot be read runs everything" "$(key matrix "$out") $(key t2_central "$out") $(key t2_local "$out")" "$BOTH run run"
out="$(ask schedule "")"
is "the nightly run" "$(key matrix "$out") $(key central "$out") $(key t2_local "$out")" "$BOTH run run"
out="$(ask push "")"
is "a push to main" "$(key matrix "$out") $(key t2_central "$out")" '{"include":[{"libraries":"central","skip":"no"}]} run'
out="$(ask workflow_dispatch local-maven)"
is "by hand, local-maven" "$(key matrix "$out") $(key central "$out")" '{"include":[{"libraries":"local-maven","skip":"no"}]} none'
out="$(ask workflow_dispatch central)"
is "by hand, central" "$(key matrix "$out")" '{"include":[{"libraries":"central","skip":"no"}]}'
out="$(ask workflow_dispatch both)"
is "by hand, both" "$(key matrix "$out")" "$BOTH"

# ocr"$EV/x.png", with no space, is a program at that path, which does not exist: the text file stays
# empty and the check that reads it fails (2026-12-25, five places in w5/ios-update.sh).
NAMES='ocr|ok|bad|skip|fold|drive|shot|reads|launch|settled|wait_settled|anr_dump'
glued(){ grep -rnE --include='*.sh' "^([^#\"']*[[:space:];(&|])?($NAMES)[\"'][\$/A-Za-z]" "$1"; }
mkdir -p "$D/glued"; q='"'
printf '%s\n' "  ocr${q}\$EV/U1.png${q} > x" "if a && ocr${q}\$EV/U1.png${q}; then" "bad${q}U1: no${q}" > "$D/glued/a.sh"
is "a call without its space is found" "$(glued "$D/glued" | wc -l | tr -d ' ')" 3
printf '%s\n' "  ocr ${q}\$EV/U1.png${q} > x" "# ocr${q}\$EV/U1.png${q}" "echo ${q}not ok${q}" "x=${q}ok${q}" > "$D/glued/a.sh"
is "the right form, a comment and a text are not" "$(glued "$D/glued")" ""
is "no script calls a harness function without a space" "$(glued "$HERE")" ""

[ "$failed" = 0 ] && echo "legs.sh: $n cases"
[ "$failed" = 0 ]
