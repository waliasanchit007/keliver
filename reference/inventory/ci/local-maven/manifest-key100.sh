#!/usr/bin/env bash
#
# MS4-32 slice 3b: a bundle's signed manifest names the app component's key 100 at the app lock's level.
#
#   bash ci/local-maven/manifest-key100.sh <manifest.zipline.json> <keliver-app.lock.json>
#
# The manifest's metadata `keliver.compose` ("10@N,100@M,...": MS4-23, design section 33) must hold the item 100@M, with M the
# `level` of the app's own lock (the level the guest was compiled against: the generated stubs write it, the plugin reads it).
# Prints "keliver.compose 100@M (the app lock's level M)" and exits 0, or says what is wrong and exits 1.
set -u
MANIFEST="${1:?manifest.zipline.json}"
LOCK="${2:?keliver-app.lock.json}"
python3 - "$MANIFEST" "$LOCK" <<'PY'
import json, sys
manifest, lock = sys.argv[1:3]
try:
    level = json.load(open(lock))["level"]
    compose = json.load(open(manifest))["metadata"]["keliver.compose"]
except (OSError, KeyError, ValueError) as e:
    print("cannot read the app lock's level or the manifest's keliver.compose (%s: %s)" % (type(e).__name__, e)); sys.exit(1)
items = {}
for item in compose.split(","):
    key, _, lvl = item.partition("@")
    if key in items:
        print("keliver.compose names key %s twice: %s" % (key, compose)); sys.exit(1)
    items[key] = lvl
if "100" not in items:
    print("keliver.compose (%s) does not name key 100: the host would admit the bundle without its app component's level" % compose); sys.exit(1)
if items["100"] != str(level):
    print("keliver.compose names 100@%s, the app lock's level is %s (%s)" % (items["100"], level, compose)); sys.exit(1)
print("keliver.compose 100@%s (the app lock's level %s)" % (items["100"], level))
PY
