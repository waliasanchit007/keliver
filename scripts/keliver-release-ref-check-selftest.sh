#!/usr/bin/env bash
# Copyright (C) 2026 Keliver contributors. Licensed under the Apache License, Version 2.0.
#
# keliver-release-ref-check.sh on a made-up repository: what it lets through and what it refuses.
set -euo pipefail

CHECK="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)/keliver-release-ref-check.sh"
WORK="$(mktemp -d)"
trap 'rm -rf "$WORK"' EXIT
export GIT_CONFIG_GLOBAL=/dev/null GIT_CONFIG_NOSYSTEM=1
export GIT_AUTHOR_NAME=t GIT_AUTHOR_EMAIL=t@example.invalid GIT_COMMITTER_NAME=t GIT_COMMITTER_EMAIL=t@example.invalid
unset GITHUB_OUTPUT

f=build-support/src/main/kotlin/dev/keliver/buildsupport/RedwoodBuildPlugin.kt
git init -q -b main "$WORK/r"
cd "$WORK/r"
version() {
  mkdir -p "$(dirname "$f")"
  printf 'private const val KELIVER_VERSION = "%s"\n// keliverAutoRelease\n' "$1" > "$f"
  git add -A && git commit -q -m "$1"
}
version 0.9.0; git tag v0.9.0
mkdir scripts; : > scripts/keliver-central-manifest.sh
version 1.0.0; git tag v1.0.0; git tag -a v9.9.9 -m wrong
version 1.1.0; git tag -a v1.1.0 -m release
version 1.2.0-SNAPSHOT; git tag v1.2.0-SNAPSHOT
# A release branch: the version, then one more commit, merged. Three commits say 1.3.0; one is main's.
git checkout -q -b release
version 1.3.0; bump="$(git rev-parse HEAD)"
git commit -q --allow-empty -m "a late fix"
git checkout -q main
git merge -q --no-ff -m "merge the release" release
merge="$(git rev-parse HEAD)"
git update-ref refs/remotes/origin/main HEAD
git checkout -q -b side
version 2.0.0; git tag v2.0.0
git checkout -q main

failed=0
expect_ok() {
  local what="$1" out; shift
  if out="$(bash "$CHECK" "$@" 2>&1)" && [[ "$out" == *"sha="* ]]; then echo "ok: $what"; else echo "FAIL: $what: $out"; failed=1; fi
}
expect_refusal() {
  local what="$1" says="$2" out; shift 2
  if out="$(bash "$CHECK" "$@" 2>&1)"; then
    echo "FAIL: $what: passed: $out"; failed=1
  elif [[ "$out" != *"$says"* ]]; then
    echo "FAIL: $what: $out"; failed=1
  else
    echo "ok: $what"
  fi
}

expect_ok "central: the release tag on main" central v1.1.0 1.1.0
expect_ok "central: an older release tag on main" central v1.0.0 1.0.0
# The artifact names are made from `tag=`, which cannot hold a slash.
if out="$(bash "$CHECK" central refs/tags/v1.1.0 1.1.0 2>&1)" && grep -qx 'tag=v1.1.0' <<< "$out"; then
  echo "ok: central: a full ref gives the bare tag"
else
  echo "FAIL: central: a full ref gives the bare tag: $out"; failed=1
fi
expect_refusal "central: a tag off main" "is not on main" central v2.0.0 2.0.0
expect_refusal "central: the version not typed" "confirm_version" central v1.1.0 ""
expect_refusal "central: another version typed" "confirm_version" central v1.1.0 1.0.0
expect_refusal "central: a tag naming another version" "tag v1.0.0" central v9.9.9 1.0.0
expect_refusal "central: a commit" "is not a tag" central "$(git rev-parse main)" 1.2.0
expect_refusal "central: a branch" "is not a tag" central main 1.2.0
expect_refusal "central: a snapshot" "SNAPSHOT" central v1.2.0-SNAPSHOT 1.2.0-SNAPSHOT
expect_refusal "central: a commit from before the manifest" "older than the review-mode release" central v0.9.0 0.9.0
expect_ok "packages: the pushed tag" packages refs/tags/v1.1.0
expect_ok "packages: a commit on main" packages "$(git rev-parse main)"
expect_ok "packages: main" packages main
expect_refusal "packages: a tag off main" "is not on main" packages refs/tags/v2.0.0
expect_refusal "packages: a branch off main" "is not on main" packages side
expect_refusal "packages: a tag naming another version" "does not match" packages v9.9.9
expect_refusal "packages: nothing by that name" "is not a tag, branch or commit" packages nothing
git tag v1.3.0 "$bump"
expect_refusal "central: a commit inside the merged release branch" "inside a branch that was merged" central v1.3.0 1.3.0
expect_refusal "packages: the same" "inside a branch that was merged" packages refs/tags/v1.3.0
git tag -f v1.3.0 "$merge" > /dev/null
expect_ok "central: the release's merge commit" central v1.3.0 1.3.0
expect_ok "packages: the same" packages refs/tags/v1.3.0
expect_refusal "an option for a ref" "is not a tag, branch or commit name" packages --all

[ "$failed" = 0 ] || exit 1
echo "keliver-release-ref-check-selftest: ok"
