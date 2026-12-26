#!/usr/bin/env bash
#
# keliver new-publish-target — let the portal publish SIGNED bundles of this app.
#
#   keliver-new-publish-target.sh [--development]
#
# Run from the APP repo root (the directory holding keliver.portal.json), after
# keliver-new-device-target.sh: publishing compiles the same Zipline bundle the
# device path serves, from src/jsMain/kotlin/device/Main.kt.
#
# The portal's POST /publish runs `publishTask` from keliver.portal.json and
# keeps `publishOutput` as the next bundle version — but only if its manifest is
# signed with this app's key, because production hosts refuse anything else.
# The relay does not sign; the Zipline compile task does. A keliver-init app has
# neither the two settings (the defaults name Keliver's own repository) nor any
# signing, so this writes:
#
#   1. keliver.portal.json: "publishTask": ":compileProductionExecutableKotlinJsZipline"
#                           "publishOutput": "build/zipline/Production"
#      (--development: the Development pair instead, unminified, for debugging)
#      and, when it writes them, "appName": rootProject.name, unless it is set: the
#      name every bundle is signed for and a 0.5 host checks (keliver.app)
#   2. build.gradle: a signing block appended at the END. It signs the
#      compiled manifest with keys/ed25519.priv of the store
#      keliver-store-path.sh resolves for this app, in the Gradle process, after
#      the compile task (never through Zipline's signingKeys, which put the key
#      on a command line, in --info logs and in .gradle/: U31). The private key
#      is read only by that build step, never by this script.
#
# UPGRADING an app wired by an earlier tools release: run this again. A signing
# block that is exactly one an earlier release wrote (templates/publish/legacy/:
# 0.3.6, 0.3.7, 0.3.8, 0.3.18) is replaced in place by the current one, and nothing else in
# the app is touched (keliver.portal.json included). An edited block, or any
# other signingKeys configuration, is refused with nothing written. 0.3.7's
# block already signed safely; 0.3.6's did not (U31). After upgrading a 0.3.6
# block, delete
# <app>/.gradle/<gradle-version>/executionHistory/ (the old block left the key
# there) but NOT <app>/.gradle/keliver-store-path, which binds the app to its
# store; and treat the key as exposed if other local users or CI logs could have
# read it.
#
# PRODUCTION BY DEFAULT. A Production bundle is about half the size of a
# Development one (2.4 MB against 4.3 MB in the 2026-10 adoption proof) and
# faster to evaluate; that proof ran Production bundles on Android and iOS
# devices. Tools 0.3.9 and earlier wrote the Development pair. An app that
# already has either known pair keeps it, so rerunning this to upgrade a signing
# block changes no bundle; to switch, edit keliver.portal.json (the relay reads
# it at every publish).
#
# ALL-OR-NOTHING: everything is validated and staged before anything is written.
# A rejected input leaves the app byte-identical.
set -euo pipefail

VARIANT=""

SELF="${BASH_SOURCE[0]}"
while [ -L "$SELF" ]; do
  link="$(readlink "$SELF")"; case "$link" in /*) SELF="$link" ;; *) SELF="$(dirname "$SELF")/$link" ;; esac
done
HERE="$(cd "$(dirname "$SELF")" && pwd -P)"

while [ $# -gt 0 ]; do
  case "$1" in
    -h|--help) sed -n '2,51p' "$SELF"; exit 0 ;;
    --development) VARIANT=development ;;
    *)         echo "unknown option: $1" >&2; exit 2 ;;
  esac
  shift
done

fail() { echo "keliver-new-publish-target: $*" >&2; echo "Nothing was written." >&2; exit 1; }

if [ "$VARIANT" = development ]; then
  PUBLISH_TASK=":compileDevelopmentExecutableKotlinJsZipline"; PUBLISH_OUTPUT="build/zipline/Development"
else
  PUBLISH_TASK=":compileProductionExecutableKotlinJsZipline"; PUBLISH_OUTPUT="build/zipline/Production"
fi

APP="$(pwd -P)"
[ -f "$APP/keliver.portal.json" ] || fail "no keliver.portal.json here — run from the app root."
[ -f "$APP/build.gradle" ] || fail "no build.gradle here (a Groovy build.gradle, as keliver-init writes, is required)."

# Beside this script in the repository (scripts/templates), one level up in the
# tools bundle (templates/).
BLOCK=""
for t in "$HERE/templates/publish/signing.gradle" "$HERE/../templates/publish/signing.gradle"; do
  [ -f "$t" ] && { BLOCK="$t"; break; }
done
[ -n "$BLOCK" ] || fail "the publish template is missing (looked in $HERE/templates and $HERE/../templates)."

STAGE="$(mktemp -d "$APP/.keliver-publish-target.XXXXXX")" || fail "could not create a staging directory in $APP."
trap 'rm -rf "$STAGE"' EXIT

# Validate and stage in one parse. Prints "ok <what changed>" or "ERROR <why>".
# (Written to a file first: bash 3.2 misparses a heredoc inside $(...).)
cat > "$STAGE/plan.py" <<'PY'
import json, os, re, shutil, sys
app, block_path, stage, task, output, legacy_dir, explicit = sys.argv[1:8]
# The app's name when keliver.portal.json sets no appName yet: rootProject.name, read as
# keliver_app_name (keliver-runtime-line.sh) reads it, so a host scaffolded earlier carries the same.
project = ''
for name in ('settings.gradle', 'settings.gradle.kts'):
    path = os.path.join(app, name)
    m = re.search(r"""(?m)^[ \t]*rootProject\.name[ \t]*=[ \t]*['"]([^'"]*)['"]""",
                  open(path, encoding='utf-8').read()) if os.path.isfile(path) else None
    if m and m.group(1):
        project = m.group(1)
        break
KNOWN = {
    (':compileProductionExecutableKotlinJsZipline', 'build/zipline/Production'),
    (':compileDevelopmentExecutableKotlinJsZipline', 'build/zipline/Development'),
}

def fail(msg):
    print("ERROR " + msg); sys.exit(0)

def strip_comments(src):
    # Groovy comments out, string literals kept: a '**/*.js' or a URL in a
    # string must not open a comment that hides real code.
    out, i, n = [], 0, len(src)
    while i < n:
        if src.startswith('//', i):
            j = src.find('\n', i); i = n if j < 0 else j
        elif src.startswith('/*', i):
            j = src.find('*/', i + 2); i = n if j < 0 else j + 2
        elif src[i] in '\'"':
            q = src[i:i + 3] if src[i:i + 3] in ("'''", '"""') else src[i]
            j = i + len(q)
            while j < n and not src.startswith(q, j):
                j += 2 if src[j] == '\\' else 1
            out.append(src[i:j + len(q)]); i = j + len(q)
        else:
            out.append(src[i]); i += 1
    return ''.join(out)

build = open(os.path.join(app, 'build.gradle'), encoding='utf-8').read()
code = strip_comments(build)
# Upstream Zipline's plugin (Keliver 0.4.x), or Keliver's Zipline fork's (NF2, from 0.5.0).
if not re.search(r"""id\s*\(?\s*['"](app\.cash|dev\.keliver)\.zipline['"]""", code):
    fail("build.gradle does not apply the Zipline plugin. Run keliver-new-device-target.sh first: "
         "publishing compiles the bundle the device path serves.")
if 'binaries.executable()' not in code:
    fail("build.gradle has no binaries.executable() in its js target. Run keliver-new-device-target.sh first.")
if not os.path.isfile(os.path.join(app, 'src/jsMain/kotlin/device/Main.kt')):
    fail("no src/jsMain/kotlin/device/Main.kt (the bundle's entry point). Run keliver-new-device-target.sh first.")
if not re.search(r'(?m)^kotlin\s*\{', code):
    fail("build.gradle has no top-level `kotlin {` block; the signing block must follow it.")
block = open(block_path, encoding='utf-8').read()
upgraded = None
if block in build:
    fail("build.gradle already has the signing block this script writes: publishing is already wired.")
if 'keliver: PUBLISH SIGNING' in build:
    # A block an earlier tools release wrote: replaced only if it is exactly that text.
    for name in sorted(os.listdir(legacy_dir)) if os.path.isdir(legacy_dir) else []:
        legacy = open(os.path.join(legacy_dir, name), encoding='utf-8').read()
        # Exactly that text, once; or, at the very end, without its final newline.
        if build.count(legacy) == 1:
            upgraded = name
            build = build.replace(legacy, block)
            break
        if build.count(legacy.rstrip('\n')) == 1 and build.rstrip('\n').endswith(legacy.rstrip('\n')):
            upgraded = name
            build = build.rstrip('\n')[:-len(legacy.rstrip('\n'))] + block
            break
    if upgraded is None:
        fail("build.gradle has a keliver signing block that is not one this script wrote (it was edited, "
             "or is newer than these tools). Replace it with templates/publish/signing.gradle by hand.")
    code = strip_comments(build)
if 'signingKeys' in code:
    fail("build.gradle already configures signingKeys. Remove that block first, or keep it and add "
         "publishTask/publishOutput to keliver.portal.json yourself.")

if upgraded:
    # Swap the block only: the app's publish settings stay exactly as they are.
    with open(os.path.join(stage, 'build.gradle'), 'w', encoding='utf-8') as f:
        f.write(build)
    shutil.copymode(os.path.join(app, 'build.gradle'), os.path.join(stage, 'build.gradle'))
    print('upgraded-' + upgraded + ' build.gradle'); sys.exit(0)

try:
    with open(os.path.join(app, 'keliver.portal.json'), encoding='utf-8') as f:
        cfg = json.load(f)
except ValueError as e:
    fail(f"keliver.portal.json is not valid JSON: {e}")
if not isinstance(cfg, dict):
    fail("keliver.portal.json is not a JSON object.")
have = (cfg.get('publishTask'), cfg.get('publishOutput'))
if have in KNOWN and have != (task, output):
    if explicit == 'yes':
        fail(f'keliver.portal.json already publishes {have[0]}. To switch, edit its publishTask and '
             f'publishOutput by hand; this script never changes the bundle an app publishes.')
    task, output = have  # wired by an earlier release: it keeps its bundle
for key, want in (('publishTask', task), ('publishOutput', output)):
    have = cfg.get(key)
    if have is not None and have != want:
        dev = {'publishTask': ':compileDevelopmentExecutableKotlinJsZipline', 'publishOutput': 'build/zipline/Development'}
        hint = (" That is the Development pair's: run with --development to complete it."
                if have == dev[key] and explicit != 'yes'
                and all(cfg.get(k) in (None, v) for k, v in dev.items()) else "")
        fail(f'keliver.portal.json already sets "{key}": "{have}". This writes "{want}"; '
             f"remove yours first if that is what you want.{hint}")

name_ok = re.compile(r'[A-Za-z0-9][A-Za-z0-9._-]{0,63}').fullmatch
if cfg.get('appName') is not None and not (isinstance(cfg['appName'], str) and name_ok(cfg['appName'])):
    fail(f'keliver.portal.json sets "appName": {json.dumps(cfg["appName"])}, which must be letters, digits, ".", "_" and "-" '
         '(a letter or digit first, at most 64).')

changes = []
if cfg.get('publishTask') != task or cfg.get('publishOutput') != output:
    cfg['publishTask'] = task
    cfg['publishOutput'] = output
    if cfg.get('appName') is None and name_ok(project):
        cfg['appName'] = project
    changes.append('keliver.portal.json')
with open(os.path.join(stage, 'appname'), 'w', encoding='utf-8') as f:
    f.write((cfg.get('appName') or '') + '\n')
with open(os.path.join(stage, 'keliver.portal.json'), 'w', encoding='utf-8') as f:
    f.write(json.dumps(cfg, indent=2, ensure_ascii=False) + '\n')

with open(os.path.join(stage, 'build.gradle'), 'w', encoding='utf-8') as f:
    f.write(build if build.endswith('\n') else build + '\n')
    f.write(block)
changes.append('build.gradle')
for name in ('keliver.portal.json', 'build.gradle'):
    shutil.copymode(os.path.join(app, name), os.path.join(stage, name))
print('ok ' + ' '.join(changes))
with open(os.path.join(stage, 'variant'), 'w') as f:
    f.write(task + ' ' + output + '\n')
PY
PLAN="$(python3 "$STAGE/plan.py" "$APP" "$BLOCK" "$STAGE" "$PUBLISH_TASK" "$PUBLISH_OUTPUT" "$(dirname "$BLOCK")/legacy" \
  "$([ -n "$VARIANT" ] && echo yes || echo no)" 2>"$STAGE/plan.err")" \
  || fail "validation failed: $(tail -1 "$STAGE/plan.err" 2>/dev/null || echo 'python3 is required')"
UPGRADED=""
case "$PLAN" in
  ok*) ;;
  upgraded-*) UPGRADED="${PLAN%% *}"; UPGRADED="${UPGRADED#upgraded-}"; PLAN="ok ${PLAN#* }" ;;
  ERROR*) fail "${PLAN#ERROR }" ;;
  *) fail "unexpected validation output: $PLAN" ;;
esac
# The pair actually written or kept (an app wired by an earlier release keeps its own). An
# upgrade swaps the signing block only and never reads them.
if [ -z "$UPGRADED" ]; then
  read -r PUBLISH_TASK PUBLISH_OUTPUT < "$STAGE/variant" || fail "validation wrote no publish settings."
  read -r APP_NAME < "$STAGE/appname" || fail "validation wrote no app name."
fi
say_no_app_name() {
  echo "    note: keliver.portal.json sets no \"appName\", so bundles do not say which app they are for."
  echo "    To say it, add \"appName\" with the name your installed hosts carry (keliver.appName on Android, APP_NAME in"
  echo "    HostConfig.kt), or rootProject.name of settings.gradle if no 0.5 host exists yet (docs/DEVICE_HOST.md, The signed app)."
}

# MS4-32 R1 (design §33.1, KNOWN_BUGS U50): from Keliver 0.5.0 the guest applies dev.keliver.compose-manifest, which
# writes the generated groups' levels (keliver.compose) into the manifest the signing block signs, and an app with
# app components (key 100) names that key itself (requiredKeys). A guest without the plugin carries no field, and
# only a host that renders the legacy schema admits it. The plugin writes NO field for a guest that uses no generated
# group (every legacy guest today), so this adds nothing to such a bundle's manifest. Staged with the rest: all or nothing.
STAGED_EXTRA=""
COMPOSE_KV="$(python3 -c "import json,sys
try:
    d = json.load(open(sys.argv[1], encoding='utf-8'))
    v = d['appRuntime']['keliverVersion']
    print(v.strip() if isinstance(v, str) else '')
except Exception:
    print('')" "$APP/keliver.portal.json" 2>/dev/null || true)"
if [ -n "$COMPOSE_KV" ] && [ -f "$HERE/keliver-runtime-line.sh" ]; then
  # shellcheck source=keliver-runtime-line.sh
  . "$HERE/keliver-runtime-line.sh"
  if keliver_zipline_line "$COMPOSE_KV" 2>/dev/null && [ "$KELIVER_ZIPLINE_FORK" = true ]; then
    cat > "$STAGE/compose.py" <<'PY'
import os, re, shutil, sys
app, stage, kv, zid, here = sys.argv[1:6]
PLUGIN = 'dev.keliver.compose-manifest'
SKIP = {'build', '.gradle', '.git', 'node_modules', '.idea', 'Pods'}

def names(text, ident):
    return re.search(r"[\x22\x27]" + re.escape(ident) + r"[\x22\x27:]", text) is not None

def declares(text, ident):
    # settings.gradle declares the plugin only on an id line: a repository filter (includeGroup('<id>'), the
    # local-maven route's pluginManagement) names the same string and must not count.
    return re.search(r"\bid\s*\(?\s*[\x22\x27]" + re.escape(ident) + r"[\x22\x27]", text) is not None

def has_components():
    # An app with app components keeps the group's lock beside the module that applies the plugin, and applies it.
    # MS4-32 slice 3: ONE implementation, the host scaffolders' too (keliver-app-components.py).
    import importlib.util
    spec = importlib.util.spec_from_file_location('keliver_app_components', os.path.join(here, 'keliver-app-components.py'))
    mod = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(mod)
    return mod.has_components(app)

bp = os.path.join(stage, 'build.gradle')
sp = os.path.join(app, 'settings.gradle')
build = open(bp, encoding='utf-8').read()
settings = open(sp, encoding='utf-8').read() if os.path.isfile(sp) else ''
changed = []
if not names(build, PLUGIN):
    m = re.search(r"(?:^|\n)plugins \{.*?\n\}", build, re.S)
    anchor = re.search(r"\n(\s*)id '" + re.escape(zid) + r"' version '[^']+'", settings)
    if not m or not anchor:
        print("skipped: build.gradle has no plugins block, or settings.gradle no `id '%s' version '...'` line, to anchor "
              "the plugin. Apply id '%s' to the guest by hand (docs/USAGE.md, App components)." % (zid, PLUGIN))
        sys.exit(0)
    block = m.group(0)
    build = build.replace(block, block[:-1] + "  id '" + PLUGIN + "'\n}", 1)
    if not declares(settings, PLUGIN):
        settings = settings.replace(anchor.group(0), anchor.group(0) + "\n" + anchor.group(1) + "id '" + PLUGIN + "' version '" + kv + "'", 1)
        with open(os.path.join(stage, 'settings.gradle'), 'w', encoding='utf-8') as f:
            f.write(settings)
        shutil.copymode(sp, os.path.join(stage, 'settings.gradle'))
        changed.append('settings.gradle')
    changed.append('build.gradle')
if has_components() and not re.search(r"requiredKeys\.add\(\s*['\x22]100['\x22]\s*\)", build):
    m = re.search(r"(?:^|\n)plugins \{.*?\n\}", build, re.S)
    if m:
        build = build.replace(m.group(0), m.group(0) + "\n\n// MS4-32 R1: this app has app components (key 100): name it, so a guest whose group did not reach the\n"
                              "// classpath fails the build instead of shipping a bundle no host can gate (design 33.1).\n"
                              "keliverComposeManifest {\n  requiredKeys.add('100')\n}", 1)
        if 'build.gradle' not in changed:
            changed.append('build.gradle')
if 'build.gradle' in changed:
    with open(bp, 'w', encoding='utf-8') as f:
        f.write(build)
print('ok ' + ' '.join(changed))
PY
    COMPOSE_OUT="$(python3 "$STAGE/compose.py" "$APP" "$STAGE" "$COMPOSE_KV" "$ZIPLINE_PLUGIN_ID" "$HERE" 2>"$STAGE/compose.err")" \
      || fail "the compose-manifest step failed: $(tail -1 "$STAGE/compose.err" 2>/dev/null)"
    case "$COMPOSE_OUT" in
      ok*) [ "$COMPOSE_OUT" = "ok " ] || STAGED_EXTRA="${COMPOSE_OUT#ok }" ;;
      skipped*) echo "note: ${COMPOSE_OUT}" >&2 ;;
      *) fail "unexpected compose-manifest output: $COMPOSE_OUT" ;;
    esac
  fi
fi
# build.gradle is already in the plan; settings.gradle joins it when the plugin's version was added there.
case " $STAGED_EXTRA " in *" settings.gradle "*) PLAN="$PLAN settings.gradle" ;; esac

# Write: each file is replaced by a rename from the same directory, with its
# mode kept. Nothing above this line touched the app. The two renames are not
# one atomic step; keliver.portal.json goes first, so if the second fails, a
# rerun accepts the settings it finds and adds the block.
for f in ${PLAN#ok }; do
  mv -f "$STAGE/$f" "$APP/$f"
done
[ -z "$STAGED_EXTRA" ] || echo "==> dev.keliver.compose-manifest applied to the guest (${STAGED_EXTRA}); it writes keliver.compose only for a guest that uses generated groups"

if [ -n "$UPGRADED" ] && [ "$UPGRADED" != signing-0.3.6.gradle ]; then
  echo "==> the signing block in $APP/build.gradle (${UPGRADED%.gradle}) was replaced by the current one"
  echo "    Nothing else was changed. The next /publish builds with the new block (no restart needed)."
  grep -q '"appName"' "$APP/keliver.portal.json" || say_no_app_name
  exit 0
fi
if [ -n "$UPGRADED" ]; then
  echo "==> the signing block in $APP/build.gradle was replaced by the current one (U31)"
  echo "    Nothing else was changed. The old block passed the private key to a child JVM:"
  echo "    it was on that process's command line while a bundle compiled, in any"
  echo "    --info/--debug build log, and it is in .gradle/<gradle-version>/executionHistory/."
  echo "    Now:"
  echo "      rm -rf \"$APP\"/.gradle/*/executionHistory"
  echo "    (keep $APP/.gradle/keliver-store-path: it binds this app to its store)."
  echo "    If other local users, CI logs or a cached .gradle/ could have read the key,"
  echo "    treat it as exposed. The next /publish builds with the new block (no restart needed)."
  grep -q '"appName"' "$APP/keliver.portal.json" || say_no_app_name
  exit 0
fi
echo "==> publishing wired for $APP"
echo "    keliver.portal.json  publishTask $PUBLISH_TASK, publishOutput $PUBLISH_OUTPUT"
echo "    build.gradle         signing block appended"
if [ -n "$APP_NAME" ]; then
  echo "    app name             $APP_NAME (appName: signed into every bundle; keep it once an app is installed)"
else
  say_no_app_name
fi
echo
echo "Next:"
RELAY_PORT="$(python3 -c 'import json,sys;p=json.load(open(sys.argv[1])).get("port",8077);print(p if isinstance(p,int) and not isinstance(p,bool) else 8077)' "$APP/keliver.portal.json" 2>/dev/null || echo 8077)"
echo "  keliver-portal                     # start it once; the first start creates the app's key"
echo "  curl -X POST http://localhost:$RELAY_PORT/publish      # or ⬆ Publish in the editor"
echo "                                     # refused, and nothing stored, unless the bundle is signed"
echo "A production host must trust the same key: keliver-new-production-host.sh copies"
echo "this app's keys/ed25519.pub into it."
