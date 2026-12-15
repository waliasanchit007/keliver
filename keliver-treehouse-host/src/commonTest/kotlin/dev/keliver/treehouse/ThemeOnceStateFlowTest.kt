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
package dev.keliver.treehouse

import app.cash.turbine.test
import assertk.assertThat
import assertk.assertions.isEqualTo
import assertk.assertions.isNotNull
import assertk.assertions.isNull
import dev.keliver.ui.Margin
import dev.keliver.ui.ThemeSnapshot
import dev.keliver.ui.UiConfiguration
import dev.keliver.ui.dp
import kotlin.test.Test
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.runTest

/** MS4-14 (design §42): the theme goes to a guest once, and again only when it changed. */
class ThemeOnceStateFlowTest {
  private val light = ThemeSnapshot(colors = mapOf("colorScheme.primary" to 0xFF6750A4.toInt()))
  private val dark = ThemeSnapshot(colors = mapOf("colorScheme.primary" to 0xFFD0BCFF.toInt()))

  @Test
  fun anUnchangedConfigurationCarriesNoTheme() = runTest {
    val source = MutableStateFlow(UiConfiguration(theme = light))
    ThemeOnceStateFlow(source).test {
      assertThat(awaitItem().theme).isEqualTo(light)

      // An insets-only change (the keyboard animating): the host's value still has the theme, the wire does not.
      source.value = UiConfiguration(viewInsets = Margin(bottom = 10.dp), theme = light)
      val insets = awaitItem()
      assertThat(insets.theme).isNull()
      assertThat(insets.viewInsets).isEqualTo(Margin(bottom = 10.dp))

      source.value = UiConfiguration(viewInsets = Margin(bottom = 20.dp), theme = light)
      assertThat(awaitItem().theme).isNull()
    }
  }

  @Test
  fun aChangedThemeIsSentAgain() = runTest {
    val source = MutableStateFlow(UiConfiguration(theme = light))
    ThemeOnceStateFlow(source).test {
      assertThat(awaitItem().theme).isEqualTo(light)
      source.value = UiConfiguration(darkMode = true, theme = dark)
      assertThat(awaitItem().theme).isEqualTo(dark)
      source.value = UiConfiguration(darkMode = true, theme = dark, density = 2.0)
      assertThat(awaitItem().theme).isNull()
      source.value = UiConfiguration(theme = light)
      assertThat(awaitItem().theme).isEqualTo(light)
    }
  }

  @Test
  fun eachCollectorGetsTheThemeFirst() = runTest {
    val source = MutableStateFlow(UiConfiguration(theme = light))
    val flow = ThemeOnceStateFlow(source)
    flow.test { assertThat(awaitItem().theme).isEqualTo(light) }
    source.value = UiConfiguration(density = 3.0, theme = light)
    // A guest that restarts (a new collector) starts from the full configuration, not from what the last one saw.
    flow.test { assertThat(awaitItem().theme).isEqualTo(light) }
    assertThat(flow.value.theme).isNotNull()
  }

  @Test
  fun aHostWithoutAThemeSendsNone() = runTest {
    val source = MutableStateFlow(UiConfiguration())
    ThemeOnceStateFlow(source).test {
      assertThat(awaitItem().theme).isNull()
      source.value = UiConfiguration(darkMode = true)
      assertThat(awaitItem().theme).isNull()
    }
  }
}
