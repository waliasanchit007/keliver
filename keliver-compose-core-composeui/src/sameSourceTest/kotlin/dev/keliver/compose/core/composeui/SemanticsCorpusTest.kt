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

import dev.keliver.compose.core.composeui.samples.guest.generatedCorpus as guestCorpus
import dev.keliver.compose.core.composeui.samples.guest.generatedCorpusOverlays as guestCorpusOverlays
import dev.keliver.compose.core.composeui.samples.guest.generatedCorpusPickers as guestCorpusPickers
import dev.keliver.compose.core.composeui.samples.guest.generatedIconCorpus as guestIconCorpus
import dev.keliver.compose.core.composeui.samples.native.generatedCorpus as nativeCorpus
import dev.keliver.compose.core.composeui.samples.native.generatedCorpusOverlays as nativeCorpusOverlays
import dev.keliver.compose.core.composeui.samples.native.generatedCorpusPickers as nativeCorpusPickers
import dev.keliver.compose.core.composeui.samples.native.generatedIconCorpus as nativeIconCorpus
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * MS4-05b, the semantics oracle over the generated corpus: every sample's native and guest UNMERGED
 * semantics trees ([SemanticsOracle]) must be equal, or the sample is in CorpusTest's
 * EXPECTED_SEMANTICS_DIFFERENCES with its cause (a ratchet: a listed sample that now matches fails until it
 * leaves the list). Beside the pixel oracle (CorpusTest), which cannot see a dropped accessibility label or
 * click action.
 */
class SemanticsCorpusTest {
  private val native = nativeCorpus + nativeCorpusPickers + nativeCorpusOverlays + nativeIconCorpus
  private val guest = guestCorpus + guestCorpusPickers + guestCorpusOverlays + guestIconCorpus

  // The check over every sample runs inside CorpusTest's single rendering pass (M4 of the review: render
  // once); this class holds the oracle's canary and its checks' own tests.

  /**
   * The canary: a host whose Icon renderer drops `contentDescription` draws the same pixels, and the
   * semantics oracle must report every Icon sample that sets one (the controls, a Box and a Spacer, stay equal).
   */
  @Test fun aHostThatDropsASemanticsPropertyMakesTheOracleFail() {
    if (!corpusEnabled()) return
    val indices = native.indices.filter { i -> native[i].id.startsWith("Icon(") || native[i].id.startsWith("Box(") || native[i].id.startsWith("Spacer(") }
    val faulty = indices.associateWith { i ->
      renderPair(i, native[i], guest[i], HostFault.IconDropsContentDescription, artifacts = "corpus-semantics").let { SemanticsResult(it.nativeSemantics, it.guestSemantics) }
    }
    val differing = indices.filter { faulty.getValue(it).difference.isNotEmpty() }.map { native[it].id }
    // The fault wraps the ImageVector overload's renderer (GenIcon1) only: the painter one is another widget. Each of its
    // samples whose native tree has a content description must show it (the native side is the same with or without the fault).
    val labelled = indices.filter { i -> native[i].id.startsWith(TARGET) && "contentDescription=" in faulty.getValue(i).native }.map { native[it].id }
    assertTrue(labelled.isNotEmpty(), "the corpus has Icon samples with a content description")
    assertEquals(labelled.sorted(), differing.filter { it.startsWith(TARGET) }.sorted(), "Icon samples the fault must show in")
    assertEquals(emptyList(), differing.filter { !it.startsWith(TARGET) }, "the controls (and the painter overload) are not affected")
  }

  private companion object {
    const val TARGET = "Icon(imageVector,"
  }

  /** The expected differences are exact (M1 of the review): a new difference inside a listed sample fails. */
  @Test fun anExpectedSemanticsDifferenceMustMatchExactly() {
    val listed = "line 1: native `text=[a]`, guest `text=[b]`"
    val same = SemanticsResult("text=[a]\n", "text=[b]\n")
    assertEquals(emptyList(), checkSemantics(listOf("s" to same), mapOf("s" to listed)))
    val moved = SemanticsResult("text=[a]\n(node)\n", "text=[b]\nrole=Button\n")
    assertTrue(checkSemantics(listOf("s" to moved), mapOf("s" to listed)).single().contains("not the expected one"), "a second differing line is a new difference")
    val other = SemanticsResult("text=[a]\n", "text=[c]\n")
    assertTrue(checkSemantics(listOf("s" to other), mapOf("s" to listed)).single().contains("not the expected one"))
    assertTrue(checkSemantics(listOf("s" to SemanticsResult("x\n", "x\n")), mapOf("s" to listed)).single().contains("now equal"))
    assertTrue(checkSemantics(listOf("s" to same), emptyMap()).single().startsWith("s: line 1"))
    assertTrue(checkSemantics(emptyList(), mapOf("s" to listed)).single().contains("names no sample"))
  }

  @Test fun anExpectedPixelDifferenceHasABound() {
    assertEquals(emptyList(), checkPixels(listOf("s" to 68), mapOf("s" to "<=300")))
    assertTrue(checkPixels(listOf("s" to 301), mapOf("s" to "<=300")).single().contains("more than the listed bound 300"))
    assertTrue(checkPixels(listOf("s" to 0), mapOf("s" to "<=300")).single().contains("now equal"))
    assertTrue(checkPixels(listOf("s" to 5), emptyMap()).single().contains("5 differing pixels"))
    assertTrue(checkPixels(listOf("s" to -1), mapOf("s" to "<=300")).single().contains("differ in size"))
    assertTrue(checkPixels(emptyList(), mapOf("s" to "<=300")).single().contains("names no rendered sample"))
  }
}
