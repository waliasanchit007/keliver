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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.platform.LocalLocaleList
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.text.intl.LocaleList
import dev.keliver.compose.current
import dev.keliver.composeui.RedwoodContent
import dev.keliver.ui.UiConfiguration
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * The Compose hosts send the device's languages and animation scale in `UiConfiguration` (docs/COMPOSE_GENERATOR_DESIGN.md §47), as
 * the host's own Compose reads them, and again when the user changes them. The desktop has no 12/24-hour setting: null.
 */
@OptIn(ExperimentalTestApi::class)
class DeviceSettingsSentTest {
  private class Scale(initial: Float) : MotionDurationScale {
    override var scaleFactor by mutableFloatStateOf(initial)
  }

  private fun UiConfiguration.settings() = Triple(languageTags, is24Hour, motionDurationScale)

  @Test fun treehouseContentSendsThemAndTheirChanges() {
    val scale = Scale(0f)
    runComposeUiTest(effectContext = scale) {
      var languages by mutableStateOf(LocaleList("hi-IN,en-GB"))
      val app = FakeApp("guest", mutableListOf())
      setContent {
        CompositionLocalProvider(LocalLocaleList provides languages, LocalDesktopBackDispatcher provides FakePlatformBackDispatcher()) {
          TreehouseContent(treehouseApp = app, widgetSystem = NoWidgets, contentSource = { error("unused") }, backEnabled = true)
        }
      }
      waitForIdle()
      val sent = app.boundViews.keys.single().uiConfiguration
      assertEquals(Triple(listOf("hi-IN", "en-GB"), null, 0.0), sent.value.settings())
      languages = LocaleList("de-DE")
      scale.scaleFactor = 1.5f
      waitForIdle()
      assertEquals(Triple(listOf("de-DE"), null, 1.5), sent.value.settings())
    }
  }

  @Test fun redwoodContentSendsThemAndTheirChanges() {
    val scale = Scale(0f)
    runComposeUiTest(effectContext = scale) {
      var languages by mutableStateOf(LocaleList("hi-IN,en-GB"))
      var read: UiConfiguration? = null
      setContent {
        CompositionLocalProvider(LocalLocaleList provides languages) {
          RedwoodContent(widgetSystem = NoWidgets) { read = UiConfiguration.current }
        }
      }
      waitForIdle()
      assertEquals(Triple(listOf("hi-IN", "en-GB"), null, 0.0), read?.settings())
      languages = LocaleList("de-DE")
      scale.scaleFactor = 1.5f
      waitForIdle()
      assertEquals(Triple(listOf("de-DE"), null, 1.5), read?.settings())
    }
  }
}
