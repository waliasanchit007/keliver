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
@file:OptIn(ExperimentalTestApi::class, KeliverGeneratedApi::class)

package dev.keliver.compose.core.composeui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.ParagraphStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.input.VisualTransformation
import dev.keliver.compose.wire.AnnotatedStringWire
import dev.keliver.compose.wire.KeliverGeneratedApi
import dev.keliver.compose.wire.TransformedTextWire
import kotlin.random.Random
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue
import kotlin.time.measureTime
import kotlinx.serialization.json.Json

/**
 * Paragraph styles that cross: Compose's `AnnotatedString` throws for them, a wire can hold them (a guest's bug), and a host must not crash. The
 * ones Compose would throw for are left out, in a `Text` and in a field with an app's own `VisualTransformation`, and no other.
 */
class ParagraphOverlapTest {
  private val reports = mutableListOf<String>()
  private val sink = GeneratedMismatches.sink

  @BeforeTest fun capture() {
    GeneratedMismatches.reset()
    GeneratedMismatches.sink = { reports += it }
  }

  @AfterTest fun restore() {
    GeneratedMismatches.sink = sink
    GeneratedMismatches.reset()
  }

  private val text = "secret"

  private fun json(ranges: List<IntRange>) = """["$text",[${ranges.joinToString(",") { """["p",${it.first},${it.last},{}]""" }}]]"""

  private fun compose(ranges: List<IntRange>): AnnotatedString = buildAnnotatedString {
    append(text)
    for (range in ranges) addStyle(ParagraphStyle(), range.first, range.last)
  }

  private fun AnnotatedString.ranges() = paragraphStyles.map { it.start..it.end }

  @Test fun composeThrowsForTwoThatCross() {
    val e = assertFailsWith<IllegalArgumentException> { compose(listOf(0..4, 2..6)) }
    assertTrue("overlap" in e.message.orEmpty(), e.message)
  }

  @Test fun onlyWhatComposeThrowsForIsLeftOut() {
    val random = Random(59)
    val cases = List(600) {
      List(random.nextInt(1, 5)) {
        val start = random.nextInt(text.length + 1)
        start..random.nextInt(start, text.length + 1)
      }
    }
    val texts = mutableListOf<AnnotatedString>()
    val fields = mutableListOf<VisualTransformation>()
    runComposeUiTest {
      setContent {
        texts.clear()
        fields.clear()
        for (case in cases) {
          texts += rememberHostAnnotatedString(AnnotatedStringWire(Json.parseToJsonElement(json(case)))) {}
          fields += rememberHostVisualTransformation(TransformedTextWire(Json.parseToJsonElement("""{"t":${json(case)}}""")), text)
        }
      }
      waitForIdle()
    }
    var thrown = 0
    for ((index, case) in cases.withIndex()) {
      val kept = texts[index].ranges()
      val native = runCatching { compose(case) }.getOrNull()
      if (native != null) assertEquals(native.ranges(), kept, "$case") else thrown++
      if (native == null) assertTrue(kept.isNotEmpty() && kept.size < case.size, "$case: $kept")
      assertEquals(kept, fields[index].filter(AnnotatedString(text)).text.ranges(), "$case in a field")
      // Two can touch, or start together, once characters are gone: every edit of the field's text draws, too.
      for (start in 0..text.length) {
        for (end in start..text.length) {
          for (typed in listOf("", "x", "xyz")) {
            fields[index].filter(AnnotatedString(text.replaceRange(start, end, typed)))
          }
        }
      }
    }
    assertTrue(thrown > 50, "$thrown of ${cases.size} throw in Compose")
    assertEquals(1, reports.size, reports.toString())
    assertTrue(text !in reports.single(), reports.single())
  }

  /**
   * 100,000 paragraph styles that each cross the one before: read in a moment (a set of the dropped ones, not a list lookup per
   * annotation), and only the first [ParsedAnnotatedString.MAX_ANNOTATIONS] of them, reported once.
   */
  @Test fun manyCrossingParagraphsAreReadFastAndCapped() {
    val count = 100_000
    val long = "x".repeat(count + 2)
    val wire = """["$long",[${(0 until count).joinToString(",") { """["p",$it,${it + 2},{}]""" }}]]"""
    var built: AnnotatedString? = null
    val took = measureTime {
      runComposeUiTest {
        setContent { built = rememberHostAnnotatedString(AnnotatedStringWire(Json.parseToJsonElement(wire))) {} }
        waitForIdle()
      }
    }
    assertTrue(took.inWholeSeconds < 30, "took $took")
    // Of the first 10,000, every other one crosses the one kept before it.
    assertEquals(ParsedAnnotatedString.MAX_ANNOTATIONS / 2, built!!.paragraphStyles.size)
    assertTrue(built!!.paragraphStyles.all { it.end <= ParsedAnnotatedString.MAX_ANNOTATIONS + 2 })
    assertTrue(reports.any { "more than ${ParsedAnnotatedString.MAX_ANNOTATIONS} annotations" in it }, reports.toString())
    assertTrue(reports.none { long in it })
  }

  @Test fun aTextAndAFieldWithSuchParagraphsAreDrawn() = runComposeUiTest {
    val crossing = json(listOf(0..4, 2..6))
    setContent {
      Column {
        BasicText(rememberHostAnnotatedString(AnnotatedStringWire(Json.parseToJsonElement(crossing))) {})
        BasicTextField(
          value = "typed!",
          onValueChange = {},
          visualTransformation = rememberHostVisualTransformation(TransformedTextWire(Json.parseToJsonElement("""{"t":$crossing}""")), "typed!"),
        )
      }
    }
    waitForIdle()
    onAllNodesWithText(text, useUnmergedTree = true).assertCountEquals(2)
  }
}
