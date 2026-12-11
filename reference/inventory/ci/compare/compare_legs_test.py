#!/usr/bin/env python3
"""compare_legs.py's own cases (no device, no network): python3 -I ci/compare/compare_legs_test.py"""
import os
import sys
import tempfile
import unittest

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import compare_legs as c  # noqa: E402


def dump(directory, name, texts, merged=None):
    """A uiautomator dump whose nodes carry <texts> (in order); merged: one node holding them joined."""
    nodes = "".join(f'<node text="{t}" class="android.widget.TextView" />' for t in ([", ".join(texts)] if merged else texts))
    with open(os.path.join(directory, name), "w", encoding="utf-8") as f:
        f.write(f'<?xml version="1.0"?>\n<hierarchy rotation="0"><node text="" class="x">{nodes}</node></hierarchy>')


def android_leg(directory, items, merged=False, state_tags=None):
    os.makedirs(directory, exist_ok=True)
    for label, tag, texts in items:
        dump(directory, f"{label}-01-{tag}.xml", ["stale"] + texts)  # an earlier dump of the same state: never read
        dump(directory, f"{label}-02-{tag}.xml", texts, merged=merged)


SCREENS = [("P2", "title", ["Inventory", "8 items · 2 low on stock"]),
           ("P3", "prod-list", ["Inventory", "Espresso beans"]),
           ("P3", "prod-item", ["Espresso beans", "On hand: 12"]),
           ("P4", "title", ["Stockroom", "8 items"]),
           ("P6", "title", ["Stockroom", "8 items"])]


class CompareTest(unittest.TestCase):
    def setUp(self):
        self.t = tempfile.TemporaryDirectory()
        self.addCleanup(self.t.cleanup)
        self.legacy = os.path.join(self.t.name, "legacy")
        self.ported = os.path.join(self.t.name, "ported")

    def run_android(self):
        return c.compare("android", self.legacy, self.ported)

    def test_the_same_strings_in_the_same_order_are_equal_even_when_one_leg_merged_its_nodes(self):
        android_leg(self.legacy, SCREENS)
        android_leg(self.ported, SCREENS, merged=True)
        results = self.run_android()
        self.assertEqual(["EQUAL"] * 5, [r["result"] for r in results])
        self.assertTrue(all(r["similarity"] == 1.0 for r in results))

    def test_the_last_dump_of_a_state_is_the_one_read(self):
        android_leg(self.legacy, SCREENS)
        android_leg(self.ported, SCREENS)
        dump(self.ported, "P2-03-title.xml", ["Inventory", "something else"])
        r = {x["state"]: x for x in self.run_android()}
        self.assertEqual("DIFFERENT", r["P2"]["result"])
        self.assertEqual("EQUAL", r["P4"]["result"])

    def test_a_different_order_differs_and_is_scored_but_the_score_does_not_decide(self):
        android_leg(self.legacy, SCREENS)
        swapped = [(l, t, list(reversed(x)) if (l, t) == ("P3", "prod-item") else x) for l, t, x in SCREENS]
        android_leg(self.ported, swapped)
        r = {x["state"]: x for x in self.run_android()}
        self.assertEqual("DIFFERENT", r["P3-item"]["result"])
        self.assertLess(r["P3-item"]["similarity"], 1.0)
        self.assertIn("On hand: 12", r["P3-item"]["why"])

    def test_a_state_a_leg_did_not_capture_is_missing_and_fails(self):
        android_leg(self.legacy, SCREENS)
        android_leg(self.ported, [s for s in SCREENS if s[0] != "P6"])
        r = {x["state"]: x for x in self.run_android()}
        self.assertEqual("MISSING", r["P6"]["result"])
        self.assertIn("ported", r["P6"]["why"])
        out = os.path.join(self.t.name, "out")
        self.assertEqual(1, c.main(["x", "android", self.legacy, self.ported, out]))

    def test_ios_reads_the_ocr_files(self):
        for d, extra in ((self.legacy, []), (self.ported, [])):
            os.makedirs(d)
            for name, lines in (("P2-v1", ["Inventory", " 8 items "]), ("P3", ["Espresso beans", "On hand: 15"]),
                                ("P4-v2", ["Stockroom"]), ("P6-recover", ["Stockroom"])):
                with open(os.path.join(d, name + ".ocr.txt"), "w", encoding="utf-8") as f:
                    f.write("\n".join(lines + extra) + "\n")
        out = os.path.join(self.t.name, "out")
        self.assertEqual(0, c.main(["x", "ios", self.legacy, self.ported, out]))
        with open(os.path.join(self.ported, "P4-v2.ocr.txt"), "w", encoding="utf-8") as f:
            f.write("Stockroom\nExtra line\n")
        self.assertEqual(1, c.main(["x", "ios", self.legacy, self.ported, out]))
        self.assertTrue(os.path.isfile(out + ".md") and os.path.isfile(out + ".json"))


if __name__ == "__main__":
    unittest.main()
