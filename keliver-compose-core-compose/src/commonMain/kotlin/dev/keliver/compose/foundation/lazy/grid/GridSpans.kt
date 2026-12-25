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

package dev.keliver.compose.foundation.lazy.grid

import androidx.compose.runtime.Immutable
import dev.keliver.compose.wire.KeliverGeneratedApi
import dev.keliver.compose.wire.LazyRuns
import kotlin.jvm.JvmInline

/** The cells an item takes in its line, as `androidx.compose.foundation.lazy.grid.GridItemSpan`: `GridItemSpan(2)`. */
@Immutable
@JvmInline
public value class GridItemSpan(public val currentLineSpan: Int) {
  init {
    require(currentLineSpan > 0) { "The span value should be higher than 0" }
  }
}

/** What a `span` can read of the grid, as `androidx.compose.foundation.lazy.grid.LazyGridItemSpanScope`. */
@LazyGridScopeMarker
public sealed interface LazyGridItemSpanScope {
  /** The cells left in the line the item would start in: [maxLineSpan] when it starts a line. */
  public val maxCurrentLineSpan: Int

  /**
   * The cells in a line. Of `GridCells.Fixed` it is known at once; `Adaptive` and `FixedSize` depend on the host's width, so until
   * the host's first layout tells it, it is a large number: `GridItemSpan(maxLineSpan)` is a whole line from the start, and any
   * other arithmetic on it is right one round trip later.
   */
  public val maxLineSpan: Int
}

/** What [LazyGridItemSpanScope] answers while the host has not told the line's size: more cells than any line has. */
internal const val UNKNOWN_LINE_SPAN = 1 shl 20

/** One item's scope at a time: how many of the line's [cells] are used where it would start, and whether its span asked. */
private class SpanScope(private val cells: Int) : LazyGridItemSpanScope {
  private var used = 0
  var read = false
    private set

  fun at(used: Int) {
    this.used = used
    read = false
  }

  override val maxCurrentLineSpan: Int
    get() {
      read = true
      return cells - used
    }

  override val maxLineSpan: Int
    get() {
      read = true
      return cells
    }
}

/**
 * The spans of a grid's items, all of them (the host asks for any item's as it measures, and cannot ask the guest): evaluated once
 * per content block, not per scroll, and only for the items that were given a `span`.
 */
internal class GridSpans {
  private class Run(val count: Int, val span: (LazyGridItemSpanScope.(Int) -> GridItemSpan)?, val sticks: Boolean)

  private val runs = ArrayList<Run>()
  private var custom = false

  /** Whether a span read the line's size when [text] last ran: only then does the host have to tell it. */
  var readsLine = false
    private set

  fun add(count: Int, span: (LazyGridItemSpanScope.(Int) -> GridItemSpan)?) {
    if (count <= 0) return
    if (span != null) custom = true
    runs += Run(count, span, sticks = false)
  }

  /** A sticky header takes its whole line, as Compose's does; the host's own `stickyHeader` says so, not these spans. */
  fun addSticky() {
    runs += Run(1, null, sticks = true)
  }

  /** The spans as `LazyRuns`: "" when no item has one. [line] is the cells of a line, 0 while they are not known. */
  fun text(line: () -> Int): String {
    readsLine = false
    if (!custom) return ""
    val known = line()
    val cells = if (known > 0) known else UNKNOWN_LINE_SPAN
    val scope = SpanScope(cells)
    val out = LazyRuns.Writer()
    // Compose's own greedy fill: an item that does not fit the rest of the line starts the next one, with the span it answered.
    var used = 0
    for (run in runs) {
      val span = run.span
      if (span == null) {
        out.add(1, run.count)
        used = if (run.sticks) 0 else ((used.toLong() + run.count) % cells).toInt()
        continue
      }
      for (i in 0 until run.count) {
        scope.at(used)
        val answered = scope.span(i).currentLineSpan
        // A whole line stays one when the line's size changes (a rotation), without a message; other spans are as answered.
        out.add(if (scope.read && answered >= cells) LazyRuns.FULL_LINE else answered)
        if (scope.read) readsLine = true
        val takes = answered.coerceAtMost(cells)
        used = if (used + takes <= cells) (used + takes) % cells else takes % cells
      }
    }
    return out.build(implied = 1)
  }
}
