#!/usr/bin/env bash
# MS4-05b: refresh the vendored copy of Google's Compose samples
# (keliver-compose-google-samples/vendored/, see its README.md).
#
# AndroidX's `@Sampled` functions are read at the release commits that match the
# pinned Compose (gradle/libs.versions.toml): material3 at one commit, foundation,
# foundation-layout, animation, animation-core and ui at another. Each commit is
# taken BY HAND from the AndroidX release notes (developer.android.com/jetpack/androidx/versions),
# once per Compose bump, and written into M3_COMMIT / FDN_COMMIT below and into the
# README's table. Never run in CI: it fetches from GitHub.
#
# Usage:
#   scripts/keliver-google-samples-update.sh [--from <dir>] [--work <dir>]
#     --from DIR  copy from an existing fetch instead of fetching: DIR/m3 and DIR/fdn
#                 are androidx checkouts at M3_COMMIT and FDN_COMMIT.
#     --work DIR  where to fetch (default: build/google-samples-fetch, git-ignored).
#
# After it: regenerate the manifest (keliver-compose-google-samples/README.md,
# "Updating"), because the samples' set and lines change with a Compose bump.
set -euo pipefail
cd "$(git rev-parse --show-toplevel)"

# material3 1.4.0 (required by CMP material3 1.9.0).
M3_COMMIT=5113b82a4ed6416d6344efa50e41db8cb65928ff
# foundation, animation and ui 1.12.1 (required by CMP 1.12.2).
FDN_COMMIT=5e0747401bf56b243e3b5141ae080dc9bc61d29c
REPO=https://github.com/androidx/androidx.git

# vendored module name | checkout | path under the androidx checkout
MODULES=(
  "material3|m3|compose/material3/material3/samples"
  "foundation|fdn|compose/foundation/foundation/samples"
  "foundation-layout|fdn|compose/foundation/foundation-layout/samples"
  "animation|fdn|compose/animation/animation/samples"
  "animation-core|fdn|compose/animation/animation-core/samples"
  "ui|fdn|compose/ui/ui/samples"
)

from=""
work="build/google-samples-fetch"
while [ $# -gt 0 ]; do
  case "$1" in
    --from) from="$2"; shift 2 ;;
    --work) work="$2"; shift 2 ;;
    -h|--help) sed -n '2,19p' "$0"; exit 0 ;;
    *) echo "unknown argument: $1" >&2; exit 2 ;;
  esac
done

# A sparse, shallow, blob-filtered fetch of one commit: only the sample paths are checked out.
fetch() {
  local dir="$1" commit="$2"
  shift 2
  rm -rf "$dir"
  mkdir -p "$dir"
  git -C "$dir" init -q
  git -C "$dir" remote add origin "$REPO"
  git -C "$dir" sparse-checkout set --no-cone "$@"
  git -C "$dir" fetch -q --depth 1 --filter=blob:none origin "$commit"
  git -C "$dir" checkout -q FETCH_HEAD
  local got
  got="$(git -C "$dir" rev-parse HEAD)"
  [ "$got" = "$commit" ] || { echo "fetched $got, expected $commit" >&2; exit 1; }
}

if [ -z "$from" ]; then
  m3_paths=()
  fdn_paths=()
  for m in "${MODULES[@]}"; do
    IFS='|' read -r _ checkout path <<<"$m"
    if [ "$checkout" = m3 ]; then m3_paths+=("/$path/src/main/java/"); else fdn_paths+=("/$path/src/main/java/"); fi
  done
  fetch "$work/m3" "$M3_COMMIT" ${m3_paths[@]+"${m3_paths[@]}"}
  fetch "$work/fdn" "$FDN_COMMIT" ${fdn_paths[@]+"${fdn_paths[@]}"}
  from="$work"
else
  # An existing fetch must be at the commits named here.
  for pair in "m3|$M3_COMMIT" "fdn|$FDN_COMMIT"; do
    IFS='|' read -r checkout commit <<<"$pair"
    got="$(git -C "$from/$checkout" rev-parse HEAD 2>/dev/null || echo unknown)"
    [ "$got" = "$commit" ] || { echo "$from/$checkout is at $got, expected $commit" >&2; exit 1; }
  done
fi

dest=keliver-compose-google-samples/vendored
for m in "${MODULES[@]}"; do
  IFS='|' read -r name checkout path <<<"$m"
  src="$from/$checkout/$path/src/main/java/"
  [ -d "$src" ] || { echo "missing $src" >&2; exit 1; }
  rm -rf "${dest:?}/$name"
  mkdir -p "$dest/$name"
  # The *.kt files only, unchanged, in their package directories (headers kept: Apache-2.0 4(c)).
  rsync -a --prune-empty-dirs --include='*/' --include='*.kt' --exclude='*' "$src" "$dest/$name/"
  printf '%-18s %4s files\n' "$name" "$(find "$dest/$name" -name '*.kt' | wc -l | tr -d ' ')"
done
du -sh "$dest"
