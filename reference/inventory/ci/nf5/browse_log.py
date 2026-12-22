"""NF5 B2 S10: reads the log of the iOS tap driver's BrowseItems test (m0/ios-tap/AddOne.swift) and says whether the prepared
item screen behaved: usage `python3 -I browse_log.py <tap log>`; prints one line per step and exits 0 only if all of K0..K6 are
there, in order, with the counts the scenario must give. Device-free: browse_log_test.py feeds it logs.

The lines it reads (the test prints them; a failed XCTAssert stops the test before the later ones):
  BrowseItems: K0 Prepared item screen: parked 0, disposed 0, leaked 0
  BrowseItems: K1 opened Espresso beans, dark roast 1kg: On hand: 12, BEAN-001 · Aisle 1, No adjustments yet
  BrowseItems: K2 Add 1: On hand: 13
  BrowseItems: K3 back: Prepared item screen: parked 1, disposed 0, leaked 0
  BrowseItems: K4 opened Oat milk 1L: On hand: 24, MILK-010 · Cold room, No adjustments yet; nothing of Espresso beans
  BrowseItems: K5 back: Prepared item screen: parked 2, disposed 0, leaked 0
  BrowseItems: K6 back right after the tap: the list, none of the item's data; the row again: On hand: 13, BEAN-001 · Aisle 1
"""

import re
import sys

COUNTS = re.compile(r"Prepared item screen: parked (\d+), disposed (\d+), leaked (\d+)")
STEPS = ["K0", "K1", "K2", "K3", "K4", "K5", "K6"]
# What each step's line must contain (K0, K3 and K5 are read for their counts below).
MUST = {
    "K1": ["On hand: 12", "BEAN-001 · Aisle 1", "No adjustments yet"],
    "K2": ["On hand: 13"],
    "K4": ["On hand: 24", "MILK-010 · Cold room", "No adjustments yet", "nothing of Espresso beans"],
    # NF5 B4f: a back right after a tap on a marked row, then the row again (AddOne.swift's K6).
    "K6": ["the list", "none of the item's data", "On hand: 13", "BEAN-001 · Aisle 1"],
}
# parked after K0, K3, K5; nothing is ever disposed or leaked.
PARKED = {"K0": 0, "K3": 1, "K5": 2}


def check(text: str) -> list[str]:
    """The problems with a tap log (empty: all steps are there and right)."""
    seen: dict[str, str] = {}
    order: list[str] = []
    for raw in text.splitlines():
        m = re.search(r"BrowseItems: (K\d) (.*)$", raw.rstrip("\r"))
        if m and m.group(1) not in seen:
            seen[m.group(1)] = m.group(2)
            order.append(m.group(1))
    problems = []
    for step in STEPS:
        if step not in seen:
            problems.append(f"{step}: no line (the test stopped before it, or the screen was not as expected)")
    if problems:
        return problems
    if order != STEPS:
        problems.append(f"the steps are out of order: {order}")
    for step, wanted in MUST.items():
        for s in wanted:
            if s not in seen[step]:
                problems.append(f"{step}: '{s}' is not in: {seen[step]}")
    for step, parked in PARKED.items():
        c = COUNTS.search(seen[step])
        if not c:
            problems.append(f"{step}: no counts line in: {seen[step]}")
            continue
        p, d, leaked = (int(g) for g in c.groups())
        if (p, d, leaked) != (parked, 0, 0):
            problems.append(f"{step}: parked {p}, disposed {d}, leaked {leaked}; expected parked {parked}, disposed 0, leaked 0")
    return problems


def main(argv: list[str]) -> int:
    if len(argv) != 2:
        print("usage: browse_log.py <tap log>", file=sys.stderr)
        return 2
    with open(argv[1], encoding="utf-8", errors="replace") as f:
        text = f.read()
    problems = check(text)
    for p in problems:
        print(f"  FAIL  {p}")
    if not problems:
        print("K0-K5: the list prepared the item screen; each visit showed its own data; each back parked it (parked 2, disposed 0, leaked 0)")
    return 1 if problems else 0


if __name__ == "__main__":
    sys.exit(main(sys.argv))
