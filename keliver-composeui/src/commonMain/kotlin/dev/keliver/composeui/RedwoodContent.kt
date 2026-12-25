/*
 * Copyright (C) 2023 Square, Inc.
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
package dev.keliver.composeui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.LocalSaveableStateRegistry
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.unit.LayoutDirection
import dev.keliver.compose.RedwoodComposition
import dev.keliver.ui.Density
import dev.keliver.ui.LayoutDirection as RedwoodLayoutDirection
import dev.keliver.ui.OnBackPressedDispatcher
import dev.keliver.ui.Size
import dev.keliver.ui.UiConfiguration
import dev.keliver.ui.dp as redwoodDp
import dev.keliver.widget.WidgetSystem
import dev.keliver.widget.compose.ComposeWidgetChildren
import kotlinx.coroutines.flow.MutableStateFlow

/** Render a Redwood composition inside of Compose UI. */
@Composable
public fun RedwoodContent(
  widgetSystem: WidgetSystem<@Composable (Modifier) -> Unit>,
  modifier: Modifier = Modifier,
  content: @Composable () -> Unit,
) {
  // If the provider or content change, reset any assumption about the rendered size.
  var measuredSize: Size? by remember(widgetSystem, content) { mutableStateOf(null) }

  val density = LocalDensity.current
  val settings = deviceSettings()
  val viewportSize = measuredSize ?: unmeasuredViewportSize()
  val uiConfiguration = UiConfiguration(
    darkMode = isSystemInDarkTheme(),
    safeAreaInsets = safeAreaInsets(),
    viewportSize = viewportSize,
    density = density.density.toDouble(),
    layoutDirection = when (LocalLayoutDirection.current) {
      LayoutDirection.Ltr -> RedwoodLayoutDirection.Ltr
      LayoutDirection.Rtl -> RedwoodLayoutDirection.Rtl
    },
    fontScale = density.fontScale.toDouble(),
    languageTags = settings.languageTags,
    is24Hour = settings.is24Hour,
    motionDurationScale = settings.motionDurationScale,
  )
  val uiConfigurations = remember { MutableStateFlow(uiConfiguration) }
  LaunchedEffect(uiConfiguration) {
    uiConfigurations.value = uiConfiguration
  }

  val scope = rememberCoroutineScope()
  val onBackPressedDispatcher = platformOnBackPressedDispatcher()
  val saveableStateRegistry = LocalSaveableStateRegistry.current

  // For simplicity, a new provider or content lambda gets an entirely new composition and children.
  val children = remember(widgetSystem, content) { ComposeWidgetChildren() }
  DisposableEffect(widgetSystem, content) {
    val composition = RedwoodComposition(
      scope = scope,
      widgetSystem = widgetSystem,
      container = children,
      onBackPressedDispatcher = onBackPressedDispatcher,
      saveableStateRegistry = saveableStateRegistry,
      uiConfigurations = uiConfigurations,
    )
    composition.setContent(content)

    onDispose {
      composition.cancel()
    }
  }

  Box(
    modifier = modifier.onSizeChanged { size ->
      // A measure with no width or no height (nothing is drawn yet) is not the content's size.
      if (size.width > 0 && size.height > 0) {
        measuredSize = with(Density(density.density.toDouble())) {
          Size(size.width.toDp().value.redwoodDp, size.height.toDp().value.redwoodDp)
        }
      }
    },
  ) {
    children.Render()
  }
}

@Composable
internal expect fun platformOnBackPressedDispatcher(): OnBackPressedDispatcher

/**
 * The viewport until the content has been measured: the window's size, so that a composition never reads a size of 0 first.
 * Null only where the platform does not know a size yet.
 */
@Composable
private fun unmeasuredViewportSize(): Size? {
  val container = LocalWindowInfo.current.containerSize
  if (container.width <= 0 || container.height <= 0) return platformScreenSize()
  val density = LocalDensity.current
  return with(Density(density.density.toDouble())) {
    Size(container.width.toDp().value.redwoodDp, container.height.toDp().value.redwoodDp)
  }
}

/** The screen's size where the window has none yet (iOS, before its first layout); null elsewhere. */
internal expect fun platformScreenSize(): Size?
