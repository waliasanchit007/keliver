/*
 * The host features this host implements, on the 0.5 line: the one place a host template declares
 * them (NF5 H0, docs/SHOW_BEFORE_COMPUTE.md I8). The scaffolders (keliver-new-production-host.sh,
 * keliver-new-ios-host.sh) copy the file of the app's line (appRuntime.keliverVersion,
 * keliver-runtime-line.sh); the Android and iOS hosts ship the same file.
 */
@file:OptIn(ExperimentalKeliverHostFeaturesApi::class)

package @@PACKAGE@@

import dev.keliver.calls.composeui.api.ComposeApi as ValuesApi
import dev.keliver.compose.ExperimentalKeliverHostFeaturesApi
import dev.keliver.compose.KeliverHostFeatures
import dev.keliver.compose.coil.composeui.api.ComposeApi as CoilApi
import dev.keliver.compose.core.composeui.api.ComposeApi as CoreApi
import dev.keliver.compose.core.composeui.api.ExtrasApi as CoreExtrasApi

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
  /**
   * NF5 A5's ONE off switch: whether this host draws and records the cached first frame (KeliverLine.kt's
   * `KeliverTreehouseContent`). **Off, as shipped**: the owner reads gates A-1 to A-8 (docs/SHOW_BEFORE_COMPUTE.md
   * section 0) before (A) is on by default. Off, the host declares no `keliver.cachedFrame@1` (a guest then writes
   * no markers), wires no store and no recorder, and draws exactly the live content as before. On, it declares the
   * feature and, once the app has installed the store (`KeliverCachedFrames.install`, docs/DEVICE_HOST.md), draws and
   * records frames; without an install it still draws nothing (fail closed, 2.9). Flip this one line to turn it on.
   */
  val cachedFrames: Boolean = false

  /** The declaration with the cached first frame [on] or off: the same set the one switch gives, for the tests to read both ways. */
  fun implementedWith(on: Boolean): Set<String> = baseFeatures() +
    guestBarsFeatures() + // the guest's system bar icons, from Keliver 0.5.1 (groups/guest-bars-level.kt)
    (if (on) setOf("keliver.cachedFrame@1") else emptySet()) +
    generatedLevels()

  val implemented: Set<String> = implementedWith(cachedFrames)

  /**
   * What the guest is told: [implemented], without the HTTP service's levels when this host binds no HostHttp (no API base:
   * `keliver.apiBaseUrl` on Android, `API_BASE_URL` in HostConfig.kt on iOS). It is the one service that depends on a setting.
   * **If you bind a HostHttp of your own without an API base, pass `httpBound = true` to KeliverSpec** (KeliverHost.kt,
   * MainViewController.kt), or guests refuse to send requests with bytes or repeated names.
   */
  fun declaredWith(httpBound: Boolean): Set<String> =
    if (httpBound) implemented else implemented.filterNotTo(LinkedHashSet()) { it.startsWith("keliver.hostHttp@") }

  private fun baseFeatures(): Set<String> = setOf(
    // NF5 B0: the retained container (core's tags 502/503) applies a guest's entry states with the epoch rule, and measures
    // a Prepared entry while idle without placing it. Not `retainedContainer@1`: that level is the host's back wiring for a
    // retained STACK (NF1), which TreehouseContent does not provide. The Android template gives the container the activity's back
    // dispatcher for the REVEAL's back ONLY, through the reveal's own local (`LocalRevealBackDispatcher`, KeliverPlatformReveal.kt);
    // `LocalHostBackDispatcher` stays null, so a retained stack's back goes through the guest as it always did, and no template declares @1.
    "keliver.nav.retainedContainer@2",
    // MS4-04: each unknown tag a loaded bundle uses is reported once (reason schema-mismatch).
    "keliver.schemaMismatchReports@1",
    // MS4-22: the recorded draw modifiers (drawBehind, drawWithContent, graphicsLayer; tags 502-504).
    "keliver.recordedDraw@1",
    // MS4-44: focus (focusRequester, onFocusChanged, onFocusEvent, focusProperties, focusRestorer, FocusManager; tags 505-510).
    "keliver.focus@1",
    // MS4-20c: AnimatedContent and Crossfade (widget tags 505 and 506).
    "keliver.animatedContent@1",
    // MS4-48: shared elements within a screen (widget tag 508, modifier tag 518; requires keliver.animatedContent@1).
    "keliver.sharedTransition@1",
    // MS4-14: the theme snapshot (KeliverLine.kt provides LocalThemeSnapshot from the Material 3 theme around the content).
    // MS4-14b: that theme (KeliverTheme) is Material 3's light or dark scheme by the system's setting, so what a guest reads
    // changes with it.
    "keliver.themeSnapshot@1",
    // NF5 B3b: the host tells the guest, once it asked, when a touch is down or a fling runs (TreehouseContent observes every
    // pointer of the content), when the system warns about memory (PlatformMemorySignals) and when the app is in front or in the
    // background (KeliverLine.kt's KeliverHostSignals, from the lifecycle). Declared because all three are sent.
    "keliver.hostSignals@1",
    // NF5 B4f: the reveal. The container (core composeui's retained container; tags 511 to 521) draws a prepared screen at once
    // when a row marked `revealsPrepared(kind)` is tapped, takes the input and the back for it and reads the lifecycle's STARTED
    // itself; KeliverReveal.kt counts what happened and the platform file gives it the activity's back dispatcher on Android and
    // tells VoiceOver once the bound screen is drawn on iOS. Requires retainedContainer@2 (declared above; HostFeaturesTemplateTest
    // holds both). Declared here and in no other place: a host that does not do all of this must not declare it.
    "keliver.nav.reveal@1",
    // The HTTP service's level 2: HostHttp serves every field of a request (bytes, repeated query names and headers), as the line
    // edits it (patches/OkHttpHostHttp.kt.edits, patches/IosHttp.kt.edits). If you replace HostHttp with your own, serve them all
    // (keliver-http's queryPairs, headerPairs, bodyBytes and responseOf do) or remove this line.
    "keliver.hostHttp@2",
    // Its level 3: HostHttp counts a request's bytes for a guest that asks how far it is (requires level 2). If you replace
    // HostHttp with your own, count in executeWithProgress (keliver-http's `reporting` does the rest) or remove this line: the
    // requests are then made all the same, and the guest logs that no progress will come.
    "keliver.hostHttp@3",
    // Key-value storage: HostStorage is bound, in the guest's own database (SqlHostStorage.kt).
    "keliver.hostStorage@1",
    // The guest's SQL database: HostSqlDriver is bound, whatever the settings say.
    "keliver.hostSql@1",
    // The back gesture's progress, for a guest that asks for it (none does yet): TreehouseContent forwards it on both platforms.
    "keliver.backGesture@1",
  ) + sinceTheLibraryHasIt(
    // 0.5.1: a density a guest provides for part of its page (LocalDensity): the host's library measures and draws that part with it.
    "keliver.densityScope@1",
    // 0.5.1: text that picks its own size (Text's and BasicText's autoSize): the host's library hands it to Compose.
    "keliver.textAutoSize@1",
    // 0.5.1: a drawn text's font, line height style and host style are read (requires recordedDraw@1). A guest asks only to warn in a debug build.
    "keliver.drawnText@1",
  )

  /** Features a later 0.5.x library brought with nothing to do here: declared only when the library this host is built on has them. */
  private fun sinceTheLibraryHasIt(vararg names: String): Set<String> = names.filterTo(LinkedHashSet()) { it in KeliverHostFeatures.all }

  /**
   * MS4-32 R1 and slice 2 (design 33.1): one entry per generated group this host SHIPS, from that group's generated
   * constants in the host, as `KeliverHostFeatures.compose(ComposeApi.KEY, ComposeApi.LEVEL)`: core, coil and the
   * values lock (calls-composeui) always, and pickers and overlays only when the scaffolder's --pickers and
   * --overlays shipped them (groups/pickers.kt, groups/overlays.kt: each says its own level, or none); the app's own
   * components, key 100, come from its own composeui module's `ComposeApi` (slice 3). Add one only when the group's
   * module is a dependency AND the widget system renders it (KeliverLine.kt): a declared level admits the bundles that
   * need it. icons-core has no level (it installs with the root). Core's renderers also implement core's hand-written
   * extras (tags from 500), whose level is the `extras` key (design 33.2): it is declared with core's, never alone.
   *
   * These land BEFORE the freeze under conditions (owner, 2026-12-12; design 33.1 "At the freeze"): no 0.5 artifact or
   * tools release ships before 0.5.0, and no 0.5 host is pointed at a persistent channel (the C3a row of
   * docs/MS4_PLAN.md lists every channel to reset at the freeze). A level a lock later changes is declared here by the
   * constant, never by number.
   */
  private fun generatedLevels(): Set<String> =
    KeliverHostFeatures.compose(CoreApi.KEY, CoreApi.LEVEL) +
      KeliverHostFeatures.compose(CoreExtrasApi.KEY, CoreExtrasApi.LEVEL) +
      KeliverHostFeatures.compose(CoilApi.KEY, CoilApi.LEVEL) +
      KeliverHostFeatures.compose(ValuesApi.KEY, ValuesApi.LEVEL) +
      pickersLevels() +
      overlaysLevels()

  /**
   * Whether this host renders the legacy schema (keliver-material) too. The 0.5 line renders the generated API only (it
   * carries no keliver-material: Q17 (iii), owner D1 2026-12-12), so it refuses a bundle without `keliver.compose`
   * (BundleIndex.kt's manifestComposeProblem), which it can render nothing of. The 0.4 line's HostFeatures.kt says true.
   */
  val servesLegacySchema: Boolean = false
}
