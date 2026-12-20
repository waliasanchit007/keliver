"""The Android "isn't responding" (ANR) dialog in a uiautomator dump, for drive.py.

On a slow CI emulator the system can put "System UI isn't responding" (Close app / Wait) over the app
(run 48940330709: every title read of the local-maven leg failed behind it; a rerun passed). The dialog
is the system's, not the app's: the reading taps "Wait", lets the screen settle and reads again.

  wait_button_center(root)  -> (x, y) of the dialog's "Wait" button, or None when no such dialog shows

AOSP's dialog (AppNotRespondingDialog) is a window of package "android" with the title
"<app> isn't responding" (android:id/alertTitle, or the message "<app> isn't responding") and the buttons
android:id/aerr_close ("Close app") and android:id/aerr_wait ("Wait"). Matching: a node whose text ends
"isn't responding" (either apostrophe) AND a button reading "Wait" (id aerr_wait or text), so an app that
merely shows the word "Wait" is not tapped. Only nodes of package "android" or "com.android.systemui"
(the system's own windows) count; a node without a package, or of the app's, never does.
"""
import re

BOUNDS = re.compile(r"\[(-?\d+),(-?\d+)\]\[(-?\d+),(-?\d+)\]")
RESPONDING = re.compile(r"isn[’']t responding\.?$", re.IGNORECASE)


SYSTEM_PACKAGES = {"android", "com.android.systemui"}


def wait_button_center(root):
    # Only the system's own nodes: an app that shows "... isn't responding" and a Wait button is not tapped.
    nodes = [n for n in root.iter("node") if n.get("package") in SYSTEM_PACKAGES]
    if not any(RESPONDING.search(n.get("text", "").strip()) for n in nodes):
        return None
    for n in nodes:
        if n.get("resource-id", "").endswith("aerr_wait") or (n.get("text", "").strip() == "Wait" and n.get("clickable") == "true"):
            m = BOUNDS.fullmatch(n.get("bounds", ""))
            if m:
                x1, y1, x2, y2 = (int(g) for g in m.groups())
                if x2 > x1 and y2 > y1:
                    return (x1 + x2) // 2, (y1 + y2) // 2
    return None


if __name__ == "__main__":
    # python3 -I anr_dialog.py <dump.xml>: prints "x y" of the dialog's "Wait" button, or nothing (exit 0 either way;
    # an unreadable dump prints nothing). For the shell scripts (anr-dump.sh).
    import sys
    import xml.etree.ElementTree as ET

    try:
        found = wait_button_center(ET.parse(sys.argv[1]).getroot())
    except (ET.ParseError, OSError, IndexError):
        found = None
    if found:
        print(*found)
