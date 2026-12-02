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
package dev.keliver.compose.core.composeui

import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.painter.ColorPainter
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.text.font.FontFamily

/**
 * What the host app registers by name for a guest to use (MS4-13): font families
 * (`FontFamily.named("Brand")`) and painters (`hostPainter("logo")`). A guest has no resources of its
 * own (docs/COMPOSE_GENERATOR_DESIGN.md §11), so it names the host's. Register at start-up, before the
 * first screen. A name the host does not know falls back (the default font family, an empty painter)
 * and is reported once to the mismatch channel; it never crashes the host.
 */
public object HostResources {
  private val fonts = mutableMapOf<String, FontFamily>()
  private val painters = mutableMapOf<String, @Composable () -> Painter>()

  /** Registers [family] for `FontFamily.named(name)`. */
  public fun registerFontFamily(name: String, family: FontFamily) {
    fonts[name] = family
  }

  /** Registers [painter], called in composition, for `hostPainter(name)`. */
  public fun registerPainter(name: String, painter: @Composable () -> Painter) {
    painters[name] = painter
  }

  /** Forgets every registration (tests; a host that reloads its resources). */
  public fun clear() {
    fonts.clear()
    painters.clear()
  }

  internal fun fontFamily(name: String): FontFamily =
    fonts[name] ?: FontFamily.Default.also { reportMismatchOnce("font family $name: not registered by this host; the default family instead") }

  @Composable
  internal fun painter(name: String): Painter =
    painters[name]?.invoke() ?: ColorPainter(Color.Unspecified).also { reportMismatchOnce("painter $name: not registered by this host; nothing is drawn") }
}
