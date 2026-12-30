# Releasing keliver-portal-tools

**Publish the artifact that was verified. Never a rebuild.**

The tools line and the library line are independent. `portal-tools-vX.Y.Z` fires
`portal-tools.yml` only; it does not match the `v*` pattern `publish.yml`
listens on, so a tools release cannot publish a library. Bumping one to name the
other is wrong.

## Zipline line (NF2): tools 0.3.19 moves the scaffold default to 0.5.0

Since NF2 (PR #294) this checkout builds on Keliver's Zipline fork, so the
bundled development host (`portal-device-android`, built from the checkout)
runs only QuickJS 2026. It **no longer serves the 0.4 line**: a 0.4.x app
compiles QuickJS 2021 bytecode (upstream Zipline 1.22.0), which that host
cannot load. From tools 0.3.19 `keliver-init` makes a new app on 0.5.0 (its
`KELIVER_VERSION` default). It is the only scaffolder with a default: the others
take the app's own `appRuntime.keliverVersion` and refuse an app that names none.

The development host draws the 0.5 groups at the checkout's levels, from the
production host template's own source, and refuses a 0.4 bundle on the screen.
`scripts/keliver-embed-floor.sh` and `scripts/keliver-consumer-smoke.sh` take the
version from the same `KELIVER_VERSION` default. Both resolve published libraries,
so they pass only once that version is on Maven Central, and say so until then.
`scripts/build-portal-tools.sh` runs the first, so the zip is built after the
libraries are published. To try the floor before that, publish the version to the
local Maven repository and set `KELIVER_USE_MAVEN_LOCAL=1`; the smoke check has no
such switch, because it is there to prove Maven Central.

So `scripts/build-portal-tools.sh` **refuses** to build a zip whose host
engine (the catalog's Zipline group) and scaffold default
(`keliver-runtime-line.sh`) are on different lines, and names both;
`scripts/build-portal-tools-selftest.sh <parent>` checks the refusal without
Gradle (`KELIVER_TOOLS_PREFLIGHT_ONLY=1`). The order is:

0. **The editor (done, MS4-53 slice 3b).** `keliver-new-editor.sh` takes its
   versions from `keliver-runtime-line.sh`'s table and writes a generated-only
   editor on the 0.5 line (`docs/DEVICE_HOST.md`, "Toolchain per line"). The
   library release preflight (`keliver-release-preflight.sh`, run by
   `publish-maven-central.yml`) scaffolds and builds that editor at the
   release version against the staged candidate, and checks its dependency
   graph names `portal-core`, `portal-document`, `portal-preview`,
   `portal-flow`, `portal-editor` and `portal-compose-render` and no legacy
   artifact: that run is the 0.5 editor's check.
1. Release the 0.5.0 libraries (on the fork) to Maven Central. The change of
   step 2 may merge to `main` only after that: the `embed-floor` job of
   `ci.yml` builds against the published version on every code pull request, so
   until 0.5.0 is there it would fail on all of them.
2. In tools 0.3.19, `keliver-init`'s default is 0.5.0, and the pinned
   `mavenDependencyVersion` check in `portal-tools.yml` moved with it. The
   build then passes the check. (The build also refuses a sibling scaffolder
   that falls back to a fixed version.) A condition for moving the default:
   the editor of step 0, built for a 0.5 app against the published
   `portal-editor` 0.5.0. Without it a new app on the default could not get an
   editor.

Tools 0.3.18 and earlier stay as published: their hosts run QuickJS 2021 and
their scaffolders wire 0.4.x, which is what a 0.4.x app keeps using.

## Why the asset is uploaded by hand

A tools bundle is built by CI, then verified by CI: the adopter acceptance, the
foreign-relay identity regression, the packaging hygiene check, and — for the
device host — an emulator run that installs the APK and drives it.

All of that verifies **one specific set of bytes**. The build is not
byte-reproducible: the same commit built on macOS and on Linux produced two
different zips (see `RELEASE_REVIEW.md`). So a workflow that rebuilds at the tag
and attaches *its* output would publish bytes nobody has tested, while the
release notes cite verification runs that never saw them.

Therefore `portal-tools.yml` **builds and verifies candidates; it does not
publish.** There is no `release` job. Attaching the asset is a deliberate human
step against a named, retained artifact.

## Procedure

The notes for the latest published release are
[`RELEASE_NOTES_TOOLS_0.3.19.md`](RELEASE_NOTES_TOOLS_0.3.19.md) (previous:
[`RELEASE_NOTES_TOOLS_0.3.18.md`](RELEASE_NOTES_TOOLS_0.3.18.md)).

Everything below was executed for 0.3.4 on 2026-09-12, for 0.3.5 on 2026-09-22,
for 0.3.6 and 0.3.7 on 2026-10-07, for 0.3.8 on 2026-10-11 (the draft download-back was blocked by the network again; the 0.3.5 route below was used), for 0.3.9 on 2026-10-13 (the draft download-back worked), for 0.3.10 on 2026-10-17 (the draft download-back was blocked; the 0.3.5 route below was used), for 0.3.11 on 2026-10-19 (the draft download-back worked), for 0.3.12 on 2026-10-21 (the draft download-back worked; `gh release create` was run in the background and the draft's assets checked for `state: uploaded`, as for 0.3.7), and for 0.3.13 on 2026-10-27 (the local artifact download failed once and worked through `gh api …/actions/artifacts/<id>/zip`; the draft download-back and the public URL were blocked, so the 0.3.5 route below was used, with the public check in the reference app's PR #154), for 0.3.14 on 2026-10-28 (the same: the artifact through `gh api`, the draft download-back and the public URL blocked, the public check in the reference app's PR #164), and for 0.3.15 on 2026-10-29 (the artifact through `gh api`; the draft download-back and the public URL both WORKED and matched; the tools build now also resolves the embed's dependency floor), and for 0.3.16 on 2026-10-31 (the artifact through `gh api`; the draft download-back and the public URL both answered 502, so the 0.3.5 route below was used, with the public check in the reference app's PR #183), and for 0.3.17 on 2026-11-01 (the artifact through `gh api`; `gh release create` in the background with the assets checked for `state: uploaded`; the draft download-back and the public URL both WORKED and matched), and for 0.3.18 on 2026-11-03 (the same as 0.3.17; a first candidate was replaced after the fact-check found a shipped doc still calling B5 "next", and its build cancelled), and for 0.3.19 on 2026-12-30 (a first candidate failed the bash 3.2 lint and was replaced; the draft download-back and the public URL both WORKED and matched). For 0.3.7, `gh release create`
stayed alive after its uploads had finished: check the draft's assets
(`state: uploaded`, `digest`) rather than waiting on the client. Where 0.3.5 found the written procedure wrong, the
text below is corrected and says so. For 0.3.6 the draft download-back
succeeded. GitHub's workflow list also showed a stale `release.yaml`, deleted
from the tree long ago: step 3 checks the tagged commit's tree, which is what a
tag push runs.

### 0. Update the bundled guide's download block

`docs/PORTAL_ADOPTER_GUIDE.md` is **not just a doc** — `portal-mcp/build.gradle`
copies it into the MCP jar's resources as `PORTAL_USAGE.md`, and that jar ships
in the bundle. Its install block names a concrete version, so it describes the
*previous* release until you update it.

Bump the version in that block to the release you are about to cut, before the
commit you tag. Do **not** put the zip's own sha256 there: the guide ships
inside the zip it would be describing, so the claim falsifies itself on any
rebuild. The published `.sha256` sidecar is what adopters check against.

### 1. Build and verify a candidate

```bash
gh workflow run portal-tools.yml --ref <branch> -f ref=<commit>
```

Note the run id and the retained artifact it produces (30-day retention), then
verify that artifact on a device:

```bash
gh workflow run portal-tools.yml --ref <branch> \
  -f ref=<commit> \
  -f device_run_id=<build run id> \
  -f device_apk_sha256=<apk sha256 from the build run>
```

`keliver-device-verify.sh` on a physical phone proves the install and the
production refusals, but its packaged acceptance step ends on the bundled
host's development loop, which reaches the machine at `10.0.2.2` and so works
only on an emulator: on a phone, "the device does not show the edit" is
expected. Run it locally without exporting a shared `GRADLE_USER_HOME`: the
acceptance isolates its own, and a reused daemon outlives the serve it stops.

The build job checks `VERSION.json`'s Maven line against the literal in
`portal-tools.yml`, so dispatching today's workflow to rebuild an older tools
commit (whose scaffolders wire an older library) fails there, as it should.

Both must be green. The device job refuses to run against an APK whose sha256
does not match, or one carrying an embedded portal key.

Note what `--ref` and `-f ref=` each bind. The **artifact under test** is pinned
by `device_run_id` + `device_apk_sha256`, which is the load-bearing gate. The
**verification script** comes from `--ref`, the dispatch branch — deliberately,
because a candidate commit can predate the verifier (`ec10e191a` has no
`keliver-device-verify.sh`). `-f ref=` is consumed by the build job only; the
device job ignores it. So the verifier and the verified can be different
commits, by design. If that matters for a given release, say which branch the
verifier came from in the release record.

### 2. Verify the retained artifact locally

```bash
gh run download <build run id> -D dl
shasum -a 256 dl/*/keliver-portal-tools-<v>.zip          # must equal the build run's
unzip -p <zip> '*/VERSION.json'                          # toolsVersion, sourceCommit, mavenDependencyVersion
unzip -p <zip> '*/host/*.apk' > host.apk
shasum -a 256 host.apk                                   # must equal the device run's
unzip -l host.apk | grep assets/portal_ed25519.pub       # must find NOTHING
```

`VERSION.json`'s `sourceCommit` is the commit to tag.

### 3. Check what a tag push would trigger — at the tagged commit

A tag push runs workflows **as they are defined at the tagged commit**, not as
they are on `main`. An old commit can carry an old, more permissive workflow.

```bash
# EVERY workflow at that commit, not just portal-tools.yml.
for f in $(git ls-tree --name-only <commit> .github/workflows/); do
  echo "== $f"
  git show "<commit>:$f" | grep -nE \
    'contents: *write|permissions: *write-all|packages: *write|softprops|ncipollo|create-release|upload-release|gh release|uploads\.github|api\.github'
done
```

Grepping only `portal-tools.yml` for `contents: write` and `softprops` is not
enough. It misses `permissions: write-all` (a real form that grants
`contents: write` without containing that string), a job-level rather than
workflow-level permission, `ncipollo/release-action`,
`actions/upload-release-asset`, a bare `gh release upload` inside a `run:`
block, a `curl` to `uploads.github.com` — and any *other* workflow file present
at that commit.

For 0.3.4 this mattered: at `ec10e191a` the workflow still had workflow-level
`contents: write` and an upload step gated only on `if: github.event_name ==
'push'`. It would have replaced the asset with its own rebuild.

If a tagged commit carries a publishing workflow, disable **only** that
workflow for the duration, recording its prior state, and confirm nothing is
queued:

```bash
gh workflow list --all --json path,state    # record this
gh run list --limit 20 --json status        # nothing in flight
gh workflow disable <workflow id>
```

Confirm the other tag-sensitive workflows cannot fire: `publish.yml` is `v*`
(a `portal-tools-v*` tag does not match), `ci.yml` has `tags-ignore: ['**']`,
and `publish-maven-central.yml` is `workflow_dispatch` only.

### 4. Tag, draft, upload, verify, publish

```bash
git tag -a portal-tools-vX.Y.Z <sourceCommit> -m "..."
git push origin portal-tools-vX.Y.Z
gh run list --limit 3                        # see what it DID trigger

shasum -a 256 <zip> | sed 's|  .*/|  |' > <zip>.sha256
gh release create portal-tools-vX.Y.Z --draft --verify-tag \
  --title "keliver-portal-tools X.Y.Z" --notes-file NOTES.md \
  <zip> <zip>.sha256
```

**A tools tag push is not silent, and does not need to be.** This used to say
the push "must trigger nothing". It never could: `portal-tools.yml` listens on
`portal-tools-v*`, so the push runs its `bundle` job, which rebuilds the tagged
commit and runs the portable checks (0.3.5: run `35796515942`). That is fine.
The requirement is narrower and is what step 3 checks: **no workflow at the
tagged commit can create a release, attach an asset or replace one.** A
read-only rebuild produces an Actions artifact nobody attaches; the release
asset stays the retained artifact that was verified. Check the run list for
anything *other* than that one read-only run.

**Download the draft asset back and hash it before publishing** — this is the
step that proves what is actually stored, not what was sent:

```bash
gh api -H "Accept: application/octet-stream" \
  repos/<owner>/<repo>/releases/assets/<asset id> > check.zip
shasum -a 256 check.zip
```

GitHub also records a server-side `digest` for every stored asset, computed from
the bytes it holds:

```bash
gh api repos/<owner>/<repo>/releases --jq \
  '.[] | select(.tag_name=="portal-tools-vX.Y.Z") | .assets[] | {name, size, digest}'
```

**When the download host is unreachable.** Asset downloads, draft or public,
redirect to `release-assets.githubusercontent.com`. For 0.3.5 the releasing
machine's network blocked that host by name: the same IPs answered under other
GitHub hostnames, a 97-byte `.sha256` came through once, and the 90 MB zip
stalled at 0 bytes every time. Do not route around a network policy. What was
done instead, and is acceptable only together:

1. before publishing, both stored assets' server `digest` and `size` were
   compared with the retained files (zip `4e1c3040…`, 90,351,569 bytes;
   `.sha256` file `a07afb07…`, 97 bytes), with the tag re-checked at
   `b5615637`;
2. after publishing, the **public** download was checked from a GitHub-hosted
   runner (`reference-app.yml`'s first step: `sha256sum -c` against the
   release's own `.sha256`, then against the pinned hash — runs `35800642819`
   and `35802020305`).

The first is GitHub's own record of the stored bytes, not a download. Write it
down that way in the release record.

Then publish, and verify the *public* URL:

```bash
gh release edit portal-tools-vX.Y.Z --draft=false --latest=false
curl -sSL -o public.zip https://github.com/<owner>/<repo>/releases/download/portal-tools-vX.Y.Z/<zip>
shasum -a 256 public.zip
```

`--latest=false` keeps GitHub's "Latest" badge off the tools release: a tools
release is not the project's latest library release. Library releases are
tags only (`vX.Y.Z`, no GitHub release since 0.3.3), so the badge still sits on
the 0.3.3 release; that is expected, and Maven Central is the library
release's record.

### 5. Restore

Re-enable any workflow disabled in step 3 and confirm the state matches what was
recorded. Re-enabling does not replay past events, and the tag push has already
happened, so nothing can retroactively replace the asset.

```bash
gh workflow enable <workflow id>
gh workflow list --all --json path,state     # compare against step 3
```

**What this does not cover.** Re-enabling replays nothing and the tag push has
already happened, so no *past* event can come back. But the protection is the
tag staying put, not the workflow at the head:

* `portal-tools-v0.3.4` points at `ec10e191a`, whose `portal-tools.yml` still
  has workflow-level `contents: write` and `softprops/action-gh-release`.
  Deleting and re-pushing that tag — or putting any new tag on that commit or
  an earlier one — runs **that** workflow, rebuilds on Linux, and replaces the
  verified asset with untested bytes.
* The published asset is not immutable (`gh release view --json ...` reports
  `isImmutable: false`), so it can be replaced by anything with `contents:
  write`.

Removing the `release` job at the head cannot change either fact. **Never move
or recreate a released tools tag.** If a release must be re-cut, use a new
version number.

## What a released tag guarantees

The tag names the commit in `VERSION.json`. It does **not** guarantee the asset
is what that commit builds today — it guarantees the asset is the artifact that
was verified. Re-verify any artifact before trusting it:

```bash
scripts/keliver-adopter-acceptance.sh <parent> <zip>
scripts/keliver-acceptance-identity-check.sh <parent> <zip>
scripts/keliver-device-verify.sh <zip> <work> <evidence>   # needs a device
```

These three live in this repository and are **not** shipped in the bundle
(`bin/` carries the scaffolder and launcher scripts only), so re-verification
needs a keliver checkout. Someone holding only the released zip can still check
its `.sha256`, read `VERSION.json`, and confirm the APK carries no
`assets/portal_ed25519.pub`.
