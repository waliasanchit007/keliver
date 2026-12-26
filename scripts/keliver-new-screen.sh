#!/bin/bash
# keliver new-screen — scaffold a portal-editable screen + hand-owned presenter.
# Usage, from the app's root (where keliver.portal.json is):
#   keliver-new-screen.sh <ScreenName>   (e.g. Profile)
# The APP is the working directory (or KELIVER_APP_DIR), never the script's
# parent: shipped in the tools bundle's bin/, the parent is the bundle.
set -euo pipefail
ROOT="${KELIVER_APP_DIR:-$PWD}"
NAME="${1:?usage: keliver-new-screen.sh <ScreenName>}"
[[ "$NAME" =~ ^[A-Z][A-Za-z0-9]*$ ]] || { echo "ScreenName must be UpperCamelCase (got: $NAME)"; exit 1; }
[ -f "$ROOT/keliver.portal.json" ] || {
  echo "no keliver.portal.json in $ROOT — run this from the app's root, or set KELIVER_APP_DIR" >&2
  exit 1
}
lower="$(echo "${NAME:0:1}" | tr '[:upper:]' '[:lower:]')${NAME:1}"
# The relay's default when the key is absent (PortalConfig.screensDir).
SCREENS_REL="$(python3 -c 'import json,sys;print(json.load(open(sys.argv[1])).get("screensDir","portal-app-lib/src/jsMain/kotlin/screens"))' "$ROOT/keliver.portal.json")"
SCREENS_DIR="$ROOT/$SCREENS_REL"
LOGIC_DIR="$(dirname "$SCREENS_DIR")/logic"
# The package of the app's existing screens, else one derived from the path
# after kotlin/ — never this repository's own package.
pkg_from() { grep -m1 -E '^[[:space:]]*package[[:space:]]' "$1" 2>/dev/null | tr -d '\r' | sed -E 's/^[[:space:]]*package[[:space:]]+//; s/[[:space:];].*$//' || true; }
# The package for a path relative to the app: what follows kotlin/ (or the
# whole path), each segment kept only if it is a Kotlin identifier.
pkg_of_path() { echo "$1" | sed -E 's#^(.*/)?kotlin/##; s#/+$##' | tr '/' '\n' | grep -E '^[A-Za-z_][A-Za-z0-9_]*$' | paste -sd. - || true; }
SCREENS_PKG=""
for f in "$SCREENS_DIR"/*.kt; do
  [ -e "$f" ] || continue
  SCREENS_PKG="$(pkg_from "$f")"; [ -n "$SCREENS_PKG" ] && break
done
[ -n "$SCREENS_PKG" ] || SCREENS_PKG="$(pkg_of_path "$SCREENS_REL")"
[ -n "$SCREENS_PKG" ] || { echo "cannot derive a Kotlin package from screensDir '$SCREENS_REL': add a screen with a package line first" >&2; exit 1; }
case "$SCREENS_PKG" in screens) LOGIC_PKG="logic" ;; *.screens) LOGIC_PKG="${SCREENS_PKG%.screens}.logic" ;; *) LOGIC_PKG="$SCREENS_PKG.logic" ;; esac
SCREEN_FILE="$SCREENS_DIR/$lower.kt"
PRESENTER_FILE="$LOGIC_DIR/${NAME}Presenter.kt"
[ -e "$SCREEN_FILE" ] && { echo "refusing to overwrite $SCREEN_FILE"; exit 1; }
[ -e "$PRESENTER_FILE" ] && { echo "refusing to overwrite $PRESENTER_FILE"; exit 1; }

# MS4-32: the app's line picks the template. An app whose keliver.portal.json names an
# appRuntime.keliverVersion on the 0.5 line (keliver-runtime-line.sh, beside this script) gets the
# Bindings form on the generated Compose API; any other app (0.4, or no version named) gets the 0.4
# widget-grammar screen, byte for byte as before. KELIVER_VERSION overrides the app's version (as it does
# for keliver-new-device-target.sh). Every refusal comes BEFORE the first directory is made: a refused run
# leaves the app as it was.
IS05=0
APP_KV="${KELIVER_VERSION:-}"
[ -n "$APP_KV" ] || APP_KV="$(python3 -c 'import json,sys
d=json.load(open(sys.argv[1]))
a=d.get("appRuntime") if isinstance(d,dict) else None
v=a.get("keliverVersion") if isinstance(a,dict) else None
print(v.strip() if isinstance(v,str) else "")' "$ROOT/keliver.portal.json" 2>/dev/null || true)"
if [ -n "$APP_KV" ]; then
  SELF="${BASH_SOURCE[0]}"
  while [ -L "$SELF" ]; do
    link="$(readlink "$SELF")"; case "$link" in /*) SELF="$link" ;; *) SELF="$(dirname "$SELF")/$link" ;; esac
  done
  HERE="$(cd "$(dirname "$SELF")" && pwd -P)"
  # The line picks the template: without its table the version cannot be read, and falling back to the
  # 0.4 screen would hand a 0.5 app widgets its host does not draw (refused, as keliver-new-device-target.sh does).
  [ -f "$HERE/keliver-runtime-line.sh" ] || { echo "error: keliver-runtime-line.sh is missing beside this script ($HERE)" >&2; exit 1; }
  # shellcheck source=keliver-runtime-line.sh
  . "$HERE/keliver-runtime-line.sh"
  keliver_zipline_line "$APP_KV" || { echo "error: $KELIVER_LINE_ERROR" >&2; exit 1; }
  keliver_version_at_least "$KELIVER_LINE" 0.5 && IS05=1
fi
mkdir -p "$SCREENS_DIR" "$LOGIC_DIR"

if [ "$IS05" = 1 ]; then
cat > "$SCREEN_FILE" <<EOF
package $SCREENS_PKG

import androidx.compose.runtime.Composable
import dev.keliver.compose.foundation.layout.Arrangement
import dev.keliver.compose.foundation.layout.Column
import dev.keliver.compose.foundation.layout.fillMaxSize
import dev.keliver.compose.foundation.layout.padding
import dev.keliver.compose.foundation.layout.safeDrawingPadding
import dev.keliver.compose.material3.Button
import dev.keliver.compose.material3.Text
import dev.keliver.compose.ui.Modifier
import dev.keliver.compose.ui.text.font.FontWeight
import dev.keliver.compose.ui.unit.dp
import dev.keliver.compose.ui.unit.sp

/** Scaffolded by keliver-new-screen — it only draws what its bindings say, and every node is portal-editable. */
@Composable
fun ${NAME}Screen(b: ${NAME}ScreenBindings) {
  Column(
    modifier = Modifier.fillMaxSize().safeDrawingPadding().padding(16.dp),
    verticalArrangement = Arrangement.spacedBy(8.dp),
  ) {
    Text(
      text = b.title,
      fontSize = 24.sp,
      fontWeight = FontWeight.Bold,
    )
    Button(onClick = { b.onPrimary() }) { Text("Continue") }
  }
}

/** The round-trip boundary: what the screen shows and can do. Implement it by hand; the portal never touches it. */
interface ${NAME}ScreenBindings {
  val title: String
  fun onPrimary()
}
EOF

cat > "$PRESENTER_FILE" <<EOF
package $LOGIC_PKG

import androidx.compose.runtime.Composable
import $SCREENS_PKG.${NAME}ScreenBindings

/** HAND-OWNED: produce ${NAME}Screen's bindings (Style B presenter): own the state and the actions here. */
@Composable
fun ${NAME}Presenter(): ${NAME}ScreenBindings {
  return object : ${NAME}ScreenBindings {
    override val title: String = "$NAME"
    override fun onPrimary() {}
  }
}
EOF
else
cat > "$SCREEN_FILE" <<EOF
package $SCREENS_PKG

import androidx.compose.runtime.Composable
import dev.keliver.layout.compose.Column
import dev.keliver.material.compose.StyledText

/** Scaffolded by keliver-new-screen — every node below is portal-editable. */
@Composable
fun ${NAME}Screen(b: ${NAME}ScreenBindings) {
  Column {
    StyledText(
      text = b.title,
      fontSize = 24,
      bold = true,
    )
  }
}

/** The round-trip boundary: implement this by hand; the portal never touches it. */
interface ${NAME}ScreenBindings {
  val title: String
}
EOF

cat > "$PRESENTER_FILE" <<EOF
package $LOGIC_PKG

import androidx.compose.runtime.Composable
import $SCREENS_PKG.${NAME}ScreenBindings

/** HAND-OWNED: produce ${NAME}Screen's bindings (Style B presenter). */
@Composable
fun ${NAME}Presenter(): ${NAME}ScreenBindings {
  return object : ${NAME}ScreenBindings {
    override val title: String = "$NAME"
  }
}
EOF
fi

echo "created  ${SCREEN_FILE#$ROOT/}   (package $SCREENS_PKG)"
echo "created  ${PRESENTER_FILE#$ROOT/}   (package $LOGIC_PKG)"
echo ""
echo "next:"
echo "  • show it where your app shows screens:  ${NAME}Screen(${NAME}Presenter())"
echo "    (HomeRoot() in logic/HomePresenter.kt if the app has it, which device/Main.kt calls; else device/Main.kt)"
echo "  • it is already editable: with keliver-portal running, pick '$lower' in the editor"
