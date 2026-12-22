# shellcheck shell=bash
# NF5 B2 S10: the item screen as a PREPARED KIND, on the local-maven route's Android host (sourced by ci/device.sh after MS4-04,
# only when KELIVER_NF5_KIND=1: reference-app.yml's `nf5_kind` input; NOT run on pull requests, because it has not been run on an
# emulator by its author, and a new row must not turn the existing legs red). The app's guest has the kind off as shipped
# (app-0.5/src/jsMain/kotlin/device/Main.kt, NF5_PREPARE_ITEM_KIND): this row switches it on for ONE bundle in its own work
# copy, publishes it as the next version, loads it on the production host, and drives drive.py's `kind` scenario:
#   K1  the item is shown with its own data         K2  Add 1 on the bound item
#   K3  back: parked 1, disposed 0, leaked 0        K4  another item: its own data, none of the first visit's
#   K5  back: parked 2, disposed 0, leaked 0
# Read as text, never as wall time (the guest's listener's counts are shown on the list in the prepared mode). The row also
# needs the host to have declared retainedContainer@2 and the guest to have chosen the core frame: if either were missing the
# kind would not be active and K3's `parked 1` would read `parked 0`, so the counts are the proof that the prepared entry was
# bound in place and parked. What it cannot see: that the host's widgets stayed the same ones (I4b); see docs/nf5-b2/DESIGN.md S10.
#
# Uses device.sh's ok, bad, launch, drive, fold, portal_up and portal_down, and its APP, EV, RELAY_PORT and HOST_TAG.
echo "--- NF5 B2 S10: a prepared item screen (the kind row)"
NF5_MAIN="$APP/src/jsMain/kotlin/device/Main.kt"
NF5_OFF='^private const val NF5_PREPARE_ITEM_KIND = false$'
NF5_ON='private const val NF5_PREPARE_ITEM_KIND = true'
cp "$NF5_MAIN" "$EV/Main.kt.before-nf5-kind"
if grep -q "$NF5_OFF" "$NF5_MAIN"; then
  sed "s/$NF5_OFF/$NF5_ON/" "$EV/Main.kt.before-nf5-kind" > "$NF5_MAIN"
fi
if grep -qx "$NF5_ON" "$NF5_MAIN"; then
  ok "NF5-K0: the item kind's preparation is on, for one bundle"
  if portal_up "$APP" "$EV/relay-A-nf5-kind.log"; then
    curl -s -m 900 -X POST "http://localhost:$RELAY_PORT/publish" > "$EV/publish-nf5-kind.log" 2>&1
    NF5_SEQ="$(grep -o 'publish OK: bundle v[0-9]*' "$EV/publish-nf5-kind.log" | head -1 | grep -o '[0-9]*$')"
    if [ -n "$NF5_SEQ" ]; then
      ok "NF5-K0: the kind's bundle published as v$NF5_SEQ"
      launch prod "$EV/logcat-prod-nf5-kind.txt"
      grep -q "$HOST_TAG: codeLoadSuccess" "$EV/logcat-prod-nf5-kind.txt" \
        && ok "NF5-K0: the kind's signed bundle loaded (codeLoadSuccess)" || bad "NF5-K0: the kind's bundle did not load"
      drive kind Stockroom K; fold "NF5-K1..K5: prepare, tap, the item's own data, back (parked 1), another item, back (parked 2)" $?
    else
      bad "NF5-K0: the kind's bundle did not publish: $(tail -2 "$EV/publish-nf5-kind.log" | tr '\n' ' ')"
    fi
    portal_down "$APP"
  else
    bad "NF5-K0: the relay did not come back for the kind's bundle"
  fi
else
  bad "NF5-K0: could not switch the kind on in $NF5_MAIN (no '$NF5_OFF' line)"
fi
cp "$EV/Main.kt.before-nf5-kind" "$NF5_MAIN"
