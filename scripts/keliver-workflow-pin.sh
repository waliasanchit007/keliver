#!/usr/bin/env bash
# Copyright (C) 2026 Keliver contributors. Licensed under the Apache License, Version 2.0.
#
# keliver-workflow-pin.sh <owner/name> <40-hex commit> <version> [repository root]
#
# Moves every workflow and local action that uses <owner/name> (or a subdirectory action of it,
# such as actions/cache/restore) to that commit, with the version in the comment. How to find the
# commit: docs/CI_RUNNER_SETUP.md, "Moving a pinned action".
set -euo pipefail

repo="${1:?owner/name}"; sha="${2:?commit}"; version="${3:?version, like v4.1.0}"
ROOT="${4:-$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)}"
[[ "$repo" =~ ^[A-Za-z0-9_.-]+/[A-Za-z0-9_.-]+$ ]] || { echo "workflow-pin: not owner/name: $repo" >&2; exit 2; }
[[ "$sha" =~ ^[0-9a-f]{40}$ ]] || { echo "workflow-pin: not a full commit hash: $sha" >&2; exit 2; }
[[ "$version" =~ ^v[0-9]+(\.[0-9]+)*$ ]] || { echo "workflow-pin: not a version like v4.1.0: $version" >&2; exit 2; }

cd "$ROOT"
tmp="$(mktemp)"
trap 'rm -f "$tmp"' EXIT
changed=0
shopt -s nullglob
for f in .github/workflows/*.yml .github/workflows/*.yaml .github/actions/*/action.yml .github/actions/*/action.yaml; do
  sed -E "s|^([[:space:]]*(-[[:space:]]+)?uses:[[:space:]]+${repo//./\\.}(/[A-Za-z0-9_./-]+)?)@[^[:space:]]+([[:space:]]+#[[:space:]]+v[0-9.]+)?|\1@$sha # $version|" "$f" > "$tmp"
  if ! cmp -s "$f" "$tmp"; then
    cat "$tmp" > "$f"
    changed=$((changed + 1))
  fi
done
echo "workflow-pin: $repo @ $version in $changed file(s)"
