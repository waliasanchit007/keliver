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
package dev.keliver.compose.foundation.lazy.staggeredgrid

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
 * The guest mirror of `androidx.compose.foundation.lazy.staggeredgrid.StaggeredGridCells` (MS4-38): how a
 * staggered grid splits its cross axis into lanes. The host computes the lanes from its measured size.
 * Wire: `["f",count]`, `["a",minSizeDp]` or `["s",sizeDp]`, as `GridCells`.
 */
@Immutable
@Serializable(with = StaggeredGridCellsCodec::class)
public sealed interface StaggeredGridCells {
  /** As Compose's `StaggeredGridCells.Fixed`: [count] lanes of equal size. */
  public class Fixed(public val count: Int) : StaggeredGridCells {
    init {
      require(count > 0) { "grid with no rows/columns" }
    }
    override fun equals(other: Any?): Boolean = other is Fixed && other.count == count
    override fun hashCode(): Int = count
    override fun toString(): String = "StaggeredGridCells.Fixed($count)"
  }

  /** As Compose's `StaggeredGridCells.Adaptive`: as many lanes as fit with each at least [minSize]. */
  public class Adaptive(public val minSize: Dp) : StaggeredGridCells {
    init {
      require(minSize.value > 0f) { "invalid minSize" }
    }
    override fun equals(other: Any?): Boolean = other is Adaptive && other.minSize == minSize
    override fun hashCode(): Int = minSize.hashCode() + 1
    override fun toString(): String = "StaggeredGridCells.Adaptive($minSize)"
  }

  /** As Compose's `StaggeredGridCells.FixedSize`: as many lanes of exactly [size] as fit. */
  public class FixedSize(public val size: Dp) : StaggeredGridCells {
    init {
      require(size.value > 0f) { "invalid size" }
    }
    override fun equals(other: Any?): Boolean = other is FixedSize && other.size == size
    override fun hashCode(): Int = size.hashCode() + 2
    override fun toString(): String = "StaggeredGridCells.FixedSize($size)"
  }
}

@dev.keliver.compose.wire.KeliverGeneratedApi
public object StaggeredGridCellsCodec : JsonCodec<StaggeredGridCells>("dev.keliver.compose.StaggeredGridCells") {
  override fun harmless(): StaggeredGridCells = StaggeredGridCells.Fixed(1)

  override fun toJson(value: StaggeredGridCells): JsonElement = when (value) {
    is StaggeredGridCells.Fixed -> JsonArray(listOf(JsonPrimitive("f"), JsonPrimitive(value.count)))
    is StaggeredGridCells.Adaptive -> JsonArray(listOf(JsonPrimitive("a"), JsonPrimitive(value.minSize.value)))
    is StaggeredGridCells.FixedSize -> JsonArray(listOf(JsonPrimitive("s"), JsonPrimitive(value.size.value)))
  }

  override fun fromJson(json: JsonElement): StaggeredGridCells {
    val a = json.jsonArray
    return when (val kind = a[0].jsonPrimitive.content) {
      "f" -> StaggeredGridCells.Fixed(a[1].jsonPrimitive.int)
      "a" -> StaggeredGridCells.Adaptive(Dp(a[1].jsonPrimitive.float))
      "s" -> StaggeredGridCells.FixedSize(Dp(a[1].jsonPrimitive.float))
      else -> unknownForm("a StaggeredGridCells kind '${kind.take(16)}'", StaggeredGridCells.Fixed(1))
    }
  }
}
