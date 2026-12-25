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
package dev.keliver.compose.foundation.pager

import androidx.compose.runtime.Immutable
import dev.keliver.compose.ui.unit.Dp
import dev.keliver.compose.wire.JsonCodec
import dev.keliver.compose.wire.unknownForm
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.float
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonPrimitive

/**
 * The guest mirror of `androidx.compose.foundation.pager.PageSize` (MS4-38): a page fills the pager, or
 * has a fixed size. A custom `PageSize` computes its size in the host's measure pass, which a guest
 * cannot do. Wire: `["fill"]` or `["fixed",sizeDp]`.
 */
@Immutable
@Serializable(with = PageSizeCodec::class)
public sealed interface PageSize {
  /** As Compose's `PageSize.Fill`: a page takes the pager's whole main axis. */
  public object Fill : PageSize {
    override fun toString(): String = "PageSize.Fill"
  }

  /** As Compose's `PageSize.Fixed`: every page is [pageSize] on the main axis. */
  public class Fixed(public val pageSize: Dp) : PageSize {
    override fun equals(other: Any?): Boolean = other is Fixed && other.pageSize == pageSize
    override fun hashCode(): Int = pageSize.hashCode()
    override fun toString(): String = "PageSize.Fixed($pageSize)"
  }
}

@dev.keliver.compose.wire.KeliverGeneratedApi
public object PageSizeCodec : JsonCodec<PageSize>("dev.keliver.compose.PageSize") {
  override fun harmless(): PageSize = PageSize.Fill

  override fun toJson(value: PageSize): JsonElement = when (value) {
    PageSize.Fill -> JsonArray(listOf(JsonPrimitive("fill")))
    is PageSize.Fixed -> JsonArray(listOf(JsonPrimitive("fixed"), JsonPrimitive(value.pageSize.value)))
  }

  override fun fromJson(json: JsonElement): PageSize {
    val a = json.jsonArray
    return when (val kind = a[0].jsonPrimitive.content) {
      "fill" -> PageSize.Fill
      "fixed" -> PageSize.Fixed(Dp(a[1].jsonPrimitive.float))
      else -> unknownForm("a PageSize kind '${kind.take(16)}'", PageSize.Fill)
    }
  }
}
