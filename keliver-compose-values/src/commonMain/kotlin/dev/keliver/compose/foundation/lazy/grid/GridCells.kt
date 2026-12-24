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
package dev.keliver.compose.foundation.lazy.grid

import androidx.compose.runtime.Immutable
import dev.keliver.compose.ui.unit.Dp
import dev.keliver.compose.wire.JsonCodec
import dev.keliver.compose.wire.unknownForm
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.float
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonPrimitive

/**
 * The guest mirror of `androidx.compose.foundation.lazy.grid.GridCells` (MS4-38): how a lazy grid splits
 * its cross axis into lines. The host computes the lines from its own measured width, so the guest only
 * names the rule. Wire: `["f",count]`, `["a",minSizeDp]` or `["s",sizeDp]`.
 */
@Immutable
@Serializable(with = GridCellsCodec::class)
public sealed interface GridCells {
  /** As Compose's `GridCells.Fixed`: [count] lines of equal size. */
  public class Fixed(public val count: Int) : GridCells {
    init {
      require(count > 0) { "Provided count should be larger than zero" }
    }
    override fun equals(other: Any?): Boolean = other is Fixed && other.count == count
    override fun hashCode(): Int = count
    override fun toString(): String = "GridCells.Fixed($count)"
  }

  /** As Compose's `GridCells.Adaptive`: as many lines as fit with each at least [minSize]. */
  public class Adaptive(public val minSize: Dp) : GridCells {
    init {
      require(minSize.value > 0f) { "Provided min size should be larger than zero." }
    }
    override fun equals(other: Any?): Boolean = other is Adaptive && other.minSize == minSize
    override fun hashCode(): Int = minSize.hashCode() + 1
    override fun toString(): String = "GridCells.Adaptive($minSize)"
  }

  /** As Compose's `GridCells.FixedSize`: as many lines of exactly [size] as fit. */
  public class FixedSize(public val size: Dp) : GridCells {
    init {
      require(size.value > 0f) { "Provided size should be larger than zero." }
    }
    override fun equals(other: Any?): Boolean = other is FixedSize && other.size == size
    override fun hashCode(): Int = size.hashCode() + 2
    override fun toString(): String = "GridCells.FixedSize($size)"
  }
}

@dev.keliver.compose.wire.KeliverGeneratedApi
public object GridCellsCodec : JsonCodec<GridCells>("dev.keliver.compose.GridCells") {
  override fun harmless(): GridCells = GridCells.Fixed(1)

  override fun toJson(value: GridCells): JsonElement = when (value) {
    is GridCells.Fixed -> JsonArray(listOf(JsonPrimitive("f"), JsonPrimitive(value.count)))
    is GridCells.Adaptive -> JsonArray(listOf(JsonPrimitive("a"), JsonPrimitive(value.minSize.value)))
    is GridCells.FixedSize -> JsonArray(listOf(JsonPrimitive("s"), JsonPrimitive(value.size.value)))
  }

  override fun fromJson(json: JsonElement): GridCells {
    val a = json.jsonArray
    return when (val kind = a[0].jsonPrimitive.content) {
      "f" -> GridCells.Fixed(a[1].jsonPrimitive.int)
      "a" -> GridCells.Adaptive(Dp(a[1].jsonPrimitive.float))
      "s" -> GridCells.FixedSize(Dp(a[1].jsonPrimitive.float))
      else -> unknownForm("a GridCells kind '${kind.take(16)}'", GridCells.Fixed(1))
    }
  }
}
