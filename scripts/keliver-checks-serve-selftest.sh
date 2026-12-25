#!/usr/bin/env bash
#
# reference/checks/serve.py against a made-up build folder: what the check app's Http screen asks for, the v1/v2 swap
# and the certificate the app does not trust. No build and no device; it needs port 8497 free.
#   scripts/keliver-checks-serve-selftest.sh
set -euo pipefail
REPO="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd -P)"
T="$(mktemp -d)"
SERVER=""
stop(){ [ -z "$SERVER" ] || { kill "$SERVER" 2>/dev/null || true; wait "$SERVER" 2>/dev/null || true; SERVER=""; }; }
trap 'stop; rm -rf "${T:?}"' EXIT
serve(){ python3 "$REPO/reference/checks/serve.py" "$T" "$@"; }
start(){
  # Not through serve(): $! has to be python itself, so that stop() ends it.
  python3 "$REPO/reference/checks/serve.py" "$T" "$@" > "$T/server.log" 2>&1 &
  SERVER=$!
  for _ in $(seq 50); do
    grep -q 'https://' "$T/server.log" && return 0
    kill -0 "$SERVER" 2>/dev/null || break
    sleep 0.2
  done
  cat "$T/server.log" >&2; echo "FAIL: the server did not start" >&2; exit 1
}
get(){ curl -sS --max-time 30 --cacert "$T/tls/ca.pem" "$@"; }
BASE=https://127.0.0.1:8497
check(){ [ "$2" = "$3" ] || { echo "FAIL: $1: got '$2', want '$3'" >&2; exit 1; }; echo "ok: $1"; }

if curl -sk --max-time 2 "$BASE/" > /dev/null 2>&1; then echo "something already listens on 8497" >&2; exit 1; fi
mkdir -p "$T/site/bundles"
echo one > "$T/index.v1.json"; echo two > "$T/index.v2.json"; cp "$T/index.v1.json" "$T/site/bundles/index.json"
bash "$REPO/reference/inventory/ci/w3/tls.sh" "$T/tls" > /dev/null
bash "$REPO/reference/inventory/ci/w3/tls.sh" "$T/tls-bad" > /dev/null

start
check "the bundle index" "$(get "$BASE/bundles/index.json")" one
serve v2 > /dev/null
check "v2, with the server running" "$(get "$BASE/bundles/index.json")" two
serve v1 > /dev/null
check "back to v1" "$(get "$BASE/bundles/index.json")" one
check "hello" "$(get "$BASE/api/hello")" hello
check "a slow answer, as long as asked" "$(get "$BASE/api/slow?seconds=1")" slow
if get --max-time 3 "$BASE/api/slow" > /dev/null 2>&1; then echo "FAIL: the slow answer did not wait by default" >&2; exit 1; fi
echo "ok: the slow answer waits by default"
check "a bad number of seconds" "$(get -o /dev/null -w '%{http_code}' "$BASE/api/slow?seconds=x")" 400
if serve > "$T/second.log" 2>&1; then echo "FAIL: a second server started" >&2; exit 1; fi
grep -q 'is another server still running' "$T/second.log" || { cat "$T/second.log" >&2; echo "FAIL: no message for a port in use" >&2; exit 1; }
echo "ok: a port in use is said"
for mib in 1 5 8 10; do
  get -D "$T/headers" -o "$T/body" "$BASE/api/get?mib=$mib"
  crc="$(grep -i '^x-crc32:' "$T/headers" | tr -d '\r' | cut -d' ' -f2)"
  # The server's own CRC of what came back, sent to it again.
  check "get and post $mib MiB" "$(get -H 'Content-Type: text/plain' --data-binary "@$T/body" "$BASE/api/post")" \
    "size=$((mib * 1048576)) crc32=$crc"
done
stop

start --bad-cert
if get "$BASE/api/hello" > /dev/null 2>&1; then echo "FAIL: the other authority's certificate was accepted" >&2; exit 1; fi
echo "ok: --bad-cert is refused"
stop
echo "serve selftest passed"
