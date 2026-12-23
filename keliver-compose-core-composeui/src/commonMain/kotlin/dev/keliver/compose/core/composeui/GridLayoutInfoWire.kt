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
package dev.keliver.compose.core.composeui

import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.lazy.grid.LazyGridLayoutInfo
import androidx.compose.foundation.lazy.staggeredgrid.LazyStaggeredGridLayoutInfo
import androidx.compose.foundation.pager.PagerLayoutInfo
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

// §45.8: the grids' `layoutInfo` on the wire (the guest reads it back in `LazyGridLayoutInfo.kt`): short keys, and each item as
// `[index, [x, y], [width, height], ...]`, the offset second so that [compareLayout] can leave it out.

private fun pair(a: Int, b: Int) = JsonArray(listOf(JsonPrimitive(a), JsonPrimitive(b)))

internal fun lazyGridLayoutInfoToJson(info: LazyGridLayoutInfo): JsonObject = buildJsonObject {
  put("t", info.totalItemsCount)
  put("s", info.viewportStartOffset)
  put("e", info.viewportEndOffset)
  put("w", info.viewportSize.width)
  put("h", info.viewportSize.height)
  put("v", info.orientation == Orientation.Vertical)
  put("r", info.reverseLayout)
  put("b", info.beforeContentPadding)
  put("a", info.afterContentPadding)
  put("g", info.mainAxisItemSpacing)
  put("m", info.maxSpan)
  put(
    "i",
    JsonArray(
      info.visibleItemsInfo.map {
        JsonArray(
          listOf(
            JsonPrimitive(it.index),
            pair(it.offset.x, it.offset.y),
            pair(it.size.width, it.size.height),
            JsonPrimitive(it.row),
            JsonPrimitive(it.column),
          ),
        )
      },
    ),
  )
}

// The page offset is second, so that [compareLayout] can leave it out, as an item's.
internal fun pagerLayoutInfoToJson(info: PagerLayoutInfo): JsonObject = buildJsonObject {
  put("p", info.pageSize)
  put("g", info.pageSpacing)
  put("s", info.viewportStartOffset)
  put("e", info.viewportEndOffset)
  put("b", info.beforeContentPadding)
  put("a", info.afterContentPadding)
  put("w", info.viewportSize.width)
  put("h", info.viewportSize.height)
  put("v", info.orientation == Orientation.Vertical)
  put("r", info.reverseLayout)
  put("i", JsonArray(info.visiblePagesInfo.map { pair(it.index, it.offset) }))
}

internal fun lazyStaggeredGridLayoutInfoToJson(info: LazyStaggeredGridLayoutInfo): JsonObject = buildJsonObject {
  put("t", info.totalItemsCount)
  put("s", info.viewportStartOffset)
  put("e", info.viewportEndOffset)
  put("w", info.viewportSize.width)
  put("h", info.viewportSize.height)
  put("v", info.orientation == Orientation.Vertical)
  put("b", info.beforeContentPadding)
  put("a", info.afterContentPadding)
  put("g", info.mainAxisItemSpacing)
  put(
    "i",
    JsonArray(
      info.visibleItemsInfo.map {
        JsonArray(
          listOf(JsonPrimitive(it.index), pair(it.offset.x, it.offset.y), pair(it.size.width, it.size.height), JsonPrimitive(it.lane)),
        )
      },
    ),
  )
}
