# shellcheck shell=bash
# Sourced by the reference-app / ios-host harness scripts (prepare.sh, ios.sh, local-maven/route.sh,
# w3/tools.sh). Defines gradle_retry: run a Gradle command, retrying it twice (after 60 s and 180 s)
# when its output is a Plugin Portal / repository resolution failure and nothing else.
#
#   gradle_retry ./gradlew --console=plain assembleDebug ...
#
# Why: the Plugin Portal is the only host of some plugin markers we use (app.cash.zipline,
# com.gradle.develocity are not on Maven Central, so a Central fallback cannot serve them), and it
# intermittently does not answer; every unwrapped invocation was a single point of failure
# (2026-12-15: PR #440's reference-app prepare step, PR #447's local-maven route). The decision lives in
# scripts/ci-retry-on-resolution-flake.sh (its self-test covers it).
#
# Needs REPO (this checkout) set by the sourcing script.
gradle_retry() {
  bash "$REPO/scripts/ci-retry-on-resolution-flake.sh" "$@"
}
