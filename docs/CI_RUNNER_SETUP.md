# Self-hosted GitHub Actions runner setup

> **Status 2026-09-05: CI runs on GitHub-hosted `macos-latest`, and that is
> the recommended configuration. `CI_RUNNER` is set to `macos-latest`.**
> Since 2026-12-25 `ios-host.yml` alone runs on the maintainer's own Mac again
> (`IOS_RUNNER=self-hosted`), with that runner in a session of its own (step 5).
> This document is kept for the case where self-hosting is needed again.
>
> The original reason to self-host was the 10× macOS minute multiplier **on
> private repos**. Keliver is public now, and standard GitHub-hosted runners
> are free for public repositories — so the problem this solved no longer
> exists, while the costs are real and were all observed in a single day:
> four distinct manifestations of a corporate TLS-inspecting proxy (Node,
> yarn, nested TestKit builds, and the release preflight), an unset
> `ANDROID_HOME`, 81 GB of disk pressure, fork PRs executing on a personal
> machine, and finally a network block on `release-assets.githubusercontent.com`
> that stopped a release outright because CI had nowhere else to run.
>
> A self-hosted runner puts your CI on the critical path of your own laptop's
> network, disk, and certificate chain. Reach for it only when there is a
> billing or hardware reason that cloud runners cannot meet.

By default Keliver's CI runs on GitHub-provided `macos-latest` runners.
macOS minutes count against the GitHub Actions quota at a 10× multiplier
on private repos, which the project hit during heavy adopter onboarding
while the repo was still private.

`.github/workflows/ci.yml` and `.github/workflows/kn-cache.yml` honor an
optional repo variable `CI_RUNNER`. Setting it to `self-hosted` routes their
build and test jobs to a runner you install on a Mac you control.

**Publishing never runs there.** Every job of `publish.yml` and the macOS
jobs of `publish-maven-central.yml` always use GitHub's hosted `macos-latest`,
whatever `CI_RUNNER` says: a self-hosted Mac must never hold publishing
secrets.

This document walks through the one-time setup. ~15 minutes.

## Why self-hosted, not Linux

The Keliver build requires macOS to compile iOS targets (the `iosArm64`
and `iosSimulatorArm64` klibs that ship in the published artifacts).
Self-hosted Linux runners would fail at `compileKotlinIosSimulatorArm64`.

`act` (Docker-based local GHA emulation) doesn't help here either — it
runs Linux containers with no working iOS toolchain.

## Prerequisites on the runner machine

- macOS (any current version)
- Apple Silicon recommended (`darwin-arm64`); Intel Macs work too
- Xcode 16+ installed (the same prerequisite the existing `macos-latest`
  CI assumes)
- JDK 21 — `actions/setup-java@v4` will download this automatically if
  missing, so manual install isn't required
- A persistent internet connection so the runner can poll GitHub for jobs
- **The Android SDK, with `ANDROID_HOME` exported to the runner.**
  GitHub-hosted macOS images set this for you; a self-hosted machine does
  not, and the build dies at the first Android-aware task with
  `SDK location not found`. Put it in `~/actions-runner/.env` (see the
  proxy section below for the file's other uses) rather than your shell
  profile — a LaunchAgent does not read `.zshrc`:
  ```
  ANDROID_HOME=/Users/<you>/Library/Android/sdk
  ANDROID_SDK_ROOT=/Users/<you>/Library/Android/sdk
  ```
  The platform the build compiles against is `compileSdkVersion(35)` in
  `build-support/.../RedwoodBuildPlugin.kt`. Having only newer platforms
  installed is not enough — check `ls $ANDROID_HOME/platforms`.
- **Real disk headroom.** See "What can go wrong" below; a full-graph
  build needs far more than a few GB.

## Step 1 — Register the runner in the repo

1. Open `https://github.com/waliasanchit007/keliver/settings/actions/runners`
2. Click **New self-hosted runner** → **macOS** → pick architecture
3. GitHub displays a one-time registration token + the install commands.
   They look roughly like:

   ```bash
   mkdir -p ~/actions-runner && cd ~/actions-runner
   curl -O -L https://github.com/actions/runner/releases/download/v2.319.0/actions-runner-osx-arm64-2.319.0.tar.gz
   tar xzf actions-runner-osx-arm64-2.319.0.tar.gz
   ./config.sh --url https://github.com/waliasanchit007/keliver --token <TOKEN_FROM_GITHUB>
   ```

4. During `config.sh` it asks a few questions:
   - **Runner group:** Default
   - **Runner name:** anything you'll recognize (e.g., `keliver-mac-mini`)
   - **Labels:** leave empty (the workflow doesn't filter on labels yet)
   - **Work folder:** Default (`_work`)

The token is one-time and short-lived. Generate a fresh one if you wait
too long.

### Or do the whole thing from the CLI

Faster, and it's what was used to rebuild this runner on 2026-09-05:

```bash
mkdir -p ~/actions-runner && cd ~/actions-runner
V=2.337.0
curl -fL -o runner.tgz \
  "https://github.com/actions/runner/releases/download/v${V}/actions-runner-osx-arm64-${V}.tar.gz"
shasum -a 256 runner.tgz    # compare against the SHA in the release notes
tar xzf runner.tgz && rm runner.tgz

TOKEN=$(gh api -X POST repos/waliasanchit007/keliver/actions/runners/registration-token --jq .token)
./config.sh --url https://github.com/waliasanchit007/keliver --token "$TOKEN" \
            --name keliver-mac --work _work --unattended --replace
```

`--replace` takes over an existing registration with the same name,
which is what you want after a machine dies — the old entry lingers as
`offline` and would otherwise collide. `--unattended` skips the prompts.
No labels are needed: `self-hosted` is applied automatically and that is
exactly what `CI_RUNNER` matches.

The release-asset CDN returns intermittent `502`s; just retry, and check
the downloaded size against the release page (~128 MB) rather than
trusting a `200`. A truncated download shows up as
`tar: Unrecognized archive format`.

## Step 2 — Run the runner as a background service

```bash
cd ~/actions-runner
./svc.sh install
./svc.sh start
# To check status / stop later:
./svc.sh status
./svc.sh stop
```

`svc.sh install` registers a `com.github.actions.runner.<repo>.<name>.plist`
LaunchAgent that auto-starts the runner on login. Verify it's picking up
jobs by triggering any workflow (e.g., re-run an existing failed CI run)
and watching the runner's terminal output.

## Step 3 — Flip the workflow to use it

In the keliver repo: **Settings → Secrets and variables → Actions →
Variables → New repository variable**:

- **Name:** `CI_RUNNER`
- **Value:** `self-hosted`

`ci.yml`'s Apple job and `kn-cache.yml` already read this variable
(`vars.CI_RUNNER || 'macos-latest'`); no
publishing workflow does. A pull request reaches the runner the variable names
only when the repository's owner opened it from a branch of this repository; a
bot's or another collaborator's pull request runs hosted, whoever re-runs it.
`ios-host.yml` does the same with `IOS_RUNNER`, and
`scripts/keliver-workflow-guard.sh` refuses a line that reads a runner variable
without asking who the author is. This keeps unreviewed dependency updates off
the machine; it is not a barrier against someone who edits the workflow (below). The change is
instant — the next workflow trigger picks up the new runner. No
workflow YAML edit needed.

To revert (e.g., your Mac is down and you want to fall back to the
cloud): delete the `CI_RUNNER` variable or set it to `macos-latest`.

## Step 4 — (Optional) Cache Gradle dependencies

The `gradle/actions/setup-gradle@v4` action caches Gradle's local
metadata into the GHA artifact cache by default — that works on
self-hosted runners too, no change needed. The cache lives on GitHub's
side (within the GHA quota for cache storage, which is a separate,
larger free tier than runner minutes).

For even faster builds, point Gradle at a local mirror:

```bash
# ~/.gradle/gradle.properties on the runner machine
org.gradle.jvmargs=-Xmx6g -Dfile.encoding=UTF-8
org.gradle.caching=true
org.gradle.parallel=true
```

## Step 5 — Start the runner in a session of its own

Do this on any Mac that runs `ios-host.yml`; the reason is the next section's first entry.
`svc.sh install` writes a LaunchAgent that starts `runsvc.sh` directly. Put
[`own-session.py`](../reference/inventory/ci/selfhosted/own-session.py) between the two:

1. Copy it next to the runner, not into a checkout (`_work/` changes under it):
   `cp reference/inventory/ci/selfhosted/own-session.py ~/actions-runner/`
2. `cd ~/actions-runner && ./svc.sh stop`, with no job running.
3. In `~/Library/LaunchAgents/actions.runner.<owner>-<repo>.<name>.plist`, make the program
   the wrapper with `runsvc.sh` as its argument, and let launchd start it again when it fails
   (full paths; launchd expands no `~`):
   ```xml
   <key>ProgramArguments</key>
   <array>
     <string>/usr/bin/python3</string>
     <string>/Users/YOU/actions-runner/own-session.py</string>
     <string>/Users/YOU/actions-runner/runsvc.sh</string>
   </array>
   <key>KeepAlive</key>
   <dict>
     <key>SuccessfulExit</key>
     <false/>
   </dict>
   ```
4. `./svc.sh start`. Check with `ps -axo pid,pgid,command | grep -E 'own-session|Runner.Listener'`:
   the listener's process group (second column) is not the wrapper's.

The wrapper starts `runsvc.sh` in a new session (`setsid`), passes SIGTERM, SIGINT and SIGHUP on
to it, waits, and ends with its exit status, so `svc.sh stop` works as before. `svc.sh install`
writes the LaunchAgent anew: repeat step 3 after it.

## What can go wrong

- **A runner that dies 15 to 30 seconds into a job.** The job ends with "The self-hosted runner lost
  communication with the server", and `launchctl print gui/$(id -u)/<service>` says
  `last terminating signal = Hangup: 1`. It happened on 2026-11-20, 2026-11-21 and 2026-12-25; the cause
  was found and reproduced on 2026-12-25. Started by launchd directly, the runner and all processes of
  its jobs, an earlier job's orphans included, are **one process group** in launchd's own session.
  `ios-host.yml`'s first steps on a self-hosted runner clear such orphans
  ([`reset.sh`](../reference/inventory/ci/selfhosted/reset.sh), after its own test), and used to stop
  (SIGSTOP) them first. When such a group has a stopped member while others exit, macOS sends SIGHUP
  to the whole group, and the runner is in it. Two measures, each enough by itself:
  - the runner runs in a session of its own (Step 5);
  - `reset.sh` and `reset-test.sh` run in a session of their own, and `reset.sh` never stops a process
    whose process group is the runner's. It ends those with SIGTERM alone, parents first.
    `reset-test.sh` holds it to that on stand-ins (G1, G2), without launchd.

  The same goes for anything else a job runs: a script that sends SIGSTOP to a process of the job's own
  group can end a runner that was installed without the wrapper.
- **Runner offline / unresponsive.** Workflows queue waiting for the
  runner to come back. If your Mac sleeps, the runner pauses. Disable
  sleep when on AC power, or set the LaunchAgent to wake the machine
  via `pmset` (out of scope here).
- **Disk filling up.** The runner's `_work/` directory holds
  per-workflow workspaces. Periodically clear `~/actions-runner/_work/`
  if you're running short on disk. A full-graph Keliver build (JVM +
  Android + JS + iOS) needs well more than a few GB. On 2026-09-05 the
  runner machine was at 99% with 4.3 GB free; the reliable reclaim is
  Xcode's regenerable caches, not `_work/`:
  ```bash
  du -sh ~/Library/Developer/Xcode/*        # find the big ones
  rm -rf ~/Library/Developer/Xcode/DerivedData/*        # pure build output
  rm -rf ~/Library/Developer/Xcode/"iOS DeviceSupport"/* # re-downloaded per device
  ```
  That recovered 81 GB. Do **not** clear `~/Library/Developer/Xcode/Archives`
  — it holds dSYMs for shipped builds.
- **GitHub token rotated / runner unregistered.** If the runner shows
  as "offline" in the GitHub UI for >24h, GitHub auto-removes it. Just
  re-run Step 1.
- **Concurrency.** Multiple PR runs serialize on a single self-hosted
  runner (there's only one machine). For the current 1-developer
  workload this is fine; if you ever have parallel contributors,
  consider adding a second runner or falling back to cloud.

## Security note

**The repository is public and a self-hosted runner is registered**
(`IOS_RUNNER=self-hosted`). A pull request brings its **own copy of the
workflow files**, so nothing written in a workflow (a `runs-on` expression, a
fork check, an `if`) keeps a stranger's pull request off that machine. The
only thing that does is the approval setting: it is on,
**`all_external_contributors`**, so no outside pull request runs until a
maintainer approves it. (Branches pushed by people with write access run
without approval.)

**Before approving an outside pull request's run, read its changes to:**

1. `.github/` (workflows and local actions): which runner each job asks for,
   and every command;
2. everything a build executes: `*.gradle`, `*.gradle.kts`, `build-support/`,
   `gradle/` (wrapper properties and jar), `gradlew`, `gradle.properties`,
   `package.json` and lock files;
3. `scripts/`, `reference/*/ci/` and tests.

If you cannot tell what a change does, do not approve it. Approval is per run:
look again after every new push.

```bash
# check
gh api repos/waliasanchit007/keliver/actions/permissions/fork-pr-contributor-approval
# set
gh api -X PUT repos/waliasanchit007/keliver/actions/permissions/fork-pr-contributor-approval \
  -f approval_policy=all_external_contributors
```

GitHub's default is `first_time_contributors`, which only gates
someone's *first* PR — after one merged contribution their fork PRs run
automatically. That default is not sufficient here.

Stronger alternatives if contributor volume grows:

- Have no self-hosted runner registered on this repository: move CI to cloud
  runners entirely. This is the one change that removes the risk. Sending
  only `pull_request` jobs to the cloud in the workflow does not, because the
  pull request can change that line.

Also worth knowing: the runner machine holds your SSH keys, `gh` token,
signing setup, and unrelated work repositories. The blast radius of a
malicious PR is the whole machine, not just the checkout.

## What every workflow keeps to

`scripts/keliver-workflow-guard.sh` checks these on every pull request (the
`Docs` job):

- every action from outside this repository is pinned to a full commit hash,
  with its version in a comment (a tag can be moved, a commit cannot);
- every workflow has a `permissions:` block. Caches and artifacts need no
  extra right;
- text a caller typed (inputs, branch names) reaches a command through `env:`,
  never pasted into it;
- a job that reads a publishing secret runs in the `maven-central`
  environment ([`MAVEN_CENTRAL_SETUP.md`](./MAVEN_CENTRAL_SETUP.md));
- every Gradle wrapper names its distribution's `distributionSha256Sum` (from
  <https://gradle.org/release-checksums/>).

### Moving a pinned action

1. Look up the release's tag:
   `gh api repos/<owner>/<repo>/git/ref/tags/<tag>`.
2. If `object.type` is `commit`, `object.sha` is the hash. If it is `tag` (an
   annotated tag), ask `gh api repos/<owner>/<repo>/git/tags/<object.sha>`,
   and repeat until the type is `commit`.
3. Use the exact version (`v4.4.0`, not the moving `v4`), and read its release
   notes.
4. `bash scripts/keliver-workflow-pin.sh <owner>/<repo> <hash> <version>`
   rewrites every use.

## TLS-inspecting corporate proxies (Netskope / Zscaler)

If the runner machine sits behind a TLS-inspecting proxy, jobs fail
early with one of:

```
##[error]self-signed certificate in certificate chain
##[error]unable to get issuer certificate; if the root CA is installed locally, try running Node.js with --use-system-ca
```

`curl` and `git` keep working, which makes this confusing — they trust
the corporate CA through the macOS keychain. **Node and Java each ship
their own CA store and do not.** Every JS-based action (`checkout`,
`setup-java`, `setup-gradle`) is Node.

The two errors are different failures. The first means no corporate CA
is trusted at all. The second means you supplied a leaf/intermediate but
not the root that issued it — supply the **full chain**.

Fix by putting both in the runner's `.env`, which the runner injects
into every job, then restart the service:

```bash
# ~/actions-runner/.env
NODE_EXTRA_CA_CERTS=/path/to/full-ca-bundle.pem
JAVA_TOOL_OPTIONS=-Djavax.net.ssl.trustStore=/path/to/jssecacerts -Djavax.net.ssl.trustStorePassword=changeit
```

```bash
cd ~/actions-runner && ./svc.sh stop && ./svc.sh start
```

`NODE_EXTRA_CA_CERTS` *appends* to Node's built-in roots, so a bundle
that also contains the public roots is harmless. The Java setting is
needed separately because the JDK `setup-java` installs has a stock
`cacerts` with no corporate CA, so Gradle's dependency resolution
against Maven Central fails even after Node is fixed.

**A third place this bites, with a disguised error.** Any Kotlin/Wasm or
Kotlin/JS build shells out to `yarn` for its npm dependencies, and yarn
reports a TLS rejection as a *missing package*:

```
error Couldn't find package "@js-joda/core@3.2.0" required by "…" on the "npm" registry.
error Couldn't find package "format-util@^1.0.5" required by "…" on the "npm" registry.
```

Those packages exist. The real failure is `SELF_SIGNED_CERT_IN_CHAIN`,
and `NODE_EXTRA_CA_CERTS` fixes it. Confirm in one line:

```bash
node -e "require('https').get('https://registry.yarnpkg.com/format-util',r=>console.log(r.statusCode)).on('error',e=>console.log('ERR',e.code))"
# ERR SELF_SIGNED_CERT_IN_CHAIN   -> CA not trusted
# 200                             -> fine
```

This one is worth knowing about beyond CI: it hits **adopters** building
their own portal editor (`keliver-new-editor.sh` →
`wasmJsBrowserDistribution`) on any corporate network, and the error text
sends you hunting for a dependency problem that does not exist.

To confirm a bundle actually contains the whole chain:

```bash
openssl x509 -in <leaf>.pem -noout -subject -issuer   # note the issuer
# then check that issuer's subject also appears in the bundle
```
