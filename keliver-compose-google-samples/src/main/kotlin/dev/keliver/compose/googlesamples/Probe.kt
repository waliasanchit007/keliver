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

import java.io.ByteArrayOutputStream
import java.io.File
import java.io.PrintStream
import kotlin.system.exitProcess
import org.jetbrains.kotlin.cli.jvm.K2JVMCompiler

/**
 * `probeGoogleSamples`: derives every sample's class by compiling, and compares it with the manifest.
 *
 * 1. The native copy of every sample (with what it reaches) is compiled against Compose Multiplatform; a
 *    sample whose closure has an error is [SampleClass.AndroidOnly], and the rest are compiled again until
 *    the set compiles (each error is attributed to the declaration, or the import, on its line).
 * 2. The guest copy of what is left is compiled against the product groups the same way; a sample that
 *    uses `java.*` is [SampleClass.JvmOnly] first; each failing one is classified by [Classify.guest].
 * 3. The result is printed against the manifest: the newly compiling samples (a FAILURE until each is promoted or
 *    marked `unpromoted` with why: a widget PR makes more compile), the regressed ones (in the manifest's
 *    `compiles` set, failing now) and the class changes. With `write`, the manifest is rewritten.
 *
 * Args: `<vendored> <manifest> <work dir> <guest classpath> <native classpath> <compose plugin jar> <check|write>`.
 * The JVM stands in for the guest's JS: the product groups are multiplatform, and `java.*` is excluded.
 */
fun main(args: Array<String>) {
  val (vendored, manifestFile, work) = args
  val guestClasspath = args[3]
  val nativeClasspath = args[4]
  val plugin = args[5]
  val write = args[6] == "write"
  val samples = Samples.read(File(vendored))
  val probe = Probe(samples, File(work), plugin)
  val started = System.nanoTime()
  val result = probe.run(guestClasspath, nativeClasspath)
  val seconds = (System.nanoTime() - started) / 1_000_000_000
  val manifest = File(manifestFile).takeIf { it.exists() }?.let(Manifest::read) ?: Manifest(emptyList())
  val report = compare(manifest, result)
  println(report)
  val derived = derived(manifest, result)
  File(work, "probe.manifest").let { Manifest(derived).write(it) }
  println("probe: ${result.size} samples in ${seconds}s; the derived manifest is ${File(work, "probe.manifest")}")
  if (write) {
    Manifest(derived).write(File(manifestFile))
    println("probe: wrote $manifestFile")
  }
  // The nightly's verdict: a regressed or an unmapped sample, or a compiling sample that no test compares and nobody
  // listed, fails the run. `write` is the maintainer's promotion, which never fails.
  val failures = if (write) emptyList() else failures(manifest, result)
  failures.forEach { System.err.println("probe: FAIL: $it") }
  exitProcess(if (failures.isEmpty()) 0 else 1)
}

/** The probe's result with what only a person can write: an `unpromoted` line that still compiles keeps its class and reason. */
fun derived(manifest: Manifest, result: List<ManifestLine>): List<ManifestLine> = result.map { r ->
  val m = manifest.byKey[r.key]
  if (r.sampleClass == SampleClass.Compiles && m?.sampleClass == SampleClass.Unpromoted) m else r
}

/**
 * What fails the nightly probe: a sample in the manifest's `compiles` set that fails now, any sample the classifier could
 * not map, and a sample that compiles but is neither compared (`compiles`) nor listed with a reason (`unpromoted`).
 */
fun failures(manifest: Manifest, result: List<ManifestLine>): List<String> =
  result.filter { it.sampleClass != SampleClass.Compiles && manifest.byKey[it.key]?.sampleClass == SampleClass.Compiles }
    .map { "${it.key}: regressed (${it.sampleClass.label}: ${it.reason})" } +
    result.filter { it.sampleClass == SampleClass.Unmapped }.map { "${it.key}: unmapped (${it.reason})" } +
    result.filter { it.sampleClass == SampleClass.Compiles && manifest.byKey[it.key]?.sampleClass.let { c -> c != SampleClass.Compiles && c != SampleClass.Unpromoted } }
      .map { "${it.key}: compiles but nothing compares it: mark it `compiles` (GoogleSamplesTest compares it, unless it takes arguments: report.md lists those) or `unpromoted` with why" }

/** The probe's result against the manifest: newly compiling, regressed, and other class changes. */
fun compare(manifest: Manifest, result: List<ManifestLine>): String = buildString {
  val newly = result.filter { it.sampleClass == SampleClass.Compiles && manifest.byKey[it.key]?.sampleClass.let { c -> c != SampleClass.Compiles && c != SampleClass.Unpromoted } }
  val regressed = result.filter { it.sampleClass != SampleClass.Compiles && manifest.byKey[it.key]?.sampleClass == SampleClass.Compiles }
  val moved = result.filter { r ->
    val m = manifest.byKey[r.key]
    m != null && m.sampleClass != r.sampleClass && r.sampleClass != SampleClass.Compiles && m.sampleClass != SampleClass.Compiles
  }
  appendLine("== newly compiling (promote them in samples.manifest, or mark them unpromoted with why): ${newly.size}")
  newly.forEach { appendLine("  ${it.key}") }
  appendLine("== regressed (in the manifest's compiles set, failing now): ${regressed.size}")
  regressed.forEach { appendLine("  ${it.key}: ${it.sampleClass.label}: ${it.reason}") }
  appendLine("== other class changes: ${moved.size}")
  moved.forEach { appendLine("  ${it.key}: ${manifest.byKey.getValue(it.key).sampleClass.label} -> ${it.sampleClass.label}") }
  appendLine("== by class and module")
  for ((module, lines) in result.groupBy { it.key.substringBefore('/') }) {
    appendLine("  $module (${lines.size}): " + SampleClass.entries.joinToString(", ") { c -> "${c.label} ${lines.count { it.sampleClass == c }}" })
  }
}

class Probe(private val samples: Samples, private val work: File, private val plugin: String) {
  fun run(guestClasspath: String, nativeClasspath: String): List<ManifestLine> {
    val outcome = linkedMapOf<Declaration, Pair<SampleClass, String>>()
    val native = fixpoint(Copy.Native, samples.samples, nativeClasspath)
    for ((sample, diagnostics) in native.failed) {
      outcome[sample] = SampleClass.AndroidOnly to (diagnostics.firstOrNull()?.message?.take(120) ?: "no message")
    }
    val (jvmOnly, candidates) = native.compiled.partition { s -> samples.closure(listOf(s)).any(::usesJava) }
    jvmOnly.forEach { outcome[it] = SampleClass.JvmOnly to "uses java.* (guest code is JS)" }
    val guest = fixpoint(Copy.Guest, candidates, guestClasspath)
    for ((sample, diagnostics) in guest.failed) outcome[sample] = Classify.guest(diagnostics)
    guest.compiled.forEach { outcome[it] = SampleClass.Compiles to "" }
    return samples.samples.map { s ->
      val (c, reason) = outcome.getValue(s)
      ManifestLine(s.key, c, reason.replace('\t', ' ').replace('\n', ' '))
    }
  }

  private fun usesJava(d: Declaration): Boolean = d.file.imports.any { i ->
    (i.fqName.startsWith("java.") || i.fqName.startsWith("javax.")) && i.visibleName in d.references
  } ||
    Regex("""\bjava\.\w""").containsMatchIn(d.text) ||
    "System." in d.text ||
    // MS4-05d: the JVM's String.format (`"%.2f".format(x)`) is not in common Kotlin: the guest (JS) and the iOS test binary lack it.
    Regex("""\"\s*\.format\(|\bString\.format\(""").containsMatchIn(d.text)

  private class Fixpoint(val compiled: List<Declaration>, val failed: Map<Declaration, List<Diagnostic>>)

  /** Compiles [start]'s copies, drops each sample whose closure has an error, and repeats until the rest compiles. */
  private fun fixpoint(copy: Copy, start: List<Declaration>, classpath: String): Fixpoint {
    var current = start
    val failed = linkedMapOf<Declaration, List<Diagnostic>>()
    for (round in 1..12) {
      if (current.isEmpty()) break
      val closures = current.associateWith { samples.closure(listOf(it)) }
      val kept = closures.values.flatMapTo(LinkedHashSet()) { it }
      val (errors, output) = compile(copy, kept, classpath, round)
      if (errors.isEmpty()) {
        if (output != null) error("${copy.name} round $round: the compiler failed with no attributable error:\n${output.take(4000)}")
        println("probe: ${copy.name}: ${current.size} samples compile (round $round)")
        return Fixpoint(current, failed)
      }
      val next = mutableListOf<Declaration>()
      for ((sample, closure) in closures) {
        val hits = errors.filter { (owner, _) ->
          when (owner) {
            is LineOwner.Of -> owner.declaration in closure
            is LineOwner.ImportOf -> closure.any { d -> d.file === owner.file && owner.import.visibleName in d.references }
            is LineOwner.FileHeader -> closure.any { it.file === owner.file }
          }
        }.map { it.second }
        if (hits.isEmpty()) next += sample else failed[sample] = hits
      }
      println("probe: ${copy.name} round $round: ${errors.size} errors, ${current.size - next.size} samples dropped, ${next.size} left")
      if (next.size == current.size) {
        error("${copy.name} round $round: errors that no sample's closure owns:\n" + errors.take(20).joinToString("\n") { it.second.message })
      }
      current = next
    }
    error("${copy.name}: no fixpoint after 12 rounds")
  }

  private val diagnosticLine = Regex("""^(.+\.kt):(\d+):(\d+): error: (.*)$""")

  /** Compiles [kept]'s [copy]; returns the errors by owner, and the compiler's output when it failed. */
  private fun compile(copy: Copy, kept: Set<Declaration>, classpath: String, round: Int): Pair<List<Pair<LineOwner, Diagnostic>>, String?> {
    val dir = File(work, "${copy.name.lowercase()}-$round").apply { deleteRecursively() }
    val emitted = Emit.files(samples, kept, copy)
    val byPath = emitted.associateBy { File(dir, it.relativePath).canonicalPath }
    Emit.write(dir, emitted.associate { it.relativePath to it.text } + Emit.standIns().filterKeys { "/guest/" !in it || copy == Copy.Guest })
    val out = ByteArrayOutputStream()
    val exit = K2JVMCompiler().exec(
      PrintStream(out),
      dir.path,
      "-d",
      File(work, "classes-${copy.name.lowercase()}").apply { deleteRecursively() }.path,
      "-classpath",
      classpath,
      "-no-stdlib",
      "-no-reflect",
      "-nowarn",
      "-progressive",
      "-jvm-target",
      "17",
      "-Xplugin=$plugin",
    )
    val text = out.toString()
    // The compiler's own words, for whoever asks why a sample does not compile (the manifest keeps the root cause only).
    File(work, "${copy.name.lowercase()}-$round.txt").writeText(text)
    val errors = text.lineSequence().mapNotNull { diagnosticLine.find(it) }.mapNotNull { m ->
      val file = byPath[File(m.groupValues[1]).canonicalPath] ?: return@mapNotNull null
      val owner = file.ownerOf(m.groupValues[2].toInt())
      val import = (owner as? LineOwner.ImportOf)?.import
      owner to Diagnostic(file.file, m.groupValues[4], import)
    }.toList()
    return errors to (if (exit.code != 0) text else null)
  }
}
