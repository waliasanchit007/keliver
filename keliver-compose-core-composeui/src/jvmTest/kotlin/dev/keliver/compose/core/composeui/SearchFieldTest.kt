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
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextInput
import dev.keliver.compose.core.composeui.windows.guest.ColouredSearch as GuestColouredSearch
import dev.keliver.compose.core.composeui.windows.guest.PlainSearch as GuestPlainSearch
import dev.keliver.compose.core.composeui.windows.guest.SearchPanel as GuestSearchPanel
import dev.keliver.compose.core.composeui.windows.guest.ShortCode as GuestShortCode
import dev.keliver.compose.core.composeui.windows.native.ColouredSearch as NativeColouredSearch
import dev.keliver.compose.core.composeui.windows.native.PlainSearch as NativePlainSearch
import dev.keliver.compose.core.composeui.windows.native.SearchPanel as NativeSearchPanel
import dev.keliver.compose.core.composeui.windows.native.ShortCode as NativeShortCode
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

/** Design §58: `SearchBarDefaults.InputField` and the colours of a search bar, one source on both sides. */
@OptIn(ExperimentalTestApi::class)
class SearchFieldTest {
  private fun pair(index: Int, name: String, native: @Composable () -> Unit, guest: @Composable () -> Unit) =
    renderPair(index, CorpusEntry(name, native), CorpusEntry(name, guest), artifacts = "searchField")

  @Test fun oneSourceDrawsWhatNativeComposeDraws() {
    val pairs = listOf(
      Triple("closed", @Composable { NativeSearchPanel() }, @Composable { GuestSearchPanel() }),
      Triple("open", @Composable { NativeSearchPanel(open = true) }, @Composable { GuestSearchPanel(open = true) }),
      Triple("coloured", @Composable { NativeColouredSearch() }, @Composable { GuestColouredSearch() }),
      Triple("docked", @Composable { NativePlainSearch() }, @Composable { GuestPlainSearch() }),
      Triple("disabled", @Composable { NativePlainSearch(enabled = false) }, @Composable { GuestPlainSearch(enabled = false) }),
      Triple("a field alone", @Composable { NativeShortCode() }, @Composable { GuestShortCode() }),
    )
    for ((i, p) in pairs.withIndex()) {
      val o = pair(i, p.first, p.second, p.third)
      assertTrue(o.drew, "${p.first} draws something")
      assertEquals(0, o.pixels, "${p.first}: pixels that differ")
      assertEquals(o.nativeSemantics, o.guestSemantics, "${p.first}: semantics")
      assertTrue("OnImeAction" in o.nativeSemantics || p.first == "disabled", "${p.first}: the field is described: ${o.nativeSemantics}")
    }
  }

  /** The control: colours lost on the way are seen. */
  @Test fun lostColoursAreSeen() {
    val o = pair(10, "lost colours", { NativeColouredSearch() }, { GuestPlainSearch() })
    assertNotEquals(0, o.pixels, "a search bar that lost its colours")
  }

  @Test fun aSearchIsTypedAndSent() {
    fun observe(onGuest: Boolean): List<String> {
      val heard = mutableListOf<String>()
      runOneSource(onGuest, { NativeSearchPanel { heard += it } }, { GuestSearchPanel { heard += it } }) {
        val field = test.onNode(hasSetTextAction())
        field.performSemanticsAction(SemanticsActions.RequestFocus)
        settle()
        field.performTextInput("in")
        settle()
        field.performTextInput("box")
        settle()
        test.onNode(hasSetTextAction()).performImeAction()
        settle()
        heard += "shown " + test.onNode(hasSetTextAction()).fetchSemanticsNode().config[SemanticsProperties.EditableText].text
      }
      return heard
    }

    val expected = listOf("expanded true", "query in", "query inbox", "search inbox", "shown inbox")
    assertEquals(expected, observe(onGuest = false), "native Compose")
    assertEquals(expected, observe(onGuest = true), "the guest")
  }

  /** An owner that changes what was typed (capitals, four letters at most) gets its own text into the field, and typing goes on from there. */
  @Test fun theOwnersTextWins() {
    fun observe(onGuest: Boolean): List<String> {
      val seen = mutableListOf<String>()
      runOneSource(onGuest, { NativeShortCode { seen += it } }, { GuestShortCode { seen += it } }) {
        val field = test.onNode(hasSetTextAction())
        for (typed in listOf("ab", "cd", "e")) {
          field.performTextInput(typed)
          settle()
          seen += "shown " + field.fetchSemanticsNode().config[SemanticsProperties.EditableText].text
        }
        field.performImeAction()
        settle()
      }
      return seen
    }

    val expected = listOf("AB", "shown AB", "ABCD", "shown ABCD", "ABCD", "shown ABCD", "search ABCD")
    // Compose's own field, whose owner refused a letter, says the text the owner already has once more when the keyboard closes. The guest
    // is not told what it knows.
    assertEquals(expected + "ABCD", observe(onGuest = false), "native Compose")
    assertEquals(expected, observe(onGuest = true), "the guest")
  }

  /** Two keys pressed before the guest has answered the first: neither is lost. */
  @Test fun fastTypingIsKept() {
    val heard = mutableListOf<String>()
    runOneSource(onGuest = true, { NativeSearchPanel() }, { GuestSearchPanel { heard += it } }) {
      val field = test.onNode(hasSetTextAction())
      field.performTextInput("a")
      field.performTextInput("b")
      field.performTextInput("c")
      settle()
      assertEquals("abc", field.fetchSemanticsNode().config[SemanticsProperties.EditableText].text)
    }
    assertEquals("query abc", heard.last { it.startsWith("query") })
  }
}
