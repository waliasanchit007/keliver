# Releasing

Keliver has **two independent release lines**. Never bump one to name the
other.

## Libraries (`dev.keliver:*` on Maven Central)

1. Bump `KELIVER_VERSION` in
   `build-support/src/main/kotlin/dev/keliver/buildsupport/RedwoodBuildPlugin.kt`.
2. In `CHANGELOG.md`, rename the `## Unreleased (X.Y.Z)` heading to
   `## Keliver X.Y.Z - <date>`, and open a new, empty `## Unreleased (A.B.C)`
   above it that names the **next** version (the next patch, or the next minor
   when the next release will break consumers or change the toolchain). Write
   that heading exactly so: `scripts/keliver-runtime-line-selftest.sh` reads it to
   pick the line in `scripts/keliver-runtime-line.sh` whose toolchain must match
   this checkout's catalog and wrapper. Without it, the check falls back to
   `KELIVER_VERSION` (the last release) and says so in its failure. When the plan
   for the next release changes (a patch becomes a minor), change the heading in
   the same PR. There is one unreleased section: an older bare `## [Unreleased]`
   heading is folded into it, not kept beside it.
   **For `v0.5.0` only, freeze the generated locks** (docs/MS4_PLAN.md, "0.5.0 go"; the whole procedure is the
   [0.5.0 checklist](#the-050-checklist) below, rows F1–F6): reset the extras lock (C3a), then run
   `bash scripts/keliver-freeze-locks.sh .`. It sets `"frozen": true` in `core.lock.json`, `coil.lock.json`,
   `material3-pickers.lock.json` and `material3-overlays.lock.json` and copies those four, plus `root.lock.json`
   (the groups' dependency tags), `values.lock.json` (the shared call-record tags) and `core-extras.lock.json` (the extras'
   tags; none of the three has a `frozen` flag), to `keliver-compose-generator/src/test/resources/product-0.5.0/`.
   From then on the generator refuses any removal or move out of a group, and `OptionalGroupMoveTest` and
   `ExtrasLockTest` check every lock against the copies. They pass vacuously while the folder holds no lock, but
   not once the freeze has started: a missing copy or flag then fails (`scripts/keliver-freeze-rehearsal.sh` shows it).
   What may still change after it, and what never may, is one page: [`docs/COMPATIBILITY_RULES.md`](docs/COMPATIBILITY_RULES.md).
3. Merge, then run the release gate on the merge commit (hosted, one Mac per part, no secrets):

   ```sh
   GH_REPO=waliasanchit007/keliver gh workflow run release-gate.yml --ref main
   GH_REPO=waliasanchit007/keliver gh run list --workflow release-gate.yml --limit 3 --json databaseId,headSha,conclusion
   ```

   Go on only when the run whose `headSha` is the merge commit says `success`. `gh` needs `GH_REPO` here:
   without it, it asks upstream's repository. `--ref main` checks main's tip, so merge nothing else until the
   tag is pushed; if something was merged, the tag's own gate run (step 4) is the one that counts. One part locally:
   `scripts/keliver-release-preflight.sh --part <name>`.
4. Tag that commit by its sha, check it, push the tag:

   ```sh
   git fetch origin
   git log --first-parent -3 --format='%H %s' origin/main
   git tag -a vX.Y.Z <merge sha> -m "Keliver X.Y.Z"
   git rev-parse 'vX.Y.Z^{commit}'     # must print <merge sha>
   git push origin vX.Y.Z
   ```

   A `v*` tag runs `publish.yml`: the gate again, then GitHub Packages. It refuses a commit that is not on
   main's own line (one from inside the merged branch, for example).
5. Upload to Maven Central, held for review:

   ```sh
   GH_REPO=waliasanchit007/keliver gh workflow run publish-maven-central.yml --ref main -f ref=vX.Y.Z -f confirm_version=X.Y.Z
   ```

   Approve its `publish` job, compare, then press Publish or Drop:
   [`docs/MAVEN_CENTRAL_SETUP.md`](docs/MAVEN_CENTRAL_SETUP.md), Step 4b.
6. Check what Maven Central serves, with the manifest from the run's `central-sha1-vX.Y.Z` artifact:

   ```sh
   scripts/keliver-central-verify.sh SHA1SUMS-vX.Y.Z.txt     # every file, by its sha1; run again while files are missing
   scripts/keliver-consumer-smoke.sh X.Y.Z                   # a new app resolves and compiles
   ```

   Then merge the docs that say it is published, and record the release in `docs/CURRENT_STATE.md` and
   `docs/DELIVERY_PLAN.md`.

**What a release publishes** is [`scripts/keliver-published-modules.txt`](scripts/keliver-published-modules.txt):
every module, platform variant and plugin marker. The gate compares it with what the build stages, and the
upload with the bundle; a pull request that adds or removes a published module or target edits it.

**When it stops halfway.** Never move or recreate a pushed `v*` tag, except where this table says so.

| State | What to do |
|---|---|
| The gate or a guard failed; nothing was published | A runner's or a repository's failure: `GH_REPO=waliasanchit007/keliver gh run rerun <run id> --failed`. A real defect: the next patch version, below |
| The tag names the wrong commit, and the guard refused it | Nothing was published. Check that neither publishing workflow got past its guard, then the owner may delete that tag and tag the right commit |
| GitHub Packages is partly published | It does not block Maven Central, which is where adopters read; step 5 may go on if the gate was green in that run. A re-run will probably be refused for the files that are already there (not tried). To complete it, the owner deletes that version's packages first, then re-runs the failed job |
| The upload to Maven Central failed or was cancelled | In the Portal, **Drop** any deployment of this version, even one that looks complete. Then run step 5 again with the same tag |
| The upload succeeded, a later step or another job is red | **Drop** it. Find out why before step 5 is run again |
| The publish job ran twice: two deployments | **Publish** at most one, the one whose sha1s match the manifest you hold, and **Drop** the other. If in doubt, Drop both and run step 5 again |
| A real defect is found after the tag was pushed | If a deployment is still held, **Drop** it. Fix on main and release the next patch version (X.Y.Z+1) from step 1; say in the CHANGELOG that X.Y.Z was not published, or what is wrong with it. Maven Central cannot take a version back |

Pushing a tag does **not** create a GitHub release.

## Tools bundle (`keliver-portal-tools-X.Y.Z.zip`, a GitHub release asset)

Bump `build-support/portal-tools.version` and tag `portal-tools-vX.Y.Z`. That
tag runs `portal-tools.yml`, which only rebuilds and checks: no job in it can
publish. The asset is attached **by hand, from the retained artifact that was
verified**, never from a rebuild at the tag. The full procedure, its gates
(`scripts/build-portal-tools.sh`, `scripts/keliver-adopter-acceptance.sh`,
`scripts/keliver-acceptance-identity-check.sh`, `scripts/keliver-device-verify.sh`)
and how the stored asset is checked are in
[`docs/PORTAL_TOOLS_RELEASE.md`](docs/PORTAL_TOOLS_RELEASE.md). Each release
gets a `docs/RELEASE_NOTES_TOOLS_X.Y.Z.md` record.

Never move or recreate a released tag.

## The 0.5.0 checklist

One list, in order. **Who:** A = an agent session, M = the maintainer, O = the owner (keys, deletions, publishing, rulings).
The plan is `docs/MS4_PLAN.md` (section 3: C1–C16; "What 0.5.0 go needs from the owner"); a row here never replaces its
text there, it orders it and says how to see that it worked. No size run is part of this list until the owner says
when (one, just before 0.5.0: C9). Every command below runs from a checkout of the candidate branch, through the usual
wrappers (Gradle with Java 17; `docs/MS4_PLAN.md` for the device sessions).

### Before the freeze: open items (the wire and the locks may still change)

| # | Step | Who | Command / where | Worked when |
|---|---|---|---|---|
| P1 | Every "before the freeze" item is closed: done, moved to "after" with the owner's word, or dropped. The two named here until 2026-12-25 are done: MS4-08's nullable half (#618) and the call-record marker (#625) | A, then M | the search below the table | each hit is closed or has a dated ruling; the list, with each hit's state, is in the candidate report |
| P2 | KNOWN_BUGS **U58**: the `AnnotatedString` wire's shape is final (a later field is a new top-level key, design §38); nothing the guest needs is missing from it. **Ruled 2026-12-25**; the ruling is in KNOWN_BUGS U58 | M | read U58 and design §38 | the candidate report quotes the ruling in U58 |
| P3 | KNOWN_BUGS **U60**: the two constant-shape names (`PullToRefreshDefaults.shape`, `.indicatorShape`) cross the wire unversioned (harmless only before the freeze), and six `*Defaults` constants stay ERROR stubs: version the names or accept them for good. **Ruled by the owner 2026-12-26: accepted for good**; the ruling is in KNOWN_BUGS U60 | O (on the maintainer's recommendation) | design §39; `checkComposeApi` after the change | the ruling is dated in U60; if versioned, the lock and the dumps changed before P5 |
| P4 | KNOWN_BUGS **U64 (4)** (a guest `collectIsDraggedAsState`): done (design §46b) | - | KNOWN_BUGS U64 | already met |
| P5 | The generated sources and locks are fresh and the CI level guard is green on the branch | A | `generateComposeApi` in a Gradle call of its own, then `:keliver-compose-generator:checkComposeApi`, then `python3 scripts/keliver-lock-levels-check.py --base origin/main` | no diff after regeneration; both checks exit 0 |
| P6 | The freeze, rehearsed on a throwaway copy, is green | A | `bash scripts/keliver-freeze-rehearsal.sh` (about 4 minutes measured; never touches the checkout; the evidence is written under its work directory, which is printed at the end; `scripts/keliver-freeze-rehearsal-selftest.sh <dir>` shows its refusals) | the last line says `0 failed`; each broken freeze is "caught" (see the script header) |

P1's search. It ignores case and finds the phrase broken over two lines, after a list or quote mark, as "before the
0.5.0 freeze" and as "precede the freeze" (a plain `grep` finds none of those):

```sh
rg -U -i -n '(before|precede[sd]?)[\s>*#|/-]+the[\s>*#|/-]+(0\.5(\.0)?[\s>*#|/-]+)?freeze' \
  docs/MS4_PLAN.md docs/COMPOSE_GENERATOR_DESIGN.md docs/KNOWN_BUGS.md
```

### The freeze (C3a, C3: one PR, before the `v0.5.0` tag)

| # | Step | Who | Command / where | Worked when |
|---|---|---|---|---|
| F1 | **C3a, the channels (after R1, or: no 0.5 bundle goes to a channel between F1 and the tag):** every channel that may hold a pre-freeze bundle carrying `keliver.compose` is reset: the owner's dev apps built on local-maven or snapshot 0.5 libraries (and the bundles they published), the self-hosted simulators and AVDs that ran a local-maven leg (uninstall the host app or erase the device), any relay store a 0.5 host was pointed at. CI's local-maven stores are per run: nothing to do | O (devices and stores are the owner's; an agent may do `keliver-mac`'s) | `docs/MS4_PLAN.md` C3a; nothing 0.5 on Maven Central or in a tools release before 0.5.0 | the owner's line in the candidate report naming each channel reset. A channel reset before R1 is open to pre-freeze bundles from main until the freeze merges: either F1 is done after R1, or nothing carrying `keliver.compose` is published to any channel between F1 and the tag. **The product locks are NOT reset at the freeze** (only the extras lock is, F2): design §36.2 and §33.1 speak of "the freeze reset" of levels, and that means the extras' level |
| F2 | **C3a, the extras lock:** delete `core-extras.lock.json` and regenerate: it returns at level 1, every `since` 1 | A | `rm keliver-compose-generator/core-extras.lock.json`, then `generateComposeApi` (own Gradle call), then `python3 scripts/keliver-lock-levels-check.py --base origin/main` | `grep -m1 '"level"' keliver-compose-generator/core-extras.lock.json` says 1; the check says "a pre-freeze reset ... passed". Done before F3: once the base holds `product-0.5.0/core-extras.lock.json`, `keliver-lock-levels-check.py` refuses a lowered extras level (the rehearsal's "reset again after the freeze" case), and `ExtrasLockTest`'s history tests skip because the copy exists, not because of the level's number |
| F3 | Freeze and copy the seven locks | A | `bash scripts/keliver-freeze-locks.sh .` | it prints the four frozen groups and the seven copies; `git status` shows only locks, `product-0.5.0/` and the two `api/Generated.kt` files F2 changed (`keliver-compose-core-compose`, `keliver-compose-core-composeui`) |
| F3a | Copy the released wire strings, in the same commit as F3 | A | `cp keliver-compose-core-composeui/src/jvmTest/resources/released/released-strings.jsonl keliver-compose-core-composeui/src/jvmTest/resources/released/released-strings-0.5.0.jsonl`, then `:keliver-compose-core-composeui:jvmTest --tests '*ReleasedStrings*'` and `python3 scripts/keliver-lock-levels-check.py --base origin/main` | both green. `ReleasedStringsAppendOnlyTest` fails without the copy once F3 has run, and it fails if a line of the copy is not in the live file (it compares the two files of one tree, so it cannot see a change made to both). The check refuses a new copy that does not hold every line of the live file (so an empty or short copy fails), and once the base branch has the copy, a line of it changed or removed in the copy or the live file; CI runs it on pull requests and on pushes to main. Never edit the copy |
| F4 | Regenerate on the frozen locks; they must come back unchanged | A | commit F2–F3a, then `generateComposeApi` (own Gradle call), `git status --short`, then `:keliver-compose-generator:checkComposeApi` | `git status --short` prints nothing; `checkComposeApi` green |
| F5 | The guards compare something | A | `:keliver-compose-generator:test --tests '*OptionalGroupMoveTest' --tests '*ExtrasLockTest' --rerun` (`--rerun`: the tests read the locks through `File()`, which Gradle does not track) | green; in `keliver-compose-generator/build/test-results/test/`, the `OptionalGroupMoveTest` XML lists all seven copies (`product-0.5.0 frozen fixtures: [...]`) and the `ExtrasLockTest` XML says `extras lock compared with its frozen copy` |
| F6 | **C3:** `checkComposeApi`, `checkPortalCode`, `checkAppendOnly` against the frozen lock, `FrameRules` (strict) and `llms.txt` freshness are current; MS4-34's agent test is repeated (a screen written from `llms.txt` alone compiles and renders); every K12 per-frame parameter binds or fails with its message; every K7 slot with a host-state parameter fails to compile with its message | A | `checkComposeApi`, `checkPortalCode`, `redwoodFrameRulesCheck`, `:keliver-compose-generator:checkComposeApiLlms` (the root `redwoodFrameRulesCheck` too); the agent test per `docs/AGENT_TEST.md`, run by the maintainer; before 0.5.0 is published it needs a local Maven repository | all green; the agent test's transcript is in the report |

### At the candidate (one commit with `KELIVER_VERSION = 0.5.0`; one report)

Bump `KELIVER_VERSION` first (A: the Libraries section, steps 1–2, on the candidate branch), then:

| # | Check | Who | Command / where | Worked when |
|---|---|---|---|---|
| C1 | Full graph `check` and CI's API step on hosted macOS; the nightly full build dispatched by hand on the branch | A | CI on the PR; `GH_REPO=waliasanchit007/keliver gh workflow run <nightly full build> --ref <branch>`; locally `apiCheck`, `ziplineApiCheck`, `redwoodApiCheck`, `redwoodFrameRulesCheck`, `spotlessCheck --no-daemon`, `validatePlugins` | green run URLs in the report |
| C2 | API dumps: JVM and klib for every new published module, no `gatea` name (the prototype group MS4-40 removed), no `keliver-material-*`, `portal-render`, `portal-legacy-catalog` or legacy editor artifact, no legacy grammar or POM edge in a published editor module, `keliver-compose-generator` published in tool mode | A, M reviews the summary | `scripts/keliver-api-diff.sh` (report in `docs/superpowers/evidence/c2-c12/`) | 0 source-API removals or each one explained; 0 POM findings |
| C3, C3a | the freeze, as F1–F6 | A, O | above | above |
| C4 | Same-source corpus: every lock entry used, 0 differing pixels and 0 semantics differences on the JVM and the iOS simulator | A | `docs/MS4_PLAN.md` MS4-33's corpus tasks | the ratchet at or above its statuses |
| C5 | Golden screens, emulator and simulator | A | MS4-33 / `reference-app.yml`, `ios-host.yml` | goldens match; the control differs |
| C6 | Editor (D14): 0 RawCode, device screenshot, byte-stable write-back; `ParityGoldenTest`, editor E2E on the generated fixture | A | `./gradlew :portal-ingest:test`; `scripts/script.sh` editor E2E with `--no-build --generated` | green |
| C7 | The reference app on MS4-35's route against the candidate | A dispatches, M reads | `GH_REPO=waliasanchit007/keliver gh workflow run reference-app.yml --ref <branch> -f libraries=local-maven`, and the same for `ios-host.yml` | 0 FAIL: R2a, R2a2, R2b, R2c, S17–S17d, T1–T4; every bundle names `quickjs-2026` |
| C8 | The adopter path | A (devices on the candidate checkout) | `scripts/keliver-c8-rehearsal.sh <fresh work dir> --avd <name> --candidate` (with `--ios`) | no SKIP; its evidence directory is kept as C8's record |
| C9 | Size (Q11): once, when the owner says | O says when, A measures | `docs/SIZE_OPTIONS.md`; NOT run before the owner's word | within Q11's budgets. **2026-12-26, at `8397bdf5f`:** all three missed (Android +3.83 MB against 2.5, the bundle 2.77 against 2.5, iOS +21.08 against 5); the owner accepts them that day, with the numbers in the CHANGELOG. **Repeated 2026-12-29, at `32f2ef68c`** (the security round in, on the owner's word): Android +3.87 MB, the bundle 2.77, iOS +21.25; the CHANGELOG has these |
| C10 | Compile time ≤ 1.5× 0.4.1 | A, O accepts a breach | `scripts/keliver-compile-time.sh --runs 3 --tools-zip <0.3.18 zip>`, then `--konan-cache cold --tasks ios` | both `report.md` files attached. **2026-12-26:** a build from nothing misses the bar (2.2 to 2.3), a build after an edit is at it (1.40 to 1.50); accepted by the owner that day and said in the CHANGELOG |
| C11 | Speed on phones: the A12 on the charger (open, back, cold start, scrolling, the tap) and the iPhone 13 | A (the A12), O (the iPhone signing; simulator-only iOS evidence needs the owner's acceptance) | `THREE_WAY_BENCHMARK.md`; `keliver-gateb-ios-device.sh` | no worse than the 2026-11-26 reference; power state recorded. **2026-12-26, the A12's half:** back, the tap and heavy opens hold; cold start (+1 to 2 %) and light opens (+8 to 13 ms) are under a frame slower, a fast fling misses more refreshes with fewer long stops; accepted by the owner that day, numbers in the CHANGELOG. **2026-12-27, the iPhone 13's half:** a first record, with no reference to compare (code loaded 101 ms after the start, first frame 76 ms after the tap, 78 to 80 guest frames missed in ten flings) |
| C12 | U14 stays fixed | A | `:keliver-protocol-guest:jvmTest -PkeliverWithTestApp --tests '*ProtocolTest'` (the two movable-content tests are no longer ignored) | 11 tests, 0 failed, 0 skipped |
| C13 | Docs: `docs-check` clean; CHANGELOG's 0.5.0 section complete for a new adopter | A writes the PR-body block, M edits CHANGELOG | `scripts/docs-check.sh` | exit 0 |
| C13a | The front pages say what is published: every "0.5.0, not yet published" and "needs the tools release that follows 0.5.0" still true, or listed to change at R-time | A writes, M merges | `README.md`, `docs/QUICKSTART_0.5.md`, `docs/GETTING_STARTED.md`, `docs/PORTAL_ADOPTER_GUIDE.md`, `docs/PORTAL_TOOLS_README.md`, `docs/DEVICE_HOST.md`, `docs/MOVING_A_COMPOSE_SCREEN.md` | each page read against the release |
| C14 | NF5 (A): A-1…A-8 | A | NF5's A6 on the A12 and the iOS simulator; CI host tests | each gate passes. **2026-12-26 on the A12:** A-3 and A-4 not met, the rest met; the owner accepts it: the cached first frame ships experimental and off, its numbers in the CHANGELOG |
| C15 | NF5 (B): B-1…B-10 | A runs, O rules on a miss of B-1 or B-2 | NF5's B5 | each gate passes, or the owner's ruling is dated. **2026-12-26 on the A12:** B-1 and the simple back (B-4) missed, B-2 not measurable (the heavy screen is too slow to prepare); the owner accepts it: prepared screens ship experimental and opt-in, their numbers in the CHANGELOG |
| C16 | Item 2's M4 split | A | one emulator run reading `KeliverTrace.composed()` | the split reported |
| R0 | The candidate report (C1–C16, the P-rows' rulings, F1's channels) is read and agreed | O | the report in `docs/superpowers/evidence/` | the owner's "go" |

### Release (after the owner's go)

| # | Step | Who | Command | Worked when |
|---|---|---|---|---|
| R1 | Merge the freeze PR (a merge commit), then the release gate on that commit | M | `GH_REPO=waliasanchit007/keliver gh workflow run release-gate.yml --ref main` | every part is green, and the run's `headSha` is the merge commit (Libraries step 3) |
| R1a | The owner's repository settings for releases, before R2: the `maven-central` environment, the secrets moved into it and the repository copies deleted, the tag rule, private vulnerability reporting | O | [`docs/MAVEN_CENTRAL_SETUP.md`](docs/MAVEN_CENTRAL_SETUP.md), "The `maven-central` environment", steps 1–7 | every step done. R3's guard refuses without the environment and its reviewer; it cannot see whether the repository copies of the secrets are gone |
| R2 | Tag the merge commit `v0.5.0` (annotated) and push the tag, **on the owner's go** | M, with O's go | `git tag -a v0.5.0 <merge sha> -m "Keliver 0.5.0"`; `git rev-parse 'v0.5.0^{commit}'`, which must print R1's `headSha`; `git push origin v0.5.0` | `publish.yml` green. **The tag itself publishes to GitHub Packages** (a `v*` tag fires `publish.yml`), so R2 waits for the owner's go like R3 |
| R3 | Publish to Maven Central, on the owner's explicit go | M, with O's go | `GH_REPO=waliasanchit007/keliver gh workflow run publish-maven-central.yml --ref main -f ref=v0.5.0 -f confirm_version=0.5.0` (refuses a tag that differs from `KELIVER_VERSION`). If the publish job starts without asking for approval, cancel it and Drop. Then compare the Central Portal's file list and sha1s with the run's `central-sha1-v0.5.0` artifact and press **Publish**, or **Drop** | every job green, the lists match, one deployment, and it is PUBLISHED. Anything else: "When it stops halfway", above |
| R4 | Maven Central serves every uploaded file, and a new app builds from it | M | `scripts/keliver-central-verify.sh SHA1SUMS-v0.5.0.txt`, then `scripts/keliver-consumer-smoke.sh 0.5.0` (Libraries step 6) | `central-verify: ok` and `PASS`; not announced before both |
| R4a | Merge the "it is published" docs, and record the release | A writes, M merges | C13a's pages; `docs/CURRENT_STATE.md`, `docs/DELIVERY_PLAN.md` | no page says "0.5.0, not yet published"; what needs R5's tools release still says so |
| R5 | MS5's tools release follows (a separate line: tag `portal-tools-vX.Y.Z`, see above) | M | the Tools bundle section | not this list |

What an app author must write that Compose does not have stays opt-in per screen; the report of the candidate lists each such
thing (the owner's main goal), from `docs/AGENT_GUIDE.md`'s "what differs from Compose" and each group's `llms.txt` page.
