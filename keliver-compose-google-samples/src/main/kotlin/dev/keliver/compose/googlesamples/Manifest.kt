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
 * A sample's class, worst first after [Compiles] (the research spike's classes, eff-samples):
 * - [Compiles]: both copies compile; the build compiles it, and the oracles render it if it is runnable;
 * - [Unpromoted]: both copies compile, but it is not compared (see the class);
 * - [Ms4]: every root cause is API a named MS4 (or #312) pull request was to generate;
 * - [Experimental]: Compose API behind a non-Material 3 experimental opt-in, new in 1.12;
 * - [NoPr]: generatable in principle, but no pull request names it (or it is in MS4-44…51);
 * - [Never]: the guest cannot do it by design (code run per measure, pointer event or node; synchronous host reads);
 * - [JvmOnly]: it uses `java.*`, which guest code (JS) does not have;
 * - [AndroidOnly]: the native copy fails against Compose Multiplatform (Android-only API, or the Material 2 → 3 swap);
 * - [Unmapped]: a root cause no table names (the classifier needs a line).
 */
enum class SampleClass(val label: String) {
  Compiles("compiles"),

  /**
   * Both copies compile, but the build does not compile it, so no test compares it with Compose. The line must say why
   * (`everyLineThatDoesNotCompileSaysWhy`): without this class a compiling sample that draws something else than Compose
   * would be silent (`probeGoogleSamples` fails on a compiling sample that is neither `compiles` nor this).
   */
  Unpromoted("unpromoted"),
  Ms4("ms4"),
  Experimental("experimental"),
  NoPr("nopr"),
  Never("never"),
  JvmOnly("jvm-only"),
  AndroidOnly("android-only"),
  Unmapped("unmapped"),
  ;

  companion object {
    fun of(label: String): SampleClass = entries.firstOrNull { it.label == label } ?: error("unknown class '$label'")
  }
}

class ManifestLine(val key: String, val sampleClass: SampleClass, val reason: String)

/**
 * The expected status of every `@Sampled` function, checked in (`samples.manifest`): one line per sample,
 * `module/File.kt/name<TAB>class<TAB>reason`, sorted by key. The build compiles exactly the [SampleClass.Compiles]
 * lines; the probe re-derives every line and lists the differences.
 */
class Manifest(val lines: List<ManifestLine>) {
  val byKey: Map<String, ManifestLine> = lines.associateBy { it.key }
  val compiles: Set<String> = lines.filter { it.sampleClass == SampleClass.Compiles }.mapTo(mutableSetOf()) { it.key }

  fun write(file: File) {
    file.writeText(
      buildString {
        appendLine("# Google's Compose samples: the expected status of every @Sampled function (MS4-05b; README.md).")
        appendLine("# <module>/<file>/<function>  <class>  <reason>  (tab-separated; written by probeGoogleSamples -PgoogleSamples.writeManifest)")
        appendLine("# The build compiles the `compiles` lines, guest and native; promote a line by hand, or with the probe.")
        for (line in lines.sortedBy { it.key }) {
          appendLine(listOf(line.key, line.sampleClass.label, line.reason).joinToString("\t").trimEnd())
        }
      },
    )
  }

  companion object {
    fun read(file: File): Manifest = Manifest(
      file.readLines().filter { it.isNotBlank() && !it.startsWith("#") }.map { line ->
        val parts = line.split('\t')
        require(parts.size in 2..3) { "manifest line must be key<TAB>class[<TAB>reason]: $line" }
        ManifestLine(parts[0], SampleClass.of(parts[1]), parts.getOrElse(2) { "" })
      },
    )
  }
}
