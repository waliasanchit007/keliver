#!/usr/bin/env bash
# reset.sh's and own-session.py's own test, with stand-ins: a fake xcrun lists no
# simulators (none is touched), and the only processes reset.sh may stop are this
# test's, under a scratch "work dir". Safe on the self-hosted runner itself: it runs in
# a session of its own, as reset.sh does.
#   S1  own-session.py's command leads a session and a process group of its own, and
#       finds its pid in KELIVER_OWN_SESSION
#   S2  SIGTERM, SIGINT and SIGHUP are passed on, and the command decides: its own exit
#       status comes back
#   S3  a command ended by a signal gives 128 + its number (launchd starts the runner
#       again), a missing one 127
#   S4  the command starts with SIGPIPE and SIGXFSZ at their defaults (Python ignores both,
#       and a command inherits that)
#   R1  a relative, empty or root work dir is refused (exit 2)
#   R2  with no orphan, nothing is stopped and there is no wait
#   R3  an orphaned ios.sh under its lock wrapper, with a child and a grandchild
#       (the foreground build), and an orphaned self-test, are ended whole: every
#       process exits, both scripts' EXIT traps ran to their end, and the lock wrapper's
#       ran after ios.sh's (the lock is not released under a running trap). Twice: in
#       the caller's own process group, where nothing may be stopped, and in groups of
#       their own, where each process is
#   R4  a matching script under a sibling dir (<work>2/) is left alone
#   R5  a process that only names the script (tail -f <work>/.../ios.sh, as a
#       pager or editor would) is left alone: only bash running it is a harness
#   G1  a stand-in runner in a stand-in launchd's session, with an earlier job's orphans
#       in the runner's process group: the orphans end without ever having been stopped,
#       and the runner lives on and gets no signal
#   G2  the same orphans in a group of their own are stopped first (so G1's recorder
#       would have seen it)
# Usage: reset-test.sh [scratch dir]
set -uo pipefail
HERE="$(cd "$(dirname "$0")" && pwd)"
[ "${KELIVER_OWN_SESSION:-}" = "$$" ] || exec python3 "$HERE/own-session.py" bash "$0" "$@"
T="${1:-$(mktemp -d "${TMPDIR:-/tmp}/keliver-reset-test.XXXXXX")}"
mkdir -p "$T" && T="$(cd "$T" && pwd -P)"
fails=0
ok() { echo "PASS $*"; }
bad() { echo "FAIL $*"; fails=$((fails + 1)); }
alive() { # a pid that has exited (or is a zombie) is not alive
  local s; s="$(ps -o stat= -p "$1" 2>/dev/null | tr -d ' ')"
  [ -n "$s" ] && [ "${s#Z}" = "$s" ]
}
spawned=()
cleanup() { [ "${#spawned[@]}" -gt 0 ] && kill -KILL "${spawned[@]}" 2>/dev/null; return 0; }
trap cleanup EXIT
# Up to 20 s: a loaded shared machine can be slow to start a few trees.
wait_files() { # <file>...: until every one has content
  local f all
  for _ in $(seq 1 200); do
    all=1; for f in "$@"; do [ -s "$f" ] || all=0; done
    [ "$all" = 1 ] && return 0
    sleep 0.1
  done
  return 1
}

mkdir -p "$T/bin"
cat > "$T/bin/xcrun" <<'EOF'
#!/bin/sh
# Stand-in: no simulators, and nothing to delete.
[ "$1 $2" = "simctl list" ] && echo '{"devices": {}}'
exit 0
EOF
chmod +x "$T/bin/xcrun"
export PATH="$T/bin:$PATH"
PORT=59478 # nothing of this test listens: the port sweep only reports

# ── own-session.py ───────────────────────────────────────────────────────────
cat > "$T/identity.py" <<'EOF'
import os
pid = os.getpid()
print("leads" if (pid, pid, str(pid)) == (os.getsid(0), os.getpgrp(), os.environ.get("KELIVER_OWN_SESSION")) else "does not lead")
EOF
out="$(python3 "$HERE/own-session.py" python3 "$T/identity.py")"
if [ "$out" = leads ]; then ok "S1: the command leads a session and a process group of its own"; else bad "S1: the command '$out' its session"; fi

cat > "$T/decides.py" <<'EOF'
# Exits 40 + the number of the first signal it gets, once told so.
import signal, sys, time
def take(number, _frame): sys.exit(40 + number)
for number in (signal.SIGTERM, signal.SIGINT, signal.SIGHUP): signal.signal(number, take)
with open(sys.argv[1], "w") as f: f.write("ready")
time.sleep(60)
EOF
cat > "$T/background.py" <<'EOF'
# Runs a command with the default signals (a shell's background job ignores SIGINT).
import os, signal, sys
signal.signal(signal.SIGINT, signal.SIG_DFL)
os.execvp(sys.argv[1], sys.argv[1:])
EOF
for s in TERM:15 INT:2 HUP:1; do
  rm -f "$T/ready"
  python3 "$T/background.py" python3 "$HERE/own-session.py" python3 "$T/decides.py" "$T/ready" & p=$!
  spawned+=("$p")
  wait_files "$T/ready"
  kill "-${s%:*}" "$p"; wait "$p"; rc=$?
  if [ "$rc" = $((40 + ${s#*:})) ]; then ok "S2: SIG${s%:*} reached the command, and its own exit status came back"; else bad "S2: SIG${s%:*}: exit $rc"; fi
done
# shellcheck disable=SC2016 # the inner shell expands its own pid
python3 "$HERE/own-session.py" sh -c 'kill -HUP $$'; rc=$?
if [ "$rc" = 129 ]; then ok "S3: a command that SIGHUP ended gives 129"; else bad "S3: ended by SIGHUP: exit $rc"; fi
python3 "$HERE/own-session.py" "$T/no-such-command" 2>/dev/null; rc=$?
if [ "$rc" = 127 ]; then ok "S3: a missing command gives 127"; else bad "S3: a missing command: exit $rc"; fi
# 13 and 25 on macOS and Linux. A shell started with either ignored cannot reset it, and would exit 0.
for s in PIPE:13 XFSZ:25; do
  python3 "$HERE/own-session.py" sh -c "kill -${s%:*} \$\$; exit 0"; rc=$?
  if [ "$rc" = $((128 + ${s#*:})) ]; then ok "S4: SIG${s%:*} has its default effect on the command"; else bad "S4: SIG${s%:*} did not end the command: exit $rc"; fi
done

# ── Stand-ins for the harness ────────────────────────────────────────────────
# A stand-in harness script: records the start and the end of its EXIT trap, runs a child
# that runs a grandchild in the foreground, as ios.sh runs xcodebuild or gradle.
harness() { # <path>
  mkdir -p "$(dirname "$1")"
  cat > "$1" <<'EOF'
#!/usr/bin/env bash
trap 'sleep 1; echo "trap $0" >> "$EVENTS"' EXIT
sh -c 'echo $$ > "$0.child"; sleep 300; echo "the child outlived its kill" >> "$EVENTS"' "$0"
echo "$0 went on to its next command" >> "$EVENTS"
EOF
}
cat > "$T/lock-wrapper.sh" <<'EOF'
#!/usr/bin/env bash
# Stand-in for the machine's lock wrapper: runs its command, releases on exit.
name="$1"; shift
trap 'echo "released $name" >> "$EVENTS"' EXIT
"$@"
EOF
cat > "$T/apart.py" <<'EOF'
# Starts a command in a session of its own, prints its pid and leaves it (an orphan).
import subprocess, sys
print(subprocess.Popen(sys.argv[1:], start_new_session=True, stdin=subprocess.DEVNULL, stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL).pid)
EOF
export EVENTS="$T/events"
: > "$EVENTS"

# R1
for w in "" "." "relative/dir" "/"; do
  out="$(bash "$HERE/reset.sh" "$w" "$PORT" 2>&1)"; rc=$?
  if [ "$rc" = 2 ]; then ok "R1: work dir '$w' refused"; else bad "R1: work dir '$w' gave exit $rc: $out"; fi
done

# R2
W="$T/work"
mkdir -p "$W/_temp"
start=$SECONDS
out="$(bash "$HERE/reset.sh" "$W" "$PORT" 2>&1)"; rc=$?
if [ "$rc" = 0 ] && ! grep -q "stopping\|exited\|outlived" <<<"$out" && [ $((SECONDS - start)) -lt 5 ]; then
  ok "R2: no orphan, nothing stopped ($((SECONDS - start)) s)"
else
  bad "R2: exit $rc after $((SECONDS - start)) s: $out"
fi

# R3, then R4 and R5
start_tree() { # <same|apart> <command>...: sets started
  local where="$1"; shift
  if [ "$where" = same ]; then "$@" & started=$!; else started="$(python3 "$T/apart.py" "$@")"; fi
  spawned+=("$started")
}
r3() { # <same|apart> <what that is>
  local where="$1" r="R3 ($2)" ios_sh="$W/_temp/a-$1/reference/inventory/ci/ios.sh" self_sh="$W/_temp/b-$1/scripts/keliver-new-ios-host-selftest.sh"
  local wrapper selftest ios ios_child self_child ios_grand self_grand p out rc left
  harness "$ios_sh"; harness "$self_sh"
  start_tree "$where" bash "$T/lock-wrapper.sh" "ci:$where" bash "$ios_sh" "$W/_temp/ios"; wrapper="$started"
  start_tree "$where" bash "$self_sh" "$W/_temp/selftest"; selftest="$started"
  wait_files "$ios_sh.child" "$self_sh.child"
  ios="$(pgrep -P "$wrapper" | head -1)"
  ios_child="$(cat "$ios_sh.child" 2>/dev/null)"; self_child="$(cat "$self_sh.child" 2>/dev/null)"
  ios_grand="$(pgrep -P "${ios_child:-0}" | head -1)"; self_grand="$(pgrep -P "${self_child:-0}" | head -1)"
  for p in "$ios" "$ios_child" "$ios_grand" "$self_child" "$self_grand"; do [ -n "$p" ] && spawned+=("$p"); done
  if [ -z "$ios" ] || [ -z "$ios_grand" ] || [ -z "$self_grand" ]; then
    bad "$r: the stand-in trees did not start (wrapper $wrapper ios '$ios' grandchildren '$ios_grand' '$self_grand')"
    return
  fi
  out="$(bash "$HERE/reset.sh" "$W" "$PORT" 2>&1)"; rc=$?
  while IFS= read -r line; do echo "  | $line"; done <<<"$out"
  left=""
  for p in $wrapper $ios $ios_child $ios_grand $selftest $self_child $self_grand; do alive "$p" && left="$left $p"; done
  if [ "$rc" = 0 ] && [ -z "$left" ]; then ok "$r: both orphaned trees are gone (wrapper, scripts, children, grandchildren)"; else bad "$r: exit $rc; still running:$left"; fi
  if grep -q "outlived" <<<"$out"; then bad "$r: something had to be killed"; fi
  if grep -qxF "trap $ios_sh" "$EVENTS" && grep -qxF "trap $self_sh" "$EVENTS"; then
    ok "$r: the scripts' EXIT traps ran to their end"
  else
    bad "$r: the scripts' EXIT traps did not finish: $(tr '\n' ';' < "$EVENTS")"
  fi
  if grep -qxF "released ci:$where" "$EVENTS"; then ok "$r: the lock wrapper's EXIT trap ran (the lock is released)"; else bad "$r: the lock wrapper's EXIT trap did not run"; fi
  # The wrapper ends only after its script's trap has finished.
  if [ "$(grep -nxF "trap $ios_sh" "$EVENTS" | cut -d: -f1)" -lt "$(grep -nxF "released ci:$where" "$EVENTS" | cut -d: -f1)" ] 2>/dev/null; then
    ok "$r: the lock is released after ios.sh's EXIT trap"
  else
    bad "$r: the lock was released before ios.sh's EXIT trap: $(tr '\n' ';' < "$EVENTS")"
  fi
  if grep -q "outlived\|went on" "$EVENTS"; then bad "$r: a process carried on after its signal: $(tr '\n' ';' < "$EVENTS")"; fi
  if [ "$where" = same ]; then
    if grep -q "in the runner's own process group" <<<"$out"; then ok "$r: nothing in the caller's group was stopped"; else bad "$r: the caller's group was not recognised"; fi
  else
    if grep -q "in the runner's own process group" <<<"$out"; then bad "$r: taken for the runner's group"; fi
  fi
}
OTHER="$T/work2/_temp/c/reference/inventory/ci/ios.sh"; VIEWED="$W/_temp/d/reference/inventory/ci/ios.sh"
harness "$OTHER"; harness "$VIEWED"
bash "$OTHER" "$T/work2/_temp/ios" & other=$!
tail -f "$VIEWED" >/dev/null & viewer=$!
spawned+=("$other" "$viewer")
wait_files "$OTHER.child"
other_child="$(cat "$OTHER.child" 2>/dev/null)"; other_grand="$(pgrep -P "${other_child:-0}" | head -1)"
for p in "$other_child" "$other_grand"; do [ -n "$p" ] && spawned+=("$p"); done
r3 same "the caller's process group"
r3 apart "groups of their own"
if alive "$other" && [ -n "$other_grand" ] && alive "$other_child" && alive "$other_grand"; then ok "R4: the script under work2/ is left alone"; else bad "R4: the script under work2/ was stopped"; fi
if alive "$viewer"; then ok "R5: tail -f of a harness script under the work dir is left alone"; else bad "R5: tail -f of $VIEWED was stopped"; fi

# ── The group rule ───────────────────────────────────────────────────────────
# launchd.py leads a session, as launchd does, and starts the runner in a process group of its
# own in that session; the runner starts an earlier job's orphans, through a shell that ends.
# Every stand-in records each signal it gets. SIGCONT shows that a process had been stopped:
# reset.sh sends it to those only.
cat > "$T/recorder.py" <<'EOF'
import os, signal, sys, time
name, log = sys.argv[1], sys.argv[2]
ended = []
def take(number, _frame):
    with open(log, "a") as f: f.write(f"{name} {signal.Signals(number).name}\n")
    if number == signal.SIGTERM: ended.append(1)
for number in (signal.SIGHUP, signal.SIGCONT, signal.SIGTERM): signal.signal(number, take)
with open(log, "a") as f: f.write(f"{name} pid {os.getpid()}\n")
until = time.monotonic() + 120
while not ended and time.monotonic() < until: time.sleep(0.1)
time.sleep(0.3)  # a SIGCONT sent just after SIGTERM is recorded too
EOF
mkdir -p "$T/runner/bin"
cat > "$T/runner/bin/Runner.Listener" <<'EOF'
import os, signal, subprocess, sys
here, log, where = sys.argv[1:4]
orphans = ["bash", f"{here}/lock-wrapper.sh", f"ci:{where}", "bash", f"{here}/work/_temp/g-{where}/reference/inventory/ci/ios.sh", f"{here}/work/_temp/ios"]
if where == "apart": orphans = ["python3", f"{here}/apart.py"] + orphans
subprocess.run(["sh", "-c", '"$@" >/dev/null 2>&1 &', "sh"] + orphans, check=True)
os.execvp("python3", ["python3", f"{here}/recorder.py", f"runner {here}/runner/bin/Runner.Listener", log])
EOF
cat > "$T/launchd.py" <<'EOF'
import os, subprocess, sys
here, log, where = sys.argv[1:4]
runner = subprocess.Popen(["python3", f"{here}/runner/bin/Runner.Listener", here, log, where], preexec_fn=lambda: os.setpgid(0, 0))
sys.exit(runner.wait())
EOF
group_rule() { # <same|apart>: sets log
  local where="$1" script="$W/_temp/g-$1/reference/inventory/ci/ios.sh" p
  log="$T/signals-$where"; : > "$log"
  mkdir -p "$(dirname "$script")"
  # Two siblings and a foreground child, so that one can exit while another is stopped.
  {
    echo '#!/usr/bin/env bash'
    echo "trap 'echo \"trap $where\" >> \"$EVENTS\"' EXIT"
    echo "python3 '$T/recorder.py' orphan-1 '$log' &"
    echo "python3 '$T/recorder.py' orphan-2 '$log' &"
    echo "python3 '$T/recorder.py' orphan-3 '$log'"
  } > "$script"
  python3 "$T/apart.py" python3 "$T/launchd.py" "$T" "$log" "$where" > "$T/launchd-$where.pid"
  spawned+=("$(cat "$T/launchd-$where.pid")")
  for _ in $(seq 1 200); do [ "$(grep -c " pid " "$log")" = 4 ] && break; sleep 0.1; done
  while read -r p; do spawned+=("$p"); done < <(sed -n 's/.* pid //p' "$log")
  runner="$(sed -n 's/^runner.* pid //p' "$log")"
  out="$(bash "$HERE/reset.sh" "$W" "$PORT" 2>&1)"
  while IFS= read -r line; do echo "  | $line"; done <<<"$out"
  sleep 1
  left=""
  while read -r p; do alive "$p" && left="$left $p"; done < <(sed -n 's/^orphan.* pid //p' "$log")
}
group_rule same
if [ "$(grep -c " pid " "$log")" != 4 ]; then
  bad "G1: the stand-ins did not start: $(tr '\n' ';' < "$log")"
else
  if [ -z "$left" ] && grep -qx "trap same" "$EVENTS"; then ok "G1: the orphans in the runner's group are gone, their script's EXIT trap ran"; else bad "G1: still running:$left; $(tr '\n' ';' < "$EVENTS")"; fi
  if grep -q "^orphan.*SIGCONT" "$log"; then bad "G1: a process of the runner's group was stopped: $(tr '\n' ';' < "$log")"; else ok "G1: none of them was ever stopped"; fi
  if alive "$runner" && ! grep -q "^runner.*SIG" "$log"; then ok "G1: the runner lives on, and got no signal"; else bad "G1: the runner was hurt: $(grep "^runner" "$log" | tr '\n' ';')"; fi
fi
kill -KILL "$runner" 2>/dev/null
group_rule apart
if [ -z "$left" ] && [ "$(grep -c "^orphan.*SIGCONT" "$log")" = 3 ]; then ok "G2: in a group of their own the orphans are stopped first, and are gone"; else bad "G2: still running:$left; $(tr '\n' ';' < "$log")"; fi
if alive "$runner" && ! grep -q "^runner.*SIG" "$log"; then ok "G2: the runner lives on, and got no signal"; else bad "G2: the runner was hurt: $(grep "^runner" "$log" | tr '\n' ';')"; fi

echo
if [ "$fails" = 0 ]; then echo "reset-test: all passed"; else echo "reset-test: $fails failed"; fi
[ "$fails" = 0 ]
