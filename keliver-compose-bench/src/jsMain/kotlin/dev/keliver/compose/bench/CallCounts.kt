/*
 * Copyright (C) 2026 Keliver contributors.
 * Licensed under the Apache License, Version 2.0.
 */
package dev.keliver.compose.bench

/*
 * Counts what the guest does per step, in Node (docs/GUEST_PROFILE.md, "The core group's cost"): the call count of every
 * function (V8's precise coverage), the bytes each function allocates (the sampling heap profiler, collected objects
 * included) and a CPU profile's self and inclusive time by function. Counts do not depend on the machine's load.
 * `:keliver-compose-bench:jsNodeProductionRun -PprofileJitless "-PprofileArgs=counts=<out dir>"` writes
 * <kind>.calls.tsv, <kind>.alloc.tsv, <kind>.self.tsv, <kind>.incl.tsv and <kind>.wire.json for first, open and back.
 */

private val KINDS = listOf("first", "open", "back")

internal fun countCalls(out: String, mode: String, iterations: Int, command: (String) -> String) {
  val require: dynamic = js("require")
  val fs = require("fs")
  fs.mkdirSync(out, js("({recursive:true})"))
  val session: dynamic = js("new (require('inspector').Session)()")
  session.connect()
  fun post(method: String, params: dynamic): dynamic {
    var result: dynamic = null
    session.post(method, params) { e: dynamic, r: dynamic ->
      if (e != null) error("$method: ${JSON.stringify(e)}")
      result = r
    }
    return result
  }
  fun key(url: String, name: String) = url.substringAfterLast('/').removeSuffix(".js") + "|" + name.ifEmpty { "(anon)" }

  fun pass(n: Int, around: (String, () -> String) -> String) {
    repeat(n) {
      command("init:mode=$mode,items=20")
      around("first") { command("first") }
      for (j in 0 until 5) {
        around("open") { command("open:$j") }
        around("back") { command("back") }
      }
      command("close")
    }
  }
  fun write(kind: String, what: String, values: Map<String, Double>) {
    val text = values.entries.sortedByDescending { it.value }.joinToString("\n", postfix = "\n") { "${(it.value * 1000).toLong() / 1000.0}\t${it.key}" }
    fs.writeFileSync("$out/$kind.$what.tsv", text)
  }
  fun totals(m: Map<String, HashMap<String, Double>>, what: String, n: Map<String, Int>, unit: Double) = KINDS.forEach { k ->
    val per = m.getValue(k).mapValues { it.value / n.getValue(k) / unit }
    write(k, what, per)
    if (what != "incl") println("COUNTS $k $what total ${per.values.sum().toLong()}")
  }
  fun maps() = KINDS.associateWith { HashMap<String, Double>() }

  val last = HashMap<String, String>()
  pass(2) { k, f -> f().also { last[k] = it; fs.writeFileSync("$out/$k.wire.json", command("wire")) } }
  KINDS.forEach { println("COUNTS $it ${last[it]}") }

  // Calls, per step.
  post("Profiler.enable", js("({})"))
  post("Profiler.startPreciseCoverage", js("({callCount:true,detailed:false})"))
  val calls = maps()
  val n = HashMap<String, Int>()
  pass(1) { kind, f ->
    post("Profiler.takePreciseCoverage", js("({})"))
    val r = f()
    val scripts = post("Profiler.takePreciseCoverage", js("({})")).result.unsafeCast<Array<dynamic>>()
    n[kind] = (n[kind] ?: 0) + 1
    for (s in scripts) {
      val url = s.url.unsafeCast<String>()
      if (url.startsWith("node:") || url.isEmpty()) continue
      for (fn in s.functions.unsafeCast<Array<dynamic>>()) {
        val count = fn.ranges[0].count.unsafeCast<Double>()
        if (count == 0.0) continue
        val id = key(url, fn.functionName.unsafeCast<String>())
        calls.getValue(kind).let { it[id] = (it[id] ?: 0.0) + count }
      }
    }
    r
  }
  post("Profiler.stopPreciseCoverage", js("({})"))
  totals(calls, "calls", n, 1.0)

  // Allocated bytes, per step.
  val bytes = maps()
  n.clear()
  pass(3) { kind, f ->
    post("HeapProfiler.startSampling", js("({samplingInterval:256,includeObjectsCollectedByMajorGC:true,includeObjectsCollectedByMinorGC:true})"))
    val r = f()
    val head = post("HeapProfiler.stopSampling", js("({})")).profile.head
    n[kind] = (n[kind] ?: 0) + 1
    fun walk(node: dynamic) {
      val size = node.selfSize.unsafeCast<Double>()
      if (size > 0) {
        val id = key(node.callFrame.url.unsafeCast<String>(), node.callFrame.functionName.unsafeCast<String>())
        bytes.getValue(kind).let { it[id] = (it[id] ?: 0.0) + size }
      }
      for (c in node.children.unsafeCast<Array<dynamic>>()) walk(c)
    }
    walk(head)
    r
  }
  totals(bytes, "alloc", n, 1.0)

  // Self and inclusive microseconds, per step (V8's interpreter with --jitless: a shape, not QuickJS's milliseconds).
  val self = maps()
  val incl = maps()
  n.clear()
  post("Profiler.setSamplingInterval", js("({interval:100})"))
  pass(iterations) { kind, f ->
    post("Profiler.start", js("({})"))
    val r = f()
    val profile = post("Profiler.stop", js("({})")).profile
    n[kind] = (n[kind] ?: 0) + 1
    val names = HashMap<Int, String>()
    val parent = HashMap<Int, Int>()
    for (x in profile.nodes.unsafeCast<Array<dynamic>>()) {
      val id = x.id.unsafeCast<Int>()
      names[id] = key(x.callFrame.url.unsafeCast<String>(), x.callFrame.functionName.unsafeCast<String>())
      if (x.children != undefined) for (c in x.children.unsafeCast<Array<Int>>()) parent[c] = id
    }
    val samples = profile.samples.unsafeCast<Array<Int>>()
    val deltas = profile.timeDeltas.unsafeCast<Array<Double>>()
    for (i in samples.indices) {
      val us = deltas[i]
      val id = names.getValue(samples[i])
      self.getValue(kind).let { it[id] = (it[id] ?: 0.0) + us }
      val seen = HashSet<String>()
      var p: Int? = samples[i]
      while (p != null) {
        val name = names.getValue(p)
        if (seen.add(name)) incl.getValue(kind).let { it[name] = (it[name] ?: 0.0) + us }
        p = parent[p]
      }
    }
    r
  }
  totals(self, "self", n, 1.0)
  totals(incl, "incl", n, 1.0)
}
