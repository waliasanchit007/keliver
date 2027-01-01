/*
 * Copyright (C) 2026 Keliver contributors.
 * Licensed under the Apache License, Version 2.0.
 */
package dev.keliver.compose.bench

import app.cash.zipline.QuickJs
import app.cash.zipline.Zipline
import app.cash.zipline.ZiplineManifest
import app.cash.zipline.loader.ZiplineFile
import java.io.File
import okio.Buffer
import java.util.concurrent.Executors
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.runBlocking

/*
 * The guest profile in Zipline's own QuickJS (docs/GUEST_PROFILE.md, part 2b): the JVM build of
 * Zipline 1.28.0 ships the same QuickJS the phones run, built for this Mac. This loads the guest
 * profile's production .zipline bytecode (compiled by the Zipline Gradle plugin, as an app's bundle
 * is), module by module in the manifest's order, then drives the steps through
 * `globalThis.guestProfile(command)` and times each one on the JVM's clock.
 *
 * Args: <bundle dir> <out dir> <comma args>. Args: `gc=default+4+16+64` (MiB; `default` leaves
 * QuickJS's threshold as Zipline sets it), `modes=kotlinx+direct+none`, `warmup=3`, `iterations=30`,
 * `items=20`, `label=<text>` (names the output file), `retain=1` (NF1's retained back stack).
 * NF3: `prepared=0|1` (the prepared stack, at that depth), `press=1` (a timed touch-down step before
 * each open, and a series of 10 cancelled presses at the end), `viewport=<rows>` (the host's
 * viewport report after a list is created, timed as its own step), `sized=0` (no viewport-sized
 * first window).
 * `cycles=N` instead runs the memory-growth readings (`memoryCycles`; with `gcEvery`, `probeEvals`).
 * NF5: `nf5=fresh+rebind+shown` (with `heavy=0+1`) instead runs [nf5Runs], the go/no-go for
 * pre-composed destinations (docs/SHOW_BEFORE_COMPUTE.md, appendix).
 */
fun main(args: Array<String>) {
  val bundle = File(args[0])
  val out = File(args[1]).apply { mkdirs() }
  // Which engine this run loaded: 2021-03-27 as shipped, 2026-06-04 on NF2's fork (engine/zipline-fork).
  println("QJS engine: QuickJS ${QuickJs.version}")
  val a = args.getOrElse(2) { "" }.split(',').map { it.trim() }.filter { '=' in it }
    .associate { it.substringBefore('=') to it.substringAfter('=') }
  val gcs = (a["gc"] ?: "default").split('+')
  val modes = (a["modes"] ?: "kotlinx").split('+')
  val warmup = (a["warmup"] ?: "3").toInt()
  val iterations = (a["iterations"] ?: "30").toInt()
  val items = (a["items"] ?: "20").toInt()
  val label = a["label"] ?: "quickjs"
  withReload = a["reload"] == "1"
  retain = a["retain"] == "1"
  nf3Args = listOf("prepared", "press", "viewport", "sized").mapNotNull { k -> a[k]?.let { "$k=$it" } }.joinToString("") { ",$it" }
  press = a["press"] == "1"

  val manifest = ZiplineManifest.decodeJson(File(bundle, "manifest.zipline.json").readText())
  val executor = Executors.newSingleThreadExecutor()
  val dispatcher = executor.asCoroutineDispatcher()
  val nf5 = a["nf5"]
  if (a["serial"] != null) {
    // Serialization share (docs/GUEST_PROFILE.md): `serial=0+1` (the detail weights), `replays=500`.
    try {
      runBlocking(dispatcher) {
        serialShare(bundle, manifest, dispatcher, a["serial"]!!.split('+'), warmup, iterations, items, (a["replays"] ?: "500").toInt(), File(out, "$label.jsonl"))
      }
    } finally {
      dispatcher.close()
      executor.shutdown()
    }
    return
  }
  if (a["b1bind"] != null) {
    // NF5 B1's bind cost (docs/nf5-b1/SECTIONS.md, "Bind cost"): `b1bind=1`, `shells=bheavy+bheavy-s2+bheavy-s4+bheavy-s6`.
    try {
      runBlocking(dispatcher) {
        b1BindRuns(bundle, manifest, dispatcher, (a["shells"] ?: "bheavy+bheavy-s2+bheavy-s4+bheavy-s6").split('+'), warmup, iterations, items, File(out, "$label.jsonl"))
      }
    } finally {
      dispatcher.close()
      executor.shutdown()
    }
    return
  }
  if (a["b1list"] != null) {
    // NF5 B1 list kind's bind (docs/nf5-b1/SECTIONS.md, "The list kind's bind"): `b1list=1`, `shells=blist-r3+blist-open`.
    try {
      runBlocking(dispatcher) {
        b1ListRuns(bundle, manifest, dispatcher, (a["shells"] ?: "blist-r3+blist-open").split('+'), warmup, iterations, items, File(out, "$label.jsonl"))
      }
    } finally {
      dispatcher.close()
      executor.shutdown()
    }
    return
  }
  if (a["b1sec"] != null) {
    // NF5 B1 sections (docs/nf5-b1/SECTIONS.md): `b1sec=1`, `shells=heavy+heavy-s2+heavy-s4`.
    try {
      runBlocking(dispatcher) {
        b1SectionRuns(bundle, manifest, dispatcher, (a["shells"] ?: "heavy+heavy-s2+heavy-s4").split('+'), warmup, iterations, items, File(out, "$label.jsonl"))
      }
    } finally {
      dispatcher.close()
      executor.shutdown()
    }
    return
  }
  if (a["b1"] != null) {
    // NF5 B1's slices (docs/nf5-b1/README.md): `b1=1`, `heavy=0+1`, `shells=full+simple+heavy+list`
    // (default full: the detail with its data), `budgets=<checks>+…`.
    try {
      runBlocking(dispatcher) {
        b1Runs(bundle, manifest, dispatcher, (a["heavy"] ?: "0").split('+'), (a["shells"] ?: "full").split('+'), (a["budgets"] ?: "4+16+64+1000000").split('+').map { it.toInt() }, warmup, iterations, items, File(out, "$label.jsonl"), a["b1mode"] ?: "kotlinx")
      }
    } finally {
      dispatcher.close()
      executor.shutdown()
    }
    return
  }
  if (nf5 != null) {
    // NF5's go/no-go (docs/SHOW_BEFORE_COMPUTE.md, appendix): `nf5=fresh+rebind+shown`, `heavy=0+1`.
    try {
      runBlocking(dispatcher) {
        nf5Runs(bundle, manifest, dispatcher, nf5.split('+'), (a["heavy"] ?: "0").split('+'), warmup, iterations, items, File(out, "$label.jsonl"), (a["animopen"] ?: "-1").split('+'), (a["animkind"] ?: "animated").split('+'), (a["rounds"] ?: "1").toInt())
      }
    } finally {
      dispatcher.close()
      executor.shutdown()
    }
    return
  }
  // `keep=<dir>`: keep a copy of this run's bundle there, to pass as `bundleB=` (or as the first argument) of a later
  // run after the guest changed (MS4-20d's before/after).
  a["keep"]?.let { bundle.copyRecursively(File(it), overwrite = true) }
  if (a["perframe"] != null) {
    // MS4-51b slice 2b: the per-frame probe in this engine (docs/COMPOSE_GENERATOR_DESIGN.md §37.2), `perframe=1`.
    try {
      perFrameRuns(bundle, manifest, dispatcher, warmup, iterations, File(out, "$label.jsonl"))
    } finally {
      dispatcher.close()
      executor.shutdown()
    }
    return
  }
  if (a["drawings"] != null) {
    // docs/MOVING_DRAWINGS.md, "Cost": `drawings=1`.
    try {
      drawingRuns(bundle, manifest, dispatcher, warmup, iterations, File(out, "$label.jsonl"))
    } finally {
      dispatcher.close()
      executor.shutdown()
    }
    return
  }
  if (a["cards"] != null) {
    // The first opening of a screen with nine tilting cards (design §37.6): `cards=plain+same+own`, a new engine per iteration.
    try {
      tiltCardsRuns(bundle, manifest, dispatcher, a["cards"]!!.split('+'), iterations, File(out, "$label.jsonl"))
    } finally {
      dispatcher.close()
      executor.shutdown()
    }
    return
  }
  val readlog = a["readlog"]
  if (readlog != null) {
    // MS4-20b: the read log's cost, `readlog=<rows>` (docs/COMPOSE_GENERATOR_DESIGN.md §28).
    try {
      runBlocking(dispatcher) { readLogRuns(bundle, dispatcher, readlog.toInt(), warmup, iterations, File(out, "$label.jsonl"), (a["rounds"] ?: "5").toInt(), a["bundleB"]?.let(::File), (a["variants"] ?: "plain+bypass+animated").split('+')) }
    } finally {
      dispatcher.close()
      executor.shutdown()
    }
    return
  }
  val cycles = a["cycles"]?.toInt()
  if (cycles != null) {
    // Memory growth per navigation (docs/GUEST_PROFILE.md): one line per open/back cycle.
    try {
      runBlocking(dispatcher) {
        for (mode in modes) {
          memoryCycles(bundle, manifest, mode, items, cycles, (a["gcEvery"] ?: "0").toInt(), (a["probeEvals"] ?: "0").toInt(), File(out, "$label-$mode.jsonl"), dispatcher)
        }
      }
    } finally {
      dispatcher.close()
      executor.shutdown()
    }
    return
  }
  val lines = ArrayList<String>()
  // Every step's batch (hash and byte count), per run: the encodings that record values must send
  // the same batches step for step. `none` records structure only, so it is not compared.
  var reference: Pair<String, List<String>>? = null
  var compared = 0
  try {
    runBlocking(dispatcher) {
      for (mode in modes) {
        for (gc in gcs) {
          val (line, batches) = runOne(bundle, manifest, dispatcher, mode, gc, warmup, iterations, items)
          println("QUICKJS_PROFILE $line")
          lines += line
          if (mode == "none") continue
          val ref = reference
          if (ref == null) {
            reference = "$mode/gc=$gc" to batches
          } else {
            check(ref.second.size == batches.size) { "$mode/gc=$gc ran ${batches.size} steps, ${ref.first} ${ref.second.size}" }
            for (i in batches.indices) {
              check(batches[i] == ref.second[i]) {
                "$mode/gc=$gc step $i sent a different batch than ${ref.first}: ${batches[i]} vs ${ref.second[i]}"
              }
            }
            compared++
          }
        }
      }
    }
  } finally {
    dispatcher.close()
    executor.shutdown()
  }
  val ref = reference
  println(
    if (ref == null || compared == 0) "QJS batches: nothing to compare"
    else "QJS batches: ${compared + 1} runs sent identical batches at all ${ref.second.size} steps (hash and bytes, against ${ref.first})",
  )
  File(out, "$label.jsonl").writeText(lines.joinToString("\n", postfix = "\n"))
}

/**
 * MS4-20b: [rows] rows each reading one animated value (`animated`), against the same rows with a plain
 * value (`plain`), in QuickJS: the first composition and a pass in which every row's target changes. One
 * line per variant; the difference is the read log's cost on a list-heavy pass.
 */
/**
 * MS4-51b slice 2b: the per-frame probe and the forms it recognises, run in Zipline's QuickJS (the guest profile's production
 * bundle; the cases are PerFrameProbeProfile.kt's). Each case is verified once (the form against the lambda's own arithmetic,
 * measured IN the engine: any failure fails the run), then its probe is timed [iterations] times after [warmup] on the JVM's
 * clock: the whole `evaluate` call, the probe plus the string it returns. `calls` is how many times the lambda ran.
 */
private fun perFrameRuns(
  bundle: File,
  manifest: ZiplineManifest,
  dispatcher: kotlinx.coroutines.CoroutineDispatcher,
  warmup: Int,
  iterations: Int,
  outFile: File,
) {
  val lines = ArrayList<String>()
  val zipline = Zipline.create(dispatcher)
  try {
    val quickJs = zipline.quickJs
    for ((id, module) in manifest.modules) {
      val ziplineFile = ZiplineFile.read(Buffer().write(File(bundle, module.url).readBytes()))
      zipline.loadJsModule(ziplineFile.quickjsBytecode.toByteArray(), id)
    }
    if (quickJs.evaluate("typeof globalThis.guestProfile") != "function") {
      quickJs.evaluate("require('${manifest.mainModuleId}').${manifest.mainFunction}()", "QuickJsProfile.kt")
    }
    fun cmd(c: String): String = quickJs.evaluate("globalThis.guestProfile('$c')", "QuickJsProfile.kt") as String
    println("QJS engine: QuickJS ${QuickJs.version}")
    val failures = ArrayList<String>()
    // The very first probe of a launch (review of #541: what a user pays): a FRESH engine for each case, the case's probe once, timed
    // on the same clock as the warm ones (nothing run before it in that engine but the module's start).
    fun firstProbeOnFreshEngine(case: String): Double {
      val fresh = Zipline.create(dispatcher)
      try {
        for ((id, module) in manifest.modules) {
          val ziplineFile = ZiplineFile.read(Buffer().write(File(bundle, module.url).readBytes()))
          fresh.loadJsModule(ziplineFile.quickjsBytecode.toByteArray(), id)
        }
        if (fresh.quickJs.evaluate("typeof globalThis.guestProfile") != "function") {
          fresh.quickJs.evaluate("require('${manifest.mainModuleId}').${manifest.mainFunction}()", "QuickJsProfile.kt")
        }
        val t = System.nanoTime()
        fresh.quickJs.evaluate("globalThis.guestProfile('perframe:$case,cold')", "QuickJsProfile.kt")
        return (System.nanoTime() - t) / 1e6
      } finally {
        fresh.close()
      }
    }
    for (case in cmd("perframe:names").split(',')) {
      val firstEngineMs = List(3) { firstProbeOnFreshEngine(case) }
      println("PERFRAME-FIRST $case first probe of a fresh engine, ms (3 engines): ${firstEngineMs.joinToString { "%.1f".format(it) }}")
      val verified = cmd("perframe:$case,verify")
      if (!verified.contains("\"ok\":true")) failures += verified
      // A first open: the guest's remembered forms are forgotten before each probe (design §37.5).
      repeat(warmup) { cmd("perframe:$case,cold") }
      val times = ArrayList<Double>()
      repeat(iterations) {
        val t = System.nanoTime()
        cmd("perframe:$case,cold")
        times += (System.nanoTime() - t) / 1e6
      }
      // The next open, answered from the remembered forms.
      val warmTimes = ArrayList<Double>()
      repeat(warmup) { cmd("perframe:$case,probe") }
      repeat(iterations) {
        val t = System.nanoTime()
        cmd("perframe:$case,probe")
        warmTimes += (System.nanoTime() - t) / 1e6
      }
      val warmCalls = Regex(""""calls":(\d+)""").find(cmd("perframe:$case,probe"))?.groupValues?.get(1)
      val calls = Regex(""""calls":(\d+)""").find(verified)?.groupValues?.get(1)
      val ulps = Regex(""""maxUlps":([0-9.eE+-]+)""").find(verified)?.groupValues?.get(1)
      val differing = Regex(""""differing":(\d+)""").find(verified)?.groupValues?.get(1)
      val line = """{"case":"$case","engine":"${QuickJs.version}","calls":$calls,"firstEngineMedianMs":${median(firstEngineMs)},"probeMedianMs":${median(times)},"probeMinMs":${times.min()},"probeMaxMs":${times.max()},"warmMedianMs":${median(warmTimes)},"warmCalls":$warmCalls,""" +
        """"iterations":$iterations,"maxUlpsOrOff":$ulps,"differingInputs":$differing,"verified":$verified}"""
      println("PERFRAME $line")
      // The parts of the probe (design §37.5): calls and milliseconds per part, over 20 probes (the guest's clock, so they sum to about 20 times the median).
      println("PERFRAME-PARTS " + cmd("perframe:$case,phases20"))
      lines += line
    }
    outFile.writeText(lines.joinToString("\n", postfix = "\n"))
    check(failures.isEmpty()) { "the per-frame forms are not within the tolerance in this engine: ${failures.joinToString()}" }
  } finally {
    zipline.close()
  }
}

/**
 * docs/MOVING_DRAWINGS.md, "Cost": one recording of a still drawing, against the recording that fits how it follows an animation (its
 * first new target) and the ones after it, in Zipline's QuickJS (MovingDrawingProfile.kt). `runs` is how often the block ran.
 */
private fun drawingRuns(
  bundle: File,
  manifest: ZiplineManifest,
  dispatcher: kotlinx.coroutines.CoroutineDispatcher,
  warmup: Int,
  iterations: Int,
  outFile: File,
) {
  val lines = ArrayList<String>()
  val zipline = Zipline.create(dispatcher)
  try {
    val quickJs = zipline.quickJs
    for ((id, module) in manifest.modules) {
      val ziplineFile = ZiplineFile.read(Buffer().write(File(bundle, module.url).readBytes()))
      zipline.loadJsModule(ziplineFile.quickjsBytecode.toByteArray(), id)
    }
    if (quickJs.evaluate("typeof globalThis.guestProfile") != "function") {
      quickJs.evaluate("require('${manifest.mainModuleId}').${manifest.mainFunction}()", "QuickJsProfile.kt")
    }
    fun cmd(c: String): String = quickJs.evaluate("globalThis.guestProfile('drawing:$c')", "QuickJsProfile.kt") as String
    for (case in cmd("names").split(',')) {
      val steps = listOf("still", "first", "next").map { step ->
        val times = ArrayList<Double>()
        val longest = ArrayList<Double>()
        val each = ArrayList<ArrayList<Double>>()
        var frames = 0
        var runs = 0
        var said = ""
        repeat(warmup + iterations) { n ->
          if (step == "first") cmd("$case,fresh")
          var most = 0.0
          var all = 0.0
          frames = 0
          runs = 0
          do {
            val t = System.nanoTime()
            said = cmd(if (frames == 0) "$case,$step" else "$case,frame")
            val took = (System.nanoTime() - t) / 1e6
            all += took
            most = maxOf(most, took)
            if (n >= warmup) {
              if (frames == each.size) each += ArrayList<Double>()
              each[frames] += took
            }
            frames++
            runs += Regex("\"runs\":(\\d+)").find(said)!!.groupValues[1].toInt()
          } while ("\"later\":true" in said)
          if (n >= warmup) {
            times += all
            longest += most
          }
        }
        """"$step":{"medianMs":${median(times)},"longestFrameMs":${median(longest)},"eachFrameMs":[${each.joinToString(",") { "%.2f".format(java.util.Locale.ROOT, median(it)) }}],"frames":$frames,"runs":$runs,"last":$said}"""
      }
      val line = """{"drawing":"$case",${steps.joinToString(",")}}"""
      println("DRAWING $line")
      lines += line
    }
    outFile.writeText(lines.joinToString("\n", postfix = "\n"))
  } finally {
    zipline.close()
  }
}

/**
 * The first opening of a screen in a launch (TiltCards.kt): per iteration a NEW engine, the time until the first batch is sent,
 * then each later frame until the guest asks for none. On the JVM's clock, one `evaluate` call each.
 */
private fun tiltCardsRuns(
  bundle: File,
  manifest: ZiplineManifest,
  dispatcher: kotlinx.coroutines.CoroutineDispatcher,
  kinds: List<String>,
  iterations: Int,
  outFile: File,
) {
  val modules = manifest.modules.map { (id, module) ->
    id to ZiplineFile.read(Buffer().write(File(bundle, module.url).readBytes())).quickjsBytecode.toByteArray()
  }
  val firsts = kinds.associateWith { ArrayList<Double>() }
  val frames = kinds.associateWith { ArrayList<List<Double>>() }
  // One run of each kind per round, so that a slow moment of this machine falls on all of them.
  repeat(iterations) {
    for (kind in kinds) {
      val zipline = Zipline.create(dispatcher)
      try {
        for ((id, bytecode) in modules) zipline.loadJsModule(bytecode, id)
        val quickJs = zipline.quickJs
        if (quickJs.evaluate("typeof globalThis.guestProfile") != "function") {
          quickJs.evaluate("require('${manifest.mainModuleId}').${manifest.mainFunction}()", "QuickJsProfile.kt")
        }
        fun timed(c: String): Pair<Double, Int> {
          val t = System.nanoTime()
          val bytes = quickJs.evaluate("globalThis.guestProfile('$c')", "QuickJsProfile.kt") as String
          return (System.nanoTime() - t) / 1e6 to bytes.toInt()
        }
        firsts.getValue(kind) += timed("cards:$kind").first
        val later = ArrayList<Double>()
        while (later.size < 100) {
          val (ms, bytes) = timed("cardsFrame")
          if (bytes < 0) break
          later += ms
        }
        check(later.size < 100) { "$kind: the guest still asks for frames" }
        frames.getValue(kind) += later
      } finally {
        zipline.close()
      }
    }
  }
  val lines = kinds.map { kind ->
    val f = firsts.getValue(kind)
    val later = frames.getValue(kind)
    val perFrame = List(later.maxOf { it.size }) { i -> median(later.mapNotNull { it.getOrNull(i) }) }
    """{"cards":"$kind","iterations":$iterations,"firstFrameMedianMs":${median(f)},"firstFrameMinMs":${f.min()},"firstFrameMaxMs":${f.max()},""" +
      """"laterFramesMedianMs":[${perFrame.joinToString { "%.1f".format(it) }}]}"""
  }
  lines.forEach { println("CARDS $it") }
  outFile.writeText(lines.joinToString("\n", postfix = "\n"))
}

private fun readLogRuns(
  bundle: File,
  dispatcher: kotlinx.coroutines.CoroutineDispatcher,
  rows: Int,
  warmup: Int,
  iterations: Int,
  outFile: File,
  rounds: Int = 5,
  bundleB: File? = null,
  // plain, bypass, animated; `callonly` (the call, its value unread) and `state` (a plain Compose state per row) attribute the rest.
  variants: List<String> = listOf("plain", "bypass", "animated"),
) {
  val lines = ArrayList<String>()
  // MS4-20d: every round runs each bundle ("A" is the first argument, "B" the `bundleB=` one: before and after a
  // change) and each variant in turn, so load from other processes on the machine hits them alike. The bypass
  // variant is the animated rows with the read log switched off (ReadLogRows.kt).
  val bundles = listOfNotNull<Pair<String, File>>("A" to bundle, bundleB?.let { "B" to it })
  val manifests = bundles.associate { (tag, dir) -> tag to ZiplineManifest.decodeJson(File(dir, "manifest.zipline.json").readText()) }
  val warmByRun = LinkedHashMap<String, MutableList<Double>>()
  val flipByRun = LinkedHashMap<String, MutableList<Double>>()
  val firstByRun = LinkedHashMap<String, MutableList<Double>>()
  for (round in 1..rounds) for ((tag, dir) in bundles) for (variant in variants) {
    val manifest = manifests.getValue(tag)
    val zipline = Zipline.create(dispatcher)
    try {
      val quickJs = zipline.quickJs
      for ((id, module) in manifest.modules) {
        val ziplineFile = ZiplineFile.read(Buffer().write(File(dir, module.url).readBytes()))
        zipline.loadJsModule(ziplineFile.quickjsBytecode.toByteArray(), id)
      }
      if (quickJs.evaluate("typeof globalThis.guestProfile") != "function") {
        quickJs.evaluate("require('${manifest.mainModuleId}').${manifest.mainFunction}()", "QuickJsProfile.kt")
      }
      fun cmd(c: String): String = quickJs.evaluate("globalThis.guestProfile('$c')", "QuickJsProfile.kt") as String
      cmd("init:mode=kotlinx,items=20")
      val t0 = System.nanoTime()
      val first = cmd("rowsFirst:$rows,$variant")
      val firstWall = (System.nanoTime() - t0) / 1e6
      // The first composition again, warm: a new guest run each time (the first sample above pays the animation
      // code's first use, which only the animated rows reach); the median of [iterations] after [warmup].
      val warmFirst = ArrayList<Double>()
      repeat(warmup + iterations) { i ->
        cmd("close")
        cmd("init:mode=kotlinx,items=20")
        val r = cmd("rowsFirst:$rows,$variant")
        if (i >= warmup) warmFirst += guestMs(r)
      }
      cmd("close")
      cmd("init:mode=kotlinx,items=20")
      cmd("rowsFirst:$rows,$variant")
      val flipGuest = ArrayList<Double>()
      val flipWall = ArrayList<Double>()
      repeat(warmup + iterations) { i ->
        val t = System.nanoTime()
        val r = cmd("rowsFlip")
        val wall = (System.nanoTime() - t) / 1e6
        if (i >= warmup) {
          flipGuest += guestMs(r)
          flipWall += wall
        }
      }
      val key = "$tag/$variant"
      warmByRun.getOrPut(key) { ArrayList() } += median(warmFirst)
      flipByRun.getOrPut(key) { ArrayList() } += median(flipGuest)
      firstByRun.getOrPut(key) { ArrayList() } += guestMs(first)
      val line = """{"bundle":"$tag","round":$round,"variant":"$variant","rows":$rows,"firstColdGuestMs":${guestMs(first)},"firstColdWallMs":$firstWall,"firstWarmMedianGuestMs":${median(warmFirst)},""" +
        """"flipGuestMedianMs":${median(flipGuest)},"flipWallMedianMs":${median(flipWall)},"iterations":$iterations}"""
      println("READLOG $line")
      lines += line
      cmd("close")
    } finally {
      zipline.close()
    }
  }
  // Per bundle and variant, across the rounds: the median of the rounds' medians, and the spread (min..max).
  fun spread(xs: List<Double>) = "${median(xs).r()} (${xs.min().r()}..${xs.max().r()})"
  for (key in warmByRun.keys) {
    val summary = "READLOG-SUMMARY $key rows=$rows rounds=$rounds warmFirstGuestMs=${spread(warmByRun.getValue(key))} " +
      "flipGuestMs=${spread(flipByRun.getValue(key))} coldFirstGuestMs=${spread(firstByRun.getValue(key))}"
    println(summary)
    lines += summary
  }
  outFile.writeText(lines.joinToString("\n", postfix = "\n"))
}

private fun batchOf(stepJson: String): String {
  fun field(name: String) = Regex("\"$name\":\"?(-?[0-9a-z]+)").find(stepJson)!!.groupValues[1]
  return "${field("kind")}:${field("hash")}:${field("bytes")}"
}

private fun runOne(
  bundle: File,
  manifest: ZiplineManifest,
  dispatcher: kotlinx.coroutines.CoroutineDispatcher,
  mode: String,
  gc: String,
  warmup: Int,
  iterations: Int,
  items: Int,
): Pair<String, List<String>> {
  val zipline = Zipline.create(dispatcher)
  val batches = ArrayList<String>()
  try {
    val quickJs = zipline.quickJs
    val defaultThreshold = quickJs.gcThreshold
    if (gc != "default") quickJs.gcThreshold = gc.toLong() * 1024 * 1024

    val loadStart = System.nanoTime()
    for ((id, module) in manifest.modules) {
      // A .zipline file wraps the QuickJS bytecode (with the QuickJS version it was compiled for).
      val ziplineFile = ZiplineFile.read(Buffer().write(File(bundle, module.url).readBytes()))
      zipline.loadJsModule(ziplineFile.quickjsBytecode.toByteArray(), id)
    }
    if (quickJs.evaluate("typeof globalThis.guestProfile") != "function") {
      val main = manifest.mainFunction
      check(main != null) { "the bundle did not install guestProfile and names no main function" }
      quickJs.evaluate("require('${manifest.mainModuleId}').$main()", "QuickJsProfile.kt")
    }
    val loadMs = (System.nanoTime() - loadStart) / 1e6
    val afterLoad = quickJs.memoryUsage

    fun cmd(c: String): String = quickJs.evaluate("globalThis.guestProfile('$c')", "QuickJsProfile.kt") as String

    cmd("init:mode=$mode,items=$items,retain=${if (retain) 1 else 0}$nf3Args")
    val firstStart = System.nanoTime()
    val first = cmd("first")
    val firstMs = (System.nanoTime() - firstStart) / 1e6
    batches += batchOf(first)

    // NF3: the host's viewport report (a separate step, after the frame it follows), and the press.
    val pressMs = ArrayList<Double>()
    val pressGuest = ArrayList<Double>()
    val viewportGuest = ArrayList<Double>()
    var lastPress = ""
    var lastViewport = ""
    fun viewport(measured: Boolean) {
      val v = cmd("viewport")
      if (v == "{}") return
      batches += batchOf(v)
      lastViewport = v
      if (measured) viewportGuest += guestMs(v)
    }
    viewport(measured = false)

    val open = ArrayList<Double>()
    val back = ArrayList<Double>()
    val openGuest = ArrayList<Double>()
    val backGuest = ArrayList<Double>()
    var lastOpen = ""
    var lastBack = ""
    var lastReload = ""
    val reload = ArrayList<Double>()
    var memBeforeBack = 0L
    var memAfterBack = 0L
    var objsBeforeBack = 0L
    var objsAfterBack = 0L
    repeat(warmup + iterations) { i ->
      var t: Long
      if (press) {
        t = System.nanoTime()
        lastPress = cmd("press:${i % 5}")
        val p = (System.nanoTime() - t) / 1e6
        batches += batchOf(lastPress)
        if (i >= warmup) {
          pressMs += p
          pressGuest += guestMs(lastPress)
        }
      }
      t = System.nanoTime()
      lastOpen = cmd("open:${i % 5}")
      val o = (System.nanoTime() - t) / 1e6
      val m0 = quickJs.memoryUsage
      t = System.nanoTime()
      lastBack = cmd("back")
      val b = (System.nanoTime() - t) / 1e6
      val m1 = quickJs.memoryUsage
      batches += batchOf(lastOpen)
      batches += batchOf(lastBack)
      viewport(measured = i >= warmup)
      if (withReload) {
        t = System.nanoTime()
        lastReload = cmd("reload")
        val r = (System.nanoTime() - t) / 1e6
        batches += batchOf(lastReload)
        if (i >= warmup) reload += r
      }
      if (i >= warmup) {
        open += o
        back += b
        openGuest += guestMs(lastOpen)
        backGuest += guestMs(lastBack)
        memBeforeBack = m0.memoryUsedSize
        memAfterBack = m1.memoryUsedSize
        objsBeforeBack = m0.objectsCount
        objsAfterBack = m1.objectsCount
      }
    }
    // NF3: presses that are cancelled (the finger moved): what a wasted preparation costs, and its drop.
    val cancelledPressGuest = ArrayList<Double>()
    val cancelGuest = ArrayList<Double>()
    if (press) {
      repeat(10) { i ->
        val p = cmd("press:${i % 5}")
        val c = cmd("cancel:${i % 5}")
        batches += batchOf(p)
        batches += batchOf(c)
        cancelledPressGuest += guestMs(p)
        cancelGuest += guestMs(c)
      }
    }
    cmd("close")
    // One explicit full GC on this heap, timed: what one cycle collection costs here.
    val gcStart = System.nanoTime()
    quickJs.gc()
    val gcMs = (System.nanoTime() - gcStart) / 1e6
    val afterGc = quickJs.memoryUsage

    println(
      "QJS mode=$mode gc=$gc open=${median(open).r()} back=${median(back).r()} backMin=${back.min().r()} reload=${if (reload.isEmpty()) "-" else median(reload).r()} " +
        "first=${firstMs.r()} load=${loadMs.r()} heapBack=${memBeforeBack / 1024}K->${memAfterBack / 1024}K " +
        "threshold=${quickJs.gcThreshold / 1024}K explicitGc=${gcMs.r()} hash=${Regex("\"hash\":(-?[0-9]+)").find(lastBack)!!.groupValues[1]}",
    )
    if (nf3Args.isNotEmpty()) {
      println(
        "QJS NF3$nf3Args openGuest=${median(openGuest).r()} backGuest=${median(backGuest).r()} " +
          "press=${if (pressMs.isEmpty()) "-" else median(pressMs).r()} pressGuest=${if (pressGuest.isEmpty()) "-" else median(pressGuest).r()} " +
          "viewportGuest=${if (viewportGuest.isEmpty()) "-" else median(viewportGuest).r()} " +
          "cancelledPressGuest=${if (cancelledPressGuest.isEmpty()) "-" else median(cancelledPressGuest).r()} " +
          "cancelGuest=${if (cancelGuest.isEmpty()) "-" else median(cancelGuest).r()} " +
          "creates(open/back)=${createsOf(lastOpen)}/${createsOf(lastBack)}",
      )
    }
    return buildString {
      append("""{"steps":${batches.size},""")
      append(""""mode":"$mode","retain":$retain,"gc":"$gc","defaultThreshold":$defaultThreshold,"threshold":${quickJs.gcThreshold},""")
      append(""""loadMs":${loadMs.r()},"firstMs":${firstMs.r()},""")
      append(""""openMedianMs":${median(open).r()},"openMinMs":${open.min().r()},"openGuestMedianMs":${median(openGuest).r()},""")
      append(""""backMedianMs":${median(back).r()},"backMinMs":${back.min().r()},"backGuestMedianMs":${median(backGuest).r()},""")
      append(""""heapAfterLoad":${afterLoad.memoryUsedSize},"objectsAfterLoad":${afterLoad.objectsCount},""")
      append(""""heapBeforeBack":$memBeforeBack,"heapAfterBack":$memAfterBack,"objectsBeforeBack":$objsBeforeBack,"objectsAfterBack":$objsAfterBack,""")
      append(""""explicitGcMs":${gcMs.r()},"heapAfterGc":${afterGc.memoryUsedSize},"objectsAfterGc":${afterGc.objectsCount},""")
      if (reload.isNotEmpty()) append(""""reloadMedianMs":${median(reload).r()},"lastReload":$lastReload,""")
      if (nf3Args.isNotEmpty()) append(""""nf3":"${nf3Args.removePrefix(",")}",""")
      if (pressGuest.isNotEmpty()) {
        append(""""pressMedianMs":${median(pressMs).r()},"pressGuestMedianMs":${median(pressGuest).r()},"lastPress":$lastPress,""")
        append(""""cancelledPressGuestMedianMs":${median(cancelledPressGuest).r()},"cancelGuestMedianMs":${median(cancelGuest).r()},""")
      }
      if (viewportGuest.isNotEmpty()) append(""""viewportGuestMedianMs":${median(viewportGuest).r()},"lastViewport":$lastViewport,""")
      append(""""first":$first,"lastOpen":$lastOpen,"lastBack":$lastBack}""")
    } to batches
  } finally {
    zipline.close()
  }
}

/** Every numeric field of QuickJS's `JS_ComputeMemoryUsage` (Zipline's MemoryUsage), by name. */
private fun usage(m: app.cash.zipline.MemoryUsage): Map<String, Long> =
  m.javaClass.declaredFields
    .filter { it.type == java.lang.Long.TYPE || it.type == Integer.TYPE }
    .associate { f -> f.isAccessible = true; f.name to (f.get(m) as Number).toLong() }

private fun Map<String, Long>.json(): String =
  entries.joinToString(",", "{", "}") { (k, v) -> "\"$k\":$v" }

/**
 * `cycles=N` (with `gcEvery=K`, `retain=1`): memory growth per navigation. Loads the bundle, shows
 * the list, then runs N open/back cycles. After each open and each back it records QuickJS's whole
 * memory usage and the guest's own counters (`counts`); every K cycles (K > 0) it forces a full
 * collection (`JS_RunGC` through `quickJs.gc()`) and records again, so a reclaimed growth shows as
 * a drop at the GC. One JSON line per reading, in `<label>-<mode>.jsonl`.
 */
private fun memoryCycles(
  bundle: File,
  manifest: ZiplineManifest,
  mode: String,
  items: Int,
  cycles: Int,
  gcEvery: Int,
  probeEvals: Int,
  file: File,
  dispatcher: kotlinx.coroutines.CoroutineDispatcher,
) {
  val zipline = Zipline.create(dispatcher)
  try {
    val quickJs = zipline.quickJs
    for ((id, module) in manifest.modules) {
      val ziplineFile = ZiplineFile.read(Buffer().write(File(bundle, module.url).readBytes()))
      zipline.loadJsModule(ziplineFile.quickjsBytecode.toByteArray(), id)
    }
    if (quickJs.evaluate("typeof globalThis.guestProfile") != "function") {
      quickJs.evaluate("require('${manifest.mainModuleId}').${manifest.mainFunction}()", "QuickJsProfile.kt")
    }
    fun cmd(c: String): String = quickJs.evaluate("globalThis.guestProfile('$c')", "QuickJsProfile.kt") as String
    val lines = ArrayList<String>()
    fun read(cycle: Int, at: String) {
      val u = usage(quickJs.memoryUsage)
      lines += """{"mode":"$mode","retain":$retain,"cycle":$cycle,"at":"$at","threshold":${quickJs.gcThreshold},"qjs":${u.json()},"guest":${cmd("counts")}}"""
      println("QJS_MEM $mode retain=$retain cycle=$cycle at=$at used=${u["memoryUsedSize"]} objects=${u["objectsCount"]} " +
        "binary=${u["binaryObjectsCount"]}/${u["binaryObjectsSize"]} arrayElements=${u["fastArraysElementsCount"]}")
    }
    cmd("init:mode=$mode,items=$items,retain=${if (retain) 1 else 0}")
    cmd("first")
    read(0, "first")
    quickJs.gc()
    read(0, "gc")
    for (c in 1..cycles) {
      cmd("open:${(c - 1) % 5}")
      read(c, "open")
      cmd("back")
      // `probeEvals=K`: K extra empty evaluations per cycle, a control for what the harness's own
      // `evaluate` calls leave behind (docs/GUEST_PROFILE.md, "Memory growth per navigation").
      repeat(probeEvals) { quickJs.evaluate("0", "QuickJsProfile.kt") }
      read(c, "back")
      if (gcEvery > 0 && c % gcEvery == 0) {
        quickJs.gc()
        read(c, "gc")
      }
    }
    cmd("close")
    quickJs.gc()
    read(cycles, "closed+gc")
    file.writeText(lines.joinToString("\n", postfix = "\n"))
  } finally {
    zipline.close()
  }
}

/**
 * NF5's go/no-go (docs/SHOW_BEFORE_COMPUTE.md, appendix): for each variant (Nf5Stack.kt) and detail
 * weight, a fresh guest shows the list, then [warmup] + [iterations] open/back pairs on rows 0–4
 * (`shown` adds the timed `nf5prepare` step before each open). Wall time per step on the JVM's
 * clock (the harness's `evaluate` included) and the guest's own time (`ms`, without the batch's
 * JSON.stringify), median and p90; the last open's batch (creates, properties, modifiers,
 * structural changes, bytes). After the first variant's `first`, the list screen's first batch is
 * written as `<label>-list-wire.json` (the cached-frame replay's input).
 */
private fun nf5Runs(
  bundle: File,
  manifest: ZiplineManifest,
  dispatcher: kotlinx.coroutines.CoroutineDispatcher,
  variants: List<String>,
  heavies: List<String>,
  warmup: Int,
  iterations: Int,
  items: Int,
  file: File,
  animOpens: List<String> = listOf("-1"),
  animKinds: List<String> = listOf("animated"),
  rounds: Int = 1,
) {
  val lines = ArrayList<String>()
  var wireWritten = false
  // MS4-20d: `animopen=0+2+4+8` (with `animkind=animated|bypass|plain`) adds a run per N animated values on the
  // opening screen to each heavy x variant; absent, one run with none (the guest's -1).
  // `animkind=plain+animated` and `rounds=5` interleave the kinds, round by round (the machine's load hits them alike).
  val cases = (1..rounds).flatMap { r -> heavies.flatMap { h -> animOpens.flatMap { n -> animKinds.map { k -> Triple(h, n, k) to r } } } }
  for ((case, round) in cases) {
    val (heavy, animOpen, animKind) = case
    for (variant in variants) {
      val zipline = Zipline.create(dispatcher)
      try {
        val quickJs = zipline.quickJs
        for ((id, module) in manifest.modules) {
          val ziplineFile = ZiplineFile.read(Buffer().write(File(bundle, module.url).readBytes()))
          zipline.loadJsModule(ziplineFile.quickjsBytecode.toByteArray(), id)
        }
        if (quickJs.evaluate("typeof globalThis.guestProfile") != "function") {
          quickJs.evaluate("require('${manifest.mainModuleId}').${manifest.mainFunction}()", "QuickJsProfile.kt")
        }
        fun cmd(c: String): String = quickJs.evaluate("globalThis.guestProfile('$c')", "QuickJsProfile.kt") as String
        cmd("init:mode=kotlinx,items=$items,nf5=$variant,heavy=$heavy,animopen=$animOpen,animkind=$animKind")
        var t = System.nanoTime()
        val first = cmd("first")
        val firstMs = (System.nanoTime() - t) / 1e6
        if (!wireWritten) {
          File(file.parentFile, file.nameWithoutExtension + "-list-wire.json").writeText(cmd("wire"))
          wireWritten = true
        }
        val wall = mutableMapOf<String, MutableList<Double>>()
        val guest = mutableMapOf<String, MutableList<Double>>()
        val last = mutableMapOf<String, String>()
        fun step(kind: String, c: String, measured: Boolean) {
          t = System.nanoTime()
          val r = cmd(c)
          val ms = (System.nanoTime() - t) / 1e6
          last[kind] = r
          if (measured) {
            wall.getOrPut(kind) { ArrayList() } += ms
            guest.getOrPut(kind) { ArrayList() } += guestMs(r)
          }
        }
        // The step that gives the detail its item must send that item's title: a wrong click (the
        // driver's clickables out of order) would otherwise time a step that opens nothing.
        fun checkTitle(i: Int) {
          val title = "Order #${1000 + i % 5}"
          check(title in cmd("wire")) { "nf5=$variant heavy=$heavy step $i: the batch does not show $title" }
        }
        repeat(warmup + iterations) { i ->
          val measured = i >= warmup
          if (variant == "shown") {
            step("prepare", "nf5prepare:${i % 5}", measured)
            checkTitle(i)
          }
          step("open", "open:${i % 5}", measured)
          if (variant != "shown") checkTitle(i)
          step("back", "back", measured)
          for (k in listOf("open", "back")) {
            check(Regex("\"bytes\":([0-9]+)").find(last[k]!!)!!.groupValues[1].toInt() > 0) { "nf5=$variant heavy=$heavy step $i: $k sent nothing" }
          }
        }
        cmd("close")
        val summary = wall.keys.sorted().joinToString(",") { k ->
          """"$k":{"n":${wall[k]!!.size},"wallMedianMs":${median(wall[k]!!).r()},"wallP90Ms":${p90(wall[k]!!).r()},""" +
            """"guestMedianMs":${median(guest[k]!!).r()},"guestP90Ms":${p90(guest[k]!!).r()},"last":${last[k]}}"""
        }
        val line = """{"nf5":"$variant","heavy":$heavy,"round":$round,"animopen":$animOpen,"animkind":"$animKind","engine":"${QuickJs.version}","warmup":$warmup,"iterations":$iterations,""" +
          """"firstWallMs":${firstMs.r()},"first":$first,$summary}"""
        lines += line
        println("QUICKJS_NF5 $line")
        println(
          "QJS NF5 variant=$variant heavy=$heavy animopen=$animOpen/$animKind " + wall.keys.sorted().joinToString(" ") { k ->
            "$k=${median(wall[k]!!).r()}/p90 ${p90(wall[k]!!).r()} (guest ${median(guest[k]!!).r()}/p90 ${p90(guest[k]!!).r()}; " +
              "creates ${createsOf(last[k]!!)} bytes ${Regex("\"bytes\":([0-9]+)").find(last[k]!!)?.groupValues?.get(1)})"
          } + " first=${firstMs.r()}",
        )
      } finally {
        zipline.close()
      }
    }
  }
  file.writeText(lines.joinToString("\n", postfix = "\n"))
}

/**
 * NF5 B1's slice measurement (docs/nf5-b1/README.md): the three-way detail (simple, heavy) composed
 * hidden in its own sub-composition (B1Slices.kt), timed on this clock per step:
 *  - `full`: unpaused, in one step (composition, apply and batch);
 *  - per budget (pause checks per slice): `start` (the main composition adds the entry), each slice
 *    (the last applies), `emit` (the batch); and a cancel after the first slice.
 * `nop` is the harness's own cost per step (an evaluate that does nothing), subtracted from nothing:
 * reported so a reader can.
 */
private fun b1Runs(
  bundle: File,
  manifest: ZiplineManifest,
  dispatcher: kotlinx.coroutines.CoroutineDispatcher,
  heavies: List<String>,
  shells: List<String>,
  budgets: List<Int>,
  warmup: Int,
  iterations: Int,
  items: Int,
  file: File,
  mode: String = "kotlinx",
) {
  val lines = ArrayList<String>()
  // The cases: the full detail per `heavy`, and each loading shell (B1Shells.kt; `heavy` irrelevant).
  // A shell may be `<shell>@v-<trim>…` (the speed spike's variants, B1Variants.kt); `mode` is the
  // recording encoding (`kotlinx` as shipped; `direct`, `modcache`, `none` are the library-side bounds).
  val cases = shells.flatMap { shell -> if (shell == "full") heavies.map { it to shell } else listOf("0" to shell) }
  for ((heavy, shell) in cases) {
    val zipline = Zipline.create(dispatcher)
    try {
      val quickJs = zipline.quickJs
      for ((id, module) in manifest.modules) {
        val ziplineFile = ZiplineFile.read(Buffer().write(File(bundle, module.url).readBytes()))
        zipline.loadJsModule(ziplineFile.quickjsBytecode.toByteArray(), id)
      }
      if (quickJs.evaluate("typeof globalThis.guestProfile") != "function") {
        quickJs.evaluate("require('${manifest.mainModuleId}').${manifest.mainFunction}()", "QuickJsProfile.kt")
      }
      fun cmd(c: String): String = quickJs.evaluate("globalThis.guestProfile('$c')", "QuickJsProfile.kt") as String
      fun timed(c: String): Pair<Double, String> {
        val t = System.nanoTime()
        val r = cmd(c)
        return (System.nanoTime() - t) / 1e6 to r
      }
      fun checkTitle(i: Int) {
        if (mode == "none") return // nothing is encoded: the wire holds no text
        if ("-part" in shell && !shell.endsWith("part0")) return // a section without the header's title
        // The hidden batch: the item's title for the detail, a text only that shell has for a shell.
        val title = when (shell.substringBefore('@')) {
          "full" -> "Order #${1000 + i % 5}"
          "list" -> "Load 1,000"
          else -> "Loading"
        }
        check(title in cmd("wire")) { "b1 heavy=$heavy shell=$shell step $i: the batch does not show $title" }
      }
      cmd("init:mode=$mode,items=$items,b1=1,heavy=$heavy")
      cmd("first")
      val nop = ArrayList<Double>()
      repeat(200) { nop += timed("nop").first }

      val full = ArrayList<Double>()
      repeat(warmup + iterations) { i ->
        val (ms, stepJson) = timed("b1prep:${i % 5}:0:$shell")
        // What was composed, for comparing variants: the first step's counts and batch hash.
        if (i == 0) println("QJS B1 shape heavy=$heavy shell=$shell mode=$mode: $stepJson")
        checkTitle(i)
        cmd("b1reset")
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
          val (startMs, _) = timed("b1prep:${i % 5}:1:$shell")
          val slices = ArrayList<Double>()
          while (true) {
            check(slices.size < 10_000) { "b1 heavy=$heavy budget=$budget: no end to the slices" }
            val (ms, r) = timed("b1slice:$budget")
            slices += ms
            if ("\"done\":true" in r) break
          }
          val (emitMs, _) = timed("b1emit")
          checkTitle(i)
          cmd("b1reset")
          if (i == warmup + 1) println("QJS B1 slices shell=$shell budget=$budget: " + slices.joinToString(" ") { "%.1f".format(it) })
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
        println(
          "QJS B1 heavy=$heavy shell=$shell budget=$budget: start ${med(start)} ms; ${med(counts)} slices, median slice ${med(all)} ms, " +
            "max slice ${med(maxes)}/p90 ${p90(maxes).r()}/max ${maxes.max().r()} ms; sum ${med(sums)} + emit ${med(emit)} ms (full ${med(full)})",
        )
      }
      // A tap during the slices: one slice, then the cancel.
      val cancel = ArrayList<Double>()
      repeat(warmup + iterations) { i ->
        cmd("b1prep:${i % 5}:1:$shell")
        cmd("b1slice:${budgets.first()}")
        val (ms, _) = timed("b1cancel")
        cmd("b1reset")
        if (i >= warmup) cancel += ms
      }
      cmd("close")
      val line = """{"b1":1,"heavy":$heavy,"shell":"$shell","engine":"${QuickJs.version}","warmup":$warmup,"iterations":$iterations,""" +
        """"nopMs":${med(nop)},"fullMs":${med(full)},"fullP90Ms":${p90(full).r()},"cancelMs":${med(cancel)},"budgets":[${parts.joinToString(",")}]}"""
      lines += line
      println("QUICKJS_B1 $line")
      println("QJS B1 heavy=$heavy shell=$shell: full ${med(full)}/p90 ${p90(full).r()} ms, cancel after one slice ${med(cancel)} ms, nop ${med(nop)} ms")
    } finally {
      zipline.close()
    }
  }
  file.writeText(lines.joinToString("\n", postfix = "\n"))
}

/**
 * NF5 B1 sections' cost (docs/nf5-b1/SECTIONS.md): the heavy shell as ONE go (`heavy`, the baseline) and as
 * a chrome plus N sections (`heavy-s2`, `heavy-s4`), each in a CALL of its own. Per iteration, timed on
 * this clock: `start` (the main composition adds the entry), then per call the slice (compose + apply:
 * call 0 is the chrome, which also creates and registers the sections' compositions; calls 1..N each
 * one section) and the emit (that call's batch). One entry start serves the chrome and all sections.
 * Also the sectioned shell in one go (`heavy-sN` unpaused), to price the sections' own overhead.
 */
private fun b1SectionRuns(
  bundle: File,
  manifest: ZiplineManifest,
  dispatcher: kotlinx.coroutines.CoroutineDispatcher,
  shells: List<String>,
  warmup: Int,
  iterations: Int,
  items: Int,
  file: File,
) {
  val lines = ArrayList<String>()
  for (shell in shells) {
    val zipline = Zipline.create(dispatcher)
    try {
      val quickJs = zipline.quickJs
      for ((id, module) in manifest.modules) {
        val ziplineFile = ZiplineFile.read(Buffer().write(File(bundle, module.url).readBytes()))
        zipline.loadJsModule(ziplineFile.quickjsBytecode.toByteArray(), id)
      }
      if (quickJs.evaluate("typeof globalThis.guestProfile") != "function") {
        quickJs.evaluate("require('${manifest.mainModuleId}').${manifest.mainFunction}()", "QuickJsProfile.kt")
      }
      fun cmd(c: String): String = quickJs.evaluate("globalThis.guestProfile('$c')", "QuickJsProfile.kt") as String
      fun timed(c: String): Pair<Double, String> {
        val t = System.nanoTime()
        val r = cmd(c)
        return (System.nanoTime() - t) / 1e6 to r
      }
      cmd("init:mode=kotlinx,items=$items,b1=1,heavy=0")
      cmd("first")

      val oneGo = ArrayList<Double>()
      repeat(warmup + iterations) { i ->
        val (ms, _) = timed("b1prep:${i % 5}:0:$shell")
        val header = if (shell.startsWith("list")) "Orders" else "Loading"
        check(header in cmd("wire")) { "b1 sections shell=$shell one go: the batch does not show the header" }
        cmd("b1reset")
        if (i >= warmup) oneGo += ms
      }
      val starts = ArrayList<Double>()
      val slices = ArrayList<ArrayList<Double>>()
      val emits = ArrayList<ArrayList<Double>>()
      val calls = ArrayList<ArrayList<Double>>()
      val totals = ArrayList<Double>()
      val maxCalls = ArrayList<Double>()
      val callsPerIteration = ArrayList<Double>()
      if (shell.contains("-s") || shell.contains("-r")) {
        repeat(warmup + iterations) { i ->
          val (startMs, _) = timed("b1prep:${i % 5}:1:$shell")
          val s = ArrayList<Double>()
          val e = ArrayList<Double>()
          while (true) {
            check(s.size < 100) { "b1 sections shell=$shell: no end to the calls" }
            val (sliceMs, r) = timed("b1call")
            val (emitMs, _) = timed("b1emit")
            s += sliceMs
            e += emitMs
            if ("\"done\":true" in r) break
          }
          if (shell.startsWith("heavy")) {
            // The last call's batch: the last detail block ("Invoice"), or for the skeleton the actions ("Email").
            val lastText = if (shell.contains("-s6")) "Email" else "Invoice"
            check(lastText in cmd("wire")) { "b1 sections shell=$shell: the last batch does not show $lastText" }
          }
          // The chrome's call plus one per section: the heavy shells' N sections, the list's frame and its row sections.
          val sectionCount = if (shell.startsWith("list-r")) {
            1 + (11 + shell.substringAfter("-r").take(1).toInt() - 1) / shell.substringAfter("-r").take(1).toInt()
          } else {
            shell.substringAfter("-s").take(1).toInt()
          }
          check(s.size == 1 + sectionCount) { "b1 sections shell=$shell: ${s.size} calls, expected ${1 + sectionCount}" }
          cmd("b1reset")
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
      cmd("close")
      val perCall = slices.indices.joinToString(",") { k ->
        """{"call":$k,"slice":${med(slices[k])},"emit":${med(emits[k])},"sliceEmit":${med(calls[k])}}"""
      }
      val line = """{"b1sections":1,"shell":"$shell","engine":"${QuickJs.version}","warmup":$warmup,"iterations":$iterations,""" +
        """"oneGoMs":${med(oneGo)},"startMs":${if (starts.isEmpty()) "null" else med(starts)},"calls":${if (callsPerIteration.isEmpty()) "null" else med(callsPerIteration)},""" +
        """"totalMs":${if (totals.isEmpty()) "null" else med(totals)},"maxCallMs":${if (maxCalls.isEmpty()) "null" else med(maxCalls)},"maxCallP90Ms":${if (maxCalls.isEmpty()) "null" else p90(maxCalls).r()},"perCall":[$perCall]}"""
      lines += line
      println("QUICKJS_B1_SECTIONS $line")
      println("QJS B1 sections shell=$shell: one go ${med(oneGo)} ms; " + if (starts.isEmpty()) "(no sections)" else "start ${med(starts)}, calls (slice+emit) " + slices.indices.joinToString(" ") { med(calls[it]) } + "; total ${med(totals)}; max call ${med(maxCalls)}/p90 ${p90(maxCalls).r()} ms")
    } finally {
      zipline.close()
    }
  }
  file.writeText(lines.joinToString("\n", postfix = "\n"))
}

/**
 * NF5 B1's bind cost (docs/nf5-b1/SECTIONS.md, "Bind cost"): the heavy shell prepared (one go: `bheavy`;
 * the chrome and N sections, each in a call: `bheavy-sN`), then the tap's bind, timed on this clock:
 * (all) every composition in ONE call (the snapshot write, then each recomposer's frame, one batch);
 * (split) one call per composition (step 0: the write and the main composition; 1: the chrome; 2..: the
 * sections), each with its own batch. The prepare is not timed (it is SECTIONS.md's first table).
 */
private fun b1BindRuns(
  bundle: File,
  manifest: ZiplineManifest,
  dispatcher: kotlinx.coroutines.CoroutineDispatcher,
  shells: List<String>,
  warmup: Int,
  iterations: Int,
  items: Int,
  file: File,
) {
  val lines = ArrayList<String>()
  fun field(json: String, name: String): Double = json.substringAfter("\"$name\":").takeWhile { it == '-' || it == '.' || it.isDigit() }.toDouble()
  for (shell in shells) {
    val zipline = Zipline.create(dispatcher)
    try {
      val quickJs = zipline.quickJs
      for ((id, module) in manifest.modules) {
        val ziplineFile = ZiplineFile.read(Buffer().write(File(bundle, module.url).readBytes()))
        zipline.loadJsModule(ziplineFile.quickjsBytecode.toByteArray(), id)
      }
      if (quickJs.evaluate("typeof globalThis.guestProfile") != "function") {
        quickJs.evaluate("require('${manifest.mainModuleId}').${manifest.mainFunction}()", "QuickJsProfile.kt")
      }
      fun cmd(c: String): String = quickJs.evaluate("globalThis.guestProfile('$c')", "QuickJsProfile.kt") as String
      fun timed(c: String): Pair<Double, String> {
        val t = System.nanoTime()
        val r = cmd(c)
        return (System.nanoTime() - t) / 1e6 to r
      }
      cmd("init:mode=kotlinx,items=$items,b1=1,heavy=0")
      cmd("first")
      val sectioned = shell.contains("-s")

      fun prepare(i: Int) {
        if (!sectioned) {
          cmd("b1prep:${i % 5}:0:$shell")
          return
        }
        cmd("b1prep:${i % 5}:1:$shell")
        while (true) {
          val r = cmd("b1call")
          cmd("b1emit")
          if ("\"done\":true" in r) break
        }
      }

      val allMs = ArrayList<Double>()
      val allBytes = ArrayList<Double>()
      val allProps = ArrayList<Double>()
      repeat(warmup + iterations) { i ->
        prepare(i)
        val (ms, r) = timed("b1bind")
        val wire = cmd("wire")
        check("A1042" in wire) { "b1 bind shell=$shell all: the batch does not carry the data" }
        cmd("b1reset")
        if (i >= warmup) {
          allMs += ms
          allBytes += field(r, "bytes")
          allProps += field(r, "properties")
        }
      }
      val steps = ArrayList<ArrayList<Double>>()
      val stepBytes = ArrayList<ArrayList<Double>>()
      val splitTotals = ArrayList<Double>()
      val maxSteps = ArrayList<Double>()
      var n = 0
      repeat(warmup + iterations) { i ->
        prepare(i)
        n = cmd("b1clocks").toInt()
        val ms = ArrayList<Double>()
        val by = ArrayList<Double>()
        val seen = StringBuilder()
        for (k in 0 until n) {
          val (t, r) = timed("b1bindstep:$k")
          ms += t
          by += field(r, "bytes")
          seen.append(cmd("wire"))
        }
        // every section's data text is in the steps' batches (the header's, the last section's).
        check("Order A1042" in seen && "A1042 updated" in seen && "A1042 Method" in seen) { "b1 bind shell=$shell split: the batches miss the data" }
        cmd("b1reset")
        if (i >= warmup) {
          while (steps.size < n) {
            steps += ArrayList<Double>()
            stepBytes += ArrayList<Double>()
          }
          for (k in 0 until n) {
            steps[k] += ms[k]
            stepBytes[k] += by[k]
          }
          splitTotals += ms.sum()
          maxSteps += ms.max()
        }
      }
      cmd("close")
      val perStep = steps.indices.joinToString(",") { k ->
        """{"step":$k,"ms":${med(steps[k])},"bytes":${med(stepBytes[k])}}"""
      }
      val line = """{"b1bind":1,"shell":"$shell","engine":"${QuickJs.version}","warmup":$warmup,"iterations":$iterations,"compositions":$n,""" +
        """"allMs":${med(allMs)},"allP90Ms":${p90(allMs).r()},"allBytes":${med(allBytes)},"allProperties":${med(allProps)},""" +
        """"splitTotalMs":${med(splitTotals)},"maxStepMs":${med(maxSteps)},"maxStepP90Ms":${p90(maxSteps).r()},"perStep":[$perStep]}"""
      lines += line
      println("QUICKJS_B1_BIND $line")
      println("QJS B1 bind shell=$shell: compositions $n; all in one call ${med(allMs)} (p90 ${p90(allMs).r()}) ms, ${med(allBytes)} bytes; split total ${med(splitTotals)}, max step ${med(maxSteps)}: " + steps.indices.joinToString(" ") { med(steps[it]) })
    } finally {
      zipline.close()
    }
  }
  file.writeText(lines.joinToString("\n", postfix = "\n"))
}

/**
 * NF5 B1 list kind's REAL bind (docs/nf5-b1/SECTIONS.md, "The list kind's bind"). `blist-r3`: the 11-row skeleton
 * prepared in calls (a frame section and four row sections), the tap's bind (`b1bind`), then the data's arrival: the
 * row sections are removed and a LazyColumn of 11 data rows composed in the chrome, (one) in ONE call with every
 * recomposer, or (steps) 3 rows per call (3, 6, 9, 11), each call with its own batch. `blist-open`: the ordinary
 * open of the same screen, unprepared, in one go (the frame and the LazyColumn of 11 rows).
 */
private fun b1ListRuns(
  bundle: File,
  manifest: ZiplineManifest,
  dispatcher: kotlinx.coroutines.CoroutineDispatcher,
  shells: List<String>,
  warmup: Int,
  iterations: Int,
  items: Int,
  file: File,
) {
  val lines = ArrayList<String>()
  fun field(json: String, name: String): Double = json.substringAfter("\"$name\":").takeWhile { it == '-' || it == '.' || it.isDigit() }.toDouble()
  for (shell in shells) {
    val zipline = Zipline.create(dispatcher)
    try {
      val quickJs = zipline.quickJs
      for ((id, module) in manifest.modules) {
        val ziplineFile = ZiplineFile.read(Buffer().write(File(bundle, module.url).readBytes()))
        zipline.loadJsModule(ziplineFile.quickjsBytecode.toByteArray(), id)
      }
      if (quickJs.evaluate("typeof globalThis.guestProfile") != "function") {
        quickJs.evaluate("require('${manifest.mainModuleId}').${manifest.mainFunction}()", "QuickJsProfile.kt")
      }
      fun cmd(c: String): String = quickJs.evaluate("globalThis.guestProfile('$c')", "QuickJsProfile.kt") as String
      fun timed(c: String): Pair<Double, String> {
        val t = System.nanoTime()
        val r = cmd(c)
        return (System.nanoTime() - t) / 1e6 to r
      }
      cmd("init:mode=kotlinx,items=$items,b1=1,heavy=0")
      cmd("first")
      val line: String
      if (shell == "blist-open") {
        val ms = ArrayList<Double>()
        val bytes = ArrayList<Double>()
        repeat(warmup + iterations) { i ->
          val (t, r) = timed("b1prep:${i % 5}:0:$shell")
          val wire = cmd("wire")
          check("Order 1010" in wire && "Orders" in wire) { "b1 list shell=$shell: the batch lacks the rows" }
          cmd("b1reset")
          if (i >= warmup) {
            ms += t
            bytes += field(r, "bytes")
          }
        }
        line = """{"b1list":1,"shell":"$shell","engine":"${QuickJs.version}","warmup":$warmup,"iterations":$iterations,"openMs":${med(ms)},"openP90Ms":${p90(ms).r()},"bytes":${med(bytes)}}"""
        println("QJS B1 list shell=$shell: ordinary open ${med(ms)} ms (p90 ${p90(ms).r()}), ${med(bytes)} bytes")
      } else {
        fun prepare(i: Int) {
          cmd("b1prep:${i % 5}:1:$shell")
          while (true) {
            val r = cmd("b1call")
            cmd("b1emit")
            if ("\"done\":true" in r) break
          }
        }
        val tap = ArrayList<Double>()
        val one = ArrayList<Double>()
        val oneBytes = ArrayList<Double>()
        repeat(warmup + iterations) { i ->
          prepare(i)
          val (tapMs, _) = timed("b1bind")
          val (ms, r) = timed("b1rows:11")
          val wire = cmd("wire")
          check("Order 1010" in wire) { "b1 list shell=$shell one call: the batch lacks the last row" }
          cmd("b1reset")
          if (i >= warmup) {
            tap += tapMs
            one += ms
            oneBytes += field(r, "bytes")
          }
        }
        val steps = ArrayList<ArrayList<Double>>()
        val stepBytes = ArrayList<ArrayList<Double>>()
        val stepTotals = ArrayList<Double>()
        val counts = listOf(3, 6, 9, 11)
        repeat(warmup + iterations) { i ->
          prepare(i)
          cmd("b1bind")
          val ms = ArrayList<Double>()
          val by = ArrayList<Double>()
          val seen = StringBuilder()
          for (n in counts) {
            val (t, r) = timed("b1rowsstep:$n")
            ms += t
            by += field(r, "bytes")
            seen.append(cmd("wire"))
          }
          check("Order 1010" in seen) { "b1 list shell=$shell steps: the batches lack the last row" }
          cmd("b1reset")
          if (i >= warmup) {
            while (steps.size < counts.size) {
              steps += ArrayList<Double>()
              stepBytes += ArrayList<Double>()
            }
            counts.indices.forEach { k ->
              steps[k] += ms[k]
              stepBytes[k] += by[k]
            }
            stepTotals += ms.sum()
          }
        }
        val perStep = counts.indices.joinToString(",") { k -> """{"rows":${counts[k]},"ms":${med(steps[k])},"bytes":${med(stepBytes[k])}}""" }
        line = """{"b1list":1,"shell":"$shell","engine":"${QuickJs.version}","warmup":$warmup,"iterations":$iterations,"tapMs":${med(tap)},""" +
          """"oneMs":${med(one)},"oneP90Ms":${p90(one).r()},"oneBytes":${med(oneBytes)},"stepsTotalMs":${med(stepTotals)},"perStep":[$perStep]}"""
        println("QJS B1 list shell=$shell: tap ${med(tap)}; arrival in one call ${med(one)} (p90 ${p90(one).r()}) ms, ${med(oneBytes)} bytes; in steps of 3: " + counts.indices.joinToString(" ") { med(steps[it]) } + " total ${med(stepTotals)}")
      }
      lines += line
      println("QUICKJS_B1_LIST $line")
      cmd("close")
    } finally {
      zipline.close()
    }
  }
  file.writeText(lines.joinToString("\n", postfix = "\n"))
}

private fun med(xs: List<Double>): String = median(xs).r()

private fun p90(xs: List<Double>): Double {
  val s = xs.sorted()
  return s[minOf(s.size - 1, kotlin.math.ceil(0.9 * s.size).toInt() - 1)]
}

/** `reload=1`: also time the reload step (off by default; see GuestProfileMain.kt's `reload`). */
private var withReload = false

/** `retain=1`: NF1's retained stack, the list kept composed under the detail (the guest's `retain`). */
private var retain = false

/** NF3's options, passed on to the guest's `init` (",prepared=1,press=1,…"). */
private var nf3Args = ""

/** `press=1`: a `press` step before each `open`. */
private var press = false

private fun createsOf(json: String): String =
  Regex("\"creates\":([0-9]+)").find(json)?.groupValues?.get(1) ?: "-"

private fun guestMs(json: String): Double =
  Regex("\"ms\":([0-9.]+)").find(json)!!.groupValues[1].toDouble()

private fun median(xs: List<Double>): Double {
  val s = xs.sorted()
  return if (s.size % 2 == 1) s[s.size / 2] else (s[s.size / 2 - 1] + s[s.size / 2]) / 2
}

private fun Double.r(): String = "%.2f".format(this)
