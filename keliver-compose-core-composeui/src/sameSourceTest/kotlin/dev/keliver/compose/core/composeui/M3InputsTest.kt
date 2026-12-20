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
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.isToggleable
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.unit.dp
import dev.keliver.compose.core.composeui.samples.guest.M3HiddenField as GuestM3HiddenField
import dev.keliver.compose.core.composeui.samples.guest.M3InputsPanel as GuestM3InputsPanel
import dev.keliver.compose.core.composeui.samples.guest.M3NoopField as GuestM3NoopField
import dev.keliver.compose.core.composeui.samples.guest.M3StringFields as GuestM3StringFields
import dev.keliver.compose.core.composeui.samples.native.M3InputsPanel as NativeM3InputsPanel
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * MS4-17: Material 3 part 2 (checkbox, tri-state checkbox, switch, radio button, slider, two text fields on a
 * `TextFieldState`) draws the same pixels as native Compose. The guest goes through the real protocol into the
 * generated renderers, which bind each `TextFieldState` through `handWrittenRemoteHost`. Typing into the real
 * field reaches the guest, which redraws the `Text` that reads the state, and a tap on a checkbox or a switch
 * reaches the guest once.
 */
@OptIn(ExperimentalTestApi::class)
class M3InputsTest {
  private val hosts = mutableListOf<GuestOnHost>()

  @AfterTest fun closeGuests() {
    hosts.forEach { it.close() }
    hosts.clear()
  }

  private fun ComposeUiTest.samePixels(onEvent: (String) -> Unit): GuestOnHost {
    val host = guestOnHost { GuestM3InputsPanel(onEvent = onEvent) }.also { hosts += it }
    var showGuest by mutableStateOf(false)
    setContent {
      Theme {
        Box(Modifier.size(360.dp, 640.dp).testTag("slot")) {
          if (showGuest) {
            Box(Modifier.testTag("guest")) { host.root.Render(null) }
          } else {
            NativeM3InputsPanel(onEvent = {})
          }
        }
      }
    }
    waitForIdle()
    val native = onNodeWithTag("slot").captureToImage()
    showGuest = true
    pump(host, 5)
    val guest = onNodeWithTag("slot").captureToImage()
    saveImage("ms4-17/m3-inputs-native.png", native)
    saveImage("ms4-17/m3-inputs-guest.png", guest)
    assertEquals(native.width to native.height, guest.width to guest.height, "sizes")
    assertEquals(0, differingPixels(native, guest, "ms4-17/m3-inputs-diff.png"), "pixels that differ between native Compose and the generated guest")
    return host
  }

  private fun ComposeUiTest.pump(host: GuestOnHost, times: Int) {
    repeat(times) {
      waitForIdle()
      host.pump()
    }
    waitForIdle()
  }

  @Test fun samePixelsForTheMaterial3Part2Sample() = runComposeUiTest {
    samePixels { }
    Unit
  }

  /** The host's real field is typed into; the edit reaches the guest's `TextFieldState` once, with the cursor after it. */
  @Test fun typingReachesTheGuestAndComesBackOnce() = runComposeUiTest {
    val host = samePixels { }
    assertShownOnce("Hello, Ada")
    val field = onAllNodes(hasSetTextAction() and hasAnyAncestor(hasTestTag("guest")))[0]
    field.performTextInput("!")
    pump(host, 6)
    assertShownOnce("Hello, Ada!")
    // A second edit lands after the first: the host's selection followed the first one, and the guest did not undo it.
    field.performTextInput("?")
    pump(host, 6)
    assertShownOnce("Hello, Ada!?")
  }

  @Test fun aTapOnACheckboxAndASwitchReachesTheGuestOnce() = runComposeUiTest {
    val events = mutableListOf<String>()
    val host = samePixels { events += it }
    onAllNodes(isToggleable())[0].performClick()
    pump(host, 4)
    onAllNodes(isToggleable())[2].performClick()
    pump(host, 4)
    assertEquals(listOf("check:true", "switch:false"), events)
  }

  /** Exactly one node shows [text] (an exact-text lookup fails on duplicates; a doubled keystroke shows "Ada!!"). */
  private fun ComposeUiTest.assertShownOnce(text: String) {
    onAllNodesWithText(text).assertCountEquals(1)
  }

  // ---------------------------------------------------------------------------------------------
  // The fix round of PR #383 (the review's H1, M2, M3, M6)

  private fun ComposeUiTest.show(host: GuestOnHost) {
    setContent {
      Theme {
        Box(Modifier.size(360.dp, 640.dp).testTag("guest")) { host.root.Render(null) }
      }
    }
    pump(host, 5)
  }

  private fun ComposeUiTest.guestField(index: Int) = onAllNodes(hasSetTextAction() and hasAnyAncestor(hasTestTag("guest")))[index]

  /** H1: the user types `a` then `b` before the guest has answered; the field holds "ab" and the guest ends on "ab". */
  @Test fun stringFieldKeepsTwoKeystrokesTypedBeforeTheGuestAnswers() = runComposeUiTest {
    val host = guestOnHost { GuestM3StringFields(transform = { it }) }.also { hosts += it }
    show(host)
    val field = guestField(0)
    field.performTextInput("a")
    field.performTextInput("b")
    // No pump yet: the guest has not answered either keystroke.
    waitForIdle()
    field.assertTextContains("ab")
    pump(host, 6)
    onNodeWithText("Typed: ab").assertExists()
    field.assertTextContains("ab")
    // The outlined field and the basic field are the same reconciler.
    guestField(1).performTextInput("c")
    guestField(1).performTextInput("d")
    waitForIdle()
    pump(host, 6)
    onNodeWithText("Outlined: cd").assertExists()
    guestField(2).performTextInput("e")
    guestField(2).performTextInput("f")
    waitForIdle()
    pump(host, 6)
    onNodeWithText("Basic: ef").assertExists()
  }

  /** H1: a guest that uppercases what it is given ends with "AB" (its own change is adopted) and the caret after it. */
  @Test fun stringFieldAdoptsTheGuestsOwnChange() = runComposeUiTest {
    val host = guestOnHost { GuestM3StringFields(transform = { it.uppercase() }) }.also { hosts += it }
    show(host)
    val field = guestField(0)
    field.performTextInput("a")
    field.performTextInput("b")
    waitForIdle()
    pump(host, 8)
    onNodeWithText("Typed: AB").assertExists()
    field.assertTextContains("AB")
    // The caret is at the end: a further keystroke lands after "AB".
    field.performTextInput("c")
    pump(host, 8)
    onNodeWithText("Typed: ABC").assertExists()
  }

  /** H1: a guest that resets its value to "" (a Reset button) clears the field. */
  @Test fun stringFieldIsClearedByAGuestReset() = runComposeUiTest {
    val host = guestOnHost { GuestM3StringFields(transform = { it }) }.also { hosts += it }
    show(host)
    guestField(0).performTextInput("abc")
    pump(host, 6)
    onNodeWithText("Typed: abc").assertExists()
    onNodeWithText("Reset").performClick()
    pump(host, 6)
    onNodeWithText("Typed: ").assertExists()
    onAllNodesWithText("abc").assertCountEquals(0)
  }

  /** N1: a digits filter that refuses the letter: "1" on the screen and in the guest, not "1a". */
  @Test fun aDigitsFilterRefusesALetterOnTheScreenAndInTheGuest() = runComposeUiTest {
    val host = guestOnHost { GuestM3StringFields(transform = { it.filter(Char::isDigit) }) }.also { hosts += it }
    show(host)
    val field = guestField(0)
    field.performTextInput("1")
    pump(host, 6)
    field.performTextInput("a")
    pump(host, 6)
    onNodeWithText("Typed: 1").assertExists()
    field.assertTextContains("1")
    onAllNodesWithText("1a", substring = true).assertCountEquals(0)
  }

  /** N1: `take(5)` at the cap: the sixth character does not stay. */
  @Test fun aLengthCapRefusesTheSixthCharacter() = runComposeUiTest {
    val host = guestOnHost { GuestM3StringFields(transform = { it.take(5) }) }.also { hosts += it }
    show(host)
    val field = guestField(0)
    field.performTextInput("abcde")
    pump(host, 6)
    field.performTextInput("f")
    pump(host, 6)
    onNodeWithText("Typed: abcde").assertExists()
    onAllNodesWithText("abcdef", substring = true).assertCountEquals(0)
  }

  /** N1: `onValueChange = {}`: nothing typed stays. */
  @Test fun aHandlerThatIgnoresEveryChangeLeavesTheFieldEmpty() = runComposeUiTest {
    val host = guestOnHost { GuestM3NoopField() }.also { hosts += it }
    show(host)
    guestField(0).performTextInput("xyz")
    pump(host, 6)
    onAllNodesWithText("xyz", substring = true).assertCountEquals(0)
  }

  /**
   * N3 (pinned, review L2): an uppercasing guest answers the first keystroke ("A") while the second is still in flight
   * (the tap holds it). The host keeps what the user typed ("ab": no flicker back to "A", no lost keystroke) until the
   * guest has answered the second, then shows "AB". With a pending-list reconciler the field shows "A" in between.
   */
  @Test fun anAnswerToAnOlderKeystrokeDoesNotUndoANewerOne() = runComposeUiTest {
    val tap = EventTap()
    val host = guestOnHost(tap = tap) { GuestM3StringFields(transform = { it.uppercase() }) }.also { hosts += it }
    show(host)
    val field = guestField(0)
    field.performTextInput("a")
    tap.hold = true
    field.performTextReplacement("ab")
    // The guest handled the first event only: "A", answered 1, while the host has sent 2.
    pump(host, 4)
    onNodeWithText("Typed: A").assertExists()
    field.assertTextContains("ab")
    tap.release()
    pump(host, 6)
    onNodeWithText("Typed: AB").assertExists()
    field.assertTextContains("AB")
  }

  /**
   * R1: the host's composition drops the field while the guest's widget (and its count of answered events) stays, as
   * for a lazy-list item scrolled out and back (a real lazy list is not needed: the host's widgets outlive its
   * composition). Typing faster than a round trip afterwards loses nothing and is not reverted.
   */
  @Test fun aFieldThatLeavesTheHostsCompositionAndComesBackKeepsTyping() = runComposeUiTest {
    val host = guestOnHost { GuestM3StringFields(transform = { it }) }.also { hosts += it }
    var shown by mutableStateOf(true)
    setContent {
      Theme {
        if (shown) Box(Modifier.size(360.dp, 640.dp).testTag("guest")) { host.root.Render(null) }
      }
    }
    pump(host, 5)
    guestField(0).performTextInput("ab")
    pump(host, 6)
    onNodeWithText("Typed: ab").assertExists()
    shown = false
    waitForIdle()
    shown = true
    pump(host, 3)
    // Two keystrokes before the guest answers either.
    guestField(0).performTextReplacement("abc")
    // The host recomposes before the guest answers: without the count starting at what the guest had answered, the
    // stale guest value "ab" is adopted here and "abc" is gone.
    waitForIdle()
    guestField(0).assertTextContains("abc")
    guestField(0).performTextReplacement("abcd")
    waitForIdle()
    guestField(0).assertTextContains("abcd")
    pump(host, 6)
    onNodeWithText("Typed: abcd").assertExists()
    guestField(0).assertTextContains("abcd")
  }

  /** N4: `x`, delete, `x` handled in one guest frame, then a Reset: the field is empty. */
  @Test fun aResetAfterEventsThatNetToTheSameTextClearsTheField() = runComposeUiTest {
    val host = guestOnHost { GuestM3StringFields(transform = { it }) }.also { hosts += it }
    show(host)
    val field = guestField(0)
    field.performTextInput("x")
    field.performTextReplacement("")
    field.performTextInput("x")
    pump(host, 6)
    onNodeWithText("Typed: x").assertExists()
    onNodeWithText("Reset").performClick()
    pump(host, 6)
    onNodeWithText("Typed: ").assertExists()
    onAllNodesWithText("x", substring = true).assertCountEquals(0)
  }

  /** N2: a clear queued while the field was shown must not replay over a hidden edit made after it was hidden. */
  @Test fun aQueuedClearDoesNotReplayOverALaterHiddenEdit() = runComposeUiTest {
    val host = guestOnHost { GuestM3HiddenField(onEvent = { }) }.also { hosts += it }
    show(host)
    onNodeWithText("Cancel").performClick()
    pump(host, 6)
    onNodeWithText("Collapsed: ").assertExists()
    onNodeWithText("Fill").performClick()
    pump(host, 6)
    guestField(0).assertTextContains("Ada")
  }

  /** M2: a field that is hidden while the guest clears its state shows an empty field when it is shown again. */
  @Test fun aStateEditedWhileItsFieldIsHiddenCarriesIntoTheNextField() = runComposeUiTest {
    val events = mutableListOf<String>()
    val host = guestOnHost { GuestM3HiddenField(onEvent = { events += it }) }.also { hosts += it }
    show(host)
    onNodeWithText("Draft").assertExists()
    onNodeWithText("Collapse").performClick()
    pump(host, 6)
    onNodeWithText("Collapsed: Draft").assertExists()
    // No field is composed: the reset must not throw in the guest's handler, and the guest reads the new text.
    onNodeWithText("Reset").performClick()
    pump(host, 6)
    assertEquals(listOf("cleared"), events)
    onNodeWithText("Collapsed: ").assertExists()
    onNodeWithText("Edit").performClick()
    pump(host, 6)
    onAllNodesWithText("Draft").assertCountEquals(0)
    guestField(0).assertTextEquals("")
  }

  /** M3: a drag sends the values in order, and `onValueChangeFinished` comes after the last one. */
  @Test fun aSliderDragSendsValuesInOrderThenFinishes() = runComposeUiTest {
    val events = mutableListOf<String>()
    val host = samePixels { events += it }
    onNode(SemanticsMatcher.keyIsDefined(SemanticsProperties.ProgressBarRangeInfo)).performTouchInput {
      down(Offset(width * 0.1f, centerY))
      moveTo(Offset(width * 0.3f, centerY))
      moveTo(Offset(width * 0.6f, centerY))
      moveTo(Offset(width * 0.9f, centerY))
      up()
    }
    waitForIdle()
    pump(host, 8)
    val values = events.filter { it.startsWith("slider:") }.map { it.removePrefix("slider:").toFloat() }
    assertTrue(values.isNotEmpty(), "the drag sent no value: $events")
    assertEquals(values.sorted(), values, "values in order of the drag")
    assertEquals("slider-finished", events.last(), "onValueChangeFinished comes last: $events")
    assertEquals(1, events.count { it == "slider-finished" }, events.toString())
  }

  /**
   * M6 (a limit, as `toggleable`'s in §23): the host sends `!checked` of the value the guest last composed with, so
   * two taps before the guest recomposes send `true` twice, where Compose, whose state changes at once, ends `false`.
   */
  @Test fun twoTapsBeforeTheGuestRecomposesSendTheSameValueTwice() = runComposeUiTest {
    val events = mutableListOf<String>()
    val host = samePixels { events += it }
    onAllNodes(isToggleable())[0].performClick()
    onAllNodes(isToggleable())[0].performClick()
    pump(host, 4)
    assertEquals(listOf("check:true", "check:true"), events)
  }

  @Composable
  private fun Theme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = lightColorScheme(primary = Color(0xFF6750A4), secondaryContainer = Color(0xFFE8DEF8)), content = content)
  }
}
