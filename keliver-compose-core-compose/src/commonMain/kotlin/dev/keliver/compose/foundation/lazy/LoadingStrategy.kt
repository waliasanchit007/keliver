/*
 * Copyright (C) 2024 Square, Inc.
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
package dev.keliver.compose.foundation.lazy

import kotlin.math.abs

/*
 * The lazy lists' guest window (LazyDsl.kt): which items the guest composes. It began as a copy of the legacy
 * keliver-lazylayout-compose (LoadingStrategy, ScrollOptimizedLoadingStrategy and the window half of its LazyListState), so that the
 * product depends on no legacy module (docs/MS4_PLAN.md, MS4-03). It keeps the legacy preload sizes; how the window moves is its own
 * (0.5.0): the legacy one keeps its history in snapshot state that it writes while the list composes, so one row of scrolling composed
 * the list four times and built and dropped 11 rows. Nothing here is snapshot state: [LazyWindow] recomposes the list when the host
 * reports, and `loadRange` is then called once. The prototype (keliver-compose-gatea-compose) keeps using the legacy module until MS4-40.
 */

/** Decides which items of a lazy list the guest composes. */
internal interface LoadingStrategy {
  /**
   * Returns the index of the first item that is visible on screen. The item may be partially
   * visible.
   *
   * This may temporarily be larger than the total number of items in the model. This will occur if
   * the number of items in the model shrinks.
   */
  val firstVisibleIndex: Int

  /**
   * Returns the index of the last item that is visible on screen. The item may be partially
   * visible.
   *
   * This may temporarily be larger than the total number of items in the model. This will occur if
   * the number of items in the model shrinks.
   */
  val lastVisibleIndex: Int

  /** Perform a programmatic scroll to [firstVisibleIndex]. */
  fun scrollTo(firstVisibleIndex: Int)

  /** React to a user-initiated scroll to the target range. */
  fun onUserScroll(firstVisibleIndex: Int, lastVisibleIndex: Int)

  /**
   * Returns the range of items to render into the view tree. This should be a slice of
   * `0..(itemCount - 1)`. It should cover the most-recently scrolled to `firstIndex..lastIndex`
   * range, plus any adjacent indexes to preload.
   */
  fun loadRange(itemCount: Int): IntRange
}

private const val DEFAULT_PRELOAD_ITEM_COUNT = 15
private const val SCROLL_IN_PROGRESS_PRELOAD_ITEM_COUNT = 5
private const val PRIMARY_PRELOAD_ITEM_COUNT = 20

/**
 * The window follows the viewport.
 *
 * - **At first** (and at the host's first report) it is the viewport and [defaultPreloadItemCount] items past it.
 * - **A slow scroll**, a row or a small part of the viewport at a time, moves it by as many items: what comes in at one end is new, what
 *   leaves at the other is dropped, and at most [defaultPreloadItemCount] items stay behind the viewport.
 * - **A fast scroll or a jump** loads [primaryPreloadItemCount] items ahead and [scrollInProgressPreloadItemCount] behind in one step, and
 *   keeps the items it already has next to those.
 * - **A viewport that did not move** changes nothing, however often the list recomposes.
 */
internal class ScrollOptimizedLoadingStrategy(
  private val defaultPreloadItemCount: Int = DEFAULT_PRELOAD_ITEM_COUNT,
  private val scrollInProgressPreloadItemCount: Int = SCROLL_IN_PROGRESS_PRELOAD_ITEM_COUNT,
  private val primaryPreloadItemCount: Int = PRIMARY_PRELOAD_ITEM_COUNT,
  /** The fewest items a viewport may move by and still count as a slow scroll; 0 for a pager, where one page is a whole viewport. */
  private val slowStepItemCount: Int = 1,
) : LoadingStrategy {
  /** Bounds of what the user is looking at. Everything else is placeholders! */
  override var firstVisibleIndex: Int = 0
    private set
  override var lastVisibleIndex: Int = 0
    private set

  /** Whether [firstVisibleIndex] and [lastVisibleIndex] are the host's: until then they are the guest's guess. */
  private var reported = false

  /** The window, `begin until end`, not clamped to the items there are (more may come); null before the first load. */
  private var window: Window? = null

  private class Window(val begin: Int, val end: Int, val first: Int, val last: Int, val reported: Boolean)

  override fun scrollTo(firstVisibleIndex: Int) {
    require(firstVisibleIndex >= 0)

    val delta = (lastVisibleIndex - this.firstVisibleIndex)
    this.firstVisibleIndex = firstVisibleIndex
    this.lastVisibleIndex = firstVisibleIndex + delta
  }

  override fun onUserScroll(firstVisibleIndex: Int, lastVisibleIndex: Int) {
    this.firstVisibleIndex = firstVisibleIndex
    this.lastVisibleIndex = lastVisibleIndex
    reported = true
  }

  override fun loadRange(itemCount: Int): IntRange {
    val next = next(window)
    window = next
    return next.begin.coerceIn(0, itemCount) until next.end.coerceIn(0, itemCount)
  }

  private fun next(now: Window?): Window {
    val first = firstVisibleIndex
    val last = lastVisibleIndex
    if (now == null) {
      val end = last + defaultPreloadItemCount
      // Nothing says how many items a viewport holds yet: assume the preload, so that a programmatic scroll loads as many there.
      if (last == 0) lastVisibleIndex = end
      return Window(first, end, first, lastVisibleIndex, reported)
    }

    val byFirst = first - now.first
    val byLast = last - now.last
    if (byFirst == 0 && byLast == 0 && now.reported == reported) return now

    // The rows already there are next to the viewport: do not rush to remove them.
    val contiguous = first <= now.end && last >= now.begin
    if (!contiguous) {
      return when {
        !now.reported && reported -> window(first, last + defaultPreloadItemCount)
        byFirst < 0 -> window(first - primaryPreloadItemCount, last + scrollInProgressPreloadItemCount)
        else -> window(first - scrollInProgressPreloadItemCount, last + primaryPreloadItemCount)
      }
    }

    // What stays on either side of the viewport, of what is there.
    val begin = now.begin.coerceIn(first - defaultPreloadItemCount, first)
    val end = now.end.coerceIn(last + 1, last + defaultPreloadItemCount)
    if (!now.reported && reported) return window(begin, last + defaultPreloadItemCount)

    val slowStep = maxOf(slowStepItemCount, (last - first + 1) / SLOW_VIEWPORT_FRACTION)
    if (maxOf(abs(byFirst), abs(byLast)) <= slowStep) {
      return window(
        begin = if (byFirst < 0) minOf(now.begin + byFirst, first - scrollInProgressPreloadItemCount) else begin,
        end = if (byLast > 0) {
          (now.end + byLast).coerceIn(last + scrollInProgressPreloadItemCount, maxOf(now.end, last + defaultPreloadItemCount))
        } else {
          end
        },
      )
    }
    return when {
      byFirst > 0 -> window(minOf(begin, first - scrollInProgressPreloadItemCount), last + primaryPreloadItemCount)
      byFirst < 0 -> window(first - primaryPreloadItemCount, maxOf(end, last + scrollInProgressPreloadItemCount))
      else -> window(begin, last + defaultPreloadItemCount)
    }
  }

  private fun window(begin: Int, end: Int) = Window(begin, end, firstVisibleIndex, lastVisibleIndex, reported)

  private companion object {
    /** A viewport that moved by up to a quarter of what it shows (2 rows of 10) is a slow scroll. */
    const val SLOW_VIEWPORT_FRACTION = 4
  }
}

/**
 * Programmatic scrolls (the guest's commands) and the host's reported viewport, through [strategy], give the range of items to compose.
 */
internal class LazyWindowState(
  private val strategy: LoadingStrategy,
) {
  /** Once we receive a user scroll, we limit which programmatic scrolls we apply. */
  private var userScrolled = false

  /**
   * Perform a programmatic scroll. (Whether it animates is the host's business: the generated
   * lists send the command in their own state's wire, `LazyListStateWire`.)
   */
  fun programmaticScroll(
    firstIndex: Int,
    clobberUserScroll: Boolean = true,
  ) {
    require(firstIndex >= 0)
    if (!clobberUserScroll && userScrolled) return

    strategy.scrollTo(firstIndex)
  }

  /** React to a user-initiated scroll. */
  fun onUserScroll(firstIndex: Int, lastIndex: Int) {
    if (firstIndex > 0) {
      userScrolled = true
    }

    strategy.onUserScroll(firstIndex, lastIndex)
  }

  fun loadRange(itemCount: Int): IntRange {
    return strategy.loadRange(itemCount)
  }
}
