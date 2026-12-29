#!/usr/bin/env bash
# Copyright (C) 2026 Keliver contributors. Licensed under the Apache License, Version 2.0.
#
# keliver-release-environment-check.sh <owner/repository> <environment>
#
# Refuses unless the environment exists and has at least one required reviewer. GitHub creates an
# environment that a workflow names and nobody made, without any protection, so the publishing job
# would start with nobody asked. Reads (never writes) with `gh` and GH_TOKEN; the run's own token
# needs `actions: read`. An answer that cannot be read is a refusal too.
set -euo pipefail

repo="${1:?owner/repository}"; environment="${2:?environment}"
refuse() { echo "::error::$* See docs/MAVEN_CENTRAL_SETUP.md, \"The maven-central environment\"." >&2; exit 1; }

# Only the reviewers rule has a `reviewers` array (GitHub's REST schema for an environment).
if ! reviewers="$(gh api "repos/$repo/environments/$environment" \
  --jq '[.protection_rules[]?.reviewers[]?] | length')"; then
  refuse "the environment '$environment' does not exist, or this token cannot read it (it needs actions: read)."
fi
[[ "$reviewers" =~ ^[0-9]+$ ]] || refuse "GitHub's answer about '$environment' has no list of protection rules."
[ "$reviewers" -gt 0 ] || refuse "the environment '$environment' has no required reviewer."
echo "release-environment: '$environment' asks $reviewers required reviewer(s)"
