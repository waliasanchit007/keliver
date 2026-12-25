# shellcheck shell=bash
# Sourced by ci/device.sh: tells an emulator that hung from an app that failed. On 2026-12-25 GitHub's
# emulator took 127 s to boot, did not reach the relay within 60 s, and "System UI isn't responding" then
# covered every screen: 60 checks failed in PR #624's local-maven leg, none of them about the pull request.
#
#   emulator_ready [<port> <path>]   before the checks of a section: System UI answers and, with a port, the
#                                    emulator reaches this machine's server there within REACH_SECONDS. If
#                                    not, the emulator is started again, ONCE in a run, which the results
#                                    say (a NOTE line); if that did not help, emulator_hung.
#   stop_if_hung <status>            after a reading of the screen (drive.py, anr_dump): on 120, System UI
#                                    still hung after "Close app", emulator_hung.
#   emulator_hung [<what>]           one FAIL row, and the run ends there, red.
#
# On a phone emulator_ready does nothing: nobody's phone is restarted. A server that does not answer on
# this machine either is not the emulator's fault: that is said, and the checks give the verdict.
# Uses SERIAL, EV, HERE, HOST_ADDR, DEVICE_KIND, IS_EMU, pass, fail, bad and anr_dump. Test:
# emulator-health-test.sh.
REACH_SECONDS=60
BOOT_SECONDS=300
EMULATOR_RESTARTED=0

# adb, which on a hung emulator may never answer; macOS has no timeout command.
health_adb(){ if command -v timeout > /dev/null 2>&1; then timeout 30 adb -s "$SERIAL" "$@"; else adb -s "$SERIAL" "$@"; fi; }
health_now(){ echo "$SECONDS"; }   # the test has a clock of its own
booted(){ [ "$(health_adb shell getprop sys.boot_completed 2>/dev/null | tr -d '\r')" = 1 ]; }
# Differs from boot to boot; two sources, should an image keep one of them from the shell.
boot_id(){ health_adb shell "cat /proc/sys/kernel/random/boot_id; getprop ro.boottime.init" 2>/dev/null | tr -d '\r\n'; }

emulator_hung(){ # [<what hung>]
  local device=emulator; [ "$IS_EMU" = 1 ] || device=phone
  bad "the $device hung (${1:-System UI}), not a verdict on the app"
  # shellcheck disable=SC2154  # device.sh's counts
  echo "device: passed $pass, failed $fail"
  exit 1
}
stop_if_hung(){ [ "$1" != 120 ] || emulator_hung; }

# Whether the emulator gets an answer from this machine's <port> within REACH_SECONDS: the boot is over
# (sys.boot_completed, set once BOOT_COMPLETED is sent) and the probe answers THREE times in a row, so a
# route that is still coming up (a DHCP exchange, the link set up again) is not mistaken for a ready one
# by a single lucky answer. The probe is the image's toybox `nc` (in every Android image since 6): an HTTP
# request, answered with an HTTP status line; no `-z`, whose toybox support varies.
emulator_reaches(){ # <port> <path>
  local t0 in_a_row=0
  t0="$(health_now)"
  while [ $(($(health_now) - t0)) -lt "$REACH_SECONDS" ]; do
    if booted && health_adb shell "printf 'GET $2 HTTP/1.0\r\n\r\n' | toybox nc -w 2 $HOST_ADDR $1" 2>/dev/null \
         | tr -d '\r' | grep '^HTTP/' > /dev/null; then
      in_a_row=$((in_a_row + 1))
    else
      in_a_row=0
    fi
    if [ "$in_a_row" -ge 3 ]; then
      echo "    emulator booted and reaches $HOST_ADDR:$1 (3 probes in a row) after $(($(health_now) - t0)) s"
      return 0
    fi
    sleep 2
  done
  return 1
}

emulator_restart(){ # <why>: 0 when it is up again; 1 when it did not come back, or had its restart already
  local before now t0
  [ "$EMULATOR_RESTARTED" = 0 ] || return 1
  EMULATOR_RESTARTED=1
  echo "    NOTE: $1; restarting the emulator, once"
  echo "NOTE the emulator was restarted, once: $1" >> "$EV/device.results"
  before="$(boot_id)"
  health_adb reboot
  sleep 10
  t0="$(health_now)"
  while [ $(($(health_now) - t0)) -lt "$BOOT_SECONDS" ]; do
    now="$(boot_id)"
    if [ -n "$now" ] && [ "$now" != "$before" ] && booted; then
      # What the workflow's emulator step does after a boot and a restart undoes; settings survive.
      health_adb shell input keyevent 82 > /dev/null 2>&1
      health_adb logcat -G 2M > /dev/null 2>&1
      sleep 15   # System UI and the launcher draw their first screens
      echo "    the emulator is up again after $(($(health_now) - t0)) s"
      return 0
    fi
    sleep 3
  done
  echo "    the emulator did not come back within $BOOT_SECONDS s"
  return 1
}

emulator_ready(){ # [<port> <path>]
  local what
  [ "$DEVICE_KIND" = emulator ] && [ "$IS_EMU" = 1 ] || return 0
  while :; do
    what=""
    if [ -n "${1:-}" ] && ! emulator_reaches "$1" "$2"; then
      if ! curl -s -m 5 -o /dev/null "http://localhost:$1$2"; then
        echo "    NOTE: nothing answers on this machine's :$1 either, so the emulator is not to blame; going on, the checks report the outcome"
        return 0
      fi
      what="it does not reach $HOST_ADDR:$1"
    fi
    if [ -z "$what" ]; then
      anr_dump /sdcard/emulator-health.xml "$EV/emulator-health.xml"
      [ $? = 120 ] || return 0
      what="System UI"
    fi
    emulator_restart "it hung ($what)" || emulator_hung "$what"
  done
}
