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
import kotlin.math.abs

/**
 * U83: the table of migration recipes ([RecipeExpansions]) and [CanvasComponent.expand] are temporary (the follow-up replaces
 * them with the app's own component group in the editor) and may change or go in any release.
 */
@RequiresOptIn(level = RequiresOptIn.Level.ERROR, message = "The recipe table is temporary (U83) and may change or go in any release.")
@Retention(AnnotationRetention.BINARY)
public annotation class ExperimentalRecipeExpansions

/**
 * U83: what the canvas draws for the migration tool's recipes (MIGRATION_TOOL.md), which are an app's own components whose
 * bodies are the host's Compose code (a derived `val`, `when` as a value, `Int.sp`) that the ingest does not read. Each
 * recipe is evaluated here, from the instance's arguments, into the generated catalog's nodes the canvas already draws.
 *
 * This is route (a) of U83, in the one place it can be exact: the recipe's body is the migration tool's own, not the
 * app's, so its evaluation is written once and tested against the body. An app's OWN component is drawn by
 * [CanvasComponent.body] (a Compose-shaped body) or by the placeholder; the general route (hosting the app's component
 * group in its editor) is U83's follow-up, and replaces this table.
 *
 * A recipe is drawn from this table only when it IS the recipe: the package is `legacy.recipes`, the parameters' types are
 * exactly the recipe's, and the ingest's [fingerprint of the definition file](STYLED_TEXT_FINGERPRINT) (its text without
 * comments and whitespace, nothing else) is the one this table was written against. An edited recipe, or another component
 * of the same name, is drawn as the fallback box ([EDITED_REASON]), never as the original.
 */
@ExperimentalRecipeExpansions
public object RecipeExpansions {
  /** The package of the migration tool's recipes. */
  public const val RECIPES_PACKAGE: String = "legacy.recipes"

  /** Why the fallback box stands in for a recipe's name that is not the recipe this table knows. */
  public const val EDITED_REASON: String = "edited: the editor cannot draw it yet"

  /**
   * The ingest's `ComponentFingerprint` of `migration-recipes/.../legacy/recipes/StyledText.kt` (and of the reference app's copy
   * of it). A test (`RecipeFingerprintTest`) hashes both files against this constant, so it moves with the recipe or the build fails.
   */
  public const val STYLED_TEXT_FINGERPRINT: String = "45fbe26ce7400e05d5bf5c1b862334b59dc0653edf5c6a57770d9a5439e47f5b"

  private val STYLED_TEXT_PARAMS: Map<String, String> = mapOf(
    "text" to "String",
    "modifier" to "Modifier",
    "fontSize" to "Int",
    "bold" to "Boolean",
    "colorArgb" to "Int",
    "align" to "Int",
    "maxLines" to "Int",
    "overflow" to "Int",
    "lineHeightSp" to "Int",
    "letterSpacingX100" to "Int",
    "italic" to "Boolean",
    "underline" to "Boolean",
    "strikethrough" to "Boolean",
    "weight" to "Int",
    "colorRole" to "Int",
  )

  /** The table's expansion of [name] with NO identity check: for tests that draw it, which test the guard separately ([resolve]). */
  internal fun unguarded(name: String): ((Map<String, Any?>) -> DocNode.Widget?)? = if (name == "StyledText") ::styledText else null

  /** True when [name] is the name of a recipe this table knows (whether or not the component is that recipe). */
  public fun isRecipeName(name: String): Boolean = name == "StyledText"

  /** How the canvas draws a component named [name]: [expand] when it is the known recipe, else [reason]. */
  public class Resolution(public val expand: ((Map<String, Any?>) -> DocNode.Widget?)?, public val reason: String?)

  /**
   * The expansion of the component [name], or, when [name] is a recipe's name but the component is not that recipe (another
   * package, other parameter types, another fingerprint: edited), none and [EDITED_REASON]. For any other name: none and [diagnostic].
   */
  public fun resolve(name: String, packageName: String?, paramTypes: Map<String, String>, fingerprint: String?, diagnostic: String?): Resolution {
    if (!isRecipeName(name)) return Resolution(null, diagnostic)
    val known = packageName == RECIPES_PACKAGE && paramTypes == STYLED_TEXT_PARAMS && fingerprint == STYLED_TEXT_FINGERPRINT
    return if (known) Resolution(::styledText, diagnostic) else Resolution(null, EDITED_REASON)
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
    if (spacing != 0) props["letterSpacing"] = lit("c", "\"${hundredths(spacing)}sp\"")
    // The recipe: `colorRole > 0` names a role (1..9) and a role above 9 is unspecified, `colorArgb` NOT consulted; only role 0 reads it.
    val colorRole = int(args, "colorRole")
    val argb = int(args, "colorArgb")
    when {
      colorRole > 0 -> ROLES.getOrNull(colorRole - 1)?.let { props["color"] = lit("c", "{\"ref\":\"colorScheme.$it\"}") }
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

  /** [n] hundredths as decimal text with at most two fixed decimals (150 -> "1.5", -25 -> "-0.25", 300 -> "3"): no `Float.toString`, which differs between the JVM and wasm. */
  private fun hundredths(n: Int): String {
    val a = abs(n.toLong())
    val frac = (a % 100).toString().padStart(2, '0').trimEnd('0')
    return (if (n < 0) "-" else "") + (a / 100) + (if (frac.isEmpty()) "" else ".$frac")
  }

  private val ROLES = listOf("primary", "onPrimary", "secondary", "surface", "onSurface", "onSurfaceVariant", "background", "error", "outline")
}
