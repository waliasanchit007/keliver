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
      import dev.keliver.compose.material3.TabRow
      import dev.keliver.compose.ui.Modifier
      fun bad() {
        LinearProgressIndicator(progress = { 0.4f })
        Modifier.offset { error("") }
        TabRow(selectedTabIndex = 0, indicator = {}) {}
      }
      """.trimIndent(),
    )
    assertEquals(ExitCode.COMPILATION_ERROR, code, text)
    // K12, a Float: MS4-16 generates the indeterminate indicators, and this Material 3 hides the plain-value overload,
    // so the message names the indeterminate ones, animateFloatAsState and MS4-51b.
    assertTrue(Regex("""Snippet\.kt:6:.*Keliver: not yet.*'progress'.*\(K12\).*MS4-51b.*animateFloatAsState.*indeterminate""").containsMatchIn(text), text)
    // K12, an IntOffset: Dp values (not a Float), and no mention of 0.4f.
    val offsetLine = text.lines().first { "Snippet.kt:7:" in it }
    assertTrue("Keliver: 'offset'" in offsetLine && "(K12)" in offsetLine && "Modifier.offset(x = 8.dp, y = 4.dp)" in offsetLine && "0.4f" !in offsetLine, offsetLine)
    assertTrue("reads host measurements synchronously" !in offsetLine, "MS4-07's text for a per-frame value was wrong: $offsetLine")
    // K7: a composable the host chooses.
    assertTrue(Regex("""Snippet\.kt:8:.*If you pass 'indicator':.*\(K7\).*cannot choose a composable""").containsMatchIn(text), text)
  }

  /**
   * MS4-17 (review of #383, M1): a `*Defaults` factory ERROR stub keeps a default for every defaulted parameter, so a
   * call that passes one colour gets the curated message, not "No value passed" for 40 others; and
   * `TextFieldDefaults.colors` (its `selectionColors` dropped) is generated, so a field can be styled.
   */
  @Test fun aFactoryStubAnswersWithItsMessageAndTextFieldColorsAreGenerated() {
    val (code, text) = compile(
      """
      import dev.keliver.compose.material3.OutlinedTextFieldDefaults
      import dev.keliver.compose.material3.SwitchDefaults
      import dev.keliver.compose.material3.TextFieldDefaults
      import dev.keliver.compose.ui.graphics.Color
      fun styled() {
        TextFieldDefaults.colors(focusedContainerColor = Color.Red)
        OutlinedTextFieldDefaults.colors(focusedBorderColor = Color.Red)
        SwitchDefaults.colors(checkedTrackColor = Color.Red)
      }
      """.trimIndent(),
    )
    assertEquals(ExitCode.COMPILATION_ERROR, code, text)
    assertTrue(text.lines().none { "Snippet.kt:6:" in it || "Snippet.kt:7:" in it }, "the text-field colours compile: $text")
    val switchLine = text.lines().first { "Snippet.kt:8:" in it }
    assertTrue("Keliver:" in switchLine && "No value passed" !in switchLine, switchLine)
  }

  /**
   * Review of #351b, item 2: a stub whose slot parameter is OPTIONAL also catches calls that never passed it, so its
   * message must not tell the caller to "leave out" what they left out. `TabRow(selectedTabIndex) { }` is the usual call.
   */
  @Test fun anOptionalSlotParameterTheCallerOmittedIsNotNamedAsTheProblem() {
    val (code, text) = compile(
      """
      import dev.keliver.compose.material3.TabRow
      fun omitted() {
        TabRow(selectedTabIndex = 0) {}
        TabRow(selectedTabIndex = 0, indicator = {}) {}
      }
      """.trimIndent(),
    )
    assertEquals(ExitCode.COMPILATION_ERROR, code, text)
    val omitted = text.lines().first { "Snippet.kt:3:" in it }
    assertTrue("not in the generated API" in omitted, omitted)
    assertTrue("Keliver: 'indicator'" !in omitted, omitted)
    val passed = text.lines().first { "Snippet.kt:4:" in it }
    assertTrue("If you pass 'indicator'" in passed && "(K7)" in passed, passed)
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
