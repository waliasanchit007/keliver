#!/usr/bin/env bash
# Copyright (C) 2026 Keliver contributors. Licensed under the Apache License, Version 2.0.
#
# keliver-release-ref-check.sh central  <release tag> <version typed out>
# keliver-release-ref-check.sh packages <tag, branch or commit>
#
# What the publishing workflows ask before they build anything. Run in a full clone
# (fetch-depth 0), so origin/main and the tags are there. Prints `sha=`, `version=` and `tag=`
# (also to $GITHUB_OUTPUT), and every later job checks out that sha, so a ref moved during the run is
# never built.
#   both:     the commit is on origin/main's first-parent line (a merge commit or a direct one, never
#             a commit inside a merged branch); a v<...> tag names the KELIVER_VERSION of its commit.
#   central:  the ref is the tag v<KELIVER_VERSION>, the version is typed out, and it is not a
#             SNAPSHOT (a snapshot upload cannot be held in review).
set -euo pipefail

VERSION_FILE="build-support/src/main/kotlin/dev/keliver/buildsupport/RedwoodBuildPlugin.kt"
refuse() { echo "::error::$*" >&2; exit 1; }

mode="${1:?central or packages}"
ref="${2-}"
typed="${3-}"
[[ "$mode" == central || "$mode" == packages ]] || refuse "unknown mode '$mode': central or packages."
[[ "$ref" =~ ^[A-Za-z0-9_][A-Za-z0-9._/+-]*$ ]] || refuse "'$ref' is not a tag, branch or commit name."

resolve() { git rev-parse --verify --quiet "$1^{commit}"; }

tag=""
name="${ref#refs/tags/}"
if resolve "refs/tags/$name" > /dev/null; then
  tag="$name"
  sha="$(resolve "refs/tags/$name")"
elif [ "$mode" = central ]; then
  refuse "'$ref' is not a tag. Maven Central releases only from the tag v<KELIVER_VERSION>."
else
  sha="$(resolve "origin/$ref" || resolve "$ref")" || refuse "'$ref' is not a tag, branch or commit of this repository."
fi

git merge-base --is-ancestor "$sha" origin/main \
  || refuse "'$ref' ($sha) is not on main. Merge it, then tag the commit on main."
# Main's own line, not only its history: a merged release branch's inner commits carry the same
# KELIVER_VERSION as the merge, and are not what was merged. (grep reads to the end: no broken pipe.)
git rev-list --first-parent origin/main | grep -Fx "$sha" > /dev/null \
  || refuse "'$ref' ($sha) is inside a branch that was merged, not a commit of main's own line. Name the merge commit."

version="$(git show "$sha:$VERSION_FILE" | sed -nE 's/.*KELIVER_VERSION = "([^"]+)".*/\1/p' | head -1)"
[ -n "$version" ] || refuse "no KELIVER_VERSION in $VERSION_FILE at $sha."

if [ "$mode" = central ]; then
  [[ "$version" != *-SNAPSHOT ]] \
    || refuse "$version is a SNAPSHOT, which cannot be held for review. Set a release version and tag it."
  [ "$tag" = "v$version" ] || refuse "version $version is released only from its tag v$version (given '$ref')."
  [ "$typed" = "$version" ] || refuse "confirm_version '$typed' is not the release version '$version'."
  # The upload is held for review, and its manifest written, by the tagged commit's own build and
  # scripts.
  { git cat-file -e "$sha:scripts/keliver-central-manifest.sh" 2>/dev/null \
      && git show "$sha:$VERSION_FILE" | grep -F 'keliverAutoRelease' > /dev/null; } \
    || refuse "$ref is older than the review-mode release (no upload manifest or no keliverAutoRelease). Tag a newer commit."
elif [[ "$tag" == v* && "${tag#v}" != "$version" ]]; then
  refuse "tag $tag does not match KELIVER_VERSION $version. Bump the constant before tagging."
fi

# tag= is the bare name (empty for a branch or commit), whatever form the ref was given in.
printf 'sha=%s\nversion=%s\ntag=%s\n' "$sha" "$version" "$tag" | tee -a "${GITHUB_OUTPUT:-/dev/null}"
