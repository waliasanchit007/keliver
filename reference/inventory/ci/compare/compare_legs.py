#!/usr/bin/env python3
"""The reference app's legacy-to-Compose comparison (MS4-32 slice 2, owner decision D3, 2026-12-12).

  compare_legs.py <android|ios> <legacy-evidence-dir> <ported-evidence-dir> <out-prefix>

The two legs of one workflow run: the central leg (the legacy app, published-only) and the local-maven
leg (the app ported onto the generated API, app-0.5). For the same states (P2 "Inventory", the list and the
item screen of P3, P4/P6 "Stockroom") it reads the strings each screen showed, in order, and compares:

  GATE   the same visible strings in the same order, each reading containing its screen's own strings
         (REQUIRED below). A state that differs (DIFFERENT), that either leg did not capture (MISSING,
         EMPTY), or whose reading lacks a required string (INCOMPLETE) fails the comparison (exit 1).
  RECORD a per-screen similarity score (difflib's ratio over the two string lists), written to the
         results; it never gates (the known differences, docs/MIGRATION_TOOL.md: line height 19 -> 24sp,
         the tab underline, ListItem 72dp, change how a screen looks, not what it says).

Where the strings come from, per platform (the evidence the existing legs already keep):
  android  the device's own view hierarchy, which drive.py saves for every observation:
           <label>-<NN>-<tag>.xml (uiautomator dump); the last dump of each state is read, the text of
           every node with a non-empty rectangle inside the screen, in document order. (D3 asks for OCR;
           both platforms read the platform's own accessibility data instead, which is deterministic.)
  ios      the app's ACCESSIBILITY TREE, as Android's hierarchy: ci/m0/ios-tap's DumpStrings (an XCUITest
           attached to the running host) writes <label>.ax.tsv beside the screenshot, one element per
           line (frame, type, label) for every element with a label, a non-empty frame, inside the
           screen (the status bar is SpringBoard's, not in the app's tree). Ordered by ROWS (elements
           whose vertical extents overlap are one row, left to right), so a few dp of layout shift cannot
           swap a headline and its trailing text; labels split like Android's merged nodes (see below).
           WHY NOT OCR: where the two layouts differ (the legacy host draws a ListItem as wide as its
           content, so its chevron sits next to the text; the port's fills the width) Vision read the
           chevron as text on one leg and not the other, and the same pixels read differently from one
           screenshot to the next. The OCR of the screenshots (<label>.ocr.boxes.tsv, status bar dropped,
           ordered by rows) is still compared, and its similarity recorded as a DIAGNOSTIC, never gating.

Both readings are normalised the same way: whitespace collapsed, empty strings dropped, and (Android) a
merged node's text split at ", " (iOS: and at line ends; Compose merges a clickable row's children into one node; whether a
leg merged or not, the strings and their order are what is compared).

Writes <out-prefix>.json and <out-prefix>.md, prints the table, and prints one "COMPARE <state> <result>"
line per state for annotate-failures.sh and the summary.
"""
import difflib
import glob
import json
import os
import re
import sys
import xml.etree.ElementTree as ET

# state id -> how each platform names its evidence. Android: (label, tag) of drive.py's dumps.
# iOS: the file-name stem of ios.sh's label (<stem>.ax.tsv, and the OCR's <stem>.ocr.*).
ANDROID_STATES = [
    ("P2", "P2 the signed v1: Inventory", "P2", "title"),
    ("P3-list", "P3 the list in production", "P3", "prod-list"),
    ("P3-item", "P3 the item screen (Espresso beans)", "P3", "prod-item"),
    ("P4", "P4 the second signed version: Stockroom", "P4", "title"),
    ("P6", "P6 recovered: Stockroom", "P6", "title"),
]
IOS_STATES = [
    ("P2", "P2 the signed v1: Inventory", "P2-v1"),
    ("P3-item", "P3 the item screen (Espresso beans, after Add 1 x3)", "P3"),
    ("P4", "P4 the second signed version: Stockroom", "P4-v2"),
    ("P6", "P6 recovered: Stockroom", "P6-recover"),
]


# The strings a reading must contain for its state, on BOTH legs (pieces, after the same normalise/split as
# the comparison). A reading without them proves nothing about the screen (the iOS hosts can label a
# ListItem row only by its trailing icon, "KeyboardArrowRight", so every row would "match" without its text):
# the state is INCOMPLETE. An Android title dump holds only the top of the screen, so it needs only the title.
ITEM = "Espresso beans"
REQUIRED = {
    ("android", "P2"): ["Inventory"],
    ("android", "P3-list"): [ITEM],
    ("android", "P3-item"): ["On hand: 12"],
    ("android", "P4"): ["Stockroom"],
    ("android", "P6"): ["Stockroom"],
    ("ios", "P2"): ["Inventory", ITEM],
    ("ios", "P3-item"): [ITEM, "On hand: 15"],
    ("ios", "P4"): ["Stockroom", ITEM],
    ("ios", "P6"): ["Stockroom", ITEM],
}


def normalise(strings):
    out = []
    for s in strings:
        s = re.sub(r"\s+", " ", s).strip()
        if s:
            out.append(s)
    return out


def android_strings(directory, label, tag):
    """The strings of the LAST dump of <label> / <tag> (highest sequence number), or None."""
    pattern = re.compile(re.escape(label) + r"-(\d+)-" + re.escape(tag) + r"\.xml$")
    found = []
    for path in glob.glob(os.path.join(directory, "*.xml")):
        m = pattern.search(os.path.basename(path))
        if m:
            found.append((int(m.group(1)), path))
    if not found:
        return None
    text = open(max(found)[1], encoding="utf-8").read()
    root = ET.fromstring(text[text.index("<?xml"):].split("?>", 1)[1])
    nodes = list(root.iter("node"))
    # The screen is the window's own rectangle (the hierarchy's first node); only a node whose rectangle
    # is non-empty and overlaps it counts, so text that is in the hierarchy but hidden (zero size, or
    # scrolled or clipped off the screen) cannot make two screens equal.
    screen = next((r for r in (_rect(n) for n in nodes) if r and _area(r) > 0), None)
    if screen is None:
        return []
    strings = []
    for node in nodes:
        t = node.get("text", "")
        r = _rect(node)
        if t and r and _area(_intersect(r, screen)) > 0:
            strings.extend(t.split(", "))
    return normalise(strings)


def _rect(node):
    m = re.fullmatch(r"\[(-?\d+),(-?\d+)\]\[(-?\d+),(-?\d+)\]", node.get("bounds", ""))
    return tuple(int(g) for g in m.groups()) if m else None


def _intersect(a, b):
    return (max(a[0], b[0]), max(a[1], b[1]), min(a[2], b[2]), min(a[3], b[3]))


def _area(r):
    return max(0, r[2] - r[0]) * max(0, r[3] - r[1])


# The simulator's status bar (the clock, the battery) is not the app's: Vision's y runs up from the
# bottom, so a line whose centre is in the top 7% of the screenshot (59 pt of an iPhone's 852) is dropped.
# ios.sh also overrides the status bar to a fixed one on both legs; this is the second line of defence.
STATUS_BAR_FRACTION = 0.07
CLOCK = re.compile(r"\d{1,2}:\d{2}")


def order_by_rows(boxes):
    """order_rows' texts (a box's fifth field)."""
    return [b[4] for b in order_rows(boxes)]


def order_rows(boxes):
    """Boxes (x0, top, x1, bottom, text; y down), ordered: lines whose vertical extents overlap (by more
    than half of the line's own height) form one row, rows top to bottom, each row left to right. So a few
    dp of layout shift cannot swap a headline and the text trailing it on the same row."""
    rows = []  # [top, bottom, [boxes]]
    for b in sorted(boxes, key=lambda b: (b[1], b[0])):
        if rows:
            row = rows[-1]
            overlap = min(b[3], row[1]) - max(b[1], row[0])
            if overlap > 0.5 * (b[3] - b[1]):
                row[0], row[1] = min(row[0], b[1]), max(row[1], b[3])
                row[2].append(b)
                continue
        rows.append([b[1], b[3], [b]])
    return [b for row in rows for b in sorted(row[2], key=lambda b: b[0])]


# Element types the accessibility dump (AddOne.swift's DumpStrings) names that are pictures, not text: an
# icon's description ("KeyboardArrowRight") is not a string the screen shows.
AX_PICTURES = {"image", "icon"}
# Only elements TYPED image or icon are dropped as strings (they still count as a container's children, so a
# row whose label only repeats its texts and its icon's description is dropped too). A row-level label that
# is an icon's description with NO such picture inside the row is still a string here; it must match on
# both legs, and REQUIRED makes a reading that holds only such labels INCOMPLETE.


def ios_strings(directory, name):
    """The strings the app's accessibility tree showed in a state (ios.sh's ax_dump -> <name>.ax.tsv, one
    element per line: minX, minY, maxX, maxY in points (y down), type, label), or None. The dump already
    holds only elements with a label, a non-empty frame, inside the screen; the status bar is not in the
    app's tree. Here: elements typed image or icon dropped as strings (they still count as a container's
    children, see AX_PICTURES); a label split into its lines and at ", " (the same split as
    Android's merged nodes, so a leg that merges a row's children into one node and a leg that keeps them
    apart read alike); a container whose strings are all given by the elements inside it dropped (a leg
    may report a merged parent AND its children); the rest ordered by rows like the OCR."""
    path = os.path.join(directory, name + ".ax.tsv")
    if not os.path.isfile(path):
        return None
    els = []  # (x0, y0, x1, y1, pieces, picture)
    for line in open(path, encoding="utf-8").read().splitlines():
        parts = line.split("\t", 5)
        if len(parts) != 6:
            continue
        try:
            x0, y0, x1, y1 = (float(p) for p in parts[:4])
        except ValueError:
            continue
        label = parts[5].replace("\\t", " ").replace("\\n", "\n")
        pieces = normalise(piece for part in label.split("\n") for piece in part.split(", "))
        if pieces:
            els.append((x0, y0, x1, y1, pieces, parts[4] in AX_PICTURES))
    kept = []
    for i, (x0, y0, x1, y1, pieces, picture) in enumerate(els):
        if picture:
            continue
        # A picture inside a container still counts as its child here: a row labelled only with its chevron's
        # description ("KeyboardArrowRight", the legacy iOS host's ListItem), or with its texts AND that
        # description (the 0.5 host's merged row), only repeats what is inside it, and is dropped (ios-host
        # run 49023786645: both shapes, over the same staticText children).
        inside = set()
        for j, e in enumerate(els):
            same = all(abs(a - b) <= 1 for a, b in zip(e[:4], (x0, y0, x1, y1)))
            if j != i and e[0] >= x0 - 1 and e[1] >= y0 - 1 and e[2] <= x1 + 1 and e[3] <= y1 + 1 and not (same and j < i):
                inside.update(e[4])
        if not set(pieces) <= inside:
            kept.append((x0, y0, x1, y1, pieces))
    return [s for b in order_rows(kept) for s in b[4]]


def ios_ocr_strings(directory, name):
    boxes_path = os.path.join(directory, name + ".ocr.boxes.tsv")
    if os.path.isfile(boxes_path):
        # ocr.swift's boxes: minX, minY, maxX, maxY (Vision: normalised, the origin bottom left), text.
        boxes = []
        for line in open(boxes_path, encoding="utf-8").read().splitlines():
            parts = line.split("\t", 4)
            if len(parts) != 5:
                continue
            x0, y0, x1, y1 = (float(p) for p in parts[:4])
            top, bottom = 1 - y1, 1 - y0
            if (top + bottom) / 2 < STATUS_BAR_FRACTION:
                continue
            boxes.append((x0, top, x1, bottom, parts[4]))
        return normalise(order_by_rows(boxes))
    path = os.path.join(directory, name + ".ocr.txt")
    if not os.path.isfile(path):
        return None
    return [s for s in normalise(open(path, encoding="utf-8").read().splitlines()) if not CLOCK.fullmatch(s)]


def compare(platform, legacy_dir, ported_dir):
    results = []
    states = ANDROID_STATES if platform == "android" else IOS_STATES
    for state in states:
        sid, title = state[0], state[1]
        read = (lambda d: android_strings(d, state[2], state[3])) if platform == "android" else (lambda d: ios_strings(d, state[2]))
        legacy, ported = read(legacy_dir), read(ported_dir)
        r = {"state": sid, "title": title, "legacy": legacy, "ported": ported}
        if platform == "ios":
            # The OCR of the same states: a diagnostic, recorded, never gating (see the module doc).
            o_l, o_p = ios_ocr_strings(legacy_dir, state[2]), ios_ocr_strings(ported_dir, state[2])
            r["ocr_similarity"] = None if o_l is None or o_p is None else round(difflib.SequenceMatcher(None, o_l, o_p).ratio(), 3)
        if legacy is None or ported is None:
            r["result"] = "MISSING"
            r["why"] = "no evidence for this state in the " + " and ".join(
                n for n, v in (("legacy", legacy), ("ported", ported)) if v is None) + " leg"
            r["similarity"] = None
        elif not legacy:
            # Two empty lists would compare as equal: a leg that read nothing proves nothing.
            r["result"] = "EMPTY"
            r["why"] = "no strings read in the legacy leg"
            r["similarity"] = None
        elif any(s not in reading for reading in (legacy, ported) for s in REQUIRED[(platform, sid)]):
            r["result"] = "INCOMPLETE"
            r["why"] = "; ".join(
                f"the {n} leg lacks " + ", ".join(f'"{s}"' for s in missing)
                for n, reading in (("legacy", legacy), ("ported", ported))
                for missing in [[s for s in REQUIRED[(platform, sid)] if s not in reading]] if missing)
            r["similarity"] = None
        else:
            r["similarity"] = round(difflib.SequenceMatcher(None, legacy, ported).ratio(), 3)
            if legacy == ported:
                r["result"] = "EQUAL"
            else:
                r["result"] = "DIFFERENT"
                diff = [d for d in difflib.unified_diff(legacy, ported, "legacy", "ported", lineterm="", n=0)
                        if not d.startswith(("---", "+++", "@@"))]
                r["why"] = "; ".join(diff[:12])
        results.append(r)
    return results


def render(platform, results):
    lines = [f"### Legacy-to-Compose comparison ({platform})", "",
             "Same visible strings in the same order is the gate; the similarity score is recorded and does not gate (owner decision D3, 2026-12-12).", "",
             "| state | strings | result | similarity |" + (" OCR similarity (diagnostic) |" if platform == "ios" else ""),
             "|---|---|---|---|" + ("---|" if platform == "ios" else "")]
    for r in results:
        n = f"{len(r['legacy'])} / {len(r['ported'])}" if r["legacy"] is not None and r["ported"] is not None else "-"
        sim = "-" if r["similarity"] is None else f"{r['similarity']:.3f}"
        ocr = ""
        if platform == "ios":
            ocr = " - |" if r.get("ocr_similarity") is None else f" {r['ocr_similarity']:.3f} |"
        lines.append(f"| {r['title']} | {n} | {r['result']} | {sim} |{ocr}")
    for r in results:
        if r["result"] != "EQUAL":
            lines += ["", f"**{r['state']}**: {r['result']}: {r.get('why', '')}"]
    return "\n".join(lines) + "\n"


def main(argv):
    if len(argv) != 5 or argv[1] not in ("android", "ios"):
        print(__doc__)
        return 2
    platform, legacy_dir, ported_dir, prefix = argv[1:5]
    for d in (legacy_dir, ported_dir):
        if not os.path.isdir(d):
            print(f"COMPARE {platform} FAIL: {d} is not a directory")
            return 1
    results = compare(platform, legacy_dir, ported_dir)
    with open(prefix + ".json", "w", encoding="utf-8") as f:
        json.dump({"platform": platform, "results": results}, f, indent=1, ensure_ascii=False)
    md = render(platform, results)
    with open(prefix + ".md", "w", encoding="utf-8") as f:
        f.write(md)
    print(md)
    for r in results:
        print(f"COMPARE {platform} {r['state']} {r['result']}" + ("" if r["similarity"] is None else f" similarity={r['similarity']:.3f}"))
    return 0 if all(r["result"] == "EQUAL" for r in results) else 1


if __name__ == "__main__":
    sys.exit(main(sys.argv))
