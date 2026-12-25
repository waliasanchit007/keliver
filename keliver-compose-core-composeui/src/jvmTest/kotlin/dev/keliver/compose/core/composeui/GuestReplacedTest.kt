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
@file:OptIn(ExperimentalTestApi::class, dev.keliver.compose.material3.ExperimentalMaterial3Api::class)

package dev.keliver.compose.core.composeui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.unit.dp
import dev.keliver.compose.foundation.layout.Column as GuestColumn
import dev.keliver.compose.foundation.layout.height as guestHeight
import dev.keliver.compose.foundation.layout.size as guestSize
import dev.keliver.compose.foundation.pager.HorizontalPager
import dev.keliver.compose.foundation.pager.rememberPagerState
import dev.keliver.compose.foundation.rememberScrollState
import dev.keliver.compose.foundation.text.BasicTextField
import dev.keliver.compose.foundation.text.input.rememberTextFieldState
import dev.keliver.compose.foundation.verticalScroll
import dev.keliver.compose.material3.DatePicker
import dev.keliver.compose.material3.ModalBottomSheet
import dev.keliver.compose.material3.SecureTextField
import dev.keliver.compose.material3.SheetValue
import dev.keliver.compose.material3.SnackbarDuration
import dev.keliver.compose.material3.SnackbarHost
import dev.keliver.compose.material3.SnackbarHostState
import dev.keliver.compose.material3.SnackbarVisuals
import dev.keliver.compose.material3.Text
import dev.keliver.compose.material3.TextButton
import dev.keliver.compose.material3.rememberDatePickerState
import dev.keliver.compose.material3.rememberModalBottomSheetState
import dev.keliver.compose.remote.RemoteObject
import dev.keliver.compose.ui.Modifier as GuestModifier
import dev.keliver.compose.ui.platform.testTag
import dev.keliver.compose.ui.unit.dp as guestDp
import dev.keliver.widget.compose.ComposeWidgetChildren
import dev.keliver.widget.compose.LocalRootObjects
import dev.keliver.widget.compose.RootObjects
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * Design §32.1: every guest numbers its states from `r1`. A guest that takes the place of another in one batch (an update in place) gets
 * nothing of the one before: not its state, not what its commands came to, not a text typed in it.
 */
class GuestReplacedTest {
  private val container = ComposeWidgetChildren()
  private val hosts = mutableListOf<GuestOnHost>()

  @AfterTest fun closeGuests() {
    hosts.forEach { it.close() }
    hosts.clear()
  }

  /** [content] as the guest on screen, in the place of the one before, whose session has ended. */
  private fun ComposeUiTest.show(tap: EventTap? = null, content: @Composable () -> Unit): GuestOnHost {
    hosts.lastOrNull()?.close()
    newGuest()
    val host = guestOnHost(tap = tap, into = container, content = content).also { hosts += it }
    settle(host)
    return host
  }

  /** A new Zipline guest loads the classes again, so it counts from one; in this test all guests share them. */
  private fun newGuest() = listOf("counter", "commands").forEach { name ->
    RemoteObject::class.java.getDeclaredField(name).apply { isAccessible = true }.setInt(null, 0)
  }

  private fun ComposeUiTest.settle(host: GuestOnHost) {
    fun sync() = repeat(6) {
      Snapshot.sendApplyNotifications()
      waitForIdle()
      host.pump()
    }
    sync()
    mainClock.advanceTimeBy(SETTLE_MILLIS + 100)
    sync()
    waitForIdle()
  }

  private fun ComposeUiTest.root() = setContent { MaterialTheme { Box(Modifier.size(400.dp, 700.dp)) { container.Render() } } }

  @Composable
  private fun OldPager() {
    val pager = rememberPagerState { 6 }
    LaunchedEffect(Unit) { pager.scrollToPage(3) }
    HorizontalPager(pager, GuestModifier.guestSize(200.guestDp, 200.guestDp)) { Text("old $it") }
  }

  @Test fun aStateOfTheSameClassStartsWhereTheNewGuestSays() = runComposeUiTest {
    root()
    show { OldPager() }
    onNodeWithText("old 3").assertIsDisplayed()
    var page = -1
    show {
      val pager = rememberPagerState(initialPage = 1) { 3 }
      page = pager.currentPage
      HorizontalPager(pager, GuestModifier.guestSize(200.guestDp, 200.guestDp)) { Text("new $it") }
    }
    onNodeWithText("new 1").assertIsDisplayed()
    assertEquals(1, page)
  }

  /** `PagerState` is class 1 of the core group, `DatePickerState` class 1 of the pickers. */
  @Test fun aStateOfAnotherClassWithTheSameTag() = runComposeUiTest {
    root()
    show { OldPager() }
    var day: Long? = null
    show {
      val date = rememberDatePickerState(initialSelectedDateMillis = 1_681_257_600_000L)
      day = date.selectedDateMillis
      DatePicker(date)
    }
    assertEquals(1_681_257_600_000L, day)
    assertTrue(onAllNodes(hasText("April", substring = true)).fetchSemanticsNodes().isNotEmpty())
    show { OldPager() }
    onNodeWithText("old 3").assertIsDisplayed()
  }

  @Test fun aTypedPasswordIsNotTheNextGuests() = runComposeUiTest {
    root()
    var old = ""
    show {
      val text = rememberTextFieldState()
      old = text.text.toString()
      SecureTextField(text, GuestModifier.testTag("field"))
    }.let { host ->
      onNodeWithTag("field").performTextReplacement("hunter2")
      settle(host)
    }
    assertEquals("hunter2", old)
    var new = "?"
    show {
      val text = rememberTextFieldState()
      new = text.text.toString()
      BasicTextField(text, GuestModifier.guestSize(200.guestDp, 40.guestDp).testTag("field"))
    }
    assertEquals("", new, "what the new guest reads")
    assertEquals("", onNodeWithTag("field").fetchSemanticsNode().config.getOrNull(SemanticsProperties.EditableText)?.text, "what is drawn")
  }

  /** The old guest's first command has run and its answer has not arrived: the new guest's first command is another one. */
  @Test fun anAnswerThatWasOnItsWayIsNotTheNewGuests() = runComposeUiTest {
    root()
    val tap = EventTap()
    var go by mutableStateOf(false)
    val old = show(tap) {
      val pager = rememberPagerState { 6 }
      LaunchedEffect(go) { if (go) pager.scrollToPage(3) }
      HorizontalPager(pager, GuestModifier.guestSize(200.guestDp, 200.guestDp)) { Text("old $it") }
    }
    onNodeWithText("old 0").assertIsDisplayed()
    tap.hold = true
    go = true
    settle(old)
    assertTrue(tap.queued > 0, "the answer waits")
    var done = false
    show {
      val pager = rememberPagerState { 6 }
      LaunchedEffect(Unit) {
        pager.scrollToPage(2)
        done = true
      }
      HorizontalPager(pager, GuestModifier.guestSize(200.guestDp, 200.guestDp)) { Text("new $it") }
    }
    assertTrue(done)
    onNodeWithText("new 2").assertIsDisplayed()
  }

  @Test fun aScrollPositionIsNotTheNextGuests() = runComposeUiTest {
    root()
    var at = -1

    @Composable
    fun Rows(name: String, to: Int) {
      val scroll = rememberScrollState()
      LaunchedEffect(Unit) { if (to > 0) scroll.scrollTo(to) }
      at = scroll.value
      GuestColumn(GuestModifier.guestSize(100.guestDp, 200.guestDp).verticalScroll(scroll).testTag(name)) {
        repeat(10) { Text("$name $it", GuestModifier.guestHeight(60.guestDp)) }
      }
    }
    show { Rows("old", to = 120) }
    assertEquals(120, at)
    show { Rows("new", to = 0) }
    assertEquals(0, at)
    onNodeWithText("new 0").assertIsDisplayed()
  }

  /** Design §58: the old guest's answer for `Hidden` is no. The new guest's sheet has no question: it closes, and the old one is not told. */
  @Test fun whatTheOldGuestAnsweredAheadIsNotTheNewGuests() = runComposeUiTest {
    root()
    var asked = 0
    val tapOutside = { onAllNodes(isRoot()).onFirst().performTouchInput { click(Offset(2f, 2f)) } }

    @Composable
    fun Sheet(name: String, veto: Boolean, onDismiss: () -> Unit) {
      var refused by remember { mutableStateOf(false) }
      if (refused) asked++
      val sheet = rememberModalBottomSheetState(
        confirmValueChange = { value ->
          if (veto && value == SheetValue.Hidden) refused = true
          !(veto && value == SheetValue.Hidden)
        },
      )
      ModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheet) { Text(name) }
    }
    var closed = ""
    val old = show { Sheet("old sheet", veto = true) { closed += "old" } }
    tapOutside()
    settle(old)
    onNodeWithText("old sheet").assertExists()
    assertEquals("" to true, closed to (asked > 0), "the old guest refuses, and hears it")
    val before = asked
    val new = show { Sheet("new sheet", veto = false) { closed += "new" } }
    onNodeWithText("new sheet").assertExists()
    tapOutside()
    settle(new)
    assertEquals("new" to before, closed to asked)
  }

  private class Own(val item: String) : SnackbarVisuals {
    override val message = item
    override val actionLabel: String? = null
    override val withDismissAction = false
    override val duration = SnackbarDuration.Indefinite
  }

  /** Every guest names its own messages from one: the old guest's first message is not the new guest's first one, on show or answered. */
  @Test fun aSnackbarIsNotTheNextGuests() = runComposeUiTest {
    root()
    var shown: String? = null
    var result: String? = null
    var go by mutableStateOf(false)

    @Composable
    fun Messages(name: String, atOnce: Boolean) {
      val messages = remember { SnackbarHostState() }
      shown = (messages.currentSnackbarData?.visuals as? Own)?.item
      LaunchedEffect(go) { if (atOnce || go) result = messages.showSnackbar(Own(name)).name }
      SnackbarHost(messages) { data ->
        GuestColumn {
          Text("${(data.visuals as Own).item} message")
          TextButton(onClick = { data.dismiss() }) { Text("$name: Fine") }
        }
      }
    }
    show { Messages("old", atOnce = true) }
    onNodeWithText("old message").assertExists()
    assertEquals("old", shown)
    val new = show { Messages("new", atOnce = false) }
    assertEquals(null to null, shown to result, "the new guest has no message yet")
    onNodeWithText("old message").assertDoesNotExist()
    go = true
    settle(new)
    onNodeWithText("new message").assertExists()
    assertEquals("new" to null, shown to result)
    onNodeWithText("new: Fine").performClick()
    settle(new)
    assertEquals(null to "Dismissed", shown to result)
  }

  /** An app's own widget may show a guest inside another guest's screen. */
  @Test fun aGuestInsideAnotherGuestsRootHasItsOwnStates() = runComposeUiTest {
    val inner = ComposeWidgetChildren()
    setContent {
      MaterialTheme {
        CompositionLocalProvider(LocalRootObjects provides remember { RootObjects() }) {
          androidx.compose.foundation.layout.Column {
            Box(Modifier.size(200.dp)) { container.Render() }
            Box(Modifier.size(200.dp)) { inner.Render() }
          }
        }
      }
    }
    show { OldPager() }
    newGuest()
    val second = guestOnHost(into = inner) {
      val pager = rememberPagerState(initialPage = 1) { 3 }
      HorizontalPager(pager, GuestModifier.guestSize(200.guestDp, 200.guestDp)) { Text("inner $it") }
    }.also { hosts += it }
    settle(second)
    onNodeWithText("old 3").assertIsDisplayed()
    onNodeWithText("inner 1").assertIsDisplayed()
  }
}
