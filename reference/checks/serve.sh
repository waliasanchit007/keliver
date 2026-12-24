#!/usr/bin/env bash
#
# Serves what build.sh made, on port 8497 (serve.py has the options):
#   reference/checks/serve.sh [--lan] [--bad-cert]
#   reference/checks/serve.sh v1|v2
set -euo pipefail
HERE="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd -P)"
exec python3 "$HERE/serve.py" "$HERE/build" "$@"
