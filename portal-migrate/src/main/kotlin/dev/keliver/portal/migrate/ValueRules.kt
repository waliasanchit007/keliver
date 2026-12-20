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
package dev.keliver.portal.migrate

/**
 * The named value rules a table entry's `convert.args[].rule` may use. Each takes the legacy argument's source text
 * and returns the generated argument's text, or null when it cannot convert that expression (the tool then reports
 * the call instead of guessing). Anything that is not a literal or a plain expression stays untouched inside the
 * result, so nested conversions (a lambda holding more legacy calls) are applied by the caller around it.
 */
object ValueRules {
  val NAMES: Set<String> = setOf("verbatim", "dpInt", "color", "roundedShape", "percentFloat", "toFloat")

  /** An Int dp value (`8`) -> `8.dp`; an expression -> `(expr).dp`. */
  fun dpInt(text: String): String = if (text.isIntLiteral()) "$text.dp" else "(${text.trim()}).dp"

  /** A legacy `Dp(12.0)` / `Dp(x)` value -> `12.dp` / `x.dp`; a `Dp`-typed expression -> `expr.value.dp`. */
  fun legacyDp(text: String): String {
    val t = text.trim()
    // The legacy `8.dp` extension reads the same as the generated one.
    if (t.matches(Regex("""-?[0-9]+(\.[0-9]+)?\.dp"""))) return t
    val m = Regex("""^Dp\((.*)\)$""", RegexOption.DOT_MATCHES_ALL).matchEntire(t)
    if (m != null) {
      val inner = m.groupValues[1].trim()
      val number = inner.toDoubleOrNull()
      return when {
        number != null && number == Math.floor(number) && !inner.contains('e', ignoreCase = true) -> "${number.toLong()}.dp"
        number != null -> "$inner.dp"
        else -> "($inner).dp"
      }
    }
    return "$t.value.dp"
  }

  fun apply(rule: String, text: String): String? = when (rule) {
    "verbatim" -> text
    "dpInt" -> dpInt(text)
    // A literal ARGB Int becomes the hex form the editor reads (`-1` -> `0xFFFFFFFF`); `Color(-1)` is RawCode on ingest.
    "color" -> text.trim().toIntOrNull()?.let(::colorHex) ?: "Color($text)"
    "roundedShape" -> "RoundedCornerShape(${dpInt(text)})"
    // A literal becomes a literal (`50` -> `0.5f`, `5` -> `5f`): the editor reads a literal, never an expression.
    "percentFloat" -> text.trim().toIntOrNull()?.let { "${it / 100.0}f" } ?: "${text.wrapIfNeeded()} / 100f"
    "toFloat" -> text.trim().toIntOrNull()?.let { "${it}f" } ?: "${text.wrapIfNeeded()}.toFloat()"
    else -> null
  }

  /** A literal ARGB Int in the source (`-1`, `0xFF112233`), or null for a variable or an expression (never evaluated). */
  fun literalArgb(text: String): Int? {
    // A UInt literal (`0xFF000000u`, the legacy refreshable lists' colour) reads the same.
    val t = text.trim().replace("_", "").removeSuffix("u").removeSuffix("U")
    t.toIntOrNull()?.let { return it }
    if (t.startsWith("0x") || t.startsWith("0X")) return t.substring(2).toLongOrNull(16)?.takeIf { it <= 0xFFFFFFFFL }?.toInt()
    return null
  }

  /** `Color(0xAARRGGBB)`: the hex form the editor reads (`Color(-1)` is RawCode on ingest). */
  fun colorHex(argb: Int): String = "Color(0x${argb.toUInt().toString(16).uppercase().padStart(8, '0')})"

  private fun String.isIntLiteral(): Boolean = trim().matches(Regex("-?[0-9]+"))

  private fun String.wrapIfNeeded(): String = if (trim().matches(Regex("-?[A-Za-z0-9_.]+"))) trim() else "(${trim()})"
}
