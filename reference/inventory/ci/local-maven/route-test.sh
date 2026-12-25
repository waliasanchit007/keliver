#!/usr/bin/env bash
# route.sh's helpers against the files they edit (the app's overlay, the hosts' settings templates)
# and the cases they must refuse. No Gradle, no network: the local-maven jobs run it before they
# publish anything, and ci/prepare.sh and ci/ios.sh run it again on that route. Prints one line;
# exit 0 when every case holds.
#   bash ci/local-maven/route-test.sh
set -u
HERE="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd -P)"
REF="$(cd "$HERE/../.." && pwd -P)"
REPO="$(cd "$REF/../.." && pwd -P)"
T="$(mktemp -d)"; trap 'rm -rf "$T"' EXIT
pass=0; fail=0; failed=""
case_ok(){ pass=$((pass+1)); }
case_bad(){ fail=$((fail+1)); failed="$failed; $1"; }
has(){ grep -qF -- "$2" "$1"; }

V=0.5.0-local.0123456789ab
mkdir -p "$T/m2"
printf 'KELIVER_LOCAL_VERSION=%s\nKELIVER_LOCAL_COMMIT=0123456789abcdef\nKELIVER_LOCAL_PLATFORM=android\nKELIVER_LOCAL_SECONDS=1\n' "$V" > "$T/m2/keliver-ref-app.env"
# shellcheck source=route.sh
. "$HERE/route.sh"

# No repository, or one without publish.sh's file: refused.
KELIVER_LOCAL_MAVEN="$T/none" lm_load && case_bad "lm_load: a directory without keliver-ref-app.env was taken" || case_ok
export KELIVER_LOCAL_MAVEN="$T/m2"
if lm_load; then case_ok; else case_bad "lm_load: $LM_ERROR"; fi
[ "$KELIVER_LOCAL_VERSION" = "$V" ] && [ "$KELIVER_LINE" = 0.5 ] && [ "$ZIPLINE_GROUP" = dev.keliver.zipline ] \
  && [ "$KELIVER_ZIPLINE_FORK" = true ] && case_ok || case_bad "lm_load: $KELIVER_LOCAL_VERSION on line ${KELIVER_LINE:-?} ($ZIPLINE_GROUP)"
# The label names everything of this checkout's the route runs: scripts/, the relay, the libraries.
case "$(lm_route_label)" in "local-maven: this checkout's scripts/, relay (portal-relay) and libraries "*"$V"*"$T/m2"*) case_ok ;; *) case_bad "lm_route_label: $(lm_route_label)" ;; esac
[ "$(lm_marker)" = "keliver-treehouse-host $V" ] && case_ok || case_bad "lm_marker: $(lm_marker)"
# The marker is the line the library logs (HostBuild.kt), so the two cannot drift apart.
has "$REPO/keliver-treehouse-host/src/commonMain/kotlin/dev/keliver/treehouse/HostBuild.kt" \
  'HOST_BUILD_LINE: String = "keliver-treehouse-host $KELIVER_HOST_VERSION"' && case_ok || case_bad "HostBuild.kt's line is not lm_marker's"

# An app as bootstrap.sh leaves it: the overlay files, on the 0.4 line's wrapper.
A="$T/app"; mkdir -p "$A/gradle/wrapper"
cp "$REF/app/build.gradle" "$REF/app/settings.gradle" "$REF/app/keliver.portal.json" "$A/"
cp "$REPO/scripts/templates/app-wrapper/wrapper.properties" "$A/gradle/wrapper/gradle-wrapper.properties"
if lm_move_app "$A"; then case_ok; else case_bad "lm_move_app: $LM_ERROR"; fi
[ "$(python3 -c 'import json,sys; print(json.load(open(sys.argv[1]))["appRuntime"]["keliverVersion"])' "$A/keliver.portal.json")" = "$V" ] \
  && case_ok || case_bad "keliver.portal.json's appRuntime.keliverVersion is not $V"
S="$A/settings.gradle"; B="$A/build.gradle"
for want in "id 'org.jetbrains.kotlin.multiplatform' version '$TOOLCHAIN_KOTLIN'" \
            "id 'org.jetbrains.kotlin.plugin.compose' version '$TOOLCHAIN_KOTLIN'" \
            "id 'org.jetbrains.kotlin.plugin.serialization' version '$TOOLCHAIN_KOTLIN'" \
            "id 'org.jetbrains.compose' version '$TOOLCHAIN_COMPOSE'" \
            "id 'dev.keliver.zipline' version '$TOOLCHAIN_ZIPLINE'" \
            "url = new File('$T/m2').toURI()" "includeGroup('dev.keliver')"; do
  has "$S" "$want" && case_ok || case_bad "settings.gradle lacks: $want"
done
for want in "id 'dev.keliver.zipline'" "'dev.keliver.zipline:zipline:$TOOLCHAIN_ZIPLINE'" \
            "'dev.keliver:keliver-treehouse-guest:$V'" "'dev.keliver:portal-sql:$V'" \
            "'org.jetbrains.compose.runtime:runtime:$TOOLCHAIN_COMPOSE'" \
            "'org.jetbrains.kotlinx:kotlinx-coroutines-core:$TOOLCHAIN_COROUTINES'" \
            "'org.jetbrains.kotlinx:kotlinx-serialization-json:$TOOLCHAIN_SERIALIZATION'" \
            "compilerOptions.freeCompilerArgs.add('-Xes-long-as-bigint')"; do
  has "$B" "$want" && case_ok || case_bad "build.gradle lacks: $want"
done
# MS4-32 R1: plugins resolve from the local repository too (pluginManagement), the plugin and its marker group only.
[ "$(grep -c "keliverLocalMavenPlugins" "$S")" = 1 ] && has "$S" "includeGroup('dev.keliver.compose-manifest')" \
  && [ "$(awk '/^pluginManagement/{f=1} f&&/exclusiveContent/{print "y"; exit} /^dependencyResolutionManagement/{exit}' "$S")" = y ] \
  && case_ok || case_bad "settings.gradle: the plugin repository is not in pluginManagement exactly once"
grep -qE "['\"]app\.cash\.zipline['\":]" "$S" "$B" && case_bad "upstream Zipline is still named" || case_ok
[ "$(grep -oE "'dev\.keliver:[a-z0-9-]+:[^']+'" "$B" | grep -vc ":$V'")" = 0 ] && case_ok || case_bad "a Keliver library is not at $V"
has "$A/gradle/wrapper/gradle-wrapper.properties" "gradle-$TOOLCHAIN_GRADLE-bin.zip" && case_ok || case_bad "the wrapper is not Gradle $TOOLCHAIN_GRADLE"
# Run twice, the same files: nothing is added again (one repository, one BigInt line).
for f in "$S" "$B" "$A/keliver.portal.json"; do cp "$f" "$f.once"; done
lm_move_app "$A" && cmp -s "$S" "$S.once" && cmp -s "$B" "$B.once" && cmp -s "$A/keliver.portal.json" "$A/keliver.portal.json.once" \
  && case_ok || case_bad "a second lm_move_app changed the app ($LM_ERROR)"
# The route's publish wiring (lm_publish_target) takes the moved app: the fork's plugin, a signing block.
A3="$T/app3"; mkdir -p "$A3/src/jsMain/kotlin/device"; cp "$S" "$B" "$A/keliver.portal.json" "$A3/"
cp "$REF/app/src/jsMain/kotlin/device/Main.kt" "$A3/src/jsMain/kotlin/device/"   # the bundle's entry point, which it requires
if ( cd "$A3" && "$(lm_publish_target)" ) > "$T/publish-target.log" 2>&1; then case_ok
else case_bad "lm_publish_target refused the moved app: $(grep -v '^$' "$T/publish-target.log" | head -2 | tr '\n' ' ')"; fi
has "$A3/build.gradle" "id 'dev.keliver.compose-manifest'" && has "$A3/settings.gradle" "id 'dev.keliver.compose-manifest' version '$V'" && case_ok \
  || case_bad "lm_publish_target did not apply dev.keliver.compose-manifest at $V"
has "$A3/build.gradle" "ZiplineCompileTask" && has "$A3/keliver.portal.json" '"publishTask"' && case_ok \
  || case_bad "lm_publish_target wrote no signing block or publishTask"

# An app without one of the anchors is refused, with the reason.
sed "/kotlinx-coroutines-core/d" "$REF/app/build.gradle" > "$T/b.gradle"
A2="$T/app2"; mkdir -p "$A2/gradle/wrapper"; cp "$REF/app/settings.gradle" "$REF/app/keliver.portal.json" "$A2/"; cp "$T/b.gradle" "$A2/build.gradle"
cp "$REPO/scripts/templates/app-wrapper/wrapper.properties" "$A2/gradle/wrapper/gradle-wrapper.properties"
if lm_move_app "$A2"; then case_bad "an app without the coroutines line was moved"
else case "$LM_ERROR" in *kotlinx-coroutines-core*) case_ok ;; *) case_bad "the refusal does not say why: $LM_ERROR" ;; esac; fi

# The hosts' settings, as the scaffolders write them: the repository goes first, the rest stays.
for t in production-host ios-host; do
  cp "$REPO/scripts/templates/$t/settings.gradle" "$T/$t.settings.gradle"
  if lm_add_repository "$T/$t.settings.gradle"; then case_ok; else case_bad "$t: $LM_ERROR"; fi
  has "$T/$t.settings.gradle" "includeGroup('dev.keliver')" && has "$T/$t.settings.gradle" "google(); mavenCentral() }" \
    && has "$T/$t.settings.gradle" "repositoriesMode = RepositoriesMode.FAIL_ON_PROJECT_REPOS" && case_ok || case_bad "$t: the settings are not as expected"
  [ "$(grep -c "exclusiveContent" "$T/$t.settings.gradle")" = 1 ] && case_ok || case_bad "$t: not exactly one exclusiveContent"
  lm_add_repository "$T/$t.settings.gradle" && [ "$(grep -c "exclusiveContent" "$T/$t.settings.gradle")" = 1 ] && case_ok || case_bad "$t: added twice"
done
printf "rootProject.name = 'x'\n" > "$T/bare.gradle"
lm_add_repository "$T/bare.gradle" && case_bad "a settings file with no dependencyResolutionManagement was edited" || case_ok
[ "$(cat "$T/bare.gradle")" = "rootProject.name = 'x'" ] && case_ok || case_bad "the refused settings file changed"

# The dependency report: every dev.keliver artifact at the route's version, and the Zipline fork is not Keliver's library.
printf '+--- dev.keliver:keliver-treehouse-host:%s\n|    +--- dev.keliver.zipline:zipline:1.28.0-keliver.2\n\\--- dev.keliver:portal-sql:%s (*)\n' "$V" "$V" > "$T/deps-good"
if lm_check_artifacts "$T/deps-good" "$T/out"; then case_ok; else case_bad "a report at $V: $LM_ERROR"; fi
[ "$(grep -c . "$T/out")" = 2 ] && case_ok || case_bad "the report's artifacts: $(tr '\n' ' ' < "$T/out")"
printf '+--- dev.keliver:keliver-treehouse-host:%s\n+--- dev.keliver:keliver-http:0.3.3\n' "$V" > "$T/deps-central"
if lm_check_artifacts "$T/deps-central" "$T/out"; then case_bad "a report with Keliver 0.3.3 was taken"
else case "$LM_ERROR" in *keliver-http:0.3.3*) case_ok ;; *) case_bad "the refusal does not name keliver-http:0.3.3: $LM_ERROR" ;; esac; fi
: > "$T/deps-empty"
lm_check_artifacts "$T/deps-empty" "$T/out" && case_bad "an empty report was taken" || case_ok

# publish.sh's version (lm_publish_version): KELIVER_VERSION on the line this checkout builds, i.e. the
# line whose Kotlin and Zipline are the catalog's. The lines' columns come from keliver-runtime-line.sh,
# so a toolchain bump does not break these cases. Each runs in a subshell: lm_publish_version sets the
# TOOLCHAIN_* variables the cases above read.
col(){ ( . "$REPO/scripts/keliver-runtime-line.sh"; keliver_zipline_line "$1.0" 2>/dev/null && echo "$TOOLCHAIN_KOTLIN $TOOLCHAIN_ZIPLINE" ); }
read -r -a LINES <<< "$( . "$REPO/scripts/keliver-runtime-line.sh"; echo "$KELIVER_LINES" )"
OLD="${LINES[0]}"; NEW="${LINES[$((${#LINES[@]} - 1))]}"
read -r OLD_KOTLIN OLD_ZIPLINE <<< "$(col "$OLD")"; read -r NEW_KOTLIN NEW_ZIPLINE <<< "$(col "$NEW")"
pv(){ # <KELIVER_VERSION> <kotlin> <zipline>: the version publish.sh would use, or "ERROR <why>"
  local f; f="$(mktemp -d "$T/pv.XXXXXX")"
  mkdir -p "$f/build-support/src/main/kotlin/dev/keliver/buildsupport" "$f/gradle"
  printf 'private const val KELIVER_VERSION = "%s"\n' "$1" > "$f/build-support/src/main/kotlin/dev/keliver/buildsupport/RedwoodBuildPlugin.kt"
  printf '[versions]\nkotlin = "%s"\nzipline = "%s"\n' "$2" "$3" > "$f/gradle/libs.versions.toml"
  ( if lm_publish_version "$f" 0123456789abcdef0123; then echo "$LM_PUBLISH_VERSION"; else echo "ERROR $LM_ERROR"; fi )
}
want_pv(){ # <want> <KELIVER_VERSION> <kotlin> <zipline> <what>
  local got; got="$(pv "$2" "$3" "$4")"
  [ "$got" = "$1" ] && case_ok || case_bad "lm_publish_version, $5: $got (want $1)"
}
NEXT_SNAPSHOT="${NEW%%.*}.$(( ${NEW#*.} + 1 )).0-SNAPSHOT"
[ "$OLD" = "$NEW" ] \
  || want_pv "$NEW.0-local.0123456789ab" "$OLD.1" "$NEW_KOTLIN" "$NEW_ZIPLINE" "the last release on $OLD, the catalog on $NEW (today's main)"
want_pv "$NEW.0-local.0123456789ab" "$NEW.0" "$NEW_KOTLIN" "$NEW_ZIPLINE" "KELIVER_VERSION on the catalog's line"
want_pv "$NEW.2-local.0123456789ab" "$NEW.2" "$NEW_KOTLIN" "$NEW_ZIPLINE" "a patch on the catalog's line keeps its number"
want_pv "$NEW.0-local.0123456789ab" "$NEXT_SNAPSHOT" "$NEW_KOTLIN" "$NEW_ZIPLINE" "a -SNAPSHOT past the newest line"
want_pv "$OLD.1-local.0123456789ab" "$OLD.1" "$OLD_KOTLIN" "$OLD_ZIPLINE" "the oldest line's own toolchain"
case "$(pv "$NEW.0" 0.0.1 "$NEW_ZIPLINE")" in
  "ERROR "*"Kotlin 0.0.1"*"add the next line's column"*) case_ok ;;
  *) case_bad "lm_publish_version took a Kotlin no line has: $(pv "$NEW.0" 0.0.1 "$NEW_ZIPLINE")" ;;
esac
mkdir -p "$T/pv-empty"
( lm_publish_version "$T/pv-empty" 0123456789abcdef0123 ) && case_bad "lm_publish_version took a checkout without RedwoodBuildPlugin.kt" || case_ok
# This checkout: its version is on the line whose Kotlin is its catalog's.
got="$( if lm_publish_version "$REPO" "$(git -C "$REPO" rev-parse HEAD 2>/dev/null || echo 0123456789abcdef0123)" \
          && keliver_zipline_line "$LM_PUBLISH_VERSION" 2>/dev/null; then echo "$LM_PUBLISH_VERSION $TOOLCHAIN_KOTLIN"; else echo "ERROR $LM_ERROR"; fi )"
catalog_kotlin="$(sed -nE 's/^kotlin = "([^"]+)".*/\1/p' "$REPO/gradle/libs.versions.toml" | head -1)"
case "$got" in
  *"-local."[0-9a-f][0-9a-f][0-9a-f][0-9a-f][0-9a-f][0-9a-f][0-9a-f][0-9a-f][0-9a-f][0-9a-f][0-9a-f][0-9a-f]" $catalog_kotlin") case_ok ;;
  *) case_bad "this checkout's publish version: $got (want <version>-local.<12 hex> on Kotlin $catalog_kotlin)" ;;
esac

# MS4-32 slice 2: the port (app-0.5) laid over an app, then moved: every port file is in place, the move still finds
# its anchors, and nothing of the legacy widget libraries is left in the build.
P="$T/ported"; mkdir -p "$P/gradle/wrapper" "$P/src/jsMain/kotlin/screens" "$P/src/jsMain/kotlin/device" "$P/src/jsMain/kotlin/logic"
cp "$REF/app/build.gradle" "$REF/app/settings.gradle" "$REF/app/keliver.portal.json" "$P/"
cp "$REPO/scripts/templates/app-wrapper/wrapper.properties" "$P/gradle/wrapper/gradle-wrapper.properties"
cp "$REF/app/src/jsMain/kotlin/screens/"*.kt "$P/src/jsMain/kotlin/screens/"; cp "$REF/app/src/jsMain/kotlin/device/Main.kt" "$P/src/jsMain/kotlin/device/"
cp "$REF/app/src/jsMain/kotlin/logic/"*.kt "$P/src/jsMain/kotlin/logic/"   # the port replaces the app's navigation (NF5 B2 S10)
if lm_apply_port "$P"; then case_ok; else case_bad "lm_apply_port: $LM_ERROR"; fi
for f in $(lm_port_files); do cmp -s "$REF/app-0.5/$f" "$P/$f" && case_ok || case_bad "the port's $f was not laid over the app"; done
# MS4-32 slice 3b: the port's component modules are laid over too, as NEW files (nothing of the legacy app is at their paths).
NEW_FILES="$(lm_port_new_files)"
[ "$(printf '%s\n' "$NEW_FILES" | grep -c .)" -ge 18 ] && case_ok || case_bad "the port lists too few component files: $(printf '%s\n' "$NEW_FILES" | grep -c .)"
for m in components schema widget compose composeui root-schema root-widget root-protocol-guest root-protocol-host; do
  printf '%s\n' "$NEW_FILES" | grep -qx "$m/build.gradle" && case_ok || case_bad "the port has no $m/build.gradle"
done
for f in components/keliver-app.lock.json components/keliver-app-root.lock.json components/src/commonMain/kotlin/legacy/recipes/StyledText.kt; do
  printf '%s\n' "$NEW_FILES" | grep -qx "$f" && case_ok || case_bad "the port has no $f"
done
# NF5 A5 (run 51269290372): rows C1 and C2 start the app at logic/StockSummary.kt, which the legacy app does not have.
printf '%s\n' "$NEW_FILES" | grep -qx "src/jsMain/kotlin/logic/StockSummary.kt" && case_ok || case_bad "the port has no src/jsMain/kotlin/logic/StockSummary.kt (the C rows' start screen)"
for f in $NEW_FILES; do cmp -s "$REF/app-0.5/$f" "$P/$f" && case_ok || case_bad "the port's $f was not laid over the app"; done
if lm_move_app "$P"; then case_ok; else case_bad "lm_move_app on the port: $LM_ERROR"; fi
has "$P/build.gradle" "'dev.keliver:keliver-compose-core-compose:$V'" && ! has "$P/build.gradle" "keliver-material" \
  && case_ok || case_bad "the moved port's build.gradle is not on the generated libraries"
# The component modules: in settings, their plugins at the route's version and resolved ONLY from the local repository, their
# libraries at the route's version (none left at the legacy app's 0.3.3).
for want in "include ':components', ':schema', ':widget', ':compose', ':composeui', ':root-schema', ':root-widget', ':root-protocol-guest', ':root-protocol-host'" \
            "id 'dev.keliver.app-components' version '$V'" "id 'dev.keliver.schema' version '$V'" "id 'dev.keliver.generator.widget' version '$V'" \
            "id 'dev.keliver.generator.compose' version '$V'" "id 'dev.keliver.generator.protocol.guest' version '$V'" \
            "id 'dev.keliver.generator.protocol.host' version '$V'" "id 'org.jetbrains.kotlin.jvm' version '$TOOLCHAIN_KOTLIN'" \
            "includeGroup('dev.keliver.app-components')" "includeGroup('dev.keliver.schema')" "includeGroup('dev.keliver.generator.protocol.host')"; do
  has "$P/settings.gradle" "$want" && case_ok || case_bad "the moved port's settings.gradle lacks: $want"
done
grep -q "includeGroup('dev.keliver.zipline')" "$P/settings.gradle" && case_bad "the fork's Zipline plugin would resolve from the local repository" || case_ok
for m in components schema widget compose composeui root-schema root-widget root-protocol-guest root-protocol-host; do
  grep -qE "'dev\.keliver:[a-z0-9-]+:[^']+'" "$P/$m/build.gradle" && [ "$(grep -oE "'dev\.keliver:[a-z0-9-]+:[^']+'" "$P/$m/build.gradle" | grep -vc ":$V'")" = 0 ] \
    && case_ok || { grep -q "dev.keliver:" "$P/$m/build.gradle" && case_bad "$m/build.gradle: a Keliver library is not at $V"; }
done
# Moved twice, the same files (one include line, one version per plugin).
for f in "$P/settings.gradle" "$P/components/build.gradle"; do cp "$f" "$f.once"; done
lm_move_app "$P" && cmp -s "$P/settings.gradle" "$P/settings.gradle.once" && cmp -s "$P/components/build.gradle" "$P/components/build.gradle.once" \
  && case_ok || case_bad "a second lm_move_app changed the ported app's component modules ($LM_ERROR)"
# A port whose component file would land on one of the app's own files is refused, with the reason (the port is
# laid over an app that already has a components/build.gradle).
P2="$T/ported2"; mkdir -p "$P2/src/jsMain/kotlin/screens" "$P2/src/jsMain/kotlin/device" "$P2/src/jsMain/kotlin/logic" "$P2/components"
cp "$REF/app/build.gradle" "$P2/"; cp "$REF/app/src/jsMain/kotlin/screens/"*.kt "$P2/src/jsMain/kotlin/screens/"
cp "$REF/app/src/jsMain/kotlin/logic/"*.kt "$P2/src/jsMain/kotlin/logic/"
cp "$REF/app/src/jsMain/kotlin/device/Main.kt" "$P2/src/jsMain/kotlin/device/"; : > "$P2/components/build.gradle"
lm_apply_port "$P2" && case_bad "lm_apply_port overwrote an app's own components/build.gradle" \
  || { case "$LM_ERROR" in *"already has components/build.gradle"*) case_ok ;; *) case_bad "lm_apply_port: $LM_ERROR" ;; esac; }
# An app that lacks a port file is refused, with the reason.
rm "$T/ported/src/jsMain/kotlin/device/Main.kt"
lm_apply_port "$P" && case_bad "lm_apply_port took an app without device/Main.kt" || { case "$LM_ERROR" in *"no src/jsMain/kotlin/device/Main.kt to port"*) case_ok ;; *) case_bad "lm_apply_port: $LM_ERROR" ;; esac; }

# H2 (the slice 2 review): the ported guest's libraries are in the publish list. Only app-0.5/build.gradle
# (and the lines' dependencies-* files) name them; no host module's closure carries them.
PUBLISH_LIST="$(lm_publish_modules "$REPO")"
for m in keliver-compose-core-compose keliver-compose-icons-core-compose \
    keliver-compose-root-composeui keliver-compose-coil-compose keliver-compose-material3-overlays-compose \
    keliver-compose-material3-pickers-compose keliver-compose-icons-extended-compose \
    keliver-compose-icons-extended-composeui; do
  printf '%s\n' "$PUBLISH_LIST" | grep -qxF ":$m" && case_ok || case_bad "publish list lacks :$m"
done
# MS4-32 slice 3b: the generator (tool mode), the annotation and the tooling and libraries the app's component modules'
# plugins add by coordinate (no project dependency of a published module names them) are roots too.
for m in keliver-compose-generator keliver-compose-annotations keliver-tooling-codegen keliver-tooling-schema keliver-schema \
    keliver-runtime keliver-widget keliver-protocol-guest keliver-protocol-host keliver-widget-composeui keliver-compose-values \
    keliver-compose-core-schema keliver-compose-core-widget keliver-compose-core-modifiers keliver-gradle-plugin \
    keliver-saved-enums-compiler; do
  printf '%s\n' "$PUBLISH_LIST" | grep -qxF ":$m" && case_ok || case_bad "publish list lacks :$m (the app's component modules)"
done
# MS4-14b: the 0.5 guest the device-target scaffolder writes (keliver-c8-rehearsal.sh's app) names the root's protocol guest; only
# that scaffolder's file names it, so the list scans it.
printf '%s\n' "$PUBLISH_LIST" | grep -qxF ":keliver-compose-root-protocol-guest" && case_ok || case_bad "publish list lacks :keliver-compose-root-protocol-guest (keliver-new-device-target.sh's guest)"
# publish.sh publishes every plugin marker (the modules apply several dev.keliver.* plugins by id): both platforms.
for p in android ios; do
  grep -E "^  $p\) +PUBLICATIONS=" "$HERE/publish.sh" | grep -q "pluginMaven,pluginMarkers" && case_ok || case_bad "publish.sh's $p publications lack pluginMaven,pluginMarkers"
done
grep -q "wanted.contains('pluginMarkers')" "$HERE/publish.init.gradle" && grep -q "endsWith('PluginMarkerMaven')" "$HERE/publish.init.gradle" && case_ok \
  || case_bad "publish.init.gradle does not expand pluginMarkers to the plugins' marker publications"

# MS4-32 slice 3b: manifest-key100.sh (the bundle's signed manifest names key 100 at the app lock's level).
printf '{"level": 3, "widgets": {}}' > "$T/app.lock.json"
printf '{"metadata":{"keliver.compose":"10@19,100@3,values@1"}}' > "$T/m-ok.json"
out="$(bash "$HERE/manifest-key100.sh" "$T/m-ok.json" "$T/app.lock.json" 2>&1)" && [ "$out" = "keliver.compose 100@3 (the app lock's level 3)" ] \
  && case_ok || case_bad "manifest-key100.sh refused a manifest at the lock's level: $out"
printf '{"metadata":{"keliver.compose":"10@19,100@2,values@1"}}' > "$T/m-low.json"
out="$(bash "$HERE/manifest-key100.sh" "$T/m-low.json" "$T/app.lock.json" 2>&1)" && case_bad "manifest-key100.sh took 100@2 against a lock at level 3" \
  || { case "$out" in *"names 100@2, the app lock's level is 3"*) case_ok ;; *) case_bad "manifest-key100.sh: $out" ;; esac; }
printf '{"metadata":{"keliver.compose":"10@19,values@1"}}' > "$T/m-none.json"
out="$(bash "$HERE/manifest-key100.sh" "$T/m-none.json" "$T/app.lock.json" 2>&1)" && case_bad "manifest-key100.sh took a manifest with no key 100" \
  || { case "$out" in *"does not name key 100"*) case_ok ;; *) case_bad "manifest-key100.sh: $out" ;; esac; }
printf '{"metadata":{}}' > "$T/m-bare.json"
bash "$HERE/manifest-key100.sh" "$T/m-bare.json" "$T/app.lock.json" >/dev/null 2>&1 && case_bad "manifest-key100.sh took a manifest with no keliver.compose" || case_ok
printf '{"metadata":{"keliver.compose":"100@3,100@3"}}' > "$T/m-dup.json"
bash "$HERE/manifest-key100.sh" "$T/m-dup.json" "$T/app.lock.json" >/dev/null 2>&1 && case_bad "manifest-key100.sh took key 100 twice" || case_ok
# The checked-in lock: level 1 today, which R2b's N (the host declares 100@N, v7's manifest asks for 100@N+1) reads from the bundle.
grep -q '"level": [0-9]' "$REF/app-0.5/components/keliver-app.lock.json" && case_ok || case_bad "app-0.5's app lock has no level"

# Every script of the route parses (slice 1 shipped one that did not).
for f in "$HERE"/*.sh; do
  /bin/bash -n "$f" 2>/dev/null && case_ok || case_bad "bash -n $(basename "$f")"
done

if [ "$fail" -eq 0 ]; then
  echo "local-maven route-test: $pass cases hold"
else
  echo "local-maven route-test: $fail of $((pass + fail)) cases FAILED:${failed#;}"
  exit 1
fi
