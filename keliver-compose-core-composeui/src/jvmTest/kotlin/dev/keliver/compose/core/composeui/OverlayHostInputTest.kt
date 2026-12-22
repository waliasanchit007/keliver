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
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.unit.dp
import dev.keliver.Modifier as KeliverModifier
import dev.keliver.compose.ui.Modifier as GuestModifier
import dev.keliver.compose.ui.draw.alpha
import dev.keliver.compose.material3overlays.composeui.ComposeUiKeliverComposeMaterial3OverlaysWidgetFactory
import dev.keliver.compose.material3pickers.composeui.ComposeUiKeliverComposeMaterial3PickersWidgetFactory
import dev.keliver.compose.remote.RemoteObjectWire
import dev.keliver.widget.Widget
import dev.keliver.widget.compose.HostInput
import dev.keliver.widget.compose.ProvideHostInput
import dev.keliver.widget.compose.observeHostInput
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertSame
import kotlin.test.assertTrue
import kotlinx.serialization.json.JsonObject

/**
 * NF5 B3b follow-up (docs/nf5-b2/DESIGN.md 3.4): the host sees a touch in a menu, a dialog and a sheet, from the finger's down to two
 * frames after the last one lifts, also when the window closes under the finger. The windows are the REAL generated renderers
 * (`DropdownMenu`, `ExposedDropdownMenu`, `AlertDialog`, `BasicAlertDialog`, `ModalBottomSheet`), put in the composition the way the guest's
 * widgets are: the renderer, its children, and a host with a [HostInput] (or none). The clock is the compose test's own frame clock.
 */
@OptIn(ExperimentalTestApi::class)
class OverlayHostInputTest {
  private val factory = ComposeUiKeliverComposeMaterial3OverlaysWidgetFactory()

  /** One state of a rig: the open window, what the host was told, and what the leaf in the window does on a down / an up. */
  private class Rig {
    var open by mutableStateOf(true)
    var closeOnDown = false
    var closeOnUp = false
    var dismissRequests = 0
    var downs = 0
    val changes = mutableListOf<Boolean>()
    lateinit var input: HostInput

    /** The guest's answer to a dismiss request (back, a tap outside, a drag of a sheet): the window is removed. */
    fun dismiss() {
      dismissRequests++
      open = false
    }
  }

  private class Window(val name: String, val make: (Rig, Widget<@Composable (Modifier) -> Unit>) -> Widget<@Composable (Modifier) -> Unit>)

  /** A plain child with a tag, that tells the rig about each down and up it sees (it consumes nothing). */
  private fun leaf(rig: Rig, tag: String, height: Int = 80): Widget<@Composable (Modifier) -> Unit> = object : Widget<@Composable (Modifier) -> Unit> {
    override val value: @Composable (Modifier) -> Unit = { m ->
      Box(
        m.size(80.dp, height.dp).testTag(tag).pointerInput(rig) {
          awaitPointerEventScope {
            while (true) {
              val e = awaitPointerEvent(PointerEventPass.Main)
              if (e.changes.any { it.pressed && !it.previousPressed }) rig.downs++
              if (e.changes.any { it.pressed && !it.previousPressed } && rig.closeOnDown) rig.open = false
              if (e.changes.all { !it.pressed } && e.changes.any { it.previousPressed } && rig.closeOnUp) rig.open = false
            }
          }
        },
      )
    }
    override var modifier: KeliverModifier = KeliverModifier
  }

  private val menu = Window("DropdownMenu") { rig, child ->
    factory.GenDropdownMenu1().also {
      it.expanded(true)
      it.onDismissRequest { rig.dismiss() }
      it.content.insert(0, child)
    }
  }

  private val exposed = Window("ExposedDropdownMenu") { rig, child ->
    val inner = factory.GenExposedDropdownMenuBoxScopeExposedDropdownMenu1().also {
      it.expanded(true)
      // The anchor box has no size here, so a menu as wide as its anchor would have no width to touch.
      it.matchAnchorWidth(false)
      it.onDismissRequest { rig.dismiss() }
      it.content.insert(0, child)
    }
    factory.GenExposedDropdownMenuBox1().also {
      it.expanded(true)
      it.onExpandedChange { }
      it.content.insert(0, inner)
    }
  }

  private val alert = Window("AlertDialog") { rig, child ->
    factory.GenAlertDialog1().also {
      it.onDismissRequest { rig.dismiss() }
      it.confirmButton.insert(0, child)
    }
  }

  private val basicAlert = Window("BasicAlertDialog") { rig, child ->
    factory.GenBasicAlertDialog1().also {
      it.onDismissRequest { rig.dismiss() }
      it.content.insert(0, child)
    }
  }

  private val pickers = ComposeUiKeliverComposeMaterial3PickersWidgetFactory()

  /** The picker dialogs match the same rule (an `onDismissRequest`): their slots are observed too. */
  private val datePicker = Window("DatePickerDialog") { rig, child ->
    pickers.GenDatePickerDialog1().also {
      it.onDismissRequest { rig.dismiss() }
      it.content.insert(0, child)
    }
  }

  private val timePicker = Window("TimePickerDialog") { rig, child ->
    pickers.GenTimePickerDialog1().also {
      it.onDismissRequest { rig.dismiss() }
      it.content.insert(0, child)
    }
  }

  private val sheet = Window("ModalBottomSheet") { rig, child ->
    factory.GenModalBottomSheet1().also {
      it.onDismissRequest { rig.dismiss() }
      it.sheetState(RemoteObjectWire(id = "sheet", type = 1, init = JsonObject(emptyMap()), observed = emptyList(), commands = emptyList()))
      it.content.insert(0, child)
    }
  }

  private fun ComposeUiTest.show(window: Window, rig: Rig, observed: Boolean = true, height: Int = 80) {
    mainClock.autoAdvance = false
    val widget = window.make(rig, leaf(rig, "win", height))
    setContent {
      MaterialTheme(lightColorScheme()) {
        val body: @Composable () -> Unit = { Box(Modifier.fillMaxSize()) { if (rig.open) widget.value(Modifier) } }
        if (observed) {
          ProvideHostInput(onChange = { rig.changes += it }) { host ->
            rig.input = host
            body()
          }
        } else {
          body()
        }
      }
    }
    // The sheet slides in over about 300 ms of the test clock.
    frames(40)
    assertEquals(1, onAllNodesWithTag("win").fetchSemanticsNodes().size, "${window.name} is open with its child")
  }

  private fun ComposeUiTest.frames(n: Int) = repeat(n) { mainClock.advanceTimeByFrame() }

  private fun win(): String = "win"

  private fun ComposeUiTest.touch(): SemanticsNodeInteraction = onNodeWithTag(win())

  // -- the scenarios, each against one window -------------------------------------------------------------------------------

  private fun everyScenario(window: Window) {
    aTouch(window)
    aDrag(window)
    theWindowClosesUnderTheFinger(window)
    theWindowIsDismissedByTheTouchItself(window)
    theWindowIsDismissedByTheTapItEnds(window)
    theGuestDismissesWithTheFingerDown(window)
    theGuestClosesTheWindow(window)
  }

  private fun aTouch(window: Window) = runComposeUiTest {
    val rig = Rig()
    show(window, rig)
    assertEquals(emptyList(), rig.changes, "${window.name}: nothing before the touch")
    touch().performTouchInput { down(center) }
    frames(1)
    assertTrue(rig.input.active, "${window.name}: a touch in the window is user input (the child saw ${rig.downs} downs)")
    touch().performTouchInput { up() }
    assertTrue(rig.input.active, "${window.name}: the up's own frame still reads active")
    frames(1)
    assertTrue(rig.input.active, "${window.name}: and the next")
    frames(4)
    assertFalse(rig.input.active, "${window.name}: two frames after the lift it is idle")
    assertEquals(listOf(true, false), rig.changes, "${window.name}: one true and one false")
  }

  private fun aDrag(window: Window) = runComposeUiTest {
    val rig = Rig()
    show(window, rig)
    touch().performTouchInput { down(center) }
    frames(1)
    repeat(20) { touch().performTouchInput { moveBy(Offset(0f, 2f)) } }
    frames(1)
    assertEquals(listOf(true), rig.changes, "${window.name}: one change for the down, none for twenty moves")
    touch().performTouchInput { up() }
    // A sheet dragged goes on moving after the lift (it settles): its own motion is part of the answer, so wait for it to rest.
    frames(150)
    assertEquals(listOf(true, false), rig.changes, "${window.name}: a drag is one touch; ${rig.changes}")
  }

  /** The window is removed while the finger is down on it (a tap outside, a sheet dragged away, the guest's answer to the down itself). */
  private fun theWindowClosesUnderTheFinger(window: Window) = runComposeUiTest {
    val rig = Rig()
    show(window, rig)
    touch().performTouchInput { down(center) }
    frames(1)
    assertTrue(rig.input.active)
    rig.open = false
    frames(1)
    assertEquals(0, onAllNodesWithTag(win()).fetchSemanticsNodes().size, "${window.name} is gone")
    frames(6)
    assertFalse(rig.input.active, "${window.name}: the window left with the finger down: the touch is over, 'active' does not stick")
    assertEquals(listOf(true, false), rig.changes)
  }

  private fun theWindowIsDismissedByTheTouchItself(window: Window) = runComposeUiTest {
    // At the down (the guest closes it as the finger lands) and at the up (a tap that dismisses).
    val atDown = Rig().also { it.closeOnDown = true }
    show(window, atDown)
    touch().performTouchInput { down(center) }
    frames(7)
    assertFalse(atDown.open, "${window.name}: closed by the down")
    assertFalse(atDown.input.active, "${window.name}: closed at the down: idle two frames later")
    assertEquals(listOf(true, false), atDown.changes)
  }

  private fun theWindowIsDismissedByTheTapItEnds(window: Window) = runComposeUiTest {
    val atUp = Rig().also { it.closeOnUp = true }
    show(window, atUp)
    touch().performTouchInput { down(center) }
    frames(1)
    touch().performTouchInput { up() }
    frames(7)
    assertFalse(atUp.open, "${window.name}: closed by the up")
    assertFalse(atUp.input.active, "${window.name}: closed at the up: idle two frames later")
    assertEquals(listOf(true, false), atUp.changes)
  }

  private fun theGuestDismissesWithTheFingerDown(window: Window) = runComposeUiTest {
    val rig = Rig()
    show(window, rig)
    touch().performTouchInput { down(center) }
    frames(1)
    assertTrue(rig.input.active)
    // Back (or a tap outside): the window's `onDismissRequest` reaches the guest, which removes the window with the finger still down.
    // THE KEY ITSELF IS NOT TESTED HERE: on this JVM engine Escape does not reach a popup's key handling (checked with a focused
    // child, and sent to each of the two roots: no window asked for a dismissal), so the request is the guest's own call, made
    // once, and the rig counts it. Back on a phone is part of the A12 check.
    rig.dismiss()
    assertEquals(1, rig.dismissRequests)
    frames(2)
    assertFalse(rig.open, "${window.name}: the guest's answer to the request removed it")
    frames(7)
    assertFalse(rig.input.active, "${window.name}: dismissed with a finger down: idle after the window is gone")
    assertEquals(listOf(true, false), rig.changes)
  }

  private fun theGuestClosesTheWindow(window: Window) = runComposeUiTest {
    // No finger: the guest's own close is no user input, and a window that is open and untouched is idle.
    val rig = Rig()
    show(window, rig)
    frames(3)
    rig.open = false
    frames(6)
    assertEquals(emptyList(), rig.changes, "${window.name}: nothing was touched, nothing is sent")
    // And a touch that finished before the guest closes it ends on its own.
    val second = Rig()
    show(window, second)
    touch().performTouchInput {
      down(center)
      up()
    }
    frames(1)
    second.open = false
    frames(6)
    assertEquals(listOf(true, false), second.changes, "${window.name}: ${second.changes}")
  }

  @Test fun dropdownMenu() = everyScenario(menu)

  @Test fun exposedDropdownMenu() = everyScenario(exposed)

  @Test fun alertDialog() = everyScenario(alert)

  @Test fun basicAlertDialog() = everyScenario(basicAlert)

  @Test fun modalBottomSheet() = everyScenario(sheet)

  @Test fun datePickerDialog() = everyScenario(datePicker)

  @Test fun timePickerDialog() = everyScenario(timePicker)

  // -- the window's own motion: a sheet's drag from its handle, a menu's own scroll ----------------------------------------

  /** A sheet dragged: the finger's lift does not end the answer while the sheet still moves (it settles back, or leaves). */
  @Test fun aSheetDragIsUserInputWhileTheSheetMoves() = runComposeUiTest {
    val rig = Rig()
    show(sheet, rig)
    val startY = touch().fetchSemanticsNode().positionInRoot
    touch().performTouchInput { down(center) }
    frames(1)
    repeat(6) { touch().performTouchInput { moveBy(Offset(0f, 20f)) } }
    frames(1)
    assertTrue(rig.input.active, "the finger is down on the sheet")
    assertTrue(touch().fetchSemanticsNode().positionInRoot != startY, "the sheet follows the finger")
    touch().performTouchInput { up() }
    // Past the two frames the lift itself holds the answer: only the sheet's own motion can still be reading active.
    frames(3)
    assertTrue(rig.input.active, "${rig.changes}: the sheet moves on after the lift (it settles): still active")
    frames(120)
    assertFalse(rig.input.active, "the sheet came to rest: idle")
    assertEquals(listOf(true, false), rig.changes, "one active period, ${rig.changes}")
  }

  /** The sheet's own first slide in is not the user's: nothing was sent before a touch (the scenarios above assert it for every window). */
  @Test fun aSheetOpeningByItselfIsNotUserInput() = runComposeUiTest {
    val rig = Rig()
    show(sheet, rig)
    frames(20)
    assertEquals(emptyList(), rig.changes)
  }

  /** A menu taller than the screen scrolls by its own `scrollState`; its fling is a scroll in progress after the finger lifted. */
  @Test fun aMenuFlingIsUserInputWhileItScrolls() {
    for (w in listOf(menu, exposed)) {
      runComposeUiTest {
        val rig = Rig()
        show(w, rig, height = 3000)
        touch().performTouchInput { down(center) }
        frames(1)
        repeat(10) { touch().performTouchInput { moveBy(Offset(0f, -30f)) } }
        touch().performTouchInput { up() }
        frames(3)
        assertTrue(rig.input.active, "${w.name}: the menu's fling runs after the lift: still active (${rig.changes})")
        frames(200)
        assertFalse(rig.input.active, "${w.name}: the fling ended: idle")
        assertEquals(listOf(true, false), rig.changes, "${w.name}: ${rig.changes}")
      }
    }
  }

  /** The guest changes the modifier of a child while the finger is down on it: the same node goes on, and the touch ends once. */
  @Test fun aModifierChangeInTheMiddleOfATouchDoesNotEndIt() = runComposeUiTest {
    mainClock.autoAdvance = false
    val rig = Rig()
    val child = leaf(rig, "win")
    val dialog = factory.GenBasicAlertDialog1().also {
      it.onDismissRequest { rig.dismiss() }
      it.content.insert(0, child)
    }
    setContent {
      MaterialTheme(lightColorScheme()) {
        ProvideHostInput(onChange = { rig.changes += it }) { host ->
          rig.input = host
          Box(Modifier.fillMaxSize()) { dialog.value(Modifier) }
        }
      }
    }
    frames(10)
    touch().performTouchInput { down(center) }
    frames(1)
    assertEquals(listOf(true), rig.changes)
    child.modifier = GuestModifier.alpha(0.5f)
    dialog.content.onModifierUpdated(0, child)
    frames(8)
    assertTrue(rig.input.active, "the touch is still down after the change (its observer was not restarted): ${rig.changes}")
    assertEquals(listOf(true), rig.changes, "no end, no second start")
    touch().performTouchInput { up() }
    frames(6)
    assertEquals(listOf(true, false), rig.changes, "the touch ends once")
  }

  // -- more than one window, a text field, no observer ---------------------------------------------------------------------

  /** A menu opened over a dialog: two windows with an observer each, ONE touch (the menu is the top window and takes the finger). */
  private fun ComposeUiTest.twoWindows(top: Rig, low: Rig) {
    mainClock.autoAdvance = false
    val menuWidget = menu.make(top, leaf(top, "menu"))
    val dialogWidget = basicAlert.make(low, leaf(low, "dialog"))
    setContent {
      MaterialTheme(lightColorScheme()) {
        ProvideHostInput(onChange = { top.changes += it }) { host ->
          top.input = host
          Box(Modifier.fillMaxSize()) {
            if (low.open) dialogWidget.value(Modifier)
            if (top.open) menuWidget.value(Modifier)
          }
        }
      }
    }
    frames(40)
  }

  @Test fun twoWindowsOpenAreOneTouchAndTheLowerOnesClosingDoesNotEndIt() {
    runComposeUiTest {
      val top = Rig()
      val low = Rig()
      twoWindows(top, low)
      onNodeWithTag("menu").performTouchInput { down(center) }
      frames(1)
      assertEquals(listOf(true), top.changes, "two windows, one touch")
      low.open = false // the dialog under the menu closes while the finger is on the menu
      frames(6)
      assertTrue(top.input.active, "the finger is still down on the menu")
      assertEquals(listOf(true), top.changes)
      onNodeWithTag("menu").performTouchInput { up() }
      frames(6)
      assertEquals(listOf(true, false), top.changes)
    }
    runComposeUiTest {
      val top = Rig()
      val low = Rig()
      twoWindows(top, low)
      onNodeWithTag("menu").performTouchInput { down(center) }
      frames(1)
      // The menu's item closes both (the guest's answer to a selection), under the finger.
      top.open = false
      low.open = false
      frames(7)
      assertEquals(listOf(true, false), top.changes, "both windows left under the finger: the touch is over")
      assertFalse(top.input.active)
    }
  }

  @Test fun aTextFieldInADialogIsTouchedLikeAnyOther() = runComposeUiTest {
    mainClock.autoAdvance = false
    val rig = Rig()
    val field = object : Widget<@Composable (Modifier) -> Unit> {
      override val value: @Composable (Modifier) -> Unit = { m ->
        var text by mutableStateOf("")
        BasicTextField(text, { text = it }, m.size(120.dp, 40.dp).testTag("field"))
      }
      override var modifier: KeliverModifier = KeliverModifier
    }
    val widget = basicAlert.make(rig, field)
    setContent {
      MaterialTheme(lightColorScheme()) {
        ProvideHostInput(onChange = { rig.changes += it }) { host ->
          rig.input = host
          Box(Modifier.fillMaxSize()) { widget.value(Modifier) }
        }
      }
    }
    frames(6)
    onNodeWithTag("field").performTouchInput { down(center) }
    frames(1)
    assertTrue(rig.input.active, "a touch on a text field in a dialog")
    onNodeWithTag("field").performTouchInput { up() }
    frames(6)
    assertEquals(listOf(true, false), rig.changes)
  }

  @Test fun withoutAHostInputTheModifierComesBackUnchanged() {
    val same: Modifier = Modifier
    assertSame(same, same.observeHostInput(null, "a child"), "no HostInput: not even a node is added")
    val padded = Modifier.size(1.dp)
    assertSame(padded, padded.observeHostInput(null, "a child"))
  }

  @Test fun withoutAnObserverTheWindowsAreTheSameAndNothingIsSent() {
    for (w in listOf(menu, exposed, alert, basicAlert, sheet)) {
      var withBounds: String? = null
      var withoutBounds: String? = null
      runComposeUiTest {
        show(w, Rig(), observed = true)
        withBounds = onNodeWithTag("win").fetchSemanticsNode().boundsInRoot.toString()
      }
      val bare = Rig()
      runComposeUiTest {
        show(w, bare, observed = false)
        withoutBounds = onNodeWithTag("win").fetchSemanticsNode().boundsInRoot.toString()
        touch().performTouchInput {
          down(center)
          up()
        }
        frames(6)
      }
      assertEquals(withBounds, withoutBounds, "${w.name}: the measured tree is the same with and without the observer")
      assertEquals(emptyList(), bare.changes, "${w.name}: nothing is sent where the host has no observer")
    }
  }
}
