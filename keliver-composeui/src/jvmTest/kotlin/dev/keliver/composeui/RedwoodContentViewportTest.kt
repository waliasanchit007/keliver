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
package dev.keliver.composeui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.unit.dp
import assertk.assertThat
import assertk.assertions.isEqualTo
import dev.keliver.Modifier as RedwoodModifier
import dev.keliver.compose.current
import dev.keliver.ui.Size
import dev.keliver.ui.UiConfiguration
import dev.keliver.ui.dp as redwoodDp
import dev.keliver.widget.WidgetSystem
import kotlin.test.Test

/** The first composition of [RedwoodContent] runs before it is measured: it reads the window's size, not none. */
@OptIn(ExperimentalTestApi::class)
class RedwoodContentViewportTest {
  private object NoWidgets : WidgetSystem<@Composable (Modifier) -> Unit> {
    override fun apply(value: @Composable (Modifier) -> Unit, element: RedwoodModifier.UnscopedElement) = Unit
  }

  @Test
  fun theFirstCompositionReadsTheWindowsSize() = runComposeUiTest {
    val read = mutableListOf<Size?>()
    var window: Size? = null
    setContent {
      val pixels = LocalWindowInfo.current.containerSize
      val density = LocalDensity.current.density
      window = Size((pixels.width / density).toDouble().redwoodDp, (pixels.height / density).toDouble().redwoodDp)
      Box(Modifier.requiredSize(100.dp, 200.dp)) {
        RedwoodContent(NoWidgets, Modifier.fillMaxSize()) {
          val size = UiConfiguration.current.viewportSize
          SideEffect { read += size }
        }
      }
    }
    waitForIdle()

    assertThat(read.first()).isEqualTo(window)
    assertThat(read.last()).isEqualTo(Size(100.0.redwoodDp, 200.0.redwoodDp))
  }
}
