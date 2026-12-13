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
package dev.keliver.compose.ui.text

import dev.keliver.compose.ui.graphics.BrushCodec
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.intOrNull

/**
 * MS4-49b (docs/COMPOSE_GENERATOR_DESIGN.md §38): what a host checks of a style on the wire beyond its top-level keys.
 *
 * The shape of a value is frozen at 0.5.0: a later field of an existing value is a new TOP-LEVEL key, never a nested key, an
 * extra array element or a new meaning of an existing one. So a 0.5.0 host that finds any of those (an object value with a
 * key it does not know, an array value longer than it reads, an enumeration code outside the ones it maps, a platform style
 * that is not empty) is reading a newer guest's wire, and reports it ([spanProblems], [paragraphProblems]) instead of
 * silently defaulting. And a value Compose itself rejects (or throws on at draw time) is named by [invalid], so the host
 * can skip the one span instead of failing in composition.
 *
 * Every problem is a short fixed sentence: it names the field and, at most, a key or code cut to a few characters, never a
 * text of the guest's.
 */
public object StyleWireCheck {
  private val FONT_SYNTHESIS = 0..3
  private val TILE_MODE = 0..3
  private val CAP_JOIN = 0..2
  private val TEXT_DIRECTION = 1..5
  private val HYPHENS = 1..2
  private val TEXT_MOTION = 1..2
  private val LINE_BREAK = 1..3
  private val TRIM = setOf(0, 1, 16, 17)
  private val MODE = 0..2

  /** Problems of a span style's wire (its top-level keys are the caller's). */
  public fun spanProblems(json: JsonElement): List<String> = spanProblems(json, platform = true)

  /** Problems of a paragraph style's wire. */
  public fun paragraphProblems(json: JsonElement): List<String> = paragraphProblems(json, platform = true)

  /** Problems of a text style's `set` object: both parts' problems, and its own `platformStyle` (`spanStyle` and `paragraphStyle`, each empty). */
  public fun textStyleProblems(json: JsonElement): List<String> {
    val out = (spanProblems(json, platform = false) + paragraphProblems(json, platform = false)).toMutableList()
    val platform = (json as? JsonObject)?.get("platformStyle") ?: return out
    keys(out, "platformStyle", platform, setOf("spanStyle", "paragraphStyle"))
    (platform as? JsonObject)?.values?.forEach { empty(out, it) }
    return out
  }

  private fun spanProblems(json: JsonElement, platform: Boolean): List<String> {
    val o = json as? JsonObject ?: return emptyList()
    val out = mutableListOf<String>()
    o["fontSynthesis"]?.let { code(out, "fontSynthesis", it, FONT_SYNTHESIS) }
    o["shadow"]?.let { keys(out, "shadow", it, setOf("color", "x", "y", "blur")) }
    o["textGeometricTransform"]?.let { keys(out, "textGeometricTransform", it, setOf("scaleX", "skewX")) }
    if (platform) o["platformStyle"]?.let { empty(out, it) }
    o["brush"]?.let { brush(out, it) }
    o["drawStyle"]?.let { drawStyle(out, it) }
    return out
  }

  private fun paragraphProblems(json: JsonElement, platform: Boolean): List<String> {
    val o = json as? JsonObject ?: return emptyList()
    val out = mutableListOf<String>()
    o["textDirection"]?.let { code(out, "textDirection", it, TEXT_DIRECTION) }
    o["hyphens"]?.let { code(out, "hyphens", it, HYPHENS) }
    o["textMotion"]?.let { code(out, "textMotion", it, TEXT_MOTION) }
    o["lineBreak"]?.let { code(out, "lineBreak", it, LINE_BREAK) }
    o["textIndent"]?.let { keys(out, "textIndent", it, setOf("firstLine", "restLine")) }
    o["lineHeightStyle"]?.let {
      keys(out, "lineHeightStyle", it, setOf("alignment", "trim", "mode"))
      (it as? JsonObject)?.get("trim")?.let { t -> code(out, "lineHeightStyle.trim", t) { c -> c in TRIM } }
      (it as? JsonObject)?.get("mode")?.let { m -> code(out, "lineHeightStyle.mode", m, MODE) }
    }
    if (platform) o["platformStyle"]?.let { empty(out, it) }
    return out
  }

  private fun keys(out: MutableList<String>, what: String, json: JsonElement, known: Set<String>) {
    val keys = (json as? JsonObject)?.keys ?: return
    for (key in keys) if (key !in known) out += "$what has a field '${key.take(24)}' this host does not know"
  }

  private fun empty(out: MutableList<String>, json: JsonElement) {
    if (json is JsonObject && json.isNotEmpty()) out += "platformStyle is not empty, and this host honours none of its fields"
  }

  private fun code(out: MutableList<String>, what: String, json: JsonElement, known: IntRange) = code(out, what, json) { it in known }

  private fun code(out: MutableList<String>, what: String, json: JsonElement, known: (Int) -> Boolean) {
    val p = json as? JsonPrimitive ?: return
    val c = p.intOrNull
    if (c == null || !known(c)) out += "$what has the code '${p.content.take(12)}', which this host does not know"
  }

  /** `["s",c]`, `["l",colors,stops,[x,y],[x,y],tile]`, `["r",colors,stops,[x,y]|null,radius|null,tile]`, `["w",colors,stops,[x,y]|null]`. */
  private fun brush(out: MutableList<String>, json: JsonElement) {
    val a = json as? JsonArray ?: return
    val kind = (a.getOrNull(0) as? JsonPrimitive)?.content ?: return
    val length = when (kind) {
      "s" -> 2
      "l", "r" -> 6
      "w" -> 4
      else -> return // a kind this host does not know fails the decode: the span is skipped and reported
    }
    if (a.size > length) out += "brush has ${a.size - length} more element(s) than this host reads"
    if (kind == "l" || kind == "r") a.getOrNull(5)?.let { code(out, "brush.tileMode", it, TILE_MODE) }
    val points = when (kind) {
      "l" -> listOf(a.getOrNull(3), a.getOrNull(4))
      "r", "w" -> listOf(a.getOrNull(3))
      else -> emptyList()
    }
    for (point in points) if (point is JsonArray && point.size > 2) out += "a brush point has ${point.size - 2} more element(s) than this host reads"
  }

  /** `["f"]`, `["s",width,miter,cap,join]`. */
  private fun drawStyle(out: MutableList<String>, json: JsonElement) {
    val a = json as? JsonArray ?: return
    val kind = (a.getOrNull(0) as? JsonPrimitive)?.content ?: return
    val length = when (kind) {
      "f" -> 1
      "s" -> 5
      else -> return
    }
    if (a.size > length) out += "drawStyle has ${a.size - length} more element(s) than this host reads"
    if (kind == "s") {
      a.getOrNull(3)?.let { code(out, "drawStyle.cap", it, CAP_JOIN) }
      a.getOrNull(4)?.let { code(out, "drawStyle.join", it, CAP_JOIN) }
    }
  }

  /**
   * Why Compose (or the platform's shader and paint under it) would reject [style], or null. A guest that builds the value
   * fails in its own constructor where one exists (`LineHeightStyle.Alignment`, `FontWeight`); this is for a wire that did not
   * come from this guest's constructors. The gradient rules are Compose's own (`validateColorStops`: colours and stops equal in
   * number, at least two colours without stops) and Android's `Gradient` (at least two colours, a radial radius above zero,
   * which a Skia shader tolerates); a negative shadow blur or stroke width has no meaning on either platform.
   */
  public fun invalid(style: SpanStyle): String? {
    style.brush?.let { brush ->
      val p = BrushCodec.parts(brush)
      if (p.colors.size < 2) return "a gradient with fewer than two colours"
      val stops = p.stops
      if (stops != null && stops.size != p.colors.size) return "a gradient whose colours and stops differ in number"
      val radius = p.radius
      if (p.kind == "r" && radius != null && !(radius > 0f)) return "a radial gradient whose radius is not above zero"
    }
    style.shadow?.let { if (!(it.blurRadius >= 0f)) return "a shadow whose blur radius is negative or not a number" }
    (style.drawStyle as? dev.keliver.compose.ui.graphics.drawscope.Stroke)?.let {
      if (!(it.width >= 0f) || !(it.miter >= 0f)) return "a stroke whose width or miter is negative or not a number"
    }
    return null
  }

  /** Why Compose would reject [style] (`ParagraphStyle`'s own check: a line height may not be negative), or null. */
  public fun invalid(style: ParagraphStyle): String? {
    val h = style.lineHeight
    if (h != dev.keliver.compose.ui.unit.TextUnit.Unspecified && !(h.value >= 0f)) return "a negative line height"
    return null
  }
}
