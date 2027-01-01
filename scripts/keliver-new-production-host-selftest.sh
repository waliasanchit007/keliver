#!/usr/bin/env bash
#
# keliver-new-production-host-selftest — the production-host scaffolder refuses
# bad input without writing anything, and writes a complete module otherwise.
#
#   scripts/keliver-new-production-host-selftest.sh <disposable-parent> [--build]
#
# --build also compiles the scaffolded host (assembleDebug) against Maven
# Central, in a disposable Gradle home and user.home. That needs an Android SDK
# (ANDROID_HOME, or ~/Library/Android/sdk) and network access.
#
# Uses fixture apps and a fixture STORE (PORTAL_STORE, inside the run
# directory) holding a dummy key pair; the JVM's user.home is inside the run
# directory too, behind keliver_require_isolated_store, so the scaffolder's
# store lookup never reaches a real store. The dummy private key is never
# printed and exists only to prove it is refused.
set -uo pipefail
# `| grepq`: `| grep` that reads all its input. `grep -q` stops at the first match, and under pipefail the writer's SIGPIPE then reads as no match.
grepq() { local rc=0; grep "$@" || rc=$?; cat >/dev/null; return "$rc"; }
ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd -P)"
# KELIVER_PRODUCTION_HOST_SCAFFOLD runs a PACKAGED copy instead (bin/ of an
# unpacked tools bundle), which finds its templates at bin/../templates.
SCAFFOLD="${KELIVER_PRODUCTION_HOST_SCAFFOLD:-$ROOT/scripts/keliver-new-production-host.sh}"
. "$ROOT/scripts/keliver-test-isolation-guard.sh"
DISP="$(keliver_make_run_dir "${1:?usage: $0 <disposable-parent> [--build]}" prod-host)" || exit $?
BUILD=0; [ "${2:-}" = "--build" ] && BUILD=1
# As KELIVER_HOST_MANIFEST_WRITE=1: rewrites the 0.4.1 manifests (scripts/fixtures/host-0.4.1/README.md).
[ "${2:-}" = "--write-manifests" ] && KELIVER_HOST_MANIFEST_WRITE=1
pass=0; fail=0
echo "scaffolder: $SCAFFOLD"
ok()  { printf '  PASS  %s\n' "$1"; pass=$((pass+1)); }
bad() { printf '  FAIL  %s\n' "$1"; fail=$((fail+1)); }
snapshot() { ( cd "$1" && find . -type f ! -path './.gradle/*' -print0 | sort -z | xargs -0 shasum -a 256 ) 2>/dev/null; }

APP="$DISP/demo"
mkdir -p "$APP/src/jsMain/kotlin/screens" "$APP/src/jsMain/kotlin/logic"
printf '{ "screensDir": "src/jsMain/kotlin/screens", "appRuntime": { "keliverVersion": "0.4.1", "widgetVersion": 1 } }\n' > "$APP/keliver.portal.json"
printf "rootProject.name = 'demo'\n" > "$APP/settings.gradle"
printf 'package com.example.demo.screens\n\nfun HomeScreen() {}\n' > "$APP/src/jsMain/kotlin/screens/home.kt"
# The Gradle the template's AGP runs on, not this repo's (templates/app-wrapper).
bash "$ROOT/scripts/keliver-app-wrapper.sh" "$APP"
STORE="$DISP/store"; mkdir -p "$STORE/keys" "$DISP/home"
KEY="$STORE/keys/ed25519.pub"; printf '%s\n' "$(printf 'ab%.0s' $(seq 1 32))" > "$KEY"
PRIV="$STORE/keys/ed25519.priv"; ( umask 077; printf '%s' "$(printf 'cd%.0s' $(seq 1 32))" > "$PRIV" )
BADKEY="$DISP/bad.pub"; printf 'not-a-key\n' > "$BADKEY"
RENAMED="$DISP/looks-public.key"; cp "$PRIV" "$RENAMED"
LINKED="$DISP/looks.pub"; ln -s "$PRIV" "$LINKED"
OTHER="$DISP/other.pub"; printf '%s\n' "$(printf 'ef%.0s' $(seq 1 32))" > "$OTHER"
SERVER=http://10.0.2.2:8077
export JAVA_TOOL_OPTIONS="-Duser.home=$DISP/home" PORTAL_STORE="$STORE"
[ -z "${JAVA_HOME:-}" ] && [ -x /usr/libexec/java_home ] && export JAVA_HOME="$(/usr/libexec/java_home -v 17)"
keliver_require_isolated_store "$DISP" "$APP" > /dev/null || { echo "isolation guard refused" >&2; exit 2; }

refuses() { # <label> <expected message fragment> <args...>
  local label="$1" want="$2"; shift 2
  local before after out rc
  before="$(snapshot "$APP")"
  out="$( cd "$APP" && "$SCAFFOLD" "$@" 2>&1 )"; rc=$?
  after="$(snapshot "$APP")"
  if [ "$rc" != 0 ] && printf '%s' "$out" | grepq -q -- "$want" && [ "$before" = "$after" ]; then
    ok "refuses $label, and the app is byte-identical"
  else
    bad "$label: rc=$rc, changed=$([ "$before" = "$after" ] && echo no || echo YES), output: $(printf '%s' "$out" | head -2 | tr '\n' ' ')"
  fi
}

echo "=== refusals"
refuses "without --bundle-server"          "bundle-server is required" --public-key-file "$KEY"
refuses "a non-URL bundle server"          "must be an http"          --bundle-server "10.0.2.2:8077" --public-key-file "$KEY"
refuses "a bundle server with a quote"     "must be an http"          --bundle-server "http://x\"y" --public-key-file "$KEY"
refuses "a non-URL API base"               "api-base-url must be"     --bundle-server "$SERVER" --api-base-url "ftp://x" --public-key-file "$KEY"
refuses "a malformed channel (W4.4)"       "channel must be"          --bundle-server "$SERVER" --channel "Beta" --public-key-file "$KEY"
refuses "a malformed application id"       "application-id must"      --bundle-server "$SERVER" --application-id "demo" --public-key-file "$KEY"
refuses "a key file that is not a key"     "not a 64-hex-digit"       --bundle-server "$SERVER" --public-key-file "$BADKEY"
refuses "a PRIVATE key file"               "refusing a private key"   --bundle-server "$SERVER" --public-key-file "$PRIV"
refuses "a .pub symlink to the private key" "refusing a private key"  --bundle-server "$SERVER" --public-key-file "$LINKED"
refuses "the private key renamed .key"     "is not this app's public key" --bundle-server "$SERVER" --public-key-file "$RENAMED"
refuses "another app's public key"         "is not this app's public key" --bundle-server "$SERVER" --public-key-file "$OTHER"
refuses "another key, naming --production-key" "pass it with --production-key" --bundle-server "$SERVER" --public-key-file "$OTHER"
refuses "--production-key with --public-key-file" "pass one of them"  --bundle-server "$SERVER" --production-key "$OTHER" --public-key-file "$KEY"
refuses "a private key as --production-key" "refusing a private key"  --bundle-server "$SERVER" --production-key "$PRIV"
refuses "a .pub symlink to a private key as --production-key" "refusing a private key" --bundle-server "$SERVER" --production-key "$LINKED"
refuses "the store's private key renamed, as --production-key" "refusing a private key" --bundle-server "$SERVER" --production-key "$RENAMED"
PAIR="$DISP/pair"; mkdir -p "$PAIR"; ( umask 077; printf '%s' "$(printf '12%.0s' $(seq 1 32))" > "$PAIR/ed25519.priv" ); cp "$PAIR/ed25519.priv" "$PAIR/ed25519.pub"
refuses "a pair whose .pub holds its private key, as --production-key" "refusing a private key" --bundle-server "$SERVER" --production-key "$PAIR/ed25519.pub"
refuses "the development key as --production-key" "is this app's DEVELOPMENT key" --bundle-server "$SERVER" --production-key "$KEY"
refuses "a malformed --production-key"     "not a 64-hex-digit"       --bundle-server "$SERVER" --production-key "$BADKEY"
refuses "a bundle server with a query"     "without a query"          --bundle-server "$SERVER/?x=1" --public-key-file "$KEY"
refuses "a non-ASCII bundle server"        "plain ASCII"              --bundle-server "http://bündel.example" --public-key-file "$KEY"
refuses "a value holding a placeholder"    "which the templates use as placeholders" --bundle-server "http://h:8077/@@NAME@@" --public-key-file "$KEY"
KELIVER_HOST_KOTLIN_VERSION="1'x" refuses "a hostile version override" "not a version" --bundle-server "$SERVER" --public-key-file "$KEY"
refuses "a missing key file"               "no such file"             --bundle-server "$SERVER" --public-key-file "$DISP/nope.pub"
# An unprefixed KOTLIN_VERSION (common on CI images) must not change the build.
export KOTLIN_VERSION=1.9.0
refuses "an unknown option"                "unknown option"           --bundle-server "$SERVER" --frobnicate
mv "$APP/settings.gradle" "$APP/s.gradle"
out="$( cd "$APP" && "$SCAFFOLD" --bundle-server "$SERVER" --public-key-file "$KEY" 2>&1 )"; rc=$?
[ "$rc" = 0 ] && [ -d "$APP/host-android" ] && ok "no settings.gradle: still scaffolds (named after the directory), no silent exit" \
  || bad "no settings.gradle: rc=$rc $(printf '%s' "$out" | tail -1)"
rm -rf "$APP/host-android"; mv "$APP/s.gradle" "$APP/settings.gradle"
mv "$APP/keliver.portal.json" "$APP/k.json"
refuses "outside an app root"              "no keliver.portal.json"   --bundle-server "$SERVER" --public-key-file "$KEY"
mv "$APP/k.json" "$APP/keliver.portal.json"
# L3 (review of #299): the app's Keliver version picks the whole toolchain, so a keliver.portal.json
# that cannot be read or parsed, or names none, is refused instead of read as 0.4.1.
cp "$APP/keliver.portal.json" "$DISP/portal.json.good"
printf '{ "screensDir": "src/jsMain/kotlin/screens", \n' > "$APP/keliver.portal.json"
refuses "a keliver.portal.json that does not parse (L3)" "keliver.portal.json cannot be read or parsed" --bundle-server "$SERVER" --public-key-file "$KEY"
printf '{ "screensDir": "src/jsMain/kotlin/screens" }\n' > "$APP/keliver.portal.json"
refuses "a keliver.portal.json without appRuntime (L3)" "names no appRuntime.keliverVersion" --bundle-server "$SERVER" --public-key-file "$KEY"
printf '{ "screensDir": "src/jsMain/kotlin/screens", "appRuntime": { "widgetVersion": 1, "keliverVersion": " " } }\n' > "$APP/keliver.portal.json"
refuses "an empty appRuntime.keliverVersion (L3)" "names no appRuntime.keliverVersion" --bundle-server "$SERVER" --public-key-file "$KEY"
out="$( cd "$APP" && KELIVER_HOST_KELIVER_VERSION=0.4.1 "$SCAFFOLD" --bundle-server "$SERVER" --public-key-file "$KEY" 2>&1 )"; rc=$?
[ "$rc" = 0 ] && printf '%s' "$out" | grepq -q "^  Keliver          0.4.1 (the 0.4 line: app.cash.zipline 1.22.0, Kotlin 2.2.0, AGP 8.12.0, compileSdk 35)$" \
  && ok "L3: KELIVER_HOST_KELIVER_VERSION stands in for a missing appRuntime.keliverVersion, and the summary names the version and its line" \
  || bad "L3: KELIVER_HOST_KELIVER_VERSION without appRuntime (rc=$rc): $(printf '%s' "$out" | head -2 | tr '\n' ' ')"
rm -rf "$APP/host-android"; cp "$DISP/portal.json.good" "$APP/keliver.portal.json"
# M1 (review of #299): a Keliver version past the newest line this bundle knows is refused.
KELIVER_HOST_KELIVER_VERSION=0.6.0 refuses "Keliver 0.6.0, past the newest known line (M1)" "knows Keliver lines up to 0.5; Keliver 0.6.0 needs a newer tools bundle" --bundle-server "$SERVER" --public-key-file "$KEY"
KELIVER_HOST_KELIVER_VERSION=1.0.0 refuses "Keliver 1.0.0 (M1)" "knows Keliver lines up to 0.5" --bundle-server "$SERVER" --public-key-file "$KEY"
printf 'package elsewhere\n\nfun OtherScreen() {}\n' > "$APP/src/jsMain/kotlin/screens/other.kt"
refuses "screens in two packages"          "must all declare one"     --bundle-server "$SERVER" --public-key-file "$KEY"
rm "$APP/src/jsMain/kotlin/screens/other.kt"

echo "=== a successful scaffold (the key from the store, by default)"
out="$( cd "$APP" && "$SCAFFOLD" --bundle-server "$SERVER" --api-base-url "https://api.example.com/v1" 2>&1 )"; rc=$?
[ "$rc" = 0 ] && ok "scaffolded (exit 0)" || { bad "scaffold failed: $out"; }
key_advice() { # <output> <label>: the development key warned about, and a production key the first next step
  grep -q "^warning: the RELEASE build of this host trusts this app's DEVELOPMENT key" <<< "$1" \
    && grep -A1 '^next' <<< "$1" | tail -1 | grepq -q 'a production key of its own: keliver-publish --new-signing-key' \
    && ok "$2: warns that the release build trusts the development key; a production key is the first next step" \
    || bad "$2: no development-key warning, or a production key is not the first next step"
}
key_advice "$out" "the scaffold"
printf '%s' "$out" | grepq -q "matches this app's store" && ok "the key was checked against this app's store" || bad "no store match in: $out"
H="$APP/host-android"
missing=0
for f in settings.gradle build.gradle gradle.properties .gitignore src/main/AndroidManifest.xml \
         src/main/assets/keliver/portal_ed25519.pub \
         src/main/kotlin/com/example/demo/host/MainActivity.kt \
         src/main/kotlin/com/example/demo/host/HostApp.kt \
         src/main/kotlin/com/example/demo/host/KeliverHost.kt \
         src/main/kotlin/com/example/demo/host/KeliverScreen.kt \
         src/main/kotlin/com/example/demo/host/ProductionTrust.kt \
         src/main/kotlin/com/example/demo/host/AndroidSqlHost.kt \
         src/main/kotlin/com/example/demo/host/OkHttpHostHttp.kt \
         src/main/kotlin/com/example/demo/host/GuestContract.kt \
         src/main/kotlin/com/example/demo/host/BundleIndex.kt; do
  [ -f "$H/$f" ] || { bad "missing $f"; missing=1; }
done
[ "$missing" = 0 ] && ok "every expected file is there"
m="$(stat -c %a "$H" 2>/dev/null || stat -f %Lp "$H")"; [ "$m" = 755 ] && ok "host-android/ is 755" || bad "host-android/ is $m"
grep -q "version '2.2.0'" "$H/build.gradle" && ! grep -q "1.9.0" "$H/build.gradle" \
  && ok "an unprefixed KOTLIN_VERSION in the environment does not change the build" || bad "KOTLIN_VERSION leaked into the build"
unset KOTLIN_VERSION
grep -rl '@@' "$H" >/dev/null 2>&1 && bad "an unsubstituted @@placeholder@@ remains" || ok "no placeholder left"
cmp -s <(tr -d '[:space:]' < "$KEY") <(tr -d '[:space:]' < "$H/src/main/assets/keliver/portal_ed25519.pub") \
  && ok "the embedded key is the given public key" || bad "the embedded key differs"
grep -q "applicationId 'com.example.demo.host'" "$H/build.gradle" && grep -q "namespace 'com.example.demo.host'" "$H/build.gradle" \
  && ok "package and application id default to <app package>.host" || bad "package/application id"
grep -q "^keliver.bundleServer=$SERVER$" "$H/gradle.properties" && grep -q "^keliver.apiBaseUrl=https://api.example.com/v1$" "$H/gradle.properties" \
  && ok "the servers are recorded in gradle.properties" || bad "gradle.properties servers"
grep -v '^[[:space:]]*//' "$H/settings.gradle" "$H/build.gradle" | grepq -q "mavenLocal\|includeBuild\|project(\|maven {" && bad "the host build reaches beyond Maven Central/Google" \
  || ok "the host build uses only Maven Central, Google and the plugin portal"
grep -q "NO_SIGNATURE_CHECKS\|DevelopmentUnsigned\|10\.0\.2\.2\|http-replay" "$H"/src/main/kotlin/com/example/demo/host/*.kt \
  && bad "the host sources carry a development path, an emulator address or the replay fixture" \
  || ok "no development path, emulator address or replay fixture in the sources"
# W3: the lookup reads bundles/index.json, holds the manifest to its sha256,
# and falls back to the relay's bundles/latest only on a 404.
M="$H/src/main/kotlin/com/example/demo/host/KeliverHost.kt"
# W2: the host logic lives in KeliverHost, owned by the Application; the activity
# only shows KeliverScreen, so a rotation recreates the screen, not the host.
A="$H/src/main/kotlin/com/example/demo/host/MainActivity.kt"
grep -q 'android:name=".HostApp"' "$H/src/main/AndroidManifest.xml" \
  && grep -q 'KeliverHost.create(this)' "$H/src/main/kotlin/com/example/demo/host/HostApp.kt" \
  && grep -q 'KeliverScreen((application as HostApp).keliver' "$A" && ! grep -q 'lifecycleScope\|TreehouseAppFactory\|pickFromIndex' "$A" \
  && grep -q 'appScope = scope' "$M" && grep -q 'compareAndSet(false, true)' "$M" \
  && ok "W2: the Application owns one KeliverHost (its own scope, started once); MainActivity only shows KeliverScreen" \
  || bad "W2: the host is not owned by the Application"
# M3: the code load starts at host start (right after the lookup), not at the first screen.
# (A PARALLEL start's state waits for its lookup; its code load starts there all the same.)
grep -A2 '^    if (!held) makeTheHosts()$' "$M" | grepq -q '^    app.start()$' \
  && ok "M3: the code load starts when the host starts, not when the first screen asks" \
  || bad "M3: the host does not start the code load at host start"
grep -q 'addPathSegments("bundles/index.json")' "$M" && grep -q 'response.code == 404' "$M" \
  && grep -q 'ManifestPinningHttpClient(BoundedZiplineHttpClient(okhttp), latest.manifestUrl, latest.manifestSha256, floor, crash, hostEngine, indexSequence = latest.sequence, audience = audience)' "$M" \
  && ok "the lookup reads bundles/index.json, pins the manifest's sha256 with its sequence, and falls back only on a 404" \
  || bad "the host does not look up through bundles/index.json"
# What the bundle server may send: every Zipline download goes through the bounded client (bytes after gzip), and the
# shared pinning client holds each to its time and a manifest to less.
! grep -q 'asZiplineHttpClient' "$M" && [ "$(grep -c 'ManifestPinningHttpClient(BoundedZiplineHttpClient(okhttp), ' "$M")" = 4 ] \
  && grep -q 'if (now > maxBytes) throw IOException(tooLarge(url, maxBytes))' "${M%/*}/BundleDownloads.kt" \
  && grep -q 'if (arriving?.add(now - held) == false) throw IOException(loadTooLarge(url))' "${M%/*}/BundleDownloads.kt" \
  && grep -q 'withTimeoutOrNull(budget) { counted(url, requestHeaders) }' "${M%/*}/BundleIndex.kt" \
  && grep -q '^internal const val MAX_DOWNLOAD_BYTES = 8L shl 20$' "${M%/*}/BundleIndex.kt" && grep -q '^internal const val MAX_LOAD_BYTES = 16L shl 20$' "${M%/*}/BundleIndex.kt" \
  && grep -q '^    if (fallback != null) ziplineHttp.limitLoad()$' "$M" && grep -q '^        ziplineHttp.pinFallback(fallback)$' "$M" &&grep -q '^            ziplineHttp.loadDone()$' "$M" \
  && grep -q 'if (body.size > MAX_MANIFEST_BYTES)' "${M%/*}/BundleIndex.kt" \
  && [ -f "$H/src/test/kotlin/com/example/demo/host/BundleDownloadsTest.kt" ] \
  && ok "a bundle's downloads are bounded in decoded bytes and in time; their tests are scaffolded" \
  || bad "a bundle's downloads are not bounded"
# What it sent is parsed in one place only, after its depth was checked: a parser may recurse once per level.
grep -A1 '^  jsonDepthProblem(json)?.let { throw IOException(it) }$' "${M%/*}/BundleIndex.kt" | grepq -q '^  return Json.parseToJsonElement(json)$' \
  && [ "$(cat "${M%/*}"/*.kt | grep -c 'parseToJsonElement')" = 1 ] && grep -q 'val path = parseServed(body)' "$M" \
  && ok "an index or manifest nested too deep is refused before it is parsed" || bad "the bundle server's JSON is parsed at any depth"
# W4.2: the rollback floor is read per key, guards the network load and the cache
# start, and rises only from a verified successful load.
grep -q 'getLong(floorKey(cacheName), 0L)' "$M" && grep -q 'AcceptCachedBundle(floor, crash, servedBridges, hostEngine, audience, expected = prefs.recordedSequence(cacheName))' "$M" \
  && grep -q 'ManifestPinningHttpClient(BoundedZiplineHttpClient(okhttp), lastGood, null, floor, crash, hostEngine, audience = audience)' "$M" \
  && grep -q 'putLong(floorKey(it), sequence)' "$M" && grep -q 'prefs.raiseFloor(floorNames, sequence)' "$M" \
  && grep -q 'edit().apply { lower.forEach { putLong(floorKey(it), sequence) } }.commit()' "$M" \
  && grep -q 'floorAcross(cacheNames.map { floor(it) })' "$M" && grep -q 'val floor = { prefs.floor(floorNames) }' "$M" \
  && grep -q 'prefs.raiseFloor(floorNames, floor())' "$M" \
  && grep -q 'manifestSequence(manifest.metadata)' "$M" && grep -q 'sequence?.let(onSequence)' "$M" \
  && ok "W4.2: the rollback floor guards the network load, the cache start and its network fallback, and rises (committed) after a load" \
  || bad "W4.2: the rollback floor is not wired"
# Which signed bundles this build is for: its lowest sequence and channel (keliver.minSequence, keliver.channel) and the
# signed keliver.channel and keliver.requires, on the network, a cache start and the kept copy; refused is unloadable.
B="${M%/*}/BundleIndex.kt"
grep -q '^keliver.minSequence=$' "$H/gradle.properties" && grep -q "buildConfigField 'long', 'KELIVER_MIN_SEQUENCE', " "$H/build.gradle" \
  && [ "$(grep -c "buildConfigField 'long', 'KELIVER_MIN_SEQUENCE', '0L'" "$H/build.gradle")" = 1 ] \
  && grep -q 'minSequence: Long = buildValue(context, BuildConfig.KELIVER_MIN_SEQUENCE, BuildConfig.KELIVER_RELEASE_MIN_SEQUENCE),' "$M" \
  && grep -q "buildConfigField 'long', 'KELIVER_RELEASE_MIN_SEQUENCE', " "$H/build.gradle" \
  && grep -q 'publicKeyHex = buildValue(context, BuildConfig.KELIVER_PUBLIC_KEY_HEX, BuildConfig.KELIVER_RELEASE_PUBLIC_KEY_HEX)' "$M" \
  && grep -q 'private val audience = BundleAudience(config.channel, config.minSequence)' "$M" \
  && [ "$(grep -c 'audienceProblem(manifestMetadata(' "$B")" = 3 ] && grep -q '  ?: audienceProblem(metadata, audience)' "$B" \
  && grep -q '"channel refused:" in reason || "requires refused:" in reason' "$M" \
  && ok "the build's lowest sequence, the signed channel and the signed requirements are held to on every path" \
  || bad "the build's lowest sequence, the signed channel or the signed requirements are not wired"
grep -q 'keliver.minSequence is 0 (gradle.properties)' "$H/build.gradle" && grep -q 'dependsOn checkReleaseUrls, sayMinSequence }$' "$H/build.gradle" \
  && grep -q 'did you mean keliver.minSequence?' "$H/build.gradle" \
  && grep -q '^echo "  before each store release: keliver.minSequence in host-android/gradle.properties = ' "$SCAFFOLD" \
  && ok "each non-debug build says its lowest sequence and warns at 0; a misspelled name is refused; the next steps name it" \
  || bad "a lowest sequence of 0 is silent"
# The guest's database is out of the app's backups, with one switch.
grep -q '^keliver.backupGuestDatabase=$' "$H/gradle.properties" \
  && grep -q "buildConfigField 'boolean', 'KELIVER_BACKUP_GUEST_DATABASE', backupGuestDatabase ?: 'false'" "$H/build.gradle" \
  && grep -q 'notBackedUp = File(context.noBackupFilesDir, "keliver/portal-app.db"),' "${M%/*}/AndroidSqlHost.kt" \
  && grep -q 'backUp = BuildConfig.KELIVER_BACKUP_GUEST_DATABASE,' "${M%/*}/AndroidSqlHost.kt" \
  && [ -f "$H/src/test/kotlin/com/example/demo/host/GuestDatabaseTest.kt" ] \
  && ok "the guest's database is kept out of backups unless keliver.backupGuestDatabase says otherwise; its tests are scaffolded" \
  || bad "the guest's database is not kept out of backups"
# The guest's SQL stays in that database: checked before a statement runs, and a batch before its transaction.
grep -A1 '^  override suspend fun execute(' "${M%/*}/AndroidSqlHost.kt" | grepq -q '^    checkStatement(sql)$' \
  && grep -A1 '^  override suspend fun executeBatch(' "${M%/*}/AndroidSqlHost.kt" | grepq -q '^    statements.forEach { checkStatement(it.sql) }' \
  && grep -A2 '^  private fun checkStatement(sql: String) {$' "${M%/*}/AndroidSqlHost.kt" | tr '\n' ' ' | grepq -q '    checkGuestSql(sql)     val word = when (DatabaseUtils.getSqlStatementType(' \
  && grep -q '^internal fun checkGuestSql(sql: String) {$' "${M%/*}/GuestSql.kt" && [ -f "$H/src/test/kotlin/com/example/demo/host/GuestSqlTest.kt" ] \
  && ok "the guest's SQL is held to its own database, alone and in a batch; the check's tests are scaffolded" \
  || bad "the guest's SQL is not held to its own database"
# A release log names a guest's exception, never its text or its stack; a refused bundle's category; and no URL or
# server's answer: KeliverHost.kt logs through its own Log, never android.util.Log.
grep -q '^  private fun line(text: String) = urlsForLog(text, BuildConfig.DEBUG)$' "$M" && ! grep -q '^import android.util.Log$' "$M" \
  && grep -q 'logFailure("codeLoadFailed", exception, loadFailureForLog(exception, BuildConfig.DEBUG))' "$M" \
  && grep -q 'logFailure("uncaughtException", exception, guestFailureForLog(exception, BuildConfig.DEBUG))' "$M" \
  && grep -q 'Log.e(TAG, "cached bundle refused: ${refusalForLog(problem, BuildConfig.DEBUG)}")' "$M" \
  && [ "$(grep -c 'logFailure("' "$M")" = 2 ] && grep -q 'if (BuildConfig.DEBUG) Log.e(TAG, text, exception) else Log.e(TAG, text)' "$M" \
  && ! grep -qE 'Log\.[a-z]\(.*exception\.message|did not load \(\$reason\)|threw: \$\{it\.message\}' "$M" \
  && ok "a release build's log names an exception's class and a reason word only" || bad "a release build's log can carry an exception's text"
# B4: the bridge check runs where the floor's does: on the cache start (the network load's is
# inside ManifestPinningHttpClient, in BundleIndex.kt), and a refused manifest is unloadable.
grep -A20 '^private class AcceptCachedBundle' "$M" | grepq -q 'cachedManifestProblem(manifest.metadata, floor(), crash, bridges, engine, audience = audience, expected = expected())' \
  && grep -q 'manifestBridgeProblem(metadata\[BRIDGES_METADATA_KEY\], bridges)' "$(dirname "$M")/BundleIndex.kt" \
  && grep -q '"bridge refused:" in reason' "$M" \
  && grep -q 'manifestBridgeProblem(manifestBridges(json), bridges())' "$(dirname "$M")/BundleIndex.kt" \
  && ok "B4: the bridge check guards the network load and the cache start, and a refused manifest is unloadable" \
  || bad "B4: the bridge check is not wired"
# B5: the app's bridges are declared in KeliverConfig (checked there); the host gates on its own
# list in every lookup, manifest and cache check (no process-wide one), binds them before its own
# services, and checks what each bound through the code load's listener.
grep -q '  bridges: List<KeliverBridgeBinding> = emptyList(),' "$M" && grep -q '  val bridges: List<KeliverBridgeBinding> = bridges.toList()' "$M" \
  && grep -q 'servedBridgesOf(bridges.map { it.declared })' "$M" \
  && grep -q 'private val servedBridges: Map<String, HostBridge> = servedBridgesOf(config.bridges.map { it.declared })' "$M" \
  && [ "$(grep -c 'HostFacts(' "$M")" = "$(grep -cE 'HostFacts\(.*, servedBridges[,)]' "$M")" ] \
  && [ "$(grep -c 'ManifestPinningHttpClient(' "$M")" = "$(grep -c 'ManifestPinningHttpClient(.*) { servedBridges }' "$M")" ] \
  && [ "$(grep -c 'AcceptCachedBundle(floor' "$M")" = "$(grep -cE 'AcceptCachedBundle\(floor, crash, servedBridges, hostEngine, audience, expected = (prefs\.recordedSequence\(cacheName\)|\{ [a-z]+\.sequence \})\)' "$M")" ] \
  && ! grep -q 'ServedBridges' "$M" "$(dirname "$M")/BundleIndex.kt" \
  && grep -A10 'override suspend fun bindServices' "$M" | grepq -q 'bindAppBridges(config.bridges, bridgeBinds, ::bridgeDebugLog, { load?.isCancelled == true })' \
  && grep -A10 'override suspend fun bindServices' "$M" | grepq -q 'KeliverBridgeScope(zipline, main, ::bridgeDebugLog)' \
  && [ "$(grep -A12 'override suspend fun bindServices' "$M" | grep -n 'bindAppBridges' | cut -d: -f1)" -lt "$(grep -A12 'override suspend fun bindServices' "$M" | grep -n 'zipline.bind<HostSqlDriver>' | cut -d: -f1)" ] \
  && grep -A1 'override fun bindService(name: String, service: ZiplineService) {' "$M" | grepq -q 'if (fence.live) bridgeBinds.bound(name)' \
  && grep -q '    val bridgeBinds = BridgeBindRecorder()' "$M" \
  && grep -q 'if (BuildConfig.DEBUG) Log.w(TAG, "bridge: $message")' "$M" \
  && [ -f "$(dirname "$M")/Bridges.kt" ] && grep -q 'internal fun bindAppBridges(' "$(dirname "$M")/Bridges.kt" \
  && [ -f "$H/src/test/kotlin/com/example/demo/host/KeliverBridgesTest.kt" ] \
  && ok "B5: the app's bridges are checked in KeliverConfig, gated on per host, bound before the host's services and checked as bound" \
  || bad "B5: the app's bridges are not wired"
# NF4: the app's declared first requests go out from run() (the Application's start), through the
# one HostHttp every app binds.
grep -q 'if (apiBase != null) hostHttp(okhttp, apiBase).startPrefetch(scope)' "$M" \
  && grep -A16 'override suspend fun bindServices' "$M" | grepq -q 'val hostHttp = hostHttp(okhttp, apiBase)' \
  && grep -q 'prefetch: List<KeliverPrefetch> = emptyList(),' "$M" \
  && [ -f "$(dirname "$M")/HostPrefetch.kt" ] && [ -f "$H/src/test/kotlin/com/example/demo/host/HostPrefetchTest.kt" ] \
  && [ -f "$H/src/test/kotlin/com/example/demo/host/HostPrefetchRaceTest.kt" ] \
  && ok "NF4: KeliverConfig.prefetch is sent at start and taken by the guests' one HostHttp" \
  || bad "NF4: the first request's prefetch is not wired"
# NF4 review (#269): sent only at a start toward a screen (the first activity's creation), dropped
# by any non-GET and by discardPrefetched(), kept 5 s from the answer, waited for at most 1 s.
grep -q '    watchForUiStart()' "$M" && grep -q 'app.registerActivityLifecycleCallbacks(object' "$M" \
  && grep -q 'override fun onActivityPreCreated(activity: android.app.Activity, savedInstanceState: Bundle?) = uiStarting()' "$M" \
  && grep -q '  fun discardPrefetched() {' "$M" \
  && grep -q 'prefetched.discard("a ${request.method.uppercase()} went through HostHttp")' "${M%/*}/OkHttpHostHttp.kt" \
  && grep -q 'const val DEFAULT_PREFETCH_MAX_AGE_MILLIS = 5_000L' "${M%/*}/HostPrefetch.kt" \
  && grep -q 'withTimeoutOrNull(maxWaitMillis) { pending.await() }' "${M%/*}/HostPrefetch.kt" \
  && grep -q 'restore your session BEFORE keliver.start()' "${M%/*}/HostApp.kt" \
  && ok "NF4: the prefetch goes out only toward a screen, is dropped on a change or sign-out, and is waited for at most 1 s" \
  || bad "NF4: the prefetch's start, discard or wait bound is not wired"
# W4.4: the host takes one channel besides stable, stable by default.
grep -q '^keliver.channel=stable$' "$H/gradle.properties" && grep -q "buildConfigField 'String', 'KELIVER_CHANNEL'" "$H/build.gradle" \
  && grep -q 'channel = BuildConfig.KELIVER_CHANNEL' "$M" && grep -q 'pickFromIndex(body, capabilities, channel = config.channel' "$M" \
  && ok "W4.4: the channel defaults to stable and selects the index entries" || bad "W4.4: the channel is not wired"
# Updates: keliver.updates empty by default, so a debug build listens for
# publishes while a screen shows (live) and every other build type checks at the
# next launch; live outside debug is on-resume; a debug build also checks on adb's word.
grep -q '^keliver.updates=$' "$H/gradle.properties" \
  && grep -q "buildConfigField 'String', 'KELIVER_UPDATES', \"\\\\\"\${updatesOutsideDebug ?: 'next-launch'}" "$H/build.gradle" \
  && grep -q "buildConfigField 'String', 'KELIVER_UPDATES', \"\\\\\"\${updates ?: 'live'}" "$H/build.gradle" \
  && grep -q "def updatesOutsideDebug = updates == 'live' ? 'on-resume' : updates" "$H/build.gradle" \
  && grep -q '"android.permission.DUMP", null, ContextCompat.RECEIVER_EXPORTED' "$M" && grep -q 'if (!BuildConfig.DEBUG) return$' "$M" \
  && grep -q 'addPathSegments("bundles/events")' "$M" && grep -q 'host.screenShown()' "${M%/*}/KeliverScreen.kt" \
  && ok "updates: live in debug builds (listening to /bundles/events while a screen shows), next-launch otherwise; a debug-only check-now receiver that needs DUMP" \
  || bad "updates: the debug default, the live listener or the check-now receiver is not wired"
# Host kit (adoption item 3, K1): a typed status, a fallback hook, and no developer text in a
# release build's screen.
S="${M%/*}/KeliverScreen.kt"
grep -q 'data object Loading : KeliverHostState' "$M" && grep -q 'data class Unavailable(val outcome: String, val reason: String, val title: String, val message: String, val attempt: Int = 0) : KeliverHostState' "$M" \
  && grep -q 'title, message, unavailableAttempts.incrementAndGet())' "$M" \
  && ! grep -q 'KeliverHostState.Message' "$M" "$S" && ! grep -q 'mutableState.value = KeliverHostState.Message' "$M" \
  && grep -q 'onUnavailable: ((KeliverHostState.Unavailable) -> Unit)? = null' "$S" && grep -q 'if (host.state.value == s) latest?.invoke(s)' "$S" \
  && grep -q 'BuildConfig.DEBUG && (this.context.applicationInfo.flags and android.content.pm.ApplicationInfo.FLAG_DEBUGGABLE) != 0' "$M" \
  && ! grep -q 'BuildConfig.DEBUG' "$S" && grep -q 'if (host.showsDeveloperText) MessageScreen(state.title, state.message, tryAgain)' "$S" \
  && grep -q 'var onUnavailable: ((KeliverHostState.Unavailable) -> Unit)? by mutableStateOf(null)' "$S" \
  && ok "host kit: state is Loading, Unavailable(outcome, reason, …) or Running; KeliverScreen/KeliverView call onUnavailable; a release build shows no host text" \
  || bad "host kit: the typed state, the onUnavailable hook or the release text policy is not wired"
# The first start, when the server cannot be reached at once: with nothing cached, a lookup request
# that got no answer is asked again within the lookup's budget (StartPolicy.kt's lookupAgainAfter,
# tested in StartPolicyTest); "No bundle" and "not loaded" are tried again when a screen comes back to
# the front, and the default unavailable screen offers Try again for them (and only for them).
grep -q 'nothingCached, deadline, { SystemClock.elapsedRealtime() }, { Thread.sleep(it) }, { noActiveNetwork() }, { lookupStalled(it) },' "$M" \
  && grep -q 'onIndex = { recordStartOverride(prefs, cacheName, it) }, nothingCached = lastGood == null && back == null)' "$M" \
  && grep -q 'onIndex = { recordStartOverride(s.lookup.prefs, s.lookup.cacheName, it) })' "$M" \
  && [ "$(grep -c 'facts) { recordStartOverride' "$M")" = 0 ] \
  && grep -q 'lookupAgainAfter(nothingCached, deadline - now(), askedAgain = asked - 1) ?: throw e' "${M%/*}/StartPolicy.kt" \
  && grep -A6 '^  fun screenShown() {' "$M" | grepq -q '(mutableState.value as? KeliverHostState.Unavailable)?.canTryAgain == true) start()' \
  && grep -q 'val canTryAgain: Boolean get() = outcome == "no-bundle" || outcome == "not-loaded"$' "$M" && grep -q 'scope.launch { tryNotLoadedAgain() }' "$M" \
  && grep -q 'val tryAgain = if (state.canTryAgain) ({ host.start() }) else null' "$S" \
  && grep -q 'TextButton(onClick = tryAgain) { Text(text = "Try again") }' "$S" \
  && ok "first start: nothing cached, the lookup asks again within its budget; No bundle and not loaded retry on return to the front and on Try again" \
  || bad "first start: the lookup's second ask, the return-to-front retry or Try again is not wired"
# Host kit K1, screen-failed: code that throws while a screen shows it is reported, and that
# screen draws its unavailable slot and calls its onUnavailable (Treehouse's crashed widget).
grep -q 'dynamicContentWidgetFactory = failureWidgets' "${M%/*}/KeliverScreen.kt" \
  && grep -q 'if (failed == null) failed = host.screenFailed(uncaughtException)' "${M%/*}/KeliverScreen.kt" \
  && grep -q 'report("screen-failed", running?.sequence' "$M" && grep -q 'outcome == "screen-failed" -> "exception"' "${M%/*}/BundleIndex.kt" \
  && ok "host kit: a screen whose code throws reports screen-failed, calls onUnavailable and draws its unavailable slot" \
  || bad "host kit: screen-failed is not wired"
# Host kit K1, routes and close: a route keeps only the app's allowed query keys, a new route
# relaunches the guest, a guest from before K1 still opens (launch()), and closeScreen reaches
# the app's onClose (by default the activity finishes; a late close closes nothing); the
# activity takes a re-delivered intent's route.
S="${M%/*}/KeliverScreen.kt"
grep -q 'fun launchRoute(route: String, screen: KeliverScreenHost): ZiplineTreehouseUi' "${M%/*}/GuestContract.kt" \
  && grep -q '^import dev.keliver.hostkit.KeliverScreenHost$' "${M%/*}/GuestContract.kt" \
  && grep -q '^package dev.keliver.hostkit$' "${M%/*}/KeliverScreenHost.kt" \
  && grep -q 'catch (e: app.cash.zipline.ZiplineApiMismatchException)' "$M" && grep -q 'noRouteCode = code' "$M" \
  && grep -q 'val contentSource = remember(app, route) {' "$S" && grep -q 'route: KeliverRoute? = null,' "$S" \
  && grep -q 'onClose ?: { activity?.finish() }' "$S" && grep -q 'host.launch(app, treehouseApp, route) { closer.ask() })$' "$S" \
  && grep -q 'DisposableEffect(closer) { onDispose { closer.gone() } }' "$S" && [ -f "$H/src/test/kotlin/com/example/demo/host/ScreenCloseTest.kt" ] \
  && grep -q 'override fun onNewIntent(intent: Intent)' "$H/src/main/kotlin/com/example/demo/host/MainActivity.kt" \
  && [ "$(grep -c 'dataString, ROUTE_QUERY_KEYS, ROUTE_SCHEMES, ROUTE_HOSTS)' "$H/src/main/kotlin/com/example/demo/host/MainActivity.kt")" = 2 ] \
  && [ "$(grep -c 'val ROUTE_[A-Z_]*: Set<String> = emptySet()' "$H/src/main/kotlin/com/example/demo/host/MainActivity.kt")" = 3 ] \
  && [ -f "$H/src/test/kotlin/com/example/demo/host/KeliverRouteTest.kt" ] \
  && grep -q '^    if (BuildConfig.DEBUG) KeliverRoute.onDropped = { Log.w(TAG, it) }$' "$M" \
  && ok "host kit: routes (allowed query keys only, a new route relaunches, older guests still open) and close" \
  || bad "host kit: routes and close are not wired"
# Zipline matches launchRoute by its signature, parameter types' packages included: the guest
# that keliver-new-device-target.sh writes must declare KeliverScreenHost exactly as this host does.
DT="$(dirname "$SCAFFOLD")/keliver-new-device-target.sh"
if [ -f "$DT" ]; then
  sed -n "/<<'HOSTKIT'$/,/^HOSTKIT$/p" "$DT" | sed '1d;$d' | cmp -s - "${M%/*}/KeliverScreenHost.kt" \
    && grep -qF 'fun launchRoute(route: String, screen: KeliverScreenHost): ZiplineTreehouseUi' "$DT" \
    && ok "host kit: the guest scaffolder declares KeliverScreenHost and launchRoute exactly as this host does" \
    || bad "host kit: the guest's KeliverScreenHost or launchRoute differs from this host's: routes would never reach it"
else
  bad "host kit: no keliver-new-device-target.sh beside $SCAFFOLD to compare the guest contract with"
fi
# A crash leaves no blank screen: a screen opened after the code threw shows that and calls onUnavailable.
grep -q 'val failed by host.crashed.collectAsState()' "$S" && grep -q '.also { crashed.value = it }' "$M" \
  && grep -q 'crashed.value = null // new code' "$M" \
  && ok "host kit: after the code threw, a screen opened later says so (not a blank screen) until code loads again" \
  || bad "host kit: a screen opened after a crash is not handled"
# Host kit K1, debug-only surfaces: the bundle server set on the device, the check-now receiver,
# the host's developer text and live updates each need this module's DEBUG AND a debuggable app;
# the receiver also needs DUMP (adb's shell has it; apps do not). The manifest declares no receiver.
cat > "$DISP/debug-gates.py" <<'PY'
import re, sys
src = open(sys.argv[1]).read()
need = {
  'debugBundleServer': r'private fun debugBundleServer\(context: Context\): String\? \{(.*?)\n\}',
  'registerDebugCheckForUpdate': r'private fun registerDebugCheckForUpdate\(\) \{(.*?)\n  \}',
  'showsDeveloperText': r'val showsDeveloperText: Boolean(.*?)\n\n',
  'liveUpdatesAllowed': r'private fun liveUpdatesAllowed\(\): Boolean =(.*?)\n\n',
}
missing = []
for name, rx in need.items():
    m = re.search(rx, src, re.S)
    body = m.group(1) if m else ''
    if 'BuildConfig.DEBUG' not in body or 'FLAG_DEBUGGABLE' not in body: missing.append(name)
print(' '.join(missing))
PY
dbg_gates="$(python3 "$DISP/debug-gates.py" "$M")"
[ -z "$dbg_gates" ] && grep -q '"android.permission.DUMP", null, ContextCompat.RECEIVER_EXPORTED' "$M" \
  && ! grep -q '<receiver' "$H/src/main/AndroidManifest.xml" && grep -q "def updatesOutsideDebug = updates == 'live' ? 'on-resume' : updates" "$H/build.gradle" \
  && ok "debug surfaces: each needs DEBUG and a debuggable app; the receiver also needs DUMP; release never runs live" \
  || bad "debug surfaces: not gated on both: ${dbg_gates:-the receiver permission, the manifest or the release updates mode}"
# Host kit K1: RequestPolicy (one origin, the listed calls (PathPattern.kt), a switch for state-changing
# calls), checked in OkHttpHostHttp before anything is sent; its JVM tests come with the host.
grep -q 'class RequestPolicy(' "${M%/*}/RequestPolicy.kt" && grep -q '(baseRefusal ?: policy.refusal(method, request.path))' "${M%/*}/OkHttpHostHttp.kt" \
  && grep -q '"x-http-method-override", "x-http-method", "x-method-override",' "${M%/*}/OkHttpHostHttp.kt" \
  && grep -q 'OkHttpHostHttp(okhttp, apiBase, config.requestPolicy, prefetched = prefetched)' "$M" && grep -q 'val requestPolicy: RequestPolicy? = null' "$M" \
  && [ -f "$H/src/test/kotlin/com/example/demo/host/RequestPolicyTest.kt" ] \
  && [ -f "${M%/*}/PathPattern.kt" ] && [ -f "$H/src/test/kotlin/com/example/demo/host/PathPatternTest.kt" ] \
  && grep -q "testImplementation 'com.squareup.okhttp3:mockwebserver3:" "$H/build.gradle" \
  && grep -q 'if (appOwnsCredentials && method in ECHOING_METHODS) {' "${M%/*}/OkHttpHostHttp.kt" \
  && grep -q 'val ECHOING_METHODS = setOf("TRACE", "TRACK", "CONNECT")' "${M%/*}/OkHttpHostHttp.kt" \
  && ok "host kit: HostHttp checks the app's RequestPolicy before sending (TRACE, TRACK and CONNECT never through the app's client); its tests are scaffolded" \
  || bad "host kit: RequestPolicy is not wired into HostHttp, or its tests are missing"
L="${M%/*}/ExternalLinkPolicy.kt"
grep -q 'scheme == "https" && httpsHost(trimmed) != null -> Decision.InAppBrowser(trimmed)' "$L" \
  && grep -q 'intent.component = null' "$L" && grep -q 'intent.selector = null' "$L" \
  && grep -q 'intent.addCategory(Intent.CATEGORY_BROWSABLE)' "$L" && grep -q 'intent.flags = 0' "$L" \
  && grep -q 'targetPackage == thisPackage || resolvesToThisApp -> ' "$L" && grep -q '.queryIntentActivities(intent, ' "$L" \
  && [ -f "$H/src/test/kotlin/com/example/demo/host/ExternalLinkPolicyTest.kt" ] \
  && grep -q "implementation 'androidx.browser:browser:" "$H/build.gradle" \
  && ok "host kit: ExternalLinkPolicy opens https in a Custom Tab, intent: only as a browser would, nothing else" \
  || bad "host kit: ExternalLinkPolicy is missing or not as a browser handles intent: links"
# M0: timing marks in the debug and benchmark build types only; a no-op elsewhere.
P="${M%/*}"; P="${P#$H/src/main/kotlin/}"
grep -q 'interface KeliverTrace' "$H/src/timing/kotlin/$P/KeliverTiming.kt" 2>/dev/null \
  && grep -q 'inline fun mark(name: String) = Unit' "$H/src/notiming/kotlin/$P/KeliverTiming.kt" 2>/dev/null \
  && ! grep -q 'KeliverTrace' "$H/src/notiming/kotlin/$P/KeliverTiming.kt" \
  && grep -q "def timingBuildTypes = \['debug', 'benchmark'\]" "$H/build.gradle" && grep -q 'profileable true' "$H/build.gradle" \
  && grep -q 'KeliverTiming.firstFrame(host.launch(app, treehouseApp, route)' "$H/src/main/kotlin/$P/KeliverScreen.kt" && [ -f "$H/proguard-rules.pro" ] \
  && ok "M0: timing marks in debug and benchmark (src/timing), a no-op elsewhere (src/notiming); a benchmark build type" \
  || bad "M0: the timing marks or the benchmark build type are not wired"
# M4: the guest frame profile, beside the marks: the listener's call hooks, the window, a no-op elsewhere.
grep -q 'override fun callStart(call: ZiplineCall): Any? = KeliverTiming.callStart(call)' "$M" \
  && grep -q 'override fun callEnd(call: ZiplineCall, result: CallResult, startValue: Any?) = KeliverTiming.callEnd(call, startValue)' "$M" \
  && grep -q '^internal class FrameWindow' "$H/src/timing/kotlin/$P/KeliverFrames.kt" 2>/dev/null \
  && grep -q 'call.service !is AppLifecycle || !call.function.signature.startsWith("fun sendFrame(")' "$H/src/timing/kotlin/$P/KeliverTiming.kt" \
  && grep -q 'isAsynchronous = true' "$H/src/timing/kotlin/$P/KeliverTiming.kt" \
  && grep -q 'inline fun callStart(call: Call): Any? = null' "$H/src/notiming/kotlin/$P/KeliverTiming.kt" \
  && ! grep -q 'FrameWindow' "$H/src/notiming/kotlin/$P/KeliverTiming.kt" && [ ! -e "$H/src/notiming/kotlin/$P/KeliverFrames.kt" ] \
  && [ -f "$H/src/testDebug/kotlin/$P/FrameWindowTest.kt" ] \
  && grep -q 'name == "memory" || name == "frames" -> Log.w' "$H/src/timing/kotlin/$P/KeliverTiming.kt" \
  && ok "M4: the guest frame profile in debug and benchmark (sendFrame and change-list spans, the main thread's apply), a no-op elsewhere; its window's tests; guest marks cannot use its name" \
  || bad "M4: the guest frame profile is not wired"
# M5: the memory profile at its points, and the memory cycle; neither outside debug and benchmark.
T="$H/src/timing/kotlin/$P"; N="$H/src/notiming/kotlin/$P/KeliverTiming.kt"
grep -q 'Debug.getMemoryInfo(info)' "$T/KeliverMemory.kt" 2>/dev/null \
  && grep -q '@OptIn(EngineApi::class)' "$T/KeliverMemory.kt" \
  && grep -qx -- '-keep class app.cash.zipline.MemoryUsage { \*; }' "$H/proguard-rules.pro" \
  && grep -q 'private const val MEMORY_CYCLE = "dev.keliver.debug.MEMORY_CYCLE"' "$T/KeliverTiming.kt" \
  && grep -q '"android.permission.DUMP", null, ContextCompat.RECEIVER_EXPORTED' "$T/KeliverTiming.kt" \
  && grep -q 'override fun ziplineCreated(zipline: Zipline) = KeliverTiming.memory("runtime", zipline)' "$M" \
  && grep -q 'KeliverTiming.memory("code", zipline)' "$M" \
  && grep -q 'KeliverTiming.watch(this, app)' "$M" \
  && grep -q '^ *KeliverTiming.mark(name)$' "$T/KeliverTiming.kt" && ! grep -q '^ *mark(name)$' "$T/KeliverTiming.kt" \
  && grep -q 'KeliverTiming.memory("open")' "$H/src/main/kotlin/$P/KeliverScreen.kt" \
  && grep -q 'KeliverTiming.memoryAfterFrame("ui")' "$H/src/main/kotlin/$P/KeliverScreen.kt" \
  && grep -q 'KeliverTiming.screenOpened(screenActivity)' "$H/src/main/kotlin/$P/KeliverScreen.kt" \
  && grep -q 'inline fun screenOpened(activity: android.app.Activity?) = Unit' "$N" \
  && grep -q 'inline fun memory(point: String, zipline: Zipline? = null) = Unit' "$N" \
  && grep -q 'inline fun watch(host: KeliverHost, app: TreehouseApp<\*>) = Unit' "$N" \
  && [ ! -e "$H/src/notiming/kotlin/$P/KeliverMemory.kt" ] \
  && ! grep -rq 'MEMORY_CYCLE' "$H/src/notiming" "$H/src/main" \
  && ok "M5: the memory profile and its cycle in debug and benchmark, a no-op elsewhere" \
  || bad "M5: the memory profile is not wired, or reaches a build without the marks"
# ED3: the debug link, in the debug source set only: its activity, its check and its intent filter.
D="$H/src/debug"
grep -q 'android:scheme="keliver-com.example.demo"' "$D/AndroidManifest.xml" 2>/dev/null \
  && grep -q 'android:host="keliver-debug"' "$D/AndroidManifest.xml" && grep -q 'android:path="/bundles"' "$D/AndroidManifest.xml" \
  && grep -q 'android:name="com.example.demo.host.KeliverDebugLinkActivity"' "$D/AndroidManifest.xml" \
  && grep -q '^class KeliverDebugLinkActivity : Activity()' "$D/kotlin/$P/KeliverDebugLinkActivity.kt" \
  && grep -q 'internal const val DEBUG_LINK_SCHEME = "keliver-com.example.demo"' "$D/kotlin/$P/KeliverDebugLinkActivity.kt" \
  && ! grep -q 'DEBUG_LINK_PORT' "$D/kotlin/$P/KeliverDebugLinkActivity.kt" \
  && grep -q 'if (!BuildConfig.DEBUG || (applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE) == 0)' "$D/kotlin/$P/KeliverDebugLinkActivity.kt" \
  && grep -q '^internal object DebugBundleLink' "$D/kotlin/$P/DebugBundleLink.kt" \
  && [ -f "$H/src/testDebug/kotlin/$P/DebugBundleLinkTest.kt" ] \
  && ! grep -rqE 'keliver-debug|KeliverDebugLinkActivity|DebugBundleLink' "$H/src/main" \
  && [ ! -e "$H/src/release" ] \
  && ok "ED3: the debug link (keliver-com.example.demo://keliver-debug/bundles, any port from 1024) is in src/debug only: none of it in src/main" \
  || bad "ED3: the debug link is not wired, or reaches src/main"
# W4.5: constraints are checked against this install's id, the build's versionCode and the floor.
grep -q 'HostFacts(prefs.installId(), config.hostVersion ?: appVersionCode(), floor(), servedBridges, setAside = crash.setAside(), engine = hostEngine)' "$M" && grep -q 'facts = facts' "$M" \
  && grep -q 'longVersionCode' "$M" \
  && grep -q 'setOf("rollout", "minHostVersion", "maxHostVersion", "bridges", "engine", "compose", "requires")' "$H/src/main/kotlin/com/example/demo/host/BundleIndex.kt" \
  && ok "W4.5: the lookup checks rollout and host-version constraints (install id, versionCode, floor)" || bad "W4.5: constraints are not wired"
# MS4-23: the generated-API gate. Every lookup reads the levels the line's HostFeatures.kt declares (HostFacts'
# default), and the network load, the kept copy and the cache start refuse a manifest needing more (compose-missing).
B="$H/src/main/kotlin/com/example/demo/host/BundleIndex.kt"
grep -q 'val compose: Map<String, Int> = HOST_COMPOSE_LEVELS,' "$B" \
  && grep -q 'HOST_COMPOSE_LEVELS: Map<String, Int> by lazy { composeLevelsOf(HostFeatures.implemented) }' "$B" \
  && [ "$(grep -c 'manifestComposeProblem(manifestCompose(' "$B")" = 2 ] \
  && grep -A20 '^private class AcceptCachedBundle' "$M" | grepq -q 'cachedManifestProblem(manifest.metadata, floor(), crash, bridges, engine, audience = audience, expected = expected())' \
  && grep -q 'manifestComposeProblem(metadata\[COMPOSE_METADATA_KEY\], compose, legacy)' "$B" \
  && grep -q '"compose refused" in d -> "compose-missing"' "$B" \
  && grep -q '"compose refused:" in reason' "$M" \
  && ok "MS4-23: the compose gate reads the line's declaration at every lookup, and the network load, the kept copy and the cache start refuse a bundle needing more" \
  || bad "MS4-23: the compose gate is not wired"
# NF2: the host names its engine from the QuickJS its Zipline links; every lookup takes only that
# engine's entries, and every load (network, cache start, kept copy) refuses another engine's manifest.
B="$H/src/main/kotlin/com/example/demo/host/BundleIndex.kt"
grep -q 'engineOfQuickJsVersion(app.cash.zipline.QuickJs.version)' "$M" \
  && [ "$(grep -c 'HostFacts(' "$M")" = "$(grep -c 'engine = hostEngine)' "$M")" ] \
  && [ "$(grep -c 'ManifestPinningHttpClient(Bounded' "$M")" = "$(grep -cE 'crash, hostEngine, (indexSequence = latest.sequence, )?audience = audience\) \{ servedBridges \}' "$M")" ] \
  && ! grep -q 'AcceptCachedBundle(floor, crash, servedBridges)' "$M" \
  && [ "$(grep -c 'AcceptCachedBundle(floor' "$M")" = "$(grep -cE 'AcceptCachedBundle\(floor, crash, servedBridges, hostEngine, audience, expected = (prefs\.recordedSequence\(cacheName\)|\{ [a-z]+\.sequence \})\)' "$M")" ] \
  && grep -A20 '^private class AcceptCachedBundle' "$M" | grepq -q 'cachedManifestProblem(manifest.metadata, floor(), crash, bridges, engine, audience = audience, expected = expected())' \
  && grep -q 'engineProblem(metadata\[ENGINE_METADATA_KEY\], engine)' "$B" \
  && [ "$(grep -c 'engineProblem(manifestEngine(' "$B")" = 3 ] \
  && grep -q '"engine refused:" in reason' "$M" \
  && ok "NF2: the host's engine gates every lookup, and the network load, the kept copy and the cache start refuse another engine's bundle" \
  || bad "NF2: the engine gate is not wired"
# NF2 (M1): a cache another engine left (an app update that switched engine) is nothing cached, so the
# start policy cannot pick a cache-first or parallel start from it; nor does crash rollback go back
# to a kept bundle for another engine. lastGood is recorded with the engine that loaded it.
grep -A5 'val lastGood = lastGoodForMinimum(' "$M" | grepq -q 'prefs.stringOrNull(lastGoodEngineKey(cacheName))' \
  && [ "$(grep -c 'getString(lastGoodKey(cacheName)' "$M")" = 1 ] \
  && grep -q 'prefs.writeLastGood(cacheName, url, sha256, hostEngine, release)' "$M" \
  && grep -q '.putString(lastGoodEngineKey(cacheName), engine)$' "${M%/*}/LastGoodStore.kt" \
  && grep -A2 'val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)$' "$M" | grepq -q '^    prefs.dropForeignLastGoodParts(cacheName)$' \
  && [ "$(grep -c 'crash.rollbackTo(' "$M")" = "$(grep -c 'keptForEngine(crash.rollbackTo(floor()), hostEngine, audience)' "$M")" ] \
  && ok "NF2: a last good or kept bundle for another engine is nothing cached (network-first), and lastGood records its engine" \
  || bad "NF2: the start still counts another engine's cache"
# WS6: crash rollback. The ledger (CrashRollback.kt) and its JVM tests are scaffolded; the trial
# starts once the bundle's code begins to evaluate (the first moduleLoadStart), a load failure
# counts only when it came from that code (CodeLoadProgress: not a download), the "not yet
# healthy" marker is written before the code runs, only while a screen shows (screens), and
# checked at the next start against the exit record of the pid that set it, set-aside entries
# are skipped on the network and the cache, W4's floor keeps its one exception in one place
# (cachedBundleProblem), the threshold and window are KeliverConfig's, it is reported (the
# app's view once, at the set-aside), and a debug build logs it loudly.
C="${M%/*}/CrashRollback.kt"
[ -f "$C" ] && [ -f "$H/src/test/kotlin/com/example/demo/host/CrashRollbackTest.kt" ] \
  && grep -q 'override fun manifestReady(manifest: ZiplineManifest)' "$M" && grep -q 'onReady = { sequence -> crash.loadStarting(sequence) }' "$M" \
  && grep -A3 'if (progress.moduleLoadStart()) {' "$M" | grepq -q 'fence.codeStarts(mark = { onReady(s) }' \
  && grep -A4 'fun codeStarts(mark: () -> Unit, unmark: () -> Unit) {' "${M%/*}/StartPolicy.kt" | grepq -q 'Mode.LIVE -> mark()' \
  && grep -q 'override fun downloadFailed(url: String, exception: Exception, startValue: Any?) = progress.downloadFailed()' "$M" \
  && grep -q 'val theBundles = progress.failureIsTheBundles(exception) { it is java.io.IOException }' "$M" \
  && grep -q 'crash.loadFailed(sequence, theBundles)' "$M" \
  && grep -q 'fence.run { onUncaught(count(CrashKind.EXCEPTION)) }' "$M" && grep -q 'val startStep = crash.atStart { pid, markedAt -> lastExit(pid, markedAt)?.crashed }' "$M" \
  && grep -q 'crash?.screens(true)' "$M" && grep -q 'crash?.screens(screensShown > 0)' "$M" \
  && grep -q 'processExit(exit.reason, foreground = ' "$M" && grep -q '^  4, 5, 6, 7 -> ProcessExit.CRASHED' "${M%/*}/CrashRollback.kt" \
  && grep -qF '.filter { it.pid == pid && it.processName == me }' "$M" && grep -qF 'exitOfTheMarked(exits, markedAt) { it.timestamp } ?: return null' "$M" \
  && grep -q 'report = setAsideNow != null)' "$M" \
  && grep -q 'CrashGuard(PrefsCrashStore(prefs), cacheName, config.crashThreshold, android.os.Process.myPid(), System::currentTimeMillis)' "$M" \
  && grep -q 'if (v == null) remove(k) else putString(k, v) } }.commit()' "$M" \
  && grep -q '  val crashThreshold: Int = DEFAULT_CRASH_THRESHOLD,' "$M" && grep -q '  val crashWindowMillis: Long = DEFAULT_CRASH_WINDOW_MILLIS,' "$M" \
  && grep -q 'cachedBundleProblem(manifestSequence(metadata), floor, crash, expected)' "${M%/*}/BundleIndex.kt" \
  && [ "$(grep -cE 'AcceptCachedBundle\(floor, .*, expected = \{ (back|kept)\.sequence \}\)' "$M")" = 2 ] \
  && grep -q '^    if (freshness is AcceptCachedBundle) serveRecorded(prefs, cacheName, ziplineHttp, manifestUrl, ' "$M" \
  && grep -A1 'ziplineHttp.pinFallback(fallback)$' "$M" | grepq -q 'serveRecorded(prefs, cacheName, ziplineHttp, fallback, crash)' \
  && grep -q 'report(CRASH_ROLLBACK_OUTCOME, step.sequence, null, detail)' "$M" \
  && grep -q 'Request.Builder().url(url).header("Connection", "close")' "$M" \
  && grep -q 'Log.e(TAG, "!!!!!!!! CRASH ROLLBACK !!!!!!!!")' "$M" \
  && [ "$(grep -c '    syncCrashWindow()$' "$M")" -ge 2 ] && grep -q 'delay(config.crashWindowMillis)' "$M" \
  && grep -q 'guestAnswers = { session?.run { withContext(app.dispatchers.zipline) {} } },' "$M" && ! grep -q 'guard.healthy(' "$M" \
  && ! grep -q 'guestTurnLimitMillis' "$M" \
  && grep -q 'if (sequence <= facts.setAside) return null' "${M%/*}/BundleIndex.kt" \
  && grep -q 'crash?.setAsideProblem(sequence)?.let { throw IOException(it) }' "${M%/*}/BundleIndex.kt" \
  && ! grep -q 'rollbackProblem(manifestSequence(manifest.metadata), floor())' "$M" \
  && ok "WS6: crash rollback counts verified failures (load, exception, process end), sets aside at the threshold, keeps the floor's one exception, reports it" \
  || bad "WS6: crash rollback is not wired"
# Start policy (docs/DEVICE_HOST.md, "Start policy"): the decision (StartPolicy.kt, the iOS host's
# file too) and its JVM tests are scaffolded; the app sets keliver.startPolicy (parallel by
# default); crash rollback decides as network-first; each start logs its policy and why; every
# index read keeps the override for the next start, unless keliver.startPolicyOverride=none; a
# PARALLEL start's cached load is in an app of its own, closed when dropped, its crash records fenced;
# after a start from the cache an update loads in a new app; screens key their content on the app.
SP="${M%/*}/StartPolicy.kt"
[ -f "$SP" ] && [ -f "$H/src/test/kotlin/com/example/demo/host/StartPolicyTest.kt" ] \
  && grep -q '^val DEFAULT_START_POLICY: KeliverStartPolicy = KeliverStartPolicy.PARALLEL$' "$SP" \
  && grep -q 'mode == Mode.DROPPED && exception is IllegalStateException && exception.message == ZIPLINE_CLOSED' "$SP" \
  && grep -A2 'override fun uncaughtException(exception: Throwable) {' "$M" | grepq -q '    if (fence.isLateClose(exception)) {' \
  && grep -q '^keliver.startPolicy=$' "$H/gradle.properties" \
  && grep -q '^keliver.startPolicyOverride=$' "$H/gradle.properties" \
  && grep -q "buildConfigField 'String', 'KELIVER_START_POLICY'" "$H/build.gradle" \
  && grep -q "buildConfigField 'String', 'KELIVER_START_POLICY_OVERRIDE'" "$H/build.gradle" \
  && grep -q 'startPolicy: KeliverStartPolicy? = KeliverStartPolicy.parse(BuildConfig.KELIVER_START_POLICY),' "$M" \
  && grep -q 'config.startPolicyOverrideAllowed)' "$M" \
  && grep -q 'val rollbackWhy = crashRollbackReason(crash, startStep, floor())' "$M" \
  && grep -q 'starts.earlier { pid, markedAt -> lastExit(pid, markedAt)?.endedTheStart }' "$M" \
  && grep -q 'starts.begins(earlier, android.os.Process.myPid(), ' "$M" \
  && grep -A1 'if (progress.moduleLoadStart()) {' "$M" | grepq -q '      awaitStartWrite()' \
  && grep -q 'Log.i(TAG, choice.logLine(policy))' "$M" \
  && [ "$(grep -c 'recordStartOverride(.*, it)' "$M")" -ge 3 ] \
  && grep -q '          held.drop()' "$M" \
  && grep -q 'val http = ManifestPinningHttpClient(BoundedZiplineHttpClient(okhttp), lastGood, recordedSha256, floor, crash, hostEngine, audience = audience) { servedBridges }' "$M" \
  && grep -q 'afterParallelLookup(latest?.manifestUrl, latest?.manifestSha256, lastGood, recordedSha256)' "$M" \
  && grep -A1 'held.retryFromNetwork(retryAfterShownCache(step, latest?.manifestUrl, latest?.manifestSha256))' "$M" | grepq -q '          held.show()' \
  && grep -q '      } else if (retryFromNetwork != null && step !is CrashStep.SetAside) {' "$M" \
  && grep -q 'val fence = LoadFence(held, { block -> scope.launch { block() } }, besideALiveApp = held && besideALiveApp)' "$M" \
  && grep -q '    fence.run { onUncaught(count(CrashKind.EXCEPTION)) }' "$M" \
  && grep -q 'inNewApp(latest.manifestUrl, latest.manifestSha256)' "$M" \
  && grep -q 'for (app in listOfNotNull(back, front)) {' "${M%/*}/KeliverScreen.kt" \
  && grep -q 'val release = host.drawing(app)' "${M%/*}/KeliverScreen.kt" \
  && grep -q '    old?.let { retire(it.app) }' "$M" && ! grep -q 'OLD_APP_CLOSE_DELAY' "$M" \
  && grep -q 'zipline.bind<HostHttpProvider>("HostHttp", if (held) GatedHostHttp(hostHttp, fence.calls) else hostHttp)' "$M" \
  && grep -q 'val main = if (held) GatedDispatcher(Dispatchers.Main, fence.calls) else Dispatchers.Main' "$M" \
  && grep -q 'fence.codeStarts(mark = { onReady(s) }, unmark = { crash.loadFailed(s, theBundles = false) })' "$M" \
  && grep -q 'besideALiveApp = held && besideALiveApp)' "$M" && [ "$(grep -c '          besideALiveApp = true,$' "$M")" = 1 ] \
  && grep -q 'if (inNewApp != null && updateInNewApp != null)' "$M" \
  && [ -f "${M%/*}/CallGates.kt" ] && [ -f "$H/src/test/kotlin/com/example/demo/host/CallGatesTest.kt" ] \
  && grep -q 'fun indexStartPolicy(indexJson: String, channel: String = DEFAULT_CHANNEL): String?' "${M%/*}/BundleIndex.kt" \
  && ok "start policy: keliver.startPolicy (parallel by default), the index's override from the next start (unless refused), logged at each start; parallel's cached app fenced and closed when dropped; updates after a cache start in a new app; a replaced app's late close is not reported as uncaught" \
  || bad "start policy: not wired"
# NF5 H0: the host features the host implements, declared in one place per line (the line's
# HostFeatures.kt) and handed to Treehouse only by the line's own KeliverLine.kt (this app is on
# 0.4: that line's copies, with no host features and no back gate); the hidden app of an update
# swap gets backEnabled = false; the last good bundle's record carries the release as its load saw
# it (sequence and module digest, ReleaseIdentity.kt), in one edit written with commit().
PHL=""
for d in "$(dirname "$SCAFFOLD")/../templates/production-host" "$ROOT/scripts/templates/production-host"; do
  [ -f "$d/src/line-0.4/kotlin/KeliverLine.kt" ] && { PHL="$d"; break; }
done
K="${M%/*}"
[ -n "$PHL" ] && sed 's/@@PACKAGE@@/com.example.demo.host/' "$PHL/src/line-0.4/kotlin/KeliverLine.kt" | cmp -s - "$K/KeliverLine.kt" \
  && grep -q '^internal const val KELIVER_LINE = "0.4"$' "$K/KeliverLine.kt" && ! grep -q 'hostFeatures' "$K/KeliverLine.kt" \
  && sed 's/@@PACKAGE@@/com.example.demo.host/' "$PHL/src/line-0.4/kotlin/HostFeatures.kt" | cmp -s - "$K/HostFeatures.kt" \
  && grep -q '^  val implemented: Set<String> = emptySet()$' "$K/HostFeatures.kt" \
  && [ -f "$H/src/test/kotlin/com/example/demo/host/HostFeaturesTest.kt" ] \
  && [ -f "$K/ReleaseIdentity.kt" ] && [ -f "$H/src/test/kotlin/com/example/demo/host/ReleaseIdentityTest.kt" ] \
  && grep -q '    val spec = object : KeliverSpec<PortalPresenter>() {' "$M" && ! grep -q 'TreehouseApp.Spec<' "$M" \
  && grep -q '      backEnabled = !hidden,' "$K/KeliverScreen.kt" && ! grep -q 'composeui.TreehouseContent' "$K/KeliverScreen.kt" \
  && grep -q '    val release = loadedRelease(manifest)' "$M" && grep -q '      manifestUrl?.let { onLoaded(it, release) }' "$M" \
  && grep -A1 '^    .putString(lastGoodModuleDigestKey(cacheName), release.moduleDigest)' "$K/LastGoodStore.kt" | grepq -q '^    .commit()$' \
  && grep -q 'putLong(lastGoodSequenceKey(cacheName), release.sequence)' "$K/LastGoodStore.kt" \
  && [ -f "$H/src/test/kotlin/com/example/demo/host/LastGoodStoreTest.kt" ] \
  && ok "NF5 H0: the 0.4 line's KeliverLine.kt and HostFeatures.kt (none declared, none handed over), with the host features' test; the swap's hidden app with backEnabled = false; the last good record with the release's sequence and module digest, committed" \
  || bad "NF5 H0: host features, the line's KeliverLine.kt, the hidden app's back or the last good record"
refuses "a second run over an existing host-android" "already exists" --bundle-server "$SERVER" --public-key-file "$KEY"
ls -a "$APP" | grepq -q '^\.host-android\.' && bad "a staging directory was left behind" || ok "no staging directory left behind"
# W4.4: --channel beta, over a removed host-android (the build below then builds a beta host).
rm -rf "$H"
out="$( cd "$APP" && "$SCAFFOLD" --bundle-server "$SERVER" --api-base-url "https://api.example.com/v1" --channel beta 2>&1 )"; rc=$?
[ "$rc" = 0 ] && grep -q '^keliver.channel=beta$' "$H/gradle.properties" && printf '%s' "$out" | grepq -q 'channel          beta (and stable)' \
  && ok "W4.4: --channel beta is recorded in gradle.properties" || bad "W4.4: --channel beta: rc=$rc"

echo "=== --embed: the host as a library module in an existing app (W2)"
EX="$DISP/existing"; mkdir -p "$EX/app"
printf "pluginManagement { repositories { google(); mavenCentral(); gradlePluginPortal() } }\nrootProject.name = 'existing'\ninclude ':app'\n" > "$EX/settings.gradle"
printf "plugins { id 'com.android.application' version '8.12.0' apply false }\n" > "$EX/build.gradle"
embed_refuses() { # <label> <expected> <args...>: refused, and neither app changed
  local label="$1" want="$2"; shift 2
  local b1 b2 out rc
  b1="$(snapshot "$APP")$(snapshot "$EX")"
  out="$( cd "$APP" && "$SCAFFOLD" "$@" 2>&1 )"; rc=$?
  b2="$(snapshot "$APP")$(snapshot "$EX")"
  if [ "$rc" != 0 ] && printf '%s' "$out" | grepq -q -- "$want" && [ "$b1" = "$b2" ]; then
    ok "--embed refuses $label; both apps byte-identical"
  else
    bad "--embed $label: rc=$rc, changed=$([ "$b1" = "$b2" ] && echo no || echo YES): $(printf '%s' "$out" | head -2 | tr '\n' ' ')"
  fi
}
embed_refuses "without --into" "needs --into" --embed --bundle-server "$SERVER" --public-key-file "$KEY"
embed_refuses "an --into without settings.gradle" "no settings.gradle" --embed --into "$EX/app" --bundle-server "$SERVER" --public-key-file "$KEY"
embed_refuses "--application-id" "is for the standalone host" --embed --into "$EX" --application-id com.x.y --bundle-server "$SERVER" --public-key-file "$KEY"
embed_refuses "a bad module name" "plain module name" --embed --into "$EX" --module "../x" --bundle-server "$SERVER" --public-key-file "$KEY"
embed_refuses "--into without --embed" "only for --embed" --into "$EX" --bundle-server "$SERVER" --public-key-file "$KEY"
embed_refuses "a malformed key" "not a 64-hex-digit" --embed --into "$EX" --bundle-server "$SERVER" --public-key-file "$BADKEY"
out="$( cd "$APP" && "$SCAFFOLD" --embed --into "$EX" --bundle-server "$SERVER" --channel beta 2>&1 )"; rc=$?
L="$EX/keliver-host"; LK="$L/src/main/kotlin/com/example/demo/host"
key_advice "$out" "--embed"
[ "$rc" = 0 ] && [ -d "$L" ] && ok "--embed wrote $EX/keliver-host (exit 0)" || bad "--embed failed: rc=$rc $(printf '%s' "$out" | tail -3 | tr '\n' ' ')"
# Here-strings, not pipes: this output is long, and under pipefail a grep -q that finds its line first kills printf.
grep -q "include ':keliver-host'" <<< "$out" && grep -q "implementation project(':keliver-host')" <<< "$out" \
  && grep -q "KeliverHost.create(this)" <<< "$out" && ok "--embed prints the include, the dependency and the Application line" || bad "--embed's next steps"
grep -q '^  before each store release: keliver.minSequence in keliver-host/keliver.properties = ' <<< "$out" && grep -q 'keliver.minSequence is 0 (keliver.properties)' "$L/build.gradle" \
  && grep -q 'dependsOn checkReleaseUrls, sayMinSequence }$' "$L/build.gradle" && grep -q 'did you mean keliver.minSequence?' "$L/build.gradle" \
  && ok "--embed's next steps name keliver.minSequence; each non-debug build says its lowest sequence, and a misspelled name is refused" || bad "--embed's lowest sequence is silent"
grep -q "warning: no app.cash.zipline plugin" <<< "$out" && grep -q "warning: no Kotlin 2.2.0" <<< "$out" \
  && ok "--embed warns that the existing build declares no Zipline plugin and no Kotlin 2.2.0" || bad "--embed did not warn about the missing plugins"
[ "$(cat "$EX/settings.gradle")" = "$(printf "pluginManagement { repositories { google(); mavenCentral(); gradlePluginPortal() } }\nrootProject.name = 'existing'\ninclude ':app'")" ] \
  && ok "--embed edited none of the existing app's files" || bad "--embed changed the existing settings.gradle"
grep -q "id 'com.android.library'" "$L/build.gradle" && ! grep -q "applicationId\|version '" "$L/build.gradle" \
  && ! grep -q "<application" "$L/src/main/AndroidManifest.xml" && grep -q "android.permission.INTERNET" "$L/src/main/AndroidManifest.xml" \
  && ok "a library: com.android.library, no application id, no plugin versions, a manifest without <application>" || bad "the embedded module is not a plain library"
grep -q '^keliver.bundleServer=http://10.0.2.2:8077$' "$L/keliver.properties" && grep -q '^keliver.channel=beta$' "$L/keliver.properties" \
  && grep -q '^keliver.updates=$' "$L/keliver.properties" \
  && grep -q '^keliver.minSequence=$' "$L/keliver.properties" && grep -q "buildConfigField 'long', 'KELIVER_MIN_SEQUENCE', " "$L/build.gradle" \
  && grep -q '^keliver.backupGuestDatabase=$' "$L/keliver.properties" && grep -q "'KELIVER_BACKUP_GUEST_DATABASE', backupGuestDatabase" "$L/build.gradle" \
  && grep -q "debug { buildConfigField 'String', 'KELIVER_UPDATES'" "$L/build.gradle" \
  && ok "the settings are in keliver.properties (a subproject's gradle.properties is not read); updates by build type" || bad "keliver.properties"
cmp -s <(tr -d '[:space:]' < "$KEY") <(tr -d '[:space:]' < "$L/src/main/assets/keliver/portal_ed25519.pub") \
  && ok "the key is the module's src/main/assets/keliver/portal_ed25519.pub" || bad "the embedded module's key"
grep -q "KELIVER_PUBLIC_KEY_HEX'.*portalKeyLines\[0\]" "$L/build.gradle" && grep -q "KELIVER_PUBLIC_KEY_HEX'.*portalKeyLines\[0\]" "$H/build.gradle" \
  && grep -q "KELIVER_NEXT_PUBLIC_KEY_HEX'.*portalKeyLines\[1\]" "$L/build.gradle" && grep -q "KELIVER_NEXT_PUBLIC_KEY_HEX'.*portalKeyLines\[1\]" "$H/build.gradle" \
  && grep -q 'publicKeyHex = buildValue(context, BuildConfig.KELIVER_PUBLIC_KEY_HEX, BuildConfig.KELIVER_RELEASE_PUBLIC_KEY_HEX)' "$LK/KeliverHost.kt" \
  && grep -q 'nextPublicKeyHex = buildValue(context, BuildConfig.KELIVER_NEXT_PUBLIC_KEY_HEX, BuildConfig.KELIVER_RELEASE_NEXT_PUBLIC_KEY_HEX)' "$LK/KeliverHost.kt" \
  && ! grep -q 'assets.open' "$LK/KeliverHost.kt" \
  && ok "the host trusts the checked key compiled into BuildConfig, never the merged assets (another asset of that name cannot replace it)" \
  || bad "the host still reads its key from the merged assets"
# The development store's key for DEBUG builds: an optional file outside assets, its BuildConfig
# fields inside the debug build type alone. (--build below checks what a release holds.)
debug_key_wired() { # <build.gradle>
  grep -q "^def debugPortalKey = file('src/debug/keliver/portal_ed25519.pub')$" "$1" \
    && sed -n '/^  buildTypes {$/,/^  buildFeatures/p' "$1" | sed -n '/^    debug {/,/^    }$/p' > "$DISP/debug-type.txt" \
    && grep -q "'KELIVER_PUBLIC_KEY_HEX', .*debugKeyLines\[0\]" "$DISP/debug-type.txt" \
    && grep -q "'KELIVER_NEXT_PUBLIC_KEY_HEX', .*debugKeyLines\[1\]" "$DISP/debug-type.txt" \
    && [ "$(grep -c "buildConfigField .*debugKeyLines" "$1")" = 2 ] \
    && grep -q "buildConfigField 'boolean', 'KELIVER_DEBUG_KEY', 'false'" "$1" \
    && grep -q "inputs.files(debugPortalKey)" "$1"
}
debug_key_wired "$H/build.gradle" && debug_key_wired "$L/build.gradle" \
  && [ ! -e "$H/src/debug/keliver" ] && [ ! -e "$L/src/debug/keliver" ] \
  && grep -q 'if (BuildConfig.KELIVER_DEBUG_KEY && config.publicKeyHex == BuildConfig.KELIVER_PUBLIC_KEY_HEX) {' "$LK/KeliverHost.kt" \
  && ok "debug key: the optional src/debug/keliver/portal_ed25519.pub reaches the debug build type's BuildConfig only, is checked, and is logged; none is scaffolded" \
  || bad "debug key: src/debug/keliver/portal_ed25519.pub is not wired to the debug build type alone"
grep -q 'claim(context, cacheNameFor(it.publicKeyHex))' "$LK/KeliverHost.kt" && ! grep -q '^    claim(cacheName)' "$LK/KeliverHost.kt" \
  && ok "a second host for the same key fails in create(), not later in start()" || bad "the per-key claim is not in create()"
grep -qx -- '-keep class app.cash.zipline.MemoryUsage { \*; }' "$L/consumer-rules.pro" \
  && ok "M5: the library's consumer rules keep MemoryUsage (QuickJS builds it through JNI)" || bad "M5: the library's consumer rules do not keep MemoryUsage"
[ ! -e "$LK/HostApp.kt" ] && [ ! -e "$LK/MainActivity.kt" ] && ok "no app shell (HostApp, MainActivity) in the library" || bad "the library carries the app shell"
same=1; for f in KeliverHost.kt KeliverScreen.kt ScreenClose.kt BundleIndex.kt Bridges.kt CrashRollback.kt LastGoodStore.kt StartPolicy.kt CallGates.kt ProductionTrust.kt AndroidSqlHost.kt GuestSql.kt OkHttpHostHttp.kt RequestPolicy.kt PathPattern.kt GuestContract.kt; do
  cmp -s "$LK/$f" "$H/src/main/kotlin/com/example/demo/host/$f" || { same=0; bad "$f differs between the library and the standalone host"; }
done
[ "$same" = 1 ] && ok "the host Kotlin is byte-identical in the library and the standalone host (one set of sources)"
diff -r "$H/src/debug" "$L/src/debug" > /dev/null 2>&1 \
  && ok "ED3: the library has the same debug link in its debug source set (an app's debug build merges it, its release build none of it)" \
  || bad "ED3: the library's src/debug differs from the standalone host's"
embed_refuses "a second run over the module" "already exists" --embed --into "$EX" --bundle-server "$SERVER" --public-key-file "$KEY"
ls -a "$EX" | grepq -q '^\.keliver-host\.' && bad "an --embed staging directory was left behind" || ok "no --embed staging directory left behind"

if [ "$BUILD" = 1 ]; then
  echo "=== the scaffolded host compiles against Maven Central"
  SDK="${ANDROID_HOME:-$HOME/Library/Android/sdk}"
  if [ ! -d "$SDK/platforms" ]; then
    bad "no Android SDK at $SDK"
  else
    [ -n "${JAVA_HOME:-}" ] || { [ -x /usr/libexec/java_home ] && export JAVA_HOME="$(/usr/libexec/java_home -v 17)"; }
    export GRADLE_USER_HOME="$DISP/gradle-home" JAVA_TOOL_OPTIONS="-Duser.home=$DISP/home"
    mkdir -p "$GRADLE_USER_HOME" "$DISP/home"
    # CI only (.github/ci/): resolve Zipline's plugin from Maven Central, not the Plugin Portal.
    if [ -n "${KELIVER_CI_INIT_SCRIPT:-}" ]; then
      mkdir -p "$GRADLE_USER_HOME/init.d" && cp "$KELIVER_CI_INIT_SCRIPT" "$GRADLE_USER_HOME/init.d/" || bad "could not install KELIVER_CI_INIT_SCRIPT"
    fi
    grep -E '^systemProp\.javax\.net\.ssl\.trustStore' "$HOME/.gradle/gradle.properties" > "$GRADLE_USER_HOME/gradle.properties" 2>/dev/null || true
    printf 'sdk.dir=%s\n' "$SDK" > "$H/local.properties"
    # The development store's key for the debug build ($OTHER, not the app's key): the debug build
    # holds it and the release build below does not.
    KEYHEX="$(tr -d '[:space:]' < "$KEY")"; DEVHEX="$(tr -d '[:space:]' < "$OTHER")"
    mkdir -p "$H/src/debug/keliver"; cp "$OTHER" "$H/src/debug/keliver/portal_ed25519.pub"
    ( cd "$APP" && ./gradlew --console=plain -p host-android assembleDebug > "$DISP/assemble.log" 2>&1 ); rc=$?
    if [ "$rc" = 0 ]; then
      apk="$(find "$H/build/outputs/apk" -name '*.apk' | head -1)"
      ok "assembleDebug succeeded: $(basename "$apk"), $(wc -c < "$apk" | tr -d ' ') bytes"
      unzip -p "$apk" assets/keliver/portal_ed25519.pub | tr -d '[:space:]' | cmp -s - <(tr -d '[:space:]' < "$KEY") \
        && ok "the APK embeds exactly the scaffolded public key" || bad "the APK's embedded key differs"
      # The listing first: under pipefail, grep -q stopping early could end unzip with SIGPIPE.
      unzip -l "$apk" > "$DISP/apk-listing.txt" 2>&1
      grep -q ' AndroidManifest.xml$' "$DISP/apk-listing.txt" && ok "the APK has a manifest" || bad "the APK has no manifest"
      find "$H/build/generated/source/buildConfig/debug" -name BuildConfig.java -exec cat {} + | grepq -q 'KELIVER_UPDATES = "live"' \
        && ok "the debug build, keliver.updates empty, takes live updates" || bad "the debug build's KELIVER_UPDATES is not live"
      find "$H/build/generated/source/buildConfig/debug" -name BuildConfig.java -exec cat {} + > "$DISP/debug-buildconfig.txt"
      # KELIVER_RELEASE_PUBLIC_KEY_HEX keeps the app's key on purpose: a debug variant of this module in an app that is
      # not debuggable reads it, never the development key (KeliverHost.kt, buildValue). No other field may hold it.
      grep -q "KELIVER_PUBLIC_KEY_HEX = \"$DEVHEX\"" "$DISP/debug-buildconfig.txt" \
        && grep -q "KELIVER_RELEASE_PUBLIC_KEY_HEX = \"$KEYHEX\"" "$DISP/debug-buildconfig.txt" \
        && ! grep -v 'KELIVER_RELEASE_PUBLIC_KEY_HEX' "$DISP/debug-buildconfig.txt" | grep -q "$KEYHEX" \
        && grep -q 'KELIVER_DEBUG_KEY = true' "$DISP/debug-buildconfig.txt" \
        && ok "debug key: the debug build trusts src/debug/keliver/portal_ed25519.pub, not the app's key, and packages no asset of it" \
        || bad "debug key: the debug BuildConfig: $(grep -E 'KELIVER_(RELEASE_)?(NEXT_)?PUBLIC|KELIVER_DEBUG' "$DISP/debug-buildconfig.txt" | tr '\n' ' ')"
    else
      bad "assembleDebug failed (rc=$rc): $(grep -E '^e: |What went wrong' -A2 "$DISP/assemble.log" | head -6 | tr '\n' ' ')"
    fi
    ( cd "$APP" && ./gradlew --console=plain -p host-android testDebugUnitTest > "$DISP/unit-tests.log" 2>&1 ); rc=$?
    [ "$rc" = 0 ] && ok "the host kit's JVM tests pass (testDebugUnitTest)" \
      || bad "the host kit's JVM tests failed (rc=$rc): $(grep -E 'FAILED|What went wrong' -A2 "$DISP/unit-tests.log" | head -6 | tr '\n' ' ')"
    fw="$H/build/test-results/testDebugUnitTest/TEST-com.example.demo.host.FrameWindowTest.xml"
    [ -f "$fw" ] && grep -q 'failures="0" errors="0"' "$fw" && ! grep -q 'tests="0"' "$fw" \
      && ok "M4: the frame window's tests ran: $(grep -o 'tests="[0-9]*"' "$fw" | head -1)" || bad "M4: the frame window's tests did not run, or failed"
    cr="$H/build/test-results/testDebugUnitTest/TEST-com.example.demo.host.CrashRollbackTest.xml"
    [ -f "$cr" ] && grep -q 'failures="0" errors="0"' "$cr" && ! grep -q 'tests="0"' "$cr" \
      && ok "WS6: crash rollback's tests ran: $(grep -o 'tests="[0-9]*"' "$cr" | head -1)" || bad "WS6: crash rollback's tests did not run, or failed"
    spt="$H/build/test-results/testDebugUnitTest/TEST-com.example.demo.host.StartPolicyTest.xml"
    [ -f "$spt" ] && grep -q 'failures="0" errors="0"' "$spt" && ! grep -q 'tests="0"' "$spt" \
      && ok "start policy: its decision's tests ran: $(grep -o 'tests="[0-9]*"' "$spt" | head -1)" || bad "start policy: its tests did not run, or failed"
    rs="$H/build/test-results/testDebugUnitTest/TEST-com.example.demo.host.ReportSendTest.xml"
    [ -f "$rs" ] && grep -q 'failures="0" errors="0"' "$rs" && ! grep -q 'tests="0"' "$rs" \
      && ok "W6: the report sender's tests ran (a collector that closes loses no report): $(grep -o 'tests="[0-9]*"' "$rs" | head -1)" || bad "W6: the report sender's tests did not run, or failed"
    dlt="$H/build/test-results/testDebugUnitTest/TEST-com.example.demo.host.DebugBundleLinkTest.xml"
    [ -f "$dlt" ] && grep -q 'failures="0" errors="0"' "$dlt" && ! grep -q 'tests="0"' "$dlt" \
      && ok "ED3: the debug link's tests ran: $(grep -o 'tests="[0-9]*"' "$dlt" | head -1)" || bad "ED3: the debug link's tests did not run, or failed"
    hpt="$H/build/test-results/testDebugUnitTest/TEST-com.example.demo.host.HostPrefetchTest.xml"
    [ -f "$hpt" ] && grep -q 'failures="0" errors="0"' "$hpt" && ! grep -q 'tests="0"' "$hpt" \
      && ok "NF4: the first request's prefetch tests ran: $(grep -o 'tests="[0-9]*"' "$hpt" | head -1)" || bad "NF4: the prefetch tests did not run, or failed"
    # The race test shared with the iOS host (the same file): 1,000 runs each, never two sends.
    hrt="$H/build/test-results/testDebugUnitTest/TEST-com.example.demo.host.HostPrefetchRaceTest.xml"
    [ -f "$hrt" ] && grep -q 'failures="0" errors="0"' "$hrt" && grep -q 'tests="2"' "$hrt" \
      && ok "NF4: the prefetch's race tests ran (arm, UI start, take and discard racing, 1,000 runs each): $(grep -o 'tests="[0-9]*"' "$hrt" | head -1)" \
      || bad "NF4: the prefetch's race tests did not run, or failed"
    # A release build with an http:// server is refused.
    ( cd "$APP" && ./gradlew --console=plain -p host-android assembleRelease > "$DISP/assemble-release.log" 2>&1 ); rc=$?
    [ "$rc" != 0 ] && grep -q "A release build needs https:// servers" "$DISP/assemble-release.log" \
      && ok "a release build with an http:// server fails" || bad "release with http server: rc=$rc"
    # Debug-only surfaces (K1's audit): a release build with https servers, keliver.updates=live
    # asked for, is not debuggable, has DEBUG false and no live updates, and exports nothing but
    # its launcher activity unless a permission guards it (AndroidX's profile installer: DUMP).
    ( cd "$APP" && ./gradlew --console=plain -p host-android assembleRelease \
        -Pkeliver.bundleServer=https://bundles.example.com -Pkeliver.updates=live > "$DISP/assemble-release-https.log" 2>&1 ); rc=$?
    [ "$rc" = 0 ] && grep -q '^keliver: this build runs bundles from sequence 0$' "$DISP/assemble-release-https.log" \
      && grep -q 'warning: keliver.minSequence is 0 (gradle.properties), so a new install runs any bundle your key ever signed' "$DISP/assemble-release-https.log" \
      && ! grep -q '^keliver: this build runs bundles' "$DISP/assemble.log" \
      && ok "a release build says it runs bundles from sequence 0 and warns, naming keliver.minSequence; a debug build says nothing" \
      || bad "a release build's lowest sequence of 0 is silent (rc=$rc)"
    ( cd "$APP" && ./gradlew --console=plain -p host-android preReleaseBuild \
        -Pkeliver.bundleServer=https://bundles.example.com -Pkeliver.minSequence=42 > "$DISP/min-42.log" 2>&1 ); rc=$?
    [ "$rc" = 0 ] && grep -q '^keliver: this build runs bundles from sequence 42; a new install shows no bundle until one at 42 or above is published' "$DISP/min-42.log" \
      && ! grep -q 'keliver.minSequence is 0' "$DISP/min-42.log" \
      && ok "with keliver.minSequence=42 it says so, and what happens until 42 is published" || bad "keliver.minSequence=42 (rc=$rc)"
    refused=0
    for name in keliver.minSequenc keliver.minsequence keliver.min.sequence keliverMinSequence; do
      ( cd "$APP" && ./gradlew --console=plain -p host-android help "-P$name=42" > "$DISP/min-typo.log" 2>&1 ) \
        || { grep -q "$name: did you mean keliver.minSequence?" "$DISP/min-typo.log" && refused=$((refused+1)); }
    done
    [ "$refused" = 4 ] && ok "a misspelled keliver.minSequence fails the build, naming it (4 spellings)" || bad "a misspelled keliver.minSequence: $refused of 4 refused"
    rel_apk="$(find "$H/build/outputs/apk/release" -name '*.apk' 2>/dev/null | head -1)"
    aapt2="$(ls -d "$SDK"/build-tools/*/aapt2 2>/dev/null | sort -V | tail -1)"
    if [ "$rc" = 0 ] && [ -n "$rel_apk" ] && [ -n "$aapt2" ]; then
      find "$H/build/generated/source/buildConfig/release" -name BuildConfig.java -exec cat {} + > "$DISP/release-buildconfig.txt"
      grep -q 'boolean DEBUG = false' "$DISP/release-buildconfig.txt" && grep -q 'KELIVER_UPDATES = "on-resume"' "$DISP/release-buildconfig.txt" \
        && ok "debug surfaces: a release build has DEBUG false, and keliver.updates=live becomes on-resume there" \
        || bad "debug surfaces: the release BuildConfig: $(grep -E 'DEBUG|KELIVER_UPDATES' "$DISP/release-buildconfig.txt" | tr '\n' ' ')"
      # The app's key is found in the release's code (the search sees keys); the debug build's is nowhere.
      unzip -p "$rel_apk" 'classes*.dex' > "$DISP/release-dex.bin"
      unzip -l "$rel_apk" > "$DISP/release-listing.txt" 2>&1
      unzip -p "$rel_apk" > "$DISP/release-every-entry.bin"
      grep -q "KELIVER_PUBLIC_KEY_HEX = \"$KEYHEX\"" "$DISP/release-buildconfig.txt" && ! grep -q "$DEVHEX" "$DISP/release-buildconfig.txt" \
        && grep -q 'KELIVER_DEBUG_KEY = false' "$DISP/release-buildconfig.txt" \
        && grep -aq "$KEYHEX" "$DISP/release-dex.bin" && ! grep -aq "$DEVHEX" "$DISP/release-dex.bin" \
        && ! grep -aq "$DEVHEX" "$DISP/release-every-entry.bin" && ! grep -q 'src/debug' "$DISP/release-listing.txt" \
        && ok "debug key: the release build's BuildConfig and APK do not hold it (they hold the app's key)" \
        || bad "debug key: a release build holds the debug key, or not the app's"
      "$aapt2" dump xmltree --file AndroidManifest.xml "$rel_apk" > "$DISP/release-manifest.txt" 2>&1
      cat > "$DISP/manifest-exposed.py" <<'PY'
import re, sys
# The aapt2 tree: an element line "E: name (line=N)", its attributes "A: …" below it, indented deeper.
lines = open(sys.argv[1]).read().splitlines()
problems, i = [], 0
def indent(l): return len(l) - len(l.lstrip())
for i, l in enumerate(lines):
    s = l.strip()
    if 'debuggable' in s and s.endswith('=true'): problems.append('the application is debuggable')
    m = re.match(r'E: (activity|activity-alias|receiver|service|provider) ', s)
    if not m: continue
    body, own, j = [], [], i + 1
    while j < len(lines) and indent(lines[j]) > indent(l):
        t = lines[j].strip()
        body.append(t)
        if t.startswith('A: ') and indent(lines[j]) == indent(l) + 2: own.append(t)
        j += 1
    exported = any(':exported(' in a and a.endswith('=true') for a in own)
    guarded = any(':permission(' in a for a in own)
    launcher = any('android.intent.category.LAUNCHER' in b for b in body)
    if exported and not guarded and not (m.group(1) in ('activity', 'activity-alias') and launcher):
        name = next((a for a in own if ':name(' in a), '?')
        problems.append(f'{m.group(1)} {name} is exported without a permission')
print('; '.join(problems))
PY
      exposed="$(python3 "$DISP/manifest-exposed.py" "$DISP/release-manifest.txt")"
      [ -z "$exposed" ] && ok "debug surfaces: a release build is not debuggable and exports only its launcher, or what a permission guards" \
        || bad "debug surfaces: $exposed"
      # ED3: the debug link. The positive control first: the debug APK has its filter and its
      # class, so the release check below can see them.
      dbg_apk="$(find "$H/build/outputs/apk/debug" -name '*.apk' 2>/dev/null | head -1)"
      "$aapt2" dump xmltree --file AndroidManifest.xml "$dbg_apk" > "$DISP/debug-manifest.txt" 2>&1
      # The dex files to a file first: `grep -q` stops at the first match, and under pipefail the
      # unzip it cut off would turn a match into a failure.
      dex_has(){ unzip -p "$1" 'classes*.dex' > "$DISP/dex.bin" 2>/dev/null && LC_ALL=C grep -aqE "$2" "$DISP/dex.bin"; }
      grep -q '"keliver-com.example.demo"' "$DISP/debug-manifest.txt" && grep -q '"keliver-debug"' "$DISP/debug-manifest.txt" \
        && grep -q 'KeliverDebugLinkActivity' "$DISP/debug-manifest.txt" && dex_has "$dbg_apk" 'KeliverDebugLinkActivity' && dex_has "$dbg_apk" 'DebugBundleLink' \
        && ok "ED3: the debug APK has the debug link (its intent filter for keliver-com.example.demo://keliver-debug, its activity and check in the dex)" \
        || bad "ED3: the debug APK lacks the debug link: the release check would prove nothing"
      ! grep -qE 'keliver-debug|keliver-com\.example\.demo|KeliverDebugLinkActivity' "$DISP/release-manifest.txt" \
        && ! dex_has "$rel_apk" 'KeliverDebugLinkActivity|DebugBundleLink|keliver-debug' \
        && ok "ED3: the release APK has no debug link: no intent filter or activity in its manifest, no handler class in its dex" \
        || bad "ED3: the release APK carries the debug link"
    else
      bad "debug surfaces: no release build to check (rc=$rc, apk '${rel_apk}', aapt2 '${aapt2}')"
    fi
    # Baseline profiles (docs/DEVICE_HOST.md, "Baseline profiles"): keliver.hostBaselineProfile takes
    # true, false or nothing; false configures on the template's AGP and leaves the host library's
    # rules out of the release build's merged profile. The published host library before 0.5.0
    # carries no profile, so with it this checks only that the opt-out configures and merges on the
    # template's AGP (an AGP without the DSL fails here); with one that carries it, that the rules go.
    agp="$(sed -n "s/.*id 'com.android.application' version '\([^']*\)'.*/\1/p" "$H/build.gradle")"
    ( cd "$APP" && ./gradlew --console=plain -p host-android help -Pkeliver.hostBaselineProfile=maybe > "$DISP/bp-bad.log" 2>&1 ); rc=$?
    [ "$rc" != 0 ] && grep -q "keliver.hostBaselineProfile must be true, false or empty (got 'maybe')" "$DISP/bp-bad.log" \
      && ok "baseline profile: keliver.hostBaselineProfile=maybe fails the build, naming the value" \
      || bad "baseline profile: a bad keliver.hostBaselineProfile was not refused (rc=$rc)"
    # The host library's rules in a merged profile; 0 when there is no merged profile at all (AGP
    # writes none when no dependency contributes one).
    bp_rules() { local n; n="$(grep -cE '^(HSPL|L)dev/keliver/(treehouse|protocol|widget)/\*\*;' "$1" 2>/dev/null)"; echo "${n:-0}"; }
    bp_merge() { # <on|off> [gradle args...]: the release build's merged profile, copied to $DISP/bp-<on|off>.txt
      local label="$1"; shift
      rm -rf "$H/build/intermediates/merged_art_profile" "$DISP/bp-$label.txt"
      ( cd "$APP" && ./gradlew --console=plain -p host-android mergeReleaseArtProfile \
          -Pkeliver.bundleServer=https://bundles.example.com "$@" > "$DISP/bp-$label.log" 2>&1 ) || return 1
      local merged; merged="$(find "$H/build/intermediates/merged_art_profile/release" -name baseline-prof.txt 2>/dev/null | head -1)"
      [ -z "$merged" ] || cp "$merged" "$DISP/bp-$label.txt"
    }
    bp_merge on; bp_rc_on=$?
    bp_merge off -Pkeliver.hostBaselineProfile=false; bp_rc_off=$?
    n_on="$(bp_rules "$DISP/bp-on.txt")"; n_off="$(bp_rules "$DISP/bp-off.txt")"
    if [ "$bp_rc_on" != 0 ] || [ "$bp_rc_off" != 0 ]; then
      bad "baseline profile: mergeReleaseArtProfile on AGP $agp (or its merged profile): default rc=$bp_rc_on, opted out rc=$bp_rc_off: $(grep -E 'What went wrong' -A3 "$DISP/bp-off.log" "$DISP/bp-on.log" | head -6 | tr '\n' ' ')"
    elif [ "$n_off" != 0 ]; then
      bad "baseline profile: keliver.hostBaselineProfile=false left $n_off of the host library's rules in the merged profile (AGP $agp)"
    elif [ "$n_on" -gt 0 ]; then
      ok "baseline profile: on AGP $agp the release build merges the host library's $n_on rules by default, and none with keliver.hostBaselineProfile=false"
    else
      ok "baseline profile: on AGP $agp keliver.hostBaselineProfile=false configures and merges (this host library version carries no profile, so there was nothing to remove)"
    fi
    # A debug key that is not a key fails the BUILD too; without the file the debug build trusts the app's.
    printf 'garbage\n' > "$H/src/debug/keliver/portal_ed25519.pub"
    ( cd "$APP" && ./gradlew --console=plain -p host-android preDebugBuild > "$DISP/bad-debugkey.log" 2>&1 ); rc=$?
    [ "$rc" != 0 ] && grep -q "src/debug/keliver/portal_ed25519.pub is not a 64-hex-digit Ed25519 public key" "$DISP/bad-debugkey.log" \
      && ok "debug key: a malformed one fails the build, naming the file" || bad "debug key: a malformed one did not fail the build (rc=$rc)"
    rm -rf "$H/src/debug/keliver"
    ( cd "$APP" && ./gradlew --console=plain -p host-android generateDebugBuildConfig > "$DISP/no-debugkey.log" 2>&1 ); rc=$?
    find "$H/build/generated/source/buildConfig/debug" -name BuildConfig.java -exec cat {} + > "$DISP/debug-buildconfig.txt"
    [ "$rc" = 0 ] && grep -q "KELIVER_PUBLIC_KEY_HEX = \"$KEYHEX\"" "$DISP/debug-buildconfig.txt" && grep -q 'KELIVER_DEBUG_KEY = false' "$DISP/debug-buildconfig.txt" \
      && ok "debug key: without the file a debug build trusts the app's key" || bad "debug key: the debug build without the file (rc=$rc)"
    # A key that is not a key fails the BUILD.
    printf 'garbage\n' > "$H/src/main/assets/keliver/portal_ed25519.pub"
    ( cd "$APP" && ./gradlew --console=plain -p host-android assembleDebug > "$DISP/assemble-badkey.log" 2>&1 ); rc=$?
    [ "$rc" != 0 ] && grep -q "not a 64-hex-digit Ed25519 public key" "$DISP/assemble-badkey.log" \
      && ok "a malformed embedded key fails the build" || bad "a malformed key did not fail the build (rc=$rc)"
    ( cd "$APP" && ./gradlew -p host-android --stop > /dev/null 2>&1 )
  fi
fi

echo "=== NF2: the Zipline line follows the app's Keliver version (keliver-runtime-line.sh)"
# The app above names 0.4.1: upstream Zipline 1.22.0 on Kotlin 2.2.0, as before.
grep -q "^  id 'app.cash.zipline' version '1.22.0'$" "$H/build.gradle" && grep -q "implementation 'app.cash.zipline:zipline:1.22.0'" "$H/build.gradle" \
  && grep -q "implementation 'app.cash.zipline:zipline-loader:1.22.0'" "$H/build.gradle" && grep -q "id 'org.jetbrains.kotlin.android' version '2.2.0'" "$H/build.gradle" \
  && ! grep -q 'dev\.keliver\.zipline' "$H/build.gradle" && grep -q "^  id 'app.cash.zipline' // IR rewrite" "$L/build.gradle" \
  && grep -q "implementation 'app.cash.zipline:zipline:1.22.0'" "$L/build.gradle" && ! grep -q 'dev\.keliver\.zipline:' "$L/build.gradle" \
  && ok "NF2: a 0.4.1 app's host and library keep upstream Zipline 1.22.0 on Kotlin 2.2.0" || bad "NF2: the 0.4.1 app's host changed its Zipline"
for v in 0.5.0 0.5.1-SNAPSHOT; do
  APPF="$DISP/fork-${v//./-}"; mkdir -p "$APPF/src/jsMain/kotlin/screens"
  printf '{ "screensDir": "src/jsMain/kotlin/screens", "appRuntime": { "keliverVersion": "%s", "widgetVersion": 1 } }\n' "$v" > "$APPF/keliver.portal.json"
  cp "$APP/settings.gradle" "$APPF/"; cp "$APP/src/jsMain/kotlin/screens/home.kt" "$APPF/src/jsMain/kotlin/screens/"
  keliver_require_isolated_store "$DISP" "$APPF" > /dev/null || { echo "isolation guard refused" >&2; exit 2; }
  out="$( cd "$APPF" && "$SCAFFOLD" --bundle-server "$SERVER" --public-key-file "$KEY" 2>&1 )"; rc=$?
  HF="$APPF/host-android/build.gradle"
  [ "$rc" = 0 ] && grep -q "^  id 'dev.keliver.zipline' version '1.28.0-keliver.3'$" "$HF" \
    && grep -q "implementation 'dev.keliver.zipline:zipline:1.28.0-keliver.3'" "$HF" && grep -q "implementation 'dev.keliver.zipline:zipline-loader:1.28.0-keliver.3'" "$HF" \
    && grep -q "id 'org.jetbrains.kotlin.android' version '2.4.21'" "$HF" && grep -q "id 'org.jetbrains.compose' version '1.12.2'" "$HF" \
    && grep -q "implementation 'dev.keliver:keliver-treehouse-host:$v'" "$HF" && ! grep -qE "['\"]app\.cash\.zipline['\":]" "$HF" \
    && ok "NF2: an app on $v gets Keliver's Zipline fork (plugin dev.keliver.zipline, its libraries) on Kotlin 2.4.21, Compose 1.12.2" \
    || bad "NF2: the host of an app on $v (rc=$rc): $(grep -hE 'zipline|kotlin.android|org.jetbrains.compose' "$HF" 2>/dev/null | tr -s ' ' | tr '\n' '|') $(printf '%s' "$out" | tail -2 | tr '\n' ' ')"
  # NF5 H0: the 0.5 line's KeliverLine.kt hands Treehouse the host features that line's
  # HostFeatures.kt declares, and passes TreehouseContent's back gate through.
  KF="$APPF/host-android/src/main/kotlin/com/example/demo/host/KeliverLine.kt"
  [ -n "$PHL" ] && sed -e 's/@@PACKAGE@@/com.example.demo.host/' -e 's/@@OWNS_COIL_SINGLETON@@/true/' "$PHL/src/line-0.5/kotlin/KeliverLine.kt" | cmp -s - "$KF" \
    && grep -q '^internal const val KELIVER_LINE = "0.5"$' "$KF" && grep -q '    get() = HostFeatures.declaredWith(httpBound)' "$KF" \
    && grep -q '    val spec = object : KeliverSpec<PortalPresenter>(httpBound = apiBase != null) {' "${KF%/*}/KeliverHost.kt" \
    && grep -q '    backEnabled = backEnabled,' "$KF" \
    && sed 's/@@PACKAGE@@/com.example.demo.host/' "$PHL/src/line-0.5/kotlin/HostFeatures.kt" | cmp -s - "${KF%/*}/HostFeatures.kt" \
    && ok "NF5 H0: an app on $v gets the 0.5 line's KeliverLine.kt and HostFeatures.kt (host features handed over, the back gate passed through)" \
    || bad "NF5 H0: the KeliverLine.kt or HostFeatures.kt of an app on $v"
  # A guest that does not answer, or needs too much memory, is ended: this line's two settings, handed to Treehouse.
  KH="${KF%/*}/KeliverHost.kt"
  [ "$(grep -c 'val guestTurnLimitMillis: Long = 10_000,$' "$KH")" = 1 ] && [ "$(grep -c 'val guestMemoryLimitBytes: Long = 256L \* 1024 \* 1024,$' "$KH")" = 1 ] \
    && grep -q '      override val guestTurnLimitMillis get() = config.guestTurnLimitMillis$' "$KH" \
    && grep -q '      override val guestMemoryLimitBytes get() = config.guestMemoryLimitBytes$' "$KH" \
    && grep -q '      guestTurnLimitMillis = guestTurnLimitMillis,$' "$KH" && grep -q '      guestMemoryLimitBytes = guestMemoryLimitBytes,$' "$KH" \
    && ok "guest limits: the host of an app on $v ends a guest after 10 s in one task or at 256 MiB, and both are settings" \
    || bad "guest limits: the host of an app on $v"
  # What the guest prints goes to the log of a debug build, and of a release build only by the setting.
  [ "$(grep -c 'val guestLogInRelease: Boolean = false,$' "$KH")" = 1 ] && [ "$(grep -c 'guestLogInRelease: Boolean = false,$' "$KH")" = 2 ] \
    && grep -q '      guestLogInRelease = guestLogInRelease,$' "$KH" \
    && grep -q '^        guestPrints = showsDeveloperText || config.guestLogInRelease,$' "$KH" \
    && grep -q '^    if (guestPrints) writeGuestLog(level, message, throwable)$' "$KH" && [ -f "$(dirname "$KH" | sed 's#/main/#/test/#')/GuestLogTest.kt" ] \
    && ok "guest prints: the release host of an app on $v drops them unless guestLogInRelease is set, and has the test" \
    || bad "guest prints: the host of an app on $v"
  # MS4-14b: the 0.5 line's Material 3 theme (system light/dark, dynamic colour a one-line opt-in, off) around the content, its
  # Android platform file, and the material3 dependency it compiles against.
  [ -n "$PHL" ] && grep -q '^internal fun KeliverTheme(content: @Composable () -> Unit) {$' "$KF" && grep -q 'isSystemInDarkTheme()' "$KF" \
    && grep -q '^private const val DYNAMIC_COLOR: Boolean = false$' "$KF" && grep -q '^  KeliverTheme {$' "$KF" \
    && sed -e 's/@@PACKAGE@@/com.example.demo.host/' -e 's/@@OWNS_COIL_SINGLETON@@/true/' "$PHL/src/line-0.5/android/KeliverPlatformTheme.kt" | cmp -s - "${KF%/*}/KeliverPlatformTheme.kt" \
    && grep -q 'dynamicDarkColorScheme' "${KF%/*}/KeliverPlatformTheme.kt" && grep -q 'OWNS_WINDOW: Boolean = true$' "${KF%/*}/KeliverPlatformTheme.kt" \
    && grep -q "implementation 'org.jetbrains.compose.material3:material3:" "$HF" \
    && ok "MS4-14b: an app on $v gets the Material 3 theme around its content (light/dark from the system, dynamic colour off), the Android platform file and material3" \
    || bad "MS4-14b: the Material 3 theme, KeliverPlatformTheme.kt or the material3 dependency of an app on $v"
  # The host's look and the system bars' icons: the setting and the window's theme for every 0.5 app; what the guest says of the icons
  # only with libraries of 0.5.1, whose API the files for 0.5.0 must not name.
  BARS="no-guest-bars"; [ "$v" = 0.5.0 ] || BARS="guest-bars"
  [ -n "$PHL" ] && sed 's/@@PACKAGE@@/com.example.demo.host/' "$PHL/src/line-0.5/groups/$BARS.kt" | cmp -s - "${KF%/*}/GuestBarsGroup.kt" \
    && sed 's/@@PACKAGE@@/com.example.demo.host/' "$PHL/src/line-0.5/groups/$BARS-level.kt" | cmp -s - "${KF%/*}/GuestBarsLevel.kt" \
    && ok "system bars: the host of an app on $v takes $BARS.kt" || bad "system bars: GuestBarsGroup.kt or GuestBarsLevel.kt of an app on $v"
  grep -qx 'keliver.look=' "$APPF/host-android/gradle.properties" && grep -q "buildConfigField 'String', 'KELIVER_LOOK'" "$HF" \
    && grep -q 'android:theme="@style/Keliver.Look.${keliverLook}"' "$APPF/host-android/src/main/AndroidManifest.xml" \
    && grep -q "manifestPlaceholders\['keliverLook'\]" "$HF" \
    && [ -f "$APPF/host-android/src/main/res/values/keliver_look.xml" ] && [ -f "$APPF/host-android/src/main/res/values-night/keliver_look.xml" ] \
    && grep -q '^  KeliverPage(host.look, host.systemBarIcons, modifier) {$' "${KF%/*}/KeliverScreen.kt" \
    && ! grep -rq 'keliver.look\|KELIVER_LOOK\|Keliver.Look' "$H/build.gradle" "$H/gradle.properties" "$H/src" \
    && ok "look: an app on $v has keliver.look, from the window before the first frame on; the 0.4 host has none" \
    || bad "look: keliver.look, its theme or its use, in the host of an app on $v"
  # A link's query keys that the app does not allow are named in a debug build's log (src/line-0.5/patches/KeliverRoute.kt.edits).
  [ -n "$PHL" ] && grep -qx '      sayLeftOut(leftOut)' "${KF%/*}/KeliverRoute.kt" && ! grep -rq 'sayLeftOut' "$H/src" \
    && sed 's/@@PACKAGE@@/com.example.demo.host/' "$PHL/src/line-0.5/test/kotlin/KeliverRouteKeysTest.kt" | cmp -s - "$APPF/host-android/src/test/kotlin/com/example/demo/host/KeliverRouteKeysTest.kt" \
    && ok "route keys: an app on $v names the query keys it leaves out, with the test; the 0.4 host is as it was" \
    || bad "route keys: KeliverRoute.kt or its test, in the host of an app on $v"
  # MS4-04: the line declares schema-mismatch reports, and its own test file (not the shared
  # HostFeaturesTest.kt, which the 0.4.1 manifests hold) checks what the feature does.
  TF="$APPF/host-android/src/test/kotlin/com/example/demo/host/SchemaMismatchReportsTest.kt"
  [ -n "$PHL" ] && grep -q '^    "keliver.schemaMismatchReports@1",$' "${KF%/*}/HostFeatures.kt" \
    && sed 's/@@PACKAGE@@/com.example.demo.host/' "$PHL/src/line-0.5/test/kotlin/SchemaMismatchReportsTest.kt" | cmp -s - "$TF" \
    && grep -q '^internal abstract class KeliverEventListener : EventListener() {$' "$KF" \
    && ok "MS4-04: an app on $v declares schema-mismatch reports, with the 0.5 line's own test of them" \
    || bad "MS4-04: the schema-mismatch declaration or its test, for an app on $v"
  # NF5 A5: the 0.5 line's edits to the shared host files (src/line-0.5/patches/*.edits, keliver-line-edits.py): the cached first
  # frame's calls in the start (mode, lookup, loaded release, stop), session() beside a deprecated discardPrefetched(), the loading
  # screen's frame and the route; every one a no-op while HostFeatures.cachedFrames is off. The 0.4 line's files are byte for byte
  # (L2, below).
  KH="${KF%/*}/KeliverHost.kt"; KS="${KF%/*}/KeliverScreen.kt"
  [ -n "$PHL" ] && grep -q '^    KeliverCachedFrames.beginStart()$' "$KH" \
    && grep -q 'KeliverCachedFrames.startChosen($' "$KH" && grep -q 'belowFloor = HostFeatures.cachedFrames && cachedBelowFloor(prefs.longOrNull(lastGoodSequenceKey(cacheName)), floor()),' "$KH" \
    && grep -q 'else -> KeliverCachedFrames.lookupNamed(answer.manifestSha256)' "$KH" \
    && grep -q 'KeliverCachedFrames.codeLoaded(release.sequence, sha256, release.moduleDigest)' "$KH" \
    && grep -q 'if (manifestUrl == null) KeliverCachedFrames.codeLoadedFromCache(release.sequence, release.moduleDigest)' "$KH" \
    && grep -q 'KeliverCachedFrames.loadFailed()' "$KH" && grep -q '^  fun session(id: String?) {$' "$KH" \
    && grep -q 'KeliverCachedFrames.session(id, frameStore)' "$KH" && ! grep -q 'ReplaceWith' "$KH" \
    && grep -B8 '^  fun discardPrefetched() {$' "$KH" | grepq -q '^  @Deprecated($' \
    && grep -q 'KeliverLoadingFrame(frameWidgets, route?.encode(), loading)' "$KS" && grep -q 'route = route?.encode(),' "$KS" \
    && grep -q 'keliver.session(userId)' "${KF%/*}/HostApp.kt" && ! grep -q 'keliver.discardPrefetched()' "${KF%/*}/HostApp.kt" \
    && [ -f "${KF%/*}/KeliverPlatformFrames.kt" ] \
    && ok "NF5 A5: an app on $v gets the cached first frame's calls in its start, session() with a deprecated discardPrefetched(), the loading screen's frame and the route's key (off as shipped)" \
    || bad "NF5 A5: the 0.5 line's edits to KeliverHost.kt, KeliverScreen.kt or HostApp.kt, or its KeliverPlatformFrames.kt, for an app on $v"
  # A screen opened without a route can close itself: by default its activity finishes.
  [ -n "$PHL" ] && grep -qF 'app.launchRoute(route?.encode().orEmpty(), ScreenHost(onClose))' "$KH" && ! grep -q 'route == null ||' "$KH" \
    && grep -q 'route == null ||' "$H/src/main/kotlin/com/example/demo/host/KeliverHost.kt" \
    && ok "close: on $v a screen without a route can close itself (its activity finishes, or the app's onClose); the 0.4 line calls launch() as before" \
    || bad "close: the host of an app on $v does not give a screen without a route its close"
  # The 0.5 line's services: HostHttp serves every field of a request and holds both bodies to the size limit, HostStorage is bound
  # over the guest's own database, both by the libraries' names, with the line's own tests. The 0.4 line's files are byte for byte.
  KT="$APPF/host-android/src/test/kotlin/com/example/demo/host"
  [ -n "$PHL" ] && grep -q '^    request.servingRefusal(maxBodyBytes)?.let { why ->$' "${KF%/*}/OkHttpHostHttp.kt" \
    && grep -q '^      request.queryPairs().forEach' "${KF%/*}/OkHttpHostHttp.kt" && grep -q '^ *request.responseOf($' "${KF%/*}/OkHttpHostHttp.kt" \
    && grep -q '^    request.level > 1 -> ' "${KF%/*}/HostPrefetch.kt" \
    && grep -q 'zipline.bind<HostHttpProvider>(dev.keliver.http.HOST_HTTP_SERVICE, EraHostHttp(if (held)' "$KH" \
    && grep -q 'zipline.bind<dev.keliver.storage.HostStorage>(dev.keliver.storage.HOST_STORAGE_SERVICE, SqlHostStorage(sql))' "$KH" \
    && sed 's/@@PACKAGE@@/com.example.demo.host/' "$PHL/src/line-0.5/kotlin/SqlHostStorage.kt" | cmp -s - "${KF%/*}/SqlHostStorage.kt" \
    && grep -q "implementation 'dev.keliver:keliver-storage:$v'" "$HF" \
    && [ -f "$KT/OkHttpHostHttpLevel2Test.kt" ] && [ -f "$KT/HostServicesFeatureTest.kt" ] && [ -f "$KT/OwnStorageRefusedTest.kt" ] \
    && grep -q 'catch (e: dev.keliver.capabilities.HostHttpFailed)' "$KT/RequestPolicyTest.kt" \
    && grep -q '"failed (HostHttpFailed)" in it' "$KT/HostPrefetchTest.kt" \
    && ! grep -q 'HostStorage\|HOST_HTTP_CAPABILITY_2' "$H/src/main/kotlin/com/example/demo/host/KeliverHost.kt" \
    && [ ! -e "$H/src/main/kotlin/com/example/demo/host/SqlHostStorage.kt" ] \
    && ok "HTTP and storage: an app on $v gets HostHttp level 2 (bytes, repeated names, the size limit) and HostStorage in its database; the 0.4 line has neither" \
    || bad "HTTP and storage: the 0.5 line's HostHttp edits, SqlHostStorage.kt, their bindings or their tests, for an app on $v"
  # A start does not wait for a slow server: the stored release shows after SHOW_STORED_AFTER_MILLIS, what is newer is an update.
  early=0
  for f in EarlyStart.kt GatedHostSqlDriver.kt; do
    sed 's/@@PACKAGE@@/com.example.demo.host/' "$PHL/src/line-0.5/kotlin/$f" | cmp -s - "${KF%/*}/$f" && [ -f "$KT/${f%.kt}Test.kt" ] \
      && [ ! -e "$H/src/main/kotlin/com/example/demo/host/$f" ] && early=$((early+1))
  done
  [ -n "$PHL" ] && [ "$early" = 2 ] && grep -q 'showStoredInTime(steps, SHOW_STORED_AFTER_MILLIS, storedLoaded, screenOnShow) {' "$KH" \
    && grep -q 'mayShowStoredEarly(' "$KH" && grep -q 'if (gateDatabase) GatedHostSqlDriver(sqlHost, fence.calls) else sqlHost' "$KH" \
    && ok "early start: an app on $v shows its stored release after 3 s, with the tests of it, and a release that has not shown reaches no database; the 0.4 line has neither" \
    || bad "early start: EarlyStart.kt, GatedHostSqlDriver.kt, their use or their tests, for an app on $v"
  # What a start does with the stored releases: one that Zipline cannot use does not end the load, an older one than the named one is not
  # confirmed as it, and crash rollback's kept one is what a named release that does not load leaves. The 0.4 line has none of it.
  KR="${KF%/*}/CrashRollback.kt"; H4="$H/src/main/kotlin/com/example/demo/host"
  [ -n "$PHL" ] && grep -A3 '^    if (!progress.endsTheLoad(manifestUrl)) {$' "$KH" | grepq -q '^      return$' \
    && grep -q '^  fun endsTheLoad(manifestUrl: String?): Boolean = manifestUrl != null || modules >= 0$' "$KR" \
    && [ -f "$KT/StoredCopyFailureTest.kt" ] && [ -f "$KT/StoredCopyListenerTest.kt" ] \
    && grep -q '^      } else if (fellBackToKept(reason, step)) {$' "$KH" && grep -q 'keptForEngine(crash.fallBackTo(floor(), recorded), hostEngine, audience)' "$KH" \
    && grep -q '^  fun fallBackTo(floor: Long, recorded: Long?): KeptBundle? =$' "$KR" && [ -f "$KT/CrashLateReleaseTest.kt" ] \
    && grep -q 'storedIsTheNamed(answer.sequence, floor(), storedOutcome, handedOver)' "$KH" && grep -q '^          onHeldSequence = { handedOver = it },$' "$KH" \
    && grep -q 'if (hold.active) onHeldSequence?.invoke(sequence)$' "$KH" \
    && grep -q 'alreadyRuns(latest.manifestUrl == s.manifestUrls.value, s.fromCache, current, sequence)) {$' "$KH" \
    && ! grep -rq 'endsTheLoad\|fallBackTo\|storedIsTheNamed\|alreadyRuns' "$H4" \
    && ok "stored releases: an app on $v goes on after one that cannot be used, falls back to the kept one during crash rollback, and does not take an older one for the named one; the 0.4 line's files have none of it" \
    || bad "stored releases: endsTheLoad, fallBackTo, storedIsTheNamed, alreadyRuns, their use or their tests, for an app on $v"
  # wipeGuestData(), for a sign-out: every call of a guest goes through its era, and the database can be deleted while the host runs.
  sed 's/@@PACKAGE@@/com.example.demo.host/' "$PHL/src/line-0.5/kotlin/GuestWipe.kt" | cmp -s - "${KF%/*}/GuestWipe.kt" \
    && [ -f "$KT/GuestWipeTest.kt" ] && grep -q '^  suspend fun wipeGuestData(): Boolean = ' "$KH" \
    && grep -q '^        val sql = EraSqlDriver(' "$KH" && grep -q '^          val ours = EraDispatcher(Dispatchers.Main, era)$' "$KH" \
    && grep -q 'startAfterWipe(storedSequence, floor(), named, ranSequence, keptOne?.sequence)' "$KH" && grep -q '^      fromKept?.let(ziplineHttp::pinLocal)$' "$KH" \
    && grep -q '^internal fun deleteGuestDatabase(' "${KF%/*}/AndroidSqlHost.kt" \
    && ! grep -rq 'wipeGuestData' "$H/src/main/kotlin" && [ ! -e "$H/src/main/kotlin/com/example/demo/host/GuestWipe.kt" ] \
    && ok "sign-out: the host of an app on $v has wipeGuestData(), with the tests of it; the 0.4 line does not" \
    || bad "sign-out: GuestWipe.kt, its use in KeliverHost.kt or AndroidSqlHost.kt, or its test, for an app on $v"
  # The app's stricter connection to the bundle server: everything from it goes over that one client, a guest's own requests do not.
  sed 's/@@PACKAGE@@/com.example.demo.host/' "$PHL/src/line-0.5/kotlin/BundleHttpRules.kt" | cmp -s - "${KF%/*}/BundleHttpRules.kt" \
    && sed 's/@@PACKAGE@@/com.example.demo.host/' "$PHL/src/line-0.5/android/KeliverBundleHttp.kt" | cmp -s - "${KF%/*}/KeliverBundleHttp.kt" \
    && [ -f "$KT/BundleHttpTest.kt" ] && grep -q '^    val okhttp = bundleClient(server)$' "$KH" \
    && grep -q 'if (config.bundleHttp == null) okhttp else OkHttpClient(), apiBase' "$KH" \
    && [ ! -e "$H/src/main/kotlin/com/example/demo/host/KeliverBundleHttp.kt" ] && [ ! -e "$H/src/main/kotlin/com/example/demo/host/BundleHttpRules.kt" ] \
    && ok "bundle server: an app on $v can pin its keys, show a certificate and add headers (KeliverConfig.bundleHttp); the 0.4 line has no such setting" \
    || bad "bundle server: KeliverBundleHttp.kt, BundleHttpRules.kt, their use or their test, for an app on $v"
  # Keeping the content out of screenshots and the recents list: one setting, off, and every Keliver screen counts for its window.
  sed 's/@@PACKAGE@@/com.example.demo.host/' "$PHL/src/line-0.5/android/KeliverHideContent.kt" | cmp -s - "${KF%/*}/KeliverHideContent.kt" \
    && [ -f "$KT/HideContentTest.kt" ] && grep -q '^  val hideContent: Boolean = false,$' "$KH" && grep -q '^      hideContent = hideContent,$' "$KH" \
    && grep -q '^  ContentHidingEffect(host.contentHiding, screenActivity)' "${KF%/*}/KeliverScreen.kt" \
    && [ ! -e "$H/src/main/kotlin/com/example/demo/host/KeliverHideContent.kt" ] && ! grep -rq 'hideContent' "$H/src/main/kotlin" \
    && ok "hidden content: an app on $v can keep its screens out of screenshots and the recents list (hideContent, off by default); the 0.4 line has no such setting" \
    || bad "hidden content: KeliverHideContent.kt, its use in KeliverHost.kt or KeliverScreen.kt, or its test, for an app on $v"
  # HostHttp level 3: how far a request is, for a guest that asks, and a held app's waits for its gate.
  [ -n "$PHL" ] && grep -q '^    listener.reporting { counter -> exchange(request, counter) }$' "${KF%/*}/OkHttpHostHttp.kt" \
    && grep -q '^      return delegate.executeWithProgress(request, listener)$' "${KF%/*}/CallGates.kt" \
    && grep -q '^    "keliver.hostHttp@3",$' "${KF%/*}/HostFeatures.kt" \
    && [ -f "$KT/OkHttpHostHttpProgressTest.kt" ] && [ -f "$KT/CallGatesProgressTest.kt" ] \
    && ! grep -rq 'executeWithProgress\|hostHttp@3' "$H/src" \
    && ok "HTTP progress: an app on $v gets HostHttp level 3, through a held app's gate too, and its tests; the 0.4 line has none of it" \
    || bad "HTTP progress: the 0.5 line's OkHttpHostHttp.kt or CallGates.kt edits, its HostFeatures.kt or the tests, for an app on $v"
  # C16: the timing set takes the guest's composed() and splits a frame's lead with it; the no-op set, and the 0.4 line, know nothing of it.
  TS="$APPF/host-android/src/timing/kotlin/com/example/demo/host"; TN="$APPF/host-android/src/notiming/kotlin/com/example/demo/host"
  [ -n "$PHL" ] && grep -A8 '^interface KeliverTrace : ZiplineService {$' "$TS/KeliverTiming.kt" | grepq -q '^  fun composed()$' \
    && grep -q '^    override fun composed() {$' "$TS/KeliverTiming.kt" && grep -q '^      opening = Composition(timingNanos())$' "$TS/KeliverTiming.kt" \
    && grep -q '^internal class Composition(' "$TS/KeliverFrames.kt" && grep -q 'open-encode=\${openEncode.take()}"' "$TS/KeliverFrames.kt" \
    && grep -q '^internal fun timingNanos(): Long = System.nanoTime()$' "$TS/KeliverTimingClock.kt" \
    && [ -f "$APPF/host-android/src/testDebug/kotlin/com/example/demo/host/FrameSplitTest.kt" ] \
    && ! grep -rq 'composed\|timingNanos\|Composition' "$TN" \
    && ! grep -q 'fun composed\|Composition(' "$H/src/timing/kotlin/com/example/demo/host/KeliverTiming.kt" \
    && [ ! -e "$H/src/testDebug/kotlin/com/example/demo/host/FrameSplitTest.kt" ] \
    && ok "C16: the timing marks of an app on $v tell the guest's composition from its encoding (debug and benchmark only); the 0.4 line's do not" \
    || bad "C16: the 0.5 line's edits to KeliverTiming.kt or KeliverFrames.kt, their clock or their test, for an app on $v"
  # Accessibility: the saved frame's one spoken label is a string the app translates, contrast and bold text are in the frame's
  # key, and a screen's update swap goes through the line's KeliverSwapContent.
  [ -n "$PHL" ] && cmp -s "$PHL/src/line-0.5/android-res/values/keliver_strings.xml" "$APPF/host-android/src/main/res/values/keliver_strings.xml" \
    && grep -q 'stringResource(R.string.keliver_loading)' "${KF%/*}/KeliverPlatformFrames.kt" \
    && [ "$(grep -c 'loadingLabel = platformLoadingLabel(),' "$KF")" = 2 ] \
    && grep -q ';${frameAccessibilityKey(contrast, bold)};' "${KF%/*}/KeliverPlatformFrames.kt" \
    && grep -q 'KeliverSwapContent(front, back) { app, hidden ->' "$KS" \
    && grep -q 'else MessageScreen(platformLoadingLabel(), null)$' "$KS" \
    && grep -q "implementation 'dev.keliver:keliver-widget-composeui:$v'" "$HF" \
    && ok "accessibility: an app on $v gets the translatable loading label, contrast and bold text in the frame key, and the announced update swap" \
    || bad "accessibility: the loading label, the frame key or the announced update swap, for an app on $v"
  # A screen's saved state: whose it is (the person and the route), and what the log says when it is not saved or not restored.
  [ -n "$PHL" ] && grep -q '^    CompositionLocalProvider(LocalGuestStateOwner provides stateOwner, LocalGuestStateKey provides stateKey) {$' "$KF" \
    && grep -q '^  val stateKey = screenStateKey() ' "$KS" && grep -q '^                  host, app, route, stateKey, hidden = hidden,$' "$KS" \
    && grep -q '^      stateKey = stateKey,$' "$KS" \
    && grep -q '^  override fun guestStateNotSaved(reason: String) {$' "$KH" \
    && grep -A1 '^  override fun guestStateNotRestored(reason: String) {$' "$KH" | grepq -q 'if (BuildConfig.DEBUG) Log.d(TAG, ' \
    && ok "an app on $v saves its screens' state for one person and route, logs what was not saved, and in a debug build why a state was not restored" \
    || bad "the saved state's owner or its log lines, for an app on $v"
  # Every file of the host is one package: a type of the line's files that repeats a name of the shared ones does not compile, and
  # only the reference-app workflow compiles a scaffolded host (#581's second KeliverView, 2026-12-24).
  twice="$(cat "${KF%/*}"/*.kt | sed -nE 's/^((public|private|internal|data|sealed|enum|abstract|open|value|annotation|fun) )*(class|object|interface) ([A-Za-z0-9_]+).*/\4/p' | sort | uniq -d | tr '\n' ' ')"
  [ -z "$twice" ] && ok "an app on $v: no type is declared twice in the host's package" \
    || bad "an app on $v: declared twice in the host's package: $twice"
  # MS4-32 slice 2 (D1, D4): the 0.5 host is the generated root, generated-only: the generated libraries at the app's
  # version and no keliver-material; pickers and overlays are the line's "no-" files (no dependency, no level).
  KD="${KF%/*}"
  [ -n "$PHL" ] && grep -q "implementation 'dev.keliver:keliver-compose-root-composeui:$v'" "$HF" \
    && grep -q "implementation 'dev.keliver:keliver-compose-root-protocol-host:$v'" "$HF" \
    && grep -q "implementation 'dev.keliver:keliver-compose-core-composeui:$v'" "$HF" \
    && grep -q "implementation 'dev.keliver:keliver-compose-coil-composeui:$v'" "$HF" \
    && grep -q "implementation 'dev.keliver:keliver-compose-calls-composeui:$v'" "$HF" \
    && grep -q "implementation 'dev.keliver:keliver-compose-icons-core-composeui:$v'" "$HF" \
    && ! grep -q 'keliver-material' "$HF" && ! grep -q 'pickers-composeui\|overlays-composeui' "$HF" \
    && sed 's/@@PACKAGE@@/com.example.demo.host/' "$PHL/src/line-0.5/groups/no-pickers.kt" | cmp -s - "$KD/PickersGroup.kt" \
    && sed 's/@@PACKAGE@@/com.example.demo.host/' "$PHL/src/line-0.5/groups/no-pickers-level.kt" | cmp -s - "$KD/PickersLevel.kt" \
    && sed 's/@@PACKAGE@@/com.example.demo.host/' "$PHL/src/line-0.5/groups/no-overlays.kt" | cmp -s - "$KD/OverlaysGroup.kt" \
    && sed 's/@@PACKAGE@@/com.example.demo.host/' "$PHL/src/line-0.5/groups/no-overlays-level.kt" | cmp -s - "$KD/OverlaysLevel.kt" \
    && sed 's/@@PACKAGE@@/com.example.demo.host/' "$PHL/src/line-0.5/test/kotlin/HostFeaturesTest.kt" | cmp -s - "$APPF/host-android/src/test/kotlin/com/example/demo/host/HostFeaturesTest.kt" \
    && [ ! -e "$APPF/host-android/src/test/kotlin/com/example/demo/host/RevealScreenReaderTest.kt" ] \
    && ! grep -rq 'screenChangedPosts\|runComposeUiTest' "$APPF/host-android/src" \
    && grep -q 'val servesLegacySchema: Boolean = false' "$KD/HostFeatures.kt" \
    && ok "MS4-32: an app on $v gets the generated root (core, coil, values, icons-core; no pickers, no overlays, no keliver-material), generated-only" \
    || bad "MS4-32: the generated host of an app on $v: $(grep -hE 'keliver-' "$HF" 2>/dev/null | tr -s ' ' | tr '\n' '|')"
  grep -q 'enableEdgeToEdge()' "$KD/MainActivity.kt" && grep -q 'BuildConfig.KELIVER_PAD_ROOT' "$KD/MainActivity.kt" \
    && grep -q 'android:windowSoftInputMode="adjustResize"' "$APPF/host-android/src/main/AndroidManifest.xml" \
    && grep -q "buildConfigField 'boolean', 'KELIVER_PAD_ROOT'" "$APPF/host-android/build.gradle" \
    && grep -qx 'keliver.padRoot=' "$APPF/host-android/gradle.properties" \
    && grep -q '^    modifier = Modifier.fillMaxSize().safeDrawingPadding().padding(24.dp),$' "$KD/KeliverScreen.kt" \
    && ok "edge to edge: an app on $v gets enableEdgeToEdge, adjustResize, no root padding, the keliver.padRoot switch and padded host screens" \
    || bad "edge to edge: the generated host of an app on $v"
  # The attribute no later bundle can add (docs/DEVICE_HOST.md, "Predictive back"); the 0.4 host, whose libraries forward nothing, has none.
  grep -q 'android:enableOnBackInvokedCallback="true"' "$APPF/host-android/src/main/AndroidManifest.xml" \
    && ! grep -q 'enableOnBackInvokedCallback' "$APP/host-android/src/main/AndroidManifest.xml" \
    && ok "predictive back: the host of an app on $v opts in on Android 14 and 15; the 0.4 host's manifest is as it was" \
    || bad "predictive back: the manifest of an app on $v, or of the 0.4 app"
  # The lowest sequence starts at 1 on this line, and a release build at 0 needs the opt-out; the 0.4 host is as it was.
  grep -qx 'keliver.minSequence=1' "$APPF/host-android/gradle.properties" && grep -qx 'keliver.allowAnySequence=' "$APPF/host-android/gradle.properties" \
    && grep -q "if (!lowest && anySequence != 'true') {" "$APPF/host-android/build.gradle" \
    && ! grep -rq 'allowAnySequence' "$APP/host-android/build.gradle" "$APP/host-android/gradle.properties" \
    && ok "lowest sequence: the host of an app on $v starts at 1 and its release build refuses 0 without keliver.allowAnySequence" \
    || bad "lowest sequence: the generated host of an app on $v"
  # The development key: recorded, and a variant that is not debug checks its own minimum and key; the 0.4 host has neither.
  grep -qx "$(tr -d '[:space:]' < "$KEY")" "$APPF/host-android/keliver-development-key.pub" \
    && grep -qx 'keliver.releaseTrustsDevelopmentKey=' "$APPF/host-android/gradle.properties" \
    && grep -q "^def releaseTrustsDevelopmentKey = providers.gradleProperty('keliver.releaseTrustsDevelopmentKey').getOrElse('').trim()$" "$APPF/host-android/build.gradle" \
    && grep -q '^      def checkVariant = tasks.register("checkKeliver${variantName.capitalize()}") {$' "$APPF/host-android/build.gradle" \
    && grep -q 'write keliver.releaseTrustsDevelopmentKey=true in gradle.properties' "$APPF/host-android/build.gradle" \
    && ! grep -q '@@' "$APPF/host-android/build.gradle" \
    && [ ! -e "$APP/host-android/keliver-development-key.pub" ] && ! grep -rq 'releaseTrustsDevelopmentKey\|checkKeliver' "$APP/host-android/build.gradle" "$APP/host-android/gradle.properties" \
    && ok "development key: the host of an app on $v records it, and each variant that is not debug checks its key and minimum; the 0.4 host is as it was" \
    || bad "development key: the generated host of an app on $v"
  if [ "$v" = 0.5.0 ]; then
    AT="$DISP/fork-trusts"; mkdir -p "$AT/src/jsMain/kotlin/screens"
    cp "$APPF/keliver.portal.json" "$APPF/settings.gradle" "$AT/"; cp "$APPF/src/jsMain/kotlin/screens/home.kt" "$AT/src/jsMain/kotlin/screens/"
    keliver_require_isolated_store "$DISP" "$AT" > /dev/null || { echo "isolation guard refused" >&2; exit 2; }
    ( cd "$AT" && "$SCAFFOLD" --bundle-server "$SERVER" --public-key-file "$KEY" --release-trusts-development-key > /dev/null 2>&1 ) \
      && grep -qx 'keliver.releaseTrustsDevelopmentKey=true' "$AT/host-android/gradle.properties" \
      && ok "development key: --release-trusts-development-key writes keliver.releaseTrustsDevelopmentKey=true" \
      || bad "development key: --release-trusts-development-key"
    rm -rf "$AT"
    # The device's copy of the same keys, for an app build type on the module's debug variant that is not debuggable (no
    # checkKeliver<Variant> task runs for it): empty when the build says it is never released.
    grep -q "buildConfigField 'String', 'KELIVER_REFUSED_DEVELOPMENT_KEYS'," "$HF" \
      && grep -q '    val trust = developmentKeyRefusal($' "$KH" && grep -q '^internal fun developmentKeyRefusal(' "$KH" \
      && [ -f "$APPF/host-android/src/test/kotlin/com/example/demo/host/DevelopmentKeyRefusalTest.kt" ] \
      && ok "development key: the host refuses it at run time in the module's debug variant inside an app that is not debuggable, and has the test" \
      || bad "development key: the run-time refusal or its test"
    # A run: the release variant trusts the development key (the scaffolded key is the store's) and fails before it builds;
    # with keliver.releaseTrustsDevelopmentKey=true it only warns. Only the check runs (nothing is compiled).
    if [ "$BUILD" = 1 ] && [ -d "${SDK:-}/platforms" ]; then
      bash "$ROOT/scripts/keliver-app-wrapper.sh" "$APPF" "$v"
      printf 'sdk.dir=%s\n' "$SDK" > "$APPF/host-android/local.properties"
      check_release() { ( cd "$APPF" && ./gradlew --console=plain -p host-android checkKeliverRelease \
          -Pkeliver.bundleServer=https://bundles.example.com "$@" ) > "$DISP/check-release.log" 2>&1; }
      check_release; refused=$?
      grep -q "keliver: the release variant trusts the development store's key (abababab...)" "$DISP/check-release.log" || refused=message
      check_release -Pkeliver.releaseTrustsDevelopmentKey=true; allowed=$?
      grep -q "warning: the release variant trusts the development store's key (keliver.releaseTrustsDevelopmentKey=true): never release it." "$DISP/check-release.log" || allowed=warning
      ( cd "$APPF" && ./gradlew --console=plain -p host-android generateDebugBuildConfig > "$DISP/refused-keys.log" 2>&1 ); keys=$?
      find "$APPF/host-android/build/generated/source/buildConfig/debug" -name BuildConfig.java -exec cat {} + 2>/dev/null \
        | grepq -q "KELIVER_REFUSED_DEVELOPMENT_KEYS = \"$(tr -d '[:space:]' < "$KEY")\"" || keys=field
      [ "$refused" != 0 ] && [ "$refused" != message ] && [ "$allowed" = 0 ] && [ "$keys" = 0 ] \
        && ok "development key, run: checkKeliverRelease fails on the development key, only warns with keliver.releaseTrustsDevelopmentKey=true, and the debug BuildConfig carries the key the device refuses" \
        || bad "development key, run: refused $refused, allowed $allowed, BuildConfig $keys: $(grep -E 'What went wrong' -A2 "$DISP/check-release.log" "$DISP/refused-keys.log" | head -6 | tr '\n' ' ')"
      ( cd "$APPF" && ./gradlew -p host-android --stop > /dev/null 2>&1 )
    fi
  fi
  # The app's own name (keliver.app): rootProject.name here, as keliver.portal.json sets no appName; the 0.4 host carries none.
  PROJECT="$(sed -n "s/^rootProject\.name = '\(.*\)'.*/\1/p" "$APPF/settings.gradle")"
  [ -n "$PROJECT" ] && grep -qx "keliver.appName=$PROJECT" "$APPF/host-android/gradle.properties" \
    && grep -q "buildConfigField 'String', 'KELIVER_APP_NAME'" "$APPF/host-android/build.gradle" \
    && grep -q 'app = BuildConfig.KELIVER_APP_NAME.ifEmpty { null }' "$KD/KeliverHost.kt" \
    && ! grep -rqE 'KELIVER_APP_NAME|keliver\.appName' "$APP/host-android/build.gradle" "$APP/host-android/gradle.properties" "$APP/host-android/src" \
    && ok "signed app: the host of an app on $v carries its name ($PROJECT) and checks it; the 0.4 host is as it was" \
    || bad "signed app: the generated host of an app on $v (project '$PROJECT')"
  # bundles/latest names no manifest hash: only a debug build asks it. The 0.4 host is as it was.
  latest="$(grep -A9 'response.code == 404' "$KD/KeliverHost.kt")"
  stop="$(grep -n 'if (!BuildConfig.DEBUG) {' <<< "$latest" | cut -d: -f1)"; none="$(grep -n 'return@runCatching null' <<< "$latest" | cut -d: -f1)"
  asks="$(grep -n 'return@runCatching legacyLatest(' <<< "$latest" | cut -d: -f1)"
  [ -n "$stop" ] && [ -n "$none" ] && [ -n "$asks" ] && [ "$stop" -lt "$none" ] && [ "$none" -lt "$asks" ] && grep -q 'Publish with keliver-publish' <<< "$latest" \
    && grep -A3 'response.code == 404' "$APP/host-android/src/main/kotlin/com/example/demo/host/KeliverHost.kt" | grepq -q 'return@runCatching legacyLatest(' \
    && ok "no index: the host of an app on $v asks bundles/latest in a debug build only; the 0.4 host is as it was" \
    || bad "no index: the generated host of an app on $v: $latest"
  # The activity's task takes no other app's activity, and a move to another phone leaves the host's preferences and the guest's database behind.
  X="$APPF/host-android/src/main/res/xml"
  python3 -I - "$APPF/host-android/src/main/AndroidManifest.xml" "$X/keliver_transfer.xml" "$X/keliver_transfer_with_database.xml" > "$DISP/transfer.log" 2>&1 <<'PY' \
    && grep -q "manifestPlaceholders\['keliverTransferRules'\] = backupGuestDatabase == 'true' ? '@xml/keliver_transfer_with_database' : '@xml/keliver_transfer'" "$APPF/host-android/build.gradle" \
    && ! grep -q 'taskAffinity\|dataExtractionRules' "$APP/host-android/src/main/AndroidManifest.xml" && [ ! -e "$APP/host-android/src/main/res/xml" ] \
    && ok "own task, own data: the host of an app on $v has an empty task affinity and its data extraction rules; the 0.4 host is as it was" \
    || bad "own task, own data: the host of an app on $v: $(tail -1 "$DISP/transfer.log")"
import sys, xml.etree.ElementTree as E
a = '{http://schemas.android.com/apk/res/android}'
app = E.parse(sys.argv[1]).getroot().find('application')
assert app.get(a + 'dataExtractionRules') == '${keliverTransferRules}' and app.get(a + 'allowBackup') == 'false', app.attrib
assert app.find('activity').get(a + 'taskAffinity') == '', app.find('activity').attrib
prefs = ('sharedpref', 'keliver-host.xml')
db = [('database', 'portal-app.db' + s) for s in ('', '-journal', '-wal', '-shm')]
for path, want in ((sys.argv[2], [prefs] + db), (sys.argv[3], [prefs])):
    root = E.parse(path).getroot()
    assert [s.tag for s in root] == ['cloud-backup', 'device-transfer'], path
    for section in root:
        got = [(e.get('domain'), e.get('path')) for e in section if e.tag == 'exclude']
        assert got == want and len(section) == len(want), (path, section.tag, got)
PY
  # The network: the manifest picks keliver_network_<usesCleartextTraffic>.xml; both trust Android's own certificate authorities only,
  # and only the debug one (true) allows http. The 0.4 host has no network security config.
  python3 -I - "$APPF/host-android/src/main/AndroidManifest.xml" "$X/keliver_network_false.xml" "$X/keliver_network_true.xml" > "$DISP/network.log" 2>&1 <<'PY' \
    && ! grep -q 'networkSecurityConfig' "$APP/host-android/src/main/AndroidManifest.xml" \
    && ok "network: the host of an app on $v trusts Android's certificate authorities only, and allows http only where usesCleartextTraffic does; the 0.4 host is as it was" \
    || bad "network: the host of an app on $v: $(tail -1 "$DISP/network.log")"
import sys, xml.etree.ElementTree as E
a = '{http://schemas.android.com/apk/res/android}'
app = E.parse(sys.argv[1]).getroot().find('application')
assert app.get(a + 'networkSecurityConfig') == '@xml/keliver_network_${usesCleartextTraffic}', app.attrib
assert app.get(a + 'usesCleartextTraffic') == '${usesCleartextTraffic}', app.attrib
for path, cleartext in ((sys.argv[2], 'false'), (sys.argv[3], 'true')):
    root = E.parse(path).getroot()
    assert [e.tag for e in root] == ['base-config'], path
    base = root[0]
    assert base.get('cleartextTrafficPermitted') == cleartext, (path, base.attrib)
    anchors = [[(c.tag, c.attrib) for c in t] for t in base]
    assert anchors == [[('certificates', {'src': 'system'})]], (path, anchors)
PY
done
# An appName in keliver.portal.json wins, standalone and --embed; a malformed one is refused with nothing written.
APPN="$DISP/app-name"; mkdir -p "$APPN/src/jsMain/kotlin/screens"
cp "$APP/settings.gradle" "$APPN/"; cp "$APP/src/jsMain/kotlin/screens/home.kt" "$APPN/src/jsMain/kotlin/screens/"
name_app() { python3 -c 'import json,sys; c=json.load(open(sys.argv[1])); c["appName"]=sys.argv[3]; json.dump(c, open(sys.argv[2],"w"))' "$DISP/fork-0-5-0/keliver.portal.json" "$APPN/keliver.portal.json" "$1"; }
name_app 'two words'
keliver_require_isolated_store "$DISP" "$APPN" > /dev/null || { echo "isolation guard refused" >&2; exit 2; }
out="$( cd "$APPN" && "$SCAFFOLD" --bundle-server "$SERVER" --public-key-file "$KEY" 2>&1 )"; rc=$?
[ "$rc" != 0 ] && grep -q "appName in keliver.portal.json must be letters, digits.*(got 'two words')" <<< "$out" && [ ! -e "$APPN/host-android" ] \
  && ok "signed app: a malformed appName is refused, and no host is written" || bad "signed app: a malformed appName: rc=$rc $(tail -1 <<< "$out")"
name_app 'shop.app-1'
( cd "$APPN" && "$SCAFFOLD" --bundle-server "$SERVER" --public-key-file "$KEY" ) > "$DISP/app-name.log" 2>&1; rc=$?
EXA="$DISP/existing-app-name"; mkdir -p "$EXA/app"
printf "pluginManagement { repositories { google(); mavenCentral(); gradlePluginPortal() } }\nrootProject.name = 'existing'\ninclude ':app'\n" > "$EXA/settings.gradle"
printf "plugins { id 'com.android.application' version '9.3.3' apply false }\n" > "$EXA/build.gradle"
( cd "$APPN" && "$SCAFFOLD" --embed --into "$EXA" --bundle-server "$SERVER" --public-key-file "$KEY" ) >> "$DISP/app-name.log" 2>&1; rce=$?
[ "$rc $rce" = "0 0" ] && grep -qx 'keliver.appName=shop.app-1' "$APPN/host-android/gradle.properties" && grep -qx 'keliver.appName=shop.app-1' "$EXA/keliver-host/keliver.properties" \
  && grep -q "buildConfigField 'String', 'KELIVER_APP_NAME'" "$EXA/keliver-host/build.gradle" \
  && ok "signed app: appName in keliver.portal.json is the host's name, standalone and --embed" \
  || bad "signed app: appName in the generated hosts (rc=$rc, --embed $rce): $(tail -2 "$DISP/app-name.log" | tr '\n' ' ')"
# The same, by Gradle: the host's own check block, in a build with nothing else in it (no Android SDK needed).
SEQ="$DISP/min-sequence"; mkdir -p "$SEQ"; : > "$SEQ/settings.gradle"
{ grep '^def minSequence = \|^def apiBaseUrl = ' "$APPF/host-android/build.gradle"
  sed -n "/^def sayMinSequence = /,/^}/p" "$APPF/host-android/build.gradle"; } > "$SEQ/build.gradle"
say_sequence() { ( cd "$APP" && ./gradlew --console=plain -p "$SEQ" sayMinSequence "$@" ) > "$DISP/say-sequence.log" 2>&1; }
if [ "$BUILD" = 1 ]; then
  say_sequence -Pkeliver.minSequence=1; one=$?; grep -q 'warning: keliver.minSequence is still 1' "$DISP/say-sequence.log" || one=warning
  say_sequence -Pkeliver.minSequence=42; more=$?; ! grep -q 'warning:' "$DISP/say-sequence.log" || more=warning
  refused=0
  for value in 0 ''; do
    say_sequence "-Pkeliver.minSequence=$value" || { grep -q 'Write keliver.minSequence=1' "$DISP/say-sequence.log" && refused=$((refused+1)); }
  done
  say_sequence -Pkeliver.minSequence=0 -Pkeliver.allowAnySequence=true; any=$?; grep -q 'warning: keliver.minSequence is 0' "$DISP/say-sequence.log" || any=warning
  say_sequence -Pkeliver.minSequence=0 -Pkeliver.allowAnySequence=yes; odd=$?; grep -q 'keliver.allowAnySequence must be true, false or empty' "$DISP/say-sequence.log" || odd=message
  [ "$one $more $refused $any $odd" = "0 0 2 0 1" ] \
    && ok "lowest sequence, run: 1 builds and warns, 42 builds, 0 and empty fail, 0 with keliver.allowAnySequence=true builds and warns" \
    || bad "lowest sequence, run: 1: $one, 42: $more, refused $refused of 2, opt-out: $any, a value of yes: $odd"
  NOTE='note: without a requestPolicy (KeliverConfig) a guest may call every path under https://api.example.com/v1'
  say_sequence -Pkeliver.minSequence=42 -Pkeliver.apiBaseUrl=https://api.example.com/v1; api=$?; grep -qF "$NOTE" "$DISP/say-sequence.log" || api=note
  say_sequence -Pkeliver.minSequence=42 -Pkeliver.apiBaseUrl=; noapi=$?; ! grep -q 'requestPolicy' "$DISP/say-sequence.log" || noapi=note
  [ "$api $noapi" = "0 0" ] && ok "request policy, run: a release build with an API base says what a guest may call without one; with none it says nothing" \
    || bad "request policy, run: with an API base: $api, without: $noapi"
fi
grep -q 'note: without a requestPolicy (KeliverConfig)' "$APPF/host-android/build.gradle" && ! grep -q 'without a requestPolicy' "$APP/host-android/build.gradle" \
  && ok "request policy: the 0.5 host says it in a release build; the 0.4 host is as it was" || bad "request policy: the hosts' release builds"
# Measuring against a portal on this computer: the 0.5 host's benchmark build type, and no other, takes http when every
# configured server is the device's own loopback. Its network file then allows those two names only.
B5="$DISP/fork-0-5-0"
python3 -I - "$B5/host-android/src/benchmark/res/xml/keliver_network_true.xml" > "$DISP/loopback-network.log" 2>&1 <<'PY' \
  && [ ! -e "$APP/host-android/src/benchmark" ] && ! grep -qi 'loopback' "$APP/host-android/build.gradle" \
  && ok "loopback http: a 0.5 host's benchmark network file allows cleartext to 127.0.0.1 and localhost only; the 0.4 host is as it was" \
  || bad "loopback http: the benchmark network file: $(tail -1 "$DISP/loopback-network.log")"
import sys, xml.etree.ElementTree as E
root = E.parse(sys.argv[1]).getroot()
assert [e.tag for e in root] == ['base-config', 'domain-config'], [e.tag for e in root]
base, own = root
assert base.get('cleartextTrafficPermitted') == 'false', base.attrib
assert [[(c.tag, c.attrib) for c in t] for t in base] == [[('certificates', {'src': 'system'})]]
assert own.get('cleartextTrafficPermitted') == 'true', own.attrib
assert [(d.tag, d.get('includeSubdomains'), d.text) for d in own] == [('domain', 'false', '127.0.0.1'), ('domain', 'false', 'localhost')], list(own)
PY
if [ "$BUILD" = 1 ]; then
  # By Gradle: the host's own lines, in a build with a task per build type standing for its preBuild.
  LB="$DISP/loopback"; mkdir -p "$LB"; : > "$LB/settings.gradle"
  { G="$B5/host-android/build.gradle"
    grep '^def bundleServer = \|^def apiBaseUrl = \|^def reportUrl = \|^def cleartext = ' "$G"
    grep '^def loopbackUrl = \|^def loopbackHttp = ' "$G"
    sed -n "/^def checkReleaseUrls = /,/^}/p" "$G"
    sed -n "/^def sayLoopbackHttp = /,/^def urlCheckFor = /p" "$G"
    cat <<'GRADLE'
['debug', 'release', 'benchmark', 'staging', 'benchmarkRelease', 'Benchmark'].each { type ->
  tasks.register("pre_$type") { if (type != 'debug') dependsOn urlCheckFor(type) }
}
tasks.register('cases') {
  doLast {
    def yes = ['http://127.0.0.1', 'http://localhost', 'http://127.0.0.1:8077', 'http://localhost:1', 'http://localhost:8077/',
      'http://127.0.0.1:8077/v1/x', 'https://localhost:8443', 'http://localhost/a@b']
    def no = ['http://127.0.0.1.example.com', 'http://localhost.example.com', 'http://localhost.', 'http://xlocalhost',
      'http://user@127.0.0.1', 'http://127.0.0.1@example.com', 'http://localhost:80@example.com', 'http://user:pw@localhost',
      'http://localhost:@example.com', 'http://localhost:123456', 'http://localhost-x', 'http://127.0.0.2', 'http://127.1',
      'http://10.0.2.2:8077', 'http://192.0.2.1','http://0.0.0.0', 'http://[::1]:8077', 'http://LOCALHOST',
      'http://example.com/localhost', 'http://example.com?u=http://localhost', 'http://example.com#@localhost']
    def wrong = yes.findAll { !(it ==~ loopbackUrl) } + no.findAll { it ==~ loopbackUrl }
    if (wrong) throw new GradleException("wrong: $wrong")
  }
}
GRADLE
  } > "$LB/build.gradle"
  loop() { ( cd "$APP" && ./gradlew --console=plain -p "$LB" "$@" ) > "$DISP/loopback.log" 2>&1; }
  loop cases && ok "loopback http, run: 8 loopback URLs match; 21 others (look-alikes, user@ forms, other addresses) do not" \
    || bad "loopback http, run: the URL cases: $(grep -m1 -E 'wrong:|What went wrong' -A1 "$DISP/loopback.log" | tr '\n' ' ')"
  NEEDS='A release build needs https:// servers'
  loop pre_benchmark pre_debug -Pkeliver.bundleServer=http://127.0.0.1:8077 -Pkeliver.apiBaseUrl=http://localhost:9000/v1 -Pkeliver.reportUrl=http://localhost/r \
    && grep -q 'keliver: warning: this benchmark build is for measuring on this device only' "$DISP/loopback.log" \
    && ok "loopback http, run: benchmark builds with all three servers loopback, and says so" || bad "loopback http, run: benchmark with loopback servers"
  refused=0
  for type in release staging benchmarkRelease Benchmark; do
    loop "pre_$type" -Pkeliver.bundleServer=http://127.0.0.1:8077 || { grep -q "$NEEDS" "$DISP/loopback.log" && refused=$((refused+1)); }
  done
  [ "$refused" = 4 ] && ok "loopback http, run: release, staging, benchmarkRelease and Benchmark refuse a loopback server as before" \
    || bad "loopback http, run: $refused of 4 other build types refused a loopback server"
  refused=0
  for args in "-Pkeliver.bundleServer=http://10.0.2.2:8077" "-Pkeliver.bundleServer=http://127.0.0.1.example.com" \
      "-Pkeliver.bundleServer=http://127.0.0.1:8077 -Pkeliver.apiBaseUrl=http://user@localhost" \
      "-Pkeliver.bundleServer=http://127.0.0.1:8077 -Pkeliver.apiBaseUrl=https://api.example.com" \
      "-Pkeliver.bundleServer=http://127.0.0.1:8077 -Pkeliver.reportUrl=http://reports.example.com" \
      "-Pkeliver.bundleServer=https://bundles.example.com -Pkeliver.apiBaseUrl=http://localhost"; do
    # Unquoted on purpose: each case is its -P arguments, and no URL holds a space.
    loop pre_benchmark $args || { grep -q "$NEEDS" "$DISP/loopback.log" && refused=$((refused+1)); }
  done
  [ "$refused" = 6 ] && ok "loopback http, run: benchmark refuses unless EVERY configured server is loopback (6 cases)" \
    || bad "loopback http, run: $refused of 6 mixed or remote benchmark cases refused"
  loop pre_benchmark pre_release -Pkeliver.bundleServer=https://bundles.example.com && ! grep -q 'warning:' "$DISP/loopback.log" \
    && ok "loopback http, run: https servers build as before, with no warning" || bad "loopback http, run: https servers"
  # The real host: what the benchmark APK holds, and that a release build of the same settings is refused.
  SDK="${ANDROID_HOME:-$HOME/Library/Android/sdk}"
  if [ -d "$SDK/platforms" ]; then
    bash "$ROOT/scripts/keliver-app-wrapper.sh" "$B5" 0.5.0
    printf 'sdk.dir=%s\n' "$SDK" > "$B5/host-android/local.properties"
    bench() { ( cd "$B5" && ./gradlew --console=plain -p host-android -Pkeliver.releaseTrustsDevelopmentKey=true "$@" ) > "$DISP/bench.log" 2>&1; }
    aapt2="$(ls -d "$SDK"/build-tools/*/aapt2 2>/dev/null | sort -V | tail -1)"
    network() { # of the benchmark APK: its manifest, and its resources with the network file's content
      apk="$(find "$B5/host-android/build/outputs/apk/benchmark" -name '*.apk' | head -1)"
      "$aapt2" dump xmltree --file AndroidManifest.xml "$apk" > "$DISP/bench-manifest.txt" 2>&1
      file="$("$aapt2" dump resources "$apk" | grep -A1 'xml/keliver_network_true$' | grep -o 'res/[^ ]*\.xml' | head -1)"
      : > "$DISP/bench-network.txt"
      [ -z "$file" ] || "$aapt2" dump xmltree --file "$file" "$apk" > "$DISP/bench-network.txt" 2>&1
    }
    bench assembleBenchmark -Pkeliver.bundleServer=http://127.0.0.1:8077; rc=$?
    [ "$rc" = 0 ] && network
    [ "$rc" = 0 ] && grep -q 'usesCleartextTraffic.*=true' "$DISP/bench-manifest.txt" \
      && grep -q "'127.0.0.1'" "$DISP/bench-network.txt" && grep -q "'localhost'" "$DISP/bench-network.txt" && grep -q 'domain-config' "$DISP/bench-network.txt" \
      && ok "loopback http, build: the benchmark APK of a loopback server allows cleartext to 127.0.0.1 and localhost only" \
      || bad "loopback http, build: the benchmark APK (rc=$rc): $(grep -E 'What went wrong' -A2 "$DISP/bench.log" | tr '\n' ' ')"
    bench assembleRelease -Pkeliver.bundleServer=http://127.0.0.1:8077; rc=$?
    [ "$rc" != 0 ] && grep -q "$NEEDS" "$DISP/bench.log" && ok "loopback http, build: assembleRelease of the same host is refused" \
      || bad "loopback http, build: assembleRelease with a loopback server: rc=$rc"
    bench assembleBenchmark -Pkeliver.bundleServer=https://bundles.example.com; rc=$?
    [ "$rc" = 0 ] && network
    [ "$rc" = 0 ] && grep -q 'usesCleartextTraffic.*=false' "$DISP/bench-manifest.txt" \
      && ok "loopback http, build: a benchmark APK of an https server allows no cleartext" || bad "loopback http, build: the https benchmark APK: rc=$rc"
    ( cd "$B5" && ./gradlew -p host-android --stop > /dev/null 2>&1 )
  fi
fi
# MS4-32 slice 2 (D4): --pickers and --overlays ship the optional groups: their dependency, renderers and level; the 0.4 line refuses them.
APPG="$DISP/fork-0-5-0-groups"; mkdir -p "$APPG/src/jsMain/kotlin/screens"
cp "$DISP/fork-0-5-0/keliver.portal.json" "$APP/settings.gradle" "$APPG/"; cp "$APP/src/jsMain/kotlin/screens/home.kt" "$APPG/src/jsMain/kotlin/screens/"
keliver_require_isolated_store "$DISP" "$APPG" > /dev/null || { echo "isolation guard refused" >&2; exit 2; }
out="$( cd "$APPG" && "$SCAFFOLD" --bundle-server "$SERVER" --public-key-file "$KEY" --pickers --overlays 2>&1 )"; rc=$?
GD="$APPG/host-android/src/main/kotlin/com/example/demo/host"
[ "$rc" = 0 ] && grep -q "implementation 'dev.keliver:keliver-compose-material3-pickers-composeui:0.5.0'" "$APPG/host-android/build.gradle" \
  && grep -q "implementation 'dev.keliver:keliver-compose-material3-overlays-composeui:0.5.0'" "$APPG/host-android/build.gradle" \
  && sed 's/@@PACKAGE@@/com.example.demo.host/' "$PHL/src/line-0.5/groups/pickers.kt" | cmp -s - "$GD/PickersGroup.kt" \
  && sed 's/@@PACKAGE@@/com.example.demo.host/' "$PHL/src/line-0.5/groups/pickers-level.kt" | cmp -s - "$GD/PickersLevel.kt" \
  && sed 's/@@PACKAGE@@/com.example.demo.host/' "$PHL/src/line-0.5/groups/overlays.kt" | cmp -s - "$GD/OverlaysGroup.kt" \
  && sed 's/@@PACKAGE@@/com.example.demo.host/' "$PHL/src/line-0.5/groups/overlays-level.kt" | cmp -s - "$GD/OverlaysLevel.kt" \
  && ok "MS4-32 (D4): --pickers --overlays ship both optional groups (dependencies, renderers, levels)" \
  || bad "MS4-32 (D4): --pickers --overlays (rc=$rc): $(printf '%s' "$out" | tail -2 | tr '\n' ' ')"
# What the host will not be able to show is printed: with both flags only the extended icons, which no flag ships.
printf '%s' "$out" | grepq -q '^  cannot show ' && printf '%s' "$out" | grepq -q '^    icons-extended ' \
  && ! printf '%s' "$out" | grepq -qE '^    material3-(overlays|pickers) ' \
  && ok "groups: a host with --pickers --overlays says it cannot show icons-extended, and only that" \
  || bad "groups: what a --pickers --overlays host cannot show: $(printf '%s' "$out" | grep -A4 'cannot show' | tr '\n' ' ')"
# MS4-53 slice 2 (owner decision 7): the host's group set is the editor's, keliver.portal.json's composeGroups.
groups_of() { python3 -c 'import json,sys; print(",".join(json.load(open(sys.argv[1], encoding="utf-8")).get("composeGroups") or ["-"]))' "$1" 2>/dev/null; }
[ "$(groups_of "$DISP/fork-0-5-0/keliver.portal.json")" = "core,coil,values,icons-core" ] \
  && [ "$(groups_of "$DISP/fork-0-5-1-SNAPSHOT/keliver.portal.json")" = "core,coil,values,icons-core" ] \
  && [ "$(groups_of "$APP/keliver.portal.json")" = "-" ] \
  && ok "MS4-53: a default 0.5 host writes the default group set to composeGroups (core, coil, values, icons-core); the 0.4 line writes none" \
  || bad "MS4-53: composeGroups after the default hosts: $(groups_of "$DISP/fork-0-5-0/keliver.portal.json") / $(groups_of "$APP/keliver.portal.json")"
# APPG's file came from fork-0-5-0, so it already names the default set: kept, with a note that the editor does not offer the extra groups.
[ "$(groups_of "$APPG/keliver.portal.json")" = "core,coil,values,icons-core" ] \
  && printf '%s' "$out" | grepq -q "this host ships material3-pickers, material3-overlays, which composeGroups in keliver.portal.json does not name" \
  && ok "MS4-53: a host with more groups than composeGroups names keeps the file's set and says so" \
  || bad "MS4-53: --pickers --overlays over an existing composeGroups: $(groups_of "$APPG/keliver.portal.json") $(printf '%s' "$out" | grep -i compose | tr '\n' ' ')"
APPP="$DISP/fork-0-5-0-groups-fresh"; mkdir -p "$APPP/src/jsMain/kotlin/screens"
python3 -c 'import json,sys; d=json.load(open(sys.argv[1])); d.pop("composeGroups", None); json.dump(d, open(sys.argv[2], "w"))' "$DISP/fork-0-5-0/keliver.portal.json" "$APPP/keliver.portal.json"
cp "$APP/settings.gradle" "$APPP/"; cp "$APP/src/jsMain/kotlin/screens/home.kt" "$APPP/src/jsMain/kotlin/screens/"
keliver_require_isolated_store "$DISP" "$APPP" > /dev/null || { echo "isolation guard refused" >&2; exit 2; }
out="$( cd "$APPP" && "$SCAFFOLD" --bundle-server "$SERVER" --public-key-file "$KEY" --overlays 2>&1 )"; rc=$?
[ "$rc" = 0 ] && [ "$(groups_of "$APPP/keliver.portal.json")" = "core,coil,values,icons-core,material3-overlays" ] \
  && printf '%s' "$out" | grepq -q 'editor groups    \["core", "coil", "values", "icons-core", "material3-overlays"\] (written' \
  && ok "MS4-53: --overlays writes its group to composeGroups (an app with no group set yet)" \
  || bad "MS4-53: --overlays on a fresh app (rc=$rc): $(groups_of "$APPP/keliver.portal.json") $(printf '%s' "$out" | tail -2 | tr '\n' ' ')"
printf '%s' "$out" | grepq -q '^    material3-pickers .*--pickers' && ! printf '%s' "$out" | grepq -q '^    material3-overlays ' \
  && ok "groups: a host without --pickers says it cannot show the pickers, and names the flag" \
  || bad "groups: what an --overlays host cannot show: $(printf '%s' "$out" | grep -A4 'cannot show' | tr '\n' ' ')"
# A host without a group the file names is refused, and writes nothing (no host, the file unchanged).
APPR="$DISP/fork-0-5-0-groups-refused"; mkdir -p "$APPR/src/jsMain/kotlin/screens"
python3 -c 'import json,sys; d=json.load(open(sys.argv[1])); d["composeGroups"]=["core","coil","values","icons-core","material3-pickers"]; json.dump(d, open(sys.argv[2], "w"))' "$DISP/fork-0-5-0/keliver.portal.json" "$APPR/keliver.portal.json"
cp "$APPR/keliver.portal.json" "$DISP/groups-refused.json.before"
cp "$APP/settings.gradle" "$APPR/"; cp "$APP/src/jsMain/kotlin/screens/home.kt" "$APPR/src/jsMain/kotlin/screens/"
keliver_require_isolated_store "$DISP" "$APPR" > /dev/null || { echo "isolation guard refused" >&2; exit 2; }
out="$( cd "$APPR" && "$SCAFFOLD" --bundle-server "$SERVER" --public-key-file "$KEY" 2>&1 )"; rc=$?
[ "$rc" != 0 ] && printf '%s' "$out" | grepq -q "composeGroups in keliver.portal.json names material3-pickers, which this host would not ship" \
  && printf '%s' "$out" | grepq -q "Pass --pickers, or remove them from composeGroups" \
  && [ ! -e "$APPR/host-android" ] && cmp -s "$DISP/groups-refused.json.before" "$APPR/keliver.portal.json" \
  && ok "MS4-53: a host without a group composeGroups names is refused, and nothing is written" \
  || bad "MS4-53: composeGroups naming pickers, no --pickers (rc=$rc): $(printf '%s' "$out" | tail -2 | tr '\n' ' ')"
APPO="$DISP/old-groups"; mkdir -p "$APPO/src/jsMain/kotlin/screens"
cp "$APP/keliver.portal.json" "$APP/settings.gradle" "$APPO/"; cp "$APP/src/jsMain/kotlin/screens/home.kt" "$APPO/src/jsMain/kotlin/screens/"
keliver_require_isolated_store "$DISP" "$APPO" > /dev/null || { echo "isolation guard refused" >&2; exit 2; }
out="$( cd "$APPO" && "$SCAFFOLD" --pickers --bundle-server "$SERVER" --public-key-file "$KEY" 2>&1 )"; rc=$?
[ "$rc" != 0 ] && printf '%s' "$out" | grepq -q -- "--pickers and --overlays are for Keliver 0.5 and later" \
  && ok "MS4-32 (D4): the 0.4 line refuses --pickers" || bad "MS4-32 (D4): --pickers on the 0.4 line (rc=$rc)"
# MS4-32 slice 3: an app WITH app components (applies dev.keliver.app-components: the detection keliver-new-publish-target.sh
# uses, one implementation in keliver-app-components.py) gets a host that renders them and declares key 100 (the 0.5 line only).
. "$ROOT/scripts/keliver-app-components-fixture.sh"
mkcomp() { # <dir> <keliver version> [<groups>]: a fixture app with components, on that Keliver version
  mkdir -p "$1/src/jsMain/kotlin/screens"
  printf '{ "screensDir": "src/jsMain/kotlin/screens", "appRuntime": { "keliverVersion": "%s", "widgetVersion": 1 } }\n' "$2" > "$1/keliver.portal.json"
  cp "$APP/settings.gradle" "$1/"; cp "$APP/src/jsMain/kotlin/screens/home.kt" "$1/src/jsMain/kotlin/screens/"
  keliver_components_fixture "$1" ${3:+"$3"}
  keliver_require_isolated_store "$DISP" "$1" > /dev/null || { echo "isolation guard refused" >&2; exit 2; }
}
APPC="$DISP/components-0-5-0"; mkcomp "$APPC" 0.5.0
out="$( cd "$APPC" && "$SCAFFOLD" --bundle-server "$SERVER" --public-key-file "$KEY" 2>&1 )"; rc=$?
CD="$APPC/host-android/src/main/kotlin/com/example/demo/host"; CB="$APPC/host-android/build.gradle"; CS="$APPC/host-android/settings.gradle"
[ "$rc" = 0 ] && grep -q "implementation 'keliver-app:app-components-host'" "$CB" && grep -q "implementation 'keliver-app:app-components-root-protocol'" "$CB" \
  && grep -q "^includeBuild('..') {$" "$CS" && grep -q "substitute module('keliver-app:app-components-host') using project(':composeui')" "$CS" \
  && grep -q "substitute module('keliver-app:app-components-root-protocol') using project(':root-protocol-host')" "$CS" \
  && grep -q '^  return appRootWidgetSystem(imageLoader)$' "$CD/KeliverLine.kt" && grep -q '^internal val LINE_HOST_PROTOCOL_FACTORY = DemoRootHostProtocol.Factory$' "$CD/KeliverLine.kt" \
  && grep -q '^import com.example.demo.root.protocol.host.DemoRootHostProtocol$' "$CD/KeliverLine.kt" \
  && grep -q '^      appComponentsLevels()$' "$CD/HostFeatures.kt" && grep -q 'val servesLegacySchema: Boolean = false' "$CD/HostFeatures.kt" \
  && grep -q '^import com.example.demo.schema.composeui.api.ComposeApi as AppComponentsApi$' "$CD/AppComponentsLevel.kt" \
  && grep -q '^internal fun appComponentsLevels(): Set<String> = KeliverHostFeatures.compose(AppComponentsApi.KEY, AppComponentsApi.LEVEL)$' "$CD/AppComponentsLevel.kt" \
  && grep -q '^internal fun appRootWidgetSystem(imageLoader: ImageLoader?): DemoRootWidgetSystem<@Composable (Modifier) -> Unit> {$' "$CD/AppComponentsGroup.kt" \
  && grep -q '^    DemoComponents = ComposeUiDemoComponentsWidgetFactory(),$' "$CD/AppComponentsGroup.kt" \
  && grep -q '^    KeliverComposeCoil = ComposeUiKeliverComposeCoilWidgetFactory(imageLoader),$' "$CD/AppComponentsGroup.kt" \
  && grep -q '^internal fun appComponentNames(): Map<Int, String> = mapOf(100000001 to "StyledText")$' "$CD/KeliverLine.kt" \
  && grep -q '^import com.example.demo.schema.composeui.ComposeUiDemoComponentsWidgetFactory$' "$CD/AppComponentsGroup.kt" \
  && grep -q '^import com.example.demo.root.widget.DemoRootWidgetSystem$' "$CD/AppComponentsGroup.kt" \
  && ! grep -q 'MaterialPickers\|pickersFactory' "$CD/AppComponentsGroup.kt" \
  && printf '%s' "$out" | grepq -q '^  app components   key 100: com.example.demo.schema.DemoComponents, the app root com.example.demo.root.DemoRoot (groups: core, coil), modules :composeui and :root-protocol-host$' \
  && ok "MS4-32 slice 3: an app with components on 0.5.0 gets its root's widget system and protocol, its composeui dependency (from the app's build) and the key-100 declaration" \
  || bad "MS4-32 slice 3: the host of an app with components (rc=$rc): $(printf '%s' "$out" | tail -3 | tr '\n' ' ')"
# Everything else of that host is the plain 0.5 host's, byte for byte: only the four Kotlin files beside the widget system, the two build files differ.
APPN="$DISP/plain-0-5-0"; mkdir -p "$APPN/src/jsMain/kotlin/screens"
cp "$DISP/fork-0-5-0-groups/keliver.portal.json" "$APP/settings.gradle" "$APPN/"; cp "$APP/src/jsMain/kotlin/screens/home.kt" "$APPN/src/jsMain/kotlin/screens/"
keliver_require_isolated_store "$DISP" "$APPN" > /dev/null || { echo "isolation guard refused" >&2; exit 2; }
( cd "$APPN" && "$SCAFFOLD" --bundle-server "$SERVER" --public-key-file "$KEY" > /dev/null 2>&1 )
diffs="$(diff -rq "$APPN/host-android" "$APPC/host-android" | sed -E 's#^(Only in |Files )##' | grep -vE 'KeliverLine.kt|HostFeatures.kt|AppComponentsGroup.kt|AppComponentsLevel.kt|/build.gradle|/settings.gradle|: (build.gradle|settings.gradle|AppComponents)' || true)"
[ -z "$diffs" ] && ok "MS4-32 slice 3: that host differs from an app-without-components host in the two build files and four Kotlin files only" \
  || bad "MS4-32 slice 3: unexpected differences from the plain host: $(printf '%s' "$diffs" | head -3 | tr '\n' ' ')"
# The same app on the 0.4 line, and an app without components on 0.5: no app-components file, no include.
APPC4="$DISP/components-0-4-1"; mkcomp "$APPC4" 0.4.1
( cd "$APPC4" && "$SCAFFOLD" --bundle-server "$SERVER" --public-key-file "$KEY" > /dev/null 2>&1 )
! ls "$APPC4/host-android/src/main/kotlin/com/example/demo/host" | grepq -q AppComponents && ! grep -q includeBuild "$APPC4/host-android/settings.gradle" \
  && ! ls "$APPN/host-android/src/main/kotlin/com/example/demo/host" | grepq -q AppComponents && ! grep -q "^includeBuild\|keliver-app:app-components" "$APPN/host-android/settings.gradle" "$APPN/host-android/build.gradle" \
  && ok "MS4-32 slice 3: the 0.4 line (components or not) and a 0.5 app without components get no app-components wiring" \
  || bad "MS4-32 slice 3: app-components wiring where there must be none"
# The app's own bridge modules (docs/BRIDGES_HOWTO.md): one line in keliver.portal.json, "bridgeModules", read by every 0.5 host's build
# files at each build. Idempotent by design (nothing is copied from the line); a half-wired module is refused with what to do.
brname() { python3 -c 'import json,sys; d=json.load(open(sys.argv[1])); d["bridgeModules"]=json.loads(sys.argv[2]); json.dump(d, open(sys.argv[1], "w"))' "$1/keliver.portal.json" "$2"; }
grep -qF 'for (m in bridgeModules) implementation "keliver-app:bridge$' "$APPN/host-android/build.gradle" \
  && grep -q "^def keliverPortalJson = file('../keliver.portal.json')$" "$APPN/host-android/build.gradle" \
  && [ "$(grep -c "includeBuild('" "$APPN/host-android/settings.gradle")" = 1 ] && grep -q "^  includeBuild('..') {$" "$APPN/host-android/settings.gradle" \
  && ! grep -q '@@' "$APPN/host-android/settings.gradle" "$APPN/host-android/build.gradle" \
  && ! grep -q 'bridgeModules' "$H/settings.gradle" "$H/build.gradle" "$APPC4/host-android/settings.gradle" "$APPC4/host-android/build.gradle" \
  && ok "bridge modules: a 0.5 host's build reads bridgeModules from the app's keliver.portal.json; the 0.4 line has none of it" \
  || bad "bridge modules: the 0.5 host's build files"
[ "$(grep -c "includeBuild('" "$CS")" = 1 ] && grep -A3 "^includeBuild('..') {$" "$CS" | grepq -q '^    for (m in bridgeModules) substitute module(' && grep -q '^def bridgeModules = ' "$CS" \
  && ok "bridge modules: an app with components too: both come through the one includeBuild" || bad "bridge modules: the components' includeBuild"
APPB="$DISP/bridge-module"; mkdir -p "$APPB/src/jsMain/kotlin/screens"
cp "$DISP/fork-0-5-0/keliver.portal.json" "$APP/settings.gradle" "$APPB/"; cp "$APP/src/jsMain/kotlin/screens/home.kt" "$APPB/src/jsMain/kotlin/screens/"
keliver_require_isolated_store "$DISP" "$APPB" > /dev/null || { echo "isolation guard refused" >&2; exit 2; }
brhost() { ( cd "$APPB" && "$SCAFFOLD" --bundle-server "$SERVER" --public-key-file "$KEY" "$@" 2>&1 ); }
brname "$APPB" '[":bridge"]'
out="$(brhost)"; rc=$?
[ "$rc" != 0 ] && printf '%s' "$out" | grepq -q "names :bridge, but bridge has no build.gradle(.kts): create that module" && [ ! -e "$APPB/host-android" ] \
  && ok "bridge modules: a module that does not exist is refused, with what to do (nothing written)" || bad "bridge modules: a missing module (rc=$rc): $(printf '%s' "$out" | head -1)"
mkdir -p "$APPB/bridge"; printf 'kotlin {\n  js()\n}\n' > "$APPB/bridge/build.gradle"
out="$(brhost)"; rc=$?
[ "$rc" != 0 ] && printf '%s' "$out" | grepq -q "settings.gradle does not include it: add include ':bridge' there" && [ ! -e "$APPB/host-android" ] \
  && ok "bridge modules: a module the app's settings do not include is refused, with the line to add" || bad "bridge modules: a module not included (rc=$rc): $(printf '%s' "$out" | head -1)"
printf "\ninclude ':bridge'\n" >> "$APPB/settings.gradle"
out="$(brhost)"; rc=$?
[ "$rc" != 0 ] && printf '%s' "$out" | grepq -q "the app's bridge module bridge/build.gradle declares targets but neither jvm() nor an Android target" && [ ! -e "$APPB/host-android" ] \
  && ok "bridge modules: a module the host has no variant of is refused, with the target to add" || bad "bridge modules: a module without jvm() (rc=$rc): $(printf '%s' "$out" | head -1)"
printf 'kotlin {\n  jvm()\n  js()\n  iosArm64()\n  iosSimulatorArm64()\n}\n' > "$APPB/bridge/build.gradle"
out="$(brhost)"; rc=$?
[ "$rc" = 0 ] && printf '%s' "$out" | grepq -q '^  bridge modules   :bridge$' && diff -r "$APPN/host-android" "$APPB/host-android" > /dev/null \
  && ok "bridge modules: with the module there, the host is the one every 0.5 app gets (the line is read, not copied)" \
  || bad "bridge modules: the host of an app with one (rc=$rc): $(printf '%s' "$out" | tail -2 | tr '\n' ' ') $(diff -rq "$APPN/host-android" "$APPB/host-android" | head -3 | tr '\n' ' ')"
brname "$APPB" '"bridge"'; rm -rf "$APPB/host-android"; out="$(brhost)"; rc=$?
[ "$rc" != 0 ] && printf '%s' "$out" | grepq -qF 'bridgeModules in keliver.portal.json is a list of Gradle project paths' && [ ! -e "$APPB/host-android" ] \
  && ok "bridge modules: a value that is not a list of project paths is refused" || bad "bridge modules: a bare string (rc=$rc): $(printf '%s' "$out" | head -1)"
brname "$APPB" '[":bridge"]'
out="$(brhost --embed --into "$APPB")"; rc=$?
[ "$rc" = 0 ] && grep -q '^  for (m in bridgeModules) api(project(m))$' "$APPB/keliver-host/build.gradle" && grep -q '^if (!(bridgeModules instanceof List) ' "$APPB/keliver-host/build.gradle" && ! printf '%s' "$out" | grepq -q 'keliver-app:bridge' \
  && ok "bridge modules: --embed into the app's own build depends on the module itself (api: the app names its types)" || bad "bridge modules: --embed into the app (rc=$rc): $(printf '%s' "$out" | tail -2 | tr '\n' ' ')"
EXB="$DISP/bridge-embed-other"; mkdir -p "$EXB"; printf "rootProject.name = 'other'\n" > "$EXB/settings.gradle"
out="$(brhost --embed --into "$EXB")"; rc=$?
[ "$rc" = 0 ] && grep -q "^def keliverPortalJson = file('../../bridge-module/keliver.portal.json')$" "$EXB/keliver-host/build.gradle" \
  && printf '%s' "$out" | grepq -qF "includeBuild('../bridge-module') {" \
  && printf '%s' "$out" | grepq -qF "substitute module('keliver-app:bridge-bridge') using project(':bridge')" && [ "$(cat "$EXB/settings.gradle")" = "rootProject.name = 'other'" ] \
  && ok "bridge modules: --embed into ANOTHER app prints the lines for its settings.gradle (nothing of it changed)" || bad "bridge modules: --embed into another app (rc=$rc): $(printf '%s' "$out" | tail -8 | tr '\n' ' ')"
# An app root that lists the pickers: --pickers wires them; without the flag the root gets none (the factory is null).
APPCP="$DISP/components-pickers"; mkcomp "$APPCP" 0.5.0 "'core', 'material3pickers'"
out="$( cd "$APPCP" && "$SCAFFOLD" --bundle-server "$SERVER" --public-key-file "$KEY" --pickers 2>&1 )"; rc=$?
CPD="$APPCP/host-android/src/main/kotlin/com/example/demo/host"
[ "$rc" = 0 ] && grep -q '^    KeliverComposeMaterial3Pickers = pickersFactory(),$' "$CPD/AppComponentsGroup.kt" && ! grep -q 'KeliverComposeCoil\|Overlays' "$CPD/AppComponentsGroup.kt" \
  && grep -q "keliver-compose-material3-pickers-composeui" "$APPCP/host-android/build.gradle" \
  && ok "MS4-32 slice 3: an app root that lists pickers gets the line's pickers factory with --pickers, and no coil or overlays" \
  || bad "MS4-32 slice 3: the app root's pickers (rc=$rc): $(printf '%s' "$out" | tail -2 | tr '\n' ' ')"
# Refusals, with nothing written: the renderers were never generated; --overlays for a root that lists none.
APPCR="$DISP/components-refuse"; mkcomp "$APPCR" 0.5.0
rm "$APPCR/composeui/src/commonMain/kotlin/com/example/demo/schema/composeui/Generated.kt"
out="$( cd "$APPCR" && "$SCAFFOLD" --bundle-server "$SERVER" --public-key-file "$KEY" 2>&1 )"; rc=$?
[ "$rc" != 0 ] && printf '%s' "$out" | grepq -q "run generateKeliverAppComponents" && [ ! -e "$APPCR/host-android" ] \
  && ok "MS4-32 slice 3: components whose renderers were never generated are refused (nothing written)" || bad "MS4-32 slice 3: the ungenerated components (rc=$rc): $(printf '%s' "$out" | head -2 | tr '\n' ' ')"
out="$( cd "$APPC" && rm -rf host-android && "$SCAFFOLD" --bundle-server "$SERVER" --public-key-file "$KEY" --overlays 2>&1 )"; rc=$?
[ "$rc" != 0 ] && printf '%s' "$out" | grepq -q "lists no material3overlays" && [ ! -e "$APPC/host-android" ] \
  && ok "MS4-32 slice 3: --overlays for an app root that lists no overlays is refused (nothing written)" || bad "MS4-32 slice 3: --overlays on a root without them (rc=$rc): $(printf '%s' "$out" | head -2 | tr '\n' ' ')"
rm -rf "$APPC/host-android"
# --embed: into the app's own build, the dependencies are project dependencies; into another app, the lines to add are printed.
out="$( cd "$APPC" && "$SCAFFOLD" --embed --into "$APPC" --bundle-server "$SERVER" --public-key-file "$KEY" 2>&1 )"; rc=$?
[ "$rc" = 0 ] && grep -q "implementation project(':composeui')" "$APPC/keliver-host/build.gradle" && grep -q "implementation project(':root-protocol-host')" "$APPC/keliver-host/build.gradle" \
  && grep -q '^  return appRootWidgetSystem(imageLoader)$' "$APPC/keliver-host/src/main/kotlin/com/example/demo/host/KeliverLine.kt" && ! grep -q 'keliver-app:' "$APPC/keliver-host/build.gradle" \
  && ok "MS4-32 slice 3: --embed into the app's own build: project dependencies, the app root's widget system" || bad "MS4-32 slice 3: --embed into the app (rc=$rc): $(printf '%s' "$out" | tail -2 | tr '\n' ' ')"
EXC="$DISP/embed-other"; mkdir -p "$EXC"; printf "rootProject.name = 'other'\n" > "$EXC/settings.gradle"
out="$( cd "$APPC" && "$SCAFFOLD" --embed --into "$EXC" --bundle-server "$SERVER" --public-key-file "$KEY" 2>&1 )"; rc=$?
[ "$rc" = 0 ] && grep -q "implementation 'keliver-app:app-components-host'" "$EXC/keliver-host/build.gradle" \
  && printf '%s' "$out" | grepq -q "note: .*includeBuild('../components-0-5-0') {" && printf '%s' "$out" | grepq -q "substitute module('keliver-app:app-components-host') using project(':composeui')" \
  && ok "MS4-32 slice 3: --embed into ANOTHER app prints the includeBuild lines for its settings.gradle (nothing of it changed)" || bad "MS4-32 slice 3: --embed into another app (rc=$rc): $(printf '%s' "$out" | tail -4 | tr '\n' ' ')"
# Review of #437 (M1): an app root that lists no coil gets a host that does not declare coil's level (its widget system renders none).
grep -q '^      KeliverHostFeatures.compose(CoilApi.KEY, CoilApi.LEVEL) +$' "$APPN/host-android/src/main/kotlin/com/example/demo/host/HostFeatures.kt" \
  || bad "M1: the plain host lost coil's level"
APPK="$DISP/components-core-only"; mkcomp "$APPK" 0.5.0 "'core'"
out="$( cd "$APPK" && "$SCAFFOLD" --bundle-server "$SERVER" --public-key-file "$KEY" 2>&1 )"; rc=$?
KD2="$APPK/host-android/src/main/kotlin/com/example/demo/host"
[ "$rc" = 0 ] && ! grep -q 'CoilApi' "$KD2/HostFeatures.kt" && grep -q 'KeliverHostFeatures.compose(CoreApi.KEY, CoreApi.LEVEL)' "$KD2/HostFeatures.kt" \
  && grep -q '^      appComponentsLevels()$' "$KD2/HostFeatures.kt" && ! grep -q 'KeliverComposeCoil' "$KD2/AppComponentsGroup.kt" \
  && ok "M1: an app root with core only gets a host that declares no coil level and renders no coil" \
  || bad "M1: the core-only app root's host (rc=$rc): $(printf '%s' "$out" | tail -2 | tr '\n' ' ')"
# M2: the documented layouts: a catalog alias for the plugin (docs/USAGE.md) and for the protocol-host plugin, the plugin KDoc's
# project(':x').file(...) hostDir resolved through the settings, and the plugin applied by id (apply false) in ANOTHER build file.
APPA="$DISP/components-alias"; mkcomp "$APPA" 0.5.0
printf "plugins {\n  alias(libs.plugins.keliver.app.components)\n}\n" > "$APPA/components/build.gradle.head"
sed -e "/^apply plugin: 'dev.keliver.app-components'/d" -e "s#hostDir = file('../composeui/src/commonMain/kotlin')#hostDir = project(':ui').file('src/commonMain/kotlin')#" "$APPC/components/build.gradle" > "$APPA/components/build.gradle.body"
cat "$APPA/components/build.gradle.head" "$APPA/components/build.gradle.body" > "$APPA/components/build.gradle"; rm "$APPA/components/build.gradle.head" "$APPA/components/build.gradle.body"
mv "$APPA/composeui" "$APPA/ui"
printf "plugins {\n  alias(libs.plugins.keliver.generator.protocol.host)\n}\n\nredwoodSchema {\n  type = \"com.example.demo.root.DemoRoot\"\n}\n" > "$APPA/root-protocol-host/build.gradle"
printf "plugins { id 'dev.keliver.app-components' apply false }\n" > "$APPA/build.gradle"
printf "project(':ui').projectDir = file('ui')\n" >> "$APPA/settings.gradle"
out="$( cd "$APPA" && "$SCAFFOLD" --bundle-server "$SERVER" --public-key-file "$KEY" 2>&1 )"; rc=$?
[ "$rc" = 0 ] && grep -q "substitute module('keliver-app:app-components-host') using project(':ui')" "$APPA/host-android/settings.gradle" \
  && grep -q "substitute module('keliver-app:app-components-root-protocol') using project(':root-protocol-host')" "$APPA/host-android/settings.gradle" \
  && grep -q '^      KeliverHostFeatures.compose(CoilApi.KEY, CoilApi.LEVEL) +$' "$APPA/host-android/src/main/kotlin/com/example/demo/host/HostFeatures.kt" \
  && ok "M2: a catalog alias for the plugin and for the protocol host, hostDir = project(':ui').file(...) through the settings, the plugin also applied elsewhere" \
  || bad "M2: the documented layouts (rc=$rc): $(printf '%s' "$out" | tail -2 | tr '\n' ' ')"
# L1: values that would fail only at compile time are refused up front; an unreadable keliverGroups too. Nothing written.
refuses_comp() { # <label> <fragment> <dir>
  local o r; o="$( cd "$3" && rm -rf host-android && "$SCAFFOLD" --bundle-server "$SERVER" --public-key-file "$KEY" 2>&1 )"; r=$?
  [ "$r" != 0 ] && printf '%s' "$o" | grepq -q -- "$2" && [ ! -e "$3/host-android" ] && ok "$1 (refused, nothing written)" || bad "$1 (rc=$r): $(printf '%s' "$o" | head -2 | tr '\n' ' ')"
}
APPI="$DISP/components-interp"; mkcomp "$APPI" 0.5.0
sed "s/schemaName = 'DemoComponents'/schemaName = '\${prefix}Components'/" "$APPC/components/build.gradle" > "$APPI/components/build.gradle"
refuses_comp "L1: an interpolated schemaName" "is not a plain Kotlin name" "$APPI"
APPV="$DISP/components-groupvar"; mkcomp "$APPV" 0.5.0
sed "s/keliverGroups = \['core', 'coil'\]/keliverGroups = groupsOfTheApp/" "$APPC/components/build.gradle" > "$APPV/components/build.gradle"
refuses_comp "L1: a keliverGroups that is not a literal list" "keliverGroups" "$APPV"
APPM="$DISP/components-multiline"; mkcomp "$APPM" 0.5.0
sed "s/keliverGroups = \['core', 'coil'\]/keliverGroups = listOf(\n      'core',\n      'coil',\n    )/" "$APPC/components/build.gradle" > "$APPM/components/build.gradle"
out="$( cd "$APPM" && "$SCAFFOLD" --bundle-server "$SERVER" --public-key-file "$KEY" 2>&1 )"; rc=$?
[ "$rc" = 0 ] && grep -q 'groups: core, coil' <<<"$out" && ok "L1: a multi-line listOf( keliverGroups is read whole" || bad "L1: the multi-line keliverGroups (rc=$rc): $(printf '%s' "$out" | tail -2 | tr '\n' ' ')"
# M3: a composeui module with no consumable variant for the host is refused early (only when its own kotlin { } block says so).
APPT="$DISP/components-notarget"; mkcomp "$APPT" 0.5.0
printf "apply plugin: 'org.jetbrains.kotlin.multiplatform'\n\nkotlin {\n  iosArm64()\n}\n" > "$APPT/composeui/build.gradle"
refuses_comp "M3: a composeui module with neither jvm() nor an Android target (Android host)" "neither jvm() nor an Android target" "$APPT"
# Review round 2 (M1): targets written with a block are targets (`jvm { }`); a file that declares none (kotlin { sourceSets { } }
# only: a convention plugin declares them) is not guessed at.
for variant in "jvm-block|kotlin {\n  jvm {\n    compilerOptions {}\n  }\n}" "sourcesets-only|kotlin {\n  sourceSets {\n    commonMain {}\n  }\n}"; do
  vn="${variant%%|*}"; vb="${variant#*|}"; APPW="$DISP/components-$vn"; mkcomp "$APPW" 0.5.0
  printf "apply plugin: 'org.jetbrains.kotlin.multiplatform'\n\n$vb\n" > "$APPW/composeui/build.gradle"
  out="$( cd "$APPW" && "$SCAFFOLD" --bundle-server "$SERVER" --public-key-file "$KEY" 2>&1 )"; rc=$?
  [ "$rc" = 0 ] && [ -f "$APPW/host-android/build.gradle" ] && ok "M3: a composeui module with $vn is accepted by the Android host" \
    || bad "M3: composeui with $vn (rc=$rc): $(printf '%s' "$out" | head -2 | tr '\n' ' ')"
done
out="$(cd "$APPT" && rm -rf host-android && "$SCAFFOLD" --bundle-server "$SERVER" --public-key-file "$KEY" 2>&1)"
# Not a pipe: under pipefail, grep -q stopping at its line could end the writer with SIGPIPE and fail a matching check.
grep -q "Add jvm() explicitly" <<<"$out" \
  && ok "M3: the refusal says the fix (add jvm() explicitly)" || bad "M3: the refusal does not say the fix"
# L2: the detection's own failure is not "no components": a crash inside it (the self-test hook) exits 2 through main's handler.
KELIVER_APP_COMPONENTS_SELFTEST_CRASH=1 python3 "$ROOT/scripts/keliver-app-components.py" detect "$APPC" > /dev/null 2>"$DISP/crash.err"; [ "$?" = 2 ] && grep -q "crash requested" "$DISP/crash.err" \
  && ok "L2: a crash inside the detection exits 2 (the scaffolders refuse on anything but 0 and 1)" || bad "L2: the detection's crash did not exit 2"
# L6: a comment that names the plugin is not an application of it.
APPX="$DISP/comment-only"; mkdir -p "$APPX/m"; printf "// apply plugin: 'dev.keliver.app-components' (later)\n" > "$APPX/m/build.gradle"
python3 "$ROOT/scripts/keliver-app-components.py" detect "$APPX" && bad "L6: a comment naming the plugin counted as components" || ok "L6: a comment naming the plugin is not components"
# One detection: the helper the publish-target scaffolder calls says the same for the app, a lock alone, and a plain app.
HELPER="$ROOT/scripts/keliver-app-components.py"; [ -f "$HELPER" ] || HELPER="$(dirname "$SCAFFOLD")/keliver-app-components.py"
APPL="$DISP/lock-only"; mkdir -p "$APPL/m"; printf '{}\n' > "$APPL/m/keliver-app.lock.json"
python3 "$HELPER" detect "$APPC" && python3 "$HELPER" detect "$APPL" && ! python3 "$HELPER" detect "$APPN" \
  && ok "MS4-32 slice 3: the shared detection (an app with the plugin, an app with only the lock, a plain app)" || bad "MS4-32 slice 3: the shared detection"
KELIVER_HOST_ZIPLINE_VERSION=1.28.0-keliver.9 KELIVER_HOST_KOTLIN_VERSION=2.4.99 bash -c 'cd "$1" && rm -rf host-android && "$2" --bundle-server "$3" --public-key-file "$4"' _ "$DISP/fork-0-5-0" "$SCAFFOLD" "$SERVER" "$KEY" > /dev/null 2>&1; rc=$?
[ "$rc" = 0 ] && grep -q "^  id 'dev.keliver.zipline' version '1.28.0-keliver.9'$" "$DISP/fork-0-5-0/host-android/build.gradle" \
  && grep -q "id 'org.jetbrains.kotlin.android' version '2.4.99'" "$DISP/fork-0-5-0/host-android/build.gradle" \
  && ok "NF2: KELIVER_HOST_*_VERSION still override the fork line's defaults" || bad "NF2: the overrides on the fork line (rc=$rc)"
# M1: a SNAPSHOT of the next minor (a checkout's own build before its line exists) gets the newest
# line, with the warning.
out="$(KELIVER_HOST_KELIVER_VERSION=0.6.0-SNAPSHOT bash -c 'cd "$1" && rm -rf host-android && "$2" --bundle-server "$3" --public-key-file "$4"' _ "$DISP/fork-0-5-0" "$SCAFFOLD" "$SERVER" "$KEY" 2>&1)"; rc=$?
[ "$rc" = 0 ] && grep -qx "  id 'com.android.application' version '9.3.3'" "$DISP/fork-0-5-0/host-android/build.gradle" \
  && grep -q "implementation 'dev.keliver:keliver-treehouse-host:0.6.0-SNAPSHOT'" "$DISP/fork-0-5-0/host-android/build.gradle" \
  && printf '%s' "$out" | grepq -q "^warning: Keliver 0.6.0-SNAPSHOT is past the newest line this tools bundle knows (0.5): it gets the 0.5 line's toolchain" \
  && printf '%s' "$out" | grepq -q "^  Keliver          0.6.0-SNAPSHOT (the 0.5 line: dev.keliver.zipline 1.28.0-keliver.3, Kotlin 2.4.21, AGP 9.3.3, compileSdk 37)$" \
  && ok "M1: Keliver 0.6.0-SNAPSHOT scaffolds on the 0.5 line, with a warning, and the summary says which line" \
  || bad "M1: 0.6.0-SNAPSHOT (rc=$rc): $(printf '%s' "$out" | grep -iE 'warning|Keliver  ' | head -2 | tr '\n' ' ')"

echo "=== the toolchain follows the line (keliver-runtime-line.sh's table)"
# The 0.4.1 app above: exactly the lines it had before the table (AGP 8.12.0 applying Kotlin's
# Android plugin, compileSdk and targetSdk 35, JDK 17), in the host and in the library.
grep -qx "  id 'com.android.application' version '8.12.0'" "$H/build.gradle" && grep -qx "  id 'org.jetbrains.kotlin.android' version '2.2.0'" "$H/build.gradle" \
  && grep -qx '  compileSdk 35' "$H/build.gradle" && grep -qx '    targetSdk 35' "$H/build.gradle" \
  && grep -qx '  compileOptions { sourceCompatibility JavaVersion.VERSION_17; targetCompatibility JavaVersion.VERSION_17 }' "$H/build.gradle" \
  && grep -qx 'kotlin { jvmToolchain(17) }' "$H/build.gradle" \
  && grep -qx "  id 'org.jetbrains.kotlin.android'" "$L/build.gradle" && grep -qx '  compileSdk 35' "$L/build.gradle" && grep -qx 'kotlin { jvmToolchain(17) }' "$L/build.gradle" \
  && ok "0.4 line: AGP 8.12.0 with Kotlin's Android plugin applied, compileSdk/targetSdk 35, JDK 17 (host and library, as before)" \
  || bad "0.4 line: the host's toolchain changed: $(grep -hE "com.android|kotlin.android|compileSdk|targetSdk" "$H/build.gradle" "$L/build.gradle" | tr -s ' ' | tr '\n' '|')"
for v in 0.5.0 0.5.1-SNAPSHOT; do
  HF="$DISP/fork-${v//./-}/host-android/build.gradle"
  [ "$v" = 0.5.0 ] && HF="$DISP/fork-0-5-0-fresh/host-android/build.gradle"
  if [ "$v" = 0.5.0 ]; then
    # fork-0-5-0's host was rewritten with overrides above: scaffold a clean copy.
    APPF="$DISP/fork-0-5-0-fresh"; mkdir -p "$APPF/src/jsMain/kotlin/screens"
    cp "$DISP/fork-0-5-0/keliver.portal.json" "$APP/settings.gradle" "$APPF/"; cp "$APP/src/jsMain/kotlin/screens/home.kt" "$APPF/src/jsMain/kotlin/screens/"
    keliver_require_isolated_store "$DISP" "$APPF" > /dev/null || { echo "isolation guard refused" >&2; exit 2; }
    ( cd "$APPF" && "$SCAFFOLD" --bundle-server "$SERVER" --public-key-file "$KEY" > /dev/null 2>&1 ) || bad "the fresh 0.5.0 scaffold failed"
  fi
  grep -qx "  id 'com.android.application' version '9.3.3'" "$HF" \
    && grep -q "^  id 'org.jetbrains.kotlin.android' version '2.4.21' apply false //" "$HF" \
    && grep -qx '  compileSdk 37' "$HF" && grep -qx '    targetSdk 36' "$HF" && grep -qx 'kotlin { jvmToolchain(17) }' "$HF" \
    && ok "0.5 line ($v): AGP 9.3.3 with built-in Kotlin (Kotlin's Android plugin only pins its version), compileSdk 37, targetSdk 36, JDK 17" \
    || bad "0.5 line ($v): $(grep -hE "com.android|kotlin.android|compileSdk|targetSdk" "$HF" 2>/dev/null | tr -s ' ' | tr '\n' '|')"
  # Coil and its fetcher come from keliver-image at the app's version (never a pin that can split
  # Coil's modules across versions); OkHttp and coroutines are the line's (Keliver's catalog).
  grep -q "^  implementation 'dev.keliver:keliver-image:$v' //" "$HF" && ! grep -q 'io.coil-kt' "$HF" \
    && grep -qx "  implementation 'com.squareup.okhttp3:okhttp:5.5.1'" "$HF" \
    && grep -qx "  testImplementation 'com.squareup.okhttp3:mockwebserver3:5.5.1'" "$HF" \
    && grep -qx "  implementation 'org.jetbrains.kotlinx:kotlinx-coroutines-core:1.11.0'" "$HF" \
    && grep -q "^  testImplementation 'org.jetbrains.kotlinx:kotlinx-coroutines-test:1.11.0' //" "$HF" \
    && grep -q "^  testImplementation 'com.squareup.okhttp3:okhttp-tls:5.5.1' //" "$HF" \
    && ok "0.5 line ($v): keliver-image (no Coil pin), OkHttp, mockwebserver3 and okhttp-tls 5.5.1, coroutines 1.11.0 (and coroutines-test for its tests)" \
    || bad "0.5 line ($v): $(grep -hE "coil|keliver-image|okhttp|coroutines" "$HF" 2>/dev/null | tr -s ' ' | tr '\n' '|')"
done
grep -qx "  implementation 'io.coil-kt.coil3:coil-compose-core:3.3.0'" "$H/build.gradle" && grep -qx "  implementation 'io.coil-kt.coil3:coil-network-okhttp:3.3.0'" "$H/build.gradle" \
  && grep -qx "  implementation 'com.squareup.okhttp3:okhttp:5.1.0'" "$H/build.gradle" && grep -qx "  testImplementation 'com.squareup.okhttp3:mockwebserver3:5.1.0'" "$H/build.gradle" \
  && grep -qx "  implementation 'io.coil-kt.coil3:coil-network-okhttp:3.3.0'" "$L/build.gradle" && grep -qx "  implementation 'com.squareup.okhttp3:okhttp:5.1.0'" "$L/build.gradle" \
  && ! grep -qE 'keliver-image|coroutines-test' "$H/build.gradle" "$L/build.gradle" \
  && ok "0.4 line: Coil 3.3.0 and OkHttp 5.1.0 pinned, no keliver-image (host and library, as before)" \
  || bad "0.4 line: the image dependencies changed: $(grep -hE "coil|keliver-image|okhttp" "$H/build.gradle" "$L/build.gradle" | tr -s ' ' | tr '\n' '|')"
KELIVER_HOST_AGP_VERSION=8.12.0 bash -c 'cd "$1" && rm -rf host-android && "$2" --bundle-server "$3" --public-key-file "$4"' _ "$DISP/fork-0-5-0" "$SCAFFOLD" "$SERVER" "$KEY" > /dev/null 2>&1; rc=$?
[ "$rc" = 0 ] && grep -qx "  id 'com.android.application' version '8.12.0'" "$DISP/fork-0-5-0/host-android/build.gradle" \
  && grep -qx "  id 'org.jetbrains.kotlin.android' version '2.4.21'" "$DISP/fork-0-5-0/host-android/build.gradle" \
  && ok "0.5 line with KELIVER_HOST_AGP_VERSION=8.12.0: Kotlin's Android plugin is applied again (what AGP 8 needs)" || bad "the AGP override on the 0.5 line (rc=$rc)"
# The host builds with the app's wrapper: an app on 0.5.0 whose wrapper is older than AGP 9.3.3's
# floor (Gradle 9.5.0) is told what to set; one on the line's Gradle is not; a 0.4.1 app on 9.0.0 is not.
WF="$DISP/fork-0-5-0-fresh"; rm -rf "$WF/host-android"
bash "$ROOT/scripts/keliver-app-wrapper.sh" "$WF"
out="$( cd "$WF" && "$SCAFFOLD" --bundle-server "$SERVER" --public-key-file "$KEY" 2>&1 )"; rc=$?
[ "$rc" = 0 ] && printf '%s' "$out" | grepq -q "warning: this app's Gradle wrapper is Gradle 9.0.0; AGP 9.3.3 (Keliver 0.5.0) needs Gradle 9.5.0 or newer" \
  && printf '%s' "$out" | grepq -qF 'distributionUrl=https\://services.gradle.org/distributions/gradle-9.7.1-bin.zip' \
  && printf '%s' "$out" | grepq -q 'distributionSha256Sum=acd53f1edaf02f1a8ff99879f8a34b302661a057d9b063ae9e35b552f804d20a' \
  && ok "0.5 line: an app wrapper on Gradle 9.0.0 is warned, with the lines to set (Gradle 9.7.1 and its sha256)" \
  || bad "0.5 line: no warning about the app's Gradle 9.0.0 (rc=$rc): $(printf '%s' "$out" | grep -i gradle | head -2 | tr '\n' ' ')"
rm -rf "$WF/host-android"; bash "$ROOT/scripts/keliver-app-wrapper.sh" "$WF" 0.5.0
out="$( cd "$WF" && "$SCAFFOLD" --bundle-server "$SERVER" --public-key-file "$KEY" 2>&1 )"; rc=$?
[ "$rc" = 0 ] && ! printf '%s' "$out" | grepq -q "Gradle wrapper is Gradle" && ok "0.5 line: an app wrapper on the line's Gradle 9.7.1 is not warned" || bad "0.5 line: warned on Gradle 9.7.1 (rc=$rc)"
A04="$DISP/old-wrapper"; mkdir -p "$A04/src/jsMain/kotlin/screens"
cp "$APP/keliver.portal.json" "$APP/settings.gradle" "$A04/"; cp "$APP/src/jsMain/kotlin/screens/home.kt" "$A04/src/jsMain/kotlin/screens/"
bash "$ROOT/scripts/keliver-app-wrapper.sh" "$A04"
keliver_require_isolated_store "$DISP" "$A04" > /dev/null || { echo "isolation guard refused" >&2; exit 2; }
out="$( cd "$A04" && "$SCAFFOLD" --bundle-server "$SERVER" --public-key-file "$KEY" 2>&1 )"; rc=$?
[ "$rc" = 0 ] && grep -q 'gradle-9.0.0-bin' "$A04/gradle/wrapper/gradle-wrapper.properties" && ! printf '%s' "$out" | grepq -q "Gradle wrapper is Gradle" \
  && ok "0.4 line: a 0.4.1 app on Gradle 9.0.0 (AGP 8.12.0 needs 8.13+) is not warned" || bad "0.4 line: the 0.4.1 app on Gradle 9.0.0 (rc=$rc): $(printf '%s' "$out" | grep -i warning | head -1)"
# --embed on 0.5.0: the library names the fork's plugin; an existing app still on app.cash.zipline is warned.
EXF="$DISP/existing-fork"; mkdir -p "$EXF/app"
printf "pluginManagement { repositories { google(); mavenCentral(); gradlePluginPortal() } }\nrootProject.name = 'existing'\ninclude ':app'\n" > "$EXF/settings.gradle"
printf "plugins {\n  id 'com.android.application' version '9.3.3' apply false\n  id 'app.cash.zipline' version '1.22.0' apply false\n}\n" > "$EXF/build.gradle"
out="$( cd "$DISP/fork-0-5-0" && "$SCAFFOLD" --embed --into "$EXF" --bundle-server "$SERVER" --public-key-file "$KEY" 2>&1 )"; rc=$?
LF="$EXF/keliver-host/build.gradle"
[ "$rc" = 0 ] && grep -q "^  id 'dev.keliver.zipline' // IR rewrite" "$LF" && grep -q "implementation 'dev.keliver.zipline:zipline:1.28.0-keliver.3'" "$LF" \
  && ! grep -qE "['\"]app\.cash\.zipline['\":]" "$LF" \
  && printf '%s' "$out" | grepq -q "warning: no dev.keliver.zipline plugin found" \
  && printf '%s' "$out" | grepq -q "names app.cash.zipline: Keliver 0.5.0 builds on Keliver's Zipline fork" \
  && printf '%s' "$out" | grepq -q "warning: no Kotlin 2.4.21 found" \
  && ok "NF2: --embed on 0.5.0 writes the fork's plugin id and libraries, and warns about the app's app.cash.zipline and its Kotlin" \
  || bad "NF2: --embed on 0.5.0 (rc=$rc): $(printf '%s' "$out" | grep warning | tr '\n' ' ')"
! grep -q "^  id 'org.jetbrains.kotlin.android'" "$LF" && grep -q "^  // Kotlin: AGP 9 compiles this module itself (built-in Kotlin)" "$LF" \
  && grep -qx '  compileSdk 37' "$LF" && grep -qx 'kotlin { jvmToolchain(17) }' "$LF" \
  && printf '%s' "$out" | grepq -q "note: Keliver 0.5.0's libraries need .* on AGP 9.1.1 or newer (Keliver builds with 9.3.3) and compileSdk 37" \
  && grep -q "^  implementation 'dev.keliver:keliver-image:0.5.0' //" "$LF" && ! grep -q 'io.coil-kt' "$LF" \
  && grep -qx "  implementation 'com.squareup.okhttp3:okhttp:5.5.1'" "$LF" \
  && ok "0.5 line: --embed applies no Kotlin plugin (the app's AGP 9 compiles Kotlin), compileSdk 37, says the app needs AGP 9.1.1+, keliver-image and OkHttp 5.5.1" \
  || bad "0.5 line: --embed's toolchain: $(grep -hE "kotlin.android|Kotlin:|compileSdk" "$LF" | tr -s ' ' | tr '\n' '|') $(printf '%s' "$out" | grep note: | head -1)"
grep -q 'note: without a requestPolicy (KeliverConfig)' "$LF" && ok "request policy: an --embed host on 0.5.0 says it in a release build" || bad "request policy: the --embed host on 0.5.0 says nothing"
[ ! -e "$EXF/keliver-host/src/main/res/xml" ] && ! grep -q 'dataExtractionRules\|taskAffinity' "$EXF/keliver-host/src/main/AndroidManifest.xml" "$LF" \
  && ok "own data: an --embed host leaves the app's backup rules and activities to the app" || bad "own data: the --embed host on 0.5.0 carries the standalone host's rules"
# The lowest sequence, embedded: 1 in keliver.properties, and a release build refuses 0 without the opt-out.
grep -qx 'keliver.minSequence=1' "$EXF/keliver-host/keliver.properties" && grep -qx 'keliver.allowAnySequence=' "$EXF/keliver-host/keliver.properties" \
  && grep -q "  def anySequence = setting('keliver.allowAnySequence', '')" "$LF" && grep -q "if (!lowest && anySequence != 'true') {" "$LF" \
  && grep -q 'keliver-host/keliver.properties = your newest published sequence (bundles/index.json); it is 1 now' <<< "$out" \
  && ok "lowest sequence: an --embed host on 0.5.0 starts at 1 and its release build refuses 0 without keliver.allowAnySequence" \
  || bad "lowest sequence: the --embed host on 0.5.0"
grep -qx 'keliver.releaseTrustsDevelopmentKey=' "$EXF/keliver-host/keliver.properties" \
  && grep -q "^def releaseTrustsDevelopmentKey = setting('keliver.releaseTrustsDevelopmentKey', '')$" "$LF" \
  && grep -q 'checkKeliver' "$LF" && ! grep -q '@@' "$LF" \
  && grep -qx "$(tr -d '[:space:]' < "$KEY")" "$EXF/keliver-host/keliver-development-key.pub" \
  && ok "development key: an --embed host on 0.5.0 records it, and each variant that is not debug checks its key and minimum" \
  || bad "development key: the --embed host on 0.5.0"
# review-340: an existing app that pins the fork's plugin at another version than the library gets is warned, and left as it is.
EXS="$DISP/existing-stale-pin"; mkdir -p "$EXS/app"
printf "pluginManagement { repositories { google(); mavenCentral(); gradlePluginPortal() } }\nrootProject.name = 'existing'\ninclude ':app'\n" > "$EXS/settings.gradle"
printf "plugins {\n  id 'com.android.application' version '9.3.3' apply false\n  id 'dev.keliver.zipline' version '1.28.0-keliver.1' apply false\n}\n" > "$EXS/build.gradle"
out2="$( cd "$DISP/fork-0-5-0" && "$SCAFFOLD" --embed --into "$EXS" --bundle-server "$SERVER" --public-key-file "$KEY" 2>&1 )"; rc2=$?
[ "$rc2" = 0 ] && printf '%s' "$out2" | grepq -q "pins the dev.keliver.zipline plugin at 1.28.0-keliver.1, and the library builds on 1.28.0-keliver.3" \
  && grep -q "version '1.28.0-keliver.1'" "$EXS/build.gradle" \
  && ok "review-340: --embed warns about an existing plugin pin on another version and leaves it" \
  || bad "review-340: --embed's stale plugin pin (rc=$rc2): $(printf '%s' "$out2" | grep warning | tr '\n' ' ')"
# M1 (the slice 2 review): an embedded host never replaces the app's own Coil singleton; the standalone host owns it.
grep -rq 'OWNS_COIL_SINGLETON: Boolean = false$' "$EXF/keliver-host/src/main" && ! grep -rq 'OWNS_COIL_SINGLETON: Boolean = true' "$EXF/keliver-host/src/main" \
  && grep -q 'OWNS_COIL_SINGLETON: Boolean = true$' "$KF" \
  && ok "M1: an --embed host leaves the app's Coil singleton alone (the standalone host owns it)" \
  || bad "M1: the Coil singleton ownership of the embedded / standalone 0.5 host"
# The guest's images: a loader of the host's own with Keliver's limits; the app's own is shared only when KeliverConfig says so.
KH="$(find "$EXF/keliver-host/src/main" -name KeliverHost.kt)"
grep -q '^    lineGuestImageLoader(this.context, config.shareAppImageLoader, origins, showsDeveloperText) { Log.w(TAG, it) }$' "$KH" \
  && grep -q '^    val origins = guestImageOriginList(config.imageOrigins, config.requestPolicy?.origin?.toString(), config.bundleServer) {$' "$KH" \
  && [ "$(grep -c '^ *\(val \)\{0,1\}imageOrigins: ImageOrigins? = null,$' "$KH")" = 2 ] && grep -q '^      imageOrigins = imageOrigins,$' "$KH" \
  && [ -f "${KH%/*}/GuestImageOrigins.kt" ] && grep -q '^  return lineImageLoader(shareAppImageLoader) { beside -> guestImageLoaderFor(context, beside, origins, debug, log) }$' "$KF" \
  && [ "$(grep -c '^ *\(val \)\{0,1\}shareAppImageLoader: Boolean = false,$' "$KH")" = 2 ] && grep -q '^      shareAppImageLoader = shareAppImageLoader,$' "$KH" \
  && ! grep -q 'ImageLoader.Builder' "$KH" && grep -q '^    coil = ComposeUiKeliverComposeCoilWidgetFactory(imageLoader),$' "$KF" && grep -q '^  shareAppImageLoader -> null$' "$KF" \
  && ok "0.5 line: the guest's images load through the host's own limited loader with the image origins (KeliverConfig.imageOrigins, following requestPolicy), or the app's when KeliverConfig.shareAppImageLoader is set" \
  || bad "0.5 line: the image loader of the host: $(grep -n 'mageLoader' "$KH" | tr '\n' '|')"
# MS4-14b: nor does an embedded host touch the adopter's activity window (the system bars follow the theme only in the standalone host).
grep -rq 'OWNS_WINDOW: Boolean = false$' "$EXF/keliver-host/src/main" && ! grep -rq 'OWNS_WINDOW: Boolean = true' "$EXF/keliver-host/src/main" \
  && ok "MS4-14b: an --embed host leaves the adopter's window and system bars alone" \
  || bad "MS4-14b: the window ownership of the embedded 0.5 host"
grep -q "^  Kotlin plugin    none (AGP's built-in Kotlin), for AGP 9.3.3 (build.gradle)$" <<<"$out" \
  && grep -q "^  Keliver          0.5.0 (the 0.5 line: dev.keliver.zipline 1.28.0-keliver.3, Kotlin 2.4.21, compileSdk 37)$" <<<"$out" \
  && ! grep -q "could not read .*AGP version" <<<"$out" \
  && ok "L1: --embed read the app's AGP 9.3.3 from its build.gradle, and says so" || bad "L1: --embed's Kotlin plugin summary: $(printf '%s' "$out" | grep -E 'Kotlin plugin|Keliver  ' | tr '\n' ' ')"
# L1 (review of #299): the Kotlin plugin line follows the APP's AGP and android.builtInKotlin, not
# the line's AGP. <label> <app's version> <its gradle.properties or -> <build file name> <its text> <want: applied|builtin|builtin-false>
embed_kotlin() {
  local label="$1" from="$2" props="$3" file="$4" text="$5" want="$6" d lf out rc got
  d="$DISP/kotlin-$(printf '%s' "$label" | tr -c 'A-Za-z0-9' '-')"; mkdir -p "$d/app"
  printf "rootProject.name = 'existing'\ninclude ':app'\n" > "$d/settings.gradle"
  [ "$file" = settings.gradle ] && printf "%b" "$text" >> "$d/settings.gradle" || { mkdir -p "$(dirname "$d/$file")"; printf "%b" "$text" > "$d/$file"; }
  [ "$props" = - ] || printf "%b" "$props" > "$d/gradle.properties"
  out="$( cd "$from" && "$SCAFFOLD" --embed --into "$d" --bundle-server "$SERVER" --public-key-file "$KEY" 2>&1 )"; rc=$?
  lf="$d/keliver-host/build.gradle"
  if grep -qx "  id 'org.jetbrains.kotlin.android'" "$lf"; then got=applied
  elif grep -q "^  id 'org.jetbrains.kotlin.android' // this app sets android.builtInKotlin=false" "$lf"; then got=builtin-false
  elif grep -q "^  // Kotlin: AGP 9 compiles this module itself (built-in Kotlin)" "$lf"; then got=builtin
  else got=none; fi
  [ "$rc" = 0 ] && [ "$got" = "$want" ] && ok "L1: --embed, $label: $want" || bad "L1: --embed, $label: rc=$rc, got $got (want $want) $(printf '%s' "$out" | grep -E 'Kotlin plugin' | tr '\n' ' ')"
  # AGP 9 refuses Kotlin's Android plugin unless android.newDsl=false too (measured on 9.3.3).
  local newdsl_warned=no; printf '%s' "$out" | grepq -q "^warning: .* sets android.builtInKotlin=false but not android.newDsl=false" && newdsl_warned=yes
  case "$want|$props" in
    builtin-false\|*newDsl=false*|builtin\|*|applied\|*) [ "$newdsl_warned" = no ] || bad "L1: --embed, $label: warned about android.newDsl" ;;
    builtin-false\|*) [ "$newdsl_warned" = yes ] && ok "L1: --embed, $label: warns that AGP 9 also needs android.newDsl=false" || bad "L1: --embed, $label: no android.newDsl warning" ;;
  esac
  # An app whose AGP is older than the line builds on is told so; one that is new enough, and any app on 0.4 (no floor measured), is not.
  local agp_warned=no; printf '%s' "$out" | grepq -q "^warning: .* is on AGP [0-9.]* (.*), older than 9.1.1: " && agp_warned=yes
  case "$label" in
    "0.5.0 into AGP 8."*|"0.5.0 into AGP 9.1.0"*) [ "$agp_warned" = yes ] && ok "--embed, $label: says the app's AGP is older than 9.1.1" || bad "--embed, $label: no warning about the app's AGP" ;;
    *) [ "$agp_warned" = no ] || bad "--embed, $label: warned about the app's AGP" ;;
  esac
  rm -rf "$d"
}
F05="$DISP/fork-0-5-0-fresh"
embed_kotlin "0.5.0 into AGP 9.3.3 (catalog), builtInKotlin=false" "$F05" "android.builtInKotlin=false\nandroid.newDsl=false\n" gradle/libs.versions.toml \
  '[versions]\nagp = "9.3.3"\n[plugins]\nandroid-application = { id = "com.android.application", version.ref = "agp" }\n' builtin-false
embed_kotlin "0.5.0 into AGP 9.3.3 (settings), builtInKotlin = true" "$F05" "android.builtInKotlin = true\n" settings.gradle \
  "plugins { id 'com.android.application' version '9.3.3' apply false }\n" builtin
embed_kotlin "0.5.0 into AGP 8.13.0 (buildscript classpath)" "$F05" - build.gradle \
  "buildscript { dependencies { classpath 'com.android.tools.build:gradle:8.13.0' } }\n" applied
# The two sides of the floor: 9.1.0 is what the libraries' own metadata asks for, 9.1.1 what Google asks for compileSdk 37.
for v in 9.1.0 9.1.1; do embed_kotlin "0.5.0 into AGP $v" "$F05" - build.gradle "plugins { id 'com.android.application' version '$v' apply false }\n" builtin; done
embed_kotlin "0.4.1 into AGP 9.3.3 with built-in Kotlin (kts)" "$APP" - build.gradle.kts \
  'plugins { id("com.android.application") version "9.3.3" apply false }\n' builtin
embed_kotlin "0.4.1 into AGP 9.3.3, builtInKotlin=false" "$APP" "org.gradle.jvmargs=-Xmx2g\nandroid.builtInKotlin=false\n" build.gradle \
  "plugins { id 'com.android.application' version '9.3.3' apply false }\n" builtin-false
embed_kotlin "0.4.1 into AGP 8.12.0" "$APP" - build.gradle "plugins { id 'com.android.application' version '8.12.0' apply false }\n" applied
# An app whose AGP cannot be read: the line's AGP is assumed, and the note says to check.
ND="$DISP/kotlin-unread"; mkdir -p "$ND"; printf "rootProject.name = 'existing'\n" > "$ND/settings.gradle"
out="$( cd "$F05" && "$SCAFFOLD" --embed --into "$ND" --bundle-server "$SERVER" --public-key-file "$KEY" 2>&1 )"; rc=$?
[ "$rc" = 0 ] && grep -q "^  // Kotlin: AGP 9 compiles this module itself" "$ND/keliver-host/build.gradle" \
  && printf '%s' "$out" | grepq -q "^note: could not read $ND's AGP version .*assumes AGP 9.3.3, the line's" \
  && printf '%s' "$out" | grepq -q "^  Kotlin plugin    none (AGP's built-in Kotlin), for AGP 9.3.3 (assumed: the line's)$" \
  && ok "L1: --embed into an app whose AGP it cannot read assumes the line's (9.3.3) and says to check" || bad "L1: unread AGP (rc=$rc): $(printf '%s' "$out" | grep -E '^note: could not|Kotlin plugin' | tr '\n' ' ')"
rm -rf "$ND"
# The helper must sit beside the scaffolder (the tools bundle's bin/ carries it).
NL="$DISP/noline"; mkdir -p "$NL"; cp "$SCAFFOLD" "$NL/"; cp -R "$(dirname "$SCAFFOLD")/templates" "$NL/" 2>/dev/null || cp -R "$(dirname "$SCAFFOLD")/../templates" "$NL/"
before="$(snapshot "$APP")"
out="$( cd "$APP" && "$NL/keliver-new-production-host.sh" --embed --into "$EXF" --module nl --bundle-server "$SERVER" --public-key-file "$KEY" 2>&1 )"; rc=$?
[ "$rc" != 0 ] && printf '%s' "$out" | grepq -q "keliver-runtime-line.sh is missing" && [ ! -e "$EXF/nl" ] && [ "$before" = "$(snapshot "$APP")" ] \
  && ok "NF2: without keliver-runtime-line.sh beside it, the scaffolder refuses and writes nothing" || bad "NF2: no keliver-runtime-line.sh (rc=$rc): $(printf '%s' "$out" | tail -1)"

echo "=== the 0.4 line, byte for byte (L2: scripts/fixtures/host-0.4.1/*.sha256)"
# A 0.4.1 app's host and embedded module, every file's sha256, against the manifests recorded from
# the scaffolders of 77fdf8f81 (scripts/fixtures/host-0.4.1/README.md): no template edit for a later line can
# change what a 0.4.x app gets. KELIVER_HOST_MANIFEST_WRITE=1 rewrites them instead (only for a
# deliberate change to the 0.4 line's output).
MF="$ROOT/scripts/fixtures/host-0.4.1"
manifest() { ( cd "$1" && find . -type f ! -path './.gradle/*' | LC_ALL=C sort | while IFS= read -r f; do shasum -a 256 "$f"; done ) }
check_manifest() { # <label> <dir> <manifest file>
  local got; got="$(manifest "$2")"
  if [ "${KELIVER_HOST_MANIFEST_WRITE:-0}" = 1 ]; then
    mkdir -p "$(dirname "$3")"; printf '%s\n' "$got" > "$3"; echo "  (wrote $3: $(printf '%s\n' "$got" | wc -l | tr -d ' ') files)"
  elif [ ! -f "$3" ]; then
    bad "$1: no manifest $3"
  elif [ "$got" = "$(cat "$3")" ]; then
    ok "$1: $(printf '%s\n' "$got" | wc -l | tr -d ' ') files, byte-identical to $(basename "$3")"
  else
    bad "$1 differs from $(basename "$3"): $(diff <(cat "$3") <(printf '%s\n' "$got") | grep '^[<>]' | head -4 | tr '\n' ' ')"
  fi
}
A41="$DISP/line-0.4.1"; mkdir -p "$A41/src/jsMain/kotlin/screens" "$DISP/line-0.4.1-existing/app"
cp "$DISP/portal.json.good" "$A41/keliver.portal.json"; cp "$APP/settings.gradle" "$A41/"; cp "$APP/src/jsMain/kotlin/screens/home.kt" "$A41/src/jsMain/kotlin/screens/"
printf "rootProject.name = 'existing'\ninclude ':app'\n" > "$DISP/line-0.4.1-existing/settings.gradle"
printf "plugins { id 'com.android.application' version '8.12.0' apply false }\n" > "$DISP/line-0.4.1-existing/build.gradle"
keliver_require_isolated_store "$DISP" "$A41" > /dev/null || { echo "isolation guard refused" >&2; exit 2; }
( cd "$A41" && "$SCAFFOLD" --bundle-server "$SERVER" --api-base-url "https://api.example.com/v1" --public-key-file "$KEY" > /dev/null 2>&1 ) \
  && check_manifest "0.4.1, the standalone host" "$A41/host-android" "$MF/android.sha256" || bad "0.4.1: the standalone scaffold failed"
( cd "$A41" && "$SCAFFOLD" --embed --into "$DISP/line-0.4.1-existing" --bundle-server "$SERVER" --channel beta --public-key-file "$KEY" > /dev/null 2>&1 ) \
  && check_manifest "0.4.1, --embed" "$DISP/line-0.4.1-existing/keliver-host" "$MF/android-embed.sha256" || bad "0.4.1: the --embed scaffold failed"
rm -rf "$A41" "$DISP/line-0.4.1-existing"

echo "=== --production-key: the release build trusts a key of its own, debug builds the development key"
prod_app() { # <dir> <keliver version>
  mkdir -p "$1/src/jsMain/kotlin/screens"
  sed "s/0\.4\.1/$2/" "$DISP/portal.json.good" > "$1/keliver.portal.json"
  cp "$APP/settings.gradle" "$1/"; cp "$APP/src/jsMain/kotlin/screens/home.kt" "$1/src/jsMain/kotlin/screens/"
  keliver_require_isolated_store "$DISP" "$1" > /dev/null || { echo "isolation guard refused" >&2; exit 2; }
}
prod_keys() { # <module> <version>: the release key is the production one, and the store's is in the debug-only file alone,
  # and (0.5) in keliver-development-key.pub, the record of what a release build refuses
  cmp -s "$1/src/main/assets/keliver/portal_ed25519.pub" "$OTHER" && cmp -s "$1/src/debug/keliver/portal_ed25519.pub" "$KEY" \
    && [ "$(grep -rlF --exclude=keliver-development-key.pub "$(tr -d '[:space:]' < "$KEY")" "$1" | wc -l | tr -d ' ')" = 1 ] \
    && if [ "$2" = 0.4.1 ]; then [ ! -e "$1/keliver-development-key.pub" ]; else grep -qxF "$(tr -d '[:space:]' < "$KEY")" "$1/keliver-development-key.pub"; fi
}
EXP="$DISP/prodkey-existing"; mkdir -p "$EXP"; printf "rootProject.name = 'existing'\n" > "$EXP/settings.gradle"
for v in 0.4.1 0.5.0; do
  AP="$DISP/prodkey-$v"; prod_app "$AP" "$v"
  out="$( cd "$AP" && "$SCAFFOLD" --bundle-server "$SERVER" --production-key "$OTHER" 2>&1 )"; rc=$?
  [ "$rc" = 0 ] && prod_keys "$AP/host-android" "$v" && ok "$v: --production-key: the release build has the production key, the debug build the store's" \
    || bad "$v: --production-key (rc=$rc): $(printf '%s' "$out" | tail -2 | tr '\n' ' ')"
  grep -q "the RELEASE build does not run the bundles your development portal signs" <<< "$out" && ! grep -q "trusts this app's DEVELOPMENT key" <<< "$out" \
    && ok "$v: --production-key says which bundles the release build does not run, and warns of no development key" || bad "$v: --production-key's summary"
  out="$( cd "$AP" && "$SCAFFOLD" --embed --into "$EXP" --module "host${v//./}" --bundle-server "$SERVER" --production-key "$OTHER" 2>&1 )"; rc=$?
  [ "$rc" = 0 ] && prod_keys "$EXP/host${v//./}" "$v" && ok "$v: --embed --production-key: the same two keys" \
    || bad "$v: --embed --production-key (rc=$rc): $(printf '%s' "$out" | tail -2 | tr '\n' ' ')"
done

echo "=== without a store: accepted, and said so"
unset PORTAL_STORE
APP2="$DISP/demo2"; mkdir -p "$APP2/src/jsMain/kotlin/screens"
cp "$APP/keliver.portal.json" "$APP/settings.gradle" "$APP2/"; cp "$APP/src/jsMain/kotlin/screens/home.kt" "$APP2/src/jsMain/kotlin/screens/"
keliver_require_isolated_store "$DISP" "$APP2" > /dev/null || { echo "isolation guard refused" >&2; exit 2; }
out="$( cd "$APP2" && "$SCAFFOLD" --bundle-server "$SERVER" --public-key-file "$OTHER" 2>&1 )"; rc=$?
[ "$rc" = 0 ] && printf '%s' "$out" | grepq -q "NOT checked against a store" && grep -q "could NOT be checked whether $OTHER is this app's DEVELOPMENT key" <<< "$out" \
  && ok "with no store, a key file is accepted and marked unchecked, also for being the development key" || bad "no-store scaffold: rc=$rc $(printf '%s' "$out" | tail -2 | tr '\n' ' ')"
APP3="$DISP/prodkey-nostore"; prod_app "$APP3" 0.4.1
out="$( cd "$APP3" && "$SCAFFOLD" --bundle-server "$SERVER" --production-key "$OTHER" 2>&1 )"; rc=$?
[ "$rc" = 0 ] && [ ! -e "$APP3/host-android/src/debug/keliver" ] && grep -q "no development key was written" <<< "$out" \
  && grep -q "could NOT be checked whether $OTHER is this app's DEVELOPMENT key" <<< "$out" \
  && ok "with no store, --production-key writes no debug key, and says so and that the key is unchecked" || bad "no-store --production-key (rc=$rc): $(printf '%s' "$out" | tail -2 | tr '\n' ' ')"
out="$("$SCAFFOLD" --help)"; rc=$?
[ "$rc" = 0 ] && ! grep -q '^[^#]' <<< "$out" && ok "--help prints the header only" || bad "--help (rc=$rc): $(grep -m1 '^[^#]' <<< "$out")"
grep -rqF -f "$PRIV" "$DISP"/demo*/host-android "$DISP"/prodkey-* 2>/dev/null && bad "the private key is in a scaffolded module" \
  || ok "the private key is in no scaffolded module"

echo
echo "production-host scaffold: $pass passed, $fail failed   ($DISP)"
[ "$fail" -eq 0 ]
