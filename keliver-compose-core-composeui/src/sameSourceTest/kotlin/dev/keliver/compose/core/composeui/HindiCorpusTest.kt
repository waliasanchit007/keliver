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
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * NF5 A4b, the Hindi corpus (docs/SHOW_BEFORE_COMPUTE.md I4, "As built (A4a), and a limit it found";
 * docs/NF5_HINDI_CORPUS.md): which Devanagari texts the generated `Text` can promise a same-height `Shell`
 * placeholder for, on the font stack this test runs on. A text it cannot promise one for answers
 * `null` to `TextLines`, so the recorder stores nothing and says `notMeasured:height:<tag>`; this test
 * counts those, per width, font scale and `maxLines`, and writes the table to
 * `nf5/hindi-corpus-<platform>.txt` next to the other artifacts. The owner decides what to do with
 * Devanagari from that table (the desktop result is what A4a measured; the check runs on the device
 * when recording, so the A12 and the iOS simulator are measured with this same test, which lives in
 * the source set the JVM and the iOS simulator share). Ported from the prototype to the core group (MS4-40 S3).
 *
 * What it asserts is the contract, not the count: (1) a Latin control is always recorded; (2) every
 * Devanagari text is either recorded with a placeholder of exactly its height, or blocked with the
 * reason `height` (never silently wrong); (3) nothing throws.
 */
@OptIn(ExperimentalTestApi::class, KeliverFrameWidgetApi::class)
class HindiCorpusTest {
  private class Case(val kind: String, val text: String)

  private fun corpus(): List<Case> {
    val sentences = listOf(
      "नमस्ते दुनिया",
      "आपका ऑर्डर भेज दिया गया है",
      "भुगतान सफल रहा, धन्यवाद",
      "क्षत्रिय ज्ञान श्रद्धा त्रिशूल द्वारा",
      "कृपया अपना पासवर्ड दर्ज करें और आगे बढ़ें",
      "१२३४५ ६७८९० ₹१,२५०.००",
    )
    val latin = listOf("Your order has been shipped", "Payment successful, thank you")
    fun repeatTo(base: String, length: Int) = generateSequence { base }.take(length).joinToString(" ").take(length)
    return buildList {
      for (length in listOf(12, 40, 150, 400)) {
        sentences.forEachIndexed { i, s -> add(Case("hindi-$i/$length", repeatTo(s, length))) }
        latin.forEachIndexed { i, s -> add(Case("latin-$i/$length", repeatTo(s, length))) }
      }
    }
  }

  private fun ComposeUiTest.height(tag: String): Int = onNodeWithTag(tag).fetchSemanticsNode().size.height

  private fun ComposeUiTest.change(block: () -> Unit) {
    runOnIdle {
      block()
      Snapshot.sendApplyNotifications()
    }
    waitForIdle()
  }

  @Test fun hindiTextIsRecordedExactlyOrBlockedForItsHeight() = runComposeUiTest {
    // Core's `Text(String)` renderer (the prototype's was `ComposeUiGenText2`, the same Compose call).
    val original = ComposeUiGenText1().apply { text(" ") }
    val shell = ComposeUiGenText1().apply { text(" ") }
    var width by mutableStateOf(120.dp)
    var scale by mutableStateOf(1f)
    setContent {
      CompositionLocalProvider(LocalDensity provides Density(1f, scale), LocalFrameListening provides FrameListening { true }) {
        MaterialTheme {
          Column(Modifier.width(width)) {
            Box(Modifier.wrapContentHeight(unbounded = true)) { Box(Modifier.testTag("original")) { original.value(Modifier) } }
            Box(Modifier.wrapContentHeight(unbounded = true)) { Box(Modifier.testTag("shell")) { shell.value(Modifier) } }
          }
        }
      }
    }
    waitForIdle()

    var recorded = 0
    var blocked = 0
    val blockedByReason = mutableMapOf<String, Int>()
    val rows = mutableListOf<String>()
    var latinBlocked = 0
    var wrong = 0
    for (w in listOf(120, 240, 360)) {
      for (fontScale in listOf(1f, 1.3f)) {
        change {
          width = w.dp
          scale = fontScale
        }
        for (maxLines in listOf(Int.MAX_VALUE, 1, 2)) {
          var hindiRecorded = 0
          var hindiBlocked = 0
          for (case in corpus()) {
            change {
              original.maxLines(maxLines)
              original.text(case.text)
            }
            val lines = original.lines(1)?.single()
            val isHindi = case.kind.startsWith("hindi")
            if (lines == null) {
              val reason = original.unmeasuredReason(1) ?: "plain"
              if (isHindi) {
                hindiBlocked++
                blocked++
                blockedByReason[reason] = (blockedByReason[reason] ?: 0) + 1
              } else {
                latinBlocked++
              }
              continue
            }
            change {
              shell.maxLines(maxLines)
              shell.text(lines.joinToString("\n") { PlaceholderText.line(it.placeholderChars) })
            }
            if (height("original") != height("shell")) wrong++
            if (isHindi) {
              hindiRecorded++
              recorded++
            }
          }
          rows += "width=$w fontScale=$fontScale maxLines=${if (maxLines == Int.MAX_VALUE) "unlimited" else maxLines}: " +
            "devanagari recorded $hindiRecorded, blocked $hindiBlocked"
        }
      }
    }
    val report = buildList {
      add("Hindi corpus on this font stack (docs/NF5_HINDI_CORPUS.md)")
      addAll(rows)
      add("total devanagari: recorded $recorded, blocked $blocked; blocked by reason: ${blockedByReason.toList().sortedBy { it.first }}")
      add("latin control blocked: $latinBlocked; placeholders of a different height than their text: $wrong")
    }
    report.forEach(::println)
    writeArtifact("nf5/hindi-corpus-${platformName()}.txt", report.joinToString("\n", postfix = "\n").encodeToByteArray())

    assertEquals(0, latinBlocked, "a Latin text is always recorded")
    assertEquals(0, wrong, "a placeholder the widget promised is exactly as tall as its text")
    assertTrue(blockedByReason.keys.all { it == "height" || it == "plain" }, "blocked only for a reason the recorder reports: $blockedByReason")
  }
}

/** "jvm" or "ios", for the artifact's name. */
internal expect fun platformName(): String
