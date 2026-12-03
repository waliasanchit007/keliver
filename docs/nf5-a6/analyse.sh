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
#               unmeasured launch; arms: native guest cf-cachefirst cf-parallel cf-throttle cf-noframe
#               cf-shell cf-a5
#   a7.txt      the A-7 sequence's results file (every cold line labelled by a6_case)
#   ios.txt     scripts/keliver-nf5-a6-ios-sim.sh's per-launch lines (gate A-8)
D=${1:?usage: sh analyse.sh <dir>}
N=${N:-10}
NA5=${NA5:-5}
cd "$D" || exit 1

# At least 80% of the measured launches must be valid: 8 of 10, 4 of 5.
need() { awk -v n="$1" 'BEGIN { x = n * 0.8; i = int(x); if (i < x) i++; print i }'; }

# One row per cold line of $1 (the first dropped when $2 is 1): these columns, "-" when absent.
#  1 dataDrawn  2 frameDrawn  3 tookOver  4 frame  5 handOff  6 rec  7 draws  8 a5px  9 keyDiff
#  10 case  11 n_frameReadMs  12 n_frameOpenMs  13 lookup  14 lookupDone  15 startMode
COLS="dataDrawn frameDrawn tookOver a6_frame a6_handOff a6_rec a6_draws a6_a5px a6_keyDiff a6_case n_frameReadMs n_frameOpenMs a6_lookup lookupDone a6_startMode"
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
  printf "%s / p90 %s / %s-%s (n=%d) [%s ]\n", m, a[p], a[1], a[NR], NR, s }'; }
# The median alone ("" when none).
med() { sort -n | awk '{ a[NR] = $1 } END { if (NR) print (NR % 2) ? a[(NR + 1) / 2] : (a[NR / 2] + a[NR / 2 + 1]) / 2 }'; }

# The arms' tables (<arm>.rows), measured launches only, and the count of cold lines.
for a in native guest cf-cachefirst cf-parallel cf-throttle cf-noframe cf-shell cf-a5; do
  rm -f $a.rows
  [ -f $a.txt ] && table $a.txt 1 > $a.rows
done
[ -f a7.txt ] && table a7.txt 0 > a7.rows
# grep -c prints 0 (and fails) when nothing matches.
lines() { grep -c '"cold"' $1.txt 2>/dev/null; }

# The valid rows of an arm, by its kind (README, "When an arm counts"), on stdout.
#   plain: the guest's data drawn            hit: a frame read, drawn, and handed off at Ready
#   lookup: a frame read and handed off at Ready (drawn or not: the lookup may come too late)
#   noframe: no frame read, none drawn, the guest's data drawn
valid() { # arm kind
  [ -f $1.rows ] || return 0
  case $2 in
    plain) awk '$1 != "-"' $1.rows ;;
    hit) awk '$4 == "hit" && $5 == "Ready" && $2 != "-" && $3 != "-"' $1.rows ;;
    lookup) awk '$4 == "hit" && $5 == "Ready" && $3 != "-"' $1.rows ;;
    noframe) awk '$4 ~ /^miss:/ && $2 == "-" && $1 != "-"' $1.rows ;;
    a5) awk '$4 == "hit" && $8 != "-" && $8 !~ /^missed/' $1.rows ;;
  esac
}

# Sets OK (1 when the arm counts) and VAL (its validity line).
validity() { # arm kind expected-measured-launches
  a=$1; n=$3; want=$(need $n)
  if [ ! -f $a.txt ]; then OK=0; VAL="NO DATA (no $a.txt)"; return; fi
  got=$(lines $a); v=$(valid $a $2 | wc -l | tr -d ' ')
  prime=$(table $a.txt 0 | head -1 | awk '{ print "frame=" $4 ", rec=" $6 }')
  why=""
  [ "$got" -ge $((n + 1)) ] || why="$why cold lines $got of $((n + 1));"
  [ "$v" -ge "$want" ] || why="$why valid launches $v of $n (need $want);"
  info="cold lines $got of $((n + 1)) (the first unmeasured: $prime); valid ($2) $v of $n"
  if [ -z "$why" ]; then OK=1; VAL="valid: $info"; else OK=0; VAL="INVALID:$why ($info)"; fi
}

# x <= y + d: "yes", "no", or "no data".
within() { awk -v x="$1" -v y="$2" -v d="$3" 'BEGIN { if (x == "" || y == "") print "no data"; else if (x + 0 <= y + d) print "yes"; else print "no" }'; }

echo "== NF5 A6 analysis of $(pwd) (N=$N, NA5=$NA5)"
for a in native guest cf-cachefirst cf-parallel cf-throttle cf-noframe cf-shell cf-a5; do
  [ -f $a.rows ] || { echo "-- $a: not run"; continue; }
  echo "-- $a: rows (dataDrawn frameDrawn tookOver frame handOff rec draws a5px keyDiff case readMs openMs lookup lookupDone startMode)"
  cat $a.rows
done

# ---------------------------------------------------------------------------------------------
echo "== the bar (pre-registered; README, \"The bar, fixed before the run\"). ms from the process start"
validity native plain $N; NOK=$OK; echo "native: $VAL"
validity guest plain $N; GOK=$OK; echo "guest: $VAL"
ND=$(valid native plain | awk '{ print $1 }' | med)
GD=$(valid guest plain | awk '{ print $1 }' | med)
echo "native dataDrawn: $(valid native plain | awk '{ print $1 }' | st)"
echo "guest dataDrawn (today): $(valid guest plain | awk '{ print $1 }' | st)"

verdict() { # gate, arms-ok (1/0), condition (yes/no/no data), text when not met
  if [ "$2" != 1 ]; then echo "INVALID"; elif [ "$3" = "no data" ]; then echo "NO DATA"; elif [ "$3" = yes ]; then echo "MET"; else echo "NOT MET${4:+ ($4)}"; fi
}

# A-1: cache-first, the frame's first draw within native's list-data frame + 400 ms.
validity cf-cachefirst hit $N; COK=$OK; echo "cf-cachefirst: $VAL"
CF=$(valid cf-cachefirst hit | awk '{ print $2 }' | med)
CT=$(valid cf-cachefirst hit | awk '{ print $3 }' | med)
echo "cf-cachefirst frameDrawn: $(valid cf-cachefirst hit | awk '{ print $2 }' | st)"
echo "cf-cachefirst tookOver: $(valid cf-cachefirst hit | awk '{ print $3 }' | st)"
ok=0; [ "$NOK" = 1 ] && [ "$COK" = 1 ] && ok=1
[ -f cf-cachefirst.txt ] && [ -f native.txt ] || ok=nodata
c=$(within "$CF" "$ND" 400)
if [ $ok = nodata ]; then V1="NO DATA"; else V1=$(verdict A-1 $ok "$c"); fi
echo "A-1: $V1: the frame's first draw (median frameDrawn) $CF <= native's list-data frame (median dataDrawn) $ND + 400: $c"

# A-2: parallel with the bench's local lookup: first content (the frame's draw, or the guest's swap
# when the frame never drew) within native + 400 ms.
validity cf-parallel lookup $N; POK=$OK; echo "cf-parallel: $VAL"
PF=$(valid cf-parallel lookup | awk '{ print ($2 != "-") ? $2 : $3 }' | med)
echo "cf-parallel first content: $(valid cf-parallel lookup | awk '{ print ($2 != "-") ? $2 : $3 }' | st);" \
  "frame drawn in $(valid cf-parallel lookup | awk '$2 != "-"' | wc -l | tr -d ' ') launches;" \
  "lookupDone $(valid cf-parallel lookup | awk '$14 != "-" { print $14 }' | st)"
ok=0; [ "$NOK" = 1 ] && [ "$POK" = 1 ] && ok=1
[ -f cf-parallel.txt ] && [ -f native.txt ] || ok=nodata
c=$(within "$PF" "$ND" 400)
if [ $ok = nodata ]; then V2="NO DATA"; else V2=$(verdict A-2 $ok "$c"); fi
echo "A-2: $V2: first content (median) $PF <= native's $ND + 400: $c"

# A-2b: parallel with the throttled lookup: the frame's first draw at least 300 ms before the
# guest took over (0 when the frame never drew), median of the launches.
validity cf-throttle lookup $N; TOK=$OK; echo "cf-throttle: $VAL"
TL=$(valid cf-throttle lookup | awk '{ print ($2 != "-") ? $3 - $2 : 0 }' | med)
echo "cf-throttle lead (tookOver - frameDrawn, 0 without a frame): $(valid cf-throttle lookup | awk '{ print ($2 != "-") ? $3 - $2 : 0 }' | st);" \
  "frame drawn in $(valid cf-throttle lookup | awk '$2 != "-"' | wc -l | tr -d ' ') launches;" \
  "lookupDone $(valid cf-throttle lookup | awk '$14 != "-" { print $14 }' | st);" \
  "tookOver $(valid cf-throttle lookup | awk '{ print $3 }' | st)"
c=$(awk -v x="$TL" 'BEGIN { if (x == "") print "no data"; else if (x + 0 >= 300) print "yes"; else print "no" }')
if [ ! -f cf-throttle.txt ]; then V2B="NO DATA"; else V2B=$(verdict A-2b $TOK "$c" "decision 8: its options (b) or (c), SHOW_BEFORE_COMPUTE.md 2.8"); fi
echo "A-2b: $V2B: median lead $TL >= 300: $c"

# A-3: the guest took over (cache-first) not later than today's data frame (guest dataDrawn).
ok=0; [ "$GOK" = 1 ] && [ "$COK" = 1 ] && ok=1
[ -f cf-cachefirst.txt ] && [ -f guest.txt ] || ok=nodata
c=$(within "$CT" "$GD" 0)
if [ $ok = nodata ]; then V3="NO DATA"; else V3=$(verdict A-3 $ok "$c"); fi
echo "A-3: $V3: took over (median tookOver, cf-cachefirst) $CT <= today's data frame (median guest dataDrawn) $GD:" \
  "$c; difference $(awk -v x="$CT" -v y="$GD" 'BEGIN { if (x != "" && y != "") print x - y; else print "-" }') ms" \
  "(reported beside it: cf-parallel's tookOver $(valid cf-parallel lookup | awk '{ print $3 }' | med))"

# A-4: no frame (a new session each launch: every frame deleted), the guest's data drawn not
# slower than today by more than 10 ms.
validity cf-noframe noframe $N; NFOK=$OK; echo "cf-noframe: $VAL"
NF=$(valid cf-noframe noframe | awk '{ print $1 }' | med)
echo "cf-noframe dataDrawn: $(valid cf-noframe noframe | awk '{ print $1 }' | st)"
ok=0; [ "$GOK" = 1 ] && [ "$NFOK" = 1 ] && ok=1
[ -f cf-noframe.txt ] && [ -f guest.txt ] || ok=nodata
c=$(within "$NF" "$GD" 10)
if [ $ok = nodata ]; then V4="NO DATA"; else V4=$(verdict A-4 $ok "$c"); fi
echo "A-4: $V4: no frame (median dataDrawn, cf-noframe) $NF <= today's $GD + 10: $c"

# A-5: in every launch that drew the frame (the frame arms), the first state after the frame is
# the guest's tree with its data (D): never nothing (N) or its tree without the data (L) between;
# and with the whole frame (cf-a5) the swap's two images do not differ by a pixel.
a5check() { # rows on stdin -> "checked bad [reasons]"
  awk '
    function bad(s,   n, r, i, x, seen) {
      n = split(s, r, ","); seen = 0
      for (i = 1; i <= n; i++) {
        x = substr(r[i], 1, 1)
        if (!seen) { if (x == "F") seen = 1; continue }
        if (x == "F") continue
        if (x == "D") return ""
        return x "-after-F"
      }
      return seen ? "no-D-after-F" : "no-F"
    }
    $7 != "-" { why = bad($7); if (why == "no-F") next; n++; if (why != "") { b++; r = r " " NR ":" why } }
    END { print n + 0, b + 0, r }'
}
ALLROWS=""
for a in cf-cachefirst cf-parallel cf-throttle cf-shell cf-a5; do [ -f $a.rows ] && ALLROWS="$ALLROWS $a.rows"; done
if [ -n "$ALLROWS" ]; then set -- $(cat $ALLROWS | awk '$4 == "hit"' | a5check); else set -- 0 0; fi
A5N=$1; A5B=$2; shift 2; A5WHY="$*"
echo "A-5 draws: launches that drew the frame: $A5N; with N or L between the frame and the guest's data: $A5B${A5WHY:+ (row:reason $A5WHY)}"
validity cf-a5 a5 $NA5; A5OK=$OK; echo "cf-a5: $VAL"
PX=$(valid cf-a5 a5 | awk '{ split($8, p, ";"); sub(/differing=/, "", p[1]); print p[1] }')
PXN=$(echo "$PX" | awk 'NF' | wc -l | tr -d ' ')
PXB=$(echo "$PX" | awk 'NF && $1 != "0"' | wc -l | tr -d ' ')
echo "A-5 pixels (cf-a5, a5px per launch): $(valid cf-a5 a5 | awk '{ print $8 }' | tr '\n' ' ')"
if [ "$A5N" = 0 ] && [ ! -f cf-a5.txt ]; then V5="NO DATA"
elif [ "$A5N" -lt "$(need $N)" ]; then V5="INVALID"
elif [ "$A5B" != 0 ]; then V5="NOT MET (draws: $A5B of $A5N launches)"
elif [ ! -f cf-a5.txt ]; then V5="NO DATA (pixels)"
elif [ "$A5OK" != 1 ]; then V5="INVALID (pixels)"
elif [ "$PXB" != 0 ]; then V5="NOT MET (pixels: $PXB of $PXN launches differ)"
else V5="MET"; fi
echo "A-5: $V5: draws $A5B of $A5N launches bad; pixels $PXB of $PXN launches differ"

# A-6: reported: the store's open (session) and the frame's read, check and decode, main thread.
echo "A-6 (reported): frame read, hit (n_frameReadMs, cf-cachefirst): $(valid cf-cachefirst hit | awk '$11 != "-" { print $11 }' | st)"
echo "A-6 (reported): store open (n_frameOpenMs, cf-cachefirst): $(valid cf-cachefirst hit | awk '$12 != "-" { print $12 }' | st)"
echo "A-6 (reported): store open after a session change, every frame deleted (n_frameOpenMs, cf-noframe): $(valid cf-noframe noframe | awk '$12 != "-" { print $12 }' | st)"
if [ -f cf-cachefirst.rows ]; then V6="REPORTED"; else V6="NO DATA"; fi

# A-7: each case's launch: no frame drawn, a miss, and the miss's key diff names the field. The
# control (the default configuration again, after the re-priming launches) must draw a frame.
V7=MET; A7SEEN=0
if [ ! -f a7.rows ]; then V7="NO DATA"; else
  for c in fontscale:configuration.fontScale locale:configuration.locale dark:configuration.night \
      signout:session deeplink:route release:release control:-; do
    label=${c%%:*}; field=${c#*:}
    row=$(awk -v l="$label" '$10 == l' a7.rows | head -1)
    if [ -z "$row" ]; then echo "A-7 $label: NO DATA (no launch labelled $label)"; V7=INVALID; continue; fi
    A7SEEN=$((A7SEEN + 1))
    res=$(echo "$row" | awk -v f="$field" '{
      if (f == "-") { ok = ($4 == "hit" && $2 != "-"); print (ok ? "pass" : "FAIL"), "frame=" $4, "frameDrawn=" $2; exit }
      named = 0; n = split($9, k, "|"); for (i = 1; i <= n; i++) if (k[i] == f) named = 1
      ok = ($2 == "-" && $4 ~ /^miss:/ && named)
      print (ok ? "pass" : "FAIL"), "frame=" $4, "frameDrawn=" $2, "keyDiff=" $9, "(expects " f ")" }')
    echo "A-7 $label: $res"
    case "$res" in pass*) ;; *) [ "$V7" = MET ] && V7="NOT MET" ;; esac
  done
fi
echo "A-7: $V7"

# A-8: iOS simulator (ios.txt): the same ordering (the frame's first draw before the guest took
# over, in every valid launch), A-4 (no frame not slower than today by more than 10 ms) and A-5
# (the draws, and the pixels when the launches recorded them); A-1 and A-3 reported.
if [ ! -f ios.txt ]; then V8="NO DATA"; echo "A-8: NO DATA (no ios.txt)"; else
  iosv() { # arm key -> values of the arm's valid lines
    awk -v a="$1" -v k="$2" '
      function kv(key,   i, p) { for (i = 3; i <= NF; i++) { p = index($i, "="); if (substr($i, 1, p - 1) == key) return substr($i, p + 1) } return "-" }
      $1 != a { next }
      a == "cf" && !(kv("frame") == "hit" && kv("handOff") == "Ready" && kv("frameDrawn") != "-" && kv("tookOver") != "-") { next }
      a == "noframe" && !(kv("frame") ~ /^miss:/ && kv("frameDrawn") == "-") { next }
      { v = kv(k); if (v != "-") print v }' ios.txt
  }
  INN=$(iosv native firstFrame | wc -l | tr -d ' '); IGN=$(iosv guest firstFrame | wc -l | tr -d ' ')
  ICN=$(iosv cf frameDrawn | wc -l | tr -d ' '); INF=$(iosv noframe firstFrame | wc -l | tr -d ' ')
  W=$(need $N)
  echo "A-8 iOS: native first-frame $(iosv native firstFrame | st)"
  echo "A-8 iOS: guest first-frame (today) $(iosv guest firstFrame | st)"
  echo "A-8 iOS: cf frameDrawn $(iosv cf frameDrawn | st)"
  echo "A-8 iOS: cf tookOver $(iosv cf tookOver | st)"
  echo "A-8 iOS: noframe first-frame $(iosv noframe firstFrame | st)"
  echo "A-8 iOS: cf read (readMs) $(iosv cf readMs | st); open (openMs) $(iosv cf openMs | st)"
  INM=$(iosv native firstFrame | med); IGM=$(iosv guest firstFrame | med)
  ICF=$(iosv cf frameDrawn | med); ICT=$(iosv cf tookOver | med); INM2=$(iosv noframe firstFrame | med)
  ORD=$(awk '
      function kv(key,   i, p) { for (i = 3; i <= NF; i++) { p = index($i, "="); if (substr($i, 1, p - 1) == key) return substr($i, p + 1) } return "-" }
      $1 == "cf" && kv("frame") == "hit" && kv("handOff") == "Ready" && kv("frameDrawn") != "-" && kv("tookOver") != "-" {
        n++; if (kv("frameDrawn") + 0 < kv("tookOver") + 0) k++ }
      END { print k + 0, n + 0 }' ios.txt)
  set -- $ORD; OK8=$1; ON8=$2
  set -- $(awk '$1 == "cf" { f = "-"; d = "-"; for (i = 3; i <= NF; i++) { split($i, p, "="); if (p[1] == "frame") f = p[2]; if (p[1] == "draws") d = p[2] }
      if (f == "hit") print "x x x hit x x " d }' ios.txt | a5check)
  I5N=$1; I5B=$2
  IPX=$(awk '$1 == "cf" { for (i = 3; i <= NF; i++) { split($i, p, "="); if (p[1] == "px" && p[2] != "-") print p[2] "=" p[3] } }' ios.txt)
  IPXB=$(echo "$IPX" | awk -F'[=;]' 'NF && $1 == "differing" && $2 != "0"' | wc -l | tr -d ' ')
  IPXN=$(echo "$IPX" | awk 'NF' | wc -l | tr -d ' ')
  A4I=$(within "$INM2" "$IGM" 10)
  echo "A-8 ordering: the frame drawn before the guest took over in $OK8 of $ON8 valid launches"
  echo "A-8 A-4: noframe first-frame $INM2 <= guest $IGM + 10: $A4I"
  echo "A-8 A-5: draws bad in $I5B of $I5N launches; pixels differ in $IPXB of $IPXN launches that recorded them"
  echo "A-8 reported: A-1 frameDrawn $ICF vs native first-frame $INM (+400: $(within "$ICF" "$INM" 400));" \
    "A-3 tookOver $ICT vs guest first-frame $IGM ($(within "$ICT" "$IGM" 0))"
  if [ "$INN" -lt "$W" ] || [ "$IGN" -lt "$W" ] || [ "$ICN" -lt "$W" ] || [ "$INF" -lt "$W" ]; then
    V8="INVALID (valid launches: native $INN, guest $IGN, cf $ICN, noframe $INF; need $W each)"
  elif [ "$OK8" != "$ON8" ]; then V8="NOT MET (ordering: $OK8 of $ON8)"
  elif [ "$A4I" != yes ]; then V8="NOT MET (A-4)"
  elif [ "$I5B" != 0 ]; then V8="NOT MET (A-5 draws)"
  elif [ "$IPXB" != 0 ]; then V8="NOT MET (A-5 pixels)"
  else V8="MET"; fi
  echo "A-8: $V8"
fi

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
