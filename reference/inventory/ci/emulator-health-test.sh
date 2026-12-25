#!/usr/bin/env bash
# emulator-health.sh's and anr-dump.sh's own cases, with a stand-in adb, curl and clock: no device,
# no waiting. The stand-in device is a folder:
#   boots         how often it has started (the boot id)
#   route-from    the boot from which it reaches this machine (1: at once, 9: never)
#   dialogs-<n>   what covers the screen in boot n: a line for each dump, "ui" (System UI's dialog),
#                 "app" (our app's) or "-" (nothing); the last line stays
#   dead          when it is there, a restart never comes back
#   log           the taps and the restarts
set -uo pipefail
HERE="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd -P)"
D="$(mktemp -d "${TMPDIR:-/tmp}/emulator-health-test.XXXXXX")"; trap 'rm -rf "$D"' EXIT
export DEV="$D/device" FIXTURE="$HERE/fixtures/anr-system-ui.xml"
mkdir -p "$D/bin"
cat > "$D/bin/adb" <<'EOF'
#!/usr/bin/env bash
shift 2   # -s <serial>
boot="$(cat "$DEV/boots")"
case "$*" in
  reboot) echo restart >> "$DEV/log"; echo $((boot + 1)) > "$DEV/boots" ;;
  *"getprop sys.boot_completed") if [ -f "$DEV/dead" ] && [ "$boot" -gt 1 ]; then echo 0; else echo 1; fi ;;
  *boot_id*) echo "boot-$boot" ;;
  *"toybox nc"*) if [ "$boot" -ge "$(cat "$DEV/route-from")" ]; then printf 'HTTP/1.0 200 OK\r\n'; fi ;;
  *"uiautomator dump"*)
    f="$DEV/dialogs-$boot"; head -1 "$f" > "$DEV/shows"
    if [ "$(wc -l < "$f")" -gt 1 ]; then tail -n +2 "$f" > "$f.rest"; mv "$f.rest" "$f"; fi ;;
  "shell cat "*)
    case "$(cat "$DEV/shows")" in
      ui) cat "$FIXTURE" ;;
      app) sed "s/System UI isn/Inventory isn/" "$FIXTURE" ;;
      *) echo '<?xml version="1.0"?><hierarchy><node text="Inventory" package="inventory.host" bounds="[0,0][9,9]" /></hierarchy>' ;;
    esac ;;
  "shell input tap 540 1290") echo wait >> "$DEV/log" ;;
  "shell input tap 540 1160") echo close >> "$DEV/log" ;;
  "shell input tap "*) echo "tap elsewhere: $*" >> "$DEV/log" ;;
esac
exit 0
EOF
# shellcheck disable=SC2016  # the stand-in expands it
printf '%s\n' '#!/bin/sh' '[ ! -f "$DEV/no-server" ]' > "$D/bin/curl"   # whether this machine's server answers
chmod +x "$D/bin/adb" "$D/bin/curl"
export PATH="$D/bin:$PATH"

# What device.sh gives them.
# shellcheck disable=SC2034  # the sourced files read them
export SERIAL=emulator-0 HOST_ADDR=10.0.2.2
DEVICE_KIND=emulator; IS_EMU=1; EV="$D/ev"; pass=0; fail=0
bad(){ fail=$((fail + 1)); echo "FAIL $1" >> "$EV/device.results"; }
# shellcheck source=anr-dump.sh
. "$HERE/anr-dump.sh"
# shellcheck source=emulator-health.sh
. "$HERE/emulator-health.sh"
# The clock: a file, because the clock is read in subshells; only sleep moves it.
sleep(){ local t; t="$(cat "$D/clock")"; echo $((t + $1)) > "$D/clock"; }
health_now(){ cat "$D/clock"; }

n=0; failed=0
is(){ # <what> <got> <expected>
  n=$((n + 1)); [ "$2" = "$3" ] || { echo "emulator-health: $1: got '$2', expected '$3'"; failed=$((failed + 1)); }
}
device(){ # <route from boot> <boot 1's dialogs> [<boot 2's>]
  rm -rf "$DEV" "$EV"; mkdir -p "$DEV" "$EV"
  echo 1 > "$DEV/boots"; echo "$1" > "$DEV/route-from"; : > "$DEV/log"; : > "$EV/device.results"; echo 0 > "$D/clock"
  tr ' ' '\n' <<<"$2" > "$DEV/dialogs-1"; tr ' ' '\n' <<<"${3:--}" > "$DEV/dialogs-2"
}
# Runs a command as device.sh would, in a shell of its own, since a hung emulator ends it. Prints
# "<went on|ended N>; <the log>; <device.results>".
run(){
  local how rc
  ( "$@"; rc=$?; echo "$rc" > "$D/status"; exit 77 ) > "$D/out" 2>&1; rc=$?
  how="ended $rc"; [ "$rc" = 77 ] && how="went on"
  echo "$how; $(tr '\n' ' ' < "$DEV/log" | sed 's/ $//'); $(tr '\n' '|' < "$EV/device.results" | sed 's/|$//')"
}
HUNG="FAIL the emulator hung (System UI), not a verdict on the app"

device 1 -
is "a healthy emulator" "$(run emulator_ready 8077 /devstate)" "went on; ; "
device 1 "ui -"
is "a dialog that one Wait ends" "$(run emulator_ready)" "went on; wait; "
device 1 "ui ui ui -"
is "System UI closed once, then well" "$(run emulator_ready)" "went on; wait wait close; "
device 1 "ui" "-"
is "System UI hangs: restarted once" "$(run emulator_ready)" "went on; wait wait close restart; NOTE the emulator was restarted, once: it hung (System UI)"
device 1 "ui" "ui"
is "System UI hangs after the restart too" "$(run emulator_ready)" \
  "ended 1; wait wait close restart wait wait close; NOTE the emulator was restarted, once: it hung (System UI)|$HUNG"
device 2 "-"
is "no route to the relay: restarted once" "$(run emulator_ready 8077 /devstate)" "went on; restart; NOTE the emulator was restarted, once: it hung (it does not reach 10.0.2.2:8077)"
device 9 "-"
is "no route after the restart either" "$(run emulator_ready 8077 /devstate)" \
  "ended 1; restart; NOTE the emulator was restarted, once: it hung (it does not reach 10.0.2.2:8077)|FAIL the emulator hung (it does not reach 10.0.2.2:8077), not a verdict on the app"
device 9 "-"; : > "$DEV/no-server"
is "no server on this machine: not the emulator's fault" "$(run emulator_ready 8077 /devstate)" "went on; ; "
device 2 "-"; : > "$DEV/dead"
is "a restart that never comes back" "$(run emulator_ready 8077 /devstate)" \
  "ended 1; restart; NOTE the emulator was restarted, once: it hung (it does not reach 10.0.2.2:8077)|FAIL the emulator hung (it does not reach 10.0.2.2:8077), not a verdict on the app"
twice(){ emulator_ready; emulator_ready 8077 /devstate; }
device 9 "ui" "-"
is "one restart in a run, not one for each cause" "$(run twice)" \
  "ended 1; wait wait close restart; NOTE the emulator was restarted, once: it hung (System UI)|FAIL the emulator hung (it does not reach 10.0.2.2:8077), not a verdict on the app"
device 1 "app"
is "our own app's dialog is never closed, nor a reason to restart" "$(run emulator_ready)" "went on; wait wait; "
device 9 "ui"; IS_EMU=0
is "a phone is left alone" "$(run emulator_ready 8077 /devstate)" "went on; ; "
# shellcheck disable=SC2034  # emulator-health.sh reads it
IS_EMU=1

# A reading later in the run.
device 1 "ui"
is "a reading behind a hung System UI" "$(run anr_dump /sdcard/x.xml "$EV/x.xml") $(cat "$D/status")" "went on; wait wait close;  120"
device 1 "app"
is "a reading behind our app's dialog" "$(run anr_dump /sdcard/x.xml "$EV/x.xml") $(cat "$D/status")" "went on; wait wait;  0"
is "  which stays in the dump" "$(grep -c "Inventory isn't responding" "$EV/x.xml")" 1
device 1 -
is "120 ends the run with one line" "$(run stop_if_hung 120)" "ended 1; ; $HUNG"
device 1 -
is "a count of failed checks does not" "$(run stop_if_hung 100)" "went on; ; "

[ "$failed" = 0 ] && echo "emulator-health.sh: $n cases"
[ "$failed" = 0 ]
