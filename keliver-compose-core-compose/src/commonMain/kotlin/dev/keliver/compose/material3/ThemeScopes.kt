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
@file:OptIn(KeliverGeneratedApi::class)

package dev.keliver.compose.material3

import androidx.compose.runtime.Composable
import androidx.compose.runtime.currentComposer
import dev.keliver.compose.core.compose.ExtraThemeScope
import dev.keliver.compose.ui.text.TextStyle
import dev.keliver.compose.wire.KeliverGeneratedApi
import dev.keliver.compose.wire.atThisPlace

/**
 * As `androidx.compose.material3.MaterialTheme`: [content] with this theme (docs/COMPOSE_GENERATOR_DESIGN.md §51). The host calls
 * Compose's own around the same content, so a generated widget's defaults, a dialog and a nested theme follow it; `MaterialTheme.colorScheme`
 * and the others read it here. What is left out is the theme around the call, the host's own at the root.
 */
@Composable
public fun MaterialTheme(
  colorScheme: ColorScheme = MaterialTheme.colorScheme,
  shapes: Shapes = MaterialTheme.shapes,
  typography: Typography = MaterialTheme.typography,
  content: @Composable () -> Unit,
) {
  // Only what differs from the theme around it is sent: the host's is that theme already.
  val scheme = colorScheme.takeIf { it != MaterialTheme.colorScheme }
  val type = typography.takeIf { it != MaterialTheme.typography }
  val corners = shapes.takeIf { it != MaterialTheme.shapes }
  // What is sent is read by the host around the scope, what is provided is what the author wrote.
  val here = currentComposer
  ExtraThemeScope(materialTheme = true, colorScheme = scheme?.atThisPlace(here), typography = type?.atThisPlace(here), shapes = corners) {
    GuestThemeScope.Provide(
      isTheme = true,
      colorScheme = scheme,
      typography = type,
      shapes = corners,
      contentColor = null,
      // Compose's MaterialTheme sets the text style too, and the host's call of it does: said here for a read only.
      textStyle = typography.bodyLarge,
      textStyleMerges = true,
      minimumInteractiveComponentSize = null,
      content = content,
    )
  }
}

/** As `androidx.compose.material3.ProvideTextStyle`: [content] with [value] merged over `LocalTextStyle.current`. */
@Composable
public fun ProvideTextStyle(value: TextStyle, content: @Composable () -> Unit) {
  ExtraThemeScope(textStyle = value.atThisPlace(currentComposer), textStyleMerges = true) {
    GuestThemeScope.Provide(
      isTheme = false,
      colorScheme = null,
      typography = null,
      shapes = null,
      contentColor = null,
      textStyle = value,
      textStyleMerges = true,
      minimumInteractiveComponentSize = null,
      content = content,
    )
  }
}
