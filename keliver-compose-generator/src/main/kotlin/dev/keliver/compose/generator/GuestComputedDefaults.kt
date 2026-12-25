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
  /** A `PaddingValues` factory over four `Dp`s, in Compose's parameter order, each with Compose's default. */
  private fun paddingFactory(name: String, what: String, params: List<Pair<String, Float>>): String {
    val dp = "dev.keliver.compose.ui.unit.Dp"
    val decl = params.joinToString("\n") { (p, v) -> "|  $p: $dp = $dp(${v}f)," }
    return """
      |/** Compose's `$name`: the padding of $what, computed in the guest (design §30.3). */
      |public fun $name(
      $decl
      |): dev.keliver.compose.foundation.layout.PaddingValues =
      |  dev.keliver.compose.foundation.layout.PaddingValues(start = start, top = top, end = end, bottom = bottom)
    """.trimMargin()
  }

  /** `<owner fq>.<member>` → the members' guest text (indented inside the object by the caller), in order. */
  val known: Map<String, List<Pair<String, String>>> = mapOf(
    // MS4-17f (§30.3): a `PaddingValues` factory is arithmetic over four `Dp`s the guest already mirrors, so it is computed in the guest
    // (the host receives the `contentPadding` value, `PaddingValues`, as it does `ButtonDefaults.ContentPadding`). The numbers are Compose's
    // (`TextFieldPadding`, `TextFieldWithLabelVerticalPadding`, `TextFieldWithoutLabelVerticalPadding`, `OutlinedTextFieldPadding`), which
    // SwitchPaddingTest.theGuestComputedPaddingFactoriesAreComposes compares with Compose's own factories.
    "androidx.compose.material3.TextFieldDefaults.contentPaddingWithLabel" to listOf(
      "contentPaddingWithLabel" to paddingFactory(
        "contentPaddingWithLabel",
        "[TextField]'s `contentPadding` when it has an inside label",
        listOf("start" to 16f, "end" to 16f, "top" to 8f, "bottom" to 8f),
      ),
    ),
    "androidx.compose.material3.TextFieldDefaults.contentPaddingWithoutLabel" to listOf(
      "contentPaddingWithoutLabel" to paddingFactory(
        "contentPaddingWithoutLabel",
        "[TextField]'s `contentPadding` when the label is null or above the field",
        listOf("start" to 16f, "top" to 16f, "end" to 16f, "bottom" to 16f),
      ),
    ),
    "androidx.compose.material3.OutlinedTextFieldDefaults.contentPadding" to listOf(
      "contentPadding" to paddingFactory(
        "contentPadding",
        "[OutlinedTextField]'s `contentPadding`",
        listOf("start" to 16f, "top" to 16f, "end" to 16f, "bottom" to 16f),
      ),
    ),
    // §58: a tooltip's arrow is a shape the host makes from its size (`TooltipCaretShape`), for it points at the anchor.
    // TooltipLookTest compares the size with Compose's own.
    "androidx.compose.material3.TooltipDefaults.caretShape" to listOf(
      "caretSize" to """
        |/** Compose's `caretSize`: the size of a tooltip's arrow. */
        |public val caretSize: dev.keliver.compose.ui.unit.DpSize = dev.keliver.compose.ui.unit.DpSize(dev.keliver.compose.ui.unit.Dp(16f), dev.keliver.compose.ui.unit.Dp(8f))
      """.trimMargin(),
      "caretShape" to """
        |/** Compose's `caretShape`: a tooltip's arrow of [caretSize], for `PlainTooltip` and `RichTooltip`'s `caretShape`. */
        |@OptIn(dev.keliver.compose.wire.KeliverGeneratedApi::class)
        |public fun caretShape(caretSize: dev.keliver.compose.ui.unit.DpSize = this.caretSize): dev.keliver.compose.ui.graphics.Shape =
        |  dev.keliver.compose.ui.graphics.TooltipCaretShape(caretSize)
      """.trimMargin(),
    ),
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
