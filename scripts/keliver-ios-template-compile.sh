#!/usr/bin/env bash
#
# keliver-ios-template-compile: compile the Kotlin/Native code of the iOS host templates on this Mac,
# without xcodebuild, an app, a framework or a link step (each compile ends at a klib), so a compile
# error in a template is found here and not by GitHub's Macs an hour later.
#
#   bash scripts/keliver-ios-template-compile.sh [--line 0.5|0.4]... [--variant debug|release]...
#                                                [--test] [--work DIR] [--scaffolder FILE]
#   bash scripts/keliver-ios-template-compile.sh --self-check   (breaks scratch copies; each error must be found)
#
# For each line and variant it scaffolds a fixture app's host with keliver-new-ios-host.sh and runs
# compileKotlinIosSimulatorArm64 on it, with the line's own Gradle:
#   line 0.5   dev.keliver:* are THIS checkout's modules (Gradle's --include-build; nothing is published)
#   line 0.4   dev.keliver:* 0.4.1 from Maven Central, as an app on that line has them: this checkout's
#              own libraries are built with a newer Kotlin than that line's compiler can read
#   debug      src/timing and src/debuglink, as Xcode's Debug configuration compiles them, plus the
#              simulator tests (src/iosTest); on 0.5 also --pickers and --overlays
#   release    src/notiming and src/nodebuglink, as every build without Xcode's settings compiles them
# With --test the 0.5 line's debug variant also links and RUNS its simulator tests (src/iosTest; it boots a
# simulator if none runs). Do that before pushing a new or changed test there: compiling does not show that
# it passes, and GitHub's check runs them only after most of an hour.
# The embedded host (--embed) is scaffolded too and compared with the standalone one. Today they are the
# same Kotlin and the same Gradle files but for one constant (who owns Coil's image loader, 0.5), so one
# compile stands for both; if they ever differ in more, the embedded one is compiled as well.
#
# An error is printed with its place in the TEMPLATE (file:line), and in the scaffolded copy. Exit 0: all
# compiled (--test: and the tests passed); 1: something did not; 2: wrong usage or nothing could be scaffolded.
#
# Not covered: Swift (iosApp, KeliverScreen.swift), linking the app, iosArm64, the host's JVM tests, running
# the app, and a host with app components. keliver-new-ios-host-selftest.sh --build and CI do those.
#
# Needs macOS with Xcode INSTALLED: Kotlin/Native reads the simulator SDK's sqlite3.h from it.
# Uses the environment's JAVA_HOME (default: JDK 17), GRADLE_USER_HOME and KONAN_DATA_DIR. The work
# directory (default: build/ios-template-compile, disposable) is kept, so the next run compiles only what
# changed. --scaffolder FILE takes the templates of another copy of scripts/ (its keliver-new-ios-host.sh).
set -euo pipefail
ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd -P)"
SCAFFOLD="$ROOT/scripts/keliver-new-ios-host.sh"
die() { echo "keliver-ios-template-compile: $*" >&2; exit 2; }

LINE_SET=""; VARIANTS=""; SELF_CHECK=""; TEST=""; WORK="$ROOT/build/ios-template-compile"
while [ $# -gt 0 ]; do
  case "$1" in
    --line)
      case "${2:-}" in
        0.5|0.5.0) LINE_SET="$LINE_SET 0.5" ;;
        0.4|0.4.1) LINE_SET="$LINE_SET 0.4" ;;
        *) die "--line is 0.5 or 0.4 (got '${2:-}')" ;;
      esac; shift 2 ;;
    --variant)
      case "${2:-}" in debug|release) VARIANTS="$VARIANTS $2" ;; *) die "--variant is debug or release (got '${2:-}')" ;; esac
      shift 2 ;;
    --work) [ -n "${2:-}" ] || die "--work needs a directory"; WORK="$2"; shift 2 ;;
    --scaffolder)
      [ -f "${2:-}" ] || die "--scaffolder needs a keliver-new-ios-host.sh (got '${2:-}')"
      SCAFFOLD="$(cd "$(dirname "$2")" && pwd -P)/$(basename "$2")"; shift 2 ;;
    --self-check) SELF_CHECK=1; shift ;;
    --test) TEST=1; shift ;;
    -h|--help) sed -n '2,35p' "${BASH_SOURCE[0]}"; exit 0 ;;
    *) die "unknown option: $1" ;;
  esac
done
[ -n "$LINE_SET" ] || LINE_SET="0.5 0.4"
[ -n "$VARIANTS" ] || VARIANTS="debug release"
if [ -n "$TEST" ]; then
  case "$LINE_SET/$VARIANTS" in *0.5*/*debug*) ;; *) die "--test runs the 0.5 line's debug tests: --line and --variant leave them out" ;; esac
fi

[ "$(uname -s)" = Darwin ] || die "Kotlin/Native compiles for iOS only on macOS."
xcrun --sdk iphonesimulator --show-sdk-path >/dev/null 2>&1 \
  || die "no iOS simulator SDK (xcrun): Kotlin/Native reads sqlite3.h from it. Install Xcode, or select it with xcode-select."
if [ -z "${JAVA_HOME:-}" ]; then
  JAVA_HOME="$(/usr/libexec/java_home -v 17 2>/dev/null)" || die "no JDK 17 (JAVA_HOME)"
  export JAVA_HOME
fi
mkdir -p "$WORK"; WORK="$(cd "$WORK" && pwd -P)"
free_mb() { df -m "$WORK" | awk 'NR == 2 { print $4 }'; }
FREE0="$(free_mb)"; T0="$(date +%s)"

# A fixture store with a dummy public key: the scaffolder's store lookup never reaches a real one.
STORE="$WORK/store"; mkdir -p "$STORE/keys"
KEY="$STORE/keys/ed25519.pub"
printf 'ab%.0s' 1 2 3 4 5 6 7 8 9 10 11 12 13 14 15 16 17 18 19 20 21 22 23 24 25 26 27 28 29 30 31 32 > "$KEY"

# --self-check: this check finds what it is for. Each case breaks a scratch copy of scripts/ and expects a
# failure that names the place; the checkout's own templates are not touched.
if [ -n "$SELF_CHECK" ]; then
  SC="$WORK/self-check"; bad=0
  # broken <what> <file in scripts/> <text> <its replacement> <expected in the output> <line> <variant>
  broken() {
    local out rc=0 want="$5"
    rm -rf "$SC/scripts"; mkdir -p "$SC"; cp -R "$ROOT/scripts" "$SC/scripts"
    python3 -I - "$SC/scripts/$2" "$3" "$4" <<'PY' || { echo "  FAIL  $1: the text to break is gone from $2"; bad=1; return 0; }
import sys
path, old, new = sys.argv[1:4]
s = open(path, encoding='utf-8').read()
if s.count(old) != 1: sys.exit(1)
open(path, 'w', encoding='utf-8').write(s.replace(old, new))
PY
    out="$(bash "${BASH_SOURCE[0]}" --scaffolder "$SC/scripts/keliver-new-ios-host.sh" --work "$SC/work" --line "$6" --variant "$7" 2>&1)" || rc=$?
    if [ "$rc" = 1 ] && grep -qF -- "$want" <<<"$out"; then
      echo "  PASS  $1:"; grep -A1 -F -- 'ERROR ' <<<"$out" | sed 's/^/      /'
    else
      echo "  FAIL  $1: exit $rc, and no '$want' in:"; printf '%s\n' "$out" | sed 's/^/      /'; bad=1
    fi
  }
  t="templates/production-host/src/line-0.5/patches/MainViewController.kt.edits"
  # shellcheck disable=SC2016 # Kotlin's $it
  broken "an error in a line the 0.5 patches give MainViewController.kt (as PR #575 had, 0a6684419)" "$t" \
    '{ if (Keliver.showsDeveloperText) log("cachedFrame: $it") }' '{ val selfCheck: Int = "text"; log("cachedFrame: $it") }' "ERROR ${SC#"$ROOT"/}/scripts/$t:" 0.5 debug
  t="templates/ios-host/src/notiming/kotlin/KeliverTiming.kt"
  broken "an error in a file only a release build compiles" "$t" \
    'package @@PACKAGE@@' $'package @@PACKAGE@@\n\ninternal val selfCheck: Int = "text"' "ERROR ${SC#"$ROOT"/}/scripts/$t:" 0.4 release
  # shellcheck disable=SC2016 # the scaffolder's own text, not expanded here
  broken "an error only the embedded host has" keliver-new-ios-host.sh \
    '  cp "$EMBED_TEMPLATES/KeliverScreen.swift" "$STAGE/KeliverScreen.swift"' \
    $'  mkdir -p "$STAGE/src/iosMain/kotlin"; echo \'internal val selfCheck: Int = "text"\' > "$STAGE/src/iosMain/kotlin/SelfCheck.kt"' \
    "FAILED  0.4, release: the embedded host" 0.4 release
  rm -rf "$SC"
  echo "self-check: $([ "$bad" = 0 ] && echo passed || echo FAILED) in $(( $(date +%s) - T0 )) s"
  exit "$bad"
fi

failed=""; summary=""

# scaffold <keliver version> <cell dir> [scaffolder flags]: <cell>/demo/host-ios and <cell>/embed/keliver-host-ios, fresh,
# each with the build output of the run before (Gradle compares contents, so it stays valid).
scaffold() {
  local version="$1" cell="$2" host kept d; shift 2
  kept="$cell/kept"
  rm -rf "$kept"
  for host in demo/host-ios embed/keliver-host-ios; do
    mkdir -p "$kept/$host"
    for d in build .gradle .kotlin; do
      if [ -d "$cell/$host/$d" ]; then mv "$cell/$host/$d" "$kept/$host/$d"; fi
    done
  done
  rm -rf "$cell/demo" "$cell/embed"
  mkdir -p "$cell/demo/src/jsMain/kotlin/screens" "$cell/embed"
  printf '{ "screensDir": "src/jsMain/kotlin/screens", "appRuntime": { "keliverVersion": "%s", "widgetVersion": 1 } }\n' "$version" \
    > "$cell/demo/keliver.portal.json"
  printf "rootProject.name = 'demo'\n" > "$cell/demo/settings.gradle"
  printf 'package com.example.demo.screens\n\nfun HomeScreen() {}\n' > "$cell/demo/src/jsMain/kotlin/screens/home.kt"
  bash "$ROOT/scripts/keliver-app-wrapper.sh" "$cell/demo" "$version" || return 1
  ( cd "$cell/demo" && export PORTAL_STORE="$STORE" \
      && "$SCAFFOLD" --bundle-server http://localhost:8077 --api-base-url https://api.example.com/v1 --public-key-file "$KEY" "$@" \
      && "$SCAFFOLD" --embed --into "$cell/embed" --bundle-server http://localhost:8077 --api-base-url https://api.example.com/v1 \
           --public-key-file "$KEY" "$@" ) > "$cell/scaffold.log" 2>&1 || { cat "$cell/scaffold.log" >&2; return 1; }
  for host in demo/host-ios embed/keliver-host-ios; do
    for d in build .gradle .kotlin; do
      if [ -d "$kept/$host/$d" ]; then mv "$kept/$host/$d" "$cell/$host/$d"; fi
    done
  done
  rm -rf "$kept"
}

# same_host <standalone> <embedded>: the Kotlin and the Gradle files are the same, but for the value of the constant
# that says who owns Coil's image loader.
same_host() {
  local f
  for f in src build.gradle settings.gradle gradle.properties; do
    diff -r -I '^private val OWNS_COIL_SINGLETON: Boolean = ' "$1/$f" "$2/$f" >/dev/null 2>&1 || return 1
  done
}

# report <log> <host dir>: the compiler's errors, and its warnings about the host's own files, each at its place in
# the template. A scaffolded line is looked up by its text: the scaffolder drops and adds lines
# (placeholders, src/line-<line>/patches), so the numbers alone can be off.
report() {
  python3 -I - "$1" "$2" "$ROOT" "$(dirname "$SCAFFOLD")" <<'PY'
import glob, os, re, sys
log, host, root, scripts = sys.argv[1:5]
base = next((d for d in (os.path.join(scripts, 'templates'), os.path.join(scripts, '..', 'templates')) if os.path.isdir(d)), None)
templates = []
if base:
    base = os.path.realpath(base)
    for sub in ('ios-host', 'production-host'):
        for d, _, names in os.walk(os.path.join(base, sub, 'src')):
            templates += [os.path.join(d, n) for n in names if n.endswith(('.kt', '.edits'))]
def show(p):
    return os.path.relpath(p, root) if p.startswith(root + os.sep) else p
def lines(p):
    return open(p, encoding='utf-8').read().split('\n')
def norm(s):
    return s.strip()
def place(path, line):
    """The template file(s) and line the scaffolded line came from, best guess first."""
    try: text = norm(lines(path)[line - 1])
    except (OSError, IndexError): return None
    name = os.path.basename(path)
    # HostFeatures.kt has one file per line of Keliver, KeliverTiming.kt one per set: the file with most lines in common wins.
    mine = set(map(norm, lines(path)))
    found = []
    for t in templates:
        n = os.path.basename(t)
        rank = 0 if n == name else 1 if n == name + '.edits' else 2 if n.replace('no-', '').split('-')[0].split('.')[0].lower() + 'group.kt' == name.lower() else None
        if rank is None: continue
        ls = lines(t)
        hits = [i + 1 for i, l in enumerate(ls) if norm(l) == text]
        if text and hits:
            found.append((rank, -len(mine & set(map(norm, ls))), min(hits, key=lambda i: abs(i - line)), t))
    if not found: return None
    _, _, at, t = min(found)
    return '%s:%d' % (show(t), at)
seen = set(); errors = warnings = 0
for l in open(log, encoding='utf-8', errors='replace'):
    m = re.match(r'^([ew]): (?:file://)?(/.*?\.kts?):(\d+):(\d+):? (.*)$', l.rstrip('\n'))
    if not m:
        if l.startswith('e: ') and l not in seen: seen.add(l); errors += 1; print('  ERROR ' + l[3:].rstrip())
        continue
    kind, path, line, col, msg = m.group(1), m.group(2), int(m.group(3)), m.group(4), m.group(5)
    inside = os.path.realpath(path).startswith(os.path.realpath(host) + os.sep)
    if kind == 'w' and not inside: continue
    if (kind, path, line, col, msg) in seen: continue
    seen.add((kind, path, line, col, msg))
    if kind == 'e': errors += 1
    else: warnings += 1
    at = place(path, line) if inside else None
    print('  %s %s: %s' % ('ERROR' if kind == 'e' else 'warning', at or '%s:%d' % (show(path), line), msg))
    if at and kind == 'e': print('        (scaffolded: %s:%d:%s)' % (show(path), line, col))
if not errors:
    # A failure that is not the compiler's: the failed tests, and Gradle's own words.
    text = open(log, encoding='utf-8', errors='replace').read()
    for test, why in re.findall(r'(?m)^(\S+\[iosSimulatorArm64\]) FAILED\n\s*(.*)$', text): print('  TEST FAILED ' + test + ': ' + why)
    for block in re.findall(r'(?ms)^\* What went wrong:\n(.*?)\n\n', text)[:3]: print('  Gradle: ' + block.replace('\n', '\n          '))
PY
}

# tests_ran <host dir>: how many simulator tests ran, from Gradle's results. None is a failure: a passing run of no test says nothing.
tests_ran() {
  local n
  n="$(cat "$1"/build/test-results/iosSimulatorArm64Test/*.xml 2>/dev/null | grep -c '<testcase ' || true)"
  echo "  $n simulator tests passed"
  if [ "$n" = 0 ]; then echo "  FAILED: no simulator test ran"; failed=1; fi
}

# compile <label> <line> <variant> <host dir> <log>
compile() {
  local label="$1" line="$2" variant="$3" host="$4" log="$5" t rc=0
  local args=(--console=plain --parallel --build-cache -Dorg.gradle.jvmargs=-Xmx4096m compileKotlinIosSimulatorArm64)
  # A test source set compiles against main, whichever variant that is: once is enough.
  if [ "$variant" = debug ]; then args+=(compileTestKotlinIosSimulatorArm64); fi
  if [ -n "$TEST" ] && [ "$line-$variant" = 0.5-debug ]; then args+=(iosSimulatorArm64Test --continue); label="$label, and its tests"; fi
  # The 0.4 line has a Gradle of its own, whose daemon nothing else on this Mac uses: do not keep it for hours.
  if [ "$line" = 0.5 ]; then args+=(--include-build "$ROOT"); else args+=(-Dorg.gradle.daemon.idletimeout=300000); fi
  t="$(date +%s)"
  echo "=== $label"
  (
    unset KELIVER_TIMING KELIVER_DEBUG_LINK
    if [ "$variant" = debug ]; then export KELIVER_TIMING=YES KELIVER_DEBUG_LINK=YES; fi
    # The embedded host has a wrapper of its own; the standalone one is built with its app's.
    gw="$host/gradlew"; [ -x "$gw" ] || gw="$host/../gradlew"
    cd "$host" && "$gw" -p "$host" "${args[@]}"
  ) > "$log" 2>&1 < /dev/null || rc=$?
  t=$(( $(date +%s) - t ))
  report "$log" "$host"
  if [ "$rc" = 0 ]; then
    if grep -Eq '^> Task :compileKotlinIosSimulatorArm64 (UP-TO-DATE|FROM-CACHE)' "$log"; then
      echo "  nothing changed since it last compiled (its warnings are not repeated): checked in $t s"
    else
      echo "  compiled in $t s"
    fi
    case "$label" in *", and its tests") tests_ran "$host" ;; esac
    summary="$summary"$'\n'"  ok      $label ($t s)"
  else
    echo "  FAILED after $t s; the whole log: $log"
    summary="$summary"$'\n'"  FAILED  $label ($t s)"
    failed=1
  fi
}

for line in $LINE_SET; do
  for variant in $VARIANTS; do
    cell="$WORK/$line-$variant"; mkdir -p "$cell"
    if [ "$line" = 0.5 ]; then version=0.5.1-SNAPSHOT; libs="this checkout's libraries"; else version=0.4.1; libs="Keliver 0.4.1 from Maven Central"; fi
    set --
    # The optional groups' files in one variant, the ones that stand for their absence in the other.
    if [ "$line" = 0.5 ] && [ "$variant" = debug ]; then set -- --pickers --overlays; fi
    scaffold "$version" "$cell" ${1+"$@"} || die "the $line line's host could not be scaffolded (above)."
    host="$cell/demo/host-ios"; embed="$cell/embed/keliver-host-ios"
    if same_host "$host" "$embed"; then
      compile "$line, $variant: the standalone host, and the embedded one (the same files), against $libs" "$line" "$variant" "$host" "$cell/compile.log"
    else
      compile "$line, $variant: the standalone host, against $libs" "$line" "$variant" "$host" "$cell/compile.log"
      compile "$line, $variant: the embedded host, against $libs" "$line" "$variant" "$embed" "$cell/compile-embed.log"
    fi
  done
done

echo
echo "iOS templates, Kotlin/Native for iosSimulatorArm64 ($([ -n "$TEST" ] && echo "compiled, and the 0.5 line's tests run: no Swift, no app" || echo "compiled only: no Swift, no link, nothing run")):$summary"
echo "  $(( $(date +%s) - T0 )) s; $(du -sm "$WORK" | cut -f1) MB in $WORK; free disk $FREE0 MB before, $(free_mb) MB after"
if [ -n "$failed" ]; then exit 1; fi
