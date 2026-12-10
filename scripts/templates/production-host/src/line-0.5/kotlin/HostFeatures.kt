/*
 * The host features this host implements, on the 0.5 line: the one place a host template declares
 * them (NF5 H0, docs/SHOW_BEFORE_COMPUTE.md I8). The scaffolders (keliver-new-production-host.sh,
 * keliver-new-ios-host.sh) copy the file of the app's line (appRuntime.keliverVersion,
 * keliver-runtime-line.sh); the Android and iOS hosts ship the same file.
 */
package @@PACKAGE@@

/**
 * What this host implements of the optional host features, by name: the set its Treehouse hands
 * every guest (KeliverLine.kt's KeliverSpec; the guest reads it as
 * `dev.keliver.compose.LocalHostFeatures` and uses a feature only where its host declares it, D2),
 * and the one set whatever else in the host asks what it implements reads.
 *
 * Declare a feature only when this host implements all of it: one line per feature, with the name
 * Keliver gives it (`dev.keliver.compose.KeliverHostFeatures`), or a name outside `keliver.` for a
 * feature of the app's own. Keliver's build holds every `keliver.` name here to Keliver's list and
 * to what each feature requires (portal-relay's HostFeaturesTemplateTest).
 */
internal object HostFeatures {
  val implemented: Set<String> = setOf(
    // MS4-04: each unknown tag a loaded bundle uses is reported once (reason schema-mismatch).
    "keliver.schemaMismatchReports@1",
    // MS4-22: the recorded draw modifiers (drawBehind, drawWithContent, graphicsLayer; tags 502-504).
    "keliver.recordedDraw@1",
    // MS4-44: focus (focusRequester, onFocusChanged, onFocusEvent, focusProperties, focusRestorer, FocusManager; tags 505-510).
    "keliver.focus@1",
    // MS4-20c: AnimatedContent and Crossfade (widget tags 505 and 506).
    "keliver.animatedContent@1",
  ) + generatedLevels()

  /**
   * MS4-32 R1: one entry per generated group this host SHIPS, from that group's generated constants in the host, as
   * `KeliverHostFeatures.compose(ComposeApi.KEY, ComposeApi.LEVEL)` (core, coil, pickers, overlays and values from their
   * composeui modules; the app's own components, key 100, from its own composeui module's `ComposeApi`). Add one only
   * when the group's module is a dependency AND the widget system renders it: a declared level admits the bundles that
   * need it. None is shipped yet (the widget system is still the legacy root; the rest of MS4-32 changes that), so none
   * is declared and every bundle that names `keliver.compose` is refused.
   */
  private fun generatedLevels(): Set<String> = emptySet()

  /**
   * Whether this host renders the legacy schema (keliver-material) too. A host that renders only generated groups
   * sets this to false: it then refuses a bundle without `keliver.compose` (BundleIndex.kt's manifestComposeProblem),
   * which it can render nothing of. A host that renders both limits such a bundle to the legacy schema
   * (legacyOnlyBundle). Retiring the legacy schema (an open owner question) sets it to false on every host.
   */
  val servesLegacySchema: Boolean = true
}
