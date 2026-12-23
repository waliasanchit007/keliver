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

import androidx.compose.runtime.remember
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.runComposeUiTest
import dev.keliver.compose.foundation.layout.Column
import dev.keliver.compose.material3.Text
import dev.keliver.compose.ui.Modifier
import dev.keliver.compose.ui.platform.LocalDensity
import dev.keliver.compose.ui.platform.testTag as guestTestTag
import dev.keliver.compose.ui.unit.dp
import dev.keliver.ui.UiConfiguration
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlinx.coroutines.flow.MutableStateFlow

/**
 * `LocalDensity.current` in a guest (docs/COMPOSE_GENERATOR_DESIGN.md §46): the density and the font scale are the host's, as
 * `UiConfiguration` carries them, the guest composes again when either changes, and a host that sends no font scale (one built before the
 * field) reads 1. Compose's own `with(LocalDensity.current) { 8.dp.toPx() }` is the host's conversion.
 */
@OptIn(ExperimentalTestApi::class)
class LocalDensityTest {
  private val hosts = mutableListOf<GuestOnHost>()

  @AfterTest fun closeGuests() {
    hosts.forEach { it.close() }
    hosts.clear()
  }

  private fun ComposeUiTest.settle(host: GuestOnHost) {
    repeat(8) {
      waitForIdle()
      host.pump()
    }
    waitForIdle()
  }

  private fun ComposeUiTest.textOf(tag: String): String =
    onNodeWithTag(tag).fetchSemanticsNode().config[SemanticsProperties.Text].single().text

  @Test fun aGuestReadsTheHostsDensityAndFontScaleAndFollowsTheirChanges() = runComposeUiTest {
    val flow = MutableStateFlow(UiConfiguration(density = 2.0, fontScale = 1.3))
    val host = guestOnHost(uiConfigurations = flow) {
      Column {
        val density = LocalDensity.current
        Text("${density.density}", modifier = Modifier.guestTestTag("density"))
        Text("${density.fontScale}", modifier = Modifier.guestTestTag("fontScale"))
        Text("${with(density) { 8.dp.toPx() }}", modifier = Modifier.guestTestTag("px"))
      }
    }.also { hosts += it }
    setContent { host.root.Render(null) }
    settle(host)
    assertEquals("2.0", textOf("density"))
    assertEquals("1.3", textOf("fontScale"))
    assertEquals("16.0", textOf("px"))
    flow.value = UiConfiguration(density = 3.0, fontScale = 2.0)
    settle(host)
    assertEquals("3.0", textOf("density"))
    assertEquals("2.0", textOf("fontScale"))
    assertEquals("24.0", textOf("px"))
  }

  /** A conversion that the guest remembers keyed on the density is computed again when it changes, as in Compose. */
  @Test fun aValueRememberedByDensityIsComputedAgainWhenItChanges() = runComposeUiTest {
    val flow = MutableStateFlow(UiConfiguration(density = 2.0, fontScale = 1.0))
    val host = guestOnHost(uiConfigurations = flow) {
      Column {
        val density = LocalDensity.current
        val px = remember(density) { with(density) { 8.dp.toPx() } }
        Text("$px", modifier = Modifier.guestTestTag("px"))
      }
    }.also { hosts += it }
    setContent { host.root.Render(null) }
    settle(host)
    assertEquals("16.0", textOf("px"))
    flow.value = UiConfiguration(density = 3.0, fontScale = 1.0)
    settle(host)
    assertEquals("24.0", textOf("px"))
  }

  @Test fun aHostThatSendsNoFontScaleReadsOne() = runComposeUiTest {
    val host = guestOnHost(density = 2.0) {
      Column { Text("${LocalDensity.current.fontScale}", modifier = Modifier.guestTestTag("fontScale")) }
    }.also { hosts += it }
    setContent { host.root.Render(null) }
    settle(host)
    assertEquals("1.0", textOf("fontScale"))
  }
}
