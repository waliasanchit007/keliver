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
#   - the stages and their launches (quick 30, back 18, prep 8, fetch 12, browse 2: 70 in all, the ceiling is 80; frame 4
#     and retap 12 are not in the default), the experiments `x` of every arm, `core`, `fresh`, `idle` and `noripple` where they belong, the extras of the prep stage, `mainlog` on the frame stage;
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
# `| grepq`: `| grep` that reads all its input. `grep -q` stops at the first match, and under pipefail the writer's SIGPIPE then reads as no match.
grepq() { local rc=0; grep "$@" || rc=$?; cat >/dev/null; return "$rc"; }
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
# The data's draw end, the DESTINATION's first draw end, back (ms), the largest call (ms) and the largest call frame (us) of the arm.
# nat and ret compose the destination and its data in one frame (the destination's first draw is the data's draw); a prepared open
# that is not revealed (prep, fprep) shows its content at once (within a frame); a revealed shell is drawn before its data.
case "$arm-$size" in
  nat-s) od=40; of=40; bk=20; pm=; pf= ;;       nat-h) od=60; of=60; bk=25; pm=; pf= ;;
  ret-s) od=140; of=140; bk=30; pm=; pf= ;;     ret-h) od=260; of=260; bk=40; pm=; pf= ;;
  prep-s) od=130; of=128; bk=28; pm=60; pf=65000 ;; prep-h) od=250; of=248; bk=38; pm=130; pf=135000 ;;
  rev-s) od=100; of=50; bk=25; pm=62; pf=66000 ;;   rev-h) od=150; of=70; bk=35; pm=131; pf=136000 ;;
  fprep-s) od=128; of=126; bk=28; pm=60; pf=64000 ;; fprep-h) od=248; of=246; bk=38; pm=130; pf=134000 ;;
  frev-s) od=95; of=48; bk=25; pm=62; pf=66200 ;;   frev-h) od=140; of=70; bk=35; pm=131; pf=136400 ;;
  revi-s) od=130; of=60; bk=25; pm=62; pf=66000 ;;  revi-h) od=190; of=80; bk=35; pm=131; pf=136000 ;;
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
# One slow call in one preparation (open 12: the garbage collector, as on the A12): reported, and the kind is not marked.
outlier=; [ -f "$FAKE/outlier" ] && outlier=$(cat "$FAKE/outlier")
for ((i = 1; i <= n; i++)); do
  j=$((i % 3 * 2))
  extra=
  case "$x" in *mainlog*) extra=",\"n_mainMsgs\":3,\"n_mainBusyUs\":9100,\"n_mainMaxUs\":6000,\"n_mainFrameUs\":9000" ;; esac
  landed=0
  case "$arm" in
    nat | natf | ret) at=; live=0 ;;
    *)
      # What the entry was at the tap, and whether the container revealed: a fresh arm is prepared, a parked arm rebinds after the first.
      case "$arm" in
        fprep | fprepf) at=2; live=0 ;;
        frev | frevf) at=2; live=1 ;;
        prep) at=2; live=0; [ "$i" -gt 1 ] && at=3 ;;
        rev) at=2; live=1; [ "$i" -gt 1 ] && at=3 ;;
        # The idle arm's aimed tap: every other open meets a preparation. The guest handles the click AFTER the call, so the entry
        # reads complete (at 2) and the container, which had not got it yet, skipped the reveal (notPrepared): the dry run's pattern.
        revi) if [ $((i % 2)) = 0 ]; then at=2; live=0; landed=1; else at=2; live=1; fi ;;
      esac
      [ "$bench" = navprep ] && [ "$arm" = rev ] && { at=2; live=1; }
      ts=0; tsms=0; mk=0; pc1=
      # The rule: two preparations in a row with a slow call mark the kind (the second one finished, so open 2 still has its entry).
      if [ "$tooslow" = "$arm-$size" ]; then
        ts=1; tsms=262
        [ "$i" -gt 1 ] && { ts=2; mk=1; }
        [ "$i" -gt 2 ] && { at=0; live=0; }
      fi
      if [ "$outlier" = "$arm-$size" ] && [ "$i" -ge 12 ]; then
        ts=1; tsms=265
        [ "$i" = 12 ] && pc1=",\"n_pcm1\":265"
      fi
      if [ "$fallback" = "$arm-$size" ]; then at=0; live=0; fi
      hnp=0; [ "$at" = 0 ] && [ "$live" = 0 ] && hnp=1
      [ "$landed" = 1 ] && hnp=1
      case "$arm" in prep | fprep | fprepf) hnp=0 ;; esac
      pmx=$((pm + j)); [ "$tooslow" = "$arm-$size" ] && [ "$i" -le 2 ] && pmx=262
      bd=0; [ "$at" -ge 2 ] && bd=1
      extra="$extra,\"n_atTap\":$at,\"n_bound\":$bd,\"n_tooSlow\":$ts,\"n_tooSlowMs\":$tsms,\"n_tooSlowMarked\":$mk,\"n_prepCalls\":2,\"n_prepMaxMs\":$pmx,\"n_pcm0\":$pmx$pc1,\"n_prepSumMs\":$((pm + j + 10)),\"n_prepOver100\":0,\"n_parked\":$parked,\"n_disposed\":0,\"n_leaked\":0,\"n_dropped\":0"
      # The window (every frame between the last back's data and the tap) and B1's call + emit PER CALL: the frame that held each call.
      extra="$extra,\"n_pfFrames\":4,\"n_pfMaxUs\":$((pf + j * 100)),\"n_pfOver100\":0,\"n_pfOver200\":0"
      extra="$extra,\"n_cfCalls\":2,\"n_cfFound\":2,\"n_cfMissing\":0,\"n_cfBelow\":0,\"n_cfMaxUs\":$((pf + j * 100)),\"n_landed\":$landed"
      case "$arm" in prep | fprep | fprepf) ;; *) extra="$extra,\"n_hLive\":$live,\"n_hDeclined\":0,\"n_hSkipped\":$hnp,\"n_hNotPrepared\":$hnp,\"n_hTimeout\":0" ;; esac
      ;;
  esac
  # The host's times are microseconds from the UP on one clock (drawnUs, drawnEndUs, destUs, destEndUs); a back has no destination.
  hostt="\"drawnUs\":$(((od + j - 3) * 1000)),\"drawnEndUs\":$(((od + j) * 1000)),\"destUs\":$(((of + j - 2) * 1000)),\"destEndUs\":$(((of + j) * 1000))"
  # What a core back says besides: the open before it (kind arms), and what the guest did after the back's own frame: the popped
  # shell, 90 ms simple and 140 heavy, when an entry was parked; a frame of 1 ms when nothing was.
  backx=
  case "$arm" in
    nat | natf) ;;
    *)
      af=1000; ae=0
      if [ -n "$at" ]; then
        backx=",\"n_atTapBack\":$at"
        [ "$at" -ge 2 ] && { af=90000; [ "$size" = h ] && af=140000; ae=$((af + 30000)); }
      fi
      backx="$backx,\"n_afterOwnUs\":20000,\"n_afterFrames\":2,\"n_afterMaxUs\":$af,\"n_afterSumUs\":$((af + 1000)),\"n_afterEndUs\":$ae"
      ;;
  esac
  case "$bench" in
    nav | browse | sysback | sysretap)
      put "{\"form\":\"$form\",\"bench\":\"open\",\"i\":$i,\"seq\":$((100000 + 2 * i - 1)),\"x\":\"$x\",\"click\":3,\"inTree\":$((od + j - 4)),$hostt,\"n_hz10\":600$extra}"
      if [ "$bench" = browse ]; then
        parked=$((parked + 1))
        [ "$size" = h ] && [ $i -le 2 ] && parked=$((parked - 1))
      fi
      if [ "$bench" = sysretap ]; then
        # The back with no pause is logged at once (no n_after*), then the quick re-tap: a kind arm binds the kept entry. With
        # `retapdrop` its even laps drop it and compose inline, as retainhost does: what the kit must FAIL on.
        put "{\"form\":\"$form\",\"bench\":\"back\",\"i\":$i,\"x\":\"$x\",\"drawnUs\":$(((bk + j - 1) * 1000)),\"drawnEndUs\":$(((bk + j) * 1000))${at:+,\"n_atTapBack\":$at}}"
        rd=$od; cl=3; ri=
        if [ -n "$at" ]; then
          cl=30; ri=",\"n_atTap\":3,\"n_tooSlow\":0,\"n_tooSlowMarked\":0,\"n_prepCalls\":0,\"n_prepMaxMs\":0"
          if [ -f "$FAKE/retapdrop" ] && [ $((i % 2)) = 0 ]; then
            rd=140; ri="$ri,\"n_bound\":0,\"n_landedInPrep\":1"
          else
            ri="$ri,\"n_bound\":1"
          fi
        fi
        put "{\"form\":\"$form\",\"bench\":\"open-re\",\"i\":$i,\"x\":\"$x\",\"click\":$cl,\"drawnUs\":$(((rd + j - 1) * 1000)),\"drawnEndUs\":$(((rd + j) * 1000)),\"destUs\":$(((rd + j - 1) * 1000)),\"destEndUs\":$(((rd + j) * 1000)),\"n_hz10\":600$ri}"
      fi
      put "{\"form\":\"$form\",\"bench\":\"back\",\"i\":$i,\"seq\":$((100000 + 2 * i)),\"x\":\"$x\",\"drawnUs\":$(((bk + j - 1) * 1000)),\"drawnEndUs\":$(((bk + j + lo) * 1000))$backx}"
      case "$x" in *mainlog*) put "{\"form\":\"$form\",\"bench\":\"mainlog\",\"step\":\"open\",\"i\":$i,\"maxName\":\"Choreographer\$FrameDisplayEventReceiver\",\"frameName\":\"Choreographer\",\"top\":\"Choreographer:9.1;Zipline:2.0\"}" ;; esac
      ;;
    navprep)
      # The open-prep step: the baseline (ret) is inline; a landed tap (the idle arm's every other open) waits for the call.
      cl=3; aim=",\"n_aimed\":1"
      if [ "$landed" = 1 ]; then cl=45; aim="$aim,\"n_downInPrep\":1,\"n_upInPrep\":1,\"n_upLeftUs\":28000"; fi
      put "{\"form\":\"$form\",\"bench\":\"reload\",\"i\":$i,\"drawnUs\":90000,\"drawnEndUs\":92000,\"x\":\"$x\"}"
      put "{\"form\":\"$form\",\"bench\":\"open-prep\",\"i\":$i,\"seq\":$((100000 + 2 * i - 1)),\"x\":\"$x\",\"click\":$cl,$hostt,\"n_hz10\":600$aim$extra}"
      put "{\"form\":\"$form\",\"bench\":\"back\",\"i\":$i,\"x\":\"$x\",\"drawnUs\":$(((bk + j) * 1000)),\"drawnEndUs\":$(((bk + j) * 1000))}"
      ;;
  esac
done
if [ "$bench" = browse ]; then
  put "{\"form\":\"$form\",\"bench\":\"open\",\"i\":$((n + 1)),\"x\":\"$x\",\"drawnUs\":$((od * 1000)),\"drawnEndUs\":$((od * 1000)),\"destUs\":$((of * 1000)),\"destEndUs\":$((of * 1000)),\"n_atTap\":3,\"n_hLive\":1,\"n_hDeclined\":0,\"n_hSkipped\":0,\"n_hNotPrepared\":0,\"n_hTimeout\":0,\"n_prepCalls\":0,\"n_prepMaxMs\":0,\"n_parked\":$parked,\"n_disposed\":$((n - parked)),\"n_leaked\":0,\"n_dropped\":2}"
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
STAGES7="quick back retap prep fetch browse frame"
grep -qxF 'STAGES="quick back prep fetch browse"' "$KIT/run.sh" || fail "run.sh's default stage list is not quick back prep fetch browse"
for s in $STAGES7 nodefn; do grep -qE "^    $s\)" "$KIT/run.sh" || fail "run.sh has no case for stage $s"; done
P="$WORK/default"
newphone "$P"
mkdir -p "$P/d/out"
for s in $STAGES7; do
  newphone "$WORK/st-$s"
  # The back stage's phone has a launch-to-launch spread of 10 ms (an indistinguishable pair); the fallback and too-slow scenarios
  # are one arm each: a fresh reveal that finds nothing prepared (fetch, simple) and a heavy kind the production rule marks too slow.
  [ "$s" = back ] && echo 10 > "$WORK/st-$s/fake/jit"
  [ "$s" = fetch ] && echo frevf-s > "$WORK/st-$s/fake/fallback"
  [ "$s" = quick ] && echo frev-h > "$WORK/st-$s/fake/tooslow"
  [ "$s" = quick ] && echo fprep-s > "$WORK/st-$s/fake/outlier"
  ( runkit "$WORK/st-$s" -- "$s" ) &
done
wait
: > "$P/d/out/run.log"
for s in $STAGES7; do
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
# 70 launches in the default stages (the ceiling is 80), and 4 in `frame` and 12 in `retap`, which are not in the default.
expect_count "launches" "$P/calls.txt" "am start" 86
expect_count "retap starts" "$OUT/retap.txt" '"b5":"start"' 12
n_default=$(( $(count "$OUT/quick.txt" '"b5":"start"') + $(count "$OUT/back.txt" '"b5":"start"') + $(count "$OUT/prep.txt" '"b5":"start"') + $(count "$OUT/fetch.txt" '"b5":"start"') + $(count "$OUT/browse.txt" '"b5":"start"') ))
[ "$n_default" -le 80 ] && [ "$n_default" = 70 ] || fail "the default stages run $n_default launches, expected 70 (at most 80)"
expect_count "quick starts" "$OUT/quick.txt" '"b5":"start"' 30
expect_count "back starts" "$OUT/back.txt" '"b5":"start"' 18
expect_count "prep starts" "$OUT/prep.txt" '"b5":"start"' 8
if grep -q -E -- '--es x core,prepkind,reveal,noripple.* --es bench navprep|bench navprep.*--es x core,prepkind,reveal,noripple' "$P/calls.txt"; then fail "the no-gate rev arm is back in the B-3 stage (it landed 2 of 33 taps in the second dry run)"; fi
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
  "--es x core,retainhost,noripple --es bench sysretap --ei n 12 --ei warmup 3" \
  "--es x core,prepkind,reveal,noripple --es bench sysretap --ei n 12 --ei warmup 3" \
  "--es x nat,detailfetch,noripple --es bench nav" \
  "--es x core,prepkind,fresh,detailfetch,noripple,heavy --es bench nav" \
  "--es x core,prepkind,reveal,fresh,detailfetch,noripple --es bench nav" \
  "--es x core,retainhost,noripple --es bench navprep --ei n 12 --ei warmup 3" \
  "--es x core,prepkind,reveal,idle,noripple --es bench navprep --ei n 12 --ei warmup 3 --ei landtarget 6 --ei lapcap 36" \
  "--es x core,prepkind,reveal,idle,noripple,heavy --es bench navprep --ei n 12 --ei warmup 3 --ei landtarget 6 --ei lapcap 36" \
  "--es x core,prepkind,reveal,noripple --es bench browse --ei n 24" \
  "--es x core,prepkind,reveal,noripple,mainlog --es bench nav" \
  "--es x core,retainhost,noripple,mainlog,heavy --es bench nav"
if grep -E -- "--es form native .*--es x core" "$P/calls.txt" > /dev/null; then fail "a native launch carries core"; fi
if grep -E -- "--es form guest .*--es x nat," "$P/calls.txt" > /dev/null; then fail "a guest launch carries nat"; fi
# `backpause` only on the fresh arms; `idle` only on the production gate row; `fresh` never on a parked arm.
if grep -E -- "backpause" "$P/calls.txt" | grep -v -E -- 'fresh' > /dev/null; then fail "backpause on an arm that is not fresh"; fi
if grep -E -- "--es x [^ ]*idle" "$P/calls.txt" | grep -v -E -- 'bench navprep' > /dev/null; then fail "idle outside the prep stage"; fi
# B-3's tap is AIMED from the guest's frames: no delay is guessed anywhere, and only a kind arm laps past n for a target.
if grep -q -- "prepdelay" "$P/calls.txt" "$KIT/run.sh"; then fail "a prepdelay is still in the kit: B-3's tap must be aimed, not delayed"; fi
if grep -E -- "landtarget" "$P/calls.txt" | grep -v -E -- 'prepkind' > /dev/null; then fail "a lap target on an arm with no preparation"; fi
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
# B-2: the heavy kind is TOO SLOW in the quick phone (two preparations of 262 ms): its post-warm opens are inline, so B-2 is NOT MEASURED, with the mix.
line "B-2 too slow" "$A" '^B-2 .*heavy open, tap to data drawn, frame end .* NOT MEASURED +frev: 0 of 85 opens were revealed \(inline-tooslow 85\)'
line "TOOSLOW" "$A" '^TOOSLOW quick frev h .*in 5 of 5 launches the production rule marked the kind too slow, after 2 slow call\(s\) \(a call over twice the 100 ms limit; the longest 262\.0 ms, first seen at open 2; the rule is the build s own.*A user then gets an ordinary open'
expect "TOOSLOW says it is an answer" "$A" "This is an answer, not a fault of the kit" "B-9 and B-10 say NOT MEASURED for it"
line "OPENS too slow" "$A" '^OPENS +quick +frev +h .*inline-tooslow 85'
# One slow call is not a mark (the A12's simple kind: one of 257 ms before open 12 in every launch, prepared to the end): it has a line of
# its own, and no TOOSLOW line says that the kind was marked.
line "a slow call that marked nothing" "$A" '^SLOW +quick fprep s -: 5 call\(s\) over 200 ms in 5 of 5 launches \(open:ms 12:265 12:265 12:265 12:265 12:265\); the kind was marked too slow in 0'
line "a slow call that marked the kind" "$A" '^SLOW +quick frev h -: 10 call\(s\) over 200 ms in 5 of 5 launches .*; the kind was marked too slow in 5'
absent "a slow call is not a mark" "$A" "TOOSLOW quick fprep s"
line "OPENS after a slow call" "$A" '^OPENS +quick +fprep +s .* prepared 85$'
# The parked rebinds are reported beside, under their own name: the back stage's rev arm (parked 33 of 33 post-warm opens... 9 per launch x 3).
line "OPENS parked" "$A" '^OPENS +back +rev +s .*parked 27'
line "B-1 parked reference" "$A" 'for reference, p50 ms \(opens\): native 42\.0 \(85\), fresh prepared, no reveal 130\.0 \(85\), PARKED rebinds \(rev\) [0-9.]+ \(27\)'
# B-1r: the DESTINATION's first draw END over native (frev-s 48 - nat-s 40 = 8): MET; the draw end, not the frame presented; and in frames.
line "B-1r" "$A" '^B-1r .*destination first draw end over native \(frev, revealed; draw end, not presented\) +8\.0 +limit 16\.7 +MET'
expect "B-1r frames" "$A" "first draws in frames (end): native 2.52, reveal 3.00, difference 0.48 frame(s); one frame = 16.7 ms"
line "B-2r too slow" "$A" '^B-2r .*heavy: destination first draw end over native .* NOT MEASURED'
# B-1f: a FALLBACK open (nothing prepared) is not a reveal: frevf-s has 0 revealed opens, so B-1f simple is NOT MEASURED; heavy is measured.
line "B-1f fallback" "$A" '^B-1f .*simple: destination first draw end over native,detailfetch \(frevf, revealed\).* NOT MEASURED +frevf: 0 of 18 opens were revealed \(inline-none 18\)'
line "OPENS fallback" "$A" '^OPENS +fetch +frevf +s .*inline-none 18'
line "B-1f heavy first" "$A" '^B-1f .*heavy: destination first draw end over native,detailfetch \(frevf, revealed\) +12\.0 +limit 16\.7 +MET'
line "B-1f heavy data" "$A" '^B-1f .*heavy: data drawn end over native,detailfetch \(frevf, revealed\) +120\.0 +limit 100 +MISSED'
# B-3: the tap is AIMED (no delay); only the opens the host saw meet a preparation (every other open of the idle arm: the guest read
# the entry complete at the click, the container had skipped the reveal, notPrepared: the dry run's pattern); production = the idle
# gate row, judged; no gate reported; the wait shown.
line "B-3 production" "$A" '^B-3 .*simple: PRODUCTION gate \(idle \+ signals\), tap aimed at a preparation, landed, minus none +-10\.0 +limit 0 +MET'
line "B-3 landed count" "$A" 'landed 10 of 18 opens in 2 launch\(es\), the other opens of this row: revealed 8, landed 10'
line "B-3 wait" "$A" 'the guest was busy 28\.0 ms after the UP \(landed opens, median\); click minus tap 45\.0 ms landed against 3\.0 ms without preparation'
line "B-3 no gate is not run" "$A" '^B-3 .*simple: no gate \(reported\), tap aimed at a preparation, landed, minus none.* NOT MEASURED +the kit does not run the no-gate arm'
# B-4: through the system back (the back stage's phone has a 10 ms launch spread, the difference -5 ms is inside it): NOT DISTINGUISHABLE.
line "B-4" "$A" '^B-4 .*simple: back that parks an entry \(system back\), rev minus retainhost'
expect "B-4 spread" "$A" "NOT DISTINGUISHABLE" "launches per arm settle it" "min"
# The work a back moved out of its own frame, and a row tapped as soon as the list is drawn (the fake binds the kept entry every time).
line "AFTER" "$A" '^AFTER +simple rev *: the guest after the back s own frame \(20\.0 ms\): longest frame p50 90\.0 ms .*all of them 91\.0 ms, the last frame of 8 ms or more ends 120\.0 ms after the UP \(27 of 27 backs have one; 3 launches\)'
line "AFTER heavy" "$A" '^AFTER +heavy rev *: .*longest frame p50 140\.0 ms'
line "AFTER ret" "$A" '^AFTER +simple ret *: .*longest frame p50 1\.0 ms .*\(0 of 27 backs have one; 3 launches\)'
line "OPENS retap" "$A" '^OPENS +retap +rev +s re-tap +parked 18$'
line "RETAP" "$A" '^RETAP +simple rev *: tap to data drawn, frame end, 102\.0 ms \(launch medians [0-9. ]+; 18 taps, 2 launches\); minus retainhost s re-tap \(142\.0 ms\) -40\.0 ms +reported'
line "RETAP split" "$A" 'the kept entry was bound on 18 of 18 taps \(102\.0 ms; an ordinary tap later on: 102\.0 ms\), dropped at the tap on 0 \(- ms\); the tap waited 30\.0 ms for the guest, retainhost s 3\.0 ms'
# The verdict of the stage: every quick re-tap (all laps) and every open after warm-up binds the kept entry, or the line FAILS.
for sz in simple heavy; do for a in prep rev; do
  line "RETAP verdict" "$A" "^RETAP +$sz $a *: the kept entry was bound on 24 of 24 re-taps and on 18 of 18 opens after warm-up +MET"
done; done
absent "RETAP verdict" "$A" "!! RETAP"
# A phone that drops the kept entry at every second quick tap (what #589 first did on the A12): MISSED, and loud.
RD="$WORK/retap-drop"
newphone "$RD"
: > "$RD/fake/retapdrop"
runkit "$RD" -- retap
[ "$(cat "$RD/rc.txt")" = 0 ] || fail "the retap stage of a phone that drops: run.sh exited $(cat "$RD/rc.txt")"
RA="$RD/d/out/analysis.txt"
line "OPENS retap, dropped" "$RA" '^OPENS +retap +rev +s re-tap +parked 8, dropped 10'
line "RETAP split, dropped" "$RA" 'the kept entry was bound on 8 of 18 taps \(103\.0 ms; an ordinary tap later on: 102\.0 ms\), dropped at the tap on 10 \(142\.0 ms\)'
line "RETAP verdict, dropped" "$RA" '^RETAP +simple rev *: the kept entry was bound on 12 of 24 re-taps and on 18 of 18 opens after warm-up +MISSED'
line "RETAP verdict, dropped, loud" "$RA" '^!! RETAP simple rev: MISSED'
# B-9, B-10, B-5, B-7, B-8.
line "B-9 simple" "$A" '^B-9 .*simple.* 100\.0% +limit 95% +MET +\(24 pops; parked 24, disposed 0'
line "B-9 heavy" "$A" '^B-9 .*heavy.* 91\.7% +limit 95% +MISSED'
line "B-10" "$A" '^B-10 .*simple: no revealTimeout, no cancelTimeout, no decline .* MET +\(25 opens: live 25, declined 0, timeouts 0, skipped notPrepared 0 of 0 skipped\)'
for g in B-5 B-7 B-8; do grep -E "^$g .*NOT MEASURED" "$A" > /dev/null || fail "$g is not NOT MEASURED"; done
# The 100 ms: call + emit in tenths of a ms, the number of calls, the cold first call and each heavy call on their own lines.
line "100ms calls" "$A" '^100ms +simple: calls reported [0-9]+ \(frame found for [0-9]+, none for 0\); call only > 100 ms: 0; the window frames between a back or reload and the tap: [0-9]+ \(> 100 ms: 0, > 200 ms: 0\)'
line "100ms simple call+emit" "$A" '^100ms +simple: call \+ emit, p90 of an open s largest call frame, every launch +66\.6 +limit 100 +MET'
line "100ms heavy call+emit" "$A" '^100ms +heavy: call \+ emit, p90 of an open s largest call frame, every launch +13[0-9]\.[0-9] +limit 100 +MISSED'
# The kit's own check on this output: every relation holds, so the verdicts above are printed.
expect "sanity" "$A" "== sanity (relations the kit asserts" "SANE   (no relation is broken)" "SANE   100ms simple: 400 of 400 preparation calls found in the host s frame log"
absent "sanity" "$A" "KIT FAULT"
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
ls "$P2/d/out" | grepq -q '^browse.txt.before-' || fail "--continue did not move browse.txt aside: $(ls "$P2/d/out")"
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
  # The times are microseconds from the UP (the kit's one clock): the data's draw and the destination's first draw, start and end.
  awk -v i="$2" -v d="$3" -v f="$4" -v at="${5:-2}" -v live="${6:-1}" 'BEGIN {
    printf "1796432885998 {\"form\":\"guest\",\"bench\":\"open\",\"i\":%d,\"seq\":%d,\"x\":\"core\",\"drawnUs\":%d,\"drawnEndUs\":%d,\"destUs\":%d,\"destEndUs\":%d,\"n_atTap\":%s,\"n_hLive\":%s,\"n_tooSlow\":0}\n", \
      i, 100000 + i, d * 1000 - 1000, d * 1000, f * 1000 - 1000, f * 1000, at, live }' >> "$1"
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
line "B-1r without native" "$B/analysis.txt" '^B-1r .*destination first draw end over native.* NOT MEASURED +no destEndUs on one side'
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
# B-4 asks about the backs that PARK an entry: a fast back after an inline open (n_atTapBack 0 or 1) never enters it, and backs that do
# not say what was open before them (an older build) are not judged at all.
back4() { # back4 <dir> <n_atTapBack field of the kept backs> <of the others>
  mkdir -p "$1"
  local l i
  for l in 1 2; do
    mkstart back ret s sysback "" 2026-12-22 "$1/back.txt"
    for i in 4 5 6 7; do printf '1796432885998 {"form":"guest","bench":"back","i":%s,"drawnUs":79000,"drawnEndUs":80000}\n' "$i" >> "$1/back.txt"; done
    mkstart back rev s sysback "" 2026-12-22 "$1/back.txt"
    for i in 4 5 6; do printf '1796432885998 {"form":"guest","bench":"back","i":%s,"drawnUs":39000,"drawnEndUs":40000%s}\n' "$i" "$3" >> "$1/back.txt"; done
    for i in 7 8; do printf '1796432885998 {"form":"guest","bench":"back","i":%s,"drawnUs":119000,"drawnEndUs":120000%s}\n' "$i" "$2" >> "$1/back.txt"; done
  done
  analyse "$1"
}
back4 "$WORK/back-mixed" ',"n_atTapBack":3' ',"n_atTapBack":0'
line "B-4 on the backs that park" "$WORK/back-mixed/analysis.txt" '^B-4 .*simple: back that parks an entry \(system back\), rev minus retainhost +40\.0 +limit 0 +MISSED'
back4 "$WORK/back-inline" ',"n_atTapBack":1' ',"n_atTapBack":0'
line "B-4 with no park" "$WORK/back-inline/analysis.txt" '^B-4 .*rev minus retainhost.* NOT MEASURED +none of the 10 backs parked an entry .*the opens before them were inline'
back4 "$WORK/back-old" '' ''
line "B-4 of an older build" "$WORK/back-old/analysis.txt" '^B-4 .*rev minus retainhost.* NOT MEASURED +none of the 10 backs parked an entry .*an older build'
# A draw start is never a frame end, and a millisecond line is not on the kit's clock: opens with the older `drawn` and `firstDraw` and
# no microseconds are a KIT FAULT, with no verdict and no number.
B6="$WORK/nodrawnend"
mkdir -p "$B6"
mkstart quick frev s nav "" 2026-12-22 "$B6/quick.txt"
for i in 4 5 6 7 8; do printf '1796432885998 {"form":"guest","bench":"open","i":%s,"drawn":60,"firstDraw":40,"n_atTap":2,"n_hLive":1}\n' "$i" >> "$B6/quick.txt"; done
analyse "$B6"
expect "no microseconds" "$B6/analysis.txt" "KIT FAULT quick frev s: 5 of 5 post-warm opens carry no destination first draw" "OLD firstDraw, which is ANY draw" "carry no drawnUs/drawnEndUs"
absent "no microseconds, no verdict" "$B6/analysis.txt" "limit 100"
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

# --- 6b. the emulator dry run's OWN output (2026-12-22, 60 Hz, N=6), replayed: the old kit's output is a KIT FAULT now ---------------------
# scripts/fixtures/nf5-b5-dryrun/ holds the dry run's quick stage whole, one launch of the idle arm (the heavy kind, 300 ms) and the first
# launches of the back stage, as the OLD kit wrote them: no serial in them. Its faults, read by the relations of analyse.sh:
#   - `firstDraw` was ANY draw after the UP (the dry run read 4 ms for a prepared open whose data came at 53, and the same for every back);
#   - the 100 ms windows lost the frames that held the calls (24 calls reported, 8 frames, "call + emit 0.0" and a MET);
#   - a back row carried a "first draw".
FX="$ROOT/scripts/fixtures/nf5-b5-dryrun"
DR="$WORK/dryrun-old"
mkdir -p "$DR"
for f in quick.txt prep.txt back.txt run.log; do
  [ -s "$FX/$f" ] || fail "the dry run's fixture $f is missing"
  cp "$FX/$f" "$DR/"
done
if grep -q -i -E 'emulator-[0-9]|serial|ANDROID_SERIAL' "$FX"/*; then fail "a fixture carries a serial"; fi
analyse "$DR"
AD="$DR/analysis.txt"
expect "the dry run: first draw is any draw" "$AD" \
  "KIT FAULT quick fprep s: 3 of 3 post-warm opens carry no destination first draw (destUs, destEndUs); these lines carry the OLD firstDraw, which is ANY draw of the window after the UP" \
  "KIT FAULT quick frev s: 3 of 3 post-warm opens carry no destination first draw" \
  "KIT FAULT quick nat s: 3 of 3 post-warm opens carry no destination first draw"
line "the dry run: a back row carries a first draw" "$AD" '^KIT FAULT quick nat s back rows carry a first draw or a destination \(6 lines\)'
line "the dry run: the old windows" "$AD" '^KIT FAULT 100ms simple: [0-9]+ preparation calls were reported and the host s log has no call-to-frame lookup'
expect "the dry run: no verdicts" "$AD" "!! KIT FAULT:" "there are NO VERDICTS" "NOT PRINTED (KIT FAULT above: no verdicts on this output)"
absent "the dry run: no MET" "$AD" "    MET"
absent "the dry run: no MISSED" "$AD" "    MISSED"
# The dry run's own NUMBERS under the new field names (its draw times as microseconds, its "first draw" taken as the destination's, as
# the old kit did): the relation itself, not only the missing fields, refuses them. A prepared open that is not revealed read 4 ms for
# its first draw and 53 for its data: one frame at most is allowed between them.
AS="$WORK/dryrun-asdestination"
mkdir -p "$AS"
cp "$FX/run.log" "$AS/"
sed -E -e 's/"drawn":([0-9]+)/"drawnUs":\1000/' -e 's/"drawnEnd":([0-9]+)/"drawnEndUs":\1000/' -e 's/"firstDraw":([0-9]+)/"destUs":\1000/' -e 's/"firstDrawEnd":([0-9]+)/"destEndUs":\1000/' "$FX/quick.txt" > "$AS/quick.txt"
analyse "$AS"
line "the dry run numbers: fprep" "$AS/analysis.txt" '^KIT FAULT quick fprep s: the destination first draws [0-9.]+ ms before its data on a prepared, unrevealed open \(median of 3 opens; must be within one frame, 16\.7 ms\)'
line "the dry run numbers: fprep heavy" "$AS/analysis.txt" '^KIT FAULT quick fprep h: the destination first draws [0-9.]+ ms before its data on a prepared, unrevealed open'
line "the dry run numbers: a back row" "$AS/analysis.txt" '^KIT FAULT quick nat s back rows carry a first draw or a destination'
absent "the dry run numbers: native is sane" "$AS/analysis.txt" "KIT FAULT quick nat s: the destination"
# The dry run's two "prepared-noreveal" opens (the idle arm, heavy, tap 300 ms: click 0 and 1, the entry complete at the click, the
# container's notPrepared skip): with the host's landing evidence (n_landed) they are LANDED taps, the B-3 case, not a reveal that failed.
expect "the dry run: the old word" "$AD" "OPENS  prep    revi   h -              revealed 7, prepared-noreveal 2"
LF="$WORK/dryrun-landed"
mkdir -p "$LF"
cp "$FX/prep.txt" "$FX/run.log" "$LF/"
sed -e '/"n_atTap":2.*"n_hNotPrepared":1/ s/"n_hz10"/"n_landed":1,"n_hz10"/' "$FX/prep.txt" > "$LF/prep.txt"
analyse "$LF"
expect "the dry run: the two are landings" "$LF/analysis.txt" "OPENS  prep    revi   h -              revealed 7, landed 2"
absent "the dry run: no prepared-noreveal once the evidence is read" "$LF/analysis.txt" "prepared-noreveal"
# Relations broken one at a time on a clean launch (frev, five opens at 100 ms with the destination at 40): each says KIT FAULT, with no verdict.
mkopenx() { # mkopenx <file> <i> <dataEndMs> <destEndMs> <extra json fields, with a leading comma or empty>
  printf '1796432885998 {"form":"guest","bench":"open","i":%s,"seq":%s,"x":"core","drawnUs":%s,"drawnEndUs":%s,"destUs":%s,"destEndUs":%s,"n_atTap":2,"n_hLive":1,"n_tooSlow":0%s}\n' \
    "$2" "$((100000 + $2))" "$(($3 * 1000 - 1000))" "$(($3 * 1000))" "$(($4 * 1000 - 1000))" "$(($4 * 1000))" "${5:-}" >> "$1"
}
CALLS_OK=',"n_prepCalls":2,"n_prepMaxMs":60,"n_cfCalls":2,"n_cfFound":2,"n_cfMissing":0,"n_cfBelow":0,"n_cfMaxUs":64000'
fresh_launch() { # fresh_launch <dir> <name> <extra json>
  mkdir -p "$1"
  mkstart quick frev s nav "" 2026-12-22 "$1/quick.txt"
  for i in 1 2 3 4 5 6 7 8; do mkopenx "$1/quick.txt" "$i" 100 40 "$3"; done
}
G0="$WORK/fault-none"; fresh_launch "$G0" none "$CALLS_OK"; mkstart quick frev s nav "" 2026-12-22 "$G0/quick.txt"; for i in 1 2 3 4 5 6 7 8; do mkopenx "$G0/quick.txt" "$i" 100 40 "$CALLS_OK"; done
analyse "$G0"
expect "a clean launch pair: sane" "$G0/analysis.txt" "SANE   (no relation is broken)"
line "a clean launch pair: a verdict" "$G0/analysis.txt" '^B-1 .*100\.0 +limit 100 +MET'
G1="$WORK/fault-destafterdata"; fresh_launch "$G1" x "$CALLS_OK"
for i in 9 10; do mkopenx "$G1/quick.txt" "$i" 60 80 "$CALLS_OK"; done
analyse "$G1"
expect "the destination after its data" "$G1/analysis.txt" "KIT FAULT quick frev s: in 2 of 7 opens the destination s first draw ENDS AFTER the data s draw ends"
G2="$WORK/fault-callbelow"; fresh_launch "$G2" x ',"n_prepCalls":2,"n_prepMaxMs":60,"n_cfCalls":2,"n_cfFound":2,"n_cfMissing":0,"n_cfBelow":1,"n_cfMaxUs":30000'
analyse "$G2"
expect "call + emit below the call" "$G2/analysis.txt" "is SHORTER than the call alone (call + emit below the call): impossible"
G3="$WORK/fault-nocallframe"; fresh_launch "$G3" x ',"n_prepCalls":2,"n_prepMaxMs":60,"n_cfCalls":2,"n_cfFound":0,"n_cfMissing":2,"n_cfBelow":0,"n_cfMaxUs":0'
analyse "$G3"
expect "no frame holds a call" "$G3/analysis.txt" "NO frame of the host s log holds any of them"
absent "a zero is never MET" "$G3/analysis.txt" "limit 100    MET"
G4="$WORK/fault-retapart"; mkdir -p "$G4"; mkstart quick ret s nav "" 2026-12-22 "$G4/quick.txt"
for i in 1 2 3 4 5 6 7 8; do mkopenx "$G4/quick.txt" "$i" 140 100 ""; done
analyse "$G4"
expect "ret first draws apart from its data" "$G4/analysis.txt" "KIT FAULT quick ret s: the destination first draws 40.0 ms from its data on an arm that composes both in one frame"
G5="$WORK/fault-prepfar"; mkdir -p "$G5"; mkstart quick fprep s nav "" 2026-12-22 "$G5/quick.txt"
for i in 1 2 3 4 5 6 7 8; do mkopenx "$G5/quick.txt" "$i" 130 4 ""; done
analyse "$G5"
expect "a prepared open first draws far from its data" "$G5/analysis.txt" "KIT FAULT quick fprep s: the destination first draws 126.0 ms before its data on a prepared, unrevealed open"

# --- 6c. the SECOND emulator dry run (2026-12-22/23), replayed (scripts/fixtures/nf5-b5-dryrun-2: its quick stage, its frevf launches and its
# heavy browse launch): the destination probe had never run (it matched "ExtraSemantics" against the generated ExtraSemanticsImpl), so
# the revealed `frev` read its first draw equal to its data. The relation that a REVEALED open's first draw is at least 10 ms before its
# data refuses the old output; a back row still carried the last open's first draw; and the heavy kind marked too slow by one slow call.
FX2="$ROOT/scripts/fixtures/nf5-b5-dryrun-2"
D2="$WORK/dryrun-2"
mkdir -p "$D2"
for f in quick.txt fetch.txt run.log; do
  [ -s "$FX2/$f" ] || fail "the second dry run's fixture $f is missing"
  cp "$FX2/$f" "$D2/"
done
[ -s "$FX2/browse.txt" ] || fail "the second dry run's fixture browse.txt is missing"
if grep -q -i -E 'emulator-[0-9]|serial|ANDROID_SERIAL' "$FX2"/*; then fail "a fixture carries a serial"; fi
analyse "$D2"
line "dry run 2: frev s is refused" "$D2/analysis.txt" '^KIT FAULT quick frev s: in 3 of 3 REVEALED opens the destination s first draw is less than 10 ms before its data'
line "dry run 2: frev h is refused" "$D2/analysis.txt" '^KIT FAULT quick frev h: in 3 of 3 REVEALED opens the destination s first draw is less than 10 ms before its data'
line "dry run 2: back rows carried a first draw" "$D2/analysis.txt" '^KIT FAULT quick frev s back rows carry a first draw or a destination'
absent "dry run 2: the fetch arm with a shell before its data is not refused" "$D2/analysis.txt" "KIT FAULT fetch frevf s: in"
expect "dry run 2: no verdicts" "$D2/analysis.txt" "there are NO VERDICTS"
# The same launches as the fixed host writes them: a revealed open's shell first draws 20 ms before its data (the destination at 47 ms
# against the data's 67), and the back rows carry nothing. No fault, so the verdicts are printed.
G6="$WORK/fault-none-revealed"; mkdir -p "$G6"; mkstart quick frev s nav "" 2026-12-22 "$G6/quick.txt"; mkstart quick frev s nav "" 2026-12-22 "$G6/quick.txt"
for i in 1 2 3 4 5 6 7 8; do mkopenx "$G6/quick.txt" "$i" 67 47 "$CALLS_OK"; done
analyse "$G6"
absent "a revealed open with its shell 20 ms before the data" "$G6/analysis.txt" "REVEALED opens"
# One slow call marked the heavy kind in the browsing script: the TOOSLOW line says after how many slow calls, and B-9 and B-10 are NOT
# MEASURED for it (the dry run's back rows are stripped of their stale first draw so that the output is not refused for that).
TS="$WORK/dryrun-2-tooslow"
mkdir -p "$TS"
cp "$FX2/run.log" "$TS/"
sed -E -e 's/"destUs":-[0-9]+,"destEndUs":-[0-9]+,//' "$FX2/browse.txt" > "$TS/browse.txt"
analyse "$TS"
line "too slow: the rule it found" "$TS/analysis.txt" '^TOOSLOW browse rev h .*marked the kind too slow, after [0-9]+ slow call\(s\) \(a call over twice the 100 ms limit; the longest [0-9.]+ ms, first seen at open [0-9]+'
line "too slow: B-9 is not measured" "$TS/analysis.txt" '^B-9 .*heavy.*NOT MEASURED.*marked the kind too slow'
line "too slow: B-10 is not measured" "$TS/analysis.txt" '^B-10 .*heavy.*NOT MEASURED.*marked the kind too slow'

# --- 6d. the A12's own quick re-taps of 2026-12-24, replayed (scripts/fixtures/nf5-b5-a12-retap: launch 1 of `ret` and of `rev`, simple).
# dropped.txt: #589 before its fix. The first re-tap dropped the kept entry (in the warm-up laps) and nothing was prepared again, so the
# table said `inline-none` and no line failed. bound.txt: the same kit with the keliver-nav before #589, every tap bound. Both are from a
# build that writes neither n_bound nor n_tooSlowMarked: the verdict is read from the words.
FX3="$ROOT/scripts/fixtures/nf5-b5-a12-retap"
for f in dropped bound; do
  [ -s "$FX3/$f.txt" ] || fail "the A12's fixture $f.txt is missing"
  mkdir -p "$WORK/a12-$f"
  cp "$FX3/$f.txt" "$WORK/a12-$f/retap.txt"
  analyse "$WORK/a12-$f"
done
if grep -q -i -E 'emulator-[0-9]|serial|ANDROID_SERIAL' "$FX3"/*; then fail "a fixture carries a serial"; fi
line "A12, dropped: the verdict" "$WORK/a12-dropped/analysis.txt" '^RETAP +simple rev *: the kept entry was bound on 0 of 12 re-taps and on 0 of 9 opens after warm-up +MISSED'
line "A12, dropped: loud" "$WORK/a12-dropped/analysis.txt" '^!! RETAP simple rev: MISSED'
line "A12, bound: the verdict" "$WORK/a12-bound/analysis.txt" '^RETAP +simple rev *: the kept entry was bound on 12 of 12 re-taps and on 9 of 9 opens after warm-up +MET'

# --- 7. every field analyse.sh reads exists in a source that writes it ------------------------------------------------------------
# A renamed field must fail here: awk would read "-" and print NOT MEASURED or, for a counter, 0.
SRC=("$ROOT/sample" "$KIT/run.sh")
fields=$(grep -oE '(num|str)\(line, "[A-Za-z0-9_]+"\)|"n_[A-Za-z0-9]+"' "$KIT/analyse.sh" | grep -oE '"[A-Za-z0-9_]+"' | sort -u)
nf=0
for q in $fields; do
  nf=$((nf + 1))
  bare=${q//\"/}
  # `n_pcm` is a prefix: analyse.sh reads n_pcm0..7 in a loop, the guest writes "n_pcm$k" (CoreThreewayApp.kt).
  if [ "$bare" = n_pcm ] && grep -rqF --include='*.kt' -e '"n_pcm$k"' "${SRC[0]}"; then continue; fi
  # The writers: the bench host and the guests (Kotlin string literals), or run.sh (escaped quotes in its echo lines).
  # (the host's own times are written as `u_<name>` marks and leave the line as `<name>`, microseconds from the UP: ThreewayActivity.result)
  if ! grep -rqF --include='*.kt' -e "$q" "${SRC[0]}" && ! grep -rqF --include='*.kt' -e "\"u_$bare\"" "${SRC[0]}" && ! grep -qF -e "\\\"$bare\\\"" "${SRC[1]}"; then
    fail "analyse.sh reads $q, which no source writes (sample/**/*.kt, run.sh)"
  fi
done
[ "$nf" -ge 30 ] || fail "the field scan found only $nf fields: its pattern is stale"

if [ "$fails" -gt 0 ]; then
  echo "$NAME: $fails failure(s); inputs and outputs are in $WORK" >&2
  exit 1
fi
echo "$NAME: all checks passed (inputs and outputs in $WORK)"
