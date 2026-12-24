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

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.runComposeUiTest
import dev.keliver.compose.ExperimentalKeliverBackApi
import dev.keliver.compose.current
import dev.keliver.composeui.RedwoodContent
import dev.keliver.ui.UiConfiguration
import java.util.Locale
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * The Compose hosts send the device's languages and animation scale in `UiConfiguration` (docs/COMPOSE_GENERATOR_DESIGN.md §47), as
 * the host's own Compose reads them, and the scale again when the user changes it. The desktop has no 12/24-hour setting: null.
 * Its language is the process's, which does not change under a running composition, so a change of language is not covered here.
 */
@OptIn(ExperimentalTestApi::class, ExperimentalKeliverBackApi::class)
class DeviceSettingsSentTest {
  private class Scale(initial: Float) : MotionDurationScale {
    override var scaleFactor by mutableFloatStateOf(initial)
  }

  private val before = Locale.getDefault()

  @BeforeTest fun aDeviceInHindi() = Locale.setDefault(Locale.forLanguageTag("hi-IN"))

  @AfterTest fun asItWas() = Locale.setDefault(before)

  private fun UiConfiguration.settings() = Triple(languageTags, is24Hour, motionDurationScale)

  @Test fun treehouseContentSendsThemAndTheirChanges() {
    val scale = Scale(0f)
    runComposeUiTest(effectContext = scale) {
      val app = FakeApp("guest", mutableListOf())
      setContent {
        CompositionLocalProvider(LocalDesktopBackDispatcher provides FakePlatformBackDispatcher()) {
          TreehouseContent(treehouseApp = app, widgetSystem = NoWidgets, contentSource = { error("unused") }, backEnabled = true)
        }
      }
      waitForIdle()
      val sent = app.boundViews.keys.single().uiConfiguration
      assertEquals(Triple(listOf("hi-IN"), null, 0.0), sent.value.settings())
      scale.scaleFactor = 1.5f
      waitForIdle()
      assertEquals(Triple(listOf("hi-IN"), null, 1.5), sent.value.settings())
    }
  }

  @Test fun redwoodContentSendsThemAndTheirChanges() {
    val scale = Scale(0f)
    runComposeUiTest(effectContext = scale) {
      var read: UiConfiguration? = null
      setContent {
        RedwoodContent(widgetSystem = NoWidgets) { read = UiConfiguration.current }
      }
      waitForIdle()
      assertEquals(Triple(listOf("hi-IN"), null, 0.0), read?.settings())
      scale.scaleFactor = 1.5f
      waitForIdle()
      assertEquals(Triple(listOf("hi-IN"), null, 1.5), read?.settings())
    }
  }
}
