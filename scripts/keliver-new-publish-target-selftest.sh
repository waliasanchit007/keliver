#!/usr/bin/env bash
#
# keliver-new-publish-target-selftest — the publish scaffolder refuses bad input
# without writing anything, and otherwise wires an app whose bundles are signed.
#
#   scripts/keliver-new-publish-target-selftest.sh <disposable-parent> [--build]
#
# --build also compiles the scaffolded app's bundle against Maven Central, in a
# disposable Gradle home and user.home, four ways:
#   signed        tools bin set: the manifest verifies against the store's key,
#                 and the private key is in no --info log, no process argument
#                 (no Zipline `--sign`) and no .gradle/ execution history (U31)
#   no tools bin  the bundle is UNSIGNED, with a warning (and /publish refuses it)
#   block moved   the signing block above kotlin {}: still signed (the block no
#                 longer depends on its position)
#   resolver error  a resolver that exits non-zero fails the build
#   sequence      KELIVER_PUBLISH_SEQUENCE lands in the signed metadata (W4); an
#                 edited one no longer verifies; a malformed one fails the build
#   re-sign       keliverResign (W4.3, keliver-publish --republish) signs a copy
#                 of the bundle again for another sequence, compiling nothing and
#                 changing only the sequence and signature; the key is in neither
#                 the --info log nor the history; without a key it fails
# Without --build it also checks the upgrade of an app wired by tools 0.3.7
# (a plain swap) and 0.3.6 (with the U31 advice):
# exactly the old block is replaced in place; an edited one is refused.
# The relay half (POST /publish stores the signed bundle and refuses the
# unsigned one) is in keliver-adopter-acceptance.sh, which runs the packaged
# portal.
#
# Uses fixture apps and a fixture STORE (PORTAL_STORE, inside the run
# directory); the JVM's user.home is inside the run directory too, behind
# keliver_require_isolated_store. --build generates a disposable Ed25519 key
# pair there; the private key is never printed.
set -uo pipefail
# `| grepq`: `| grep` that reads all its input. `grep -q` stops at the first match, and under pipefail the writer's SIGPIPE then reads as no match.
grepq() { local rc=0; grep "$@" || rc=$?; cat >/dev/null; return "$rc"; }
ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd -P)"
# KELIVER_PUBLISH_TARGET_SCAFFOLD runs a PACKAGED copy instead (bin/ of an
# unpacked tools bundle), which finds its template at bin/../templates.
SCAFFOLD="${KELIVER_PUBLISH_TARGET_SCAFFOLD:-$ROOT/scripts/keliver-new-publish-target.sh}"
INIT="$ROOT/scripts/keliver-init"
DEV="$ROOT/scripts/keliver-new-device-target.sh"
. "$ROOT/scripts/keliver-test-isolation-guard.sh"
DISP="$(keliver_make_run_dir "${1:?usage: $0 <disposable-parent> [--build]}" publish-target)" || exit $?
BUILD=0; [ "${2:-}" = "--build" ] && BUILD=1
pass=0; fail=0
echo "scaffolder: $SCAFFOLD"
ok()  { printf '  PASS  %s\n' "$1"; pass=$((pass+1)); }
bad() { printf '  FAIL  %s\n' "$1"; fail=$((fail+1)); }
snapshot() { ( cd "$1" && find . -type f ! -path './.gradle/*' ! -path './build/*' -print0 | sort -z | xargs -0 shasum -a 256 ) 2>/dev/null; }

[ -z "${JAVA_HOME:-}" ] && [ -x /usr/libexec/java_home ] && export JAVA_HOME="$(/usr/libexec/java_home -v 17)"
STORE="$DISP/store"; mkdir -p "$STORE/keys" "$DISP/home"
export JAVA_TOOL_OPTIONS="-Duser.home=$DISP/home" PORTAL_STORE="$STORE"
unset KELIVER_TOOLS_BIN KP KELIVER_USE_MAVEN_LOCAL KELIVER_VERSION

# <dir> [device]: a keliver-init app, with the device target when asked. A 0.4 app unless the call names another
# version: these cases are about 0.4 apps, so it is not left to keliver-init's default.
make_app() {
  ( cd "$DISP" && KELIVER_VERSION="${KELIVER_VERSION:-0.4.1}" "$INIT" Demo "$1" >/dev/null 2>&1 ) || { echo "keliver-init failed for $1" >&2; exit 2; }
  if [ "${2:-}" = device ]; then
    ( cd "$DISP/$1" && "$DEV" >/dev/null 2>&1 ) || { echo "device target failed for $1" >&2; exit 2; }
  fi
  keliver_require_isolated_store "$DISP" "$DISP/$1" > /dev/null || { echo "isolation guard refused" >&2; exit 2; }
}

refuses() { # <label> <expected message fragment> <app dir>
  local label="$1" want="$2" app="$3" before after out rc
  before="$(snapshot "$app")"
  out="$( cd "$app" && "$SCAFFOLD" 2>&1 )"; rc=$?
  after="$(snapshot "$app")"
  if [ "$rc" != 0 ] && printf '%s' "$out" | grepq -qF -- "$want" && [ "$before" = "$after" ] \
     && ! ls -d "$app"/.keliver-publish-target.* >/dev/null 2>&1; then
    ok "refuses $label, and the app is byte-identical"
  else
    bad "$label: rc=$rc, changed=$([ "$before" = "$after" ] && echo no || echo YES), output: $(printf '%s' "$out" | head -2 | tr '\n' ' ')"
  fi
}

echo "=== refusals"
make_app bare
refuses "an app without the device target" "Run keliver-new-device-target.sh first" "$DISP/bare"
make_app commented
printf "\n// id 'app.cash.zipline'\n// binaries.executable()\n" >> "$DISP/commented/build.gradle"
refuses "a Zipline plugin that is only in a comment" "does not apply the Zipline plugin" "$DISP/commented"
make_app nomain device
rm "$DISP/nomain/src/jsMain/kotlin/device/Main.kt"
refuses "an app without the bundle entry point" "no src/jsMain/kotlin/device/Main.kt" "$DISP/nomain"
make_app signed device
printf '\ntasks.withType(app.cash.zipline.gradle.ZiplineCompileTask).configureEach { signingKeys.set([]) }\n' >> "$DISP/signed/build.gradle"
refuses "an app that already configures signingKeys" "already configures signingKeys" "$DISP/signed"
# NF2: an app on Keliver 0.5.0 applies Keliver's Zipline fork's plugin id, dev.keliver.zipline.
KELIVER_VERSION=0.5.0 make_app forkline device
# keliver-init's 0.5 template applies dev.keliver.compose-manifest itself (MS4-32): take it out, as in an app
# scaffolded before that, which the publish target must still wire.
strip_manifest() {
  for f in build.gradle settings.gradle; do
    grep -v "dev.keliver.compose-manifest" "$1/$f" > "$1/$f.tmp" && mv "$1/$f.tmp" "$1/$f"
  done
}
strip_manifest "$DISP/forkline"
out="$( cd "$DISP/forkline" && "$SCAFFOLD" 2>&1 )"; rc=$?
[ "$rc" = 0 ] && grep -q "^  id 'dev.keliver.zipline'$" "$DISP/forkline/build.gradle" \
  && grep -q 'keliver: PUBLISH SIGNING' "$DISP/forkline/build.gradle" \
  && ok "NF2: an app on 0.5.0 (plugin dev.keliver.zipline, Keliver's Zipline fork) is wired for publishing" \
  || bad "NF2: an app on 0.5.0: rc=$rc $(printf '%s' "$out" | tail -2 | tr '\n' ' ')"
# MS4-32 R1 (design 33.1, U50): from 0.5.0 the guest applies dev.keliver.compose-manifest (its version in settings.gradle,
# beside the zipline plugin's), and an app with app components names key 100; a 0.4 app gets neither (the plugin is not
# in 0.4's libraries).
grep -q "^  id 'dev.keliver.compose-manifest'$" "$DISP/forkline/build.gradle" \
  && grep -q "id 'dev.keliver.compose-manifest' version '0.5.0'" "$DISP/forkline/settings.gradle" \
  && ! grep -q 'requiredKeys' "$DISP/forkline/build.gradle" \
  && printf '%s' "$out" | grepq -q 'dev.keliver.compose-manifest applied to the guest' \
  && ok "MS4-32 R1: an app on 0.5.0 without components applies dev.keliver.compose-manifest and names no key" \
  || bad "MS4-32 R1: an app on 0.5.0 without components: plugin not applied, or a key written"
# Only an id line declares the plugin in settings.gradle: a repository filter that names its group (the local-maven
# route's pluginManagement, includeGroup('dev.keliver.compose-manifest')) does not, so the version line is still written.
KELIVER_VERSION=0.5.0 make_app filtered device
strip_manifest "$DISP/filtered"
printf "\n// pluginManagement filter: includeGroup('dev.keliver.compose-manifest')\n" >> "$DISP/filtered/settings.gradle"
( cd "$DISP/filtered" && "$SCAFFOLD" > /dev/null 2>&1 )
grep -q "id 'dev.keliver.compose-manifest' version '0.5.0'" "$DISP/filtered/settings.gradle" \
  && ok "MS4-32 R1: a settings.gradle that names the plugin's group in a repository filter still gets the plugin's version" \
  || bad "MS4-32 R1: a repository filter naming the plugin's group was taken for its declaration (no version line)"
KELIVER_VERSION=0.5.0 make_app withcomp device
mkdir -p "$DISP/withcomp/components"
printf '{ "widgets": [] }\n' > "$DISP/withcomp/components/keliver-app.lock.json"
( cd "$DISP/withcomp" && "$SCAFFOLD" > /dev/null 2>&1 )
grep -q "requiredKeys.add('100')" "$DISP/withcomp/build.gradle" \
  && grep -q "^  id 'dev.keliver.compose-manifest'$" "$DISP/withcomp/build.gradle" \
  && [ "$(grep -c "requiredKeys.add('100')" "$DISP/withcomp/build.gradle")" = 1 ] \
  && ok "MS4-32 R1: an app with app components (a keliver-app.lock.json) names key 100" \
  || bad "MS4-32 R1: an app with components: key 100 not written"
before="$(snapshot "$DISP/withcomp")"
( cd "$DISP/withcomp" && "$SCAFFOLD" > /dev/null 2>&1 )
[ "$before" = "$(snapshot "$DISP/withcomp")" ] \
  && ok "MS4-32 R1: a second run changes nothing (it refuses, the block is there)" || bad "MS4-32 R1: a second run changed the app"
KELIVER_VERSION=0.5.0 make_app withplugin device
mkdir -p "$DISP/withplugin/components"
printf "plugins { id 'dev.keliver.app-components' }\n" > "$DISP/withplugin/components/build.gradle"
( cd "$DISP/withplugin" && "$SCAFFOLD" > /dev/null 2>&1 )
grep -q "requiredKeys.add('100')" "$DISP/withplugin/build.gradle" \
  && ok "MS4-32 R1: an app whose module applies dev.keliver.app-components names key 100 (no lock yet)" \
  || bad "MS4-32 R1: an app that applies the app components plugin: key 100 not written"
KELIVER_VERSION=0.5.0 make_app firstline device
strip_manifest "$DISP/firstline"
PL="$(grep -n '^plugins {' "$DISP/firstline/build.gradle" | head -1 | cut -d: -f1)"
tail -n +"$PL" "$DISP/firstline/build.gradle" > "$DISP/firstline/build.gradle.new" && mv "$DISP/firstline/build.gradle.new" "$DISP/firstline/build.gradle"
( cd "$DISP/firstline" && "$SCAFFOLD" > /dev/null 2>&1 )
grep -q "^  id 'dev.keliver.compose-manifest'$" "$DISP/firstline/build.gradle" \
  && ok "MS4-32 R1: a build.gradle whose plugins { is its first line gets the plugin too" \
  || bad "MS4-32 R1: plugins { on the first line: the plugin was not applied"
# keliver-init's 0.5 app already applies the plugin: kept as written, the scaffolder must not add it a second time.
KELIVER_VERSION=0.5.0 make_app asinit device
out="$( cd "$DISP/asinit" && "$SCAFFOLD" 2>&1 )"; rc=$?
[ "$rc" = 0 ] && grep -q 'keliver: PUBLISH SIGNING' "$DISP/asinit/build.gradle" \
  && [ "$(grep -c "id 'dev.keliver.compose-manifest'" "$DISP/asinit/build.gradle")" = 1 ] \
  && [ "$(grep -c "id 'dev.keliver.compose-manifest'" "$DISP/asinit/settings.gradle")" = 1 ] \
  && ok "MS4-32 R1: an init'ed 0.5 app that already applies the plugin gets it exactly once in build.gradle and settings.gradle" \
  || bad "MS4-32 R1: rc=$rc $(printf '%s' "$out" | tail -1 | tr '\n' ' '); the plugin appears $(grep -c "id 'dev.keliver.compose-manifest'" "$DISP/asinit/build.gradle")x in build.gradle, $(grep -c "id 'dev.keliver.compose-manifest'" "$DISP/asinit/settings.gradle")x in settings.gradle (want 1 each)"
make_app old04 device
( cd "$DISP/old04" && "$SCAFFOLD" > /dev/null 2>&1 )
! grep -q 'compose-manifest' "$DISP/old04/build.gradle" "$DISP/old04/settings.gradle" \
  && ok "MS4-32 R1: an app on 0.4 gets no compose-manifest plugin (it is not in 0.4's libraries)" \
  || bad "MS4-32 R1: a 0.4 app got the compose-manifest plugin"
make_app othertask device
python3 - "$DISP/othertask/keliver.portal.json" <<'PY'
import json, sys
p = sys.argv[1]; c = json.load(open(p)); c['publishTask'] = ':other:compile'
open(p, 'w').write(json.dumps(c, indent=2) + '\n')
PY
refuses "a different publishTask already set" 'already sets "publishTask": ":other:compile"' "$DISP/othertask"
make_app badjson device
printf '{ "screensDir": ' > "$DISP/badjson/keliver.portal.json"
refuses "an invalid keliver.portal.json" "is not valid JSON" "$DISP/badjson"
make_app kts device
mv "$DISP/kts/build.gradle" "$DISP/kts/build.gradle.kts"
refuses "an app without a Groovy build.gradle" "no build.gradle here" "$DISP/kts"
mkdir -p "$DISP/empty"
refuses "a directory that is not an app" "no keliver.portal.json here" "$DISP/empty"

echo "=== a device-target app is wired"
make_app good device
APP="$DISP/good"
chmod 640 "$APP/build.gradle"
cp "$APP/keliver.portal.json" "$DISP/portal.json.before"
out="$( cd "$APP" && "$SCAFFOLD" 2>&1 )"; rc=$?
[ "$rc" = 0 ] && ok "scaffolds (exit 0)" || bad "scaffold failed: rc=$rc $(printf '%s' "$out" | tail -2 | tr '\n' ' ')"
python3 - "$DISP/portal.json.before" "$APP/keliver.portal.json" <<'PY' && ok "keliver.portal.json gains publishTask/publishOutput and keeps every other setting" || bad "keliver.portal.json is wrong"
import json, sys
before, after = (json.load(open(p)) for p in sys.argv[1:3])
assert after.pop('publishTask') == ':compileProductionExecutableKotlinJsZipline'
assert after.pop('publishOutput') == 'build/zipline/Production'
after.pop('appName', None)
assert after == before, (after, before)
PY
PROJECT="$(sed -n "s/^rootProject\.name = '\(.*\)'.*/\1/p" "$APP/settings.gradle")"
[ -n "$PROJECT" ] && grep -q "\"appName\": \"$PROJECT\"" "$APP/keliver.portal.json" \
  && printf '%s' "$out" | grepq -q "app name             $PROJECT " \
  && ok "keliver.portal.json gains appName ($PROJECT, rootProject.name), and the output says so" \
  || bad "appName is not rootProject.name ('$PROJECT'): $(grep appName "$APP/keliver.portal.json")"
make_app named device
python3 - "$DISP/named/keliver.portal.json" <<'PY'
import json, sys
p = sys.argv[1]; c = json.load(open(p)); c['appName'] = 'own.name-1'
open(p, 'w').write(json.dumps(c, indent=2) + '\n')
PY
( cd "$DISP/named" && "$SCAFFOLD" > /dev/null 2>&1 ) && grep -q '"appName": "own.name-1"' "$DISP/named/keliver.portal.json" \
  && ok "an appName already set is kept" || bad "an appName already set was changed"
make_app badname device
python3 - "$DISP/badname/keliver.portal.json" <<'PY'
import json, sys
p = sys.argv[1]; c = json.load(open(p)); c['appName'] = 'two words'
open(p, 'w').write(json.dumps(c, indent=2) + '\n')
PY
refuses "a malformed appName" 'sets "appName": "two words", which must be letters' "$DISP/badname"
printf '%s' "$out" | grepq -q 'publishTask :compileProductionExecutableKotlinJsZipline, publishOutput build/zipline/Production' \
  && ok "the Production bundle is the default, and the output says so" || bad "the output does not name the Production pair"

echo "=== --development writes the Development pair"
make_app devvariant device
( cd "$DISP/devvariant" && "$SCAFFOLD" --development > /dev/null 2>&1 ) && python3 - "$DISP/devvariant/keliver.portal.json" <<'PY' \
  && ok "--development: publishTask/publishOutput are the Development pair" || bad "--development did not write the Development pair"
import json, sys
c = json.load(open(sys.argv[1]))
assert (c['publishTask'], c['publishOutput']) == (':compileDevelopmentExecutableKotlinJsZipline', 'build/zipline/Development'), c
PY
python3 - "$APP/build.gradle" <<'PY' && ok "the signing block is appended once, after the kotlin {} block" || bad "the signing block is missing, doubled or above kotlin {}"
import re, sys
s = open(sys.argv[1]).read()
assert s.count('keliver: PUBLISH SIGNING') == 1
assert s.count('ManifestSigner.Builder()') == 1
assert 'signingKeys.set(' not in s, 'the key must never be a Zipline signingKeys input (U31)'
k = re.search(r'(?m)^kotlin\s*\{', s).start()
assert s.index('keliver: PUBLISH SIGNING') > k
PY
[ "$(stat -c '%a' "$APP/build.gradle" 2>/dev/null || stat -f '%Lp' "$APP/build.gradle")" = 640 ] \
  && ok "build.gradle keeps its mode (640)" || bad "build.gradle's mode changed"
ls -d "$APP"/.keliver-publish-target.* >/dev/null 2>&1 && bad "a staging directory was left behind" || ok "no staging directory left behind"
grep -rqs 'ed25519.priv' "$APP/keliver.portal.json" && bad "keliver.portal.json names the private key" || ok "keliver.portal.json names no key"
refuses "a second run" "publishing is already wired" "$APP"

echo "=== settings already equal to what it writes are accepted"
make_app same device
python3 - "$DISP/same/keliver.portal.json" <<'PY'
import json, sys
p = sys.argv[1]; c = json.load(open(p))
c['publishTask'] = ':compileProductionExecutableKotlinJsZipline'; c['publishOutput'] = 'build/zipline/Production'
open(p, 'w').write(json.dumps(c, indent=2) + '\n')
PY
cp "$DISP/same/keliver.portal.json" "$DISP/same.json.before"
( cd "$DISP/same" && "$SCAFFOLD" > /dev/null 2>&1 ) && grep -q 'keliver: PUBLISH SIGNING' "$DISP/same/build.gradle" \
  && cmp -s "$DISP/same.json.before" "$DISP/same/keliver.portal.json" \
  && ok "matching publish settings: only the signing block is added" || bad "matching publish settings were refused or rewritten"

echo "=== half a Development pair: the refusal points at --development"
make_app halfdev device
python3 - "$DISP/halfdev/keliver.portal.json" <<'PY'
import json, sys
p = sys.argv[1]; c = json.load(open(p)); c['publishTask'] = ':compileDevelopmentExecutableKotlinJsZipline'
open(p, 'w').write(json.dumps(c, indent=2) + '\n')
PY
refuses "half a Development pair without --development" "run with --development to complete it" "$DISP/halfdev"
( cd "$DISP/halfdev" && "$SCAFFOLD" --development > /dev/null 2>&1 ) && grep -q '"publishOutput": "build/zipline/Development"' "$DISP/halfdev/keliver.portal.json" \
  && ok "--development completes half a Development pair" || bad "--development did not complete half a Development pair"

echo "=== an app that already publishes the Development pair keeps it"
make_app keepdev device
python3 - "$DISP/keepdev/keliver.portal.json" <<'PY'
import json, sys
p = sys.argv[1]; c = json.load(open(p))
c['publishTask'] = ':compileDevelopmentExecutableKotlinJsZipline'; c['publishOutput'] = 'build/zipline/Development'
open(p, 'w').write(json.dumps(c, indent=2) + '\n')
PY
cp "$DISP/keepdev/keliver.portal.json" "$DISP/keepdev.json.before"
out="$( cd "$DISP/keepdev" && "$SCAFFOLD" 2>&1 )"; rc=$?
[ "$rc" = 0 ] && cmp -s "$DISP/keepdev.json.before" "$DISP/keepdev/keliver.portal.json" \
  && printf '%s' "$out" | grepq -q 'publishTask :compileDevelopmentExecutableKotlinJsZipline' \
  && ok "without a flag, an app's existing Development pair is kept and named" || bad "the Development pair was not kept: rc=$rc"
make_app switchdev device
cp "$DISP/keepdev.json.before" "$DISP/switchdev/keliver.portal.json"
( cd "$DISP/switchdev" && "$SCAFFOLD" --development > /dev/null 2>&1 ) && cmp -s "$DISP/keepdev.json.before" "$DISP/switchdev/keliver.portal.json" \
  && ok "--development on an app already on the Development pair is accepted" || bad "--development on a matching app failed"
python3 - "$DISP/switchdev/keliver.portal.json" <<'PY'
import json, sys
p = sys.argv[1]; c = json.load(open(p))
c['publishTask'] = ':compileProductionExecutableKotlinJsZipline'; c['publishOutput'] = 'build/zipline/Production'
open(p, 'w').write(json.dumps(c, indent=2) + '\n')
PY
make_app explicit device
cp "$DISP/switchdev/keliver.portal.json" "$DISP/explicit/keliver.portal.json"
before="$(snapshot "$DISP/explicit")"
out="$( cd "$DISP/explicit" && "$SCAFFOLD" --development 2>&1 )"; rc=$?
[ "$rc" != 0 ] && printf '%s' "$out" | grepq -q 'To switch, edit its publishTask' && [ "$before" = "$(snapshot "$DISP/explicit")" ] \
  && ok "refuses --development on an app that publishes Production, and the app is byte-identical" || bad "an explicit switch was not refused: rc=$rc"

echo "=== an app wired by tools 0.3.6 is upgraded in place (U31)"
LEGACY="$ROOT/scripts/templates/publish/legacy/signing-0.3.6.gradle"
make_app legacy device
( cd "$DISP/legacy" && "$SCAFFOLD" > /dev/null 2>&1 )   # wire it, then put the 0.3.6 block back
python3 - "$DISP/legacy/build.gradle" "$LEGACY" <<'PY'
import sys
p, legacy = sys.argv[1], open(sys.argv[2]).read()
s = open(p).read()
i = s.index('// ---------------------------------------------------------------------------\n// keliver: PUBLISH SIGNING')
open(p, 'w').write(s[:i] + legacy + '\n// a line the adopter added after the block\n')
PY
cp "$DISP/legacy/build.gradle" "$DISP/legacy.before"
out="$( cd "$DISP/legacy" && "$SCAFFOLD" 2>&1 )"; rc=$?
[ "$rc" = 0 ] && printf '%s' "$out" | grepq -q 'was replaced by the current one (U31)' \
  && printf '%s' "$out" | grepq -q 'keep .*keliver-store-path' \
  && ok "the 0.3.6 signing block is recognised and replaced, with the U31 advice (keep the store pointer)" \
  || bad "upgrade: rc=$rc $(printf '%s' "$out" | head -2 | tr '\n' ' ')"
python3 - "$DISP/legacy.before" "$DISP/legacy/build.gradle" "$LEGACY" "$ROOT/scripts/templates/publish/signing.gradle" <<'PY' \
  && ok "the upgrade swaps exactly the old block; every other line is kept" || bad "the upgrade changed more than the block"
import sys
before, after, legacy, new = (open(p).read() for p in sys.argv[1:5])
assert legacy not in after and after.count(new) == 1
assert after == before.replace(legacy, new)
PY
refuses "a run after the upgrade" "publishing is already wired" "$DISP/legacy"
make_app edited device
( cd "$DISP/edited" && "$SCAFFOLD" > /dev/null 2>&1 )
python3 - "$DISP/edited/build.gradle" "$LEGACY" <<'PY'
import sys
p, legacy = sys.argv[1], open(sys.argv[2]).read()
s = open(p).read()
i = s.index('// ---------------------------------------------------------------------------\n// keliver: PUBLISH SIGNING')
open(p, 'w').write(s[:i] + legacy.replace("'portal-ed25519'", "'portal-ed25519' /* mine */"))
PY
refuses "an edited 0.3.6 block" "is not one this script wrote" "$DISP/edited"
# An app wired by tools 0.3.7: its block already signed safely, so the swap
# carries no U31 advice.
LEGACY37="$ROOT/scripts/templates/publish/legacy/signing-0.3.7.gradle"
make_app wired37 device
( cd "$DISP/wired37" && "$SCAFFOLD" > /dev/null 2>&1 )
python3 - "$DISP/wired37/build.gradle" "$LEGACY37" <<'PY'
import sys
p, legacy = sys.argv[1], open(sys.argv[2]).read()
s = open(p).read()
i = s.index('// ---------------------------------------------------------------------------\n// keliver: PUBLISH SIGNING')
open(p, 'w').write(s[:i] + legacy)
PY
cp "$DISP/wired37/build.gradle" "$DISP/wired37.before"
out="$( cd "$DISP/wired37" && "$SCAFFOLD" 2>&1 )"; rc=$?
if [ "$rc" = 0 ] && printf '%s' "$out" | grepq -q '(signing-0.3.7) was replaced by the current one' \
   && ! printf '%s' "$out" | grepq -q 'U31' \
   && python3 - "$DISP/wired37.before" "$DISP/wired37/build.gradle" "$LEGACY37" "$ROOT/scripts/templates/publish/signing.gradle" <<'PY'
import sys
before, after, legacy, new = (open(p).read() for p in sys.argv[1:5])
assert after == before.replace(legacy, new) and after.count(new) == 1
PY
then ok "a 0.3.7 signing block is swapped for the current one, without the U31 advice"
else bad "upgrading a 0.3.7 block: rc=$rc $(printf '%s' "$out" | head -2 | tr '\n' ' ')"; fi
# An app wired by tools 0.3.8 (one key, W4 sequences): swapped for the current
# block (W8: up to two keys), also without the U31 advice.
LEGACY38="$ROOT/scripts/templates/publish/legacy/signing-0.3.8.gradle"
make_app wired38 device
( cd "$DISP/wired38" && "$SCAFFOLD" > /dev/null 2>&1 )
python3 - "$DISP/wired38/build.gradle" "$LEGACY38" <<'PY'
import sys
p, legacy = sys.argv[1], open(sys.argv[2]).read()
s = open(p).read()
i = s.index('// ---------------------------------------------------------------------------\n// keliver: PUBLISH SIGNING')
open(p, 'w').write(s[:i] + legacy)
PY
cp "$DISP/wired38/build.gradle" "$DISP/wired38.before"
out="$( cd "$DISP/wired38" && "$SCAFFOLD" 2>&1 )"; rc=$?
if [ "$rc" = 0 ] && printf '%s' "$out" | grepq -q '(signing-0.3.8) was replaced by the current one' \
   && ! printf '%s' "$out" | grepq -q 'U31' \
   && python3 - "$DISP/wired38.before" "$DISP/wired38/build.gradle" "$LEGACY38" "$ROOT/scripts/templates/publish/signing.gradle" <<'PY'
import sys
before, after, legacy, new = (open(p).read() for p in sys.argv[1:5])
assert after == before.replace(legacy, new) and after.count(new) == 1
PY
then ok "a 0.3.8 signing block is swapped for the current one, without the U31 advice"
else bad "upgrading a 0.3.8 block: rc=$rc $(printf '%s' "$out" | head -2 | tr '\n' ' ')"; fi
# An app wired by tools 0.3.9 to 0.3.18 (W8): swapped for the current block (NF2: it names the
# bundle's engine from the modules' bytecode), also without the U31 advice.
LEGACY318="$ROOT/scripts/templates/publish/legacy/signing-0.3.18.gradle"
make_app wired318 device
( cd "$DISP/wired318" && "$SCAFFOLD" > /dev/null 2>&1 )
python3 - "$DISP/wired318/build.gradle" "$LEGACY318" <<'PY'
import sys
p, legacy = sys.argv[1], open(sys.argv[2]).read()
s = open(p).read()
i = s.index('// ---------------------------------------------------------------------------\n// keliver: PUBLISH SIGNING')
open(p, 'w').write(s[:i] + legacy)
PY
# Nor did those tools write an appName.
python3 - "$DISP/wired318/keliver.portal.json" <<'PY'
import json, sys
p = sys.argv[1]; c = json.load(open(p)); del c['appName']
open(p, 'w').write(json.dumps(c, indent=2) + '\n')
PY
cp "$DISP/wired318/build.gradle" "$DISP/wired318.before"
out="$( cd "$DISP/wired318" && "$SCAFFOLD" 2>&1 )"; rc=$?
printf '%s' "$out" | grepq -qF 'add "appName" with the name your installed hosts carry (keliver.appName on Android, APP_NAME in' \
  && ok "an upgraded app without an appName is told to use the name its installed hosts carry" \
  || bad "the note about a missing appName: $(printf '%s' "$out" | tail -3 | tr '\n' ' ')"
if [ "$rc" = 0 ] && printf '%s' "$out" | grepq -q '(signing-0.3.18) was replaced by the current one' \
   && ! printf '%s' "$out" | grepq -q 'U31' \
   && python3 - "$DISP/wired318.before" "$DISP/wired318/build.gradle" "$LEGACY318" "$ROOT/scripts/templates/publish/signing.gradle" <<'PY'
import sys
before, after, legacy, new = (open(p).read() for p in sys.argv[1:5])
assert after == before.replace(legacy, new) and after.count(new) == 1
PY
then ok "a 0.3.18 signing block is swapped for the current one (NF2 engines), without the U31 advice"
else bad "upgrading a 0.3.18 block: rc=$rc $(printf '%s' "$out" | head -2 | tr '\n' ' ')"; fi
# The upgrade swaps the block only: an app on another publish variant keeps it.
make_app prodvariant device
( cd "$DISP/prodvariant" && "$SCAFFOLD" > /dev/null 2>&1 )
python3 - "$DISP/prodvariant" "$LEGACY" <<'PY'
import json, sys
app, legacy = sys.argv[1], open(sys.argv[2]).read()
p = app + '/build.gradle'; s = open(p).read()
i = s.index('// ---------------------------------------------------------------------------\n// keliver: PUBLISH SIGNING')
open(p, 'w').write(s[:i] + legacy.rstrip('\n'))   # also: the file's final newline stripped
c = json.load(open(app + '/keliver.portal.json'))
c['publishTask'] = ':compileProductionExecutableKotlinJsZipline'; c['publishOutput'] = 'build/zipline/Production'
open(app + '/keliver.portal.json', 'w').write(json.dumps(c, indent=2) + '\n')
PY
cp "$DISP/prodvariant/keliver.portal.json" "$DISP/prodvariant.json.before"
( cd "$DISP/prodvariant" && "$SCAFFOLD" > "$DISP/prodvariant.log" 2>&1 ) \
  && cmp -s "$DISP/prodvariant.json.before" "$DISP/prodvariant/keliver.portal.json" \
  && grep -q 'ManifestSigner.Builder()' "$DISP/prodvariant/build.gradle" \
  && ok "an upgrade keeps a Production publishTask untouched, and accepts a block missing its final newline" \
  || bad "upgrade with a Production publishTask: $(head -2 "$DISP/prodvariant.log" | tr '\n' ' ')"
make_app ownkeys device
( cd "$DISP/ownkeys" && "$SCAFFOLD" > /dev/null 2>&1 )
python3 - "$DISP/ownkeys/build.gradle" "$LEGACY" <<'PY'
import sys
p, legacy = sys.argv[1], open(sys.argv[2]).read()
s = open(p).read()
i = s.index('// ---------------------------------------------------------------------------\n// keliver: PUBLISH SIGNING')
open(p, 'w').write(s[:i] + "zipline { signingKeys { } }\n" + legacy)
PY
refuses "an upgrade when the app also configures signingKeys itself" "already configures signingKeys" "$DISP/ownkeys"

echo "=== comment markers inside strings are strings"
make_app strings device
python3 - "$DISP/strings/build.gradle" <<'PY'
import sys
p = sys.argv[1]; s = open(p).read()
s = s.replace('kotlin {', "def glob = '**/*.js'\ndef site = 'https://example.com/x'\n\nkotlin {", 1)
s += '\n/* a real comment */\n'
open(p, 'w').write(s)
PY
( cd "$DISP/strings" && "$SCAFFOLD" > "$DISP/strings.log" 2>&1 ) && grep -q 'keliver: PUBLISH SIGNING' "$DISP/strings/build.gradle" \
  && ok "a '**/*.js' glob and a URL in strings do not hide the kotlin {} block" \
  || bad "strings were read as comments: $(head -1 "$DISP/strings.log")"

echo "=== through a symlink, as an installed command"
make_app linked device
ln -s "$SCAFFOLD" "$DISP/keliver-new-publish-target"
( cd "$DISP/linked" && "$DISP/keliver-new-publish-target" > /dev/null 2>&1 ) && grep -q 'keliver: PUBLISH SIGNING' "$DISP/linked/build.gradle" \
  && ok "a symlinked invocation finds the template" || bad "a symlinked invocation failed"

if [ "$BUILD" = 1 ]; then
  echo "=== the scaffolded app's bundle is signed — and the ways it is not"
  [ -n "${JAVA_HOME:-}" ] || { bad "JAVA_HOME is not set"; }
  export GRADLE_USER_HOME="$DISP/gradle-home"
  mkdir -p "$GRADLE_USER_HOME"
  grep -E '^systemProp\.javax\.net\.ssl\.trustStore' "$HOME/.gradle/gradle.properties" > "$GRADLE_USER_HOME/gradle.properties" 2>/dev/null || true
  T="$DISP/tools"; mkdir -p "$T"
  cat > "$T/KeyGen.java" <<'JAVA'
import java.nio.file.*; import java.security.*; import java.util.HexFormat;
// Writes a raw Ed25519 pair as hex, the way the relay stores it. Prints nothing.
public class KeyGen { public static void main(String[] a) throws Exception {
  KeyPair kp = KeyPairGenerator.getInstance("Ed25519").generateKeyPair();
  byte[] priv = kp.getPrivate().getEncoded(), pub = kp.getPublic().getEncoded();
  Files.writeString(Path.of(a[0], "ed25519.priv"), HexFormat.of().formatHex(priv, priv.length - 32, priv.length));
  Files.writeString(Path.of(a[0], "ed25519.pub"), HexFormat.of().formatHex(pub, pub.length - 32, pub.length)); } }
JAVA
  cat > "$T/Verify.java" <<'JAVA'
import java.nio.file.*; import java.security.*; import java.security.spec.*; import java.util.HexFormat;
// Verify.java <payload file> <public key hex> <signature hex>: prints true or false.
public class Verify { public static void main(String[] a) throws Exception {
  byte[] der = HexFormat.of().parseHex("302a300506032b6570032100" + a[1].trim());
  PublicKey k = KeyFactory.getInstance("Ed25519").generatePublic(new X509EncodedKeySpec(der));
  Signature s = Signature.getInstance("Ed25519"); s.initVerify(k); s.update(Files.readAllBytes(Path.of(a[0])));
  System.out.println(s.verify(HexFormat.of().parseHex(a[2].trim()))); } }
JAVA
  ( umask 077; "$JAVA_HOME/bin/java" "$T/KeyGen.java" "$STORE/keys" ) || bad "could not generate the disposable key pair"
  PUB="$(tr -d '[:space:]' < "$STORE/keys/ed25519.pub")"
  MANIFEST="$APP/build/zipline/Production/manifest.zipline.json"

  compile() { # <log> [env assignments...]: compile the bundle at --info; returns gradle's exit
    local log="$1"; shift
    rm -f "$MANIFEST"   # so a stale manifest can never answer for this compile
    ( cd "$APP" && env "$@" ./gradlew --console=plain --info compileProductionExecutableKotlinJsZipline > "$log" 2>&1 )
  }
  # U31: "absent" when the private key (hex or raw) is in none of the files given.
  key_in() {
    python3 - "$STORE/keys/ed25519.priv" "$@" <<'PY'
import sys
hexk = open(sys.argv[1]).read().strip().lower()
raw = bytes.fromhex(hexk)
hits = [p for p in sys.argv[2:] if (lambda b: raw in b or hexk.encode() in b.lower())(open(p, 'rb').read())]
print('absent' if not hits else 'PRESENT in ' + ' '.join(hits))
PY
  }
  # Prints "signed:<true|false>" or "unsigned", from the manifest as built.
  signature_of() {
    [ -f "$MANIFEST" ] || { echo missing; return; }
    python3 - "$MANIFEST" "$T/payload.bin" <<'PY' | {
import json, sys
m = json.load(open(sys.argv[1]))
sig = m.get('unsigned', {}).get('signatures', {}).get('portal-ed25519')
del m['unsigned']
open(sys.argv[2], 'w', encoding='utf-8').write(json.dumps(m, separators=(',', ':'), ensure_ascii=False))
print(sig or '')
PY
      read -r sig
      if [ -z "$sig" ]; then echo unsigned; else echo "signed:$("$JAVA_HOME/bin/java" "$T/Verify.java" "$T/payload.bin" "$PUB" "$sig")"; fi
    }
  }

  compile "$DISP/build-signed.log" KELIVER_TOOLS_BIN="$ROOT/scripts"; rc=$?
  if [ "$rc" = 0 ] && [ -f "$MANIFEST" ]; then
    got="$(signature_of)"
    [ "$got" = "signed:true" ] && ok "with the tools bin: the bundle is signed and verifies against the store's public key" \
      || bad "with the tools bin: expected a verifying signature, got $got"
    # Positive control first: the --info log must show Zipline's compiler command
    # line at all, or the absence of --sign in it would prove nothing.
    if ! grep -q 'compile --input' "$DISP/build-signed.log"; then bad "U31: the --info log has no Zipline compile command line to check"
    elif grep -q -- '--sign' "$DISP/build-signed.log"; then bad "U31: the --info log shows a Zipline --sign argument"
    else ok "U31: Zipline's compile command line is in the --info log, with no --sign argument"; fi
    HIST="$(find "$APP/.gradle" -name executionHistory.bin 2>/dev/null | head -1)"
    if [ -n "$HIST" ]; then
      got="$(key_in "$DISP/build-signed.log" "$HIST")"
      [ "$got" = absent ] && ok "U31: the private key is in neither the --info log nor .gradle/'s execution history" \
        || bad "U31: the private key is $got"
    else
      bad "U31: no executionHistory.bin to check under $APP/.gradle"
    fi
  else
    bad "the signed compile failed (rc=$rc): $(grep -E '^e: |What went wrong' -A2 "$DISP/build-signed.log" | head -4 | tr '\n' ' ')"
  fi

  # CI: a named key file signs with no tools bin and no store lookup, and the key
  # is in neither the --info log nor the execution history; a named file that is
  # missing fails the build.
  rm -rf "$APP"/.gradle/*/executionHistory
  compile "$DISP/build-keyfile.log" KELIVER_SIGNING_KEY_FILE="$STORE/keys/ed25519.priv"; rc=$?
  got="$(signature_of)"
  HIST="$(find "$APP/.gradle" -name executionHistory.bin 2>/dev/null | head -1)"
  if [ "$rc" = 0 ] && [ "$got" = signed:true ] && [ -n "$HIST" ] \
     && [ "$(key_in "$DISP/build-keyfile.log" "$HIST")" = absent ]; then
    ok "KELIVER_SIGNING_KEY_FILE: signed and verifying, the key in neither the --info log nor the history"
  else
    bad "KELIVER_SIGNING_KEY_FILE: rc=$rc, signature $got, history ${HIST:-none}"
  fi
  compile "$DISP/build-nokeyfile.log" KELIVER_SIGNING_KEY_FILE="$DISP/no-such.priv"; rc=$?
  [ "$rc" != 0 ] && grep -q "the signing key file $DISP/no-such.priv does not exist" "$DISP/build-nokeyfile.log" \
    && ok "a KELIVER_SIGNING_KEY_FILE that does not exist fails the build" \
    || bad "a missing KELIVER_SIGNING_KEY_FILE: rc=$rc"

  # W8: a key file with TWO private keys (this app's, then the next one) signs
  # with each under its own name, then portal-ed25519 with the first, last; every
  # signature verifies against its key, and neither key leaks. Three keys fail.
  mkdir -p "$DISP/next"; ( umask 077; "$JAVA_HOME/bin/java" "$T/KeyGen.java" "$DISP/next" ) || bad "could not generate the next key pair"
  NEXT="$(tr -d '[:space:]' < "$DISP/next/ed25519.pub")"
  ( umask 077; { cat "$STORE/keys/ed25519.priv"; echo; cat "$DISP/next/ed25519.priv"; echo; } > "$DISP/both.priv" )
  rm -rf "$APP"/.gradle/*/executionHistory
  compile "$DISP/build-twokeys.log" KELIVER_SIGNING_KEY_FILE="$DISP/both.priv"; rc=$?
  HIST="$(find "$APP/.gradle" -name executionHistory.bin 2>/dev/null | head -1)"
  sigs="$(python3 - "$MANIFEST" "$T/payload.bin" <<'PY'
import json, sys
m = json.load(open(sys.argv[1]))
sigs = m.get('unsigned', {}).get('signatures', {})
del m['unsigned']
open(sys.argv[2], 'w', encoding='utf-8').write(json.dumps(m, separators=(',', ':'), ensure_ascii=False))
print(' '.join(f'{k}={v}' for k, v in sigs.items()))
PY
)"
  verdict="$(set -- $sigs; [ $# = 3 ] || { echo "$# signatures"; exit; }
    n1="${1%%=*}" n2="${2%%=*}" n3="${3%%=*}"
    [ "$n1 $n2 $n3" = "keliver-ed25519-${PUB:0:16} keliver-ed25519-${NEXT:0:16} portal-ed25519" ] || { echo "names $n1 $n2 $n3"; exit; }
    v1="$("$JAVA_HOME/bin/java" "$T/Verify.java" "$T/payload.bin" "$PUB" "${1#*=}")"
    v2="$("$JAVA_HOME/bin/java" "$T/Verify.java" "$T/payload.bin" "$NEXT" "${2#*=}")"
    v3="$("$JAVA_HOME/bin/java" "$T/Verify.java" "$T/payload.bin" "$PUB" "${3#*=}")"
    echo "$v1 $v2 $v3")"
  leak="$(python3 - "$DISP/next/ed25519.priv" "$DISP/build-twokeys.log" ${HIST:+"$HIST"} <<'PY'
import sys
hexk = open(sys.argv[1]).read().strip().lower(); raw = bytes.fromhex(hexk)
print('absent' if not [p for p in sys.argv[2:] if raw in open(p, 'rb').read() or hexk.encode() in open(p, 'rb').read().lower()] else 'PRESENT')
PY
)"
  if [ "$rc" = 0 ] && [ "$verdict" = "true true true" ] && [ -n "$HIST" ] && [ "$leak" = absent ] \
     && [ "$(key_in "$DISP/build-twokeys.log" "$HIST")" = absent ] \
     && grep -q "and the next key (keliver-ed25519-${NEXT:0:16})" "$DISP/build-twokeys.log"; then
    ok "W8: two keys sign under their own names, then portal-ed25519 (first key) last; all verify; neither key leaks"
  else
    bad "W8: two-key signing: rc=$rc, verdict '$verdict', next key $leak, history ${HIST:-none}"
  fi
  ( umask 077; { cat "$STORE/keys/ed25519.priv"; echo; cat "$DISP/next/ed25519.priv"; echo; printf '5a%.0s' $(seq 1 32); echo; } > "$DISP/three.priv" )
  compile "$DISP/build-threekeys.log" KELIVER_SIGNING_KEY_FILE="$DISP/three.priv"; rc=$?
  [ "$rc" != 0 ] && grep -q "holds 3 keys; at most two" "$DISP/build-threekeys.log" \
    && ok "W8: a signing key file with three keys fails the build" || bad "W8: three keys: rc=$rc"

  # W4: a publish sequence goes into the SIGNED metadata. signature_of verifies the
  # payload, which includes metadata, so "signed:true" covers the number too.
  compile "$DISP/build-seq.log" KELIVER_TOOLS_BIN="$ROOT/scripts" KELIVER_PUBLISH_SEQUENCE=7; rc=$?
  got="$(signature_of)"
  seq="$(python3 -c 'import json,sys; print(json.load(open(sys.argv[1])).get("metadata",{}).get("keliver.sequence",""))' "$MANIFEST" 2>/dev/null)"
  [ "$rc" = 0 ] && [ "$got" = signed:true ] && [ "$seq" = 7 ] \
    && ok "KELIVER_PUBLISH_SEQUENCE=7: metadata keliver.sequence is \"7\" and the signature over it verifies" \
    || bad "a publish sequence: rc=$rc, signature $got, sequence '$seq'"
  # The app the bundle is for: appName, in the signed metadata; a malformed one fails; without one, no field.
  app_meta() { python3 -c 'import json,sys; print(json.load(open(sys.argv[1])).get("metadata",{}).get("keliver.app","none"))' "$MANIFEST" 2>/dev/null; }
  [ "$rc" = 0 ] && [ "$(app_meta)" = "$PROJECT" ] && grep -q "for app $PROJECT" "$DISP/build-seq.log" \
    && ok "the signed metadata names the app: keliver.app is $PROJECT" || bad "keliver.app is '$(app_meta)' (want $PROJECT)"
  cp "$APP/keliver.portal.json" "$DISP/portal.json.named"
  sed 's/"appName": "[^"]*"/"appName": "two words"/' "$DISP/portal.json.named" > "$APP/keliver.portal.json"
  compile "$DISP/build-badapp.log" KELIVER_TOOLS_BIN="$ROOT/scripts" KELIVER_PUBLISH_SEQUENCE=7; rc=$?
  [ "$rc" != 0 ] && grep -q "appName in .* must be letters, digits" "$DISP/build-badapp.log" \
    && ok "a malformed appName fails the build" || bad "a malformed appName: rc=$rc"
  sed 's/"appName": "[^"]*"/"appName": null/' "$DISP/portal.json.named" > "$APP/keliver.portal.json"
  compile "$DISP/build-noapp.log" KELIVER_TOOLS_BIN="$ROOT/scripts" KELIVER_PUBLISH_SEQUENCE=7; rc=$?
  [ "$rc" = 0 ] && [ "$(signature_of)" = signed:true ] && [ "$(app_meta)" = none ] \
    && ok "without an appName the bundle names no app" || bad "without an appName: rc=$rc, keliver.app '$(app_meta)'"
  cp "$DISP/portal.json.named" "$APP/keliver.portal.json"
  compile "$DISP/build-seq.log" KELIVER_TOOLS_BIN="$ROOT/scripts" KELIVER_PUBLISH_SEQUENCE=7; rc=$?
  # NF2: Zipline 1.28.0 compiles QuickJS 2021 bytecode (version 1), the default engine, which no key names.
  engine="$(python3 -c 'import json,sys; print(json.load(open(sys.argv[1])).get("metadata",{}).get("keliver.engine","none"))' "$MANIFEST" 2>/dev/null)"
  [ "$rc" = 0 ] && [ "$engine" = none ] && ! grep -q 'for engine' "$DISP/build-seq.log" \
    && ok "NF2: a QuickJS 2021 build names no engine (hosts from before NF2 keep taking it)" \
    || bad "NF2: a QuickJS 2021 build's keliver.engine is '$engine'"
  # Whom the bundle is for goes into the SIGNED metadata too, and a requirement the build names is kept.
  cp "$APP/build.gradle" "$DISP/build.gradle.norequires"
  printf '\nzipline { metadata.put("keliver.requires", "later-check") }\n' >> "$APP/build.gradle"
  compile "$DISP/build-channel.log" KELIVER_TOOLS_BIN="$ROOT/scripts" KELIVER_PUBLISH_SEQUENCE=7 KELIVER_SIGNED_CHANNELS=beta,stable; rc=$?
  cp "$DISP/build.gradle.norequires" "$APP/build.gradle"
  meta="$(python3 -c 'import json,sys; m=json.load(open(sys.argv[1])).get("metadata",{}); print(m.get("keliver.channel"), m.get("keliver.requires"), m.get("keliver.sequence"))' "$MANIFEST" 2>/dev/null)"
  [ "$rc" = 0 ] && [ "$(signature_of)" = signed:true ] && [ "$meta" = "beta,stable channel,later-check 7" ] \
    && ok "KELIVER_SIGNED_CHANNELS=beta,stable: keliver.channel and keliver.requires (the build's own item kept) are in the signed metadata" \
    || bad "signed channels: rc=$rc, signature $(signature_of), metadata '$meta'"
  compile "$DISP/build-badchannel.log" KELIVER_TOOLS_BIN="$ROOT/scripts" KELIVER_SIGNED_CHANNELS=Beta; rc=$?
  [ "$rc" != 0 ] && grep -q "keliver.signedChannels must be channel names" "$DISP/build-badchannel.log" \
    && ok "a malformed signed channel fails the build" || bad "a malformed signed channel: rc=$rc"
  # NF2: a keliver.engine the modules' bytecode does not bear out fails the build.
  cp "$APP/build.gradle" "$DISP/build.gradle.noengine"
  printf '\nzipline { metadata.put("keliver.engine", "quickjs-2026") }\n' >> "$APP/build.gradle"
  compile "$DISP/build-misnamed.log" KELIVER_TOOLS_BIN="$ROOT/scripts" KELIVER_PUBLISH_SEQUENCE=7; rc=$?
  cp "$DISP/build.gradle.noengine" "$APP/build.gradle"
  [ "$rc" != 0 ] && grep -q "keliver.engine is 'quickjs-2026', but its modules were compiled for the default engine" "$DISP/build-misnamed.log" \
    && ok "NF2: a keliver.engine its modules' bytecode does not bear out fails the build" \
    || bad "NF2: a misnamed engine: rc=$rc"
  # NF2 (L3): an explicit "quickjs-2021" on QuickJS 2021 bytecode is what the publisher and hosts
  # accept, so the block accepts it too, and keeps it.
  printf '\nzipline { metadata.put("keliver.engine", "quickjs-2021") }\n' >> "$APP/build.gradle"
  compile "$DISP/build-named2021.log" KELIVER_TOOLS_BIN="$ROOT/scripts" KELIVER_PUBLISH_SEQUENCE=7; rc=$?
  cp "$DISP/build.gradle.noengine" "$APP/build.gradle"
  engine="$(python3 -c 'import json,sys; print(json.load(open(sys.argv[1])).get("metadata",{}).get("keliver.engine","none"))' "$MANIFEST" 2>/dev/null)"
  [ "$rc" = 0 ] && [ "$(signature_of)" = signed:true ] && [ "$engine" = quickjs-2021 ] \
    && ok "NF2: an explicit keliver.engine quickjs-2021 on QuickJS 2021 bytecode is accepted, kept and signed" \
    || bad "NF2: an explicit quickjs-2021: rc=$rc, engine '$engine'"
  # NF2 (H1): a fresh QuickJS 2026 compile (bytecode version 5) names no engine in its manifest; the
  # block names it. The fork's compiler is not built here, so a compile action that runs before the
  # block's (registered ahead of it) rewrites each module's BC_VERSION byte to 5, as the fork writes it.
  python3 - "$APP/build.gradle" <<'PY'
import sys
p = sys.argv[1]; s = open(p).read()
i = s.index('// ---------------------------------------------------------------------------\n// keliver: PUBLISH SIGNING')
v5 = '''// selftest: QuickJS 2026 bytecode (version 5), as the NF2 fork's compiler writes it.
tasks.withType(app.cash.zipline.gradle.ZiplineCompileTask).configureEach { t ->
  t.doLast {
    t.outputDir.get().asFile.listFiles().findAll { it.name.endsWith('.zipline') }.each { f ->
      byte[] b = f.bytes
      def buf = java.nio.ByteBuffer.wrap(b)
      int at = 12
      while (at + 8 <= b.length) {
        if (buf.getInt(at) == 1) { b[at + 8] = (byte) 5; break }
        at += 8 + buf.getInt(at + 4)
      }
      f.bytes = b
    }
  }
}
'''
open(p, 'w').write(s[:i] + v5 + s[i:])
PY
  compile "$DISP/build-v5.log" KELIVER_TOOLS_BIN="$ROOT/scripts" KELIVER_PUBLISH_SEQUENCE=7; rc=$?
  engine="$(python3 -c 'import json,sys; print(json.load(open(sys.argv[1])).get("metadata",{}).get("keliver.engine","none"))' "$MANIFEST" 2>/dev/null)"
  v5mods="$(python3 - "$APP/build/zipline/Production" <<'PY'
import os, struct, sys
d = sys.argv[1]; vs = set()
for f in os.listdir(d):
    if f.endswith('.zipline'):
        b = open(os.path.join(d, f), 'rb').read(); at = 12
        while at + 8 <= len(b):
            i, n = struct.unpack('>ii', b[at:at + 8])
            if i == 1: vs.add(b[at + 8]); break
            at += 8 + n
print(','.join(map(str, sorted(vs))))
PY
)"
  [ "$rc" = 0 ] && [ "$v5mods" = 5 ] && [ "$(signature_of)" = signed:true ] && [ "$engine" = quickjs-2026 ] \
    && grep -q 'for engine quickjs-2026' "$DISP/build-v5.log" \
    && ok "NF2: a fresh QuickJS 2026 build (version 5, no keliver.engine) is signed naming quickjs-2026, and verifies" \
    || bad "NF2: a fresh QuickJS 2026 build: rc=$rc, bytecode '$v5mods', engine '$engine' $(grep -E 'keliver: ' "$DISP/build-v5.log" | head -2 | tr '\n' ' ')"
  # And a version-5 build that names quickjs-2021 fails, as the publisher would refuse it.
  printf '\nzipline { metadata.put("keliver.engine", "quickjs-2021") }\n' >> "$APP/build.gradle"
  compile "$DISP/build-v5-misnamed.log" KELIVER_TOOLS_BIN="$ROOT/scripts" KELIVER_PUBLISH_SEQUENCE=7; rc=$?
  cp "$DISP/build.gradle.noengine" "$APP/build.gradle"
  [ "$rc" != 0 ] && grep -q "keliver.engine is 'quickjs-2021', but its modules were compiled for quickjs-2026" "$DISP/build-v5-misnamed.log" \
    && ok "NF2: a QuickJS 2026 build that names quickjs-2021 fails the build" \
    || bad "NF2: a QuickJS 2026 build named quickjs-2021: rc=$rc"
  compile "$DISP/build-seq.log" KELIVER_TOOLS_BIN="$ROOT/scripts" KELIVER_PUBLISH_SEQUENCE=7; rc=$?
  python3 - "$MANIFEST" "$T/edited.json" <<'PY'
import json, sys
m = json.load(open(sys.argv[1])); m['metadata']['keliver.sequence'] = '8'
open(sys.argv[2], 'w').write(json.dumps(m, separators=(',', ':')))
PY
  cp "$MANIFEST" "$T/signed.json"; cp "$T/edited.json" "$MANIFEST"
  [ "$(signature_of)" = signed:false ] && ok "an edited sequence (7 -> 8) no longer verifies" \
    || bad "an edited sequence still verifies: $(signature_of)"
  cp "$T/signed.json" "$MANIFEST"

  # W4.3: keliverResign, on a copy of that bundle (signed for 7), for sequence 12.
  RS="$T/resign"; rm -rf "$RS"; cp -R "$APP/build/zipline/Production" "$RS"
  rm -rf "$APP"/.gradle/*/executionHistory
  ( cd "$APP" && KELIVER_SIGNING_KEY_FILE="$STORE/keys/ed25519.priv" ./gradlew --console=plain --info keliverResign \
      -Pkeliver.resignDir="$RS" -Pkeliver.sequence=12 > "$DISP/build-resign.log" 2>&1 ); rc=$?
  BUILT="$MANIFEST"; MANIFEST="$RS/manifest.zipline.json"; got="$(signature_of)"; MANIFEST="$BUILT"
  same="$(python3 - "$BUILT" "$RS/manifest.zipline.json" "$APP/build/zipline/Production" "$RS" <<'PY'
import json, os, sys
a, b = json.load(open(sys.argv[1])), json.load(open(sys.argv[2]))
ok = all(a.get(k) == b.get(k) for k in ('modules', 'mainModuleId', 'mainFunction', 'version'))
ok = ok and {k: v for k, v in a.get('metadata', {}).items() if k != 'keliver.sequence'} == \
  {k: v for k, v in b.get('metadata', {}).items() if k != 'keliver.sequence'}
ok = ok and b['metadata'].get('keliver.sequence') == '12'
for f in os.listdir(sys.argv[3]):
    if f != 'manifest.zipline.json':
        ok = ok and open(os.path.join(sys.argv[3], f), 'rb').read() == open(os.path.join(sys.argv[4], f), 'rb').read()
print('same' if ok else 'changed')
PY
)"
  keyhits="$(key_in "$DISP/build-resign.log")"
  # Gradle records no history for a task without outputs, so what keeps the key out of
  # one is that keliverResign declares no inputs at all: checked on the block itself.
  resign_block="$(sed -n "/^tasks.register('keliverResign')/,/^}/p" "$APP/build.gradle")"
  if [ "$rc" = 0 ] && [ "$got" = signed:true ] && [ "$same" = same ] && [ "$keyhits" = absent ] \
     && [ -n "$resign_block" ] && ! printf '%s' "$resign_block" | grepq -q 'inputs\.' \
     && ! grep -q 'Task :compile' "$DISP/build-resign.log"; then
    ok "keliverResign: the copy is signed for sequence 12 and verifies; only the sequence and signature changed; nothing compiled; the key is not in the --info log, and the task declares no inputs"
  else
    bad "keliverResign: rc=$rc, signature $got, $same, key $keyhits, compiled: $(grep -c 'Task :compile' "$DISP/build-resign.log")"
  fi
  ( cd "$APP" && env -u KELIVER_SIGNING_KEY_FILE -u KELIVER_TOOLS_BIN -u KP ./gradlew --console=plain keliverResign \
      -Pkeliver.resignDir="$RS" -Pkeliver.sequence=13 > "$DISP/build-resign-nokey.log" 2>&1 ); rc=$?
  [ "$rc" != 0 ] && grep -q "cannot be signed again" "$DISP/build-resign-nokey.log" \
    && ok "keliverResign without a key fails (it never leaves the copy unsigned)" || bad "keliverResign without a key: rc=$rc"
  mkdir -p "$T/site/bundles/v1" && cp -R "$RS/." "$T/site/bundles/v1/" && echo '{}' > "$T/site/bundles/index.json"
  ( cd "$APP" && KELIVER_SIGNING_KEY_FILE="$STORE/keys/ed25519.priv" ./gradlew --console=plain keliverResign \
      -Pkeliver.resignDir="$T/site/bundles/v1" -Pkeliver.sequence=14 > "$DISP/build-resign-live.log" 2>&1 ); rc=$?
  [ "$rc" != 0 ] && grep -q "is a published bundle" "$DISP/build-resign-live.log" && cmp -s "$RS/manifest.zipline.json" "$T/site/bundles/v1/manifest.zipline.json" \
    && ok "keliverResign refuses a published bundles/v<N>/ and leaves it as it is" || bad "keliverResign on a live v<N>/: rc=$rc"
  compile "$DISP/build-badseq.log" KELIVER_TOOLS_BIN="$ROOT/scripts" KELIVER_PUBLISH_SEQUENCE=07x; rc=$?
  [ "$rc" != 0 ] && grep -q "keliver.sequence must be a positive integer" "$DISP/build-badseq.log" \
    && ok "a malformed sequence fails the build" || bad "a malformed sequence: rc=$rc"

  compile "$DISP/build-nobin.log"; rc=$?
  [ "$rc" = 0 ] && [ "$(signature_of)" = unsigned ] && grep -q 'so this bundle is UNSIGNED' "$DISP/build-nobin.log" \
    && ok "without a tools bin: the bundle compiles UNSIGNED and the build says so" \
    || bad "without a tools bin: rc=$rc, signature $(signature_of)"

  cp "$APP/build.gradle" "$DISP/build.gradle.scaffolded"
  python3 - "$APP/build.gradle" <<'PY'
import re, sys
p = sys.argv[1]; s = open(p).read()
i = s.index('\n// ---------------------------------------------------------------------------\n// keliver: PUBLISH SIGNING')
block, rest = s[i:], s[:i]
k = re.search(r'(?m)^kotlin\s*\{', rest).start()
open(p, 'w').write(rest[:k] + block.lstrip('\n') + '\n' + rest[k:])
PY
  compile "$DISP/build-moved.log" KELIVER_TOOLS_BIN="$ROOT/scripts"; rc=$?
  [ "$rc" = 0 ] && [ "$(signature_of)" = signed:true ] \
    && ok "the block moved above kotlin {}: the bundle is still signed (position no longer matters)" \
    || bad "the block moved above kotlin {}: rc=$rc, signature $(signature_of)"
  cp "$DISP/build.gradle.scaffolded" "$APP/build.gradle"

  # A malformed key fails the build, and the failure does not quote the key file.
  cp "$STORE/keys/ed25519.priv" "$DISP/priv.saved"
  ( umask 077; head -c 63 "$DISP/priv.saved" > "$STORE/keys/ed25519.priv" )
  compile "$DISP/build-badkey.log" KELIVER_TOOLS_BIN="$ROOT/scripts"; rc=$?
  bad63="$(cat "$STORE/keys/ed25519.priv")"
  if [ "$rc" != 0 ] && grep -q 'is not a 64-hex-digit Ed25519 private key' "$DISP/build-badkey.log" \
     && ! grep -qF -- "$bad63" "$DISP/build-badkey.log"; then
    ok "a malformed key fails the build without its content in the log"
  else
    bad "a malformed key: rc=$rc, or its content is in the log"
  fi
  cp "$DISP/priv.saved" "$STORE/keys/ed25519.priv"; rm -f "$DISP/priv.saved"; unset bad63

  mkdir -p "$DISP/brokenbin"
  printf '#!/bin/sh\necho "split identity" >&2\nexit 3\n' > "$DISP/brokenbin/keliver-store-path.sh"
  chmod +x "$DISP/brokenbin/keliver-store-path.sh"
  compile "$DISP/build-resolver.log" KELIVER_TOOLS_BIN="$DISP/brokenbin"; rc=$?
  [ "$rc" != 0 ] && grep -q 'keliver-store-path.sh exited 3: split identity' "$DISP/build-resolver.log" \
    && ok "a resolver that exits non-zero fails the build" || bad "a failing resolver: rc=$rc"

  ( cd "$APP" && ./gradlew --stop > /dev/null 2>&1 )
fi

if [ -s "$STORE/keys/ed25519.priv" ]; then
  grep -qF -f "$STORE/keys/ed25519.priv" "$DISP"/*/build.gradle "$DISP"/*/keliver.portal.json \
    && bad "the private key is in a scaffolded file" || ok "the private key is in no scaffolded file"
fi

echo
echo "publish-target scaffold: $pass passed, $fail failed   ($DISP)"
[ "$fail" -eq 0 ]
