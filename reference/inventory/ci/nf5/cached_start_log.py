"""NF5 A5's cached-start rows C1 and C2, read from a host's log (docs/SHOW_BEFORE_COMPUTE.md, "As built (A5, template wiring)").

    python3 -I cached_start_log.py first  <logcat-or-console-file>     # C1: the first start records a frame
    python3 -I cached_start_log.py second <logcat-or-console-file>     # C2: the second start draws it before the code runs
    python3 -I cached_start_log.py refused <logcat-or-console-file>    # C3: a start whose screen cannot be saved says so, in words

The template's host logs one line per cached-frame event in a debug build, `cachedFrame: <event>` (Android: tag KeliverHost; iOS: the
console line), with a fixed word per event and never content: `hit`, `shown`, `miss:<reason>`, `handOff:<reason>`, `written:<bytes>`,
`skipped:<reason>`, `failed:<step>`, `loadingHandOff:<reason>`. The code's own line is `codeLoadSuccess` (the host's EventListener).

 - C1 (first start, nothing cached): a `miss:` (no frame to draw: today's start), a `written:<bytes>` with bytes > 0 (the live content
   recorded the next start's frame at its `ready`), and no `failed:` and no `skipped:`.
 - C2 (second start, same release): a `hit` (the frame was read) and a `shown` (the template's own event when the frame's composition is COMMITTED, after the change is applied and before the draw, so a
   frame the start table forbade is never one) BEFORE the first `codeLoadSuccess` (committed while the guest's code was still loading;
   it proves the frame was composed and committed, not that it was drawn or what a person saw: no screenshot), a `handOff:Ready` AFTER it (the guest's own tree replaced it at the marker's `ready`), no
   `failed:`, no `loadingHandOff:` (the frame did not leave early), and a new `written:` is allowed.
Never wall time: the rows prove the ORDER of events, which a log keeps exactly.
"""

import re
import sys

EVENT = re.compile(r"cachedFrame: (\S+)")
CODE = re.compile(r"codeLoadSuccess")


def events(text):
    """Every event with the position of its line, and the line of the first `codeLoadSuccess` (None: it never came)."""
    found = []
    code_at = None
    for number, line in enumerate(text.splitlines()):
        if code_at is None and CODE.search(line):
            code_at = number
        match = EVENT.search(line)
        if match:
            found.append((number, match.group(1)))
    return found, code_at


def check(text, which):
    """The problems of [text] as the first or second start's log; none means the row is met."""
    found, code_at = events(text)
    words = [word for _, word in found]
    problems = []
    if not words:
        return ["no `cachedFrame:` line at all: the switch is off in this build, or this is not a debug build's log"]
    for word in words:
        if word.startswith("failed:"):
            problems.append(f"a step failed ({word}): that is today's start, not a cached one")
        if word.startswith("skipped:") and which != "refused":
            problems.append(f"the recorder skipped the frame ({word})")
    if which == "first":
        if not any(word.startswith("miss:") for word in words):
            problems.append("C1: no `miss:` line (a frame was already stored: the first start must begin with none)")
        written = [int(m.group(1)) for word in words if (m := re.fullmatch(r"written:(\d+)", word))]
        if not written or max(written) <= 0:
            problems.append("C1: no `written:<bytes>` line: the first start recorded no frame")
    elif which == "second":
        hit_at = next((n for n, word in found if word == "hit"), None)
        shown_at = next((n for n, word in found if word == "shown"), None)
        if hit_at is None:
            problems.append("C2: no `hit`: the stored frame was not read")
        if shown_at is None:
            problems.append("C2: no `shown`: the frame was read but never shown (the start table may have forbidden it)")
        if hit_at is not None and shown_at is not None and hit_at > shown_at:
            problems.append(f"C2: `hit` (line {hit_at}) came after `shown` (line {shown_at}): a frame is read before it is drawn")
        if hit_at is not None and code_at is not None and hit_at > code_at:
            problems.append(f"C2: `hit` (line {hit_at}) came after `codeLoadSuccess` (line {code_at}): the frame was not read while the code loaded")
        if code_at is None:
            problems.append("C2: no `codeLoadSuccess` in the log: the guest's code never loaded")
        elif shown_at is not None and shown_at > code_at:
            problems.append(f"C2: `shown` (line {shown_at}) came after `codeLoadSuccess` (line {code_at}): the frame was not shown while the code loaded")
        ready_at = next((n for n, word in found if word == "handOff:Ready"), None)
        if ready_at is None:
            others = [word for word in words if word.startswith("handOff:")]
            problems.append("C2: no `handOff:Ready`" + (f" (the frame left as {others[0]})" if others else " (the frame never left: no hand-off was started)"))
        elif code_at is not None and ready_at < code_at:
            problems.append(f"C2: `handOff:Ready` (line {ready_at}) came before `codeLoadSuccess` (line {code_at})")
        if any(word.startswith("loadingHandOff:") for word in words):
            problems.append("C2: the frame left the loading screen early (`loadingHandOff:`)")
    elif which == "refused":
        # C3: the start's screen can never be saved (the stock list: a search field and the app's own `StyledText`). The host says so
        # with the fixed word the recorder gave and, after a space, the widget in words (the first token is all `events` reads).
        skipped = [line for line in text.splitlines() if re.search(r"cachedFrame: skipped:notReplayable:widget:\d+", line)]
        if not skipped:
            problems.append("C3: no `skipped:notReplayable:widget:<tag>` line: the list was saved, or it was refused for another reason")
        elif not re.search(r"skipped:notReplayable:widget:\d+ \(StyledText[,)]", skipped[0]):
            problems.append("C3: the skip line does not name the app's component `StyledText` in words: " + skipped[0].strip()[-120:])
        miss_at = next((n for n, word in found if word.startswith("miss:")), None)
        skip_at = next((n for n, word in found if word.startswith("skipped:")), None)
        if miss_at is None:
            problems.append("C3: no `miss:` line (a frame was already stored: the host must start with none)")
        elif skip_at is not None and miss_at > skip_at:
            problems.append(f"C3: `miss:` (line {miss_at}) came after `skipped:` (line {skip_at}): the frame is looked up before the screen is judged")
        if any(word.startswith("written:") for word in words):
            problems.append("C3: a `written:` line: a screen that cannot be saved wrote a frame")
    else:
        problems.append(f"unknown start '{which}' (first, second or refused)")
    return problems


def main(argv):
    if len(argv) != 3:
        sys.stderr.write(__doc__)
        return 2
    which, path = argv[1:]
    problems = check(open(path, encoding="utf-8", errors="replace").read(), which)
    for problem in problems:
        print(problem)
    return 1 if problems else 0


if __name__ == "__main__":
    sys.exit(main(sys.argv))
