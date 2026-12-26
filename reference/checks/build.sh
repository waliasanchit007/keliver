#!/usr/bin/env bash
#
# Everything the phone session needs, built from THIS checkout (README.md).
#
#   reference/checks/build.sh [android|ios|all]      default: android
#
# 1. publishes this checkout's libraries into a disposable Maven repository under reference/checks/build/
#    (the reference app's local-maven route), never ~/.m2;
# 2. makes the guest with this checkout's scaffolders, lays app/src over it, and publishes two signed
#    bundles, v1 and v2, into build/site (keliver-publish: no relay is started);
# 3. android: an R8 `benchmark` APK, application id dev.keliver.sample, at build/checks.apk;
#    ios: a Debug host, bundle id dev.keliver.local.checks (a simulator build; with KELIVER_IOS_TEAM a device build).
# Nothing is installed anywhere and no device is touched. build/ is this script's own: delete it to start over.
#
# KELIVER_IOS_TEAM         your Apple team id (10 characters): build for an iPhone, not the simulator
# KELIVER_IOS_SERVER_HOST  the address the iOS app asks, default this Mac's Wi-Fi address (en0)
set -euo pipefail
HERE="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd -P)"
REPO="$(cd "$HERE/../.." && pwd -P)"
case "${1:-android}" in
  android) ANDROID=1; IOS=0 ;;
  ios)     ANDROID=0; IOS=1 ;;
  all)     ANDROID=1; IOS=1 ;;
  *) echo "usage: $0 [android|ios|all]" >&2; exit 2 ;;
esac
PORT=8697 # not 8478 or 8497: the iPhone CI on the same Mac has its relay and editor there
WORK="$HERE/build"
APP="$WORK/app/checks"
SITE="$WORK/site"
mkdir -p "$WORK"
[ -n "${JAVA_HOME:-}" ] || JAVA_HOME="$(/usr/libexec/java_home -v 17)"
export JAVA_HOME
export ANDROID_HOME="${ANDROID_HOME:-$HOME/Library/Android/sdk}"
unset KELIVER_USE_MAVEN_LOCAL PORTAL_STORE
step(){ echo; echo "==> $* ($(date +%H:%M:%S))"; }

IOS_HOST_ADDRESS=""
if [ "$IOS" = 1 ]; then
  IOS_HOST_ADDRESS="${KELIVER_IOS_SERVER_HOST:-$(ipconfig getifaddr en0 || true)}"
  [ -n "$IOS_HOST_ADDRESS" ] || { echo "no Wi-Fi address on en0: set KELIVER_IOS_SERVER_HOST" >&2; exit 1; }
fi

# --- 1. this checkout's libraries --------------------------------------------
# shellcheck source=../inventory/ci/local-maven/route.sh
. "$REPO/reference/inventory/ci/local-maven/route.sh"
COMMIT="$(git -C "$REPO" rev-parse HEAD)"
# The menu names this commit, so what is built has to be it.
[ -z "$(git -C "$REPO" status --porcelain --untracked-files=no)" ] \
  || { echo "uncommitted changes in $REPO: commit first" >&2; exit 1; }
lm_publish_version "$REPO" "$COMMIT" || { echo "$LM_ERROR" >&2; exit 1; }
VERSION="$LM_PUBLISH_VERSION"
PUBLICATIONS=kotlinMultiplatform,js,jvm,maven,pluginMaven,pluginMarkers
[ "$ANDROID" = 0 ] || PUBLICATIONS="$PUBLICATIONS,androidRelease"
[ "$IOS" = 0 ] || PUBLICATIONS="$PUBLICATIONS,iosArm64,iosSimulatorArm64"
export KELIVER_LOCAL_MAVEN="$WORK/maven-${COMMIT:0:12}"
PUBLISHED="$KELIVER_LOCAL_MAVEN/.published-$ANDROID$IOS"
# A repository published for both platforms serves either one.
if [ -f "$PUBLISHED" ] || [ -f "$KELIVER_LOCAL_MAVEN/.published-11" ]; then
  step "libraries: already published as $VERSION"
  ( cd "$REPO" && ./gradlew --console=plain -q :portal-relay:installDist )
else
  step "libraries: publishing this checkout as $VERSION (the long step)"
  MODULES="$(lm_publish_modules "$REPO" | paste -sd, -)"
  ( cd "$REPO" && ./gradlew --console=plain -q --no-configuration-cache \
      -I "$REPO/reference/inventory/ci/local-maven/publish.init.gradle" \
      -PkeliverLegacy -PkeliverVersion="$VERSION" -PkeliverRefMavenDir="$KELIVER_LOCAL_MAVEN" \
      -PkeliverRefModules="$MODULES" -PkeliverRefPublications="$PUBLICATIONS" \
      -DRELEASE_SIGNING_ENABLED=false \
      keliverRefAppPublish :portal-relay:installDist )
  printf 'KELIVER_LOCAL_VERSION=%s\nKELIVER_LOCAL_COMMIT=%s\n' "$VERSION" "$COMMIT" > "$KELIVER_LOCAL_MAVEN/keliver-ref-app.env"
  touch "$PUBLISHED"
fi
lm_load || { echo "$LM_ERROR" >&2; exit 1; }

# --- 2. the guest, v1 and v2 --------------------------------------------------
step "guest: keliver-init, device target, publish target, app/src"
rm -rf "$WORK/app" "$SITE"
mkdir -p "$WORK/app"
( cd "$WORK/app" && KELIVER_VERSION="$VERSION" "$REPO/scripts/keliver-init" Checks checks > /dev/null )
(
  cd "$APP"
  "$REPO/scripts/keliver-new-device-target.sh" > /dev/null
  rm src/jsMain/kotlin/screens/home.kt src/jsMain/kotlin/logic/HomePresenter.kt
  cp -R "$HERE/app/src/." src/
  cat >> build.gradle <<EOF

// reference/checks: what the screens use beyond the starter's libraries.
kotlin {
  sourceSets {
    jsMain {
      dependencies {
        api 'dev.keliver:keliver-compose-material3-overlays-compose:$VERSION' // sheets, dialogs
        api 'dev.keliver:keliver-nav:$VERSION'                                // the screen stack
        api 'dev.keliver:keliver-nav-core-frame:$VERSION'                     // retention, swipe back
        api 'dev.keliver:keliver-compose:$VERSION'                            // BackHandler
        api 'dev.keliver:keliver-http:$VERSION'                               // the host's HTTP
      }
    }
  }
}
EOF
  "$REPO/scripts/keliver-new-publish-target.sh" > /dev/null
)
lm_move_app "$APP" || { echo "$LM_ERROR" >&2; exit 1; }

export KELIVER_RELAY_HOME="$REPO/portal-relay/build/install/portal-relay"
[ -f "$WORK/keys/ed25519.priv" ] || "$REPO/scripts/keliver-publish" --new-signing-key "$WORK/keys" > /dev/null
export KELIVER_SIGNING_KEY_FILE="$WORK/keys/ed25519.priv"
publish(){ "$REPO/scripts/keliver-publish" "$APP" --out "$SITE" --public-key-file "$WORK/keys/ed25519.pub" "$@"; }
LABEL="$APP/src/jsMain/kotlin/logic/Version.kt"
# The commit the menu shows.
sed "s/\"unbuilt\"/\"${COMMIT:0:12}\"/" "$LABEL" > "$LABEL.new" && mv "$LABEL.new" "$LABEL"
grep -q "BUILD_COMMIT = \"${COMMIT:0:12}\"" "$LABEL" || { echo "could not write the commit into $LABEL" >&2; exit 1; }
step "bundle v1"
publish --init
cp "$SITE/bundles/index.json" "$WORK/index.v1.json"
step "bundle v2 (the same screens, labelled v2)"
sed 's/"v1"/"v2"/' "$LABEL" > "$LABEL.new" && mv "$LABEL.new" "$LABEL"
grep -q 'BUNDLE_LABEL = "v2"' "$LABEL" || { echo "could not relabel $LABEL" >&2; exit 1; }
publish
cp "$SITE/bundles/index.json" "$WORK/index.v2.json"
# The server offers v1 until `serve.sh v2`.
cp "$WORK/index.v1.json" "$SITE/bundles/index.json"

[ -f "$WORK/tls/server.pem" ] && openssl x509 -checkend 172800 -noout -in "$WORK/tls/server.pem" > /dev/null \
  || bash "$REPO/reference/inventory/ci/w3/tls.sh" "$WORK/tls" > /dev/null
# Another authority, which the app does not trust: `serve.sh --bad-cert`.
[ -f "$WORK/tls-bad/server.pem" ] || bash "$REPO/reference/inventory/ci/w3/tls.sh" "$WORK/tls-bad" > /dev/null

# --- 3. Android ---------------------------------------------------------------
if [ "$ANDROID" = 1 ]; then
  step "Android: production host, R8 benchmark build"
  (
    cd "$APP"
    "$REPO/scripts/keliver-new-production-host.sh" --application-id dev.keliver.sample \
      --bundle-server "https://127.0.0.1:$PORT" --api-base-url "https://127.0.0.1:$PORT/api" \
      --public-key-file "$WORK/keys/ed25519.pub" --overlays > "$WORK/host-android.log"
    bash "$REPO/reference/inventory/ci/w7/android-test-ca.sh" host-android/src/benchmark "$WORK/tls/ca.pem" > /dev/null
  )
  lm_add_repository "$APP/host-android/settings.gradle" || { echo "$LM_ERROR" >&2; exit 1; }
  # A guest gets its screen's close only with a route (without one the host calls launch()), and the launcher's intent has
  # none: the Close check needs it, so this app's screen is always opened with the route `app`.
  ACTIVITY="$(find "$APP/host-android/src" -name MainActivity.kt | head -1)"
  [ -n "$ACTIVITY" ] || { echo "no MainActivity.kt in the Android host" >&2; exit 1; }
  sed -e 's|KeliverRoute.from(intent?.dataString, |KeliverRoute.from(intent?.dataString ?: "checks://app", |' \
      -e 's|KeliverRoute.from(intent.dataString, |KeliverRoute.from(intent.dataString ?: "checks://app", |' \
      "$ACTIVITY" > "$ACTIVITY.new" && mv "$ACTIVITY.new" "$ACTIVITY"
  [ "$(grep -c '?: "checks://app"' "$ACTIVITY")" = 2 ] || { echo "could not give the Android host a route: $ACTIVITY" >&2; exit 1; }
  printf 'sdk.dir=%s\n' "$ANDROID_HOME" > "$APP/host-android/local.properties"
  ( cd "$APP" && ./gradlew --console=plain -q -p host-android assembleBenchmark -Pkeliver.updates=on-resume )
  APK="$(find "$APP/host-android/build/outputs/apk/benchmark" -name '*.apk' | head -1)"
  [ -n "$APK" ] || { echo "no APK under host-android/build/outputs/apk/benchmark" >&2; exit 1; }
  cp "$APK" "$WORK/checks.apk"
fi

# --- 4. iOS -------------------------------------------------------------------
if [ "$IOS" = 1 ]; then
  step "iOS: production host, Debug (a Release build refuses http)"
  (
    cd "$APP"
    "$REPO/scripts/keliver-new-ios-host.sh" --bundle-id dev.keliver.local.checks \
      --bundle-server "http://$IOS_HOST_ADDRESS:$PORT" --api-base-url "http://$IOS_HOST_ADDRESS:$PORT/api" \
      --public-key-file "$WORK/keys/ed25519.pub" --overlays > "$WORK/host-ios.log"
  )
  lm_add_repository "$APP/host-ios/settings.gradle" || { echo "$LM_ERROR" >&2; exit 1; }
  # The app's own Swift: a chooser between the checks and a native list for the edge swipe comparison.
  cp "$HERE/ios/ContentView.swift" "$APP/host-ios/iosApp/ContentView.swift"
  echo "$IOS_HOST_ADDRESS" > "$WORK/ios-server-host"
  # The row "Swap" (I8): the app looks for a newer bundle when it comes back to the front, as the Android build does.
  IOS_CONFIG="$APP/host-ios/src/iosMain/kotlin/checks/host/HostConfig.kt"
  sed 's/^internal const val UPDATES: String = ""$/internal const val UPDATES: String = "on-resume"/' "$IOS_CONFIG" > "$IOS_CONFIG.new" && mv "$IOS_CONFIG.new" "$IOS_CONFIG"
  grep -q '^internal const val UPDATES: String = "on-resume"$' "$IOS_CONFIG" || { echo "could not set UPDATES in $IOS_CONFIG" >&2; exit 1; }
  SIGNING=(CODE_SIGNING_ALLOWED=NO)
  SDK=iphonesimulator; DESTINATION='generic/platform=iOS Simulator'
  if [ -n "${KELIVER_IOS_TEAM:-}" ]; then
    printf 'TEAM_ID=%s\n' "$KELIVER_IOS_TEAM" > "$APP/host-ios/Configuration/Config.local.xcconfig"
    SIGNING=(-allowProvisioningUpdates)
    SDK=iphoneos; DESTINATION='generic/platform=iOS'
  fi
  ( cd "$APP" && xcodebuild -quiet -project host-ios/iosApp.xcodeproj -scheme iosApp -configuration Debug \
      -sdk "$SDK" -destination "$DESTINATION" -derivedDataPath "$WORK/dd" "${SIGNING[@]}" build )
  IOS_APP="$(find "$WORK/dd/Build/Products/Debug-$SDK" -maxdepth 1 -name '*.app' | head -1)"
  [ -n "$IOS_APP" ] || { echo "no .app under $WORK/dd/Build/Products/Debug-$SDK" >&2; exit 1; }
  rm -rf "$WORK/Checks.app" && cp -R "$IOS_APP" "$WORK/Checks.app"
fi

step "done: commit ${COMMIT:0:12}, libraries $VERSION"
[ "$ANDROID" = 0 ] || echo "    Android: $WORK/checks.apk (dev.keliver.sample); serve with reference/checks/serve.sh"
[ "$IOS" = 0 ] || echo "    iOS:     $WORK/Checks.app (dev.keliver.local.checks, $SDK); serve with reference/checks/serve.sh --lan"
