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
 * `googleSamplesReport`: writes `report.md`, the corpus's outside measure: per module, how many of Google's
 * samples compile as guest code and how many match native Compose (rendered by GoogleSamplesTest with 0
 * differing pixels and equal semantics, i.e. compiling, runnable and not in `expected-differences.txt`),
 * and the other classes. ManifestTest checks it is fresh.
 *
 * Args: `<vendored dir> <manifest> <expected differences> <report.md>`.
 */
fun main(args: Array<String>) {
  val (vendored, manifestFile, expectedFile, out) = args
  File(out).writeText(report(Samples.read(File(vendored)), Manifest.read(File(manifestFile)), ExpectedDifferences.read(File(expectedFile))))
}

fun report(samples: Samples, manifest: Manifest, expected: Map<String, String>): String = buildString {
  val differing = expected.keys.map { it.substringBeforeLast('#') }.toSet()
  appendLine("# Google's samples as guest code: the outside measure (generated)")
  appendLine()
  appendLine("Written by `:keliver-compose-google-samples:googleSamplesReport` from `samples.manifest` and")
  appendLine("`expected-differences.txt`; `ManifestTest` checks it is fresh. **Compile**: both copies compile (the")
  appendLine("guest against the product groups). **Rendered**: compiling and callable with no arguments, so")
  appendLine("`GoogleSamplesTest` renders it. **Match**: rendered with 0 differing pixels and equal semantics trees.")
  appendLine()
  val classes = SampleClass.entries.drop(1)
  appendLine("| module | samples | compile | rendered | match | " + classes.joinToString(" | ") { it.label } + " |")
  appendLine("|---|---|---|---|---|" + classes.joinToString("") { "---|" })
  fun row(label: String, group: List<Declaration>) {
    val compiling = group.filter { it.key in manifest.compiles }
    val rendered = compiling.filter { it.runnable }
    val match = rendered.filter { Emit.sampleId(it) !in differing }
    val counts = classes.map { c -> group.count { manifest.byKey[it.key]?.sampleClass == c } }
    appendLine("| $label | ${group.size} | ${compiling.size} | ${rendered.size} | ${match.size} | " + counts.joinToString(" | ") + " |")
  }
  for (module in Samples.MODULES) row(module, samples.samples.filter { it.file.module == module })
  row("**all**", samples.samples)
  appendLine()
  val m3 = samples.samples.filter { it.file.module == "material3" }
  val m3Compiling = m3.filter { it.key in manifest.compiles }
  val m3Match = m3Compiling.filter { it.runnable && Emit.sampleId(it) !in differing }
  appendLine("**${m3Compiling.size} of ${m3.size} material3 samples compile; ${m3Match.size} match.**")
  appendLine()
  // What no test draws: `unpromoted` (its reason is in the manifest), and compiling samples the harness cannot call.
  appendLine("## Compiles, but no test draws it")
  appendLine()
  appendLine("`unpromoted` samples, and compiling samples that take arguments (the harness cannot call them; a picture they")
  appendLine("would draw wrongly is not found here):")
  appendLine()
  appendLine("| sample | why |")
  appendLine("|---|---|")
  for (s in samples.samples.sortedBy { it.key }) {
    val line = manifest.byKey[s.key] ?: continue
    val why = when {
      line.sampleClass == SampleClass.Unpromoted -> line.reason
      line.sampleClass == SampleClass.Compiles && !s.runnable -> "takes arguments"
      else -> continue
    }
    appendLine("| `${s.key}` | ${why.replace("|", "\\|")} |")
  }
  appendLine()
  // MS4-45's gate: the semantics oracle on Google's semantics samples.
  val semantics = samples.samples.filter { s -> s.references.any { it in SEMANTICS_NAMES } }
  appendLine("## Google's semantics samples (MS4-45's gate)")
  appendLine()
  appendLine(
    "The samples that call a semantics modifier (`semantics`, `clearAndSetSemantics`, `progressSemantics`, `testTag`; ${semantics.size}), " +
      "and their class today. The plan counts 15 (eff-samples); this list is the calls, found by name:",
  )
  appendLine()
  appendLine("| sample | class | reason |")
  appendLine("|---|---|---|")
  for (s in semantics.sortedBy { it.key }) {
    val line = manifest.byKey[s.key]
    appendLine("| `${s.key}` | ${line?.sampleClass?.label ?: "?"} | ${line?.reason.orEmpty().replace("|", "\\|")} |")
  }
}

private val SEMANTICS_NAMES = setOf("semantics", "clearAndSetSemantics", "progressSemantics", "testTag")
