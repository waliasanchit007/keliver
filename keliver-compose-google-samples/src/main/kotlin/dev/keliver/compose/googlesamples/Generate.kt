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

/**
 * `generateGoogleSamples`: writes the native and the guest copy of the manifest's compiling samples (each
 * with what it reaches), the stand-ins and the registry of the runnable ones.
 *
 * Args: `<vendored dir> <manifest> <expected differences> <out dir> <registry package> <registry entry type>`.
 */
fun main(args: Array<String>) {
  val (vendored, manifestFile, expectedFile, out, registryPackage) = args
  val entryType = args[5]
  val samples = Samples.read(File(vendored))
  val manifest = Manifest.read(File(manifestFile))
  val expected = ExpectedDifferences.read(File(expectedFile))
  val generated = generate(samples, manifest, registryPackage, entryType, expected)
  Emit.write(File(out), generated)
  println("google samples: ${manifest.compiles.size} compiling of ${samples.samples.size}, ${generated.size} files written")
}

/**
 * `expected-differences.txt`: the compiling Google samples whose native and guest renderings differ, each
 * with the EXACT difference and its cause, as `<sample id><TAB><pixels|semantics><TAB><expected><TAB><cause>`.
 * A ratchet: the oracles fail on a difference not listed, on a listed one that is gone, and on a listed
 * sample whose difference is not the listed one (so a new difference inside a listed sample is caught).
 * `expected` is, for `semantics`, the oracle's own difference text (every differing line, native and
 * guest, joined) and, for `pixels`, `<=N`: at most N differing pixels (at least one).
 */
object ExpectedDifferences {
  val KINDS = setOf("pixels", "semantics")

  /** `<id>#<kind>` → the expected difference (the cause is documentation, required to be non-blank). */
  fun read(file: File): Map<String, String> = file.readLines().filter { it.isNotBlank() && !it.startsWith("#") }.associate { line ->
    val parts = line.split('\t')
    require(parts.size == 4 && parts[1] in KINDS && parts[2].isNotBlank() && parts[3].isNotBlank()) {
      "expected-differences line must be id<TAB>pixels|semantics<TAB>expected<TAB>cause: $line"
    }
    require(parts[1] != "pixels" || Regex("<=[1-9][0-9]*").matches(parts[2])) { "a pixels entry's expected difference is `<=N` (N >= 1): $line" }
    "${parts[0]}#${parts[1]}" to parts[2]
  }
}

fun generate(
  samples: Samples,
  manifest: Manifest,
  registryPackage: String,
  entryType: String,
  expected: Map<String, String> = emptyMap(),
): Map<String, String> {
  val unknown = manifest.compiles - samples.samples.map { it.key }.toSet()
  require(unknown.isEmpty()) { "manifest lines that name no vendored @Sampled function: $unknown" }
  val roots = samples.samples.filter { it.key in manifest.compiles }
  val kept = samples.closure(roots)
  val files = linkedMapOf<String, String>()
  for (copy in Copy.entries) {
    for (f in Emit.files(samples, kept, copy)) files[f.relativePath] = f.text
  }
  files += Emit.standIns()
  files["registry/GoogleSamplesRegistry.kt"] = Emit.registry(roots.filter { it.runnable }, registryPackage, entryType, expected)
  return files
}
