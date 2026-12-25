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
package dev.keliver.compose.foundation.shape

import androidx.compose.runtime.Immutable
import androidx.compose.runtime.Stable
import dev.keliver.compose.ui.graphics.Shape
import dev.keliver.compose.ui.unit.Dp
import dev.keliver.compose.ui.unit.dp
import dev.keliver.compose.wire.toCompact
import dev.keliver.compose.wire.toComposeString
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonPrimitive

/** The guest mirror of `androidx.compose.foundation.shape.CornerSize`: a dp size or a percent. */
@Immutable
public class CornerSize internal constructor(internal val dp: Dp?, internal val percent: Int?) {
  internal fun toJson(): JsonElement = if (percent != null) JsonPrimitive("$percent%") else JsonPrimitive(dp!!.value.toCompact())
  public fun dpOrNull(): Dp? = dp
  public fun percentOrNull(): Int? = percent
  override fun equals(other: Any?): Boolean = other is CornerSize && other.dp == dp && other.percent == percent
  override fun hashCode(): Int = 31 * (dp?.hashCode() ?: 0) + (percent ?: 0)

  // As Compose's: `CornerSize(size = 8.0.dp)`, `CornerSize(size = 50.0%)` (its percent is a Float).
  override fun toString(): String = if (percent != null) "CornerSize(size = ${percent.toFloat().toComposeString()}%)" else "CornerSize(size = $dp)"
}

@Stable public fun CornerSize(size: Dp): CornerSize = CornerSize(size, null)

@Stable public fun CornerSize(percent: Int): CornerSize = CornerSize(null, percent)

@Stable public val ZeroCornerSize: CornerSize = CornerSize(0.dp)

/** The guest mirror of `androidx.compose.foundation.shape.CornerBasedShape`. */
@Immutable
public abstract class CornerBasedShape internal constructor(
  internal val storedTopStart: CornerSize,
  internal val storedTopEnd: CornerSize,
  internal val storedBottomEnd: CornerSize,
  internal val storedBottomStart: CornerSize,
) : Shape() {
  // MS4-14d (design §44.1): a theme reference (`MaterialTheme.shapes.medium`) answers the host's corner sizes from the theme
  // snapshot; the stored corners (what equals and the codec use) stay unset for it.
  public open val topStart: CornerSize get() = storedTopStart
  public open val topEnd: CornerSize get() = storedTopEnd
  public open val bottomEnd: CornerSize get() = storedBottomEnd
  public open val bottomStart: CornerSize get() = storedBottomStart

  override fun equals(other: Any?): Boolean = other != null &&
    other::class == this::class &&
    (other as CornerBasedShape).let {
      it.storedTopStart == storedTopStart && it.storedTopEnd == storedTopEnd && it.storedBottomEnd == storedBottomEnd &&
        it.storedBottomStart == storedBottomStart
    }
  override fun hashCode(): Int = listOf(this::class.simpleName, storedTopStart, storedTopEnd, storedBottomEnd, storedBottomStart).hashCode()
}

/** The guest mirror of `androidx.compose.foundation.shape.RoundedCornerShape`. */
@Immutable
public class RoundedCornerShape(
  topStart: CornerSize,
  topEnd: CornerSize,
  bottomEnd: CornerSize,
  bottomStart: CornerSize,
) : CornerBasedShape(topStart, topEnd, bottomEnd, bottomStart) {
  override fun toString(): String =
    "RoundedCornerShape(topStart = $storedTopStart, topEnd = $storedTopEnd, bottomEnd = $storedBottomEnd, bottomStart = $storedBottomStart)"
}

@Stable public fun RoundedCornerShape(corner: CornerSize): RoundedCornerShape = RoundedCornerShape(corner, corner, corner, corner)

@Stable public fun RoundedCornerShape(size: Dp): RoundedCornerShape = RoundedCornerShape(CornerSize(size))

@Stable public fun RoundedCornerShape(percent: Int): RoundedCornerShape = RoundedCornerShape(CornerSize(percent))

@Stable
public fun RoundedCornerShape(
  topStart: Dp = 0.dp,
  topEnd: Dp = 0.dp,
  bottomEnd: Dp = 0.dp,
  bottomStart: Dp = 0.dp,
): RoundedCornerShape = RoundedCornerShape(CornerSize(topStart), CornerSize(topEnd), CornerSize(bottomEnd), CornerSize(bottomStart))

@Stable
public fun RoundedCornerShape(
  topStartPercent: Int = 0,
  topEndPercent: Int = 0,
  bottomEndPercent: Int = 0,
  bottomStartPercent: Int = 0,
): RoundedCornerShape = RoundedCornerShape(
  CornerSize(topStartPercent),
  CornerSize(topEndPercent),
  CornerSize(bottomEndPercent),
  CornerSize(bottomStartPercent),
)

@Stable public val CircleShape: RoundedCornerShape = RoundedCornerShape(50)

/** The guest mirror of `androidx.compose.foundation.shape.CutCornerShape`. */
@Immutable
public class CutCornerShape(
  topStart: CornerSize,
  topEnd: CornerSize,
  bottomEnd: CornerSize,
  bottomStart: CornerSize,
) : CornerBasedShape(topStart, topEnd, bottomEnd, bottomStart)

@Stable public fun CutCornerShape(corner: CornerSize): CutCornerShape = CutCornerShape(corner, corner, corner, corner)

@Stable public fun CutCornerShape(size: Dp): CutCornerShape = CutCornerShape(CornerSize(size))

@Stable public fun CutCornerShape(percent: Int): CutCornerShape = CutCornerShape(CornerSize(percent))

@Stable
public fun CutCornerShape(
  topStart: Dp = 0.dp,
  topEnd: Dp = 0.dp,
  bottomEnd: Dp = 0.dp,
  bottomStart: Dp = 0.dp,
): CutCornerShape = CutCornerShape(CornerSize(topStart), CornerSize(topEnd), CornerSize(bottomEnd), CornerSize(bottomStart))

@Stable
public fun CutCornerShape(
  topStartPercent: Int = 0,
  topEndPercent: Int = 0,
  bottomEndPercent: Int = 0,
  bottomStartPercent: Int = 0,
): CutCornerShape = CutCornerShape(
  CornerSize(topStartPercent),
  CornerSize(topEndPercent),
  CornerSize(bottomEndPercent),
  CornerSize(bottomStartPercent),
)
