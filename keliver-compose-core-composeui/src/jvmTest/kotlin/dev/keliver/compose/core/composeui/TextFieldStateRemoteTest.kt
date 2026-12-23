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
@file:OptIn(ExperimentalTestApi::class, dev.keliver.compose.wire.KeliverGeneratedApi::class)

package dev.keliver.compose.core.composeui

import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.runtime.saveable.SaveableStateRegistry
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.unit.dp
import dev.keliver.compose.foundation.text.input.TextFieldState as GuestTextFieldState
import dev.keliver.compose.foundation.text.input.clearText
import dev.keliver.compose.foundation.text.input.placeCursorAtEnd
import dev.keliver.compose.foundation.text.input.rememberTextFieldState as guestTextFieldState
import dev.keliver.compose.foundation.text.input.selectAll
import dev.keliver.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import dev.keliver.compose.foundation.text.input.setTextAndSelectAll
import dev.keliver.compose.ui.text.TextRange
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * MS4-15: `TextFieldState`, a hand-written remote object on the G2 runtime: the proxy in
 * keliver-compose-values, the dispatcher and registry in `FoundationRemote.kt`. Its widget (`BasicTextField(state)`
 * in MS4-17's text fields) does not exist yet, so [fakeHost] plays the renderer, with a real `BasicTextField`
 * the test types into.
 */
class TextFieldStateRemoteTest {
  private class Run {
    lateinit var proxy: GuestTextFieldState
    var real: TextFieldState? = null
  }

  private fun ComposeUiTest.start(run: Run, registry: SaveableStateRegistry? = null) {
    fakeHost(
      registry = registry,
      make = { guestTextFieldState(initialText = "seed").also { run.proxy = it } },
      remoteOf = { it.remote },
      hostOf = { wire, report -> handWrittenRemoteHost(wire, report) },
      widget = { s ->
        s as TextFieldState
        run.real = s
        BasicTextField(s, Modifier.size(200.dp, 40.dp).testTag("field"))
      },
    )
  }

  private fun ComposeUiTest.idle() {
    repeat(3) {
      Snapshot.sendApplyNotifications()
      waitForIdle()
    }
  }

  private fun ComposeUiTest.until(what: String, done: () -> Boolean) {
    repeat(300) {
      if (done()) return
      idle()
    }
    assertTrue(done(), what)
  }

  @Test fun whatTheUserTypesReachesTheGuest() = runComposeUiTest {
    val run = Run()
    start(run)
    idle()
    assertEquals("seed", run.proxy.text, "before the host's first report the field reads the factory's text")
    assertEquals("seed", run.real!!.text.toString(), "the host made its state from the factory's argument")
    assertEquals(TextRange(4), run.proxy.selection)
    assertEquals(3, run.proxy.remote.wire.observed.size, "the text and the selection are observed from creation")
    onNodeWithTag("field").performTextInput("ing")
    until("the typed text reaches the guest") { run.proxy.text == "seeding" }
    until("and the cursor") { run.proxy.selection == TextRange(7) }
  }

  /** H2: a screen that never reads `text` in composition (a click handler's first read) sees what was typed, not the seed. */
  @Test fun aFirstReadInAClickSeesTheTypedText() = runComposeUiTest {
    val run = Run()
    start(run)
    idle()
    onNodeWithTag("field").performTextInput("ing")
    until("the host has it") { run.real!!.text.toString() == "seeding" }
    // Let the host's report cross, with no read of the proxy's fields on the guest's side yet.
    repeat(5) { idle() }
    assertEquals("seeding", run.proxy.text, "the first read, as in an onClick, is the typed text")
    assertEquals(TextRange(7), run.proxy.selection)
  }

  @Test fun theSelectionKeepsItsDirection() = runComposeUiTest {
    val run = Run()
    start(run)
    idle()
    run.proxy.edit { selection = TextRange(4, 1) }
    until("the host's reversed selection") { run.real!!.selection.start == 4 && run.real!!.selection.end == 1 }
    repeat(5) { idle() }
    assertEquals(4, run.proxy.selection.start, "start is where the selection began, not its minimum")
    assertEquals(1, run.proxy.selection.end)
    assertTrue(run.proxy.selection.reversed)
  }

  @Test fun theGuestConstructorSeedsTextAndSelection() {
    val s = GuestTextFieldState("hello", TextRange(1, 3))
    assertEquals("hello", s.text)
    assertEquals(TextRange(1, 3), s.selection)
    assertEquals(TextRange(5), GuestTextFieldState("abcde").selection, "the cursor starts at the end")
    assertEquals(TextRange(2, 5), GuestTextFieldState("abcde", TextRange(2, 99)).selection, "clamped to the text")
  }

  /** `edit { }` sends one change when it returns: the text, then the selection when it is not the end. */
  @Test fun editChangesTextAndSelectionTogether() = runComposeUiTest {
    val run = Run()
    start(run)
    idle()
    run.proxy.edit {
      replace(0, length, "hello world")
      selection = TextRange(6, 11)
    }
    assertEquals("hello world", run.proxy.text, "the new text reads back at once")
    assertEquals(TextRange(6, 11), run.proxy.selection)
    until("the host's state has both") {
      run.real!!.text.toString() == "hello world" && run.real!!.selection.start == 6 && run.real!!.selection.end == 11
    }
    run.proxy.edit { placeCursorAtEnd() }
    until("the cursor at the end on the host") { run.real!!.selection.start == 11 && run.real!!.selection.end == 11 }
    run.proxy.edit { selectAll() }
    until("select all on the host") { run.real!!.selection.start == 0 && run.real!!.selection.end == 11 }
  }

  @Test fun theGuestsCommandsReachTheHostsState() = runComposeUiTest {
    val run = Run()
    start(run)
    idle()
    run.proxy.setTextAndPlaceCursorAtEnd("hello")
    assertEquals("hello", run.proxy.text, "the new text reads back at once")
    assertEquals(TextRange(5), run.proxy.selection)
    until("the host's state has it") { run.real!!.text.toString() == "hello" && run.real!!.selection.end == 5 }
    until("the command was acknowledged") { run.proxy.remote.wire.commands.isEmpty() }

    run.proxy.setTextAndSelectAll("select me")
    until("select all on the host") { run.real!!.text.toString() == "select me" && run.real!!.selection.start == 0 && run.real!!.selection.end == 9 }

    run.proxy.edit { selection = TextRange(2, 4) }
    assertEquals(TextRange(2, 4), run.proxy.selection)
    until("the selection on the host") { run.real!!.selection.start == 2 && run.real!!.selection.end == 4 }

    run.proxy.clearText()
    assertEquals("", run.proxy.text)
    until("cleared on the host") { run.real!!.text.toString().isEmpty() }
  }

  @Test fun theTextRestoresAfterProcessDeath() {
    var saved: Map<String, List<Any?>> = emptyMap()
    runComposeUiTest {
      val registry = SaveableStateRegistry(null) { true }
      val run = Run()
      start(run, registry)
      idle()
      // The screen reads nothing: the host reports the text once it has been still.
      onNodeWithTag("field").performTextInput("typed")
      idle()
      mainClock.advanceTimeBy(SETTLE_MILLIS + 100)
      until("the text settled into the saved state") { "\"initialText\":\"seedtyped\"" in registry.performSave().toString() }
      // A selection away from the text's end, so a restore that lost it (which falls back to the
      // end, 9) fails the assertions below.
      run.proxy.edit { selection = TextRange(1, 3) }
      until("the selection on the host") { run.real!!.selection.start == 1 && run.real!!.selection.end == 3 }
      idle()
      mainClock.advanceTimeBy(SETTLE_MILLIS + 100)
      until("the selection settled into the saved state") {
        val save = registry.performSave().toString()
        "\"initialSelectionStart\":1" in save && "\"initialSelectionEnd\":3" in save
      }
      saved = registry.performSave()
    }
    // A new process: a new guest from what was saved, and a new host state made from its argument.
    runComposeUiTest {
      val run = Run()
      start(run, SaveableStateRegistry(saved) { true })
      assertEquals("seedtyped", run.proxy.text, "the field reads the restored text before the host's first report")
      idle()
      until("the host's state is created on the restored text") { run.real?.text?.toString() == "seedtyped" }
      assertEquals(TextRange(1, 3), run.proxy.selection, "the selection is restored too")
      assertEquals(1, run.real!!.selection.start, "and the host's state starts with it")
      assertEquals(3, run.real!!.selection.end, "and the host's state starts with it")
    }
  }
}
