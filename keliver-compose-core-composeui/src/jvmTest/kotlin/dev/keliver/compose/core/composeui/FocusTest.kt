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
@file:OptIn(ExperimentalTestApi::class, ExperimentalKeliverHostFeaturesApi::class, dev.keliver.compose.wire.KeliverGeneratedApi::class)

package dev.keliver.compose.core.composeui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column as HostColumn
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusManager
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsNotFocused
import androidx.compose.ui.test.isFocusable
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.unit.dp
import dev.keliver.compose.ExperimentalKeliverHostFeaturesApi
import dev.keliver.compose.KeliverHostFeatures
import dev.keliver.compose.LocalHostFeatures
import dev.keliver.compose.foundation.clickable
import dev.keliver.compose.foundation.focusable
import dev.keliver.compose.foundation.layout.Box as GuestBox
import dev.keliver.compose.foundation.layout.Column
import dev.keliver.compose.foundation.layout.size as guestSize
import dev.keliver.compose.material3.Text
import dev.keliver.compose.ui.focus.FocusDirection as GuestFocusDirection
import dev.keliver.compose.ui.focus.FocusRequester as GuestFocusRequester
import dev.keliver.compose.ui.focus.focusProperties as guestFocusProperties
import dev.keliver.compose.ui.focus.focusRequester as guestFocusRequester
import dev.keliver.compose.ui.focus.onFocusChanged as guestOnFocusChanged
import dev.keliver.compose.ui.platform.LocalFocusManager as GuestLocalFocusManager
import dev.keliver.compose.ui.unit.dp as guestDp
import java.io.ByteArrayOutputStream
import java.io.PrintStream
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * MS4-44: a focus round trip through the real protocol. The guest holds a `FocusRequester`; a click in
 * the guest sends `requestFocus`, the host runs it on its own requester (attached by `focusRequester`),
 * Compose moves the focus, and the new `FocusState` comes back to `onFocusChanged` in the guest.
 */
class FocusTest {
  private fun ComposeUiTest.sync(host: GuestOnHost) {
    repeat(5) {
      Snapshot.sendApplyNotifications()
      host.pump()
      waitForIdle()
    }
  }

  private fun ComposeUiTest.start(features: Set<String>, guest: @Composable () -> Unit): GuestOnHost {
    val host = guestOnHost { CompositionLocalProvider(LocalHostFeatures provides features) { guest() } }
    setContent { Box(Modifier.size(300.dp)) { host.root.Render(null) } }
    sync(host)
    return host
  }

  private val hosted = setOf(KeliverHostFeatures.FOCUS_1)

  @Suppress("ktlint:compose:mutable-params-check")
  @Composable
  private fun Panel(log: MutableList<String>) {
    val requester = remember { GuestFocusRequester() }
    var state by remember { mutableStateOf("idle") }
    val manager = GuestLocalFocusManager.current
    Column {
      GuestBox(
        dev.keliver.compose.ui.Modifier
          .guestSize(40.guestDp)
          .guestFocusRequester(requester)
          .guestOnFocusChanged {
            state = if (it.isCaptured) {
              "captured"
            } else if (it.isFocused) {
              "focused"
            } else {
              "idle"
            }
            log += state
          }
          .focusable(),
      )
      Text("state: $state")
      Text("go", modifier = dev.keliver.compose.ui.Modifier.clickable { requester.requestFocus() })
      Text(
        "capture",
        modifier = dev.keliver.compose.ui.Modifier.clickable {
          requester.requestFocus()
          requester.captureFocus()
        },
      )
      Text("free", modifier = dev.keliver.compose.ui.Modifier.clickable { requester.freeFocus() })
      Text("clear", modifier = dev.keliver.compose.ui.Modifier.clickable { manager.clearFocus() })
    }
  }

  @Test fun requestFocusFromTheGuestMovesTheHostsFocusAndTheStateComesBack() = runComposeUiTest {
    val log = mutableListOf<String>()
    val host = start(hosted) { Panel(log) }
    onNodeWithText("state: idle").assertExists()
    onAllNodes(isFocusable()).onFirst().assertIsNotFocused()

    onNodeWithText("go").performClick()
    sync(host)

    onNodeWithText("state: focused").assertExists()
    assertTrue("focused" in log, "$log")
    host.close()
  }

  @Test fun captureAndFreeFocusAreSentAndTheCapturedStateComesBack() = runComposeUiTest {
    val log = mutableListOf<String>()
    val host = start(hosted) { Panel(log) }
    onNodeWithText("capture").performClick()
    sync(host)
    onNodeWithText("state: captured").assertExists()
    onNodeWithText("free").performClick()
    sync(host)
    onNodeWithText("state: focused").assertExists()
    host.close()
  }

  @Test fun theGuestsFocusManagerClearsTheHostsFocus() = runComposeUiTest {
    val log = mutableListOf<String>()
    val host = start(hosted) { Panel(log) }
    onNodeWithText("go").performClick()
    sync(host)
    onNodeWithText("state: focused").assertExists()
    onNodeWithText("clear").performClick()
    sync(host)
    onNodeWithText("state: idle").assertExists()
    host.close()
  }

  @Test fun aSecondRequestAfterTheFirstWasAcknowledgedStillWorks() = runComposeUiTest {
    val log = mutableListOf<String>()
    val host = start(hosted) { Panel(log) }
    repeat(2) {
      onNodeWithText("go").performClick()
      sync(host)
      onNodeWithText("state: focused").assertExists()
      onNodeWithText("clear").performClick()
      sync(host)
      onNodeWithText("state: idle").assertExists()
    }
    assertEquals(listOf("idle", "focused", "idle", "focused", "idle").takeLast(4), log.takeLast(4), "$log")
    host.close()
  }

  @Test fun focusPropertiesCanFocusFalseKeepsTheElementOutOfFocus() = runComposeUiTest {
    val requester = GuestFocusRequester()
    var focused by mutableStateOf(false)
    val host = start(hosted) {
      Column {
        GuestBox(
          dev.keliver.compose.ui.Modifier
            .guestSize(40.guestDp)
            .guestFocusRequester(requester)
            .guestFocusProperties { canFocus = false }
            .guestOnFocusChanged { focused = it.isFocused }
            .focusable(),
        )
        Text("go", modifier = dev.keliver.compose.ui.Modifier.clickable { requester.requestFocus() })
      }
    }
    onNodeWithText("go").performClick()
    sync(host)
    assertTrue(!focused, "an element with canFocus = false did not take the focus")
    host.close()
  }

  @Test fun aHostWithoutTheFeatureDropsFocusCommandsAndDoesNotCrash() = runComposeUiTest {
    val log = mutableListOf<String>()
    val host = start(emptySet()) { Panel(log) }
    onNodeWithText("go").performClick()
    sync(host)
    onNodeWithText("state: idle").assertExists()
    assertTrue(log.isEmpty(), "$log")
    host.close()
  }

  private fun capture(block: () -> Unit): String {
    val old = System.out
    val buffer = ByteArrayOutputStream()
    System.setOut(PrintStream(buffer, true))
    try {
      block()
    } finally {
      System.setOut(old)
    }
    return buffer.toString()
  }

  private val guestModifier get() = dev.keliver.compose.ui.Modifier

  @Composable
  private fun Mini(tag: String) {
    val manager = GuestLocalFocusManager.current
    Column {
      Text("clear-$tag", modifier = guestModifier.clickable { manager.clearFocus() })
      Text("move-$tag", modifier = guestModifier.clickable { manager.moveFocus(GuestFocusDirection.Next) })
    }
  }

  /** A host manager that records what it is asked, then does it. */
  @Suppress("ktlint:compose:mutable-params-check")
  @Composable
  private fun Recording(log: MutableList<String>, content: @Composable () -> Unit) {
    val real = LocalFocusManager.current
    val recording = remember {
      object : FocusManager by real {
        override fun clearFocus(force: Boolean) {
          log += "clear"
          real.clearFocus(force)
        }

        override fun moveFocus(focusDirection: FocusDirection): Boolean {
          log += "move"
          return real.moveFocus(focusDirection)
        }
      }
    }
    CompositionLocalProvider(LocalFocusManager provides recording, content = content)
  }

  @Test fun eachCompositionOfAGuestHasItsOwnFocusManager() = runComposeUiTest {
    val log1 = mutableListOf<String>()
    val log2 = mutableListOf<String>()
    val h1 = guestOnHost { CompositionLocalProvider(LocalHostFeatures provides hosted) { Mini("1") } }
    val h2 = guestOnHost { CompositionLocalProvider(LocalHostFeatures provides hosted) { Mini("2") } }
    setContent {
      HostColumn {
        Recording(log1) { Box(Modifier.size(100.dp)) { h1.root.Render(null) } }
        Recording(log2) { Box(Modifier.size(100.dp)) { h2.root.Render(null) } }
      }
    }
    repeat(5) {
      Snapshot.sendApplyNotifications()
      h1.pump()
      h2.pump()
      waitForIdle()
    }
    fun syncBoth() = repeat(5) {
      Snapshot.sendApplyNotifications()
      h1.pump()
      h2.pump()
      waitForIdle()
    }
    onNodeWithText("clear-2").performClick()
    syncBoth()
    assertEquals(emptyList(), log1, "the first composition's host manager was asked by the second")
    assertEquals(listOf("clear"), log2)
    onNodeWithText("move-1").performClick()
    syncBoth()
    assertEquals(listOf("move"), log1)
    assertEquals(listOf("clear"), log2)
    h1.close()
    h2.close()
  }

  @Test fun aCommandQueuedForATargetThatLeftIsDroppedNotReplayed() = runComposeUiTest {
    val requester = GuestFocusRequester()
    var shown by mutableStateOf(true)
    val log = mutableListOf<String>()
    val host = start(hosted) {
      Column {
        if (shown) {
          GuestBox(
            dev.keliver.compose.ui.Modifier.guestSize(40.guestDp).guestFocusRequester(requester).guestOnFocusChanged { log += "focus:${it.isFocused}" }.focusable(),
          )
        }
        Text(
          "request-and-remove",
          modifier = dev.keliver.compose.ui.Modifier.clickable {
            requester.requestFocus()
            shown = false
          },
        )
        Text("show", modifier = dev.keliver.compose.ui.Modifier.clickable { shown = true })
      }
    }
    onNodeWithText("request-and-remove").performClick()
    sync(host)
    onNodeWithText("show").performClick()
    sync(host)
    assertTrue("focus:true" !in log, "the request replayed on the target that came back: $log")
    host.close()
  }

  @Test fun aRequestStaysPendingWhileOneRequesterStillHasATargetAndIsDroppedWhenTheLastLeaves() = runComposeUiTest {
    val requester = GuestFocusRequester()
    var firstShown by mutableStateOf(true)
    var secondShown by mutableStateOf(true)
    val log = mutableListOf<String>()
    val host = start(hosted) {
      Column {
        if (firstShown) {
          GuestBox(
            dev.keliver.compose.ui.Modifier.guestSize(40.guestDp).guestFocusRequester(requester).guestOnFocusChanged { log += "first:${it.isFocused}" }.focusable(),
          )
        }
        if (secondShown) {
          GuestBox(
            dev.keliver.compose.ui.Modifier.guestSize(40.guestDp).guestFocusRequester(requester).guestOnFocusChanged { log += "second:${it.isFocused}" }.focusable(),
          )
        }
        Text(
          "request-and-remove-first",
          modifier = dev.keliver.compose.ui.Modifier.clickable {
            requester.requestFocus()
            firstShown = false
          },
        )
        Text(
          "request-and-remove-all",
          modifier = dev.keliver.compose.ui.Modifier.clickable {
            requester.requestFocus()
            firstShown = false
            secondShown = false
          },
        )
        Text(
          "show",
          modifier = dev.keliver.compose.ui.Modifier.clickable {
            firstShown = true
            secondShown = true
          },
        )
      }
    }
    onNodeWithText("request-and-remove-first").performClick()
    sync(host)
    assertTrue("second:true" in log, "the request did not reach the target that stayed: $log")

    // Both targets leave with a request pending: it is dropped, so it does not run when they come back.
    onNodeWithText("show").performClick()
    sync(host)
    log.clear()
    onNodeWithText("request-and-remove-all").performClick()
    sync(host)
    onNodeWithText("show").performClick()
    sync(host)
    assertTrue("first:true" !in log && "second:true" !in log, "the request replayed after the last target left: $log")
    host.close()
  }

  /** The host's acknowledgement of a failed command (word `seq * 4 + 1`) reaches the guest as a failure, said once. */
  @Test fun aFailedAcknowledgementIsReportedOnceAndTheCommandLeavesTheWire() = runComposeUiTest {
    val requester = GuestFocusRequester()
    var events: ((Int) -> Unit)? = null
    val chain = dev.keliver.compose.ui.Modifier.guestFocusRequester(requester)
    lateinit var remote: dev.keliver.compose.remote.RemoteObject
    chain.forEach { if (it is dev.keliver.compose.internal.ModifierRemoteElement) remote = it.remote }
    val out = capture {
      val host = start(hosted) {
        events = dev.keliver.compose.internal.rememberModifierEvents(chain).events
        Column { Text("x") }
      }
      repeat(2) {
        requester.requestFocus()
        sync(host)
        val seq = remote.wire.commands.last().seq
        events!!(-1 - (seq * 4 + 1))
        events!!(0)
        sync(host)
        assertTrue(remote.wire.commands.none { it.seq == seq }, "the failed command left the wire")
      }
      host.close()
    }
    assertEquals(1, out.lines().count { "keliver: FocusRequester:" in it }, "reported once: $out")
  }

  @Test fun aRequestBeforeAnyWidgetCarriesTheRequesterIsReportedOnceNotThrown() {
    val requester = GuestFocusRequester()
    val out = capture {
      requester.requestFocus()
      requester.captureFocus()
    }
    assertEquals(1, out.lines().count { "keliver: FocusRequester:" in it }, out)
  }

  @Test fun aHostWithoutTheFeatureReportsALocalFocusManagerOnlyCompositionOnce() = runComposeUiTest {
    val out = capture {
      val host = start(emptySet()) { Mini("1") }
      onNodeWithText("clear-1").performClick()
      sync(host)
      host.close()
    }
    assertEquals(1, out.lines().count { "`LocalFocusManager` needs the host feature" in it }, out)
  }

  @Test fun moveFocusFollowsFocusPropertiesRequesterReferencesOnTheHost() = runComposeUiTest {
    val a = GuestFocusRequester()
    val c = GuestFocusRequester()
    val b = GuestFocusRequester()
    val log = mutableListOf<String>()
    var manager: dev.keliver.compose.ui.focus.FocusManager? = null
    // The commands are sent from the test, not by clicking a Text (a click takes the focus itself).
    val host = start(hosted) {
      manager = GuestLocalFocusManager.current
      Column {
        GuestBox(
          dev.keliver.compose.ui.Modifier.guestSize(20.guestDp).guestFocusRequester(a).guestFocusProperties { next = b }.focusable(),
        )
        GuestBox(
          dev.keliver.compose.ui.Modifier.guestSize(20.guestDp).guestFocusRequester(c).guestOnFocusChanged { if (it.isFocused) log += "c" }.focusable(),
        )
        GuestBox(
          dev.keliver.compose.ui.Modifier.guestSize(20.guestDp).guestFocusRequester(b).guestOnFocusChanged { if (it.isFocused) log += "b" }.focusable(),
        )
      }
    }
    a.requestFocus()
    sync(host)
    manager!!.moveFocus(GuestFocusDirection.Next)
    sync(host)
    assertEquals(listOf("b"), log, "next from a goes to b (the property), skipping c")
    host.close()
  }

  @Test fun saveAndRestoreFocusedChildRunOnTheHostsRequester() = runComposeUiTest {
    val container = GuestFocusRequester()
    val child = GuestFocusRequester()
    val log = mutableListOf<String>()
    val other = GuestFocusRequester()
    val host = start(hosted) {
      Column {
        GuestBox(
          dev.keliver.compose.ui.Modifier.guestSize(20.guestDp).guestFocusRequester(other).focusable(),
        )
        GuestBox(
          dev.keliver.compose.ui.Modifier.guestSize(60.guestDp).guestFocusRequester(container).focusable(),
          content = {
            GuestBox(
              dev.keliver.compose.ui.Modifier.guestSize(20.guestDp).guestFocusRequester(child).guestOnFocusChanged { log += "child:${it.isFocused}" }.focusable(),
            )
          },
        )
      }
    }
    child.requestFocus()
    sync(host)
    container.saveFocusedChild()
    sync(host)
    other.requestFocus()
    sync(host)
    assertEquals("child:false", log.last(), "$log")
    container.restoreFocusedChild()
    sync(host)
    assertEquals("child:true", log.last(), "restoreFocusedChild brought the saved child back: $log")
    host.close()
  }

  /** U76: `focusRequester` and `onFocusChanged` on a text field's own modifier, for the `String` and the value overload. */
  @Test fun aStringFieldsOwnModifierTakesTheFocusAndReportsIt() = theFieldsOwnModifier(value = false)

  @Test fun aValueFieldsOwnModifierTakesTheFocusAndReportsIt() = theFieldsOwnModifier(value = true)

  private fun theFieldsOwnModifier(value: Boolean) = runComposeUiTest {
    val requester = GuestFocusRequester()
    val log = mutableListOf<Boolean>()
    val host = start(hosted) {
      val modifier = dev.keliver.compose.ui.Modifier.guestFocusRequester(requester).guestOnFocusChanged { log += it.isFocused }
      Column {
        if (value) {
          dev.keliver.compose.foundation.text.BasicTextField(
            value = dev.keliver.compose.ui.text.input.TextFieldValue("v"),
            onValueChange = {},
            modifier = modifier,
          )
        } else {
          dev.keliver.compose.foundation.text.BasicTextField(value = "s", onValueChange = {}, modifier = modifier)
        }
        Text("go", modifier = dev.keliver.compose.ui.Modifier.clickable { requester.requestFocus() })
      }
    }
    onNodeWithText("go").performClick()
    sync(host)
    assertEquals(true, log.lastOrNull(), "value = $value: $log")
    host.close()
  }

  @Test fun directionsKeepComposesNumbers() {
    assertEquals(
      listOf(1, 2, 3, 4, 5, 6, 7, 8),
      listOf(
        GuestFocusDirection.Next,
        GuestFocusDirection.Previous,
        GuestFocusDirection.Left,
        GuestFocusDirection.Right,
        GuestFocusDirection.Up,
        GuestFocusDirection.Down,
        GuestFocusDirection.Enter,
        GuestFocusDirection.Exit,
      ).map { it.hashCode() },
    )
  }
}
