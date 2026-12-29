#!/usr/bin/env bash
#
# Run a command; if it fails AND its output carries the signature of a transient
# Gradle Plugin Portal / repository resolution failure, run it again after a wait:
# up to two more times (waits of 60 s, then 180 s; RETRY_DELAYS changes the list).
# Any other failure fails at once with its own status, and a failure that persists
# through the last retry fails for good.
#
#   scripts/ci-retry-on-resolution-flake.sh <command> [args...]
#
# Why: on 2026-12-05 two ci.yml jobs (embed-floor, production-host-build) failed on
# PRs #393 and #403 with "Plugin [id: 'app.cash.zipline', version: '1.22.0'] was not
# found in any of the following sources" (the Plugin Portal did not answer); a
# re-run of the job passed both times. This is the ONLY retry in ci.yml: it is for
# that signature, not for flaky tests.
#
# The signature (extended regex, matched against the command's combined output):
#   - Gradle's "Plugin [id: ...] was not found in any of the following sources"
#   - a timeout or connection failure on one line that names plugins.gradle.org or
#     repo*.maven.org ("Could not GET ...", "Read timed out", "Connect to ... failed").
#
# Environment:
#   RETRY_DELAYS  space-separated seconds to wait before each retry, one retry per
#                 entry (default "60 180"). RETRY_DELAY (one number, one retry) is
#                 used only when RETRY_DELAYS is unset: setting it LEAVES the default
#                 two-retry schedule.
#   RETRY_BUDGET  seconds (default: none). A retry is skipped when the time since the
#                 start, plus its wait, plus the longest attempt so far would pass this
#                 budget: for a long command inside a job with a timeout.
#   RETRY_LOG     directory for the attempt logs (default $RUNNER_TEMP or the temp dir).
#   RETRY_SIGNATURE overrides the regex (the self-test uses it).
set -uo pipefail
START=$SECONDS
longest=0

[ $# -gt 0 ] || { echo "usage: $0 <command> [args...]" >&2; exit 2; }

# grep is line-based: each alternative below must match within one line.
DEFAULT_SIGNATURE='was not found in any of the following sources'
DEFAULT_SIGNATURE+='|(Could not (resolve|GET|HEAD)|Read timed out|Connect timed out|Connection (reset|timed out)|Connect to [^ ]+ failed|SocketTimeoutException).*(plugins\.gradle\.org|repo[0-9]*\.maven\.org)'
DEFAULT_SIGNATURE+='|(plugins\.gradle\.org|repo[0-9]*\.maven\.org).*(Read timed out|Connect timed out|Connection (reset|timed out)|SocketTimeoutException)'
# Two download flakes whose own message names neither host (2026-12-16): the embed-floor check's wrapper
# around a Gradle resolution that died on a TLS read timeout (#467), and Robolectric fetching its android-all
# jar (#457). A genuinely unresolvable dependency prints the first too, so a persistent failure costs the
# two bounded retries, then fails with its own status.
DEFAULT_SIGNATURE+="|Gradle could not resolve the embed's classpath"
DEFAULT_SIGNATURE+='|Failed to fetch maven artifact org\.robolectric:android-all-instrumented'
# The same download as Gradle's short test log prints it (a scaffolded host's tests, 2026-12-29, #674): only Robolectric's
# fetcher and its line, no artifact and no host.
DEFAULT_SIGNATURE+='|AssertionError at MavenArtifactFetcher\.java:'
SIGNATURE="${RETRY_SIGNATURE:-$DEFAULT_SIGNATURE}"
DIR="${RETRY_LOG:-${RUNNER_TEMP:-${TMPDIR:-/tmp}}}"
LOG="$(mktemp "${DIR%/}/ci-retry.XXXXXX")" || exit 2

t0=$SECONDS
"$@" 2>&1 | tee "$LOG"
status=${PIPESTATUS[0]}
longest=$((SECONDS - t0))
[ "$status" -eq 0 ] && { rm -f "$LOG"; exit 0; }

if grep -Eq "$SIGNATURE" "$LOG"; then
  echo "::warning::resolution flake (exit $status): the output matches a Plugin Portal / repository resolution failure; retrying \`$*\` after a wait (up to ${RETRY_DELAYS:-${RETRY_DELAY:-60 180}} seconds, one retry per entry)"
  # Say what the Portal answers for the marker POM, so the next failure tells a 404 (which Gradle
  # may cache) from a server error or a rate limit. Never fails the script.
  coord="$(grep -Eo "[A-Za-z0-9_.-]+:[A-Za-z0-9_.-]+:[0-9][A-Za-z0-9_.+-]*" "$LOG" | grep -E '\.gradle\.plugin:' | head -n 1)"
  if [ -z "$coord" ]; then
    id="$(sed -n "s/.*Plugin \[id: '\([^']*\)', version: '\([^']*\)'\].*/\1:\2/p" "$LOG" | head -n 1)"
    [ -n "$id" ] && coord="${id%%:*}:${id%%:*}.gradle.plugin:${id#*:}"
  fi
  if [ -n "$coord" ]; then
    g="${coord%%:*}"; rest="${coord#*:}"; a="${rest%%:*}"; v="${rest#*:}"
    url="https://plugins.gradle.org/m2/${g//.//}/$a/$v/$a-$v.pom"
    code="$(curl -sS -o /dev/null -w '%{http_code}' -L --max-time 20 "$url" 2>/dev/null)" || code="${code:-curl failed}"
    echo "resolution flake: HTTP status ${code:-none} for $url"
  fi
  rm -f "$LOG"
  # Back off first: an immediate retry hit the same failing Portal answer (2026-12-14, the editor
  # E2E job's retry failed 7 s after the first attempt, 6 s builds both). A Portal outage that outlasts
  # one minute (2026-12-15, PRs #440 and #447, each failed after the single 60 s retry) gets a second,
  # longer wait: RETRY_DELAYS is the list of waits, one retry per entry (default "60 180").
  # RETRY_DELAY (one number) is kept for callers and the self-test.
  delays="${RETRY_DELAYS:-${RETRY_DELAY:-60 180}}"
  attempt=0
  # shellcheck disable=SC2086  # a word list on purpose
  for d in $delays; do
    attempt=$((attempt + 1))
    if [ -n "${RETRY_BUDGET:-}" ] && [ $((SECONDS - START + d + longest)) -gt "$RETRY_BUDGET" ]; then
      echo "resolution flake: retry $attempt would pass the ${RETRY_BUDGET} s budget ($((SECONDS - START)) s used, wait $d s, longest attempt $longest s); giving up" >&2
      exit "$status"
    fi
    sleep "$d"
    t0=$SECONDS
    "$@" 2>&1 | tee "$LOG"
    status=${PIPESTATUS[0]}
    [ $((SECONDS - t0)) -gt "$longest" ] && longest=$((SECONDS - t0))
    if [ "$status" -eq 0 ]; then rm -f "$LOG"; exit 0; fi
    if ! grep -Eq "$SIGNATURE" "$LOG"; then
      echo "retry $attempt failed (exit $status), not a resolution flake; not retrying. Output kept in $LOG" >&2
      exit "$status"
    fi
    echo "::warning::resolution flake again on retry $attempt (exit $status)"
  done
  echo "resolution flake persisted through $attempt retries; giving up. Output kept in $LOG" >&2
  exit "$status"
fi

echo "not a resolution flake (exit $status); not retrying. Output kept in $LOG" >&2
exit "$status"
