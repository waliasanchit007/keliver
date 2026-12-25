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
import androidx.compose.runtime.currentCompositeKeyHash
import androidx.compose.runtime.remember
import dev.keliver.compose.foundation.lazy.ItemIntervals
import dev.keliver.compose.foundation.lazy.LazyWindow
import dev.keliver.compose.foundation.lazy.rememberLazyItemStates
import dev.keliver.compose.wire.KeliverGeneratedApi
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonPrimitive

/*
 * The guest's `LazyStaggeredGridScope` (MS4-38), written by hand as `LazyGridScope` is (LazyGridDsl.kt):
 * Compose's DSL behind which the generated `LazyVerticalStaggeredGrid` and `LazyHorizontalStaggeredGrid`
 * compose a window of items, each one `ExtraLazyItem` the host renders inside the real
 * `LazyStaggeredGridScope.items` lambda. Not here: `span` (`StaggeredGridItemSpan.FullLine`), which the
 * host asks for as it measures, items the guest has not composed included (K13).
 */

/** Why a staggered grid item's span is not in the generated API (the error overloads below). */
private const val SPAN_MESSAGE = "Keliver: a staggered grid item's span is not in the generated API: the host asks for " +
  "every item's span as it measures, items the guest has not composed included, and the guest runs a message away " +
  "(K13). Leave it out (each item takes one lane), or put the full-width content above the grid."

/** The receiver scope of the staggered grids' content, as `androidx.compose.foundation.lazy.staggeredgrid.LazyStaggeredGridScope`. */
@LazyStaggeredGridScopeMarker // Compose's own marker (MS4-17g), declared by the generator in Generated.kt
public interface LazyStaggeredGridScope {
  public fun item(
    key: Any? = null,
    contentType: Any? = null,
    content: @Composable LazyStaggeredGridItemScope.() -> Unit,
  )

  public fun items(
    count: Int,
    key: ((index: Int) -> Any)? = null,
    contentType: (index: Int) -> Any? = { null },
    itemContent: @Composable LazyStaggeredGridItemScope.(index: Int) -> Unit,
  )

  @Deprecated(SPAN_MESSAGE, level = DeprecationLevel.ERROR)
  public fun item(
    key: Any? = null,
    contentType: Any? = null,
    span: Any?,
    content: @Composable LazyStaggeredGridItemScope.() -> Unit,
  ): Unit = throw UnsupportedOperationException(SPAN_MESSAGE)

  @Deprecated(SPAN_MESSAGE, level = DeprecationLevel.ERROR)
  public fun items(
    count: Int,
    key: ((index: Int) -> Any)? = null,
    contentType: (index: Int) -> Any? = { null },
    span: Any?,
    itemContent: @Composable LazyStaggeredGridItemScope.(index: Int) -> Unit,
  ): Unit = throw UnsupportedOperationException(SPAN_MESSAGE)
}

public inline fun <T> LazyStaggeredGridScope.items(
  items: List<T>,
  noinline key: ((item: T) -> Any)? = null,
  crossinline contentType: (item: T) -> Any? = { null },
  crossinline itemContent: @Composable LazyStaggeredGridItemScope.(item: T) -> Unit,
): Unit = items(
  count = items.size,
  key = if (key != null) { index: Int -> key(items[index]) } else null,
  contentType = { index: Int -> contentType(items[index]) },
) { itemContent(items[it]) }

public inline fun <T> LazyStaggeredGridScope.itemsIndexed(
  items: List<T>,
  noinline key: ((index: Int, item: T) -> Any)? = null,
  crossinline contentType: (index: Int, item: T) -> Any? = { _, _ -> null },
  crossinline itemContent: @Composable LazyStaggeredGridItemScope.(index: Int, item: T) -> Unit,
): Unit = items(
  count = items.size,
  key = if (key != null) { index: Int -> key(index, items[index]) } else null,
  contentType = { index -> contentType(index, items[index]) },
) { itemContent(it, items[it]) }

public inline fun <T> LazyStaggeredGridScope.items(
  items: Array<T>,
  noinline key: ((item: T) -> Any)? = null,
  crossinline contentType: (item: T) -> Any? = { null },
  crossinline itemContent: @Composable LazyStaggeredGridItemScope.(item: T) -> Unit,
): Unit = items(
  count = items.size,
  key = if (key != null) { index: Int -> key(items[index]) } else null,
  contentType = { index: Int -> contentType(items[index]) },
) { itemContent(items[it]) }

public inline fun <T> LazyStaggeredGridScope.itemsIndexed(
  items: Array<T>,
  noinline key: ((index: Int, item: T) -> Any)? = null,
  crossinline contentType: (index: Int, item: T) -> Any? = { _, _ -> null },
  crossinline itemContent: @Composable LazyStaggeredGridItemScope.(index: Int, item: T) -> Unit,
): Unit = items(
  count = items.size,
  key = if (key != null) { index: Int -> key(index, items[index]) } else null,
  contentType = { index -> contentType(index, items[index]) },
) { itemContent(it, items[it]) }

/** A staggered grid's content block, collected. */
private class StaggeredGridIntervals :
  ItemIntervals(),
  LazyStaggeredGridScope {
  override fun item(key: Any?, contentType: Any?, content: @Composable LazyStaggeredGridItemScope.() -> Unit) {
    add(1, if (key != null) { _ -> key } else null) { LazyStaggeredGridItemScopeInstance.content() }
  }

  override fun items(
    count: Int,
    key: ((index: Int) -> Any)?,
    contentType: (index: Int) -> Any?,
    itemContent: @Composable LazyStaggeredGridItemScope.(index: Int) -> Unit,
  ) {
    add(count, key) { LazyStaggeredGridItemScopeInstance.itemContent(it) }
  }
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
  window.update(content) { StaggeredGridIntervals().apply(content) }
  return window
}
