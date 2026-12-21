#!/usr/bin/env bash
#
# keliver-nf5-b1-analyse-check — the self-test of NF5 B1's A12 table for the sectioned heavy shell and the
# animated-values arm (docs/nf5-b1/analyse.sh; docs/nf5-b1/README.md, "The A12 kit's sectioned heavy
# shell and the animated-values arm"). No device and no build:
#
#   bash scripts/keliver-nf5-b1-analyse-check.sh
#
# Feeds analyse.sh hand-written results files that hold ONLY the new stages (sections.txt, anim.txt,
# animheavy.txt: the kit's `"b1":"calls"` and `"b1":"anim"` lines) and compares what it prints with the
# rules:
#   - the sections verdict is the largest call's p90 against BUDGET in every launch: exactly AT 100 is
#     `sections-fit`, 100.01 (in the second launch only) is `sections-over`; BUDGET=60 flips the first;
#   - the per-call table has every call;
#   - the animated verdict is the worst launch's (animated minus plain) per N against G: +12 ms at N=8
#     is ok at G 25, OVER at G=10; +32 ms at N=8 is OVER; N=0 is the noise floor and is not judged;
#   - an error line gives NO VERDICT, never a pass;
#   - the checked-in shells and heavy results (docs/nf5-b1/results-a12) still print exactly what they
#     printed on the phone's sh (the old stages are unchanged).
# Exits non-zero on any difference. The inputs and outputs are in build/keliver-nf5-b1-analyse-check/.
set -euo pipefail
NAME=keliver-nf5-b1-analyse-check
ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd -P)"
ANALYSE="$ROOT/docs/nf5-b1/analyse.sh"
WORK="$ROOT/build/$NAME"
rm -rf "$WORK"
mkdir -p "$WORK"
fails=0

# calls <file> <p90 of the largest call, launch>: one `"b1":"calls"` line with 7 calls (the skeleton, six sections).
calls() {
  local file="$1" p90="$2" per="" i med=50
  for i in 1 2 3 4 5 6 7; do
    per="$per${per:+,}{\"call\":$i,\"medianMs\":$((med + i)).5,\"p90Ms\":$((med + i + 4)).5,\"maxMs\":$((med + i + 9)).5}"
  done
  printf '{"b1":"calls","case":"heavy-s6","warmup":3,"iterations":20,"nopMs":0.1,"sections":6,"calls":7,"startMs":1.4,"callMaxMedianMs":66.2,"callMaxP90Ms":%s,"callMaxMaxMs":71.3,"sumMs":401.5,"perCall":[%s],"form":"guest","x":"b1","state":"ok"}\n' "$p90" "$per" >> "$file"
}

# anim <file> <round> <n> <kind> <median>: one `"b1":"anim"` line.
anim() {
  printf '{"b1":"anim","round":%s,"n":%s,"kind":"%s","warmup":3,"iterations":20,"nopMs":0.1,"unpausedMs":%s,"unpausedP90Ms":%s,"unpausedMaxMs":99,"unpausedGuestMs":%s,"form":"guest","x":"b1","state":"ok"}\n' \
    "$2" "$3" "$4" "$5" "$(awk -v m="$5" 'BEGIN { print m + 5 }')" "$5" >> "$1"
}

# animrun <file> <delta per row>: 2 launches x 2 rounds x N in {0,2,4,8} x plain/animated, interleaved by round.
animrun() {
  local file="$1" delta="$2" launch round n base
  : > "$file"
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
calls "$S/sections.txt" 70
calls "$S/sections.txt" 100
run "$S" "$WORK/sections-100.txt" BUDGET=100
expect sections-at-bar "$WORK/sections-100.txt" \
  "== sections" \
  "heavy-s6     launch 1: 6 sections, 7 calls; start 1.4 ms; largest call 66.2 ms (p90 70, max 71.3); sum 401.5 ms; nop 0.1 ms" \
  "launch 2: 6 sections, 7 calls" \
  "call 1   median 51.5 ms (p90 55.5, max 60.5)" \
  "call 7   median 57.5 ms (p90 61.5, max 66.5)" \
  "heavy-s6: sections-fit (largest call p90 against 100 ms in every launch; 2 launches)"
absent sections-at-bar "$WORK/sections-100.txt" "sections-over"
run "$S" "$WORK/sections-60.txt" BUDGET=60
expect sections-over-60 "$WORK/sections-60.txt" "heavy-s6: sections-over (largest call p90 against 60 ms in every launch; 2 launches)"
calls "$S/sections.txt" 100.01
run "$S" "$WORK/sections-over.txt" BUDGET=100
expect sections-over "$WORK/sections-over.txt" "heavy-s6: sections-over (largest call p90 against 100 ms in every launch; 3 launches)"
printf '{"b1":"calls","case":"heavy-s6","error":"call: no entry","x":"b1"}\n' >> "$S/sections.txt"
run "$S" "$WORK/sections-error.txt" BUDGET=100
expect sections-error "$WORK/sections-error.txt" "heavy-s6: ERROR call: no entry"
absent sections-error "$WORK/sections-error.txt" "sections-fit"
absent sections-error "$WORK/sections-error.txt" "sections-over"

# --- animated values: only anim.txt and animheavy.txt.
A="$WORK/anim"
mkdir -p "$A"
animrun "$A/anim.txt" 1.5
animrun "$A/animheavy.txt" 4
run "$A" "$WORK/anim-25.txt"
expect anim "$WORK/anim-25.txt" \
  "== anim" \
  "== animheavy" \
  "anim launch 1 round 1 n=0  plain    unpaused 21 ms (p90 26, max 99; guest clock 21)" \
  "anim launch 2 round 2 n=8  animated unpaused 36 ms (p90 41, max 99; guest clock 36)" \
  "-- animated minus plain (median of the rounds), per launch" \
  "launch 2 n=8  plain 23.00 ms (p90 28.00), animated 35.00 ms (p90 40.00): minus 12.00 ms (p90 minus 12.00)" \
  "n=0: 0.00 ms (noise floor: no rows, not judged)" \
  "n=2: 3.00 ms (ok)" \
  "n=8: 12.00 ms (ok)" \
  "anim: animated-ok (2 launches)" \
  "n=2: 8.00 ms (ok)" \
  "n=4: 16.00 ms (ok)" \
  "n=8: 32.00 ms (OVER)" \
  "anim: animated-over (2 launches)"
run "$A" "$WORK/anim-g10.txt" G=10
expect anim-g10 "$WORK/anim-g10.txt" "n=8: 12.00 ms (OVER)" "n=4: 6.00 ms (ok)"
printf '{"b1":"anim","round":1,"n":2,"kind":"animated","error":"prep: no entry","x":"b1"}\n' >> "$A/anim.txt"
run "$A" "$WORK/anim-error.txt"
expect anim-error "$WORK/anim-error.txt" "anim: ERROR prep: no entry" "anim: NO VERDICT (an error)"

# --- the old stages are unchanged: the phone's own shells and heavy results.
sh "$ANALYSE" "$ROOT/docs/nf5-b1/results-a12" > "$WORK/old.txt" 2>&1
if ! diff -u "$ROOT/docs/nf5-b1/results-a12/analysis.txt" "$WORK/old.txt" > "$WORK/old.diff"; then
  echo "FAIL old-stages: analyse.sh prints something else for docs/nf5-b1/results-a12 (build/$NAME/old.diff)" >&2
  fails=$((fails + 1))
fi

if [ "$fails" -ne 0 ]; then
  echo "$NAME: $fails failure(s); inputs and outputs in build/$NAME/" >&2
  exit 1
fi
echo "$NAME: OK"
