#!/usr/bin/env python3
"""compare_legs.py's own cases (no device, no network): python3 -I ci/compare/compare_legs_test.py"""
import os
import sys
import tempfile
import unittest

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import compare_legs as c  # noqa: E402


SCREEN = "[0,0][1080,2400]"
ON_SCREEN = "[0,100][500,160]"


def dump(directory, name, texts, merged=None, hidden=()):
    """A uiautomator dump whose nodes carry <texts> (in order), each on screen; merged: one node holding them
    joined. hidden: extra nodes (text, bounds) a reader that counts every node would take."""
    nodes = "".join(f'<node text="{t}" class="android.widget.TextView" bounds="{ON_SCREEN}" />'
                    for t in ([", ".join(texts)] if merged else texts))
    nodes += "".join(f'<node text="{t}" class="android.widget.TextView" bounds="{b}" />' for t, b in hidden)
    with open(os.path.join(directory, name), "w", encoding="utf-8") as f:
        f.write(f'<?xml version="1.0"?>\n<hierarchy rotation="0"><node text="" class="x" bounds="{SCREEN}">{nodes}</node></hierarchy>')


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


    def test_android_counts_only_nodes_with_a_visible_rectangle_inside_the_screen(self):
        android_leg(self.legacy, SCREENS)
        android_leg(self.ported, SCREENS)
        hidden = [("zero size", "[10,10][10,10]"), ("off screen", "[0,3000][500,3100]"), ("left of screen", "[-600,0][-100,50]"),
                  ("no bounds", "")]
        dump(self.ported, "P2-03-title.xml", ["Inventory", "8 items · 2 low on stock"], hidden=hidden)
        r = {x["state"]: x for x in self.run_android()}
        self.assertEqual("EQUAL", r["P2"]["result"])
        self.assertEqual(["Inventory", "8 items · 2 low on stock"], r["P2"]["ported"])

    def test_android_text_partly_on_screen_counts(self):
        os.makedirs(self.legacy)
        dump(self.legacy, "P2-01-title.xml", ["Inventory"], hidden=[("cut off", "[900,2300][1200,2500]")])
        self.assertEqual(["Inventory", "cut off"], c.android_strings(self.legacy, "P2", "title"))

    def test_an_empty_legacy_reading_fails_even_when_the_ported_one_is_empty_too(self):
        android_leg(self.legacy, [s for s in SCREENS if s[0] != "P6"] + [("P6", "title", [])])
        android_leg(self.ported, [s for s in SCREENS if s[0] != "P6"] + [("P6", "title", [])])
        r = {x["state"]: x for x in self.run_android()}
        self.assertEqual("EMPTY", r["P6"]["result"])
        self.assertIn("no strings read", r["P6"]["why"])
        out = os.path.join(self.t.name, "out")
        self.assertEqual(1, c.main(["x", "android", self.legacy, self.ported, out]))

    def box(self, d, name, rows):
        """An ocr.swift boxes file: rows of (minX, minY, maxX, maxY, text), Vision's coordinates (y up)."""
        os.makedirs(d, exist_ok=True)
        with open(os.path.join(d, name + ".ocr.boxes.tsv"), "w", encoding="utf-8") as f:
            f.write("\n".join("\t".join(str(v) for v in r) for r in rows) + "\n")

    def test_ios_drops_the_status_bar_and_orders_by_rows(self):
        status = [(0.1, 0.96, 0.2, 0.985, "9:41"), (0.8, 0.96, 0.9, 0.985, "100%")]
        legacy = status + [(0.05, 0.84, 0.5, 0.88, "Inventory"), (0.6, 0.85, 0.9, 0.89, "8 items"),
                           (0.05, 0.70, 0.4, 0.74, "Espresso beans")]
        # The ported layout: the trailing text sits a few dp higher, so raw height would put it first; the
        # clock differs (10:07).
        ported = [(0.1, 0.96, 0.2, 0.985, "10:07"), (0.8, 0.96, 0.9, 0.985, "100%"),
                  (0.6, 0.855, 0.9, 0.895, "8 items"), (0.05, 0.84, 0.5, 0.88, "Inventory"), (0.05, 0.69, 0.4, 0.73, "Espresso beans")]
        self.box(self.legacy, "P2-v1", legacy)
        self.box(self.ported, "P2-v1", ported)
        self.assertEqual(["Inventory", "8 items", "Espresso beans"], c.ios_strings(self.legacy, "P2-v1"))
        self.assertEqual(c.ios_strings(self.legacy, "P2-v1"), c.ios_strings(self.ported, "P2-v1"))

    def test_ios_stacked_lines_stay_in_order_and_rows_split_left_to_right(self):
        rows = [(0.05, 0.70, 0.4, 0.74, "second"), (0.05, 0.75, 0.4, 0.79, "first"),
                (0.6, 0.70, 0.9, 0.74, "second right"), (0.05, 0.60, 0.4, 0.64, "third")]
        self.box(self.legacy, "P3", rows)
        self.assertEqual(["first", "second", "second right", "third"], c.ios_strings(self.legacy, "P3"))

    def test_ios_without_boxes_falls_back_to_the_text_and_drops_a_clock_line(self):
        os.makedirs(self.legacy)
        with open(os.path.join(self.legacy, "P3.ocr.txt"), "w", encoding="utf-8") as f:
            f.write("9:41\nEspresso beans\n")
        self.assertEqual(["Espresso beans"], c.ios_strings(self.legacy, "P3"))


if __name__ == "__main__":
    unittest.main()
