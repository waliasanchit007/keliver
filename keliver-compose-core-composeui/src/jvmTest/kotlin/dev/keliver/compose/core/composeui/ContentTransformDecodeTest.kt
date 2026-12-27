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

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.runComposeUiTest
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/**
 * MS4-20c (design §36): the host's half of the transition's frozen JSON. The same goldens as the values module's
 * `ContentTransformWireTest` decode to the real transition; a field the host cannot read is reported once and the change
 * has no transition, and nothing throws in the host's composition.
 */
@OptIn(ExperimentalTestApi::class)
class ContentTransformDecodeTest {
  private val reports = mutableListOf<String>()
  private var oldSink: (String) -> Unit = {}

  @BeforeTest fun capture() {
    GeneratedMismatches.reset()
    oldSink = GeneratedMismatches.sink
    GeneratedMismatches.sink = { reports += it }
  }

  @AfterTest fun restore() {
    GeneratedMismatches.sink = oldSink
    GeneratedMismatches.reset()
  }

  /** Decodes [text] on a real `AnimatedContentTransitionScope`, which only a running `AnimatedContent` hands out. */
  private fun decode(text: String): ContentTransform {
    var result: ContentTransform? = null
    runComposeUiTest {
      var target by mutableStateOf(0)
      setContent {
        AnimatedContent(targetState = target, transitionSpec = { decodeContentTransform(text, this).also { result = it } }) { }
      }
      waitForIdle()
      target = 1
      waitForIdle()
    }
    return assertNotNull(result, "transitionSpec was not called")
  }

  @Test fun theFadeGoldenDecodes() {
    val t = decode(
      """{"enter":[{"fadeIn":{"spec":{"tween":[100,0,"linear"]},"alpha":0}}],""" +
        """"exit":[{"fadeOut":{"spec":{"tween":[50,0,"linear"]},"alpha":0}}],"z":0,"size":null}""",
    )
    assertEquals(0f, t.targetContentZIndex)
    assertEquals(null, t.sizeTransform)
    assertEquals(emptyList(), reports)
  }

  @Test fun theSlideGoldenDecodesWithItsZIndexAndSizeTransform() {
    val t = decode(
      """{"enter":[{"slideIntoContainer":{"spec":{"tween":[300,0,"linear"]},"towards":0}}],""" +
        """"exit":[{"slideOutOfContainer":{"spec":{"tween":[300,0,"linear"]},"towards":5}}],""" +
        """"z":1,"size":{"clip":false,"spec":{"tween":[200,0,"linear"]}}}""",
    )
    assertEquals(1f, t.targetContentZIndex)
    assertEquals(false, assertNotNull(t.sizeTransform).clip)
    assertEquals(emptyList(), reports)
  }

  @Test fun anUnknownSlideDirectionIsReportedAndTheChangeHasNoSlide() {
    val t = decode(
      """{"enter":[{"slideIntoContainer":{"spec":{"tween":[300,0,"linear"]},"towards":9}}],"exit":[],"z":0,"size":null}""",
    )
    assertEquals(0f, t.targetContentZIndex)
    assertEquals(1, reports.size, "$reports")
    assertTrue("unknown direction" in reports.single(), reports.single())
  }

  /** Version 2 of the grammar (§48): its golden is the values module's `FormGoldensTest`'s. */
  @Test fun theSlidesWithOffsetsDecode() {
    val t = decode(
      """{"enter":[{"slideIn":{"spec":{"tween":[100,0,"linear"]},"x":[-0.5,0],"y":[0,40]}}],""" +
        """"exit":[{"slideOutOfContainerBy":{"spec":{"tween":[50,0,"linear"]},"towards":0,"by":[0.25,0]}}],"z":0,"size":null}""",
    )
    assertTrue(t.targetContentEnter != EnterTransition.None && t.initialContentExit != ExitTransition.None)
    assertEquals(emptyList(), reports)
  }

  /** `{ (it - 75) / 2 }`: a constant inside the rounding may be a fraction. */
  @Test fun aSlideWithAFractionInsideItsRoundingDecodes() {
    val t = decode("""{"enter":[{"slideIn":{"spec":{"tween":[100,0,"linear"]},"x":[0.5,-37.5,8],"y":[0,0]}}],"exit":[],"z":0,"size":null}""")
    assertTrue(t.targetContentEnter != EnterTransition.None)
    assertEquals(emptyList(), reports)
  }

  /** What a newer guest may send this host: a rounding, a shape of the offset or a part it does not know. Reported, no slide, nothing thrown. */
  @Test fun anOffsetThisHostCannotReadIsReportedAndTheChangeHasNoSlide() {
    val spec = """"spec":{"tween":[100,0,"linear"]}"""
    for (part in listOf(
      """{"slideIn":{$spec,"x":[0.5,0,99]}}""",
      """{"slideIn":{$spec,"x":[0.5,-37.5]}}""",
      """{"slideIn":{$spec,"x":{"factor":0.5}}}""",
      """{"slideIn":{$spec,"y":"half"}}""",
      """{"slideIntoContainerBy":{$spec,"towards":0}}""",
      """{"slideIntoContainerBy":{$spec,"towards":9,"by":[1,0]}}""",
      """{"slideAlongAPath":{$spec}}""",
    )) {
      GeneratedMismatches.reset()
      reports.clear()
      val t = decode("""{"enter":[$part],"exit":[],"z":0,"size":null}""")
      assertEquals(EnterTransition.None, t.targetContentEnter, part)
      assertEquals(1, reports.size, "$part: $reports")
    }
  }

  @Test fun aMissingFieldIsReportedAndTheChangeHasNoTransition() {
    decode("""{"enter":[]}""")
    assertEquals(1, reports.size, "$reports")
    assertTrue("content transform" in reports.single(), reports.single())
  }

  @Test fun textThatIsNotJsonIsReportedAndNothingThrows() {
    decode("not json")
    assertEquals(1, reports.size, "$reports")
    assertTrue("not json" !in reports.single(), "the report quotes nothing of the text: $reports")
  }

  @Test fun anEmptyTextIsNoTransitionAndNoReport() {
    decode("")
    assertEquals(emptyList(), reports)
  }
}
