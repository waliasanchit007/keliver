#!/usr/bin/env bash
#
# keliver-nf5-b5-kit-check — the device-free test of NF5 B5's A12 kit (docs/nf5-b5/run.sh and analyse.sh; the run sheet is
# docs/nf5-b5/README.md). No phone, no emulator, no build:
#
#   bash scripts/keliver-nf5-b5-kit-check.sh
#
# run.sh runs in a scratch directory against FAKE `am`, `dumpsys`, `input` and `sleep` commands, and a fake app that answers
# `am start` with the result lines the real bench would write (docs/nf5-b5/README.md, "What the lines are"), so that EVERY
# command of the kit runs, in order, with the arguments the phone will see:
#   - the stages and their launches (quick 12, retain 4, prep 8, fetch 12, browse 2, frame 4: 42 in all), the experiments `x` of
#     every arm, `core` and `noripple` where they belong, the extras of the prep stage, `mainlog` on the frame stage only;
#   - only `dev.keliver.sample` is named (every `am` call), and nothing else is called (`settings`, `svc`, `cmd`, `pm`, `getprop`
#     and `wm` are fakes that fail the test when called); no script of the kit reads or prints a serial;
#   - the gates: a battery under 30% and not charging stops the run before a launch (exit 3, done.txt says so), a charger or 30%
#     lets it run; a hot phone waits (30 s steps, stubbed) and runs when it cools, and stops (exit 4) when it does not;
#   - a run never mixes with an earlier one (out/ moved aside, never deleted); `--continue` adds stages to the same out/ and moves
#     an existing stage file aside; `nodefn` needs LABEL and writes nodefn-<LABEL>.txt;
#   - analyse.sh on the whole fake session prints each gate's number, its limit and MET, MISSED or NOT MEASURED with the number of
#     opens, as written below; boundaries (exactly at the limit is MET, a hair over is MISSED), a gate with no results is NOT
#     MEASURED and never a pass, an error line is FAILED, results of different days are reported, the node functions' comparison
#     needs two labelled builds.
# Exits non-zero on any difference. Inputs and outputs are in build/keliver-nf5-b5-kit-check/.
set -euo pipefail
NAME=keliver-nf5-b5-kit-check
ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd -P)"
KIT="$ROOT/docs/nf5-b5"
WORK="$ROOT/build/$NAME"
rm -rf "$WORK"
mkdir -p "$WORK"
fails=0

fail() { echo "FAIL $1" >&2; fails=$((fails + 1)); }
expect() { # expect <name> <file> <text>...
  local name="$1" f="$2" t
  shift 2
  for t in "$@"; do grep -qF -- "$t" "$f" || fail "$name: missing: $t"; done
}
absent() { if grep -qF -- "$3" "$2"; then fail "$1: unexpected: $3"; fi; }
count() { grep -cF -- "$2" "$1" || true; }
expect_count() { # expect_count <name> <file> <text> <n>
  local got
  got="$(count "$2" "$3")"
  [ "$got" = "$4" ] || fail "$1: '$3' appears $got times, expected $4"
}

# ---------------------------------------------------------------------------------------------------------------------
# The fake phone: commands on PATH, a results file, a call log.
fakes() { # fakes <dir>
  local bin="$1/bin"
  mkdir -p "$bin"
  # Commands that must never be called: settings, svc, cmd, pm, getprop, wm, adb.
  local c
  for c in settings svc cmd pm getprop wm adb; do
    printf '#!/bin/sh\necho "FORBIDDEN %s $*" >> "$CALLS"\nexit 1\n' "$c" > "$bin/$c"
    chmod +x "$bin/$c"
  done
  printf '#!/bin/sh\necho "sleep $*" >> "$CALLS"\nexit 0\n' > "$bin/sleep"
  printf '#!/bin/sh\necho "input $*" >> "$CALLS"\nexit 0\n' > "$bin/input"
  chmod +x "$bin/sleep" "$bin/input"
  # dumpsys battery: LEVEL, AC, USB and TEMP come from files in $FAKE (so a test can change them between calls).
  cat > "$bin/dumpsys" <<'EOF'
#!/bin/sh
case "$1" in
  battery)
    echo "Current Battery Service state:"
    echo "  AC powered: $(cat "$FAKE/ac" 2>/dev/null || echo false)"
    echo "  USB powered: $(cat "$FAKE/usb" 2>/dev/null || echo true)"
    echo "  level: $(cat "$FAKE/level" 2>/dev/null || echo 80)"
    # A temperature file with several lines is read one line per call (the last one repeats).
    n=$(cat "$FAKE/temp.n" 2>/dev/null || echo 0)
    t=$(sed -n "$((n + 1))p" "$FAKE/temp" 2>/dev/null)
    [ -n "$t" ] || t=$(tail -n 1 "$FAKE/temp" 2>/dev/null || echo 250)
    echo $((n + 1)) > "$FAKE/temp.n"
    echo "  temperature: $t"
    ;;
  thermalservice)
    echo "Thermal Status: 0"
    ;;
esac
EOF
  chmod +x "$bin/dumpsys"
  # am: force-stop and start. `start` writes the lines the real bench writes into $F (see "What the lines are").
  cat > "$bin/am" <<'EOF'
#!/bin/bash
echo "am $*" >> "$CALLS"
[ "$1" = force-stop ] && exit 0
[ "$1" = start ] || exit 0
args=("$@")
x= bench= form= n=20 delay=
for ((i = 0; i < ${#args[@]}; i++)); do
  case "${args[$i]}" in
    --es) case "${args[$((i + 1))]}" in x) x="${args[$((i + 2))]}" ;; bench) bench="${args[$((i + 2))]}" ;; form) form="${args[$((i + 2))]}" ;; esac ;;
    --ei) case "${args[$((i + 1))]}" in n) n="${args[$((i + 2))]}" ;; prepdelay) delay="${args[$((i + 2))]}" ;; esac ;;
  esac
done
now=1796432885998
line() { echo "$now $1" >> "$F"; now=$((now + 7)); }
state='"state":"battery=100% plugged=1 temperature=23.2C"'
if [ "$bench" = b1 ]; then
  # nodefn: the kit's full case. The build's label decides the time (the installed APK's).
  ms=$(cat "$FAKE/nodefn.ms" 2>/dev/null || echo 292.4)
  line "{\"form\":\"guest\",\"bench\":\"b1\",\"x\":\"$x\",$state}"
  line "{\"b1\":\"case\",\"case\":\"full\",\"warmup\":3,\"iterations\":20,\"unpausedMs\":$ms,\"unpausedP90Ms\":$ms,\"form\":\"guest\",\"x\":\"$x\"}"
  line "{\"b1\":\"end\",\"form\":\"guest\",\"x\":\"$x\"}"
  exit 0
fi
# The arm and the size, from x.
size=s; case ",$x," in *,heavy,*) size=h ;; esac
arm=
case ",$x," in
  *,nat,*) arm=nat; case ",$x," in *,detailfetch,*) arm=natf ;; esac ;;
  *,core,*)
    case ",$x," in
      *,retainhost,*) arm=ret ;;
      *,prepkind,*)
        arm=prep
        case ",$x," in *,reveal,*) arm=rev ;; esac
        case ",$x," in *,detailfetch,*) arm=${arm}f ;; esac
        ;;
    esac
    ;;
esac
# open/back values (ms): drawn, first draw, back, the largest preparation call, calls per open.
case "$arm-$size" in
  nat-s) od=60; of=40; bk=20; pm=; pc= ;;      nat-h) od=100; of=60; bk=25; pm=; pc= ;;
  ret-s) od=140; of=138; bk=30; pm=; pc= ;;    ret-h) od=260; of=258; bk=40; pm=; pc= ;;
  prep-s) od=130; of=128; bk=28; pm=60; pc=2 ;; prep-h) od=250; of=248; bk=38; pm=130; pc=2 ;;
  rev-s) od=140; of=50; bk=25; pm=62; pc=2 ;;  rev-h) od=240; of=70; bk=35; pm=131; pc=2 ;;
  natf-s) od=200; of=40; bk=20; pm=; pc= ;;    natf-h) od=240; of=60; bk=25; pm=; pc= ;;
  prepf-s) od=250; of=128; bk=28; pm=61; pc=2 ;; prepf-h) od=330; of=248; bk=38; pm=129; pc=2 ;;
  revf-s) od=280; of=52; bk=25; pm=62; pc=2 ;;  revf-h) od=380; of=72; bk=35; pm=130; pc=2 ;;
  *) od=1; of=1; bk=1; pm=; pc= ;;
esac
line "{\"form\":\"$form\",\"bench\":\"$bench\",\"x\":\"$x\",$state}"
parked=0
for ((i = 1; i <= n; i++)); do
  j=$((i % 3 * 2))
  extra=
  # With mainlog the host adds the window of the main thread to the result (n_main*, microseconds).
  case "$x" in *mainlog*) extra=",\"n_mainMsgs\":3,\"n_mainBusyUs\":9100,\"n_mainMaxUs\":6000,\"n_mainFrameUs\":9000" ;; esac
  [ -n "$pm" ] && extra="$extra,\"n_prepCalls\":$pc,\"n_prepMaxMs\":$((pm + j)),\"n_prepSumMs\":$((pm + j + 10)),\"n_prepOver100\":0,\"n_parked\":$parked,\"n_disposed\":0,\"n_leaked\":0,\"n_dropped\":0"
  case "$bench" in
    nav|browse)
      line "{\"form\":\"$form\",\"bench\":\"open\",\"i\":$i,\"seq\":$((100000 + 2 * i - 1)),\"x\":\"$x\",\"click\":3,\"inTree\":$((od + j - 4)),\"drawn\":$((od + j)),\"firstDraw\":$((of + j))$extra}"
      if [ "$bench" = nav ]; then line "{\"form\":\"$form\",\"bench\":\"back\",\"i\":$i,\"seq\":$((100000 + 2 * i)),\"x\":\"$x\",\"drawn\":$((bk + j)),\"firstDraw\":$((bk + j - 1))}"; else
        parked=$((parked + 1))
        [ "$size" = h ] && [ $i -le 2 ] && parked=$((parked - 1))
        line "{\"form\":\"$form\",\"bench\":\"back\",\"i\":$i,\"seq\":$((100000 + 2 * i)),\"x\":\"$x\",\"drawn\":$((bk + j)),\"firstDraw\":$((bk + j - 1))}"
      fi
      case "$x" in *mainlog*) line "{\"form\":\"$form\",\"bench\":\"mainlog\",\"step\":\"open\",\"i\":$i,\"maxName\":\"Choreographer\$FrameDisplayEventReceiver\",\"frameName\":\"Choreographer\",\"top\":\"Choreographer:9.1;Zipline:2.0\"}"
        ;; esac
      ;;
    navprep)
      # The open-prep step: lands in a preparation only with prepdelay 0.
      landed=,\"n_landedInPrep\":1; [ "$delay" = 0 ] || landed=
      line "{\"form\":\"$form\",\"bench\":\"reload\",\"i\":$i,\"drawn\":90,\"x\":\"$x\"}"
      line "{\"form\":\"$form\",\"bench\":\"open-prep\",\"i\":$i,\"seq\":$((100000 + 2 * i - 1)),\"x\":\"$x\",\"drawn\":$((od - 20 + j)),\"firstDraw\":$((of + j))$extra$landed}"
      line "{\"form\":\"$form\",\"bench\":\"back\",\"i\":$i,\"x\":\"$x\",\"drawn\":$((bk + j))}"
      ;;
  esac
done
if [ "$bench" = browse ]; then
  # The trailing open carries the cumulative counters including the last pop.
  line "{\"form\":\"$form\",\"bench\":\"open\",\"i\":$((n + 1)),\"x\":\"$x\",\"drawn\":$od,\"firstDraw\":$of,\"n_prepCalls\":0,\"n_prepMaxMs\":0,\"n_parked\":$parked,\"n_disposed\":$((n - parked)),\"n_leaked\":0,\"n_dropped\":2}"
fi
line "{\"form\":\"$form\",\"done\":true}"
EOF
  chmod +x "$bin/am"
}

# session <dir> <args to run.sh...>: a fresh fake phone in <dir>, run.sh run there; env D, F, CALLS, FAKE. Never fails the script.
newphone() { # newphone <dir>
  rm -rf "$1"
  mkdir -p "$1/d" "$1/fake"
  fakes "$1"
  cp "$KIT/run.sh" "$KIT/analyse.sh" "$1/d/"
  : > "$1/calls.txt"
  : > "$1/results.txt"
  echo 80 > "$1/fake/level"
  echo 250 > "$1/fake/temp"
  echo true > "$1/fake/usb"
  echo false > "$1/fake/ac"
}
runkit() { # runkit <dir> [VAR=val ...] -- <args>
  local dir="$1"
  shift
  local envs=()
  while [ "$#" -gt 0 ] && [ "$1" != -- ]; do envs+=("$1"); shift; done
  shift
  local rc=0
  ( cd "$dir" && env -i PATH="$dir/bin:/usr/bin:/bin" D="$dir/d" F="$dir/results.txt" CALLS="$dir/calls.txt" FAKE="$dir/fake" \
      LAUNCH_TIMEOUT=20 "${envs[@]+"${envs[@]}"}" sh "$dir/d/run.sh" "$@" > "$dir/stdout.txt" 2>&1 ) || rc=$?
  echo "$rc" > "$dir/rc.txt"
  return 0
}

# --- 1. every stage, every launch ------------------------------------------------------------------------------------------
# One fake phone per stage, run at the same time (a launch is dozens of short processes: one phone after the other is slow), then
# the stage files are put together in one out/ and read as one session. The default list is the six stages in this order:
grep -qxF 'STAGES="quick retain prep fetch browse frame"' "$KIT/run.sh" || fail "run.sh's default stage list is not quick retain prep fetch browse frame"
for s in quick retain prep fetch browse frame; do grep -qE "^    $s\)" "$KIT/run.sh" || fail "run.sh has no case for stage $s"; done
P="$WORK/default"
newphone "$P"
mkdir -p "$P/d/out"
for s in quick retain prep fetch browse frame; do
  newphone "$WORK/st-$s"
  ( runkit "$WORK/st-$s" -- "$s" ) &
done
wait
: > "$P/d/out/run.log"
for s in quick retain prep fetch browse frame; do
  [ "$(cat "$WORK/st-$s/rc.txt")" = 0 ] || fail "stage $s: run.sh exited $(cat "$WORK/st-$s/rc.txt"): $(tail -3 "$WORK/st-$s/stdout.txt")"
  expect "stage $s" "$WORK/st-$s/d/done.txt" done
  cat "$WORK/st-$s/calls.txt" >> "$P/calls.txt"
  cp "$WORK/st-$s/d/out/$s.txt" "$P/d/out/"
  cat "$WORK/st-$s/d/out/run.log" >> "$P/d/out/run.log"
done
echo done > "$P/d/done.txt"
OUT="$P/d/out"
sh "$KIT/analyse.sh" "$OUT" > "$OUT/analysis.txt"
expect_count "launches" "$P/calls.txt" "am start" 42
for s in quick retain prep fetch browse frame; do [ -s "$OUT/$s.txt" ] || fail "stage $s wrote no file"; done
expect_count "quick starts" "$OUT/quick.txt" '"b5":"start"' 12
expect_count "retain starts" "$OUT/retain.txt" '"b5":"start"' 4
expect_count "prep starts" "$OUT/prep.txt" '"b5":"start"' 8
expect_count "fetch starts" "$OUT/fetch.txt" '"b5":"start"' 12
expect_count "browse starts" "$OUT/browse.txt" '"b5":"start"' 2
expect_count "frame starts" "$OUT/frame.txt" '"b5":"start"' 4
# The arms' experiments, exactly (the start lines name the arm; the am lines carry x).
expect "experiments" "$P/calls.txt" \
  "--es x nat,noripple --es bench nav" \
  "--es x nat,noripple,heavy --es bench nav" \
  "--es x core,prepkind,noripple --es bench nav" \
  "--es x core,prepkind,reveal,noripple,heavy --es bench nav" \
  "--es x core,retainhost,noripple --es bench nav" \
  "--es x nat,detailfetch,noripple --es bench nav" \
  "--es x core,prepkind,detailfetch,noripple,heavy --es bench nav" \
  "--es x core,prepkind,reveal,detailfetch,noripple --es bench nav" \
  "--es x core,prepkind,reveal,noripple --es bench navprep" \
  "--ei prepdelay 0" "--ei prepdelay 40" \
  "--es x core,prepkind,reveal,noripple --es bench browse --ei n 24" \
  "--es x core,prepkind,reveal,noripple,mainlog --es bench nav" \
  "--es x core,retainhost,noripple,mainlog,heavy --es bench nav"
# `core` only on the guest arms; the native arms are forms `native`.
if grep -E -- "--es form native .*--es x core" "$P/calls.txt" > /dev/null; then fail "a native launch carries core"; fi
if grep -E -- "--es form guest .*--es x nat," "$P/calls.txt" > /dev/null; then fail "a guest launch carries nat"; fi
# mainlog only on the frame stage.
expect_count "mainlog launches" "$P/calls.txt" "mainlog" 4
# Only dev.keliver.sample is named; nothing else is called.
if grep -E '^am ' "$P/calls.txt" | grep -v -E '^am (force-stop dev\.keliver\.sample$|start -n dev\.keliver\.sample/dev\.keliver\.sample\.host\.threeway\.ThreewayActivity )' > /dev/null; then
  fail "an am call names something other than dev.keliver.sample"
fi
absent "forbidden commands" "$P/calls.txt" FORBIDDEN
# The first launch order: quick starts with the native simple arm.
head -1 "$OUT/quick.txt" | grep -qF '"arm":"nat","size":"s"' || fail "quick does not start with nat simple"
# The analysis was written, and it carries a line per gate.
[ -s "$OUT/analysis.txt" ] || fail "no analysis.txt"
A="$OUT/analysis.txt"
absent "analysis" "$A" "FAILED"
absent "analysis" "$A" "TIMEOUT"
# B-1 / B-2: the data drawn of rev (140 and 240, p50 with the 0/2/4 ms jitter: 142 and 242) against 100 and 150.
expect "B-1 B-2" "$A" \
  "B-1    simple open, tap to data drawn (rev, the real tap)" \
  "B-2    heavy open, tap to data drawn (rev, the real tap)"
grep -E '^B-1 .*142\.0 +limit 100 +MISSED +\(34 opens\)' "$A" > /dev/null || fail "B-1 line: $(grep '^B-1 ' "$A" | head -1)"
grep -E '^B-2 .*242\.0 +limit 150 +MISSED +\(34 opens\)' "$A" > /dev/null || fail "B-2 line: $(grep '^B-2 ' "$A" | head -1)"
# B-1r / B-2r: the first draw over native's (rev 52 - nat 42 = 10; heavy 72 - 62 = 10) is within one frame.
grep -E '^B-1r .*first draw over native.*10\.0 +limit 16\.7 +MET +\(34 opens\)' "$A" > /dev/null || fail "B-1r first draw: $(grep '^B-1r' "$A" | head -2)"
grep -E '^B-2r .*first draw over native.*10\.0 +limit 16\.7 +MET +\(34 opens\)' "$A" > /dev/null || fail "B-2r first draw"
# B-1f: revf minus natf: first 54 - 42 = 12 (MET), data 282 - 202 = 80 (MET, under 100).
grep -E '^B-1f .*simple: first draw.*12\.0 +limit 16\.7 +MET' "$A" > /dev/null || fail "B-1f first draw: $(grep '^B-1f' "$A" | head -2)"
grep -E '^B-1f .*simple: data drawn.*80\.0 +limit 100 +MET' "$A" > /dev/null || fail "B-1f data: $(grep '^B-1f' "$A" | head -4)"
# B-3: prepdelay 0 landed (open-prep 120+2=122 minus the plain open 142 = -20, MET); prepdelay 40 never met a preparation.
grep -E '^B-3 .*simple: open-prep \(tap 0 ms after the page\) minus a plain open, landed in 34 of 34 +-20\.0 +limit 0 +MET' "$A" > /dev/null || fail "B-3 delay 0: $(grep '^B-3' "$A" | head -2)"
grep -E '^B-3 .*simple: open-prep \(tap 40 ms.*NOT MEASURED the tap never met a preparation' "$A" > /dev/null || fail "B-3 delay 40: $(grep '^B-3' "$A" | head -4)"
# B-4: rev back (25 + 2 = 27) minus retain back (30 + 2 = 32) = -5, MET.
grep -E '^B-4 .*simple: back, rev minus retainhost.* -5\.0 +limit 0 +MET' "$A" > /dev/null || fail "B-4: $(grep '^B-4' "$A" | head -4)"
# B-9: simple 24 of 24 parked (MET), heavy 22 of 24 = 91.7% (MISSED).
grep -E '^B-9 .*simple.* 100\.0% +limit 95% +MET +\(24 pops; parked 24, disposed 0' "$A" > /dev/null || fail "B-9 simple: $(grep '^B-9' "$A" | head -2)"
grep -E '^B-9 .*heavy.* 91\.7% +limit 95% +MISSED' "$A" > /dev/null || fail "B-9 heavy: $(grep '^B-9' "$A" | head -2)"
# B-10 is never a pass; its proxy is printed.
grep -E '^B-10 .*NOT MEASURED \(the shell was drawn before the data on 22 of 22 opens: a proxy' "$A" > /dev/null || fail "B-10: $(grep '^B-10' "$A" | head -2)"
# B-5, B-7, B-8: not measurable here.
expect "not measurable" "$A" "B-5 " "B-7 " "B-8 " "NOT MEASURED"
for g in B-5 B-7 B-8; do grep -E "^$g .*NOT MEASURED" "$A" > /dev/null || fail "$g is not NOT MEASURED"; done
# The 100 ms: simple's largest call is 62 + 4 = 66 (MET), heavy's 131 + 4 = 135 (MISSED).
grep -E '^100ms .*simple.*largest preparation call.* 66\.0 +limit 100 +MET' "$A" > /dev/null || fail "100ms simple: $(grep '^100ms' "$A" | head -2)"
grep -E '^100ms .*heavy.*largest preparation call.* 135\.0 +limit 100 +MISSED' "$A" > /dev/null || fail "100ms heavy: $(grep '^100ms' "$A" | head -2)"
# The main thread's frame.
grep -E '^FRAME +rev +s: .*busy p50 9\.1 ms .*longest message p50 6\.0 ms.*Choreographer' "$A" > /dev/null || fail "FRAME line: $(grep '^FRAME' "$A" | head -2)"
# Without a nodefn pair: NOT MEASURED, with the commands.
expect "nodefn absent" "$A" "NODEFN NOT MEASURED: 0 build(s)" 'LABEL=main run.sh --continue nodefn'

# --- 2. nodefn: two labelled builds --------------------------------------------------------------------------------------
echo 292.4 > "$P/fake/nodefn.ms"
runkit "$P" LABEL=main -- --continue nodefn
[ "$(cat "$P/rc.txt")" = 0 ] || fail "nodefn main exited $(cat "$P/rc.txt")"
expect "one build is not a comparison" "$OUT/analysis.txt" "NODEFN NOT MEASURED: 1 build(s)"
echo 269.0 > "$P/fake/nodefn.ms"
runkit "$P" LABEL=direct-stubs -- --continue nodefn
[ -s "$OUT/nodefn-main.txt" ] && [ -s "$OUT/nodefn-direct-stubs.txt" ] || fail "nodefn files missing"
expect "continue keeps quick" "$OUT/quick.txt" '"b5":"start"'
expect_count "continue kept the default session's launches" "$OUT/quick.txt" '"b5":"start"' 12
expect "nodefn analysis" "$OUT/analysis.txt" "NODEFN main: median 292.4 ms (2 launches); direct-stubs: median 269.0 ms (2 launches); ratio 0.920 (-8.0%"
# No LABEL: refused, and says so.
runkit "$P" -- --continue nodefn
expect "nodefn needs a label" "$OUT/run.log" "nodefn needs LABEL"

# --- 3. a run never mixes with an earlier one; --continue moves a stage's file aside ---------------------------------------
P2="$WORK/aside"
newphone "$P2"
runkit "$P2" -- browse
touch -t 202612210900 "$P2/d/out/browse.txt" "$P2/d/out/run.log" "$P2/d/out/analysis.txt"
runkit "$P2" -- retain
[ -d "$P2/d/out-2026-12-21" ] || fail "the earlier out/ was not moved to out-2026-12-21 (got: $(ls "$P2/d"))"
[ -s "$P2/d/out-2026-12-21/browse.txt" ] || fail "the moved out/ lost its browse.txt"
[ ! -e "$P2/d/out/browse.txt" ] || fail "the new out/ still has the old browse.txt"
touch -t 202612210900 "$P2/d/out/retain.txt" "$P2/d/out/run.log" "$P2/d/out/analysis.txt"
runkit "$P2" -- browse
[ -d "$P2/d/out-2026-12-21-2" ] || fail "a second move the same day has no suffix (got: $(ls "$P2/d"))"
# --continue: the same session's out/, a stage that exists is moved aside.
runkit "$P2" -- --continue browse
ls "$P2/d/out" | grep -q '^browse.txt.before-' || fail "--continue did not move browse.txt aside: $(ls "$P2/d/out")"
expect "--continue says what it continues" "$P2/stdout.txt" "continuing the out/ whose first START is"

# --- 4. the gates: battery and temperature -----------------------------------------------------------------------------------
P3="$WORK/battery"
newphone "$P3"
echo 25 > "$P3/fake/level"; echo false > "$P3/fake/usb"; echo false > "$P3/fake/ac"
runkit "$P3" -- browse
[ "$(cat "$P3/rc.txt")" = 3 ] || fail "battery 25% not charging: exit $(cat "$P3/rc.txt"), expected 3"
expect "battery stop" "$P3/d/done.txt" "stopped: battery below 30% and not charging, before browse rev-s 1"
absent "battery stop launched nothing" "$P3/calls.txt" "am start"
echo true > "$P3/fake/usb"
runkit "$P3" -- browse
[ "$(cat "$P3/rc.txt")" = 0 ] || fail "battery 25% on a charger: exit $(cat "$P3/rc.txt")"
echo 30 > "$P3/fake/level"; echo false > "$P3/fake/usb"
runkit "$P3" -- browse
[ "$(cat "$P3/rc.txt")" = 0 ] || fail "battery exactly 30% not charging: exit $(cat "$P3/rc.txt"), the gate is 'under 30%'"
# Temperature: hot for two reads, then cool: waits, then runs.
P4="$WORK/temp"
newphone "$P4"
printf '420\n420\n250\n' > "$P4/fake/temp"
runkit "$P4" -- browse
[ "$(cat "$P4/rc.txt")" = 0 ] || fail "a phone that cools down: exit $(cat "$P4/rc.txt")"
expect "cooling waited" "$P4/d/out/run.log" "COOL "
expect "cooling used sleep 30" "$P4/calls.txt" "sleep 30"
# Always hot: stops with exit 4 before any launch, after COOL_WAITS steps.
P5="$WORK/hot"
newphone "$P5"
echo 450 > "$P5/fake/temp"
runkit "$P5" COOL_WAITS=2 -- browse
[ "$(cat "$P5/rc.txt")" = 4 ] || fail "a phone that stays hot: exit $(cat "$P5/rc.txt"), expected 4"
expect "hot stop" "$P5/d/done.txt" "stopped: temperature still at or over 400 tenths"
absent "hot stop launched nothing" "$P5/calls.txt" "am start"
expect_count "hot: 3 cooling steps (2 waits and the stop)" "$P5/d/out/run.log" "COOL " 3

# --- 5. the kit never reads or prints a serial, and changes no setting ---------------------------------------------------------
for f in run.sh analyse.sh; do
  if grep -n -i -E 'serialno|ro\.serial|adb devices|ANDROID_SERIAL|getprop|settings put|settings get|svc |wm size|cmd package' "$KIT/$f" > /dev/null; then
    fail "$f reads a serial or changes a setting: $(grep -n -i -E 'serialno|ro\.serial|adb devices|ANDROID_SERIAL|getprop|settings put|settings get|svc |wm size|cmd package' "$KIT/$f" | head -2)"
  fi
done
# The kit's text names only the one package.
if grep -n -E '^[^#]*\bam (start|force-stop|broadcast|instrument)' "$KIT/run.sh" | grep -v 'PKG' | grep -v 'ACT' > /dev/null; then
  fail "an am call in run.sh names no variable: $(grep -n -E '^[^#]*\bam (start|force-stop|broadcast|instrument)' "$KIT/run.sh" | grep -v 'PKG' | grep -v 'ACT')"
fi

# --- 6. analyse.sh on hand-written inputs: boundaries, missing arms, errors, days -----------------------------------------------
mkstart() { printf '{"b5":"start","stage":"%s","arm":"%s","size":"%s","bench":"%s","launch":1,"extras":"%s","date":"%s","time":"09:00:00"}\n' "$1" "$2" "$3" "$4" "$5" "$6" >> "$7"; }
mkopen() { # mkopen <file> <i> <drawn> <first>
  printf '1796432885998 {"form":"guest","bench":"open","i":%s,"seq":%s,"x":"core","drawn":%s,"firstDraw":%s}\n' "$2" "$((100000 + $2))" "$3" "$4" >> "$1"
}
analyse() { sh "$KIT/analyse.sh" "$1" > "$1/analysis.txt" 2>&1 || fail "analyse.sh exited non-zero on $1"; }
B="$WORK/boundary"
mkdir -p "$B"
mkstart quick rev s nav "" 2026-12-22 "$B/quick.txt"
for i in 4 5 6 7 8; do mkopen "$B/quick.txt" "$i" 100 40; done
# warm-up opens are dropped: i = 1..3 with a huge value must not count.
for i in 1 2 3; do mkopen "$B/quick.txt" "$i" 900 40; done
analyse "$B"
grep -E '^B-1 .*100\.0 +limit 100 +MET +\(5 opens\)' "$B/analysis.txt" > /dev/null || fail "B-1 exactly at the limit is MET, warm-up dropped: $(grep '^B-1 ' "$B/analysis.txt")"
# no native arm: the first-draw gate is NOT MEASURED, not a pass.
grep -E '^B-1r .*first draw over native.*NOT MEASURED \(0 opens\)' "$B/analysis.txt" > /dev/null || fail "B-1r without native: $(grep '^B-1r' "$B/analysis.txt" | head -1)"
# every other gate with no results is NOT MEASURED.
for g in B-1f B-4; do grep -E "^$g .*NOT MEASURED" "$B/analysis.txt" > /dev/null || fail "$g without its arms is not NOT MEASURED"; done
absent "no arm, no MET" "$B/analysis.txt" "B-1f   simple: first draw over native,detailfetch's        -  limit 16.7  MET"
B2="$WORK/boundary2"
mkdir -p "$B2"
mkstart quick rev s nav "" 2026-12-22 "$B2/quick.txt"
for i in 4 5 6 7 8; do mkopen "$B2/quick.txt" "$i" 100.5 40; done
analyse "$B2"
grep -E '^B-1 .*100\.5 +limit 100 +MISSED' "$B2/analysis.txt" > /dev/null || fail "B-1 a hair over the limit is MISSED: $(grep '^B-1 ' "$B2/analysis.txt")"
# Env limits move the gate.
LIMIT_B1=101 sh "$KIT/analyse.sh" "$B2" > "$B2/a2.txt"
grep -E '^B-1 .*100\.5 +limit 101 +MET' "$B2/a2.txt" > /dev/null || fail "LIMIT_B1=101 not read: $(grep '^B-1 ' "$B2/a2.txt")"
LIMIT_B1=100.5 sh "$KIT/analyse.sh" "$B2" > "$B2/a3.txt"
grep -E '^B-1 .*limit 100.5 +MET' "$B2/a3.txt" > /dev/null || fail "LIMIT_B1=100.5 is not MET at 100.5"
# An error line is FAILED, and a timeout is counted.
printf '1796432885998 {"form":"guest","error":"bench b1 needs form guest and x=b1"}\n{"b5":"timeout","stage":"quick","arm":"rev","size":"s","launch":1}\n' >> "$B2/quick.txt"
analyse "$B2"
expect "error line" "$B2/analysis.txt" 'FAILED' '!! FAILED lines: 1' '!! TIMEOUTS: 1'
# Results of different days are reported.
B3="$WORK/days"
mkdir -p "$B3"
mkstart quick rev s nav "" 2026-12-21 "$B3/quick.txt"
mkstart retain ret s nav "" 2026-12-22 "$B3/retain.txt"
analyse "$B3"
expect "days" "$B3/analysis.txt" "!! THE FILES OF THIS ANALYSIS ARE FROM DIFFERENT DAYS: 2026-12-21,2026-12-22"
B4="$WORK/sameday"
mkdir -p "$B4"
mkstart quick rev s nav "" 2026-12-22 "$B4/quick.txt"
mkstart retain ret s nav "" 2026-12-22 "$B4/retain.txt"
analyse "$B4"
expect "one day" "$B4/analysis.txt" "-- run date: 2026-12-22"
absent "one day" "$B4/analysis.txt" "DIFFERENT DAYS"
# An empty directory.
mkdir -p "$WORK/empty"
sh "$KIT/analyse.sh" "$WORK/empty" > "$WORK/empty/analysis.txt"
expect "empty" "$WORK/empty/analysis.txt" "no results in"
# B-3's "no slower than": a slower open-prep is MISSED; the noise knob moves it.
B5="$WORK/b3"
mkdir -p "$B5"
mkstart quick rev s nav "" 2026-12-22 "$B5/quick.txt"
for i in 4 5 6 7 8; do mkopen "$B5/quick.txt" "$i" 100 40; done
mkstart prep rev s navprep "--ei prepdelay 0" 2026-12-22 "$B5/prep.txt"
for i in 4 5 6 7 8; do printf '{"form":"guest","bench":"open-prep","i":%s,"x":"core","drawn":105,"firstDraw":40,"n_landedInPrep":1}\n' "$i" >> "$B5/prep.txt"; done
analyse "$B5"
grep -E '^B-3 .*landed in 5 of 5 +5\.0 +limit 0 +MISSED' "$B5/analysis.txt" > /dev/null || fail "B-3 slower is MISSED: $(grep '^B-3' "$B5/analysis.txt" | head -1)"
NOISE=5 sh "$KIT/analyse.sh" "$B5" > "$B5/a2.txt"
grep -E '^B-3 .*landed in 5 of 5 +5\.0 +limit 5 +MET' "$B5/a2.txt" > /dev/null || fail "B-3 with NOISE=5 is MET: $(grep '^B-3' "$B5/a2.txt" | head -1)"

if [ "$fails" -gt 0 ]; then
  echo "$NAME: $fails failure(s); inputs and outputs are in $WORK" >&2
  exit 1
fi
echo "$NAME: all checks passed (inputs and outputs in $WORK)"
