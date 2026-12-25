# shellcheck shell=bash
# Sourced by ci/device.sh: anr_dump, a uiautomator dump that survives the system's "isn't responding" dialog.
# Same retry as drive.py's dump() (anr_dialog.py; run 48940330709): when the dump shows the dialog, tap "Wait",
# let the screen settle and dump again, at most twice; if it is still there and names System UI, tap "Close app"
# once (Android starts System UI again, the app stays); each retry is said on stdout.
#   anr_dump <remote-path> <local-file>   uses SERIAL and HERE
# Returns 0, or 120 when System UI hangs even then: the dump says nothing about the app (emulator-health.sh).
anr_dump() {
  local remote="$1" local_file="$2" attempt tap
  for attempt in 0 1 2 3; do
    adb -s "$SERIAL" shell rm -f "$remote"
    adb -s "$SERIAL" shell uiautomator dump "$remote" > /dev/null 2>&1
    adb -s "$SERIAL" shell cat "$remote" > "$local_file"
    tap="$(python3 -I "$HERE/anr_dialog.py" "$local_file" 2>/dev/null || true)"
    [ -n "$tap" ] || return 0
    if [ "$attempt" -ge 2 ]; then
      tap="$(python3 -I "$HERE/anr_dialog.py" --close-system-ui "$local_file" 2>/dev/null || true)"
      if [ -z "$tap" ]; then
        echo "  ANR   the dialog was still there after 2 waits ($local_file): giving up, the dump with the dialog is the state's own"
        return 0
      elif [ "$attempt" -eq 3 ]; then
        echo "  ANR   System UI hangs again ($local_file): no screen of the app can be read"
        return 120
      fi
      echo "  ANR   System UI still hangs after 2 waits ($local_file): tapping Close app (Android starts System UI again, the app stays), then dumping again"
    else
      echo "  ANR   the system's 'isn't responding' dialog covered the screen ($local_file): tapping Wait ($((attempt + 1))/2), then dumping again"
    fi
    # shellcheck disable=SC2086  # "x y" is two arguments
    adb -s "$SERIAL" shell input tap $tap
    if [ "$attempt" -eq 2 ]; then sleep 15; else sleep 5; fi
  done
}
