# shellcheck shell=bash
# Sourced by ci/device.sh: anr_dump, a uiautomator dump that survives the system's "isn't responding" dialog.
# Same retry as drive.py's dump() (anr_dialog.py; run 48940330709): when the dump shows the dialog, tap "Wait",
# let the screen settle and dump again, at most twice; each retry is said on stdout.
#   anr_dump <remote-path> <local-file>   uses SERIAL and HERE
anr_dump() {
  local remote="$1" local_file="$2" attempt tap
  for attempt in 0 1 2; do
    adb -s "$SERIAL" shell rm -f "$remote"
    adb -s "$SERIAL" shell uiautomator dump "$remote" > /dev/null 2>&1
    adb -s "$SERIAL" shell cat "$remote" > "$local_file"
    tap="$(python3 -I "$HERE/anr_dialog.py" "$local_file" 2>/dev/null || true)"
    [ -n "$tap" ] || break
    if [ "$attempt" -eq 2 ]; then
      echo "  ANR   the dialog was still there after 2 waits ($local_file): giving up, the dump with the dialog is the state's own"
      break
    fi
    echo "  ANR   the system's 'isn't responding' dialog covered the screen ($local_file): tapping Wait ($((attempt + 1))/2), then dumping again"
    # shellcheck disable=SC2086  # "x y" is two arguments
    adb -s "$SERIAL" shell input tap $tap
    sleep 5
  done
}
