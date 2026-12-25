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
package dev.keliver.compose.ui.platform

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.ReadOnlyComposable
import dev.keliver.RedwoodCodegenApi
import dev.keliver.android.content.res.Configuration
import dev.keliver.compose.LocalHostViewportSize
import dev.keliver.compose.hostDensity
import dev.keliver.compose.hostFontScale
import dev.keliver.compose.ui.unit.Dp
import dev.keliver.compose.ui.unit.DpSize
import dev.keliver.compose.ui.unit.IntSize
import kotlin.math.roundToInt

/**
 * The guest mirror of `androidx.compose.ui.platform.WindowInfo`: the size of the window the content is in.
 *
 * It is the size of the space the host gives the guest's content (`UiConfiguration.viewportSize`), which is the window's where the
 * content fills the window. A host that shows the content in a part of its window (beside a navigation rail of its own) gives that
 * part, where Compose gives the window: the part is what the guest's screen has to fit. Until the host has measured the content it
 * sends the window's size, so the first composition does not read 0; the reader is composed again with the measured size, and
 * whenever it changes. Zero only with a host that sends no size (a test's).
 */
public interface WindowInfo {
  /** The size in pixels. */
  public val containerSize: IntSize

  /** The size in `dp`. */
  public val containerDpSize: DpSize

  @Deprecated(
    "Keliver: the host does not tell the guest whether its window has the focus. Use a generated bridge (docs/BRIDGE_CODEGEN_DESIGN.md) if a screen needs it.",
    level = DeprecationLevel.ERROR,
  )
  public val isWindowFocused: Nothing get() = throw UnsupportedOperationException()

  @Deprecated(
    "Keliver: the host does not send the keyboard's modifier keys to the guest. Use a text field's keyboardActions for the keys of a form.",
    level = DeprecationLevel.ERROR,
  )
  public val keyboardModifiers: Nothing get() = throw UnsupportedOperationException()
}

/** A value, so `remember(windowInfo) { … }` computes again when the size changes and not when the composition does. */
@Immutable
private data class HostWindowInfo(
  override val containerSize: IntSize,
  override val containerDpSize: DpSize,
) : WindowInfo

/** `LocalWindowInfo.current` (see [WindowInfo]). It cannot be provided: the window is the host's. */
@OptIn(RedwoodCodegenApi::class)
public object LocalWindowInfo {
  public val current: WindowInfo
    @Composable
    @ReadOnlyComposable
    get() {
      val size = LocalHostViewportSize.current ?: return HostWindowInfo(IntSize.Zero, DpSize.Zero)
      val density = hostDensity
      return HostWindowInfo(
        IntSize((size.width.value * density).roundToInt(), (size.height.value * density).roundToInt()),
        DpSize(Dp(size.width.value.toFloat()), Dp(size.height.value.toFloat())),
      )
    }

  @Deprecated("Keliver: a guest cannot provide a window: it is the host's. Pass the size the screen should use as a parameter.", level = DeprecationLevel.ERROR)
  public infix fun provides(value: Any?): Nothing = throw UnsupportedOperationException()
}

/**
 * `LocalConfiguration.current`: Android's `Configuration`, of which a guest has the screen's size, orientation and font scale
 * ([Configuration]). The same on every host: on iOS it is the host's window too.
 */
@OptIn(RedwoodCodegenApi::class)
public object LocalConfiguration {
  public val current: Configuration
    @Composable
    @ReadOnlyComposable
    get() {
      val size = LocalHostViewportSize.current
      // Android's are whole dp, cut and not rounded (`WindowMetrics` over the density).
      return Configuration(
        screenWidthDp = size?.width?.value?.toInt() ?: 0,
        screenHeightDp = size?.height?.value?.toInt() ?: 0,
        fontScale = hostFontScale,
      )
    }

  @Deprecated("Keliver: a guest cannot provide a configuration: it is the host's. Pass the size the screen should use as a parameter.", level = DeprecationLevel.ERROR)
  public infix fun provides(value: Any?): Nothing = throw UnsupportedOperationException()
}
