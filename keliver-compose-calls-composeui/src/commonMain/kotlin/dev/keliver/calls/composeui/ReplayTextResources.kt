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

import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.LineHeightStyle
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.floatOrNull
import kotlinx.serialization.json.intOrNull

/**
 * What a text drawn by a recorded call takes from the host: the font families it registered by name and its theme's text styles. The
 * composeui host assigns both, as it assigns [ScopeReplayMismatches.sink]; both are called in the draw phase, so what they read there is
 * observed by the drawing. One host per process, as for the registered families themselves.
 */
public object ReplayTextResources {
  /** The family registered under a name; null for a name nobody registered (the default font is drawn). */
  public var fontFamily: (String) -> FontFamily? = { null }

  /** The theme's text style of a reference as a guest names it (`typography.labelSmall`); null for one this host does not have. */
  public var textStyle: (String) -> TextStyle? = { null }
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

/** A `LineHeightStyle(alignment, trim, mode)`: [default]'s call with the three, written as keliver-compose-values writes them. */
internal fun sentLineHeightStyle(a: JsonObject, default: LineHeightStyle): LineHeightStyle {
  // Compose throws on a ratio outside these.
  val alignment = (a["alignment"] as? JsonPrimitive)?.floatOrNull?.takeIf { it in 0f..1f || it == -1f } ?: return default
  return LineHeightStyle(
    alignment = LineHeightStyle.Alignment(alignment),
    trim = when ((a["trim"] as? JsonPrimitive)?.intOrNull) {
      0 -> LineHeightStyle.Trim.None
      1 -> LineHeightStyle.Trim.FirstLineTop
      16 -> LineHeightStyle.Trim.LastLineBottom
      else -> LineHeightStyle.Trim.Both
    },
    mode = when ((a["mode"] as? JsonPrimitive)?.intOrNull) {
      1 -> LineHeightStyle.Mode.Minimum
      2 -> LineHeightStyle.Mode.Tight
      else -> LineHeightStyle.Mode.Fixed
    },
  )
}

/** `MaterialTheme.typography.labelSmall.copy(…)`: [sent] has the fields the guest set or knows, `theme` the style they are merged over. */
internal fun overThemeStyle(a: JsonObject, sent: TextStyle): TextStyle =
  a.text("theme")?.let { ReplayTextResources.textStyle(it) }?.merge(sent) ?: sent
