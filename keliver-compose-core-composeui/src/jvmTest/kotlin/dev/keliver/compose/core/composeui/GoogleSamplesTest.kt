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

import dev.keliver.compose.core.composeui.googlesamples.googleSampleExpectedDifferences
import dev.keliver.compose.core.composeui.googlesamples.guestGoogleSamples
import dev.keliver.compose.core.composeui.googlesamples.nativeGoogleSamples
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * MS4-05b: Google's own samples (AndroidX's `@Sampled` functions, keliver-compose-google-samples) that the
 * manifest lists as compiling and that a harness can call with no arguments, each rendered natively and as a
 * guest through the real protocol (CorpusHarness): 0 differing pixels and equal unmerged semantics trees, or
 * the difference is in `expected-differences.txt` with its cause. Both checks are ratchets: a listed
 * difference that is gone fails too. The samples compile in this test source set, so a sample of the
 * manifest's `compiles` set that stops compiling fails the build (the probe lists the newly compiling).
 */
class GoogleSamplesTest {
  private class Result(val id: String, val pixels: String, val semantics: SemanticsResult?)

  @Test fun everyCompilingGoogleSampleMatchesNativeCompose() {
    assertEquals(nativeGoogleSamples.map { it.id }, guestGoogleSamples.map { it.id }, "the two copies list the same samples")
    val results = nativeGoogleSamples.indices.map { i ->
      val id = nativeGoogleSamples[i].id
      try {
        val o = renderPair(i, nativeGoogleSamples[i], guestGoogleSamples[i], artifacts = "google-samples")
        Result(id, if (o.pixels == 0) "equal" else "${o.pixels} differing pixels", SemanticsResult(o.nativeSemantics, o.guestSemantics))
      } catch (e: Throwable) {
        Result(id, "failed: ${e::class.simpleName}: ${e.message?.lineSequence()?.firstOrNull()?.take(160)}", null)
      }
    }
    writeArtifact(
      "google-samples/results.txt",
      results.joinToString("\n") { r -> "${r.id}: pixels ${r.pixels}; semantics ${r.semantics?.difference?.ifEmpty { "equal" } ?: "-"}" }.encodeToByteArray(),
    )
    val expectedPixels = googleSampleExpectedDifferences.filterKeys { it.endsWith("#pixels") }.mapKeys { it.key.removeSuffix("#pixels") }
    val expectedSemantics = googleSampleExpectedDifferences.filterKeys { it.endsWith("#semantics") }.mapKeys { it.key.removeSuffix("#semantics") }
    val problems = mutableListOf<String>()
    // A sample that fails to render is never excused.
    results.filter { it.pixels.startsWith("failed:") }.forEach { problems += "${it.id}: ${it.pixels}" }
    results.filter { it.pixels != "equal" && !it.pixels.startsWith("failed:") && it.id !in expectedPixels }.forEach { problems += "${it.id}: ${it.pixels}" }
    results.filter { it.pixels == "equal" && it.id in expectedPixels }.forEach { problems += "${it.id}: pixels now equal, remove it from expected-differences.txt" }
    expectedPixels.keys.filter { id -> results.none { it.id == id } }.forEach { problems += "$it: an expected pixel difference that names no rendered sample" }
    problems += checkSemantics(results.mapNotNull { r -> r.semantics?.let { r.id to it } }, expectedSemantics)
    println(
      "google samples: ${results.size} rendered, ${results.count { it.pixels == "equal" }} pixel-equal, " +
        "${results.count { it.semantics?.difference?.isEmpty() == true }} semantics-equal, ${googleSampleExpectedDifferences.size} expected differences",
    )
    assertTrue(results.isNotEmpty(), "some Google samples render")
    assertEquals(emptyList(), problems)
  }
}
