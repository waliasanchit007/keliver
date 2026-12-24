#!/system/bin/sh
# NF5 B5: the production reveal's session on the phone (docs/nf5-b5/README.md, "The run sheet").
# Runs ON THE PHONE (or the emulator), from /data/local/tmp/nf5b5 (this directory, pushed):
#   adb shell '(nohup sh /data/local/tmp/nf5b5/run.sh < /dev/null > /data/local/tmp/nf5b5/log.txt 2>&1 &)'
# then poll for /data/local/tmp/nf5b5/done.txt: `done`, `stopped: battery ...` (exit 3) or `stopped: temperature ...`
# (exit 4) when a gate ended the run before a launch. `run.sh <stage> ...` runs those stages only.
#
# INTERLEAVED. A stage is R ROUNDS; a round is ONE launch of every unit (an arm at a size), and the order of the units is ROTATED
# by one from round to round, so no arm always runs first, after the same neighbour, or at the same heat. A launch is one process
# (`am force-stop`, then `am start`): its medians are one observation; the spread between launches is what analyse.sh judges by.
#
# Stages (launches are R x units; minutes are estimates: a launch is about 1 to 1.3 minutes; the dry run times one):
#   quick   nat, fprep, frev x simple, heavy      R=5  30 launches   37 min  B-1, B-2, B-1r, B-2r, the 100 ms   (the first 30 answer these)
#   back    ret, prep, rev x simple, heavy        R=3  18 launches   13 min  B-4 through the system back (the host's back dispatcher)
#   retap   ret, prep, rev x simple, heavy        R=2  12 launches   12 min  a row tapped as soon as the back drew the list (NOT in the default; reported)
#   prep    B-3: ret, revi (the idle gate and the host's signals) with a tap AIMED at a preparation (no guessed delay)
#                                                  R=2   8 launches   12 min  B-3 (production row = revi; the no-gate `rev` arm landed 2 of 33 taps in the second dry run: dropped)
#   fetch   natf, fprepf, frevf x simple, heavy   R=2  12 launches   11 min  B-1f, B-6
#   browse  rev x simple, heavy, 24 laps          R=1   2 launches    3 min  B-9, B-10
#   frame   rev, ret x simple, heavy (x=mainlog)  R=1   4 launches    4 min  the main thread in the tap's frame (NOT in the default)
#   nodefn  the sample's `x=b1,heavy` full case, for ONE installed APK (LABEL=main | direct-stubs | main2)  2 launches  5 min per APK
# The default is quick back prep fetch browse: 70 launches (the ceiling is 80), about 76 minutes of launches. `retap`, `nodefn` and
# `frame` are NOT in the default. A change to a back or to a bind alone: `run.sh back retap` (30 launches, about 25 minutes) per APK. `nodefn` runs three times (README "The generated node functions"): main, direct-stubs, main2.
#
# Arms (the experiments `x`): nat = native (Compose, no Keliver); ret = `core,retainhost` (the retained container, as shipped);
# prep = `core,prepkind` (prepared, no reveal; the opens after the first are PARKED rebinds); rev = `core,prepkind,reveal` (the real
# tap, `.revealsPrepared`; the opens after the first are PARKED rebinds); fprep, frev = the same with `fresh` (the popped entry is
# discarded after each back and the kind is prepared again: every open is a fresh preparation, the arm the gates are read on);
# revi = rev with `idle` (KeliverNavIdle, and the host declares and feeds hostSignals@1: the production gate); natf, fprepf, frevf =
# nat, fprep, frev with `detailfetch`. Every arm adds `noripple` (R1's rule: the first draw after the tap is the open's).
#
# A run never mixes with an earlier one: an existing out/ is moved aside to out-<its date>/ first (see `aside`);
# `run.sh --continue <stage> ...` adds stages to the out/ of the same session. A stage's file that already exists in that
# out/ is moved aside, never appended to and never deleted. Every am call names dev.keliver.sample only; nothing changes a
# setting. The phone's serial is never read: nothing here asks for it. At the end the app's results file is removed (out/ holds
# its lines).
D=${D:-/data/local/tmp/nf5b5}
PKG=dev.keliver.sample
ACT=$PKG/dev.keliver.sample.host.threeway.ThreewayActivity
F=${F:-/sdcard/Android/data/$PKG/files/threeway-results.txt}
OUT=$D/out
LOG=$OUT/run.log
STAGES="quick back prep fetch browse"
N=${N:-20}
# Battery and temperature gates (the phone's own readings; override for the emulator's dry run only).
MIN_BATTERY=${MIN_BATTERY:-30}
MAX_TEMP_TENTHS=${MAX_TEMP_TENTHS:-400}
COOL_WAITS=${COOL_WAITS:-20}
LAUNCH_TIMEOUT=${LAUNCH_TIMEOUT:-600}
# The rounds of each stage (the dry run sets 1).
R_QUICK=${R_QUICK:-5}
R_BACK=${R_BACK:-3}
R_RETAP=${R_RETAP:-2}
R_PREP=${R_PREP:-2}
R_FETCH=${R_FETCH:-2}

batteryok() {
  dumpsys battery | awk -v min="$MIN_BATTERY" '/level:/{l=$2}/AC powered/{a=$3}/USB powered/{u=$3}END{exit !(l>=min || a=="true" || u=="true")}'
}
# Hot when the battery's temperature is at or over MAX_TEMP_TENTHS (tenths of a degree) or the thermal service says
# MODERATE (2) or worse.
hot() {
  t=$(dumpsys battery | awk '/temperature/{print $2; exit}')
  th=$(dumpsys thermalservice 2>/dev/null | awk -F': ' '/Thermal Status/{print $2; exit}')
  [ "${t:-0}" -ge "$MAX_TEMP_TENTHS" ] && return 0
  [ "${th:-0}" -ge 2 ] && return 0
  return 1
}
state() {
  bat=$(dumpsys battery | awk '/level:/{l=$2}/AC powered/{a=$3}/USB powered/{u=$3}/temperature/{t=$2}END{printf "level=%s ac=%s usb=%s temp=%s",l,a,u,t/10}')
  th=$(dumpsys thermalservice 2>/dev/null | awk -F': ' '/Thermal Status/{print $2; exit}')
  echo "STATE $1 $(date '+%Y-%m-%d %H:%M:%S') up=$(cut -d' ' -f1 /proc/uptime 2>/dev/null) load=$(cut -d' ' -f1-3 /proc/loadavg 2>/dev/null) $bat thermal=$th" >> $LOG
}
# The app's compile state, as the package manager reports it (dumpsys package: read only), once per run: the native copy and the core
# renderers start JIT-only when the baseline profile holds no app classes, and the reading must say what was compiled.
compilestate() {
  c=$(dumpsys package $PKG 2>/dev/null | grep -E 'status=|reason=' | head -3 | tr -s ' ' | tr '\n' ' ')
  echo "COMPILE $(date '+%Y-%m-%d %H:%M:%S') ${c:-not reported}" >> $LOG
}
stop_battery() {
  echo "stopped: battery below ${MIN_BATTERY}% and not charging, before $1 ($(date))" | tee $D/done.txt
  exit 3
}
stop_hot() {
  echo "stopped: temperature still at or over ${MAX_TEMP_TENTHS} tenths of a degree (or thermal status 2+) after cooling, before $1 ($(date))" | tee $D/done.txt
  exit 4
}
# gates <what>: wait for the phone to cool (30 s steps, COOL_WAITS at most), stop on a low battery or a phone that stays hot.
gates() {
  batteryok || stop_battery "$1"
  i=0
  while hot; do
    i=$((i + 1))
    echo "COOL $(date '+%Y-%m-%d %H:%M:%S') waiting before $1 ($i)" >> $LOG
    [ $i -gt "$COOL_WAITS" ] && stop_hot "$1"
    sleep 30
    batteryok || stop_battery "$1"
  done
}

# The experiments of an arm, and its form. `size` s is the simple detail, h the heavy one.
arm_x() {
  case $1 in
    nat) echo "nat,noripple" ;;
    ret) echo "core,retainhost,noripple" ;;
    prep) echo "core,prepkind,noripple" ;;
    rev) echo "core,prepkind,reveal,noripple" ;;
    fprep) echo "core,prepkind,fresh,noripple" ;;
    frev) echo "core,prepkind,reveal,fresh,noripple" ;;
    revi) echo "core,prepkind,reveal,idle,noripple" ;;
    natf) echo "nat,detailfetch,noripple" ;;
    fprepf) echo "core,prepkind,fresh,detailfetch,noripple" ;;
    frevf) echo "core,prepkind,reveal,fresh,detailfetch,noripple" ;;
    *) echo "" ;;
  esac
}
arm_form() {
  case $1 in
    nat | natf) echo native ;;
    *) echo guest ;;
  esac
}
# The fresh arms wait for the new preparation after each back (a heavy kind's two calls are 100 to 300 ms, one per frame).
arm_pause() {
  case $1 in
    fprep | frev | fprepf | frevf) echo "--ei backpause 1500" ;;
    *) echo "" ;;
  esac
}

# launch <stage> <arm> <size> <bench> <round> [extra x token] [extra am args, no spaces inside a value]
# One launch: its start line (the date analyse.sh prints), the run, and the result lines the app wrote since, appended to
# out/<stage>.txt. Waits LAUNCH_TIMEOUT seconds at most for the bench's `"done":true` line (or an error line).
launch() {
  gates "$1 $2-$3 $5"
  state "$1 $2-$3 $5"
  x=$(arm_x "$2")
  [ -n "$6" ] && x="$x,$6"
  [ "$3" = h ] && x="$x,heavy"
  form=$(arm_form "$2")
  pause=$(arm_pause "$2")
  echo "{\"b5\":\"start\",\"stage\":\"$1\",\"arm\":\"$2\",\"size\":\"$3\",\"bench\":\"$4\",\"launch\":$5,\"extras\":\"$7\",\"date\":\"$(date +%Y-%m-%d)\",\"time\":\"$(date +%H:%M:%S)\"}" >> $OUT/$1.txt
  am force-stop $PKG
  sleep 4
  input keyevent KEYCODE_WAKEUP
  before=$(cat $F 2>/dev/null | wc -l)
  # shellcheck disable=SC2086
  am start -n $ACT --ez overLockScreen true --ez localApi true --es form "$form" --es x "$x" --es bench "$4" --ei n $N --ei warmup 3 $pause $7 >/dev/null 2>&1
  i=0
  while [ $i -lt "$LAUNCH_TIMEOUT" ]; do
    sleep 2; i=$((i + 2))
    tail -n +$((before + 1)) $F 2>/dev/null | grep -q -e '"done":true' -e '"error"' && break
  done
  tail -n +$((before + 1)) $F 2>/dev/null | grep -e '"form"' -e '"b1"' -e '"error"' >> $OUT/$1.txt
  if [ $i -ge "$LAUNCH_TIMEOUT" ]; then
    echo "TIMEOUT $(date '+%Y-%m-%d %H:%M:%S') $1 $2-$3 $5" >> $LOG
    echo "{\"b5\":\"timeout\",\"stage\":\"$1\",\"arm\":\"$2\",\"size\":\"$3\",\"launch\":$5}" >> $OUT/$1.txt
  else
    echo "DONE $1 $2-$3 $5 $(date '+%Y-%m-%d %H:%M:%S') after ${i}s" >> $LOG
  fi
  am force-stop $PKG
  sleep 3
}

# rounds <stage> <bench> <R> <units> [am args]: R rounds; a round is ONE launch of every unit, the list ROTATED by one position from
# round to round (round 1: a b c, round 2: b c a, ...), so the order of the arms is not the order of the heat. A unit is
# `arm:size` or `arm:size:<extra x token>:<extra am args with _ for spaces>` (the prep stage lap targets).
rounds() {
  stg=$1; bn=$2; rr=$3; units=$4; rot=0
  r=1
  while [ $r -le "$rr" ]; do
    set -- $units
    cnt=$#
    j=0
    while [ $j -lt $cnt ]; do
      idx=$(( (j + rot) % cnt + 1 ))
      eval "u=\${$idx}"
      arm=${u%%:*}; rest=${u#*:}
      size=${rest%%:*}
      tail=""; [ "$rest" != "$size" ] && tail=${rest#*:}
      extra=""; amx=""
      if [ -n "$tail" ]; then
        extra=${tail%%:*}
        [ "$tail" != "$extra" ] && amx=$(echo "${tail#*:}" | tr '_' ' ')
      fi
      launch "$stg" "$arm" "$size" "$bn" $r "$extra" "$amx"
      j=$((j + 1))
    done
    rot=$((rot + 1))
    r=$((r + 1))
  done
}

# `begin <stage>`: a stage's file of an earlier run of this session is moved aside first (only with --continue).
begin() {
  if [ -s $OUT/$1.txt ]; then
    mv $OUT/$1.txt "$OUT/$1.txt.before-$(date +%Y%m%d-%H%M%S)" && echo "ASIDE $1.txt of an earlier run of this stage kept as $1.txt.before-*" >> $LOG
  else
    rm -f $OUT/$1.txt
  fi
  echo "START $1 $(date '+%Y-%m-%d %H:%M:%S')" >> $LOG
}

stage() {
  case $1 in
    quick) begin quick; rounds quick nav "$R_QUICK" "nat:s nat:h fprep:s fprep:h frev:s frev:h" ;;
    back)
      begin back
      keepn=$N
      N=12
      rounds back sysback "$R_BACK" "ret:s ret:h prep:s prep:h rev:s rev:h"
      N=$keepn
      ;;
    retap)
      begin retap
      # A system back, then another row tapped with no pause once the list is drawn (the host's `sysretap`): the popped detail's shell
      # may still compose then. Each lap also has an ordinary open of the kept entry, the re-tap's comparison in its own launch.
      keepn=$N
      N=12
      rounds retap sysretap "$R_RETAP" "ret:s ret:h prep:s prep:h rev:s rev:h"
      N=$keepn
      ;;
    prep)
      begin prep
      # B-3: a tap while a preparation runs. NO DELAY IS GUESSED: the app aims the finger from the guest's own frames (the host sees
      # every `sendFrame`): DOWN at the start of the guest frame after the first long one (a preparation call), UP after the usual
      # hold (TapAimer, ThreewayActivity.aimedTap). The baseline is `ret` (the same steps, no preparation: the first frame will do).
      # `revi` is production: the idle gate and the host's touch signals. (`rev`, no gate, landed 2 of 33 and 1 of 33 taps in the
      # second dry run and cost 4 minutes: it is not run; analyse.sh still reads it if its lines are there.) A kind
      # arm keeps lapping past N until 6 of its opens (after the warm-up) landed in a preparation or 36 laps ran (`landtarget`,
      # `lapcap`); each open says whether it landed (`n_landed`) and analyse.sh counts them.
      keepn=$N
      N=12
      L=--ei_landtarget_6_--ei_lapcap_36
      rounds prep navprep "$R_PREP" "ret:s ret:h revi:s::$L revi:h::$L"
      N=$keepn
      ;;
    fetch)
      begin fetch
      keepn=$N
      N=12
      rounds fetch nav "$R_FETCH" "natf:s natf:h fprepf:s fprepf:h frevf:s frevf:h"
      N=$keepn
      ;;
    browse)
      begin browse
      # 24 laps and one last open (the host's `browse` bench): enough pops for B-9's 95%.
      keepn=$N
      N=24
      rounds browse browse 1 "rev:s rev:h"
      N=$keepn
      ;;
    frame) begin frame; rounds frame nav 1 "rev:s:mainlog rev:h:mainlog ret:s:mainlog ret:h:mainlog" ;;
    nodefn) nodefn ;;
    *) echo "unknown stage $1" >> $LOG ;;
  esac
}

# nodefn: the generated node functions (#558: the generator's direct stubs). The same heavy shell built by the build that
# is INSTALLED: the sample's `x=b1,heavy` kit, its `full` case in one go (B1ShellsKit.kt), 2 launches of 20 compositions.
# One APK carries one build of the libraries, so the session installs main's APK, #558's, and main's again, each with the profile
# installed and compiled the same way (README, "The generated node functions"); LABEL (main, direct-stubs, main2) names the build in
# the file (nodefn-<LABEL>.txt) and analyse.sh compares them, main against main2 being the drift of the session.
nodefn() {
  [ -n "$LABEL" ] || { echo "nodefn needs LABEL=<main|direct-stubs|main2>" >> $LOG; return 1; }
  begin "nodefn-$LABEL"
  k=1
  while [ $k -le 2 ]; do
    gates "nodefn $LABEL $k"
    state "nodefn $LABEL $k"
    echo "{\"b5\":\"start\",\"stage\":\"nodefn\",\"arm\":\"$LABEL\",\"size\":\"h\",\"bench\":\"b1\",\"launch\":$k,\"extras\":\"\",\"date\":\"$(date +%Y-%m-%d)\",\"time\":\"$(date +%H:%M:%S)\"}" >> $OUT/nodefn-$LABEL.txt
    am force-stop $PKG
    sleep 4
    input keyevent KEYCODE_WAKEUP
    before=$(cat $F 2>/dev/null | wc -l)
    am start -n $ACT --ez overLockScreen true --ez localApi true --es form guest --es x b1,heavy --es bench b1 --es b1cases full --es b1budgets 1000000 --ei b1n 20 >/dev/null 2>&1
    i=0
    while [ $i -lt 1800 ]; do
      sleep 2; i=$((i + 2))
      tail -n +$((before + 1)) $F 2>/dev/null | grep -q -e '"b1":"end"' -e '"b1":"failed"' -e '"error"' && break
    done
    tail -n +$((before + 1)) $F 2>/dev/null | grep -e '"b1"' -e '"error"' >> $OUT/nodefn-$LABEL.txt
    echo "DONE nodefn $LABEL $k $(date '+%Y-%m-%d %H:%M:%S') after ${i}s" >> $LOG
    am force-stop $PKG
    sleep 3
    k=$((k + 1))
  done
}

# aside: a run never mixes with an earlier one. An out/ that exists (and is not empty) is MOVED to out-<the date of its newest
# file, else the last date in its run.log, else "undated-<now>">/ in this folder, before anything is written; nothing is
# deleted. `run.sh --continue <stage> ...` (or CONTINUE=1) skips this: it adds stages to the out/ of the SAME session.
fdate() {
  date -r "$1" +%Y-%m-%d 2>/dev/null || date -r "$(stat -f %m "$1" 2>/dev/null)" +%Y-%m-%d 2>/dev/null
}
aside() {
  [ -d $OUT ] || return 0
  [ -n "$(ls -A $OUT 2>/dev/null)" ] || return 0
  f=$(ls -t $OUT 2>/dev/null | head -1)
  d=$(fdate "$OUT/$f")
  case $d in
    20[0-9][0-9]-[0-9][0-9]-[0-9][0-9]) ;;
    *) d=$(grep -ho '20[0-9][0-9]-[0-9][0-9]-[0-9][0-9]' $LOG 2>/dev/null | tail -1) ;;
  esac
  case $d in
    20[0-9][0-9]-[0-9][0-9]-[0-9][0-9]) ;;
    *) d=undated-$(date +%Y%m%d-%H%M%S) ;;
  esac
  t=$D/out-$d
  n=1
  while [ -e $t ]; do n=$((n + 1)); t=$D/out-$d-$n; done
  mv $OUT $t && echo "the earlier out/ was moved to $t"
}

# For the self-test (scripts/keliver-nf5-b5-kit-check.sh): only the functions above.
[ -n "$RUN_SH_FUNCTIONS_ONLY" ] && return 0

if [ "$1" = --continue ]; then CONTINUE=1; shift; fi
[ -n "$CONTINUE" ] || aside
if [ -n "$CONTINUE" ] && [ -f $LOG ]; then
  echo "continuing the out/ whose first START is: $(grep -h '^START' $LOG | head -1) (today is $(date +%Y-%m-%d))"
fi
mkdir -p $OUT
rm -f $D/done.txt
compilestate
[ $# -gt 0 ] && STAGES="$*"
for s in $STAGES; do stage "$s"; done
sh $D/analyse.sh $OUT > $OUT/analysis.txt 2>&1
# The app's results file is not left behind (its lines are in out/): it is under the app's own external files.
rm -f $F
echo done > $D/done.txt
