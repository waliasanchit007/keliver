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
# Each arm: R launches (am force-stop, 4 s, launch, wait for the kit's `"b1":"end"` line). Each launch
# measures every case 3 + 20 times unpaused and at each slice budget (B1ShellsKit.kt). Every am call
# names dev.keliver.sample; nothing changes a setting. The fixture API is the app's own (localApi).
D=/data/local/tmp/nf5b1
PKG=dev.keliver.sample
ACT=$PKG/dev.keliver.sample.host.threeway.ThreewayActivity
F=/sdcard/Android/data/$PKG/files/threeway-results.txt
OUT=$D/out
LOG=$OUT/run.log
R=${R:-3}
ARMS="shells heavy"
mkdir -p $OUT

# A6's (and the C11 reference's) battery stop: true when the battery is at 30% or more, or a charger
# (AC or USB) powers the phone.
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

# launch <arm> <round> <x>: one launch; its b1 lines go to out/<arm>.txt. Waits 30 minutes at most for
# the kit's end line (or its failure line); the emulator's shells launch took 60 s, the A12's about 8 min.
launch() {
  batteryok || stop "$1 $2"
  state "$1 $2"
  am force-stop $PKG
  sleep 4
  input keyevent KEYCODE_WAKEUP
  before=$(cat $F 2>/dev/null | wc -l)
  am start -n $ACT --ez overLockScreen true --ez localApi true --es form guest --es x "$3" --es bench b1 >/dev/null 2>&1
  i=0
  while [ $i -lt 1800 ]; do
    sleep 2; i=$((i + 2))
    tail -n +$((before + 1)) $F 2>/dev/null | grep -q -e '"b1":"end"' -e '"b1":"failed"' -e '"error":"bench b1' && break
  done
  tail -n +$((before + 1)) $F 2>/dev/null | grep -e '"b1"' -e '"error"' >> $OUT/$1.txt
  if [ $i -ge 1800 ]; then echo "TIMEOUT $(date +%H:%M:%S) $1 $2" >> $LOG; else echo "DONE $1 $2 $(date +%H:%M:%S) after ${i}s" >> $LOG; fi
  am force-stop $PKG
  sleep 3
}

arm() {
  rm -f $OUT/$1.txt
  echo "START $1 $(date +%H:%M:%S)" >> $LOG
  k=1
  while [ $k -le $R ]; do
    case $1 in
      shells) launch shells $k b1 ;;
      heavy) launch heavy $k b1,heavy ;;
      *) echo "unknown arm $1" >> $LOG ;;
    esac
    k=$((k + 1))
  done
}

rm -f $D/done.txt
[ $# -gt 0 ] && ARMS="$*"
for a in $ARMS; do arm $a; done
sh $D/analyse.sh $OUT > $OUT/analysis.txt 2>&1
echo done > $D/done.txt
