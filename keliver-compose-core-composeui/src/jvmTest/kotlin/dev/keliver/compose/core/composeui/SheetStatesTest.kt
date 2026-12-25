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

import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.SheetValue as NativeSheetValue
import androidx.compose.runtime.Composable
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipe
import dev.keliver.compose.core.composeui.windows.guest.LockedSheet as GuestLockedSheet
import dev.keliver.compose.core.composeui.windows.guest.SheetByButtons as GuestSheetByButtons
import dev.keliver.compose.core.composeui.windows.guest.SheetHiddenByMistake as GuestSheetHiddenByMistake
import dev.keliver.compose.core.composeui.windows.guest.SheetWithItsOwnState as GuestSheetWithItsOwnState
import dev.keliver.compose.core.composeui.windows.native.LockedSheet as NativeLockedSheet
import dev.keliver.compose.core.composeui.windows.native.SheetByButtons as NativeSheetByButtons
import dev.keliver.compose.core.composeui.windows.native.SheetWithItsOwnState as NativeSheetWithItsOwnState
import dev.keliver.compose.material3.SheetValue as GuestSheetValue
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

/** Design §58: `BottomSheetScaffold`'s `scaffoldState` with the state functions of a standard sheet, one source on both sides. */
@OptIn(ExperimentalTestApi::class, ExperimentalMaterial3Api::class)
class SheetStatesTest {
  private fun pair(index: Int, name: String, native: @Composable () -> Unit, guest: @Composable () -> Unit) =
    renderPair(index, CorpusEntry(name, native), CorpusEntry(name, guest), artifacts = "sheetStates")

  @Test fun oneSourceDrawsWhatNativeComposeDraws() {
    val pairs = listOf(
      Triple("at its peek", @Composable { NativeSheetByButtons() }, @Composable { GuestSheetByButtons() }),
      Triple("open", @Composable { NativeSheetByButtons(NativeSheetValue.Expanded) }, @Composable { GuestSheetByButtons(GuestSheetValue.Expanded) }),
      Triple("hidden", @Composable { NativeSheetByButtons(NativeSheetValue.Hidden) }, @Composable { GuestSheetByButtons(GuestSheetValue.Hidden) }),
      Triple("its own", @Composable { NativeSheetWithItsOwnState() }, @Composable { GuestSheetWithItsOwnState() }),
    )
    for ((i, p) in pairs.withIndex()) {
      val o = pair(i, p.first, p.second, p.third)
      assertTrue(o.drew, "${p.first} draws something")
      assertEquals(0, o.pixels, "${p.first}: pixels that differ")
      assertEquals(o.nativeSemantics, o.guestSemantics, "${p.first}: semantics")
      assertTrue("sheet: " in o.nativeSemantics, "${p.first}: the screen is described: ${o.nativeSemantics}")
    }
  }

  /** The control: a sheet that starts elsewhere than the app says is seen. */
  @Test fun aLostStartIsSeen() {
    val o = pair(10, "lost start", { NativeSheetByButtons(NativeSheetValue.Expanded) }, { GuestSheetByButtons() })
    assertNotEquals(0, o.pixels, "a sheet that starts at its peek")
  }

  /** Every step is a call from a coroutine of the screen's; after each, both sides say the same and describe the same screen. */
  @Test fun theScreenMovesItsSheet() {
    val (native, guest) = bothSides({ NativeSheetByButtons() }, { GuestSheetByButtons() }) {
      val seen = mutableListOf<Pair<String, String>>()
      fun look(step: String) {
        val says = test.onNode(hasText("sheet: ", substring = true)).fetchSemanticsNode().config[SemanticsProperties.Text]
        val answer = test.onNode(hasText("answer: ", substring = true)).fetchSemanticsNode().config[SemanticsProperties.Text]
        seen += "$step: ${says.single().text}; ${answer.single().text}" to semantics()
      }
      look("start")
      press("Open")
      look("opened")
      press("Fold")
      look("folded")
      press("Hide")
      look("hidden")
      press("Open")
      look("opened again")
      press("Save")
      look("saved")
      press("Undo")
      look("undone")
      seen
    }
    val expected = listOf(
      "start: sheet: PartiallyExpanded, visible: true, going to PartiallyExpanded; answer: none",
      "opened: sheet: Expanded, visible: true, going to Expanded; answer: none",
      "folded: sheet: PartiallyExpanded, visible: true, going to PartiallyExpanded; answer: none",
      "hidden: sheet: Hidden, visible: false, going to Hidden; answer: none",
      "opened again: sheet: Expanded, visible: true, going to Expanded; answer: none",
      "saved: sheet: Hidden, visible: false, going to Hidden; answer: none",
      "undone: sheet: Hidden, visible: false, going to Hidden; answer: ActionPerformed",
    )
    assertEquals(expected, native.map { it.first }, "native Compose")
    assertEquals(expected, guest.map { it.first }, "the guest")
    for ((n, g) in native zip guest) assertEquals(n.second, g.second, "${n.first}: semantics")
    assertTrue("Undo" in native.single { it.first.startsWith("saved") }.second, "the message is described")
  }

  private fun OneSourceRun.place(): String =
    test.onNode(hasText("sheet: ", substring = true)).fetchSemanticsNode().config[SemanticsProperties.Text].single().text

  /** `confirmValueChange` of a sheet that is part of its screen: a finger cannot fold it while the app refuses, and can after. */
  @Test fun aLockedSheetStaysOpenUnderAFinger() {
    val (native, guest) = bothSides({ NativeLockedSheet() }, { GuestLockedSheet() }) {
      fun pullDown(): Pair<String, String> {
        test.onNodeWithText("inside").performTouchInput { swipe(topCenter + Offset(0f, 5f), topCenter + Offset(0f, 145f), 100) }
        settle()
        return place() to semantics()
      }
      val locked = pullDown()
      press("Unlock")
      listOf(locked, pullDown())
    }
    val expected = listOf("sheet: Expanded", "sheet: PartiallyExpanded")
    assertEquals(expected, native.map { it.first }, "native Compose")
    assertEquals(expected, guest.map { it.first }, "the guest")
    assertEquals(native.map { it.second }, guest.map { it.second }, "semantics")
  }

  /**
   * Compose throws for a sheet that starts hidden with `skipHiddenState = true`; a released host must not, and makes one that can be
   * hidden. It stays that one wherever the sheet goes: a new state would be a new position.
   */
  @Test fun aSheetHiddenByMistakeKeepsItsPlace() = runOneSource(true, {}, { GuestSheetHiddenByMistake() }) {
    assertEquals("sheet: Hidden", place())
    press("Open")
    assertEquals("sheet: Expanded", place())
    press("Hide")
    assertEquals("sheet: Hidden", place())
    press("Open")
    assertEquals("sheet: Expanded", place())
  }
}
