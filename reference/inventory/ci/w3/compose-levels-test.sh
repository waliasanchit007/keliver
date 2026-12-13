#!/usr/bin/env bash
#
# Self-test of the two edits ci/w3/compose-levels.sh makes to the static site (no Gradle, no device):
# w3_r2_index (raise v7's compose requirement) and w3_r2_manifest (edit v7's manifest, the index's
# manifestSha256 follows and its compose requirement stays as it was). Prints one line; exit 1 on the
# first failed case.
#
#   bash ci/w3/compose-levels-test.sh
set -uo pipefail
HERE="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd -P)"
T="$(mktemp -d)"; trap 'rm -rf "$T"' EXIT
W3="$T"; EV="$T/ev"; mkdir -p "$W3/site/bundles/v7" "$EV"
# shellcheck source=compose-levels.sh
. "$HERE/compose-levels.sh"
fail(){ echo "compose-levels-test: FAIL: $1"; exit 1; }
sha(){ python3 -c 'import hashlib,sys; print(hashlib.sha256(open(sys.argv[1],"rb").read()).hexdigest())' "$1"; }
printf '%s' '{"modules":{},"metadata":{"keliver.compose":"10@19,values@1","keliver.sequence":"7"},"signatures":{"k":"s"}}' > "$W3/site/bundles/v7/manifest.zipline.json"
cat > "$W3/site/bundles/index.json" <<EOF
{"entries":[{"version":6,"sequence":6},{"version":7,"sequence":7,"manifestSha256":"$(sha "$W3/site/bundles/v7/manifest.zipline.json")","constraints":{"compose":{"10":19,"values":1},"engine":"quickjs-2026"}}]}
EOF
w3_r2_index 'for k in e["constraints"]["compose"]: e["constraints"]["compose"][k] += 1'
python3 -c 'import json,sys; e=json.load(open(sys.argv[1]))["entries"][1]; sys.exit(0 if e["constraints"]["compose"]=={"10":20,"values":2} and e["constraints"]["engine"]=="quickjs-2026" else 1)' \
  "$W3/site/bundles/index.json" || fail "raising the compose requirement"
# Back to the honest index (the scenario copies index.r2-honest), as R2a2 starts: its entry keeps its compose.
w3_r2_index 'for k in e["constraints"]["compose"]: e["constraints"]["compose"][k] -= 1'
w3_r2_manifest 'v=m["metadata"]["keliver.compose"]; m["metadata"]["keliver.compose"]=",".join(x.split("@")[0]+"@"+str(int(x.split("@")[1])+1) for x in v.split(","))'
python3 -c 'import json,sys; m=json.load(open(sys.argv[1])); sys.exit(0 if m["metadata"]["keliver.compose"]=="10@20,values@2" and m["signatures"]=={"k":"s"} else 1)' \
  "$W3/site/bundles/v7/manifest.zipline.json" || fail "raising the manifest's levels (or the signatures were touched)"
python3 -c 'import json,sys; e=json.load(open(sys.argv[1]))["entries"][1]; sys.exit(0 if e["manifestSha256"]==sys.argv[2] else 1)' \
  "$W3/site/bundles/index.json" "$(sha "$W3/site/bundles/v7/manifest.zipline.json")" || fail "the index's sha did not follow the manifest edit"
python3 -c 'import json,sys; e=json.load(open(sys.argv[1]))["entries"][1]; sys.exit(0 if e["constraints"]["compose"]=={"10":19,"values":1} and e["constraints"]["engine"]=="quickjs-2026" else 1)' \
  "$W3/site/bundles/index.json" || fail "the manifest edit changed the entry's compose (R2a2 keeps it honest, or the host skips the entry)"
w3_r2_manifest 'm["metadata"]["ci.forged"]="1"'
python3 -c 'import json,sys; m=json.load(open(sys.argv[1])); sys.exit(0 if m["metadata"]["ci.forged"]=="1" and m["metadata"]["keliver.sequence"]=="7" else 1)' \
  "$W3/site/bundles/v7/manifest.zipline.json" || fail "forging the manifest"
python3 -c 'import json,sys; e=json.load(open(sys.argv[1]))["entries"][1]; sys.exit(0 if e["manifestSha256"]==sys.argv[2] else 1)' \
  "$W3/site/bundles/index.json" "$(sha "$W3/site/bundles/v7/manifest.zipline.json")" || fail "the index's sha did not follow the forged manifest"
echo "compose-levels-test: 6 cases ok"
