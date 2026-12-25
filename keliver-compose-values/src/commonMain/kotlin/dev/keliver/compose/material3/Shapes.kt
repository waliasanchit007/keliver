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
package dev.keliver.compose.material3

import androidx.compose.runtime.Immutable
import dev.keliver.compose.foundation.shape.CornerBasedShape
import dev.keliver.compose.foundation.shape.RoundedCornerShape
import dev.keliver.compose.ui.graphics.ShapeCodec
import dev.keliver.compose.ui.graphics.ShapeReference
import dev.keliver.compose.ui.unit.dp
import dev.keliver.compose.wire.JsonCodec
import dev.keliver.compose.wire.KeliverGeneratedApi
import dev.keliver.compose.wire.decodeOrElse
import dev.keliver.compose.wire.unknownForm
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject

/**
 * The guest mirror of `androidx.compose.material3.Shapes`, with Compose's constructor (a shape left out is Material 3's own) and
 * `copy`. `MaterialTheme.shapes` of a screen that provides no theme is the host's, a reference per shape (design §7, §51).
 *
 * Wire: an object of the shapes that are not the host's own: `{"medium":{"rr":[4,4,4,4]}}`.
 */
@Immutable
@Serializable(with = ShapesCodec::class)
public class Shapes(
  public val extraSmall: CornerBasedShape = RoundedCornerShape(4.dp),
  public val small: CornerBasedShape = RoundedCornerShape(8.dp),
  public val medium: CornerBasedShape = RoundedCornerShape(12.dp),
  public val large: CornerBasedShape = RoundedCornerShape(16.dp),
  public val extraLarge: CornerBasedShape = RoundedCornerShape(28.dp),
) {
  public fun copy(
    extraSmall: CornerBasedShape = this.extraSmall,
    small: CornerBasedShape = this.small,
    medium: CornerBasedShape = this.medium,
    large: CornerBasedShape = this.large,
    extraLarge: CornerBasedShape = this.extraLarge,
  ): Shapes = Shapes(extraSmall, small, medium, large, extraLarge)

  override fun equals(other: Any?): Boolean = other === this ||
    (
      other is Shapes && other.extraSmall == extraSmall && other.small == small && other.medium == medium && other.large == large &&
        other.extraLarge == extraLarge
      )

  override fun hashCode(): Int = listOf(extraSmall, small, medium, large, extraLarge).hashCode()
  override fun toString(): String = "Shapes(extraSmall=$extraSmall, small=$small, medium=$medium, large=$large, extraLarge=$extraLarge)"

  internal companion object {
    /** The host's own shapes: each a reference. */
    val Host: Shapes = Shapes(
      ShapeReference.of("shapes.extraSmall"),
      ShapeReference.of("shapes.small"),
      ShapeReference.of("shapes.medium"),
      ShapeReference.of("shapes.large"),
      ShapeReference.of("shapes.extraLarge"),
    )
  }
}

@KeliverGeneratedApi
public object ShapesCodec : JsonCodec<Shapes>("dev.keliver.compose.Shapes") {
  /** The host's own shapes. */
  override fun harmless(): Shapes = Shapes.Host

  override fun toJson(value: Shapes): JsonElement = buildJsonObject {
    fun shape(name: String, shape: CornerBasedShape, host: CornerBasedShape) {
      if (shape != host) put(name, ShapeCodec.toJson(shape))
    }
    shape("extraSmall", value.extraSmall, Shapes.Host.extraSmall)
    shape("small", value.small, Shapes.Host.small)
    shape("medium", value.medium, Shapes.Host.medium)
    shape("large", value.large, Shapes.Host.large)
    shape("extraLarge", value.extraLarge, Shapes.Host.extraLarge)
  }

  // Shape by shape, as ColorSchemeCodec reads its roles. A shape of another kind (a newer guest's) is not a CornerBasedShape.
  override fun fromJson(json: JsonElement): Shapes {
    var shapes = Shapes.Host
    for ((name, value) in json.jsonObject) {
      fun read(host: CornerBasedShape): CornerBasedShape = decodeOrElse("Shape ($name)", value, { requireNotNull(ShapeCodec.fromJson(it) as? CornerBasedShape) }) { host }
      shapes = when (name) {
        "extraSmall" -> shapes.copy(extraSmall = read(shapes.extraSmall))
        "small" -> shapes.copy(small = read(shapes.small))
        "medium" -> shapes.copy(medium = read(shapes.medium))
        "large" -> shapes.copy(large = read(shapes.large))
        "extraLarge" -> shapes.copy(extraLarge = read(shapes.extraLarge))
        else -> unknownForm("the theme shape '${name.take(32)}'", shapes)
      }
    }
    return shapes
  }
}
