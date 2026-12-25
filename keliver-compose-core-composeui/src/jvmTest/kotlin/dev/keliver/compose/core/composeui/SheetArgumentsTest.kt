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
@file:OptIn(ExperimentalTestApi::class)

package dev.keliver.compose.core.composeui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.click
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.test.swipe
import androidx.navigationevent.DirectNavigationEventInput
import androidx.navigationevent.compose.LocalNavigationEventDispatcherOwner
import dev.keliver.compose.core.composeui.windows.guest.DraftSheet as GuestDraftSheet
import dev.keliver.compose.core.composeui.windows.guest.MovedMenu as GuestMovedMenu
import dev.keliver.compose.core.composeui.windows.guest.OwnHandle as GuestOwnHandle
import dev.keliver.compose.core.composeui.windows.guest.PlainMenu as GuestPlainMenu
import dev.keliver.compose.core.composeui.windows.guest.PlainSheet as GuestPlainSheet
import dev.keliver.compose.core.composeui.windows.guest.ScaffoldHandle as GuestScaffoldHandle
import dev.keliver.compose.core.composeui.windows.guest.SheetWithoutBack as GuestSheetWithoutBack
import dev.keliver.compose.core.composeui.windows.guest.StayingSheet as GuestStayingSheet
import dev.keliver.compose.core.composeui.windows.guest.TitledHandle as GuestTitledHandle
import dev.keliver.compose.core.composeui.windows.native.DraftSheet as NativeDraftSheet
import dev.keliver.compose.core.composeui.windows.native.MovedMenu as NativeMovedMenu
import dev.keliver.compose.core.composeui.windows.native.OwnHandle as NativeOwnHandle
import dev.keliver.compose.core.composeui.windows.native.PlainMenu as NativePlainMenu
import dev.keliver.compose.core.composeui.windows.native.PlainSheet as NativePlainSheet
import dev.keliver.compose.core.composeui.windows.native.ScaffoldHandle as NativeScaffoldHandle
import dev.keliver.compose.core.composeui.windows.native.SheetWithoutBack as NativeSheetWithoutBack
import dev.keliver.compose.core.composeui.windows.native.StayingSheet as NativeStayingSheet
import dev.keliver.compose.core.composeui.windows.native.TitledHandle as NativeTitledHandle
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

/** Design §58: `DropdownMenu(offset)`, `ModalBottomSheet(properties)` and a sheet's `confirmValueChange`, one source on both sides. */
class SheetArgumentsTest {
  private fun pair(index: Int, native: Pair<String, @Composable () -> Unit>, guest: Pair<String, @Composable () -> Unit>) =
    renderPair(index, CorpusEntry(native.first, native.second), CorpusEntry(guest.first, guest.second), artifacts = "sheetArguments")

  private val movedMenu = "MovedMenu" to @Composable { NativeMovedMenu() }
  private val stayingSheet = "StayingSheet" to @Composable { NativeStayingSheet() }

  /**
   * The semantics of the screen and of every window over it. [renderPair]'s own describe only what is below the sample's place in the
   * screen: a sheet and a menu are windows beside it, so theirs would be compared as two empty texts.
   */
  private fun semantics(content: @Composable () -> Unit, onGuest: Boolean, inside: String): String {
    var seen = ""
    run(if (onGuest) null else content, content, inside) { _, _ ->
      seen = onAllNodes(isRoot(), useUnmergedTree = true).fetchSemanticsNodes().joinToString("--\n") { SemanticsOracle.describe(it) }
    }
    assertTrue(inside in seen, "the window's content is described: $seen")
    return seen
  }

  @Test fun oneSourceDrawsWhatNativeComposeDraws() {
    val pairs = listOf(
      movedMenu to ("MovedMenu" to @Composable { GuestMovedMenu() }),
      ("PlainMenu" to @Composable { NativePlainMenu() }) to ("PlainMenu" to @Composable { GuestPlainMenu() }),
      stayingSheet to ("StayingSheet" to @Composable { GuestStayingSheet() }),
      ("SheetWithoutBack" to @Composable { NativeSheetWithoutBack() }) to ("SheetWithoutBack" to @Composable { GuestSheetWithoutBack() }),
      ("PlainSheet" to @Composable { NativePlainSheet() }) to ("PlainSheet" to @Composable { GuestPlainSheet() }),
      ("DraftSheet" to @Composable { NativeDraftSheet() }) to ("DraftSheet" to @Composable { GuestDraftSheet() }),
      ("TitledHandle" to @Composable { NativeTitledHandle() }) to ("TitledHandle" to @Composable { GuestTitledHandle() }),
      ("OwnHandle" to @Composable { NativeOwnHandle() }) to ("OwnHandle" to @Composable { GuestOwnHandle() }),
      ("ScaffoldHandle" to @Composable { NativeScaffoldHandle() }) to ("ScaffoldHandle" to @Composable { GuestScaffoldHandle() }),
    )
    for ((i, p) in pairs.withIndex()) {
      val o = pair(i, p.first, p.second)
      val name = p.first.first
      assertTrue(o.drew, "$name draws something")
      assertEquals(0, o.pixels, "$name: pixels that differ")
      val inside = if ("Menu" in name) "Rename" else "inside"
      assertEquals(semantics(p.first.second, false, inside), semantics(p.second.second, true, inside), "$name: semantics")
    }
  }

  /** The control: a guest whose argument is lost on the way is seen, by its pixels (the offset) or by its semantics (the scrim). */
  @Test fun aLostArgumentIsSeen() {
    val menu = pair(10, movedMenu, "PlainMenu" to @Composable { GuestPlainMenu() })
    assertNotEquals(0, menu.pixels, "a menu that was not moved")
    val handle = pair(11, "OwnHandle" to @Composable { NativeOwnHandle() }, "PlainSheet" to @Composable { GuestPlainSheet() })
    assertNotEquals(0, handle.pixels, "a handle without the app's size and colour")
    assertNotEquals(
      semantics(stayingSheet.second, false, "inside"),
      semantics({ GuestPlainSheet() }, true, "inside"),
      "a scrim that closes the sheet",
    )
  }

  // -- what closes a sheet -------------------------------------------------------------------------------------------------

  private fun ComposeUiTest.settle(host: GuestOnHost?) {
    repeat(PUMPS) {
      waitForIdle()
      host?.pump()
    }
    waitForIdle()
  }

  private fun ComposeUiTest.tapOutside(host: GuestOnHost?) {
    onAllNodes(isRoot()).onFirst().performTouchInput { click(Offset(2f, 2f)) }
    settle(host)
  }

  private fun ComposeUiTest.press(button: String, host: GuestOnHost?) {
    onNodeWithText(button).performSemanticsAction(SemanticsActions.OnClick)
    settle(host)
  }

  /** [steps] on [content], or on [guest] over its host, with `back()` as a real window gives it (`WindowsAndDatesTest.pressBack`). */
  private fun run(
    content: (@Composable () -> Unit)?,
    guest: @Composable () -> Unit,
    inside: String = "inside",
    steps: ComposeUiTest.(GuestOnHost?, back: () -> Unit) -> Unit,
  ) = runComposeUiTest {
    val input = DirectNavigationEventInput()
    val host = if (content == null) guestOnHost { guest() } else null
    setContent {
      val dispatcher = checkNotNull(LocalNavigationEventDispatcherOwner.current).navigationEventDispatcher
      DisposableEffect(dispatcher) {
        dispatcher.addInput(input)
        onDispose { dispatcher.removeInput(input) }
      }
      CorpusTheme { Box(Modifier.fillMaxSize()) { content?.invoke() ?: host!!.root.Render(null) } }
    }
    settle(host)
    onNodeWithText(inside).assertExists()
    steps(host) {
      runOnIdle { input.backCompleted() }
      settle(host)
    }
    host?.close()
  }

  /** How often a tap outside, then back, asked to close the sheet. */
  private fun dismissals(native: @Composable (() -> Unit) -> Unit, guest: @Composable (() -> Unit) -> Unit, onGuest: Boolean): List<Int> {
    fun count(steps: ComposeUiTest.(GuestOnHost?, () -> Unit) -> Unit): Int {
      var n = 0
      run(if (onGuest) null else ({ native { n++ } }), { guest { n++ } }, steps = steps)
      return n
    }
    return listOf(count { host, _ -> tapOutside(host) }, count { _, back -> back() })
  }

  @Test fun aSheetClosesAsItsPropertiesSay() {
    for (onGuest in listOf(false, true)) {
      val side = if (onGuest) "guest" else "native"
      assertEquals(listOf(1, 1), dismissals({ NativePlainSheet(it) }, { GuestPlainSheet(it) }, onGuest), "$side: the defaults")
      assertEquals(listOf(0, 1), dismissals({ NativeStayingSheet(it) }, { GuestStayingSheet(it) }, onGuest), "$side: not by a tap outside")
      assertEquals(listOf(1, 0), dismissals({ NativeSheetWithoutBack(it) }, { GuestSheetWithoutBack(it) }, onGuest), "$side: not by back")
    }
  }

  private fun ComposeUiTest.swipeDown(host: GuestOnHost?) {
    onNodeWithText("inside").performTouchInput { swipe(center, center + Offset(0f, 400f), 100) }
    settle(host)
  }

  private fun ComposeUiTest.seen(): String {
    fun shown(text: String) = onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty()
    return listOf("sheet: open", "sheet: closed", "inside", "Discard the draft?").filter { shown(it) }.joinToString(", ")
  }

  @Test fun confirmValueChangeRefusesAsksAndLetsGo() = refusesAsksAndLetsGo { tapOutside(it) }

  @Test fun confirmValueChangeIsAskedOfASwipeToo() = refusesAsksAndLetsGo { swipeDown(it) }

  /** [close] is how the user tries to close the draft's sheet. */
  private fun refusesAsksAndLetsGo(close: ComposeUiTest.(GuestOnHost?) -> Unit) {
    fun observe(onGuest: Boolean): List<String> {
      val seen = mutableListOf<String>()
      run(if (onGuest) null else ({ NativeDraftSheet() }), { GuestDraftSheet() }) { host, _ ->
        seen += seen()
        close(host)
        seen += seen()
        press("Keep", host)
        seen += seen()
        close(host)
        seen += seen()
        press("Discard", host)
        close(host)
        seen += seen()
      }
      return seen
    }

    val expected = listOf(
      "sheet: open, inside", // asked ahead: nothing is asked of the user yet
      "sheet: open, inside, Discard the draft?",
      "sheet: open, inside",
      "sheet: open, inside, Discard the draft?",
      "sheet: closed",
    )
    assertEquals(expected, observe(onGuest = false), "native Compose")
    assertEquals(expected, observe(onGuest = true), "the guest")
  }

  /**
   * The difference design §58 names: the host has the answers of the guest's last message. A tap before the next one is refused by the
   * old answer, the question runs with the new state and so asks nothing of the user, and the next tap closes the sheet.
   */
  @Test fun anAnswerIsAsOldAsTheLastMessage() {
    fun observe(onGuest: Boolean): List<String> {
      val seen = mutableListOf<String>()
      run(if (onGuest) null else ({ NativeDraftSheet() }), { GuestDraftSheet() }) { host, _ ->
        onNodeWithText("Discard").performSemanticsAction(SemanticsActions.OnClick)
        // No message of the guest's in between.
        onAllNodes(isRoot()).onFirst().performTouchInput { click(Offset(2f, 2f)) }
        settle(host)
        seen += seen()
        if (onGuest) {
          tapOutside(host)
          seen += seen()
        }
      }
      return seen
    }
    assertEquals(listOf("sheet: closed"), observe(onGuest = false), "native Compose")
    assertEquals(listOf("sheet: open, inside", "sheet: closed"), observe(onGuest = true), "the guest")
  }

  private companion object {
    const val PUMPS = 12
  }
}
