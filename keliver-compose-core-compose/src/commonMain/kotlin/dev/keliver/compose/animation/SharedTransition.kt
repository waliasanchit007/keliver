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
@file:OptIn(ExperimentalSubclassOptIn::class, KeliverGeneratedApi::class, KeliverGuestSharedTransitionImplementation::class)

package dev.keliver.compose.animation

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.remember
import androidx.compose.ui.geometry.Rect
import dev.keliver.compose.ExperimentalKeliverHostFeaturesApi
import dev.keliver.compose.KeliverHostFeatures
import dev.keliver.compose.LocalHostFeatures
import dev.keliver.compose.animation.core.FiniteAnimationSpec
import dev.keliver.compose.core.compose.ExtraSharedElementImpl
import dev.keliver.compose.core.compose.ExtraSharedTransitionLayout
import dev.keliver.compose.foundation.layout.Box
import dev.keliver.compose.internal.ModifierGuestConnectionElement
import dev.keliver.compose.internal.ModifierSharedElement
import dev.keliver.compose.ui.Modifier
import dev.keliver.compose.ui.unit.IntSize
import dev.keliver.compose.wire.KeliverGeneratedApi
import kotlin.math.abs
import kotlin.math.floor

// MS4-48 slice 1 (docs/COMPOSE_GENERATOR_DESIGN.md §42): shared elements within one screen. The host runs Compose's real
// `SharedTransitionLayout` and `sharedElement`; this file is the guest's side of them: the scope Compose gives the content,
// the `sharedElement` modifier, and `rememberSharedContentState`. Slice 2 adds `sharedBounds` and the other modifiers (they are
// error stubs here, with their message), and the host-state reads (`isTransitionActive`, `isMatchFound`) are slice 6.

/**
 * Implementing one of the types below in a guest is an error (K13, design §42.3): Compose calls them back while it lays out or
 * draws (`SharedContentConfig.isEnabled`, `OverlayClip.getClipPath`, `PlaceholderSize.calculateSize`), and the guest answers a
 * message later. Opting in is no escape: `sharedElement` refuses anything but the host-made presets.
 */
@RequiresOptIn(
  level = RequiresOptIn.Level.ERROR,
  message = "Keliver: a guest cannot implement SharedContentConfig, OverlayClip or PlaceholderSize: Compose calls them while it " +
    "lays out or draws a shared element (K13), and the guest answers a message later. Enable or disable an element by adding the " +
    "modifier or not from guest state, leave clipInOverlayDuringTransition out and size with PlaceholderSize.ContentSize or " +
    "PlaceholderSize.AnimatedSize. (docs/COMPOSE_GENERATOR_DESIGN.md §42.3)",
)
@Retention(AnnotationRetention.BINARY)
@Target(AnnotationTarget.CLASS)
public annotation class KeliverGuestSharedTransitionImplementation

/**
 * As Compose's `BoundsTransform`: the animation spec of a shared element's bounds. Slice 1 sends only Compose's default,
 * [SharedTransitionDefaults.BoundsTransform]; a spec of your own arrives with slice 2 (design §42.3: it is probed in the guest).
 */
public fun interface BoundsTransform {
  public fun createAnimationSpec(initialBounds: Rect, targetBounds: Rect): FiniteAnimationSpec<Rect>
}

/** As Compose's `SharedTransitionDefaults`. */
public object SharedTransitionDefaults {
  /** Compose's default bounds transform (a spring): the only one slice 1 sends. */
  public val BoundsTransform: BoundsTransform = dev.keliver.compose.animation.BoundsTransform { _, _ -> error("Keliver: the default BoundsTransform runs on the host") }
}

/**
 * The guest's `SharedTransitionScope`, as far as slice 1 goes: [sharedElement] and [rememberSharedContentState]. The scope is
 * made per `SharedTransitionLayout` call, so two layouts' scopes are two objects, as in Compose.
 */
@Stable
public interface SharedTransitionScope {
  /** The size of the space a shared element keeps in its parent during a transition: the two host presets only. */
  @SubclassOptInRequired(KeliverGuestSharedTransitionImplementation::class)
  public interface PlaceholderSize {
    public fun calculateSize(contentSize: IntSize, animatedSize: IntSize): IntSize

    public companion object {
      /** The parent sees the animated size, and re-lays out its children as it changes. */
      public val AnimatedSize: PlaceholderSize = object : PlaceholderSize {
        override fun calculateSize(contentSize: IntSize, animatedSize: IntSize): IntSize = animatedSize
      }

      /** The parent keeps the content's size: the initial size before the animation, the target after it. */
      public val ContentSize: PlaceholderSize = object : PlaceholderSize {
        override fun calculateSize(contentSize: IntSize, animatedSize: IntSize): IntSize = contentSize
      }
    }
  }

  /** The clip a shared element has in the overlay: the default only (slice 2 adds `OverlayClip(shape)`). */
  @SubclassOptInRequired(KeliverGuestSharedTransitionImplementation::class)
  public interface OverlayClip

  /** As Compose's: how long the element is enabled and what to do when it is disposed amid an animation. Not built (K13). */
  @SubclassOptInRequired(KeliverGuestSharedTransitionImplementation::class)
  public interface SharedContentConfig

  /** As Compose's `SharedContentState`: the key a shared element is matched by. The host-state members are slice 6. */
  public class SharedContentState internal constructor(public val key: Any) {
    @Deprecated(
      "Keliver: `isMatchFound` is host state the guest cannot read yet (design §42.3: a G2 observed field in slice 6). " +
        "Decide from guest state which of the two elements is shown.",
      level = DeprecationLevel.ERROR,
    )
    @dev.keliver.compose.KeliverErrorStub
    public val isMatchFound: Boolean
      get() = throw UnsupportedOperationException()

    @Deprecated(
      "Keliver: `clipPathInOverlay` is a host Path the guest cannot read (design §42.3). Clip the element itself with Modifier.clip(shape).",
      level = DeprecationLevel.ERROR,
    )
    @dev.keliver.compose.KeliverErrorStub
    public val clipPathInOverlay: Any?
      get() = throw UnsupportedOperationException()

    @Deprecated(
      "Keliver: `parentSharedContentState` is host state the guest cannot read (design §42.3).",
      level = DeprecationLevel.ERROR,
    )
    @dev.keliver.compose.KeliverErrorStub
    public val parentSharedContentState: SharedContentState?
      get() = throw UnsupportedOperationException()

    @Deprecated(
      "Keliver: `prepareTransitionWithInitialVelocity` is a command to the host's transition (design §42.3: slice 6).",
      level = DeprecationLevel.ERROR,
    )
    @dev.keliver.compose.KeliverErrorStub
    public fun prepareTransitionWithInitialVelocity(initialVelocity: Any?): Unit = throw UnsupportedOperationException()
  }

  @Deprecated(
    "Keliver: `isTransitionActive` is host state the guest cannot read yet (design §42.3: a G2 observed field in slice 6). " +
      "Decide from guest state (the target that changed) instead.",
    level = DeprecationLevel.ERROR,
  )
  @dev.keliver.compose.KeliverErrorStub
  public val isTransitionActive: Boolean
    get() = throw UnsupportedOperationException()

  /**
   * As Compose's `Modifier.sharedElement`: the element with [sharedContentState]'s key is shared between the
   * [animatedVisibilityScope] that shows it and the one that hides it (two `AnimatedVisibility`s, or the contents of one
   * `AnimatedContent`), in this scope's layout. [boundsTransform] and [clipInOverlayDuringTransition] can only be Compose's
   * defaults in this slice, and [placeholderSize] one of its two presets.
   */
  public fun Modifier.sharedElement(
    sharedContentState: SharedContentState,
    animatedVisibilityScope: AnimatedVisibilityScope,
    boundsTransform: BoundsTransform = SharedTransitionDefaults.BoundsTransform,
    placeholderSize: PlaceholderSize = PlaceholderSize.ContentSize,
    renderInOverlayDuringTransition: Boolean = true,
    zIndexInOverlay: Float = 0f,
    clipInOverlayDuringTransition: OverlayClip = ParentClip,
  ): Modifier

  /** Creates and remembers a [SharedContentState] for [key]: a String, a number, an enum, or any object (matched by `equals`, as in Compose). */
  @Composable
  public fun rememberSharedContentState(key: Any): SharedContentState = remember(key) { SharedContentState(key) }

  @Deprecated(
    "Keliver: a `SharedContentConfig` decides `isEnabled` while Compose lays out, which the guest cannot answer (K13). " +
      "Enable or disable the element by adding the modifier or not from guest state (design §42.3).",
    level = DeprecationLevel.ERROR,
  )
  @dev.keliver.compose.KeliverErrorStub
  @Composable
  public fun rememberSharedContentState(key: Any, config: SharedContentConfig): SharedContentState = throw UnsupportedOperationException()

  @Deprecated(
    "Keliver: `sharedBounds` is not in the guest yet. Use sharedElement for an element that keeps its content (design §42).",
    level = DeprecationLevel.ERROR,
  )
  @dev.keliver.compose.KeliverErrorStub
  public fun Modifier.sharedBounds(sharedContentState: Any?, animatedVisibilityScope: Any?, enter: Any? = null, exit: Any? = null, boundsTransform: Any? = null, resizeMode: Any? = null, placeholderSize: Any? = null, renderInOverlayDuringTransition: Any? = null, zIndexInOverlay: Any? = null, clipInOverlayDuringTransition: Any? = null): Modifier =
    throw UnsupportedOperationException()

  @Deprecated(
    "Keliver: `sharedElementWithCallerManagedVisibility` is not in the guest yet. Use sharedElement inside AnimatedVisibility or " +
      "AnimatedContent, whose scope says when the element is visible (design §42).",
    level = DeprecationLevel.ERROR,
  )
  @dev.keliver.compose.KeliverErrorStub
  public fun Modifier.sharedElementWithCallerManagedVisibility(sharedContentState: Any?, visible: Any?, boundsTransform: Any? = null, placeholderSize: Any? = null, renderInOverlayDuringTransition: Any? = null, zIndexInOverlay: Any? = null, clipInOverlayDuringTransition: Any? = null): Modifier =
    throw UnsupportedOperationException()

  @Deprecated("Keliver: `skipToLookaheadSize` is not in the guest yet. Leave it out (design §42).", level = DeprecationLevel.ERROR)
  @dev.keliver.compose.KeliverErrorStub
  public fun Modifier.skipToLookaheadSize(enabled: Any? = null): Modifier = throw UnsupportedOperationException()

  @Deprecated("Keliver: `skipToLookaheadPosition` is not in the guest yet. Leave it out (design §42).", level = DeprecationLevel.ERROR)
  @dev.keliver.compose.KeliverErrorStub
  public fun Modifier.skipToLookaheadPosition(enabled: Any? = null): Modifier = throw UnsupportedOperationException()

  @Deprecated("Keliver: `renderInSharedTransitionScopeOverlay` is not in the guest yet. Leave it out (design §42).", level = DeprecationLevel.ERROR)
  @dev.keliver.compose.KeliverErrorStub
  public fun Modifier.renderInSharedTransitionScopeOverlay(zIndexInOverlay: Any? = null, renderInOverlay: Any? = null): Modifier = throw UnsupportedOperationException()

  @Deprecated("Keliver: `OverlayClip(shape)` is not in the guest yet. Leave clipInOverlayDuringTransition out (design §42).", level = DeprecationLevel.ERROR)
  @dev.keliver.compose.KeliverErrorStub
  @Suppress("ktlint:standard:function-naming")
  public fun OverlayClip(clipShape: Any?): Nothing = throw UnsupportedOperationException()
}

/** Compose's default `clipInOverlayDuringTransition`: the clip of the parent `sharedBounds`, if any. */
internal object ParentClipImpl : SharedTransitionScope.OverlayClip

internal val ParentClip: SharedTransitionScope.OverlayClip = ParentClipImpl

/** A guest's refusal, reported in the debug/release way of design §37 where the modifier reaches its widget. */
private fun refused(message: String): Modifier = Modifier.then(ModifierGuestConnectionElement(message))

/**
 * A number's canonical text, by value: a whole value prints as an integer (`2.0` is "2", `-0.0` is "0"); a fractional one goes
 * through its own `toString()` first (so `0.1f` is "0.1", not the Double 0.10000000149011612 on the JVM). Null for NaN and infinities.
 */
private fun numberKey(key: Number): String? {
  if (key is Long) return key.toString()
  val d = key.toString().toDoubleOrNull() ?: return null
  if (d.isNaN() || d.isInfinite()) return null
  val a = abs(d)
  // A whole value up to the Long range prints by integer text (`toLong()` is exact there). Beyond it, no text is the same on every guest.
  if (d == floor(d)) return if (a < 9.2e18) d.toLong().toString() else null
  // A fractional value prints by its shortest text, which the JVM and JS agree on only where neither uses exponent form.
  return if (a >= 1e-3 && a < 1e7) d.toString() else null
}

/** Why [numberKey] refused a number: it has no value to key by, or it lies where the guests print it differently. */
private fun numberRefusal(key: Number): String {
  val d = key.toString().toDoubleOrNull()
  return if (d == null || d.isNaN() || d.isInfinite()) {
    "NaN and infinities have no numeric value to key by"
  } else {
    "it is outside the range numbers key the same on every guest"
  }
}

internal class SharedTransitionScopeImpl(private val sends: Boolean) : SharedTransitionScope {
  /**
   * The ids of the keys that are not a String, a number or an enum: by `equals`, as Compose's own map (design §42.2, decision 5).
   * Never pruned: it grows by one entry per distinct object key this layout has seen (design §42.2, known limits).
   */
  private val ids = HashMap<Any, Int>()

  /**
   * The key's wire form, or null when it cannot cross (NaN or an infinity). Numbers key by their numeric value on every guest
   * (design §42.2): in the guest's JavaScript runtime a whole number is an `Int`, a `Double` and a `Float` at once, so its type
   * cannot be put on the wire; one rule on the JVM and JS makes `2`, `2L`, `2.0` and `2f` one key.
   */
  fun wireKey(key: Any): String? = when {
    key is String -> "s:$key"
    key is Number -> numberKey(key)?.let { "n:$it" }
    key is Boolean -> "b:$key"
    key is Enum<*> -> "e:${key::class.simpleName}:${key.name}"
    else -> "x:${ids.getOrPut(key) { ids.size }}"
  }

  override fun Modifier.sharedElement(
    sharedContentState: SharedTransitionScope.SharedContentState,
    animatedVisibilityScope: AnimatedVisibilityScope,
    boundsTransform: BoundsTransform,
    placeholderSize: SharedTransitionScope.PlaceholderSize,
    renderInOverlayDuringTransition: Boolean,
    zIndexInOverlay: Float,
    clipInOverlayDuringTransition: SharedTransitionScope.OverlayClip,
  ): Modifier {
    // A host without the feature draws the content with no shared elements, as the layout is a Box there.
    if (!sends) return this
    val placeholder = when {
      placeholderSize === SharedTransitionScope.PlaceholderSize.ContentSize -> 0
      placeholderSize === SharedTransitionScope.PlaceholderSize.AnimatedSize -> 1
      else -> return this.then(
        refused(
          "Keliver: Modifier.sharedElement was given a PlaceholderSize the guest implemented, which cannot work: Compose calls " +
            "it while it lays out (K13). It was left out, so the element is not shared. Use PlaceholderSize.ContentSize or " +
            "PlaceholderSize.AnimatedSize. (docs/COMPOSE_GENERATOR_DESIGN.md §42.3)",
        ),
      )
    }
    if (boundsTransform !== SharedTransitionDefaults.BoundsTransform) {
      return this.then(
        refused(
          "Keliver: Modifier.sharedElement was given a boundsTransform of its own, which does not cross to the host yet. It was left " +
            "out, so the element is not shared. Leave it out for Compose's default. (docs/COMPOSE_GENERATOR_DESIGN.md §42.3)",
        ),
      )
    }
    if (clipInOverlayDuringTransition !== ParentClip) {
      return this.then(
        refused(
          "Keliver: Modifier.sharedElement was given a clipInOverlayDuringTransition the guest implemented, which cannot work: " +
            "Compose calls it while it draws (K13). It was left out, so the element is not shared. Leave it out for " +
            "Compose's default. (docs/COMPOSE_GENERATOR_DESIGN.md §42.3)",
        ),
      )
    }
    val key = wireKey(sharedContentState.key) ?: return this.then(
      refused(
        "Keliver: Modifier.sharedElement was given the key ${sharedContentState.key}, which is not a number that can be compared " +
          "(${(sharedContentState.key as? Number)?.let { numberRefusal(it) } ?: "it cannot cross"}). It was left out, so the element is not shared. " +
          "(docs/COMPOSE_GENERATOR_DESIGN.md §42.2)",
      ),
    )
    return this.then(
      ModifierSharedElement(layout = this@SharedTransitionScopeImpl, visibility = animatedVisibilityScope) { layoutDistance, visibilityDistance ->
        ExtraSharedElementImpl(
          kind = 0,
          key = key,
          layout = layoutDistance,
          visibility = visibilityDistance,
          visible = true,
          boundsTransform = "",
          placeholderSize = placeholder,
          renderInOverlayDuringTransition = renderInOverlayDuringTransition,
          zIndexInOverlay = zIndexInOverlay,
        )
      },
    )
  }
}

/** Whether the host this composition is shown on renders shared elements; if it does not, says so once. */
@OptIn(ExperimentalKeliverHostFeaturesApi::class)
@Composable
private fun hostSharesElements(): Boolean {
  val declared = KeliverHostFeatures.SHARED_TRANSITION_1 in LocalHostFeatures.current
  if (!declared && !reportedNoFeature) {
    // Once per guest, which is once per host (a guest runs on one host), not once per layout.
    reportedNoFeature = true
    println("keliver: `SharedTransitionLayout` needs the host feature ${KeliverHostFeatures.SHARED_TRANSITION_1}, which this host has not declared; the content is laid out with no shared elements.")
  }
  return declared
}

private var reportedNoFeature = false

/**
 * As `androidx.compose.animation.SharedTransitionLayout`: a layout (a `Box`) whose [content] runs in a [SharedTransitionScope].
 * Built on the host's real `SharedTransitionLayout`: lookahead, matching, the bounds animation and the overlay are Compose's own,
 * and nothing crosses the bridge while a transition runs.
 */
// The two branches are one host's whole life (its features do not change), so the slot's state is not lost between them.
@Suppress("ktlint:compose:content-slot-reused")
@Composable
public fun SharedTransitionLayout(
  modifier: Modifier = Modifier,
  content: @Composable SharedTransitionScope.() -> Unit,
) {
  val sends = hostSharesElements()
  // This call's own scope (no singleton): two layouts' scopes are two objects.
  val scope = remember(sends) { SharedTransitionScopeImpl(sends) }
  if (!sends) {
    // What it is in Compose, with nothing shared: at rest the screen is the same.
    Box(modifier) { scope.content() }
    return
  }
  ExtraSharedTransitionLayout(modifier = modifier) {
    ProvideScope(LocalSharedTransitionScopes, scope) { scope.content() }
  }
}
