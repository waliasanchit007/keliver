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
@file:OptIn(ExperimentalRecipeExpansions::class, ExperimentalTestApi::class, ExperimentalKeliverAppComponentsApi::class)

package dev.keliver.portal.compose.render

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import dev.keliver.compose.annotations.ExperimentalKeliverAppComponentsApi
import dev.keliver.portal.document.DocNode
import dev.keliver.portal.document.PropValue
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import legacy.recipes.StyledText

/**
 * U83: the canvas's table for `StyledText` ([RecipeExpansions]) against the recipe's own body, RUN: the migration tool's
 * `StyledText.kt` is compiled into this test as native Compose (the Gradle task `copyRecipeSources`), composed for a grid of
 * arguments, and the text layout it drew (size, weight, style, decoration, line height, letter spacing, colour, alignment,
 * overflow, maximum lines) is compared, property by property, with the node the table makes for the same arguments.
 *
 * A property the table does not set (`lineHeight`, `letterSpacing`, `color`, `textDecoration`, `maxLines`) is the host's `Text`
 * default; it must equal what the recipe's own default call draws (the baseline), so a table that drops a property the
 * arguments set fails. The recipe is the oracle: when its body changes, the fingerprint test ([RecipeFingerprintTest]) fails first,
 * and this one says what the table then gets wrong. Grid: each parameter alone over its interesting values (colour roles 0 to 10,
 * `colorArgb` set and unset, the weight's edges, every alignment and overflow, line height, letter spacing, decoration), then pairs
 * and a few whole-recipe combinations.
 */
class RecipeExpansionBodyTest {
  private val colors = lightColorScheme()

  private companion object {
    const val TEXT = "Sample text"
  }

  private fun draw(args: Map<String, Any?>): TextLayoutResult {
    var layout: TextLayoutResult? = null
    runComposeUiTest {
      setContent {
        MaterialTheme(colorScheme = colors) { Recipe(args) }
      }
      val node = onNodeWithText(TEXT).fetchSemanticsNode()
      val out = ArrayList<TextLayoutResult>()
      node.config[SemanticsActions.GetTextLayoutResult].action!!.invoke(out)
      layout = out.single()
    }
    return layout!!
  }

  @Composable
  private fun Recipe(a: Map<String, Any?>) {
    StyledText(
      text = TEXT,
      fontSize = a["fontSize"] as? Int ?: 14,
      bold = a["bold"] as? Boolean ?: false,
      colorArgb = a["colorArgb"] as? Int ?: 0,
      align = a["align"] as? Int ?: 0,
      maxLines = a["maxLines"] as? Int ?: 0,
      overflow = a["overflow"] as? Int ?: 0,
      lineHeightSp = a["lineHeightSp"] as? Int ?: 0,
      letterSpacingX100 = a["letterSpacingX100"] as? Int ?: 0,
      italic = a["italic"] as? Boolean ?: false,
      underline = a["underline"] as? Boolean ?: false,
      strikethrough = a["strikethrough"] as? Boolean ?: false,
      weight = a["weight"] as? Int ?: 0,
      colorRole = a["colorRole"] as? Int ?: 0,
    )
  }

  private fun table(args: Map<String, Any?>): Map<String, PropValue> {
    val widget = RecipeExpansions.unguarded("StyledText")!!.invoke(args + ("text" to TEXT)) as DocNode.Widget
    return widget.props
  }

  private fun s(p: PropValue?): String? = (p as? PropValue.Lit)?.s

  private fun sp(p: PropValue?): Float? = s(p)?.trim('"')?.removeSuffix("sp")?.toFloat()

  private fun roleColor(name: String): Color = when (name) {
    "primary" -> colors.primary
    "onPrimary" -> colors.onPrimary
    "secondary" -> colors.secondary
    "surface" -> colors.surface
    "onSurface" -> colors.onSurface
    "onSurfaceVariant" -> colors.onSurfaceVariant
    "background" -> colors.background
    "error" -> colors.error
    "outline" -> colors.outline
    else -> error("an unknown colour role $name")
  }

  private val baseline: TextLayoutResult by lazy { draw(emptyMap()) }

  private fun check(args: Map<String, Any?>) {
    val why = "arguments $args"
    val actual = draw(args)
    val style = actual.layoutInput.style
    val base = baseline.layoutInput.style
    val t = table(args)

    assertEquals(sp(t["fontSize"]), style.fontSize.value, why + " fontSize")
    assertEquals(s(t["fontWeight"])!!.toInt(), style.fontWeight!!.weight, why + " fontWeight")
    assertEquals(s(t["fontStyle"])!!.toInt(), style.fontStyle!!.value, why + " fontStyle")
    val decoration = s(t["textDecoration"])?.toInt() ?: 0
    val underline = style.textDecoration?.contains(TextDecoration.Underline) == true
    val strike = style.textDecoration?.contains(TextDecoration.LineThrough) == true
    assertEquals(decoration, (if (underline) 1 else 0) or (if (strike) 2 else 0), why + " textDecoration")
    val lineHeight = sp(t["lineHeight"])
    if (lineHeight != null) assertEquals(lineHeight, style.lineHeight.value, why + " lineHeight") else assertEquals(base.lineHeight, style.lineHeight, why + " lineHeight (the host's default)")
    val spacing = sp(t["letterSpacing"])
    if (spacing != null) assertTrue(abs(spacing - style.letterSpacing.value) < 1e-4f, "$why letterSpacing $spacing vs ${style.letterSpacing.value}") else assertEquals(base.letterSpacing, style.letterSpacing, why + " letterSpacing (the host's default)")
    val color = s(t["color"])
    when {
      color == null -> assertEquals(base.color, style.color, why + " colour (the host's default)")
      color.startsWith("{") -> assertEquals(roleColor(color.substringAfter("colorScheme.").substringBefore("\"")), style.color, why + " colour role")
      else -> assertEquals(Color(color.toLong().toInt()), style.color, why + " colorArgb")
    }
    assertEquals(s(t["textAlign"])!!.toInt(), style.textAlign.value, why + " textAlign")
    // The wire's overflow values (generated catalog): Clip 1, Ellipsis 2, Visible 3.
    val overflow = when (actual.layoutInput.overflow) {
      TextOverflow.Clip -> 1
      TextOverflow.Ellipsis -> 2
      TextOverflow.Visible -> 3
      else -> -1
    }
    assertEquals(s(t["overflow"])!!.toInt(), overflow, why + " overflow")
    val maxLines = (t["maxLines"] as? PropValue.Lit)?.i
    assertEquals(maxLines ?: Int.MAX_VALUE, actual.layoutInput.maxLines, why + " maxLines")
  }

  private val grid: List<Map<String, Any?>> = buildList {
    add(emptyMap())
    fun alone(name: String, vararg values: Any?) = values.forEach { add(mapOf(name to it)) }
    alone("fontSize", 8, 14, 28, 96)
    alone("bold", true, false)
    alone("weight", -1, 0, 50, 99, 100, 400, 600, 900, 901, 1000)
    alone("colorRole", -1, 0, 1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11, 100)
    alone("colorArgb", 0, -1, -16711936, 0x7F112233, 0x00FFFFFF, Int.MIN_VALUE, Int.MAX_VALUE)
    alone("align", -1, 0, 1, 2, 3, 4)
    alone("maxLines", -2, 0, 1, 3)
    alone("overflow", -1, 0, 1, 2, 3)
    alone("lineHeightSp", -5, 0, 1, 18, 40)
    alone("letterSpacingX100", -250, -100, -1, 0, 1, 5, 50, 100, 150, 1234)
    alone("italic", true)
    alone("underline", true)
    alone("strikethrough", true)
    // Pairs that interact in the recipe: weight over bold, a role over an argb, both decorations, a role above 9 over an argb.
    add(mapOf("bold" to true, "weight" to 300))
    add(mapOf("bold" to true, "weight" to 0))
    add(mapOf("bold" to true, "weight" to 1000))
    add(mapOf("colorRole" to 3, "colorArgb" to -16711936))
    add(mapOf("colorRole" to 10, "colorArgb" to -16711936))
    add(mapOf("colorRole" to 0, "colorArgb" to -16711936))
    add(mapOf("underline" to true, "strikethrough" to true))
    add(mapOf("maxLines" to 2, "overflow" to 1))
    // Whole-recipe combinations.
    add(mapOf("fontSize" to 28, "bold" to true, "colorRole" to 5, "align" to 1, "maxLines" to 1, "overflow" to 1, "lineHeightSp" to 34, "letterSpacingX100" to 25, "italic" to true, "underline" to true))
    add(mapOf("fontSize" to 11, "weight" to 700, "colorArgb" to -12345678, "align" to 3, "overflow" to 2, "letterSpacingX100" to -75, "strikethrough" to true, "italic" to true))
    add(mapOf("fontSize" to 20, "bold" to true, "colorRole" to 9, "align" to 2, "maxLines" to 4, "lineHeightSp" to 24, "underline" to true, "strikethrough" to true))
  }

  @Test fun theTableDrawsWhatTheRecipesBodyDrawsForAGridOfArguments() {
    val failures = mutableListOf<String>()
    for (args in grid) {
      try {
        check(args)
      } catch (e: AssertionError) {
        failures += e.message.orEmpty()
      }
    }
    assertEquals(emptyList(), failures, "the table and the recipe's body disagree (${grid.size} argument sets run)")
  }
}
