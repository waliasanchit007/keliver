# Keliver

Server-driven UI for Compose Multiplatform. Render Kotlin Compose UI on
Android and iOS from JavaScript bundles delivered over the network —
ship UI updates without an app-store release.

**▶ Try it in your browser, zero install: [the Keliver Portal playground](http://keliver.me/keliver/)** —
the visual editor with a live canvas, 60+ widgets, data bindings with mock
previews, and one-click **Export Kotlin** (the output is real code).

> **Status: public on Maven Central — `0.4.1`.** Add `mavenCentral()` and
> depend on `dev.keliver:keliver-host:0.4.1` (host) /
> `dev.keliver:keliver-guest:0.4.1` (guest) — no GitHub PAT, no extra repo.
> `keliver-material` is a widget library named after Material 3 (76 widgets —
> see [`docs/WIDGET_PARITY.md`](./docs/WIDGET_PARITY.md) for how close its
> parameters are to Compose's) so you build
> server-driven screens without authoring a schema. `0.3.0` adds Icon +
> ListItem, DropdownMenu/SegmentedButtonRow in the portal, and publishes
> `dev.keliver:portal-sql` (the SDUI data layer). Start a new app in seconds
> with **keliver-init** (below). Pre-`1.0`, API may still evolve; the wire
> format is stable within a line.
>
> **The paragraph above, the code below and `keliver-material` are the 0.4 line. New apps are on
> 0.5.0**, which is on Maven Central and is written in Jetpack Compose's own API: start at the
> [0.5 quick start](docs/QUICKSTART_0.5.md), and see
> [moving a Compose screen](docs/MOVING_A_COMPOSE_SCREEN.md). An app on 0.4.x keeps
> [tools 0.3.18](https://github.com/waliasanchit007/keliver/releases/tag/portal-tools-v0.3.18):
> the development device host in tools 0.3.19 does not run it.
> 0.5.0 needs `google()` beside `mavenCentral()`: some of its AndroidX dependencies are only in Google's repository.

---

## What it is

Keliver is a [Cash App Redwood](https://github.com/cashapp/redwood) fork.
Upstream Redwood is great but is no longer being actively developed by
Cash App. Keliver picks up the foundation — `redwood-runtime`,
`redwood-compose`, `redwood-treehouse`, `redwood-treehouse-host`,
`redwood-treehouse-host-composeui` — and ships it under the `dev.keliver`
namespace with:

> Already running on upstream Redwood? See
> [`docs/MIGRATION_FROM_REDWOOD.md`](./docs/MIGRATION_FROM_REDWOOD.md)
> — the migration is mostly a scripted rename.


- **Production-hardening fixes** for the silent-failure shapes that hit
  every new integrator. See [`docs/KNOWN_BUGS.md`](./docs/KNOWN_BUGS.md)
  for the full list and each entry's status (fixed, worked around, or open).
- **A focused module set.** Upstream modules that Compose Multiplatform
  does not need (the View, UIView and DOM widgets, for example) are gone.
- **Continued maintenance.** Bugs surface by building real screens (the
  in-repo `sample/`, the `reference/inventory` app CI builds from the
  published tools, and a brownfield product proof inside two existing apps in
  2026-10) and get fixed; the changelog and `docs/KNOWN_BUGS.md` are honest
  about what's still broken. There is no external adopter yet.

## What it gives you

You write Kotlin Compose UI in a separate guest module. That code
compiles to JavaScript via Kotlin/JS and gets bundled into a
`.zipline` file. Your host app downloads the bundle at runtime,
executes it in [Zipline](https://github.com/cashapp/zipline) (a
QuickJS wrapper), and Keliver's protocol translates the guest's
widget tree into real Compose widgets on the host platform —
Android (Jetpack Compose), iOS (Compose Multiplatform), or anywhere
CMP runs.

The result: **change a screen, push a new bundle, every user has it
in seconds without an app-store cycle.**

A typical guest screen looks like normal Compose:

```kotlin
class QuotesScreen : Screen {
    @Composable override fun Content(navigator: Navigator) {
        val provider = HostQuotesProviderBridge.instance
        var quotes by remember { mutableStateOf<List<Quote>?>(null) }

        LaunchedEffect(provider) {
            quotes = provider?.getQuotes(filter = null) ?: emptyList()
        }

        Column(modifier = Modifier.fillMaxSize().padding(16, 16, 16, 16)) {
            Text("Select Quote", style = SchemaTextStyle.TitleLarge)
            LazyColumn {
                quotes.orEmpty().forEach { q ->
                    LazyItem { QuoteCard(q) }
                }
            }
        }
    }
}
```

The host wires services that the guest can call via Zipline RPC:

```kotlin
class QuotesAppSpec : TreehouseApp.Spec<SduiAppService>() {
    override val name = "quotes"
    override val manifestUrl = quotesManifestUrlFlow.asStateFlow()
    override val serializersModule = SduiSerializersModule

    private lateinit var quotesProvider: RealHostQuotesProvider
    private lateinit var quoteNavigator: RealHostQuoteNavigator

    override suspend fun bindServices(treehouseApp, zipline) {
        // bindWithTimeout turns the silent bind-hang failure shape into
        // an actionable timeout — see KNOWN_BUGS.md U1.
        bindWithTimeout {
            zipline.bind<HostConsole>("console", retain(AppHostConsole()))
        }

        requireSerializerOf<Quote>()  // bind-time pre-flight — KNOWN_BUGS U3.

        quotesProvider = RealHostQuotesProvider(
            source = quotesSource,
            scope = appScope,
            ziplineDispatcher = treehouseApp.dispatchers.zipline,
        )
        bindWithTimeout {
            zipline.bind<HostQuotesProvider>("quotes", quotesProvider)
        }

        quoteNavigator = RealHostQuoteNavigator(
            scope = appScope,
            uiDispatcher = treehouseApp.dispatchers.ui,  // KNOWN_BUGS U8.
            callback = onQuoteSelected,
        )
        zipline.bind<HostQuoteNavigator>("quote-nav", quoteNavigator)
    }

    override fun create(zipline: Zipline) = zipline.take<SduiAppService>("app")
}
```

## The Portal — screens are editable by everyone

Beyond the library, this repo ships the **Keliver Portal**: a visual editor,
any code editor, and AI agents all edit the **same screen document**, with the
`.kt` file in git as the source of truth.

```
        EDIT (any of)                          SHIP
 Portal UI  ─┐                          Publish → compile the canonical
 IDE / vim  ─┼─► one UiDocument ──►     Kotlin → Ed25519-sign → versioned,
 AI (MCP)   ─┘   (.kt in git = truth)   capability-gated bundle → devices
                     │                        verify the signature
        ┌────────────┼───────────────┐
   web preview   dev devices      surgical .kt write-back
   (mock rows,   (live overlay,   (comments survive edits)
    fidelity)     ~1s mirror)
```

- Edits in the browser become **surgical git diffs** in `screens/*.kt`; edits
  in your IDE appear live in the browser and on devices — no restart.
- Production ships **compiled, signed Kotlin** — the interpreter is a dev tool,
  never the shipping artifact.
- One command runs everything: `scripts/keliver-dev.sh`.

See [`docs/PORTAL_USAGE.md`](./docs/PORTAL_USAGE.md) (workflow) and
[`docs/PORTAL_V2_COMPLETE.md`](./docs/PORTAL_V2_COMPLETE.md) (architecture).
From 0.5.0 the editor reads a subset of Compose:
[what it shows, keeps as code or refuses](./docs/EDITOR_SUBSET.md).
The [playground](http://keliver.me/keliver/) is this editor running
serverlessly in wasm.

## When to use it

**Good fit:**
- Frequently-updated content surfaces (feeds, banners, festival cards)
- A/B-testable layouts where iteration speed matters
- Settings / info / FAQ pages where pixel-perfect native isn't required
- Experimental screens you don't want to ship via app-store cycles

**Less good fit:**
- Hero screens with brand-critical pixel-perfect UX
- Performance-sensitive surfaces (the Zipline indirection adds startup
  + per-frame overhead — measure for your case)
- Anything that needs platform APIs the schema doesn't expose
  (Bitmap manipulation, MediaStore, Camera, etc.) — these need an
  RPC service designed per capability

A typical app uses Keliver for a slice of its surface area, not the
whole app: the 2026-10 product proof replaced one web feature (13 screens)
inside two existing apps (`docs/ADOPTION_RETRO_2026-10.md`).

## Getting started

**New project in 60 seconds** (the [quick start](docs/QUICKSTART_0.5.md) has the rest).
Grab `keliver-portal-tools` from the
[tools 0.3.19 release](https://github.com/waliasanchit007/keliver/releases/tag/portal-tools-v0.3.19), unzip it,
then:

```bash
export PATH="$PWD/keliver-portal-tools-0.3.19/bin:$PATH"
keliver-init Acme && cd acme
./gradlew compileKotlinJs     # your screens, type-checked against Keliver 0.5.0
keliver-portal .              # visual editor + live preview → http://localhost:8096
```

`keliver-init` scaffolds a standalone project whose screens are real Kotlin
Compose against the published `dev.keliver:*` artifacts — no keliver checkout.
Or just poke the hosted playground: **http://keliver.me/keliver/**.

- **[docs/GETTING_STARTED.md](./docs/GETTING_STARTED.md)** — the short path: run
  the sample, then write your first screen, on Android + iOS.
- **[docs/IDE_SETUP.md](./docs/IDE_SETUP.md)** — screens are plain Kotlin
  against generated composables, so IntelliJ/Android Studio completion, param
  hints, and docs work exactly like native Compose (sources jars ship with
  every artifact).
- **[docs/SCREEN_ARCHITECTURE.md](./docs/SCREEN_ARCHITECTURE.md)** — how to
  structure an app: Repository → Presenter → Screen, API + database via host
  services, and the two presentation styles (with when to use each).
- **[docs/BRIDGES_HOWTO.md](./docs/BRIDGES_HOWTO.md)** — how a screen calls your
  app's own native code (share, deep links, pickers; 0.5.0).
- **[docs/USAGE.md](./docs/USAGE.md)** — the exhaustive reference: vendoring
  Keliver into a Compose Multiplatform host, the dev loop, and every
  silent-failure shape to watch for.
- **[docs/LAYOUT_CONTRACT.md](./docs/LAYOUT_CONTRACT.md)** — the precise
  `Constraint`, Yoga child-layout, universal-modifier, and widget-specific
  sizing rules.

The [`sample/`](./sample) directory is a complete, runnable **demo** — a
Workouts screen (an API call + a host database + live search) built in both
architecture styles, with a green unit test. Run it to see the loop; do not
copy it for a new app (it has its own widget schema and an old library
version). A new app starts with `keliver-init`.

The repository is public and the libraries are on Maven Central; a docs
site is not built yet, so these guides are the documentation.

## Known limitations + open bugs

[`docs/KNOWN_BUGS.md`](./docs/KNOWN_BUGS.md) is the punch list. Most headings
give a status; where one does not, read the entry.
**U8 part 1** (`@MainThread` codegen) still has no Keliver-side fix: its root
cause is in Zipline's compiler plugin, tracked at
[cashapp/zipline#1825](https://github.com/cashapp/zipline/issues/1825), and the
workaround is documented.

## Versioning & API stability

Keliver is **pre-1.0** — pin an exact `dev.keliver:*` version and expect
breaking API changes across `0.x`. The public surface of every published module
is tracked by the binary-compatibility-validator on each build, so no API change
ships by accident. See [`docs/API_STABILITY.md`](./docs/API_STABILITY.md).
From 0.5.0, what may never change between your bundles and hosts already in the
stores is in [`docs/COMPATIBILITY_RULES.md`](./docs/COMPATIBILITY_RULES.md).

## What's planned

[`docs/PLAN_2026-11.md`](./docs/PLAN_2026-11.md) — the plan of record: what Keliver is for,
the bar, and the milestones with their gates.
[`docs/ROADMAP.md`](./docs/ROADMAP.md) — the backlog, in priority order, with
a status line on each item. Where things stand: [`docs/CURRENT_STATE.md`](./docs/CURRENT_STATE.md)
(status at a glance) and [`docs/DELIVERY_PLAN.md`](./docs/DELIVERY_PLAN.md)
(the step-by-step Status table and next action).
[`PUBLIC_LAUNCH_ROADMAP.md`](./PUBLIC_LAUNCH_ROADMAP.md) records the one-time
work that took this repo public (complete).

## License

Apache 2.0 — same as upstream Cash App Redwood. See [`LICENSE.txt`](./LICENSE.txt).

## Credits

Keliver is built on [Cash App Redwood](https://github.com/cashapp/redwood)
and [Zipline](https://github.com/cashapp/zipline). The original Redwood
team did the hard architectural work; this fork picks up maintenance and
adds the production-hardening that surfaces in real-world integrations.
