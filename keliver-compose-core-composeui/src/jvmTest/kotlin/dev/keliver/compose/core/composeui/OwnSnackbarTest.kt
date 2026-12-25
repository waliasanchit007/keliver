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

import androidx.compose.runtime.Composable
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performSemanticsAction
import dev.keliver.compose.core.composeui.windows.guest.ColouredSnackbar as GuestColouredSnackbar
import dev.keliver.compose.core.composeui.windows.guest.EqualMessages as GuestEqualMessages
import dev.keliver.compose.core.composeui.windows.guest.OwnSnackbars as GuestOwnSnackbars
import dev.keliver.compose.core.composeui.windows.guest.PlainSnackbar as GuestPlainSnackbar
import dev.keliver.compose.core.composeui.windows.native.ColouredSnackbar as NativeColouredSnackbar
import dev.keliver.compose.core.composeui.windows.native.EqualMessages as NativeEqualMessages
import dev.keliver.compose.core.composeui.windows.native.OwnSnackbars as NativeOwnSnackbars
import dev.keliver.compose.core.composeui.windows.native.PlainSnackbar as NativePlainSnackbar
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

/** Design §58: `SnackbarHost(hostState) { data -> … }`, an app's own look of a snackbar, one source on both sides. */
@OptIn(ExperimentalTestApi::class)
class OwnSnackbarTest {
  private fun pair(index: Int, name: String, native: @Composable () -> Unit, guest: @Composable () -> Unit) =
    renderPair(index, CorpusEntry(name, native), CorpusEntry(name, guest), artifacts = "ownSnackbar")

  @Test fun oneSourceDrawsWhatNativeComposeDraws() {
    val pairs = listOf(
      Triple("plain", @Composable { NativePlainSnackbar() }, @Composable { GuestPlainSnackbar() }),
      Triple("coloured", @Composable { NativeColouredSnackbar(true, false) }, @Composable { GuestColouredSnackbar(true, false) }),
      Triple("action below", @Composable { NativeColouredSnackbar(false, true) }, @Composable { GuestColouredSnackbar(false, true) }),
    )
    for ((i, p) in pairs.withIndex()) {
      val o = pair(i, p.first, p.second, p.third)
      assertTrue(o.drew, "${p.first} draws something")
      assertEquals(0, o.pixels, "${p.first}: pixels that differ")
      assertEquals(o.nativeSemantics, o.guestSemantics, "${p.first}: semantics")
      assertTrue("liveRegion" in o.nativeSemantics, "${p.first}: the message is announced: ${o.nativeSemantics}")
    }
  }

  /** The control: a look that does not cross is seen. */
  @Test fun aLostLookIsSeen() {
    val o = pair(10, "lost look", { NativeColouredSnackbar(true, false) }, { GuestPlainSnackbar() })
    assertNotEquals(0, o.pixels, "Material's own colours")
  }

  /** The app's own object comes back in `data.visuals`, and each answer reaches the caller of `showSnackbar`. */
  @Test fun eachAnswerReachesTheCaller() {
    val (native, guest) = bothSides({ NativeOwnSnackbars() }, { GuestOwnSnackbars() }) {
      val seen = mutableListOf<Pair<String, String>>()
      fun text(start: String) = test.onNode(hasText(start, substring = true)).fetchSemanticsNode().config[SemanticsProperties.Text].single().text
      fun look(step: String) {
        seen += "$step: ${text("on show: ")}; ${text("answer: ")}" to semantics()
      }
      look("start")
      press("Remove")
      look("own")
      press("Bring back")
      look("own, action")
      press("Remove")
      press("Fine")
      look("own, dismissed")
      press("Save")
      look("Material's")
      press("Open")
      look("Material's, action")
      press("Save")
      test.onNodeWithContentDescription("Dismiss").performSemanticsAction(SemanticsActions.OnClick)
      settle()
      look("Material's, dismissed")
      press("Remove two")
      look("the first of two")
      press("Fine")
      look("the second of two")
      press("Quiet")
      look("dismissed by the screen")
      seen
    }
    val expected = listOf(
      "start: on show: null; answer: none",
      "own: on show: Tea removed; answer: none",
      "own, action: on show: null; answer: ActionPerformed",
      "own, dismissed: on show: null; answer: Dismissed",
      "Material's: on show: Saved; answer: Dismissed",
      "Material's, action: on show: null; answer: ActionPerformed",
      "Material's, dismissed: on show: null; answer: Dismissed",
      "the first of two: on show: Milk removed; answer: Dismissed",
      "the second of two: on show: Bread removed; answer: Dismissed",
      "dismissed by the screen: on show: null; answer: Dismissed",
    )
    assertEquals(expected, native.map { it.first }, "native Compose")
    assertEquals(expected, guest.map { it.first }, "the guest")
    for ((n, g) in native zip guest) assertEquals(n.second, g.second, "${n.first}: semantics")
    assertTrue("Tea is gone" in native[1].second, "the app's own row is described")
    assertTrue("Bread is gone" in native[8].second, "the second message has its own row")
  }

  /** Two messages given as the same text are two: what the first remembers is not the second's, nor is a late tap on the first. */
  @Test fun twoEqualMessagesAreTwo() {
    val (native, guest) = bothSides({ NativeEqualMessages() }, { GuestEqualMessages() }) {
      val seen = mutableListOf<String>()
      fun text(start: String) =
        test.onAllNodes(hasText(start, substring = true)).fetchSemanticsNodes().joinToString { it.config[SemanticsProperties.Text].single().text }
      fun look(step: String) {
        seen += "$step: ${text("taps: ")}; ${text("answers:")}"
      }
      press("Delete two")
      press("Tap")
      press("Hold")
      look("the first")
      press("Close")
      look("the second")
      press("Late undo")
      look("a late answer to the first")
      press("Undo")
      look("the end")
      seen
    }
    val expected = listOf(
      "the first: Item deleted, taps: 1; answers:",
      "the second: Item deleted, taps: 0; answers: 1 Dismissed",
      "a late answer to the first: Item deleted, taps: 0; answers: 1 Dismissed",
      "the end: ; answers: 1 Dismissed 2 ActionPerformed",
    )
    assertEquals(expected, native, "native Compose")
    assertEquals(expected, guest, "the guest")
  }

  /** The host times a message with the guest's content, as it times its own. */
  @Test fun aMessageLeavesByItself() {
    val (native, guest) = bothSides({ NativeOwnSnackbars() }, { GuestOwnSnackbars() }) {
      press("Copy")
      val before = semantics()
      test.mainClock.advanceTimeBy(5_000)
      settle()
      before to semantics()
    }
    assertEquals(native, guest)
    assertTrue("on show: Copied" in guest.first && "on show: null" in guest.second && "answer: Dismissed" in guest.second, guest.second)
  }

  /** The guest's content stays on the screen while its message fades, though the guest no longer composes it. */
  @Test fun theContentStaysWhileItFades() {
    val (native, guest) = bothSides({ NativeOwnSnackbars() }, { GuestOwnSnackbars() }) {
      press("Remove")
      test.mainClock.autoAdvance = false
      press("Fine")
      repeat(3) {
        test.mainClock.advanceTimeByFrame()
        settle()
      }
      val fading = test.onAllNodesWithText("Tea is gone").fetchSemanticsNodes().size
      test.mainClock.autoAdvance = true
      settle()
      fading to test.onAllNodesWithText("Tea is gone").fetchSemanticsNodes().size
    }
    assertEquals(1 to 0, native, "native Compose")
    assertEquals(1 to 0, guest, "the guest")
  }
}
