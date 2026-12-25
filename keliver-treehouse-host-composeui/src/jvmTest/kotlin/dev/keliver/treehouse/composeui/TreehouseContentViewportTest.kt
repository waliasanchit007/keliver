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
package dev.keliver.treehouse.composeui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.unit.dp
import assertk.assertThat
import assertk.assertions.containsExactly
import assertk.assertions.isEqualTo
import dev.keliver.ui.Size
import dev.keliver.ui.dp as redwoodDp
import kotlin.test.Test

/**
 * A guest can start before the content is measured (its code is cached), and Compose never gives a screen a size of 0: the viewport
 * a guest is bound with is the window's until the content is measured, then the content's.
 */
@OptIn(ExperimentalTestApi::class)
class TreehouseContentViewportTest {
  @Test
  fun aGuestThatStartsBeforeTheFirstMeasureReadsTheWindowsSize() = runComposeUiTest {
    val app = FakeApp("guest", mutableListOf())
    var window: Size? = null
    setContent {
      val pixels = LocalWindowInfo.current.containerSize
      val density = LocalDensity.current.density
      window = Size((pixels.width / density).toDouble().redwoodDp, (pixels.height / density).toDouble().redwoodDp)
      Box(Modifier.requiredSize(100.dp, 200.dp)) {
        TreehouseContent(
          treehouseApp = app,
          widgetSystem = NoWidgets,
          contentSource = { error("the fake content never asks for a UI") },
          modifier = Modifier.fillMaxSize(),
        )
      }
    }
    waitForIdle()

    assertThat(app.viewportsAtBind).containsExactly(window)
    assertThat(app.boundViews.keys.single().uiConfiguration.value.viewportSize)
      .isEqualTo(Size(100.0.redwoodDp, 200.0.redwoodDp))
  }
}
