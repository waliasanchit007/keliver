# shellcheck shell=bash
# NF5 A5: the cached first frame as a COLD START ROW, on the local-maven route's Android host (sourced by ci/device.sh before the kind row,
# only when KELIVER_NF5_CACHED=1: reference-app.yml's `nf5_cached` input; NOT run on pull requests, because it has not been run on an
# emulator by its author, and a new row must not turn the existing legs red).
#
# The host ships the cached first frame OFF (HostFeatures.cachedFrames = false: the owner reads gates A-1 to A-8 first), and the reference
# app's screens carry no `Modifier.cachedFrame`. So this row turns both on, in this run's work copy only, for ONE build:
#   - the scaffolded host's switch (host-android .../HostFeatures.kt: cachedFrames = true) and its accounts mode (KeliverLine.kt's
#     LINE_FRAME_ACCOUNTS = NONE: the reference app has no accounts, so no `session()` call is needed), then the host is built again;
#   - the guest's root wrapped in NF5CachedRoot (a Box carrying `Modifier.cachedFrame(...)`, `ready` after its first composition), by a
#     one-line change to device/Main.kt and one new file, both put back at the row's end (and by the EXIT trap).
# WHICH SCREEN. C1 and C2 start the app at logic/StockSummary.kt (a small screen of the reference app: Text, Column, Spacer, over the
# app's own seed data), because the app's real start, the stock list, can never be saved: it holds `StyledText`, the app's OWN component
# (schema tag 100, not `@Replayable`), and the first run on an emulator (run 51248238383) failed C1 and C2 with
# `skipped:notReplayable:widget:100000001` for exactly that. The item screen is not an option for the same reason (it uses `StyledText`
# too; the JVM test compiles a stand-in). The list stays as a row of its own, C3: a start with the list as the root must say
# `skipped:notReplayable:widget:<tag> (<the widget's name in words>)` and write nothing.
# It publishes that bundle as the next version, installs the rebuilt host with its data cleared, and starts it twice (no bundle server
# change between the starts), reading the host's `cachedFrame: <event>` debug lines (cached_start_log.py; the order of events, never wall
# time):
#   C1  the first start: `miss:` (nothing stored), then `written:<bytes>` at the screen's ready          [cached_start_log.py first]
#   C2  the second start: `hit` (read) BEFORE `codeLoadSuccess`, `shown` (the frame's composition is committed) BEFORE the live screen's
#       first frame (`KeliverTiming: first-frame`), by how many ms (printed), `handOff:Ready` after the code, no failed/skipped/early-leave   [... second]
#   C3  the stock list as the start (a fresh install of the same host): `miss:`, then `skipped:notReplayable:widget:...` and no
#       `written:` and no `failed:`   [... refused]
# C2 fails honestly when the frame was not up before the live screen (`hit` alone is a read, which the loading screen does under every
# mode, so C2 orders on `shown`). What it cannot see: the pixels (the 0-differing-pixels proof is TemplateCachedFrameHostTest's, on the
# JVM) and that the frame was SEEN by the user; a screenshot taken at `shown` is a follow-up.
#
# Uses device.sh's ok, bad, launch, fold, portal_up and portal_down, and its APP, EV, RELAY_PORT, HOST_ADDR, APK, PROD_ID, SERIAL, HERE.
echo "--- NF5 A5: the cached first frame on a cold start (C1, C2, C3)"
CF_MAIN="$APP/src/jsMain/kotlin/device/Main.kt"
CF_ROOT="$APP/src/jsMain/kotlin/device/NF5CachedRoot.kt"
CF_SAVED="$EV/Main.kt.before-nf5-cached"
CF_CALL='InventoryApp(prepareItem = NF5_PREPARE_ITEM_KIND)'
CF_FEATURES="$(find "$APP/host-android/src/main/kotlin" -name HostFeatures.kt | head -1)"
CF_LINE="$(find "$APP/host-android/src/main/kotlin" -name KeliverLine.kt | head -1)"
CF_FEATURES_SAVED="$EV/HostFeatures.kt.before-nf5-cached"
CF_LINE_SAVED="$EV/KeliverLine.kt.before-nf5-cached"
cf_restore() {
  [ -f "$CF_SAVED" ] && cp "$CF_SAVED" "$CF_MAIN"
  [ -f "$CF_FEATURES_SAVED" ] && cp "$CF_FEATURES_SAVED" "$CF_FEATURES"
  [ -f "$CF_LINE_SAVED" ] && cp "$CF_LINE_SAVED" "$CF_LINE"
  rm -f "$CF_ROOT"
  return 0
}
if [ -z "$CF_FEATURES" ] || [ -z "$CF_LINE" ] || ! grep -q "^  val cachedFrames: Boolean = false$" "$CF_FEATURES" \
   || ! grep -q "^internal val LINE_FRAME_ACCOUNTS: FrameAccounts = FrameAccounts.HOST$" "$CF_LINE" || ! grep -qF "$CF_CALL" "$CF_MAIN"; then
  bad "NF5-C0: the host's switch (HostFeatures.kt), its accounts mode (KeliverLine.kt) or the guest's root call (device/Main.kt) is not where this row expects it (a 0.4 host, or a template that changed)"
else
  cp "$CF_MAIN" "$CF_SAVED"; cp "$CF_FEATURES" "$CF_FEATURES_SAVED"; cp "$CF_LINE" "$CF_LINE_SAVED"
  trap 'cf_restore; cleanup' EXIT
  sed 's/^  val cachedFrames: Boolean = false$/  val cachedFrames: Boolean = true/' "$CF_FEATURES_SAVED" > "$CF_FEATURES"
  sed 's/^internal val LINE_FRAME_ACCOUNTS: FrameAccounts = FrameAccounts.HOST$/internal val LINE_FRAME_ACCOUNTS: FrameAccounts = FrameAccounts.NONE/' "$CF_LINE_SAVED" > "$CF_LINE"
  # C1 and C2 start the app at a screen that CAN be saved (logic/StockSummary.kt: Text, Column, Spacer, from the app's own state), not at
  # the stock list: the list has a search field and `StyledText`, the app's own component, and neither is saved (C3 below says so).
  sed "s/$CF_CALL/NF5CachedRoot { NF5CachedStart() }/" "$CF_SAVED" > "$CF_MAIN"
  cat > "$CF_ROOT" <<'KT'
@file:OptIn(ExperimentalKeliverHostFeaturesApi::class)

package inventory.device

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import dev.keliver.compose.ExperimentalKeliverHostFeaturesApi
import dev.keliver.compose.FrameCachePolicy
import dev.keliver.compose.FrameContent
import dev.keliver.compose.cachedFrame
import dev.keliver.compose.foundation.layout.Box
import dev.keliver.compose.foundation.layout.fillMaxSize
import dev.keliver.compose.ui.Modifier
import inventory.logic.InventoryState
import inventory.logic.StockSummary
import kotlin.time.Duration.Companion.hours

/** NF5 A5's row C1 and C2 only: a screen of the app that can be saved, over the app's own seed data (logic/StockSummary.kt). */
@Composable
internal fun NF5CachedStart() {
  val state = remember { InventoryState() }
  StockSummary(total = state.total, low = state.lowCount, names = state.visible().map { it.name })
}

/** NF5 A5's row only (ci/nf5/android-cached.sh puts this file in the work copy and takes it out again): the app's root, marked. */
@Composable
internal fun NF5CachedRoot(content: @Composable () -> Unit) {
  var ready by remember { mutableStateOf(false) }
  Box(Modifier.fillMaxSize().cachedFrame(FrameCachePolicy(FrameContent.Whole, 12.hours), ready, "Inventory")) { content() }
  LaunchedEffect(Unit) { ready = true }
}
KT
  if grep -qF "NF5CachedRoot { NF5CachedStart() }" "$CF_MAIN" && grep -q "^  val cachedFrames: Boolean = true$" "$CF_FEATURES" && grep -q "FrameAccounts.NONE$" "$CF_LINE"; then
    ok "NF5-C0: the host's switch and accounts mode, and the guest's marked root, are on for ONE build (this work copy only)"
    # The host again, with the switch on: the build prepare.sh's P1 made (same properties), then installed with its data cleared.
    if ( cd "$APP" && ./gradlew --console=plain -p host-android assembleDebug -Pkeliver.updates=next-launch -Pkeliver.reportUrl="http://$HOST_ADDR:$RELAY_PORT/report" ) > "$EV/host-build-nf5-cached.log" 2>&1; then
      CF_APK="$(find "$APP/host-android/build/outputs/apk/debug" -name '*.apk' | head -1)"
      cp "$CF_APK" "$EV/production-host-nf5-cached.apk"
      ok "NF5-C0: the host built with the cached first frame on"
      if adb -s "$SERIAL" uninstall "$PROD_ID" > /dev/null 2>&1; adb -s "$SERIAL" install "$EV/production-host-nf5-cached.apk" > "$EV/install-nf5-cached.log" 2>&1; then
        if portal_up "$APP" "$EV/relay-A-nf5-cached.log"; then
          curl -s -m 900 -X POST "http://localhost:$RELAY_PORT/publish" > "$EV/publish-nf5-cached.log" 2>&1
          CF_SEQ="$(grep -o 'publish OK: bundle v[0-9]*' "$EV/publish-nf5-cached.log" | head -1 | grep -o '[0-9]*$')"
          if [ -n "$CF_SEQ" ]; then
            ok "NF5-C0: the marked bundle published as v$CF_SEQ"
            launch prod "$EV/logcat-prod-nf5-cached-1.txt"
            out="$(python3 -I "$HERE/nf5/cached_start_log.py" first "$EV/logcat-prod-nf5-cached-1.txt" 2>&1)" \
              && ok "NF5-C1: the first start recorded a frame (miss, then written)" \
              || bad "NF5-C1: $(printf '%s' "$out" | tr '\n' ' ') (logcat-prod-nf5-cached-1.txt)"
            launch prod "$EV/logcat-prod-nf5-cached-2.txt"
            out="$(python3 -I "$HERE/nf5/cached_start_log.py" second "$EV/logcat-prod-nf5-cached-2.txt" 2>&1)" \
              && ok "NF5-C2: the second start read the frame before the code loaded, showed it before the live screen and handed it off at ready: $out" \
              || bad "NF5-C2: $(printf '%s' "$out" | tr '\n' ' ') (logcat-prod-nf5-cached-2.txt)"
            # C3: the app's OWN start, the stock list, marked the same way, on a host with its data cleared: it must NOT be saved, and the
            # host must say why in words (the search field's TextField is saved empty since MS4-36 2c; the list's `StyledText` is the
            # app's own component and is not `@Replayable`). The log's reason is `skipped:notReplayable:widget:<tag> (<name>, ...)`.
            sed "s/$CF_CALL/NF5CachedRoot { $CF_CALL }/" "$CF_SAVED" > "$CF_MAIN"
            curl -s -m 900 -X POST "http://localhost:$RELAY_PORT/publish" > "$EV/publish-nf5-cached-list.log" 2>&1
            CF_SEQ3="$(grep -o 'publish OK: bundle v[0-9]*' "$EV/publish-nf5-cached-list.log" | head -1 | grep -o '[0-9]*$')"
            if [ -n "$CF_SEQ3" ] && adb -s "$SERIAL" uninstall "$PROD_ID" > /dev/null 2>&1 \
               && adb -s "$SERIAL" install "$EV/production-host-nf5-cached.apk" > "$EV/install-nf5-cached-list.log" 2>&1; then
              launch prod "$EV/logcat-prod-nf5-cached-3.txt"
              out="$(python3 -I "$HERE/nf5/cached_start_log.py" refused "$EV/logcat-prod-nf5-cached-3.txt" 2>&1)" \
                && ok "NF5-C3: the stock list (the app's real start) was not saved, and the host named the widget: $(grep -o 'skipped:notReplayable.*' "$EV/logcat-prod-nf5-cached-3.txt" | head -1 | tr -d '\r')" \
                || bad "NF5-C3: $(printf '%s' "$out" | tr '\n' ' ') (logcat-prod-nf5-cached-3.txt)"
            else
              bad "NF5-C3: the stock list's bundle did not publish (v$CF_SEQ3) or the host did not install again"
            fi
          else
            bad "NF5-C0: the marked bundle did not publish: $(tail -2 "$EV/publish-nf5-cached.log" | tr '\n' ' ')"
          fi
          portal_down "$APP"
        else
          bad "NF5-C0: the relay did not come back for the marked bundle"
        fi
      else
        bad "NF5-C0: the host with the cached first frame did not install: $(tail -2 "$EV/install-nf5-cached.log" | tr '\n' ' ')"
      fi
    else
      bad "NF5-C0: the host with the cached first frame did not build (host-build-nf5-cached.log): $(grep -E '^e: |What went wrong' -A2 "$EV/host-build-nf5-cached.log" | head -6 | tr '\n' ' ')"
    fi
  else
    bad "NF5-C0: could not switch the cached first frame on in the work copy"
  fi
  cf_restore
fi
