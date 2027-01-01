#!/usr/bin/env bash
#
# keliver new-production-host — give a keliver-init app its own PRODUCTION
# Android host: a standalone Gradle build in <app>/host-android that renders your
# keliver-material screens from signed bundles, verified against your portal's
# public key, using only published dependencies (Maven Central).
#
#   keliver-new-production-host.sh --bundle-server URL
#                                  [--api-base-url URL]
#                                  [--application-id ID]
#                                  [--public-key-file PATH | --production-key PATH]
#                                  [--channel NAME]
#                                  [--pickers] [--overlays]
#   keliver-new-production-host.sh --embed --into DIR [--module NAME]
#                                  --bundle-server URL [--api-base-url URL]
#                                  [--public-key-file PATH | --production-key PATH] [--channel NAME]
#                                  [--pickers] [--overlays]
#
# Run from the APP repo root (the directory holding keliver.portal.json).
#
#   --bundle-server    where published bundles are served: the portal relay
#                      (http://<host>:8077) or anything serving its /bundles API.
#                      http:// allows cleartext traffic; use https:// for real.
#   --api-base-url     optional: the base URL guests' HostHttp requests go to.
#                      Without it the host provides no HostHttp.
#   --application-id   default: <your app package>.host
#   --channel          default: stable. The release channel this host takes from
#                      bundles/index.json besides stable (W4.4), e.g. beta for
#                      testers: lower-case letters, digits and '-'.
#   --pickers          Keliver 0.5 and later (the generated host, MS4-32): ship the
#   --overlays         Material 3 pickers group (date and time pickers and their dialogs)
#                      or overlays group (AlertDialog, DropdownMenu, sheets, search bars,
#                      tooltips). A 0.5 host ships core, values, icons-core and coil by
#                      default and these two only on request, as each adds code and a
#                      declared level; a bundle that needs a group the host lacks is
#                      refused (compose-missing), so without them no later bundle can use
#                      those until you ship a new build. The 0.4 line has no
#                      such groups: the flags are refused there. The set is also the
#                      editor's (MS4-53): written to keliver.portal.json's composeGroups
#                      when it names none; refused when it names a group this host
#                      would not ship (scaffold every host of an app with one set).
#   --embed            W2: write the host as a LIBRARY module into an EXISTING
#                      Android app instead: DIR/NAME (default keliver-host),
#                      with KeliverHost, KeliverScreen and KeliverView, the
#                      same Kotlin as the standalone host. DIR is that app's
#                      root (it has a settings.gradle). Nothing of the existing
#                      app is edited: this prints the lines to add. Your app
#                      supplies the plugins: Kotlin 2.2.0 with its Compose
#                      plugin and app.cash.zipline 1.22.0 (Keliver 0.4.x);
#                      from Keliver 0.5.0, Kotlin 2.4.21 and Keliver's Zipline
#                      fork, plugin dev.keliver.zipline 1.28.0-keliver.3.
#                      The module applies Kotlin's Android plugin unless the
#                      app's AGP compiles Kotlin itself (AGP 9, unless DIR's
#                      gradle.properties sets android.builtInKotlin=false);
#                      the app's AGP is read from DIR's build files.
#   --public-key-file  default: keys/ed25519.pub in this app's portal store,
#                      found by keliver-store-path.sh. The key is copied into
#                      the module (it is public and belongs in git), so building
#                      the host needs no store.
#
#                      A private key has the same format as a public one, so a
#                      file cannot prove which it is. This refuses a file whose
#                      real path (links resolved) ends in .priv, and — whenever
#                      this app's store resolves — a key that is not that
#                      store's ed25519.pub. Without a store it cannot tell: pass
#                      only your ed25519.pub. This never opens ed25519.priv.
#   --production-key   instead of --public-key-file: the PUBLIC key of a production
#                      key pair of its own, which is what a host you release should
#                      trust (keliver-publish --new-signing-key DIR makes one; pass
#                      DIR/ed25519.pub). The RELEASE build trusts it alone, so it
#                      does not run the bundles your development portal signs. DEBUG
#                      builds trust this app's store key instead, written to
#                      src/debug/keliver/portal_ed25519.pub when the store resolves.
#                      Refused: a .priv file, the key in an ed25519.priv beside it or
#                      in the store (compared, never printed), and the store's own key.
#   --release-trusts-development-key
#                      (the 0.5 line) for a host that is never released, a measurement
#                      or a test: its release build may trust the development store's
#                      key (keliver.releaseTrustsDevelopmentKey=true). Without it, a
#                      build that is not debug and trusts that key fails. The 0.4
#                      line has no such check, and ignores it.
#
# The host is production-ONLY: it verifies every bundle's signature and has no
# development path — the tools bundle's generic development host is for that,
# and it keeps refusing production. Build with
#   ./gradlew -p host-android assembleDebug
# assembleRelease needs https:// servers and YOUR signing config in
# host-android/build.gradle before the APK will install.
#
# A DEBUG build also opens keliver-<app package>://keliver-debug/bundles?server=URL
# (the editor's "On a device" QR code: src/debug, docs/DEVICE_HOST.md); a release
# build has no such link.
#
# Version overrides (normally unset): KELIVER_HOST_KELIVER_VERSION (default: the
# app's appRuntime.keliverVersion; when keliver.portal.json cannot be read or
# parsed, or names no appRuntime.keliverVersion, this refuses),
# KELIVER_HOST_ZIPLINE_VERSION, KELIVER_HOST_KOTLIN_VERSION,
# KELIVER_HOST_COMPOSE_VERSION, KELIVER_HOST_AGP_VERSION. The defaults are the
# Keliver version's line in keliver-runtime-line.sh's table: upstream
# app.cash.zipline before 0.5.0, Keliver's fork dev.keliver.zipline from 0.5.0,
# never both.
#
# --embed prints the module's dependency floor (K3) beside the versions the
# existing app declares, before writing anything: from
# templates/production-host-embed/dependency-floor.json, which the tools bundle
# carries; KELIVER_EMBED_FLOOR names another file, or "none" to skip it.
#
# ALL-OR-NOTHING: everything is validated and staged before anything is written.
# A rejected input leaves the app byte-identical.
set -euo pipefail

# The versions come from keliver-runtime-line.sh's table for the app's line (below). The overrides
# are prefixed on purpose: KOTLIN_VERSION and friends are common on CI images, and an unrelated one
# silently changed the generated build.
# Resolve a symlinked invocation to the real script, so the templates are found.
SELF="${BASH_SOURCE[0]}"
while [ -L "$SELF" ]; do
  link="$(readlink "$SELF")"; case "$link" in /*) SELF="$link" ;; *) SELF="$(dirname "$SELF")/$link" ;; esac
done
HERE="$(cd "$(dirname "$SELF")" && pwd -P)"

BUNDLE_SERVER=""; API_BASE_URL=""; APPLICATION_ID=""; KEY_FILE=""; PRODUCTION_KEY=false; PUBLIC_KEY_FLAG=false; CHANNEL="stable"
EMBED=false; INTO=""; MODULE="keliver-host"; PICKERS=false; OVERLAYS=false; RELEASE_TRUSTS_DEV=false
need() { [ "$2" -ge 2 ] || { echo "$1 needs a value" >&2; exit 2; }; }
while [ $# -gt 0 ]; do
  case "$1" in
    --bundle-server)   need "$1" $#; BUNDLE_SERVER="$2"; shift 2 ;;
    --api-base-url)    need "$1" $#; API_BASE_URL="$2"; shift 2 ;;
    --application-id)  need "$1" $#; APPLICATION_ID="$2"; shift 2 ;;
    --public-key-file) need "$1" $#; KEY_FILE="$2"; PUBLIC_KEY_FLAG=true; shift 2 ;;
    --production-key)  need "$1" $#; KEY_FILE="$2"; PRODUCTION_KEY=true; shift 2 ;;
    --channel)         need "$1" $#; CHANNEL="$2"; shift 2 ;;
    --embed)           EMBED=true; shift ;;
    --pickers)         PICKERS=true; shift ;;
    --overlays)        OVERLAYS=true; shift ;;
    --into)            need "$1" $#; INTO="$2"; shift 2 ;;
    --module)          need "$1" $#; MODULE="$2"; shift 2 ;;
    --release-trusts-development-key) RELEASE_TRUSTS_DEV=true; shift ;;
    -h|--help)         sed -n '2,109p' "$SELF"; exit 0 ;;
    *)                 echo "unknown option: $1" >&2; exit 2 ;;
  esac
done

fail() { echo "keliver-new-production-host: $*" >&2; echo "Nothing was written." >&2; exit 1; }

APP="$(pwd -P)"
[ -f "$APP/keliver.portal.json" ] || fail "no keliver.portal.json here — run from the app root."
if $EMBED; then
  [ -n "$INTO" ] || fail "--embed needs --into <the existing Android app's root>."
  [ -z "$APPLICATION_ID" ] || fail "--application-id is for the standalone host; an embedded host is a library in YOUR app."
  [[ "$MODULE" =~ ^[A-Za-z][A-Za-z0-9_-]{0,63}$ ]] || fail "--module must be a plain module name (got '$MODULE')."
  [ -d "$INTO" ] || fail "--into $INTO is not a directory."
  INTO="$(CDPATH= cd -- "$INTO" && pwd -P)"
  [ -f "$INTO/settings.gradle" ] || [ -f "$INTO/settings.gradle.kts" ] \
    || fail "$INTO has no settings.gradle(.kts): --into must be the existing app's Gradle root."
  TARGET="$INTO/$MODULE"
else
  [ -z "$INTO" ] || fail "--into is only for --embed."
  TARGET="$APP/host-android"
fi
[ -e "$TARGET" ] && fail "$TARGET already exists — refusing to overwrite."

# The templates sit beside this script in the repository (scripts/templates) and
# one level up in the tools bundle (templates/).
TEMPLATES=""
for t in "$HERE/templates/production-host" "$HERE/../templates/production-host"; do
  [ -f "$t/build.gradle" ] && { TEMPLATES="$(cd "$t" && pwd -P)"; break; }
done
[ -n "$TEMPLATES" ] || fail "the production-host templates are missing (looked in $HERE/templates and $HERE/../templates)."
EMBED_TEMPLATES="$(dirname "$TEMPLATES")/production-host-embed"
if $EMBED && [ ! -f "$EMBED_TEMPLATES/build.gradle" ]; then
  fail "the embed templates are missing ($EMBED_TEMPLATES)."
fi

# ASCII URL characters only (gradle.properties is ISO-8859-1 with escapes); the
# bundle server takes no query or fragment, since the host appends a path.
SERVER_RE='^https?://[][A-Za-z0-9._~:/@!$&()*+,;=%-]+$'
API_RE='^https?://[][A-Za-z0-9._~:/?#@!$&()*+,;=%-]+$'
[ -n "$BUNDLE_SERVER" ] || fail "--bundle-server is required (e.g. http://10.0.2.2:8077 for an emulator reaching this machine's relay)."
[[ "$BUNDLE_SERVER" =~ $SERVER_RE ]] || fail "--bundle-server must be an http:// or https:// URL of plain ASCII, without a query (got '$BUNDLE_SERVER')."
[ -z "$API_BASE_URL" ] || [[ "$API_BASE_URL" =~ $API_RE ]] || fail "--api-base-url must be an http:// or https:// URL of plain ASCII (got '$API_BASE_URL')."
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
# ED3, DEBUG builds only: the debug link (src/debug) that points the host at the relay's device
# proxy. Its scheme is `keliver-` and the app's package (lower case, '_' as '-'), the rule the
# relay's GET /device-proxy uses for the editor's QR code. Any port from 1024 up, so moving the
# proxy (KELIVER_DEVICE_PROXY_PORT) needs no change to the host.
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
# NF5 H0: what the line's libraries have that older ones do not is in the line's own files,
# src/line-<line>/kotlin/: KeliverLine.kt (host features handed to Treehouse, TreehouseContent's back
# gate) and HostFeatures.kt (the host features the host implements, none on the 0.4 line). Every
# other file of the host is the same Kotlin on every line.
LINE_SRC="$TEMPLATES/src/line-$KELIVER_LINE/kotlin"
[ -f "$LINE_SRC/KeliverLine.kt" ] && [ -f "$LINE_SRC/HostFeatures.kt" ] \
  || fail "these templates have no host files for the $KELIVER_LINE line ($LINE_SRC)."
# MS4-32: the line's widget libraries, one build.gradle line each (src/line-<line>/dependencies),
# at the templates' @@LINE_DEPENDENCIES@@. Both lines' are the legacy Keliver Material ones for now.
[ -f "$LINE_SRC/../dependencies" ] || fail "these templates have no dependency list for the $KELIVER_LINE line ($LINE_SRC/../dependencies)."
LINE_DEPENDENCIES="$(cat "$LINE_SRC/../dependencies")"
# What the line's own tests need more than the template's list has. The embedded library ships no tests.
if ! $EMBED && [ -f "$LINE_SRC/../dependencies-test" ]; then
  LINE_DEPENDENCIES="$LINE_DEPENDENCIES"$'\n'"$(cat "$LINE_SRC/../dependencies-test")"
fi
# MS4-32 slice 2 (D4): the 0.5 line's optional groups (src/line-<line>/groups/): pickers and overlays,
# shipped only on request (--pickers, --overlays). The line's KeliverLine.kt and HostFeatures.kt call
# pickersFactory()/overlaysFactory() and pickersLevels()/overlaysLevels(), which the staged group file
# answers (the real group, or none). The 0.4 line has no groups directory, and its output is unchanged.
GROUP_FILES=""
if [ -d "$LINE_SRC/../groups" ]; then
  for g in pickers overlays; do
    want=false; [ "$g" = pickers ] && want=$PICKERS; [ "$g" = overlays ] && want=$OVERLAYS
    p="no-"
    if $want; then
      p=""
      [ -f "$LINE_SRC/../dependencies-$g" ] || fail "these templates have no $g group for the $KELIVER_LINE line."
      LINE_DEPENDENCIES="$LINE_DEPENDENCIES"$'\n'"$(cat "$LINE_SRC/../dependencies-$g")"
    fi
    # <g>.kt: the renderers (Android: src/main; iOS: iosMain); <g>-level.kt: the level (pure Kotlin; iOS: commonMain).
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
# The line's toolchain (keliver-runtime-line.sh's table): its Zipline, Kotlin, Compose and AGP
# (overridable), and its compileSdk, targetSdk and JDK.
ZIPLINE_VERSION="${KELIVER_HOST_ZIPLINE_VERSION:-$TOOLCHAIN_ZIPLINE}"
KOTLIN_VERSION="${KELIVER_HOST_KOTLIN_VERSION:-$TOOLCHAIN_KOTLIN}"
COMPOSE_VERSION="${KELIVER_HOST_COMPOSE_VERSION:-$TOOLCHAIN_COMPOSE}"
AGP_VERSION="${KELIVER_HOST_AGP_VERSION:-$TOOLCHAIN_AGP}"
for v in "$ZIPLINE_VERSION" "$KOTLIN_VERSION" "$COMPOSE_VERSION" "$AGP_VERSION"; do
  [[ "$v" =~ $VERSION_RE ]] || fail "a KELIVER_HOST_*_VERSION override is not a version: '$v'."
done
# Coil and its OkHttp fetcher: from the 0.5 line, keliver-image at this app's Keliver version, so
# they are the versions Keliver's libraries resolve; before it, pinned as the templates always were.
IMAGE_DEPENDENCIES="$(keliver_line_image_dependencies android "$KELIVER_VERSION")" \
  || fail "keliver-runtime-line.sh has no image dependencies for Keliver $KELIVER_VERSION."
# AGP 9 compiles Kotlin itself (built-in Kotlin) and refuses a module that applies
# org.jetbrains.kotlin.android: there the plugin is only put on the classpath (apply false), which
# pins the Kotlin Gradle plugin AGP compiles with to this line's Kotlin. Before AGP 9 it is applied.
# An embedded host leaves Kotlin to the app's AGP the same way. Empty on the 0.4 line, so its
# output stays what it was.
KOTLIN_ANDROID_APPLY=""
EMBED_KOTLIN_PLUGIN="  id 'org.jetbrains.kotlin.android'"
if [ "${AGP_VERSION%%.*}" -ge 9 ] 2>/dev/null; then
  KOTLIN_ANDROID_APPLY=" apply false // AGP 9 compiles Kotlin (built-in Kotlin); this pins its Kotlin"
fi
# An embedded module is compiled by the APP's AGP, not the line's: it applies Kotlin's Android
# plugin unless that AGP compiles Kotlin itself, which AGP 9 does unless the app's gradle.properties
# sets android.builtInKotlin=false (AGP 9 refuses the plugin otherwise; AGP 8 needs it). The app's
# AGP is read from its settings, root build file or version catalog; when none of them names it,
# the line's AGP is assumed (or KELIVER_HOST_AGP_VERSION, which always wins), and said so.
EMBED_AGP=""; EMBED_AGP_FROM=""; EMBED_BUILTIN_KOTLIN=""; EMBED_KOTLIN_NOTE=""
if $EMBED; then
  if [ -n "${KELIVER_HOST_AGP_VERSION:-}" ]; then
    EMBED_AGP="$KELIVER_HOST_AGP_VERSION"; EMBED_AGP_FROM="KELIVER_HOST_AGP_VERSION"
  else
    # A function, not a here-document inside $( ): bash 3.2 misparses this Python's quotes there.
    agp_of_app() {
      python3 - "$1" <<'PY'
import os, re, sys
into = sys.argv[1]
def read(rel):
    try: return open(os.path.join(into, rel), encoding='utf-8', errors='replace').read()
    except OSError: return ''
ID = r"""['"]com\.android\.(?:application|library)['"]"""
for rel in ('settings.gradle', 'settings.gradle.kts', 'build.gradle', 'build.gradle.kts'):
    t = read(rel)
    m = re.search(r'id\s*\(?\s*' + ID + r"""\s*\)?\s*version\s*\(?\s*['"]([0-9][\w.+-]*)['"]""", t) \
        or re.search(r"""['"]com\.android\.tools\.build:gradle:([0-9][\w.+-]*)['"]""", t)
    if m:
        print('%s %s' % (m.group(1), rel)); sys.exit(0)
t = read('gradle/libs.versions.toml')
versions, section = {}, None
for line in t.splitlines():
    line = line.split('#', 1)[0].strip()
    s = re.fullmatch(r'\[([\w.-]+)\]', line)
    if s: section = s.group(1); continue
    m = re.fullmatch(r'([\w.-]+)\s*=\s*(.+)', line)
    if not m: continue
    key, val = m.group(1), m.group(2)
    if section == 'versions':
        q = re.fullmatch(r"""["']([^"']+)["']""", val)
        if q: versions[key] = q.group(1)
    elif re.search(r"""(?:id\s*=\s*|module\s*=\s*)["']com\.android\.(?:application|library|tools\.build:gradle)["']""", val):
        ref = re.search(r"""version\.ref\s*=\s*["']([^"']+)["']""", val)
        ver = re.search(r"""\bversion\s*=\s*["']([^"']+)["']""", val)
        v = versions.get(ref.group(1)) if ref else (ver.group(1) if ver else None)
        if v and re.match(r'[0-9]', v):
            print('%s gradle/libs.versions.toml' % v); sys.exit(0)
PY
    }
    EMBED_AGP="$(agp_of_app "$INTO")" || EMBED_AGP=""
    if [ -n "$EMBED_AGP" ]; then
      EMBED_AGP_FROM="${EMBED_AGP#* }"; EMBED_AGP="${EMBED_AGP%% *}"
    else
      EMBED_AGP="$AGP_VERSION"; EMBED_AGP_FROM=""
    fi
  fi
  [[ "$EMBED_AGP" =~ $VERSION_RE ]] || fail "the existing app's AGP version is not a version: '$EMBED_AGP'."
  EMBED_NEW_DSL=""
  if [ -f "$INTO/gradle.properties" ]; then
    EMBED_BUILTIN_KOTLIN="$(sed -nE 's/^[[:space:]]*android\.builtInKotlin[[:space:]]*[=:][[:space:]]*([A-Za-z]+)[[:space:]]*$/\1/p' "$INTO/gradle.properties" | tail -1 | tr 'A-Z' 'a-z')"
    EMBED_NEW_DSL="$(sed -nE 's/^[[:space:]]*android\.newDsl[[:space:]]*[=:][[:space:]]*([A-Za-z]+)[[:space:]]*$/\1/p' "$INTO/gradle.properties" | tail -1 | tr 'A-Z' 'a-z')"
  fi
  if [ "${EMBED_AGP%%.*}" -ge 9 ] 2>/dev/null; then
    if [ "$EMBED_BUILTIN_KOTLIN" = false ]; then
      EMBED_KOTLIN_PLUGIN="  id 'org.jetbrains.kotlin.android' // this app sets android.builtInKotlin=false: its AGP $EMBED_AGP does not compile Kotlin"
      # Measured on AGP 9.3.3: the plugin is refused under AGP 9's new DSL, which is on by default.
      [ "$EMBED_NEW_DSL" = false ] || EMBED_KOTLIN_NOTE="warning: $INTO sets android.builtInKotlin=false but not android.newDsl=false: AGP $EMBED_AGP refuses org.jetbrains.kotlin.android (which this module, like the app's own modules, then applies) under its new DSL. Set android.newDsl=false in its gradle.properties, or drop android.builtInKotlin=false."
    else
      EMBED_KOTLIN_PLUGIN="  // Kotlin: AGP 9 compiles this module itself (built-in Kotlin). An app that sets
  // android.builtInKotlin=false applies id 'org.jetbrains.kotlin.android' here instead."
    fi
  fi
  if [ -z "$EMBED_AGP_FROM" ]; then
    EMBED_KOTLIN_NOTE="${EMBED_KOTLIN_NOTE:+$EMBED_KOTLIN_NOTE
}note: could not read $INTO's AGP version (its settings, root build file and gradle/libs.versions.toml name none); the module's Kotlin plugin line assumes AGP $EMBED_AGP, the line's. On AGP 9 with built-in Kotlin (the default) it must not apply org.jetbrains.kotlin.android; on AGP 8, or with android.builtInKotlin=false, it must: check $MODULE/build.gradle's plugins."
  fi
fi
[ -n "$APPLICATION_ID" ] || APPLICATION_ID="$PACKAGE"
ID_RE='^[a-zA-Z][a-zA-Z0-9_]*(\.[a-zA-Z][a-zA-Z0-9_]*)+$'
[[ "$APPLICATION_ID" =~ $ID_RE ]] || fail "--application-id must look like com.example.app (got '$APPLICATION_ID')."
NAME=""
for f in "$APP/settings.gradle" "$APP/settings.gradle.kts"; do
  [ -f "$f" ] || continue
  NAME="$( { sed -n "s/^[[:space:]]*rootProject\.name[[:space:]]*=[[:space:]]*['\"]\([^'\"]*\)['\"].*/\1/p" "$f" || true; } | head -1)"
  [ -n "$NAME" ] && break
done
[ -n "$NAME" ] || NAME="$(basename "$APP")"
[[ "$NAME" =~ ^[A-Za-z0-9._-]+$ ]] || NAME="app"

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
# The development store's key, when known: the 0.5 line records it (keliver-development-key.pub), and a build that is not debug
# and trusts it fails unless keliver.releaseTrustsDevelopmentKey=true.
DEV_KEY_HEX=""
[ -n "$STORE_PUB" ] && DEV_KEY_HEX="$(tr -d '[:space:]' < "$STORE_PUB" | tr 'A-F' 'a-f')"
[[ "$DEV_KEY_HEX" =~ ^[0-9a-f]{64}$ ]] || DEV_KEY_HEX=""

# K3: what the embedded host makes the existing app depend on, beside what that
# app declares, printed BEFORE anything is written. Gradle resolves one version
# per module, so an app that declares an older one gets the floor instead.
# The tools bundle carries templates/production-host-embed/dependency-floor.json
# (build-portal-tools.sh writes it with keliver-embed-floor.sh);
# KELIVER_EMBED_FLOOR names another file, or "none".
if $EMBED; then
  FLOOR="${KELIVER_EMBED_FLOOR:-$EMBED_TEMPLATES/dependency-floor.json}"
  if [ "$FLOOR" = none ]; then
    :
  elif [ -f "$FLOOR" ]; then
    # Exit 3: the floor file itself is unreadable (refused: nothing written).
    # Anything else going wrong in the report is a warning; the scaffold goes on.
    FLOOR_RC=0
    python3 - "$FLOOR" "$INTO" "$KELIVER_VERSION" "$KOTLIN_VERSION" "$ZIPLINE_VERSION" "$COMPOSE_VERSION" <<'PY' || FLOOR_RC=$?
import json, os, re, sys
floor_path, into, want_keliver, want_kotlin, want_zipline, want_compose = sys.argv[1:7]
try:
    floor = json.load(open(floor_path, encoding='utf-8'))
    for r in floor['floor']:
        r['name'], r['module'], r['version'], list(r['declaredAs'])
    floor['plugins']['kotlin'], floor['plugins']['zipline'], floor['minSdk'], floor['compileSdk']
except Exception as e:
    print('%s: %s' % (type(e).__name__, e), file=sys.stderr)
    sys.exit(3)

KOTLIN_IDS = ('org.jetbrains.kotlin.android', 'org.jetbrains.kotlin.jvm', 'org.jetbrains.kotlin.multiplatform')
VER = r"""['"]([0-9][\w.+-]*)['"]"""
SKIPPED = []

def strip_comments(t):
    # One left-to-right pass: a // or /* inside a string ('META-INF/*', "a//b",
    # "https://") is not a comment, and whichever opens first wins.
    out, i, n, quote = [], 0, len(t), None
    while i < n:
        c = t[i]
        if quote in ('"""', "'''"):  # a triple-quoted string may span lines
            j = t.find(quote, i)
            j = n if j < 0 else j + 3
            out.append(t[i:j]); i = j; quote = None
        elif quote:
            out.append(c)
            if c == '\\' and i + 1 < n:
                out.append(t[i + 1]); i += 2; continue
            if c == quote or c == '\n':  # build-file strings are one line; a stray quote ends there
                quote = None
            i += 1
        elif t.startswith('"""', i) or t.startswith("'''", i):
            quote = t[i:i + 3]; out.append(quote); i += 3
        elif c in '"\'':
            quote = c; out.append(c); i += 1
        elif t.startswith('//', i):
            j = t.find('\n', i); i = n if j < 0 else j
        elif t.startswith('/*', i):
            j = t.find('*/', i + 2); i = n if j < 0 else j + 2
            out.append(' ')
        else:
            out.append(c); i += 1
    return ''.join(out)

def read_build_files():
    # The existing app's build files, at most four directories deep (nested
    # modules, build-logic/), never build output.
    texts = {}
    for d, dirs, files in os.walk(into):
        rel_d = os.path.relpath(d, into)
        depth = 0 if rel_d == '.' else rel_d.count(os.sep) + 1
        dirs[:] = sorted(x for x in dirs if not x.startswith('.') and x not in ('build', 'node_modules') and depth < 4)
        for f in sorted(files):
            if f in ('settings.gradle', 'settings.gradle.kts', 'build.gradle', 'build.gradle.kts') \
               or (f == 'gradle.properties' and depth == 0) \
               or (f.endswith('.versions.toml') and os.path.basename(d) == 'gradle'):
                rel = os.path.normpath(os.path.join(rel_d, f))
                try:
                    t = open(os.path.join(d, f), encoding='utf-8', errors='replace').read()
                except OSError:
                    SKIPPED.append(rel)
                    continue
                texts[rel] = t if f.endswith(('.toml', '.properties')) else strip_comments(t)
    return texts

def report():
    texts = read_build_files()
    # Plain version variables: gradle.properties; val/var/def, ext.x, ext { x = },
    # set(...), extra[...] and `by extra(...)` of a quoted version.
    props = {}
    for rel, t in texts.items():
        if rel == 'gradle.properties':
            for m in re.finditer(r'^\s*([A-Za-z_][\w.]*)\s*[=:]\s*([0-9][\w.+-]*)\s*$', t, re.M):
                props[m.group(1)] = m.group(2)
        elif not rel.endswith('.toml'):
            for pat in (r"""(?:\b(?:val|var|def)\s+|ext\.|\bset\(\s*|extra\[\s*)['"]?([A-Za-z_]\w*)['"]?\s*\]?\s*(?::\s*String\s*)?[=,]\s*""" + VER,
                        r"""\bval\s+([A-Za-z_]\w*)\s*(?::\s*String\s*)?by\s+extra\(\s*""" + VER):
                for m in re.finditer(pat, t, re.M):
                    props.setdefault(m.group(1), m.group(2))
            # `name = 'ver'` alone only inside an ext { } block (elsewhere it is
            # a named argument or another block's property).
            for e in re.finditer(r'\bext\s*\{', t):
                depth, k = 1, e.end()
                while k < len(t) and depth:
                    depth += {'{': 1, '}': -1}.get(t[k], 0); k += 1
                for m in re.finditer(r"""^\s*([A-Za-z_]\w*)\s*=\s*""" + VER, t[e.end():k], re.M):
                    props.setdefault(m.group(1), m.group(2))

    def resolve(v):
        if '$' not in v:
            return v
        m = re.fullmatch(r'\$\{?([^}]*)\}?', v)
        words = re.findall(r'[A-Za-z_]\w*', m.group(1)) if m else []
        return props.get(words[-1]) if words else None

    declared = {}  # 'group:name' -> [(version or None, where, strict)]
    def note(coord, version, where, strict=False):
        declared.setdefault(coord, []).append((version, where, strict))
    kotlin_plugin = []
    for rel, t in texts.items():
        if rel.endswith('.toml'):
            section, versions, entries = None, {}, []
            for line in t.splitlines():
                line = line.split('#', 1)[0].strip()
                s = re.fullmatch(r'\[([\w.-]+)\]', line)
                if s:
                    section = s.group(1); continue
                m = re.fullmatch(r'([\w.-]+)\s*=\s*(.+)', line)
                if not m:
                    continue
                key, val = m.group(1), m.group(2)
                if section == 'versions':
                    q = re.fullmatch(r"""["']([^"']+)["']""", val)
                    st = re.search(r"""strictly\s*=\s*["']([^"']+)["']""", val)
                    rq = re.search(r"""(?:require|prefer)\s*=\s*["']([^"']+)["']""", val)
                    if q: versions[key] = (q.group(1), False)
                    elif st: versions[key] = (st.group(1), True)
                    elif rq: versions[key] = (rq.group(1), False)
                elif section in ('libraries', 'plugins'):
                    entries.append((section, val))
            for section, val in entries:
                q = re.fullmatch(r"""["']([\w.-]+):([\w.-]+)(?::([^"']+))?["']""", val)
                if q and section == 'libraries':
                    v = q.group(3)
                    note(q.group(1) + ':' + q.group(2), v[:-2] if v and v.endswith('!!') else v, rel, bool(v and v.endswith('!!')))
                    continue
                if section == 'plugins':
                    sq = re.fullmatch(r"""["']([\w.-]+):([^"']+)["']""", val)
                    if sq:
                        if sq.group(1) in KOTLIN_IDS:
                            kotlin_plugin.append((sq.group(2), rel, False))
                        continue
                g = lambda k: (re.search(r'\b' + k + r"""\s*=\s*["']([^"']+)["']""", val) or [None, None])[1]
                ref = g(r'version\.ref')
                if ref:
                    ver, strict = versions.get(ref, (None, False))
                else:
                    ver, strict = g('version'), False
                    st = re.search(r"""strictly\s*=\s*["']([^"']+)["']""", val)
                    if st:
                        ver, strict = st.group(1), True
                if section == 'libraries':
                    mod = g('module') or (g('group') and g('name') and g('group') + ':' + g('name'))
                    if mod:
                        note(mod, ver, rel, strict)
                elif g('id') in KOTLIN_IDS and ver:
                    kotlin_plugin.append((ver, rel, False))
            continue
        # force(a, b) and Groovy's force a, b (to the end of the statement).
        forced = [(f.start(), f.end()) for f in re.finditer(r'\bforce\s*(?:\(([^()]*)\)|[ \t]+[^\n(;}]*)', t)]
        for m in re.finditer(r"""['"]([\w.-]+):([\w.-]+)(?::(\$\{[^}]*\}|[^'"\s@]+))?(?:@\w+)?['"]""", t):
            grp, name, v = m.group(1), m.group(2), m.group(3)
            if not re.fullmatch(r'[a-z][\w-]*(\.[\w-]+)+', grp):
                continue
            before = t[max(0, m.start() - 40):m.start()]
            strict = any(a <= m.start() < b for a, b in forced) \
                or bool(re.search(r'\b(?:force|enforcedPlatform)\s*\(?\s*$', before)) \
                or bool(re.match(r'\s*\)?\s*\{[^}]*\b(?:force|isForce)\s*=\s*true', t[m.end():m.end() + 120]))
            if v is None:
                st = re.match(r"""\s*\)?\s*\{[^}]*?strictly\s*\(?\s*['"]([^'"]+)['"]""", t[m.end():m.end() + 200])
                if not st:
                    note(grp + ':' + name, None, rel)
                    continue
                v, strict = st.group(1), True
            if v.endswith('!!'):
                v, strict = v[:-2], True
            if grp == 'org.jetbrains.kotlin' and name == 'kotlin-gradle-plugin':
                rv = resolve(v)
                if rv:
                    kotlin_plugin.append((rv, rel, False))
            else:
                note(grp + ':' + name, resolve(v), rel, strict)
        for m in re.finditer(r"""\bgroup\s*[:=]\s*['"]([\w.-]+)['"]\s*,\s*name\s*[:=]\s*['"]([\w.-]+)['"]\s*,\s*version\s*[:=]\s*['"]([^'"]+)['"]""", t):
            note(m.group(1) + ':' + m.group(2), resolve(m.group(3)), rel)
        for m in re.finditer(r"""(?:id\s*\(?\s*['"]org\.jetbrains\.kotlin\.(?:android|jvm|multiplatform)['"]\s*\)?|kotlin\(\s*"(?:android|jvm|multiplatform)"\s*\))\s*version\s*\(?\s*['"]([^'"]+)['"]""", t):
            rv = resolve(m.group(1))
            if rv:
                kotlin_plugin.append((rv, rel, False))

    # A BOM versions the modules of its own group with its own version, except
    # the Compose BOM, whose versions are dates.
    boms = [(c, v, w, st) for c, lst in declared.items() if re.search(r'-bom(?:-\w+)?$', c.split(':')[1]) for v, w, st in lst]

    def key(v):
        m = re.match(r'(\d+(?:\.\d+)*)(.*)', v)
        if not m:
            return ([0, 0, 0, 0], 0, 0, 0)
        nums = [int(x) for x in m.group(1).split('.')]
        pre = m.group(2).lstrip('-.').lower()
        if not pre:
            return (nums + [0] * (4 - len(nums)), 1, 0, 0)
        q = re.match(r'(dev|snapshot|alpha|a|beta|b|m|milestone|rc|cr)?\D*(\d*)', pre)
        rank = {'dev': 0, 'snapshot': 0, 'alpha': 1, 'a': 1, 'beta': 2, 'b': 2, 'm': 2, 'milestone': 2, 'rc': 3, 'cr': 3}.get(q.group(1), 0)
        return (nums + [0] * (4 - len(nums)), 0, rank, int(q.group(2) or 0))
    def dynamic(v):
        return bool(re.search(r'[\[\](),+]|latest\.', v))

    # An older Kotlin plugin decides it, whatever a BOM or a stdlib line says.
    old_kotlin = [x for x in kotlin_plugin if key(x[0]) < key(floor['plugins']['kotlin'])]
    rows, raised, pinned, blocking = [], 0, 0, 0
    for r in floor['floor']:
        fv = r['version']
        found = [x for c in r['declaredAs'] for x in declared.get(c, []) if x[0]]
        groups = {c.split(':')[0] for c in r['declaredAs']}
        via_compose_bom = None
        if not found:
            for c, v, w, strict_bom in boms:
                bg, bn = c.split(':')
                if 'compose-bom' in bn and any(gr.startswith('androidx.compose.') for gr in groups):
                    via_compose_bom = (v, w)
                elif v and any(m.split(':')[0] == bg and m.split(':')[1].startswith(bn[:-len('-bom')])
                               for m in r['declaredAs']):
                    found.append((v, '%s, %s' % (bn, w), strict_bom))
        plugin_row = False
        if r['module'] == 'org.jetbrains.kotlin:kotlin-stdlib' and kotlin_plugin and (not found or old_kotlin):
            found, plugin_row = [(v, w + ', the Kotlin plugin', s) for v, w, s in (old_kotlin or kotlin_plugin)], True
        if not found:
            if via_compose_bom:
                rows.append((r['name'], fv, 'Compose BOM %s (%s)' % (via_compose_bom[0] or '?', via_compose_bom[1]),
                             "check this BOM's Compose version"))
            else:
                unread = [declared[c][0][1] for c in r['declaredAs'] if declared.get(c)]
                rows.append((r['name'], fv, 'a version this cannot read (%s)' % unread[0] if unread else '-',
                             'check it' if unread else ''))
            continue
        fixed = [x for x in found if not dynamic(x[0])]
        if not fixed:
            rows.append((r['name'], fv, '%s%s (%s)' % (found[0][0], ', strict' if found[0][2] else '', found[0][1]),
                         'a range or dynamic version: check it'))
            continue
        v, w, strict = min(fixed, key=lambda x: key(x[0]))
        shown = '%s%s (%s)' % (v, ', strict' if strict else '', w)
        if key(v) >= key(fv):
            rows.append((r['name'], fv, shown, 'ok'))
        elif plugin_row:
            blocking += 1
            rows.append((r['name'], fv, shown, 'the module needs Kotlin %s: it will not compile' % floor['plugins']['kotlin']))
        elif strict:
            pinned += 1
            rows.append((r['name'], fv, shown, 'PINNED below the floor: Gradle fails, or keeps %s' % v))
        else:
            raised += 1
            major = ', a new major version' if key(v)[0][0] != key(fv)[0][0] else ''
            rows.append((r['name'], fv, shown, 'RAISED to %s%s' % (fv, major)))

    p = floor['plugins']
    print('dependency floor of the embedded host (keliver %s, its %s):' % (floor['keliverVersion'], floor['configuration']))
    print('  %-22s %-10s %-50s %s' % ('library', 'floor', 'this app declares', ''))
    for name, fv, dv, verdict in rows:
        print('  %-22s %-10s %-50s %s' % (name, fv, dv, verdict))
    print('  the module needs: Kotlin %s with its Compose plugin, %s %s, compileSdk %s or newer, minSdk %s or newer (built with AGP %s)'
          % (p['kotlin'], p.get('ziplineId', 'app.cash.zipline'), p['zipline'], floor['compileSdk'], floor['minSdk'], p['androidGradlePlugin']))
    for rel, t in texts.items():
        for m in re.finditer(r'\bminSdk(?:Version)?\s*(?:=|\(|\s)\s*(\d+)', t):
            if int(m.group(1)) < floor['minSdk']:
                print("  %s: minSdk %s is below the module's %s: the manifest merge will fail" % (rel, m.group(1), floor['minSdk']))
    if blocking:
        print('  This app builds with an older Kotlin: the module will not compile in it until the app moves to Kotlin %s.' % p['kotlin'])
    if pinned:
        print('  %d strict or forced version(s) below the floor: lift them first, or Gradle fails or keeps a version the module was not built with.' % pinned)
    if raised:
        print("  %d of this app's declared versions will be RAISED when it adds the module: build and test the app with them." % raised)
    for rel in SKIPPED:
        print('  (could not read %s: skipped)' % rel)
    print("  '-': not declared in the build files this reads (it may come from a BOM, a plugin or a convention plugin).")
    built_for = (floor['keliverVersion'], p['kotlin'], p['zipline'], floor.get('composeVersion', '?'))
    writing = (want_keliver, want_kotlin, want_zipline, want_compose)
    if built_for != writing:
        print('  note: this floor was resolved for keliver %s, Kotlin %s, Zipline %s, Compose %s; this module is written for %s, %s, %s, %s.'
              % (built_for + writing))
        print('        Its real floor may differ: scripts/keliver-embed-floor.sh in a Keliver checkout resolves it.')
    print('  The full resolved list: %s' % floor_path)

try:
    report()
except Exception as e:
    print('warning: the dependency-floor report stopped (%s: %s); the floor is in %s.' % (type(e).__name__, e, floor_path))
PY
    [ "$FLOOR_RC" = 3 ] && fail "could not read the dependency floor ($FLOOR)."
    [ "$FLOOR_RC" = 0 ] || echo "warning: the dependency-floor report failed (exit $FLOOR_RC); the floor is in $FLOOR." >&2
  else
    echo "note: no dependency-floor report in this copy of the templates ($FLOOR); the tools bundle carries one, and scripts/keliver-embed-floor.sh writes it." >&2
  fi
fi

# --- stage everything, then move it into place in one step -----------------
for v in "$NAME" "$PACKAGE" "$APPLICATION_ID" "$BUNDLE_SERVER" "$API_BASE_URL"; do
  case "$v" in *@@*) fail "a value contains '@@', which the templates use as placeholders: '$v'." ;; esac
done
STAGE="$(mktemp -d "$(dirname "$TARGET")/.$(basename "$TARGET").XXXXXX")"
chmod 755 "$STAGE"
trap 'rm -rf "$STAGE"' EXIT
PKG_PATH="${PACKAGE//.//}"
# Edge to edge (the 0.5 line, whose android/ directory has its own MainActivity): the manifest's adjustResize (and predictive back), the one switch that
# brings back the padded root, and host screens that keep clear of the bars. All empty on the 0.4 line, so its output is unchanged.
ACTIVITY_ATTRS=""; APPLICATION_ATTRS=""; LINE_BUILD_CONFIG=""; LINE_PROPERTIES=""; HOST_SCREEN_IMPORT=""; HOST_SCREEN_PAD=""
if [ -f "$LINE_SRC/../android/MainActivity.kt" ]; then
  # The system's predictive back, on for Android 14 and 15 too (16 has it on for the host's targetSdk 36): only then does the host
  # hear a back gesture's progress, and no bundle can switch it on later (docs/DEVICE_HOST.md, "Predictive back").
  # The cost, onBackPressed and KEYCODE_BACK no longer called, is nothing in this activity, which has neither; its comment says it.
  # An empty task affinity: no other app's activity can be placed in this app's task. The launcher and links still find the running
  # task, by its root activity.
  ACTIVITY_ATTRS=$'\n            android:taskAffinity=""\n            android:windowSoftInputMode="adjustResize"\n            android:enableOnBackInvokedCallback="true"'
  # What a move to another phone leaves behind (src/line-0.5/android-res-host/xml): the host's preferences, and the guest's database
  # unless keliver.backupGuestDatabase says it follows the person.
  # The network (src/line-0.5/android-res-host/xml/keliver_network_*.xml): the certificate authorities that come with Android only,
  # and http only where usesCleartextTraffic already allows it (a debug build whose server is http), which picks the file.
  APPLICATION_ATTRS=$'\n        android:dataExtractionRules="${keliverTransferRules}"\n        android:networkSecurityConfig="@xml/keliver_network_${usesCleartextTraffic}"'
  LINE_BUILD_CONFIG=$'\n    // What a move to another phone does not copy (src/main/res/xml); the guest\'s database with it, unless you chose otherwise.\n    manifestPlaceholders[\'keliverTransferRules\'] = backupGuestDatabase == \'true\' ? \'@xml/keliver_transfer_with_database\' : \'@xml/keliver_transfer\'\n    // Edge to edge: keliver.padRoot=true brings back the padded root (gradle.properties).\n    def padRoot = providers.gradleProperty(\'keliver.padRoot\').getOrElse(\'\').trim()\n    if (!(padRoot in [\'\', \'true\', \'false\'])) {\n      throw new GradleException("keliver.padRoot must be true, false or empty (got \'$padRoot\').")\n    }\n    buildConfigField \'boolean\', \'KELIVER_PAD_ROOT\', "${padRoot == \'true\'}"'
  LINE_PROPERTIES=$'\n# The screen is edge to edge: the screens handle the window insets (statusBarsPadding,\n# imePadding, a Scaffold\'s padding; docs/DEVICE_HOST.md, "Edge to edge"). true pads the\n# whole screen to the safe area instead, for an app whose screens do not handle them.\n# Empty or false: edge to edge.\nkeliver.padRoot='
  # The host's look while a bundle loads (keliver.look). The standalone host's window has it from the tap on the icon
  # (src/line-0.5/android-res-host/values/keliver_look.xml): the activity's theme, over the application's fixed light one.
  if $EMBED; then LOOK_SETTING="setting('keliver.look', '')"; else LOOK_SETTING="providers.gradleProperty('keliver.look').getOrElse('').trim()"; fi
  ACTIVITY_ATTRS+=$'\n            android:theme="@style/Keliver.Look.${keliverLook}"'
  LINE_LOOK_CONFIG=$'\n    // What the host draws of its own (KeliverConfig.look): the loading and unavailable screens.\n    def look = '"$LOOK_SETTING"$'\n    if (!(look in [\'\', \'system\', \'light\', \'dark\']) && !(look ==~ /#[0-9a-fA-F]{6}/)) {\n      throw new GradleException("keliver.look must be system, light, dark, a colour as #RRGGBB, or empty (got \'$look\').")\n    }\n    buildConfigField \'String\', \'KELIVER_LOOK\', "\\"${look}\\""'
  $EMBED || LINE_LOOK_CONFIG+=$'\n    // The window before the first frame: light or dark, for a colour the one that is readable on it (as KeliverLook does).\n    def linear = { int at -> def c = Integer.parseInt(look.substring(at, at + 2), 16) / 255d; c <= 0.04045d ? c / 12.92d : Math.pow((c + 0.055d) / 1.055d, 2.4d) }\n    def lookIsDark = look == \'dark\' || (look.startsWith(\'#\') && 0.2126d * linear(1) + 0.7152d * linear(3) + 0.0722d * linear(5) <= 0.179d)\n    manifestPlaceholders[\'keliverLook\'] = look in [\'\', \'system\'] ? \'System\' : lookIsDark ? \'Dark\' : \'Light\''
  LINE_LOOK_PROPERTY=$'\n# What a person sees while a bundle loads: system (the phone\'s light or dark setting; empty\n# is the same), light, dark, or a background colour as #RRGGBB. Write the one your first\n# screen has, if it does not follow the phone (docs/DEVICE_HOST.md, "The host\'s look").\nkeliver.look='
  HOST_SCREEN_IMPORT=$'\nimport androidx.compose.foundation.layout.safeDrawingPadding'
  HOST_SCREEN_PAD=".safeDrawingPadding()"
fi
# The lowest sequence (the 0.5 line, marked in the same way): it starts at 1, so a bundle with no signed sequence is refused from the
# first release, and a non-debug build at 0 fails unless keliver.allowAnySequence says so. The 0.4 line keeps 0 and its warning.
MIN_SEQUENCE=""; LINE_ANY_SEQUENCE=""; LINE_SEQUENCE_CHECK=""; LINE_SEQUENCE_NOTE=""
AT_NONE="at 0 a new install runs any bundle your key ever signed"
if [ -f "$LINE_SRC/../android/MainActivity.kt" ]; then
  MIN_SEQUENCE=1
  if $EMBED; then
    SEQUENCE_FILE=keliver.properties; ANY_SEQUENCE="setting('keliver.allowAnySequence', '')"
  else
    SEQUENCE_FILE=gradle.properties; ANY_SEQUENCE="providers.gradleProperty('keliver.allowAnySequence').getOrElse('').trim()"
  fi
  LINE_ANY_SEQUENCE=$'\n  def anySequence = '"$ANY_SEQUENCE"
  LINE_SEQUENCE_CHECK=$'\n    if (!(anySequence in [\'\', \'true\', \'false\'])) {\n      throw new GradleException("keliver.allowAnySequence must be true, false or empty (got \'$anySequence\').")\n    }\n    if (!lowest && anySequence != \'true\') {\n      throw new GradleException(\'keliver.minSequence is 0 or empty, so a new install of this build would run any bundle your key ever signed. \' +\n        \'Write keliver.minSequence=1 in '"$SEQUENCE_FILE"$' before your first release, and before each later one the newest sequence you have published to every host \' +\n        \'(bundles/index.json). For a build that must run bundles with no signed sequence, or sets KeliverConfig.minSequence in code, write keliver.allowAnySequence=true.\')\n    }\n    if (lowest == 1) {\n      logger.warn(\'keliver: warning: keliver.minSequence is still 1 ('"$SEQUENCE_FILE"$'), so a new install runs any bundle your key signed with a sequence. \' +\n        \'Before each store release after the first, set it to the newest sequence you have published to every host (bundles/index.json).\')\n    }\n    // A policy is set in code, which this build does not see: a note, not a warning.\n    if (apiBaseUrl) {\n      logger.lifecycle("keliver: note: without a requestPolicy (KeliverConfig) a guest may call every path under $apiBaseUrl. " +\n        \'This build cannot see whether your app sets one; docs/DEVICE_HOST.md, "RequestPolicy".\')\n    }'
  LINE_SEQUENCE_NOTE=$'\n# It starts at 1: a bundle with no signed sequence is refused. At 0 or empty a\n# release build fails, unless keliver.allowAnySequence=true says that any bundle\n# your key signed may run.\nkeliver.allowAnySequence='
  AT_NONE="it is 1 now, so until you raise it a new install runs any bundle your key signed with a sequence; a release build at 0 fails"
fi
# The 0.5 line: every variant that is not debug checks its own minimum and key, and fails when it trusts the development store's
# key (recorded in keliver-development-key.pub) unless keliver.releaseTrustsDevelopmentKey=true (src/line-0.5/gradle).
LINE_RELEASE_KEY=""; LINE_VARIANT_CHECK=""; RECORD_DEV_KEY=false
if [ -f "$LINE_SRC/../android/MainActivity.kt" ]; then
  if $EMBED; then
    TRUSTS_SETTING="setting('keliver.releaseTrustsDevelopmentKey', '')"
  else
    TRUSTS_SETTING="providers.gradleProperty('keliver.releaseTrustsDevelopmentKey').getOrElse('').trim()"
  fi
  LINE_RELEASE_KEY="$(cat "$LINE_SRC/../gradle/release-key.gradle")"
  LINE_RELEASE_KEY="${LINE_RELEASE_KEY//@@RELEASE_TRUSTS_SETTING@@/$TRUSTS_SETTING}"
  LINE_RELEASE_KEY="${LINE_RELEASE_KEY//@@SETTINGS_FILE@@/$SEQUENCE_FILE}"
  LINE_VARIANT_CHECK="$(cat "$LINE_SRC/../gradle/variant-check.gradle")"
  LINE_VARIANT_CHECK="${LINE_VARIANT_CHECK//@@SETTINGS_FILE@@/$SEQUENCE_FILE}"
  TRUSTS_VALUE=""; $RELEASE_TRUSTS_DEV && TRUSTS_VALUE=true
  LINE_SEQUENCE_NOTE="$LINE_SEQUENCE_NOTE"$'\n# A build that is not debug and trusts the development store\'s key (keliver-development-key.pub,\n# which signs whatever the development portal publishes) fails, unless this is true: for a host\n# that is never released, a measurement or a test. A host you release trusts a production key\n# of its own (--production-key).\nkeliver.releaseTrustsDevelopmentKey='"$TRUSTS_VALUE"
  [ -n "$DEV_KEY_HEX" ] && RECORD_DEV_KEY=true
  if [ "$(printf '%s' "$KEY_HEX" | tr 'A-F' 'a-f')" = "$DEV_KEY_HEX" ] && ! $RELEASE_TRUSTS_DEV; then
    echo "note: the release build trusts this app's development key: a build that is not debug fails until you pass a production key of its own" >&2
    echo "      (--production-key), or write keliver.releaseTrustsDevelopmentKey=true in $SEQUENCE_FILE for a host that is never released." >&2
  fi
elif $RELEASE_TRUSTS_DEV; then
  echo "note: --release-trusts-development-key is for the 0.5 line; this app's line has no such check, so it changes nothing." >&2
fi
# The 0.5 line's benchmark build type may measure against a loopback server over http (src/line-0.5/gradle/loopback-*.gradle).
# 0.4 has no such files, and its output is unchanged.
LINE_LOOPBACK=""; LINE_LOOPBACK_CHECK=""; LINE_URL_CHECK=checkReleaseUrls; LINE_BENCHMARK=""
if [ -f "$LINE_SRC/../gradle/loopback-check.gradle" ]; then
  LINE_LOOPBACK="$(cat "$LINE_SRC/../gradle/loopback-settings.gradle")"
  LINE_LOOPBACK_CHECK="$(cat "$LINE_SRC/../gradle/loopback-check.gradle")"
  LINE_URL_CHECK='urlCheckFor(variant.buildType)'
  if $EMBED; then
    LOOPBACK_NOTE="This library sets no cleartext rule: your app's benchmark network security config must allow those two names."
  else
    LOOPBACK_NOTE="Every other host still needs https (src/benchmark/res/xml)."
    LINE_BENCHMARK=$'\n      // http, and to the device itself only (src/benchmark/res/xml/keliver_network_true.xml), when every configured server is loopback.\n      if (loopbackHttp) {\n        manifestPlaceholders[\'usesCleartextTraffic\'] = \'true\'\n      }'
  fi
  LINE_LOOPBACK_CHECK="${LINE_LOOPBACK_CHECK//@@LOOPBACK_NOTE@@/$LOOPBACK_NOTE}"
fi
# The app's own name (the 0.5 line): the host refuses a bundle signed for another app (keliver.app; docs/DEVICE_HOST.md, "The signed app").
APP_NAME=""; LINE_APP_CONFIG=""; LINE_APP_PROPERTY=""
if [ -f "$LINE_SRC/../android/MainActivity.kt" ]; then
  APP_NAME="$(keliver_app_name "$APP")" \
    || fail "appName in keliver.portal.json must be letters, digits, '.', '_' and '-', at most 64, a letter or digit first (got '$APP_NAME')."
  if $EMBED; then APP_NAME_VALUE="setting('keliver.appName', '')"; else APP_NAME_VALUE="providers.gradleProperty('keliver.appName').getOrElse('').trim()"; fi
  LINE_APP_CONFIG=$'\n    // This app\'s name, as its bundles are signed for it (keliver.app): one signed for another app is refused.\n    def appName = '"$APP_NAME_VALUE"$'\n    if (appName && !(appName ==~ /[A-Za-z0-9][A-Za-z0-9._-]{0,63}/)) {\n      throw new GradleException("keliver.appName must be letters, digits, \'.\', \'_\' and \'-\', at most 64, a letter or digit first, or empty (got \'$appName\').")\n    }\n    buildConfigField \'String\', \'KELIVER_APP_NAME\', "\\"${appName}\\""'
  LINE_APP_PROPERTY=$'\n# This app\'s name, as its bundles are signed for it: "appName" in keliver.portal.json,\n# which must be the same. A bundle signed for another app is refused, so two apps\n# that share a signing key do not run each other\'s; one that names no app is not.\n# Empty: the name is not looked at.\nkeliver.appName='"$APP_NAME"
  LINE_APP_CONFIG+="$LINE_LOOK_CONFIG"; LINE_APP_PROPERTY+="$LINE_LOOK_PROPERTY" # the look (above), in both modes
fi
subst() { # <src> <dst>
  mkdir -p "$(dirname "$2")"
  python3 - "$1" "$2" "$NAME" "$PACKAGE" "$APPLICATION_ID" "$BUNDLE_SERVER" "$API_BASE_URL" \
    "$KELIVER_VERSION" "$ZIPLINE_VERSION" "$KOTLIN_VERSION" "$COMPOSE_VERSION" "$AGP_VERSION" "$CHANNEL" \
    "$DEBUG_LINK_SCHEME" "$ZIPLINE_GROUP" "$ZIPLINE_PLUGIN_ID" \
    "$TOOLCHAIN_COMPILE_SDK" "$TOOLCHAIN_TARGET_SDK" "$TOOLCHAIN_JDK" "$KOTLIN_ANDROID_APPLY" "$EMBED_KOTLIN_PLUGIN" \
    "$TOOLCHAIN_OKHTTP" "$TOOLCHAIN_COROUTINES" "$IMAGE_DEPENDENCIES" "$LINE_DEPENDENCIES" "$EMBED" \
    "$ACTIVITY_ATTRS" "$LINE_BUILD_CONFIG" "$LINE_PROPERTIES" "$HOST_SCREEN_IMPORT" "$HOST_SCREEN_PAD" \
    "$MIN_SEQUENCE" "$LINE_ANY_SEQUENCE" "$LINE_SEQUENCE_CHECK" "$LINE_SEQUENCE_NOTE" \
    "$LINE_APP_CONFIG" "$LINE_APP_PROPERTY" "$APPLICATION_ATTRS" "$LINE_RELEASE_KEY" "$LINE_VARIANT_CHECK" \
    "$LINE_LOOPBACK" "$LINE_LOOPBACK_CHECK" "$LINE_URL_CHECK" "$LINE_BENCHMARK" <<'PY'
import re, sys
src, dst, name, pkg, appid, server, api, kv, zv, ktv, cv, agp, channel, link_scheme, zg, zid, \
    csdk, tsdk, jdk, kapply, ekplugin, okhttp, coroutines, image_deps, line_deps, embed, \
    activity_attrs, build_config, line_props, screen_import, screen_pad, \
    min_sequence, any_sequence, sequence_check, sequence_note, \
    app_config, app_property, application_attrs, release_key, variant_check, \
    loopback, loopback_check, url_check, benchmark = sys.argv[1:45]
s = open(src, encoding='utf-8').read()
# The image and the line's widget dependencies are one line each, at the placeholder's indent.
s = re.sub(r'(?m)^([ \t]*)@@IMAGE_DEPENDENCIES@@$',
           lambda m: '\n'.join(m.group(1) + d for d in image_deps.splitlines()), s)
s = re.sub(r'(?m)^([ \t]*)@@LINE_DEPENDENCIES@@$',
           lambda m: '\n'.join(m.group(1) + d for d in line_deps.splitlines()), s)
for k, v in {'NAME': name, 'PACKAGE': pkg, 'APPLICATION_ID': appid, 'BUNDLE_SERVER': server,
             'API_BASE_URL': api, 'KELIVER_VERSION': kv, 'ZIPLINE_VERSION': zv,
             'KOTLIN_VERSION': ktv, 'COMPOSE_VERSION': cv, 'AGP_VERSION': agp, 'CHANNEL': channel,
             'DEBUG_LINK_SCHEME': link_scheme, 'ZIPLINE_GROUP': zg, 'ZIPLINE_PLUGIN_ID': zid,
             'COMPILE_SDK': csdk, 'TARGET_SDK': tsdk, 'JDK': jdk,
             'KOTLIN_ANDROID_APPLY': kapply, 'EMBED_KOTLIN_PLUGIN': ekplugin,
             'OWNS_COIL_SINGLETON': 'false' if embed == 'true' else 'true',
             'OKHTTP_VERSION': okhttp, 'COROUTINES_VERSION': coroutines,
             'ACTIVITY_ATTRS': activity_attrs, 'LINE_BUILD_CONFIG': build_config, 'LINE_PROPERTIES': line_props,
             'HOST_SCREEN_IMPORT': screen_import, 'HOST_SCREEN_PAD': screen_pad,
             'MIN_SEQUENCE': min_sequence, 'LINE_ANY_SEQUENCE': any_sequence,
             'LINE_SEQUENCE_CHECK': sequence_check, 'LINE_SEQUENCE_NOTE': sequence_note,
             'LINE_APP_CONFIG': app_config, 'LINE_APP_PROPERTY': app_property,
             'APPLICATION_ATTRS': application_attrs,
             'LINE_RELEASE_KEY': release_key, 'LINE_VARIANT_CHECK': variant_check,
             'LINE_LOOPBACK': loopback, 'LINE_LOOPBACK_CHECK': loopback_check, 'LINE_URL_CHECK': url_check,
             'LINE_BENCHMARK': benchmark}.items():
    s = s.replace('@@' + k + '@@', v)
assert '@@' not in s, 'unsubstituted placeholder in ' + src
open(dst, 'w', encoding='utf-8').write(s)
PY
}
if $EMBED; then
  for f in build.gradle keliver.properties consumer-rules.pro src/main/AndroidManifest.xml; do
    subst "$EMBED_TEMPLATES/$f" "$STAGE/$f"
  done
else
  for f in settings.gradle gradle.properties build.gradle proguard-rules.pro src/main/AndroidManifest.xml; do
    subst "$TEMPLATES/$f" "$STAGE/$f"
  done
fi
# Timing marks (M0) and the guest frame profile (M4): the real ones for debug and benchmark, a
# no-op for every other build type. C16: the 0.5 line edits the timing set (the guest's composed(), and its split in the
# "frames" line), never the no-op one.
EDIT_TMP="$STAGE/.line-edits"; mkdir -p "$EDIT_TMP"
for set in timing notiming; do
  for f in "$TEMPLATES"/src/$set/kotlin/*.kt; do
    src="$f"
    if [ "$set" = timing ] && [ -f "$LINE_SRC/../patches/$(basename "$f").edits" ]; then
      [ -f "$HERE/keliver-line-edits.py" ] || fail "keliver-line-edits.py is missing beside this script ($HERE)."
      python3 "$HERE/keliver-line-edits.py" "$LINE_SRC/../patches/$(basename "$f").edits" "$f" "$EDIT_TMP/$(basename "$f")" \
        || fail "the $KELIVER_LINE line's edits to $(basename "$f") do not apply to this template (a change to the shared file moved an anchor: update patches/$(basename "$f").edits)."
      src="$EDIT_TMP/$(basename "$f")"
    fi
    subst "$src" "$STAGE/src/$set/kotlin/$PKG_PATH/$(basename "$f")"
  done
done
rm -rf "$EDIT_TMP"
# The same Kotlin in both modes; only the app shell (its Application and its
# activity) stays out of the library.
#
# NF5 A5: a line may edit a shared file (src/line-<line>/patches/<File>.kt.edits, applied by keliver-line-edits.py before the
# placeholders are substituted): the 0.5 line's cached first frame calls into KeliverHost.kt, KeliverScreen.kt and HostApp.kt. The 0.4
# line has no patches/ directory, so its files stay byte for byte (scripts/fixtures/host-0.4.1/*.sha256).
EDIT_TMP="$STAGE/.line-edits"; mkdir -p "$EDIT_TMP"
for f in "$TEMPLATES"/src/main/kotlin/*.kt; do
  if $EMBED; then case "$(basename "$f")" in HostApp.kt|MainActivity.kt) continue ;; esac; fi
  src="$f"
  if [ -f "$LINE_SRC/../patches/$(basename "$f").edits" ]; then
    [ -f "$HERE/keliver-line-edits.py" ] || fail "keliver-line-edits.py is missing beside this script ($HERE)."
    python3 "$HERE/keliver-line-edits.py" "$LINE_SRC/../patches/$(basename "$f").edits" "$f" "$EDIT_TMP/$(basename "$f")" \
      || fail "the $KELIVER_LINE line's edits to $(basename "$f") do not apply to this template (a change to the shared file moved an anchor: update patches/$(basename "$f").edits)."
    src="$EDIT_TMP/$(basename "$f")"
  fi
  subst "$src" "$STAGE/src/main/kotlin/$PKG_PATH/$(basename "$f")"
done
rm -rf "$EDIT_TMP"
# NF5 H0: the app's line's files (checked above).
for f in KeliverLine.kt HostFeatures.kt; do
  subst "$LINE_SRC/$f" "$STAGE/src/main/kotlin/$PKG_PATH/$f"
done
# NF5 B4f: the 0.5 line's reveal (counts, back and the screen reader's change; HostFeatures.kt declares keliver.nav.reveal@1 for
# it). The 0.4 line has none, and its output is unchanged.
if [ -f "$LINE_SRC/KeliverReveal.kt" ]; then
  subst "$LINE_SRC/KeliverReveal.kt" "$STAGE/src/main/kotlin/$PKG_PATH/KeliverReveal.kt"
fi
# Key-value storage (keliver.hostStorage@1), bound by the line's edits to KeliverHost.kt. The 0.4 line has none.
if [ -f "$LINE_SRC/SqlHostStorage.kt" ]; then
  subst "$LINE_SRC/SqlHostStorage.kt" "$STAGE/src/main/kotlin/$PKG_PATH/SqlHostStorage.kt"
fi
# A start that does not wait for a slow server, the database gate of a release that has not shown yet, and the rules of an app's
# own bundle connection settings, the wipe of what the guest stored, and the origins guests' images may come from. The 0.4 line has
# none of them.
for f in EarlyStart.kt GatedHostSqlDriver.kt BundleHttpRules.kt GuestWipe.kt GuestImageOrigins.kt; do
  if [ -f "$LINE_SRC/$f" ]; then subst "$LINE_SRC/$f" "$STAGE/src/main/kotlin/$PKG_PATH/$f"; fi
done
# MS4-14b: the 0.5 line's platform file (the Android half of its Material 3 theme: dynamic colour). The 0.4 line has no
# android/ directory, and its output is unchanged.
if [ -d "$LINE_SRC/../android" ]; then
  for f in "$LINE_SRC"/../android/*.kt; do
    # The line's MainActivity replaces the shared one (above); an embedded module has no activity of its own.
    if $EMBED && [ "$(basename "$f")" = MainActivity.kt ]; then continue; fi
    subst "$f" "$STAGE/src/main/kotlin/$PKG_PATH/$(basename "$f")"
  done
fi
# The 0.5 line's own strings (the saved frame's spoken "Loading…"), which an app translates by defining the same names. The
# 0.4 line has no android-res/, and its output is unchanged.
if [ -d "$LINE_SRC/../android-res" ]; then
  mkdir -p "$STAGE/src/main/res"
  cp -R "$LINE_SRC/../android-res/." "$STAGE/src/main/res/"
fi
# What the standalone host's manifest names (its data extraction rules); a library module has no say in its app's.
if ! $EMBED && [ -d "$LINE_SRC/../android-res-host" ]; then
  mkdir -p "$STAGE/src/main/res"
  cp -R "$LINE_SRC/../android-res-host/." "$STAGE/src/main/res/"
fi
# The benchmark build type's own network file, used only when its servers are loopback (build.gradle: loopbackHttp).
if ! $EMBED && [ -d "$LINE_SRC/../android-res-benchmark" ]; then
  mkdir -p "$STAGE/src/benchmark/res"
  cp -R "$LINE_SRC/../android-res-benchmark/." "$STAGE/src/benchmark/res/"
fi
# NF5 B4f: the reveal counts' timing mark, in the timing set (debug, benchmark) or the notiming set (everything else), so a release
# build builds no mark text. The 0.4 line has no android-timing/ or android-notiming/, and its output is unchanged.
for set in timing notiming; do
  if [ -d "$LINE_SRC/../android-$set" ]; then
    for f in "$LINE_SRC"/../android-$set/*.kt; do
      subst "$f" "$STAGE/src/$set/kotlin/$PKG_PATH/$(basename "$f")"
    done
  fi
done
# MS4-32 slice 2: the optional groups' files (the chosen form of each), under the names without "no-".
for f in $GROUP_FILES; do
  subst "$f" "$STAGE/src/main/kotlin/$PKG_PATH/$(basename "$f" | sed 's/^no-//; s/^pickers-level\.kt$/PickersLevel.kt/; s/^overlays-level\.kt$/OverlaysLevel.kt/; s/^pickers\.kt$/PickersGroup.kt/; s/^overlays\.kt$/OverlaysGroup.kt/; s/^guest-bars-level\.kt$/GuestBarsLevel.kt/; s/^guest-bars\.kt$/GuestBarsGroup.kt/')"
done
# MS4-32 slice 3: an app with app components (key 100; the detection keliver-new-publish-target.sh uses, one
# implementation) gets a host that renders them and declares their level: the app root's widget system and
# protocol, the app's composeui module and its root's host protocol as dependencies (from the app's own build),
# and key 100 in generatedLevels(). The 0.5 line only; an app without components is not touched by this.
if [ "$KELIVER_LINE" = 0.5 ]; then
  [ -f "$HERE/keliver-app-components.py" ] || fail "keliver-app-components.py is missing beside this script ($HERE)."
  # Exit 0 = components, 1 = none; any other exit (the helper's own crash is 2) is refused, never read as "none".
  AC_RC=0; python3 "$HERE/keliver-app-components.py" detect "$APP" || AC_RC=$?
  [ "$AC_RC" -le 1 ] || fail "keliver-app-components.py could not tell whether this app has app components (exit $AC_RC); fix that first."
  if [ "$AC_RC" = 0 ]; then
    AC_KIND=android; AC_INCLUDE=".."; AC_FLAGS=()
    if $EMBED; then
      AC_KIND=embed
      if [ "$INTO" = "$APP" ]; then AC_FLAGS+=(--into-app); fi
      AC_INCLUDE="$(python3 -c 'import os,sys; print(os.path.relpath(sys.argv[1], sys.argv[2]))' "$APP" "$INTO")"
    fi
    $PICKERS && AC_FLAGS+=(--pickers)
    $OVERLAYS && AC_FLAGS+=(--overlays)
    AC_OUT="$(python3 "$HERE/keliver-app-components.py" stage "$AC_KIND" "$APP" "$STAGE" "$PACKAGE" "$LINE_SRC/.." "$AC_INCLUDE" ${AC_FLAGS[@]+"${AC_FLAGS[@]}"})" \
      || fail "${AC_OUT#ERROR }"
    case "$AC_OUT" in ok*) ;; *) fail "unexpected app-components output: $AC_OUT" ;; esac
  fi
  # The app's own bridge modules (docs/BRIDGES_HOWTO.md): the build files read "bridgeModules" of keliver.portal.json at every
  # build, so an app that adds a bridge later edits that line only. After the components: both use one includeBuild.
  BR_KIND=android; BR_PATH=".."; BR_FLAG=""
  if $EMBED; then
    BR_KIND=embed; [ "$INTO" != "$APP" ] || BR_FLAG=--into-app
    BR_PATH="$(python3 -c 'import os,sys; print(os.path.relpath(sys.argv[1], sys.argv[2]))' "$APP" "$TARGET")"
  fi
  BR_OUT="$(python3 "$HERE/keliver-app-components.py" bridges "$BR_KIND" "$APP" "$STAGE" "$LINE_SRC/.." "$BR_PATH" "$KELIVER_VERSION" ${BR_FLAG:+"$BR_FLAG"})" \
    || fail "${BR_OUT#ERROR }"
  case "$BR_OUT" in ok*) ;; *) fail "unexpected bridge-module output: $BR_OUT" ;; esac
fi
# The summary's app-components and bridge lines: what was wired, and what the embed host's app must add.
ac_report() {
  if [ -n "${AC_OUT:-}" ]; then
    echo "  app components   ${AC_OUT%%$'\n'*}" | sed 's/app components   ok /app components   /'
    printf '%s\n' "$AC_OUT" | sed -n 's/^note /  note: /p'
  fi
  case "${BR_OUT:-}" in "ok "*)
    echo "  bridge modules   ${BR_OUT%%$'\n'*}" | sed 's/bridge modules   ok /bridge modules   /'
    printf '%s\n' "$BR_OUT" | sed -n 's/^note /  note: /p' ;;
  esac
}
# ED3: the debug link, in the debug source set only (its activity, its check and its intent
# filter): a release build compiles and merges none of it. The library's debug variant is the
# one an app's debug build uses.
subst "$TEMPLATES/src/debug/AndroidManifest.xml" "$STAGE/src/debug/AndroidManifest.xml"
for f in "$TEMPLATES"/src/debug/kotlin/*.kt; do
  subst "$f" "$STAGE/src/debug/kotlin/$PKG_PATH/$(basename "$f")"
done
# The host kit's JVM tests, in the standalone host (its build declares their dependencies).
if ! $EMBED; then
  # A line may edit a shared test as it edits a shared file (the 0.5 line's host fails with HostHttpFailed, not an IOException).
  mkdir -p "$EDIT_TMP"
  for f in "$TEMPLATES"/src/test/kotlin/*.kt; do
    src="$f"
    if [ -f "$LINE_SRC/../patches/$(basename "$f").edits" ]; then
      python3 "$HERE/keliver-line-edits.py" "$LINE_SRC/../patches/$(basename "$f").edits" "$f" "$EDIT_TMP/$(basename "$f")" \
        || fail "the $KELIVER_LINE line's edits to $(basename "$f") do not apply to this template (a change to the shared test moved an anchor: update patches/$(basename "$f").edits)."
      src="$EDIT_TMP/$(basename "$f")"
    fi
    subst "$src" "$STAGE/src/test/kotlin/$PKG_PATH/$(basename "$f")"
  done
  rm -rf "$EDIT_TMP"
  # The frame profile's window exists only in the debug and benchmark builds (src/timing).
  for f in "$TEMPLATES"/src/testDebug/kotlin/*.kt; do
    subst "$f" "$STAGE/src/testDebug/kotlin/$PKG_PATH/$(basename "$f")"
  done
  # C16: the line's own tests of that window (the 0.5 line's split; the 0.4 line has none).
  for f in "$LINE_SRC"/../testDebug/kotlin/*.kt; do
    [ -f "$f" ] || continue
    subst "$f" "$STAGE/src/testDebug/kotlin/$PKG_PATH/$(basename "$f")"
  done
  # MS4-04: the behavioural checks of the host features the app's line declares, in that line's
  # own test files (src/line-<line>/test/kotlin/; the 0.4 line has none).
  for f in "$TEMPLATES/src/line-$KELIVER_LINE/test/kotlin"/*.kt; do
    [ -f "$f" ] || continue
    subst "$f" "$STAGE/src/test/kotlin/$PKG_PATH/$(basename "$f")"
  done
fi
mkdir -p "$STAGE/src/main/assets/keliver"
printf '%s\n' "$KEY_HEX" > "$STAGE/src/main/assets/keliver/portal_ed25519.pub"
# --production-key: the development store's key, which the debug build type alone reads (not packaged).
if [ -n "$DEBUG_KEY_HEX" ]; then
  mkdir -p "$STAGE/src/debug/keliver"
  printf '%s\n' "$DEBUG_KEY_HEX" > "$STAGE/src/debug/keliver/portal_ed25519.pub"
fi
# The 0.5 line: the development store's public key, so that a release build which trusts it fails (build.gradle, checkKeliver<Variant>).
if $RECORD_DEV_KEY; then
  printf '%s\n' "$DEV_KEY_HEX" > "$STAGE/keliver-development-key.pub"
fi
cat > "$STAGE/.gitignore" <<'EOF'
/build/
/.gradle/
/local.properties
EOF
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

if $EMBED; then
  # What the existing app must supply; warned, not refused (its build may declare
  # them in ways this cannot see).
  found(){ grep -rqsE "$1" "$INTO"/settings.gradle* "$INTO"/build.gradle* "$INTO"/gradle/libs.versions.toml 2>/dev/null; }
  found "${ZIPLINE_PLUGIN_ID//./\\.}" || echo "warning: no $ZIPLINE_PLUGIN_ID plugin found in $INTO's settings, build or version catalog: the library needs it ($ZIPLINE_VERSION for Kotlin $KOTLIN_VERSION)." >&2
  # review-340: an existing plugin line is left alone, but one pinned to another version than the libraries get is said.
  stale_zipline=$(grep -rhsE "${ZIPLINE_PLUGIN_ID//./\\.}['\"]? +version +['\"]" "$INTO"/settings.gradle* "$INTO"/build.gradle* 2>/dev/null \
    | sed -E "s/.*version +['\"]([^'\"]+)['\"].*/\\1/" | grep -vxF "$ZIPLINE_VERSION" | head -1 || true)
  [ -z "$stale_zipline" ] || echo "warning: $INTO pins the $ZIPLINE_PLUGIN_ID plugin at $stale_zipline, and the library builds on $ZIPLINE_VERSION: the two must match (the scaffolder leaves your plugin line as it is; update it)." >&2
  if $KELIVER_ZIPLINE_FORK && found 'app\.cash\.zipline'; then
    echo "warning: $INTO names app.cash.zipline: Keliver $KELIVER_VERSION builds on Keliver's Zipline fork ($ZIPLINE_GROUP), and Gradle refuses a classpath with both. Replace upstream Zipline's plugin and libraries with the fork's (same artifact names)." >&2
  fi
  found 'kotlin\.plugin\.compose|plugin-compose|compose-compiler' || echo "warning: no Kotlin Compose compiler plugin found in $INTO's build: the library needs org.jetbrains.kotlin.plugin.compose." >&2
  found "${KOTLIN_VERSION//./\\.}([^0-9]|\$)" || echo "warning: no Kotlin $KOTLIN_VERSION found in $INTO's build: Zipline $ZIPLINE_VERSION's compiler plugin needs Kotlin $KOTLIN_VERSION." >&2
  if [ "$TOOLCHAIN_AGP_MIN" != - ]; then
    echo "note: Keliver $KELIVER_VERSION's libraries need $INTO on AGP $TOOLCHAIN_AGP_MIN or newer (Keliver builds with $TOOLCHAIN_AGP) and compileSdk $TOOLCHAIN_COMPILE_SDK (this module's); AGP $AGP_VERSION's own floor is Gradle $TOOLCHAIN_GRADLE_MIN." >&2
    if [ -n "$EMBED_AGP_FROM" ] && ! keliver_version_at_least "$EMBED_AGP" "$TOOLCHAIN_AGP_MIN"; then
      echo "warning: $INTO is on AGP $EMBED_AGP ($EMBED_AGP_FROM), older than $TOOLCHAIN_AGP_MIN: Google's minimum for compileSdk $TOOLCHAIN_COMPILE_SDK is $TOOLCHAIN_AGP_MIN, so update the app's AGP." >&2
    fi
  fi
  [ -z "$EMBED_KOTLIN_NOTE" ] || echo "$EMBED_KOTLIN_NOTE" >&2
  echo "created $MODULE/ in $INTO — this app's Keliver host, as a library module"
  echo "  Keliver          $KELIVER_VERSION (the $KELIVER_LINE line: $ZIPLINE_GROUP $ZIPLINE_VERSION, Kotlin $KOTLIN_VERSION, compileSdk $TOOLCHAIN_COMPILE_SDK)"
  case "$EMBED_KOTLIN_PLUGIN" in "  id "*) kp="org.jetbrains.kotlin.android applied" ;; *) kp="none (AGP's built-in Kotlin)" ;; esac
  # (No quote inside ${...:-...} here: bash 3.2 reads one there as opening a string.)
  agp_from="$EMBED_AGP_FROM"; [ -n "$agp_from" ] || agp_from="assumed: the line's"
  builtin_note=""; [ -z "$EMBED_BUILTIN_KOTLIN" ] || builtin_note=", android.builtInKotlin=$EMBED_BUILTIN_KOTLIN"
  echo "  Kotlin plugin    $kp, for AGP $EMBED_AGP ($agp_from)$builtin_note"
  echo "  package          $PACKAGE"
  echo "  bundle server    $BUNDLE_SERVER"
  echo "  channel          $CHANNEL$([ "$CHANNEL" = stable ] || echo ' (and stable)')"
  echo "  HostHttp         ${API_BASE_URL:-not provided (no --api-base-url)}"
  echo "  trusts the key   ${KEY_HEX:0:8}… from $KEY_ORIGIN"
  echo "                   commit $MODULE/src/main/assets/keliver/portal_ed25519.pub"
  keliver_key_report
  echo "  debug link       $DEBUG_LINK_SCHEME://keliver-debug/bundles?server=<the device proxy>   (debug builds only)"
  ac_report
  [ -z "$GROUPS_LINE" ] || { echo "  editor groups    $GROUPS_LINE"; keliver_compose_groups_missing_report "$PICKERS" "$OVERLAYS"; }
  echo "next, in YOUR app (nothing of it was changed):"
  keliver_key_next_step
  if [ "$TOOLCHAIN_AGP_MIN" != - ]; then
    echo "  toolchain:            Kotlin $KOTLIN_VERSION, AGP $TOOLCHAIN_AGP_MIN or newer, compileSdk $TOOLCHAIN_COMPILE_SDK"
    echo "  plugins:              org.jetbrains.kotlin.plugin.compose $KOTLIN_VERSION, $ZIPLINE_PLUGIN_ID $ZIPLINE_VERSION"
  fi
  echo "  settings.gradle:      include ':$MODULE'"
  echo "  app/build.gradle:     implementation project(':$MODULE')"
  echo "  your Application:     val keliver by lazy { $PACKAGE.KeliverHost.create(this) }   (one, in the main process only: KeliverHost.isMainProcess(this))"
  echo "  a Compose screen:     $PACKAGE.KeliverScreen(keliver, Modifier.fillMaxSize())"
  echo "  or a View layout:     $PACKAGE.KeliverView(context).apply { host = keliver }"
  [ -z "$API_BASE_URL" ] || echo "  HostHttp, your client: $PACKAGE.KeliverHost.create(this, $PACKAGE.KeliverConfig.fromBuild(this, requestPolicy = $PACKAGE.RequestPolicy(...), httpClient = yourOkHttpClient))"
  echo "  settings: $MODULE/keliver.properties (or -Pkeliver.bundleServer=...); an http:// server needs YOUR app's cleartext permission in debug"
  echo "  before each store release: keliver.minSequence in $MODULE/keliver.properties = your newest published sequence (bundles/index.json); $AT_NONE"
  exit 0
fi

# host-android builds with this app's Gradle wrapper (./gradlew -p host-android): say so when that
# Gradle is older than the line's AGP accepts (an app keliver-init made before its line's toolchain).
WRAPPER_PROPS="$APP/gradle/wrapper/gradle-wrapper.properties"
if [ -z "${KELIVER_HOST_AGP_VERSION:-}" ] && [ -f "$WRAPPER_PROPS" ]; then
  APP_GRADLE="$(sed -nE 's#^distributionUrl=.*gradle-([0-9][0-9A-Za-z.+-]*)-(bin|all)\.zip.*#\1#p' "$WRAPPER_PROPS" | head -1)"
  if [ -n "$APP_GRADLE" ] && ! keliver_version_at_least "$APP_GRADLE" "$TOOLCHAIN_GRADLE_MIN"; then
    echo "warning: this app's Gradle wrapper is Gradle $APP_GRADLE; AGP $AGP_VERSION (Keliver $KELIVER_VERSION) needs Gradle $TOOLCHAIN_GRADLE_MIN or newer." >&2
    echo "         In gradle/wrapper/gradle-wrapper.properties set" >&2
    echo "           distributionUrl=https\\://services.gradle.org/distributions/gradle-$TOOLCHAIN_GRADLE-bin.zip" >&2
    echo "           distributionSha256Sum=$TOOLCHAIN_GRADLE_SHA256" >&2
  fi
fi

echo "created host-android/ — this app's production Android host"
echo "  Keliver          $KELIVER_VERSION (the $KELIVER_LINE line: $ZIPLINE_GROUP $ZIPLINE_VERSION, Kotlin $KOTLIN_VERSION, AGP $AGP_VERSION, compileSdk $TOOLCHAIN_COMPILE_SDK)"
echo "  package          $PACKAGE"
echo "  application id   $APPLICATION_ID"
echo "  bundle server    $BUNDLE_SERVER"
echo "  channel          $CHANNEL$([ "$CHANNEL" = stable ] || echo ' (and stable)')"
echo "  HostHttp         ${API_BASE_URL:-not provided (no --api-base-url)}"
echo "  trusts the key   ${KEY_HEX:0:8}… from $KEY_ORIGIN"
echo "                   commit host-android/src/main/assets/keliver/portal_ed25519.pub"
keliver_key_report
echo "  debug link       $DEBUG_LINK_SCHEME://keliver-debug/bundles?server=<the device proxy>   (debug builds only)"
ac_report
[ -z "$GROUPS_LINE" ] || { echo "  editor groups    $GROUPS_LINE"; keliver_compose_groups_missing_report "$PICKERS" "$OVERLAYS"; }
echo "next:"
keliver_key_next_step
echo "  ./gradlew -p host-android assembleDebug     (needs an Android SDK: ANDROID_HOME, or host-android/local.properties)"
echo "  a release build needs https:// servers and your own signing config in host-android/build.gradle"
echo "  before each store release: keliver.minSequence in host-android/gradle.properties = your newest published sequence (bundles/index.json); $AT_NONE"
echo "  publish a bundle (the relay's POST /publish), then install and launch the host."
