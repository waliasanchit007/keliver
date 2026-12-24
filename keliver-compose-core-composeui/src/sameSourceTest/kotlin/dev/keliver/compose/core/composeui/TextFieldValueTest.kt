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
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextInputSelection
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.requestFocus
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.unit.dp
import dev.keliver.compose.core.composeui.samples.guest.M3MentionField as GuestM3MentionField
import dev.keliver.compose.core.composeui.samples.guest.M3PhoneField as GuestM3PhoneField
import dev.keliver.compose.core.composeui.samples.guest.M3SelectAllOnFocus as GuestM3SelectAllOnFocus
import dev.keliver.compose.core.composeui.samples.guest.M3ValueFields as GuestM3ValueFields
import dev.keliver.compose.ui.focus.onFocusChanged
import dev.keliver.compose.ui.text.input.TextFieldValue
import kotlin.coroutines.CoroutineContext
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Runnable
import kotlinx.coroutines.flow.MutableStateFlow

/**
 * U76 (design §45.2): the text fields that take a `TextFieldValue`, typed into on the JVM harness through the real protocol (the guest's
 * generated wrappers, the generated renderers and [ReconciledText]). Nothing here reads a clock: a slow guest is an [EventTap] that holds
 * the field's events until released, and a frame is a `waitForIdle`.
 */
@OptIn(ExperimentalTestApi::class, dev.keliver.compose.wire.KeliverGeneratedApi::class, dev.keliver.compose.ExperimentalKeliverHostFeaturesApi::class)
class TextFieldValueTest {
  private val hosts = mutableListOf<GuestOnHost>()

  @AfterTest fun closeGuests() {
    hosts.forEach { it.close() }
    hosts.clear()
  }

  private fun ComposeUiTest.show(host: GuestOnHost) {
    setContent {
      Theme {
        Box(Modifier.size(360.dp, 640.dp).testTag("guest")) { host.root.Render(null) }
      }
    }
    pump(host, 5)
  }

  private fun ComposeUiTest.pump(host: GuestOnHost, times: Int) {
    repeat(times) {
      waitForIdle()
      host.pump()
    }
    waitForIdle()
  }

  private fun ComposeUiTest.field(index: Int) = onAllNodes(hasSetTextAction() and hasAnyAncestor(hasTestTag("guest")))[index]

  private fun ComposeUiTest.assertText(text: String) {
    onNodeWithText(text).assertExistsOnce()
  }

  private fun androidx.compose.ui.test.SemanticsNodeInteraction.assertExistsOnce() = assertExists()

  private fun ComposeUiTest.open(tap: EventTap = EventTap(), body: @Composable () -> Unit): Pair<GuestOnHost, EventTap> {
    val host = guestOnHost(tap = tap) { body() }.also { hosts += it }
    show(host)
    return host to tap
  }

  @Test fun typingReachesTheGuestAsAValueAndComesBackOnce() = runComposeUiTest {
    val (host, tap) = open { GuestM3ValueFields { it } }
    val before = tap.sent.size
    field(0).performTextInput("a")
    pump(host, 6)
    assertText("Typed: a")
    assertText("Sel: 1-1")
    assertEquals(1, tap.sent.size - before, "one keystroke is one event")
    field(0).performTextInput("b")
    pump(host, 6)
    assertText("Typed: ab")
    assertText("Sel: 2-2")
    assertEquals(2, tap.sent.size - before)
    // The outlined and the basic field are the same reconciler.
    field(1).performTextInput("cd")
    field(2).performTextInput("ef")
    pump(host, 6)
    assertText("Outlined: cd")
    assertText("Basic: ef")
  }

  @Test fun twoKeystrokesBeforeTheGuestAnswersAreBothKept() = runComposeUiTest {
    val (host, _) = open { GuestM3ValueFields { it } }
    field(0).performTextInput("a")
    field(0).performTextInput("b")
    waitForIdle()
    field(0).assertTextContains("ab")
    pump(host, 6)
    assertText("Typed: ab")
    field(0).assertTextContains("ab")
  }

  @Test fun aSlowGuestThatAnswersLateLosesAndReordersNothing() = runComposeUiTest {
    val tap = EventTap()
    val (host, _) = open(tap) { GuestM3ValueFields { it } }
    val before = tap.sent.size
    tap.hold = true
    for (c in "hello") field(0).performTextInput(c.toString())
    waitForIdle()
    // Held (the guest's answers are 300 ms away): the field shows everything typed.
    field(0).assertTextContains("hello")
    assertEquals(5, tap.sent.size - before, "five keystrokes, five events")
    tap.release()
    pump(host, 8)
    assertText("Typed: hello")
    field(0).assertTextContains("hello")
  }

  @Test fun aDeletionAndAPasteAreOneEventEach() = runComposeUiTest {
    val (host, tap) = open { GuestM3ValueFields { it } }
    field(0).performTextInput("hello")
    pump(host, 6)
    val before = tap.sent.size
    field(0).performTextReplacement("hell")
    pump(host, 6)
    assertText("Typed: hell")
    field(0).performTextReplacement("hellfoo bar")
    pump(host, 6)
    assertText("Typed: hellfoo bar")
    assertEquals(2, tap.sent.size - before)
  }

  @Test fun aCaretMoveBetweenAKeystrokeAndItsAnswerIsNotUndone() = runComposeUiTest {
    val tap = EventTap()
    val (host, _) = open(tap) { GuestM3ValueFields { it } }
    tap.hold = true
    field(0).performTextInput("abc")
    field(0).performTextInputSelection(TextRange(1))
    waitForIdle()
    tap.release()
    pump(host, 8)
    assertText("Typed: abc")
    // The guest has the caret where the user left it, and typing continues there.
    assertText("Sel: 1-1")
    field(0).performTextInput("X")
    pump(host, 6)
    assertText("Typed: aXbc")
  }

  @Test fun aCaretDragCostsOneMessagePerFrameAndNeverMore() = runComposeUiTest {
    val (host, tap) = open { GuestM3ValueFields { it } }
    field(0).performTextInput("hello world")
    pump(host, 6)
    // Frames each their own: every move is its own frame, so each is one event (never more than one per frame).
    var before = tap.sent.size
    for (i in 0..10) field(0).performTextInputSelection(TextRange(i))
    pump(host, 6)
    val separate = tap.sent.size - before
    assertTrue(separate in 1..11, "11 moves, one per frame, sent $separate events")
    assertText("Sel: 10-10")
    // A drag inside ONE frame (the clock held): 40 moves, one event, the last position.
    before = tap.sent.size
    mainClock.autoAdvance = false
    for (i in 0 until 40) field(0).performTextInputSelection(TextRange(i % 11))
    mainClock.autoAdvance = true
    pump(host, 6)
    val coalesced = tap.sent.size - before
    println("U76 caret drag: 11 moves in 11 frames sent $separate events; 40 moves inside one frame sent $coalesced")
    assertTrue(coalesced <= 2, "40 moves in one frame sent $coalesced events")
    assertText("Sel: ${39 % 11}-${39 % 11}")
  }

  @Test fun aPhoneNumberIsFormattedWhileTyping() = runComposeUiTest {
    val (host, _) = open { GuestM3PhoneField() }
    for (c in "9876543210") {
      field(0).performTextInput(c.toString())
      pump(host, 3)
    }
    assertText("Phone: 98765-43210")
    field(0).assertTextContains("98765-43210")
    // An eleventh digit is refused.
    field(0).performTextInput("1")
    pump(host, 6)
    assertText("Phone: 98765-43210")
  }

  @Test fun aPhoneNumberTypedFasterThanTheGuestAnswersEndsRight() = runComposeUiTest {
    val tap = EventTap()
    val (host, _) = open(tap) { GuestM3PhoneField() }
    tap.hold = true
    for (c in "9876543210") field(0).performTextInput(c.toString())
    waitForIdle()
    tap.release()
    pump(host, 10)
    assertText("Phone: 98765-43210")
  }

  @Test fun aMentionPickerReadsTheSelection() = runComposeUiTest {
    val (host, _) = open { GuestM3MentionField() }
    field(0).performTextInput("hi @sa")
    pump(host, 6)
    assertText("Mention: sa")
    field(0).performTextInputSelection(TextRange(3))
    pump(host, 6)
    assertText("Mention: -")
    field(0).performTextInputSelection(TextRange(6))
    pump(host, 6)
    assertText("Mention: sa")
  }

  @Test fun aFieldThatSelectsAllOnFocus() = runComposeUiTest {
    // The focus modifiers need the host to declare focus@1 (a host's own setting; the harness's default declares none).
    val (host, _) = open {
      androidx.compose.runtime.CompositionLocalProvider(
        dev.keliver.compose.LocalHostFeatures provides setOf(dev.keliver.compose.KeliverHostFeatures.FOCUS_1),
      ) { GuestM3SelectAllOnFocus() }
    }
    // A semantic focus request, not a tap: a tap also places the caret, which (in Compose too) lands after the select-all.
    field(0).requestFocus()
    pump(host, 8)
    assertText("Selected: hello")
    // The user then moves the caret: the guest's selection is replaced by the user's, not restored.
    field(0).performTextInputSelection(TextRange(2))
    pump(host, 8)
    assertText("Selected: ")
  }

  @Test fun aGuestRuleOnTheWholeValueIsAdopted() = runComposeUiTest {
    // An uppercasing guest that also keeps the caret where it was given.
    val (host, _) = open { GuestM3ValueFields { it.copy(text = it.text.uppercase()) } }
    field(0).performTextInput("ab")
    pump(host, 8)
    assertText("Typed: AB")
    field(0).assertTextContains("AB")
    field(0).performTextInput("c")
    pump(host, 8)
    assertText("Typed: ABC")
  }

  // What a Send reads and leaves: the text and caret the guest's handler saw.
  private val sends = mutableListOf<String>()

  @Suppress("ktlint:compose:modifier-missing-check", "ktlint:standard:function-naming")
  @Composable
  private fun SendField() {
    var v by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(TextFieldValue("")) }
    var blurred by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf("-") }
    dev.keliver.compose.foundation.layout.Column {
      dev.keliver.compose.foundation.text.BasicTextField(
        value = v,
        onValueChange = { v = it },
        modifier = dev.keliver.compose.ui.Modifier.onFocusChanged {
          if (!it.hasFocus && v.text.isNotEmpty()) blurred = "${v.selection.start}-${v.selection.end}"
        },
        keyboardOptions = dev.keliver.compose.foundation.text.KeyboardOptions(imeAction = dev.keliver.compose.ui.text.input.ImeAction.Send),
        keyboardActions = dev.keliver.compose.foundation.text.KeyboardActions(
          onSend = {
            sends += "${v.text}|${v.selection.start}"
            v = TextFieldValue("")
          },
        ),
      )
      dev.keliver.compose.foundation.text.BasicTextField(value = TextFieldValue("other"), onValueChange = {})
      dev.keliver.compose.material3.Text("Blur: $blurred")
    }
  }

  @Composable
  private fun Focusable(content: @Composable () -> Unit) {
    androidx.compose.runtime.CompositionLocalProvider(
      dev.keliver.compose.LocalHostFeatures provides setOf(dev.keliver.compose.KeliverHostFeatures.FOCUS_1),
      content = content,
    )
  }

  @Test fun aCaretMoveAndSendInOneFrameAreInOrderAndTheClearedTextStaysCleared() = runComposeUiTest {
    val (host, tap) = open { Focusable { SendField() } }
    field(0).performTextInput("hello")
    pump(host, 6)
    tap.hold = true
    mainClock.autoAdvance = false
    field(0).performTextInputSelection(TextRange(1))
    field(0).performImeAction()
    mainClock.autoAdvance = true
    tap.release()
    pump(host, 8)
    assertEquals(listOf("hello|1"), sends, "the Send saw the caret moved in the same frame")
    field(0).assertTextEquals("")
  }

  @Test fun aCaretMoveAndABlurInOneFrameAreInOrder() = runComposeUiTest {
    val (host, _) = open { Focusable { SendField() } }
    field(0).performTextInput("hello")
    field(0).requestFocus()
    pump(host, 6)
    mainClock.autoAdvance = false
    field(0).performTextInputSelection(TextRange(2))
    field(1).requestFocus()
    mainClock.autoAdvance = true
    pump(host, 8)
    assertText("Blur: 2-2")
  }

  @Suppress("ktlint:compose:modifier-missing-check", "ktlint:standard:function-naming")
  @Composable
  private fun StringChat() {
    var v by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf("") }
    dev.keliver.compose.foundation.text.BasicTextField(
      value = v,
      onValueChange = { v = it },
      keyboardOptions = dev.keliver.compose.foundation.text.KeyboardOptions(imeAction = dev.keliver.compose.ui.text.input.ImeAction.Send),
      keyboardActions = dev.keliver.compose.foundation.text.KeyboardActions(
        onSend = {
          sends += v
          v = ""
        },
      ),
    )
  }

  @Test fun typeSendAndTypeOnAtOnceWithAValueField() = typeSendAndTypeOn(values = true)

  @Test fun typeSendAndTypeOnAtOnceWithAStringField() = typeSendAndTypeOn(values = false)

  // The guest is slow: its events are queued and reach it one at a time, with a frame after each.
  private fun typeSendAndTypeOn(values: Boolean) = runComposeUiTest {
    val tap = EventTap()
    val (host, _) = open(tap) { if (values) SendField() else StringChat() }
    tap.hold = true
    for (c in "hello") field(0).performTextInput(c.toString())
    field(0).performImeAction()
    for (c in "you") field(0).performTextInput(c.toString())
    waitForIdle()
    var steps = 0
    while (tap.queued > 0) {
      tap.releaseOne()
      pump(host, 2)
      check(steps++ < 100)
    }
    tap.release()
    pump(host, 6)
    field(0).assertTextEquals("you")
    assertEquals(listOf(if (values) "hello|5" else "hello"), sends)
  }

  /** Runs what was dispatched only when the test says so: a flow collected on it reaches the app's state a frame after the event. */
  private class FrameLater : CoroutineDispatcher() {
    private val queue = ArrayDeque<Runnable>()

    override fun dispatch(context: CoroutineContext, block: Runnable) {
      queue += block
    }

    fun run() {
      while (true) queue.removeFirstOrNull()?.run() ?: return
    }
  }

  /** A chat whose text is a view model's `StateFlow`, sent by the keyboard or by a button. */
  @Suppress("ktlint:compose:modifier-missing-check", "ktlint:compose:mutable-params-check", "ktlint:standard:function-naming")
  @Composable
  private fun FlowChat(values: Boolean, text: MutableStateFlow<TextFieldValue>, later: FrameLater) {
    val v by text.collectAsState(later)
    val send = {
      sends += text.value.text
      text.value = TextFieldValue("")
    }
    val options = dev.keliver.compose.foundation.text.KeyboardOptions(imeAction = dev.keliver.compose.ui.text.input.ImeAction.Send)
    val actions = dev.keliver.compose.foundation.text.KeyboardActions(onSend = { send() })
    dev.keliver.compose.foundation.layout.Column {
      if (values) {
        dev.keliver.compose.foundation.text.BasicTextField(v, { text.value = it }, keyboardOptions = options, keyboardActions = actions)
      } else {
        dev.keliver.compose.foundation.text.BasicTextField(v.text, { text.value = TextFieldValue(it) }, keyboardOptions = options, keyboardActions = actions)
      }
      dev.keliver.compose.material3.Button(onClick = send) { dev.keliver.compose.material3.Text("Send") }
    }
  }

  // Every answer first shows the state before the event, and the new one with the guest's next frame, [hostFrames] of the host's later.
  private fun flowChat(test: ComposeUiTest.(host: GuestOnHost, tap: EventTap, frame: () -> Unit) -> Unit) {
    for (values in listOf(false, true)) {
      for (hostFrames in listOf(1, 5)) {
        sends.clear()
        runComposeUiTest {
          val later = FrameLater()
          val text = MutableStateFlow(TextFieldValue(""))
          val (host, tap) = open { FlowChat(values, text, later) }
          mainClock.autoAdvance = false
          val frame = {
            host.pump()
            repeat(hostFrames) { mainClock.advanceTimeByFrame() }
            waitForIdle()
            later.run()
            // The guest's recomposer hears of the state that landed.
            Snapshot.sendApplyNotifications()
          }
          repeat(3) { frame() }
          test(host, tap, frame)
        }
      }
    }
  }

  @Test fun aStateFlowCollectedAFrameLateKeepsEveryLetter() = flowChat { _, _, frame ->
    for (i in 1..5) {
      field(0).performTextInput("hello".substring(i - 1, i))
      frame()
      field(0).assertTextEquals("hello".take(i))
    }
    repeat(6) { frame() }
    field(0).assertTextEquals("hello")
  }

  @Test fun aStateFlowCollectedAFrameLateIsSentAndTypedOnByTheKeyboard() = sendAndTypeOnALateFlow { field(0).performImeAction() }

  @Test fun aStateFlowCollectedAFrameLateIsSentAndTypedOnByAButton() = sendAndTypeOnALateFlow { onNodeWithText("Send").performClick() }

  private fun sendAndTypeOnALateFlow(send: ComposeUiTest.() -> Unit) = flowChat { _, tap, frame ->
    for (c in "hello") {
      field(0).performTextInput(c.toString())
      frame()
    }
    repeat(4) { frame() }
    tap.hold = true
    send()
    for (c in "you") field(0).performTextInput(c.toString())
    waitForIdle()
    while (tap.queued > 0) {
      tap.releaseOne()
      frame()
      frame()
    }
    tap.release()
    repeat(8) { frame() }
    field(0).assertTextEquals("you")
    assertEquals(listOf("hello"), sends)
  }

  @Suppress("ktlint:compose:modifier-missing-check", "ktlint:standard:function-naming")
  @Composable
  private fun AnnotatedField() {
    val annotated = dev.keliver.compose.ui.text.AnnotatedString("hi @sam", dev.keliver.compose.ui.text.SpanStyle())
    dev.keliver.compose.foundation.text.BasicTextField(value = TextFieldValue(annotated), onValueChange = {})
  }

  @Test fun aValueWithAnnotationsThrowsOnADebugHost() {
    val failure = runCatching {
      guestOnHost {
        androidx.compose.runtime.CompositionLocalProvider(
          dev.keliver.compose.LocalHostFeatures provides setOf(dev.keliver.compose.KeliverHostFeatures.ANIMATION_AUDIT_1),
        ) { AnnotatedField() }
      }.close()
    }.exceptionOrNull()
    assertTrue(failure is IllegalArgumentException && "annotations" in failure.message.orEmpty(), "refused with a message that says why: $failure")
  }

  @Test fun aValueWithAnnotationsIsSentAsPlainTextAndReportedOnceInRelease() = runComposeUiTest {
    val reports = mutableListOf<String>()
    val before = dev.keliver.compose.animation.core.AnimationMismatches.sink
    dev.keliver.compose.animation.core.AnimationMismatches.sink = { reports += it }
    dev.keliver.compose.animation.core.AnimationMismatches.reset()
    try {
      val (host, _) = open { AnnotatedField() }
      pump(host, 4)
      field(0).assertTextContains("hi @sam")
    } finally {
      dev.keliver.compose.animation.core.AnimationMismatches.sink = before
    }
    assertEquals(1, reports.count { "annotations" in it }, "$reports")
  }

  @Composable
  private fun Theme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = lightColorScheme(primary = Color(0xFF6750A4), secondaryContainer = Color(0xFFE8DEF8)), content = content)
  }
}
