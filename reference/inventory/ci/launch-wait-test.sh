#!/usr/bin/env bash
# launch-wait.sh's own cases, on consoles written here: which console counts as settled after
# how many quiet seconds. No simulator, and no waiting: settled() is handed the quiet time.
set -uo pipefail
HERE="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd -P)"
# shellcheck source=launch-wait.sh
. "$HERE/launch-wait.sh"
D="$(mktemp -d "${TMPDIR:-/tmp}/launch-wait-test.XXXXXX")"; trap 'rm -rf "$D"' EXIT
n=0; failed=0
check(){ # <yes|no> <quiet seconds> <what>; the console on standard input
  local got=no
  cat > "$D/console"
  settled "$D/console" "$2" && got=yes
  n=$((n + 1))
  [ "$got" = "$1" ] || { echo "launch-wait: $3, quiet for $2 s: settled $got, expected $1"; failed=$((failed + 1)); }
}
start="KeliverHost: verifying manifests with portal-ed25519 0a1b2c3d…; updates next-launch"
loaded="KeliverHost: codeLoadSuccess modules=9 sequence=4 source=network"
failed_line="KeliverHost: codeLoadFailed: manifest signature for key portal-ed25519 did not verify"
content="KeliverTiming: content 123456789"
healthy="KeliverHost: crash rollback: sequence 4 proved healthy on this install (10000 ms on show, no failure)"
trial="KeliverHost: crash rollback: sequence 4 is on trial: shown; it proves healthy after 10000 ms on show with no failure"
off="KeliverHost: crash rollback: sequence 4 is off show before it proved healthy: ending the app now counts nothing"
counted="KeliverHost: crash rollback: sequence 4 failed on this install (its code threw): 1 of 2; at 2 it is set aside"
back="KeliverHost: crash rollback: sequence 5 is set aside; starting from sequence 4, the newest that proved healthy on this install (its kept manifest)"

check no 29 "an empty console" < /dev/null
check no 29 "a host that started and loaded nothing" <<<"$start"
check no 11 "loaded, content shown" <<<"$start
$loaded
$content"
check yes 12 "loaded, content shown" <<<"$start
$loaded
$content"
check no 29 "loaded, timing marks but no content yet" <<<"$start
KeliverTiming: open 1
$loaded
KeliverTiming: first-frame 2"
check yes 12 "loaded, by a host without timing marks" <<<"$start
$loaded"
check no 11 "a load that failed: a fall-back or a slow lookup may follow" <<<"$start
$failed_line"
check yes 12 "a load that failed, nothing after it" <<<"$start
$failed_line"
check no 29 "failed, then the cached bundle loaded, its content not on show yet" <<<"$start
KeliverTiming: open 1
$failed_line
$loaded"
check yes 12 "failed, then the cached bundle on show" <<<"$start
KeliverTiming: open 1
$failed_line
$loaded
$content"
check no 2 "proved healthy" <<<"$loaded
$content
$healthy"
check yes 3 "proved healthy" <<<"$loaded
$content
$healthy"
check no 3 "a start that only names an earlier healthy bundle" <<<"$back"
check no 29 "on trial, not healthy yet" <<<"$loaded
$trial
$content"
check no 2 "on trial, then healthy" <<<"$loaded
$content
$trial
$healthy"
check yes 3 "on trial, then healthy" <<<"$loaded
$content
$trial
$healthy"
check yes 12 "on trial, then off show" <<<"$loaded
$content
$trial
$off"
check yes 12 "on trial, then failed" <<<"$loaded
$content
$trial
$counted"
check no 29 "healthy, then an update on trial" <<<"$loaded
$content
$healthy
$loaded
$trial"

# relay_warm: `curl` answers one line of $D/answers per request (then repeats the last), and `sleep` adds its
# seconds to SECONDS instead of waiting. Unset first: bash's own SECONDS also counts the real ones.
unset SECONDS; SECONDS=0
curl(){ head -1 "$D/answers"; if [ "$(grep -c . "$D/answers")" -gt 1 ]; then sed 1d "$D/answers" > "$D/rest" && mv "$D/rest" "$D/answers"; fi; }
sleep(){ SECONDS=$((SECONDS + $1)); }
warm(){ # <status> <requests> <what> <answer>...
  local want="$1" requests="$2" what="$3" out status=0
  shift 3
  printf '%s\n' "$@" > "$D/answers"
  out="$(relay_warm http://relay/bundles/index.json 10)" || status=1
  n=$((n + 1))
  { [ "$status" = "$want" ] && grep -qF "($requests requests" <<<"$out"; } \
    || { echo "launch-wait: $what: status $status, expected $want after $requests requests: $out"; failed=$((failed + 1)); }
}
warm 0 2 "quick twice" "200 0.050"
warm 0 2 "a relay without an index" "404 0.020"
warm 0 4 "quick once, then slow: the count starts again" "200 0.100" "200 4.000" "200 0.100" "200 0.100"
warm 0 4 "no answer and a server error do not count" "000 60.000" "500 0.010" "200 0.200" "200 0.200"
warm 1 10 "never quick: the limit ends it" "200 4.000"
unset -f curl sleep

[ "$failed" = 0 ] && echo "launch-wait.sh: $n cases"
[ "$failed" = 0 ]
