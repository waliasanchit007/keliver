"""The Android "isn't responding" (ANR) dialog in a uiautomator dump, for drive.py.

On a slow CI emulator the system can put "System UI isn't responding" (Close app / Wait) over the app
(run 48940330709: every title read of the local-maven leg failed behind it; a rerun passed). The dialog
is the system's, not the app's: the reading taps "Wait", lets the screen settle and reads again.

  wait_button_center(root)  -> (x, y) of the dialog's "Wait" button, or None when no such dialog shows
  system_ui_close_center(root) -> (x, y) of its "Close app" button, only when it names System UI, else None

When waiting did not help (2026-12-25, the local-maven leg of PR #624: 60 checks failed behind it), "Close app" on
SYSTEM UI's dialog makes Android start System UI again, and the app under test stays as it is. On the app's own
dialog it would end the app and hide a real failure: that dialog is only waited for.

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
SYSTEM_UI = re.compile(r"System UI isn[’']t responding\.?$", re.IGNORECASE)
# drive.py's exit status and anr_dump's: System UI still hung after "Close app". The screen says nothing
# about the app then, and the run stops (emulator-health.sh). Above drive.py's count of failed checks (100).
SYSTEM_UI_HUNG = 120


SYSTEM_PACKAGES = {"android", "com.android.systemui"}


def wait_button_center(root):
    # Only the system's own nodes: an app that shows "... isn't responding" and a Wait button is not tapped.
    nodes = [n for n in root.iter("node") if n.get("package") in SYSTEM_PACKAGES]
    if not any(RESPONDING.search(n.get("text", "").strip()) for n in nodes):
        return None
    return button_center(nodes, "aerr_wait", "Wait")


def button_center(nodes, button_id, text):
    for n in nodes:
        if n.get("resource-id", "").endswith(button_id) or (n.get("text", "").strip() == text and n.get("clickable") == "true"):
            m = BOUNDS.fullmatch(n.get("bounds", ""))
            if m:
                x1, y1, x2, y2 = (int(g) for g in m.groups())
                if x2 > x1 and y2 > y1:
                    return (x1 + x2) // 2, (y1 + y2) // 2
    return None


def system_ui_close_center(root):
    """The centre of "Close app", only when the dialog names System UI; None for any other app's dialog."""
    nodes = [n for n in root.iter("node") if n.get("package") in SYSTEM_PACKAGES]
    said = [t for t in (n.get("text", "").strip() for n in nodes) if RESPONDING.search(t)]
    if not said or not all(SYSTEM_UI.match(t) for t in said):
        return None
    return button_center(nodes, "aerr_close", "Close app")


if __name__ == "__main__":
    # python3 -I anr_dialog.py [--close-system-ui] <dump.xml>: prints "x y" of the dialog's "Wait" button, or with the
    # option of its "Close app" when it names System UI, or nothing (exit 0 either way; an unreadable dump prints
    # nothing). For the shell scripts (anr-dump.sh).
    import sys
    import xml.etree.ElementTree as ET

    find = system_ui_close_center if "--close-system-ui" in sys.argv[1:-1] else wait_button_center
    try:
        found = find(ET.parse(sys.argv[-1]).getroot())
    except (ET.ParseError, OSError):
        found = None
    if found:
        print(*found)
