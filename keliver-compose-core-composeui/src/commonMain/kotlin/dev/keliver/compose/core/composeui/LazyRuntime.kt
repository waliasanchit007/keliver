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
@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package dev.keliver.compose.core.composeui

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.FlingBehavior
import androidx.compose.foundation.gestures.ScrollScope
import androidx.compose.foundation.gestures.ScrollableDefaults
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListLayoutInfo
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridScope
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.staggeredgrid.LazyStaggeredGridScope
import androidx.compose.foundation.lazy.staggeredgrid.LazyStaggeredGridState
import androidx.compose.foundation.lazy.staggeredgrid.StaggeredGridItemSpan
import androidx.compose.foundation.pager.PagerScope
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.carousel.CarouselItemScope
import androidx.compose.material3.carousel.CarouselState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MonotonicFrameClock
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlin.math.abs
import kotlin.math.floor
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.withContext

/*
 * The host half of a generated lazy list (docs/COMPOSE_GENERATOR_DESIGN.md §16), written by hand
 * once: the real `LazyColumn`/`LazyRow` gets the whole item count, of which the guest composed a
 * window; items outside it are placeholders until the window reaches them.
 *
 * Scrolling (NF1, docs/PLAN_2026-11.md WS7): the guest composes on one thread, and a window it has
 * started composing cannot be cancelled. So the host tells it only where the list IS, or, during a
 * fling, where the list WILL COME TO REST ([LazyHost.fling] predicts that as the fling starts,
 * from the platform fling itself). The windows a fling passes through are never reported, so the
 * guest never composes them; their rows are drawn as placeholders of the rows' measured size.
 */

/** The content types of a guest item and of a placeholder, so Compose reuses each only as its own kind. */
private object GuestItem
private object PlaceholderItem

/**
 * A key per item of a lazy container. Compose throws on a key used twice, and a released host cannot be patched while a server's
 * data may repeat an id, so one item gets the key and the others are keyed by their place, as a placeholder is. Reported once and
 * without the key: it is the server's data (a customer's number), and a report may leave the device. The report names the list
 * indexes of one repeat, which is enough to find it.
 *
 * The one is the item that had the key at the last call ([holders]: key to list index), else the first. The list follows its first
 * visible row by key, so an earlier repeat that the window grows up to hold must not take the key from it.
 */
private fun lazyKeys(items: LazyItems, holders: MutableMap<String, Int>): (Int) -> Any {
  val holder = HashMap<String, Int>()
  val byPlace = HashSet<Int>()
  var repeat: Pair<Int, Int>? = null
  for (i in 0 until items.size) {
    val key = items.child(i)?.key ?: continue
    val index = items.indexOf(i)
    val other = holder[key]
    when {
      other == null -> holder[key] = index
      holders[key] == index -> {
        holder[key] = index
        byPlace.add(other)
      }
      else -> byPlace.add(index)
    }
    if (other != null && repeat == null) repeat = other to index
  }
  holders.clear()
  holders.putAll(holder)
  repeat?.let { (first, second) ->
    GeneratedMismatches.report(
      "a lazy list has two items with one key (at indexes $first and $second), where Compose throws; the others are keyed by their place",
      onceAs = "a lazy list has two items with one key",
    )
  }
  return { index -> items.at(index)?.key?.takeUnless { index in byPlace } ?: "\u0000$index" }
}

private fun LazyItems.contentType(index: Int): Any = if (at(index) != null) GuestItem else PlaceholderItem

/**
 * The items of a generated lazy list: [before] placeholders, the guest's window (each an
 * `ExtraLazyItem` whose children render in the real item scope, so `fillParentMaxWidth` and
 * several root composables behave as in Compose), then [after] placeholders. The items the guest
 * says stick (design §56) are the list's own `stickyHeader`s, wherever they are; those it composed
 * outside the window ([LazyShape.pinnedItems]) are drawn among the placeholders.
 */
internal fun LazyListScope.lazyWindow(window: ScopedChildren, before: Int, after: Int, host: LazyHost? = null) {
  val items = LazyItems(window.widgets, before, after, host?.shape)
  val key = lazyKeys(items, host?.keyHolders ?: HashMap())
  items.declare(
    items = { from, count ->
      items(count, key = { key(from + it) }, contentType = { items.contentType(from + it) }) {
        val item = items.at(from + it)
        if (item != null) item.content.Render(this) else LazyPlaceholder(host)
      }
    },
    sticky = { index ->
      stickyHeader(key(index), items.contentType(index)) {
        val item = items.at(index)
        if (item != null) item.content.Render(this) else LazyPlaceholder(host)
      }
    },
  )
}

/** The items of a generated lazy grid (MS4-38), as a list's: the guest's window between placeholders; with the spans the guest sent. */
internal fun LazyGridScope.lazyWindow(window: ScopedChildren, before: Int, after: Int, host: LazyHost? = null) {
  val items = LazyItems(window.widgets, before, after, host?.shape)
  val key = lazyKeys(items, host?.keyHolders ?: HashMap())
  val shape = host?.shape?.takeIf { it.spans }
  items.declare(
    items = { from, count ->
      items(
        count,
        key = { key(from + it) },
        // Compose itself keeps a span within the line; 0 is the whole of it.
        span = if (shape == null) null else { i -> GridItemSpan(shape.spanAt(from + i).takeIf { it > 0 } ?: maxLineSpan) },
        contentType = { items.contentType(from + it) },
      ) {
        val item = items.at(from + it)
        if (item != null) item.content.Render(this) else LazyPlaceholder(host)
      }
    },
    sticky = { index ->
      stickyHeader(key(index), items.contentType(index)) {
        val item = items.at(index)
        if (item != null) item.content.Render(this) else LazyPlaceholder(host)
      }
    },
  )
}

/** The items of a generated staggered grid (MS4-38). */
internal fun LazyStaggeredGridScope.lazyWindow(window: ScopedChildren, before: Int, after: Int, host: LazyHost? = null) {
  val items = LazyItems(window.widgets, before, after, host?.shape)
  val key = lazyKeys(items, host?.keyHolders ?: HashMap())
  val shape = host?.shape?.takeIf { it.spans }
  items(
    count = items.total,
    key = key,
    contentType = { items.contentType(it) },
    span = if (shape == null) null else { i -> staggeredSpan(shape.spanAt(i)) },
  ) { index ->
    val item = items.at(index)
    if (item != null) item.content.Render(this) else LazyPlaceholder(host)
  }
}

/** Compose has two staggered spans: the whole line (0) and one lane (1). */
private fun staggeredSpan(span: Int): StaggeredGridItemSpan {
  if (span == 0) return StaggeredGridItemSpan.FullLine
  if (span > 1) reportMismatchOnce("a staggered grid: an item's span is neither one lane nor all of them; it takes one")
  return StaggeredGridItemSpan.SingleLane
}

/**
 * One page of a generated pager (MS4-38): the guest's page when it composed it, else a placeholder
 * that fills the page (a pager's pages are screens, not rows).
 */
@Composable
internal fun PagerScope.lazyPage(window: ScopedChildren, before: Int, page: Int, host: LazyHost? = null) {
  val widgets = window.widgets
  val item = widgets.getOrNull(page - lazyBefore(before, widgets.size)) as? ComposeUiExtraLazyItem
  if (item != null) item.content.Render(this) else LazyPlaceholder(host)
}

/**
 * One item of a generated carousel (MS4-50b): the guest's item rendered in the carousel's real
 * `CarouselItemScope` (so `maskClip` and `maskBorder` are the scope's own), else a placeholder.
 * The item registers itself with the carousel's [CarouselSource] while it is composed: the
 * carousel's state has no public layout info, so the items it laid out are the viewport.
 */
@Composable
internal fun CarouselItemScope.lazyPage(window: ScopedChildren, before: Int, item: Int, host: LazyHost? = null) {
  val source = host?.source as? CarouselSource
  if (source != null) {
    DisposableEffect(source, item) {
      source.laidOut(item, true)
      onDispose { source.laidOut(item, false) }
    }
  }
  val widgets = window.widgets
  val guest = widgets.getOrNull(item - lazyBefore(before, widgets.size)) as? ComposeUiExtraLazyItem
  if (guest != null) guest.content.Render(this) else LazyPlaceholder(host)
}

/** Material's minimum list-item height: a placeholder's size until a guest row has been measured. */
private val DefaultPlaceholderExtent = 48.dp

/** Visible on light and dark backgrounds alike: a neutral grey at low alpha. */
private val PlaceholderColor = Color(0x1F808080)

/**
 * An item the guest has not composed yet: shown while a scroll outruns the window, or while a
 * fling passes rows the guest was not asked for. It takes the measured mean size of the guest's
 * rows ([LazyHost.itemExtentPx]), so the list does not jump when the rows arrive and a fling
 * travels as far as it would over real rows; and it is drawn (a rounded block), never blank. In a
 * horizontal list it takes the list's measured height ([LazyHost.crossExtentPx]), so a row of
 * cards keeps its height while it shows placeholders. It is not content: screen readers skip it.
 */
@Composable
private fun LazyPlaceholder(host: LazyHost?) {
  val density = LocalDensity.current
  fun Float.orDefault(): Dp = if (this > 0f) with(density) { toDp() } else DefaultPlaceholderExtent
  val extent = (host?.itemExtentPx ?: 0f).orDefault()
  val modifier = if (host?.source is PagerSource) {
    Modifier.fillMaxSize().padding(16.dp)
  } else if (host?.source?.cellular == true) {
    // A grid's cell takes its cross size from the grid's lines: only the main axis is the rows' mean.
    if (host.vertical) {
      Modifier.fillMaxWidth().height(extent).padding(4.dp)
    } else {
      Modifier.fillMaxHeight().width(extent).padding(4.dp)
    }
  } else if (host == null || host.vertical) {
    Modifier.fillMaxWidth().height(extent).padding(horizontal = 16.dp, vertical = 4.dp)
  } else {
    Modifier.width(extent).height(host.crossExtentPx.orDefault()).padding(horizontal = 4.dp, vertical = 8.dp)
  }
  Box(modifier.clearAndSetSemantics {}.background(PlaceholderColor, RoundedCornerShape(6.dp)))
}

/**
 * What the host keeps for one generated lazy list: its fling, which predicts where the list will
 * come to rest; and the measured size of the guest's rows, which placeholders take. [vertical] is
 * the list's orientation, which the generator knows (a `LazyRow` passes false), so placeholders
 * are sized right from the first frame.
 */
internal class LazyHost(internal val source: LazySource, internal val vertical: Boolean = true, internal val shape: LazyShape? = null) {
  constructor(state: LazyListState, vertical: Boolean = true) : this(ListSource(state, null), vertical)

  /** The platform's default fling ([ScrollableDefaults.flingBehavior]), which [fling] runs unchanged. */
  internal var delegate: FlingBehavior? = null

  /**
   * §45.9: the guest tells a fling's prediction from the real position by offset -1 (set for a guest that reads a list's
   * fields; an older one keeps the offset 0 it always got).
   */
  internal var marksPredicted: Boolean = false

  /** The (first, last) window a running fling will come to rest at; null when no fling runs. */
  internal var predicted: Pair<Int, Int>? by mutableStateOf(null)
    private set

  /** The mean main-axis size of the guest's rows measured so far, in px; 0 until one is. */
  internal var itemExtentPx: Float by mutableFloatStateOf(0f)
    private set

  /**
   * A horizontal list's height (its viewport's cross size) when it last showed only guest rows,
   * in px; 0 until it has. Only such frames count: placeholders take this size, so a frame that
   * shows placeholders would measure their own size back.
   */
  internal var crossExtentPx: Float by mutableFloatStateOf(0f)
    private set

  private val measured = HashSet<Any>()
  private var measuredSum = 0f

  /** Which list index had each of the window's keys at the last [lazyKeys]: a repeated key stays where it was. */
  internal val keyHolders = HashMap<String, Int>()

  /**
   * The positions, among the guest's [children] (its window, placed after [before] placeholders, and
   * the headers pinned on either side of it), of the window's rows the list laid out: those in view,
   * partly or wholly (NF5's "only what is shown"). Empty when none is. The guest's window reaches past
   * the viewport; the list lays out only what it shows. A frame is recorded at a list's origin, where
   * no pinned header shows.
   */
  internal fun laidOutPositions(before: Int, children: Int): IntRange {
    val pins = shape?.pinnedItems ?: LazyShape.NONE
    val preceding = lazyBefore(before, children)
    val pinsBefore = pins.count { it < preceding }
    val visible = source.visible()
    val firstIndex = visible.firstOrNull()?.index ?: return IntRange.EMPTY
    val from = maxOf(firstIndex - preceding, 0)
    val to = minOf(visible.last().index - preceding, children - pins.size - 1)
    return if (to < from) IntRange.EMPTY else from + pinsBefore..to + pinsBefore
  }

  /** Folds the visible guest rows into [itemExtentPx]: a running mean over distinct rows, so it settles. */
  internal fun measure(visible: List<LazyLaid>, crossSize: Int) {
    if (!vertical && !source.cellular && visible.isNotEmpty() && visible.all { it.contentType === GuestItem }) {
      val cross = crossSize.toFloat()
      if (cross > 0f && cross != crossExtentPx) crossExtentPx = cross
    }
    if (measured.size >= MAX_MEASURED_ROWS) return
    var changed = false
    for (item in visible) {
      if (item.contentType !== GuestItem || item.size <= 0) continue
      if (measured.add(item.key)) {
        measuredSum += item.size
        changed = true
      }
    }
    if (!changed) return
    val mean = measuredSum / measured.size
    // Whole pixels, and only a change of 2 px or more: placeholders do not resize on every frame.
    if (abs(mean - itemExtentPx) >= 2f) itemExtentPx = floor(mean)
  }

  /**
   * The list's own fling, unchanged, recording where it will come to rest before it runs. How far
   * it goes is the platform fling's own answer ([flingDistance] runs that same fling against a
   * clock that never waits), so each platform's default decay predicts itself: the spline on
   * Android and desktop, Compose Multiplatform's UIScrollView-like decay on iOS.
   */
  val fling: FlingBehavior = object : FlingBehavior {
    override suspend fun ScrollScope.performFling(initialVelocity: Float): Float {
      val fling = delegate ?: return initialVelocity
      val here = source.visible().let { (it.firstOrNull()?.index ?: 0) to (it.lastOrNull()?.index ?: 0) }
      // A fling that stays in this window (a short one) changes nothing: no prediction, no report.
      // A grid's geometry is in lines; the window is in items.
      predicted = source.geometry()?.restingWindow(fling.flingDistance(initialVelocity))
        ?.let { (first, last) -> source.firstOfLine(first) to source.firstOfLine(last + 1) - 1 }
        ?.takeIf { it != here }
      try {
        return with(fling) { performFling(initialVelocity) }
      } finally {
        predicted = null
      }
    }
  }

  private companion object {
    /** Enough rows for a stable mean; past it the set stops growing with a long list. */
    const val MAX_MEASURED_ROWS = 500
  }
}

/** The [LazyHost] of a generated lazy list with [state]; [vertical] is false for a `LazyRow`. */
@Composable
internal fun rememberLazyHost(state: LazyListState, vertical: Boolean = true, shape: LazyShape? = null): LazyHost =
  rememberLazyHost(state, vertical, shape) { ListSource(state, shape) }

/** The host of a generated lazy grid (MS4-38); [vertical] is false for a `LazyHorizontalGrid`. */
@Composable
internal fun rememberLazyHost(state: LazyGridState, vertical: Boolean = true, shape: LazyShape? = null): LazyHost =
  rememberLazyHost(state, vertical, shape) { GridSource(state, vertical, shape) }

/** The host of a generated staggered grid (MS4-38). */
@Composable
internal fun rememberLazyHost(state: LazyStaggeredGridState, vertical: Boolean = true, shape: LazyShape? = null): LazyHost =
  rememberLazyHost(state, vertical, shape) { StaggeredSource(state, vertical) }

/** The host of a generated pager (MS4-38): its own snapping fling stays; its target page is the prediction. */
@Composable
internal fun rememberLazyHost(state: PagerState, vertical: Boolean = true): LazyHost = rememberLazyHost(state, vertical, null) { PagerSource(state) }

/** The host of a generated Material 3 carousel (MS4-50b); its own fling stays. */
@Composable
internal fun rememberLazyHost(state: CarouselState, vertical: Boolean = true): LazyHost = rememberLazyHost(state, vertical, null) { CarouselSource(state) }

@Composable
private fun rememberLazyHost(key: Any, vertical: Boolean, shape: LazyShape?, source: () -> LazySource): LazyHost {
  val delegate = ScrollableDefaults.flingBehavior()
  val host = remember(key, vertical, shape) { LazyHost(source(), vertical, shape).also { it.delegate = delegate } }
  SideEffect { host.delegate = delegate }
  return host
}

/** One laid-out item, as the host reports it (the lists', grids' and staggered grids' own item infos differ). */
internal class LazyLaid(val index: Int, val line: Int, val offset: Int, val size: Int, val key: Any, val contentType: Any?)

/**
 * What a lazy layout's state tells the host (MS4-38): the one place that knows `LazyListState`,
 * `LazyGridState`, `LazyStaggeredGridState` and `PagerState`'s layout infos, so the window, the
 * placeholders, the prediction and the report are the same code for all four.
 */
internal interface LazySource {
  /** The items laid out, in index order. */
  fun visible(): List<LazyLaid>

  /** The first and last item (page) the host shows, or null before the first layout. */
  fun range(): Pair<Int, Int>?

  fun firstOffset(): Int
  val total: Int get() = 0

  /** The first item of [line] ([total] for one past the last): a grid's lines, in a prediction; elsewhere a line is an item. */
  fun firstOfLine(line: Int): Int = minOf(line, total)

  /** A grid's or a pager's cells take their cross size from the layout: placeholders do not use the list's. */
  val cellular: Boolean get() = false

  /** The viewport's cross size, px. */
  fun crossSize(): Int = 0

  /** The fling prediction's geometry (in lines for a grid); null: no prediction (staggered grids, pagers). */
  fun geometry(): ListGeometry? = null
}

private class ListSource(private val state: LazyListState, private val shape: LazyShape?) : LazySource {
  override fun visible() = inPlace(
    state.layoutInfo.visibleItemsInfo.map { LazyLaid(it.index, it.index, it.offset, it.size, it.key, it.contentType) },
    state.firstVisibleItemIndex,
    state.layoutInfo.mainAxisItemSpacing,
    shape,
  )
  override fun range(): Pair<Int, Int>? {
    // On every layout: only a list whose items stick needs them all.
    if (shape != null && shape.sticks) return visible().let { v -> v.firstOrNull()?.index?.let { it to v.last().index } }
    val laid = state.layoutInfo.visibleItemsInfo
    return laid.firstOrNull()?.let { it.index to laid.last().index }
  }

  override fun firstOffset() = state.firstVisibleItemScrollOffset
  override val total: Int get() = state.layoutInfo.totalItemsCount
  override fun crossSize() = state.layoutInfo.viewportSize.height
  override fun geometry() = state.layoutInfo.geometry(visible())
}

internal class GridSource(private val state: LazyGridState, private val vertical: Boolean, private val shape: LazyShape? = null) : LazySource {
  override val cellular get() = true
  override fun visible() = inPlace(
    state.layoutInfo.visibleItemsInfo.map {
      LazyLaid(
        it.index,
        if (vertical) it.row else it.column,
        if (vertical) it.offset.y else it.offset.x,
        if (vertical) it.size.height else it.size.width,
        it.key,
        it.contentType,
      )
    },
    state.firstVisibleItemIndex,
    state.layoutInfo.mainAxisItemSpacing,
    shape,
  )
  override fun range(): Pair<Int, Int>? {
    if (shape != null && shape.sticks) return visible().let { v -> v.firstOrNull()?.index?.let { it to v.last().index } }
    val laid = state.layoutInfo.visibleItemsInfo
    return laid.firstOrNull()?.let { it.index to laid.last().index }
  }

  override fun firstOffset() = state.firstVisibleItemScrollOffset
  override val total: Int get() = state.layoutInfo.totalItemsCount

  /** The cells of a line, from the layout itself; 0 before the first one. */
  internal val cells: Int get() = state.layoutInfo.maxSpan

  /** Whether items span or stick; otherwise a line is simply [cells] items. */
  private val uneven: Boolean get() = shape != null && (shape.spans || shape.sticks)

  /** The first item of each line of an [uneven] grid; null for another, and for one with too many items to count. */
  private fun lineStarts(): IntArray? = if (uneven) shape?.lineStarts(total, cells.coerceAtLeast(1)) else null

  override fun firstOfLine(line: Int): Int {
    val starts = lineStarts() ?: return minOf(line.toLong() * cells.coerceAtLeast(1), total.toLong()).toInt()
    return if (line < starts.size) starts[line] else total
  }

  override fun geometry(): ListGeometry? {
    val info = state.layoutInfo
    val laid = visible()
    if (laid.isEmpty() || info.totalItemsCount <= 0) return null
    val starts = lineStarts()
    // Too many items to count the lines of: no prediction, so a fling reports the windows it passes, as a staggered grid's does.
    if (starts == null && uneven) return null

    // A header's own line number is not kept while it sticks, so with headers a line is found from its items.
    fun lineOf(item: LazyLaid): Int = starts?.find(item.index)?.let { if (it < 0) -it - 2 else it } ?: item.line
    val lines = laid.groupBy(::lineOf).entries.sortedBy { it.key }.map { (line, items) ->
      LaidItem(line, items.minOf { it.offset }, items.maxOf { it.size })
    }
    val cells = cells.coerceAtLeast(1)
    return ListGeometry(
      items = lines,
      viewportStart = info.viewportStartOffset,
      viewportEnd = info.viewportEndOffset,
      afterPadding = info.afterContentPadding,
      spacing = info.mainAxisItemSpacing,
      totalItems = starts?.size ?: ((info.totalItemsCount - 1) / cells + 1),
    )
  }
}

internal class StaggeredSource(private val state: LazyStaggeredGridState, private val vertical: Boolean) : LazySource {
  override val cellular get() = true
  override fun visible() = state.layoutInfo.visibleItemsInfo.map {
    LazyLaid(
      it.index,
      it.index,
      if (vertical) it.offset.y else it.offset.x,
      if (vertical) it.size.height else it.size.width,
      it.key,
      it.contentType,
    )
  }.sortedBy { it.index }
  override fun range() = state.layoutInfo.visibleItemsInfo.let { v -> v.minOfOrNull { it.index }?.let { it to v.maxOf { i -> i.index } } }
  override fun firstOffset() = state.firstVisibleItemScrollOffset
  override val total: Int get() = state.layoutInfo.totalItemsCount
}

internal class PagerSource(private val state: PagerState) : LazySource {
  override val cellular get() = true
  override fun visible() = state.layoutInfo.visiblePagesInfo.map { LazyLaid(it.index, it.index, it.offset, 0, it.key, null) }

  /** The pages in view, widened to the page a swipe settles on (the pager's own prediction). */
  override fun range(): Pair<Int, Int>? {
    val v = state.layoutInfo.visiblePagesInfo
    val first = v.firstOrNull()?.index ?: return null
    val target = state.targetPage
    return minOf(first, target) to maxOf(v.last().index, target)
  }
  override fun firstOffset() = 0
  override val total: Int get() = state.pageCount
}

/**
 * A carousel's source (MS4-50b). `CarouselState` has no public layout info, so the viewport is the set
 * of items the carousel composed ([CarouselItemScope.lazyPage] registers each), widened to the item the
 * state is at; before the first layout it is that item alone. No fling prediction (the carousel's own
 * fling snaps to the next item).
 */
internal class CarouselSource(private val state: CarouselState) : LazySource {
  private val composed = mutableStateMapOf<Int, Boolean>()

  internal fun laidOut(item: Int, present: Boolean) {
    if (present) composed[item] = true else composed.remove(item)
  }

  override val cellular get() = true
  override fun visible() = composed.keys.sorted().map { LazyLaid(it, it, 0, 0, it, null) }
  override fun range(): Pair<Int, Int>? {
    val items = composed.keys
    val at = state.currentItem
    return if (items.isEmpty()) at to at else minOf(items.min(), at) to maxOf(items.max(), at)
  }
  override fun firstOffset() = 0
}

/** About 33 s of frames at 60 Hz: past it a probed fling is cut off (no platform fling runs that long). */
private const val MAX_PROBE_FRAMES = 2_000
private const val PROBE_FRAME_NANOS = 16_666_667L

private class ProbeLimit : CancellationException("fling probe cut off")

/**
 * How far this fling travels from [velocity] (px/s, scroll units) when nothing stops it: it runs
 * to its end against a scroll that consumes everything and a frame clock that never waits, so it
 * returns at once. The real fling covers the same distance, up to its frame timing.
 */
internal suspend fun FlingBehavior.flingDistance(velocity: Float): Float {
  var travelled = 0f
  val probe = object : ScrollScope {
    override fun scrollBy(pixels: Float): Float {
      travelled += pixels
      return pixels
    }
  }
  val clock = object : MonotonicFrameClock {
    var frames = 0
    override suspend fun <R> withFrameNanos(onFrame: (frameTimeNanos: Long) -> R): R {
      if (++frames > MAX_PROBE_FRAMES) throw ProbeLimit()
      return onFrame(frames * PROBE_FRAME_NANOS)
    }
  }
  val fling = this
  try {
    withContext(clock) { with(fling) { probe.performFling(velocity) } }
  } catch (_: ProbeLimit) {
  }
  return travelled
}

/** One laid-out item: its [index], its main-axis [offset] from the content start, and its [size]. */
internal class LaidItem(val index: Int, val offset: Int, val size: Int)

/**
 * What a fling prediction needs of a lazy list's layout ([LazyListLayoutInfo]): the laid-out
 * [items] (consecutive indexes, ascending), the viewport's start and end offsets (the start is
 * negative by the leading content padding), the trailing content padding, the spacing and the
 * item count.
 */
internal class ListGeometry(
  val items: List<LaidItem>,
  val viewportStart: Int,
  val viewportEnd: Int,
  val afterPadding: Int = 0,
  val spacing: Int = 0,
  val totalItems: Int,
)

internal fun LazyListLayoutInfo.geometry(laid: List<LazyLaid>): ListGeometry? {
  if (laid.isEmpty() || totalItemsCount <= 0) return null
  return ListGeometry(
    items = laid.map { LaidItem(it.index, it.offset, it.size) },
    viewportStart = viewportStartOffset,
    viewportEnd = viewportEndOffset,
    afterPadding = afterContentPadding,
    spacing = mainAxisItemSpacing,
    totalItems = totalItemsCount,
  )
}

/**
 * The (first, last) window the list shows after scrolling [distance] px (scroll units: positive
 * toward higher indexes), or null when the list moves less than its viewport, or to the window it
 * shows now. The laid-out items count
 * with their real offsets and sizes; items beyond them with the laid-out items' mean size. The
 * distance stops at the list's ends, as the list does.
 */
internal fun ListGeometry.restingWindow(distance: Float): Pair<Int, Int>? {
  if (items.isEmpty() || totalItems <= 0) return null
  val firstLaid = items.first()
  val lastLaid = items.last()
  val mean = items.sumOf { it.size }.toFloat() / items.size
  val step = mean + spacing
  fun laid(j: Int): LaidItem? = items.getOrNull(j - firstLaid.index)?.takeIf { it.index == j }
  fun start(j: Int): Float = laid(j)?.offset?.toFloat() ?: when {
    j < firstLaid.index -> firstLaid.offset - (firstLaid.index - j) * step
    else -> lastLaid.offset + lastLaid.size + spacing + (j - lastLaid.index - 1) * step
  }
  fun end(j: Int): Float = start(j) + (laid(j)?.size?.toFloat() ?: mean)

  // The list stops with its first item at the content start, or its last at the content end.
  val minDistance = minOf(0f, start(0))
  val maxDistance = maxOf(0f, end(totalItems - 1) + afterPadding - viewportEnd)
  fun window(d: Float): Pair<Int, Int> {
    // The lowest index whose end is past the viewport's start; the highest whose start is before its end.
    val first = lowest(0, totalItems - 1) { end(it) - d > viewportStart } ?: (totalItems - 1)
    val afterLast = lowest(first, totalItems - 1) { start(it) - d >= viewportEnd } ?: totalItems
    return first to maxOf(first, afterLast - 1)
  }
  val travel = distance.coerceIn(minDistance, maxDistance)
  // A fling shorter than the viewport stays among the rows on screen: nothing to predict, and the
  // list's own reports follow it (a release at rest sends nothing).
  if (abs(travel) < viewportEnd - viewportStart) return null
  return window(travel).takeIf { it != window(0f) }
}

/** The lowest index in [from]..[to] for which the monotonic [test] holds; null if none does. */
private inline fun lowest(from: Int, to: Int, test: (Int) -> Boolean): Int? {
  var lo = from
  var hi = to + 1
  while (lo < hi) {
    val mid = (lo + hi) ushr 1
    if (test(mid)) hi = mid else lo = mid + 1
  }
  return lo.takeIf { it <= to }
}

/**
 * Reports the host's viewport to the guest when its first or last visible item changes. During a
 * fling it reports, once, the window the fling will come to rest at instead ([LazyHost.predicted]),
 * and none of the windows on the way; when the fling ends, where the list really is (if that
 * differs). An unchanged window is never sent again.
 */
@Composable
internal fun ReportLazyViewport(host: LazyHost, report: (firstIndex: Int, lastIndex: Int, firstOffset: Int) -> Unit) {
  val latest by rememberUpdatedState(report)
  val source = host.source
  val viewport by remember(host) {
    derivedStateOf {
      host.predicted?.let { Viewport(it.first, it.second, predicted = true) } ?: run {
        val range = source.range()
        Viewport(range?.first ?: 0, range?.second ?: 0, predicted = false)
      }
    }
  }
  LaunchedEffect(host) {
    // Pages have no row size to measure; the others fold their laid-out rows into the placeholders' size.
    if (source !is PagerSource && source !is CarouselSource) snapshotFlow { source.visible() to source.crossSize() }.collect { (v, c) -> host.measure(v, c) }
  }
  LaunchedEffect(host, viewport) {
    // A predicted window is reported with offset 0: the list is not there yet. When the fling ends
    // in that same window, one more report carries the real offset (the window is unchanged, so
    // the guest's window does not move). A guest whose list has sticky headers knows -1 too: it then
    // composes the headers the fling passes (design §56).
    latest(
      viewport.first,
      viewport.last,
      if (!viewport.predicted) {
        source.firstOffset()
      } else if (host.marksPredicted || host.shape?.sticks == true) {
        -1
      } else {
        0
      },
    )
  }
}

private data class Viewport(val first: Int, val last: Int, val predicted: Boolean)
