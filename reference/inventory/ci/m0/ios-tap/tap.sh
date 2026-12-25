# Sourced by ci/ios.sh: the iOS tap driver, AddOne.swift (an XCTest UI test with no app of
# its own, which attaches to the running host by bundle id). Uses ios.sh's UDID, BID, WORK,
# EV and HERE. For ios.sh's P3 and ci/m0/ios-timing.sh's T3.
#   tap_build        builds it once ($EV/ios-tap-build.log); TAP_BUILT=1 when it built
#   tap_run L N [F]  in the running host, Add 1 N times on Espresso beans, each observed,
#                    and first that it opens with F on hand, if given; log $EV/L-tap.log,
#                    result bundle $EV/L-tap.xcresult. 0 only if the test case passed
#   tap_steps L      the steps L's log shows (F1 the item opened, F2… the taps)
#   tap_why L        L's first failure lines, for a FAIL
TAP_BUILT=""
tap_build(){
  xcodebuild build-for-testing -project "$HERE/m0/ios-tap/IosTap.xcodeproj" -scheme IosTap \
    -destination "id=$UDID" -derivedDataPath "$WORK/dd-tap" > "$EV/ios-tap-build.log" 2>&1 && TAP_BUILT=1
}
# tap_launch_failed LOG: 0 only if xcodebuild reports the SIMULATOR failing to launch AND no
# test case started (the runner never ran: nothing was tapped). A runner that crashed after a
# test case started can be relaunched by xcodebuild and fail with the same text after taps
# happened; that is a result, not a launch failure. Deliberately narrow: any other failure,
# including a test that ran and failed, is a result and is never retried.
tap_launch_failed(){
  grep -q 'Simulator device failed to launch' "$1" 2>/dev/null && ! grep -q "Test Case '.*' started" "$1" 2>/dev/null
}
# tap_retry_note LABEL LOG: a retry is never silent: the evidence (ios.results, retries.txt,
# the failed attempt's log kept beside the retry's) and the job summary say so.
tap_retry_note(){
  local label="$1" log="$2" msg
  msg="$label: retried once: simulator launch failure"
  echo "==> $msg"
  echo "RETRY $msg" >> "$EV/ios.results"
  echo "$msg" >> "$EV/retries.txt"
  cp "$log" "${log%.log}-attempt1.log" 2>/dev/null || true
  [ -z "${GITHUB_STEP_SUMMARY:-}" ] || echo "- ios.sh $msg (xcodebuild: \"Simulator device failed to launch\"; first attempt's log kept as ${log##*/}'s -attempt1 sibling in the evidence)" >> "$GITHUB_STEP_SUMMARY"
}
# tap_run L N [F]: one attempt (tap_run_once), plus ONE more only when the first failed
# because the simulator did not launch the runner.
tap_run(){
  local rc
  tap_run_once "$@"; rc=$?
  if [ "$rc" -ne 0 ] && tap_launch_failed "$EV/$1-tap.log"; then
    tap_retry_note "$1" "$EV/$1-tap.log"
    tap_run_once "$@"; rc=$?
  fi
  # AddOne's own second try of the first tap (it opens the item) is never silent either.
  if grep -q '^AddOne: RETRY' "$EV/$1-tap.log" 2>/dev/null; then
    echo "==> $1: the first tap was made twice (it opened nothing within 10 s)"
    echo "RETRY $1: the first tap was made twice" >> "$EV/ios.results"
    [ -z "${GITHUB_STEP_SUMMARY:-}" ] || echo "- ios.sh $1: the first tap was made twice (it opened nothing within 10 s)" >> "$GITHUB_STEP_SUMMARY"
  fi
  return "$rc"
}
tap_run_once(){
  local label="$1" count="$2" from="${3:-}" tpid t=0 stopped="" rc
  [ -n "$TAP_BUILT" ] || return 1
  rm -rf "$EV/$label-tap.xcresult"   # xcodebuild refuses an existing result bundle
  TEST_RUNNER_TAP_BUNDLE_ID="$BID" TEST_RUNNER_TAP_COUNT="$count" TEST_RUNNER_TAP_FROM="$from" \
    xcodebuild test-without-building -project "$HERE/m0/ios-tap/IosTap.xcodeproj" -scheme IosTap \
      -destination "id=$UDID" -derivedDataPath "$WORK/dd-tap" -only-testing:IosTapUITests/AddOne \
      -resultBundlePath "$EV/$label-tap.xcresult" > "$EV/$label-tap.log" 2>&1 &
  tpid=$!
  # No timeout(1) on macOS: a hung runner fails this row, not the job.
  while kill -0 "$tpid" 2>/dev/null && [ "$t" -lt 300 ]; do sleep 5; t=$((t + 5)); done
  if kill -0 "$tpid" 2>/dev/null; then
    kill "$tpid" 2>/dev/null; stopped=1
    while kill -0 "$tpid" 2>/dev/null && [ "$t" -lt 330 ]; do sleep 5; t=$((t + 5)); done
    kill -9 "$tpid" 2>/dev/null
  fi
  wait "$tpid"; rc=$?
  [ -z "$stopped" ] || echo "ios-tap: the tap driver was stopped after 300 s" >> "$EV/$label-tap.log"
  # The test, not just xcodebuild, must have passed.
  grep -q "Test Case '-\[IosTapUITests.AddOne testAddOne\]' passed" "$EV/$label-tap.log" || rc=1
  return "$rc"
}
# tap_dump L: the strings the running host's accessibility tree shows (DumpStrings in AddOne.swift),
# one IOSDUMP line each, into $EV/L.ax.tsv; log $EV/L-ax.log. 0 only if the test passed and wrote some.
tap_dump(){
  local rc
  tap_dump_once "$@"; rc=$?
  if [ "$rc" -ne 0 ] && tap_launch_failed "$EV/$1-ax.log"; then
    tap_retry_note "$1 (dump)" "$EV/$1-ax.log"
    tap_dump_once "$@"; rc=$?
  fi
  return "$rc"
}
tap_dump_once(){
  local label="$1" dpid t=0 rc
  [ -n "$TAP_BUILT" ] || return 1
  rm -rf "$EV/$label-ax.xcresult"
  TEST_RUNNER_TAP_BUNDLE_ID="$BID" \
    xcodebuild test-without-building -project "$HERE/m0/ios-tap/IosTap.xcodeproj" -scheme IosTap \
      -destination "id=$UDID" -derivedDataPath "$WORK/dd-tap" -only-testing:IosTapUITests/DumpStrings \
      -resultBundlePath "$EV/$label-ax.xcresult" > "$EV/$label-ax.log" 2>&1 &
  dpid=$!
  while kill -0 "$dpid" 2>/dev/null && [ "$t" -lt 120 ]; do sleep 3; t=$((t + 3)); done
  if kill -0 "$dpid" 2>/dev/null; then
    kill "$dpid" 2>/dev/null; echo "ios-tap: the dump was stopped after 120 s" >> "$EV/$label-ax.log"
  fi
  wait "$dpid"; rc=$?
  tr -d '\r' < "$EV/$label-ax.log" | sed -n 's/.*IOSDUMP	//p' > "$EV/$label.ax.tsv"
  grep -q "Test Case '-\[IosTapUITests.DumpStrings testDumpStrings\]' passed" "$EV/$label-ax.log" || rc=1
  [ -s "$EV/$label.ax.tsv" ] || rc=1
  return "$rc"
}
# tap_browse L: NF5 B2 S10's BrowseItems (AddOne.swift), in the running host whose bundle prepares the item screen as a kind
# (ci/nf5/ios-kind.sh): two items, a back after each, texts only. Log $EV/L-browse.log, which ci/nf5/browse_log.py reads. 0 only if
# the test case passed; one retry only when the simulator did not launch the runner (as tap_run).
tap_browse(){
  local rc
  tap_browse_once "$@"; rc=$?
  if [ "$rc" -ne 0 ] && tap_launch_failed "$EV/$1-browse.log"; then
    tap_retry_note "$1 (browse)" "$EV/$1-browse.log"
    tap_browse_once "$@"; rc=$?
  fi
  return "$rc"
}
tap_browse_once(){
  local label="$1" bpid t=0 stopped="" rc
  [ -n "$TAP_BUILT" ] || return 1
  rm -rf "$EV/$label-browse.xcresult"
  TEST_RUNNER_TAP_BUNDLE_ID="$BID" \
    xcodebuild test-without-building -project "$HERE/m0/ios-tap/IosTap.xcodeproj" -scheme IosTap \
      -destination "id=$UDID" -derivedDataPath "$WORK/dd-tap" -only-testing:IosTapUITests/BrowseItems \
      -resultBundlePath "$EV/$label-browse.xcresult" > "$EV/$label-browse.log" 2>&1 &
  bpid=$!
  while kill -0 "$bpid" 2>/dev/null && [ "$t" -lt 300 ]; do sleep 5; t=$((t + 5)); done
  if kill -0 "$bpid" 2>/dev/null; then
    kill "$bpid" 2>/dev/null; stopped=1
    while kill -0 "$bpid" 2>/dev/null && [ "$t" -lt 330 ]; do sleep 5; t=$((t + 5)); done
    kill -9 "$bpid" 2>/dev/null
  fi
  wait "$bpid"; rc=$?
  [ -z "$stopped" ] || echo "ios-tap: the browse driver was stopped after 300 s" >> "$EV/$label-browse.log"
  grep -q "Test Case '-\[IosTapUITests.BrowseItems testBrowseItems\]' passed" "$EV/$label-browse.log" || rc=1
  return "$rc"
}
# tap_swipe L: the guest's back swipe (BackSwipe in AddOne.swift), in the running host with the item screen open. Log $EV/L-swipe.log.
# 0 only if the test case passed; one retry only when the simulator did not launch the runner (as tap_run).
tap_swipe(){
  local rc
  tap_swipe_once "$@"; rc=$?
  if [ "$rc" -ne 0 ] && tap_launch_failed "$EV/$1-swipe.log"; then
    tap_retry_note "$1 (swipe)" "$EV/$1-swipe.log"
    tap_swipe_once "$@"; rc=$?
  fi
  return "$rc"
}
tap_swipe_once(){
  local label="$1" spid t=0 rc
  [ -n "$TAP_BUILT" ] || return 1
  rm -rf "$EV/$label-swipe.xcresult"
  TEST_RUNNER_TAP_BUNDLE_ID="$BID" \
    xcodebuild test-without-building -project "$HERE/m0/ios-tap/IosTap.xcodeproj" -scheme IosTap \
      -destination "id=$UDID" -derivedDataPath "$WORK/dd-tap" -only-testing:IosTapUITests/BackSwipe \
      -resultBundlePath "$EV/$label-swipe.xcresult" > "$EV/$label-swipe.log" 2>&1 &
  spid=$!
  while kill -0 "$spid" 2>/dev/null && [ "$t" -lt 180 ]; do sleep 3; t=$((t + 3)); done
  if kill -0 "$spid" 2>/dev/null; then
    kill "$spid" 2>/dev/null; echo "ios-tap: the swipe was stopped after 180 s" >> "$EV/$label-swipe.log"
  fi
  wait "$spid"; rc=$?
  grep -q "Test Case '-\[IosTapUITests.BackSwipe testBackSwipe\]' passed" "$EV/$label-swipe.log" || rc=1
  return "$rc"
}
tap_steps(){ grep -c 'AddOne: F[0-9]* ' "$EV/$1-tap.log"; }
tap_why(){ grep -E 'error: |AddOne: |ios-tap: ' "$EV/$1-tap.log" | head -3 | cut -c1-200 | tr '\n' ' '; }
