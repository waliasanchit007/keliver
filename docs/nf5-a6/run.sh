#!/system/bin/sh
# NF5 A6: the cached first frame's arms, cold launches of the three-way bench (docs/nf5-a6/README.md).
# Runs ON THE PHONE, from /data/local/tmp/nf5a6 (this directory, pushed):
#   adb shell '(nohup sh /data/local/tmp/nf5a6/run.sh < /dev/null > /data/local/tmp/nf5a6/log.txt 2>&1 &)'
# then poll for /data/local/tmp/nf5a6/done.txt (about 20 minutes): `done`, or `stopped: battery ...`
# when the battery stop ended the run before an arm (exit 3). `run.sh <arm> ...` runs those arms.
# Each arm: one unmeasured launch, then N cold launches (am force-stop, 4 s, launch, wait for the
# process's "cold" line), into out/<arm>.txt; then out/analysis.txt (analyse.sh). Every am call
# names dev.keliver.sample; nothing changes a setting (A-7's cases are in-app overrides).
D=/data/local/tmp/nf5a6
PKG=dev.keliver.sample
ACT=$PKG/dev.keliver.sample.host.threeway.ThreewayActivity
F=/sdcard/Android/data/$PKG/files/threeway-results.txt
OUT=$D/out
LOG=$OUT/run.log
N=${N:-10}
NA5=${NA5:-5}
ARMS="native guest cf-cachefirst cf-parallel cf-throttle cf-noframe cf-shell cf-a5 a7"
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

# One cold launch with these extras: wait (30 s at most) for the process's "cold" line, which the
# cached-frame arm logs once the launch has settled (A6CachedFrame.whenSettled).
launch() {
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
  [ $i -ge 30 ] && echo "TIMEOUT $(date +%H:%M:%S) $*" >> $LOG
  sleep 2
}

# cold <label> <n> <extras...>: one unmeasured launch, then n measured ones.
cold() {
  label=$1; n=$2; shift 2
  batteryok || stop $label
  input keyevent KEYCODE_WAKEUP
  state $label
  echo "START $label $(date +%H:%M:%S) $*" >> $LOG
  rm -f $F
  k=0
  while [ $k -le $n ]; do
    # cf-noframe: a new session every launch, so the store deletes every frame first (A-4's "after a
    # session change"); the label stays a hash in the app, never the id.
    if [ "$label" = cf-noframe ]; then launch "$@" --es a6session nf$k; else launch "$@"; fi
    k=$((k + 1))
  done
  cp $F $OUT/$label.txt 2>/dev/null
  echo "DONE $label $(date +%H:%M:%S) $(grep -c '"cold"' $F 2>/dev/null) cold lines" >> $LOG
  am force-stop $PKG
  sleep 5
}

# A-7 (README, "A-7's sequence"): every launch labelled (a6case). A configuration (a6cfg) is applied
# by the NEXT process, so each case is: set the wish (this launch still default), the case's launch
# (recorded on screen, 6 s), clear the wish (this launch still the case's), and back to the default.
# The default frame stays stored through a configuration case (another configuration is another
# file); a session change or a new release deletes it, so those cases re-prime twice.
X="-e form guest -e x cachedframe"
rec() { # label extras...: the case's launch, with a screen recording from just before its start
  l=$1; shift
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
  wait
  sleep 2
}
a7() {
  batteryok || stop a7
  input keyevent KEYCODE_WAKEUP
  state a7
  echo "START a7 $(date +%H:%M:%S)" >> $LOG
  rm -f $F
  launch $X --es a6case prime-1
  launch $X --es a6case prime-2
  for c in fontscale:fontScale=1.3 locale:locale=hi-IN dark:night=yes; do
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
  cp $F $OUT/a7.txt 2>/dev/null
  echo "DONE a7 $(date +%H:%M:%S) $(grep -c '"cold"' $F 2>/dev/null) cold lines" >> $LOG
  am force-stop $PKG
  sleep 5
}

run() {
  case "$1" in
    native) cold native $N -e form native ;;
    guest) cold guest $N -e form guest ;;
    cf-cachefirst) cold cf-cachefirst $N -e form guest -e x cachedframe ;;
    cf-parallel) cold cf-parallel $N -e form guest -e x cachedframe,parallel ;;
    cf-throttle) cold cf-throttle $N -e form guest -e x cachedframe,throttle ;;
    cf-noframe) cold cf-noframe $N -e form guest -e x cachedframe ;;
    cf-shell) cold cf-shell $N -e form guest -e x cachedframe,shell ;;
    cf-a5)
      cold cf-a5 $NA5 -e form guest -e x cachedframe,a5px
      # The swap's two images per launch (a5-<launch>-frame.png, -live.png), for the owner to read.
      for p in /sdcard/Android/data/$PKG/files/a5-*.png; do [ -f "$p" ] && mv "$p" $OUT/; done ;;
    a7) a7 ;;
    *) echo "run.sh: unknown arm $1" >&2; return 2 ;;
  esac
}

rm -f $D/done.txt
if [ -n "$1" ]; then for a in "$@"; do run "$a"; done; else
  for a in $ARMS; do run $a; done
fi
N=$N NA5=$NA5 sh $D/analyse.sh $OUT > $OUT/analysis.txt 2>&1
echo done > $D/done.txt
