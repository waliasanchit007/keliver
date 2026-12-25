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

package dev.keliver.compose.foundation.lazy.staggeredgrid

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.currentCompositeKeyHash
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import dev.keliver.compose.foundation.lazy.ItemIntervals
import dev.keliver.compose.foundation.lazy.LazyWindow
import dev.keliver.compose.foundation.lazy.rememberLazyItemStates
import dev.keliver.compose.wire.KeliverGeneratedApi
import dev.keliver.compose.wire.LazyRuns
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonPrimitive

/*
 * The guest's `LazyStaggeredGridScope` (MS4-38), written by hand as `LazyGridScope` is (LazyGridDsl.kt):
 * Compose's DSL behind which the generated `LazyVerticalStaggeredGrid` and `LazyHorizontalStaggeredGrid`
 * compose a window of items, each one `ExtraLazyItem` the host renders inside the real
 * `LazyStaggeredGridScope.items` lambda. Every item's `span` is evaluated when the content changes and
 * sent as runs, as a grid's are (design §56). Compose's staggered grids have no `stickyHeader`.
 */

/** The lanes an item takes, as `androidx.compose.foundation.lazy.staggeredgrid.StaggeredGridItemSpan`: all of them, or one. */
@Immutable
public class StaggeredGridItemSpan private constructor(private val name: String) {
  override fun toString(): String = name

  public companion object {
    /** The item takes every lane. */
    public val FullLine: StaggeredGridItemSpan = StaggeredGridItemSpan("FullLine")

    /** The item takes one lane, as an item with no span does. */
    public val SingleLane: StaggeredGridItemSpan = StaggeredGridItemSpan("SingleLane")
  }
}

/** The receiver scope of the staggered grids' content, as `androidx.compose.foundation.lazy.staggeredgrid.LazyStaggeredGridScope`. */
@LazyStaggeredGridScopeMarker // Compose's own marker (MS4-17g), declared by the generator in Generated.kt
public interface LazyStaggeredGridScope {
  public fun item(
    key: Any? = null,
    contentType: Any? = null,
    span: StaggeredGridItemSpan? = null,
    content: @Composable LazyStaggeredGridItemScope.() -> Unit,
  )

  public fun items(
    count: Int,
    key: ((index: Int) -> Any)? = null,
    contentType: (index: Int) -> Any? = { null },
    span: ((index: Int) -> StaggeredGridItemSpan)? = null,
    itemContent: @Composable LazyStaggeredGridItemScope.(index: Int) -> Unit,
  )
}

public inline fun <T> LazyStaggeredGridScope.items(
  items: List<T>,
  noinline key: ((item: T) -> Any)? = null,
  crossinline contentType: (item: T) -> Any? = { null },
  noinline span: ((item: T) -> StaggeredGridItemSpan)? = null,
  crossinline itemContent: @Composable LazyStaggeredGridItemScope.(item: T) -> Unit,
): Unit = items(
  count = items.size,
  key = if (key != null) { index: Int -> key(items[index]) } else null,
  contentType = { index: Int -> contentType(items[index]) },
  span = if (span != null) { index: Int -> span(items[index]) } else null,
) { itemContent(items[it]) }

public inline fun <T> LazyStaggeredGridScope.itemsIndexed(
  items: List<T>,
  noinline key: ((index: Int, item: T) -> Any)? = null,
  crossinline contentType: (index: Int, item: T) -> Any? = { _, _ -> null },
  noinline span: ((index: Int, item: T) -> StaggeredGridItemSpan)? = null,
  crossinline itemContent: @Composable LazyStaggeredGridItemScope.(index: Int, item: T) -> Unit,
): Unit = items(
  count = items.size,
  key = if (key != null) { index: Int -> key(index, items[index]) } else null,
  contentType = { index -> contentType(index, items[index]) },
  span = if (span != null) { index: Int -> span(index, items[index]) } else null,
) { itemContent(it, items[it]) }

public inline fun <T> LazyStaggeredGridScope.items(
  items: Array<T>,
  noinline key: ((item: T) -> Any)? = null,
  crossinline contentType: (item: T) -> Any? = { null },
  noinline span: ((item: T) -> StaggeredGridItemSpan)? = null,
  crossinline itemContent: @Composable LazyStaggeredGridItemScope.(item: T) -> Unit,
): Unit = items(
  count = items.size,
  key = if (key != null) { index: Int -> key(items[index]) } else null,
  contentType = { index: Int -> contentType(items[index]) },
  span = if (span != null) { index: Int -> span(items[index]) } else null,
) { itemContent(items[it]) }

public inline fun <T> LazyStaggeredGridScope.itemsIndexed(
  items: Array<T>,
  noinline key: ((index: Int, item: T) -> Any)? = null,
  crossinline contentType: (index: Int, item: T) -> Any? = { _, _ -> null },
  noinline span: ((index: Int, item: T) -> StaggeredGridItemSpan)? = null,
  crossinline itemContent: @Composable LazyStaggeredGridItemScope.(index: Int, item: T) -> Unit,
): Unit = items(
  count = items.size,
  key = if (key != null) { index: Int -> key(index, items[index]) } else null,
  contentType = { index -> contentType(index, items[index]) },
  span = if (span != null) { index: Int -> span(index, items[index]) } else null,
) { itemContent(it, items[it]) }

/** A staggered grid's content block, collected. */
private class StaggeredGridIntervals(content: LazyStaggeredGridScope.() -> Unit) :
  ItemIntervals(),
  LazyStaggeredGridScope {
  private val runs = LazyRuns.Writer()

  init {
    content()
    spans = runs.build(implied = 1)
  }

  override fun item(
    key: Any?,
    contentType: Any?,
    span: StaggeredGridItemSpan?,
    content: @Composable LazyStaggeredGridItemScope.() -> Unit,
  ) {
    add(1, if (key != null) { _ -> key } else null) { LazyStaggeredGridItemScopeInstance.content() }
    runs.add(lanesOf(span))
  }

  override fun items(
    count: Int,
    key: ((index: Int) -> Any)?,
    contentType: (index: Int) -> Any?,
    span: ((index: Int) -> StaggeredGridItemSpan)?,
    itemContent: @Composable LazyStaggeredGridItemScope.(index: Int) -> Unit,
  ) {
    add(count, key) { LazyStaggeredGridItemScopeInstance.itemContent(it) }
    if (span == null) runs.add(1, count) else for (i in 0 until count) runs.add(lanesOf(span(i)))
  }

  private fun lanesOf(span: StaggeredGridItemSpan?): Int = if (span === StaggeredGridItemSpan.FullLine) LazyRuns.FULL_LINE else 1
}

/** The `firstVisibleItemIndex` field's tag in the generated `LazyStaggeredGridState` proxy (core.lock.json, append-only). */
internal const val LAZY_STAGGERED_GRID_FIRST_VISIBLE_ITEM_INDEX = 1

/**
 * The window of a generated staggered grid, as a grid's (`rememberLazyGridWindow`): it follows the
 * host's viewport reports, and the state's commands run on the host.
 */
@Composable
@KeliverGeneratedApi
public fun rememberLazyStaggeredGridWindow(state: LazyStaggeredGridState, content: LazyStaggeredGridScope.() -> Unit): LazyWindow {
  val site = currentCompositeKeyHash
  val window = remember(state) {
    val initial = state.remote.peek(LAZY_STAGGERED_GRID_FIRST_VISIBLE_ITEM_INDEX)?.jsonPrimitive?.intOrNull ?: 0
    LazyWindow(initial, { null }, { _, _, _ -> }, site).also { w -> w.onKeys = { state.remote.itemKeyOf = it } }
  }
  window.itemStates = rememberLazyItemStates()
  // Derived, as a grid's: a scroll evaluates no span.
  val intervals by remember(content) { derivedStateOf { StaggeredGridIntervals(content) } }
  window.update(intervals)
  return window
}
