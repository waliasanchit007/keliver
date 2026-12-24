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
package dev.keliver.compose.foundation.lazy

import androidx.compose.runtime.Immutable
import dev.keliver.compose.foundation.gestures.Orientation
import dev.keliver.compose.ui.unit.IntSize
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put

/**
 * Compose's `LazyListItemInfo` (docs/COMPOSE_GENERATOR_DESIGN.md §45.9): an item the host's list laid out, as of the host's last
 * report of [LazyListState.layoutInfo]. [key] is the guest's own key for the item (the `key` it passed to `item`/`items`, or the
 * index); [contentType] is not reported (null).
 */
@Immutable
public sealed interface LazyListItemInfo {
  public val index: Int
  public val key: Any
  public val offset: Int
  public val size: Int
  public val contentType: Any? get() = null
}

/**
 * Compose's `LazyListLayoutInfo` (§45.9): the host's layout as of the host's last report. It is the host's real layout info at the
 * frame the host reported it, so after a scroll has settled every value equals Compose's; during a scroll it is at most one frame
 * old, and reported only while a composition reads [LazyListState.layoutInfo].
 */
@Immutable
public sealed interface LazyListLayoutInfo {
  public val visibleItemsInfo: List<LazyListItemInfo>
  public val viewportStartOffset: Int
  public val viewportEndOffset: Int
  public val totalItemsCount: Int
  public val viewportSize: IntSize
  public val orientation: Orientation
  public val reverseLayout: Boolean
  public val beforeContentPadding: Int
  public val afterContentPadding: Int
  public val mainAxisItemSpacing: Int
}

private class ItemInfo(
  override val index: Int,
  private val keyOf: (Int) -> Any,
  private val at: Int,
  override val size: Int,
  private val onOffsetRead: () -> Unit,
) : LazyListItemInfo {
  // The guest's own key, looked up when read: a list re-ordered without a new report gives the new key.
  override val key: Any get() = keyOf(index)

  override val offset: Int
    get() {
      onOffsetRead()
      return at
    }

  override fun toString(): String = "LazyListItemInfo(index=$index, key=$key, offset=$at, size=$size)"
}

private class LayoutInfo(
  override val visibleItemsInfo: List<LazyListItemInfo>,
  override val viewportStartOffset: Int,
  override val viewportEndOffset: Int,
  override val totalItemsCount: Int,
  override val viewportSize: IntSize,
  override val orientation: Orientation,
  override val reverseLayout: Boolean,
  override val beforeContentPadding: Int,
  override val afterContentPadding: Int,
  override val mainAxisItemSpacing: Int,
) : LazyListLayoutInfo {
  override fun toString(): String = "LazyListLayoutInfo(visible=${visibleItemsInfo.size}, total=$totalItemsCount, viewport=$viewportStartOffset..$viewportEndOffset)"
}

/** What a list reports before the host's first report of its layout, as Compose's own before the first layout. */
internal val EmptyLayoutInfo: LazyListLayoutInfo = LayoutInfo(emptyList(), 0, 0, 0, IntSize.Zero, Orientation.Vertical, false, 0, 0, 0)

/**
 * The wire form of a layout report, by short key (the host writes it, the guest reads it): `t` total, `s`/`e` viewport start and end,
 * `w`/`h` viewport size, `v` vertical, `r` reverse layout, `b`/`a` content paddings, `g` spacing, and `i` the visible
 * items as `[index, offset, size]` triples (keys are the guest's own: [keyOf] gives them back).
 */
internal fun layoutInfoFromJson(json: JsonElement?, keyOf: (Int) -> Any, onOffsetRead: () -> Unit = {}): LazyListLayoutInfo {
  val o = (json as? JsonObject) ?: return EmptyLayoutInfo
  fun int(k: String): Int = o[k]?.jsonPrimitive?.intOrNull ?: 0
  val items = (o["i"] as? JsonArray)?.map {
    val t = it.jsonArray
    val index = t[0].jsonPrimitive.intOrNull ?: 0
    ItemInfo(index, keyOf, t[1].jsonPrimitive.intOrNull ?: 0, t[2].jsonPrimitive.intOrNull ?: 0, onOffsetRead)
  } ?: emptyList()
  return LayoutInfo(
    items,
    int("s"),
    int("e"),
    int("t"),
    IntSize(int("w"), int("h")),
    if (o["v"]?.jsonPrimitive?.booleanOrNull == false) Orientation.Horizontal else Orientation.Vertical,
    o["r"]?.jsonPrimitive?.booleanOrNull ?: false,
    int("b"),
    int("a"),
    int("g"),
  )
}

/** Builds the wire form of a layout (the host's report, and tests); the reverse of [layoutInfoFromJson]. */
@dev.keliver.compose.wire.KeliverGeneratedApi
public fun layoutInfoToJson(
  items: List<Triple<Int, Int, Int>>,
  total: Int,
  viewportStart: Int,
  viewportEnd: Int,
  width: Int,
  height: Int,
  vertical: Boolean,
  reverse: Boolean,
  before: Int,
  after: Int,
  spacing: Int,
): JsonObject = buildJsonObject {
  put("t", total)
  put("s", viewportStart)
  put("e", viewportEnd)
  put("w", width)
  put("h", height)
  put("v", vertical)
  put("r", reverse)
  put("b", before)
  put("a", after)
  put("g", spacing)
  put("i", JsonArray(items.map { (i, o, s) -> JsonArray(listOf(JsonPrimitive(i), JsonPrimitive(o), JsonPrimitive(s))) }))
}
