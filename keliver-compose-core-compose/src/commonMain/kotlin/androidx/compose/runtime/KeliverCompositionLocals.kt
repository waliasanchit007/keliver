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
@file:JvmName("KeliverCompositionLocalsKt")
@file:OptIn(KeliverGeneratedApi::class)

package androidx.compose.runtime

import dev.keliver.compose.ExperimentalKeliverHostFeaturesApi
import dev.keliver.compose.KeliverHostFeatures
import dev.keliver.compose.LocalHostFeatures
import dev.keliver.compose.core.compose.ExtraThemeScope
import dev.keliver.compose.material3.GuestThemeScope
import dev.keliver.compose.material3.HostProvidedValue
import dev.keliver.compose.ui.text.TextStyle
import dev.keliver.compose.ui.unit.Density
import dev.keliver.compose.wire.KeliverGeneratedApi
import dev.keliver.compose.wire.atThisPlace
import kotlin.jvm.JvmName
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonPrimitive

/*
 * `CompositionLocalProvider(LocalContentColor provides …) { }` in a guest (docs/COMPOSE_GENERATOR_DESIGN.md §51). `LocalContentColor`,
 * `LocalTextStyle`, `LocalMinimumInteractiveComponentSize` and `LocalDensity` are the HOST's locals: their `provides` makes a
 * [HostProvidedValue], and these overloads have the host provide it too. They are in Compose's own package because a screen's import is
 * Compose's own (`androidx.compose.runtime.CompositionLocalProvider`, the guest's real runtime): it resolves here only when a value is
 * not a `ProvidedValue`, and to Compose's own function otherwise.
 */

/** [value] and [values] (the host's locals and the guest's own, in any order; the last value of a local wins) around [content]. */
@Composable
public fun CompositionLocalProvider(value: HostProvidedValue, vararg values: Any, content: @Composable () -> Unit): Unit =
  ProvideAll(listOf(value, *values), content)

/** As the overload above, for a list that starts with one of the guest's own locals. */
@Composable
public fun CompositionLocalProvider(value: ProvidedValue<*>, vararg values: Any, content: @Composable () -> Unit): Unit =
  ProvideAll(listOf(value, *values), content)

@Composable
private fun ProvideAll(values: List<Any>, content: @Composable () -> Unit) {
  for (v in values) {
    require(v is HostProvidedValue || v is ProvidedValue<*>) { "Keliver: CompositionLocalProvider takes `local provides value` pairs, not $v" }
  }
  val host = values.filterIsInstance<HostProvidedValue>()
  val contentColor = host.lastOrNull { it.contentColor != null }?.contentColor
  val textStyle = host.lastOrNull { it.textStyle != null }?.textStyle
  val size = host.lastOrNull { it.minimumInteractiveComponentSize != null }?.minimumInteractiveComponentSize
  val density = host.lastOrNull { it.density != null }?.density?.takeIf { hostProvidesDensities() }
  val here = currentComposer
  // The density travels with the scope's text style (§61). With no style of the guest's it is an empty one, merged: the one around stays.
  val style = textStyle?.atThisPlace(here)
  val sent = if (density == null) style else (style ?: TextStyle.Default).carrying("density", density.toWire())
  ExtraThemeScope(
    contentColor = contentColor?.atThisPlace(here),
    textStyle = sent,
    textStyleMerges = textStyle == null && density != null,
    minimumInteractiveComponentSize = size,
  ) {
    GuestThemeScope.Provide(
      isTheme = false,
      colorScheme = null,
      typography = null,
      shapes = null,
      contentColor = contentColor,
      textStyle = textStyle,
      textStyleMerges = false,
      minimumInteractiveComponentSize = size,
    ) {
      val own = values.filterIsInstance<ProvidedValue<*>>()
      val provided = if (density == null) own else own + GuestThemeScope.densityScope(density)
      CompositionLocalProvider(*provided.toTypedArray(), content = content)
    }
  }
}

private fun Density.toWire(): JsonElement = JsonArray(listOf(JsonPrimitive(density), JsonPrimitive(fontScale)))

/** A host without the feature lays everything out at its own density: the guest must not read another one then. */
@OptIn(ExperimentalKeliverHostFeaturesApi::class)
@Composable
private fun hostProvidesDensities(): Boolean {
  val declared = KeliverHostFeatures.DENSITY_SCOPE_1 in LocalHostFeatures.current
  if (!declared) {
    remember {
      println(
        "keliver: `LocalDensity provides …` needs the host feature ${KeliverHostFeatures.DENSITY_SCOPE_1}, which this host has not declared; " +
          "it is not sent, so this part keeps the host's density and font scale.",
      )
    }
  }
  return declared
}
