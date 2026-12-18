# shellcheck shell=bash
# shellcheck disable=SC2034 # W3_*: read by the scripts that source this
# Sourced by ci/prepare.sh (the Android build), ci/w3/ios-static.sh (the iOS build) and
# ci/w3/android-static.sh (for the shapes). B5's third device scenario
# (docs/BRIDGE_CODEGEN_DESIGN.md, "B5" §4; S17c and S17d): the static route's host declares one
# app bridge, CiStub@1 at shape $W3_BRIDGE_SHAPE, and binds a one-function ZiplineService under
# that name (§1 requires the declared name to be bound). No guest calls it. Every load of that
# host therefore runs the app's binding first, and logs it (debug builds only).
# A host from before B5a (no KeliverBridgeBinding in its Bridges.kt) is left as it is.

W3_BRIDGE_SHAPE=0123456789abcdef        # the shape this host declares
W3_BRIDGE_OTHER_SHAPE=fedcba9876543210  # a bundle built against another CiStub@1 contract

# w3_bridge_stub <the host's Kotlin source root>: writes CiBridge.kt next to Bridges.kt, and
# prints its path; fails (writing nothing) for a host from before B5a.
w3_bridge_stub(){
  local bridges pkg out
  bridges="$(grep -rls 'class KeliverBridgeBinding' "$1" | head -1)"
  [ -n "$bridges" ] || return 1
  pkg="$(sed -n 's/^package //p' "$bridges" | head -1)"
  out="$(dirname "$bridges")/CiBridge.kt"
  cat > "$out" <<EOF
// CI only (the reference app's static route, S17c and S17d): written by ci/w3/bridge-stub.sh
// for one build and removed again; not part of the scaffolded host.
package $pkg

import app.cash.zipline.ZiplineService

internal interface CiStub : ZiplineService {
  fun ping(): String
}

private class CiStubService : CiStub {
  override fun ping(): String = "pong"
}

/** The bridges this CI host serves: CiStub@1 at shape $W3_BRIDGE_SHAPE. */
public fun ciBridges(): List<KeliverBridgeBinding> = listOf(
  KeliverBridgeBinding("CiStub", 1, "$W3_BRIDGE_SHAPE") {
    it.log("CiStub: binding")
    it.zipline.bind<CiStub>("CiStub", CiStubService())
  },
)
EOF
  echo "$out"
}

# S17-S17d's guest declares a bridge no host here serves (AbsentBridge@1) or serves at another
# shape (CiStub@1). On the 0.4 line (central and repo routes: no plugin) that is one hand-written
# zipline { metadata } line, as since B4. On the local-maven route the guest applies
# dev.keliver.compose-manifest (MS4-26), which REFUSES a hand-written keliver.bridges and writes
# the value from the generated contracts' items: so the scenario puts a stand-in contract (what
# keliver-bridge-codegen emits, reduced to its MANIFEST_ITEM) into the guest's own source, and
# the plugin derives the same value through the real route. The item needs a shape, so S17's
# value gets one there (the host's refusal text does not mention it).
W3_ABSENT_SHAPE=89abcdef01234567

# w3_absent_value: S17's declaration, "AbsentBridge@1" (0.4 line) or with a shape (local-maven).
w3_absent_value(){
  if [ "${LIBRARIES:-central}" = local-maven ]; then echo "AbsentBridge@1#$W3_ABSENT_SHAPE"; else echo "AbsentBridge@1"; fi
}

# w3_declare_bridge <app dir> <scenario name> <value name@min[#shape]>: makes the guest declare
# <value>, for one build. Local-maven: writes the stand-in contract (w3_undeclare_bridge removes
# it); otherwise appends the hand-written metadata line to the app's build.gradle (the caller
# restores that file from its own copy).
w3_declare_bridge(){
  local app="$1" scenario="$2" value="$3" src
  if [ "${LIBRARIES:-central}" = local-maven ]; then
    src="$app/src/jsMain/kotlin/screens/CiBridgeItem.kt"
    case "$value" in
      *@*#????????????????) ;;
      *) echo "w3_declare_bridge: '$value' has no 16-hex shape (the stand-in contract's item needs one)" >&2; return 1 ;;
    esac
    cat > "$src" <<KT
// CI only ($scenario): written by ci/w3/bridge-stub.sh for one build and removed again. What
// keliver-bridge-codegen emits for a contract, reduced to its manifest item: dev.keliver.compose-manifest
// reads it from this module's klib and writes keliver.bridges (MS4-26).
package ci.standin

public object CiBridgeItem {
  public const val MANIFEST_ITEM: String = "keliver.bridges[$value]"
}
KT
  else
    printf '\n// %s (CI only): this bundle calls a bridge no host here can take.\nzipline { metadata.put("keliver.bridges", "%s") }\n' "$scenario" "$value" >> "$app/build.gradle"
  fi
}

# w3_undeclare_bridge <app dir>: removes the stand-in contract (a no-op on the 0.4 line).
w3_undeclare_bridge(){
  rm -f "$1/src/jsMain/kotlin/screens/CiBridgeItem.kt"
}
