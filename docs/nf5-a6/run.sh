#!/system/bin/sh
# NF5 A6: the cached first frame's arms, cold launches of the three-way bench (docs/nf5-a6/README.md).
# Runs ON THE PHONE (or the emulator), from /data/local/tmp/nf5a6 (this directory, pushed):
#   adb shell '(nohup sh /data/local/tmp/nf5a6/run.sh < /dev/null > /data/local/tmp/nf5a6/log.txt 2>&1 &)'
# then poll for /data/local/tmp/nf5a6/done.txt (about 25 minutes): `done`, or `stopped: battery ...`
# when the battery stop ended the run before a launch (exit 3). `run.sh <stage> ...` runs those stages.
# Stages (default: all but a5fault), each into out/<arm>.txt, then out/analysis.txt (analyse.sh):
#   stageA   native guest cf-cachefirst cf-parallel cf-throttle cf-throttle-items, INTERLEAVED: round
#            after round, one launch of each, so the run's order (the phone warming over minutes) is
#            not a gate's verdict (A-3's bar is 0 ms)
#   stageB   guest-nf and cf-noframe, interleaved the same way (A-4's bar is 10 ms). cf-noframe's
#            session changes every launch, which deletes every frame, so it cannot share a stage with
#            the arms that read a frame
#   cf-shell, cf-a5, a7   one block each;   a5fault   A-5's self-check (not in the default run)
# A6b's ordering arms (not in the default run: `run.sh stageC stageD a5b stageP`; `run.sh a7` runs A-7 alone):
#   stageC   guest-c guest-cl cf-loadfirst cf-ioread cf-loadfirst-ioread, interleaved (hit arms;
#            guest-cl is the plain guest started with `loadfirst`, the reference of the loadfirst arms)
#   stageD   guest-d guest-dl cf-loadfirst-nf cf-ioread-nf cf-loadfirst-ioread-nf, interleaved (new session each)
#   a5b      cf-a5-loadfirst cf-a5-ioread cf-a5-loadfirst-ioread: A-5's pixels, NA5 launches each
#   stageP   guest-prestart, cf-prestart, cf-prestart-nf, interleaved, a primer launch before each measured one
# Each arm: one unmeasured launch (round 0, which also clears A-7's configuration wish), then N cold
# launches (am force-stop, 4 s, launch, wait for the process's "cold" line). Every am call names
# dev.keliver.sample; nothing changes a setting (A-7's cases are in-app overrides).
D=/data/local/tmp/nf5a6
PKG=dev.keliver.sample
ACT=$PKG/dev.keliver.sample.host.threeway.ThreewayActivity
F=/sdcard/Android/data/$PKG/files/threeway-results.txt
OUT=$D/out
LOG=$OUT/run.log
N=${N:-10}
NA5=${NA5:-5}
# The default run is A6's original stages; A6b's ordering arms are `run.sh stageC stageD a5b stageP`, and
# the A-7 stage alone is `run.sh a7` (README, "A6b" and "Steps").
STAGES="stageA stageB cf-shell cf-a5 a7"
CUR=
mkdir -p $OUT

# The C11 reference's battery stop (docs/a12-reference-2026-11-26/lib.sh): true when the battery is
# at 30% or more, or a charger (AC or USB) powers the phone.
batteryok() {
  dumpsys battery | awk '/level:/{l=$2}/AC powered/{a=$3}/USB powered/{u=$3}END{exit !(l>=30 || a=="true" || u=="true")}'
}
state() {
  bat=$(dumpsys battery | awk '/level:/{l=$2}/AC powered/{a=$3}/USB powered/{u=$3}/temperature/{t=$2}END{printf "level=%s ac=%s usb=%s temp=%s",l,a,u,t/10}')
  th=$(dumpsys thermalservice | awk -F': ' '/Thermal Status/{print $2; exit}')
  echo "STATE $1 $(date +%H:%M:%S) up=$(cut -d' ' -f1 /proc/uptime) load=$(cut -d' ' -f1-3 /proc/loadavg) $bat thermal=$th" >> $LOG
}
stop() {
  echo "stopped: battery below 30% and not charging, before $1 ($(date))" | tee $D/done.txt
  exit 3
}

# One cold launch with these extras into out/$CUR.txt: wait (30 s at most) for the process's "cold"
# line, which the cached-frame arm logs once the launch has settled (A6CachedFrame.whenSettled). The
# battery is checked before every launch (an A-7 sequence is 25 of them).
launch() {
  batteryok || stop "$CUR ($*)"
  am force-stop $PKG
  sleep 4
  input keyevent KEYCODE_WAKEUP
  before=$(grep -c '"cold"' $F 2>/dev/null)
  am start -n $ACT --ez overLockScreen true --ez localApi true "$@" >/dev/null 2>&1
  i=0
  while [ $i -lt 30 ]; do
    sleep 1; i=$((i + 1))
    now=$(grep -c '"cold"' $F 2>/dev/null)
    [ "${now:-0}" -gt "${before:-0}" ] && break
  done
  if [ $i -ge 30 ]; then echo "TIMEOUT $(date +%H:%M:%S) $CUR $*" >> $LOG; else grep '"cold"' $F | tail -1 >> $OUT/$CUR.txt; fi
  sleep 2
}

# one <arm> <round> <extras...>: round 0 is the arm's unmeasured launch; it also clears the
# configuration wish an aborted A-7 may have left (the wish applies to the NEXT process, so the
# launch after it is clean, and the cold line logs the override anyway: a6_cfgOverride).
one() {
  CUR=$1; k=$2; shift 2
  if [ "$k" = 0 ]; then launch "$@" --es a6cfg -; else launch "$@"; fi
}

begin() { # stage arms...
  batteryok || stop $1
  input keyevent KEYCODE_WAKEUP
  state $1
  echo "START $1 $(date +%H:%M:%S)" >> $LOG
  for a in "$@"; do rm -f $OUT/$a.txt; done
}
finish() { # stage arms...
  s=$1; msg=""
  for a in "$@"; do msg="$msg $a=$(grep -c '"cold"' $OUT/$a.txt 2>/dev/null)"; done
  echo "DONE $s $(date +%H:%M:%S) cold lines:$msg" >> $LOG
  am force-stop $PKG
  sleep 5
}

stageA() {
  begin stageA native guest cf-cachefirst cf-parallel cf-throttle cf-throttle-items
  k=0
  while [ $k -le $N ]; do
    one native $k -e form native
    one guest $k -e form guest
    one cf-cachefirst $k -e form guest -e x cachedframe
    one cf-parallel $k -e form guest -e x cachedframe,parallel
    one cf-throttle $k -e form guest -e x cachedframe,throttle
    one cf-throttle-items $k -e form guest -e x cachedframe,throttle,throttleitems
    k=$((k + 1))
  done
  finish stageA native guest cf-cachefirst cf-parallel cf-throttle cf-throttle-items
}

stageB() {
  begin stageB guest-nf cf-noframe
  k=0
  while [ $k -le $N ]; do
    one guest-nf $k -e form guest
    # A new session every launch, so the store deletes every frame first (A-4's "after a session
    # change"); the label stays a hash in the app, never the id.
    one cf-noframe $k -e form guest -e x cachedframe --es a6session nf$k
    k=$((k + 1))
  done
  finish stageB guest-nf cf-noframe
}

# NF5 A6b: the ordering arms (README, "A6b"). stageC (hit arms) and stageD (no-frame arms: a new
# session every launch, a different one per arm so consecutive launches always change it) are
# interleaved, each with its own guests: `loadfirst` also applies to the PLAIN guest (guest-cl,
# guest-dl: `-e x loadfirst`), so the cf-loadfirst* arms are judged against a guest that starts its
# load as early as they do; cf-ioread* keep guest-c/guest-d. stageP is interleaved too, with a PRIMER
# launch before every measured one (NF4's prestart acts on the PREVIOUS launch's wish): see stageP.
stageC() {
  begin stageC guest-c guest-cl cf-loadfirst cf-ioread cf-loadfirst-ioread
  k=0
  while [ $k -le $N ]; do
    # The order inside a round ROTATES by the round number (round k starts at arm k mod 5): each arm's
    # POSITION in the round is balanced (every position twice at N=10). Its predecessor is not (a fixed
    # cycle: each arm follows the same arm in 4 of 5 rounds); harmless given the force-stop and sleep
    # between launches.
    r=0
    while [ $r -lt 5 ]; do
      case $(( (r + k) % 5 )) in
        0) one guest-c $k -e form guest ;;
        1) one guest-cl $k -e form guest -e x loadfirst ;;
        2) one cf-loadfirst $k -e form guest -e x cachedframe,loadfirst ;;
        3) one cf-ioread $k -e form guest -e x cachedframe,ioread ;;
        4) one cf-loadfirst-ioread $k -e form guest -e x cachedframe,loadfirst,ioread ;;
      esac
      r=$((r + 1))
    done
    k=$((k + 1))
  done
  finish stageC guest-c guest-cl cf-loadfirst cf-ioread cf-loadfirst-ioread
}
stageD() {
  begin stageD guest-d guest-dl cf-loadfirst-nf cf-ioread-nf cf-loadfirst-ioread-nf
  k=0
  while [ $k -le $N ]; do
    r=0
    while [ $r -lt 5 ]; do
      # rotated per round, as stageC; sessions are per arm and round, so consecutive launches always change it
      case $(( (r + k) % 5 )) in
        0) one guest-d $k -e form guest ;;
        1) one guest-dl $k -e form guest -e x loadfirst ;;
        2) one cf-loadfirst-nf $k -e form guest -e x cachedframe,loadfirst --es a6session nfL$k ;;
        3) one cf-ioread-nf $k -e form guest -e x cachedframe,ioread --es a6session nfI$k ;;
        4) one cf-loadfirst-ioread-nf $k -e form guest -e x cachedframe,loadfirst,ioread --es a6session nfB$k ;;
      esac
      r=$((r + 1))
    done
    k=$((k + 1))
  done
  finish stageD guest-d guest-dl cf-loadfirst-nf cf-ioread-nf cf-loadfirst-ioread-nf
}
# stageP, INTERLEAVED with primers: the provider prestarts from the PREVIOUS launch's wish, and
# ThreewayGuest.takePrestarted uses it only when this launch's `x` is the same. So each measured
# launch is preceded by a PRIMER launch with its own `x` (not recorded: out/_primer.txt is removed),
# and the arms can alternate round after round: guest-prestart, cf-prestart and cf-prestart-nf each
# measured one minute from the others, not in blocks minutes apart (A-4's bar is 10 ms). The primer of
# cf-prestart-nf has the default session, so the measured launch really changes it (and deletes the
# frame the primer recorded); a measured launch's cold line must carry `prestartUsed` (analyse.sh).
primer() { CUR=_primer; launch "$@"; }
stageP() {
  begin stageP guest-prestart cf-prestart cf-prestart-nf _primer
  k=0
  while [ $k -le $N ]; do
    primer -e form guest -e x prestart
    one guest-prestart $k -e form guest -e x prestart
    primer -e form guest -e x cachedframe,prestart
    one cf-prestart $k -e form guest -e x cachedframe,prestart
    primer -e form guest -e x cachedframe,prestart
    one cf-prestart-nf $k -e form guest -e x cachedframe,prestart --es a6session nfP$k
    k=$((k + 1))
  done
  rm -f $OUT/_primer.txt
  finish stageP guest-prestart cf-prestart cf-prestart-nf
}
# a5b: A-5's pixel check on the arms whose frame lands in a LATER composition (loadfirst, ioread): five
# measured launches each, images named per arm (a5-<arm>-<uptime>), analysed as A-5[<arm>].
a5b() {
  cold cf-a5-loadfirst $NA5 -e form guest -e x cachedframe,loadfirst,a5px --es a6arm cf-a5-loadfirst
  cold cf-a5-ioread $NA5 -e form guest -e x cachedframe,ioread,a5px --es a6arm cf-a5-ioread
  cold cf-a5-loadfirst-ioread $NA5 -e form guest -e x cachedframe,loadfirst,ioread,a5px --es a6arm cf-a5-loadfirst-ioread
  for p in /sdcard/Android/data/$PKG/files/a5-cf-a5-*.png; do [ -f "$p" ] && mv "$p" $OUT/; done
}

# cold <arm> <n> <extras...>: one arm alone, one unmeasured launch and n measured ones.
cold() {
  a=$1; n=$2; shift 2
  begin $a $a
  k=0
  while [ $k -le $n ]; do one $a $k "$@"; k=$((k + 1)); done
  finish $a $a
}

# A-7 (README, "A-7's sequence"): every launch labelled (a6case). A configuration (a6cfg) is applied
# by the NEXT process, so each case is: set the wish (this launch still default), the case's launch
# (recorded on screen, 6 s), clear the wish (this launch still the case's), and back to the default.
# The default frame stays stored through a configuration case (another configuration is another
# file); a session change or a new release deletes it, so those cases re-prime twice.
X="-e form guest -e x cachedframe"
rec() { # label extras...: the case's launch, with a screen recording from just before its start
  l=$1; shift
  batteryok || stop a7
  am force-stop $PKG
  sleep 4
  input keyevent KEYCODE_WAKEUP
  before=$(grep -c '"cold"' $F 2>/dev/null)
  screenrecord --time-limit 6 $OUT/a7-$l.mp4 &
  sleep 1
  am start -n $ACT --ez overLockScreen true --ez localApi true $X --es a6case $l "$@" >/dev/null 2>&1
  i=0
  while [ $i -lt 30 ]; do
    sleep 1; i=$((i + 1))
    now=$(grep -c '"cold"' $F 2>/dev/null)
    [ "${now:-0}" -gt "${before:-0}" ] && break
  done
  if [ $i -ge 30 ]; then echo "TIMEOUT $(date +%H:%M:%S) a7 $l" >> $LOG; else grep '"cold"' $F | tail -1 >> $OUT/a7.txt; fi
  wait
  sleep 2
}
a7() {
  begin a7 a7
  CUR=a7
  launch $X --es a6case prime-1 --es a6cfg -
  launch $X --es a6case prime-2
  for c in fontscale:fontScale=1.3 locale:locale=hi-IN dark:night=flip; do
    l=${c%%:*}; cfg=${c#*:}
    launch $X --es a6case $l-set --es a6cfg "$cfg"
    rec $l
    launch $X --es a6case $l-clear --es a6cfg -
    launch $X --es a6case $l-back
  done
  rec signout --es a6session -
  launch $X --es a6case signout-back
  launch $X --es a6case signout-back2
  rec deeplink --es a6route detail/7
  launch $X --es a6case deeplink-back
  rec release --es a6release r2
  launch $X --es a6case release-back
  launch $X --es a6case release-back2
  rec control
  finish a7 a7
}

run() {
  case "$1" in
    stageA) stageA ;;
    stageB) stageB ;;
    stageC) stageC ;;
    stageD) stageD ;;
    stageP) stageP ;;
    a5b) a5b ;;
    cf-shell) cold cf-shell $N -e form guest -e x cachedframe,shell ;;
    cf-a5)
      cold cf-a5 $NA5 -e form guest -e x cachedframe,a5px
      # The swap's images per launch (a5-<launch>-frame.png, -live.png, -bad.png), for the owner to read.
      for p in /sdcard/Android/data/$PKG/files/a5-*.png; do [ -f "$p" ] && mv "$p" $OUT/; done ;;
    a5fault)
      # A-5's self-check: the swap's frames after its first drawn empty for 60 ms (a6fault). To read it:
      # copy out/cf-a5-fault.txt to cf-a5.txt in a scratch directory and run analyse.sh there: NOT MET.
      cold cf-a5-fault $NA5 -e form guest -e x cachedframe,a5px --es a6fault emptyswap
      # (its cold lines log a6_fault; its images are a5f-*.png, apart from cf-a5's a5-*.png)
      for p in /sdcard/Android/data/$PKG/files/a5f-*.png; do [ -f "$p" ] && mv "$p" $OUT/; done ;;
    a7) a7 ;;
    *) echo "run.sh: unknown stage $1" >&2; return 2 ;;
  esac
}

rm -f $D/done.txt
if [ -n "$1" ]; then for a in "$@"; do run "$a"; done; else
  rm -f $F
  for a in $STAGES; do run $a; done
fi
N=$N NA5=$NA5 sh $D/analyse.sh $OUT > $OUT/analysis.txt 2>&1
echo done > $D/done.txt
