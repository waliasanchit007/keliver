"""Device-free test of browse_log.py: `python3 -I reference/inventory/ci/nf5/browse_log_test.py` (ios.sh's harness line and
reference-app.yml's harness step run it). Good log passes; each way a log can be wrong fails with the step named."""

import os
import sys
import tempfile

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import browse_log  # noqa: E402

GOOD = """Test Case '-[IosTapUITests.BrowseItems testBrowseItems]' started.
BrowseItems: K0 Prepared item screen: parked 0, disposed 0, leaked 0
BrowseItems: K1 opened Espresso beans, dark roast 1kg: On hand: 12, BEAN-001 · Aisle 1, No adjustments yet
BrowseItems: K2 Add 1: On hand: 13
BrowseItems: K3 back: Prepared item screen: parked 1, disposed 0, leaked 0
BrowseItems: K4 opened Oat milk 1L: On hand: 24, MILK-010 · Cold room, No adjustments yet; nothing of Espresso beans
BrowseItems: K5 back: Prepared item screen: parked 2, disposed 0, leaked 0
BrowseItems: K6 back right after the tap: the list, none of the item's data; the row again: On hand: 13, BEAN-001 · Aisle 1
Test Case '-[IosTapUITests.BrowseItems testBrowseItems]' passed (30.1 seconds).
"""

failures = []


def case(name, text, expect_ok, needle=""):
    problems = browse_log.check(text)
    if expect_ok != (not problems) or (needle and not any(needle in p for p in problems)):
        failures.append(f"{name}: {problems}")


case("a good log", GOOD, True)
case("CRLF line ends", GOOD.replace("\n", "\r\n"), True)
case("the test stopped after K2", "\n".join(GOOD.splitlines()[:4]), False, "K3: no line")
case("nothing parked after the first back", GOOD.replace("parked 1, disposed 0, leaked 0", "parked 0, disposed 0, leaked 0"), False, "K3")
case("a disposal", GOOD.replace("parked 2, disposed 0", "parked 2, disposed 1"), False, "K5")
case("a leak", GOOD.replace("parked 2, disposed 0, leaked 0", "parked 1, disposed 1, leaked 1"), False, "K5")
case("the first visit's history on the second item", GOOD.replace("MILK-010 · Cold room, No adjustments yet", "MILK-010 · Cold room, 1 adjustments"), False, "K4")
case("the wrong item opened", GOOD.replace("On hand: 24", "On hand: 12"), False, "K4")
_lines = GOOD.splitlines()
_lines[2], _lines[3] = _lines[3], _lines[2]  # K2 before K1
case("out of order", "\n".join(_lines), False, "out of order")
case("no lines", "Test Case started\n", False, "K0: no line")
case("the test stopped before K6", "\n".join(GOOD.splitlines()[:7]), False, "K6: no line")
case("K6 reads the item's data after the back", GOOD.replace("none of the item's data", "the item's data"), False, "K6")

with tempfile.NamedTemporaryFile("w", suffix=".log", delete=False) as f:
    f.write(GOOD)
rc_good = browse_log.main(["browse_log.py", f.name])
os.unlink(f.name)
if rc_good != 0:
    failures.append("main on a good log did not exit 0")

if failures:
    print("browse_log_test: FAILED")
    for x in failures:
        print("  " + x)
    sys.exit(1)
print("browse_log_test: 12 cases passed")
