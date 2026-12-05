#!/bin/sh
# NF5 A6: gates A-1 to A-8 from a run's outputs (docs/nf5-a6/README.md, "The bar, fixed before the
# run"). POSIX sh and awk only: runs ON THE PHONE (toybox) or on the Mac, on the directory run.sh
# wrote (and the iOS script's ios.txt, copied in):
#   sh analyse.sh <dir>            every arm's rows and medians, then the bar; the last block is
#                                  "== verdicts", one line per gate
# Environment: N (measured cold launches per arm, default 10) and NA5 (cf-a5's, default 5); the
# self-test (scripts/keliver-nf5-a6-analysis-check.sh) runs it on small synthetic runs.
#
# Inputs in <dir>, each optional (a gate whose arms are missing prints NO DATA):
#   <arm>.txt   the results file of one arm (run.sh's cold()): its "cold" lines, the FIRST one the
#               unmeasured launch; arms: native guest guest-nf cf-cachefirst cf-parallel cf-throttle
#               cf-throttle-items cf-noframe cf-shell cf-a5
#   a7.txt      the A-7 sequence's results file (every cold line labelled by a6_case)
#   ios.txt     scripts/keliver-nf5-a6-ios-sim.sh's per-launch lines (gate A-8)
#
# A launch is dropped from an arm's numbers ONLY for a setup failure (README, "When an arm counts"):
# a configuration override left on, a miss in a hit arm, a failed or too-fast lookup, a frame in the
# no-frame arm. (No cold line at all is a lost launch: counted and reported, never a row.) A launch
# whose hand-off was a timeout, whose frame never drew, or that never took over, is a RESULT and
# stays; every dropped launch is printed with its reason. A lost round-0 launch (run.log's TIMEOUT
# with `--es a6cfg -`) does not shift an arm: round 0 is identified from run.log, not by position.
# run.log is only ever appended: its TIMEOUTs are counted from the LATEST run of each stage (the
# lines after its last START line), so a stage rerun does not count the discarded run's.
D=${1:?usage: sh analyse.sh <dir>}
N=${N:-10}
NA5=${NA5:-5}
cd "$D" || exit 1

# At least 80% of the measured launches must be valid: 8 of 10, 4 of 5.
need() { awk -v n="$1" 'BEGIN { x = n * 0.8; i = int(x); if (i < x) i++; print i }'; }

# One row per cold line of $1 (the first dropped when $2 is 1): these columns, "-" when absent.
#  1 dataDrawn  2 frameDrawn  3 tookOver  4 frame  5 handOff  6 rec  7 draws  8 a5px  9 keyDiff
#  10 case  11 n_frameReadMs  12 n_frameOpenMs  13 lookup  14 lookupDone  15 startMode
#  16 lookupStart  17 n_frameStoreInitMs  18 n_frameComposeMs  19 cfgOverride  20 lookupDelayMs
#  21 prestartUsed (mark: this launch took the prestarted app)  22 codeLoadStart  23 contentSet  24 n_a6TotalMs  25 n_a6StartMs  26 n_a6ConfigMs
#  27 n_a6RecorderMs  28 n_a6PrefsMs  29 a6_cfg
COLS="dataDrawn frameDrawn tookOver a6_frame a6_handOff a6_rec a6_draws a6_a5px a6_keyDiff a6_case n_frameReadMs n_frameOpenMs a6_lookup lookupDone a6_startMode lookupStart n_frameStoreInitMs n_frameComposeMs a6_cfgOverride a6_lookupDelayMs prestartUsed codeLoadStart contentSet n_a6TotalMs n_a6StartMs n_a6ConfigMs n_a6RecorderMs n_a6PrefsMs a6_cfg"
table() {
  grep '"cold"' "$1" 2>/dev/null | sed 's/^[0-9]* //' | awk -v skip="$2" -v cols="$COLS" '
    function val(k,   m) {
      if (match($0, "\"" k "\":\"[^\"]*\"")) {
        m = substr($0, RSTART, RLENGTH); sub(/^"[^"]*":"/, "", m); sub(/"$/, "", m); gsub(/\\/, "", m)
        return m == "" ? "-" : m
      }
      if (match($0, "\"" k "\":-?[0-9.]+")) { m = substr($0, RSTART, RLENGTH); sub(/^"[^"]*":/, "", m); return m }
      return "-"
    }
    BEGIN { n = split(cols, c, " ") }
    NR > skip { s = ""; for (j = 1; j <= n; j++) s = s (j > 1 ? " " : "") val(c[j]); print s }'
}

# median / p90 / min-max (n) [every value], of the numbers on stdin ("-" when none).
st() { sort -n | awk '{ a[NR] = $1 } END { if (NR == 0) { print "-"; exit }
  m = (NR % 2) ? a[(NR + 1) / 2] : (a[NR / 2] + a[NR / 2 + 1]) / 2
  p = int(NR * 0.9 + 0.999999); if (p < 1) p = 1
  s = ""; for (i = 1; i <= NR; i++) s = s " " a[i]
  # %.15g: a fixed format (awk prints a computed 500000749.5 as 5.00001e+08 by default).
  printf "%.15g / p90 %s / %s-%s (n=%d) [%s ]\n", m, a[p], a[1], a[NR], NR, s }'; }
# The median alone ("" when none), in the same fixed format.
med() { sort -n | awk '{ a[NR] = $1 } END { if (NR) printf "%.15g\n", (NR % 2) ? a[(NR + 1) / 2] : (a[NR / 2] + a[NR / 2 + 1]) / 2 }'; }
# max - min of the numbers on stdin ("" when none): an arm's own spread.
spread() { sort -n | awk '{ a[NR] = $1 } END { if (NR) printf "%.15g\n", a[NR] - a[1] }'; }

# run.log's TIMEOUT lines of the LATEST run of each stage (timeouts.latest): a START line resets its stage.
if [ -f run.log ]; then
  awk '/^START / { s = $2; for (i = 1; i <= n; i++) if (st[i] == s) e[i] = ""; next }
       /^TIMEOUT/ { n++; st[n] = s; e[n] = $0 }
       END { for (i = 1; i <= n; i++) if (e[i] != "") print e[i] }' run.log > timeouts.latest
else : > timeouts.latest; fi
# 1 when the arm's round-0 launch (its TIMEOUT line carries `--es a6cfg -`) was lost: no unmeasured line to skip.
lost0() { grep -c "^TIMEOUT [0-9:]* $1 .*a6cfg -" timeouts.latest; }

# The arms' tables (<arm>.rows), measured launches only, and the count of cold lines.
ARMS="native guest guest-nf cf-cachefirst cf-parallel cf-throttle cf-throttle-items cf-noframe cf-shell cf-a5"
# A6b's ordering arms (run.sh stageC, stageD, stageP): optional, reported below.
BARMS="guest-c guest-cl cf-loadfirst cf-ioread cf-loadfirst-ioread guest-d guest-dl cf-loadfirst-nf cf-ioread-nf cf-loadfirst-ioread-nf cf-a5-loadfirst cf-a5-ioread cf-a5-loadfirst-ioread guest-prestart cf-prestart cf-prestart-nf"
for a in $ARMS $BARMS; do
  rm -f $a.rows
  if [ -f $a.txt ]; then
    sk=1; [ "$(lost0 $a)" -gt 0 ] && sk=0
    table $a.txt $sk > $a.rows
  fi
done
rm -f a7.rows
[ -f a7.txt ] && table a7.txt 0 > a7.rows
# grep -c prints 0 (and fails) when nothing matches.
lines() { grep -c '"cold"' $1.txt 2>/dev/null; }

# The rows of an arm that are valid (mode valid: the rows; mode why: "row N: reason" lines for the
# others), by its kind (README, "When an arm counts"):
#   plain: the guest's data drawn            hit: a frame read, drawn and taken over from
#   lookup: a frame read, the lookup answered showCached, the guest took over (the frame may not have drawn)
#   throttle: lookup, and the lookup took at least the model's delay
#   noframe: miss:Absent, no frame drawn, the guest's data drawn     a5: a frame, with pixel frames
# Every kind: no configuration override left on (column 19).
rowcheck() { # arm kind mode
  [ -f $1.rows ] || return 0
  awk -v K=$2 -v mode=$3 '
    function g(s, k,   n, a, i) { n = split(s, a, ";"); for (i = 1; i <= n; i++) if (index(a[i], k "=") == 1) return substr(a[i], length(k) + 2); return "" }
    function why(   r, kind, pre) {
      r = ""
      kind = K; pre = 0
      # A kind with "+pre" is a prestart arm (A6b): its measured launches must carry the prestart mark.
      if (kind ~ /\+pre$/) { pre = 1; kind = substr(kind, 1, length(kind) - 4) }
      if (pre && $21 == "-") r = r " not prestarted (this launch did not use the prestart: no prestartUsed mark);"
      if ($19 != "-") r = r " configuration override " $19 " on;"
      if (kind == "plain") { if ($1 == "-") r = r " no dataDrawn;" }
      else if (kind == "hit") {
        # A frame that never drew, or no tookOver, is a RESULT (a miss of the bar), not a setup failure.
        if ($4 != "hit") r = r " frame " $4 " (a miss in a hit arm);"
      } else if (kind == "lookup" || kind == "throttle") {
        if ($4 != "hit") r = r " frame " $4 " (a miss in a hit arm);"
        if ($13 != "showCached") r = r " lookup " $13 ";"
        if (kind == "throttle") {
          if ($14 == "-" || $16 == "-" || $20 == "-") r = r " lookup marks missing;"
          else if ($14 + 0 - $16 < $20 + 0) r = r " lookup took " ($14 - $16) " ms, under the model " $20 ";"
        }
      } else if (kind == "noframe") {
        if ($4 != "miss:Absent") r = r " frame " $4 " (not miss:Absent);"
        if ($2 != "-") r = r " a frame drew;"
        if ($1 == "-") r = r " no dataDrawn;"
      } else if (kind == "a5") {
        if ($4 != "hit") r = r " frame " $4 ";"
        if ($8 !~ /frames=/ || $8 !~ /bad=/) r = r " no pixel result (" $8 ");"
        else if (g($8, "frames") + 0 < 5 || g($8, "post") + 0 < 3) r = r " too few frames (" $8 ");"
      }
      return r
    }
    { r = why(); if (mode == "valid") { if (r == "") print } else if (r != "") print "row " NR ":" r }' $1.rows
}
valid() { rowcheck $1 $2 valid; }

# Sets OK (1 when the arm counts) and VAL (its validity line, with every dropped launch's reason).
validity() { # arm kind expected-measured-launches
  a=$1; n=$3; want=$(need $n)
  if [ ! -f $a.txt ]; then OK=0; VAL="NO DATA (no $a.txt)"; return; fi
  got=$(lines $a); v=$(valid $a $2 | wc -l | tr -d ' ')
  prime=$(table $a.txt 0 | head -1 | awk '{ print "the first unmeasured: frame=" $4 ", rec=" $6 }')
  [ "$(lost0 $a)" -gt 0 ] && prime="round 0, the unmeasured launch, was lost (run.log); no row skipped"
  why=""
  # The count of cold lines is REPORTED, not judged: one lost line (a TIMEOUT) must not void an arm;
  # the 80% rule on the valid launches decides.
  [ "$v" -ge "$want" ] || why="$why valid launches $v of $n (need $want);"
  tos=$(grep -c "^TIMEOUT [0-9:]* $a " timeouts.latest)
  case $2 in hit|hit+pre|lookup|throttle)
    nd=$(valid $a $2 | awk '$2 == "-"' | wc -l | tr -d ' '); nt=$(valid $a $2 | awk '$3 == "-"' | wc -l | tr -d ' ') ;;
  esac
  hands=$(valid $a $2 | awk '$5 != "-" { c[$5]++ } END { for (k in c) printf "%s=%d ", k, c[k] }')
  info="cold lines $got of $((n + 1)) ($prime); valid ($2) $v of $n"
  [ "$got" -ge $((n + 1)) ] || info="$info; LOST $((n + 1 - got)) cold line(s)"
  [ "${tos:-0}" -gt 0 ] && info="$info; TIMEOUTs in run.log (latest run): $tos"
  [ -n "$nd" ] && info="$info; the frame never drew in $nd, no tookOver in $nt"
  nd=""; nt=""
  [ -n "$hands" ] && info="$info; handOff: $hands"
  excl=$(rowcheck $a $2 why | tr '\n' ' ')
  [ -n "$excl" ] && info="$info; EXCLUDED: $excl"
  if [ -z "$why" ]; then OK=1; VAL="valid: $info"; else OK=0; VAL="INVALID:$why ($info)"; fi
}

# x <= y + d: "yes", "no", or "no data".
within() { awk -v x="$1" -v y="$2" -v d="$3" 'BEGIN { if (x == "" || y == "") print "no data"; else if (x + 0 <= y + d) print "yes"; else print "no" }'; }

echo "== NF5 A6 analysis of $(pwd) (N=$N, NA5=$NA5)"
TOTO=$(wc -l < timeouts.latest | tr -d ' ')
if [ -f run.log ]; then ALLTO=$(grep -c '^TIMEOUT' run.log); else ALLTO=0; fi
echo "== run.log TIMEOUTs (launches that wrote no cold line), LATEST run of each stage: $TOTO (run.log holds $ALLTO in all, with the discarded runs')"
cat timeouts.latest
# A launch with no frame drawn counts at its take-over (as A-2's first content); with no take-over
# at all it is a MISS of the bar (999999999). A lead (A-2b) is 0 without both marks.
FIRST='{ print ($2 != "-") ? $2 : (($3 != "-") ? $3 : 999999999) }'
TOOK='{ print ($3 != "-") ? $3 : 999999999 }'
LEAD='{ print ($2 != "-" && $3 != "-") ? $3 - $2 : 0 }'
for a in $ARMS; do
  [ -f $a.rows ] || { echo "-- $a: not run"; continue; }
  echo "-- $a: rows (dataDrawn frameDrawn tookOver frame handOff rec draws a5px keyDiff case readMs openMs lookup lookupDone startMode lookupStart storeInitMs composeMs cfgOverride lookupDelayMs)"
  cat $a.rows
done

# ---------------------------------------------------------------------------------------------
echo "== the bar (pre-registered; README, \"The bar, fixed before the run\"). ms from the process start"
validity native plain $N; NOK=$OK; echo "native: $VAL"
validity guest plain $N; GOK=$OK; echo "guest: $VAL"
validity guest-nf plain $N; GNOK=$OK; echo "guest-nf: $VAL"
ND=$(valid native plain | awk '{ print $1 }' | med)
GD=$(valid guest plain | awk '{ print $1 }' | med)
GD2=$(valid guest-nf plain | awk '{ print $1 }' | med)
echo "native dataDrawn: $(valid native plain | awk '{ print $1 }' | st)"
echo "guest dataDrawn (today, alternating with cf-cachefirst): $(valid guest plain | awk '{ print $1 }' | st)"
echo "guest-nf dataDrawn (today, alternating with cf-noframe): $(valid guest-nf plain | awk '{ print $1 }' | st)"

verdict() { # gate, arms-ok (1/0), condition (yes/no/no data), text when not met
  if [ "$2" != 1 ]; then echo "INVALID"; elif [ "$3" = "no data" ]; then echo "NO DATA"; elif [ "$3" = yes ]; then echo "MET"; else echo "NOT MET${4:+ ($4)}"; fi
}

# A-1: cache-first, the frame's first draw within native's list-data frame + 400 ms.
validity cf-cachefirst hit $N; COK=$OK; echo "cf-cachefirst: $VAL"
CF=$(valid cf-cachefirst hit | awk "$FIRST" | med)
CT=$(valid cf-cachefirst hit | awk "$TOOK" | med)
echo "cf-cachefirst first content (frameDrawn, else tookOver, else a miss): $(valid cf-cachefirst hit | awk "$FIRST" | st)"
echo "cf-cachefirst tookOver (none = a miss): $(valid cf-cachefirst hit | awk "$TOOK" | st)"
ok=0; [ "$NOK" = 1 ] && [ "$COK" = 1 ] && ok=1
[ -f cf-cachefirst.txt ] && [ -f native.txt ] || ok=nodata
c=$(within "$CF" "$ND" 400)
if [ $ok = nodata ]; then V1="NO DATA"; else V1=$(verdict A-1 $ok "$c"); fi
echo "A-1: $V1: first content (median of frameDrawn, else tookOver, else a miss) $CF <= native's list-data frame (median dataDrawn) $ND + 400: $c"

# A-2: parallel with the bench's local lookup: first content (the frame's draw, or the guest's swap
# when the frame never drew) within native + 400 ms.
validity cf-parallel lookup $N; POK=$OK; echo "cf-parallel: $VAL"
PF=$(valid cf-parallel lookup | awk "$FIRST" | med)
echo "cf-parallel first content: $(valid cf-parallel lookup | awk "$FIRST" | st);" \
  "frame drawn in $(valid cf-parallel lookup | awk '$2 != "-"' | wc -l | tr -d ' ') launches;" \
  "lookupDone $(valid cf-parallel lookup | awk '$14 != "-" { print $14 }' | st)"
ok=0; [ "$NOK" = 1 ] && [ "$POK" = 1 ] && ok=1
[ -f cf-parallel.txt ] && [ -f native.txt ] || ok=nodata
c=$(within "$PF" "$ND" 400)
if [ $ok = nodata ]; then V2="NO DATA"; else V2=$(verdict A-2 $ok "$c"); fi
echo "A-2: $V2: first content (median) $PF <= native's $ND + 400: $c"

# A-2b: parallel with the throttled lookup: the frame's first draw at least 300 ms before the
# guest took over (0 when the frame never drew), median of the launches. Launches that took over by
# a timeout stay in. The launch needs the lookup to have taken the model's delay (validity).
validity cf-throttle throttle $N; TOK=$OK; echo "cf-throttle: $VAL"
TL=$(valid cf-throttle throttle | awk "$LEAD" | med)
echo "cf-throttle lead (tookOver - frameDrawn, 0 without a frame): $(valid cf-throttle throttle | awk "$LEAD" | st);" \
  "frame drawn in $(valid cf-throttle throttle | awk '$2 != "-"' | wc -l | tr -d ' ') launches;" \
  "lookupDone $(valid cf-throttle throttle | awk '$14 != "-" { print $14 }' | st);" \
  "tookOver $(valid cf-throttle throttle | awk '$3 != "-" { print $3 }' | st)"
c=$(awk -v x="$TL" 'BEGIN { if (x == "") print "no data"; else if (x + 0 >= 300) print "yes"; else print "no" }')
if [ ! -f cf-throttle.txt ]; then V2B="NO DATA"; else V2B=$(verdict A-2b $TOK "$c" "option (c), by decision 8 (2026-11-24)"); fi
echo "A-2b: $V2B: median lead $TL >= 300: $c"
# Reported, not judged (the review's M5): the same, with the guest's own /items under the 3G model
# too, as a real slow network would also slow the data.
if [ -f cf-throttle-items.txt ]; then
  validity cf-throttle-items throttle $N; echo "cf-throttle-items: $VAL"
  echo "A-2b (reported, not judged): with /items throttled too, lead $(valid cf-throttle-items throttle | awk "$LEAD" | st);" \
    "tookOver $(valid cf-throttle-items throttle | awk '$3 != "-" { print $3 }' | st)"
fi

# A-3: the guest took over (cache-first) not later than today's data frame (guest dataDrawn), no
# tolerance; the difference is printed beside the guest arm's own spread (max - min), which is the
# noise it is read against.
ok=0; [ "$GOK" = 1 ] && [ "$COK" = 1 ] && ok=1
[ -f cf-cachefirst.txt ] && [ -f guest.txt ] || ok=nodata
c=$(within "$CT" "$GD" 0)
if [ $ok = nodata ]; then V3="NO DATA"; else V3=$(verdict A-3 $ok "$c"); fi
echo "A-3: $V3: took over (median tookOver, cf-cachefirst) $CT <= today's data frame (median guest dataDrawn) $GD:" \
  "$c; difference $(awk -v x="$CT" -v y="$GD" 'BEGIN { if (x != "" && y != "") printf "%.15g", x - y; else print "-" }') ms;" \
  "guest's own spread $(valid guest plain | awk '{ print $1 }' | spread) ms, cf-cachefirst's tookOver spread $(valid cf-cachefirst hit | awk '$3 != "-" { print $3 }' | spread) ms" \
  "(reported beside it: cf-parallel's tookOver $(valid cf-parallel lookup | awk '$3 != "-" { print $3 }' | med))"

# A-4: no frame (a new session each launch: every frame deleted), the guest's data drawn not
# slower than today by more than 10 ms; today = the guest launches alternating with these.
validity cf-noframe noframe $N; NFOK=$OK; echo "cf-noframe: $VAL"
NF=$(valid cf-noframe noframe | awk '{ print $1 }' | med)
echo "cf-noframe dataDrawn: $(valid cf-noframe noframe | awk '{ print $1 }' | st)"
ok=0; [ "$GNOK" = 1 ] && [ "$NFOK" = 1 ] && ok=1
[ -f cf-noframe.txt ] && [ -f guest-nf.txt ] || ok=nodata
c=$(within "$NF" "$GD2" 10)
if [ $ok = nodata ]; then V4="NO DATA"; else V4=$(verdict A-4 $ok "$c"); fi
echo "A-4: $V4: no frame (median dataDrawn, cf-noframe) $NF <= today's (median guest-nf dataDrawn) $GD2 + 10: $c;" \
  "difference $(awk -v x="$NF" -v y="$GD2" 'BEGIN { if (x != "" && y != "") printf "%.15g", x - y; else print "-" }') ms," \
  "guest-nf's own spread $(valid guest-nf plain | awk '{ print $1 }' | spread) ms"

# A-5: the swap shows the same screen as the frame, by pixels (cf-a5, `a5px`): every frame the
# content drew, from the frame's first draw to the settled screen, is identical to the settled one
# (bad = 0), and the first image and the settled one differ in no pixel (differing = 0). The draw
# trace (a6_draws) comes from the hand-off's state, cannot fail on a Ready swap, and is reported only.
# one pixel result: "differing=N;frames=..;post=..;bad=M;..": the number named $1 in it.
pxval() { awk -v k="$1" '{ n = split($1, a, ";"); for (i = 1; i <= n; i++) if (index(a[i], k "=") == 1) print substr(a[i], length(k) + 2) }'; }
validity cf-a5 a5 $NA5; A5OK=$OK; echo "cf-a5: $VAL"
PXD=$(valid cf-a5 a5 | awk '{ print $8 }' | pxval differing)
PXBAD=$(valid cf-a5 a5 | awk '{ print $8 }' | pxval bad)
# launches whose layer changed size after the frame's first draw (named in the verdict: the cause may be the environment)
PXS=$(valid cf-a5 a5 | awk '$8 ~ /sizeChanged=true/ || $8 ~ /differing=size/' | wc -l | tr -d ' ')
PXN=$(valid cf-a5 a5 | wc -l | tr -d ' ')
PXB=$(valid cf-a5 a5 | awk '{ print $8 }' | awk '{ n = split($1, a, ";"); d = 1; b = 1; for (i = 1; i <= n; i++) { if (a[i] == "differing=0") d = 0; if (a[i] == "bad=0") b = 0 } if (d || b) c++ } END { print c + 0 }')
echo "A-5 pixels (cf-a5, per launch: differing / bad frames of frames): $(valid cf-a5 a5 | awk '{ print $8 }' | tr '\n' ' ')"
echo "A-5 draws (cf-a5's rows; reported only; from the hand-off's state): $(valid cf-a5 a5 | awk '{ print $7 }' | head -3 | tr '\n' ' ')"
if [ ! -f cf-a5.txt ]; then V5="NO DATA"
elif [ "$A5OK" != 1 ]; then V5="INVALID"
elif [ "$PXB" != 0 ] && [ "$PXS" != 0 ]; then V5="NOT MET (size: $PXS of $PXN launches changed size after the frame's first draw; pixels: $PXB of $PXN launches differ; a miss caused only by size does not count until the saved PNGs are read)"
elif [ "$PXB" != 0 ]; then V5="NOT MET (pixels: $PXB of $PXN launches have a frame that is not the settled screen)"
else V5="MET"; fi
echo "A-5: $V5: $PXB of $PXN launches differ (first vs settled: $(echo $PXD | tr ' ' ','); bad frames: $(echo $PXBAD | tr ' ' ','))"

# A-6: reported: the store's construction and open (session), the frame's read, check and decode,
# and the frame's prepare and first composition, all on the main thread.
echo "A-6 (reported): store construction (n_frameStoreInitMs, cf-cachefirst): $(valid cf-cachefirst hit | awk '$17 != "-" { print $17 }' | st)"
echo "A-6 (reported): frame read, hit (n_frameReadMs, cf-cachefirst): $(valid cf-cachefirst hit | awk '$11 != "-" { print $11 }' | st)"
echo "A-6 (reported): store open (n_frameOpenMs, cf-cachefirst): $(valid cf-cachefirst hit | awk '$12 != "-" { print $12 }' | st)"
echo "A-6 (reported): the frame's prepare and first composition (n_frameComposeMs, cf-cachefirst): $(valid cf-cachefirst hit | awk '$18 != "-" { print $18 }' | st)"
echo "A-6 (reported): store open after a session change, every frame deleted (n_frameOpenMs, cf-noframe): $(valid cf-noframe noframe | awk '$12 != "-" { print $12 }' | st)"
# The main-thread work A6 missed (A6b's marks): the whole block in onCreate and its parts.
echo "A-6 (reported): main-thread a6 block (n_a6TotalMs, cf-cachefirst): $(valid cf-cachefirst hit | awk '$24 != "-" { print $24 }' | st); cf-noframe: $(valid cf-noframe noframe | awk '$24 != "-" { print $24 }' | st)"
echo "A-6 (reported): a6 start (n_a6StartMs) $(valid cf-cachefirst hit | awk '$25 != "-" { print $25 }' | st); configuration (n_a6ConfigMs) $(valid cf-cachefirst hit | awk '$26 != "-" { print $26 }' | st); recorder (n_a6RecorderMs) $(valid cf-cachefirst hit | awk '$27 != "-" { print $27 }' | st); prefs (n_a6PrefsMs) $(valid cf-cachefirst hit | awk '$28 != "-" { print $28 }' | st)"
echo "A-6 (reported, cf-noframe): a6 start $(valid cf-noframe noframe | awk '$25 != "-" { print $25 }' | st); configuration $(valid cf-noframe noframe | awk '$26 != "-" { print $26 }' | st); recorder $(valid cf-noframe noframe | awk '$27 != "-" { print $27 }' | st); prefs $(valid cf-noframe noframe | awk '$28 != "-" { print $28 }' | st)"
if [ -f cf-cachefirst.rows ]; then V6="REPORTED"; else V6="NO DATA"; fi
if [ -f cf-shell.rows ]; then
  validity cf-shell hit $N; echo "cf-shell: $VAL"
  echo "cf-shell (reported): frameDrawn $(valid cf-shell hit | awk '$2 != "-" { print $2 }' | st); tookOver $(valid cf-shell hit | awk '$3 != "-" { print $3 }' | st)"
fi

# A-7: each case's launch: no frame drawn, a miss, and the miss's key diff names the field. The
# control (the default configuration again, after the re-priming launches) must draw a frame.
# A configuration case whose a6_cfg equals the default launch's (the control's, else prime-1's) changed
# nothing (`night=yes` on a phone already in dark mode; hi-IN on a phone already in Hindi): a SETUP
# failure, named INVALID, not a FAIL/PASS of the store.
V7=MET; A7SEEN=0
DEFCFG=$(awk '$10 == "control" { print $29; exit }' a7.rows 2>/dev/null)
[ -n "$DEFCFG" ] || DEFCFG=$(awk '$10 == "prime-1" { print $29; exit }' a7.rows 2>/dev/null)
if [ ! -f a7.rows ]; then V7="NO DATA"; else
  for c in fontscale:configuration.fontScale locale:configuration.locale dark:configuration.night \
      signout:session deeplink:route release:release control:-; do
    label=${c%%:*}; field=${c#*:}
    row=$(awk -v l="$label" '$10 == l' a7.rows | head -1)
    if [ -z "$row" ]; then echo "A-7 $label: NO DATA (no launch labelled $label)"; V7=INVALID; continue; fi
    A7SEEN=$((A7SEEN + 1))
    case $label in fontscale|locale|dark)
      rowcfg=$(echo "$row" | awk '{ print $29 }')
      if [ -n "$DEFCFG" ] && [ "$DEFCFG" != "-" ] && [ "$rowcfg" = "$DEFCFG" ]; then
        echo "A-7 $label: INVALID (setup failure: the case's a6_cfg equals the default launch's, so the override changed nothing on this phone; use a different value, night=flip for dark)"
        [ "$V7" = MET ] && V7=INVALID
        continue
      fi ;;
    esac
    res=$(echo "$row" | awk -v f="$field" '{
      if (f == "-") { ok = ($4 == "hit" && $2 != "-"); print (ok ? "pass" : "FAIL"), "frame=" $4, "frameDrawn=" $2; exit }
      named = 0; n = split($9, k, "|"); for (i = 1; i <= n; i++) if (k[i] == f) named = 1
      ok = ($2 == "-" && $4 ~ /^miss:/ && named)
      print (ok ? "pass" : "FAIL"), "frame=" $4, "frameDrawn=" $2, "keyDiff=" $9, "(expects " f ")" }')
    echo "A-7 $label: $res"
    case "$res" in pass*) ;; *) V7="NOT MET" ;; esac
  done
fi
echo "A-7: $V7"

# A-8: iOS simulator (ios.txt): the same ordering (the frame's first draw before the guest took
# over, in every valid launch), A-4 (no frame not slower than today by more than 10 ms; today = the
# guestnf launches alternating with the noframe ones) and A-5 by pixels (the cfpx launches); A-1 and
# A-3 reported. A launch is dropped only for a setup failure: a cf launch that is not a hit (one whose
# frame never drew, or that never took over, is judged: it fails the ordering), a noframe launch that is not miss:Absent or drew a frame, a cfpx launch with no pixel result.
if [ ! -f ios.txt ]; then V8="NO DATA"; echo "A-8: NO DATA (no ios.txt)"; else
  # arm key -> values of the arm's valid lines
  iosv() {
    awk -v a="$1" -v k="$2" '
      function kv(key,   i, p) { for (i = 3; i <= NF; i++) { p = index($i, "="); if (substr($i, 1, p - 1) == key) return substr($i, p + 1) } return "-" }
      function g(s, k,   n, b, i) { n = split(s, b, ";"); for (i = 1; i <= n; i++) if (index(b[i], k "=") == 1) return substr(b[i], length(k) + 2); return "" }
      $1 != a { next }
      # a cf launch whose frame never drew, or that never took over, is a RESULT (kept; as the Android hit arms)
      a == "cf" && kv("frame") != "hit" { next }
      a == "noframe" && !(kv("frame") == "miss:Absent" && kv("frameDrawn") == "-") { next }
      # as the Android cf-a5: a hit with a pixel result of at least 5 frames, 3 of them after the swap
      a == "cfpx" && !(kv("frame") == "hit" && kv("px") ~ /bad=/ && g(kv("px"), "frames") + 0 >= 5 && g(kv("px"), "post") + 0 >= 3) { next }
      { v = kv(k)
        # first = frameDrawn, else tookOver, else a miss; took = tookOver, else a miss (999999999)
        if (k == "first") v = (kv("frameDrawn") != "-") ? kv("frameDrawn") : ((kv("tookOver") != "-") ? kv("tookOver") : 999999999)
        if (k == "took") v = (kv("tookOver") != "-") ? kv("tookOver") : 999999999
        if (v != "-") print v }' ios.txt
  }
  INN=$(iosv native firstFrame | wc -l | tr -d ' '); IGN=$(iosv guestnf firstFrame | wc -l | tr -d ' ')
  ICN=$(iosv cf first | wc -l | tr -d ' '); INF=$(iosv noframe firstFrame | wc -l | tr -d ' ')
  IGM1=$(iosv guest firstFrame | med)
  IPN=$(iosv cfpx px | wc -l | tr -d ' ')
  W=$(need $N); WP=$(need $NA5)
  echo "A-8 iOS: native first-frame $(iosv native firstFrame | st)"
  echo "A-8 iOS: guest first-frame (today, alternating with cf) $(iosv guest firstFrame | st)"
  echo "A-8 iOS: guestnf first-frame (today, alternating with noframe) $(iosv guestnf firstFrame | st)"
  echo "A-8 iOS: cf first content (frameDrawn, else tookOver, else a miss) $(iosv cf first | st)"
  echo "A-8 iOS: cf tookOver (none = a miss) $(iosv cf took | st)"
  echo "A-8 iOS: cf frame never drew in $(awk '$1 == "cf" && /frame=hit/ && /frameDrawn=-/ { n++ } END { print n + 0 }' ios.txt), no tookOver in $(awk '$1 == "cf" && /frame=hit/ && /tookOver=-/ { n++ } END { print n + 0 }' ios.txt)"
  echo "A-8 iOS: noframe first-frame $(iosv noframe firstFrame | st)"
  echo "A-8 iOS: cf read (readMs) $(iosv cf readMs | st); open (openMs) $(iosv cf openMs | st)"
  echo "A-8 iOS: cf handOff: $(iosv cf handOff | sort | uniq -c | tr '\n' ' ')"
  INM=$(iosv native firstFrame | med); IGM=$(iosv guestnf firstFrame | med)
  ICF=$(iosv cf first | med); ICT=$(iosv cf took | med); INM2=$(iosv noframe firstFrame | med)
  ORD=$(awk '
      function kv(key,   i, p) { for (i = 3; i <= NF; i++) { p = index($i, "="); if (substr($i, 1, p - 1) == key) return substr($i, p + 1) } return "-" }
      # every hit launch is judged: a frame that never drew, or no take-over, fails the ordering
      $1 == "cf" && kv("frame") == "hit" {
        n++; if (kv("frameDrawn") != "-" && kv("tookOver") != "-" && kv("frameDrawn") + 0 < kv("tookOver") + 0) k++ }
      END { print k + 0, n + 0 }' ios.txt)
  set -- $ORD; OK8=$1; ON8=$2
  IPXB=$(iosv cfpx px | awk '{ n = split($1, a, ";"); d = 1; b = 1; for (i = 1; i <= n; i++) { if (a[i] == "differing=0") d = 0; if (a[i] == "bad=0") b = 0 } if (d || b) c++ } END { print c + 0 }')
  A4I=$(within "$INM2" "$IGM" 10)
  echo "A-8 ordering: the frame drawn before the guest took over in $OK8 of $ON8 hit launches"
  echo "A-8 A-4: noframe first-frame $INM2 <= guestnf $IGM + 10: $A4I"
  echo "A-8 A-5 (pixels, cfpx): $(iosv cfpx px | tr '\n' ' ')"
  echo "A-8 A-5: $IPXB of $IPN cfpx launches have a frame that is not the settled screen"
  echo "A-8 reported: A-1 frameDrawn $ICF vs native first-frame $INM (+400: $(within "$ICF" "$INM" 400));" \
    "A-3 tookOver $ICT vs guest first-frame $IGM1 ($(within "$ICT" "$IGM1" 0))"
  if [ "$INN" -lt "$W" ] || [ "$IGN" -lt "$W" ] || [ "$ICN" -lt "$W" ] || [ "$INF" -lt "$W" ] || [ "$IPN" -lt "$WP" ]; then
    V8="INVALID (valid launches: native $INN, guestnf $IGN, cf $ICN, noframe $INF need $W each; cfpx $IPN need $WP)"
  elif [ "$OK8" != "$ON8" ]; then V8="NOT MET (ordering: $OK8 of $ON8)"
  elif [ "$A4I" != yes ]; then V8="NOT MET (A-4)"
  elif [ "$IPXB" != 0 ]; then V8="NOT MET (A-5 pixels)"
  else V8="MET"; fi
  echo "A-8: $V8"
fi

# ---------------------------------------------------------------------------------------------
# A6b: the ordering arms (run.sh stageC, stageD, stageP). The SAME pre-registered bars (A-3: took over
# <= the guest's data frame + 0; A-4: no frame <= the guest's + 10), each against the guest that ran
# interleaved with it (guest-c, guest-d) or, for prestart, in the same prestarted conditions
# (guest-prestart); also reported against the plain guest / guest-nf of stageA / stageB, and with
# the code-load start, which is what the arms move. Verdict lines: "A-3[<arm>]", "A-4[<arm>]" (below).
rm -f verdicts.extra
# bhit <arm> <kind> <guest> <guest kind>: a hit arm against its guest (A-3)
bhit() {
  a=$1; k=$2; g=$3; gk=$4
  [ -f $a.rows ] || return 0
  echo "-- $a: rows"; cat $a.rows
  validity $a $k $N; AOK=$OK; echo "$a: $VAL"
  validity $g $gk $N; GKB=$OK; echo "$g: $VAL"
  a=$1; k=$2; g=$3; gk=$4   # validity() reuses a, n and want
  CTB=$(valid $a $k | awk "$TOOK" | med); GDB=$(valid $g $gk | awk '{ print $1 }' | med)
  FCB=$(valid $a $k | awk "$FIRST" | med)
  CLA=$(valid $a $k | awk '$22 != "-" { print $22 }' | med); CLG=$(valid $g $gk | awk '$22 != "-" { print $22 }' | med)
  echo "$a first content (frameDrawn, else tookOver, else a miss): $(valid $a $k | awk "$FIRST" | st)"
  echo "$a tookOver (none = a miss): $(valid $a $k | awk "$TOOK" | st)"
  echo "$a vs $g (reported): codeLoadStart $CLA vs $CLG (difference $(awk -v x="$CLA" -v y="$CLG" 'BEGIN { if (x != "" && y != "") printf "%.15g", x - y; else print "-" }') ms);" \
    "contentSet $(valid $a $k | awk '$23 != "-" { print $23 }' | med) vs $(valid $g $gk | awk '$23 != "-" { print $23 }' | med);" \
    "main-thread a6Total $(valid $a $k | awk '$24 != "-" { print $24 }' | med) ms, a6Start $(valid $a $k | awk '$25 != "-" { print $25 }' | med) ms"
  # The frame must have DRAWN in enough launches (the 80% rule): a gated frame that never shows turns the
  # arm into the plain guest, which would pass A-3 without showing anything.
  NFD=$(valid $a $k | awk '$2 != "-"' | wc -l | tr -d ' '); WN=$(need $N)
  echo "$a: the frame drew in $NFD of $N launches (need $WN)"
  # A-1[arm]: the same bar as A-1 (first content <= native's list-data frame + 400), stageA's native.
  c1=$(within "$FCB" "$ND" 400)
  ok1=0; [ "$AOK" = 1 ] && [ "$NOK" = 1 ] && ok1=1
  [ -f native.txt ] || ok1=nodata
  # As A-3[arm]: a frame that drew in too few launches falls back to took-over as "first content", which
  # could pass without a frame ever showing: INVALID (rr-392's L-a).
  if [ $ok1 = nodata ]; then V1B="NO DATA"
  elif [ $ok1 = 1 ] && [ "$NFD" -lt "$WN" ]; then V1B="INVALID (the frame drew in $NFD of $N launches, need $WN)"
  else V1B=$(verdict A-1 $ok1 "$c1"); fi
  echo "A-1[$a]: $V1B: first content (median) $FCB <= native's list-data frame (median dataDrawn) $ND + 400: $c1; the frame drew in $NFD of $N launches"
  echo "A-1[$a] $V1B" >> verdicts.extra
  c=$(within "$CTB" "$GDB" 0)
  ok=0; [ "$AOK" = 1 ] && [ "$GKB" = 1 ] && ok=1
  [ -f $g.txt ] || ok=nodata
  if [ $ok = nodata ]; then VB="NO DATA"
  elif [ $ok = 1 ] && [ "$NFD" -lt "$WN" ]; then VB="INVALID (the frame drew in $NFD of $N launches, need $WN)"
  else VB=$(verdict A-3 $ok "$c"); fi
  echo "A-3[$a]: $VB: took over (median tookOver) $CTB <= $g's data frame (median dataDrawn) $GDB: $c; the frame drew in $NFD of $N launches; difference $(awk -v x="$CTB" -v y="$GDB" 'BEGIN { if (x != "" && y != "") printf "%.15g", x - y; else print "-" }') ms;" \
    "against the plain guest (reported): $(within "$CTB" "$GD" 0), difference $(awk -v x="$CTB" -v y="$GD" 'BEGIN { if (x != "" && y != "") printf "%.15g", x - y; else print "-" }') ms"
  echo "A-3[$a] $VB" >> verdicts.extra
}
# bnf <arm> <kind> <guest> <guest kind>: a no-frame arm against its guest (A-4)
bnf() {
  a=$1; k=$2; g=$3; gk=$4
  [ -f $a.rows ] || return 0
  echo "-- $a: rows"; cat $a.rows
  validity $a $k $N; AOK=$OK; echo "$a: $VAL"
  validity $g $gk $N; GKB=$OK; echo "$g: $VAL"
  a=$1; k=$2; g=$3; gk=$4   # validity() reuses a, n and want
  NFB=$(valid $a $k | awk '{ print $1 }' | med); GDB=$(valid $g $gk | awk '{ print $1 }' | med)
  CLA=$(valid $a $k | awk '$22 != "-" { print $22 }' | med); CLG=$(valid $g $gk | awk '$22 != "-" { print $22 }' | med)
  echo "$a dataDrawn: $(valid $a $k | awk '{ print $1 }' | st)"
  echo "$a vs $g (reported): codeLoadStart $CLA vs $CLG (difference $(awk -v x="$CLA" -v y="$CLG" 'BEGIN { if (x != "" && y != "") printf "%.15g", x - y; else print "-" }') ms);" \
    "contentSet $(valid $a $k | awk '$23 != "-" { print $23 }' | med) vs $(valid $g $gk | awk '$23 != "-" { print $23 }' | med);" \
    "main-thread a6Total $(valid $a $k | awk '$24 != "-" { print $24 }' | med) ms, a6Start $(valid $a $k | awk '$25 != "-" { print $25 }' | med) ms"
  c=$(within "$NFB" "$GDB" 10)
  ok=0; [ "$AOK" = 1 ] && [ "$GKB" = 1 ] && ok=1
  [ -f $g.txt ] || ok=nodata
  if [ $ok = nodata ]; then VB="NO DATA"; else VB=$(verdict A-4 $ok "$c"); fi
  echo "A-4[$a]: $VB: no frame (median dataDrawn) $NFB <= $g's (median dataDrawn) $GDB + 10: $c; difference $(awk -v x="$NFB" -v y="$GDB" 'BEGIN { if (x != "" && y != "") printf "%.15g", x - y; else print "-" }') ms;" \
    "against stageB's guest-nf (reported): $(within "$NFB" "$GD2" 10), difference $(awk -v x="$NFB" -v y="$GD2" 'BEGIN { if (x != "" && y != "") printf "%.15g", x - y; else print "-" }') ms"
  echo "A-4[$a] $VB" >> verdicts.extra
}
for b in $BARMS; do
  if [ -f $b.rows ]; then
    echo "== A6b arms present: each is JUDGED (A-1[arm], A-3[arm], A-4[arm], A-5[arm]) against the guest that ran INTERLEAVED with it (guest-c/guest-d; guest-cl/guest-dl for the loadfirst arms, a plain guest started with loadfirst; guest-prestart for prestart); the plain guest and guest-nf are only REPORTED (maintainer's ruling 2026-12-05)"
    break
  fi
done
# `loadfirst` applies to the plain guest too (guest-cl, guest-dl: `-e x loadfirst`): the loadfirst arms are
# judged against a guest that starts its load as early as they do, so the comparison is the frame's cost.
bhit cf-loadfirst hit guest-cl plain
bhit cf-ioread hit guest-c plain
bhit cf-loadfirst-ioread hit guest-cl plain
bnf cf-loadfirst-nf noframe guest-dl plain
bnf cf-ioread-nf noframe guest-d plain
bnf cf-loadfirst-ioread-nf noframe guest-dl plain
bhit cf-prestart hit+pre guest-prestart plain+pre
bnf cf-prestart-nf noframe+pre guest-prestart plain+pre
# A-5[arm]: the pixel rule of A-5 (every frame is the settled screen, differing=0) on the a5b arms.
ba5() { # arm
  a=$1
  [ -f $a.rows ] || return 0
  validity $a a5 $NA5; AOK=$OK; a=$1; echo "$a: $VAL"
  PXA=$(valid $a a5 | awk '{ print $8 }')
  PXNA=$(valid $a a5 | wc -l | tr -d ' ')
  PXSA=$(valid $a a5 | awk '$8 ~ /sizeChanged=true/ || $8 ~ /differing=size/' | wc -l | tr -d ' ')
  PXBA=$(echo "$PXA" | awk '{ n = split($1, x, ";"); d = 1; b = 1; for (i = 1; i <= n; i++) { if (x[i] == "differing=0") d = 0; if (x[i] == "bad=0") b = 0 } if (NF && (d || b)) c++ } END { print c + 0 }')
  echo "A-5 pixels [$a]: $(echo $PXA)"
  if [ "$AOK" != 1 ]; then VA5="INVALID"
  elif [ "$PXBA" != 0 ] && [ "$PXSA" != 0 ]; then VA5="NOT MET (size: $PXSA of $PXNA launches changed size after the frame's first draw; pixels: $PXBA of $PXNA launches differ; a miss caused only by size does not count until the saved PNGs are read)"
  elif [ "$PXBA" != 0 ]; then VA5="NOT MET (pixels: $PXBA of $PXNA launches have a frame that is not the settled screen)"
  else VA5="MET"; fi
  echo "A-5[$a]: $VA5: $PXBA of $PXNA launches differ"
  echo "A-5[$a] $VA5" >> verdicts.extra
}
ba5 cf-a5-loadfirst
ba5 cf-a5-ioread
ba5 cf-a5-loadfirst-ioread

echo "== verdicts"
echo "A-1 $V1"
echo "A-2 $V2"
echo "A-2b $V2B"
echo "A-3 $V3"
echo "A-4 $V4"
echo "A-5 $V5"
echo "A-6 $V6"
echo "A-7 $V7"
echo "A-8 $V8"
# A6b's per-arm lines (only for the arms that ran).
if [ -f verdicts.extra ]; then cat verdicts.extra; fi
