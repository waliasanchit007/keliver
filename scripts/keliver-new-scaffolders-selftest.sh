#!/usr/bin/env bash
#
# keliver-new-scaffolders-selftest — keliver-new-screen.sh and
# keliver-new-component.sh write into the APP they are run from, in the app's
# own packages, never into the directory the script lives in.
#
#   scripts/keliver-new-scaffolders-selftest.sh <disposable-parent> [--package <unpacked tools bundle>]
#
# Without --package it copies both scripts into a fake bundle's bin/ (what
# build-portal-tools.sh does), so the script's parent is NOT the app — the shape
# that wrote into the bundle before 2026-10-27. With --package it runs the
# copies in a real unpacked bundle. Uses only a fixture app in the run directory.
set -uo pipefail
ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd -P)"
PARENT="${1:?usage: $0 <disposable-parent> [--package <unpacked tools bundle>]}"
mkdir -p "$PARENT"
RUN="$(mktemp -d "$(cd "$PARENT" && pwd -P)/keliver-scaffolders-XXXXXX")"
if [ "${2:-}" = "--package" ]; then
  BIN="$(cd "${3:?--package needs a directory}" && pwd -P)/bin"
else
  BIN="$RUN/bundle/bin"
  mkdir -p "$BIN"
  cp "$ROOT/scripts/keliver-new-screen.sh" "$ROOT/scripts/keliver-new-component.sh" \
     "$ROOT/scripts/keliver-init" "$ROOT/scripts/keliver-runtime-line.sh" "$BIN/"
  # The agent files as build-portal-tools.sh stages them (bundle/agent, in the layout they link in).
  mkdir -p "$RUN/bundle/agent/docs/agent"
  cp "$ROOT/llms.txt" "$RUN/bundle/agent/"
  cp "$ROOT/docs/AGENT_GUIDE.md" "$RUN/bundle/agent/docs/"
  cp "$ROOT/docs/agent/"*.md "$RUN/bundle/agent/docs/agent/"
fi
pass=0; fail=0
ok(){ echo "  PASS  $1"; pass=$((pass + 1)); }
bad(){ echo "  FAIL  $1"; fail=$((fail + 1)); }
listing(){ ( cd "$1" && find . -type f | sort ); }

# A fixture app laid out as keliver-init lays one out: screens in its own package.
APP="$RUN/acme"
mkdir -p "$APP/src/jsMain/kotlin/screens"
cat > "$APP/keliver.portal.json" <<'EOF'
{ "screensDir": "src/jsMain/kotlin/screens" }
EOF
cat > "$APP/src/jsMain/kotlin/screens/home.kt" <<'EOF'
package acme.screens

fun placeholder() = Unit
EOF
bundle_before="$(listing "$(dirname "$BIN")")"

echo "=== keliver-new-screen.sh, run from the app's root"
( cd "$APP" && bash "$BIN/keliver-new-screen.sh" Profile ) > "$RUN/screen.log" 2>&1; rc=$?
S="$APP/src/jsMain/kotlin/screens/profile.kt"; L="$APP/src/jsMain/kotlin/logic/ProfilePresenter.kt"
[ "$rc" = 0 ] && [ -f "$S" ] && [ -f "$L" ] \
  && ok "the screen and its presenter are in the app (screens/profile.kt, logic/ProfilePresenter.kt)" \
  || { bad "the screen was not written into the app (rc=$rc)"; cat "$RUN/screen.log"; }
grep -qx 'package acme.screens' "$S" 2>/dev/null && grep -qx 'package acme.logic' "$L" 2>/dev/null \
  && grep -q 'import acme.screens.ProfileScreenBindings' "$L" \
  && ok "they take the app's packages (acme.screens, acme.logic), not Keliver's own" \
  || bad "wrong packages: $(grep -h '^package' "$S" "$L" 2>/dev/null | tr '\n' ' ')"
# MS4-32: an app that names no version (or a 0.4 one) gets the 0.4 widget-grammar screen, byte for byte.
FX="$ROOT/scripts/fixtures/keliver-new-screen-0.4"
cmp -s "$S" "$FX/screens/profile.kt" && cmp -s "$L" "$FX/logic/ProfilePresenter.kt" \
  && ok "MS4-32: an app with no keliverVersion gets the 0.4 screen and presenter, byte for byte (scripts/fixtures/keliver-new-screen-0.4)" \
  || bad "MS4-32: the 0.4 output differs from its fixture"
for kv in 0.4.1 0.5.0 0.5.3; do
  VA="$RUN/ver-${kv//./}"
  mkdir -p "$VA/src/jsMain/kotlin/screens"
  printf '{ "screensDir": "src/jsMain/kotlin/screens", "appRuntime": { "keliverVersion": "%s" } }\n' "$kv" > "$VA/keliver.portal.json"
  printf 'package acme.screens\n\nfun placeholder() = Unit\n' > "$VA/src/jsMain/kotlin/screens/home.kt"
  ( cd "$VA" && bash "$BIN/keliver-new-screen.sh" Profile ) > "$RUN/ver-$kv.log" 2>&1; rc=$?
  VS="$VA/src/jsMain/kotlin/screens/profile.kt"; VL="$VA/src/jsMain/kotlin/logic/ProfilePresenter.kt"
  case "$kv" in
    0.4.1)
      [ "$rc" = 0 ] && cmp -s "$VS" "$FX/screens/profile.kt" && cmp -s "$VL" "$FX/logic/ProfilePresenter.kt" \
        && ok "MS4-32: an app on $kv gets the 0.4 screen, byte for byte" || bad "MS4-32: an app on $kv (rc=$rc)" ;;
    *)
      if [ "$rc" = 0 ] && grep -q '^import dev.keliver.compose.material3.Text$' "$VS" && grep -q 'onClick = { b.onPrimary() }' "$VS" \
         && grep -q '^interface ProfileScreenBindings' "$VS" && grep -q 'fun onPrimary()' "$VL" \
         && grep -q '^    modifier = Modifier.fillMaxSize().safeDrawingPadding().padding(16.dp),$' "$VS" \
         && grep -q '^import dev.keliver.compose.foundation.layout.safeDrawingPadding$' "$VS" \
         && ! grep -qE 'StyledText|dev\.keliver\.(layout|material)\.compose' "$VS" "$VL" \
         && ! grep -q '[$]' "$VS" "$VL"; then
        ok "MS4-32: an app on $kv gets the Bindings-form screen on the generated core widgets (no StyledText), and a presenter for it"
      else
        bad "MS4-32: an app on $kv (rc=$rc)"; cat "$RUN/ver-$kv.log"
      fi ;;
  esac
done
# C8 (rv-480's lows): the version's refusals come before any directory is made, KELIVER_VERSION overrides the
# app's version, and a missing keliver-runtime-line.sh is refused, not read as the 0.4 line.
mk_app() { # dir, keliverVersion (may be empty): an app with NO screens or logic directory yet
  mkdir -p "$1"
  if [ -n "$2" ]; then printf '{ "screensDir": "src/jsMain/kotlin/screens", "appRuntime": { "keliverVersion": "%s" } }\n' "$2" > "$1/keliver.portal.json"
  else printf '{ "screensDir": "src/jsMain/kotlin/screens" }\n' > "$1/keliver.portal.json"; fi
}
mk_app "$RUN/unk" 1.0.0
( cd "$RUN/unk" && bash "$BIN/keliver-new-screen.sh" Profile ) > "$RUN/unk.log" 2>&1; rc=$?
[ "$rc" = 1 ] && grep -q "knows Keliver lines up to 0.5" "$RUN/unk.log" && [ -z "$(listing "$RUN/unk" | grep -v keliver.portal.json)" ] && [ ! -e "$RUN/unk/src" ] \
  && ok "C8: an unknown version (1.0.0) is refused and leaves no directory behind" || bad "C8: an unknown version (rc=$rc): $(listing "$RUN/unk" | tr '\n' ' ')"
mk_app "$RUN/ovr" ""
( cd "$RUN/ovr" && KELIVER_VERSION=0.5.0 bash "$BIN/keliver-new-screen.sh" Profile ) > "$RUN/ovr.log" 2>&1; rc=$?
[ "$rc" = 0 ] && grep -q '^import dev.keliver.compose.material3.Text$' "$RUN/ovr/src/jsMain/kotlin/screens/profile.kt" \
  && ok "C8: KELIVER_VERSION=0.5.0 gives an app that names no version the 0.5 screen" || bad "C8: KELIVER_VERSION override (rc=$rc)"
mk_app "$RUN/ovr4" 0.5.0; mkdir -p "$RUN/ovr4/src/jsMain/kotlin/screens"; printf 'package acme.screens\n' > "$RUN/ovr4/src/jsMain/kotlin/screens/home.kt"
( cd "$RUN/ovr4" && KELIVER_VERSION=0.4.1 bash "$BIN/keliver-new-screen.sh" Profile ) > "$RUN/ovr4.log" 2>&1; rc=$?
[ "$rc" = 0 ] && cmp -s "$RUN/ovr4/src/jsMain/kotlin/screens/profile.kt" "$FX/screens/profile.kt" \
  && ok "C8: KELIVER_VERSION=0.4.1 over a 0.5.0 app gives the 0.4 screen (the override wins)" || bad "C8: KELIVER_VERSION=0.4.1 over 0.5.0 (rc=$rc)"
mkdir -p "$RUN/noline/bin"; cp "$BIN/keliver-new-screen.sh" "$RUN/noline/bin/"
mk_app "$RUN/nol" 0.5.0
( cd "$RUN/nol" && bash "$RUN/noline/bin/keliver-new-screen.sh" Profile ) > "$RUN/nol.log" 2>&1; rc=$?
[ "$rc" = 1 ] && grep -q "keliver-runtime-line.sh is missing beside this script" "$RUN/nol.log" && [ ! -e "$RUN/nol/src" ] \
  && ok "C8: no keliver-runtime-line.sh beside the script is refused (no silent 0.4 screen), nothing written" || bad "C8: no keliver-runtime-line.sh (rc=$rc)"
mk_app "$RUN/nol4" ""; mkdir -p "$RUN/nol4/src/jsMain/kotlin/screens"; printf 'package acme.screens\n' > "$RUN/nol4/src/jsMain/kotlin/screens/home.kt"
( cd "$RUN/nol4" && bash "$RUN/noline/bin/keliver-new-screen.sh" Profile ) > "$RUN/nol4.log" 2>&1; rc=$?
[ "$rc" = 0 ] && cmp -s "$RUN/nol4/src/jsMain/kotlin/screens/profile.kt" "$FX/screens/profile.kt" \
  && ok "C8: an app that names no version still gets the 0.4 screen without the table (as before)" || bad "C8: no version, no table (rc=$rc)"
before_again="$(cat "$S" 2>/dev/null)"
( cd "$APP" && bash "$BIN/keliver-new-screen.sh" Profile ) > "$RUN/screen-again.log" 2>&1
[ $? -ne 0 ] && [ -n "$before_again" ] && grep -q "refusing to overwrite $S" "$RUN/screen-again.log" \
  && [ "$(cat "$S")" = "$before_again" ] \
  && ok "a second run refuses to overwrite the app's screen, which stays as it was" || bad "a second run did not refuse"

echo "=== packages from awkward sources: CRLF, a semicolon, a file without one, no screens yet"
APP2="$RUN/crlf"
mkdir -p "$APP2/app/src/main/kotlin/screens"
printf '{ "screensDir": "app/src/main/kotlin/screens" }\n' > "$APP2/keliver.portal.json"
printf '// header\r\n' > "$APP2/app/src/main/kotlin/screens/a_nopackage.kt"
printf '@file:Suppress("x")\r\npackage com.acme.ui.screens;\r\n\r\nfun x() = Unit\r\n' > "$APP2/app/src/main/kotlin/screens/home.kt"
( cd "$APP2" && bash "$BIN/keliver-new-screen.sh" Cart && bash "$BIN/keliver-new-component.sh" Badge ) > "$RUN/crlf.log" 2>&1; rc=$?
[ "$rc" = 0 ] && grep -qx 'package com.acme.ui.screens' "$APP2/app/src/main/kotlin/screens/cart.kt" 2>/dev/null \
  && grep -qx 'import com.acme.ui.screens.CartScreenBindings' "$APP2/app/src/main/kotlin/logic/CartPresenter.kt" 2>/dev/null \
  && grep -qx 'package com.acme.ui.logic' "$APP2/app/src/main/kotlin/logic/CartPresenter.kt" \
  && grep -qx 'package com.acme.ui.components' "$APP2/app/src/main/kotlin/components/Badge.kt" 2>/dev/null \
  && ok "a CRLF file, a trailing semicolon and a first file with no package still give com.acme.ui.{screens,logic,components}" \
  || { bad "awkward package sources (rc=$rc)"; cat "$RUN/crlf.log"; grep -h '^package\|^import' "$APP2"/app/src/main/kotlin/*/*.kt 2>/dev/null | cat -A | head; }
APP3="$RUN/empty"
mkdir -p "$APP3"
printf '{ "screensDir": "src/jsMain/kotlin/shop/screens" }\n' > "$APP3/keliver.portal.json"
( cd "$APP3" && bash "$BIN/keliver-new-screen.sh" First ) > "$RUN/empty.log" 2>&1; rc=$?
[ "$rc" = 0 ] && grep -qx 'package shop.screens' "$APP3/src/jsMain/kotlin/shop/screens/first.kt" 2>/dev/null \
  && grep -qx 'package shop.logic' "$APP3/src/jsMain/kotlin/shop/logic/FirstPresenter.kt" 2>/dev/null \
  && ok "with no screen yet, the package comes from the path after kotlin/ (shop.screens, shop.logic)" \
  || { bad "no screens yet (rc=$rc)"; cat "$RUN/empty.log"; }

echo "=== keliver-new-component.sh, leaf and --slot"
( cd "$APP" && bash "$BIN/keliver-new-component.sh" MenuRow && bash "$BIN/keliver-new-component.sh" --slot SectionCard ) > "$RUN/component.log" 2>&1; rc=$?
C="$APP/src/jsMain/kotlin/components"
[ "$rc" = 0 ] && grep -qx 'package acme.components' "$C/MenuRow.kt" 2>/dev/null \
  && grep -q 'content: @Composable () -> Unit' "$C/SectionCard.kt" 2>/dev/null \
  && ok "both components are in the app's components/ (package acme.components; the slot one takes content)" \
  || { bad "the components were not written into the app (rc=$rc)"; cat "$RUN/component.log"; }

echo "=== keliver-init copies the agent files (MS4-34, D15) into an app on the 0.5 line, and only there"
AGENTSRC="$(dirname "$BIN")/agent"
( cd "$RUN" && KELIVER_VERSION=0.5.0 bash "$BIN/keliver-init" Fresh "$RUN/fresh" ) > "$RUN/init050.log" 2>&1; rc=$?
F="$RUN/fresh"
if [ "$rc" = 0 ] && [ -f "$F/llms.txt" ] && [ -f "$F/docs/AGENT_GUIDE.md" ] && [ -f "$AGENTSRC/docs/agent/core.md" ] \
   && [ "$(ls "$F/docs/agent")" = "$(ls "$AGENTSRC/docs/agent")" ] \
   && diff -r "$AGENTSRC/docs" "$F/docs" > /dev/null && cmp -s "$AGENTSRC/llms.txt" "$F/llms.txt"; then
  ok "a 0.5.0 app gets llms.txt, docs/AGENT_GUIDE.md and every docs/agent page, byte for byte"
else
  bad "agent files in a 0.5.0 app (rc=$rc)"; tail -5 "$RUN/init050.log"
fi
# Every relative link of the copies resolves inside the app (the pinned absolute ones point at the release tag).
broken=""
for md in "$F/llms.txt" "$F/docs/AGENT_GUIDE.md" "$F"/docs/agent/*.md; do
  for target in $(grep -o '](\([^)#]*\)' "$md" | sed 's/^](//' | grep -v -E '^(https?:|mailto:|$)'); do
    [ -e "$(dirname "$md")/$target" ] || broken="$broken ${md#"$F"/}->$target"
  done
done
[ -z "$broken" ] && ok "every relative link in the copied agent files resolves in the app's layout" \
  || bad "links that do not resolve in the app:$broken"
( cd "$RUN" && KELIVER_VERSION=0.4.1 bash "$BIN/keliver-init" Older "$RUN/older" ) > "$RUN/init041.log" 2>&1; rc=$?
[ "$rc" = 0 ] && [ -f "$RUN/older/keliver.portal.json" ] && [ ! -e "$RUN/older/llms.txt" ] && [ ! -e "$RUN/older/docs" ] \
  && ok "a 0.4.1 app does not (the files describe the 0.5 line's API)" || { bad "agent files in a 0.4.1 app (rc=$rc)"; tail -5 "$RUN/init041.log"; }
if [ "${2:-}" != "--package" ]; then
  mv "$RUN/bundle/agent" "$RUN/bundle/agent.away"
  ( cd "$RUN" && KELIVER_VERSION=0.5.0 bash "$BIN/keliver-init" Bare "$RUN/bare" ) > "$RUN/init-bare.log" 2>&1; rc=$?
  mv "$RUN/bundle/agent.away" "$RUN/bundle/agent"
  [ "$rc" -ne 0 ] && grep -q "agent files" "$RUN/init-bare.log" && [ ! -e "$RUN/bare" ] \
    && ok "a bundle without the agent files makes a 0.5 scaffold refuse, naming them" || bad "missing agent files were not refused (rc=$rc)"
fi

echo "=== nothing written next to the scripts; no app, no write"
[ "$(listing "$(dirname "$BIN")")" = "$bundle_before" ] \
  && ok "the directory the scripts live in is unchanged" \
  || bad "files appeared beside the scripts: $(diff <(echo "$bundle_before") <(listing "$(dirname "$BIN")") | grep '^>' | head -3 | tr '\n' ' ')"
NOAPP="$RUN/not-an-app"; mkdir -p "$NOAPP"
( cd "$NOAPP" && bash "$BIN/keliver-new-screen.sh" Orphan ) > "$RUN/noapp-screen.log" 2>&1; r1=$?
( cd "$NOAPP" && bash "$BIN/keliver-new-component.sh" Orphan ) > "$RUN/noapp-component.log" 2>&1; r2=$?
[ "$r1" -ne 0 ] && [ "$r2" -ne 0 ] && [ -z "$(listing "$NOAPP")" ] \
  && grep -q "no keliver.portal.json" "$RUN/noapp-screen.log" && grep -q "no keliver.portal.json" "$RUN/noapp-component.log" \
  && ok "outside an app both refuse, say why, and write nothing" \
  || bad "outside an app: screen rc=$r1, component rc=$r2, files: $(listing "$NOAPP" | tr '\n' ' ')"
( cd "$NOAPP" && KELIVER_APP_DIR="$APP" bash "$BIN/keliver-new-screen.sh" Settings ) > "$RUN/appdir.log" 2>&1
[ -f "$APP/src/jsMain/kotlin/screens/settings.kt" ] && [ -z "$(listing "$NOAPP")" ] \
  && ok "KELIVER_APP_DIR names the app from anywhere" || bad "KELIVER_APP_DIR was not used"

echo ""
echo "scaffolders: $pass passed, $fail failed   ($RUN)"
[ "$fail" -eq 0 ]
