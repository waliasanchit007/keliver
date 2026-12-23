/*
 * Copyright (C) 2026 Keliver contributors.
 * Licensed under the Apache License, Version 2.0.
 */
package dev.keliver.compose.bench

import app.cash.zipline.Zipline
import app.cash.zipline.ZiplineManifest
import app.cash.zipline.loader.ZiplineFile
import java.io.File
import java.lang.management.ManagementFactory
import java.util.concurrent.Executors
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.runBlocking
import okio.Buffer

/*
 * Compares saved guest bundles (`:keliver-compose-bench:saveBundle`) in QuickJS, interleaved: round by round, one fresh
 * engine per bundle, the order reversed every other round. Times are the engine thread's CPU time, which other builds on
 * the machine disturb less than the wall clock.
 * Args: <parent dir of the bundles> <name+name+...> [rounds=3] [iterations=30] [mode=kotlinx+none].
 */
fun main(args: Array<String>) {
  val parent = File(args[0])
  val names = args[1].split('+')
  val rounds = args.getOrNull(2)?.toInt() ?: 3
  val iterations = args.getOrNull(3)?.toInt() ?: 30
  val modes = (args.getOrNull(4) ?: "kotlinx").split('+')
  val executor = Executors.newSingleThreadExecutor()
  val dispatcher = executor.asCoroutineDispatcher()
  val cpu = ManagementFactory.getThreadMXBean()
  val all = LinkedHashMap<String, MutableList<DoubleArray>>()
  val shapes = LinkedHashMap<String, String>()
  try {
    runBlocking(dispatcher) {
      for (round in 0 until rounds) {
        for (mode in modes) {
          for (name in if (round % 2 == 0) names else names.reversed()) {
            // `bundle@3`: the bundle with the throwaway switch ModifierEventsVariant at 3.
            val bundle = File(parent, name.substringBefore('@'))
            val manifest = ZiplineManifest.decodeJson(File(bundle, "manifest.zipline.json").readText())
            val zipline = Zipline.create(dispatcher)
            try {
              val js = zipline.quickJs
              for ((id, module) in manifest.modules) {
                zipline.loadJsModule(ZiplineFile.read(Buffer().write(File(bundle, module.url).readBytes())).quickjsBytecode.toByteArray(), id)
              }
              if (js.evaluate("typeof globalThis.guestProfile") != "function") js.evaluate("require('${manifest.mainModuleId}').${manifest.mainFunction}()", "x.kt")
              var last = ""
              fun timed(c: String): Double {
                val t = cpu.currentThreadCpuTime
                last = js.evaluate("globalThis.guestProfile('$c')", "x.kt") as String
                return (cpu.currentThreadCpuTime - t) / 1e6
              }
              timed("init:mode=$mode,items=20,variant=${name.substringAfter('@', "0")}")
              val first = timed("first")
              val shape = StringBuilder("first $last")
              val open = ArrayList<Double>()
              val back = ArrayList<Double>()
              repeat(3 + iterations) { i ->
                val o = timed("open:${i % 5}")
                if (i == 0) shape.append("\n  open $last")
                val b = timed("back")
                if (i == 0) shape.append("\n  back $last")
                if (i >= 3) {
                  open += o
                  back += b
                }
              }
              timed("close")
              // The first composition again in the same engine: without the one-time initialisation of the modules' values.
              timed("init:mode=$mode,items=20,variant=${name.substringAfter('@', "0")}")
              val again = timed("first")
              timed("close")
              val row = doubleArrayOf(open.sorted()[open.size / 2], back.sorted()[back.size / 2], first, again)
              all.getOrPut("$name $mode") { ArrayList() } += row
              shapes["$name $mode"] = shape.toString()
              println("COMPARE round=$round $name $mode open=%.2f back=%.2f first=%.2f again=%.2f".format(row[0], row[1], row[2], row[3]))
            } finally {
              zipline.close()
            }
          }
        }
      }
    }
  } finally {
    dispatcher.close()
    executor.shutdown()
  }
  shapes.forEach { (k, v) -> println("SHAPE $k\n  $v") }
  all.forEach { (k, rows) ->
    val m = (0..3).map { i -> rows.map { it[i] }.sorted()[rows.size / 2] }
    println("MEDIAN %-40s open=%.2f back=%.2f first=%.2f again=%.2f".format(k, m[0], m[1], m[2], m[3]))
  }
}
