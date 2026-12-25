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

Everything the base's lock holds must still be there, under the same `tag` and parameter tags: two branches both take the next tag, a
conflict resolved by hand renumbers the entry already on the base (its `since` unchanged), and released hosts would replay the wrong
call. The one removal passed is an entry the head records in `moved` (another group's now), while the base lock is not frozen.

It compares the recorded defaults the same way (`defaults` of an entry, `value` of an extras member): a bundle leaves out what equals
its default, so another one is another meaning of the same bundle. The generator refuses that against the lock it starts from, but a merge
can take the wrong side of a lock, and after the freeze only the entries in the frozen copies are compared with anything else. A default
that is another text than the base's, or is gone, or that a member gained after it was on the wire is refused, unless the entry's
`changedDefaults` names the new text with a reason (the config's; not for extras). An entry the base has no record for gets one freely.

A head whose level is LOWER than the base's is passed only as a pre-freeze reset (the lock deleted and
regenerated, a release step): the head must be at level 1 with every `since` (and wire field) 1, which is what a
regeneration writes, and the base lock must not be frozen (`"frozen": true`); any other lower level is refused. The extras lock has no frozen flag: once the base holds its frozen copy
(src/test/resources/product-0.5.0/core-extras.lock.json) a lower level is refused as well.
(A local run on a branch that has not merged the base can look like a reset; merge the base first.)

It also compares the released wire strings (keliver-compose-core-composeui's `released-strings*.jsonl`): see
`released_problems`.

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


def default_problems(head, base, where, problems):
    """Collect a problem for each default the entry or extras member `base` records that `head` has not kept."""
    before = base.get("defaults")
    if isinstance(before, dict):
        now = head.get("defaults")
        if not isinstance(now, dict):
            problems.append(f"{where}/defaults was removed: bundles leave out what equals its default")
            return
        changed = head.get("changedDefaults") or {}
        for name, text in before.items():
            meant = changed.get(name) or {}
            if name not in now:
                problems.append(f"{where}/defaults/{name} (`{text}`) was removed: bundles leave it out when it has that value")
            elif now[name] != text and not (meant.get("text") == now[name] and meant.get("reason")):
                problems.append(f"{where}/defaults/{name} changed from `{text}` to `{now[name]}`, and `changedDefaults` gives no reason")
        # What the base's entry already carried: a widget's, modifier's or call's `wire`, a remote object's factory arguments (`types`).
        carried = {**(base.get("types") or {}), **(base.get("wire") or {})}
        for name, text in now.items():
            if name not in before and name in carried:
                problems.append(f"{where}/defaults/{name} (`{text}`) is new on a member the base already carries: released hosts have no default for it")
    # An extras member: `default` says that it has one, `value` is its text (a modifier's).
    if "since" in base and "default" in base and isinstance(base.get("value"), str) and head.get("value") != base["value"]:
        problems.append(f"{where}/value changed from `{base['value']}` to `{head.get('value')}`: an extra's default is final, add a new member")


def walk(head, base, path, base_level, problems, in_wire=False):
    """Collect, for every level stamp in `head` that is new or changed against `base`, a problem, and for every changed default."""
    if isinstance(base, dict):
        default_problems(head, base, "/".join(str(p) for p in path), problems)
    for key, value in head.items():
        if key in ("defaults", "changedDefaults") and isinstance(value, dict):
            continue  # default_problems' (their keys are parameter names, `value` and `since` among them)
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


# A product lock's sections, and the word its `moved` uses for an entry of each (Lock.kt).
MOVABLE = {"widgets": "widget", "modifiers": "modifier", "factories": "factory", "remotes": "remote object"}


def kept_problems(head, base, path, moved, problems):
    """Collect a problem for whatever `base` holds that `head` lost or renumbered (`walk` sees only what the head has)."""
    for key, was in base.items():
        if key in ("defaults", "changedDefaults") and isinstance(was, dict):
            continue  # default_problems'
        if not path and key == "forms":
            continue  # form_problems'
        here = path + [key]
        where = "/".join(here)
        if key not in head:
            if not (len(here) == 2 and f"{MOVABLE.get(here[0])} {key}" in moved):
                problems.append(f"{where} is on the base and not in the head: a lock only grows")
        elif isinstance(was, dict):
            kept_problems(head[key] if isinstance(head[key], dict) else {}, was, here, moved, problems)
        elif (key == "tag" or (path and path[-1] == "params")) and head[key] != was:
            problems.append(f"{where} changed from tag {was} to {head[key]}: released hosts would read it as another one")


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
    kept_problems(head, old, [], {} if old.get("frozen") is True else head.get("moved") or {}, problems)
    problems += form_problems(head, old, base_level)
    return [f"{path}: {p}" for p in problems], None


LIVE_STRINGS = "released-strings.jsonl"
RELEASED_DIR = "keliver-compose-core-composeui/src/jvmTest/resources/released"


def string_lines(text):
    return [line for line in text.split("\n") if line.strip()]


def string_name(line):
    try:
        return json.loads(line)["name"]
    except (ValueError, KeyError, TypeError):
        return line[:60]


def released_problems(base, directory):
    """The released wire strings: a line of a frozen copy (released-strings-<version>.jsonl) on the base is final.

    It must still be, unchanged, in the head's copy and in the live file. A copy the base does not have yet is the
    freeze's own: it must hold every line the live file has, so an empty or short copy is refused. Without a copy on
    either side there is nothing to compare."""
    def read(name):
        path = os.path.join(directory, name)
        if not os.path.exists(path):
            return []
        with open(path, encoding="utf-8") as f:
            return string_lines(f.read())

    def is_copy(name):
        return name.startswith("released-strings-") and name.endswith(".jsonl")

    listed = subprocess.run(["git", "ls-tree", "--name-only", base, "--", directory + "/"], capture_output=True, text=True)
    on_base = sorted(n for n in (os.path.basename(p) for p in listed.stdout.splitlines()) if is_copy(n))
    in_head = sorted(n for n in (os.listdir(directory) if os.path.isdir(directory) else []) if is_copy(n))
    live = read(LIVE_STRINGS)
    problems = []
    if listed.returncode != 0:
        # No list is not an empty list: a copy the base has would go uncompared.
        problems.append(f"{directory}: git cannot list it on the base {base}: {listed.stderr.strip()}")
    for name in on_base:
        was = base_text(base, f"{directory}/{name}")
        for where, lines in ((name, read(name)), (LIVE_STRINGS, live)):
            gone = [string_name(line) for line in string_lines(was or "") if line not in set(lines)]
            if gone:
                problems.append(f"{directory}/{where}: released strings changed or removed since the base's {name}: {', '.join(gone[:5])} ({len(gone)})")
    for name in in_head:
        if name in on_base:
            continue
        copied = set(read(name))
        missing = [string_name(line) for line in live if line not in copied]
        if missing or not copied:
            problems.append(f"{directory}/{name}: a new copy must hold every line of {LIVE_STRINGS}; {len(missing)} missing: {', '.join(missing[:5])}")
    return problems


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--base", required=True, help="the base branch's tip (a ref or sha with the base's locks)")
    ap.add_argument("--dir", default="keliver-compose-generator")
    ap.add_argument("--released", default=RELEASED_DIR, help="the released wire strings and their frozen copies")
    args = ap.parse_args()
    files = sorted(glob.glob(os.path.join(args.dir, "*.lock.json")))
    if not files:
        print(f"keliver-lock-levels-check: no *.lock.json in {args.dir}", file=sys.stderr)
        return 2
    # A base git cannot read would make every lock look new (nothing to compare), so it is refused.
    if subprocess.run(["git", "rev-parse", "--verify", "--quiet", f"{args.base}^{{commit}}"], capture_output=True).returncode != 0:
        print(f"  REFUSED git cannot read the base {args.base}: nothing was compared")
        return 1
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
    strings = released_problems(args.base, args.released)
    for p in strings:
        print(f"  REFUSED {p}")
    if strings:
        print("keliver-lock-levels-check: a released wire string is final (RELEASING.md F3a): put the line back as it was.", file=sys.stderr)
    if failed:
        print(
            "keliver-lock-levels-check: a lock level is shared with what the base branch already holds (KNOWN_BUGS U69), or an entry, tag or "
            "recorded default is not the base's. Merge the base branch with the base's side of the locks, regenerate (`./gradlew :keliver-compose-generator:generateComposeApi`) so that additions move to the next level and "
            "the defaults are compared again, and commit.",
            file=sys.stderr,
        )
        return 1
    return 1 if strings else 0


if __name__ == "__main__":
    sys.exit(main())
