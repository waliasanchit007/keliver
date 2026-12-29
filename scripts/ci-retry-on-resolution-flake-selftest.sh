#!/usr/bin/env bash
#
# Self-test for ci-retry-on-resolution-flake.sh's decision, with fake commands.
#
#   scripts/ci-retry-on-resolution-flake-selftest.sh
#
# Writes only under a mktemp directory, which it removes.
# ok/bad only count; `A && ok || bad` cannot misfire because ok never fails.
# shellcheck disable=SC2015
set -uo pipefail

HERE="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd -P)"
RETRY="$HERE/ci-retry-on-resolution-flake.sh"
W="$(mktemp -d "${TMPDIR:-/tmp}/ci-retry-selftest.XXXXXX")" || exit 2
trap 'rm -rf "$W"' EXIT
export RETRY_LOG="$W" RETRY_DELAY=0
pass=0; fail=0
ok()  { printf '  PASS  %s\n' "$1"; pass=$((pass+1)); }
bad() { printf '  FAIL  %s\n' "$1"; fail=$((fail+1)); }

# A fake command: prints MSG and exits STATUS on its first N runs, then passes.
# It counts its runs in $W/count.
cat > "$W/fake.sh" <<'EOF'
#!/usr/bin/env bash
n=$(( $(cat "$W/count" 2>/dev/null || echo 0) + 1 ))
echo "$n" > "$W/count"
if [ "$n" -le "$FAILS" ]; then echo "$MSG"; exit "${STATUS:-1}"; fi
echo "fake: passed on run $n"
EOF
chmod +x "$W/fake.sh"
export W

run() { # <fails> <message> [status]  -> sets OUT, RC, RUNS
  rm -f "$W/count"
  OUT="$(FAILS="$1" MSG="$2" STATUS="${3:-1}" bash "$RETRY" "$W/fake.sh" 2>&1)"; RC=$?
  RUNS="$(cat "$W/count" 2>/dev/null || echo 0)"
}

SIG="Plugin [id: 'app.cash.zipline', version: '1.22.0'] was not found in any of the following sources:"
echo "=== decisions"
run 0 "unused"
{ [ $RC = 0 ] && [ "$RUNS" = 1 ]; } && ok "a passing command runs once and passes" || bad "pass: rc=$RC runs=$RUNS"

run 1 "$SIG"
{ [ $RC = 0 ] && [ "$RUNS" = 2 ] && grep -q '^::warning::' <<<"$OUT"; } \
  && ok "the plugin-resolution signature once: warned, retried, passed" || bad "flake once: rc=$RC runs=$RUNS out=$OUT"

run 1 "Could not GET 'https://plugins.gradle.org/m2/x.pom'. Read timed out"
{ [ $RC = 0 ] && [ "$RUNS" = 2 ]; } && ok "a Plugin Portal timeout is retried" || bad "timeout: rc=$RC runs=$RUNS"

run 1 "Gradle could not resolve the embed's classpath (log: /tmp/x/gradle.log)."
{ [ $RC = 0 ] && [ "$RUNS" = 2 ]; } && ok "the embed-floor check's classpath failure is retried (#467)" || bad "embed classpath: rc=$RC runs=$RUNS"

run 1 "Caused by: java.lang.RuntimeException: Failed to fetch maven artifact org.robolectric:android-all-instrumented:14-robolectric-10818077-i7"
{ [ $RC = 0 ] && [ "$RUNS" = 2 ]; } && ok "Robolectric's android-all download failure is retried (#457)" || bad "robolectric: rc=$RC runs=$RUNS"

run 1 "    java.lang.AssertionError at MavenArtifactFetcher.java:129"
{ [ $RC = 0 ] && [ "$RUNS" = 2 ]; } && ok "the same failure in Gradle's short test log is retried (#674)" || bad "robolectric, short: rc=$RC runs=$RUNS"

run 1 "    java.lang.AssertionError at GuestImageLoadTest.kt:52"
{ [ $RC = 1 ] && [ "$RUNS" = 1 ]; } && ok "a failed assertion of a test is not retried" || bad "assertion: rc=$RC runs=$RUNS"

run 1 "Failed to fetch maven artifact org.example:other:1"
{ [ $RC = 1 ] && [ "$RUNS" = 1 ]; } && ok "another artifact's fetch failure is not retried" || bad "other fetch: rc=$RC runs=$RUNS"

run 5 "$SIG"
{ [ $RC = 1 ] && [ "$RUNS" = 2 ]; } && ok "the signature twice: exactly one retry, then fails" || bad "flake twice: rc=$RC runs=$RUNS"

run 1 "e: file.kt:3:1 Unresolved reference: Foo" 7
{ [ $RC = 7 ] && [ "$RUNS" = 1 ] && ! grep -q '::warning::' <<<"$OUT"; } \
  && ok "another failure fails at once with its own exit status, no retry" || bad "other failure: rc=$RC runs=$RUNS"

run 1 "Execution failed for task ':test'. There were failing tests." 1
{ [ $RC = 1 ] && [ "$RUNS" = 1 ]; } && ok "a test failure is not retried" || bad "test failure: rc=$RC runs=$RUNS"

run 1 "Could not resolve com.example:lib:1.0 (internal mirror)" 1
{ [ $RC = 1 ] && [ "$RUNS" = 1 ]; } && ok "a resolution failure elsewhere (not the portal/central) is not retried" || bad "other resolution: rc=$RC runs=$RUNS"

# A curl shim on PATH: records its arguments, answers 404, so no network is used.
mkdir -p "$W/bin"
cat > "$W/bin/curl" <<'EOF'
#!/usr/bin/env bash
echo "$*" > "$W/curl-args"
printf 404
EOF
chmod +x "$W/bin/curl"
MARKER="- Plugin Repositories (could not resolve plugin artifact 'com.gradle.develocity:com.gradle.develocity.gradle.plugin:4.1')"
rm -f "$W/curl-args"
PATH="$W/bin:$PATH" run 1 "Plugin [id: 'com.gradle.develocity', version: '4.1'] was not found in any of the following sources:
$MARKER"
{ [ $RC = 0 ] && [ "$RUNS" = 2 ] \
  && grep -q 'HTTP status 404 for https://plugins.gradle.org/m2/com/gradle/develocity/com.gradle.develocity.gradle.plugin/4.1/com.gradle.develocity.gradle.plugin-4.1.pom' <<<"$OUT" \
  && grep -q -- '--max-time 20' "$W/curl-args"; } \
  && ok "the retry prints the marker POM's HTTP status (curl stubbed)" || bad "http status: rc=$RC runs=$RUNS out=$OUT"

rm -f "$W/curl-args"
PATH="$W/bin:$PATH" run 1 "Plugin [id: 'com.gradle.develocity', version: '4.1'] was not found in any of the following sources:"
{ [ $RC = 0 ] && grep -q 'HTTP status 404 for .*com.gradle.develocity.gradle.plugin-4.1.pom' <<<"$OUT"; } \
  && ok "the coordinate is derived from the Plugin [id, version] line when no artifact is named" || bad "derived coordinate: rc=$RC out=$OUT"

echo "=== two waits (RETRY_DELAYS)"
RETRY_DELAYS="0 0" run 2 "$SIG"
{ [ $RC = 0 ] && [ "$RUNS" = 3 ]; } && ok "two failures then a pass: the second retry passes" || bad "two waits, pass: rc=$RC runs=$RUNS"

RETRY_DELAYS="0 0" run 9 "$SIG"
{ [ $RC = 1 ] && [ "$RUNS" = 3 ]; } && ok "the signature three times: two retries, then fails" || bad "two waits, fail: rc=$RC runs=$RUNS"

# The first retry fails on the signature, the second on something else: no further retry, its own status.
rm -f "$W/count"
cat > "$W/mixed.sh" <<'EOF'
#!/usr/bin/env bash
n=$(( $(cat "$W/count" 2>/dev/null || echo 0) + 1 ))
echo "$n" > "$W/count"
if [ "$n" -le 2 ]; then echo "Plugin [id: 'x', version: '1'] was not found in any of the following sources:"; exit 1; fi
echo "e: Unresolved reference"; exit 9
EOF
chmod +x "$W/mixed.sh"
OUT="$(RETRY_DELAYS="0 0 0" bash "$RETRY" "$W/mixed.sh" 2>&1)"; RC=$?; RUNS="$(cat "$W/count")"
{ [ $RC = 9 ] && [ "$RUNS" = 3 ]; } && ok "a different failure on a retry stops the retrying with its own status" || bad "mixed: rc=$RC runs=$RUNS"

echo "=== default schedule (sleep shim)"
# A sleep shim records its arguments and returns at once; neither RETRY_DELAYS nor RETRY_DELAY is set.
cat > "$W/bin/sleep" <<'EOF'
#!/usr/bin/env bash
echo "$1" >> "$W/sleeps"
EOF
chmod +x "$W/bin/sleep"
rm -f "$W/sleeps" "$W/count"
OUT="$(env -u RETRY_DELAY -u RETRY_DELAYS PATH="$W/bin:$PATH" FAILS=9 MSG="$SIG" STATUS=1 bash "$RETRY" "$W/fake.sh" 2>&1)"; RC=$?
RUNS="$(cat "$W/count")"
{ [ $RC = 1 ] && [ "$RUNS" = 3 ] && [ "$(tr '\n' ' ' < "$W/sleeps")" = "60 180 " ]; } \
  && ok "the default schedule waits 60 s then 180 s: three runs, then fails" || bad "default schedule: rc=$RC runs=$RUNS sleeps=$(tr '\n' ' ' < "$W/sleeps")"

rm -f "$W/sleeps" "$W/count"
OUT="$(env -u RETRY_DELAYS RETRY_DELAY=5 PATH="$W/bin:$PATH" FAILS=9 MSG="$SIG" STATUS=1 bash "$RETRY" "$W/fake.sh" 2>&1)"; RC=$?
RUNS="$(cat "$W/count")"
{ [ $RC = 1 ] && [ "$RUNS" = 2 ] && [ "$(tr '\n' ' ' < "$W/sleeps")" = "5 " ]; } \
  && ok "RETRY_DELAY alone means one retry with that wait" || bad "RETRY_DELAY: rc=$RC runs=$RUNS"

echo "=== budget"
# With RETRY_BUDGET=0 the first retry's wait already passes the budget: no retry, the first status.
rm -f "$W/sleeps" "$W/count"
OUT="$(env -u RETRY_DELAY RETRY_DELAYS="60 180" RETRY_BUDGET=0 PATH="$W/bin:$PATH" FAILS=9 MSG="$SIG" STATUS=3 bash "$RETRY" "$W/fake.sh" 2>&1)"; RC=$?
RUNS="$(cat "$W/count")"
{ [ $RC = 3 ] && [ "$RUNS" = 1 ] && [ ! -e "$W/sleeps" ] && grep -q 'budget' <<<"$OUT"; } \
  && ok "a retry that would pass RETRY_BUDGET is skipped" || bad "budget skip: rc=$RC runs=$RUNS out=$OUT"

rm -f "$W/sleeps" "$W/count"
OUT="$(env -u RETRY_DELAY RETRY_DELAYS="60" RETRY_BUDGET=1000 PATH="$W/bin:$PATH" FAILS=1 MSG="$SIG" bash "$RETRY" "$W/fake.sh" 2>&1)"; RC=$?
RUNS="$(cat "$W/count")"
{ [ $RC = 0 ] && [ "$RUNS" = 2 ]; } && ok "a retry inside RETRY_BUDGET runs" || bad "budget ok: rc=$RC runs=$RUNS"

echo "=== $pass passed, $fail failed"
[ "$fail" -eq 0 ]
