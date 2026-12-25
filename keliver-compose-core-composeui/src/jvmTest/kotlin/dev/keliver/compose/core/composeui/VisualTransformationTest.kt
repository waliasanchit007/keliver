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
@file:OptIn(
  ExperimentalTestApi::class,
  ExperimentalComposeUiApi::class,
  KeliverGeneratedApi::class,
  ExperimentalKeliverHostFeaturesApi::class,
)

package dev.keliver.compose.core.composeui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.InterceptPlatformTextInput
import androidx.compose.ui.platform.PlatformTextInputMethodRequest
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextInputSelection
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.requestFocus
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.CommitTextCommand
import androidx.compose.ui.text.input.EditCommand
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.SetComposingTextCommand
import androidx.compose.ui.unit.dp
import dev.keliver.calls.composeui.GeneratedReplay
import dev.keliver.compose.ExperimentalKeliverHostFeaturesApi
import dev.keliver.compose.KeliverHostFeatures
import dev.keliver.compose.LocalHostFeatures
import dev.keliver.compose.animation.core.AnimationMismatches
import dev.keliver.compose.core.composeui.formatted.guest.FormattedFields as GuestFormattedFields
import dev.keliver.compose.core.composeui.formatted.native.FormattedFields as NativeFormattedFields
import dev.keliver.compose.core.composeui.googlesamples.guestGoogleSamples
import dev.keliver.compose.core.composeui.googlesamples.nativeGoogleSamples
import dev.keliver.compose.foundation.text.BasicTextField as GuestBasicTextField
import dev.keliver.compose.internal.visualTransformationWire
import dev.keliver.compose.ui.text.AnnotatedString as GuestAnnotatedString
import dev.keliver.compose.ui.text.input.OffsetMapping as GuestOffsetMapping
import dev.keliver.compose.ui.text.input.PasswordVisualTransformation as GuestPasswordVisualTransformation
import dev.keliver.compose.ui.text.input.TransformedText as GuestTransformedText
import dev.keliver.compose.ui.text.input.VisualTransformation as GuestVisualTransformation
import dev.keliver.compose.wire.KeliverGeneratedApi
import java.io.File
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue
import kotlinx.coroutines.awaitCancellation
import kotlinx.serialization.json.Json

/**
 * An app's own `VisualTransformation` (design §59) against real Compose, from one source ([NativeFormattedFields], [GuestFormattedFields]): a card
 * number, an amount and a date are typed, deleted from, pasted into and stepped through on both, and after every step what the field draws (text with
 * its styles) and its selection are compared: before the guest has answered the step (what a person sees for one trip) and after.
 */
class VisualTransformationTest {
  private val hosts = mutableListOf<GuestOnHost>()

  @AfterTest fun closeGuests() {
    hosts.forEach { it.close() }
    hosts.clear()
  }

  private class Step(val name: String, val act: ComposeUiTest.(SemanticsNodeInteraction) -> Unit)

  /** What a field draws, and its selection in the text the person typed. (Where that is in the drawn text: [TransformedTextParamsTest].) */
  private data class Drawn(val text: AnnotatedString, val selection: TextRange)

  private fun type(text: String) = text.map { c -> Step("type $c") { it.performTextInput(c.toString()) } }
  private fun paste(text: String) = listOf(Step("paste $text") { it.performTextInput(text) })
  private fun select(start: Int, end: Int = start) = listOf(Step("select $start-$end") { it.performTextInputSelection(TextRange(start, end)) })
  private fun press(name: String, key: Key, times: Int = 1) = List(times) { Step(name) { field -> field.performKeyInput { pressKey(key) } } }
  private fun backspace(times: Int = 1) = press("backspace", Key.Backspace, times)

  private val card = type("4242424242424242") + backspace(3) + select(4) + backspace() + type("98") + press("left", Key.DirectionLeft, 3) +
    select(2, 9) + type("7") + select(0, 8) + paste("5555444433332222") + press("left", Key.DirectionLeft, 6) + press("delete", Key.Delete, 2)
  private val amount = type("1234567.5") + backspace(4) + select(1) + type("90") + backspace() + press("right", Key.DirectionRight, 3) + select(0, 6) + paste("7654321")
  private val date = type("25122026") + backspace(5) + type("1") + select(1) + backspace() + type("3") + press("right", Key.DirectionRight, 2) + select(0, 4) + paste("01022027")

  private fun ComposeUiTest.drawn(field: SemanticsNodeInteraction): Drawn {
    val config = field.fetchSemanticsNode().config
    val layouts = mutableListOf<TextLayoutResult>()
    config[SemanticsActions.GetTextLayoutResult].action!!(layouts)
    val text = layouts.single().layoutInput.text
    assertEquals(text.text, config[SemanticsProperties.EditableText].text)
    return Drawn(text, config[SemanticsProperties.TextSelectionRange])
  }

  private fun ComposeUiTest.pump(host: GuestOnHost, times: Int) {
    repeat(times) {
      waitForIdle()
      host.pump()
    }
    waitForIdle()
  }

  /** The two copies of a screen. */
  private class Source(val native: @Composable () -> Unit, val guest: @Composable () -> Unit)

  private val formatted = Source({ NativeFormattedFields() }, { GuestFormattedFields() })

  /** Google's sample for `VisualTransformation`, as Google wrote it: its lambda is a new object at every recomposition. */
  private val creditCard = Source(
    nativeGoogleSamples.single { it.id.endsWith("/CreditCardSample") }.content,
    guestGoogleSamples.single { it.id.endsWith("/CreditCardSample") }.content,
  )

  /** What the focused field gave the platform's keyboard. */
  private var keyboard: PlatformTextInputMethodRequest? = null

  private fun ime(name: String, command: EditCommand) = listOf(Step(name) { runOnIdle { keyboard!!.onEditCommand(listOf(command)) } })
  private fun composing(text: String) = ime("composing $text", SetComposingTextCommand(text, 1))
  private fun commit(text: String) = ime("commit $text", CommitTextCommand(text, 1))

  @Composable
  private fun Screen(content: @Composable () -> Unit) = MaterialTheme {
    InterceptPlatformTextInput(
      { request, _ ->
        keyboard = request
        awaitCancellation()
      },
    ) { Box(Modifier.size(400.dp, 400.dp)) { content() } }
  }

  private fun native(source: Source, index: Int, steps: List<Step>): List<Drawn> {
    val states = mutableListOf<Drawn>()
    runComposeUiTest {
      setContent { Screen(source.native) }
      val field = onAllNodes(hasSetTextAction())[index]
      field.requestFocus()
      for (step in steps) {
        step.act(this, field)
        waitForIdle()
        states += drawn(field)
      }
    }
    return states
  }

  /** [held]: after each step, before the guest has answered it. [settled]: after the guest answered, every [every] steps, by the step's index. */
  private class Run(val held: List<Drawn>, val settled: Map<Int, Drawn>)

  private fun guest(source: Source, index: Int, steps: List<Step>, every: Int): Run {
    val held = mutableListOf<Drawn>()
    val settled = mutableMapOf<Int, Drawn>()
    runComposeUiTest {
      val host = guestOnHost { source.guest() }.also { hosts += it }
      setContent { Screen { host.root.Render(null) } }
      pump(host, 5)
      val field = onAllNodes(hasSetTextAction())[index]
      field.requestFocus()
      pump(host, 3)
      for ((i, step) in steps.withIndex()) {
        step.act(this, field)
        waitForIdle()
        held += drawn(field)
        if ((i + 1) % every == 0 || i == steps.lastIndex) {
          pump(host, 4)
          settled[i] = drawn(field)
        }
      }
    }
    return Run(held, settled)
  }

  /** The steps whose drawing differs from native's before the guest's answer, as `name: native | here`; after the answer none may. */
  private fun compare(name: String, index: Int, steps: List<Step>, every: Int = 1, source: Source = formatted): List<String> {
    val native = native(source, index, steps)
    val run = guest(source, index, steps, every)
    for ((i, drawn) in run.settled) assertEquals(native[i], drawn, "$name, step $i (${steps[i].name}), after the guest's answer")
    val differ = steps.indices.filter { native[it].text.text != run.held[it].text.text || native[it].selection != run.held[it].selection }
    val styles = steps.indices.filter { it !in differ && native[it] != run.held[it] }
    println("§59 $name, the guest answers every $every: ${steps.size} steps, ${differ.size} drawn otherwise until the answer, ${styles.size} in style only")
    return (differ + styles).sorted().map { "${steps[it].name}: ${native[it].text.text} | ${run.held[it].text.text}" }.onEach { println("  $it") }
  }

  /** A `String` field: its guest does not hear of a tap into the middle, so the first edit there is carried over. */
  @Test fun aCardNumber() {
    assertEquals(
      listOf(
        "backspace: 4244 2424 2424  | 4244242 4242 4",
        "paste 5555444433332222: 5555 4444 3333 2222 | 5555444433332222",
        "delete: 5555 4444 3332 222 | 5555 4444 3332222",
        "delete: 5555 4444 3322 22 | 5555 4444 332 222",
      ),
      compare("card", 0, card),
    )
  }

  /** Every digit moves all the separators, and still only the paste is drawn otherwise. */
  @Test fun anAmount() {
    assertEquals(listOf("paste 7654321: \$7,654,321 | \$7654321"), compare("amount", 1, amount))
  }

  @Test fun aDate() {
    assertEquals(listOf("paste 01022027: 01/02/2027 | 01/022027MM/YYYY"), compare("date", 2, date))
  }

  /** A person who types faster than the guest answers: two and five keystrokes at a time. A guest two behind is hardly seen, one five behind is. */
  @Test fun typingAheadOfTheGuest() {
    val differ = listOf(2, 5).map { every ->
      listOf(compare("card", 0, card, every).size, compare("amount", 1, amount, every).size, compare("date", 2, date, every).size)
    }
    assertEquals(listOf(listOf(5, 2, 4), listOf(13, 7, 13)), differ)
  }

  /** Google's own sample, typed into: every keystroke at the end is as Compose draws it, a paste is grouped by the answer. */
  @Test fun googlesCreditCardSample() {
    val steps = type("4242424242424242") + backspace(3) + select(4) + backspace() + type("98") + select(0, 14) + paste("5555444433332222")
    assertEquals(
      listOf(
        "backspace: 4244-2424-2424- | 4244242-4242-4",
        "paste 5555444433332222: 5555-4444-3333-2222 | 5555444433332222",
      ),
      compare("Google's card", 0, steps, source = creditCard),
    )
  }

  /** A keyboard that composes: the underlined range is Compose's, through the mapping, on the text and across the separators. */
  @Test fun aComposedWordIsUnderlinedAsInCompose() {
    val steps = composing("2") + composing("25") + composing("251") + commit("2512") + composing("20") + composing("202") + commit("202") + select(1) + composing("4")
    assertEquals(emptyList(), compare("composed", 2, steps))
  }

  /** Characters of two halves, and text that runs from right to left: the offsets are the text's, whatever it holds. */
  @Test fun anEmojiAndRightToLeftText() {
    val emoji = type("1") + paste("\uD83D\uDE42") + type("2") + backspace(2) + paste("\uD83D\uDE42\uD83D\uDE80") + press("left", Key.DirectionLeft, 2) + type("3")
    assertEquals(
      listOf(
        // Compose's own drawing puts the date's separators between the halves of the emoji, too.
        "paste \uD83D\uDE42: 1\uD83D/\uDE42M/YYYY | 1\uD83D\uDE42D/MM/YYYY",
        "paste \uD83D\uDE42\uD83D\uDE80: 1\uD83D/\uDE42\uD83D/\uDE80YYY | 1\uD83D\uDE42\uD83D\uDE80D/MM/YYYY",
      ),
      compare("emoji", 2, emoji),
    )
    val hebrew = type("\u05E9\u05DC\u05D5\u05DD") + press("left", Key.DirectionLeft, 2) + type("\u05D0") + backspace(2) + select(0, 2) + type("\u0645\u0631")
    assertEquals(emptyList(), compare("Hebrew and Arabic", 2, hebrew))
  }

  /** `PasswordVisualTransformation` still runs in the host's Compose, as its call; `None` sends nothing, an app's own no call. */
  @Test fun composesOwnTransformationsCrossAsTheirCall() {
    fun replay(value: GuestVisualTransformation): Any = GeneratedReplay.replay(Json.parseToJsonElement(visualTransformationWire(value)!!.json.toString()))
    assertEquals(PasswordVisualTransformation(), replay(GuestPasswordVisualTransformation()))
    assertEquals(PasswordVisualTransformation('*'), replay(GuestPasswordVisualTransformation('*')))
    assertEquals(null, visualTransformationWire(GuestVisualTransformation.None))
    assertEquals(null, visualTransformationWire { GuestTransformedText(it, GuestOffsetMapping.Identity) })
  }

  /** A mask of the app's own: no typed character is drawn in the clear, not even before the guest has answered, whatever is typed or pasted. */
  @Test fun aMaskOfTheAppsOwnNeverShowsWhatIsTyped() = runComposeUiTest {
    val stars = GuestVisualTransformation { GuestTransformedText(GuestAnnotatedString("*".repeat(it.length)), GuestOffsetMapping.Identity) }
    val host = guestOnHost {
      var text by remember { mutableStateOf("") }
      GuestBasicTextField(value = text, onValueChange = { text = it }, visualTransformation = stars)
    }.also { hosts += it }
    setContent { Box(Modifier.size(400.dp, 400.dp)) { host.root.Render(null) } }
    pump(host, 5)
    val field = onAllNodes(hasSetTextAction())[0]
    field.requestFocus()
    pump(host, 3)
    var length = 0
    for (text in listOf("p", "a", "1", "-", "ss", "word 12", "ü", "7")) {
      field.performTextInput(text)
      length += text.length
      waitForIdle()
      assertEquals("*".repeat(length), drawn(field).text.text, "after '$text', before the answer")
      if (length % 2 == 0) pump(host, 4)
    }
  }

  /**
   * What a field holding [text] draws under [filter], which gives a character for each: after each of [edits], none of them answered (a guest that
   * is behind, or never answers again), and last after the answer. [drawn] checks that the accessibility text is the drawn one each time.
   */
  private fun held(text: String, edits: List<Step>, filter: (String) -> String): List<String> {
    val shown = mutableListOf<String>()
    val hiding = GuestVisualTransformation { GuestTransformedText(GuestAnnotatedString(filter(it.text)), GuestOffsetMapping.Identity) }
    runComposeUiTest {
      val host = guestOnHost {
        var value by remember { mutableStateOf(text) }
        GuestBasicTextField(value = value, onValueChange = { value = it }, visualTransformation = hiding)
      }.also { hosts += it }
      setContent { Box(Modifier.size(400.dp, 400.dp)) { host.root.Render(null) } }
      pump(host, 5)
      val field = onAllNodes(hasSetTextAction())[0]
      field.requestFocus()
      field.performTextInputSelection(TextRange(text.length))
      pump(host, 3)
      for (edit in edits) {
        edit.act(this, field)
        waitForIdle()
        shown += drawn(field).text.text
      }
      pump(host, 4)
      shown += drawn(field).text.text
    }
    return shown
  }

  /** Digits are hidden and signs are not: a digit typed after a sign looked like its neighbour, and was shown. */
  @Test fun aDigitAfterAVisibleSignIsNotShown() {
    val digits = Regex("\\d")
    // The first one is foreseen, and drawn as Compose draws it; the next ones are not.
    assertEquals(listOf("•••-•", "•••-", "•••-", "•••-•••"), held("123-", type("456")) { it.replace(digits, "•") })
    assertEquals(listOf("•••-", "•••-•••"), held("123-", paste("456")) { it.replace(digits, "•") })
  }

  /** What is not drawn yet is still there: after a tap at the end, and the End key, the next character comes after it. */
  @Test fun aTapAtTheEndIsAfterWhatIsNotDrawnYet() {
    val tap = listOf(Step("tap") { it.performTouchInput { click(centerRight - Offset(2f, 0f)) } })
    val end = press("End", Key.MoveEnd)
    val digits = Regex("\\d")
    // A field that hides something, and an ordinary one: numbers only, and a paste longer than it was asked about.
    for (move in listOf(tap, end)) {
      assertEquals("•••-••x", held("123-", paste("45") + move + type("x")) { it.replace(digits, "•") }.last())
      val long = "12345678901234567"
      assertEquals(long + "8", held("", paste(long) + move + type("8")) { text -> text.also { require(it.all(Char::isDigit)) } }.last())
    }
  }

  /** The last four are visible, so a single digit is, and a whole pasted (or autofilled) card number was. */
  @Test fun aPasteIsNotShownWhereOnlyTheLastFourAre() {
    val lastFour = { text: String -> "•".repeat(maxOf(text.length - 4, 0)) + text.takeLast(4) }
    assertEquals(listOf("", "", "•••••••••••••2421"), held("", paste("4242424242424242") + type("1"), lastFour))
    assertEquals(listOf("4242", "••••••••4242"), held("4242", paste("42424242"), lastFour))
    // One digit more is foreseen, and drawn as Compose draws it.
    assertEquals(listOf("•••••2421", "•••••2421"), held("42424242", type("1"), lastFour))
  }

  /** `j•••@x.com`: the first character is visible, the ones after it are not. */
  @Test fun aPasteAfterTheOneVisibleCharacterIsNotShown() {
    val address = { text: String -> text.mapIndexed { i, c -> if (i > 0 && (text.indexOf('@') !in 0..i)) '•' else c }.joinToString("") }
    assertEquals(listOf("j", "j•••@x.com"), held("j", paste("ane@x.com"), address))
  }

  /** Filters that hide by place: from the fourth character on, and all but the last typed one. */
  @Test fun whatIsHiddenAtSomePlacesOnlyIsNotShownAhead() {
    assertEquals(listOf("ab", "abc•••"), held("ab", paste("cdef")) { it.take(3) + "•".repeat(maxOf(it.length - 3, 0)) })
    val last = { text: String -> "•".repeat(maxOf(text.length - 1, 0)) + text.takeLast(1) }
    assertEquals(listOf("p", "", "", "••s"), held("", type("pas"), last))
    assertEquals(listOf("", "•••••t"), held("", paste("secret"), last))
  }

  @Composable
  private fun Broken(features: Set<String>) {
    val broken = GuestVisualTransformation {
      GuestTransformedText(
        GuestAnnotatedString(it.text + "!"),
        object : GuestOffsetMapping {
          override fun originalToTransformed(offset: Int) = offset * 9
          override fun transformedToOriginal(offset: Int) = -offset
        },
      )
    }
    CompositionLocalProvider(LocalHostFeatures provides features) {
      var text by remember { mutableStateOf("abc") }
      GuestBasicTextField(value = text, onValueChange = { text = it }, visualTransformation = broken)
    }
  }

  /** Compose throws for an offset outside the text, and so does the guest of a debug host, with Compose's message. */
  @Test fun aWrongMappingThrowsOnADebugHost() {
    val e = assertFailsWith<IllegalStateException> { guestOnHost { Broken(setOf(KeliverHostFeatures.ANIMATION_AUDIT_1)) }.close() }
    assertEquals("OffsetMapping.originalToTransformed returned invalid mapping: 1 -> 9 is not in range of transformed text [0, 4]", e.message)
  }

  /** In a release host the offset is moved to the text's end, reported once and without the text; the field can be used. */
  @Test fun aWrongMappingIsReportedOnceInAReleaseHostAndTheFieldWorks() = runComposeUiTest {
    val reports = mutableListOf<String>()
    val sink = AnimationMismatches.sink
    AnimationMismatches.reset()
    AnimationMismatches.sink = { reports += it }
    try {
      val host = guestOnHost { Broken(emptySet()) }.also { hosts += it }
      setContent { Box(Modifier.size(400.dp, 400.dp)) { host.root.Render(null) } }
      pump(host, 5)
      val field = onAllNodes(hasSetTextAction())[0]
      field.requestFocus()
      for (at in 0..3) field.performTextInputSelection(TextRange(0, at))
      field.performTextInputSelection(TextRange(3))
      field.performTextInput("d")
      field.performKeyInput { pressKey(Key.DirectionLeft) }
      field.performTextInput("e")
      waitForIdle()
      pump(host, 5)
      val drawn = drawn(field).text.text
      assertTrue(drawn.endsWith("!") && 'd' in drawn && 'e' in drawn, drawn)
      assertEquals(1, reports.size, reports.toString())
      assertTrue("OffsetMapping" in reports.single() && "abc" !in reports.single(), reports.single())
    } finally {
      AnimationMismatches.sink = sink
      AnimationMismatches.reset()
    }
  }

  /** What an app writes is what Compose takes: nothing in the guest's copy is not in the native one but the imports. */
  @Test fun theTwoCopiesAreOneSource() {
    val root = "src/jvmTest/kotlin/dev/keliver/compose/core/composeui/formatted"
    val native = File("$root/native/FormattedFields.kt").readText()
    val guest = File("$root/guest/FormattedFields.kt").readText()
    fun imports(text: String) = text.lines().filter { it.startsWith("import ") }.map { it.replace("dev.keliver.compose.", "androidx.compose.") }.sorted()
    fun body(text: String) = text.lines().filterNot { it.startsWith("import ") || it.startsWith("package ") }
    assertEquals(imports(native), imports(guest))
    assertEquals(body(native), body(guest))
  }
}
