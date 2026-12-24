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
package dev.keliver.compose.googlesamples

import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * The checked-in manifest against the vendored samples: one line per `@Sampled` function, no more; each
 * line that does not compile says why; and the `compiles` set is closed (a compiling sample never reaches a
 * sample outside the set, or the build would compile that one too).
 */
class ManifestTest {
  private val samples = Samples.read(File("vendored"))
  private val manifest = Manifest.read(File("samples.manifest"))

  @Test fun oneLinePerVendoredSample() {
    val keys = samples.samples.map { it.key }
    assertEquals(keys.size, keys.toSet().size, "sample keys are unique: ${keys.groupBy { it }.filterValues { it.size > 1 }.keys}")
    assertEquals(manifest.lines.size, manifest.byKey.size, "manifest keys are unique")
    assertEquals(emptyList(), keys - manifest.byKey.keys, "vendored samples the manifest does not list (run probeGoogleSamples -PgoogleSamples.writeManifest)")
    assertEquals(emptySet(), manifest.byKey.keys - keys.toSet(), "manifest lines that name no vendored sample")
  }

  @Test fun theVendoredSnapshotHasGooglesCount() {
    // material3 1.4.0 and foundation 1.12.1's samples (README.md): update with the snapshot.
    assertEquals(695, samples.samples.size)
    assertEquals(
      mapOf("material3" to 179, "foundation" to 165, "foundation-layout" to 124, "animation" to 49, "animation-core" to 37, "ui" to 141),
      samples.samples.groupingBy { it.file.module }.eachCount(),
    )
  }

  @Test fun everyLineThatDoesNotCompileSaysWhy() {
    val silent = manifest.lines.filter { it.sampleClass != SampleClass.Compiles && it.reason.isBlank() }.map { it.key }
    assertEquals(emptyList(), silent)
  }

  @Test fun theReportIsFresh() {
    val expected = ExpectedDifferences.read(File("expected-differences.txt"))
    assertEquals(report(samples, manifest, expected), File("report.md").readText(), "report.md is stale: run :keliver-compose-google-samples:googleSamplesReport")
  }

  @Test fun everyExpectedDifferenceNamesACompilingRenderedSample() {
    val rendered = samples.samples.filter { it.key in manifest.compiles && it.runnable }.map { Emit.sampleId(it) }.toSet()
    val expected = ExpectedDifferences.read(File("expected-differences.txt")).keys.map { it.substringBeforeLast('#') }
    assertEquals(emptyList(), expected - rendered)
  }

  @Test fun theNightlyProbeFailsOnACompilingSampleThatNothingCompares() {
    val m = Manifest(
      listOf(
        ManifestLine("a/One.kt/one", SampleClass.Ms4, "waits for MS4-13"),
        ManifestLine("a/Two.kt/two", SampleClass.Unpromoted, "random: it draws random values"),
      ),
    )
    val result = listOf(
      ManifestLine("a/One.kt/one", SampleClass.Compiles, ""),
      ManifestLine("a/Two.kt/two", SampleClass.Compiles, ""),
    )
    assertEquals(listOf("a/One.kt/one"), failures(m, result).map { it.substringBefore(':') })
    // Writing the manifest keeps what a person wrote.
    assertEquals(listOf(SampleClass.Compiles to "", SampleClass.Unpromoted to "random: it draws random values"), derived(m, result).map { it.sampleClass to it.reason })
  }

  @Test fun theNightlyProbeFailsOnARegressionOrAnUnmappedSample() {
    val m = Manifest(
      listOf(
        ManifestLine("a/One.kt/one", SampleClass.Compiles, ""),
        ManifestLine("a/Two.kt/two", SampleClass.Ms4, "waits for MS4-13"),
        ManifestLine("a/Three.kt/three", SampleClass.Ms4, "waits for MS4-14"),
      ),
    )
    val ok = listOf(
      ManifestLine("a/One.kt/one", SampleClass.Compiles, ""),
      ManifestLine("a/Two.kt/two", SampleClass.Ms4, "waits for MS4-13"),
      ManifestLine("a/Three.kt/three", SampleClass.Ms4, "waits for MS4-14"),
    )
    assertEquals(emptyList(), failures(m, ok))
    val bad = listOf(
      ManifestLine("a/One.kt/one", SampleClass.Experimental, "now a stub"), // regressed
      ManifestLine("a/Two.kt/two", SampleClass.Unmapped, "no table names it"), // unmapped
      ManifestLine("a/Three.kt/three", SampleClass.Ms4, "waits for MS4-14"),
    )
    assertEquals(2, failures(m, bad).size)
    assertTrue(failures(m, bad).any { "regressed" in it } && failures(m, bad).any { "unmapped" in it })
  }

  @Test fun theCompilingSetIsClosed() {
    val roots = samples.samples.filter { it.key in manifest.compiles }
    val reached = samples.closure(roots).filter { it.isSampled }.map { it.key }
    assertEquals(emptyList(), reached - manifest.compiles, "samples a compiling sample reaches that are not in the compiles set")
    assertTrue(roots.isNotEmpty(), "some samples compile")
  }
}
