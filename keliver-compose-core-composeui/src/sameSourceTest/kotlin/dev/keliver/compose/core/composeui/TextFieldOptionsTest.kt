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
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.SemanticsNodeInteractionCollection
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasImeAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.requestFocus
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import dev.keliver.calls.composeui.GeneratedReplay
import dev.keliver.compose.core.composeui.samples.guest.M3LoginForm as GuestM3LoginForm
import dev.keliver.compose.core.composeui.samples.native.M3LoginForm as NativeM3LoginForm
import dev.keliver.compose.internal.callRecordWire
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlinx.serialization.json.Json

/**
 * MS4-17d (docs/COMPOSE_GENERATOR_DESIGN.md §30): the text fields' input options cross as call records and
 * reach the real Compose widget. A login form draws the same pixels from the guest as natively, and each of
 * its fields' semantics (the IME action, the password flag) is what native Compose gives the same source.
 */
@OptIn(ExperimentalTestApi::class)
class TextFieldOptionsTest {
  private val hosts = mutableListOf<GuestOnHost>()

  @AfterTest fun closeGuests() {
    hosts.forEach { it.close() }
    hosts.clear()
  }

  /** Native first (its fields are checked), then the guest in the same slot; the pixels must not differ. */
  private fun ComposeUiTest.samePixels(onEvent: (String) -> Unit, checkNative: () -> Unit = {}): GuestOnHost {
    val host = guestOnHost { GuestM3LoginForm(onEvent = onEvent) }.also { hosts += it }
    var showGuest by mutableStateOf(false)
    setContent {
      Theme {
        Box(Modifier.size(360.dp, 640.dp).testTag("slot")) {
          if (showGuest) {
            Box(Modifier.testTag("guest")) { host.root.Render(null) }
          } else {
            Box(Modifier.testTag("native")) { NativeM3LoginForm(onEvent = {}) }
          }
        }
      }
    }
    waitForIdle()
    checkNative()
    val native = onNodeWithTag("slot").captureToImage()
    showGuest = true
    pump(host, 5)
    val guest = onNodeWithTag("slot").captureToImage()
    saveImage("ms4-17d/login-native.png", native)
    saveImage("ms4-17d/login-guest.png", guest)
    assertEquals(native.width to native.height, guest.width to guest.height, "sizes")
    assertEquals(0, differingPixels(native, guest, "ms4-17d/login-diff.png"), "pixels that differ between native Compose and the generated guest")
    return host
  }

  private fun ComposeUiTest.pump(host: GuestOnHost, times: Int) {
    repeat(times) {
      waitForIdle()
      host.pump()
    }
    waitForIdle()
  }

  private fun ComposeUiTest.fields(under: String): SemanticsNodeInteractionCollection = onAllNodes(hasSetTextAction() and hasAnyAncestor(hasTestTag(under)))

  /** The IME action of each field (email, password, name, PIN) and which one Compose flags as a password. */
  private fun ComposeUiTest.assertOptions(under: String) {
    val fields = fields(under)
    fields.assertCountEquals(4)
    for ((i, action) in listOf(ImeAction.Next, ImeAction.Done, ImeAction.Next, ImeAction.Go).withIndex()) {
      fields[i].assert(hasImeAction(action))
    }
    fields[1].assert(SemanticsMatcher.keyIsDefined(SemanticsProperties.Password))
    for (i in listOf(0, 2, 3)) fields[i].assert(SemanticsMatcher.keyNotDefined(SemanticsProperties.Password))
  }

  @Test fun samePixelsForTheLoginForm() = runComposeUiTest {
    samePixels({ })
    Unit
  }

  /** What the guest's records replay to reaches the composed widgets: the same semantics as native Compose's. */
  @Test fun theReplayedOptionsReachTheRealFields() = runComposeUiTest {
    var nativeHeights = emptyList<Int>()
    samePixels({ }) {
      assertOptions("native")
      nativeHeights = heights("native")
    }
    assertOptions("guest")
    // The line limits: the name field is one line, the PIN at least two (taller than its one line of text).
    assertEquals(nativeHeights, heights("guest"), "each field's height")
  }

  private fun ComposeUiTest.heights(under: String): List<Int> {
    val fields = fields(under)
    return (0 until 4).map { fields[it].fetchSemanticsNode().size.height }
  }

  /** The mirror's line limits convert to the values Compose builds. */
  @Test fun lineLimitsConvertToComposes() {
    assertEquals(
      androidx.compose.foundation.text.input.TextFieldLineLimits.SingleLine,
      dev.keliver.compose.foundation.text.input.TextFieldLineLimits.SingleLine.toCompose(),
    )
    assertEquals(
      androidx.compose.foundation.text.input.TextFieldLineLimits.MultiLine(2, 3),
      dev.keliver.compose.foundation.text.input.TextFieldLineLimits.MultiLine(2, 3).toCompose(),
    )
    assertEquals(
      androidx.compose.foundation.text.input.TextFieldLineLimits.Default,
      dev.keliver.compose.foundation.text.input.TextFieldLineLimits.Default.toCompose(),
    )
    val codec = dev.keliver.compose.foundation.text.input.TextFieldLineLimitsCodec
    for (v in listOf(dev.keliver.compose.foundation.text.input.TextFieldLineLimits.SingleLine, dev.keliver.compose.foundation.text.input.TextFieldLineLimits.MultiLine(2, 3))) {
      assertEquals(v, codec.fromJson(codec.toJson(v)))
    }
  }

  /**
   * An IME action runs the guest's handler, as natively: the email field's "Next" reports and asks for Compose's
   * default (the focus moves to the password field), the password field's "Done" reports.
   */
  @Test fun anImeActionRunsTheGuestsHandler() = runComposeUiTest {
    val nativeEvents = mutableListOf<String>()
    val guestEvents = mutableListOf<String>()
    val host = guestOnHost { GuestM3LoginForm(onEvent = { guestEvents += it }) }.also { hosts += it }
    var showGuest by mutableStateOf(false)
    setContent {
      Theme {
        Box(Modifier.size(360.dp, 640.dp)) {
          if (showGuest) {
            Box(Modifier.testTag("guest")) { host.root.Render(null) }
          } else {
            Box(Modifier.testTag("native")) { NativeM3LoginForm(onEvent = { nativeEvents += it }) }
          }
        }
      }
    }
    fun press(under: String, settle: () -> Unit) {
      val fields = fields(under)
      fields[0].requestFocus()
      settle()
      fields[0].performImeAction()
      settle()
      fields[1].assertIsFocused()
      fields[1].performImeAction()
      settle()
      // The TextFieldState fields' onKeyboardAction: the name field's handler asks for the field's own action.
      fields[2].requestFocus()
      settle()
      fields[2].performImeAction()
      settle()
      fields[3].assertIsFocused()
      fields[3].performImeAction()
      settle()
    }
    waitForIdle()
    press("native") { waitForIdle() }
    showGuest = true
    pump(host, 5)
    press("guest") { pump(host, 5) }
    assertEquals(listOf("email:next", "password:done", "name:next", "pin:go"), nativeEvents)
    assertEquals(nativeEvents, guestEvents)
  }

  /** A record the guest builds replays, through JSON text, to the value Compose builds from the same source. */
  @Test fun aRecordReplaysToTheValueComposeBuilds() {
    fun replay(record: dev.keliver.calls.runtime.CallRecorded): Any = GeneratedReplay.replay(Json.parseToJsonElement(callRecordWire(record).json.toString()))
    assertEquals(
      androidx.compose.foundation.text.KeyboardOptions(
        capitalization = androidx.compose.ui.text.input.KeyboardCapitalization.Words,
        autoCorrectEnabled = false,
        keyboardType = androidx.compose.ui.text.input.KeyboardType.Email,
        imeAction = ImeAction.Next,
      ),
      replay(
        dev.keliver.compose.foundation.text.KeyboardOptions(
          capitalization = dev.keliver.compose.ui.text.input.KeyboardCapitalization.Words,
          autoCorrectEnabled = false,
          keyboardType = dev.keliver.compose.ui.text.input.KeyboardType.Email,
          imeAction = dev.keliver.compose.ui.text.input.ImeAction.Next,
        ),
      ),
    )
    assertEquals(androidx.compose.foundation.text.KeyboardOptions.Default, replay(dev.keliver.compose.foundation.text.KeyboardOptions.Default))
    assertEquals(androidx.compose.ui.text.input.PasswordVisualTransformation(), replay(dev.keliver.compose.ui.text.input.PasswordVisualTransformation()))
    assertEquals(androidx.compose.ui.text.input.VisualTransformation.None, replay(dev.keliver.compose.ui.text.input.VisualTransformation.None))
  }

  /** Two guest fields; [actions] is the first one's `keyboardActions`, its IME action Next, the second field is plain. */
  @Composable
  private fun TwoFields(actions: dev.keliver.compose.foundation.text.KeyboardActions) {
    var a by remember { mutableStateOf("a") }
    var b by remember { mutableStateOf("b") }
    dev.keliver.compose.material3.TextField(
      value = a,
      onValueChange = { a = it },
      keyboardOptions = dev.keliver.compose.foundation.text.KeyboardOptions(imeAction = dev.keliver.compose.ui.text.input.ImeAction.Next),
      keyboardActions = actions,
      singleLine = true,
    )
    dev.keliver.compose.material3.TextField(value = b, onValueChange = { b = it }, singleLine = true)
  }

  private fun ComposeUiTest.twoFields(actions: dev.keliver.compose.foundation.text.KeyboardActions): SemanticsNodeInteractionCollection {
    val host = guestOnHost { TwoFields(actions) }.also { hosts += it }
    setContent { Theme { Box(Modifier.size(360.dp, 300.dp).testTag("guest")) { host.root.Render(null) } } }
    pump(host, 5)
    val fields = fields("guest")
    fields.assertCountEquals(2)
    fields[0].requestFocus()
    pump(host, 3)
    fields[0].assertIsFocused()
    fields[0].performImeAction()
    pump(host, 5)
    return fields
  }

  /** An action the guest does not handle runs Compose's own (Next moves the focus) and sends the guest nothing. */
  @Test fun anUnhandledActionRunsComposesDefaultWithNoGuestEvent() = runComposeUiTest {
    val events = mutableListOf<String>()
    val fields = twoFields(dev.keliver.compose.foundation.text.KeyboardActions(onDone = { events += "done" }))
    fields[1].assertIsFocused()
    assertEquals(emptyList(), events)
  }

  /** A handled action that does not ask for the default leaves the focus where it is. */
  @Test fun aHandledActionThatSkipsTheDefaultLeavesTheFocus() = runComposeUiTest {
    val events = mutableListOf<String>()
    val fields = twoFields(dev.keliver.compose.foundation.text.KeyboardActions(onNext = { events += "next" }))
    assertEquals(listOf("next"), events)
    fields[0].assertIsFocused()
  }

  /**
   * A record the host cannot make renders Compose's default and is reported exactly once, across recompositions:
   * a producer tag no lock has, and a record that makes another type.
   */
  @Test fun anUnknownOrWrongTypeRecordRendersComposesDefaultAndReportsOnce() = runComposeUiTest {
    val reports = mutableListOf<String>()
    val before = GeneratedMismatches.sink
    GeneratedMismatches.sink = { reports += it }
    GeneratedMismatches.reset()
    try {
      val unknown = dev.keliver.compose.wire.CallRecordWire(Json.parseToJsonElement("""{"call":99999,"args":{}}"""))
      val wrongType = callRecordWire(dev.keliver.compose.ui.text.input.VisualTransformation.None)
      var tick by mutableStateOf(0)
      val made = mutableListOf<Any?>()
      setContent {
        tick
        made += unknown.replayAs<androidx.compose.foundation.text.KeyboardOptions>()
        made += wrongType.replayAs<androidx.compose.foundation.text.KeyboardOptions>()
      }
      waitForIdle()
      repeat(3) {
        tick++
        waitForIdle()
      }
      // Never a value, so the renderer's `?: KeyboardOptions.Default` applies; two distinct records, two reports.
      assertEquals(true, made.isNotEmpty() && made.all { it == null }, "made: $made")
      assertEquals(2, reports.size, "reports: $reports")
      assertEquals(true, reports.any { "99999" in it } && reports.any { "not a KeyboardOptions" in it }, "reports: $reports")
    } finally {
      GeneratedMismatches.sink = before
    }
  }

  @Composable
  private fun Theme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = lightColorScheme(primary = Color(0xFF6750A4), secondaryContainer = Color(0xFFE8DEF8)), content = content)
  }
}
