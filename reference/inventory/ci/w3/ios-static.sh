# Sourced by ci/ios.sh after P7: W3, the static route, with no relay at all.
# Uses ios.sh's APP, STORE, FPUB, UDID, BID, APPB, WORK, EV, HERE, SPID, and
# its ok/bad/launch/reads.
#
# This checkout's keliver-publish writes bundles/ into a directory that a plain
# static HTTPS server (w3/static_https.py) serves. Its certificate is from a
# throwaway CA added to THIS run's simulator only. The host is rebuilt for
# https://localhost:8443, and to declare and bind one app bridge, CiStub@1
# (B5; ci/w3/bridge-stub.sh); nothing else about it changes.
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
# The app was wired by the published 0.3.7 zip, whose signing block writes no
# publish sequence (W4). So first this checkout's keliver-new-publish-target.sh
# upgrades it in place (the 0.3.7 -> current upgrade, on CI); the CLI then signs
# through the store (KELIVER_TOOLS_BIN). device.sh signs with
# KELIVER_SIGNING_KEY_FILE and no store lookup instead.

echo "--- W3 static HTTPS"
W3="$WORK/w3"; mkdir -p "$W3"
# Which keliver-publish and publish-target scaffolder: the zip's own bin/ when it
# ships them (0.3.8 on) and the hosts come from the zip; a CANDIDATE must ship
# them (no fallback). Otherwise this checkout's, in the tools layout.
if [ "${LIBRARIES:-central}" = local-maven ]; then
  # MS4-32 slice 4: the relay kit lm_relay_kit laid out (this checkout's portal-relay in the tools layout).
  PUBLISH="$WORK/relay-kit/bin/keliver-publish"; PUBLISH_TARGET="$(lm_publish_target)"
  [ -x "$PUBLISH" ] && [ -x "$WORK/relay-kit/relay/bin/keliver-publish-jvm" ] \
    && ok "W3: keliver-publish from this checkout's relay kit (local-maven), in the tools layout" \
    || bad "W3: the relay kit has no executable bin/keliver-publish and relay/bin/keliver-publish-jvm"
elif [ "${KELIVER_SCAFFOLD_FROM:-zip}" = zip ] && [ -x "$KP/keliver-publish" ]; then
  PUBLISH="$KP/keliver-publish"; PUBLISH_TARGET="$KP/keliver-new-publish-target.sh"
  ok "W3: keliver-publish and keliver-new-publish-target.sh from the tools $LABEL zip's bin/"
elif [ "${KELIVER_SCAFFOLD_FROM:-zip}" = zip ] && [ -n "${KELIVER_CANDIDATE_SHA256:-}" ]; then
  bad "W3: the candidate zip has no executable bin/keliver-publish"; PUBLISH=""; PUBLISH_TARGET="$KP/keliver-new-publish-target.sh"
else
  PUBLISH="$(bash "$HERE/w3/tools.sh" "$W3/tools" 2> "$EV/w3-tools.log" | tail -1)"; PUBLISH_TARGET="$REPO/scripts/keliver-new-publish-target.sh"
  [ -n "$PUBLISH" ] && [ -x "$PUBLISH" ] && ok "W3: keliver-publish from this checkout, in the tools layout" \
    || { bad "W3: keliver-publish was not built"; tail -20 "$EV/w3-tools.log"; }
fi
bash "$HERE/w3/tls.sh" "$W3/tls" > "$EV/w3-tls.txt" 2>&1 && cp "$W3/tls/ca.pem" "$EV/w3-ca.pem" \
  && xcrun simctl keychain "$UDID" add-root-cert "$W3/tls/ca.pem" \
  && ok "W3: a throwaway CA, trusted by this run's simulator only" || bad "W3: the CA was not installed"

( cd "$APP" && "$PUBLISH_TARGET" ) > "$EV/w3-signing-upgrade.log" 2>&1
if grep -qE '\(signing-0\.3\.[0-9]+\) was replaced by the current one' "$EV/w3-signing-upgrade.log"; then
  ( cd "$APP" && git add build.gradle && git -c user.name=w3 -c user.email=w3@invalid commit -qm "W4: the signing block that signs a publish sequence" ) \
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
  sed -i '' "s/text = \"$1\"/text = \"$2\"/" "$SCREEN" && grep -q "text = \"$2\"" "$SCREEN"
}
w3_publish(){  # $1 label, then extra flags: the CLI, run as a CI job would run it
  local label="$1"; shift
  ( cd "$APP" && "$PUBLISH" . --out "$W3/site" --public-key-file "$STORE/keys/ed25519.pub" "$@" ) > "$EV/w3-publish-$label.log" 2>&1
}
w3_same_modules(){  # $1 $2: v<$1> and v<$2> hold the same module files, byte for byte (W4.3)
  python3 -c 'import os,sys; a,b=sys.argv[1:3]; fa=sorted(f for f in os.listdir(a) if f!="manifest.zipline.json"); fb=sorted(f for f in os.listdir(b) if f!="manifest.zipline.json"); sys.exit(0 if fa and fa==fb and all(open(os.path.join(a,f),"rb").read()==open(os.path.join(b,f),"rb").read() for f in fa) else 1)' \
    "$W3/site/bundles/v$1" "$W3/site/bundles/v$2"
}
w3_signed_sequence(){  # $1 = N: v<N>'s manifest carries keliver.sequence "N" in its signed metadata (W4.1)
  python3 -c 'import json,sys; m=json.load(open(sys.argv[1])); sys.exit(0 if m.get("metadata",{}).get("keliver.sequence")==sys.argv[2] else 1)' \
    "$W3/site/bundles/v$1/manifest.zipline.json" "$1"
}
w3_site(){ ( cd "$W3/site" && find . -type f -exec shasum -a 256 {} + | sort ); }

w3_title Stockroom Depot && w3_publish v1 --init && grep -q "published v1 (sequence 1" "$EV/w3-publish-v1.log" \
  && ok "W3: keliver-publish compiled, verified and wrote $(grep -o 'published v1 ([^)]*)' "$EV/w3-publish-v1.log")" \
  || { bad "W3: publish v1"; tail -20 "$EV/w3-publish-v1.log"; }
cp "$W3/site/bundles/index.json" "$EV/w3-index-v1.json" 2>/dev/null
w3_signed_sequence 1 && ok "W4.1: v1's manifest is signed for sequence 1 (metadata keliver.sequence)" \
  || bad "W4.1: v1's manifest does not carry signed sequence 1"

python3 "$HERE/w3/static_https.py" "$W3/site" 8443 "$W3/tls/server.pem" "$W3/tls/server.key" "$EV/w3-server.log" &
SPID=$!
for _ in $(seq 1 30); do curl -sf --cacert "$W3/tls/ca.pem" -o /dev/null https://localhost:8443/bundles/index.json && break; sleep 1; done
curl -sf --cacert "$W3/tls/ca.pem" -o /dev/null https://localhost:8443/bundles/index.json \
  && ok "W3: the static server answers over HTTPS, trusted through that CA" || bad "W3: the static server did not answer"

CFG="$(find "$APP/host-ios/src/iosMain/kotlin" -name HostConfig.kt | head -1)"
sed -i '' 's|BUNDLE_SERVER: String = "[^"]*"|BUNDLE_SERVER: String = "https://localhost:8443"|' "$CFG"
# B5 (S17c, S17d; ci/w3/bridge-stub.sh): this build also declares and binds the app bridge
# CiStub@1, set from Swift before the host starts (Keliver.shared.bridges). iOSApp.swift is put
# back and CiBridge.kt removed after the build, so later builds are the scaffolded host. Should
# the bridged build fail, that is a FAIL, and the host is built again without the bridge, so the
# rest of the static route still runs. A host from before B5a is built as it is.
. "$HERE/w3/bridge-stub.sh"
w3_host_build(){
  ( cd "$APP" && xcodebuild -project host-ios/iosApp.xcodeproj -scheme iosApp -configuration Debug \
      -sdk iphonesimulator -destination 'generic/platform=iOS Simulator' -derivedDataPath "$WORK/dd" \
      CODE_SIGNING_ALLOWED=NO build ) > "$EV/w3-xcodebuild.log" 2>&1
}
W3_BRIDGED=0; CIB=""; SWIFTAPP="$APP/host-ios/iosApp/iOSApp.swift"
if [ -f "$SWIFTAPP" ] && CIB="$(w3_bridge_stub "$APP/host-ios/src/iosMain/kotlin")"; then
  cp "$SWIFTAPP" "$W3/iOSApp.swift.saved"
  # A host whose App has an init() (NF4: it calls Keliver.shared.start()) gets the line first in
  # it, before the start; an older host gets an init() of its own.
  python3 -c 'import sys; p=sys.argv[1]; s=open(p).read(); a="struct iOSApp: App {\n"; i="    init() {\n"; assert s.count(a)==1; s=s.replace(i,i+"        Keliver.shared.bridges = CiBridgeKt.ciBridges() // CI only (S17c, S17d): before start()\n",1) if s.count(i)==1 else s.replace("import SwiftUI\n","import SwiftUI\nimport KeliverHost\n",1).replace(a,a+"    init() { Keliver.shared.bridges = CiBridgeKt.ciBridges() } // CI only (S17c, S17d)\n\n"); open(p,"w").write(s)' "$SWIFTAPP" \
    && W3_BRIDGED=1 || bad "B5: iOSApp.swift has no 'struct iOSApp: App {': CiStub not declared"
fi
if [ "$W3_BRIDGED" = 1 ] && ! w3_host_build; then
  bad "B5: the host did not build with the app bridge CiStub; building it without"; grep -E '^e: |error:' "$EV/w3-xcodebuild.log" | head
  cp "$EV/w3-xcodebuild.log" "$EV/w3-xcodebuild-bridged.log"; W3_BRIDGED=0
fi
if [ -n "$CIB" ]; then
  cp "$W3/iOSApp.swift.saved" "$SWIFTAPP" && rm -f "$CIB" && ! grep -rqs 'ciBridges' "$APP/host-ios/src" "$APP/host-ios/iosApp" \
    || bad "B5: the scaffolded iOSApp.swift was not put back"
fi
if [ "$W3_BRIDGED" = 1 ] || w3_host_build; then
  ok "W3: the host rebuilt for https://localhost:8443$([ "$W3_BRIDGED" = 1 ] && echo ", declaring and binding the app bridge CiStub@1 (B5)")"
else
  bad "W3: xcodebuild failed"; grep -E '^e: |error:' "$EV/w3-xcodebuild.log" | head
fi
xcrun simctl uninstall "$UDID" "$BID"; xcrun simctl install "$UDID" "$APPB"

launch S2-static
C="$EV/S2-static.console.txt"
grep -q "KeliverHost: loading https://localhost:8443/bundles/v1/manifest.zipline.json (index sequence 1" "$C" && grep -q "codeLoadSuccess" "$C" \
  && ok "S2: signed v1 loaded through bundles/index.json over HTTPS" || bad "S2: v1 did not load from the static server"
reads S2-static Depot && ok "S2: the screen reads 'Depot'" || bad "S2: 'Depot' is not on the screen"
# B5: this host binds the app bridge CiStub@1 before its own services on every load; a binding
# that bound anything else would fail the load.
if [ "$W3_BRIDGED" = 1 ]; then
  grep -q "KeliverHost: bridge: CiStub: binding" "$C" && grep -q "codeLoadSuccess" "$C" \
    && ok "S2: the load ran the app's bridge binding (CiStub), and succeeded" || bad "S2: no CiStub binding before the load: $(grep -E 'bridge|codeLoad' "$C" | head -3 | tr '\n' ' ')"
fi
grep -q "^GET /bundles/index.json 200" "$EV/w3-server.log" && grep -q "^GET /bundles/v1/manifest.zipline.json 200" "$EV/w3-server.log" \
  && ok "S2: the static server served index.json and v1's manifest" || bad "S2: the server log lacks the index or the manifest"

w3_title Depot Warehouse && w3_publish v2 && grep -q "published v2 (sequence 2" "$EV/w3-publish-v2.log" \
  && ok "S4: keliver-publish wrote v2 at sequence 2" || { bad "S4: publish v2"; tail -20 "$EV/w3-publish-v2.log"; }
cp "$W3/site/bundles/index.json" "$EV/w3-index-v2.json" 2>/dev/null
w3_signed_sequence 2 && ok "W4.1: v2's manifest is signed for sequence 2 (metadata keliver.sequence)" \
  || bad "W4.1: v2's manifest does not carry signed sequence 2"
launch S4-static
C="$EV/S4-static.console.txt"
grep -q "loading https://localhost:8443/bundles/v2/manifest.zipline.json (index sequence 2" "$C" && grep -q "codeLoadSuccess" "$C" \
  && ok "S4: the host loaded v2" || bad "S4: v2 did not load"
reads S4-static Warehouse && ok "S4: the screen reads 'Warehouse'" || bad "S4: 'Warehouse' is not on the screen"

# S5: the copy's key from P5 is not this app's. A keliver-publish that knows --expect-sequence refuses before it looks at
# the build: that key did not sign the newest published bundle. An older one (the published tools) refuses the build.
W3_FOREIGN="does not verify"
if [ -n "$("$PUBLISH" --help 2>/dev/null | grep -e --expect-sequence)" ]; then W3_FOREIGN="no key in this app's public key file signed v2's manifest"; fi
printf '%s\n' "$FPUB" > "$W3/foreign.pub"
before="$(w3_site)"
( cd "$APP" && "$PUBLISH" . --out "$W3/site" --skip-build --public-key-file "$W3/foreign.pub" ) > "$EV/w3-publish-foreign-key.log" 2>&1
rc=$?
[ "$rc" = 4 ] && grep -q "REFUSED" "$EV/w3-publish-foreign-key.log" && grep -qF "$W3_FOREIGN" "$EV/w3-publish-foreign-key.log" \
  && [ "$before" = "$(w3_site)" ] \
  && ok "S5: against another app's key the CLI refused (exit 4); the site is byte-identical" \
  || bad "S5: exit $rc, expected '$W3_FOREIGN': $(grep -m1 REFUSED "$EV/w3-publish-foreign-key.log")"

# S6: the newest entry's manifestSha256 is not its manifest's. The host's
# Zipline client refuses the manifest it fetched; since v2 ran before, the host
# falls back to the cached v2 (W5, U2).
cp "$W3/site/bundles/index.json" "$W3/index.good"
python3 -c 'import json,sys; p=sys.argv[1]; i=json.load(open(p)); i["entries"][-1]["manifestSha256"]="0"*64; json.dump(i, open(p,"w"))' \
  "$W3/site/bundles/index.json"
launch S6-pin
C="$EV/S6-pin.console.txt"
grep -q "manifest sha256 mismatch" "$C" && ok "S6: the manifest was refused on its sha256" \
  || bad "S6: no sha256 refusal: $(grep -E 'codeLoad' "$C" | head -2 | tr '\n' ' ')"
grep -q "KeliverHost: the bundle did not load; falling back to the cached last good bundle (last loaded from https://localhost:8443/bundles/v2/" "$C" \
  && grep -q "codeLoadSuccess modules=[0-9]* sequence=2 source=cache" "$C" && ! grep "codeLoadSuccess" "$C" | grep -qv "sequence=2 source=cache" \
  && ok "S6/U2: the host fell back to the cached last good bundle (v2, sequence 2, from the cache), and loaded nothing else" \
  || bad "S6/U2: no fall-back: $(grep -E 'KeliverHost|codeLoad' "$C" | tail -4 | tr '\n' ' ')"
reads S6-pin Warehouse && ok "S6/U2: the screen still reads 'Warehouse' (v2, from the cache)" \
  || bad "S6/U2: 'Warehouse' is not on the screen: $(tr '\n' '|' < "$EV/S6-pin.ocr.txt" | cut -c1-200)"
cp "$W3/index.good" "$W3/site/bundles/index.json"

# S8 (W4.2): the floor rose when v2 ran; the server then offers v1 again, as the
# newest entry (a replayed or rolled-back index). v1's manifest is validly
# signed, but for sequence 1: the host refuses it on the network and does not
# run it; it falls back to the cached v2 (W5).
grep -q "rollback floor raised: 1 -> 2" "$EV/S4-static.console.txt" \
  && ok "S8: running v2 raised the host's rollback floor from 1 to 2" || bad "S8: no floor raise logged at v2"
python3 -c 'import json,sys; p=sys.argv[1]; i=json.load(open(p)); v1=[e for e in i["entries"] if e["version"]==1][0]; i["entries"].append(dict(v1, sequence=max(e["sequence"] for e in i["entries"])+1)); json.dump(i, open(p,"w"))' \
  "$W3/site/bundles/index.json"
launch S8-rollback
C="$EV/S8-rollback.console.txt"
grep -q "rollback refused: sequence 1 is below 2" "$C" && ok "S8: v1 offered again after v2: refused on its signed sequence (1 < 2)" \
  || bad "S8: no rollback refusal: $(grep -E 'codeLoad|loading' "$C" | head -3 | tr '\n' ' ')"
grep -q "falling back to the cached last good bundle" "$C" && grep -q "codeLoadSuccess modules=[0-9]* sequence=2 source=cache" "$C" \
  && ! grep "codeLoadSuccess" "$C" | grep -qv "sequence=2 source=cache" \
  && ok "S8: v1 did not run; the host fell back to the cached v2 (sequence 2, from the cache)" \
  || bad "S8: $(grep -E 'KeliverHost|codeLoad' "$C" | tail -4 | tr '\n' ' ')"
cp "$W3/index.good" "$W3/site/bundles/index.json"

# S10 (W4.3): rollback done right. v1's code goes out AGAIN as a new sequence:
# keliver-publish --republish 1 copies v1's modules, the signing block's
# keliverResign signs the copy for sequence 3 (the key found through the store,
# as for a build; nothing compiled), and it is published as v3. The host, whose
# floor is 2, runs it: the screen reads "Depot" again, and the floor rises to 3.
# A newer keliver-publish also wants the sequence v1 was published as; the published tools' own may not know the flag.
W3_EXPECT=""; if "$PUBLISH" --help 2>&1 | grep -- '--expect-sequence' > /dev/null; then W3_EXPECT="--expect-sequence 1"; fi
# shellcheck disable=SC2086
w3_publish republish-v1 --republish 1 $W3_EXPECT && grep -q "republished v1 as v3 (sequence 3" "$EV/w3-publish-republish-v1.log" \
  && ok "S10: $(grep -o 'republished v1 as v3 ([^)]*)' "$EV/w3-publish-republish-v1.log"), by the app's keliverResign" \
  || { bad "S10: republish v1"; tail -20 "$EV/w3-publish-republish-v1.log"; }
grep -q "Task :compile" "$EV/w3-publish-republish-v1.log" && bad "S10: the republish compiled" || ok "S10: the republish compiled nothing"
cp "$W3/site/bundles/index.json" "$EV/w3-index-v3.json" 2>/dev/null
w3_signed_sequence 3 && ok "W4.3: v3's manifest is signed for sequence 3" || bad "W4.3: v3's manifest does not carry signed sequence 3"
w3_same_modules 1 3 && ok "S10: v3's modules are v1's, byte for byte" || bad "S10: v3's modules differ from v1's"
launch S10-republish
C="$EV/S10-republish.console.txt"
grep -q "loading https://localhost:8443/bundles/v3/manifest.zipline.json (index sequence 3" "$C" && grep -q "codeLoadSuccess" "$C" \
  && ok "S10: the host that had run v2 (floor 2) loaded the republished v1 as v3" \
  || bad "S10: v3 did not load: $(grep -E 'codeLoad|loading|refused' "$C" | head -3 | tr '\n' ' ')"
grep -q "rollback floor raised: 2 -> 3" "$C" && ok "S10: running v3 raised the floor from 2 to 3" || bad "S10: no floor raise logged at v3"
reads S10-republish Depot && ok "S10: v1's code is back: the screen reads 'Depot'" || bad "S10: 'Depot' is not on the screen"

# S11 (W4.4): channels. An edit published to beta only ("Backroom", v4 at
# sequence 4) does not reach this host, which was built for stable: it keeps
# running v3. Hosts hold a bundle to the channels it was SIGNED for, so v4, which S12
# promotes, is signed for both (a tools release from before that has no such option).
W3_SIGNED=(); [ -n "$("$PUBLISH" --help 2>/dev/null | grep -e --signed-channels)" ] && W3_SIGNED=(--signed-channels beta,stable)
w3_title Warehouse Backroom && w3_publish v4-beta --channel beta ${W3_SIGNED[@]+"${W3_SIGNED[@]}"} && grep -q "published v4 (sequence 4, channel beta" "$EV/w3-publish-v4-beta.log" \
  && ok "S11: keliver-publish wrote v4 at sequence 4 on channel beta" || { bad "S11: publish v4 to beta"; tail -20 "$EV/w3-publish-v4-beta.log"; }
launch S11-beta
C="$EV/S11-beta.console.txt"
took_release "$C" "https://localhost:8443/bundles/v3/manifest.zipline.json" 3 ", channel stable" \
  && ! grep -q "bundles/v4/" "$C" && ok "S11: the stable host passed over beta's v4 and loaded v3" \
  || bad "S11: $(grep -E 'loading|codeLoad' "$C" | head -3 | tr '\n' ' ')"
reads S11-beta Depot && ok "S11: the stable host still reads 'Depot'" || bad "S11: 'Depot' is not on the screen"

# S12 (W4.4): promotion. --promote 4 --channel stable adds a second index entry
# for the same v4 (nothing built or signed, no new v<N>/); the host now loads it,
# and its floor rises to 4.
( cd "$APP" && "$PUBLISH" . --out "$W3/site" --public-key-file "$STORE/keys/ed25519.pub" --promote 4 --channel stable ) > "$EV/w3-promote-4.log" 2>&1 \
  && grep -q "promoted sequence 4 (v4) from beta to stable" "$EV/w3-promote-4.log" && ! grep -q "Task :" "$EV/w3-promote-4.log" \
  && ok "S12: v4 promoted from beta to stable; nothing built or signed" || { bad "S12: promote"; tail -20 "$EV/w3-promote-4.log"; }
cp "$W3/site/bundles/index.json" "$EV/w3-index-promoted.json" 2>/dev/null
[ "$(ls "$W3/site/bundles" | grep -c '^v')" = 4 ] && ok "S12: the promotion wrote no new v<N>/" || bad "S12: the bundle directories changed"
launch S12-promoted
C="$EV/S12-promoted.console.txt"
grep -q "loading https://localhost:8443/bundles/v4/manifest.zipline.json (index sequence 4, channel stable" "$C" && grep -q "codeLoadSuccess" "$C" \
  && ok "S12: the stable host loaded the promoted v4" || bad "S12: v4 did not load: $(grep -E 'loading|codeLoad|refused' "$C" | head -3 | tr '\n' ' ')"
grep -q "rollback floor raised: 3 -> 4" "$C" && ok "S12: running v4 raised the floor from 3 to 4" || bad "S12: no floor raise logged at v4"
reads S12-promoted Backroom && ok "S12: after the promotion the screen reads 'Backroom'" || bad "S12: 'Backroom' is not on the screen"
# S13 (W4.5): a staged rollout at 0%. v5 ("Loft") is in the index on stable,
# but no install's bucket is below 0, so this host stays on v4.
w3_title Backroom Loft && w3_publish v5-rollout0 --rollout 0 && grep -q "published v5 (sequence 5, channel stable" "$EV/w3-publish-v5-rollout0.log" \
  && python3 -c 'import json,sys; e=json.load(open(sys.argv[1]))["entries"][-1]; sys.exit(0 if e["sequence"]==5 and {k:v for k,v in e["constraints"].items() if k not in sys.argv[2].split()}=={"rollout":0} else 1)' "$W3/site/bundles/index.json" "$W3_KEEP" \
  && ok "S13: keliver-publish wrote v5 at sequence 5 with constraints.rollout 0" || { bad "S13: publish v5 at rollout 0"; tail -20 "$EV/w3-publish-v5-rollout0.log"; }
launch rollout0
C="$EV/rollout0.console.txt"
took_release "$C" "https://localhost:8443/bundles/v4/manifest.zipline.json" 4 \
  && ok "S13: at rollout 0 the host passed over v5 and loaded v4" || bad "S13: at rollout 0 the host passed over v5 and loaded v4: $(grep -E 'loading|codeLoad|refused|index' "$C" | head -3 | tr '\n' ' ')"
grep -q "bundles/v5/" "$C" && bad "S13: the host asked for v5" || ok "S13: the host never asked for v5"
reads rollout0 Backroom && ok "S13: the screen still reads Backroom" || bad "S13: the screen still reads Backroom: 'Backroom' is not on the screen"

# S14 (W4.5): the rollout raised to 100% (an index edit; no key, no build): v5 reaches the host.
( cd "$APP" && "$PUBLISH" . --out "$W3/site" --set-rollout 5 --rollout 100 ) > "$EV/w3-rollout-100.log" 2>&1 \
  && grep -q "rollout 0 -> 100%" "$EV/w3-rollout-100.log" && ok "S14: --set-rollout 5 --rollout 100 (no key)" \
  || { bad "S14: set the rollout"; tail -10 "$EV/w3-rollout-100.log"; }
launch rollout100
C="$EV/rollout100.console.txt"
grep -q "loading https://localhost:8443/bundles/v5/manifest.zipline.json (index sequence 5," "$C" && grep -q "codeLoadSuccess" "$C" \
  && ok "S14: at rollout 100 the host loaded v5" || bad "S14: at rollout 100 the host loaded v5: $(grep -E 'loading|codeLoad|refused|index' "$C" | head -3 | tr '\n' ' ')"
grep -q "rollback floor raised: 4 -> 5" "$C" && ok "S14: running v5 raised the floor from 4 to 5" || bad "S14: no floor raise logged at v5"
reads rollout100 Loft && ok "S14: the screen reads Loft" || bad "S14: the screen reads Loft: 'Loft' is not on the screen"

# S14b (W4.5): halting the rollout (back to 0) stops new installs, but this host
# has run v5: its floor is 5, and a rollout gates only sequences above the floor.
( cd "$APP" && "$PUBLISH" . --out "$W3/site" --set-rollout 5 --rollout 0 ) > "$EV/w3-rollout-halt.log" 2>&1 \
  && grep -q "rollout 100 -> 0% (halted" "$EV/w3-rollout-halt.log" && ok "S14b: the rollout of v5 halted (0)" \
  || { bad "S14b: halt the rollout"; tail -10 "$EV/w3-rollout-halt.log"; }
launch rollout-halted
C="$EV/rollout-halted.console.txt"
took_release "$C" "https://localhost:8443/bundles/v5/manifest.zipline.json" 5 \
  && ok "S14b: halted, the host that ran v5 still loads it" || bad "S14b: halted, the host that ran v5 still loads it: $(grep -E 'loading|codeLoad|refused|index' "$C" | head -3 | tr '\n' ' ')"
grep -q "refused" "$C" && bad "S14b: something was refused" || ok "S14b: nothing was refused"
reads rollout-halted Loft && ok "S14b: the screen still reads Loft" || bad "S14b: the screen still reads Loft: 'Loft' is not on the screen"

# S15 (W4.5): a host-version gate. v6 ("Attic") needs host version 999; this host
# is version 1 (versionCode / CFBundleVersion), so it skips v6 and stays on v5.
w3_title Loft Attic && w3_publish v6-gated --min-host-version 999 && grep -q "published v6 (sequence 6, channel stable" "$EV/w3-publish-v6-gated.log" \
  && python3 -c 'import json,sys; e=json.load(open(sys.argv[1]))["entries"][-1]; sys.exit(0 if e["sequence"]==6 and {k:v for k,v in e["constraints"].items() if k not in sys.argv[2].split()}=={"minHostVersion":999} else 1)' "$W3/site/bundles/index.json" "$W3_KEEP" \
  && ok "S15: keliver-publish wrote v6 with constraints.minHostVersion 999" || { bad "S15: publish v6"; tail -20 "$EV/w3-publish-v6-gated.log"; }
cp "$W3/site/bundles/index.json" "$EV/w3-index-w45.json" 2>/dev/null
launch gated
C="$EV/gated.console.txt"
took_release "$C" "https://localhost:8443/bundles/v5/manifest.zipline.json" 5 \
  && ok "S15: the host (version 1) skipped v6 and loaded v5" || bad "S15: the host (version 1) skipped v6 and loaded v5: $(grep -E 'loading|codeLoad|refused|index' "$C" | head -3 | tr '\n' ' ')"
grep -q "host version 1," "$C" && ok "S15: the host checked the entries against its version, 1" || bad "S15: the lookup did not name host version 1"
grep -q "bundles/v6/" "$C" && bad "S15: the host asked for v6" || ok "S15: the host never asked for v6"
reads gated Loft && ok "S15: the screen still reads Loft" || bad "S15: the screen still reads Loft: 'Loft' is not on the screen"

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
launch caps-missing
C="$EV/caps-missing.console.txt"
took_release "$C" "https://localhost:8443/bundles/v5/manifest.zipline.json" 5 \
  && ok "S16: v6 needs a capability this host lacks: skipped, v5 loaded" || bad "S16: v6 needs a capability this host lacks: $(grep -E 'loading|codeLoad|refused|index' "$C" | head -3 | tr '\n' ' ')"
grep -q "bundles/v6/" "$C" && bad "S16: the host asked for v6" || ok "S16: the host never asked for v6"
reads caps-missing Loft && ok "S16: the screen still reads Loft" || bad "S16: the screen still reads Loft: 'Loft' is not on the screen"
cp "$W3/index.s15" "$W3/site/bundles/index.json"
w3_caps HostSqlDriver@1 && cp "$W3/site/bundles/index.json" "$EV/w3-index-s16-met.json" \
  && ok "S16b: v6's entry now requires HostSqlDriver@1 and nothing else gates it" || bad "S16b: could not edit the index"
launch caps-met
C="$EV/caps-met.console.txt"
grep -q "loading https://localhost:8443/bundles/v6/manifest.zipline.json (index sequence 6," "$C" && grep -q "codeLoadSuccess" "$C" \
  && ok "S16b: v6 needs a capability this host provides: loaded" || bad "S16b: v6 needs a capability this host provides: $(grep -E 'loading|codeLoad|refused|index' "$C" | head -3 | tr '\n' ' ')"
reads caps-met Attic && ok "S16b: the screen reads Attic" || bad "S16b: the screen reads Attic: 'Attic' is not on the screen"
cp "$W3/index.s15" "$W3/site/bundles/index.json"

# S17 (B4; docs/BRIDGE_CODEGEN_DESIGN.md, "B5" §4): a bundle that declares a bridge this host does
# not serve, as android-static.sh does: v7 ("Cellar") with keliver.bridges=AbsentBridge@1 in its
# signed metadata is skipped at lookup (v6 is edited as in S16b, so it is the one taken); S17b,
# with the index lying about it, it is refused from the signed manifest and the host falls back
# to the cached v6. v7 and its entry are removed afterwards. A host from before B4 has no bridge
# gate: skipped. S17c, S17d (B5 §4, the third scenario): the same with CiStub@1, a bridge this
# host serves, at another shape than the one it declares; a host from before B5a: skipped.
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
    launch "bridge-skipped-$skipped"
    C="$EV/bridge-skipped-$skipped.console.txt"
    took_release "$C" "https://localhost:8443/bundles/v6/manifest.zipline.json" 6 \
      && ok "$skipped: v7 needs $what: skipped, v6 loaded" || bad "$skipped: v7 needs $what: $(grep -E 'loading|codeLoad|refused|index' "$C" | head -3 | tr '\n' ' ')"
    req="$(w3_v7_requests "$n0")"
    { [ -z "$req" ] && ! grep -q "bundles/v7/" "$C"; } && ok "$skipped: nothing under bundles/v7/ was asked for (the server's log and the host's)" || bad "$skipped: v7 was asked for: $(echo "$req" | head -2 | tr '\n' ' ')"
    reads "bridge-skipped-$skipped" Attic && ok "$skipped: the screen still reads Attic" || bad "$skipped: the screen still reads Attic: 'Attic' is not on the screen"
    python3 -c 'import json,sys; p=sys.argv[1]; i=json.load(open(p)); e=[x for x in i["entries"] if x["sequence"]==7][0]; e["constraints"].pop("bridges"); e["constraints"] or e.pop("constraints"); json.dump(i,open(p,"w"))' \
      "$W3/site/bundles/index.json" && cp "$W3/site/bundles/index.json" "$EV/w3-index-$refused.json" \
      && ok "$refused: v7's entry no longer says it needs a bridge" || bad "$refused: could not edit the index"
    n0="$(wc -l < "$EV/w3-server.log")"
    launch "bridge-refused-$refused"
    C="$EV/bridge-refused-$refused.console.txt"
    grep -q "loading https://localhost:8443/bundles/v7/manifest.zipline.json (index sequence 7," "$C" \
      && grep -qF "$refusal" "$C" \
      && ok "$refused: v7's signed manifest needs $what: refused" || bad "$refused: v7 refused from its signed metadata: $(grep -E 'loading|codeLoad|refused|falling' "$C" | head -4 | tr '\n' ' ')"
    req="$(w3_v7_requests "$n0")"
    { echo "$req" | grep -q "^GET /bundles/v7/manifest.zipline.json " && ! echo "$req" | grep -qv "^GET /bundles/v7/manifest.zipline.json "; } \
      && ok "$refused: only v7's manifest was fetched, none of its modules" || bad "$refused: under bundles/v7/ the server served: $(echo "$req" | head -3 | tr '\n' ' ')"
    grep -q "KeliverHost: the bundle did not load; falling back to the cached last good bundle (last loaded from https://localhost:8443/bundles/v6/" "$C" \
      && grep -q "codeLoadSuccess modules=[0-9]* sequence=6 source=cache" "$C" && ! grep "codeLoadSuccess" "$C" | grep -qv "sequence=6 source=cache" \
      && ok "$refused: the host fell back to the cached last good bundle (v6, from the cache), and loaded nothing else" || bad "$refused: no fall-back after the refusal: $(grep -E 'codeLoad|falling|not load' "$C" | tail -3 | tr '\n' ' ')"
    reads "bridge-refused-$refused" Attic && ok "$refused: the screen reads Attic, not Cellar" || bad "$refused: the screen reads Attic: 'Attic' is not on the screen"
  else
    bad "$skipped, $refused: not run, v7 was not published"
  fi
  cp "$W3/index.s15" "$W3/site/bundles/index.json" && rm -rf "${W3:?}/site/bundles/v7"
}
if grep -rq 'BRIDGES_METADATA_KEY' "$APP/host-ios/src/iosMain/kotlin"; then
  w3_v7_bridged S17 S17b "$(w3_absent_value)" \
    "bridge refused: the bundle needs AbsentBridge@1, which this host does not serve" "a bridge this host does not serve"
else
  echo "  SKIP  S17, S17b: this host predates B4 (no bridge gate in its BundleIndex.kt); not counted"
fi
if [ "$W3_BRIDGED" = 1 ]; then
  w3_v7_bridged S17c S17d "CiStub@1#$W3_BRIDGE_OTHER_SHAPE" \
    "bridge refused: the bundle was built against another CiStub@1 contract (shape $W3_BRIDGE_OTHER_SHAPE; this host's is $W3_BRIDGE_SHAPE)" \
    "CiStub@1 at another shape than this host's"
else
  echo "  SKIP  S17c, S17d: this host declares no bridge (from before B5a, or its bridged build failed: see the B5 FAIL); not counted"
fi

# MS4-23's R2 (a higher compose level is skipped, a forged manifest is refused): local-maven only,
# where the app is generated and its bundles carry a signed keliver.compose (w3/compose-levels.sh).
if [ "${LIBRARIES:-central}" = local-maven ]; then
  w3_r2_launch(){ launch "$1"; C="$EV/$1.console.txt"; }
  w3_r2_screen(){ reads "$1" "$2"; }
  # shellcheck disable=SC2034 # read by compose-levels.sh
  W3_URL="https://localhost:8443"
  # shellcheck disable=SC2034 # read by compose-levels.sh
  W3_TAGP="KeliverHost: "
  # shellcheck source=compose-levels.sh
  . "$HERE/w3/compose-levels.sh"
  if grep -rq 'compose refused' "$APP/host-ios/src/iosMain/kotlin"; then w3_r2_compose
  else echo "  SKIP  R2a, R2a2, R2c: this host has no compose gate (its BundleIndex.kt predates MS4-23); not counted"; fi
fi

# The newest bundle this host has run, for S7, S9 and S9b.
LAST_V=6; LAST_TITLE=Attic

kill "$SPID" 2>/dev/null; wait "$SPID" 2>/dev/null; SPID=""
curl -sf --cacert "$W3/tls/ca.pem" -m 2 -o /dev/null https://localhost:8443/bundles/index.json \
  && bad "S7: the static server is still answering" || ok "S7: no bundle server is answering"
launch S7-static
C="$EV/S7-static.console.txt"
grep -q "lookup failed; starting from the cached bundle (last loaded from https://localhost:8443/bundles/v$LAST_V/" "$C" \
  && grep -q "codeLoadSuccess" "$C" && ok "S7: offline, the host started from its cached v$LAST_V" || bad "S7: no start from the cache"
reads S7-static "$LAST_TITLE" && ok "S7: the screen reads '$LAST_TITLE' offline" || bad "S7: '$LAST_TITLE' is not on the screen"

# S9 (W4.2): the floor holds on the cache start too. Raise the stored floor above
# the cached newest bundle (as a host that had run a newer bundle would have it), then start
# offline: the cached manifest is refused and nothing runs.
FLOOR_KEY="keliver.highestSequence-keliver-production-$(printf '%s' "$PUB" | tr 'A-F' 'a-f' | cut -c1-16)"
xcrun simctl terminate "$UDID" "$BID" >/dev/null 2>&1
# The app's own domain lives in its data container: `defaults write <bundle id>`
# from simctl spawn writes the simulator user's domain instead, which the app
# never reads (that is how S9 first failed, in run 37742935620). Writing by path
# through the simulator's defaults keeps cfprefsd coherent with what the app sees.
PREFS="$(xcrun simctl get_app_container "$UDID" "$BID" data)/Library/Preferences/$BID"
xcrun simctl spawn "$UDID" defaults write "$PREFS" "$FLOOR_KEY" -int 9
[ "$(xcrun simctl spawn "$UDID" defaults read "$PREFS" "$FLOOR_KEY" 2>/dev/null)" = 9 ] \
  && ok "S9: the host's stored rollback floor is now 9 (in its container's preferences)" || bad "S9: could not set the floor ($PREFS $FLOOR_KEY)"
launch S9-cache-floor
C="$EV/S9-cache-floor.console.txt"
grep -q "cached bundle refused: rollback refused: sequence $LAST_V is below 9" "$C" && ok "S9: offline, the cached v$LAST_V was refused below the floor" \
  || bad "S9: no cache refusal: $(grep -E 'codeLoad|cached|lookup' "$C" | head -3 | tr '\n' ' ')"
grep -q "codeLoadSuccess" "$C" && bad "S9: something loaded" || ok "S9: no code loaded"

# S9b (W4.2): the same, with the server UP but failing the lookup on purpose (no
# index, no bundles/latest). The host takes the cache path; the cache is refused,
# so Zipline fetches the last-good manifest from the network, and that fetch is
# held to the floor too: the newest (sequence $LAST_V) is refused against 9.
mv "$W3/site/bundles/index.json" "$W3/index.hidden"
python3 "$HERE/w3/static_https.py" "$W3/site" 8443 "$W3/tls/server.pem" "$W3/tls/server.key" "$EV/w3-server-s9b.log" &
SPID=$!
for _ in $(seq 1 30); do curl -s --cacert "$W3/tls/ca.pem" -m 2 -o /dev/null https://localhost:8443/bundles/v$LAST_V/manifest.zipline.json && break; sleep 1; done
launch S9b-fallback-floor
C="$EV/S9b-fallback-floor.console.txt"
cache_start_after_failed_lookup "$C" "https://localhost:8443/bundles/v$LAST_V/" && grep -q "rollback refused: sequence $LAST_V is below 9" "$C" \
  && ok "S9b: lookup failed with the server up; the cache and then the network fetch of v$LAST_V were both held to the floor" \
  || bad "S9b: no refusal on the network fallback: $(grep -E 'codeLoad|cached|lookup|refused' "$C" | head -4 | tr '\n' ' ')"
grep -q "^GET /bundles/v$LAST_V/manifest.zipline.json" "$EV/w3-server-s9b.log" \
  && ok "S9b: the host did fetch v$LAST_V's manifest from the network (the guarded path ran)" || bad "S9b: no network fetch of v$LAST_V's manifest"
grep -q "codeLoadSuccess" "$C" && bad "S9b: something loaded" || ok "S9b: no code loaded"
kill "$SPID" 2>/dev/null; wait "$SPID" 2>/dev/null; SPID=""
mv "$W3/index.hidden" "$W3/site/bundles/index.json"
mkdir -p "$EV/w3-site" && cp "$W3/site/bundles/index.json" "$EV/w3-site/index.json"

# S9c (W5): the lookup answers, the floor still 9. Every listed bundle is below
# it, so the newest is refused; the fall-back to the cached last good bundle is
# refused on the cache and on its network fetch; the host says the bundle did
# not load. (The fall-back never takes a bundle the floor refuses.)
python3 "$HERE/w3/static_https.py" "$W3/site" 8443 "$W3/tls/server.pem" "$W3/tls/server.key" "$EV/w3-server-s9c.log" &
SPID=$!
for _ in $(seq 1 30); do curl -sf --cacert "$W3/tls/ca.pem" -m 2 -o /dev/null https://localhost:8443/bundles/index.json && break; sleep 1; done
launch S9c-fallback-refused
C="$EV/S9c-fallback-refused.console.txt"
grep -q "rollback refused: sequence [0-9]* is below 9" "$C" && grep -q "KeliverHost: the bundle did not load; falling back to the cached last good bundle" "$C" \
  && grep -q "cached bundle refused: rollback refused: sequence [0-9]* is below 9" "$C" \
  && ok "S9c: the newest bundle refused below the floor, then the fall-back's cached bundle refused too" \
  || bad "S9c: $(grep -E 'KeliverHost|codeLoad' "$C" | tail -5 | tr '\n' ' ')"
grep -q "codeLoadSuccess" "$C" && bad "S9c: something loaded" || ok "S9c: no code loaded"
reads S9c-fallback-refused "Bundle did not load" && ok "S9c: the screen says 'Bundle did not load'" \
  || bad "S9c: no 'Bundle did not load': $(tr '\n' '|' < "$EV/S9c-fallback-refused.ocr.txt" | cut -c1-200)"
kill "$SPID" 2>/dev/null; wait "$SPID" 2>/dev/null; SPID=""
