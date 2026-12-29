#!/usr/bin/env bash
# Copyright (C) 2026 Keliver contributors. Licensed under the Apache License, Version 2.0.
#
# The workflow guard on small made-up repositories: it passes a good one, and refuses each rule
# broken by one change.
set -euo pipefail

GUARD="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)/keliver-workflow-guard.sh"
WORK="$(mktemp -d)"
trap 'rm -rf "$WORK"' EXIT

sha=0123456789012345678901234567890123456789
sum=$(printf 'a%.0s' $(seq 64))

good() {
  rm -rf "$WORK/r"
  mkdir -p "$WORK/r/.github/workflows" "$WORK/r/gradle/wrapper" "$WORK/r/sample"
  cat > "$WORK/r/.github/workflows/w.yml" <<EOF
name: w
on: workflow_dispatch
permissions:
  contents: read
jobs:
  a:
    runs-on: ubuntu-latest
    steps:
      - uses: actions/checkout@$sha # v4.0.0
      - uses: ./.github/actions/local
      - env:
          REF: \${{ inputs.ref }}
        run: |
          echo "\$REF"

          echo done
      - uses: actions/checkout@$sha # v4.0.0
        with:
          ref: \${{ inputs.ref }}
  b:
    runs-on: ubuntu-latest
    environment: maven-central
    steps:
      - env:
          K: \${{ secrets.SIGNING_KEY }}
        run: test -n "\$K"
EOF
  printf 'distributionUrl=x/gradle-1-bin.zip\ndistributionSha256Sum=%s\n' "$sum" > "$WORK/r/gradle/wrapper/gradle-wrapper.properties"
  cp "$WORK/r/gradle/wrapper/gradle-wrapper.properties" "$WORK/r/sample/wrapper.properties"
}

failed=0
expect_ok() {
  if out="$(bash "$GUARD" "$WORK/r" 2>&1)"; then echo "ok: $1"; else echo "FAIL: $1: $out"; failed=1; fi
}
expect_refusal() {
  if out="$(bash "$GUARD" "$WORK/r" 2>&1)"; then
    echo "FAIL: $1: passed"; failed=1
  elif [[ "$out" != *"$2"* ]]; then
    echo "FAIL: $1: $out"; failed=1
  else
    echo "ok: $1"
  fi
}
edit() { sed "$1" "$WORK/r/$2" > "$WORK/t" && cp "$WORK/t" "$WORK/r/$2"; }
W=.github/workflows/w.yml

good; expect_ok "a good repository"
good; edit "s/@$sha # v4.0.0/@v4/" $W; expect_refusal "a tag instead of a hash" "not pinned"
good; edit "s/ # v4.0.0//" $W; expect_refusal "a hash without its version" "not pinned"
good; edit '/^permissions:/,/contents: read/d' $W; expect_refusal "no permissions block" "no top-level permissions"
good; edit 's/echo done/echo ${{ inputs.ref }}/' $W; expect_refusal "an input in a run block" "caller text"
good; edit 's/run: test -n "\$K"/run: echo ${{ github.head_ref }}/' $W; expect_refusal "a branch name in a one-line run" "caller text"
good; edit 's/run: test -n "\$K"/script: echo ${{ github.event.inputs.x }}/' $W; expect_refusal "an input in a script" "caller text"
for c in github.ref_name github.ref github.base_ref "inputs['x']"; do
  good; edit "s/echo done/echo \${{ ${c/\[/\\[} }}/" $W; expect_refusal "$c in a run block" "caller text"
done
good; edit 's/echo done/echo ${{ github.ref_type }}/' $W; expect_ok "a ref type in a run block"
good; edit '/environment: maven-central/d' $W; expect_refusal "secrets outside the environment" "outside the maven-central environment"
good; edit '/distributionSha256Sum/d' sample/wrapper.properties; expect_refusal "a wrapper without a sum" "no distributionSha256Sum"
good; edit "s/=$sum/=$(printf 'b%.0s' $(seq 64))/" sample/wrapper.properties; expect_refusal "two sums for one distribution" "another wrapper"
good; edit "s/runs-on: ubuntu-latest/runs-on: \${{ vars.CI_RUNNER || 'x' }}/" $W; expect_refusal "a runner variable for anyone" "runner variable"
good; edit "s/runs-on: ubuntu-latest/runs-on: \${{ github.event.pull_request.user.login == github.repository_owner \&\& vars.CI_RUNNER || 'x' }}/" $W; expect_ok "a runner variable for the owner"
for q in "'" '"'; do
  good; edit "s/runs-on: ubuntu-latest/runs-on: \${{ vars[${q}IOS_RUNNER${q}] || 'x' }}/" $W; expect_refusal "a runner variable by index ($q)" "runner variable"
done
good; edit 's/runs-on: ubuntu-latest/runs-on: self-hosted/' $W; expect_refusal "a literal self-hosted label" "self-hosted runner"
good; edit 's/runs-on: ubuntu-latest/runs-on: [Self-Hosted, macOS]/' $W; expect_refusal "a self-hosted label in a list" "self-hosted runner"
for list in '\n      - self-hosted' '\n    - self-hosted' '\n      labels: self-hosted'; do
  good; awk -v r="    runs-on:$list" '/runs-on: ubuntu-latest/ && !done { gsub(/\\n/, "\n", r); print r; done = 1; next } { print }' \
    "$WORK/r/$W" > "$WORK/t" && cp "$WORK/t" "$WORK/r/$W"
  expect_refusal "a self-hosted label on its own line (${list#\\n})" "self-hosted runner"
done
good; edit "s/echo done/echo self-hosted/" $W; expect_ok "the words outside runs-on"

[ "$failed" = 0 ] || exit 1
echo "keliver-workflow-guard-selftest: ok"
