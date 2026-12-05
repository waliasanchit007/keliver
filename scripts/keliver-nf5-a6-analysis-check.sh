#!/usr/bin/env bash
#
# keliver-nf5-a6-analysis-check — the self-test of NF5 A6's pre-registered analysis
# (docs/nf5-a6/analyse.sh; docs/nf5-a6/README.md, "The dry run"). No device and no build:
#
#   bash scripts/keliver-nf5-a6-analysis-check.sh
#
# Generates synthetic runs (every arm's file, A-7's, the iOS lines), runs analyse.sh (N=5, NA5=3) on
# each, and compares what it prints with what the rules say:
#   - the whole run met / mixed / empty: every gate MET / one of each outcome / NO DATA;
#   - every numeric bar exactly AT its bar (MET) and 1 ms over (NOT MET): A-1 (+400, and a swapped
#     frameDrawn/tookOver column), A-2 (+400; the tookOver fallback), A-2b (lead 300), A-3 (0 ms, +1),
#     A-4 (+10) and A-8's A-4, each with the printed medians, so a wrong column or a wrong median
#     fails here and not only a crash;
#   - the validity rules: a failed lookup, a lookup faster than its model, a frame in the no-frame
#     arm, miss:Closed, a configuration override left on, a hit launch that handed off by timeout
#     (stays in), a pixel result with a bad frame (A-5 NOT MET) or a differing pixel.
# Each expectation is either `V:<verdict line>` (the "== verdicts" block has it) or `T:<text>` (the
# output has it). Exits non-zero on any difference, or if the analysis printed an error. The runs and
# outputs are in build/keliver-nf5-a6-analysis-check/.
set -euo pipefail
NAME=keliver-nf5-a6-analysis-check
ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd -P)"
# `--reanalyse <dir> [N] [NA5]`: analyse.sh on a pulled run's outputs (on this Mac's sh and awk), the
# whole report on stdout; for rerunning a pulled `out/` after an analysis fix.
if [ "${1:-}" = --reanalyse ]; then
  N="${3:-10}" NA5="${4:-5}" exec sh "$ROOT/docs/nf5-a6/analyse.sh" "${2:?--reanalyse needs a directory}"
fi
WORK="$ROOT/build/$NAME"
rm -rf "$WORK"
mkdir -p "$WORK"

ts=1764800000000
emit() { ts=$((ts + 10000)); printf '%s %s\n' "$ts" "$2" >> "$1"; }

defaults() {
  NAT=1120; GUE=1520; GNF=1520          # native, guest (with cf-cachefirst), guest-nf (with cf-noframe): dataDrawn
  GOVER="-"                              # configuration override on the guest rows
  CFF=410; CFT=1500                      # cf-cachefirst: frameDrawn, tookOver
  PF=455; PT=1500; PFAIL=0               # cf-parallel: frameDrawn ("" = never drew), tookOver; rows with a failed lookup
  TF=1060; TT=1500; TDONE=1430; THAND=Ready   # cf-throttle
  TIT=2600                               # cf-throttle-items tookOver
  NFD=1528; NFFRAME="miss:Absent"        # cf-noframe: dataDrawn, frame
  A5SIZEN=0; A5MISSN=0; B5SIZEN=0       # cf-a5 / a5b ioread: launches with a size change after the first F draw / with no image (missed)
  A5BADN=0; A5DIFFN=0                   # cf-a5: measured launches with a bad frame / a differing pixel
  A7BAD=""                               # an A-7 case to break
  A7NOOP=""                              # a configuration case whose override changed nothing (its a6_cfg = the default's)
  BARMS=0; BPRE=1                        # A6b's arms generated; BPRE=0: the prestart arms' launches carry no prestartUsed mark
  B5=0; B5BADN=0; NONATIVE=0             # the a5b arms; ioread's first B5BADN launches with a bad frame; stageA's native absent
  BFD=300; BNODRAWN=0                    # the hit arms' frameDrawn; cf-loadfirst's first launches whose frame never drew
  GC=1500; GCL=1500; GDN=1500; GDL=1500; GP=1400   # A6b guests: guest-c, guest-cl (loadfirst), guest-d, guest-dl, guest-prestart dataDrawn
  BT=1500; BNFD=1510; BPT=1400; BPNF=1410   # A6b arms: hit arms' tookOver, no-frame dataDrawn, prestart's tookOver / no-frame
  INM=300; IGU=640; IGN=640; ICF=255; ICT=645; INF=645; IPXBADN=0; IPXFEWN=0   # iOS
  CFMISSN=0                              # cf-cachefirst: measured launches that are a miss (dropped)
  ROUND0LOST=0; RERUN=0                  # cf-throttle: its round-0 launch lost; a stage rerun (an earlier run's TIMEOUT in run.log)
  ICFNODRAWN=0; ICNOTOOKN=0              # iOS cf: launches whose frame never drew / that never took over
  CFNODRAWN=0; CFNOTOOKN=0              # cf-cachefirst: measured launches whose frame never drew / that never took over
  TROWS=5                                # cf-throttle: measured rows present (fewer = lost cold lines, with a TIMEOUT in run.log)
  GUELIST=""; NATLIST=""                 # spread values for guest / native (their median differs from mean, min, max)
}

plain() { # file cold dataDrawn override [values] [extra json fields, each with a leading comma]
  emit "$1" "{\"cold\":\"$2\",\"dataDrawn\":9999,\"a6_cfgOverride\":\"-\"${6:-}}"
  local v
  for v in ${5:-$3 $3 $3 $3 $3}; do emit "$1" "{\"cold\":\"$2\",\"dataDrawn\":$v,\"a6_cfgOverride\":\"$4\"${6:-}}"; done
}

# cf <file> <frameDrawn|""> <tookOver|""> <handOff> <frame> <lookupjson> <a5px|"">
cf_row() {
  local f="" t="" d=9999 a=""
  [ -n "$2" ] && f="\"frameDrawn\":$2,"
  [ -n "$3" ] && t="\"tookOver\":$3," && d=$(($3 + 5))
  [ -n "$7" ] && a=",\"a6_a5px\":\"$7\""
  emit "$1" "{\"cold\":\"guest\",${f}${t}\"dataDrawn\":$d,\"n_frameReadMs\":2.2,\"n_frameOpenMs\":0.8,\"n_frameStoreInitMs\":1.5,\"n_frameComposeMs\":9.1,\"a6_draws\":\"F@1x2,D@2x2\",\"a6_frame\":\"$5\",\"a6_handOff\":\"$4\",\"a6_rec\":\"written:5120\",\"a6_cfgOverride\":\"-\"$6$a}"
}

gen() { # dir
  local d=$1 k look
  mkdir -p "$d"
  # run.log as run.sh writes it: a START line per stage; a rerun appends another START (the earlier run's TIMEOUTs stay).
  echo "START stageA 06:00:00" > "$d/run.log"
  if [ "$RERUN" = 1 ]; then
    echo "TIMEOUT 06:01:00 cf-throttle -e form guest -e x cachedframe,throttle" >> "$d/run.log"
    echo "START stageA 06:20:00" >> "$d/run.log"
  fi
  plain "$d/native.txt" native "$NAT" "-" "$NATLIST"
  plain "$d/guest.txt" guest "$GUE" "$GOVER" "$GUELIST"
  plain "$d/guest-nf.txt" guest "$GNF" "-"
  # cf-cachefirst and cf-shell: one unmeasured row (a miss, as the first launch of an arm may be), then five hits.
  cf_row "$d/cf-cachefirst.txt" "" 9999 Ready "miss:Absent" "" ""
  cf_row "$d/cf-shell.txt" "" 9999 Ready "miss:Absent" "" ""
  local ff tt fr
  for k in 1 2 3 4 5; do
    ff=$CFF; [ "$k" -le "$CFNODRAWN" ] && ff=""
    tt=$CFT; [ "$k" -gt $((5 - CFNOTOOKN)) ] && tt=""
    fr=hit; [ "$k" -le "$CFMISSN" ] && fr="miss:Absent"
    cf_row "$d/cf-cachefirst.txt" "$ff" "$tt" Ready "$fr" ",\"n_a6TotalMs\":19.5,\"n_a6StartMs\":14.9,\"n_a6ConfigMs\":0.3,\"n_a6RecorderMs\":1.6,\"n_a6PrefsMs\":0.2" ""
    cf_row "$d/cf-shell.txt" 300 1500 Ready hit "" ""
  done
  # cf-parallel: the local lookup (330 ms), the first PFAIL launches' lookup failed.
  cf_row "$d/cf-parallel.txt" "" 9999 Ready hit ",\"lookupStart\":210,\"lookupDone\":330,\"a6_lookup\":\"showCached\"" ""
  for k in 1 2 3 4 5; do
    look=showCached; [ "$k" -le "$PFAIL" ] && look=failed
    cf_row "$d/cf-parallel.txt" "$PF" "$PT" Ready hit ",\"lookupStart\":210,\"lookupDone\":330,\"a6_lookup\":\"$look\"" ""
  done
  # cf-throttle and cf-throttle-items: the model's lookup (1,211 ms).
  local tl=",\"lookupStart\":210,\"lookupDone\":$TDONE,\"a6_lookup\":\"showCached\",\"a6_lookupDelayMs\":1211"
  if [ "$ROUND0LOST" = 1 ]; then
    # round 0 (the unmeasured launch) timed out: no line, and run.log's TIMEOUT carries `--es a6cfg -`
    echo "TIMEOUT 06:00:30 cf-throttle -e form guest -e x cachedframe,throttle --es a6cfg -" >> "$d/run.log"
  else
    cf_row "$d/cf-throttle.txt" "" 9999 Ready hit "$tl" ""
  fi
  cf_row "$d/cf-throttle-items.txt" "" 9999 Ready hit "$tl" ""
  for k in 1 2 3 4 5; do
    # A lost cold line (a TIMEOUT) writes nothing: the row is missing and run.log says so.
    if [ "$k" -le "$TROWS" ]; then cf_row "$d/cf-throttle.txt" "$TF" "$TT" "$THAND" hit "$tl" ""; else
      echo "TIMEOUT 06:10:0$k cf-throttle -e form guest -e x cachedframe,throttle" >> "$d/run.log"
    fi
    cf_row "$d/cf-throttle-items.txt" "$TF" "$TIT" Ready hit "$tl" ""
  done
  # cf-noframe.
  emit "$d/cf-noframe.txt" "{\"cold\":\"guest\",\"dataDrawn\":9999,\"a6_frame\":\"miss:Absent\",\"a6_cfgOverride\":\"-\"}"
  for _ in 1 2 3 4 5; do
    emit "$d/cf-noframe.txt" "{\"cold\":\"guest\",\"dataDrawn\":$NFD,\"n_frameOpenMs\":3.9,\"n_a6TotalMs\":4.2,\"n_a6StartMs\":3.1,\"n_a6ConfigMs\":0.4,\"n_a6RecorderMs\":0.6,\"n_a6PrefsMs\":0.1,\"a6_frame\":\"$NFFRAME\",\"a6_cfgOverride\":\"-\"}"
  done
  # cf-a5: NA5=3 measured launches after the unmeasured one.
  cf_row "$d/cf-a5.txt" 400 1500 Ready hit "" "differing=0;frames=40;post=30;bad=0;firstBad=-1;ink=100/100;of=1080x2400;png=a5-0"
  for k in 1 2 3; do
    local diff=0 bad=0
    [ "$k" -le "$A5DIFFN" ] && diff="77;box=0,300-1079,2399"
    [ "$k" -le "$A5BADN" ] && bad=2
    local px="differing=$diff;frames=40;post=30;bad=$bad;firstBad=$([ "$bad" = 0 ] && echo -1 || echo 31);ink=100/100;of=1080x2400;size0=1080x2400;state0=F;sizeChanged=false;png=a5-$k"
    # A5SIZEN: a size change after the first draw of the frame (BAD, with evidence), as the A6b kit now records it
    [ "$k" -le "$A5SIZEN" ] && px="differing=size;frames=40;post=30;bad=3;firstBad=0;ink=100/100;of=1080x2300;size0=1080x2400;state0=F;sizeChanged=true;png=a5-$k"
    # A5MISSN: no image at all (the kit's remaining `missed`)
    [ "$k" -le "$A5MISSN" ] && px="missed:frames=0;firstF=never"
    cf_row "$d/cf-a5.txt" 410 1500 Ready hit "" "$px"
  done
  # A-7.
  local c field cfg dflt="w=384;h=816;density=1.88;fontScale=1.00;locale=en-GB;night=yes"
  for c in fontscale:configuration.fontScale locale:configuration.locale dark:configuration.night \
      signout:session deeplink:route release:release; do
    field=${c#*:}; [ "$A7BAD" = "${c%%:*}" ] && field=none
    # a configuration case carries a different a6_cfg than the default launch's (A7NOOP: no change at all)
    cfg=$dflt
    case ${c%%:*} in fontscale|locale|dark) [ "$A7NOOP" = "${c%%:*}" ] || cfg="$dflt;case=${c%%:*}" ;; esac
    emit "$d/a7.txt" "{\"cold\":\"guest\",\"dataDrawn\":1510,\"a6_case\":\"${c%%:*}\",\"a6_cfg\":\"$cfg\",\"a6_frame\":\"miss:Absent\",\"a6_keyDiff\":\"$field\"}"
  done
  emit "$d/a7.txt" "{\"cold\":\"guest\",\"frameDrawn\":434,\"tookOver\":1514,\"dataDrawn\":1519,\"a6_case\":\"control\",\"a6_cfg\":\"$dflt\",\"a6_frame\":\"hit\",\"a6_handOff\":\"Ready\"}"
  # A6b's ordering arms (BARMS=1): the codeLoadStart column, the prestart mark, the hit and no-frame arms.
  if [ "$BARMS" = 1 ]; then
    local pre=",\"prestartUsed\":5"; [ "$BPRE" = 0 ] && pre=""
    plain "$d/guest-c.txt" guest "$GC" "-" "" ",\"codeLoadStart\":430,\"contentSet\":240"
    plain "$d/guest-cl.txt" guest "$GCL" "-" "" ",\"codeLoadStart\":50,\"contentSet\":240"
    plain "$d/guest-d.txt" guest "$GDN" "-" "" ",\"codeLoadStart\":430"
    plain "$d/guest-dl.txt" guest "$GDL" "-" "" ",\"codeLoadStart\":50"
    plain "$d/guest-prestart.txt" guest "$GP" "-" "" ",\"prestartUsed\":5,\"codeLoadStart\":60"
    local arm ff
    for arm in cf-loadfirst cf-ioread cf-loadfirst-ioread; do
      cf_row "$d/$arm.txt" "" 9999 Ready "miss:Absent" ",\"codeLoadStart\":440" ""
      for k in 1 2 3 4 5; do
        # BNODRAWN: the first launches of cf-loadfirst whose frame never drew (the arm became the plain guest)
        ff=$BFD; [ "$arm" = cf-loadfirst ] && [ "$k" -le "$BNODRAWN" ] && ff=""
        cf_row "$d/$arm.txt" "$ff" "$BT" Ready hit ",\"codeLoadStart\":440,\"contentSet\":250,\"n_a6TotalMs\":3.1,\"n_a6StartMs\":2.5" ""
      done
    done
    # A5B (a5b stage): the pixel arms, NA5=3 measured launches after the unmeasured one.
    if [ "$B5" = 1 ]; then
      for arm in cf-a5-loadfirst cf-a5-ioread cf-a5-loadfirst-ioread; do
        cf_row "$d/$arm.txt" 400 1500 Ready hit "" "differing=0;frames=40;post=30;bad=0;firstBad=-1;ink=100/100;of=1080x2400;png=a5-$arm-0"
        for k in 1 2 3; do
          local b5bad=0; [ "$arm" = cf-a5-ioread ] && [ "$k" -le "$B5BADN" ] && b5bad=2
          local b5px="differing=0;frames=40;post=30;bad=$b5bad;firstBad=-1;ink=100/100;of=1080x2400;png=a5-$arm-$k"
          [ "$arm" = cf-a5-ioread ] && [ "$k" -le "$B5SIZEN" ] && b5px="differing=size;frames=40;post=30;bad=2;firstBad=0;ink=100/100;of=1080x2300;size0=1080x2400;state0=F;sizeChanged=true;png=a5-$arm-$k"
          cf_row "$d/$arm.txt" 410 1500 Ready hit "" "$b5px"
        done
      done
    fi
    [ "$NONATIVE" = 1 ] && rm -f "$d/native.txt"
    cf_row "$d/cf-prestart.txt" "" 9999 Ready "miss:Absent" "" ""
    for k in 1 2 3 4 5; do cf_row "$d/cf-prestart.txt" 300 "$BPT" Ready hit "$pre,\"codeLoadStart\":60" ""; done
    for arm in cf-loadfirst-nf cf-ioread-nf cf-loadfirst-ioread-nf cf-prestart-nf; do
      local p=""; [ "$arm" = cf-prestart-nf ] && p="$pre"
      local want=$BNFD; [ "$arm" = cf-prestart-nf ] && want=$BPNF
      emit "$d/$arm.txt" "{\"cold\":\"guest\",\"dataDrawn\":9999,\"a6_frame\":\"miss:Absent\",\"a6_cfgOverride\":\"-\"}"
      for k in 1 2 3 4 5; do emit "$d/$arm.txt" "{\"cold\":\"guest\",\"dataDrawn\":$want,\"a6_frame\":\"miss:Absent\",\"a6_cfgOverride\":\"-\"$p,\"codeLoadStart\":440}"; done
    done
  fi
  # iOS.
  local pxbad px
  for k in 1 2 3 4 5; do
    echo "native $k firstFrame=$INM" >> "$d/ios.txt"
    echo "guest $k firstFrame=$IGU" >> "$d/ios.txt"
    local fd=$ICF tk=$ICT
    [ "$k" -le "$ICFNODRAWN" ] && fd=-
    [ "$k" -gt $((5 - ICNOTOOKN)) ] && tk=-
    echo "cf $k firstFrame=$((ICT + 5)) frame=hit frameDrawn=$fd tookOver=$tk handOff=Ready draws=F@1x2 px=-" >> "$d/ios.txt"
    echo "guestnf $k firstFrame=$IGN" >> "$d/ios.txt"
    echo "noframe $k firstFrame=$INF frame=miss:Absent frameDrawn=- tookOver=- handOff=- draws=L@1x2 px=-" >> "$d/ios.txt"
  done
  for k in 1 2 3; do
    pxbad=0; [ "$k" -le "$IPXBADN" ] && pxbad=2
    px="differing=0;frames=40;post=30;bad=$pxbad;firstBad=-1;of=1170x2532"
    # a launch where the guest never took over: a few frames, none after the swap
    [ "$k" -le "$IPXFEWN" ] && px="differing=0;frames=3;post=0;bad=0;firstBad=-1;of=1170x2532"
    echo "cfpx $k firstFrame=700 frame=hit frameDrawn=260 tookOver=650 handOff=Ready draws=F@1x2 px=$px" >> "$d/ios.txt"
  done
}

failed=0
checks=0
# case <name> [VAR=value ...] -- <expectation ...>
case_() {
  local name=$1; shift
  defaults
  while [ "$1" != "--" ]; do printf -v "${1%%=*}" '%s' "${1#*=}"; shift; done
  shift
  local dir="$WORK/$name" out="$WORK/$name.out"
  if [ "$name" != empty ]; then gen "$dir"; else mkdir -p "$dir"; fi
  if ! N=5 NA5=3 sh "$ROOT/docs/nf5-a6/analyse.sh" "$dir" > "$out" 2>&1; then
    echo "$NAME: analyse.sh exited non-zero on $name; its output:" >&2; cat "$out" >&2; failed=1; return
  fi
  # An awk or shell error inside the analysis would not change its exit code: refuse its output.
  if grep -n -E 'awk:|syntax error|not found|unexpected|integer expression' "$out" >&2; then
    echo "$NAME: analyse.sh printed an error on $name (above)" >&2; failed=1
  fi
  sed -n '/^== verdicts$/,$p' "$out" | tail -n +2 > "$WORK/$name.verdicts"
  local e
  for e in "$@"; do
    checks=$((checks + 1))
    case "$e" in
      V:*) grep -qxF -- "${e#V:}" "$WORK/$name.verdicts" || { echo "$NAME: $name: no verdict line '${e#V:}' (see $WORK/$name.verdicts)" >&2; failed=1; } ;;
      T:*) grep -qF -- "${e#T:}" "$out" || { echo "$NAME: $name: the output lacks '${e#T:}' (see $out)" >&2; failed=1; } ;;
      N:*) ! grep -qF -- "${e#N:}" "$out" || { echo "$NAME: $name: the output has '${e#N:}' (see $out)" >&2; failed=1; } ;;
    esac
  done
}

ALLMET=("V:A-1 MET" "V:A-2 MET" "V:A-2b MET" "V:A-3 MET" "V:A-4 MET" "V:A-5 MET" "V:A-6 REPORTED" "V:A-7 MET" "V:A-8 MET")
case_ met -- "${ALLMET[@]}" \
  "T:the first unmeasured: frame=miss:Absent" "T:A-6 (reported): frame read, hit (n_frameReadMs, cf-cachefirst): 2.2 /" \
  "T:A-2b (reported, not judged): with /items throttled too, lead 1540 /"

# One gate of each outcome.
case_ mixed PFAIL=3 TF=1201 CFT=1521 NFD=1531 A5BADN=1 A7BAD=signout INF=651 -- \
  "V:A-1 MET" "V:A-2 INVALID" "V:A-2b NOT MET (option (c), by decision 8 (2026-11-24))" \
  "V:A-3 NOT MET" "V:A-4 NOT MET" "V:A-5 NOT MET (pixels: 1 of 3 launches have a frame that is not the settled screen)" \
  "V:A-6 REPORTED" "V:A-7 NOT MET" "V:A-8 NOT MET (A-4)" \
  "T:EXCLUDED: row 1: lookup failed; row 2: lookup failed; row 3: lookup failed;"

case_ empty -- "V:A-1 NO DATA" "V:A-2 NO DATA" "V:A-2b NO DATA" "V:A-3 NO DATA" "V:A-4 NO DATA" "V:A-5 NO DATA" \
  "V:A-6 NO DATA" "V:A-7 NO DATA" "V:A-8 NO DATA"

# A-1: frameDrawn <= native + 400, and the column is frameDrawn, not tookOver.
case_ a1-at NAT=1000 CFF=1400 -- "V:A-1 MET" "T:(median of frameDrawn, else tookOver, else a miss) 1400 <= native's list-data frame (median dataDrawn) 1000 + 400: yes"
case_ a1-over NAT=1000 CFF=1401 -- "V:A-1 NOT MET" "T:(median of frameDrawn, else tookOver, else a miss) 1401 <= native's list-data frame (median dataDrawn) 1000 + 400: no"
case_ a1-swapped NAT=1000 CFF=1401 CFT=100 -- "V:A-1 NOT MET" "V:A-3 MET"
# A-2: first content (frameDrawn, else tookOver) <= native + 400.
case_ a2-at NAT=1000 PF=1400 -- "V:A-2 MET" "T:first content (median) 1400 <= native's 1000 + 400: yes"
case_ a2-over NAT=1000 PF=1401 -- "V:A-2 NOT MET"
case_ a2-fallback NAT=1000 PF= PT=1400 -- "V:A-2 MET" "T:first content (median) 1400 <= native's 1000 + 400: yes"
case_ a2-fallback-over NAT=1000 PF= PT=1401 -- "V:A-2 NOT MET"
# A-2b: median lead (tookOver - frameDrawn) >= 300; a launch that took over by a timeout stays in.
case_ a2b-at TF=1200 TT=1500 -- "V:A-2b MET" "T:median lead 300 >= 300: yes"
case_ a2b-under TF=1201 TT=1500 -- "V:A-2b NOT MET (option (c), by decision 8 (2026-11-24))" "T:median lead 299 >= 300: no"
case_ a2b-timeout TF=1200 TT=1500 THAND=HandoffTimeout -- "V:A-2b MET" "T:handOff: HandoffTimeout=5"
case_ a2b-model-too-fast TDONE=1300 -- "V:A-2b INVALID" "T:lookup took 1090 ms, under the model 1211;"
# A-3: tookOver <= today's data frame, no tolerance.
case_ a3-at GUE=1500 CFT=1500 -- "V:A-3 MET" "T:difference 0 ms"
case_ a3-over GUE=1500 CFT=1501 -- "V:A-3 NOT MET" "T:difference 1 ms"
# A-4: no frame <= today's (the guest alternating with it) + 10.
case_ a4-at GNF=1500 NFD=1510 -- "V:A-4 MET" "T:(median guest-nf dataDrawn) 1500 + 10: yes"
case_ a4-over GNF=1500 NFD=1511 -- "V:A-4 NOT MET" "T:difference 11 ms"
# A-5: pixels, every frame.
case_ a5-bad-frame A5BADN=1 -- "V:A-5 NOT MET (pixels: 1 of 3 launches have a frame that is not the settled screen)"
case_ a5-differing A5DIFFN=1 -- "V:A-5 NOT MET (pixels: 1 of 3 launches have a frame that is not the settled screen)"
# A-8 (iOS).
case_ a8-at IGN=640 INF=650 -- "V:A-8 MET"
case_ a8-over IGN=640 INF=651 -- "V:A-8 NOT MET (A-4)"
case_ a8-order ICF=650 ICT=645 -- "V:A-8 NOT MET (ordering: 0 of 5)"
case_ a8-px IPXBADN=1 -- "V:A-8 NOT MET (A-5 pixels)"
case_ a8-few-frames IPXFEWN=1 -- "T:A-8: INVALID" "T:cfpx 2 need 3"
# N1: a lost cold line is reported, not judged; the 80% rule decides (4 of 5 stays, 3 of 5 does not).
case_ n1-one-lost TROWS=4 -- "V:A-2b MET" "T:LOST 1 cold line(s)" "T:TIMEOUTs in run.log (latest run): 1" "T:LATEST run of each stage: 1 (run.log holds 1 in all"
case_ n1-two-lost TROWS=3 -- "V:A-2b INVALID" "T:valid launches 3 of 5 (need 4);" "T:LOST 2 cold line(s)"
# L1: a frame that never drew, or no take-over, is a RESULT: kept, counted as a miss of the bar.
case_ l1-nodraw-3 NAT=1000 CFF=410 CFT=1500 CFNODRAWN=3 -- "V:A-1 NOT MET" "T:the frame never drew in 3, no tookOver in 0" "T:(median of frameDrawn, else tookOver, else a miss) 1500 <="
case_ l1-nodraw-2 NAT=1000 CFF=410 CFT=1500 CFNODRAWN=2 -- "V:A-1 MET" "T:the frame never drew in 2"
case_ l1-notook-3 CFNOTOOKN=3 -- "V:A-3 NOT MET" "V:A-1 MET" "T:no tookOver in 3" "T:valid (hit) 5 of 5"
# L-A: an iOS cf launch whose frame never drew, or that never took over, is judged: it fails the ordering.
case_ la-ios-nodraw ICFNODRAWN=2 -- "V:A-8 NOT MET (ordering: 3 of 5)" "T:A-8 ordering: the frame drawn before the guest took over in 3 of 5 hit launches" "T:cf frame never drew in 2, no tookOver in 0"
case_ la-ios-notook ICNOTOOKN=1 -- "V:A-8 NOT MET (ordering: 4 of 5)" "T:no tookOver in 1"
# L-B: a lost round-0 launch must not shift the arm: no measured row is taken for the unmeasured one.
case_ lb-round0-lost ROUND0LOST=1 -- "V:A-2b MET" "T:valid (throttle) 5 of 5" "T:round 0, the unmeasured launch, was lost" "T:LOST 1 cold line(s)"
# L-E: only the latest run of a stage counts its TIMEOUTs (run.log is appended to).
case_ le-rerun RERUN=1 -- "V:A-2b MET" "T:LATEST run of each stage: 0 (run.log holds 1 in all" "N:TIMEOUTs in run.log (latest run)"
case_ le-rerun-lost RERUN=1 TROWS=4 -- "V:A-2b MET" "T:LATEST run of each stage: 1 (run.log holds 2 in all" "T:TIMEOUTs in run.log (latest run): 1"
# L-D: an even count of valid rows (the averaged pair), also with sentinels in it: a fixed number format.
case_ ld-even NATLIST="100 200 300 400" -- "V:A-1 MET" "T:(median dataDrawn) 250 + 400" "T:native dataDrawn: 250 / p90 400 / 100-400 (n=4)"
case_ ld-even-sentinel CFMISSN=1 CFNOTOOKN=2 -- "V:A-3 NOT MET" "T:(median tookOver, cf-cachefirst) 500000749.5 <=" "T:difference 499999229.5 ms" "N:e+0" "T:valid (hit) 4 of 5"
# A-7 (A6b): a configuration case whose a6_cfg equals the default launch's is INVALID (a setup failure), not a FAIL.
case_ a7-noop-dark A7NOOP=dark -- "V:A-7 INVALID" "T:A-7 dark: INVALID (setup failure: the case's a6_cfg equals the default launch's" "T:A-7 fontscale: pass"
case_ a7-noop-and-fail A7NOOP=dark A7BAD=signout -- "V:A-7 NOT MET"
# A-5 draws line prints cf-a5's rows (not cf-cachefirst's).
case_ a5-draws-line -- "T:A-5 draws (cf-a5's rows; reported only; from the hand-off's state): F@1x2,D@2x2"
# A6b: the same bars per ordering arm, against the arm's own guest; every bar at its bar and 1 ms over.
case_ b-met BARMS=1 -- "V:A-3[cf-loadfirst] MET" "V:A-3[cf-ioread] MET" "V:A-3[cf-loadfirst-ioread] MET" "V:A-3[cf-prestart] MET" \
  "V:A-4[cf-loadfirst-nf] MET" "V:A-4[cf-ioread-nf] MET" "V:A-4[cf-loadfirst-ioread-nf] MET" "V:A-4[cf-prestart-nf] MET" \
  "T:cf-loadfirst vs guest-cl (reported): codeLoadStart 440 vs 50 (difference 390 ms)" "T:cf-ioread vs guest-c (reported): codeLoadStart 440 vs 430 (difference 10 ms)" \
  "T:contentSet 250 vs 240" "T:a6Total 3.1 ms" "V:A-1[cf-loadfirst] MET" "V:A-1[cf-prestart] MET" \
  "V:A-3 MET"
case_ b-a3-over BARMS=1 BT=1501 -- "V:A-3[cf-loadfirst] NOT MET" "V:A-3[cf-ioread] NOT MET" "T:difference 1 ms"
case_ b-a4-over BARMS=1 BNFD=1511 -- "V:A-4[cf-loadfirst-nf] NOT MET" "V:A-4[cf-ioread-nf] NOT MET" "V:A-4[cf-prestart-nf] MET"
case_ b-prestart-over BARMS=1 BPT=1401 BPNF=1411 -- "V:A-3[cf-prestart] NOT MET" "V:A-4[cf-prestart-nf] NOT MET" "V:A-3[cf-loadfirst] MET"
case_ b-not-prestarted BARMS=1 BPRE=0 -- "V:A-3[cf-prestart] INVALID" "V:A-4[cf-prestart-nf] INVALID" "T:not prestarted (this launch did not use the prestart: no prestartUsed mark);"
case_ b-absent -- "N:A6b arms present"
# I1: loadfirst applies to the plain guest too: the loadfirst arms are judged against guest-cl/guest-dl,
# the ioread arms against guest-c/guest-d.
case_ b-pairing-hit BARMS=1 GC=1000 GCL=1500 BT=1500 -- "V:A-3[cf-loadfirst] MET" "V:A-3[cf-loadfirst-ioread] MET" "V:A-3[cf-ioread] NOT MET" \
  "T:A-3[cf-loadfirst]: MET: took over (median tookOver) 1500 <= guest-cl's data frame (median dataDrawn) 1500"
case_ b-pairing-nf BARMS=1 GDN=1000 GDL=1500 BNFD=1510 -- "V:A-4[cf-loadfirst-nf] MET" "V:A-4[cf-loadfirst-ioread-nf] MET" "V:A-4[cf-ioread-nf] NOT MET" \
  "T:A-4[cf-loadfirst-nf]: MET: no frame (median dataDrawn) 1510 <= guest-dl's (median dataDrawn) 1500 + 10"
case_ b-pairing-over BARMS=1 GCL=1499 -- "V:A-3[cf-loadfirst] NOT MET" "V:A-3[cf-ioread] MET"
# M1: A-3[arm] is INVALID when the frame drew in too few launches; A-1[arm] is judged on first content.
case_ b-nodraw-3 BARMS=1 BNODRAWN=3 -- "V:A-3[cf-loadfirst] INVALID (the frame drew in 2 of 5 launches, need 4)" "V:A-3[cf-ioread] MET" \
  "T:cf-loadfirst: the frame drew in 2 of 5 launches (need 4)"
case_ b-nodraw-1 BARMS=1 BNODRAWN=1 -- "V:A-3[cf-loadfirst] MET" "V:A-1[cf-loadfirst] MET" "T:the frame drew in 4 of 5 launches"
case_ b-a1-at BARMS=1 BFD=1520 -- "V:A-1[cf-loadfirst] MET" "V:A-1[cf-ioread] MET" "V:A-1[cf-prestart] MET" \
  "T:A-1[cf-loadfirst]: MET: first content (median) 1520 <= native's list-data frame (median dataDrawn) 1120 + 400: yes"
case_ b-a1-over BARMS=1 BFD=1521 -- "V:A-1[cf-loadfirst] NOT MET" "V:A-1[cf-loadfirst-ioread] NOT MET" "V:A-3[cf-loadfirst] MET"
case_ b-a1-nodata BARMS=1 NONATIVE=1 -- "V:A-1[cf-loadfirst] NO DATA" "V:A-3[cf-loadfirst] MET"
# M3: A-5[arm] on the a5b arms, with the A-5 rule.
case_ b5-met BARMS=1 B5=1 -- "V:A-5[cf-a5-loadfirst] MET" "V:A-5[cf-a5-ioread] MET" "V:A-5[cf-a5-loadfirst-ioread] MET"
case_ b5-bad BARMS=1 B5=1 B5BADN=1 -- "V:A-5[cf-a5-ioread] NOT MET (pixels: 1 of 3 launches have a frame that is not the settled screen)" "V:A-5[cf-a5-loadfirst] MET"
# A-5 (the A6b A12 finding): a size change after the first F draw is a BAD frame with its evidence, never a
# missed launch; a launch with no image at all stays missed (and, below the 80% rule, makes A-5 INVALID).
case_ a5-size-change A5SIZEN=1 -- "V:A-5 NOT MET (size: 1 of 3 launches changed size after the frame's first draw; pixels: 1 of 3 launches differ; a miss caused only by size does not count until the saved PNGs are read)" \
  "T:differing=size;frames=40;post=30;bad=3;firstBad=0;ink=100/100;of=1080x2300;size0=1080x2400;state0=F;sizeChanged=true"
case_ a5-missed-1 A5MISSN=1 -- "V:A-5 INVALID" "T:no pixel result (missed:frames=0;firstF=never)"
case_ a5b-size-change BARMS=1 B5=1 B5SIZEN=1 -- "V:A-5[cf-a5-ioread] NOT MET (size: 1 of 3 launches changed size after the frame's first draw; pixels: 1 of 3 launches differ; a miss caused only by size does not count until the saved PNGs are read)" "V:A-5[cf-a5-loadfirst] MET"
# rr-392's L-a: A-1[arm] is INVALID like A-3[arm] when the frame drew in too few launches.
case_ l-a-a1-invalid BARMS=1 BNODRAWN=3 -- "V:A-1[cf-loadfirst] INVALID (the frame drew in 2 of 5 launches, need 4)" "V:A-1[cf-ioread] MET"
# L1: the new A-6 marks are printed (cf-cachefirst and cf-noframe).
case_ l1-a6-marks -- "T:A-6 (reported): main-thread a6 block (n_a6TotalMs, cf-cachefirst): 19.5 /" "T:cf-noframe: 4.2 /" "T:configuration (n_a6ConfigMs) 0.3 /" "T:(reported, cf-noframe): a6 start 3.1 /"
# L3: spread values whose median (1500, 120) differs from the mean (1650, 346), min and max.
case_ l3-spread GUELIST="1400 1450 1500 1900 2000" NATLIST="100 110 120 500 900" CFT=1500 -- \
  "V:A-3 MET" "T:(median guest dataDrawn) 1500:" "T:(median dataDrawn) 120 + 400" "T:guest dataDrawn (today, alternating with cf-cachefirst): 1500 / p90 2000 / 1400-2000"
# Validity: setup failures only.
case_ v-noframe-closed NFFRAME="miss:Closed" -- "V:A-4 INVALID" "T:frame miss:Closed (not miss:Absent);"
case_ v-override GOVER="fontScale=1.3" -- "V:A-3 INVALID" "T:configuration override fontScale=1.3 on;"
case_ v-lookup-failed PFAIL=5 -- "V:A-2 INVALID" "T:lookup failed;"

if [ "$failed" = 0 ]; then
  echo "$NAME: all $checks expectations hold (outputs in $WORK)"
else
  echo "$NAME: FAILED (see above)" >&2
  exit 1
fi
