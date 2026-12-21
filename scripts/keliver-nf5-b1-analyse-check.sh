#!/usr/bin/env bash
#
# keliver-nf5-b1-analyse-check — the self-test of NF5 B1's A12 tables for the sectioned heavy shell, the
# bind, the tap's cheap form and the animated-values arm, and of run.sh's rule that a run never mixes with an
# earlier one (docs/nf5-b1/analyse.sh and run.sh; docs/nf5-b1/README.md, "The A12 kit's sectioned heavy shell
# and the animated-values arm" and "Review round"). No device and no build:
#
#   bash scripts/keliver-nf5-b1-analyse-check.sh
#
# Feeds analyse.sh hand-written results files that hold ONLY the new stages (the kit's `"b1":"calls"`,
# `"b1":"fresh"`, `"b1":"bind"` and `"b1":"anim"` lines) and compares what it prints with the rules:
#   - the sections verdict is the largest call + emit's p90 against BUDGET in every launch: exactly AT 100 is
#     `sections-fit`, 100.01 is `sections-over`; BUDGET=60 flips the first; the call alone under the bar but
#     call + emit over it is `sections-over`;
#   - the bind's verdict is the largest step's p90 against BUDGET (`steps-fit`/`steps-over`);
#   - the tap's cheap form prints the sectioned total against the plain one's;
#   - the animated verdict is the worst launch's (animated minus plain) per N against the HEADROOM (2.6 ms for
#     the simple kind): +2.00 ms is ok, +4.00 ms OVER, +2.60 exactly is ok, HEADROOM=1 flips; N = 0 is the
#     noise floor; the heavy kind has NO verdict, only the differences;
#   - an error line gives NO VERDICT and counts in `FAILED lines`, never a pass;
#   - results of different days (or one undated next to a dated one) are reported with `!!`; one day is not;
#   - run.sh's `aside`: an existing out/ is moved to out-<its newest file's date>/ (never the folder's own date, nor
#     the dates inside run.log, nor today's; never deleted), a second move the same
#     day gets a suffix, an empty or missing out/ is left alone, and the old format's START line (no date)
#     still gives a dated or "undated-" name;
#   - the checked-in shells and heavy results (docs/nf5-b1/results-a12) still print what they printed on the
#     phone's sh (the old stages are unchanged), apart from the new date lines.
# Exits non-zero on any difference. The inputs and outputs are in build/keliver-nf5-b1-analyse-check/.
set -euo pipefail
NAME=keliver-nf5-b1-analyse-check
ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd -P)"
ANALYSE="$ROOT/docs/nf5-b1/analyse.sh"
RUNSH="$ROOT/docs/nf5-b1/run.sh"
WORK="$ROOT/build/$NAME"
rm -rf "$WORK"
mkdir -p "$WORK"
fails=0

# start <file> <date>: a launch's start line (run.sh writes it).
start() {
  printf '{"b1":"start","arm":"x","launch":1,"date":"%s","time":"03:56:01"}\n' "$2" >> "$1"
}

# stats <prefix> <median> <p90> <max>: "<prefix>MedianMs":…,"<prefix>P90Ms":…,"<prefix>MaxMs":…
stats() { printf '"%sMedianMs":%s,"%sP90Ms":%s,"%sMaxMs":%s' "$1" "$2" "$1" "$3" "$1" "$4"; }

# calls <file> <p90 of the largest call + emit> [<p90 of the largest call alone>]: one `"b1":"calls"` line with 7 calls
# (the skeleton, six sections), each with a call, an emit and their total.
calls() {
  local file="$1" p90="$2" callp90="${3:-60}" per="" i med=50
  for i in 1 2 3 4 5 6 7; do
    per="$per${per:+,}{\"call\":$i,$(stats call $((med + i)).5 $((med + i + 4)).5 $((med + i + 9)).5),$(stats emit 5.5 7.5 9.5),$(stats total $((med + i + 5)) $((med + i + 11)) $((med + i + 19)))}"
  done
  printf '{"b1":"calls","case":"heavy-s6","warmup":3,"iterations":20,"nopMs":0.1,"sections":6,"calls":7,"startMs":1.4,"startEmitMs":2.1,"largestMedianMs":71.2,"largestP90Ms":%s,"largestMaxMs":78.3,"largestCallP90Ms":%s,"sumMs":451.5,"perCall":[%s],"form":"guest","x":"b1","state":"ok"}\n' "$p90" "$callp90" "$per" >> "$file"
}

# fresh <file> <case> <total median>: one `"b1":"fresh"` line.
fresh() {
  printf '{"b1":"fresh","case":"%s","warmup":3,"iterations":20,"nopMs":0.1,"sections":0,%s,%s,%s,"x":"b1"}\n' "$2" \
    "$(stats call "$3" "$3" "$3")" "$(stats emit 10 12 14)" "$(stats total "$3" "$3" "$3")" >> "$1"
}

# bind <file> <largest step p90>: one `"b1":"bind"` line with 8 steps (the write, the entry, six sections).
bind() {
  local file="$1" p90="$2" per="" i
  for i in 0 1 2 3 4 5 6 7; do
    # Step 0: the write's call + the main composition's emit; steps 1..: ONE command (the total alone).
    if [ "$i" = 0 ]; then
      per="$per${per:+,}{\"step\":$i,$(stats call $((20 + i)) $((24 + i)) $((28 + i))),$(stats emit 4 5 6),$(stats total $((24 + i)) $((29 + i)) $((34 + i)))}"
    else
      per="$per${per:+,}{\"step\":$i,$(stats total $((24 + i)) $((29 + i)) $((34 + i)))}"
    fi
  done
  printf '{"b1":"bind","case":"bheavy-s6","warmup":3,"iterations":20,"nopMs":0.1,"sections":6,"steps":8,%s,%s,"sumMs":250.5,"perStep":[%s],"x":"b1"}\n' \
    "$(stats all 260 270 280)" "$(stats largest 50 "$p90" 60)" "$per" >> "$file"
}

# anim <file> <round> <n> <kind> <median>: one `"b1":"anim"` line.
anim() {
  printf '{"b1":"anim","round":%s,"n":%s,"kind":"%s","warmup":3,"iterations":20,"nopMs":0.1,"unpausedMs":%s,"unpausedP90Ms":%s,"unpausedMaxMs":99,"unpausedGuestMs":%s,"form":"guest","x":"b1","state":"ok"}\n' \
    "$2" "$3" "$4" "$5" "$(awk -v m="$5" 'BEGIN { print m + 5 }')" "$5" >> "$1"
}

# animrun <file> <delta per row> <date>: a start line, then 2 launches x 2 rounds x N in {0,2,4,8} x plain/animated,
# interleaved by round.
animrun() {
  local file="$1" delta="$2" launch round n base
  : > "$file"
  start "$file" "$3"
  for launch in 1 2; do
    for round in 1 2; do
      base=$((18 + 2 * round + launch))
      for n in 0 2 4 8; do
        anim "$file" "$round" "$n" plain "$base"
        anim "$file" "$round" "$n" animated "$(awk -v b="$base" -v n="$n" -v d="$delta" 'BEGIN { print b + n * d }')"
      done
    done
  done
}

# expect <name> <output file> <text>...: each text appears in the output.
expect() {
  local name="$1" out="$2" t
  shift 2
  for t in "$@"; do
    if ! grep -qF -- "$t" "$out"; then
      echo "FAIL $name: missing: $t" >&2
      fails=$((fails + 1))
    fi
  done
}
# absent <name> <output file> <text>: the text does not appear.
absent() {
  if grep -qF -- "$3" "$2"; then
    echo "FAIL $1: unexpected: $3" >&2
    fails=$((fails + 1))
  fi
}
run() { # run <dir> <out> [VAR=value ...]
  local dir="$1" out="$2"
  shift 2
  env "$@" sh "$ANALYSE" "$dir" > "$out" 2>&1
}

# --- sections: only sections.txt in the directory.
S="$WORK/sections"
mkdir -p "$S"
start "$S/sections.txt" 2026-12-22
calls "$S/sections.txt" 70
calls "$S/sections.txt" 100
run "$S" "$WORK/sections-100.txt" BUDGET=100
expect sections-at-bar "$WORK/sections-100.txt" \
  "== sections" \
  "-- run dates: sections=2026-12-22" \
  "heavy-s6       launch 1: 6 sections, 7 calls; start 1.4 ms + emit 2.1 ms; largest call + emit 71.2 ms (p90 70, max 78.3; the call alone p90 60); sum 451.5 ms; nop 0.1 ms" \
  "launch 2: 6 sections, 7 calls" \
  "call 1   call 51.5 ms (p90 55.5, max 60.5) + emit 5.5 ms (p90 7.5, max 9.5) = 56 ms (p90 62, max 70)" \
  "call 7   call 57.5 ms (p90 61.5, max 66.5) + emit 5.5 ms (p90 7.5, max 9.5) = 62 ms (p90 68, max 76)" \
  "heavy-s6: sections-fit (largest call + emit p90 against 100 ms in every launch; 2 launches)"
absent sections-at-bar "$WORK/sections-100.txt" "sections-over"
absent sections-at-bar "$WORK/sections-100.txt" "!!"
run "$S" "$WORK/sections-60.txt" BUDGET=60
expect sections-over-60 "$WORK/sections-60.txt" "heavy-s6: sections-over (largest call + emit p90 against 60 ms in every launch; 2 launches)"
calls "$S/sections.txt" 100.01
run "$S" "$WORK/sections-over.txt" BUDGET=100
expect sections-over "$WORK/sections-over.txt" "heavy-s6: sections-over (largest call + emit p90 against 100 ms in every launch; 3 launches)"
# The call alone is under the bar and call + emit is over it: the verdict is on call + emit.
S2="$WORK/sections-emit"
mkdir -p "$S2"
start "$S2/sections.txt" 2026-12-22
calls "$S2/sections.txt" 104 92
run "$S2" "$WORK/sections-emit.txt" BUDGET=100
expect sections-emit "$WORK/sections-emit.txt" "heavy-s6: sections-over" "the call alone p90 92"
printf '{"b1":"calls","case":"heavy-s6","error":"call: no entry","x":"b1"}\n' >> "$S/sections.txt"
run "$S" "$WORK/sections-error.txt" BUDGET=100
expect sections-error "$WORK/sections-error.txt" "heavy-s6: ERROR call: no entry" "heavy-s6: NO VERDICT (an error)" "FAILED lines: 1"
absent sections-error "$WORK/sections-error.txt" "sections-fit"

# --- the tap's cheap form, in sections.txt too.
F="$WORK/fresh"
mkdir -p "$F"
start "$F/sections.txt" 2026-12-22
fresh "$F/sections.txt" fresh-heavy 340
fresh "$F/sections.txt" fresh-heavy-s6 400
run "$F" "$WORK/fresh.txt"
expect fresh "$WORK/fresh.txt" \
  "fresh-heavy    launch 1: call 340 ms (p90 340, max 340) + emit 10 ms (p90 12, max 14) = 340 ms (p90 340, max 340)" \
  "-- the tap-time cheap form: composed fresh in one call + its frame" \
  "fresh-heavy: 340.00 ms (1 launches; no bar" \
  "fresh-heavy-s6: 400.00 ms against fresh-heavy 340.00 ms: +17.6% (1 launches; no bar"

# --- the bind: only bind.txt.
B="$WORK/bind"
mkdir -p "$B"
start "$B/bind.txt" 2026-12-22
bind "$B/bind.txt" 90
bind "$B/bind.txt" 100
run "$B" "$WORK/bind-100.txt" BUDGET=100
expect bind "$WORK/bind-100.txt" \
  "== bind" \
  "bheavy-s6      launch 1: 6 sections, 8 steps; the bind in ONE command 260 ms (p90 270, max 280); per composition, largest 50 ms (p90 90, max 60); sumMs 250.5 ms (median of the sums, not the cost of the bind: read all); nop 0.1 ms" \
  "step 0   call 20 ms (p90 24, max 28) + emit 4 ms (p90 5, max 6) = 24 ms (p90 29, max 34)" \
  "step 7   31 ms (p90 36, max 41)  [one command: the composition frame + the guest frame]" \
  "bheavy-s6: steps-fit (2 launches)"
bind "$B/bind.txt" 100.5
run "$B" "$WORK/bind-over.txt" BUDGET=100
expect bind-over "$WORK/bind-over.txt" "bheavy-s6: steps-over (3 launches)"

# --- animated values: only anim.txt and animheavy.txt.
A="$WORK/anim"
mkdir -p "$A"
animrun "$A/anim.txt" 0.25 2026-12-22
animrun "$A/animheavy.txt" 4 2026-12-22
run "$A" "$WORK/anim.txt"
expect anim "$WORK/anim.txt" \
  "== anim" \
  "== animheavy" \
  "-- run dates: anim=2026-12-22 animheavy=2026-12-22" \
  "anim launch 1 round 1 n=0  plain    unpaused 21 ms (p90 26, max 99; guest clock 21)" \
  "launch 2 n=8  plain 23.00 ms (p90 28.00), animated 25.00 ms (p90 30.00): minus 2.00 ms (p90 minus 2.00)" \
  "-- verdicts (animated minus plain, the worst launch, against the headroom 2.6 ms = G 25 minus R0 G 22.4)" \
  "n=0: 0.00 ms (noise floor: no rows, not judged)" \
  "n=2: 0.50 ms (ok)" \
  "n=8: 2.00 ms (ok)" \
  "anim: animated-ok (2 launches)" \
  "the animated difference is a LOWER BOUND" \
  "-- the worst launch animated minus plain (no verdict: animheavy has no R0 G to take a headroom from)" \
  "n=2: 8.00 ms (no bar)" \
  "n=8: 32.00 ms (no bar)" \
  "animheavy: no verdict (the heavy kind has no R0 G; read the differences) (2 launches)"
absent anim "$WORK/anim.txt" "animheavy: animated-over"
absent anim "$WORK/anim.txt" "OVER"
absent anim "$WORK/anim.txt" "!!"
# The bar: exactly AT it is ok (HEADROOM=2.5, +2.50: exact in binary); +4.00 is OVER; HEADROOM=1 flips +2.00;
# HEADROOM_HEAVY gives the heavy kind a bar.
A2="$WORK/anim-bar"
mkdir -p "$A2"
animrun "$A2/anim.txt" 0.3125 2026-12-22
run "$A2" "$WORK/anim-at-bar.txt" HEADROOM=2.5
expect anim-at-bar "$WORK/anim-at-bar.txt" "n=8: 2.50 ms (ok)" "anim: animated-ok (2 launches)"
animrun "$A2/anim.txt" 0.5 2026-12-22
run "$A2" "$WORK/anim-over.txt"
expect anim-over "$WORK/anim-over.txt" "n=4: 2.00 ms (ok)" "n=8: 4.00 ms (OVER)" "anim: animated-over (2 launches)"
run "$A" "$WORK/anim-h1.txt" HEADROOM=1
expect anim-h1 "$WORK/anim-h1.txt" "n=2: 0.50 ms (ok)" "n=4: 1.00 ms (ok)" "n=8: 2.00 ms (OVER)" "anim: animated-over (2 launches)" "against the headroom 1 ms"
run "$A" "$WORK/anim-hh.txt" HEADROOM_HEAVY=10
expect anim-hh "$WORK/anim-hh.txt" "n=2: 8.00 ms (ok)" "n=8: 32.00 ms (OVER)" "animheavy: animated-over (2 launches)"
printf '{"b1":"anim","round":1,"n":2,"kind":"animated","error":"prep: no entry","x":"b1"}\n' >> "$A/anim.txt"
run "$A" "$WORK/anim-error.txt"
expect anim-error "$WORK/anim-error.txt" "anim: ERROR prep: no entry" "anim: NO VERDICT (an error)" "FAILED lines: 1"

# --- stale results: files of different days, or an undated file next to a dated one.
X="$WORK/stale"
mkdir -p "$X"
animrun "$X/anim.txt" 0.25 2026-12-22
calls_dated() { start "$X/sections.txt" 2026-12-05; calls "$X/sections.txt" 70; }
calls_dated
run "$X" "$WORK/stale-days.txt" BUDGET=100
expect stale-days "$WORK/stale-days.txt" "!! THE FILES OF THIS ANALYSIS ARE FROM DIFFERENT DAYS, OR SOME HAVE NO START DATE: sections=2026-12-05 anim=2026-12-22"
if [ "$(grep -c '^!! THE FILES' "$WORK/stale-days.txt")" -ne 2 ]; then
  echo "FAIL stale-days: the warning must be at the top and at the bottom" >&2
  fails=$((fails + 1))
fi
U="$WORK/undated"
mkdir -p "$U"
animrun "$U/anim.txt" 0.25 2026-12-22
calls "$U/sections.txt" 70
run "$U" "$WORK/stale-undated.txt" BUDGET=100
expect stale-undated "$WORK/stale-undated.txt" "!! THE FILES OF THIS ANALYSIS ARE FROM DIFFERENT DAYS, OR SOME HAVE NO START DATE: sections=undated anim=2026-12-22" "-- this file has no start line: its date is unknown"
# Launches of two days in ONE file.
W="$WORK/twodays"
mkdir -p "$W"
animrun "$W/anim.txt" 0.25 2026-12-21
start "$W/anim.txt" 2026-12-22
run "$W" "$WORK/stale-onefile.txt"
expect stale-onefile "$WORK/stale-onefile.txt" "!! THE FILES OF THIS ANALYSIS ARE FROM DIFFERENT DAYS" "anim=2026-12-21,2026-12-22"
# One day: no warning (the sections-at-bar and anim runs above).

# --- run.sh's aside (its functions only; D is a scratch folder).
R="$WORK/phone"
mkdir -p "$R/out"
# The files were last written on 2026-12-05 (the folder itself, and the dates inside run.log, are not what names it:
# the log's say 12-22, the folder is new today).
printf 'START shells 2026-12-22 09:00:00\nDONE shells 1 2026-12-22 09:08:00 after 480s\n' > "$R/out/run.log"
echo '{"b1":"case"}' > "$R/out/shells.txt"
touch -t 202612050900 "$R/out/run.log" "$R/out/shells.txt"
# shellcheck disable=SC1090
aside_in() { ( set +u; export D="$R" RUN_SH_FUNCTIONS_ONLY=1; . "$RUNSH"; aside ); }
aside_in > "$WORK/aside1.txt" 2>&1
if [ -d "$R/out" ] || [ ! -f "$R/out-2026-12-05/shells.txt" ] || [ ! -f "$R/out-2026-12-05/run.log" ]; then
  echo "FAIL aside: the earlier out/ was not moved to out-2026-12-05/ whole" >&2
  fails=$((fails + 1))
fi
expect aside "$WORK/aside1.txt" "moved to $R/out-2026-12-05"
# A second move of the same date gets a suffix and nothing is overwritten.
mkdir -p "$R/out"
printf 'START heavy 2026-12-05 11:00:00\n' > "$R/out/run.log"
touch -t 202612051100 "$R/out/run.log"
aside_in > /dev/null 2>&1
if [ ! -f "$R/out-2026-12-05-2/run.log" ] || ! grep -q 'START shells' "$R/out-2026-12-05/run.log"; then
  echo "FAIL aside-second: the second move must not touch the first" >&2
  fails=$((fails + 1))
fi
# An out/ from the old format (a START line with no date) still moves, to a dated or undated name.
mkdir -p "$R/out"
printf 'START shells 09:00:00\n' > "$R/out/run.log"
aside_in > /dev/null 2>&1
if [ -d "$R/out" ] || [ "$(find "$R" -maxdepth 1 -name 'out-*' | wc -l | tr -d ' ')" -ne 3 ]; then
  echo "FAIL aside-old-format: an out/ with an undated START line was not moved aside" >&2
  fails=$((fails + 1))
fi
# A missing or empty out/ is left alone (nothing to move, no error).
mkdir -p "$R/out"
aside_in > "$WORK/aside-empty.txt" 2>&1
if [ ! -d "$R/out" ] || [ -s "$WORK/aside-empty.txt" ]; then
  echo "FAIL aside-empty: an empty out/ must be left alone, silently" >&2
  fails=$((fails + 1))
fi
rmdir "$R/out"
aside_in > /dev/null 2>&1

# --- the old stages are unchanged: the phone's own shells and heavy results (the new date lines apart).
sh "$ANALYSE" "$ROOT/docs/nf5-b1/results-a12" > "$WORK/old-raw.txt" 2>&1
grep -v -e '^-- run dates' -e '^-- this file' -e '^!!' "$WORK/old-raw.txt" > "$WORK/old.txt"
if ! diff -u "$ROOT/docs/nf5-b1/results-a12/analysis.txt" "$WORK/old.txt" > "$WORK/old.diff"; then
  echo "FAIL old-stages: analyse.sh prints something else for docs/nf5-b1/results-a12 (build/$NAME/old.diff)" >&2
  fails=$((fails + 1))
fi

if [ "$fails" -ne 0 ]; then
  echo "$NAME: $fails failure(s); inputs and outputs in build/$NAME/" >&2
  exit 1
fi
echo "$NAME: OK"
