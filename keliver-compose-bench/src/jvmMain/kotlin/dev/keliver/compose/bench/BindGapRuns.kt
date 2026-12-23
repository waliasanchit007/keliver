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
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okio.Buffer

private fun med(xs: List<Double>): Double = xs.sorted().let { if (it.isEmpty()) 0.0 else (it[(it.size - 1) / 2] + it[it.size / 2]) / 2 }

/**
 * spike/bind-gap: the kit's arms in QuickJS, each phase of an open and of a back timed on this clock (BindGap.kt). Arms and
 * flag sets are interleaved, round by round; a round is a fresh engine. `gap=<arm>;<arm>`, `flags=<f>;<f>`, `rounds=3`.
 */
internal fun gapRuns(
  bundle: File,
  manifest: ZiplineManifest,
  dispatcher: CoroutineDispatcher,
  arms: List<String>,
  flagSets: List<String>,
  warmup: Int,
  iterations: Int,
  rounds: Int,
  split: Boolean,
) {
  val phases = listOf("click", "drain", "frameE", "frameM", "emit")
  // arm|flags|step phase -> one median per round.
  val all = LinkedHashMap<String, ArrayList<Double>>()
  val bytes = LinkedHashMap<String, String>()
  for (round in 1..rounds) for (arm in arms) for (flags in flagSets) {
    val zipline = Zipline.create(dispatcher)
    try {
      val js = zipline.quickJs
      for ((id, module) in manifest.modules) {
        zipline.loadJsModule(ZiplineFile.read(Buffer().write(File(bundle, module.url).readBytes())).quickjsBytecode.toByteArray(), id)
      }
      if (js.evaluate("typeof globalThis.guestProfile") != "function") {
        js.evaluate("require('${manifest.mainModuleId}').${manifest.mainFunction}()", "BindGapRuns.kt")
      }
      fun cmd(c: String): String = js.evaluate("globalThis.guestProfile('gap:$c')", "BindGapRuns.kt") as String
      cmd("init:$arm${if (split) ",split" else ""},flags=$flags")
      val ms = LinkedHashMap<String, ArrayList<Double>>()
      repeat(warmup + iterations) { i ->
        for (what in listOf("open-${i % 5}", "back")) {
          val step = what.substringBefore('-')
          cmd("aim:$what")
          var total = 0.0
          var state = ""
          for (p in phases) {
            val t = System.nanoTime()
            state = cmd("p:$p")
            val d = (System.nanoTime() - t) / 1e6
            total += d
            if (i >= warmup) ms.getOrPut("$step $p") { ArrayList() } += d
          }
          if (i >= warmup) ms.getOrPut("$step total") { ArrayList() } += total
          if (step == "open") check("Order #${1000 + i % 5}" in cmd("wire")) { "$arm $flags lap $i: the open's batch has no title" }
          bytes["$arm|$flags|$step"] = state
          cmd("p:live")
          val t = System.nanoTime()
          val end = cmd("settle")
          if (i >= warmup) ms.getOrPut("$step after") { ArrayList() } += (System.nanoTime() - t) / 1e6
          bytes["$arm|$flags|$step"] = "$state then $end"
        }
      }
      cmd("close")
      for ((k, v) in ms) all.getOrPut("$arm|$flags|$k") { ArrayList() } += med(v)
    } finally {
      zipline.close()
    }
  }
  for (arm in arms) for (flags in flagSets) for (step in listOf("open", "back")) {
    val cells = (phases + "total" + "after").joinToString("  ") { p ->
      val v = all["$arm|$flags|$step $p"].orEmpty()
      "$p ${"%.2f".format(med(v))}${if (p == "total") " (${"%.2f".format(v.minOrNull() ?: 0.0)}..${"%.2f".format(v.maxOrNull() ?: 0.0)})" else ""}"
    }
    println("GAP %-28s %-10s %-4s  %s  %s".format(arm, flags, step, cells, bytes["$arm|$flags|$step"]))
  }
}

/** The medians of the A12 session's marks per file, arm, size, step and entry state at the tap (laps 4 and on). */
internal fun a12Medians(dir: File) {
  val fields = listOf("click", "composed", "batchSent", "inTree", "drawn", "drawnEnd")
  for (f in dir.listFiles()!!.filter { it.extension == "txt" && it.name != "analysis.txt" }.sorted()) {
    val rows = LinkedHashMap<String, ArrayList<List<Int?>>>()
    var arm = ""
    var tap = "-"
    for (line in f.readLines()) {
      val o = runCatching { Json.parseToJsonElement(line.substring(line.indexOf('{'))).jsonObject }.getOrNull() ?: continue
      if (o["b5"]?.jsonPrimitive?.content == "start") {
        arm = "${o["arm"]!!.jsonPrimitive.content} ${o["size"]!!.jsonPrimitive.content}"
        continue
      }
      if ("composed" !in o || "i" !in o || o["i"]!!.jsonPrimitive.int <= 3) continue
      val step = o["bench"]!!.jsonPrimitive.content
      if (step.startsWith("open")) tap = o["n_atTap"]?.jsonPrimitive?.content ?: "-"
      val spike = if ("spike" in (o["x"]?.jsonPrimitive?.content ?: "")) " SPIKE" else ""
      rows.getOrPut("$arm$spike $step atTap=$tap") { ArrayList() } += fields.map { o[it]?.jsonPrimitive?.int }
    }
    for ((k, v) in rows.toSortedMap()) {
      println("A12 %-11s %-28s n=%-3d %s".format(f.name, k, v.size, fields.indices.joinToString(" ") { i -> "${fields[i]} ${med(v.mapNotNull { it[i]?.toDouble() }).toInt()}" } + " gap ${med(v.mapNotNull { r -> r[2]?.minus(r[1] ?: 0)?.toDouble() }).toInt()}"))
    }
  }
}
