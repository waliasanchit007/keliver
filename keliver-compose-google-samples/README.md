# Google's Compose samples as the realistic same-source corpus (MS4-05b)

The AndroidX `@Sampled` functions of the Compose versions Keliver pins, compiled as guest code
against the product groups and rendered natively and as a guest by the same-source oracles
([`docs/MS4_PLAN.md`](../docs/MS4_PLAN.md), row MS4-05; [`docs/COMPOSE_GENERATOR_DESIGN.md`](../docs/COMPOSE_GENERATOR_DESIGN.md) §24).
Not published.

## The vendored snapshot

[`vendored/`](vendored) holds the samples' `*.kt` files **unchanged**, with their Android Open
Source Project headers (Apache-2.0, section 4(c)); [`vendored/NOTICE`](vendored/NOTICE) names the
project and the commits. One directory per AndroidX module, below it the files' own package
directories:

| Directory | AndroidX path (`…/src/main/java`) | Commit | Version | Pinned by |
|---|---|---|---|---|
| `vendored/material3` | `compose/material3/material3/samples` | `5113b82a4ed6416d6344efa50e41db8cb65928ff` | material3 1.4.0 | CMP material3 1.9.0 |
| `vendored/foundation` | `compose/foundation/foundation/samples` | `5e0747401bf56b243e3b5141ae080dc9bc61d29c` | foundation 1.12.1 | CMP 1.12.2 |
| `vendored/foundation-layout` | `compose/foundation/foundation-layout/samples` | `5e0747401bf56b243e3b5141ae080dc9bc61d29c` | foundation 1.12.1 | CMP 1.12.2 |
| `vendored/animation` | `compose/animation/animation/samples` | `5e0747401bf56b243e3b5141ae080dc9bc61d29c` | animation 1.12.1 | CMP 1.12.2 |
| `vendored/animation-core` | `compose/animation/animation-core/samples` | `5e0747401bf56b243e3b5141ae080dc9bc61d29c` | animation 1.12.1 | CMP 1.12.2 |
| `vendored/ui` | `compose/ui/ui/samples` | `5e0747401bf56b243e3b5141ae080dc9bc61d29c` | ui 1.12.1 | CMP 1.12.2 |

`vendored/` is outside every `src/` directory, so Spotless (ktlint and the license-header step)
never reads it; the header rule also keeps an Android Open Source Project notice wherever one
appears first in a file (`GETS_KELIVER_HEADER`, build-support).

## Updating (once per Compose bump, by hand, never in CI)

1. From the AndroidX release notes, take the release commit of the material3 version the pinned
   CMP material3 requires, and of the foundation version the pinned CMP requires (each CMP
   artifact's Gradle module metadata names the AndroidX version). Write them into
   `M3_COMMIT`/`FDN_COMMIT` in
   [`scripts/keliver-google-samples-update.sh`](../scripts/keliver-google-samples-update.sh), into
   the table above and into `vendored/NOTICE`.
2. Run `bash scripts/keliver-google-samples-update.sh` (a sparse, shallow, blob-filtered fetch of the
   two commits from github.com/androidx/androidx; `--from <dir>` copies from an existing fetch with
   `<dir>/m3` and `<dir>/fdn` instead). It replaces each `vendored/<module>` directory.
3. Regenerate the manifest and review what moved (see "The ratchet").
