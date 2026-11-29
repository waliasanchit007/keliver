/*
 * Copyright (C) 2026 Keliver contributors.
 * Licensed under the Apache License, Version 2.0.
 */
@file:OptIn(RedwoodCodegenApi::class)

package dev.keliver.compose.gatea.profile

import app.cash.zipline.Zipline
import app.cash.zipline.ZiplineManifest
import app.cash.zipline.loader.ZiplineFile
import dev.keliver.RedwoodCodegenApi
import dev.keliver.compose.gatea.protocol.host.KeliverComposeGateAHostProtocol
import dev.keliver.protocol.Change
import dev.keliver.protocol.host.HostProtocol
import dev.keliver.protocol.host.ProtocolMismatchHandler
import dev.keliver.protocol.host.UiChange
import dev.keliver.treehouse.ChangesSinkService
import java.io.File
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import okio.Buffer

/*
 * "Serialization share" (docs/GUEST_PROFILE.md): how much of an open and a back is the batch's trip
 * from the guest to the host's widgets, measured on the production path. The guest sends every batch
 * through Zipline's bridge to a host-bound ChangesSinkService, the call the production guest makes
 * (`asDynamicFunction`), so Zipline's encoding in QuickJS, the JNI crossing, Zipline's decoding with
 * kotlinx.serialization on the JVM and UiChange.fromProtocol all run for real.
 *
 * Per detail weight (heavy=0 simple, 1 heavy), three guests run the same open/back steps:
 *   floor   mode=none,    bridge=off   compose only (structure; no values; the batch is dropped)
 *   record  mode=kotlinx, bridge=off   compose + recording (values encoded; the batch is dropped)
 *   real    mode=kotlinx, bridge=real  compose + recording + the whole bridge
 * Each step is timed on the JVM's clock around the `evaluate` that runs it (QuickJS's own clock steps
 * in milliseconds), so compose = floor, recording = record − floor, bridge = real − record.
 * After the last open and the last back of `real`, the batch is replayed [replays] times through the
 * bridge with one timer around the loop (and the same with an empty batch: the call's fixed cost), the
 * host's sink times UiChange.fromProtocol itself, and the batch's JSON goes to <label>-<kind>.json.
 * Then, in this JVM, the host's decode and fromProtocol are timed again alone on that JSON.
 */
internal fun serialShare(
  bundle: File,
  manifest: ZiplineManifest,
  dispatcher: CoroutineDispatcher,
  heavies: List<String>,
  warmup: Int,
  iterations: Int,
  items: Int,
  replays: Int,
  file: File,
) {
  val lines = ArrayList<String>()
  val protocol = KeliverComposeGateAHostProtocol.create(Json.Default, ProtocolMismatchHandler.Throwing)
  for (heavy in heavies) {
    // wall times (ms) per step kind, per config
    val wall = HashMap<String, MutableList<Double>>()
    val wires = HashMap<String, String>()
    val replay = HashMap<String, String>()
    for ((config, modeAndBridge) in listOf(
      "floor" to ("none" to "off"),
      "record" to ("kotlinx" to "off"),
      "real" to ("kotlinx" to "real"),
    )) {
      val (mode, bridge) = modeAndBridge
      val zipline = Zipline.create(dispatcher)
      try {
        val quickJs = zipline.quickJs
        for ((id, module) in manifest.modules) {
          val ziplineFile = ZiplineFile.read(Buffer().write(File(bundle, module.url).readBytes()))
          zipline.loadJsModule(ziplineFile.quickjsBytecode.toByteArray(), id)
        }
        if (quickJs.evaluate("typeof globalThis.guestProfile") != "function") {
          quickJs.evaluate("require('${manifest.mainModuleId}').${manifest.mainFunction}()", "SerialShare.kt")
        }
        val sink = HostSink(protocol)
        zipline.bind<ChangesSinkService>("sink", sink)
        fun cmd(c: String): String = quickJs.evaluate("globalThis.guestProfile('$c')", "SerialShare.kt") as String
        // `plain`: the three-way app as shipped (no retained stack): its back recomposes the list.
        // 0 and 1: NF5's fresh variant (the retained stack: back is a hidden-list reveal), simple and heavy detail.
        val stack = if (heavy == "plain") "heavy=0" else "nf5=fresh,heavy=$heavy"
        cmd("init:mode=$mode,items=$items,$stack,bridge=$bridge")
        cmd("first")
        val total = warmup + iterations
        repeat(total) { i ->
          for (kind in listOf("open", "back")) {
            val t = System.nanoTime()
            cmd(if (kind == "open") "open:${i % 5}" else "back")
            val ms = (System.nanoTime() - t) / 1e6
            if (i >= warmup) wall.getOrPut("$config/$kind") { ArrayList() } += ms
            if (config == "real" && i == total - 1) {
              wires[kind] = cmd("wire")
              val bytes = cmd("cachewire").toInt()
              // The bridge, replayed: warm it first, then one timer around the loop.
              cmd("replay:$replays")
              val callsBefore = sink.calls
              val nanosBefore = sink.fromProtocolNanos
              val full = cmd("replay:$replays")
              val hostNanos = sink.fromProtocolNanos - nanosBefore
              check(sink.calls - callsBefore == replays.toLong()) { "the sink saw ${sink.calls - callsBefore} calls, not $replays" }
              cmd("replay0:$replays")
              val empty = cmd("replay0:$replays")
              // The crossing alone: a cached string out of QuickJS, minus a call that returns "0".
              val reps = 400
              repeat(50) { cmd("wirecached") }
              var t0 = System.nanoTime()
              repeat(reps) { cmd("wirecached") }
              val outNs = (System.nanoTime() - t0) / reps
              repeat(50) { cmd("nop") }
              t0 = System.nanoTime()
              repeat(reps) { cmd("nop") }
              val nopNs = (System.nanoTime() - t0) / reps
              replay[kind] = """{"bytes":$bytes,"full":$full,"empty":$empty,""" +
                """"hostFromProtocolUsPerCall":${"%.1f".format(hostNanos / replays / 1e3)},""" +
                """"stringOutUs":${"%.1f".format((outNs - nopNs) / 1e3)}}"""
            }
          }
        }
        cmd("close")
      } finally {
        zipline.close()
      }
    }
    for (kind in listOf("open", "back")) {
      val w = wires.getValue(kind)
      File(file.parentFile, "${file.nameWithoutExtension}-heavy$heavy-$kind.json").writeText(w)
      val decode = hostDecode(protocol, w)
      fun m(config: String) = medianMs(wall.getValue("$config/$kind"))
      val line = """{"heavy":"$heavy","kind":"$kind","engine":"${app.cash.zipline.QuickJs.version}","warmup":$warmup,"iterations":$iterations,""" +
        """"floorMs":${m("floor").r1()},"recordMs":${m("record").r1()},"realMs":${m("real").r1()},""" +
        """"replay":${replay.getValue(kind)},"hostAlone":$decode}"""
      lines += line
      println("QUICKJS_SERIAL $line")
    }
  }
  file.writeText(lines.joinToString("\n", postfix = "\n"))
}

private fun Double.r1(): String = "%.2f".format(this)

private fun medianMs(xs: List<Double>): Double {
  val s = xs.sorted()
  return if (s.size % 2 == 1) s[s.size / 2] else (s[s.size / 2 - 1] + s[s.size / 2]) / 2
}

/** The host's side of the bridge, bound as the service the guest calls. */
private class HostSink(private val protocol: HostProtocol) : ChangesSinkService {
  var calls = 0L
  var fromProtocolNanos = 0L
  var lastChanges = 0

  override fun sendChanges(changes: List<Change>) {
    val t = System.nanoTime()
    val ui = changes.mapNotNull { UiChange.fromProtocol(protocol, it) }
    fromProtocolNanos += System.nanoTime() - t
    calls++
    lastChanges = changes.size
    check(ui.isNotEmpty() || changes.isEmpty()) { "every change was dropped" }
  }
}

/**
 * Decode and fromProtocol of one batch's JSON, each alone, in a warmed JVM loop (C2 reached; ART
 * and iOS will not be this fast). Zipline decodes the call's `args` with the same Json (array
 * polymorphism for [Change]) plus a wrapper this does not model, so this is a close lower bound for
 * the decode Zipline does. Median of 20 rounds of [PER_ROUND] runs each, µs per batch.
 */
private fun hostDecode(protocol: HostProtocol, wire: String): String {
  val json = Json { useArrayPolymorphism = true }
  val serializer = ListSerializer(Change.serializer())
  val decoded = json.decodeFromString(serializer, wire)
  repeat(WARM) { json.decodeFromString(serializer, wire) }
  val decodeUs = (1..20).map {
    val t = System.nanoTime()
    repeat(PER_ROUND) { json.decodeFromString(serializer, wire) }
    (System.nanoTime() - t) / 1e3 / PER_ROUND
  }
  var sink = 0
  repeat(WARM) { sink += decoded.count { UiChange.fromProtocol(protocol, it) != null } }
  val fromUs = (1..20).map {
    val t = System.nanoTime()
    repeat(PER_ROUND) { sink += decoded.count { UiChange.fromProtocol(protocol, it) != null } }
    (System.nanoTime() - t) / 1e3 / PER_ROUND
  }
  check(sink > 0)
  return """{"bytes":${wire.length},"changes":${decoded.size},"decodeUs":${"%.1f".format(medianMs(decodeUs))},""" +
    """"fromProtocolUs":${"%.1f".format(medianMs(fromUs))}}"""
}

private const val WARM = 2000
private const val PER_ROUND = 200
