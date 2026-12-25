# shellcheck shell=bash
# Sourced by ci/ios.sh: how long a launch of the host is watched before its screenshot, its
# console and its end. It was a fixed 30 s for every launch, about 30 launches on the
# local-maven leg and more than 45 on the central one, when most are done in 3 to 5 s.
# 30 s is still the limit; what ends the wait earlier is the console:
#
#   - the host said how the start ended, and then said nothing for LAUNCH_QUIET seconds. A
#     start ended when code loaded and its content is on the screen ("KeliverTiming: content",
#     which every host with timing marks prints in Debug), or when the load failed and
#     nothing was loaded after it (a fall-back to the cached bundle prints codeLoadSuccess);
#   - or a bundle on trial "proved healthy" (WS6: 10 s on show with no failure), and then
#     nothing more for 3 s.
#
# While a bundle is on trial ("is on trial: shown", and nothing since about it proving healthy,
# failing or going off show) no quiet ends the wait: ending the app then would count as a crash
# of that bundle, and a loaded Mac can print "proved healthy" late.
# LAUNCH_QUIET is 12 s because a lookup that gets no answer takes 10 s without a word. So a "never appeared" check reads the console no earlier than the last
# thing the host could still do. A console with neither line (an app that printed nothing, a
# start that loads no code at all) is watched for the whole 30 s, as before.
# Not used where a launch's settling is itself measured or tapped on: P3, W5's U1, M0.
# Test: launch-wait-test.sh.
LAUNCH_QUIET=12

# settled <console> <quiet seconds>: a console that has not grown for that long is a start's last word.
settled(){
  case "$(grep "KeliverHost: crash rollback: " "$1" | tail -1)" in *"is on trial: shown"*) return 1 ;; esac
  if [ "$2" -ge 3 ] && grep -qE "proved healthy on this install \([0-9]+ ms on show" "$1"; then return 0; fi
  [ "$2" -ge "$LAUNCH_QUIET" ] || return 1
  if grep -q "codeLoadSuccess" "$1"; then
    ! grep -q "KeliverTiming: " "$1" || grep -q "KeliverTiming: content " "$1"
  else
    grep -q "codeLoadFailed" "$1"
  fi
}

# wait_settled <label> <console> [<limit, 30>]: returns when the console has settled or the
# limit is up; how long it took goes to <evidence>/launch-waits.tsv.
wait_settled(){
  local label="$1" f="$2" limit="${3:-30}" t0=$SECONDS size="" now since=$SECONDS
  while [ $((SECONDS - t0)) -lt "$limit" ]; do
    now="$(wc -c < "$f" 2>/dev/null | tr -d ' ')"
    if [ "$now" != "$size" ]; then size="$now"; since=$SECONDS; fi
    settled "$f" $((SECONDS - since)) && break
    sleep 1
  done
  printf '%s\t%s\t%s\n' "$label" "$((SECONDS - t0))" "$limit" >> "${EV:-/tmp}/launch-waits.tsv"
}
