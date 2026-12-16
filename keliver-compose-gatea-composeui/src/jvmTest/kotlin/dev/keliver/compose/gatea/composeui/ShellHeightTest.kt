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
package dev.keliver.compose.gatea.composeui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import dev.keliver.widget.KeliverFrameWidgetApi
import dev.keliver.widget.PlaceholderText
import dev.keliver.widget.compose.FrameListening
import dev.keliver.widget.compose.LocalFrameListening
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * NF5 A4a, invariant I4's height equality (docs/SHOW_BEFORE_COMPUTE.md I4): for the prototype's
 * text-bearing widget (`Text`), the original text and its `Shell` placeholder, laid out at widths of
 * 120, 240 and 360 dp, font scales 1.0 and 1.3, with `maxLines` unlimited, 1 and 2, over a seeded
 * corpus of 1 to 400 characters (long words, digits, mixed scripts, texts made mostly of narrow
 * letters and of wide ones) have equal heights to the pixel. The placeholder is built as the fold
 * builds it: one `PlaceholderText.line` per laid-out line, from the widget's own `TextLines`.
 *
 * The test of the test: a placeholder with one line too many, or too few, is not equal.
 */
@OptIn(ExperimentalTestApi::class, KeliverFrameWidgetApi::class)
class ShellHeightTest {
  private class Case(val kind: String, val text: String)

  private class Heights(val original: Int, val shell: Int, val lines: Int)

  private fun corpus(): List<Case> {
    val random = Random(2026_11_29)
    fun pick(alphabet: String, length: Int, spaceEvery: Int = 0): String = buildString {
      while (length > this.length) {
        append(alphabet[random.nextInt(alphabet.length)])
        if (spaceEvery > 0 && random.nextInt(spaceEvery) == 0 && this.length < length) append(' ')
      }
    }.take(length)

    val lengths = listOf(1, 7, 40, 150, 400)
    val kinds = listOf<Pair<String, (Int) -> String>>(
      "words" to { n -> pick("abcdefghijklmnopqrstuvwxyz", n, 6) },
      "longWord" to { n -> pick("abcdefghijklmnopqrstuvwxyz", n) },
      "digits" to { n -> pick("0123456789", n, 9) },
      "mixedScripts" to { n -> pick("abcdeнпрстуабвгд你好世界नमस्ते", n, 7) },
      "narrow" to { n -> pick("ilj1|.,;:'!t", n, 12) },
      "wide" to { n -> pick("WMmw@%漢字日本語", n, 8) },
      "lines" to { n -> pick("abc def", n, 5).chunked(13).joinToString("\n") },
    )
    return buildList { for (length in lengths) for ((kind, make) in kinds) add(Case("$kind/$length", make(length))) }
  }

  private fun ComposeUiTest.height(tag: String): Int = onNodeWithTag(tag).fetchSemanticsNode().size.height

  private fun ComposeUiTest.change(block: () -> Unit) {
    runOnIdle {
      block()
      Snapshot.sendApplyNotifications()
    }
    waitForIdle()
  }

  /** Lays [case] out in the original, builds the placeholder from what it reports, lays that out. */
  private fun ComposeUiTest.measure(original: ComposeUiGenText2, shell: ComposeUiGenText2, case: Case, maxLines: Int, shellLine: (Int) -> Int = { it }): Heights? {
    change {
      original.maxLines(maxLines)
      original.text(case.text)
    }
    // Null: the widget could not promise a placeholder of this height, so the write is blocked.
    val lines = original.lines(1)?.single() ?: return null
    val placeholder = lines.joinToString("\n") { PlaceholderText.line(shellLine(it.placeholderChars)) }
    change {
      shell.maxLines(maxLines)
      shell.text(placeholder)
    }
    return Heights(height("original"), height("shell"), lines.size)
  }

  /** The cases that differ, and (in [blocked]) the kinds of text the widget would not record. */
  private fun run(shellLine: (Int) -> Int, blocked: MutableSet<String> = mutableSetOf(), check: (String, Heights) -> String?): List<String> {
    val failures = mutableListOf<String>()
    runComposeUiTest {
      val original = ComposeUiGenText2().apply { text(" ") }
      val shell = ComposeUiGenText2().apply { text(" ") }
      var width by mutableStateOf(120.dp)
      var scale by mutableStateOf(1f)
      setContent {
        // A recorder is listening: the texts hook their layout (without one they pass no onTextLayout).
        CompositionLocalProvider(LocalDensity provides Density(1f, scale), LocalFrameListening provides FrameListening { true }) {
          // As an app draws it: Material's typography (its styles set a line height).
          MaterialTheme {
            // Unbounded in height: the window is only so tall, and the second text must not be cut by it.
            Column(Modifier.width(width)) {
              Box(Modifier.wrapContentHeight(unbounded = true)) { Box(Modifier.testTag("original")) { original.value(Modifier) } }
              Box(Modifier.wrapContentHeight(unbounded = true)) { Box(Modifier.testTag("shell")) { shell.value(Modifier) } }
            }
          }
        }
      }
      waitForIdle()
      for (w in listOf(120, 240, 360)) {
        for (fontScale in listOf(1f, 1.3f)) {
          change {
            width = w.dp
            scale = fontScale
          }
          for (case in corpus()) {
            for (maxLines in listOf(Int.MAX_VALUE, 1, 2)) {
              val heights = measure(original, shell, case, maxLines, shellLine)
              if (heights == null) {
                blocked += case.kind.substringBefore('/')
                continue
              }
              check("${case.kind} width=$w scale=$fontScale maxLines=$maxLines", heights)?.let(failures::add)
            }
          }
        }
      }
    }
    return failures
  }

  @Test fun aPlaceholderHasTheHeightOfItsText() {
    val blocked = mutableSetOf<String>()
    val failures = run({ it }, blocked) { what, h ->
      if (h.original == h.shell) null else "$what: original ${h.original} px, shell ${h.shell} px, ${h.lines} lines"
    }
    assertTrue(failures.isEmpty(), "${failures.size} cases differ, first ones:\n" + failures.take(25).joinToString("\n"))
    // What the widget will not promise a placeholder for is only the text of a script whose font has
    // taller line metrics than the placeholder's (the corpus's Devanagari): the write is blocked, the
    // height never moves. Every other kind of text is recorded.
    // Which script that is depends on the machine's fonts: a Mac has the taller Devanagari font, a
    // Linux CI runner (CI R1, linux-build) has none, so nothing is blocked there. Exact on a Mac,
    // "nothing but that" elsewhere.
    if (System.getProperty("os.name").startsWith("Mac")) {
      assertEquals(setOf("mixedScripts"), blocked)
    } else {
      assertTrue(setOf("mixedScripts").containsAll(blocked), "blocked: $blocked")
    }
  }

  /** The test can fail: a placeholder with a line too many is taller for a text of more than one line. */
  @Test fun aShellWithTheWrongLineCountIsCaught() {
    val failures = run({ it * 4 }) { what, h ->
      if (h.original != h.shell) "$what" else null
    }
    assertTrue(failures.isNotEmpty(), "a placeholder four times too long must differ somewhere")
    assertEquals(true, failures.any { "words/400" in it })
  }
}
