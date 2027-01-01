#!/usr/bin/env bash
#
# keliver-new-ios-host-selftest — the iOS production-host scaffolder refuses bad
# input without writing anything, and writes a complete host-ios/ otherwise.
#
#   scripts/keliver-new-ios-host-selftest.sh <disposable-parent> [--build]
#
# --build also builds the scaffolded app for the iOS simulator with xcodebuild
# (macOS with Xcode only), Keliver from Maven Central, in a disposable Gradle
# home, user.home and KONAN_DATA_DIR; and shows the build-time checks: a
# malformed key fails the build, and a release refuses http://. To reuse warm
# caches, set KELIVER_SELFTEST_GRADLE_HOME and KELIVER_SELFTEST_KONAN_DATA_DIR
# (disposable directories you created; never ~/.gradle or ~/.konan).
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
# KELIVER_IOS_HOST_SCAFFOLD runs a PACKAGED copy instead (bin/ of an
# unpacked tools bundle), which finds its templates at bin/../templates.
SCAFFOLD="${KELIVER_IOS_HOST_SCAFFOLD:-$ROOT/scripts/keliver-new-ios-host.sh}"
. "$ROOT/scripts/keliver-test-isolation-guard.sh"
DISP="$(keliver_make_run_dir "${1:?usage: $0 <disposable-parent> [--build]}" ios-host)" || exit $?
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
# The Gradle the template's Kotlin runs on, not this repo's (templates/app-wrapper).
bash "$ROOT/scripts/keliver-app-wrapper.sh" "$APP"
STORE="$DISP/store"; mkdir -p "$STORE/keys" "$DISP/home"
KEY="$STORE/keys/ed25519.pub"; printf '%s\n' "$(printf 'ab%.0s' $(seq 1 32))" > "$KEY"
PRIV="$STORE/keys/ed25519.priv"; ( umask 077; printf '%s' "$(printf 'cd%.0s' $(seq 1 32))" > "$PRIV" )
BADKEY="$DISP/bad.pub"; printf 'not-a-key\n' > "$BADKEY"
RENAMED="$DISP/looks-public.key"; cp "$PRIV" "$RENAMED"
LINKED="$DISP/looks.pub"; ln -s "$PRIV" "$LINKED"
OTHER="$DISP/other.pub"; printf '%s\n' "$(printf 'ef%.0s' $(seq 1 32))" > "$OTHER"
SERVER=http://localhost:8077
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
refuses "a non-URL bundle server"          "must be an http"          --bundle-server "localhost:8077" --public-key-file "$KEY"
refuses "a bundle server with a quote"     "must be an http"          --bundle-server "http://x\"y" --public-key-file "$KEY"
refuses "a malformed channel (W4.4)"       "channel must be"          --bundle-server "$SERVER" --channel "Beta" --public-key-file "$KEY"
refuses "a non-URL API base"               "api-base-url must be"     --bundle-server "$SERVER" --api-base-url "ftp://x" --public-key-file "$KEY"
refuses "a malformed bundle id"            "bundle-id must"           --bundle-server "$SERVER" --bundle-id "demo" --public-key-file "$KEY"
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
refuses "a placeholder in a URL (the grammar refuses '@')" "must be an http" --bundle-server "http://h:8077/@@NAME@@" --public-key-file "$KEY"
refuses "a '\$' in a URL (a Kotlin template)" "must be an http" --bundle-server "$SERVER" --api-base-url 'https://api.example.com/$v1' --public-key-file "$KEY"
refuses "a URL with user@"                 "no user@"                 --bundle-server "http://a@localhost:8077" --public-key-file "$KEY"
refuses "an API base with a query"         "without a query"          --bundle-server "$SERVER" --api-base-url "https://api.example.com/v1?k=1" --public-key-file "$KEY"
refuses "a host with '&'"                  "must be an http"          --bundle-server "http://a&b:8077" --public-key-file "$KEY"
KELIVER_HOST_KOTLIN_VERSION="1'x" refuses "a hostile version override" "not a version" --bundle-server "$SERVER" --public-key-file "$KEY"
refuses "a missing key file"               "no such file"             --bundle-server "$SERVER" --public-key-file "$DISP/nope.pub"
export KOTLIN_VERSION=1.9.0
refuses "an unknown option"                "unknown option"           --bundle-server "$SERVER" --frobnicate
mv "$APP/gradlew" "$APP/gw"
refuses "an app without ./gradlew"         "no executable ./gradlew"  --bundle-server "$SERVER" --public-key-file "$KEY"
mv "$APP/gw" "$APP/gradlew"
mv "$APP/keliver.portal.json" "$APP/k.json"
refuses "outside an app root"              "no keliver.portal.json"   --bundle-server "$SERVER" --public-key-file "$KEY"
mv "$APP/k.json" "$APP/keliver.portal.json"
# L3 (review of #299): a keliver.portal.json that cannot be read or parsed, or names no Keliver version, is
# refused instead of read as 0.4.1; M1: a version past the newest known line is refused.
cp "$APP/keliver.portal.json" "$DISP/portal.json.good"
printf '{ "screensDir": \n' > "$APP/keliver.portal.json"
refuses "a keliver.portal.json that does not parse (L3)" "keliver.portal.json cannot be read or parsed" --bundle-server "$SERVER" --public-key-file "$KEY"
printf '{ "screensDir": "src/jsMain/kotlin/screens", "appRuntime": { "widgetVersion": 1 } }\n' > "$APP/keliver.portal.json"
refuses "a keliver.portal.json without appRuntime.keliverVersion (L3)" "names no appRuntime.keliverVersion" --bundle-server "$SERVER" --public-key-file "$KEY"
cp "$DISP/portal.json.good" "$APP/keliver.portal.json"
KELIVER_HOST_KELIVER_VERSION=0.6.0 refuses "Keliver 0.6.0, past the newest known line (M1)" "knows Keliver lines up to 0.5; Keliver 0.6.0 needs a newer tools bundle" --bundle-server "$SERVER" --public-key-file "$KEY"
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
printf '%s' "$out" | grepq -q "^  Keliver          0.4.1 (the 0.4 line: app.cash.zipline 1.22.0, Kotlin 2.2.0, Compose 1.8.2)$" \
  && ok "L3: the summary names the app's Keliver version and its line" || bad "L3: no Keliver line in the summary: $(printf '%s' "$out" | head -3 | tr '\n' ' ')"
H="$APP/host-ios"
K="$H/src/iosMain/kotlin/com/example/demo/host"
missing=0
for f in settings.gradle build.gradle gradle.properties .gitignore src/nativeInterop/cinterop/sqlite3.def \
         iosApp/iOSApp.swift iosApp/ContentView.swift iosApp/Info.plist iosApp/Info-Debug.plist iosApp.xcodeproj/project.pbxproj \
         Configuration/Config.xcconfig; do
  [ -f "$H/$f" ] || { bad "missing $f"; missing=1; }
done
for f in HostConfig.kt MainViewController.kt ProductionTrust.kt GuestContract.kt Origins.kt IosHttp.kt IosSqlHost.kt BundleIndex.kt BundleEvents.kt Bridges.kt HostPrefetch.kt UiStart.kt ReleaseIdentity.kt KeliverLine.kt; do
  [ -f "$K/$f" ] || { bad "missing $K/$f"; missing=1; }
done
[ "$missing" = 0 ] && ok "every expected file is there"
m="$(stat -c %a "$H" 2>/dev/null || stat -f %Lp "$H")"; [ "$m" = 755 ] && ok "host-ios/ is 755" || bad "host-ios/ is $m"
grep -q "id 'org.jetbrains.kotlin.multiplatform' version '2.2.0'" "$H/build.gradle" && ! grep -q "version '1.9.0'" "$H/build.gradle" \
  && ok "an unprefixed KOTLIN_VERSION in the environment does not change the build" || bad "KOTLIN_VERSION leaked into the build"
unset KOTLIN_VERSION
grep -rl '@@' "$H" >/dev/null 2>&1 && bad "an unsubstituted @@placeholder@@ remains" || ok "no placeholder left"
grep -q "PORTAL_PUBLIC_KEY_HEX: String = \"$(tr -d '[:space:]' < "$KEY")\"" "$K/HostConfig.kt" \
  && ok "HostConfig.kt embeds exactly the store's public key" || bad "the embedded key differs"
# The development store's key for DEBUG binaries: empty by default, read by one line, behind
# Platform.isDebugBinary. (--build below searches a release framework for it.)
grep -qx 'internal const val PORTAL_DEBUG_PUBLIC_KEY_HEX: String = ""' "$K/HostConfig.kt" \
  && [ "$(grep -rhF 'PORTAL_DEBUG_PUBLIC_KEY_HEX' "$K/MainViewController.kt" | grep -vE '^ *//|log\(')" = '  val debugKey = if (kotlin.native.Platform.isDebugBinary) PORTAL_DEBUG_PUBLIC_KEY_HEX else ""' ] \
  && [ "$(grep -rlF 'PORTAL_DEBUG_PUBLIC_KEY_HEX' "$H/src" | wc -l | tr -d ' ')" = 2 ] \
  && grep -q "configValue('PORTAL_DEBUG_PUBLIC_KEY_HEX')" "$H/build.gradle" \
  && ok "debug key: PORTAL_DEBUG_PUBLIC_KEY_HEX is empty as scaffolded, checked by the build, and read only by a debug binary" \
  || bad "debug key: PORTAL_DEBUG_PUBLIC_KEY_HEX is missing, unchecked, or read outside the debug binary's line"
grep -q "BUNDLE_SERVER: String = \"$SERVER\"" "$K/HostConfig.kt" && grep -q 'API_BASE_URL: String = "https://api.example.com/v1"' "$K/HostConfig.kt" \
  && ok "the servers are recorded in HostConfig.kt" || bad "HostConfig.kt servers"
grep -q '^package com.example.demo.host$' "$K/MainViewController.kt" && grep -q '^PRODUCT_BUNDLE_IDENTIFIER=com.example.demo.host$' "$H/Configuration/Config.xcconfig" \
  && ok "package and bundle id default to <app package>.host" || bad "package/bundle id"
pn="$(sed -n 's/^PRODUCT_NAME=//p' "$H/Configuration/Config.xcconfig")"
[ -n "$pn" ] && [ "$(printf '%s' "$pn" | tr '[:upper:]' '[:lower:]')" != keliverhost ] && grep -q "baseName = 'KeliverHost'" "$H/build.gradle" \
  && ok "the app's PRODUCT_NAME ($pn) differs from the framework's module, KeliverHost" || bad "PRODUCT_NAME '$pn'"
python3 - "$H/iosApp/Info.plist" <<'PY' && ok "Info.plist is a valid plist; its only ATS exception is http:// to localhost (development; a release refuses it)" || bad "Info.plist ATS"
import plistlib, sys
p = plistlib.load(open(sys.argv[1], 'rb'))
ats = p['NSAppTransportSecurity']
assert sorted(ats) == ['NSExceptionDomains'], ats
assert list(ats['NSExceptionDomains']) == ['localhost'], ats
assert ats['NSExceptionDomains']['localhost'] == {'NSExceptionAllowsInsecureHTTPLoads': True}, ats
PY
# W3: the lookup reads bundles/index.json, holds the manifest to its sha256,
# and falls back to the relay's bundles/latest only on a 404.
grep -q '/bundles/index.json"' "$K/MainViewController.kt" && grep -q 'status == 404' "$K/MainViewController.kt" \
  && grep -q 'ManifestPinningHttpClient(NSURLSessionZiplineHttpClient(), manifestUrl, manifestSha256, floor, crash, hostEngine, audience = hostAudience, indexSequence = indexSequence)' "$K/MainViewController.kt" \
  && ok "the lookup reads bundles/index.json, pins the manifest's sha256 with its sequence, and falls back only on a 404" \
  || bad "the host does not look up through bundles/index.json"
# What the bundle server may send: every Zipline download is counted as it arrives (bytes after gzip), and the shared
# pinning client holds each to its time and a manifest to less.
grep -q 'task.delegate = BoundedFetch(maxBytes, tooLarge(url, maxBytes), arriving, loadTooLarge(url)) { continuation.resumeWith(it) }' "$K/IosHttp.kt" \
  && grep -q '  private val maxBytes: Long = MAX_DOWNLOAD_BYTES,' "$K/IosHttp.kt" \
  && grep -q '    if (arriving?.add(didReceiveData.length.toLong()) == false) {' "$K/IosHttp.kt" \
  && grep -q 'withTimeoutOrNull(budget) { counted(url, requestHeaders) }' "$K/BundleIndex.kt" \
  && grep -q '^internal const val MAX_DOWNLOAD_BYTES = 8L shl 20$' "$K/BundleIndex.kt" && grep -q '^internal const val MAX_LOAD_BYTES = 16L shl 20$' "$K/BundleIndex.kt" \
  && grep -q '^  if (fallback != null) pinning.limitLoad()$' "$K/MainViewController.kt" && grep -q '^      pinning.pinFallback(fallback)$' "$K/MainViewController.kt" &&grep -q '^          pinning.loadDone()$' "$K/MainViewController.kt" \
  && grep -q 'if (body.size > MAX_MANIFEST_BYTES)' "$K/BundleIndex.kt" \
  && [ -f "$H/src/iosTest/kotlin/com/example/demo/host/BundleDownloadTest.kt" ] \
  && ok "a bundle's downloads are bounded in decoded bytes and in time; their tests are scaffolded" \
  || bad "a bundle's downloads are not bounded"
# What it sent is parsed in one place only, after its depth was checked: the 0.4 line's parser recurses per level.
grep -A1 '^  jsonDepthProblem(json)?.let { throw IOException(it) }$' "$K/BundleIndex.kt" | grepq -q '^  return Json.parseToJsonElement(json)$' \
  && [ "$(cat "$K"/*.kt | grep -c 'parseToJsonElement')" = 1 ] && grep -q 'val path = parseServed(body.utf8())' "$K/MainViewController.kt" \
  && ok "an index or manifest nested too deep is refused before it is parsed" || bad "the bundle server's JSON is parsed at any depth"
# Which signed bundles this build is for: its lowest sequence and channel (HostConfig.kt) and the signed keliver.channel
# and keliver.requires, on the network, a cache start and the kept copy; a refused one is unloadable.
grep -q '^internal const val MIN_SEQUENCE: Long = 0L$' "$K/HostConfig.kt" && grep -q 'const val MIN_SEQUENCE: Long = ' "$H/build.gradle" \
  && grep -q '  get() = BundleAudience(CHANNEL, if (debugBinary) 0 else MIN_SEQUENCE)' "$K/MainViewController.kt" \
  && [ "$(grep -c 'audienceProblem(manifestMetadata(' "$K/BundleIndex.kt")" = 3 ] && grep -q '  ?: audienceProblem(metadata, audience)' "$K/BundleIndex.kt" \
  && grep -q '"channel refused:" in reason || "requires refused:" in reason' "$K/MainViewController.kt" \
  && ok "the build's lowest sequence, the signed channel and the signed requirements are held to on every path" \
  || bad "the build's lowest sequence, the signed channel or the signed requirements are not wired"
grep -q 'MIN_SEQUENCE is 0 (HostConfig.kt)' "$H/build.gradle" && grep -q 'linkRelease.\*Ios.\*/) t.dependsOn(checkReleaseUrls, sayMinSequence)$' "$H/build.gradle" \
  && [ "$(grep -c '^ *echo "  before each store release: MIN_SEQUENCE in HostConfig.kt = ' "$SCAFFOLD")" = 2 ] \
  && ok "each release framework says its lowest sequence and warns at 0; the next steps name MIN_SEQUENCE" \
  || bad "a lowest sequence of 0 is silent"
# The guest's database is out of the app's backups, with one switch.
grep -q '^internal const val BACKUP_GUEST_DATABASE: Boolean = false$' "$K/HostConfig.kt" && grep -q 'const val BACKUP_GUEST_DATABASE: Boolean = ' "$H/build.gradle" \
  && grep -q '  private val backUp: Boolean = BACKUP_GUEST_DATABASE,' "$K/IosSqlHost.kt" && grep -q 'forKey = NSURLIsExcludedFromBackupKey' "$K/IosSqlHost.kt" \
  && [ -f "$H/src/iosTest/kotlin/com/example/demo/host/IosSqlHostTest.kt" ] \
  && ok "the guest's database is kept out of backups unless BACKUP_GUEST_DATABASE says otherwise; its tests are scaffolded" \
  || bad "the guest's database is not kept out of backups"
# The guest's SQL stays in that database: checked before a statement runs, and a batch before its transaction; SQLite's own limit beside it.
SQLK="$H/src/commonMain/kotlin/com/example/demo/host/GuestSql.kt"
grep -A3 '^  override suspend fun execute(' "$K/IosSqlHost.kt" | grepq -q '^      checkGuestSql(sql)$' \
  && grep -A3 '^  override suspend fun executeBatch(' "$K/IosSqlHost.kt" | grepq -q '^      statements.forEach { checkGuestSql(it.sql) }' \
  && grep -q 'sqlite3_limit(out.value, SQLITE_LIMIT_ATTACHED, 0)$' "$K/IosSqlHost.kt" \
  && cmp -s "$SQLK" <(sed 's/@@PACKAGE@@/com.example.demo.host/' "$ROOT/scripts/templates/production-host/src/main/kotlin/GuestSql.kt") \
  && [ -f "$H/src/jvmTest/kotlin/com/example/demo/host/GuestSqlTest.kt" ] \
  && ok "the guest's SQL is held to its own database, alone and in a batch, by the Android host's check; its tests are scaffolded" \
  || bad "the guest's SQL is not held to its own database"
# A release log names a guest's exception, never its text; a refused bundle's category; and no URL or server's answer.
grep -q '^private fun log(message: String) = consoleLine("$TAG: ${urlsForLog(message, debugBinary)}")$' "$K/MainViewController.kt" \
  && grep -q 'log("codeLoadFailed: ${loadFailureForLog(exception, debugBinary)}")' "$K/MainViewController.kt" \
  && grep -q 'log("cached bundle refused: ${refusalForLog(problem, debugBinary)}")' "$K/MainViewController.kt" \
  && grep -q 'log("uncaughtException: ${guestFailureForLog(exception, debugBinary)}")' "$K/MainViewController.kt" \
  && ! grep -qE 'log\(.*exception\.message|did not load \(\$reason\)|threw: \$\{it\.message\}' "$K/MainViewController.kt" \
  && ok "a release build's log names an exception's class and a reason word only" || bad "a release build's log can carry an exception's text"
# W2: one host per process (Keliver), started once; every view controller only observes it.
grep -q '^public object Keliver {' "$K/MainViewController.kt" && grep -q 'if (started) return' "$K/MainViewController.kt" \
  && grep -q 'public fun MainViewController(): UIViewController = Keliver.viewController()' "$K/MainViewController.kt" \
  && grep -q 'mutableState.collectAsState()' "$K/MainViewController.kt" \
  && ok "W2: Keliver is the one host (started once); MainViewController() only shows it" || bad "W2: the iOS host is not one per process"
# W4.2: the rollback floor is read per key, guards the network load and the cache
# start, and rises only from a verified successful load. W8: across the trusted
# keys (the highest), and written under each.
grep -q 'integerForKey(floorKey(it))' "$K/MainViewController.kt" && grep -q 'floorAcross(trust.publicKeysHex.map' "$K/MainViewController.kt" \
  && grep -q 'raiseFloor(trust, sequence)' "$K/MainViewController.kt" && grep -q 'raiseFloor(trust, floor())' "$K/MainViewController.kt" \
  && grep -q 'val floor = { floorOf(trust) }' "$K/MainViewController.kt" && grep -q 'AcceptCachedBundle(floor, crash, Keliver.served, hostEngine, expected = { recordedSequence(trust) })' "$K/MainViewController.kt" \
  && grep -q 'manifestSequence(manifest.metadata)' "$K/MainViewController.kt" && grep -q 'sequence?.let(onSequence)' "$K/MainViewController.kt" \
  && ok "W4.2: the rollback floor guards the network load and the cache start, and rises after a load" \
  || bad "W4.2: the rollback floor is not wired"
# B4: the bridge check runs where the floor's does, and a refused manifest is unloadable.
grep -A16 '^private class AcceptCachedBundle' "$K/MainViewController.kt" | grepq -q 'cachedManifestProblem(manifest.metadata, floor(), crash, bridges, engine, audience = hostAudience, expected = expected())' \
  && grep -q 'manifestBridgeProblem(metadata\[BRIDGES_METADATA_KEY\], bridges)' "$K/BundleIndex.kt" \
  && grep -q '"bridge refused:" in reason' "$K/MainViewController.kt" \
  && grep -q 'manifestBridgeProblem(manifestBridges(json), bridges())' "$K/BundleIndex.kt" \
  && ok "B4: the bridge check guards the network load and the cache start, and a refused manifest is unloadable" \
  || bad "B4: the bridge check is not wired"
# B5: the app's bridges are set on Keliver (checked when set), copied when the host starts and
# gated on from that copy everywhere, bound before the host's own services and checked as bound.
V="$K/MainViewController.kt"
grep -q '  public var bridges: List<KeliverBridgeBinding> = emptyList()' "$V" \
  && grep -A4 '  public var bridges: List<KeliverBridgeBinding>' "$V" | grepq -q 'servedBridgesOf(value.map { it.declared })' \
  && grep -A8 '    if (started) return' "$V" | grepq -q 'served = servedBridgesOf(bridges.map { it.declared })' \
  && [ "$(grep -c 'HostFacts(' "$V")" = "$(grep -cE 'HostFacts\(.*, (Keliver\.)?served[,)]' "$V")" ] \
  && [ "$(grep -c 'ManifestPinningHttpClient(' "$V")" = "$(grep -c 'ManifestPinningHttpClient(.*) { served }' "$V")" ] \
  && [ "$(grep -c 'AcceptCachedBundle(floor' "$V")" = "$(grep -cE 'AcceptCachedBundle\(floor, crash, (Keliver\.)?served, hostEngine, expected = \{ (recordedSequence\(trust\)|back\.sequence) \}\)' "$V")" ] \
  && ! grep -q 'ServedBridges' "$V" "$K/BundleIndex.kt" \
  && grep -q 'val bridges = Keliver.startedBridges' "$V" \
  && grep -A8 'override suspend fun bindServices' "$V" | grepq -q 'bindAppBridges(bridges, bridgeBinds, Keliver::bridgeDebugLog, { load?.isCancelled == true })' \
  && grep -A8 'override suspend fun bindServices' "$V" | grepq -q 'KeliverBridgeScope(zipline, bridgeContext, Keliver::bridgeDebugLog)' \
  && [ "$(grep -A12 'override suspend fun bindServices' "$V" | grep -n 'bindAppBridges' | cut -d: -f1)" -lt "$(grep -A12 'override suspend fun bindServices' "$V" | grep -n 'zipline.bind<HostSqlDriver>' | cut -d: -f1)" ] \
  && grep -A1 'override fun bindService(name: String, service: ZiplineService) {' "$V" | grepq -q 'if (fence.live) bridgeBinds.bound(name)' \
  && grep -q '  val bridgeBinds = BridgeBindRecorder()' "$V" \
  && grep -q 'if (kotlin.native.Platform.isDebugBinary) log("bridge: $message")' "$V" \
  && [ -f "$K/Bridges.kt" ] && grep -q 'internal fun bindAppBridges(' "$K/Bridges.kt" \
  && ok "B5: the app's bridges are checked when set on Keliver, gated on from the start's copy, bound before the host's services and checked as bound" \
  || bad "B5: the app's bridges are not wired"
grep -q 'DEVELOPMENT_TEAM' "$H/iosApp.xcodeproj/project.pbxproj" && bad "the Xcode project names a development team" \
  || ok "the Xcode project names no development team"
# U32: TEAM_ID (in Config.xcconfig, or the gitignored Config.local.xcconfig)
# becomes DEVELOPMENT_TEAM for a device build.
grep -qx 'DEVELOPMENT_TEAM=$(TEAM_ID)' "$H/Configuration/Config.xcconfig" \
  && [ "$(tail -1 "$H/Configuration/Config.xcconfig")" = '#include? "Config.local.xcconfig"' ] \
  && grep -qx '/Configuration/Config.local.xcconfig' "$H/.gitignore" \
  && ok "U32: TEAM_ID sets DEVELOPMENT_TEAM; Config.local.xcconfig (gitignored) is included last" \
  || bad "U32: Config.xcconfig does not wire TEAM_ID to DEVELOPMENT_TEAM or include Config.local.xcconfig"
[ "$(grep -c 'OTHER_LDFLAGS = "-lsqlite3 -Wl,-stack_size,0x800000";' "$H/iosApp.xcodeproj/project.pbxproj")" = 3 ] \
  && [ "$(grep -c 'ENABLE_DEBUG_DYLIB = NO;' "$H/iosApp.xcodeproj/project.pbxproj")" = 3 ] \
  && ok "every configuration of the app asks for an 8 MB main stack (an iPhone gives about 1 MB), and links its code into the executable, where the linker takes it" || bad "a configuration of the Xcode project lacks -Wl,-stack_size or ENABLE_DEBUG_DYLIB = NO"
grep -q 'gradlew -p host-ios --console=plain embedAndSignAppleFrameworkForXcode' "$H/iosApp.xcodeproj/project.pbxproj" \
  && ok "the Xcode build phase builds the framework with the app's ./gradlew -p host-ios" || bad "the build phase"
grep -v '^[[:space:]]*//' "$H/settings.gradle" "$H/build.gradle" | grepq -q "mavenLocal\|includeBuild\|project(\|maven {" && bad "the host build reaches beyond Maven Central/Google" \
  || ok "the host build uses only Maven Central, Google and the plugin portal"
grep -q "NO_SIGNATURE_CHECKS\|DevelopmentUnsigned\|10\.0\.2\.2\|http-replay\|HostApi" "$K"/*.kt \
  && bad "the host sources carry a development path, an emulator address or the replay fixture" \
  || ok "no development path, emulator address or replay fixture in the sources"
# W4.4: the host takes one channel besides stable, stable by default.
grep -q 'CHANNEL: String = "stable"' "$K/HostConfig.kt" && grep -q "configValue('CHANNEL')" "$H/build.gradle" \
  && grep -q 'pickFromIndex(body.utf8(), capabilities, channel = CHANNEL' "$K/MainViewController.kt" \
  && ok "W4.4: the channel defaults to stable and selects the index entries" || bad "W4.4: the channel is not wired"
# Updates: UPDATES empty by default (live in a DEBUG binary, next-launch in a
# release one; live is on-resume in a release one); a DEBUG binary also checks on
# a Darwin notification, and while live listens to /bundles/events with a screen shown.
# Host kit K2: a public state with Android's shape, onUnavailable per screen, the release text policy.
grep -q 'public sealed interface KeliverHostState' "$K/MainViewController.kt" \
  && grep -q 'public data class Unavailable(' "$K/MainViewController.kt" && grep -q 'val attempt: Int,' "$K/MainViewController.kt" \
  && grep -q 'public var onStateChange: ((KeliverHostState) -> Unit)? = null' "$K/MainViewController.kt" \
  && grep -q 'public val currentState: KeliverHostState get() = mutableState.value' "$K/MainViewController.kt" \
  && grep -q 'public fun viewController(safeArea: Boolean, onUnavailable: ((KeliverHostState.Unavailable) -> Unit)?): UIViewController' "$K/MainViewController.kt" \
  && grep -q 'if (mutableState.value == s) runCatching { onUnavailable?.invoke(s) }' "$K/MainViewController.kt" \
  && grep -q 'public val showsDeveloperText: Boolean get() = kotlin.native.Platform.isDebugBinary' "$K/MainViewController.kt" \
  && grep -q 'else MessageScreen("Not available", "This screen can' "$K/MainViewController.kt" \
  && ! grep -q 'HostState.Message(.*) -> MessageScreen' "$K/MainViewController.kt" \
  && ok "host kit K2: KeliverHostState is public (Loading, Unavailable, Running), onUnavailable per screen, host text only in DEBUG" \
  || bad "host kit K2: the public state, onUnavailable or the release text policy is not wired"
# Host kit K2: RequestPolicy (pure Kotlin in commonMain, checked by NSURLSessionHostHttp before
# sending; its tests run on the JVM target).
KC="$H/src/commonMain/kotlin/com/example/demo/host"
grep -q 'public class RequestPolicy(' "$KC/RequestPolicy.kt" && [ -f "$H/src/jvmTest/kotlin/com/example/demo/host/RequestPolicyTest.kt" ] \
  && [ -f "$KC/PathPattern.kt" ] && [ -f "$H/src/jvmTest/kotlin/com/example/demo/host/PathPatternTest.kt" ] \
  && grep -q '    baseRefusal?.let { refused(it) }' "$K/IosHttp.kt" \
  && grep -q '    policy?.refusal(method, request.path)?.let { why ->' "$K/IosHttp.kt" \
  && grep -q '"x-http-method-override", "x-http-method", "x-method-override",' "$K/IosHttp.kt" \
  && grep -q '"x-original-url", "x-rewrite-url", "x-forwarded-host", "x-forwarded-prefix", "x-forwarded-proto",' "$K/IosHttp.kt" \
  && grep -q '    { base, policy, headers, prefetched -> NSURLSessionHostHttp(base, policy, headers, prefetched = prefetched) },' "$K/IosHttp.kt" \
  && grep -q '    processHttp.firstStart(API_BASE_URL.takeIf { it.isNotBlank() }, requestPolicy, requestHeaders, prefetch)' "$K/MainViewController.kt" \
  && grep -q "implementation 'org.jetbrains.kotlin:kotlin-test'" "$H/build.gradle" \
  && ok "host kit K2: HostHttp checks the app's RequestPolicy before sending; its JVM tests are scaffolded" \
  || bad "host kit K2: RequestPolicy is not wired into NSURLSessionHostHttp, or its tests are missing"
# B2: the app's credentials through Keliver.requestHeaders, only with a policy; the guest's own
# credentials and a response's Set-Cookie dropped; its simulator tests scaffolded (src/iosTest).
grep -q 'public var requestHeaders: KeliverRequestHeaders? = null' "$K/MainViewController.kt" \
  && grep -q 'public typealias KeliverRequestHeaders = (method: String, path: String, done: (Map<String, String>?) -> Unit) -> Unit' "$K/IosHttp.kt" \
  && grep -q '"Keliver.requestHeaders needs a requestPolicy' "$K/IosHttp.kt" \
  && grep -q 'val CREDENTIAL_HEADERS = setOf("authorization", "proxy-authorization", "cookie")' "$K/IosHttp.kt" \
  && grep -q 'val RESPONSE_CREDENTIAL_HEADERS = setOf("set-cookie", "set-cookie2")' "$K/IosHttp.kt" \
  && grep -q 'HTTPShouldSetCookies = false' "$K/IosHttp.kt" \
  && [ -f "$H/src/iosTest/kotlin/com/example/demo/host/AppHeadersHostHttpTest.kt" ] \
  && grep -q '^package com.example.demo.host$' "$H/src/iosTest/kotlin/com/example/demo/host/AppHeadersHostHttpTest.kt" \
  && grep -q "t.binaries.withType(org.jetbrains.kotlin.gradle.plugin.mpp.TestExecutable).configureEach { b -> b.linkerOpts.add('-lsqlite3') }" "$H/build.gradle" \
  && grep -q 'val ECHOING_METHODS = setOf("TRACE", "TRACK", "CONNECT")' "$K/IosHttp.kt" \
  && ok "B2: Keliver.requestHeaders adds the app's credentials (needs a requestPolicy; the guest's own dropped, no Set-Cookie back); its simulator tests are scaffolded" \
  || bad "B2: requestHeaders is not wired into NSURLSessionHostHttp, or its simulator tests are missing"
# NF4: the app's declared first requests (Keliver.prefetch), as on Android: the rules are the Android
# host's HostPrefetch.kt byte for byte; sent through the guests' one HostHttp (made at the host's
# FIRST start, kept by a retried one: ProcessHostHttp) once startHost() passed the key and bundle
# server checks (Android: run()) and the process starts toward a screen (UiStart.kt: not in a
# background launch); dropped by any non-GET and by Keliver.discardPrefetched(); simulator tests,
# and the race test shared with the Android host.
PHT=""
for d in "$ROOT/scripts/templates/production-host" "$(dirname "$SCAFFOLD")/../templates/production-host"; do
  [ -f "$d/src/main/kotlin/HostPrefetch.kt" ] && { PHT="$d"; break; }
done
[ -n "$PHT" ] && sed 's/@@PACKAGE@@/com.example.demo.host/' "$PHT/src/main/kotlin/HostPrefetch.kt" | cmp -s - "$K/HostPrefetch.kt" \
  && sed 's/@@PACKAGE@@/com.example.demo.host/' "$PHT/src/test/kotlin/HostPrefetchRaceTest.kt" | cmp -s - "$H/src/iosTest/kotlin/com/example/demo/host/HostPrefetchRaceTest.kt" \
  && grep -q '  public var prefetch: List<KeliverPrefetch> = emptyList()' "$V" \
  && grep -q '  public fun discardPrefetched() {' "$V" \
  && grep -q '      if (processHttp.started) log("requestHeaders set after the host first started: it applies from the next process start")' "$V" \
  && grep -q '      if (processHttp.started) log("prefetch set after the host first started: it applies from the next process start")' "$V" \
  && grep -q '  val http = apiBase?.let { Keliver.hostHttp } // one for the process, made at the first start (NF4)' "$V" \
  && grep -A5 'KeliverTiming.start() // Debug and Benchmark builds only (M0); nothing elsewhere' "$V" | grepq -q '    processHttp.firstStart(' \
  && grep -B4 '  Keliver.hostChecksPassed()' "$V" | grepq -q 'is not an http(s) URL.")' \
  && grep -q '    if (started) return' "$K/IosHttp.kt" && grep -q '    if (made != null) uiStart.whenStarted { made.uiStarting() }' "$K/IosHttp.kt" \
  && grep -q '    http?.startPrefetch(scope)' "$K/IosHttp.kt" \
  && grep -q '    uiStart.screenShown() // NF4' "$V" \
  && grep -q '  private val inForeground: () -> Boolean = ::sceneInForeground,' "$K/UiStart.kt" \
  && grep -A5 '^internal fun sceneInForeground(): Boolean {$' "$K/UiStart.kt" | grepq -q '^  if (app !is UIApplication) return false$' \
  && grep -q '      UISceneWillEnterForegroundNotification,' "$K/UiStart.kt" \
  && grep -q 'prefetched.discard("a ${request.method.uppercase()} went through HostHttp")' "$K/IosHttp.kt" \
  && grep -q '      prefetched.responseFor(request, kept)?.let { return it }' "$K/IosHttp.kt" \
  && grep -q '    prefetched?.arm(scope) { request -> exchange(request, prefetchable = false) }' "$K/IosHttp.kt" \
  && [ -f "$H/src/iosTest/kotlin/com/example/demo/host/HostPrefetchTest.kt" ] \
  && [ -f "$H/src/iosTest/kotlin/com/example/demo/host/ProcessHostHttpTest.kt" ] \
  && grep -q 'Keliver.shared.prefetch = \[KeliverPrefetch(path: "/items", query: \["page": "1"\])\]' "$H/iosApp/iOSApp.swift" \
  && ok "NF4: Keliver.prefetch (the Android host's HostPrefetch.kt) goes out through the one HostHttp (fixed at the first start) once the host passed its checks and at a start toward a screen, is dropped by a non-GET or discardPrefetched(); its simulator tests and the shared race test are scaffolded" \
  || bad "NF4: the iOS first request's prefetch is not wired, or HostPrefetch.kt (or HostPrefetchRaceTest.kt) differs from the Android host's"
# NF4, early start: the App starts the host in its init() (as HostApp.kt does on Android), and a
# background launch holds the start until the UI start (UiStart.kt: StartGate).
grep -A1 '^    init() {$' "$H/iosApp/iOSApp.swift" | grepq -q '^        Keliver.shared.start()$' \
  && grep -q '^internal class StartGate(' "$K/UiStart.kt" \
  && grep -A6 '^  public fun start() {$' "$V" | grepq -q '^    startGate.run(::startNow)$' \
  && grep -A3 '^  private fun startNow() {$' "$V" | grepq -q '^    started = true$' \
  && [ -f "$H/src/iosTest/kotlin/com/example/demo/host/StartGateTest.kt" ] \
  && ok "NF4: iOSApp.swift starts the host in init(); in a background launch start() waits for a scene's foreground or a Keliver screen made in it (StartGate), with its simulator tests" \
  || bad "NF4: iOSApp.swift does not start the host in init(), or start() is not held in a background launch"
# Host kit K2: routes and close (the same route text as Android; a guest from before it still opens).
grep -q 'public class KeliverRoute(path: String, query: Map<String, String> = emptyMap())' "$KC/KeliverRoute.kt" \
  && [ -f "$H/src/jvmTest/kotlin/com/example/demo/host/KeliverRouteTest.kt" ] \
  && grep -q '^    if (debugBinary) KeliverRoute.onDropped = { log(it) }$' "$K/MainViewController.kt" \
  && grep -q 'fun launchRoute(route: String, screen: KeliverScreenHost): ZiplineTreehouseUi' "$K/GuestContract.kt" \
  && grep -q 'catch (e: app.cash.zipline.ZiplineApiMismatchException)' "$K/MainViewController.kt" \
  && grep -q 'override fun get(app: PortalPresenter) = KeliverTiming.firstFrame(launch(app, treehouseApp, route) { closer.ask() })' "$K/MainViewController.kt" \
  && grep -q 'DisposableEffect(closer) { onDispose { closer.gone() } }' "$K/MainViewController.kt" \
  && [ -f "$H/src/jvmTest/kotlin/com/example/demo/host/ScreenCloseTest.kt" ] \
  && grep -q 'nav.popToViewController(stack\[i - 1\] as UIViewController, animated = true)' "$K/MainViewController.kt" \
  && grep -q 'runCatching(close).onFailure' "$K/MainViewController.kt" && grep -q 'noRouteCode = code' "$K/MainViewController.kt" \
  && grep -q '^import dev.keliver.hostkit.KeliverScreenHost$' "$K/GuestContract.kt" \
  && grep -q '^  apiTracking = false$' "$H/build.gradle" \
  && ok "host kit K2: routes (allowed query keys only, older guests still open) and close (pop or dismiss by default)" \
  || bad "host kit K2: routes and close are not wired"
# Host kit K2, screen-failed (as Android's K1): code that throws while a screen shows it is
# reported, and that screen shows the unavailable screen and calls its onUnavailable.
grep -q 'dynamicContentWidgetFactory = failureWidgets,' "$K/MainViewController.kt" \
  && grep -q 'if (failed == null) failed = Keliver.screenFailed(uncaughtException)' "$K/MainViewController.kt" \
  && grep -q 'report("screen-failed", running?.sequence' "$K/MainViewController.kt" \
  && grep -q 'crashed.value = null // new code: no longer the code that threw' "$K/MainViewController.kt" \
  && grep -q 'val failed by Keliver.crashed.collectAsState()' "$K/MainViewController.kt" \
  && grep -q 'outcome == "screen-failed" -> "exception"' "$K/BundleIndex.kt" \
  && ok "host kit K2: a screen whose code throws reports screen-failed, calls onUnavailable and shows the unavailable screen" \
  || bad "host kit K2: screen-failed is not wired"
# One KeliverRoute and one KeliverScreenHost for both hosts and the guest: the same text for the
# same link, and a launchRoute signature Zipline matches (parameter types' packages included).
PH=""
for d in "$ROOT/scripts/templates/production-host" "$(dirname "$SCAFFOLD")/../templates/production-host"; do
  [ -f "$d/src/main/kotlin/KeliverRoute.kt" ] && { PH="$d"; break; }
done
DT="$(dirname "$SCAFFOLD")/keliver-new-device-target.sh"
if [ -n "$PH" ] && [ -f "$DT" ]; then
  sed 's/@@PACKAGE@@/com.example.demo.host/' "$PH/src/main/kotlin/KeliverRoute.kt" | cmp -s - "$KC/KeliverRoute.kt" \
    && sed 's/@@PACKAGE@@/com.example.demo.host/' "$PH/src/test/kotlin/KeliverRouteTest.kt" | cmp -s - "$H/src/jvmTest/kotlin/com/example/demo/host/KeliverRouteTest.kt" \
    && cmp -s "$PH/src/main/kotlin/KeliverScreenHost.kt" "$K/KeliverScreenHost.kt" \
    && sed -n "/<<'HOSTKIT'$/,/^HOSTKIT$/p" "$DT" | sed '1d;$d' | cmp -s - "$K/KeliverScreenHost.kt" \
    && ok "host kit: KeliverRoute (and its test) and KeliverScreenHost are the Android host's and the guest's, byte for byte" \
    || bad "host kit: KeliverRoute, its test or KeliverScreenHost differs from the Android host's or the guest's"
  # NF5 H0: the line's files (KeliverLine.kt; HostFeatures.kt, pure Kotlin, in commonMain), the
  # host features' test and ReleaseIdentity.kt are the Android host's, byte for byte (this app is
  # on 0.4: that line's copies, no host features, no back gate); the swap's hidden app with
  # backEnabled = false; the last good record with the release's sequence and module digest,
  # written through with synchronize().
  sed 's/@@PACKAGE@@/com.example.demo.host/' "$PH/src/line-0.4/kotlin/HostFeatures.kt" | cmp -s - "$KC/HostFeatures.kt" \
    && grep -q '^  val implemented: Set<String> = emptySet()$' "$KC/HostFeatures.kt" \
    && sed 's/@@PACKAGE@@/com.example.demo.host/' "$PH/src/test/kotlin/HostFeaturesTest.kt" | cmp -s - "$H/src/jvmTest/kotlin/com/example/demo/host/HostFeaturesTest.kt" \
    && sed 's/@@PACKAGE@@/com.example.demo.host/' "$PH/src/main/kotlin/ReleaseIdentity.kt" | cmp -s - "$K/ReleaseIdentity.kt" \
    && sed 's/@@PACKAGE@@/com.example.demo.host/' "$PH/src/line-0.4/kotlin/KeliverLine.kt" | cmp -s - "$K/KeliverLine.kt" \
    && grep -q '  val spec = object : KeliverSpec<PortalPresenter>() {' "$V" && ! grep -q 'TreehouseApp.Spec<' "$V" \
    && grep -q '        backEnabled = !hidden,' "$V" && ! grep -q 'composeui.TreehouseContent' "$V" \
    && grep -q '      manifestUrl?.let { onLoaded(it, release) }' "$V" \
    && grep -q 'val written = lastGoodRecords(trust).write(LastGoodRecord(url, sha256, hostEngine, release.sequence, release.moduleDigest))' "$V" \
    && grep -q "if (!written) log(\"the last good bundle's record was not written" "$V" \
    && grep -q 'return store.write(mapOf(urlKey to null, recordKey to record.encode()) + older) && store.write(mapOf(urlKey to record.manifestUrl))$' "$KC/LastGoodRecord.kt" \
    && [ -f "$H/src/jvmTest/kotlin/com/example/demo/host/LastGoodRecordTest.kt" ] \
    && ok "NF5 H0: the 0.4 line's KeliverLine.kt and HostFeatures.kt (none declared), the host features' test and ReleaseIdentity.kt are the Android host's; the swap's hidden app with backEnabled = false; the last good record with the release's identity, written through" \
    || bad "NF5 H0: host features, ReleaseIdentity.kt, the line's KeliverLine.kt, the hidden app's back or the last good record"
else
  bad "host kit: the Android templates or keliver-new-device-target.sh are not beside $SCAFFOLD"
fi
grep -q 'UPDATES: String = ""' "$K/HostConfig.kt" && grep -q "updates in \['', 'next-launch', 'on-resume', 'live'\]" "$H/build.gradle" \
  && grep -q 'UPDATES.ifEmpty { if (kotlin.native.Platform.isDebugBinary) "live" else "next-launch" }' "$K/MainViewController.kt" \
  && grep -q 'if (mode == "live" && !kotlin.native.Platform.isDebugBinary) "on-resume" else mode' "$K/MainViewController.kt" \
  && grep -q 'if (!kotlin.native.Platform.isDebugBinary || debugCheckRegistered) return' "$K/MainViewController.kt" \
  && grep -q 'val url = "$base/bundles/events"' "$K/MainViewController.kt" && grep -q 'screenShown()' "$K/MainViewController.kt" \
  && grep -q 'text/event-stream' "$K/BundleEvents.kt" \
  && grep -q 'if (updatesMode() != "next-launch") foregroundReturns.watch()' "$K/MainViewController.kt" \
  && grep -q 'private val foregroundReturns = ForegroundReturns { resumed() }' "$K/MainViewController.kt" \
  && grep -q "implementation 'org.jetbrains.androidx.lifecycle:lifecycle-runtime-compose:" "$H/build.gradle" \
  && ok "updates: live in a debug binary (on-resume in a release one), next-launch in a release one; a debug-only check-now notification; resume checks on a return to the foreground, not the launch's own" \
  || bad "updates: the debug default, live updates or the check-now notification is not wired"
# M0: timing marks only when KELIVER_TIMING=YES (Debug, Benchmark); a no-op elsewhere.
grep -q 'interface KeliverTrace' "$H/src/timing/kotlin/com/example/demo/host/KeliverTiming.kt" 2>/dev/null \
  && grep -q 'inline fun mark(name: String) = Unit' "$H/src/notiming/kotlin/com/example/demo/host/KeliverTiming.kt" 2>/dev/null \
  && ! grep -q 'KeliverTrace' "$H/src/notiming/kotlin/com/example/demo/host/KeliverTiming.kt" \
  && grep -q "System.getenv('KELIVER_TIMING') == 'YES'" "$H/build.gradle" \
  && [ "$(grep -c 'KELIVER_TIMING = YES;' "$H/iosApp.xcodeproj/project.pbxproj")" = 2 ] \
  && grep -q 'name = Benchmark;' "$H/iosApp.xcodeproj/project.pbxproj" && grep -q 'KOTLIN_FRAMEWORK_BUILD_TYPE = release;' "$H/iosApp.xcodeproj/project.pbxproj" \
  && ok "M0: timing marks when KELIVER_TIMING=YES (Debug, Benchmark), a no-op elsewhere; a Benchmark configuration" \
  || bad "M0: the timing marks or the Benchmark configuration are not wired"
# M4: the guest frame profile, as on Android, and its window byte for byte the Android host's.
T="$H/src/timing/kotlin/com/example/demo/host"
grep -q 'override fun callStart(call: ZiplineCall): Any? = KeliverTiming.callStart(call)' "$K/MainViewController.kt" \
  && grep -q 'override fun callEnd(call: ZiplineCall, result: CallResult, startValue: Any?) = KeliverTiming.callEnd(call, startValue)' "$K/MainViewController.kt" \
  && grep -q 'call.service !is AppLifecycle || !call.function.signature.startsWith("fun sendFrame(")' "$T/KeliverTiming.kt" \
  && grep -q 'inline fun callStart(call: Call): Any? = null' "$H/src/notiming/kotlin/com/example/demo/host/KeliverTiming.kt" \
  && [ ! -e "$H/src/notiming/kotlin/com/example/demo/host/KeliverFrames.kt" ] \
  && [ -n "$PH" ] && sed 's/@@PACKAGE@@/com.example.demo.host/' "$PH/src/timing/kotlin/KeliverFrames.kt" | cmp -s - "$T/KeliverFrames.kt" \
  && ok "M4: the guest frame profile when KELIVER_TIMING=YES, a no-op elsewhere; its window is the Android host's, byte for byte" \
  || bad "M4: the guest frame profile is not wired, or its window differs from the Android host's"
# M5: the memory profile, at its points, and the memory cycle; neither outside KELIVER_TIMING=YES.
N="$H/src/notiming/kotlin/com/example/demo/host/KeliverTiming.kt"
grep -q 'task_info(mach_task_self_, TASK_VM_INFO.convert()' "$T/KeliverMemory.kt" 2>/dev/null \
  && grep -q '@OptIn(EngineApi::class)' "$T/KeliverMemory.kt" \
  && grep -q 'keliver.memory-cycle' "$T/KeliverTiming.kt" \
  && grep -q 'override fun ziplineCreated(zipline: Zipline) = KeliverTiming.memory("runtime", zipline)' "$K/MainViewController.kt" \
  && grep -q 'KeliverTiming.memory("code", zipline)' "$K/MainViewController.kt" \
  && grep -q 'KeliverTiming.memory("open")' "$K/MainViewController.kt" \
  && grep -q 'KeliverTiming.memoryAfterFrame("ui")' "$K/MainViewController.kt" \
  && grep -q 'KeliverTiming.watch(app)' "$K/MainViewController.kt" \
  && grep -q 'inline fun memory(point: String, zipline: Zipline? = null) = Unit' "$N" \
  && grep -q 'inline fun watch(app: TreehouseApp<\*>) = Unit' "$N" \
  && [ ! -e "$H/src/notiming/kotlin/com/example/demo/host/KeliverMemory.kt" ] \
  && ! grep -rq 'memory-cycle' "$H/src/notiming" "$K" \
  && grep -q 'name == "memory" || name == "frames" -> consoleLine' "$T/KeliverTiming.kt" \
  && ok "M5: the memory profile and its cycle when KELIVER_TIMING=YES, a no-op elsewhere; guest marks cannot use its name" \
  || bad "M5: the memory profile is not wired, or reaches a build without KELIVER_TIMING"
# ED3: the debug link — the Debug configuration's alone (KELIVER_DEBUG_LINK, Info-Debug.plist).
DL="$H/src/debuglink/kotlin/com/example/demo/host"; NDL="$H/src/nodebuglink/kotlin/com/example/demo/host"
PBX="$H/iosApp.xcodeproj/project.pbxproj"
python3 - "$H/iosApp/Info.plist" "$H/iosApp/Info-Debug.plist" <<'PY' && ok "ED3: only Info-Debug.plist has the debug link's URL type (keliver-com.example.demo) and local networking; otherwise it is Info.plist" || bad "ED3: Info.plist / Info-Debug.plist"
import plistlib, sys
rel, dbg = (plistlib.load(open(f, 'rb')) for f in sys.argv[1:3])
assert 'CFBundleURLTypes' not in rel and 'NSAllowsLocalNetworking' not in rel.get('NSAppTransportSecurity', {}), rel
assert dbg.pop('CFBundleURLTypes') == [{'CFBundleURLName': 'keliver-debug', 'CFBundleURLSchemes': ['keliver-com.example.demo']}]
assert dbg['NSAppTransportSecurity'].pop('NSAllowsLocalNetworking') is True
assert dbg == rel, (dbg, rel)
PY
python3 - "$PBX" <<'PY'; dl_configs=$?
import re, sys
s = open(sys.argv[1]).read()
blocks = re.findall(r'/\* (\w+) \*/ = \{\n\t\t\tisa = XCBuildConfiguration;(.*?)\n\t\t\tname = (\w+);', s, re.S)
assert len(blocks) == 6, len(blocks)
for _, body, name in blocks:
    has = 'KELIVER_DEBUG_LINK' in body or 'Info-Debug.plist' in body
    assert has == (name == 'Debug'), (name, has)
PY
[ "$dl_configs" = 0 ] && [ "$(grep -c 'KELIVER_DEBUG_LINK = YES;' "$PBX")" = 1 ] \
  && [ "$(grep -c 'INFOPLIST_FILE = "iosApp/Info-Debug.plist";' "$PBX")" = 1 ] && [ "$(grep -c 'INFOPLIST_FILE = iosApp/Info.plist;' "$PBX")" = 2 ] \
  && [ "$(grep -c 'KELIVER_DEBUG_LINK \$(inherited)' "$PBX")" = 1 ] && grep -q '"Info-Debug.plist",' "$PBX" \
  && ok "ED3: only the Debug configurations set KELIVER_DEBUG_LINK (Kotlin and Swift) and Info-Debug.plist; it is no app resource" \
  || bad "ED3: the debug link reaches a configuration other than Debug, or Debug lacks it"
grep -q "System.getenv('KELIVER_DEBUG_LINK') == 'YES' ? 'src/debuglink/kotlin' : 'src/nodebuglink/kotlin'" "$H/build.gradle" \
  && grep -q 'public fun openKeliverDebugLink(url: String): Boolean' "$DL/KeliverDebugLink.kt" 2>/dev/null \
  && grep -q 'internal const val DEBUG_LINK_SCHEME = "keliver-com.example.demo"' "$DL/KeliverDebugLink.kt" \
  && ! grep -q 'DEBUG_LINK_PORT' "$DL/KeliverDebugLink.kt" \
  && grep -q 'internal inline fun debugLinkBundleServer(): String? = null' "$NDL/KeliverDebugLink.kt" 2>/dev/null \
  && [ ! -e "$NDL/DebugBundleLink.kt" ] && ! grep -rqE 'openKeliverDebugLink|DebugBundleLink|keliver-debug' "$NDL" "$K" \
  && grep -q 'val fromLink = debugLinkBundleServer() ?: return BUNDLE_SERVER to null' "$K/MainViewController.kt" \
  && grep -B1 -A3 '^#if KELIVER_DEBUG_LINK$' "$H/iosApp/iOSApp.swift" | grepq -q 'KeliverDebugLinkKt.openKeliverDebugLink(url: url.absoluteString)' \
  && ok "ED3: the link's handler is in src/debuglink only (scheme keliver-com.example.demo, any port from 1024); every other build compiles a no-op" \
  || bad "ED3: the debug link's Kotlin or Swift is not wired as Debug-only"
[ -n "$PH" ] && sed 's/@@PACKAGE@@/com.example.demo.host/' "$PH/src/debug/kotlin/DebugBundleLink.kt" | cmp -s - "$DL/DebugBundleLink.kt" \
  && cmp -s "$DL/DebugBundleLink.kt" "$H/src/jvmTest/kotlin/com/example/demo/host/DebugBundleLink.kt" \
  && sed 's/@@PACKAGE@@/com.example.demo.host/' "$PH/src/testDebug/kotlin/DebugBundleLinkTest.kt" | cmp -s - "$H/src/jvmTest/kotlin/com/example/demo/host/DebugBundleLinkTest.kt" \
  && ok "ED3: the link's check and its vectors are the Android host's, byte for byte (and run in jvmTest)" \
  || bad "ED3: the link's check differs from the Android host's"
grep -q "System.getenv('KELIVER_DEBUG_LINK') == 'YES' || infoPlist.text =~" "$H/build.gradle" \
  && ok "ED3: a release framework refuses KELIVER_DEBUG_LINK and a keliver- URL scheme in its Info.plist (checkReleaseUrls)" \
  || bad "ED3: checkReleaseUrls does not refuse the debug link"
# One locked write a line: println writes the text and its newline apart, so another thread's line
# could land between them (an ios-host run read "…knheap=-KeliverHost: codeLoadSuccess …").
grep -q 'val n = write(1, pinned.addressOf(at), (bytes.size - at).convert()).toInt()' "$K/ConsoleLine.kt" 2>/dev/null \
  && grep -q '^  consoleLock.lock()$' "$K/ConsoleLine.kt" && grep -A1 '^  } finally {$' "$K/ConsoleLine.kt" | grepq -q '^    consoleLock.unlock()$' \
  && grep -q 'private fun log(message: String) = consoleLine("$TAG: ${urlsForLog(message, debugBinary)}")' "$K/MainViewController.kt" \
  && grep -q 'consoleLine("KeliverTiming: $line")' "$T/KeliverTiming.kt" \
  && ! grep -rqE '(^|[^a-zA-Z])print(ln)?\(' "$K" "$T" "$H/src/notiming" \
  && ok "the host's console lines are one write each, under a lock (no println)" \
  || bad "a host console line can be split by another thread's (println, or no ConsoleLine.kt)"
# W4.5: constraints are checked against this install's id, CFBundleVersion and the floor.
grep -q 'HostFacts(installId(), hostVersion(), floor(), Keliver.served, setAside = crash.setAside(), engine = hostEngine)' "$K/MainViewController.kt" && grep -q 'facts = facts' "$K/MainViewController.kt" \
  && grep -q 'setOf("rollout", "minHostVersion", "maxHostVersion", "bridges", "engine", "compose", "requires")' "$K/BundleIndex.kt" \
  && ok "W4.5: the lookup checks rollout and host-version constraints (install id, CFBundleVersion, floor)" || bad "W4.5: constraints are not wired"
# MS4-23: as on Android, the generated-API gate reads the line's declaration and refuses on every load path.
grep -q 'val compose: Map<String, Int> = HOST_COMPOSE_LEVELS,' "$K/BundleIndex.kt" \
  && grep -q 'HOST_COMPOSE_LEVELS: Map<String, Int> by lazy { composeLevelsOf(HostFeatures.implemented) }' "$K/BundleIndex.kt" \
  && [ "$(grep -c 'manifestComposeProblem(manifestCompose(' "$K/BundleIndex.kt")" = 2 ] \
  && grep -A16 '^private class AcceptCachedBundle' "$K/MainViewController.kt" | grepq -q 'cachedManifestProblem(manifest.metadata, floor(), crash, bridges, engine, audience = hostAudience, expected = expected())' \
  && grep -q 'manifestComposeProblem(metadata\[COMPOSE_METADATA_KEY\], compose, legacy)' "$K/BundleIndex.kt" \
  && grep -q '"compose refused" in d -> "compose-missing"' "$K/BundleIndex.kt" \
  && grep -q '"compose refused:" in reason' "$K/MainViewController.kt" \
  && ok "MS4-23: the compose gate reads the line's declaration at every lookup, and the network load, the kept copy and the cache start refuse a bundle needing more" \
  || bad "MS4-23: the compose gate is not wired"
# NF2: as on Android, the host's engine gates every lookup and every load.
grep -q 'engineOfQuickJsVersion(app.cash.zipline.QuickJs.version)' "$K/MainViewController.kt" \
  && [ "$(grep -c 'HostFacts(' "$K/MainViewController.kt")" = "$(grep -c 'engine = hostEngine)' "$K/MainViewController.kt")" ] \
  && grep -q 'ManifestPinningHttpClient(NSURLSessionZiplineHttpClient(), manifestUrl, manifestSha256, floor, crash, hostEngine, audience = hostAudience, indexSequence = indexSequence)' "$K/MainViewController.kt" \
  && ! grep -q 'AcceptCachedBundle(floor, crash, [A-Za-z.]*served)' "$K/MainViewController.kt" \
  && grep -A16 '^private class AcceptCachedBundle' "$K/MainViewController.kt" | grepq -q 'cachedManifestProblem(manifest.metadata, floor(), crash, bridges, engine, audience = hostAudience, expected = expected())' \
  && grep -q 'engineProblem(metadata\[ENGINE_METADATA_KEY\], engine)' "$K/BundleIndex.kt" \
  && [ "$(grep -c 'engineProblem(manifestEngine(' "$K/BundleIndex.kt")" = 3 ] \
  && grep -q '"engine refused:" in reason' "$K/MainViewController.kt" \
  && ok "NF2: the host's engine gates every lookup, and the network load, the kept copy and the cache start refuse another engine's bundle" \
  || bad "NF2: the engine gate is not wired"
# NF2 (M1): as on Android, another engine's last good or kept bundle is nothing cached.
grep -A5 'val lastGood = lastGoodForMinimum(' "$K/MainViewController.kt" | grepq -q '^      recorded?.engine,$' \
  && [ "$(grep -c 'recorded?.manifestUrl' "$K/MainViewController.kt")" = 1 ] \
  && grep -q 'write(LastGoodRecord(url, sha256, hostEngine, ' "$K/MainViewController.kt" \
  && [ "$(grep -c 'crash.rollbackTo(' "$K/MainViewController.kt")" = "$(grep -c 'keptForEngine(crash.rollbackTo(floor()), hostEngine, hostAudience)' "$K/MainViewController.kt")" ] \
  && ok "NF2: a last good or kept bundle for another engine is nothing cached (network-first), and lastGood records its engine" \
  || bad "NF2: the start still counts another engine's cache"
# WS6: crash rollback, as on Android. The ledger (src/commonMain/CrashRollback.kt, the Android
# host's file) and its JVM tests are scaffolded; the trial starts once the bundle's code begins
# to evaluate, a load failure counts only when it came from that code (not a download), the
# marker is written (synchronize) before the code runs, only while a screen shows, and checked
# at the next start, set-aside entries are skipped on the network and the cache, the floor's one
# exception is in one place, the threshold and window are HostConfig's, it is reported (the
# app's view once, at the set-aside), and DEBUG logs it loudly.
C="$H/src/commonMain/kotlin/com/example/demo/host/CrashRollback.kt"
[ -f "$C" ] && [ -f "$H/src/jvmTest/kotlin/com/example/demo/host/CrashRollbackTest.kt" ] \
  && grep -q 'override fun manifestReady(manifest: ZiplineManifest)' "$V" && grep -q 'onReady = { sequence -> crash.loadStarting(sequence) }' "$V" \
  && grep -A3 'if (progress.moduleLoadStart()) {' "$V" | grepq -q 'fence.codeStarts(mark = { onReady(s) }' \
  && grep -A4 'fun codeStarts(mark: () -> Unit, unmark: () -> Unit) {' "$H/src/commonMain/kotlin/com/example/demo/host/StartPolicy.kt" | grepq -q 'Mode.LIVE -> mark()' \
  && grep -q 'override fun downloadFailed(url: String, exception: Exception, startValue: Any?) = progress.downloadFailed()' "$V" \
  && grep -q 'val theBundles = progress.failureIsTheBundles(exception) { it is okio.IOException }' "$V" \
  && grep -q 'count { crash.loadFailed(sequence, theBundles) }' "$V" \
  && grep -q 'fence.run { onUncaught(count { crash.failed(sequence, CrashKind.EXCEPTION) }) }' "$V" && grep -q 'val startStep = crash.atStart()' "$V" \
  && grep -q 'crash?.screens(true)' "$V" && grep -q 'crash?.screens(screensShown > 0)' "$V" \
  && grep -q 'report = setAsideNow != null)' "$V" \
  && grep -q 'CrashGuard(DefaultsCrashStore(), cacheName(trust), CRASH_THRESHOLD, log = ::log)' "$V" && grep -q 'return defaults.synchronize()' "$V" \
  && grep -q '^internal const val CRASH_THRESHOLD: Int = 2$' "$K/HostConfig.kt" && grep -q '^internal const val CRASH_WINDOW_MILLIS: Long = 10_000L$' "$K/HostConfig.kt" \
  && grep -q 'cachedBundleProblem(manifestSequence(metadata), floor, crash, expected)' "$K/BundleIndex.kt" \
  && [ "$(grep -c 'AcceptCachedBundle(floor, .*, expected = { back.sequence })' "$K/MainViewController.kt")" = 2 ] \
  && grep -q '^  if (freshness is AcceptCachedBundle) serveRecorded(trust, pinning, manifestUrl, crash)$' "$K/MainViewController.kt" \
  && grep -A1 'pinning.pinFallback(fallback)$' "$K/MainViewController.kt" | grepq -q 'serveRecorded(trust, pinning, fallback, crash)' \
  && grep -q 'report(CRASH_ROLLBACK_OUTCOME, step.sequence, "", detail)' "$V" \
  && grep -q 'if (kotlin.native.Platform.isDebugBinary) log("!!!!!!!! CRASH ROLLBACK !!!!!!!!")' "$V" \
  && [ "$(grep -c '    syncCrashWindow()$' "$V")" -ge 2 ] && grep -q 'delay(CRASH_WINDOW_MILLIS.milliseconds)' "$V" \
  && grep -q 'guestAnswers = { session?.run { withContext(app.dispatchers.zipline) {} } },' "$V" && ! grep -q 'guard.healthy(' "$V" \
  && ! grep -q 'GUEST_TURN_LIMIT_MILLIS' "$V" "$K/HostConfig.kt" \
  && ! grep -q 'rollbackProblem(manifestSequence(manifest.metadata), floor())' "$V" \
  && ok "WS6: crash rollback counts verified failures (load, exception, process end), sets aside at the threshold, keeps the floor's one exception, reports it" \
  || bad "WS6: crash rollback is not wired"
# WS6: the marker of a bundle on trial is cleared by UIKit's own word that the app went to the
# background too, not only by the lifecycle a hosted view controller reports (ScreenSignals.kt).
SG="$H/src/commonMain/kotlin/com/example/demo/host/ScreenSignals.kt"
grep -q '^internal class ScreenOnShow(' "$SG" && [ -f "$H/src/jvmTest/kotlin/com/example/demo/host/ScreenSignalsTest.kt" ] \
  && grep -q 'val onShow = ScreenOnShow(onShown = { screenShown() }, onHidden = { screenHidden() })' "$V" \
  && grep -q 'AppBackgroundWatch(onBackground = { onShow.appInBackground() }, onForeground = { onShow.appInForeground() })' "$V" \
  && ok "WS6: a screen is off show when the app goes to the background, by the lifecycle or by UIKit, once per change" \
  || bad "WS6: a screen's end of show hangs on the lifecycle alone"
# "Bundle did not load" is tried again as "No bundle" is: Try again, a later screen, a return to the front.
grep -q 'val canTryAgain: Boolean get() = outcome == "no-bundle" || outcome == "not-loaded"$' "$V" \
  && grep -q 'if (started) return tryNotLoadedAgain()' "$V" && grep -q 'val tryAgain = if (s.canTryAgain) ({ Keliver.start() }) else null' "$V" \
  && [ "$(grep -c 'tryAgainOnReturn.watch()' "$V")" = 2 ] \
  && ok "a bundle that did not load is tried again: Try again, a later screen, the app's return to the front" \
  || bad "a bundle that did not load is not tried again"
# Start policy, as on Android: the decision (src/commonMain/StartPolicy.kt, the Android host's file)
# and its JVM tests; HostConfig's START_POLICY (parallel when empty); crash rollback decides
# as network-first; each start logs its policy; every index read keeps the override for the next
# start, unless START_POLICY_OVERRIDE is none; a PARALLEL start's held load, in an app of its own,
# is shown only once the state says Running, or closed (its crash records fenced); after a start
# from the cache an update loads in a new app; the screen keys its content on the app.
SP="$H/src/commonMain/kotlin/com/example/demo/host/StartPolicy.kt"
[ -f "$SP" ] && sed 's/@@PACKAGE@@/com.example.demo.host/' "$PH/src/main/kotlin/StartPolicy.kt" | cmp -s - "$SP" \
  && sed 's/@@PACKAGE@@/com.example.demo.host/' "$PH/src/test/kotlin/StartPolicyTest.kt" | cmp -s - "$H/src/jvmTest/kotlin/com/example/demo/host/StartPolicyTest.kt" \
  && grep -q '^internal const val START_POLICY: String = ""$' "$K/HostConfig.kt" \
  && grep -q '^internal const val START_POLICY_OVERRIDE: String = ""$' "$K/HostConfig.kt" \
  && grep -q "configValue('START_POLICY')" "$H/build.gradle" \
  && grep -q "configValue('START_POLICY_OVERRIDE')" "$H/build.gradle" \
  && grep -q 'overrideAllowed = parseStartPolicyOverride(START_POLICY_OVERRIDE) ?: true,' "$V" \
  && grep -q 'val rollbackWhy = crashRollbackReason(crash, startStep, floor())' "$V" \
  && grep -q 'starts.begins(earlier)' "$V" \
  && grep -A1 'if (progress.moduleLoadStart()) {' "$V" | grepq -q '      awaitStartWrite()' \
  && grep -q '  log(choice.logLine(policy))' "$V" \
  && grep -q 'recordStartOverride(cacheName, body.utf8())' "$V" \
  && grep -A4 'ParallelStep.SHOW_CACHED -> {' "$V" | grepq -q 'HostState.Running(app, then = h.show)' \
  && grep -q '    val parts = AppParts(trust, lastGood, recordedSha256, floor, crash, apiBase)' "$V" \
  && [ "$(grep -c 'createApp(trust, lastGood, recordedSha256, lookup, cached, apiBase' "$V")" = 2 ] \
  && grep -B1 'HostState.Running(app, then = h.show)' "$V" | grepq -q 'h.retryFromNetwork(retryAfterShownCache(step, latest?.manifestUrl, latest?.manifestSha256))' \
  && grep -q '    } else if (retryFromNetwork != null && step !is CrashStep.SetAside) {' "$V" \
  && grep -q '        h.drop()' "$V" \
  && grep -q 'val fence = LoadFence(held != null, { block -> appScope.launch { block() } }, besideALiveApp = held != null && besideALiveApp)' "$V" \
  && grep -q 'fence.run { onUncaught(count { crash.failed(sequence, CrashKind.EXCEPTION) }) }' "$V" \
  && grep -q 'inNewApp(latest.manifestUrl, latest.manifestSha256)' "$V" \
  && grep -q 'for (app in listOfNotNull(back, front)) {' "$V" \
  && grep -q 'val release = drawing(app)' "$V" \
  && grep -q '    old?.let { retire(it.app) }' "$V" && ! grep -q 'OLD_APP_CLOSE_DELAY' "$V" \
  && grep -q 'val http = shared.http?.let { if (held != null) GatedHostHttp(it, fence.calls) else it }' "$V" \
  && grep -q 'val bridgeContext = if (held != null) GatedDispatcher(Dispatchers.Main, fence.calls) else Dispatchers.Main' "$V" \
  && grep -q 'fence.codeStarts(mark = { onReady(s) }, unmark = { crash.loadFailed(s, theBundles = false) })' "$V" \
  && grep -q 'besideALiveApp = held != null && besideALiveApp)' "$V" && [ "$(grep -c '        besideALiveApp = true,$' "$V")" = 1 ] \
  && grep -q 'if (inNewApp != null && updateInNewApp != null)' "$V" \
  && sed 's/@@PACKAGE@@/com.example.demo.host/' "$PH/src/main/kotlin/CallGates.kt" | cmp -s - "$K/CallGates.kt" \
  && grep -q '^val DEFAULT_START_POLICY: KeliverStartPolicy = KeliverStartPolicy.PARALLEL$' "$SP" \
  && grep -A2 'override fun uncaughtException(exception: Throwable) {' "$V" | grepq -q '    if (fence.isLateClose(exception)) {' \
  && ok "start policy: the Android host's decision and tests, START_POLICY (parallel by default), the index's override from the next start (unless refused), logged at each start; parallel's cached app fenced and closed when dropped; updates after a cache start in a new app; a replaced app's late close is not reported as uncaught" \
  || bad "start policy: not wired"
# M3: the code load starts at host start (right after the lookup), not at the first screen.
grep -A5 '^  if (held == null) {$' "$K/MainViewController.kt" \
  | grepq -q '^  app.start()$' \
  && ok "M3: the code load starts when the host starts, not when the first screen asks" \
  || bad "M3: the host does not start the code load at host start"
refuses "a second run over an existing host-ios" "already exists" --bundle-server "$SERVER" --public-key-file "$KEY"
ls -a "$APP" | grepq -q '^\.host-ios\.' && bad "a staging directory was left behind" || ok "no staging directory left behind"
# W4.4: --channel beta, over a removed host-ios (the build below then builds a beta host).
rm -rf "$H"
out="$( cd "$APP" && "$SCAFFOLD" --bundle-server "$SERVER" --api-base-url "https://api.example.com/v1" --channel beta 2>&1 )"; rc=$?
[ "$rc" = 0 ] && grep -q 'CHANNEL: String = "beta"' "$K/HostConfig.kt" && printf '%s' "$out" | grepq -q 'channel          beta (and stable)' \
  && ok "W4.4: --channel beta is recorded in HostConfig.kt" || bad "W4.4: --channel beta: rc=$rc"

echo "=== https only: no App Transport Security exception"
APP3="$DISP/demo3"; mkdir -p "$APP3/src/jsMain/kotlin/screens"
cp "$APP/keliver.portal.json" "$APP/settings.gradle" "$APP/gradlew" "$APP3/"; cp "$APP/src/jsMain/kotlin/screens/home.kt" "$APP3/src/jsMain/kotlin/screens/"
keliver_require_isolated_store "$DISP" "$APP3" > /dev/null || { echo "isolation guard refused" >&2; exit 2; }
( cd "$APP3" && "$SCAFFOLD" --bundle-server "https://bundles.example.com" --public-key-file "$KEY" > /dev/null 2>&1 ) \
  && python3 -c "import plistlib,sys; p=plistlib.load(open(sys.argv[1],'rb')); assert 'NSAppTransportSecurity' not in p" "$APP3/host-ios/iosApp/Info.plist" \
  && ok "an https:// bundle server gets no ATS exception" || bad "https scaffold or its Info.plist"

echo "=== --embed: the host framework for an existing iOS app (W2)"
EX="$DISP/existing-ios"; mkdir -p "$EX/MyApp.xcodeproj"
printf 'PRODUCT_NAME = "MyApp";\n' > "$EX/MyApp.xcodeproj/project.pbxproj"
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
embed_refuses "--bundle-id" "is for the standalone host" --embed --into "$EX" --bundle-id com.x.y --bundle-server "$SERVER" --public-key-file "$KEY"
embed_refuses "a bad module name" "plain directory name" --embed --into "$EX" --module "../x" --bundle-server "$SERVER" --public-key-file "$KEY"
embed_refuses "--into without --embed" "only for --embed" --into "$EX" --bundle-server "$SERVER" --public-key-file "$KEY"
mkdir -p "$DISP/clash/Clash.xcodeproj"; printf 'PRODUCT_NAME = KeliverHost;\n' > "$DISP/clash/Clash.xcodeproj/project.pbxproj"
out="$( cd "$APP" && "$SCAFFOLD" --embed --into "$DISP/clash" --bundle-server "$SERVER" --public-key-file "$KEY" 2>&1 )"; rc=$?
[ "$rc" != 0 ] && printf '%s' "$out" | grepq -q "names a product, module or target KeliverHost" && [ ! -e "$DISP/clash/keliver-host-ios" ] \
  && ok "--embed refuses a project whose product is named KeliverHost (the framework's module)" || bad "--embed KeliverHost clash: rc=$rc"
mkdir -p "$DISP/clash2/Clash.xcodeproj"; printf '\t\t\tname = KeliverHost;\n\t\t\tPRODUCT_NAME = "$(TARGET_NAME)";\n' > "$DISP/clash2/Clash.xcodeproj/project.pbxproj"
out="$( cd "$APP" && "$SCAFFOLD" --embed --into "$DISP/clash2" --bundle-server "$SERVER" --public-key-file "$KEY" 2>&1 )"; rc=$?
[ "$rc" != 0 ] && printf '%s' "$out" | grepq -q "target KeliverHost" && [ ! -e "$DISP/clash2/keliver-host-ios" ] \
  && ok "--embed refuses a target named KeliverHost (PRODUCT_NAME = \$(TARGET_NAME))" || bad "--embed KeliverHost target clash: rc=$rc"
out="$( cd "$APP" && "$SCAFFOLD" --embed --into "$EX" --bundle-server "https://bundles.example.com" --channel beta 2>&1 )"; rc=$?
L="$EX/keliver-host-ios"; LK="$L/src/iosMain/kotlin/com/example/demo/host"
key_advice "$out" "--embed"
[ "$rc" = 0 ] && [ -d "$L" ] && ok "--embed wrote $EX/keliver-host-ios (exit 0)" || bad "--embed failed: rc=$rc $(printf '%s' "$out" | tail -3 | tr '\n' ' ')"
[ -x "$L/gradlew" ] && [ -f "$L/gradle/wrapper/gradle-wrapper.properties" ] && [ -f "$L/settings.gradle" ] && [ -f "$L/build.gradle" ] \
  && [ -f "$L/KeliverScreen.swift" ] && [ -f "$L/EMBED.md" ] && [ ! -e "$L/iosApp" ] && [ ! -e "$L/iosApp.xcodeproj" ] \
  && ok "a framework build with its own wrapper, KeliverScreen.swift and EMBED.md; no Xcode app" || bad "the embedded framework's files"
grep -q 'Keliver.shared.viewController(safeArea: safeArea, onUnavailable: onUnavailable, route: route, onClose: onClose)' "$L/KeliverScreen.swift" && grep -q 'cd "$SRCROOT/keliver-host-ios"' "$L/EMBED.md" \
  && ! grep -q '@@' "$L/EMBED.md" && grep -q -- '-Wl,-stack_size,0x800000' "$L/EMBED.md" && grep -q 'ENABLE_DEBUG_DYLIB = NO' "$L/EMBED.md" \
  && ok "KeliverScreen shows Keliver.shared; EMBED.md names the build phase with this layout's path, and the stack flag" || bad "KeliverScreen.swift / EMBED.md"
grep -q 'CHANNEL: String = "beta"' "$LK/HostConfig.kt" && grep -q 'BUNDLE_SERVER: String = "https://bundles.example.com"' "$LK/HostConfig.kt" \
  && ok "the settings are in HostConfig.kt, as for the standalone host" || bad "HostConfig.kt"
[ "$(cat "$EX/MyApp.xcodeproj/project.pbxproj")" = 'PRODUCT_NAME = "MyApp";' ] && ok "--embed edited no file of the existing app" || bad "--embed changed the existing project"
same=1; for f in MainViewController.kt ProductionTrust.kt GuestContract.kt Origins.kt IosHttp.kt IosSqlHost.kt BundleIndex.kt BundleEvents.kt Bridges.kt HostPrefetch.kt UiStart.kt ReleaseIdentity.kt KeliverLine.kt; do
  cmp -s "$LK/$f" "$K/$f" || { same=0; bad "$f differs between the embedded framework and the standalone host"; }
done
[ "$same" = 1 ] && ok "the host Kotlin is byte-identical in the embedded framework and the standalone host"
embed_refuses "a second run over the module" "already exists" --embed --into "$EX" --bundle-server "$SERVER" --public-key-file "$KEY"

if [ "$BUILD" = 1 ]; then
  echo "=== the scaffolded app builds for the iOS simulator from Maven Central"
  if ! command -v xcodebuild >/dev/null 2>&1; then
    bad "no xcodebuild (macOS with Xcode is required for --build)"
  else
    [ -n "${JAVA_HOME:-}" ] || { [ -x /usr/libexec/java_home ] && export JAVA_HOME="$(/usr/libexec/java_home -v 17)"; }
    export GRADLE_USER_HOME="${KELIVER_SELFTEST_GRADLE_HOME:-$DISP/gradle-home}" KONAN_DATA_DIR="${KELIVER_SELFTEST_KONAN_DATA_DIR:-$DISP/konan}"
    export JAVA_TOOL_OPTIONS="-Duser.home=$DISP/home"
    mkdir -p "$GRADLE_USER_HOME" "$KONAN_DATA_DIR" "$DISP/home"
    [ -f "$GRADLE_USER_HOME/gradle.properties" ] || \
      grep -E '^systemProp\.javax\.net\.ssl\.trustStore' "$HOME/.gradle/gradle.properties" > "$GRADLE_USER_HOME/gradle.properties" 2>/dev/null || true
    ( cd "$APP" && xcodebuild -project host-ios/iosApp.xcodeproj -scheme iosApp -configuration Debug \
        -sdk iphonesimulator -destination 'generic/platform=iOS Simulator' -derivedDataPath "$DISP/dd" \
        CODE_SIGNING_ALLOWED=NO build > "$DISP/xcodebuild.log" 2>&1 ); rc=$?
    appb="$(find "$DISP/dd/Build/Products/Debug-iphonesimulator" -maxdepth 1 -name '*.app' 2>/dev/null | head -1)"
    if [ "$rc" = 0 ] && [ -n "$appb" ]; then
      ok "xcodebuild built $(basename "$appb") for the simulator"
      [ "$(/usr/libexec/PlistBuddy -c 'Print CFBundleIdentifier' "$appb/Info.plist" 2>/dev/null)" = com.example.demo.host ] \
        && ok "the app's bundle id is com.example.demo.host" || bad "the built app's bundle id"
      # ED3: the Debug build has the debug link: its URL type, and its handler in the binary.
      [ "$(/usr/libexec/PlistBuddy -c 'Print :CFBundleURLTypes:0:CFBundleURLSchemes:0' "$appb/Info.plist" 2>/dev/null)" = keliver-com.example.demo ] \
        && find "$appb" -type f -perm -u+x -exec grep -aqE 'DebugBundleLink' {} \; -print | grepq -q . \
        && ok "ED3: the Debug app has the debug link (URL scheme keliver-com.example.demo, DebugBundleLink in its binary)" \
        || bad "ED3: the Debug app lacks the debug link's URL type or handler"
      # The embed's SwiftUI screen against the framework just built (K2: onUnavailable reaches Swift).
      fw="$(find "$H/build" "$appb/Frameworks" -name KeliverHost.framework -type d -exec test -d '{}/Modules' ';' -print 2>/dev/null | head -1)"
      if [ -z "$fw" ]; then
        bad "no KeliverHost.framework with Modules under $H/build to type-check KeliverScreen.swift against"
      elif printf '%s\n' 'import KeliverHost' 'func configureKeliver() {' \
            '  Keliver.shared.requestPolicy = RequestPolicy(origin: "https://api.example.com", allowed: [RequestPolicy.Rule(method: "GET", path: "orders")], allowStateChanging: false, allowCleartext: false)' \
            '  Keliver.shared.requestHeaders = { method, path, done in done(method == "GET" && path == "orders" ? ["Authorization": "Bearer t"] : nil) }' \
            '  _ = KeliverScreen(route: KeliverRoute.companion.from(uri: "example://orders/42?tab=items", allowedQueryKeys: ["tab"], allowedSchemes: ["example"], allowedHosts: []), onClose: {})' \
            '  let callbacks = NSObject()' \
            '  let binding = KeliverBridgeBinding(name: "ShopActions", version: 2, shape: "cd5829702ffe49be") { scope in' \
            '    standInBind(zipline: scope.zipline, callbacks: callbacks, context: scope.main, log: scope.log)' \
            '  }' \
            '  Keliver.shared.bridges = [binding]' \
            '  Keliver.shared.prefetch = [KeliverPrefetch(path: "/items", query: ["page": "1"])]' \
            '  Keliver.shared.discardPrefetched()' \
            '  let version: Int32 = binding.version; _ = (binding.name, binding.shape, version)' \
            '}' \
            '// The generated <Name>Bridge.bind(zipline:callbacks:context:log:), standing in (B5c compiles the real one).' \
            'func standInBind<Z>(zipline: Z, callbacks: AnyObject, context: KotlinCoroutineContext, log: @escaping (String) -> Void) { log("bound") }' > "$DISP/policy-check.swift" \
          && xcrun -sdk iphonesimulator swiftc -typecheck -target "$(uname -m)-apple-ios16.0-simulator" \
          -F "$(dirname "$fw")" "$L/KeliverScreen.swift" "$DISP/policy-check.swift" > "$DISP/swift-typecheck.log" 2>&1; then
        ok "Swift type-checks against the built framework: the embed's KeliverScreen.swift (onUnavailable), setting a RequestPolicy and requestHeaders, and B5's bridges (a KeliverBridgeBinding with its closure, set on Keliver.shared), and NF4's prefetch"
      else
        bad "KeliverScreen.swift does not type-check (framework '${fw}'): $(grep -m3 'error:' "$DISP/swift-typecheck.log" | tr '\n' ' ')"
      fi
    else
      # Gradle's own error (a Plugin Portal outage says "Plugin [id: ...] was not found in any of the
      # following sources") matches neither pattern below; print it so CI's retry wrapper can see it.
      grep -E -A3 'What went wrong|was not found in any of the following sources' "$DISP/xcodebuild.log" | head -n 12
      bad "xcodebuild failed (rc=$rc):$(grep -E '^e: |error:' "$DISP/xcodebuild.log" | head -3 | tr '\n' ' ')"
    fi
    # The host kit's pure-Kotlin checks (RequestPolicy), on the JVM target.
    ( cd "$APP" && ./gradlew --console=plain -p host-ios jvmTest > "$DISP/jvm-tests.log" 2>&1 ); rc=$?
    [ "$rc" = 0 ] && ok "the host kit's JVM tests pass (jvmTest: RequestPolicy, KeliverRoute)" \
      || bad "the host kit's JVM tests failed (rc=$rc): $(grep -E 'FAILED|What went wrong' -A2 "$DISP/jvm-tests.log" | head -6 | tr '\n' ' ')"
    cr="$H/build/test-results/jvmTest/TEST-com.example.demo.host.CrashRollbackTest.xml"
    [ -f "$cr" ] && grep -q 'failures="0" errors="0"' "$cr" && ! grep -q 'tests="0"' "$cr" \
      && ok "WS6: crash rollback's tests ran on the JVM target: $(grep -o 'tests="[0-9]*"' "$cr" | head -1)" || bad "WS6: crash rollback's tests did not run, or failed"
    spt="$H/build/test-results/jvmTest/TEST-com.example.demo.host.StartPolicyTest.xml"
    [ -f "$spt" ] && grep -q 'failures="0" errors="0"' "$spt" && ! grep -q 'tests="0"' "$spt" \
      && ok "start policy: its decision's tests ran on the JVM target: $(grep -o 'tests="[0-9]*"' "$spt" | head -1)" || bad "start policy: its tests did not run, or failed"
    dlt="$H/build/test-results/jvmTest/TEST-com.example.demo.host.DebugBundleLinkTest.xml"
    [ -f "$dlt" ] && grep -q 'failures="0" errors="0"' "$dlt" && ! grep -q 'tests="0"' "$dlt" \
      && ok "ED3: the debug link's vectors ran on the JVM: $(grep -o 'tests="[0-9]*"' "$dlt" | head -1)" || bad "ED3: the debug link's tests did not run, or failed"
    # B2: HostHttp with the app's credentials, over NSURLSession to a local server, on a simulator
    # (KELIVER_SELFTEST_SIMULATOR: a simulator name or UDID, when Kotlin's default is not installed).
    ( cd "$APP" && ./gradlew --console=plain -p host-ios iosSimulatorArm64Test \
        ${KELIVER_SELFTEST_SIMULATOR:+"-PkeliverTestSimulator=$KELIVER_SELFTEST_SIMULATOR"} > "$DISP/ios-tests.log" 2>&1 ); rc=$?
    n="$(cat "$H"/build/test-results/iosSimulatorArm64Test/TEST-*AppHeadersHostHttpTest.xml 2>/dev/null | sed -n 's/.*<testsuite [^>]*tests="\([0-9]*\)".*failures="0" errors="0".*/\1/p' | head -1)"
    [ "$rc" = 0 ] && [ "${n:-0}" -ge 20 ] && ok "B2: the HostHttp simulator tests pass ($n: the app's credentials on the main thread, refusals, no redirect, no Set-Cookie)" \
      || bad "B2: the HostHttp simulator tests failed (rc=$rc, ${n:-no} passed): $(grep -E 'FAILED|What went wrong' -A2 "$DISP/ios-tests.log" | head -6 | tr '\n' ' ')"
    # NF4: the prefetch's rules on the simulator (once, 2xx only, 5 s from the answer, 1 s in-flight
    # wait, a non-GET and discard drop it, a background launch sends nothing), through NSURLSessionHostHttp.
    n="$(cat "$H"/build/test-results/iosSimulatorArm64Test/TEST-*HostPrefetchTest.xml 2>/dev/null | sed -n 's/.*<testsuite [^>]*tests="\([0-9]*\)".*failures="0" errors="0".*/\1/p' | head -1)"
    [ "$rc" = 0 ] && [ "${n:-0}" -ge 20 ] && ok "NF4: the prefetch's simulator tests pass ($n: once, 2xx only, 5 s window, 1 s in-flight wait, non-GET and discard drop it, background launch sends nothing)" \
      || bad "NF4: the prefetch's simulator tests failed (rc=$rc, ${n:-no} passed)"
    # NF4 review (#279): the host's wiring (start() twice, a retried start, a screen before start(),
    # a refused host) and the race test shared with the Android host (1,000 runs each).
    n="$(cat "$H"/build/test-results/iosSimulatorArm64Test/TEST-*ProcessHostHttpTest.xml 2>/dev/null | sed -n 's/.*<testsuite [^>]*tests="\([0-9]*\)".*failures="0" errors="0".*/\1/p' | head -1)"
    [ "$rc" = 0 ] && [ "${n:-0}" -ge 9 ] && ok "NF4: the host's prefetch wiring tests pass ($n: start() twice, a retried start keeps the first settings, a screen before start(), a screen in a background scene sends nothing, a refused host sends nothing)" \
      || bad "NF4: the host's prefetch wiring tests failed (rc=$rc, ${n:-no} passed)"
    # NF4, early start: start() in init() starts at once toward a screen and waits in a background launch.
    n="$(cat "$H"/build/test-results/iosSimulatorArm64Test/TEST-*StartGateTest.xml 2>/dev/null | sed -n 's/.*<testsuite [^>]*tests="\([0-9]*\)".*failures="0" errors="0".*/\1/p' | head -1)"
    [ "$rc" = 0 ] && [ "${n:-0}" -ge 14 ] && ok "NF4: the early start's simulator tests pass ($n: no shared application, as in init(), is no scene in the foreground; a start with a scene up runs at once; a held start loads nothing until a scene or the app comes forward, or a screen is made in the foreground; a screen in a background scene starts nothing; only the app's own window scenes count; an app without scenes counts active; the launch's own foreground is no resume, a return after a background is)" \
      || bad "NF4: the early start's simulator tests failed (rc=$rc, ${n:-no} passed)"
    n="$(cat "$H"/build/test-results/iosSimulatorArm64Test/TEST-*HostPrefetchRaceTest.xml 2>/dev/null | sed -n 's/.*<testsuite [^>]*tests="\([0-9]*\)".*failures="0" errors="0".*/\1/p' | head -1)"
    [ "$rc" = 0 ] && [ "${n:-0}" -ge 2 ] && ok "NF4: the prefetch's race tests pass on the simulator ($n, 1,000 runs each: never two sends)" \
      || bad "NF4: the prefetch's race tests failed (rc=$rc, ${n:-no} passed)"
    n="$(cat "$H"/build/test-results/iosSimulatorArm64Test/TEST-*IosSqlHostTest.xml 2>/dev/null | sed -n 's/.*<testsuite [^>]*tests="\([0-9]*\)".*failures="0" errors="0".*/\1/p' | head -1)"
    [ "$rc" = 0 ] && [ "${n:-0}" -ge 13 ] && ok "the guest database's simulator tests pass ($n: its move, stopped after every step, keeps the last commit; the app's other databases are not opened)" \
      || bad "the guest database's simulator tests failed (rc=$rc, ${n:-no} passed)"
    # A release framework refuses http:// — the check exists, fails here, and is wired to every release link.
    ( cd "$APP" && ./gradlew --console=plain -p host-ios checkReleaseUrls > "$DISP/release-urls.log" 2>&1 ); rc=$?
    [ "$rc" != 0 ] && grep -q "A release build needs https:// servers" "$DISP/release-urls.log" \
      && ok "checkReleaseUrls refuses http://" || bad "checkReleaseUrls: rc=$rc"
    # https:// servers, but an ATS exception left in Info.plist: still refused.
    cp "$K/HostConfig.kt" "$DISP/HostConfig.kt.keep"
    sed -i.bak -e 's#BUNDLE_SERVER: String = "http://#BUNDLE_SERVER: String = "https://#' "$K/HostConfig.kt" && rm -f "$K/HostConfig.kt.bak"
    ( cd "$APP" && ./gradlew --console=plain -p host-ios checkReleaseUrls > "$DISP/release-ats.log" 2>&1 ); rc=$?
    [ "$rc" != 0 ] && grep -q "must not ship App Transport Security exceptions" "$DISP/release-ats.log" \
      && ok "checkReleaseUrls refuses an Info.plist that keeps a cleartext exception" || bad "checkReleaseUrls (ATS): rc=$rc"
    # ED3: https:// servers and no ATS exception, but the debug link: its URL type in the
    # Info.plist Xcode builds, or KELIVER_DEBUG_LINK set for a release link. Both refused; the
    # same Info.plist without the link passes (the control).
    python3 - "$H/iosApp/Info-Debug.plist" "$DISP/dl-info.plist" "$DISP/clean-info.plist" <<'PY'
import plistlib, sys
p = plistlib.load(open(sys.argv[1], 'rb')); p.pop('NSAppTransportSecurity', None)
plistlib.dump(p, open(sys.argv[2], 'wb'))
p.pop('CFBundleURLTypes'); plistlib.dump(p, open(sys.argv[3], 'wb'))
PY
    dl_check(){ ( cd "$APP" && env SRCROOT="$DISP" INFOPLIST_FILE="$2" "${@:3}" ./gradlew --console=plain -p host-ios checkReleaseUrls ) > "$DISP/release-dl-$1.log" 2>&1; }
    dl_check clean clean-info.plist; rc_clean=$?
    dl_check plist dl-info.plist; rc_plist=$?
    dl_check env clean-info.plist KELIVER_DEBUG_LINK=YES; rc_env=$?
    [ "$rc_clean" = 0 ] && [ "$rc_plist" != 0 ] && grep -q "must not ship the debug link" "$DISP/release-dl-plist.log" \
      && [ "$rc_env" != 0 ] && grep -q "must not ship the debug link" "$DISP/release-dl-env.log" \
      && ok "ED3: checkReleaseUrls refuses the debug link's URL type and KELIVER_DEBUG_LINK=YES (and passes the same Info.plist without them)" \
      || bad "ED3: checkReleaseUrls and the debug link: clean rc=$rc_clean, URL type rc=$rc_plist, KELIVER_DEBUG_LINK rc=$rc_env"
    # Which App Transport Security settings a release takes, case by case (it puts HostConfig.kt back as it is now).
    bash "$ROOT/scripts/keliver-ios-release-ats-check.sh" "$H" "$DISP" > "$DISP/release-ats-cases.log" 2>&1; rc=$?
    [ "$rc" = 0 ] && ok "$(tail -1 "$DISP/release-ats-cases.log")" \
      || bad "checkReleaseUrls and App Transport Security (rc=$rc): $(grep FAIL "$DISP/release-ats-cases.log" | head -3 | tr '\n' ' ')"
    # The debug key: a release framework does not contain it, a debug one does. HostConfig.kt still
    # has the https:// servers here. The app's key is in both, so the search sees keys.
    sed -i.bak "s/^internal const val PORTAL_DEBUG_PUBLIC_KEY_HEX: String = \"\"$/internal const val PORTAL_DEBUG_PUBLIC_KEY_HEX: String = \"$(tr -d '[:space:]' < "$OTHER")\"/" "$K/HostConfig.kt" && rm -f "$K/HostConfig.kt.bak"
    ( cd "$APP" && env SRCROOT="$DISP" INFOPLIST_FILE=clean-info.plist ./gradlew --console=plain -p host-ios \
        linkReleaseFrameworkIosSimulatorArm64 linkDebugFrameworkIosSimulatorArm64 > "$DISP/debugkey-link.log" 2>&1 ); rc=$?
    fws="$H/build/bin/iosSimulatorArm64"
    # Kotlin/Native keeps a string as UTF-16: searched for in that form and as ASCII.
    found="$(python3 - "$KEY" "$OTHER" "$fws/releaseFramework/KeliverHost.framework/KeliverHost" "$fws/debugFramework/KeliverHost.framework/KeliverHost" <<'PY'
import sys
keys = [open(p).read().strip().lower() for p in sys.argv[1:3]]
for path in sys.argv[3:5]:
    data = open(path, 'rb').read()
    print(*[int(k.encode('utf-16-le') in data or k.encode('ascii') in data) for k in keys], end=' ')
PY
)"
    [ "$rc" = 0 ] && [ "$found" = "1 0 1 1 " ] \
      && ok "debug key: the release framework does not contain it (it has the app's key); the debug framework has it" \
      || bad "debug key: link rc=$rc, (release app, release debug, debug app, debug debug) = ${found:-none}: $(grep -E 'What went wrong|^e: ' -A2 "$DISP/debugkey-link.log" | head -4 | tr '\n' ' ')"
    # A debug key that is not a key fails the BUILD.
    sed -i.bak 's/PORTAL_DEBUG_PUBLIC_KEY_HEX: String = "[0-9a-f]*"/PORTAL_DEBUG_PUBLIC_KEY_HEX: String = "garbage"/' "$K/HostConfig.kt" && rm -f "$K/HostConfig.kt.bak"
    ( cd "$APP" && ./gradlew --console=plain -p host-ios checkHostConfig > "$DISP/bad-debugkey.log" 2>&1 ); rc=$?
    [ "$rc" != 0 ] && grep -q "PORTAL_DEBUG_PUBLIC_KEY_HEX must be empty or a 64-hex-digit" "$DISP/bad-debugkey.log" \
      && ok "debug key: a malformed one fails the build" || bad "debug key: a malformed one did not fail the build (rc=$rc)"
    cp "$DISP/HostConfig.kt.keep" "$K/HostConfig.kt"
    wired=0
    for link in linkReleaseFrameworkIosArm64 linkReleaseFrameworkIosSimulatorArm64; do
      ( cd "$APP" && ./gradlew --console=plain -p host-ios --dry-run "$link" > "$DISP/wiring-$link.log" 2>&1 )
      grep -q ':checkReleaseUrls SKIPPED' "$DISP/wiring-$link.log" && wired=$((wired+1))
    done
    [ "$wired" = 2 ] && ok "both release framework links (device, simulator) depend on checkReleaseUrls" \
      || bad "checkReleaseUrls is wired to $wired of 2 release links"
    # The lowest sequence is said for every release link: 0 with a warning, any other with what it means.
    ( cd "$APP" && ./gradlew --console=plain -p host-ios sayMinSequence > "$DISP/min-0.log" 2>&1 ); rc=$?
    sed -i.bak 's/^internal const val MIN_SEQUENCE: Long = 0L$/internal const val MIN_SEQUENCE: Long = 42L/' "$K/HostConfig.kt" && rm -f "$K/HostConfig.kt.bak"
    ( cd "$APP" && ./gradlew --console=plain -p host-ios sayMinSequence > "$DISP/min-42.log" 2>&1 ); rc42=$?
    cp "$DISP/HostConfig.kt.keep" "$K/HostConfig.kt"
    [ "$rc" = 0 ] && grep -q '^keliver: this build runs bundles from sequence 0$' "$DISP/min-0.log" && grep -q 'warning: MIN_SEQUENCE is 0 (HostConfig.kt)' "$DISP/min-0.log" \
      && [ "$rc42" = 0 ] && ! grep -q 'MIN_SEQUENCE is 0' "$DISP/min-42.log" \
      && grep -q '^keliver: this build runs bundles from sequence 42; a new install shows no bundle until one at 42 or above is published' "$DISP/min-42.log" \
      && grep -q ':sayMinSequence SKIPPED' "$DISP/wiring-linkReleaseFrameworkIosArm64.log" \
      && ok "a release framework says its lowest sequence, and warns at 0 naming MIN_SEQUENCE" || bad "MIN_SEQUENCE is not said (0: rc=$rc, 42: rc=$rc42)"
    # A key that is not a key fails the BUILD.
    sed -i.bak 's/PORTAL_PUBLIC_KEY_HEX: String = "[0-9a-f]*"/PORTAL_PUBLIC_KEY_HEX: String = "garbage"/' "$K/HostConfig.kt" && rm -f "$K/HostConfig.kt.bak"
    ( cd "$APP" && ./gradlew --console=plain -p host-ios compileKotlinIosSimulatorArm64 > "$DISP/badkey.log" 2>&1 ); rc=$?
    [ "$rc" != 0 ] && grep -q "not a 64-hex-digit Ed25519" "$DISP/badkey.log" \
      && ok "a malformed key in HostConfig.kt fails the build" || bad "a malformed key did not fail the build (rc=$rc)"
    ( cd "$APP" && ./gradlew -p host-ios --stop > /dev/null 2>&1 )
  fi
fi

echo "=== NF2: the Zipline line follows the app's Keliver version (keliver-runtime-line.sh)"
grep -q "^  id 'app.cash.zipline' version '1.22.0'$" "$H/build.gradle" && grep -q "implementation 'app.cash.zipline:zipline:1.22.0'" "$H/build.gradle" \
  && grep -q "id 'org.jetbrains.kotlin.multiplatform' version '2.2.0'" "$H/build.gradle" && ! grep -q 'dev\.keliver\.zipline' "$H/build.gradle" \
  && ok "NF2: a 0.4.1 app's iOS host keeps upstream Zipline 1.22.0 on Kotlin 2.2.0" || bad "NF2: the 0.4.1 app's iOS host changed its Zipline"
APPF="$DISP/demo-fork"; mkdir -p "$APPF/src/jsMain/kotlin/screens"
printf '{ "screensDir": "src/jsMain/kotlin/screens", "appRuntime": { "keliverVersion": "0.5.0", "widgetVersion": 1 } }\n' > "$APPF/keliver.portal.json"
cp "$APP/settings.gradle" "$APPF/"; cp "$APP/src/jsMain/kotlin/screens/home.kt" "$APPF/src/jsMain/kotlin/screens/"
bash "$ROOT/scripts/keliver-app-wrapper.sh" "$APPF"
keliver_require_isolated_store "$DISP" "$APPF" > /dev/null || { echo "isolation guard refused" >&2; exit 2; }
out="$( cd "$APPF" && "$SCAFFOLD" --bundle-server https://bundles.example --public-key-file "$KEY" 2>&1 )"; rc=$?
HF="$APPF/host-ios/build.gradle"
[ "$rc" = 0 ] && grep -q "^  id 'dev.keliver.zipline' version '1.28.0-keliver.3'$" "$HF" \
  && grep -q "implementation 'dev.keliver.zipline:zipline:1.28.0-keliver.3'" "$HF" && grep -q "implementation 'dev.keliver.zipline:zipline-loader:1.28.0-keliver.3'" "$HF" \
  && grep -q "id 'org.jetbrains.kotlin.multiplatform' version '2.4.21'" "$HF" && grep -q "id 'org.jetbrains.compose' version '1.12.2'" "$HF" \
  && grep -q "implementation 'dev.keliver:keliver-treehouse-host:0.5.0'" "$HF" && ! grep -qE "['\"]app\.cash\.zipline['\":]" "$HF" \
  && ok "NF2: an app on 0.5.0 gets an iOS host on Keliver's Zipline fork (plugin dev.keliver.zipline, its libraries), Kotlin 2.4.21, Compose 1.12.2" \
  || bad "NF2: the iOS host of an app on 0.5.0 (rc=$rc): $(grep -hE 'zipline|kotlin.multiplatform|org.jetbrains.compose' "$HF" 2>/dev/null | tr -s ' ' | tr '\n' '|') $(printf '%s' "$out" | tail -2 | tr '\n' ' ')"
# NF5 H0: the 0.5 line's files (the Android host's): host features handed over, the back gate
# passed through, and that line's declaration of the host features.
KF="$APPF/host-ios/src/iosMain/kotlin/com/example/demo/host/KeliverLine.kt"
[ -n "$PH" ] && sed -e 's/@@PACKAGE@@/com.example.demo.host/' -e 's/@@OWNS_COIL_SINGLETON@@/true/' "$PH/src/line-0.5/kotlin/KeliverLine.kt" | cmp -s - "$KF" \
  && grep -q '^internal const val KELIVER_LINE = "0.5"$' "$KF" && grep -q '    get() = HostFeatures.declaredWith(httpBound)' "$KF" \
  && grep -q '  val spec = object : KeliverSpec<PortalPresenter>(httpBound = http != null) {' "${KF%/*}/MainViewController.kt" \
  && sed 's/@@PACKAGE@@/com.example.demo.host/' "$PH/src/line-0.5/kotlin/HostFeatures.kt" | cmp -s - "$APPF/host-ios/src/commonMain/kotlin/com/example/demo/host/HostFeatures.kt" \
  && ok "NF5 H0: an app on 0.5.0 gets the 0.5 line's KeliverLine.kt and HostFeatures.kt in its iOS host" \
  || bad "NF5 H0: the iOS host's KeliverLine.kt or HostFeatures.kt of an app on 0.5.0"
# C9: the 0.5 line's release framework is optimized for size, in both kinds of host (E5 below); the 0.4 line's manifests show it has no such line.
small_line() { grep -qxF "      if (buildType == org.jetbrains.kotlin.gradle.plugin.mpp.NativeBuildType.RELEASE) binaryOption('smallBinary', 'true')" "$1"; }
link_heap() { grep -qxF 'org.gradle.jvmargs=-Xmx6g' "$1/gradle.properties"; }
link_heap "$(dirname "$HF")" && ok "C9: a 0.5 iOS host links with 6 GB" || bad "C9: the heap in the 0.5 iOS host's gradle.properties"
small_line "$HF" && ok "C9: a 0.5 iOS host's release framework is built with smallBinary" || bad "C9: no smallBinary line in the 0.5 iOS host's build.gradle"
# An embedded iOS host leaves the app's own Coil image loader alone, as the Android one does; nothing else of its Kotlin differs.
EX5="$DISP/existing-ios-0.5"; mkdir -p "$EX5/MyApp.xcodeproj"; printf 'PRODUCT_NAME = "MyApp";\n' > "$EX5/MyApp.xcodeproj/project.pbxproj"
out="$( cd "$APPF" && "$SCAFFOLD" --embed --into "$EX5" --bundle-server https://bundles.example --public-key-file "$KEY" 2>&1 )"; rc=$?
E5="$EX5/keliver-host-ios"
link_heap "$E5" && ok "C9: an embedded one too (6 GB)" || bad "C9: the heap in the embedded 0.5 iOS host's gradle.properties"
small_line "$E5/build.gradle" && ok "C9: an embedded one too" || bad "C9: no smallBinary line in the embedded 0.5 iOS host's build.gradle"
[ "$rc" = 0 ] && grep -q '^private val OWNS_COIL_SINGLETON: Boolean = false$' "$E5/src/iosMain/kotlin/com/example/demo/host/KeliverLine.kt" \
  && [ "$(diff -r "$APPF/host-ios/src" "$E5/src" | grep '^[<>]')" = "$(printf '< private val OWNS_COIL_SINGLETON: Boolean = true\n> private val OWNS_COIL_SINGLETON: Boolean = false')" ] \
  && ok "an iOS --embed host on 0.5.0 leaves the app's Coil singleton alone, and is otherwise the standalone host's Kotlin" \
  || bad "the Coil singleton of an iOS --embed host on 0.5.0 (rc=$rc): $(diff -r "$APPF/host-ios/src" "$E5/src" 2>&1 | head -6 | tr '\n' ' ')"
# The guest's images: a loader of the host's own with Keliver's limits; the app's own is shared only when Keliver.shareAppImageLoader says so.
MV="$E5/src/iosMain/kotlin/com/example/demo/host/MainViewController.kt"
grep -q '^      lineGuestImageLoader(PlatformContext.INSTANCE, shareAppImageLoader, origins, debugBinary) { log(it) }$' "$MV" \
  && grep -q '^      val origins = guestImageOriginList(imageOrigins, requestPolicy?.origin, bundleServerSetting().first) {$' "$MV" \
  && grep -q '^  private val images = GuestImageLoaderSlot($' "$MV" && grep -q '^  private fun clearImages(): Boolean = runCatching { images.clear() }' "$MV" \
  && ! grep -q 'imageLoader?.run\|by lazy {$' <(grep -A2 'fun clearImages' "$MV") \
  && grep -q '^  public var imageOrigins: ImageOrigins? = null$' "$MV" && [ -f "$E5/src/commonMain/kotlin/com/example/demo/host/GuestImageOrigins.kt" ] \
  && [ -f "$E5/src/jvmTest/kotlin/com/example/demo/host/GuestImageOriginsTest.kt" ] && [ -f "$E5/src/iosTest/kotlin/com/example/demo/host/GuestImageLoadIosTest.kt" ] \
  && grep -q '^  public var shareAppImageLoader: Boolean = false$' "$MV" && ! grep -q 'ImageLoader.Builder\|KtorNetworkFetcherFactory' "$MV" \
  && ok "the guest's images load through the iOS host's own limited loader with the image origins (imageOrigins, following requestPolicy), made at the first screen and never by a wipe, or the app's when shareAppImageLoader is set" \
  || bad "the image loader of an iOS host on 0.5.0: $(grep -n 'mageLoader' "$MV" | tr '\n' '|')"
grep -q '^## Images' "$E5/EMBED.md" && grep -q 'shareAppImageLoader' "$E5/EMBED.md" && grep -q '^## Not covered here' "$E5/EMBED.md" && ! grep -q '@@' "$E5/EMBED.md" \
  && ok "its EMBED.md says what the app's image loader must do" || bad "EMBED.md of an iOS --embed host on 0.5.0 says nothing of images"
# MS4-14b: the same Material 3 theme (system appearance; no dynamic colour on iOS: the iOS platform file answers null) and the
# material3 dependency it compiles against.
[ -n "$PH" ] && grep -q '^internal fun KeliverTheme(content: @Composable () -> Unit) {$' "$KF" && grep -q 'isSystemInDarkTheme()' "$KF" \
  && grep -q '^private const val DYNAMIC_COLOR: Boolean = false$' "$KF" && grep -q '^  KeliverTheme {$' "$KF" \
  && sed 's/@@PACKAGE@@/com.example.demo.host/' "$PH/src/line-0.5/ios/KeliverPlatformTheme.kt" | cmp -s - "${KF%/*}/KeliverPlatformTheme.kt" \
  && grep -q 'platformDynamicColorScheme(dark: Boolean): ColorScheme? = null' "${KF%/*}/KeliverPlatformTheme.kt" \
  && grep -q "implementation 'org.jetbrains.compose.material3:material3:" "$HF" \
  && ok "MS4-14b: an app on 0.5.0 gets the Material 3 theme in its iOS host (system appearance), its iOS platform file and material3" \
  || bad "MS4-14b: the iOS host's Material 3 theme, KeliverPlatformTheme.kt or the material3 dependency of an app on 0.5.0"
# NF5 A5: the 0.5 line's edits to the iOS host's MainViewController.kt (src/line-0.5/patches/*.edits, keliver-line-edits.py): the cached
# first frame's calls in the start (mode, lookup, loaded release, stop), session() beside a deprecated discardPrefetched(), the loading
# screen's frame and the route; every one a no-op while HostFeatures.cachedFrames is off. The 0.4 line's file is byte for byte (below).
MV="${KF%/*}/MainViewController.kt"
[ -n "$PH" ] && grep -q '^    KeliverCachedFrames.beginStart()$' "$MV" \
  && grep -q 'KeliverCachedFrames.startChosen($' "$MV" && grep -q 'belowFloor = HostFeatures.cachedFrames && cachedBelowFloor(recordedSequence(trust), floor()),$' "$MV" && grep -q 'if (Keliver.showsDeveloperText) log("cachedFrame: $it")' "$MV" \
  && grep -q 'else -> KeliverCachedFrames.lookupNamed(answer.manifestSha256)' "$MV" \
  && grep -q 'KeliverCachedFrames.codeLoaded(release.sequence, sha256, release.moduleDigest)' "$MV" \
  && grep -q 'if (manifestUrl == null) KeliverCachedFrames.codeLoadedFromCache(release.sequence, release.moduleDigest)' "$MV" \
  && grep -q 'KeliverCachedFrames.loadFailed()' "$MV" && grep -q '^  public fun session(id: String?) {$' "$MV" \
  && grep -q 'KeliverCachedFrames.session(id, frameStore)' "$MV" && ! grep -q 'ReplaceWith' "$MV" \
  && grep -B8 '^  public fun discardPrefetched() {$' "$MV" | grepq -q '^  @Deprecated($' \
  && grep -q 'KeliverLoadingFrame(frameWidgets, route?.encode())' "$MV" && grep -q 'route = route?.encode(),' "$MV" \
  && grep -q 'Keliver.shared.session(id: userId)' "$APPF/host-ios/iosApp/iOSApp.swift" && ! grep -q 'Keliver.shared.discardPrefetched()' "$APPF/host-ios/iosApp/iOSApp.swift" \
  && sed 's/@@PACKAGE@@/com.example.demo.host/' "$PH/src/line-0.5/ios/KeliverPlatformFrames.kt" | cmp -s - "${KF%/*}/KeliverPlatformFrames.kt" \
  && ok "NF5 A5: an app on 0.5.0 gets the cached first frame's calls in its iOS start, session() with a deprecated discardPrefetched(), the loading screen's frame, the route's key and its iOS platform file (off as shipped)" \
  || bad "NF5 A5: the iOS host's MainViewController.kt edits or KeliverPlatformFrames.kt of an app on 0.5.0"
# The 0.5 line's services, as in the Android host: HostHttp level 2 and HostStorage over the guest's own database.
[ -n "$PH" ] && grep -q '^    request.servingRefusal(maxBodyBytes)?.let { refused(it) }$' "${KF%/*}/IosHttp.kt" \
  && grep -q '^    val answer = sendForAnswer(session, call, maxBodyBytes, counter)$' "${KF%/*}/IosHttp.kt" && grep -q '^    return request.responseOf($' "${KF%/*}/IosHttp.kt" \
  && grep -q '^    request.level > 1 -> ' "${KF%/*}/HostPrefetch.kt" \
  && grep -q 'zipline.bind<HostHttpProvider>(dev.keliver.http.HOST_HTTP_SERVICE, EraHostHttp(http, era))' "$MV" \
  && grep -q 'zipline.bind<dev.keliver.storage.HostStorage>(dev.keliver.storage.HOST_STORAGE_SERVICE, SqlHostStorage(guestSql))' "$MV" \
  && sed 's/@@PACKAGE@@/com.example.demo.host/' "$PH/src/line-0.5/kotlin/SqlHostStorage.kt" | cmp -s - "${KF%/*}/SqlHostStorage.kt" \
  && sed 's/@@PACKAGE@@/com.example.demo.host/' "$PH/src/line-0.5/ios/KeliverHostHttpAnswer.kt" | cmp -s - "${KF%/*}/KeliverHostHttpAnswer.kt" \
  && grep -q "implementation 'dev.keliver:keliver-storage:0.5.0'" "$HF" \
  && [ -f "$APPF/host-ios/src/iosTest/kotlin/com/example/demo/host/UrlSessionHostHttpLevel2Test.kt" ] \
  && ! grep -q 'HostStorage\|HOST_HTTP_CAPABILITY_2' "$H/src/iosMain/kotlin/com/example/demo/host/MainViewController.kt" \
  && [ ! -e "$H/src/iosMain/kotlin/com/example/demo/host/SqlHostStorage.kt" ] \
  && ok "HTTP and storage: an app on 0.5.0 gets HostHttp level 2 (bytes, repeated names, the size limit) and HostStorage in its database in its iOS host; the 0.4 line has neither" \
  || bad "HTTP and storage: the 0.5 line's IosHttp.kt edits, KeliverHostHttpAnswer.kt, SqlHostStorage.kt, their bindings or their test, for an app on 0.5.0"
# A start does not wait for a slow server, as in the Android host: the stored release shows after SHOW_STORED_AFTER_MILLIS.
early=0
for f in EarlyStart.kt GatedHostSqlDriver.kt; do
  sed 's/@@PACKAGE@@/com.example.demo.host/' "$PH/src/line-0.5/kotlin/$f" | cmp -s - "${KF%/*}/$f" && [ ! -e "$H/src/iosMain/kotlin/com/example/demo/host/$f" ] && early=$((early+1))
done
[ -n "$PH" ] && [ "$early" = 2 ] && grep -q '^    showStoredInTime(steps, SHOW_STORED_AFTER_MILLIS, storedLoaded, Keliver.screenOnShow) {' "$MV" \
  && grep -q 'mayShowStoredEarly(policy.policy, choice.mode, cached = true, crashRollback = rollbackWhy != null || unfinished)' "$MV" \
  && [ "$(grep -c '^      *gateDatabase = ' "$MV")" = 2 ] && grep -q 'if (gateDatabase) GatedHostSqlDriver(shared.sql, fence.calls) else shared.sql' "$MV" \
  && ok "early start: an app on 0.5.0 shows its stored release after 3 s in its iOS host, and a release that has not shown reaches no database; the 0.4 line has neither" \
  || bad "early start: EarlyStart.kt, GatedHostSqlDriver.kt or their use in the iOS host of an app on 0.5.0"
# What a start does with the stored releases, as in the Android host. CrashRollback.kt is in the shared source set here, and gets the
# line's edits there: a release that loaded late keeps its manifest (crashLate), too.
KR="$APPF/host-ios/src/commonMain/kotlin/com/example/demo/host/CrashRollback.kt"
[ -n "$PH" ] && grep -A3 '^    if (!progress.endsTheLoad(manifestUrl)) {$' "$MV" | grepq -q '^      return$' \
  && grep -q '^  fun endsTheLoad(manifestUrl: String?): Boolean = manifestUrl != null || modules >= 0$' "$KR" && grep -q 'crashLate-' "$KR" \
  && [ -f "$APPF/host-ios/src/iosTest/kotlin/com/example/demo/host/StoredCopyListenerTest.kt" ] \
  && grep -q '^    } else if (fellBackToKept(reason, step)) {$' "$MV" && grep -q 'keptForEngine(crash.fallBackTo(floor(), recorded), hostEngine, hostAudience)' "$MV" \
  && grep -q '^  fun fallBackTo(floor: Long, recorded: Long?): KeptBundle? =$' "$KR" \
  && grep -q 'storedIsTheNamed(answer.sequence, floor(), storedOutcome, handedOver)' "$MV" && grep -q '^      onHeldSequence = { handedOver = it },$' "$MV" \
  && grep -q 'if (hold.active) onHeldSequence?.invoke(sequence)$' "$MV" \
  && grep -q 'alreadyRuns(latest.manifestUrl == s.manifestUrls.value, s.fromCache, running.sequence.takeIf { it >= 0 }, sequence)) {$' "$MV" \
  && ! grep -rq 'endsTheLoad\|fallBackTo\|storedIsTheNamed\|alreadyRuns\|crashLate' "$H/src" \
  && ok "stored releases: the iOS host of an app on 0.5.0 goes on after one that cannot be used, falls back to the kept one during crash rollback, and does not take an older one for the named one; the 0.4 line's files have none of it" \
  || bad "stored releases: endsTheLoad, fallBackTo, storedIsTheNamed, alreadyRuns, their use, crashLate or the test, in the iOS host of an app on 0.5.0"
# wipeGuestData(), for a sign-out, as in the Android host.
[ -n "$PH" ] && sed 's/@@PACKAGE@@/com.example.demo.host/' "$PH/src/line-0.5/kotlin/GuestWipe.kt" | cmp -s - "${KF%/*}/GuestWipe.kt" \
  && [ -f "$APPF/host-ios/src/iosTest/kotlin/com/example/demo/host/GuestWipeIosTest.kt" ] && grep -q '^  public suspend fun wipeGuestData(): Boolean = ' "$MV" \
  && grep -q '^      val guestSql = EraSqlDriver(sql, era)$' "$MV" && grep -q '^    val ours = EraDispatcher(Dispatchers.Main, era)$' "$MV" \
  && grep -q 'startAfterWipe(storedSequence, floor(), .*, ranSequence, keptOne?.sequence)' "$MV" && grep -q ' kept = fromKept, parts = shared,$' "$MV" \
  && grep -q '^internal fun deleteGuestDatabase(' "${KF%/*}/IosSqlHost.kt" \
  && grep -A1 '^      removeObjectForKey("keliver.$GUEST_WIPE_DATABASE_GONE")$' "$MV" | grepq -q '^      setBool(true, forKey = "keliver.$GUEST_WIPE_UNFINISHED")$' \
  && ! grep -rq 'wipeGuestData' "$H/src/iosMain" && [ ! -e "$H/src/iosMain/kotlin/com/example/demo/host/GuestWipe.kt" ] \
  && ok "sign-out: the iOS host of an app on 0.5.0 has wipeGuestData(), with a test of it; the 0.4 line does not" \
  || bad "sign-out: GuestWipe.kt, its use in MainViewController.kt or IosSqlHost.kt, or its test, in the iOS host of an app on 0.5.0"
# The cover for the app switcher: one setting, off, and every Keliver screen counts for its window.
[ -n "$PH" ] && sed 's/@@PACKAGE@@/com.example.demo.host/' "$PH/src/line-0.5/ios/KeliverHideContent.kt" | cmp -s - "${KF%/*}/KeliverHideContent.kt" \
  && [ -f "$APPF/host-ios/src/iosTest/kotlin/com/example/demo/host/HideContentIosTest.kt" ] && grep -q '^  public var hideContent: Boolean$' "$MV" \
  && grep -q '^  private val contentCover = ContentCover()$' "$MV" && grep -q '^      contentCover.screenMade(it)$' "$MV" \
  && ! grep -rq 'hideContent' "$H/src/iosMain" && [ ! -e "$H/src/iosMain/kotlin/com/example/demo/host/KeliverHideContent.kt" ] \
  && ok "hidden content: the iOS host of an app on 0.5.0 can cover its screens in the app switcher (hideContent, off by default); the 0.4 line has no such setting" \
  || bad "hidden content: KeliverHideContent.kt, its use in MainViewController.kt, or its test, in the iOS host of an app on 0.5.0"
# The app's stricter connection to the bundle server, as in the Android host: the lookup, the manifests, the modules and live updates.
bundlehttp=0
for f in kotlin/BundleHttpRules.kt ios/KeliverBundleHttp.kt ios/CertificateKey.kt; do
  sed 's/@@PACKAGE@@/com.example.demo.host/' "$PH/src/line-0.5/$f" | cmp -s - "${KF%/*}/${f#*/}" && [ ! -e "$H/src/iosMain/kotlin/com/example/demo/host/${f#*/}" ] && bundlehttp=$((bundlehttp+1))
done
[ -n "$PH" ] && [ "$bundlehttp" = 3 ] && [ -f "$APPF/host-ios/src/iosTest/kotlin/com/example/demo/host/BundleHttpIosTest.kt" ] \
  && [ "$(grep -c 'access = Keliver.bundleAccess(server.base))' "$MV")" = 2 ] \
  && grep -q 'NSURLSessionZiplineHttpClient(access = Keliver.bundleAccess(manifestUrl))' "$MV" && grep -q 'readBundleEvents(url, bundleAccess(base), ' "$MV" \
  && ok "bundle server: an app on 0.5.0 can pin its keys, show a certificate and add headers in its iOS host (Keliver.bundleHttp); the 0.4 line has no such setting" \
  || bad "bundle server: KeliverBundleHttp.kt, BundleHttpRules.kt, CertificateKey.kt, their use or their test, for an app on 0.5.0"
# HostHttp level 3, as in the Android host: how far a request is, for a guest that asks, and a held app's waits for its gate.
[ -n "$PH" ] && grep -q '^    listener.reporting { counter -> guestExchange(request, counter) }$' "${KF%/*}/IosHttp.kt" \
  && grep -q '^      return delegate.executeWithProgress(request, listener)$' "${KF%/*}/CallGates.kt" \
  && grep -q '^    "keliver.hostHttp@3",$' "$APPF/host-ios/src/commonMain/kotlin/com/example/demo/host/HostFeatures.kt" \
  && [ -f "$APPF/host-ios/src/iosTest/kotlin/com/example/demo/host/UrlSessionHostHttpProgressTest.kt" ] \
  && ! grep -rq 'executeWithProgress\|hostHttp@3' "$H/src" \
  && ok "HTTP progress: an app on 0.5.0 gets HostHttp level 3 in its iOS host, through a held app's gate too, and its test; the 0.4 line has none of it" \
  || bad "HTTP progress: the 0.5 line's IosHttp.kt or CallGates.kt edits, its HostFeatures.kt or the test, for an app on 0.5.0"
# C16: the timing set takes the guest's composed() and splits a frame's lead with it, as in the Android host.
TS="$APPF/host-ios/src/timing/kotlin/com/example/demo/host"
[ -n "$PH" ] && grep -A8 '^public interface KeliverTrace : ZiplineService {$' "$TS/KeliverTiming.kt" | grepq -q '^  fun composed()$' \
  && grep -q '^    override fun composed() {$' "$TS/KeliverTiming.kt" && grep -q '^      opening = Composition(timingNanos())$' "$TS/KeliverTiming.kt" \
  && grep -q '^internal class Composition(' "$TS/KeliverFrames.kt" && grep -q 'CACurrentMediaTime() \* 1_000_000_000.0' "$TS/KeliverTimingClock.kt" \
  && ! grep -rq 'composed\|timingNanos\|Composition' "$APPF/host-ios/src/notiming" \
  && ! grep -q 'fun composed\|Composition(' "$H/src/timing/kotlin/com/example/demo/host/KeliverTiming.kt" \
  && ok "C16: the timing marks of an app on 0.5.0 tell the guest's composition from its encoding in its iOS host (Debug and Benchmark only); the 0.4 line's do not" \
  || bad "C16: the 0.5 line's edits to the iOS host's KeliverTiming.kt or KeliverFrames.kt, or their clock, for an app on 0.5.0"
# A screen opened without a route can close itself; one that iOS has no way to close (an app's root) says so once.
[ -n "$PH" ] && grep -qF 'app.launchRoute(route?.encode().orEmpty(), ScreenHost(close))' "$MV" && ! grep -q 'route == null ||' "$MV" \
  && grep -qF 'if (shownBy?.get()?.let(::closeShown) == false && !told) {' "$MV" && grep -q '^    return shown != null$' "$MV" \
  && grep -q 'route == null ||' "$H/src/iosMain/kotlin/com/example/demo/host/MainViewController.kt" \
  && ok "close: on 0.5.0 a screen without a route can close itself in the iOS host, and a root screen says once that it stays; the 0.4 line calls launch() as before" \
  || bad "close: the iOS host of an app on 0.5.0 does not give a screen without a route its close"
# A screen's saved state: the log says when it was not saved (every build) and, for a developer, why it was not restored.
[ -n "$PH" ] && grep -q "^  override fun guestStateNotSaved(reason: String) = log(\"a screen's state was not saved: " "$MV" \
  && grep -A1 '^  override fun guestStateNotRestored(reason: String) {$' "$MV" | grepq -q 'if (Keliver.showsDeveloperText) log(' \
  && ok "an app on 0.5.0 logs on iOS what a screen did not save, and to a developer why a state was not restored" \
  || bad "the iOS host's log lines for a screen's saved state, for an app on 0.5.0"
# MS4-32 slice 2 (D1, D4): the iOS host is the generated root too: the generated libraries in iosMain, the ones HostFeatures.kt
# reads (the shared source set, which also compiles for the JVM target) in a commonMain block, the levels in commonMain, the
# renderers in iosMain; pickers and overlays are the "no-" files without the flags.
ID="$APPF/host-ios/src/iosMain/kotlin/com/example/demo/host"; CD="$APPF/host-ios/src/commonMain/kotlin/com/example/demo/host"
sub05() { sed 's/@@PACKAGE@@/com.example.demo.host/' "$PH/src/line-0.5/groups/$1"; }
[ -n "$PH" ] && grep -q "implementation 'dev.keliver:keliver-compose-root-composeui:0.5.0'" "$HF" \
  && grep -q "implementation 'dev.keliver:keliver-compose-root-protocol-host:0.5.0'" "$HF" \
  && grep -q "implementation 'dev.keliver:keliver-compose-icons-core-composeui:0.5.0'" "$HF" \
  && grep -q '^    commonMain {$' "$HF" && grep -q "implementation 'dev.keliver:keliver-compose-core-composeui:0.5.0'" "$HF" \
  && ! grep -q 'keliver-material' "$HF" && ! grep -q 'pickers-composeui\|overlays-composeui' "$HF" \
  && sub05 no-pickers.kt | cmp -s - "$ID/PickersGroup.kt" && sub05 no-pickers-level.kt | cmp -s - "$CD/PickersLevel.kt" \
  && sub05 no-overlays.kt | cmp -s - "$ID/OverlaysGroup.kt" && sub05 no-overlays-level.kt | cmp -s - "$CD/OverlaysLevel.kt" \
  && sed 's/@@PACKAGE@@/com.example.demo.host/' "$PH/src/line-0.5/test/kotlin/HostFeaturesTest.kt" | cmp -s - "$APPF/host-ios/src/jvmTest/kotlin/com/example/demo/host/HostFeaturesTest.kt" \
  && ok "MS4-32: an app on 0.5.0 gets the generated root in its iOS host (core, coil, values, icons-core; no pickers, no overlays, no keliver-material)" \
  || bad "MS4-32: the generated iOS host of an app on 0.5.0: $(grep -hE 'keliver-compose|commonMain' "$HF" 2>/dev/null | tr -s ' ' | tr '\n' '|')"
# The host's look and the status bar's icons; what the guest says of them needs libraries of 0.5.1, so this app gets the "no-" files.
sub05 no-guest-bars.kt | cmp -s - "$ID/GuestBarsGroup.kt" && sub05 no-guest-bars-level.kt | cmp -s - "$CD/GuestBarsLevel.kt" \
  && grep -qx 'internal const val HOST_LOOK: String = ""' "$ID/HostConfig.kt" && grep -q "def look = configValue('HOST_LOOK')" "$HF" \
  && sub05 ../ios/KeliverSystemBars.kt | cmp -s - "$ID/KeliverSystemBars.kt" && [ -f "$APPF/host-ios/src/iosTest/kotlin/com/example/demo/host/SystemBarsIosTest.kt" ] \
  && grep -q '^  ): UIViewController = keliverScreenController(look, { systemBarIcons }) {$' "$MV" \
  && ! grep -rq 'HOST_LOOK\|KeliverLook' "$APP/host-ios/build.gradle" "$APP/host-ios/src" \
  && ok "look and system bars: an app on 0.5.0 gets HOST_LOOK and the status bar's icons, without the 0.5.1 API; the 0.4 host has neither" \
  || bad "look and system bars: the iOS host of an app on 0.5.0"
# A link's query keys that the app does not allow are named in a debug build's log (src/line-0.5/patches/KeliverRoute.kt.edits).
grep -qx '      sayLeftOut(leftOut)' "$CD/KeliverRoute.kt" && ! grep -rq 'sayLeftOut' "$APP/host-ios/src" \
  && sed 's/@@PACKAGE@@/com.example.demo.host/' "$PH/src/line-0.5/test/kotlin/KeliverRouteKeysTest.kt" | cmp -s - "$APPF/host-ios/src/jvmTest/kotlin/com/example/demo/host/KeliverRouteKeysTest.kt" \
  && ok "route keys: the 0.5 iOS host names the query keys it leaves out, with the test; the 0.4 host is as it was" \
  || bad "route keys: KeliverRoute.kt or its test in the 0.5 iOS host"
[ "$(grep -c 'MessageScreen(platformLoadingLabel(), null' "$MV")" = 2 ] && ! grep -q 'MessageScreen("Loading…"' "$MV" \
  && [ "$(grep -c "implementation 'dev.keliver:keliver-widget-composeui:0.5.0'" "$HF")" = 2 ] \
  && ok "accessibility: an app on 0.5.0 gets the translated label on its iOS loading screen" \
  || bad "accessibility: the iOS loading screen's label, or the swap's widget-composeui dependency, for an app on 0.5.0"
IH="$APPF/host-ios/src/iosMain/kotlin/com/example/demo/host"
grep -qx 'internal const val PAD_ROOT: Boolean = false' "$IH/HostConfig.kt" \
  && grep -q 'public fun viewController(safeArea: Boolean = PAD_ROOT): UIViewController' "$IH/MainViewController.kt" \
  && grep -q 'if (safeArea || HOST_SCREENS_KEEP_CLEAR)' "$IH/MainViewController.kt" \
  && ok "edge to edge: an app on 0.5.0 gets an iOS host with no root padding, the PAD_ROOT switch and padded host screens" \
  || bad "edge to edge: the generated iOS host of an app on 0.5.0"
# The lowest sequence starts at 1 on this line, and a release framework at 0 needs the opt-out; the 0.4 host is as it was.
grep -qx 'internal const val MIN_SEQUENCE: Long = 1L' "$IH/HostConfig.kt" && grep -qx 'internal const val ALLOW_ANY_SEQUENCE: Boolean = false' "$IH/HostConfig.kt" \
  && grep -q "if (!lowest && !anySequence) {" "$HF" && ! grep -rq 'ALLOW_ANY_SEQUENCE' "$APP/host-ios/build.gradle" "$APP/host-ios/src" \
  && ok "lowest sequence: the iOS host of an app on 0.5.0 starts at 1 and its release framework refuses 0 without ALLOW_ANY_SEQUENCE" \
  || bad "lowest sequence: the generated iOS host of an app on 0.5.0"
# The app's own name (keliver.app): rootProject.name here, as keliver.portal.json sets no appName; the 0.4 host carries none.
PROJECT="$(sed -n "s/^rootProject\.name = '\(.*\)'.*/\1/p" "$APPF/settings.gradle")"
[ -n "$PROJECT" ] && grep -qx "internal const val APP_NAME: String = \"$PROJECT\"" "$IH/HostConfig.kt" \
  && grep -q 'app = APP_NAME.ifEmpty { null }' "$IH/MainViewController.kt" && grep -q "def appName = configValue('APP_NAME')" "$HF" \
  && ! grep -rqw 'APP_NAME\|def appName' "$APP/host-ios/build.gradle" "$APP/host-ios/src" \
  && ok "signed app: the iOS host of an app on 0.5.0 carries its name ($PROJECT) and checks it; the 0.4 host is as it was" \
  || bad "signed app: the generated iOS host of an app on 0.5.0 (project '$PROJECT')"
# bundles/latest names no manifest hash: only a debug binary asks it. The 0.4 host is as it was.
latest="$(grep -A9 'status == 404' "$IH/MainViewController.kt")"
stop="$(grep -n 'if (!debugBinary) {' <<< "$latest" | cut -d: -f1)"; none="$(grep -n 'return@runCatching null' <<< "$latest" | cut -d: -f1)"
asks="$(grep -n 'return@runCatching legacyLatest(' <<< "$latest" | cut -d: -f1)"
[ -n "$stop" ] && [ -n "$none" ] && [ -n "$asks" ] && [ "$stop" -lt "$none" ] && [ "$none" -lt "$asks" ] && grep -q 'Publish with keliver-publish' <<< "$latest" \
  && grep -A3 'status == 404' "$K/MainViewController.kt" | grepq -q 'return@runCatching legacyLatest(' \
  && ok "no index: the iOS host of an app on 0.5.0 asks bundles/latest in a debug binary only; the 0.4 host is as it was" \
  || bad "no index: the generated iOS host of an app on 0.5.0: $latest"
# Measuring against a portal on this Mac: Xcode's Benchmark configuration, and no other, takes http when every configured
# server is the device's own loopback.
grep -q "def measuring = System.getenv('CONFIGURATION') == 'Benchmark'" "$HF" && ! grep -q 'measuring' "$APP/host-ios/build.gradle" \
  && ok "loopback http: the 0.5 iOS host's release check knows Xcode's Benchmark configuration; the 0.4 host is as it was" \
  || bad "loopback http: the iOS host's release check"
if [ "$BUILD" = 1 ]; then
  # By Gradle: the host's own release check, in a build with nothing else in it.
  LB="$DISP/loopback"; mkdir -p "$LB/iosApp"; : > "$LB/settings.gradle"
  { echo "def hostConfig = file('HostConfig.kt')"
    sed -n "/^def configValue = /,/^}/p" "$HF"
    sed -n "/^def infoPlistFile = /,/^}/p" "$HF"
    # releaseHttpDomains, the Info.plist reader and checkReleaseUrls itself.
    sed -n "/^def releaseHttpDomains = /,/^def sayMinSequence = /{/^def sayMinSequence = /!p;}" "$HF"; } > "$LB/build.gradle"
  lurl() { # <bundle server> <API base> <report URL> [<line put first>]
    { printf '%s\n' "${4:-}"; sed -e "s|\\(const val BUNDLE_SERVER: String = \\)\"[^\"]*\"|\\1\"$1\"|" \
      -e "s|\\(const val API_BASE_URL: String = \\)\"[^\"]*\"|\\1\"$2\"|" -e "s|\\(const val REPORT_URL: String = \\)\"[^\"]*\"|\\1\"$3\"|" "$IH/HostConfig.kt"; } > "$LB/HostConfig.kt"
  }
  plist() { # <entry of NSAppTransportSecurity>...: none, no ATS key at all
    { echo '<plist version="1.0"><dict>'
      if [ $# -gt 0 ]; then echo '<key>NSAppTransportSecurity</key><dict>'; printf '%s\n' "$@"; echo '</dict>'; fi
      echo '</dict></plist>'; } > "$LB/iosApp/Info.plist"
  }
  domain() { printf '<key>%s</key>\n<dict>\n\t<key>NSExceptionAllowsInsecureHTTPLoads</key>\n\t<true/>\n</dict>' "$1"; }
  domains() { printf '<key>NSExceptionDomains</key><dict>'; for d; do domain "$d"; done; printf '</dict>'; }
  check() { # <configuration>
    ( cd "$APP" && env SRCROOT="$LB" INFOPLIST_FILE=iosApp/Info.plist CONFIGURATION="$1" ./gradlew --console=plain -p "$LB" checkReleaseUrls ) > "$DISP/loopback.log" 2>&1
  }
  lurl http://localhost:8077 http://127.0.0.1:9000/v1 ''; plist "$(domains localhost 127.0.0.1)"
  check Benchmark && grep -q 'keliver: warning: this Benchmark build is for measuring on this device only' "$DISP/loopback.log" \
    && ok "loopback http, run: Benchmark builds with loopback servers and their two ATS exceptions, and says so" \
    || bad "loopback http, run: Benchmark with loopback servers: $(grep -A2 'What went wrong' "$DISP/loopback.log" | tr '\n' ' ')"
  refused=0
  for configuration in Release Debug BenchmarkRelease benchmark ''; do
    check "$configuration" || { grep -q 'A release build needs https:// servers' "$DISP/loopback.log" && refused=$((refused+1)); }
  done
  [ "$refused" = 5 ] && ok "loopback http, run: Release and every other configuration name (5 cases) refuse them as before" \
    || bad "loopback http, run: $refused of 5 other configurations refused"
  refused=0; total=0
  for server in http://10.0.2.2:8077 http://127.0.0.1.example.com http://localhost.example.com 'http://user@localhost' \
      'http://127.0.0.1@example.com' 'http://localhost:80@example.com' 'http://[::1]:8077'; do
    total=$((total+1)); lurl "$server" '' ''; plist
    check Benchmark || { grep -q 'A release build needs https:// servers' "$DISP/loopback.log" && refused=$((refused+1)); }
  done
  for case in "http://localhost:1|https://api.example.com|" "http://localhost:1||http://reports.example.com" "https://bundles.example.com|http://localhost|"; do
    IFS='|' read -r server api report <<< "$case"; total=$((total+1)); lurl "$server" "$api" "$report"; plist
    check Benchmark || { grep -q 'A release build needs https:// servers' "$DISP/loopback.log" && refused=$((refused+1)); }
  done
  # A commented-out loopback declaration does not stand for the real one.
  total=$((total+1)); lurl http://example.com '' '' '/*
const val BUNDLE_SERVER: String = "http://localhost"
*/'; plist
  check Benchmark || { grep -q 'A release build needs https:// servers' "$DISP/loopback.log" && refused=$((refused+1)); }
  [ "$refused" = "$total" ] && ok "loopback http, run: Benchmark refuses unless EVERY configured server is loopback ($total cases)" \
    || bad "loopback http, run: $refused of $total mixed, remote or look-alike Benchmark cases refused"
  lurl http://localhost:8077 '' ''; refused=0
  for entry in "$(domains localhost example.com)" "$(domains 127.0.0.1.example.com)" '<key>NSAllowsArbitraryLoads</key><true/>' \
      '<key>NSAllowsLocalNetworking</key><true/>' '<key>NSExceptionDomains</key><dict><key>localhost</key><dict><key>NSIncludesSubdomains</key><true/><key>NSExceptionAllowsInsecureHTTPLoads</key><true/></dict></dict>' \
      '<key>NSExceptionDomains</key><dict><key>localhost</key><dict><key>NSExceptionAllowsInsecureHTTPLoads</key><true/><key>NSExceptionMinimumTLSVersion</key><string>TLSv1.0</string></dict></dict>'; do
    plist "$entry"
    check Benchmark || { grep -q 'must not ship App Transport Security exceptions' "$DISP/loopback.log" && refused=$((refused+1)); }
  done
  [ "$refused" = 6 ] && ok "loopback http, run: Benchmark still refuses every other ATS exception (6 cases)" \
    || bad "loopback http, run: $refused of 6 other ATS exceptions refused in Benchmark"
  lurl https://bundles.example.com '' ''; plist "$(domains localhost)"
  check Benchmark; kept=$?; plist; check Benchmark; clean=$?
  [ "$kept $clean" = "1 0" ] && ok "loopback http, run: with https servers Benchmark is as Release: a leftover exception fails, none builds" \
    || bad "loopback http, run: https servers in Benchmark: leftover $kept, clean $clean"
  # By Gradle: the host's own check block, in a build with nothing else in it.
  SEQ="$DISP/min-sequence"; mkdir -p "$SEQ"; : > "$SEQ/settings.gradle"
  { echo "def hostConfig = file('HostConfig.kt')"; echo "def checkHostConfig = tasks.register('checkHostConfig')"
    sed -n "/^def configValue = /,/^}/p" "$HF"
    sed -n "/^def sayMinSequence = /,/^}/p" "$HF"; } > "$SEQ/build.gradle"
  cp "$APPF/host-ios/keliver-development-key.pub" "$SEQ/" 2>/dev/null
  say_sequence() { # <minimum> <any>; this app trusts its development key, allowed here (checked below)
    sed -e "s/ MIN_SEQUENCE: Long = 1L/ MIN_SEQUENCE: Long = $1L/" -e "s/ ALLOW_ANY_SEQUENCE: Boolean = false/ ALLOW_ANY_SEQUENCE: Boolean = $2/" \
      -e "s/ RELEASE_TRUSTS_DEVELOPMENT_KEY: Boolean = false/ RELEASE_TRUSTS_DEVELOPMENT_KEY: Boolean = true/" "$IH/HostConfig.kt" > "$SEQ/HostConfig.kt"
    ( cd "$APP" && ./gradlew --console=plain -p "$SEQ" sayMinSequence ) > "$DISP/say-sequence.log" 2>&1
  }
  say_sequence 1 false; one=$?; grep -q 'warning: MIN_SEQUENCE is still 1' "$DISP/say-sequence.log" || one=warning
  say_sequence 42 false; more=$?; ! grep -q 'warning:' "$DISP/say-sequence.log" || more=warning
  say_sequence 0 false; none=$?; grep -q 'Write `internal const val MIN_SEQUENCE: Long = 1L`' "$DISP/say-sequence.log" || none=message
  say_sequence 0 true; any=$?; grep -q 'warning: MIN_SEQUENCE is 0' "$DISP/say-sequence.log" || any=warning
  [ "$one $more $none $any" = "0 0 1 0" ] \
    && ok "lowest sequence, run: 1 builds and warns, 42 builds, 0 fails, 0 with ALLOW_ANY_SEQUENCE builds and warns" \
    || bad "lowest sequence, run: 1: $one, 42: $more, 0: $none, opt-out: $any"
  say_policy() { # <API base>
    sed -e 's/ MIN_SEQUENCE: Long = 1L/ MIN_SEQUENCE: Long = 42L/' -e "s/ RELEASE_TRUSTS_DEVELOPMENT_KEY: Boolean = false/ RELEASE_TRUSTS_DEVELOPMENT_KEY: Boolean = true/" \
      -e "s|\\(const val API_BASE_URL: String = \\)\"[^\"]*\"|\\1\"$1\"|" "$IH/HostConfig.kt" > "$SEQ/HostConfig.kt"
    ( cd "$APP" && ./gradlew --console=plain -p "$SEQ" sayMinSequence ) > "$DISP/say-sequence.log" 2>&1
  }
  say_policy https://api.example.com/v1; api=$?
  grep -qF 'note: without a requestPolicy (Keliver.shared) a guest may call every path under https://api.example.com/v1' "$DISP/say-sequence.log" || api=note
  say_policy ''; noapi=$?; ! grep -q 'requestPolicy' "$DISP/say-sequence.log" || noapi=note
  [ "$api $noapi" = "0 0" ] && ok "request policy, run: a release build with an API base says what a guest may call without one; with none it says nothing" \
    || bad "request policy, run: with an API base: $api, without: $noapi"
  # A line that is commented out is not read: the real one says false, or 0.
  commented_run() { # <commented line> <sed expression>
    { printf '%s\n' "$1"; sed -e "$2" -e "s/ RELEASE_TRUSTS_DEVELOPMENT_KEY: Boolean = false/ RELEASE_TRUSTS_DEVELOPMENT_KEY: Boolean = true/" "$IH/HostConfig.kt"; } > "$SEQ/HostConfig.kt"
    ( cd "$APP" && ./gradlew --console=plain -p "$SEQ" sayMinSequence ) > "$DISP/say-sequence.log" 2>&1
  }
  commented_run '// const val ALLOW_ANY_SEQUENCE: Boolean = true' 's/ MIN_SEQUENCE: Long = 1L/ MIN_SEQUENCE: Long = 0L/'; any=$?
  commented_run '// internal const val MIN_SEQUENCE: Long = 42L' 's/ MIN_SEQUENCE: Long = 1L/ MIN_SEQUENCE: Long = 0L/'; min=$?
  [ "$any $min" = "1 1" ] && ok "commented-out settings, run: a release build with MIN_SEQUENCE 0 fails beside a commented-out opt-out or minimum" \
    || bad "commented-out settings, run: opt-out: $any, minimum: $min"
  # The development key: the store's key is what this app's host trusts.
  say_key() { # <sed expression>...
    local e=(-e 's/ MIN_SEQUENCE: Long = 1L/ MIN_SEQUENCE: Long = 42L/') x; for x; do e+=(-e "$x"); done
    sed "${e[@]}" "$IH/HostConfig.kt" > "$SEQ/HostConfig.kt"
    ( cd "$APP" && ./gradlew --console=plain -p "$SEQ" sayMinSequence ) > "$DISP/say-sequence.log" 2>&1
  }
  DEV="$(tr -d '[:space:]' < "$KEY")"; PROD="$(tr -d '[:space:]' < "$OTHER")"; UPPER="$(tr a-f A-F <<< "$DEV")"
  own="s/\\( PORTAL_PUBLIC_KEY_HEX: String = \\)\"[^\"]*\"/\\1\"$PROD\"/"
  say_key; trusted=$?; grep -q 'RELEASE_TRUSTS_DEVELOPMENT_KEY: Boolean = true' "$DISP/say-sequence.log" && grep -q -- '--production-key' "$DISP/say-sequence.log" || trusted=message
  say_key 's/ RELEASE_TRUSTS_DEVELOPMENT_KEY: Boolean = false/ RELEASE_TRUSTS_DEVELOPMENT_KEY: Boolean = true/'; allowed=$?
  say_key "$own"; own_key=$?
  say_key "$own" "s/\\( PORTAL_NEXT_PUBLIC_KEY_HEX: String = \\)\"[^\"]*\"/\\1\"$UPPER\"/"; next=$?
  say_key "$own" "s/\\( PORTAL_DEBUG_PUBLIC_KEY_HEX: String = \\)\"[^\"]*\"/\\1\"$PROD\"/"; debug=$?
  say_key 's|^internal const val RELEASE_TRUSTS_DEVELOPMENT_KEY: Boolean = false|// internal const val RELEASE_TRUSTS_DEVELOPMENT_KEY: Boolean = true\
&|'; commented=$?
  [ "$trusted $allowed $own_key $next $debug $commented" = "1 0 0 1 1 1" ] \
    && ok "development key, run: a release build that trusts it fails (as first or next key), unless the setting is true" \
    || bad "development key, run: trusted: $trusted, allowed: $allowed, own key: $own_key, as next: $next, as debug key: $debug, commented: $commented"
fi
# Every read of HostConfig.kt is anchored to the start of a line, so a commented-out one is not read.
for f in "$HF" "$H/build.gradle"; do
  [ "$(grep -c 'hostConfig\.text =~' "$f")" -gt 0 ] && ! grep 'hostConfig\.text =~' "$f" | grepq -qv '(?m)^' \
    && ok "build checks: every pattern over HostConfig.kt starts at a line's start (${f#"$DISP"/})" \
    || bad "build checks: a pattern over HostConfig.kt that reads commented-out lines (${f#"$DISP"/})"
done
for f in "$MV" "$K/MainViewController.kt"; do
  grep -A4 '^private fun raiseFloor' "$f" | grepq -q '^  floorWritten = defaults.synchronize()$' \
    && ok "rollback floor: written through (${f#"$DISP"/})" || bad "rollback floor: raiseFloor does not synchronize (${f#"$DISP"/})"
done
grep -qx 'internal const val FILE_PROTECTION_COMPLETE: Boolean = false' "$IH/HostConfig.kt" \
  && grep -q 'if (FILE_PROTECTION_COMPLETE) NSFileProtectionComplete' "$IH/IosSqlHost.kt" \
  && ! grep -rq 'FILE_PROTECTION_COMPLETE' "$APP/host-ios/src" \
  && ok "file protection: an app on 0.5.0 chooses the class in HostConfig.kt" || bad "file protection: the 0.5 iOS host's setting"
[ "$(cat "$APPF/host-ios/keliver-development-key.pub" 2>/dev/null)" = "$(tr -d '[:space:]' < "$KEY")" ] \
  && grep -qx 'internal const val RELEASE_TRUSTS_DEVELOPMENT_KEY: Boolean = false' "$IH/HostConfig.kt" \
  && [ ! -e "$APP/host-ios/keliver-development-key.pub" ] && ! grep -rq 'RELEASE_TRUSTS_DEVELOPMENT_KEY' "$APP/host-ios/build.gradle" "$APP/host-ios/src" \
  && ok "development key: the 0.5 host records it and does not allow it in a release build; the 0.4 host has neither" \
  || bad "development key: what the 0.5 and 0.4 iOS hosts record"
PI="$H/iosApp/PrivacyInfo.xcprivacy"
grep -q 'NSPrivacyAccessedAPICategoryUserDefaults' "$PI" 2>/dev/null && grep -q 'CA92.1' "$PI" && cmp -s "$PI" "$APPF/host-ios/iosApp/PrivacyInfo.xcprivacy" \
  && { ! command -v plutil >/dev/null || plutil -lint "$PI" >/dev/null; } \
  && ok "privacy manifest: the iOS host app has one, a valid property list" || bad "privacy manifest: iosApp/PrivacyInfo.xcprivacy"
APPR="$DISP/release-dev-key"; mkdir -p "$APPR/src/jsMain/kotlin/screens" "$APPR/ios/MyApp.xcodeproj"
printf 'PRODUCT_NAME = "MyApp";\n' > "$APPR/ios/MyApp.xcodeproj/project.pbxproj"
cp "$APPF/keliver.portal.json" "$APP/settings.gradle" "$APPR/"; cp "$APP/src/jsMain/kotlin/screens/home.kt" "$APPR/src/jsMain/kotlin/screens/"
bash "$ROOT/scripts/keliver-app-wrapper.sh" "$APPR"
keliver_require_isolated_store "$DISP" "$APPR" > /dev/null || { echo "isolation guard refused" >&2; exit 2; }
out="$( cd "$APPR" && "$SCAFFOLD" --bundle-server https://bundles.example --public-key-file "$KEY" 2>&1 )"; rc=$?
[ "$rc" = 0 ] && grep -q "release build fails" <<< "$out" \
  && ok "development key: the scaffolder's warning says the release build fails" || bad "development key: the warning (rc=$rc)"
rm -rf "$APPR/host-ios"
out="$( cd "$APPR" && "$SCAFFOLD" --release-trusts-development-key --bundle-server https://bundles.example --public-key-file "$KEY" 2>&1 )"; rc=$?
out2="$( cd "$APPR" && "$SCAFFOLD" --embed --into "$APPR/ios" --release-trusts-development-key --bundle-server https://bundles.example --public-key-file "$KEY" 2>&1 )"; rc2=$?
allows() { grep -qx 'internal const val RELEASE_TRUSTS_DEVELOPMENT_KEY: Boolean = true' "$1/src/iosMain/kotlin/com/example/demo/host/HostConfig.kt" && [ -f "$1/keliver-development-key.pub" ]; }
[ "$rc $rc2" = "0 0" ] && allows "$APPR/host-ios" && allows "$APPR/ios/keliver-host-ios" && ! grep -q "release build fails" <<< "$out" \
  && ok "--release-trusts-development-key: the standalone and --embed hosts have the setting true" \
  || bad "--release-trusts-development-key (rc=$rc, $rc2): $(printf '%s' "$out" | tail -2 | tr '\n' ' ')"
grep -q 'PrivacyInfo.xcprivacy' "$APPR/ios/keliver-host-ios/EMBED.md" 2>/dev/null \
  && ok "privacy manifest: EMBED.md says what an app adds to its own" || bad "privacy manifest: EMBED.md says nothing of it"
grep -q 'note: without a requestPolicy (Keliver.shared)' "$HF" && ! grep -q 'without a requestPolicy' "$H/build.gradle" \
  && ok "request policy: the 0.5 iOS host says it in a release build; the 0.4 host is as it was" || bad "request policy: the iOS hosts' release builds"
grep -q 'session: NSURLSession = bundleSession' "$IH/IosHttp.kt" && ! grep -q 'NSURLSession.sharedSession' "$IH/IosHttp.kt" \
  && ok "bundle downloads: a session of their own, not the app's shared one" || bad "bundle downloads: IosHttp.kt uses the app's shared session"
grep -qx 'internal const val GUEST_TURN_LIMIT_MILLIS: Long = 10_000L' "$IH/HostConfig.kt" \
  && grep -qx 'internal const val GUEST_MEMORY_LIMIT_BYTES: Long = 268_435_456L' "$IH/HostConfig.kt" \
  && grep -qx '    override val guestTurnLimitMillis get() = GUEST_TURN_LIMIT_MILLIS' "$IH/MainViewController.kt" \
  && grep -qx '    override val guestMemoryLimitBytes get() = GUEST_MEMORY_LIMIT_BYTES' "$IH/MainViewController.kt" \
  && ok "guest limits: the iOS host of an app on 0.5.0 ends a guest after 10 s in one task or at 256 MiB, and both are settings" \
  || bad "guest limits: the generated iOS host of an app on 0.5.0"
grep -qx 'internal const val GUEST_LOG_IN_RELEASE: Boolean = false' "$IH/HostConfig.kt" \
  && grep -qx '      guestPrints = debugBinary || GUEST_LOG_IN_RELEASE,' "$IH/MainViewController.kt" \
  && grep -qx '    if (guestPrints) writeGuestLog(level, message, throwable)' "$IH/MainViewController.kt" \
  && ok "guest prints: the release iOS host of an app on 0.5.0 drops them unless GUEST_LOG_IN_RELEASE is set" \
  || bad "guest prints: the generated iOS host of an app on 0.5.0"
APPG="$DISP/ios-groups"; mkdir -p "$APPG/src/jsMain/kotlin/screens"
cp "$APPF/keliver.portal.json" "$APP/settings.gradle" "$APPG/"; cp "$APP/src/jsMain/kotlin/screens/home.kt" "$APPG/src/jsMain/kotlin/screens/"
bash "$ROOT/scripts/keliver-app-wrapper.sh" "$APPG"
keliver_require_isolated_store "$DISP" "$APPG" > /dev/null || { echo "isolation guard refused" >&2; exit 2; }
out="$( cd "$APPG" && "$SCAFFOLD" --bundle-server https://bundles.example --public-key-file "$KEY" --pickers --overlays 2>&1 )"; rc=$?
GI="$APPG/host-ios/src/iosMain/kotlin/com/example/demo/host"; GC="$APPG/host-ios/src/commonMain/kotlin/com/example/demo/host"
[ "$rc" = 0 ] && [ "$(grep -c 'material3-pickers-composeui:0.5.0' "$APPG/host-ios/build.gradle")" = 2 ] \
  && [ "$(grep -c 'material3-overlays-composeui:0.5.0' "$APPG/host-ios/build.gradle")" = 2 ] \
  && sub05 pickers.kt | cmp -s - "$GI/PickersGroup.kt" && sub05 pickers-level.kt | cmp -s - "$GC/PickersLevel.kt" \
  && sub05 overlays.kt | cmp -s - "$GI/OverlaysGroup.kt" && sub05 overlays-level.kt | cmp -s - "$GC/OverlaysLevel.kt" \
  && ok "MS4-32 (D4): --pickers --overlays ship both optional groups in the iOS host (iosMain and commonMain dependencies, renderers, levels)" \
  || bad "MS4-32 (D4): --pickers --overlays on iOS (rc=$rc): $(printf '%s' "$out" | tail -2 | tr '\n' ' ')"
printf '%s' "$out" | grepq -q '^  cannot show ' && printf '%s' "$out" | grepq -q '^    icons-extended ' \
  && ! printf '%s' "$out" | grepq -qE '^    material3-(overlays|pickers) ' \
  && ok "groups: an iOS host with --pickers --overlays says it cannot show icons-extended, and only that" \
  || bad "groups: what a --pickers --overlays iOS host cannot show: $(printf '%s' "$out" | grep -A4 'cannot show' | tr '\n' ' ')"
# MS4-53 slice 2 (owner decision 7): the host's group set is the editor's, keliver.portal.json's composeGroups.
groups_of() { python3 -c 'import json,sys; print(",".join(json.load(open(sys.argv[1], encoding="utf-8")).get("composeGroups") or ["-"]))' "$1" 2>/dev/null; }
[ "$(groups_of "$APPF/keliver.portal.json")" = "core,coil,values,icons-core" ] \
  && ok "MS4-53: the default iOS host writes the default group set to composeGroups (core, coil, values, icons-core)" \
  || bad "MS4-53: composeGroups after the default iOS host: $(groups_of "$APPF/keliver.portal.json")"
# APPG's file came from APPF, so it already names the default set: kept, with a note that the editor does not offer the extra groups.
[ "$(groups_of "$APPG/keliver.portal.json")" = "core,coil,values,icons-core" ] \
  && printf '%s' "$out" | grepq -q "this host ships material3-pickers, material3-overlays, which composeGroups in keliver.portal.json does not name" \
  && ok "MS4-53: a host with more groups than composeGroups names keeps the file's set and says so" \
  || bad "MS4-53: --pickers --overlays over an existing composeGroups: $(groups_of "$APPG/keliver.portal.json") $(printf '%s' "$out" | grep -i compose | tr '\n' ' ')"
APPP="$DISP/ios-groups-fresh"; mkdir -p "$APPP/src/jsMain/kotlin/screens"
printf '{ "screensDir": "src/jsMain/kotlin/screens", "appRuntime": { "keliverVersion": "0.5.0", "widgetVersion": 1 } }\n' > "$APPP/keliver.portal.json"
cp "$APP/settings.gradle" "$APPP/"; cp "$APP/src/jsMain/kotlin/screens/home.kt" "$APPP/src/jsMain/kotlin/screens/"
bash "$ROOT/scripts/keliver-app-wrapper.sh" "$APPP"
keliver_require_isolated_store "$DISP" "$APPP" > /dev/null || { echo "isolation guard refused" >&2; exit 2; }
out="$( cd "$APPP" && "$SCAFFOLD" --bundle-server https://bundles.example --public-key-file "$KEY" --pickers 2>&1 )"; rc=$?
[ "$rc" = 0 ] && [ "$(groups_of "$APPP/keliver.portal.json")" = "core,coil,values,icons-core,material3-pickers" ] \
  && printf '%s' "$out" | grepq -q 'editor groups    \["core", "coil", "values", "icons-core", "material3-pickers"\] (written' \
  && ok "MS4-53: --pickers writes its group to composeGroups (an app with no group set yet)" \
  || bad "MS4-53: --pickers on a fresh app (rc=$rc): $(groups_of "$APPP/keliver.portal.json") $(printf '%s' "$out" | tail -2 | tr '\n' ' ')"
# A host without a group the file names is refused, and writes nothing (no host, the file unchanged).
APPR="$DISP/ios-groups-refused"; mkdir -p "$APPR/src/jsMain/kotlin/screens"
printf '{ "appRuntime": { "keliverVersion": "0.5.0", "widgetVersion": 1 }, "composeGroups": ["core", "coil", "values", "icons-core", "material3-overlays"] }\n' > "$APPR/keliver.portal.json"
cp "$APPR/keliver.portal.json" "$DISP/ios-groups-refused.json.before"
cp "$APP/settings.gradle" "$APPR/"; cp "$APP/src/jsMain/kotlin/screens/home.kt" "$APPR/src/jsMain/kotlin/screens/"
bash "$ROOT/scripts/keliver-app-wrapper.sh" "$APPR"
keliver_require_isolated_store "$DISP" "$APPR" > /dev/null || { echo "isolation guard refused" >&2; exit 2; }
out="$( cd "$APPR" && "$SCAFFOLD" --bundle-server https://bundles.example --public-key-file "$KEY" 2>&1 )"; rc=$?
[ "$rc" != 0 ] && printf '%s' "$out" | grepq -q "composeGroups in keliver.portal.json names material3-overlays, which this host would not ship" \
  && printf '%s' "$out" | grepq -q "Pass --overlays, or remove them from composeGroups" \
  && [ ! -e "$APPR/host-ios" ] && cmp -s "$DISP/ios-groups-refused.json.before" "$APPR/keliver.portal.json" \
  && ok "MS4-53: an iOS host without a group composeGroups names is refused, and nothing is written" \
  || bad "MS4-53: composeGroups naming overlays, no --overlays (rc=$rc): $(printf '%s' "$out" | tail -2 | tr '\n' ' ')"
# MS4-32 slice 3: an app WITH app components (key 100) gets an iOS host that renders them and declares their level: the app
# root's widget system and protocol (iosMain), the key-100 level (commonMain, with the host features), the composeui and
# root-protocol modules from the app's own build (a composite build). The same detection as the publish target's.
. "$ROOT/scripts/keliver-app-components-fixture.sh"
APPC="$DISP/ios-components"; mkdir -p "$APPC/src/jsMain/kotlin/screens"
cp "$APPF/keliver.portal.json" "$APP/settings.gradle" "$APPC/"; cp "$APP/src/jsMain/kotlin/screens/home.kt" "$APPC/src/jsMain/kotlin/screens/"
keliver_components_fixture "$APPC"
bash "$ROOT/scripts/keliver-app-wrapper.sh" "$APPC"
keliver_require_isolated_store "$DISP" "$APPC" > /dev/null || { echo "isolation guard refused" >&2; exit 2; }
out="$( cd "$APPC" && "$SCAFFOLD" --bundle-server https://bundles.example --public-key-file "$KEY" 2>&1 )"; rc=$?
CI_="$APPC/host-ios/src/iosMain/kotlin/com/example/demo/host"; CC="$APPC/host-ios/src/commonMain/kotlin/com/example/demo/host"; CB="$APPC/host-ios/build.gradle"
[ "$rc" = 0 ] && [ "$(grep -c "implementation 'keliver-app:app-components-host'" "$CB")" = 2 ] && [ "$(grep -c "implementation 'keliver-app:app-components-root-protocol'" "$CB")" = 1 ] \
  && grep -q "^includeBuild('..') {$" "$APPC/host-ios/settings.gradle" \
  && grep -q "substitute module('keliver-app:app-components-root-protocol') using project(':root-protocol-host')" "$APPC/host-ios/settings.gradle" \
  && grep -q '^  return appRootWidgetSystem(imageLoader)$' "$CI_/KeliverLine.kt" && grep -q '^internal val LINE_HOST_PROTOCOL_FACTORY = DemoRootHostProtocol.Factory$' "$CI_/KeliverLine.kt" \
  && grep -q '^internal fun appRootWidgetSystem(imageLoader: ImageLoader?): DemoRootWidgetSystem<@Composable (Modifier) -> Unit> {$' "$CI_/AppComponentsGroup.kt" \
  && grep -q '^    DemoComponents = ComposeUiDemoComponentsWidgetFactory(),$' "$CI_/AppComponentsGroup.kt" \
  && grep -q '^      appComponentsLevels()$' "$CC/HostFeatures.kt" \
  && grep -q '^internal fun appComponentsLevels(): Set<String> = KeliverHostFeatures.compose(AppComponentsApi.KEY, AppComponentsApi.LEVEL)$' "$CC/AppComponentsLevel.kt" \
  && [ ! -e "$CI_/AppComponentsLevel.kt" ] && [ ! -e "$CC/AppComponentsGroup.kt" ] \
  && ok "MS4-32 slice 3: an app with components on 0.5.0 gets its root's widget system (iosMain), the key-100 level (commonMain), and its modules from the app's build (iosMain and commonMain)" \
  || bad "MS4-32 slice 3: the iOS host of an app with components (rc=$rc): $(printf '%s' "$out" | tail -3 | tr '\n' ' ')"
diffs="$(diff -rq "$APPF/host-ios" "$APPC/host-ios" | sed -E 's#^(Only in |Files )##' | grep -vE 'KeliverLine.kt|HostFeatures.kt|AppComponentsGroup.kt|AppComponentsLevel.kt|/build.gradle|/settings.gradle|: (build.gradle|settings.gradle|AppComponents)' || true)"
[ -z "$diffs" ] && ok "MS4-32 slice 3: that iOS host differs from an app-without-components host in the two build files and four Kotlin files only" \
  || bad "MS4-32 slice 3: unexpected differences from the plain iOS host: $(printf '%s' "$diffs" | head -3 | tr '\n' ' ')"
APPC4="$DISP/ios-components-04"; mkdir -p "$APPC4/src/jsMain/kotlin/screens"
cp "$APP/keliver.portal.json" "$APP/settings.gradle" "$APPC4/"; cp "$APP/src/jsMain/kotlin/screens/home.kt" "$APPC4/src/jsMain/kotlin/screens/"
keliver_components_fixture "$APPC4"; bash "$ROOT/scripts/keliver-app-wrapper.sh" "$APPC4"
keliver_require_isolated_store "$DISP" "$APPC4" > /dev/null || { echo "isolation guard refused" >&2; exit 2; }
( cd "$APPC4" && "$SCAFFOLD" --bundle-server https://bundles.example --public-key-file "$KEY" > /dev/null 2>&1 )
! grep -rq 'AppComponents\|keliver-app:\|includeBuild' "$APPC4/host-ios" && ! grep -rq 'AppComponents\|keliver-app:app-components\|^includeBuild' "$APPF/host-ios" \
  && ok "MS4-32 slice 3: the 0.4 line (components or not) and a 0.5 app without components get no app-components wiring in the iOS host" \
  || bad "MS4-32 slice 3: app-components wiring in an iOS host where there must be none"
# The app's own bridge modules (docs/BRIDGES_HOWTO.md): the iOS host reads the same line of keliver.portal.json, and its framework exports them.
grep -q "^def keliverPortalJson = file('../keliver.portal.json')$" "$APPF/host-ios/build.gradle" && grep -q '^      for (d in exported) f.export(d)$' "$APPF/host-ios/build.gradle" \
  && grep -q "+ 'dev.keliver:keliver-bridge:0.5.0'$" "$APPF/host-ios/build.gradle" && [ "$(grep -c "includeBuild('" "$APPF/host-ios/settings.gradle")" = 1 ] \
  && [ "$(grep -c "includeBuild('" "$APPC/host-ios/settings.gradle")" = 1 ] && grep -A3 "^includeBuild('..') {$" "$APPC/host-ios/settings.gradle" | grepq -q '^    for (m in bridgeModules) substitute module(' \
  && ! grep -q '@@' "$APPF/host-ios/build.gradle" "$APPF/host-ios/settings.gradle" \
  && ! grep -q 'bridgeModules' "$APPC4/host-ios/build.gradle" "$APPC4/host-ios/settings.gradle" "$H/build.gradle" "$H/settings.gradle" \
  && ok "bridge modules: a 0.5 iOS host's build reads bridgeModules from the app's keliver.portal.json and exports them (one includeBuild, with components too); the 0.4 line has none of it" \
  || bad "bridge modules: the 0.5 iOS host's build files"
APPB="$DISP/ios-bridge-module"; mkdir -p "$APPB/src/jsMain/kotlin/screens" "$APPB/bridge"
cp "$APP/settings.gradle" "$APPB/"; cp "$APP/src/jsMain/kotlin/screens/home.kt" "$APPB/src/jsMain/kotlin/screens/"
python3 -c 'import json,sys; d=json.load(open(sys.argv[1])); d["bridgeModules"]=[":bridge"]; json.dump(d, open(sys.argv[2], "w"))' "$APPF/keliver.portal.json" "$APPB/keliver.portal.json"
printf "\ninclude ':bridge'\n" >> "$APPB/settings.gradle"; printf 'kotlin {\n  jvm()\n  js()\n}\n' > "$APPB/bridge/build.gradle"
bash "$ROOT/scripts/keliver-app-wrapper.sh" "$APPB"
keliver_require_isolated_store "$DISP" "$APPB" > /dev/null || { echo "isolation guard refused" >&2; exit 2; }
out="$( cd "$APPB" && "$SCAFFOLD" --bundle-server https://bundles.example --public-key-file "$KEY" 2>&1 )"; rc=$?
[ "$rc" != 0 ] && printf '%s' "$out" | grepq -q "the app's bridge module bridge/build.gradle declares targets but not iosArm64()/iosSimulatorArm64()" && [ ! -e "$APPB/host-ios" ] \
  && ok "bridge modules: a module without the iOS targets is refused by the iOS scaffolder (nothing written)" || bad "bridge modules: no iOS targets (rc=$rc): $(printf '%s' "$out" | head -1)"
# No jvm(): the iOS host takes the module in iosMain alone, so an app with no Android host need not add it.
printf 'kotlin {\n  js()\n  iosArm64()\n  iosSimulatorArm64()\n}\n' > "$APPB/bridge/build.gradle"
out="$( cd "$APPB" && "$SCAFFOLD" --bundle-server https://bundles.example --public-key-file "$KEY" 2>&1 )"; rc=$?
[ "$rc" = 0 ] && printf '%s' "$out" | grepq -q '^  bridge modules   :bridge$' && cmp -s "$APPF/host-ios/build.gradle" "$APPB/host-ios/build.gradle" && cmp -s "$APPF/host-ios/settings.gradle" "$APPB/host-ios/settings.gradle" \
  && ok "bridge modules: with the module there, the iOS host's build is the one every 0.5 app gets (the line is read, not copied)" || bad "bridge modules: the iOS host of an app with one (rc=$rc): $(printf '%s' "$out" | tail -2 | tr '\n' ' ')"
rm -rf "$APPC/host-ios"; rm "$APPC/composeui/src/commonMain/kotlin/com/example/demo/schema/composeui/Generated.kt"
out="$( cd "$APPC" && "$SCAFFOLD" --bundle-server https://bundles.example --public-key-file "$KEY" 2>&1 )"; rc=$?
[ "$rc" != 0 ] && printf '%s' "$out" | grepq -q "run generateKeliverAppComponents" && [ ! -e "$APPC/host-ios" ] \
  && ok "MS4-32 slice 3: components whose renderers were never generated are refused by the iOS scaffolder (nothing written)" || bad "MS4-32 slice 3: iOS, ungenerated components (rc=$rc)"
printf 'package com.example.demo.schema.composeui\n' > "$APPC/composeui/src/commonMain/kotlin/com/example/demo/schema/composeui/Generated.kt"
mkdir -p "$DISP/ios-embed-components/MyApp.xcodeproj"; printf 'PRODUCT_NAME = "MyApp";\n' > "$DISP/ios-embed-components/MyApp.xcodeproj/project.pbxproj"
out="$( cd "$APPC" && "$SCAFFOLD" --embed --into "$DISP/ios-embed-components" --bundle-server https://bundles.example --public-key-file "$KEY" 2>&1 )"; rc=$?
[ "$rc" = 0 ] && grep -q "^includeBuild('../../ios-components') {$" "$DISP/ios-embed-components/keliver-host-ios/settings.gradle" \
  && printf '%s' "$out" | grepq -q '^  app components   key 100: ' \
  && ok "MS4-32 slice 3: --embed (the iOS framework) includes the app's build at its relative path" || bad "MS4-32 slice 3: iOS --embed with components (rc=$rc): $(printf '%s' "$out" | tail -3 | tr '\n' ' ')"
# Review of #437: M1 (an app root with core only declares no coil level, on iOS too) and M3 (the iOS host needs jvm() AND the iOS
# targets from the app's composeui module; refused early otherwise, nothing written).
APPK="$DISP/ios-components-core"; mkdir -p "$APPK/src/jsMain/kotlin/screens"
cp "$APPF/keliver.portal.json" "$APP/settings.gradle" "$APPK/"; cp "$APP/src/jsMain/kotlin/screens/home.kt" "$APPK/src/jsMain/kotlin/screens/"
keliver_components_fixture "$APPK" "'core'"; bash "$ROOT/scripts/keliver-app-wrapper.sh" "$APPK"
keliver_require_isolated_store "$DISP" "$APPK" > /dev/null || { echo "isolation guard refused" >&2; exit 2; }
out="$( cd "$APPK" && "$SCAFFOLD" --bundle-server https://bundles.example --public-key-file "$KEY" 2>&1 )"; rc=$?
[ "$rc" = 0 ] && ! grep -q 'CoilApi' "$APPK/host-ios/src/commonMain/kotlin/com/example/demo/host/HostFeatures.kt" \
  && grep -q 'CoilApi.KEY' "$APPF/host-ios/src/commonMain/kotlin/com/example/demo/host/HostFeatures.kt" && ! grep -q 'KeliverComposeCoil' "$APPK/host-ios/src/iosMain/kotlin/com/example/demo/host/AppComponentsGroup.kt" \
  && ok "M1: an app root with core only gets an iOS host that declares no coil level" || bad "M1: the core-only iOS host (rc=$rc): $(printf '%s' "$out" | tail -2 | tr '\n' ' ')"
APPT="$DISP/ios-components-nojvm"; mkdir -p "$APPT/src/jsMain/kotlin/screens"
cp "$APPF/keliver.portal.json" "$APP/settings.gradle" "$APPT/"; cp "$APP/src/jsMain/kotlin/screens/home.kt" "$APPT/src/jsMain/kotlin/screens/"
keliver_components_fixture "$APPT"; bash "$ROOT/scripts/keliver-app-wrapper.sh" "$APPT"
printf "apply plugin: 'org.jetbrains.kotlin.multiplatform'\n\nkotlin {\n  iosArm64()\n  iosSimulatorArm64()\n}\n" > "$APPT/composeui/build.gradle"
keliver_require_isolated_store "$DISP" "$APPT" > /dev/null || { echo "isolation guard refused" >&2; exit 2; }
out="$( cd "$APPT" && "$SCAFFOLD" --bundle-server https://bundles.example --public-key-file "$KEY" 2>&1 )"; rc=$?
[ "$rc" != 0 ] && printf '%s' "$out" | grepq -q "declares targets but not jvm()" && [ ! -e "$APPT/host-ios" ] \
  && ok "M3: an iOS host is refused early when the app's composeui module has no jvm() (nothing written)" || bad "M3: iOS, composeui without jvm() (rc=$rc): $(printf '%s' "$out" | head -2 | tr '\n' ' ')"
printf "apply plugin: 'org.jetbrains.kotlin.multiplatform'\n\nkotlin {\n  jvm()\n}\n" > "$APPT/composeui/build.gradle"
out="$( cd "$APPT" && "$SCAFFOLD" --bundle-server https://bundles.example --public-key-file "$KEY" 2>&1 )"; rc=$?
[ "$rc" != 0 ] && printf '%s' "$out" | grepq -q "iosArm64()/iosSimulatorArm64()" && [ ! -e "$APPT/host-ios" ] \
  && ok "M3: an iOS host is refused early when the app's composeui module has no iOS targets (nothing written)" || bad "M3: iOS, composeui without iOS targets (rc=$rc): $(printf '%s' "$out" | head -2 | tr '\n' ' ')"
# Review round 2: targets written with a block are targets; a file declaring none (sourceSets only) is a convention plugin's business.
for variant in "blocks|kotlin {\n  jvm {}\n  iosArm64 {}\n  iosSimulatorArm64 {}\n}" "sourcesets-only|kotlin {\n  sourceSets {\n    commonMain {}\n  }\n}"; do
  rm -rf "$APPT/host-ios"; printf "apply plugin: 'org.jetbrains.kotlin.multiplatform'\n\n${variant#*|}\n" > "$APPT/composeui/build.gradle"
  out="$( cd "$APPT" && "$SCAFFOLD" --bundle-server https://bundles.example --public-key-file "$KEY" 2>&1 )"; rc=$?
  [ "$rc" = 0 ] && [ -f "$APPT/host-ios/build.gradle" ] && ok "M3: a composeui module with ${variant%%|*} is accepted by the iOS host" \
    || bad "M3: iOS, composeui with ${variant%%|*} (rc=$rc): $(printf '%s' "$out" | head -2 | tr '\n' ' ')"
done
# Coil, its Ktor fetcher and the Darwin engine: pinned on the 0.4 line as before; from keliver-image
# at the app's version on the 0.5 line, so Ktor's client and its Darwin engine cannot split.
grep -qx "        implementation 'io.coil-kt.coil3:coil-network-ktor3:3.3.0' // images over the network" "$H/build.gradle" \
  && grep -qx "        implementation 'io.ktor:ktor-client-darwin:3.1.0'           // coil's network engine on iOS" "$H/build.gradle" \
  && grep -qx "        implementation 'org.jetbrains.kotlinx:kotlinx-serialization-json:1.9.0'" "$H/build.gradle" && ! grep -q 'keliver-image' "$H/build.gradle" \
  && ok "0.4 line: Coil 3.3.0, Ktor's Darwin engine 3.1.0 and serialization 1.9.0 pinned (as before)" \
  || bad "0.4 line: the iOS host's image dependencies changed: $(grep -hE 'coil|ktor|keliver-image|serialization-json' "$H/build.gradle" | tr -s ' ' | tr '\n' '|')"
grep -q "^        implementation 'dev.keliver:keliver-image:0.5.0' //" "$HF" && ! grep -qE "io\.coil-kt|io\.ktor" "$HF" \
  && grep -qx "        implementation 'org.jetbrains.kotlinx:kotlinx-coroutines-core:1.11.0'" "$HF" \
  && grep -qx "        implementation 'org.jetbrains.kotlinx:kotlinx-serialization-json:1.13.0'" "$HF" \
  && ok "0.5 line: keliver-image (no Coil or Ktor pin), coroutines 1.11.0, serialization 1.13.0" \
  || bad "0.5 line: the iOS host's image dependencies: $(grep -hE 'coil|ktor|keliver-image|coroutines|serialization-json' "$HF" | tr -s ' ' | tr '\n' '|')"

echo "=== the 0.4 line, byte for byte (L2: scripts/fixtures/host-0.4.1/*.sha256)"
# A 0.4.1 app's iOS host and embedded framework module, every file's sha256, against the manifests
# recorded from the scaffolders before the 0.5 line. KELIVER_HOST_MANIFEST_WRITE=1 rewrites them
# instead (only for a deliberate change to the 0.4 line's output).
MF="$ROOT/scripts/fixtures/host-0.4.1"
# Not hashed: the Gradle wrapper's script and jar, which --embed copies from the app (here this
# checkout's own, by keliver-app-wrapper.sh) and which change with every wrapper bump. They are
# checked below as copies of the app's. Its gradle-wrapper.properties is the scaffolders' template,
# so it stays hashed.
manifest() {
  ( cd "$1" && find . -type f ! -path './.gradle/*' ! -path ./gradlew ! -path ./gradlew.bat ! -path ./gradle/wrapper/gradle-wrapper.jar \
    | LC_ALL=C sort | while IFS= read -r f; do shasum -a 256 "$f"; done )
}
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
A41="$DISP/line-0.4.1"; mkdir -p "$A41/src/jsMain/kotlin/screens" "$DISP/line-0.4.1-existing/MyApp.xcodeproj"
cp "$DISP/portal.json.good" "$A41/keliver.portal.json"; cp "$APP/settings.gradle" "$A41/"; cp "$APP/src/jsMain/kotlin/screens/home.kt" "$A41/src/jsMain/kotlin/screens/"
bash "$ROOT/scripts/keliver-app-wrapper.sh" "$A41" > /dev/null
printf 'PRODUCT_NAME = "MyApp";\n' > "$DISP/line-0.4.1-existing/MyApp.xcodeproj/project.pbxproj"
keliver_require_isolated_store "$DISP" "$A41" > /dev/null || { echo "isolation guard refused" >&2; exit 2; }
( cd "$A41" && "$SCAFFOLD" --bundle-server https://bundles.example --api-base-url "https://api.example.com/v1" --public-key-file "$KEY" > /dev/null 2>&1 ) \
  && check_manifest "0.4.1, the iOS host" "$A41/host-ios" "$MF/ios.sha256" || bad "0.4.1: the iOS scaffold failed"
( cd "$A41" && "$SCAFFOLD" --embed --into "$DISP/line-0.4.1-existing" --bundle-server https://bundles.example --channel beta --public-key-file "$KEY" > /dev/null 2>&1 ) \
  && check_manifest "0.4.1, the iOS --embed" "$DISP/line-0.4.1-existing/keliver-host-ios" "$MF/ios-embed.sha256" || bad "0.4.1: the iOS --embed scaffold failed"
# L4 (the slice 2 review): the 0.4 line's iOS scaffold refuses --pickers and --overlays, and writes nothing.
for flag in --pickers --overlays; do
  A41F="$DISP/line-0.4.1-flag$flag"; mkdir -p "$A41F/src/jsMain/kotlin/screens"
  cp "$DISP/portal.json.good" "$A41F/keliver.portal.json"; cp "$APP/settings.gradle" "$A41F/"; cp "$APP/src/jsMain/kotlin/screens/home.kt" "$A41F/src/jsMain/kotlin/screens/"
  bash "$ROOT/scripts/keliver-app-wrapper.sh" "$A41F" > /dev/null
  keliver_require_isolated_store "$DISP" "$A41F" > /dev/null || { echo "isolation guard refused" >&2; exit 2; }
  out="$( cd "$A41F" && "$SCAFFOLD" "$flag" --bundle-server https://bundles.example --public-key-file "$KEY" 2>&1 )"; rc=$?
  [ "$rc" != 0 ] && printf '%s' "$out" | grepq -q -- "--pickers and --overlays are for Keliver 0.5 and later" && [ ! -e "$A41F/host-ios" ] \
    && ok "MS4-32 (D4): the 0.4 line's iOS scaffold refuses $flag and writes nothing" || bad "MS4-32 (D4): $flag on the 0.4 line's iOS scaffold (rc=$rc)"
done
E41="$DISP/line-0.4.1-existing/keliver-host-ios"
cmp -s "$A41/gradlew" "$E41/gradlew" && cmp -s "$A41/gradle/wrapper/gradle-wrapper.jar" "$E41/gradle/wrapper/gradle-wrapper.jar" && [ -x "$E41/gradlew" ] \
  && ok "0.4.1, the iOS --embed: gradlew and gradle-wrapper.jar are the app's (not hashed: they follow the wrapper)" \
  || bad "0.4.1, the iOS --embed: gradlew or gradle-wrapper.jar is not a copy of the app's"
rm -rf "$A41" "$DISP/line-0.4.1-existing"

echo "=== --production-key: the release build trusts a key of its own, debug builds the development key"
prod_app() { # <dir> <keliver version>
  mkdir -p "$1/src/jsMain/kotlin/screens"
  sed "s/0\.4\.1/$2/" "$DISP/portal.json.good" > "$1/keliver.portal.json"
  cp "$APP/settings.gradle" "$1/"; cp "$APP/src/jsMain/kotlin/screens/home.kt" "$1/src/jsMain/kotlin/screens/"
  bash "$ROOT/scripts/keliver-app-wrapper.sh" "$1" > /dev/null
  keliver_require_isolated_store "$DISP" "$1" > /dev/null || { echo "isolation guard refused" >&2; exit 2; }
}
prod_keys() { # <host>: the release key is the production one, and the store's is in the debug constant alone
  local c="$1/src/iosMain/kotlin/com/example/demo/host/HostConfig.kt"
  grep -qx "internal const val PORTAL_PUBLIC_KEY_HEX: String = \"$(tr -d '[:space:]' < "$OTHER")\"" "$c" \
    && grep -qx "internal const val PORTAL_DEBUG_PUBLIC_KEY_HEX: String = \"$(tr -d '[:space:]' < "$KEY")\"" "$c" \
    && [ "$(grep -rhF --exclude=keliver-development-key.pub "$(tr -d '[:space:]' < "$KEY")" "$1" | wc -l | tr -d ' ')" = 1 ]
}
EXP="$DISP/prodkey-existing"; mkdir -p "$EXP/MyApp.xcodeproj"; printf 'PRODUCT_NAME = "MyApp";\n' > "$EXP/MyApp.xcodeproj/project.pbxproj"
for v in 0.4.1 0.5.0; do
  AP="$DISP/prodkey-$v"; prod_app "$AP" "$v"
  out="$( cd "$AP" && "$SCAFFOLD" --bundle-server "$SERVER" --production-key "$OTHER" 2>&1 )"; rc=$?
  [ "$rc" = 0 ] && prod_keys "$AP/host-ios" && ok "$v: --production-key: the release binary has the production key, debug binaries the store's" \
    || bad "$v: --production-key (rc=$rc): $(printf '%s' "$out" | tail -2 | tr '\n' ' ')"
  grep -q "the RELEASE build does not run the bundles your development portal signs" <<< "$out" && ! grep -q "trusts this app's DEVELOPMENT key" <<< "$out" \
    && ok "$v: --production-key says which bundles the release build does not run, and warns of no development key" || bad "$v: --production-key's summary"
  out="$( cd "$AP" && "$SCAFFOLD" --embed --into "$EXP" --module "host${v//./}" --bundle-server "$SERVER" --production-key "$OTHER" 2>&1 )"; rc=$?
  [ "$rc" = 0 ] && prod_keys "$EXP/host${v//./}" && ok "$v: --embed --production-key: the same two keys" \
    || bad "$v: --embed --production-key (rc=$rc): $(printf '%s' "$out" | tail -2 | tr '\n' ' ')"
  if [ "$v" = 0.5.0 ]; then
    cmp -s <(tr -d '[:space:]' < "$KEY") <(tr -d '[:space:]' < "$AP/host-ios/keliver-development-key.pub" 2>/dev/null) \
      && ok "$v: --production-key records the development key too" || bad "$v: --production-key: no keliver-development-key.pub"
  fi
done
AP="$DISP/prodkey-nostore"; prod_app "$AP" 0.4.1
out="$( unset PORTAL_STORE; cd "$AP" && "$SCAFFOLD" --bundle-server "$SERVER" --production-key "$OTHER" 2>&1 )"; rc=$?
[ "$rc" = 0 ] && grep -qx 'internal const val PORTAL_DEBUG_PUBLIC_KEY_HEX: String = ""' "$AP/host-ios/src/iosMain/kotlin/com/example/demo/host/HostConfig.kt" \
  && grep -q "no development key was written" <<< "$out" && grep -q "could NOT be checked whether $OTHER is this app's DEVELOPMENT key" <<< "$out" \
  && ok "with no store, --production-key writes no debug key, and says so and that the key is unchecked" || bad "no-store --production-key (rc=$rc): $(printf '%s' "$out" | tail -2 | tr '\n' ' ')"
AP="$DISP/prodkey-nostore-plain"; prod_app "$AP" 0.4.1
out="$( unset PORTAL_STORE; cd "$AP" && "$SCAFFOLD" --bundle-server "$SERVER" --public-key-file "$OTHER" 2>&1 )"; rc=$?
[ "$rc" = 0 ] && grep -q "NOT checked against a store" <<< "$out" && grep -q "could NOT be checked whether $OTHER is this app's DEVELOPMENT key" <<< "$out" \
  && ok "with no store, --public-key-file is marked unchecked, also for being the development key" || bad "no-store --public-key-file (rc=$rc): $(printf '%s' "$out" | tail -2 | tr '\n' ' ')"
out="$("$SCAFFOLD" --help)"; rc=$?
[ "$rc" = 0 ] && ! grep -q '^[^#]' <<< "$out" && ok "--help prints the header only" || bad "--help (rc=$rc): $(grep -m1 '^[^#]' <<< "$out")"

grep -rqF -f "$PRIV" "$DISP"/demo*/host-ios "$DISP"/prodkey-* 2>/dev/null && bad "the private key is in a scaffolded host" \
  || ok "the private key is in no scaffolded host"

echo
echo "ios-host scaffold: $pass passed, $fail failed   ($DISP)"
[ "$fail" -eq 0 ]
