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

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.unit.dp
import dev.keliver.Modifier as KeliverModifier
import dev.keliver.compose.ExperimentalKeliverHostFeaturesApi
import dev.keliver.compose.KeliverHostFeatures
import dev.keliver.compose.LocalHostFeatures
import dev.keliver.compose.core.compose.ExtraRetained
import dev.keliver.compose.core.compose.ExtraRetainedEntry
import dev.keliver.compose.foundation.focusable as guestFocusable
import dev.keliver.compose.foundation.layout.Box as GuestBox
import dev.keliver.compose.foundation.layout.fillMaxSize as guestFillMaxSize
import dev.keliver.compose.foundation.layout.size as guestSize
import dev.keliver.compose.material3.AlertDialog as GuestAlertDialog
import dev.keliver.compose.material3.DropdownMenu as GuestDropdownMenu
import dev.keliver.compose.material3.ModalBottomSheet as GuestModalBottomSheet
import dev.keliver.compose.material3.PlainTooltip
import dev.keliver.compose.material3.Text as GuestText
import dev.keliver.compose.material3.TooltipBox as GuestTooltipBox
import dev.keliver.compose.material3.TooltipDefaults as GuestTooltipDefaults
import dev.keliver.compose.material3.rememberTooltipState as guestTooltipState
import dev.keliver.compose.material3overlays.composeui.ComposeUiKeliverComposeMaterial3OverlaysWidgetFactory
import dev.keliver.compose.material3pickers.composeui.ComposeUiKeliverComposeMaterial3PickersWidgetFactory
import dev.keliver.compose.remote.RemoteObjectWire
import dev.keliver.compose.ui.Modifier as GuestModifier
import dev.keliver.compose.ui.focus.FocusRequester as GuestFocusRequester
import dev.keliver.compose.ui.focus.focusRequester as guestFocusRequester
import dev.keliver.compose.ui.focus.onFocusChanged as guestOnFocusChanged
import dev.keliver.compose.ui.unit.dp as guestDp
import dev.keliver.compose.ui.window.Dialog as GuestDialog
import dev.keliver.compose.ui.window.Popup as GuestPopup
import dev.keliver.nav.ExperimentalKeliverNavApi
import dev.keliver.nav.KeliverNavHostFrame
import dev.keliver.nav.KeliverNavRetainedStack
import dev.keliver.nav.KeliverNavRetention
import dev.keliver.widget.KeliverFrameWidgetApi
import dev.keliver.widget.Widget
import dev.keliver.widget.compose.LocalContentShown
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlinx.serialization.json.JsonObject

/**
 * A window is a root of its own, over everything, so "not placed" and "not drawn" do not hide it: a window of a screen the user does not see
 * is not open, asks the guest for nothing, and is back, with what it held, when the screen is shown (`GeneratedWindow`). Every generated
 * window, against each of the three ways a screen is there without being shown.
 */
@OptIn(ExperimentalTestApi::class, ExperimentalKeliverNavApi::class, ExperimentalKeliverHostFeaturesApi::class, KeliverFrameWidgetApi::class)
class HiddenWindowsTest {
  private val core = ComposeUiKeliverComposeCoreWidgetFactory()
  private val overlays = ComposeUiKeliverComposeMaterial3OverlaysWidgetFactory()
  private val pickers = ComposeUiKeliverComposeMaterial3PickersWidgetFactory()

  private class Rig {
    var notShown by mutableStateOf(true)
    var dismissRequests = 0
  }

  private class Window(val name: String, val make: (Rig, Widget<@Composable (Modifier) -> Unit>) -> Widget<@Composable (Modifier) -> Unit>)

  /** What the window holds: a count in the host's saved state, as a list's position or a field's text is. */
  private fun counter(): Widget<@Composable (Modifier) -> Unit> = object : Widget<@Composable (Modifier) -> Unit> {
    override val value: @Composable (Modifier) -> Unit = { m ->
      var n by rememberSaveable { mutableIntStateOf(0) }
      Box(m.size(120.dp, 60.dp).clickable { n++ }) { BasicText("count $n") }
    }
    override var modifier: KeliverModifier = KeliverModifier
  }

  private fun state(id: String, type: Int) =
    RemoteObjectWire(id = id, type = type, init = JsonObject(emptyMap()), observed = emptyList(), commands = emptyList())

  private val windows = listOf(
    Window("Dialog") { rig, child ->
      core.GenDialog1().also {
        it.onDismissRequest { rig.dismissRequests++ }
        it.content.insert(0, child)
      }
    },
    Window("Popup") { rig, child ->
      core.GenPopup1().also {
        it.onDismissRequest { rig.dismissRequests++ }
        it.content.insert(0, child)
      }
    },
    Window("AlertDialog") { rig, child ->
      overlays.GenAlertDialog1().also {
        it.onDismissRequest { rig.dismissRequests++ }
        it.confirmButton.insert(0, child)
      }
    },
    Window("BasicAlertDialog") { rig, child ->
      overlays.GenBasicAlertDialog1().also {
        it.onDismissRequest { rig.dismissRequests++ }
        it.content.insert(0, child)
      }
    },
    Window("ModalBottomSheet") { rig, child ->
      overlays.GenModalBottomSheet1().also {
        it.onDismissRequest { rig.dismissRequests++ }
        it.sheetState(state("sheet", 1))
        it.content.insert(0, child)
      }
    },
    Window("DropdownMenu") { rig, child ->
      overlays.GenDropdownMenu1().also {
        it.expanded(true)
        it.onDismissRequest { rig.dismissRequests++ }
        it.content.insert(0, child)
      }
    },
    Window("ExposedDropdownMenu") { rig, child ->
      val inner = overlays.GenExposedDropdownMenuBoxScopeExposedDropdownMenu1().also {
        it.expanded(true)
        it.matchAnchorWidth(false)
        it.onDismissRequest { rig.dismissRequests++ }
        it.content.insert(0, child)
      }
      overlays.GenExposedDropdownMenuBox1().also {
        it.expanded(true)
        it.onExpandedChange { }
        it.content.insert(0, inner)
      }
    },
    Window("DatePickerDialog") { rig, child ->
      pickers.GenDatePickerDialog1().also {
        it.onDismissRequest { rig.dismissRequests++ }
        it.content.insert(0, child)
      }
    },
    Window("TimePickerDialog") { rig, child ->
      pickers.GenTimePickerDialog1().also {
        it.onDismissRequest { rig.dismissRequests++ }
        it.content.insert(0, child)
      }
    },
  )

  private fun ComposeUiTest.settle() = repeat(4) {
    Snapshot.sendApplyNotifications()
    waitForIdle()
  }

  private fun everyWindow(why: String, screen: @Composable (notShown: Boolean, content: @Composable () -> Unit) -> Unit) {
    for (window in windows) {
      runComposeUiTest {
        val rig = Rig()
        val widget = window.make(rig, counter())
        val what = "${window.name}, $why"
        setContent {
          CorpusTheme { Box(Modifier.fillMaxSize()) { screen(rig.notShown) { widget.value(Modifier) } } }
        }
        settle()
        assertEquals(0, onAllNodesWithText("count 0").fetchSemanticsNodes().size, "$what: not open")
        rig.notShown = false
        settle()
        assertEquals(1, onAllNodesWithText("count 0").fetchSemanticsNodes().size, "$what: open once the screen is shown")
        onNodeWithText("count 0").performClick()
        settle()
        onNodeWithText("count 1").performClick()
        settle()
        assertEquals(1, onAllNodesWithText("count 2").fetchSemanticsNodes().size, "$what: it takes taps")
        rig.notShown = true
        settle()
        assertEquals(0, onAllNodesWithText("count 2").fetchSemanticsNodes().size, "$what: closed with its screen")
        rig.notShown = false
        settle()
        assertEquals(1, onAllNodesWithText("count 2").fetchSemanticsNodes().size, "$what: back with what it held")
        assertEquals(0, rig.dismissRequests, "$what: the guest is asked nothing")
      }
    }
  }

  @Test fun noWindowOverAHiddenOrPreparedEntry() = everyWindow("a hidden entry") { notShown, content ->
    CompositionLocalProvider(LocalRetainedHidden provides notShown, content = content)
  }

  @Test fun noWindowOverACachedFrame() = everyWindow("under a cached frame") { notShown, content ->
    CompositionLocalProvider(LocalContentShown provides !notShown, content = content)
  }

  @Test fun noWindowOverAnInertShell() = everyWindow("an inert shell") { notShown, content ->
    CompositionLocalProvider(LocalRetainedInert provides notShown, content = content)
  }

  /** A tooltip box draws its anchor in place, which stays; only its tooltip is a window. */
  @Test fun aTooltipClosesAndItsAnchorStays() = runComposeUiTest {
    val rig = Rig()
    val host = guestOnHost {
      GuestTooltipBox(
        positionProvider = GuestTooltipDefaults.rememberPlainTooltipPositionProvider(),
        tooltip = { PlainTooltip { GuestText("tip") } },
        state = guestTooltipState(initialIsVisible = true, isPersistent = true),
      ) { GuestText("anchor") }
    }
    setContent {
      CorpusTheme {
        Box(Modifier.fillMaxSize()) { CompositionLocalProvider(LocalRetainedHidden provides rig.notShown) { host.root.Render(null) } }
      }
    }
    settle()
    onAllNodesWithText("anchor").assertCountEquals(1)
    onAllNodesWithText("tip").assertCountEquals(0)
    rig.notShown = false
    settle()
    onAllNodesWithText("tip").assertCountEquals(1)
    rig.notShown = true
    settle()
    onAllNodesWithText("tip").assertCountEquals(0)
    onAllNodesWithText("anchor").assertCountEquals(1)
    host.close()
  }

  // -- the whole way: a guest's screens in keliver-nav's retained stack ------------------------------------------------------

  private object HostFrame : KeliverNavHostFrame {
    @Composable
    override fun HostStack(backHandled: Int, onBack: (entryId: String) -> Unit, content: @Composable () -> Unit) {
      ExtraRetained(backHandled = backHandled, onBack = onBack, modifier = GuestModifier.guestFillMaxSize()) { content() }
    }

    @Composable
    override fun HostEntry(entryId: String, hostBack: Boolean, content: @Composable () -> Unit) {
      ExtraRetainedEntry(key = entryId, hostBack = hostBack, modifier = GuestModifier.guestFillMaxSize()) { content() }
    }

    @Composable
    override fun Stack(content: @Composable () -> Unit) = HostStack(0, {}, content)

    @Composable
    override fun Entry(visible: Boolean, content: @Composable () -> Unit) = HostEntry("", false, content)
  }

  private fun theListsWindowLeavesWithTheList(name: String, window: @Composable (onDismiss: () -> Unit) -> Unit) = runComposeUiTest {
    var keys by mutableStateOf(listOf("list"))
    var dismissed = 0
    val host = guestOnHost {
      KeliverNavRetainedStack(keys, KeliverNavRetention(HostFrame)) { key ->
        GuestBox {
          GuestText("$key screen")
          if (key == "list") window { dismissed++ }
        }
      }
    }
    fun sync() = repeat(4) {
      Snapshot.sendApplyNotifications()
      host.pump()
      waitForIdle()
    }
    setContent { CorpusTheme { host.root.Render(null) } }
    sync()
    assertEquals(1, onAllNodesWithText("in the window").fetchSemanticsNodes().size, "$name is open over the list")
    keys = listOf("list", "detail")
    sync()
    onNodeWithText("detail screen").assertExists()
    assertEquals(0, onAllNodesWithText("in the window").fetchSemanticsNodes().size, "$name does not stay over the detail")
    keys = listOf("list")
    sync()
    assertEquals(1, onAllNodesWithText("in the window").fetchSemanticsNodes().size, "$name is back with the list")
    assertEquals(0, dismissed, "$name: the guest was not asked to dismiss it")
    host.close()
  }

  @Test fun aRetainedScreensWindowsLeaveAndComeBackWithIt() {
    theListsWindowLeavesWithTheList("Dialog") { onDismiss -> GuestDialog(onDismissRequest = onDismiss) { GuestText("in the window") } }
    theListsWindowLeavesWithTheList("Popup") { onDismiss -> GuestPopup(onDismissRequest = onDismiss) { GuestText("in the window") } }
    theListsWindowLeavesWithTheList("AlertDialog") { onDismiss ->
      GuestAlertDialog(onDismissRequest = onDismiss, confirmButton = { GuestText("in the window") })
    }
    theListsWindowLeavesWithTheList("DropdownMenu") { onDismiss ->
      GuestDropdownMenu(expanded = true, onDismissRequest = onDismiss) { GuestText("in the window") }
    }
    theListsWindowLeavesWithTheList("ModalBottomSheet") { onDismiss -> GuestModalBottomSheet(onDismissRequest = onDismiss) { GuestText("in the window") } }
    theListsWindowLeavesWithTheList("Dialog in a Dialog") { onDismiss ->
      GuestDialog(onDismissRequest = onDismiss) {
        GuestText("under it")
        GuestDialog(onDismissRequest = onDismiss) { GuestText("in the window") }
      }
    }
  }

  /** The request waits with the window it is for: it is made when the window is there again, once, and never on the screen above. */
  @Test fun aFocusRequestIntoAHiddenScreensDialogWaits() = focusRequestIntoADialog(hidden = true)

  /** The control of the one above: the same request while the dialog's screen is shown. */
  @Test fun aFocusRequestIntoAShownScreensDialog() = focusRequestIntoADialog(hidden = false)

  private fun focusRequestIntoADialog(hidden: Boolean) = runComposeUiTest {
    var keys by mutableStateOf(listOf("list"))
    val field = GuestFocusRequester()
    val focus = mutableListOf<Boolean>()
    val host = guestOnHost {
      CompositionLocalProvider(LocalHostFeatures provides setOf(KeliverHostFeatures.FOCUS_1)) {
        KeliverNavRetainedStack(keys, KeliverNavRetention(HostFrame)) { key ->
          GuestText("$key screen")
          if (key == "list") {
            GuestDialog(onDismissRequest = {}) {
              GuestBox(GuestModifier.guestSize(20.guestDp).guestFocusRequester(field).guestOnFocusChanged { focus += it.isFocused }.guestFocusable())
            }
          }
        }
      }
    }
    fun sync() = repeat(5) {
      Snapshot.sendApplyNotifications()
      host.pump()
      waitForIdle()
    }
    setContent { CorpusTheme { host.root.Render(null) } }
    sync()
    if (hidden) {
      keys = listOf("list", "detail")
      sync()
      onNodeWithText("detail screen").assertExists()
    }
    runOnIdle { field.requestFocus() }
    sync()
    if (hidden) {
      assertEquals(false, true in focus, "its dialog is not open")
      keys = listOf("list")
      sync()
    }
    assertEquals(true, focus.last(), "focused once the dialog is there: $focus")
    assertEquals(1, focus.count { it }, "once: $focus")
    host.close()
  }
}
