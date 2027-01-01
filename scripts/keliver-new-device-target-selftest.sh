#!/usr/bin/env bash
#
# Regression coverage for keliver-new-device-target.sh.
#
#   scripts/keliver-new-device-target-selftest.sh [--compile]
#
# --compile additionally builds the generated output for the single-screen and
# two-screen cases. That is the only assertion that proves the emitted Kotlin
# is valid; string inspection and exit codes are not sufficient, and an earlier
# version of this scaffolder exited 0 while writing a package declaration made
# of two filenames.
#
set -uo pipefail
# `| grepq`: `| grep` that reads all its input. `grep -q` stops at the first match, and under pipefail the writer's SIGPIPE then reads as no match.
grepq() { local rc=0; grep "$@" || rc=$?; cat >/dev/null; return "$rc"; }
ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
INIT="$ROOT/scripts/keliver-init"
DEV="$ROOT/scripts/keliver-new-device-target.sh"
KELIVER_VERSION="${KELIVER_VERSION:-0.4.1}"
DO_COMPILE=0
WRITE_FIXTURE=0
for arg in "$@"; do
  case "$arg" in --compile) DO_COMPILE=1 ;; --write-fixture) WRITE_FIXTURE=1 ;; esac
done

WORK="$(mktemp -d "${TMPDIR:-/tmp}/devtarget-selftest-XXXXXX")"
pass=0; fail=0

ok()   { printf '  PASS  %s\n' "$1"; pass=$((pass+1)); }
bad()  { printf '  FAIL  %s\n' "$1"; fail=$((fail+1)); }
chk()  { if [ "$2" = "$3" ]; then ok "$1 (exit $3)"; else bad "$1 — expected exit $2, got $3"; fi; }

export JAVA_HOME="${JAVA_HOME:-$(/usr/libexec/java_home -v 17 2>/dev/null)}"

scaffold() { # name -> echoes app dir
  local n="$1" d="$WORK/$1"
  mkdir -p "$d" && ( cd "$d" && env -u KELIVER_USE_MAVEN_LOCAL KELIVER_VERSION="$KELIVER_VERSION" "$INIT" "$n" >/dev/null 2>&1 )
  echo "$d/$(echo "$n" | tr '[:upper:]' '[:lower:]')"
}

add_second_screen() { # app dir, package
  local a="$1" p="$2"
  cat > "$a/src/jsMain/kotlin/screens/detail.kt" <<EOF
package ${p}.screens

import androidx.compose.runtime.Composable
import dev.keliver.material.compose.StyledText

@Composable
fun DetailScreen(b: DetailScreenBindings) {
  StyledText(text = b.body, fontSize = 14)
}

interface DetailScreenBindings { val body: String }
EOF
  cat > "$a/src/jsMain/kotlin/logic/DetailPresenter.kt" <<EOF
package ${p}.logic
import androidx.compose.runtime.Composable
import ${p}.screens.DetailScreenBindings
@Composable
fun DetailPresenter(): DetailScreenBindings = object : DetailScreenBindings { override val body = "detail" }
EOF
}

fingerprint() { ( cd "$1" && find . -path ./build -prune -o -path ./.gradle -prune -o -type f -print | sort | xargs shasum 2>/dev/null | shasum ); }

compile_app() { # app dir -> exit code
  ( cd "$1" && env -u KELIVER_USE_MAVEN_LOCAL \
      NODE_EXTRA_CA_CERTS="${NODE_EXTRA_CA_CERTS:-$HOME/.android-certs/full-ca-bundle.pem}" \
      ./gradlew compileKotlinJs --console=plain >/dev/null 2>&1 )
}

echo "keliver-new-device-target self-test   (compile checks: $([ $DO_COMPILE = 1 ] && echo on || echo off))"
echo "workdir: $WORK"

# --- 1. unchanged single-screen starter --------------------------------------
A="$(scaffold Single)"
"$DEV" >/dev/null 2>&1 <<<"" || true
( cd "$A" && "$DEV" >/dev/null 2>&1 ); rc=$?
chk "single-screen starter succeeds" 0 "$rc"
if [ -f "$A/src/jsMain/kotlin/device/Main.kt" ]; then
  n=$(grep -c '^package ' "$A/src/jsMain/kotlin/device/Main.kt")
  [ "$n" = "1" ] && ok "single-screen: exactly one package line" || bad "single-screen: $n package lines"
  grep -q '^package single\.device$' "$A/src/jsMain/kotlin/device/Main.kt" \
    && ok "single-screen: package is 'single.device'" || bad "single-screen: wrong package"
  grep -q '/' <<<"$(grep '^package ' "$A/src/jsMain/kotlin/device/Main.kt")" \
    && bad "single-screen: package contains a path" || ok "single-screen: package has no filename"
else
  bad "single-screen: no Main.kt generated"
fi
T="$A/src/jsMain/kotlin/device/KeliverTiming.kt"
[ -f "$T" ] && grep -q '^package single\.device$' "$T" && grep -q 'take<KeliverTrace>("KeliverTrace")' "$T" && grep -q 'unavailable = true' "$T" \
  && ok "M0: device/KeliverTiming.kt marks through KeliverTrace, and stops when the host does not bind it" || bad "M0: device/KeliverTiming.kt"
grep -q '@@' "$T" && bad "M0: a template placeholder is left in KeliverTiming.kt" || ok "M0: no template placeholder left in KeliverTiming.kt"

# --- 1a. MS4-32: the 0.4 line is BYTE FOR BYTE the checked-in fixture --------
# What the device target changes in a keliver-init app (both build files and device/), on 0.4.1 with the
# app "Single". WRITE_FIXTURE=1 rewrites the fixture from this run: only for a deliberate 0.4 change.
FX04="$ROOT/scripts/fixtures/keliver-device-target-0.4"
fx_collect() { # app dir, destination
  rm -rf "$2"; mkdir -p "$2/src/jsMain/kotlin"
  cp "$1/build.gradle" "$1/settings.gradle" "$2/"; cp -R "$1/src/jsMain/kotlin/device" "$2/src/jsMain/kotlin/device"
}
if [ "$WRITE_FIXTURE" = 1 ]; then fx_collect "$A" "$FX04"; echo "  (fixture rewritten: $FX04)"; fi
fx_collect "$A" "$WORK/fx04-now"
diff -r "$FX04" "$WORK/fx04-now" > "$WORK/fx04.diff" 2>&1 \
  && ok "MS4-32: the 0.4.1 device target is byte for byte scripts/fixtures/keliver-device-target-0.4" \
  || bad "MS4-32: the 0.4.1 output differs from its fixture: $(head -5 "$WORK/fx04.diff" | tr '\n' ' ')"

# --- 1b. MS4-32: the 0.5 line binds the generated root --------------------------
# A keliver-init app on 0.5 (the Bindings-form HomeScreen, Compose's own API) gets a device/Main.kt for the
# generated root: its protocol factory, no 0.4 material protocol, the app's HomeRoot(), on the fork's Zipline.
for v in 0.5.0 0.5.3; do
  G="$(KELIVER_VERSION=$v scaffold "Gen${v//./}")"
  ( cd "$G" && env -u KELIVER_VERSION "$DEV" >/dev/null 2>&1 ); rc=$?
  M="$G/src/jsMain/kotlin/device/Main.kt"
  if [ "$rc" = 0 ] && [ -f "$M" ] \
    && grep -q '^import dev.keliver.compose.root.protocol.guest.KeliverComposeProtocolWidgetSystemFactory$' "$M" \
    && grep -q 'protocolWidgetSystemFactory = KeliverComposeProtocolWidgetSystemFactory,' "$M" \
    && ! grep -qE 'KeliverMaterial|StyledText|keliver\.material' "$M" \
    && grep -q '^    HomeRoot()$' "$M" && grep -q '^import gen[a-z0-9]*\.logic\.HomeRoot$' "$M" \
    && ! grep -qE 'HomeScreen|HomePresenter' "$M" \
    && grep -q "implementation 'dev.keliver:keliver-compose-root-protocol-guest:$v'" "$G/build.gradle" \
    && ! grep -qE "keliver-material|keliver-layout" "$G/build.gradle" \
    && [ "$(grep -c "keliver-compose-root-protocol-guest" "$G/build.gradle")" = 1 ] \
    && grep -q "^        implementation 'dev.keliver:keliver-http:$v'$" "$G/build.gradle" \
    && grep -q 'dev.keliver:keliver-http' "$M" && grep -q 'dev.keliver.http.HostHttpProvider' "$M" \
    && grep -q '^   \* opened without a route gets an empty one\.$' "$M" \
    && [ -f "$G/src/jsMain/kotlin/device/KeliverTiming.kt" ] && [ -f "$G/src/jsMain/kotlin/device/KeliverScreenHost.kt" ]; then
    ok "MS4-32: an app on $v gets device/Main.kt on the generated root's protocol, and the root's guest protocol library (no material)"
  else
    bad "MS4-32: an app on $v (exit $rc): $(grep -hE 'import dev.keliver|Factory' "$M" 2>/dev/null | tr -s ' ' | tr '\n' '|')"
  fi
done
# Running it twice is refused, as on 0.4; nothing is written the second time.
before="$(fingerprint "$G")"
( cd "$G" && env -u KELIVER_VERSION "$DEV" >/dev/null 2>&1 ); rc=$?
[ "$rc" != 0 ] && [ "$(fingerprint "$G")" = "$before" ] && ok "MS4-32: a second run on the 0.5 line is refused, app unchanged" || bad "MS4-32: a second run on the 0.5 line (exit $rc)"

# --- 1b2. <Name>Root(): what Main.kt calls when the app has one ----------------
# logic/HomePresenter.kt as an app grows it: the presenter takes a parameter and HomeRoot builds it.
home_with_param() { # app dir, package
  cat > "$1/src/jsMain/kotlin/logic/HomePresenter.kt" <<EOF
package $2.logic

import androidx.compose.runtime.Composable
import $2.screens.HomeScreen
import $2.screens.HomeScreenBindings
import $2.screens.Item

@Composable
fun HomePresenter(title: String): HomeScreenBindings = object : HomeScreenBindings {
  override val subtitle: String = title
  override val items: List<Item> = emptyList()
  override fun refresh() {}
}

/** What the guest's TreehouseUi.Show() calls. */
@Composable
fun HomeRoot(title: String = "a { brace", onClose: (List<Pair<String, Int>>) -> Unit = {}) {
  HomeScreen(HomePresenter(title))
}
EOF
}
dev_run() { # app dir, args... -> sets out, rc, M
  local a="$1"; shift
  out="$( cd "$a" && env -u KELIVER_VERSION "$DEV" "$@" 2>&1 )"; rc=$?
  M="$a/src/jsMain/kotlin/device/Main.kt"
}
calls_root() { # package
  [ "$rc" = 0 ] && grep -q '^    HomeRoot()$' "$M" && grep -q "^import $1\.logic\.HomeRoot$" "$M" && ! grep -qE 'HomeScreen|HomePresenter|Detail' "$M"
}
calls_screen() { # package
  [ "$rc" = 0 ] && grep -q '^    HomeScreen(HomePresenter())$' "$M" && grep -q "^import $1\.screens\.HomeScreen$" "$M" && ! grep -q 'HomeRoot' "$M"
}
# Roots are the 0.5 line only, so these apps are 0.5.0 (the 0.4 cases follow them).
line04="$KELIVER_VERSION"; KELIVER_VERSION=0.5.0
# Without the HomeRoot() that the 0.5 template writes, for a case that brings its own.
no_template_root() { sed '/What the guest/,$d' "$1/src/jsMain/kotlin/logic/HomePresenter.kt" > "$1/p.tmp" && mv "$1/p.tmp" "$1/src/jsMain/kotlin/logic/HomePresenter.kt"; }
R="$(scaffold Rooted)"; home_with_param "$R" rooted; dev_run "$R"
calls_root rooted && ok "Root: a HomePresenter with a parameter, HomeRoot with defaults only: Main.kt calls HomeRoot()" \
  || bad "Root: presenter with a parameter (exit $rc): $(printf '%s' "$out" | tail -1)"
R2="$(scaffold Menu)"; home_with_param "$R2" menu; add_second_screen "$R2" menu; dev_run "$R2"
calls_root menu && printf '%s' "$out" | grepq -q "taken as the one Root of the app" \
  && ok "Root: two screens and no flag: the app's one Root is taken, and said" \
  || bad "Root: two screens, one Root (exit $rc): $(printf '%s' "$out" | tail -1)"
R3="$(scaffold Tworoots)"; home_with_param "$R3" tworoots; add_second_screen "$R3" tworoots
printf '\n@Composable\nfun DetailRoot() {}\n' >> "$R3/src/jsMain/kotlin/logic/DetailPresenter.kt"
before="$(fingerprint "$R3")"; dev_run "$R3"
[ "$rc" = 3 ] && printf '%s' "$out" | grepq -q "multiple Roots found, pass --root .*DetailRoot() .*HomeRoot() " && [ "$(fingerprint "$R3")" = "$before" ] \
  && ok "Root: two screens with a Root each: both are named, --root is asked for, app unchanged" || bad "Root: two Roots (exit $rc): $(printf '%s' "$out" | tail -1)"
dev_run "$R3" --root NoSuchRoot
[ "$rc" = 3 ] && [ "$(fingerprint "$R3")" = "$before" ] && ok "Root: an unknown --root is refused" || bad "Root: unknown --root (exit $rc)"
dev_run "$R3" --root HomeRoot --screen DetailScreen
[ "$rc" = 3 ] && [ "$(fingerprint "$R3")" = "$before" ] && ok "Root: --root with --screen is refused" || bad "Root: --root with --screen (exit $rc)"
dev_run "$R3" --root HomeRoot
calls_root tworoots && ok "Root: --root HomeRoot chooses among several" || bad "Root: --root (exit $rc): $(printf '%s' "$out" | tail -1)"
R3="$(scaffold Twoflag)"; home_with_param "$R3" twoflag; add_second_screen "$R3" twoflag
printf '\n@Composable\nfun DetailRoot() {}\n' >> "$R3/src/jsMain/kotlin/logic/DetailPresenter.kt"
dev_run "$R3" --screen DetailScreen
[ "$rc" = 0 ] && grep -q '^    DetailRoot()$' "$M" && grep -q '^import twoflag\.logic\.DetailRoot$' "$M" \
  && ok "Root: --screen DetailScreen calls DetailRoot()" || bad "Root: --screen with a Root (exit $rc): $(printf '%s' "$out" | tail -1)"
R4="$(KELIVER_VERSION=0.5.0 scaffold Noflagpres)"; before="$(fingerprint "$R4")"; dev_run "$R4" --presenter NoSuchPresenter
[ "$rc" = 3 ] && [ "$(fingerprint "$R4")" = "$before" ] && ok "Root: an unknown --presenter is still refused" || bad "Root: unknown --presenter (exit $rc)"
dev_run "$R4" --presenter HomePresenter
[ "$rc" = 0 ] && grep -q '^    HomeRoot()$' "$M" && printf '%s' "$out" | grepq -q -- "--presenter is not used" \
  && ok "Root: --presenter beside a Root is said to be unused" || bad "Root: --presenter beside a Root (exit $rc)"
# A HomeRoot that Main.kt cannot call bare is not a Root: the screen and the presenter, as before.
not_a_root() { # label, package name (capitalised), declaration
  local app p; app="$(scaffold "$2")"; p="$(echo "$2" | tr '[:upper:]' '[:lower:]')"; no_template_root "$app"
  printf '%s\n' "$3" >> "$app/src/jsMain/kotlin/logic/HomePresenter.kt"; dev_run "$app"
  calls_screen "$p" && ok "Root: $1 is not taken" || bad "Root: $1 (exit $rc): $(grep -h 'Home' "$M" 2>/dev/null | tr -s ' ' | tr '\n' '|')"
}
not_a_root "a HomeRoot with a required parameter" Required '@Composable fun HomeRoot(title: String, n: Int = 1) {}'
not_a_root "a private HomeRoot" Privroot '@Composable private fun HomeRoot() {}'
not_a_root "a member HomeRoot" Member 'object Holder {
  @Composable fun HomeRoot() {}
}'
not_a_root "a commented-out HomeRoot" Commented '/*
@Composable
fun HomeRoot() {}
*/'
not_a_root "a HomeRoot that is not @Composable" Plainfun 'fun HomeRoot() {}'
not_a_root "a suspend HomeRoot" Susproot '@Composable suspend fun HomeRoot() {}'
not_a_root "a HomeRoot inside a string" Stringroot 'val sample = """
@Composable
fun HomeRoot() {}
"""'
# One that looks like a Root and is not taken gets a line that says why.
skipped() { # label, package name (capitalised), declaration, reason
  not_a_root "$1" "$2" "$3"
  printf '%s' "$out" | grepq -q "HomeRoot() (.*) is not used: $4" && ok "Root: $1: the reason is printed" || bad "Root: $1: no reason: $(printf '%s' "$out" | head -3 | tr '\n' '|')"
}
skipped "a HomeRoot with a required parameter" Saidrequired '@Composable fun HomeRoot(title: String) {}' "it has a parameter without a default"
skipped "a private HomeRoot" Saidprivate '@Composable private fun HomeRoot() {}' "it is private"
skipped "a suspend HomeRoot" Saidsuspend '@Composable suspend fun HomeRoot() {}' "it is suspend"
P="$(scaffold Otherpkg)"; no_template_root "$P"
printf 'package otherpkg.nav\n\nimport androidx.compose.runtime.Composable\n\n@Composable\nfun HomeRoot() {}\n' > "$P/src/jsMain/kotlin/logic/Nav.kt"
dev_run "$P"
calls_screen otherpkg && printf '%s' "$out" | grepq -q "is not used: its package 'otherpkg.nav' is not 'otherpkg.logic'" \
  && ok "Root: a HomeRoot of another package is not taken, and said" || bad "Root: another package (exit $rc)"
# The same name in a later file of another package does not hide the right one; a default with type arguments is a default.
P="$(scaffold Hidden)"; no_template_root "$P"
printf '\n@Composable\nfun HomeRoot(extras: Map<String, Int> = mapOf<String, Int>(), more: Int = 1) {}\n' >> "$P/src/jsMain/kotlin/logic/HomePresenter.kt"
printf 'package hidden.nav\n\nimport androidx.compose.runtime.Composable\n\n@Composable\nfun HomeRoot() {}\n' > "$P/src/jsMain/kotlin/logic/Zz.kt"
dev_run "$P"
calls_root hidden && ! printf '%s' "$out" | grepq -q "is not used" \
  && ok "Root: a namesake in a later file of another package does not hide it; mapOf<A, B>() is a default" \
  || bad "Root: namesake / type arguments (exit $rc): $(printf '%s' "$out" | head -3 | tr '\n' '|')"
# A renamed screen keeps HomeRoot(); with two screens of other names too.
rename_home() { sed "s/fun HomeScreen(/fun ProductsScreen(/" "$1/src/jsMain/kotlin/screens/home.kt" > "$1/home.tmp" && mv "$1/home.tmp" "$1/src/jsMain/kotlin/screens/home.kt"; }
for two in no yes; do
  P="$(scaffold "Renamed$two")"; p="renamed$two"; home_with_param "$P" "$p"; rename_home "$P"
  sed "s/HomeScreen(HomePresenter(title))/ProductsScreen(HomePresenter(title))/; s/screens\.HomeScreen\$/screens.ProductsScreen/" "$P/src/jsMain/kotlin/logic/HomePresenter.kt" > "$P/p.tmp" && mv "$P/p.tmp" "$P/src/jsMain/kotlin/logic/HomePresenter.kt"
  [ "$two" = yes ] && add_second_screen "$P" "$p"
  dev_run "$P"
  [ "$rc" = 0 ] && grep -q '^    HomeRoot()$' "$M" && grep -q "^import $p\.logic\.HomeRoot$" "$M" && ! grep -q 'ProductsScreen' "$M" \
    && ok "Root: HomeScreen renamed to ProductsScreen (second screen: $two): Main.kt still calls HomeRoot()" || bad "Root: renamed screen, two=$two (exit $rc): $(printf '%s' "$out" | tail -1)"
done
# --screen does what it says; the Root that is not used is named.
P="$(scaffold Asked)"; add_second_screen "$P" asked; printf '\n@Composable\nfun OtherRoot() {}\n' >> "$P/src/jsMain/kotlin/logic/HomePresenter.kt"
sed '/fun HomeRoot()/,/^}/s/fun HomeRoot()/private fun HomeRoot()/' "$P/src/jsMain/kotlin/logic/HomePresenter.kt" > "$P/p.tmp" && mv "$P/p.tmp" "$P/src/jsMain/kotlin/logic/HomePresenter.kt"
dev_run "$P" --screen DetailScreen --presenter DetailPresenter
[ "$rc" = 0 ] && grep -q '^    DetailScreen(DetailPresenter())$' "$M" && printf '%s' "$out" | grepq -q "note: not used: OtherRoot() (.*--root chooses a Root" \
  && ok "Root: --screen without its own Root draws the screen and names the Root it leaves" || bad "Root: --screen leaves a Root (exit $rc): $(printf '%s' "$out" | tail -1)"
# Without a Root, 0.5 too: the screen and the presenter, and not a line about Roots.
P="$(KELIVER_VERSION=0.5.0 scaffold Noroot)"
sed '/What the guest/,$d' "$P/src/jsMain/kotlin/logic/HomePresenter.kt" > "$P/p.tmp" && mv "$P/p.tmp" "$P/src/jsMain/kotlin/logic/HomePresenter.kt"
dev_run "$P"
calls_screen noroot && ! printf '%s' "$out" | grepq -qE 'Root|note:' && ok "Root: a 0.5 app without one: the screen and the presenter, as before" || bad "Root: 0.5 without a Root (exit $rc)"
# A HomeRoot that cannot be called is not replaced by a helper that happens to end in Root.
P="$(scaffold Heldroot)"; no_template_root "$P"
printf '\n@Composable\nfun HomeRoot(title: String) {}\n\n@Composable\nfun DebugRoot() {}\n' >> "$P/src/jsMain/kotlin/logic/HomePresenter.kt"
dev_run "$P"
calls_screen heldroot && printf '%s' "$out" | grepq -q "DebugRoot() (.*HomeRoot() is skipped (it has a parameter without a default)" \
  && ok "Root: HomeRoot skipped: a lone helper Root is not the start, and why is said" || bad "Root: skipped HomeRoot beside a helper (exit $rc): $(printf '%s' "$out" | tail -1)"
rm -rf "$P/src/jsMain/kotlin/device"; dev_run "$P" --screen HomeScreen
calls_screen heldroot && printf '%s' "$out" | grepq -q "was passed and HomeRoot() is skipped" \
  && ok "Root: --screen whose Root is skipped says so, not that there is none" || bad "Root: --screen with a skipped Root (exit $rc): $(printf '%s' "$out" | tail -1)"
KELIVER_VERSION="$line04"

# A 0.4 app gets what it got before, whatever ends in Root in its logic/.
for n in 1 2; do
  P="$(WORK="$WORK/helpers$n" scaffold Single)"
  printf '\n@Composable\nfun DebugRoot() {}\n' >> "$P/src/jsMain/kotlin/logic/HomePresenter.kt"
  [ "$n" = 2 ] && printf '\n@Composable\nfun ThemeRoot() {}\n' >> "$P/src/jsMain/kotlin/logic/HomePresenter.kt"
  dev_run "$P"; fx_collect "$P" "$WORK/fx04-helpers$n"
  [ "$rc" = 0 ] && diff -r "$FX04" "$WORK/fx04-helpers$n" >/dev/null 2>&1 && ! printf '%s' "$out" | grepq -qE 'Root|note:' \
    && ok "Root: a 0.4 app with $n helper Root(s) gets byte for byte what it got" || bad "Root: 0.4 with $n helper Root(s) (exit $rc): $(printf '%s' "$out" | tail -1)"
done
P="$(scaffold Oldflag)"; before="$(fingerprint "$P")"; dev_run "$P" --root DebugRoot
[ "$rc" = 3 ] && [ "$(fingerprint "$P")" = "$before" ] && printf '%s' "$out" | grepq -q -- "--root needs Keliver 0.5.0" \
  && ok "Root: --root on a 0.4 app is refused, app unchanged" || bad "Root: --root on 0.4 (exit $rc): $(printf '%s' "$out" | tail -1)"

# --- 1c. C8: an app WITH app components binds the APP ROOT's protocol ------------
# The detection is the host scaffolders' and the publish target's (keliver-app-components.py, the shared
# fixture): the guest speaks <Root>ProtocolWidgetSystemFactory from the app's root-protocol-guest module, whose
# project the build file depends on, and not the library root's (which has no key-100 widgets).
# shellcheck source=keliver-app-components-fixture.sh
. "$ROOT/scripts/keliver-app-components-fixture.sh"
add_guest_protocol() { # app dir: the app root's guest protocol module, beside the fixture's host one
  mkdir -p "$1/root-protocol-guest"
  printf "apply plugin: 'org.jetbrains.kotlin.multiplatform'\napply plugin: 'dev.keliver.generator.protocol.guest'\n\nredwoodSchema {\n  source = projects.rootSchema\n  type = 'com.example.demo.root.DemoRoot'\n}\n" > "$1/root-protocol-guest/build.gradle"
  printf "include ':root-protocol-guest'\n" >> "$1/settings.gradle"
}
C="$(KELIVER_VERSION=0.5.0 scaffold Comp)"
keliver_components_fixture "$C"; add_guest_protocol "$C"
( cd "$C" && env -u KELIVER_VERSION "$DEV" >/dev/null 2>&1 ); rc=$?
M="$C/src/jsMain/kotlin/device/Main.kt"
if [ "$rc" = 0 ] && [ -f "$M" ] \
  && grep -q '^import com.example.demo.root.protocol.guest.DemoRootProtocolWidgetSystemFactory$' "$M" \
  && grep -q 'protocolWidgetSystemFactory = DemoRootProtocolWidgetSystemFactory,' "$M" \
  && ! grep -q 'KeliverComposeProtocolWidgetSystemFactory\|KeliverMaterial\|StyledText' "$M" \
  && grep -q "^        implementation project(':root-protocol-guest')$" "$C/build.gradle" \
  && ! grep -q 'keliver-compose-root-protocol-guest' "$C/build.gradle"; then
  ok "C8: an app with components gets device/Main.kt on the APP ROOT's protocol and its root-protocol-guest project (not the library root's)"
else
  bad "C8: an app with components (exit $rc): $(grep -hE 'import com|Factory' "$M" 2>/dev/null | tr -s ' ' | tr '\n' '|')"
fi
# An app with components but no readable guest protocol module is refused, nothing written.
C2="$(KELIVER_VERSION=0.5.0 scaffold CompNoGuest)"; keliver_components_fixture "$C2"; before="$(fingerprint "$C2")"
out="$( cd "$C2" && env -u KELIVER_VERSION "$DEV" 2>&1 )"; rc=$?
[ "$rc" = 1 ] && printf '%s' "$out" | grepq -q "no module of this app applies the guest protocol generator" && [ "$(fingerprint "$C2")" = "$before" ] \
  && ok "C8: an app with components and no guest protocol module is refused with the reason, app unchanged" || bad "C8: no guest protocol module (exit $rc): $(printf '%s' "$out" | tail -1)"
# The 0.4 line ignores components (the legacy protocol), byte for byte as before.
C4="$(KELIVER_VERSION=0.4.1 scaffold Comp04)"; keliver_components_fixture "$C4"; add_guest_protocol "$C4"
( cd "$C4" && env -u KELIVER_VERSION "$DEV" >/dev/null 2>&1 ); rc=$?
[ "$rc" = 0 ] && grep -q 'KeliverMaterialProtocolWidgetSystemFactory,' "$C4/src/jsMain/kotlin/device/Main.kt" && ! grep -q 'root-protocol-guest' "$C4/build.gradle" \
  && ok "C8: the 0.4 line ignores components: the material protocol, as before" || bad "C8: the 0.4 line with components (exit $rc)"

# --- 2. two screens, explicit selection --------------------------------------
B="$(scaffold Twin)"; add_second_screen "$B" twin
( cd "$B" && "$DEV" --screen DetailScreen --presenter DetailPresenter >/dev/null 2>&1 ); rc=$?
chk "two screens with explicit selection succeeds" 0 "$rc"
if [ -f "$B/src/jsMain/kotlin/device/Main.kt" ]; then
  M="$B/src/jsMain/kotlin/device/Main.kt"
  [ "$(grep -c '^package ' "$M")" = "1" ] && ok "two-screen: exactly one package line" || bad "two-screen: multiple package lines"
  grep -q '^package twin\.device$' "$M" && ok "two-screen: package correct" || bad "two-screen: wrong package"
  grep -q 'import twin\.screens\.DetailScreen$' "$M" && ok "two-screen: imports the SELECTED screen" || bad "two-screen: wrong screen import"
  grep -q 'import twin\.logic\.DetailPresenter$' "$M" && ok "two-screen: imports the SELECTED presenter" || bad "two-screen: wrong presenter import"
  grep -q 'HomeScreen' "$M" && bad "two-screen: leaked the unselected screen" || ok "two-screen: unselected screen absent"
  grep -q 'fun launchRoute(route: String, screen: KeliverScreenHost): ZiplineTreehouseUi' "$M" && grep -q 'fun closeScreen()' "$B/src/jsMain/kotlin/device/KeliverScreenHost.kt" \
    && grep -q 'AppUi(route, screen).asZiplineTreehouseUi(appLifecycle)' "$M" \
    && grep -q '^import dev.keliver.hostkit.KeliverScreenHost$' "$M" \
    && grep -q '^package dev.keliver.hostkit$' "$B/src/jsMain/kotlin/device/KeliverScreenHost.kt" \
    && ok "two-screen: takes a route and a screen host from the host kit (launchRoute), and launch() as before" \
    || bad "two-screen: no launchRoute for the host kit's routes"
else
  bad "two-screen: no Main.kt generated"
fi

# --- 3. ambiguous selection rejected, app untouched --------------------------
C="$(scaffold Ambig)"; add_second_screen "$C" ambig
before="$(fingerprint "$C")"
( cd "$C" && "$DEV" >/dev/null 2>&1 ); rc=$?
chk "ambiguous selection rejected" 3 "$rc"
[ "$(fingerprint "$C")" = "$before" ] && ok "ambiguous: app left unchanged" || bad "ambiguous: app was modified"
[ -e "$C/src/jsMain/kotlin/device" ] && bad "ambiguous: device dir created anyway" || ok "ambiguous: no device dir"

# --- 4. missing declarations --------------------------------------------------
D="$(scaffold Nopres)"; rm -f "$D"/src/jsMain/kotlin/logic/*.kt
before="$(fingerprint "$D")"
( cd "$D" && "$DEV" >/dev/null 2>&1 ); rc=$?
chk "missing presenter rejected" 3 "$rc"
[ "$(fingerprint "$D")" = "$before" ] && ok "missing presenter: app unchanged" || bad "missing presenter: app modified"

E="$(scaffold Noscreen)"; rm -f "$E"/src/jsMain/kotlin/screens/*.kt
( cd "$E" && "$DEV" >/dev/null 2>&1 ); rc=$?
chk "missing screen rejected" 3 "$rc"

# --- 5. unsupported build-file structure -------------------------------------
F="$(scaffold Weird)"
python3 - "$F/build.gradle" <<'PY'
import re,sys
p=sys.argv[1]; s=open(p).read()
s=re.sub(r"\n(\s*)js \{ browser\(\) \}", "\n\\1js { nodejs() }", s, count=1)
open(p,'w').write(s)
PY
before="$(fingerprint "$F")"
( cd "$F" && "$DEV" >/dev/null 2>&1 ); rc=$?
chk "unsupported build-file structure rejected" 3 "$rc"
[ "$(fingerprint "$F")" = "$before" ] && ok "unsupported structure: app unchanged" || bad "unsupported structure: app modified"

# --- 5b. the js block of an app with tests: browser() and nodejs() -------------
# jsNodeTest needs nodejs(). The block's lines stay as they are, and binaries.executable() goes inside it.
set_js() { # app dir, the text that replaces the starter line `js { browser() }` (\n escapes read)
  python3 -c 'import sys
p, new = sys.argv[1], sys.argv[2].replace("\\n", "\n")
s = open(p).read()
assert s.count("  js { browser() }") == 1
open(p, "w").write(s.replace("  js { browser() }", new, 1))' "$1/build.gradle" "$2"
}
# The kept lines are all there, in order, and binaries.executable() (and on 0.5 the BigInt flag) is inside the one js block.
js_edited() { # build.gradle, original build.gradle, expect bigint (yes/no)
  python3 - "$1" "$2" "$3" <<'PY'
import re, sys
new, old, bigint = open(sys.argv[1]).read(), open(sys.argv[2]).read(), sys.argv[3] == "yes"
def blocks(text):
    code = re.sub(r"/\*.*?\*/|//[^\n]*", lambda m: re.sub(r"[^\n]", " ", m.group(0)), text, flags=re.S)
    out = []
    for m in re.finditer(r"(?m)^[ \t]*js[ \t]*\{", code):
        depth, i = 1, m.end()
        while depth:
            depth += {"{": 1, "}": -1}.get(code[i], 0)
            i += 1
        out.append(code[m.start():i])
    return out
found = blocks(new)
ok = len(found) == 1
if ok:
    block = found[0]
    ok = block.count("binaries.executable()") == 1 and "browser()" in block and ("-Xes-long-as-bigint" in block) == bigint
    ok = ok and block.count("nodejs()") == len(re.findall(r"nodejs\(\)", blocks(old)[0]))
def words(text):
    return re.sub(r"\s", "", text)
# Every line the app had is still there. A block's last brace may move to a line of its own, with what follows it.
for line in old.split("\n"):
    for piece in re.split(r"\}(?=\s*(?://.*)?$)", re.sub(r"^\s*js\s*\{", "", line)):
        ok = ok and words(piece) in words(new)
sys.exit(0 if ok else 1)
PY
}
js_case() { # label, name, js text, Keliver version
  local app rc big=no
  app="$(KELIVER_VERSION="$4" scaffold "$2")"; set_js "$app" "$3"; cp "$app/build.gradle" "$WORK/$2.orig"
  [ "$4" = 0.5.0 ] && big=yes
  ( cd "$app" && env -u KELIVER_VERSION "$DEV" >/dev/null 2>&1 ); rc=$?
  if [ "$rc" = 0 ] && js_edited "$app/build.gradle" "$WORK/$2.orig" "$big"; then
    ok "js block: $1 ($4) is accepted and keeps its lines"
  else
    bad "js block: $1 ($4) (exit $rc): $(sed -n '/^ *js/,/^ *}/p' "$app/build.gradle" | tr '\n' '|')"
  fi
}
for v in 0.4.1 0.5.0; do
  s="${v//./}"
  js_case "browser(); nodejs() on one line" "Jsone$s" '  js { browser(); nodejs() }' "$v"
  js_case "nodejs(); browser() on one line" "Jsrev$s" '  js { nodejs(); browser() }' "$v"
  js_case "browser() then nodejs(), comments" "Jsmulti$s" '  js { // the guest\n    browser() // for the bundle\n    // nodejs() is for jsNodeTest\n    nodejs()\n  }' "$v"
  js_case "nodejs() then browser(), a block comment" "Jsmultirev$s" '  js {\n    /* tests:\n       binaries.executable() is not here yet } */\n    nodejs()\n    browser()\n  }' "$v"
  js_case "the closing brace after the last call" "Jsbrace$s" '  js {\n    browser()\n    nodejs() }' "$v"
done
js_case "a commented-out js block above it" Jscommented '  // js { nodejs() }\n  js { browser(); nodejs() } // targets' 0.4.1
js_refused() { # label, name, js text
  local app rc before
  app="$(scaffold "$2")"; set_js "$app" "$3"; before="$(fingerprint "$app")"
  ( cd "$app" && "$DEV" >/dev/null 2>&1 ); rc=$?
  [ "$rc" = 3 ] && [ "$(fingerprint "$app")" = "$before" ] && ok "js block: $1 is refused, app unchanged" || bad "js block: $1 (exit $rc)"
}
js_refused "a configured browser { }" Jsconfig '  js { browser { testTask { enabled = false } }; nodejs() }'
js_refused "another statement in the block" Jsother '  js {\n    browser()\n    nodejs()\n    useCommonJs()\n  }'
js_refused "a string in the block" Jsstring '  js {\n    browser()\n    "x"\n  }'
js_refused "two js blocks" Jstwo '  js { browser() }\n  js { nodejs() }'
js_refused "browser() twice" Jstwice '  js { browser(); browser() }'
js_refused "only a commented-out browser()" Jsnobrowser '  js {\n    // browser()\n    nodejs()\n  }'
js_refused "a block that is never closed" Jsopen '  js {\n    browser()\n    /* }'
js_refused "no js block of its own line" Jsinline '  targets.js { browser(); nodejs() }'

# --- 6. named screen that does not exist -------------------------------------
G="$(scaffold Named)"
( cd "$G" && "$DEV" --screen NoSuchScreen >/dev/null 2>&1 ); rc=$?
chk "unknown --screen rejected" 3 "$rc"

# --- 7. refuses to overwrite an existing device dir --------------------------
( cd "$A" && "$DEV" >/dev/null 2>&1 ); rc=$?
chk "existing device dir not overwritten" 1 "$rc"

# --- 7b. the Keliver version follows the app's appRuntime.keliverVersion ------
set_app_version() { python3 -c 'import json,sys
p=sys.argv[1]; d=json.load(open(p)); d["appRuntime"]["keliverVersion"]=sys.argv[2]; json.dump(d,open(p,"w"),indent=2)' "$1/keliver.portal.json" "$2"; }
O="$(KELIVER_VERSION=0.3.3 scaffold Older)"   # keliver-init for an app on 0.3.3
( cd "$O" && env -u KELIVER_VERSION "$DEV" >/dev/null 2>&1 ); rc=$?
chk "an app pinned to 0.3.3 scaffolds" 0 "$rc"
grep -q 'keliver-treehouse-guest:0\.3\.3' "$O/build.gradle" && ! grep -q 'dev\.keliver:[a-z-]*:0\.4\.1' "$O/build.gradle" \
  && ok "an app pinned to 0.3.3 gets 0.3.3 guest dependencies, none of 0.4.1" || bad "an app pinned to 0.3.3 got another version: $(grep -o 'dev\.keliver:[a-z-]*:[0-9.]*' "$O/build.gradle" | sort -u | tr '\n' ' ')"
V="$(scaffold Override)"; set_app_version "$V" 0.3.3
( cd "$V" && KELIVER_VERSION=0.3.4 "$DEV" >/dev/null 2>&1 ); rc=$?
grep -q 'keliver-treehouse-guest:0\.3\.4' "$V/build.gradle" && ok "KELIVER_VERSION overrides the app's version" || bad "KELIVER_VERSION did not override the app's version (exit $rc)"
X="$(scaffold Badver)"; set_app_version "$X" 'x"y'; before="$(fingerprint "$X")"
( cd "$X" && env -u KELIVER_VERSION "$DEV" >/dev/null 2>&1 ); rc=$?
chk "a malformed appRuntime.keliverVersion is refused" 1 "$rc"
[ "$(fingerprint "$X")" = "$before" ] && ok "the refused app is byte-identical" || bad "the refused app was changed"

# --- 7b1. L3 (review of #299): no fixed fallback version ----------------------
# The app's Keliver version picks the whole toolchain (keliver-runtime-line.sh), so the guest-side
# scaffolders refuse a keliver.portal.json that cannot be read or parsed, or names no
# appRuntime.keliverVersion, as the host scaffolders do; KELIVER_VERSION still overrides it.
ED="$ROOT/scripts/keliver-new-editor.sh"
portal_refused() { # <label> <portal.json content> <message fragment>
  local label="$1" json="$2" want="$3" app out rc before
  app="$(scaffold "Nover$((pass + fail))")"; printf '%s' "$json" > "$app/keliver.portal.json"; before="$(fingerprint "$app")"
  out="$( cd "$app" && env -u KELIVER_VERSION "$DEV" 2>&1 )"; rc=$?
  [ "$rc" = 1 ] && [[ "$out" == *"$want"* ]] && [[ "$out" == *"or set KELIVER_VERSION"* ]] && [ "$(fingerprint "$app")" = "$before" ] \
    && ok "device target: $label is refused, byte-identical" || bad "device target: $label (exit $rc): $(printf '%s' "$out" | tail -1)"
  out="$( cd "$app" && env -u KELIVER_VERSION "$ED" Nover 2>&1 )"; rc=$?
  [ "$rc" = 1 ] && [[ "$out" == *"$want"* ]] && [ ! -e "$app/editor" ] \
    && ok "editor: $label is refused, no editor/ written" || bad "editor: $label (exit $rc): $(printf '%s' "$out" | tail -1)"
}
portal_refused "a keliver.portal.json that does not parse" '{ "screensDir": ' "keliver.portal.json cannot be read or parsed (JSONDecodeError"
portal_refused "a keliver.portal.json without appRuntime" '{ "screensDir": "src/jsMain/kotlin/screens" }' "names no appRuntime.keliverVersion"
portal_refused "an appRuntime that is not an object" '{ "screensDir": "src/jsMain/kotlin/screens", "appRuntime": "0.4.1" }' "names no appRuntime.keliverVersion"
portal_refused "an empty appRuntime.keliverVersion" '{ "appRuntime": { "widgetVersion": 1, "keliverVersion": " " } }' "names no appRuntime.keliverVersion"
portal_refused "a keliver.portal.json that is a JSON array" '[]' "names no appRuntime.keliverVersion"
# KELIVER_VERSION overrides a broken file (the documented way out), for both.
K1="$(scaffold Brokenok)"; printf '{ "screensDir": ' > "$K1/keliver.portal.json"
( cd "$K1" && KELIVER_VERSION=0.4.1 "$DEV" >/dev/null 2>&1 ); rc=$?
[ "$rc" = 0 ] && grep -q 'keliver-treehouse-guest:0\.4\.1' "$K1/build.gradle" \
  && ok "device target: KELIVER_VERSION=0.4.1 scaffolds an app whose keliver.portal.json does not parse" || bad "device target: KELIVER_VERSION with a broken keliver.portal.json (exit $rc)"
( cd "$K1" && KELIVER_VERSION=0.4.1 "$ED" Brokenok >/dev/null 2>&1 ); rc=$?
[ "$rc" = 0 ] && grep -q 'dev.keliver:portal-editor:0.4.1' "$K1/editor/build.gradle.kts" \
  && ok "editor: KELIVER_VERSION=0.4.1 scaffolds an app whose keliver.portal.json does not parse" || bad "editor: KELIVER_VERSION with a broken keliver.portal.json (exit $rc)"
# The editor follows the app's version, and refuses outside an app root unless KELIVER_VERSION is set.
K2="$(KELIVER_VERSION=0.3.3 scaffold Edolder)"
( cd "$K2" && env -u KELIVER_VERSION "$ED" Edolder >/dev/null 2>&1 ); rc=$?
[ "$rc" = 0 ] && grep -q 'dev.keliver:portal-editor:0.3.3' "$K2/editor/build.gradle.kts" \
  && ok "editor: an app pinned to 0.3.3 gets a 0.3.3 editor" || bad "editor: the 0.3.3 app's editor (exit $rc)"
mkdir -p "$WORK/notanapp"
out="$( cd "$WORK/notanapp" && env -u KELIVER_VERSION "$ED" Bare 2>&1 )"; rc=$?
[ "$rc" = 1 ] && [[ "$out" == *"no keliver.portal.json here"*"or set KELIVER_VERSION"* ]] && [ ! -e "$WORK/notanapp/editor" ] \
  && ok "editor: no keliver.portal.json is refused (no fixed fallback version)" || bad "editor: no keliver.portal.json (exit $rc): $out"
grep -q 'kotlin("multiplatform") version "2.2.0"' "$K1/editor/build.gradle.kts" && grep -q 'kotlin("plugin.compose") version "2.2.0"' "$K1/editor/build.gradle.kts" \
  && grep -q 'id("org.jetbrains.compose") version "1.8.2"' "$K1/editor/build.gradle.kts" \
  && ok "editor: a 0.4.1 app's editor builds on Kotlin 2.2.0 and Compose 1.8.2" || bad "editor: the 0.4.1 editor's toolchain: $(grep -E 'version "' "$K1/editor/build.gradle.kts" | tr -s ' ' | tr '\n' '|')"
# M1 (review of #299): a version past the newest line of keliver-runtime-line.sh's table is refused, as the
# other scaffolders do; message checked, nothing written. (The 0.5 line's editor, MS4-53 slice 3b, is
# keliver-new-editor-selftest.sh's.)
editor_refused() { # <label> <app version, or "env:<KELIVER_VERSION>"> <message fragment>
  local label="$1" v="$2" want="$3" app out rc
  app="$(KELIVER_VERSION=0.5.0 scaffold "Edref$((pass + fail))")"
  if [ "${v#env:}" != "$v" ]; then
    out="$( cd "$app" && KELIVER_VERSION="${v#env:}" "$ED" Edref 2>&1 )"; rc=$?
  else
    set_app_version "$app" "$v"
    out="$( cd "$app" && env -u KELIVER_VERSION "$ED" Edref 2>&1 )"; rc=$?
  fi
  [ "$rc" = 1 ] && [[ "$out" == *"$want"* ]] && [ ! -e "$app/editor" ] \
    && ok "editor: $label is refused, no editor/ written" || bad "editor: $label (exit $rc): $(printf '%s' "$out" | tail -1)"
}
editor_refused "an app on 1.0.0 (past the newest line)" 1.0.0 "knows Keliver lines up to 0.5; Keliver 1.0.0 needs a newer tools bundle"
editor_refused "KELIVER_VERSION=1.0.0" env:1.0.0 "knows Keliver lines up to 0.5; Keliver 1.0.0 needs a newer tools bundle"

# --- 7b2. NF2: the Zipline line follows the Keliver version ------------------
# Before 0.5.0 upstream Zipline; from 0.5.0 (a pre-release too) Keliver's Zipline fork, with the
# guest's Long as a JavaScript BigInt; never both in one app.
nameds() { grep -cE "['\"]$2['\":]" "$1" 2>/dev/null; }
grep -q "id 'app.cash.zipline' version '1.22.0'" "$A/settings.gradle" && grep -q "implementation 'app.cash.zipline:zipline:1.22.0'" "$A/build.gradle" \
  && [ "$(nameds "$A/settings.gradle" 'dev\.keliver\.zipline')$(nameds "$A/build.gradle" 'dev\.keliver\.zipline')" = 00 ] \
  && ! grep -q -- '-Xes-long-as-bigint' "$A/build.gradle" \
  && ok "NF2: an app on 0.4.1 keeps upstream Zipline 1.22.0, without Long as BigInt" || bad "NF2: the 0.4.1 app's Zipline changed"
# A version past the newest line this bundle knows (keliver-runtime-line.sh) is refused, not given
# the 0.5 line's toolchain (M1, review of #299); keliver-init refuses it the same way.
F="$(KELIVER_VERSION=0.5.0 scaffold Past)"; set_app_version "$F" 1.0.0; before="$(fingerprint "$F")"
out="$( cd "$F" && env -u KELIVER_VERSION "$DEV" 2>&1 )"; rc=$?
[ "$rc" != 0 ] && printf '%s' "$out" | grepq -q "knows Keliver lines up to 0.5; Keliver 1.0.0 needs a newer tools bundle" && [ "$(fingerprint "$F")" = "$before" ] \
  && ok "NF2: an app on 1.0.0 (past the newest line) is refused, byte-identical" || bad "NF2: an app on 1.0.0 (exit $rc): $(printf '%s' "$out" | tail -1)"
for v in 0.5.0 0.5.0-SNAPSHOT 0.5.3; do
  P="$(KELIVER_VERSION=$v scaffold "Fork${v//[.-]/}")"
  ( cd "$P" && env -u KELIVER_VERSION "$DEV" >/dev/null 2>&1 ); rc=$?
  if [ "$rc" = 0 ] && grep -q "id 'dev.keliver.zipline' version '1.28.0-keliver.3'" "$P/settings.gradle" \
    && grep -q "^  id 'dev.keliver.zipline'$" "$P/build.gradle" \
    && grep -q "implementation 'dev.keliver.zipline:zipline:1.28.0-keliver.3'" "$P/build.gradle" \
    && [ "$(nameds "$P/settings.gradle" 'app\.cash\.zipline')$(nameds "$P/build.gradle" 'app\.cash\.zipline')" = 00 ] \
    && [ "$(grep -c "compilerOptions.freeCompilerArgs.add('-Xes-long-as-bigint')" "$P/build.gradle")" = 1 ] \
    && python3 -c 'import re,sys; b=open(sys.argv[1]).read(); m=re.search(r"\n(\s*)js \{\n(.*?)\n\1\}", b, re.S); sys.exit(0 if m and "binaries.executable()" in m.group(2) and "-Xes-long-as-bigint" in m.group(2) else 1)' "$P/build.gradle" \
    && grep -q "id 'org.jetbrains.kotlin.multiplatform' version '2.4.21'" "$P/settings.gradle"; then
    ok "NF2: an app on $v gets Keliver's Zipline fork (plugin, library) and Long as BigInt in its js block, Kotlin 2.4.21"
  else
    bad "NF2: an app on $v (exit $rc): $(grep -hE "zipline|bigint|kotlin.multiplatform" "$P/settings.gradle" "$P/build.gradle" | tr -s ' ' | tr '\n' '|')"
  fi
done
# review-340: a plugin line pinned to another version than the libraries get is left alone and warned about.
W1="$(KELIVER_VERSION=0.5.0 scaffold StalePin)"
python3 -c 'import re,sys
p=sys.argv[1]; s=open(p).read()
s=re.sub(r"(\n(\s*)id .org\.jetbrains\.compose. version .[^\x27]+.)", "\\1\n\\2id \x27dev.keliver.zipline\x27 version \x271.28.0-keliver.1\x27", s, count=1)
open(p,"w").write(s)' "$W1/settings.gradle"
out="$( cd "$W1" && env -u KELIVER_VERSION "$DEV" 2>&1 )"
printf '%s' "$out" | grepq -q "pins dev.keliver.zipline at 1.28.0-keliver.1, and the libraries this adds build on 1.28.0-keliver.3" \
  && grep -q "id 'dev.keliver.zipline' version '1.28.0-keliver.1'" "$W1/settings.gradle" \
  && ok "review-340: an existing plugin line on another version is warned about and left as it was" || bad "review-340: no warning for a stale plugin pin: $(printf '%s' "$out" | tail -2)"
# An app already on the other line's Zipline is refused, byte-identical.
M1="$(KELIVER_VERSION=0.5.0 scaffold MixUp)"
python3 -c 'import re,sys
p=sys.argv[1]; s=open(p).read()
s=re.sub(r"(\n(\s*)id .org\.jetbrains\.compose. version .[^\x27]+.)", "\\1\n\\2id \x27app.cash.zipline\x27 version \x271.22.0\x27", s, count=1)
open(p,"w").write(s)' "$M1/settings.gradle"
before="$(fingerprint "$M1")"
( cd "$M1" && env -u KELIVER_VERSION "$DEV" >/dev/null 2>&1 ); rc=$?
chk "NF2: an app on 0.5.0 whose settings name app.cash.zipline is refused" 3 "$rc"
[ "$(fingerprint "$M1")" = "$before" ] && ok "NF2: the refused 0.5.0 app is byte-identical" || bad "NF2: the refused 0.5.0 app was changed"
M2="$(scaffold MixDown)"
printf "\n// dependencies { implementation 'dev.keliver.zipline:zipline:1.28.0-keliver.3' }\n" >> "$M2/build.gradle"
before="$(fingerprint "$M2")"
( cd "$M2" && env -u KELIVER_VERSION "$DEV" >/dev/null 2>&1 ); rc=$?
chk "NF2: an app on 0.4.1 whose build names dev.keliver.zipline is refused" 3 "$rc"
[ "$(fingerprint "$M2")" = "$before" ] && ok "NF2: the refused 0.4.1 app is byte-identical" || bad "NF2: the refused 0.4.1 app was changed"
# A fork-line app whose js block is already an executable gets the flag once, under it.
E5="$(KELIVER_VERSION=0.5.0 scaffold Already)"
python3 -c 'import re,sys
p=sys.argv[1]; s=open(p).read()
s=re.sub(r"\n(\s*)js \{ browser\(\) \}", "\n\\1js {\n\\1  browser()\n\\1  binaries.executable()\n\\1}", s, count=1)
open(p,"w").write(s)' "$E5/build.gradle"
( cd "$E5" && env -u KELIVER_VERSION "$DEV" >/dev/null 2>&1 ); rc=$?
[ "$rc" = 0 ] && [ "$(grep -c -- "-Xes-long-as-bigint')" "$E5/build.gradle")" = 1 ] \
  && grep -A2 'binaries.executable()' "$E5/build.gradle" | grepq -q -- '-Xes-long-as-bigint' \
  && ok "NF2: an executable js block on 0.5.0 gets Long as BigInt once, under binaries.executable()" || bad "NF2: the executable js block on 0.5.0 (exit $rc)"
# The class names in the signing block (app.cash.zipline.gradle....) are not a Zipline coordinate.
S1="$(KELIVER_VERSION=0.5.0 scaffold Signed)"
printf '\ntasks.withType(app.cash.zipline.gradle.ZiplineCompileTask).configureEach { }\n' >> "$S1/build.gradle"
( cd "$S1" && env -u KELIVER_VERSION "$DEV" >/dev/null 2>&1 ); rc=$?
chk "NF2: app.cash.zipline class names (the signing block) on 0.5.0 are not refused" 0 "$rc"

# --- 7c. the tools bundle's layout (bin/ beside templates/), a symlink, no template
KP="$WORK/bundle"; mkdir -p "$KP/bin" "$KP/templates" "$WORK/links"
cp "$DEV" "$ROOT/scripts/keliver-runtime-line.sh" "$KP/bin/"; cp -R "$ROOT/scripts/templates/guest" "$KP/templates/"
ln -s "$KP/bin/keliver-new-device-target.sh" "$WORK/links/kndt"
L1="$(scaffold Linked)"
( cd "$L1" && "$WORK/links/kndt" >/dev/null 2>&1 ); rc=$?
chk "the bundle layout, through a symlink" 0 "$rc"
grep -q '^package linked\.device$' "$L1/src/jsMain/kotlin/device/KeliverTiming.kt" 2>/dev/null \
  && ok "the bundle layout: KeliverTiming.kt from templates/guest" || bad "the bundle layout: no KeliverTiming.kt"
rm -r "$KP/templates/guest"
N="$(scaffold Notmpl)"; before="$(fingerprint "$N")"
( cd "$N" && "$KP/bin/keliver-new-device-target.sh" >/dev/null 2>&1 ); rc=$?
chk "no templates/guest is refused" 1 "$rc"
[ "$(fingerprint "$N")" = "$before" ] && ok "no templates/guest: app unchanged" || bad "no templates/guest: the app was changed"
cp -R "$ROOT/scripts/templates/guest" "$KP/templates/"; rm "$KP/bin/keliver-runtime-line.sh"
N2="$(scaffold Noline)"; before="$(fingerprint "$N2")"
( cd "$N2" && "$KP/bin/keliver-new-device-target.sh" >/dev/null 2>&1 ); rc=$?
chk "NF2: no keliver-runtime-line.sh beside it is refused" 1 "$rc"
[ "$(fingerprint "$N2")" = "$before" ] && ok "NF2: no keliver-runtime-line.sh: app unchanged" || bad "NF2: no keliver-runtime-line.sh: the app was changed"
cp "$ROOT/scripts/keliver-new-editor.sh" "$KP/bin/"
out="$( cd "$N2" && env -u KELIVER_VERSION "$KP/bin/keliver-new-editor.sh" Noline 2>&1 )"; rc=$?
[ "$rc" = 1 ] && [[ "$out" == *"keliver-runtime-line.sh is missing beside this script"* ]] && [ ! -e "$N2/editor" ] \
  && ok "editor: no keliver-runtime-line.sh beside it is refused, no editor/ written" || bad "editor: no keliver-runtime-line.sh beside it (exit $rc): $(printf '%s' "$out" | tail -1)"

# --- 8. the generated output actually compiles -------------------------------
if [ $DO_COMPILE = 1 ]; then
  compile_app "$A"; chk "single-screen generated output COMPILES" 0 "$?"
  compile_app "$B"; chk "two-screen generated output COMPILES" 0 "$?"
else
  echo "  SKIP  compile checks (pass --compile)"
fi

echo
echo "passed: $pass   failed: $fail"
echo "artifacts: $WORK"
[ "$fail" -eq 0 ]
