#!/system/bin/sh
# NF5 B1: the loading shells' composition on the phone (docs/nf5-b1/README.md, "A12 shells run").
# Runs ON THE PHONE (or the emulator), from /data/local/tmp/nf5b1 (this directory, pushed):
#   adb shell '(nohup sh /data/local/tmp/nf5b1/run.sh < /dev/null > /data/local/tmp/nf5b1/log.txt 2>&1 &)'
# then poll for /data/local/tmp/nf5b1/done.txt (about 30 minutes on the A12): `done`, or `stopped:
# battery ...` when the battery stop ended the run before a launch (exit 3). `run.sh <arm> ...` runs
# those arms only.
# Arms, each into out/<arm>.txt, then out/analysis.txt (analyse.sh):
#   shells   x=b1: the simple, heavy and list loading shells (B1Shells.kt), and the simple detail
#   heavy    x=b1,heavy: the heavy detail (the worst case)
#   sections x=b1: the heavy shell in one go against its six-section skeleton prepared one section per call,
#            each with its frame (`heavy-s6`; B1KitSections.kt), for BUDGET=100 (A12 follow-up (c), the heavy
#            kind), and the tap's cheap form (`fresh-heavy`, `fresh-heavy-s6`)
#   bind     x=b1: the sectioned heavy shell's bind against the one-go shell's (`bheavy`, `bheavy-s6`), per composition
#            with its frame (SECTIONS.md "Bind cost", A12's column)
#   anim     x=b1: MS4-20d's animated-values arm on the simple detail: N in {0, 2, 4, 8} value rows, plain
#            against animated, 2 rounds per launch (A12 follow-up (b))
#   animheavy  the same on the heavy detail (x=b1,heavy)
# The default is all six (`run.sh shells heavy` is the stage as it was; `run.sh sections anim animheavy bind`
# only the new ones). The list kind's sections: a hook in B1KitSections.kt, no arm yet.
# A run never mixes with an earlier one: an existing out/ is moved aside to out-<its date>/ first (see `aside`);
# `run.sh --continue <arm> ...` adds arms to the out/ of the same session. START/DONE lines carry the date.
# Each arm: R launches (am force-stop, 4 s, launch, wait for the kit's `"b1":"end"` line). Each launch
# measures every case 3 + 20 times unpaused and at each slice budget (B1ShellsKit.kt). Every am call
# names dev.keliver.sample; nothing changes a setting. The fixture API is the app's own (localApi).
D=${D:-/data/local/tmp/nf5b1}
PKG=dev.keliver.sample
ACT=$PKG/dev.keliver.sample.host.threeway.ThreewayActivity
F=/sdcard/Android/data/$PKG/files/threeway-results.txt
OUT=$D/out
LOG=$OUT/run.log
R=${R:-3}
ARMS="shells heavy sections anim animheavy bind"
# The new arms' intent extras (B1ShellsKit.kt via ThreewayActivity: b1cases, b1budgets, b1mode, b1rows, b1rounds).
# The case NAME picks the measurement (B1ShellsKit.kindOf): `heavy` one go and sliced, `heavy-s6` one section per
# call with its frame, `fresh-heavy` and `fresh-heavy-s6` the tap's cheap form, `bheavy` and `bheavy-s6` the bind
# (`pheavy`, `pheavy-s6`: the in-place lower bound; add them to BIND_EXTRA's b1cases to run them).
SECTIONS_EXTRA="--es b1cases heavy,heavy-s6,fresh-heavy,fresh-heavy-s6 --es b1budgets 1000000"
ANIM_EXTRA="--es b1mode anim --es b1rows 0,2,4,8 --ei b1rounds 2"
BIND_EXTRA="--es b1cases bheavy,bheavy-s6 --es b1budgets 1000000"

# A6's (and the C11 reference's) battery stop: true when the battery is at 30% or more, or a charger
# (AC or USB) powers the phone.
batteryok() {
  dumpsys battery | awk '/level:/{l=$2}/AC powered/{a=$3}/USB powered/{u=$3}END{exit !(l>=30 || a=="true" || u=="true")}'
}
state() {
  bat=$(dumpsys battery | awk '/level:/{l=$2}/AC powered/{a=$3}/USB powered/{u=$3}/temperature/{t=$2}END{printf "level=%s ac=%s usb=%s temp=%s",l,a,u,t/10}')
  th=$(dumpsys thermalservice | awk -F': ' '/Thermal Status/{print $2; exit}')
  echo "STATE $1 $(date '+%Y-%m-%d %H:%M:%S') up=$(cut -d' ' -f1 /proc/uptime) load=$(cut -d' ' -f1-3 /proc/loadavg) $bat thermal=$th" >> $LOG
}
stop() {
  echo "stopped: battery below 30% and not charging, before $1 ($(date))" | tee $D/done.txt
  exit 3
}

# launch <arm> <round> <x> [extras]: one launch; its b1 lines go to out/<arm>.txt. [extras] are more
# `am start` extras (no spaces inside a value). Waits 30 minutes at most for
# the kit's end line (or its failure line); the emulator's shells launch took 60 s, the A12's about 8 min.
launch() {
  batteryok || stop "$1 $2"
  state "$1 $2"
  # The launch's own start line (the date analyse.sh prints, so no file of an earlier run passes as this one's).
  echo "{\"b1\":\"start\",\"arm\":\"$1\",\"launch\":$2,\"date\":\"$(date +%Y-%m-%d)\",\"time\":\"$(date +%H:%M:%S)\"}" >> $OUT/$1.txt
  am force-stop $PKG
  sleep 4
  input keyevent KEYCODE_WAKEUP
  before=$(cat $F 2>/dev/null | wc -l)
  # shellcheck disable=SC2086
  am start -n $ACT --ez overLockScreen true --ez localApi true --es form guest --es x "$3" --es bench b1 $4 >/dev/null 2>&1
  i=0
  while [ $i -lt 1800 ]; do
    sleep 2; i=$((i + 2))
    tail -n +$((before + 1)) $F 2>/dev/null | grep -q -e '"b1":"end"' -e '"b1":"failed"' -e '"error":"bench b1' && break
  done
  tail -n +$((before + 1)) $F 2>/dev/null | grep -e '"b1"' -e '"error"' >> $OUT/$1.txt
  if [ $i -ge 1800 ]; then echo "TIMEOUT $(date '+%Y-%m-%d %H:%M:%S') $1 $2" >> $LOG; else echo "DONE $1 $2 $(date '+%Y-%m-%d %H:%M:%S') after ${i}s" >> $LOG; fi
  am force-stop $PKG
  sleep 3
}

arm() {
  # `--continue` on an arm that already has results must not delete them: they are moved aside (not read by
  # analyse.sh, which reads <arm>.txt only), and the arm starts clean.
  if [ -s $OUT/$1.txt ]; then
    mv $OUT/$1.txt "$OUT/$1.txt.before-$(date +%Y%m%d-%H%M%S)" && echo "ASIDE $1.txt of an earlier run of this arm kept as $1.txt.before-*" >> $LOG
  else
    rm -f $OUT/$1.txt
  fi
  echo "START $1 $(date '+%Y-%m-%d %H:%M:%S')" >> $LOG
  k=1
  while [ $k -le $R ]; do
    case $1 in
      shells) launch shells $k b1 ;;
      heavy) launch heavy $k b1,heavy ;;
      sections) launch sections $k b1 "$SECTIONS_EXTRA" ;;
      anim) launch anim $k b1 "$ANIM_EXTRA" ;;
      animheavy) launch animheavy $k b1,heavy "$ANIM_EXTRA" ;;
      bind) launch bind $k b1 "$BIND_EXTRA" ;;
      *) echo "unknown arm $1" >> $LOG ;;
    esac
    k=$((k + 1))
  done
}

# aside: a run never mixes with an earlier one. An out/ that exists (and is not empty) is MOVED to
# out-<the date of its newest file, else the last date in its run.log, else "undated-<now>">/ in this folder, before
# anything is written; nothing is deleted. `run.sh --continue <arm> ...` (or CONTINUE=1) skips this: it adds
# arms to the out/ of the SAME session (a run sheet that runs the arms in more than one call). The date is
# the phone's own clock, as the START and DONE lines carry it.
fdate() {
  date -r "$1" +%Y-%m-%d 2>/dev/null || date -r "$(stat -f %m "$1" 2>/dev/null)" +%Y-%m-%d 2>/dev/null
}
aside() {
  [ -d $OUT ] || return 0
  [ -n "$(ls -A $OUT 2>/dev/null)" ] || return 0
  # Its date is its NEWEST file's (the day the earlier run last wrote), not the folder's own (a move or a new file
  # in it changes that) and not today's; failing that, the last date in its run.log.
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

# For the self-test (scripts/keliver-nf5-b1-analyse-check.sh): only the functions above.
[ -n "$RUN_SH_FUNCTIONS_ONLY" ] && return 0

if [ "$1" = --continue ]; then CONTINUE=1; shift; fi
[ -n "$CONTINUE" ] || aside
if [ -n "$CONTINUE" ] && [ -f $LOG ]; then
  echo "continuing the out/ whose first START is: $(grep -h '^START' $LOG | head -1) (today is $(date +%Y-%m-%d))"
fi
mkdir -p $OUT
rm -f $D/done.txt
[ $# -gt 0 ] && ARMS="$*"
for a in $ARMS; do arm $a; done
sh $D/analyse.sh $OUT > $OUT/analysis.txt 2>&1
# The provisional 100 ms limit (README, Decisions (i)): the same table against it, for the sections arm.
BUDGET=100 sh $D/analyse.sh $OUT > $OUT/analysis-100.txt 2>&1
echo done > $D/done.txt
