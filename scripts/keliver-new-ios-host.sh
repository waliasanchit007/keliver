#!/usr/bin/env bash
#
# keliver new-ios-host — give a keliver-init app its own PRODUCTION iOS host:
# <app>/host-ios, a standalone Gradle build of a Kotlin framework plus an Xcode
# app around it, that renders your keliver-material screens from signed
# bundles, verified against your portal's public key, using only published
# dependencies (Maven Central). The iOS twin of keliver-new-production-host.sh.
#
#   keliver-new-ios-host.sh --bundle-server URL
#                           [--api-base-url URL]
#                           [--bundle-id ID]
#                           [--public-key-file PATH | --production-key PATH]
#                           [--channel NAME]
#                           [--pickers] [--overlays]
#   keliver-new-ios-host.sh --embed --into DIR [--module NAME]
#                           --bundle-server URL [--api-base-url URL]
#                           [--public-key-file PATH | --production-key PATH] [--channel NAME]
#                           [--pickers] [--overlays]
#   --pickers          Keliver 0.5 and later (the generated host, MS4-32): ship the
#   --overlays         Material 3 pickers group (date and time pickers) or the overlays
#                      group (AlertDialog, DropdownMenu, sheets, search bars, tooltips).
#                      A 0.5 host ships core, values, icons-core and coil by default and
#                      these only on request; a bundle that needs a group the host lacks
#                      is refused (compose-missing) until you ship a new build.
#                      Refused on the 0.4 line. The set is
#                      also the editor's (MS4-53): written to keliver.portal.json's
#                      composeGroups when it names none; refused when it names a group
#                      this host would not ship (scaffold every host of an app with one set).
#
# Run from the APP repo root (the directory holding keliver.portal.json). Needs
# macOS with Xcode to build; scaffolding itself needs only bash and python3.
#
#   --bundle-server    where published bundles are served: the portal relay
#                      (http://localhost:8077 from a simulator on this Mac) or
#                      anything serving its /bundles API. http:// gets an App
#                      Transport Security exception for that host only, and a
#                      release framework refuses http://.
#   --api-base-url     optional: the base URL guests' HostHttp requests go to.
#                      Without it the host provides no HostHttp.
#   --bundle-id        default: <your app package>.host
#   --embed            W2: write only the host framework's Gradle build into an
#                      EXISTING iOS app's directory, as DIR/NAME (default
#                      keliver-host-ios): the same Kotlin as the standalone host,
#                      a Gradle wrapper, KeliverScreen.swift and EMBED.md (the
#                      Xcode build phase and settings to add). No Xcode project
#                      is written or edited.
#   --channel          default: stable. The release channel this host takes from
#                      bundles/index.json besides stable (W4.4), e.g. beta for
#                      testers: lower-case letters, digits and '-'.
#   --public-key-file  default: keys/ed25519.pub in this app's portal store,
#                      found by keliver-store-path.sh. The key is written into
#                      host-ios/src/iosMain/kotlin/.../HostConfig.kt (it is
#                      public and belongs in git), so building needs no store.
#
#                      A private key has the same format as a public one, so a
#                      file cannot prove which it is. This refuses a file whose
#                      real path (links resolved) ends in .priv, and — whenever
#                      this app's store resolves — a key that is not that
#                      store's ed25519.pub. This never opens ed25519.priv.
#   --production-key   instead of --public-key-file: the PUBLIC key of a production
#                      key pair of its own, which is what a host you release should
#                      trust (keliver-publish --new-signing-key DIR makes one; pass
#                      DIR/ed25519.pub). The RELEASE build trusts it alone, so it
#                      does not run the bundles your development portal signs. DEBUG
#                      builds trust this app's store key instead, written to
#                      HostConfig.kt's PORTAL_DEBUG_PUBLIC_KEY_HEX when the store
#                      resolves. Refused: a .priv file, the key in an ed25519.priv
#                      beside it or in the store (compared, never printed), and the
#                      store's own key.
#   --release-trusts-development-key
#                      Keliver 0.5 and later: a release build fails when it trusts
#                      the development key (recorded in keliver-development-key.pub)
#                      unless HostConfig.kt's RELEASE_TRUSTS_DEVELOPMENT_KEY is true,
#                      which this writes: for builds you do not release. Before 0.5
#                      nothing refuses, and this does nothing.
#
# The host is production-ONLY: it verifies every bundle's signature, has no
# development path and no unverified fallback. Build for a simulator with
#   xcodebuild -project host-ios/iosApp.xcodeproj -scheme iosApp \
#     -sdk iphonesimulator -configuration Debug CODE_SIGNING_ALLOWED=NO build
# or open host-ios/iosApp.xcodeproj in Xcode. A device build needs your team
# and signing (host-ios/Configuration/Config.xcconfig).
#
# The Debug configuration also opens keliver-<app package>://keliver-debug/
# bundles?server=URL (the editor's "On a device" QR code: src/debuglink,
# iosApp/Info-Debug.plist, docs/DEVICE_HOST.md); no other configuration has it.
#
# Version overrides (normally unset): KELIVER_HOST_KELIVER_VERSION (default: the
# app's appRuntime.keliverVersion; when keliver.portal.json cannot be read or
# parsed, or names no appRuntime.keliverVersion, this refuses),
# KELIVER_HOST_ZIPLINE_VERSION, KELIVER_HOST_KOTLIN_VERSION,
# KELIVER_HOST_COMPOSE_VERSION. The defaults are the Keliver version's line in
# keliver-runtime-line.sh's table: upstream app.cash.zipline before 0.5.0,
# Keliver's fork dev.keliver.zipline from 0.5.0, never both.
#
# ALL-OR-NOTHING: everything is validated and staged before anything is written.
# A rejected input leaves the app byte-identical.
set -euo pipefail

# The versions come from keliver-runtime-line.sh's table for the app's line (below).
# Resolve a symlinked invocation to the real script, so the templates are found.
SELF="${BASH_SOURCE[0]}"
while [ -L "$SELF" ]; do
  link="$(readlink "$SELF")"; case "$link" in /*) SELF="$link" ;; *) SELF="$(dirname "$SELF")/$link" ;; esac
done
HERE="$(cd "$(dirname "$SELF")" && pwd -P)"

BUNDLE_SERVER=""; API_BASE_URL=""; APPLICATION_ID=""; KEY_FILE=""; PRODUCTION_KEY=false; PUBLIC_KEY_FLAG=false; CHANNEL="stable"
EMBED=false; INTO=""; MODULE="keliver-host-ios"; PICKERS=false; OVERLAYS=false; TRUSTS_DEV_KEY=false
need() { [ "$2" -ge 2 ] || { echo "$1 needs a value" >&2; exit 2; }; }
while [ $# -gt 0 ]; do
  case "$1" in
    --bundle-server)   need "$1" $#; BUNDLE_SERVER="$2"; shift 2 ;;
    --api-base-url)    need "$1" $#; API_BASE_URL="$2"; shift 2 ;;
    --bundle-id)       need "$1" $#; APPLICATION_ID="$2"; shift 2 ;;
    --public-key-file) need "$1" $#; KEY_FILE="$2"; PUBLIC_KEY_FLAG=true; shift 2 ;;
    --production-key)  need "$1" $#; KEY_FILE="$2"; PRODUCTION_KEY=true; shift 2 ;;
    --channel)         need "$1" $#; CHANNEL="$2"; shift 2 ;;
    --embed)           EMBED=true; shift ;;
    --pickers)         PICKERS=true; shift ;;
    --overlays)        OVERLAYS=true; shift ;;
    --release-trusts-development-key) TRUSTS_DEV_KEY=true; shift ;;
    --into)            need "$1" $#; INTO="$2"; shift 2 ;;
    --module)          need "$1" $#; MODULE="$2"; shift 2 ;;
    -h|--help)         sed -n '2,97p' "$SELF"; exit 0 ;;
    *)                 echo "unknown option: $1" >&2; exit 2 ;;
  esac
done

fail() { echo "keliver-new-ios-host: $*" >&2; echo "Nothing was written." >&2; exit 1; }

APP="$(pwd -P)"
[ -f "$APP/keliver.portal.json" ] || fail "no keliver.portal.json here — run from the app root."
if $EMBED; then
  [ -n "$INTO" ] || fail "--embed needs --into <the existing iOS app's directory>."
  [ -z "$APPLICATION_ID" ] || fail "--bundle-id is for the standalone host; an embedded host is a framework in YOUR app."
  [[ "$MODULE" =~ ^[A-Za-z][A-Za-z0-9_-]{0,63}$ ]] || fail "--module must be a plain directory name (got '$MODULE')."
  [ -d "$INTO" ] || fail "--into $INTO is not a directory."
  INTO="$(CDPATH= cd -- "$INTO" && pwd -P)"
  # The framework's module is KeliverHost; an app module of that name makes Swift
  # ignore `import KeliverHost` (measured).
  # (A target named KeliverHost counts too: PRODUCT_NAME defaults to $(TARGET_NAME).)
  if grep -rqsiE '(PRODUCT_(NAME|MODULE_NAME)|^[[:space:]]*name) = "?KeliverHost"?;' --include=project.pbxproj \
       --exclude-dir=Pods --exclude-dir=node_modules --exclude-dir=.git --exclude-dir=build "$INTO" 2>/dev/null; then
    fail "an Xcode project under $INTO names a product, module or target KeliverHost, the framework's module name; rename it first."
  fi
  TARGET="$INTO/$MODULE"
else
  [ -z "$INTO" ] || fail "--into is only for --embed."
  TARGET="$APP/host-ios"
fi
[ -e "$TARGET" ] && fail "$TARGET already exists — refusing to overwrite."
[ -x "$APP/gradlew" ] || fail "no executable ./gradlew in the app root: the Xcode build phase runs ./gradlew -p host-ios."

# The templates sit beside this script in the repository (scripts/templates) and
# one level up in the tools bundle (templates/).
TEMPLATES=""
for t in "$HERE/templates/ios-host" "$HERE/../templates/ios-host"; do
  [ -f "$t/build.gradle" ] && { TEMPLATES="$(cd "$t" && pwd -P)"; break; }
done
[ -n "$TEMPLATES" ] || fail "the iOS host templates are missing (looked in $HERE/templates and $HERE/../templates)."

# ONE URL grammar, shared with build.gradle and the host's Origins.kt: plain
# ASCII, a host name or [IPv6] (no user@), an optional port and path, and no
# query, fragment or '$'. The values become Kotlin string literals, where '$'
# would be a template, and both hosts append their own paths and queries.
URL_RE='^https?://(\[[0-9A-Fa-f:.]+\]|[A-Za-z0-9.-]+)(:[0-9]{1,5})?(/[A-Za-z0-9._~/%-]*)?$'
URL_RULE="an http:// or https:// URL: plain ASCII, a host name or [IPv6] (no user@), an optional port and path, without a query, fragment or '\$'"
[ -n "$BUNDLE_SERVER" ] || fail "--bundle-server is required (e.g. http://localhost:8077 for a simulator reaching this Mac's relay)."
[[ "$BUNDLE_SERVER" =~ $URL_RE ]] || fail "--bundle-server must be $URL_RULE (got '$BUNDLE_SERVER')."
[ -z "$API_BASE_URL" ] || [[ "$API_BASE_URL" =~ $URL_RE ]] || fail "--api-base-url must be $URL_RULE (got '$API_BASE_URL')."
[[ "$CHANNEL" =~ ^[a-z0-9][a-z0-9-]{0,31}$ ]] || fail "--channel must be lower-case letters, digits and '-', at most 32 (got '$CHANNEL')."
VERSION_RE='^[0-9A-Za-z.+-]+$'

# The app's package: every screen declares <root>.screens (the keliver-init
# layout, the same rule keliver-new-device-target.sh uses).
ROOT_PKG="$(python3 - "$APP" <<'PY'
import glob, os, re, sys
app = sys.argv[1]
pkgs = set()
for f in glob.glob(os.path.join(app, 'src/jsMain/kotlin/screens/*.kt')):
    m = re.search(r'^\s*package\s+([A-Za-z_][A-Za-z0-9_.]*)\s*$', open(f, encoding='utf-8').read(), re.M)
    if m: pkgs.add(m.group(1))
if len(pkgs) != 1 or not next(iter(pkgs)).endswith('.screens'):
    print("ERROR screens under src/jsMain/kotlin/screens/ must all declare one '<package>.screens' (found: %s)" % (sorted(pkgs) or 'none'))
    raise SystemExit(3)
print(next(iter(pkgs))[: -len('.screens')])
PY
)" || fail "${ROOT_PKG#ERROR }"
PACKAGE="$ROOT_PKG.host"
# ED3, the Debug configuration only: the debug link (src/debuglink, iosApp/Info-Debug.plist) that
# points the host at the relay's device proxy. Its scheme is `keliver-` and the app's package
# (lower case, '_' as '-'), the rule the relay's GET /device-proxy uses for the editor's QR code
# (the same rule as keliver-new-production-host.sh). Any port from 1024 up, so moving the proxy
# (KELIVER_DEVICE_PROXY_PORT) needs no change to the host.
DEBUG_LINK_SCHEME="keliver-$(printf '%s' "$ROOT_PKG" | tr 'A-Z_' 'a-z-')"
# The Keliver version the GUEST uses, so host and guest do not drift apart. It picks the whole
# toolchain (keliver-runtime-line.sh), so a keliver.portal.json that cannot be read or parsed, or names no
# appRuntime.keliverVersion, is refused rather than read as some default version.
if [ -n "${KELIVER_HOST_KELIVER_VERSION:-}" ]; then
  KELIVER_VERSION="$KELIVER_HOST_KELIVER_VERSION"
else
  KELIVER_VERSION="$(python3 -c "import json,sys
try:
    d = json.load(open(sys.argv[1], encoding='utf-8'))
except Exception as e:
    print('ERROR keliver.portal.json cannot be read or parsed (%s: %s). Fix it, or set KELIVER_HOST_KELIVER_VERSION.' % (type(e).__name__, e)); sys.exit(3)
v = d.get('appRuntime', {}).get('keliverVersion') if isinstance(d, dict) and isinstance(d.get('appRuntime'), dict) else None
if not isinstance(v, str) or not v.strip():
    print('ERROR keliver.portal.json names no appRuntime.keliverVersion, which picks this host\'s Keliver libraries and toolchain. Add it (the version the app\'s guest uses, as keliver-init writes it), or set KELIVER_HOST_KELIVER_VERSION.'); sys.exit(3)
print(v.strip())" "$APP/keliver.portal.json")" || fail "${KELIVER_VERSION#ERROR }"
fi
[[ "$KELIVER_VERSION" =~ $VERSION_RE ]] || fail "the Keliver version '$KELIVER_VERSION' is not a version."
# NF2: Keliver 0.5.0 and later build on Keliver's Zipline fork (QuickJS 2026), its group, plugin id
# and toolchain; earlier versions keep upstream Zipline, which their libraries were built against.
[ -f "$HERE/keliver-runtime-line.sh" ] || fail "keliver-runtime-line.sh is missing beside this script ($HERE)."
# shellcheck source=keliver-runtime-line.sh
. "$HERE/keliver-runtime-line.sh"
keliver_zipline_line "$KELIVER_VERSION" || fail "$KELIVER_LINE_ERROR"
# NF5 H0: what the line's libraries have that older ones do not is in the line's own files, the
# Android host's src/line-<line>/kotlin/ (one source for both hosts): KeliverLine.kt (host features
# handed to Treehouse, TreehouseContent's back gate) and HostFeatures.kt (the host features the host
# implements, none on the 0.4 line). Every other file of the host is the same Kotlin on every line.
# The last good record's release identity and the host features' test are the Android host's files
# too.
PH_SRC="$(dirname "$TEMPLATES")/production-host/src"
LINE_SRC="$PH_SRC/line-$KELIVER_LINE/kotlin"
[ -f "$LINE_SRC/KeliverLine.kt" ] && [ -f "$LINE_SRC/HostFeatures.kt" ] \
  || fail "these templates have no host files for the $KELIVER_LINE line ($LINE_SRC)."
[ -f "$PH_SRC/main/kotlin/ReleaseIdentity.kt" ] && [ -f "$PH_SRC/test/kotlin/HostFeaturesTest.kt" ] \
  || fail "the Android host's templates are missing ($PH_SRC)."
# MS4-32: the line's widget libraries (the Android host's src/line-<line>/dependencies, the same two
# artifacts on both hosts), one build.gradle line each, at the template's @@LINE_DEPENDENCIES@@.
[ -f "$LINE_SRC/../dependencies" ] || fail "these templates have no dependency list for the $KELIVER_LINE line ($LINE_SRC/../dependencies)."
LINE_DEPENDENCIES="$(cat "$LINE_SRC/../dependencies")"
# MS4-32 slice 2 (D4): the line's generated-API libraries the shared source set (HostFeatures.kt, which reads
# each group's `ComposeApi` constants; compiled for the JVM target's checks too) needs, and the optional
# groups (the Android host's src/line-<line>/groups/): pickers and overlays, only on request. The 0.4 line has
# neither.
LINE_COMMON_DEPENDENCIES=""
GROUP_FILES=""
if [ -d "$LINE_SRC/../groups" ]; then
  [ -f "$LINE_SRC/../dependencies-common" ] || fail "these templates have no common dependency list for the $KELIVER_LINE line."
  LINE_COMMON_DEPENDENCIES="$(cat "$LINE_SRC/../dependencies-common")"
  for g in pickers overlays; do
    want=false; [ "$g" = pickers ] && want=$PICKERS; [ "$g" = overlays ] && want=$OVERLAYS
    p="no-"
    if $want; then
      p=""
      [ -f "$LINE_SRC/../dependencies-$g" ] || fail "these templates have no $g group for the $KELIVER_LINE line."
      LINE_DEPENDENCIES="$LINE_DEPENDENCIES"$'\n'"$(cat "$LINE_SRC/../dependencies-$g")"
      LINE_COMMON_DEPENDENCIES="$LINE_COMMON_DEPENDENCIES"$'\n'"$(cat "$LINE_SRC/../dependencies-$g")"
    fi
    [ -f "$LINE_SRC/../groups/$p$g.kt" ] && [ -f "$LINE_SRC/../groups/$p$g-level.kt" ] \
      || fail "these templates have no $g group files for the $KELIVER_LINE line."
    GROUP_FILES="$GROUP_FILES $LINE_SRC/../groups/$p$g.kt $LINE_SRC/../groups/$p$g-level.kt"
  done
  # What the host needs from libraries newer than 0.5.0: the guest's word on the system bars' icons (0.5.1). An app on 0.5.0 gets the
  # files that stand for its absence, and its host then declares no keliver.systemBars@1.
  p="no-"; if keliver_version_at_least "$KELIVER_VERSION" 0.5.1; then p=""; fi
  [ -f "$LINE_SRC/../groups/${p}guest-bars.kt" ] && [ -f "$LINE_SRC/../groups/${p}guest-bars-level.kt" ] \
    || fail "these templates have no guest-bars files for the $KELIVER_LINE line."
  GROUP_FILES="$GROUP_FILES $LINE_SRC/../groups/${p}guest-bars.kt $LINE_SRC/../groups/${p}guest-bars-level.kt"
  # MS4-53 slice 2 (owner decision 7): the app's group set, which the editor offers (keliver.portal.json's
  # composeGroups): written when the file names none, refused when it names a group this host would not ship.
  keliver_compose_groups_check "$APP/keliver.portal.json" "$PICKERS" "$OVERLAYS" || fail "$KELIVER_COMPOSE_GROUPS_ERROR"
elif $PICKERS || $OVERLAYS; then
  fail "--pickers and --overlays are for Keliver 0.5 and later; the $KELIVER_LINE line's host has no such groups."
fi
# The line's toolchain (keliver-runtime-line.sh's table), each overridable.
ZIPLINE_VERSION="${KELIVER_HOST_ZIPLINE_VERSION:-$TOOLCHAIN_ZIPLINE}"
KOTLIN_VERSION="${KELIVER_HOST_KOTLIN_VERSION:-$TOOLCHAIN_KOTLIN}"
COMPOSE_VERSION="${KELIVER_HOST_COMPOSE_VERSION:-$TOOLCHAIN_COMPOSE}"
for v in "$ZIPLINE_VERSION" "$KOTLIN_VERSION" "$COMPOSE_VERSION"; do
  [[ "$v" =~ $VERSION_RE ]] || fail "a KELIVER_HOST_*_VERSION override is not a version: '$v'."
done
# Coil, its Ktor fetcher and Ktor's Darwin engine: from the 0.5 line, keliver-image at this app's
# Keliver version, so they are the versions Keliver's libraries resolve (a Kotlin/Native host with a
# mismatched Ktor fails only when the missing symbol is reached); before it, pinned as always.
IMAGE_DEPENDENCIES="$(keliver_line_image_dependencies ios "$KELIVER_VERSION")" \
  || fail "keliver-runtime-line.sh has no image dependencies for Keliver $KELIVER_VERSION."
[ -n "$APPLICATION_ID" ] || APPLICATION_ID="$PACKAGE"
ID_RE='^[A-Za-z][A-Za-z0-9-]*(\.[A-Za-z0-9-]+)+$'
[[ "$APPLICATION_ID" =~ $ID_RE ]] || fail "--bundle-id must look like com.example.app (got '$APPLICATION_ID')."
NAME=""
for f in "$APP/settings.gradle" "$APP/settings.gradle.kts"; do
  [ -f "$f" ] || continue
  NAME="$( { sed -n "s/^[[:space:]]*rootProject\.name[[:space:]]*=[[:space:]]*['\"]\([^'\"]*\)['\"].*/\1/p" "$f" || true; } | head -1)"
  [ -n "$NAME" ] && break
done
[ -n "$NAME" ] || NAME="$(basename "$APP")"
[[ "$NAME" =~ ^[A-Za-z0-9._-]+$ ]] || NAME="app"
# The app's PRODUCT_NAME is also its Swift module name, so it must not be the
# framework's module name, KeliverHost (measured: the import is then ignored).
PRODUCT_NAME="$(python3 -c "import re,sys; n=re.sub(r'[^A-Za-z0-9]', '', sys.argv[1]) or 'App'; n=n[0].upper()+n[1:]; n=n if n[0].isalpha() else 'App'+n; p=n+'Host'; print(p+'App' if p.lower()=='keliverhost' else p)" "$NAME")"

# The public key: an explicit file, or this app's store's ed25519.pub.
[ -f "$HERE/keliver-production-key.sh" ] || fail "keliver-production-key.sh is missing beside this script ($HERE)."
# shellcheck source=keliver-production-key.sh
. "$HERE/keliver-production-key.sh"
if $PRODUCTION_KEY && $PUBLIC_KEY_FLAG; then
  fail "--production-key and --public-key-file both name the key the release build trusts: pass one of them."
fi
if $PRODUCTION_KEY && [ -z "$KEY_FILE" ]; then
  fail "--production-key needs a file: the ed25519.pub of your production key pair."
fi
STORE_PUB=""; RESOLVE_WHY=""; RESOLVE_ERR="$(mktemp "${TMPDIR:-/tmp}/keliver-resolve.XXXXXX")"
RESOLVE="$HERE/keliver-store-path.sh"
STORE=""
if [ -x "$RESOLVE" ]; then
  # Status checked: a refusal or an error leaves STORE empty, never a guess.
  STORE="$("$RESOLVE" "$APP" 2>"$RESOLVE_ERR")" || STORE=""
fi
case "$STORE" in
  /*) [ -f "$STORE/keys/ed25519.pub" ] && STORE_PUB="$STORE/keys/ed25519.pub"
      [ -n "$STORE_PUB" ] || RESOLVE_WHY="the store ($STORE) has no keys/ed25519.pub yet" ;;
  *)  RESOLVE_WHY="the store did not resolve: $(tr '\n' ' ' < "$RESOLVE_ERR" 2>/dev/null | cut -c1-300)" ;;
esac
rm -f "$RESOLVE_ERR"
if [ -z "$KEY_FILE" ]; then
  [ -n "$STORE_PUB" ] || fail "no public key from this app's portal store ($RESOLVE_WHY). Start this app's portal once (keliver-portal) so it creates its signing identity, or pass --public-key-file."
  KEY_FILE="$STORE_PUB"
fi
[ -f "$KEY_FILE" ] || fail "no such file: $KEY_FILE"
REAL_KEY="$(python3 -c 'import os,sys; print(os.path.realpath(sys.argv[1]))' "$KEY_FILE")"
case "$(basename "$KEY_FILE")|$(basename "$REAL_KEY")" in
  *.priv\|*|*\|*.priv) fail "refusing a private key ($KEY_FILE -> $REAL_KEY); the host needs the PUBLIC key." ;;
esac
KEY_HEX="$(tr -d '[:space:]' < "$KEY_FILE")"
[[ "$KEY_HEX" =~ ^[0-9a-fA-F]{64}$ ]] || fail "$KEY_FILE is not a 64-hex-digit Ed25519 public key."
KEY_ORIGIN="$KEY_FILE"; DEBUG_KEY_HEX=""
if $PRODUCTION_KEY; then
  keliver_check_production_key
  KEY_ORIGIN="$KEY_FILE (a production key of its own)"
elif [ -n "$STORE_PUB" ]; then
  if [ "$KEY_HEX" != "$(tr -d '[:space:]' < "$STORE_PUB")" ]; then
    fail "$KEY_FILE is not this app's public key ($STORE_PUB differs). If it is the public half of a production key of its own, pass it with --production-key: the release build then trusts it, and debug builds this app's development key. A file that is not an ed25519.pub may also be a private key under another name."
  fi
  KEY_ORIGIN="$KEY_FILE (matches this app's store)"
else
  echo "note: $KEY_FILE could not be checked against this app's portal store ($RESOLVE_WHY)." >&2
  echo "      A private key looks exactly like a public one; make sure this is ed25519.pub." >&2
  keliver_key_unchecked
  KEY_ORIGIN="$KEY_FILE (NOT checked against a store)"
fi

# --- stage everything, then move it into place in one step -----------------
for v in "$NAME" "$PACKAGE" "$APPLICATION_ID" "$BUNDLE_SERVER" "$API_BASE_URL" "$PRODUCT_NAME"; do
  case "$v" in *@@*) fail "a value contains '@@', which the templates use as placeholders: '$v'." ;; esac
done
STAGE="$(mktemp -d "$(dirname "$TARGET")/.$(basename "$TARGET").XXXXXX")"
chmod 755 "$STAGE"
trap 'rm -rf "$STAGE"' EXIT
PKG_PATH="${PACKAGE//.//}"
# The App Transport Security block: an exception for each http:// host given,
# nothing for https://. For development only: a release build refuses any of it
# (build.gradle: checkReleaseUrls).
ATS_BLOCK="$(python3 - "$BUNDLE_SERVER" "$API_BASE_URL" <<'PY'
import re, sys
hosts = []
for url in sys.argv[1:]:
    m = re.match(r'^http://(\[[^\]]+\]|[^/:?#]+)', url)
    if m and m.group(1).lower() not in hosts: hosts.append(m.group(1).lower())
if hosts:
    print('\t<key>NSAppTransportSecurity</key>\n\t<dict>\n\t\t<key>NSExceptionDomains</key>\n\t\t<dict>')
    for h in hosts:
        print('\t\t\t<key>%s</key>\n\t\t\t<dict>\n\t\t\t\t<key>NSExceptionAllowsInsecureHTTPLoads</key>\n\t\t\t\t<true/>\n\t\t\t</dict>' % h.strip('[]'))
    print('\t\t</dict>\n\t</dict>')
PY
)"
# The Debug configuration's (iosApp/Info-Debug.plist): the same exceptions, and local networking
# (an IP literal on this network, the device proxy a debug link names) — never in a release build.
ATS_DEBUG_BLOCK="$(python3 - "$BUNDLE_SERVER" "$API_BASE_URL" <<'PY'
import re, sys
hosts = []
for url in sys.argv[1:]:
    m = re.match(r'^http://(\[[^\]]+\]|[^/:?#]+)', url)
    if m and m.group(1).lower() not in hosts: hosts.append(m.group(1).lower())
print('\t<key>NSAppTransportSecurity</key>\n\t<dict>\n\t\t<key>NSAllowsLocalNetworking</key>\n\t\t<true/>')
if hosts:
    print('\t\t<key>NSExceptionDomains</key>\n\t\t<dict>')
    for h in hosts:
        print('\t\t\t<key>%s</key>\n\t\t\t<dict>\n\t\t\t\t<key>NSExceptionAllowsInsecureHTTPLoads</key>\n\t\t\t\t<true/>\n\t\t\t</dict>' % h.strip('[]'))
    print('\t\t</dict>')
print('\t</dict>')
PY
)"
# Edge to edge (the 0.5 line, as its Android host's own MainActivity marks it): no safe-area padding at the root, with
# HostConfig.kt's PAD_ROOT bringing it back, and the host's own screens keeping clear of the bars. The 0.4 line's output is unchanged.
LINE_HOST_CONFIG=""; ROOT_SAFE_AREA="true"; HOST_SCREEN_ALWAYS=""
# The lowest sequence starts at 1 on the 0.5 line, so a bundle with no signed sequence is refused from the first release, and a
# release framework at 0 fails unless ALLOW_ANY_SEQUENCE says so (as keliver.allowAnySequence on Android). 0.4 keeps 0 and its warning.
MIN_SEQUENCE=0; LINE_SEQUENCE_CHECK=""; LINE_SEQUENCE_NOTE=""
# The app's own name (the 0.5 line): the host refuses a bundle signed for another app (keliver.app; docs/DEVICE_HOST.md, "The signed app").
APP_NAME=""; LINE_CONFIG_CHECKS=""
# The 0.5 line's release build does not trust the development key unless HostConfig.kt says it may.
RECORDS_DEV_KEY=false
AT_NONE="at 0 a new install runs any bundle your key ever signed"
if [ -f "$LINE_SRC/../android/MainActivity.kt" ]; then
  LINE_HOST_CONFIG=$'\n\n// The screen is edge to edge: the screens handle the window insets (docs/DEVICE_HOST.md, "Edge to edge").\n// true pads the whole screen to the safe area instead, for an app whose screens do not handle them.\ninternal const val PAD_ROOT: Boolean = false\n\n// The host\'s own screens (loading, unavailable) keep clear of the bars either way.\ninternal const val HOST_SCREENS_KEEP_CLEAR: Boolean = true'
  # What the guest may use before it is ended: the 0.5 line's Treehouse has the limits.
  LINE_HOST_CONFIG+=$'\n\n// What the guest\'s code may use before it is ended as a failure of its screen (docs/DEVICE_HOST.md, "A guest that does not\n// answer, or needs too much memory"): the milliseconds one task (a frame, an event, a timer) may keep the guest\'s thread, and\n// the bytes its engine may use. 0 is no limit.\ninternal const val GUEST_TURN_LIMIT_MILLIS: Long = 10_000L\ninternal const val GUEST_MEMORY_LIMIT_BYTES: Long = 268_435_456L'
  # What the guest prints: the 0.5 line's Treehouse hands it to the host.
  LINE_HOST_CONFIG+=$'\n\n// Whether a release build writes what the guest prints (println, console.log) to the device\'s log, where others may read it.\n// A debug build always does (docs/DEVICE_HOST.md, "What a guest prints").\ninternal const val GUEST_LOG_IN_RELEASE: Boolean = false'
  ROOT_SAFE_AREA="PAD_ROOT"
  HOST_SCREEN_ALWAYS=" || HOST_SCREENS_KEEP_CLEAR"
  MIN_SEQUENCE=1
  LINE_HOST_CONFIG="$LINE_HOST_CONFIG"$'\n\n// true: a release build may have MIN_SEQUENCE 0 and run any bundle your key signed, one with no signed\n// sequence too. false (the default): the build refuses 0.\ninternal const val ALLOW_ANY_SEQUENCE: Boolean = false'
  LINE_SEQUENCE_CHECK=$'\n    def anySequence = (hostConfig.text =~ /(?m)^[ \\t]*(?:internal )?const val ALLOW_ANY_SEQUENCE: Boolean = true(?![A-Za-z0-9_])/).find()\n    if (!lowest && !anySequence) {\n      throw new GradleException(\'HostConfig.kt: MIN_SEQUENCE is 0, so a new install of this build would run any bundle your key ever signed. \' +\n        \'Write `internal const val MIN_SEQUENCE: Long = 1L` before your first release, and before each later one the newest sequence you have published to every host \' +\n        \'(bundles/index.json). For a build that must run bundles with no signed sequence, write `internal const val ALLOW_ANY_SEQUENCE: Boolean = true`.\')\n    }\n    if (lowest == 1) {\n      logger.warn(\'keliver: warning: MIN_SEQUENCE is still 1 (HostConfig.kt), so a new install runs any bundle your key signed with a sequence. \' +\n        \'Before each store release after the first, set it to the newest sequence you have published to every host (bundles/index.json).\')\n    }\n    // A policy is set in code, which this build does not see: a note, not a warning.\n    def api = (hostConfig.text =~ /(?m)^[ \\t]*(?:internal )?const val API_BASE_URL: String = "([^"]+)"/)\n    if (api.find()) {\n      logger.lifecycle("keliver: note: without a requestPolicy (Keliver.shared) a guest may call every path under ${api.group(1)}. " +\n        \'This build cannot see whether your app sets one; docs/DEVICE_HOST.md, "RequestPolicy".\')\n    }'
  # The development key: checked in the same release-only task (LINE_HOST_CONFIG holds the setting, below).
  RECORDS_DEV_KEY=true
  LINE_SEQUENCE_CHECK+=$'\n    // A release build that trusts the development key runs every bundle a development portal signs. The key is the one\n    // the scaffolder recorded (keliver-development-key.pub, one a line) or HostConfig.kt\'s debug key.\n    def recorded = file(\'keliver-development-key.pub\')\n    def development = ((recorded.isFile() ? recorded.readLines() : []) + configValue(\'PORTAL_DEBUG_PUBLIC_KEY_HEX\'))\n      .findAll { it?.trim() }.collect { it.trim().toLowerCase() }\n    def trusted = [\'PORTAL_PUBLIC_KEY_HEX\', \'PORTAL_NEXT_PUBLIC_KEY_HEX\'].findAll { configValue(it)?.toLowerCase() in development }\n    if (trusted && !(hostConfig.text =~ /(?m)^[ \\t]*(?:internal )?const val RELEASE_TRUSTS_DEVELOPMENT_KEY: Boolean = true(?![A-Za-z0-9_])/).find()) {\n      throw new GradleException("HostConfig.kt: ${trusted.join(\' and \')} is the development key of this app, so this release build would run every bundle " +\n        \'a development portal signs. Give it a key of its own (scaffold with --production-key <dir>/ed25519.pub), or, for a build you do not release, \' +\n        \'write `internal const val RELEASE_TRUSTS_DEVELOPMENT_KEY: Boolean = true` (--release-trusts-development-key).\')\n    }'
  LINE_SEQUENCE_NOTE=$'\n// It starts at 1: a bundle with no signed sequence is refused. At 0 a release\n// build fails, unless ALLOW_ANY_SEQUENCE (below) is true.'
  AT_NONE="it is 1 now, so until you raise it a new install runs any bundle your key signed with a sequence; a release build at 0 fails"
  APP_NAME="$(keliver_app_name "$APP")" \
    || fail "appName in keliver.portal.json must be letters, digits, '.', '_' and '-', at most 64, a letter or digit first (got '$APP_NAME')."
  LINE_HOST_CONFIG="$LINE_HOST_CONFIG"$'\n\n// This app\'s name, as its bundles are signed for it: "appName" in keliver.portal.json, which must be the\n// same. A bundle signed for another app is refused, so two apps that share a signing key do not run each\n// other\'s; one that names no app is not. Empty: the name is not looked at.\ninternal const val APP_NAME: String = "'"$APP_NAME"'"'
  LINE_HOST_CONFIG="$LINE_HOST_CONFIG"$'\n\n// false (the default): a release build that trusts the development key (keliver-development-key.pub, or\n// PORTAL_DEBUG_PUBLIC_KEY_HEX) fails. true only for a build you do not release.\ninternal const val RELEASE_TRUSTS_DEVELOPMENT_KEY: Boolean = '"$TRUSTS_DEV_KEY"
  # File protection (IosSqlHost.kt: FILE_PROTECTION).
  LINE_HOST_CONFIG+=$'\n\n// The data protection of the guest\'s database, the bundle cache and the saved frames. false: they can be read after\n// the first unlock since a restart, also while the phone is locked. true: only while it is unlocked, so nothing that\n// runs the guest or downloads bundles while it is locked can read or write them.\ninternal const val FILE_PROTECTION_COMPLETE: Boolean = false'
  # The host's look while a bundle loads (KeliverLook in KeliverLine.kt), as keliver.look on Android.
  LINE_HOST_CONFIG+=$'\n\n// What a person sees while a bundle loads: "system" (the phone\'s light or dark setting; empty is the same),\n// "light", "dark", or a background colour as "#RRGGBB". Write the one your first screen has, if it does not\n// follow the phone (docs/DEVICE_HOST.md, "The host\'s look").\ninternal const val HOST_LOOK: String = ""'
  LINE_CONFIG_CHECKS=$'\n    def look = configValue(\'HOST_LOOK\')\n    if (look == null || !(look in [\'\', \'system\', \'light\', \'dark\'] || look ==~ /#[0-9a-fA-F]{6}/)) {\n      throw new GradleException("HostConfig.kt: HOST_LOOK must be system, light, dark, a colour as #RRGGBB, or empty (got \'$look\').")\n    }'
  LINE_CONFIG_CHECKS+=$'\n    def appName = configValue(\'APP_NAME\')\n    if (appName == null || (appName && !(appName ==~ /[A-Za-z0-9][A-Za-z0-9._-]{0,63}/))) {\n      throw new GradleException("HostConfig.kt: APP_NAME must be letters, digits, \'.\', \'_\' and \'-\', at most 64, a letter or digit first, or empty (got \'$appName\').")\n    }'
fi
# The line's own settings of the framework (the 0.5 line: a smaller release build). The 0.4 line has none, and its output is unchanged.
LINE_FRAMEWORK=""; [ ! -f "$LINE_SRC/../ios-framework" ] || LINE_FRAMEWORK="$(cat "$LINE_SRC/../ios-framework")"
[ "$KELIVER_LINE" = 0.4 ] || [ -n "$LINE_FRAMEWORK" ] || fail "the $KELIVER_LINE line's framework settings are missing ($LINE_SRC/../ios-framework)."
# The 0.5 line's Benchmark configuration may measure against a loopback server over http (checkReleaseUrls). 0.4 has no such file.
LINE_LOOPBACK=""; LINE_LOOPBACK_PLIST=""
if [ -f "$LINE_SRC/../ios-gradle/loopback.gradle" ]; then
  LINE_LOOPBACK="$(cat "$LINE_SRC/../ios-gradle/loopback.gradle")"
  # A line of its own after the Info.plist is read: the two loopback names' plain http exceptions are then not counted.
  # One that takes in subdomains or lowers TLS still is, and so is every NSAllows switch.
  LINE_LOOPBACK_PLIST=$'\n'"    if (measuring) ats.domains.removeAll { it.name in ['127.0.0.1', 'localhost'] && it.http && !it.subdomains && !it.tls }"
fi
subst() { # <src> <dst>
  mkdir -p "$(dirname "$2")"
  python3 - "$1" "$2" "$NAME" "$PACKAGE" "$APPLICATION_ID" "$BUNDLE_SERVER" "$API_BASE_URL" \
    "$KELIVER_VERSION" "$ZIPLINE_VERSION" "$KOTLIN_VERSION" "$COMPOSE_VERSION" "$KEY_HEX" "$PRODUCT_NAME" \
    "$PKG_PATH" "$ATS_BLOCK" "$CHANNEL" "$DEBUG_LINK_SCHEME" "$ATS_DEBUG_BLOCK" "$ZIPLINE_GROUP" "$ZIPLINE_PLUGIN_ID" \
    "$TOOLCHAIN_COROUTINES" "$TOOLCHAIN_SERIALIZATION" "$IMAGE_DEPENDENCIES" "$LINE_DEPENDENCIES" "$LINE_COMMON_DEPENDENCIES" \
    "$LINE_HOST_CONFIG" "$ROOT_SAFE_AREA" "$HOST_SCREEN_ALWAYS" "$EMBED" \
    "$MIN_SEQUENCE" "$LINE_SEQUENCE_CHECK" "$LINE_SEQUENCE_NOTE" "$LINE_CONFIG_CHECKS" "$LINE_FRAMEWORK" \
    "$LINE_LOOPBACK" "$LINE_LOOPBACK_PLIST" <<'PY'
import re, sys
src, dst, name, pkg, bid, server, api, kv, zv, ktv, cv, key, product, pkgpath, ats, channel, link_scheme, ats_debug, zg, zid, \
    coroutines, serialization, image_deps, line_deps, common_deps, host_config, root_safe_area, host_screen, embed, \
    min_sequence, sequence_check, sequence_note, config_checks, framework, loopback, loopback_plist = sys.argv[1:37]
s = open(src, encoding='utf-8').read()
# The line's shared-source-set libraries (the 0.5 line's generated API constants), at the placeholder's indent;
# a line without any (0.4) loses the placeholder's whole line.
s = re.sub(r'(?m)^([ \t]*)@@LINE_COMMON_DEPENDENCIES@@\n',
           lambda m: ''.join(m.group(1) + d + '\n' for d in common_deps.splitlines()), s)
# The line's framework settings, at the placeholder's indent; a line without any loses the placeholder's whole line.
s = re.sub(r'(?m)^([ \t]*)@@LINE_FRAMEWORK@@\n', lambda m: ''.join(m.group(1) + d + '\n' for d in framework.splitlines()), s)
# The image and the line's widget dependencies are one line each, at the placeholder's indent.
s = re.sub(r'(?m)^([ \t]*)@@IMAGE_DEPENDENCIES@@$',
           lambda m: '\n'.join(m.group(1) + d for d in image_deps.splitlines()), s)
s = re.sub(r'(?m)^([ \t]*)@@LINE_DEPENDENCIES@@$',
           lambda m: '\n'.join(m.group(1) + d for d in line_deps.splitlines()), s)
for k, v in {'NAME': name, 'PACKAGE': pkg, 'BUNDLE_ID': bid, 'BUNDLE_SERVER': server,
             'API_BASE_URL': api, 'KELIVER_VERSION': kv, 'ZIPLINE_VERSION': zv,
             'ZIPLINE_GROUP': zg, 'ZIPLINE_PLUGIN_ID': zid,
             'COROUTINES_VERSION': coroutines, 'SERIALIZATION_VERSION': serialization,
             'KOTLIN_VERSION': ktv, 'COMPOSE_VERSION': cv, 'KEY_HEX': key.lower(),
             'PRODUCT_NAME': product, 'PKG_PATH': pkgpath, 'CHANNEL': channel,
             'DEBUG_LINK_SCHEME': link_scheme, 'OWNS_COIL_SINGLETON': 'false' if embed == 'true' else 'true',
             # Linking the 0.5 line's release framework needs more than 4 GB once a host has every group (docs/DEVICE_HOST.md, "App size").
             'LINK_HEAP': '6g' if framework else '4g',
             'LINE_HOST_CONFIG': host_config, 'ROOT_SAFE_AREA': root_safe_area, 'HOST_SCREEN_ALWAYS': host_screen,
             'MIN_SEQUENCE': min_sequence, 'LINE_SEQUENCE_CHECK': sequence_check, 'LINE_SEQUENCE_NOTE': sequence_note,
             'LINE_CONFIG_CHECKS': config_checks,
             'LINE_LOOPBACK': loopback, 'LINE_LOOPBACK_PLIST': loopback_plist,
             'ATS_DEBUG_BLOCK': ats_debug + '\n',
             'ATS_BLOCK': (ats + '\n') if ats else ''}.items():
    s = s.replace('@@' + k + '@@', v)
assert '@@' not in s, 'unsubstituted placeholder in ' + src
open(dst, 'w', encoding='utf-8').write(s)
PY
}
if $EMBED; then
  for f in settings.gradle gradle.properties build.gradle src/nativeInterop/cinterop/sqlite3.def; do
    subst "$TEMPLATES/$f" "$STAGE/$f"
  done
  EMBED_TEMPLATES="$(dirname "$TEMPLATES")/ios-host-embed"
  [ -f "$EMBED_TEMPLATES/KeliverScreen.swift" ] || fail "the iOS embed templates are missing ($EMBED_TEMPLATES)."
  cp "$EMBED_TEMPLATES/KeliverScreen.swift" "$STAGE/KeliverScreen.swift"
  REL="$(python3 -c 'import os,sys; print(os.path.relpath(sys.argv[1], sys.argv[2]))' "$TARGET" "$INTO")"
  # The line's own section (the 0.5 line's "Images"), before the guide's last one; the 0.4 line has none, and its guide is unchanged.
  python3 - "$EMBED_TEMPLATES/EMBED.md" "$STAGE/EMBED.md" "$PKG_PATH" "$REL" "$LINE_SRC/../ios-embed/EMBED-images.md" <<'PY'
import os, sys
src, dst, pkgpath, rel, images = sys.argv[1:6]
s = open(src, encoding='utf-8').read()
if os.path.isfile(images):
    last = '## Not covered here\n'
    assert s.count(last) == 1, 'no single "%s" in %s' % (last.strip(), src)
    s = s.replace(last, open(images, encoding='utf-8').read() + '\n' + last)
s = s.replace('@@PKG_PATH@@', pkgpath).replace('@@REL@@', rel)
open(dst, 'w', encoding='utf-8').write(s)
PY
  # Its own wrapper: an iOS app's repository has none. The guest app's (the
  # Gradle that builds its bundles) is the one this host is known to build with.
  cp "$APP/gradlew" "$STAGE/gradlew" && cp -R "$APP/gradle" "$STAGE/gradle" && chmod 755 "$STAGE/gradlew" \
    || fail "could not copy this app's Gradle wrapper (gradlew, gradle/)."
  rm -f "$STAGE/gradle/libs.versions.toml"
else
  for f in settings.gradle gradle.properties build.gradle iosApp/iOSApp.swift iosApp/ContentView.swift \
           iosApp/Info.plist iosApp/Info-Debug.plist iosApp/PrivacyInfo.xcprivacy iosApp.xcodeproj/project.pbxproj Configuration/Config.xcconfig \
           src/nativeInterop/cinterop/sqlite3.def; do
    src="$TEMPLATES/$f"
    # NF5 A5: the app's Swift comment names session(id:) on the 0.5 line (patches/iOSApp.swift.edits); the 0.4 line has none.
    if [ -f "$LINE_SRC/../patches/$(basename "$f").edits" ]; then
      mkdir -p "$STAGE/.line-edits"
      python3 "$HERE/keliver-line-edits.py" "$LINE_SRC/../patches/$(basename "$f").edits" "$src" "$STAGE/.line-edits/$(basename "$f")" \
        || fail "the $KELIVER_LINE line's edits to $(basename "$f") do not apply to this template (update patches/$(basename "$f").edits)."
      src="$STAGE/.line-edits/$(basename "$f")"
    fi
    subst "$src" "$STAGE/$f"
  done
fi
# NF5 A5: a line may edit a shared file (src/line-<line>/patches/<File>.kt.edits, applied by keliver-line-edits.py before the
# placeholders are substituted): the 0.5 line's cached first frame calls into MainViewController.kt. The 0.4 line has no patches/
# directory, so its files stay byte for byte (scripts/fixtures/host-0.4.1/*.sha256).
EDIT_TMP="$STAGE/.line-edits"; mkdir -p "$EDIT_TMP"
for f in "$TEMPLATES"/src/iosMain/kotlin/*.kt; do
  src="$f"
  if [ -f "$LINE_SRC/../patches/$(basename "$f").edits" ]; then
    [ -f "$HERE/keliver-line-edits.py" ] || fail "keliver-line-edits.py is missing beside this script ($HERE)."
    python3 "$HERE/keliver-line-edits.py" "$LINE_SRC/../patches/$(basename "$f").edits" "$f" "$EDIT_TMP/$(basename "$f")" \
      || fail "the $KELIVER_LINE line's edits to $(basename "$f") do not apply to this template (a change to the shared file moved an anchor: update patches/$(basename "$f").edits)."
    src="$EDIT_TMP/$(basename "$f")"
  fi
  subst "$src" "$STAGE/src/iosMain/kotlin/$PKG_PATH/$(basename "$f")"
done
rm -rf "$EDIT_TMP"
# NF5 H0: the app's line's KeliverLine.kt, and the release identity (checked above).
subst "$LINE_SRC/KeliverLine.kt" "$STAGE/src/iosMain/kotlin/$PKG_PATH/KeliverLine.kt"
# NF5 B4f: the 0.5 line's reveal (counts and the screen reader's change; HostFeatures.kt declares keliver.nav.reveal@1 for it).
# The 0.4 line has none, and its output is unchanged.
if [ -f "$LINE_SRC/KeliverReveal.kt" ]; then
  subst "$LINE_SRC/KeliverReveal.kt" "$STAGE/src/iosMain/kotlin/$PKG_PATH/KeliverReveal.kt"
fi
# Key-value storage (keliver.hostStorage@1), bound by the line's edits to MainViewController.kt. The 0.4 line has none.
if [ -f "$LINE_SRC/SqlHostStorage.kt" ]; then
  subst "$LINE_SRC/SqlHostStorage.kt" "$STAGE/src/iosMain/kotlin/$PKG_PATH/SqlHostStorage.kt"
fi
# A start that does not wait for a slow server, the database gate of a release that has not shown yet, and the rules of an app's
# own bundle connection settings, and the wipe of what the guest stored. The 0.4 line has none of them.
for f in EarlyStart.kt GatedHostSqlDriver.kt BundleHttpRules.kt GuestWipe.kt; do
  if [ -f "$LINE_SRC/$f" ]; then subst "$LINE_SRC/$f" "$STAGE/src/iosMain/kotlin/$PKG_PATH/$f"; fi
done
# MS4-14b: the 0.5 line's iOS platform file (its Material 3 theme has no dynamic colour here). The 0.4 line has no ios/
# directory, and its output is unchanged.
if [ -d "$LINE_SRC/../ios" ]; then
  for f in "$LINE_SRC"/../ios/*.kt; do
    subst "$f" "$STAGE/src/iosMain/kotlin/$PKG_PATH/$(basename "$f")"
  done
fi
# NF5 B4f: the reveal counts' timing mark, in the timing set (Debug, Benchmark) or the notiming set (everything else), so a release
# build builds no mark text. The 0.4 line has no ios-timing/ or ios-notiming/, and its output is unchanged.
for set in timing notiming; do
  if [ -d "$LINE_SRC/../ios-$set" ]; then
    for f in "$LINE_SRC"/../ios-$set/*.kt; do
      subst "$f" "$STAGE/src/$set/kotlin/$PKG_PATH/$(basename "$f")"
    done
  fi
done
subst "$PH_SRC/main/kotlin/ReleaseIdentity.kt" "$STAGE/src/iosMain/kotlin/$PKG_PATH/ReleaseIdentity.kt"
# Pure Kotlin shared with the JVM target that runs its checks (K2: RequestPolicy), and the
# simulator tests of HostHttp (B2: iosTest).
# A line's edits apply to commonMain too: the 0.5 line's to CrashRollback.kt, which the Android host has. Not to the tests: the edits
# to a test are to the Android host's copy of it.
mkdir -p "$EDIT_TMP"
for set in commonMain jvmTest iosTest; do
  for f in "$TEMPLATES"/src/$set/kotlin/*.kt; do
    src="$f"
    if [ "$set" = commonMain ] && [ -f "$LINE_SRC/../patches/$(basename "$f").edits" ]; then
      python3 "$HERE/keliver-line-edits.py" "$LINE_SRC/../patches/$(basename "$f").edits" "$f" "$EDIT_TMP/$(basename "$f")" \
        || fail "the $KELIVER_LINE line's edits to $(basename "$f") do not apply to this template (a change to the shared file moved an anchor: update patches/$(basename "$f").edits)."
      src="$EDIT_TMP/$(basename "$f")"
    fi
    subst "$src" "$STAGE/src/$set/kotlin/$PKG_PATH/$(basename "$f")"
  done
done
rm -rf "$EDIT_TMP"
# The line's own simulator tests (the 0.5 line's HostHttp and storage). The 0.4 line has no test-ios/.
if [ -d "$PH_SRC/line-$KELIVER_LINE/test-ios/kotlin" ]; then
  for f in "$PH_SRC/line-$KELIVER_LINE/test-ios/kotlin"/*.kt; do
    subst "$f" "$STAGE/src/iosTest/kotlin/$PKG_PATH/$(basename "$f")"
  done
fi
# The test of the line's edit to KeliverRoute.kt, the Android host's. The 0.4 line has neither.
if [ -f "$PH_SRC/line-$KELIVER_LINE/test/kotlin/KeliverRouteKeysTest.kt" ]; then
  subst "$PH_SRC/line-$KELIVER_LINE/test/kotlin/KeliverRouteKeysTest.kt" "$STAGE/src/jvmTest/kotlin/$PKG_PATH/KeliverRouteKeysTest.kt"
fi
# NF5 H0: the line's host features (pure Kotlin) and their test (checked above).
subst "$LINE_SRC/HostFeatures.kt" "$STAGE/src/commonMain/kotlin/$PKG_PATH/HostFeatures.kt"
# The origins guests' images may come from (pure Kotlin, so its test runs on the JVM too). The 0.4 line has none.
if [ -f "$LINE_SRC/GuestImageOrigins.kt" ]; then
  subst "$LINE_SRC/GuestImageOrigins.kt" "$STAGE/src/commonMain/kotlin/$PKG_PATH/GuestImageOrigins.kt"
  subst "$PH_SRC/line-$KELIVER_LINE/test/kotlin/GuestImageOriginsTest.kt" "$STAGE/src/jvmTest/kotlin/$PKG_PATH/GuestImageOriginsTest.kt"
fi
# MS4-32 slice 2: a line with its own HostFeaturesTest (the 0.5 line's: it accepts a generated level's name) uses it.
HOST_FEATURES_TEST="$PH_SRC/test/kotlin/HostFeaturesTest.kt"
[ -f "$PH_SRC/line-$KELIVER_LINE/test/kotlin/HostFeaturesTest.kt" ] && HOST_FEATURES_TEST="$PH_SRC/line-$KELIVER_LINE/test/kotlin/HostFeaturesTest.kt"
subst "$HOST_FEATURES_TEST" "$STAGE/src/jvmTest/kotlin/$PKG_PATH/HostFeaturesTest.kt"
# The optional groups: the renderers in iosMain, the levels (pure Kotlin) in commonMain beside HostFeatures.kt.
for f in $GROUP_FILES; do
  case "$f" in
    *-level.kt) subst "$f" "$STAGE/src/commonMain/kotlin/$PKG_PATH/$(basename "$f" | sed 's/^no-//; s/^pickers-level\.kt$/PickersLevel.kt/; s/^overlays-level\.kt$/OverlaysLevel.kt/; s/^guest-bars-level\.kt$/GuestBarsLevel.kt/')" ;;
    *) subst "$f" "$STAGE/src/iosMain/kotlin/$PKG_PATH/$(basename "$f" | sed 's/^no-//; s/^pickers\.kt$/PickersGroup.kt/; s/^overlays\.kt$/OverlaysGroup.kt/; s/^guest-bars\.kt$/GuestBarsGroup.kt/')" ;;
  esac
done
# MS4-32 slice 3: an app with app components (key 100; the detection keliver-new-publish-target.sh uses, one
# implementation) gets a host that renders them and declares their level: the app root's widget system and
# protocol (iosMain), the app's composeui module and its root's host protocol from the app's own build (a
# composite build: settings.gradle), and key 100 in generatedLevels() (commonMain). The 0.5 line only; an app
# without components is not touched by this.
AC_OUT=""
if [ "$KELIVER_LINE" = 0.5 ]; then
  [ -f "$HERE/keliver-app-components.py" ] || fail "keliver-app-components.py is missing beside this script ($HERE)."
  # Exit 0 = components, 1 = none; any other exit (the helper's own crash is 2) is refused, never read as "none".
  AC_RC=0; python3 "$HERE/keliver-app-components.py" detect "$APP" || AC_RC=$?
  [ "$AC_RC" -le 1 ] || fail "keliver-app-components.py could not tell whether this app has app components (exit $AC_RC); fix that first."
  if [ "$AC_RC" = 0 ]; then
    AC_INCLUDE=".."; AC_FLAGS=()
    $EMBED && AC_INCLUDE="$(python3 -c 'import os,sys; print(os.path.relpath(sys.argv[1], sys.argv[2]))' "$APP" "$TARGET")"
    $PICKERS && AC_FLAGS+=(--pickers)
    $OVERLAYS && AC_FLAGS+=(--overlays)
    AC_OUT="$(python3 "$HERE/keliver-app-components.py" stage ios "$APP" "$STAGE" "$PACKAGE" "$LINE_SRC/.." "$AC_INCLUDE" ${AC_FLAGS[@]+"${AC_FLAGS[@]}"})" \
      || fail "${AC_OUT#ERROR }"
    case "$AC_OUT" in ok*) ;; *) fail "unexpected app-components output: $AC_OUT" ;; esac
  fi
  # The app's own bridge modules (docs/BRIDGES_HOWTO.md), read from keliver.portal.json at every build, as in the Android host;
  # the framework exports them. After the components: both use one includeBuild.
  BR_PATH=".."
  $EMBED && BR_PATH="$(python3 -c 'import os,sys; print(os.path.relpath(sys.argv[1], sys.argv[2]))' "$APP" "$TARGET")"
  BR_OUT="$(python3 "$HERE/keliver-app-components.py" bridges ios "$APP" "$STAGE" "$LINE_SRC/.." "$BR_PATH" "$KELIVER_VERSION")" \
    || fail "${BR_OUT#ERROR }"
  case "$BR_OUT" in ok*) ;; *) fail "unexpected bridge-module output: $BR_OUT" ;; esac
fi
ac_report() {
  if [ -n "${AC_OUT:-}" ]; then
    echo "  app components   ${AC_OUT%%$'\n'*}" | sed 's/app components   ok /app components   /'
    printf '%s\n' "$AC_OUT" | sed -n 's/^note /  note: /p'
  fi
  case "${BR_OUT:-}" in "ok "*) echo "  bridge modules   ${BR_OUT#ok }" ;; esac
}
# Timing marks (M0), the guest frame profile (M4) and the memory profile (M5): the real ones when Xcode's KELIVER_TIMING
# is YES (Debug, Benchmark), a no-op otherwise. C16: the 0.5 line edits the timing set (the guest's composed(), and its split
# in the "frames" line), never the no-op one.
mkdir -p "$EDIT_TMP"
for set in timing notiming debuglink nodebuglink; do
  for f in "$TEMPLATES"/src/$set/kotlin/*.kt; do
    src="$f"
    if [ "$set" = timing ] && [ -f "$LINE_SRC/../patches/$(basename "$f").edits" ]; then
      python3 "$HERE/keliver-line-edits.py" "$LINE_SRC/../patches/$(basename "$f").edits" "$f" "$EDIT_TMP/$(basename "$f")" \
        || fail "the $KELIVER_LINE line's edits to $(basename "$f") do not apply to this template (a change to the shared file moved an anchor: update patches/$(basename "$f").edits)."
      src="$EDIT_TMP/$(basename "$f")"
    fi
    subst "$src" "$STAGE/src/$set/kotlin/$PKG_PATH/$(basename "$f")"
  done
done
rm -rf "$EDIT_TMP"
# ED3: the debug link's check is the Android host's own file (one source for both hosts), in the
# Debug configuration's set and, with its vectors, in the JVM tests.
LINK_SRC="$(dirname "$TEMPLATES")/production-host/src"
[ -f "$LINK_SRC/debug/kotlin/DebugBundleLink.kt" ] && [ -f "$LINK_SRC/testDebug/kotlin/DebugBundleLinkTest.kt" ] \
  || fail "the debug link's templates are missing ($LINK_SRC)."
subst "$LINK_SRC/debug/kotlin/DebugBundleLink.kt" "$STAGE/src/debuglink/kotlin/$PKG_PATH/DebugBundleLink.kt"
subst "$LINK_SRC/debug/kotlin/DebugBundleLink.kt" "$STAGE/src/jvmTest/kotlin/$PKG_PATH/DebugBundleLink.kt"
subst "$LINK_SRC/testDebug/kotlin/DebugBundleLinkTest.kt" "$STAGE/src/jvmTest/kotlin/$PKG_PATH/DebugBundleLinkTest.kt"
cat > "$STAGE/.gitignore" <<'GI'
/build/
/.gradle/
/.kotlin/
xcuserdata/
/Configuration/Config.local.xcconfig
GI
# --production-key: the development store's key, which debug binaries alone read.
if [ -n "$DEBUG_KEY_HEX" ]; then
  python3 - "$STAGE/src/iosMain/kotlin/$PKG_PATH/HostConfig.kt" "$DEBUG_KEY_HEX" <<'PY' || fail "could not write the development key into HostConfig.kt."
import sys
path, key = sys.argv[1:3]
line = 'internal const val PORTAL_DEBUG_PUBLIC_KEY_HEX: String = "%s"\n'
s = open(path, encoding='utf-8').read()
assert s.count(line % '') == 1, 'no empty PORTAL_DEBUG_PUBLIC_KEY_HEX in ' + path
open(path, 'w', encoding='utf-8').write(s.replace(line % '', line % key))
PY
fi
# The development store's PUBLIC key, when it is known: what the 0.5 line's release build refuses to trust.
if $RECORDS_DEV_KEY && [ -n "$STORE_PUB" ]; then
  dev="$(keliver_key_of "$STORE_PUB")"
  [[ "$dev" =~ ^[0-9a-f]{64}$ ]] || fail "this app's development key ($STORE_PUB) is not a 64-hex-digit Ed25519 public key."
  printf '%s\n' "$dev" > "$STAGE/keliver-development-key.pub"
fi
# mkdir is atomic: if the target appeared since the check above, this fails
# instead of moving the stage INSIDE it.
mkdir "$TARGET" 2>/dev/null || fail "$TARGET appeared while scaffolding — refusing to overwrite."
( cd "$STAGE" && tar cf - . ) | ( cd "$TARGET" && tar xf - ) \
  || { rm -rf "$TARGET"; fail "could not write $TARGET."; }
rm -rf "$STAGE"
trap - EXIT
# MS4-53 slice 2: the group set goes into keliver.portal.json once the host is in place (the file is
# left as it was when the host could not be written).
GROUPS_LINE=""
if [ -n "${KELIVER_COMPOSE_GROUPS_ACTION:-}" ]; then
  if [ "$KELIVER_COMPOSE_GROUPS_ACTION" = write ]; then
    keliver_compose_groups_write "$APP/keliver.portal.json" \
      || { rm -rf "$TARGET"; fail "could not write composeGroups into keliver.portal.json."; }
    GROUPS_LINE="$KELIVER_COMPOSE_GROUPS (written to keliver.portal.json's composeGroups)"
  else
    GROUPS_LINE="$KELIVER_COMPOSE_GROUPS (keliver.portal.json's composeGroups already names them, or a part of them)"
  fi
  [ -z "$KELIVER_COMPOSE_GROUPS_NOTE" ] || echo "$KELIVER_COMPOSE_GROUPS_NOTE" >&2
fi
keliver_key_warning
if ! $RECORDS_DEV_KEY; then
  ! $TRUSTS_DEV_KEY || echo "note: --release-trusts-development-key does nothing before Keliver 0.5: a $KELIVER_LINE release build does not refuse the development key." >&2
elif ! $PRODUCTION_KEY && [ -n "$STORE_PUB" ] && ! $TRUSTS_DEV_KEY; then
  echo "         Its release build fails until then, or until RELEASE_TRUSTS_DEVELOPMENT_KEY is true (--release-trusts-development-key, for a build you do not release)." >&2
fi

if $EMBED; then
  echo "created $MODULE/ in $INTO — this app's Keliver host framework (KeliverHost), for your Xcode app"
  echo "  Keliver          $KELIVER_VERSION (the $KELIVER_LINE line: $ZIPLINE_GROUP $ZIPLINE_VERSION, Kotlin $KOTLIN_VERSION, Compose $COMPOSE_VERSION)"
  echo "  package          $PACKAGE"
  echo "  bundle server    $BUNDLE_SERVER"
  echo "  channel          $CHANNEL$([ "$CHANNEL" = stable ] || echo ' (and stable)')"
  echo "  HostHttp         ${API_BASE_URL:-not provided (no --api-base-url)}"
  echo "  trusts the key   ${KEY_HEX:0:8}… from $KEY_ORIGIN"
  echo "                   commit $MODULE/src/iosMain/kotlin/$PKG_PATH/HostConfig.kt"
  keliver_key_report
  ac_report
  [ -z "$GROUPS_LINE" ] || { echo "  editor groups    $GROUPS_LINE"; keliver_compose_groups_missing_report "$PICKERS" "$OVERLAYS"; }
  echo "next, in YOUR Xcode project (nothing of it was changed): $MODULE/EMBED.md"
  keliver_key_next_step
  echo "  a Run Script phase before Compile Sources: cd \"\$SRCROOT/$REL\" && ./gradlew --console=plain embedAndSignAppleFrameworkForXcode"
  echo "  ENABLE_USER_SCRIPT_SANDBOXING = NO; OTHER_LDFLAGS += -lsqlite3 -Wl,-stack_size,0x800000; ENABLE_DEBUG_DYLIB = NO; Info.plist CADisableMinimumFrameDurationOnPhone = YES"
  echo "  add $MODULE/KeliverScreen.swift to your target; then KeliverScreen() in any SwiftUI view"
  [ -n "$ATS_BLOCK" ] && echo "  an http:// server needs an App Transport Security exception in YOUR Info.plist (development only)"
  echo "  before each store release: MIN_SEQUENCE in HostConfig.kt = your newest published sequence (bundles/index.json); $AT_NONE"
  exit 0
fi

echo "created host-ios/ — this app's production iOS host"
echo "  Keliver          $KELIVER_VERSION (the $KELIVER_LINE line: $ZIPLINE_GROUP $ZIPLINE_VERSION, Kotlin $KOTLIN_VERSION, Compose $COMPOSE_VERSION)"
echo "  package          $PACKAGE"
echo "  app              $PRODUCT_NAME ($APPLICATION_ID)"
echo "  bundle server    $BUNDLE_SERVER"
echo "  channel          $CHANNEL$([ "$CHANNEL" = stable ] || echo ' (and stable)')"
echo "  HostHttp         ${API_BASE_URL:-not provided (no --api-base-url)}"
echo "  trusts the key   ${KEY_HEX:0:8}… from $KEY_ORIGIN"
echo "                   commit host-ios/src/iosMain/kotlin/$PKG_PATH/HostConfig.kt"
keliver_key_report
ac_report
echo "  debug link       $DEBUG_LINK_SCHEME://keliver-debug/bundles?server=<the device proxy>   (the Debug configuration only)"
[ -z "$GROUPS_LINE" ] || { echo "  editor groups    $GROUPS_LINE"; keliver_compose_groups_missing_report "$PICKERS" "$OVERLAYS"; }
echo "next:"
keliver_key_next_step
echo "  xcodebuild -project host-ios/iosApp.xcodeproj -scheme iosApp -sdk iphonesimulator \\"
echo "    -configuration Debug CODE_SIGNING_ALLOWED=NO build      (or open it in Xcode)"
echo "  a release build needs https:// servers, and a device build your team and signing"
echo "  (host-ios/Configuration/Config.xcconfig)."
echo "  before each store release: MIN_SEQUENCE in HostConfig.kt = your newest published sequence (bundles/index.json); $AT_NONE"
