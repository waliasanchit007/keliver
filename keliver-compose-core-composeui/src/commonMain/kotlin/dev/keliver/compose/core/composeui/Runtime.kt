/*
 * Copyright (C) 2021 Square, Inc.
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
@file:OptIn(KeliverFrameWidgetApi::class)

package dev.keliver.compose.core.composeui

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.gestures.ScrollableState
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.staggeredgrid.LazyStaggeredGridState
import androidx.compose.foundation.pager.PagerState
import androidx.compose.material3.carousel.CarouselState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.currentComposer
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextMeasurer
import dev.keliver.Modifier as KeliverModifier
import dev.keliver.RedwoodCodegenApi
import dev.keliver.compose.wire.AnnotatedStringWire
import dev.keliver.widget.FrameOrigin
import dev.keliver.widget.KeliverFrameWidgetApi
import dev.keliver.widget.LaidOutItems
import dev.keliver.widget.PlaceholderText
import dev.keliver.widget.TextLine
import dev.keliver.widget.TextLines
import dev.keliver.widget.Widget
import dev.keliver.widget.compose.FrameListening
import dev.keliver.widget.compose.KeepRootUriHandler
import dev.keliver.widget.compose.LocalHostInput
import dev.keliver.widget.compose.ProvideRootObjects
import dev.keliver.widget.compose.keliverVisualModifierApplier
import dev.keliver.widget.compose.observeHostInput
import kotlin.reflect.KClass
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/** A generated renderer: it applies its own generated modifiers and serves lambda modifiers' events. */
public interface GeneratedWidget {
  public var modifierEventSink: ((Int) -> Unit)?
}

/**
 * MS4-17b (docs/COMPOSE_GENERATOR_DESIGN.md §31): a generated renderer of a widget that is an extension of its parent's
 * scope (`SingleChoiceSegmentedButtonRowScope.SegmentedButton`, `RowScope.NavigationBarItem`, `TooltipScope.PlainTooltip`).
 * [ScopedChildren.Render] calls [RenderIn] with the real scope object the parent's content lambda received, and the
 * renderer calls Compose's function on it; with no such parent it takes the nearest enclosing scope of its type
 * ([nearestScope]), as Kotlin resolves an implicit receiver. With none at all (the root, a retained entry, no slot
 * above it that gives that scope) the scope is null and the renderer draws nothing and reports once
 * ([reportMissingScope]).
 */
@RedwoodCodegenApi
public interface ScopeReceiving {
  @Suppress("ktlint:compose:modifier-naming")
  @Composable
  public fun RenderIn(scope: Any?, incoming: Modifier)
}

/**
 * §31: a scope-receiving widget was composed where its parent's slot does not give the scope it extends (a guest that
 * captured a scope and used it inside another container, or a widget outside any parent). Nothing is drawn; reported once.
 */
@RedwoodCodegenApi
public fun reportMissingScope(widget: String, scope: String, got: Any?) {
  reportMismatchOnce(
    "$widget: composed where no enclosing slot gives a $scope (its direct parent's gives ${got?.let { it::class.simpleName } ?: "no scope"}; " +
      "a scope-receiving widget takes the nearest enclosing one, design §31); nothing drawn",
  )
}

/**
 * A widget whose remote state ([parameter]) came as a wire of another state class, or never came: the host has no state of the
 * class the widget takes, so nothing is drawn; reported once. Only a faulty guest does either (its API gives each widget its own
 * class, and always sends it).
 */
@RedwoodCodegenApi
public fun reportStateOfAnotherClass(widget: String, parameter: String) {
  reportMismatchOnce("$widget: the state for '$parameter' was not sent or is of another class; nothing drawn")
}

@RedwoodCodegenApi
public fun reportRefusedModifier(modifier: String) {
  // Without Compose's own message, which quotes the number.
  reportMismatchOnce("modifier $modifier: Compose refuses a value it was given (a negative or a zero one); it is left out")
}

/**
 * [block] applies one modifier to [m]. Compose refuses some numbers when the modifier is made (a negative padding, a zero weight):
 * a bundle can send them and a released host cannot be patched, so the modifier is left out and reported.
 */
@RedwoodCodegenApi
public inline fun harmlessModifier(m: Modifier, modifier: String, block: () -> Modifier): Modifier = try {
  block()
} catch (e: IllegalArgumentException) {
  reportRefusedModifier(modifier)
  m
}

/**
 * §31/§40: a scoped MODIFIER (`menuAnchor`, the carousel's masks) was applied where no enclosing slot gives its scope. The widget
 * is drawn; only the element is left out. Reported once.
 */
@RedwoodCodegenApi
public fun reportMissingModifierScope(modifier: String, scope: String, got: Any?) {
  reportMismatchOnce(
    "$modifier: applied where no enclosing slot gives a $scope (its direct parent's gives ${got?.let { it::class.simpleName } ?: "no scope"}; " +
      "a scoped modifier takes the nearest enclosing one, design §31); the widget is drawn without this element",
  )
}

/** One link of the chain of scopes the slots above a widget gave (nearest first). */
private class ScopeNode(val scope: Any, val parent: ScopeNode?)

private val LocalScopeChain = compositionLocalOf<ScopeNode?> { null }

/** Where a window's slot begins on the chain (a sheet's, a dialog's, a popup's). It is no scope of any type, so no count sees it. */
private object WindowEdge

/**
 * [content] is laid out in a window of its own, so a scope from outside is not in its layout tree ([EnclosingScope.sameWindow]).
 * Every window's slot goes through it, and so does a slot Compose opens in a popup although its widget is no window (a `TooltipBox`'s
 * tooltip), which generated code wraps in it. A density the guest provided around it holds inside too (§61): Android's windows start again
 * from the display's.
 */
@RedwoodCodegenApi
@Composable
public fun InItsOwnWindow(content: @Composable () -> Unit) {
  val outside = LocalScopeChain.current
  val edge = remember(outside) { ScopeNode(WindowEdge, outside) }
  CompositionLocalProvider(
    LocalScopeChain provides edge,
    LocalDensity provides (LocalGuestDensity.current ?: LocalDensity.current),
    content = content,
  )
}

/**
 * The scope types some scope-receiving renderer needs (each group's widget factory registers its own). Only a slot whose
 * scope is one of these provides it down the composition ([ScopedChildren.Render]); every other slot adds nothing.
 */
@RedwoodCodegenApi
public object ScopeChain {
  private var needed: List<KClass<*>> = emptyList()

  public fun need(vararg types: KClass<*>) {
    needed = (needed + types).distinct()
  }

  internal fun isNeeded(scope: Any): Boolean = needed.any { it.isInstance(scope) }
}

/**
 * MS4-17h (design §40): a group based on core declares scoped modifiers of its own (`ExposedDropdownMenuBoxScope.menuAnchor`
 * in material3-overlays), which core's generated `applyScoped` cannot name. The group's widget factory registers one handler;
 * `applyScoped` asks each for an element it does not know. The handler resolves the element's scope as [nearestScope] does (the
 * parent slot's scope, else the nearest enclosing slot's of its type), so a field wrapped in a `Column`, or an icon in a
 * `trailingIcon` slot, still finds the box's scope, as Kotlin resolves an implicit receiver.
 */
@RedwoodCodegenApi
public interface ScopedModifierHandler {
  /**
   * [modifier] with [element] applied on the nearest scope of its type; with no such scope the element is reported once
   * ([reportMissingScope]) and [modifier] is returned as is. Null when this handler does not know the element.
   */
  @Composable
  public fun apply(modifier: Modifier, element: KeliverModifier.ScopedElement, scope: Any?): Modifier?
}

/**
 * The registered [ScopedModifierHandler]s; registering one twice is one registration. Registration happens when a group's
 * widget factory is created, on the main thread before any widget of the group is composed, so the plain `var` (copied on
 * write, as [ScopeChain] does) needs no synchronization; a registration from another thread would need an atomic.
 */
@RedwoodCodegenApi
public object ScopedModifiers {
  private var handlers: List<ScopedModifierHandler> = emptyList()

  public fun register(handler: ScopedModifierHandler) {
    if (handler !in handlers) handlers = handlers + handler
  }

  /**
   * [modifier] with [element] applied by the handler that knows it. An element no handler knows is core's own scoped element
   * whose scope is not the parent's (as before), so it is left off here; a handler's own element with no scope is reported by it.
   */
  @Composable
  internal fun apply(element: KeliverModifier.ScopedElement, scope: Any?, modifier: Modifier = Modifier): Modifier {
    for (h in handlers) h.apply(modifier, element, scope)?.let { return it }
    return modifier
  }
}

/**
 * The scope a scope-receiving widget is called on: [scope] (its parent's slot's) when it is a [type], else the nearest
 * enclosing slot's that is one, as Kotlin resolves an implicit receiver (`NavigationBar { AnimatedVisibility(v) {
 * NavigationBarItem(…) } }` calls the item on the bar's `RowScope`). Null when no enclosing slot gives one.
 */
@RedwoodCodegenApi
@Composable
public fun nearestScope(scope: Any?, type: KClass<*>): Any? {
  if (scope != null && type.isInstance(scope)) return scope
  var node = LocalScopeChain.current
  while (node != null) {
    if (type.isInstance(node.scope)) return node.scope
    node = node.parent
  }
  return null
}

/**
 * MS4-48 (design §42.2): the [index]-th enclosing scope of [type], counting from the nearest (0). A shared-element modifier names
 * its `SharedTransitionScope` and `AnimatedVisibilityScope` this way: the guest computed the distance where the widget carrying the
 * modifier is emitted, one link per scope of that type it enclosed. Null when the chain has fewer.
 */
@Composable
internal fun nthScope(type: KClass<*>, index: Int): EnclosingScope? {
  var node = LocalScopeChain.current
  var remaining = index
  var sameWindow = true
  while (node != null) {
    if (node.scope === WindowEdge) sameWindow = false
    if (type.isInstance(node.scope)) {
      if (remaining == 0) return EnclosingScope(node.scope, sameWindow)
      remaining--
    }
    node = node.parent
  }
  return null
}

/** A scope of the chain, and whether it is in the window that asks: the coordinates of two windows have nothing to do with each other. */
internal class EnclosingScope(val scope: Any, val sameWindow: Boolean)

/**
 * What NF5's recorder asks of a generated renderer at the `ready` edge (docs/SHOW_BEFORE_COMPUTE.md
 * 2.3, 5.2): [FrameOrigin] (the scrollers the renderer carries: its own lazy list, or a
 * `verticalScroll` or `horizontalScroll` modifier; none registered means nothing scrolls, so at its
 * origin), [TextLines] (a string property the renderer draws answers from its layout; one the config
 * lists as never drawn answers with its own line lengths; anything else answers null, which blocks
 * the write) and [LaidOutItems] (which rows of a lazy list the host laid out). The state lives in
 * [frameHooks], which a renderer only allocates when it has something to report.
 *
 * Generated code only, and so outside the API check: the recorder reaches it as the widget
 * interfaces it implements, behind `KeliverFrameWidgetApi`.
 */
@RedwoodCodegenApi
public interface FrameReporting :
  FrameOrigin,
  TextLines,
  LaidOutItems {
  /** What the recorder reads from this renderer; null until a scroller, a lazy list or a text layout reports. */
  public var frameHooks: FrameHooks?

  override val atOrigin: Boolean get() = frameHooks?.atOrigin ?: true

  override fun lines(propertyTag: Int): List<List<TextLine>>? = null

  /** Null unless the renderer overrides it for the property it draws (the generated text does). */
  override fun unmeasuredReason(propertyTag: Int): String? = null

  override fun laidOutItems(childrenTag: Int): IntRange? = frameHooks?.laidOutItems(childrenTag)
}

/** [FrameReporting.frameHooks], created on first use. */
@RedwoodCodegenApi
public fun FrameReporting.hooks(): FrameHooks = frameHooks ?: FrameHooks().also { frameHooks = it }

/**
 * What one generated renderer reports to the recorder: the scroll states of the scrollers it carries,
 * which rows of its lazy list the host laid out, and the layout of the text it draws. Read on the UI
 * thread, after a layout pass.
 */
@RedwoodCodegenApi
public class FrameHooks {
  private var scrolls: ArrayList<ScrollableState>? = null
  private var lazyRows: HashMap<Int, () -> IntRange>? = null
  private var layout: TextLayoutResult? = null
  private var layoutLines: List<TextLine>? = null
  private var linesComputed = false
  private var tracked = false
  private var listener: ((TextLayoutResult) -> Unit)? = null

  /**
   * The string the text composed last, while a recorder listens (set by the renderer's composition, [composed]); null when
   * it is not in the composition (never was, or [dispose]d). Held only to tell a text that composed (drawn, or about to
   * be) from one that is not in the composition (draws nothing), and compared with nothing: only whether it is set matters.
   */
  private var composedText = false

  /** The renderer composed its text with [text] (a side effect of the composition, so after it, before the layout). */
  @Suppress("UNUSED_PARAMETER")
  public fun composed(text: String) {
    composedText = true
  }

  internal companion object {
    /** What a text renderer answers from while it was never composed (it has no hooks of its own): not in the composition. */
    val NotComposed: FrameHooks = FrameHooks()
  }

  /** A scroller attached: its position is part of [atOrigin] until [unregisterScroll]. */
  public fun registerScroll(state: ScrollableState) {
    (scrolls ?: ArrayList<ScrollableState>(1).also { scrolls = it }).add(state)
  }

  public fun unregisterScroll(state: ScrollableState) {
    scrolls?.remove(state)
  }

  /**
   * True when every registered scroller is at its first item or at 0 and not moving (scrolled by a
   * pixel is not; neither is a scroller a fling or an animated scroll is still moving, which a
   * position read at this instant would call the origin). A scroller of a kind this does not know is
   * not at its origin: it fails closed.
   */
  public val atOrigin: Boolean get() = scrolls?.all { it.atOrigin() } ?: true

  /** The lazy list's [childrenTag] group reports which of its guest rows the host laid out, as [rows] says. */
  public fun registerLazyRows(childrenTag: Int, rows: () -> IntRange) {
    (lazyRows ?: HashMap<Int, () -> IntRange>(1).also { lazyRows = it })[childrenTag] = rows
  }

  /** The positions laid out in the group [childrenTag], or null when it is no lazy group of this renderer. */
  public fun laidOutItems(childrenTag: Int): IntRange? = lazyRows?.get(childrenTag)?.invoke()

  /**
   * Why [drawnLines] is null although the text was laid out: `"height"` when a placeholder of its
   * lines would not come out as tall (see [toTextLines]); null otherwise.
   */
  public var unmeasuredReason: String? = null
    private set

  /**
   * The `onTextLayout` of the text this renderer draws, while [listening] listens: keeps the latest
   * layout. Once the recorder is done it drops what it kept and keeps nothing more, and
   * [FrameListening.releaseAll] drops it too (a text that does not lay out again would hold it).
   */
  public fun textLayoutListener(listening: FrameListening): (TextLayoutResult) -> Unit =
    listener ?: { result: TextLayoutResult ->
      if (!listening.isListening) {
        release()
      } else {
        if (!tracked) {
          tracked = true
          listening.track(releaseFn)
          trackedIn = listening
        }
        if (result !== layout) {
          layout = result
          layoutLines = null
          linesComputed = false
          unmeasuredReason = null
        }
      }
    }.also { listener = it }

  private val releaseFn: () -> Unit = ::release
  private var trackedIn: FrameListening? = null

  /** The text this renderer draws left the composition: its layout goes, and it leaves the listening. */
  public fun dispose() {
    trackedIn?.untrack(releaseFn)
    trackedIn = null
    release()
  }

  private fun release() {
    composedText = false
    layout = null
    layoutLines = null
    linesComputed = false
    unmeasuredReason = null
    tracked = false
  }

  /**
   * The lines of the drawn string [text], as one entry; null when it has not been laid out, when the
   * layout is of another string than the property now holds, or when a placeholder of these lines
   * would not have this text's height (see [toTextLines]; [unmeasuredReason] then says `height`).
   */
  public fun drawnLines(text: String?): List<List<TextLine>>? {
    val result = layout
    if (result == null) {
      // U82: no layout. A text that is composed (composedText) and has none is drawn and not measured, or its layout is
      // pending: it blocks (fail closed). One that is not in the composition (never composed: a TextField's placeholder under
      // a floating label, a collapsed extended FAB's text, a chip's label, the content of a hidden AnimatedVisibility; or
      // composed and since left it) draws nothing, so its placeholder is its own line lengths, as a description's, and
      // nothing moves. The recorder decides two frames after the ready edge's batch (FrameLayoutWatch), so a text that is
      // going to compose has by then. Once the text composes and lays out, the layout answers.
      return if (!composedText && text != null) plainTextLines(text) else null
    }
    if (text == null || result.layoutInput.text.text != text) {
      unmeasuredReason = null
      return null
    }
    if (!linesComputed) {
      layoutLines = result.toTextLines()
      unmeasuredReason = if (layoutLines == null) "height" else null
      linesComputed = true
    }
    return layoutLines?.let(::listOf)
  }

  /**
   * MS4-36 slice 2b: [drawnLines] for an `AnnotatedString`, whose wire is `[text, [annotation…]]`. A `Shell` frame replaces
   * every string of that value, in document order (the fold's default for a value that has no `@TextPaths`): the text first,
   * then each annotation's kind, link target and tag. The text answers from its layout, as a plain String's does (a link or a
   * span does not change which lines the placeholder must have: the layout is of the styled text, and the placeholder is
   * measured in the text's base style, so a span that makes a line taller blocks the write as `height`). Every other string
   * answers with its own line lengths (it is not drawn). The placeholder of the text is shorter than the text, so the
   * host's parse skips the annotations whose range is then outside it, and the replaced kinds name no annotation at all:
   * what a `Shell` frame draws of an annotated string is its plain placeholder, and no link target is stored.
   *
   * Null when the wire is not `[string, array]` (the host draws such a value as the empty string; no lines to match), or
   * when the text has no measured layout ([drawnLines]).
   */
  public fun drawnAnnotatedLines(wire: AnnotatedStringWire?): List<List<TextLine>>? {
    val root = wire?.json as? JsonArray ?: return null
    val text = (root.getOrNull(0) as? JsonPrimitive)?.takeIf { it.isString }?.content ?: return null
    if (root.getOrNull(1) !is JsonArray) return null
    val drawn = drawnLines(text)?.single() ?: return null
    val strings = ArrayList<String>()
    root.stringsInOrder(strings)
    return listOf(drawn) + strings.drop(1).map { plainTextLines(it).single() }
  }
}

/** The strings of this value, in the order the fold's `replaceStrings` meets them (object values in their order). */
private fun JsonElement.stringsInOrder(into: MutableList<String>) {
  when (this) {
    is JsonPrimitive -> if (isString) into += content
    is JsonArray -> forEach { it.stringsInOrder(into) }
    is JsonObject -> values.forEach { it.stringsInOrder(into) }
  }
}

/** The lines of a string property this renderer does not draw as text (a description): its own. */
@RedwoodCodegenApi
public fun plainTextLines(text: String?): List<List<TextLine>> =
  if (text == null) emptyList() else listOf(text.split('\n').map { TextLine(0f, it.length, it.length) })

@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
private fun ScrollableState.atOrigin(): Boolean = !isScrollInProgress &&
  when (this) {
    is ScrollState -> value == 0
    is LazyListState -> firstVisibleItemIndex == 0 && firstVisibleItemScrollOffset == 0
    // MS4-36 slice 2 (FrameOrigin): the grids, the pagers and the carousels, at their first item or page, exactly.
    is LazyGridState -> firstVisibleItemIndex == 0 && firstVisibleItemScrollOffset == 0
    is LazyStaggeredGridState -> firstVisibleItemIndex == 0 && firstVisibleItemScrollOffset == 0
    is PagerState -> currentPage == 0 && currentPageOffsetFraction == 0f
    // A carousel exposes no offset: it snaps, so one that is not scrolling (checked above) is at an item.
    is CarouselState -> currentItem == 0
    else -> false
  }

/** How much of the line a placeholder may fill: below 1, so the placeholder never wraps where the text did not. */
private const val FILL = 0.95f

/**
 * The laid-out lines of this result, each with the placeholder characters that fit it in the text's
 * own style (`PlaceholderText.line`, measured by this result's own font resolver, density and style).
 *
 * Then the placeholder these lines make is laid out under the same constraints, and null is returned
 * unless it comes out as tall as this text (I4: nothing changes height at the swap). A line of a
 * script whose font has taller metrics than the placeholder's (Devanagari under Material's line
 * height is one pixel taller per line) cannot be matched by a placeholder of figure spaces, so a text
 * like that blocks the write instead of moving what is below it.
 */
@OptIn(KeliverFrameWidgetApi::class)
internal fun TextLayoutResult.toTextLines(): List<TextLine>? {
  val input = layoutInput
  val measurer = TextMeasurer(input.fontFamilyResolver, input.density, input.layoutDirection)
  fun width(characters: Int): Float {
    val laid = measurer.measure(
      AnnotatedString(PlaceholderText.line(characters)),
      style = input.style,
      softWrap = false,
      maxLines = 1,
    )
    return laid.getLineRight(0) - laid.getLineLeft(0)
  }

  // One measure of a long placeholder gives the average width of a character in this style; two or
  // three more settle the exact count, which is monotone in the width.
  val average = width(PROBE_CHARACTERS) / PROBE_CHARACTERS
  val lines = List(lineCount) { line ->
    val lineWidth = getLineRight(line) - getLineLeft(line)
    var characters = getLineEnd(line) - getLineStart(line)
    if (input.text.text.getOrNull(getLineEnd(line) - 1) == '\n') characters--
    val target = lineWidth * FILL
    var fit = if (average > 0f) (target / average).toInt().coerceIn(0, characters) else 0
    while (fit > 0 && width(fit) > target) fit--
    while (fit < characters && width(fit + 1) <= target) fit++
    // A line that is there at all keeps a character, so its line is not an empty one.
    if (fit == 0 && characters > 0 && lineWidth > 0f) fit = 1
    TextLine(lineWidth, characters, fit)
  }
  val placeholder = measurer.measure(
    AnnotatedString(lines.joinToString("\n") { PlaceholderText.line(it.placeholderChars) }),
    style = input.style,
    overflow = input.overflow,
    softWrap = input.softWrap,
    maxLines = input.maxLines,
    constraints = input.constraints,
  )
  return if (placeholder.size.height == size.height) lines else null
}

private const val PROBE_CHARACTERS = 50

/**
 * A property the guest has not sent yet (Redwood sends every property before the first frame).
 * Public for generated code only: a based group's renderers (coil's, MS4-03) use it too.
 */
@RedwoodCodegenApi
public object Unset

/**
 * A generated container's children (docs/COMPOSE_GENERATOR_DESIGN.md §9). Each child's scoped
 * modifiers (`weight`, `align`) are applied with the parent's real scope as receiver; a generated
 * child applies its own unscoped modifiers, and a legacy child gets the legacy visual modifiers,
 * as `ComposeWidgetChildren` gives them. Adapted from Redwood's `ComposeWidgetChildren` (hence
 * this file's Square notice).
 */
public class ScopedChildren : Widget.Children<@Composable (Modifier) -> Unit> {
  private var modifierTick by mutableIntStateOf(0)
  private val _widgets = mutableStateListOf<Widget<@Composable (Modifier) -> Unit>>()
  override val widgets: List<Widget<@Composable (Modifier) -> Unit>> get() = _widgets

  @Composable
  public fun Render(scope: Any?): Unit = Render(scope, false)

  /**
   * [Render], for a slot of a WINDOW ([window] true: a menu, a dialog, a sheet, a root of its own that the content's one touch
   * observer never sees): each child of this slot observes its pointers for the host, each as a source of its own (two fingers on two
   * children are one touch), when the host has a `HostInput` (NF5 B3b, docs/nf5-b2/DESIGN.md 3.4). Nothing is added without one,
   * and nothing is consumed or delayed. Generated code only (every generated host file opts into [RedwoodCodegenApi] by itself).
   */
  @Composable
  @RedwoodCodegenApi
  public fun Render(scope: Any?, window: Boolean) {
    // §41: the outermost Render of a root gives that root its registry of host-made nested-scroll connections, and (MS4-51b
    // slice 2a) of the remote objects its per-frame forms read: both are `RootObjects` entries.
    // A window resets `LocalUriHandler`: the root's is put back in every slot (RootUriHandler.kt).
    // A window's slot saves with the content around the window (`GeneratedWindow`), so it keeps its state while the window is closed.
    if (window) {
      WindowSlot {
        InItsOwnWindow { ProvideRootObjects { KeepRootUriHandler { NoGuestBackground { RenderScoped(scope, window = true) } } } }
      }
    } else {
      ProvideRootObjects { KeepRootUriHandler { RenderScoped(scope) } }
    }
  }

  /**
   * [Render], for a slot whose widget may give its content a colour or a text style of its own (a Button's, a Card's, a TopAppBar's
   * title): a place of the guest's (design §51, "Places"), as the generated stub's `placeSlot` around the same slot. Generated code only.
   */
  @Composable
  @RedwoodCodegenApi
  public fun RenderPlace(scope: Any?, window: Boolean) {
    val place = rememberHostPlace()
    place.locals = currentComposer.currentCompositionLocalMap
    CompositionLocalProvider(LocalHostPlace provides place) { Render(scope, window) }
  }

  @Composable
  private fun RenderScoped(scope: Any?, widgets: List<Widget<@Composable (Modifier) -> Unit>> = _widgets, window: Boolean = false) {
    // §31: a scope some scope-receiving renderer needs is also given to the widgets nested below this slot's own children.
    if (scope != null && ScopeChain.isNeeded(scope)) {
      val parent = LocalScopeChain.current
      val node = remember(scope, parent) { ScopeNode(scope, parent) }
      CompositionLocalProvider(LocalScopeChain provides node) { RenderChildren(scope, widgets, window) }
    } else {
      RenderChildren(scope, widgets, window)
    }
  }

  /** The widgets now, as a plain list: AnimatedContent keeps what each target's content was (MS4-20c, design §36). */
  internal fun snapshot(): List<Widget<@Composable (Modifier) -> Unit>> = _widgets.toList()

  /**
   * Renders [widgets] (a [snapshot]) as this slot renders its own: they are widgets the guest has since removed. [scope] (MS4-48,
   * `AnimatedContent`'s real scope of that target) goes down the scope chain as a live slot's does.
   */
  @Composable
  internal fun RenderSnapshot(widgets: List<Widget<@Composable (Modifier) -> Unit>>, scope: Any?) {
    KeepRootUriHandler { RenderScoped(scope, widgets) }
  }

  /**
   * A [TransparentWidget]'s children, rendered as if they were the slot's own ([scope] is the slot's): the scope chain already has a
   * node for [scope], so none is added (a guest counts one).
   */
  @Composable
  internal fun RenderThrough(scope: Any?, window: Boolean) = RenderChildren(scope, _widgets, window)

  @OptIn(KeliverWidgetDecoratorApi::class)
  @Composable
  private fun RenderChildren(scope: Any?, widgets: List<Widget<@Composable (Modifier) -> Unit>> = _widgets, window: Boolean = false) {
    modifierTick
    val hostInput = if (window) LocalHostInput.current else null
    // MS4-30: a tool's decoration (the editor's selection bounds) goes in front of the widget's own modifiers.
    val decorator = LocalWidgetDecorator.current
    // NF5 B2 (I4b): a measuring host's probe takes each widget's place; null everywhere else.
    val shiftProbe = LocalLayoutShiftProbe.current
    for (index in widgets.indices) {
      val widget = widgets[index]
      key(widget) {
        if (widget is TransparentWidget) {
          // §51: a theme scope. Its children stand where it stands: this slot's scope, and this window's input observer, are theirs.
          widget.RenderThrough(scope, window)
        } else {
          val decoration = decorator?.decorate(widget.modifier) ?: Modifier
          // A window's child observes the host's input, last in the chain: where the child is, not where it was put.
          // A generated renderer applies `fillParentMax*` and the masks at their place (`applyGenerated`, §35); another widget takes them here.
          val placed = decoration.applyScoped(widget.modifier, scope, inPlaceToo = widget !is GeneratedWidget).observeHostInput(hostInput, widget)
          // Last in the chain, so that a move by the widget's own modifiers (an offset, a changed padding) is seen too.
          val scoped = if (shiftProbe != null) placed.then(shiftProbe.track(widget)) else placed
          if (widget is ScopeReceiving) {
            // §31: an extension widget is called on the parent's real scope.
            widget.RenderIn(scope, scoped)
          } else if (widget is GeneratedWidget) {
            widget.value(scoped)
          } else {
            widget.value(keliverVisualModifierApplier(scoped, widget.modifier))
          }
        }
      }
    }
  }

  override fun insert(index: Int, widget: Widget<@Composable (Modifier) -> Unit>) {
    _widgets.add(index, widget)
  }

  override fun move(fromIndex: Int, toIndex: Int, count: Int) {
    val moved = (0 until count).map { _widgets.removeAt(fromIndex) }
    val target = if (toIndex > fromIndex) toIndex - count else toIndex
    _widgets.addAll(target, moved)
  }

  override fun remove(index: Int, count: Int) {
    repeat(count) { _widgets.removeAt(index) }
  }

  override fun onModifierUpdated(index: Int, widget: Widget<@Composable (Modifier) -> Unit>) {
    modifierTick++
  }

  override fun detach() {}
}

@Suppress("unused")
private val keepImport: KeliverModifier = KeliverModifier
