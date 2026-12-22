# shellcheck shell=bash
# NF5 B2 S10: the item screen as a PREPARED KIND, on the local-maven route's iOS host (sourced by ci/ios.sh in the local-maven
# branch after P7, before W3's rows, only when KELIVER_NF5_KIND=1: ios-host.yml's `nf5_kind` input; never on pull requests or the
# nightly run until a maintainer has run it on a simulator: its author could not). The guest has the kind off as shipped
# (app-0.5/src/jsMain/kotlin/device/Main.kt, NF5_PREPARE_ITEM_KIND); this row switches it on for ONE bundle in its own work copy,
# publishes it as the next version, loads it in the host and drives BrowseItems (m0/ios-tap/AddOne.swift) with tap_browse:
#   K0 the list shows the prepared-kind line     K1 Espresso beans opens with its own data     K2 Add 1
#   K3 back: parked 1, disposed 0, leaked 0      K4 Oat milk opens with its own data only      K5 back: parked 2, disposed 0, leaked 0
# Texts and counts, never wall time: browse_log.py parses the driver's lines (browse_log_test.py runs without a simulator). The
# row cannot see that the host's widgets stayed the same ones (I4b: XCUITest has no widget identity, and the host logs no
# creation count): see "S10 status" in docs/nf5-b2/DESIGN.md.
#
# Uses ios.sh's ok, bad, launch's pieces (UDID, BID), portal_up, portal_down, tap_browse (m0/ios-tap/tap.sh), APP, EV, HERE and
# RELAY_PORT.
echo "--- NF5 B2 S10: a prepared item screen (the kind row)"
NF5_MAIN="$APP/src/jsMain/kotlin/device/Main.kt"
NF5_OFF='^private const val NF5_PREPARE_ITEM_KIND = false$'
NF5_ON='private const val NF5_PREPARE_ITEM_KIND = true'
cp "$NF5_MAIN" "$EV/Main.kt.before-nf5-kind"
if [ -z "$TAP_BUILT" ]; then
  bad "NF5-K0: the tap driver did not build (ios-tap-build.log), so the kind row cannot run"
elif grep -q "$NF5_OFF" "$NF5_MAIN"; then
  sed "s/$NF5_OFF/$NF5_ON/" "$EV/Main.kt.before-nf5-kind" > "$NF5_MAIN"
  if grep -qx "$NF5_ON" "$NF5_MAIN" && portal_up "$APP" "$EV/relay-A-nf5-kind.log"; then
    ok "NF5-K0: the item kind's preparation is on, for one bundle"
    curl -s -m 900 -X POST "http://localhost:$RELAY_PORT/publish" > "$EV/publish-nf5-kind.log" 2>&1
    NF5_SEQ="$(grep -o 'publish OK: bundle v[0-9]*' "$EV/publish-nf5-kind.log" | head -1 | grep -o '[0-9]*$')"
    if [ -n "$NF5_SEQ" ]; then
      ok "NF5-K0: the kind's bundle published as v$NF5_SEQ"
      # One launch, one console, no relaunch (as M0's): the driver attaches to the running host.
      xcrun simctl terminate "$UDID" "$BID" > /dev/null 2>&1
      xcrun simctl launch --console-pty "$UDID" "$BID" > "$EV/nf5-kind.console.txt" 2>&1 &
      NF5_PID=$!
      sleep 30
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
cp "$EV/Main.kt.before-nf5-kind" "$NF5_MAIN"
