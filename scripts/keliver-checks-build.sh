#!/usr/bin/env bash
#
# reference/checks/build.sh, the phone session's check app (reference/checks/README.md):
#   scripts/keliver-checks-build.sh [android|ios|all]
set -euo pipefail
exec bash "$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd -P)/../reference/checks/build.sh" "$@"
