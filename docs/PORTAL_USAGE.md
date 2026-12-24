# Keliver Portal — Usage Guide (contributors, inside this repository)

> **This guide is for work inside the Keliver repository.** It uses
> `scripts/keliver-dev.sh`, `portal-app-lib/` and the `:portal-*` Gradle
> modules, none of which exist in an app built with the
> `keliver-portal-tools` package. Adopters want
> [`PORTAL_ADOPTER_GUIDE.md`](PORTAL_ADOPTER_GUIDE.md), which is also what the
> packaged `get_guide` tool returns.

> **V2 update:** the portal is now **bidirectional** — the visual editor, any
> code editor, and AI agents all edit the same screen (one `UiDocument`, with
> the `.kt` file as the git-versioned source of truth). See
> `PORTAL_V2_COMPLETE.md` for the architecture. This guide covers the day-to-day
> workflow.

The portal's loop: **design a screen (in the browser, your IDE, or via an AI
agent) → see it live everywhere → publish it as compiled, signed Kotlin →
implement the data/logic behind the generated contract by hand.**

## Where the app lives (V2)

A portal project is a real Gradle project in git:

```
portal-app-lib/src/commonMain/kotlin/
├── screens/     main.kt          ← canonical, portal-editable (edit here OR in the portal — both sync)
│                Compiled_main.kt  ← generated source-digest stamp (M9 overlay catch-up; MS4-37); don't edit
│                capabilities.txt  ← host capabilities this app needs (e.g. HostSqlDriver@1)
├── logic/       MainPresenter.kt  ← hand-owned presenter → produces the screen's Bindings (Style B)
│                TapStore.kt        ← hand-owned data layer (schema + queries ship OTA)
└── components/  MenuRow.kt, …     ← project components (molecules)
portal-app-lib/src/jsMain/kotlin/
└── dev/keliver/portalpublished/PublishedEntry.kt  ← hand-owned: wires presenter → screen
```

**The round-trip boundary:** the portal owns `screens/*.kt` (layout + bindings +
`if`/`forEach`); engineers own `logic/` and `PublishedEntry.kt`. The portal
never touches the hand-owned files. Editing a screen in the portal produces a
**surgical git diff** in `screens/main.kt` — comments and any non-portal
(`RawCode`) constructs are preserved.

## Three ways to edit — all converge on the same document

1. **Portal UI** (`:8096`) — drag, tweak props, bind fields (`@`), wire actions,
   add `if`/`forEach` from the Logic palette, open a component to edit its
   insides. How the canvas, outline, State panel and component editing work:
   [`PORTAL_ADOPTER_GUIDE.md` → Working in the editor](PORTAL_ADOPTER_GUIDE.md#working-in-the-editor).
2. **Any code editor** — edit `screens/main.kt` directly; the file-watcher
   ingests it and the portal + devices update live (no portal restart).
3. **AI agent** — the `portal-mcp` stdio server exposes `get_catalog`,
   `get_document`, `apply_ops` (transactional, `dryRun` to validate),
   `find_usages`, etc. Every widget/prop is catalog-grounded.

## Try it with zero install (playground)

The editor deploys to GitHub Pages (`.github/workflows/pages.yml`). With no
portal-server reachable it enters **playground mode**: the full editor — 60+
widget palette, props/modifiers, bindings, Repeat mock rows, undo/redo, the
**</> Code** view (the screen as Kotlin; the playground's strip calls it
"Export Kotlin") — backed by a local in-browser document engine. Edits stay in the tab;
publish/devices/`.kt` sync need the real stack below.

## Start the stack

```bash
scripts/keliver-dev.sh            # portal-server + editor + live device bundle
scripts/keliver-dev.sh --android  # …and install + launch the Android host
```

Open **http://localhost:8096**. Ctrl-C stops everything. Everything you author
is saved into the app project (`portal-app-lib/src/commonMain/kotlin/screens/`).

**A development host on `/bundles/latest` and generated guests (MS4-32).** The dev loop's host takes the relay's
`/bundles/latest`. From the 0.5 line the production hosts are generated-only: a bundle that carries no `keliver.compose`
(a guest on the legacy schema) is refused, and a development host on the legacy route that is handed a generated guest
cannot render it. The failure is quiet: the host keeps showing the previous bundle it could load. So once a guest is
generated (built with `dev.keliver.compose-manifest`), use a 0.5 host for it, and when the screen "does not update", read
the host's log for `compose refused` before suspecting the build.

## Layout / styling / bindings → edit the SCREEN (portal or file — both sync)

Add widgets, tweak props, attach modifiers, bind props with **@**, wire events
to named actions, drop `if`/`forEach` from the Logic palette. Every edit lands
in `screens/main.kt` (surgically — comments preserved).

- **Web preview:** updates as you type.
- **Android / iOS dev device:** mirrors the active screen within ~1s — no
  rebuild, no publish (the interpreter overlay renders the live tree):
  ```bash
  ./gradlew :portal-device-guest:serveDevelopmentZipline &
  ./gradlew :portal-device-android:installDebug
  adb shell am start -n dev.keliver.portaldevice/dev.keliver.portaldevice.host.MainActivity
  ```

### Generated Compose ingest (MS4-29)

Screens and components that import generated Keliver Compose declarations are
read against the product catalog by default. Import routing is by generated
name; files that use only the legacy `dev.keliver.layout.compose` and
`dev.keliver.material.compose` APIs keep the legacy grammar. A generated call
outside the supported subset remains visible as RawCode with a reason; the
editor does not reinterpret or discard it.

The current subset includes generated widgets and modifiers, named arguments,
Compose palette values, and supported lambda slots. Imperative `for` loops
remain RawCode; `forEach` over a supported list is a Repeat. Slot lambdas that declare
any parameter, used or not (for example `Scaffold { innerPadding -> ... }`),
remain RawCode until a dedicated slot-parameter representation is specified. An
empty event lambda such as `onClick = {}` is also RawCode.

The checked same-source corpus also records constructs outside the current
subset, including `TopAppBar` color values and `LazyColumn` state values that
the value table does not read. Those calls remain RawCode with their exact
source and reason; they are not made editable by changing the samples.

The relay serves the generated catalog at `GET /compose-catalog`, alongside the
other gated relay routes: the editor metadata of **the app's own groups** (MS4-53), a
JSON array of `<group>.editor.json` documents, with the whole set in the
`X-Keliver-Compose-Groups` response header (exposed to a page on another loopback
port through `Access-Control-Expose-Headers`; a response without it comes from a relay
older than this route and serves every packaged group, so read "no header" as "every
group"). The set is `composeGroups` in
`keliver.portal.json`:

```json
"composeGroups": ["core", "coil", "values", "icons-core", "material3-pickers"]
```

Without the entry it is `core`, `coil`, `values` and `icons-core`, so an app whose hosts
do not ship the pickers group is not offered `TimeInput`. The hosts' scaffolders
(`keliver-new-production-host.sh`, `keliver-new-ios-host.sh`) write it from their
`--pickers` and `--overlays` flags when the file has none, and refuse to scaffold a host
that lacks a group the file names: scaffold every host of an app with the same flags.
`values`, `icons-core` and `icons-extended` carry no widget metadata, so they are accepted and
add nothing to the array (no scaffolder flag ships `icons-extended` yet, so the scaffolders
refuse a set that names it). An unknown name, a repeated one, or a set without `core` is
refused when the relay starts, naming the known groups; the scaffolders also refuse a set
without `core`.

`dev.keliver.portal.ComposeWidgetCatalog.parseCatalog` (published `portal-core`, common code)
reads that body as a `WidgetCatalog`: widget types `<guest fq>#<tag>`, modifiers `<name>#<tag>`
(a node's modifier keys `<i>:<name>#<tag>`), the Compose kinds mapped onto `PropKind` (`Dp`,
`TextUnit`, `Shape`, `Alignment`, `Arrangement`, `Icon`, and `Code` for the rest). The editor
does not consume it yet: MS4-30 wires the generated canvas and its inspector to it.

## Events, lists & input (P2)

Events accept exactly three shapes — anything else becomes `RawCode` on purpose:

```kotlin
onClick = { b.addNote() }              // zero-arg
onValueChange = { b.onDraftChange(it) } // the event's payload (TextField text, Slider value…)
onClick = { b.openNote(note.id) }       // item-scoped data, inside that item's forEach
```

The generated Bindings interface types these for you (`fun onDraftChange(value:
String)` — param types come from the widget schema). In the editor, each event
row has a small **arg** input (`it` or `item.field`); item-carrying args also
add the field to the item interface (`Note.id`).

**Repeat preview mock rows:** the preview renders **3 mock rows** per `forEach`
by default. In the State panel:

- the items field's mock (`notes`) sets the **row count** (`2` → two rows),
- an item field's mock (`note.title`) holds **per-row values**: `First|Second`
  (rows past the list clamp to the last; unmocked shows `{note.title} N`),
- a `Condition` field mocked `false` hides its branch in the preview (and
  shows its `else` branch, if any); a String field tested with `isEmpty()`/
  `isBlank()` is decided by its mock text.

The compiled device path always runs the real `forEach`/`if` — mocks are
preview-only.

## Data / logic → edit `logic/` (your hand-owned Kotlin)

`logic/MainPresenter.kt` produces the screen's `MainScreenBindings` (values +
action handlers); `logic/TapStore.kt` is the guest-owned data layer (schema +
queries — they ship OTA in the signed bundle; the host is just a SQL executor).
If a portal edit changes the contract (you bind a new field), the presenter
stops compiling until you add it — the round-trip boundary enforcing itself.

## Preview fidelity (M8)

Press **▶ Live** in the editor. The preview runs the **real logic** and
auto-substitutes a preview implementation per host capability
(`HostSqlDriver@1` → in-memory SQLite). The **Preview fidelity** panel shows
**Full** when every capability has a preview impl, or **Reduced** naming the
stubbed ones (Camera/BLE/…). The **State inspector** shows the live binding
values; **⚡ action** buttons fire wired actions.

Apps can also expose named preview personas through `AppPreviewEntry.personas`.
The app owns each persona's typed capability fixtures; the editor only remembers
the selected persona ID and reports its fixture state in **Preview fidelity**.
Changing persona while Live is active cold-starts the presenter or flow with a
fresh capability graph, so mutable fixture, SQL, and navigation state cannot
leak between personas. Apps that declare no personas keep the existing editor
UI and behavior.

What the canvas draws the way a phone does — and what it cannot (fonts, the
native chrome around the screen, frame size) — is in
[Editor canvas fidelity](EDITOR_FIDELITY.md), with the `screenWrapper` /
`hostWrapper` hooks that put the app's own theme around the canvas.

### Deterministic HTTP replay

Real presenters can take the portable `HostHttp` capability and keep endpoints
and DTOs in common app Kotlin. A persona selects an app-owned fixture set with
`PreviewPersona(httpFixtureSet = "field-researcher")`; during Live preview the
editor routes requests to the relay and shows the selected set, exchange count,
and any replay miss in **Preview fidelity**.

Configure the checked-in fixture directory relative to the app repository:

```json
"httpFixturesDir": "portal-fixtures/http"
```

Each `<id>.json` file contains `formatVersion`, `recordedAt`, optional
`expiresAt`, `matchHeaders`, request/response `entries`, and optional
`redactedKeys` (the `additionalSensitiveKeys` it was recorded with; absent
means none). Matching is exact over normalized method, relative path, sorted
query, selected lowercase headers, and body; the live request is redacted with
the built-in sensitive keys and `redactedKeys` first, so a recorded
`<redacted>` value matches. Duplicate requests replay in file order within one Live
session; only a final entry marked `reuse: true` can repeat.

An entry can hold what level 2 of the HTTP service carries
([`DEVICE_HOST.md`](DEVICE_HOST.md), "What HostHttp carries"): a request's or an
answer's bytes as `bodyBase64` in place of the text body, and
`repeatedQuery`/`repeatedHeaders` as `[{"name": "tag", "value": "a"}, …]`. How a
request was written does not matter for the match: `tag` in `query` and one `tag` in
`repeatedQuery` are the same request. An answer is given in the form the request
asked for (bytes or text), whichever the file holds. Bodies stay within 1 MiB here.

The relay validates fixture paths, sizes, expiry, forbidden auth/cookie headers,
and sensitive query/JSON keys. A miss returns 424 and never contacts a real
server. `GET /http-fixtures` exposes catalog metadata; `POST /http-replay` is
the preview/device replay transport. Stopping Live or changing persona creates a
fresh replay session.

Replay never has an outbound fallback. Secure capture is a separate, explicit
local workflow and is disabled by default. Add reviewed upstream IDs to
`keliver.portal.json`. `allowedOrigins` must name the editor's own origin, which
is matched exactly: `http://localhost:8096` for an app on the default port, and
otherwise the app's `editorPort` (by default its `port` + 19):

```json
"httpRecording": {
  "allowedOrigins": ["http://localhost:8096"],
  "fixtureTtlDays": 30,
  "additionalSensitiveKeys": ["customer_id"],
  "upstreams": {
    "profile-api": {
      "baseUrl": "https://api.example.com/v1/",
      "allowedMethods": ["GET", "POST"],
      "forwardHeaders": ["accept", "content-type"],
      "authEnv": "PROFILE_API_TOKEN",
      "authHeader": "Authorization",
      "authPrefix": "Bearer "
    }
  }
}
```

Start the relay with both the explicit gate and any configured auth:

```bash
PROFILE_API_TOKEN='…' PORTAL_HTTP_RECORD=1 scripts/keliver-dev.sh
```

Then use the local CLI. `start` returns an opaque session ID; `record` accepts a
JSON-encoded `HostHttpRequest`; `close` returns the candidate path, entry count,
revision, expiry, and whether a reviewed fixture already exists.

```bash
scripts/keliver-record-http.sh start profile-api field-researcher
scripts/keliver-record-http.sh record <session-id> /tmp/profile-request.json
scripts/keliver-record-http.sh close <session-id>
```

The token is read from the portal store and is neither printed nor passed in
the CLI process arguments. Recording accepts only loopback callers, exact
configured browser Origins, server-owned HTTPS targets, and public DNS results.
It disables redirects/proxies/cookies/retries, injects auth only inside the
relay, bounds bodies and headers, and redacts before returning, hashing,
auditing, or writing. A form body (`application/x-www-form-urlencoded`, or a
body shaped like `k=v&…`) is never redacted, so recording refuses one whose keys
include a sensitive one (422 `form_body_with_sensitive_key`), and a fixture file
whose request holds one does not load. Bytes have no keys to redact either, so
recording refuses a request that sends or asks for them (422 `bytes_not_recorded`):
write such an entry by hand, with a sample file's Base64.

The result stays under `<httpFixturesDir>/.candidates/`. Inspect it carefully,
then copy it to `<httpFixturesDir>/<fixture-set>.json` as an ordinary reviewed
git change. No recording endpoint promotes a candidate, and the default relay
continues to have no outbound behavior.

## Ship it (Publish)

Hit **Publish** (or `curl -X POST localhost:8077/publish`). This compiles the
**canonical project as-is** (`screens/` + your `logic/`), **Ed25519-signs** the
manifest, and stores a versioned bundle with its required capabilities. Prod
devices resolve the newest **compatible** bundle at launch (widget-protocol +
host-capability gated) and verify the signature:

```bash
adb shell am start -n dev.keliver.portaldevice/dev.keliver.portaldevice.host.MainActivity --es mode prod
```

The response shows the last 30 lines of the build. The whole Gradle output of
every publish, failed or not, is saved under the store in
`publish-logs/publish-v<N>-<millis>.log` (owner-readable, never served; the
newest 20 are kept), and the response names that file.

Each publish reads `keliver.portal.json` again and uses its `publishTask` and
`publishOutput` as they are now, so switching the bundle task needs no relay
restart. A file that does not parse or fails validation, or that was there at
start and is gone, refuses the publish. Other settings are
read at start only; the publish response names any that changed since.

## Project config & scaffolding (separability groundwork)

`keliver.portal.json` at the repo root tells the portal-server everything about
the app repo it serves: `port`, `screensDir`, `componentsDir`, `flowsDir`,
`logicDirs`, `publishTask`, `publishOutput`, `store`, `previewBuildTask`,
`previewDist`, `previewServeDir`, `httpFixturesDir`, optional `httpRecording`,
`appRuntime`, optional `tokensDirs` (extra design-token directories), and
optional `previewAssetHosts` (image hosts the canvas loads through the relay;
see [Editor canvas fidelity](EDITOR_FIDELITY.md#images-through-the-relay-previewassethosts)),
and optional `compiledComponents` (`out`, `packageName`, `valName`,
`sameModule`: where the compiled-component preview adapters are generated; see
[`COMPILED_COMPONENT_PREVIEW.md`](COMPILED_COMPONENT_PREVIEW.md)).
Path fields default relative to `screensDir`, so the file can stay small.
**Unknown keys are ignored, not rejected:** a misspelled key (`componentDir`,
`publishtask`) is silently dropped and its default applies, so check spelling
when a setting seems to have no effect.
`PORTAL_REPO` can point one relay at an external app checkout.

Declare the app/device runtime target explicitly; the editor cannot infer it
reliably from Gradle catalogs, BOMs, or composite substitution:

```json
"appRuntime": {
  "keliverVersion": "0.4.1",
  "widgetVersion": 1
}
```

The **Preview fidelity** panel compares that declaration with the running
editor's build-embedded Keliver and widget versions in both mock and Live
modes. It distinguishes an exact match, Keliver-version skew, widget-protocol
mismatch, and undeclared metadata. `GET /runtime-metadata` exposes the relay
side of the handshake.

```bash
scripts/keliver-new-screen.sh Profile   # scaffolds screens/profile.kt + logic/ProfilePresenter.kt
scripts/keliver-new-component.sh MenuRow
scripts/keliver-new-component.sh --slot SectionCard
scripts/keliver-new-editor.sh MyApp     # consumer-owned real-presenter web editor
```

### A per-app editor on the 0.5 line

Run `keliver-new-editor.sh <AppName> [srcDir...]` from the app root; the app's
`appRuntime.keliverVersion` picks the line (set `KELIVER_VERSION` to override).
On the 0.5 line the editor is **generated-only**, like a 0.5 app: `editor/`
depends on `portal-editor`, `portal-preview`, `portal-compose-render`,
`portal-flow` and the guest module of each group in `keliver.portal.json`'s
`composeGroups` (none named: core, coil, values and icons-core; `values` and
`core` are always added), on Kotlin 2.4.21 and Compose 1.12.2 with the line's
Gradle. It has no legacy module (no `keliver-material-*`, `portal-render`,
`portal-legacy-catalog` or `portal-editor-legacy`), and `main()` is
`runPortalEditor(<App>Preview)` with no legacy argument. A `composeGroups`
entry the editor cannot draw is refused, and nothing is written. The 0.4 line's
editor is written exactly as before. `scripts/keliver-new-editor-selftest.sh`
covers both lines.

Fill `<App>Preview.screens` with the app's presenters as before. The canvas is
the generated one; a legacy-grammar screen opened in an editor with no legacy
canvas shows a notice instead of a drawing.

## Dev runtime (M9 overlay)

Dev devices run the **compiled** screen (real logic + data) by default. While
you're editing a screen, they show a **live interpreter overlay** (with a badge)
for instant feedback; once `serveDevelopmentZipline` recompiles the bundle, the
overlay auto-discards and the compiled screen returns (**versioned catch-up**).
Prod mode runs compiled Kotlin only and rejects tampered bundles
(`codeLoadFailed: checksum mismatch`).

## Project components (molecules)

Build reusable composables from keliver primitives under `components/` (a
sibling of `screens/`, or set `componentsDir` in keliver.portal.json). Their
Kotlin signature is the portal spec — screens call them, and the editor shows
them under **"Project components"** in the palette. See
`docs/SCREEN_ARCHITECTURE.md` §7 for the full model.

- Scaffold one: `scripts/keliver-new-component.sh MenuRow`
- Scaffold a container: `scripts/keliver-new-component.sh --slot SectionCard`
- Use it in a screen: `MenuRow(title = b.name, subtitle = "Account", onClick = { b.open("X") })`
- A container declares exactly one required `content: @Composable () -> Unit`,
  invokes `content()` exactly once inside a grammar container, and is used with
  a trailing lambda. Its children
  stay editable, selectable, draggable, exportable, and surgically writable.
- Edit the definition file → every instance's preview updates live (no reload).
  Or edit it in the editor: double-click an instance (or Enter, or **Edit
  component ↗**) to open the component; its edits go to its own file.
- Endpoint: `GET /components?project=<p>` returns each spec + body tree.
- Optional/defaulted, wrapperless, and multiple slots are not guessed: those
  definitions are **opaque** with a diagnostic. Any other non-grammar body is likewise opaque (renders on
  devices, previews as a placeholder).
- Layout stays editable: `margin = Margin(…)` on Row/Column/Box and the scoped
  layout modifiers (`Modifier.flex(1.0)`, `.margin(Margin(all = 4.dp))`,
  `.width(…)`, `.height(…)`, `.size(12.dp, 12.dp)`, `.grow`, `.shrink`,
  `.horizontalAlignment`, `.verticalAlignment`) are grammar. The modifier panel
  offers a scoped modifier only on a node whose parent is one of its scopes
  (Row/Column/Box — looking through `if`/`forEach`); a margin shows as its four
  sides, which cannot go below 0. Moving a node under a parent where one of
  its scoped modifiers means nothing (e.g. a `flex` node into a `StyledBox`)
  removes that modifier from the document — undo brings it back — so the
  saved file always compiles. Write `Margin(…)` with named arguments or
  positional values only (not both), and Dp values as `8.dp` or `Dp(8.0)`.
  Details: `docs/SCREEN_ARCHITECTURE.md` §7, "Layout is grammar".

## Design tokens

Constants your app already uses for colours, sizes and asset URLs are portal
grammar: `colorArgb = C.Ink`, `url = Assets.Logo`, `Modifier.background(C.White)`
keep a component transparent and a screen editable — no need to inline magic
numbers.

- Declare them as `const val` (or a `val` with a constant initializer) at top
  level or in a top-level `object`, in the screens or components dir, or in a
  directory listed under `tokensDirs` in keliver.portal.json. String values
  may be built from other constants (`"$BASE/logo.png"`, `"a" + B`).
- The canvas renders the resolved value; the saved file keeps the reference.
- A prop bound to a token shows a chip in the property panel (`◆ C.Ink`, a
  swatch for colours, the value). **◆** on a Color/Int/Text/Double/Bool row
  opens a searchable list of the tokens that fit it; choosing one writes the
  reference (and adds its `import` when the file lacks it). **detach**
  replaces the reference with its literal value. **@** (bind) is unchanged.
- A token fits only a prop of exactly its type — never a Dp, Float, enum or
  Long. `private` constants are evaluated but never offered (a screen's own
  private top-level constant is still recognized, and survives duplicate,
  paste and undo in that screen). A reference is a
  token only where Kotlin would bind it to that constant: a parameter, lambda
  parameter (a list item variable) or local of the same name, an aliased
  import, or a same-package declaration of the name keeps it RawCode.
- The relay refuses a token that would mean something else in the target file
  (the file imports a different `C`, or importing it would change what an
  existing `C.…` means) — pick another or fix the imports.
- `tokensDirs` entries may be repo-relative or absolute; a missing one is
  skipped (the relay never creates it).
- An editor built before this release is served the literal values (it does
  not ask with `tokens=1`): it still renders and edits, without chips.
- Change a constant and the canvas follows; delete it (or change its type) and
  the call that used it becomes RawCode until you fix the reference.
- Endpoint: `GET /tokens?project=<p>`; agents: the MCP `list_tokens` tool.
  Details: `docs/SCREEN_ARCHITECTURE.md` §7, "Design tokens are grammar".

## Named states

A screen file may declare named states (`dev.keliver.nav`, 0.5.0): a typed route
plus the name of an HTTP fixture set.

```kotlin
@ScreenState("review")
fun review() = NamedState(route = ItemDetail(id = "sample"), fixtures = "review")
```

- The name and `fixtures` must be plain string literals; the body is one
  `NamedState(...)` call (expression body or a single `return`); the function
  is top-level, takes no parameters, receiver or type parameters, is neither
  `private`, `suspend` nor `@Composable`, declares no return type but
  `NamedState` (or none), and carries no annotation but `@Suppress`, `@OptIn`,
  `@JvmName`, `@JsName` and `@Throws` — any other might ask its callers to opt
  in (to use an opt-in API inside the function, opt in there with `@OptIn`).
  The generated registry calls it from another file, outside composition;
  `internal` is fine. Anything else — a state declared inside an object, a
  class or another function included — is listed under `problems` with the
  reason, not as a state, and never skipped silently.
- `@ScreenState` and `NamedState` are recognized by what the file's imports bind
  them to: `import dev.keliver.nav.ScreenState` (or an alias of it, or
  `import dev.keliver.nav.*`), or written out in full
  (`@dev.keliver.nav.ScreenState(…)`, `dev.keliver.nav.NamedState(…)`). A
  `@ScreenState` imported from another package is someone else's annotation and
  is ignored; one that no import binds is reported.
- State functions are not `@Composable`, so they cost the screen no RawCode and
  write-back never touches them. Routes are edited in Kotlin (D8).
- Endpoint: `GET /states?project=<p>&screen=<s>` (one screen; 404 for an unknown
  screen) or `GET /states?project=<p>` (every screen that declares states or
  has problems). `project` defaults to `default`; any method but GET is 405.
  Each state: `name`, `function`, `route` (source text), `routeType`, `fixtures`.
- A screen that exists only as a store draft — created in the editor, with no
  `.kt` in the screens directory yet — is a known screen, so `?screen=` answers
  200 with `"states": []` and no problems, not 404. Its states appear once its
  `.kt` exists.
- The relay keeps each screen file's parse until the file's modification time or
  size changes, so a request re-reads only the screens edited since the last one.
- Previewing a state is meant to use `fixtures` as the persona's
  `httpFixtureSet` (D7: only `HostHttp` is substituted). Planned, not built yet:
  the editor's state list and preview, and opening a state from a link on a
  debug device (ED3) or in the browser (CAP6).

### The generated registry (MS4-28)

Guest code is Kotlin/JS, which can't find annotations at run time, so a device,
the editor or a test finds an app's states through a **generated registry**:
`dev.keliver.nav.ScreenStateRegistry` (experimental:
`@OptIn(ExperimentalKeliverNavScreenStateApi::class)`), written as ordinary Kotlin
from the same screen files with the same reader as `GET /states`, so the two
list the same states, in the same order, with the same problems.

```json
"screenStateRegistry": {
  "out": "shared/src/commonMain/kotlin/app/generated/AppScreenStates.kt",
  "packageName": "app.generated",
  "valName": "AppScreenStates"
}
```

- `out` is relative to the app, in the module that compiles the screens (so an
  `internal` state function can be called), and outside every directory the
  relay watches (screens, components, flows, tokens, logic: a write there would
  start another preview build). `packageName` is required. The relay rewrites
  the file before each preview build, only when its text changes; a file it did
  not write is never overwritten. A screen file it cannot read is listed under
  the screen's problems (`cannot read …`), as in `GET /states`. Without a
  `previewBuildTask` the relay never builds, so it never writes the file, and
  says so at startup: run the command below yourself.
- `ScreenStateRegistryKt <app-dir> --check` (portal-relay's main class; in this
  repository: `./gradlew :portal-relay:screenStateRegistry -Pcheck [-PappDir=…]`)
  fails when the checked-in file is stale; without `--check` it writes the file.
  CI checks `keliver-screen-states-fixture`'s.
- Each entry has the fields `GET /states` shows (`screen`, `name`, `function`,
  `routeSource` — `/states`' `route` text — `routeType`, `fixtures`) and a
  `state()` that runs the state function. A host opens a state with
  `registry.open(screen, name, fixtureSets)`. `fixtureSets` are the sets the
  host can replay: pass only valid, unexpired ones, or `open` succeeds and the
  replay fails later. On a debug host, from its `DebugHttpReplay`:
  `replay.catalog().filter { it.valid && !it.expired }.map { it.id }`.
- Every failure to open is a `ScreenStateException` (sealed; each names the
  `screen` and `state`): `UnknownScreenStateException` for a state the registry
  lacks, `MissingScreenStateFixturesException` when `fixtureSets` lacks the
  state's set, and `StaleScreenStateRegistryException` when the state function
  now names another fixture set than the registry (regenerate it) — all before
  any presenter runs. Then the host binds `HostHttp` to a replay of
  `NamedState.fixtures` and starts the app at `NamedState.route`, as
  `keliver-screen-states-fixture`'s `OpenScreenStatesTest` does.

## Conditions and conditional values

A value or a block chosen by a field is portal grammar — in a component by its
parameters, in a screen by its bindings:

```kotlin
StyledText(text = title, colorArgb = if (b.selected) C.Ink else C.Muted)
Icon(name = if (b.open) "KeyboardArrowUp" else "KeyboardArrowDown")
StyledText(text = "x", modifier = Modifier.margin(Margin(top = if (b.raised) 8.dp else 0.dp)))
Button(text = "Go", onClick = if (b.enabled) b::tap else null)
if (!b.hidden) { … } else { … }
if (b.subtitle.isNotEmpty()) { … }
```

- Conditions: `x`, `!x`, `x.isEmpty()`/`isNotEmpty()`, `x.isBlank()`/
  `isNotBlank()`; in a component also `p == null`/`p != null` on a parameter
  declared nullable. K6: `x == <value>`/`x != <value>` (a String, Int or
  Boolean literal or design token, the field on the left, of the field's
  declared kind), and terms joined by `&&` only or `||` only
  (`if (b.kind == "card" && b.open)`). In a component body, a derived local
  `val active = enabled && !loading` is read as `active`/`!active`. Anything
  else (`count > 0`, `a && b || c`, parentheses, `else if`) stays RawCode —
  and an opaque component's diagnostic names the expression. The editor
  shows an equality or compound condition read-only and edits its branches.
- A conditional prop shows in the property panel as **if** `field` `test`
  **not** with a **then** and an **else** row, each edited like the prop
  itself (a token branch shows `◆ C.Ink` and can be detached; a binding shows
  its field). **keep then** replaces the conditional with its true branch. A
  conditional event edits each branch's action; an empty name is `null`.
- A `Condition` node's panel edits its `field`, `test` (`empty`/`blank`, or
  empty for a Boolean) and `negate`, and offers **+ else branch**; the else
  branch is an `Else` node in the outline (delete it to remove the branch).
- Edits write back surgically: only the changed condition or branch; adding or
  removing the else branch touches only the ` else { … }` text.
- The relay refuses an edit whose result could not compile (and says why): for
  example a `null` branch on a parameter not declared nullable, an `item.x`
  condition outside its Repeat, or a Boolean test on a field the screen uses
  as a list or text. Change the test before the field when switching a
  `Condition` from a Boolean field to a list/text one.
- In a screen, an action branch is a reference (`b::tap`) or parenthesized
  (`({ b.open("X") })`); a screen condition has no null test (its contract
  cannot declare a nullable field).
- A component's nullable function parameter is an optional event; a nullable
  content slot is reported as unsupported.
- An editor built before this release is served each conditional VALUE's true
  branch (it does not ask with `conditionals=1`). `Condition` nodes reach it
  unchanged: it previews them as a plain Boolean (ignoring `test`/`negate`)
  and shows an `Else` node as an unknown widget — upgrade the editor to edit
  them.
- Agents: the MCP op schema documents `PropValue.Conditional`.
  Details: `docs/SCREEN_ARCHITECTURE.md` §7, "Conditions are grammar".

## String templates and lists with references

Text built from bindings, parameters and design tokens, and lists of tokens,
are portal grammar (K4):

```kotlin
StyledText(text = "Rating: ${b.rating}/${C.MaxStars}")
StyledText(text = "${b.count} items")
MenuRow(title = "Hi ${b.name}", subtitle = ", ${b.city}")
StyledBox(gradientColorsArgb = listOf(C.Start, C.End))
AnimatedBorder(colorsArgb = listOf(16777215, C.A, b.accent))
```

- A template's embedded expressions must each be a reference: a screen
  binding (`b.x`), an item field inside its Repeat (`item.x`), a component
  parameter (`$label` in a component body) or a design token of a String,
  Int or Boolean kind (`${C.Brand}`, `${C.Max}`). Anything else (`${a + b}`,
  `${x.uppercase()}`, `"""…"""`) keeps the call RawCode. A template fits a
  String prop or a component's String parameter (also as a conditional's
  branch).
- A list's elements are literals, tokens of the element kind (an Int token
  in a `List<Int>`, a String token in a `List<String>`) or bindings; a
  `Float` list stays literal-only, and a list is never conditional.
- In the property panel a template is one text field: literal text with its
  references in braces — `Rating: {rating}/{◆C.MaxStars}`, `{item.city}`;
  `{{` and `}}` are literal braces. **◆** inserts a token; **{}** on a text
  prop starts a template. A list is its elements: `16777215, #FF8800,
  ◆C.Start, @accent` for an Int list (`|`-separated for a String list), and
  **◆** adds a token element. In a String list a backslash takes the next
  character literally (`\@at` is the text `@at`, not a binding; `\◆`, `\|`,
  `\\`, `\"`), and an element in double quotes keeps its spaces (`" a "`;
  `""` is the empty text) — the panel writes every list so that it reads
  back as itself. Text that is not valid (an empty element between
  separators, a lone trailing `\`) is marked red (the tooltip says why) and
  is not sent. A list prop bound as a whole (`options = b.options`) keeps
  its binding field.
- The preview evaluates templates with the binding mocks (an unmocked one
  shows `{field}`) and token values.
- A template never reads a Double or a nullable value: the device (Kotlin/JS)
  prints `1.0` as `1` and a null as `null`, the preview (wasm) `1.0` and
  nothing, so no preview of one is faithful. A Double token, a component
  parameter declared `Double` or nullable, and a screen field declared
  `Double`/`Float`/nullable in the Bindings interface keep the call code
  (RawCode), the editor offers no Double token in a template, and the server
  refuses one. Format such a value in the presenter into a `String` field.
- So ingest must read the type: a screen field's in the Bindings interface
  the screen TAKES — the one its parameter's type names (`b: HomeBindings`,
  `b: HomeBindings?`, `b: @Ann HomeBindings`, `b: HB` with a same-file
  `typealias HB = HomeBindings`, `b: Outer.HomeBindings`; a name the file
  does not declare takes its only `…Bindings` interface), declared in the same file, with its supertypes
  declared there; never another `…Bindings` interface the file declares
  first — and an item field's in its item type when that is declared in the
  same file (`interface Row { val price: Double }` keeps `"${row.price}"`
  code). A type it cannot read is unknown and a template does not read it:
  a property without a type (`val x get() = 1.5`); and every field the
  interface does not declare in the file — inherited or brand new — when
  the screen has no Bindings parameter, its interface is not in the file,
  or the interface extends one declared in another file.
  `kotlin.Int` etc. are fine. An item type in another file is not read
  (such an item field still reads as grammar).
- **The rule for edits:** the editor (and an agent) cannot place a
  template reading such a field. The edit is refused when you make it —
  "the screen's Bindings type for `title` is not readable here (…); bind it
  directly or make this change in code" — because the file would not read
  back as the template, and a change refused at write-back blocks every
  later edit of the screen until it is undone. Bind the field directly
  (`text = b.title`), declare it in the screen's own interface in the same
  file, or make the change in code. A NEW field of an interface read whole
  is fine: write-back declares it (`val fresh: String`). The document's
  contract carries the reason as `unlistedFieldsUnknown` (absent = read
  whole). The same holds for a list item's field the item type declares
  `Double` or nullable (`row.price`): the relay plans the write-back of
  every edit when you make it, and refuses one the write would refuse.
- Write-back is surgical: editing one text segment or reference rewrites only
  it, and the author's `$x` / `${x}` spelling and escapes (`\n`, `\"`, `\$`,
  `${'$'}`) elsewhere in the string stay as written; editing one list
  element rewrites only that element. A token added inside a template or a
  list adds its import.
- A binding read only by a template is typed `String` in the derived
  contract (a field the Bindings interface already declares keeps its type:
  `String`, `Int`, `Long` or `Boolean`). A field a template or a list reads
  cannot also be tested as a Boolean, unless the Bindings interface declares
  it `Boolean`. A field a Repeat iterates is a list: a template, a list
  element or a text prop cannot read it whole.
- A mocked element of an Int list takes a decimal or a colour (`#RRGGBB`,
  `#AARRGGBB`); any other mock leaves the element out of the preview and
  the device push (an unmocked or blank one is 0).
- An editor built before this release is served a template's text (bindings
  as `{field}`) and a list's resolved values (it does not ask with
  `templates=1` / `lists=1`); its edits to other props leave both in the file.
- Agents: the MCP op schema documents `PropValue.Template` and
  `PropValue.ListOf`. Details: `docs/SCREEN_ARCHITECTURE.md` §7, "Templates
  and lists are grammar".

### Int arithmetic and Ints as Dps (K7)

```kotlin
StyledBox(cornerRadiusDp = b.size / 2, widthDp = b.columns * 48 + 8) { … }
StyledText(text = "x", fontSize = b.size * 2 / 5)
Spacer(height = Dp(b.gap.toDouble()))   // or (b.gap + 4).dp
// in a component body
val half = size / 2
```

- An Int prop (or a component's Int parameter, or a conditional's branch on
  one) takes an expression of Int literals, Int design tokens and Int
  bindings/parameters under `+ - * / %` and parentheses — Kotlin's
  precedence, Kotlin's 32-bit arithmetic (overflow wraps, `/` truncates
  toward zero). `/` and `%` divide only by a non-zero Int literal. A Dp prop
  (`Spacer` width/height) takes `x.dp` or `Dp(x.toDouble())` of such an
  expression or of one Int reference. A component body may derive an Int
  once (`val half = size / 2`): it is inlined where it is read.
- Not grammar (stays RawCode, the component opaque, with a reason): an
  expression of literals only (`4 * 2` — write `8`), division by anything
  but a literal, `-x` on a reference (write `0 - x`), calls (`maxOf`),
  Long/Double/Float/nullable operands, String `+`, a comment inside,
  arithmetic in a modifier argument or a Margin side, `x.uppercase()` /
  `x.lowercase()` (the device's JS engine maps case with its own tables).
- The property panel shows an expression read-only as its source; **= value**
  replaces it with what it computes now, **@** with a binding. Edit its shape
  in code. Write-back rewrites only the operands that changed (parentheses
  and spacing kept); a token operand adds its import.
- The preview computes an expression from its operands' values (a binding's
  mock read as a decimal); with an unmocked operand it is unknown and the
  prop shows the widget's default, as an unmocked binding does.
- A field an operand reads is an `Int` in the derived contract. The relay
  refuses an operand on a field the screen declares or reads as another type
  (a String, a Boolean test, a list), and on a field whose type the screen's
  file does not show unless the screen already reads it as an Int there.
- An editor built before this release (no `arithmetic=1`) is served the
  literal an expression computes from literals and tokens; a prop whose
  expression reads a binding is left out of what it is served (it shows the
  default). Its edits to other props leave the expression in the file.
- Agents: the MCP op schema documents `PropValue.Arith` and
  `PropValue.IntDp`. Details: `docs/SCREEN_ARCHITECTURE.md` §7, "Int
  arithmetic and Ints as Dps are grammar".

## Live-presenter preview (P3-12)

Press **▶ Live** on a screen whose project registered an `AppPreviewEntry`: the
REAL presenter runs in the browser against preview capabilities (SQL =
in-memory). Edit `logic/*.kt` → the relay rebuilds the preview binary
(debounced, single-flight) and the editor auto-reloads preserving your
project/screen/selection; a FAILED build keeps the last-known-good preview and
shows the error in the topbar chip. Config: `logicDirs`, `previewBuildTask`,
`previewDist`, `previewServeDir` in keliver.portal.json. See
SCREEN_ARCHITECTURE §8 for the entry-point contract.

The relay validates the generated `index.html`, JavaScript, and Wasm before
promotion. If Gradle reports success but the webpack distribution is absent or
incomplete, it retries once with `--rerun-tasks`; an incomplete retry is a
failed build and the last-known-good editor remains served.

## Flow authoring and preview (#13)

Declare app flows with the `portal-flow` `flow {}` DSL under `flows/` (or
`flowsDir`). The relay recognizes the declaration and derives graph edges from
the recognized screen actions. In the editor, choose a flow and press **▶ Live**
to walk it through real presenters; its back stack and flow-lifetime state stay
alive across screen changes. The graph overlay opens any screen, and each node's
▶ action starts the live flow from that node.
