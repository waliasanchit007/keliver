#!/usr/bin/env bash
#
# Self-test of how S17-S17d make the guest declare a bridge (ci/w3/bridge-stub.sh, MS4-26; no Gradle, no
# device): on the 0.4 line a hand-written zipline { metadata } line, byte for byte as before; on the
# local-maven route a stand-in contract whose MANIFEST_ITEM the dev.keliver.compose-manifest plugin
# turns into the same value (the plugin REFUSES a hand-written keliver.bridges), removed again after.
# Prints one line; exit 1 on the first failed case.
#
#   bash ci/w3/bridge-declare-test.sh
set -uo pipefail
HERE="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd -P)"
T="$(mktemp -d)"; trap 'rm -rf "$T"' EXIT
# shellcheck source=bridge-stub.sh
. "$HERE/bridge-stub.sh"
fail(){ echo "bridge-declare-test: FAIL: $1"; exit 1; }
APP="$T/app"; mkdir -p "$APP/src/jsMain/kotlin/screens"; echo "// build" > "$APP/build.gradle"
ITEM="$APP/src/jsMain/kotlin/screens/CiBridgeItem.kt"

# The 0.4 line (central, repo): the hand-written line, as before the plugin.
unset LIBRARIES
[ "$(w3_absent_value)" = "AbsentBridge@1" ] || fail "S17's 0.4-line value carries no shape"
w3_declare_bridge "$APP" S17 "$(w3_absent_value)" || fail "0.4 declare"
[ "$(tail -n 2 "$APP/build.gradle" | head -n 1)" = "// S17 (CI only): this bundle calls a bridge no host here can take." ] || fail "0.4: the comment line"
[ "$(tail -n 1 "$APP/build.gradle")" = 'zipline { metadata.put("keliver.bridges", "AbsentBridge@1") }' ] || fail "0.4: the metadata line"
[ ! -e "$ITEM" ] || fail "0.4: a stand-in contract was written"

# local-maven: the stand-in contract, no metadata line.
echo "// build" > "$APP/build.gradle"
export LIBRARIES=local-maven
[ "$(w3_absent_value)" = "AbsentBridge@1#$W3_ABSENT_SHAPE" ] || fail "S17's local-maven value carries a shape"
w3_declare_bridge "$APP" S17 "$(w3_absent_value)" || fail "local-maven declare"
[ "$(cat "$APP/build.gradle")" = "// build" ] || fail "local-maven: the build file was touched (the plugin refuses a hand-written value)"
grep -qF "MANIFEST_ITEM: String = \"keliver.bridges[AbsentBridge@1#$W3_ABSENT_SHAPE]\"" "$ITEM" || fail "local-maven: the item"
w3_declare_bridge "$APP" S17c "CiStub@1#$W3_BRIDGE_OTHER_SHAPE" || fail "local-maven declare, CiStub"
grep -qF "keliver.bridges[CiStub@1#$W3_BRIDGE_OTHER_SHAPE]" "$ITEM" || fail "local-maven: the CiStub item"
w3_declare_bridge "$APP" S17 "AbsentBridge@1" 2>/dev/null && fail "local-maven: a value with no shape was accepted"
w3_undeclare_bridge "$APP"
[ ! -e "$ITEM" ] || fail "local-maven: the stand-in contract was not removed"
w3_undeclare_bridge "$APP" || fail "removing twice"
echo "bridge-declare-test: 5 cases ok"
