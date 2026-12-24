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

import dev.keliver.compose.core.compose.ExtraThemeScope
import dev.keliver.compose.material3.GuestThemeScope
import dev.keliver.compose.material3.HostProvidedValue
import dev.keliver.compose.wire.KeliverGeneratedApi
import dev.keliver.compose.wire.atThisPlace
import kotlin.jvm.JvmName

/*
 * `CompositionLocalProvider(LocalContentColor provides …) { }` in a guest (docs/COMPOSE_GENERATOR_DESIGN.md §51). `LocalContentColor`,
 * `LocalTextStyle` and `LocalMinimumInteractiveComponentSize` are the HOST's locals: their `provides` makes a [HostProvidedValue], and
 * these overloads have the host provide it too. They are in Compose's own package because a screen's import is Compose's own
 * (`androidx.compose.runtime.CompositionLocalProvider`, the guest's real runtime): it resolves here only when a value is not a
 * `ProvidedValue`, and to Compose's own function otherwise.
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
  val here = currentComposer
  ExtraThemeScope(contentColor = contentColor?.atThisPlace(here), textStyle = textStyle?.atThisPlace(here), minimumInteractiveComponentSize = size) {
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
      CompositionLocalProvider(*values.filterIsInstance<ProvidedValue<*>>().toTypedArray(), content = content)
    }
  }
}
