#!/usr/bin/env bash
# Copyright (C) 2026 Keliver contributors. Licensed under the Apache License, Version 2.0.
#
# keliver-workflow-guard.sh [repository root]
#
# Rules for the workflows and the Gradle wrappers (docs/CI_RUNNER_SETUP.md):
#   1. every action from outside this repository is pinned to a full commit hash, with the
#      version in a comment:   uses: owner/name@<40 hex> # v1.2.3
#   2. every workflow states its token's rights in a top-level `permissions:` block;
#   3. no `run:` or `script:` text pastes in what a caller typed (inputs, branch names,
#      pull request text): it goes through `env:`;
#   4. a job that reads a publishing secret runs in the `maven-central` environment;
#   5. every Gradle wrapper (and wrapper template) names its distribution's sha256, and two
#      that name one distribution name the same sha256.
#   6. a line that reads a runner variable (vars.*_RUNNER, vars['*_RUNNER']), and a line of a
#      `runs-on:` that says self-hosted, also asks that a pull request's AUTHOR is the
#      repository's owner: a bot's branch here must not reach a self-hosted machine before
#      review.
set -euo pipefail

ROOT="${1:-$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)}"
cd "$ROOT"

fail=0
refuse() { echo "workflow-guard: $*" >&2; fail=1; }

shopt -s nullglob
workflows=(.github/workflows/*.yml .github/workflows/*.yaml)
actions=(.github/actions/*/action.yml .github/actions/*/action.yaml)
[ "${#workflows[@]}" -gt 0 ] || { echo "workflow-guard: no workflows under $ROOT/.github/workflows" >&2; exit 1; }

for f in "${workflows[@]}" ${actions[@]+"${actions[@]}"}; do
  # 1. pins
  while IFS= read -r line; do
    refuse "$f:${line%%:*}: not pinned to a commit hash with its version in a comment: ${line#*:}"
  done < <(grep -nE '^[[:space:]]*(-[[:space:]]+)?uses:' "$f" \
    | grep -vE "uses:[[:space:]]+\./" \
    | grep -vE "uses:[[:space:]]+[^@[:space:]]+@[0-9a-f]{40}[[:space:]]+#[[:space:]]+v[0-9]" || true)

  # 3. caller text in run/script blocks
  while IFS= read -r line; do
    refuse "$f:$line: caller text pasted into a command; pass it through env:"
  done < <(awk '
    function caller(s) {
      return s ~ /\$\{\{[^}]*(inputs(\.|\[)|github\.(head_ref|base_ref|ref_name|ref)([^A-Za-z0-9_]|$)|github\.event\.pull_request\.(title|body|head\.(ref|label))|github\.event\.head_commit)/
    }
    {
      match($0, /^[ ]*/); indent = RLENGTH
      if (block && $0 !~ /^[ ]*$/ && indent <= key) block = 0
      if (block) { if (caller($0)) print NR; next }
      if ($0 ~ /^[ ]*(-[ ]+)?(run|script):/) {
        key = index($0, $0 ~ /^[ ]*(-[ ]+)?run:/ ? "run:" : "script:") - 1
        if (caller($0)) print NR
        block = 1
      }
    }' "$f")
done

for f in "${workflows[@]}"; do
  # 2. permissions
  grep -qE '^permissions:' "$f" || refuse "$f: no top-level permissions: block"

  # 6. who may reach a runner a variable names (comments do not count)
  while IFS= read -r line; do
    refuse "$f:${line%%:*}: reads a runner variable without asking github.event.pull_request.user.login == github.repository_owner"
  done < <(grep -nE "vars(\.|\[[[:space:]]*['\"])[A-Za-z0-9_]*RUNNER" "$f" \
    | grep -vE '^[0-9]+:[[:space:]]*#' \
    | grep -vF 'github.event.pull_request.user.login == github.repository_owner' || true)
  while IFS= read -r line; do
    refuse "$f:$line: names a self-hosted runner without asking github.event.pull_request.user.login == github.repository_owner"
  done < <(awk '
    /^[ ]*#/ { next }
    {
      match($0, /^[ ]*/); indent = RLENGTH
      if (block && $0 !~ /^[ ]*$/ && indent <= key && $0 !~ /^[ ]*- /) block = 0
      if (block && $0 !~ /^[ ]*$/ && indent < key) block = 0
      if ($0 ~ /^[ ]*runs-on:/) { block = 1; key = indent }
      if (block && tolower($0) ~ /self-hosted/ &&
          index($0, "github.event.pull_request.user.login == github.repository_owner") == 0) print NR
    }' "$f")

  # 4. publishing secrets only inside the environment
  while IFS= read -r job; do
    refuse "$f: job '$job' reads a publishing secret outside the maven-central environment"
  done < <(awk '
    function flush() { if (job != "" && secret && !env) print job; secret = 0; env = 0 }
    /^jobs:/ { jobs = 1; next }
    jobs && /^  [A-Za-z0-9_-]+:[ ]*$/ { flush(); job = $1; sub(/:$/, "", job); next }
    jobs && /secrets\.(SONATYPE_|SIGNING_)/ { secret = 1 }
    jobs && /^    environment:[ ]+maven-central[ ]*$/ { env = 1 }
    END { flush() }' "$f")
done

# 5. wrappers
seen=""
while IFS= read -r f; do
  url="$(sed -n 's/^distributionUrl=//p' "$f")"
  [ -n "$url" ] || continue
  sum="$(sed -n 's/^distributionSha256Sum=//p' "$f")"
  if ! [[ "$sum" =~ ^[0-9a-f]{64}$ ]]; then
    refuse "$f: no distributionSha256Sum for ${url##*/}"
    continue
  fi
  other="$(printf '%s' "$seen" | awk -F'\t' -v u="$url" '$1 == u { print $2; exit }')"
  if [ -n "$other" ] && [ "$other" != "$sum" ]; then
    refuse "$f: ${url##*/} has sha256 $sum here and $other in another wrapper"
  fi
  seen="$seen$url"$'\t'"$sum"$'\n'
done < <(find . -name '*wrapper.properties' -not -path '*/build/*' -not -path '*/.gradle/*' -not -path '*/node_modules/*' | sort)

[ "$fail" = 0 ] || exit 1
echo "workflow-guard: ok (${#workflows[@]} workflows)"
