#!/usr/bin/env bash
#
# Selftest for scripts/corpus-golden-android.sh's report-only rule (MS4-33 M1): with KELIVER_GOLDEN_REPORT_ONLY=1 a Gradle
# failure is excused only when the run produced control.tsv AND golden.tsv; a missing file (control failed, zero samples, a
# compile break) still returns Gradle's exit code. Runs the real script in a scratch layout with a fake adb and gradlew.
set -uo pipefail
HERE="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd -P)"
T="$(mktemp -d)"
trap 'rm -rf "$T"' EXIT
mkdir -p "$T/repo/scripts" "$T/bin"
cp "$HERE/corpus-golden-android.sh" "$T/repo/scripts/"
cat > "$T/bin/adb" <<'EOF'
#!/usr/bin/env bash
case "$*" in
  devices*) printf 'List of devices attached\nfake1\tdevice\n' ;;
  *sys.boot_completed*) echo 1 ;;
  *) echo fake ;;
esac
exit 0
EOF
# The fake gradlew writes what GRADLE_WRITES names (control, golden, both, none) and exits GRADLE_RC.
cat > "$T/repo/gradlew" <<'EOF'
#!/usr/bin/env bash
d=keliver-compose-core-composeui/build/outputs/connected_android_test_additional_output/debug/connected/dev
mkdir -p "$d"
case "$GRADLE_WRITES" in *control*|both) printf 'x\ty\n' > "$d/control.tsv" ;; esac
case "$GRADLE_WRITES" in *golden*|both) printf 'id\tequal\tequal\n' > "$d/golden.tsv" ;; esac
exit "${GRADLE_RC:-0}"
EOF
chmod +x "$T/bin/adb" "$T/repo/gradlew"

fail=0
check() { # name report-only writes gradle-rc expected-rc
  rm -rf "$T/repo/keliver-compose-core-composeui" "$T/ev"
  PATH="$T/bin:$PATH" KELIVER_GOLDEN_REPORT_ONLY="$2" GRADLE_WRITES="$3" GRADLE_RC="$4" \
    bash "$T/repo/scripts/corpus-golden-android.sh" "$T/ev" >/dev/null 2>&1
  got=$?
  if [ "$got" = "$5" ]; then echo "ok   $1 (exit $got)"; else echo "FAIL $1: expected $5, got $got"; fail=1; fi
}
check "report-only, both files, gradle fails: excused"   1 both    1 0
check "report-only, control only, gradle fails: fails"   1 control 1 1
check "report-only, golden only, gradle fails: fails"    1 golden  1 1
check "report-only, no files, gradle fails: fails"       1 none    1 1
check "report-only, gradle passes: passes"               1 both    0 0
check "enforcing, both files, gradle fails: fails"       0 both    1 1
exit "$fail"
