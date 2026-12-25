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
 * The guest's `LazyGridScope` (MS4-38), written by hand as `LazyListScope` is (LazyDsl.kt): Compose's
 * DSL with Compose's signatures, behind which the generated `LazyVerticalGrid` and `LazyHorizontalGrid`
 * compose only a window of items. The window is in items, not lines: the host reports its first and
 * last visible item, and each composed item travels as one `ExtraLazyItem` the host renders inside the
 * real `LazyGridScope.items` lambda, so `LazyGridItemScope.animateItem` behaves as in Compose.
 *
 * Not here: `span` (Compose asks for every item's line span while it measures, items the guest has not
 * composed included, and a guest cannot answer synchronously; K13), and `stickyHeader`.
 */

/** Why a grid item's span is not in the generated API (the error overloads below). */
private const val SPAN_MESSAGE = "Keliver: a grid item's span is not in the generated API: the host asks for every item's " +
  "span as it measures, items the guest has not composed included, and the guest runs a message away (K13). " +
  "Leave it out (each item takes one cell), or put the full-width content in its own grid or above it."

/** The receiver scope of `LazyVerticalGrid` and `LazyHorizontalGrid`'s content, as `androidx.compose.foundation.lazy.grid.LazyGridScope`. */
@LazyGridScopeMarker // Compose's own marker (MS4-17g), declared by the generator in Generated.kt
public interface LazyGridScope {
  public fun item(
    key: Any? = null,
    contentType: Any? = null,
    content: @Composable LazyGridItemScope.() -> Unit,
  )

  public fun items(
    count: Int,
    key: ((index: Int) -> Any)? = null,
    contentType: (index: Int) -> Any? = { null },
    itemContent: @Composable LazyGridItemScope.(index: Int) -> Unit,
  )

  @Deprecated(SPAN_MESSAGE, level = DeprecationLevel.ERROR)
  public fun item(
    key: Any? = null,
    span: Any?,
    contentType: Any? = null,
    content: @Composable LazyGridItemScope.() -> Unit,
  ): Unit = throw UnsupportedOperationException(SPAN_MESSAGE)

  @Deprecated(SPAN_MESSAGE, level = DeprecationLevel.ERROR)
  public fun items(
    count: Int,
    key: ((index: Int) -> Any)? = null,
    span: Any?,
    contentType: (index: Int) -> Any? = { null },
    itemContent: @Composable LazyGridItemScope.(index: Int) -> Unit,
  ): Unit = throw UnsupportedOperationException(SPAN_MESSAGE)

  @Deprecated(
    "Keliver: sticky headers are not in the generated API yet (Gate B, part b). Use a header item.",
    level = DeprecationLevel.ERROR,
  )
  public fun stickyHeader(
    key: Any? = null,
    contentType: Any? = null,
    content: @Composable LazyGridItemScope.(stickyHeaderIndex: Int) -> Unit,
  ): Unit = throw UnsupportedOperationException()
}

public inline fun <T> LazyGridScope.items(
  items: List<T>,
  noinline key: ((item: T) -> Any)? = null,
  noinline contentType: (item: T) -> Any? = { null },
  crossinline itemContent: @Composable LazyGridItemScope.(item: T) -> Unit,
): Unit = items(
  count = items.size,
  key = if (key != null) { index: Int -> key(items[index]) } else null,
  contentType = { index: Int -> contentType(items[index]) },
) { itemContent(items[it]) }

public inline fun <T> LazyGridScope.itemsIndexed(
  items: List<T>,
  noinline key: ((index: Int, item: T) -> Any)? = null,
  crossinline contentType: (index: Int, item: T) -> Any? = { _, _ -> null },
  crossinline itemContent: @Composable LazyGridItemScope.(index: Int, item: T) -> Unit,
): Unit = items(
  count = items.size,
  key = if (key != null) { index: Int -> key(index, items[index]) } else null,
  contentType = { index -> contentType(index, items[index]) },
) { itemContent(it, items[it]) }

public inline fun <T> LazyGridScope.items(
  items: Array<T>,
  noinline key: ((item: T) -> Any)? = null,
  noinline contentType: (item: T) -> Any? = { null },
  crossinline itemContent: @Composable LazyGridItemScope.(item: T) -> Unit,
): Unit = items(
  count = items.size,
  key = if (key != null) { index: Int -> key(items[index]) } else null,
  contentType = { index: Int -> contentType(items[index]) },
) { itemContent(items[it]) }

public inline fun <T> LazyGridScope.itemsIndexed(
  items: Array<T>,
  noinline key: ((index: Int, item: T) -> Any)? = null,
  crossinline contentType: (index: Int, item: T) -> Any? = { _, _ -> null },
  crossinline itemContent: @Composable LazyGridItemScope.(index: Int, item: T) -> Unit,
): Unit = items(
  count = items.size,
  key = if (key != null) { index: Int -> key(index, items[index]) } else null,
  contentType = { index -> contentType(index, items[index]) },
) { itemContent(it, items[it]) }

/** A grid's content block, collected. */
private class GridIntervals :
  ItemIntervals(),
  LazyGridScope {
  override fun item(key: Any?, contentType: Any?, content: @Composable LazyGridItemScope.() -> Unit) {
    add(1, if (key != null) { _ -> key } else null) { LazyGridItemScopeInstance.content() }
  }

  override fun items(
    count: Int,
    key: ((index: Int) -> Any)?,
    contentType: (index: Int) -> Any?,
    itemContent: @Composable LazyGridItemScope.(index: Int) -> Unit,
  ) {
    add(count, key) { LazyGridItemScopeInstance.itemContent(it) }
  }
}

/**
 * The `firstVisibleItemIndex` field's tag in the generated `LazyGridState` proxy (core.lock.json's
 * remote members, append-only). Peeked, not read: a read would observe the field and make the host
 * report it on every scrolled frame, which the window does not need (the viewport event moves it).
 */
internal const val LAZY_GRID_FIRST_VISIBLE_ITEM_INDEX = 1

/**
 * The window of a generated lazy grid. The grid's commands (`scrollToItem`) run on the host's state
 * (the remote object, MS4-15), so the window follows the host's viewport report after one, never a
 * command of its own: the items at the target are placeholders until that report arrives (one round
 * trip; a list's window moves with its command instead).
 */
@Composable
@KeliverGeneratedApi
public fun rememberLazyGridWindow(state: LazyGridState, content: LazyGridScope.() -> Unit): LazyWindow {
  val site = currentCompositeKeyHash
  val window = remember(state) {
    val initial = state.remote.peek(LAZY_GRID_FIRST_VISIBLE_ITEM_INDEX)?.jsonPrimitive?.intOrNull ?: 0
    LazyWindow(initial, { null }, { _, _, _ -> }, site).also { w -> w.onKeys = { state.remote.itemKeyOf = it } }
  }
  window.itemStates = rememberLazyItemStates()
  window.update(content) { GridIntervals().apply(content) }
  return window
}
