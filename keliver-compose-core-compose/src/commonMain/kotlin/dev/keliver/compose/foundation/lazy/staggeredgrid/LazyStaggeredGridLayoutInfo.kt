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

package dev.keliver.compose.foundation.lazy.staggeredgrid

import androidx.compose.runtime.Immutable
import dev.keliver.compose.foundation.gestures.Orientation
import dev.keliver.compose.foundation.text.input.LazyListStateMembers
import dev.keliver.compose.remote.RemoteObject
import dev.keliver.compose.ui.unit.IntOffset
import dev.keliver.compose.ui.unit.IntSize
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonPrimitive

/** Compose's `LazyStaggeredGridItemInfo` (§45.8), as of the host's last report; [key] is the guest's own, [contentType] is null. */
@Immutable
public sealed interface LazyStaggeredGridItemInfo {
  public val offset: IntOffset
  public val index: Int
  public val lane: Int
  public val key: Any
  public val size: IntSize
  public val contentType: Any? get() = null
}

/** Compose's `LazyStaggeredGridLayoutInfo` (§45.8), as of the host's last report; empty before it. */
@Immutable
public sealed interface LazyStaggeredGridLayoutInfo {
  public val visibleItemsInfo: List<LazyStaggeredGridItemInfo>
  public val totalItemsCount: Int
  public val viewportSize: IntSize
  public val viewportStartOffset: Int
  public val viewportEndOffset: Int
  public val orientation: Orientation
  public val beforeContentPadding: Int
  public val afterContentPadding: Int
  public val mainAxisItemSpacing: Int
}

private class Item(
  override val index: Int,
  private val keys: RemoteObject,
  private val at: IntOffset,
  override val size: IntSize,
  override val lane: Int,
) : LazyStaggeredGridItemInfo {
  override val key: Any get() = keys.itemKeyOf(index)
  override val offset: IntOffset
    get() {
      keys.observe(LazyListStateMembers.LayoutOffsets)
      return at
    }

  override fun toString(): String = "LazyStaggeredGridItemInfo(index=$index, offset=$at, size=$size, lane=$lane)"
}

private class Info(
  override val visibleItemsInfo: List<LazyStaggeredGridItemInfo>,
  override val totalItemsCount: Int,
  override val viewportSize: IntSize,
  override val viewportStartOffset: Int,
  override val viewportEndOffset: Int,
  override val orientation: Orientation,
  override val beforeContentPadding: Int,
  override val afterContentPadding: Int,
  override val mainAxisItemSpacing: Int,
) : LazyStaggeredGridLayoutInfo

/** The host's wire form (`lazyStaggeredGridLayoutInfoToJson`) read back; null is the empty layout. */
internal fun lazyStaggeredGridLayoutInfoFromJson(json: JsonElement?, remote: RemoteObject): LazyStaggeredGridLayoutInfo {
  val o = (json as? JsonObject) ?: JsonObject(emptyMap())
  fun int(k: String): Int = o[k]?.jsonPrimitive?.intOrNull ?: 0
  val items = (o["i"] as? JsonArray)?.map { item ->
    val t = item.jsonArray
    fun at(i: Int, j: Int): Int = t[i].jsonArray[j].jsonPrimitive.intOrNull ?: 0
    Item(t[0].jsonPrimitive.intOrNull ?: 0, remote, IntOffset(at(1, 0), at(1, 1)), IntSize(at(2, 0), at(2, 1)), t[3].jsonPrimitive.intOrNull ?: 0)
  } ?: emptyList()
  return Info(
    items,
    int("t"),
    IntSize(int("w"), int("h")),
    int("s"),
    int("e"),
    if (o["v"]?.jsonPrimitive?.booleanOrNull == false) Orientation.Horizontal else Orientation.Vertical,
    int("b"),
    int("a"),
    int("g"),
  )
}
