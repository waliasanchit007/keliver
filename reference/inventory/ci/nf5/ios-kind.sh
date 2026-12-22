# shellcheck shell=bash
# NF5 B2 S10: the item screen as a PREPARED KIND, on the local-maven route's iOS host (sourced by ci/ios.sh in the local-maven
# branch as the LAST row of the leg, after M0, only when KELIVER_NF5_KIND=1: ios-host.yml's `nf5_kind` input; never on pull
# requests or the nightly run until a maintainer has run it on a simulator: its author could not). The guest has the kind off as
# shipped (app-0.5/src/jsMain/kotlin/device/Main.kt, NF5_PREPARE_ITEM_KIND); this row switches it on for ONE bundle in its own work
# copy, publishes it as the next version, loads it in the host and drives BrowseItems (m0/ios-tap/AddOne.swift) with tap_browse:
#   K0 the list shows the prepared-kind line     K1 Espresso beans opens with its own data     K2 Add 1
#   K3 back: parked 1, disposed 0, leaked 0      K4 Oat milk opens with its own data only      K5 back: parked 2, disposed 0, leaked 0
# Texts and counts, never wall time: browse_log.py parses the driver's lines (browse_log_test.py runs without a simulator). The
# row cannot see that the host's widgets stayed the same ones (I4b: XCUITest has no widget identity, and the host logs no
# creation count): see "S10 status" in docs/nf5-b2/DESIGN.md.
#
# WHY LAST, AND WHAT THAT TAKES. The row changes three things a later row could meet: the app's Main.kt (the flag), the relay's
# store (a bundle with preparation on) and the simulator (a stored rollback floor, the host's own data). So nothing runs after it:
#   - Main.kt is restored by `nf5_restore` at the row's end AND from the EXIT trap (a killed or failed leg too).
#   - The bundle is published to this run's disposable relay store only, to no site any row serves.
#   - W3 and M0 left the Debug host pointing at W3's static site, with a floor of 9 in its data: the row installs the same Debug
#     build again over an uninstall (data and floor gone) and launches it with KELIVER_BUNDLE_SERVER (a Debug binary's launch
#     environment, which moves only where bundles come from; the key check and the floor still hold) at the relay, as W5's rows
#     do for theirs. Nothing is rebuilt, so HostConfig.kt (REPORT_URL cleared for M0's T2) is as M0 left it.
#
# Uses ios.sh's ok, bad, launch's pieces (UDID, BID, APPB), portal_up, portal_down, tap_browse (m0/ios-tap/tap.sh), APP, EV, HERE
# and RELAY_PORT.
echo "--- NF5 B2 S10: a prepared item screen (the kind row, last)"
NF5_MAIN="$APP/src/jsMain/kotlin/device/Main.kt"
NF5_OFF='^private const val NF5_PREPARE_ITEM_KIND = false$'
NF5_ON='private const val NF5_PREPARE_ITEM_KIND = true'
NF5_SAVED="$EV/Main.kt.before-nf5-kind"
nf5_restore() { [ -f "$NF5_SAVED" ] && cp "$NF5_SAVED" "$NF5_MAIN"; return 0; }
cp "$NF5_MAIN" "$NF5_SAVED"
# ios.sh's own cleanup still runs; the flag is put back first, so that a leg that dies here leaves the work copy as it was.
trap 'nf5_restore; cleanup' EXIT
if [ -z "$TAP_BUILT" ]; then
  bad "NF5-K0: the tap driver did not build (ios-tap-build.log), so the kind row cannot run"
elif grep -q "$NF5_OFF" "$NF5_MAIN"; then
  sed "s/$NF5_OFF/$NF5_ON/" "$NF5_SAVED" > "$NF5_MAIN"
  if grep -qx "$NF5_ON" "$NF5_MAIN" && portal_up "$APP" "$EV/relay-A-nf5-kind.log"; then
    ok "NF5-K0: the item kind's preparation is on, for one bundle"
    curl -s -m 900 -X POST "http://localhost:$RELAY_PORT/publish" > "$EV/publish-nf5-kind.log" 2>&1
    NF5_SEQ="$(grep -o 'publish OK: bundle v[0-9]*' "$EV/publish-nf5-kind.log" | head -1 | grep -o '[0-9]*$')"
    if [ -n "$NF5_SEQ" ]; then
      ok "NF5-K0: the kind's bundle published as v$NF5_SEQ"
      # A fresh install (no data, no floor), the same Debug build, launched against the relay. One launch, one console, no
      # relaunch (as M0's): the driver attaches to the running host.
      xcrun simctl terminate "$UDID" "$BID" > /dev/null 2>&1
      xcrun simctl uninstall "$UDID" "$BID" > /dev/null 2>&1
      xcrun simctl install "$UDID" "$APPB" > "$EV/nf5-kind-install.log" 2>&1 \
        && ok "NF5-K0: the Debug host is installed again with no data (W3's floor is gone)" || bad "NF5-K0: the Debug host did not install again: $(tail -2 "$EV/nf5-kind-install.log" | tr '\n' ' ')"
      SIMCTL_CHILD_KELIVER_BUNDLE_SERVER="http://localhost:$RELAY_PORT" \
        xcrun simctl launch --console-pty "$UDID" "$BID" > "$EV/nf5-kind.console.txt" 2>&1 &
      NF5_PID=$!
      # Wait for the load itself (up to 120 s), not a fixed sleep.
      for _ in $(seq 1 24); do grep -q "codeLoadSuccess" "$EV/nf5-kind.console.txt" && break; sleep 5; done
      grep -q "codeLoadSuccess" "$EV/nf5-kind.console.txt" \
        && ok "NF5-K0: the kind's signed bundle loaded (codeLoadSuccess)" || bad "NF5-K0: the kind's bundle did not load"
      if tap_browse nf5-kind; then
        out="$(python3 -I "$HERE/nf5/browse_log.py" "$EV/nf5-kind-browse.log" 2>&1)" \
          && ok "NF5-K1..K5: $out" || bad "NF5-K1..K5: $out"
      else
        bad "NF5-K1..K5: the browse driver failed: $(grep -E 'error: |BrowseItems: |ios-tap: ' "$EV/nf5-kind-browse.log" | head -3 | cut -c1-200 | tr '\n' ' ')"
      fi
      kill "$NF5_PID" 2>/dev/null; wait "$NF5_PID" 2>/dev/null
    else
      bad "NF5-K0: the kind's bundle did not publish: $(tail -2 "$EV/publish-nf5-kind.log" | tr '\n' ' ')"
    fi
    portal_down "$APP"
  else
    bad "NF5-K0: could not switch the kind on, or the relay did not come back (no '$NF5_OFF' line, or $EV/relay-A-nf5-kind.log)"
  fi
else
  bad "NF5-K0: could not switch the kind on in $NF5_MAIN (no '$NF5_OFF' line)"
fi
nf5_restore
