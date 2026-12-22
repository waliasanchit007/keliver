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
#   - the stages and their launches (quick 30, back 18, prep 16, fetch 12, browse 2: 78 in all, the ceiling is 80), the experiments `x`
#     of every arm, `core`, `fresh`, `idle` and `noripple` where they belong, the extras of the prep stage, `mainlog` on the frame stage;
#   - the rounds are INTERLEAVED: one launch of every unit per round, the order rotated by one each round;
#   - only `dev.keliver.sample` is named (every `am` call), and nothing else is called (`settings`, `svc`, `cmd`, `pm`, `getprop`
#     and `wm` are fakes that fail the test when called); no script of the kit reads or prints a serial;
#   - the gates: a battery under 30% and not charging stops the run before a launch (exit 3), a charger or 30% lets it run; a hot
#     phone waits (30 s steps, stubbed) and runs when it cools, and stops (exit 4) when it does not;
#   - a run never mixes with an earlier one (out/ moved aside, never deleted); `--continue` adds stages to the same out/;
#     `nodefn` needs LABEL; the results file is removed at the end; the app's compile state is recorded;
#   - analyse.sh on the whole fake session says each open's kind in words and prints numbers only for the rows whose opens are of the
#     gate's kind: a PARKED open (the back stage's rev arm), a FALLBACK open (nothing prepared), a TOO-SLOW kind (the heavy frev arm),
#     a LANDED tap (the idle arm's open during a preparation) and an INDISTINGUISHABLE pair (launch-to-launch spread larger than the
#     difference) each give the right words; boundaries, a gate with no results, error lines, results of different days;
#   - every field analyse.sh reads exists in a source that writes it (a renamed field fails here, not as a silent 0%).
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
# line <name> <file> <regex>: some line of the file matches the regex (extended).
line() { grep -E -- "$3" "$2" > /dev/null || fail "$1: no line matches /$3/: $(grep -E -- "$(echo "$3" | cut -c1-12)" "$2" | head -2)"; }

# ---------------------------------------------------------------------------------------------------------------------
# The fake phone: commands on PATH, a results file, a call log.
fakes() { # fakes <dir>
  local bin="$1/bin"
  mkdir -p "$bin"
  local c
  for c in settings svc cmd pm getprop wm adb; do
    printf '#!/bin/sh\necho "FORBIDDEN %s $*" >> "$CALLS"\nexit 1\n' "$c" > "$bin/$c"
    chmod +x "$bin/$c"
  done
  printf '#!/bin/sh\necho "sleep $*" >> "$CALLS"\nexit 0\n' > "$bin/sleep"
  printf '#!/bin/sh\necho "input $*" >> "$CALLS"\nexit 0\n' > "$bin/input"
  chmod +x "$bin/sleep" "$bin/input"
  cat > "$bin/dumpsys" <<'EOF'
#!/bin/sh
case "$1" in
  battery)
    echo "Current Battery Service state:"
    echo "  AC powered: $(cat "$FAKE/ac" 2>/dev/null || echo false)"
    echo "  USB powered: $(cat "$FAKE/usb" 2>/dev/null || echo true)"
    echo "  level: $(cat "$FAKE/level" 2>/dev/null || echo 80)"
    n=$(cat "$FAKE/temp.n" 2>/dev/null || echo 0)
    t=$(sed -n "$((n + 1))p" "$FAKE/temp" 2>/dev/null)
    [ -n "$t" ] || t=$(tail -n 1 "$FAKE/temp" 2>/dev/null || echo 250)
    echo $((n + 1)) > "$FAKE/temp.n"
    echo "  temperature: $t"
    ;;
  thermalservice)
    echo "Thermal Status: 0"
    ;;
  package)
    echo "Dexopt state:"
    echo "  [dev.keliver.sample]"
    echo "    path: /data/app/base.apk"
    echo "      arm64: [status=$(cat "$FAKE/compile" 2>/dev/null || echo speed-profile)] [reason=cmdline]"
    ;;
esac
EOF
  chmod +x "$bin/dumpsys"
  # am: force-stop and start. `start` writes the lines the real bench writes into $F.
  cat > "$bin/am" <<'EOF'
#!/bin/bash
echo "am $*" >> "$CALLS"
[ "$1" = force-stop ] && exit 0
[ "$1" = start ] || exit 0
args=("$@")
x= bench= form= n=20 delay=0 backpause=
for ((i = 0; i < ${#args[@]}; i++)); do
  case "${args[$i]}" in
    --es) case "${args[$((i + 1))]}" in x) x="${args[$((i + 2))]}" ;; bench) bench="${args[$((i + 2))]}" ;; form) form="${args[$((i + 2))]}" ;; esac ;;
    --ei) case "${args[$((i + 1))]}" in n) n="${args[$((i + 2))]}" ;; prepdelay) delay="${args[$((i + 2))]}" ;; backpause) backpause="${args[$((i + 2))]}" ;; esac ;;
  esac
done
now=1796432885998
put() { echo "$now $1" >> "$F"; now=$((now + 7)); }
state='"state":"battery=100% plugged=1 temperature=23.2C"'
# This launch's offset: launches alternate 0 and JIT ms (the launch-to-launch spread).
ln=$(( $(cat "$FAKE/launch.n" 2>/dev/null || echo 0) + 1 ))
echo "$ln" > "$FAKE/launch.n"
lo=$(( (ln % 2) * $(cat "$FAKE/jit" 2>/dev/null || echo 0) ))
if [ "$bench" = b1 ]; then
  ms=$(cat "$FAKE/nodefn.ms" 2>/dev/null || echo 292.4)
  put "{\"form\":\"guest\",\"bench\":\"b1\",\"x\":\"$x\",$state}"
  put "{\"b1\":\"case\",\"case\":\"full\",\"warmup\":3,\"iterations\":20,\"unpausedMs\":$ms,\"unpausedP90Ms\":$ms,\"form\":\"guest\",\"x\":\"$x\"}"
  put "{\"b1\":\"end\",\"form\":\"guest\",\"x\":\"$x\"}"
  exit 0
fi
size=s; case ",$x," in *,heavy,*) size=h ;; esac
fresh=; case ",$x," in *,fresh,*) fresh=f ;; esac
arm=
case ",$x," in
  *,nat,*) arm=nat; case ",$x," in *,detailfetch,*) arm=natf ;; esac ;;
  *,core,*)
    case ",$x," in
      *,retainhost,*) arm=ret ;;
      *,prepkind,*)
        arm=prep
        case ",$x," in *,reveal,*) arm=rev ;; esac
        case ",$x," in *,idle,*) arm=revi ;; esac
        [ -n "$fresh" ] && arm=$fresh$arm
        case ",$x," in *,detailfetch,*) arm=${arm}f ;; esac
        ;;
    esac
    ;;
esac
# drawnEnd, firstDrawEnd, back (ms), the largest call (ms) and the largest guest frame (us) of the arm.
case "$arm-$size" in
  nat-s) od=60; of=40; bk=20; pm=; pf= ;;       nat-h) od=100; of=60; bk=25; pm=; pf= ;;
  ret-s) od=140; of=138; bk=30; pm=; pf= ;;     ret-h) od=260; of=258; bk=40; pm=; pf= ;;
  prep-s) od=130; of=128; bk=28; pm=60; pf=65000 ;; prep-h) od=250; of=248; bk=38; pm=130; pf=135000 ;;
  rev-s) od=100; of=50; bk=25; pm=62; pf=66000 ;;   rev-h) od=150; of=70; bk=35; pm=131; pf=136000 ;;
  fprep-s) od=128; of=126; bk=28; pm=60; pf=64000 ;; fprep-h) od=248; of=246; bk=38; pm=130; pf=134000 ;;
  frev-s) od=95; of=48; bk=25; pm=62; pf=66200 ;;   frev-h) od=140; of=70; bk=35; pm=131; pf=136400 ;;
  revi-s) od=130; of=128; bk=25; pm=62; pf=66000 ;;  revi-h) od=190; of=188; bk=35; pm=131; pf=136000 ;;
  natf-s) od=200; of=40; bk=20; pm=; pf= ;;     natf-h) od=240; of=60; bk=25; pm=; pf= ;;
  fprepf-s) od=250; of=128; bk=28; pm=61; pf=65000 ;; fprepf-h) od=330; of=248; bk=38; pm=129; pf=133000 ;;
  frevf-s) od=270; of=52; bk=25; pm=62; pf=66000 ;;  frevf-h) od=360; of=72; bk=35; pm=130; pf=135000 ;;
  *) od=1; of=1; bk=1; pm=; pf= ;;
esac
od=$((od + lo)); of=$((of + lo))
put "{\"form\":\"$form\",\"bench\":\"$bench\",\"x\":\"$x\",$state}"
parked=0
tooslow=; [ -f "$FAKE/tooslow" ] && tooslow=$(cat "$FAKE/tooslow")
fallback=; [ -f "$FAKE/fallback" ] && fallback=$(cat "$FAKE/fallback")
for ((i = 1; i <= n; i++)); do
  j=$((i % 3 * 2))
  extra=
  case "$x" in *mainlog*) extra=",\"n_mainMsgs\":3,\"n_mainBusyUs\":9100,\"n_mainMaxUs\":6000,\"n_mainFrameUs\":9000" ;; esac
  case "$arm" in
    nat | natf | ret) at=; live=0 ;;
    *)
      # What the entry was at the tap, and whether the container revealed: a fresh arm is prepared, a parked arm rebinds after the first.
      case "$arm" in
        fprep | fprepf) at=2; live=0 ;;
        frev | frevf) at=2; live=1 ;;
        prep) at=2; live=0; [ "$i" -gt 1 ] && at=3 ;;
        rev) at=2; live=1; [ "$i" -gt 1 ] && at=3 ;;
        revi) at=1; live=0; [ "$delay" -lt 100 ] && at=2 ;;
      esac
      ts=0; tsms=0
      if [ "$tooslow" = "$arm-$size" ] && [ "$i" -gt 1 ]; then at=0; live=0; ts=1; tsms=262; fi
      if [ "$fallback" = "$arm-$size" ]; then at=0; live=0; fi
      hnp=0; [ "$at" = 0 ] && [ "$live" = 0 ] && hnp=1
      case "$arm" in prep | fprep | fprepf) hnp=0 ;; esac
      pmx=$((pm + j)); [ "$tooslow" = "$arm-$size" ] && [ "$i" = 1 ] && pmx=262
      extra="$extra,\"n_atTap\":$at,\"n_tooSlow\":$ts,\"n_tooSlowMs\":$tsms,\"n_prepCalls\":2,\"n_prepMaxMs\":$pmx,\"n_prepSumMs\":$((pm + j + 10)),\"n_prepOver100\":0,\"n_parked\":$parked,\"n_disposed\":0,\"n_leaked\":0,\"n_dropped\":0"
      extra="$extra,\"n_pfFrames\":3,\"n_pfMaxUs\":$((pf + j * 100)),\"n_pfOver100\":0,\"n_pfOver200\":0"
      case "$arm" in prep | fprep | fprepf) ;; *) extra="$extra,\"n_hLive\":$live,\"n_hDeclined\":0,\"n_hSkipped\":$hnp,\"n_hNotPrepared\":$hnp,\"n_hTimeout\":0" ;; esac
      ;;
  esac
  case "$bench" in
    nav | browse | sysback)
      put "{\"form\":\"$form\",\"bench\":\"open\",\"i\":$i,\"seq\":$((100000 + 2 * i - 1)),\"x\":\"$x\",\"click\":3,\"inTree\":$((od + j - 4)),\"drawn\":$((od + j - 3)),\"drawnEnd\":$((od + j)),\"firstDraw\":$((of + j - 2)),\"firstDrawEnd\":$((of + j)),\"n_hz10\":600$extra}"
      if [ "$bench" = browse ]; then
        parked=$((parked + 1))
        [ "$size" = h ] && [ $i -le 2 ] && parked=$((parked - 1))
      fi
      put "{\"form\":\"$form\",\"bench\":\"back\",\"i\":$i,\"seq\":$((100000 + 2 * i)),\"x\":\"$x\",\"drawn\":$((bk + j - 1)),\"drawnEnd\":$((bk + j + lo)),\"firstDraw\":$((bk + j - 1))}"
      case "$x" in *mainlog*) put "{\"form\":\"$form\",\"bench\":\"mainlog\",\"step\":\"open\",\"i\":$i,\"maxName\":\"Choreographer\$FrameDisplayEventReceiver\",\"frameName\":\"Choreographer\",\"top\":\"Choreographer:9.1;Zipline:2.0\"}" ;; esac
      ;;
    navprep)
      # The open-prep step: the baseline (ret) is inline, a landed tap (the idle arm with a delay of 300 ms and more) waits for the call.
      cl=3; [ "$at" = 1 ] && cl=45
      put "{\"form\":\"$form\",\"bench\":\"reload\",\"i\":$i,\"drawn\":90,\"drawnEnd\":92,\"x\":\"$x\"}"
      put "{\"form\":\"$form\",\"bench\":\"open-prep\",\"i\":$i,\"seq\":$((100000 + 2 * i - 1)),\"x\":\"$x\",\"click\":$cl,\"drawn\":$((od - 23 + j)),\"drawnEnd\":$((od - 20 + j)),\"firstDraw\":$((of + j - 2)),\"firstDrawEnd\":$((of + j)),\"n_hz10\":600$extra}"
      put "{\"form\":\"$form\",\"bench\":\"back\",\"i\":$i,\"x\":\"$x\",\"drawn\":$((bk + j)),\"drawnEnd\":$((bk + j))}"
      ;;
  esac
done
if [ "$bench" = browse ]; then
  put "{\"form\":\"$form\",\"bench\":\"open\",\"i\":$((n + 1)),\"x\":\"$x\",\"drawn\":$od,\"drawnEnd\":$od,\"firstDraw\":$of,\"n_atTap\":3,\"n_hLive\":1,\"n_hDeclined\":0,\"n_hSkipped\":0,\"n_hNotPrepared\":0,\"n_hTimeout\":0,\"n_prepCalls\":0,\"n_prepMaxMs\":0,\"n_parked\":$parked,\"n_disposed\":$((n - parked)),\"n_leaked\":0,\"n_dropped\":2}"
fi
put "{\"form\":\"$form\",\"done\":true}"
EOF
  chmod +x "$bin/am"
}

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
  echo 0 > "$1/fake/jit"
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
STAGES6="quick back prep fetch browse frame"
grep -qxF 'STAGES="quick back prep fetch browse"' "$KIT/run.sh" || fail "run.sh's default stage list is not quick back prep fetch browse"
for s in $STAGES6 nodefn; do grep -qE "^    $s\)" "$KIT/run.sh" || fail "run.sh has no case for stage $s"; done
P="$WORK/default"
newphone "$P"
mkdir -p "$P/d/out"
for s in quick back prep fetch browse frame; do
  newphone "$WORK/st-$s"
  # The back stage's phone has a launch-to-launch spread of 10 ms (an indistinguishable pair); the fallback and too-slow scenarios
  # are one arm each: a fresh reveal that finds nothing prepared (fetch, simple) and a heavy kind the production rule marks too slow.
  [ "$s" = back ] && echo 10 > "$WORK/st-$s/fake/jit"
  [ "$s" = fetch ] && echo frevf-s > "$WORK/st-$s/fake/fallback"
  [ "$s" = quick ] && echo frev-h > "$WORK/st-$s/fake/tooslow"
  ( runkit "$WORK/st-$s" -- "$s" ) &
done
wait
: > "$P/d/out/run.log"
for s in quick back prep fetch browse frame; do
  [ "$(cat "$WORK/st-$s/rc.txt")" = 0 ] || fail "stage $s: run.sh exited $(cat "$WORK/st-$s/rc.txt"): $(tail -3 "$WORK/st-$s/stdout.txt")"
  expect "stage $s" "$WORK/st-$s/d/done.txt" done
  cat "$WORK/st-$s/calls.txt" >> "$P/calls.txt"
  cp "$WORK/st-$s/d/out/$s.txt" "$P/d/out/"
  cat "$WORK/st-$s/d/out/run.log" >> "$P/d/out/run.log"
  # The results file is removed at the end of the run.
  [ ! -e "$WORK/st-$s/results.txt" ] || fail "stage $s: the app's results file was left behind"
done
echo done > "$P/d/done.txt"
OUT="$P/d/out"
sh "$KIT/analyse.sh" "$OUT" > "$OUT/analysis.txt"
A="$OUT/analysis.txt"
# 78 launches in the default stages (the ceiling is 80) and 4 in `frame`, which is not in the default.
expect_count "launches" "$P/calls.txt" "am start" 82
n_default=$(( $(count "$OUT/quick.txt" '"b5":"start"') + $(count "$OUT/back.txt" '"b5":"start"') + $(count "$OUT/prep.txt" '"b5":"start"') + $(count "$OUT/fetch.txt" '"b5":"start"') + $(count "$OUT/browse.txt" '"b5":"start"') ))
[ "$n_default" -le 80 ] && [ "$n_default" = 78 ] || fail "the default stages run $n_default launches, expected 78 (at most 80)"
expect_count "quick starts" "$OUT/quick.txt" '"b5":"start"' 30
expect_count "back starts" "$OUT/back.txt" '"b5":"start"' 18
expect_count "prep starts" "$OUT/prep.txt" '"b5":"start"' 16
expect_count "fetch starts" "$OUT/fetch.txt" '"b5":"start"' 12
expect_count "browse starts" "$OUT/browse.txt" '"b5":"start"' 2
expect_count "frame starts" "$OUT/frame.txt" '"b5":"start"' 4
expect "the compile state is recorded" "$OUT/run.log" "COMPILE" "status=speed-profile"
expect "the compile state is printed" "$A" "-- compile state of the app: " "status=speed-profile"
# The arms' experiments, exactly (the am lines carry x).
expect "experiments" "$P/calls.txt" \
  "--es x nat,noripple --es bench nav" \
  "--es x nat,noripple,heavy --es bench nav" \
  "--es x core,prepkind,fresh,noripple --es bench nav --ei n 20 --ei warmup 3 --ei backpause 1500" \
  "--es x core,prepkind,reveal,fresh,noripple,heavy --es bench nav --ei n 20 --ei warmup 3 --ei backpause 1500" \
  "--es x core,retainhost,noripple --es bench sysback" \
  "--es x core,prepkind,noripple --es bench sysback" \
  "--es x core,prepkind,reveal,noripple,heavy --es bench sysback" \
  "--es x nat,detailfetch,noripple --es bench nav" \
  "--es x core,prepkind,fresh,detailfetch,noripple,heavy --es bench nav" \
  "--es x core,prepkind,reveal,fresh,detailfetch,noripple --es bench nav" \
  "--es x core,retainhost,noripple --es bench navprep --ei n 12 --ei warmup 3 --ei prepdelay 0" \
  "--es x core,prepkind,reveal,noripple --es bench navprep --ei n 12 --ei warmup 3 --ei prepdelay 0" \
  "--es x core,prepkind,reveal,idle,noripple --es bench navprep --ei n 12 --ei warmup 3 --ei prepdelay 300" \
  "--es x core,prepkind,reveal,idle,noripple,heavy --es bench navprep --ei n 12 --ei warmup 3 --ei prepdelay 340" \
  "--es x core,prepkind,reveal,noripple --es bench browse --ei n 24" \
  "--es x core,prepkind,reveal,noripple,mainlog --es bench nav" \
  "--es x core,retainhost,noripple,mainlog,heavy --es bench nav"
if grep -E -- "--es form native .*--es x core" "$P/calls.txt" > /dev/null; then fail "a native launch carries core"; fi
if grep -E -- "--es form guest .*--es x nat," "$P/calls.txt" > /dev/null; then fail "a guest launch carries nat"; fi
# `backpause` only on the fresh arms; `idle` only on the production gate row; `fresh` never on a parked arm.
if grep -E -- "backpause" "$P/calls.txt" | grep -v -E -- 'fresh' > /dev/null; then fail "backpause on an arm that is not fresh"; fi
if grep -E -- "--es x [^ ]*idle" "$P/calls.txt" | grep -v -E -- 'bench navprep' > /dev/null; then fail "idle outside the prep stage"; fi
if grep -E -- "--es x [^ ]*fresh" "$P/calls.txt" | grep -E -- 'bench (sysback|navprep|browse)' > /dev/null; then fail "a fresh arm in a parked or B-3 stage"; fi
expect_count "mainlog launches" "$P/calls.txt" "mainlog" 4
# INTERLEAVED: in quick (6 units, 5 rounds) every round holds one launch of each unit, and the order rotates by one each round.
qa=$(grep -o '"arm":"[a-z]*","size":"[a-z]"' "$OUT/quick.txt" | tr -d '"' | sed -e 's/arm://' -e 's/,size:/-/' | tr '\n' ' ')
[ "$qa" = "nat-s nat-h fprep-s fprep-h frev-s frev-h nat-h fprep-s fprep-h frev-s frev-h nat-s fprep-s fprep-h frev-s frev-h nat-s nat-h fprep-h frev-s frev-h nat-s nat-h fprep-s frev-s frev-h nat-s nat-h fprep-s fprep-h " ] \
  || fail "quick is not interleaved with a rotated order: $qa"
# Only dev.keliver.sample is named; nothing else is called.
if grep -E '^am ' "$P/calls.txt" | grep -v -E '^am (force-stop dev\.keliver\.sample$|start -n dev\.keliver\.sample/dev\.keliver\.sample\.host\.threeway\.ThreewayActivity )' > /dev/null; then
  fail "an am call names something other than dev.keliver.sample"
fi
absent "forbidden commands" "$P/calls.txt" FORBIDDEN
[ -s "$A" ] || fail "no analysis.txt"
absent "analysis" "$A" "FAILED"
absent "analysis" "$A" "TIMEOUT"
absent "analysis" "$A" "awk:"

# --- 1b. the numbers and the words -----------------------------------------------------------------------------------------------
# B-1 / B-2 on the FRESH reveal arm's revealed opens, the data drawn to the frame's END (the fake's drawnEnd: frev-s 95 + 2 = 97).
line "B-1" "$A" '^B-1 .*simple open, tap to data drawn, frame end \(frev: fresh, revealed opens\) +97\.0 +limit 100 +MET'
absent "B-1's words" "$A" "B-1    simple open, tap to data drawn (rev, the real tap)"
# B-2: the heavy kind is TOO SLOW in the quick phone (one call of 262 ms): its post-warm opens are inline, so B-2 is NOT MEASURED, with the mix.
line "B-2 too slow" "$A" '^B-2 .*heavy open, tap to data drawn, frame end .* NOT MEASURED +frev: 0 of 85 opens were revealed \(inline-tooslow 85\)'
line "TOOSLOW" "$A" '^TOOSLOW quick frev h .*in 5 of 5 launches the production rule marked the kind too slow \(one call over twice the 100 ms limit: 262\.0 ms, from open 2\).*A user then gets an ordinary open'
expect "TOOSLOW says it is an answer" "$A" "This is an answer, not a fault of the kit"
line "OPENS too slow" "$A" '^OPENS +quick +frev +h .*inline-tooslow 85'
# The parked rebinds are reported beside, under their own name: the back stage's rev arm (parked 33 of 33 post-warm opens... 9 per launch x 3).
line "OPENS parked" "$A" '^OPENS +back +rev +s .*parked 27'
line "B-1 parked reference" "$A" 'for reference, p50 ms \(opens\): native 62\.0 \(85\), fresh prepared, no reveal 130\.0 \(85\), PARKED rebinds \(rev\) [0-9.]+ \(27\)'
# B-1r: the first draw END over native (frev-s 48 - nat-s 40 = 8): MET; the draw end, not the frame presented; and in frames.
line "B-1r" "$A" '^B-1r .*first draw end over native \(frev, revealed; draw end, not presented\) +8\.0 +limit 16\.7 +MET'
expect "B-1r frames" "$A" "first draws in frames (end): native 2.52, reveal 3.00, difference 0.48 frame(s); one frame = 16.7 ms"
line "B-2r too slow" "$A" '^B-2r .*heavy: first draw end over native .* NOT MEASURED'
# B-1f: a FALLBACK open (nothing prepared) is not a reveal: frevf-s has 0 revealed opens, so B-1f simple is NOT MEASURED; heavy is measured.
line "B-1f fallback" "$A" '^B-1f .*simple: first draw end over native,detailfetch \(frevf, revealed\).* NOT MEASURED +frevf: 0 of 18 opens were revealed \(inline-none 18\)'
line "OPENS fallback" "$A" '^OPENS +fetch +frevf +s .*inline-none 18'
line "B-1f heavy first" "$A" '^B-1f .*heavy: first draw end over native,detailfetch \(frevf, revealed\) +12\.0 +limit 16\.7 +MET'
line "B-1f heavy data" "$A" '^B-1f .*heavy: data drawn end over native,detailfetch \(frevf, revealed\) +120\.0 +limit 100 +MISSED'
# B-3: only the opens whose tap landed (n_atTap 1); production = the idle gate row, judged; no gate reported; the wait shown.
line "B-3 production" "$A" '^B-3 .*simple: PRODUCTION gate \(idle \+ signals\), tap 300 ms, landed, minus none +-10\.0 +limit 0 +MET'
line "B-3 wait" "$A" 'the wait \(click minus tap\): 45\.0 ms landed against 3\.0 ms without preparation'
line "B-3 no gate not judged" "$A" '^B-3 .*simple: no gate \(reported\), tap 0 ms, landed, minus none.* NOT MEASURED +no tap landed in a preparation'
# B-4: through the system back (the back stage's phone has a 10 ms launch spread, the difference -5 ms is inside it): NOT DISTINGUISHABLE.
line "B-4" "$A" '^B-4 .*simple: back \(system back key\), rev minus retainhost'
expect "B-4 spread" "$A" "NOT DISTINGUISHABLE" "launches per arm settle it" "min"
# B-9, B-10, B-5, B-7, B-8.
line "B-9 simple" "$A" '^B-9 .*simple.* 100\.0% +limit 95% +MET +\(24 pops; parked 24, disposed 0'
line "B-9 heavy" "$A" '^B-9 .*heavy.* 91\.7% +limit 95% +MISSED'
line "B-10" "$A" '^B-10 .*simple: no revealTimeout, no cancelTimeout, no decline .* MET +\(25 opens: live 25, declined 0, timeouts 0, skipped notPrepared 0 of 0 skipped\)'
for g in B-5 B-7 B-8; do grep -E "^$g .*NOT MEASURED" "$A" > /dev/null || fail "$g is not NOT MEASURED"; done
# The 100 ms: call + emit in tenths of a ms, the number of calls, the cold first call and each heavy call on their own lines.
line "100ms calls" "$A" '^100ms +simple: calls reported [0-9]+, frames in the windows [0-9]+; call only > 100 ms: 0; guest frames > 100 ms: 0, > 200 ms: 0'
line "100ms simple call+emit" "$A" '^100ms +simple: call \+ emit, p90 of the window max, every launch +6[0-9]\.[0-9] +limit 100 +MET'
line "100ms heavy call+emit" "$A" '^100ms +heavy: call \+ emit, p90 of the window max, every launch +13[0-9]\.[0-9] +limit 100 +MISSED'
line "100ms cold" "$A" '^100ms +simple: the first cold call after launch \(open 1 of each launch\): call only [0-9 ]+ ms; frames since launch, longest, [0-9. ]+ ms'
line "100ms heavy each" "$A" '^100ms +heavy: every window s longest frame, [0-9]+ of them, the 12 largest \(ms\): '
# The main thread's frame.
line "FRAME" "$A" '^FRAME +rev +s: .*busy p50 9\.1 ms, longest message p50 6\.0 ms.*Choreographer'
expect "nodefn absent" "$A" "NODEFN NOT MEASURED: 0 build(s)"

# --- 2. nodefn: main, direct-stubs, main2 (each installed and compiled by the session) -------------------------------------------
echo 292.4 > "$P/fake/nodefn.ms"
runkit "$P" LABEL=main -- --continue nodefn
[ "$(cat "$P/rc.txt")" = 0 ] || fail "nodefn main exited $(cat "$P/rc.txt")"
expect "one build is not a comparison" "$OUT/analysis.txt" "NODEFN NOT MEASURED: 1 build(s)"
echo 269.0 > "$P/fake/nodefn.ms"
runkit "$P" LABEL=direct-stubs -- --continue nodefn
echo 294.0 > "$P/fake/nodefn.ms"
runkit "$P" LABEL=main2 -- --continue nodefn
[ -s "$OUT/nodefn-main.txt" ] && [ -s "$OUT/nodefn-direct-stubs.txt" ] && [ -s "$OUT/nodefn-main2.txt" ] || fail "nodefn files missing"
expect_count "continue kept the default session's launches" "$OUT/quick.txt" '"b5":"start"' 30
expect "nodefn analysis" "$OUT/analysis.txt" "NODEFN main (all installs): median 293.2 ms (4 launches); direct-stubs: median 269.0 ms (2 launches); ratio 0.917 (-8.3%" "main drifted 1.6 ms between its two installs" "NODEFN verdict: direct-stubs FASTER"
runkit "$P" -- --continue nodefn
expect "nodefn needs a label" "$OUT/run.log" "nodefn needs LABEL"

# --- 3. a run never mixes with an earlier one; --continue moves a stage's file aside ---------------------------------------
P2="$WORK/aside"
newphone "$P2"
runkit "$P2" -- browse
touch -t 202612210900 "$P2/d/out/browse.txt" "$P2/d/out/run.log" "$P2/d/out/analysis.txt"
runkit "$P2" -- back
[ -d "$P2/d/out-2026-12-21" ] || fail "the earlier out/ was not moved to out-2026-12-21 (got: $(ls "$P2/d"))"
[ -s "$P2/d/out-2026-12-21/browse.txt" ] || fail "the moved out/ lost its browse.txt"
[ ! -e "$P2/d/out/browse.txt" ] || fail "the new out/ still has the old browse.txt"
touch -t 202612210900 "$P2/d/out/back.txt" "$P2/d/out/run.log" "$P2/d/out/analysis.txt"
runkit "$P2" -- browse
[ -d "$P2/d/out-2026-12-21-2" ] || fail "a second move the same day has no suffix (got: $(ls "$P2/d"))"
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
P4="$WORK/temp"
newphone "$P4"
printf '420\n420\n250\n' > "$P4/fake/temp"
runkit "$P4" -- browse
[ "$(cat "$P4/rc.txt")" = 0 ] || fail "a phone that cools down: exit $(cat "$P4/rc.txt")"
expect "cooling waited" "$P4/d/out/run.log" "COOL "
expect "cooling used sleep 30" "$P4/calls.txt" "sleep 30"
P5="$WORK/hot"
newphone "$P5"
echo 450 > "$P5/fake/temp"
runkit "$P5" COOL_WAITS=2 -- browse
[ "$(cat "$P5/rc.txt")" = 4 ] || fail "a phone that stays hot: exit $(cat "$P5/rc.txt"), expected 4"
expect "hot stop" "$P5/d/done.txt" "stopped: temperature still at or over 400 tenths"
absent "hot stop launched nothing" "$P5/calls.txt" "am start"
expect_count "hot: 3 cooling steps (2 waits and the stop)" "$P5/d/out/run.log" "COOL " 3

# --- 5. the kit never reads or prints a serial, and changes no setting -------------------------------------------------------
for f in run.sh analyse.sh; do
  if grep -n -i -E 'serialno|ro\.serial|adb devices|ANDROID_SERIAL|getprop|settings put|settings get|svc |wm size|cmd package' "$KIT/$f" > /dev/null; then
    fail "$f reads a serial or changes a setting: $(grep -n -i -E 'serialno|ro\.serial|adb devices|ANDROID_SERIAL|getprop|settings put|settings get|svc |wm size|cmd package' "$KIT/$f" | head -2)"
  fi
done
if grep -n -E '^[^#]*\bam (start|force-stop|broadcast|instrument)' "$KIT/run.sh" | grep -v 'PKG' | grep -v 'ACT' > /dev/null; then
  fail "an am call in run.sh names no variable: $(grep -n -E '^[^#]*\bam (start|force-stop|broadcast|instrument)' "$KIT/run.sh" | grep -v 'PKG' | grep -v 'ACT')"
fi

# --- 6. analyse.sh on hand-written inputs: boundaries, missing arms, errors, days, spread ----------------------------------------
mkstart() { printf '{"b5":"start","stage":"%s","arm":"%s","size":"%s","bench":"%s","launch":1,"extras":"%s","date":"%s","time":"09:00:00"}\n' "$1" "$2" "$3" "$4" "$5" "$6" >> "$7"; }
# mkopen <file> <i> <drawnEnd> <firstDrawEnd> [atTap] [hLive]: a frev open (revealed by default).
mkopen() {
  printf '1796432885998 {"form":"guest","bench":"open","i":%s,"seq":%s,"x":"core","drawn":%s,"drawnEnd":%s,"firstDraw":%s,"firstDrawEnd":%s,"n_atTap":%s,"n_hLive":%s,"n_tooSlow":0}\n' \
    "$2" "$((100000 + $2))" "$3" "$3" "$4" "$4" "${5:-2}" "${6:-1}" >> "$1"
}
analyse() { sh "$KIT/analyse.sh" "$1" > "$1/analysis.txt" 2>&1 || fail "analyse.sh exited non-zero on $1"; }
# A launch of five frev opens (i 4..8) at a value; two launches => a verdict is possible.
launch() { # launch <file> <drawnEnd>
  mkstart quick frev s nav "" 2026-12-22 "$1"
  for i in 4 5 6 7 8; do mkopen "$1" "$i" "$2" 40; done
}
B="$WORK/boundary"
mkdir -p "$B"
launch "$B/quick.txt" 100
launch "$B/quick.txt" 100
# warm-up opens are dropped: i = 1..3 with a huge value must not count.
mkstart quick frev s nav "" 2026-12-22 "$B/quick.txt"
for i in 1 2 3; do mkopen "$B/quick.txt" "$i" 900 40; done
for i in 4 5 6 7 8; do mkopen "$B/quick.txt" "$i" 100 40; done
analyse "$B"
line "boundary" "$B/analysis.txt" '^B-1 .*100\.0 +limit 100 +MET'
expect "boundary launches" "$B/analysis.txt" "(3 launches, 15 opens; launch medians 100.0 100.0 100.0; sd 0.0)"
line "B-1r without native" "$B/analysis.txt" '^B-1r .*first draw end over native.* NOT MEASURED +no firstDrawEnd on one side'
for g in B-1f B-4; do grep -E "^$g .*NOT MEASURED" "$B/analysis.txt" > /dev/null || fail "$g without its arms is not NOT MEASURED"; done
# One launch has no spread: never a verdict.
B1="$WORK/one"
mkdir -p "$B1"
launch "$B1/quick.txt" 90
analyse "$B1"
line "one launch" "$B1/analysis.txt" '^B-1 .*90\.0 +limit 100 +NOT DISTINGUISHABLE'
expect "one launch words" "$B1/analysis.txt" "one launch has no spread"
absent "one launch is no MET" "$B1/analysis.txt" "90.0  limit 100    MET"
# A hair over the limit: MISSED; the env limits move it.
B2="$WORK/boundary2"
mkdir -p "$B2"
launch "$B2/quick.txt" 100.5
launch "$B2/quick.txt" 100.5
analyse "$B2"
line "hair over" "$B2/analysis.txt" '^B-1 .*100\.5 +limit 100 +MISSED'
LIMIT_B1=101 sh "$KIT/analyse.sh" "$B2" > "$B2/a2.txt"
line "LIMIT_B1" "$B2/a2.txt" '^B-1 .*100\.5 +limit 101 +MET'
# INDISTINGUISHABLE: launch medians 90 and 112 around the limit 100: the limit lies inside the interval; the words say what would settle it.
B3="$WORK/spread"
mkdir -p "$B3"
launch "$B3/quick.txt" 90
launch "$B3/quick.txt" 112
launch "$B3/quick.txt" 91
analyse "$B3"
line "spread" "$B3/analysis.txt" '^B-1 .*(9[0-9]|10[0-9])\.[0-9] +limit 100 +NOT DISTINGUISHABLE'
expect "spread words" "$B3/analysis.txt" "launches per arm settle it (now 3)" "arms = about"
# PARKED opens do not enter the fresh reveal row: a frev launch whose opens are all parked is NOT MEASURED, with the mix.
B4="$WORK/parkedonly"
mkdir -p "$B4"
mkstart quick frev s nav "" 2026-12-22 "$B4/quick.txt"
for i in 4 5 6 7 8; do mkopen "$B4/quick.txt" "$i" 60 40 3 1; done
analyse "$B4"
line "parked only" "$B4/analysis.txt" '^B-1 .* NOT MEASURED +frev: 0 of 5 opens were revealed \(parked 5\)'
# A prepared entry the container did not reveal (declined or skipped) is "prepared-noreveal", not a reveal.
B5="$WORK/noreveal"
mkdir -p "$B5"
mkstart quick frev s nav "" 2026-12-22 "$B5/quick.txt"
for i in 4 5 6 7 8; do mkopen "$B5/quick.txt" "$i" 60 40 2 0; done
analyse "$B5"
expect "prepared-noreveal" "$B5/analysis.txt" "prepared-noreveal 5"
line "no reveal" "$B5/analysis.txt" '^B-1 .* NOT MEASURED +frev: 0 of 5 opens were revealed'
# A draw start is never a frame end: opens with `drawn` but no `drawnEnd` give NOT MEASURED, never a number.
B6="$WORK/nodrawnend"
mkdir -p "$B6"
mkstart quick frev s nav "" 2026-12-22 "$B6/quick.txt"
for i in 4 5 6 7 8; do printf '1796432885998 {"form":"guest","bench":"open","i":%s,"drawn":60,"firstDraw":40,"n_atTap":2,"n_hLive":1}\n' "$i" >> "$B6/quick.txt"; done
analyse "$B6"
line "no drawnEnd" "$B6/analysis.txt" '^B-1 .* NOT MEASURED +the host reported no drawnEnd'
# An error line is FAILED, and a timeout is counted.
printf '1796432885998 {"form":"guest","error":"bench b1 needs form guest and x=b1"}\n{"b5":"timeout","stage":"quick","arm":"rev","size":"s","launch":1}\n' >> "$B2/quick.txt"
analyse "$B2"
expect "error line" "$B2/analysis.txt" 'FAILED' '!! FAILED lines: 1' '!! TIMEOUTS: 1'
# Results of different days are reported.
B7="$WORK/days"
mkdir -p "$B7"
mkstart quick frev s nav "" 2026-12-21 "$B7/quick.txt"
mkstart back ret s sysback "" 2026-12-22 "$B7/back.txt"
analyse "$B7"
expect "days" "$B7/analysis.txt" "!! THE FILES OF THIS ANALYSIS ARE FROM DIFFERENT DAYS: 2026-12-21,2026-12-22"
B8="$WORK/sameday"
mkdir -p "$B8"
mkstart quick frev s nav "" 2026-12-22 "$B8/quick.txt"
mkstart back ret s sysback "" 2026-12-22 "$B8/back.txt"
analyse "$B8"
expect "one day" "$B8/analysis.txt" "-- run date: 2026-12-22" "compile state of the app: NOT RECORDED"
absent "one day" "$B8/analysis.txt" "DIFFERENT DAYS"
mkdir -p "$WORK/empty"
sh "$KIT/analyse.sh" "$WORK/empty" > "$WORK/empty/analysis.txt"
expect "empty" "$WORK/empty/analysis.txt" "no results in"

# --- 7. every field analyse.sh reads exists in a source that writes it ------------------------------------------------------------
# A renamed field must fail here: awk would read "-" and print NOT MEASURED or, for a counter, 0.
SRC=("$ROOT/sample" "$KIT/run.sh")
fields=$(grep -oE '(num|str)\(line, "[A-Za-z0-9_]+"\)|"n_[A-Za-z0-9]+"' "$KIT/analyse.sh" | grep -oE '"[A-Za-z0-9_]+"' | sort -u)
nf=0
for q in $fields; do
  nf=$((nf + 1))
  bare=${q//\"/}
  # The writers: the bench host and the guests (Kotlin string literals), or run.sh (escaped quotes in its echo lines).
  if ! grep -rqF --include='*.kt' -e "$q" "${SRC[0]}" && ! grep -qF -e "\\\"$bare\\\"" "${SRC[1]}"; then
    fail "analyse.sh reads $q, which no source writes (sample/**/*.kt, run.sh)"
  fi
done
[ "$nf" -ge 30 ] || fail "the field scan found only $nf fields: its pattern is stale"

if [ "$fails" -gt 0 ]; then
  echo "$NAME: $fails failure(s); inputs and outputs are in $WORK" >&2
  exit 1
fi
echo "$NAME: all checks passed (inputs and outputs in $WORK)"
