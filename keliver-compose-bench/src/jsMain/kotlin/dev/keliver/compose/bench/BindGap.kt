/*
 * Copyright (C) 2026 Keliver contributors.
 * Licensed under the Apache License, Version 2.0.
 */
@file:OptIn(
  RedwoodCodegenApi::class,
  ExperimentalKeliverNavApi::class,
  ExperimentalKeliverHostFeaturesApi::class,
  InternalComposeTracingApi::class,
  KeliverNavTestingApi::class,
)

package dev.keliver.compose.bench

import androidx.compose.runtime.BroadcastFrameClock
import androidx.compose.runtime.Composer
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.CompositionTracer
import androidx.compose.runtime.InternalComposeTracingApi
import dev.keliver.RedwoodCodegenApi
import dev.keliver.compose.ExperimentalKeliverHostFeaturesApi
import dev.keliver.compose.KeliverHostFeatures
import dev.keliver.compose.LocalHostFeatures
import dev.keliver.compose.root.protocol.guest.KeliverComposeProtocolWidgetSystemFactory
import dev.keliver.nav.ExperimentalKeliverNavApi
import dev.keliver.nav.KeliverNavTestingApi
import dev.keliver.nav.LocalKeliverNavEntryLoopContext
import dev.keliver.protocol.Event
import dev.keliver.protocol.EventTag
import dev.keliver.protocol.Id
import dev.keliver.protocol.guest.ProtocolRedwoodComposition
import dev.keliver.protocol.guest.guestRedwoodVersion
import dev.keliver.sample.threeway.core.CoreMode
import dev.keliver.sample.threeway.core.CoreThreewayApp
import dev.keliver.sample.threeway.core.KindCounts
import dev.keliver.sample.threeway.data.Item
import dev.keliver.sample.threeway.data.ItemsPage
import dev.keliver.sample.threeway.data.ThreewayApi
import dev.keliver.sample.threeway.data.ThreewayMarks
import dev.keliver.ui.Cancellable
import dev.keliver.ui.OnBackPressedCallback
import dev.keliver.ui.OnBackPressedDispatcher
import dev.keliver.ui.UiConfiguration
import kotlin.coroutines.CoroutineContext
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.Runnable
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonPrimitive

/*
 * The bind gap (spike/bind-gap): the B5 kit's OWN guest app (CoreThreewayApp, unchanged) composed headlessly in the kit's
 * arms, one phase per command, so the harness times each on its own clock: the click's task, the coroutine queue, the frame of
 * the kind's entry composition, the frame of the main composition, the batch. With `split` the two have a frame clock each
 * (keliver-nav's LocalKeliverNavEntryLoopContext); without it one clock, as in production.
 */
private class GapDispatcher : CoroutineDispatcher() {
  private val queue = ArrayDeque<Runnable>()
  val size: Int get() = queue.size
  override fun dispatch(context: CoroutineContext, block: Runnable) {
    queue.addLast(block)
  }
  fun drain() {
    while (queue.isNotEmpty()) queue.removeFirst().run()
  }
}

internal class BindGapRun(arm: Set<String>, private val split: Boolean, private val count: Boolean) {
  private val dispatcher = GapDispatcher()
  private val main = BroadcastFrameClock()
  private val entry = if (split) BroadcastFrameClock() else main
  private var nanos = 0L
  private val errors = ArrayList<Throwable>()
  private val handler = CoroutineExceptionHandler { _, t -> errors += t }
  private val scope = CoroutineScope(dispatcher + main + Job() + handler)
  private val entryContext: () -> CoroutineContext = { dispatcher + entry + Job() + handler }
  private val heavy = "heavy" in arm
  private val reveal = "reveal" in arm
  private var token = 0
  private var bytes = 0
  private var batches = 0
  var wire = ""
    private set

  /** What ran, in order (count mode): `composed` marks and each composable the tracer saw, per phase. */
  private val log = LinkedHashMap<String, Int>()
  private val changes = LinkedHashMap<String, Int>()
  private var phase = ""

  // Inclusive time per composable (Node's clock; count mode).
  private val stackNames = ArrayList<String>()
  private val stackStart = ArrayList<Double>()
  private val inclusive = LinkedHashMap<String, Double>()

  private val tracer = object : CompositionTracer {
    override fun traceEventStart(key: Int, dirty1: Int, dirty2: Int, info: String) {
      val name = "$phase ${info.substringBefore(" (").removePrefix("dev.keliver.")}"
      log[name] = (log[name] ?: 0) + 1
      stackNames += name
      stackStart += now()
    }
    override fun traceEventEnd() {
      if (stackNames.isEmpty()) return
      val name = stackNames.removeAt(stackNames.lastIndex)
      val start = stackStart.removeAt(stackStart.lastIndex)
      if (name !in stackNames) inclusive[name] = (inclusive[name] ?: 0.0) + now() - start
    }
    override fun isTraceInProgress() = true
  }

  private val marks = object : ThreewayMarks {
    override val heavyDetail: Boolean get() = heavy
    override fun now(): Long = 0L
    override fun mark(seq: Int, name: String, atMillis: Long) = Unit
    override fun composed(screen: String, seq: Int) {
      if (count) log["$phase ** composed($screen)"] = 1
    }
  }

  private val adapter = ProfileAdapter(
    json = Json,
    hostVersion = guestRedwoodVersion,
    widgetSystemFactory = KeliverComposeProtocolWidgetSystemFactory,
    encoding = Encoding.KOTLINX,
    timeCalls = false,
    sendChanges = { c ->
      // The stand-in for the bridge: what Zipline does with the batch is one JSON.stringify and a call.
      wire = JSON.stringify(c)
      bytes += wire.length
      batches++
    },
  ).also { a -> if (count) a.onChange = { what -> "$phase $what".let { k -> changes[k] = (changes[k] ?: 0) + 1 } } }

  private val page = ItemsPage(
    seq = 1,
    count = 20,
    items = List(20) { i ->
      Item(
        id = 1000 + i,
        title = "Order #${1000 + i} · Ceramic mug set",
        subtitle = "Customer ${i + 1} · ${(i % 7) + 1} items",
        amount = "₹${(i + 1) * 137}.00",
        status = listOf("Paid", "Pending", "Shipped", "Refunded", "Cancelled")[i % 5],
        address = "${i + 12} Example Road, Sector ${i % 9}, Example City",
        note = "Leave at the door. Call on arrival.",
        reference = "REF-${(i + 1) * 7919}",
      )
    },
  )
  private val api = object : ThreewayApi {
    override suspend fun items(size: String, seq: Int): ItemsPage = page.copy(seq = seq, items = page.items.toList())
    override suspend fun item(id: Int): Item = page.items.first { it.id == id }
  }

  private val composition = ProtocolRedwoodComposition(
    scope = scope,
    guestAdapter = adapter,
    widgetVersion = 1U,
    onBackPressedDispatcher = object : OnBackPressedDispatcher {
      override fun addCallback(onBackPressedCallback: OnBackPressedCallback): Cancellable =
        object : Cancellable {
          override fun cancel() = Unit
        }
    },
    saveableStateRegistry = null,
    uiConfigurations = MutableStateFlow(UiConfiguration()),
  )

  init {
    if (count) Composer.setTracer(tracer) else Composer.setTracer(null)
    val features = buildSet {
      add(KeliverHostFeatures.NAV_RETAINED_CONTAINER_1)
      add(KeliverHostFeatures.NAV_RETAINED_CONTAINER_2)
      if (reveal) add(KeliverHostFeatures.NAV_REVEAL_1)
    }
    val counts = KindCounts()
    val mode = CoreMode(arm)
    composition.setContent {
      if (split) {
        CompositionLocalProvider(LocalHostFeatures provides features, LocalKeliverNavEntryLoopContext provides entryContext) {
          CoreThreewayApp(api, marks, mode, counts)
        }
      } else {
        CompositionLocalProvider(LocalHostFeatures provides features) { CoreThreewayApp(api, marks, mode, counts) }
      }
    }
    repeat(60) { cycle() }
  }

  private fun cycle() {
    dispatcher.drain()
    nanos += 16_666_667L
    if (entry !== main && entry.hasAwaiters) entry.sendFrame(nanos)
    if (main.hasAwaiters) main.sendFrame(nanos)
    adapter.emitChanges()
    if (errors.isNotEmpty()) throw errors.first()
  }

  private fun live(): List<Int> {
    adapter.clickables.retainAll { adapter.isLive(it) }
    return adapter.clickables.distinct().sorted()
  }

  /** The id of the click's target, found before the timed step: a row, or the detail's Back. */
  private var target = 0
  private var opening = false

  fun aim(what: String): String {
    opening = what.startsWith("open")
    val ids = live()
    target = if (opening) ids[2 + what.substringAfter('-').toInt()] else ids[listCount]
    log.clear()
    changes.clear()
    inclusive.clear()
    bytes = 0
    batches = 0
    return "{}"
  }

  /** The list's own clickables come first by id (it is composed first and stays); a detail has its Back, and the heavy one three more. */
  private val listCount = live().size - if ("prepkind" in arm) { if (heavy) 4 else 1 } else 0

  // Named wrappers, so a CPU profile can be cut by step and phase (GapProfile.kt).
  fun phase(p: String): String = if (opening) gapStepOpen(p) else gapStepBack(p)

  private fun gapStepOpen(p: String): String = run(p)

  private fun gapStepBack(p: String): String = run(p)

  private fun gapPhaseClick() {
    if (opening && reveal) {
      val t = ++token
      adapter.sendEvent(Event(Id(adapter.retainedId), EventTag(5), listOf(JsonPrimitive(t), JsonPrimitive(adapter.entryKey))))
    }
    adapter.sendEvent(Event(Id(target), EventTag(1000), listOf(JsonPrimitive(0))))
  }

  private fun gapPhaseDrain() = dispatcher.drain()

  private fun gapPhaseFrameE() {
    if (entry !== main && entry.hasAwaiters) entry.sendFrame(nanos)
  }

  private fun gapPhaseFrameM() {
    nanos += 16_666_667L
    if (main.hasAwaiters) main.sendFrame(nanos)
  }

  private fun run(p: String): String {
    phase = p
    when (p) {
      "click" -> gapPhaseClick()
      "drain" -> gapPhaseDrain()
      "frameE" -> gapPhaseFrameE()
      "frameM" -> gapPhaseFrameM()
      "emit" -> adapter.emitChanges()
      "live" -> if (reveal && opening) {
        adapter.sendEvent(Event(Id(adapter.retainedId), EventTag(7), listOf(JsonPrimitive(token))))
      }
      else -> error("phase $p")
    }
    if (errors.isNotEmpty()) throw errors.first()
    return """{"entry":${entry.hasAwaiters},"main":${main.hasAwaiters},"queue":${dispatcher.size},"bytes":$bytes,"batches":$batches}"""
  }

  fun settle(): String {
    phase = "after"
    repeat(12) { cycle() }
    return """{"bytes":$bytes,"batches":$batches}"""
  }

  fun report(): String {
    fun Map<String, Int>.text() = entries.joinToString("\n") { (k, v) -> "$v\t$k\t${((inclusive[k] ?: 0.0) * 100).toInt() / 100.0}" }
    return "-- ran\n${log.text()}\n-- changes\n${changes.entries.joinToString("\n") { (k, v) -> "$v\t$k" }}"
  }

  fun close() {
    composition.cancel()
    scope.cancel()
    dispatcher.drain()
    Composer.setTracer(null)
  }
}

private var gap: BindGapRun? = null

/** `init:<arm tokens +>[,split][,count][,flags=..]`, `aim:open-<row>|back`, `p:<phase>`, `settle`, `report`, `wire`, `close`. */
internal fun gapCommand(c: String): String {
  val name = c.substringBefore(':')
  val arg = c.substringAfter(':', "")
  return when (name) {
    "init" -> {
      val parts = arg.split(',')
      gap?.close()
      dev.keliver.nav.entry.NavSpike.flags = parts.firstOrNull { it.startsWith("flags=") }?.removePrefix("flags=") ?: ""
      gap = BindGapRun(parts[0].split('+').toSet(), "split" in parts, "count" in parts)
      "{}"
    }
    "aim" -> gap!!.aim(arg)
    "p" -> gap!!.phase(arg)
    "settle" -> gap!!.settle()
    "report" -> gap!!.report()
    "wire" -> gap!!.wire
    "close" -> {
      gap?.close()
      gap = null
      "{}"
    }
    else -> error("gap $c")
  }
}

/** Node: laps of one arm with every phase timed on Node's clock, then one counted lap's report. */
internal fun gapNode(arms: List<String>, flags: String, warmup: Int, iterations: Int, count: Boolean) {
  for (arm in arms) {
    gapCommand("init:$arm,split,flags=$flags${if (count) ",count" else ""}")
    val times = LinkedHashMap<String, ArrayList<Double>>()
    for (i in 0 until warmup + iterations) {
      for (what in listOf("open-${i % 5}", "back")) {
        gapCommand("aim:$what")
        val kind = what.substringBefore('-')
        for (p in listOf("click", "drain", "frameE", "frameM", "emit")) {
          val t = now()
          gapCommand("p:$p")
          val ms = now() - t
          if (i >= warmup) times.getOrPut("$kind $p") { ArrayList() } += ms
        }
        if (count && i == warmup + iterations - 1) println("GAP-REPORT $arm $what\n${gapCommand("report")}\n-- wire ${gapCommand("wire").take(6000)}")
        gapCommand("p:live")
        gapCommand("settle")
        if (count && i == warmup + iterations - 1) println("GAP-AFTER $arm $what\n${gapCommand("report").lines().filter { "after" in it }.joinToString("\n")}")
      }
    }
    println("GAP-NODE $arm flags=$flags " + times.entries.joinToString(" ") { (k, v) -> "$k=${(v.sorted()[v.size / 2] * 100).toInt() / 100.0}" })
    gapCommand("close")
  }
}
