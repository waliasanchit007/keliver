#!/usr/bin/env bash
# Copyright (C) 2026 Keliver contributors. Licensed under the Apache License, Version 2.0.
#
# keliver-release-environment-check.sh with a stand-in `gh` that answers from a file (its --jq goes
# through the real jq): no network.
set -euo pipefail

CHECK="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)/keliver-release-environment-check.sh"
command -v jq > /dev/null || { echo "this self-test needs jq" >&2; exit 1; }
WORK="$(mktemp -d)"
trap 'rm -rf "$WORK"' EXIT

mkdir "$WORK/bin"
cat > "$WORK/bin/gh" <<'EOF'
#!/usr/bin/env bash
[ "$1 $2 $3" = "api repos/o/r/environments/maven-central --jq" ] || { echo "unexpected: $*" >&2; exit 9; }
[ -f "$ANSWER" ] || { echo "gh: Not Found (HTTP 404)" >&2; exit 1; }
exec jq -r "$4" "$ANSWER"
EOF
chmod +x "$WORK/bin/gh"
export PATH="$WORK/bin:$PATH" ANSWER="$WORK/answer"

failed=0
check() { # <what> <expected status> <text it must say>
  local out status=0
  out="$(bash "$CHECK" o/r maven-central 2>&1)" || status=$?
  if [ "$status" = "$2" ] && [[ "$out" == *"$3"* ]]; then echo "ok: $1"; else echo "FAIL: $1 (exit $status): $out"; failed=1; fi
}

check "no such environment" 1 "does not exist"
echo '{"name":"maven-central","protection_rules":[]}' > "$ANSWER"
check "made by GitHub, unprotected" 1 "no required reviewer"
echo '{"name":"maven-central","protection_rules":[{"id":1,"type":"wait_timer","wait_timer":30},{"id":2,"type":"branch_policy"}]}' > "$ANSWER"
check "a wait and a branch rule only" 1 "no required reviewer"
echo '{"name":"maven-central","protection_rules":[{"id":3,"type":"required_reviewers","reviewers":[]}]}' > "$ANSWER"
check "a reviewers rule that names nobody" 1 "no required reviewer"
echo '{"name":"maven-central","protection_rules":[{"id":2,"type":"branch_policy"},{"id":3,"type":"required_reviewers","reviewers":[{"type":"User","reviewer":{"login":"someone"}}]}]}' > "$ANSWER"
check "one required reviewer" 0 "1 required reviewer"
echo 'not json' > "$ANSWER"
check "an answer that is not JSON" 1 "cannot read it"

[ "$failed" = 0 ] || exit 1
echo "keliver-release-environment-check-selftest: ok"
