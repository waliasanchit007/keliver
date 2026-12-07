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
@file:OptIn(ExperimentalKeliverAppComponentsApi::class)

package legacy.recipes

import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import dev.keliver.compose.annotations.ExperimentalKeliverAppComponentsApi
import dev.keliver.compose.annotations.KeliverAppComponent

/**
 * Legacy `Shimmer` (MS4-31's recipe): a travelling-gradient placeholder bar, ported from `ComposeUiShimmer`.
 * [widthDp] 0 fills the width.
 */
@KeliverAppComponent
@Composable
fun Shimmer(
  modifier: Modifier = Modifier,
  widthDp: Int = 0,
  heightDp: Int = 16,
  cornerRadiusDp: Int = 8,
) {
  val transition = rememberInfiniteTransition(label = "shimmer")
  val x by transition.animateFloat(
    initialValue = -400f,
    targetValue = 800f,
    animationSpec = infiniteRepeatable(tween(1200), RepeatMode.Restart),
    label = "x",
  )
  val brush = Brush.linearGradient(
    colors = listOf(Color(0xFFE7E9EC), Color(0xFFF3F5F7), Color(0xFFE7E9EC)),
    start = Offset(x, 0f),
    end = Offset(x + 400f, 0f),
  )
  val sized = if (widthDp > 0) modifier.width(widthDp.dp) else modifier.fillMaxWidth()
  Box(modifier = sized.height(heightDp.dp).clip(RoundedCornerShape(cornerRadiusDp.dp)).background(brush))
}

/**
 * Legacy `Theme` (MS4-31's recipe): overrides colour roles of the AMBIENT scheme for its content, ported from
 * `ComposeUiMaterialTheme`. `0` leaves a role as the host's own; [dark] switches the base to Material's dark or
 * light scheme only when it differs from the ambient one.
 */
@KeliverAppComponent
@Composable
fun Theme(
  modifier: Modifier = Modifier,
  dark: Boolean = false,
  primaryArgb: Int = 0,
  onPrimaryArgb: Int = 0,
  secondaryArgb: Int = 0,
  onSecondaryArgb: Int = 0,
  surfaceArgb: Int = 0,
  onSurfaceArgb: Int = 0,
  surfaceVariantArgb: Int = 0,
  onSurfaceVariantArgb: Int = 0,
  backgroundArgb: Int = 0,
  onBackgroundArgb: Int = 0,
  errorArgb: Int = 0,
  outlineArgb: Int = 0,
  content: @Composable () -> Unit,
) {
  val ambient = MaterialTheme.colorScheme
  val ambientIsDark = ambient.background.red + ambient.background.green + ambient.background.blue < 1.5f
  val base = when {
    dark == ambientIsDark -> ambient
    dark -> darkColorScheme()
    else -> lightColorScheme()
  }
  fun role(argb: Int, default: Color) = if (argb != 0) Color(argb) else default
  val scheme = base.copy(
    primary = role(primaryArgb, base.primary),
    onPrimary = role(onPrimaryArgb, base.onPrimary),
    secondary = role(secondaryArgb, base.secondary),
    onSecondary = role(onSecondaryArgb, base.onSecondary),
    surface = role(surfaceArgb, base.surface),
    onSurface = role(onSurfaceArgb, base.onSurface),
    surfaceVariant = role(surfaceVariantArgb, base.surfaceVariant),
    onSurfaceVariant = role(onSurfaceVariantArgb, base.onSurfaceVariant),
    background = role(backgroundArgb, base.background),
    onBackground = role(onBackgroundArgb, base.onBackground),
    error = role(errorArgb, base.error),
    outline = role(outlineArgb, base.outline),
  )
  MaterialTheme(colorScheme = scheme) { Box(modifier = modifier) { content() } }
}

/**
 * Legacy `GradientBackground` modifier (MS4-31's recipe): a vertical two-colour gradient, top to bottom, as the legacy
 * host drew it. A wrapper, because the generated `Modifier.background(brush)` does not take a guest-made gradient
 * (`Brush.verticalGradient` returns the recorded-call Brush; the modifier takes the value one). [cornerRadiusDp] is the
 * legacy chain's `CornerRadius`, which shaped the gradient.
 */
@KeliverAppComponent
@Composable
fun GradientBackground(
  startArgb: Int,
  endArgb: Int,
  modifier: Modifier = Modifier,
  cornerRadiusDp: Int = 0,
  content: @Composable () -> Unit,
) {
  val brush = Brush.verticalGradient(listOf(Color(startArgb), Color(endArgb)))
  Box(modifier = modifier.background(brush, RoundedCornerShape(cornerRadiusDp.dp))) { content() }
}

/**
 * Legacy `Blur` modifier (MS4-31's recipe `BlurBox`): `Modifier.blur` is not in the generated API, so the content is
 * wrapped in a Box that applies the real one.
 */
@KeliverAppComponent
@Composable
fun BlurBox(
  radiusDp: Int,
  modifier: Modifier = Modifier,
  content: @Composable () -> Unit,
) {
  Box(modifier = modifier.blur(radiusDp.dp)) { content() }
}

/**
 * Legacy `Reuse` modifier (MS4-31's recipe): a reserved reuse hint that the legacy host ignored. An identity wrapper,
 * so a call site keeps compiling; the migration tool drops the modifier and reports it instead of emitting this.
 */
@KeliverAppComponent
@Composable
fun Reuse(
  modifier: Modifier = Modifier,
  content: @Composable () -> Unit,
) {
  Box(modifier = modifier) { content() }
}

/**
 * Legacy `SelectionTag` modifier (MS4-31's recipe): the editor's geometry reporter, which never appears in a checked-in
 * production screen. An identity wrapper that keeps [handle] visible in the tree; the migration tool drops the
 * modifier and reports it.
 */
@KeliverAppComponent
@Composable
fun SelectionTag(
  handle: Int,
  modifier: Modifier = Modifier,
  content: @Composable () -> Unit,
) {
  Box(modifier = modifier) { content() }
}
