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
      // A sectioned shell (the guest's `prep` answer says `sections` > 0) is prepared one section per call
      // (`"b1":"calls"`); every other case as one go and in slices (`"b1":"case"`).
      val sections = runCatching { sectionsOf(case) }.getOrDefault(0)
      val line = JSONObject().put("b1", if (sections > 0) "calls" else "case").put("case", case).put("warmup", warmup)
        .put("iterations", iterations).put("nopMs", median(nop).r())
      val ok = runCatching { if (sections > 0) measureCalls(case, sections, line) else measure(case, line) }
      if (ok.isFailure) line.put("error", ok.exceptionOrNull().toString())
      log(line.toString())
    }
    log(JSONObject().put("b1", "end").toString())
  }

  /** How many sections the guest's shell [case] has (0: it is not sectioned). */
  private suspend fun sectionsOf(case: String): Int {
    val sections = checked("prep:$case").second.optInt("sections")
    await("ready", "ready")
    reset()
    return sections
  }

  /**
   * NF5 B1 sections (docs/nf5-b1/README.md, "The A12 kit's sectioned heavy shell and the animated-values
   * arm"): the sectioned shell [case] prepared as the decision (ii) design runs it: `start` (the entry's
   * own start, once), then one `call` per composition (the chrome, which registers the sections, then
   * one section per call) until the last applies. Each call is timed on the Zipline thread. The
   * guest's batch for a call is sent in its next frame and is NOT in the call's time (the Mac's
   * "emit"; SECTIONS.md's table includes it). Per call index: median, p90 and max over the
   * iterations; per composition: the largest call, the sum.
   */
  private suspend fun measureCalls(case: String, sections: Int, line: JSONObject) {
    val starts = ArrayList<Double>()
    val perCall = ArrayList<ArrayList<Double>>()
    val maxes = ArrayList<Double>()
    val sums = ArrayList<Double>()
    repeat(warmup + iterations) { i ->
      checked("prep:$case")
      await("ready", "ready")
      val (startMs, _) = checked("start")
      val calls = ArrayList<Double>()
      while (true) {
        check(calls.size < 10_000) { "$case: no end to the calls" }
        val (ms, r) = checked("call")
        calls += ms
        if (r.getBoolean("done")) break
      }
      reset()
      if (i >= warmup) {
        starts += startMs
        while (perCall.size < calls.size) perCall += ArrayList<Double>()
        calls.forEachIndexed { k, ms -> perCall[k] += ms }
        maxes += calls.max()
        sums += calls.sum()
      }
    }
    val parts = JSONArray()
    perCall.forEachIndexed { k, xs ->
      parts.put(
        JSONObject().put("call", k + 1).put("medianMs", median(xs).r()).put("p90Ms", p90(xs).r()).put("maxMs", xs.max().r()),
      )
    }
    line.put("sections", sections).put("calls", perCall.size).put("startMs", median(starts).r())
      .put("callMaxMedianMs", median(maxes).r()).put("callMaxP90Ms", p90(maxes).r()).put("callMaxMaxMs", maxes.max().r())
      .put("sumMs", median(sums).r()).put("perCall", parts)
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
          val ok = runCatching { unpausedLine("anim-$kind-$n", line) }
          if (ok.isFailure) line.put("error", ok.exceptionOrNull().toString())
          log(line.toString())
        }
      }
    }
  }

  /** The unpaused composition of [case] ([warmup] + [iterations] times): median, p90, max and the guest's clock into [line]. */
  private suspend fun unpausedLine(case: String, line: JSONObject) {
    val (unpaused, unpausedGuest) = unpausedRun(case)
    line.put("unpausedMs", median(unpaused).r()).put("unpausedP90Ms", p90(unpaused).r()).put("unpausedMaxMs", unpaused.max().r())
      .put("unpausedGuestMs", median(unpausedGuest).r())
  }

  private suspend fun unpausedRun(case: String): Pair<List<Double>, List<Double>> {
    val unpaused = ArrayList<Double>()
    val unpausedGuest = ArrayList<Double>()
    repeat(warmup + iterations) { i ->
      checked("prep:$case")
      await("ready", "ready")
      val (ms, r) = checked("now")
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
