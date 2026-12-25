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
@file:OptIn(ExperimentalTestApi::class, ExperimentalMaterial3Api::class, ExperimentalKeliverHostFeaturesApi::class, KeliverGeneratedApi::class)

package dev.keliver.compose.core.composeui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusManager
import androidx.compose.ui.hapticfeedback.HapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.SoftwareKeyboardController
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextInputSelection
import androidx.compose.ui.test.requestFocus
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupProperties
import androidx.navigationevent.DirectNavigationEventInput
import androidx.navigationevent.compose.LocalNavigationEventDispatcherOwner
import dev.keliver.compose.BackHandler as GuestBackHandler
import dev.keliver.compose.ExperimentalKeliverHostFeaturesApi
import dev.keliver.compose.KeliverHostFeatures
import dev.keliver.compose.LocalHostFeatures
import dev.keliver.compose.foundation.clickable as guestClickable
import dev.keliver.compose.foundation.layout.Column as GuestColumn
import dev.keliver.compose.foundation.text.KeyboardActions as GuestKeyboardActions
import dev.keliver.compose.foundation.text.KeyboardOptions as GuestKeyboardOptions
import dev.keliver.compose.material3.AlertDialog as GuestAlertDialog
import dev.keliver.compose.material3.DropdownMenu as GuestDropdownMenu
import dev.keliver.compose.material3.ModalBottomSheet as GuestModalBottomSheet
import dev.keliver.compose.material3.Text as GuestText
import dev.keliver.compose.material3.TextField as GuestTextField
import dev.keliver.compose.ui.Modifier as GuestModifier
import dev.keliver.compose.ui.focus.FocusDirection as GuestFocusDirection
import dev.keliver.compose.ui.focus.FocusManager as GuestFocusManager
import dev.keliver.compose.ui.hapticfeedback.HapticFeedbackType as GuestHapticFeedbackType
import dev.keliver.compose.ui.platform.LocalFocusManager as GuestLocalFocusManager
import dev.keliver.compose.ui.platform.LocalHapticFeedback as GuestLocalHapticFeedback
import dev.keliver.compose.ui.platform.LocalSoftwareKeyboardController as GuestLocalKeyboard
import dev.keliver.compose.ui.text.input.ImeAction as GuestImeAction
import dev.keliver.compose.ui.text.input.TextFieldValue as GuestTextFieldValue
import dev.keliver.compose.ui.window.Dialog as GuestDialog
import dev.keliver.compose.ui.window.Popup as GuestPopup
import dev.keliver.compose.ui.window.PopupProperties as GuestPopupProperties
import dev.keliver.compose.wire.KeliverGeneratedApi
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * Text fields inside a window (design §55), against native Compose. A window has its own focus and its own keyboard controller, so the
 * locals read inside it are the window's: `onNext = { focusManager.moveFocus(…) }` in a dialog moves the dialog's focus. And back inside it.
 */
class WindowFieldsTest {
  private class Case(
    val name: String,
    val native: @Composable (content: @Composable () -> Unit) -> Unit,
    val guest: @Composable (content: @Composable () -> Unit) -> Unit,
  )

  private val cases = listOf(
    Case("Dialog", { c -> Dialog({}, DialogProperties()) { c() } }, { c -> GuestDialog({}) { c() } }),
    Case(
      "Popup",
      { c -> Popup(properties = PopupProperties(focusable = true)) { c() } },
      { c -> GuestPopup(properties = GuestPopupProperties(focusable = true)) { c() } },
    ),
    Case("AlertDialog", { c -> AlertDialog({}, confirmButton = {}, text = c) }, { c -> GuestAlertDialog({}, confirmButton = {}, text = c) }),
    Case("ModalBottomSheet", { c -> ModalBottomSheet({}) { c() } }, { c -> GuestModalBottomSheet({}) { c() } }),
    Case("DropdownMenu", { c -> DropdownMenu(true, {}) { c() } }, { c -> GuestDropdownMenu(true, {}) { c() } }),
  )

  /** The screen's own keyboard controller: a command of a window's content must not come here. */
  private class Keyboard : SoftwareKeyboardController {
    val calls = mutableListOf<String>()
    override fun show() {
      calls += "show"
    }

    override fun hide() {
      calls += "hide"
    }
  }

  private fun ComposeUiTest.sync(host: GuestOnHost?) = repeat(6) {
    Snapshot.sendApplyNotifications()
    host?.pump()
    waitForIdle()
  }

  private fun ComposeUiTest.focused(): List<String> = onAllNodes(isFocused()).fetchSemanticsNodes(atLeastOneRootRequired = false)
    .map { it.config.getOrNull(SemanticsProperties.EditableText)?.text ?: "?" }

  /** What is focused after each step, and what reached the screen's keyboard controller. */
  private fun steps(host: GuestOnHost?, screen: @Composable () -> Unit): List<String> {
    val log = mutableListOf<String>()
    val keyboard = Keyboard()
    runComposeUiTest {
      setContent {
        CompositionLocalProvider(LocalSoftwareKeyboardController provides keyboard) {
          CorpusTheme { Box(Modifier.fillMaxSize()) { screen() } }
        }
      }
      sync(host)
      onNodeWithText("w1").requestFocus()
      sync(host)
      log += "start ${focused()}"
      onNodeWithText("w1").performImeAction()
      sync(host)
      log += "next ${focused()}"
      onNodeWithText("clear the screen").performClick()
      sync(host)
      log += "the screen's ${focused()}"
      onNodeWithText("clear").performClick()
      sync(host)
      log += "clear ${focused()}"
      keyboard.calls.clear()
      onNodeWithText("hide").performClick()
      sync(host)
      log += "keyboard ${keyboard.calls}"
      onNodeWithText("hide the screen's").performClick()
      sync(host)
      log += "keyboard ${keyboard.calls}"
    }
    return log
  }

  @Composable
  private fun NativeInside(screen: FocusManager, screenKeyboard: SoftwareKeyboardController?) {
    val manager = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current
    Column {
      TextField(
        "w1",
        {},
        singleLine = true,
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
        keyboardActions = KeyboardActions(onNext = { manager.moveFocus(FocusDirection.Next) }),
      )
      TextField("w2", {}, singleLine = true)
      Text("clear", Modifier.clickable { manager.clearFocus() })
      Text("clear the screen", Modifier.clickable { screen.clearFocus() })
      Text("hide", Modifier.clickable { keyboard?.hide() })
      Text("hide the screen's", Modifier.clickable { screenKeyboard?.hide() })
    }
  }

  @Composable
  private fun GuestInside(screen: GuestFocusManager, hideTheScreens: () -> Unit) {
    val manager = GuestLocalFocusManager.current
    val keyboard = GuestLocalKeyboard.current
    GuestColumn {
      GuestTextField(
        "w1",
        {},
        singleLine = true,
        keyboardOptions = GuestKeyboardOptions(imeAction = GuestImeAction.Next),
        keyboardActions = GuestKeyboardActions(onNext = { manager.moveFocus(GuestFocusDirection.Next) }),
      )
      GuestTextField("w2", {}, singleLine = true)
      GuestText("clear", GuestModifier.guestClickable { manager.clearFocus() })
      GuestText("clear the screen", GuestModifier.guestClickable { screen.clearFocus() })
      GuestText("hide", GuestModifier.guestClickable { keyboard?.hide() })
      GuestText("hide the screen's", GuestModifier.guestClickable { hideTheScreens() })
    }
  }

  private fun native(case: Case, windowFirst: Boolean) = steps(null) {
    val manager = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current
    if (windowFirst) case.native { NativeInside(manager, keyboard) }
    Column {
      TextField("s1", {}, singleLine = true)
      TextField("s2", {}, singleLine = true)
    }
    if (!windowFirst) case.native { NativeInside(manager, keyboard) }
  }

  private fun guest(case: Case, windowFirst: Boolean): List<String> {
    val host = guestOnHost {
      CompositionLocalProvider(LocalHostFeatures provides setOf(KeliverHostFeatures.FOCUS_1)) {
        val manager = GuestLocalFocusManager.current
        val keyboard = GuestLocalKeyboard.current
        if (windowFirst) case.guest { GuestInside(manager) { keyboard?.hide() } }
        GuestColumn {
          GuestTextField("s1", {}, singleLine = true)
          GuestTextField("s2", {}, singleLine = true)
        }
        if (!windowFirst) case.guest { GuestInside(manager) { keyboard?.hide() } }
      }
    }
    return steps(host) { host.root.Render(null) }.also { host.close() }
  }

  @Test fun theFocusAndTheKeyboardOfAWindowAreItsOwn() {
    for (case in cases) {
      for (windowFirst in listOf(false, true)) {
        val native = native(case, windowFirst)
        val what = "${case.name}, ${if (windowFirst) "before" else "after"} the screen's widgets"
        assertEquals("next [w2]", native[1], "$what: native Compose, the control: $native")
        assertEquals("keyboard []", native[4], "$what: native Compose, the control: $native")
        assertEquals(native, guest(case, windowFirst), what)
      }
    }
  }

  /** The widget that carries a screen's commands must be one the host has: the content of a closed menu is composed by the guest only. */
  @Test fun aClosedMenuBeforeTheScreensWidgetsKeepsNoCommand() {
    val felt = mutableListOf<HapticFeedbackType>()
    val haptics = object : HapticFeedback {
      override fun performHapticFeedback(hapticFeedbackType: HapticFeedbackType) {
        felt += hapticFeedbackType
      }
    }
    val host = guestOnHost {
      val guestHaptics = GuestLocalHapticFeedback.current
      GuestDropdownMenu(expanded = false, onDismissRequest = {}) { GuestText("in the menu") }
      GuestText("tap", GuestModifier.guestClickable { guestHaptics.performHapticFeedback(GuestHapticFeedbackType.Confirm) })
    }
    runComposeUiTest {
      setContent {
        CompositionLocalProvider(LocalHapticFeedback provides haptics) { CorpusTheme { Box(Modifier.fillMaxSize()) { host.root.Render(null) } } }
      }
      sync(host)
      onNodeWithText("tap").performClick()
      sync(host)
    }
    host.close()
    assertEquals(listOf(HapticFeedbackType.Confirm), felt)
  }

  /** A link opened as its dialog closes, from a guest whose only widgets are the dialog's: the command is the screen's, and is not lost. */
  @Test fun aCommandSentAsTheWindowClosesStillRuns() {
    val felt = mutableListOf<HapticFeedbackType>()
    val haptics = object : HapticFeedback {
      override fun performHapticFeedback(hapticFeedbackType: HapticFeedbackType) {
        felt += hapticFeedbackType
      }
    }
    val host = guestOnHost {
      var open by remember { mutableStateOf(true) }
      if (open) {
        GuestDialog({}) {
          val inside = GuestLocalHapticFeedback.current
          val manager = GuestLocalFocusManager.current
          GuestText(
            "close",
            GuestModifier.guestClickable {
              manager.clearFocus()
              inside.performHapticFeedback(GuestHapticFeedbackType.Confirm)
              open = false
            },
          )
        }
      } else {
        GuestText("closed")
      }
    }
    runComposeUiTest {
      setContent {
        CompositionLocalProvider(LocalHapticFeedback provides haptics) { CorpusTheme { Box(Modifier.fillMaxSize()) { host.root.Render(null) } } }
      }
      sync(host)
      onNodeWithText("close").performClick()
      sync(host)
      onNodeWithText("closed").assertExists()
    }
    host.close()
    assertEquals(listOf(HapticFeedbackType.Confirm), felt)
  }

  /**
   * A `BackHandler` in a dialog, over a text field: it reads the text and the caret the user left, the field keeps both, and with the
   * handler gone back is the dialog's. The screen's own handler gets nothing.
   */
  @Test fun aHandlerInAWindowOverATextField() {
    val log = mutableListOf<String>()
    val host = guestOnHost {
      GuestBackHandler { log += "screen" }
      var open by remember { mutableStateOf(true) }
      var value by remember { mutableStateOf(GuestTextFieldValue("")) }
      if (open) {
        GuestDialog({
          log += "dismiss ${value.text}"
          open = false
        }) {
          var editing by remember { mutableStateOf(true) }
          GuestTextField(value, { value = it })
          GuestBackHandler(editing) {
            log += "back ${value.text} ${value.selection.start}"
            editing = false
          }
        }
      }
    }
    runComposeUiTest {
      val back = DirectNavigationEventInput()
      setContent {
        val dispatcher = checkNotNull(LocalNavigationEventDispatcherOwner.current).navigationEventDispatcher
        DisposableEffect(dispatcher) {
          dispatcher.addInput(back)
          onDispose { dispatcher.removeInput(back) }
        }
        CorpusTheme { Box(Modifier.fillMaxSize()) { host.root.Render(null) } }
      }
      sync(host)
      val field = onNode(androidx.compose.ui.test.hasSetTextAction())
      field.performTextInput("hello")
      sync(host)
      field.performTextInputSelection(TextRange(2))
      sync(host)
      runOnIdle { back.backCompleted() }
      sync(host)
      field.performTextInput("X")
      sync(host)
      onNodeWithText("heXllo").assertExists()
      runOnIdle { back.backCompleted() }
      sync(host)
      field.assertDoesNotExist()
    }
    host.close()
    assertEquals(listOf("back hello 2", "dismiss heXllo"), log)
  }
}
