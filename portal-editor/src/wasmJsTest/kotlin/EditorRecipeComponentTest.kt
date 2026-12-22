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
@file:OptIn(ExperimentalRecipeExpansions::class)

import dev.keliver.portal.compose.render.ExperimentalRecipeExpansions
import dev.keliver.portal.compose.render.RecipeExpansions
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

/**
 * U83: the relay's `/components` entry carries a component's package and fingerprint, and the editor expands `StyledText` only
 * when they are the recipe's (an edited recipe, or another component of the same name, is a box that says "edited").
 */
class EditorRecipeComponentTest {
  private val params = listOf(
    "text" to "String", "modifier" to "Modifier", "fontSize" to "Int", "bold" to "Boolean", "colorArgb" to "Int", "align" to "Int",
    "maxLines" to "Int", "overflow" to "Int", "lineHeightSp" to "Int", "letterSpacingX100" to "Int", "italic" to "Boolean",
    "underline" to "Boolean", "strikethrough" to "Boolean", "weight" to "Int", "colorRole" to "Int",
  )

  private fun entry(pkg: String?, fingerprint: String?, types: List<Pair<String, String>> = params): String {
    val paramTypes = types.joinToString(",") { (k, v) -> "\"$k\":\"$v\"" }
    return "[{\"name\":\"StyledText\",\"props\":[],\"events\":[],\"slots\":[],\"defaults\":{\"fontSize\":14}," +
      "\"paramTypes\":{$paramTypes},\"transparent\":false,\"dependencies\":[]," +
      "\"diagnostic\":\"body contains code outside the portal grammar (opaque)\"," +
      (pkg?.let { "\"package\":\"$it\"," } ?: "") +
      (fingerprint?.let { "\"fingerprint\":\"$it\"," } ?: "") +
      "\"body\":null}]"
  }

  private fun drawn(json: String) = canvasComponentOf("StyledText", parseComponents(json), emptyMap())

  @Test fun theKnownRecipeIsExpanded() {
    val c = drawn(entry("legacy.recipes", RecipeExpansions.STYLED_TEXT_FINGERPRINT))
    assertNotNull(c)
    assertNotNull(c.expand, "package, parameter types and fingerprint are the recipe's")
  }

  @Test fun anEditedRecipeOrAnotherComponentOfTheSameNameIsABoxThatSaysEdited() {
    val cases = mapOf(
      "edited (another fingerprint)" to entry("legacy.recipes", "0".repeat(64)),
      "an older relay (no fingerprint, no package)" to entry(null, null),
      "another package" to entry("my.app", RecipeExpansions.STYLED_TEXT_FINGERPRINT),
      "other parameter types" to entry("legacy.recipes", RecipeExpansions.STYLED_TEXT_FINGERPRINT, params.map { (k, v) -> if (k == "fontSize") k to "Long" else k to v }),
    )
    for ((why, json) in cases) {
      val c = drawn(json)
      assertNotNull(c, why)
      assertNull(c.expand, why)
      assertEquals("edited: the editor cannot draw it yet", c.reason, why)
    }
  }
}
