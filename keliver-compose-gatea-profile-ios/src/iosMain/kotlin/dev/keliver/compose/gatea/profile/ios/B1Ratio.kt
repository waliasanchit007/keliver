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
package dev.keliver.compose.gatea.profile.ios

import app.cash.zipline.QuickJs
import app.cash.zipline.Zipline
import app.cash.zipline.ZiplineManifest
import app.cash.zipline.loader.ZiplineFile
import kotlin.coroutines.ContinuationInterceptor
import kotlin.time.TimeSource
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.runBlocking
import okio.Buffer
import okio.FileSystem
import okio.Path
import okio.Path.Companion.toPath

/*
 * NF5 B1's iOS ratio arm. A Kotlin/Native port of the Mac harness's `b1Runs` and `b1SectionRuns`
 * (keliver-compose-gatea-profile/src/jvmMain/.../QuickJsProfile.kt): the same commands to the same
 * guest bytecode (`globalThis.guestProfile`), the same JSON lines, timed on the monotonic clock around
 * each evaluate. Only the engine's host differs: Zipline's native QuickJS here, its JNI build on the
 * Mac. The slices' `cancel` series is not ported (the A12 rows do not use it).
 *
 *   B1Ratio <bundle dir> <out file> <comma args>
 *   args: warmup=3, iterations=20, items=20, shells=simple+heavy+list, budgets=4+16+64+1000000,
 *         sections=heavy+heavy-s2+heavy-s4+heavy-s6 (empty: none)
 */
fun main(args: Array<String>) {
  val bundle = args[0].toPath()
  val out = args[1].toPath()
  val a = args.getOrElse(2) { "" }.split(',').map { it.trim() }.filter { '=' in it }
    .associate { it.substringBefore('=') to it.substringAfter('=') }
  val warmup = (a["warmup"] ?: "3").toInt()
  val iterations = (a["iterations"] ?: "20").toInt()
  val items = (a["items"] ?: "20").toInt()
  val shells = (a["shells"] ?: "simple+heavy+list").split('+').filter { it.isNotBlank() }
  val budgets = (a["budgets"] ?: "4+16+64+1000000").split('+').map { it.toInt() }
  val sections = (a["sections"] ?: "heavy+heavy-s2+heavy-s4+heavy-s6").split('+').filter { it.isNotBlank() }
  println("QJS engine: QuickJS ${QuickJs.version} (native)")
  val manifest = ZiplineManifest.decodeJson(FileSystem.SYSTEM.read(bundle / "manifest.zipline.json") { readUtf8() })
  val lines = ArrayList<String>()
  runBlocking {
    // Zipline's QuickJS is used only from the thread that made it: everything runs on this one.
    val dispatcher = coroutineContext[ContinuationInterceptor] as CoroutineDispatcher
    for (shell in shells) lines += b1Case(bundle, manifest, dispatcher, shell, budgets, warmup, iterations, items)
    for (shell in sections) lines += b1Sections(bundle, manifest, dispatcher, shell, warmup, iterations, items)
  }
  FileSystem.SYSTEM.write(out) { writeUtf8(lines.joinToString("\n", postfix = "\n")) }
}

private class Guest(val zipline: Zipline, val quickJs: QuickJs) {
  fun cmd(c: String): String = quickJs.evaluate("globalThis.guestProfile('$c')", "B1Ratio.kt") as String

  fun timed(c: String): Pair<Double, String> {
    val t = TimeSource.Monotonic.markNow()
    val r = cmd(c)
    return t.elapsedNow().inWholeNanoseconds / 1e6 to r
  }
}

private fun openGuest(bundle: Path, manifest: ZiplineManifest, dispatcher: CoroutineDispatcher): Guest {
  val zipline = Zipline.create(dispatcher)
  val quickJs = zipline.quickJs
  for ((id, module) in manifest.modules) {
    val ziplineFile = ZiplineFile.read(Buffer().write(FileSystem.SYSTEM.read(bundle / module.url) { readByteArray() }))
    zipline.loadJsModule(ziplineFile.quickjsBytecode.toByteArray(), id)
  }
  if (quickJs.evaluate("typeof globalThis.guestProfile") != "function") {
    quickJs.evaluate("require('${manifest.mainModuleId}').${manifest.mainFunction}()", "B1Ratio.kt")
  }
  return Guest(zipline, quickJs)
}

private fun b1Case(
  bundle: Path,
  manifest: ZiplineManifest,
  dispatcher: CoroutineDispatcher,
  shell: String,
  budgets: List<Int>,
  warmup: Int,
  iterations: Int,
  items: Int,
): String {
  val g = openGuest(bundle, manifest, dispatcher)
  try {
    fun checkTitle(i: Int) {
      val title = when (shell) {
        "full" -> "Order #${1000 + i % 5}"
        "list" -> "Load 1,000"
        else -> "Loading"
      }
      check(title in g.cmd("wire")) { "b1 shell=$shell step $i: the batch does not show $title" }
    }
    g.cmd("init:mode=kotlinx,items=$items,b1=1,heavy=0")
    g.cmd("first")
    val nop = ArrayList<Double>()
    repeat(200) { nop += g.timed("nop").first }
    val full = ArrayList<Double>()
    repeat(warmup + iterations) { i ->
      val (ms, stepJson) = g.timed("b1prep:${i % 5}:0:$shell")
      if (i == 0) println("QJS B1 shape shell=$shell: $stepJson")
      checkTitle(i)
      g.cmd("b1reset")
      if (i >= warmup) full += ms
    }
    val parts = ArrayList<String>()
    for (budget in budgets) {
      val start = ArrayList<Double>()
      val emit = ArrayList<Double>()
      val counts = ArrayList<Double>()
      val maxes = ArrayList<Double>()
      val sums = ArrayList<Double>()
      val all = ArrayList<Double>()
      val firsts = ArrayList<Double>()
      repeat(warmup + iterations) { i ->
        val (startMs, _) = g.timed("b1prep:${i % 5}:1:$shell")
        val slices = ArrayList<Double>()
        while (true) {
          check(slices.size < 10_000) { "b1 shell=$shell budget=$budget: no end to the slices" }
          val (ms, r) = g.timed("b1slice:$budget")
          slices += ms
          if ("\"done\":true" in r) break
        }
        val (emitMs, _) = g.timed("b1emit")
        checkTitle(i)
        g.cmd("b1reset")
        if (i >= warmup) {
          start += startMs
          emit += emitMs
          counts += slices.size.toDouble()
          maxes += slices.max()
          sums += slices.sum()
          all += slices
          firsts += slices.first()
        }
      }
      parts += """{"budget":$budget,"start":${med(start)},"slices":${med(counts)},"sliceMedianMs":${med(all)},"sliceMaxMedianMs":${med(maxes)},""" +
        """"sliceMaxP90Ms":${p90(maxes).r()},"sliceMaxMaxMs":${maxes.max().r()},"firstSliceMs":${med(firsts)},"sumMs":${med(sums)},"emitMs":${med(emit)}}"""
    }
    g.cmd("close")
    val line = """{"b1":1,"heavy":0,"shell":"$shell","engine":"${QuickJs.version}-native","warmup":$warmup,"iterations":$iterations,""" +
      """"nopMs":${med(nop)},"fullMs":${med(full)},"fullP90Ms":${p90(full).r()},"budgets":[${parts.joinToString(",")}]}"""
    println("QUICKJS_B1 $line")
    println("QJS B1 shell=$shell: full ${med(full)}/p90 ${p90(full).r()} ms, nop ${med(nop)} ms")
    return line
  } finally {
    g.zipline.close()
  }
}

private fun b1Sections(
  bundle: Path,
  manifest: ZiplineManifest,
  dispatcher: CoroutineDispatcher,
  shell: String,
  warmup: Int,
  iterations: Int,
  items: Int,
): String {
  val g = openGuest(bundle, manifest, dispatcher)
  try {
    g.cmd("init:mode=kotlinx,items=$items,b1=1,heavy=0")
    g.cmd("first")
    val oneGo = ArrayList<Double>()
    repeat(warmup + iterations) { i ->
      val (ms, _) = g.timed("b1prep:${i % 5}:0:$shell")
      check("Loading" in g.cmd("wire")) { "b1 sections shell=$shell one go: the batch does not show the header" }
      g.cmd("b1reset")
      if (i >= warmup) oneGo += ms
    }
    val starts = ArrayList<Double>()
    val slices = ArrayList<ArrayList<Double>>()
    val emits = ArrayList<ArrayList<Double>>()
    val calls = ArrayList<ArrayList<Double>>()
    val totals = ArrayList<Double>()
    val maxCalls = ArrayList<Double>()
    val callsPerIteration = ArrayList<Double>()
    if (shell.contains("-s")) {
      repeat(warmup + iterations) { i ->
        val (startMs, _) = g.timed("b1prep:${i % 5}:1:$shell")
        val s = ArrayList<Double>()
        val e = ArrayList<Double>()
        while (true) {
          check(s.size < 100) { "b1 sections shell=$shell: no end to the calls" }
          val (sliceMs, r) = g.timed("b1call")
          val (emitMs, _) = g.timed("b1emit")
          s += sliceMs
          e += emitMs
          if ("\"done\":true" in r) break
        }
        val lastText = if (shell.endsWith("s6")) "Email" else "Invoice"
        check(lastText in g.cmd("wire")) { "b1 sections shell=$shell: the last batch does not show $lastText" }
        g.cmd("b1reset")
        if (i >= warmup) {
          starts += startMs
          while (slices.size < s.size) {
            slices += ArrayList<Double>()
            emits += ArrayList<Double>()
            calls += ArrayList<Double>()
          }
          s.indices.forEach { k ->
            slices[k] += s[k]
            emits[k] += e[k]
            calls[k] += s[k] + e[k]
          }
          totals += startMs + s.sum() + e.sum()
          maxCalls += s.indices.maxOf { s[it] + e[it] }
          callsPerIteration += s.size.toDouble()
        }
      }
    }
    g.cmd("close")
    val perCall = slices.indices.joinToString(",") { k ->
      """{"call":$k,"slice":${med(slices[k])},"emit":${med(emits[k])},"sliceEmit":${med(calls[k])}}"""
    }
    val line = """{"b1sections":1,"shell":"$shell","engine":"${QuickJs.version}-native","warmup":$warmup,"iterations":$iterations,""" +
      """"oneGoMs":${med(oneGo)},"startMs":${if (starts.isEmpty()) "null" else med(starts)},"calls":${if (callsPerIteration.isEmpty()) "null" else med(callsPerIteration)},""" +
      """"totalMs":${if (totals.isEmpty()) "null" else med(totals)},"maxCallMs":${if (maxCalls.isEmpty()) "null" else med(maxCalls)},"maxCallP90Ms":${if (maxCalls.isEmpty()) "null" else p90(maxCalls).r()},"perCall":[$perCall]}"""
    println("QUICKJS_B1_SECTIONS $line")
    println("QJS B1 sections shell=$shell: one go ${med(oneGo)} ms" + if (starts.isEmpty()) "" else "; total ${med(totals)}; max call ${med(maxCalls)}/p90 ${p90(maxCalls).r()} ms")
    return line
  } finally {
    g.zipline.close()
  }
}

private fun median(xs: List<Double>): Double {
  val s = xs.sorted()
  return if (s.size % 2 == 1) s[s.size / 2] else (s[s.size / 2 - 1] + s[s.size / 2]) / 2
}

private fun med(xs: List<Double>): String = median(xs).r()

private fun p90(xs: List<Double>): Double {
  val s = xs.sorted()
  return s[minOf(s.size - 1, kotlin.math.ceil(0.9 * s.size).toInt() - 1)]
}

/** Two decimals, as the Mac harness prints (`"%.2f"`). */
private fun Double.r(): String {
  val hundredths = kotlin.math.round(this * 100).toLong()
  val whole = hundredths / 100
  val frac = (hundredths % 100).toString().padStart(2, '0')
  return "$whole.$frac"
}
