#!/usr/bin/env python3
"""The reference app's legacy-to-Compose comparison (MS4-32 slice 2, owner decision D3, 2026-12-12).

  compare_legs.py <android|ios> <legacy-evidence-dir> <ported-evidence-dir> <out-prefix>

The two legs of one workflow run: the central leg (the legacy app, published-only) and the local-maven
leg (the app ported onto the generated API, app-0.5). For the same states (P2 "Inventory", the list and the
item screen of P3, P4/P6 "Stockroom") it reads the strings each screen showed, in order, and compares:

  GATE   the same visible strings in the same order. A state that differs, or that either leg did not
         capture, fails the comparison (exit 1).
  RECORD a per-screen similarity score (difflib's ratio over the two string lists), written to the
         results; it never gates (the known differences, docs/MIGRATION_TOOL.md: line height 19 -> 24sp,
         the tab underline, ListItem 72dp, change how a screen looks, not what it says).

Where the strings come from, per platform (the evidence the existing legs already keep):
  android  the device's own view hierarchy, which drive.py saves for every observation:
           <label>-<NN>-<tag>.xml (uiautomator dump); the last dump of each state is read, every node's
           text in document order. (D3 asks for OCR; Android's hierarchy is the stricter reading of the
           same strings and needs no image, which is why it is used there. iOS has no hierarchy dump.)
  ios      ci/ocr.swift's reading of the simulator screenshot, one line per recognised string, top to
           bottom: <label>.ocr.txt.

Both readings are normalised the same way: whitespace collapsed, empty strings dropped, and (Android) a
merged node's text split at ", " (Compose merges a clickable row's children into one node; whether a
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
# iOS: the OCR file's name (ios.sh's label).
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
    strings = []
    for node in root.iter("node"):
        t = node.get("text", "")
        if t:
            strings.extend(t.split(", "))
    return normalise(strings)


def ios_strings(directory, name):
    path = os.path.join(directory, name + ".ocr.txt")
    if not os.path.isfile(path):
        return None
    return normalise(open(path, encoding="utf-8").read().splitlines())


def compare(platform, legacy_dir, ported_dir):
    results = []
    states = ANDROID_STATES if platform == "android" else IOS_STATES
    for state in states:
        sid, title = state[0], state[1]
        read = (lambda d: android_strings(d, state[2], state[3])) if platform == "android" else (lambda d: ios_strings(d, state[2]))
        legacy, ported = read(legacy_dir), read(ported_dir)
        r = {"state": sid, "title": title, "legacy": legacy, "ported": ported}
        if legacy is None or ported is None:
            r["result"] = "MISSING"
            r["why"] = "no evidence for this state in the " + " and ".join(
                n for n, v in (("legacy", legacy), ("ported", ported)) if v is None) + " leg"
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
             "| state | strings | result | similarity |", "|---|---|---|---|"]
    for r in results:
        n = f"{len(r['legacy'])} / {len(r['ported'])}" if r["legacy"] is not None and r["ported"] is not None else "-"
        sim = "-" if r["similarity"] is None else f"{r['similarity']:.3f}"
        lines.append(f"| {r['title']} | {n} | {r['result']} | {sim} |")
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
