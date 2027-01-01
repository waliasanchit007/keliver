/*
 * Copyright (C) 2026 Keliver contributors.
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package dev.keliver.compose

/**
 * The names of the host features Keliver defines ([LocalHostFeatures]), in one place: guests check
 * these names, hosts declare them (`TreehouseApp.Spec.hostFeatures`), and the host templates'
 * declarations are tested against this list (docs/SHOW_BEFORE_COMPUTE.md, I8 and H0).
 *
 * A name is `<feature>@<level>`. A host declares a level only when it implements all of it; a
 * newer level is a new name, and a host that implements it declares the older levels it still
 * serves as well. Names outside `keliver.` are an app's own features, declared beside Keliver's in
 * the same set; Keliver neither defines nor checks them.
 *
 * Adding a feature: its constant here and its row in [requirements], side by side (a JVM test fails
 * when either is missing). Once the host templates implement it, the name goes into the declaration
 * of the Keliver line that has it, `src/line-<line>/kotlin/HostFeatures.kt` in
 * scripts/templates/production-host (one file for the Android and iOS hosts; the 0.4 line's
 * declares none).
 */
@ExperimentalKeliverHostFeaturesApi
public object KeliverHostFeatures {
  /**
   * keliver-nav's retained back stack on the host's container (NF1): the host's widget system
   * renders the retained container and wires its back dispatcher.
   */
  public const val NAV_RETAINED_CONTAINER_1: String = "keliver.nav.retainedContainer@1"

  /**
   * NF5 B0 (docs/SHOW_BEFORE_COMPUTE.md 3.5, I14): the retained container applies a guest-declared entry state
   * (`Shown`, `Retained` or `Prepared`, `ExtraRetainedEntry.state`) with its epoch, and the epoch rule: a state takes
   * effect only when the entry's content root (`ExtraContentEpoch`) carries the same epoch, and until then the entry is
   * `Pending`, never drawn or a back target. A `Prepared` entry is measured while idle, never placed or drawn, and back
   * skips it. A guest checks this feature before it declares a state. That a host without it never receives the new
   * properties or `ExtraContentEpoch` holds because of the manifest's levels, not this feature check: every host of the 0.5 line
   * renders them, and a bundle that needs a level the host does not have is refused. A guest that declares none behaves as with `@1`.
   * It does not require the host-back wiring of `@1` (a host that renders the container but does not provide `LocalHostBackDispatcher` still draws states correctly).
   * Requires nothing; `keliver.nav.reveal@1` will require it.
   */
  public const val NAV_RETAINED_CONTAINER_2: String = "keliver.nav.retainedContainer@2"

  /**
   * NF5 B4 (docs/SHOW_BEFORE_COMPUTE.md 3.2, I8, I13): the retained container runs the reveal protocol: it sends
   * `reveal`, `cancelReveal` and `revealLive` to the guest and reads its `revealAnswers` and `revealAck`. **Requires
   * [NAV_RETAINED_CONTAINER_2]** (the reveal acts on the entry states and epochs `@2` adds): a host that declares this without
   * `@2` is treated as declaring neither, and keliver-nav checks both before it sends a reveal-related property or
   * marks a row. That a host without it never receives the new properties holds because of MS4-23's manifest gate (extras level
   * 6), as for `@2`. The 0.5 host templates declare it (NF5 B4f).
   *
   * **A host declares this only if it does all of it:** the container draws and takes input for the reveal (core composeui's retained
   * container), a host back for it where the platform has one (Android: `LocalHostBackDispatcher`; iOS: the shell's own back
   * button), and a screen reader told the screen changed once the bound screen is drawn (iOS). Declaring it without them has a guest
   * answer reveals nobody shows. Like the whole object, it is behind [ExperimentalKeliverHostFeaturesApi]: declaring it is an
   * explicit opt-in.
   */
  public const val NAV_REVEAL_1: String = "keliver.nav.reveal@1"

  /**
   * Gate A's press signal (NF3, prototype): the host renders the press modifier and sends its
   * events.
   */
  public const val PRESS_1: String = "keliver.press@1"

  /**
   * NF5 (A), the cached first frame: the host reads the marker modifiers of
   * `dev.keliver.protocol.FrameCacheTags` (consumed before widget dispatch, so they never reach a
   * widget or the mismatch handler). Required by [CachedFrame], [cached] and [notCached].
   */
  public const val CACHED_FRAME_1: String = "keliver.cachedFrame@1"

  /**
   * NF5 (A): the host accepts [FrameScope.sessionChanged] and [FrameScope.variantChanged] from the
   * guest and handles them as `KeliverHost.session()` does. Requires `keliver.cachedFrame@1`,
   * because only a host that stores frames has anything to delete.
   */
  public const val FRAME_SCOPE_1: String = "keliver.frameScope@1"

  /**
   * Schema-mismatch reports (MS4-04): the host reports each unknown widget, modifier, property,
   * children or event tag a loaded bundle uses once (keliver-treehouse-host's
   * `EventListener.schemaMismatch`), with the report reason `schema-mismatch`, instead of ignoring
   * it silently. It changes nothing a guest can do; a guest may read it to know its mismatches are
   * seen.
   */
  public const val SCHEMA_MISMATCH_REPORTS_1: String = "keliver.schemaMismatchReports@1"

  /**
   * Recorded draw scopes (MS4-22, G3): the host renders the modifiers `drawBehind`, `drawWithContent` and
   * `graphicsLayer` carry as recorded commands (modifier tags 502 to 504), replays the commands on its own
   * scope and reports its laid-out size back. A host without it would not know the tags, so a guest does
   * not send them. The level goes up when the scope command set gains tags a guest may send.
   */
  public const val RECORDED_DRAW_1: String = "keliver.recordedDraw@1"

  /**
   * Focus (MS4-44): the host renders the focus modifiers (tags 505 to 510: `focusRequester`,
   * `onFocusChanged`, `onFocusEvent`, `focusProperties`, `focusRestorer` and the composition's
   * `FocusManager`), runs the guest's `FocusRequester` and `FocusManager` commands and sends focus
   * states back. A host without it would not know the tags, so a guest does not send them: its focus
   * commands then do nothing, and it says so once.
   */
  public const val FOCUS_1: String = "keliver.focus@1"

  /**
   * `AnimatedContent` and `Crossfade` (MS4-20c, docs/COMPOSE_GENERATOR_DESIGN.md §36): the host renders the widgets
   * with tags 505 and 506, which keep each target's content and hand it to Compose's real `AnimatedContent` and
   * `Crossfade`. A host without it would not know the tags (an unknown widget takes the content down), so a guest does
   * not send them: it shows the target's content with no transition, and says so once.
   */
  public const val ANIMATED_CONTENT_1: String = "keliver.animatedContent@1"

  /**
   * Shared elements within a screen (MS4-48, docs/COMPOSE_GENERATOR_DESIGN.md §42): the host renders the widget with tag 508 and
   * the modifier with tag 518, which call Compose's real `SharedTransitionLayout` and `sharedElement`, and passes the real scope of
   * each `AnimatedVisibility` and `AnimatedContent` content down the scope chain. Requires `keliver.animatedContent@1` (a shared
   * element is usually shared between two contents of an `AnimatedContent`). A host without it would not know the tags, so a guest
   * does not send them: it lays `SharedTransitionLayout`'s content out in a `Box` with no shared elements, and says so once.
   */
  public const val SHARED_TRANSITION_1: String = "keliver.sharedTransition@1"

  /**
   * The untracked animated-value audit (MS4-21), a diagnostic for DEBUG builds: when a composition pass
   * ends (and a frame after each new target of an `animate*AsState` call), the guest checks that every
   * read of its value in the pass reached a parameter the host animates (its read log, MS4-20a), and
   * reports a use that did not (arithmetic such as `1f - alpha`, a comparison, a parameter that does
   * not animate, a value read in one pass and kept for another) once per call site, through
   * `dev.keliver.compose.animation.core.AnimationMismatches` (a composeui host points it at its
   * mismatch channel). A host declares it in its debug builds only: each audit asks the host for one
   * more guest frame. A host that does not declare it gets no audit, no extra frame and no report.
   */
  public const val ANIMATION_AUDIT_1: String = "keliver.animationAudit@1"

  /**
   * The theme snapshot (MS4-14, docs/COMPOSE_GENERATOR_DESIGN.md §44): the host fills `UiConfiguration.theme` with its
   * colour scheme, typography and shapes, on the first configuration and on every change, so a guest's read of a theme
   * value (`MaterialTheme.colorScheme.primary.luminance()`) is the host's. The host sends `theme` when it changed (a guest
   * reads a null `theme` as "unchanged" and keeps its last value). A guest of a host without it reads the Material 3 baseline
   * light scheme; rendering never depends on it.
   */
  public const val THEME_SNAPSHOT_1: String = "keliver.themeSnapshot@1"

  /**
   * NF5 B3b (docs/nf5-b2/DESIGN.md 3.4): the host tells the guest, with `AppLifecycle.hostSignal`, when a touch is down or a
   * fling runs, when the system warned about memory and when the app is in front or in the background
   * ([HostSignalCodes]), **and only after the guest has said it wants them** (`AppLifecycle.Host.hostSignalsWanted`, which a
   * guest sends while something listens: keliver-nav's `KeliverNavIdle`). A guest that listens to nothing is sent nothing.
   * Declare it only if the host sends all three: touch (from one observer of every pointer in the content, and
   * from each guest widget in the slots of the shipped overlays, menus, dialogs and sheets, which are windows of their own; a touch
   * on the chrome Material draws around the guest's widgets (a sheet's drag handle, the scrim, a dialog's padding) is not seen), memory (iOS
   * `didReceiveMemoryWarning`; Android `onTrimMemory`, and from API 34 `lowMemory`, read once the input is idle) and front or
   * background (the activity's lifecycle: one of the app's own native screens on top counts as background). While a touch or
   * fling goes on the host repeats "active" every 10 s. A guest without the feature behaves as before: `KeliverNavIdle` then waits for a quiet guest only.
   */
  public const val HOST_SIGNALS_1: String = "keliver.hostSignals@1"

  /**
   * The HTTP service's level 2 (keliver-capabilities' `HOST_HTTP_LEVEL`): the host's `HostHttpProvider` serves every field of
   * a request, so a body of bytes, a query name or a header that comes more than once, and an answer in bytes. A host without
   * it would drop those fields silently, so keliver-http refuses such a request in the guest, before it is sent, and says why.
   * Level 1 (text, one value per name) has no feature: every host that binds the service serves it.
   * A host declares this and [HOST_HTTP_3] only while it binds the service: Keliver's hosts do when their API base is set
   * (`keliver.apiBaseUrl` on Android, `API_BASE_URL` in HostConfig.kt on iOS).
   */
  public const val HOST_HTTP_2: String = "keliver.hostHttp@2"

  /**
   * The HTTP service's level 3: the host counts a request's bytes as they go out and come in, and tells the guest through
   * `HostHttpProvider.executeWithProgress`. On a host without it `withRequestProgress` makes the request all the same and
   * logs that no progress will come.
   */
  public const val HOST_HTTP_3: String = "keliver.hostHttp@3"

  /**
   * Key-value storage: the host binds keliver-storage's `HostStorage` under `HOST_STORAGE_SERVICE`. A guest that can do without
   * storage reads this before it takes the service; one that cannot names `HostStorage@1` in `capabilities.txt`.
   */
  public const val HOST_STORAGE_1: String = "keliver.hostStorage@1"

  /**
   * The SQL database: the host binds portal-sql's `HostSqlDriver` under that name. A guest that can do without a database reads
   * this before it takes the service; one that cannot names `HostSqlDriver@1` in `capabilities.txt`. A 0.4 host binds the service
   * too and declares no features at all, so there the absence of this name says nothing.
   */
  public const val HOST_SQL_1: String = "keliver.hostSql@1"

  /**
   * The back gesture's progress: the host serves `ZiplineTreehouseUi.Host.addOnBackGestureCallback`, so a guest that registers
   * there is told when a back gesture starts, where the finger is and whether it ended in a back, on Android 14 and later and on iOS.
   * **No 0.5.0 guest does**: its back is the press alone. The host piece is here because a bundle cannot add it to a host that is
   * already installed; a later bundle can then draw the screen beneath as the finger moves. A host whose platform
   * tells no progress (Android 13 and older) still declares it: the press comes alone.
   */
  public const val BACK_GESTURE_1: String = "keliver.backGesture@1"

  /**
   * The system bars' icons: the host has the platform command `SetSystemBarIcons`, by which a screen says whether the icons of the
   * status bar and of the navigation bar are dark or light (`SystemBarIcons` in `dev.keliver.compose.extras`). A 0.5.0 host does not
   * have it: nothing is sent to it, and the bars stay as that host sets them.
   */
  public const val SYSTEM_BARS_1: String = "keliver.systemBars@1"

  /**
   * A density for a part of the screen (docs/COMPOSE_GENERATOR_DESIGN.md §61): the host reads the `density` a theme scope's text style
   * carries, and provides it as `LocalDensity` to the content, windows included. A host without it lays that part out at its own density
   * and font scale, so a guest does not send it, reads the host's own there too, and says so once. New in 0.5.1.
   */
  public const val DENSITY_SCOPE_1: String = "keliver.densityScope@1"

  /**
   * Text that shrinks to fit (§61): the host reads the `autoSize` a `Text`'s or `BasicText`'s style carries and passes it to Compose's
   * own function. A host without it draws the text at its style's size, so a guest does not send it, and says so once. New in 0.5.1.
   */
  public const val TEXT_AUTO_SIZE_1: String = "keliver.textAutoSize@1"

  /**
   * A drawn text's whole style (0.5.1, KNOWN_BUGS U95): the host reads the font, the line height style and the name of the host's own
   * style that a guest writes beside a recorded text style. **For a message only:** a guest sends every host the same, and a host without it
   * draws the text all the same, in the default font. The message is said on a host that declares [ANIMATION_AUDIT_1] and not this one; the
   * scaffolded hosts do not declare that audit. **Requires [RECORDED_DRAW_1].**
   */
  public const val DRAWN_TEXT_1: String = "keliver.drawnText@1"

  /**
   * Every feature Keliver defines, each with the features it requires (as `keliver.nav.reveal@1`
   * will require `keliver.nav.retainedContainer@2`). A host that declares a feature without all of
   * them is to be treated as not declaring it (docs/SHOW_BEFORE_COMPUTE.md 3.2), and Keliver's
   * template tests fail such a declaration ([missingRequirements]).
   */
  public val requirements: Map<String, Set<String>> = mapOf(
    NAV_RETAINED_CONTAINER_1 to emptySet(),
    NAV_RETAINED_CONTAINER_2 to emptySet(),
    NAV_REVEAL_1 to setOf(NAV_RETAINED_CONTAINER_2),
    PRESS_1 to emptySet(),
    CACHED_FRAME_1 to emptySet(),
    FRAME_SCOPE_1 to setOf(CACHED_FRAME_1),
    SCHEMA_MISMATCH_REPORTS_1 to emptySet(),
    RECORDED_DRAW_1 to emptySet(),
    FOCUS_1 to emptySet(),
    ANIMATED_CONTENT_1 to emptySet(),
    SHARED_TRANSITION_1 to setOf(ANIMATED_CONTENT_1),
    ANIMATION_AUDIT_1 to emptySet(),
    THEME_SNAPSHOT_1 to emptySet(),
    HOST_SIGNALS_1 to emptySet(),
    HOST_HTTP_2 to emptySet(),
    HOST_HTTP_3 to setOf(HOST_HTTP_2),
    HOST_STORAGE_1 to emptySet(),
    HOST_SQL_1 to emptySet(),
    BACK_GESTURE_1 to emptySet(),
    SYSTEM_BARS_1 to emptySet(),
    DENSITY_SCOPE_1 to emptySet(),
    TEXT_AUTO_SIZE_1 to emptySet(),
    DRAWN_TEXT_1 to setOf(RECORDED_DRAW_1),
  )

  /** Every name Keliver defines. */
  public val all: Set<String> get() = requirements.keys

  /**
   * The prefix of a generated-API level (MS4-23, docs/COMPOSE_GENERATOR_DESIGN.md §33):
   * `keliver.compose.<key>@<level>`, where the key is a generated group's dependency tag on the root
   * (core 10, coil 17, material3-pickers 18, material3-overlays 19, an app's components group 100),
   * `extras` (core's hand-written extras, §33.2) or `values` (the values lock). Not a `const`: every
   * constant here is a feature name (a JVM test holds them to [requirements]).
   */
  public val COMPOSE_PREFIX: String get() = "keliver.compose."

  /**
   * The names a host declares for a generated group (or the values lock) whose renderers it installs,
   * generated at [level]: `keliver.compose.<key>@1` up to `keliver.compose.<key>@<level>`, every level
   * it implements, as for any feature. Pass the group's generated host constants:
   * `compose(ComposeApi.KEY, ComposeApi.LEVEL)` (`dev.keliver.compose.core.composeui.api.ComposeApi`
   * for core, and `ExtrasApi` beside it for core's extras). The host's bundle gate then admits a bundle
   * whose signed `keliver.compose` needs at most that level of [key]; a group a host declares nothing
   * of is level 0, and a bundle that needs any level of it is refused. A guest may read the same names
   * from [LocalHostFeatures].
   */
  public fun compose(key: String, level: Int): Set<String> {
    require(isComposeKey(key)) { "a generated-API key is a dependency tag (1 to 2000), 'extras' or 'values', not '$key'" }
    require(level >= 1) { "a generated-API level is at least 1, not $level" }
    return (1..level).mapTo(LinkedHashSet()) { "$COMPOSE_PREFIX$key@$it" }
  }

  /** Whether [name] is a generated-API level ([compose]'s form), which Keliver defines without listing in [all]. */
  public fun isComposeLevel(name: String): Boolean {
    if (!name.startsWith(COMPOSE_PREFIX)) return false
    val rest = name.removePrefix(COMPOSE_PREFIX)
    val key = rest.substringBefore('@', missingDelimiterValue = "")
    val level = rest.substringAfter('@', missingDelimiterValue = "")
    return isComposeKey(key) && level.isNotEmpty() && level.first() != '0' && level.length <= 9 && level.all { it in '0'..'9' }
  }

  private fun isComposeKey(key: String): Boolean = key == "values" || key == "extras" ||
    (key.isNotEmpty() && key.first() != '0' && key.length <= 4 && key.all { it in '0'..'9' } && key.toInt() <= 2000)

  /**
   * For each feature in [declared] whose requirements [declared] does not meet, the features it
   * lacks. Empty when every declared feature has what it requires. Names Keliver does not define
   * (an app's own features) are not checked.
   */
  public fun missingRequirements(declared: Set<String>): Map<String, Set<String>> =
    missingRequirements(declared, requirements)

  internal fun missingRequirements(
    declared: Set<String>,
    requirements: Map<String, Set<String>>,
  ): Map<String, Set<String>> = buildMap {
    for (feature in declared) {
      val missing = requirements[feature].orEmpty() - declared
      if (missing.isNotEmpty()) put(feature, missing)
    }
  }
}
