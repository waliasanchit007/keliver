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

import androidx.compose.foundation.text.BasicTextField
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextInputSelection
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * U76 (design §45.2): ordinary Compose without Keliver, a real `BasicTextField` on one thread. It says what the oracle [InstantRun] has to do, and what Compose
 * itself makes of an app whose state lands a few frames after the event.
 */
@OptIn(ExperimentalTestApi::class)
class TextFieldBaselineTest {
  /** An app behind a real field: what it has, and what it draws, which [land] brings up to date. */
  private class Native(private val app: GuestApp, val values: Boolean) {
    private var state = TextFieldValue("")
    var drawn by mutableStateOf(state)
      private set
    var session by mutableIntStateOf(0)
    val text get() = state.text

    fun set(text: String) {
      state = TextFieldValue(text, TextRange(text.length))
    }

    fun change(new: TextFieldValue) {
      val text = app.rule(state.text, new.text)
      state = if (text == new.text) new else TextFieldValue(text, TextRange(text.length))
    }

    fun land(value: TextFieldValue = state) {
      drawn = value
    }

    val now get() = state
  }

  private fun ComposeUiTest.open(app: () -> Native, changed: () -> Unit) = setContent {
    val a = app()
    key(a, a.session) {
      if (a.values) {
        BasicTextField(
          a.drawn,
          {
            a.change(it)
            changed()
          },
        )
      } else {
        BasicTextField(
          a.drawn.text,
          {
            a.change(TextFieldValue(it))
            changed()
          },
        )
      }
    }
  }

  private val ComposeUiTest.field get() = onNode(hasSetTextAction())

  private fun ComposeUiTest.act(a: Act, shown: TextFieldValue) {
    when (a) {
      is Act.Type -> field.performTextInput(a.text)
      Act.Backspace -> {
        if (shown.selection.collapsed) field.performTextInputSelection(TextRange((shown.selection.end - 1).coerceAtLeast(0), shown.selection.end))
        field.performTextInput("")
      }
      else -> field.performTextInputSelection(edited(shown, a)!!.selection)
    }
  }

  /** The oracle of the random sessions is Compose: the same acts, on an app that answers at once, end in the same text and caret at every step. */
  @Test fun theInstantRunIsWhatComposeDoes() = runComposeUiTest {
    val apps = listOf(
      GuestApp("echo") { _, new -> new },
      GuestApp("upper") { _, new -> new.uppercase() },
      GuestApp("digits") { _, new -> new.filter(Char::isDigit) },
      GuestApp("max 5") { _, new -> new.take(5) },
      GuestApp("groups") { _, new -> new.filter(Char::isDigit).chunked(4).joinToString(" ") },
      GuestApp("refuses") { old, new -> if (new.all(Char::isDigit)) new else old },
    )
    var native by mutableStateOf(Native(apps[0], false))
    open({ native }) { native.land() }
    for (seed in 0 until 60) {
      val r = Random(seed)
      val app = apps[seed / 2 % apps.size]
      native = Native(app, seed % 2 == 0)
      waitForIdle()
      val instant = InstantRun(app, native.values)
      val log = mutableListOf<Act>()
      repeat(25) {
        val a = when (r.nextInt(12)) {
          0 -> Act.Left
          1 -> Act.Home
          2 -> Act.End
          3 -> Act.SelectAll
          4, 5 -> Act.Backspace
          6 -> if (r.nextInt(3) == 0) Act.Set(listOf("Yes", "12", "1").random(r)) else Act.Send(keyboard = false)
          7 -> Act.Return
          else -> Act.Type(listOf("1", "2", "34", "x", "l").random(r))
        }
        log += a
        when (a) {
          is Act.Set, is Act.Send -> {
            native.set((a as? Act.Set)?.text.orEmpty())
            native.land()
          }
          Act.Return -> native.session++
          else -> act(a, instant.shown)
        }
        instant.act(a)
        waitForIdle()
        val config = field.fetchSemanticsNode().config
        val about = "seed $seed $app values=${native.values} $log"
        assertEquals(instant.shown.text, config[SemanticsProperties.EditableText].text, about)
        assertEquals(instant.shown.selection, config[SemanticsProperties.TextSelectionRange], about)
      }
    }
  }

  /**
   * Types [typed], a letter every [every] frames, into a field whose app draws each change [lag] frames after its event. Without Keliver.
   */
  private fun late(app: GuestApp, values: Boolean, typed: String, every: Int, lag: Int): String {
    var end = ""
    runComposeUiTest {
      val native = Native(app, values)
      val landings = ArrayDeque<Pair<Int, TextFieldValue>>()
      var now = 0
      open({ native }) { landings += now + lag to native.now }
      field.performTextInputSelection(TextRange(0))
      waitForIdle()
      mainClock.autoAdvance = false
      fun frame() {
        now++
        while (landings.isNotEmpty() && landings.first().first <= now) native.land(landings.removeFirst().second)
        Snapshot.sendApplyNotifications()
        mainClock.advanceTimeByFrame()
        waitForIdle()
      }
      for (c in typed) {
        field.performTextInput(c.toString())
        repeat(every) { frame() }
      }
      repeat(lag + 3) { frame() }
      end = field.fetchSemanticsNode().config[SemanticsProperties.EditableText].text
      assertEquals(native.text, end, "both sides")
    }
    return end
  }

  /**
   * What ordinary Compose makes of a late state: the limits of design §45.2 are to be read against it. A letter each frame or two, with a state
   * three frames late, loses letters in any app; one each four frames comes out in another order in a `String` field.
   */
  @Test fun whatComposeItselfDoesWithALateState() {
    val echo = GuestApp("echo") { _, new -> new }
    val upper = GuestApp("upper") { _, new -> new.uppercase() }
    val digits = GuestApp("digits") { _, new -> new.filter(Char::isDigit) }
    val refuses = GuestApp("refuses") { old, new -> if (new.all(Char::isDigit)) new else old }

    // Frames between two letters, and from an event to the text it leads to.
    val pace = listOf(0 to 1, 1 to 1, 1 to 3, 2 to 1, 2 to 3, 4 to 3)
    fun ends(app: GuestApp, values: Boolean, typed: String) = pace.map { (every, lag) -> late(app, values, typed, every, lag) }

    assertEquals(listOf("hello", "hello", "eo", "hello", "hlo", "elloh"), ends(echo, false, "hello"))
    assertEquals(listOf("hello", "hello", "eo", "hello", "hlo", "hello"), ends(echo, true, "hello"))
    assertEquals(listOf("HELLO", "HELLO", "EO", "HELLO", "HLO", "ELLOH"), ends(upper, false, "hello"))
    assertEquals(listOf("HELLO", "HELLO", "EO", "HELLO", "HLO", "HELLO"), ends(upper, true, "hello"))
    assertEquals(listOf("1234", "1234", "24", "1234", "14", "2143"), ends(digits, false, "12a34"))
    assertEquals(listOf("1234", "1234", "24", "1234", "14", "1234"), ends(digits, true, "12a34"))
    assertEquals(listOf("12", "1234", "24", "1234", "24", "2143"), ends(refuses, false, "12a34"))
    assertEquals(listOf("12", "1234", "24", "1234", "24", "1234"), ends(refuses, true, "12a34"))
  }
}
