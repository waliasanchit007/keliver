"""Device-free test of cached_start_log.py: `python3 -I reference/inventory/ci/nf5/cached_start_log_test.py` (reference-app.yml's harness
step runs it). A good log of each start passes; each way a log can be wrong fails with the row named."""

import os
import sys

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import cached_start_log  # noqa: E402

FIRST = """12-23 10:00:00.100 I KeliverHost: start policy: network-first (default); this start: network-first, nothing is cached
12-23 10:00:00.300 D KeliverHost: cachedFrame: miss:NoRelease
12-23 10:00:01.500 D KeliverHost: codeLoadSuccess modules=3 sequence=4 source=network
12-23 10:00:02.000 D KeliverHost: cachedFrame: written:18234
"""

SECOND = """12-23 10:01:00.100 I KeliverHost: start policy: network-first (default); this start: network-first, the lookup first
12-23 10:01:00.400 D KeliverHost: cachedFrame: hit
12-23 10:01:00.450 D KeliverHost: cachedFrame: shown
12-23 10:01:01.500 D KeliverHost: codeLoadSuccess modules=3 sequence=4 source=cache
12-23 10:01:02.000 D KeliverHost: cachedFrame: handOff:Ready
12-23 10:01:02.100 D KeliverHost: cachedFrame: written:18234
"""

REFUSED = """12-23 10:02:00.100 I KeliverHost: start policy: network-first (default); this start: network-first, nothing is cached
12-23 10:02:00.300 D KeliverHost: cachedFrame: miss:NoRelease
12-23 10:02:01.500 D KeliverHost: codeLoadSuccess modules=3 sequence=5 source=network
12-23 10:02:02.000 D KeliverHost: cachedFrame: skipped:notReplayable:widget:100000001 (StyledText, not @Replayable)
"""

failures = []


def case(name, which, text, expect_ok, needle=""):
    problems = cached_start_log.check(text, which)
    if expect_ok != (not problems) or (needle and not any(needle in p for p in problems)):
        failures.append(f"{name}: {problems}")


case("a good first start", "first", FIRST, True)
case("a good second start", "second", SECOND, True)
case("no cachedFrame line (the switch is off)", "second", "12-23 KeliverHost: codeLoadSuccess\n", False, "no `cachedFrame:` line")
case("first start that already had a frame", "first", FIRST.replace("miss:NoRelease", "hit"), False, "no `miss:`")
case("first start that wrote nothing", "first", FIRST.replace("written:18234", "skipped:input"), False, "skipped")
case("first start that wrote zero bytes", "first", FIRST.replace("written:18234", "written:0"), False, "no `written:")
case("second start with no hit", "second", SECOND.replace("cachedFrame: hit", "cachedFrame: miss:Absent"), False, "no `hit`")
LATE_SHOWN = SECOND.replace("12-23 10:01:00.450 D KeliverHost: cachedFrame: shown\n", "").replace(
    "12-23 10:01:02.000 D KeliverHost: cachedFrame: handOff:Ready",
    "12-23 10:01:01.900 D KeliverHost: cachedFrame: shown\n12-23 10:01:02.000 D KeliverHost: cachedFrame: handOff:Ready",
)
case("second start whose frame was drawn after the code", "second", LATE_SHOWN, False, "came after")
case("second start whose frame was read but never drawn", "second", SECOND.replace("cachedFrame: shown\n", ""), False, "no `shown`")
case("second start whose frame left at a limit", "second", SECOND.replace("handOff:Ready", "handOff:FrameTimeout"), False, "left as handOff:FrameTimeout")
case("second start whose frame never left", "second", SECOND.replace("cachedFrame: handOff:Ready\n", ""), False, "never left")
EARLY_READY = SECOND.replace("12-23 10:01:02.000 D KeliverHost: cachedFrame: handOff:Ready\n", "").replace(
    "12-23 10:01:01.500 D KeliverHost: codeLoadSuccess",
    "12-23 10:01:01.000 D KeliverHost: cachedFrame: handOff:Ready\n12-23 10:01:01.500 D KeliverHost: codeLoadSuccess",
)
case("second start whose frame left before the code", "second", EARLY_READY, False, "before `codeLoadSuccess`")
case("a step failed", "second", SECOND + "12-23 D KeliverHost: cachedFrame: failed:read\n", False, "a step failed")
case("the frame left the loading screen early", "second", SECOND + "12-23 D KeliverHost: cachedFrame: loadingHandOff:FrameTimeout\n", False, "early")
case("no code load in the second log", "second", "12-23 D KeliverHost: cachedFrame: hit\n12-23 D KeliverHost: cachedFrame: shown\n12-23 D KeliverHost: cachedFrame: handOff:Ready\n", False, "no `codeLoadSuccess`")
case("unknown start", "third", SECOND, False, "unknown start")
case("a start that cannot be saved and says so", "refused", REFUSED, True)
case("refused: the skip line names no widget in words", "refused", REFUSED.replace(" (StyledText, not @Replayable)", ""), False, "does not name the app's component")
case("refused: another widget's name", "refused", REFUSED.replace("StyledText", "Text"), False, "does not name the app's component")
case("refused: the lookup came after the skip", "refused", REFUSED.replace("12-23 10:02:00.300 D KeliverHost: cachedFrame: miss:NoRelease\n", "") + "12-23 10:02:03.000 D KeliverHost: cachedFrame: miss:NoRelease\n", False, "came after `skipped:`")
case("second start whose hit came after the code", "second", SECOND.replace("12-23 10:01:00.400 D KeliverHost: cachedFrame: hit\n", "").replace(
    "12-23 10:01:02.000 D KeliverHost: cachedFrame: handOff:Ready", "12-23 10:01:01.900 D KeliverHost: cachedFrame: hit\n12-23 10:01:02.000 D KeliverHost: cachedFrame: handOff:Ready"), False, "`hit`")
case("refused: the screen was saved after all", "refused", FIRST, False, "no `skipped:notReplayable")
case("refused: written as well", "refused", REFUSED + "12-23 D KeliverHost: cachedFrame: written:100\n", False, "`written:`")
case("refused: a frame was already stored", "refused", REFUSED.replace("miss:NoRelease", "hit"), False, "no `miss:`")

if failures:
    print("cached_start_log_test: FAILED\n" + "\n".join(failures))
    sys.exit(1)
print("cached_start_log_test: 20 cases pass")
