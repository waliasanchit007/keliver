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
package dev.keliver.compose.material3

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.ProvidableCompositionLocal
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.staticCompositionLocalOf
import dev.keliver.compose.ui.graphics.Color
import dev.keliver.compose.ui.graphics.ColorRefs
import dev.keliver.compose.ui.text.TextStyle
import dev.keliver.compose.ui.unit.Dp
import dev.keliver.compose.ui.unit.dp
import dev.keliver.compose.wire.KeliverGeneratedApi

/**
 * What `LocalContentColor provides …` and its siblings make: a value the HOST must provide too, so it goes to
 * `CompositionLocalProvider` (keliver-compose-core-compose's overload, which emits the host's scope widget), next to the guest's own
 * locals. An app never names this type.
 */
@Immutable
public class HostProvidedValue internal constructor(
  @property:KeliverGeneratedApi public val contentColor: Color? = null,
  @property:KeliverGeneratedApi public val textStyle: TextStyle? = null,
  @property:KeliverGeneratedApi public val minimumInteractiveComponentSize: Dp? = null,
)

private val HostContentColor = Color.reference(ColorRefs.CONTENT_COLOR)
private val HostTextStyle = TextStyle.reference("LocalTextStyle")

// What a scope provides in the guest. As in Compose: the theme's three are static (a change composes the whole scope again), the two
// that change often are not.
internal val LocalScopeColorScheme: ProvidableCompositionLocal<ColorScheme> = staticCompositionLocalOf { ColorScheme.Host }
internal val LocalScopeTypography: ProvidableCompositionLocal<Typography> = staticCompositionLocalOf { Typography.Host }
internal val LocalScopeShapes: ProvidableCompositionLocal<Shapes> = staticCompositionLocalOf { Shapes.Host }
internal val LocalScopeContentColor: ProvidableCompositionLocal<Color> = compositionLocalOf { HostContentColor }
internal val LocalScopeTextStyle: ProvidableCompositionLocal<TextStyle> = compositionLocalOf { HostTextStyle }
internal val LocalScopeMinimumSize: ProvidableCompositionLocal<Dp> = staticCompositionLocalOf { 48.dp }

/**
 * The guest half of a theme scope (docs/COMPOSE_GENERATOR_DESIGN.md §51): what `MaterialTheme.colorScheme`, `LocalContentColor.current`
 * and the others answer below it, with no message to the host. The widget that makes the host provide the same values is emitted by
 * the functions of keliver-compose-core-compose that call [Provide]; a screen that uses none of them reads the defaults here, which
 * are the host's own.
 */
@KeliverGeneratedApi
public object GuestThemeScope {
  /** Null is "not provided". [textStyleMerges]: [textStyle] is merged over the one around it (`ProvideTextStyle`), else replaces it. */
  @Composable
  public fun Provide(
    colorScheme: ColorScheme?,
    typography: Typography?,
    shapes: Shapes?,
    contentColor: Color?,
    textStyle: TextStyle?,
    textStyleMerges: Boolean,
    minimumInteractiveComponentSize: Dp?,
    content: @Composable () -> Unit,
  ) {
    val outerTextStyle = LocalScopeTextStyle.current
    val values = listOfNotNull(
      colorScheme?.let { LocalScopeColorScheme provides it },
      typography?.let { LocalScopeTypography provides it },
      shapes?.let { LocalScopeShapes provides it },
      contentColor?.let { LocalScopeContentColor provides Color.contentColorReading(it) },
      textStyle?.let { LocalScopeTextStyle provides TextStyle.localReading(it, outerTextStyle, textStyleMerges) },
      minimumInteractiveComponentSize?.let { LocalScopeMinimumSize provides it },
    )
    CompositionLocalProvider(*values.toTypedArray(), content = content)
  }
}
