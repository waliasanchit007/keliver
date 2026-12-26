# shellcheck shell=bash
# Copyright (C) 2026 Keliver contributors. Licensed under the Apache License, Version 2.0.
#
# keliver-runtime-line.sh: SOURCED (never run) by the scaffolders keliver-init,
# keliver-new-device-target.sh, keliver-new-production-host.sh and keliver-new-ios-host.sh, and by
# keliver-app-wrapper.sh and keliver-new-editor.sh (which only checks the line: it writes both the 0.4
# and the 0.5 line since MS4-53 slice 3b). It sits beside them: in a Keliver checkout's scripts/ and in the tools
# bundle's bin/.
#
# Which Zipline an app builds on follows its Keliver version (appRuntime.keliverVersion), never a
# mix: the fork's modules declare upstream's capabilities, so Gradle refuses a classpath with both.
#  - Before 0.5.0 (the 0.4.x libraries on Maven Central, built against it): upstream Zipline,
#    app.cash.zipline 1.22.0 on Kotlin 2.2.0, QuickJS 2021.
#  - The 0.5 line (a 0.5.0 pre-release too): Keliver's Zipline fork (NF2; docs/GUEST_PROFILE.md),
#    dev.keliver.zipline 1.28.0-keliver.2, plugin id dev.keliver.zipline, on Kotlin 2.4.21, QuickJS
#    2026: the one engine, quickjs-2026. Guests link Kotlin's Long as a JavaScript BigInt
#    (-Xes-long-as-bigint), which only that engine runs.
# The rest of an app's toolchain follows the same line: KELIVER_TOOLCHAIN below, the ONE table of
# versions per line. No scaffolder keeps its own copy (docs/DEVICE_HOST.md, "Toolchain per line").
#
#   keliver_zipline_line <keliver version>
# picks the version's line: the newest of KELIVER_LINES whose <major>.<minor> is not newer than the
# version's (a version older than the oldest line takes the oldest: 0.3.x builds as 0.4.x does). It
# sets KELIVER_LINE (e.g. 0.5), KELIVER_ZIPLINE_FORK (true or false), ZIPLINE_GROUP and
# ZIPLINE_PLUGIN_ID, and TOOLCHAIN_<KEY> for every key of the table, from the line's column.
# A version past the newest line is REFUSED: this bundle cannot know that line's toolchain, and a
# guess would give the app an older line's Kotlin and Zipline against newer libraries. The one
# exception is a -SNAPSHOT of the minor right after the newest line (0.6.0-SNAPSHOT while 0.5 is the
# newest), which a checkout builds before its line is added: it takes the newest line, with a warning
# on stderr (also in KELIVER_LINE_WARNING). On refusal it returns 1 and sets KELIVER_LINE_ERROR (the
# message for the caller to print) and nothing else.
#
#   keliver_line_wrapper_properties <gradle-wrapper.properties>
# (after keliver_zipline_line) points that file's distributionUrl and distributionSha256Sum at the
# line's Gradle. On the 0.4 line it leaves templates/app-wrapper/wrapper.properties byte-identical.
#
#   keliver_line_image_dependencies <android|ios> <keliver version>
# (after keliver_zipline_line) prints a host's image dependencies, one Gradle line each, for the
# templates' @@IMAGE_DEPENDENCIES@@. Where the line's COIL is '-': keliver-image, which brings Coil,
# its fetcher (OkHttp on Android; Ktor with the Darwin engine on iOS) and okio at the versions
# Keliver's libraries use. Otherwise Coil at COIL (and on iOS Ktor's Darwin engine at KTOR).
#
#   keliver_compose_groups_missing_report <pickers: true|false> <overlays: true|false>
# (0.5 line and later) prints the generated groups a host scaffolded with these flags does not ship, and
# what a screen loses with each: a host's groups are fixed until its next store release.
#
#   keliver_version_at_least <have> <want>
# true when version <have> is <want> or newer, by its numeric fields (9.7.0 >= 9.5.0, 8.13 < 9.0).
#
#   keliver_compose_groups_check <keliver.portal.json> <pickers: true|false> <overlays: true|false>
# (0.5 line and later; MS4-53 slice 2, owner decision 7) the app's generated group set, which the relay's
# GET /compose-catalog serves to the editor: core, coil, values and icons-core (D4), plus material3-pickers
# and material3-overlays for --pickers and --overlays. Sets KELIVER_COMPOSE_GROUPS (the host's set, as a
# JSON array) and KELIVER_COMPOSE_GROUPS_ACTION: `write` (the file names no composeGroups: the host's set
# is written there), `keep` (it names this set, or a part of it: the editor offers no group a host lacks;
# KELIVER_COMPOSE_GROUPS_NOTE then says which groups this host ships that the file does not name). REFUSED
# (returns 1, KELIVER_COMPOSE_GROUPS_ERROR) when the file names a group this host would not ship: the
# editor would offer widgets it cannot draw. Needs python3, as the scaffolders do.
#
#   keliver_compose_groups_write <keliver.portal.json>
# (after keliver_compose_groups_check said `write`) sets composeGroups in the file (indent 2, key order
# kept), through a temporary file and a rename. Returns 1 when it cannot.
#
#   keliver_app_name <app root>
# prints the app's own name, as its bundles are signed for it (keliver.app) and its 0.5 hosts check it:
# "appName" in keliver.portal.json, where keliver-new-publish-target.sh writes it once, so that renaming the
# Gradle project later changes neither; without one, rootProject.name, which is what would be written there.
# Prints nothing when that is no name of this form (letters, digits, '.', '_' and '-', at most 64, a letter or
# digit first). Returns 1, printing the value, for an appName that is not.

# The toolchain of each line: one row per key, one column per line, the lines named in the LINE row
# (oldest first; KELIVER_LINES is read from it). A line is a <major>.<minor>, and every Keliver
# version on it builds with its column. Once a version on a line is released its column does not
# change: a new toolchain is a new column. keliver-runtime-line-selftest.sh compares the column of
# the version this checkout builds next (CHANGELOG.md's "Unreleased (X.Y.Z)") with its catalog.
#  - 0.4 (and older): the 0.4.x libraries on Maven Central, upstream Zipline.
#  - 0.5: Keliver's Zipline fork (NF2).
# Evidence for the 0.5 line (measured 2026-11-22, docs/DEVICE_HOST.md, "Toolchain per line"):
#  - AGP 9.3.3: androidx.compose.ui/foundation/material 1.12.1 (what Compose Multiplatform 1.12.2
#    resolves to on Android) declare minAndroidGradlePluginVersion=9.1.0 in their AAR metadata; 9.3.3
#    is the AGP Keliver 0.5.0 itself builds with (gradle/libs.versions.toml; 9.3.1 can dex an
#    unverifiable class that crashes at launch, PR #300).
#  - compileSdk 37: those AARs, and the fork's zipline-android and zipline-loader-android, declare
#    minCompileSdk=37. targetSdk is not required by any of them: 36, the level Keliver's sample targets.
#  - Gradle 9.7.1: AGP 9.3 refuses a Gradle older than 9.5.0 (its VersionCheckPlugin's
#    GRADLE_MIN_VERSION; 8.13 for AGP 8.12.0). 9.7.1 is Keliver's own wrapper, sha256 from it.
#  - JDK 17: unchanged (AGP 8 and 9 both run on 17; the host compiles for 17).
#  - Kotlin, Compose Multiplatform, coroutines, serialization, OkHttp: Keliver's version catalog.
#    ZIPLINE: the fork's RELEASE_VERSION, ZIPLINE_GROUP its group (and Gradle plugin id).
#  - COIL and KTOR '-': the line's hosts take Coil, its network fetcher and (iOS) Ktor's Darwin
#    engine from dev.keliver:keliver-image at the app's Keliver version, so they always match what
#    Keliver's own libraries resolve (keliver_line_image_dependencies). The 0.4 line pins them, as
#    its templates always did.
# AGP_MIN is the oldest AGP the line builds on: the higher of what its libraries accept (their AARs'
# minAndroidGradlePluginVersion: 9.1.0 on 0.5) and Google's minimum for its compileSdk (9.1.1 for 37.0:
# https://developer.android.com/build/releases/about-agp, "Minimum versions of tools for Android API
# level"); '-': not measured for the 0.4 line. For an embedded host, whose AGP is the app's. GRADLE_MIN is the
# line's AGP's own floor, for the warning about an app's older wrapper.
# shellcheck disable=SC2034 # read by keliver_zipline_line below
KELIVER_TOOLCHAIN='
LINE           0.4       0.5
ZIPLINE_GROUP  app.cash.zipline dev.keliver.zipline
ZIPLINE        1.22.0    1.28.0-keliver.2
KOTLIN         2.2.0     2.4.21
COMPOSE        1.8.2     1.12.2
COROUTINES     1.10.2    1.11.0
SERIALIZATION  1.9.0     1.13.0
OKHTTP         5.1.0     5.5.1
COIL           3.3.0     -
KTOR           3.1.0     -
AGP            8.12.0    9.3.3
AGP_MIN        -         9.1.1
COMPILE_SDK    35        37
TARGET_SDK     35        36
JDK            17        17
GRADLE         9.0.0     9.7.1
GRADLE_SHA256  8fad3d78296ca518113f3d29016617c7f9367dc005f932bd9d93bf45ba46072b acd53f1edaf02f1a8ff99879f8a34b302661a057d9b063ae9e35b552f804d20a
GRADLE_MIN     8.13      9.5.0
'
# The line names, oldest first, from the table's LINE row.
KELIVER_LINES="$(sed -n 's/^LINE[[:space:]]*//p' <<< "$KELIVER_TOOLCHAIN" | tr -s ' \t' ' ')"

keliver_zipline_line() {
  local v="${1:-}" major minor suffix line lmajor lminor idx=0 i last newest
  local -a lines fields
  KELIVER_LINE_ERROR=""; KELIVER_LINE_WARNING=""
  if ! [[ "$v" =~ ^([0-9]+)\.([0-9]+)\.([0-9]+)([-.+][A-Za-z0-9.+-]*)?$ ]]; then
    KELIVER_LINE_ERROR="the Keliver version '$v' does not start with <major>.<minor>.<patch>."
    return 1
  fi
  major=$((10#${BASH_REMATCH[1]})); minor=$((10#${BASH_REMATCH[2]})); suffix="${BASH_REMATCH[4]}"
  read -r -a lines <<< "$KELIVER_LINES"
  [ "${#lines[@]}" -gt 0 ] || { KELIVER_LINE_ERROR="keliver-runtime-line.sh: the table names no line."; return 1; }
  # The newest line not newer than the version, by <major>.<minor> (0.5.0-SNAPSHOT is on 0.5).
  for i in "${!lines[@]}"; do
    line="${lines[$i]}"; lmajor=$((10#${line%%.*})); lminor=$((10#${line#*.}))
    if [ "$major" -gt "$lmajor" ] || { [ "$major" -eq "$lmajor" ] && [ "$minor" -ge "$lminor" ]; }; then idx=$i; fi
  done
  last=$((${#lines[@]} - 1)); newest="${lines[$last]}"
  lmajor=$((10#${newest%%.*})); lminor=$((10#${newest#*.}))
  if [ "$idx" -eq "$last" ] && { [ "$major" -ne "$lmajor" ] || [ "$minor" -ne "$lminor" ]; }; then
    if [ "$major" -eq "$lmajor" ] && [ "$minor" -eq $((lminor + 1)) ] && [ "$suffix" = -SNAPSHOT ]; then
      KELIVER_LINE_WARNING="warning: Keliver $v is past the newest line this tools bundle knows ($newest): it gets the $newest line's toolchain. Scaffold again with a tools bundle that knows $major.$minor before releasing it."
      echo "$KELIVER_LINE_WARNING" >&2
    else
      KELIVER_LINE_ERROR="this tools bundle knows Keliver lines up to $newest; Keliver $v needs a newer tools bundle (it cannot know that line's toolchain)."
      return 1
    fi
  fi
  KELIVER_LINE="${lines[$idx]}"
  while read -r -a fields; do
    [ "${#fields[@]}" -gt 0 ] && [ "${fields[0]}" != LINE ] || continue
    printf -v "TOOLCHAIN_${fields[0]}" '%s' "${fields[$((idx + 1))]:-}"
  done <<< "$KELIVER_TOOLCHAIN"
  ZIPLINE_GROUP="$TOOLCHAIN_ZIPLINE_GROUP"
  ZIPLINE_PLUGIN_ID="$TOOLCHAIN_ZIPLINE_GROUP"
  if [ "$ZIPLINE_GROUP" = app.cash.zipline ]; then KELIVER_ZIPLINE_FORK=false; else KELIVER_ZIPLINE_FORK=true; fi
  return 0
}

keliver_line_wrapper_properties() {
  local f="${1:?gradle-wrapper.properties}" tmp
  [ -n "${TOOLCHAIN_GRADLE:-}" ] && [ -n "${TOOLCHAIN_GRADLE_SHA256:-}" ] || return 1
  [ -f "$f" ] || return 1
  tmp="$f.tmp.$$"
  sed -e "s#^distributionUrl=.*#distributionUrl=https\\\\://services.gradle.org/distributions/gradle-${TOOLCHAIN_GRADLE}-bin.zip#" \
      -e "s#^distributionSha256Sum=.*#distributionSha256Sum=${TOOLCHAIN_GRADLE_SHA256}#" "$f" > "$tmp" \
    && mv "$tmp" "$f" || { rm -f "$tmp"; return 1; }
}

keliver_line_image_dependencies() {
  local platform="${1:-}" kv="${2:-}"
  [ -n "${TOOLCHAIN_COIL:-}" ] && [ -n "$kv" ] || return 1
  if [ "$TOOLCHAIN_COIL" = - ]; then
    case "$platform" in
      android) echo "implementation 'dev.keliver:keliver-image:$kv' // Coil and its OkHttp fetcher, at the versions Keliver's libraries use" ;;
      ios) echo "implementation 'dev.keliver:keliver-image:$kv' // Coil, its Ktor fetcher and Ktor's Darwin engine, at Keliver's versions" ;;
      *) return 1 ;;
    esac
    return 0
  fi
  case "$platform" in
    android)
      echo "implementation 'io.coil-kt.coil3:coil-compose-core:$TOOLCHAIN_COIL'"
      echo "implementation 'io.coil-kt.coil3:coil-network-okhttp:$TOOLCHAIN_COIL'" ;;
    ios)
      [ -n "${TOOLCHAIN_KTOR:-}" ] && [ "$TOOLCHAIN_KTOR" != - ] || return 1
      echo "implementation 'io.coil-kt.coil3:coil-compose-core:$TOOLCHAIN_COIL'"
      echo "implementation 'io.coil-kt.coil3:coil-network-ktor3:$TOOLCHAIN_COIL' // images over the network"
      echo "implementation 'io.ktor:ktor-client-darwin:$TOOLCHAIN_KTOR'           // coil's network engine on iOS" ;;
    *) return 1 ;;
  esac
}

# WARNING: the python program below sits in a quoted heredoc inside $(...). bash 3.2 (macOS /bin/bash)
# still scans that heredoc for quote and parenthesis balance, so ONE unbalanced single quote or
# parenthesis in it (an apostrophe in a message: do not write "host's" or "doesn't") makes this whole
# file fail to source, with a syntax error far from the cause. Write messages without apostrophes;
# the selftests run under /bin/bash to catch it (a hosted runner may put a newer bash first).
keliver_compose_groups_check() {
  local file="${1:-}" pickers="${2:-false}" overlays="${3:-false}" out
  KELIVER_COMPOSE_GROUPS=""; KELIVER_COMPOSE_GROUPS_ACTION=""; KELIVER_COMPOSE_GROUPS_NOTE=""; KELIVER_COMPOSE_GROUPS_ERROR=""
  out="$(python3 - "$file" "$pickers" "$overlays" <<'PY'
import json, sys
path, pickers, overlays = sys.argv[1], sys.argv[2] == 'true', sys.argv[3] == 'true'
host = ['core', 'coil', 'values', 'icons-core']
if pickers: host.append('material3-pickers')
if overlays: host.append('material3-overlays')
flag = {'material3-pickers': '--pickers', 'material3-overlays': '--overlays'}
try:
    with open(path, encoding='utf-8') as f:
        cfg = json.load(f)
except Exception as e:
    print('ERROR keliver.portal.json cannot be read or parsed (%s: %s).' % (type(e).__name__, e)); sys.exit(1)
have = cfg.get('composeGroups') if isinstance(cfg, dict) else None
print(json.dumps(host))
if have is None:
    print('write'); sys.exit(0)
if not isinstance(have, list) or not all(isinstance(g, str) for g in have):
    print('ERROR composeGroups in keliver.portal.json is not a list of group names: %s' % json.dumps(have)); sys.exit(1)
if 'core' not in have:
    print('ERROR composeGroups in keliver.portal.json must name core (the generated root requires it, and the relay refuses a set without it): %s' % json.dumps(have)); sys.exit(1)
lacking = [g for g in have if g not in host]
if lacking:
    flags = ' '.join(flag[g] for g in lacking if g in flag)
    fix = ('Pass %s, or remove them from composeGroups.' % flags) if flags else 'Remove them from composeGroups.'
    print('ERROR composeGroups in keliver.portal.json names %s, which this host would not ship, so the editor would offer '
          'widgets it cannot draw. %s' % (', '.join(lacking), fix)); sys.exit(1)
print('keep')
extra = [g for g in host if g not in have]
if extra:
    print('note: this host ships %s, which composeGroups in keliver.portal.json does not name: the editor does not offer them. '
          'Add them there once every host of this app ships them.' % ', '.join(extra))
PY
)" || { KELIVER_COMPOSE_GROUPS_ERROR="$(printf '%s\n' "$out" | sed -n 's/^ERROR //p' | head -1)"; [ -n "$KELIVER_COMPOSE_GROUPS_ERROR" ] || KELIVER_COMPOSE_GROUPS_ERROR="the app's group set could not be read (python3 is required)"; return 1; }
  KELIVER_COMPOSE_GROUPS="$(printf '%s\n' "$out" | sed -n 1p)"
  KELIVER_COMPOSE_GROUPS_ACTION="$(printf '%s\n' "$out" | sed -n 2p)"
  KELIVER_COMPOSE_GROUPS_NOTE="$(printf '%s\n' "$out" | sed -n 3p)"
  return 0
}

keliver_compose_groups_write() {
  local file="${1:-}"
  [ -n "$KELIVER_COMPOSE_GROUPS" ] || return 1
  python3 - "$file" "$KELIVER_COMPOSE_GROUPS" <<'PY'
import json, os, sys
path, groups = sys.argv[1], json.loads(sys.argv[2])
with open(path, encoding='utf-8') as f:
    cfg = json.load(f)
cfg['composeGroups'] = groups
tmp = path + '.keliver-tmp'
with open(tmp, 'w', encoding='utf-8') as f:
    f.write(json.dumps(cfg, indent=2, ensure_ascii=False) + '\n')
os.replace(tmp, path)
PY
}

keliver_compose_groups_missing_report() {
  local pickers="${1:-false}" overlays="${2:-false}"
  echo "  cannot show      a published screen that uses one of these is refused (compose-missing) until you ship a new build of this host:"
  [ "$overlays" = true ] || echo "    material3-overlays   AlertDialog, DropdownMenu, sheets, search bars, tooltips (scaffold with --overlays)"
  [ "$pickers" = true ] || echo "    material3-pickers    date and time pickers and their dialogs (scaffold with --pickers)"
  echo "    icons-extended       Material icons outside the core set (no flag)"
}

keliver_version_at_least() {
  local have="${1:-}" want="${2:-}" i h w
  local -a hs ws
  IFS=. read -r -a hs <<< "${have%%[-+]*}"; IFS=. read -r -a ws <<< "${want%%[-+]*}"
  for i in 0 1 2; do
    h="${hs[$i]:-0}"; w="${ws[$i]:-0}"
    [[ "$h" =~ ^[0-9]+$ && "$w" =~ ^[0-9]+$ ]] || return 1
    h=$((10#$h)); w=$((10#$w))
    [ "$h" -gt "$w" ] && return 0
    [ "$h" -lt "$w" ] && return 1
  done
  return 0
}

keliver_app_name() {
  local app="${1:-}" name="" f re='^[A-Za-z0-9][A-Za-z0-9._-]{0,63}$'
  name="$(python3 -c 'import json, sys
v = json.load(open(sys.argv[1], encoding="utf-8")).get("appName")
print("" if v is None else v if isinstance(v, str) and v else json.dumps(v) + " (no text)")' "$app/keliver.portal.json" 2>/dev/null || true)"
  if [ -n "$name" ]; then
    printf '%s\n' "$name"
    [[ "$name" =~ $re ]] || return 1
    return 0
  fi
  for f in "$app/settings.gradle" "$app/settings.gradle.kts"; do
    [ -f "$f" ] || continue
    name="$( { sed -n "s/^[[:space:]]*rootProject\.name[[:space:]]*=[[:space:]]*['\"]\([^'\"]*\)['\"].*/\1/p" "$f" || true; } | head -1)"
    [ -n "$name" ] && break
  done
  if [[ "$name" =~ $re ]]; then printf '%s\n' "$name"; fi
  return 0
}
