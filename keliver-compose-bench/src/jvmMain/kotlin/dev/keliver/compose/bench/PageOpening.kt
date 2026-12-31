/*
 * Copyright (C) 2026 Keliver contributors.
 * Licensed under the Apache License, Version 2.0.
 */
package dev.keliver.compose.bench

import app.cash.zipline.Zipline
import app.cash.zipline.ZiplineManifest
import app.cash.zipline.loader.ZiplineFile
import java.io.File
import kotlinx.coroutines.CoroutineDispatcher
import okio.Buffer

/** One call of the guest: its time on the JVM's clock and what it answered. */
private class PageStep(val name: String, val ms: Double, val answer: String)

/**
 * Opening an ordinary page (docs/GUEST_PROFILE.md, "Opening an ordinary page"; the guest's side is WeatherPageRun.kt). A new
 * engine per iteration, each kind of page and each bundle in turn in every round, so that a slow moment of this machine falls
 * on all of them. Per opening: the tap's frame (`open`), the frames after it (`openLater`, their sum), the frame that brings the
 * data (`data`) and the frames after it. [opens] openings per engine: the first pays what an engine builds once.
 *
 * Then one run per kind and bundle that counts what composes, and writes the batches to `<out>/<label>-wire`: two bundles that
 * should send the same are compared step by step.
 */
internal fun pageOpenings(
  bundles: List<Pair<String, File>>,
  dispatcher: CoroutineDispatcher,
  kinds: List<String>,
  iterations: Int,
  opens: Int,
  out: File,
  label: String,
) {
  val engines = bundles.map { (tag, dir) -> tag to PageEngine(dir) }
  val times = LinkedHashMap<String, MutableList<Double>>()
  repeat(iterations) {
    for (kind in kinds) {
      for ((tag, engine) in engines) {
        engine.run(dispatcher) { call ->
          call("page:$kind")
          settle(call)
          for (n in 1..opens) {
            val prefix = "$kind $tag open$n"
            fun add(step: String, ms: Double) = times.getOrPut("$prefix $step") { ArrayList() }.add(ms)
            add("open", call("pageOpen").ms)
            add("openLater", settle(call).sumOf { it.ms })
            add("data", call("pageData").ms)
            add("dataLater", settle(call).sumOf { it.ms })
            add("back", call("pageBack").ms)
            settle(call)
          }
        }
      }
    }
  }
  val lines = times.map { (name, ms) ->
    val sorted = ms.sorted()
    "%-32s median %7.2f  min %7.2f  max %7.2f".format(name, sorted[sorted.size / 2], sorted.first(), sorted.last())
  }
  lines.forEach { println("PAGE $it") }
  File(out, "$label.txt").writeText(lines.joinToString("\n", postfix = "\n"))

  for (kind in kinds) {
    val batches = engines.map { (tag, engine) ->
      val steps = ArrayList<Pair<PageStep, String>>()
      engine.run(dispatcher) { call ->
        val counts = StringBuilder()
        fun record(step: PageStep) {
          steps += step to if ("\"bytes\":0" in step.answer) "" else call("pageWire").answer
          counts.append("== ${step.name}\n").append(call("pageCounts").answer).append('\n')
        }
        fun recordWithLater(command: String) {
          record(call(command))
          settle(call, ::record)
        }
        recordWithLater("page:$kind+count")
        recordWithLater("pageOpen")
        recordWithLater("pageData")
        recordWithLater("pageBack")
        File(out, "$label-counts-$kind-$tag.txt").writeText(counts.toString())
      }
      steps.forEach { (step, _) -> println("PAGE-STEP $kind $tag ${step.name} ${step.answer}") }
      File(out, "$label-wire").mkdirs()
      File(out, "$label-wire/$kind-$tag.txt").writeText(steps.joinToString("\n") { (step, wire) -> "== ${step.name}\n${wire.replace("],[", "],\n[")}" })
      steps.map { it.second }
    }
    if (batches.size > 1) println("PAGE-SAME $kind ${batches.map { it == batches.first() }}")
  }
}

private fun settle(call: (String) -> PageStep, onStep: (PageStep) -> Unit = {}): List<PageStep> {
  val later = ArrayList<PageStep>()
  while (true) {
    val step = call("pageFrame")
    if (step.answer == "{}") return later
    check(later.size < 400) { "the page still asks for frames" }
    later += step
    onStep(step)
  }
}

private class PageEngine(bundle: File) {
  private val manifest = ZiplineManifest.decodeJson(File(bundle, "manifest.zipline.json").readText())
  private val modules = manifest.modules.map { (id, module) ->
    id to ZiplineFile.read(Buffer().write(File(bundle, module.url).readBytes())).quickjsBytecode.toByteArray()
  }

  fun run(dispatcher: CoroutineDispatcher, block: ((String) -> PageStep) -> Unit) {
    val zipline = Zipline.create(dispatcher)
    try {
      for ((id, bytecode) in modules) zipline.loadJsModule(bytecode, id)
      val quickJs = zipline.quickJs
      if (quickJs.evaluate("typeof globalThis.guestProfile") != "function") {
        quickJs.evaluate("require('${manifest.mainModuleId}').${manifest.mainFunction}()", "PageOpening.kt")
      }
      block { command ->
        val start = System.nanoTime()
        val answer = quickJs.evaluate("globalThis.guestProfile('$command')", "PageOpening.kt") as String
        PageStep(command, (System.nanoTime() - start) / 1e6, answer)
      }
    } finally {
      zipline.close()
    }
  }
}
