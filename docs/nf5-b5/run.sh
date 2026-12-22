#!/system/bin/sh
# NF5 B5: the production reveal's session on the phone (docs/nf5-b5/README.md, "The run sheet").
# Runs ON THE PHONE (or the emulator), from /data/local/tmp/nf5b5 (this directory, pushed):
#   adb shell '(nohup sh /data/local/tmp/nf5b5/run.sh < /dev/null > /data/local/tmp/nf5b5/log.txt 2>&1 &)'
# then poll for /data/local/tmp/nf5b5/done.txt: `done`, `stopped: battery ...` (exit 3) or `stopped: temperature ...`
# (exit 4) when a gate ended the run before a launch. `run.sh <stage> ...` runs those stages only.
#
# Stages, in the order that answers the main question first (the estimate is per stage, on the A12, R launches per arm;
# a launch is about 1 minute: 15 s of start, 20 + 3 opens and backs):
#   quick    nat, prep, rev  x simple, heavy   R=2   12 launches  12 min   B-1, B-2, B-1r, B-2r, the 100 ms (n_prepMaxMs)
#   retain   ret             x simple, heavy   R=2    4 launches   4 min   B-4 (the back against `retainhost` as shipped)
#   prep     rev, simple and heavy, prepdelay 0 and 40 ms   R=2   8 launches  10 min   B-3 (a tap while a preparation call runs)
#   fetch    natf, prepf, revf x simple, heavy R=2   12 launches  13 min   B-1f, B-6 (detailfetch)
#   browse   rev  x simple, heavy              R=1    2 launches   3 min   B-9, B-10 over a browsing script
#   frame    rev, ret x simple, heavy (x=mainlog) R=1  4 launches   4 min   what the main thread did in the tap's frame
#   nodefn   the sample's `x=b1,heavy` full case, for ONE labelled APK (LABEL=main or LABEL=direct-stubs)  R=2  5 min each APK
# The default is quick retain prep fetch browse frame (46 minutes, the first three, 26 minutes, already answer B-1r, B-2r,
# the 100 ms, B-4 and B-3). `nodefn` is NOT in the default: it runs once per APK (README, "The generated node functions"):
#   LABEL=main run.sh --continue nodefn      (with the main build installed)
#   LABEL=direct-stubs run.sh --continue nodefn   (after installing the other build)
# Arms (the experiments `x`): nat = native (Compose, no Keliver); ret = `core,retainhost` (the retained container, as shipped);
# prep = `core,prepkind` (prepared, no reveal); rev = `core,prepkind,reveal` (the real tap, `.revealsPrepared`); natf, prepf, revf =
# the same with `detailfetch`. Every arm adds `noripple` (R1's rule: no press indication, so the first draw after the tap is the open's).
#
# A run never mixes with an earlier one: an existing out/ is moved aside to out-<its date>/ first (see `aside`);
# `run.sh --continue <stage> ...` adds stages to the out/ of the same session. A stage's file that already exists in that
# out/ is moved aside, never appended to and never deleted. Every am call names dev.keliver.sample only; nothing changes a
# setting. The phone's serial is never read: nothing here asks for it.
D=${D:-/data/local/tmp/nf5b5}
PKG=dev.keliver.sample
ACT=$PKG/dev.keliver.sample.host.threeway.ThreewayActivity
F=${F:-/sdcard/Android/data/$PKG/files/threeway-results.txt}
OUT=$D/out
LOG=$OUT/run.log
STAGES="quick retain prep fetch browse frame"
N=${N:-20}
# Battery and temperature gates (the phone's own readings; override for the emulator's dry run only).
MIN_BATTERY=${MIN_BATTERY:-30}
MAX_TEMP_TENTHS=${MAX_TEMP_TENTHS:-400}
COOL_WAITS=${COOL_WAITS:-20}
LAUNCH_TIMEOUT=${LAUNCH_TIMEOUT:-600}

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
    natf) echo "nat,detailfetch,noripple" ;;
    prepf) echo "core,prepkind,detailfetch,noripple" ;;
    revf) echo "core,prepkind,reveal,detailfetch,noripple" ;;
    *) echo "" ;;
  esac
}
arm_form() {
  case $1 in
    nat | natf) echo native ;;
    *) echo guest ;;
  esac
}

# launch <stage> <arm> <size> <bench> <launch no> [extra x token] [extra am args, no spaces inside a value]
# One launch: its start line (the date analyse.sh prints), the run, and the result lines the app wrote since, appended to
# out/<stage>.txt. Waits LAUNCH_TIMEOUT seconds at most for the bench's `"done":true` line (or an error line).
launch() {
  gates "$1 $2-$3 $5"
  state "$1 $2-$3 $5"
  x=$(arm_x "$2")
  [ -n "$6" ] && x="$x,$6"
  [ "$3" = h ] && x="$x,heavy"
  form=$(arm_form "$2")
  echo "{\"b5\":\"start\",\"stage\":\"$1\",\"arm\":\"$2\",\"size\":\"$3\",\"bench\":\"$4\",\"launch\":$5,\"extras\":\"$7\",\"date\":\"$(date +%Y-%m-%d)\",\"time\":\"$(date +%H:%M:%S)\"}" >> $OUT/$1.txt
  am force-stop $PKG
  sleep 4
  input keyevent KEYCODE_WAKEUP
  before=$(cat $F 2>/dev/null | wc -l)
  # shellcheck disable=SC2086
  am start -n $ACT --ez overLockScreen true --ez localApi true --es form "$form" --es x "$x" --es bench "$4" --ei n $N --ei warmup 3 $7 >/dev/null 2>&1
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

# laps <stage> <arms> <sizes> <R> <bench> [x token] [am args]: every arm at every size, R launches each, arm-major so that a
# stopped session has whole arms.
laps() {
  for a in $2; do
    for z in $3; do
      k=1
      while [ $k -le "$4" ]; do
        launch "$1" "$a" "$z" "$5" $k "$6" "$7"
        k=$((k + 1))
      done
    done
  done
}

# `stagefile <stage>`: a stage's file of an earlier run of this session is moved aside first (only with --continue).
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
    quick) begin quick; laps quick "nat prep rev" "s h" 2 nav ;;
    retain) begin retain; laps retain "ret" "s h" 2 nav ;;
    prep)
      begin prep
      # B-3: the open taps `prepdelay` ms after the reloaded page is drawn (0: in its first preparation call's frame).
      laps prep "rev" "s h" 2 navprep "" "--ei prepdelay 0"
      laps prep "rev" "s h" 2 navprep "" "--ei prepdelay 40"
      ;;
    fetch) begin fetch; laps fetch "natf prepf revf" "s h" 2 nav ;;
    browse)
      begin browse
      # 24 laps and one last open (the host's `browse` bench): enough pops for B-9's 95%.
      keepn=$N
      N=24
      laps browse "rev" "s h" 1 browse
      N=$keepn
      ;;
    frame) begin frame; laps frame "rev ret" "s h" 1 nav mainlog ;;
    nodefn) nodefn ;;
    *) echo "unknown stage $1" >> $LOG ;;
  esac
}

# nodefn: the generated node functions (#558: the generator's direct stubs). The same heavy shell built by the build that
# is INSTALLED: the sample's `x=b1,heavy` kit, its `full` case in one go (B1ShellsKit.kt), R=2 launches of 20 compositions.
# One APK carries one build of the libraries, so the session installs main's APK and then #558's (README, section 5);
# LABEL names the build in the file (nodefn-<LABEL>.txt) and analyse.sh compares the two.
nodefn() {
  [ -n "$LABEL" ] || { echo "nodefn needs LABEL=<main|direct-stubs>" >> $LOG; return 1; }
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
[ $# -gt 0 ] && STAGES="$*"
for s in $STAGES; do stage "$s"; done
sh $D/analyse.sh $OUT > $OUT/analysis.txt 2>&1
echo done > $D/done.txt
