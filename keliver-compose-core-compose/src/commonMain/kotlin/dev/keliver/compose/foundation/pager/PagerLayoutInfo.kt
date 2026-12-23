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

package dev.keliver.compose.foundation.pager

import androidx.compose.runtime.Immutable
import dev.keliver.compose.foundation.gestures.Orientation
import dev.keliver.compose.foundation.text.input.LazyListStateMembers
import dev.keliver.compose.remote.RemoteObject
import dev.keliver.compose.ui.unit.IntSize
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonPrimitive

/**
 * Compose's `PageInfo` (§45.9), as of the host's last report. [key] is the page's index: a `Pager`'s `key` lambda is not in the
 * generated API.
 */
@Immutable
public sealed interface PageInfo {
  public val index: Int
  public val key: Any
  public val offset: Int
}

/**
 * Compose's `PagerLayoutInfo` (§45.9), as of the host's last report; empty before it, as Compose's before the first layout.
 * `snapPosition` and `beyondViewportPageCount` are not mirrored.
 */
@Immutable
public sealed interface PagerLayoutInfo {
  public val visiblePagesInfo: List<PageInfo>
  public val pageSize: Int
  public val pageSpacing: Int
  public val viewportStartOffset: Int
  public val viewportEndOffset: Int
  public val beforeContentPadding: Int
  public val afterContentPadding: Int
  public val viewportSize: IntSize
  public val orientation: Orientation
  public val reverseLayout: Boolean
}

private class Page(override val index: Int, private val keys: RemoteObject, private val at: Int) : PageInfo {
  override val key: Any get() = index
  override val offset: Int
    get() {
      keys.observe(LazyListStateMembers.LayoutOffsets)
      return at
    }

  override fun toString(): String = "PageInfo(index=$index, offset=$at)"
}

private class Info(
  override val visiblePagesInfo: List<PageInfo>,
  override val pageSize: Int,
  override val pageSpacing: Int,
  override val viewportStartOffset: Int,
  override val viewportEndOffset: Int,
  override val beforeContentPadding: Int,
  override val afterContentPadding: Int,
  override val viewportSize: IntSize,
  override val orientation: Orientation,
  override val reverseLayout: Boolean,
) : PagerLayoutInfo

/** The host's wire form (`pagerLayoutInfoToJson`) read back; null is the empty layout. */
internal fun pagerLayoutInfoFromJson(json: JsonElement?, remote: RemoteObject): PagerLayoutInfo {
  val o = (json as? JsonObject) ?: JsonObject(emptyMap())
  fun int(k: String): Int = o[k]?.jsonPrimitive?.intOrNull ?: 0
  val pages = (o["i"] as? JsonArray)?.map { item ->
    val t = item.jsonArray
    Page(t[0].jsonPrimitive.intOrNull ?: 0, remote, t[1].jsonPrimitive.intOrNull ?: 0)
  } ?: emptyList()
  return Info(
    pages,
    int("p"),
    int("g"),
    int("s"),
    int("e"),
    int("b"),
    int("a"),
    IntSize(int("w"), int("h")),
    if (o["v"]?.jsonPrimitive?.booleanOrNull == false) Orientation.Horizontal else Orientation.Vertical,
    o["r"]?.jsonPrimitive?.booleanOrNull ?: false,
  )
}
