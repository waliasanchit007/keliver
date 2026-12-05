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
package dev.keliver.compose.generator

/**
 * MS4-17b (design §31): `*Defaults` members the guest computes itself, written into the generated object (keliver-compose-values'
 * `GeneratedDefaults.kt`) when the values owner's config lists them (`guestComputedDefaults`). Each is Compose's own arithmetic
 * over values the guest already mirrors, so its result crosses as an ordinary value and needs no factory tag or host replay.
 *
 * `SegmentedButtonDefaults.itemShape(index, count)` is the shape every segmented button is given (it has no default), so
 * without it no same-source segmented row compiles. Compose returns `baseShape` for a single button, `baseShape.start()` for
 * the first, `baseShape.end()` for the last and `RectangleShape` between; `start()`/`end()` copy the shape with the other
 * side's corners at 0 dp. `baseShape` is `OutlinedSegmentedButtonTokens.Shape`, the full-corner token, which Compose draws as
 * `CircleShape` (a 50 % rounded corner) whatever the theme: so the guest's `baseShape` is `CircleShape`.
 */
object GuestComputedDefaults {
  /** `<owner fq>.<member>` → the members' guest text (indented inside the object by the caller), in order. */
  val known: Map<String, List<Pair<String, String>>> = mapOf(
    "androidx.compose.material3.SegmentedButtonDefaults.itemShape" to listOf(
      "baseShape" to """
        |/** Compose's `baseShape` (`OutlinedSegmentedButtonTokens.Shape`, the full-corner token, drawn as `CircleShape`). */
        |public val baseShape: dev.keliver.compose.foundation.shape.CornerBasedShape
        |  @androidx.compose.runtime.Composable
        |  get() = dev.keliver.compose.foundation.shape.CircleShape
      """.trimMargin(),
      "itemShape" to """
        |/** Compose's `itemShape`, computed in the guest: [baseShape] for one button, its start for the first, its end for the last, a rectangle between. */
        |@androidx.compose.runtime.Composable
        |public fun itemShape(
        |  index: Int,
        |  count: Int,
        |  baseShape: dev.keliver.compose.foundation.shape.CornerBasedShape = this.baseShape,
        |): dev.keliver.compose.ui.graphics.Shape {
        |  if (count == 1) return baseShape
        |  val zero = dev.keliver.compose.foundation.shape.CornerSize(dev.keliver.compose.ui.unit.Dp(0f))
        |  fun copy(topStart: dev.keliver.compose.foundation.shape.CornerSize, topEnd: dev.keliver.compose.foundation.shape.CornerSize, bottomEnd: dev.keliver.compose.foundation.shape.CornerSize, bottomStart: dev.keliver.compose.foundation.shape.CornerSize): dev.keliver.compose.ui.graphics.Shape =
        |    if (baseShape is dev.keliver.compose.foundation.shape.CutCornerShape) {
        |      dev.keliver.compose.foundation.shape.CutCornerShape(topStart, topEnd, bottomEnd, bottomStart)
        |    } else {
        |      dev.keliver.compose.foundation.shape.RoundedCornerShape(topStart, topEnd, bottomEnd, bottomStart)
        |    }
        |  return when (index) {
        |    0 -> copy(baseShape.topStart, zero, zero, baseShape.bottomStart)
        |    count - 1 -> copy(zero, baseShape.topEnd, baseShape.bottomEnd, zero)
        |    else -> dev.keliver.compose.ui.graphics.RectangleShape
        |  }
        |}
      """.trimMargin(),
    ),
  )
}
