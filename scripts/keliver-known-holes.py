#!/usr/bin/env python3
"""Look the resolved third-party libraries up in osv.dev. Run it through keliver-known-holes.sh.

Sends only public coordinates (package name and version). This project's own packages (the
dev.keliver groups) are never sent; its Zipline fork is looked up as the upstream release it is
built from.

Exit codes: 0 no unaccepted hole in what ships, 1 one or more, 2 bad or missing input,
3 osv.dev could not be asked (never a pass).

Usage: keliver-known-holes.py --lists DIR --repo DIR [--accepted FILE]
       keliver-known-holes.py --self-test
"""

import argparse
import datetime
import json
import os
import re
import sys
import tempfile
import urllib.error
import urllib.request

API = "https://api.osv.dev/v1"

# (list name, printed name, ships in an app or the relay). The first four are the Gradle lists.
MAVEN_LISTS = [
    ("android-host", "Android host", True),
    ("ios-host", "iOS host", True),
    ("relay", "relay", True),
    ("android-build", "Android build classpath", False),
]
YARN_LOCKS = [
    "kotlin-js-store/yarn.lock",
    "kotlin-js-store/wasm/yarn.lock",
    "sample/kotlin-js-store/yarn.lock",
]


class BadInput(Exception):
    pass


class NoNetwork(Exception):
    pass


def maven_coordinate(line):
    """'group:artifact:version' -> (name, version) to ask about, or None for our own packages."""
    group, artifact, version = line.split(":")
    if group == "dev.keliver.zipline":
        return ("app.cash.zipline:" + artifact, version.split("-keliver")[0])
    if group == "dev.keliver" or group.startswith("dev.keliver."):
        return None
    return (group + ":" + artifact, version)


def read_maven(path):
    if not os.path.isfile(path):
        raise BadInput("missing dependency list " + path)
    found = set()
    with open(path) as lines:
        for line in lines:
            if line.strip():
                coordinate = maven_coordinate(line.strip())
                if coordinate:
                    found.add(coordinate)
    return found


def read_yarn(path):
    """The (name, version) pairs a yarn v1 lock takes from the public registry."""
    if not os.path.isfile(path):
        raise BadInput("missing lock file " + path)
    found = set()
    name = version = None
    with open(path) as lines:
        for line in lines:
            if line and not line[0].isspace() and line.rstrip().endswith(":"):
                first = line.rstrip()[:-1].split(",")[0].strip().strip('"')
                # "alias@npm:real@range" installs `real`.
                alias = re.match(r"^(?:@[^/]+/)?[^@]+@npm:(.+)$", first)
                if alias:
                    first = alias.group(1)
                name = first[: first.rindex("@")] if "@" in first[1:] else first
                version = None
                continue
            match = re.match(r'^  version "?([^"\s]+)', line)
            if match:
                version = match.group(1)
            if name and version and re.match(r'^  resolved "?https://registry\.(yarnpkg\.com|npmjs\.org)/', line):
                found.add((name, version))
    return found


def read_accepted(path, today):
    """'<advisory id> <package> <until YYYY-MM-DD> <reason>' per line -> {(id, package): (until, reason)}."""
    accepted, expired = {}, []
    if path is None or not os.path.isfile(path):
        return accepted, expired
    with open(path) as lines:
        for number, line in enumerate(lines, 1):
            line = line.strip()
            if not line or line.startswith("#"):
                continue
            parts = line.split(None, 3)
            try:
                advisory, package, until, reason = parts
                date = datetime.date.fromisoformat(until)
            except ValueError:
                raise BadInput("%s:%d: want '<id> <package> <until YYYY-MM-DD> <reason>'" % (path, number))
            if date < today:
                expired.append((advisory, package, until))
            else:
                accepted[(advisory, package)] = (until, reason)
    return accepted, expired


def fetch(url, body=None):
    request = urllib.request.Request(
        url,
        None if body is None else json.dumps(body).encode(),
        {"Content-Type": "application/json", "User-Agent": "keliver-known-holes"},
    )
    last = None
    for _ in range(3):
        try:
            with urllib.request.urlopen(request, timeout=60) as response:
                return json.load(response)
        except (urllib.error.URLError, OSError, ValueError) as error:
            last = error
    raise NoNetwork("%s: %s" % (url, last))


def query(ecosystem, libraries, fetcher):
    """{(name, version): [advisory ids]} for those of `libraries` that have any."""
    hits = {}
    pending = [(library, None) for library in sorted(libraries)]
    while pending:
        chunk, pending = pending[:500], pending[500:]
        queries = []
        for (name, version), page in chunk:
            one = {"package": {"ecosystem": ecosystem, "name": name}, "version": version}
            if page:
                one["page_token"] = page
            queries.append(one)
        results = fetcher(API + "/querybatch", {"queries": queries}).get("results")
        if results is None or len(results) != len(chunk):
            raise NoNetwork("osv.dev answered %s queries with something else" % len(chunk))
        for (library, _), result in zip(chunk, results):
            for vulnerability in result.get("vulns", []):
                hits.setdefault(library, []).append(vulnerability["id"])
            if result.get("next_page_token"):
                pending.append((library, result["next_page_token"]))
    return hits


def describe(advisory, package):
    severity = (advisory.get("database_specific") or {}).get("severity", "?")
    fixed = sorted(
        {
            event["fixed"]
            for affected in advisory.get("affected", [])
            if affected.get("package", {}).get("name") == package
            for one in affected.get("ranges", [])
            for event in one.get("events", [])
            if "fixed" in event
        }
    )
    return severity, ", ".join(fixed) or "-", (advisory.get("summary") or "")[:90]


def scan(groups, accepted, fetcher, out):
    """groups: [(printed name, ecosystem, ships, libraries)]. Returns the exit code, 0 or 1."""
    advisories = {}
    rows = []
    counts = []
    for title, ecosystem, ships, libraries in groups:
        hits = query(ecosystem, libraries, fetcher)
        found = 0
        for (name, version), ids in sorted(hits.items()):
            for advisory in ids:
                if advisory not in advisories:
                    advisories[advisory] = fetcher(API + "/vulns/" + advisory)
                if advisories[advisory].get("withdrawn"):
                    continue
                found += 1
                severity, fixed, summary = describe(advisories[advisory], name)
                if (advisory, name) in accepted:
                    status = "accepted until %s: %s" % accepted[(advisory, name)]
                else:
                    status = "FAIL" if ships else "warn"
                rows.append((status, title, severity, name, version, advisory, fixed, summary))
        counts.append((title, len(libraries), found, ships))
    out.write("%-26s %9s %6s  %s\n" % ("list", "libraries", "holes", "a hole here"))
    for title, libraries, found, ships in counts:
        out.write("%-26s %9d %6d  %s\n" % (title, libraries, found, "fails" if ships else "warns"))
    if rows:
        out.write("\nstatus | list | severity | library | version | advisory | fixed in | summary\n")
        for row in sorted(rows, key=lambda r: (r[0] != "FAIL", r[1], r[3], r[5])):
            out.write(" | ".join(row) + "\n")
    failures = sum(1 for row in rows if row[0] == "FAIL")
    warnings = sum(1 for row in rows if row[0] == "warn")
    out.write("\nknown holes: %d in what ships, %d in build tools, %d accepted\n"
              % (failures, warnings, len(rows) - failures - warnings))
    return 1 if failures else 0


def run(lists, repo, accepted_file, fetcher=fetch, out=sys.stdout, today=None):
    try:
        accepted, expired = read_accepted(accepted_file, today or datetime.date.today())
        for entry in expired:
            out.write("no longer accepted (expired): %s %s %s\n" % entry)
        groups = []
        for key, title, ships in MAVEN_LISTS:
            libraries = read_maven(os.path.join(lists, key + ".txt"))
            if not libraries:
                raise BadInput("the %s list is empty: nothing was resolved" % key)
            groups.append((title, "Maven", ships, libraries))
        for lock in YARN_LOCKS:
            libraries = read_yarn(os.path.join(repo, lock))
            if not libraries:
                raise BadInput(lock + " lists no registry package")
            groups.append((lock, "npm", False, libraries))
        return scan(groups, accepted, fetcher, out)
    except BadInput as error:
        out.write("keliver-known-holes: %s\n" % error)
        return 2
    except NoNetwork as error:
        out.write("keliver-known-holes: NOT CHECKED, osv.dev could not be asked: %s\n" % error)
        return 3


def self_test():
    import io

    failed = []

    def check(name, condition):
        print(("ok   " if condition else "FAIL ") + name)
        if not condition:
            failed.append(name)

    with tempfile.TemporaryDirectory() as temp:
        def write(path, text):
            full = os.path.join(temp, path)
            os.makedirs(os.path.dirname(full), exist_ok=True)
            with open(full, "w") as handle:
                handle.write(text)
            return full

        for key, _, _ in MAVEN_LISTS:
            write("lists/%s.txt" % key, "org.example:%s:1.0\ndev.keliver:ours:0.5.0\n" % key)
        write("lists/ios-host.txt", "dev.keliver.zipline:zipline:1.28.0-keliver.2\n")
        for lock in YARN_LOCKS:
            write(lock, '# yarn lockfile v1\n\n"@scope/pkg@^1", "@scope/pkg@^1.1":\n'
                        '  version "1.2.0"\n  resolved "https://registry.yarnpkg.com/x.tgz"\n\n'
                        'other-cjs@npm:other@^2:\n  version "2.0.0"\n'
                        '  resolved "https://registry.yarnpkg.com/y.tgz"\n\n'
                        '"local@file:../x":\n  version "0.0.0"\n')

        check("yarn lock: scoped, aliased and local entries",
              read_yarn(os.path.join(temp, YARN_LOCKS[0])) == {("@scope/pkg", "1.2.0"), ("other", "2.0.0")})

        sent = []

        def fake(bad):
            def fetcher(url, body=None):
                if url.endswith("/querybatch"):
                    results = []
                    for one in body["queries"]:
                        name = one["package"]["name"]
                        sent.append(name)
                        if name != bad:
                            results.append({})
                        elif "page_token" not in one:
                            results.append({"vulns": [{"id": "X-1"}], "next_page_token": "p"})
                        else:
                            results.append({"vulns": [{"id": "X-2"}]})
                    return {"results": results}
                return {"database_specific": {"severity": "HIGH"}}
            return fetcher

        today = datetime.date(2030, 1, 2)

        def go(bad, accepted="", fetcher=None):
            out = io.StringIO()
            code = run(os.path.join(temp, "lists"), temp, write("accepted", accepted),
                       fetcher or fake(bad), out, today)
            return code, out.getvalue()

        check("clean passes", go("none")[0] == 0)
        check("own packages are not sent", not any("dev.keliver" in name for name in sent))
        check("the fork is asked about as upstream", "app.cash.zipline:zipline" in sent)
        code, text = go("org.example:relay")
        check("a hole in what ships fails, every page read", code == 1 and "X-1" in text and "X-2" in text)
        code, text = go("org.example:android-build")
        check("a hole in a build tool only warns", code == 0 and "warn |" in text)
        both = "X-1 org.example:relay 2030-01-02 why\nX-2 org.example:relay 2030-01-02 why\n"
        check("accepted holes pass", go("org.example:relay", both)[0] == 0)
        check("an expired acceptance fails",
              go("org.example:relay", both.replace("2030-01-02", "2030-01-01"))[0] == 1)
        check("an acceptance without a reason is refused", go("none", "X-1 p 2030-01-02\n")[0] == 2)

        def offline(url, body=None):
            raise NoNetwork("unplugged")

        check("no network is 3, not a pass", go("none", fetcher=offline)[0] == 3)
        check("a short answer is not a pass", go("none", fetcher=lambda u, b=None: {"results": []})[0] == 3)
        write("lists/relay.txt", "\n")
        check("an empty list is not a pass", go("none")[0] == 2)
        os.remove(os.path.join(temp, "lists/relay.txt"))
        check("a missing list is not a pass", go("none")[0] == 2)

    print("keliver-known-holes self-test: %s" % ("%d FAILED" % len(failed) if failed else "all passed"))
    return 1 if failed else 0


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--self-test", action="store_true")
    parser.add_argument("--lists")
    parser.add_argument("--repo")
    parser.add_argument("--accepted")
    arguments = parser.parse_args()
    if arguments.self_test:
        return self_test()
    if not arguments.lists or not arguments.repo:
        parser.error("--lists and --repo are needed")
    return run(arguments.lists, arguments.repo, arguments.accepted)


if __name__ == "__main__":
    sys.exit(main())
