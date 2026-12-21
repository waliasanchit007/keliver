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
package dev.keliver.portal.compose.render

import dev.keliver.portal.document.DocNode
import dev.keliver.portal.document.Handle
import dev.keliver.portal.document.PropValue

/**
 * U83: what the canvas draws for the migration tool's recipes (MIGRATION_TOOL.md), which are an app's own components whose
 * bodies are the host's Compose code (a derived `val`, `when` as a value, `Int.sp`) that the ingest does not read. Each
 * recipe is evaluated here, from the instance's arguments, into the generated catalog's nodes the canvas already draws.
 *
 * This is route (a) of U83, in the one place it can be exact: the recipe's body is the migration tool's own, not the
 * app's, so its evaluation is written once and tested against the body. An app's OWN component is drawn by
 * [CanvasComponent.body] (a Compose-shaped body) or by the placeholder; the general route (hosting the app's component
 * group in its editor) is U83's follow-up, and replaces this table.
 */
public object RecipeExpansions {
  /** The expansion of the recipe called [name] (the canvas's [CanvasComponent.expand]), or null when [name] is no known recipe. */
  public fun forName(name: String): ((Map<String, Any?>) -> DocNode.Widget?)? = when (name) {
    "StyledText" -> ::styledText
    else -> null
  }

  private const val TEXT = "dev.keliver.compose.material3.Text#7"

  private fun lit(tag: String, s: String) = PropValue.Lit(tag, s = s)

  private fun int(args: Map<String, Any?>, name: String, default: Int = 0): Int = (args[name] as? Number)?.toInt() ?: default

  private fun flag(args: Map<String, Any?>, name: String): Boolean = args[name] as? Boolean ?: false

  /**
   * `legacy.recipes.StyledText` (`components/.../legacy/recipes/StyledText.kt`): `0` is "unset" for the colour, line height and
   * weight; `align` 0 start, 1 center, 2 end, 3 justify; `overflow` 0 clip, 1 ellipsis, 2 visible; `colorRole` 1..9 names a
   * Material 3 colour; `letterSpacingX100` is hundredths of an sp. The body's `Text(...)`, with the modifier forwarded to it.
   */
  private fun styledText(args: Map<String, Any?>): DocNode.Widget {
    val props = LinkedHashMap<String, PropValue>()
    props["text"] = lit("s", args["text"]?.toString().orEmpty())
    props["fontSize"] = lit("c", "\"${int(args, "fontSize", 14)}sp\"")
    val weight = int(args, "weight")
    props["fontWeight"] = lit(
      "c",
      (
        if (weight in 100..900) {
          weight
        } else if (flag(args, "bold")) {
          700
        } else {
          400
        }
        ).toString(),
    )
    props["fontStyle"] = lit("c", if (flag(args, "italic")) "1" else "0")
    val underline = flag(args, "underline")
    val strike = flag(args, "strikethrough")
    val decoration = (if (underline) 1 else 0) or (if (strike) 2 else 0)
    if (decoration != 0) props["textDecoration"] = lit("c", decoration.toString())
    val lineHeight = int(args, "lineHeightSp")
    if (lineHeight > 0) props["lineHeight"] = lit("c", "\"${lineHeight}sp\"")
    val spacing = int(args, "letterSpacingX100")
    if (spacing != 0) props["letterSpacing"] = lit("c", "\"${if (spacing % 100 == 0) (spacing / 100).toString() else (spacing / 100f).toString()}sp\"")
    val role = ROLES.getOrNull(int(args, "colorRole") - 1)
    val argb = int(args, "colorArgb")
    when {
      role != null -> props["color"] = lit("c", "{\"ref\":\"colorScheme.$role\"}")
      argb != 0 -> props["color"] = lit("c", (argb.toLong() and 0xFFFFFFFFL).toString())
    }
    props["textAlign"] = lit(
      "c",
      when (int(args, "align")) {
        1 -> "3"
        2 -> "6"
        3 -> "4"
        else -> "5"
      },
    )
    props["overflow"] = lit(
      "c",
      when (int(args, "overflow")) {
        1 -> "2"
        2 -> "3"
        else -> "1"
      },
    )
    val maxLines = int(args, "maxLines")
    if (maxLines > 0) props["maxLines"] = PropValue.Lit("i", i = maxLines)
    props[COMPONENT_FORWARDS_MODIFIER_PROP] = PropValue.Lit("b", b = true)
    return DocNode.Widget(handle = Handle(-1), type = TEXT, props = props)
  }

  private val ROLES = listOf("primary", "onPrimary", "secondary", "surface", "onSurface", "onSurfaceVariant", "background", "error", "outline")
}
