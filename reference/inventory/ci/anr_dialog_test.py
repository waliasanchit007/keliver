#!/usr/bin/env python3
"""anr_dialog.py and drive.py's retry around it (no device): python3 -I ci/anr_dialog_test.py

fixtures/anr-system-ui.xml is a uiautomator dump of AOSP's "System UI isn't responding" dialog (its
resource ids aerr_close / aerr_wait), written by hand from the dialog's layout: the run's own dump
(48940330709) was not available when this was written."""
import contextlib
import io
import os
import sys
import tempfile
import unittest
import xml.etree.ElementTree as ET

HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, HERE)
import anr_dialog  # noqa: E402

FIXTURE = os.path.join(HERE, "fixtures", "anr-system-ui.xml")


def parse(text):
    return ET.fromstring(text[text.index("<?xml"):].split("?>", 1)[1])


APP = ('<?xml version="1.0"?>\n<hierarchy><node text="Inventory" bounds="[0,100][500,160]" clickable="false" />'
       '<node text="Wait" resource-id="" bounds="[0,200][500,260]" clickable="true" /></hierarchy>')


class AnrDialogTest(unittest.TestCase):
    def test_the_dialog_in_the_fixture_yields_the_centre_of_its_wait_button(self):
        self.assertEqual((540, 1290), anr_dialog.wait_button_center(parse(open(FIXTURE, encoding="utf-8").read())))

    def test_an_app_with_a_wait_button_of_its_own_is_not_tapped(self):
        self.assertIsNone(anr_dialog.wait_button_center(parse(APP)))

    def test_the_typographic_apostrophe_matches_too(self):
        text = open(FIXTURE, encoding="utf-8").read().replace("isn't", "isn’t")
        self.assertEqual((540, 1290), anr_dialog.wait_button_center(parse(text)))

    def test_the_system_ui_package_counts_and_an_apps_own_package_does_not(self):
        text = open(FIXTURE, encoding="utf-8").read()
        self.assertEqual((540, 1290), anr_dialog.wait_button_center(parse(text.replace('package="android"', 'package="com.android.systemui"'))))
        self.assertIsNone(anr_dialog.wait_button_center(parse(text.replace('package="android"', 'package="com.example.inventory"'))))
        self.assertIsNone(anr_dialog.wait_button_center(parse(text.replace(' package="android"', ""))))

    def test_close_app_is_offered_for_system_ui_only(self):
        text = open(FIXTURE, encoding="utf-8").read()
        self.assertEqual((540, 1160), anr_dialog.system_ui_close_center(parse(text)))
        self.assertEqual((540, 1160), anr_dialog.system_ui_close_center(parse(text.replace("isn't", "isn’t"))))
        for app in ("Inventory", "Pixel Launcher", "My System UI"):
            other = parse(text.replace("System UI isn't", f"{app} isn't"))
            self.assertIsNone(anr_dialog.system_ui_close_center(other), app)
            self.assertIsNotNone(anr_dialog.wait_button_center(other), app)
        self.assertIsNone(anr_dialog.system_ui_close_center(parse(text.replace('package="android"', 'package="com.example.inventory"'))))
        self.assertIsNone(anr_dialog.system_ui_close_center(parse(APP)))

    def test_a_dialog_with_no_wait_button_yields_none(self):
        text = open(FIXTURE, encoding="utf-8").read().replace("aerr_wait", "other").replace('text="Wait"', 'text="Cancel"')
        self.assertIsNone(anr_dialog.wait_button_center(parse(text)))


class DriveRetryTest(unittest.TestCase):
    """drive.py's dump(): load its source up to the scenario dispatch, with the device calls replaced."""

    def load(self, dumps):
        ev = tempfile.TemporaryDirectory()
        self.addCleanup(ev.cleanup)
        src = open(os.path.join(HERE, "drive.py"), encoding="utf-8").read()
        src = src[:src.index("\n{\"dev\": scenario_dev")]
        old_argv = sys.argv
        sys.argv = ["drive.py", "serial", ev.name, "title"]
        self.addCleanup(setattr, sys, "argv", old_argv)
        ns = {"__file__": os.path.join(HERE, "drive.py"), "__name__": "drive"}
        exec(compile(src, "drive.py", "exec"), ns)
        taps, queue = [], list(dumps)

        def dump_once(tag):
            ns["seq"][0] += 1
            text = queue.pop(0)
            with open(os.path.join(ev.name, f"title-{ns['seq'][0]:02d}-{tag}.xml"), "w", encoding="utf-8") as f:
                f.write(text)
            return parse(text)

        ns["dump_once"] = dump_once
        ns["adb"] = lambda *a, check=True: taps.append(a) or ""
        ns["time"] = type("T", (), {"sleep": staticmethod(lambda s: None), "time": staticmethod(lambda: 0)})
        return ns, taps, ev.name, queue

    def test_the_dialog_is_waited_out_once_and_the_state_is_read_again(self):
        dialog = open(FIXTURE, encoding="utf-8").read()
        ns, taps, ev, queue = self.load([dialog, APP])
        root = ns["dump"]("title")
        self.assertEqual("Inventory", ns["texts"](root)[0])
        self.assertEqual([("shell", "input", "tap", "540", "1290")], taps)
        self.assertEqual(["title-01-title-anr1.xml", "title-02-title.xml"], sorted(os.listdir(ev)))

    WAIT = ("shell", "input", "tap", "540", "1290")
    CLOSE = ("shell", "input", "tap", "540", "1160")

    def test_a_hung_system_ui_is_closed_once_after_the_waits_and_the_state_is_read_again(self):
        dialog = open(FIXTURE, encoding="utf-8").read()
        ns, taps, ev, queue = self.load([dialog] * 3 + [APP])
        with contextlib.redirect_stdout(io.StringIO()):
            root = ns["dump"]("title")
        self.assertEqual("Inventory", ns["texts"](root)[0])
        self.assertEqual([self.WAIT, self.WAIT, self.CLOSE], taps)
        self.assertEqual(["title-01-title-anr1.xml", "title-02-title-anr2.xml", "title-03-title-anr-close.xml", "title-04-title.xml"],
                         sorted(os.listdir(ev)))

    def test_a_system_ui_that_hangs_after_that_ends_the_reading_with_120(self):
        dialog = open(FIXTURE, encoding="utf-8").read()
        ns, taps, ev, queue = self.load([dialog] * 5)
        with contextlib.redirect_stdout(io.StringIO()), self.assertRaises(SystemExit) as stop:
            ns["dump"]("title")
        self.assertEqual(120, stop.exception.code)
        self.assertEqual([self.WAIT, self.WAIT, self.CLOSE], taps)
        self.assertEqual(1, len(queue))

    def test_our_own_apps_dialog_is_never_closed_and_is_given_up_on_after_two_waits(self):
        dialog = open(FIXTURE, encoding="utf-8").read().replace("System UI isn't", "Inventory isn't")
        ns, taps, ev, queue = self.load([dialog] * 4)
        out = io.StringIO()
        with contextlib.redirect_stdout(out):
            root = ns["dump"]("title")
        self.assertIn("giving up", out.getvalue())
        self.assertEqual([self.WAIT, self.WAIT], taps)
        self.assertEqual(1, len(queue))  # the third dump was never taken
        self.assertIsNotNone(anr_dialog.wait_button_center(root))

    def test_no_dialog_no_tap(self):
        ns, taps, ev, queue = self.load([APP])
        out = io.StringIO()
        with contextlib.redirect_stdout(out):
            ns["dump"]("title")
        self.assertEqual([], taps)
        self.assertNotIn("giving up", out.getvalue())


if __name__ == "__main__":
    unittest.main()
