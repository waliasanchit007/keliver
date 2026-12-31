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
package dev.keliver.calls.composeui

import androidx.compose.ui.graphics.isSpecified
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.LineHeightStyle
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.floatOrNull
import kotlinx.serialization.json.intOrNull

/** The host's text styles where a drawing is. Called in the draw phase, so what an implementation reads is observed by the drawing. */
public interface ReplayTextStyles {
  /**
   * The style of a [reference] as a guest names it (`typography.labelSmall`, `LocalTextStyle`), [up] places further out than the drawing's
   * widget; null for one this host does not have.
   */
  public fun textStyle(reference: String, up: Int): TextStyle?
}

/**
 * What a text drawn by a recorded call takes from the host: the font families it registered by name, one set per process, which the
 * composeui host assigns as it assigns [ScopeReplayMismatches.sink]; and its text styles where the drawing is, given around each replay
 * ([provide]). Draw runs on one thread.
 */
public object ReplayTextResources {
  /** The family registered under a name; null for a name nobody registered (the default font is drawn). */
  public var fontFamily: (String) -> FontFamily? = { null }

  @PublishedApi internal var styles: ReplayTextStyles? = null

  /** Runs [block], a replay, with [textStyles] as the host's styles, then restores the outer ones (a drawing's content may draw too). */
  public inline fun <R> provide(textStyles: ReplayTextStyles?, block: () -> R): R {
    val outer = styles
    styles = textStyles
    try {
      return block()
    } finally {
      styles = outer
    }
  }
}

/*
 * Three things of a text style have no recorded call that Keliver 0.5.0 knows. A guest writes them beside the arguments of a call it does
 * know, where 0.5.0 does not look, so that host draws the text without them and no bundle needs a newer host. The names below are
 * wire: they never change (docs/COMPATIBILITY_RULES.md). A value of another shape than expected is read as not sent.
 */

private fun JsonObject.text(name: String): String? = (get(name) as? JsonPrimitive)?.takeIf { it.isString }?.content

/** `FontFamily.named("Brand")`: [default]'s call with `name`. */
internal fun namedFontFamily(a: JsonObject, default: FontFamily): FontFamily =
  a.text("name")?.let { ReplayTextResources.fontFamily(it) } ?: default

/**
 * A `LineHeightStyle(alignment, trim, mode)`: [default]'s call with the three, written as keliver-compose-values writes them. A number
 * this host does not know (a newer guest's) is [default]'s own part, reported once.
 */
internal fun sentLineHeightStyle(a: JsonObject, default: LineHeightStyle): LineHeightStyle {
  if (a.isEmpty()) return default
  fun <T> unknown(part: String, instead: T): T {
    ScopeReplayMismatches.report("a LineHeightStyle's $part in a drawn text is not known to this host (a newer guest's); Compose's default is used")
    return instead
  }
  // Compose throws on a ratio outside these.
  val alignment = (a["alignment"] as? JsonPrimitive)?.floatOrNull?.takeIf { it in 0f..1f || it == -1f } ?: return unknown("alignment", default)
  return LineHeightStyle(
    alignment = LineHeightStyle.Alignment(alignment),
    trim = when ((a["trim"] as? JsonPrimitive)?.intOrNull) {
      0 -> LineHeightStyle.Trim.None
      1 -> LineHeightStyle.Trim.FirstLineTop
      16 -> LineHeightStyle.Trim.LastLineBottom
      17 -> LineHeightStyle.Trim.Both
      else -> unknown("trim", default.trim)
    },
    mode = when ((a["mode"] as? JsonPrimitive)?.intOrNull) {
      0 -> LineHeightStyle.Mode.Fixed
      1 -> LineHeightStyle.Mode.Minimum
      2 -> LineHeightStyle.Mode.Tight
      else -> unknown("mode", default.mode)
    },
  )
}

/**
 * `MaterialTheme.typography.labelSmall.copy(…)` or `LocalTextStyle.current`: `theme` names the host's style, `up` says how many places
 * further out than the widget it was read, and `known` names the arguments the screen did not set. Those are the guest's copy of a style of
 * this host, perhaps of another theme's: they are for a host without that style (and for 0.5.0). Here the style's own win, and what the
 * screen set is merged over it. [style] makes the style of the arguments it is given.
 */
internal fun overHostStyle(a: JsonObject, style: (JsonObject) -> TextStyle): TextStyle {
  val reference = a.text("theme") ?: return style(a)
  val up = (a["up"] as? JsonPrimitive)?.intOrNull ?: 0
  val host = ReplayTextResources.styles?.textStyle(reference, up) ?: return style(a)
  val known = (a["known"] as? JsonArray).orEmpty().mapNotNull { (it as? JsonPrimitive)?.takeIf { name -> name.isString }?.content }
  val args = a - known.toSet()
  // The call with a brush always has the argument.
  val set = style(JsonObject(if ("brush" in a && "brush" !in args) args + ("brush" to JsonNull) else args))
  val merged = host.merge(set)
  // `merge` keeps a brush under a colour; a screen sets the colour with `copy(color = …)`, which replaces the brush.
  return if (set.color.isSpecified) merged.copy(color = set.color) else merged
}
