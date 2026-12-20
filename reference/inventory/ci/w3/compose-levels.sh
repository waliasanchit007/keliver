# shellcheck shell=bash
# MS4-23's R2 scenarios (docs/MS4_PLAN.md, "MS4-23's remainder after PR #404"; design
# docs/COMPOSE_GENERATOR_DESIGN.md section 33), on the local-maven route only: SOURCED by
# ci/w3/android-static.sh and ci/w3/ios-static.sh after S17d and before S7 (the site's index is
# index.s15 again, v7 is gone, the static server is up). The route's app is generated, so every
# bundle it publishes carries a signed keliver.compose and its index entry the same as
# constraints.compose; the host declares exactly those levels (HostFeatures.kt).
#   R2a  v7 ("Cellar") is published as it is, then its entry's compose requirement is raised by one
#        level in every group, above what the host declares: the lookup skips it, nothing under
#        bundles/v7/ is asked for, and the host stays on the previous bundle (v6, "Attic").
#        R2a's skip logs nothing, so R2a alone could pass for some other reason; what pins its cause is
#        that R2a2 and R2c, with the entry honest, DO pick v7 ("loading .../v7/manifest.zipline.json
#        (index sequence 7,").
#   R2a2 the index honest (v7's entry keeps its constraints.compose, so the lookup picks v7: a
#        generated-only host skips an entry WITHOUT one, MS4-32 R1, so the entry cannot be silenced)
#        and v7's manifest asking for one level more (edited after signing; the index's manifestSha256
#        follows the edit so the sha check passes): the host reads the requirement from the manifest
#        BEFORE verifying it, refuses it ("compose refused: the bundle needs ..."), fetches no module
#        and falls back to the cached v6.
#   R2c  a forged manifest: v7's manifest edited after signing in a way no compose check reads (one
#        extra metadata entry), the index's manifestSha256 following the edit: the host fetches the
#        manifest, verifies its signature and refuses it (codeLoadFailed ... signature), loads
#        nothing of v7 and falls back to the cached v6.
#   R2b  a missing app-component level (MS4-32 slice 3b): only v7's manifest raised to 100@N+1, N read
#        from v7's honest manifest (the host declares 100@N): the host refuses it ("compose refused: the
#        bundle needs 100@N+1; this host has level N"), fetching only v7's manifest, and stays on the
#        cached v6. Runs after R2a2, on both platforms.
# The platform's script defines before sourcing this: w3_r2_launch <label> (launches the host once
# and sets C to its console or log file), w3_r2_screen <label> <text> (0 when the screen reads
# <text>), w3_caps, W3_URL (the static server as the host sees it) and W3_TAGP (the host's log prefix).
# Uses W3, APP, EV, HERE, ok/bad/skip-less echo, took_release, w3_title, w3_publish.

w3_r2_v7_requests(){  # the static server's requests under bundles/v7/ since line $1 of its log
  tail -n +"$(( $1 + 1 ))" "$EV/w3-server.log" | grep -E "^GET /bundles/v7/" || true
}
w3_r2_index(){  # $1 = a python statement block over i (the index) and e (v7's entry); the index is rewritten
  python3 -c 'import json,sys,hashlib; p=sys.argv[1]; i=json.load(open(p)); e=[x for x in i["entries"] if x["sequence"]==7][0]
exec(sys.argv[2]); json.dump(i,open(p,"w"))' "$W3/site/bundles/index.json" "$1"
}
w3_r2_manifest(){  # $1 = a python statement block over m (v7's manifest); the file is rewritten and v7's entry's sha follows
  python3 -c 'import json,sys,hashlib; ip,mp=sys.argv[1:3]; m=json.load(open(mp))
exec(sys.argv[3]); open(mp,"w").write(json.dumps(m)); i=json.load(open(ip)); e=[x for x in i["entries"] if x["sequence"]==7][0]
e["manifestSha256"]=hashlib.sha256(open(mp,"rb").read()).hexdigest(); json.dump(i,open(ip,"w"))' \
    "$W3/site/bundles/index.json" "$W3/site/bundles/v7/manifest.zipline.json" "$1"
}

# R2b's edit of v7's manifest (a python block over m, for w3_r2_manifest): key 100's level plus one, every other item as it
# was. compose-levels-test.sh runs this very text.
W3_R2B_EDIT='v=m["metadata"]["keliver.compose"]; assert any(x.split("@")[0]=="100" for x in v.split(",")), "no key 100 in keliver.compose"; m["metadata"]["keliver.compose"]=",".join((x.split("@")[0]+"@"+str(int(x.split("@")[1])+1)) if x.split("@")[0]=="100" else x for x in v.split(","))'
# Key 100's level in a manifest file (empty when the manifest names no key 100).
w3_r2_level_of_100(){
  python3 -c 'import json,sys; v=json.load(open(sys.argv[1]))["metadata"]["keliver.compose"]; k=[x.split("@")[1] for x in v.split(",") if x.split("@")[0]=="100"]; print(k[0] if k else "")' "$1"
}

w3_r2_compose(){
  local V7="" n0 req C
  w3_title Attic Cellar && w3_publish v7-r2 && grep -q "published v7 (sequence 7, channel stable" "$EV/w3-publish-v7-r2.log" \
    && python3 -c 'import json,sys; i=json.load(open(sys.argv[1])); e=[x for x in i["entries"] if x["sequence"]==7][0]; m=json.load(open(sys.argv[2])); c=e.get("constraints",{}).get("compose"); sys.exit(0 if c and m.get("metadata",{}).get("keliver.compose") else 1)' \
      "$W3/site/bundles/index.json" "$W3/site/bundles/v7/manifest.zipline.json" \
    && V7=1 && ok "R2: v7's signed manifest carries keliver.compose ($(python3 -c 'import json,sys; print(json.load(open(sys.argv[1]))["metadata"]["keliver.compose"])' "$W3/site/bundles/v7/manifest.zipline.json")) and its entry constraints.compose" \
    || { bad "R2: v7 was not published with a signed keliver.compose and constraints.compose (is the app generated?)"; tail -20 "$EV/w3-publish-v7-r2.log"; }
  w3_title Cellar Attic || bad "R2: the screen's title was not put back to Attic"
  if [ -z "$V7" ]; then
    bad "R2a, R2a2, R2c: not run, v7 was not published"
    # A half-succeeded publish: the site as S17d left it (index.s15, no v7/), so what follows sees none of it.
    cp "$W3/index.s15" "$W3/site/bundles/index.json"; rm -rf "${W3:?}/site/bundles/v7"
    return 0
  fi
  cp "$W3/site/bundles/v7/manifest.zipline.json" "$W3/v7-manifest.honest"
  cp "$W3/site/bundles/index.json" "$W3/index.r2-honest"
  # v6 (what the host last ran) is the one it can take, as in S16b and S17.
  w3_caps HostSqlDriver@1 && w3_r2_index 'for k in e["constraints"]["compose"]: e["constraints"]["compose"][k] += 1' \
    && cp "$W3/site/bundles/index.json" "$EV/w3-index-r2a.json" && ok "R2a: v7's entry now needs every generated group one level above what the host declares" || bad "R2a: could not edit the index"
  n0="$(wc -l < "$EV/w3-server.log")"
  w3_r2_launch r2a
  took_release "$C" "$W3_URL/bundles/v6/manifest.zipline.json" 6 \
    && ok "R2a: v7 needs a higher level than the host declares: skipped, v6 loaded" || bad "R2a: v7 needs a higher level: $(grep -E 'loading|codeLoad|refused|index' "$C" | head -3 | tr '\n' ' ')"
  req="$(w3_r2_v7_requests "$n0")"
  { [ -z "$req" ] && ! grep -q "bundles/v7/" "$C"; } && ok "R2a: nothing under bundles/v7/ was asked for (the server's log and the host's)" || bad "R2a: v7 was asked for: $(echo "$req" | head -2 | tr '\n' ' ')"
  w3_r2_screen r2a Attic && ok "R2a: the screen still reads Attic" || bad "R2a: the screen does not read Attic"

  # R2a2: the index is honest (the host picks v7); v7's own manifest asks for one level more.
  cp "$W3/index.r2-honest" "$W3/site/bundles/index.json" && w3_caps HostSqlDriver@1 \
    && w3_r2_manifest 'v=m["metadata"]["keliver.compose"]; m["metadata"]["keliver.compose"]=",".join(x.split("@")[0]+"@"+str(int(x.split("@")[1])+1) for x in v.split(","))' \
    && cp "$W3/site/bundles/index.json" "$EV/w3-index-r2a2.json" && cp "$W3/site/bundles/v7/manifest.zipline.json" "$EV/w3-v7-manifest-r2a2.json" \
    && ok "R2a2: v7's entry is honest (the lookup picks it), and v7's manifest asks for one level more in every group (sha follows)" || bad "R2a2: could not edit the index and the manifest"
  n0="$(wc -l < "$EV/w3-server.log")"
  w3_r2_launch r2a2
  grep -q "loading $W3_URL/bundles/v7/manifest.zipline.json (index sequence 7," "$C" \
    && grep -qE "compose refused: the bundle needs [0-9a-z]+@[0-9]+; this host has level [0-9]+" "$C" \
    && ok "R2a2: the host read v7's requirement from its manifest and refused it" || bad "R2a2: no compose refusal: $(grep -E 'loading|codeLoad|refused|falling' "$C" | head -4 | tr '\n' ' ')"
  req="$(w3_r2_v7_requests "$n0")"
  { echo "$req" | grep -q "^GET /bundles/v7/manifest.zipline.json " && ! echo "$req" | grep -qv "^GET /bundles/v7/manifest.zipline.json "; } \
    && ok "R2a2: only v7's manifest was fetched, none of its modules" || bad "R2a2: under bundles/v7/ the server served: $(echo "$req" | head -3 | tr '\n' ' ')"
  grep -q "${W3_TAGP}the bundle did not load; falling back to the cached last good bundle (last loaded from $W3_URL/bundles/v6/" "$C" \
    && grep -q "codeLoadSuccess modules=[0-9]* sequence=6 source=cache" "$C" && ! grep "codeLoadSuccess" "$C" | grep -qv "sequence=6 source=cache" \
    && ok "R2a2: the host fell back to the cached last good bundle (v6, from the cache), and loaded nothing else" || bad "R2a2: no fall-back after the refusal: $(grep -E 'codeLoad|falling|not load' "$C" | tail -3 | tr '\n' ' ')"
  w3_r2_screen r2a2 Attic && ok "R2a2: the screen reads Attic, not Cellar" || bad "R2a2: the screen does not read Attic"

  # R2b (MS4-32 slice 3b): the app component's level. The host declares 100@N (HostFeatures.kt, from the app's own generated
  # composeui ComposeApi); the index stays honest (the lookup picks v7) and v7's manifest, edited after signing, asks for
  # 100@N+1 and nothing else raised. N is what v7's honest manifest says about key 100: the app lock's level, which the bundle
  # was compiled against and the host declares from the same generated constant.
  N100="$(w3_r2_level_of_100 "$W3/v7-manifest.honest")"
  cp "$W3/index.r2-honest" "$W3/site/bundles/index.json" && cp "$W3/v7-manifest.honest" "$W3/site/bundles/v7/manifest.zipline.json" && w3_caps HostSqlDriver@1 \
    && [ -n "$N100" ] \
    && w3_r2_manifest "$W3_R2B_EDIT" \
    && cp "$W3/site/bundles/index.json" "$EV/w3-index-r2b.json" && cp "$W3/site/bundles/v7/manifest.zipline.json" "$EV/w3-v7-manifest-r2b.json" \
    && ok "R2b: v7's entry is honest (the lookup picks it), and v7's manifest asks for 100@$((N100 + 1)), the app component's level plus one, in no other group (sha follows)" \
    || bad "R2b: could not edit the manifest (does v7's keliver.compose name key 100? '${N100:-none}')"
  n0="$(wc -l < "$EV/w3-server.log")"
  w3_r2_launch r2b
  grep -q "loading $W3_URL/bundles/v7/manifest.zipline.json (index sequence 7," "$C" \
    && grep -qF "compose refused: the bundle needs 100@$((N100 + 1)); this host has level $N100" "$C" \
    && ok "R2b: the host read v7's requirement from its manifest and refused it: the bundle needs 100@$((N100 + 1)); this host has level $N100" \
    || bad "R2b: no refusal naming key 100: $(grep -E 'loading|codeLoad|refused|falling' "$C" | head -4 | tr '\n' ' ')"
  req="$(w3_r2_v7_requests "$n0")"
  { echo "$req" | grep -q "^GET /bundles/v7/manifest.zipline.json " && ! echo "$req" | grep -qv "^GET /bundles/v7/manifest.zipline.json "; } \
    && ok "R2b: only v7's manifest was fetched, none of its modules" || bad "R2b: under bundles/v7/ the server served: $(echo "$req" | head -3 | tr '\n' ' ')"
  grep -q "${W3_TAGP}the bundle did not load; falling back to the cached last good bundle (last loaded from $W3_URL/bundles/v6/" "$C" \
    && grep -q "codeLoadSuccess modules=[0-9]* sequence=6 source=cache" "$C" && ! grep "codeLoadSuccess" "$C" | grep -qv "sequence=6 source=cache" \
    && ok "R2b: the host fell back to the cached last good bundle (v6, from the cache), and loaded nothing else" || bad "R2b: no fall-back after the refusal: $(grep -E 'codeLoad|falling|not load' "$C" | tail -3 | tr '\n' ' ')"
  w3_r2_screen r2b Attic && ok "R2b: the screen reads Attic, not Cellar" || bad "R2b: the screen does not read Attic"

  # R2c: the honest v7 again, then forged: one metadata entry added after signing; the sha follows.
  cp "$W3/index.r2-honest" "$W3/site/bundles/index.json" && cp "$W3/v7-manifest.honest" "$W3/site/bundles/v7/manifest.zipline.json" && w3_caps HostSqlDriver@1 \
    && w3_r2_manifest 'm["metadata"]["ci.forged"]="1"' \
    && cp "$W3/site/bundles/index.json" "$EV/w3-index-r2c.json" && cp "$W3/site/bundles/v7/manifest.zipline.json" "$EV/w3-v7-manifest-r2c.json" \
    && ok "R2c: v7's manifest was edited after signing (metadata ci.forged), and its entry's sha follows the edit" || bad "R2c: could not forge the manifest"
  n0="$(wc -l < "$EV/w3-server.log")"
  w3_r2_launch r2c
  grep -q "loading $W3_URL/bundles/v7/manifest.zipline.json (index sequence 7," "$C" \
    && grep -qE "codeLoadFailed.*(signature|verif)" "$C" && ! grep -q "manifest sha256 mismatch" "$C" \
    && ok "R2c: the forged manifest passed the index's sha and was refused on its signature" || bad "R2c: no signature refusal: $(grep -E 'loading|codeLoad|refused|falling|mismatch' "$C" | head -4 | tr '\n' ' ')"
  req="$(w3_r2_v7_requests "$n0")"
  { echo "$req" | grep -q "^GET /bundles/v7/manifest.zipline.json " && ! echo "$req" | grep -E "^GET /bundles/v7/" | grep -v "manifest.zipline.json" | grep -q .; } \
    && ok "R2c: no module of the forged bundle was fetched" || bad "R2c: under bundles/v7/ the server served: $(echo "$req" | head -3 | tr '\n' ' ')"
  grep "codeLoadSuccess" "$C" | grep -qv "sequence=6 source=cache" && bad "R2c: something other than the cached v6 loaded" \
    || ok "R2c: nothing of v7 loaded (at most the cached v6)"
  w3_r2_screen r2c Attic && ok "R2c: the screen reads Attic, not Cellar" || bad "R2c: the screen does not read Attic"
  cp "$W3/index.s15" "$W3/site/bundles/index.json" && rm -rf "${W3:?}/site/bundles/v7"
}
