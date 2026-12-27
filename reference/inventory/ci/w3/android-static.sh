# Sourced by ci/device.sh after P7: W3, the static route, with no relay at all.
# Uses device.sh's SERIAL, APP, STORE, FPUB, PROD_ID, HOST_TAG, WORK, EV, HERE,
# SERVE_PID, and its ok/bad/launch/drive/fold; prepare.sh built W3_PUBLISH
# (keliver-publish from this checkout), W3_TLS (a throwaway CA and server
# certificate) and W3_APK (the same production host, built for
# https://$HOST_ADDR:8443, 10.0.2.2 on the emulator, and declaring and binding
# one app bridge, CiStub@1: B5, ci/w3/bridge-stub.sh).
#   S2  signed v1 loads through bundles/index.json over HTTPS ("Depot")
#   S4  an edit, published as v2 by the CLI, reaches the host ("Warehouse")
#   S5  checked against another app's public key, the CLI refuses this app's
#       already-built bundle (--skip-build); nothing changes
#   S6  an index whose sha256 isn't the manifest's: that manifest is refused,
#       and the host falls back to the cached last good bundle (W5, U2)
#   S8  (W4.2) v1 offered again after v2 ran: refused on its signed sequence
#   S10 (W4.3) rollback done right: keliver-publish --republish 1 publishes v1's
#       code again as v3, at sequence 3; the host (floor 2) runs it ("Depot")
#   S11 (W4.4) v4 ("Backroom"), published to beta only, does not reach this
#       stable host: it keeps running v3
#   S12 (W4.4) --promote 4 --channel stable: the same v4 now reaches it
#   S13 (W4.5) v5 ("Loft") at rollout 0: not delivered, the host stays on v4
#   S14 (W4.5) --set-rollout 5 --rollout 100: delivered (floor 4 -> 5)
#   S14b (W4.5) halted again (0): the host that ran v5 keeps it (its floor)
#   S15 (W4.5) v6 ("Attic") with minHostVersion 999, above this host's 1:
#       skipped, the host stays on v5
#   S16 (W3) capability filtering: v6's entry, edited to require HostCamera@1
#       (not provided), is skipped; edited to require HostSqlDriver@1, it loads
#   S17 (B4) v7 ("Cellar") declares a bridge this host does not serve: skipped
#       at lookup; S17b with the index lying about it, refused from the signed
#       manifest, and the host falls back (hosts from before B4: skipped)
#   S17c (B5) v7 needs CiStub@1, which this host serves, at another shape than
#       its own: skipped at lookup; S17d with the index lying about it,
#       refused from the signed manifest (hosts from before B5a: skipped)
#   S7  server down: the host starts from its cached newest bundle ($LAST_V)
#   S9  (W4.2) the stored floor above that cached bundle, offline: refused
#   S9c (W5) the lookup answers, but everything it offers is below the floor:
#       the fall-back to the cached bundle is refused too, and the host says so
#   S9b (W4.2) the same with the server up but failing the lookup: the network
#       fallback to the last-good manifest is refused too
# Signing here is the CI route: KELIVER_SIGNING_KEY_FILE names the key, and
# KELIVER_TOOLS_BIN points at nothing, so a build that fell back to a store
# lookup would fail instead of signing. The app was wired by the published
# 0.3.7 zip, whose signing block predates KELIVER_SIGNING_KEY_FILE; so first
# this checkout's keliver-new-publish-target.sh upgrades it (W3's block, not in
# a released bundle yet). That is also the 0.3.7 -> current upgrade, on CI.

echo "--- 4. W3: static HTTPS, no relay"
W3="$WORK/w3"
if [ "$DEVICE_KIND" = physical ]; then
  # W7: a stock phone's system store takes no CA without root; prepare.sh built
  # the HTTPS test APKs with the CA inside them (ci/w7/android-test-ca.sh).
  unzip -Z1 "$W3_APK" res/raw/keliver_test_ca.pem > /dev/null 2>&1 \
    && ok "W3: the static host's test APK carries the throwaway CA (physical-device route; no system store change)" \
    || bad "W3: the static host's test APK does not carry the throwaway CA"
else
bash "$HERE/w3/android-ca.sh" "$SERIAL" "$W3_TLS/ca.pem" > "$EV/w3-android-ca.log" 2>&1 \
  && ok "W3: the throwaway CA is trusted by this emulator (system store, until reboot)" \
  || { bad "W3: the CA could not be installed"; cat "$EV/w3-android-ca.log"; }
fi
cp "$W3_TLS/ca.pem" "$EV/w3-ca.pem"

( cd "$APP" && "${W3_PUBLISH_TARGET:-$REPO/scripts/keliver-new-publish-target.sh}" ) > "$EV/w3-signing-upgrade.log" 2>&1
if grep -qE '\(signing-0\.3\.[0-9]+\) was replaced by the current one' "$EV/w3-signing-upgrade.log"; then
  ( cd "$APP" && git add build.gradle && git -c user.name=w3 -c user.email=w3@invalid commit -qm "W3: the signing block that reads KELIVER_SIGNING_KEY_FILE" ) \
    && ok "W3: this checkout's keliver-new-publish-target.sh upgraded the app's $(grep -oE 'signing-0\.3\.[0-9]+' "$EV/w3-signing-upgrade.log" | head -1) signing block" || bad "W3: could not commit the upgraded signing block"
elif grep -q 'already has the signing block this script writes' "$EV/w3-signing-upgrade.log"; then
  ok "W3: the app's signing block is already the current one (a candidate zip's scaffolder wrote it)"
else
  bad "W3: upgrading the app's signing block"; cat "$EV/w3-signing-upgrade.log"
fi

SCREEN="$APP/src/jsMain/kotlin/screens/inventory.kt"
# The constraints a W3 row's own edit leaves alone. On the local-maven route every entry carries `compose` (the
# generated levels) and `engine`, and a generated-only host skips an entry without `compose` (MS4-32 R1), so the
# rows that rewrite or compare an entry's constraints (S13, S15, w3_caps) must not read or drop those two.
# Empty on the central and repo legs: their rows behave as before.
W3_KEEP=""; if [ "${LIBRARIES:-central}" = local-maven ]; then W3_KEEP="compose engine"; fi
w3_title(){  # $1 from, $2 to: the edit a developer makes; no relay involved
  sed -i.bak "s/text = \"$1\"/text = \"$2\"/" "$SCREEN" && rm -f "$SCREEN.bak" && grep -q "text = \"$2\"" "$SCREEN"
}
w3_publish(){  # $1 label, then extra flags: the CLI as a CI job runs it — the key from a file, no store
  local label="$1"; shift
  ( cd "$APP" && KELIVER_SIGNING_KEY_FILE="$STORE/keys/ed25519.priv" KELIVER_TOOLS_BIN="$W3/no-tools-bin" \
      "$W3_PUBLISH" . --out "$W3/site" --public-key-file "$STORE/keys/ed25519.pub" "$@" ) > "$EV/w3-publish-$label.log" 2>&1
}
w3_same_modules(){  # $1 $2: v<$1> and v<$2> hold the same module files, byte for byte (W4.3)
  python3 -c 'import os,sys; a,b=sys.argv[1:3]; fa=sorted(f for f in os.listdir(a) if f!="manifest.zipline.json"); fb=sorted(f for f in os.listdir(b) if f!="manifest.zipline.json"); sys.exit(0 if fa and fa==fb and all(open(os.path.join(a,f),"rb").read()==open(os.path.join(b,f),"rb").read() for f in fa) else 1)' \
    "$W3/site/bundles/v$1" "$W3/site/bundles/v$2"
}
w3_signed_sequence(){  # $1 = N: v<N>'s manifest carries keliver.sequence "N" in its signed metadata (W4.1)
  python3 -c 'import json,sys; m=json.load(open(sys.argv[1])); sys.exit(0 if m.get("metadata",{}).get("keliver.sequence")==sys.argv[2] else 1)' \
    "$W3/site/bundles/v$1/manifest.zipline.json" "$1"
}
# shasum where sha256sum is missing (macOS before 14): an empty listing would
# make S5's "site unchanged" compare nothing with nothing.
w3_site(){ ( cd "$W3/site" && if command -v sha256sum >/dev/null 2>&1; then find . -type f -exec sha256sum {} +
  else find . -type f -exec shasum -a 256 {} +; fi | sort ); }

w3_title Stockroom Depot && w3_publish v1 --init && grep -q "published v1 (sequence 1" "$EV/w3-publish-v1.log" \
  && ok "W3: keliver-publish compiled (key from KELIVER_SIGNING_KEY_FILE), verified and wrote $(grep -o 'published v1 ([^)]*)' "$EV/w3-publish-v1.log")" \
  || { bad "W3: publish v1"; tail -20 "$EV/w3-publish-v1.log"; }
cp "$W3/site/bundles/index.json" "$EV/w3-index-v1.json" 2>/dev/null
w3_signed_sequence 1 && ok "W4.1: v1's manifest is signed for sequence 1 (metadata keliver.sequence)" \
  || bad "W4.1: v1's manifest does not carry signed sequence 1"

python3 "$HERE/w3/static_https.py" "$W3/site" 8443 "$W3_TLS/server.pem" "$W3_TLS/server.key" "$EV/w3-server.log" &
SERVE_PID=$!
for _ in $(seq 1 30); do curl -sf --cacert "$W3_TLS/ca.pem" -o /dev/null https://localhost:8443/bundles/index.json && break; sleep 1; done
curl -sf --cacert "$W3_TLS/ca.pem" -o /dev/null https://localhost:8443/bundles/index.json \
  && ok "W3: the static server answers over HTTPS, trusted through that CA" || bad "W3: the static server did not answer"

adb -s "$SERIAL" install -r "$W3_APK" > "$EV/install-static-host.log" 2>&1 \
  && ok "W3: installed the host built for https://$HOST_ADDR:8443 ($(sha256 "$W3_APK" | cut -c1-12)…)" || bad "W3: the static host did not install"
adb -s "$SERIAL" shell pm clear "$PROD_ID" > /dev/null

launch prod "$EV/logcat-static-v1.txt"
grep -q "$HOST_TAG: loading https://$HOST_ADDR:8443/bundles/v1/manifest.zipline.json (index sequence 1" "$EV/logcat-static-v1.txt" \
  && grep -q "$HOST_TAG: codeLoadSuccess" "$EV/logcat-static-v1.txt" \
  && ok "S2: signed v1 loaded through bundles/index.json over HTTPS" \
  || { bad "S2: v1 did not load from the static server"; grep "$HOST_TAG" "$EV/logcat-static-v1.txt" | head -8; }
drive title Depot S2static; fold "S2: v1 shows Depot" $?
# B5: this host declares the app bridge CiStub@1 (prepare.sh, ci/w3/bridge-stub.sh), and binds it
# before its own services on every load; a binding that bound anything else would fail the load.
if [ "${W3_BRIDGED:-0}" = 1 ]; then
  grep -q "$HOST_TAG: bridge: CiStub: binding" "$EV/logcat-static-v1.txt" && grep -q "$HOST_TAG: codeLoadSuccess" "$EV/logcat-static-v1.txt" \
    && ok "S2: the load ran the app's bridge binding (CiStub), and succeeded" || bad "S2: no CiStub binding before the load: $(grep -E "$HOST_TAG: (bridge|codeLoad)" "$EV/logcat-static-v1.txt" | head -3 | tr '\n' ' ')"
fi

# R1 (W2.1): a rotation recreates the activity, not the host. The activity logs
# each creation (the positive control: it must be two), and the lookup and the
# load must still have happened exactly once in this process.
adb -s "$SERIAL" shell settings put system accelerometer_rotation 0
adb -s "$SERIAL" shell settings put system user_rotation 1; sleep 8
adb -s "$SERIAL" shell settings put system user_rotation 0; sleep 8
adb -s "$SERIAL" logcat -d -v threadtime > "$EV/logcat-static-rotate.txt"
created="$(grep -c "$HOST_TAG: screen created" "$EV/logcat-static-rotate.txt")"
loads="$(grep -c "$HOST_TAG: loading https://" "$EV/logcat-static-rotate.txt")"
codeloads="$(grep -c "$HOST_TAG: codeLoadSuccess" "$EV/logcat-static-rotate.txt")"
[ "$created" -ge 2 ] && ok "R1: the rotation recreated the activity ($created creations)" || bad "R1: the activity was not recreated ($created creations): no rotation happened"
[ "$loads" = 1 ] && [ "$codeloads" = 1 ] && ok "R1: one lookup and one code load across the rotation (the host is the Application's)" \
  || bad "R1: $loads lookups and $codeloads code loads across the rotation"
drive title Depot R1static; fold "R1: after the rotation the screen still reads Depot" $?
grep -q "^GET /bundles/index.json 200" "$EV/w3-server.log" && grep -q "^GET /bundles/v1/manifest.zipline.json 200" "$EV/w3-server.log" \
  && ok "S2: the static server served index.json and v1's manifest" || bad "S2: the server log lacks the index or the manifest"

w3_title Depot Warehouse && w3_publish v2 && grep -q "published v2 (sequence 2" "$EV/w3-publish-v2.log" \
  && ok "S4: keliver-publish wrote v2 at sequence 2" || { bad "S4: publish v2"; tail -20 "$EV/w3-publish-v2.log"; }
cp "$W3/site/bundles/index.json" "$EV/w3-index-v2.json" 2>/dev/null
w3_signed_sequence 2 && ok "W4.1: v2's manifest is signed for sequence 2 (metadata keliver.sequence)" \
  || bad "W4.1: v2's manifest does not carry signed sequence 2"
launch prod "$EV/logcat-static-v2.txt"
grep -q "$HOST_TAG: loading https://$HOST_ADDR:8443/bundles/v2/manifest.zipline.json (index sequence 2" "$EV/logcat-static-v2.txt" \
  && grep -q "$HOST_TAG: codeLoadSuccess" "$EV/logcat-static-v2.txt" && ok "S4: the host loaded v2" || bad "S4: v2 did not load"
drive title Warehouse S4static; fold "S4: v2 shows Warehouse" $?

# S5: the copy's key from P5 is not this app's. A keliver-publish that knows --expect-sequence refuses before it looks at
# the build: that key did not sign the newest published bundle. An older one (the published tools) refuses the build.
W3_FOREIGN="does not verify"
if [ -n "$("$W3_PUBLISH" --help 2>/dev/null | grep -e --expect-sequence)" ]; then W3_FOREIGN="no key in this app's public key file signed v2's manifest"; fi
printf '%s\n' "$FPUB" > "$W3/foreign.pub"
before="$(w3_site)"
( cd "$APP" && "$W3_PUBLISH" . --out "$W3/site" --skip-build --public-key-file "$W3/foreign.pub" ) > "$EV/w3-publish-foreign-key.log" 2>&1
rc=$?
[ "$rc" = 4 ] && grep -q "REFUSED" "$EV/w3-publish-foreign-key.log" && grep -qF "$W3_FOREIGN" "$EV/w3-publish-foreign-key.log" \
  && [ "$before" = "$(w3_site)" ] \
  && ok "S5: against another app's key the CLI refused (exit 4); the site is byte-identical" \
  || bad "S5: exit $rc, expected '$W3_FOREIGN': $(grep -m1 REFUSED "$EV/w3-publish-foreign-key.log")"

# S6: the newest entry's manifestSha256 is not its manifest's.
cp "$W3/site/bundles/index.json" "$W3/index.good"
python3 -c 'import json,sys; p=sys.argv[1]; i=json.load(open(p)); i["entries"][-1]["manifestSha256"]="0"*64; json.dump(i, open(p,"w"))' \
  "$W3/site/bundles/index.json"
launch prod "$EV/logcat-static-pin.txt"
grep -q "manifest sha256 mismatch" "$EV/logcat-static-pin.txt" && ok "S6: the manifest was refused on its sha256" \
  || bad "S6: no sha256 refusal: $(grep -E 'codeLoad' "$EV/logcat-static-pin.txt" | head -2 | tr '\n' ' ')"
# W5 (U2): v2 ran before, so instead of nothing the host falls back to the
# cached v2, verified again; nothing else loads.
grep -q "$HOST_TAG: the bundle did not load; falling back to the cached last good bundle (last loaded from https://$HOST_ADDR:8443/bundles/v2/" "$EV/logcat-static-pin.txt" \
  && grep -q "$HOST_TAG: codeLoadSuccess modules=[0-9]* sequence=2 source=cache" "$EV/logcat-static-pin.txt" \
  && ! grep "$HOST_TAG: codeLoadSuccess" "$EV/logcat-static-pin.txt" | grep -qv "sequence=2 source=cache" \
  && ok "S6/U2: the host fell back to the cached last good bundle (v2, sequence 2, from the cache), and loaded nothing else" \
  || bad "S6/U2: no fall-back: $(grep -E "$HOST_TAG|codeLoad" "$EV/logcat-static-pin.txt" | tail -4 | tr '\n' ' ')"
drive title Warehouse S6static; fold "S6/U2: the screen still shows Warehouse (v2, from the cache)" $?
cp "$W3/index.good" "$W3/site/bundles/index.json"

# S8 (W4.2): the floor rose when v2 ran; the server then offers v1 again, as the
# newest entry (a replayed or rolled-back index). v1's manifest is validly
# signed, but for sequence 1: the host refuses it on the network and does not
# run it; it falls back to the cached v2 (W5).
grep -q "$HOST_TAG: rollback floor raised: 1 -> 2" "$EV/logcat-static-v2.txt" \
  && ok "S8: running v2 raised the host's rollback floor from 1 to 2" || bad "S8: no floor raise logged at v2"
python3 -c 'import json,sys; p=sys.argv[1]; i=json.load(open(p)); v1=[e for e in i["entries"] if e["version"]==1][0]; i["entries"].append(dict(v1, sequence=max(e["sequence"] for e in i["entries"])+1)); json.dump(i, open(p,"w"))' \
  "$W3/site/bundles/index.json"
launch prod "$EV/logcat-static-rollback.txt"
grep -q "rollback refused: sequence 1 is below 2" "$EV/logcat-static-rollback.txt" \
  && ok "S8: v1 offered again after v2: refused on its signed sequence (1 < 2)" \
  || bad "S8: no rollback refusal: $(grep -E "$HOST_TAG" "$EV/logcat-static-rollback.txt" | head -3 | tr '\n' ' ')"
# W5: the refused v1 is not run; the host falls back to the cached v2.
grep -q "falling back to the cached last good bundle" "$EV/logcat-static-rollback.txt" \
  && ! grep "$HOST_TAG: codeLoadSuccess" "$EV/logcat-static-rollback.txt" | grep -qv "sequence=2 source=cache" \
  && grep -q "$HOST_TAG: codeLoadSuccess modules=[0-9]* sequence=2 source=cache" "$EV/logcat-static-rollback.txt" \
  && ok "S8: v1 did not run; the host fell back to the cached v2 (sequence 2, from the cache)" \
  || bad "S8: $(grep -E "$HOST_TAG|codeLoad" "$EV/logcat-static-rollback.txt" | tail -4 | tr '\n' ' ')"
cp "$W3/index.good" "$W3/site/bundles/index.json"

# S10 (W4.3): rollback done right. v1's code goes out AGAIN as a new sequence:
# keliver-publish --republish 1 copies v1's modules, the signing block's
# keliverResign signs the copy for sequence 3 (key from KELIVER_SIGNING_KEY_FILE,
# nothing compiled), and it is published as v3. The host, whose floor is 2,
# runs it: the screen reads "Depot" again, and the floor rises to 3.
# A newer keliver-publish also wants the sequence v1 was published as; the published tools' own may not know the flag.
W3_EXPECT=""; if "$W3_PUBLISH" --help 2>&1 | grep -- '--expect-sequence' > /dev/null; then W3_EXPECT="--expect-sequence 1"; fi
# shellcheck disable=SC2086
w3_publish republish-v1 --republish 1 $W3_EXPECT && grep -q "republished v1 as v3 (sequence 3" "$EV/w3-publish-republish-v1.log" \
  && ok "S10: $(grep -o 'republished v1 as v3 ([^)]*)' "$EV/w3-publish-republish-v1.log"), by the app's keliverResign" \
  || { bad "S10: republish v1"; tail -20 "$EV/w3-publish-republish-v1.log"; }
grep -q "Task :compile" "$EV/w3-publish-republish-v1.log" && bad "S10: the republish compiled" || ok "S10: the republish compiled nothing"
cp "$W3/site/bundles/index.json" "$EV/w3-index-v3.json" 2>/dev/null
w3_signed_sequence 3 && ok "W4.3: v3's manifest is signed for sequence 3" || bad "W4.3: v3's manifest does not carry signed sequence 3"
w3_same_modules 1 3 && ok "S10: v3's modules are v1's, byte for byte" || bad "S10: v3's modules differ from v1's"
launch prod "$EV/logcat-static-republish.txt"
grep -q "$HOST_TAG: loading https://$HOST_ADDR:8443/bundles/v3/manifest.zipline.json (index sequence 3" "$EV/logcat-static-republish.txt" \
  && grep -q "$HOST_TAG: codeLoadSuccess" "$EV/logcat-static-republish.txt" \
  && ok "S10: the host that had run v2 (floor 2) loaded the republished v1 as v3" \
  || bad "S10: v3 did not load: $(grep -E "$HOST_TAG" "$EV/logcat-static-republish.txt" | head -3 | tr '\n' ' ')"
grep -q "$HOST_TAG: rollback floor raised: 2 -> 3" "$EV/logcat-static-republish.txt" \
  && ok "S10: running v3 raised the floor from 2 to 3" || bad "S10: no floor raise logged at v3"
drive title Depot S10static; fold "S10: v1's code is back: the screen reads Depot" $?

# S11 (W4.4): channels. An edit published to beta only ("Backroom", v4 at
# sequence 4) does not reach this host, which was built for stable: it keeps
# running v3. Hosts hold a bundle to the channels it was SIGNED for, so v4, which S12
# promotes, is signed for both (a tools release from before that has no such option).
W3_SIGNED=(); [ -n "$("$W3_PUBLISH" --help 2>/dev/null | grep -e --signed-channels)" ] && W3_SIGNED=(--signed-channels beta,stable)
w3_title Warehouse Backroom && w3_publish v4-beta --channel beta ${W3_SIGNED[@]+"${W3_SIGNED[@]}"} && grep -q "published v4 (sequence 4, channel beta" "$EV/w3-publish-v4-beta.log" \
  && ok "S11: keliver-publish wrote v4 at sequence 4 on channel beta" || { bad "S11: publish v4 to beta"; tail -20 "$EV/w3-publish-v4-beta.log"; }
launch prod "$EV/logcat-static-beta.txt"
C="$EV/logcat-static-beta.txt"
took_release "$C" "https://$HOST_ADDR:8443/bundles/v3/manifest.zipline.json" 3 ", channel stable" \
  && ! grep -q "bundles/v4/" "$C" && ok "S11: the stable host passed over beta's v4 and loaded v3" \
  || bad "S11: $(grep -E 'loading|codeLoad' "$C" | head -3 | tr '\n' ' ')"
drive title Depot S11static; fold "S11: the stable host still reads Depot" $?

# S12 (W4.4): promotion. --promote 4 --channel stable adds a second index entry
# for the same v4 (nothing built or signed, no new v<N>/); the host now loads it,
# and its floor rises to 4.
( cd "$APP" && "$W3_PUBLISH" . --out "$W3/site" --public-key-file "$STORE/keys/ed25519.pub" --promote 4 --channel stable ) > "$EV/w3-promote-4.log" 2>&1 \
  && grep -q "promoted sequence 4 (v4) from beta to stable" "$EV/w3-promote-4.log" && ! grep -q "Task :" "$EV/w3-promote-4.log" \
  && ok "S12: v4 promoted from beta to stable; nothing built or signed" || { bad "S12: promote"; tail -20 "$EV/w3-promote-4.log"; }
cp "$W3/site/bundles/index.json" "$EV/w3-index-promoted.json" 2>/dev/null
[ "$(ls "$W3/site/bundles" | grep -c '^v')" = 4 ] && ok "S12: the promotion wrote no new v<N>/" || bad "S12: the bundle directories changed"
launch prod "$EV/logcat-static-promoted.txt"
C="$EV/logcat-static-promoted.txt"
grep -q "$HOST_TAG: loading https://$HOST_ADDR:8443/bundles/v4/manifest.zipline.json (index sequence 4, channel stable" "$C" && grep -q "$HOST_TAG: codeLoadSuccess" "$C" \
  && ok "S12: the stable host loaded the promoted v4" || bad "S12: v4 did not load: $(grep -E 'loading|codeLoad|refused' "$C" | head -3 | tr '\n' ' ')"
grep -q "rollback floor raised: 3 -> 4" "$C" && ok "S12: running v4 raised the floor from 3 to 4" || bad "S12: no floor raise logged at v4"
drive title Backroom S12static; fold "S12: after the promotion the screen reads Backroom" $?
# S13 (W4.5): a staged rollout at 0%. v5 ("Loft") is in the index on stable,
# but no install's bucket is below 0, so this host stays on v4.
w3_title Backroom Loft && w3_publish v5-rollout0 --rollout 0 && grep -q "published v5 (sequence 5, channel stable" "$EV/w3-publish-v5-rollout0.log" \
  && python3 -c 'import json,sys; e=json.load(open(sys.argv[1]))["entries"][-1]; sys.exit(0 if e["sequence"]==5 and {k:v for k,v in e["constraints"].items() if k not in sys.argv[2].split()}=={"rollout":0} else 1)' "$W3/site/bundles/index.json" "$W3_KEEP" \
  && ok "S13: keliver-publish wrote v5 at sequence 5 with constraints.rollout 0" || { bad "S13: publish v5 at rollout 0"; tail -20 "$EV/w3-publish-v5-rollout0.log"; }
launch prod "$EV/logcat-static-rollout0.txt"
C="$EV/logcat-static-rollout0.txt"
took_release "$C" "https://$HOST_ADDR:8443/bundles/v4/manifest.zipline.json" 4 \
  && ok "S13: at rollout 0 the host passed over v5 and loaded v4" || bad "S13: at rollout 0 the host passed over v5 and loaded v4: $(grep -E 'loading|codeLoad|refused|index' "$C" | head -3 | tr '\n' ' ')"
grep -q "bundles/v5/" "$C" && bad "S13: the host asked for v5" || ok "S13: the host never asked for v5"
drive title Backroom S13static; fold "S13: the screen still reads Backroom" $?

# S14 (W4.5): the rollout raised to 100% (an index edit; no key, no build): v5 reaches the host.
( cd "$APP" && "$W3_PUBLISH" . --out "$W3/site" --set-rollout 5 --rollout 100 ) > "$EV/w3-rollout-100.log" 2>&1 \
  && grep -q "rollout 0 -> 100%" "$EV/w3-rollout-100.log" && ok "S14: --set-rollout 5 --rollout 100 (no key)" \
  || { bad "S14: set the rollout"; tail -10 "$EV/w3-rollout-100.log"; }
launch prod "$EV/logcat-static-rollout100.txt"
C="$EV/logcat-static-rollout100.txt"
grep -q "$HOST_TAG: loading https://$HOST_ADDR:8443/bundles/v5/manifest.zipline.json (index sequence 5," "$C" && grep -q "$HOST_TAG: codeLoadSuccess" "$C" \
  && ok "S14: at rollout 100 the host loaded v5" || bad "S14: at rollout 100 the host loaded v5: $(grep -E 'loading|codeLoad|refused|index' "$C" | head -3 | tr '\n' ' ')"
grep -q "rollback floor raised: 4 -> 5" "$C" && ok "S14: running v5 raised the floor from 4 to 5" || bad "S14: no floor raise logged at v5"
drive title Loft S14static; fold "S14: the screen reads Loft" $?

# S14b (W4.5): halting the rollout (back to 0) stops new installs, but this host
# has run v5: its floor is 5, and a rollout gates only sequences above the floor.
( cd "$APP" && "$W3_PUBLISH" . --out "$W3/site" --set-rollout 5 --rollout 0 ) > "$EV/w3-rollout-halt.log" 2>&1 \
  && grep -q "rollout 100 -> 0% (halted" "$EV/w3-rollout-halt.log" && ok "S14b: the rollout of v5 halted (0)" \
  || { bad "S14b: halt the rollout"; tail -10 "$EV/w3-rollout-halt.log"; }
launch prod "$EV/logcat-static-rollout-halted.txt"
C="$EV/logcat-static-rollout-halted.txt"
took_release "$C" "https://$HOST_ADDR:8443/bundles/v5/manifest.zipline.json" 5 \
  && ok "S14b: halted, the host that ran v5 still loads it" || bad "S14b: halted, the host that ran v5 still loads it: $(grep -E 'loading|codeLoad|refused|index' "$C" | head -3 | tr '\n' ' ')"
grep -q "refused" "$C" && bad "S14b: something was refused" || ok "S14b: nothing was refused"
drive title Loft S14bstatic; fold "S14b: the screen still reads Loft" $?

# S15 (W4.5): a host-version gate. v6 ("Attic") needs host version 999; this host
# is version 1 (versionCode / CFBundleVersion), so it skips v6 and stays on v5.
w3_title Loft Attic && w3_publish v6-gated --min-host-version 999 && grep -q "published v6 (sequence 6, channel stable" "$EV/w3-publish-v6-gated.log" \
  && python3 -c 'import json,sys; e=json.load(open(sys.argv[1]))["entries"][-1]; sys.exit(0 if e["sequence"]==6 and {k:v for k,v in e["constraints"].items() if k not in sys.argv[2].split()}=={"minHostVersion":999} else 1)' "$W3/site/bundles/index.json" "$W3_KEEP" \
  && ok "S15: keliver-publish wrote v6 with constraints.minHostVersion 999" || { bad "S15: publish v6"; tail -20 "$EV/w3-publish-v6-gated.log"; }
cp "$W3/site/bundles/index.json" "$EV/w3-index-w45.json" 2>/dev/null
launch prod "$EV/logcat-static-gated.txt"
C="$EV/logcat-static-gated.txt"
took_release "$C" "https://$HOST_ADDR:8443/bundles/v5/manifest.zipline.json" 5 \
  && ok "S15: the host (version 1) skipped v6 and loaded v5" || bad "S15: the host (version 1) skipped v6 and loaded v5: $(grep -E 'loading|codeLoad|refused|index' "$C" | head -3 | tr '\n' ' ')"
grep -q "host version 1," "$C" && ok "S15: the host checked the entries against its version, 1" || bad "S15: the lookup did not name host version 1"
grep -q "bundles/v6/" "$C" && bad "S15: the host asked for v6" || ok "S15: the host never asked for v6"
drive title Loft S15static; fold "S15: the screen still reads Loft" $?

# S16 (W3): capability filtering on a device, not only in BundleIndexTest. The
# index is edited by hand, as S6 does: v6's entry loses its host-version gate and
# requires one capability. HostCamera@1 is one this host does not provide, so
# v6 is skipped and v5 stays; HostSqlDriver@1 is one it does (HOST_SQL_CAPABILITY),
# so v6 loads ("Attic"). The CLI's index is put back afterwards.
cp "$W3/site/bundles/index.json" "$W3/index.s15"
w3_caps(){  # $1 = the one capability v6's entry requires
  python3 -c 'import json,sys; p,c,keep=sys.argv[1:4]; i=json.load(open(p)); e=[x for x in i["entries"] if x["sequence"]==6][0]; k={n:v for n,v in e.get("constraints",{}).items() if n in keep.split()}; e.pop("constraints",None); k and e.update(constraints=k); e["capabilities"]=[c]; json.dump(i,open(p,"w"))' \
    "$W3/site/bundles/index.json" "$1" "$W3_KEEP"
}
w3_caps HostCamera@1 && cp "$W3/site/bundles/index.json" "$EV/w3-index-s16-missing.json" \
  && ok "S16: v6's entry now requires HostCamera@1 and nothing else gates it" || bad "S16: could not edit the index"
launch prod "$EV/logcat-static-caps-missing.txt"
C="$EV/logcat-static-caps-missing.txt"
took_release "$C" "https://$HOST_ADDR:8443/bundles/v5/manifest.zipline.json" 5 \
  && ok "S16: v6 needs a capability this host lacks: skipped, v5 loaded" || bad "S16: v6 needs a capability this host lacks: $(grep -E 'loading|codeLoad|refused|index' "$C" | head -3 | tr '\n' ' ')"
grep -q "bundles/v6/" "$C" && bad "S16: the host asked for v6" || ok "S16: the host never asked for v6"
drive title Loft S16static; fold "S16: the screen still reads Loft" $?
cp "$W3/index.s15" "$W3/site/bundles/index.json"
w3_caps HostSqlDriver@1 && cp "$W3/site/bundles/index.json" "$EV/w3-index-s16-met.json" \
  && ok "S16b: v6's entry now requires HostSqlDriver@1 and nothing else gates it" || bad "S16b: could not edit the index"
launch prod "$EV/logcat-static-caps-met.txt"
C="$EV/logcat-static-caps-met.txt"
grep -q "$HOST_TAG: loading https://$HOST_ADDR:8443/bundles/v6/manifest.zipline.json (index sequence 6," "$C" && grep -q "$HOST_TAG: codeLoadSuccess" "$C" \
  && ok "S16b: v6 needs a capability this host provides: loaded" || bad "S16b: v6 needs a capability this host provides: $(grep -E 'loading|codeLoad|refused|index' "$C" | head -3 | tr '\n' ' ')"
drive title Attic S16bstatic; fold "S16b: the screen reads Attic" $?
cp "$W3/index.s15" "$W3/site/bundles/index.json"

# S17 (B4; docs/BRIDGE_CODEGEN_DESIGN.md, "B5" §4): a bundle that declares a bridge this host does
# not serve. v7 ("Cellar") is published with keliver.bridges=AbsentBridge@1 in its signed metadata
# (one zipline { metadata } line in the app's build, taken out again), and the CLI copies it into
# v7's entry as constraints.bridges. v6's entry is edited as in S16b, so v6 is the one this host
# can take: v7 is skipped at lookup. S17b: v7's entry loses that constraint, as a lying index
# would: the host fetches v7's manifest, refuses it from its signed value (bridge refused; a host
# with a report URL reports it as bridge-missing, not checked here) and falls back to the cached
# v6. v7 and its entry are removed afterwards, so S7-S9b see the index S15 left. A host from
# before B4 (a published 0.3.17 zip's) has no bridge gate: skipped.
# S17c, S17d (B5 §4, the third scenario): the same with a bridge this host does serve, CiStub@1,
# but at another shape than the one it declares (prepare.sh, ci/w3/bridge-stub.sh): skipped at
# lookup, then refused from the signed manifest (bridge-shape when reported). A host from before
# B5a declares no bridge: skipped.
. "$HERE/w3/bridge-stub.sh"  # W3_BRIDGE_SHAPE, W3_BRIDGE_OTHER_SHAPE
w3_v7_requests(){  # the static server's requests under bundles/v7/ since line $1 of its log
  tail -n +"$(( $1 + 1 ))" "$EV/w3-server.log" | grep -E "^GET /bundles/v7/" || true
}
w3_v7_bridged(){  # $1 $2 the scenarios' names; $3 v7's keliver.bridges (one bridge); $4 what the host refuses with; $5 what it is
  local skipped="$1" refused="$2" value="$3" refusal="$4" what="$5" V7="" n0 req C
  cp "$APP/build.gradle" "$W3/build.gradle.s17"
  # 0.4 line: a hand-written metadata line; local-maven: a stand-in contract the plugin derives it from (bridge-stub.sh).
  w3_declare_bridge "$APP" "$skipped" "$value" \
    && w3_title Attic Cellar && w3_publish "v7-$skipped" && grep -q "published v7 (sequence 7, channel stable" "$EV/w3-publish-v7-$skipped.log" \
    && python3 -c 'import json,sys; i=json.load(open(sys.argv[1])); e=[x for x in i["entries"] if x["sequence"]==7][0]; m=json.load(open(sys.argv[2])); import re; n,mn,sh=re.fullmatch(r"([^@]+)@([0-9]+)(?:#([0-9a-f]{16}))?",sys.argv[3]).groups(); w={"min":int(mn)}; w.update({"shape":sh} if sh else {}); sys.exit(0 if m.get("metadata",{}).get("keliver.bridges")==sys.argv[3] and e.get("constraints",{}).get("bridges",{}).get(n)==w else 1)' \
      "$W3/site/bundles/index.json" "$W3/site/bundles/v7/manifest.zipline.json" "$value" \
    && V7=1 && ok "$skipped: v7's signed manifest declares $value, and the CLI put it in v7's entry" || { bad "$skipped: publish v7 declaring a bridge"; tail -20 "$EV/w3-publish-v7-$skipped.log"; }
  cp "$W3/build.gradle.s17" "$APP/build.gradle"
  w3_undeclare_bridge "$APP"
  w3_title Cellar Attic || bad "$skipped: the screen's title was not put back to Attic"
  if [ -n "$V7" ]; then
    w3_caps HostSqlDriver@1 && cp "$W3/site/bundles/index.json" "$EV/w3-index-$skipped.json"
    n0="$(wc -l < "$EV/w3-server.log")"
    launch prod "$EV/logcat-static-bridge-skipped-$skipped.txt"
    C="$EV/logcat-static-bridge-skipped-$skipped.txt"
    took_release "$C" "https://$HOST_ADDR:8443/bundles/v6/manifest.zipline.json" 6 \
      && ok "$skipped: v7 needs $what: skipped, v6 loaded" || bad "$skipped: v7 needs $what: $(grep -E 'loading|codeLoad|refused|index' "$C" | head -3 | tr '\n' ' ')"
    req="$(w3_v7_requests "$n0")"
    { [ -z "$req" ] && ! grep -q "bundles/v7/" "$C"; } && ok "$skipped: nothing under bundles/v7/ was asked for (the server's log and the host's)" || bad "$skipped: v7 was asked for: $(echo "$req" | head -2 | tr '\n' ' ')"
    drive title Attic "${skipped}static"; fold "$skipped: the screen still reads Attic" $?
    python3 -c 'import json,sys; p=sys.argv[1]; i=json.load(open(p)); e=[x for x in i["entries"] if x["sequence"]==7][0]; e["constraints"].pop("bridges"); e["constraints"] or e.pop("constraints"); json.dump(i,open(p,"w"))' \
      "$W3/site/bundles/index.json" && cp "$W3/site/bundles/index.json" "$EV/w3-index-$refused.json" \
      && ok "$refused: v7's entry no longer says it needs a bridge" || bad "$refused: could not edit the index"
    n0="$(wc -l < "$EV/w3-server.log")"
    launch prod "$EV/logcat-static-bridge-refused-$refused.txt"
    C="$EV/logcat-static-bridge-refused-$refused.txt"
    grep -q "$HOST_TAG: loading https://$HOST_ADDR:8443/bundles/v7/manifest.zipline.json (index sequence 7," "$C" \
      && grep -qF "$refusal" "$C" \
      && ok "$refused: v7's signed manifest needs $what: refused" || bad "$refused: v7 refused from its signed metadata: $(grep -E 'loading|codeLoad|refused|falling' "$C" | head -4 | tr '\n' ' ')"
    req="$(w3_v7_requests "$n0")"
    { echo "$req" | grep -q "^GET /bundles/v7/manifest.zipline.json " && ! echo "$req" | grep -qv "^GET /bundles/v7/manifest.zipline.json "; } \
      && ok "$refused: only v7's manifest was fetched, none of its modules" || bad "$refused: under bundles/v7/ the server served: $(echo "$req" | head -3 | tr '\n' ' ')"
    grep -q "$HOST_TAG: the bundle did not load; falling back to the cached last good bundle (last loaded from https://$HOST_ADDR:8443/bundles/v6/" "$C" \
      && grep -q "$HOST_TAG: codeLoadSuccess modules=[0-9]* sequence=6 source=cache" "$C" \
      && ! grep "$HOST_TAG: codeLoadSuccess" "$C" | grep -qv "sequence=6 source=cache" \
      && ok "$refused: the host fell back to the cached last good bundle (v6, from the cache), and loaded nothing else" || bad "$refused: no fall-back after the refusal: $(grep -E 'codeLoad|falling|not load' "$C" | tail -3 | tr '\n' ' ')"
    drive title Attic "${refused}static"; fold "$refused: the screen reads Attic, not Cellar" $?
  else
    bad "$skipped, $refused: not run, v7 was not published"
  fi
  cp "$W3/index.s15" "$W3/site/bundles/index.json" && rm -rf "${W3:?}/site/bundles/v7"
}
if grep -rq 'BRIDGES_METADATA_KEY' "$APP/host-android/src/main/kotlin"; then
  w3_v7_bridged S17 S17b "$(w3_absent_value)" \
    "bridge refused: the bundle needs AbsentBridge@1, which this host does not serve" "a bridge this host does not serve"
else
  skip "S17, S17b: this host predates B4 (no bridge gate in its BundleIndex.kt)"
fi
if [ "${W3_BRIDGED:-0}" = 1 ]; then
  w3_v7_bridged S17c S17d "CiStub@1#$W3_BRIDGE_OTHER_SHAPE" \
    "bridge refused: the bundle was built against another CiStub@1 contract (shape $W3_BRIDGE_OTHER_SHAPE; this host's is $W3_BRIDGE_SHAPE)" \
    "CiStub@1 at another shape than this host's"
else
  skip "S17c, S17d: this host declares no bridge (from before B5a, or its bridged build failed: see the B5 FAIL)"
fi

# MS4-23's R2 (a higher compose level is skipped, a forged manifest is refused): local-maven only,
# where the app is generated and its bundles carry a signed keliver.compose (w3/compose-levels.sh).
if [ "${LIBRARIES:-central}" = local-maven ]; then
  w3_r2_launch(){ launch prod "$EV/logcat-static-$1.txt"; C="$EV/logcat-static-$1.txt"; }
  w3_r2_screen(){ local rc; read_screen title "$2" "$1static" > "$EV/$1-screen.txt" 2>&1; rc=$?; stop_if_hung "$rc"; return "$rc"; }
  # shellcheck disable=SC2034 # read by compose-levels.sh
  W3_URL="https://$HOST_ADDR:8443"
  # shellcheck disable=SC2034 # read by compose-levels.sh
  W3_TAGP="$HOST_TAG: "
  # shellcheck source=compose-levels.sh
  . "$HERE/w3/compose-levels.sh"
  if grep -rq 'compose refused' "$APP/host-android/src/main/kotlin"; then w3_r2_compose
  else skip "R2a, R2a2, R2c: this host has no compose gate (its BundleIndex.kt predates MS4-23)"; fi
fi

# The newest bundle this host has run, for S7, S9 and S9b.
LAST_V=6; LAST_TITLE=Attic

kill "$SERVE_PID" 2>/dev/null; wait "$SERVE_PID" 2>/dev/null; SERVE_PID=""
curl -sf --cacert "$W3_TLS/ca.pem" -m 2 -o /dev/null https://localhost:8443/bundles/index.json \
  && bad "S7: the static server is still answering" || ok "S7: no bundle server is answering"
launch prod "$EV/logcat-static-offline.txt"
grep -q "$HOST_TAG: lookup failed; starting from the cached bundle (last loaded from https://$HOST_ADDR:8443/bundles/v$LAST_V/" "$EV/logcat-static-offline.txt" \
  && grep -q "$HOST_TAG: codeLoadSuccess" "$EV/logcat-static-offline.txt" && ok "S7: offline, the host started from its cached v$LAST_V" || bad "S7: no start from the cache"
drive title "$LAST_TITLE" S7static; fold "S7: $LAST_TITLE offline" $?

# S9 (W4.2): the floor holds on the cache start too. Raise the stored floor above
# the cached newest bundle (as a host that had run a newer bundle would have it), then start
# offline: the cached manifest is refused and nothing runs.
adb -s "$SERIAL" shell am force-stop "$PROD_ID"
adb -s "$SERIAL" shell "run-as $PROD_ID sed -i -E 's/(name=\"highestSequence-[^\"]*\" value=\")[0-9]+/\\19/' shared_prefs/keliver-host.xml"
adb -s "$SERIAL" shell "run-as $PROD_ID cat shared_prefs/keliver-host.xml" > "$EV/w4-prefs-floor9.xml" 2>&1
grep -q 'highestSequence-[^"]*" value="9"' "$EV/w4-prefs-floor9.xml" \
  && ok "S9: the host's stored rollback floor is now 9" || bad "S9: could not set the floor: $(head -c 300 "$EV/w4-prefs-floor9.xml")"
launch prod "$EV/logcat-static-cache-floor.txt"
grep -q "cached bundle refused: rollback refused: sequence $LAST_V is below 9" "$EV/logcat-static-cache-floor.txt" \
  && ok "S9: offline, the cached v$LAST_V was refused below the floor" \
  || bad "S9: no cache refusal: $(grep -E "$HOST_TAG" "$EV/logcat-static-cache-floor.txt" | head -3 | tr '\n' ' ')"
grep -q "$HOST_TAG: codeLoadSuccess" "$EV/logcat-static-cache-floor.txt" && bad "S9: something loaded" || ok "S9: no code loaded"

# S9b (W4.2): the same, with the server UP but failing the lookup on purpose (no
# index, no bundles/latest). The host takes the cache path; the cache is refused,
# so Zipline fetches the last-good manifest from the network, and that fetch is
# held to the floor too: the newest (sequence $LAST_V) is refused against 9. (Before the review
# of W4.2 the Android cache path used an unguarded client, and this loaded v2.)
mv "$W3/site/bundles/index.json" "$W3/index.hidden"
python3 "$HERE/w3/static_https.py" "$W3/site" 8443 "$W3_TLS/server.pem" "$W3_TLS/server.key" "$EV/w3-server-s9b.log" &
SERVE_PID=$!
for _ in $(seq 1 30); do curl -s --cacert "$W3_TLS/ca.pem" -m 2 -o /dev/null https://localhost:8443/bundles/v$LAST_V/manifest.zipline.json && break; sleep 1; done
launch prod "$EV/logcat-static-fallback-floor.txt"
cache_start_after_failed_lookup "$EV/logcat-static-fallback-floor.txt" "https://$HOST_ADDR:8443/bundles/v$LAST_V/" \
  && grep -q "rollback refused: sequence $LAST_V is below 9" "$EV/logcat-static-fallback-floor.txt" \
  && ok "S9b: lookup failed with the server up; the cache and then the network fetch of v$LAST_V were both held to the floor" \
  || bad "S9b: no refusal on the network fallback: $(grep -E "$HOST_TAG" "$EV/logcat-static-fallback-floor.txt" | head -4 | tr '\n' ' ')"
grep -q "^GET /bundles/v$LAST_V/manifest.zipline.json" "$EV/w3-server-s9b.log" \
  && ok "S9b: the host did fetch v$LAST_V's manifest from the network (the guarded path ran)" || bad "S9b: no network fetch of v$LAST_V's manifest"
grep -q "$HOST_TAG: codeLoadSuccess" "$EV/logcat-static-fallback-floor.txt" && bad "S9b: something loaded" || ok "S9b: no code loaded"
kill "$SERVE_PID" 2>/dev/null; wait "$SERVE_PID" 2>/dev/null; SERVE_PID=""
mv "$W3/index.hidden" "$W3/site/bundles/index.json"
mkdir -p "$EV/w3-site" && cp "$W3/site/bundles/index.json" "$EV/w3-site/index.json"

# S9c (W5): the lookup answers, the floor still 9. Every listed bundle is below
# it, so the newest is refused; the fall-back to the cached last good bundle is
# refused on the cache and on its network fetch; the host says the bundle did
# not load. (The fall-back never takes a bundle the floor refuses.)
python3 "$HERE/w3/static_https.py" "$W3/site" 8443 "$W3_TLS/server.pem" "$W3_TLS/server.key" "$EV/w3-server-s9c.log" &
SERVE_PID=$!
for _ in $(seq 1 30); do curl -sf --cacert "$W3_TLS/ca.pem" -m 2 -o /dev/null https://localhost:8443/bundles/index.json && break; sleep 1; done
launch prod "$EV/logcat-static-fallback-refused.txt"
F="$EV/logcat-static-fallback-refused.txt"
grep -q "rollback refused: sequence [0-9]* is below 9" "$F" && grep -q "$HOST_TAG: the bundle did not load; falling back to the cached last good bundle" "$F" \
  && grep -q "cached bundle refused: rollback refused: sequence [0-9]* is below 9" "$F" \
  && ok "S9c: the newest bundle refused below the floor, then the fall-back's cached bundle refused too" \
  || bad "S9c: $(grep -E "$HOST_TAG|codeLoad" "$F" | tail -5 | tr '\n' ' ')"
grep -q "$HOST_TAG: codeLoadSuccess" "$F" && bad "S9c: something loaded" || ok "S9c: no code loaded"
anr_dump /sdcard/s9c.xml "$EV/s9c.xml"; stop_if_hung $?
grep -q 'text="Bundle did not load"' "$EV/s9c.xml" && ok "S9c: the screen says 'Bundle did not load'" || bad "S9c: no 'Bundle did not load' on screen"
kill "$SERVE_PID" 2>/dev/null; wait "$SERVE_PID" 2>/dev/null; SERVE_PID=""
