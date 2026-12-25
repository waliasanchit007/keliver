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

import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.runComposeUiTest
import java.io.ByteArrayOutputStream
import java.io.PrintStream
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import org.jetbrains.kotlin.cli.common.ExitCode
import org.jetbrains.kotlin.cli.jvm.K2JVMCompiler

/**
 * MS4-09 (review of #351, H2): a function-typed parameter the generator does not build fails with the message
 * of its KIND, and the alternative fits the parameter's type. The snippets are compiled against the GENERATED
 * guest stubs (not against `slotMessage()`), in the forms a screen writes them.
 */
@OptIn(ExperimentalTestApi::class)
class SlotStubMessageTest {
  private fun compile(source: String): Pair<ExitCode, String> {
    val dir = Files.createTempDirectory("keliver-slot-stub")
    val file = dir.resolve("Snippet.kt").also { Files.writeString(it, source) }
    val out = ByteArrayOutputStream()
    val code = K2JVMCompiler().exec(
      PrintStream(out),
      file.toString(),
      "-d",
      dir.resolve("out").toString(),
      "-classpath",
      System.getProperty("java.class.path"),
      "-no-stdlib",
      "-no-reflect",
    )
    return code to out.toString()
  }

  @Test fun everyKindNamesItsOwnAlternativeInTheTypeOfTheParameter() {
    val (code, text) = compile(
      """
      import dev.keliver.compose.foundation.layout.offset
      import dev.keliver.compose.material3.LinearProgressIndicator
      import dev.keliver.compose.material3.SnackbarHost
      import dev.keliver.compose.ui.Modifier
      import dev.keliver.compose.ui.graphics.Color
      import dev.keliver.compose.ui.graphics.takeOrElse
      import dev.keliver.compose.ui.unit.IntOffset
      @androidx.compose.runtime.Composable fun bad() {
        LinearProgressIndicator(progress = { 0.4f })
        Modifier.offset { IntOffset(8, 4) }
        SnackbarHost(dev.keliver.compose.material3.SnackbarHostState(), snackbar = {})
        Color.Red.takeOrElse { Color.Blue }
      }
      """.trimIndent(),
    )
    assertEquals(ExitCode.COMPILATION_ERROR, code, text)
    // MS4-51b binds these two K12 parameters: they compile (the guest probes the lambda at its first composition).
    assertTrue(text.lines().none { "Snippet.kt:9:" in it || "Snippet.kt:10:" in it }, "progress = { } and offset { } compile: $text")
    // K7: a composable the host chooses, still a compile error (MS4-51b's gate).
    assertTrue(Regex("""Snippet\.kt:11:.*Keliver: 'snackbar':.*\(K7\).*cannot choose a composable""").containsMatchIn(text), text)
    // A K12 parameter no slice binds (`takeOrElse`'s `() -> Color`): the declaration's own message says what to write instead.
    val colorLine = text.lines().firstOrNull { "Snippet.kt:12:" in it }
    assertTrue(colorLine != null && "'block'" in colorLine && "if (value.isSpecified) value else other" in colorLine, text)
  }

  /** MS4-51b's gate: a K7 slot whose TYPE has a host-state parameter (a custom slider thumb) still fails to compile with its message. */
  @Test fun aSlotWhoseTypeHasAHostStateParameterStillFailsToCompile() {
    val (code, text) = compile(
      """
      import dev.keliver.compose.material3.Slider
      @androidx.compose.runtime.Composable fun bad() {
        Slider(value = 0.5f, onValueChange = {}, thumb = { })
      }
      """.trimIndent(),
    )
    assertEquals(ExitCode.COMPILATION_ERROR, code, text)
    // The message is MS4-17c's (#414): the K7 slot stays an error by design.
    assertTrue(Regex("""Snippet\.kt:3:.*Keliver: not generated, by design \(K7\):.*thumb/track slot that is handed one""").containsMatchIn(text), text)
  }

  /**
   * MS4-17 (review of #383, M1): a `*Defaults` factory ERROR stub keeps a default for every defaulted parameter, so a
   * call that passes one colour gets the curated message, not "No value passed" for 40 others; and
   * `TextFieldDefaults.colors` (its `selectionColors` dropped) is generated, so a field can be styled.
   */
  @Test fun aFactoryStubAnswersWithItsMessageAndTextFieldColorsAreGenerated() {
    val (code, text) = compile(
      """
      import dev.keliver.compose.material3.AssistChipDefaults
      import dev.keliver.compose.material3.OutlinedTextFieldDefaults
      import dev.keliver.compose.material3.SwitchDefaults
      import dev.keliver.compose.material3.TextFieldDefaults
      import dev.keliver.compose.ui.graphics.Color
      fun styled() {
        TextFieldDefaults.colors(focusedContainerColor = Color.Red)
        OutlinedTextFieldDefaults.colors(focusedBorderColor = Color.Red)
        SwitchDefaults.colors(checkedTrackColor = Color.Red)
        AssistChipDefaults.assistChipBorder(enabled = true, borderColor = Color.Red)
      }
      """.trimIndent(),
    )
    assertEquals(ExitCode.COMPILATION_ERROR, code, text)
    // MS4-17f (§30.3): the switch's colours are generated now too, so only the chip border (a token default that cannot be read) stays an error.
    assertTrue(text.lines().none { "Snippet.kt:7:" in it || "Snippet.kt:8:" in it || "Snippet.kt:9:" in it }, "the text-field and switch colours compile: $text")
    val chipLine = text.lines().first { "Snippet.kt:10:" in it }
    assertTrue("Keliver:" in chipLine && "No value passed" !in chipLine, chipLine)
  }

  /**
   * Review of #351b, item 2: a stub whose slot parameter is OPTIONAL also catches calls that never passed it, so its
   * message must not tell the caller to "leave out" what they left out. (It was `TabRow(selectedTabIndex) { }` until the tab rows
   * were generated; `ExpandedFullScreenSearchBar` is a stub with an optional `windowInsets` slot of the K13 kind. The window-insets
   * work will generate that parameter: pick another stub with an optional slot of a kind message then.)
   */
  @Test fun anOptionalSlotParameterTheCallerOmittedIsNotNamedAsTheProblem() {
    val (code, text) = compile(
      """
      import dev.keliver.compose.material3.ExpandedFullScreenSearchBar
      fun omitted() {
        ExpandedFullScreenSearchBar(state = 0, inputField = {}) {}
        ExpandedFullScreenSearchBar(state = 0, inputField = {}, windowInsets = { 0 }) {}
      }
      """.trimIndent(),
    )
    assertEquals(ExitCode.COMPILATION_ERROR, code, text)
    val omitted = text.lines().first { "Snippet.kt:3:" in it }
    assertTrue("not in the generated API" in omitted, omitted)
    assertTrue("Keliver: 'windowInsets'" !in omitted, omitted)
    val passed = text.lines().first { "Snippet.kt:4:" in it }
    assertTrue("If you pass 'windowInsets'" in passed && "(K13)" in passed, passed)
  }

  /**
   * MS4-20c: `AnimatedContent`, the K5 example of #351's review low (the required `content` named before the optional
   * `transitionSpec`), is now built, so it compiles; the K5 stub that remains is the `Transition<S>` extension, which
   * names its alternative (docs/COMPOSE_GENERATOR_DESIGN.md §36).
   */
  @Test fun animatedContentCompilesAndTheTransitionExtensionIsAnErrorWithItsAlternative() {
    val (okCode, okText) = compile(
      """
      import dev.keliver.compose.animation.AnimatedContent
      import androidx.compose.runtime.Composable
      @Composable fun good() {
        AnimatedContent(targetState = 1) { }
      }
      """.trimIndent(),
    )
    assertEquals(ExitCode.OK, okCode, okText)
    val (code, text) = compile(
      """
      import dev.keliver.compose.animation.AnimatedContent
      import dev.keliver.compose.animation.core.updateTransition
      import androidx.compose.runtime.Composable
      @Composable fun bad() {
        updateTransition(1).AnimatedContent(content = { })
      }
      """.trimIndent(),
    )
    assertEquals(ExitCode.COMPILATION_ERROR, code, text)
    assertTrue("Transition.AnimatedContent" in text && "§36" in text, text)
  }

  /** §58: a `VisualTransformation` of the screen's own compiles, as a class, an object and a lambda, with no opt-in. */
  @Test fun aVisualTransformationOfTheScreensOwnCompiles() {
    val (code, text) = compile(
      """
      import androidx.compose.runtime.Composable
      import androidx.compose.runtime.remember
      import dev.keliver.compose.material3.TextField
      import dev.keliver.compose.ui.text.AnnotatedString
      import dev.keliver.compose.ui.text.input.OffsetMapping
      import dev.keliver.compose.ui.text.input.PasswordVisualTransformation
      import dev.keliver.compose.ui.text.input.TransformedText
      import dev.keliver.compose.ui.text.input.VisualTransformation
      fun good(hidden: Boolean): VisualTransformation = if (hidden) PasswordVisualTransformation() else VisualTransformation.None
      class Shout : VisualTransformation {
        override fun filter(text: AnnotatedString) = TransformedText(AnnotatedString(text.text.uppercase()), OffsetMapping.Identity)
      }
      object Phone : VisualTransformation {
        override fun filter(text: AnnotatedString) = TransformedText(
          AnnotatedString("+91 ") + text,
          object : OffsetMapping {
            override fun originalToTransformed(offset: Int) = offset + 4
            override fun transformedToOriginal(offset: Int) = (offset - 4).coerceAtLeast(0)
          },
        )
      }
      @Composable fun Screen() {
        val quoted = remember { VisualTransformation { TransformedText(it, OffsetMapping.Identity) } }
        TextField(value = "", onValueChange = { }, visualTransformation = Shout())
        TextField(value = "", onValueChange = { }, visualTransformation = Phone)
        TextField(value = "", onValueChange = { }, visualTransformation = quoted)
        TextField(value = "", onValueChange = { }, visualTransformation = { TransformedText(it, OffsetMapping.Identity) })
      }
      """.trimIndent(),
    )
    assertEquals(ExitCode.OK, code, text)
  }

  /** The guest's `rememberSwipeToDismissBoxState(initialValue)` hides no stub: each argument it lacks reaches the message. */
  @Test fun swipeToDismissArgumentsTheGuestLacksReachTheMessage() {
    val (okCode, okText) = compile(
      """
      import dev.keliver.compose.material3.SwipeToDismissBoxValue
      import dev.keliver.compose.material3.rememberSwipeToDismissBoxState
      import androidx.compose.runtime.Composable
      @Composable fun good() {
        rememberSwipeToDismissBoxState()
        rememberSwipeToDismissBoxState(SwipeToDismissBoxValue.Settled)
        rememberSwipeToDismissBoxState(initialValue = SwipeToDismissBoxValue.Settled)
      }
      """.trimIndent(),
    )
    assertEquals(ExitCode.OK, okCode, okText)
    val (code, text) = compile(
      """
      import dev.keliver.compose.material3.SwipeToDismissBoxValue
      import dev.keliver.compose.material3.rememberSwipeToDismissBoxState
      import androidx.compose.runtime.Composable
      @Composable fun bad() {
        rememberSwipeToDismissBoxState(confirmValueChange = { true })
        rememberSwipeToDismissBoxState(positionalThreshold = { it / 2 })
        rememberSwipeToDismissBoxState(SwipeToDismissBoxValue.Settled, { true })
        rememberSwipeToDismissBoxState(initialValue = SwipeToDismissBoxValue.Settled, confirmValueChange = { true })
      }
      """.trimIndent(),
    )
    assertEquals(ExitCode.COMPILATION_ERROR, code, text)
    for (line in 5..8) {
      assertTrue(text.lines().any { "Snippet.kt:$line:" in it && "onDismiss = { value" in it }, "line $line: $text")
    }
  }

  /**
   * Maintainer ruling on #351: an `innerPadding` handle that reaches the host where it has no padding for it
   * (stale, or out of its slot) never crashes the host: it is reported once and draws zero padding.
   */
  @Test fun aPaddingHandleUsedOutsideItsSlotReportsAndDrawsZeroPadding() = runComposeUiTest {
    val reports = mutableListOf<String>()
    val oldSink = GeneratedMismatches.sink
    GeneratedMismatches.reset()
    GeneratedMismatches.sink = { reports += it }
    try {
      var resolved: androidx.compose.foundation.layout.PaddingValues? = null
      setContent {
        resolved = resolveHostPadding(42)
        resolveHostPadding(42) // a second read reports nothing more
      }
      waitForIdle()
      assertEquals(androidx.compose.foundation.layout.PaddingValues(0.dpForTest()), resolved)
      assertEquals(1, reports.size, reports.toString())
      assertTrue("innerPadding" in reports[0] && "42" in reports[0] && "zero padding" in reports[0], reports[0])
    } finally {
      GeneratedMismatches.sink = oldSink
      GeneratedMismatches.reset()
    }
  }

  @Test fun aPaddingHandleInsideItsSlotResolves() = runComposeUiTest {
    var resolved: androidx.compose.foundation.layout.PaddingValues? = null
    val padding = androidx.compose.foundation.layout.PaddingValues(7.dpForTest())
    setContent {
      ProvideHostPadding(42, padding) { resolved = resolveHostPadding(42) }
    }
    waitForIdle()
    assertEquals(padding, resolved)
  }

  private fun Int.dpForTest() = androidx.compose.ui.unit.Dp(toFloat())
}
