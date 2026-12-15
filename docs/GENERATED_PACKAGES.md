# The generated packages

Keliver's screen API is **generated from Compose**: the same names, parameter orders and defaults as Jetpack
Compose, written once into checked-in sources. This page says what each generated package family is, who
reads it and who regenerates it. The list of what an author may write is **not** here: it is generated from the
catalog into [`llms.txt`](../llms.txt), [`AGENT_GUIDE.md`](AGENT_GUIDE.md) and `docs/agent/<group>.md`.
The design is in [`COMPOSE_GENERATOR_DESIGN.md`](COMPOSE_GENERATOR_DESIGN.md); the rule is in
[`API_STABILITY.md`](API_STABILITY.md).

## The families

| Family | Where | What it is | Who uses it |
|---|---|---|---|
| **Guest stubs** | `dev.keliver.compose.*` (`foundation.layout`, `material3`, `ui`, `animation`, …) in `keliver-compose-<group>-compose` | Compose's signatures, with Compose's names (`androidx.compose.material3.Text` is `dev.keliver.compose.material3.Text`; `androidx.compose.runtime.*` is unchanged) | the author's screen code, in the guest |
| **Value mirrors** | `dev.keliver.compose.ui.unit`, `.ui.graphics`, `.foundation.layout` (in `keliver-compose-values`) | `Dp`, `Color`, `Shape`, `Arrangement`, `Alignment`, `TextStyle`: Compose's value types, recorded in the guest | the author's screen code |
| **Call records** | `dev.keliver.calls.compose.*` (`keliver-compose-calls`) | Compose value types built by a call (`tween(…)`, `BorderStroke(…)`), replayed on the host | the author's screen code |
| **Icons** | `dev.keliver.compose.material.icons.*` (`keliver-compose-icons-*-compose`) | the Material icons in the app's allowlist, used as `Icons.Filled.Home` | the author's screen code |
| **Error stubs** | the same packages as the stubs | every public Compose name the group does not generate: it exists, and using it fails to compile with a message that says what to use | the author, at compile time |
| **Schema** | `dev.keliver.compose.<group>` (`keliver-compose-<group>-schema`) | a Redwood schema, one widget per Compose overload, tags from the group's lock | the build (protocol, host interfaces) |
| **Host renderers** | `dev.keliver.compose.<group>.composeui` (`keliver-compose-<group>-composeui`) | implement the host widgets by calling the real Compose function | the native host |
| **Editor metadata** | `<group>.editor.json` beside the schema | each widget and modifier with its parameters' kinds, defaults as text, slots, KDoc and opt-ins | the portal, and **`llms.txt`** |
| **Locks** | `keliver-compose-generator/<group>.lock.json` | each overload's tag and each parameter's tag, append-only once 0.5.0 is tagged | the compatibility gate |
| **Root** | `dev.keliver.compose.root` | lists the groups at their own dependency tags | the host |

## The groups

`core` (always present), `values`, `icons-core`, and the optional `coil`, `material3-pickers` and
`material3-overlays` (a host built without an optional group cannot show a screen that uses it). The
catalog pages list each group's widgets and modifiers: see [`llms.txt`](../llms.txt).
The `value-mirrors` page lists the everyday values (`Color`, `dp`, `Arrangement`, `MaterialTheme`, …) with their imports,
read from the sources of `keliver-compose-values`.
An app can add its own components as a group (`@KeliverAppComponent`, design section 27); they are written to the same
editor-metadata format, so the generator's `--llms` mode can document them. The `dev.keliver.app-components` plugin does
not call it yet: MS4-34 slice 2 wires it after MS4-54 publishes the generator (`docs/MS4_PLAN.md`, row MS4-34).

## Regenerating

- Compose changed, or a group's config changed: `./gradlew :keliver-compose-generator:generateComposeApi`
  (run it on its own, not in the same Gradle call as tests), then commit what it wrote. It writes the stubs,
  schema, renderers, locks, editor metadata, **and** `llms.txt`, `docs/AGENT_GUIDE.md` and `docs/agent/*`.
- Only the agent files: `./gradlew :keliver-compose-generator:generateComposeApiLlms`.
- Check without writing: `./gradlew :keliver-compose-generator:checkComposeApi` (CI's "Compose-generated group is
  fresh" step). It fails when `llms.txt` or a guide page differs from a fresh generation.
- A coverage pull request that merges after another one regenerates the agent files in its own merge: take
  `main`'s side of every generated file, then run `generateComposeApi` again. Never edit a generated file by hand.
