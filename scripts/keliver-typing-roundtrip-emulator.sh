#!/usr/bin/env bash
#
# keliver-typing-roundtrip-emulator — MS4-17's typing round trip on an emulator or device.
#
#   scripts/keliver-typing-roundtrip-emulator.sh <package> <activity> <evidence-dir> [--serial S]
#
# Runs against a host app that draws the M3InputsPanel screen (keliver-compose-core-composeui's
# samples; a text field on a TextFieldState seeded "Ada", and a Text reading "Hello, <state>"). It:
#   1. starts the activity and waits for "Hello, Ada";
#   2. taps the first text field, types "!" with the keyboard path (`adb shell input text`), and requires the
#      guest's Text to read "Hello, Ada!" (the edit went host -> guest -> host once);
#   3. types "?" and requires "Hello, Ada!?" (the cursor followed the first edit, and the guest did not undo it).
# Evidence (uiautomator dumps) goes to <evidence-dir>.
#
# UNVERIFIED until a host app draws the generated API (the reference app does after MS4-32): the JVM
# host test M3InputsTest covers the same assertions with a real field, and this script is for the batched
# device session.
set -euo pipefail

PKG="${1:?usage: $0 <package> <activity> <evidence-dir> [--serial S]}"
ACTIVITY="${2:?usage: $0 <package> <activity> <evidence-dir> [--serial S]}"
EV="${3:?usage: $0 <package> <activity> <evidence-dir> [--serial S]}"
shift 3
SERIAL=""
while [ $# -gt 0 ]; do
  case "$1" in --serial) SERIAL="${2:?}"; shift 2 ;; *) echo "unknown: $1" >&2; exit 2 ;; esac
done

adbx() {
  if [ -n "$SERIAL" ]; then adb -s "$SERIAL" "$@"; else adb "$@"; fi
}

mkdir -p "$EV"

dump() { # <name>: the screen's text, written to the evidence directory
  adbx shell uiautomator dump /sdcard/keliver-typing.xml >/dev/null
  adbx pull /sdcard/keliver-typing.xml "$EV/$1.xml" >/dev/null
}

wait_for() { # <text> <name>: the dump contains the text within 20 s
  local i=0
  while [ "$i" -lt 20 ]; do
    dump "$2"
    if grep -q "text=\"$1\"" "$EV/$2.xml"; then return 0; fi
    sleep 1
    i=$((i + 1))
  done
  echo "FAIL: '$1' never appeared (see $EV/$2.xml)" >&2
  return 1
}

adbx shell am start -n "$PKG/$ACTIVITY" >/dev/null
wait_for "Hello, Ada" start

# The first editable node's centre, from the dump's bounds (EditText class).
bounds="$(grep -o 'class="android.widget.EditText"[^>]*bounds="\[[0-9]*,[0-9]*\]\[[0-9]*,[0-9]*\]"' "$EV/start.xml" | head -1 | grep -o '\[[0-9]*,[0-9]*\]\[[0-9]*,[0-9]*\]')"
[ -n "$bounds" ] || { echo "FAIL: no text field on screen (see $EV/start.xml)" >&2; exit 1; }
x1="$(echo "$bounds" | sed 's/\[\([0-9]*\),.*/\1/')"
y1="$(echo "$bounds" | sed 's/\[[0-9]*,\([0-9]*\)\].*/\1/')"
x2="$(echo "$bounds" | sed 's/.*\]\[\([0-9]*\),.*/\1/')"
y2="$(echo "$bounds" | sed 's/.*,\([0-9]*\)\]$/\1/')"
adbx shell input tap $(((x1 + x2) / 2)) $(((y1 + y2) / 2))
sleep 1

adbx shell input text '!'
wait_for "Hello, Ada!" typed-1
adbx shell input text '?'
wait_for "Hello, Ada!?" typed-2

echo "ok: typing reached the guest and came back (evidence in $EV)"
