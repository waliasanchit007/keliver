/*
 * Copyright (C) 2026 Keliver contributors.
 * Licensed under the Apache License, Version 2.0.
 */
@file:OptIn(
  RedwoodCodegenApi::class,
  KeliverGeneratedApi::class,
  ExperimentalKeliverNavApi::class,
  ExperimentalKeliverHostFeaturesApi::class,
)

package dev.keliver.compose.bench

import androidx.compose.runtime.BroadcastFrameClock
import app.cash.zipline.Zipline
import app.cash.zipline.asDynamicFunction
import app.cash.zipline.sourceType
import dev.keliver.treehouse.ChangesSinkService
import androidx.compose.runtime.CompositionLocalProvider
import dev.keliver.RedwoodCodegenApi
import dev.keliver.compose.ExperimentalKeliverHostFeaturesApi
import dev.keliver.compose.LocalHostFeatures
import dev.keliver.compose.RedwoodComposition
import dev.keliver.compose.extras.PRESS_HOST_FEATURE
import dev.keliver.compose.foundation.lazy.LazyWindowSizing
import dev.keliver.compose.wire.KeliverGeneratedApi
import dev.keliver.nav.ExperimentalKeliverNavApi
import dev.keliver.nav.LocalKeliverNavPress
import dev.keliver.sample.threeway.B1BindState
import dev.keliver.sample.threeway.B1KitStack
import dev.keliver.sample.threeway.B1Shell
import dev.keliver.sample.threeway.GateAPress
import dev.keliver.compose.root.protocol.guest.KeliverComposeProtocolWidgetSystemFactory
import dev.keliver.protocol.Event
import dev.keliver.protocol.EventTag
import dev.keliver.protocol.Id
import dev.keliver.protocol.guest.ProtocolRedwoodComposition
import dev.keliver.protocol.guest.guestRedwoodVersion
import dev.keliver.sample.threeway.RetainedThreewayStack
import dev.keliver.sample.threeway.ThreewayApp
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
 * The guest profile's driver (docs/GUEST_PROFILE.md). It composes the three-way benchmark's screens
 * (ThreewayScreens.kt, unchanged) headlessly:
 *
 *  REAL: the JetBrains Compose runtime (Recomposer, slot table, snapshots), keliver-compose's
 *        RedwoodComposition and node applier, the generated Gate A guest API (Text, Row, LazyColumn…)
 *        and its generated protocol widgets (keliver-compose-root-protocol-guest), the lazy list's
 *        window (LazyDsl.kt), the mirror types and their codecs, kotlinx.serialization.
 *  COPY: the protocol recorder (ProfileAdapter.kt is FastGuestProtocolAdapter with counters).
 *  STUB: Zipline. No bridge: a change batch is JSON.stringify'd (timed separately) and dropped; the
 *        frame clock is a BroadcastFrameClock this driver ticks; coroutines run on a queue this
 *        driver drains; the data (20 items) is in memory, so no request, no parsing.
 *
 * A step is what happens between a click and the batch: the click goes in as a protocol Event (tag
 * 1000, the generated widgets' modifier-event property, handle 0) on the widget whose modifier has
 * the clickable, then frames are sent until nothing is pending.
 *
 * Entry points: in Node, `main` runs everything and prints one JSON line per mode. In QuickJS (the
 * JVM harness, QuickJsProfile.kt), the harness calls `globalThis.guestProfile(command)` per step.
 */

/** A coroutine dispatcher whose tasks run only when [drain] is called. */
internal class ManualDispatcher : CoroutineDispatcher() {
  private val queue = ArrayDeque<Runnable>()
  val isEmpty: Boolean get() = queue.isEmpty()
  override fun dispatch(context: CoroutineContext, block: Runnable) {
    queue.addLast(block)
  }
  fun drain() {
    while (queue.isNotEmpty()) queue.removeFirst().run()
  }
}

/** The route data a bind writes (the bind measurement, `b1bind`). */
private const val BIND_DATA = "A1042"

private val statuses = listOf("Paid", "Pending", "Shipped", "Refunded", "Cancelled")

/** The fixture's small page, generated: 20 items with the same shape and similar lengths. */
private fun smallPage(count: Int): ItemsPage = ItemsPage(
  seq = 1,
  count = count,
  items = List(count) { i ->
    Item(
      id = 1000 + i,
      title = "Order #${1000 + i} · Ceramic mug set",
      subtitle = "Customer ${i + 1} · ${(i % 7) + 1} items",
      amount = "₹${(i + 1) * 137}.00",
      status = statuses[i % statuses.size],
      address = "${i + 12} Example Road, Sector ${i % 9}, Example City",
      note = "Leave at the door. Call on arrival.",
      reference = "REF-${(i + 1) * 7919}",
    )
  },
)

private object NoMarks : ThreewayMarks {
  override fun now(): Long = 0L
  override fun mark(seq: Int, name: String, atMillis: Long) = Unit
  override fun composed(screen: String, seq: Int) = Unit
}

/** NF5 (`heavy=1`): [NoMarks] with the heavy detail (102 widgets) instead of the simple one. */
private object HeavyMarks : ThreewayMarks {
  override val heavyDetail: Boolean get() = true
  override fun now(): Long = 0L
  override fun mark(seq: Int, name: String, atMillis: Long) = Unit
  override fun composed(screen: String, seq: Int) = Unit
}

/** NF5 (`heavy=2`): the heavy detail whose structure depends on the item (`variedDetail`). */
private object VariedHeavyMarks : ThreewayMarks {
  override val heavyDetail: Boolean get() = true
  override val variedDetail: Boolean get() = true
  override fun now(): Long = 0L
  override fun mark(seq: Int, name: String, atMillis: Long) = Unit
  override fun composed(screen: String, seq: Int) = Unit
}

internal class StepResult(
  val kind: String,
  val ms: Double,
  val stringifyMs: Double,
  val bytes: Int,
  val hash: Int,
  val creates: Int,
  val properties: Int,
  val modifiers: Int,
  val modifierElements: Int,
  val structural: Int,
  val propertyMs: Double,
  val modifierMs: Double,
)

/** One composition of the app, with its own adapter, clock and queue. */
internal class ProfileRun(
  private val encoding: Encoding,
  private val timeCalls: Boolean,
  items: Int,
  /** NF1's retained stack (the guest's `retain` experiment): the list stays composed under the detail. */
  private val retain: Boolean = false,
  /** NF3: [PreparedThreewayStack] of this depth (0 or 1); -1 keeps the stack [retain] chose. */
  private val prepared: Int = -1,
  /** NF3: on `open`, the row's touch-down runs first, as its own `press` step ([press]). */
  val press: Boolean = false,
  /**
   * NF3: rows the host's viewport shows (0: no report). As a host does after laying out a new list,
   * a `viewport` step reports `0..rows-1` to every list created since the last report.
   */
  private val viewportRows: Int = 0,
  /** NF5's measurement (`nf5=fresh|rebind|shown`, Nf5Stack.kt); null: not an NF5 run. */
  nf5: Nf5Stack.Variant? = null,
  /** NF5: the heavy detail (`heavy=1`). */
  private val heavy: Boolean = false,
  /** NF5: the heavy detail, its structure depending on the item (`heavy=2`). */
  private val varied: Boolean = false,
  /**
   * MS4-20d: "N animated values on the opening screen" (`animopen=N`, with `animkind=animated|bypass|plain`): N rows
   * of [OpenValues] composed in the same pass as the detail the `open` step opens (beside it: ThreewayScreens.kt is
   * shared with the native copies, so it is not edited), removed by `back`. -1: none (every other run).
   */
  private val animOpen: Int = -1,
  private val animKind: String = "animated",
  /**
   * Serialization share (docs/GUEST_PROFILE.md, "Serialization share"): `none` is the harness's
   * stand-in (a timed `JSON.stringify`); `real` sends every batch through Zipline's bridge to a
   * host-bound [ChangesSinkService] exactly as the production guest does (`asDynamicFunction`); `off`
   * drops the batch with no stringify (the baseline for `real`). `real` and `off` keep the batch in
   * [lastChanges] for the `replay` and `wire` commands.
   */
  private val bridge: String = "none",
  /** NF5 B1's slice measurement (`b1=1`, B1Slices.kt): the detail composed hidden, in slices. */
  b1: Boolean = false,
  /**
   * NF5 B1's A12 kit (sample/threeway-guest B1Kit.kt, the stack the sample's `x=b1` uses): the app composes with
   * [B1KitStack], and the kit's commands run through [kitCommand] (B1KitCommandsTest). Not a measurement.
   */
  kit: Boolean = false,
) {
  private val preparedStack = if (prepared >= 0) PreparedThreewayStack(prepared) else null
  private val nf5Stack = nf5?.let(::Nf5Stack)
  private val nf5Variant = nf5

  /** NF5: the last batch's wire JSON (the `wire` command), so the JVM can replay the list screen. */
  var lastWire: String = ""
    private set
  private val reported = HashSet<Int>()
  private val dispatcher = ManualDispatcher()
  private val clock = BroadcastFrameClock()
  private var frameNanos = 0L
  private val errors = ArrayList<Throwable>()
  private val scope = CoroutineScope(
    dispatcher + clock + Job() + CoroutineExceptionHandler { _, t -> errors += t },
  )
  private var stringifyMs = 0.0
  private var bytes = 0
  private var hash = 0
  private val b1Stack = if (b1) B1SliceStack(scope, dispatcher, clock) else null
  private val kitStack = if (kit) B1KitStack else null

  init {
    // The kit's `emit`, `nowframe` and `bind*` run the guest's frame on the spot: the clock's frame (every
    // recomposer on it recomposes and applies in its callback) and the batch, as StandardAppLifecycle.sendFrame does.
    if (kit) B1KitStack.sendFrame = { nanos -> clock.sendFrame(nanos); adapter.emitChanges() }
  }

  /** The kit's command ([B1KitStack.command]): one synchronous call, as the host makes it on the Zipline thread. */
  fun kitCommand(command: String): String = B1KitStack.command(command)

  /**
   * What happens between the host's calls: the guest's event loop runs what is queued (a recomposer's loop
   * reaching its frame request, a released effect), then the host's own frame for the guest's clock, if one is
   * due, and the batch. Compositions with a clock of their own (a bound shell's) are not stepped.
   */
  fun kitTick() {
    dispatcher.drain()
    if (clock.hasAwaiters) {
      frameNanos += 16_666_667L
      clock.sendFrame(frameNanos)
    }
    dispatcher.drain()
    adapter.emitChanges()
    if (errors.isNotEmpty()) throw errors.first()
  }

  /** The bytes of the batches sent since the last call (0: none), and the last of them as JSON. */
  fun kitTakeBatch(): Pair<Int, String> = (bytes to lastWire).also { bytes = 0 }

  val adapter = ProfileAdapter(
    json = Json,
    hostVersion = guestRedwoodVersion,
    widgetSystemFactory = KeliverComposeProtocolWidgetSystemFactory,
    encoding = encoding,
    timeCalls = timeCalls,
    sendChanges = { changes ->
      if (bridge == "none") {
        val start = now()
        val s = JSON.stringify(changes)
        stringifyMs += now() - start
        lastWire = s
        bytes += s.length
        hash = 31 * hash + s.hashCode()
      } else {
        // The adapter clears its array after this returns; keep a copy for replay and wire.
        if (bridge == "real") bridgeSend!!(arrayOf(changes))
        lastChanges = changes.unsafeCast<dynamic>().slice()
      }
    },
  )

  /** The last batch (`bridge=real|off`), as the adapter handed it over. */
  private var lastChanges: dynamic = js("[]")
  private var cachedWire: String = ""

  /** The production guest's call into the host's sink: Zipline's dynamic function for `sendChanges`. */
  private val bridgeSend: ((Array<*>) -> Any?)? = if (bridge == "real") {
    val service = Zipline.get().take<ChangesSinkService>("sink")
    val fn = service.sourceType!!.functions.single { "sendChanges" in it.signature }.asDynamicFunction()
    val send: (Array<*>) -> Any? = { args -> fn(service, args) }
    send
  } else {
    null
  }

  /** The last batch as JSON (changes only; the call's wrapper adds about 150 bytes). */
  fun wireJson(): String = if (bridge == "none") lastWire else JSON.stringify(lastChanges)

  /** Caches the last batch's JSON, so `wirecached` returns a string without producing it. */
  fun cacheWire(): Int {
    cachedWire = wireJson()
    return cachedWire.length
  }

  fun cachedWireText(): String = cachedWire

  /**
   * Sends the last batch (or an empty one, [empty]) [n] more times through the bridge, one timer
   * around the loop: QuickJS's clock steps in milliseconds, so one call cannot be timed.
   */
  fun replay(n: Int, empty: Boolean): String {
    val send = checkNotNull(bridgeSend) { "replay needs bridge=real" }
    val args: Array<*> = arrayOf(if (empty) js("[]") else lastChanges)
    val start = now()
    repeat(n) { send(args) }
    val ms = now() - start
    return """{"n":$n,"empty":$empty,"totalMs":${ms.r()},"batchChanges":${lastChanges.length}}"""
  }

  private val composition: RedwoodComposition
  private val page = smallPage(items)
  private var screen = "list"

  private val api = object : ThreewayApi {
    // A new page per request (its seq differs, as the fixture's does), with equal items.
    override suspend fun items(size: String, seq: Int): ItemsPage = page.copy(seq = seq, items = page.items.toList())
  }

  init {
    // Each run starts as a new guest: no list has a measured viewport yet (NF3).
    LazyWindowSizing.forgetMeasuredViewports()
    composition = ProtocolRedwoodComposition(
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
  }

  private fun reset() {
    adapter.stats.reset()
    stringifyMs = 0.0
    bytes = 0
    hash = 0
  }

  private fun settle() {
    var rounds = 0
    while (true) {
      check(rounds++ < 1000) { "the composition did not settle" }
      dispatcher.drain()
      if (clock.hasAwaiters) {
        frameNanos += 16_666_667L
        clock.sendFrame(frameNanos)
        continue
      }
      if (dispatcher.isEmpty) break
    }
    adapter.emitChanges()
    if (errors.isNotEmpty()) throw errors.first()
  }

  private fun result(kind: String, start: Double): StepResult {
    val total = now() - start
    val s = adapter.stats
    return StepResult(
      kind = kind,
      ms = total - stringifyMs,
      stringifyMs = stringifyMs,
      bytes = bytes,
      hash = hash,
      creates = s.creates,
      properties = s.properties,
      modifiers = s.modifiers,
      modifierElements = s.modifierElements,
      structural = s.structural,
      propertyMs = s.propertyMs,
      modifierMs = s.modifierMs,
    )
  }

  /** The first composition: the list, loading, then the data (a LaunchedEffect, then a frame). */
  fun first(): StepResult {
    reset()
    val start = now()
    val stack = nf5Stack ?: b1Stack ?: kitStack ?: preparedStack ?: if (retain) RetainedThreewayStack else null
    // NF3 (`press=1`): a host that declares the press signal, and the app's binding for it.
    val features = if (press) setOf(PRESS_HOST_FEATURE) else emptySet()
    val signal = if (press) GateAPress else null
    composition.setContent {
      CompositionLocalProvider(LocalHostFeatures provides features, LocalKeliverNavPress provides signal) {
        ThreewayApp(api, if (varied) VariedHeavyMarks else if (heavy) HeavyMarks else NoMarks, stack)
        if (animOpen > 0 && openValuesOn.value) OpenValues(animOpen, animKind)
      }
    }
    settle()
    // NF5: the kind-keyed slot is then composed, hidden, with an item no row of the window opens.
    // After the list's rows, so the driver's clickables stay in order (the rows, then the detail's).
    if (nf5Stack != null && nf5Variant != Nf5Stack.Variant.FRESH) {
      nf5Stack.prepare(page.items.last())
      settle()
    }
    return result("first", start)
  }

  /**
   * The app's first screen while its data loads: setContent and the first batch, what `ZiplineTreehouseUi.start` runs. On a new
   * engine this holds what the guest builds once (docs/GUEST_PROFILE.md, "The first screen's one-time work").
   */
  fun loading(): StepResult {
    reset()
    val start = now()
    composition.setContent {
      CompositionLocalProvider(LocalHostFeatures provides emptySet()) { ThreewayApp(api, NoMarks, null) }
    }
    adapter.emitChanges()
    return result("loading", start)
  }

  /** MS4-20d: whether the opening screen's animated values are on screen (set by `open`, cleared by `back`). */
  private val openValuesOn = androidx.compose.runtime.mutableStateOf(false)

  /** MS4-20b: the state the read-log rows follow; a flip changes every row's animated target. */
  private val rowsOn = androidx.compose.runtime.mutableStateOf(false)

  /**
   * MS4-20b (the read log's cost, L3 of #380's review): [n] rows, each reading one animated value
   * (`animateFloatAsState`, passed to `Modifier.alpha`), or, as the control, the same rows with a plain
   * value. The first composition of the rows, as a step.
   */
  fun rowsFirst(n: Int, variant: String): StepResult {
    reset()
    val start = now()
    rowsOn.value = false
    composition.setContent {
      when (variant) {
        "animated" -> ReadLogRowsAnimated(n, rowsOn.value)
        "bypass" -> ReadLogRowsBypass(n, rowsOn.value)
        "callonly" -> ReadLogRowsCallOnly(n, rowsOn.value)
        "state" -> ReadLogRowsState(n, rowsOn.value)
        "plain" -> ReadLogRowsPlain(n, rowsOn.value)
        else -> error("rowsFirst: unknown variant '$variant' (plain, animated, bypass, callonly, state)")
      }
    }
    settle()
    return result("rowsFirst", start)
  }

  /** MS4-20b: every row's target changes: [n] reads and [n] matched stubs in one pass. */
  fun rowsFlip(): StepResult {
    reset()
    val start = now()
    rowsOn.value = !rowsOn.value
    settle()
    return result("rowsFlip", start)
  }

  /**
   * NF3: the host lays out the lists created since the last report and reports their viewports
   * (`0..viewportRows-1`), as `ReportLazyViewport` does on its first layout. Null without
   * `viewport=`, or when no new list is live.
   */
  fun viewport(): StepResult? {
    if (viewportRows <= 0) return null
    val fresh = adapter.lazyColumns.filter { adapter.isLive(it) && it !in reported }
    if (fresh.isEmpty()) return null
    reset()
    val start = now()
    for (id in fresh) {
      reported += id
      adapter.sendEvent(
        Event(Id(id), EventTag(LAZY_VIEWPORT_TAG), listOf(JsonPrimitive(0), JsonPrimitive(viewportRows - 1), JsonPrimitive(0))),
      )
    }
    settle()
    return result("viewport", start)
  }

  /**
   * NF3: the finger goes down on row [row]: the host's press event (gate A's `ExtraPress`, the
   * row's modifier event 1; its click is 0), which the row's `prepareOnPress` turns into preparing
   * the detail it opens.
   */
  fun press(row: Int): StepResult {
    check(screen == "list")
    checkNotNull(preparedStack) { "press needs prepared=0|1" }
    reset()
    val start = now()
    rowEvent(row, PRESS_HANDLE)
    settle()
    return result("press", start)
  }

  /** NF3: the press on row [row] is cancelled (the finger moved): the host's cancel event (2). */
  fun cancel(row: Int): StepResult {
    check(screen == "list")
    checkNotNull(preparedStack) { "cancel needs prepared=0|1" }
    reset()
    val start = now()
    rowEvent(row, CANCEL_HANDLE)
    settle()
    return result("cancel", start)
  }

  /**
   * NF5 (`nf5=shown`): before the tap, the hidden detail slot takes row [row]'s item (the same
   * instance the row's click passes), so the tap that follows only shows it.
   */
  fun nf5Prepare(row: Int): StepResult {
    check(screen == "list")
    val stack = checkNotNull(nf5Stack) { "nf5prepare needs nf5=" }
    reset()
    val start = now()
    stack.prepare(page.items[row])
    settle()
    return result("nf5prepare", start)
  }

  /**
   * NF5 B1 (`b1=1`): composes row [row]'s detail hidden in its own sub-composition: at once when not
   * [sliced] (this step is then the whole composition, applied and sent), else only started, for
   * [b1Slice] to compose one slice per step. [shell] other than [B1Shell.Full] composes that loading
   * shell (B1Shells.kt) instead of the detail.
   */
  fun b1Prepare(row: Int, sliced: Boolean, shell: B1Shell = B1Shell.Full, variant: String? = null): StepResult {
    val stack = checkNotNull(b1Stack) { "b1prep needs b1=1" }
    reset()
    val start = now()
    stack.sliced = sliced
    stack.shell = shell
    stack.variant = variant
    stack.target = page.items[row]
    settle()
    return result("b1prep", start)
  }

  /**
   * NF5 B1: one slice of the hidden detail. The slice pauses once [checks] pause checks have passed
   * (a count, not a clock: QuickJS's clock steps in milliseconds; the JVM harness times the step).
   * The last slice applies the composition; [b1Emit] sends its batch.
   */
  fun b1Slice(checks: Int): String {
    val entry = checkNotNull(b1Stack?.entry) { "b1slice before b1prep" }
    var n = 0
    val done = entry.slice { ++n > checks }
    return """{"done":$done,"checks":$n}"""
  }

  /** NF5 B1 sections: one call of a sectioned shell's preparation (the chrome, then each section); `done` when none is left. */
  fun b1Call(): String = """{"done":${checkNotNull(b1Stack) { "b1call needs b1=1" }.sliceCall()}}"""

  /** NF5 B1: the hidden detail's batch, after its last slice applied it. */
  fun b1Emit(): StepResult {
    reset()
    val start = now()
    settle()
    return result("b1emit", start)
  }

  /** Like [settle], but sends frames only to [clocks] (a bind stepped one recomposer at a time). */
  private fun settleClocks(clocks: List<BroadcastFrameClock>) {
    var rounds = 0
    while (true) {
      check(rounds++ < 1000) { "the composition did not settle" }
      dispatcher.drain()
      val waiting = clocks.filter { it.hasAwaiters }
      if (waiting.isNotEmpty()) {
        frameNanos += 16_666_667L
        waiting.forEach { it.sendFrame(frameNanos) }
        continue
      }
      if (dispatcher.isEmpty) break
    }
    adapter.emitChanges()
    if (errors.isNotEmpty()) throw errors.first()
  }

  /**
   * NF5 B1 bind (SECTIONS.md, "Bind cost"): the tap's guest work on a prepared entry of a bound shell
   * (`bheavy*`): the entry's epoch and route written in one snapshot, then EVERY composition (the main
   * one, the chrome, each section) recomposes and applies, in this one call, with one batch.
   */
  fun b1BindAll(): StepResult {
    val stack = checkNotNull(b1Stack) { "b1bind needs b1=1" }
    reset()
    val start = now()
    stack.bindWrite(BIND_DATA)
    settleClocks(stack.clocks.toList())
    return result("b1bind", start)
  }

  /**
   * The same bind split per composition: step 0 writes the snapshot and runs the main composition's
   * frame; step k (1 = the chrome, 2.. = the sections) runs that composition's frame. Each step is one
   * call with its own batch. [b1Clocks] is the number of steps.
   */
  fun b1BindStep(k: Int): StepResult {
    val stack = checkNotNull(b1Stack) { "b1bindstep needs b1=1" }
    reset()
    val start = now()
    if (k == 0) stack.bindWrite(BIND_DATA)
    settleClocks(listOf(stack.clocks[k]))
    return result("b1bindstep", start)
  }

  /**
   * NF5 B1 list kind (SECTIONS.md, "The list kind's bind"): the data's arrival on a prepared, bound `blist-r3`
   * entry: [rows] data rows replace the skeleton's row sections (a LazyColumn in the chrome). `all`: every
   * composition in this one call; else only the chrome's frame (the rows grow in steps: one call each).
   */
  fun b1Rows(rows: Int, all: Boolean): StepResult {
    val stack = checkNotNull(b1Stack) { "b1rows needs b1=1" }
    reset()
    val start = now()
    stack.rowsWrite(rows)
    settleClocks(if (all) stack.clocks.toList() else listOf(stack.clocks[1]))
    return result("b1rows", start)
  }

  fun b1Clocks(): Int = checkNotNull(b1Stack).clocks.size

  /** NF5 B1: a tap during the slices: the paused composition is cancelled (its work dropped). */
  fun b1Cancel() {
    checkNotNull(b1Stack?.entry).cancelSlices()
  }

  /** NF5 B1: the hidden detail removed (its sub-composition disposed). */
  fun b1Reset(): StepResult {
    val stack = checkNotNull(b1Stack)
    reset()
    val start = now()
    stack.target = null
    settle()
    B1BindState.reset()
    return result("b1reset", start)
  }

  /** Sends row [row]'s modifier event [handle] (live clickables: Load 20, Load 1,000, the rows). */
  private fun rowEvent(row: Int, handle: Int) {
    adapter.clickables.retainAll { adapter.isLive(it) }
    val id = adapter.clickables[2 + row]
    adapter.sendEvent(Event(Id(id), EventTag(1000), listOf(JsonPrimitive(handle))))
  }

  /** Clicks the [index]th live clickable (in recording order), then runs frames until idle. */
  private fun click(index: Int) {
    // Forget removed widgets, so the driver's own list does not grow with every navigation (it
    // would show up in the memory-growth readings, docs/GUEST_PROFILE.md). Order is kept.
    adapter.clickables.retainAll { adapter.isLive(it) }
    val live = adapter.clickables
    val id = live[index]
    adapter.sendEvent(Event(Id(id), EventTag(1000), listOf(JsonPrimitive(0))))
  }

  /**
   * Open: tap row [row] of the list (live clickables: Load 20, Load 1,000, then the rows). With
   * [press], the host's cancel follows the click in the same event, as the host sends it at the end
   * of every gesture that sent a press (it finds the pushed screen and drops nothing).
   */
  fun open(row: Int): StepResult {
    check(screen == "list")
    reset()
    val start = now()
    openValuesOn.value = true
    if (press) {
      // Both before the frame: the host sends them from one up event.
      adapter.clickables.retainAll { adapter.isLive(it) }
      val id = adapter.clickables[2 + row]
      adapter.sendEvent(Event(Id(id), EventTag(1000), listOf(JsonPrimitive(0))))
      adapter.sendEvent(Event(Id(id), EventTag(1000), listOf(JsonPrimitive(CANCEL_HANDLE))))
    } else {
      click(2 + row)
    }
    settle()
    screen = "detail"
    return result("open", start)
  }

  /**
   * Back: the detail's only clickable is its header's Back, the last live one recorded (with
   * [retain], the hidden list's clickables stay live before it).
   */
  fun back(): StepResult {
    check(screen == "detail")
    reset()
    val start = now()
    openValuesOn.value = false
    // The heavy detail (NF5's `heavy=1`) records three more after Back: its Call, Email, Cancel.
    click(adapter.clickables.count { adapter.isLive(it) } - 1 - if (heavy) 3 else 0)
    settle()
    screen = "list"
    return result("back", start)
  }

  /**
   * Reload: tap "Load 20" (the first live clickable on the list). The same 20 items come back as
   * a new page, so the list recomposes with nothing new to show (the benchmark's small API call).
   * OFF by default (`reload=1`): here it re-creates every row of the window (81 creates at 10 rows),
   * where the device's split for the same step recorded one property; not explained yet
   * (docs/GUEST_PROFILE.md, "Unverified"), so no conclusion uses it.
   */
  fun reload(): StepResult {
    check(screen == "list")
    reset()
    val start = now()
    click(0)
    settle()
    return result("reload", start)
  }

  fun close() {
    composition.cancel()
    scope.cancel()
    dispatcher.drain()
  }
}

internal fun StepResult.toJson(): String =
  """{"kind":"$kind","ms":${ms.r()},"stringifyMs":${stringifyMs.r()},"bytes":$bytes,"hash":$hash,""" +
    """"creates":$creates,"properties":$properties,"modifiers":$modifiers,"modifierElements":$modifierElements,""" +
    """"structural":$structural,"propertyMs":${propertyMs.r()},"modifierMs":${modifierMs.r()}}"""

private fun Double.r(): String = (kotlin.math.round(this * 1000) / 1000).toString()

internal fun parseArgs(s: String): Map<String, String> =
  s.split(',').map { it.trim() }.filter { '=' in it }.associate { it.substringBefore('=') to it.substringAfter('=') }

private fun encodingOf(name: String): Encoding = when (name) {
  "kotlinx", "as-is" -> Encoding.KOTLINX
  "direct" -> Encoding.DIRECT
  "modcache" -> Encoding.DIRECT_MODCACHE
  "none" -> Encoding.NONE
  else -> error("unknown mode $name")
}

private fun median(xs: List<Double>): Double {
  val s = xs.sorted()
  return if (s.isEmpty()) 0.0 else if (s.size % 2 == 1) s[s.size / 2] else (s[s.size / 2 - 1] + s[s.size / 2]) / 2
}

/** Runs [iterations] open/back pairs after [warmup] pairs; one JSON summary. */
internal fun runMode(mode: String, items: Int, warmup: Int, iterations: Int, timeCalls: Boolean, withReload: Boolean = false, retain: Boolean = false, nf3: Nf3 = Nf3()): String {
  nf3.applySizing()
  val run = ProfileRun(encodingOf(mode), timeCalls, items, retain, nf3.prepared, nf3.press, nf3.viewportRows)
  val first = run.first()
  run.viewport()
  val steps = ArrayList<StepResult>()
  repeat(warmup + iterations) { i ->
    val press = if (run.press) run.press(i % 5) else null
    val open = run.open(i % 5)
    val back = run.back()
    val viewport = run.viewport()
    val reload = if (withReload) run.reload() else null
    if (i >= warmup) {
      if (press != null) steps += press
      steps += open
      steps += back
      if (viewport != null) steps += viewport
      if (reload != null) steps += reload
    }
  }
  run.close()
  fun summary(kind: String): String {
    val xs = steps.filter { it.kind == kind }
    val last = xs.last()
    return """"$kind":{"n":${xs.size},"medianMs":${median(xs.map { it.ms }).r()},""" +
      """"meanMs":${(xs.sumOf { it.ms } / xs.size).r()},"minMs":${xs.minOf { it.ms }.r()},""" +
      """"medianStringifyMs":${median(xs.map { it.stringifyMs }).r()},""" +
      """"medianPropertyMs":${median(xs.map { it.propertyMs }).r()},"medianModifierMs":${median(xs.map { it.modifierMs }).r()},""" +
      """"hashes":${xs.map { it.hash }.distinct().size},"last":${last.toJson()}}"""
  }
  val extra = listOf("press", "viewport", "reload").filter { k -> steps.any { it.kind == k } }
  return """{"mode":"$mode","items":$items,"retain":$retain,"nf3":${nf3.toJson()},"warmup":$warmup,"iterations":$iterations,"timeCalls":$timeCalls,""" +
    """"first":${first.toJson()},${summary("open")},${summary("back")}""" +
    extra.joinToString("") { ",${summary(it)}" } + "}"
}

/**
 * NF3's options (docs/GUEST_PROFILE.md): `prepared=0|1` (the prepared stack at that depth),
 * `press=1` (a touch-down step before each open; needs `prepared`), `viewport=<rows>` (the host's
 * viewport report after a list is created), `sized=0` (the viewport-sized first window off: the
 * fixed preload, as before NF3).
 */
internal class Nf3(val prepared: Int = -1, val press: Boolean = false, val viewportRows: Int = 0, val sized: Boolean = true) {
  @OptIn(KeliverGeneratedApi::class)
  fun applySizing() {
    LazyWindowSizing.viewportSized = sized
  }

  fun toJson(): String = """{"prepared":$prepared,"press":$press,"viewport":$viewportRows,"sized":$sized}"""

  companion object {
    fun of(a: Map<String, String>): Nf3 = Nf3(
      prepared = (a["prepared"] ?: "-1").toInt(),
      press = a["press"] == "1",
      viewportRows = (a["viewport"] ?: "0").toInt(),
      sized = a["sized"] != "0",
    ).also { require(!it.press || it.prepared >= 0) { "press=1 needs prepared=0|1" } }
  }
}

/** The QuickJS harness's per-step entry: `init:<args>`, `first`, `open:<row>`, `back`, `close`. */
private var current: ProfileRun? = null
private var cards: TiltCardsRun? = null
private var weather: WeatherPageRun? = null
private var perPage: PerFramePagesRun? = null

private fun command(c: String): String {
  val name = c.substringBefore(':')
  val arg = c.substringAfter(':', "")
  return when (name) {
    "init" -> {
      val a = parseArgs(arg)
      current?.close()
      val nf3 = Nf3.of(a)
      nf3.applySizing()
      current = ProfileRun(
        encodingOf(a["mode"] ?: "kotlinx"), a["timeCalls"] == "1", (a["items"] ?: "20").toInt(), a["retain"] == "1",
        nf3.prepared, nf3.press, nf3.viewportRows,
        nf5 = a["nf5"]?.let { Nf5Stack.Variant.valueOf(it.uppercase()) },
        heavy = a["heavy"] == "1" || a["heavy"] == "2",
        varied = a["heavy"] == "2",
        animOpen = (a["animopen"] ?: "-1").toInt(),
        animKind = a["animkind"] ?: "animated",
        bridge = a["bridge"] ?: "none",
        b1 = a["b1"] == "1",
      )
      "{}"
    }
    // NF5 B1's slices (B1Slices.kt): b1prep:<row>:<0|1 sliced>[:<shell>], b1slice:<checks>, b1emit,
    // b1cancel, b1reset. <shell>: full (the default, the detail with its data), simple, heavy or list
    // (B1Shells.kt's loading shells).
    "b1prep" -> {
      val parts = arg.split(':')
      // <shell> may carry a speed-spike variant: `simple@v-spacer-size` (B1Variants.kt).
      val spec = parts.getOrElse(2) { "full" }
      current!!.b1Prepare(parts[0].toInt(), parts[1] == "1", B1Shell.of(spec.substringBefore('@')), spec.substringAfter('@', "").ifEmpty { null }).toJson()
    }
    "b1slice" -> current!!.b1Slice(arg.toInt())
    // NF5 B1 sections: one call of a sectioned preparation (the chrome, then each section).
    "b1call" -> current!!.b1Call()
    // NF5 B1 bind: b1bind (every composition in one call), b1bindstep:<k> (one composition), b1clocks.
    "b1bind" -> current!!.b1BindAll().toJson()
    "b1bindstep" -> current!!.b1BindStep(arg.toInt()).toJson()
    "b1clocks" -> current!!.b1Clocks().toString()
    // NF5 B1 list kind's data arrival: b1rows:<n> (every composition, one call), b1rowsstep:<n> (the chrome only).
    "b1rows" -> current!!.b1Rows(arg.toInt(), all = true).toJson()
    "b1rowsstep" -> current!!.b1Rows(arg.toInt(), all = false).toJson()
    "b1emit" -> current!!.b1Emit().toJson()
    "b1cancel" -> {
      current!!.b1Cancel()
      "{}"
    }
    "b1reset" -> current!!.b1Reset().toJson()
    // Serialization share: the last batch through the bridge n more times; the host's own counters
    // (QuickJsProfile.kt's sink) are read around it.
    "replay" -> current!!.replay(arg.toInt(), empty = false)
    "replay0" -> current!!.replay(arg.toInt(), empty = true)
    "cachewire" -> current!!.cacheWire().toString()
    "wirecached" -> current!!.cachedWireText()
    "nop" -> "0"
    // MS4-51b slice 2b: the per-frame probe in this engine (`perframe:<case>,probe|verify`; `perframe:names` lists the cases).
    "perframe" -> if (arg == "names") PerFrameProbeProfile.names() else PerFrameProbeProfile.run(arg)
    // The first opening of a screen with nine tilting cards (TiltCards.kt): `cards:<kind>`, then `cardsFrame` until -1.
    "cards" -> TiltCardsRun(arg).also { cards = it }.first().toString()
    "cardsFrame" -> cards!!.frame().toString()
    // The per-frame lambdas of a page (PerFramePages.kt): `perpage:<kind>[+ask]`, then `perpageFrame`, `perpageFlip`, `perpageResize`.
    "perpage" -> PerFramePagesRun(arg).also { perPage = it }.first()
    "perpagePhased" -> PerFramePagesRun(arg).also { perPage = it }.first(phases = true)
    "perpagePhases" -> perPage!!.phases()
    "perpageFrame" -> perPage!!.frame()
    "perpageFlip" -> perPage!!.flip()
    "perpageResize" -> perPage!!.resize()
    "perpageWire" -> perPage!!.wire()
    // An ordinary page opened from another (WeatherPageRun.kt): `page:<kind>[+count]` (the first screen), then
    // `pageOpen`, `pageData`, `pageBack`, and `pageFrame` after each until `{}`; `pageCounts` after a `+count` run.
    "page" -> WeatherPageRun(arg.substringBefore('+'), isCounted = arg.endsWith("+count")).also { weather = it }.home()
    "pageOpen" -> weather!!.open()
    "pageData" -> weather!!.data()
    "pageBack" -> weather!!.back()
    "pageFrame" -> weather!!.frame()
    "pageWire" -> weather!!.wire()
    "pageCounts" -> weather!!.takeCounts()
    "first" -> current!!.first().toJson()
    "loading" -> current!!.loading().toJson()
    // MS4-20b: `rowsFirst:200,animated` or `rowsFirst:200,plain`, then `rowsFlip` per iteration.
    "rowsFirst" -> current!!.rowsFirst(arg.substringBefore(',').toInt(), arg.substringAfter(',')).toJson()
    "rowsFlip" -> current!!.rowsFlip().toJson()
    // NF3: "{}" when there is nothing to report (no `viewport=`, or no new list).
    "viewport" -> current!!.viewport()?.toJson() ?: "{}"
    "press" -> current!!.press(arg.toInt()).toJson()
    "cancel" -> current!!.cancel(arg.toInt()).toJson()
    "open" -> current!!.open(arg.toInt()).toJson()
    "back" -> current!!.back().toJson()
    "reload" -> current!!.reload().toJson()
    "nf5prepare" -> current!!.nf5Prepare(arg.toInt()).toJson()
    // NF5: the last batch's wire JSON (after `first`: the list screen's first batch).
    "wire" -> current!!.wireJson()
    "counts" -> current?.adapter?.counts() ?: "{}"
    "close" -> {
      current?.close()
      current = null
      "{}"
    }
    "run" -> {
      val a = parseArgs(arg)
      runMode(a["mode"] ?: "kotlinx", (a["items"] ?: "20").toInt(), (a["warmup"] ?: "3").toInt(), (a["iterations"] ?: "30").toInt(), a["timeCalls"] == "1", retain = a["retain"] == "1", nf3 = Nf3.of(a))
    }
    else -> error("unknown command $c")
  }
}

fun main() {
  val global: dynamic = js("globalThis")
  global.guestProfile = { c: String -> command(c) }
  val isNode = js("typeof process !== 'undefined' && process.argv !== undefined").unsafeCast<Boolean>()
  if (!isNode) return
  val argv: Array<String> = js("process.argv").unsafeCast<Array<String>>()
  val a = parseArgs(argv.drop(2).joinToString(","))
  val modes = (a["modes"] ?: "kotlinx").split('+')
  val items = (a["items"] ?: "20").toInt()
  val warmup = (a["warmup"] ?: "3").toInt()
  val iterations = (a["iterations"] ?: "30").toInt()
  if (a["loading"] == "1") {
    // The loading screen on this new engine, then again in a second run of the app: the difference is one-time work.
    repeat(2) { i ->
      command("init:mode=kotlinx,items=$items")
      println("LOADING_NODE run=${i + 1} ${command("loading")}")
    }
    command("close")
    return
  }
  a["page"]?.let { kind ->
    // An ordinary page (WeatherPageRun.kt): `page=anim|still|pulse|comein[,part=open|data]` opens it `warmup + iterations` times
    // for a Node CPU profile. `part` other than both leaves the other part's composition in the profile too: compare two runs.
    command("page:$kind")
    fun settle() {
      while (command("pageFrame") != "{}") Unit
    }
    val withData = a["part"] != "open"
    var openMs = 0.0
    var dataMs = 0.0
    repeat(warmup + iterations) { i ->
      val start = now()
      command("pageOpen")
      settle()
      val opened = now()
      if (withData) {
        command("pageData")
        settle()
      }
      val end = now()
      if (i >= warmup) {
        openMs += opened - start
        dataMs += end - opened
      }
      command("pageBack")
      settle()
    }
    println("PAGE_NODE page=$kind n=$iterations openMeanMs=${(openMs / iterations * 1000).toLong() / 1000.0} dataMeanMs=${(dataMs / iterations * 1000).toLong() / 1000.0}")
    return
  }
  a["perpage"]?.let { kind ->
    // The per-frame lambdas of a page (PerFramePages.kt), for a Node CPU profile: `perpage=<kind>+ask` runs `iterations` frames of it,
    // any other kind opens it that many times.
    val asks = kind.endsWith("+ask")
    if (asks) command("perpage:$kind")
    repeat(if (asks) 60 else 0) { command("perpageFrame") }
    val start = now()
    repeat(iterations) {
      if (!asks) {
        command("perpage:$kind")
        repeat(20) { command("perpageFrame") }
      } else {
        command("perpageFrame")
      }
    }
    println("PERPAGE_NODE $kind n=$iterations meanMs=${((now() - start) / iterations * 1000).toLong() / 1000.0}")
    return
  }
  a["b1shell"]?.let { shell ->
    // NF5 B1 speed spike (docs/nf5-b1/SPEED.md): `b1shell=simple|heavy|list|full[,b1mode=none]`
    // composes that shell hidden, in one go, `warmup + iterations` times, for a Node CPU profile.
    command("init:mode=${a["b1mode"] ?: "kotlinx"},items=$items,b1=1,heavy=${a["heavy"] ?: "0"}")
    command("first")
    var sum = 0.0
    repeat(warmup + iterations) { i ->
      val ms = command("b1prep:${i % 5}:0:$shell").substringAfter("\"ms\":").substringBefore(',').toDouble()
      if (i >= warmup) sum += ms
      command("b1reset")
    }
    println("B1_NODE shell=$shell n=$iterations meanMs=${(sum / iterations * 1000).toLong() / 1000.0}")
    command("close")
    return
  }
  for (mode in modes) {
    println("GUEST_PROFILE " + runMode(mode, items, warmup, iterations, a["timeCalls"] == "1", a["reload"] == "1", a["retain"] == "1", Nf3.of(a)))
  }
}
