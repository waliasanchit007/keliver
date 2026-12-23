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

## The copies, the manifest and the ratchet

**The rewrite** (`Rewrite`, applied to the whole text, so every line stays where it was): in BOTH copies,
Material 2 (`androidx.compose.material.`, which the foundation, animation and ui samples use, except
`material.icons`) becomes Material 3, so the two copies stay pixel-comparable; in the guest copy,
`androidx.compose.` becomes `dev.keliver.compose.` except `androidx.compose.runtime.` (the real runtime
runs in the guest), `androidx.compose.ui.util.` (the pure-Kotlin library the guest's real ui-geometry
already brings) and `androidx.compose.ui.geometry.` (`Offset`, `Size`, `Rect`: the guest's draw scope takes Compose's own
geometry classes, so a sample's `Offset(1f, 2f)` is the same class in both copies; MS4-51c).

**Stand-ins** (`src/main/resources/standins/`, written beside the copies): `androidx.annotation.Sampled`
(documentation only, both copies) and, in the guest copy, `dev.keliver.compose.ui.tooling.preview.Preview`
(the guest API has no generated `@Preview` yet: delete the stand-in when MS4-07 generates one). The opt-in
markers (`ExperimentalFoundationApi`, `ExperimentalMaterial3Api`, …) are the product's own, generated.

**[`samples.manifest`](samples.manifest)**: one line per `@Sampled` function, `module/File.kt/name`, its
class and the reason: `compiles` (compared with native Compose, but for the samples that take arguments, which `report.md` lists); `unpromoted` (it compiles, but no test compares it, and the reason says why: so no
compiling sample can draw something else unnoticed); `ms4` (API a named MS4 pull request was to generate: the reason names it and
the missing names); `experimental` (Compose 1.12's experimental FlexBox, Grid, Style, …); `nopr` (no pull
request names it, or one of MS4-44…51); `never` (by design: custom layouts, pointer input, `Modifier.Node`,
synchronous host reads); `jvm-only` (uses `java.*`); `android-only` (the native copy fails against Compose
Multiplatform: Android-only API, or the Material 2 swap); `unmapped` (the classifier needs a line). The
classes and the classifier's tables are the research spike's (`origin/research/google-samples`).

**How one failing sample cannot break the others: the build compiles only the manifest's `compiles` set.**
`generateGoogleSamples` writes, for those samples and every top-level declaration they reach (by name: a
private one only from its own file), a guest and a native copy of each vendored file holding only those
declarations and the imports they use, plus a registry; `keliver-compose-core-composeui`'s same-source tests
(JVM and iOS simulator) compile them. So:
- a sample of the set that stops compiling **fails that compile** (the ratchet's failure; the generated
  file names its vendored source): fix the regression, or demote the line with its reason;
- the samples outside the set are never compiled by the build, so a widget pull request (MS4-18, …) that
  makes more of them compile never goes red by itself: **`probeGoogleSamples` lists them and fails on them**
  (the nightly), until the maintainer promotes them (`compiles`, by hand or with `-PgoogleSamples.writeManifest`)
  or marks them `unpromoted` with why. A sample that compiles is otherwise compared with nothing.

Chosen over one compilation unit per sample (about 700 compilations, minutes each build) and over compiling
everything with errors tolerated (Kotlin fails a compilation on the first file's error; diagnostics cannot be
ignored per file in a Gradle compile task).

**The probe** (`./gradlew :keliver-compose-google-samples:probeGoogleSamples`, not part of `check` or CI): it
compiles the native copy of every sample against Compose Multiplatform (desktop) and the guest copy of what is
left against the product groups' JVM jars (core, material3-pickers, material3-overlays, icons-core,
icons-extended; never the prototype `keliver-compose-gatea-*`), in-process with the Compose compiler plugin.
Each error is attributed by its line to a declaration or an import; the samples whose closure has one are
dropped and the rest compiled again until it compiles. It prints the newly compiling, the regressed and the
class changes, and writes the derived manifest to `build/google-samples-probe/probe.manifest`. The JVM stands
in for the guest's JS (the groups are multiplatform; `java.*` users are `jvm-only`).

**[`report.md`](report.md)** (`googleSamplesReport`; `ManifestTest` checks it is fresh): per module, how many
samples compile, are rendered and match, and the other classes: the corpus's outside measure.

## The oracles

`GoogleSamplesTest` (core-composeui sameSourceTest: the JVM and the iOS simulator) renders every compiling sample a harness can call with no
arguments, natively and as a guest through the real protocol (the generated corpus's harness,
`CorpusHarness.kt`), and compares the pixels (0 differing) and the unmerged semantics trees
(`SemanticsOracle`: roles, content and state descriptions, text, the actions present and custom action
labels, toggleable and selected state, disabled, test tag, heading, traversal index, error, max text length,
content type, progress range, the two scroll axis ranges (their lambdas' answers), traversal group, password, live region, pane title, hide-from-accessibility and
the collection infos; structure-matched; every other `SemanticsProperties` key is on an ignored list with a
reason, which `SemanticsOracleCoverageTest` keeps exact). A difference is allowed only when
[`expected-differences.txt`](expected-differences.txt) lists it EXACTLY (the oracle's difference text, or a
`<=N` pixel bound) with its cause: a new difference inside a listed sample fails, and so does a listed one
that is gone. JVM on every pull request; the iOS simulator nightly and on pull requests that touch
the corpus's paths (ci.yml's `ios_corpus`), with the same list.

The nightly (`nightly-full-build.yml`, shard 0) runs `probeGoogleSamples`: it exits non-zero on a regressed,
an unmapped or a compiling-but-uncompared sample, and puts the newly compiling list in the job summary. Never per
pull request.
