# shellcheck shell=bash
# NF5 B2 S10: the item screen as a PREPARED KIND, on the local-maven route's Android host (sourced by ci/device.sh as the LAST
# row of the leg, only when KELIVER_NF5_KIND=1: reference-app.yml's `nf5_kind` input; NOT run on pull requests, because it has not
# been run on an emulator by its author, and a new row must not turn the existing legs red). The app's guest has the kind off as
# shipped (app-0.5/src/jsMain/kotlin/device/Main.kt, NF5_PREPARE_ITEM_KIND): this row switches it on for ONE bundle in its own work
# copy, publishes it as the next version, loads it on the production host, and drives drive.py's `kind` scenario:
#   K0  the kind's two preparation calls ran     K1  the item is shown with its own data         K2  Add 1 on the bound item
#   K3  back: parked 1, disposed 0, leaked 0     K4  another item: its own data, none of the first visit's
#   K5  back: parked 2, disposed 0, leaked 0
# Read as text, never as wall time (the guest's listener's counts are shown on the list in the prepared mode). The row also
# needs the host to have declared retainedContainer@2 and the guest to have chosen the core frame: if either were missing the
# kind would not be active and K3's `parked 1` would read `parked 0`, so the counts are the proof that the prepared entry was
# bound in place and parked. What it cannot see: that the host's widgets stayed the same ones (I4b); see docs/nf5-b2/DESIGN.md S10.
#
# WHY LAST, AND WHAT THAT TAKES. The row changes three things a later row could meet: the app's Main.kt (the flag), the relay's
# store (a bundle with preparation on, the newest version) and the device (a stored rollback floor above W3's and M0's, and the
# production host's own data). So nothing runs after it, and each is undone or never reached:
#   - Main.kt is restored by `nf5_restore`, which runs at the row's end AND from the EXIT trap (a killed or failed leg too).
#   - W3 and M0 are finished when this row starts, and the relay's store is this run's disposable one (isolation guard): the
#     bundle is published there and nowhere else, to no site that any row serves.
#   - W3 left its own static-site host (W3_APK) installed, and M0 the benchmark build: this row first puts the production host
#     built for the relay ($APK, as P1 installed it) back, with its data cleared, so it loads from the relay at a floor of 0.
#
# Uses device.sh's ok, bad, launch, drive, fold, portal_up and portal_down, and its APP, EV, RELAY_PORT, HOST_TAG, APK, PROD_ID, SERIAL.
echo "--- NF5 B2 S10: a prepared item screen (the kind row, last)"
NF5_MAIN="$APP/src/jsMain/kotlin/device/Main.kt"
NF5_OFF='^private const val NF5_PREPARE_ITEM_KIND = false$'
NF5_ON='private const val NF5_PREPARE_ITEM_KIND = true'
NF5_SAVED="$EV/Main.kt.before-nf5-kind"
# NF5 B4f: the same bundle also reveals: the list's rows carry `.revealsPrepared(ItemKind)` and the kind is revealable (logic/InventoryApp.kt).
NF5_LOGIC="$APP/src/jsMain/kotlin/logic/InventoryApp.kt"
NF5_REVEAL_OFF='^internal const val NF5_REVEAL_ITEM_ROW = false$'
NF5_REVEAL_ON='internal const val NF5_REVEAL_ITEM_ROW = true'
NF5_LOGIC_SAVED="$EV/InventoryApp.kt.before-nf5-kind"
nf5_restore() { [ -f "$NF5_SAVED" ] && cp "$NF5_SAVED" "$NF5_MAIN"; [ -f "$NF5_LOGIC_SAVED" ] && cp "$NF5_LOGIC_SAVED" "$NF5_LOGIC"; return 0; }
cp "$NF5_MAIN" "$NF5_SAVED"
cp "$NF5_LOGIC" "$NF5_LOGIC_SAVED"
# device.sh's own cleanup still runs; the flag is put back first, so that a leg that dies here leaves the work copy as it was.
trap 'nf5_restore; cleanup' EXIT
if grep -q "$NF5_OFF" "$NF5_MAIN"; then
  sed "s/$NF5_OFF/$NF5_ON/" "$NF5_SAVED" > "$NF5_MAIN"
fi
if grep -q "$NF5_REVEAL_OFF" "$NF5_LOGIC"; then
  sed "s/$NF5_REVEAL_OFF/$NF5_REVEAL_ON/" "$NF5_LOGIC_SAVED" > "$NF5_LOGIC"
fi
if grep -qx "$NF5_ON" "$NF5_MAIN" && grep -qx "$NF5_REVEAL_ON" "$NF5_LOGIC"; then
  ok "NF5-K0: the item kind's preparation and its reveal row are on, for one bundle"
  if adb -s "$SERIAL" uninstall "$PROD_ID" > /dev/null 2>&1; adb -s "$SERIAL" install "$APK" > "$EV/install-prod-host-nf5-kind.log" 2>&1; then
    ok "NF5-K0: the production host built for the relay is installed again (W3's static host and M0's benchmark build are gone, its data with them)"
    if portal_up "$APP" "$EV/relay-A-nf5-kind.log"; then
      curl -s -m 900 -X POST "http://localhost:$RELAY_PORT/publish" > "$EV/publish-nf5-kind.log" 2>&1
      NF5_SEQ="$(grep -o 'publish OK: bundle v[0-9]*' "$EV/publish-nf5-kind.log" | head -1 | grep -o '[0-9]*$')"
      if [ -n "$NF5_SEQ" ]; then
        ok "NF5-K0: the kind's bundle published as v$NF5_SEQ"
        launch prod "$EV/logcat-prod-nf5-kind.txt"
        grep -q "$HOST_TAG: codeLoadSuccess" "$EV/logcat-prod-nf5-kind.txt" \
          && ok "NF5-K0: the kind's signed bundle loaded (codeLoadSuccess)" || bad "NF5-K0: the kind's bundle did not load"
        KELIVER_NF5_REVEAL=1 drive kind Stockroom K; fold "NF5-K0..K6: prepare, tap a MARKED row, the item's own data, back (parked 1), another item, back (parked 2), a back right after a tap, the row again" $?
        # NF5 B4f: the host's own counts (KeliverReveal.kt): one line, logged when the app goes to the background.
        adb -s "$SERIAL" shell input keyevent KEYCODE_HOME > /dev/null 2>&1; sleep 3
        adb -s "$SERIAL" logcat -d -s KeliverReveal:I > "$EV/nf5-kind-reveal-counts.txt" 2>&1
        NF5_LINE="$(grep -o 'reveal: live=.*' "$EV/nf5-kind-reveal-counts.txt" | tail -1)"
        # Read as text: live at least once (a marked tap whose bind came live), no timeout of either kind, and nothing declined for
        # another kind (every marked row opens the item kind). `notPrepared` skips are allowed: a tap before the preparation ended.
        if [ -n "$NF5_LINE" ] && ! echo "$NF5_LINE" | grep -q 'live=0 ' && echo "$NF5_LINE" | grep -q ' timeout=0 cancelTimeout=0' && ! echo "$NF5_LINE" | grep -q 'declined\[item:otherKind\]'; then
          ok "NF5-K7: the host's counts: $NF5_LINE"
        else
          bad "NF5-K7: the host's counts line is missing or wrong (want live>=1, timeout=0 cancelTimeout=0, no declined[item:otherKind]): '${NF5_LINE:-none}' (nf5-kind-reveal-counts.txt)"
        fi
        # NF5 B2 (I4b, gate B-8; park and dispose counts, B-9): the shell's largest move between the reveal's frame and the data's, in dp,
        # measured by a Debug host only (it writes ` shiftProbe=on`), and the parks against disposals of every kept entry. The move is
        # bounded (at most 1 dp). "Not measured" is said only when the host build has no probe (no `shiftProbe=on`); a probe host that
        # reported a live reveal (K7 wants one) and no `shift=` is a FAILURE.
        SHIFT_MAXDP="$(echo "$NF5_LINE" | grep -o 'maxdp=[0-9.]*' | tail -1 | cut -d= -f2)"
        PARKS="$(echo "$NF5_LINE" | grep -o 'parked=[0-9]* disposed=[0-9]* removedShown=[0-9]*' | tail -1)"
        if ! echo "$NF5_LINE" | grep -q ' shiftProbe=on'; then
          ok "NF5-K8: layout shift not measured: this host build has no probe (no shiftProbe=on in the line); ${PARKS:-no parks counted}"
        elif [ -z "$SHIFT_MAXDP" ]; then
          bad "NF5-K8: a measuring host (shiftProbe=on) reported a live reveal and no shift= in the line: '$NF5_LINE'"
        elif awk -v d="$SHIFT_MAXDP" 'BEGIN { exit !(d <= 1.0) }'; then
          ok "NF5-K8: the shell moved at most ${SHIFT_MAXDP} dp (B-8: at most 1 dp); ${PARKS:-no parks counted}"
        else
          bad "NF5-K8: the shell moved ${SHIFT_MAXDP} dp between the reveal's frame and the data's (B-8: at most 1 dp): '$NF5_LINE'"
        fi
      else
        bad "NF5-K0: the kind's bundle did not publish: $(tail -2 "$EV/publish-nf5-kind.log" | tr '\n' ' ')"
      fi
      portal_down "$APP"
    else
      bad "NF5-K0: the relay did not come back for the kind's bundle"
    fi
  else
    bad "NF5-K0: the relay's production host did not install again: $(tail -2 "$EV/install-prod-host-nf5-kind.log" | tr '\n' ' ')"
  fi
else
  bad "NF5-K0: could not switch the kind on in $NF5_MAIN (no '$NF5_OFF' line)"
fi
nf5_restore
