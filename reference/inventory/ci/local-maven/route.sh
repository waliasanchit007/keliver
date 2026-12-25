# shellcheck shell=bash
# shellcheck disable=SC2034 # KELIVER_LOCAL_*, LM_ERROR: set here, read by the scripts that source this
#
# The reference app's local-maven route: SOURCED (never run) by ci/prepare.sh and ci/ios.sh when
# KELIVER_LOCAL_MAVEN names the repository ci/local-maven/publish.sh wrote (this checkout's
# libraries), and by publish.sh for the version it publishes them at (lm_publish_version). The
# other two routes take the libraries from Maven Central, at the app's own version
# (reference/inventory/app/keliver.portal.json):
#  - published-only (KELIVER_SCAFFOLD_FROM=zip): the tools zip's scaffolders;
#  - repo-scaffold (KELIVER_SCAFFOLD_FROM=repo): this checkout's scaffolders.
# local-maven is repo-scaffold with this checkout's libraries: the scaffolders are this checkout's,
# and the app, its Android host and its iOS host resolve dev.keliver:* ONLY from the local
# repository (Gradle's exclusiveContent), at the version publish.sh gave it. That version is on the
# line of the next release (0.5.0-local.<commit> is on 0.5), so the app moves to that line's
# toolchain (keliver-runtime-line.sh): Kotlin, Compose, Keliver's Zipline fork, -Xes-long-as-bigint
# and the Gradle wrapper. The edits themselves are local_maven.py's.
#
#   lm_publish_modules <checkout>    prints the project paths publish.sh publishes (with what they need):
#                                   the artifacts the legacy app, the 0.5 port, the hosts' templates and
#                                   each line's widget libraries name
#   lm_publish_version <checkout> <commit>
#                                   sets LM_PUBLISH_VERSION, the version publish.sh gives the libraries:
#                                   KELIVER_VERSION (RedwoodBuildPlugin.kt) on the line this checkout
#                                   builds, then -local.<commit's first 12>; 1 with LM_ERROR set
#   lm_load                         reads $KELIVER_LOCAL_MAVEN/keliver-ref-app.env (KELIVER_LOCAL_VERSION,
#                                   KELIVER_LOCAL_COMMIT, KELIVER_LOCAL_SECONDS) and the line's
#                                   toolchain; 1 with LM_ERROR set when it cannot
#   lm_route_label                  one line naming the route, for the results
#   lm_marker                       the line keliver-treehouse-host logs when a host starts
#                                   (HostBuild.kt): what the device checks look for
#   lm_publish_target               the publish wiring's scaffolder on this route (this checkout's)
#   lm_relay_kit <dir> <log>        this checkout's keliver-portal and relay, laid out in <dir> (its
#                                   bin/keliver-portal is the route's portal); 1 with LM_ERROR set
#   lm_port_files                   the files of the port (reference/inventory/app-0.5), one path per line,
#                                   relative to an app's root: the app's two screens as the migration tool
#                                   writes them, device/Main.kt and build.gradle on the generated libraries
#   lm_apply_port <app-dir>         MS4-32 slice 2: lays the port over a bootstrapped app (the app is
#                                   the legacy one until this runs), BEFORE lm_move_app; 1 with LM_ERROR set
#   lm_move_app <app-dir>           moves a bootstrapped app onto KELIVER_LOCAL_VERSION and its line,
#                                   dev.keliver from the local repository only; 1 with LM_ERROR set
#   lm_add_repository <settings.gradle>
#                                   the same repository, first, in a scaffolded host's
#                                   dependencyResolutionManagement; 1 with LM_ERROR set
#   lm_check_artifacts <dependency-report> <out>
#                                   every dev.keliver artifact the report names is at
#                                   KELIVER_LOCAL_VERSION (the list goes to <out>); 1 with LM_ERROR set
LM_HERE="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd -P)"
LM_REPO="$(cd "$LM_HERE/../../../.." && pwd -P)"
LM_ERROR=""

# The artifacts the app, its port and its hosts name, as the checkout's project paths, one per line
# (publish.sh publishes them and what they need): the legacy app's and the 0.5 port's build files,
# the hosts' templates and each line's widget libraries (dependencies, dependencies-*).
lm_publish_modules() {
  local root="${1:?checkout}"
  {
    grep -hoE "dev\.keliver:[a-z0-9-]+:" "$root/reference/inventory/app/build.gradle" \
      "$root/reference/inventory/app-0.5/build.gradle" \
      "$root/scripts/templates/production-host/build.gradle" "$root/scripts/templates/ios-host/build.gradle" \
      "$root"/scripts/templates/production-host/src/line-*/dependencies*
    # MS4-14b: the guest's build file the device-target scaffolder writes (keliver-new-device-target.sh: the 0.5 line's
    # keliver-compose-root-protocol-guest, which no other file here names; scripts/keliver-c8-rehearsal.sh's guest needs it).
    grep -hoE "dev\.keliver:[a-z0-9-]+:" "$root/scripts/keliver-new-device-target.sh"
    echo "dev.keliver:keliver-image:"
    # The 0.5 line's optional product groups, guest side (an app that uses AsyncImage, a sheet or tooltip, a
    # picker or an extended icon names these; the reference app's own build files do not, and the hosts' templates
    # name only the composeui side, except for the extended icons, whose composeui module no template names
    # either: the host app adds it): publish them, or such an app fails to resolve against this route.
    echo "dev.keliver:keliver-compose-coil-compose:"
    echo "dev.keliver:keliver-compose-material3-overlays-compose:"
    echo "dev.keliver:keliver-compose-material3-pickers-compose:"
    echo "dev.keliver:keliver-compose-icons-extended-compose:"
    echo "dev.keliver:keliver-compose-icons-extended-composeui:"
    # The guest's build applies dev.keliver.compose-manifest (the 0.5 line's scaffolder): the plugin and its marker.
    echo "dev.keliver:keliver-gradle-plugin:"
    # The Kotlin compiler plugin that dev.keliver.compose-manifest adds to the guest's compilation by coordinate.
    echo "dev.keliver:keliver-saved-enums-compiler:"
    # MS4-32 slice 3b: the reference app's app component (dev.keliver.app-components and the generator plugins
    # its modules apply). The plugins add these as published coordinates at their own version, which no project
    # dependency of a published module names, so each is a root: the generator (tool mode, MS4-54), the tooling
    # the schema and generator plugins run, and the libraries those plugins' generated modules depend on.
    echo "dev.keliver:keliver-compose-generator:"
    echo "dev.keliver:keliver-compose-annotations:"
    echo "dev.keliver:keliver-tooling-codegen:"
    echo "dev.keliver:keliver-tooling-schema:"
    echo "dev.keliver:keliver-schema:"
    echo "dev.keliver:keliver-runtime:"
    echo "dev.keliver:keliver-widget:"
    echo "dev.keliver:keliver-protocol-guest:"
    echo "dev.keliver:keliver-protocol-host:"
    echo "dev.keliver:keliver-widget-composeui:"
    echo "dev.keliver:keliver-compose-values:"
    echo "dev.keliver:keliver-compose-core-schema:"
    echo "dev.keliver:keliver-compose-core-widget:"
    echo "dev.keliver:keliver-compose-core-modifiers:"
  } | cut -d: -f2 | sort -u | while read -r m; do
    if [ -f "$root/$m/build.gradle" ] || [ -f "$root/$m/build.gradle.kts" ]; then echo ":$m"; fi
  done
}

# The version is KELIVER_VERSION, the build's own default (RedwoodBuildPlugin.kt; no CHANGELOG
# heading is read), without a suffix. Its number is only a label; its LINE is what matters, since
# the scaffolders and lm_load give the app that line's toolchain (keliver-runtime-line.sh). So the
# line must be the one this checkout's libraries are built with: the one whose Kotlin and Zipline
# are gradle/libs.versions.toml's. KELIVER_VERSION is the LAST release until a release bumps it
# (0.4.1, on the 0.4 line, while main builds the 0.5 line), so when its line's toolchain is not the
# catalog's the version is the first of the newest line that has it: 0.5.0-local.<commit> today.
lm_publish_version() {
  local root="${1:?checkout}" commit="${2:?commit}" kv kotlin zipline base="" i
  local -a lines
  LM_ERROR=""; LM_PUBLISH_VERSION=""
  kv="$(sed -nE 's/^private const val KELIVER_VERSION = "([^"]+)".*/\1/p' \
    "$root/build-support/src/main/kotlin/dev/keliver/buildsupport/RedwoodBuildPlugin.kt" 2>/dev/null | head -1)"
  kv="${kv%%[-+]*}"
  kotlin="$(sed -nE 's/^kotlin = "([^"]+)".*/\1/p' "$root/gradle/libs.versions.toml" 2>/dev/null | head -1)"
  zipline="$(sed -nE 's/^zipline = "([^"]+)".*/\1/p' "$root/gradle/libs.versions.toml" 2>/dev/null | head -1)"
  if [ -z "$kv" ]; then LM_ERROR="$root names no KELIVER_VERSION in build-support's RedwoodBuildPlugin.kt"; return 1; fi
  if [ -z "$kotlin" ] || [ -z "$zipline" ]; then
    LM_ERROR="$root/gradle/libs.versions.toml names no kotlin or zipline version"; return 1
  fi
  # shellcheck source=../../../../scripts/keliver-runtime-line.sh
  . "$LM_REPO/scripts/keliver-runtime-line.sh"
  if keliver_zipline_line "$kv" 2>/dev/null && [ "$TOOLCHAIN_KOTLIN" = "$kotlin" ] && [ "$TOOLCHAIN_ZIPLINE" = "$zipline" ]; then
    base="$kv"
  else
    read -r -a lines <<< "$KELIVER_LINES"
    for (( i = ${#lines[@]} - 1; i >= 0; i-- )); do
      if keliver_zipline_line "${lines[$i]}.0" 2>/dev/null && [ "$TOOLCHAIN_KOTLIN" = "$kotlin" ] \
          && [ "$TOOLCHAIN_ZIPLINE" = "$zipline" ]; then
        base="${lines[$i]}.0"; break
      fi
    done
  fi
  if [ -z "$base" ]; then
    LM_ERROR="this checkout builds with Kotlin $kotlin and Zipline $zipline, and no line of scripts/keliver-runtime-line.sh ($KELIVER_LINES) has them: add the next line's column"
    return 1
  fi
  LM_PUBLISH_VERSION="$base-local.${commit:0:12}"
  return 0
}

lm_load() {
  local env="${KELIVER_LOCAL_MAVEN:-}/keliver-ref-app.env"
  LM_ERROR=""
  if [ -z "${KELIVER_LOCAL_MAVEN:-}" ] || [ ! -f "$env" ]; then
    LM_ERROR="KELIVER_LOCAL_MAVEN (${KELIVER_LOCAL_MAVEN:-unset}) has no keliver-ref-app.env: run ci/local-maven/publish.sh first"
    return 1
  fi
  KELIVER_LOCAL_VERSION="$(sed -n 's/^KELIVER_LOCAL_VERSION=//p' "$env")"
  KELIVER_LOCAL_COMMIT="$(sed -n 's/^KELIVER_LOCAL_COMMIT=//p' "$env")"
  KELIVER_LOCAL_SECONDS="$(sed -n 's/^KELIVER_LOCAL_SECONDS=//p' "$env")"
  [ -n "$KELIVER_LOCAL_VERSION" ] || { LM_ERROR="$env names no KELIVER_LOCAL_VERSION"; return 1; }
  # shellcheck source=../../../../scripts/keliver-runtime-line.sh
  . "$LM_REPO/scripts/keliver-runtime-line.sh"
  keliver_zipline_line "$KELIVER_LOCAL_VERSION" || { LM_ERROR="$KELIVER_LINE_ERROR"; return 1; }
  return 0
}

lm_route_label() {
  echo "local-maven: this checkout's scripts/, relay (portal-relay) and libraries (dev.keliver:*:$KELIVER_LOCAL_VERSION from $KELIVER_LOCAL_MAVEN; the $KELIVER_LINE line: $ZIPLINE_GROUP $TOOLCHAIN_ZIPLINE, Kotlin $TOOLCHAIN_KOTLIN); the app is its port onto the generated API (app-0.5)"
}

lm_marker() {
  echo "keliver-treehouse-host $KELIVER_LOCAL_VERSION"
}

# The publish wiring's scaffolder on this route: this checkout's. The published 0.3.18 zip's
# keliver-new-publish-target.sh accepts only upstream Zipline's plugin (app.cash.zipline) and
# refuses an app on the fork's line.
lm_publish_target() {
  echo "$LM_REPO/scripts/keliver-new-publish-target.sh"
}

# The relay on this route: this checkout's keliver-portal and portal-relay, laid out as the tools
# bundle lays them out (bin/, relay/, editor/) in <dir>. The published 0.3.18 relay predates NF2:
# its bundles/index.json names no engine, which a host on the fork's line (quickjs-2026) reads as
# quickjs-2021 and skips (BundleIndex.kt's DEFAULT_ENGINE), so nothing would load. This relay
# copies the signed keliver.engine into the index. No editor is built: editor/ holds a placeholder
# page (the harness starts the portal with --no-editor-build). Gradle runs without a daemon, so
# nothing of it stays in memory for the emulator or the simulator.
lm_relay_kit() {
  local d="${1:?dir}" log="${2:?log}"
  LM_ERROR=""
  ( cd "$LM_REPO" && bash "$LM_REPO/scripts/ci-retry-on-resolution-flake.sh" ./gradlew --console=plain --no-daemon -q :portal-relay:installDist ) > "$log" 2>&1 \
    || { LM_ERROR="this checkout's portal-relay did not build (:portal-relay:installDist, $log)"; return 1; }
  rm -rf "$d" && mkdir -p "$d/bin" "$d/editor" \
    && cp -R "$LM_REPO/portal-relay/build/install/portal-relay" "$d/relay" \
    && cp "$LM_REPO/scripts/keliver-portal" "$LM_REPO/scripts/keliver-store-path.sh" "$LM_REPO/scripts/keliver-publish" "$d/bin/" \
    && chmod +x "$d/bin/keliver-portal" "$d/bin/keliver-store-path.sh" "$d/bin/keliver-publish" \
    && printf '<!doctype html><title>keliver</title><p>No editor on the local-maven route.</p>\n' > "$d/editor/index.html" \
    || { LM_ERROR="could not lay out the relay kit in $d"; return 1; }
  [ -x "$d/relay/bin/portal-relay" ] || { LM_ERROR="$d has no relay/bin/portal-relay"; return 1; }
  return 0
}

# The port (MS4-32 slice 2, docs/REFERENCE_APP.md): app/ stays the legacy app (the published-only proof,
# tools 0.3.18, Keliver 0.3.3); on this route the app is its port onto the generated API, which only the
# 0.5 libraries carry. app-0.5/ holds exactly the files that differ: the two screens, as portal-migrate
# writes them (PortOverlayTest pins them to the tool's output), device/Main.kt (no StyledText, the generated
# root's protocol factory) and build.gradle (the generated guest libraries). The logic/ files, the
# presenters, are the legacy app's own: they use no widget library.
lm_port_files() {
  printf '%s\n' build.gradle src/jsMain/kotlin/device/Main.kt src/jsMain/kotlin/logic/InventoryApp.kt src/jsMain/kotlin/logic/InventoryState.kt src/jsMain/kotlin/logic/ItemPresenter.kt src/jsMain/kotlin/screens/inventory.kt src/jsMain/kotlin/screens/item.kt
}

# MS4-32 slice 3b: the files the port ADDS to the app (nothing of the legacy app is at these paths): the app's own component
# modules (components, schema, widget, compose, composeui, root-schema, root-widget, root-protocol-guest, root-protocol-host:
# their build files, the component's source, the generated files and the two locks), one path per line, relative to an app's root.
lm_port_new_files() {
  # Plus logic/StockSummary.kt (NF5 A5's rows C1 and C2 start the app there: the legacy app has no such file; run 51269290372's
  # marked bundle did not compile without it).
  ( cd "$LM_REPO/reference/inventory/app-0.5" && { find components schema widget compose composeui root-schema root-widget \
      root-protocol-guest root-protocol-host -type f ! -path '*/build/*' ! -name '.DS_Store'; echo src/jsMain/kotlin/logic/StockSummary.kt; } | LC_ALL=C sort )
}

lm_apply_port() {
  local app="${1:?app dir}" port="$LM_REPO/reference/inventory/app-0.5" f
  LM_ERROR=""
  for f in $(lm_port_files); do
    [ -f "$port/$f" ] || { LM_ERROR="the port has no $f ($port)"; return 1; }
    [ -f "$app/$f" ] || { LM_ERROR="the app has no $f to port"; return 1; }
  done
  for f in $(lm_port_files); do
    cp "$port/$f" "$app/$f" || { LM_ERROR="could not copy $f into $app"; return 1; }
  done
  [ -n "$(lm_port_new_files)" ] || { LM_ERROR="the port has no component modules ($port)"; return 1; }
  for f in $(lm_port_new_files); do
    [ ! -e "$app/$f" ] || { LM_ERROR="the app already has $f: the port's component modules are new files"; return 1; }
    mkdir -p "$app/$(dirname "$f")" && cp "$port/$f" "$app/$f" || { LM_ERROR="could not copy $f into $app"; return 1; }
  done
  return 0
}

lm_move_app() {
  local app="${1:?app dir}" out
  LM_ERROR=""
  out="$(python3 "$LM_HERE/local_maven.py" move-app "$app" "$KELIVER_LOCAL_VERSION" "$KELIVER_LOCAL_MAVEN" \
      "$KELIVER_ZIPLINE_FORK" "$ZIPLINE_GROUP" "$ZIPLINE_PLUGIN_ID" "$TOOLCHAIN_ZIPLINE" "$TOOLCHAIN_KOTLIN" \
      "$TOOLCHAIN_COMPOSE" "$TOOLCHAIN_COROUTINES" "$TOOLCHAIN_SERIALIZATION" 2>&1)" \
    || { LM_ERROR="${out:-local_maven.py move-app failed}"; return 1; }
  # The line's Gradle: the line's AGP (TOOLCHAIN_AGP, 9.3.3 on 0.5) refuses a Gradle older than
  # TOOLCHAIN_GRADLE_MIN (9.5.0).
  keliver_line_wrapper_properties "$app/gradle/wrapper/gradle-wrapper.properties" \
    || { LM_ERROR="could not point the app's wrapper at Gradle $TOOLCHAIN_GRADLE"; return 1; }
  return 0
}

lm_add_repository() {
  local f="${1:?settings.gradle}" out
  LM_ERROR=""
  out="$(python3 "$LM_HERE/local_maven.py" add-repo "$f" "$KELIVER_LOCAL_MAVEN" 2>&1)" \
    || { LM_ERROR="${out:-local_maven.py add-repo failed}"; return 1; }
  return 0
}

lm_check_artifacts() {
  local report="${1:?dependency report}" out="${2:?out}" others
  LM_ERROR=""
  grep -oE 'dev\.keliver:[a-z0-9-]+:[0-9][0-9A-Za-z.+-]*' "$report" | sort -u > "$out"
  [ -s "$out" ] || { LM_ERROR="the dependency report names no dev.keliver artifact"; return 1; }
  others="$(grep -v ":$KELIVER_LOCAL_VERSION\$" "$out" || true)"
  [ -z "$others" ] || { LM_ERROR="not at $KELIVER_LOCAL_VERSION: $(echo "$others" | tr '\n' ' ')"; return 1; }
  return 0
}
