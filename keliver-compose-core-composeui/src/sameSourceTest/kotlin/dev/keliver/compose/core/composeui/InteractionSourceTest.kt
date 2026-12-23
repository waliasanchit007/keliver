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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.click
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performMouseInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.requestFocus
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.unit.dp
import dev.keliver.compose.core.composeui.clickmodifiers.guest.InteractionsPanel as GuestPanel
import dev.keliver.compose.core.composeui.clickmodifiers.native.InteractionsPanel as NativePanel
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * Design §46: the interaction states of Material widgets and of a clickable with a clickable child, on native Compose and on a
 * guest, with real touches and the test clock. The guest follows the host by one round trip, so both are read after settling.
 */
@OptIn(ExperimentalTestApi::class)
class InteractionSourceTest {
  private val hosts = mutableListOf<GuestOnHost>()

  @AfterTest fun closeGuests() {
    hosts.forEach { it.close() }
    hosts.clear()
  }

  private fun ComposeUiTest.settle(host: GuestOnHost?) {
    repeat(10) {
      waitForIdle()
      host?.pump()
    }
    waitForIdle()
  }

  private fun run(guest: Boolean): List<String> {
    val seen = mutableListOf<String>()
    runComposeUiTest {
      val host = if (guest) guestOnHost { GuestPanel() }.also { hosts += it } else null
      setContent {
        MaterialTheme(colorScheme = lightColorScheme()) {
          Box(Modifier.size(300.dp, 500.dp)) {
            if (host != null) host.root.Render(null) else NativePanel()
          }
        }
      }
      settle(host)
      fun state() = onNodeWithTag("pressed").fetchSemanticsNode().config
        .getOrNull(SemanticsProperties.Text)?.joinToString { it.text }.orEmpty()
      fun see(label: String) {
        mainClock.advanceTimeBy(150)
        settle(host)
        seen += "$label: ${state()}"
      }
      see("rest")
      for (tag in listOf("button", "card", "check")) {
        onNodeWithTag(tag).performTouchInput { down(center) }
        see("down on $tag")
        onNodeWithTag(tag).performTouchInput { up() }
        see("up")
      }
      onNodeWithTag("button").requestFocus()
      see("focus the button")
      onNodeWithTag("slider").performTouchInput {
        down(center)
        repeat(4) { moveBy(Offset(30f, 0f)) }
      }
      see("drag the slider")
      onNodeWithTag("slider").performTouchInput { up() }
      see("up")
      onNodeWithTag("field").performTouchInput { click(center) }
      see("tap the field")
      // The child takes the press: the parent is not pressed.
      onNodeWithTag("child").performTouchInput { down(center) }
      see("down on the child")
      onNodeWithTag("child").performTouchInput { up() }
      see("up")
      // A drag that starts on the child.
      onNodeWithTag("child").performTouchInput {
        down(center)
        moveBy(Offset(0f, 60f))
      }
      see("drag from the child")
      onNodeWithTag("child").performTouchInput { up() }
      see("up")
      // Beside the child, the parent is pressed.
      onNodeWithTag("parent").performTouchInput { down(Offset(width - 5f, height - 5f)) }
      see("down beside the child")
      onNodeWithTag("parent").performTouchInput { up() }
      see("up")
      onNodeWithTag("parent").performMouseInput { moveTo(Offset(width - 5f, height - 5f)) }
      see("hover over the parent")
      onNodeWithTag("parent").performMouseInput { moveTo(Offset(width + 200f, height + 200f)) }
      see("hover gone")
    }
    return seen
  }

  @Test fun theGuestsInteractionStatesFollowNativeComposes() {
    val native = run(guest = false)
    val guest = run(guest = true)
    assertEquals(native, guest)
    // The states of one step, in the panel's order: button pressed, button focused, card, checkbox, parent pressed, parent hovered,
    // slider dragged, field focused.
    fun at(label: String) = guest.first { it.startsWith("$label: ") }.removePrefix("$label: ").split(" ").map { it.toBoolean() }
    assertEquals(true, at("down on button")[0])
    assertEquals(true, at("down on card")[2])
    assertEquals(true, at("down on check")[3])
    assertEquals(true, at("focus the button")[1])
    // The child takes the press: the parent is not pressed, during the drag that starts on it either.
    assertEquals(false, at("down on the child")[4])
    assertEquals(false, at("drag from the child")[4])
    assertEquals(true, at("down beside the child")[4])
    assertEquals(true, at("hover over the parent")[5])
    assertEquals(false, at("hover gone")[5])
    assertEquals(true, at("drag the slider")[6], guest.joinToString("\n"))
    assertEquals(true, at("tap the field")[7], guest.joinToString("\n"))
  }
}
