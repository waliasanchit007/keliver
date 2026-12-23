#!/usr/bin/env python3
"""Applies a line's edits to one of the templates' shared Kotlin files (NF5 A5, the 0.5 line's cached first frame).

    keliver-line-edits.py <edits-file> <input.kt> <output.kt>

The scaffolders ship `src/main/kotlin/*.kt` (Android) and the iOS host's files to every line byte for byte, and the 0.4 line's output is held
by scripts/fixtures/host-0.4.1/*.sha256. A change that only the 0.5 line has goes in `src/line-0.5/patches/<File>.kt.edits`, applied to the
template's file BEFORE the scaffolder substitutes its placeholders, and only when the app's line has such a file (the 0.4 line has none, so its
output does not change).

An edits file is a list of blocks:

    <<<<<<< FIND
    text that occurs exactly once in the file
    =======
    the text that replaces it
    >>>>>>> END

A block whose FIND text is not in the file exactly once is an ERROR (exit 1, named on stderr): a change to the shared file that moved an anchor
fails the scaffolders' self-tests, not a user's build. Text outside the blocks is ignored (comments).
"""
import re
import sys


def main(argv):
    if len(argv) != 4:
        sys.stderr.write(__doc__)
        return 2
    edits_path, src, dst = argv[1:]
    edits = open(edits_path, encoding="utf-8").read()
    text = open(src, encoding="utf-8").read()
    blocks = re.findall(r"(?ms)^<<<<<<< FIND\n(.*?)\n=======\n(.*?)\n>>>>>>> END$", edits)
    if not blocks:
        sys.stderr.write("%s: no edit blocks\n" % edits_path)
        return 1
    for number, (old, new) in enumerate(blocks, 1):
        count = text.count(old)
        if count != 1:
            sys.stderr.write(
                "%s: block %d: the text to replace occurs %d times in %s (it must be exactly once):\n%s\n"
                % (edits_path, number, count, src, old)
            )
            return 1
        text = text.replace(old, new, 1)
    open(dst, "w", encoding="utf-8").write(text)
    return 0


sys.exit(main(sys.argv))
