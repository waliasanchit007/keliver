/*
 * Copyright (C) 2026 Keliver contributors.
 * Licensed under the Apache License, Version 2.0.
 */
package dev.keliver.sample.host.threeway

import app.cash.zipline.Zipline
import dev.keliver.sample.threeway.ThreewayB1
import dev.keliver.treehouse.TreehouseApp
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

/**
 * NF5 B1's A12 kit, the host's half (`--es x b1 --es bench b1`; docs/nf5-b1/README.md, "A12 shells
 * run"). After the list's data is drawn, for each case (a loading shell of B1Shells.kt, or `full`,
 * the detail with its data; `x=b1,heavy` makes `full` the heavy detail), it has the guest compose it
 * HIDDEN in its own sub-composition (the guest's B1Kit.kt), [warmup] + [iterations] times each way:
 *  - unpaused: `now` composes and applies it in one call;
 *  - per budget (pause checks per slice): `start`, then one `slice` per call until the last applies.
 * Each guest call is made on the Zipline thread and timed there with [System.nanoTime] (QuickJS's
 * `Date.now` steps in milliseconds; the guest's own reading is logged as `guestMs`, a cross-check).
 * The guest's next frame sends the batch; that is not timed here. Between two compositions the host
 * waits for the guest's frame that makes (`ready`) or removes (`gone`) the hidden entry.
 *
 * One JSON line per case (`"b1":"case"`), then `"b1":"end"`; the activity logs `"done":true` after.
 * A sectioned shell's line is `"b1":"calls"` ([measureCalls]); MS4-20d's arm's is `"b1":"anim"` ([runAnim]).
 */
internal class B1ShellsKit(
  private val app: TreehouseApp<*>,
  private val zipline: Zipline,
  private val cases: List<String>,
  private val budgets: List<Int>,
  private val warmup: Int,
  private val iterations: Int,
  private val log: (String) -> Unit,
  /** MS4-20d's arm: the N values to compose beside the detail (non-empty: [run] measures that arm only). */
  private val animRows: List<Int> = emptyList(),
  private val animRounds: Int = 2,
) {
  private var service: ThreewayB1? = null

  /** One guest command on the Zipline thread: its wall time there (ms) and its answer. */
  private suspend fun call(command: String): Pair<Double, JSONObject> = withContext(app.dispatchers.zipline) {
    // Taken once, on the Zipline thread, and kept: closing a taken service closes the guest's binding.
    val s = service ?: zipline.take<ThreewayB1>("threewayB1").also { service = it }
    val began = System.nanoTime()
    val answer = s.b1(command)
    (System.nanoTime() - began) / 1e6 to JSONObject(answer)
  }

  private suspend fun checked(command: String): Pair<Double, JSONObject> {
    val r = call(command)
    check(!r.second.has("error")) { "$command: ${r.second.getString("error")}" }
    return r
  }

  /** Polls [command] until its answer's [key] is true (the guest's next frames), at most 5 s. */
  private suspend fun await(command: String, key: String) {
    repeat(300) {
      if (call(command).second.optBoolean(key)) return
      delay(16)
    }
    error("$command: $key never true")
  }

  suspend fun run() {
    call("nop") // takes the service
    val nop = List(200) { call("nop").first }
    if (animRows.isNotEmpty()) {
      runAnim(median(nop))
      log(JSONObject().put("b1", "end").toString())
      return
    }
    for (case in cases) {
      // The case's NAME says how it is measured, so the old cases (simple, heavy, list, full) run exactly as
      // before, with no extra guest call: `fresh-<shell>` the tap's cheap form, `bheavy`/`pheavy`(`-s<n>`) the
      // bind, `<shell>-s<n>` a sectioned shell prepared one section per call, any other the old unpaused
      // and sliced measurement. The list kind's sectioned shells are named `list-s<n>`.
      val kind = kindOf(case)
      val line = JSONObject().put("b1", kind).put("case", case).put("warmup", warmup).put("iterations", iterations)
        .put("nopMs", median(nop).r())
      val ok = runCatching {
        when (kind) {
          "calls" -> measureCalls(case, line)
          "fresh" -> measureFresh(case, line)
          "bind" -> measureBind(case, line)
          else -> measure(case, line)
        }
      }
      if (ok.isFailure) line.put("error", ok.exceptionOrNull().toString())
      log(line.toString())
    }
    log(JSONObject().put("b1", "end").toString())
  }

  private fun kindOf(case: String): String = when {
    case.startsWith("fresh-") -> "fresh"
    Regex("^[bp]heavy").containsMatchIn(case) -> "bind"
    Regex("-s[0-9]+$").containsMatchIn(case) -> "calls"
    else -> "case"
  }

  /** One series' median, p90 and max into [this], as `<prefix>MedianMs`, `<prefix>P90Ms`, `<prefix>MaxMs`. */
  private fun JSONObject.stats(prefix: String, xs: List<Double>): JSONObject =
    put("${prefix}MedianMs", median(xs).r()).put("${prefix}P90Ms", p90(xs).r()).put("${prefix}MaxMs", xs.max().r())

  /** `prep` for [case]; an error if the guest's answer is not as the case's kind needs ([sections] > 0 when [sectioned]). */
  private suspend fun prepare(case: String, sectioned: Boolean): JSONObject {
    val answer = checked("prep:$case").second
    check(!sectioned || answer.optInt("sections") > 0) { "prep:$case: the guest's shell has no sections ($answer)" }
    await("ready", "ready")
    return answer
  }

  /**
   * Prepares [case]'s hidden entry the way the decision (ii) design does, each guest call followed by its
   * frame (`emit`, so the batch has gone, untimed): one section per call for a sectioned shell, one go for
   * any other. Returns the section count.
   */
  private suspend fun prepareAll(case: String): Int {
    val sections = prepare(case, sectioned = false).optInt("sections")
    if (sections == 0) {
      checked("now")
      checked("emit")
      return 0
    }
    checked("start")
    checked("emit")
    while (true) {
      val (_, r) = checked("call")
      checked("emit")
      if (r.getBoolean("done")) break
    }
    return sections
  }

  /**
   * NF5 B1 sections (docs/nf5-b1/README.md, "The A12 kit's sectioned heavy shell and the animated-values
   * arm"): the sectioned shell [case] prepared as the decision (ii) design runs it: `start` (the entry's
   * own start, once), then one `call` per composition (the chrome, which registers the sections, then
   * one section per call) until the last applies. Each call is timed on the Zipline thread, and so is the
   * `emit` after it, which runs the guest's frame on the spot: the batch the call's changes make (the
   * profile's `b1emit`; SECTIONS.md's table is call + emit). Per call index: the call, the emit and
   * call + emit (median, p90, max over the iterations); per composition: the largest call + emit, the sum.
   * **The verdict is held against call + emit**: the batch is guest work on the same thread, so it delays a tap
   * as much as the compose does.
   */
  private suspend fun measureCalls(case: String, line: JSONObject) {
    val starts = ArrayList<Double>()
    val startEmits = ArrayList<Double>()
    val perCall = ArrayList<ArrayList<Double>>()
    val perEmit = ArrayList<ArrayList<Double>>()
    val perTotal = ArrayList<ArrayList<Double>>()
    val largest = ArrayList<Double>()
    val largestCall = ArrayList<Double>()
    val sums = ArrayList<Double>()
    var sections = 0
    repeat(warmup + iterations) { i ->
      sections = prepare(case, sectioned = true).getInt("sections")
      val (startMs, _) = checked("start")
      val (startEmitMs, _) = checked("emit")
      val calls = ArrayList<Double>()
      val emits = ArrayList<Double>()
      while (true) {
        check(calls.size < 10_000) { "$case: no end to the calls" }
        val (ms, r) = checked("call")
        calls += ms
        emits += checked("emit").first
        if (r.getBoolean("done")) break
      }
      reset()
      if (i >= warmup) {
        starts += startMs
        startEmits += startEmitMs
        while (perCall.size < calls.size) {
          perCall += ArrayList<Double>()
          perEmit += ArrayList<Double>()
          perTotal += ArrayList<Double>()
        }
        val totals = calls.indices.map { calls[it] + emits[it] }
        calls.indices.forEach { k ->
          perCall[k] += calls[k]
          perEmit[k] += emits[k]
          perTotal[k] += totals[k]
        }
        largest += totals.max()
        largestCall += calls.max()
        sums += totals.sum()
      }
    }
    val parts = JSONArray()
    perCall.indices.forEach { k ->
      parts.put(JSONObject().put("call", k + 1).stats("call", perCall[k]).stats("emit", perEmit[k]).stats("total", perTotal[k]))
    }
    line.put("sections", sections).put("calls", perCall.size).put("startMs", median(starts).r())
      .put("startEmitMs", median(startEmits).r()).stats("largest", largest).put("largestCallP90Ms", p90(largestCall).r())
      .put("sumMs", median(sums).r()).put("perCall", parts)
  }

  /**
   * The tap's cheap form (SECTIONS.md: "composed fresh" 408 ms estimate against 328 for the plain one go):
   * `fresh-<shell>`, composed in ONE call (`now`; a sectioned shell's sections in the chrome's own call), then
   * its frame (`emit`), both timed: the call, the emit and call + emit, 3 + 20 times.
   */
  private suspend fun measureFresh(case: String, line: JSONObject) {
    val calls = ArrayList<Double>()
    val emits = ArrayList<Double>()
    val totals = ArrayList<Double>()
    var sections = 0
    repeat(warmup + iterations) { i ->
      sections = prepare(case, sectioned = false).getInt("sections")
      val (ms, _) = checked("now")
      val (emitMs, _) = checked("emit")
      reset()
      if (i >= warmup) {
        calls += ms
        emits += emitMs
        totals += ms + emitMs
      }
    }
    line.put("sections", sections).stats("call", calls).stats("emit", emits).stats("total", totals)
  }

  /**
   * The BIND (SECTIONS.md, "Bind cost"; A12's column): the bound shell [case] (`bheavy`, `bheavy-s6`, the
   * in-place `pheavy*`) is prepared one go or one section per call, each with its frame, then the tap's bind is
   * timed two ways, [warmup] + [iterations] times each:
   *  - ALL: `bindwrite` plus `bindframes` (every composition's frame, the main composition and the batch), the
   *    sum of the two timed commands;
   *  - PER COMPOSITION: `bindwrite` (the snapshot write and the released effects; step 0's call), then `emit` (the
   *    main composition's recomposition and the batch; step 0's emit), then for each composition ONE command
   *    `bindstep:k` (that composition's frame and the guest's frame, so no batch is sent outside the timing).
   *    Step 0: call, emit and their sum; steps 1..: the one number. The largest step and the sum of the steps
   *    (`sumMs`: the median of the sums, NOT the bind's cost; read `all`).
   * Between the write and the frames the host waits for `bindready` (each recomposer asks for its frame through its
   * dispatcher, an event-loop hop that is not compute: the first dry run asked in the write's own command and every
   * composition "had nothing to recompose"). The hop is outside every timed command. The host's own frame may
   * recompose the main composition during the wait (one key change); the compositions with a clock of their
   * own are only stepped here. A composition that has nothing to recompose is an error.
   */
  private suspend fun measureBind(case: String, line: JSONObject) {
    val all = ArrayList<Double>()
    repeat(warmup + iterations) { i ->
      prepareAll(case)
      val (writeMs, _) = checked("bindwrite")
      await("bindready", "ready")
      val (framesMs, _) = checked("bindframes")
      reset()
      if (i >= warmup) all += writeMs + framesMs
    }
    val write = ArrayList<Double>()
    val writeEmit = ArrayList<Double>()
    val perTotal = ArrayList<ArrayList<Double>>()
    val largest = ArrayList<Double>()
    val sums = ArrayList<Double>()
    var sections = 0
    repeat(warmup + iterations) { i ->
      sections = prepareAll(case)
      val totals = ArrayList<Double>()
      val (writeMs, w) = checked("bindwrite")
      await("bindready", "ready")
      val emitMs = checked("emit").first
      totals += writeMs + emitMs
      // Each composition's step is ONE command: its frame and the guest's frame (the batch), so the host's own
      // frame cannot send the step's batch outside the timing. A step is one number.
      for (k in 1..w.getInt("clocks")) totals += checked("bindstep:$k").first
      reset()
      if (i >= warmup) {
        while (perTotal.size < totals.size) perTotal += ArrayList<Double>()
        write += writeMs
        writeEmit += emitMs
        totals.indices.forEach { k -> perTotal[k] += totals[k] }
        largest += totals.max()
        sums += totals.sum()
      }
    }
    val parts = JSONArray()
    perTotal.indices.forEach { k ->
      val part = JSONObject().put("step", k)
      // Step 0 is the write's command and the main composition's `emit` (two commands, each timed).
      if (k == 0) part.stats("call", write).stats("emit", writeEmit)
      parts.put(part.stats("total", perTotal[k]))
    }
    line.put("sections", sections).put("steps", perTotal.size).stats("all", all).stats("largest", largest)
      .put("sumMs", median(sums).r()).put("perStep", parts)
  }

  /**
   * MS4-20d's animated-values arm (the guest profile's `animopen=0+2+4+8,animkind=plain+animated`): the
   * detail (simple, or heavy with `x=b1,heavy`) composed hidden in one go with N value rows beside it,
   * N in [animRows], the rows `plain` against `animated`, interleaved by round: each round runs every
   * N with the plain rows, then the animated rows, [warmup] + [iterations] times each. One
   * `"b1":"anim"` line per round, N and kind.
   */
  private suspend fun runAnim(nopMs: Double) {
    for (round in 1..animRounds) {
      for (n in animRows) {
        for (kind in listOf("plain", "animated")) {
          val line = JSONObject().put("b1", "anim").put("round", round).put("n", n).put("kind", kind)
            .put("warmup", warmup).put("iterations", iterations).put("nopMs", nopMs.r())
          // `nowframe`: the composition, the held effects released (the animations' starts) and the guest's
          // frame (the batch), all in the one timed command: animated minus plain holds G's parts.
          val ok = runCatching { unpausedLine("anim-$kind-$n", line, "nowframe") }
          if (ok.isFailure) line.put("error", ok.exceptionOrNull().toString())
          log(line.toString())
        }
      }
    }
  }

  /** The unpaused composition of [case] ([warmup] + [iterations] times): median, p90, max and the guest's clock into [line]. */
  private suspend fun unpausedLine(case: String, line: JSONObject, command: String) {
    val (unpaused, unpausedGuest) = unpausedRun(case, command)
    line.put("unpausedMs", median(unpaused).r()).put("unpausedP90Ms", p90(unpaused).r()).put("unpausedMaxMs", unpaused.max().r())
      .put("unpausedGuestMs", median(unpausedGuest).r())
  }

  private suspend fun unpausedRun(case: String, command: String = "now"): Pair<List<Double>, List<Double>> {
    val unpaused = ArrayList<Double>()
    val unpausedGuest = ArrayList<Double>()
    repeat(warmup + iterations) { i ->
      checked("prep:$case")
      await("ready", "ready")
      val (ms, r) = checked(command)
      reset()
      if (i >= warmup) {
        unpaused += ms
        unpausedGuest += r.getDouble("guestMs")
      }
    }
    return unpaused to unpausedGuest
  }

  private suspend fun measure(case: String, line: JSONObject) {
    val (unpaused, unpausedGuest) = unpausedRun(case)
    line.put("unpausedMs", median(unpaused).r()).put("unpausedP90Ms", p90(unpaused).r()).put("unpausedMaxMs", unpaused.max().r())
      .put("unpausedGuestMs", median(unpausedGuest).r())
    val parts = JSONArray()
    for (budget in budgets) {
      val starts = ArrayList<Double>()
      val counts = ArrayList<Double>()
      val maxes = ArrayList<Double>()
      val sums = ArrayList<Double>()
      val all = ArrayList<Double>()
      repeat(warmup + iterations) { i ->
        checked("prep:$case")
        await("ready", "ready")
        val (startMs, _) = checked("start")
        val slices = ArrayList<Double>()
        while (true) {
          check(slices.size < 10_000) { "$case budget $budget: no end to the slices" }
          val (ms, r) = checked("slice:$budget")
          slices += ms
          if (r.getBoolean("done")) break
        }
        reset()
        if (i >= warmup) {
          starts += startMs
          counts += slices.size.toDouble()
          maxes += slices.max()
          sums += slices.sum()
          all += slices
        }
      }
      parts.put(
        JSONObject().put("budget", budget).put("startMs", median(starts).r()).put("slices", median(counts).r())
          .put("sliceMedianMs", median(all).r()).put("sliceMaxMedianMs", median(maxes).r()).put("sliceMaxP90Ms", p90(maxes).r())
          .put("sliceMaxMaxMs", maxes.max().r()).put("sumMs", median(sums).r()),
      )
    }
    line.put("budgets", parts)
  }

  private suspend fun reset() {
    checked("reset")
    await("gone", "gone")
  }

  private fun median(xs: List<Double>): Double {
    val s = xs.sorted()
    return if (s.size % 2 == 1) s[s.size / 2] else (s[s.size / 2 - 1] + s[s.size / 2]) / 2
  }

  private fun p90(xs: List<Double>): Double {
    val s = xs.sorted()
    return s[minOf(s.size - 1, kotlin.math.ceil(0.9 * s.size).toInt() - 1)]
  }

  private fun Double.r(): Double = Math.round(this * 100) / 100.0
}
