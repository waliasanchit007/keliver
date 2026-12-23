#!/usr/bin/env python3
"""keliver-lock-levels-check: refuse a lock level that two pull requests share (KNOWN_BUGS U69).

Each group's lock (keliver-compose-generator/*.lock.json, and core-extras.lock.json) stamps every new entry,
member and wire field with `since`, the level the run that added it wrote. Two pull requests that both add
something to the same lock write the same next level; each passes its own checks, and a merge that keeps both
leaves two additions at one level. After the freeze a host built between the two merges can declare that level
without the second addition, and the gate admits a bundle that needs it.

CI (the `Compose-generated group is fresh` step of a pull request) runs this against the base branch's tip, which
the pull request's merge ref already contains: every `since` the head has and the base does not must be GREATER
than the base's level, so an addition that shares its level with what the base already holds is refused. A
`since` that changed on an existing entry is refused too (append-only already says so; this is the cheap net).

A head whose level is LOWER than the base's is passed only as a pre-freeze reset (the lock deleted and
regenerated, a release step): the head must be at level 1 with every `since` (and wire field) 1, which is what a
regeneration writes, and the base lock must not be frozen (`"frozen": true`); any other lower level is refused. The extras lock has no frozen flag: once the base holds its frozen copy
(src/test/resources/product-0.5.0/core-extras.lock.json) a lower level is refused as well.
(A local run on a branch that has not merged the base can look like a reset; merge the base first.)

    python3 scripts/keliver-lock-levels-check.py --base <git ref or sha> [--dir keliver-compose-generator]
"""
import argparse
import glob
import json
import os
import subprocess
import sys


def base_text(base, path):
    r = subprocess.run(["git", "show", f"{base}:{path}"], capture_output=True, text=True)
    return r.stdout if r.returncode == 0 else None


def walk(head, base, path, base_level, problems, in_wire=False):
    """Collect, for every level stamp in `head` that is new or changed against `base`, a problem."""
    for key, value in head.items():
        here = path + [key]
        before = base.get(key) if isinstance(base, dict) else None
        is_new = not isinstance(base, dict) or key not in base
        where = "/".join(str(p) for p in here)
        if isinstance(value, bool):
            continue
        if isinstance(value, int) and (key == "since" or in_wire):
            if is_new and value <= base_level:
                problems.append(f"{where} is new at level {value}, but the base is already at level {base_level}")
            elif not is_new and before != value:
                problems.append(f"{where} changed from level {before} to {value}")
        elif isinstance(value, dict):
            walk(value, before if isinstance(before, dict) else None, here, base_level, problems, key == "wire")


def collect_since(node, path, out, in_wire=False):
    """Every level stamp in a lock (`since`, and the ints of a `wire` map), as (where, level)."""
    for key, value in node.items():
        if isinstance(value, bool):
            continue
        here = path + [key]
        if isinstance(value, int) and (key == "since" or in_wire):
            out.append(("/".join(str(p) for p in here), value))
        elif isinstance(value, dict):
            collect_since(value, here, out, key == "wire")


def form_problems(head, base, base_level):
    """values.lock.json `forms` (design 45.3) against the base's: append-only, and a raised version is a new level.

    A form or a recorded version removed, a recorded version's level or golden hash changed or removed: refused.
    A version added to an EXISTING form must carry a level above the base's. A form that is new passes at the
    base's level (naming a form raises no level)."""
    problems = []
    head_forms = head.get("forms") or {}
    for name, was in (base.get("forms") or {}).items():
        now = head_forms.get(name)
        if not isinstance(now, dict):
            problems.append(f"forms/{name} was removed (a form is never dropped: its bundles are on devices)")
            continue
        if now.get("version", 0) < was.get("version", 0):
            problems.append(f"forms/{name}/version went from {was.get('version')} to {now.get('version')}")
        now_versions = now.get("versions") or {}
        for v, level in (was.get("versions") or {}).items():
            if v not in now_versions:
                problems.append(f"forms/{name}/versions/{v} was removed")
            elif now_versions[v] != level:
                problems.append(f"forms/{name}/versions/{v} changed from level {level} to {now_versions[v]}")
        for v, level in now_versions.items():
            if v not in (was.get("versions") or {}) and level <= base_level:
                problems.append(f"forms/{name}/versions/{v} is new at level {level}, but the base is already at level {base_level}")
        now_goldens = now.get("goldens") or {}
        for v, digest in (was.get("goldens") or {}).items():
            if v not in now_goldens:
                problems.append(f"forms/{name}/goldens/{v} was removed")
            elif now_goldens[v] != digest:
                problems.append(f"forms/{name}/goldens/{v} changed: a recorded version keeps its golden")
    return problems


FROZEN_COPY_DIR =os.path.join("src", "test", "resources", "product-0.5.0")


def check_file(base, path, copy_dir=None):
    """Returns (problems, note) for one lock file. `copy_dir` is where the freeze's copies live."""
    with open(path) as f:
        head = json.load(f)
    old = base_text(base, path)
    if old is None:
        return [], "new lock (not on the base): nothing to compare"
    old = json.loads(old)
    head_level, base_level = head.get("level"), old.get("level")
    if not isinstance(head_level, int) or not isinstance(base_level, int):
        return [f"{path}: no integer `level`"], None
    if head_level < base_level:
        if old.get("frozen") is True:
            return [f"{path}: level {head_level} < the base's {base_level}, but the base lock is frozen: a frozen lock is never reset"], None
        # The extras lock has no frozen flag, so its freeze is the copy: once the base holds the frozen copy, no reset.
        if copy_dir and base_text(base, os.path.join(copy_dir, os.path.basename(path))) is not None:
            return [f"{path}: level {head_level} < the base's {base_level}, but the base already holds the frozen copy {os.path.join(copy_dir, os.path.basename(path))}: a frozen lock is never reset"], None
        stale = []
        collect_since(head, [], stale)
        other = [(w, v) for w, v in stale if v != 1]
        if head_level != 1 or other:
            why = f"level {head_level}" if head_level != 1 else f"{other[0][0]} is at level {other[0][1]}"
            return [f"{path}: level {head_level} < the base's {base_level} is not a reset ({why}); a regeneration writes level 1 and every `since` 1"], None
        return [], f"level {head_level} < the base's {base_level}: a pre-freeze reset (level 1, every `since` 1), passed"
    problems = []
    walk(head, old, [], base_level, problems)
    problems += form_problems(head, old, base_level)
    return [f"{path}: {p}" for p in problems], None


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--base", required=True, help="the base branch's tip (a ref or sha with the base's locks)")
    ap.add_argument("--dir", default="keliver-compose-generator")
    args = ap.parse_args()
    files = sorted(glob.glob(os.path.join(args.dir, "*.lock.json")))
    if not files:
        print(f"keliver-lock-levels-check: no *.lock.json in {args.dir}", file=sys.stderr)
        return 2
    failed = False
    for path in files:
        problems, note = check_file(args.base, path, os.path.join(args.dir, FROZEN_COPY_DIR))
        if note:
            print(f"  {path}: {note}")
        for p in problems[:10]:
            print(f"  REFUSED {p}")
        if len(problems) > 10:
            print(f"  ... and {len(problems) - 10} more in {path}")
        if problems:
            failed = True
        elif not note:
            print(f"  {path}: ok")
    if failed:
        print(
            "keliver-lock-levels-check: a lock level is shared with what the base branch already holds (KNOWN_BUGS U69). "
            "Merge the base branch, regenerate (`./gradlew :keliver-compose-generator:generateComposeApi`) so the lock moves to the next level, and commit.",
            file=sys.stderr,
        )
        return 1
    return 0


if __name__ == "__main__":
    sys.exit(main())
