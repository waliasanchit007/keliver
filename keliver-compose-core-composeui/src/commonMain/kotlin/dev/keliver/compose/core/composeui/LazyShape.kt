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
@file:OptIn(dev.keliver.compose.wire.KeliverGeneratedApi::class)

package dev.keliver.compose.core.composeui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import dev.keliver.compose.wire.LazyRuns

/**
 * What the guest said of ALL the items of one lazy container (design §56), whichever it composed: which stick, which outside the window
 * it composed too, how many cells each takes. Snapshot state of its own, read in the container's content block and while it is laid
 * out, so a change updates the items without recomposing the renderer. A text this host cannot read is reported and counts as none:
 * the headers then scroll away as items, and every item takes one cell.
 */
internal class LazyShape {
  /** The items that stick, ascending. */
  var stickyItems: IntArray by mutableStateOf(NONE)
    private set

  /** The items outside the window that are among the guest's children, ascending. */
  var pinnedItems: IntArray by mutableStateOf(NONE)
    private set
  private var runs: LazyRuns by mutableStateOf(LazyRuns.None)

  /** Where the guest wants the cells of a line told ([ReportLazyLanes]); null when no span reads them. */
  var lanesReport: ((Int) -> Unit)? by mutableStateOf(null)
    private set

  val sticks: Boolean get() = stickyItems.isNotEmpty()
  val spans: Boolean get() = runs.size > 0

  fun sticky(text: String) {
    // Past the cap the first headers stick and the rest scroll as plain items: never none for a long list.
    stickyItems = LazyRuns.readFirstPositions(text, LazyRuns.MAX_STICKY_POSITIONS) {
      reportMismatchOnce("a lazy list: more than ${LazyRuns.MAX_STICKY_POSITIONS} sticky headers; the first ones stick, the rest scroll")
    } ?: NONE.also { unreadable("which items stick") }
  }

  fun pinned(text: String) {
    pinnedItems = positions(text, "which items are composed outside the window", LazyRuns.MAX_POSITIONS)
  }

  fun spans(text: String) {
    runs = LazyRuns.read(text) ?: LazyRuns.None.also { unreadable("the items' spans") }
  }

  fun lanes(report: ((Int) -> Unit)?) {
    lanesReport = report
  }

  private fun positions(text: String, what: String, limit: Int): IntArray = LazyRuns.readPositions(text, limit) ?: NONE.also { unreadable(what) }

  private fun unreadable(what: String) = reportMismatchOnce("a lazy list: this host cannot read $what; it draws the list without")

  fun sticksAt(index: Int): Boolean = stickyItems.find(index) >= 0

  /** The cells the item at [index] takes: 0 is the whole line, which a sticky header always takes. */
  fun spanAt(index: Int): Int = if (sticksAt(index)) LazyRuns.FULL_LINE else runs.valueAt(index, orElse = 1)

  private var starts: IntArray = NONE
  private var startsOf: List<Any> = emptyList()

  /**
   * The first item of each line of a grid of [total] items with [lanes] cells to a line, as Compose fills it: an item that does not
   * fit the rest of a line starts the next. Counted when a fling asks, and kept while the grid's items and lines stay the same.
   * Null for more than [LazyRuns.MAX_POSITIONS] items: counting them would hold up the frame, or not fit in memory.
   */
  fun lineStarts(total: Int, lanes: Int): IntArray? {
    if (total > LazyRuns.MAX_POSITIONS) return null
    val of = listOf(runs, stickyItems, total, lanes)
    if (of != startsOf) {
      val out = IntArray(total)
      var lines = 0
      var used = lanes
      for (i in 0 until total) {
        val span = spanAt(i).let { if (it == LazyRuns.FULL_LINE) lanes else it.coerceIn(1, lanes) }
        if (used + span > lanes) {
          out[lines++] = i
          used = 0
        }
        used += span
      }
      starts = out.copyOf(lines)
      startsOf = of
    }
    return starts
  }

  internal companion object {
    val NONE = IntArray(0)
  }
}

/** The place of [value] among these ascending numbers; when it is not there, `-(the place it would take) - 1`. */
internal fun IntArray.find(value: Int): Int {
  var lo = 0
  var hi = size - 1
  while (lo <= hi) {
    val mid = (lo + hi) ushr 1
    val at = this[mid]
    when {
      at < value -> lo = mid + 1
      at > value -> hi = mid - 1
      else -> return mid
    }
  }
  return -lo - 1
}

/**
 * How many items are before the window, of the [before] the guest named: Compose counts items from 0, and all of them in an `Int`. What is
 * out of that is limited and reported once, so a released host draws the guest's rows and never throws.
 */
internal fun lazyBefore(before: Int, children: Int): Int = limitedCount(before, Int.MAX_VALUE - children)

/** As [lazyBefore], for the items after the window ([until] items are before and in it). */
private fun lazyAfter(after: Int, until: Int): Int = limitedCount(after, Int.MAX_VALUE - until)

private fun limitedCount(count: Int, most: Int): Int {
  if (count in 0..most) return count
  reportMismatchOnce("a lazy container: the counts of the items before and after the composed ones are out of range; they are limited to what a list can hold")
  return count.coerceIn(0, most)
}

/**
 * Which of all the items each of the guest's [children] is: the pinned ones before the window, the window ([before] items precede it),
 * the pinned ones after it, in item order. Pins that do not fit that are reported, and the children are then all taken as the window.
 */
internal class LazyItems(private val children: List<*>, before: Int, after: Int, internal val shape: LazyShape?) {
  private val before: Int = lazyBefore(before, children.size)
  private val pins: IntArray = fitting(shape?.pinnedItems ?: LazyShape.NONE)

  /** The pins before the window, which are the guest's first children. */
  internal val pinsBefore: Int = pins.find(before).let { if (it < 0) -it - 1 else it }

  /** The children that are the window. */
  internal val windowSize: Int = children.size - pins.size
  val total: Int = (this.before + windowSize).let { it + lazyAfter(after, it) }

  val size: Int get() = children.size

  private fun fitting(pins: IntArray): IntArray {
    if (pins.isEmpty()) return pins
    val window = children.size - pins.size
    val at = pins.find(before)
    val firstAfter = if (at < 0) -at - 1 else at
    val fits = window >= 0 && (firstAfter == pins.size || pins[firstAfter] >= before + window)
    if (!fits) reportMismatchOnce("a lazy list: the items composed outside the window do not fit it; the rows may be out of place")
    return if (fits) pins else LazyShape.NONE
  }

  fun child(place: Int): ComposeUiExtraLazyItem? = children.getOrNull(place) as? ComposeUiExtraLazyItem

  /** The item the child at [place] is. */
  fun indexOf(place: Int): Int = when {
    place < pinsBefore -> pins[place]
    place < pinsBefore + windowSize -> before + place - pinsBefore
    else -> pins[place - windowSize]
  }

  /** The guest's row for the item at [index], or null when it did not compose it. */
  fun at(index: Int): ComposeUiExtraLazyItem? {
    val place = if (index in before until before + windowSize) {
      pinsBefore + index - before
    } else {
      val pin = pins.find(index)
      if (pin < 0) return null
      if (pin < pinsBefore) pin else pin + windowSize
    }
    return child(place)
  }

  /** The items as runs of plain ones ([items], from an index, so many) and single sticky ones. */
  inline fun declare(items: (from: Int, count: Int) -> Unit, sticky: (index: Int) -> Unit) {
    var from = 0
    for (header in shape?.stickyItems ?: LazyShape.NONE) {
      // A frame of a list (its first rows only) names headers it does not have.
      if (header >= total) break
      if (header > from) items(from, header - from)
      sticky(header)
      from = header + 1
    }
    if (from < total || from == 0) items(from, total - from)
  }
}

/**
 * The laid-out items that are where the list placed them, of [laid] (in index order): without the header that is stuck to the start,
 * which is laid out far from its place among the rows, and with the first item, if it is a header that sticks as it leaves, at the
 * offset it would have. [first] is the list's first visible item, from its scroll position.
 */
internal fun inPlace(laid: List<LazyLaid>, first: Int, spacing: Int, shape: LazyShape?): List<LazyLaid> {
  if (shape == null || !shape.sticks || laid.isEmpty()) return laid
  var from = laid.indexOfFirst { it.index >= first }
  if (from < 0) return laid
  val out = laid.toMutableList()
  val header = out[from]
  val next = out.getOrNull(from + 1)
  if (next != null && next.index == header.index + 1 && shape.sticksAt(header.index) && !shape.sticksAt(next.index)) {
    val natural = next.offset - spacing - header.size
    if (natural < header.offset) out[from] = LazyLaid(header.index, header.line, natural, header.size, header.key, header.contentType)
  }
  // Rows before the first visible one are laid out in the content padding: those that end where the next starts.
  while (from > 0) {
    val row = out[from]
    val previous = out[from - 1]
    val sameLine = previous.offset == row.offset && !shape.sticksAt(previous.index) && !shape.sticksAt(row.index)
    if (previous.index != row.index - 1 || !(sameLine || previous.offset + previous.size + spacing <= row.offset)) break
    from--
  }
  return out.subList(from, out.size)
}

/** Tells the guest the cells of a grid's line when one of its spans reads them (`contentLanes`): after the first layout, and when it changes. */
@Composable
internal fun ReportLazyLanes(host: LazyHost) {
  val report = host.shape?.lanesReport ?: return
  val latest by rememberUpdatedState(report)
  LaunchedEffect(host) {
    snapshotFlow { (host.source as? GridSource)?.cells ?: 0 }.collect { if (it > 0) latest(it) }
  }
}
