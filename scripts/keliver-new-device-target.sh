#!/usr/bin/env bash
#
# keliver new-device-target — give an existing keliver-init app a device path.
#
#   keliver-new-device-target.sh [--screen NAME] [--presenter NAME] [--root NAME]
#
# Run from the APP repo root (the directory holding keliver.portal.json).
#
# WHAT THIS IS FOR. `keliver-init` scaffolds a guest-only project: `js { browser() }`
# and no Android/iOS target. That is correct — a Keliver guest is not an app
# module — but it leaves a new adopter with no way to see their screens on a
# device without hand-assembling four things. This emits exactly those four:
#
#   1. the Zipline plugin, in settings.gradle pluginManagement
#   2. the plugin applied + `binaries.executable()` (needed for
#      serveDevelopmentZipline). Without it, the js block may hold browser() and
#      nodejs() and comments, and nothing else; its lines stay.
#   3. the published deps a Treehouse guest needs
#   4. src/jsMain/kotlin/device/Main.kt — binds a PortalPresenter that renders
#      your screen with your presenter
#
# It does NOT generate an Android application module: it wires the app to the
# generic device host (`dev.keliver.portaldevice`), which loads a guest bundle
# over HTTP. For a bespoke host, copy `sample/host-android` instead.
#
# WHAT Main.kt SHOWS (Roots: 0.5.0 and later only). A "Root" is a @Composable `<Name>Root()` in logic/ (top
# level, not private or suspend, no required parameter; keliver-init writes
# HomeRoot): what the app builds there (navigation, a menu, a presenter's
# arguments) is what a device shows. No presenter is needed then.
#   no flag            the app's one Root, whatever its screens are called; of
#                      several, the one named after the only screen
#   --root HomeRoot    that Root
#   --screen XScreen   XRoot() if there is one, else XScreen(<Name>Presenter())
# Without a Root, Main.kt calls `<Name>Screen(<Name>Presenter())`.
#
# ALL-OR-NOTHING: every planned edit is validated and staged before anything is
# written. A rejected input leaves the app byte-identical.
#
set -euo pipefail

KELIVER_VERSION_GIVEN="${KELIVER_VERSION:+yes}"
KELIVER_VERSION="${KELIVER_VERSION:-}" # default: the app's appRuntime.keliverVersion, below (no fixed fallback)
ZIPLINE_VERSION_GIVEN="${ZIPLINE_VERSION:+yes}"
ZIPLINE_VERSION="${ZIPLINE_VERSION:-}" # default: the line's (keliver-runtime-line.sh), below
SCREEN=""
PRESENTER=""
PRESENTER_GIVEN=""
WANT_ROOT=""
while [ $# -gt 0 ]; do
  case "$1" in
    --screen)    [ $# -ge 2 ] || { echo "--screen needs a value" >&2; exit 2; }; SCREEN="$2"; shift 2 ;;
    --presenter) [ $# -ge 2 ] || { echo "--presenter needs a value" >&2; exit 2; }; PRESENTER="$2"; PRESENTER_GIVEN=yes; shift 2 ;;
    --root)      [ $# -ge 2 ] || { echo "--root needs a value" >&2; exit 2; }; WANT_ROOT="$2"; shift 2 ;;
    -h|--help)   sed -n '2,37p' "${BASH_SOURCE[0]}"; exit 0 ;;
    *)           echo "unknown option: $1" >&2; exit 2 ;;
  esac
done

APP="$(pwd)"
[ -f "$APP/keliver.portal.json" ] || { echo "error: no keliver.portal.json here — run from the app root" >&2; exit 1; }
[ -f "$APP/build.gradle" ] || { echo "error: no build.gradle here" >&2; exit 1; }
[ -f "$APP/settings.gradle" ] || { echo "error: no settings.gradle here" >&2; exit 1; }
[ -e "$APP/src/jsMain/kotlin/device" ] && { echo "error: $APP/src/jsMain/kotlin/device already exists — refusing to overwrite" >&2; exit 1; }

# The Keliver version: the app's own (appRuntime.keliverVersion, which
# keliver-init writes), so an app that stays on an older release does not get a
# mix; KELIVER_VERSION overrides it. It picks the whole toolchain
# (keliver-runtime-line.sh), so a keliver.portal.json that cannot be read or
# parsed, or names no appRuntime.keliverVersion, is refused (as the host
# scaffolders refuse it) rather than read as some default version.
if [ -z "$KELIVER_VERSION_GIVEN" ]; then
  KELIVER_VERSION="$(python3 -c "import json,sys
try:
    d = json.load(open(sys.argv[1], encoding='utf-8'))
except Exception as e:
    print('ERROR keliver.portal.json cannot be read or parsed (%s: %s). Fix it, or set KELIVER_VERSION.' % (type(e).__name__, e)); sys.exit(3)
v = d.get('appRuntime', {}).get('keliverVersion') if isinstance(d, dict) and isinstance(d.get('appRuntime'), dict) else None
if not isinstance(v, str) or not v.strip():
    print('ERROR keliver.portal.json names no appRuntime.keliverVersion, which picks the guest\'s Keliver libraries and toolchain. Add it (as keliver-init writes it), or set KELIVER_VERSION.'); sys.exit(3)
print(v.strip())" "$APP/keliver.portal.json")" || { echo "error: ${KELIVER_VERSION#ERROR }" >&2; exit 1; }
fi
[[ "$KELIVER_VERSION" =~ ^[0-9]+\.[0-9]+\.[0-9]+([-.][A-Za-z0-9.]+)?$ ]] \
  || { echo "error: the Keliver version '$KELIVER_VERSION' is not a version" >&2; exit 1; }

# The guest's timing file, from the templates (beside this script in the
# repository, one level up in the tools bundle).
SELF="${BASH_SOURCE[0]}"
while [ -L "$SELF" ]; do
  link="$(readlink "$SELF")"; case "$link" in /*) SELF="$link" ;; *) SELF="$(dirname "$SELF")/$link" ;; esac
done
HERE="$(cd "$(dirname "$SELF")" && pwd -P)"

# NF2: Keliver 0.5.0 and later build on Keliver's Zipline fork (QuickJS 2026): its group and plugin
# id, and the guest links Kotlin's Long as a JavaScript BigInt (-Xes-long-as-bigint), which only
# the fork's engine runs. Earlier versions keep upstream Zipline (keliver-runtime-line.sh).
[ -f "$HERE/keliver-runtime-line.sh" ] || { echo "error: keliver-runtime-line.sh is missing beside this script ($HERE)" >&2; exit 1; }
# shellcheck source=keliver-runtime-line.sh
. "$HERE/keliver-runtime-line.sh"
keliver_zipline_line "$KELIVER_VERSION" || { echo "error: $KELIVER_LINE_ERROR" >&2; exit 1; }
[ -n "$ZIPLINE_VERSION_GIVEN" ] || ZIPLINE_VERSION="$TOOLCHAIN_ZIPLINE"
# MS4-32 (owner D1, 2026-12-12): the 0.5 line is the generated root and generated-only. Its device/Main.kt
# binds the root's protocol (every generated group), where the 0.4 line binds the legacy material protocol.
if keliver_version_at_least "$KELIVER_LINE" 0.5; then
  IS05=1
  FACTORY_IMPORT="dev.keliver.compose.root.protocol.guest.KeliverComposeProtocolWidgetSystemFactory"
  FACTORY="KeliverComposeProtocolWidgetSystemFactory"
  ROOT_DEP="implementation 'dev.keliver:keliver-compose-root-protocol-guest:${KELIVER_VERSION}'"
  ROOT_DEP_NOTE="the generated root's protocol: every generated group (core, values, icons-core, coil, ...)"
  # What device/Main.kt says about the host's services: their names are published constants from 0.5.0, and
  # the 0.5 line's guest already depends on keliver-http (keliver-storage it adds itself).
  HTTP_NOTE='  // HTTP: this build already depends on dev.keliver:keliver-http. A presenter takes
  // dev.keliver.http.HostHttpProvider: zipline.take<HostHttpProvider>(HOST_HTTP_SERVICE). A production
  // host binds it only when it was given an API base URL (--api-base-url); the development host never
  // calls a real API (it replays recorded fixtures through the relay).
  // Key-value storage: add dev.keliver:keliver-storage, then zipline.take<HostStorage>(HOST_STORAGE_SERVICE).'
  ROUTE_NOTE=" A screen
   * opened without a route gets an empty one."
  # MS4-32 / C8: an app WITH app components (key 100) speaks its OWN root's protocol, a superset of Keliver's at
  # Keliver's tags (design 27): the guest binds <Root>ProtocolWidgetSystemFactory from the app's root-protocol-guest
  # module, not the library root's, or its key-100 widgets would not encode. The detection is the one the host
  # scaffolders and the publish target call.
  [ -f "$HERE/keliver-app-components.py" ] || { echo "error: keliver-app-components.py is missing beside this script ($HERE)" >&2; exit 1; }
  AC_RC=0; python3 "$HERE/keliver-app-components.py" detect "$APP" || AC_RC=$?
  [ "$AC_RC" -le 1 ] || { echo "error: keliver-app-components.py could not tell whether this app has app components (exit $AC_RC); fix that first." >&2; exit 1; }
  if [ "$AC_RC" = 0 ]; then
    AC_JSON="$(python3 "$HERE/keliver-app-components.py" guest "$APP")" \
      || { echo "error: ${AC_JSON#ERROR }" >&2; exit 1; }
    FACTORY_IMPORT="$(printf '%s' "$AC_JSON" | python3 -c 'import json,sys; print(json.load(sys.stdin)["factoryImport"])')"
    FACTORY="$(printf '%s' "$AC_JSON" | python3 -c 'import json,sys; print(json.load(sys.stdin)["factoryName"])')"
    AC_PROJECT="$(printf '%s' "$AC_JSON" | python3 -c 'import json,sys; print(json.load(sys.stdin)["guestProject"])')"
    ROOT_DEP="implementation project('${AC_PROJECT}')"
    ROOT_DEP_NOTE="the app root's protocol (this app has app components): Keliver's groups at Keliver's tags, and the app's group"
  fi
else
  IS05=0
  FACTORY_IMPORT="dev.keliver.material.protocol.guest.KeliverMaterialProtocolWidgetSystemFactory"
  FACTORY="KeliverMaterialProtocolWidgetSystemFactory"
  ROOT_DEP="implementation 'dev.keliver:keliver-material-protocol-guest-web:${KELIVER_VERSION}'"
  ROOT_DEP_NOTE=""
  HTTP_NOTE='  // If your presenter needs HTTP, the host binds a HostHttpProvider under
  // "HostHttp": zipline.take<HostHttpProvider>("HostHttp").'
  ROUTE_NOTE=""
fi
GUEST_TIMING=""
for t in "$HERE/templates/guest/KeliverTiming.kt" "$HERE/../templates/guest/KeliverTiming.kt"; do
  [ -f "$t" ] && { GUEST_TIMING="$t"; break; }
done
[ -n "$GUEST_TIMING" ] || { echo "error: templates/guest/KeliverTiming.kt is missing (looked beside $HERE and one level up)" >&2; exit 1; }

# ---------------------------------------------------------------------------
# Resolve + validate EVERYTHING before writing. Python because per-file parsing
# with `grep -m1` across several files silently produced filename-prefixed
# garbage (and paired an arbitrary screen with an arbitrary presenter).
# ---------------------------------------------------------------------------
PLAN="$(python3 - "$APP" "$SCREEN" "$PRESENTER" "$KELIVER_VERSION" "$ZIPLINE_VERSION" "$ZIPLINE_PLUGIN_ID" "$WANT_ROOT" "$IS05" <<'PY'
import os, re, sys, json, glob

app, want_screen, want_presenter, kv, zv, zid, want_root, is05 = sys.argv[1:9]

def fail(msg):
    print("ERROR " + msg)
    raise SystemExit(3)

def package_of(path, text):
    m = re.search(r'^\s*package\s+([A-Za-z_][A-Za-z0-9_.]*)\s*$', text, re.M)
    if not m:
        fail(f"{os.path.relpath(path, app)} has no package declaration")
    return m.group(1)

def decls(pattern, files):
    """[(name, package, relpath)] for every top-level `fun <Name><Suffix>(`."""
    out = []
    for f in sorted(files):
        text = open(f, encoding='utf-8').read()
        pkg = package_of(f, text)
        for m in re.finditer(pattern, text, re.M):
            out.append((m.group(1), pkg, os.path.relpath(f, app)))
    return out

screen_files = glob.glob(os.path.join(app, 'src/jsMain/kotlin/screens/*.kt'))
logic_files  = glob.glob(os.path.join(app, 'src/jsMain/kotlin/logic/*.kt'))
if not screen_files:
    fail("no screen sources under src/jsMain/kotlin/screens/")

def code_only(text):
    """The text without comments and with string literals emptied, newlines kept."""
    def blank(m):
        s = m.group(0)
        return (' ' if s.startswith('/') else '0') + '\n' * s.count('\n')
    token = r'\x22\x22\x22.*?\x22\x22\x22|\x22(?:\\.|[^\x22\\\n])*\x22|\x27(?:\\u[0-9a-fA-F]{4}|\\.|[^\x27\\\n])\x27|//[^\n]*|/\*.*?\*/'
    return re.sub(token, blank, text, flags=re.S)

def after_type_arguments(code, i):
    """The index after the type arguments that open at code[i] (mapOf<A, B>()), or i: then it is a less-than."""
    if i == 0 or not (code[i - 1].isalnum() or code[i - 1] == '_'):
        return i
    depth, j = 0, i
    while j < len(code):
        if code.startswith('->', j):
            j += 2
            continue
        c = code[j]
        if c == '<':
            depth += 1
        elif c == '>':
            depth -= 1
            if depth == 0:
                return j + 1 if re.match(r'\s*(?:[(){.,?]|::|\Z)', code[j + 1:]) else i
        elif not (c.isalnum() or c.isspace() or c in '_.,?*()'):
            return i
        j += 1
    return i

def no_required_parameter(code, start):
    """True when every parameter of the list that opens just before start has a default."""
    depth, angle, has_default, has_text, i = 0, 0, False, False, start
    while i < len(code):
        c = code[i]
        if code.startswith('->', i):
            i += 2
            continue
        if c in '([{':
            depth += 1
        elif c in ')]}':
            if depth == 0:
                return has_default or not has_text
            depth -= 1
        elif c == '<' and has_default:
            end = after_type_arguments(code, i)
            if end > i:
                i = end
                continue
        elif c == '<':
            angle += 1
        elif c == '>' and not has_default:
            angle -= 1
        elif c == '=' and depth == 0 and angle == 0:
            has_default = True
        elif c == ',' and depth == 0 and angle == 0:
            if not has_default:
                return False
            has_default, has_text = False, False
            i += 1
            continue
        if not c.isspace():
            has_text = True
        i += 1
    return False

def composable_roots(files):
    """Every top level @Composable <Name>Root: (name, package, relpath, why Main.kt cannot call it bare, or empty)."""
    annotation = r'@[\w.:]+(?:\([^()]*\))?'
    out = []
    for f in sorted(files):
        text = open(f, encoding='utf-8').read()
        code = code_only(text)
        for m in re.finditer(r'\bfun\s+([A-Z][A-Za-z0-9]*Root)\s*\(', code):
            before = code[:m.start()]
            if before.count('{') != before.count('}'):
                continue  # a member or a local function
            # the annotations and modifiers of this declaration
            head = re.search(r'(?:(?:' + annotation + r'|public|internal|private|protected|suspend|inline|actual|expect)\s+)*\Z', before).group(0)
            if not re.search(r'@(?:androidx\.compose\.runtime\.)?Composable\b', head):
                continue
            words = set(re.sub(annotation, ' ', head).split())
            why = next(("it is " + w for w in ('private', 'protected', 'suspend', 'expect') if w in words), '')
            if not why and not no_required_parameter(code, m.end()):
                why = "it has a parameter without a default"
            out.append((m.group(1), package_of(f, text), os.path.relpath(f, app), why))
    return out

screens = decls(r'^\s*fun\s+([A-Z][A-Za-z0-9]*Screen)\s*\(', screen_files)
if not screens:
    fail("no 'fun <Name>Screen(' found in src/jsMain/kotlin/screens/")

def pick(kind, found, wanted, flag):
    names = [n for n, _, _ in found]
    if wanted:
        hits = [t for t in found if t[0] == wanted]
        if not hits:
            fail(f"{kind} '{wanted}' not found. Available: {', '.join(sorted(set(names)))}")
        if len(hits) > 1:
            where = ', '.join(t[2] for t in hits)
            fail(f"{kind} '{wanted}' is declared more than once ({where}); names must be unique")
        return hits[0]
    if len(found) > 1:
        listing = ', '.join(f"{n} ({p})" for n, _, p in found)
        fail(f"multiple {kind}s found — pass {flag} to choose one. Available: {listing}")
    return found[0]

# The Roots Main.kt can call: {name: (package, relpath)}. One that cannot be called gets a line saying why.
logic_packages = sorted({p[: -len('.screens')] + '.logic' for _, p, _ in screens if p.endswith('.screens')})
# Roots are the 0.5 line only: a 0.4 app gets what it got before, whatever its logic/ holds.
if want_root and is05 != '1':
    fail(f"--root needs Keliver 0.5.0 or later, and this app is on {kv}; pass --screen and --presenter instead")
found_roots = composable_roots(logic_files) if is05 == '1' else []
roots, skipped = {}, {}
for name, pkg, path, why in found_roots:
    if not why and pkg in logic_packages:
        roots.setdefault(name, (pkg, path))
for name, pkg, path, why in found_roots:
    if name not in roots and logic_packages:
        skipped[name] = why or f"its package '{pkg}' is not '{' or '.join(logic_packages)}'"
        print(f"note: {name}() ({path}) is not used: {skipped[name]}.", file=sys.stderr)

def listed(names):
    return ', '.join(f"{n}() ({roots[n][1]})" for n in sorted(names))

def root_name(screen):
    return screen[: -len('Screen')] + 'Root'

def root_of(screen, pkg):
    """The <Name>Root of the screen, in the logic package beside it, or the empty string."""
    name = root_name(screen)
    return name if name in roots and roots[name][0] == re.sub(r'\.screens$', '.logic', pkg) else ''

root_fn, taken = '', ''
# The start the app itself declares, when it cannot be called: HomeRoot, or the Root of the one screen. No helper Root replaces it.
held = next((n for n in ['HomeRoot'] + [root_name(t[0]) for t in screens if len(screens) == 1] if n in skipped), '')
screen_name, screen_pkg, screen_file = '', '', ''
if want_root:
    if want_screen:
        fail("pass --root or --screen, not both: --root names the function device/Main.kt calls")
    if want_root not in roots:
        fail(f"Root '{want_root}' not found. Available: {', '.join(sorted(roots)) or 'none'}")
    root_fn = want_root
elif not want_screen and not want_presenter and roots and not held:
    if len(roots) == 1:
        root_fn = next(iter(roots))
        taken = "taken as the one Root of the app; pass --screen for a screen instead"
    else:
        root_fn = root_of(screens[0][0], screens[0][1]) if len(screens) == 1 else ''
        if not root_fn:
            fail(f"multiple Roots found, pass --root to choose one (or --screen). Available: {listed(roots)}")
        taken = "taken as the Root named after the one screen; pass --root for another"

if root_fn:
    named = [t for t in screens if root_of(t[0], t[1]) == root_fn]
    if len(named) == 1:
        screen_name, screen_pkg, screen_file = named[0]
else:
    screen_name, screen_pkg, screen_file = pick("screen", screens, want_screen, "--screen")
    root_fn = root_of(screen_name, screen_pkg)
    if not root_fn and roots:
        own = root_name(screen_name)
        missing = f"{own}() is skipped ({skipped[own]})" if own in skipped else f"there is no {own}()"
        if want_screen or want_presenter:
            flag = '--screen ' + want_screen if want_screen else '--presenter ' + want_presenter
            why = f"{flag} was passed and {missing}"
        else:
            why = f"{held}() is skipped ({skipped[held]}), so no other Root takes its place"
        print(f"note: not used: {listed(roots)}. {why}; --root chooses a Root.", file=sys.stderr)

presenters = decls(r'^\s*fun\s+([A-Z][A-Za-z0-9]*Presenter)\s*\(', logic_files)
# With a Root, Main.kt names no presenter; a --presenter that does not exist is still refused.
presenter_name, presenter_pkg, presenter_file = '', '', ''
if not root_fn:
    if not presenters:
        fail("no 'fun <Name>Presenter(' found in src/jsMain/kotlin/logic/")
    presenter_name, presenter_pkg, presenter_file = pick("presenter", presenters, want_presenter, "--presenter")
elif want_presenter:
    pick("presenter", presenters, want_presenter, "--presenter")

# The screen package is the app package + '.screens'; derive the root from it
# (or from the logic package of the Root, checked against it above) rather than from
# an arbitrary file, and require the conventional layout.
if root_fn:
    root_pkg = roots[root_fn][0][: -len('.logic')]
else:
    if not screen_pkg.endswith('.screens'):
        fail(f"screen package '{screen_pkg}' does not end in '.screens' (unsupported layout)")
    root_pkg = screen_pkg[: -len('.screens')]

# The presenter must be reachable; warn loudly if it lives elsewhere.
if not root_fn and presenter_pkg != root_pkg + '.logic':
    fail(f"presenter package '{presenter_pkg}' is not '{root_pkg}.logic' (unsupported layout)")

# ---- validate every planned build-file edit is applicable ------------------
settings = open(os.path.join(app, 'settings.gradle'), encoding='utf-8').read()
build    = open(os.path.join(app, 'build.gradle'), encoding='utf-8').read()

# NF2: one Zipline. The other line's group in the app's build would put both on one classpath,
# which Gradle refuses (the fork declares the capabilities of upstream Zipline).
# A plugin id or a coordinate group in quotes, not a class name such as
# app.cash.zipline.gradle.ZiplineCompileTask (the signing block). No apostrophe in this heredoc:
# bash 3.2 misreads one inside a command substitution.
def names(text, ident):
    return re.search(r"[\x22\x27]" + re.escape(ident) + r"[\x22\x27:]", text) is not None

other = 'app.cash.zipline' if zid == 'dev.keliver.zipline' else 'dev.keliver.zipline'
for fname, text in (('settings.gradle', settings), ('build.gradle', build)):
    if names(text, other):
        fail(f"{fname} names {other}, but Keliver {kv} builds on {zid} "
             "(the Keliver Zipline fork from 0.5.0, upstream Zipline before): replace it, same artifact names, then run this again")

if not names(settings, zid):
    if not re.search(r"\n(\s*)id 'org\.jetbrains\.compose' version '[^']+'", settings):
        fail("settings.gradle has no `id 'org.jetbrains.compose' version '...'` line to anchor the zipline plugin version")

if not names(build, zid):
    if not re.search(r"\nplugins \{.*?\n\}", build, re.S):
        fail("build.gradle has no `plugins { ... }` block")

def masked(text):
    """The same text with comments as spaces and strings as zeros: same length, same lines."""
    token = r'\x22\x22\x22.*?\x22\x22\x22|\x27\x27\x27.*?\x27\x27\x27|\x22(?:\\.|[^\x22\\\n])*\x22|\x27(?:\\.|[^\x27\\\n])*\x27|//[^\n]*|/\*.*?\*/'
    def blank(m):
        return re.sub(r'[^\n]', ' ' if m.group(0).startswith('/') else '0', m.group(0))
    return re.sub(token, blank, text, flags=re.S)

def js_block(code):
    """Where binaries.executable() can go: the one js block, holding browser() and maybe nodejs() and no more."""
    opens = list(re.finditer(r'(?m)^([ \t]*)js[ \t]*\{', code))
    if len(opens) != 1:
        return None
    start, depth, i = opens[0].end(), 1, opens[0].end()
    while i < len(code):
        depth += {'{': 1, '}': -1}.get(code[i], 0)
        if depth == 0:
            break
        i += 1
    if depth:
        return None
    body = code[start:i]
    call = r'\b(browser|nodejs)\(\)'
    calls = re.findall(call, body)
    if re.sub(call + r'|[\s;]', '', body) or calls.count('browser') != 1 or calls.count('nodejs') > 1:
        return None
    return {'open': start, 'close': i, 'indent': opens[0].group(1)}

code = masked(build)
js = None
if 'binaries.executable' not in code:
    js = js_block(code)
    if js is None:
        fail("build.gradle has no js block that can be edited (unsupported build-file structure): it needs one "
             "js { } starting its own line, holding browser() and optionally nodejs() and nothing else. "
             "Or add binaries.executable() to it yourself and run this again")
if 'keliver-treehouse-guest' not in build:
    if not re.search(r"\n\s*implementation 'org\.jetbrains\.compose\.runtime:runtime:[^']+'\n", build):
        fail("build.gradle has no compose runtime dependency line to anchor the guest deps")

print(json.dumps({
    "root_pkg": root_pkg,
    "screen": screen_name, "screen_file": screen_file,
    "presenter": presenter_name, "presenter_file": presenter_file,
    "root": root_fn, "root_file": roots[root_fn][1] if root_fn else "",
    "taken": taken,
    "js": js,
}))
PY
)" || { echo "$PLAN" | sed 's/^ERROR /error: /' >&2; exit 3; }

case "$PLAN" in
  ERROR*) echo "$PLAN" | sed 's/^ERROR /error: /' >&2; exit 3 ;;
esac

PKG=$(printf '%s' "$PLAN" | python3 -c 'import json,sys; print(json.load(sys.stdin)["root_pkg"])')
SCREEN=$(printf '%s' "$PLAN" | python3 -c 'import json,sys; print(json.load(sys.stdin)["screen"])')
PRESENTER=$(printf '%s' "$PLAN" | python3 -c 'import json,sys; print(json.load(sys.stdin)["presenter"])')
SCREEN_FILE=$(printf '%s' "$PLAN" | python3 -c 'import json,sys; print(json.load(sys.stdin)["screen_file"])')
PRESENTER_FILE=$(printf '%s' "$PLAN" | python3 -c 'import json,sys; print(json.load(sys.stdin)["presenter_file"])')

ROOT_FN=$(printf '%s' "$PLAN" | python3 -c 'import json,sys; print(json.load(sys.stdin)["root"])')
ROOT_FILE=$(printf '%s' "$PLAN" | python3 -c 'import json,sys; print(json.load(sys.stdin)["root_file"])')
TAKEN=$(printf '%s' "$PLAN" | python3 -c 'import json,sys; print(json.load(sys.stdin)["taken"])')

echo "==> package:   $PKG"
[ -z "$SCREEN" ] || echo "    screen:    $SCREEN   ($SCREEN_FILE)"
if [ -n "$ROOT_FN" ]; then
  echo "    start:     ${ROOT_FN}()   ($ROOT_FILE)"
  [ -z "$TAKEN" ] || echo "               $TAKEN"
  [ -z "$PRESENTER_GIVEN" ] || echo "note: --presenter is not used: Main.kt calls ${ROOT_FN}(), which builds its own." >&2
  START_IMPORTS="import ${PKG}.logic.${ROOT_FN}"
  START_CALL="${ROOT_FN}()"
  STARTS="${ROOT_FN}()"
else
  echo "    presenter: $PRESENTER   ($PRESENTER_FILE)"
  START_IMPORTS="import ${PKG}.logic.${PRESENTER}
import ${PKG}.screens.${SCREEN}"
  START_CALL="${SCREEN}(${PRESENTER}())"
  STARTS="${SCREEN} + ${PRESENTER}"
fi

# ---- apply: build files first (validated above), then the entry point ------
python3 - "$APP" "$KELIVER_VERSION" "$ZIPLINE_VERSION" "$ZIPLINE_GROUP" "$ZIPLINE_PLUGIN_ID" "$KELIVER_ZIPLINE_FORK" "$IS05" "$ROOT_DEP" "$ROOT_DEP_NOTE" "$PLAN" <<'PY'
import json, re, sys, os
app, kv, zv, zg, zid, fork, is05, root_dep, root_dep_note = sys.argv[1:10]
js = json.loads(sys.argv[10])['js']
fork = fork == 'true'
is05 = is05 == '1'

def names(text, ident):
    return re.search(r"[\x22\x27]" + re.escape(ident) + r"[\x22\x27:]", text) is not None

sp =os.path.join(app, 'settings.gradle'); s = open(sp, encoding='utf-8').read()
if not names(s, zid):
    s = re.sub(r"(\n(\s*)id 'org\.jetbrains\.compose' version '[^']+')",
               r"\1\n\2id '" + zid + "' version '" + zv + "'", s, count=1)
    open(sp, 'w', encoding='utf-8').write(s)
else:
    # review-340: an existing plugin line is left alone, but one pinned to another version than the libraries get is said.
    pinned = re.search(re.escape(zid) + r"[\x22\x27]?\s+version\s+[\x22\x27]([^\x22\x27]+)[\x22\x27]", s)
    if pinned and pinned.group(1) != zv:
        print(f"warning: settings.gradle pins {zid} at {pinned.group(1)}, and the libraries this adds build on {zv}: the two must match (the scaffolder leaves your plugin line as it is; update it).", file=sys.stderr)

bp = os.path.join(app, 'build.gradle'); b = open(bp, encoding='utf-8').read()
# NF2, Keliver's Zipline fork only: Kotlin's Long as a JavaScript BigInt, which QuickJS 2021 cannot run.
bigint = ("// Long as a JavaScript BigInt: only Keliver's Zipline fork (QuickJS 2026) runs it\n",
          "compilerOptions.freeCompilerArgs.add('-Xes-long-as-bigint')\n") if fork else None
# The js block first: its offsets are those of the file as it was read. Its own lines stay.
if js:
    start, end, indent = js['open'], js['close'], js['indent']
    added = ''.join(indent + '  ' + line for line in
                    ("// required for the Zipline bundle + serveDevelopmentZipline\n", "binaries.executable()\n") + (bigint or ()))
    body = b[start:end]
    if '\n' not in body:
        b = b[:start] + '\n' + indent + '  ' + body.strip() + '\n' + added + indent + b[end:]
    else:
        last = b.rfind('\n', 0, end) + 1
        if b[last:end].strip() == '':
            b = b[:last] + added + b[last:]
        else:
            b = b[:end].rstrip(' \t') + '\n' + added + indent + b[end:]
if not names(b, zid):
    # anchor on the block's closing brace, not on any particular plugin id
    m = re.search(r"\nplugins \{.*?\n\}", b, re.S)
    block = m.group(0)
    b = b.replace(block, block[:-1] + "  id '" + zid + "'\n}", 1)
if js is None and bigint and '-Xes-long-as-bigint' not in b:
    b = re.sub(r"(\n(\s*)binaries\.executable\(\)[^\n]*\n)", lambda m: m.group(1) + ''.join(m.group(2) + line for line in bigint), b, count=1)
if 'keliver-treehouse-guest' not in b:
    dep = ("        // device path: render this app's screens on the generic keliver host\n"
           f"        api 'dev.keliver:keliver-treehouse-guest:{kv}'\n"
           f"        api 'dev.keliver:keliver-treehouse-guest-compose:{kv}'\n"
           + (f"        // {root_dep_note}\n" if root_dep_note else "")
           + f"        {root_dep}\n"
           + (f"        implementation 'dev.keliver:keliver-http:{kv}'\n" if is05 else "") +
           f"        implementation '{zg}:zipline:{zv}'\n")
    b = re.sub(r"(\n\s*implementation 'org\.jetbrains\.compose\.runtime:runtime:[^']+'\n)",
               r"\1" + dep, b, count=1)
open(bp, 'w', encoding='utf-8').write(b)
PY
echo "    settings.gradle / build.gradle updated"

mkdir -p "$APP/src/jsMain/kotlin/device"
cat > "$APP/src/jsMain/kotlin/device/Main.kt" <<EOF
package ${PKG}.device

import androidx.compose.runtime.Composable
import app.cash.zipline.Zipline
import app.cash.zipline.ZiplineService
import ${FACTORY_IMPORT}
import dev.keliver.treehouse.AppService
import dev.keliver.treehouse.StandardAppLifecycle
import dev.keliver.treehouse.TreehouseUi
import dev.keliver.treehouse.ZiplineTreehouseUi
import dev.keliver.treehouse.asZiplineTreehouseUi
import dev.keliver.hostkit.KeliverScreenHost
${START_IMPORTS}

/**
 * The service the generic keliver device host take()s.
 *
 * Declared here BY SHAPE on purpose: Zipline binds services by name and
 * signature, so this app does not need the host's own module on its
 * classpath — which matters, because that module is not published.
 */
interface PortalPresenter : AppService, ZiplineService {
  fun launch(): ZiplineTreehouseUi

  /**
   * A screen for a route (host kit): the app opens a Keliver screen with a
   * route such as "orders/42?tab=items", its query already cut to the keys the
   * app allows. Each path segment, key and value is form-encoded (UTF-8; "+"
   * is a space). Hosts from before it call launch() only.${ROUTE_NOTE}
   */
  fun launchRoute(route: String, screen: KeliverScreenHost): ZiplineTreehouseUi
}

/**
 * One screen for every route as scaffolded: branch on route.substringBefore('?')
 * to show others, and call screen?.closeScreen() to close this one.
 */
private class AppUi(val route: String = "", private val screen: KeliverScreenHost? = null) : TreehouseUi {
  @Composable
  override fun Show() {
    ${START_CALL}
  }

  override fun close() {
    screen?.close() // the host's handle for this screen, released with it
  }
}

private class AppPresenter(json: kotlinx.serialization.json.Json) : PortalPresenter {
  override val appLifecycle = StandardAppLifecycle(
    protocolWidgetSystemFactory = ${FACTORY},
    json = json,
    widgetVersion = 1U,
  )
  override fun launch(): ZiplineTreehouseUi = AppUi().asZiplineTreehouseUi(appLifecycle)
  override fun launchRoute(route: String, screen: KeliverScreenHost): ZiplineTreehouseUi =
    AppUi(route, screen).asZiplineTreehouseUi(appLifecycle)
}

fun main() {
  val zipline = Zipline.get()
${HTTP_NOTE}
  zipline.bind<PortalPresenter>("PortalPresenter", AppPresenter(zipline.json))
}
EOF
echo "    src/jsMain/kotlin/device/Main.kt"

# The type launchRoute takes, in the one package every host declares it in too: Zipline
# matches a function by its signature, parameter types' packages included.
cat > "$APP/src/jsMain/kotlin/device/KeliverScreenHost.kt" <<'HOSTKIT'
// A fixed package, the same in every host and every guest: Zipline identifies a function by
// its signature, its parameter types' packages included, so launchRoute(String,
// KeliverScreenHost) reaches a guest only when both declare this type here.
package dev.keliver.hostkit

import app.cash.zipline.ZiplineService

/** What a screen may ask of the host that shows it (host kit). */
interface KeliverScreenHost : ZiplineService {
  /** Close this screen: the app's onClose for it (by default the host closes it as it was shown). */
  fun closeScreen()
}
HOSTKIT
echo "    src/jsMain/kotlin/device/KeliverScreenHost.kt"

sed "s/@@PACKAGE@@/${PKG}/g" "$GUEST_TIMING" > "$APP/src/jsMain/kotlin/device/KeliverTiming.kt"
echo "    src/jsMain/kotlin/device/KeliverTiming.kt"

cat <<EOF

scaffolded the device target for ${PKG} (${STARTS}).

next:
  1. ./gradlew serveDevelopmentZipline --continuous   # serves your bundle on :8080, rebuilds after each change
  2. install the device host (see docs/DEVICE_HOST.md), then:
       adb shell am start -n dev.keliver.portaldevice/dev.keliver.portaldevice.host.MainActivity
  3. after each Kotlin change: wait for BUILD SUCCESSFUL, then force-stop and restart the host.
EOF
if [ -n "$ROOT_FN" ]; then
  cat <<EOF

device/Main.kt calls ${ROOT_FN}(): build the app there (navigation, a menu, a
presenter's arguments). Host services are taken from Zipline by name, in main().
EOF
else
  cat <<EOF

If ${PRESENTER}() takes arguments (a repository, host services), edit
device/Main.kt to construct them — take host services from Zipline by name.
EOF
fi
