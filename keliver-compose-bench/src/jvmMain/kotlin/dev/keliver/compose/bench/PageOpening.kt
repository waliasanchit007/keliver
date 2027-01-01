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
          settle(call, onStep = ::record)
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

/**
 * What the per-frame lambdas of a page cost (docs/COMPOSE_GENERATOR_DESIGN.md §37.8; the guest's side is PerFramePages.kt). A new
 * engine per iteration, each page and each bundle in turn. `opening`: the first call and the frames after it, their sum and the
 * longest one. `flip`: the frame in which the page's state changed and the frames after it. `idle`: a frame that something on the
 * page asked for while nothing changed (`none+ask` is the same frame of an empty page). `resize`: a frame after the host laid the
 * blocks out at another size. `runs` counts the runs of the page's lambdas. The batches of one run are in `<out>/<label>-wire`.
 */
internal fun perFramePages(
  bundles: List<Pair<String, File>>,
  dispatcher: CoroutineDispatcher,
  kinds: List<String>,
  iterations: Int,
  out: File,
  label: String,
) {
  val engines = bundles.map { (tag, dir) -> tag to PageEngine(dir) }
  val times = LinkedHashMap<String, MutableList<Double>>()
  val counts = LinkedHashMap<String, Int>()
  val wires = LinkedHashMap<String, StringBuilder>()
  repeat(iterations) { iteration ->
    for (kind in kinds) {
      for ((tag, engine) in engines) {
        engine.run(dispatcher) { call ->
          fun wire(step: PageStep) {
            if (iteration > 0 || "\"bytes\":0" in step.answer) return
            wires.getOrPut("$kind-$tag") { StringBuilder() }.append("== ${step.name}\n").append(call("perpageWire").answer).append('\n')
          }
          fun record(name: String, steps: List<PageStep>) {
            times.getOrPut("$kind $tag $name total") { ArrayList() }.add(steps.sumOf { it.ms })
            times.getOrPut("$kind $tag $name longest") { ArrayList() }.add(steps.maxOf { it.ms })
            counts["$kind $tag $name"] = steps.sumOf { runsOf(it.answer) }
          }
          fun withLater(command: String): List<PageStep> {
            val first = call(command)
            wire(first)
            return listOf(first) + settle(call, "perpageFrame", ::wire)
          }
          if (kind.endsWith("~phases")) {
            // The parts of the recognition, which cost time themselves: to compare with each other, not with the other lines.
            call("perpagePhased:${kind.removeSuffix("~phases")}")
            settle(call, "perpageFrame")
            val report = call("perpagePhases").answer
            if (iteration == iterations - 1) println("PERPAGE-PHASES $kind $tag\n$report")
          } else if (kind.endsWith("+ask")) {
            call("perpage:$kind")
            repeat(60) { call("perpageFrame") }
            repeat(20) { record("idle", listOf(call("perpageFrame"))) }
            repeat(20) { record("resize", listOf(call("perpageResize"))) }
          } else {
            val opening = withLater("perpage:$kind")
            record("first", opening.take(1))
            record("opening", opening)
            if (kind.startsWith("bar") || kind.startsWith("fade")) repeat(4) { n -> record("flip${n + 1}", withLater("perpageFlip")) }
          }
        }
      }
    }
  }
  val lines = times.map { (name, ms) ->
    val sorted = ms.sorted()
    "%-34s median %8.2f  min %8.2f  max %8.2f  runs %d"
      .format(name, sorted[sorted.size / 2], sorted.first(), sorted.last(), counts.getValue(name.substringBeforeLast(' ')))
  }
  lines.forEach { println("PERPAGE $it") }
  File(out, "$label.txt").writeText(lines.joinToString("\n", postfix = "\n"))
  File(out, "$label-wire").mkdirs()
  wires.forEach { (name, text) -> File(out, "$label-wire/$name.txt").writeText(text.toString()) }
}

private fun runsOf(answer: String): Int = answer.substringAfter("\"runs\":", "0").takeWhile { it.isDigit() }.toInt()

private fun settle(call: (String) -> PageStep, frame: String = "pageFrame", onStep: (PageStep) -> Unit = {}): List<PageStep> {
  val later = ArrayList<PageStep>()
  while (true) {
    val step = call(frame)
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
      // Compose prints a composition's exception before it rethrows it: without a console the print fails and hides it.
      quickJs.evaluate("globalThis.console = globalThis.console || { log: function(m) { this.said = (this.said || '') + m + '\\n' } }; 1", "PageOpening.kt")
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
