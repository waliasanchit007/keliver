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
 * semantics trees ([SemanticsOracle]) must be equal, or the sample is in [EXPECTED_SEMANTICS_DIFFERENCES]
 * with its cause (a ratchet: a listed sample that now matches fails until it leaves the list). Beside the
 * pixel oracle (CorpusTest), which cannot see a dropped accessibility label or click action.
 */
class SemanticsCorpusTest {
  private val native = nativeCorpus + nativeCorpusPickers + nativeCorpusOverlays + nativeIconCorpus
  private val guest = guestCorpus + guestCorpusPickers + guestCorpusOverlays + guestIconCorpus

  @Test fun everySampleHasTheSemanticsOfNativeCompose() {
    if (!corpusEnabled()) return println("semantics corpus: skipped on this platform (the nightly runs it; KELIVER_IOS_CORPUS=1)")
    assertEquals(native.map { it.id }, guest.map { it.id })
    val results = native.indices.map { i -> native[i].id to semanticsOf(i) }
    writeArtifact(
      "corpus-semantics/results.txt",
      results.joinToString("\n") { (id, r) -> "$id: ${r.difference.ifEmpty { "equal" }}" }.encodeToByteArray(),
    )
    val failures = checkSemantics(results, EXPECTED_SEMANTICS_DIFFERENCES)
    println("semantics corpus: ${results.size} samples, ${results.count { it.second.difference.isEmpty() }} equal, ${EXPECTED_SEMANTICS_DIFFERENCES.size} expected differences")
    assertEquals(emptyList(), failures)
  }

  /**
   * The canary: a host whose Icon renderer drops `contentDescription` draws the same pixels, and the
   * semantics oracle must report every Icon sample that sets one (the controls, a Box and a Spacer, stay equal).
   */
  @Test fun aHostThatDropsASemanticsPropertyMakesTheOracleFail() {
    if (!corpusEnabled()) return
    val indices = native.indices.filter { i -> native[i].id.startsWith("Icon(") || native[i].id.startsWith("Box(") || native[i].id.startsWith("Spacer(") }
    val differing = indices.filter { i -> semanticsOf(i, HostFault.IconDropsContentDescription).difference.isNotEmpty() }.map { native[it].id }
    // The fault wraps the ImageVector overload's renderer (GenIcon1) only: the painter one is another widget. Each of its
    // samples whose native tree has a content description must show it.
    val labelled = indices.filter { i -> native[i].id.startsWith(TARGET) && "contentDescription=" in semanticsOf(i).native }.map { native[it].id }
    assertTrue(labelled.isNotEmpty(), "the corpus has Icon samples with a content description")
    assertEquals(labelled.sorted(), differing.filter { it.startsWith(TARGET) }.sorted(), "Icon samples the fault must show in")
    assertEquals(emptyList(), differing.filter { !it.startsWith(TARGET) }, "the controls (and the painter overload) are not affected")
  }

  private fun semanticsOf(i: Int, fault: HostFault? = null): SemanticsResult =
    renderPair(i, native[i], guest[i], fault, artifacts = "corpus-semantics").let { SemanticsResult(it.nativeSemantics, it.guestSemantics) }

  private companion object {
    const val TARGET = "Icon(imageVector,"

    /** The generated corpus's semantics differences, each with its cause. Each is a follow-up. */
    val EXPECTED_SEMANTICS_DIFFERENCES: Map<String, String> = mapOf()
  }
}

internal class SemanticsResult(val native: String, val guest: String) {
  val difference: String get() = SemanticsOracle.difference(native, guest)
}

/**
 * The oracle's verdict over [results] against [expected] (sample id → cause): a difference not listed, a
 * listed sample that now matches (the list only shrinks) and a listed id that names no sample, each a line.
 */
internal fun checkSemantics(results: List<Pair<String, SemanticsResult>>, expected: Map<String, String>): List<String> {
  val unexpected = results.filter { (id, r) -> r.difference.isNotEmpty() && id !in expected }.map { (id, r) -> "$id: ${r.difference}" }
  val nowEqual = results.filter { (id, r) -> r.difference.isEmpty() && id in expected }.map { (id, _) -> "$id: now equal, remove it from the expected differences" }
  val unknown = expected.keys.filter { id -> results.none { it.first == id } }.map { "$it: an expected difference that names no sample" }
  return unexpected + nowEqual + unknown
}
