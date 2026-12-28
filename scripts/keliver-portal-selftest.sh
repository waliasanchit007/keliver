#!/usr/bin/env bash
# Copyright (C) 2026 Keliver contributors. Licensed under the Apache License, Version 2.0.
#
# keliver-portal-selftest.sh <scratch parent> [path/to/keliver-portal]
#
# What the launcher does with its run directory and with process ids, against a
# stand-in server in a made-up bundle. No Gradle, no Java (seconds). It only ever
# signals processes it started itself, and uses two free ports it picks.
# Not covered: a run directory owned by another user (it takes a second user).
set -u

PARENT="${1:?usage: keliver-portal-selftest.sh <scratch parent> [keliver-portal]}"
UNDER_TEST="${2:-$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)/keliver-portal}"
mkdir -p "$PARENT" || exit 1
WORK="$(mktemp -d "$PARENT/portal-selftest.XXXXXX")" || exit 1
WORK="$(cd "$WORK" && pwd -P)"

MINE=""      # processes this test started
LAUNCHER=""
cleanup() {
  [ -n "$LAUNCHER" ] && kill "$LAUNCHER" 2>/dev/null
  for p in $MINE; do kill "$p" 2>/dev/null; done
  wait 2>/dev/null
  rm -rf "$WORK"
}
trap cleanup EXIT
trap 'exit 1' INT TERM

fail=0
ok()  { echo "  ok    $1"; }
bad() { echo "  FAIL  $1"; fail=1; }

mkdir -p "$WORK/bundle/bin" "$WORK/bundle/relay/bin" "$WORK/bundle/editor" "$WORK/app" "$WORK/tmp"
cp "$UNDER_TEST" "$WORK/bundle/bin/keliver-portal"
chmod +x "$WORK/bundle/bin/keliver-portal"
echo '<html>editor</html>' > "$WORK/bundle/editor/index.html"
cat > "$WORK/bundle/relay/bin/portal-relay" <<'EOF'
#!/bin/bash
exec python3 -I -c '
import http.server, json
port = json.load(open("keliver.portal.json"))["port"]
class H(http.server.BaseHTTPRequestHandler):
    def do_GET(self):
        self.send_response(200); self.send_header("Content-Length", "0"); self.end_headers()
    def log_message(self, *a): pass
http.server.ThreadingHTTPServer(("127.0.0.1", port), H).serve_forever()
'
EOF
chmod +x "$WORK/bundle/relay/bin/portal-relay"
read -r PORT EDITOR_PORT <<< "$(python3 -I -c '
import socket
a, b = socket.socket(), socket.socket()
a.bind(("127.0.0.1", 0)); b.bind(("127.0.0.1", 0))
print(a.getsockname()[1], b.getsockname()[1])')"
printf '{"port": %s, "editorPort": %s}\n' "$PORT" "$EDITOR_PORT" > "$WORK/app/keliver.portal.json"

export TMPDIR="$WORK/tmp"
unset KELIVER_RELAY_BIND
KP="$WORK/bundle/bin/keliver-portal"
RUN_PARENT="$TMPDIR/keliver-portal"
RUN_DIR="$RUN_PARENT/$(printf '%s' "$WORK/app" | shasum | cut -c1-12)"
mode() { ls -ld "$1" | cut -c1-10; }
alive() { kill -0 "$1" 2>/dev/null; }
bystander() { sleep 300 & BY=$!; MINE="$MINE $BY"; }

start() {
  "$KP" --no-editor-build "$WORK/app" > "$WORK/start.log" 2>&1 &
  LAUNCHER=$!
  for _ in $(seq 1 100); do
    grep -q "portal is live" "$WORK/start.log" && return 0
    alive "$LAUNCHER" || break
    sleep 0.2
  done
  sed 's/^/        /' "$WORK/start.log"
  return 1
}

echo "--- a start and a stop"
if start; then ok "started"; else bad "did not start"; fi
[ "$(mode "$RUN_PARENT")" = drwx------ ] && [ "$(mode "$RUN_DIR")" = drwx------ ] \
  && ok "both run directories are owner-only" || bad "modes: $(mode "$RUN_PARENT") $(mode "$RUN_DIR")"
started="$(cat "$RUN_DIR/pids")"
[ "$(echo "$started" | wc -l | tr -d ' ')" = 2 ] && ok "two pids recorded, one per line" || bad "pids: $started"
"$KP" stop "$WORK/app" > "$WORK/stop.log" 2>&1
left=""; for p in $started; do alive "$p" && left="$left $p"; done
[ -z "$left" ] && grep -q "stopped (" "$WORK/stop.log" && ok "stop stopped what the start started" \
  || { bad "stop left:$left"; sed 's/^/        /' "$WORK/stop.log"; }
for _ in $(seq 1 50); do alive "$LAUNCHER" || break; sleep 0.2; done
alive "$LAUNCHER" && bad "the launcher is still waiting" || { ok "the launcher ended"; LAUNCHER=""; }

echo "--- a recorded number that is not the process we started"
bystander
for record in "none" "$BY Thu Jan  1 00:00:00 1970"; do
  echo "$BY" > "$RUN_DIR/pids"; rm -f "$RUN_DIR/started"
  [ "$record" = none ] || echo "$record" > "$RUN_DIR/started"
  "$KP" stop "$WORK/app" > "$WORK/stop.log" 2>&1
  alive "$BY" && grep -q "process $BY .*left alone" "$WORK/stop.log" && [ "$(cat "$RUN_DIR/pids")" = "$BY" ] \
    && ok "left alone, named and still recorded (start record: ${record#"$BY "})" \
    || { bad "stop signalled it or forgot it ($record)"; sed 's/^/        /' "$WORK/stop.log"; bystander; }
done

echo "--- an older launcher's records: no start record, a group-writable directory"
echo "$BY" > "$RUN_DIR/pids"; rm -f "$RUN_DIR/started"; chmod 775 "$RUN_PARENT" "$RUN_DIR"
"$KP" stop "$WORK/app" > "$WORK/stop.log" 2>&1
alive "$BY" && grep -q "process $BY .*left alone" "$WORK/stop.log" && [ "$(cat "$RUN_DIR/pids" 2>/dev/null)" = "$BY" ] \
  && ok "its list is kept and the pid named" || { bad "an older launcher's list was lost"; sed 's/^/        /' "$WORK/stop.log"; }
echo 999999999 > "$RUN_DIR/pids"
"$KP" stop "$WORK/app" > "$WORK/stop.log" 2>&1
[ ! -e "$RUN_DIR/pids" ] && ok "a list with no live process is removed" || bad "a dead list stayed"

echo "--- a run directory others could write is not believed"
echo "$BY" > "$RUN_DIR/pids"
if [ -r "/proc/$BY/stat" ]; then
  stat="$(cat "/proc/$BY/stat")"; set -- ${stat##*) }
  echo "$BY $(cat /proc/sys/kernel/random/boot_id) ${20}" > "$RUN_DIR/started"
else
  echo "$BY $(LC_ALL=C TZ=UTC0 ps -o lstart= -p "$BY")" > "$RUN_DIR/started"
fi
chmod 777 "$RUN_DIR"
"$KP" stop "$WORK/app" > "$WORK/stop.log" 2>&1
alive "$BY" && [ ! -e "$RUN_DIR/started" ] && [ "$(mode "$RUN_DIR")" = drwx------ ] \
  && ok "its start record was dropped and it is owner-only again" || { bad "an open run directory was believed"; sed 's/^/        /' "$WORK/stop.log"; }

echo "--- a symbolic link in place of a run directory"
for link in "$RUN_DIR" "$RUN_PARENT"; do
  rm -rf "$RUN_PARENT" "$WORK/elsewhere"
  mkdir -p "$WORK/elsewhere" "$RUN_PARENT"
  [ "$link" = "$RUN_PARENT" ] && rmdir "$RUN_PARENT"
  ln -s "$WORK/elsewhere" "$link"
  for cmd in start stop; do
    if [ "$cmd" = start ]; then "$KP" --no-editor-build "$WORK/app" > "$WORK/link.log" 2>&1; rc=$?
    else "$KP" stop "$WORK/app" > "$WORK/link.log" 2>&1; rc=$?; fi
    # stop through a linked parent with no run directory under it has nothing to open either way.
    [ "$rc" != 0 ] && grep -q "symbolic link" "$WORK/link.log" && [ -z "$(ls -A "$WORK/elsewhere")" ] \
      && ok "$cmd refuses ${link#"$TMPDIR/"} and writes nothing there" \
      || { bad "$cmd with a linked ${link#"$TMPDIR/"} (rc $rc)"; sed 's/^/        /' "$WORK/link.log"; }
  done
  rm -f "$link"
done

echo "--- stop with nothing started"
rm -rf "$RUN_PARENT"
"$KP" stop "$WORK/app" > "$WORK/stop.log" 2>&1 && [ ! -e "$RUN_PARENT" ] \
  && ok "nothing to stop, nothing created" || bad "stop created a run directory or failed"

[ "$fail" = 0 ] || { echo "keliver-portal-selftest: FAILED"; exit 1; }
echo "keliver-portal-selftest: ok"
