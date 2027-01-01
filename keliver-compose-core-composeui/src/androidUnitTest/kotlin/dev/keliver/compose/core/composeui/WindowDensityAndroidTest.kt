/*
 * Copyright (C) 2027 Keliver contributors.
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

import androidx.activity.ComponentActivity
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.unit.Density
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.Popup
import dev.keliver.Modifier as KeliverModifier
import dev.keliver.widget.Widget
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * The density a guest provided (docs/COMPOSE_GENERATOR_DESIGN.md §61) inside what Compose opens in a window of its own. Only Android's windows
 * start again from the display's density, so the desktop's pixel tests (`TextSizeTest`) cannot see this.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [26])
class WindowDensityAndroidTest {
  @get:Rule
  val rule = createAndroidComposeRule<ComponentActivity>()

  private var plain: Density? = null
  private var read: Density? = null

  /** What [window] gives [read] with [GUEST] around it, as a guest's scope provides it. */
  private fun check(window: @Composable () -> Unit) {
    rule.setContent {
      CompositionLocalProvider(LocalDensity provides GUEST, LocalGuestDensity provides GUEST, content = window)
    }
    rule.waitForIdle()
    assertEquals("Compose's own window starts again from the display's density", 1f, plain?.fontScale)
    assertEquals(GUEST.density to GUEST.fontScale, read?.density to read?.fontScale)
  }

  @Test fun aTooltipHasTheGuestsDensity() = check {
    Popup {
      plain = LocalDensity.current
      InItsOwnWindow { read = LocalDensity.current }
    }
  }

  @Test fun aDialogHasTheGuestsDensity() = check {
    val slot = remember { ScopedChildren().apply { insert(0, Probe { read = LocalDensity.current }) } }
    GeneratedWindow(onBack = null) {
      Dialog(onDismissRequest = {}) {
        plain = LocalDensity.current
        slot.Render(null, window = true)
      }
    }
  }

  private class Probe(private val draw: @Composable () -> Unit) : Widget<@Composable (Modifier) -> Unit> {
    override val value: @Composable (Modifier) -> Unit = { draw() }
    override var modifier: KeliverModifier = KeliverModifier
  }

  private companion object {
    val GUEST = Density(1.5f, 1.2f)
  }
}
