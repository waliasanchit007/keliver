# keliver — agent & engineer context

**What this is:** keliver (fork of Cash App Redwood, ns `dev.keliver`, Maven
Central `dev.keliver:*:0.5.0` since 2026-12-30; 0.4.1 before) — write screens once in Kotlin, ship them OTA as
compiled signed Zipline bundles, render natively on Android/iOS/web, and edit
them visually in a web portal that round-trips to the .kt files in git.

**Read before working:**
- `docs/PLAN_2026-11.md` — **the plan of record for product direction** and the only direction document
  (from 2026-11-09, revised 2026-11-16: one over-the-air lane that must feel native, on Android and iOS;
  WS7's native-feel steps NF0–NF4 come first, PD10, confirmed by the owner 2026-11-16): what Keliver is for, the bar, the milestones and gates.
  Start here; `docs/DELIVERY_PLAN.md` keeps the delivery record.
  `docs/DECISIONS.md` still binds: the plan names (its section 4) the decisions it proposes to amend.
- `docs/DELIVERY_PLAN.md` — **the plan of record for delivery work** (iOS host, publishing, distribution,
  rollout controls). Read it first in any session touching hosts, publishing or releases; update its Status
  table and Next action before stopping.
- `docs/DECISIONS.md` — finalized architecture decisions (D1–D15). Don't relitigate.
- `docs/ROADMAP.md` — the backlog with evidence; PLAN_2026-11.md's milestones order it.
- `docs/SCREEN_ARCHITECTURE.md` — Style B (Screen/Presenter/Bindings) in detail.
- `docs/PORTAL_USAGE.md`, `docs/KNOWN_BUGS.md`.
- `docs/COMPATIBILITY_RULES.md` — what may never change on the wire after 0.5.0; read it before changing a schema,
  lock or protocol. `docs/BRIDGES_HOWTO.md` — how an app calls its own native code.
- Reference adoption: **there is currently no external adopter.** The first adopter app
  (the app every historical adopter gate below was recorded against) was lost
  with the previous machine and was never pushed. Treat those gates as evidence
  that the path worked, not as something you can re-run. Two runnable references
  exist today, and **both are dogfooding, not adoption**: the in-repo
  [`sample/`](sample) (Keliver's own widget schema, built from this checkout),
  and [`reference/inventory`](reference/inventory) — an app developed only from
  the PUBLISHED tools bundle and Maven Central, recreated by `bootstrap.sh` and
  checked on an emulator by `.github/workflows/reference-app.yml` and on an iOS
  simulator by `ios-host.yml`. Its production route is published-only
  when the workflow is run by hand: tools **0.3.18**'s own `bin/` scaffolders
  write the signing, the Android host and the iOS host, which build against
  Maven Central, and `keliver-publish` comes from the zip too. On a pull request
  the same harness scaffolds from this checkout's `scripts/` instead
  (`KELIVER_SCAFFOLD_FROM=repo`, labelled in the results), because there the
  templates are the change under review. A third leg, `local-maven` (MS4-35,
  `reference/inventory/ci/local-maven`), publishes this checkout's LIBRARIES into
  a disposable local Maven repository and builds the app, its Android host and
  its iOS host against them (with this checkout's scaffolders, publish wiring and
  relay; P1–P7 only for now). It runs on pull requests that touch the harness or
  the route's own files (the workflows' paths; a library-only pull request does
  NOT trigger it), nightly on main, and by hand (`gh workflow run
  reference-app.yml --ref <branch> -f libraries=local-maven`, and the same for
  `ios-host.yml`). A reviewer of a library pull request that changes host-facing
  behaviour dispatches it. Either way the CI harness (`ci/`, the
  isolation guard) and the app's recorded overlay files (`hand-edits.diff`) are
  this checkout's. What it proved and
  what the route still costs an adopter: [`docs/REFERENCE_APP.md`](docs/REFERENCE_APP.md).

**Environment:** `JAVA_HOME=$(/usr/libexec/java_home -v 17)` for every gradle
command. `gh` resolves to upstream cashapp/redwood — use
`GH_REPO=waliasanchit007/keliver`. `ci.yml` has two builds: `linux-build` (`ubuntu-latest`, everything that is not Apple, also on drafts, in
three parallel parts `publish`, `generator`, `tests`, summed up by the job "Build (Linux: JVM, Android, JS, wasm, guards)") and `build` ("Build (iOS: Apple compiles, links,
simulator tests)", hosted macOS via repo variable `CI_RUNNER=macos-latest`, skipped on drafts; both must pass);
`ios-host.yml` runs on GitHub-hosted
`macos-15` (repo variable `IOS_RUNNER=macos-15`, set 2026-11-21, the self-hosted
runner `keliver-mac` being unreliable; fork PRs stay hosted; its relay uses :8478,
never the owner's :8077). `scripts/prepush.sh` runs the
local checks for what a branch changed. `scripts/keliver-ios-template-compile.sh`
compiles the iOS host templates' Kotlin for the simulator (0.5 and 0.4 lines) without an
Xcode build, about a minute warm; run it after any change to `scripts/templates/ios-host` or
`scripts/templates/production-host/src/line-*`; it does not see Swift, linking or `iosArm64`. `git-lfs` is required before cloning — `*.png` is LFS-tracked, and a
clone without it fails checkout partway.

**Key modules:** `keliver-material*` (76-widget lib + schema), `portal-relay`
(:8077 server — ingest/write-back/publish; needs `PORTAL_REPO=<app repo>` env),
`portal-ingest` (PSI recognizer/reconciler), `portal-core`/`portal-document`
(tree + ops engine; the widget catalog is an INPUT — `WidgetCatalog`, which
`UiDocument` carries and `collectContract` takes; neither holds a catalog of its own),
`portal-legacy-catalog` (legacy's generated `GeneratedCatalog.kt`/`GeneratedExporter.kt`
and `LegacyCatalog : WidgetCatalog`, package `dev.keliver.portal`; MS4-53 slice 1),
`portal-render` (legacy's RenderNode only), `portal-preview` (the preview contracts:
`AppPreviewEntry`, `PreviewBindings`, personas, flows, `CompiledComponent`; published),
`portal-compose-render` (published editor canvas for
Compose-shaped screens, `ComposeCanvas`; product groups only),
`portal-editor` (the
REUSABLE editor shell — `runPortalEditor(entry: AppPreviewEntry)`; draws the generated
canvas only; a consumer
app ships a per-app editor by depending on it + supplying its own AppPreviewEntry),
`portal-editor-legacy` (legacy's canvas for the shell, plugged in through
`LegacyEditorSupport`: `runPortalEditor(entry, flows, legacy = LegacyEditor)`; MS4-53 slice 3a),
`web-spike` (Keliver's OWN thin editor executable = shell + legacy canvas + AppLibPreview → :8096),
`portal-schema-codegen` (schemas → catalog/exporter into `portal-legacy-catalog`, RenderNode
into `portal-render`; `portal-core` holds no generated file — regenerate when
schemas change, CI has a staleness guard).

**Dev loop (current):** relay `PORTAL_REPO=$PWD ./gradlew :portal-relay:run`
(:8077; boot-scans screens+components, watches logic/, debounce-rebuilds the
preview editor and promotes ON SUCCESS to `build/portal-editor-live`). Serve
the editor with `python3 -m http.server --bind 127.0.0.1 8096` FROM `build/portal-editor-live`
(the promoted last-known-good — NOT web-spike/build/dist directly; serving
from the wrong dir = white screen, app .wasm 404s). `GET /preview-build` =
build status. Config paths in keliver.portal.json point at
portal-app-lib/src/commonMain (js+wasm since P3-12). **Cache trap:** the editor
loader `web-spike.js` keeps one filename, and it carries the hash of the wasm it
loads. The relay's promote() stamps `?v=<millis>` onto the script reference so a
browser fetches the new loader. If a fix seems not to work after a rebuild,
hard-reload (or bump the `?v=` in build/portal-editor-live/index.html) and check
in the browser's network requests that the new hashed .wasm loaded.

**Session-earned gotchas:** a new schema widget/modifier MUST also be listed in
the @Schema members annotation or codegen silently ignores it; Zipline has no
wasm target — guest presenters must take capability interfaces (e.g. sqldelight
SqlDriver, which HAS wasm since 2.x), Zipline adapters live at the device edge;
PSI tree mutation is fragile at brace anchors — prefer offset-based string
surgery from one parse (see ContractWriteBack); generated-file behavior changes
go through portal-schema-codegen + generatePortalCode + its tests.

**Spotless: never `--rerun-tasks`.** With it, Spotless's incremental task checks no files once a
previous run left output in `build/spotless-clean` (any failed run does), so the check alternates
fail/pass and PASSES on code CI rejects (the three 2026-11-29 breaks: #339, #345, #354). The build
plugin now refuses `spotless*` under `--rerun-tasks`, and so `check` and `build`, which run
them; run plain `spotlessCheck` (a plain run fails every time, verified).
A second hole, closed 2026-12-05: with ktlint's code style left implicit, a fresh JVM (`--no-daemon`, every
CI run) passed a `&&` chain that a warm daemon rejected (#377 passed, then main failed). The plugin now names
`ktlint_code_style`; a local check that must match CI runs `spotlessCheck --no-daemon` too.
That was not the whole cause (2026-12-12, #420): left unset, ktlint's `condition-wrapping` rule ran in some
fresh JVMs and not in others, so the same file passed and failed alternately, locally and on CI (runs
with `--no-daemon --no-build-cache` and fresh build directories). The plugin now disables it by name. A rule whose verdict matters is named
in the plugin's `editorConfigOverride`, never left to ktlint's default.

**Gates before "done":** `apiCheck` + affected module tests + (portal changes)
ingest round-trip on a real screen + (widget changes) device render. The
universal screen bar is D14 in DECISIONS.md: compile → 0 RawCode ingest → device
screenshot → surgical write-back round-trip.

**Releases — three independent lines. Do not bump one to name another.**

*Libraries* (Maven Central + GitHub Packages): bump `KELIVER_VERSION` in
RedwoodBuildPlugin.kt, tag `vX.Y.Z`, `gh workflow run
publish-maven-central.yml -f ref=vX.Y.Z -f confirm_version=X.Y.Z` (guards tag==const). `v*` also fires
publish.yml. Pre-gate locally: `publishToMavenLocal -PkeliverVersion=X.Y.Z
-DRELEASE_SIGNING_ENABLED=false` + `apiCheck` (and `apiCheck -PkeliverLegacy` for the legacy dumps).
Current published libraries: **0.5.0** (2026-12-30, tag `v0.5.0` → `bbac114c4`), signed with the release key
`BF82F1CAD46CE454` (made 2026-12-30). The upload job runs in the protected `maven-central` environment (the owner
approves it, only from `main`) and the owner presses Publish on the Central Portal; release tags are admin-only (a ruleset).
`keliver-material-*`, `portal-render`, `portal-legacy-catalog` and `portal-editor-legacy` publish only with
`-PkeliverLegacy` (Q17; neither Central workflow passes it; the local-maven reference route does).

*Tools bundle* (`keliver-portal-tools-X.Y.Z.zip`, a GitHub release asset): bump
`build-support/portal-tools.version`, tag **`portal-tools-vX.Y.Z`**. That tag
fires portal-tools.yml only — it does not match the `v*` pattern publish.yml
listens on, so a tools release cannot publish a library. The workflow guards
tag==file and builds the exact tagged commit; the zip carries `VERSION.json`
with the tools version, source commit and the Maven dependency version its
scaffolders wire in.

**portal-tools.yml does NOT publish** — every job is read-only, so no run of it
can create a release or attach an asset. The build is not byte-reproducible, so
the asset is attached **by hand from the named retained artifact that was
verified**, never from a rebuild at the tag. Full procedure, including checking
what an older tagged commit's workflow would do:
[`docs/PORTAL_TOOLS_RELEASE.md`](docs/PORTAL_TOOLS_RELEASE.md). Current
PUBLISHED release: tools **0.3.19** (Maven dependency **0.5.0** for new apps;
scaffolders follow an app's `appRuntime.keliverVersion`), released TODO(release)
from TODO(release): the first release on the 0.5 line. Its identities and how the
stored asset was checked are in
[`docs/RELEASE_NOTES_TOOLS_0.3.19.md`](docs/RELEASE_NOTES_TOOLS_0.3.19.md).
An app on 0.4.x keeps tools **0.3.18** (`878311ae`): 0.3.19's development device
host does not run it.
0.3.17 (`7ea8940c`), 0.3.16 (`65346c63`), 0.3.15 (`3dc039f5`), 0.3.14 (`58851db2`), 0.3.13 (`a5ab6e2b`), 0.3.12 (`8139a55b`), 0.3.11 (`ebbb24c9`), 0.3.10 (`78bcfa0a`), 0.3.9 (`6069da99`), 0.3.8 (`731ebfce`), 0.3.7 (`aaa03478`), 0.3.6 (`d52e2eca`), 0.3.5 (`b5615637`) and 0.3.4 stay published and unchanged. A tools tag push DOES run portal-tools.yml's
read-only rebuild; that is expected, and its artifact is never attached.

Pre-gate locally: `scripts/build-portal-tools.sh`, then
`scripts/keliver-adopter-acceptance.sh <parent> <zip>` **and**
`scripts/keliver-acceptance-identity-check.sh <parent> <zip>` (U21: the
acceptance must refuse a portal it did not start). With a device or emulator,
`scripts/keliver-device-verify.sh <zip> <work> <evidence>` (U22: the bundled
host must refuse production mode).

*Zipline fork* (`dev.keliver.zipline:<upstream name>:<RELEASE_VERSION>` on Maven
Central, NF2's QuickJS 2026 engine; the version is `RELEASE_VERSION` in
`zipline-fork/zipline-fork/apply.sh`, e.g.
`1.28.0-keliver.3`, the current release, which hardens the engine against a hostile or broken guest; `.1` and `.2` stay published): tag **`zipline-fork-vX`** on `main` (matches neither `v*`
nor `portal-tools-v*`), then dispatch `zipline-fork.yml` from `main` with the
tag, `publish` ticked and the version typed out. It uploads in **review mode**:
nothing is released until someone compares the Portal's deployment with the
run's `zipline-fork-sha1-<tag>` artifact (the uploaded bundle's sha1 manifest,
with the bundle) and presses Publish; Drop it unless every job is green, and
whenever the upload step failed. Procedure: the fork's README, "Publishing the
fork". **Keliver is on `.3`.** **Published 2026-12-28:** `dev.keliver.zipline:*:1.28.0-keliver.3` (run
52286901437, tag `zipline-fork-v1.28.0-keliver.3` at `a48268dcc`); all 622 files on Maven Central matched the run's sha1
manifest. **Published 2026-11-29:** `dev.keliver.zipline:*:1.28.0-keliver.2` (run
46167539682, tag `zipline-fork-v1.28.0-keliver.2`; `libquickjs.so` without debug information, 1.1–1.6 MB
less per ABI); the maintainer checked all 622 files on Maven Central against the run's sha1 manifest.
`.1` was published 2026-11-24 (run 45176623004; all 311 artifacts and 311
signatures matched the SHA1SUMS manifest, recorded in `docs/DELIVERY_PLAN.md`'s 2026-11-24 entry).

**Store identity** is a contract with one authority (`PortalConfig.storeDir()`)
and one shell mirror (`scripts/keliver-store-path.sh`), written down in
[`docs/STORE_IDENTITY.md`](docs/STORE_IDENTITY.md). An app is bound to its store
by a pointer in `<app>/.gradle/keliver-store-path` and an `owner` marker in the
store; a path mismatch is REFUSED and `scripts/keliver-store-recover.sh` is the
only supported rebinding. Never derive a store path anywhere else — the third
copy of the rules had already drifted. Checks:
`scripts/keliver-store-identity-repro.sh <parent>` (U23/U24/U25.1) and
`scripts/keliver-store-recovery-check.sh <parent>` (relocation outcomes, through
the packaged commands).
