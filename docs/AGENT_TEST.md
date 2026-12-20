# The agent test (MS4-34's gate; run by the maintainer)

The row's check: **an agent writes a screen from `llms.txt` alone, and it compiles and renders** (Gate B's
agent test, repeated). It needs a live model, so no build or CI job runs it. What is checked mechanically
instead is everything that would make it fail for a reason of ours:

- `llms.txt`, the guide and every page are generated from the catalog and fresh (`checkComposeApi`, in CI);
- the guide's worked screen is a compiled test (`AgentGuideScreenTest`), and every `dev.keliver.compose`
  import in it must be a name of the catalog (`validateWorkedScreen`);
- a scaffolded 0.5-line app carries the same files, with links that resolve in its layout
  (`scripts/keliver-new-scaffolders-selftest.sh`);
- an app's own group gets its page, checked by `checkKeliverAppComponents`.

## What the maintainer runs (before the 0.5.0 candidate, and again on the candidate, C3)

1. A fresh scaffold: `KELIVER_VERSION=<candidate> keliver-init AgentTest <dir>` from the candidate's tools
   bundle. Open an agent session **in that directory only** (no Keliver checkout, no web access beyond Maven
   Central), with `llms.txt` as its only briefing: "read `llms.txt`, then write the screen described below".
   The 0.5 scaffold needs no hand edits any more (MS4-32): the guest depends on the generated groups
   (`keliver-compose-core-compose`, `keliver-compose-values`, `keliver-compose-icons-core-compose` and
   `keliver-compose-coil-compose`, owner decision D4, 2026-12-12), applies `dev.keliver.compose-manifest`,
   and `home.kt` is a Compose screen in Style B, so the run cannot fail for the template's reason.
   `scripts/keliver-init-selftest.sh <dir> --compile <fresh maven dir>` proves it against this
   checkout's libraries before the candidate exists. See `ADOPTER_NOTES_0.5.0.md`. Before 0.5.0 is published the
   0.5 coordinates do not exist on Maven Central, so a 0.5 app builds only against a local repository of this
   checkout's libraries (the self-test's `--compile`).
2. Give it three briefs of rising difficulty, each in one sentence and without naming a widget: a settings
   list with switches and a save button; a product grid with images and a filter row; a form with a date
   picker, a text field with an error state and a bottom sheet.
3. For each screen record: did it compile (`./gradlew compileKotlinJs`) on the first try, how many repairs
   (a repair = one compile error read and fixed), did any name come from outside the pages (a hallucinated
   widget fails with a "not supported" message: note whether the message steered it right), did it use the
   Screen / Presenter shape, and does it render (`keliver-portal .` preview, or an emulator).
4. Pass: all three compile within three repairs each, none ends on a name the pages do not list, and all
   three render. Any miss is a catalog or page defect (a missing default, an unclear slot, an unhelpful
   stub message), logged against the page, not against the model.
5. Run it with a second, smaller model too; a pass only on the larger one says the pages lean on the model.

Record the transcripts' compile errors in `docs/KNOWN_BUGS.md` or the page's source (the group's config
messages) as appropriate. Not done in slice 2a: it needs a model session and the candidate's artifacts.
