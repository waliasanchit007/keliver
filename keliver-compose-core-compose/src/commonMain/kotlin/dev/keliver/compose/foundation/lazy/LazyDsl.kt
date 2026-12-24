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
@file:OptIn(KeliverGeneratedApi::class)

package dev.keliver.compose.foundation.lazy

import androidx.compose.runtime.Composable
import androidx.compose.runtime.currentCompositeKeyHash
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import dev.keliver.compose.core.compose.ExtraLazyItem
import dev.keliver.compose.wire.KeliverGeneratedApi
import dev.keliver.compose.wire.LazyRuns
import kotlin.math.abs

/*
 * The guest's `LazyListScope` (docs/COMPOSE_GENERATOR_DESIGN.md §16), written by hand: Compose's
 * DSL, with Compose's signatures, behind which the generated `LazyColumn` and `LazyRow` compose only
 * a window of items through the lazy-layout windowing (the loading strategy in LoadingStrategy.kt,
 * copied from keliver-lazylayout-compose by MS4-03). Each composed item travels as one
 * `ExtraLazyItem` node whose children the host renders inside the real `LazyListScope.items`
 * lambda, so several root composables in one item and `LazyItemScope` modifiers
 * (`fillParentMaxWidth`, `animateItem`) behave as in Compose.
 */

/** The receiver scope of `LazyColumn` and `LazyRow`'s content, as `androidx.compose.foundation.lazy.LazyListScope`. */
@LazyScopeMarker // Compose's own marker (MS4-17g), declared by the generator in Generated.kt
public interface LazyListScope {
  public fun item(
    key: Any? = null,
    contentType: Any? = null,
    content: @Composable LazyItemScope.() -> Unit,
  )

  public fun items(
    count: Int,
    key: ((index: Int) -> Any)? = null,
    contentType: (index: Int) -> Any? = { null },
    itemContent: @Composable LazyItemScope.(index: Int) -> Unit,
  )

  /**
   * As Compose's: an item that stays at the start of the viewport while the items after it scroll, until the next sticky header
   * takes its place. The host does the sticking; the guest keeps composed the header that is stuck now, those next to the window
   * and those a fling passes ([pinnedHeaders]), so a header is on screen while the items under it are still placeholders.
   */
  public fun stickyHeader(
    key: Any? = null,
    contentType: Any? = null,
    content: @Composable LazyItemScope.(stickyHeaderIndex: Int) -> Unit,
  )
}

public inline fun <T> LazyListScope.items(
  items: List<T>,
  noinline key: ((item: T) -> Any)? = null,
  noinline contentType: (item: T) -> Any? = { null },
  crossinline itemContent: @Composable LazyItemScope.(item: T) -> Unit,
): Unit = items(
  count = items.size,
  key = if (key != null) { index: Int -> key(items[index]) } else null,
  contentType = { index: Int -> contentType(items[index]) },
) { itemContent(items[it]) }

public inline fun <T> LazyListScope.itemsIndexed(
  items: List<T>,
  noinline key: ((index: Int, item: T) -> Any)? = null,
  crossinline contentType: (index: Int, item: T) -> Any? = { _, _ -> null },
  crossinline itemContent: @Composable LazyItemScope.(index: Int, item: T) -> Unit,
): Unit = items(
  count = items.size,
  key = if (key != null) { index: Int -> key(index, items[index]) } else null,
  contentType = { index -> contentType(index, items[index]) },
) { itemContent(it, items[it]) }

public inline fun <T> LazyListScope.items(
  items: Array<T>,
  noinline key: ((item: T) -> Any)? = null,
  noinline contentType: (item: T) -> Any? = { null },
  crossinline itemContent: @Composable LazyItemScope.(item: T) -> Unit,
): Unit = items(
  count = items.size,
  key = if (key != null) { index: Int -> key(items[index]) } else null,
  contentType = { index: Int -> contentType(items[index]) },
) { itemContent(items[it]) }

public inline fun <T> LazyListScope.itemsIndexed(
  items: Array<T>,
  noinline key: ((index: Int, item: T) -> Any)? = null,
  crossinline contentType: (index: Int, item: T) -> Any? = { _, _ -> null },
  crossinline itemContent: @Composable LazyItemScope.(index: Int, item: T) -> Unit,
): Unit = items(
  count = items.size,
  key = if (key != null) { index: Int -> key(index, items[index]) } else null,
  contentType = { index -> contentType(index, items[index]) },
) { itemContent(it, items[it]) }

/**
 * The items a content block declares, as intervals (the same model as Compose's own). Each interval's
 * content is already bound to its item scope (a list's `LazyItemScope`, a grid's `LazyGridItemScope`),
 * so the window composes lists and grids alike (MS4-38).
 */
internal open class ItemIntervals {
  class Interval(val start: Int, val count: Int, val key: ((Int) -> Any)?, val content: @Composable (Int) -> Unit)

  val list = ArrayList<Interval>()
  var count = 0
    private set

  fun add(n: Int, key: ((Int) -> Any)?, content: @Composable (Int) -> Unit) {
    require(n >= 0) { "count should be non-negative ($n)" }
    if (n == 0) return
    list += Interval(count, n, key, content)
    count += n
  }

  private var headers = IntArray(0)
  private var headerCount = 0

  /** The indexes of the sticky headers, ascending. */
  val sticky: IntArray get() = if (headers.size == headerCount) headers else headers.copyOf(headerCount).also { headers = it }

  /** One item that sticks: [content] is given its index in the whole list, as Compose's is. */
  fun addSticky(key: Any?, content: @Composable (Int) -> Unit) {
    if (headerCount == headers.size) headers = headers.copyOf(maxOf(8, headerCount * 2))
    val index = count
    headers[headerCount++] = index
    add(1, if (key != null) { _ -> key } else null) { content(index) }
  }

  /** The cells each item takes, as the host reads them (`LazyRuns`); "" when every item takes one. Set by the grids. */
  var spans: String = ""

  /** The guest's key for the item at [index] (its `key`, or the index), as `LazyListItemInfo.key` reports it. */
  fun keyAt(index: Int): Any {
    if (list.isEmpty() || index < 0 || index >= count) return index
    val interval = locate(index)
    return interval.key?.invoke(index - interval.start) ?: index
  }

  fun locate(index: Int): Interval {
    var lo = 0
    var hi = list.size - 1
    while (lo < hi) {
      val mid = (lo + hi + 1) / 2
      if (list[mid].start <= index) lo = mid else hi = mid - 1
    }
    return list[lo]
  }
}

/** A list's content block, collected. */
private class Intervals :
  ItemIntervals(),
  LazyListScope {
  override fun item(key: Any?, contentType: Any?, content: @Composable LazyItemScope.() -> Unit) {
    add(1, if (key != null) { _ -> key } else null) { LazyItemScopeInstance.content() }
  }

  override fun items(
    count: Int,
    key: ((index: Int) -> Any)?,
    contentType: (index: Int) -> Any?,
    itemContent: @Composable LazyItemScope.(index: Int) -> Unit,
  ) {
    add(count, key) { LazyItemScopeInstance.itemContent(it) }
  }

  override fun stickyHeader(key: Any?, contentType: Any?, content: @Composable LazyItemScope.(stickyHeaderIndex: Int) -> Unit) {
    addSticky(key) { LazyItemScopeInstance.content(it) }
  }
}

/** Sticky headers composed on each side of the window once the host has reported: a drag brings the next one before a report's answer. */
internal const val PINNED_NEAR = 4

/** Sticky headers composed on the way of a jump (a predicted fling, a scroll to a far item), beside the ones near its end. */
internal const val PINNED_ON_THE_WAY = 32

/** Of [PINNED_ON_THE_WAY], how many are the ones nearest the start of the jump, which the list passes first. */
private const val PINNED_AT_THE_START = 8

/** How many of these ascending positions are below [index]. */
private fun IntArray.below(index: Int): Int {
  var lo = 0
  var hi = size
  while (lo < hi) {
    val mid = (lo + hi) ushr 1
    if (this[mid] < index) lo = mid + 1 else hi = mid
  }
  return lo
}

/**
 * The sticky headers composed although they are outside the window [range], ascending. A list shows the last header at or before its
 * first visible item, however far back it is, so the one before the window is always here (from the first composition). [near] more
 * on each side are what a drag reaches. [jumpedFrom] is the first visible item the list is still at while it travels to the window
 * (a fling whose end the host predicted, an animated scroll), or -1: it shows each header on the way in turn, starting with the one
 * stuck now. Past [PINNED_ON_THE_WAY] of them, those in the middle are left out: a fling that passes more sections than that shows a
 * placeholder for some, for a frame or two.
 */
internal fun pinnedHeaders(sticky: IntArray, range: IntRange, near: Int, jumpedFrom: Int): IntArray {
  if (sticky.isEmpty() || range.isEmpty()) return IntArray(0)
  val before = sticky.below(range.first)
  val after = sticky.below(range.last + 1)
  val from = maxOf(0, before - maxOf(1, near))
  val to = minOf(sticky.size, after + near)
  val out = ArrayList<Int>()
  if (jumpedFrom >= 0) {
    val start = maxOf(0, sticky.below(jumpedFrom + 1) - 1)
    out += onTheWay(start until from, startsLow = true)
    for (i in from until before) out += i
    for (i in after until to) out += i
    out += onTheWay(to..start, startsLow = false)
  } else {
    for (i in from until before) out += i
    for (i in after until to) out += i
  }
  return IntArray(out.size) { sticky[out[it]] }
}

/** The headers of [way] to compose, ascending: all, or those by the jump's start (its low end or its high one) and by its end. */
private fun onTheWay(way: IntRange, startsLow: Boolean): List<Int> {
  val count = way.last - way.first + 1
  if (count <= 0) return emptyList()
  if (count <= PINNED_ON_THE_WAY) return way.toList()
  val low = if (startsLow) PINNED_AT_THE_START else PINNED_ON_THE_WAY - PINNED_AT_THE_START
  return (way.first until way.first + low).toList() + (way.last - (PINNED_ON_THE_WAY - low) + 1..way.last).toList()
}

/**
 * The window of a lazy list's (or a lazy grid's, MS4-38) items that the guest composes. Generated
 * `LazyColumn`/`LazyRow`/`LazyVerticalGrid`/`LazyHorizontalGrid` stubs use it; screens do not.
 *
 * A grid's window is in items, as a list's: the host reports its first and last visible ITEM, so a
 * viewport of 4 rows of 3 is 12 items, and the loading strategy's preload is in items too. A pager's
 * is in pages, with a preload of a page or two ([pagerPreload]): a page is a screen of content.
 */
public class LazyWindow internal constructor(
  /** Where the state starts (a restored or initial first visible item). */
  initialIndex: Int,
  /** The state's latest programmatic scroll, if its commands move the window directly (a list's do). */
  private val pendingScroll: () -> ScrollCommand?,
  /** Called with each host viewport, so the state's mirrored fields follow it. */
  private val onHost: (firstIndex: Int, lastIndex: Int, firstOffset: Int) -> Unit,
  /** Where this list is in the composition (its compound key hash): the key of its measured viewport. */
  private val site: Int = 0,
  private val viewports: MeasuredViewports = MeasuredViewports.Shared,
  preload: LoadingStrategy = ScrollOptimizedLoadingStrategy(),
) {
  internal constructor(
    state: LazyListState,
    site: Int = 0,
    viewports: MeasuredViewports = MeasuredViewports.Shared,
  ) : this(state.startIndex, { state.pendingScroll }, state::onHostViewport, site, viewports) {
    // A command that ran before this list showed the state is where the state was sent then, not where it is.
    lastCommand = state.ranCommand
  }

  private val strategy = ViewportSizedStrategy(
    preload,
    if (LazyWindowSizing.viewportSized) viewports.rows(site) else null,
  )
  private val window = LazyWindowState(strategy).apply {
    if (initialIndex > 0) programmaticScroll(initialIndex, clobberUserScroll = false)
  }
  private var count = 0
  private var range: IntRange = IntRange.EMPTY
  private var lastCommand = 0
  private var largestFullReport = 0

  /**
   * Counts the host's reports that the loaded window does not cover. [update] reads it, so such a report recomposes the list (U66): the
   * strategy's own state does not change when the report equals what it assumed for the first window (`lastVisibleIndex` = the end of the
   * preload), and the report is then the only thing that says an item is missing. A covered report changes nothing and recomposes nothing.
   * Bumped only from [onViewport] (never from [update]), so loading cannot loop.
   */
  private var uncoveredReports by mutableIntStateOf(0)

  /**
   * The window's items, as the list's children: one `ExtraLazyItem` per item in the window, in
   * order. A new value whenever the list recomposes (its items or its window changed), so the
   * children recompose with it: a lambda that only captured this window would be skipped.
   */
  public var items: @Composable () -> Unit = {}
    private set

  internal fun update(content: LazyListScope.() -> Unit) {
    update(Intervals().apply(content))
  }

  /** The state this window follows, when it is a list's: `layoutInfo` gives the guest's keys back through it (§45.9). */
  internal var listState: LazyListState? = null

  /** As [listState] for a grid: told how to find an item's key. */
  internal var onKeys: (((Int) -> Any) -> Unit)? = null

  /** The host's report of the fields a composition reads of the list's state (the generated stub's `contentScroll` event). */
  public fun onScroll(report: dev.keliver.compose.remote.RemoteReport) {
    listState?.remote?.onHostReport(report)
  }

  internal fun update(intervals: ItemIntervals) {
    listState?.itemKeyOf = intervals::keyAt
    onKeys?.invoke(intervals::keyAt)
    uncoveredReports // read: see its KDoc
    pendingScroll()?.let { c ->
      if (c.id != lastCommand) {
        lastCommand = c.id
        window.programmaticScroll(c.index)
        jumpedFrom = reportedFirst
      }
    }
    val range = window.loadRange(intervals.count)
    this.count = intervals.count
    this.range = range
    val headers = intervals.sticky
    if (!headers.contentEquals(sentHeaders)) {
      sentHeaders = headers
      sticky = LazyRuns.positionsText(headers)
    }
    // Read only for a list with sticky headers: any other does not recompose for the host's first report.
    val near = if (headers.isNotEmpty() && strategy.hostReported) PINNED_NEAR else 0
    val pins = pinnedHeaders(headers, range, near, jumpedFrom)
    pinned = LazyRuns.positionsText(pins)
    spans = intervals.spans
    items = { Items(intervals, range, pins) }
  }

  private var sentHeaders = IntArray(0)

  /** Where the list was when it last jumped (a predicted fling, a command), while it may still be on its way; -1: it is not. */
  private var jumpedFrom = -1
  private var reportedFirst = -1
  private var reportedLast = -1

  /** Which of all the items stick, as `LazyRuns` positions: sent when the headers change, never for a scroll. */
  public var sticky: String = ""
    private set

  /** Which sticky headers outside the window are among [items] ([pinnedHeaders]), as `LazyRuns` positions. */
  public var pinned: String = ""
    private set

  /** The cells each item of a grid takes, as `LazyRuns`: sent when a span changes, never for a scroll. */
  public var spans: String = ""
    private set

  /** Asks the host for the grid's line size (`maxLineSpan`): null unless a span reads it and the guest cannot know it. */
  public var lanes: ((Int) -> Unit)? = null
    internal set

  /** Items before the window, which the host shows as placeholders. */
  public val before: Int get() = range.first.coerceAtLeast(0)

  /** Items after the window. */
  public val after: Int get() = (count - before - range.count()).coerceAtLeast(0)

  /** The host's viewport changed: move the window and update the state's mirrored fields. */
  public fun onViewport(firstIndex: Int, lastIndex: Int, firstOffset: Int) {
    onHost(firstIndex, lastIndex, firstOffset)
    if (count > 0 && lastIndex >= firstIndex) {
      // The viewport is full when items follow its last visible one: then it holds this many rows
      // here. A list shorter than its viewport only shows that it holds at least as many.
      val rows = lastIndex - firstIndex + 1
      val full = lastIndex < count - 1
      // The largest full report since this list was created, not the last one: rows differ in
      // height, and the list starts again where it started (usually the top), not where the user
      // left it (a stretch of tall rows would store 4 where the top shows 12). A list that comes back
      // at a saved scroll position instead may show a stretch other than the one the largest report
      // came from; that is bounded too: the hint only ever shortens the first window, so a hint that
      // is too large costs at most the fixed preload (what ships without NF3), and one too small
      // costs placeholders on screen until the host's first report, which corrects it.
      if (full) largestFullReport = maxOf(largestFullReport, rows)
      viewports.measured(site, rows = if (full) largestFullReport else rows, full = full)
    }
    strategy.hostReported = true
    if (firstIndex != reportedFirst || lastIndex != reportedLast) {
      // A report further off than a viewport is where a fling will end, or a scroll by a command: the list is still on its way there
      // from the last one. The report that says it arrived is the same window again, or one a few rows off.
      jumpedFrom = if (reportedFirst >= 0 && abs(firstIndex - reportedFirst) > lastIndex - firstIndex + 1) reportedFirst else -1
      reportedFirst = firstIndex
      reportedLast = lastIndex
    }
    window.onUserScroll(firstIndex, lastIndex)
    // The host shows items the loaded window lacks: ask for a load even if the strategy's own state did not change.
    val shown = firstIndex..minOf(lastIndex, count - 1)
    if (!shown.isEmpty() && (shown.first < range.first || shown.last > range.last)) uncoveredReports++
  }
}

/**
 * A pager's preload (MS4-38): the next page ahead of a new or stopped pager and two in the swipe's
 * direction, one behind. A page is a screen of content, where a list's row is a fraction of one.
 */
internal fun pagerPreload(): LoadingStrategy = ScrollOptimizedLoadingStrategy(
  defaultPreloadItemCount = 2,
  scrollInProgressPreloadItemCount = 1,
  primaryPreloadItemCount = 3,
  secondaryPreloadItemCount = 1,
)

/**
 * The switch for NF3's viewport-sized first window ([ViewportSizedStrategy]), on by default. Off, a
 * list's first window is the fixed preload again; the guest profile's baseline uses it.
 */
@KeliverGeneratedApi
public object LazyWindowSizing {
  public var viewportSized: Boolean = true

  /** Forgets every list's measured viewport, as a new guest starts (the guest profile's runs). */
  public fun forgetMeasuredViewports() {
    MeasuredViewports.Shared.clear()
  }
}

/**
 * Items composed past the measured viewport on a list's first composition: a partly shown row. One
 * row, not a share of the viewport, because the hint is already the largest viewport the list
 * showed (see [LazyWindow.onViewport]), and every row of margin is composed on every return.
 */
internal const val VIEWPORT_MARGIN_ROWS = 1

/**
 * NF3's viewport-sized first window: until the host first reports the list's viewport, the window is
 * the rows the host last measured for a list at the same place in the composition, plus
 * [VIEWPORT_MARGIN_ROWS], instead of [ScrollOptimizedLoadingStrategy]'s fixed preload. With nothing
 * measured yet (the first time a list is shown) the fixed preload applies, as before. Once the host
 * has reported, [delegate] alone decides, so scrolling is unchanged.
 */
internal class ViewportSizedStrategy(
  private val delegate: LoadingStrategy,
  private val measuredRows: Int?,
) : LoadingStrategy by delegate {
  /**
   * Snapshot state, read by [loadRange]: the host's first report must recompose the list even when
   * it leaves the delegate's own state as it was (a first report of exactly the delegate's first
   * window), or the rows past the hint would stay placeholders until the next scroll.
   */
  var hostReported by mutableStateOf(false)

  override fun loadRange(itemCount: Int): IntRange {
    // The delegate always runs, so its scroll history is the same as without the cap.
    val range = delegate.loadRange(itemCount)
    // Read only while the cap applies: a list without a hint does not recompose for the report.
    if (measuredRows == null || range.isEmpty() || hostReported) return range
    val last = minOf(range.last, range.first + measuredRows + VIEWPORT_MARGIN_ROWS - 1)
    return range.first..last
  }
}

/**
 * Rows per viewport as the host measured them (its viewport's height over its rows' heights, seen
 * in the indices it reports), by a list's place in the composition. A list that leaves the
 * composition and comes back at the same place (back to a screen that was not retained) starts with
 * a window the size of what the host showed last time. A hint only: a wrong one (the place now holds
 * another list, the screen rotated) costs placeholders or extra rows until the host's first report,
 * which corrects the window.
 *
 * The place includes every `key(...)` above the list. `KeliverNavHost` composes each back-stack entry
 * under its entry id (`SaveableStateProvider(entry.id)`), so the hint is per entry: going back to an
 * entry that was disposed finds its own measurement, but a new push of the same screen is a new
 * entry, a new place, and starts with the fixed preload. (Expected from the code; not run under
 * `KeliverNavHost`.) The guest profile's back step is the case that benefits.
 *
 * In-process JVM guests (tests, the editor's JVM renderers) share [Shared] across every list in the
 * process; tests clear it with [LazyWindowSizing.forgetMeasuredViewports].
 */
internal class MeasuredViewports(private val capacity: Int = 64) {
  private val rows = LinkedHashMap<Int, Int>()

  fun rows(site: Int): Int? = rows[site]

  fun clear() = rows.clear()

  fun measured(site: Int, rows: Int, full: Boolean) {
    val known = this.rows.remove(site)
    // A short list never lowers what a full one measured at the same place.
    this.rows[site] = if (full || known == null) rows else maxOf(known, rows)
    if (this.rows.size > capacity) this.rows.remove(this.rows.keys.first())
  }

  companion object {
    /**
     * One per guest under Zipline (one JS realm on one thread). Not synchronized: on the JVM it is
     * one per process, for single-threaded composition only.
     */
    val Shared = MeasuredViewports()
  }
}

@Composable
private fun Items(intervals: ItemIntervals, range: IntRange, pins: IntArray) {
  val sent = HashMap<String, Any>()
  // One loop, in index order: a header that the window reaches, or leaves, keeps its place among its keyed siblings, and so its state.
  val pinsBefore = pins.count { it < range.first }
  val inWindow = if (range.isEmpty()) 0 else range.last - range.first + 1
  for (i in 0 until inWindow + pins.size) {
    val index = when {
      i < pinsBefore -> pins[i]
      i < pinsBefore + inWindow -> range.first + i - pinsBefore
      else -> pins[i - inWindow]
    }
    val interval = intervals.locate(index)
    val local = index - interval.start
    val itemKey = interval.key?.invoke(local)
    val content = interval.content
    val wire = itemKey?.let(::wireKey)
    if (wire != null) checkWireKey(sent, wire, itemKey)
    key(itemKey ?: index) {
      ExtraLazyItem(key = wire, content = { content(local) })
    }
  }
}

/**
 * A guest key as the host's item key: typed, so `1` and `"1"` stay distinct; strings save in a
 * Bundle. A key of another type travels as its `toString()`, so two different keys that print the
 * same would be one key on the host (which sees only the composed window's keys; the rest are
 * placeholders keyed by index): [checkWireKey] refuses that in the window, in the guest, with a
 * message, where Compose (which compares the keys themselves) would not.
 */
internal fun wireKey(key: Any): String = when (key) {
  is String -> "s:$key"
  is Int -> "i:$key"
  is Long -> "l:$key"
  else -> "o:${key::class.simpleName}:$key"
}

internal fun checkWireKey(sent: MutableMap<String, Any>, wire: String, key: Any) {
  val earlier = sent.put(wire, key) ?: return
  require(earlier == key) {
    "Keliver: the lazy list keys $earlier and $key differ but have the same toString(), which is how a key " +
      "that is not a String, Int or Long reaches the host. Use a String, Int or Long key, or give the key type a distinct toString()."
  }
  // An equal key twice is Compose's own error. A host draws every row anyway and reports the key (design §46).
}

@Composable
public fun rememberLazyWindow(state: LazyListState, content: LazyListScope.() -> Unit): LazyWindow {
  val site = currentCompositeKeyHash
  // How many states this place has shown: the host makes a new real state for each turn (two hoisted states on one list).
  val turns = remember { intArrayOf(0) }
  val window = remember(state) {
    state.shownAt(turns[0]++)
    LazyWindow(state, site).also { it.listState = state }
  }
  // The binding records the fields a composition reads (§45.9) and moves them to the wire; the host reports only those.
  state.remote.bind()
  window.update(content)
  return window
}
