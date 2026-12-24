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

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.TouchInjectionScope
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.unit.dp
import dev.keliver.compose.core.composeui.clickmodifiers.guest.PressPanel as GuestPressPanel
import dev.keliver.compose.core.composeui.clickmodifiers.native.PressPanel as NativePressPanel
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * `collectIsPressedAsState` on a click's source (design §46): the same panel on native Compose and on a guest, with real touches and
 * the test clock. The guest's state follows the host by one round trip, so both are read after the screen settles.
 */
@OptIn(ExperimentalTestApi::class)
class PressedStateTest {
  private val hosts = mutableListOf<GuestOnHost>()

  @AfterTest fun closeGuests() {
    hosts.forEach { it.close() }
    hosts.clear()
  }

  private fun ComposeUiTest.settle(host: GuestOnHost?) {
    repeat(8) {
      waitForIdle()
      host?.pump()
    }
    waitForIdle()
  }

  private fun run(guest: Boolean): List<String> {
    val seen = mutableListOf<String>()
    runComposeUiTest {
      val host = if (guest) guestOnHost { GuestPressPanel() }.also { hosts += it } else null
      setContent {
        MaterialTheme(colorScheme = lightColorScheme()) {
          Box(Modifier.size(200.dp, 200.dp)) {
            if (host != null) host.root.Render(null) else NativePressPanel()
          }
        }
      }
      settle(host)
      fun state() = onNodeWithTag("pressed").fetchSemanticsNode().config
        .getOrNull(SemanticsProperties.Text)?.joinToString { it.text }.orEmpty()
      fun size() = onNodeWithTag("shrink").fetchSemanticsNode().size.width
      fun touch(label: String, tag: String, input: TouchInjectionScope.() -> Unit) {
        onNodeWithTag(tag).performTouchInput(input)
        mainClock.advanceTimeBy(100)
        settle(host)
        seen += "$label: ${state()} shrink=${size()}"
      }
      seen += "rest: ${state()} shrink=${size()}"
      touch("down on shrink", "shrink") { down(center) }
      touch("up", "shrink") { up() }
      touch("down on once", "once") { down(center) }
      // The click disables the element: the press must not stay.
      touch("up, now disabled", "once") { up() }
      touch("down on the disabled", "once") { down(center) }
      touch("up", "once") { up() }
      touch("down on combo", "combo") { down(center) }
      mainClock.advanceTimeBy(1_000)
      settle(host)
      seen += "long press held: ${state()}"
      touch("up after the long press", "combo") { up() }
    }
    return seen
  }

  @Test fun theGuestsPressedStateFollowsNativeComposes() {
    val native = run(guest = false)
    val guest = run(guest = true)
    assertEquals(native, guest)
    assertEquals("down on shrink: pressed true false false true shrink=30", guest[1])
    assertEquals("up, now disabled: pressed false false false false shrink=40", guest[4])
  }
}
